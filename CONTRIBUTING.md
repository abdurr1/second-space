# Contributing

Thanks for wanting to help. This is a small, firmware-specific project — the most valuable
contributions are reports from **other One UI versions** and fixes to the hook's class surface.

## Ground rules

- **No Gradle, no network at build time.** The APK is built with `javac + d8 + aapt2 + zipalign +
  apksigner` from `tools/build.sh`. Keep it that way; it is why the project builds on a phone-adjacent
  Windows box with only a JDK and build-tools.
- **Never hardcode or guess a user id.** Android assigns the next free id. The daemon uses `owned`,
  then `space.id` (explicit `ssctl adopt`), and the hook reads `secondspace.space` with no default —
  an unknown id must fall back to stock verification. Anything that assumes `10` is a bug.
- **Never touch a user the module did not create.** No credential clearing, no adoption and no
  deletion without an explicit `ssctl adopt <id>`.
- **Never delete a user you did not create.** `/data/adb/secondspace/owned` is written only when the
  module creates the space, and `uninstall.sh` deletes a user only when it matches that marker.
- **PINs never go to the daemon.** The app receives both PINs during setup and hashes them in memory;
  runtime verification happens inside SystemUI with PBKDF2. No plaintext PIN is ever written to disk,
  logged, or sent to the root daemon — requests crossing to it are one-line commands (`enter0`,
  `enter<N>`, `clearpin`, `reload`).
- **No signing keys, ever.** `hook/*.jks`, `hook/*.keystore` and `hook/signing.properties` are
  git-ignored and CI fails if a key is tracked. Use your own key locally.
- **Fail safe.** If the config is missing or unreadable, or no keyguard class matches, the hook must
  return and let stock verification run. No bootloops, no lockouts, no "PIN accepted but nothing
  happens" without a log line saying why.

## Building

```bash
bash tools/build.sh        # signed APK -> dist/SecondSpace-v<versionName>.apk
python3 tools/zipmod.py    # flashable module -> dist/secondspace-v<version>.zip
make check                 # shell/python syntax + layout sanity
```

Requirements: JDK 21 (`JAVA_HOME`, or Android Studio's `jbr`), Android SDK build-tools with
`android.jar` (API 36). `tools/sdk/` is a local, git-ignored copy.

Before opening a PR:

1. `make check` passes.
2. `bash tools/build.sh` produces an APK and `apksigner verify` succeeds.
3. `python3 tools/zipmod.py` produces a zip whose `module.prop` version matches the change.
4. If you touched anything that runs on device, say what you tested and on which device/firmware,
   and include the relevant `logcat -s SecondSpace` / `ssd.log` lines. "Compiles" is not "works".

## Testing on device

```bash
adb install -r dist/SecondSpace-v1.9.0.apk
adb shell pm install-existing --user 11 com.secondspace.hook
adb shell tail -f /data/local/tmp/secondspace-ssd.log
adb logcat -s SecondSpace
```

Expected on a healthy boot: `keyguard ready user=0 hooked=6 … cfg=true`, then `verify … current=0 …
space=true -> enter11`, `switch 0 -> 11 … ok after Ns`.

## Style

- Java 8 source level (d8 targeting API 29+), no third-party dependencies, no Kotlin.
- Shell: POSIX `sh` for anything shipped to the device (`module/`), `bash` for developer scripts
  (`tools/`). Run `bash -n` on every script you touch.
- Comments explain *why* (especially firmware quirks), not *what*.
- Log lines are lowercase, prefixed by context, and cheap enough to leave in release builds.

## Commits & PRs

- Conventional-ish subjects: `hook: route on published current user`, `module: retry switch for 20s`,
  `docs: …`.
- One concern per PR. Firmware-specific fixes should name the build they were verified on.
- Update `CHANGELOG.md` under an `Unreleased` heading if the change is user-visible.

## Reporting a bug

Use the issue template and include:

- device model, One UI / Android build (`getprop ro.build.display.id`),
- root manager + versions (KernelSU Next, Zygisk Next, Vector),
- the space's user id (`ssctl status`),
- `adb logcat -d -s SecondSpace` output from a failed attempt,
- `tail -40 /data/local/tmp/secondspace-ssd.log`.

**Do not paste real PINs**, and strip anything identifying from logs before posting.
