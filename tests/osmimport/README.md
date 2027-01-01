# What the OpenStreetMap import dialog keeps

`OsmImportCheck` checks what `gui.OsmImportDialog` keeps for the new track and its
report. It fails when:

- the report's command file's section (`importParameters`, "To run it again")
  doesn't say whether the heights bank the track (`banking`: the dialog asks when
  the elevation data is at the limit for banking), or leaves out the new project
  the import was made as (`project name`, `project category`, `project
  subcategory`, `project version`, `project folder`, `project author`, `project
  email`, `project copyright`, `project description`, each on one line, and
  `track name`), or names the elevation source the heights were asked of other
  than by its id (`elevation source = usgs-3dep`, `ElevationSource.find`), with its
  name and the sources the heights came from in a comment;
- the section leaves out one of the dialog's controls (it then names it in a
  comment at the end, "also in the dialog, not in this list"), so a control added
  to the dialog and not to the section is caught; or the shared section
  (`CommandSection`, which the features import's section uses too) doesn't name a
  control left out that way, or names one that's in it;
- the bridges and tunnels it downloaded (for the heights across them) aren't
  written as `osm_crossings.json` once it's closed. Import closes the dialog
  before the editor keeps its downloads in the new track's source folder
  (`EditorFrame.createImported`, `OsmImportDialog.saveDownloads`), so what the
  dialog forgot on closing never reached the track, as happened until it stopped
  forgetting them;
- with OpenStreetMap's servers not answering, the bridges and tunnels aren't the
  newest an import of the same circuit before kept with a track (in the folders
  `setTracksFolders` gives), or another circuit's are used.

    tests/osmimport/run.sh path/to/trackeditor.jar

It makes the dialog (never shown), so it needs a screen: without one (a headless
Java) it says it skipped and passes. It writes to a temporary folder and deletes
it. It exits 0 when every check passes and 1 when one fails; `build_release.sh`
runs it on the jar it builds.
