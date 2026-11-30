# Troubleshooting

Start with the two logs. Neither needs root.

```bash
adb logcat -d -s SecondSpace                        # hook: what it saw and decided
adb shell tail -40 /data/local/tmp/secondspace-ssd.log   # daemon: mirroring, switches, acks
```

A healthy forward unlock looks like this:

```
SecondSpace: keyguard ready user=0 hooked=6 KeyguardSecPinBasedInputViewController … cfg=true
SecondSpace: verify on KeyguardSecPinBasedInputViewController current=0 user=0 spaceUser=11 len=6 space=true main=false -> enter11
SecondSpace: PIN accepted in user 0 -> enter11 queued as m9x1k-3f2a, waiting for daemon
SecondSpace: daemon acknowledged m9x1k-3f2a: switch succeeded
```

```
ssd: space 2 is user 11
ssd: config mirrored to /data/user_de/0/com.android.systemui/secondspace.cfg owner=10053:10053 mode=600 space=11 current=0
ssd: switch 0 -> 11 (try 1)
ssd: switch 11: ok after 4s
```

A healthy reverse unlock (main PIN, inside Space 2) adds:

```
SecondSpace: verify … current=11 user=0 spaceUser=11 len=6 space=false main=true -> enter0
ssd: current user changed 11 -> 11 … (no change)   ← normal
ssd: switch 11 -> 0 (try 1)
ssd: switch 0: ok after 3s
```

---

## "Typing the space PIN does nothing"

1. `adb logcat -d -s SecondSpace | grep "keyguard ready"`

   - **No line at all** → the hook never loaded. Vector: module enabled? scope ticked for
     **System UI**? Reboot after enabling. Check `hooked=` count.
   - **`hooked=0`** → none of the keyguard classes matched. This firmware renamed them; see
     `CONTROLLERS` in `hook/src/com/secondspace/hook/Hook.java`. A One UI update can do this. Stock
     behaviour is preserved (no bootloop), so this is "feature missing", not "phone broken".
   - **`cfg=false`** → the mirrored config is missing. Root: `ssctl adopt-config`, then check the
     daemon log for `config mirrored to …`, and `ssctl status` for `router` / `hook loaded`.

2. `adb logcat -d -s SecondSpace | grep "config unusable"` — the file exists but `open()` failed. This
   is the ownership/SELinux class of bug: the mirror must be owned by the SystemUI **data directory's**
   owner (not `system`, not uid 1000) and relabelled with `restorecon`. `ssd` logs
   `owner=<uid>:<gid> mode=<mode>` after each mirror.

3. `adb logcat -d -s SecondSpace | grep verify` — is there a `verify` line per attempt?

   - **No** → `verifyPasswordAndUnlock` is not the method the keypad calls in this build (only a
     problem on other One UI versions).
   - **`len=-1`** → the PIN view was not found; the extraction path failed (`mText`). Log says
     `PIN view not found under …`.

4. **`space=false main=false`** with a PIN you believe is the space PIN: the stored hash does not match
   what you type. Re-save it in the app. Note the app hashes the PIN it receives; leading zeros are kept
   but whitespace is trimmed.

## Toast: "Second Space: root daemon is not running"

The hook wrote the request and nothing consumed it within 2.5 s.

- `ssctl status` → `daemon: not running`? Then `ssctl log` and look for `daemon exited`.
- Was the module flashed **and the phone rebooted**? The daemon is started by `service.sh`, not by the
  installer.
- A stale `ssd.pid` from a previous boot used to block startup; v1.1+ verifies `/proc/<pid>/cmdline`
  before trusting it, and `service.sh` deletes the pid file on every boot.

## PIN accepted, but the screen stays on the old lock screen

The switch is in flight. A cold switch to a stopped user takes seconds; v1.6 waits up to 20 s and
retries three times. In the daemon log:

- `switch 0 -> 11 (try 1)` … `switch 11: ok after 4s` → fine, just slow. The keyguard is dismissed
  twice after the switch completes.
- `switch 11: FAILED (current=0)` → the switch never took. Check `am switch-user 11` manually as root,
  and `dumpsys activity users` (a user stuck in `RUNNING_LOCKED SWITCHING` needs another switch or a
  reboot).
- If `am` itself is slow or failing, the daemon's `sleep 0.2` loop is unaffected; check free RAM and
  whether the device is in a low-memory state.

## "Invalid PIN" when typing the main PIN inside Space 2

This is the v1.6 bug (routing judged by the hook's process user instead of the current user). Make sure
**both** sides are current: the module zip **and** the APK. Then check the log:

```
verify … current=11 user=0 spaceUser=11 space=false main=true -> enter0     ← correct
verify … current=0  user=0 spaceUser=11 space=false main=true -> stock      ← old behaviour
```

If `main=false`, the main PIN you typed does not match the stored hash — re-save it in the app (the
status line must read `Main PIN: set`). If `current=` is empty or stale, the daemon is not publishing
`secondspace.current`; check that it is running.

`locksettings verify --user <spaceId> --old <mainPin>` as root is an independent check that the main PIN
is what you think it is.

## Space 2's user id changed (it is not 10)

Expected after a wipe and re-create: Settings/Android hand out the next free id. Nothing needs editing
as long as the module created the user — `service.sh` records it in `owned` and `space.id` when it runs
`pm create-user`, and the hook reads the mirrored `secondspace.space`. The hook has **no default id**:
if that file is missing it logs `no Space 2 user id published by the daemon` and leaves stock
verification alone.

If a secondary user already exists (for example after reinstalling the module) SecondSpace deliberately
does **not** adopt it, because preparing it used to clear that profile's lock credential. Confirm
explicitly:

```bash
su -c ssctl status
su -c ssctl adopt 11    # only the user you actually want as the space
```

`ssctl adopt` refuses 0 and 150 and never changes the adopted user's credential. If `space.id` is
wrong, run `ssctl adopt <right id>` again. Secure Folder (150) is always ignored.

## Module install fails in KernelSU Next

- **`could not find eocd`** → the zip was built with Java's `jar`. Rebuild with
  `python3 tools/zipmod.py`. The zip must also contain
  `META-INF/com/google/android/update-binary` at the root.
- **`install Magisk`** from Zygisk Next's installer → the zip was not flashed *from inside* a root
  manager; it detected neither Magisk nor KernelSU.
- **Module listed but "not running"** → it is installed but disabled in KernelSU, or the module's own
  `disabled` flag exists (`/data/adb/secondspace/disabled`).

## adb keeps dropping

USB resets on this device are frequent. Recovery:

```bash
adb kill-server && adb start-server
# re-plug, then choose "File transfer / Android Auto" on the phone
adb devices
```

If `adb shell` works but `su` does not, that is normal: uid 2000 (Shell) has no KernelSU grant, so
`adb shell su` is unavailable by design. Module flashing happens in the KernelSU Next GUI, and root
commands in a terminal app with a grant.

## Removing / resetting Space 2

- **Remove the module** (KernelSU → Modules → uninstall, then reboot): `uninstall.sh` switches to
  user 0 and `pm remove-user`s the space, deleting its apps and data, then removes
  `/data/adb/secondspace`.
- **Keep the module, wipe only the space**: as root `pm remove-user <spaceId>`, reboot. `service.sh`
  sees no secondary user and creates a fresh one — with a **new id**, which everything handles now.
- After a reset, re-install the companion app into the new space if you want the *Return to main space*
  button (`pm install-existing --user <newId> com.secondspace.hook`). The reverse PIN path does not
  need it.

## Collecting a useful bug report

```bash
adb shell getprop ro.build.display.id
adb shell pm list users
adb logcat -d -s SecondSpace > hook.log
adb shell cat /data/local/tmp/secondspace-ssd.log > ssd.log
```

Attach both logs and say which space you were in and which PIN you typed (not the PIN itself).
