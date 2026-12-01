#!/system/bin/sh
# Runs late-start (after boot). Initialises Space 2 when the module must create
# it, starts the daemon, and applies the boot guard. Needs no root shell: if
# KernelSU started us, we already are root.
MODDIR=${0%/*}
CONF=/data/adb/secondspace
BIN="$MODDIR/bin"

(
  log() {
    msg="$(date '+%m-%d %H:%M:%S') $*"
    echo "$msg" >> "$CONF/ssd.log"
    echo "$msg" >> /data/local/tmp/secondspace-ssd.log 2>/dev/null
    chmod 0644 /data/local/tmp/secondspace-ssd.log 2>/dev/null
  }

  read_id() {
    [ -f "$1" ] && [ ! -L "$1" ] || return 1
    tr -cd '0-9' < "$1" 2>/dev/null | cut -c1-6
  }

  user_exists() {
    [ -n "$1" ] && pm list users 2>/dev/null | grep -q "UserInfo{$1:"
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
  owned=$(read_id "$CONF/owned")
  declared=$(read_id "$CONF/space.id")
  recorded=""
  if [ -n "$owned" ] && [ -n "$declared" ] && [ "$owned" != "$declared" ]; then
    # Never pick one silently: the daemon will keep routing off and the app will
    # say so until the owner chooses with `ssctl adopt <id>`.
    log "CONFLICT: owned=$owned but space.id=$declared; not creating or adopting anything"
  else
    recorded="${owned:-$declared}"
    if [ -n "$recorded" ] && ! user_exists "$recorded"; then
      log "recorded space user $recorded no longer exists; clearing the stale record"
      [ -f "$CONF/owned" ] && rm -f "$CONF/owned"
      [ -f "$CONF/space.id" ] && rm -f "$CONF/space.id"
      recorded=""
      owned=""
      declared=""
    fi
  fi

  if [ -n "$recorded" ]; then
    log "space 2 is user $recorded"
    if [ ! -f "$CONF/owned" ]; then
      log "space 2 was adopted explicitly: it will not be deleted on uninstall"
    fi
  elif [ -n "$owned$declared" ]; then
    # Records exist but name no usable user. Creating another one would give
    # two candidates; say how to start over instead.
    log "ownership records exist but no usable user; not creating another one"
  else
    secondary=$(pm list users 2>/dev/null | sed -n 's/.*UserInfo{\([0-9][0-9]*\):.*/\1/p' \
      | grep -v -x -e 0 -e 150 | head -1)
    if [ -n "$secondary" ]; then
      # Do NOT touch it. Say how to opt in.
      log "user $secondary exists but is not configured as Space 2; leaving it untouched"
      log "to use it: su -c ssctl adopt $secondary"
    else
      log "no secondary user, creating one with pm create-user"
      # pm create-user assigns the id itself (there is no --uid option) and
      # reports it; the id is never guessed from the user list, because another
      # user could appear between the call and the listing.
      out=$(pm create-user SecondSpace 2>&1)
      log "create-user: $out"
      # Android 16 prints "Success: created user id 19"; older builds quoted it.
      secondary=$(printf '%s\n' "$out" | grep -i 'created user' | grep -oE '[0-9]+' | tail -1)
      case "$secondary" in
        ''|0|150)
          log "create-user did not report a usable user id; nothing recorded"
          secondary=""
          ;;
      esac
      if [ -n "$secondary" ] && user_exists "$secondary"; then
        echo "$secondary" > "$CONF/owned"
        chmod 0600 "$CONF/owned"
        echo "$secondary" > "$CONF/space.id"
        chmod 0600 "$CONF/space.id"
        log "space 2 created as user $secondary (owned by the module)"
      elif [ -n "$secondary" ]; then
        log "create-user reported $secondary but it is not in the user list"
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
