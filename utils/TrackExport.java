/*
 *   TrackExport.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Vector;
import java.util.concurrent.TimeUnit;

import utils.check.TrackContext;
import utils.check.Trackgen;
import utils.circuit.GraphicObject;
import utils.circuit.TerrainGeneration;
import utils.geo.ElevationMapJob;

/**
 * Makes a track's 3D files with the game's programs, as Export, All does: trackgen
 * for an .ac track; for an .acc one trackgen and then accc (TORCS, CSR, and Speed
 * Dreams when chosen), or Speed Dreams' trackgen alone. The commands are the ones the
 * editor's window runs too (gui.EditorFrame, gui.TrackgenPanel). Running them here
 * (run) needs no window: it's how the import command exports (then export all), and
 * the export command (OsmTrackImport).
 * <p>
 * Trackgen can end with exit status 0 after an error (CSR's goes on without the
 * terrain when it can't build it), so its output is searched for errors, and the file
 * it's run for has to be written anew.
 */
public final class TrackExport
{
	/** the command file's section the export's values are in (section), and its report's name */
	public static final String			SECTION	= "export all";
	/** the names the section's values may have, in its order */
	public static final List<String>	NAMES	= Collections.unmodifiableList(Arrays.asList("type", "raceline", "start bridge",
		"without elevation map", "bin folder", "time limit"));
	/** how many of the programs' warnings its report has at most */
	private static final int			MOST_LINES	= 200;

	/** whether to make an .acc track; an .ac one else */
	public boolean						acc;
	/** whether an .acc track gets the raceline layer */
	public boolean						raceline;
	/** whether trackgen makes the start bridge; null as the project says (Properties.isStartBridge) */
	public Boolean						startBridge;
	/** whether to export a track with no elevation map that could have one */
	public boolean						withoutElevationMap;
	/** whether Speed Dreams' .acc track is made with accc, as the editor's Preferences have it; the others' always is */
	public boolean						speedDreamsAccc;
	/** the folder trackgen and accc are in, or null to find them as the editor does without one */
	public String						binDirectory;
	/** the game's data folder, or null */
	public String						dataDirectory;
	/** the game's local folder (Speed Dreams'), or null */
	public String						localDirectory;
	/** how long each program may take, minutes; 0 for no limit */
	public double						timeLimit;

	/** What a program said and how it ended. */
	private static final class Ran
	{
		/** its exit status */
		int					status	= -1;
		/** why it has none, or null */
		String				problem;
		/** how long it took, s */
		double				seconds;
		/** its errors */
		final List<String>	errors	= Collections.synchronizedList(new ArrayList<String>());
		/** its warnings */
		final List<String>	warnings	= Collections.synchronizedList(new ArrayList<String>());
		/** the last lines it printed that are neither */
		final List<String>	last	= Collections.synchronizedList(new ArrayList<String>());
	}

	/**
	 * What's wrong with two graphic objects' names.
	 *
	 * @param context the track
	 * @return the name two of them have, or null
	 */
	public static String duplicateObject(TrackContext context)
	{
		Vector<GraphicObject> objects = context.getTrackData().getGraphicObjects();
		for (int i = 0; i < objects.size() - 1; i++)
			for (int j = i + 1; j < objects.size(); j++)
				if (objects.get(i).getName().equals(objects.get(j).getName()))
					return objects.get(i).getName();
		return null;
	}

	/**
	 * Trackgen's options the track and its project have.
	 *
	 * @param context the track
	 * @param startBridge whether trackgen makes the start bridge (Properties > Terrain)
	 * @param additional the export's own options, such as " -r" or " -E 4", or null
	 * @return the options, or null when there are none
	 */
	public static String options(TrackContext context, boolean startBridge, String additional)
	{
		String args = additional;
		String reliefBorder = context.getTrackData().getGraphic().getTerrainGeneration().getReliefBorder();
		if ("yes".equals(reliefBorder))
			args = (args == null ? "" : args) + " -B";
		// the project's choice (Properties > Terrain)
		if (!startBridge && context.getGameType().hasNoBridgeTrackgen())
			args = (args == null ? "" : args) + " -nb";
		// the stepped elevation map's height bands, for the exports that write it (Properties > Terrain)
		int heightSteps = Properties.getInstance().getElevationHeightSteps();
		if (heightSteps > 0 && additional != null && (additional.contains("-E 4") || additional.contains("-E 0")))
			args = (args == null ? "" : args) + " -H " + heightSteps;
		return args;
	}

	/** @return options as trackgen gets them, each its own argument: " -E 0" is "-E", "0" */
	private static List<String> split(String options)
	{
		List<String> args = new ArrayList<String>();
		if (options != null)
			for (String arg : options.trim().split("\\s+"))
				if (!arg.isEmpty())
					args.add(arg);
		return args;
	}

	/** @return trackgen's command for a track, without what it's to do */
	private static List<String> trackgen(TrackContext context, String trackgen, String trackPath)
	{
		List<String> command = new ArrayList<String>();
		command.add(trackgen);
		command.add("-c");
		command.add(context.getTrackData().getHeader().getCategory());
		command.add("-n");
		command.add(new File(trackPath).getName());
		// where the track is (CSR and Speed Dreams): accc reads the files trackgen makes there
		command.addAll(Trackgen.folderArgs(context.getGameType(), trackPath));
		return command;
	}

	/**
	 * How trackgen alone makes a track: the .ac one, or Speed Dreams' .acc.
	 *
	 * @param context the track
	 * @param trackgen the trackgen to run (Trackgen.path)
	 * @param trackPath the track's folder
	 * @param options trackgen's other options (options), or null
	 * @param acc whether to make an .acc track (Speed Dreams')
	 * @return the command
	 */
	public static List<String> trackgenCommand(TrackContext context, String trackgen, String trackPath, String options, boolean acc)
	{
		List<String> command = trackgen(context, trackgen, trackPath);
		command.addAll(split(options));
		if (acc)
			command.add("--acc");
		// don't create everything for race line
		else if (!command.contains("-r"))
			command.add("-a");
		return command;
	}

	/**
	 * How TORCS and CSR (and Speed Dreams when chosen) make an acc track, one program
	 * after the other, like TORCS's tracks are made: trackgen checks the track (-z),
	 * makes the track, terrain and objects (-a), then the raceline layer (-r) for a
	 * raceline export, and accc groups them into the acc file with the track's accc
	 * settings.
	 *
	 * @param context the track
	 * @param trackgen the trackgen to run (Trackgen.path)
	 * @param accc the accc to run (Trackgen.acccPath)
	 * @param trackPath the track's folder
	 * @param options trackgen's other options (options): -r for the raceline, -B and so
	 *            on; or null
	 * @return the commands
	 */
	public static List<List<String>> acccCommands(TrackContext context, String trackgen, String accc, String trackPath, String options)
	{
		List<String> other = split(options);
		boolean raceline = other.removeAll(Collections.singleton("-r"));
		List<List<String>> steps = new ArrayList<List<String>>();

		List<String> check = trackgen(context, trackgen, trackPath);
		check.add("-z");
		steps.add(check);

		List<String> all = trackgen(context, trackgen, trackPath);
		all.addAll(other);
		all.add("-a");
		if (context.getGameType().hasQuietTrackgen())
			all.add("-q");
		steps.add(all);

		// trackgen writes the files next to the track (see Trackgen.problem for TORCS,
		// and Trackgen.folderArgs for the others)
		String base = trackPath + File.separator + new File(trackPath).getName();
		if (raceline)
		{
			List<String> racelineLayer = trackgen(context, trackgen, trackPath);
			racelineLayer.add("-r");
			steps.add(racelineLayer);
		}

		TerrainGeneration terrain = context.getTerrainGeneration();
		List<String> command = new ArrayList<String>(Arrays.asList(accc, "-g", base + ".acc", "-l0", base + ".ac"));
		if (raceline)
			command.addAll(Arrays.asList("-l1", base + "-trk-raceline.ac"));
		for (int i = 2; i >= 0; i--)
			command.addAll(Arrays.asList("-d" + (i + 1), acccNumber(terrain.getAccGroupDistanceOrDefault(i))));
		command.addAll(Arrays.asList("-S", acccNumber(terrain.getAccSplitDistanceOrDefault())));
		if (terrain.getAccExtendedStripsOrDefault())
			command.add("-es");
		steps.add(command);
		return steps;
	}

	/** @return the number as accc reads it: TORCS's accc reads whole numbers */
	private static String acccNumber(double value)
	{
		if (value == Math.rint(value) && Math.abs(value) < 1e15)
			return Long.toString((long) value);
		return Double.toString(value);
	}

	/**
	 * The errors and warnings in a line a program wrote to its error output.
	 *
	 * @param game the track's game
	 * @param accc whether accc wrote it: it writes its progress there too, so only its
	 *            errors are
	 * @param line the line
	 * @return what the editor shows of it: none when it's neither
	 */
	public static List<String> problems(GameType game, boolean accc, String line)
	{
		List<String> found = new ArrayList<String>();
		if (accc)
		{
			String lower = line.toLowerCase(java.util.Locale.ROOT);
			if (lower.contains("couldn't") || lower.contains("cannot") || lower.contains("error"))
				found.add(line);
			return found;
		}
		// TORCS trackgen writes its errors ("Cannot find ...") without a keyword
		if (game == GameType.TORCS)
		{
			if (!line.trim().isEmpty())
				found.add(line);
			return found;
		}
		int index = line.indexOf("Error");
		if (index != -1 && !line.contains("not released"))
			found.add(line.substring(index));
		for (String what : new String[] { "Warning", "FATAL:", "WARNING:", "libpng warning:" })
			if ((index = line.indexOf(what)) != -1)
				found.add(line.substring(index));
		return found;
	}

	/**
	 * Whether there's a program to run.
	 *
	 * @param program its path, or its name alone when it's to be found on the PATH
	 * @return why it can't be run, or null
	 */
	static String missing(String program)
	{
		File file = new File(program);
		if (file.getParent() != null)
			return file.isFile() || new File(program + ".exe").isFile() ? null : file.getName() + " isn't in " + file.getParent();
		String path = System.getenv("PATH");
		if (path != null)
			for (String folder : path.split(java.util.regex.Pattern.quote(File.pathSeparator)))
				if (new File(folder, program).isFile() || new File(folder, program + ".exe").isFile())
					return null;
		return program + " can't be found: set the game's bin folder in the editor's Preferences, or bin folder in the [" + SECTION + "] section";
	}

	/** @return whether the game's .acc track is made with accc, not by its trackgen alone */
	private boolean withAccc(GameType game)
	{
		return acc && (!game.canExportAcc() || speedDreamsAccc);
	}

	/**
	 * Why the programs the export runs can't be: known before there's a track.
	 *
	 * @param game the track's game
	 * @return why, or null
	 */
	public String programProblem(GameType game)
	{
		String problem = missing(Trackgen.path(game, binDirectory, dataDirectory));
		return problem != null || !withAccc(game) ? problem : missing(Trackgen.acccPath(game, binDirectory, dataDirectory));
	}

	/**
	 * Why trackgen can't read a new track from the folder it's to be in: known before
	 * there's a track. A new track includes the game's surfaces and objects
	 * (NewTrack), which CSR's and Speed Dreams' trackgen look for from its folder.
	 *
	 * @param game the track's game
	 * @param trackPath the folder
	 * @param category the track's category
	 * @return why, or null
	 */
	public String folderProblem(GameType game, String trackPath, String category)
	{
		TrackData track = new TrackData();
		track.setHeader(new utils.circuit.Header());
		track.getHeader().setCategory(category);
		track.setHasSurfacesReference(true);
		track.setHasObjectsReference(true);
		return Trackgen.problem(game, dataDirectory, localDirectory, trackPath, track);
	}

	/**
	 * The file the game loads, as the track's file names it (3d description), for the
	 * type of file made.
	 *
	 * @param description the track's, or null for none
	 * @param name the track's name, its folder's
	 * @return the description it's to have: its own but for its ending, .ac or .acc
	 *         (one with neither is left as it is)
	 */
	public String description(String description, String name)
	{
		String d = description == null ? name + ".ac" : description;
		if (acc && d.endsWith(".ac"))
			return d + "c";
		return !acc && d.endsWith(".acc") ? d.substring(0, d.length() - 1) : d;
	}

	/**
	 * Why a track can't be exported, as the editor's Export All says it.
	 *
	 * @param context the track
	 * @param trackPath its folder
	 * @return why, or null
	 */
	private String problem(TrackContext context, String trackPath)
	{
		GameType game = context.getGameType();
		String twice = duplicateObject(context);
		if (twice != null)
			return "two graphic objects are named " + twice;
		if (!withoutElevationMap)
		{
			String missing = ElevationMapJob.missing(context);
			if (missing != null)
				return missing + "\nTo export without one: without elevation map = yes in the [" + SECTION + "] section.";
		}
		String groups = withAccc(game) ? context.getTerrainGeneration().getAccGroupDistanceProblem() : null;
		if (groups != null)
			return "the " + groups + " (Properties > Terrain > ACC): accc needs group 1 < group 2 < group 3";
		String program = programProblem(game);
		return program != null ? program : Trackgen.problem(game, dataDirectory, localDirectory, trackPath, context.getTrackData());
	}

	/**
	 * The commands the export runs, one after the other.
	 *
	 * @param context the track
	 * @param trackPath its folder
	 * @return the commands
	 */
	public List<List<String>> commands(TrackContext context, String trackPath)
	{
		GameType game = context.getGameType();
		String trackgen = Trackgen.path(game, binDirectory, dataDirectory);
		boolean bridge = startBridge != null ? startBridge : Properties.getInstance().isStartBridge();
		String options = options(context, bridge, acc && raceline ? " -r" : null);
		return withAccc(game) ? acccCommands(context, trackgen, Trackgen.acccPath(game, binDirectory, dataDirectory), trackPath, options)
			: Collections.singletonList(trackgenCommand(context, trackgen, trackPath, options, acc));
	}

	/**
	 * Exports a track, its file written already: runs the programs until one fails,
	 * and saves the report in the track's reports folder.
	 *
	 * @param context the track
	 * @param trackPath its folder
	 * @param name its name, for the report
	 * @param out where what's done goes
	 * @param messages gets what went wrong
	 * @return whether the track's 3D file was made
	 */
	public boolean run(TrackContext context, String trackPath, String name, PrintStream out, List<String> messages)
	{
		List<String> notDone = new ArrayList<String>();
		StringBuilder ran = new StringBuilder();
		List<String> errors = new ArrayList<String>(), warnings = new ArrayList<String>();
		String made = null;
		GameType game = context.getGameType();
		String folderName = new File(trackPath).getName();
		File file = new File(trackPath, folderName + (acc ? ".acc" : ".ac"));
		String problem = problem(context, trackPath);
		if (problem != null)
			notDone.add("not exported: " + problem);
		else
		{
			List<List<String>> commands = commands(context, trackPath);
			out.println("Export: " + file.getName() + ", with " + new File(commands.get(0).get(0)).getName()
				+ (commands.size() > 1 ? " and " + new File(commands.get(commands.size() - 1).get(0)).getName() : "") + "...");
			long before = file.lastModified(), size = file.length();
			boolean failed = false;
			List<String> last = new ArrayList<String>();
			for (int i = 0; i < commands.size() && !failed; i++)
			{
				List<String> command = commands.get(i);
				String program = new File(command.get(0)).getName();
				Ran r = execute(command, Trackgen.directory(game, dataDirectory), game, withAccc(game) && i == commands.size() - 1);
				failed = r.problem != null || r.status != 0;
				ran.append("  ").append(String.join(" ", command)).append("\n    ").append(r.problem != null ? r.problem : "exit status " + r.status)
					.append(String.format(java.util.Locale.US, ", %.1f s\n", r.seconds));
				out.println(String.format(java.util.Locale.US, "  %s %s: %s, %.1f s", program, what(command), r.problem != null ? r.problem : "exit status " + r.status, r.seconds));
				errors.addAll(r.errors);
				warnings.addAll(r.warnings);
				last = r.last;
				if (failed)
				{
					StringBuilder why = new StringBuilder("the export failed: " + (r.problem != null ? program + " " + r.problem : Trackgen.failed(program, r.status)));
					// (its errors are listed below; without any, the last it said)
					if (r.errors.isEmpty())
						for (String l : last)
							why.append("\n  ").append(l);
					notDone.add(why.toString());
				}
			}
			boolean written = file.isFile() && file.length() > 0 && (file.lastModified() != before || file.length() != size);
			if (!failed && !written)
			{
				notDone.add("the export failed: " + file.getName() + (file.isFile() ? " wasn't written anew" : " wasn't written")
					// (its errors are listed below; without any, the last it said)
					+ (errors.isEmpty() && !last.isEmpty() ? "\n  " + String.join("\n  ", last) : ""));
				failed = true;
			}
			if (!errors.isEmpty())
				notDone.add(count(errors.size(), "error") + " from " + game.getTrackgen() + (withAccc(game) ? " or " + game.getAccc() : "") + ":\n"
					+ String.join("\n", collapsed(errors, 20)).replaceAll("(?m)^", "  "));
			if (!failed)
			{
				made = String.format(java.util.Locale.US, "%s (%,d KB)", file.getName(), (file.length() + 1023) / 1024);
				out.println("  " + made + (warnings.isEmpty() ? "" : ", " + count(warnings.size(), "warning")));
				File other = new File(trackPath, folderName + ".acc");
				if (!acc && game == GameType.CARS_SPORTS_RACING && other.isFile())
					notDone.add("CSR's build doesn't install " + file.getName() + " while " + other.getName() + " is in the track's folder: delete " + other.getName()
						+ ", or export type = acc");
			}
		}
		messages.addAll(notDone);
		CommandFile.Text section = new CommandFile.Text(SECTION);
		section(section);
		String report = (made != null ? "Made " + made : "Not exported") + "\n\nPrograms\n" + (ran.length() == 0 ? "  none run\n" : ran) + "\n"
			+ Reports.unfinished(notDone) + "\nWarnings: " + (warnings.isEmpty() ? "none" : String.valueOf(warnings.size())) + "\n"
			+ (warnings.isEmpty() ? "" : String.join("\n", collapsed(warnings, MOST_LINES)).replaceAll("(?m)^", "  ") + "\n") + "\n"
			+ new Reports.Figures().add("failed or unfinished", notDone.size()).add("errors", errors.size()).add("warnings", warnings.size())
				.add("size (bytes)", made != null ? String.valueOf(file.length()) : "none").lines()
			+ "\nTo run it again (a command file's section)\n\n" + section;
		try
		{
			out.println("Report: " + Reports.save(trackPath, SECTION, name, report));
		}
		catch (IOException e)
		{
			messages.add("the export's report can't be saved: " + e.getMessage());
		}
		return made != null;
	}

	/** @return what a command does, for a line about it */
	private static String what(List<String> command)
	{
		return command.contains("-z") ? "-z (check)" : command.contains("-a") ? "-a (track, terrain and objects)"
			: command.contains("--acc") ? "--acc" : command.contains("-g") ? "(the .acc file)" : "-r (raceline)";
	}

	/** @return a number of things: "1 error", "2 errors" */
	private static String count(int n, String thing)
	{
		return n + " " + thing + (n == 1 ? "" : "s");
	}

	/** @return the lines, each once with how often it's there, most of them at most */
	private static List<String> collapsed(List<String> lines, int most)
	{
		Map<String, Integer> times = new LinkedHashMap<String, Integer>();
		for (String line : lines)
			times.merge(line.trim(), 1, Integer::sum);
		List<String> result = new ArrayList<String>();
		for (Map.Entry<String, Integer> e : times.entrySet())
		{
			if (result.size() == most)
			{
				result.add("and " + (times.size() - most) + " more");
				break;
			}
			result.add(e.getKey() + (e.getValue() > 1 ? " (" + e.getValue() + " times)" : ""));
		}
		return result;
	}

	/**
	 * Runs a program to its end, or the time limit's.
	 *
	 * @param command the command
	 * @param directory the folder it runs in, or null for this one
	 * @param game the track's game
	 * @param accc whether it's accc
	 * @return how it went
	 */
	private Ran execute(List<String> command, File directory, GameType game, boolean accc)
	{
		Ran r = new Ran();
		long started = System.nanoTime();
		Process process;
		try
		{
			process = new ProcessBuilder(command).directory(directory).start();
			process.getOutputStream().close();
		}
		catch (IOException e)
		{
			r.problem = "can't be run: " + e.getMessage();
			return r;
		}
		// stopped with the command (Ctrl+C)
		Thread stop = new Thread(process::destroyForcibly);
		try
		{
			Runtime.getRuntime().addShutdownHook(stop);
		}
		catch (IllegalStateException e)
		{
			process.destroyForcibly();
		}
		Thread error = read(process.getErrorStream(), true, r, game, accc), output = read(process.getInputStream(), false, r, game, accc);
		try
		{
			if (timeLimit <= 0)
				r.status = process.waitFor();
			else if (process.waitFor((long) Math.ceil(timeLimit * 60000), TimeUnit.MILLISECONDS))
				r.status = process.exitValue();
			else
			{
				process.destroyForcibly();
				r.problem = "took more than " + (timeLimit == Math.rint(timeLimit) ? String.valueOf((long) timeLimit) : String.valueOf(timeLimit))
					+ (timeLimit == 1 ? " minute" : " minutes") + " and was stopped";
			}
			// (a process it started may keep its output open)
			error.join(r.problem == null ? 30000 : 2000);
			output.join(r.problem == null ? 30000 : 2000);
		}
		catch (InterruptedException e)
		{
			process.destroyForcibly();
			Thread.currentThread().interrupt();
			r.problem = "was interrupted";
		}
		finally
		{
			try
			{
				Runtime.getRuntime().removeShutdownHook(stop);
			}
			catch (IllegalStateException e)
			{
				// shutting down: it has run
			}
		}
		r.seconds = (System.nanoTime() - started) / 1e9;
		return r;
	}

	/** Reads one of a program's outputs on a thread of its own. */
	private static Thread read(InputStream stream, boolean error, Ran r, GameType game, boolean accc)
	{
		Thread thread = new Thread(() -> {
			try (BufferedReader in = new BufferedReader(new InputStreamReader(stream)))
			{
				String line;
				while ((line = in.readLine()) != null)
				{
					// (on its other output only these are, as the editor has them)
					List<String> problems = error ? problems(game, accc, line)
						: line.startsWith("FATAL: ") || line.startsWith("WARNING: ") ? Collections.singletonList(line) : Collections.<String> emptyList();
					// (one line, though it may have both words)
					if (!problems.isEmpty())
						(problems.get(0).toLowerCase(java.util.Locale.ROOT).contains("warning") ? r.warnings : r.errors).add(problems.get(0));
					else if (!line.trim().isEmpty())
						synchronized (r.last)
						{
							r.last.add(line.trim());
							if (r.last.size() > 5)
								r.last.remove(0);
						}
				}
			}
			catch (IOException e)
			{
				// (closed: the program was stopped)
			}
		}, "export output");
		thread.setDaemon(true);
		thread.start();
		return thread;
	}

	/**
	 * The export's values, as a command file's section has them.
	 *
	 * @param section gets the lines
	 */
	public void section(CommandFile.Section section)
	{
		section.comment("the track's 3D files, made by the game's trackgen (and accc), as Export, All does");
		section.line("type", acc ? "acc" : "ac");
		if (acc)
			section.line("raceline", raceline ? "yes" : "no");
		if (startBridge != null)
			section.line("start bridge", startBridge ? "yes" : "no");
		section.line("without elevation map", withoutElevationMap ? "yes" : "no");
		if (binDirectory != null)
			section.line("bin folder", binDirectory);
		section.line("time limit", timeLimit == Math.rint(timeLimit) ? String.valueOf((long) timeLimit) : String.valueOf(timeLimit));
		section.comment("minutes for each program; 0 for no limit");
	}
}
