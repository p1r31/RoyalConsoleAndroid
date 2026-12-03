# RoyalConsole for Android

A universal Android APK (arm64-v8a **and** armeabi-v7a) that runs the original
RoyalConsole v0.2.3 Electron app unchanged: the renderer is the original
HTML/CSS/JS inside a WebView and the main process is the original `main.js`
running on an embedded Node.js (nodejs-mobile).

Current version: **0.2.4** (`android/version.properties`).

## Requirements

- JDK 17
- Android SDK: `platform-tools`, `platforms;android-35`, `build-tools;35.0.0`,
  `cmake;3.22.1`, `ndk;27.0.12077973`
- Node.js 18+ and npm (used by `sync-assets.sh` at build time)

## Build

```bash
cd android

# 1. one-time: fetch + verify libnode.so (SHA-256 pinned in libnode.sha256)
bash fetch-native.sh

# 2. build the universal APK (arm64-v8a + armeabi-v7a)
./gradlew assembleRelease
#   -> app/build/outputs/apk/release/app-release.apk

# signed release: export the keystore variables first
export ROYAL_KEYSTORE=/path/release.jks
export ROYAL_STORE_PASSWORD=... ROYAL_KEY_ALIAS=royalconsole ROYAL_KEY_PASSWORD=...
./gradlew assembleRelease

# emulator build (adds x86_64)
./gradlew assembleDebug -Px86
```

`preBuild` runs `fetch-native.sh` (verifies the nodejs-mobile archive and each
`libnode.so` against `libnode.sha256`) and `sync-assets.sh` (`npm ci --omit=dev`
from the committed lockfile, copies only runtime files, prunes tests/docs,
writes `rc-version.json` and `rc-assets.sha256`). Nothing generated is
committed: `app/src/main/assets/` and `app/src/main/jniLibs/` are git-ignored.

A release build **fails** when `ROYAL_KEYSTORE` is unset; it never signs with
the debug key.

## Tests

```bash
# JVM unit tests (names, JSON, URL allow-list)
./gradlew testDebugUnitTest

# Node bridge tests (token handshake, disconnect, renderer reset)
node tests/test-bridge.js

# HARNESS: original renderer + main.js against a real sshd + tmux
pip install paramiko playwright && playwright install chromium
npm --prefix tests install
export RC_TEST=/tmp/rc-test RC_HOSTKEY=/tmp/rc-test/ssh_host_ed25519_key
# create /tmp/rc-test/ssh/id_ed25519 + authorized_keys + ssh_host_ed25519_key
python3 tests/test-desktop.py
python3 tests/test-features.py
python3 tests/test-mobile.py
```

See `tests/README.md` for the full setup and the optional environment variables.

## Install

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

Android 7.0 (API 24) or newer.

## Using a private key

The app's home is its private files directory, so the default key path is
`~/.ssh/id_ed25519` *inside the app*. Two ways to provide a key:

1. **Import key** — edit a host, press **Import key** next to *Private key
   file*, pick the key file (OpenSSH/PEM ed25519, RSA or ECDSA). It is copied
   into the app's `.ssh` folder with mode 0600.
2. Type an absolute path in the field.

`hosts.json` uses the same schema as the Windows app, so a copy from
`%APPDATA%/royalconsole/hosts.json` works for host, port, user, consoles,
groups and quick commands. Stored passwords/passphrases are encrypted per
machine and are not portable between Windows and Android.

## Project layout

```
android/
  app/src/main/java/ir/royalland/console/
    MainActivity.kt     WebView, origin lock, back handling, restart dialog
    NodeService.kt      foreground service, Quit action
    NodeRuntime.kt      boots nodejs-mobile off the main thread
    Bridge.kt           authenticated loopback JSON bridge
    WebBridge.kt        @JavascriptInterface exposed to the renderer
    SafHelper.kt        SAF pickers (save/upload/key import)
    Notifier.kt         foreground + alert notifications
    Names.kt            pure filename/URL helpers (unit-tested)
  app/src/main/cpp/     JNI bridge calling node::Start
  nodejs-shim/electron/ the `electron` module shim used by main.js
  preload-android.js    renderer-side preload shim + mobile controls
  design/               icon source, preview, generator
  tests/                Node bridge tests + HARNESS suites
  scripts/              prune helper
```

## License

The original RoyalConsole sources keep their license. Third-party notices:
`../docs/THIRD_PARTY_NOTICES.md`.
