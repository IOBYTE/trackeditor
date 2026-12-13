#!/usr/bin/env bash
# Checks how the Overpass downloads try again, offline (see OverpassCheck.java and README.md).
#   run.sh path/to/trackeditor.jar
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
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
javac -nowarn -encoding UTF-8 -d "$classes" -cp "$cp" "$here/OverpassCheck.java" || exit 2
java -cp "$classes$sep$cp" utils.geo.OverpassCheck 2>&1 | grep -v "^Picked up "
exit "${PIPESTATUS[0]}"
