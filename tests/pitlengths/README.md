# Pit lengths

`PitLengthsCheck` checks `utils.circuit.PitLengths`: where Add Pits using lengths
(Properties > Pits) puts the pits' parts along the track from the lengths given,
and what it says is wrong with them. It needs no track and no window. It fails
when, on a lap of 4,000 m with pits of 15 m:

- the pits centered on the start line (300 m long, so starting 150 m before it,
  with an entry and an exit of 120 m, and buildings of 10 pits starting 15 m into
  them) don't start and end where they should, wrapped round the lap: the entry at
  3,730 m, the pits at 3,850 m, the buildings from 3,865 m to 15 m, the pits' end
  at 150 m and the exit's at 270 m; an offset after the line, or one typed with
  the pits centered (not used), doesn't put them where it should;
- for TORCS, the pits aren't filled with as many pits as fit (20 in 300 m) or the
  buildings don't start at the pit start (TORCS has none), whatever buildings
  offset and number of pits are given;
- a distance isn't wrapped round the lap, or one within 5 mm of the lap's end
  isn't the start line;
- a problem isn't found, or isn't worded as the pits dialog says it: no entry,
  pits or exit length, a pits offset that isn't a number, a buildings offset less
  than 0, a TORCS pits length less than a pit or not a whole number of pits (to
  the cm), no number of pits, the entry, pits and exit longer than the track, or
  the buildings ending past the pits.

    tests/pitlengths/run.sh trackeditor.jar
