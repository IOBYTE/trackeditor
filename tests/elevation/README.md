# Elevation data check

`ElevationCheck` checks, offline with made-up sources, how fine the import's elevation
data is and what it's used for:

- each height says how far apart the data it came from has its samples: the source's
  own, or a coarser one's where the source fills in from it;
- the finest data there is is used: where the chosen source has none, or only coarser,
  a finer source's (GeoTIFF or points), and a source that doesn't answer is passed
  over; the credit names every source used;
- a source none of whose heights were used isn't credited, and the project still keeps
  the one chosen;
- the DGT's password goes only to the DGT's own hosts, over https;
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

- an elevation map's holes are filled ring by ring as filling the whole grid at a time
  did, to the last bit, in moments for a map half at sea, and it can be stopped;
- Norway's model covers its circuits and the towns near its borders, and not Sweden's,
  Finland's, Russia's or Denmark's;
- each source has its own short id that doesn't change with its name (lower case,
  words joined with hyphens: `usgs-3dep`), and `ElevationSource.find` finds it by
  that id (in any case) and by its name; a command file's section names a source by
  its id.

`BwDgm1Check` checks Baden-Wuerttemberg's DGM1 against a made-up Open GeoData
portal on this computer (its 2 km zips with 1 km squares of XYZ text, as the LGL's
are), with a home folder of its own for what's kept:

- the heights between the meters' middles, to the centimeter (the LGL's coverage
  service rounds them to whole meters), across squares and zips; none where the
  portal hasn't the zip, or the zip hasn't the square;
- only the squares wanted are read out of a zip (its directory from its end, then
  each square's file), each zip's directory once, each square once a session, and
  each kept as the zip has it;
- a server that doesn't send parts of files: the zip whole, kept, and the zips whole
  from then on;
- what's kept (a square's file out of its zip, a zip downloaded by hand) is read with
  no downloads;
- an elevation map's area has the same heights;
- XYZ text: a line that isn't a point is passed over, no data (0) is none.

`WalesCheck` checks the Welsh Government's LiDAR terrain model against a made-up
cloud-optimised GeoTIFF laid out as the real one is (a BigTIFF on the National Grid,
Float32 tiles compressed with Deflate, -9999 for no data, an overview, a list of
where its tiles are too long to read whole with the header) on a server on this
computer:

- it covers Wales (Anglesey Circuit, Pembrey) and is the best source there, but not
  England near the border (Oulton Park, Chester);
- the heights between the pixels' middles on the National Grid; none where the
  model has no data, or outside Wales;
- only the entries of the list of where the tiles are that the tiles read need,
  not the whole list (the real one's is 8 MB);
- asked again in a session, nothing is downloaded;
- an elevation map's area, at the overview as fine as asked for, has the same
  heights.

`CanadaCheck` checks Canada's HRDEM mosaic against made-up tiles laid out as NRCan's
cloud-optimised GeoTIFFs are (BigTIFFs on Canada Atlas Lambert, EPSG:3979, Float32
tiles compressed with LZW, -32767 for no data, an overview, a list of where the tiles
are too long to read whole with the header, named `i_j-mosaic-1m-dtm.tif` by their
square of the 500 km grid) on a server on this computer:

- Canada Atlas Lambert with the datum shift to NAD83(CSRS) puts NRCan's catalog's
  tile corners (its latitudes and longitudes, WGS84) on the tiles' edges, to its 6
  decimals' 0.1 m;
- it covers Calabogie, Mosport and Montreal, not Watkins Glen;
- the heights between the pixels' middles, from the tile of the place's square;
  SRTM's (30 m data) where the tile has no data;
- only the entries of the list of where the tiles are that the tiles read need;
  asked again in a session, nothing is downloaded from the tiles;
- where a square has no tile of its own (404), a neighbour's that reaches into it is
  used (as 5_3, 7_8 and 11_4 do at the mosaic's edges), each tile looked for once a
  session;
- an elevation map's area, at the overview as fine as asked for, has the same
  heights.

`EmiliaRomagnaCheck` checks Emilia-Romagna's LIDAR terrain models against made-up
coverage services on this computer that answer as the region's do (a piece wholly off
a survey's rectangle gets 404, one on it a GeoTIFF on latitude and longitude), with a
home folder of its own for what's kept:

- at Misano, off the newest survey (2025-26, 404) and on 2023-24: 2023-24's heights
  between the pixels' middles, and the oldest (2022) not asked;
- the 404 is kept as the survey having nothing there: asked again, nothing is
  downloaded;
- a service that isn't there (404 for its capabilities too) stops the import with its
  error, rather than taking coarser data.

`Gem15Check` checks Google's GEM-15 terrain model against a made-up bucket on this
computer with one square of it, laid out as the real ones are (a BigTIFF on the
square's UTM zone, Float32 tiles compressed with Deflate, NaN for no data, an
overview):

- a place's square: its ten-degree folder and one-degree square, named by their
  south-west corners as the bucket names them (`m30_m50/wm47sm24` for Interlagos,
  `p40_p0/w8s49` for Hockenheim);
- it's the best source where no national one is (Kyalami), not where one is
  (Hockenheim, Silverstone), and is found by its id;
- the heights between the pixels' middles on the square's UTM zone; none where the
  model has no data, or where there's no square (the sea);
- asked again in a session, nothing is downloaded, and a square that isn't there
  isn't asked for again;
- the model's coordinate system (its EPSG code) and no data ("nan") are read from
  its header;
- an elevation map's area, at the overview as fine as asked for, has the same
  heights, and none in a square that isn't there.

`SaoPauloCheck` checks Sao Paulo's LiDAR point cloud (read with laszip4j) against a
made-up Entwine Point Tiles cloud on this computer laid out as the real one is
(`ept.json`, a hierarchy whose first file sends on to another for part of the tree,
a LAS file a node, SIRGAS 2000 / UTM zone 23 south), its points on a sloping plane:
the ground (class 2) and paving (20), with low objects (19) and buildings (6) above
it, which aren't the terrain:

- it covers Interlagos and is the best source there, not outside Sao Paulo, and is
  found by its id;
- the heights are the plane's (the low objects and buildings left out); none where
  the cloud has no terrain near;
- only the nodes near the places asked about are downloaded, down the tree as deep
  as the points want, and the hierarchy's other file once;
- asked again in a session, nothing is downloaded; in another session nothing
  either (the files are kept);
- an elevation map's area doesn't go as deep (as for 2 m pixels, however fine
  they're asked for), and has the same heights.

`SpainLidarCheck` checks Spain's PNOA-LiDAR (cloud optimized point clouds, read in
parts) against a made-up copy of the Open LiDAR Data collection on this computer
laid out as the real one is: a survey's folder of 2 km tiles (`copc/`, their points
not compressed here) with an index of them (`shp/`: the tiles' outlines and a record
for each with its file name), an older survey too, and the other zones' surveys with
no tiles near. The points are on a sloping plane: the ground (class 2), with trees
(5) and buildings (6) above it:

- it covers the Circuit de Barcelona-Catalunya and is the best source there, not
  outside Spain, and is found by its id;
- the heights are the ground's plane, across two tiles, from the newest survey that
  has the place, the older one where only it has; none off every tile;
- only the tiles near the places asked about are read (their records in the index,
  not the others'), and only their nodes near the places; a page of the hierarchy of
  its own is read;
- each height says which survey it's from and when it was flown: its tile's name, and
  its points' times where they say a day;
- asked again in a session, nothing is downloaded; in another session nothing either
  (the parts read are kept);
- an elevation map's area has the same heights.

`NavarraCheck` checks Navarra's terrain model of 2024 (2 m) against a made-up copy of
IDENA's coverage service on this computer that answers as the real one does (its own
cells, tiled big-endian GeoTIFFs, 3.4e38 for no data, an error off its grid), with a
plane for ground and none past a border:

- it covers the Circuito de Navarra and is the best source there, before PNOA-LiDAR
  (as fine, but older), not outside Navarra, and is found by its id;
- the heights are the plane's, with no step where the squares it's asked for in meet;
  none past the border, where another source's are used and credited;
- asked again nothing is downloaded, and a square kept cut short is downloaded again;
- an elevation map's area has the same heights, and PNOA-LiDAR's past the border (none,
  and said so, when PNOA-LiDAR doesn't answer); all inside Navarra, it isn't asked.

`KeptBridgesCheck` checks the heights across a bridge when OpenStreetMap's servers
don't answer: whole imports (the import command) of a made-up lap over a road in a
cutting, its ground from a made-up copy of Navarra's service:

- the servers answering, the road goes straight across and the bridges and tunnels are
  kept in the track's source folder; not answering, the kept ones are used, and the
  report says so and how old they are;
- with none kept, or another circuit's, the road goes into the cutting and the report
  says why;
- the report says which survey the heights came from and when it was; so do the
  barriers' import's (experimental CSR: the ground's heights along them, and again from
  what's kept) and the elevation map's.

`BridgeKinkCheck` checks where the heights are taken straight across a known bridge or
tunnel whose sides in the ground model aren't steep (`EdgeHeights.bridgeSpan`):

- the ground sagging 1 m over a tunnel (Hockenheim's), or humped 0.4 m under a bridge
  (Mont-Tremblant's): straight across; so is a cutting with steep sides, as before;
- a rolling road, a crest of 110 m radius, heights 10 m apart, 2 cm of noise and a sag
  200 m away are left; so is Algarve's lap (`tests/heights`) with a crossing put at any
  of its points.

`CloudFitCheck` checks the height a point cloud's terrain gives a place (the plane
fitted to the nearest ground points) on made-up ground: a sloping plane, its points at
random places as dense as the surveys' ground points are (PNOA-LiDAR's half a point a
square meter to Sao Paulo's few), their heights with a survey's noise (3 cm), and a
band 6 m wide with no points (a wall or a building's edge beside a track):

- how widely points are spread across their narrowest direction: none for points in a
  line, the side's half for a square's corners;
- with no noise, the heights are the plane's;
- with the noise, no height is more than 0.25 m off the plane, on open ground, or
  beside the band and up to 1.5 m into it: a plane isn't fitted to a few points
  nearly in a line, or all to one side of the place (it tilts with their noise, and
  was up to 9 m off where it reached out).

`EdgeRepairCheck` checks how an edge's heights are put right where only it is off
(`EdgeHeights.putRight`: the import samples the center line too, and an edge whose
height from it is off its usual where the other edge's isn't takes the middle's height
plus its usual), and how each edge's heights are then taken from the middle's with its
crossfall smoothed (`EdgeHeights.smoothCrossfall`: the middle's height plus the edge's
height from it, its median over 20 m each way, then the mean of those over 10 m), on a
made-up lap: 4 km sampled every 2 m, over a hill, the middle
0.1 m above the edges, banked in one corner (one edge up, the other down), with a
centimeter of noise:

- nothing changes where nothing's off: the crown, the banking and the hill are kept;
- an edge off where the other edge and the middle aren't (a 2 m spike, 10 m on a kerb,
  20 m low, across the lap's start) is put right: within 3 cm of the road, 6 cm where
  the road starts or stops banking; nothing else changes;
- left as they are: an edge off for longer than its usual height is taken over (80 m),
  both edges off together, the middle off, and the samples with no height;
- each edge from the middle, its crossfall smoothed: as smooth as the middle where one
  side is rough (5 cm, and 200 m on a kerb wobbling 8 cm), and off the road by at most
  3 cm more than the middle (the crown, banking and hill kept); where the middle has no
  height the edge's own is kept, and an edge with none has none.

The check fails when any of these doesn't hold.

    tests/elevation/run.sh path/to/trackeditor.jar

It prints a line for each check (`ok` or `FAILED`), then `ok` or `FAILED n`, and
exits 0 when everything passes.

`BwDgm1Check`, `SaoPauloCheck` and `SpainLidarCheck` also cut the files kept between
sessions short (in half, by a byte, to nothing), as a download that was cut off used
to leave them: each is thrown away and downloaded again, and the heights are the same.

`CutShortCheck` checks downloads that end too soon, against a server on this computer
that stops sending, and GeoTIFFs cut short:

- an answer with fewer bytes than its Content-Length, or a part of a file shorter than
  was asked for, isn't taken as whole: it's asked for again, and when that one's whole
  it's used; when none is, the download fails and says it was cut off;
- a part that ends at the file's end, a file's last bytes, an answer with no length and
  one sent in chunks are taken as they are;
- a GeoTIFF cut at any length is an IOException (what the callers ask again on, or pass
  over), never another kind of exception, and so is one read a part at a time.

`DoneWithoutCheck` checks what becomes of the heights when one of the services they're
from fails, against made-up services on this computer:

- the source that fills in another's holes: the heights there are come, the holes are
  the next source's or stay, and it's noted for the reports; only no heights at all is
  a failure, and a cancel still stops it (IGN's too, while it's waited for);
- USGS's newer survey not to be had: the piece kept from before it stays and is used,
  and the newer one is asked for again next time;
- MASE's map service sending a page: asked again; an answer that's neither a height nor
  none isn't kept as none;
- the edges and the center line are asked for together, so a finer source that fails
  halfway isn't used for some of them only, and the data's spacing says what's used;
- where the center line's data is coarser than both edges', they keep their own heights;
- a square of a survey that can't be downloaded is noted.

`PieceEdgeCheck` checks the heights where two pieces of a terrain model meet, for the
sources that download it in pieces (TINITALY, Australia's, Norway's, Flanders',
Emilia-Romagna's), against made-up services whose ground is a plane:

- across a piece's edges and its corner the heights are the plane's, with no step (each
  piece is asked for with a pixel or more all round it);
- a piece kept from before they were is used while the service is down, and replaced
  once it's up.

`UsgsFinenessCheck` checks how fine USGS 3DEP's data is said to be (it's lidar at 1 m
in most places, 3 to 30 m where there's none), against a made-up image service and
catalog of the rasters it's made from:

- each height says the finest raster's spacing of those whose outline it's in, so data
  10 m apart isn't used for banking, and a finer source is asked there;
- a piece kept from before its record said so has its record made again, the piece not
  downloaded again; a kept one says the same in another session;
- each height says which survey it's from and when it was, the one the service puts on
  top where two are as fine;
- a catalog that doesn't answer, or that doesn't send all its rasters: 1 m, as the
  source says, and asked again next time;
- heights a point at a time say what their services do; a pixel size in Web Mercator's
  meters is taken as the 3DEP product it is, from Hawaii to the north of Alaska.

`RemoteTiffCheck` checks GeoTIFFs read a part at a time, against made-up ones on a
server on this computer (with a small heap):

- pixels longer across than down: the heights between them are right, at full
  resolution and at an overview;
- the tiles read aren't asked for again, are let go when memory's short, and not while
  an area's heights are still wanted from them;
- Austria's newest edition failing: an older one's heights, noted for the reports, and
  the newest again when it's back.
