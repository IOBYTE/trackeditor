# Widths

Checks the segment ends the fitter adds for the widths measured to an outline
(`TrackFitter.measureWidths`, with `TrackFitter.Options.edges`) where the road
widens fast, as where a road joins or the asphalt goes out to a wall.

    tests/widths/run.sh trackeditor.jar

The lap is made up here: two straights 300 m long and two half circles 60 m round,
the road 5 m each side of its center line, with a bay on the inside of the first
straight: its half width goes from 5 to 10 m between 100 and 102 m along, and back
between 130 and 133 m. The outline has a node at each of those (corners of its
spline), and the data's widths are the outline's at points 20 m apart, straight
between them, as OpenStreetMap's points give them, so at the bay they're more than
`TrackFitter.WIDTH_REACH` (3 m) from the outline's.

It fails when:

- a segment is shorter than 1.5 m (the ends were put at the 2 m samples nearest
  where the edge bends, and then another between those, a metre apart: Salzburgring
  had nine such pieces, among them three 1 m straights in a row);
- one of the bay's corners has no segment end within 0.3 m;
- the left edge, straight between the ends' widths, is further than the width
  tolerance (and 5 cm) from the outline anywhere from 10 m before the bay to 10 m
  after it, but within 0.3 m of a corner (the ends' widths were the data's where it
  was too far from the outline and the outline's at the ends next to them, a zigzag;
  or the bay was left at the data's widths).
