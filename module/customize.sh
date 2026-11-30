#!/system/bin/sh
# Installer logic for the Second Space module (KernelSU / Magisk compatible).
SKIPUNZIP=0

if ! command -v ui_print >/dev/null 2>&1; then
  ui_print() { echo "$1"; }
fi

ui_print "- Second Space: installing root daemon"
ui_print "- data dir: /data/adb/secondspace"

mkdir -p /data/adb/secondspace
chmod 0700 /data/adb/secondspace
: > /data/adb/secondspace/ssd.log
chmod 0600 /data/adb/secondspace/ssd.log

chmod 0755 "$MODPATH/bin/ssd" "$MODPATH/bin/ssctl" 2>/dev/null
chmod 0755 "$MODPATH"/*.sh 2>/dev/null

ui_print "- Space 2 user is created by: ssctl init"
ui_print "- Second Space PIN is set from the companion app"
