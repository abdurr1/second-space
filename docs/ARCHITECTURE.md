# Architecture

How the pieces fit, why they are shaped this way, and which approaches failed on the way here.

## 1. The three processes

| Process | Runs as | Job |
| --- | --- | --- |
| SystemUI + hook | `com.android.systemui` (its own uid, e.g. `10053` / `1010053`) | Read the PIN from the keypad, verify it, decide the destination, write a one-line request |
| `ssd` (daemon) | root, started by `service.sh` | Discover the space user, adopt/mirror the config, consume requests, `am switch-user` |
| Companion app | normal app, one instance per user | Write the PBKDF2 config, send `enter0` from inside Space 2 |

The point of the split: **SystemUI is never given root, and the daemon never sees a PIN.**

## 2. State on disk

```
/data/adb/secondspace/                 0700, root
  ssd.log                              daemon log
  ssd.pid                              single-instance pid (trusted only if /proc/<pid>/cmdline matches)
  space.id                             discovered space user id
  hook.cfg                             adopted copy of the app's config (source of truth for mirrors)

/data/user_de/0/com.android.systemui/  SystemUI's device-encrypted dir (user 0)
  secondspace.cfg                      mirrored config, owner = dir owner, 0600, relabelled
  secondspace.space                    mirrored space user id
  secondspace.current                  mirrored *current* user id (refreshed every ~2 s)
  secondspace.request                  one-line command: enter0 | enter<N> | reload

/data/user_de/<spaceId>/com.android.systemui/    same four files, for Space 2's SystemUI

/data/user/0|de/0/com.secondspace.hook/          the app's own files (secondspace.cfg, .request)
/data/user/<spaceId>|de/<spaceId>/com.secondspace.hook/   same, inside Space 2
```

`getDataDir()` is CE storage for a normal app but DE storage for a direct-boot-aware one, so the daemon
looks in **both** `/data/user/...` and `/data/user_de/...` instead of betting on one.

## 3. Config format

One UTF-8 line:

```
v3:<iterations>:<spaceSaltB64>:<spaceHashB64>:<mainSaltB64>:<mainHashB64>
```

- PBKDF2-HMAC-SHA256, 120 000 iterations, 256-bit output, 16-byte random salt per PIN.
- `-` in either main field means "no main PIN stored". Legacy `v1:<iters>:<salt>:<hash>` (space PIN
  only) is still read, so an old setup keeps working until the app rewrites the file.
- Comparison is `MessageDigest.isEqual`, so it is constant-time.

The main PIN has to be stored: SystemUI running inside Space 2 cannot ask user 0's gatekeeper to check
it, and the whole feature exists to avoid double unlocks.

## 4. Routing decision

```
space = cfg.matchesSpace(pin)      // PIN equals the space PIN?
main  = cfg.matchesMain(pin)       // PIN equals the stored main PIN?

currentUser = read(secondspace.current)   // published by the daemon, fallback: own process user
spaceUser   = read(secondspace.space)     // published by the daemon, fallback: 10

space && currentUser != spaceUser  -> "enter<spaceUser>"
main  && currentUser != MAIN(0)    -> "enter0"
otherwise                          -> return; stock verification runs untouched
```

When a command is chosen: `param.setResult(null)` (no failed attempt, no error toast), clear the keypad,
write the request (atomic rename), toast, and 2.5 s later warn if the file is still there (daemon dead).

### Why "current user" and not the hook's own uid

This was the v1.6 bug. After `am switch-user 11`, One UI keeps **user 0's keyguard window** on screen —
the hook is running in the `u0` SystemUI process (`2893 u0_a53`) — while `am get-current-user` already
answers `11` and the notification shade window still carries `u0`. A main PIN typed there was judged as
"typed in the main space", so `main && currentUser != 0` was false, no request was written, and stock
verification checked the main PIN against *user 11* → "invalid PIN".

The fix: the daemon polls `am get-current-user` every ~2 s (10 ticks at 200 ms) and publishes
`secondspace.current` next to each mirrored config. The hook routes on that.

## 5. The switch

```sh
am switch-user <target>      # cold switch to a stopped user can take >4 s
# poll am get-current-user every 1 s, up to 20 s
wm dismiss-keyguard          # twice, 1 s apart: a credential-free user lands on a swipe keyguard
# retry the whole thing up to 3 times if it stalls
```

`am` spawns a fresh app_process per call, which is why the daemon only asks every ~2 s in its idle loop
but every second while waiting for a switch.

## 6. Mirroring, ownership and SELinux

Two constraints that cost the most debugging time:

1. **SystemUI is not uid 1000 on One UI 8.** It has its own uid per user (`10053`, `1010053`, …). A
   root-written `0600` file owned by `system:system` fails `open()` in SystemUI, while
   `File.isFile()` still returns `true` (stat needs no read permission). The hook therefore logged
   `cfg=true` and read nothing, on every attempt. The mirror now takes uid/gid from the **data
   directory itself** (`stat -c %u`), never from a guess.
2. **SELinux.** A root-written file carries the `su`/magisk label and is unreadable even with the right
   owner. Every mirror runs `restorecon` (falling back to
   `chcon u:object_r:system_data_file:s0`), then re-checks.

The mirror is re-applied whenever content, owner or the published space id changes — and `reload`
requests force an adopt + mirror pass.

## 7. User discovery

`pm create-user --uid 10` is not honoured forever: Android hands out the next free id. After a reset
this device's space came back as **user 11**, which broke every path that assumed 10.

Discovery (`space_id()`):

1. Use `/data/adb/secondspace/space.id` if that user still exists.
2. Otherwise pick the lowest user from `pm list users` that is neither `0` (main) nor `150`
   (Secure Folder), and cache it.

The id is then mirrored as `secondspace.space` for the hook, and the daemon accepts `enter<N>` for any
`N`. `service.sh` only creates a user when no secondary user exists at all; `uninstall.sh` removes
whichever user is the space.

## 8. Boot behaviour

`service.sh` (late start):
1. Wait for `sys.boot_completed`, plus 5 s.
2. Respect `/data/adb/secondspace/disabled`.
3. Create Space 2 only if there is no secondary user.
4. **Boot guard:** if the current user is not 0, switch to 0 and dismiss the keyguard. Space 2 has no
   credential, so coming up inside it would mean an unlocked second space after any reboot.
5. Drop the stale pid file, then run `ssd` in a restart loop (`daemon exited, restarting in 5s`).

`post-fs-data.sh` only creates/repairs the data dir and its modes.

## 9. Install / uninstall

- `customize.sh` creates `/data/adb/secondspace`, fixes modes on `bin/*`, prints what the app is for.
- `uninstall.sh` switches to user 0 if needed, `pm remove-user <spaceId>` (which deletes the space's
  apps and data), then removes `/data/adb/secondspace`. Removing the module is therefore the reset
  path — warn users.

## 10. Build pipeline

`tools/build.sh`: compile Xposed stubs (`hook/api`, compile-time only) → compile sources against
`android.jar` → `aapt2 compile/link` (manifest, assets, `xposedscope` array) → `d8` → `zipalign` →
`apksigner` (throwaway key `hook/secondspace.jks`, password `android`, so reinstalls upgrade instead of
conflicting) → `apksigner verify --print-certs`.

`tools/zipmod.py`: Python `zipfile` with explicit entry modes (0755 for scripts, 0644 otherwise). Java's
`jar` was abandoned because KernelSU Next reported `could not find eocd` on its output. The zip is
reopened and every required entry checked after writing.

## 11. Dead ends (so nobody repeats them)

- `locksettings set-disabled true` returns success on One UI 8 but is a **no-op** (`get-disabled` stays
  `false`). Space 2 is made credential-free by clearing its credential, not by disabling it.
- `wm dismiss-keyguard` and a power-key toggle do **not** repaint the previous user's keyguard; only
  finishing the switch does.
- `pm create-user` / `pm remove-user` fail from `adb shell` (uid 2000 has no `MANAGE_USERS` and no
  `su` grant). User management happens through the module (root) or the GUI.
- Installing the APK for the space's user requires the id, which is only known at runtime:
  `pm install-existing --user <id>`.
