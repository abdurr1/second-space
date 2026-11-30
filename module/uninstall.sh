#!/system/bin/sh
# Runs when the module is removed. Removes Space 2 and its data.
CONF=/data/adb/secondspace

# Space 2's id is whatever the daemon found (Settings hands out the next free
# id, so it is not necessarily 10).
if [ -f "$CONF/space.id" ]; then
  ID=$(cat "$CONF/space.id" 2>/dev/null | tr -cd '0-9')
fi
if [ -z "$ID" ]; then
  ID=$(pm list users 2>/dev/null | sed -n 's/.*UserInfo{\([0-9][0-9]*\):.*/\1/p' \
        | grep -v -x -e 0 -e 150 | sort -n | head -1)
fi

if [ -n "$ID" ] && pm list users 2>/dev/null | grep -q "UserInfo{$ID:"; then
  if [ "$(am get-current-user 2>/dev/null)" = "$ID" ]; then
    am switch-user 0 >/dev/null 2>&1
    sleep 5
  fi
  pm remove-user "$ID" >/dev/null 2>&1
fi

rm -rf "$CONF"
