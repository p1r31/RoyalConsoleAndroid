# Dependencies (v0.2.3, from package-lock.json)

## Runtime dependencies

| Package | Version | Type | Android usability |
|---|---|---|---|
| `@xterm/xterm` | 5.5.0 | pure JS (browser bundle) | unchanged, loaded by WebView |
| `@xterm/addon-fit` | 0.10.0 | pure JS (browser bundle) | unchanged |
| `ssh2` | 1.16.0 | pure JS + optional native addons | pure-JS path; `cpu-features`, `nan`, `buildcheck` are not shipped (ssh2 loads them in try/catch) |
| `yaml` | 2.6.1 | pure JS | unchanged |
| `asn1` | 0.2.6 | pure JS (ssh2) | unchanged |
| `tweetnacl` | 0.14.5 | pure JS (ssh2) | unchanged |
| `bcrypt-pbkdf` | 1.0.2 | pure JS (ssh2) | unchanged |
| `safer-buffer` | 2.1.2 | pure JS (ssh2) | unchanged |

## Dev dependencies (desktop build only, not shipped)

| Package | Version | Why not on Android |
|---|---|---|
| `electron` | ^33.2.1 | Electron does not run on Android; replaced by nodejs-mobile + WebView + the `electron` shim |
| `electron-builder` | ^25.1.8 | replaced by Gradle (`assembleRelease`) |

## Native runtime added for Android

| Component | Version | ABI | Notes |
|---|---|---|---|
| `libnode.so` (nodejs-mobile) | v18.20.4 | arm64-v8a, armeabi-v7a, x86_64 (debug only) | runs the unmodified `src/main.js`; SHA-256 verified by `android/fetch-native.sh` |
| `libc++_shared.so` | NDK r27d | same | C++ runtime required by `libnode.so` |
| `libroyalnode.so` (this port) | — | same | JNI bridge calling `node::Start` |

## Node built-ins used by the original code

`fs`, `path`, `os`, `crypto`, `net` (via ssh2), `stream`, `events`, `util`,
`buffer`, `child_process` (not used), `assert` (via ssh2). All available in
nodejs-mobile v18.20.4.


## 0.2.4 note

`android/app/src/main/assets/nodejs-project/node_modules` is **generated at
build time** by `android/sync-assets.sh` (`npm ci --omit=dev` from the committed
`package-lock.json`, then `android/scripts/prune-nodejs-project.sh`); it is not
committed. The APK ships 207 runtime files (down from ~430 in 0.2.3).
