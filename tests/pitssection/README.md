# The pits' section of a command file

`PitsSectionCheck` checks the `[osm pits import]` section both ways: as Fit the
Lane writes it (`utils.geo.PitsJob.section`, the pits' report's "To run it
again", which the editor's pits dialog and the import command both write), and as
the import command reads it (`OsmTrackImport.PitsSettings`, with `then pits =
yes`). It fails when:

- the section has a value whose name the command doesn't know (`PitsJob.NAMES`),
  has one twice, or has them out of `NAMES`' order;
- the command doesn't read back the raceways and barriers the section names, how
  many pits and the speed limit; or reads a section with no barriers (no
  features' download), or no number of pits or speed limit (OpenStreetMap has
  none), as having them;
- the values Fit the Lane takes from OpenStreetMap itself (the side, the entry
  and exit, ...) aren't in the section's comments, as the report has them;
- the command takes a number of pits that isn't a whole number of 1 or more, a
  speed limit that isn't a number from 1 to 1000 km/h, an empty raceways or
  barriers, or a name it doesn't know (or one twice);
- a section with no values, or empty pits and speed limit, doesn't leave them as
  the dialog has them at first: the downloads in the track's source folder,
  OpenStreetMap's number and speed limit;
- a download named by its path in the track's folder isn't looked for there, or
  one with a full path isn't taken as it is.

    tests/pitssection/run.sh path/to/trackeditor.jar

It needs no screen, no network and nothing outside the repository. It exits 0 when
every check passes and 1 when one fails.
