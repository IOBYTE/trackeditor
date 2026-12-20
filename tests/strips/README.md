# Side strips check

`StripsCheck` tests a side's strips (`utils.circuit.SideStrip`, CSR, experimental). A side is cut across into slices, each with a surface of its own. The first slice, next to the border, is the side's own surface. The strips follow it outwards in order, and the last one ends at the side's outer edge. In the track file they are a `Strips` section inside the side's section:

```xml
<section name="Right Side">
  ...
  <section name="Strips">
    <section name="1">
      <attnum name="start width" unit="m" val="3.0" />
      <attnum name="end width" unit="m" val="3.0" />
      <attstr name="surface" val="asphalt-pits" />
    </section>
    <section name="2">
      ...
    </section>
  </section>
</section>
```

The editor reads them from CSR version 4 tracks. It draws, checks and saves them only when "CSR: variable-width track and borders (experimental)" is on in Preferences. A strip that has only one width keeps that width along the whole segment. A segment's strips don't carry on to the next segment.

What it checks, on a copy of the track in memory (the track's own files aren't changed):

- one width holds at both ends, and a copied side has its own strips;
- each strip gets an outline drawn inside the side;
- they are saved as numbered sections, read back the same, and nothing is left unread;
- the checker says nothing when they fit;
- with the preference off they're still read, the checker says they won't be saved, and they aren't saved;
- the checker reports strips that are too wide (cut off at the side's inner edge), a negative width, a missing width, a missing surface, and a surface the track doesn't have.

```
java -Djava.awt.headless=true -cp <tests>:<build>:<jars> utils.StripsCheck <cars-sports-racing>/data/tracks/development/cota
```

Exit codes: 0 all ok, 1 a check failed, 2 it couldn't run (not a version 4 track, or no segment whose sides are both over 2 m wide).

# Ground strips check

`GroundStripsCheck` (package `utils.geo`) gives a track's sides the surfaces of the ground across them, as Import features does with CSR's experimental preference on (`RoadSurface.sideStrips`). The ground comes from the track's own download in `source/osm_barriers.json`: its surface areas and its run-offs. A run-off painted red gets red asphalt (`asphalt-red`). It all happens in memory and prints what the sides get.

The method:

- At each segment's start and end, it looks at the ground across the side every 0.1 m, from the inner edge out, taking the smallest area at each place.
- Ground no area covers goes to its neighbour, and so does a strip narrower than 0.3 m.
- The two ends are paired as sequences of surfaces.
- The innermost ground becomes the side's own surface, and the rest become its strips, out to its edge.

The check fails when a strip is narrower than 0.3 m at both ends, or when the checker says anything new (for example, strips wider than their side). Surfaces not found are ignored, because the game's data isn't loaded.

```
java -Djava.awt.headless=true -cp <tests>:<build>:<jars> utils.geo.GroundStripsCheck <cars-sports-racing>/data/tracks/development/cota [segment names to print...]
```

Exit codes: 0 ok, 1 a check failed, 2 there's no download.
