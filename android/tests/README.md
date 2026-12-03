# RoyalConsole Android — integration tests

These suites run the **unmodified** renderer (`src/renderer.js`), the Android
preload shim and the **unmodified** main process (`src/main.js`) through the
`electron` shim and the authenticated loopback bridge, against a real SSH +
tmux server, in Chromium. They provide the HARNESS evidence in `docs/PARITY.md`.

## Requirements

- Python 3.9+, `pip install paramiko playwright` and `playwright install chromium`
- Node.js 18.20.4 (the nodejs-mobile version) on `PATH` or via `RC_NODE`
- `tmux` and OpenSSH's `sftp-server` installed
- `npm install` in this directory (provides `ws`)

## One-time setup

```bash
# test key pair + authorized_keys
mkdir -p /tmp/rc-test/ssh
ssh-keygen -t ed25519 -N '' -f /tmp/rc-test/ssh/id_ed25519
cp /tmp/rc-test/ssh/id_ed25519.pub /tmp/rc-test/ssh/authorized_keys

# SSH host key for the test server
ssh-keygen -t ed25519 -N '' -f /tmp/rc-test/ssh_host_ed25519_key
```

## Run

```bash
# Node tests (no device): bridge token + fetch-native tamper tests
node test-bridge.js
bash test-fetch-native.sh

export RC_ROOT=$(cd .. && pwd)
export RC_TEST=/tmp/rc-test
export RC_KEY=$RC_TEST/ssh/id_ed25519
export RC_HOSTKEY=$RC_TEST/ssh_host_ed25519_key
export RC_AUTHORIZED=$RC_TEST/ssh/authorized_keys
export RC_NODE=$(command -v node)
export RC_HARNESS_NODE=$RC_NODE

python3 test-desktop.py    # 9 checks: connect, stats, tmux attach, typing, panels
python3 test-features.py   # 15 checks: files, console actions, broadcast, host CRUD
python3 test-mobile.py     # 11 checks: extra keys, selection, upload button, layout
```

If `tmux`/`sftp-server` are not in the default locations, set:

```bash
export RC_PATH_PREFIX=/path/to/bin        # prepended to PATH
export RC_LD_LIBRARY_PATH=/path/to/libs
export RC_TMUX_BIN=/path/to/tmux
export RC_SFTP_SERVER=/path/to/sftp-server
```

## What each file is

| File | Purpose |
|---|---|
| `desktop-harness.js` | HTTP server for the renderer + WebSocket endpoint + loopback TCP bridge to the Node main process |
| `sshserver.py` | Test SSH server: public-key auth, exec, PTY, shell, window-change, real `sftp-server` subsystem |
| `stub.js` | Browser-side `window.RoyalAndroid` stub that talks to the harness |
| `test-desktop.py` | Core flow |
| `test-features.py` | Files, actions, broadcast, host CRUD |
| `test-mobile.py` | 390×844 touch viewport |

The suites are self-contained: they start the SSH server, the Node runtime and
the HTTP/WS harness, create tmux sessions, run the checks and tear everything
down.
