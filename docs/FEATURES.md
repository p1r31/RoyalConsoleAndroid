# RoyalConsole — Feature Inventory (source of truth: v0.2.3)

Source analyzed: `git clone https://github.com/RoyalLandMc/RoyalConsole` at tag `v0.2.3`
(commit `8f61a57`), byte-identical to `resources/app.asar` extracted from the
reference installer `RoyalConsole-Setup-0.2.3.exe` (all five files under `src/`
compared equal). The inventory below is derived line by line from `src/main.js`,
`src/preload.js`, `src/renderer.js`, `src/index.html` and `src/style.css`.

Legend: `[M]` main process, `[R]` renderer, `[P]` preload, `[U]` UI text.

## 1. Hosts

| ID | Feature | Where |
|---|---|---|
| F-001 | Hosts persisted in `hosts.json` under `app.getPath('userData')` (Windows: `%APPDATA%/royalconsole/hosts.json`), JSON with 2-space indentation | `[M]` `cfgFile/loadHosts/saveHosts` |
| F-002 | Missing/corrupt `hosts.json` is treated as an empty list (no crash) | `[M]` `loadHosts` try/catch |
| F-003 | Add host form: Name, Address, Port, User, "Login with" (key / password / agent), "Private key file", "Key passphrase", "Password" | `[R]` `hostForm` |
| F-004 | Host form field visibility follows "Login with": key → key + passphrase; password → password; agent → none | `[R]` `form()` + `data-show` |
| F-005 | Edit host (same form, prefilled) from the host row's `edit` label | `[R]` `data-edit` |
| F-006 | Delete host (removes from list and closes its connection) | `[M]` `host-del` |
| F-007 | New host gets a UUID (`crypto.randomUUID()`) | `[M]` `host-save` |
| F-008 | Secrets (password / passphrase) are never stored in clear text: encrypted with Electron `safeStorage`, base64 in `secret`; the plaintext fields are removed from the saved object | `[M]` `host-save`, `secretOf` |
| F-009 | A saved host reports `hasSecret: true` instead of the secret | `[M]` `pub` |
| F-010 | When editing a host, the password/passphrase placeholders read "saved, leave empty to keep" when a secret exists | `[R]` `saved()` |
| F-011 | Changing host or port invalidates the stored host fingerprint (`fp`) and closes the old connection | `[M]` `host-save` |
| F-012 | Hosts are listed in the left sidebar with a status dot (ok / bad / warn+pulse) and an `edit` label | `[R]` `renderSide` |
| F-013 | Clicking a host connects it; clicking again disconnects | `[R]` `toggleHost` |

## 2. SSH connection

| ID | Feature | Where |
|---|---|---|
| F-014 | Key login is the default: `~/.ssh/id_ed25519` when the host has no key path | `[M]` `authOf` |
| F-015 | Password login with keyboard-interactive fallback (`tryKeyboard`, answers every prompt with the password) | `[M]` `authOf`, `keyboard-interactive` |
| F-016 | Agent login (`\\.\pipe\openssh-ssh-agent` on Windows, `$SSH_AUTH_SOCK` elsewhere) | `[M]` `authOf` |
| F-017 | Key passphrase support | `[M]` `authOf` |
| F-018 | Connection settings: port (default 22), `keepaliveInterval: 15000`, `keepaliveCountMax: 4`, `readyTimeout: 30000` | `[M]` `dial` |
| F-019 | TOFU host-key verification: SHA-256 fingerprint stored in `fp` on first connect; mismatch rejects the connection | `[M]` `hostVerifier` |
| F-020 | Retry up to 3 attempts with backoff `1500 * i` ms; emits `host-retry` with the attempt number; no retry for authentication / verification / ENOENT / passphrase / encrypted / agent errors | `[M]` `connect` |
| F-021 | One connection per host, shared by all sessions (promise memoised in `conns`) | `[M]` `connect` |
| F-022 | `disconnect` ends the connection | `[M]` `disconnect` |
| F-023 | Connection close emits `host-closed`, which marks all tabs of that host pending and reconnects | `[M]` `dial` close handler |
| F-024 | Error messages surface as toasts prefixed with the host name | `[R]` `connectHost` |

## 3. Consoles (tmux) and actions

| ID | Feature | Where |
|---|---|---|
| F-025 | Console definitions stored on the host: `name`, `group`, `dir`, `cmd`, `stop` | `[R]` `consoleForm` |
| F-026 | Consoles are listed under their host, merged with sessions actually running in tmux | `[R]` `consolesOf` |
| F-027 | Groups: explicit `group` field on a console, or regex `match` on the host's `groups` | `[R]` `groupOf` |
| F-028 | Group header shows a caret, the group name, a `running/total` counter, a `panel` label when a panel command exists and an `edit` label | `[R]` `renderSide` |
| F-029 | Groups are collapsible; state persisted in `localStorage` (`rc-col`) | `[R]` `data-g` click |
| F-030 | Add console / edit console / remove console | `[R]` `data-add`, `act('edit')`, `act('remove')` |
| F-031 | Add group / edit group / delete group (empty name deletes) | `[R]` `data-addg`, `data-gedit` |
| F-032 | Start: `tmux new -d -s <name> -c <dir> <cmd>` | `[M]` `action.start` |
| F-033 | Stop: `tmux send-keys -t <name> <stop> Enter` | `[M]` `action.stop` |
| F-034 | Kill: `tmux kill-session -t <name>` | `[M]` `action.kill` |
| F-035 | Send command: `tmux send-keys -t <name> -l <text> && tmux send-keys -t <name> Enter` | `[M]` `action.send` |
| F-036 | Restart = stop, wait up to 30 s for the session to disappear, kill, then start | `[R]` `act('restart')` |
| F-037 | Result toast: `<name>: <action> sent` on success, command output on failure | `[R]` `act` |
| F-038 | "Send command" input in the details panel (Enter sends) | `[R]` `#cmd`, `#info.onkeydown` |
| F-039 | Quick commands per host: add, run, remove (`x`) | `[R]` `data-q`, `data-qx` |
| F-040 | Crashed detection: a console that was running and disappeared is badged `crashed`, and a desktop notification "X on Y stopped" is shown | `[R]` `poll` |
| F-041 | The crashed badge clears when the console reappears or the item is clicked | `[R]` `poll`, `#side.onclick` |

## 4. Stats / monitoring

| ID | Feature | Where |
|---|---|---|
| F-042 | Stats command run on the host every 3 s (tmux session list + per-session CPU/RAM + host CPU/RAM/disk) | `[M]` `STATS`, `[R]` `poll` |
| F-043 | Per-console CPU %, RAM MB, uptime (`Xh Ym`), status Running/Stopped | `[R]` `renderInfo` |
| F-044 | Host footer: name · address, CPU %, RAM used/total GB (1 decimal), Disk % | `[R]` `renderFoot` |
| F-045 | Stats are cached per host (`rc-cache`) so the list is usable while offline/stale | `[R]` `cache` |
| F-046 | Connection loss during polling → toast "X: connection lost, reconnecting" and automatic reconnect | `[R]` `poll` catch |

## 5. Tabs and terminals

| ID | Feature | Where |
|---|---|---|
| F-047 | Each open console/shell/panel is a tab (`host / name`), closable with `x` or middle click | `[R]` `openTab`, `closeTab` |
| F-048 | Terminal: xterm.js 5.5, `Cascadia Mono, Consolas, monospace`, 13 px, scrollback 10000, background `#14161a` | `[R]` `openTab` |
| F-049 | Fit addon recalculates cols/rows on open, activation and window resize | `[R]` `fit.fit()` |
| F-050 | Opening a console attaches tmux with `tmux set -q -t <name> status off \; attach -t <name>` on a PTY (`xterm-256color`) | `[M]` `open` |
| F-051 | Opening a shell opens a plain shell PTY | `[M]` `open` |
| F-052 | Panel tabs run the panel command on a PTY | `[M]` `open`, `[R]` `data-panel` |
| F-053 | Input is sent to the session (`write`), including the tab's own SSH channel | `[M]` `write` |
| F-054 | Resize sends `setWindow(rows, cols, 0, 0)` | `[M]` `resize` |
| F-055 | Closing a tab closes its stream | `[M]` `close` |
| F-056 | Terminal output and stderr are streamed to the tab (`data`) | `[M]` `open` |
| F-057 | Stream exit prints "Disconnected. Press Enter to reconnect." and Enter re-attaches | `[R]` `api.on('exit')`, `onData` |
| F-058 | Connect/attach failures print the error in the terminal plus "press Enter to retry" | `[R]` `attach` |
| F-059 | "connecting…" / "reconnecting…" messages | `[R]` `openTab`, `reattach` |
| F-060 | Ctrl+C in server consoles only copies (never stops the server); with no selection it toasts "Nothing selected. Ctrl+C is blocked in server consoles so the server is not stopped by accident." | `[R]` `attachCustomKeyEventHandler` |
| F-061 | Copy on Ctrl+C/Ctrl+Shift+C and right-click; paste on Ctrl+V and right-click; "Copied" toast | `[R]` `copy`, `paste` |
| F-062 | Mouse wheel scrolls tmux history via `tmux copy-mode` (`scroll-up`/`scroll-down`), cancelling copy-mode on input | `[R]` `attachCustomWheelEventHandler`, `[M]` `scroll`/`cancel` |
| F-063 | Ctrl+1..9 switches tabs, Ctrl+Tab / Ctrl+PageUp / Ctrl+PageDown cycle, Ctrl+W closes | `[R]` document keydown |
| F-064 | Tab state (scrollback, cursor) is preserved while switching | `[R]` `activate` (hide/show only) |

## 6. Files (SFTP)

| ID | Feature | Where |
|---|---|---|
| F-065 | Files tab per host, opened from the sidebar | `[R]` `openFiles` |
| F-066 | Starts at the remote home, path bar with Up / Refresh, Enter navigates | `[R]` `ls` |
| F-067 | Directory listing with type (📁/📄), size (B / KB / MB) and localised mtime | `[R]` `ls`, `fsize` |
| F-068 | Directories sort first, then name (locale compare) | `[R]` `ls` |
| F-069 | Double-click opens a directory or a text file; other files toast "Not a text file" | `[R]` `ondblclick`, `TXT` |
| F-070 | Text extensions: yml, yaml, json, txt, properties, sh, log, php, conf, cfg, toml, ini, md | `[R]` `TXT` |
| F-071 | Files larger than 5 MB are refused ("File too large") | `[R]` `edit` |
| F-072 | Editor: Save button, Ctrl+S saves, Tab inserts two spaces, Back returns to the list | `[R]` `edit` |
| F-073 | YAML files are validated before saving; the parse error is shown, otherwise "saved" | `[M]` `FS.write`, `[R]` `save` |
| F-074 | Rename (form prefilled) and Delete (confirm) | `[R]` `data-f=mv`, `data-f=rm` |
| F-075 | Delete runs `rm -rf -- <path>` | `[M]` `fs` handler |
| F-076 | Download: save dialog with the file name, then `fastGet` | `[M]` `FS.download` |
| F-077 | Upload: drop files onto the list, each is `fastPut` into the current directory | `[M]` `FS.upload`, `[R]` `ondrop` |
| F-078 | Upload/download errors are toasted | `[R]` `fail` |
| F-079 | Drag & drop visual feedback (`.drop`) | `[R]` `ondragover/leave` |

## 7. Broadcast

| ID | Feature | Where |
|---|---|---|
| F-080 | Broadcast button opens a modal listing every running console of connected hosts, grouped, with host and group checkboxes | `[R]` `#bc.onclick` |
| F-081 | Select all / none, live "N selected" counter, group/host tri-state checkboxes | `[R]` `sync`, `onchange` |
| F-082 | Command input with the last 15 commands as a datalist; selection remembered (`rc-bc`, `rc-bc-sel`) | `[R]` `store` |
| F-083 | Optional delay in seconds between consoles | `[R]` `#bcd` |
| F-084 | Validation toasts: "Connect to a host first", "Type a command", "Pick at least one console" | `[R]` |
| F-085 | Sends `tmux send-keys` per selected console; summary "Sent to N/M console(s)" | `[R]` |

## 8. Panels, layout, persistence

| ID | Feature | Where |
|---|---|---|
| F-086 | Resizable left sidebar and right info panel (drag), 140–600 px, persisted (`rc-w`) | `[R]` `.split` handlers |
| F-087 | Hide/show sidebar (☰) and info panel (▤), persisted (`rc-ui`) | `[R]` `applyUi` |
| F-088 | Sidebar search filters consoles by substring | `[R]` `#q.oninput` |
| F-089 | Sort A-Z (natural, numeric) or custom order, persisted (`rc-sort`) | `[R]` `sortMode`, `nat` |
| F-090 | Drag & drop reorders consoles (custom order persisted in `rc-order`) | `[R]` `dragstart/drop` |
| F-091 | Collapsible detail sections, state persisted (`rc-closed`) | `[R]` `toggle` listener |
| F-092 | Open hosts are auto-reconnected at startup (`rc-open`) | `[R]` `openHosts` |
| F-093 | Toasts for errors and info, auto-dismiss after 6 s | `[R]` `toast` |
| F-094 | Window zoom shortcuts: Ctrl+= / Ctrl++ / Ctrl+NumpadAdd zoom in, Ctrl+- / Ctrl+_ / Ctrl+NumpadSubtract out, Ctrl+0 reset (clamped ±5, steps of 0.5) | `[M]` `before-input-event` |
| F-095 | App title "RoyalConsole", background `#14161a`, menu bar auto-hidden, 1300×800 default size | `[M]` `BrowserWindow` |
| F-096 | Single instance: closing the window quits the app | `[M]` `window-all-closed` |

## 9. IPC contract (preload → main)

`hosts`, `saveHost`, `delHost`, `connect`, `disconnect`, `run`, `stats`, `action`,
`open`, `write`, `resize`, `close`, `scroll`, `cancel`, `copy`, `paste`, `fs`,
`pathOf`, `on` — see `IPC_CONTRACT.md`.
