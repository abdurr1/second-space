#!/usr/bin/env bash
# Recreates Space 2 (user 10) after it was removed, and re-installs the
# companion app for it.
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

echo "== users before =="
sh "pm list users"

if sh "pm list users" | grep -q "UserInfo{10:"; then
  echo "-- user 10 already exists"
else
  echo "-- creating user 10"
  sh "pm create-user --uid 10 SecondSpace"
  sleep 3
fi

echo "== users after =="
sh "pm list users"

echo "== install app for user 0 and 10 =="
sh "pm install-existing --user 0 com.secondspace.hook"
sh "pm install-existing --user 10 com.secondspace.hook"

echo "== hook app present =="
sh "pm list packages --user 10 com.secondspace.hook"

echo "== user 10 credential state =="
sh "locksettings get-disabled --user 10"
