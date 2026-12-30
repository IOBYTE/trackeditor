package utils;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import utils.check.LoadedTrack;
import utils.circuit.Georeference;
import utils.geo.BackgroundImageJob;
import utils.geo.Imagery;

/**
 * Checks the background image's section of a command file both ways
 * ([background image]): as Get image writes it (BackgroundImageJob.section, its
 * report's "To run it again") and as the import command reads it
 * (OsmTrackImport.ImageSettings), for each image source and for the user's own
 * image with each of its coordinates. It fails when:
 * <ul>
 * <li>the section has a value the command doesn't know (BackgroundImageJob.NAMES),
 * one twice, or its values out of NAMES' order;</li>
 * <li>the command doesn't read back the source, the own image and its coordinates,
 * the margin, the pixels and the file the section was written with;</li>
 * <li>the command takes a source that isn't one, an own image that isn't given or
 * isn't a file, coordinates that aren't one of the dialog's, an own image or its
 * coordinates with another source, a margin or pixels out of range, or a name it
 * doesn't know;</li>
 * <li>a section with no values doesn't leave them as the dialog has them at first;</li>
 * <li>a region's own source isn't the first at a track in it, or a source isn't
 * saved as the file it should be at first (README.md has the tracks).</li>
 * </ul>
 * Usage: ImageSectionCheck (no arguments)
 */
public class ImageSectionCheck
{
	/** the checks failed so far */
	private static int	failed;

	/** Not made: the checks are static. */
	private ImageSectionCheck()
	{
	}

	/**
	 * Runs the checks, then exits 0 when they all passed, else 1.
	 *
	 * @param args none
	 * @throws Exception a temporary folder can't be made
	 */
	public static void main(String[] args) throws Exception
	{
		File folder = Files.createTempDirectory("image-section").toFile();
		File own = new File(folder, "own.jpg");
		Files.write(own.toPath(), new byte[] { 0 });
		try
		{
			BackgroundImageJob job = new BackgroundImageJob(track(folder));
			String sources = "";
			for (Imagery.Source s : Imagery.sources())
				sources += roundTrip(job, s, null, BackgroundImageJob.PROJECTIONS.get(0), 50, 0.25, "background.jpg");
			check(sources.isEmpty(), "every image source (" + Imagery.sources().size()
				+ "): the section's names known, once each, in order, and read back", sources);
			// NAIP: 30 cm pixels at first (it's 30 cm in some states), and found by the name it went by before
			Imagery.Source naip = BackgroundImageJob.source("USGS NAIP, 30 to 60 cm (United States)");
			List<CommandFile.Value> former = new ArrayList<CommandFile.Value>();
			former.add(new CommandFile.Value("source", "USGS NAIP, about 1 m (United States)", 2));
			OsmTrackImport.ImageSettings old = new OsmTrackImport.ImageSettings("check.ini", former);
			check(naip != null && naip.resolution == 0.3 && job.resolution(naip, 50) == 0.3 && old.problems.isEmpty() && naip.equals(old.source),
				"NAIP: its finest pixels 0.3 m, asked for at first; a command file naming it as it was (about 1 m) still finds it",
				naip == null ? "no NAIP" : naip.resolution + " m, " + job.resolution(naip, 50) + " m at first; " + old.problems + " " + old.source);
			// the regions' own sources: each the first at a track in it, before the wider ones
			// round it (USDA's NAIP, France's, Sentinel-2's newest year); Misano's from AGEA's where
			// Emilia-Romagna's own 2022 flight has none (the sources after it, in turn)
			String firsts = "";
			Object[][] tracks = { { 49.32971, 8.57428, "LGL DOP20" }, { 50.33083, 6.94206, "LVermGeo DOP20" }, { 51.53432, 13.93212, "LGB DOP20" },
				{ 50.79164, 12.68868, "GeoSN DOP20" }, { 44.34099, 11.71190, "Regione Emilia-Romagna orthophoto 2022" },
				{ 43.99938, 11.37236, "Regione Toscana" }, { 41.92672, -73.37983, "CT ECO" }, { 42.23609, -72.24402, "MassGIS" },
				{ 42.33638, -76.92505, "NYS orthophoto" }, { 40.68901, -82.63636, "OSIP" }, { 36.56245, -79.20635, "VBMP" },
				{ 45.30431, -76.67128, "Ontario Imagery" }, { 46.18757, -74.61144, "MRNF" }, { 45.50485, -73.52991, "MRNF" },
				{ 48.58, 7.75, "IGN BD ORTHO" }, { 34.14594, -83.81493, "USDA NAIP" }, { 38.16155, -122.45535, "Sonoma County" },
				{ 38.29714, -122.28553, "USDA NAIP" }, { 21.30694, -157.85833, "USGS NAIP" }, { 51.79863, 9.05485, "Geobasis NRW" },
				{ 48.05462, 17.56486, "GK\u00da orthophotomosaic" }, { 60.88101, 26.47908, "NLS orthophoto" }, { -23.70182, -46.69692, "PMSP" },
				{ -34.69025, -58.45303, "GCBA" }, { 50.43693, 5.97013, "SPW" }, { 47.22213, 14.76432, "basemap.at" },
				{ 47.58677, 19.25355, "Sentinel-2 cloudless 2025" }, { 52.83058, -1.37479, "Sentinel-2 cloudless 2025" } };
			for (Object[] t : tracks)
			{
				Imagery.Source best = Imagery.best((Double) t[0], (Double) t[1]);
				if (!best.name.startsWith((String) t[2]))
					firsts += " " + t[0] + ", " + t[1] + ": " + best.name + ";";
			}
			List<Imagery.Source> all = Imagery.sources();
			int misano = all.indexOf(Imagery.best(43.96147, 12.68363)), agea = -1;
			for (int k = misano + 1; k < all.size() && agea < 0; k++)
				if (all.get(k).covers(43.96147, 12.68363))
					agea = k;
			if (agea < 0 || !all.get(agea).name.contains("AGEA 2023"))
				firsts += " Misano's next: " + (agea < 0 ? "none" : all.get(agea).name);
			check(firsts.isEmpty(), "the regions' own sources first at their tracks (" + tracks.length + "), Misano's next AGEA's 2023", firsts);
			// USGS's NAIP next after USDA's: it's what fills in where that has none, or doesn't answer
			int usda = all.indexOf(Imagery.best(34.14594, -83.81493));
			check(usda >= 0 && usda + 1 < all.size() && all.get(usda + 1).equals(naip),
				"USGS's NAIP is the next source after USDA's", usda < 0 ? "none" : all.get(usda).name + ", then " + all.get(usda + 1).name);
			// the world's sources (Sentinel-2's years) saved as background-sentinel2.jpg, the others as background.jpg
			String files = "";
			for (Imagery.Source s : all)
				if (!BackgroundImageJob.fileName(s).equals(s.name.startsWith("Sentinel-2 ") ? "background-sentinel2.jpg" : "background.jpg"))
					files += " " + s.name + ": " + BackgroundImageJob.fileName(s) + ";";
			int world = 0;
			for (Imagery.Source s : all)
				if (s.name.startsWith("Sentinel-2 "))
					world++;
			check(files.isEmpty() && world == 2, "the world's sources (" + world + ") saved as background-sentinel2.jpg, the others as background.jpg",
				files);
			String owns = "";
			for (String c : BackgroundImageJob.PROJECTIONS)
				owns += roundTrip(job, null, own.getPath(), c, 37.5, 1.25, "my image.jpg");
			check(owns.isEmpty(), "your own image, with each of its coordinates (" + BackgroundImageJob.PROJECTIONS.size() + "): read back", owns);
			// none given: as the dialog has them at first
			OsmTrackImport.ImageSettings empty = new OsmTrackImport.ImageSettings("check.ini", new ArrayList<CommandFile.Value>());
			check(empty.problems.isEmpty() && empty.source == null && !empty.own && Double.isNaN(empty.margin) && Double.isNaN(empty.pixels)
				&& empty.saveAs == null, "no values: as the dialog has them at first", empty.problems.toString());
			// mistakes
			mistake("check.ini:7: source:", "source = nowhere");
			mistake("check.ini: own image isn't given", "source = own image");
			mistake("check.ini:8: own image:", "source = own image", "own image = " + new File(folder, "none.jpg").getPath());
			mistake("check.ini:9: own image coordinates:", "source = own image", "own image = " + own.getPath(), "own image coordinates = Mercator");
			mistake("check.ini:7: own image:", "own image = " + own.getPath());
			mistake("check.ini:7: own image coordinates:", "own image coordinates = Latitude and longitude");
			mistake("check.ini:7: margin:", "margin = -1");
			mistake("check.ini:7: pixels:", "pixels = 0");
			mistake("check.ini:7: pixels:", "pixels = fine");
			List<CommandFile.Value> unknown = new ArrayList<CommandFile.Value>();
			unknown.add(new CommandFile.Value("pixels", "1", 2));
			unknown.add(new CommandFile.Value("resolution", "1", 3));
			unknown.add(new CommandFile.Value("pixels", "2", 4));
			List<String> problems = OsmTrackImport.names(unknown, BackgroundImageJob.NAMES);
			check(problems.size() == 2 && problems.get(0).startsWith("3: unknown name: resolution") && problems.get(1).startsWith("4: pixels is there already"),
				"an unknown name and one twice found", problems.toString());
		}
		finally
		{
			Files.delete(own.toPath());
			Files.delete(folder.toPath());
		}
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * Writes the section, then reads it as the command does: its name first, its
	 * values' names known, once each and in order, and what it was written with.
	 *
	 * @param job the image's job for the track
	 * @param source the source, null for the user's own image
	 * @param ownImage the user's image's file, when it's that
	 * @param coordinates its coordinates, as BackgroundImageJob.PROJECTIONS has them
	 * @param margin how far round the track it goes, m
	 * @param res its pixels, m
	 * @param fileName the file it's saved as
	 * @return what's wrong, after what was written; empty when nothing is
	 */
	private static String roundTrip(BackgroundImageJob job, Imagery.Source source, String ownImage, String coordinates, double margin, double res,
		String fileName)
	{
		CommandFile.Text section = new CommandFile.Text(BackgroundImageJob.SECTION);
		job.section(section, source, ownImage, coordinates, margin, res, fileName);
		String text = section.toString();
		List<CommandFile.Value> values = new ArrayList<CommandFile.Value>();
		int line = 1, at = -1;
		boolean known = true, ordered = true, once = true;
		List<String> seen = new ArrayList<String>();
		for (String l : text.split("\n"))
		{
			line++;
			if (l.startsWith("#") || l.startsWith("["))
				continue;
			int eq = l.indexOf('=');
			String name = l.substring(0, eq).trim();
			known &= BackgroundImageJob.NAMES.contains(name);
			once &= !seen.contains(name);
			seen.add(name);
			int i = BackgroundImageJob.NAMES.indexOf(name);
			ordered &= i > at;
			at = Math.max(at, i);
			values.add(new CommandFile.Value(name, l.substring(eq + 1).trim(), line));
		}
		OsmTrackImport.ImageSettings read = new OsmTrackImport.ImageSettings("check.ini", values);
		boolean same = (source == null ? read.own && read.source == null && ownImage.equals(read.ownImage)
			&& BackgroundImageJob.PROJECTIONS.get(read.coordinates).equals(coordinates) : !read.own && source.equals(read.source) && read.ownImage == null)
			&& read.margin == margin && read.pixels == res && fileName.equals(read.saveAs);
		String wrong = (text.startsWith("[" + BackgroundImageJob.SECTION + "]\n") ? "" : " not its name first")
			+ (known ? "" : " unknown names " + seen) + (once ? "" : " a name twice " + seen) + (ordered ? "" : " out of order " + seen)
			+ (OsmTrackImport.names(values, BackgroundImageJob.NAMES).isEmpty() ? "" : " names the command doesn't take")
			+ (read.problems.isEmpty() ? "" : " mistakes " + read.problems)
			+ (same ? "" : " read back as " + read.source + ", " + read.own + ", " + read.ownImage + ", " + read.coordinates + ", " + read.margin + ", "
				+ read.pixels + ", " + read.saveAs);
		return wrong.isEmpty() ? "" : " " + (source != null ? source.name : "own image, " + coordinates) + ":" + wrong + ";";
	}

	/**
	 * Reads a section with values that have one mistake.
	 *
	 * @param found how the mistake found starts
	 * @param lines the values, name = value, on lines 7 on
	 */
	private static void mistake(String found, String... lines)
	{
		List<CommandFile.Value> values = new ArrayList<CommandFile.Value>();
		for (int i = 0; i < lines.length; i++)
		{
			int eq = lines[i].indexOf('=');
			values.add(new CommandFile.Value(lines[i].substring(0, eq).trim(), lines[i].substring(eq + 1).trim(), 7 + i));
		}
		OsmTrackImport.ImageSettings read = new OsmTrackImport.ImageSettings("check.ini", values);
		check(read.problems.size() == 1 && read.problems.get(0).startsWith(found), String.join("; ", lines) + " is a mistake", read.problems.toString());
	}

	/**
	 * A track to write the section for.
	 *
	 * @param folder the project's folder
	 * @return a CSR track with a Georeference and no segments, its project in the folder
	 */
	private static LoadedTrack track(File folder)
	{
		Properties.setInstance(new Properties());
		Properties.getInstance().setPath(folder.getPath());
		LoadedTrack track = new LoadedTrack(GameType.CARS_SPORTS_RACING, null, null);
		track.setTrackData(new TrackData());
		Georeference geo = new Georeference();
		geo.setLatitude(37.2315);
		geo.setLongitude(-8.6297);
		geo.setHeading(245);
		track.getTrackData().setGeoreference(geo);
		track.getTrackData().setSegments(new SegmentVector());
		return track;
	}

	/**
	 * Notes a check.
	 *
	 * @param ok whether it passed
	 * @param what what it checks
	 * @param detail what was found, for a failure
	 */
	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (ok ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
