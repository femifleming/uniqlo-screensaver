#!/bin/bash
# Builds UNIQLO SCREENSAVER.app and UNIQLO SCREENSAVER.saver (arm64 + x86_64) into ./build
#   ./build.sh           app + saver
#   ./build.sh saver     only the screen saver (what the releases ship)
# If ./media exists it is copied into the bundles; without it the saver reads
# ~/Library/Application Support/UNIQLO SCREENSAVER/media (see tools/fetch_media.py).
set -euo pipefail
cd "$(dirname "$0")"
B=build; rm -rf $B; mkdir -p $B
NAME="UNIQLO SCREENSAVER"
VERSION="${VERSION:-1.0.0}"
WHAT="${1:-all}"
copy_media() {   # $1 = Resources dir
  if [ -d media ]; then rsync -a --exclude .DS_Store media/ "$1/media/"; fi
}
THUMB=assets/saver-thumbnail.png
[ -f assets/thumbnail.png ] && THUMB=assets/thumbnail.png   # a local thumbnail overrides the public one

# --- app
if [ "$WHAT" != saver ]; then
APP="$B/$NAME.app/Contents"
mkdir -p "$APP/MacOS" "$APP/Resources"
for arch in arm64 x86_64; do
  swiftc -O -target $arch-apple-macos13.0 -parse-as-library -module-name UniqloApp \
    src/UniqloStage.swift src/Uniqlock.swift src/App.swift -o "$B/app-$arch"
done
lipo -create "$B"/app-* -o "$APP/MacOS/UniqloScreensaver"; rm "$B"/app-*
copy_media "$APP/Resources"
cp assets/AppIcon.icns "$APP/Resources/AppIcon.icns"
cat > "$APP/Info.plist" <<PL
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>CFBundleExecutable</key><string>UniqloScreensaver</string>
  <key>CFBundleIdentifier</key><string>com.uniqlo-rebuild.app</string>
  <key>CFBundleName</key><string>$NAME</string>
  <key>CFBundleDisplayName</key><string>$NAME</string>
  <key>CFBundleIconFile</key><string>AppIcon</string>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleShortVersionString</key><string>$VERSION</string>
  <key>CFBundleVersion</key><string>$VERSION</string>
  <key>LSMinimumSystemVersion</key><string>13.0</string>
  <key>NSHighResolutionCapable</key><true/>
</dict></plist>
PL
codesign --force --sign - "$B/$NAME.app"
fi

# --- screensaver
SV="$B/$NAME.saver/Contents"
mkdir -p "$SV/MacOS" "$SV/Resources"
for arch in arm64 x86_64; do
  swiftc -O -target $arch-apple-macos13.0 -parse-as-library -module-name UniqloSaver \
    -emit-library -Xlinker -bundle -Xlinker -undefined -Xlinker dynamic_lookup \
    src/UniqloStage.swift src/Uniqlock.swift src/Saver.swift -o "$B/saver-$arch" 2>/dev/null || \
  swiftc -O -target $arch-apple-macos13.0 -parse-as-library -module-name UniqloSaver \
    -emit-library src/UniqloStage.swift src/Uniqlock.swift src/Saver.swift -o "$B/saver-$arch"
done
lipo -create "$B"/saver-* -o "$SV/MacOS/UniqloSaver"; rm "$B"/saver-*
copy_media "$SV/Resources"
cp "$THUMB" "$SV/Resources/thumbnail.png"
cp "$THUMB" "$SV/Resources/thumbnail@2x.png"
cat > "$SV/Info.plist" <<PL
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>CFBundleExecutable</key><string>UniqloSaver</string>
  <key>CFBundleIdentifier</key><string>com.uniqlo-rebuild.screensaver</string>
  <key>CFBundleName</key><string>$NAME</string>
  <key>CFBundlePackageType</key><string>BNDL</string>
  <key>CFBundleShortVersionString</key><string>$VERSION</string>
  <key>CFBundleVersion</key><string>$VERSION</string>
  <key>NSPrincipalClass</key><string>UniqloSaverView</string>
  <key>CFBundleInfoDictionaryVersion</key><string>6.0</string>
  <key>CFBundleDevelopmentRegion</key><string>English</string>
  <key>CFBundleSupportedPlatforms</key><array><string>MacOSX</string></array>
  <key>CFBundleDisplayName</key><string>UNIQLO SCREENSAVER</string>
  <key>LSMinimumSystemVersion</key><string>13.0</string>
</dict></plist>
PL
codesign --force --sign - "$B/$NAME.saver"
echo "built: $B"
