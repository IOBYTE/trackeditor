#!/usr/bin/env bash
# Prints the pits OpenStreetMap has beside a track imported from it (see PitsCheck.java).
#   run.sh path/to/track-folder                     the editor as Eclipse builds it (its classes beside the sources)
#   run.sh path/to/editor path/to/track-folder      the editor: its jar, or a folder of its classes
#   run.sh --fit ...                                fits the pit lane to the outline in memory and checks the
#                                                   track before and after (see LaneFitCheck.java)
# On Windows quote a path with backslashes ("C:\Users\...") or use forward slashes (C:/Users/...).
set -u
here=$(cd "$(dirname "$0")" && pwd)
check=PitsCheck
if [ $# -ge 1 ] && [ "$1" = "--fit" ]; then
	check=LaneFitCheck
	shift
fi
if [ $# -eq 1 ]; then
	editor=$(cd "$here/../.." && pwd)
	track=$1
elif [ $# -eq 2 ]; then
	editor=$1
	track=$2
else
	echo "usage: run.sh [--fit] [path/to/editor-jar-or-classes] path/to/track-folder" >&2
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
	if [ ! -f "$base/utils/geo/OsmPits.class" ]; then
		echo "no utils/geo/OsmPits.class in $base: build the editor in Eclipse first (or give its jar)" >&2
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
javac -nowarn -encoding UTF-8 -d "$(native "$classes")" -cp "$cp" "$(native "$here/$check.java")" || exit 2
java -Djava.awt.headless=true -cp "$(native "$classes")$sep$cp" utils.geo.$check "$(native "$track")" 2>&1 | grep -v "^Picked up "
exit "${PIPESTATUS[0]}"
