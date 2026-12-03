#!/usr/bin/env bash
# Print repo/APK size facts. Usage: scripts/size-report.sh [apk]
set -u
echo "tracked files : $(git ls-files 2>/dev/null | wc -l)"
echo "working tree  : $(du -sk . --exclude=.git 2>/dev/null | cut -f1) KB"
echo ".git          : $(du -sk .git 2>/dev/null | cut -f1) KB"
echo "node_modules dirs under android/: $(find android -type d -name node_modules 2>/dev/null | wc -l)"
echo "private-key files: $(scripts/check-secrets.sh . 2>/dev/null | sed -n '/private key/,/keystores/p' | grep -c '^\./' )"
if [ "${1:-}" ] && [ -f "$1" ]; then
  echo "APK           : $(stat -c %s "$1" 2>/dev/null || stat -f %z "$1") bytes"
  command -v apkanalyzer >/dev/null && { echo -n "download size : "; apkanalyzer apk download-size "$1"; }
  echo "largest entries:"; unzip -lv "$1" | sort -k1 -n -r | head -12
fi
