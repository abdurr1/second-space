#!/usr/bin/env bash
# Read-only snapshot of everything the Second Space stack depends on.
set -uo pipefail
export MSYS_NO_PATHCONV=1

wait_device() {
  local i st
  for i in $(seq 1 30); do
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

echo "== uptime =="
sh "uptime"
echo "== users =="
sh "pm list users"
echo "== current user =="
sh "am get-current-user"
echo "== daemon / vector / ksud =="
sh "ps -A -o PID,USER,ARGS | grep -iE 'secondspace/bin/ssd|vectord|ksud' | grep -v grep"
echo "== daemon log =="
sh "tail -10 /data/local/tmp/secondspace-ssd.log"
echo "== hook log =="
sh "logcat -d -s SecondSpace | tail -8"
echo "== app per user =="
sh "pm list packages --user 0 com.secondspace.hook; pm list packages --user 10 com.secondspace.hook"
echo "== user10 credential =="
sh "locksettings get-disabled --user 10"
