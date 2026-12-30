# Cuts check

`CutsCheck` checks that a segment is split where a cut asks (`SegmentCuts.split`,
as importing OpenStreetMap's features splits the track). The import measures the
track along the middle of the road, step by step, and a hairpin's zipper puts its
cuts on lines part way through a step. The split has to make a segment end on that
line, or the corners the zipper shares between the hairpin's two legs come apart.

The middle of the road runs off the segment's centre line wherever the road's two
half widths change unevenly along it, while a segment is split by how far along its
centre line. Measured as a fraction of the whole segment, such a cut lands off the
line: up to a quarter of a metre on an arc whose left half widens by 4 m. So the
split finds the step the cut is in, and how far through that step it is.

On a copy of the track in memory, for each of:

- every arc's left half widening by 4 m along it, its right half as it is;
- the arcs as they are;
- every arc 15 m round, its steps' straight lines that much shorter than their arcs;
- the straights;

it cuts each segment of 2 steps or more on a line 0.37 of the way through its middle
step, and checks that on both hands the split leaves a segment end within 1 mm of
where that line meets the side. (A spiral can only be split where its steps meet:
the zipper splits those first, so they aren't checked here.)

It also checks that the splits don't move the track along: every segment's start,
and the lap's end, within 1 mm of where the along measure had them before. The
measure (`Segment.stepLength`) adds each step's length along its arc, so a step
split in two measures the same as before. Measured straight between the steps'
ends, as it was, a split segment measured longer, and the track after it moved
along: by 4 cm for two splits in an arc 15 m round, and by 2 cm past the Algarve's
zippers, so the zippers' distances in one round didn't match the next's.

`run.sh path/to/trackeditor.jar path/to/track.xml` runs it on a version 4 track with
arcs and straights of 2 steps or more, such as
`tests/check/cases/clean-csr/oval/oval.xml`. The track's files aren't changed.
