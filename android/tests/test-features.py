#!/usr/bin/env python3
"""Feature parity tests (desktop harness): files, broadcast, actions."""
import json, os, shutil, subprocess, sys, time, urllib.request, uuid
from playwright.sync_api import sync_playwright

ROOT = os.environ.get("RC_ROOT", os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
ANDROID = os.path.join(ROOT, "android")
WWW = os.path.join(ANDROID, "app/src/main/assets/www")
NODEPROJ = os.path.join(ANDROID, "app/src/main/assets/nodejs-project")
PRELOAD = os.path.join(ANDROID, "preload-android.js")
TEST = os.environ.get("RC_TEST", "/tmp/rc-test")
RUN = os.path.join(TEST, "run")
KEY = os.environ.get("RC_KEY", os.path.join(TEST, "ssh/id_ed25519"))
WS_PORT, HTTP_PORT = 8093, 8094

STUB = """
(function(){
  var q = [];
  var ws = new WebSocket('ws://127.0.0.1:%d');
  window.__rcWS = ws;
  ws.onopen = function(){ q.forEach(function(m){ ws.send(m) }); q = []; };
  ws.onmessage = function(ev){
    var m = JSON.parse(ev.data);
    if (m.t === 'res') window.__rcResolve(m.id, m.ok, m.ok ? JSON.stringify(m.val) : (m.err || 'error'));
    else if (m.t === 'evt') window.__rcEvt(m.ch, JSON.stringify(m.args || []));
  };
  function send(obj){ var s = JSON.stringify(obj); if (ws.readyState === 1) ws.send(s); else q.push(s); }
  window.RoyalAndroid = {
    invoke: function(ch, a, id){ send({t:'invoke', id: +id, ch: ch, args: JSON.parse(a)}); },
    send: function(ch, a){ send({t:'send', ch: ch, args: JSON.parse(a)}); },
    pickFiles: function(){}, notify: function(){}, zoom: function(){}, toggleKeyboard: function(){}
  };
})();
""" % WS_PORT


def prepare():
    shutil.rmtree(RUN, ignore_errors=True)
    os.makedirs(os.path.join(RUN, "home/.ssh"), exist_ok=True)
    os.makedirs(os.path.join(RUN, "userdata"), exist_ok=True)
    shutil.copy(KEY, os.path.join(RUN, "home/.ssh/id_ed25519"))
    os.chmod(os.path.join(RUN, "home/.ssh/id_ed25519"), 0o600)
    hosts = [{
        "id": "22222222-2222-2222-2222-222222222222",
        "name": "files server", "host": "127.0.0.1", "port": 2222, "user": "z",
        "auth": "key", "key": os.path.join(RUN, "home/.ssh/id_ed25519"),
        "consoles": [{"name": "survival", "group": "", "dir": "~", "cmd": "bash", "stop": "stop"}],
        "groups": [], "quick": []
    }]
    json.dump(hosts, open(os.path.join(RUN, "userdata/hosts.json"), "w"), indent=2)
    with open(os.path.expanduser("~/rc-test.txt"), "w") as fh:
        fh.write("hello from rc\n")


def start(name, cmd, env=None):
    p = subprocess.Popen(cmd, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    return p


def wait_port(port, timeout=20):
    import socket
    for _ in range(int(timeout * 4)):
        try:
            s = socket.create_connection(("127.0.0.1", port), timeout=0.5); s.close(); return
        except Exception:
            time.sleep(0.25)
    raise SystemExit("port %d never opened" % port)


def main():
    prepare()
    env = dict(os.environ)
    env["PATH"] = (os.environ["RC_PATH_PREFIX"] + ":" + env["PATH"]) if os.environ.get("RC_PATH_PREFIX") else env["PATH"]
    env["LD_LIBRARY_PATH"] = os.environ.get("RC_LD_LIBRARY_PATH", env.get("LD_LIBRARY_PATH", ""))
    env["RC_TMUX"] = os.environ.get("RC_TMUX_BIN", "tmux")
    env["RC_SFTP_SERVER"] = os.environ.get("RC_SFTP_SERVER", "/usr/lib/openssh/sftp-server")
    subprocess.run(["tmux", "kill-session", "-t", "survival"], env=env,
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    subprocess.run(["tmux", "new-session", "-d", "-s", "survival", "-c", os.path.expanduser("~"), "bash"],
                   env=env, check=True)
    sshd = start("sshd", [sys.executable, os.path.join(ROOT, "android/tests/sshserver.py"), "--port", "2222",
        "--hostkey", os.environ.get("RC_HOSTKEY", os.path.join(TEST, "ssh_host_ed25519_key")),
        "--authorized", os.environ.get("RC_AUTHORIZED", os.path.join(TEST, "ssh/authorized_keys"))], env)
    wait_port(2222)
    harness = start("harness", [os.environ.get("RC_HARNESS_NODE", "node"), os.path.join(ROOT, "android/tests/desktop-harness.js"), WWW, NODEPROJ,
        os.path.join(RUN, "userdata"), os.path.join(RUN, "home"), str(WS_PORT), str(HTTP_PORT)])
    time.sleep(2)

    results = []
    def check(name, ok, detail=""):
        results.append((name, bool(ok), detail))
        print(("PASS " if ok else "FAIL ") + name + ("" if ok else "  <-- " + str(detail)))

    try:
        with sync_playwright() as p:
            b = p.chromium.launch()
            page = b.new_page(viewport={"width": 1280, "height": 800})
            page.add_init_script(open(PRELOAD).read())
            page.add_init_script(STUB)
            errs = []
            page.on("pageerror", lambda e: errs.append(str(e)))
            page.goto(f"http://127.0.0.1:{HTTP_PORT}/src/index.html")
            page.wait_for_selector("#tree .host", timeout=20000)
            page.locator("#tree .host").first.click()
            page.wait_for_selector("#tree .host .dot.ok", timeout=30000)
            page.wait_for_timeout(2500)

            # ---- files ------------------------------------------------------
            page.locator("#tree .item[data-files]").first.click()
            page.wait_for_selector("#terms .fbar", timeout=20000)
            page.wait_for_timeout(1000)
            listing = page.locator("#terms .flist").inner_text()
            check("files: home listing", "rc-test.txt" in listing, listing[:200])

            page.locator("#terms .frow", has_text="rc-test.txt").first.dblclick()
            page.wait_for_selector("#terms textarea.fedit", timeout=15000)
            content = page.locator("#terms textarea.fedit").input_value()
            check("files: open text file", "hello from rc" in content, content)
            page.fill("#terms textarea.fedit", "updated by royalconsole\n")
            page.locator("#terms [data-f=save]").click()
            page.wait_for_timeout(1000)
            status = page.locator("#terms .ferr").inner_text()
            check("files: save", "saved" in status, status)
            check("files: saved on server", open(os.path.expanduser("~/rc-test.txt")).read() == "updated by royalconsole\n")

            page.locator("#terms [data-f=back]").click()
            page.wait_for_timeout(800)
            page.locator("#terms .frow", has_text="rc-test.txt").first.hover()
            page.locator("#terms .frow", has_text="rc-test.txt").locator("[data-f=mv]").click()
            page.wait_for_selector("#modal input[name=name]", timeout=5000)
            page.fill("#modal input[name=name]", "rc-renamed.txt")
            page.locator("#modal button.pri").click()
            page.wait_for_timeout(1000)
            check("files: rename", os.path.exists(os.path.expanduser("~/rc-renamed.txt")))

            page.locator("#terms .frow", has_text="rc-renamed.txt").first.hover()
            page.on("dialog", lambda d: d.accept())
            page.locator("#terms .frow", has_text="rc-renamed.txt").locator("[data-f=rm]").click()
            page.wait_for_timeout(1000)
            check("files: delete", not os.path.exists(os.path.expanduser("~/rc-renamed.txt")))

            # ---- console actions ---------------------------------------------
            page.locator("#tree .item[data-n='survival']").first.click()
            page.wait_for_timeout(1500)
            page.wait_for_selector("#info [data-a=stop]", timeout=15000)
            page.locator("#info [data-a=stop]").first.click()
            page.wait_for_timeout(2500)
            out = subprocess.run(["tmux", "capture-pane", "-t", "survival", "-p"], env=env,
                                 capture_output=True, text=True)
            check("console: stop sends tmux keys", "stop" in out.stdout, out.stdout[-200:])

            page.locator("#info [data-a=kill]").first.click()
            page.wait_for_selector("#info [data-a=start]", timeout=20000)
            out = subprocess.run(["tmux", "ls"], env=env, capture_output=True, text=True)
            check("console: kill ends session", "survival" not in out.stdout, out.stdout + out.stderr)

            page.locator("#info [data-a=start]").first.click()
            page.wait_for_selector("#info [data-a=stop]", timeout=20000)
            out = subprocess.run(["tmux", "ls"], env=env, capture_output=True, text=True)
            check("console: start creates session", "survival" in out.stdout, out.stdout + out.stderr)

            # ---- broadcast ----------------------------------------------------
            page.locator("#bc").click()
            page.wait_for_selector("#modal .bc", timeout=5000)
            page.fill("#bct", "say BROADCASTTEST")
            page.locator("#modal [data-s=all]").click()
            page.wait_for_timeout(300)
            selected = page.locator("#bcn").inner_text()
            check("broadcast: selection counter", selected.strip().endswith("selected") and int(selected.split()[0]) >= 1, selected)
            page.locator("#bcs").click()
            page.wait_for_timeout(2500)
            out = subprocess.run(["tmux", "capture-pane", "-t", "survival", "-p"], env=env,
                                 capture_output=True, text=True)
            check("broadcast: command delivered", "BROADCASTTEST" in out.stdout, out.stdout[-300:])

            # ---- host add / edit / delete ------------------------------------
            page.locator("#addhost").click()
            page.wait_for_selector("#modal form", timeout=5000)
            page.fill("#modal input[name=name]", "second host")
            page.fill("#modal input[name=host]", "127.0.0.1")
            page.fill("#modal input[name=port]", "2222")
            page.fill("#modal input[name=user]", "z")
            page.select_option("#modal select[name=auth]", "key")
            page.fill("#modal input[name=key]", os.path.join(RUN, "home/.ssh/id_ed25519"))
            page.locator("#modal button.pri").click()
            page.wait_for_timeout(1200)
            tree = page.locator("#tree").inner_text()
            check("host: add via form", "second host" in tree, tree[:200])

            saved = json.load(open(os.path.join(RUN, "userdata/hosts.json")))
            check("host: persisted with uuid", any(h["name"] == "second host" and len(h["id"]) == 36 for h in saved),
                  [h.get("name") for h in saved])

            page.locator("#tree .host", has_text="second host").locator("[data-edit]").click()
            page.wait_for_selector("#modal form", timeout=5000)
            page.fill("#modal input[name=name]", "second host renamed")
            page.locator("#modal button.pri").click()
            page.wait_for_timeout(1200)
            tree = page.locator("#tree").inner_text()
            check("host: edit", "second host renamed" in tree, tree[:200])

            check("no page errors", not errs, errs[:3])
            b.close()
    finally:
        harness.terminate(); sshd.terminate()
        try: harness.wait(timeout=5)
        except Exception: harness.kill()
        try: sshd.wait(timeout=3)
        except Exception: sshd.kill()

    bad = [r for r in results if not r[1]]
    print("\n%d/%d passed" % (len(results) - len(bad), len(results)))
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
