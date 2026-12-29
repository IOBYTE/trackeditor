#!/usr/bin/env bash
# Checks that splitting segments off the ground leaves a hairpin's zipped sides
# as their side heights made them (see ZippedFitCheck.java and README.md).
#   run.sh path/to/trackeditor.jar path/to/a/version-4/track.xml
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
track=$2
here=$(cd "$(dirname "$0")" && pwd)
# the editor's jar and the libraries next to it
sep=":"
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) sep=";" ;; esac
# a path as java takes it: Windows' own form under Git Bash, which leaves the paths
# in a list joined with ; as they are (/c/Users/..., a path java can't find)
native() {
	if command -v cygpath > /dev/null 2>&1; then cygpath -w "$1"; else echo "$1"; fi
}
cp=$(native "$jar")
for lib in "$(dirname "$jar")"/*.jar; do
	[ "$lib" = "$jar" ] || cp="$cp$sep$(native "$lib")"
done
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
javac -nowarn -encoding UTF-8 -d "$(native "$classes")" -cp "$cp" "$(native "$here/ZippedFitCheck.java")" || exit 2
java -Djava.awt.headless=true -cp "$(native "$classes")$sep$cp" utils.circuit.ZippedFitCheck "$(native "$track")" 2>&1 | grep -v "^Picked up "
exit "${PIPESTATUS[0]}"
