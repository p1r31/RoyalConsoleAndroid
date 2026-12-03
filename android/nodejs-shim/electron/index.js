'use strict'
/*
 * Electron compatibility shim for the original RoyalConsole main process.
 *
 * `src/main.js` is executed unmodified. Everything it imports from
 * require('electron') is provided here on top of the Android bridge:
 *
 *   app.getPath('userData')  -> filesDir/royalconsole (same hosts.json schema)
 *   app.whenReady()          -> resolved promise
 *   BrowserWindow            -> no window on Android; webContents.send goes to
 *                               the WebView, loadFile is a no-op
 *   ipcMain.handle/on        -> bridge handlers with identical channel names
 *   safeStorage              -> AES-256-GCM with a key held in app-private
 *                               storage (Android sandbox + file-based encryption)
 *   dialog.showSaveDialog    -> Storage Access Framework create-document
 *   clipboard                -> Android clipboard through the bridge
 */
const { EventEmitter } = require('events')
const path = require('path')
const fs = require('fs')
const crypto = require('crypto')
const bridge = require('./bridge')

const USER_DATA = process.env.RC_USER_DATA || path.join(process.env.HOME || '.', 'royalconsole')
try { fs.mkdirSync(USER_DATA, { recursive: true }) } catch {}

/* ------------------------------------------------------------------ app --- */
const app = new EventEmitter()
app.getPath = name => {
  switch (name) {
    case 'userData': return USER_DATA
    case 'home': return process.env.HOME || USER_DATA
    case 'temp': return process.env.TMPDIR || process.env.TMP || '/tmp'
    case 'exe': return process.argv[1] || 'node'
    case 'appData': return path.dirname(USER_DATA)
    default: return USER_DATA
  }
}
app.whenReady = () => Promise.resolve()
app.isReady = () => true
app.quit = () => {}
app.exit = () => {}
let RC_VERSION = '0.0.0'
try { RC_VERSION = JSON.parse(fs.readFileSync(path.join(__dirname, '..', '..', 'rc-version.json'), 'utf8')).version || RC_VERSION } catch {}
app.getVersion = () => RC_VERSION
app.getName = () => 'RoyalConsole'
app.setAppUserModelId = () => {}
app.setAsDefaultProtocolClient = () => false

/* -------------------------------------------------------- BrowserWindow --- */
class WebContents extends EventEmitter {
  constructor(win) {
    super()
    this.win = win
    this.zoom = 0
  }
  send(ch, ...args) { return bridge.sendToRenderer(ch, args) }
  postMessage() { return true }
  setZoomLevel(z) { this.zoom = z }
  getZoomLevel() { return this.zoom }
  getZoomFactor() { return 1 }
  setZoomFactor() {}
  isLoading() { return false }
  getURL() { return 'https://appassets.androidplatform.net/www/src/index.html' }
  getTitle() { return 'RoyalConsole' }
  isDestroyed() { return false }
  focus() {}
  executeJavaScript(code) {
    return bridge.request('eval', String(code))
  }
  toggleDevTools() {}
}

class BrowserWindow extends EventEmitter {
  constructor(opts = {}) {
    super()
    this.opts = opts
    this.webContents = new WebContents(this)
    this.destroyed = false
    BrowserWindow.all.push(this)
  }
  loadFile() { return Promise.resolve() }
  loadURL() { return Promise.resolve() }
  isDestroyed() { return this.destroyed }
  destroy() { this.destroyed = true; BrowserWindow.all = BrowserWindow.all.filter(w => w !== this) }
  focus() {}
  blur() {}
  show() {}
  hide() {}
  close() {}
  setTitle() {}
  getTitle() { return 'RoyalConsole' }
  getBounds() { return { x: 0, y: 0, width: 1300, height: 800 } }
  setBounds() {}
  setSize() {}
  getSize() { return [1300, 800] }
  center() {}
  isMinimized() { return false }
  isMaximized() { return true }
  maximize() {}
  unmaximize() {}
  restore() {}
  setMenuBarVisibility() {}
  setAutoHideMenuBar() {}
}
BrowserWindow.all = []
BrowserWindow.getAllWindows = () => BrowserWindow.all
BrowserWindow.getFocusedWindow = () => BrowserWindow.all[0] || null
BrowserWindow.fromWebContents = wc => BrowserWindow.all.find(w => w.webContents === wc) || null

/* ------------------------------------------------- crash parity (B-13) --- */
// Electron's main process survives an uncaught exception and shows an error
// dialog. Plain Node exits, which would kill every SSH session; keep running
// and report the error to the renderer instead.
const seenErrors = new Set()
function reportError(kind, err) {
  const msg = (err && err.stack) || String(err)
  console.error('[' + kind + ']', msg)
  if (seenErrors.has(msg)) return
  seenErrors.add(msg)
  try { bridge.sendToRenderer('main-error', [String(kind), String((err && err.message) || err)]) } catch {}
}
process.on('uncaughtException', err => reportError('uncaughtException', err))
process.on('unhandledRejection', err => reportError('unhandledRejection', err))

/* ----------------------------------------------------------------- ipc ----- */
const liveSids = new Set()
const ipcMain = {
  handle: (ch, fn) => {
    if (ch === 'open') {
      bridge.handle(ch, async (...a) => {
        const sid = await fn(...a)
        if (typeof sid === 'number') liveSids.add(sid)
        return sid
      })
    } else {
      bridge.handle(ch, fn)
    }
  },
  on: (ch, fn) => { bridge.onIpc(ch, fn) },
  once: (ch, fn) => {
    const wrap = (...a) => { bridge.removeListener('ipc:' + ch, wrap); fn(...a) }
    bridge.onIpc(ch, wrap)
  },
  removeListener: (ch, fn) => { bridge.removeListener('ipc:' + ch, fn) },
  removeAllListeners: ch => { if (ch) bridge.removeAllListeners('ipc:' + ch) },
  removeHandler: ch => { bridge.handlers.delete(ch) }
}

/* ------------------------------------------------------ renderer reset ---- */
// A new WebView means the previous renderer's tabs are gone. Electron would
// have destroyed its windows; here we close the shells that belonged to the
// previous page so Node does not keep orphaned PTYs open.
bridge.on('rendererReset', () => {
  for (const sid of liveSids) {
    try { bridge.emit('ipc:close', null, sid) } catch {}
  }
  liveSids.clear()
})

/* --------------------------------------------------------------- dialog ---- */
// Paths returned by showSaveDialog live in app-private cache; the matching
// content:// URI is remembered so fastGet can stream the file to SAF.
const safMap = new Map()

const dialog = {
  showSaveDialog: async (win, opts = {}) => {
    const r = await bridge.request('saveDialog', { defaultPath: opts && opts.defaultPath })
    if (!r || r.canceled || !r.filePath) return { canceled: true, filePaths: [] }
    if (r.uri) safMap.set(r.filePath, r.uri)
    return { canceled: false, filePath: r.filePath, filePaths: [r.filePath] }
  },
  showOpenDialog: async (win, opts = {}) => bridge.request('openDialog', opts || {}),
  showMessageBox: async (win, opts = {}) => bridge.request('messageBox', opts || {}),
  showErrorBox: (title, content) => bridge.request('errorBox', { title, content })
}

// Wrap ssh2's SFTP fastGet so a SAF proxy path is streamed to the chosen
// content:// URI once the transfer finishes.
try {
  const { Client } = require('ssh2')
  const origSftp = Client.prototype.sftp
  Client.prototype.sftp = function (cb) {
    return origSftp.call(this, (err, s) => {
      if (!err && s && !s.__rcWrapped) {
        const origFastGet = s.fastGet.bind(s)
        s.fastGet = (remotePath, localPath, cb2) => {
          const uri = safMap.get(localPath)
          if (!uri) return origFastGet(remotePath, localPath, cb2)
          origFastGet(remotePath, localPath, e => {
            if (e) { safMap.delete(localPath); return cb2(e) }
            bridge.request('safCopy', { path: localPath, uri })
              .then(() => cb2(null), err2 => cb2(err2))
              .finally(() => safMap.delete(localPath))
          })
        }
        s.__rcWrapped = true
      }
      cb(err, s)
    })
  }
} catch {}

/* ------------------------------------------------------------ safeStorage --- */
const KEY_FILE = path.join(USER_DATA, '.safekey')
function storageKey() {
  try { return fs.readFileSync(KEY_FILE) } catch {}
  const k = crypto.randomBytes(32)
  try { fs.writeFileSync(KEY_FILE, k, { mode: 0o600 }) } catch {}
  return k
}
const safeStorage = {
  isEncryptionAvailable: () => true,
  getSelectedStorageBackend: () => 'android-sandbox',
  encryptString(text) {
    const iv = crypto.randomBytes(12)
    const c = crypto.createCipheriv('aes-256-gcm', storageKey(), iv)
    const enc = Buffer.concat([c.update(String(text), 'utf8'), c.final()])
    return Buffer.concat([iv, c.getAuthTag(), enc])
  },
  decryptString(buf) {
    const b = Buffer.from(buf)
    if (b.length < 29) throw new Error('safeStorage: invalid payload')
    const iv = b.subarray(0, 12)
    const tag = b.subarray(12, 28)
    const enc = b.subarray(28)
    const d = crypto.createDecipheriv('aes-256-gcm', storageKey(), iv)
    d.setAuthTag(tag)
    return Buffer.concat([d.update(enc), d.final()]).toString('utf8')
  },
  setUsePlainTextEncryption: () => {}
}

/* ------------------------------------------------------------- clipboard ---- */
const clipboard = {
  writeText: text => bridge.request('clipboardWrite', String(text == null ? '' : text)),
  readText: () => bridge.request('clipboardRead'),
  writeBuffer: () => {},
  readBuffer: () => Buffer.alloc(0),
  clear: () => bridge.request('clipboardClear')
}

/* ----------------------------------------------------------------- shell ---- */
const shell = {
  openExternal: url => bridge.request('openExternal', String(url)),
  openPath: () => Promise.resolve(''),
  showItemInFolder: () => {}
}

/* ------------------------------------------------------------------ misc ---- */
const nativeTheme = new EventEmitter()
nativeTheme.shouldUseDarkColors = true
nativeTheme.themeSource = 'dark'

module.exports = {
  app,
  BrowserWindow,
  WebContents,
  ipcMain,
  ipcRenderer: {
    invoke: () => Promise.reject(new Error('ipcRenderer is only available in the renderer')),
    send: () => {},
    on: () => {}
  },
  contextBridge: { exposeInMainWorld: () => {} },
  dialog,
  safeStorage,
  clipboard,
  shell,
  nativeTheme,
  webUtils: { getPathForFile: f => (f && (f.path || f.name)) || '' },
  screen: { getPrimaryDisplay: () => ({ workAreaSize: { width: 1300, height: 800 } }) },
  Menu: { buildFromTemplate: () => ({ popup: () => {} }), setApplicationMenu: () => {} },
  Tray: class { constructor() {} setToolTip() {} setContextMenu() {} destroy() {} },
  Notification: class { constructor() {} show() {} close() {} },
  autoUpdater: { on: () => {}, checkForUpdates: () => {} },
  session: { defaultSession: { on: () => {}, setPermissionRequestHandler: () => {} } },
  // Internal helper for tests / diagnostics.
  __bridge: bridge
}
