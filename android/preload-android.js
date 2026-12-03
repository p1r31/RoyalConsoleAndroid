/*
 * RoyalConsole Android preload shim.
 *
 * Replaces Electron's preload/contextBridge inside the WebView. It exposes the
 * exact same `window.api` surface (same names, arguments and return values) and
 * adds only the mobile controls that Android requires (on-screen keys, touch
 * selection, file upload, back-button semantics). Everything else is the
 * untouched renderer from src/renderer.js.
 */
;(function () {
  'use strict'

  var seq = 0
  var pending = {}

  /* Responsive defaults for phones (desktop layout is untouched on wide
     screens): start with both panels hidden, the original toggles still work. */
  try {
    var smallScreen = (window.screen && window.screen.width < 700) || window.innerWidth < 700
    if (!localStorage.getItem('rc-ui') && smallScreen) {
      localStorage.setItem('rc-ui', JSON.stringify({ noside: true, noinfo: true }))
    }
  } catch (e) {}
  ;(function addViewport() {
    var vp = document.querySelector('meta[name=viewport]')
    if (vp) return
    vp = document.createElement('meta')
    vp.name = 'viewport'
    vp.content = 'width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no'
    var head = document.head || document.documentElement
    if (head) head.appendChild(vp)
    else document.addEventListener('DOMContentLoaded', function () { document.head.appendChild(vp) })
  })()
  var handlers = {}
  var lastFs = { id: null, cwd: null }
  var terms = []
  window.__rcTerms = terms
  var stickyCtrl = false
  var stickyAlt = false
  var selectMode = false
  var touchSel = null

  /* ------------------------------------------------------------ bridge ---- */
  window.__rcResolve = function (id, ok, json) {
    var p = pending[id]
    if (!p) return
    delete pending[id]
    var val
    if (ok) {
      try { val = json ? JSON.parse(json) : undefined } catch (e) { val = undefined }
      p.resolve(val)
    } else {
      p.reject(new Error(typeof json === 'string' ? json : 'bridge error'))
    }
  }

  function emit(ch, args) {
    ;(handlers[ch] || []).forEach(function (f) {
      try { f.apply(null, args) } catch (e) { console.error(e) }
    })
  }

  window.__rcEvt = function (ch, json) {
    var args = []
    try { args = JSON.parse(json || '[]') } catch (e) {}
    emit(ch, args)
  }

  window.__rcEvtBatch = function (arr) {
    if (!arr) return
    for (var i = 0; i < arr.length; i++) {
      var ch = arr[i][0], args = arr[i][1] || []
      emit(ch, args)
    }
  }

  window.__rcKeyPicked = function (token, json) {
    var cb = pendingKeys[token]
    delete pendingKeys[token]
    if (!cb) return
    var path = ''
    try { path = JSON.parse(json || '""') || '' } catch (e) {}
    cb(path)
  }
  var pendingKeys = {}

  window.__rcFilesPicked = function (token, json) {
    var cb = pendingFiles[token]
    delete pendingFiles[token]
    if (!cb) return
    var paths = []
    try { paths = JSON.parse(json || '[]') } catch (e) {}
    cb(paths)
  }

  var pendingFiles = {}

  function invoke(ch) {
    var args = Array.prototype.slice.call(arguments, 1)
    return new Promise(function (resolve, reject) {
      var id = String(++seq)
      pending[id] = { resolve: resolve, reject: reject }
      try {
        window.RoyalAndroid.invoke(ch, JSON.stringify(args), id)
      } catch (e) {
        delete pending[id]
        reject(e)
      }
    })
  }

  function send(ch) {
    var args = Array.prototype.slice.call(arguments, 1)
    try { window.RoyalAndroid.send(ch, JSON.stringify(args)) } catch (e) { console.error(e) }
  }

  /* --------------------------------------------------------------- api ----- */
  window.api = {
    hosts: function () { return invoke('hosts') },
    saveHost: function (h) { return invoke('host-save', h) },
    delHost: function (id) { return invoke('host-del', id) },
    connect: function (id) { return invoke('connect', id) },
    disconnect: function (id) { return invoke('disconnect', id) },
    run: function (id, cmd) { return invoke('run', id, cmd) },
    stats: function (id) { return invoke('stats', id) },
    action: function (id, act, c) { return invoke('action', id, act, c) },
    open: function (id, name, cols, rows) { return invoke('open', id, name, cols, rows) },
    write: function (sid, d) { send('write', sid, d) },
    resize: function (sid, c, rw) { send('resize', sid, c, rw) },
    close: function (sid) { send('close', sid) },
    scroll: function (id, name, n) { return invoke('scroll', id, name, n) },
    cancel: function (id, name) { return invoke('cancel', id, name) },
    copy: function (t) { return invoke('copy', t) },
    paste: function () { return invoke('paste') },
    fs: function (id, op) {
      var a = Array.prototype.slice.call(arguments, 2)
      if (op === 'ls') { lastFs.id = id; lastFs.cwd = a[0] }
      return invoke.apply(null, ['fs', id, op].concat(a))
    },
    pathOf: function (f) { return (f && (f.path || f.name)) || '' },
    on: function (ch, f) { (handlers[ch] || (handlers[ch] = [])).push(f) }
  }

  /* -------------------------------------------------------- notification --- */
  function RcNotification(title, opts) {
    if (window.RoyalAndroid && window.RoyalAndroid.notify) {
      try { window.RoyalAndroid.notify(String(title), (opts && opts.body) || '') } catch (e) {}
    }
  }
  RcNotification.permission = 'granted'
  RcNotification.requestPermission = function (cb) { if (cb) cb('granted'); return Promise.resolve('granted') }
  try { window.Notification = RcNotification } catch (e) {}

  /* --------------------------------------------------------- terminals ----- */
  function wrapTerminal(Orig) {
    if (!Orig || Orig.__rcWrapped) return Orig
    var Wrapped = function (opts) {
      var t = new Orig(opts)
      terms.push(t)
      return t
    }
    Wrapped.prototype = Orig.prototype
    Wrapped.__rcWrapped = true
    try { Object.setPrototypeOf(Wrapped, Orig) } catch (e) {}
    return Wrapped
  }
  ;(function interceptTerminal() {
    var current = window.Terminal
    if (current) { window.Terminal = wrapTerminal(current); return }
    try {
      Object.defineProperty(window, 'Terminal', {
        configurable: true,
        enumerable: true,
        get: function () { return current },
        set: function (v) { current = wrapTerminal(v) }
      })
    } catch (e) {}
  })()

  function activeTerm() {
    for (var i = terms.length - 1; i >= 0; i--) {
      var t = terms[i]
      var el = t && t.element
      if (!el) continue
      var box = el.closest ? el.closest('.term') : null
      if (box && !box.hidden && box.offsetWidth > 0) return t
    }
    return terms.length ? terms[terms.length - 1] : null
  }

  /* --------------------------------------------------------- extra keys ---- */
  function dispatchKey(spec) {
    var t = activeTerm()
    if (!t) return
    try { t.focus() } catch (e) {}
    var el = document.activeElement
    if (!el || el === document.body || el === document.documentElement) el = t.textarea || t.element
    if (!el) return
    var ev = new KeyboardEvent('keydown', {
      key: spec.key,
      code: spec.code,
      bubbles: true,
      cancelable: true,
      ctrlKey: !!spec.ctrl || stickyCtrl,
      altKey: !!spec.alt || stickyAlt,
      shiftKey: !!spec.shift,
      metaKey: false,
      repeat: false
    })
    Object.defineProperty(ev, 'keyCode', { get: function () { return spec.keyCode } })
    Object.defineProperty(ev, 'which', { get: function () { return spec.keyCode } })
    el.dispatchEvent(ev)
    stickyCtrl = false
    stickyAlt = false
    updateSticky()
  }

  var KEYS = [
    { k: 'Esc', key: 'Escape', code: 'Escape', keyCode: 27, label: 'Esc' },
    { k: 'Ctrl', sticky: 'ctrl', label: 'Ctrl' },
    { k: 'Alt', sticky: 'alt', label: 'Alt' },
    { k: 'Tab', key: 'Tab', code: 'Tab', keyCode: 9, label: 'Tab' },
    { k: 'Up', key: 'ArrowUp', code: 'ArrowUp', keyCode: 38, label: '↑' },
    { k: 'Down', key: 'ArrowDown', code: 'ArrowDown', keyCode: 40, label: '↓' },
    { k: 'Left', key: 'ArrowLeft', code: 'ArrowLeft', keyCode: 37, label: '←' },
    { k: 'Right', key: 'ArrowRight', code: 'ArrowRight', keyCode: 39, label: '→' },
    { k: 'Pipe', key: '|', code: 'Backslash', keyCode: 220, label: '|' },
    { k: 'Tilde', key: '~', code: 'Backquote', keyCode: 192, shift: true, label: '~' },
    { k: 'Slash', key: '/', code: 'Slash', keyCode: 191, label: '/' },
    { k: 'Minus', key: '-', code: 'Minus', keyCode: 189, label: '-' },
    { k: 'PgUp', key: 'PageUp', code: 'PageUp', keyCode: 33, label: 'PgUp' },
    { k: 'PgDn', key: 'PageDown', code: 'PageDown', keyCode: 34, label: 'PgDn' },
    { k: 'Home', key: 'Home', code: 'Home', keyCode: 36, label: 'Home' },
    { k: 'End', key: 'End', code: 'End', keyCode: 35, label: 'End' }
  ]

  function updateSticky() {
    var bar = document.getElementById('rc-keys')
    if (!bar) return
    var c = bar.querySelector('[data-sticky=ctrl]')
    var a = bar.querySelector('[data-sticky=alt]')
    if (c) c.classList.toggle('on', stickyCtrl)
    if (a) a.classList.toggle('on', stickyAlt)
  }

  function copySelection() {
    var t = activeTerm()
    if (!t) return
    var s = t.getSelection()
    if (!s) return
    window.api.copy(s)
    t.clearSelection()
  }

  function pasteClipboard() {
    window.api.paste().then(function (s) {
      if (!s) return
      var t = activeTerm()
      if (t) t.paste(s)
    })
  }

  function buildKeys() {
    var center = document.getElementById('center')
    if (!center || document.getElementById('rc-keys')) return
    var bar = document.createElement('div')
    bar.id = 'rc-keys'
    var html = ''
    KEYS.forEach(function (k) {
      html += '<button type="button" data-k="' + k.k + '"' + (k.sticky ? ' data-sticky="' + k.sticky + '"' : '') + '>' + k.label + '</button>'
    })
    html += '<button type="button" data-k="Copy">Copy</button>'
    html += '<button type="button" data-k="Paste">Paste</button>'
    html += '<button type="button" data-k="Select" id="rc-sel">Sel</button>'
    html += '<button type="button" data-k="Kbd" id="rc-kbd">⌨</button>'
    bar.innerHTML = html
    bar.addEventListener('mousedown', function (e) { e.preventDefault() })
    bar.addEventListener('click', function (e) {
      var b = e.target.closest('button')
      if (!b) return
      var k = b.dataset.k
      if (k === 'Ctrl') { stickyCtrl = !stickyCtrl; updateSticky(); return }
      if (k === 'Alt') { stickyAlt = !stickyAlt; updateSticky(); return }
      if (k === 'Copy') { copySelection(); return }
      if (k === 'Paste') { pasteClipboard(); return }
      if (k === 'Select') {
        selectMode = !selectMode
        b.classList.toggle('on', selectMode)
        if (!selectMode && touchSel) { touchSel = null }
        return
      }
      if (k === 'Kbd') {
        try { window.RoyalAndroid.toggleKeyboard() } catch (err) {}
        return
      }
      var spec = KEYS.filter(function (x) { return x.k === k })[0]
      if (spec) dispatchKey(spec)
    })
    center.appendChild(bar)
    updateSticky()
  }

  /* --------------------------------------------------------- touch select -- */
  function cellOf(t, ev) {
    var el = t.element
    if (!el) return { col: 0, row: 0 }
    var r = el.getBoundingClientRect()
    var x = ev.clientX - r.left
    var y = ev.clientY - r.top
    var cw = r.width / Math.max(1, t.cols)
    var chh = r.height / Math.max(1, t.rows)
    return {
      col: Math.max(0, Math.min(t.cols - 1, Math.floor(x / cw))),
      row: Math.max(0, Math.min(t.rows - 1, Math.floor(y / chh)))
    }
  }

  function selectRange(t, a, b) {
    var buf = t.buffer.active
    var base = buf.viewportY || 0
    var ar = base + a.row, br = base + b.row
    var cols = t.cols
    var start = ar * cols + a.col
    var end = br * cols + b.col
    if (end < start) { var tmp = start; start = end; end = tmp }
    try { t.select(start % cols, Math.floor(start / cols), end - start + 1) } catch (e) {}
  }

  function onTermTouch(e) {
    var t = activeTerm()
    if (!t || !selectMode) return
    if (e.target.closest && e.target.closest('#rc-keys')) return
    if (e.type === 'touchstart') {
      var c = cellOf(t, e.changedTouches[0])
      touchSel = { start: c, last: c }
      selectRange(t, c, c)
      e.preventDefault()
    } else if (e.type === 'touchmove' && touchSel) {
      var c2 = cellOf(t, e.changedTouches[0])
      touchSel.last = c2
      selectRange(t, touchSel.start, c2)
      e.preventDefault()
    } else if (e.type === 'touchend' && touchSel) {
      e.preventDefault()
    }
  }

  /* ------------------------------------------------------- long-press menu - */
  function onLongPress(e) {
    if (e.pointerType === 'mouse') return
    var term = e.target.closest && e.target.closest('.term')
    if (!term || term.hidden) return
    var t = activeTerm()
    if (!t || (t.element && !term.contains(t.element))) return
    var startX = e.clientX, startY = e.clientY
    var timer = setTimeout(function () {
      var ev = new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: startX, clientY: startY, button: 2 })
      ;(e.target.closest('.term') || e.target).dispatchEvent(ev)
    }, 550)
    var clear = function () { clearTimeout(timer) }
    window.addEventListener('pointerup', clear, { once: true })
    window.addEventListener('pointermove', function (ev) {
      if (Math.abs(ev.clientX - startX) > 12 || Math.abs(ev.clientY - startY) > 12) clear()
    }, { once: true })
  }

  /* ------------------------------------------------------------ upload ----- */
  function addUploadButton() {
    var bar = document.querySelector('#terms .fbar')
    if (!bar || bar.querySelector('[data-rc-upload]')) return
    var ref = bar.querySelector('[data-f=ref]')
    if (!ref) return
    var b = document.createElement('button')
    b.type = 'button'
    b.setAttribute('data-rc-upload', '1')
    b.textContent = 'Upload'
    b.onclick = function (ev) {
      ev.preventDefault()
      var token = String(++seq)
      pendingFiles[token] = function (paths) {
        if (!paths.length || !lastFs.id || lastFs.cwd == null) return
        window.api.fs(lastFs.id, 'upload', lastFs.cwd, paths).then(function () {
          var r = document.querySelector('#terms .fbar [data-f=ref]')
          if (r) r.click()
        }, function (err) {
          window.dispatchEvent(new CustomEvent('rc-toast', { detail: String(err && err.message || err) }))
        })
      }
      try { window.RoyalAndroid.pickFiles(token) } catch (err) { delete pendingFiles[token] }
    }
    ref.parentNode.insertBefore(b, ref.nextSibling)
  }

  function addImportKeyButton() {
    var modal = document.getElementById('modal')
    if (!modal || modal.hidden) return
    var input = modal.querySelector('input[name=key]')
    if (!input || modal.querySelector('#rc-import-key')) return
    var b = document.createElement('button')
    b.type = 'button'
    b.id = 'rc-import-key'
    b.textContent = 'Import key'
    b.style.marginTop = '4px'
    b.onclick = function (ev) {
      ev.preventDefault()
      var token = String(++seq)
      pendingKeys[token] = function (path) {
        if (path) input.value = path
      }
      try { window.RoyalAndroid.pickKey(token) } catch (err) { delete pendingKeys[token] }
    }
    input.parentNode.insertBefore(b, input.nextSibling)
  }

  function watchKeyForm() {
    var modal = document.getElementById('modal')
    if (!modal) return
    var mo = new MutationObserver(addImportKeyButton)
    mo.observe(modal, { childList: true, subtree: true, attributes: true })
  }

  function watchFiles() {
    var termsEl = document.getElementById('terms')
    if (!termsEl) return
    var mo = new MutationObserver(addUploadButton)
    mo.observe(termsEl, { childList: true, subtree: true })
  }

  /* ----------------------------------------------------------- touch dnd --- */
  function enableTouchDrag() {
    var dragSrc = null
    var timer = null
    var tree = document.getElementById('tree')
    if (!tree) return
    tree.addEventListener('touchstart', function (e) {
      var item = e.target.closest('[data-n][draggable]')
      if (!item) return
      timer = setTimeout(function () {
        dragSrc = item
        item.classList.add('dragover')
        try {
          item.dispatchEvent(new DragEvent('dragstart', { bubbles: true, cancelable: true, dataTransfer: new DataTransfer() }))
        } catch (err) {}
      }, 500)
    }, { passive: true })
    tree.addEventListener('touchmove', function (e) {
      if (!dragSrc) return
      e.preventDefault()
      var t = e.changedTouches[0]
      var el = document.elementFromPoint(t.clientX, t.clientY)
      var item = el && el.closest ? el.closest('[data-n][draggable]') : null
      document.querySelectorAll('.dragover').forEach(function (x) { if (x !== item) x.classList.remove('dragover') })
      if (item && item !== dragSrc) item.classList.add('dragover')
    }, { passive: false })
    tree.addEventListener('touchend', function (e) {
      if (timer) clearTimeout(timer)
      if (!dragSrc) return
      var t = e.changedTouches[0]
      var el = document.elementFromPoint(t.clientX, t.clientY)
      var item = el && el.closest ? el.closest('[data-n][draggable]') : null
      if (item && item !== dragSrc) {
        try {
          item.dispatchEvent(new DragEvent('drop', { bubbles: true, cancelable: true, dataTransfer: new DataTransfer() }))
        } catch (err) {}
      }
      try { dragSrc.dispatchEvent(new DragEvent('dragend', { bubbles: true })) } catch (err) {}
      dragSrc.classList.remove('dragover')
      dragSrc = null
    })
  }

  function enableTouchResize() {
    document.querySelectorAll('.split').forEach(function (s) {
      if (s.__rcTouch) return
      s.__rcTouch = true
      s.addEventListener('touchstart', function (e) {
        e.preventDefault()
        var t = e.changedTouches[0]
        var down = new MouseEvent('mousedown', { bubbles: true, cancelable: true, clientX: t.clientX, clientY: t.clientY, button: 0 })
        s.dispatchEvent(down)
        var move = function (ev) {
          var tt = ev.changedTouches[0]
          document.dispatchEvent(new MouseEvent('mousemove', { bubbles: true, clientX: tt.clientX, clientY: tt.clientY }))
        }
        var up = function (ev) {
          var tt = ev.changedTouches[0]
          document.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, clientX: tt.clientX, clientY: tt.clientY }))
          document.removeEventListener('touchmove', move)
          document.removeEventListener('touchend', up)
        }
        document.addEventListener('touchmove', move, { passive: false })
        document.addEventListener('touchend', up)
      }, { passive: false })
    })
  }

  function tapToOpenFiles() {
    var termsEl = document.getElementById('terms')
    if (!termsEl) return
    termsEl.addEventListener('click', function (e) {
      if (!window.matchMedia || !window.matchMedia('(pointer: coarse)').matches) return
      var row = e.target.closest('.frow')
      if (!row || e.target.dataset.f) return
      var ev = new MouseEvent('dblclick', { bubbles: true, cancelable: true, clientX: e.clientX, clientY: e.clientY })
      row.dispatchEvent(ev)
    })
  }

  /* -------------------------------------------------------------- back ----- */
  window.__rcBack = function () {
    var m = document.getElementById('modal')
    if (m && !m.hidden) {
      var c = m.querySelector('#cancel') || m.querySelector('#bcx')
      if (c) { c.click(); return true }
      m.hidden = true
      return true
    }
    var tabs = document.querySelectorAll('#tabs .tab')
    if (tabs.length) {
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'w', code: 'KeyW', keyCode: 87, which: 87, ctrlKey: true, bubbles: true, cancelable: true }))
      return true
    }
    return false
  }

  /* ------------------------------------------------------------- zoom ------ */
  document.addEventListener('keydown', function (e) {
    if (!(e.ctrlKey || e.metaKey) || e.altKey) return
    var k = e.key, c = e.code
    if (k === '=' || k === '+' || c === 'Equal' || c === 'NumpadAdd') {
      e.preventDefault(); try { window.RoyalAndroid.zoom(1) } catch (err) {}
    } else if (k === '-' || k === '_' || c === 'Minus' || c === 'NumpadSubtract') {
      e.preventDefault(); try { window.RoyalAndroid.zoom(-1) } catch (err) {}
    } else if (k === '0' || c === 'Digit0' || c === 'Numpad0') {
      e.preventDefault(); try { window.RoyalAndroid.zoom(0) } catch (err) {}
    }
  }, true)

  /* --------------------------------------------------------------- boot ---- */
  function boot() {
    buildKeys()
    watchFiles()
    watchKeyForm()
    tapToOpenFiles()
    enableTouchDrag()
    enableTouchResize()
    var termsEl = document.getElementById('terms')
    if (termsEl) {
      termsEl.addEventListener('touchstart', onTermTouch, { passive: false })
      termsEl.addEventListener('touchmove', onTermTouch, { passive: false })
      termsEl.addEventListener('touchend', onTermTouch, { passive: false })
      termsEl.addEventListener('pointerdown', onLongPress, { passive: true })
    }
    window.addEventListener('resize', enableTouchResize)
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', boot)
  else boot()

  /* Styles for the added controls only; the original stylesheet is untouched. */
  var style = document.createElement('style')
  style.textContent = [
    "@font-face{font-family:'Cascadia Mono';src:url('../fonts/CascadiaMono.ttf') format('truetype');font-weight:100 900;font-style:normal;font-display:swap}",
    '#rc-keys{display:grid;grid-template-columns:repeat(10,minmax(0,1fr));gap:3px;padding:4px;background:var(--p1);border-top:1px solid var(--bd);flex:none}',
    '#rc-keys button{min-width:0;padding:7px 2px;font-size:11px;line-height:1;border-radius:4px}',
    '#rc-keys button.on{border-color:var(--ac);color:var(--ac);background:#1f3550}',
    '#rc-sel.on{background:#1f3550}',
    '.term{touch-action:auto}',
    '@media (max-width:700px){header{flex-wrap:wrap;row-gap:2px}header .muted{order:9;flex-basis:100%;white-space:normal;line-height:1.2}#modal form{width:auto;max-width:calc(100vw - 24px)}#modal .bc{width:auto;max-width:calc(100vw - 24px)}#side,#info{max-width:78vw}.frow{grid-template-columns:1fr auto;row-gap:2px}.frow .fact{grid-column:1/-1;justify-content:flex-start;visibility:visible;gap:14px}.frow .muted:nth-child(3){display:none}}'
  ].join('\n')
  function addStyle() {
    var root = document.head || document.documentElement
    if (root) root.appendChild(style)
    else document.addEventListener('DOMContentLoaded', function () { document.head.appendChild(style) })
  }
  addStyle()

  /* A sticky Ctrl/Alt also applies to the next key typed on the soft keyboard. */
  document.addEventListener('keydown', function (e) {
    if (!stickyCtrl && !stickyAlt) return
    var t = e.target
    if (!t || !t.classList || !t.classList.contains('xterm-helper-textarea')) return
    try {
      if (stickyCtrl) Object.defineProperty(e, 'ctrlKey', { get: function () { return true } })
      if (stickyAlt) Object.defineProperty(e, 'altKey', { get: function () { return true } })
    } catch (err) {}
    stickyCtrl = false
    stickyAlt = false
    updateSticky()
  }, true)
})()
