#!/usr/bin/env bash
# Checks the editor's build stamp: the one in the jar's manifest (cmake/stamp.cmake)
# and the one the editor works out when it runs from a class folder, as Eclipse runs
# it (see README.md).
#   run.sh path/to/trackeditor.jar
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
cd "$(dirname "$0")/../.."
# a path as java takes it: Windows' own form under Git Bash
native() {
	if command -v cygpath > /dev/null 2>&1; then cygpath -w "$1"; else echo "$1"; fi
}
failed=0
check() {
	if [ "$1" != ok ]; then
		echo "FAILED: $2"
		[ -n "${3:-}" ] && echo "  $3"
		failed=$((failed + 1))
	fi
}
yes_if() { if eval "$1"; then echo ok; else echo no; fi; }

# the sources the stamp is of, as CMakeLists.txt lists them (set(_JAVA_SRC ...)), sorted
sources() {
	awk '/^[ \t]*set\([ \t]*_JAVA_SRC([ \t\r]|$)/ { f = 1; sub(/.*_JAVA_SRC/, "") }
		f { line = $0; done = index(line, ")"); if (done) line = substr(line, 1, done - 1)
			n = split(line, w, /[ \t\r]+/); for (i = 1; i <= n; i++) if (w[i] != "") print w[i]
			if (done) exit }' CMakeLists.txt | LC_ALL=C sort
}
# their hash, worked out here as cmake/stamp.cmake does: a line a source, its path,
# a space and the SHA-256 of its text with the CR at the end of each line dropped;
# the SHA-256 of the lines, its first 16 hex digits
hash() {
	sources | while read -r f; do
		printf '%s %s\n' "$f" "$(sed 's/\r$//' "$1/$f" | sha256sum | cut -c1-64)"
	done | sha256sum | cut -c1-16
}
expected=$(hash .)
echo "sources: $(sources | wc -l | tr -d ' ') files, hash $expected"

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

# the jar's manifest
mkdir "$tmp/manifest"
(cd "$tmp/manifest" && jar xf "$(native "$jar")" META-INF/MANIFEST.MF)
mf="$tmp/manifest/META-INF/MANIFEST.MF"
value() { tr -d '\r' < "$mf" | sed -n "s/^$1: //p"; }
check "$(yes_if '[ "$(value Build-Sources)" = "$expected" ]')" "the jar's Build-Sources is its sources' hash" \
	"Build-Sources: $(value Build-Sources), the sources' hash: $expected"
check "$(yes_if '[[ "$(value Build-Time)" =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$ ]]')" "the jar's Build-Time is a time" \
	"Build-Time: $(value Build-Time)"
check "$(yes_if '[ -n "$(value Build-Host)" ]')" "the jar has a Build-Host"
commit=$(value Build-Commit)
check "$(yes_if '[[ "$commit" =~ ^[0-9a-f]{12}$ || "$commit" = "not known" ]]')" "the jar's Build-Commit is a commit or not known" \
	"Build-Commit: $commit"
check "$(yes_if '[[ "$(value Build-Changes)" =~ ^[0-9]+$ || "$(value Build-Changes)" = "not known" ]]')" \
	"the jar's Build-Changes is a count or not known" "Build-Changes: $(value Build-Changes)"
head=$(git rev-parse --short=12 HEAD 2> /dev/null || true)
if [ -n "$head" ] && [ "$commit" = "not known" ]; then
	echo "note: the jar doesn't say the commit it was built from; the checkout is at $head"
elif [ -n "$head" ] && [ "$commit" != "$head" ]; then
	echo "note: the jar was built from commit $commit; the checkout is at $head"
fi
out=$(java -jar "$(native "$jar")" --version 2>&1 | grep -v "^Picked up ")
check "$(yes_if '[[ "$out" == *"sources $expected, built "*", jar "* ]]')" "--version says the jar's build stamp" "$out"
echo "$out" | sed -n 's/^Build: /jar: /p'

# a class folder, as Eclipse has it: the classes next to the sources and
# CMakeLists.txt, compiled after the sources were saved, no stamp in its manifest
folder="$tmp/classes"
mkdir "$folder"
sources | while read -r f; do
	mkdir -p "$folder/$(dirname "$f")"
	cp -p "$f" "$folder/$f"
done
cp -p CMakeLists.txt "$folder/"
(cd "$folder" && jar xf "$(native "$jar")")
rm -f "$folder/META-INF/MANIFEST.MF"
find "$folder" -name '*.class' -exec touch {} +
out=$(java -cp "$(native "$folder")" utils.TrackEditor --version 2>&1 | grep -v "^Picked up ")
check "$(yes_if '[[ "$out" == *"sources $expected, compiled "*", classes in "*" (no jar)"* ]]')" \
	"run from a class folder, the editor works out the sources' hash and says it has no jar" "$out"
check "$(yes_if '[[ "$out" != *"saved after"* ]]')" "no source is said to be saved after its class was compiled" "$out"
echo "$out" | sed -n 's/^Build: /class folder: /p'
# a source changed since it was compiled
first=$(sources | head -1)
sleep 1
printf '// changed\n' >> "$folder/$first"
out=$(java -cp "$(native "$folder")" utils.TrackEditor --version 2>&1 | grep -v "^Picked up ")
check "$(yes_if '[[ "$out" == *"sources "* && "$out" != *"sources $expected"* ]]')" "a changed source changes the sources' hash" "$out"
check "$(yes_if '[[ "$out" == *"1 source was saved after its class was compiled"* ]]')" \
	"the source changed after its class was compiled is said to be" "$out"

if [ "$failed" -eq 0 ]; then
	echo "ok"
	exit 0
fi
echo "FAILED $failed"
exit 1
