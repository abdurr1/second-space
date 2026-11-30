#!/usr/bin/env bash
# Builds dist/SecondSpace-v1.0.apk using only the Android build-tools and a JDK.
# (javac + d8 + aapt2 + zipalign + apksigner -- no Gradle, no network.)
#
# Run from Git Bash on Windows:  bash tools/build.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

# SDK: explicit env, then the project-local copy, then the usual system spots.
SDK=""
for c in "${ANDROID_SDK:-}" "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" \
         "$ROOT/tools/sdk" "$LOCALAPPDATA/Android/Sdk"; do
  [ -n "$c" ] && [ -d "$c/build-tools" ] && { SDK="$c"; break; }
  [ -n "$c" ] && [ -d "$c/Android/Sdk/build-tools" ] && { SDK="$c/Android/Sdk"; break; }
done
[ -n "$SDK" ] || { echo "No Android SDK found (set ANDROID_SDK)." >&2; exit 1; }
BT="$(ls -d "$SDK"/build-tools/*/ 2>/dev/null | sort -V | tail -1)"
BT="${BT%/}"
[ -n "$BT" ] || { echo "No build-tools under $SDK" >&2; exit 1; }

# Prefer $JAVA_HOME only if it is a real JDK (a JRE has no javac).
detect_jdk() {
  local c
  for c in "${JAVA_HOME:-}" "/c/Program Files/Android/Android Studio/jbr"; do
    [ -n "$c" ] || continue
    c="$(cygpath -u "$c" 2>/dev/null || echo "$c")"
    if [ -x "$c/bin/javac.exe" ] || [ -x "$c/bin/javac" ]; then
      echo "$c"
      return 0
    fi
  done
  # last resort: whatever javac this shell can see (JAVA_HOME may point at a JRE)
  local j
  j="$(command -v javac 2>/dev/null || true)"
  if [ -n "$j" ]; then
    echo "$(cd "$(dirname "$j")/.." && pwd)"
    return 0
  fi
  return 1
}

JDK="$(detect_jdk)" || {
  echo "No JDK with javac found. Set JAVA_HOME to a JDK (e.g. Android Studio's jbr)." >&2
  exit 1
}
export JAVA_HOME="$(cygpath -w "$JDK")"
export PATH="$JDK/bin:$PATH"
PLATFORM_DIR="$SDK/platforms/android-36"
[ -f "$PLATFORM_DIR/android.jar" ] || PLATFORM_DIR="$(ls -d "$SDK"/platforms/android-*/ 2>/dev/null | sort -V | tail -1)"
[ -f "$PLATFORM_DIR/android.jar" ] || { echo "No android.jar under $SDK/platforms" >&2; exit 1; }
ANDROID_JAR_WIN="$(cygpath -w "$PLATFORM_DIR/android.jar")"

for f in "$BT/aapt2.exe" "$BT/d8.bat" "$BT/zipalign.exe" "$BT/apksigner.bat"; do
  [ -e "$f" ] || { echo "missing build component: $f" >&2; exit 1; }
done

rm -rf build
mkdir -p build/stub build/classes build/dex dist

echo "[1/7] compiling Xposed API stubs (compile-time only) - JDK: $JDK"
javac -nowarn -d build/stub $(find hook/api -name '*.java')

echo "[2/7] compiling module sources"
javac -nowarn -source 8 -target 8 -cp "$ANDROID_JAR_WIN;build/stub" \
  -d build/classes $(find hook/src -name '*.java')

echo "[3/7] aapt2 compile + link (manifest + assets + xposedscope array)"
"$BT/aapt2.exe" compile --dir hook/res -o build/res.zip
"$BT/aapt2.exe" link -o build/base.apk -I "$ANDROID_JAR_WIN" \
  --manifest hook/AndroidManifest.xml \
  --min-sdk-version 29 --target-sdk-version 36 \
  -A hook/assets build/res.zip

echo "[4/7] dexing"
"$JDK/bin/jar.exe" --create --file build/module.jar --no-manifest -C build/classes .
"$BT/d8.bat" --min-api 29 --lib "$ANDROID_JAR_WIN" --output build/dex build/module.jar

echo "[5/7] packaging + aligning"
"$JDK/bin/jar.exe" --update --file build/base.apk -C build/dex classes.dex
"$BT/zipalign.exe" -p -f 4 build/base.apk build/aligned.apk

echo "[6/7] signing"
if [ ! -f hook/secondspace.jks ]; then
  "$JDK/bin/keytool.exe" -genkeypair -keystore hook/secondspace.jks \
    -storepass android -keypass android -alias secondspace \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Second Space, O=SecondSpace" >/dev/null 2>&1
fi
"$BT/apksigner.bat" sign --ks hook/secondspace.jks --ks-pass pass:android \
  --key-pass pass:android --out dist/SecondSpace-v1.0.apk build/aligned.apk

echo "[7/7] verifying"
"$BT/apksigner.bat" verify --print-certs dist/SecondSpace-v1.0.apk
echo "built: $ROOT/dist/SecondSpace-v1.0.apk"
