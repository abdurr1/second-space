#!/usr/bin/env bash
# Builds the release downloads and their checksums:
#
#   dist/SecondSpace-v<version>.apk            companion app
#   dist/secondspace-v<version>.zip            KernelSU module
#   dist/secondspace-v<version>-source.zip     source only (no APK, no module zip)
#   dist/SHA256SUMS
#
# The source archive comes from `git archive`, so it contains exactly the
# committed files minus everything marked export-ignore (dist/) -- never the
# local SDK, AVD, caches, screenshots or signing material. The APK and the
# module zip stay separate downloads, as they should: a source archive is not a
# release binary.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

PY="${PYTHON:-}"
if [ -z "$PY" ]; then
  # `command -v python3` can find the Windows Store stub, which exists but cannot
  # run; check that the candidate actually starts before using it.
  for c in python3 python "/c/Program Files/Python315/python"; do
    if command -v "$c" >/dev/null 2>&1 && "$c" -c 'import sys' >/dev/null 2>&1; then PY="$c"; break; fi
  done
fi
[ -n "$PY" ] || { echo "No Python found. Set PYTHON=..." >&2; exit 1; }

VERSION=$(sed -n 's/^version=v\{0,1\}//p' module/module.prop | head -1)
[ -n "$VERSION" ] || { echo "module.prop has no version=" >&2; exit 1; }

APK="dist/SecondSpace-v$VERSION.apk"
ZIP="dist/secondspace-v$VERSION.zip"
SRC="dist/secondspace-v$VERSION-source.zip"

[ -f "$APK" ] || { echo "missing $APK (run tools/build.sh)" >&2; exit 1; }
[ -f "$ZIP" ] || { echo "missing $ZIP (run tools/zipmod.py)" >&2; exit 1; }

if [ -n "$(git status --porcelain)" ]; then
  echo "warning: the working tree is dirty; the source archive comes from HEAD" >&2
fi

echo "== source archive (git archive, export-ignore aware) =="
rm -f "$SRC"
git archive --format=zip --prefix="secondspace-v$VERSION/" -o "$SRC" HEAD

echo "== checking the source archive =="
"$PY" - "$SRC" "$VERSION" <<'PY'
import sys, zipfile

path, version = sys.argv[1], sys.argv[2]
prefix = f"secondspace-v{version}/"
required = [
    "README.md", "LICENSE", "Makefile", "CHANGELOG.md", "SECURITY.md",
    "hook/AndroidManifest.xml",
    "hook/src/com/secondspace/hook/Hook.java",
    "hook/src/com/secondspace/hook/Config.java",
    "hook/src/com/secondspace/hook/MainActivity.java",
    "hook/assets/xposed_init",
    "module/module.prop", "module/service.sh", "module/uninstall.sh",
    "module/bin/ssd", "module/bin/ssctl",
    "module/META-INF/com/google/android/update-binary",
    "docs/ARCHITECTURE.md", "docs/TROUBLESHOOTING.md",
    "tools/build.sh", "tools/zipmod.py", "tools/release.sh",
]
forbidden_suffix = (".jks", ".keystore", ".apk", ".idsig", ".class", ".dex", ".pyc")
forbidden_parts = ("tools/sdk/", "tools/avd/", "tools/cache/", "build/", "dist/")
with zipfile.ZipFile(path) as zf:
    names = [n for n in zf.namelist() if not n.endswith("/")]
    bad = zf.testzip()
    if bad:
        sys.exit(f"corrupt entry in source archive: {bad}")
    rel = [n[len(prefix):] for n in names if n.startswith(prefix)]
    if len(rel) != len(names):
        sys.exit("source archive contains entries outside the prefix")
    missing = [r for r in required if r not in rel]
    leaked = [r for r in rel if r.endswith(forbidden_suffix) or r.startswith(forbidden_parts)]
    if missing:
        sys.exit("source archive is missing: " + ", ".join(missing))
    if leaked:
        sys.exit("source archive contains files that must not ship: " + ", ".join(leaked))
    if any(r == "hook/signing.properties" for r in rel):
        sys.exit("source archive contains signing.properties")
    print(f"  {len(rel)} files, no signing material, no build output")
PY

echo "== checksums =="
rm -f dist/SHA256SUMS
( cd dist && sha256sum "$(basename "$APK")" "$(basename "$ZIP")" "$(basename "$SRC")" > SHA256SUMS )
cat dist/SHA256SUMS
