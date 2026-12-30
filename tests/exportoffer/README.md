# The offer to make an elevation map

With no elevation map trackgen puts the terrain's border at one height (Border
Height, 0 m when it isn't set), whatever the ground's height is. So the Export
menu's All, All ACC and All ACC raceline offer to make one first, when the track has
none (or its file is gone) and one can be made. `ExportOfferCheck` drives the editor
on the checker's oval and answers its dialogs. It fails when:

- one of the three doesn't ask, or asks after it has written the track;
- Cancel exports, or Export Without doesn't;
- Create One doesn't open Generate Elevation Map, doesn't ask again when no map was
  made, or does when one was;
- it asks for a track that has its map, or one that has no place on the earth.

    tests/exportoffer/run.sh trackeditor.jar tests/check/cases/clean-csr/oval/oval.xml

It needs a screen: without one it's skipped.
