#!/usr/bin/env bash
# Waits for adb, pushes the freshly packed module zip and proves it arrived
# intact: the size and the SHA-256 must match on both sides, or this fails.
# Older copies are removed so KernelSU's file picker cannot offer a stale or
# truncated one.
set -euo pipefail
export MSYS_NO_PATHCONV=1

ZIP="${1:-$(ls -1 dist/secondspace-v*.zip 2>/dev/null | sort -V | tail -1)}"
[ -n "$ZIP" ] && [ -f "$ZIP" ] || { echo "no module zip in dist/ (run tools/zipmod.py)" >&2; exit 1; }
NAME="$(basename "$ZIP")"
LOCAL_SHA=$(sha256sum "$ZIP" | cut -d' ' -f1)
LOCAL_SIZE=$(stat -c %s "$ZIP")
echo "local: $NAME $LOCAL_SIZE bytes sha256=$LOCAL_SHA"

wait_device() {
  local i st
  for i in $(seq 1 40); do
    st=$(timeout 8 adb devices 2>/dev/null | sed -n '2p' | tr -s '[:space:]' ' ')
    case "$st" in
      *" device"*) timeout 12 adb shell echo ok >/dev/null 2>&1 && return 0 ;;
      *offline*) timeout 10 adb reconnect offline >/dev/null 2>&1 ;;
    esac
    sleep 6
  done
  return 1
}

wait_device || { echo "NO DEVICE"; exit 1; }

sh() { timeout 30 adb shell "$1" 2>&1; }

# SHA-256 of a file on the device, or empty when the device cannot compute one.
remote_sha() {
  sh "sha256sum '$1'" 2>/dev/null | tr -d '\r' | grep -oE '^[0-9a-fA-F]{64}' | head -1 | tr 'A-F' 'a-f'
}

fail=0
for dst in "/sdcard/Download/$NAME" "/sdcard/$NAME"; do
  sh "rm -f '$dst'"
  timeout 120 adb push "$ZIP" "$dst" >/dev/null

  size=$(sh "stat -c %s '$dst'" | tr -cd '0-9')
  sha=$(remote_sha "$dst")
  echo "device: $dst size=${size:-?} sha256=${sha:-unavailable}"

  if [ "$size" != "$LOCAL_SIZE" ]; then
    echo "FAIL: size mismatch at $dst (local $LOCAL_SIZE)" >&2
    fail=1
    continue
  fi
  if [ -z "$sha" ]; then
    echo "FAIL: could not compute a SHA-256 on the device for $dst" >&2
    fail=1
    continue
  fi
  if [ "$sha" != "$LOCAL_SHA" ]; then
    echo "FAIL: SHA-256 mismatch at $dst" >&2
    fail=1
  fi
done

[ "$fail" = "0" ] || { echo "FAIL: the copy on the device does not match $LOCAL_SHA" >&2; exit 1; }
echo "OK: both device copies match sha256=$LOCAL_SHA"
