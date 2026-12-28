# The background image's section of a command file

`ImageSectionCheck` checks the `[background image]` section both ways: as Get
image writes it (`utils.geo.BackgroundImageJob.section`, the image's report's "To
run it again", which the editor's Get Background Image and the import command both
write), and as the import command reads it (`OsmTrackImport.ImageSettings`, with
`then background image = yes`). It does so for every image source, and for the
user's own image with each of its coordinates. It fails when:

- the section has a value whose name the command doesn't know
  (`BackgroundImageJob.NAMES`), has one twice, or has them out of `NAMES`' order;
- the command doesn't read back the source, the own image and its coordinates,
  the margin, the pixels and the file the section was written with;
- the command takes a source that isn't one, an own image that isn't given or
  isn't a file, coordinates that aren't one of the dialog's, an own image or its
  coordinates with another source, a margin or pixels out of range, or a name it
  doesn't know;
- a section with no values doesn't leave them as the dialog has them at first.

    tests/imagesection/run.sh path/to/trackeditor.jar

It needs no screen, no network and nothing outside the repository. It exits 0 when
every check passes and 1 when one fails.
