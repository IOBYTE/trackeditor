/*
 *   PitsSectionCheck.java
 *
 *    This file is part of the track editor.
 *
 *    The track editor is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    The track editor is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 */
package utils;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import utils.geo.PitsJob;

/**
 * Checks the pits' section of a command file both ways ([osm pits import]): as Fit
 * the Lane writes it (PitsJob.section, the pits' report's "To run it again", which
 * the editor's pits dialog and the import command both write) and as the import
 * command reads it (OsmTrackImport.PitsSettings, with then pits = yes). It fails
 * when:
 * <ul>
 * <li>the section has a value whose name the command doesn't know (PitsJob.NAMES),
 * has one twice, or has them out of NAMES' order;</li>
 * <li>the command doesn't read back the raceways and barriers the section names, how
 * many pits and the speed limit, or reads a section without barriers (no features'
 * download) or without a number of pits or speed limit (OpenStreetMap has none) as
 * having them;</li>
 * <li>the command takes a number of pits that isn't a whole number of 1 or more, a
 * speed limit that isn't a number from 1 to 1000 km/h, an empty raceways or barriers,
 * or a name it doesn't know;</li>
 * <li>a section with no values doesn't leave them as the dialog has them at first:
 * the source folder's downloads, OpenStreetMap's number and speed limit;</li>
 * <li>a download named by its path in the track's folder isn't looked for there, or
 * one with a full path isn't taken as it is.</li>
 * </ul>
 * Usage: PitsSectionCheck (no arguments)
 */
public class PitsSectionCheck
{
	/** the checks failed so far */
	private static int	failed;

	/** Not made: the checks are static. */
	private PitsSectionCheck()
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
		File folder = Files.createTempDirectory("pits-section").toFile();
		File raceways = new File(folder, "source/osm_raceways.json"), barriers = new File(folder, "source/osm_barriers.json");
		raceways.getParentFile().mkdirs();
		Files.write(raceways.toPath(), new byte[] { '{', '}' });
		Files.write(barriers.toPath(), new byte[] { '{', '}' });
		try
		{
			String rest = "The pits as they are here:\n  Side: right (OpenStreetMap: where most of the lane is)\n  Entry: 4372.7 m along the lap (OpenStreetMap)\n";
			String both = roundTrip(true, "source/osm_raceways.json", raceways, "source/osm_barriers.json", barriers, 27, "OpenStreetMap: the pit buildings", 80,
				"OpenStreetMap: its maxspeed tag", rest);
			check(both.isEmpty(), "the downloads, a number and a speed limit: the section's names known, once each, in order, and read back", both);
			String none = roundTrip(false, "source/osm_raceways.json", raceways, null, barriers, 0, "", Double.NaN, "", rest);
			check(none.isEmpty(), "no features' download, no pit buildings, no speed limit: read back as none of them", none);
			String other = roundTrip(true, "mine/raceways.json", raceways, "/full/path/barriers.json", barriers, 12, "the command file", 60, "the command file", rest);
			check(other.isEmpty(), "other downloads, as given", other);
			// none given: as the dialog has them at first
			OsmTrackImport.PitsSettings empty = new OsmTrackImport.PitsSettings("check.ini", new ArrayList<CommandFile.Value>());
			check(empty.problems.isEmpty() && empty.raceways == null && empty.barriers == null && empty.pits == 0 && Double.isNaN(empty.speed),
				"no values: the source folder's downloads, OpenStreetMap's number and speed limit", empty.problems.toString());
			// empty, as the dialog's fields may be: OpenStreetMap's
			List<CommandFile.Value> blank = new ArrayList<CommandFile.Value>();
			blank.add(new CommandFile.Value("pits", "", 7));
			blank.add(new CommandFile.Value("speed limit", "", 8));
			OsmTrackImport.PitsSettings blanks = new OsmTrackImport.PitsSettings("check.ini", blank);
			check(blanks.problems.isEmpty() && blanks.pits == 0 && Double.isNaN(blanks.speed), "pits and speed limit empty: OpenStreetMap's",
				blanks.problems.toString());
			// mistakes
			mistake("check.ini:7: pits:", "pits = 0");
			mistake("check.ini:7: pits:", "pits = -3");
			mistake("check.ini:7: pits:", "pits = 2.5");
			mistake("check.ini:7: pits:", "pits = many");
			mistake("check.ini:7: speed limit:", "speed limit = 0");
			mistake("check.ini:7: speed limit:", "speed limit = 2000");
			mistake("check.ini:7: speed limit:", "speed limit = fast");
			mistake("check.ini:7: raceways:", "raceways = ");
			mistake("check.ini:7: barriers:", "barriers = ");
			List<CommandFile.Value> unknown = new ArrayList<CommandFile.Value>();
			unknown.add(new CommandFile.Value("pits", "1", 2));
			unknown.add(new CommandFile.Value("pit length", "15", 3));
			unknown.add(new CommandFile.Value("pits", "2", 4));
			List<String> problems = OsmTrackImport.names(unknown, PitsJob.NAMES);
			check(problems.size() == 2, "a name the command doesn't know, and one twice, are mistakes", problems.toString());
			// where the downloads are looked for
			File given = OsmTrackImport.PitsSettings.file(folder.getPath(), "mine/raceways.json", raceways);
			check(given.equals(new File(folder, "mine/raceways.json")), "a download's path: in the track's folder", given.getPath());
			File full = new File(folder, "elsewhere.json").getAbsoluteFile();
			File asIs = OsmTrackImport.PitsSettings.file(folder.getPath(), full.getPath(), raceways);
			check(asIs.equals(full), "a download's full path: as it is", asIs.getPath());
			File otherwise = OsmTrackImport.PitsSettings.file(folder.getPath(), null, raceways);
			check(otherwise.equals(raceways), "no download given: the source folder's", otherwise.getPath());
		}
		finally
		{
			new File(folder, "source/osm_raceways.json").delete();
			new File(folder, "source/osm_barriers.json").delete();
			new File(folder, "source").delete();
			folder.delete();
		}
		System.out.println(failed == 0 ? "all ok" : failed + " FAILED");
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * Writes a section (PitsJob.section) and reads it back (OsmTrackImport.PitsSettings).
	 *
	 * @param used whether Fit the Lane used the values
	 * @param raceways the raceways, as the section names them
	 * @param racewaysFile the raceways' file
	 * @param barriers the barriers, as the section names them; null for none
	 * @param barriersFile the barriers' file
	 * @param pits how many pits, 0 for none known
	 * @param pitsFrom where the number is from
	 * @param speed the speed limit, NaN for none
	 * @param speedFrom where it's from
	 * @param rest the values Fit the Lane takes from OpenStreetMap, as the report has them
	 * @return what's wrong, after what was written; empty when nothing is
	 */
	private static String roundTrip(boolean used, String raceways, File racewaysFile, String barriers, File barriersFile, int pits, String pitsFrom, double speed,
		String speedFrom, String rest)
	{
		CommandFile.Text section = new CommandFile.Text(PitsJob.SECTION);
		PitsJob.section(section, used, raceways, racewaysFile, barriers, barriersFile, pits, pitsFrom, speed, speedFrom, rest);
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
			known &= PitsJob.NAMES.contains(name);
			once &= !seen.contains(name);
			seen.add(name);
			int i = PitsJob.NAMES.indexOf(name);
			ordered &= i > at;
			at = Math.max(at, i);
			values.add(new CommandFile.Value(name, l.substring(eq + 1).trim(), line));
		}
		OsmTrackImport.PitsSettings read = new OsmTrackImport.PitsSettings("check.ini", values);
		boolean same = raceways.equals(read.raceways) && (barriers == null ? read.barriers == null : barriers.equals(read.barriers)) && read.pits == pits
			&& (Double.isNaN(speed) ? Double.isNaN(read.speed) : read.speed == speed);
		String wrong = (text.startsWith("[" + PitsJob.SECTION + "]\n") ? "" : " not its name first")
			+ (known ? "" : " unknown names " + seen) + (once ? "" : " a name twice " + seen) + (ordered ? "" : " out of order " + seen)
			+ (OsmTrackImport.names(values, PitsJob.NAMES).isEmpty() ? "" : " names the command doesn't take")
			+ (read.problems.isEmpty() ? "" : " mistakes " + read.problems)
			+ (text.contains("# Entry: 4372.7 m along the lap") && !text.contains("The pits as they are here") ? "" : " the rest not in comments as the report has them")
			+ (same ? "" : " read back as " + read.raceways + ", " + read.barriers + ", " + read.pits + ", " + read.speed);
		return wrong.isEmpty() ? "" : wrong + " (" + text.replace('\n', '|') + ")";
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
		OsmTrackImport.PitsSettings read = new OsmTrackImport.PitsSettings("check.ini", values);
		check(read.problems.size() == 1 && read.problems.get(0).startsWith(found), String.join("; ", lines) + " is a mistake", read.problems.toString());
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
