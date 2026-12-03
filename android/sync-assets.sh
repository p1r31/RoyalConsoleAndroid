#!/usr/bin/env bash
# Assemble the Android assets from the unmodified Electron sources. Deterministic:
# runs `npm ci` from the committed lockfile, copies only runtime files, prunes
# tests/docs from node_modules and writes the version + content hash.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
ASSETS="$HERE/app/src/main/assets"
WWW="$ASSETS/www"
NP="$ASSETS/nodejs-project"
NM="$ROOT/node_modules"

cd "$ROOT"
if [ ! -d "$NM/ssh2" ] || [ ! -d "$NM/@xterm/xterm" ]; then
  echo "[sync-assets] installing production dependencies from package-lock.json"
  npm ci --omit=dev --ignore-scripts
fi

rm -rf "$WWW" "$NP"
mkdir -p "$WWW/src" "$WWW/node_modules/@xterm" "$NP"

# ---- renderer (single source of truth: src/) ------------------------------
cp "$ROOT/src/index.html" "$WWW/src/index.html"
cp "$ROOT/src/style.css" "$WWW/src/style.css"
cp "$ROOT/src/renderer.js" "$WWW/src/renderer.js"
cp "$HERE/preload-android.js" "$WWW/src/preload-android.js"

mkdir -p "$WWW/node_modules/@xterm/xterm/lib" "$WWW/node_modules/@xterm/xterm/css" \
         "$WWW/node_modules/@xterm/addon-fit/lib"
cp "$NM/@xterm/xterm/lib/xterm.js" "$WWW/node_modules/@xterm/xterm/lib/xterm.js"
cp "$NM/@xterm/xterm/css/xterm.css" "$WWW/node_modules/@xterm/xterm/css/xterm.css"
cp "$NM/@xterm/addon-fit/lib/addon-fit.js" "$WWW/node_modules/@xterm/addon-fit/lib/addon-fit.js"

mkdir -p "$WWW/fonts"
cp "$HERE/fonts/CascadiaMono.ttf" "$WWW/fonts/CascadiaMono.ttf"

# ---- node runtime ---------------------------------------------------------
cp "$ROOT/src/main.js" "$NP/main.js"
cp "$ROOT/package.json" "$NP/package.json"
mkdir -p "$NP/node_modules"
for pkg in ssh2 yaml asn1 tweetnacl bcrypt-pbkdf safer-buffer; do
  rm -rf "$NP/node_modules/$pkg"
  cp -r "$NM/$pkg" "$NP/node_modules/$pkg"
done
# ssh2's optional native addons cannot load on Android; ssh2 uses a pure-JS
# fallback when they are absent.
rm -rf "$NP/node_modules/cpu-features" "$NP/node_modules/nan" "$NP/node_modules/buildcheck"
mkdir -p "$NP/node_modules/electron"
cp "$HERE/nodejs-shim/electron/index.js" "$NP/node_modules/electron/index.js"
cp "$HERE/nodejs-shim/electron/bridge.js" "$NP/node_modules/electron/bridge.js"
cat > "$NP/node_modules/electron/package.json" <<'JSON'
{ "name": "electron", "version": "0.0.0-android", "main": "index.js" }
JSON

bash "$HERE/scripts/prune-nodejs-project.sh" "$NP"

# ---- version + content hash ----------------------------------------------
VERSION_NAME=$(grep '^VERSION_NAME=' "$HERE/version.properties" | cut -d= -f2)
printf '{"version":"%s"}\n' "$VERSION_NAME" > "$NP/rc-version.json"
( cd "$ASSETS" && find . -type f ! -name rc-assets.sha256 -print0 | sort -z | xargs -0 sha256sum ) > "$ASSETS/rc-assets.sha256"

echo "[sync-assets] version $VERSION_NAME"
du -sh "$WWW" "$NP"
