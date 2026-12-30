package utils;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import utils.check.LoadedTrack;
import utils.geo.FeaturesImport;

/**
 * Checks the barriers' section of a command file both ways ([osm features import]):
 * as the features import writes it (FeaturesImport.section, its report's "To run it
 * again") and as the import command reads it (OsmTrackImport.FeaturesSettings), for
 * CSR with and without its experimental preference, Speed Dreams and TORCS. It fails
 * when:
 * <ul>
 * <li>the section has a value the command doesn't know (FeaturesImport.NAMES), one
 * twice, or its values out of NAMES' order;</li>
 * <li>the command doesn't read back the options the section was written with, as
 * they were;</li>
 * <li>the command takes a value that isn't what its name needs, an option the track
 * can't have (CSR's experimental ones without the preference, among them the guard
 * rails' fences, the barriers in front of another and the segment ends at barriers;
 * marshal posts without objects; no barrier where TORCS has no style for it), a game
 * other than the track's, or a name it doesn't know;</li>
 * <li>an option the command leaves as the dialog has it at first
 * (FeaturesImport.Settings) isn't as the dialog has it (FeaturesImport.available and
 * defaultOn): on only where the track can have it and it's on at first, the walls on
 * for every game.</li>
 * </ul>
 * Usage: FeaturesSectionCheck (no arguments)
 */
public class FeaturesSectionCheck
{
	/** the checks failed so far */
	private static int	failed;

	/** Not made: the checks are static. */
	private FeaturesSectionCheck()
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
		File folder = Files.createTempDirectory("features-section").toFile();
		try
		{
			roundTrip("csr", true, folder);
			roundTrip("csr", false, folder);
			roundTrip("sd", false, folder);
			roundTrip("torcs", false, folder);
			firstOptions("csr", true, folder);
			firstOptions("csr", false, folder);
			firstOptions("sd", false, folder);
			firstOptions("torcs", false, folder);
			// mistakes
			mistake("csr", true, "zipped corners = round", "zipped corners", folder);
			mistake("csr", true, "walls = maybe", "walls", folder);
			mistake("csr", true, "tree spacing = 1", "tree spacing", folder);
			mistake("csr", true, "barriers within = 900", "barriers within", folder);
			mistake("csr", true, "side heights source = nowhere", "side heights source", folder);
			mistake("csr", true, "game = sd", "game", folder);
			mistake("csr", true, "csr experimental = no", "csr experimental", folder);
			mistake("csr", false, "side heights = yes", "side heights", folder);
			mistake("csr", false, "track widths = no", "track widths", folder);
			mistake("csr", false, "run-offs = no", "run-offs", folder);
			mistake("csr", false, "marshal posts = yes", "marshal posts", folder);
			mistake("csr", false, "guard rail fences = yes", "guard rail fences", folder);
			mistake("csr", false, "in front of another = yes", "in front of another", folder);
			mistake("sd", false, "in front within = 3", "in front within", folder);
			mistake("torcs", false, "segment ends at barriers = no", "segment ends at barriers", folder);
			mistake("sd", false, "tight turn blend = 600", "tight turn blend", folder);
			mistake("csr", true, "tight turn blend = 30", "tight turn blend", folder);
			mistake("torcs", false, "gaps = yes", "gaps", folder);
			mistake("torcs", false, "gaps = no", "gaps", folder);
			List<CommandFile.Value> unknown = new ArrayList<CommandFile.Value>();
			unknown.add(new CommandFile.Value("walls", "yes", 2));
			unknown.add(new CommandFile.Value("wall", "yes", 3));
			unknown.add(new CommandFile.Value("walls", "no", 4));
			List<String> problems = OsmTrackImport.names(unknown, FeaturesImport.NAMES);
			check(problems.size() == 2 && problems.get(0).startsWith("3: unknown name: wall") && problems.get(1).startsWith("4: walls is there already"),
				"an unknown name and one twice found", problems.toString());
		}
		finally
		{
			for (File f : folder.listFiles())
				f.delete();
			folder.delete();
		}
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * Writes the section for a track, its options changed from the dialog's first
	 * ones where the track has them, then reads it as the command does: its names
	 * known, once each and in order, and the options as they were written.
	 *
	 * @param game torcs, sd or csr
	 * @param experimental CSR's experimental preference
	 * @param folder where the track's project is
	 * @throws Exception the file can't be written
	 */
	private static void roundTrip(String game, boolean experimental, File folder) throws Exception
	{
		String what = game + (experimental ? ", experimental" : "");
		OsmTrackImport.Settings track = trackSettings(game, experimental, folder);
		LoadedTrack context = track(track);
		FeaturesImport.Settings written = new FeaturesImport.Settings(context);
		written.distance = 120;
		written.walls = false;
		written.fences = false;
		if (context.getCsrExperimental())
		{
			written.guardRailFence = true;
			written.combine = false;
			written.innerGap = 12.5;
			written.ends = false;
		}
		else
			written.tightTurnBlend = 45.5;
		written.curbs = false;
		written.surfaces = false;
		written.buildings = false;
		written.trees = false;
		written.forestSpacing = 7;
		if (context.getVariableBorderWidth())
		{
			written.wallLevel = false;
			written.wallNear = 2.5;
			written.wallOff = 0.75;
			written.heights = false;
			written.fit = false;
			written.off = 0.4;
			written.widths = false;
			written.runoffs = false;
			written.zippedCorners = utils.TrackFitter.Zipped.values()[utils.TrackFitter.Zipped.values().length - 1];
			written.zippedTolerance = 0.5;
		}
		if (context.hasGraphicObjects())
			written.marshal = !written.marshal;
		if (utils.circuit.BarrierSides.gapStyle(context) != null)
			written.gaps = !written.gaps;
		written.positions = !written.positions;
		FeaturesImport features = new FeaturesImport(context, new NoHost(), written);
		// (the import keeps the distance in the project as it plans the sides)
		features.distance();
		CommandFile.Text section = new CommandFile.Text(FeaturesImport.SECTION);
		features.section(section, features.new Shown(), false);
		List<CommandFile.Value> values = new ArrayList<CommandFile.Value>();
		int line = 1, at = -1;
		boolean known = true, ordered = true, once = true;
		List<String> seen = new ArrayList<String>();
		for (String l : section.toString().split("\n"))
		{
			line++;
			if (l.startsWith("#") || l.startsWith("["))
				continue;
			int eq = l.indexOf('=');
			String name = l.substring(0, eq).trim();
			known &= FeaturesImport.NAMES.contains(name);
			once &= !seen.contains(name);
			seen.add(name);
			int i = FeaturesImport.NAMES.indexOf(name);
			ordered &= i > at;
			at = Math.max(at, i);
			values.add(new CommandFile.Value(name, l.substring(eq + 1).trim(), line));
		}
		check(known, what + ": the section's names known", seen.toString());
		check(once, what + ": each name once", seen.toString());
		check(ordered, what + ": the names in NAMES' order", seen.toString());
		check(OsmTrackImport.names(values, FeaturesImport.NAMES).isEmpty(), what + ": the command takes its names", "");
		OsmTrackImport.FeaturesSettings read = new OsmTrackImport.FeaturesSettings("check.ini", values, track);
		check(read.problems.isEmpty(), what + ": the command reads it", read.problems.toString());
		FeaturesImport.Settings o = read.options;
		String differs = "";
		differs += o.distance != written.distance ? " distance" : "";
		differs += o.walls != written.walls ? " walls" : "";
		differs += o.guardRailFence != written.guardRailFence ? " guardRailFence" : "";
		differs += o.fences != written.fences ? " fences" : "";
		differs += o.gaps != written.gaps ? " gaps" : "";
		differs += o.ends != written.ends ? " ends" : "";
		differs += o.positions != written.positions ? " positions" : "";
		differs += o.heights != written.heights ? " heights" : "";
		differs += o.fit != written.fit ? " fit" : "";
		differs += o.off != written.off ? " off" : "";
		differs += o.wallLevel != written.wallLevel ? " wallLevel" : "";
		differs += o.wallNear != written.wallNear ? " wallNear" : "";
		differs += o.wallOff != written.wallOff ? " wallOff" : "";
		differs += o.combine != written.combine ? " combine" : "";
		differs += o.innerGap != written.innerGap ? " innerGap" : "";
		differs += o.tightTurnBlend() != written.tightTurnBlend() ? " tightTurnBlend" : "";
		differs += o.widths != written.widths ? " widths" : "";
		differs += o.curbs != written.curbs ? " curbs" : "";
		differs += o.surfaces != written.surfaces ? " surfaces" : "";
		differs += o.runoffs != written.runoffs ? " runoffs" : "";
		differs += o.marshal != written.marshal ? " marshal" : "";
		differs += o.buildings != written.buildings ? " buildings" : "";
		differs += o.trees != written.trees ? " trees" : "";
		differs += o.forestSpacing != written.forestSpacing ? " forestSpacing" : "";
		differs += o.deletePits != written.deletePits ? " deletePits" : "";
		differs += o.zippedCorners != written.zippedCorners ? " zippedCorners" : "";
		differs += o.zippedTolerance != written.zippedTolerance ? " zippedTolerance" : "";
		check(differs.isEmpty(), what + ": the options read back as written", "differ:" + differs);
	}

	/**
	 * Checks the options the command has when the section leaves them out
	 * (FeaturesImport.Settings) against the dialog's first ones for the track: each
	 * check box on only where the track can have it (FeaturesImport.available) and
	 * it's on at first (FeaturesImport.defaultOn), and the walls on for every game.
	 *
	 * @param game torcs, sd or csr
	 * @param experimental CSR's experimental preference
	 * @param folder where the track's project is
	 */
	private static void firstOptions(String game, boolean experimental, File folder)
	{
		String what = game + (experimental ? ", experimental" : "");
		LoadedTrack context = track(trackSettings(game, experimental, folder));
		FeaturesImport.Settings o = new FeaturesImport.Settings(context);
		Object[][] checks = { { "wallsCheck", o.walls }, { "guardRailFenceCheck", o.guardRailFence }, { "combineCheck", o.combine },
			{ "fencesCheck", o.fences }, { "gapsCheck", o.gaps }, { "positionsCheck", o.positions }, { "endsCheck", o.ends },
			{ "heightsCheck", o.heights }, { "widthsCheck", o.widths }, { "curbsCheck", o.curbs }, { "surfacesCheck", o.surfaces },
			{ "runoffsCheck", o.runoffs }, { "marshalCheck", o.marshal }, { "buildingsCheck", o.buildings }, { "treesCheck", o.trees } };
		String differs = "";
		for (Object[] c : checks)
		{
			String name = (String) c[0];
			boolean dialog = FeaturesImport.available(context, name) && FeaturesImport.defaultOn(context, name);
			if ((Boolean) c[1] != dialog)
				differs += " " + name + " (" + c[1] + ", the dialog " + dialog + ")";
		}
		check(differs.isEmpty(), what + ": the command's first options are the dialog's", "differ:" + differs);
		check(o.walls, what + ": the walls on at first", "walls " + o.walls);
	}

	/**
	 * Reads a section with one value that's a mistake.
	 *
	 * @param game torcs, sd or csr
	 * @param experimental CSR's experimental preference
	 * @param value the value, name = value
	 * @param name its name: the mistake found is about it
	 * @param folder where the track's project is
	 */
	private static void mistake(String game, boolean experimental, String value, String name, File folder)
	{
		OsmTrackImport.Settings track = trackSettings(game, experimental, folder);
		List<CommandFile.Value> values = new ArrayList<CommandFile.Value>();
		int eq = value.indexOf('=');
		values.add(new CommandFile.Value(value.substring(0, eq).trim(), value.substring(eq + 1).trim(), 7));
		OsmTrackImport.FeaturesSettings read = new OsmTrackImport.FeaturesSettings("check.ini", values, track);
		check(read.problems.size() == 1 && read.problems.get(0).startsWith("check.ini:7: " + name + ":"),
			game + (experimental ? ", experimental" : "") + ": " + value + " is a mistake", read.problems.toString());
	}

	/**
	 * @param game torcs, sd or csr
	 * @param experimental CSR's experimental preference
	 * @param folder the project's folder
	 * @return the track's import's settings, without mistakes
	 */
	private static OsmTrackImport.Settings trackSettings(String game, boolean experimental, File folder)
	{
		List<CommandFile.Value> values = new ArrayList<CommandFile.Value>();
		values.add(new CommandFile.Value("game", game, 2));
		if (experimental)
			values.add(new CommandFile.Value("csr experimental", "yes", 3));
		values.add(new CommandFile.Value("project folder", folder.getPath(), 4));
		OsmTrackImport.Settings s = new OsmTrackImport.Settings("check.ini", values);
		if (!s.problems.isEmpty())
			throw new IllegalStateException(s.problems.toString());
		return s;
	}

	/**
	 * @param s the track's import's settings
	 * @return the track as the import makes it, with no segments: its game, CSR's
	 *         experimental preference and its file's version, its project the import's
	 */
	private static LoadedTrack track(OsmTrackImport.Settings s)
	{
		Properties.setInstance(new Properties());
		Properties.getInstance().setPath(s.project.path);
		LoadedTrack track = new LoadedTrack(s.game, null, null);
		track.setVariableBorderWidthPreference(s.csrExperimental);
		track.setTrackData(new TrackData());
		track.getTrackData().getHeader().setVersion(s.project.version);
		return track;
	}

	/** Where the import runs here: nowhere it shows anything. */
	private static final class NoHost implements FeaturesImport.Host
	{
		@Override
		public void refresh()
		{
		}

		@Override
		public void progress(String text)
		{
		}

		@Override
		public <T> T during(String text, java.util.function.Supplier<T> work)
		{
			return work.get();
		}

		@Override
		public void modified()
		{
		}

		@Override
		public void invisibleMatched()
		{
		}

		@Override
		public void busy(boolean busy)
		{
		}

		@Override
		public Boolean clearStaleRunoffs(List<String> names)
		{
			return true;
		}

		@Override
		public utils.undo.UndoInterface deletePits()
		{
			return null;
		}

		@Override
		public void report(String message, boolean withHeights)
		{
		}

		@Override
		public void failed(String message)
		{
		}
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
