# Convenience wrappers. Everything here also works as a plain bash/python command.
# Requires Git Bash (or any POSIX shell) on Windows.

PY ?= python3

.PHONY: all apk zip check clean

all: apk zip

apk:
	bash tools/build.sh

zip:
	$(PY) tools/zipmod.py

# Same checks the CI job runs.
check:
	@set -e; for f in tools/*.sh module/*.sh module/bin/*; do \
	  bash -n "$$f" && echo "ok  $$f"; \
	done
	@$(PY) -m py_compile tools/zipmod.py && echo "ok  tools/zipmod.py"
	@mod=$$(sed -n 's/^version=v\{0,1\}//p' module/module.prop | head -1); \
	 hook=$$(sed -n 's/.*VERSION *= *"\([^"]*\)".*/\1/p' hook/src/com/secondspace/hook/Hook.java | head -1); \
	 apk=$$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' hook/AndroidManifest.xml | head -1); \
	 if [ "$$mod" != "$$hook" ] || [ "$$mod" != "$$apk" ]; then \
	   echo "version mismatch: module.prop=$$mod Hook=$$hook manifest=$$apk" >&2; exit 1; \
	 fi; \
	 echo "ok  versions agree on $$mod"

clean:
	rm -rf build dist/*.idsig
