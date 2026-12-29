#!/usr/bin/env bash
# Checks the import command's DGT sign-in and its asking for an image source's key (see
# DgtLoginCheck.java, KeyLoginCheck.java and README.md).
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
javac -nowarn -encoding UTF-8 -d "$(native "$classes")" -cp "$cp" "$(native "$here/DgtLoginCheck.java")" "$(native "$here/KeyLoginCheck.java")" \
	|| exit 2
worst=0
for check in DgtLoginCheck KeyLoginCheck; do
	java -Djava.awt.headless=true -cp "$(native "$classes")$sep$cp" utils.$check 2>&1 | grep -v "^Picked up "
	status=${PIPESTATUS[0]}
	[ "$status" -gt "$worst" ] && worst=$status
done
exit "$worst"
