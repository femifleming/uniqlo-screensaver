#!/bin/bash
# Build the UNIQLO kiosk APK with the raw SDK tools (no Gradle, no AndroidX).
# Uses the legacy `dx` dexer: build-tools 34's d8 (R8 8.2.2) crashes on anonymous
# classes implementing nested interfaces (every Android listener) — a known R8 bug.
set -e
cd "$(dirname "$0")"
ANDROID_HOME=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
BT="$ANDROID_HOME/build-tools/34.0.0"
DX="$ANDROID_HOME/build-tools/30.0.3/dx"
AJAR="$ANDROID_HOME/platforms/android-19/android.jar"
# dx needs Java 8-17: $JAVA17, else macOS's java_home -v 17, else $JAVA_HOME
if [ -z "$JAVA17" ]; then
  JAVA17=$(/usr/libexec/java_home -v 17 2>/dev/null || true)
  [ -z "$JAVA17" ] && JAVA17="$JAVA_HOME"
fi
for f in "$BT/aapt2" "$DX" "$AJAR"; do
  [ -e "$f" ] || { echo "missing $f - install: sdkmanager 'build-tools;34.0.0' 'build-tools;30.0.3' 'platforms;android-19'"; exit 1; }
done
# a local signing key (not in git); the same key must sign every update of an installed copy
[ -f debug.keystore ] || keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
    -alias androiddebugkey -dname "CN=UNIQLO SCREENSAVER" -keyalg RSA -keysize 2048 -validity 36500 >/dev/null 2>&1
OUT=build
MINSDK=19
TARGETSDK=19
VCODE="${VCODE:-1}"
VNAME="${VNAME:-1.0}"

rm -rf "$OUT"; mkdir -p "$OUT/gen" "$OUT/obj" "$OUT/dex"

echo "[1/6] aapt2 compile resources"
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"

echo "[2/6] aapt2 link -> base apk + R.java"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$AJAR" \
    --manifest AndroidManifest.xml --java "$OUT/gen" "$OUT/res.zip" \
    --min-sdk-version $MINSDK --target-sdk-version $TARGETSDK \
    --version-code "$VCODE" --version-name "$VNAME" --no-version-vectors

echo "[3/6] javac"
find src "$OUT/gen" -name '*.java' > "$OUT/srcs.txt"
javac -source 8 -target 8 -encoding UTF-8 -Xlint:-options -nowarn \
    -bootclasspath "$AJAR" -d "$OUT/obj" @"$OUT/srcs.txt"

echo "[4/6] dx -> classes.dex"
JAVA_HOME="$JAVA17" "$DX" --dex --min-sdk-version=$MINSDK \
    --output="$OUT/dex/classes.dex" "$OUT/obj"

echo "[5/6] assemble + align"
cp "$OUT/base.apk" "$OUT/app.unsigned.apk"
( cd "$OUT/dex" && zip -q -X "../app.unsigned.apk" classes.dex )
"$BT/zipalign" -f -p 4 "$OUT/app.unsigned.apk" "$OUT/app.aligned.apk"

echo "[6/6] sign"
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android \
    --min-sdk-version $MINSDK --v2-signing-enabled true \
    --out "$OUT/app.apk" "$OUT/app.aligned.apk"

echo "BUILT: $OUT/app.apk"
