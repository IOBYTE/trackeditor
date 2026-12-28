# The elevation map's section of a command file

`MapSectionCheck` checks the `[elevation map]` section both ways: as the elevation
map's Generate writes it (`utils.geo.ElevationMapJob.section`, the map's report's
"To run it again", which the editor's Generate Elevation Map and the import command
both write), and as the import command reads it (`OsmTrackImport.MapSettings`, with
`then elevation map = yes`). It does so for every elevation source, with the ground
flat under the buildings and without, and with no buildings downloaded (the
section then says `buildings = no`). It fails when:

- the section has a value whose name the command doesn't know
  (`ElevationMapJob.NAMES`), has one twice, has them out of `NAMES`' order, or
  leaves one out;
- the command doesn't read back the source and the buildings the section was
  written with;
- the command takes a source that isn't one (by its id, or its name as a project
  has it), a buildings value that isn't yes or no, or a name it doesn't know;
- a section with no values doesn't leave the source and the buildings as the
  dialog has them at first.

    tests/elevationmap/run.sh path/to/trackeditor.jar

It needs no screen, no network and nothing outside the repository. It exits 0 when
every check passes and 1 when one fails.
