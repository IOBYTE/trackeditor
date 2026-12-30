/*
 *   PitsJob.java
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
package utils.geo;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import utils.CommandFile;
import utils.Reports;
import utils.SourceFolder;
import utils.check.TrackContext;
import utils.circuit.Georeference;

/**
 * The pits from OpenStreetMap without the editor's window, as File > Import > Pits
 * from OpenStreetMap (gui.OsmPitsDialog) and the import command (then pits) both
 * have them: what OpenStreetMap has for the pits beside the track (OsmPits, from
 * the downloads the track's import kept in its source folder), whether it can be
 * used, the values the dialog shows and where each is from, the ones Fit the Lane
 * takes (PitLaneFit: how many pits and the speed limit; the rest it takes from
 * OpenStreetMap itself), and the report and command file section ("[osm pits
 * import]") it ends with, so a command line can fit the pits again the same way.
 */
public final class PitsJob
{
	/** the step, as its saved reports' names have it (utils.Reports) */
	public static final String			REPORT		= "OSM pits import";
	/** its command file's section (section), as its report ends with it */
	public static final String			SECTION		= "osm pits import";
	/** the names the section's values may have, in its order */
	public static final List<String>	NAMES		= Collections.unmodifiableList(Arrays.asList("raceways", "barriers", "pits", "speed limit"));
	/** the dialog's controls the section's values are from (its fields' names) */
	public static final String			PITS		= "pitsField", SPEED = "speedField";
	/** the dialog's controls whose values Fit the Lane takes from OpenStreetMap itself: in the section's comments, not its values */
	private static final String[]		FROM_OSM	= { "sideCombo", "entryField", "startField", "endField", "exitField", "laneWidthField",
		"pitLengthField" };
	/** the values, by their place in the dialog's rows (values, found, origins) */
	public static final int				ENTRY		= 0, START = 1, END = 2, EXIT = 3, LANE_WIDTH = 4, PIT_COUNT = 5, PIT_LENGTH = 6, SPEED_LIMIT = 7;
	/** the values' names, as the dialog's rows and the report have them */
	private static final String[]		ROWS		= { "Entry", "Pits start", "Pits end", "Exit", "Lane width", "Pits", "Pit length", "Speed limit" };
	/** the values' units, as the report has them */
	private static final String[]		UNITS		= { " m along the lap", " m along the lap", " m along the lap", " m along the lap", " m", "", " m",
		" km/h" };

	/** Not made: what it does is static. */
	private PitsJob()
	{
	}

	/**
	 * Why a track can't have its pits from OpenStreetMap.
	 *
	 * @param context the track
	 * @param trackPath the track's folder
	 * @return why, or null when it can
	 */
	public static String problem(TrackContext context, String trackPath)
	{
		String problem = BackgroundImageJob.problem(context);
		if (problem != null)
			return problem;
		if (!raceways(trackPath).isFile())
			return "The track's " + SourceFolder.NAME + " folder has no " + RacewayImport.RACEWAYS_SAVED
				+ ": the pits are found in the raceways the track was imported from\n(File > Import > Track from OpenStreetMap keeps them there).";
		return null;
	}

	/**
	 * The raceways the track was imported from, kept in its source folder.
	 *
	 * @param trackPath the track's folder
	 * @return the file
	 */
	public static File raceways(String trackPath)
	{
		return SourceFolder.file(trackPath, RacewayImport.RACEWAYS_SAVED);
	}

	/**
	 * The features' download (buildings, walls), kept in the track's source folder.
	 *
	 * @param trackPath the track's folder
	 * @return the file
	 */
	public static File features(String trackPath)
	{
		return SourceFolder.file(trackPath, FeaturesImport.SAVED);
	}

	/**
	 * Where the editor's frame is on the earth, from the track's Georeference.
	 *
	 * @param context the track
	 * @return the frame
	 */
	public static Imagery.Frame frame(TrackContext context)
	{
		Georeference geo = context.getTrackData().getGeoreference();
		return new Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
	}

	/**
	 * Looks for the pits in the downloads, for the track as it is.
	 *
	 * @param context the track
	 * @param raceways the raceways' download
	 * @param features the features' download, or a file that isn't there for none
	 * @return what OpenStreetMap has for the pits
	 * @throws IOException a download can't be read
	 */
	public static OsmPits.Proposal find(TrackContext context, File raceways, File features) throws IOException
	{
		Imagery.Frame frame = frame(context);
		context.getTrackData().calculateSegmentValues(context);
		return OsmPits.propose(context, frame, new String(Files.readAllBytes(raceways.toPath()), "UTF-8"),
			features.isFile() ? new String(Files.readAllBytes(features.toPath()), "UTF-8") : null);
	}

	/**
	 * Where the pits were looked for, as the dialog's status line says it.
	 *
	 * @param raceways the raceways' download
	 * @param features the features' download, or a file that isn't there for none
	 * @return the line
	 */
	public static String status(File raceways, File features)
	{
		SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
		return "From the raceways downloaded " + date.format(new Date(raceways.lastModified())) + (features.isFile()
			? " and the features downloaded " + date.format(new Date(features.lastModified())) : " (no features' download: no buildings or pit wall looked for)")
			+ ", in the track's " + SourceFolder.NAME + " folder.";
	}

	/**
	 * Whether the pit lane's entry can be used: attached to the track as OpenStreetMap
	 * has it (none made up), where the outline starts to split from the track.
	 *
	 * @param p what OpenStreetMap has
	 * @return whether it can
	 */
	public static boolean entryOk(OsmPits.Proposal p)
	{
		return p.entryAttached && !p.entryMadeUp && p.entryFromOutline;
	}

	/**
	 * Whether the pit lane's exit can be used: attached to the track as OpenStreetMap
	 * has it (none made up), where the outline finishes merging with the track.
	 *
	 * @param p what OpenStreetMap has
	 * @return whether it can
	 */
	public static boolean exitOk(OsmPits.Proposal p)
	{
		return p.exitAttached && !p.exitMadeUp && p.exitFromOutline;
	}

	/**
	 * Why what OpenStreetMap has can't be used: only with enough to go on, a lane
	 * beside the track with an outline, and an entry or exit attached to the track as
	 * OpenStreetMap has them (none made up).
	 *
	 * @param p what OpenStreetMap has
	 * @return why, or null when it can be
	 */
	public static String unusable(OsmPits.Proposal p)
	{
		boolean entryAttached = p.entryAttached && !p.entryMadeUp, exitAttached = p.exitAttached && !p.exitMadeUp;
		return p.side == null ? "OpenStreetMap has no pit lane beside the track."
			: !p.pitsAttached ? "The pit lane beside the pits is detached from the track as OpenStreetMap has it: the games have pits only on the track's side."
			: p.outline == null ? "OpenStreetMap has no outline for the pit lane: no area tagged as the pit lane, and no road's surface (area:highway=raceway) "
				+ "around it that isn't the track's too. Nor is there enough to make one from: an area in front of the garages, or the pit buildings, beside "
				+ "the pits. Without one, there isn't enough to go on."
			: !entryOk(p) && !exitOk(p) ? "Neither the pit lane's entry nor its exit can be used: its entry " + whyNot(entryAttached, "before") + ", and its exit "
				+ whyNot(exitAttached, "after") + "."
			: null;
	}

	/**
	 * When only the entry or only the exit can be used, which is left out and why.
	 *
	 * @param p what OpenStreetMap has (usable)
	 * @return the message, or null when both can be
	 */
	public static String leftOut(OsmPits.Proposal p)
	{
		boolean entryOk = entryOk(p), exitOk = exitOk(p);
		if (entryOk && exitOk)
			return null;
		boolean entryAttached = p.entryAttached && !p.entryMadeUp, exitAttached = p.exitAttached && !p.exitMadeUp;
		return "The pit lane's " + (entryOk ? "exit " + whyNot(exitAttached, "after") : "entry " + whyNot(entryAttached, "before")) + ", so it's left out: only its "
			+ (entryOk ? "entry" : "exit") + " is used.";
	}

	/**
	 * Why an entry or exit can't be used.
	 *
	 * @param attached whether it's attached to the track
	 * @param where "before" or "after" the pits
	 * @return it's detached, or the outline doesn't meet the track there
	 */
	private static String whyNot(boolean attached, String where)
	{
		return attached ? "isn't known well enough (the outline doesn't meet the track " + where + " the pits)"
			: "is detached from the track as OpenStreetMap has it";
	}

	/**
	 * The values as OpenStreetMap gives them, as the dialog's fields get them: empty
	 * for an entry or exit that can't be used, or for a value OpenStreetMap doesn't
	 * have.
	 *
	 * @param p what OpenStreetMap has (usable)
	 * @return the values, in the rows' order (ENTRY ... SPEED_LIMIT)
	 */
	public static String[] found(OsmPits.Proposal p)
	{
		return new String[] { entryOk(p) ? along(p, p.entry) : "", along(p, p.pitsStart()), along(p, p.pitsEnd()), exitOk(p) ? along(p, p.exit) : "",
			size(p.laneWidth), p.pits > 0 ? Integer.toString(p.pits) : "", size(OsmPits.PIT_LENGTH), size(p.speedLimit) };
	}

	/**
	 * The values as OpenStreetMap gives them for the pit generator (OsmPitInputs): as
	 * found, but with the entry and exit when they're attached to the track, which
	 * is all it needs (it has no use for the outline).
	 *
	 * @param p what OpenStreetMap has (OsmPitInputs.unusable: usable)
	 * @return the values, in the rows' order (ENTRY ... SPEED_LIMIT)
	 */
	public static String[] generatorFound(OsmPits.Proposal p)
	{
		String[] found = found(p);
		found[ENTRY] = along(p, p.entry);
		found[EXIT] = along(p, p.exit);
		return found;
	}

	/**
	 * Where each value is from, as OpenStreetMap gave it.
	 *
	 * @param p what OpenStreetMap has (usable)
	 * @return the words, in the rows' order (ENTRY ... SPEED_LIMIT)
	 */
	public static String[] origins(OsmPits.Proposal p)
	{
		String entry = p.entryFromOutline && p.outlineMade ? "OpenStreetMap: where the lane leaves the track" + (p.entryNode != 0 ? " (node " + p.entryNode + ")" : "")
			: p.entryFromOutline ? "OpenStreetMap: where the outline starts to split" + (p.entryNode != 0 ? " (node " + p.entryNode + ")" : "")
			: p.entryMadeUp ? "made up: a ramp to where the lane is attached"
			: p.entryBranch != null ? "OpenStreetMap: " + p.entryBranch + (p.entryNode != 0 ? ", node " + p.entryNode : "") + " (the lane's own is detached)"
			: p.entryNode != 0 ? "OpenStreetMap: node " + p.entryNode + ", shared with the track" : "OpenStreetMap: the lane's first point";
		String exit = p.exitFromOutline && p.outlineMade ? "OpenStreetMap: where the lane joins the track" + (p.exitNode != 0 ? " (node " + p.exitNode + ")" : "")
			: p.exitFromOutline ? "OpenStreetMap: where the outline finishes merging" + (p.exitNode != 0 ? " (node " + p.exitNode + ")" : "")
			: p.exitMadeUp ? "made up: a ramp from where the lane is attached"
			: p.exitNode != 0 ? "OpenStreetMap: node " + p.exitNode + ", shared with the track" : "OpenStreetMap: the lane's last point";
		boolean buildings = !Double.isNaN(p.buildingsStart);
		String place = buildings ? "OpenStreetMap: the pit buildings" : "OpenStreetMap: where the lane runs alongside";
		return new String[] { entry, place, place, exit, p.laneWidthMapped ? "OpenStreetMap: its width tag" : "default: OpenStreetMap doesn't say",
			p.pits > 0 ? "OpenStreetMap: the pit buildings" : "OpenStreetMap has no pit buildings", "default", Double.isNaN(p.speedLimit)
				? "OpenStreetMap doesn't say" : "OpenStreetMap: its maxspeed tag" };
	}

	/**
	 * Where the side's value is from, as OpenStreetMap gave it.
	 *
	 * @return the words
	 */
	public static String sideOrigin()
	{
		return "OpenStreetMap: where most of the lane is";
	}

	/**
	 * Where the entry or exit's value is from when it can't be used.
	 *
	 * @param p what OpenStreetMap has
	 * @param exit whether it's the exit (else the entry)
	 * @return why it's left out
	 */
	public static String leftOutOrigin(OsmPits.Proposal p, boolean exit)
	{
		boolean attached = exit ? p.exitAttached && !p.exitMadeUp : p.entryAttached && !p.entryMadeUp;
		return attached ? "the outline doesn't meet the track: left out" : "detached as OpenStreetMap has it: left out";
	}

	/**
	 * The pits' values, as the report has them: each with where it is along the lap
	 * and where it's from; or why what OpenStreetMap has can't be used.
	 *
	 * @param p what OpenStreetMap has, or null when the pits couldn't be looked for
	 * @param side the side, as it's chosen
	 * @param sideFrom where the side is from
	 * @param values the values, in the rows' order (ENTRY ... SPEED_LIMIT): as typed, or found
	 * @param wheres where each place along the lap is, in words (empty for none); null for no place
	 * @param froms where each value is from
	 * @param leftOut rows not wanted (PIT_COUNT, SPEED_LIMIT, ...)
	 * @return the lines, each ending with a line break
	 */
	public static String values(OsmPits.Proposal p, String side, String sideFrom, String[] values, String[] wheres, String[] froms, int... leftOut)
	{
		return values(p, p == null ? null : unusable(p), side, sideFrom, values, wheres, froms, leftOut);
	}

	/**
	 * As values, with why what OpenStreetMap has can't be used given: not Fit the
	 * Lane's reason (unusable), but the pit generator's (OsmPitInputs.unusable), say.
	 *
	 * @param unusable why, or null when it can be used
	 */
	public static String values(OsmPits.Proposal p, String unusable, String side, String sideFrom, String[] values, String[] wheres, String[] froms,
		int... leftOut)
	{
		if (p == null)
			return "The pits couldn't be looked for.\n";
		if (unusable != null)
			return "The pits can't be had from OpenStreetMap: " + unusable + "\n";
		StringBuilder b = new StringBuilder("The pits as they are here:\n");
		b.append("  Side: ").append(side).append(" (").append(sideFrom).append(")\n");
		for (int i = 0; i < ROWS.length; i++)
		{
			boolean out = false;
			for (int l : leftOut)
				out |= l == i;
			if (out)
				continue;
			String value = values[i] == null ? "" : values[i].trim();
			b.append("  ").append(ROWS[i]).append(": ").append(value.isEmpty() ? "none" : value + UNITS[i]);
			if (wheres != null && wheres[i] != null && !wheres[i].isEmpty())
				b.append(", ").append(wheres[i]);
			b.append(" (").append(froms[i]).append(")\n");
		}
		return b.toString();
	}

	/**
	 * Where each place along the lap is, in words, as the dialog shows them.
	 *
	 * @param p what OpenStreetMap has (usable)
	 * @param values the values, in the rows' order: the places are ENTRY ... EXIT
	 * @return the words, in the rows' order (empty for a place that isn't a number); null for the rows that aren't places
	 */
	public static String[] wheres(OsmPits.Proposal p, String[] values)
	{
		String[] wheres = new String[ROWS.length];
		for (int i = ENTRY; i <= EXIT; i++)
		{
			double a = number(values[i]);
			wheres[i] = Double.isNaN(a) ? "" : p.where(a);
		}
		return wheres;
	}

	/**
	 * Every value Fit the Lane uses, as a command file's section ("[osm pits
	 * import]"): the downloads it fits to, from the track's source folder (the
	 * raceways; the barriers, the features' download, when there is one), how many
	 * pits and the speed limit, each with where it's from in a comment. The rest
	 * (the side, the entry, the pits' start and end, the exit, the lane's width, the
	 * pit length) Fit the Lane takes from OpenStreetMap itself: they're in comments,
	 * as the dialog shows them.
	 *
	 * @param section where the lines go (its [name] line is the caller's)
	 * @param used whether Fit the Lane used them (else it would)
	 * @param raceways the raceways' download, as the section names it (its path in the track's folder)
	 * @param racewaysFile the raceways' download
	 * @param barriers the features' download, as the section names it; null for none
	 * @param barriersFile the features' download; null for none
	 * @param pits how many pits, 0 for none known
	 * @param pitsFrom where the number is from (empty for nowhere)
	 * @param speed the speed limit, km/h, NaN for none
	 * @param speedFrom where the speed limit is from (empty for nowhere)
	 * @param rest the rest as the report has them (values without the pits and the speed limit)
	 */
	public static void section(CommandFile.Section section, boolean used, String raceways, File racewaysFile, String barriers, File barriersFile, int pits,
		String pitsFrom, double speed, String speedFrom, String rest)
	{
		section(section, used ? "the values the last Fit the Lane used: a command line fits the pits again with them"
			: "the values Fit the Lane would use (it hasn't been run since the dialog opened): a command line fits the pits with them", raceways,
			racewaysFile, barriers, barriersFile, pits, pitsFrom, speed, speedFrom, "the rest Fit the Lane takes from OpenStreetMap itself, as the dialog shows it:",
			rest.replaceFirst("^The pits as they are here:\\R", ""));
	}

	/**
	 * The section for pits added with the pit generator (OsmPitInputs) in place of Fit
	 * the Lane, in the games and modes that can't have it: the same values, the rest
	 * (the side and the lengths) taken from OpenStreetMap too, and in comments.
	 *
	 * @param section where the lines go (its [name] line is the caller's)
	 * @param used whether the pits were added with them (else they would be)
	 * @param raceways the raceways' download, as the section names it
	 * @param racewaysFile the raceways' download
	 * @param barriers the features' download, as the section names it; null for none
	 * @param barriersFile the features' download; null for none
	 * @param pits how many pits, 0 for none known
	 * @param pitsFrom where the number is from (empty for nowhere)
	 * @param speed the speed limit, km/h, NaN for none
	 * @param speedFrom where the speed limit is from (empty for nowhere)
	 * @param rest the rest, a line each
	 */
	public static void generatorSection(CommandFile.Section section, boolean used, String raceways, File racewaysFile, String barriers, File barriersFile,
		int pits, String pitsFrom, double speed, String speedFrom, String rest)
	{
		section(section, used ? "the values the pits were added with: a command line adds them again with them"
			: "the values the pits would be added with", raceways, racewaysFile, barriers, barriersFile, pits, pitsFrom, speed, speedFrom,
			"the rest is OpenStreetMap's, and the pits dialog's defaults:", rest);
	}

	/** The section, with what's said of its values (how) and before the rest (restIs): see the other two. */
	private static void section(CommandFile.Section section, String how, String raceways, File racewaysFile, String barriers, File barriersFile, int pits,
		String pitsFrom, double speed, String speedFrom, String restIs, String rest)
	{
		section.comment(how);
		section.line("raceways", raceways);
		section.comment("in the track's folder: the pit lane, its outline and the pit buildings" + downloaded(racewaysFile));
		if (barriers != null)
		{
			section.line("barriers", barriers);
			section.comment("in the track's folder: the pit wall and guard rails" + downloaded(barriersFile));
		}
		else
			section.comment("barriers: none (no features' download), so no pit wall or guard rails are looked for");
		section.control("pits", PITS, pits > 0 ? Integer.toString(pits) : "");
		section.comment("how many" + from(pitsFrom, pits <= 0 ? "none known" : ""));
		section.control("speed limit", SPEED, size(speed));
		section.comment("km/h, empty for none" + from(speedFrom, ""));
		section.comment(restIs);
		section.comment(rest.replaceAll("(?m)^[ \\t]+", "").trim());
		section.hidden(FROM_OSM);
	}

	/**
	 * The report, as the dialog's Report shows it and Save report keeps it: where the
	 * pits were looked for, the values as they are, what the last Fit the Lane did and
	 * how many messages Check finds now; kept, with Check's messages, what the fit
	 * changed in them, what OpenStreetMap has (OsmPits.Proposal.report), and every
	 * value the last fit used as a command file's section.
	 *
	 * @param status where the pits were looked for (status)
	 * @param values the values as they are (values)
	 * @param fitted what the last Fit the Lane did, or what's said instead when it hasn't run
	 * @param now what Check finds now
	 * @param changed what changed in Check's messages since before the fit; null for no fit that changed the track
	 * @param found what OpenStreetMap has (OsmPits.Proposal.report), or what's said instead
	 * @param parameters the section, a line each
	 * @return { what's shown, what's kept }
	 */
	public static String[] report(String status, String values, String fitted, Reports.Found now, Reports.Changes changed, String found, String parameters)
	{
		return report(status, values, fitted, now, changed, found, parameters, null, null);
	}

	/**
	 * What failed or was left unfinished, for the report: why the pits weren't fitted
	 * (OpenStreetMap's can't be used, or Fit the Lane didn't change the track, or wasn't
	 * run), the entry or exit left out and where it is, and the pit wall and rails not
	 * looked for without the features' download.
	 *
	 * @param p what OpenStreetMap has, or null when it couldn't be looked for
	 * @param fitted what the fit said (Fit the Lane's report, or why it didn't change the track)
	 * @param barriers whether there's a features' download
	 * @return a line each
	 */
	public static List<String> unfinished(OsmPits.Proposal p, String fitted, boolean barriers)
	{
		List<String> lines = new java.util.ArrayList<String>();
		if (p == null)
		{
			lines.add("the pits couldn't be looked for: the downloads can't be read");
			return lines;
		}
		String unusable = unusable(p), leftOut = leftOut(p);
		if (unusable != null)
			lines.add("the pits aren't fitted: " + unusable);
		else if (leftOut != null)
		{
			String where = p.where(entryOk(p) ? p.exit : p.entry);
			lines.add(leftOut + (where != null ? " (" + (entryOk(p) ? "the exit" : "the entry") + " " + where + ")" : ""));
		}
		if (fitted != null && (fitted.startsWith("Fit the Lane didn't") || fitted.startsWith("Fit the Lane wasn't") || fitted.startsWith("Fit the Lane hasn't")))
			lines.add(fitted.trim());
		if (!barriers && unusable == null)
			lines.add("there's no features' download, so no pit wall or guard rails were looked for");
		return lines;
	}

	/**
	 * As report, with what Check found after each stage of the fit, and what failed or
	 * was left unfinished.
	 *
	 * @param stages what Check found after each stage of the fit (PitLaneFit.fit), or null
	 * @param notDone what failed or was left unfinished, with where (unfinished), or null
	 */
	public static String[] report(String status, String values, String fitted, Reports.Found now, Reports.Changes changed, String found, String parameters,
		Reports.Stages stages, List<String> notDone)
	{
		return report(status, values, fitted, "the fit", now, changed, found, parameters, stages, notDone);
	}

	/**
	 * As report, for pits put on the track by a step called something else than the fit.
	 *
	 * @param step what the step is called, in words: "the fit"
	 */
	public static String[] report(String status, String values, String fitted, String step, Reports.Found now, Reports.Changes changed, String found,
		String parameters, Reports.Stages stages, List<String> notDone)
	{
		Reports.stepChecked(REPORT, now.messages);
		String shown = status + "\n\n" + values + "\n" + fitted.trim()
			+ "\n\nCheck: " + now.messages.size() + (now.messages.size() == 1 ? " message" : " messages")
			+ (changed != null ? String.format(Locale.US, ", %s new since " + step + ", %s gone", changed.brought.isEmpty() ? "none" : changed.brought.size() + "",
				changed.gone.isEmpty() ? "none" : changed.gone.size() + "") : "")
			+ " (Save report lists them).";
		List<String> undone = notDone != null ? notDone : new java.util.ArrayList<String>();
		String text = shown + "\n\n" + Reports.unfinished(undone) + "\n" + new Reports.Figures().add("failed or unfinished", undone.size())
			.check(now.messages, changed).lines() + "\nCheck: " + Reports.check(now.messages)
			+ (changed != null ? changed.lines(step) : "") + (stages != null ? stages.lines() : "")
			+ "\nWhat OpenStreetMap has\n" + found.replaceAll("(?m)^", "  ") + "\n"
			+ "\nTo run it again (a command file's section)\n\n" + parameters;
		return new String[] { shown, text };
	}

	/**
	 * When a download was made, as the section says it.
	 *
	 * @param file the download
	 * @return ", downloaded" and the file's date; ": not there" for none
	 */
	private static String downloaded(File file)
	{
		return file != null && file.isFile() ? ", downloaded " + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(file.lastModified())) : ": not there";
	}

	/**
	 * Where a value is from, as the section says it.
	 *
	 * @param from where it's from (empty for nowhere)
	 * @param otherwise what's said when that's empty
	 * @return ": " and where it's from (else otherwise); empty for neither
	 */
	private static String from(String from, String otherwise)
	{
		String text = from == null ? "" : from.trim();
		return !text.isEmpty() ? ": " + text : !otherwise.isEmpty() ? ": " + otherwise : "";
	}

	/**
	 * A place along the lap, as the dialog shows it.
	 *
	 * @param p what OpenStreetMap has, or null
	 * @param v how far along the lap, m
	 * @return it from the start line round to the lap's length, to 0.1 m
	 */
	public static String along(OsmPits.Proposal p, double v)
	{
		double lap = p == null ? Double.NaN : p.lap();
		return size(Double.isNaN(lap) || Double.isNaN(v) ? v : ((v % lap) + lap) % lap);
	}

	/**
	 * A value, as the dialog shows it.
	 *
	 * @param v the value
	 * @return it to 0.1, without a needless ".0"; empty for NaN
	 */
	public static String size(double v)
	{
		if (Double.isNaN(v))
			return "";
		double r = Math.round(v * 10) / 10.0;
		return r == Math.rint(r) ? Long.toString((long) r) : String.format(Locale.US, "%.1f", r);
	}

	/**
	 * A number as it's typed.
	 *
	 * @param s the text
	 * @return its value, NaN when it isn't one
	 */
	public static double number(String s)
	{
		try
		{
			return Double.parseDouble(s.trim());
		}
		catch (NumberFormatException e)
		{
			return Double.NaN;
		}
	}
}
