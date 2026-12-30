# Pits dialog

`PitsDialogCheck` drives Properties > Pits (`gui.properties.PitProperties`) on a
track as someone would, from a scenario in `scenarios.txt`, and checks what it
leaves against `expected/<scenario>.txt`. The scenarios run on the checker's ovals:
Speed Dreams, TORCS, and CSR with and without the experimental preference
(variable-width borders). Between them they:

- add pits using lengths: centered on the start line and offset from it, on the
  right and on the left, with the pits' width and length typed, and with each pit
  border type (none, plan, curb, wall) and the entry's and exit's border and side
  chosen or typed (with variable-width borders, their start and end widths);
- answer the question when the start line falls in the pits (Line Up, Ignore,
  Cancel), in Speed Dreams, in CSR and in TORCS (where the pits move, not the
  buildings); with CSR's experimental preference it isn't asked;
- add pits using existing segments: a track's own pits (and Fit Segments when the
  dialog offers it), and the segments the lengths made, with other settings;
- undo and redo what was added, take it all back with Cancel, keep it with Ok;
- make the dialog say what's wrong: lengths longer than the track, no pits length,
  the buildings past the pit end, no number of pits, an offset that isn't a number,
  a TORCS pits length that isn't a whole number of pits, no pit entry, a fence
  strip in the pit side's border (CSR, experimental), and a stop buildings segment
  it can't make one step long.

At each dump (and at the start and the end) it writes:

- the track as the editor saves it, as it differs from the track as it was opened:
  each section of its file that's new (`+`), changed (`~`, with all its values) or
  gone (`-`), and the segments' order when that changed; or that it's as at an
  earlier dump;
- the track's pits and the pit generator's settings (`Pits.Generator`, and whether
  they were made for the pit segments as they are: not its key, a hash of their
  values written out, which Java writes differently from version 19), whether the
  track is modified, the undo and redo steps, and the next segment names;
- every text field, choice, tick and button of the dialog and its Entry, Pit and
  Exit tabs, and what the tabs were filled with, as they are at the first dump and
  then those that changed since the last;
- every message and question it showed, and how it was answered.

It fails when it writes anything else, and says where. The editor's preferences are
kept in memory (the game, the experimental preference, an empty data directory, so
the tracks' own surfaces are used), so the editor's own aren't read or changed, and
the tracks aren't changed: what they'd be saved as is written to a temporary file.

    tests/pitsdialog/run.sh trackeditor.jar
    tests/pitsdialog/run.sh trackeditor.jar --update                  write expected/ again
    tests/pitsdialog/run.sh trackeditor.jar --compare other.jar       compare with another editor
    tests/pitsdialog/run.sh trackeditor.jar --scenarios file          another file's scenarios
    tests/pitsdialog/run.sh trackeditor.jar --only sd-lengths         one scenario
    tests/pitsdialog/run.sh trackeditor.jar --keep folder             keep what each wrote there

`--compare` runs each scenario with both editors and checks the first gives what
the other does (`expected/` isn't used): a change to the pits code that should
change nothing can be checked on any tracks, from another scenarios file. A track
from a game's tracks folder (`data/tracks/<category>/<name>/<name>.xml`) finds its
data directory itself; a project file (`.prj.xml`) is opened as a project.

A scenario is a line: `name|game|experimental|track|steps`. The game is as
`utils.GameType` names it (`SPEED_DREAMS`, `TORCS`, `CARS_SPORTS_RACING`), the track
is from the repository or a full path, and the steps are separated by spaces (a value
can have spaces: a step starts with its keyword):

- `lengths`, `existing`: tick Add Pits using lengths, or using existing segments;
- `text:field=value`: type in one of the dialog's text fields (`entryLengthTextField`,
  `pitsOffsetTextField`, `widthTextField`...);
- `combo:getter=item`: choose in one of its choices (`getSideComboBox`,
  `getPitsOffsetComboBox`...);
- `tab:i:field=value`, `tabcombo:i:getter=item`: the same in a tab (0 the entry,
  1 the pits, 2 the exit; `null` chooses nothing);
- `answer:title=option`: how to answer the next question with that title (others
  get their first option, or OK);
- `apply`, `undo`, `redo`, `fit`: click Apply, Undo, Redo or Fit Segments;
- `cancel`, `ok`: close the dialog with Cancel or Ok;
- `dump:label`: write what the dialog left.

It needs a screen: without one (a headless Java) it says it skipped and passes;
`tests/run_tests.sh` gives it a virtual one on Linux when there's `xvfb-run`. It
runs each scenario in a Java of its own (the editor keeps its undo steps and
segment names from track to track), so it takes a minute or two. After a change to
the dialog or the pit generator that's meant to change what it gives, `--update`
writes `expected/` again: read the differences before keeping them.
