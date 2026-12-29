#!/usr/bin/env bash
# Checks the editor's downloads (utils.geo.Web, and the classes that use it) against an HTTP
# server of their own on this computer: no internet needed (see WebCheck.java, WebUsersCheck.java,
# ImageryPiecesCheck.java, ImagerySourcesCheck.java).
#   run.sh                     the editor as Eclipse builds it (its classes beside the sources)
#   run.sh path/to/editor      the editor: its jar, or a folder of its classes
# Exit codes: 0 all ok, 1 a check failed, 2 it couldn't run.
# On Windows quote a path with backslashes ("C:\Users\...") or use forward slashes (C:/Users/...).
set -u
here=$(cd "$(dirname "$0")" && pwd)
if [ $# -eq 0 ]; then
	editor=$(cd "$here/../.." && pwd)
elif [ $# -eq 1 ]; then
	editor=$1
else
	echo "usage: run.sh [path/to/editor-jar-or-classes]" >&2
	exit 2
fi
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
	if [ ! -f "$base/utils/geo/Web.class" ]; then
		echo "no utils/geo/Web.class in $base: build the editor in Eclipse first (or give its jar)" >&2
		exit 2
	fi
	cp=$(native "$base")
	libs=$base
	skip=$base/trackeditor.jar
elif [ -f "$editor" ]; then
	skip=$(cd "$(dirname "$editor")" && pwd)/$(basename "$editor")
	cp=$(native "$skip")
	libs=$(dirname "$skip")
else
	echo "no editor at $editor" >&2
	exit 2
fi
for lib in "$libs"/*.jar; do
	[ "$lib" = "$skip" ] || cp="$cp$sep$(native "$lib")"
done
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
javac -nowarn -encoding UTF-8 -d "$(native "$classes")" -cp "$cp" "$(native "$here/WebCheck.java")" "$(native "$here/WebUsersCheck.java")" \
	"$(native "$here/ImageryPiecesCheck.java")" "$(native "$here/ImagerySourcesCheck.java")" || exit 2
worst=0
for check in WebCheck WebUsersCheck ImageryPiecesCheck ImagerySourcesCheck; do
	echo "== $check"
	java -Djava.awt.headless=true -cp "$(native "$classes")$sep$cp" utils.geo.$check 2>&1 | grep -v "^Picked up "
	status=${PIPESTATUS[0]}
	[ "$status" -gt "$worst" ] && worst=$status
done
exit "$worst"
