# Undo and redo

`run.sh path/to/track-folder` undoes and redoes, on the track in memory, the edits
whose undo went wrong before, and checks the track comes back as it was each time.
It uses the editor as Eclipse builds it (the classes beside the sources); give the
editor's jar or classes folder first to use another: `run.sh path/to/editor
path/to/track-folder`. On Windows quote a path with backslashes, or use forward
slashes:

    tests/undo/run.sh C:/Users/Bob/cars-sports-racing/data/tracks/development/suzuka

It prints each check, `ok` or `FAILED` with what it found, and exits 0 when all
pass, 1 when one fails, and 2 when it couldn't run. `build_release.sh` runs it on the
jar it builds, on the checker cases' oval (`tests/check/cases/baseline/oval`). The track's files aren't changed:
what the edits write (a texture, the invisible barriers' file, the barrier types'
file) goes to a folder of its own, deleted after. Any track works; the moved cut needs a straight longer than
20 m, and is skipped without one.

What it checks:

- **Undo's step listeners**: `Undo` tells them of each step added, undone and
  redone, and of nothing else (a pop, a clear). The open segment dialog starts its
  own undo step again on them, so an edit made in it after another step is a step of
  its own: before, it was folded into the dialog's earlier step, and undoing and
  redoing lost it. The dialog itself needs a screen, so it isn't run here: try it in
  the editor (change a segment in the dialog, Check > Fix folded sides, change it
  again, undo three times and redo three times).
- **A step whose undo or redo fails** (an exception): it stays the step to undo or
  redo, and the step listeners aren't told. A group whose step fails puts back what
  of it it already did, so it's undone or redone whole or not at all. Before, the
  step was moved to the other list first, so a failed undo was listed as done and
  the next redo did it again, and a group stopped halfway. The editor now says when
  an undo or redo fails.
- **A cut moved to a feature's change** (`utils.circuit.SegmentCuts.split`, Import
  features): a straight split in two, A and B, a camera and the pit entry on B, and
  a feature's change 1 m into B. A takes that metre and the piece after it takes B's
  name. Undone, the track is as it was and the camera and the pit entry still name
  B; redone, the track is exactly as it was done; undone again, as it was. Before,
  undoing it renamed every reference to B to the piece's own name, a segment that's
  gone; and the rounding the cut does after (the pieces' numbers as the file has
  them, `RoundTrip.normalizeStep`) wasn't part of the step, so undo and redo left
  the last digits different.
- **A join** (`utils.circuit.SegmentJoiner`, as Import features' zippers make them): a
  straight split in two, A and B, a camera and the pit exit on A, and A joined to
  B, B's name kept. Done, the camera and the pit exit name B; undone, the track is
  as it was, the camera and the pit exit on A; redone, as it was done. Before, they
  were left naming A, a segment that's gone.
- **A segment deleted by hand** (`gui.view.SegmentDeleter`, the 2D view's Delete):
  a camera (its segment and where its view ends) and the pit entry on the second
  segment, which is deleted; then the same on the last. Done, they name the segment
  after it (the third, and the first for the last); undone, the track is as it was
  and they name it again; redone, as it was done. Before, they were left naming a
  segment that's gone.
- **A barrier given a surface made for the track** (`BarrierSides.apply`,
  `GeneratedSurfaces`): a side given a Tecpro barrier, the track without
  `tecpro-barrier` first (copied from its `tire-wall`, or one made for the test when
  neither the track nor the game has it). Undone, the surface and its texture
  (`tr-tecpro.png`, written for it) are taken out again; redone, they're back; and
  with a Properties change before it, undoing and redoing both still leaves the
  surface there. Before, both stayed after an undo, and Properties' undo and redo
  (which put back the surfaces as they were) left the side naming a surface the
  track didn't have.
- **An invisible barrier you drew given a kind** (`UndoInvisibleBarriers`): the kind
  set, cleared, and the line moved, each undone and redone, with a line the barrier
  import added in between kept. Before, undoing or redoing a kind changed nothing:
  only the lines' points were compared.
- **An edit kept in a file beside the track** (`UndoSourceFile`, as Set barrier
  type on OpenStreetMap's barriers and unknown areas makes, for your barrier types'
  file): two edits, undone (the file as the first left it, then no file as before
  it) and redone; an edit that changes nothing isn't a step. Before, setting a type
  there couldn't be undone.
- **A step kept in a file whose file can't be written** (`UndoSourceFile`,
  `UndoInvisibleBarriers`, `UndoBackgroundImage`): the file's place taken by a
  folder with a file in it. The undo or redo fails and the step stays the one to
  undo or redo; the background image's record, which it writes first, is put back.
  Before, the failure was printed and the step moved as if the file were written.
