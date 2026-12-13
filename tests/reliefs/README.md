# Building lines check

Checks that the building lines the track has come too near since they were made
(`BuildingReliefs.tooNear`) are found. The editor leaves those out of the relief file
when it saves the track: a line across a side's outer edge stops trackgen ("EasyMesh
cannot recover the boundary side"), which happens when the track's sides move after
the elevation map was made (Import features widening a side out to its barrier, say).
The check fails when, on the test oval,

- a building line across the right side's outer edge isn't found too near;
- one less than `BuildingReliefs.CLEAR` (2 m) from it isn't found too near;
- one well clear of it is;

and, given a track whose relief file has building lines, when a line the track
checker says crosses the terrain's edge isn't found too near.

Run it with the editor's jar (the libraries next to it are used too):

    tests/reliefs/run.sh path/to/trackeditor.jar [path/to/track.xml]

It prints each check and `ok`, or `FAILED` and how many failed (exit status 1).
