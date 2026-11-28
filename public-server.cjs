// 单端口公开发布服务：托管 frontend/dist，并把 /api 反向代理到本机 Spring Boot。
// 用途：配合 cloudflared quick tunnel 把完整功能暴露到公网；无需改动 Vite 或业务代码。
// 启动：node public-server.cjs   （默认 4173，可用 PORT 环境变量覆盖）
const http = require('http')
const fs = require('fs')
const path = require('path')

const PORT = Number(process.env.PORT || 4173)
const HOST = process.env.HOST || '0.0.0.0'
const DIST = path.join(__dirname, 'frontend', 'dist')
const BACKEND_HOST = process.env.BACKEND_HOST || '127.0.0.1'
const BACKEND_PORT = Number(process.env.BACKEND_PORT || 8080)

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.gif': 'image/gif',
  '.webp': 'image/webp',
  '.ico': 'image/x-icon',
  '.json': 'application/json; charset=utf-8',
  '.woff': 'font/woff',
  '.woff2': 'font/woff2',
  '.ttf': 'font/ttf',
  '.pdf': 'application/pdf',
  '.txt': 'text/plain; charset=utf-8',
  '.map': 'application/json; charset=utf-8',
}

function proxyApi(req, res) {
  // 前后端经同一端口对外，浏览器视为同源请求；去掉 Origin/Referer 可避免后端
  // CORS 白名单（只允许 localhost:5173）误拒局域网/其它域名访问。
  const headers = { ...req.headers, host: `${BACKEND_HOST}:${BACKEND_PORT}` }
  delete headers.origin
  delete headers.referer
  const upstream = http.request(
    {
      host: BACKEND_HOST,
      port: BACKEND_PORT,
      path: req.url,
      method: req.method,
      headers,
    },
    (up) => {
      res.writeHead(up.statusCode || 502, up.headers)
      up.pipe(res)
    },
  )
  upstream.on('error', () => {
    if (!res.headersSent) res.writeHead(502, { 'Content-Type': 'text/plain; charset=utf-8' })
    res.end('后端服务暂时不可用，请确认 Spring Boot 已启动。')
  })
  req.pipe(upstream)
}

function serveStatic(req, res) {
  let pathname
  try {
    pathname = decodeURIComponent(new URL(req.url, 'http://localhost').pathname)
  } catch {
    res.writeHead(400)
    return res.end()
  }
  const target = path.resolve(DIST, '.' + pathname)
  if (target !== DIST && !target.startsWith(DIST + path.sep)) {
    res.writeHead(403)
    return res.end()
  }
  if (fs.existsSync(target) && fs.statSync(target).isFile()) {
    res.writeHead(200, {
      'Content-Type': MIME[path.extname(target).toLowerCase()] || 'application/octet-stream',
      'Cache-Control': 'no-cache',
    })
    return fs.createReadStream(target).pipe(res)
  }
  // vue-router createWebHistory：直达 /dashboard 等路由必须回落到 index.html
  const index = path.join(DIST, 'index.html')
  if (!fs.existsSync(index)) {
    res.writeHead(404)
    return res.end('未找到前端构建产物，请先执行 npm --prefix frontend run build')
  }
  res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-cache' })
  return fs.createReadStream(index).pipe(res)
}

http
  .createServer((req, res) => {
    if (req.url === '/api' || req.url.startsWith('/api/')) return proxyApi(req, res)
    return serveStatic(req, res)
  })
  .listen(PORT, HOST, () => {
    console.log(`StudyMate server ready on http://${HOST}:${PORT} -> backend ${BACKEND_HOST}:${BACKEND_PORT}`)
  })
