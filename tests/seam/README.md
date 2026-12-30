# Hairpin seam tests

`run.sh path/to/trackeditor.jar path/to/track-folder` runs the import's hairpin
zippers on a track, as importing OpenStreetMap's features does (zip, split and join
segments, until the zippers need no more), and checks what they give. It splits the
segments as the import does (`SegmentCuts.split`, the largest cut first): split any
other way, the segment ends land where the import's don't, and a track the import
saved needs cuts again here that it never needed there.

- the zippers settle within the import's rounds, and none fails;
- once they settle, worked out once more from scratch (without what the rounds before
  found: the mouths carried from round to round), they ask for nothing either. What
  they find has to come from the road and the segment ends that can't move, not from
  ends they made themselves, or a track imported again, or saved and zipped again,
  comes out different;
- with `--settled`, the track as it is needs nothing from them: the first round asks
  for no cut and no join. A track an import has just saved must pass this. One that
  doesn't shows the zippers giving another answer on the track they made than they
  gave while making it (they don't come out the same when the import is run again),
  or the import stopping before they settled;
- every corner the zippers planned is built where they planned it: each side in a
  zipper (both its ends the zipper's) as wide at each end as the zipper made it,
  within 1 cm, after the import's last steps (but at an opening in the barrier,
  where the side keeps its own step). A step after the zippers that moves one
  leaves a hole or a T joint beside it; this names the step's side, not the hole;
- no side in a zipped hairpin narrowed where it reaches its curve's centre by the
  import's last step (`RoadSurface.capSidesAtCentres`): that would move a corner the
  other leg shares, leaving a gap between them;
- in each zipped hairpin, no hole in its sides (closed on a 5 cm grid: a hole joined
  to the outside by a crack is still one), no two sides overlapping by more than
  0.01 m², and no T joint (a side's corner on another side's edge, more than 1 cm
  from that edge's ends);
- the seams one height: where two sides of a hairpin's two legs share a corner, the
  game builds it at one height on both (within 1 cm). The sides' heights are given
  as the import gives them, the ground taken from the track as it was built (its
  road's and sides' corners' heights), so a track imported with heights is needed;
- no side steeper than 70% (rise over width) that wasn't before: a narrow side
  given the heights of wide ones beside it is a ramp;
- the road where it was: its heights within 1 cm, and its edges within 1 cm of
  where they were, past how far a step's straight edge bows from its curve
  (splitting and joining change the steps, not the curves);
- no checker warning more than `expected/<track folder>.txt` lists. That list leaves
  out places, numbers and segment names, which change, and the "not found" messages
  for surfaces and textures, which come from running outside the game's folders. A
  track with no list has its warnings not compared.

The track folder needs the track's XML (named as the folder) and
`source/osm_barriers.json`, and `source/invisible_barriers.json` if it has drawn
invisible barriers. The import's other steps (road widths, kerbs, run-off, side
heights fitted along the barriers, untangling) aren't run: only the barrier plan, the
zippers and the sides' heights, on the track as it is. The sides' heights are given as
the import gives them (the ground's at the barriers and seams), then the corners where
the sides meet are levelled (`BarrierSides.levelSharedCorners`), and the sides that
reach past their curves' centres are stopped short of them, as the import's last step
does (`RoadSurface.capSidesAtCentres`: the zippers' corners must come through it
unmoved). Last, the seams are
checked again without the ground's heights: every side's heights cleared and the
corners levelled again, as the import does with its side heights option off or no
elevation data (with the old 3 m levelling limit, the Algarve's seams failed this by up
to 9 m).

`run.sh ... --update` writes the expected warnings again from this run. Review the
change first: a warning that wasn't expected is what the test is for.

`settled.sh path/to/trackeditor.jar path/to/project-folder [path/to/import.txt]`
imports a track project again from its `source` folder, as its `import.txt` has it
(or the one given, with its project folder replaced: one that doesn't download the
heights, say, to run it with no network), into a folder of its own, then runs
`run.sh ... --settled` on the track that import saved. It shows what the import's
zippers did, from its features report. The project's own files aren't changed. The
import takes a few minutes.

## Finding out why

- `run.sh ... --trace` prints what the zippers did each round, a line for each step
  of each hairpin: whether its sides were clipped (they cross as planned) or zipped (a
  seam between them), the seam's outermost and innermost corners and how many
  between, or why it got no seam; for a zipped one, how many lines the Solver had,
  what it turned down and why (lines crossing, a side folded over, sides overlapping,
  a hole, a corner not shared, a corner past its step's curve's centre: how many of
  each, and the cheapest one's place), the cuts and joins asked for, and why a hairpin
  was left out or failed.
- `run.sh ... --dump folder` writes each hairpin's sides, as they came out, to the
  folder: `left-3367-3581.svg` (each side a quad, coloured blue to red along the
  track so the two legs differ, its segment named at its first step, the road and
  borders grey; holes circled red and overlaps orange, as big as they are, T joints
  magenta dots, corners the zippers planned but built elsewhere cyan, a line to
  where they are) and `left-3367-3581.txt` (each step: its segment, how far along its
  middle is, and its four corners, for a script). A failed hairpin gets them too.
  On the pictures, what the zippers worked out there (`Zipper.Result.sketches`): the
  seam's outermost corner green, innermost blue, its other corners teal, and where
  the cheapest zipper the Solver turned down didn't fit, red dashes.
- With it, a close-up a few metres round each problem (`left-3367-3581-hole-1.svg`,
  `-overlap-2.svg`, `-tjoint-1.svg`, `-planned-1.svg`; 12 of each at most), where a
  crack a few cm wide shows.
- `settled.sh ... --trace` also prints what the import's zippers did each round,
  before the check's; `--dump folder` goes to `run.sh`.
- The import itself writes the same trace, each round added to a file, when the
  editor runs with `-Dtrackeditor.zipperTrace=path/to/file`, for example
  `java -Dtrackeditor.zipperTrace=trace.txt -jar trackeditor.jar import import.txt`.

`expected/aut-dromo-internacional-do-algarve.txt` is the Algarve circuit's warnings
with the seams aligned, before their sides were given the ground's heights
(2026-12-11).

## Shared corners at one height (LevelCheck)

`LevelCheck.java` checks that the sides' corners a hairpin's zipper shares between its
two legs end up at one height after `BarrierSides.levelSharedCorners` (which Import
features always runs), so the game builds no vertical step there, even where the two
legs are metres apart in height (Algarve's hairpins climb up to 9 m between them), and
that corners within 0.6 m of each other at a zipper's nose do too. For each track
given, as it is, it counts those at two heights, levels them, and fails if a step of
more than 2 cm at a shared corner, or 10 cm between near ones, is left:

    java -cp <test classes>:<editor classes and libraries> utils.circuit.LevelCheck path/to/track.xml...

Compile it like `SeamCheck.java`.
