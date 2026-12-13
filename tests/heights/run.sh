#!/usr/bin/env bash
# Checks the heights' smoothing spline and the fit's heights (see HeightCheck.java and README.md).
#   run.sh path/to/trackeditor.jar path/to/any/track.xml
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
track=$2
here=$(cd "$(dirname "$0")" && pwd)
# the editor's jar and the libraries next to it
sep=":"
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) sep=";" ;; esac
cp="$jar"
for lib in "$(dirname "$jar")"/*.jar; do
	[ "$lib" = "$jar" ] || cp="$cp$sep$lib"
done
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
javac -nowarn -encoding UTF-8 -d "$classes" -cp "$cp" "$here/HeightCheck.java" || exit 2
java -cp "$classes$sep$cp" utils.HeightCheck "$track" "$here/algarve_edge_heights.csv" 2>&1 | grep -v "^Picked up "
exit "${PIPESTATUS[0]}"
