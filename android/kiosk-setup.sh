#!/bin/bash
# Turn a USB-connected Kindle Fire HD 7 (3rd gen, 2013, Fire OS 4) into a UNIQLO SCREENSAVER kiosk.
# No root, nothing flashed: ./kiosk-undo.sh (or a factory reset) gives the tablet back.
#
#   curl -fsSL https://raw.githubusercontent.com/femifleming/uniqlo-screensaver/main/android/kiosk-setup.sh | bash
#   ./kiosk-setup.sh                  from a clone: builds the APK if the Android SDK is there, else downloads it
#
# Options:  --apk FILE     install this APK          --build        build from source (needs the SDK)
#           --media DIR    push this media folder     --no-media     don't touch the media on the tablet
#           --force-media  push the media even if the tablet already has it
set -e
REPO=femifleming/uniqlo-screensaver
APK_URL="https://github.com/$REPO/releases/latest/download/UNIQLO-SCREENSAVER-android.apk"
MEDIA_URL="https://github.com/$REPO/releases/download/media-v1/UNIQLO-SCREENSAVER-media.zip"
CACHE="${XDG_CACHE_HOME:-$HOME/.cache}/uniqlo-screensaver"
HERE=""
[ -n "${BASH_SOURCE[0]}" ] && [ -f "${BASH_SOURCE[0]}" ] && HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

APK=""; BUILD=0; MEDIA=""; MEDIA_MODE=auto
while [ $# -gt 0 ]; do
  case "$1" in
    --apk) APK="$2"; shift ;;
    --build) BUILD=1 ;;
    --media) MEDIA="$2"; shift ;;
    --no-media) MEDIA_MODE=skip ;;
    --force-media) MEDIA_MODE=force ;;
    *) echo "unknown option $1"; exit 1 ;;
  esac
  shift
done

command -v adb >/dev/null || { echo "adb not found. Mac: brew install --cask android-platform-tools  (see the README)"; exit 1; }
[ "$(adb get-state 2>/dev/null)" = "device" ] || {
  echo "No tablet on adb. Plug it in by USB, turn on Settings > Device Options > Developer Options > Enable ADB,"
  echo "and tap OK on the 'Allow USB debugging?' prompt on the tablet (tick 'Always allow')."; exit 1; }
mkdir -p "$CACHE"

echo "== the app"
if [ -z "$APK" ]; then
  if [ -n "$HERE" ] && [ -f "$HERE/build.sh" ] && { [ $BUILD = 1 ] || [ -d "${ANDROID_HOME:-$HOME/Library/Android/sdk}/build-tools/30.0.3" ]; }; then
    "$HERE/build.sh" >/dev/null && APK="$HERE/build/app.apk" && echo "built $APK"
  else
    echo "downloading the APK from the latest release"
    curl -fL --progress-bar -o "$CACHE/UNIQLO-SCREENSAVER-android.apk" "$APK_URL"
    APK="$CACHE/UNIQLO-SCREENSAVER-android.apk"
  fi
fi
if ! adb install -r "$APK" | tail -1 | grep -q Success; then
  echo "(an older copy signed with another key is installed: replacing it)"
  adb uninstall com.femi.uniqlo >/dev/null 2>&1 || true
  adb install "$APK" | tail -1
fi

if [ $MEDIA_MODE != skip ]; then
  echo "== the media (films, music, font) -> /sdcard/uqmedia"
  HAS=$(adb shell "[ -f /sdcard/uqmedia/uniqlock/uniqlock.json ] && echo yes" | tr -d '\r')
  if [ "$HAS" = yes ] && [ $MEDIA_MODE != force ]; then
    echo "already on the tablet (use --force-media to push it again)"
  else
    if [ -z "$MEDIA" ]; then
      for d in "$HERE/../media" "$HOME/Library/Application Support/UNIQLO SCREENSAVER/media" "$CACHE/media"; do
        [ -f "$d/uniqlock/uniqlock.json" ] && { MEDIA="$d"; break; }
      done
    fi
    if [ -z "$MEDIA" ]; then
      echo "downloading the media (about 750 MB)"
      curl -fL --progress-bar -o "$CACHE/media.zip" "$MEDIA_URL"
      (cd "$CACHE" && unzip -q -o media.zip && rm media.zip)
      MEDIA="$CACHE/media"
    fi
    echo "pushing $MEDIA (a few minutes over USB)"
    adb shell mkdir -p /sdcard/uqmedia
    for d in uniqlock calendar wakeup bgm weather fonts; do
      [ -d "$MEDIA/$d" ] && adb push "$MEDIA/$d" /sdcard/uqmedia/ | tail -1
    done
  fi
fi

echo "== settings"
adb shell settings put global stay_on_while_plugged_in 7      # screen never sleeps on power -> no lock screen
adb shell settings put system screen_off_timeout 2147483647
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell settings put global wifi_sleep_policy 2             # WiFi never sleeps
adb shell settings put global auto_time 1                     # network time over WiFi
adb shell settings put global auto_time_zone 1

echo "== start"
adb shell input keyevent KEYCODE_WAKEUP
adb shell input keyevent 82 >/dev/null 2>&1 || true            # MENU dismisses the swipe lock screen
adb shell am start -n com.femi.uniqlo/.MainActivity >/dev/null
echo
echo "Done: the tablet is running UNIQLO SCREENSAVER. Keep it plugged in."
echo "Join WiFi BEFORE this (for the time, the real weather and your city). To change WiFi later:"
echo "  adb shell am force-stop com.femi.uniqlo && adb shell am start -a android.settings.WIFI_SETTINGS"
echo "  ...then run this script again (or: adb shell am start -n com.femi.uniqlo/.MainActivity)."
