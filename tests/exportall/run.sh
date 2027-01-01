#!/usr/bin/env bash
# Checks making a track's 3D files without a window, with stand-ins for trackgen and accc
# (see ExportAllCheck.java and README.md).
#   run.sh path/to/trackeditor.jar path/to/a/track.xml
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
here=$(cd "$(dirname "$0")" && pwd)
# the editor's jar and the libraries next to it
track=$(cd "$(dirname "$2")" && pwd)/$(basename "$2")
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
javac -nowarn -encoding UTF-8 -d "$(native "$classes")" -cp "$cp" "$(native "$here/ExportAllCheck.java")" || exit 2
java -Djava.awt.headless=true -cp "$(native "$classes")$sep$cp" utils.ExportAllCheck "$(native "$track")" 2>&1 | grep -v "^Picked up "
exit "${PIPESTATUS[0]}"
