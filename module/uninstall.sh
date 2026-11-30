#!/system/bin/sh
# Runs when the module is removed.
#
# It removes Space 2 ONLY when this module created that user: the daemon writes
# $CONF/owned at creation time. A secondary user / profile the owner made
# themselves (or explicitly adopted) is never guessed at and never deleted --
# losing somebody's work profile or guest data to an uninstall would be far
# worse than leaving an unused user behind.
#
# SecondSpace-specific files are removed in every case: the config mirrors in
# both users' SystemUI dirs, the hook heartbeat, request/ack/state files and the
# companion app's copies. None of that is user data.
CONF=/data/adb/secondspace
SYS0_DIR=/data/user_de/0/com.android.systemui

# Stop the daemon first so it cannot re-mirror files while we delete them. A pid
# file can survive a reboot and belong to an unrelated process by now, so check
# the command line before signalling it.
if [ -f "$CONF/ssd.pid" ]; then
  pid=$(cat "$CONF/ssd.pid" 2>/dev/null)
  if [ -n "$pid" ] && kill -0 "$pid" 2>/dev/null \
     && tr -d '\0' < "/proc/$pid/cmdline" 2>/dev/null | grep -q '/ssd'; then
    kill "$pid" 2>/dev/null
    sleep 1
  fi
fi

ID=""
if [ -f "$CONF/owned" ]; then
  ID=$(cat "$CONF/owned" 2>/dev/null | tr -cd '0-9')
fi

# Which user's SecondSpace files to clean. This may be an explicitly adopted
# user that must survive the uninstall, so it is read from space.id as well --
# but only $ID (owned) may ever delete a user.
CLEAN_ID="$ID"
if [ -z "$CLEAN_ID" ] && [ -f "$CONF/space.id" ]; then
  CLEAN_ID=$(cat "$CONF/space.id" 2>/dev/null | tr -cd '0-9')
fi

if [ -z "$ID" ]; then
  echo "SecondSpace: this module did not create the second user (no ownership"
  echo "marker). Leaving every Android user and its data untouched."
  echo "If you really want the space gone: Settings > Accounts and backup >"
  echo "Users > remove that user manually."
elif [ "$ID" = "0" ] || [ "$ID" = "150" ]; then
  echo "SecondSpace: ownership marker looks wrong ($ID); not deleting anything."
elif ! pm list users 2>/dev/null | grep -q "UserInfo{$ID:"; then
  echo "SecondSpace: user $ID no longer exists; nothing to delete."
else
  echo "SecondSpace: removing user $ID, which this module created."
  # Removal is asynchronous: stop the session first, then check that the user
  # is really gone. Reporting "removed" without checking left the user behind
  # after the module (and its marker) had already been deleted.
  if [ "$(am get-current-user 2>/dev/null)" = "$ID" ]; then
    am switch-user 0 >/dev/null 2>&1
    sleep 5
  fi
  am stop-user "$ID" >/dev/null 2>&1
  sleep 2
  REMOVED=0
  try=0
  while [ "$try" -lt 2 ]; do
    try=$((try + 1))
    pm remove-user "$ID" >/dev/null 2>&1
    sleep 2
    if ! pm list users 2>/dev/null | grep -q "UserInfo{$ID:"; then
      REMOVED=1
      break
    fi
    echo "SecondSpace: user $ID still present after attempt $try, retrying..."
  done
  if [ "$REMOVED" = "1" ]; then
    echo "SecondSpace: user $ID removed."
  else
    echo "SecondSpace: Android did not remove user $ID."
    echo "Remove it yourself: Settings > Accounts and backup > Users,"
    echo "or as root: pm remove-user $ID"
  fi
fi

# Space-specific files, for the main user and (if it still exists) the space.
for d in "$SYS0_DIR" ${CLEAN_ID:+/data/user_de/$CLEAN_ID/com.android.systemui}; do
  [ -d "$d" ] || continue
  rm -f "$d/secondspace.cfg" "$d/secondspace.space" "$d/secondspace.current" \
        "$d/secondspace.request" "$d/secondspace.ack" "$d/secondspace.hook"
done
for d in /data/user_de/0/com.secondspace.hook /data/user/0/com.secondspace.hook \
         ${CLEAN_ID:+/data/user_de/$CLEAN_ID/com.secondspace.hook} \
         ${CLEAN_ID:+/data/user/$CLEAN_ID/com.secondspace.hook}; do
  [ -d "$d" ] || continue
  rm -f "$d/secondspace.cfg" "$d/secondspace.request" "$d/secondspace.state" \
        "$d/secondspace.ack"
done

rm -rf "$CONF"
rm -f /data/local/tmp/secondspace-ssd.log
