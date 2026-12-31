# What's wrong with a finished zipper

`ZipFlawsCheck` checks that the features import finds the zipped hairpins (CSR,
experimental) whose sides overlap or leave a hole between them
(`Zipper.findFlaws`). The zipper counts a hairpin as zipped once its segments need no
more splitting; that doesn't make its sides right, and what the import does to the
sides after it can spoil them. The import looks at each one when it has done
everything else, and its report says which aren't right, by how much, and where.

It fails when:

- two legs' sides that meet, or meet but for a hairline, have a flaw found;
- one leg's sides over the other's aren't found, or their area is off;
- a hole closed by the sides, or by the sides and the road, isn't found, or a gap
  open at the mouth is taken for one;
- on a track, an oval's straights' sides that reach past the middle aren't found, or
  those short of it are.

    tests/zipflaws/run.sh path/to/trackeditor.jar path/to/oval/track.xml

The track is the checker's case `barriers-missing-short-csr`, an oval 366 m round.
Its file isn't changed. It needs no screen and no network. It prints a line for each
check (`ok` or `FAILED`), then `ok` or `FAILED n`. It exits 0 when every check passes,
1 when one fails, and 2 when it can't run.

Sides are looked at from above: two corners at one place but different heights are
Check's to find (its `nose-step` messages).
