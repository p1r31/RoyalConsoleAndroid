# Android adaptations

Every change forced by the Android platform is listed here. Nothing else was
changed: `src/main.js` runs unmodified, `src/renderer.js`, `src/index.html` and
`src/style.css` are loaded byte-for-byte, and every IPC channel keeps its name
and payload shape (`docs/IPC_CONTRACT.md`).

Legend: **Runtime** = invisible plumbing · **UI** = a visible control that had to
exist for a desktop feature to be usable on a phone · **Text** = added user-facing
string (also listed in `docs/strings_added.json`).

## 1. Runtime

| # | Area | Electron / Windows | Android implementation | Why |
|---|---|---|---|---|
| A-01 | App shell | Electron `BrowserWindow` 1300×800, auto-hidden menu bar, background `#14161a` | One `MainActivity` hosting a full-screen `WebView`, same background colour, same title `RoyalConsole` | Electron does not run on Android |
| A-02 | Main process | Node.js inside Electron | nodejs-mobile v18.20.4 `libnode.so` per ABI, started through a JNI bridge (`libroyalnode.so`) that calls `node::Start()` | Runs the **unmodified** `src/main.js` |
| A-03 | `require('electron')` | Electron built-ins | `node_modules/electron/index.js` shim (`app`, `BrowserWindow`, `ipcMain`, `dialog`, `safeStorage`, `clipboard`, `shell`) | Keeps `src/main.js` unchanged |
| A-04 | IPC | `ipcRenderer.invoke/send` + `contextBridge` | `@JavascriptInterface` (`window.RoyalAndroid`) → loopback TCP socket → Node; events go back with `evaluateJavascript` | WebView cannot load Electron's preload; channel names and payloads are identical |
| A-05 | `app.getPath('userData')` | `%APPDATA%/royalconsole` | `filesDir/royalconsole` | Same `hosts.json` file name and schema; a `hosts.json` can be copied between Windows and Android |
| A-06 | Default SSH key | `~/.ssh/id_ed25519` | `HOME` is set to `filesDir`, so the default key is `filesDir/.ssh/id_ed25519` | Android has no user home; the placeholder text `empty = ~/.ssh/id_ed25519` stays valid |
| A-07 | Secrets | Electron `safeStorage` (DPAPI) | AES-256-GCM with a 32-byte key generated on first run and stored in app-private storage (mode 0600) | DPAPI does not exist on Android. Windows-created secrets are machine-bound and cannot be decrypted anywhere else, exactly as on another Windows PC: `secretOf()` falls back to `{}` |
| A-08 | Clipboard | Electron `clipboard` | Android `ClipboardManager` through the bridge | Same `copy`/`paste` IPC channels |
| A-09 | Save dialog | `dialog.showSaveDialog` | SAF `ACTION_CREATE_DOCUMENT`; the chosen document is written by a `fastGet` wrapper after the transfer | Android has no filesystem save dialog. The default file name is preserved |
| A-10 | Open dialog / `webUtils.getPathForFile` | Electron dialog + path helper | Not needed: upload uses SAF and returns real cache paths | Drag & drop does not exist on touch |
| A-11 | Updater / installer | electron-builder + NSIS | Gradle APK/AAB; no auto-updater | Android handles installation/updates |
| A-12 | Single instance / tray | Windows tray | Foreground service (`specialUse`) with a persistent notification | Keeps SSH sessions alive in the background; replaces the tray |
| A-13 | Window close = quit | `window-all-closed` → quit | Back button moves the task to the back; the service keeps running | Android lifecycle; tmux keeps server state either way |

## 2. UI adaptations required by touch

| # | Feature | Adaptation |
|---|---|---|
| U-01 | Terminal input | **Extra keys row** (allowed addition): `Esc`, `Ctrl` (sticky), `Alt` (sticky), `Tab`, `↑ ↓ ← →`, `\|`, `~`, `/`, `-`, `PgUp`, `PgDn`, `Home`, `End`, plus `Copy`, `Paste`, `Sel`, `⌨`. Keys are injected as real `KeyboardEvent`s into xterm's textarea, so xterm's own key mapping (application cursor keys, modifyOtherKeys, the renderer's Ctrl+C guard) stays authoritative. |
| U-02 | Copy / paste | `Copy`/`Paste` buttons and long-press → `contextmenu` (same handler as right-click). Clipboard goes through the original `copy`/`paste` IPC. |
| U-03 | Text selection | xterm.js has no touch selection. A `Sel` toggle enables touch-drag selection over the active terminal; `Copy` sends it through the original `api.copy`. |
| U-04 | Soft keyboard | `windowSoftInputMode=adjustResize` + IME insets; `⌨` toggles the IME. The WebView resize triggers the original `window.resize` → `fit.fit()` → `api.resize()`. |
| U-05 | Files upload | Drag & drop is impossible: an `Upload` button is injected into the files toolbar, opens the SAF multi-picker and calls the original `api.fs(id,'upload',cwd,paths)`. |
| U-06 | Opening files | Double-click stays; on a touch screen a single tap also dispatches `dblclick`, so files open with one tap. |
| U-07 | Console reorder / panel resize | HTML5 drag & drop does not work with touch. Long-press on a console starts the original `dragstart`/`drop` handlers; the splitters get touch handlers that synthesize the original mouse events. Same persistence (`rc-order`, `rc-w`). |
| U-08 | SSH key import | Android has no accessible `~/.ssh`, so an `Import key` button is injected next to the **Private key file** field. It copies the chosen file into `filesDir/.ssh/` (mode 0600) and fills the field. The field itself still accepts a typed path. |
| U-09 | Back button | Closes the modal → closes the active tab → moves the app to the back. Sessions are never killed by Back. |
| U-10 | Rotation / theme change | `configChanges` keeps the Activity and WebView; xterm refits and the PTY is resized. |
| U-11 | Responsive layout | A viewport meta and a `<700px` media query: both panels start hidden, the header hint wraps to its own line, file rows wrap, modals use the screen width. Wide screens are unchanged. |
| U-12 | Zoom | The original Ctrl+= / Ctrl+- / Ctrl+0 shortcuts are kept and mapped to WebView zoom (same key handling, same intent). |
| U-13 | Desktop notification | `new Notification(...)` becomes an Android notification (POST_NOTIFICATIONS). Same title and body. |

## 3. Text and fonts

| # | Item | Adaptation |
|---|---|---|
| T-01 | Added strings | `Import key`, `Upload`, `RoyalConsole is running` (foreground notification), `Ctrl` / `Alt` / `Sel` / `Copy` / `Paste` / `⌨` (extra keys). Nothing was translated or reworded. Full list: `docs/strings_added.json`. |
| T-02 | UI font | The original CSS uses `Segoe UI, sans-serif`. Segoe UI is not licensed for redistribution, so the existing `sans-serif` fallback (Roboto on Android) is used. The CSS is untouched. |
| T-03 | Terminal font | `Cascadia Mono` is bundled from Microsoft's OFL release and registered under the same family name, so `Cascadia Mono, Consolas, monospace` keeps its intended look. |
| T-04 | Numbers / dates / RTL / encoding | Unchanged: the renderer's `toLocaleString()`, `Intl` number formatting and `dir="ltr"` are left as-is. |

## 4. Platform limitations kept explicit

| # | Item | Behaviour |
|---|---|---|
| L-01 | Agent login | The option and code path are unchanged. Android has no OpenSSH agent and no `SSH_AUTH_SOCK`, so it fails with the original ssh2 error, exactly as the Windows app does without a running agent. No password fallback was added. |
| L-02 | 16 KB page-size devices | Our `libroyalnode.so` is built with `-Wl,-z,max-page-size=16384`, and the APK passes `zipalign -c -P 16`. The prebuilt `libnode.so` from nodejs-mobile v18.20.4 is still 4 KB aligned, so on a 16 KB device it cannot load; the app detects `Os.sysconf(_SC_PAGESIZE) == 16384` and shows a clear message instead of waiting 30 s. 4 KB devices (including every ARMv7 device) are unaffected. |
| L-03 | Emulator verification | This sandbox has no KVM and not enough disk for an Android system image, so the APK could not be launched in an emulator here. The exact same JavaScript was executed under Node 18.20.4 against a real SSH/tmux server (35 automated checks). The APK's native link was verified (`libroyalnode.so` → `node::Start` exported by `libnode.so`, both ABIs present, APK signature verified). |

## 5. Files kept byte-identical

`src/index.html`, `src/style.css`, `src/renderer.js`, `src/main.js`,
`src/preload.js` (kept for reference; the WebView uses the injected preload),
`package-lock.json` versions (`ssh2` 1.16.0, `yaml` 2.6.1, `@xterm/xterm` 5.5.0,
`@xterm/addon-fit` 0.10.0).

## 6. Security hardening (0.2.4)

| # | Area | Implementation |
|---|---|---|
| S-01 | Loopback bridge authentication | A 32-byte random token is generated per process and handed to Node only through the environment (`RC_BRIDGE_TOKEN`). Node's first frame is `{"t":"hello","token":…}`; Java compares it in constant time, accepts exactly one connection, closes unauthenticated sockets after 3 s and caps frames at 1 MiB. The token is deleted from `process.env` after it is read. |
| S-02 | WebView origin lock | Only `https://appassets.androidplatform.net` is served (through `WebViewAssetLoader`); every other host gets a 403, navigation away is blocked, popups are disabled, mixed content is never allowed and the preload is injected only for the app origin. |
| S-03 | JS interface hygiene | Every `@JavascriptInterface` method catches `Throwable`, rejects oversized arguments (8 MiB) and reports failures back to the page instead of crashing the JavaBridge thread. |
| S-04 | SSH key import | Names are sanitized (`[A-Za-z0-9._-]`, ≤ 80 chars, traversal stripped), the destination is confined to `filesDir/.ssh`, the file is written to `*.tmp` and renamed, mode is `0600` (`S_IRUSR|S_IWUSR`, not the hex `0x600` bug), the directory is `0700`, the content must look like a key and is capped at 64 KiB. |
| S-05 | SAF copy | `safCopy` only accepts proxy files inside `cacheDir/saf`. |
| S-06 | External URLs | Only `http`, `https` and `mailto` may leave the app. |
| S-07 | Release signing | A release build without `ROYAL_KEYSTORE` fails instead of signing with the debug key. |
| S-08 | Supply chain | `fetch-native.sh` verifies the SHA-256 of the nodejs-mobile archive and of each extracted `libnode.so` against `libnode.sha256`; a tampered cache or library aborts the build. |
| S-09 | Recents privacy | On API 33+ the recents screenshot is disabled so terminal content is not shown in the task switcher. |

## 7. Lifecycle and robustness (0.2.4)

| # | Area | Implementation |
|---|---|---|
| R-01 | Runtime start | `NodeRuntime.bridge` is a lazy val, so the WebView can be configured before Node starts (the launch crash). Node boots on its own thread; the foreground service calls `startForeground` first. |
| R-02 | Relaunch | The connected state is a latch that stays open, so recreating the activity never waits 30 s. Each new renderer sends `rendererReset`, and the shim closes the PTYs that belonged to the previous page. |
| R-03 | Node crash | The shim installs `uncaughtException`/`unhandledRejection` handlers (Electron parity: keep running and report). If Node exits, pending bridge calls fail, a dialog offers Restart, and the process is restarted through `AlarmManager` + `Process.killProcess` (Node cannot restart in-process). |
| R-04 | SAF cancel | All pickers use `CompletableFuture<Uri?>`; cancel returns `{canceled:true}` instead of throwing `NullPointerException`. |
| R-05 | Alerts | Renderer notifications use a separate `royalconsole_alerts` channel, are dismissible and get a unique id per event; the foreground notification stays on the low-importance channel and has a Quit action. |
| R-06 | Doze | A partial wake lock and a Wi-Fi lock are held only while at least one SSH session is open, then released. The original 15 s keepalive is unchanged. |
| R-07 | Terminal floods | Output events are batched per frame and capped at 256 KB per flush; the rest is sent on the next tick. |
| R-08 | Version | `android/version.properties` is the single source (`VERSION_NAME=0.2.4`, `VERSION_BUILD=1`); Gradle computes `versionCode = major*1_000_000 + minor*10_000 + patch*100 + build` (20401) and the shim reads `rc-version.json`. |

## 8. Icon

The launcher icon is original artwork: a crown whose base carries a `>_`
prompt, using the app background `#14161a` and the accent `#5aa0f0` from
`src/style.css`. It ships as an adaptive icon (background, foreground,
monochrome), legacy PNGs for API 24/25, a white notification silhouette, a
512 px store image and the Electron `build/icon.png`. Source: `design/icon.svg`,
preview: `design/preview.png`.
