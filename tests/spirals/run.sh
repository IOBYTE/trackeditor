#!/usr/bin/env bash
# Checks the import's spirals on a track (see SpiralCheck.java and README.md).
#   run.sh path/to/trackeditor.jar path/to/track.xml [tolerance]
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
track=$2
tolerance=${3:-0.5}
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
javac -nowarn -encoding UTF-8 -d "$classes" -cp "$cp" "$here/SpiralCheck.java" || exit 2
java -cp "$classes$sep$cp" utils.SpiralCheck "$track" "$tolerance" 2>&1 | grep -v "^Picked up "
exit "${PIPESTATUS[0]}"
