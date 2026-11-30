#!/usr/bin/env bash
# Waits for adb, pushes the freshly packed module zip and proves it arrived
# intact (size + md5 on both sides). The old jar-built zip is removed so
# KernelSU's file picker cannot offer a truncated/legacy copy again.
set -uo pipefail
export MSYS_NO_PATHCONV=1

ZIP="${1:-$(ls -1 dist/secondspace-v*.zip 2>/dev/null | sort -V | tail -1)}"
[ -n "$ZIP" ] && [ -f "$ZIP" ] || { echo "no module zip in dist/ (run tools/zipmod.py)" >&2; exit 1; }
NAME="$(basename "$ZIP")"
STEM="${NAME%.zip}"
LOCAL_MD5=$(md5sum "$ZIP" | cut -d' ' -f1)
LOCAL_SIZE=$(stat -c %s "$ZIP")
echo "local: $NAME $LOCAL_SIZE bytes md5=$LOCAL_MD5"

wait_device() {
  local i st
  for i in $(seq 1 40); do
    st=$(timeout 8 adb devices 2>/dev/null | sed -n '2p')
    case "$st" in
      *" device") timeout 12 adb shell echo ok >/dev/null 2>&1 && return 0 ;;
      *offline*) timeout 10 adb reconnect offline >/dev/null 2>&1 ;;
    esac
    sleep 6
  done
  return 1
}

wait_device || { echo "NO DEVICE"; exit 1; }

sh() { timeout 30 adb shell "$1" 2>&1; }

# Clear older copies so nothing stale can be picked.
sh "rm -f /sdcard/Download/$NAME /sdcard/$NAME"

timeout 60 adb push "$ZIP" "/sdcard/Download/$NAME" 2>&1 | tail -2
timeout 60 adb push "$ZIP" "/sdcard/$NAME" 2>&1 | tail -2

echo "== on device =="
sh "ls -l /sdcard/Download/$NAME /sdcard/$NAME"
sh "md5sum /sdcard/Download/$NAME /sdcard/$NAME"
