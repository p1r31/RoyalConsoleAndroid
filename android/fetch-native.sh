#!/usr/bin/env bash
# Reference replacement for android/fetch-native.sh with real SHA-256 verification (BUGS.md B-03, B-29).
# Test overrides: RC_NODE_URL, RC_NODE_SHA256, RC_ABIS (space separated). Production uses the pinned defaults.
set -euo pipefail

VERSION="v18.20.4"
# MUST be recomputed from the real release zip and cross-checked with the upstream digest before trusting:
#   gh api repos/nodejs-mobile/nodejs-mobile/releases/tags/$VERSION --jq '.assets[] | {name, digest}'
SHA256="${RC_NODE_SHA256:-bd7321eaa1a7602fbe0bb87302df2d79d87835cf4363fbdd17c350dbb485c2af}"
URL="${RC_NODE_URL:-https://github.com/nodejs-mobile/nodejs-mobile/releases/download/${VERSION}/nodejs-mobile-${VERSION}-android.zip}"
HERE="$(cd "$(dirname "$0")" && pwd)"
LIBS="$HERE/app/src/main/jniLibs"
CACHE="$HERE/build/nodejs-mobile-${VERSION}.zip"
ABIS=(${RC_ABIS:-arm64-v8a armeabi-v7a})
[ -n "${RC_WITH_X86:-}" ] && ABIS+=(x86_64)

sha_of() { if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi; }
zip_ok() { [ "$(sha_of "$1")" = "$SHA256" ]; }

# Early exit only when every wanted ABI lib is present AND matches the recorded per-ABI pin.
PIN="$HERE/libnode.sha256"   # lines: "<sha256>  <abi>/libnode.so"
if [ -f "$PIN" ]; then
  ok=1
  for abi in "${ABIS[@]}"; do
    f="$LIBS/$abi/libnode.so"; want="$(grep " $abi/libnode.so\$" "$PIN" | cut -d' ' -f1 || true)"
    [ -f "$f" ] && [ -n "$want" ] && [ "$(sha_of "$f")" = "$want" ] || { ok=0; break; }
  done
  [ $ok -eq 1 ] && { echo "libnode.so present and verified for: ${ABIS[*]}"; exit 0; }
fi

mkdir -p "$LIBS" "$HERE/build"
if [ -f "$CACHE" ] && ! zip_ok "$CACHE"; then echo "cached archive failed SHA-256 check, discarding" >&2; rm -f "$CACHE"; fi
if [ ! -f "$CACHE" ]; then
  echo "Downloading $URL"
  case "$URL" in file://*) cp "${URL#file://}" "$CACHE" ;; *) curl -fL --retry 5 -o "$CACHE" "$URL" ;; esac
  zip_ok "$CACHE" || { echo "ERROR: SHA-256 mismatch for downloaded archive (expected $SHA256, got $(sha_of "$CACHE"))" >&2; rm -f "$CACHE"; exit 1; }
fi

TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
unzip -q -o "$CACHE" -d "$TMP"
: > "$PIN.new"
for abi in "${ABIS[@]}"; do
  [ -f "$TMP/bin/$abi/libnode.so" ] || { echo "ERROR: $abi/libnode.so missing in archive" >&2; exit 1; }
  mkdir -p "$LIBS/$abi"; cp "$TMP/bin/$abi/libnode.so" "$LIBS/$abi/libnode.so"
  echo "$(sha_of "$LIBS/$abi/libnode.so")  $abi/libnode.so" >> "$PIN.new"
done
[ -f "$PIN" ] || mv "$PIN.new" "$PIN"   # first run records pins; commit libnode.sha256 after you verified them independently
rm -f "$PIN.new"
echo "Installed verified libnode.so for: ${ABIS[*]}"
