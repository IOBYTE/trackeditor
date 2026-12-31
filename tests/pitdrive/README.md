# The way through the pits

`PitDriveCheck` checks `gui.view3d.PitDrive`: the way the 3D view's Drive takes with
Through the pits ticked. It runs on the checker's oval, with pits put on it by the pit
generator across the start line on the right, and after it on the left, and fails
when:

- a track without pits has a way through them, or one with them hasn't;
- beside the pits it isn't between the pit wall and the lane's outer edge, or at its
  ends it isn't on the road;
- where the lane is past a strip of grass that opens out from the road, it isn't in
  the lane all along the strip, but goes over the grass;
- it has a step in it, or the way over to it before the entry and back after the exit
  goes off the road;
- the speed limit isn't the pits' (km/h or mph, meters per second without units, 25
  m/s without one: as the games read it), isn't kept to from the pit start to the pit
  end, or the car has to brake harder for it than it does.

    tests/pitdrive/run.sh trackeditor.jar tests/check/cases/clean-csr/oval/oval.xml
