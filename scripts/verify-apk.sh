#!/usr/bin/env bash
# Verify a RELEASE apk. Exit non-zero on any failed check. Usage: scripts/verify-apk.sh app-release.apk
set -u
APK="${1:?apk path}"; fail=0
chk() { if eval "$2"; then echo "PASS  $1"; else echo "FAIL  $1"; fail=1; fi; }
command -v apksigner >/dev/null || { echo "apksigner not in PATH (Android build-tools)"; exit 2; }
CERTS="$(apksigner verify --verbose --print-certs "$APK" 2>&1)"
chk "signature verifies" 'apksigner verify "$APK" >/dev/null 2>&1'
chk "not signed with the Android Debug key" '! echo "$CERTS" | grep -qi "Android Debug"'
LIBS="$(unzip -l "$APK" | awk '{print $4}' | grep '^lib/' || true)"
chk "has arm64-v8a libnode.so" 'echo "$LIBS" | grep -q "^lib/arm64-v8a/libnode.so$"'
chk "has armeabi-v7a libnode.so" 'echo "$LIBS" | grep -q "^lib/armeabi-v7a/libnode.so$"'
chk "has arm64-v8a libroyalnode.so" 'echo "$LIBS" | grep -q "^lib/arm64-v8a/libroyalnode.so$"'
chk "has armeabi-v7a libroyalnode.so" 'echo "$LIBS" | grep -q "^lib/armeabi-v7a/libroyalnode.so$"'
chk "no x86/x86_64 libs in release" '! echo "$LIBS" | grep -qE "^lib/x86"'
chk "no private keys inside assets" '! (T=$(mktemp -d); unzip -q "$APK" "assets/*" -d "$T" 2>/dev/null; scripts/check-secrets.sh "$T" >/dev/null 2>&1; r=$?; rm -rf "$T"; [ $r -ne 0 ])'
if command -v zipalign >/dev/null; then
  if zipalign -c -P 16 -v 4 "$APK" >/dev/null 2>&1; then echo "INFO  zipalign 16 KB check: aligned"; else echo "INFO  zipalign 16 KB check: NOT 16 KB aligned (record in release notes)"; fi
fi
command -v aapt2 >/dev/null && aapt2 dump badging "$APK" | grep -E "^package:|native-code|targetSdkVersion|sdkVersion:" 
echo "sha256: $(sha256sum "$APK" | cut -d' ' -f1)"
exit $fail
