#!/bin/bash
# Installs UNIQLO SCREENSAVER (unofficial fan rebuild) for the current macOS user.
#
#   One line in Terminal (downloads the latest release, about 750 MB):
#     curl -fsSL https://raw.githubusercontent.com/femifleming/uniqlo-screensaver/main/install-mac.sh | bash
#   From the release zip: right-click "Install UNIQLO SCREENSAVER.command" > Open
#   Uninstall:
#     curl -fsSL https://raw.githubusercontent.com/femifleming/uniqlo-screensaver/main/install-mac.sh | bash -s -- --uninstall
#
# It copies "UNIQLO SCREENSAVER.saver" to ~/Library/Screen Savers, clears the download quarantine
# (the screen saver is ad-hoc signed, not notarised) and opens the Screen Saver settings.
set -euo pipefail

REPO="femifleming/uniqlo-screensaver"
NAME="UNIQLO SCREENSAVER"
ASSET="UNIQLO-SCREENSAVER-mac.zip"
DEST="${SCREEN_SAVERS_DIR:-$HOME/Library/Screen Savers}"
SUPPORT="$HOME/Library/Application Support/$NAME"
VERSION="${UNIQLO_VERSION:-latest}"   # e.g. UNIQLO_VERSION=1.0.0

if [ "${1:-}" = "--uninstall" ]; then
  rm -rf "$DEST/$NAME.saver" "$SUPPORT"
  pkill -x legacyScreenSaver 2>/dev/null || true
  echo "Removed $NAME. Pick another screen saver in System Settings > Screen Saver."
  exit 0
fi

src=""
here="$(cd "$(dirname "${BASH_SOURCE[0]:-.}")" 2>/dev/null && pwd || true)"
if [ -n "$here" ] && [ -d "$here/$NAME.saver" ]; then
  src="$here/$NAME.saver"                       # run from the unzipped release folder
else
  tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
  if [ "$VERSION" = latest ]; then url="https://github.com/$REPO/releases/latest/download/$ASSET"
  else url="https://github.com/$REPO/releases/download/v$VERSION/$ASSET"; fi
  echo "Downloading $url (about 750 MB)..."
  curl -fL --progress-bar -o "$tmp/$ASSET" "$url"
  ditto -x -k "$tmp/$ASSET" "$tmp/x"
  src="$(find "$tmp/x" -maxdepth 3 -name "$NAME.saver" -type d | head -1)"
  [ -n "$src" ] || { echo "The download has no $NAME.saver" >&2; exit 1; }
fi

mkdir -p "$DEST"
rm -rf "$DEST/$NAME.saver"
ditto "$src" "$DEST/$NAME.saver"
/usr/bin/xattr -dr com.apple.quarantine "$DEST/$NAME.saver" 2>/dev/null || true
pkill -x legacyScreenSaver 2>/dev/null || true   # so a running copy of an older version is reloaded

echo
echo "Installed: $DEST/$NAME.saver"
echo "Now choose it: System Settings > Screen Saver > \"$NAME\" (under Other)."
echo "Its Options button has the sound switch."
if [ -z "${SCREEN_SAVERS_DIR:-}" ]; then
  open "x-apple.systempreferences:com.apple.ScreenSaver-Settings.extension" 2>/dev/null || open -b com.apple.systempreferences || true
fi
