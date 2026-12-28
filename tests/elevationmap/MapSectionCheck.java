package utils;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import utils.check.LoadedTrack;
import utils.circuit.Georeference;
import utils.geo.ElevationMapJob;
import utils.geo.ElevationSource;
import utils.geo.FeaturesImport;

/**
 * Checks the elevation map's section of a command file both ways ([elevation map]):
 * as the elevation map's Generate writes it (ElevationMapJob.section, its report's
 * "To run it again") and as the import command reads it
 * (OsmTrackImport.MapSettings), for each elevation source, with the ground flat
 * under the buildings and without, and with no buildings downloaded. It fails
 * when:
 * <ul>
 * <li>the section has a value the command doesn't know (ElevationMapJob.NAMES), one
 * twice, or its values out of NAMES' order;</li>
 * <li>the command doesn't read back the source and the buildings the section was
 * written with;</li>
 * <li>the command takes a source that isn't one, a buildings value that isn't yes or
 * no, or a name it doesn't know;</li>
 * <li>a section with no values doesn't leave both as the dialog has them at first.</li>
 * </ul>
 * Usage: MapSectionCheck (no arguments)
 */
public class MapSectionCheck
{
	/** the checks failed so far */
	private static int	failed;

	/** Not made: the checks are static. */
	private MapSectionCheck()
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
		File folder = Files.createTempDirectory("map-section").toFile();
		File source = new File(folder, SourceFolder.NAME), buildings = new File(source, FeaturesImport.SAVED);
		try
		{
			LoadedTrack track = track(folder);
			// no buildings downloaded: buildings = no, whatever's asked
			ElevationMapJob job = new ElevationMapJob(track, 100);
			check("The track has no segments.".equals(job.problem), "a track with no segments can't have a map", String.valueOf(job.problem));
			check(job.buildingsFile == null, "no buildings downloaded found", String.valueOf(job.buildingsFile));
			String none = roundTrip(job, ElevationSource.ALL.get(0), true, false);
			check(none.isEmpty(), "no buildings downloaded: the section's names known, once each, in order, and read back with buildings = no", none);
			// with buildings downloaded
			if (!source.mkdirs())
				throw new IllegalStateException("can't make " + source);
			Files.write(buildings.toPath(), "{\"elements\":[]}".getBytes(StandardCharsets.UTF_8));
			job = new ElevationMapJob(track, 100);
			check(buildings.equals(job.buildingsFile), "the buildings downloaded found", String.valueOf(job.buildingsFile));
			String with = "", without = "";
			for (ElevationSource s : ElevationSource.ALL)
			{
				with += roundTrip(job, s, true, true);
				without += roundTrip(job, s, false, false);
			}
			check(with.isEmpty(), "every elevation source (" + ElevationSource.ALL.size()
				+ "), flat under the buildings: the section's names known, once each, in order, and read back", with);
			check(without.isEmpty(), "every elevation source, not flat under the buildings: read back", without);
			// none given: as the dialog has them at first
			OsmTrackImport.MapSettings empty = new OsmTrackImport.MapSettings("check.ini", new ArrayList<CommandFile.Value>());
			check(empty.problems.isEmpty() && empty.source == null && empty.buildings == null, "no values: the source and the buildings as the dialog has them",
				empty.problems + " " + empty.source + " " + empty.buildings);
			// a source by its name, as the project names it
			ElevationSource named = ElevationSource.ALL.get(ElevationSource.ALL.size() - 1);
			OsmTrackImport.MapSettings byName = read(new CommandFile.Value("source", named.name, 3));
			check(byName.problems.isEmpty() && byName.source == named, "a source by its name", byName.problems + " " + byName.source);
			// mistakes
			mistake("source = nowhere", "source");
			mistake("buildings = maybe", "buildings");
			List<CommandFile.Value> unknown = new ArrayList<CommandFile.Value>();
			unknown.add(new CommandFile.Value("source", "copernicus", 2));
			unknown.add(new CommandFile.Value("margin", "50", 3));
			unknown.add(new CommandFile.Value("source", "copernicus", 4));
			List<String> problems = OsmTrackImport.names(unknown, ElevationMapJob.NAMES);
			check(problems.size() == 2 && problems.get(0).startsWith("3: unknown name: margin") && problems.get(1).startsWith("4: source is there already"),
				"an unknown name and one twice found", problems.toString());
		}
		finally
		{
			if (buildings.isFile())
				Files.delete(buildings.toPath());
			if (source.isDirectory())
				Files.delete(source.toPath());
			Files.delete(folder.toPath());
		}
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * Writes the section for a source and the buildings, then reads it as the
	 * command does: its name first, its values' names known, once each and in
	 * order, the source and the buildings as they were written.
	 *
	 * @param job the map's job for the track
	 * @param source the source
	 * @param flatten whether the ground is asked to be flat under the buildings
	 * @param expected whether the section says it's flat (only with buildings)
	 * @return what's wrong, after the source's id; empty when nothing is
	 */
	private static String roundTrip(ElevationMapJob job, ElevationSource source, boolean flatten, boolean expected)
	{
		CommandFile.Text section = new CommandFile.Text(ElevationMapJob.SECTION);
		job.section(section, source, flatten && job.buildingsFile != null);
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
			known &= ElevationMapJob.NAMES.contains(name);
			once &= !seen.contains(name);
			seen.add(name);
			int i = ElevationMapJob.NAMES.indexOf(name);
			ordered &= i > at;
			at = Math.max(at, i);
			values.add(new CommandFile.Value(name, l.substring(eq + 1).trim(), line));
		}
		OsmTrackImport.MapSettings read = new OsmTrackImport.MapSettings("check.ini", values);
		String wrong = (text.startsWith("[" + ElevationMapJob.SECTION + "]\n") ? "" : " not its name first")
			+ (known ? "" : " unknown names " + seen) + (once ? "" : " a name twice " + seen) + (ordered ? "" : " out of order " + seen)
			+ (seen.size() == ElevationMapJob.NAMES.size() ? "" : " not every value " + seen)
			+ (OsmTrackImport.names(values, ElevationMapJob.NAMES).isEmpty() ? "" : " names the command doesn't take")
			+ (read.problems.isEmpty() ? "" : " mistakes " + read.problems)
			+ (read.source == source && read.buildings != null && read.buildings == expected ? "" : " read back as " + read.source + ", " + read.buildings);
		return wrong.isEmpty() ? "" : " " + source.id + ":" + wrong + ";";
	}

	/**
	 * Reads a section with one value that's a mistake.
	 *
	 * @param value the value, name = value
	 * @param name its name: the mistake found is about it
	 */
	private static void mistake(String value, String name)
	{
		int eq = value.indexOf('=');
		OsmTrackImport.MapSettings read = read(new CommandFile.Value(value.substring(0, eq).trim(), value.substring(eq + 1).trim(), 7));
		check(read.problems.size() == 1 && read.problems.get(0).startsWith("check.ini:7: " + name + ":"), value + " is a mistake", read.problems.toString());
	}

	/**
	 * Reads a section with one value, as the command does.
	 *
	 * @param value a value
	 * @return a section with only it, as the command reads it
	 */
	private static OsmTrackImport.MapSettings read(CommandFile.Value value)
	{
		List<CommandFile.Value> values = new ArrayList<CommandFile.Value>();
		values.add(value);
		return new OsmTrackImport.MapSettings("check.ini", values);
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
		geo.setLatitude(52.0786);
		geo.setLongitude(-1.0169);
		geo.setHeading(12.5);
		track.getTrackData().setGeoreference(geo);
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
