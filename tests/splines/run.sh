#!/usr/bin/env bash
# Checks the import's smoothing splines (see SplineCheck.java and README.md).
#   run.sh path/to/trackeditor.jar [tolerance [path/to/track-folder]]
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
tolerance=${2:-0.2}
track=${3:-}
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
javac -nowarn -encoding UTF-8 -d "$classes" -cp "$cp" "$here/SplineCheck.java" || exit 2
java -cp "$classes$sep$cp" utils.SplineCheck "$tolerance" ${track:+"$track"} 2>&1 | grep -v "^Picked up "
exit "${PIPESTATUS[0]}"
