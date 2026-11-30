# Support

Before opening an issue, please read these in order — most problems are one of them:

1. **[docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md)** — each failure mode next to the exact log
   line it produces.
2. **`ssctl status` and `ssctl log 60`** as root: current user, recorded space id, whether a config
   exists, both mirrors, hook heartbeat, router state, daemon pid.
3. **`adb logcat -s SecondSpace`** — the hook's own view: `keyguard ready … hooked=N cfg=true`, then
   one `verify …` line per PIN attempt.

## Where to ask

| What | Where |
| --- | --- |
| Bug, lockout, wrong routing | [Open a bug report](.github/ISSUE_TEMPLATE/bug_report.yml) |
| "It works on my S23 too" | [Compatibility report](.github/ISSUE_TEMPLATE/bug_report.yml) — device, One UI build, what worked |
| Feature idea | [Feature request](.github/ISSUE_TEMPLATE/feature_request.yml) |
| Security problem | Privately, per [SECURITY.md](SECURITY.md) — **not** in an issue |
| Help writing code | [CONTRIBUTING.md](CONTRIBUTING.md) |

## What to include

- Device model and build: `getprop ro.product.model`, `getprop ro.build.display.id`.
- Root stack and versions: KernelSU Next, Zygisk Next, Vector.
- `ssctl status` output, and the last ~30 lines of `ssctl log`.
- The hook lines from logcat, with **your PINs and any account names removed**.

## What support is not

- Recovering a phone that will not boot: use KernelSU's safe mode / volume-key boot and remove the
  module. This project cannot promise help with a device state it cannot see.
- Bypassing a lock screen you do not own, or hiding a second user from an administrator. Not supported.
- Recovering Space 2's data after the user was removed. Removing an Android user deletes its data;
  that is Android's behaviour, not a module setting.

## Response times

This is a hobby project maintained in spare time. A clear report with logs usually gets an answer;
"it doesn't work" without a device/build/log rarely can.
