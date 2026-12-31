package utils;

import java.util.ArrayList;
import java.util.List;

import utils.check.CheckMessage;
import utils.check.Subject;
import utils.circuit.Segment;
import utils.circuit.Straight;

/**
 * Checks how a step's report finds what the step changed in what Check finds
 * (Reports.changes): Check's messages before and after, made up here, each about a
 * segment at a place or about none. It fails when:
 * <ul>
 * <li>a message that reads the same, about the same place, isn't the same one;</li>
 * <li>one that differs only in its numbers (its segment renumbered after a split,
 * a distance), about a segment split from the one before, isn't the same one;</li>
 * <li>one that differs only in its numbers but is about another corner (the problem
 * moved) is the same one, not new there and gone from the other;</li>
 * <li>one about no segment that differs only in its numbers isn't the same one.</li>
 * </ul>
 * And it saves reports in a folder of its own, to check their headings (runs):
 * <ul>
 * <li>the reports of one run of the chain don't say the same run, or a step after
 * it (or two by themselves) don't say runs of their own;</li>
 * <li>ending a run another has replaced ends the other;</li>
 * <li>a report's heading doesn't say the editor's build stamp, or the input data
 * (the track's source folder: its files' sizes, times and hashes), or the report
 * doesn't list them;</li>
 * <li>the file an import replaces isn't kept in the replaced folder, or said with
 * what it was.</li>
 * </ul>
 * Given a track, it has Check find what it finds there (CSR, experimental), and
 * fails when a message has no short tag for its kind or isn't in one of the checks'
 * groups, isn't listed with its tag, or the figures don't count them by it.
 * <p>
 * Usage: ReportsCheck [track.xml]
 * Usage: ReportsCheck (no arguments)
 */
public class ReportsCheck
{
	/** the checks failed so far */
	private static int	failed;

	/** Not made: the checks are static. */
	private ReportsCheck()
	{
	}

	/**
	 * Runs the checks, then exits 0 when they all passed, else 1.
	 *
	 * @param args none
	 */
	public static void main(String[] args)
	{
		List<CheckMessage> before = new ArrayList<CheckMessage>(), after = new ArrayList<CheckMessage>();
		// the same, the same place
		before.add(about("Segment straight 2: no texture on its left side.", 0, 0, 50, 0));
		after.add(about("Segment straight 2: no texture on its left side.", 0, 0, 50, 0));
		// renumbered: split, the message about its second half, 2 m on
		before.add(about("Segment curve 3: on the left, its side runs 0.20 m above curve 4's.", 100, 0, 120, 0));
		after.add(about("Segment curve 4: on the left, its side runs 0.25 m above curve 5's.", 110, 0, 120, 0));
		// moved: the same kind of message, at another corner
		before.add(about("Segment curve 7: on the left, its side runs 0.20 m above curve 8's.", 300, 0, 320, 0));
		after.add(about("Segment curve 9: on the left, its side runs 0.20 m above curve 10's.", 600, 0, 620, 0));
		// about no segment, its numbers changed
		before.add(new CheckMessage("Terrain: 12 edges cross the track.", null, false));
		after.add(new CheckMessage("Terrain: 14 edges cross the track.", null, false));
		Reports.Changes changes = Reports.changes(found(before), found(after));
		check(changes.brought.size() == 1 && changes.brought.get(0).startsWith("Segment curve 9:"), "only the moved one new",
			changes.brought.toString());
		check(changes.gone.size() == 1 && changes.gone.get(0).startsWith("Segment curve 7:"), "only the moved one gone", changes.gone.toString());
		runs();
		if (args.length > 0)
			tags(new java.io.File(args[0]));
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * The reports' headings: their runs of the chain and the editor's build, in reports
	 * saved in a folder made for them.
	 */
	private static void runs()
	{
		java.io.File track;
		try
		{
			track = java.nio.file.Files.createTempDirectory("reports").toFile();
		}
		catch (java.io.IOException e)
		{
			check(false, "a folder for the reports", e.toString());
			return;
		}
		try
		{
			// an input: the track's source folder's one file, x (its SHA-256 starts 2d711642b726)
			java.io.File source = new java.io.File(track, SourceFolder.NAME);
			source.mkdirs();
			java.nio.file.Files.write(new java.io.File(source, "a.json").toPath(), "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
			Reports.Run run = Reports.beginChain("OSM track import");
			java.io.File one = Reports.save(track.getPath(), "OSM track import", "Test", "one");
			String inputs = line(one, "Input data: "), listed = line(one, "  a.json: ");
			check(inputs != null && inputs.startsWith("Input data: 1 file in the track's source folder, together sha256 "),
				"the heading says the input data: how many files, and their hash together", inputs);
			check(listed != null && listed.matches("  a\\.json: 1 KB, written \\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d, sha256 2d711642b726"),
				"the report lists each input with its size, time and hash", listed);
			String whole = line(one, "Run: ");
			// (the run, without how long into it the report was saved)
			String a = run(whole), b = run(line(Reports.save(track.getPath(), "OSM features import", "Test", "two"), "Run: "));
			Reports.endChain(run);
			String c = run(line(Reports.save(track.getPath(), "OSM pits import", "Test", "three"), "Run: "));
			String d = run(line(Reports.save(track.getPath(), "OSM pits import", "Test", "four"), "Run: "));
			check(("Run: " + run.line()).equals(a), "a report of a run of the chain says the run", a);
			check(whole != null && whole.matches("Run: [0-9a-f]{8}, started \\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d with the OSM track import; this report \\d+ s into it"),
				"the run is said with its ID, when it started, the step it started with and how long into it the report is", whole);
			check(a.equals(b), "the reports of one run say the same run", a + " / " + b);
			check(c != null && !c.equals(a) && c.endsWith(" with the OSM pits import"), "a step after the run is a run of its own", c);
			check(c != null && !c.equals(d), "two steps by themselves are two runs", c + " / " + d);
			Reports.Run first = Reports.beginChain("OSM track import"), second = Reports.beginChain("OSM track import");
			Reports.endChain(first);
			check(Reports.run("OSM pits import") == second, "ending a run another has replaced leaves the other going on", second.line());
			Reports.endChain(second);
			check(Reports.run("OSM pits import") != second, "the other ends when it's ended", second.line());
			// the files an import replaces: kept in the replaced folder, in one named for when its run started
			Reports.Run replacing = Reports.beginChain("OSM track import");
			java.io.File xml = new java.io.File(track, "t.xml"), prj = new java.io.File(track, "t.prj.xml");
			java.nio.file.Files.write(xml.toPath(), "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
			List<String> said = new ArrayList<String>();
			List<String> replaced = OsmTrackImport.replace(track, prj, xml, said);
			java.io.File kept = new java.io.File(new java.io.File(new java.io.File(track, OsmTrackImport.REPLACED), replacing.folderName()), "t.xml");
			Reports.endChain(replacing);
			check(replaced.size() == 1 && replaced.get(0).startsWith("t.xml: 1 KB, written ") && replaced.get(0).contains("sha256 2d711642b726; kept as ")
				&& kept.isFile() && said.isEmpty(), "the file an import replaces is kept, and said with what it was", replaced + " " + kept);
			kept.delete();
			kept.getParentFile().delete();
			kept.getParentFile().getParentFile().delete();
			xml.delete();
			String editor = line(one, "Editor: ");
			check(editor != null && editor.startsWith("Editor: " + Properties.getInstance().version + ", sources ")
				&& editor.equals("Editor: " + EditorJar.editor()), "the heading says the editor's build stamp", editor);
		}
		catch (java.io.IOException e)
		{
			check(false, "the reports are saved", e.toString());
		}
		finally
		{
			for (String folder : new String[] { Reports.NAME, SourceFolder.NAME })
			{
				java.io.File[] made = new java.io.File(track, folder).listFiles();
				if (made != null)
					for (java.io.File f : made)
						f.delete();
				new java.io.File(track, folder).delete();
			}
			track.delete();
		}
	}

	/**
	 * The tags of what Check finds on a track: every message has a short, fixed one
	 * for its kind (a few lower-case words joined by hyphens: crack, side-overlap,
	 * radius-missing...) and is in one of the checks' groups, a report lists it with
	 * its tag, and the figures count by it.
	 *
	 * @param file the track
	 */
	private static void tags(java.io.File file)
	{
		java.util.Set<String> groups = new java.util.HashSet<String>(java.util.Arrays.asList("files", "sections", "heights", "surfaces", "objects", "terrain",
			"env-map", "lights", "graphic", "graphic-3d", "menu-images", "pits", "cameras", "segments", "borders", "track-width", "width-jumps",
			"curb-tapers", "strips", "crossings", "terrain-edges", "cracks", "seam-steps", "overlaps", "short-segments", "side-slopes", "side-widths",
			"sides-too-near", "no-barrier", "border-widths", "sides-off-ground", "flattened-sides", "missing-barriers", "profile", "header", "georeference", "unused-keys", "numbers"));
		java.util.regex.Pattern kind = java.util.regex.Pattern.compile("[a-z0-9]+(-[a-z0-9]+){0,4}");
		try
		{
			utils.check.LoadedTrack track = new utils.check.LoadedTrack(GameType.CARS_SPORTS_RACING, "", "");
			track.setVariableBorderWidthPreference(true);
			track = utils.check.TrackLoader.load(file, track, (title, message, error) -> {});
			List<CheckMessage> messages = Reports.messages(track);
			check(!messages.isEmpty(), "Check finds something on the track", messages.size() + " messages");
			String listed = Reports.check(messages), figures = new Reports.Figures().check(messages, null).lines();
			for (CheckMessage m : messages)
			{
				check(m.getTag() != null && m.getTag().length() <= 30 && kind.matcher(m.getTag()).matches(),
					"a message has a short tag for its kind (lower-case words joined by hyphens)", m.getTag() + ": " + m.getText());
				check(m.getGroup() != null && groups.contains(m.getGroup()), "a message is in one of the checks' groups", m.getGroup() + ": " + m.getText());
				check(listed.contains("  [" + m.getTag() + "] " + m.getText().trim().replaceAll("\\R", "\n    ")), "the report lists it with its tag",
					m.getText());
				check(figures.contains("  check [" + m.getTag() + "]: "), "the figures count it by its tag", m.getTag());
			}
		}
		catch (Exception e)
		{
			check(false, "the track is read", e.toString());
		}
	}

	/** @return a report's Run line without how long into the run it was saved (null for none) */
	private static String run(String line)
	{
		return line == null ? null : line.replaceFirst("; this report \\d+ s into it$", "");
	}

	/**
	 * A report's line.
	 *
	 * @param report the report's file
	 * @param start how the line starts
	 * @return the first line that starts so, or null
	 */
	private static String line(java.io.File report, String start) throws java.io.IOException
	{
		for (String line : java.nio.file.Files.readAllLines(report.toPath(), java.nio.charset.StandardCharsets.UTF_8))
			if (line.startsWith(start))
				return line;
		return null;
	}

	/**
	 * A message about a segment.
	 *
	 * @param text the message
	 * @param x0 where the segment's center line starts, x
	 * @param y0 and y
	 * @param x1 where it ends, x
	 * @param y1 and y
	 * @return the message
	 */
	private static CheckMessage about(String text, double x0, double y0, double x1, double y1)
	{
		Segment segment = new Straight();
		segment.startTrackCenter.x = x0;
		segment.startTrackCenter.y = y0;
		segment.endTrackCenter.x = x1;
		segment.endTrackCenter.y = y1;
		return new CheckMessage(text, Subject.segment(segment, null), false);
	}

	/**
	 * What Check found, as Reports.found has it for these messages.
	 *
	 * @param messages the messages
	 * @return them, with their places
	 */
	private static Reports.Found found(List<CheckMessage> messages)
	{
		try
		{
			java.lang.reflect.Constructor<Reports.Found> made = Reports.Found.class.getDeclaredConstructor(List.class);
			made.setAccessible(true);
			return made.newInstance(messages);
		}
		catch (ReflectiveOperationException e)
		{
			throw new IllegalStateException(e);
		}
	}

	/**
	 * Prints a check's result, counting it when it failed.
	 *
	 * @param ok whether it passed
	 * @param what what it checks
	 * @param detail what was found
	 */
	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + ": " + detail);
		if (!ok)
			failed++;
	}
}
