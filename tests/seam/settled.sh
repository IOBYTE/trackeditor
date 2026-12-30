#!/usr/bin/env bash
# Imports a track project again from its source folder, as its import.txt has it, into
# a folder of its own, then runs the zippers on the track that import saved: they must
# need nothing, the first time round (see SeamCheck.java and README.md).
#   settled.sh path/to/trackeditor.jar path/to/project-folder [path/to/import.txt] [--trace] [--dump folder]
# The project's own import.txt, or the one given (its project folder replaced), say how
# it's imported. The project's own files aren't changed. --trace prints what the
# zippers did, each round of the import and then of the check; --dump writes each
# hairpin's sides to the folder (see run.sh).
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
project=$(cd "$2" && pwd)
shift 2
here=$(cd "$(dirname "$0")" && pwd)
native() {
	if command -v cygpath > /dev/null 2>&1; then cygpath -w "$1"; else echo "$1"; fi
}
name=$(basename "$project")
commands=$project/import.txt
trace=
check=()
while [ $# -gt 0 ]; do
	case "$1" in
	--trace) trace=yes; check+=(--trace) ;;
	--dump) mkdir -p "$2" && check+=(--dump "$(cd "$2" && pwd)"); shift ;;
	*) commands=$1 ;;
	esac
	shift
done
if [ ! -f "$commands" ] || [ ! -d "$project/source" ]; then
	echo "no $commands, or $project has no source folder"
	exit 2
fi
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/$name"
cp -r "$project/source" "$work/$name/"
folder=$(native "$work/$name")
# (the folder's path as it is: a Windows one's backslashes not sed's escapes)
awk -v folder="$folder" '/^project folder *=/ { print "project folder = " folder; next } { print }' "$commands" > "$work/import.txt"
echo "importing $name again (its source folder, as import.txt has it)..."
traced=()
[ -n "$trace" ] && traced=("-Dtrackeditor.zipperTrace=$(native "$work/zipper trace.txt")")
(cd "$work" && java -Djava.awt.headless=true ${traced[@]+"${traced[@]}"} -jar "$(native "$jar")" import import.txt) > "$work/import.log" 2>&1
status=$?
if [ ! -f "$work/$name/$name.xml" ]; then
	grep -v "^Picked up " "$work/import.log" | tail -20
	echo "the import failed"
	exit 2
fi
# (one with warnings ends with an exit code too: the track's still written)
[ $status -eq 0 ] || echo "the import ended with exit code $status (its warnings are in its reports)"
# (what its zippers did, from its features report)
grep -h "hairpins zipped\|isn't zipped\|is left out\|weren't made" "$work/$name/reports/"*"features import.txt" 2>/dev/null | sed 's/^ *//'
if [ -n "$trace" ] && [ -f "$work/zipper trace.txt" ]; then
	echo "what the import's zippers did:"
	sed 's/^/  /' "$work/zipper trace.txt"
fi
bash "$here/run.sh" "$jar" "$work/$name" --settled ${check[@]+"${check[@]}"}
