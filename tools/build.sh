#!/usr/bin/env bash
# Builds dist/SecondSpace-v<versionName>.apk (versionName from the manifest) using
# only the Android build-tools and a JDK.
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
# Output name follows the manifest's versionName: SecondSpace-v1.7.0.apk
VERSION=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' hook/AndroidManifest.xml | head -1)
[ -n "$VERSION" ] || { echo "no versionName in hook/AndroidManifest.xml" >&2; exit 1; }
APK="$ROOT/dist/SecondSpace-v$VERSION.apk"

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
# The signing key is NEVER in the repository (a committed keystore lets anyone
# sign an APK Android accepts as an update). Keep it outside the tree, or in
# hook/ -- that path is gitignored. Values come from hook/signing.properties or
# from SS_KEYSTORE / SS_STOREPASS / SS_KEYPASS / SS_KEYALIAS.
#
# There is deliberately no default password: silently creating a key with a
# well-known one would put a signing key in the release that anybody can use.
SIGN_PROPS="$ROOT/hook/signing.properties"
if [ -f "$SIGN_PROPS" ]; then
  # shellcheck disable=SC1090
  . "$SIGN_PROPS"
fi
KEYSTORE=${SS_KEYSTORE:-${keystore:-hook/secondspace.jks}}
STOREPASS=${SS_STOREPASS:-${storepass:-}}
KEYPASS=${SS_KEYPASS:-${keypass:-$STOREPASS}}
KEYALIAS=${SS_KEYALIAS:-${alias:-secondspace}}

if [ ! -f "$KEYSTORE" ]; then
  if [ "${SS_NEW_KEY:-0}" = "1" ]; then
    [ -n "$STOREPASS" ] || {
      echo "SS_NEW_KEY=1 needs SS_STOREPASS (and optionally SS_KEYPASS); there is no default password." >&2
      exit 1
    }
    echo "generating a NEW signing key at $KEYSTORE (installs will not be"
    echo "upgrades of an APK signed with a different key)"
    "$JDK/bin/keytool.exe" -genkeypair -keystore "$KEYSTORE" \
      -storepass "$STOREPASS" -keypass "$KEYPASS" \
      -alias "$KEYALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
      -dname "CN=Second Space, O=SecondSpace"
  else
    cat >&2 <<EOF
No signing key at $KEYSTORE.

The key is deliberately not in the repository. Either:
  * copy your existing hook/secondspace.jks here (keeps upgrade compatibility), or
  * create hook/signing.properties with:
        keystore=hook/secondspace.jks
        storepass=<your password>
        keypass=<your password>
        alias=secondspace
  * or run once with SS_NEW_KEY=1 to generate a brand new key.
EOF
    exit 1
  fi
fi
[ -n "$STOREPASS" ] || { echo "No signing password: set storepass in hook/signing.properties or SS_STOREPASS." >&2; exit 1; }
"$BT/apksigner.bat" sign --ks "$KEYSTORE" --ks-pass "pass:$STOREPASS" \
  --ks-key-alias "$KEYALIAS" --key-pass "pass:$KEYPASS" --out "$APK" build/aligned.apk

echo "[7/7] verifying"
"$BT/apksigner.bat" verify --print-certs "$APK"
echo "built: $APK"
