# Security policy

## What this project is (and is not)

Second Space is a **convenience and privacy-partition** feature, not a security boundary.

- The second space is a real Android user, but it is deliberately **credential-free** so that a switch
  lands straight on its launcher. Its file-based-encryption keys therefore unlock without user input.
  Anyone with root, an unlocked bootloader, or the ability to disable the module can enter it.
- The PIN gate lives in a hook inside SystemUI. It verifies PBKDF2-HMAC-SHA256 hashes of both PINs;
  plaintext PINs are never written to disk, logged, or passed to the root daemon.
- A space-PIN attempt is suppressed before Android's verifier runs, so it cannot consume the main
  space's failed-attempt budget or trigger a factory reset.
- Because typing the space PIN looks exactly like a normal unlock, an observer cannot tell which space
  you entered. That is intentional. It also means this does **not** protect against a targeted attacker
  who knows the feature is installed.

Do not store the only copy of anything irreplaceable inside Space 2.

## Supported versions

Only the current module version (see `module/module.prop`) is supported. Security fixes go to `main`.

## Reporting a vulnerability

Please **do not open a public issue** for anything that could lock someone out, expose a PIN hash, or
bypass the main space's credential. Use GitHub's *Report a vulnerability* (Security → Advisories) on
this repository, or contact the maintainer privately.

Include:

- affected module/APK version,
- device and firmware build,
- a minimal reproduction (steps, and log lines with PINs and identifiers removed),
- impact: what an attacker gains that a normal unlocked device would not give them.

Expect an acknowledgement within a week. Fixes are released as a new module zip; there are no CVE
processes or bounties here.

## Things that are known and accepted

- Root is required, and root can do anything the module can.
- The space's encryption keys are available without user input (see above).
- `adb shell pm list users` reveals that a secondary user exists.
- A One UI update may rename keyguard classes; the hook then does nothing rather than failing closed.
  That is a functionality issue, not a vulnerability.
