# Parity matrix — RoyalConsole v0.2.3 → Android 0.2.4

Evidence labels (mandatory vocabulary, see `skills/honest-reporting-and-evidence`):

| Label | Meaning |
|---|---|
| DEVICE | ran on a physical Android phone |
| EMULATOR | ran on an Android emulator |
| HARNESS | ran the original `renderer.js` + `main.js` + `ssh2` on desktop Node 18.20.4 against a real sshd + tmux |
| STATIC | verified by reading code/config or by compiling |
| UNVERIFIED | not checked in this environment |

Tested build: `app-release.apk` SHA-256
`4973dd977dc5f5696afa82c254df644f03fbb0f14e1763c1b859ff8dd1e43c6a`,
versionName `0.2.4`, versionCode `20401`, signed with certificate SHA-256
`63d49e0fa9930577baae4191a7d5fce91492b74abd0bb718d456559627664d58`.

Environment used for the HARNESS label: Node **18.20.4** (the nodejs-mobile
version), Chromium 1200 (Playwright), OpenSSH `sftp-server` + tmux 3.5a on a
local paramiko SSH server. **No emulator or device run was possible in this
sandbox** (no KVM; every emulator image was killed by the 4 GB memory cgroup
during boot). Device-only rows are therefore UNVERIFIED, not PASS.

## Summary

| Label | Rows |
|---|---|
| DEVICE | 0 |
| EMULATOR | 0 |
| HARNESS | 44 |
| STATIC | 47 |
| UNVERIFIED | 15 |
| **Total** | **106** |

## Hosts

| ID | Feature | Implemented in | How verified | Label | Evidence | Notes |
|---|---|---|---|---|---|---|
| F-001 | `hosts.json`, 2-space JSON | `RC_USER_DATA` = `filesDir/royalconsole`, original `cfgFile()` | `test-features`: host saved, file inspected | HARNESS | android/tests/test-features.py | |
| F-002 | Missing/corrupt file → empty list | Original `loadHosts()` | Fresh userData in every HARNESS run | HARNESS | android/tests/test-desktop.py | |
| F-003 | Add-host form | Original `hostForm()` | `test-features`: add host through the form | HARNESS | android/tests/test-features.py | |
| F-004 | Field visibility per auth | Original `form()` | Code read | STATIC | src/renderer.js | |
| F-005 | Edit host | Original `data-edit` | `test-features`: rename through the form | HARNESS | android/tests/test-features.py | |
| F-006 | Delete host | Original `host-del` | Code read | STATIC | src/main.js | |
| F-007 | UUID id | Original `crypto.randomUUID()` | `test-features`: 36-char id | HARNESS | android/tests/test-features.py | |
| F-008 | Secrets encrypted | AES-256-GCM shim, key file in app-private storage | Code read + round-trip in `test-bridge` env | STATIC | android/nodejs-shim/electron/index.js | B-24: key is not Keystore-wrapped |
| F-009 | `hasSecret` | Original `pub()` | Code read | STATIC | src/main.js | |
| F-010 | "saved, leave empty to keep" | Original `saved()` | Code read | STATIC | src/renderer.js | |
| F-011 | fp reset on host/port change | Original `host-save` | Code read | STATIC | src/main.js | |
| F-012 | Host list + status dot | Original `renderSide()` | `test-desktop` + `test-mobile` | HARNESS | android/tests/test-desktop.py | |
| F-013 | Click host to connect | Original `toggleHost()` | `test-desktop`: `.dot.ok` | HARNESS | android/tests/test-desktop.py | |

## SSH connection

| ID | Feature | Implemented in | How verified | Label | Evidence | Notes |
|---|---|---|---|---|---|---|
| F-014 | Key login, default `~/.ssh/id_ed25519` | `HOME` = `filesDir` | `test-desktop`: ed25519 login | HARNESS | android/tests/test-desktop.py | |
| F-015 | Password + keyboard-interactive | Original `authOf()` | Code read | STATIC | src/main.js | Not exercised (test server is pubkey-only) |
| F-016 | Agent login | Original `authOf()` | Code read | STATIC | src/main.js | No SSH agent on Android; same error path as Windows without an agent |
| F-017 | Key passphrase | Original `authOf()` | Code read | STATIC | src/main.js | |
| F-018 | Port/keepalive/readyTimeout | Original `dial()` | Code read | STATIC | src/main.js | |
| F-019 | TOFU fingerprint | Original `hostVerifier` | Code read + first-connect fingerprint written | STATIC | src/main.js | |
| F-020 | 3 retries + `host-retry` | Original `connect()` | Code read | STATIC | src/main.js | |
| F-021 | One connection per host | Original `conns` | `test-desktop`: two tabs, one host | HARNESS | android/tests/test-desktop.py | |
| F-022 | `disconnect` | Original | `test-desktop`: click host again | HARNESS | android/tests/test-desktop.py | |
| F-023 | `host-closed` → reconnect | Original | Code read | STATIC | src/main.js | |
| F-024 | Error toasts | Original | Code read | STATIC | src/renderer.js | |

## Consoles and actions

| ID | Feature | Implemented in | How verified | Label | Evidence | Notes |
|---|---|---|---|---|---|---|
| F-025 | Console form | Original `consoleForm()` | Code read | STATIC | src/renderer.js | |
| F-026 | Definitions + live tmux | Original `consolesOf()` | `test-desktop`: both listed | HARNESS | android/tests/test-desktop.py | |
| F-027 | Group by field/regex | Original `groupOf()` | Code read | STATIC | src/renderer.js | |
| F-028 | Group header UI | Original | Code read | STATIC | src/renderer.js | |
| F-029 | Collapsible groups | Original `rc-col` | Code read | STATIC | src/renderer.js | |
| F-030 | Add/edit/remove console | Original | Code read | STATIC | src/renderer.js | |
| F-031 | Add/edit/delete group | Original | Code read | STATIC | src/renderer.js | |
| F-032 | Start tmux session | Original `action.start` | `test-features`: `tmux ls` shows session | HARNESS | android/tests/test-features.py | |
| F-033 | Stop command | Original `action.stop` | `test-features`: `capture-pane` shows `stop` | HARNESS | android/tests/test-features.py | |
| F-034 | Kill session | Original `action.kill` | `test-features`: session disappears | HARNESS | android/tests/test-features.py | |
| F-035 | Send command | Original `action.send` | `test-features`: broadcast text arrives | HARNESS | android/tests/test-features.py | |
| F-036 | Restart sequence | Original `act('restart')` | Code read | STATIC | src/renderer.js | |
| F-037 | Result toasts | Original | Code read | STATIC | src/renderer.js | |
| F-038 | Send command input | Original `#cmd` | Code read | STATIC | src/renderer.js | |
| F-039 | Quick commands | Original | Code read | STATIC | src/renderer.js | |
| F-040 | Crashed badge + notification | Original + Android alert channel | Code read | UNVERIFIED | android/.../Notifier.kt | Device notification not observed |
| F-041 | Crashed badge clears | Original | Code read | STATIC | src/renderer.js | |

## Stats

| ID | Feature | Implemented in | How verified | Label | Evidence | Notes |
|---|---|---|---|---|---|---|
| F-042 | STATS every 3 s | Original `STATS` | `test-desktop`: parsed values | HARNESS | android/tests/test-desktop.py | |
| F-043 | CPU/RAM/uptime/status | Original `renderInfo()` | `test-desktop`: Running/CPU/Uptime | HARNESS | android/tests/test-desktop.py | |
| F-044 | Host footer | Original `renderFoot()` | `test-desktop`: CPU/RAM/Disk | HARNESS | android/tests/test-desktop.py | |
| F-045 | Stats cache | Original `rc-cache` | Code read | STATIC | src/renderer.js | |
| F-046 | Reconnect on poll failure | Original | Code read | STATIC | src/renderer.js | |

## Tabs and terminals

| ID | Feature | Implemented in | How verified | Label | Evidence | Notes |
|---|---|---|---|---|---|---|
| F-047 | Tabs, close with x | Original | `test-desktop`: tab opens | HARNESS | android/tests/test-desktop.py | |
| F-048 | xterm 5.5, Cascadia Mono 13 | Bundled xterm + OFL font | Code read + asset hash | STATIC | android/tests | Font file bundled |
| F-049 | Fit addon | Original + resize | `test-mobile`: terminal fills viewport | HARNESS | android/tests/test-mobile.py | |
| F-050 | tmux attach | Original `open` | `test-desktop`: attach renders | HARNESS | android/tests/test-desktop.py | |
| F-051 | Shell PTY | Original `open` | `test-desktop`: shell tab | HARNESS | android/tests/test-desktop.py | |
| F-052 | Panel PTY | Original `open` | Code read | STATIC | src/main.js | |
| F-053 | Input write | Original `write` | `test-desktop`: typed command runs | HARNESS | android/tests/test-desktop.py | |
| F-054 | Resize | Original `resize` | Code read | UNVERIFIED | src/main.js | Real IME resize UNVERIFIED |
| F-055 | Close stream | Original `close` | Code read | STATIC | src/main.js | |
| F-056 | Output streaming | Original `data` | `test-desktop`: output appears | HARNESS | android/tests/test-desktop.py | |
| F-057 | Exit + Enter reconnect | Original | Code read | STATIC | src/renderer.js | |
| F-058 | Attach failure message | Original | Code read | STATIC | src/renderer.js | |
| F-059 | connecting/reconnecting | Original | `test-desktop`: "connecting…" | HARNESS | android/tests/test-desktop.py | |
| F-060 | Ctrl+C copy-only in consoles | Original handler + extra keys | `test-mobile`: key dispatch path | HARNESS | android/tests/test-mobile.py | Sticky Ctrl + IME not device-tested |
| F-061 | Copy/paste | Android clipboard bridge | `test-mobile`: selection → clipboard | HARNESS | android/tests/test-mobile.py | Real clipboard toast UNVERIFIED |
| F-062 | Wheel → tmux copy-mode | Original | Code read | UNVERIFIED | src/renderer.js | Touch scroll not device-tested |
| F-063 | Ctrl+1..9/Tab/W | Original + extra keys | Code read | UNVERIFIED | src/renderer.js | Hardware keyboard UNVERIFIED |
| F-064 | Tab state preserved | Original | `test-desktop`: switch tabs | HARNESS | android/tests/test-desktop.py | |

## Files

| ID | Feature | Implemented in | How verified | Label | Evidence | Notes |
|---|---|---|---|---|---|---|
| F-065 | Files tab | Original `openFiles` | `test-features` + `test-mobile` | HARNESS | android/tests/test-features.py | |
| F-066 | Home + path bar | Original | `test-features`: home listing | HARNESS | android/tests/test-features.py | |
| F-067 | Listing size/mtime | Original | `test-features` | HARNESS | android/tests/test-features.py | |
| F-068 | Dirs first | Original | `test-features` | HARNESS | android/tests/test-features.py | |
| F-069 | Double-click open | Original + tap adaptation | `test-features`: dblclick opens | HARNESS | android/tests/test-features.py | |
| F-070 | Text extensions | Original `TXT` | Code read | STATIC | src/renderer.js | |
| F-071 | 5 MB limit | Original | Code read | STATIC | src/renderer.js | |
| F-072 | Editor save/Ctrl+S/Tab/Back | Original | `test-features`: edit + save | HARNESS | android/tests/test-features.py | |
| F-073 | YAML validation | Original `FS.write` | Code read | STATIC | src/main.js | |
| F-074 | Rename/delete | Original | `test-features` | HARNESS | android/tests/test-features.py | |
| F-075 | `rm -rf --` | Original | `test-features`: file removed | HARNESS | android/tests/test-features.py | |
| F-076 | Download via save dialog | SAF + `fastGet` shim | Code read | UNVERIFIED | android/.../SafHelper.kt | Real SAF save UNVERIFIED |
| F-077 | Upload | SAF picker + `fastPut` | `test-mobile`: Upload button; proxy path logic | UNVERIFIED | android/tests/test-mobile.py | Real SAF upload UNVERIFIED |
| F-078 | Error toasts | Original | Code read | STATIC | src/renderer.js | |
| F-079 | Drag-drop highlight | N/A on touch (Upload button) | `test-mobile`: Upload button present | HARNESS | android/tests/test-mobile.py | Documented in ADAPTATIONS |

## Broadcast

| ID | Feature | Implemented in | How verified | Label | Evidence | Notes |
|---|---|---|---|---|---|---|
| F-080 | Broadcast modal | Original | `test-features` | HARNESS | android/tests/test-features.py | |
| F-081 | All/None/counter | Original | `test-features`: "N selected" | HARNESS | android/tests/test-features.py | |
| F-082 | History + remembered selection | Original | Code read | STATIC | src/renderer.js | |
| F-083 | Delay | Original | Code read | STATIC | src/renderer.js | |
| F-084 | Validation toasts | Original | Code read | STATIC | src/renderer.js | |
| F-085 | Send + summary | Original | `test-features`: command delivered | HARNESS | android/tests/test-features.py | |

## Panels, layout, persistence

| ID | Feature | Implemented in | How verified | Label | Evidence | Notes |
|---|---|---|---|---|---|---|
| F-086 | Resizable panels | Original + touch drag | Code read | UNVERIFIED | android/preload-android.js | Touch drag UNVERIFIED |
| F-087 | Hide/show panels | Original | `test-mobile`: ☰ toggles | HARNESS | android/tests/test-mobile.py | |
| F-088 | Search filter | Original | Code read | STATIC | src/renderer.js | |
| F-089 | A-Z / custom sort | Original | Code read | STATIC | src/renderer.js | |
| F-090 | Drag reorder | Original + long-press drag | Code read | UNVERIFIED | android/preload-android.js | Touch reorder UNVERIFIED |
| F-091 | Collapsible sections | Original | Code read | STATIC | src/renderer.js | |
| F-092 | Auto-reconnect open hosts | Original | Code read | STATIC | src/renderer.js | |
| F-093 | Toasts 6 s | Original | `test-desktop`: toasts observed | HARNESS | android/tests/test-desktop.py | |
| F-094 | Zoom shortcuts | JS key handler → WebView zoom | Code read | UNVERIFIED | android/preload-android.js | Hardware keyboard UNVERIFIED |
| F-095 | Title/background | Activity + WebView | `aapt2` label, colors | STATIC | android | |
| F-096 | Close quits | Android back/home | `test-mobile`: back semantics in JS | UNVERIFIED | android/preload-android.js | Device back button UNVERIFIED |

## Android integration

| ID | Feature | Implemented in | How verified | Label | Evidence | Notes |
|---|---|---|---|---|---|---|
| A-001 | Universal APK, 2 ABIs | abiFilters + per-ABI libnode | `aapt2 dump badging`: `arm64-v8a` + `armeabi-v7a` | STATIC | release APK | |
| A-002 | Node runtime + IPC bridge | `libroyalnode.so` → `node::Start`, token bridge | `readelf` link + `test-bridge.js` + HARNESS | HARNESS | android/tests/test-bridge.js | Not run on a device |
| A-003 | Renderer in WebView | `WebViewAssetLoader` + preload | Asset hashes equal `src/` | STATIC | release APK | Not rendered on a device |
| A-004 | Soft keyboard / IME | `adjustResize` + insets | Code read | UNVERIFIED | android/.../MainActivity.kt | UNVERIFIED on device |
| A-005 | Extra keys row | Preload bar | `test-mobile`: 20 keys, `~` reaches tmux | HARNESS | android/tests/test-mobile.py | |
| A-006 | SSH key import | SAF picker + 0600 | JVM `safeName` tests + code read | UNVERIFIED | android/app/src/test | Real picker UNVERIFIED |
| A-007 | Foreground notification | `NodeService` | Code read | UNVERIFIED | android/.../NodeService.kt | Device UNVERIFIED |
| A-008 | Back semantics | `__rcBack` | `test-mobile`: JS path | UNVERIFIED | android/preload-android.js | Device back UNVERIFIED |
| A-009 | Rotation/lifecycle | `configChanges` | Code read | UNVERIFIED | AndroidManifest.xml | UNVERIFIED on device |
| A-010 | UI text identical | `strings_original.json` | 120/120 strings present in source | STATIC | docs/strings_original.json | |

## Known gaps (not verified here)

- No emulator or device run: the sandbox has no KVM and its 4 GB memory cgroup
  killed every Android image during boot (API 24/26/30/35, x86_64 and arm64).
- SAF pickers (key import, save, upload) on a real device, notification
  channels, foreground service, wake/Wi-Fi locks, recents privacy, IME
  behaviour, rotation and process death are UNVERIFIED.
- ARMv7 runtime: only static proof (both ABIs present and linked).
- 16 KB page devices: our `libroyalnode.so` is 16 KB-aligned (`zipalign -P 16`
  passes), but the prebuilt `libnode.so` is 4 KB-aligned; it will fail to load on
  a 16 KB device. The app detects the page size and shows a clear message.