# Changelog

All notable changes to this project. Version numbers match `module/module.prop`; the APK keeps its
own `versionName` (1.0) because it changes far less often than the root side.

## [1.6] — 2026-11-30

**Working end-to-end, both directions.**

### Fixed
- **Reverse routing was judged by the wrong user.** One UI keeps the *previous* user's keyguard
  window on screen after a `switch-user`, so the hook's own process uid (e.g. `u0`) did not match
  the user the system was really on (`11`). A main PIN typed in Space 2 was therefore compared as
  if it had been typed in the main space, fell through to stock verification, and got "invalid PIN".
  Routing now uses `secondspace.current`, published by the daemon every ~2 s.
- **Switching gave up after 3 s.** A cold switch to a user that was not running yet can take longer;
  the daemon now polls for up to 20 s and retries the request three times instead of logging
  `switch …: FAILED`.

### Added
- `secondspace.current` mirror, written beside the per-user config with the directory's owner/mode
  and SELinux label.
- `current= user= spaceUser=` in the hook's `verify` log line, so a routing decision can be audited
  from `adb logcat -s SecondSpace`.
- Daemon logs `current user changed A -> B` and `switch N: ok after Ns`.

## [1.5] — 2026-11-29

### Fixed
- **No more hardcoded user 10.** Android (and Settings) hands out the next free user id, so after a
  wipe the space came back as user 11 and every path that assumed 10 stopped working. The daemon now
  discovers the space (`space.id` cache, lowest secondary user excluding 0 and 150), publishes it,
  and the hook accepts a generic `enter<N>` request.
- `service.sh` only creates a user when there is **no** secondary user at all — it never creates a
  second space next to an existing one.
- `uninstall.sh` removes whichever user is actually the space, not blindly user 10.

## [1.4] — 2026-11-29

### Added
- **Main PIN storage (config v3)** and reverse routing: `main PIN on Space 2's lock screen → main
  space`. Two independent salts, `-` for an absent main PIN, legacy v1 configs still readable.
- Companion app: second pair of PIN fields, "Main PIN: set" in the status line, and a
  **Return to main space** button inside Space 2.

## [1.3] — 2026-11-29

### Fixed
- **Mirrored config was unreadable to SystemUI.** On One UI 8, SystemUI does not run as uid 1000 but
  as its own uid (`10053` for user 0, `1010053` for a secondary user), so a root-written `0600` file
  owned by `system` failed `open()` while `isFile()` still returned true — the hook reported
  `cfg=true` and silently read nothing. The mirror now takes its owner from the SystemUI data
  directory itself, applies `restorecon`, and the daemon logs owner/mode after each mirror.

## [1.2] — 2026-11-29

### Fixed
- **KernelSU Next rejected the module zip** with `could not find eocd`. Java's `jar` writes data
  descriptors (and occasional zip64 fields) that its minimal zip reader cannot handle. Packaging
  moved to `tools/zipmod.py` (Python `zipfile`, explicit entry modes, reopened and verified).

## [1.1] — 2026-11-29

### Fixed
- **Daemon refused to start after a reboot**: the pid file survived and its pid had been reused by an
  unrelated process. The pid is now only trusted when `/proc/<pid>/cmdline` really is `ssd`.
- Request confirmation: the hook warns (toast + log) when the daemon did not consume a request within
  2.5 s.

## [1.0] — 2026-11-03

### Added
- Initial implementation: SystemUI keyguard hook, PBKDF2 config, root daemon with request file,
  KernelSU module with boot guard, companion app, adb build/deploy scripts.
