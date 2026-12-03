#!/usr/bin/env bash
# Fail (exit 1) if the tree contains private keys, tokens or keystores. Usage: scripts/check-secrets.sh [dir]
set -u
DIR="${1:-.}"
fail=0
echo "== private key PEM/OpenSSH headers =="
# header followed by (optional PEM headers and) a real base64 body line; avoids flagging parser source that only mentions the header text
KEYRE='-----BEGIN [A-Z ]*PRIVATE KEY-----[ \t]*\r?\n([A-Za-z-]+: [^\n]*\n)*[ \t\r]*\n?[A-Za-z0-9+/=]{40,}'
hits=$(grep -rIlPz --exclude-dir=.git -- "$KEYRE" "$DIR" 2>/dev/null || true)
[ -n "$hits" ] && { echo "$hits" | head -20; echo "total: $(echo "$hits" | wc -l)"; fail=1; } || echo "none"
echo "== keystores / key files by name =="
names=$(find "$DIR" -path "$DIR/.git" -prune -o \( -name "*.jks" -o -name "*.keystore" -o -name "*.p12" -o -name "*.pfx" -o -name "id_rsa" -o -name "id_ed25519" -o -name "id_ecdsa" -o -name "id_dsa" -o -name ".env" \) -print 2>/dev/null)
[ -n "$names" ] && { echo "$names" | head -20; fail=1; } || echo "none"
echo "== common token patterns =="
tok=$(grep -rIlE --exclude-dir=.git "(ghp_[A-Za-z0-9]{36}|github_pat_[A-Za-z0-9_]{50,}|AKIA[0-9A-Z]{16}|xox[baprs]-[A-Za-z0-9-]{10,})" "$DIR" 2>/dev/null || true)
[ -n "$tok" ] && { echo "$tok"; fail=1; } || echo "none"
[ $fail -eq 0 ] && echo "OK: no secrets found" || echo "FAIL: secrets or key material found"
exit $fail
