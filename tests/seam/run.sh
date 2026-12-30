#!/usr/bin/env bash
# Runs the hairpin zippers on a track as the import does and checks their seams
# (see SeamCheck.java and README.md).
#   run.sh path/to/trackeditor.jar path/to/track-folder             check it
#   run.sh path/to/trackeditor.jar path/to/track-folder --update    write its expected warnings again
#   run.sh path/to/trackeditor.jar path/to/track-folder --settled   and check the zippers need nothing
#                                                                   (a track an import saved)
#   run.sh path/to/trackeditor.jar path/to/track-folder --trace     and print what the zippers did
#   run.sh path/to/trackeditor.jar path/to/track-folder --dump dir  and write each hairpin's sides there
# A track with no expected/<track folder>.txt has its warnings not compared.
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
track=$(cd "$2" && pwd)
shift 2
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
javac -nowarn -encoding UTF-8 -d "$(native "$classes")" -cp "$cp" "$(native "$here/SeamCheck.java")" || exit 2
expected="$here/expected/$(basename "$track").txt"
case " $* " in
*" --update "*) expected=$(native "$expected") ;;
*) if [ -f "$expected" ]; then expected=$(native "$expected"); else expected=-; fi ;;
esac
# (a folder to dump to as java takes it)
options=()
while [ $# -gt 0 ]; do
	if [ "$1" = "--dump" ] && [ $# -gt 1 ]; then
		mkdir -p "$2"
		options+=(--dump "$(native "$(cd "$2" && pwd)")")
		shift
	else
		options+=("$1")
	fi
	shift
done
java -cp "$(native "$classes")$sep$cp" utils.circuit.SeamCheck "$(native "$track")" "$expected" ${options[@]+"${options[@]}"} 2>&1 | grep -v "^Picked up "
exit "${PIPESTATUS[0]}"
