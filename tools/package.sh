#!/usr/bin/env bash
# Packages the KernelSU/Magisk module as a flashable zip.
#
# The actual packaging lives in tools/zipmod.py. This used to shell out to Java's
# `jar`, whose output (data descriptors, occasional zip64 fields) KernelSU Next's
# minimal zip reader rejects with "could not find eocd". Python's zipfile writes a
# plain archive with the end-of-central-directory record exactly where installers
# look for it, so the work moved there and this script stays as the familiar entry
# point.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"

PY="${PYTHON:-}"
if [ -z "$PY" ]; then
  # `command -v python3` can find the Windows Store stub, which cannot run.
  for c in python3 python "/c/Program Files/Python315/python"; do
    if command -v "$c" >/dev/null 2>&1 && "$c" -c 'import sys' >/dev/null 2>&1; then PY="$c"; break; fi
  done
fi
[ -n "$PY" ] || { echo "No Python found. Set PYTHON=... to a Python 3 binary." >&2; exit 1; }

exec "$PY" "$ROOT/tools/zipmod.py"
