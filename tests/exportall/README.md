# Export All without a window

Checks making a track's 3D files as the editor's Export, All does, from the command
line: the import's last step (`then export all = yes`) and the export command
(`java -jar trackeditor.jar export import.txt`), both with `import.txt`'s
`[export all]` section (`utils.TrackExport`, `utils.OsmTrackImport`).

    tests/exportall/run.sh path/to/trackeditor.jar path/to/a/track.xml

- the commands each game's .ac, .acc and raceline exports run, with the track's and the
  project's options: the editor's window runs the same ones;
- the section's mistakes, each said with its line before anything is done, a game's bin
  folder without trackgen among them, and a file without `then export all` exports nothing;
- runs of the export command on a copy of the track, with shell scripts standing in for
  `csr-trackgen` and `csr-accc`: the files made, the report, the 3D file's name in the
  track's file (the rest of it stays byte for byte), errors after which trackgen still
  ends with exit status 0, a file that isn't written anew, a crash, the time limit, and a
  track with no elevation map.

The runs are left out on Windows, which can't run the scripts. The real trackgen and the
import's own export aren't run: that needs a game and a download.
