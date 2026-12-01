#!/usr/bin/env bash
# Recreates Space 2 after it was removed, and installs the companion app for it.
#
# `pm create-user` assigns the user id itself -- the AOSP syntax has no --uid
# option -- so the id is taken from the command's output, checked against the
# user list, and recorded as owned by the module. Without the ownership marker
# uninstall would (correctly) refuse to remove the user and routing would have
# no id to work with.
set -uo pipefail
export MSYS_NO_PATHCONV=1

wait_device() {
  local i st
  for i in $(seq 1 30); do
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

# Root shell: "su" on a normal device, empty when adb already runs as root
# (SS_SU="" ), or another escalation tool via SS_SU.
SU="${SS_SU-su}"
as_root() {
  if [ -n "$SU" ]; then
    timeout 30 adb shell "$SU -c \"$1\"" 2>&1
  else
    timeout 30 adb shell "$1" 2>&1
  fi
}

echo "== users before =="
sh "pm list users"

owned=$(as_root "cat /data/adb/secondspace/owned 2>/dev/null" | tr -cd '0-9')
declared=$(as_root "cat /data/adb/secondspace/space.id 2>/dev/null" | tr -cd '0-9')
if [ -n "$owned" ] && [ -n "$declared" ] && [ "$owned" != "$declared" ]; then
  echo "REFUSING: the ownership records disagree (owned=$owned, space.id=$declared)." >&2
  echo "Resolve them first: su -c ssctl adopt <id>" >&2
  exit 1
fi
id="${owned:-$declared}"
if [ -n "$id" ] && sh "pm list users" | grep -q "UserInfo{$id:"; then
  # Recreating must never add a second Space 2 next to the recorded one.
  echo "-- Space 2 is already user $id; reusing it instead of creating another"
else
  echo "-- creating a user (the system assigns the id)"
  out=$(sh "pm create-user SecondSpace")
  echo "$out"
  id=$(printf '%s\n' "$out" | grep -i 'created user' | grep -oE '[0-9]+' | tail -1)
  case "$id" in
    ''|0|150)
      echo "FAIL: create-user did not report a usable user id" >&2
      exit 1
      ;;
  esac
  if ! sh "pm list users" | grep -q "UserInfo{$id:"; then
    echo "FAIL: create-user reported $id but that user is not in the list" >&2
    exit 1
  fi
  echo "-- recording user $id as created by the module"
  as_root "mkdir -p /data/adb/secondspace; echo $id > /data/adb/secondspace/owned; echo $id > /data/adb/secondspace/space.id; chmod 0600 /data/adb/secondspace/owned /data/adb/secondspace/space.id" \
    || echo "WARN: could not write the ownership markers (no root shell?)"
fi

echo "== users after =="
sh "pm list users"

echo "== install app for user 0 and $id =="
sh "pm install-existing --user 0 com.secondspace.hook"
sh "pm install-existing --user $id com.secondspace.hook"

echo "== hook app present for $id =="
sh "pm list packages --user $id com.secondspace.hook"

echo "== user $id credential state =="
sh "locksettings get-disabled --user $id"

echo
echo "Restart the daemon (or reboot) so it picks up user $id: su -c ssctl status"
