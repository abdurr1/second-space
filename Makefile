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

clean:
	rm -rf build dist/*.idsig
