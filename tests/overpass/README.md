# Overpass retries check

`OverpassCheck` checks, offline, how Download raceways and Download features try
again when Overpass doesn't answer, against servers on this computer standing in for
Overpass's:

- servers that fail the first few requests (busy) answer later: the download goes
  round all the servers again (up to three rounds, waiting 10 s then 20 s between)
  and gets the answer;
- a query every server refuses (HTTP 400) isn't asked again;
- servers that never answer are given up on after every round, saying what each said.

The check fails when any of these doesn't hold.

    tests/overpass/run.sh path/to/trackeditor.jar

It takes about half a minute (the tries' own waits), prints a line for each check
(`ok` or `FAILED`), then `ok` or `FAILED n`, and exits 0 when everything passes.
