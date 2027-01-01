# Downloads check

`run.sh` checks the editor's downloads: `utils.geo.Web`, and the classes that use it.
Each service is pointed at an HTTP server the check starts on this computer, so no
internet is needed and no real service is asked. It uses the editor as Eclipse builds it
(the classes beside the sources); give the editor's jar or classes folder to use another:

    tests/web/run.sh
    tests/web/run.sh C:/Users/Bob/trackeditor/trackeditor.jar

It takes about three and a half minutes. Web's own pauses between tries (2 and 4 s) and
a busy server's waits (1 s each) are part of what's checked, so they can't be skipped.

Exit codes: 0 all ok, 1 a check failed, 2 it couldn't run (no editor classes, or it
couldn't start a server on this computer).

## WebCheck: Web itself

- Cancelling: `Web.Cancelled`, `isCancelled` (through a SwingWorker's
  `ExecutionException`; an interrupt; not a socket timeout, and not a message saying
  "cancelled"), `check`, and `sleep` stopped by `cancelAll()` or an interrupt.
- The download methods: `get` waits out a busy answer (HTTP 429) and tries an HTTP
  503 3 times; `getOnce` doesn't wait; `getOnceWaitBusy` waits but tries once; `post`
  with its own number of tries; an HTTP 404 isn't asked for again; `post`, `postJson`
  and `getRange` send and get what they should.
- `exchange`: a redirect isn't followed, its headers (two cookies) come with it, the
  headers given are sent, a form is POSTed, an error page comes rather than being
  thrown, a busy answer is waited out, an interrupt stops it.
- Stopping a download waiting for its answer (the server takes 10 s): an interrupt,
  `cancelAll()`, and a pool's `shutdownNow()` stop it at once; `cancelAll()` stops a
  60 s busy wait; nothing is left active, and the interrupt watch thread ends.
- `tooSlow`: HTTP 502, 503, 504 and timeouts (a real read timeout too), not other
  codes, a 500 saying it timed out, a cancel or an unknown host.
- Connecting: a connection that can't be made in time, a refused one and an unknown
  host are `notConnected`, not timeouts and not too slow, each with its own
  `describeError`; `get` tries 3 times. The server for this never takes its
  connections, so once its queue is full the next one can't be made. Some systems
  refuse such a connection instead of leaving it waiting: the check then says it
  skipped that part.
- Cancelled while connecting (which can't be stopped): when the connection then gets
  through, nothing is sent and the download ends at once.
- A POST whose connection closes before an answer is sent once: Java doesn't send it
  again by itself (`sun.net.http.retryPost` is off; Web's own tries ask again).
- Errors: `statusCode`, `describeError` and `serverSaid` through a caller's exception
  wrapping Web's (a message saying "HTTP 404" isn't a 404); a server that doesn't send
  parts of files is asked once; `getRange` doesn't pause after its last try;
  `describeError` on a busy service, waited out or not.
- `getRange` waits out busy answers as `get` does, for as long as the service asks, and
  gives up after as many.
- `wasBusy`: this thread's last download only; waiting for the busy time another
  download was told counts.
- Compressed answers: plain, gzip, zlib and bare deflate all come whole; only gzip
  is asked for; an empty answer is empty; a compressed error answer's text is read.

## WebUsersCheck: the classes that use Web

- Overpass (`Raceways.overpass`): an interrupt in the wait between rounds stops it at
  once. Busy, refusing and never-answering servers are `tests/overpass`.
- The Environment Agency's LiDAR (`ElevationSource.EA`): its service still busy after
  waiting gives Web's message, still an HTTP 429 to those that ask; a tile it hasn't
  (HTTP 404) is "no survey here".
- TINITALY: the WCS's exception (HTTP 400) is in the message.
- Open Topo Data: used up (HTTP 429); progress saying stop; all the heights when it
  goes on; an interrupt in the pause between requests stops it at once.
- Imagery (`Imagery.Export`): a piece too big for the server (HTTP 502) comes as four
  smaller ones; progress saying stop.
- USGS's heights (`EdgeHeights.usgs`): batches too big (HTTP 413) are halved until all
  the heights come; progress saying stop.
- A server that can't be connected to: Imagery's piece isn't asked for in quarters,
  and USGS's batch isn't halved; each gives up after its one try.
- DGT's downloads (`Dgt.download`, its requests through `exchange`): a file, its
  cookie sent back the next time, a spent address, a redirect away from https, an
  error page (its status to those that ask), a busy answer, an interrupt. The
  sign-in itself only goes to DGT's own https site, so it isn't checked here.

The downloads the elevation sources keep go to a home folder of the check's own,
deleted after, not `~/.trackeditor`.

## ImageryPiecesCheck: a background image from an image server

An image server's background image (`Imagery.Export`) asked for piece by piece and
turned to the track as each piece comes in (`Imagery.Warp`), from a server whose
pixels' colors are a function of where they are, in COTA's frame (turned 128 degrees from
north):

- At 0.6 m the image is the same as the whole box round the area turned at the end
  (the way it was), to a color step: the server's box is written to a millimeter, so
  a pixel's center on a step of its colors may round either way. Also from a server
  too slow for pieces over 700 pixels, which are asked for in quarters, each with
  its border.
- At 0.22 m the whole box is too many pixels (over 100 million), but the area's own
  image is made: no gray left, only the pieces the area needs asked for (progress
  counts them), and the server's colors where it has them.
- Progress saying stop stops it.
- A server with a placeholder where it has no image (a checker of black and white
  squares, as TxGIO's StratMap sends), and in a strip beside that when asked for
  coarser than its full resolution: at 0.3 m its pieces with the placeholder are
  asked for again at that and made smaller (the strip comes, and only those pieces
  are asked for again); at 0.22 m none are. Where it has no image the image has holes
  (gray), filled from the next source (`Imagery.fillHoles`), and the rest is the
  first source's.
- A WMS of a region (`Imagery.Wms`), with no image outside it (white there, as a
  state's map is, unless asked for PNG with no color there), and an image server of
  the same region that says it can send no color where it has none
  (`Imagery.Export.clears`, an ArcGIS export's PNG32 and transparent): its coarse map
  of the area (256 pixels) is asked for once, its pieces inside the region as JPEG,
  those the region's edge crosses as PNG with no color outside it, and those wholly
  outside not at all. No white comes into the image: outside the region it has holes,
  filled from the next source, and the region's is the first's.
- One picture turned to the track (the user's own, or a tile source's) is the same as
  going through every pixel, in Web Mercator and UTM.

It takes about a minute and a few hundred MB.

## ImagerySourcesCheck: what some image sources need besides their pixels

From servers whose pixels' colors are a function of where they are, in COTA's frame:

- Where a server has no image it may send a color of its own, even when asked for
  none there (`Imagery.blanks`): white outside São Paulo, gray outside Buenos
  Aires. An area of it (32 pixels square, or along a side of the picture 4 deep) and
  what's joined to it are holes, and a JPEG's blurred edge round it; a square of it
  20 pixels across isn't. No color (a PNG's transparent pixels) is a hole too.
- A city's tiles (`Imagery.Tiles.blank`, Buenos Aires'), gray outside it, some tiles
  not there (HTTP 404): holes outside the city and where tiles didn't come, filled
  from the next source; a roof of the gray inside the city left as it is.
- A city's WMS (`Imagery.Export.blank`, São Paulo's), white outside it even asked
  for PNG with no color there, answering JPEG as asked: holes outside the city, filled
  from the next source; its white roofs left as they are; near-white left outside the
  city only where a piece's edge leaves a strip of white too narrow to be clear of the
  JPEG's blur (one pixel in a thousand at most).
- A source whose server some computers can't reach falls back
  (`Imagery.Source.fallsBack`): its server not answering (a port nothing listens on),
  the image is all holes (`Imagery.fetch`), all filled from the next source; one that
  doesn't fall back fails; one asked after a source with holes is passed over
  (`Imagery.fillHoles`), and the next asked; stopped, it stops, not falling back.
- Tiles that need a key (`Imagery.Tiles.keyed`, Finland's NLS's), refused without it
  (HTTP 401) or with another (HTTP 403): the key asked for once (`Imagery.Key.asker`),
  asked again when refused, saying so; the one that worked told to the asker (to save
  it) and kept, so the next image asks nothing; with no asker, or one that gives no
  key, it fails, saying where a key is made.

It takes about a minute (the server that doesn't answer is asked three times, in each
of three checks) and a few hundred MB.

`tests/overpass` (Overpass's retries) and `tests/elevation` (the elevation sources'
heights, with made-up sources) are offline too, and also use Web.
