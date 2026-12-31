# Pit inputs from OpenStreetMap

`PitInputsCheck` checks `utils.geo.OsmPitInputs`: what the pit generator
(`utils.circuit.PitGenerator`) adds pits with from what OpenStreetMap has beside a
track, for pits without the experimental borders Fit the Lane needs. It runs on the
checker's oval, with made-up pits in place of a download, adds them, and fails when:

- pits across the start line aren't moved the least they can be (earlier or later,
  their entry and exit left where they are) for the line to be a whole number of pits
  from the first, as trackgen needs, or that isn't said; or they're moved with CSR's
  experimental preference, whose trackgen doesn't need it;
- the entry, pits and exit aren't where OpenStreetMap has them otherwise (within 2 cm), or the
  game wouldn't place the number of pits there should be: for CSR (with and without
  the experimental preference), Speed Dreams and TORCS (whose pits end with the last
  pit), on the right across the start line, and on the left after it;
- a barrier with a style of its own along the pits loses its width or height, or the
  generator's settings aren't kept with the track's pits, for the pits dialog;
- the side, or the speed limit and its units (without any the games read meters per
  second), aren't set, or the surfaces and borders aren't the pits dialog's defaults;
- the number of pits or the speed limit asked for isn't used; pits that don't fit
  aren't made shorter, with 1 m after them for the stop buildings segment;
- without pit buildings, or with one too short for a pit, the pits aren't where the
  pit lane runs beside the track;
- an entry in a spiral, which can't be split just anywhere, isn't put at the spiral's
  nearer end, or places aren't right past a spiral: the pit generator measures it as
  the game drives it, not by its formula's length, which is longer;
- Fit the Lane doesn't split a spiral at the step nearest where it's asked to;
- it doesn't say why pits can't be added: no lane beside the track, the pits, the
  entry or the exit detached or made up, longer than the lap, no room for a pit, or a
  surface the track can't use.

    tests/pitinputs/run.sh trackeditor.jar tests/check/cases/clean-csr/oval/oval.xml
