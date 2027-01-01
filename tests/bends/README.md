# Bends of several curves, zipped

`BendCheck` checks how the features import's zipper (CSR, experimental) zips bends made
of curves of different radius. Most have no seam between their legs, which don't face
each other. Before, each side there ended where it first met another, leaving slivers
between them; now they're zipped again, as a hairpin's nose is (`Zipper.mend`).

The bends are made up as `tests/mouth`'s are (its `MouthCheck.zip`): two straight legs,
the curves between them, and a wall along the inside of each leg. It fails when, on any
of them:

- the zipper doesn't settle, or there's none;
- the import's own check (`Zipper.findFlaws`) finds sides overlapping or a hole.

The last three have segments of uneven lengths, some built in several steps, as an
imported track's are. Inside a seam a step has no width of its own, so the sides can't
be zipped with a corner at one: the zipper once took it they could, and left them
overlapping.

    tests/bends/run.sh path/to/trackeditor.jar path/to/oval.xml

The track is the checker's case `clean-csr`, for its header and surfaces only; its file
isn't changed. It needs no screen and no network. It prints a line for each check (`ok`
or `FAILED`), then `ok` or `FAILED n`. It exits 0 when every check passes, 1 when one
fails, and 2 when it can't run.
