# Hairpin seam tests

`run.sh path/to/trackeditor.jar path/to/track-folder` runs the import's hairpin
zippers on a track, as importing OpenStreetMap's features does (zip, split and join
segments, until the zippers need no more), and checks what they give:

- the zippers settle within the import's rounds, and none fails;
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
  for surfaces and textures, which come from running outside the game's folders.

The track folder needs the track's XML (named as the folder) and
`source/osm_barriers.json`, and `source/invisible_barriers.json` if it has drawn
invisible barriers. The import's other steps (road widths, kerbs, run-off, side
heights fitted along the barriers, untangling) aren't run: only the barrier plan, the
zippers and the sides' heights, on the track as it is.

`run.sh ... --update` writes the expected warnings again from this run. Review the
change first: a warning that wasn't expected is what the test is for.

`expected/aut-dromo-internacional-do-algarve.txt` is the Algarve circuit's warnings
with the seams aligned, before their sides were given the ground's heights
(2026-12-11).
