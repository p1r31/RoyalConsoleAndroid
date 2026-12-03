#!/usr/bin/env python3
"""Mobile-viewport tests: extra keys bar, panel defaults, upload button, selection."""
import json, os, shutil, subprocess, sys, time, urllib.request
from playwright.sync_api import sync_playwright

ROOT = os.environ.get("RC_ROOT", os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
ANDROID = os.path.join(ROOT, "android")
WWW = os.path.join(ANDROID, "app/src/main/assets/www")
NODEPROJ = os.path.join(ANDROID, "app/src/main/assets/nodejs-project")
PRELOAD = os.path.join(ANDROID, "preload-android.js")
TEST = os.environ.get("RC_TEST", "/tmp/rc-test")
RUN = os.path.join(TEST, "run-mobile")
KEY = os.environ.get("RC_KEY", os.path.join(TEST, "ssh/id_ed25519"))
WS_PORT, HTTP_PORT = 8095, 8096
STUB = open(os.path.join(ROOT, "android/tests/stub.js")).read().replace("__WS__", str(WS_PORT))


def prepare():
    shutil.rmtree(RUN, ignore_errors=True)
    os.makedirs(os.path.join(RUN, "home/.ssh"), exist_ok=True)
    os.makedirs(os.path.join(RUN, "userdata"), exist_ok=True)
    shutil.copy(KEY, os.path.join(RUN, "home/.ssh/id_ed25519"))
    os.chmod(os.path.join(RUN, "home/.ssh/id_ed25519"), 0o600)
    hosts = [{
        "id": "33333333-3333-3333-3333-333333333333", "name": "phone", "host": "127.0.0.1",
        "port": 2222, "user": "z", "auth": "key",
        "key": os.path.join(RUN, "home/.ssh/id_ed25519"),
        "consoles": [{"name": "survival", "group": "", "dir": "~", "cmd": "bash", "stop": "stop"}],
        "groups": [], "quick": []
    }]
    json.dump(hosts, open(os.path.join(RUN, "userdata/hosts.json"), "w"), indent=2)
    with open(os.path.expanduser("~/rc-mobile.txt"), "w") as fh:
        fh.write("mobile\n")


def wait_port(port, timeout=20):
    import socket
    for _ in range(int(timeout * 4)):
        try:
            s = socket.create_connection(("127.0.0.1", port), timeout=0.5); s.close(); return
        except Exception:
            time.sleep(0.25)
    raise SystemExit("port %d never opened" % port)


def clipboard():
    return urllib.request.urlopen(f"http://127.0.0.1:{HTTP_PORT}/__clipboard", timeout=5).read().decode()


def main():
    prepare()
    env = dict(os.environ)
    env["PATH"] = (os.environ["RC_PATH_PREFIX"] + ":" + env["PATH"]) if os.environ.get("RC_PATH_PREFIX") else env["PATH"]
    env["LD_LIBRARY_PATH"] = os.environ.get("RC_LD_LIBRARY_PATH", env.get("LD_LIBRARY_PATH", ""))
    env["RC_TMUX"] = os.environ.get("RC_TMUX_BIN", "tmux")
    env["RC_SFTP_SERVER"] = os.environ.get("RC_SFTP_SERVER", "/usr/lib/openssh/sftp-server")
    subprocess.run(["tmux", "kill-session", "-t", "survival"], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    subprocess.run(["tmux", "new-session", "-d", "-s", "survival", "-c", os.path.expanduser("~"), "bash"], env=env, check=True)
    sshd = subprocess.Popen([sys.executable, os.path.join(ROOT, "android/tests/sshserver.py"), "--port", "2222",
        "--hostkey", os.environ.get("RC_HOSTKEY", os.path.join(TEST, "ssh_host_ed25519_key")),
        "--authorized", os.environ.get("RC_AUTHORIZED", os.path.join(TEST, "ssh/authorized_keys"))], env=env,
        stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    wait_port(2222)
    harness = subprocess.Popen([os.environ.get("RC_HARNESS_NODE", "node"), os.path.join(ROOT, "android/tests/desktop-harness.js"), WWW, NODEPROJ,
        os.path.join(RUN, "userdata"), os.path.join(RUN, "home"), str(WS_PORT), str(HTTP_PORT)],
        stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    time.sleep(2)

    results = []
    def check(name, ok, detail=""):
        results.append((name, bool(ok), detail))
        print(("PASS " if ok else "FAIL ") + name + ("" if ok else "  <-- " + str(detail)))

    try:
        with sync_playwright() as p:
            b = p.chromium.launch()
            page = b.new_page(viewport={"width": 390, "height": 844}, has_touch=True, is_mobile=True)
            page.add_init_script(open(PRELOAD).read())
            page.add_init_script(STUB)
            errs = []
            page.on("pageerror", lambda e: errs.append(str(e)))
            page.goto(f"http://127.0.0.1:{HTTP_PORT}/src/index.html")
            page.wait_for_selector("#tree .host", state="attached", timeout=20000)

            cls = page.evaluate("() => document.body.className")
            check("mobile: panels hidden by default", "noside" in cls and "noinfo" in cls, cls)
            check("mobile: viewport meta", page.evaluate("() => document.querySelector('meta[name=viewport]')?.content || ''").startswith("width=device-width"))

            keys = page.locator("#rc-keys button").count()
            check("mobile: extra keys bar", keys == 20, keys)

            page.locator("#tside").click()
            page.wait_for_timeout(300)
            cls = page.evaluate("() => document.body.className")
            check("mobile: sidebar toggle works", "noside" not in cls, cls)

            page.locator("#tree .host").first.click()
            page.wait_for_selector("#tree .host .dot.ok", timeout=30000)
            page.wait_for_timeout(2500)
            page.locator("#tree .item[data-n='survival']").first.click()
            page.wait_for_timeout(2500)
            check("mobile: terminal opens", page.locator("#tabs .tab").count() >= 1)
            page.locator("#tside").click()
            page.wait_for_timeout(500)

            page.locator("#terms .term").first.click()
            page.keyboard.type("echo ")
            page.locator("#rc-keys button[data-k=Tilde]").click()
            page.keyboard.press("Enter")
            page.wait_for_timeout(1500)
            buf = page.evaluate("""() => { const t = window.__rcTerms[0]; const b=t.buffer.active; let s=''; for(let i=0;i<b.length;i++){const l=b.getLine(i); if(l) s+=l.translateToString(true)+'\\n'} return s }""")
            check("mobile: extra key ~ reaches terminal", "/home/z" in buf, buf[-200:])

            # selection mode
            page.locator("#rc-sel").click()
            check("mobile: select mode toggles", "on" in (page.locator("#rc-sel").get_attribute("class") or ""))
            page.evaluate("""() => {
              const el = document.querySelector('#terms .term:not([hidden]) .xterm-screen');
              const r = el.getBoundingClientRect();
              const mk = (type, x, y) => {
                const t = new Touch({identifier: 1, target: el, clientX: x, clientY: y});
                el.dispatchEvent(new TouchEvent(type, {bubbles:true, cancelable:true, changedTouches:[t], touches:[t]}));
              };
              mk('touchstart', r.left + 5, r.top + 5);
              mk('touchmove', r.left + 200, r.top + 5);
              mk('touchend', r.left + 200, r.top + 5);
            }""")
            page.wait_for_timeout(300)
            page.locator("#rc-keys button[data-k=Copy]").click()
            page.wait_for_timeout(500)
            check("mobile: copy selection", len(clipboard()) > 0, repr(clipboard()))
            page.locator("#rc-sel").click()

            # upload button in files tab
            page.locator("#tside").click()
            page.wait_for_timeout(300)
            page.locator("#tree .item[data-files]").first.click()
            page.wait_for_selector("#terms .fbar", timeout=15000)
            page.wait_for_timeout(800)
            up = page.locator("#terms .fbar [data-rc-upload]")
            check("mobile: upload button present", up.count() == 1)
            check("mobile: files listing", "rc-mobile.txt" in page.locator("#terms .flist").inner_text())

            page.locator("#tabs .tab").first.click()
            page.locator("#tside").click()
            page.wait_for_timeout(800)
            page.screenshot(path="/tmp/rc-mobile.png")
            check("mobile: no page errors", not errs, errs[:3])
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
