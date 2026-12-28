# Joints check

`JointsCheck` checks the sides where their width jumps from one segment to the
next (CSR, experimental). There a side's narrower end meets the wider one only at
its outer corner, part way across the wider one's end: a T joint. The two meet
without a crack only if they tilt as one there, the narrower one's outer corner as
high as the wider one's edge at that place. And even then a T joint leaves pixel
gaps along the wider one's edge in the 3D view (and in the game), the sky showing
through, unless that edge has the narrower one's corner as a point of its own.

It runs on a copy of the track in memory, with the experimental preference on:

- the sides are wider and narrower by turns (left 4 m and 7 m, right 3 m and
  5.5 m), and every third left side has strips;
- the ground under them is uneven, so no two sides of different widths reach it
  at one tilt;
- the track is 200 m high, as Algarve is: the floats the track is built in round
  its heights there by a few hundredths of a millimetre;
- the sides get their heights as the features import gives them
  (`BarrierSides.sideHeights`, then `BarrierSides.levelSharedCorners`).

It fails when:

- the sides got no heights, or their widths don't jump (the check would prove
  nothing);
- levelling them again moves a corner (the floats' rounding parts slopes made one
  by a little, which it mustn't chase: importing again would change the track each
  time);
- a narrower side's outer corner isn't on the wider one's edge across from it, as
  high (within half a millimetre, as the import leaves them);
- no narrower side's corner is off the ground (the two would meet anyway);
- Check finds a crack where they meet;
- Check doesn't find the 5 mm crack where a narrower side's end is raised 5 mm,
  or doesn't say the side is wider on one side of the joint;
- the 3D view has no side pieces;
- the 3D view's sides have a T joint: a piece's edge with another's end on it,
  more than a millimetre in from its own (`TrackScene.transitions`).

    tests/joints/run.sh path/to/trackeditor.jar path/to/a/version-4/track.xml

The track only needs to be a version 4 CSR track with sides (the checker's test
oval will do). The track's files aren't changed. It needs no screen and no
network. It prints a line for each check (`ok` or `FAILED`), then `ok` or
`FAILED n`. It exits 0 when every check passes, 1 when one fails, and 2 when it
can't run.
