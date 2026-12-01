#!/usr/bin/env bash
# Waits for the phone to appear on adb, then dumps root/module/hook state.
# Written for the flaky USB link: the wait and the diagnostics run in one go so
# a re-plug doesn't cost another round trip.
set -uo pipefail
export MSYS_NO_PATHCONV=1

wait_for_device() {
  local i st
  for i in $(seq 1 30); do
    st=$(timeout 8 adb devices 2>/dev/null | sed -n '2p' | tr -s '[:space:]' ' ')
    if [ -n "$st" ]; then
      echo "device: $st"
    fi
    case "$st" in
      *" device"*) timeout 10 adb shell echo ready >/dev/null 2>&1 && return 0 ;;
    esac
    sleep 5
  done
  return 1
}

if ! wait_for_device; then
  echo "NO DEVICE after ~150s"
  exit 1
fi

sh() { timeout 20 adb shell "$1" 2>&1; }

echo "== now / uptime =="
sh "date; uptime"
echo "== systemui =="
sh "ps -A -o PID,STIME,NAME | grep com.android.systemui | grep -v grep"
echo "== ksu / zygisk / vector processes =="
sh "ps -A -o PID,NAME | grep -iE 'ksud|zygisk|vector|ssd' | grep -v grep"
echo "== su present? =="
sh "ls -l /system/bin/su 2>&1; command -v su 2>&1"
echo "== /data/adb =="
sh "ls -l /data/adb 2>&1 | head -8"
echo "== modules =="
sh "ls /data/adb/modules 2>&1"
echo "== hook log =="
sh "logcat -d -s SecondSpace | tail -20"
echo "== daemon mirror log =="
sh "cat /data/local/tmp/secondspace-ssd.log 2>/dev/null | tail -12"
echo "== current user =="
sh "am get-current-user"
