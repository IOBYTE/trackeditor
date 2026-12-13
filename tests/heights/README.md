# Heights check

`HeightCheck` checks the heights' smoothing spline and the heights the fit gives the
track:

- a noisy hill: the spline keeps within its tolerance of every height and takes most
  of the noise out;
- Algarve (`algarve_edge_heights.csv`: its edges' heights from DGT's 0.5 m lidar,
  every 2 m round the lap, as an import saved them): fitted with the heights a spline
  within 5 cm of the lidar, the built track's edges (as the game has them) keep within
  10 cm of the lidar everywhere (the spline's 5 cm, the segments' 5 cm of it), and its steepest grades within a
  percent of the lidar's (−15% and +9.5% over 10 m); the old 20 m smoothing loses more
  than 1.5% of the steepest drop and is 30 cm off somewhere.

The check fails when any of these doesn't hold.

    tests/heights/run.sh path/to/trackeditor.jar path/to/any/track.xml

The track file only gives the game's settings for building the track (any CSR track
will do). It prints a line for each check (`ok` or `FAILED`), then `ok` or `FAILED n`,
and exits 0 when everything passes.

The heights are MDT 50 cm (Direção-Geral do Território, CC BY 4.0).
