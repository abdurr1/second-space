#!/system/bin/sh
# Runs post-fs-data (early boot, before zygote).
# Keeps the module data dir sane and makes sure the main space is the boot user.
MODDIR=${0%/*}
CONF=/data/adb/secondspace

mkdir -p "$CONF"
chmod 0700 "$CONF"
[ -f "$CONF/hook.cfg" ] && chmod 0600 "$CONF/hook.cfg"
[ -f "$CONF/ssd.log" ] || { : > "$CONF/ssd.log"; chmod 0600 "$CONF/ssd.log"; }
