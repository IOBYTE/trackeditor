# Fitter check

Checks that the OpenStreetMap import's fitter (`TrackFitter.fit`, with the import's
default options) gives the same lap however the same road comes to it, and a sound
one from data that isn't clean.

    tests/fitter/run.sh trackeditor.jar tests/check/cases/clean-csr/oval/oval.xml

The lap is made up here: a rounded square 900 m by 600 m with a bulge, a dent and a
tighter bend (about 2.7 km round, its tightest curve about 34 m), its center line
sampled every 2 m, its widths changing slowly (5 to 7 m each side). It is fitted as
made, then again:

- moved 5 km, and turned 30 and 200 degrees: it fails unless the segments are the
  same, each the same kind (straight, left or right), straights as long within a
  millimetre, radii within a millimetre a kilometre, arcs within a hundredth of a
  degree;
- starting a third of the way round, sampled every metre and every 4 m, with every
  tenth point twice (as a way's shared nodes come), and with its points 4 cm off the
  line by turns (three one way, three the other): it fails unless the lap is as
  long as made's within 0.5%, and its center line as near the data within 0.15 m.

Every fit fails unless, built as the game builds it on the track given (any CSR
track: its segments are replaced), the lap closes (its end within 1 cm of its
start), it is as long as the data's lap within 0.5%, no segment is shorter than
1 m, and no curve is tighter than half the lap's tightest.
