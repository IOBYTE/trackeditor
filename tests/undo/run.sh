#!/usr/bin/env bash
# Undoes and redoes the edits whose undo went wrong before, on a track in memory (see UndoCheck.java and README.md).
#   run.sh path/to/track-folder                     the editor as Eclipse builds it (its classes beside the sources)
#   run.sh path/to/editor path/to/track-folder      the editor: its jar, or a folder of its classes
# On Windows quote a path with backslashes ("C:\Users\...") or use forward slashes (C:/Users/...).
set -u
here=$(cd "$(dirname "$0")" && pwd)
if [ $# -eq 1 ]; then
	editor=$(cd "$here/../.." && pwd)
	track=$1
elif [ $# -eq 2 ]; then
	editor=$1
	track=$2
else
	echo "usage: run.sh [path/to/editor-jar-or-classes] path/to/track-folder" >&2
	exit 2
fi
if [ ! -d "$track" ]; then
	echo "no track folder $track (on Windows, quote a path with backslashes or use forward slashes)" >&2
	exit 2
fi
track=$(cd "$track" && pwd)
sep=":"
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) sep=";" ;; esac
# a path as java takes it (Windows' own form under MSYS)
native() {
	if command -v cygpath > /dev/null 2>&1; then cygpath -w "$1"; else echo "$1"; fi
}
# the editor: a folder of its classes (Eclipse's output is the sources' folder) and the
# libraries in it, or a jar and the libraries beside it
if [ -d "$editor" ]; then
	base=$(cd "$editor" && pwd)
	if [ ! -f "$base/utils/undo/Undo.class" ]; then
		echo "no utils/undo/Undo.class in $base: build the editor in Eclipse first (or give its jar)" >&2
		exit 2
	fi
	cp=$(native "$base")
	libs=$base
	skip=$base/trackeditor.jar
else
	skip=$(cd "$(dirname "$editor")" && pwd)/$(basename "$editor")
	cp=$(native "$skip")
	libs=$(dirname "$skip")
fi
for lib in "$libs"/*.jar; do
	[ "$lib" = "$skip" ] || cp="$cp$sep$(native "$lib")"
done
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
javac -nowarn -encoding UTF-8 -d "$(native "$classes")" -cp "$cp" "$(native "$here/UndoCheck.java")" || exit 2
# (each undo step prints its segments' links when they don't check out: not this test's output)
java -Djava.awt.headless=true -cp "$(native "$classes")$sep$cp" utils.circuit.UndoCheck "$(native "$track")" 2>&1 \
	| grep -v "^Picked up " | grep -v "^Undo[A-Za-z]*\(\.undo\|\.redo\)\?$"
exit "${PIPESTATUS[0]}"
