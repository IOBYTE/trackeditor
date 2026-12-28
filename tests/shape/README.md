# Shape check

`ShapeCheck` checks that the 3D view builds the track's shape without the surfaces'
roughness. The roughness is a ripple that only the physics has (`GameTrack.heightL`,
the game's `RtTrackHeightL`). It isn't part of the geometry: an edge between two
points is straight, so the ripple could only move the points. Where one step ends
and the next starts it would move them by different amounts, because each step
starts the ripple again, and the side would have cracks there. The view builds the
track from `GameTrack.shapeL`: the physics' height without the roughness, a curb's
height kept.

It runs once for each game, on a copy of the track in memory:

- trackgen's step is set to 1 m, so the scene has points between a step's ends,
  where the ripple wouldn't be 0;
- for CSR, every side gets strips, and the experimental preference is on;
- every surface gets 10 cm of roughness with a 0.7 m wavelength.

It fails when:

- the physics' height doesn't ripple (the check would prove nothing);
- the shape isn't the height without the roughness, with a curb's height;
- the scene differs with the roughness from the scene without it;
- two points of the scene's sides at the same place are at different heights;
- for CSR, the sides' strips aren't drawn.

    tests/shape/run.sh path/to/trackeditor.jar path/to/a/version-4/track.xml

The track only needs to be a version 4 track with sides (the checker's test oval
will do). The track's files aren't changed. It needs no screen and no network. It
prints a line for each check (`ok` or `FAILED`), then `ok` or `FAILED n`. It exits 0
when every check passes, 1 when one fails, and 2 when it can't run.
