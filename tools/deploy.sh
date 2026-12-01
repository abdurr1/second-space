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

# Root shell: "su" on a normal device, empty when adb already runs as root.
SU="${SS_SU-su}"
as_root() {
  if [ -n "$SU" ]; then
    adb shell "$SU -c \"$1\""
  else
    adb shell "$1"
  fi
}

# The space id is whatever the module recorded -- never a hardcoded 10.
space_id() {
  as_root "cat /data/adb/secondspace/space.id 2>/dev/null" 2>/dev/null | tr -cd '0-9'
}

echo "== 1. companion app =="
adb install -r "$APK"
SID=$(space_id)
if [ -n "$SID" ]; then
  echo "-- install into Space 2 (user $SID)"
  adb shell "pm install-existing --user $SID com.secondspace.hook" || \
    echo "   (user $SID has no session for the app yet)"
else
  echo "-- no Space 2 user recorded yet; the module creates one at boot"
fi

echo "== 2. module zip onto storage =="
adb push "$ZIP" /sdcard/Download/ >/dev/null
adb shell "ls -l /sdcard/Download/$(basename "$ZIP")"

if as_root id 2>/dev/null | grep -q 'uid=0'; then
  echo "== 3. shell has superuser: installing module from CLI =="
  as_root "ksud module install /sdcard/Download/$(basename "$ZIP")" || \
    as_root "magisk --install-module /sdcard/Download/$(basename "$ZIP")"
  as_root "sh /data/adb/modules/secondspace/bin/ssctl init"
  as_root "sh /data/adb/modules/secondspace/bin/ssctl status"
else
  echo "== 3. shell has NO superuser grant (this is fine) =="
  cat <<'EOF'
Install the module from the manager instead of adb:

  KernelSU Next -> Modules -> Install from storage
                -> Download/secondspace-v<version>.zip
                -> reboot

The module creates Space 2 itself at boot (the system assigns the id; the module
records it) and starts the router daemon as root. No wipe, no bootloader unlock,
no re-root.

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
  su -c ssctl status                   # route=ready only with a live heartbeat
EOF
