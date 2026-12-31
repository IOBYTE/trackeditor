#!/usr/bin/env bash
# Checks which ways the import's lap is built from when nothing says which, and when a
# layout's relation leaves a piece of its lap out, on ways made up here (see
# LoopCheck.java, LayoutGapCheck.java, OneWayCheck.java, LeaveOutCheck.java,
# RoundWayCheck.java and README.md).
#   run.sh path/to/trackeditor.jar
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
javac -nowarn -encoding UTF-8 -d "$(native "$classes")" -cp "$cp" "$(native "$here/LoopCheck.java")" "$(native "$here/LayoutGapCheck.java")" "$(native "$here/PitLaneAreaCheck.java")" "$(native "$here/OneWayCheck.java")" "$(native "$here/LeaveOutCheck.java")" "$(native "$here/RoundWayCheck.java")" || exit 2
java -Djava.awt.headless=true -cp "$(native "$classes")$sep$cp" utils.LoopCheck 2>&1 | grep -v "^Picked up "
status=${PIPESTATUS[0]}
java -Djava.awt.headless=true -cp "$(native "$classes")$sep$cp" utils.LayoutGapCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
java -Djava.awt.headless=true -cp "$(native "$classes")$sep$cp" utils.PitLaneAreaCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
java -Djava.awt.headless=true -cp "$(native "$classes")$sep$cp" utils.OneWayCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
java -Djava.awt.headless=true -cp "$(native "$classes")$sep$cp" utils.LeaveOutCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
java -Djava.awt.headless=true -cp "$(native "$classes")$sep$cp" utils.RoundWayCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
exit "$status"
