# A hairpin's mouth, zipped

`MouthCheck` checks how the features import's zipper (CSR, experimental) ends at a
hairpin's mouth, where the seam between its two legs stops and barriers begin. Before,
the zipper could stop too early, sides past the seam's last corner went on across the
other leg's, and that corner could be on the far side of a barrier: holes of more than
100 m2, sides one over the other, or a wall run over.

The hairpins are made up here: two straight legs with one curve between them, and a
wall along the inside of each leg from some way out. They're zipped in rounds as the
import does it. It fails when, on any of them:

- the zipper doesn't settle, or there's none;
- the inside sides overlap by 0.5 m2 or more, or leave as much uncovered between them
  (a gap open to the outside by a crack less than a meter wide counts);
- one leg's sides run over more than 3 m of a wall (up to that at its end, between two
  segment ends).

The walls start about as far out on both legs, further out on one, just past the seam's
last corner (the other leg's sides go out to the wall there), and halfway between the
legs.

On two more, one leg has two walls: the nearer the curve ends, and the next starts
further out from the track, on about the same line across it. Both go on to that line.
Before, the side between them could go out past both, to whatever barrier was behind
them: a spike reaching across to the other leg's. It fails when a side there is wider
than the further wall is out, or the import's own check finds an overlap or a hole.

On the last three, which sides have a barrier. A side that meets another on the seam has
none. One whose outer edge has no other side beyond it, at the mouth or out in the
infield, has the barrier it runs along, or the invisible one where there's none: before,
it had none, so cars could leave it there and the terrain didn't meet it. It fails when
more than 2 m of the sides' edges is open with no barrier, or on the seam with one.

Two are larger, their legs far apart and the walls far out, so the sides as planned
don't overlap. Where no zipper is found for such a hairpin it's clipped, as the others
are. Before, it was left as planned, the ground between its legs missing. It fails when
it isn't zipped, or there's an overlap or a hole.

The last checks are of which segment end a seam's corner is at (`Zipper.endsAt`): one
within 5 cm, or one that can't move within 25 cm. With only the first, a corner 6 cm from
one that can't move had a cut put beside it and taken out again in turn, and the zipper
never settled (Bahrain).

    tests/mouth/run.sh path/to/trackeditor.jar path/to/oval.xml

The track is the checker's case `clean-csr`, for its header and surfaces only; its file
isn't changed. It uses `tests/seam/SeamCheck.java`'s way of splitting and joining
segments. It needs no screen and no network. It prints a line for each check (`ok` or
`FAILED`), then `ok` or `FAILED n`. It exits 0 when every check passes, 1 when one
fails, and 2 when it can't run.
