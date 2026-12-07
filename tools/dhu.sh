#!/bin/bash
# Indoor Android Auto loop: build, put the APK on the phone, start the Desktop
# Head Unit and grab a frame.
#
# Two transports:
#   tools/dhu.sh          ADB tunnel — needs the phone's "head unit server",
#                         which Android Auto 18.x no longer offers.
#   tools/dhu.sh --usb    USB accessory mode — the DHU claims the phone over
#                         USB itself. Works on AA 18.x. Needs the phone
#                         UNLOCKED (AA starts on the phone when the link opens),
#                         and the DHU releases the adb server to own the cable.
#
# `adb install` is right for this loop — the DHU counts as a developer head
# unit and skips the installer-record check the truck enforces. The truck
# still needs KingInstaller.
#
# Usage: tools/dhu.sh [--usb] [serial]
set -u

SDK=${ANDROID_HOME:-C:/dev}
ADB=${ADB:-adb}
DHU_DIR="$SDK/extras/google/auto"
APK=app/build/outputs/apk/debug/app-debug.apk
SHOT=build/dhu/dhu.png

USB=0
SERIAL=""
for arg in "$@"; do
  case "$arg" in
    --usb) USB=1 ;;
    *) SERIAL=$arg ;;
  esac
done

pick_phone() {
  "$ADB" devices | awk '/[[:space:]]device$/ {print $1}' | while read -r s; do
    case "$s" in emulator-*) continue ;; esac
    maker=$("$ADB" -s "$s" shell getprop ro.product.manufacturer 2>/dev/null | tr -d '\r')
    case "$maker" in *Peloton*) continue ;; esac
    echo "$s"
    break
  done
}

if [ -z "$SERIAL" ]; then
  SERIAL=$(pick_phone)
fi
if [ -z "$SERIAL" ]; then
  echo "No phone on adb. Plug it in with USB debugging on, or: adb connect <ip>:5555"
  exit 1
fi
MODEL=$("$ADB" -s "$SERIAL" shell getprop ro.product.model 2>/dev/null | tr -d '\r')
echo "phone: $SERIAL ($MODEL), transport: $([ "$USB" = 1 ] && echo usb || echo adb-tunnel)"

./gradlew -q assembleDebug || exit 1
"$ADB" -s "$SERIAL" install -r "$APK" | tail -1

if [ "$USB" = 1 ]; then
  # The DHU must own the cable, so hand it over and start it before anything
  # else touches the device.
  "$ADB" kill-server >/dev/null 2>&1
  sleep 1
  ( cd "$DHU_DIR" && ./desktop-head-unit.exe --usb="$SERIAL" > /tmp/dhu.log 2>&1 & )
  sleep 8
  # Best effort: bring adb back over TCP only (USB now belongs to the DHU).
  "$ADB" start-server >/dev/null 2>&1
else
  "$ADB" -s "$SERIAL" forward tcp:5277 tcp:5277 >/dev/null
  if ! tasklist //FI "IMAGENAME eq desktop-head-unit.exe" 2>/dev/null | grep -qi desktop-head-unit; then
    ( cd "$DHU_DIR" && ./desktop-head-unit.exe > /tmp/dhu.log 2>&1 & )
    sleep 4
  fi
fi

powershell.exe -NoProfile -ExecutionPolicy Bypass -File tools/dhu-shot.ps1 "$SHOT" 2>&1 | tail -1

echo "--- DHU log ---"
tail -12 /tmp/dhu.log 2>/dev/null
echo "--- last crash on the phone (empty is good) ---"
"$ADB" -s "$SERIAL" logcat -d -b crash 2>/dev/null | tail -15
