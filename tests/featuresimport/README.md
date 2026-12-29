# The barriers' section of a command file

`FeaturesSectionCheck` checks the `[osm features import]` section both ways: as
the features import writes it (`utils.geo.FeaturesImport.section`, the barriers'
report's "To run it again", which the editor's Features from OpenStreetMap and the
import command both write), and as the import command reads it
(`OsmTrackImport.FeaturesSettings`, with `then barriers = yes`). It does so for
CSR with and without its experimental preference, Speed Dreams and TORCS, each
track's options changed from the dialog's first ones where the track has them. It
fails when:

- the section has a value whose name the command doesn't know
  (`FeaturesImport.NAMES`), has one twice, or has them out of `NAMES`' order;
- the command doesn't read back every option the section was written with, as it
  was;
- the command takes a value that isn't what its name needs (a fit for the zipped
  corners that isn't one, a number out of its range, an elevation source that isn't
  one), an option the track can't have (CSR's experimental ones without the
  preference, among them the guard rails' fences, the barriers in front of another
  and the segment ends at barriers; marshal posts without objects; no barrier where
  TORCS has no style for it), a game or experimental preference other than the
  track's import's, or a name it doesn't know;
- an option the command leaves as the dialog has it at first
  (`FeaturesImport.Settings`) isn't as the dialog has it
  (`FeaturesImport.available` and `defaultOn`): on only where the track can have
  it and it's on at first, the walls on for every game.

    tests/featuresimport/run.sh path/to/trackeditor.jar

It needs no screen and nothing outside the repository. It exits 0 when every check
passes and 1 when one fails.
