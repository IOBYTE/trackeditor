# Zipped sides through the split off the ground

`ZippedFitCheck` checks that the features import's split off the ground
(`FeaturesImport.fit`, CSR, experimental) leaves a hairpin's zipped sides as the
side heights gave them. After splitting a segment where its side's edge leaves the
ground, the import gives the other sides their heights again. The zipped sides
aren't among them (split on one leg only, the seam's corners wouldn't be the other
leg's), and they used to be sloped to the heights of the sides either side
instead (`BarrierSides.sideHeights`' taper): their heights were as high as the
ones beside them where they meet, as a zipped side's are, which the taper took
for sides it had given heights itself. They came out flat where they meet and
with none in the middle, a hump in the barrier down to the road's level. An
import of COTA left the inside barrier of Turn 1 1.4 m above the ground that way.

It runs on a copy of the track in memory, with the experimental preference on:

- the track's second segment is split in three, and those three's left sides are
  taken for zipped sides (a plan's exact sides, as the zipper has them); every
  other side follows a barrier;
- the ground is 1.5 m below the road, with a bump of a metre under the middle of
  the first segment's right side's outer edge;
- the sides get their heights as the import gives them
  (`BarrierSides.sideHeights` with the plan), then are split off the ground as the
  import splits them (`FeaturesImport.fit`, called by reflection: it's private).

It fails when:

- the zipped sides don't get the ground's heights, or aren't as high as each other
  where they meet;
- given the other sides' heights again as the split did before it kept the zipped
  ones (`BarrierSides.sideHeights` without them kept), the zipped sides don't come
  out flat where they meet, with none in the middle one (the check would prove
  nothing), or Check doesn't report the hump (its flattened sides);
- the bump splits no segment (the sides wouldn't get their heights again);
- after the split off the ground, a zipped side's heights aren't as they were, or
  Check reports a hump.

    tests/zippedfit/run.sh path/to/trackeditor.jar path/to/a/version-4/track.xml

The track only needs to be a version 4 CSR track of four segments or more with
sides (the checker's test oval will do). The track's files aren't changed. It needs
no screen and no network. It prints a line for each check (`ok` or `FAILED`), then
`ok` or `FAILED n`. It exits 0 when every check passes, 1 when one fails, and 2 when
it can't run (`FeaturesImport.fit` or its `plan` not found, among others).
