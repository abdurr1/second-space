#!/usr/bin/env bash
# Removes Space 2 -- but ONLY when the module can prove it created that user.
#
# It reads the module's ownership records over adb (root), refuses a conflicting
# or missing marker, and only then switches to user 0, stops the session and
# calls `pm remove-user`. An adopted profile is never touched, no matter what id
# is passed on the command line.
#
#   tools/reset-space2.sh <user-id>
set -uo pipefail
export MSYS_NO_PATHCONV=1

want="${1:-}"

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

owned=$(as_root "cat /data/adb/secondspace/owned 2>/dev/null" | tr -cd '0-9')
declared=$(as_root "cat /data/adb/secondspace/space.id 2>/dev/null" | tr -cd '0-9')
echo "records: owned=${owned:-none} space.id=${declared:-none}"

if [ -z "$owned" ]; then
  echo "REFUSING: the module has no ownership marker, so it did not create the"
  echo "second user. An adopted profile is never deleted here."
  exit 1
fi
if [ -n "$declared" ] && [ "$declared" != "$owned" ]; then
  echo "REFUSING: the records disagree, so the module cannot prove which user it"
  echo "created. Fix the records (su -c ssctl adopt <id>) before deleting anything."
  exit 1
fi
if [ -n "$want" ] && [ "$want" != "$owned" ]; then
  echo "REFUSING: user $want is not the module-created user ($owned)."
  exit 1
fi
case "$owned" in
  0|150) echo "REFUSING: ownership marker looks wrong ($owned)"; exit 1 ;;
esac

id="$owned"
if ! sh "pm list users" | grep -q "UserInfo{$id:"; then
  echo "-- user $id does not exist; nothing to remove"
  exit 0
fi

echo "== current user =="
cur=$(sh "am get-current-user" | tr -d '\r')
echo "$cur"
if [ "$cur" = "$id" ]; then
  echo "-- switching to 0 first"
  sh "am switch-user 0"
  sleep 4
fi

echo "== users before =="
sh "pm list users"

echo "== stop-user / remove-user $id =="
sh "am stop-user $id"
sleep 2
sh "pm remove-user $id"
sleep 5

echo "== users after =="
sh "pm list users"
if sh "pm list users" | grep -q "UserInfo{$id:"; then
  echo "FAIL: user $id is still present" >&2
  exit 1
fi
echo "OK: user $id removed"
