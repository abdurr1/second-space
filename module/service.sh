#!/system/bin/sh
# Runs late-start (after boot). Self-initialises Space 2, starts the daemon,
# and applies the boot guard. Needs no root shell: if KernelSU started us,
# we already are root.
MODDIR=${0%/*}
CONF=/data/adb/secondspace
BIN="$MODDIR/bin"
SPACE_UID=10

(
  log() {
    msg="$(date '+%m-%d %H:%M:%S') $*"
    echo "$msg" >> "$CONF/ssd.log"
    echo "$msg" >> /data/local/tmp/secondspace-ssd.log 2>/dev/null
    chmod 0644 /data/local/tmp/secondspace-ssd.log 2>/dev/null
  }

  # Wait for the framework to be usable.
  i=0
  while [ "$(getprop sys.boot_completed)" != "1" ] && [ $i -lt 120 ]; do
    sleep 1
    i=$((i + 1))
  done
  sleep 5

  [ -f "$CONF/disabled" ] && { log "disabled flag present, not starting"; exit 0; }

  # Self-init: make sure Space 2 exists even if ssctl was never run. Only create
  # one when there is no secondary user at all -- never create a second space
  # next to an existing one, whose id may not be 10 (Settings hands out the next
  # free id).
  #
  # $CONF/owned records the id of a user THIS module created. uninstall.sh only
  # ever removes a user listed there, so a profile the owner made themselves is
  # never deleted by an uninstall.
  secondary=$(pm list users 2>/dev/null | sed -n 's/.*UserInfo{\([0-9][0-9]*\):.*/\1/p' \
    | grep -v -x -e 0 -e 150 | head -1)
  if [ -z "$secondary" ]; then
    log "no secondary user, creating user $SPACE_UID"
    out=$(pm create-user --uid $SPACE_UID SecondSpace 2>&1) \
      || out=$(pm create-user SecondSpace 2>&1)
    log "create-user: $out"
    secondary=$(echo "$out" | sed -n "s/.*'\([0-9][0-9]*\)'.*/\1/p" | head -1)
    [ -n "$secondary" ] || secondary=$(pm list users 2>/dev/null \
      | sed -n 's/.*UserInfo{\([0-9][0-9]*\):.*/\1/p' | grep -v -x -e 0 -e 150 | head -1)
    if [ -n "$secondary" ]; then
      echo "$secondary" > "$CONF/owned"
      chmod 0600 "$CONF/owned"
      log "space 2 created as user $secondary (owned by the module)"
    fi
    sleep 2
  else
    log "space 2 present as user $secondary"
    if [ ! -f "$CONF/owned" ]; then
      log "space 2 not created by the module: it will not be deleted on uninstall"
    fi
  fi

  # Boot guard: Space 2 has no lock credential of its own, so never let the
  # device come up inside Space 2 after a reboot.
  cur=$(am get-current-user 2>/dev/null)
  if [ "$cur" != "0" ] && [ "$cur" != "" ]; then
    log "boot guard: current user $cur -> 0"
    am switch-user 0 >/dev/null 2>&1
    sleep 3
    wm dismiss-keyguard >/dev/null 2>&1
  fi

  # A pid file from the previous boot is meaningless now; dropping it means the
  # daemon always comes up, and the loop below restarts it if it ever dies.
  rm -f "$CONF/ssd.pid" 2>/dev/null

  while true; do
    "$BIN/ssd"
    log "daemon exited, restarting in 5s"
    sleep 5
  done
) &
