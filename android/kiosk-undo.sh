#!/bin/bash
# Give the tablet back: remove the UNIQLO kiosk and restore the Fire defaults it changed.
#   curl -fsSL https://raw.githubusercontent.com/femifleming/uniqlo-screensaver/main/android/kiosk-undo.sh | bash
#   ./kiosk-undo.sh [--wipe-media]     (the media in /sdcard/uqmedia is kept unless --wipe-media)
set -e
[ "$(adb get-state 2>/dev/null)" = "device" ] || { echo "No tablet on adb."; exit 1; }
adb shell am force-stop com.femi.uniqlo || true
adb uninstall com.femi.uniqlo || true
adb shell settings put global stay_on_while_plugged_in 0
adb shell settings put system screen_off_timeout 300000
adb shell settings put system screen_brightness_mode 1
[ "$1" = "--wipe-media" ] && adb shell rm -rf /sdcard/uqmedia
adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null
echo "Done: the Fire launcher is back."
