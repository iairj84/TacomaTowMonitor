#!/usr/bin/env bash
# Why is "Tacoma Tow Temps" missing from Android Auto?
#
# Read-only. Prints the phone's Android Auto version, both install-record fields
# Android Auto validates a projection app against, and the CAR.VALIDATOR lines
# it logged for this package. The two fields must read:
#
#   installerPackageName   com.android.vending
#   initiatingPackageName  com.google.android.packageinstaller
#
# Usage: tools/aa-doctor.sh [device-serial]
#        tools/aa-doctor.sh            # only when exactly one phone is attached

set -uo pipefail

PKGS="com.tacomatow.monitor.debug com.tacomatow.monitor"
AA=com.google.android.projection.gearhead

if ! command -v adb >/dev/null; then
  echo "adb is not on PATH (C:/dev/platform-tools)." >&2
  exit 1
fi

SERIAL=${1:-}
if [ -z "$SERIAL" ]; then
  SERIAL=$(adb devices | awk '$2 == "device" { print $1 }')
  COUNT=$(printf '%s\n' "$SERIAL" | grep -c . || true)
  if [ "$COUNT" -eq 0 ]; then
    echo "No phone attached. Plug it in, or pass the serial:" >&2
    adb devices >&2
    exit 1
  fi
  if [ "$COUNT" -gt 1 ]; then
    echo "More than one device — pass the serial:" >&2
    adb devices >&2
    exit 1
  fi
fi

adbs() { adb -s "$SERIAL" shell "$@" 2>/dev/null; }

echo "device   : $(adbs getprop ro.product.model)  Android $(adbs getprop ro.build.version.release)"
echo "AA       : $(adbs dumpsys package "$AA" | grep -m1 'versionName=' | tr -d ' ')"
echo

found=0
for pkg in $PKGS; do
  dump=$(adbs dumpsys package "$pkg")
  # dumpsys answers with its header even for an absent package; versionName=
  # only appears once the package exists on the device.
  if ! printf '%s\n' "$dump" | grep -q 'versionName='; then
    continue
  fi
  found=1
  ver=$(printf '%s\n' "$dump" | grep -m1 'versionName=' | tr -d ' ')
  inst=$(printf '%s\n' "$dump" | grep -m1 'installerPackageName=' | tr -d ' ')
  init=$(printf '%s\n' "$dump" | grep -m1 'initiatingPackageName=' | tr -d ' ')
  echo "package  : $pkg  $ver"
  echo "  ${inst:-installerPackageName: not reported by dumpsys on this build}"
  echo "  ${init:-initiatingPackageName: not reported by dumpsys on this build}"
  if [ -z "$inst" ] || [ -z "$init" ]; then
    echo "             read both in KingInstaller -> Check and Reinstall App"
  fi
  case "$inst" in
    *com.android.vending*) inst_ok=1 ;;
    *) inst_ok=0 ;;
  esac
  case "$init" in
    *com.google.android.packageinstaller*) init_ok=1 ;;
    *) init_ok=0 ;;
  esac
  if [ "$inst_ok" = 1 ] && [ "$init_ok" = 1 ]; then
    echo "  record   : OK — Android Auto should accept this package"
  else
    echo "  record   : WRONG — Android Auto denies a projection app with this record"
    [ "$inst_ok" = 0 ] && echo "             installer must be com.android.vending (KingInstaller + Shizuku)"
    [ "$init_ok" = 0 ] && echo "             initiator must be com.google.android.packageinstaller (never com.android.shell)"
  fi
  echo
done

if [ "$found" = 0 ]; then
  echo "Neither package is installed. Install TacomaTowMonitor-v0.9.40-debug.apk"
  echo "through KingInstaller (package id ends in .debug)."
  exit 1
fi

echo "validator: last Android Auto decisions in the current log buffer"
# AA logs every app it considers as CAR.VALIDATOR; the denial reason is the
# useful half ("Package DENIED; failed all other checks").
adbs logcat -d -v brief 2>/dev/null | grep -i 'CAR.VALIDATOR' | tail -12 | sed 's/^/  /'
echo
echo "If the log is empty, force-stop Android Auto, then reconnect or reopen it:"
echo "  adb -s $SERIAL shell am force-stop $AA"
