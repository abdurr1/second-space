#!/system/bin/sh
# Runs late-start (after boot). Initialises Space 2 when the module must create
# it, starts the daemon, and applies the boot guard. Needs no root shell: if
# KernelSU started us, we already are root.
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

  # A recorded id (owned by the module, or adopted explicitly with
  # "ssctl adopt <id>") is the ONLY thing that makes a user Space 2. An existing
  # secondary user is never adopted here: it could be the owner's work profile,
  # and preparing it would change that profile's lock credential.
  recorded=""
  for f in "$CONF/owned" "$CONF/space.id"; do
    [ -f "$f" ] || continue
    v=$(cat "$f" 2>/dev/null | tr -cd '0-9')
    [ -n "$v" ] || continue
    pm list users 2>/dev/null | grep -q "UserInfo{$v:" && { recorded="$v"; break; }
  done

  if [ -n "$recorded" ]; then
    log "space 2 is user $recorded"
    if [ ! -f "$CONF/owned" ]; then
      log "space 2 was adopted explicitly: it will not be deleted on uninstall"
    fi
  else
    secondary=$(pm list users 2>/dev/null | sed -n 's/.*UserInfo{\([0-9][0-9]*\):.*/\1/p' \
      | grep -v -x -e 0 -e 150 | head -1)
    if [ -n "$secondary" ]; then
      # Do NOT touch it. Say how to opt in.
      log "user $secondary exists but is not configured as Space 2; leaving it untouched"
      log "to use it: su -c ssctl adopt $secondary"
    else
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
        echo "$secondary" > "$CONF/space.id"
        chmod 0600 "$CONF/space.id"
        log "space 2 created as user $secondary (owned by the module)"
      fi
      sleep 2
    fi
  fi

  # Boot guard: Space 2 has no lock credential of its own, so never let the
  # device come up inside it after a reboot. Only the space user is moved; any
  # other profile the owner booted into is left alone.
  cur=$(am get-current-user 2>/dev/null)
  if [ -n "$recorded" ] && [ "$cur" = "$recorded" ]; then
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
