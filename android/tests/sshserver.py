#!/usr/bin/env python3
"""Test SSH server for the RoyalConsole Android port.

A minimal OpenSSH-compatible server used only by the desktop integration
harness: public-key auth, exec (with and without a PTY), an interactive shell,
window resizing and the real OpenSSH sftp-server binary as a subsystem.

Usage: sshserver.py --port 2222 --hostkey <key> --authorized <pubkey>
"""
import argparse
import os
import pty
import select
import socket
import subprocess
import sys
import threading
import time

import paramiko

TMUX_BIN = os.environ.get("RC_TMUX", "/bin/tmux")
SFTP_SERVER = os.environ.get("RC_SFTP_SERVER", "/usr/lib/openssh/sftp-server")
ENV = dict(os.environ)
ENV["TERM"] = "xterm-256color"


class Session:
    def __init__(self, chan):
        self.chan = chan
        self.proc = None
        self.master = None
        self.threads = []


def relay(chan, master):
    while True:
        try:
            r, _, _ = select.select([master, chan], [], [], 0.1)
        except Exception:
            break
        if master in r:
            try:
                data = os.read(master, 65536)
            except OSError:
                break
            if not data:
                break
            chan.sendall(data)
        if chan in r:
            data = chan.recv(65536)
            if not data:
                break
            try:
                os.write(master, data)
            except OSError:
                break
    try:
        chan.close()
    except Exception:
        pass


def set_size(master, width, height):
    import fcntl
    import struct
    import termios
    packed = struct.pack("HHHH", int(height or 24), int(width or 80), 0, 0)
    fcntl.ioctl(master, termios.TIOCSWINSZ, packed)


def start_pty(session, argv, env=None, size=None):
    master, slave = pty.openpty()
    if size:
        set_size(master, size[0], size[1])
    proc = subprocess.Popen(
        argv,
        stdin=slave,
        stdout=slave,
        stderr=slave,
        start_new_session=True,
        close_fds=True,
        env=env or ENV,
    )
    os.close(slave)
    session.proc = proc
    session.master = master
    t = threading.Thread(target=relay, args=(session.chan, master), daemon=True)
    t.start()
    session.threads.append(t)
    return proc


def start_pipe(session, command):
    proc = subprocess.Popen(
        ["/bin/sh", "-c", command],
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        start_new_session=True,
        env=ENV,
    )
    session.proc = proc

    def reader():
        while True:
            data = proc.stdout.read(1)
            if not data:
                break
            try:
                session.chan.sendall(data)
            except Exception:
                break
        try:
            session.chan.send_exit_status(proc.wait())
        except Exception:
            pass
        try:
            session.chan.close()
        except Exception:
            pass

    threading.Thread(target=reader, daemon=True).start()
    return proc


def start_sftp(session):
    proc = subprocess.Popen(
        [SFTP_SERVER],
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
        stderr=subprocess.DEVNULL,
        env=ENV,
    )
    session.proc = proc

    def up():
        while True:
            data = session.chan.recv(65536)
            if not data:
                break
            try:
                proc.stdin.write(data)
                proc.stdin.flush()
            except Exception:
                break

    def down():
        while True:
            data = proc.stdout.read(1)
            if not data:
                break
            try:
                session.chan.sendall(data)
            except Exception:
                break

    threading.Thread(target=up, daemon=True).start()
    threading.Thread(target=down, daemon=True).start()
    return proc


class Server(paramiko.ServerInterface):
    def __init__(self, authorized_keys):
        self.authorized = authorized_keys
        self.session = None
        self.pty_info = None

    def check_channel_request(self, kind, chanid):
        if kind == "session":
            return paramiko.OPEN_SUCCEEDED
        return paramiko.OPEN_FAILED_ADMINISTRATIVELY_PROHIBITED

    def check_auth_publickey(self, username, key):
        for k in self.authorized:
            if key == k:
                return paramiko.AUTH_SUCCESSFUL
        return paramiko.AUTH_FAILED

    def get_allowed_auths(self, username):
        return "publickey"

    def check_channel_pty_request(self, channel, term, width, height, pixelwidth, pixelheight, modes):
        self.pty_info = (term, width, height)
        return True

    def check_channel_shell_request(self, channel):
        self.session = Session(channel)
        start_pty(self.session, ["/bin/bash", "-l"], size=(self.pty_info[1], self.pty_info[2]) if self.pty_info else None)
        return True

    def check_channel_exec_request(self, channel, command):
        self.session = Session(channel)
        if self.pty_info:
            start_pty(self.session, ["/bin/bash", "-c", command], size=(self.pty_info[1], self.pty_info[2]))
        else:
            start_pipe(self.session, command)
        return True

    def check_channel_subsystem_request(self, channel, name):
        if name == "sftp":
            self.session = Session(channel)
            start_sftp(self.session)
            return True
        return False

    def check_channel_window_change_request(self, channel, width, height, pixelwidth, pixelheight):
        if self.session and self.session.master is not None:
            import fcntl
            import struct
            import termios
            packed = struct.pack("HHHH", height, width, pixelheight, pixelwidth)
            fcntl.ioctl(self.session.master, termios.TIOCSWINSZ, packed)
        return True


def load_authorized(path):
    keys = []
    with open(path) as fh:
        for line in fh:
            parts = line.split()
            if len(parts) < 2 or line.startswith("#"):
                continue
            key = paramiko.PKey.from_type_string(parts[0], __import__("base64").b64decode(parts[1]))
            keys.append(key)
    return keys


def handle(client, host_key, authorized):
    transport = paramiko.Transport(client)
    transport.add_server_key(host_key)
    server = Server(authorized)
    try:
        transport.start_server(server=server)
        while transport.is_active():
            time.sleep(0.2)
    except Exception as exc:
        print("ssh session error:", exc, file=sys.stderr)
    finally:
        transport.close()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=2222)
    ap.add_argument("--hostkey", required=True)
    ap.add_argument("--authorized", required=True)
    args = ap.parse_args()

    os.chdir(os.path.expanduser("~"))
    host_key = paramiko.Ed25519Key.from_private_key_file(args.hostkey)
    authorized = load_authorized(args.authorized)

    sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.bind(("127.0.0.1", args.port))
    sock.listen(10)
    print(f"ssh test server listening on 127.0.0.1:{args.port}", flush=True)
    while True:
        client, _ = sock.accept()
        threading.Thread(target=handle, args=(client, host_key, authorized), daemon=True).start()


if __name__ == "__main__":
    main()
