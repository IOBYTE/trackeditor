# The build stamp

The editor's jar has a build stamp in its manifest, so one build can be told from
another: `Build-Time` (when it was packed, UTC), `Build-Host` (where),
`Build-Commit` (the commit it was built from, or `not known`), `Build-Changes` (how
many tracked files differed from it, the jar left out) and `Build-Sources` (a hash
of the sources it was built from: two builds from the same sources have the same
one). `cmake/stamp.cmake` writes it when CMake packs the jar; `utils.EditorJar`
reads it, for the reports' headings and `--version`. Run from a class folder, as
Eclipse runs the editor, there's no jar: the editor works out the stamp itself,
from the sources CMakeLists.txt lists next to the classes, the newest class, Git's
files for the commit, and Git, when it can be run, for the changes.

`run.sh` works out the sources' hash on its own, as `cmake/stamp.cmake` does, and
fails when:

- the jar's `Build-Sources` isn't that hash, or its other attributes aren't a
  time, a host, a commit (or `not known`) and a count (or `not known`).
- `--version` doesn't say the jar's stamp.
- run from a class folder made from the jar's classes, with the sources and
  CMakeLists.txt next to them, the editor doesn't work out the same hash, or says a
  source was saved after its class was compiled.
- a source changed after that doesn't change the hash, or isn't said to be saved
  after its class was compiled.

When the jar was built from another commit than the checkout's, it says so (the
jar is only packed again when its classes change), but doesn't fail.

    tests/stamp/run.sh path/to/trackeditor.jar

It needs no screen, no network and nothing outside the repository but the JDK's
`jar`. It exits 0 when every check passes and 1 when one fails.
