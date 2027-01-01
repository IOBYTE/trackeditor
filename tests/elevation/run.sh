#!/usr/bin/env bash
# Checks how fine the import's elevation data is and what it's used for, Baden-Wuerttemberg's DGM1, the Welsh Government's LiDAR, Canada's HRDEM, Emilia-Romagna's LIDAR, Google's GEM-15, Sao Paulo's LiDAR point cloud, Spain's PNOA-LiDAR, Navarra's terrain model, the heights across a bridge when OpenStreetMap doesn't answer and where the ground sags or humps at one, the heights the point clouds give, how a download cut short is told and asked for again, what becomes of the heights when one of their services fails, the heights where a terrain model's pieces meet, how fine USGS's data is said to be, GeoTIFFs read a part at a time, and how an edge off where the other edge and the middle aren't is put right and each edge's crossfall from the middle smoothed (see ElevationCheck.java, BwDgm1Check.java, WalesCheck.java, CanadaCheck.java, EmiliaRomagnaCheck.java, Gem15Check.java, SaoPauloCheck.java, SpainLidarCheck.java, NavarraCheck.java, KeptBridgesCheck.java, BridgeKinkCheck.java, CloudFitCheck.java, EdgeRepairCheck.java, CutShortCheck.java, DoneWithoutCheck.java, PieceEdgeCheck.java, UsgsFinenessCheck.java, RemoteTiffCheck.java and README.md).
#   run.sh path/to/trackeditor.jar
set -u
jar=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
here=$(cd "$(dirname "$0")" && pwd)
# the editor's jar and the libraries next to it
sep=":"
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) sep=";" ;; esac
# a path as java takes it: Windows' own form under Git Bash, which leaves the paths
# in a list joined with ; as they are (/c/Users/..., a path java can't find)
native() {
	if command -v cygpath > /dev/null 2>&1; then cygpath -w "$1"; else echo "$1"; fi
}
cp=$(native "$jar")
for lib in "$(dirname "$jar")"/*.jar; do
	[ "$lib" = "$jar" ] || cp="$cp$sep$(native "$lib")"
done
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
javac -nowarn -encoding UTF-8 -d "$(native "$classes")" -cp "$cp" "$(native "$here/ElevationCheck.java")" "$(native "$here/BwDgm1Check.java")" "$(native "$here/WalesCheck.java")" "$(native "$here/CanadaCheck.java")" "$(native "$here/EmiliaRomagnaCheck.java")" "$(native "$here/Gem15Check.java")" "$(native "$here/SaoPauloCheck.java")" "$(native "$here/SpainLidarCheck.java")" "$(native "$here/NavarraCheck.java")" "$(native "$here/KeptBridgesCheck.java")" "$(native "$here/BridgeKinkCheck.java")" "$(native "$here/CloudFitCheck.java")" "$(native "$here/EdgeRepairCheck.java")" "$(native "$here/CutShortCheck.java")" "$(native "$here/DoneWithoutCheck.java")" "$(native "$here/PieceEdgeCheck.java")" "$(native "$here/UsgsFinenessCheck.java")" "$(native "$here/RemoteTiffCheck.java")" || exit 2
java -cp "$(native "$classes")$sep$cp" utils.geo.ElevationCheck 2>&1 | grep -v "^Picked up "
status=${PIPESTATUS[0]}
# Baden-Wuerttemberg's DGM1, against a made-up Open GeoData portal on this computer
java -cp "$(native "$classes")$sep$cp" utils.geo.BwDgm1Check 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# the Welsh Government's LiDAR, against a made-up cloud-optimised GeoTIFF on this computer
java -cp "$(native "$classes")$sep$cp" utils.geo.WalesCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# Canada's HRDEM mosaic, against made-up cloud-optimised GeoTIFF tiles on this computer
java -cp "$(native "$classes")$sep$cp" utils.geo.CanadaCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# Emilia-Romagna's LIDAR, against made-up coverage services on this computer
java -cp "$(native "$classes")$sep$cp" utils.geo.EmiliaRomagnaCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# Google's GEM-15, against a made-up bucket with one square of it on this computer
java -cp "$(native "$classes")$sep$cp" utils.geo.Gem15Check 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# Sao Paulo's LiDAR point cloud, against a made-up Entwine Point Tiles cloud on this computer
java -cp "$(native "$classes")$sep$cp" utils.geo.SaoPauloCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# Spain's PNOA-LiDAR, against a made-up copy of the Open LiDAR Data collection (cloud optimized point clouds and their index) on this computer
java -cp "$(native "$classes")$sep$cp" utils.geo.SpainLidarCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# Navarra's terrain model, against a made-up copy of its coverage service on this computer
java -cp "$(native "$classes")$sep$cp" utils.geo.NavarraCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# the heights across a bridge when OpenStreetMap doesn't answer: whole imports, against made-up services on this computer
java -cp "$(native "$classes")$sep$cp" utils.geo.KeptBridgesCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# the ground sagging over a tunnel under the track or humped under a bridge over it, on made-up laps, and a real lap left as it is
java -cp "$(native "$classes")$sep$cp" utils.geo.BridgeKinkCheck "$(native "$here/../heights/algarve_edge_heights.csv")" 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# the heights the point clouds give, on made-up ground with a survey's noise
java -cp "$(native "$classes")$sep$cp" utils.geo.CloudFitCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# an edge off where the other edge and the middle aren't, put right from them, and each edge's crossfall from the middle smoothed, on a made-up lap
java -cp "$(native "$classes")$sep$cp" utils.geo.EdgeRepairCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# downloads cut short, against a server on this computer that stops sending, and GeoTIFFs cut anywhere
java -cp "$(native "$classes")$sep$cp" utils.geo.CutShortCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# heights when one of the services they're from fails, against made-up ones on this computer
java -cp "$(native "$classes")$sep$cp" utils.geo.DoneWithoutCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# the heights where two pieces of a terrain model meet, against made-up coverage services on this computer
java -cp "$(native "$classes")$sep$cp" utils.geo.PieceEdgeCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# how fine USGS's data is said to be, against a made-up image service and catalog on this computer
java -cp "$(native "$classes")$sep$cp" utils.geo.UsgsFinenessCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# GeoTIFFs read a part at a time, against made-up ones on this computer (a small heap: what may be let go when memory's short is)
java -Xmx256m -cp "$(native "$classes")$sep$cp" utils.geo.RemoteTiffCheck 2>&1 | grep -v "^Picked up "
[ "${PIPESTATUS[0]}" -eq 0 ] || status=1
exit "$status"
