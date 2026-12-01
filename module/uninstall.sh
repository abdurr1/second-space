#!/system/bin/sh
# Runs when the module is removed.
#
# It removes Space 2 ONLY when this module created that user: the module writes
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

# A pid file can survive a reboot and belong to an unrelated process by now, so
# check that the command line really is ssd before signalling anything.
is_daemon() {
  [ -n "$1" ] || return 1
  kill -0 "$1" 2>/dev/null || return 1
  cmd=$(tr '\0' ' ' < "/proc/$1/cmdline" 2>/dev/null)
  case "$cmd" in
    *"secondspace/ssd "|*"secondspace/bin/ssd "|*"./ssd "|"ssd ") return 0 ;;
  esac
  return 1
}

# Stop the daemon first so it cannot re-mirror files while we delete them.
if [ -f "$CONF/ssd.pid" ]; then
  pid=$(cat "$CONF/ssd.pid" 2>/dev/null | tr -cd '0-9')
  if is_daemon "$pid"; then
    kill "$pid" 2>/dev/null
    sleep 1
    is_daemon "$pid" && kill -9 "$pid" 2>/dev/null
  fi
fi

read_id() {
  [ -f "$1" ] && [ ! -L "$1" ] || return 1
  tr -cd '0-9' < "$1" 2>/dev/null | cut -c1-6
}

user_exists() {
  [ -n "$1" ] && pm list users 2>/dev/null | grep -q "UserInfo{$1:"
}

owned=$(read_id "$CONF/owned")
declared=$(read_id "$CONF/space.id")

# Which user's SecondSpace files to clean. This may be an explicitly adopted
# user that must survive the uninstall, so it is read from space.id as well --
# but only $owned may ever delete a user.
CLEAN_ID="${owned:-$declared}"
ID="$owned"

# Deleting a profile requires an unambiguous owner. If the two records disagree
# the module cannot prove which user it created, so nothing is removed.
if [ -n "$owned" ] && [ -n "$declared" ] && [ "$owned" != "$declared" ]; then
  echo "SecondSpace: the ownership records disagree (owned=$owned, space.id=$declared)."
  echo "Refusing to delete any Android user. If you want the module-created one"
  echo "gone, remove it yourself: Settings > Accounts and backup > Users."
  ID=""
fi

if [ -z "$ID" ]; then
  echo "SecondSpace: this module did not create the second user (no usable"
  echo "ownership marker). Leaving every Android user and its data untouched."
  echo "If you really want the space gone: Settings > Accounts and backup >"
  echo "Users > remove that user manually."
elif [ "$ID" = "0" ] || [ "$ID" = "150" ]; then
  echo "SecondSpace: ownership marker looks wrong ($ID); not deleting anything."
elif ! user_exists "$ID"; then
  echo "SecondSpace: user $ID no longer exists; nothing to delete."
else
  # Last check before a destructive call: the marker that authorises this must
  # still name the same user, and that user must not be a system/profile user.
  again=$(read_id "$CONF/owned")
  if [ "$again" != "$ID" ]; then
    echo "SecondSpace: the ownership marker changed while uninstalling; not deleting user $ID."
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
    # `pm remove-user` fails while a session of that user is still shutting
    # down (seen on a slow emulator: it worked a few seconds later). Retry for
    # longer, and keep the command's own message so a real failure is explainable
    # instead of silent.
    while [ "$try" -lt 5 ]; do
      try=$((try + 1))
      out=$(pm remove-user "$ID" 2>&1)
      case "$out" in
        *Success*|*success*) : ;;
        "") : ;;
        *) echo "SecondSpace: pm remove-user: $out" ;;
      esac
      sleep 3
      if ! user_exists "$ID"; then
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
fi

# Space-specific files, for the main user and (if it still exists) the space.
for d in "$SYS0_DIR" ${CLEAN_ID:+/data/user_de/$CLEAN_ID/com.android.systemui}; do
  [ -d "$d" ] || continue
  rm -f "$d/secondspace.cfg" "$d/secondspace.space" "$d/secondspace.current" \
        "$d/secondspace.request" "$d/secondspace.ack" "$d/secondspace.hook" \
        "$d/secondspace.hook.tmp"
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
