package utils.geo;

import java.io.File;
import java.nio.file.Files;

import utils.GameType;
import utils.check.LoadedTrack;
import utils.check.TrackLoader;
import utils.circuit.Georeference;

/**
 * Prints the pits OpenStreetMap has beside a track imported from it (OsmPits):
 * read only, the track isn't changed.
 *
 * Usage: PitsCheck path/to/track-folder
 */
public class PitsCheck
{
	public static void main(String[] args) throws Exception
	{
		File dir = new File(args[0]);
		File xml = new File(dir, dir.getName() + ".xml");
		LoadedTrack settings = new LoadedTrack(GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		LoadedTrack t = TrackLoader.load(xml, settings, (ti, m, e) -> {});
		t.getTrackData().calculateSegmentValues(t);
		Georeference geo = t.getTrackData().getGeoreference();
		Imagery.Frame frame = new Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
		File raceways = new File(dir, "source/osm_raceways.json"), features = new File(dir, "source/osm_barriers.json");
		if (!raceways.isFile())
		{
			System.out.println("No " + raceways + ": the track wasn't imported from OpenStreetMap, or before the editor kept its download.");
			System.exit(1);
		}
		OsmPits.Proposal p = OsmPits.propose(t, frame, new String(Files.readAllBytes(raceways.toPath()), "UTF-8"),
			features.isFile() ? new String(Files.readAllBytes(features.toPath()), "UTF-8") : null);
		System.out.println(dir.getName() + ":");
		System.out.println(p.report());
	}
}
