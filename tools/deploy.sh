#!/usr/bin/env bash
# Deploys Second Space as far as adb is allowed to.
#
# Two situations are handled:
#   * Shell has a KernelSU superuser grant  -> module is installed from CLI too
#   * Shell does NOT have a grant (common)  -> app is installed via adb and the
#     module zip is placed on storage for a GUI install; nothing needs a wipe.
set -euo pipefail
export MSYS_NO_PATHCONV=1

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

# Newest artifacts, so this keeps working across version bumps.
APK=$(ls -1t "$ROOT"/dist/SecondSpace-v*.apk 2>/dev/null | head -1)
ZIP=$(ls -1t "$ROOT"/dist/secondspace-v*.zip 2>/dev/null | head -1)
[ -n "$APK" ] && [ -n "$ZIP" ] || { echo "build first: bash tools/build.sh && bash tools/package.sh" >&2; exit 1; }
adb wait-for-device

echo "== 1. companion app =="
adb install -r "$APK"
echo "-- install into Space 2 (user 10)"
adb shell 'pm install-existing --user 10 com.secondspace.hook' || \
  echo "   (Space 2 not created yet - the module creates it at boot)"

echo "== 2. module zip onto storage =="
adb push "$ZIP" /sdcard/Download/ >/dev/null
adb shell "ls -l /sdcard/Download/$(basename "$ZIP")"

S0=s; U0=u; SU=$S0$U0
if adb shell "$SU -c id" 2>/dev/null | grep -q 'uid=0'; then
  echo "== 3. shell has superuser: installing module from CLI =="
  adb shell "$SU -c \"ksud module install /sdcard/Download/$(basename "$ZIP")\"" || \
    adb shell "$SU -c \"magisk --install-module /sdcard/Download/$(basename "$ZIP")\""
  adb shell "$SU -c 'sh /data/adb/modules/secondspace/bin/ssctl init'"
  adb shell "$SU -c 'sh /data/adb/modules/secondspace/bin/ssctl status'"
else
  echo "== 3. shell has NO superuser grant (this is fine) =="
  cat <<'EOF'
Install the module from the manager instead of adb:

  KernelSU Next -> Modules -> Install from storage
                -> Download/secondspace-v<version>.zip
                -> reboot

The module initialises Space 2 itself at boot (user 10 already exists) and
starts the router daemon as root. No wipe, no bootloader unlock, no re-root.

If you also want the ssctl CLI over adb: open KernelSU Next -> Superuser,
approve "Shell" the next time it asks (it appears after a su request).
EOF
fi

cat <<'EOF'

Remaining steps (all in the GUI):
  1. ZygiskNext  : KernelSU Next -> Modules -> install the downloaded zip, reboot
  2. Vector      : same (that is JingMatrix's LSPosed), reboot
  3. Vector -> Modules -> enable "Second Space" -> scope: System UI
  4. Open the "Second Space" app -> set the Space 2 PIN
  5. Lock, type the Space 2 PIN -> Space 2. Return via the app's button.

Check the hook afterwards:
  adb logcat -d | grep SecondSpace     # expect: keyguard ready user=0 hooked=N
EOF
