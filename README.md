# RoyalConsole

SSH console and server monitor for Windows. Every server runs in a tmux session on its host; RoyalConsole lists them, attaches to their consoles in tabs, and shows CPU, RAM and uptime.

![RoyalConsole with sample servers](docs/preview.png)

*The screenshot uses sample data.*

```
npm install
npm start
npm run dist   # dist/RoyalConsole-Setup-*.exe
```

Hosts are saved in `%APPDATA%/royalconsole/hosts.json`. Key login only (default `~/.ssh/id_ed25519`).

Releases: bump `version` in `package.json` and push to main, then run the **Release** workflow from the Actions tab (or push a matching `v*` tag). It builds the installer, creates the tag and publishes the release.

## Android

The same app is available as a **universal Android APK** (arm64-v8a / ARMv8 and
armeabi-v7a / ARMv7), version **0.2.4**. The original renderer and the original
main process run unchanged inside a WebView + embedded Node.js runtime; every
feature, command and UI string is preserved, with the touch and platform
adaptations documented in [`docs/ADAPTATIONS.md`](docs/ADAPTATIONS.md).

- Build and install: [`android/README.md`](android/README.md)
- Parity matrix with evidence labels: [`docs/PARITY.md`](docs/PARITY.md)
- Feature inventory: [`docs/FEATURES.md`](docs/FEATURES.md)
- Release notes: [`docs/RELEASE_NOTES.md`](docs/RELEASE_NOTES.md)

```bash
cd android
./gradlew assembleRelease   # universal APK; needs ROYAL_KEYSTORE (see android/README.md)
./gradlew assembleDebug -Px86   # emulator build
```

Assets are generated at build time from `src/` and `package-lock.json`
(`sync-assets.sh`); `libnode.so` is fetched and SHA-256-verified by
`fetch-native.sh`. No `node_modules` or native binaries are committed.
