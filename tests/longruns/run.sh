#!/usr/bin/env bash
# Checks that the zipper gives up on two parts of a track beside each other for a
# long way with no barrier between them (see LongRunCheck.java and README.md).
#   run.sh path/to/trackeditor.jar path/to/long/track.xml path/to/short/track.xml
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
long=$2
short=$3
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
javac -nowarn -encoding UTF-8 -d "$(native "$classes")" -cp "$cp" "$(native "$here/LongRunCheck.java")" || exit 2
java -cp "$(native "$classes")$sep$cp" utils.circuit.LongRunCheck "$(native "$long")" "$(native "$short")" 2>&1 | grep -v "^Picked up "
exit "${PIPESTATUS[0]}"
