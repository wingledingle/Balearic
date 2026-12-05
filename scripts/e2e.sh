#!/usr/bin/env bash
# End-to-end test on a running emulator/device reachable by adb.
# Installs the debug APK, enables Balearic's accessibility service, starts the server
# with a known token, then drives it over HTTP/MCP with tests/e2e.py.
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=${E2E_OUT:-e2e-out}
mkdir -p "$OUT"
APK=app/build/outputs/apk/debug/app-debug.apk
PKG=dev.balearic
TOKEN=e2e-$(date +%s)

adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done
adb shell input keyevent KEYCODE_WAKEUP || true
adb shell wm dismiss-keyguard || true
adb shell settings put global stay_on_while_plugged_in 7

adb install -r -g "$APK"
adb shell pm grant $PKG android.permission.WRITE_SECURE_SETTINGS
adb shell appops set $PKG ACCESS_RESTRICTED_SETTINGS allow || true

# Pre-seed preferences: known token, onboarding done (debug build => run-as works).
adb shell "run-as $PKG sh -c 'mkdir -p shared_prefs && cat > shared_prefs/balearic.xml'" <<XML
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="token">$TOKEN</string>
    <boolean name="onboarded" value="true" />
</map>
XML

adb shell settings put secure enabled_accessibility_services $PKG/$PKG.a11y.AgentAccessibilityService
adb shell settings put secure accessibility_enabled 1
adb shell am start -W -n $PKG/.ui.MainActivity
sleep 3
adb shell screencap -p /sdcard/app-home.png && adb pull /sdcard/app-home.png "$OUT/app-home.png" || true

adb forward tcp:8765 tcp:8765
status=0
BALEARIC_URL=http://127.0.0.1:8765 BALEARIC_TOKEN=$TOKEN E2E_OUT=$OUT python3 tests/e2e.py || status=$?
adb logcat -d > "$OUT/logcat.txt" || true
adb shell run-as $PKG cat files/audit.log > "$OUT/audit.log" 2>/dev/null || true
exit $status
