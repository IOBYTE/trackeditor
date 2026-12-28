#!/usr/bin/env bash
# Runs the track checker on each case and compares its output and exit code with
# what is expected.
#   run.sh path/to/trackeditor.jar            run the cases
#   run.sh path/to/trackeditor.jar --update   write the expected output again
# Each case is a folder in cases: args.txt has the checker's options and tracks,
# expected.txt its output and exit code. gen.py writes the cases' tracks.
#
# A case that runs longer than CASE_TIMEOUT seconds (300 unless set) is stopped
# and fails. Ctrl+C, or closing the window, stops the case that's running (and
# the trackgen it started) and the script with it, rather than leaving them running.
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
update=${2:-}
limit=${CASE_TIMEOUT:-300}
cd "$(dirname "$0")/cases" || exit 2

# the case running: stopped with the script
running=
stop()
{
	if [ -n "$running" ]; then
		kill -TERM "$running" 2>/dev/null
		sleep 1
		kill -KILL "$running" 2>/dev/null
	fi
	echo
	echo "stopped"
	exit 130
}
trap stop INT TERM HUP

failed=0
for dir in */; do
	name=${dir%/}
	# args.txt: the checker's options and tracks for the case, on one line
	read -r -a args < "$name/args.txt"
	# in the background, so Ctrl+C is handled at once: timeout passes a stop on to
	# the checker, and stops it (and what it runs) itself after the time limit
	if command -v timeout > /dev/null; then
		(cd "$name" && exec timeout -k 10 "$limit" java -jar "$jar" check --no-prefs "${args[@]}") > "$name/raw.txt" 2>&1 &
	else
		(cd "$name" && exec java -jar "$jar" check --no-prefs "${args[@]}") > "$name/raw.txt" 2>&1 &
	fi
	running=$!
	wait "$running"
	code=$?
	running=
	{ tr -d "\r" < "$name/raw.txt" | grep -v "^Picked up "; echo "exit $code"; } > "$name/actual.txt"
	rm -f "$name/raw.txt"
	if [ "$code" = 124 ] || [ "$code" = 137 ]; then
		echo "TIMEOUT $name (over $limit s)"
		failed=1
		continue
	fi
	if [ "$update" = "--update" ]; then
		cp "$name/actual.txt" "$name/expected.txt"
		echo "updated $name"
	elif diff -u <(tr -d '\r' < "$name/expected.txt") "$name/actual.txt"; then
		echo "ok      $name"
	else
		echo "FAILED  $name"
		failed=1
	fi
done
exit $failed
