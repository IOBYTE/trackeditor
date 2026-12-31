# Loop check

Checks which ways the OpenStreetMap import's lap is built from when nothing says
which: no layout and no start-finish line, as at Portland International Raceway,
where the import took the motocross loop beside the circuit. The lap is started
from the way with the most points of the ways that join up with the most length
between them (`RacewayLoop.startPiece`), so a side track that joins none of the
circuit's ways isn't taken however many points it has.

    tests/loops/run.sh trackeditor.jar

The ways are made up here: a circuit of four sparse ways (two straights 900 m long
with two points each, and two half circles 150 m round with nine), and south of it,
joining none of them, a twisty closed ring of 160 points round a circle 130 m round,
about 0.94 km long. Portland's motocross loop has 163 points and is about 1 km long;
its circuit's ways have 37 and 52, and are 3.3 km long between them.

It fails when:

- the main circuit rule (`Raceways.mainCircuit`) leaves the ring out, so the check no
  longer tries what it's for;
- the lap isn't the circuit, within 1% of its length (the ring was taken: the lap was
  started from the way with the most points).

`LayoutGapCheck` checks the lap of a layout whose relation leaves a piece of it out,
as Palmer Motorsports Park's does (relation 5224101 has its lap way, whose two ends
are 9 m apart, and its pit lane, but not the 9 m way between the ends). Where a
layout's ways don't make a lap on their own, the raceways it leaves out that join its
loose ends join it up (`Raceways.joining`, `RacewayImport.layoutJoined`): the
shortest chain of them end to end, not pit lanes and not named like Leave out. The
ways are made up here, round a circuit like `LoopCheck`'s.

It fails when:

- the lap isn't the circuit, within 1% of its length, with the 9 m way the relation
  leaves out joining it up, or the import doesn't say which way that is;
- of two ways end to end (9 m) and one round about (120 m), the round about one is
  taken;
- a way named like Leave out (Kart link) joins it up, or anything does when the
  layout's ways make a lap on their own (a way between two spurs off it isn't taken).

`PitLaneAreaCheck` checks the road's width where its surface is mapped as one area
with the pit lane beside it, as Bahrain's and Goodwood's are
(`RacewayLoop.setPitLanes`): there the area's edge is the lane's, not the road's. A
variable-width import took it for the road's, so the road was built over the pit lane
and Fit the Lane found none beside the track. The ways are made up here, round a
circuit like the others', with a road 14 m wide whose area goes out to 17 m from the
center line along one straight, round a pit lane 14 m from it.

It fails when:

- beside the lane the road isn't as wide as elsewhere, or its other side changes;
- away from the lane its widths aren't the area's, or they have a step where the lane
  starts and ends;
- without the pit lane's way the area's edge isn't the road's, a pit lane outside the
  area changes anything, or a fixed-width track changes.

`OneWayCheck` checks the lap where a one-way loop that isn't the circuit's joins it at
both ends, as Croft's rallycross does: its circuit's relation has it too, from the
chicane back to the main straight. The lap started from it (it has the most points),
missed the start-finish line, and of the laps then tried through the line the longest
was taken: up the rallycross backwards. Of those the one that goes least against the
ways' one-way tags is taken, then the longest. The ways are made up here.

It fails when:

- the lap doesn't go round the circuit (by its corner before the chicane), or goes
  the other way round than its ways' one-way tags;
- the lap up the loop backwards isn't longer than the circuit, so the check no longer
  tries what it's for.

`LeaveOutCheck` checks the names the import leaves out by default
(`Raceways.DEFAULT_EXCLUDE`). "NASCAR" is a layout's name, but Virginia's full course
has a corner called NASCAR Bend: left out, the course didn't join up, and the lap was
made of half of it and a piece of the Patriot Course.

It fails when another layout's or a pit lane's name isn't left out, or a corner's is.

`RoundWayCheck` checks the lap where one way is the whole lap and goes on past its own
first point, as Brasilia's does. Only other ways were looked for at its ends, so it was
left out as a loose end, and the lap was a small loop beside the circuit. The lap also
stays on such a way where another leaves it straighter on: that's another layout's. So
it does on a closed way longer than all the others together, with short cuts across it
(Calabogie's: the lap was half of it), but not on one of several loops, which make the
circuit between them (Atlanta Motorsports Park's). The ways are made up here.

It fails when that way isn't one of the circuit's, the lap isn't as long as it (up to 6%
longer: the lap curves through its points), or the lap leaves it; when the lap takes the
short cut across the closed way; or when it's only one of the two loops.
