# Third-party notices

The Android port bundles the following third-party components. The original
RoyalConsole sources and their licenses are unchanged.

| Component | Version | License | Where |
|---|---|---|---|
| nodejs-mobile (`libnode.so`) | v18.20.4 | Node.js license (BSD-3-Clause and bundled component licenses, see https://github.com/nodejs-mobile/nodejs-mobile/blob/main/LICENSE) | `android/app/src/main/jniLibs/<abi>/libnode.so` |
| Node.js (desktop verification only) | 18.20.4 | Node.js license | test harness, not shipped |
| `@xterm/xterm` | 5.5.0 | MIT | `assets/www/node_modules/@xterm/xterm` |
| `@xterm/addon-fit` | 0.10.0 | MIT | `assets/www/node_modules/@xterm/addon-fit` |
| `ssh2` | 1.16.0 | MIT | `assets/nodejs-project/node_modules/ssh2` |
| `asn1` | 0.2.6 | MIT | ssh2 dependency |
| `tweetnacl` | 0.14.5 | Public domain (Unlicense) | ssh2 dependency |
| `bcrypt-pbkdf` | 1.0.2 | MIT | ssh2 dependency |
| `safer-buffer` | 2.1.2 | MIT | ssh2 dependency |
| `yaml` | 2.6.1 | ISC | `assets/nodejs-project/node_modules/yaml` |
| Cascadia Mono | 2407.24 | SIL Open Font License 1.1 | `assets/www/fonts/CascadiaMono.ttf` |
| AndroidX (core, appcompat, webkit, activity) | 1.13.1 / 1.6.1 / 1.12.1 / 1.9.3 | Apache-2.0 | Gradle dependencies |
| Kotlin stdlib | 2.0.21 | Apache-2.0 | Gradle dependency |

`Segoe UI` is **not** bundled: it is a proprietary Microsoft font. The original
CSS falls back to `sans-serif` (Roboto on Android).

The JNI bridge in `app/src/main/cpp/native-lib.cpp` is adapted from the
nodejs-mobile Android test application (BSD-style, Node.js project).

## 0.2.4 additions

- The launcher/notification icon (`design/icon.svg` and the generated
  drawables) is original artwork created for this port; no third-party icon is
  used.
- Test-only dependencies (not shipped): JUnit 4, `org.json:json` for JVM unit
  tests, `ws` for the desktop harness, paramiko/Playwright for the Python
  harness. They are not part of the APK.
- No new runtime dependencies were added in 0.2.4.
