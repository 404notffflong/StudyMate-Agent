using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;

internal sealed class Launcher : Form
{
    private const int PreferredWebPort = 47831;
    private readonly string app = AppDomain.CurrentDomain.BaseDirectory;
    private readonly string data;
    private readonly List<Process> children = new List<Process>();
    private readonly CancellationTokenSource closing = new CancellationTokenSource();
    private readonly Label status = new Label { AutoSize = true, Left = 20, Top = 20 };
    private readonly Button open = new Button { Text = "打开工作台", Left = 20, Top = 57, Width = 110, Enabled = false };
    private string url;

    private Launcher(string directory, bool openBrowser)
    {
        data = directory;
        Text = "StudyMate";
        ClientSize = new System.Drawing.Size(360, 108);
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        var exit = new Button { Text = "停止并退出", Left = 145, Top = 57, Width = 110 };
        Controls.AddRange(new Control[] { status, open, exit });
        open.Click += (sender, args) => OpenBrowser();
        exit.Click += (sender, args) => Close();
        Shown += async (sender, args) => {
            try {
                status.Text = "正在启动学习工作台…";
                url = await Task.Run(() => StartServices(closing.Token));
                status.Text = url;
                open.Enabled = true;
                if (openBrowser) OpenBrowser();
            } catch (OperationCanceledException) {
            } catch (Exception error) {
                StopServices();
                if (!IsDisposed) {
                    status.Text = "启动失败，详情见数据目录下的 logs。";
                    MessageBox.Show(this, error.Message + "\n\n" + data, "StudyMate");
                }
            }
        };
        FormClosed += (sender, args) => { closing.Cancel(); StopServices(); };
    }

    [STAThread]
    private static void Main(string[] args)
    {
        string overrideData = Environment.GetEnvironmentVariable("STUDYMATE_DATA_DIR");
        string directory = string.IsNullOrWhiteSpace(overrideData)
            ? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "StudyMate", "user")
            : Path.GetFullPath(overrideData);
        bool acquired;
        using (var mutex = new Mutex(true, "Local\\StudyMate.Windows", out acquired)) {
            if (!acquired) {
                MessageBox.Show("StudyMate 已在运行，可从启动窗口打开工作台。", "StudyMate");
                return;
            }
            Application.EnableVisualStyles();
            Application.Run(new Launcher(directory, Array.IndexOf(args, "--no-browser") < 0));
        }
    }

    private string StartServices(CancellationToken token)
    {
        Directory.CreateDirectory(Path.Combine(data, "logs"));
        int agentPort, apiPort, webPort;
        var webListener = new TcpListener(IPAddress.Loopback, PreferredWebPort);
        try { webListener.Start(); }
        catch (SocketException) {
            webListener.Stop();
            webListener = new TcpListener(IPAddress.Loopback, 0);
        }
        var ports = new[] { new TcpListener(IPAddress.Loopback, 0), new TcpListener(IPAddress.Loopback, 0) };
        try {
            if (!webListener.Server.IsBound) webListener.Start();
            foreach (var port in ports) port.Start();
            agentPort = ((IPEndPoint)ports[0].LocalEndpoint).Port;
            apiPort = ((IPEndPoint)ports[1].LocalEndpoint).Port;
            webPort = ((IPEndPoint)webListener.LocalEndpoint).Port;
        } finally {
            foreach (var port in ports) port.Stop();
            webListener.Stop();
        }
        string loopback = "http://127.0.0.1:";
        Process agent = Start("agent", "python\\python.exe",
            "-m uvicorn app.main:app --app-dir " + Quote(Path.Combine(app, "agent")) + " --host 127.0.0.1 --port " + agentPort,
            new Dictionary<string, string>());
        WaitFor(agent, loopback + agentPort + "/health", token);
        Process api = Start("backend", "java\\bin\\java.exe", "-jar " + Quote(Path.Combine(app, "backend.jar"))
            + " --server.address=127.0.0.1 --server.port=" + apiPort + " --studymate.agent-url=" + loopback + agentPort
            + " --spring.config.location=classpath:/application.yml"
            + " --spring.datasource.url=jdbc:h2:file:./data/studymate;MODE=MySQL;DATABASE_TO_LOWER=TRUE"
            + " --spring.datasource.driver-class-name=org.h2.Driver --spring.datasource.username=sa --spring.datasource.password=",
            new Dictionary<string, string>());
        WaitFor(api, loopback + apiPort + "/healthz", token);
        Process web = Start("frontend", "node\\node.exe", Quote(Path.Combine(app, "public-server.cjs")),
            new Dictionary<string, string> {
                { "HOST", "127.0.0.1" }, { "PORT", webPort.ToString() },
                { "BACKEND_PORT", apiPort.ToString() }, { "BACKEND_HOST", "127.0.0.1" }
            });
        WaitFor(web, loopback + webPort + "/", token);
        File.WriteAllText(Path.Combine(data, "url.txt"), loopback + webPort);
        return loopback + webPort;
    }

    private Process Start(string name, string file, string args, IDictionary<string, string> environment)
    {
        var start = new ProcessStartInfo(Path.Combine(app, file), args) {
            WorkingDirectory = data, UseShellExecute = false, CreateNoWindow = true,
            RedirectStandardError = true, RedirectStandardOutput = true,
        };
        foreach (string key in new[] { "DEEPSEEK_API_KEY", "DB_URL", "DB_USERNAME", "DB_PASSWORD", "DB_DRIVER",
                "SPRING_PROFILES_ACTIVE", "SPRING_APPLICATION_JSON", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS",
                "_JAVA_OPTIONS", "NODE_OPTIONS", "NODE_PATH", "PYTHONPATH", "PYTHONHOME" }) {
            start.EnvironmentVariables.Remove(key);
        }
        foreach (var pair in environment) start.EnvironmentVariables[pair.Key] = pair.Value;
        var process = new Process { StartInfo = start };
        string log = Path.Combine(data, "logs", name + ".log");
        File.WriteAllText(log, "");
        object logLock = new object();
        DataReceivedEventHandler output = (sender, line) => {
            if (line.Data == null) return;
            try { lock (logLock) File.AppendAllText(log, line.Data + Environment.NewLine); }
            catch (IOException) { }
        };
        process.OutputDataReceived += output;
        process.ErrorDataReceived += output;
        lock (children) {
            closing.Token.ThrowIfCancellationRequested();
            process.Start();
            children.Add(process);
            process.BeginOutputReadLine();
            process.BeginErrorReadLine();
        }
        return process;
    }

    private static void WaitFor(Process process, string endpoint, CancellationToken token)
    {
        var deadline = Stopwatch.StartNew();
        while (deadline.Elapsed < TimeSpan.FromSeconds(60)) {
            token.ThrowIfCancellationRequested();
            if (process.HasExited) break;
            var request = (HttpWebRequest)WebRequest.Create(endpoint);
            request.Proxy = null;
            request.Timeout = 1000;
            try { using (request.GetResponse()) return; }
            catch (WebException) { Thread.Sleep(250); }
        }
        throw new IOException("StudyMate 服务未就绪：" + endpoint);
    }

    private void StopServices()
    {
        lock (children) {
            for (int index = children.Count - 1; index >= 0; index--) {
                Process process = children[index];
                try { if (!process.HasExited) { process.Kill(); process.WaitForExit(2000); } }
                catch (InvalidOperationException) { }
                catch (System.ComponentModel.Win32Exception) { }
                process.Dispose();
            }
            children.Clear();
        }
    }

    private void OpenBrowser()
    {
        if (url == null) return;
        try { Process.Start(new ProcessStartInfo(url) { UseShellExecute = true }); }
        catch (System.ComponentModel.Win32Exception) { MessageBox.Show(url, "StudyMate"); }
    }

    internal static string Quote(string value) { return "\"" + value + "\""; }
}
