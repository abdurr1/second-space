# Changelog

All notable changes to this project. The module (`module/module.prop`) and the APK (`AndroidManifest`
`versionName`) now share one release number, so a release pairs unambiguously: **v1.9.0** is
`secondspace-v1.9.0.zip` + `SecondSpace-v1.9.0.apk`.

## [1.9.0] — 2026-12-01

**Hardening release from an external code review.** No new user-facing features: every item below is a
correctness or safety fix, plus honest release packaging.

### Security
- **Root no longer writes through symlinks.** Every file the daemon places in SystemUI's or the app's
  data dir (config mirror, `secondspace.space`, `.current`, `.ack`, `.state`) is written to a fresh
  temp file in the same, validated directory and renamed over the destination name. Directories must
  be real (not symlinks) and must resolve to one of the module's known data paths; unexpected file
  names are refused. The config source is rejected when it resolves outside the app's own data dir or
  is not owned by that directory's uid -- a symlinked "config" could otherwise make root copy a
  root-only file into a mirror the app can read.
- **No default signing password.** `tools/build.sh` no longer falls back to `android` when
  `SS_NEW_KEY=1`; a key is generated only when a password is supplied.
- `tools/cache/secondspace.cfg` (a real PIN verifier from emulator testing) is deleted and stays
  git-ignored. The release source archive is built with `git archive` and checked for signing
  material, caches, SDK/AVD and build output before checksums are written.

### Fixed
- **`owned` and `space.id` could disagree and the daemon silently picked one.** Both records are read
  together now: a conflict turns routing off (`route=conflict`), the daemon logs it once, `ssctl
  status` shows both values, and `ssctl adopt <id>` refuses unless the id is one of the two records
  (which is then the explicit choice). Adoption also refuses while a *different*, still existing
  module-created user holds the `owned` marker, and adoption now drops the ownership marker so
  uninstall cannot delete a user it adopted.
- **A leftover hook heartbeat counted as "hook loaded".** The hook writes `version`, `user`, the
  kernel's `boot_id` and uptime into `secondspace.hook`; the daemon accepts it only when all of them
  match this boot, this user and the module's shipped version (`hook=stale`, `route=no-hook`
  otherwise). The hook refreshes the heartbeat at most once a minute while the keyguard is used, and
  replacement is atomic (temp + rename).
- **`pm create-user --uid 10` was assumed.** `service.sh`, `ssctl init` and the emulator helpers now
  take the id the system reports, verify it exists, and never fall back to "first secondary user".
- **`tools/pushzip.sh` could report success for a corrupt transfer.** It now compares size and
  SHA-256 on both sides and exits non-zero on any mismatch.
- **`tools/reset-space2.sh` could delete an adopted profile.** It requires the `owned` marker, refuses
  conflicting records, and only removes the user that marker names. `tools/deploy.sh` and
  `tools/state.sh` no longer hardcode user 10.
- **The daemon singleton could double-start or kill a stranger.** A pid file is only trusted when the
  process really is `ssd`, and startup claims an atomic `mkdir` lock; a stale lock is removed only
  after that check. `uninstall.sh` uses the same check before signalling.
- **Uninstall could delete a user on ambiguous records.** Deletion requires the `owned` marker to name
  the user both before and after the switch to user 0; conflicting records mean "delete nothing".
  Adopted users are still never touched.

### Found while re-testing on Android 16 (API 36)
- **`pm create-user` prints the id unquoted** (`Success: created user id 19`) on current builds.
  `ssctl init`, `service.sh` and `tools/recreate-space2.sh` only understood the older quoted form,
  so a freshly created Space 2 was left unrecorded (routing off, and uninstall had no user it could
  prove it owned). All three now read the id from the "created user" line and verify it against
  `pm list users`.
- **The adb helpers never saw the device.** `adb devices` separates the serial and the state with a
  tab, but every `wait_device` matched a literal space, so `tools/state.sh`, `tools/pushzip.sh`,
  `tools/reset-space2.sh`, `tools/recreate-space2.sh` and `tools/diag.sh` looped until they gave up.
  They normalise whitespace and accept either separator now.
- **The daemon cached the space id for the whole boot.** A changed `space.id` (or a newly conflicting
  record) was only re-read when the recorded user disappeared, so routing kept using the old user.
  The records are re-read every tick now; the conflict regression test fails without this fix.
- **Uninstall gave up on `pm remove-user` too early.** A user whose session is still shutting down
  refuses removal (reproduced here: the same command succeeded seconds later). The uninstaller
  retries five times and prints the command's own error when it really fails.

### Changed
- `ssctl status` shows both ownership records, the hook heartbeat state and the router state;
  `route=ready` still requires config + both mirrors + a current heartbeat.
- Release packaging: `tools/release.sh` builds the source archive and `dist/SHA256SUMS`. The APK and
  module zip remain separate downloads (the source archive excludes `dist/`).
- Module `v1.9.0`/code 10, APK `1.9.0`/code 4. The heartbeat format changed, so install the new APK
  together with the new module zip.

## [1.8.0] — 2026-11-30

**Safety and honesty release.** No new features: it removes automatic adoption of unrelated Android
profiles, makes the in-app return button actually reach the daemon, replaces a guessed user id with a
safe failure, and makes "ready" mean something.

### Fixed
- **An existing profile could be adopted and stripped of its credential.** When no ownership marker or
  cached id existed, the daemon picked the lowest secondary user (anything but 0/150) and `ssctl init`
  then ran `locksettings clear` / `set-disabled true` on it. There is no discovery fallback any more:
  the space id comes only from `owned` (module-created) or `space.id`, which is written solely by the
  new explicit `ssctl adopt <id>`. `prepare_space2()` clears a credential only when `owned` matches the
  id, and `service.sh` / `ssctl init` refuse to touch an existing unrecorded user (they print the
  opt-in command instead).
- **"Return to main space" wrote a request nobody read.** Inside Space 2 the app's `getDataDir()` is
  Space 2's app dir, but the daemon polled only the main user's app dirs and the two SystemUI dirs. It
  now polls the space's app dirs too (and publishes `secondspace.state` there), so the button works and
  shows the real result.
- **The hook fell back to user 10.** With no readable `secondspace.space`, `DEFAULT_SPACE_USER = 10`
  could switch to an unrelated profile. An unknown id now means "do not route": the hook logs it and
  lets stock verification run. The "current user" fallback to the process uid is marked as unknown in
  the log (`current=N?`) instead of being presented as fact.
- **"Router: ready" could mean only "a file exists".** `secondspace.state` now reports `cfg`, `sys0`
  (main mirror really matches and is owned by SystemUI's uid), `sysspace`, `hook` (heartbeat written by
  the hook when it loads) and a derived `route` (`ready` / `off` / `no-space` / `no-mirror` /
  `no-hook`). The app shows the components and only calls it ready when routing is actually up.
- **Consumed ≠ switched.** Requests now carry a unique id and the daemon writes `secondspace.ack`
  (`switching` → `ok` / `failed`, or `rejected`); the hook and the app report that instead of treating
  a vanished request file as success.

### Found by emulator testing (Android 16 / API 36)
Running the real daemon against a real `pm`/`am` on an x86_64 emulator (not a Samsung keyguard, so the
hook itself was simulated) exposed four more defects, all fixed here:
- **Status text sat under the status bar.** With targetSdk 36 the window is edge-to-edge, so the title
  and the first status line were drawn underneath the status bar (white clock on a light background).
  The screen now pads itself by the system-bar insets and asks for dark status/navigation icons.
- **A successful save could be reported as "not applied yet".** The daemon republished
  `secondspace.state` only every 2 s while the app read it once after 1.5 s. The daemon now publishes
  immediately whenever it adopts or mirrors a config, and the app polls for up to 3 s instead of
  reading once.
- **The uninstaller ignored an adopted space's id when cleaning files,** leaving
  `secondspace.current` behind in that user's SystemUI dir. File cleanup now uses `space.id` too
  (user deletion remains gated on `owned`).
- **`pm remove-user` was assumed to succeed.** Removal is now: switch away if needed, `am stop-user`,
  two attempts with verification against `pm list users`, and an honest message with the id and
  manual instructions if Android refuses.
- Also: `ssctl init`'s refusal explanation was swallowed by `id=$(ensure_user)` (messages now go to
  stderr), and `mirror_one` logged the wrong filename because `mirror_current` overwrote its `dst`
  variable.

### Changed
- `ssctl adopt <id>` is the explicit way to make an existing user the space; `ssctl adopt` with no id
  still means "adopt the app config" (new spelling: `ssctl adopt-config`). `ssctl status` now shows the
  hook heartbeat and the router state.
- Uninstall removes every SecondSpace file in both users (mirrors, `secondspace.space/current/request/
  ack/hook`, the app's own copies) while still deleting the user only when the module created it, and it
  verifies `/proc/<pid>/cmdline` before killing the daemon.
- The setup screen states plainly that it only compares the two main-PIN entries and stores a hash — it
  cannot verify the PIN against Android's credential.
- **Upgrading:** a working v1.7 install already has `/data/adb/secondspace/space.id` and keeps
  routing. If you upgrade from v1.6 (which re-discovered the user on every boot) the daemon now finds
  no recorded id and stays off until you run `su -c ssctl adopt <id>` once.
- Module `v1.8.0`/code 9, APK `1.8.0`/code 3.

## [1.7.0] — 2026-11-30

**Reliability release.** Fixes the bugs that could cost somebody data or a working PIN.

### Fixed
- **Uninstall could delete the wrong Android user.** With no `space.id`, `uninstall.sh` picked the
  lowest secondary user other than 0/150 — which could be the owner's own profile. The module now
  writes `/data/adb/secondspace/owned` when *it* creates the space, and uninstall deletes a user only
  when that marker matches. Otherwise it leaves every user and every byte of data alone and says so.
- **"Forget PIN" did not forget the PIN.** The app deleted its own config and sent `reload`, but the
  daemon kept the canonical copy and System UI's mirror, so the old PIN kept working. There is now an
  explicit `clearpin` request that deletes the root config, both System UI mirrors and the app copies,
  verifies none remain, and records a deletion timestamp so a stale leftover file cannot resurrect it.
  `ssctl reset-pin` does the same thing.
- **A correct space PIN could be swallowed.** The hook suppressed the stock verification before writing
  the switch request; a failed write meant the PIN was accepted and nothing happened. The request is now
  written and checked first, and stock verification runs if it fails.
- **The daemon accepted arbitrary numeric switches.** `enter` + any number switched users. Only
  `enter0` and `enter<exact space id>` are accepted now; everything else is logged and dropped.
- **`ssctl enter0`/`enter10` wrote to a directory the daemon never read.** They now write to System UI's
  data dir, which is polled. `ssctl init`/`switch`/`enter` use the discovered space id instead of 10.
- **Competing config copies.** The daemon adopted from four app directories in arbitrary order, so two
  files could overwrite each other. It now reads only the main user's app (device-encrypted copy first,
  newest wins) and publishes the mirrors read-only.
- **Config fields were trusted.** Iteration count, salt and hash lengths and file size are now validated
  before they reach PBKDF2, and PINs must be digits within the documented length.

### Added
- `secondspace.state` in the app's data dir (`cfg`, `space`, `current`, `daemon`), so the app can show
  **Router: ready** instead of claiming success the moment it wrote a file.
- The app now asks for confirmation after Save and Forget, and reports honestly when the daemon is
  silent.
- The daemon removes stale mirrors when no config exists, so "no PIN" really means no routing.

### Security
- The signing keystore is **no longer tracked**. `tools/build.sh` reads the key path and passwords from
  a git-ignored `hook/signing.properties` (or `SS_KEYSTORE`/`SS_STOREPASS`/`SS_KEYPASS`/`SS_KEYALIAS`)
  and refuses to sign without them. Existing local keys keep working, so APK upgrade compatibility is
  unaffected; anyone publishing a fork should use their own key.

### Changed
- One release number for module and APK (module `v1.7.0`/code 8, APK `1.7.0`/code 2).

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
