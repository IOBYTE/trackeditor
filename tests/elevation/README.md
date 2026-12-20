# Elevation data check

`ElevationCheck` checks, offline with made-up sources, how fine the import's elevation
data is and what it's used for:

- each height says how far apart the data it came from has its samples: the source's
  own, or a coarser one's where the source fills in from it;
- the finest data there is is used: where the chosen source has none, or only coarser,
  a finer source's (GeoTIFF or points), and a source that doesn't answer is passed
  over; the credit names every source used;
- a track level across (no banking) keeps its climbs and dips;
- data coarser than 5 m isn't used for banking (at 5 m it's the user's choice);
- with data 5 m apart or coarser, the center line's heights are sampled too: a track
  level across has them at both its edges;
- MASE's Lombardy LIDAR (1 m, a height at a time): its map service's answer is read
  (its height, none where it says NoData), it covers Monza and Milan but not Turin,
  Bologna or Lugano, and TINITALY stays the best source there (an elevation map's)
  while MASE's is the finer one the edges take;
- at a bridge whose deck the fine data has a hole under (filled from coarser data a
  gentle step off), the bridge's span takes in the filled points, and once the heights
  are straightened across them they aren't counted: the data's spacing is the fine
  data's again.

The check fails when any of these doesn't hold.

    tests/elevation/run.sh path/to/trackeditor.jar

It prints a line for each check (`ok` or `FAILED`), then `ok` or `FAILED n`, and
exits 0 when everything passes.
