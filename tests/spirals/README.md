# Spiral check

Checks the OpenStreetMap import's spirals (the import option "Spirals in corners",
`TrackFitter.Options.spirals`) on a track. The track's own road, sampled, stands in
for the data: it is fitted with arcs, as the import does by default, and with
spirals. The check fails when

- no corner becomes spirals;
- the lap doesn't close (its end more than 1 cm from its start);
- the road's edges are further from the data than the arcs' by more than the
  tolerance (at most, or at the 99th percentile), or their heights by more than
  the height tolerance (0.1 m);
- a spiral split where each of its steps ends (as the hairpin zippers split one
  before they work on it) isn't arcs, or the road moves more than 1 mm (2 mm in
  height);
- a spiral split anywhere moves the road (the split snaps to where a step ends).

Run it with the editor's jar (the libraries next to it are used too):

    tests/spirals/run.sh path/to/trackeditor.jar path/to/track.xml [tolerance]

The tolerance is the option's: how far the edges may be from the data's where a
corner becomes spirals, 0.5 m if left out. It prints each check and `ok`, or
`FAILED` and how many failed (exit status 1).
