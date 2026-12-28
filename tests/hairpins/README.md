# Hairpins

Checks the fitter where OpenStreetMap's center line bulges out at a hairpin's apex,
so that it turns there more sharply than the road does: fitted to it, a curve's
inside edge (its radius less its inside half width) comes out far tighter than
the outline's, and the curbs and run-off inside it fan out
(`TrackFitter.roundTightCurves` makes such a curve two wider ones).

    tests/hairpins/run.sh trackeditor.jar tests/check/cases/clean-csr/oval/oval.xml

The lap is made up here: two hairpins 200 m apart, each with an inside edge of
3.5 m and a road 12 m wide, its outline's nodes 1 m apart, its center line 3 m out
at each apex, the widths measured to the outline as an import has them. It's
fitted with an outlined import's options, spirals too. The track named is only for
its settings, to build the fit in; `build_release.sh` uses the checker's oval.

It fails when:

- a hairpin's inside edge comes out under `TrackFitter.SHARP_KEEP` (0.8) of the
  outline's, less 0.1 m;
- the edges, built as the editor builds them, are more than 0.35 m off the outline
  anywhere, or more than 0.25 m at the 99th percentile;
- the lap doesn't close (its end more than 1 cm from its start);
- a segment is shorter than half a metre, or a curve made two isn't cut at each
  end once, with its own cuts (`TrackFitter.split`) a metre from the widths' ends
  at least (one at the same data point as one of the widths' ends once made a
  segment with no length: COTA had one at 3,564 m);
- with an outline round the first hairpin only, fitted once, the second hairpin is
  taken for a sharp corner (its outline's radius there infinite: tried again and
  again and left as it is, with a warning for each try), or the first isn't made
  two curves, or a warning says one of its pieces couldn't be made wider where a
  run with it in was made two curves (each piece is tried on its own first).

Before `roundTightCurves` made such curves wider, each hairpin's inside edge came
out at 1.0 m (cut to stay inside its radius) and the edges up to 0.81 m off the
outline.
