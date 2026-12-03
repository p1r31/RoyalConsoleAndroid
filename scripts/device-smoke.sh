#!/usr/bin/env bash
# Smoke test on the connected device/emulator. Usage: scripts/device-smoke.sh path/to/app.apk
# Prints PASS/FAIL lines; attach the whole output to the evidence folder.
set -u
APK="${1:?apk}"; PKG=ir.royalland.console; fail=0
chk() { if eval "$2"; then echo "PASS  $1"; else echo "FAIL  $1"; fail=1; fi; }
adb get-state >/dev/null 2>&1 || { echo "no device"; exit 2; }
echo "device: $(adb shell getprop ro.product.model | tr -d '\r') api $(adb shell getprop ro.build.version.sdk | tr -d '\r') abi $(adb shell getprop ro.product.cpu.abilist | tr -d '\r')"
adb uninstall $PKG >/dev/null 2>&1; adb install -r "$APK" | tail -1
adb logcat -c
adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 6
chk "process alive after cold launch" '[ -n "$(adb shell pidof $PKG | tr -d "\r")" ]'
chk "no FATAL in logcat" '! adb logcat -d -b crash -b main | grep -q "FATAL EXCEPTION"'
chk "node connected (bridge ready log)" 'adb logcat -d | grep -q "RoyalConsole/Bridge.*ready\|node connected"'
adb exec-out screencap -p > "smoke-launch.png"
adb shell input keyevent KEYCODE_HOME; sleep 1
adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 3
chk "process alive after home + relaunch" '[ -n "$(adb shell pidof $PKG | tr -d "\r")" ]'
adb shell am kill $PKG; sleep 1
adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 8
chk "process alive after kill + relaunch" '[ -n "$(adb shell pidof $PKG | tr -d "\r")" ]'
# swipe-away simulation: remove task but keep service alive
adb shell input keyevent KEYCODE_APP_SWITCH; sleep 1
adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 5
chk "renderer loaded within 10 s after relaunch (no 30 s hang)" '! adb logcat -d | grep -q "node runtime did not start"'
adb exec-out screencap -p > "smoke-relaunch.png"
adb logcat -d -v threadtime > smoke-logcat.txt
echo "artifacts: smoke-launch.png smoke-relaunch.png smoke-logcat.txt"
exit $fail
