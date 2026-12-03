'use strict'
/*
 * RoyalConsole Android bridge (Node side), hardened reference version.
 * Drop-in replacement for android/nodejs-shim/electron/bridge.js (same exports/API).
 * Changes vs. the original (see BUGS.md B-04, B-13, B-14):
 *  - authenticates to Java with a per-launch token (env RC_BRIDGE_TOKEN, read once and deleted)
 *  - only considers itself connected after Java answers {"t":"ready"}
 *  - reconnect with exponential backoff and a hard attempt limit when rejected
 *  - fails every pending request immediately when the socket drops
 *  - caps the size of an incomplete line (memory abuse / protocol desync)
 */
const net = require('net')
const { EventEmitter } = require('events')

const MAX_LINE = 4 * 1024 * 1024
const MAX_REJECTS = 5

class Bridge extends EventEmitter {
  constructor(opts = {}) {
    super()
    this.sock = null
    this.buf = ''
    this.handlers = new Map()
    this.pending = new Map()
    this.seq = 0
    this.connected = false
    this.rejects = 0
    this.attempt = 0
    this.port = Number(opts.port || process.env.RC_BRIDGE_PORT || 0)
    this.token = String(opts.token || process.env.RC_BRIDGE_TOKEN || '')
    delete process.env.RC_BRIDGE_TOKEN // never visible to later code / child processes
    this._connect()
  }

  _connect() {
    if (!this.port || !this.token) {
      this.emit('fatal', new Error('bridge port/token missing'))
      return
    }
    const sock = net.connect(this.port, '127.0.0.1')
    this.sock = sock
    this.buf = ''
    sock.setNoDelay(true)
    sock.setEncoding('utf8')
    let authed = false
    sock.on('connect', () => {
      sock.write(JSON.stringify({ t: 'hello', token: this.token }) + '\n')
    })
    sock.on('data', d => {
      this.buf += d
      if (this.buf.length > MAX_LINE && this.buf.indexOf('\n') < 0) { sock.destroy(); return }
      let i
      while ((i = this.buf.indexOf('\n')) >= 0) {
        const line = this.buf.slice(0, i)
        this.buf = this.buf.slice(i + 1)
        if (!line.trim()) continue
        let m
        try { m = JSON.parse(line) } catch { continue }
        if (!authed) {
          if (m.t === 'ready') {
            authed = true
            this.connected = true
            this.rejects = 0
            this.attempt = 0
            this.emit('connected')
          }
          continue // ignore everything before the handshake completes
        }
        this._onMessage(m)
      }
    })
    let done = false
    const lost = () => {
      if (done) return
      done = true
      const wasConnected = this.connected
      this.connected = false
      if (!authed) this.rejects++
      this._failPending(new Error('bridge disconnected'))
      if (wasConnected) this.emit('disconnected')
      if (this.rejects >= MAX_REJECTS) {
        this.emit('fatal', new Error('bridge authentication rejected'))
        return
      }
      const delay = Math.min(5000, 250 * 2 ** Math.min(this.attempt++, 5))
      setTimeout(() => this._connect(), delay).unref?.()
    }
    sock.on('error', lost)
    sock.on('close', lost)
  }

  _failPending(err) {
    for (const [id, p] of this.pending) {
      clearTimeout(p.timer)
      p.reject(err)
      this.pending.delete(id)
    }
  }

  _onMessage(m) {
    if (m.t === 'res') {
      const p = this.pending.get(m.id)
      if (p) {
        this.pending.delete(m.id)
        clearTimeout(p.timer)
        if (m.ok) p.resolve(m.val)
        else p.reject(new Error(m.err || 'bridge error'))
      }
      return
    }
    if (m.t === 'invoke') {
      this._dispatch(m).catch(() => {})
      return
    }
    if (m.t === 'send') {
      try { this.emit('ipc:' + m.ch, null, ...(m.args || [])) } catch (e) { console.error(e) }
      return
    }
    if (m.t === 'ping') this._write({ t: 'pong' })
    if (m.t === 'rendererReset') this.emit('rendererReset')
  }

  async _dispatch(m) {
    const h = this.handlers.get(m.ch)
    if (!h) return this._write({ t: 'res', id: m.id, ok: false, err: "No handler registered for '" + m.ch + "'" })
    try {
      const val = await h(null, ...(m.args || []))
      this._write({ t: 'res', id: m.id, ok: true, val })
    } catch (e) {
      this._write({ t: 'res', id: m.id, ok: false, err: String((e && e.message) || e) })
    }
  }

  _write(o) {
    if (!this.sock || this.sock.destroyed || !this.connected) return false
    try { this.sock.write(JSON.stringify(o) + '\n'); return true } catch { return false }
  }

  handle(ch, fn) { this.handlers.set(ch, fn) }
  onIpc(ch, fn) { this.on('ipc:' + ch, fn) }
  sendToRenderer(ch, args) { return this._write({ t: 'evt', ch, args }) }

  request(ch, ...args) {
    const id = ++this.seq
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        this.pending.delete(id)
        reject(new Error('bridge request timed out: ' + ch))
      }, ch === 'saveDialog' ? 10 * 60 * 1000 : 15000)
      this.pending.set(id, { resolve, reject, timer })
      if (!this._write({ t: 'req', id, ch, args })) {
        clearTimeout(timer)
        this.pending.delete(id)
        reject(new Error('bridge is not connected'))
      }
    })
  }
}

module.exports = new Bridge()
module.exports.Bridge = Bridge
