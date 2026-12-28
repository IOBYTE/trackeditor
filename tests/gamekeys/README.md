# What the games don't read

`GameKeysCheck` checks what Check says about the keys and sections of a track file
that the game in use doesn't read. `GameKeys` has the names each game reads from a
track file, found in its source code (`GameKeys.main` finds them again from a
game's `src` folder); `TrackLoader` reports with them, for each game, the keys and
sections the editor doesn't read that the game doesn't either (or that the game
reads a key of the same name, so saving may remove something it uses), and the ones
saving keeps that the game doesn't read. It fails when:

- a game doesn't read its track files' main sections and keys, or reads the
  surfaces' colors (color R1, G1, B1), which no game does, or the Georeference,
  which only TORCS does.
- a list's item (a segment, a surface, a camera...) counts as one of the game's
  names, so an item with an odd name would be reported.
- a key that neither the editor nor the game reads isn't said to be read by
  neither, or one the editor doesn't read whose name the game reads isn't said so.
- the surfaces' colors, which saving keeps, aren't reported once, with their three
  names and how many there are.
- what the editor keeps for itself (Export ACC's settings, CSR's Georeference, a
  side's barrier locked) is reported as not read by the game.
- a message about sections the game doesn't read doesn't count them and their keys.

It reads a copy of the track with a few keys and sections added, for each game.

    tests/gamekeys/run.sh path/to/trackeditor.jar tests/check/cases/clean-csr/oval/oval.xml

It needs no screen, no network and nothing outside the repository. It exits 0 when
every check passes and 1 when one fails.
