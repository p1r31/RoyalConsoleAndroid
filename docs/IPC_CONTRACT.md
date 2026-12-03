# IPC contract (`src/preload.js` → `src/main.js`)

The Android port reproduces this contract exactly: same channel names, same
argument order, same payload shapes, same return values and the same
invoke/send/on semantics. The renderer code is unchanged.

## `ipcRenderer.invoke` channels (request → response, errors reject)

| Channel | Arguments | Returns | Main handler |
|---|---|---|---|
| `hosts` | — | `Host[]` (secret stripped, `hasSecret` added) | `ipcMain.handle('hosts')` |
| `host-save` | `h: object` | `Host` (public) | `host-save` |
| `host-del` | `id: string` | `undefined` | `host-del` |
| `connect` | `id: string` | `true` | `connect` |
| `disconnect` | `id: string` | `undefined` | `disconnect` |
| `run` | `id: string, cmd: string` | `{ code: number, out: string }` | `run` |
| `stats` | `id: string` | `{ consoles: { [name]: { created:number, cpu:number, ram:number } }, host: { cpu:number, used:number, total:number, disk:string } \| null }` | `stats` |
| `action` | `id: string, act: 'start'\|'stop'\|'kill'\|'send', c: { name, dir?, cmd?, stop?, text? }` | `{ code, out }` | `action` |
| `open` | `id: string, spec: string\|null\|{cmd}, cols: number, rows: number` | `sid: number` | `open` |
| `scroll` | `id: string, name: string, n: number` | `{code,out}` (errors swallowed) | `scroll` |
| `cancel` | `id: string, name: string` | `{code,out}` (errors swallowed) | `cancel` |
| `copy` | `text: string` | `undefined` | `copy` |
| `paste` | — | `string` | `paste` |
| `fs` | `id: string, op: string, ...args` | op-dependent (see below) | `fs` |

`fs` operations:

| `op` | args | returns |
|---|---|---|
| `home` | — | `string` (realpath of `.`) |
| `ls` | `dir: string` | `[{ name, dir, size, mtime }]` |
| `read` | `file: string` | `string` |
| `write` | `file: string, text: string` | `undefined` or `{ err: string }` (YAML validation) |
| `rename` | `from: string, to: string` | `undefined` |
| `upload` | `dir: string, files: string[]` | `undefined` |
| `download` | `file: string` | `undefined` |
| `rm` | `path: string` | `{ code, out }` |

## `ipcRenderer.send` channels (fire and forget)

| Channel | Arguments |
|---|---|
| `write` | `sid: number, data: string` |
| `resize` | `sid: number, cols: number, rows: number` |
| `close` | `sid: number` |

## `ipcRenderer.on` events (main → renderer)

| Channel | Arguments | When |
|---|---|---|
| `data` | `sid: number, chunk: string` | PTY output (stdout + stderr) |
| `exit` | `sid: number` | PTY stream closed |
| `host-closed` | `id: string` | SSH connection closed after being ready |
| `host-retry` | `id: string, attempt: number` | Connection attempt failed, retrying |

## Host object (`hosts.json`)

```json
{
  "id": "uuid",
  "name": "my server",
  "host": "example.com",
  "port": 22,
  "user": "root",
  "auth": "key" | "password" | "agent",
  "key": "/path/to/id_ed25519",
  "fp": "base64 sha256 of host key",
  "secret": "base64 safeStorage payload",
  "consoles": [{ "name": "survival", "group": "", "dir": "~/server", "cmd": "./start.sh", "stop": "stop" }],
  "groups": [{ "name": "survival", "match": "^survival\\d+$", "panel": "cd ~/server && ./manage.sh" }],
  "quick": ["say restart in 5 min"]
}
```

Public form returned to the renderer: same object without `secret`, plus
`hasSecret: boolean`.

## Android bridge mapping

| Electron | Android implementation |
|---|---|
| `ipcRenderer.invoke(ch, ...args)` | `window.api` → `window.RoyalAndroid.invoke(ch, argsJSON, cbId)` → Java bridge → Node `ipcMain.handle` handler → `window.__rcResolve(cbId, ok, json)` |
| `ipcRenderer.send(ch, ...args)` | `window.RoyalAndroid.send(ch, argsJSON)` → Node `ipcMain.on` handler |
| `webContents.send(ch, ...args)` | Node → Java socket → `evaluateJavascript("window.__rcEvt(...)")` → registered `api.on` listeners |
| `contextBridge.exposeInMainWorld('api', …)` | `WebViewCompat.addDocumentStartJavaScript` preload shim |

## Android bridge transport (0.2.4)

The channel names and payloads above are unchanged. The transport adds:

1. **Handshake.** Node connects to `127.0.0.1:<port>` and sends
   `{"t":"hello","token":"<hex>"}` as its first line. Java answers
   `{"t":"ready"}` only if the token equals the per-launch value (constant-time
   compare), otherwise it closes the socket. The token reaches Node only through
   the environment (`RC_BRIDGE_TOKEN`) and is deleted after being read.
2. **Renderer reset.** When a new renderer page loads, Java sends
   `{"t":"rendererReset"}`; the shim replays `ipc:close` for every session id it
   handed out to the previous page, so no orphaned PTY stays open.
3. **Framing.** JSON lines, UTF-8, 1 MiB cap per line on the Java side, 4 MiB on
   the Node side.
