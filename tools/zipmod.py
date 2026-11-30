#!/usr/bin/env python3
"""Builds the flashable module zip with Python's zipfile.

Java's `jar` writes entries with data descriptors and can emit zip64 extra
fields even for tiny archives; KernelSU Next's minimal zip reader then fails
with "could not find eocd". Python writes a plain, fully-formed archive with
the end-of-central-directory record exactly where installers look for it.
"""
import os
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MOD = os.path.join(ROOT, "module")


def read_version() -> str:
    """Version comes from module.prop, so a bump touches one line in one file."""
    with open(os.path.join(MOD, "module.prop"), encoding="utf-8") as fh:
        for line in fh:
            if line.startswith("version="):
                ver = line.split("=", 1)[1].strip()
                if not ver.startswith("v"):
                    ver = "v" + ver
                return ver
    raise SystemExit("module.prop has no version=")


OUT = os.path.join(ROOT, "dist", "secondspace-%s.zip" % read_version())

ENTRIES = [
    "META-INF/com/google/android/update-binary",
    "META-INF/com/google/android/updater-script",
    "module.prop",
    "customize.sh",
    "post-fs-data.sh",
    "service.sh",
    "uninstall.sh",
    "bin/ssd",
    "bin/ssctl",
]


def main() -> int:
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    if os.path.exists(OUT):
        os.remove(OUT)

    with zipfile.ZipFile(OUT, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for rel in ENTRIES:
            src = os.path.join(MOD, rel)
            if not os.path.isfile(src):
                print(f"missing: {rel}", file=sys.stderr)
                return 1
            mode = 0o755 if (rel.endswith(".sh") or rel.startswith("bin/")) else 0o644
            st = os.stat(src)
            zi = zipfile.ZipInfo(rel, date_time=(2026, 11, 29, 12, 0, 0))
            zi.compress_type = zipfile.ZIP_DEFLATED
            zi.external_attr = (0o100000 | mode) << 16
            zi.file_size = st.st_size
            with open(src, "rb") as fh:
                zf.writestr(zi, fh.read())

    # Verify the archive the same way an installer would: reopen and test.
    with zipfile.ZipFile(OUT) as zf:
        names = zf.namelist()
        bad = zf.testzip()
        if bad:
            print(f"corrupt entry: {bad}", file=sys.stderr)
            return 1
        for rel in ENTRIES:
            if rel not in names:
                print(f"missing in archive: {rel}", file=sys.stderr)
                return 1
        prop = zf.read("module.prop").decode("utf-8")
    for line in prop.splitlines():
        print("  " + line)
    print(f"packaged {OUT} ({os.path.getsize(OUT)} bytes, {len(ENTRIES)} entries)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
