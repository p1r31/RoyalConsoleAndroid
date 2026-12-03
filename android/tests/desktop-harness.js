#!/usr/bin/env node
/*
 * Desktop integration harness for the RoyalConsole Android port.
 *
 * It reproduces the Android Java side on a desktop Node process:
 *   - HTTP static server for the unmodified renderer (assets/www)
 *   - WebSocket endpoint the renderer's `RoyalAndroid` stub talks to
 *   - loopback TCP socket the embedded Node runtime connects to
 *   - the Java-side requests (clipboard, save dialog, saf copy)
 *
 * Usage: node desktop-harness.js <assetsDir> <nodeProjectDir> <userDataDir> <homeDir> [wsPort] [httpPort]
 */
const http = require('http')
const fs = require('fs')
const path = require('path')
const net = require('net')
const { spawn } = require('child_process')
const { WebSocketServer } = require('ws')

const [assetsDir, nodeProject, userDataDir, homeDir, wsPortArg, httpPortArg] = process.argv.slice(2)
const HERE = __dirname
const WS_PORT = Number(wsPortArg || 8091)
const HTTP_PORT = Number(httpPortArg || 8090)

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.ttf': 'font/ttf',
  '.json': 'application/json',
  '.png': 'image/png'
}

const server = http.createServer((req, res) => {
  const url = decodeURIComponent(req.url.split('?')[0])
  if (url === '/__clipboard') {
    res.writeHead(200, { 'Content-Type': 'text/plain; charset=utf-8' })
    res.end(clipboard)
    return
  }
  let file = path.join(assetsDir, url === '/' ? '/src/index.html' : url)
  if (!file.startsWith(path.resolve(assetsDir))) { res.writeHead(403); res.end(); return }
  fs.readFile(file, (err, data) => {
    if (err) { res.writeHead(404); res.end('not found'); return }
    res.writeHead(200, { 'Content-Type': MIME[path.extname(file)] || 'application/octet-stream' })
    res.end(data)
  })
})

let clipboard = ''
let nodeSocket = null
const TOKEN = process.env.RC_BRIDGE_TOKEN || 'a'.repeat(64)
const wss = new WebSocketServer({ port: WS_PORT })

const tcp = net.createServer(sock => {
  nodeSocket = sock
  sock.setEncoding('utf8')
  let buf = ''
  let authed = false
  const timer = setTimeout(() => sock.destroy(), 3000)
  sock.on('data', d => {
    buf += d
    let i
    while ((i = buf.indexOf('\n')) >= 0) {
      const line = buf.slice(0, i); buf = buf.slice(i + 1)
      if (!line.trim()) continue
      let m
      try { m = JSON.parse(line) } catch { continue }
      if (!authed) {
        if (m.t === 'hello' && m.token === TOKEN) {
          authed = true
          clearTimeout(timer)
          sock.write('{"t":"ready"}\n')
        } else {
          sock.destroy()
        }
        continue
      }
      if (process.env.RC_TRACE) {
        fs.appendFileSync('/tmp/rc-bridge.log', new Date().toISOString() + ' ' + line.slice(0, 500) + '\n')
      }
      if (m.t === 'req') { handleRequest(m, sock); continue }
      if (m.t === 'res' && m.ok === false && process.env.RC_TRACE) {
        fs.appendFileSync('/tmp/rc-bridge.log', new Date().toISOString() + ' ERROR ' + line + '\n')
      }
      broadcast(m)
    }
  })
  sock.on('close', () => { nodeSocket = null })
})

function broadcast(m) {
  wss.clients.forEach(c => { if (c.readyState === 1) c.send(JSON.stringify(m)) })
}

function handleRequest(m, sock) {
  const reply = (ok, val) => {
    sock.write(JSON.stringify({ t: 'res', id: m.id, ok, val }) + '\n')
  }
  const args = m.args || []
  try {
    switch (m.ch) {
      case 'clipboardWrite': clipboard = String(args[0] || ''); return reply(true, true)
      case 'clipboardRead': return reply(true, clipboard)
      case 'clipboardClear': clipboard = ''; return reply(true, true)
      case 'saveDialog': {
        const name = (args[0] && args[0].defaultPath) || 'download'
        const p = path.join(userDataDir, 'downloads', name)
        fs.mkdirSync(path.dirname(p), { recursive: true })
        return reply(true, { canceled: false, filePath: p, uri: 'file://' + p })
      }
      case 'safCopy': return reply(true, true)
      case 'eval': return reply(true, null)
      case 'openExternal': console.log('[harness] openExternal', args[0]); return reply(true, true)
      default: return reply(false, undefined)
    }
  } catch (e) {
    sock.write(JSON.stringify({ t: 'res', id: m.id, ok: false, err: String(e && e.message || e) }) + '\n')
  }
}

wss.on('connection', ws => {
  ws.on('message', data => {
    if (!nodeSocket) return
    nodeSocket.write(data.toString() + '\n')
  })
})

tcp.listen(0, '127.0.0.1', () => {
  const port = tcp.address().port
  const child = spawn(process.env.RC_NODE || process.execPath, [path.join(nodeProject, 'main.js')], {
    cwd: nodeProject,
    env: {
      ...process.env,
      HOME: homeDir,
      RC_USER_DATA: userDataDir,
      RC_BRIDGE_PORT: String(port),
      RC_BRIDGE_TOKEN: TOKEN,
      NODE_PATH: nodeProject
    },
    stdio: ['ignore', 'pipe', 'pipe']
  })
  child.stdout.on('data', d => { process.stdout.write('[node] ' + d); if (process.env.RC_TRACE) fs.appendFileSync('/tmp/rc-bridge.log', '[node] ' + d) })
  child.stderr.on('data', d => { process.stderr.write('[node-err] ' + d); if (process.env.RC_TRACE) fs.appendFileSync('/tmp/rc-bridge.log', '[node-err] ' + d) })
  child.on('exit', code => { console.log('[harness] node exited', code); process.exit(0) })
})

server.listen(HTTP_PORT, '127.0.0.1', () => {
  console.log(`[harness] http://127.0.0.1:${HTTP_PORT}/src/index.html  ws://127.0.0.1:${WS_PORT}`)
})
