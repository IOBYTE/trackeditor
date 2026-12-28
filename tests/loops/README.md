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
