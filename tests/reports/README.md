# Reports

Checks how a step's report finds what the step changed in what Check finds
(`Reports.changes`, the features import's "New since the import" and "Gone since
the import"), on Check's messages before and after made up here, each about a
segment at a place or about none.

    tests/reports/run.sh trackeditor.jar [track.xml]

It fails when:

- a message that reads the same, about the same place, isn't the same one;
- one that differs only in its numbers (its segment renumbered after a split, a
  distance), about a segment split from the one before, isn't the same one;
- one that differs only in its numbers but is about another corner (the problem
  moved) is the same one, not new there and gone from the other: before the
  messages' places were compared, it was;
- one about no segment that differs only in its numbers isn't the same one.

It also saves a few reports in a folder of its own, to check their headings, and
fails when:

- the reports of one run of the chain (`Reports.beginChain`, as the import command
  and the editor's Import start one) don't say the same `Run:` line, with its ID,
  when it started and the step it started with;
- a step after the run, or two steps by themselves, don't each say a run of their
  own;
- ending a run that another has replaced ends the other;
- the `Editor:` line doesn't say the editor's build stamp (`EditorJar.editor`);
- the `Input data:` line doesn't say how many files the track's source folder has
  and their hash together, or the report doesn't list each with its size, when it
  was written and the start of its SHA-256;
- the track's file an import replaces isn't kept in the track's `replaced` folder
  (in a folder named for when its run started), or isn't said with what it was.

Given a track, it has Check find what it finds there (CSR, experimental), and fails
when a message has no short, fixed tag for its kind (a few lower-case words joined by
hyphens: `crack`, `side-overlap`, `radius-missing`...), isn't in one of the checks'
groups (`cracks`, `overlaps`, `seam-steps`...), the report's list doesn't show it
with its tag, or the figures don't count it by it.
