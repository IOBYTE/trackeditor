#!/usr/bin/env bash
# Builds the jar from scratch, then runs on it the checker's test cases, the undo
# tests and the other tests that need nothing outside the repository (each folder's
# README.md says what it checks; overpass and web start stand-in servers on this
# computer and take a minute or two). Stops at the first step that fails; Ctrl+C
# stops it all (see tests/check/run.sh). The jar's build stamp (cmake/stamp.cmake:
# its sources, commit and changed files) is shown once it's built and again at the
# end, so what passed can be told from another build.
#   build_release.sh             build, then test
#   build_release.sh --no-test   build only
set -euo pipefail
test=yes
for arg in "$@"; do
	case "$arg" in
	--no-test) test= ;;
	*) echo "usage: build_release.sh [--no-test]"; exit 2 ;;
	esac
done
cd "$(dirname "$0")"
trap 'echo; echo "stopped"; exit 130' INT TERM HUP

rm -rf build
# (a build that fails leaves no jar from before to be tested)
rm -f trackeditor.jar
mkdir build
cd build
cmake ..
cmake --build .
cd ..
java -jar trackeditor.jar --version
if [ -z "$test" ]; then
	echo
	echo "Built, not tested (--no-test)"
	exit 0
fi
bash tests/check/run.sh trackeditor.jar
# the undo tests and the others (the list is in tests/run_tests.sh, which CI runs too)
bash tests/run_tests.sh trackeditor.jar
echo
echo "All passed:"
java -jar trackeditor.jar --version
