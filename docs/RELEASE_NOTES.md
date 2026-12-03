# RoyalConsole 0.2.4 for Android

A maintenance release of the Android port of RoyalConsole 0.2.3. It fixes the
launch crash, a relaunch hang, a crash when cancelling any file dialog, an SSH
key import that produced unreadable keys, and a set of security and lifecycle
issues found in the first Android build.

## What changed

- **Launch crash (B-01).** The WebView was configured before the Node runtime
  existed. The bridge is now created lazily and Node boots on its own thread.
- **Relaunch hang (B-09).** The "Node connected" state was a one-shot token that
  the first launch consumed; relaunching after swiping the app away waited 30 s
  and never loaded the UI. The state is now a latch that stays open, and a new
  renderer closes the previous page's shells.
- **File-dialog crash (B-17).** Cancelling the key-import, save or upload picker
  offered `null` to a `LinkedBlockingQueue` and crashed the app. Pickers now use
  `CompletableFuture` and cancel cleanly.
- **SSH key import (B-02/B-18).** `chmod(0x600)` set the wrong bits (hex 600 =
  octal 3000), so imported keys were unreadable. Keys are now written with
  `0600` (`S_IRUSR|S_IWUSR`), names are sanitized and confined, content is
  validated and capped at 64 KiB.
- **Bridge authentication (B-04).** Any app on the device could connect to the
  loopback port and run commands on the user's servers. The bridge now requires
  a per-launch token, accepts one connection and closes unauthenticated sockets.
- **WebView lockdown (B-05/B-19/B-20).** Only the app origin loads, other hosts
  are blocked, popups are disabled, JS-interface calls cannot crash the process,
  and a dead WebView renderer is recreated.
- **Release signing (B-06).** A release build without a keystore now fails
  instead of signing with the debug key.
- **Notifications (B-10).** Console-stopped alerts are dismissible and separate
  from the foreground notification, which gains a Quit action.
- **Lifecycle (B-12/B-13/B-21/B-22/B-25).** Foreground service promotion happens
  first, Node exceptions are handled like Electron's, a stopped runtime offers
  Restart, wake/Wi-Fi locks are held only while sessions are open, and recents
  screenshots are disabled on API 33+.
- **Build (B-03/B-07/B-08/B-32–B-38).** Verified nodejs-mobile download, single
  version source (0.2.4 / 20401), 16 KB linker flags for our library, generated
  assets instead of committed `node_modules`, pruned runtime, new icon.

## Verification (honest labels)

| Check | Result | Label |
|---|---|---|
| Release APK signature | v2, one signer, not the debug key | STATIC |
| ABIs in the APK | `arm64-v8a`, `armeabi-v7a` only | STATIC |
| `zipalign -c -P 16 -v 4` | passes (APK zip alignment) | STATIC |
| Version | versionName 0.2.4, versionCode 20401 | STATIC |
| Original renderer/main process byte-identical in the APK | verified by SHA-256 | STATIC |
| Node bridge handshake, token, disconnect, reset | 6/6 checks (`test-bridge.js`) | HARNESS |
| Full renderer + main.js against sshd + tmux | 35/35 checks (`test-desktop.py`, `test-features.py`, `test-mobile.py`) | HARNESS |
| Pure helpers (names, JSON, URL allow-list) | 8/8 JVM tests | STATIC |
| Cold launch on a device/emulator | **not run** | UNVERIFIED |
| SAF pickers, notifications, foreground service, wake locks, IME, rotation | **not run** | UNVERIFIED |
| ARMv7 runtime | **not run** (static ABI proof only) | UNVERIFIED |
| 16 KB page device | **not run** (prebuilt `libnode.so` is 4 KB aligned) | UNVERIFIED |

No emulator or device was available in the build environment (no KVM; the 4 GB
memory cgroup killed every Android image during boot). The HARNESS checks run
the exact JavaScript that ships in the APK, on the same Node version (18.20.4),
against a real OpenSSH `sftp-server` and tmux.

## Install

```bash
adb install -r RoyalConsole-0.2.4-android-universal.apk
```

Android 7.0 (API 24) or newer. On first launch allow notifications (the
foreground service notification); the app works without them.

Signing certificate SHA-256:
`63d49e0fa9930577baae4191a7d5fce91492b74abd0bb718d456559627664d58`

Verify the download:

```bash
sha256sum -c SHA256SUMS.txt
```

## Known limitations

- 16 KB page-size devices cannot load the bundled Node runtime; the app detects
  this and explains it.
- Agent login needs an SSH agent socket, which Android does not provide.
- Doze/OEM background kills can still drop long sessions; the app re-attaches
  tmux when it comes back, but no API guarantees survival on every device.
- The safe-storage key lives in app-private storage (not hardware-backed).
- Node 18 is end-of-life upstream; it is pinned because nodejs-mobile ships it.
