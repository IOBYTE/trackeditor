# Zipped corners check

Checks how the OpenStreetMap import fits the corners whose sides the barriers'
import zips (the import option "Zipped corners", `TrackFitter.Options.zippedCorners`)
on a track. The track's own road, sampled, stands in for the data. It is fitted
with arcs, then with spirals and the whole lap marked as zipped, once each way,
with segment ends asked for every 100 m (as the barriers' ends are). The check
fails when

- As fitted: the fit isn't the same as with nothing zipped;
- any other way: a curve is still a spiral;
- Three arcs, Five arcs, Spiral steps: no corner is fitted again, or one is further
  than the tolerance from the data; Five arcs: the radii don't close in on the
  middle arc's (each at least as large as the next one in);
- any way: the lap doesn't close (its end more than 1 cm from its start), its
  length differs from the arcs' by more than 0.5%, a segment doesn't end where one
  was asked for, or the road's edges are further from the data than the arcs' by
  more than the tolerance (at most, or at the 99th percentile).

Run it with the editor's jar (the libraries next to it are used too):

    tests/zipped/run.sh path/to/trackeditor.jar path/to/track.xml [tolerance]

The tolerance is the option's: how far the edges may be from the data's where a
zipped corner is fitted again, 1 m if left out. It prints each check and `ok`, or
`FAILED` and how many failed (exit status 1).

Known failure: on austin7, "As fitted: the lap closes" fails (0.77 m). That is
spirals with segment ends asked for, as they were before the zipped corners
option: the editor builds a few very short, tight arcs (about 2 m long, 10 m
radius, in turn 11) somewhat differently from the fitter's model of them.
