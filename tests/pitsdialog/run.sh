#!/usr/bin/env bash
# Drives Properties > Pits on the checker's ovals, from scenarios.txt, and checks what
# it leaves (see PitsDialogCheck.java and README.md).
#   run.sh path/to/trackeditor.jar                        check each scenario
#   run.sh path/to/trackeditor.jar --update               write what each should give again
#   run.sh path/to/trackeditor.jar --compare other.jar    compare with another editor's,
#                                                         not with what's written
#   ... --scenarios file                                  another file's scenarios
#   ... --only name                                       one scenario
#   ... --keep folder                                     keep what each gave there
# It needs a screen: without one it says so and passes.
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
shift
here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../.." && pwd)
update=
other=
scenarios=$here/scenarios.txt
only=
keep=
while [ $# -gt 0 ]; do
	case "$1" in
	--update) update=yes ;;
	--compare) other=$(cd "$(dirname "$2")" && pwd)/$(basename "$2"); shift ;;
	--scenarios) scenarios=$(cd "$(dirname "$2")" && pwd)/$(basename "$2"); shift ;;
	--only) only=$2; shift ;;
	--keep) mkdir -p "$2"; keep=$(cd "$2" && pwd); shift ;;
	*) echo "usage: run.sh trackeditor.jar [--update] [--compare other.jar] [--scenarios file] [--only name] [--keep folder]"; exit 2 ;;
	esac
	shift
done
sep=":"
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) sep=";" ;; esac
# a path as java takes it: Windows' own form under Git Bash, which leaves the paths
# in a list joined with ; as they are (/c/Users/..., a path java can't find)
native() {
	if command -v cygpath > /dev/null 2>&1; then cygpath -w "$1"; else echo "$1"; fi
}
# the editor's jar and the libraries next to it
classpath() {
	local cp lib
	cp=$(native "$1")
	for lib in "$(dirname "$1")"/*.jar; do
		[ "$lib" = "$1" ] || cp="$cp$sep$(native "$lib")"
	done
	echo "$cp"
}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/classes" "$work/home" "$work/out" "$work/other"
cp=$(classpath "$jar")
javac -nowarn -encoding UTF-8 -d "$(native "$work/classes")" -cp "$cp" "$(native "$here/PitsDialogCheck.java")" || exit 2
if [ -n "$other" ]; then
	mkdir -p "$work/otherclasses"
	othercp=$(classpath "$other")
	javac -nowarn -encoding UTF-8 -d "$(native "$work/otherclasses")" -cp "$othercp" "$(native "$here/PitsDialogCheck.java")" || exit 2
fi
# one editor's run of a scenario: its classes, the editor's, what it gives, what it should
run() {
	java -Djava.util.prefs.PreferencesFactory='gui.properties.PitsDialogCheck$MemoryFactory' -Duser.home="$(native "$work/home")" \
		-cp "$(native "$1")$sep$2" gui.properties.PitsDialogCheck "$(native "$repo")" "$line" "$(native "$3")" ${4:+"$(native "$4")"} 2>&1 \
		| grep -v "^Picked up "
	return "${PIPESTATUS[0]}"
}
failed=0
count=0
while IFS= read -r line || [ -n "$line" ]; do
	line=${line%$'\r'}
	case "$line" in ''|'#'*) continue ;; esac
	name=${line%%|*}
	[ -n "$only" ] && [ "$name" != "$only" ] && continue
	count=$((count + 1))
	out=$work/out/$name.txt
	if [ -n "$other" ]; then
		run "$work/otherclasses" "$othercp" "$work/other/$name.txt" > "$work/other.log"
		if grep -q "^skipped" "$work/other.log"; then cat "$work/other.log"; exit 0; fi
		result=$(run "$work/classes" "$cp" "$out" "$work/other/$name.txt")
	elif [ -n "$update" ]; then
		result=$(run "$work/classes" "$cp" "$out")
		cp "$out" "$here/expected/$name.txt" 2> /dev/null && result="written $name"
	elif [ -f "$here/expected/$name.txt" ]; then
		result=$(run "$work/classes" "$cp" "$out" "$here/expected/$name.txt")
	else
		run "$work/classes" "$cp" "$out" > /dev/null
		result="FAILED  $name: nothing in expected/ to compare with (--update writes it)"
	fi
	case "$result" in skipped*) echo "$result"; exit 0 ;; esac
	echo "$result"
	case "$result" in ok*|written*) ;; *) failed=$((failed + 1)) ;; esac
	if [ -n "$keep" ]; then
		cp "$out" "$keep/" 2> /dev/null
		[ -n "$other" ] && cp "$work/other/$name.txt" "$keep/$name.other.txt" 2> /dev/null
	fi
done < "$scenarios"
echo
if [ "$failed" -gt 0 ]; then
	echo "$failed of $count failed"
	exit 1
fi
echo "Pits dialog: $count as expected"
