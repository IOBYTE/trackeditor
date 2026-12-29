#!/usr/bin/env bash
# Checks how a step's report finds what the step changed in what Check finds, and
# what the reports' headings say of their run and the editor's build (see
# ReportsCheck.java and README.md).
#   run.sh path/to/trackeditor.jar [path/to/track.xml]
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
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
javac -nowarn -encoding UTF-8 -d "$(native "$classes")" -cp "$cp" "$(native "$here/ReportsCheck.java")" || exit 2
java -Djava.awt.headless=true -cp "$(native "$classes")$sep$cp" utils.ReportsCheck ${2:+"$(native "$2")"} 2>&1 | grep -v "^Picked up "
exit "${PIPESTATUS[0]}"
