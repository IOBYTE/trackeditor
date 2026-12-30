#!/usr/bin/env bash
# Imports a track project again from its source folder, as its import.txt has it, into
# a folder of its own, then runs the zippers on the track that import saved: they must
# need nothing, the first time round (see SeamCheck.java and README.md).
#   settled.sh path/to/trackeditor.jar path/to/project-folder [path/to/import.txt]
# The project's own import.txt, or the one given (its project folder replaced), say how
# it's imported. The project's own files aren't changed.
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
project=$(cd "$2" && pwd)
here=$(cd "$(dirname "$0")" && pwd)
native() {
	if command -v cygpath > /dev/null 2>&1; then cygpath -w "$1"; else echo "$1"; fi
}
name=$(basename "$project")
commands=${3:-$project/import.txt}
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
(cd "$work" && java -Djava.awt.headless=true -jar "$(native "$jar")" import import.txt) > "$work/import.log" 2>&1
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
bash "$here/run.sh" "$jar" "$work/$name" --settled
