# A hairpin's nose, zipped

`NoseCheck` checks how the features import's zipper (CSR, experimental) zips a
hairpin's nose, from the innermost corner the two legs share on round the bend
(`Zipper.Nose`): pairs of lines, one on each leg, each pair ending where the two meet.
Before, the lines there were all aimed at that corner, and the two legs' crossed.

The noses are made up of arcs, so the area their sides should fill is known. It fails
when a nose isn't zipped, or its sides don't fill it, overlap or leave a hole, for:

- one arc, a tight one between two wide ones, two legs that differ, and one that
  tightens to its tip and opens out;
- two tight arcs with a wide one between, where the seam forks: a segment must be
  split for a line out to the fork, once, and then no more;
- a tip of several arcs that differ a little, whose lines nearly meet at one place but
  miss it by more than 3 cm.

It also fails when a nose asks for a split where none are allowed (the import's last
round).

    tests/nose/run.sh path/to/trackeditor.jar

It needs no track, no screen and no network. It prints a line for each check (`ok` or
`FAILED`), then `ok` or `FAILED n`. It exits 0 when every check passes, 1 when one
fails, and 2 when it can't run.
