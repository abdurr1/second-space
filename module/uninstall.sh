#!/system/bin/sh
# Runs when the module is removed.
#
# It removes Space 2 ONLY when this module created that user: the daemon writes
# $CONF/owned at creation time. A secondary user / profile the owner made
# themselves is never guessed at and never deleted -- losing somebody's work
# profile or guest data to an uninstall would be far worse than leaving an
# unused user behind.
CONF=/data/adb/secondspace

# Stop the daemon first so it cannot re-mirror files while we delete them.
if [ -f "$CONF/ssd.pid" ]; then
  kill "$(cat "$CONF/ssd.pid" 2>/dev/null)" 2>/dev/null
fi

ID=""
if [ -f "$CONF/owned" ]; then
  ID=$(cat "$CONF/owned" 2>/dev/null | tr -cd '0-9')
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
  if [ "$(am get-current-user 2>/dev/null)" = "$ID" ]; then
    am switch-user 0 >/dev/null 2>&1
    sleep 5
  fi
  pm remove-user "$ID" >/dev/null 2>&1
fi

rm -rf "$CONF"
rm -f /data/local/tmp/secondspace-ssd.log
rm -f /data/user_de/0/com.android.systemui/secondspace.cfg \
      /data/user_de/0/com.android.systemui/secondspace.space \
      /data/user_de/0/com.android.systemui/secondspace.current \
      /data/user_de/0/com.android.systemui/secondspace.request
