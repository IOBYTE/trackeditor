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
- a spiral split anywhere moves the road (the split snaps to where a step ends);
- a spiral of the fit is built in one step;
- fitted pieces written as curves (`TrackFitter.curve`) and built as the game builds
  them don't turn by their turn (1e-6 rad) or end where the fitter walked them
  (1 mm), or a spiral too short for two steps isn't written as an arc: the game turns
  a one-step spiral by its length over its start radius, not by its arc, and the rest
  of the lap swings off (0.44 degrees at one of Interlagos's corners);
- a spiral's radii (`TrackFitter.Spiral.radii`) don't make it as long as asked for,
  as the game builds it (1e-6 m, 1 mm once written to a track file), for any of
  200000 lengths, turns and shapes: its length jumps where its radii make one more of
  the game's steps;
- the lap, its pieces made up to 1% longer or shorter 200 times over, isn't closed
  again by `TrackFitter.close` (1 mm).

Run it with the editor's jar (the libraries next to it are used too):

    tests/spirals/run.sh path/to/trackeditor.jar path/to/track.xml [tolerance]

`build_release.sh` runs it on the checker's oval,
`tests/check/cases/clean-csr/oval/oval.xml`.

The tolerance is the option's: how far the edges may be from the data's where a
corner becomes spirals, 0.5 m if left out. It prints each check and `ok`, or
`FAILED` and how many failed (exit status 1).
