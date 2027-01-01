#!/usr/bin/env bash
# Runs on the editor's jar the tests that need nothing outside the repository but
# the checker's test cases (tests/check/run.sh runs those): build_release.sh runs
# them after the checker, and so does CI. Each folder's README.md says what it
# checks; overpass and web start stand-in servers on this computer and take a
# minute or two, as the pits dialog's does. Stops at the first test that fails;
# Ctrl+C stops it all.
#   tests/run_tests.sh path/to/trackeditor.jar
set -e
# the jar as a full path: the tests run from the repository's folder
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
cd "$(dirname "$0")/.."
trap 'echo; echo "stopped"; exit 130' INT TERM HUP

bash tests/undo/run.sh "$jar" tests/check/cases/baseline/oval
bash tests/background/run.sh "$jar"
bash tests/elevation/run.sh "$jar"
bash tests/heights/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
bash tests/reliefs/run.sh "$jar"
bash tests/splines/run.sh "$jar"
bash tests/loops/run.sh "$jar"
bash tests/spirals/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
bash tests/hairpins/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
bash tests/widths/run.sh "$jar"
bash tests/fitter/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
bash tests/reports/run.sh "$jar" tests/check/cases/side-crack-csr/oval/oval.xml
bash tests/stamp/run.sh "$jar"
bash tests/projects/run.sh "$jar"
bash tests/featuresimport/run.sh "$jar"
bash tests/elevationmap/run.sh "$jar"
bash tests/exportoffer/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
bash tests/exportall/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
bash tests/imagesection/run.sh "$jar"
bash tests/pitssection/run.sh "$jar"
bash tests/pitlengths/run.sh "$jar"
bash tests/pitinputs/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
bash tests/tightturns/run.sh "$jar"
bash tests/pitdrive/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
bash tests/gamekeys/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
bash tests/shape/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
bash tests/joints/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
bash tests/cuts/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
bash tests/zippedfit/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
bash tests/longruns/run.sh "$jar" tests/check/cases/barriers-missing-csr/oval/oval.xml tests/check/cases/barriers-missing-short-csr/oval/oval.xml
bash tests/zipflaws/run.sh "$jar" tests/check/cases/barriers-missing-short-csr/oval/oval.xml
bash tests/nose/run.sh "$jar"
bash tests/mouth/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
bash tests/bends/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
bash tests/dgtlogin/run.sh "$jar"
# the import dialog needs a screen: on Linux with none (CI), a virtual one when
# there's xvfb-run; with neither, the test says so and passes
if [ "$(uname -s)" = "Linux" ] && [ -z "${DISPLAY:-}" ] && command -v xvfb-run > /dev/null 2>&1; then
	xvfb-run -a bash tests/osmimport/run.sh "$jar"
else
	bash tests/osmimport/run.sh "$jar"
fi
# and the pits dialog
if [ "$(uname -s)" = "Linux" ] && [ -z "${DISPLAY:-}" ] && command -v xvfb-run > /dev/null 2>&1; then
	xvfb-run -a bash tests/pitsdialog/run.sh "$jar"
else
	bash tests/pitsdialog/run.sh "$jar"
fi
# and the 2D view's info on OpenStreetMap's markings
if [ "$(uname -s)" = "Linux" ] && [ -z "${DISPLAY:-}" ] && command -v xvfb-run > /dev/null 2>&1; then
	xvfb-run -a bash tests/markinginfo/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
else
	bash tests/markinginfo/run.sh "$jar" tests/check/cases/clean-csr/oval/oval.xml
fi
bash tests/overpass/run.sh "$jar"
bash tests/web/run.sh "$jar"
