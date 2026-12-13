#!/usr/bin/env bash
# Runs the hairpin zippers on a track as the import does and checks their seams
# (see SeamCheck.java and README.md).
#   run.sh path/to/trackeditor.jar path/to/track-folder            check it
#   run.sh path/to/trackeditor.jar path/to/track-folder --update   write its expected warnings again
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
track=$(cd "$2" && pwd)
update=${3:-}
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
javac -nowarn -encoding UTF-8 -d "$classes" -cp "$cp" "$here/SeamCheck.java" || exit 2
expected="$here/expected/$(basename "$track").txt"
java -cp "$classes$sep$cp" utils.circuit.SeamCheck "$track" "$expected" $update 2>&1 | grep -v "^Picked up "
exit "${PIPESTATUS[0]}"
