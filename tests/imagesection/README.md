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
- a section with no values doesn't leave them as the dialog has them at first;
- USGS's NAIP isn't the next source after USDA's (it's what fills in where USDA's
  has none, or doesn't answer);
- USGS's NAIP's finest pixels aren't 0.3 m, or aren't what Get image asks for at
  first (NAIP is flown at 30 cm in some states, 60 cm in others), or a section
  naming it as it was before ("USGS NAIP, about 1 m (United States)") doesn't find
  it.
- A region's own source isn't the first at a track in it (Hockenheim, the
  Nuerburgring, the Lausitzring, the Sachsenring, Imola, Mugello, Lime Rock, Palmer,
  Watkins Glen, Mid-Ohio, VIR, Sonoma, Calabogie, Mont-Tremblant, Gilles Villeneuve,
  Bilster Berg, the Slovakia Ring, the KymiRing, Interlagos, the Autodromo Oscar y
  Juan Galvez, Spa, the Red Bull Ring), before the wider sources round it; or a place
  outside them (Strasbourg, Road Atlanta, Napa, Honolulu, the Hungaroring, Donington)
  gets one other than France's, USDA's NAIP (USGS's in Hawaii, where USDA's has none)
  and Sentinel-2's newest year; or at Misano, where Emilia-Romagna's own 2022 flight
  has no image, the next source isn't AGEA's 2023.
- The world's sources (Sentinel-2's years, two of them) aren't saved as
  `background-sentinel2.jpg` at first, or another source isn't saved as
  `background.jpg`.

    tests/imagesection/run.sh path/to/trackeditor.jar

It needs no screen, no network and nothing outside the repository. It exits 0 when
every check passes and 1 when one fails.
