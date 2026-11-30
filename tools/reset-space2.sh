#!/usr/bin/env bash
# Switches to user 0 if needed and removes (wipes) Space 2 = user 10.
# Then reports the user list so we can see whether Shell was allowed to do it.
set -uo pipefail
export MSYS_NO_PATHCONV=1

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

echo "== current user =="
cur=$(sh "am get-current-user" | tr -d '\r')
echo "$cur"
if [ "$cur" = "10" ]; then
  echo "-- switching to 0 first"
  sh "am switch-user 0"
  sleep 4
fi

echo "== users before =="
sh "pm list users"

echo "== pm remove-user 10 =="
sh "pm remove-user 10"
sleep 5

echo "== users after =="
sh "pm list users"
