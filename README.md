<div align="center">
  <img src="docs/assets/banner.svg" alt="Second Space banner" width="100%">

  <p><b>A Xiaomi MIUI-style Second Space for Samsung One UI.</b><br>
  A real second Android user, reachable from the lock screen by typing <i>its own PIN</i> —
  and reversible by typing the main PIN on its lock screen.</p>

  ![Android](https://img.shields.io/badge/Android-16%20%C2%B7%20One%20UI%208-3DDC84?logo=android&logoColor=white)
  ![Hook](https://img.shields.io/badge/hook-Vector%20%2F%20LSPosed-6E4AFF)
  ![Root](https://img.shields.io/badge/root-KernelSU%20Next-4B9CD3)
  ![Status](https://img.shields.io/badge/status-working%20on%20S21%20Ultra-success)
  ![Release](https://img.shields.io/github/v/release/abdurr1/second-space?label=latest%20release)
  ![Downloads](https://img.shields.io/github/downloads/abdurr1/second-space/total?label=downloads)
  ![License](https://img.shields.io/badge/license-MIT-blue)
  ![PRs](https://img.shields.io/badge/PRs-welcome-brightgreen)

  <sub>Verified end-to-end on a Galaxy S21 Ultra (SM-G998B) whose device identity is spoofed to a Galaxy S22 (SM-S901B build) under the UN1CA ROM, Android 16, One UI 8 — both directions.</sub>
</div>

---

## Table of contents

- [What it does](#what-it-does)
- [Features](#features)
- [How it works](#how-it-works)
- [Requirements](#requirements)
- [Install](#install)
- [Usage](#usage)
- [Everyday commands](#everyday-commands)
- [Build from source](#build-from-source)
- [Troubleshooting](#troubleshooting)
- [FAQ](#faq)
- [Security model](#security-model)
- [Project layout](#project-layout)
- [Status & roadmap](#status--roadmap)
- [Credits](#credits)
- [License](#license)

---

## What it does

Xiaomi's Second Space is not a sandbox or a VM — it is an ordinary Android **secondary user**
whose creation is wired into the lock screen, so the PIN you type decides which user you land in.
Samsung's One UI has multi-user support under the hood but no such wiring, and the stock keyguard
only ever verifies the PIN against the *current* user.

This project adds the wiring back:

| You are on | You type | You get |
| --- | --- | --- |
| Main lock screen | **Space PIN** | Space 2, unlocked |
| Space 2 lock screen | **Main PIN** | Main space, unlocked |
| Main lock screen | Main PIN | Main space (stock behaviour, untouched) |
| Space 2 lock screen | Space PIN | Space 2 (stock behaviour) |

Wrong PINs are the only thing that reach Android's own verifier — which is why a Space 2 PIN
attempt never burns a failed-attempt on the main space, and never shows "wrong PIN".

> It looks like nothing happened, then the phone is in the other space. That is the point.

## Features

- **Real second Android user** — its own apps, accounts, files and launcher. Not a clone, not a
  work profile, not a sandbox.
- **Two-way PIN routing** — in *and* out, both from the keyguard.
- **No data wipe of the main space** — the primary user is never touched.
- **No plaintext PINs on disk** — both PINs are stored as PBKDF2-HMAC-SHA256 (120 000 iterations,
  256-bit, independent salts) and compared inside SystemUI.
- **No failed-attempt penalty** — verification is suppressed *before* the stock method runs.
- **No `su` grant for SystemUI or the app** — the hook only writes a one-line request file;
  a root daemon does the switch.
- **Recorded user id, never a guess** — Android hands out the next free id (this device's space
  ended up as user **11**, not 10). The daemon uses only an id it created or one you adopted
  explicitly with `ssctl adopt <id>`; it never picks "the lowest secondary user" and nothing
  hardcodes 10.
- **Boot guard** — a reboot always lands in the main space; Space 2 is only reachable through the
  PIN gate.
- **Crash-safe daemon** — single-instance pid check that survives reboots, auto-restart loop,
  config re-mirroring every 200 ms.
- **Tiny footprint** — a ~21 KB APK, a shell daemon, no Gradle, no network at build time.

## Companion app (redesigned)

The companion APK (`dist/SecondSpace-v1.9.0-redesign.apk`) is a One UI-inspired app
with dark/light themes and five screens: Home, Profiles, Security, Diagnostics, Settings.
All status indicators reflect real daemon/state data.

| Home (light) | Home (dark) | Security (dark) |
| --- | --- | --- |
| ![Home light](docs/assets/redesign-1.9.0/after-home-light.png) | ![Home dark](docs/assets/redesign-1.9.0/after-home-dark.png) | ![Security dark](docs/assets/redesign-1.9.0/after-security-dark.png) |

| Profiles | Diagnostics | Settings |
| --- | --- | --- |
| ![Profiles](docs/assets/redesign-1.9.0/after-profiles-light.png) | ![Diagnostics](docs/assets/redesign-1.9.0/after-diagnostics-dark.png) | ![Settings](docs/assets/redesign-1.9.0/after-settings-dark.png) |

More: `after-home-no-daemon.png`, `after-security-light.png`, `after-security-validation.png`,
`after-diagnostics-light.png`, `after-settings-light.png`, `before-home.png`.

## How it works

```
   main lock screen (user 0)                  Space 2 lock screen (user 11)
            │ PIN typed                                │ PIN typed
            ▼                                          ▼
   ┌─────────────────────── SystemUI hook (Vector/LSPosed) ────────────────────────┐
   │  read mirrored PBKDF2 config · extract the PIN from the keypad                │
   │                                                                              │
   │  space PIN  and  current user ≠ space  →  write "enter11"  → setResult(null)  │
   │  main PIN   and  current user ≠ 0      →  write "enter0"   → setResult(null)  │
   │  anything else                         →  return, stock verification runs    │
   └───────────────────────────────────┬──────────────────────────────────────────┘
                                       │  secondspace.request  (one line, no PIN)
                                       ▼
                        root daemon `ssd`  (KernelSU module, 200 ms poll)
                                       │  am switch-user <id>
                                       ▼
                        the other space, unlocked on its launcher
```

Two details make it work in practice:

1. **The hook verifies, the daemon switches.** SystemUI is not root and should not be. It writes
   `enter11` / `enter0` into its own data dir; the root daemon consumes it and runs `am switch-user`.
2. **Routing is keyed on the *system's* current user, not the hook's process user.** One UI leaves
   the previous user's keyguard window on screen after a switch, so the keypad you are typing on can
   belong to a different user than the one the system considers current. The daemon publishes
   `secondspace.current` next to the mirrored config every ~2 s, and the hook routes on that.

Full details, file formats, SELinux quirks and the failed approaches are in
**[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**.

## Requirements

| Requirement | Notes |
| --- | --- |
| Samsung device on One UI | Developed and verified on a **Galaxy S21 Ultra (`SM-G998B`), Android 16, One UI 8**. The test unit's device identity is spoofed to a Galaxy S22 under the UN1CA ROM, so the build/fingerprint reported to apps is the S22 one (`BP2A.250605.031.A3.S901BXXSNGZD7`) while the hardware is the S21 Ultra. Other One UI versions may work — the hook tries a list of keyguard classes and uses whichever exists. |
| Root | KernelSU Next v3.3.0 used here; Magisk should work for the module part. Root must be usable by modules/zygote, not just by an app. |
| Zygisk | Zygisk Next (or built-in Zygisk). |
| Xposed | **Vector** (LSPosed fork) v2.2+. Scope: `com.android.systemui`. |
| A PIN on the main space | Required. The space PIN must differ from it. |

No PC is required to install — everything below is doable from the phone, except pushing the APK
if you prefer adb.

## Install

> ⚠️ Flashing modules and creating users can go wrong. Have a recent backup and know how to boot
> without modules (KernelSU's safe mode / volume-key boot) before you start.

1. **Install the prerequisites** — KernelSU Next, Zygisk Next, Vector. Reboot and confirm root works
   and Vector shows as active.
2. **Flash the module** — in KernelSU Next: *Modules → Install from storage →* `secondspace-v1.9.0.zip`
   (from [`dist/`](dist/) or the Releases page). Reboot.
   On first boot the module creates Space 2 if needed, forces the device into user 0, and starts the
   daemon (it restarts itself if it ever dies).
3. **Enable the hook** — open Vector, enable **Second Space**, and make sure the scope includes
   **System UI** (`com.android.systemui`). The module declares the scope itself, so it is normally
   pre-ticked. Reboot (or restart System UI) so the hook loads.
4. **Install the companion app** — `dist/SecondSpace-v1.9.0.apk`, in *both* users:

   ```bash
   adb install -r dist/SecondSpace-v1.9.0.apk
   adb shell pm install-existing --user 11 com.secondspace.hook   # id from `ssctl status`
   ```

   (Or just install it once and open it inside Space 2 — the app is only needed there for the
   "Return to main space" button; the reverse PIN path works without it.)
5. **Set the PINs** — open **Second Space** in the main space and fill in:
   * *Space PIN* (4–12 digits) — what you type on the main lock screen,
   * *Main PIN* (optional but needed for the reverse path) — your normal phone PIN.

   Save. The line under the buttons then shows `Space: 0 | Space 2 PIN: set | Main PIN: set` and
   a health line. **`Router: ready` is the only value that means a PIN will route**: the daemon
   reports each step separately — config saved, main System UI mirror, Space 2 System UI mirror,
   and hook loaded (the hook writes `secondspace.hook` when it loads, and that heartbeat only counts
   when it names the current boot, the right user and this release's hook version). "Mirrors installed, but the
   hook has not loaded" is a different, actionable problem from "no PIN set"; *root daemon not
   reporting* means the module is not running.
6. **Test it** — lock the phone, type the *Space PIN* → you land in Space 2. Lock again, type the
   *Main PIN* → you are back in the main space.

If you already have a secondary user you want to use as the space (for example after reinstalling the
module), SecondSpace will **not** take it over silently. It refuses to prepare a user it did not
create, because clearing that profile's lock credential could ruin somebody's work profile. Opt in
explicitly:

```bash
su -c ssctl adopt 11    # only if user 11 really is the space you want
```

Adoption never changes that user's lock credential and uninstall never deletes it.

## Usage

- **Go to Space 2:** lock the phone, type the Space PIN.
- **Come back:** from Space 2, either lock and type the main PIN, or open **Second Space** and press
  **Return to main space**.
- **Change a PIN:** open the app in the main space. A new Space PIN can be set without the old one
  (you are already unlocked in the main space); the main PIN is only replaced when you type a new one.
  Leave the main PIN fields blank to keep the stored one.
- **Forget the Space PIN:** *Forget Space 2 PIN*, or as root `ssctl reset-pin`. Both delete the PIN
  everywhere it exists — the root copy and *both* lock-screen mirrors — and the app only says so after
  the daemon confirms it. The old PIN stops working immediately.
- **Wipe Space 2:** remove the module. `uninstall.sh` deletes the space user and its data **only if
  this module created that user** (it records the id in `/data/adb/secondspace/owned`). A secondary
  user you created yourself — a work profile, a guest — is never guessed at and never deleted; the
  uninstall script tells you to remove it from Settings yourself. To keep the module but start the
  space over, delete the user as root (`pm remove-user <id>`) and reboot; the module recreates it.

## Everyday commands

All of these need root (`su -c …`) — the daemon does not accept requests from unprivileged callers.

```bash
ssctl status        # users, recorded space id, mirrors, hook heartbeat, route, daemon pid
ssctl log 40        # last 40 lines of the daemon log
ssctl init          # create Space 2 (never adopts an existing user)
ssctl adopt <id>    # opt in to an existing user as the space (credential untouched)
ssctl adopt-config  # force the app's config to be adopted + mirrored
ssctl reset-pin     # delete the stored PINs (root copy + both mirrors)
ssctl enter         # ask the daemon to switch to Space 2
ssctl enter0        # ask the daemon to switch back to the main space
ssctl switch 0      # switch immediately (no request file involved)
ssctl switch <id>   # switch to Space 2; any other id is refused
```

Every id `ssctl` uses comes from the same rule as the daemon: `owned` (a user the module created),
otherwise `/data/adb/secondspace/space.id` (a user you adopted explicitly). There is no discovery
fallback. The daemon accepts only two switch requests — `enter0`, and `enter` followed by the *exact*
id of the space — anything else is logged, answered with `state=rejected`, and ignored. Each request
carries a unique id and the daemon writes `secondspace.ack` next to it (`switching`, `ok`, `failed`,
`rejected`), so "the file disappeared" is no longer mistaken for "the switch worked".

Logs without root:

```bash
adb shell tail -f /data/local/tmp/secondspace-ssd.log   # daemon (mirror of the real log)
adb logcat -s SecondSpace                               # hook
```

## Build from source

No Gradle, no network. You need a JDK with `javac` and Android SDK **build-tools** + `android.jar`.

```bash
bash tools/build.sh            # -> dist/SecondSpace-v1.9.0.apk (signed + verified)
python3 tools/zipmod.py        # -> dist/secondspace-v1.9.0.zip (flashable module)
bash tools/release.sh          # -> dist/secondspace-v1.9.0-source.zip + dist/SHA256SUMS
```

`tools/build.sh` finds the SDK in `ANDROID_SDK` / `ANDROID_HOME` / `tools/sdk`, and the JDK in
`JAVA_HOME` or Android Studio's `jbr`. The Xposed API stubs in `hook/api` are compile-time only and
are deliberately **not** packaged — Vector injects the real API at runtime.

The module zip is built with Python's `zipfile`, not `jar`: Java's archiver emits data descriptors
and occasional zip64 fields that KernelSU Next's minimal reader rejects with
`could not find eocd`.

**Signing.** No signing key is in this repository, and none should ever be added: a committed keystore
lets anyone sign an APK that Android accepts as an update to this one. `tools/build.sh` reads the
keystore path and passwords from `hook/signing.properties` (git-ignored) or from `SS_KEYSTORE`,
`SS_STOREPASS`, `SS_KEYPASS`, `SS_KEYALIAS`, and refuses to sign without them. There is no default
password: `SS_NEW_KEY=1` only generates a key when a password is supplied.

**Third-party components.** Neither the repository nor the release archives redistribute Vector,
LSPosed, Zygisk Next or any other binary. `tools/cache/` (where a Vector zip was downloaded for local
testing) is git-ignored and excluded from the source archive, and the APK bundles none of them. The
classes under `hook/api/` are compile-time stubs of the Xposed API (signatures only, no
implementation) so `javac` can type-check the hook without the framework; they are not packaged, and
the real API is injected at runtime by Vector. The Xposed API itself is licensed Apache-2.0 by its
authors.

Optional `make` shortcuts: `make apk`, `make zip`, `make check`, `make clean`.

## Troubleshooting

| Symptom | Likely cause |
| --- | --- |
| Typing the space PIN does nothing, main PIN still unlocks | Hook not loaded into System UI, or the config was not mirrored (`adb logcat -s SecondSpace` shows `hooked=0` / `cfg=false`). |
| Toast: *root daemon is not running* | Module flashed but rebooted? Daemon crashed or was never started — `ssctl status`, `ssctl log`. |
| PIN accepted, screen stays on the old keyguard | The switch is still in flight; the daemon waits up to 20 s and retries 3×. Check `switch … ok after Ns` in the log. |
| "Invalid PIN" after a switch | Routing used the process uid instead of the current user — that is the v1.6 bug; make sure both the module **and** the APK are current. |
| Module install aborts with `could not find eocd` | Zip built with `jar`; rebuild with `tools/zipmod.py`. |
| Everything works until a reboot, then Space 2 disappears | Space 2 was created as a different user id; check `ssctl status` — the module recreates a missing space, but an existing one keeps its id. |

Step-by-step diagnosis, with the exact log lines to look for, is in
**[docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md)**.

## FAQ

**Does this wipe or modify my main space?**
No. It creates/uses a separate Android user. Your apps, data and PIN in user 0 are untouched. Removing
the module deletes Space 2 and its data — but only when the module created that user; it never deletes
a profile you made yourself.

**Why not just use Settings → Users?**
One UI does not expose a usable multi-user switch, and even if it did, the lock screen would still
verify the PIN against one fixed user. The interesting part is the routing, not the user creation.

**Why does Space 2 have no lock credential of its own?**
Because its gate is the hook + PBKDF2 check. On this firmware `locksettings set-disabled true` is a
silent no-op, so the space is made credential-free by *clearing* its credential — otherwise you would
have to unlock twice. Read the [security model](#security-model) before relying on it.

**Does the space PIN have to differ from the main PIN?**
Yes — the app refuses identical PINs, otherwise routing would be ambiguous.

**Can I have more than one second space?**
No. One user is the space: either the one the module created, or one you adopted explicitly with
`ssctl adopt <id>`. Other secondary users (work profile, guest, Secure Folder) are ignored, never
adopted and never deleted.

**Does Secure Folder still work?**
Yes, user 150 is explicitly excluded everywhere.

**Will this survive a One UI update?**
The module and daemon will. The hook is version-sensitive: if Samsung renames the keyguard classes, the
hook logs `hooked=0` and falls back to stock behaviour (no bootloop, just no routing). The class list in
`Hook.java` is the place to extend.

**Is it detectable?**
It creates a real user, so `pm list users` shows it, and the hook adds log lines. It is not designed to
hide from someone with root or adb access.

## Security model

Be clear-eyed about what this is:

- Both PINs are stored as PBKDF2 hashes in a root-owned file, mirrored into SystemUI's data dir with
  the owner, mode and SELinux label of that directory. The plaintext never touches disk.
- **The space is not protected by Android's gatekeeper.** It is protected by the hook, which runs inside
  SystemUI. Someone who can disable the module, or read/replace the config as root, can enter the space.
- **Space 2's data is still per-user file-based encryption**, but its keys unlock without user input
  because the user has no credential. Against an attacker with root or an unlocked bootloader this is
  weaker than a credential-protected user.
- Typing the space PIN on the lock screen is indistinguishable from a normal unlock to an observer —
  that is the feature, and also why this is not protection against a targeted attacker who knows the
  scheme exists.
- The hook writes the switch request *first* and only suppresses the stock verification once the
  request is really on disk. If it cannot queue the request it leaves normal verification alone and
  shows an error — a correct space PIN is never swallowed without a switch.
- Once the request is queued, the stock method is skipped, so a space PIN attempt can never consume
  user 0's failed-attempt budget or trigger auto-wipe.
- Nothing routes without a readable config: deleting the config removes both System UI mirrors in the
  same pass, so there is no window where a "forgotten" PIN still opens the space.

This is a convenience/privacy-partition feature, not a security boundary. Don't store the only copy of
something you cannot lose inside Space 2.

## Project layout

```
hook/                    LSPosed/Vector module (Java, no Gradle)
  src/…/Hook.java        keyguard hook: PIN extraction, routing, request file
  src/…/Config.java      PBKDF2 config format (v3, with legacy v1 read)
  src/…/MainActivity.java companion app: set PINs / return to main
  api/                   compile-time Xposed stubs (not packaged)
  res/, assets/          scope declaration, xposed_init
  signing.properties     signing key location + passwords (git-ignored, not shipped)
module/                  KernelSU/Magisk module
  bin/ssd                root daemon: recorded space id, mirroring, switching, request acks
  bin/ssctl              root CLI
  service.sh             boot: create space if missing, boot guard, start daemon
  post-fs-data.sh        early boot: data dir hygiene
  uninstall.sh           remove the space user (only if the module created it) + all its files
  customize.sh           installer
tools/                   build + packaging + adb diagnostics
docs/                    architecture, troubleshooting, banner
dist/                    signed APK and flashable module zips
```

## Status & roadmap

**Works:** forward PIN routing, reverse PIN routing, PIN change, PIN removal that really removes it,
returning via the app, reboot boot guard, space re-creation after a wipe (with a new id).

| Device | One UI | Status |
| --- | --- | --- |
| Galaxy S21 Ultra `SM-G998B` (device identity spoofed to Galaxy S22 / UN1CA ROM) | 8 | **Tested** (Android 16, KernelSU Next, Zygisk Next, Vector 2.2) |
| Galaxy S22 / S22 Ultra | 8 | Untested |
| Galaxy S23 / S24 / S25 | 8 | Untested |

Untested rows are testing targets, not compatibility claims. A report with your device, build and
`ssctl status` output is the most useful contribution this project can get.

Still rough:

- The keyguard may repaint late after a switch; the daemon dismisses it twice, but a cold first switch
  can still take a few seconds.
- Only one configuration path is tested on one device. Other Samsung models, work profiles and Secure
  Folder coexistence are unverified (see the compatibility table under [Status & roadmap](#status--roadmap)).
- The companion app has no Material styling and no "verify current main PIN" step.
- No automated on-device tests — the hook surface is firmware-specific.

Ideas: a proper `su`-less release pipeline, per-space app shortcuts on the lock screen, an optional
"guest" third user, and a hook that also handles pattern/password keyguards.

## Credits

- Prior art: `AlternativeUnlockXposed` (same idea, AOSP class names — does not work on One UI).
- [LSPosed](https://github.com/LSPosed/LSPosed) / [Vector](https://github.com/JingMatrix/Vector) for the
  hooking framework, [KernelSU Next](https://github.com/rifsxd/KernelSU-Next) for module + root.
- AOSP `KeyguardAbsKeyInputViewController` for showing why stock cannot route PINs between users.

## License

MIT — see [LICENSE](LICENSE). Not affiliated with Samsung or Xiaomi. Flash at your own risk.
