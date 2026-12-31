# Barriers beside tight turns

`TightTurnsCheck` checks `utils.circuit.TightTurnBlend`. With one width all round, a
side on the inside of a tight turn stops short of the curve's center (past it the
game folds the side over), so its barrier is closer to the track there. The sides
before and after go back out from it in a straight ramp, over a length the user sets
(`tight turn blend`; 0 for a step).

It runs for Speed Dreams, TORCS and CSR (not experimental) on a track made up here,
two straights and two hairpins, and fails when:

- a step is left where a hairpin starts or ends, or where two ramps meet;
- the ramp isn't straight or as long as asked, or a side beyond it, on the outside or
  in the hairpin changes;
- beside a hairpin with a spiral either side, the ramps aren't as long as asked along
  the road (to the nearest of the spiral's steps), not by the spirals' formula length;
- a curb that starts at the hairpin moves the barrier, or a pit lane's side changes;
- blending again changes something, or undo and redo don't put the track back;
- 0 m, or CSR's experimental variable widths, changes anything;
- the import's record of where its segments start isn't carried on to the pieces.

    tests/tightturns/run.sh trackeditor.jar
