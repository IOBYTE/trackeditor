# Pits from OpenStreetMap

`run.sh path/to/track-folder` prints the pits OpenStreetMap has beside a track
imported from it (`utils.geo.OsmPits`). It's read only: the track isn't changed. It
uses the editor as Eclipse builds it (the classes beside the sources); give the
editor's jar or classes folder first to use another: `run.sh path/to/editor
path/to/track-folder`. On Windows quote a path with backslashes, or use forward
slashes:

    tests/pits/run.sh "C:\Users\Bob\cars-sports-racing\data\tracks\development\algarve"
    tests/pits/run.sh C:/Users/Bob/cars-sports-racing/data/tracks/development/algarve

It reads the track's XML and the downloads the import kept in its `source` folder:
`osm_raceways.json` (the pit lane: raceways named as one, or tagged
`service=pit_lane`, `raceway=pit_lane`) and `osm_barriers.json` (the buildings beside
the lane, and any wall between the lane and the track).

It reports which side the pit lane is on and how wide it is, where it leaves and
joins the track (entry, exit), where it runs alongside the track at about one
distance, other entries or exits on the lane, the speed limit, the pit buildings
(and how many 15 m pits they hold), how much of the pits has a pit wall, and the
same as Properties > Pits and its pit generator would have it: entry, start, end
and exit segments, and the entry length, pits offset, pits length and exit length.

## Fitting the lane to the outline

`run.sh --fit path/to/track-folder` (the editor's jar or classes first, as above,
to use another) fits the track's pit lane to OpenStreetMap's outline in memory, as
the pits dialog's Fit the Lane does (`utils.geo.PitLaneFit`), prints what it did, and
runs Check on the track before and after. It fails (exit 1) when the fit couldn't
be done (a pit lane without an outline, say) or Check says anything new other
than its notes on where the last pit and the finish line fall for the pit boxes'
texture. The track's files aren't changed.

    tests/pits/run.sh --fit C:/Users/Bob/cars-sports-racing/data/tracks/development/cota

The lane is the pit side's side the whole way: the border is the gap between the
road and the lane (the pit wall in it as a run-off wall), the side the lane and,
away from the stalls, the grass out to a guard rail just past it. A run-off the
track has on the pit side stays: the border is the run-off (out to the pit wall)
and the side runs from its edge to the lane, the track before and after the lane
left as it is. Along the stalls the side reaches the front of the pit buildings
(the game builds them at its outer edge), and the pits reach from the box line (a
line painted along the lane, else where the lane widens) out to it. Where the lane
cuts across the inside of a curve, past its center, the sides stop short of the
center and of each other: the report says for how much of the lane. The lane is
level across between its ends, whatever heights the side had (the barriers'
import's, the ground's at the barrier it reached); at its ends it keeps the
track's beside it, so there's no crack. Away from the stalls, a barrier the fit
moves more than 2 m from where it stood, with no rail at the lane's edge, isn't
the lane's: the side gets none there (an invisible barrier, as the barriers'
import gives a side with no barrier beside it). The report says how many of
each. Of the
development tracks only COTA has an outline for its pit lane; the older Austin
imports (`austin`, `austin7`, `austin8`) do too, and also fit with nothing new.
