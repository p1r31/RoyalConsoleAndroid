#!/usr/bin/env python3
"""Desktop integration test: unmodified renderer + preload + main.js + ssh2.

Runs the real app logic against a local SSH/tmux server and checks the parity
rows that do not depend on the Android WebView/Node runtime packaging.
"""
import json
import os
import uuid
import shutil
import signal
import subprocess
import sys
import time
import urllib.request

from playwright.sync_api import sync_playwright

ROOT = os.environ.get("RC_ROOT", os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
ANDROID = os.path.join(ROOT, "android")
ASSETS = os.path.join(ANDROID, "app/src/main/assets")
WWW = os.path.join(ASSETS, "www")
NODEPROJ = os.path.join(ASSETS, "nodejs-project")
PRELOAD = os.path.join(ANDROID, "preload-android.js")
TEST = os.environ.get("RC_TEST", "/tmp/rc-test")
RUN = os.path.join(TEST, "run")
KEY = os.environ.get("RC_KEY", os.path.join(TEST, "ssh/id_ed25519"))

WS_PORT = 8091
HTTP_PORT = 8090
SCREENSHOT = "/tmp/rc-desktop.png"


def prepare():
    shutil.rmtree(RUN, ignore_errors=True)
    os.makedirs(os.path.join(RUN, "home/.ssh"), exist_ok=True)
    os.makedirs(os.path.join(RUN, "userdata"), exist_ok=True)
    shutil.copy(KEY, os.path.join(RUN, "home/.ssh/id_ed25519"))
    os.chmod(os.path.join(RUN, "home/.ssh/id_ed25519"), 0o600)
    hosts = [{
        "id": "11111111-1111-1111-1111-111111111111",
        "name": "test server",
        "host": "127.0.0.1",
        "port": 2222,
        "user": "z",
        "auth": "key",
        "key": os.path.join(RUN, "home/.ssh/id_ed25519"),
        "consoles": [
            {"name": "survival", "group": "", "dir": "~", "cmd": "bash", "stop": "stop"},
            {"name": "lobby", "group": "", "dir": "~", "cmd": "bash", "stop": "stop"}
        ],
        "groups": [],
        "quick": ["say hello"]
    }]
    with open(os.path.join(RUN, "userdata/hosts.json"), "w") as fh:
        json.dump(hosts, fh, indent=2)


STUB = """
(function(){
  var q = [];
  var ws = new WebSocket('ws://127.0.0.1:%d');
  window.__rcWS = ws;
  ws.onopen = function(){ q.forEach(function(m){ ws.send(m) }); q = []; window.__rcReady = true; };
  ws.onmessage = function(ev){
    var m = JSON.parse(ev.data);
    if (m.t === 'res') window.__rcResolve(m.id, m.ok, m.ok ? JSON.stringify(m.val) : (m.err || 'error'));
    else if (m.t === 'evt') window.__rcEvt(m.ch, JSON.stringify(m.args || []));
  };
  function send(obj){
    var s = JSON.stringify(obj);
    if (ws.readyState === 1) ws.send(s); else q.push(s);
  }
  window.RoyalAndroid = {
    invoke: function(ch, argsJson, cbId){ send({t:'invoke', id: +cbId, ch: ch, args: JSON.parse(argsJson)}); },
    send: function(ch, argsJson){ send({t:'send', ch: ch, args: JSON.parse(argsJson)}); },
    pickFiles: function(){},
    notify: function(title, body){ console.log('NOTIFY:', title, body); },
    zoom: function(){},
    toggleKeyboard: function(){}
  };
})();
""" % WS_PORT


def start_ssh_server():
    env = dict(os.environ)
    env["PATH"] = (os.environ["RC_PATH_PREFIX"] + ":" + env["PATH"]) if os.environ.get("RC_PATH_PREFIX") else env["PATH"]
    env["LD_LIBRARY_PATH"] = os.environ.get("RC_LD_LIBRARY_PATH", env.get("LD_LIBRARY_PATH", ""))
    env["RC_TMUX"] = os.environ.get("RC_TMUX_BIN", "tmux")
    env["RC_SFTP_SERVER"] = os.environ.get("RC_SFTP_SERVER", "/usr/lib/openssh/sftp-server")
    proc = subprocess.Popen(
        [sys.executable, os.path.join(ROOT, "android/tests/sshserver.py"), "--port", "2222",
         "--hostkey", os.environ.get("RC_HOSTKEY", os.path.join(TEST, "ssh_host_ed25519_key")),
         "--authorized", os.environ.get("RC_AUTHORIZED", os.path.join(TEST, "ssh/authorized_keys"))],
        env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    for _ in range(40):
        try:
            import socket
            s = socket.create_connection(("127.0.0.1", 2222), timeout=0.5)
            s.close()
            return proc
        except Exception:
            time.sleep(0.25)
    print(proc.stdout.read() if proc.stdout else "")
    raise SystemExit("ssh test server did not start")


def start_harness():
    proc = subprocess.Popen(
        [os.environ.get("RC_HARNESS_NODE", "node"), os.path.join(ROOT, "android/tests/desktop-harness.js"), WWW, NODEPROJ,
         os.path.join(RUN, "userdata"), os.path.join(RUN, "home"), str(WS_PORT), str(HTTP_PORT)],
        stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    for _ in range(60):
        try:
            urllib.request.urlopen(f"http://127.0.0.1:{HTTP_PORT}/src/index.html", timeout=1)
            return proc
        except Exception:
            time.sleep(0.5)
    print(proc.stdout.read() if proc.stdout else "")
    raise SystemExit("harness did not start")


def tmux_sessions():
    env = dict(os.environ)
    env["PATH"] = (os.environ["RC_PATH_PREFIX"] + ":" + env["PATH"]) if os.environ.get("RC_PATH_PREFIX") else env["PATH"]
    env["LD_LIBRARY_PATH"] = os.environ.get("RC_LD_LIBRARY_PATH", env.get("LD_LIBRARY_PATH", ""))
    for name in ("survival", "lobby"):
        subprocess.run(["tmux", "kill-session", "-t", name], env=env,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        subprocess.run(["tmux", "new-session", "-d", "-s", name, "-c", os.path.expanduser("~"), "bash"],
                       env=env, check=True)
    time.sleep(0.5)
    out = subprocess.run(["tmux", "ls"], env=env, capture_output=True, text=True)
    print("[test] tmux:", out.stdout.strip())


def buffer_text(page, index=0):
    return page.evaluate("""(i) => {
      const t = window.__rcTerms && window.__rcTerms[i];
      if (!t) return '';
      const b = t.buffer.active;
      let out = '';
      for (let r = 0; r < b.length; r++) {
        const line = b.getLine(r);
        if (line) out += line.translateToString(true) + '\\n';
      }
      return out;
    }""", index)


def main():
    prepare()
    tmux_sessions()
    sshd = start_ssh_server()
    harness = start_harness()
    results = []

    def check(name, ok, detail=""):
        results.append((name, bool(ok), detail))
        print(("PASS " if ok else "FAIL ") + name + ("" if ok else "  <-- " + str(detail)))

    try:
        with sync_playwright() as p:
            browser = p.chromium.launch()
            page = browser.new_page(viewport={"width": 1280, "height": 800})
            page.add_init_script(open(PRELOAD, encoding="utf-8").read())
            page.add_init_script(STUB)
            errors = []
            page.on("pageerror", lambda e: errors.append(str(e)))
            page.on("console", lambda m: errors.append(m.text) if m.type == "error" else None)

            page.goto(f"http://127.0.0.1:{HTTP_PORT}/src/index.html")
            page.wait_for_selector("#tree .host", timeout=20000)
            check("host list renders", page.locator("#tree .host").count() == 1)

            page.locator("#tree .host").first.click()
            page.wait_for_function(
                "() => document.querySelector('#tree .host .dot')?.classList.contains('ok')", timeout=30000)
            check("SSH connect + stats", True)

            page.wait_for_selector("#tree .item[data-n='survival']", timeout=15000)
            check("tmux sessions listed", page.locator("#tree .item[data-n='survival']").count() == 1)

            print("[step] waiting for console dot ok")
            page.wait_for_selector("#tree .item[data-n='survival'] .dot.ok", timeout=20000)
            check("console reported running", True)
            print("[step] console dot ok")

            page.locator("#tree .item[data-n='survival']").first.click()
            page.wait_for_function("() => document.querySelector('#info')?.innerText.includes('Running')", timeout=20000)
            print("[step] info running")
            page.wait_for_selector("#tabs .tab", timeout=15000)
            page.wait_for_timeout(2500)
            page.screenshot(path=SCREENSHOT)
            text = buffer_text(page)
            check("tmux attach renders terminal", len(text.strip()) > 0, text[:200])

            page.locator("#terms .term").first.click()
            page.wait_for_timeout(300)
            token = "RC" + uuid.uuid4().hex[:10].upper()
            page.keyboard.type("echo " + token)
            page.keyboard.press("Enter")
            page.wait_for_timeout(1500)
            text = buffer_text(page)
            check("typing reaches tmux session", token in text, text[-300:])

            footer = page.locator("#foot").inner_text()
            check("footer shows CPU/RAM", "CPU" in footer and "RAM" in footer, footer)

            info = page.locator("#info").inner_text()
            check("info panel stats/actions", "stats" in info.lower() and "actions" in info.lower(), info[:200])

            check("no renderer page errors", not errors, errors[:3])

            browser.close()
    finally:
        harness.terminate()
        sshd.terminate()
        try:
            harness.wait(timeout=5)
        except Exception:
            harness.kill()
        try:
            sshd.wait(timeout=3)
        except Exception:
            sshd.kill()

    print("\n==== summary ====")
    bad = [r for r in results if not r[1]]
    for name, ok, detail in results:
        print(("PASS " if ok else "FAIL ") + name)
    print(f"{len(results) - len(bad)}/{len(results)} passed")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
