using System;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Reflection;
using System.Windows.Forms;

internal static class Installer
{
    [STAThread]
    private static int Main(string[] args)
    {
        bool testExtraction = args.Length == 2 && args[0] == "--extract-to";
        var assembly = Assembly.GetExecutingAssembly();
        string program = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "StudyMate", "app", assembly.GetName().Version.ToString(3));
        try {
            if (testExtraction) program = Path.GetFullPath(args[1]);
            else if (MessageBox.Show("将 StudyMate 安装到当前 Windows 用户的目录。安装后打开学习工作台。",
                     "StudyMate 安装", MessageBoxButtons.OKCancel) != DialogResult.OK) return 0;

            if (!Directory.Exists(program)) Extract(assembly, program);
            else if (testExtraction) throw new IOException("测试目标目录必须不存在。");
            if (testExtraction) return 0;

            string launcher = Path.Combine(program, "StudyMate.exe");
            string shortcutPath = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Programs), "StudyMate.lnk");
            var shellType = Type.GetTypeFromProgID("WScript.Shell");
            dynamic shell = Activator.CreateInstance(shellType);
            dynamic shortcut = shell.CreateShortcut(shortcutPath);
            shortcut.TargetPath = launcher;
            shortcut.WorkingDirectory = program;
            shortcut.Save();
            Process.Start(new ProcessStartInfo(launcher) { UseShellExecute = true });
            return 0;
        } catch (Exception error) {
            if (!testExtraction) MessageBox.Show("安装失败：" + error.Message, "StudyMate");
            else Console.Error.WriteLine(error);
            return 1;
        }
    }

    private static void Extract(Assembly assembly, string destination)
    {
        string temp = destination + "." + Guid.NewGuid().ToString("N") + ".tmp";
        Directory.CreateDirectory(temp);
        try {
            string prefix = temp + Path.DirectorySeparatorChar;
            using (var payload = assembly.GetManifestResourceStream("StudyMatePayload"))
            using (var zip = new ZipArchive(payload, ZipArchiveMode.Read)) {
                foreach (var item in zip.Entries) {
                    string file = Path.GetFullPath(Path.Combine(temp, item.FullName));
                    if (!file.StartsWith(prefix, StringComparison.OrdinalIgnoreCase))
                        throw new IOException("安装包中的文件路径无效。");
                    Directory.CreateDirectory(Path.GetDirectoryName(file));
                    item.ExtractToFile(file);
                }
            }
            Directory.Move(temp, destination);
        } finally {
            if (Directory.Exists(temp)) Directory.Delete(temp, true);
        }
    }
}
