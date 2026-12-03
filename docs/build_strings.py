#!/usr/bin/env python3
"""Build docs/strings_original.json from the RoyalConsole v0.2.3 sources.

Every entry is verified to appear verbatim in the original sources, so the
catalog cannot drift from the shipped UI text.
"""
import json
import os
import re

SRC = os.path.join(os.path.dirname(__file__), "..", "src")
OUT = os.path.join(os.path.dirname(__file__), "..", "docs", "strings_original.json")

sources = {}
for name in ("index.html", "renderer.js", "main.js", "preload.js"):
    with open(os.path.join(SRC, name), encoding="utf-8") as fh:
        sources[name] = fh.read()
BLOB = "\n".join(sources.values())

# (string, where, note) -- where uses [file] line hint
ENTRIES = [
    # ---- index.html -------------------------------------------------------
    ("RoyalConsole", "index.html", "Document title and header wordmark"),
    ("Show or hide servers", "index.html", "title attribute of the sidebar toggle button"),
    ("Ctrl+Tab switch · Ctrl+W close · select to copy · right-click paste", "index.html", "header hint"),
    ("Broadcast", "index.html", "header button"),
    ("Show or hide details", "index.html", "title attribute of the info-panel toggle button"),
    ("Search consoles", "index.html", "search input placeholder"),
    ("A-Z", "index.html", "initial sort button label"),
    ("Pick a console on the left", "index.html", "empty state"),
    # ---- host form --------------------------------------------------------
    ("Name", "renderer.js", "host / console / group form label"),
    ("Address", "renderer.js", "host form label"),
    ("Port", "renderer.js", "host form label"),
    ("User", "renderer.js", "host form label"),
    ("Login with", "renderer.js", "host form label (select key/password/agent)"),
    ("Private key file", "renderer.js", "host form label"),
    ("Key passphrase", "renderer.js", "host form label"),
    ("Password", "renderer.js", "host form label"),
    ("my server", "renderer.js", "host form placeholder"),
    ("example.com", "renderer.js", "host form placeholder"),
    ("22", "renderer.js", "host form placeholder"),
    ("root", "renderer.js", "host form placeholder"),
    ("empty = ~/.ssh/id_ed25519", "renderer.js", "key path placeholder"),
    ("only if the key has one", "renderer.js", "passphrase placeholder"),
    ("saved, leave empty to keep", "renderer.js", "placeholder when a secret is stored"),
    ("key", "renderer.js", "Login with option"),
    ("password", "renderer.js", "Login with option"),
    ("agent", "renderer.js", "Login with option"),
    ("New host", "renderer.js", "form title"),
    ("Host", "renderer.js", "form title"),
    # ---- console / group forms -------------------------------------------
    ("Group", "renderer.js", "console form label"),
    ("Folder", "renderer.js", "console form label"),
    ("Start command", "renderer.js", "console form label"),
    ("Stop command", "renderer.js", "console form label"),
    ("survival", "renderer.js", "console name placeholder"),
    ("optional", "renderer.js", "console group placeholder"),
    ("~/server", "renderer.js", "console folder placeholder"),
    ("./start.sh", "renderer.js", "console start command placeholder"),
    ("stop", "renderer.js", "console stop command placeholder"),
    ("New console", "renderer.js", "form title"),
    ("Console", "renderer.js", "form title"),
    ("Name (empty = delete)", "renderer.js", "group form label"),
    ("Consoles matching (regex)", "renderer.js", "group form label"),
    ("Panel command", "renderer.js", "group form label"),
    ("^survival\\d+$", "renderer.js", "group regex placeholder", "^survival\\\\d+$"),
    ("cd ~/server && ./manage.sh", "renderer.js", "group panel command placeholder"),
    ("New group", "renderer.js", "form title"),
    # ---- sidebar ----------------------------------------------------------
    ("shell", "renderer.js", "plain-shell item label"),
    ("files", "renderer.js", "files item label"),
    ("+ console", "renderer.js", "sidebar action"),
    ("+ group", "renderer.js", "sidebar action"),
    ("+ host", "renderer.js", "sidebar action"),
    ("panel", "renderer.js", "group panel shortcut"),
    ("edit", "renderer.js", "group / host edit shortcut"),
    ("crashed", "renderer.js", "console badge"),
    ("connecting…", "renderer.js", "host status while connecting"),
    ("offline", "renderer.js", "host status after a failed connect"),
    ("retry", "renderer.js", "prefix of 'retry n/3'"),
    # ---- info panel -------------------------------------------------------
    ("Open shell", "renderer.js", "button for a host shell"),
    ("Stats", "renderer.js", "details section title"),
    ("Actions", "renderer.js", "details section title"),
    ("Send command", "renderer.js", "details section title"),
    ("Quick commands", "renderer.js", "details section title"),
    ("Status", "renderer.js", "stats card label"),
    ("CPU · RAM", "renderer.js", "stats card label"),
    ("Uptime", "renderer.js", "stats card label"),
    ("Running", "renderer.js", "console status"),
    ("Stopped", "renderer.js", "console status"),
    ("Console", "renderer.js", "actions button"),
    ("Start", "renderer.js", "actions button"),
    ("Stop", "renderer.js", "actions button"),
    ("Restart", "renderer.js", "actions button"),
    ("Kill", "renderer.js", "actions button"),
    ("Edit", "renderer.js", "actions button"),
    ("Remove", "renderer.js", "actions button"),
    ("command to send", "renderer.js", "send-command input placeholder"),
    ("+ quick command", "renderer.js", "quick command button"),
    ("say restart in 5 min", "renderer.js", "quick command placeholder"),
    ("Quick command", "renderer.js", "form title"),
    ("Command", "renderer.js", "form label"),
    # ---- terminal messages ------------------------------------------------
    ("reconnecting…", "renderer.js", "terminal message before re-attach"),
    ("Disconnected. Press Enter to reconnect.", "renderer.js", "terminal message when the stream exits"),
    ("press Enter to retry", "renderer.js", "terminal message after an attach failure"),
    ("Connection lost, reconnecting…", "renderer.js", "terminal message when the host closes"),
    ("Nothing selected. Ctrl+C is blocked in server consoles so the server is not stopped by accident.", "renderer.js", "toast"),
    ("Copied", "renderer.js", "toast"),
    # ---- broadcast --------------------------------------------------------
    ("All", "renderer.js", "broadcast select-all button"),
    ("None", "renderer.js", "broadcast select-none button"),
    ("selected", "renderer.js", "broadcast counter suffix"),
    ("Delay (s)", "renderer.js", "broadcast delay label"),
    ("Cancel", "renderer.js", "form / broadcast cancel button"),
    ("Send", "renderer.js", "broadcast send button"),
    ("No running consoles", "renderer.js", "broadcast empty list"),
    ("say Restart in 5 minutes", "renderer.js", "broadcast command placeholder"),
    ("Connect to a host first", "renderer.js", "toast"),
    ("Type a command", "renderer.js", "toast"),
    ("Pick at least one console", "renderer.js", "toast"),
    ("Sent to", "renderer.js", "toast prefix: 'Sent to N/M console(s)'"),
    ("console(s)", "renderer.js", "toast suffix"),
    ("connection lost, reconnecting", "renderer.js", "toast suffix after host name"),
    # ---- files ------------------------------------------------------------
    ("Up", "renderer.js", "files toolbar button"),
    ("Refresh", "renderer.js", "files toolbar button"),
    ("Back", "renderer.js", "editor toolbar button"),
    ("Save", "renderer.js", "editor toolbar button"),
    ("download", "renderer.js", "file row action"),
    ("rename", "renderer.js", "file row action"),
    ("delete", "renderer.js", "file row action"),
    ("Rename", "renderer.js", "form title"),
    ("Delete", "renderer.js", "confirm dialog prefix"),
    ("?", "renderer.js", "confirm dialog suffix"),
    ("empty", "renderer.js", "empty directory listing"),
    ("File too large", "renderer.js", "toast"),
    ("Not a text file", "renderer.js", "toast"),
    ("saving...", "renderer.js", "editor status"),
    ("saved", "renderer.js", "editor status"),
    ("B", "renderer.js", "size unit"),
    (" KB", "renderer.js", "size unit"),
    (" MB", "renderer.js", "size unit"),
    ("📁", "renderer.js", "directory icon"),
    ("📄", "renderer.js", "file icon"),
    # ---- toasts / notifications ------------------------------------------
    ("RoyalConsole", "renderer.js", "notification title when a console stops"),
    ("on", "renderer.js", "notification body 'name on host stopped'"),
    ("stopped", "renderer.js", "notification body"),
    ("toasts", "index.html", "toast container id (not visible)"),
]

seen = set()
catalog = []
missing = []
for entry in ENTRIES:
    text, where, note = entry[0], entry[1], entry[2]
    source_form = entry[3] if len(entry) > 3 else text
    if text in seen:
        continue
    seen.add(text)
    if source_form not in BLOB:
        missing.append(text)
    catalog.append({"string": text, "file": where, "context": note})

if missing:
    raise SystemExit("strings not found in source: %r" % (missing,))

with open(OUT, "w", encoding="utf-8") as fh:
    json.dump(catalog, fh, ensure_ascii=False, indent=2)
    fh.write("\n")
print("wrote %d entries to %s" % (len(catalog), OUT))
