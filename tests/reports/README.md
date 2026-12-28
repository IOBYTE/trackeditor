# Reports

Checks how a step's report finds what the step changed in what Check finds
(`Reports.changes`, the features import's "New since the import" and "Gone since
the import"), on Check's messages before and after made up here, each about a
segment at a place or about none.

    tests/reports/run.sh trackeditor.jar

It fails when:

- a message that reads the same, about the same place, isn't the same one;
- one that differs only in its numbers (its segment renumbered after a split, a
  distance), about a segment split from the one before, isn't the same one;
- one that differs only in its numbers but is about another corner (the problem
  moved) is the same one, not new there and gone from the other: before the
  messages' places were compared, it was;
- one about no segment that differs only in its numbers isn't the same one.
