# Spline check

Checks the OpenStreetMap import's smoothing splines (the import setting "Splines
through OpenStreetMap's points", `utils.geo.SmoothingSpline`): the center line and
the outline as the smoothest cubic splines that keep within a tolerance of each of
OpenStreetMap's points, sharp corners kept, and the file that keeps them for Import
features (`utils.geo.RacewaySplines`, `source/osm_splines.json`). Distances to a
curve are measured on its cubics exactly, not on samples. The check fails when

- on a noisy circle, the curve is further than the tolerance from a point, isn't
  round (radius off by 0.4 m), or finds a corner;
- on a square, it doesn't find the four corners, or doesn't go through each;
- an open line's ends move;
- across a long straight between two bends (no points along it), the curve swings
  more than 1.5 m off the line;
- a 6 km loop takes 2 s or more;
- where two areas meet across a road, each one's line across it through a point 2 cm
  off the center line (as where both share a node with the road's way), an edge comes
  within 4.5 m of the center line of a road 10 m wide (the line across taken for an
  edge, as at Salzburgring's two seams);

and, given a track's folder (its OpenStreetMap downloads, `source/osm_raceways.json`,
imported as the import dialog does, without heights: without splines, with them, and
with the widths measured from the fitted center line):

- a fixed-width track (the experimental preference off) keeps an outline or edge
  splines, or isn't the same width each side all round, or the fit's width isn't that
  width, or (with no width tags) that width isn't the middle of the outline's widths;
- the lap doesn't close (its end more than 1 cm from its start);
- with splines, the fit's lap isn't the center line spline's length (the fit takes
  its points and headings from the spline, as the import does);
- the splines written to the file and read again aren't the same curves (more than
  0.01 mm apart), or moved into a track's frame (as Import features has them) aren't
  the same curve there (more than 0.1 mm);
- Import features' track widths at the segment ends (`RoadSurface.plan`) measured to
  the splines are further from the imported track's widths, on average, than measured
  to OpenStreetMap's outline lines (where the download has an outline);
- with splines, fewer than nine in ten of OpenStreetMap's outline points near an
  edge (within 3 m) are within 0.3 m of the road's edges, or fewer than without
  splines (where the download has an outline);
- with splines, the road is somewhere narrower than without by more than a metre.
- with the widths measured from the fitted center line to the outline's splines (as
  the import has it, `TrackFitter.Options.edges`), the road's edges at a step's start
  are further than the width tolerance (plus 5 cm) from the outline's splines, or
  fewer of OpenStreetMap's outline points are within 0.3 m of an edge than with the
  data's widths;
- fitted again from what the import keeps (`utils.ImportRecord`,
  `source/osm_import.json`, with the center line from `source/osm_splines.json`),
  written and read back, the fit isn't the same (a segment end more than 1 µm off),
  or the track as built's segment starts don't map to the data's, or asked for two
  segment ends, the fit has none within 1 m of them.

Run it with the editor's jar (the libraries next to it are used too):

    tests/splines/run.sh path/to/trackeditor.jar [tolerance [path/to/track-folder]]

The tolerance is the setting's, 0.2 m if left out. It prints each check and `ok`, or
`FAILED` and how many failed (exit status 1).
