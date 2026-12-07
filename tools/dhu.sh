#!/bin/bash
# Indoor Android Auto loop: build, put the APK on the phone, forward the
# head-unit socket and (re)start the Desktop Head Unit, then grab a frame.
#
# `adb install` is the right call here — the DHU counts as a developer head
# unit and skips the installer-record check the truck enforces. Install with
# KingInstaller for the truck; nothing else changes.
#
# Once on the phone (Android 10+ path):
#   Settings → Connected devices → Connection preferences → Android Auto →
#   scroll to Version, tap it 10 times → ⋮ → Developer settings →
#   enable "Add new cars to Android Auto" → ⋮ → Start head unit server.
# "Start head unit server" is the one to redo each session.
#
# Usage: tools/dhu.sh [serial]
set -u

SDK=${ANDROID_HOME:-C:/dev}
ADB=${ADB:-adb}
DHU_DIR="$SDK/extras/google/auto"
APK=app/build/outputs/apk/debug/app-debug.apk
SHOT=build/dhu/dhu.png

pick_phone() {
  "$ADB" devices | awk '/[[:space:]]device$/ {print $1}' | while read -r s; do
    case "$s" in emulator-*) continue ;; esac
    maker=$("$ADB" -s "$s" shell getprop ro.product.manufacturer 2>/dev/null | tr -d '\r')
    case "$maker" in *Peloton*) continue ;; esac
    echo "$s"
    break
  done
}

SERIAL=${1:-$(pick_phone)}
if [ -z "$SERIAL" ]; then
  echo "No phone on adb. Plug it in with USB debugging on, or: adb connect <ip>:5555"
  exit 1
fi
MODEL=$("$ADB" -s "$SERIAL" shell getprop ro.product.model 2>/dev/null | tr -d '\r')
echo "phone: $SERIAL ($MODEL)"

./gradlew -q assembleDebug || exit 1
"$ADB" -s "$SERIAL" install -r "$APK" | tail -1
"$ADB" -s "$SERIAL" forward tcp:5277 tcp:5277 >/dev/null

if ! tasklist //FI "IMAGENAME eq desktop-head-unit.exe" 2>/dev/null | grep -qi desktop-head-unit; then
  ( cd "$DHU_DIR" && ./desktop-head-unit.exe > /tmp/dhu.log 2>&1 & )
  sleep 4
fi

powershell.exe -NoProfile -ExecutionPolicy Bypass -File tools/dhu-shot.ps1 "$SHOT" 2>&1 | tail -1

echo "--- DHU log ---"
tail -6 /tmp/dhu.log 2>/dev/null
echo "--- last crash on the phone (empty is good) ---"
"$ADB" -s "$SERIAL" logcat -d -b crash 2>/dev/null | tail -12
