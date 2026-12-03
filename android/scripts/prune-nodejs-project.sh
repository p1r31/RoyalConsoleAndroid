#!/usr/bin/env bash
# Remove files the Android runtime never loads from a generated nodejs-project dir.
# Usage: scripts/prune-nodejs-project.sh <path-to>/nodejs-project   (safe to run repeatedly)
set -euo pipefail
NP="${1:?usage: prune-nodejs-project.sh <nodejs-project dir>}"
[ -d "$NP/node_modules" ] || { echo "no node_modules in $NP"; exit 1; }
before=$(du -sk "$NP" | cut -f1)
# whole directories that are tests/examples/CI in any package.
# DO NOT remove dirs named doc/docs: yaml/dist/doc/*.js is runtime code (found by testing).
find "$NP/node_modules" -type d \( -name test -o -name tests -o -name __tests__ -o -name example -o -name examples -o -name .github -o -name benchmark -o -name benchmarks -o -name fixtures \) -prune -exec rm -rf {} + 2>/dev/null || true
# ssh2 optional native crypto addon sources and build files (cannot load on nodejs-mobile; pure JS fallback is used)
rm -rf "$NP/node_modules/ssh2/src" "$NP/node_modules/ssh2/binding.gyp" "$NP/node_modules/ssh2/util" 2>/dev/null || true
# docs and metadata noise (keep package.json and LICENSE files for notices)
find "$NP/node_modules" -type f \( -iname "*.md" -o -iname "*.markdown" -o -iname "*.map" -o -iname "*.ts" -o -iname ".eslintrc*" -o -iname ".npmignore" -o -iname ".travis.yml" -o -iname ".editorconfig" -o -iname "*.gyp" -o -iname "*.gypi" -o -iname "CHANGELOG*" -o -iname "HISTORY*" \) ! -iname "*.d.ts.keep" -delete
# NOTE: do not delete files by grepping for key headers: ssh2/lib/protocol/keyParser.js contains the header
# strings as parser code and is required at runtime. Use scripts/check-secrets.sh (matches real key bodies).
after=$(du -sk "$NP" | cut -f1)
echo "pruned $NP: ${before} KB -> ${after} KB; files: $(find "$NP" -type f | wc -l)"
