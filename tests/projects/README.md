# Projects

Checks what opening a project says when it was last saved with another game, or
for CSR with the experimental preference the other way
(`EditorFrame.projectSettingsDifference`: Open Project shows it before the track
is read, with Change Preferences, Open As It Is and Cancel).

    tests/projects/run.sh trackeditor.jar

It fails when:

- a project saved for the editor's game, with its preference, says anything;
- one from before the game was kept in it, or with a game the editor doesn't
  know, says anything;
- one saved for another game doesn't say so, or names the wrong game it's read
  for;
- one for another game than CSR says anything when only the preference differs
  (it counts only for CSR);
- a CSR one saved with the preference on or off, opened with it the other way,
  doesn't say what that does; or one that doesn't say how it was saved says
  anything.
