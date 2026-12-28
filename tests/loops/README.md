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
