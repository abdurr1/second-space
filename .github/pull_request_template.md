## What and why

<!-- One or two sentences. Link the issue if there is one. -->

## Type

- [ ] Hook / routing (SystemUI)
- [ ] Daemon / module (shell)
- [ ] Companion app
- [ ] Build / packaging
- [ ] Docs only

## Verified on device

<!-- Firmware build, root manager versions, space user id. "Compiles" is not "works". -->

- Device / firmware:
- Module version:
- Space user id (`ssctl status`):

## Checks

- [ ] `make check` passes (shell `bash -n`, python compile)
- [ ] `bash tools/build.sh` builds and `apksigner verify` succeeds
- [ ] `python3 tools/zipmod.py` produces a zip whose `module.prop` version matches the change
- [ ] `CHANGELOG.md` updated for a user-visible change
- [ ] No PINs, device identifiers or logs containing them are included

## Logs (if it ran on device)

```
paste logcat -s SecondSpace / ssd.log lines here
```
