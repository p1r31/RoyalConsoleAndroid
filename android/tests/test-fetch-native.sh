#!/usr/bin/env bash
# HARNESS tests for android/fetch-native.sh (BUGS.md B-03, B-29).
# Creates a fake nodejs-mobile archive and checks the SHA-256 gates.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
T="$(mktemp -d)"
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/src/bin/arm64-v8a" "$T/src/bin/armeabi-v7a" "$T/proj/app/src/main/jniLibs" "$T/proj/build"
echo fake64 > "$T/src/bin/arm64-v8a/libnode.so"
echo fake32 > "$T/src/bin/armeabi-v7a/libnode.so"
(cd "$T/src" && zip -qr ../fake.zip bin)
cp "$ROOT/fetch-native.sh" "$T/proj/fetch-native.sh"
GOOD="$(sha256sum "$T/fake.zip" | cut -d' ' -f1)"
U="file://$T/fake.zip"
fail=0

cd "$T/proj"
RC_NODE_URL="$U" RC_NODE_SHA256=deadbeef bash fetch-native.sh >/dev/null 2>&1
[ $? -ne 0 ] && echo "PASS T1 wrong archive hash fails the build" || { echo "FAIL T1"; fail=1; }

RC_NODE_URL="$U" RC_NODE_SHA256="$GOOD" bash fetch-native.sh >/dev/null 2>&1
if [ $? -eq 0 ] && [ -f app/src/main/jniLibs/armeabi-v7a/libnode.so ]; then
  echo "PASS T2 correct hash installs both ABIs"
else
  echo "FAIL T2"; fail=1
fi

rm -f libnode.sha256
echo X >> build/nodejs-mobile-v18.20.4.zip
RC_NODE_URL="$U" RC_NODE_SHA256="$GOOD" bash fetch-native.sh 2>&1 | grep -q "discarding"
[ $? -eq 0 ] && echo "PASS T3 tampered cached zip is discarded" || { echo "FAIL T3"; fail=1; }

echo evil > app/src/main/jniLibs/arm64-v8a/libnode.so
RC_NODE_URL="$U" RC_NODE_SHA256="$GOOD" bash fetch-native.sh >/dev/null 2>&1
[ "$(cat app/src/main/jniLibs/arm64-v8a/libnode.so)" = "fake64" ]
[ $? -eq 0 ] && echo "PASS T4 tampered library is replaced via the per-ABI pin" || { echo "FAIL T4"; fail=1; }

exit $fail
