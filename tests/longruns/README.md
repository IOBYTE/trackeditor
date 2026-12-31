# Two parts of a track beside each other for a long way

`LongRunCheck` checks that the features import's zipper (`Zipper.zip`, CSR,
experimental) gives up on two parts of a track that run beside each other with no
barrier between them for more than `Zipper.TOO_LONG` (500 m, out and back). It took
them for one long hairpin, and looking for its zipper ran out of stack or memory: the
import of Jeddah failed that way, 4.5 km out along the shore and back. Check says
barriers need to be added there (its `missing-barriers` check, tested in
`tests/check`).

It fails when:

- the long oval's two straights aren't given up on, or anything is cut, joined or
  zipped for them;
- they're among the hairpins that failed (an import may fit those again);
- they're still given up on with a barrier between them;
- the short oval's are given up on, or aren't worked on at all;
- anything is zipped on a track with no barriers beside it.

    tests/longruns/run.sh path/to/trackeditor.jar path/to/long/track.xml path/to/short/track.xml

The tracks are the checker's cases `barriers-missing-csr` and
`barriers-missing-short-csr`, ovals 726 m and 366 m round. Their files aren't
changed. It needs no screen and no network. It prints a line for each check (`ok` or
`FAILED`), then `ok` or `FAILED n`. It exits 0 when every check passes, 1 when one
fails, and 2 when it can't run.
