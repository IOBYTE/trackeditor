/*
 *   OsmTrackImport.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils;

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import plugin.torcs.XmlWriter;
import utils.check.LoadedTrack;
import utils.check.TrackFolders;
import utils.check.TrackLoader;
import utils.circuit.BarrierSides;
import utils.circuit.ObjShapeRelief;
import utils.circuit.TerrainGeneration;
import utils.circuit.TightTurnBlend;
import utils.geo.BackgroundImageJob;
import utils.geo.BarrierHeights;
import utils.geo.Dgt;
import utils.geo.EdgeHeights;
import utils.geo.ElevationMapJob;
import utils.geo.ElevationSource;
import utils.geo.FeaturesImport;
import utils.geo.Imagery;
import utils.geo.OsmPitInputs;
import utils.geo.OsmPits;
import utils.geo.PitLaneFit;
import utils.geo.PitsJob;
import utils.geo.RacewayImport;
import utils.geo.RacewayLoop;
import utils.geo.Raceways;
import utils.geo.SmoothingSpline;

/**
 * The import command (java -jar trackeditor.jar import file): imports a track from
 * OpenStreetMap without opening the editor, also on a computer without a display, as
 * the file's [osm track import] section says. That's the section the OpenStreetMap
 * import's saved report ends with, under "To run it again".
 * It reads the section (CommandFile), each name one it knows and there once, each
 * value as its name says (Settings), then imports the track the way the dialog does
 * (utils.geo.RacewayImport) and makes the new project as the editor does
 * (NewTrack): its track and project files, and the downloads in its source folder.
 * With then barriers it adds the barriers and the features around the track after
 * it, as the editor's Import does (utils.geo.FeaturesImport), with the options the
 * file's [osm features import] section has (FeaturesSettings: the section the
 * barriers' saved report ends with), the ones it leaves out as the dialog has them
 * at first. With then background image it then gets the 2D view's background
 * image, as the editor's Import does after them (utils.geo.BackgroundImageJob), with
 * the options the file's [background image] section has (ImageSettings: the section
 * the image's saved report ends with); and with then elevation map it then makes
 * the terrain's elevation map (utils.geo.ElevationMapJob), with the options the
 * file's [elevation map] section has (MapSettings). With then pits it puts the pits
 * on after the barriers: in CSR's experimental mode it fits them as the editor's
 * Import does (the pits dialog's Fit the Lane: utils.geo.PitsJob,
 * utils.geo.PitLaneFit), else it adds them where OpenStreetMap has them as
 * Properties > Pits does (Add Pits using lengths: utils.geo.OsmPitInputs,
 * utils.circuit.PitGenerator); with the values the file's [osm pits import] section
 * has (PitsSettings: the section the pits' saved report ends with). The ones a
 * section leaves out are as the dialog has them at first. With then export all it
 * makes the track's 3D files once its own are written, as Export, All does
 * (utils.TrackExport), with the options the file's [export all] section has
 * (ExportSettings).
 * The export command (java -jar trackeditor.jar export file) does only that, to the
 * track as it is in the project folder the file says.
 */
public final class OsmTrackImport
{
	/** the exit code when the track is imported */
	public static final int		OK		= 0;
	/** the exit code when the track is imported, with something to say: its fit's warnings, what isn't done */
	public static final int		MESSAGES	= 1;
	/**
	 * the exit code when it isn't: a mistake in the arguments, a file that can't be
	 * read, or a bug (2, as the checker's, leaving 1 for an import with messages)
	 */
	public static final int		FAILED	= 2;

	/** how it's run on its own, for --help */
	private static final String	COMMAND	= "java -cp trackeditor.jar utils.OsmTrackImport";
	/** the largest border margin, m: the elevation map's heights over 10 km round the track would be a long download */
	static final double			MAX_BORDER_MARGIN	= 10000;
	/** the file's section the import uses: the OpenStreetMap import's (gui.OsmImportDialog.importParameters) */
	private static final String	SECTION	= "osm track import";
	/**
	 * the names the section's values may have: those the OpenStreetMap import's
	 * section has (gui.OsmImportDialog.importParameters), in its order
	 */
	static final List<String>	NAMES	= Arrays.asList(
		"game", "csr experimental",
		"track name", "project name", "project category", "project subcategory", "project version", "project folder", "project author", "project email", "project copyright", "project description",
		"raceways", "center", "radius", "leave out", "layout", "start", "straights",
		"elevation source", "elevation spacing", "banking",
		"width", "straighten", "width blend", "round tight corners", "tight turn blend", "spline tolerance", "kerb segment ends", "sample spacing",
		"track step", "width smoothing", "heights within", "heading tolerance", "width tolerance", "spirals", "spiral tolerance",
		"border margin", "then barriers", "then pits", "then background image", "then elevation map", "then export all",
		"fit smoothing", "fit height smoothing", "fit height tolerance", "fit fold offset", "fit straight radius", "fit default half width", "fit turn freedom", "fit snap distance", "fit zipped corners", "fit zipped tolerance", "fit height inset");

	/** None are made: the command is run and main. */
	private OsmTrackImport()
	{
	}

	/**
	 * The command on its own (java -cp trackeditor.jar utils.OsmTrackImport file).
	 *
	 * @param args the options and the file
	 */
	public static void main(String[] args)
	{
		// no window, ever: also on a computer without a display
		System.setProperty("java.awt.headless", "true");
		System.exit(run(COMMAND, args, System.out, System.err));
	}

	/**
	 * Imports the track the file given says.
	 *
	 * @param command how it was run, as --help shows it, like java -jar trackeditor.jar
	 *            import
	 * @param args the arguments after the command: the options and the file
	 * @param out where --help and --version go
	 * @param err where problems go
	 * @return the exit code: OK or FAILED
	 */
	public static int run(String command, String[] args, PrintStream out, PrintStream err)
	{
		return run(command, args, false, out, err);
	}

	/**
	 * Exports the track the file given says, as it is in its project folder.
	 *
	 * @param command how it was run, as --help shows it, like java -jar trackeditor.jar
	 *            export
	 * @param args the arguments after the command: the options and the file
	 * @param out where --help and --version go
	 * @param err where problems go
	 * @return the exit code: OK, MESSAGES (exported, with something to say) or FAILED
	 */
	public static int runExport(String command, String[] args, PrintStream out, PrintStream err)
	{
		return run(command, args, true, out, err);
	}

	/**
	 * Imports the track the file given says, or only exports it.
	 *
	 * @param command how it was run
	 * @param args the arguments after the command
	 * @param exporting whether it's the export command
	 * @param out where --help and --version go
	 * @param err where problems go
	 * @return the exit code
	 */
	private static int run(String command, String[] args, boolean exporting, PrintStream out, PrintStream err)
	{
		try
		{
			String file = null;
			boolean options = true;
			for (String arg : args)
			{
				if (options && arg.startsWith("-"))
				{
					switch (arg)
					{
					case "--":
						options = false;
						continue;
					case "-h":
					case "--help":
						out.print(exporting ? exportHelp(command) : help(command));
						return OK;
					case "--version":
						out.println("Track editor " + Properties.getInstance().version);
						out.println("Build: " + EditorJar.stamp().line());
						return OK;
					default:
						return usage(command, err, "Unknown option: " + arg);
					}
				}
				if (file != null)
					return usage(command, err, "One file only: " + file + " and " + arg + " were given.");
				file = arg;
			}
			if (file == null)
				return usage(command, err, "No file given.");
			File f = new File(file);
			if (!f.exists())
			{
				err.println("No such file: " + file);
				return FAILED;
			}
			if (!f.isFile())
			{
				err.println("Not a file: " + file);
				return FAILED;
			}
			if (!f.canRead())
			{
				err.println("Can't read " + file);
				return FAILED;
			}
			List<CommandFile.Value> values;
			try
			{
				values = CommandFile.read(f, SECTION);
			}
			catch (CommandFile.FormatException e)
			{
				err.println(file + ":" + e.line + ": " + e.getMessage());
				return FAILED;
			}
			catch (IOException e)
			{
				err.println("Can't read " + file + ": " + e);
				return FAILED;
			}
			if (values == null)
			{
				err.println(file + ": no [" + SECTION + "] section");
				return FAILED;
			}
			List<String> problems = names(values, NAMES);
			if (!problems.isEmpty())
			{
				for (String problem : problems)
					err.println(file + ":" + problem);
				return FAILED;
			}
			Settings settings = new Settings(file, values);
			if (!settings.problems.isEmpty())
			{
				for (String problem : settings.problems)
					err.println(problem);
				return FAILED;
			}
			// the export's options: its section, else an .ac track
			List<CommandFile.Value> exportValues;
			try
			{
				exportValues = CommandFile.read(f, TrackExport.SECTION);
			}
			catch (IOException e)
			{
				err.println("Can't read " + file + ": " + e);
				return FAILED;
			}
			ExportSettings export = null;
			if (settings.exportAll || exporting)
			{
				problems = names(exportValues != null ? exportValues : new ArrayList<CommandFile.Value>(), TrackExport.NAMES);
				if (!problems.isEmpty())
				{
					for (String problem : problems)
						err.println(file + ":" + problem);
					return FAILED;
				}
				export = new ExportSettings(file, exportValues != null ? exportValues : new ArrayList<CommandFile.Value>(), settings, exporting);
				if (!export.problems.isEmpty())
				{
					for (String problem : export.problems)
						err.println(problem);
					return FAILED;
				}
				// (said now: the import takes minutes)
				TrackExport first = export.make(settings);
				String cannot = first.programProblem(settings.game);
				if (cannot == null && !exporting)
					cannot = first.folderProblem(settings.game, new File(settings.project.path).getAbsoluteFile().toPath().normalize().toString(), settings.project.category);
				if (cannot != null)
				{
					err.println(file + ": can't export: " + cannot);
					return FAILED;
				}
				if (exporting)
					return exportTrack(settings, export, out, err);
			}
			else if (exportValues != null)
				settings.notes.add(file + ": the [" + TrackExport.SECTION + "] section is left out: then export all isn't yes");
			// the barriers' options: the features' section, else as the dialog has them at first
			List<CommandFile.Value> featureValues;
			try
			{
				featureValues = CommandFile.read(f, FeaturesImport.SECTION);
			}
			catch (IOException e)
			{
				err.println("Can't read " + file + ": " + e);
				return FAILED;
			}
			FeaturesSettings features = null;
			if (settings.barriers)
			{
				problems = names(featureValues != null ? featureValues : new ArrayList<CommandFile.Value>(), FeaturesImport.NAMES);
				if (!problems.isEmpty())
				{
					for (String problem : problems)
						err.println(file + ":" + problem);
					return FAILED;
				}
				features = new FeaturesSettings(file, featureValues != null ? featureValues : new ArrayList<CommandFile.Value>(), settings);
				if (!features.problems.isEmpty())
				{
					for (String problem : features.problems)
						err.println(problem);
					return FAILED;
				}
			}
			else if (featureValues != null)
				settings.notes.add(file + ": the [" + FeaturesImport.SECTION + "] section is left out: then barriers = no");
			// the elevation map's options: its section, else as the dialog has them at first
			List<CommandFile.Value> mapValues;
			try
			{
				mapValues = CommandFile.read(f, ElevationMapJob.SECTION);
			}
			catch (IOException e)
			{
				err.println("Can't read " + file + ": " + e);
				return FAILED;
			}
			MapSettings map = null;
			if (settings.elevationMap)
			{
				problems = names(mapValues != null ? mapValues : new ArrayList<CommandFile.Value>(), ElevationMapJob.NAMES);
				if (!problems.isEmpty())
				{
					for (String problem : problems)
						err.println(file + ":" + problem);
					return FAILED;
				}
				map = new MapSettings(file, mapValues != null ? mapValues : new ArrayList<CommandFile.Value>());
				if (!map.problems.isEmpty())
				{
					for (String problem : map.problems)
						err.println(problem);
					return FAILED;
				}
			}
			else if (mapValues != null)
				settings.notes.add(file + ": the [" + ElevationMapJob.SECTION + "] section is left out: then elevation map = no");
			// the background image's options: its section, else as the dialog has them at first
			List<CommandFile.Value> imageValues;
			try
			{
				imageValues = CommandFile.read(f, BackgroundImageJob.SECTION);
			}
			catch (IOException e)
			{
				err.println("Can't read " + file + ": " + e);
				return FAILED;
			}
			ImageSettings image = null;
			if (settings.backgroundImage)
			{
				problems = names(imageValues != null ? imageValues : new ArrayList<CommandFile.Value>(), BackgroundImageJob.NAMES);
				if (!problems.isEmpty())
				{
					for (String problem : problems)
						err.println(file + ":" + problem);
					return FAILED;
				}
				image = new ImageSettings(file, imageValues != null ? imageValues : new ArrayList<CommandFile.Value>());
				if (!image.problems.isEmpty())
				{
					for (String problem : image.problems)
						err.println(problem);
					return FAILED;
				}
			}
			else if (imageValues != null)
				settings.notes.add(file + ": the [" + BackgroundImageJob.SECTION + "] section is left out: then background image = no");
			// the pits' values: their section, else as the dialog has them at first
			List<CommandFile.Value> pitsValues;
			try
			{
				pitsValues = CommandFile.read(f, PitsJob.SECTION);
			}
			catch (IOException e)
			{
				err.println("Can't read " + file + ": " + e);
				return FAILED;
			}
			PitsSettings pits = null;
			if (settings.pits)
			{
				problems = names(pitsValues != null ? pitsValues : new ArrayList<CommandFile.Value>(), PitsJob.NAMES);
				if (!problems.isEmpty())
				{
					for (String problem : problems)
						err.println(file + ":" + problem);
					return FAILED;
				}
				pits = new PitsSettings(file, pitsValues != null ? pitsValues : new ArrayList<CommandFile.Value>());
				if (!pits.problems.isEmpty())
				{
					for (String problem : pits.problems)
						err.println(problem);
					return FAILED;
				}
			}
			else if (pitsValues != null)
				settings.notes.add(file + ": the [" + PitsJob.SECTION + "] section is left out: then pits = no");
			// Portugal's LIDAR terrain's account, when a download needs one (DgtLogin); an
			// image source's key (KeyLogin)
			Dgt.Login before = Dgt.login;
			if (before == null)
				Dgt.login = new DgtLogin(out, DgtLogin.terminal(), EDITOR_PREFERENCES);
			Imagery.Key.Asker keysBefore = Imagery.Key.asker;
			if (keysBefore == null)
				Imagery.Key.asker = new KeyLogin(out, DgtLogin.terminal(), EDITOR_PREFERENCES);
			// every report of the import and the steps after it says this run
			Reports.Run run = Reports.beginChain("OSM track import");
			out.println("Run: " + run.line());
			try
			{
				return importTrack(settings, features, pits, image, map, export, out, err);
			}
			finally
			{
				Reports.endChain(run);
				Dgt.login = before;
				Imagery.Key.asker = keysBefore;
			}
		}
		catch (RuntimeException | Error e)
		{
			// a bug: say so, with where
			StackTraceElement[] trace = e.getStackTrace();
			String what = exporting ? "export" : "import";
			err.println("The " + what + " failed: " + e + (trace.length == 0 ? "" : " at " + trace[0]) + " (a bug in the " + what + ": please report it)");
			e.printStackTrace(err);
			return FAILED;
		}
	}

	/**
	 * A section's values by name, and the mistakes found in them, each with its line
	 * (Settings, FeaturesSettings).
	 */
	static class Values
	{
		/** the file, for the mistakes */
		final String						file;
		/** the values, by name */
		final Map<String, CommandFile.Value>	given	= new HashMap<String, CommandFile.Value>();
		/** the mistakes found: file:line: what's wrong */
		final List<String>					problems	= new ArrayList<String>();
		/** the things said about the file that aren't mistakes (a category its folder doesn't have) */
		final List<String>					notes		= new ArrayList<String>();

		/**
		 * The values by name.
		 *
		 * @param file the file, for the mistakes
		 * @param values the section's values, their names known and each there once
		 */
		Values(String file, List<CommandFile.Value> values)
		{
			this.file = file;
			for (CommandFile.Value v : values)
				given.put(v.name, v);
		}

		/** Puts the mistakes in the file's order: those of values not given first. */
		void sortProblems()
		{
			problems.sort((a, b) -> Integer.compare(line(a), line(b)));
		}

		/**
		 * The line a mistake is on.
		 *
		 * @param problem a mistake, as problem has it (file:line: ...)
		 * @return its line, 0 for none (a value that isn't given)
		 */
		int line(String problem)
		{
			String rest = problem.substring(file.length() + 1);
			int colon = rest.indexOf(':');
			try
			{
				return colon > 0 ? Integer.parseInt(rest.substring(0, colon)) : 0;
			}
			catch (NumberFormatException e)
			{
				return 0;
			}
		}

		/**
		 * A mistake in a value.
		 *
		 * @param name the value's name
		 * @param what what's wrong with it
		 */
		void problem(String name, String what)
		{
			CommandFile.Value v = given.get(name);
			problems.add(file + ":" + (v != null ? v.line + ":" : "") + " " + name + ": " + what);
		}

		/**
		 * A value's text.
		 *
		 * @param name a value's name
		 * @param otherwise what it is when it isn't given
		 * @return its text as given, or otherwise
		 */
		String text(String name, String otherwise)
		{
			CommandFile.Value v = given.get(name);
			return v != null ? v.value : otherwise;
		}

		/**
		 * A yes or no value: anything else is a mistake.
		 *
		 * @param name a value's name
		 * @param otherwise what it is when it isn't given (or isn't yes or no)
		 * @return whether it's yes
		 */
		boolean yes(String name, boolean otherwise)
		{
			String v = text(name, null);
			if (v == null)
				return otherwise;
			if (v.equals("yes") || v.equals("no"))
				return v.equals("yes");
			problem(name, "not yes or no: " + v);
			return otherwise;
		}

		/**
		 * A number: one out of range, or not a number, is a mistake.
		 *
		 * @param name a value's name
		 * @param otherwise what it is when it isn't given (or isn't a number in range)
		 * @param min the smallest it may be
		 * @param max the largest
		 * @return the number
		 */
		double number(String name, double otherwise, double min, double max)
		{
			String v = text(name, null);
			if (v == null)
				return otherwise;
			try
			{
				double d = Double.parseDouble(v);
				if (d >= min && d <= max)
					return d;
				problem(name, (d < min ? "less than " + plain(min) : "more than " + plain(max)) + ": " + v);
			}
			catch (NumberFormatException e)
			{
				problem(name, "not a number: " + v);
			}
			return otherwise;
		}

	}

	/**
	 * The section's values, as the import uses them: each checked as its name says
	 * (yes or no, a number in its range, a latitude and longitude, one of a set), the
	 * ones not given as the dialog has them at first, or worked out from the data later
	 * (null or NaN here). The mistakes found are in problems, each with its line.
	 */
	static final class Settings extends Values
	{
		/** the game */
		GameType							game;
		/** CSR's experimental preference: the track's widths as they change along it */
		boolean								csrExperimental;
		/** the new project; its track name null to take the circuit's */
		final NewProject					project		= new NewProject();
		/** the track's name, or null for the circuit's */
		String								trackName;
		/** where the raceways are kept in the project's folder, to read them from there when they are */
		String								raceways;
		/** where to search for the raceways, or null (the saved raceways then) */
		double[]							center;
		/** how far, m */
		double								radius;
		/** the raceways that aren't the main circuit (a regular expression) */
		String								leaveOut;
		/** the layout's relation, 0 for the raceways' main circuit, -1 for the first OpenStreetMap has */
		long								layout;
		/** where the track starts, or null to find it */
		double[]							start;
		/** the straights marked: their ends' latitude, longitude, latitude, longitude */
		final List<double[]>				straights	= new ArrayList<double[]>();
		/** the elevation source, null for none (flat); best for the place when not given */
		ElevationSource						source;
		/** whether the source was given */
		boolean								sourceGiven;
		/** how far apart the heights are sampled along each edge, m; NaN for the source's own spacing */
		double								spacing;
		/** whether the heights bank the track; null as the data says (banked unless it's too coarse) */
		Boolean								banking;
		/** the width where OpenStreetMap has none, the straightening, the width changes' blending and the splines' tolerance, m */
		double								width, straighten, widthBlend, spline;
		/** whether to round the line where it turns tighter than the road is wide */
		boolean								round;
		/** whether segments end where kerbs end */
		boolean								kerbEnds;
		/** how close the heights' spline keeps to the data, m; NaN for what the data suggests */
		double								heightsWithin;
		/** the fit's options as given (the ones the data sets are set later) */
		final TrackFitter.Options			options		= new TrackFitter.Options();
		/**
		 * the terrain's border margin, m: how far round the track trackgen builds terrain
		 * (and the elevation map goes), set after the barriers; NaN for none (trackgen's
		 * default)
		 */
		double								borderMargin;
		/** what's to be done after the import: barriers, the pits, a background image, an elevation map, the 3D files */
		boolean								barriers, pits, backgroundImage, elevationMap, exportAll;

		/**
		 * Reads the values.
		 *
		 * @param file the file, for the mistakes
		 * @param values the section's values, their names known and each there once
		 */
		Settings(String file, List<CommandFile.Value> values)
		{
			super(file, values);
			String g = text("game", null);
			if (g == null)
				problems.add(file + ": game isn't given: torcs, sd or csr");
			else
			{
				for (GameType t : GameType.values())
					if (gameName(t).equals(g))
						game = t;
				if (game == null)
					problem("game", "not torcs, sd or csr: " + g);
			}
			csrExperimental = yes("csr experimental", false);
			if (csrExperimental && game != null && game != GameType.CARS_SPORTS_RACING)
				problem("csr experimental", "yes is for csr only");
			boolean variable = csrExperimental && game == GameType.CARS_SPORTS_RACING;
			// the new project
			project.path = text("project folder", null);
			if (project.path == null || project.path.isEmpty())
				problems.add(file + ": project folder isn't given: the new track's folder");
			File folder = project.path == null ? null : new File(project.path).getAbsoluteFile();
			if (folder != null)
				project.path = folder.getPath();
			project.name = text("project name", folder != null ? folder.getName() : null);
			project.category = text("project category", folder != null && folder.getParentFile() != null ? folder.getParentFile().getName() : null);
			String sub = text("project subcategory", "none");
			project.subcategory = sub.equals("none") || sub.isEmpty() ? null : sub;
			double version = number("project version", 4, 1, 99);
			if (version != Math.rint(version))
				problem("project version", "not a whole number: " + text("project version", ""));
			project.version = (int) version;
			project.author = text("project author", "");
			project.email = text("project email", "");
			project.copyright = text("project copyright", "");
			project.description = text("project description", null);
			trackName = text("track name", null);
			if (folder != null && project.name != null && !project.name.equals(folder.getName()))
				notes.add(file + ": project name is " + project.name + ", but the folder is " + folder.getName() + ": the files are named after the folder");
			if (folder != null && project.category != null && folder.getParentFile() != null && !project.category.equals(folder.getParentFile().getName()))
				notes.add(file + ": project category is " + project.category + ", but the folder is in " + folder.getParentFile().getName());
			// the circuit
			raceways = text("raceways", SourceFolder.NAME + "/" + RacewayImport.RACEWAYS_SAVED);
			center = latLon("center");
			radius = number("radius", 3, 1e-9, 20) * 1000;
			leaveOut = text("leave out", Raceways.DEFAULT_EXCLUDE);
			try
			{
				java.util.regex.Pattern.compile(leaveOut);
			}
			catch (java.util.regex.PatternSyntaxException e)
			{
				problem("leave out", "not a regular expression: " + e.getDescription());
			}
			String l = text("layout", null);
			layout = -1;
			if (l != null && l.equals("main circuit"))
				layout = 0;
			else if (l != null)
			{
				try
				{
					layout = Long.parseLong(l);
				}
				catch (NumberFormatException e)
				{
					problem("layout", "not a relation's number or main circuit: " + l);
				}
			}
			start = latLon("start");
			String s = text("straights", "none");
			if (!s.equals("none"))
				for (String one : s.split(";"))
				{
					double[] ends = numbers("straights", one, 4);
					if (ends == null)
						break;
					if (!latitude(ends[0]) || !latitude(ends[2]) || !longitude(ends[1]) || !longitude(ends[3]))
					{
						problem("straights", "a latitude or longitude out of range: " + one.trim());
						break;
					}
					straights.add(ends);
				}
			// the heights
			String source = text("elevation source", null);
			sourceGiven = source != null;
			if (source != null && !source.equals("none"))
			{
				this.source = ElevationSource.find(source);
				if (this.source == null)
					problem("elevation source", "no such elevation source: " + source);
			}
			spacing = number("elevation spacing", Double.NaN, 0, 1e9);
			banking = given.containsKey("banking") ? yes("banking", true) : null;
			// the loop
			width = number("width", 12, 3, 60);
			straighten = number("straighten", RacewayLoop.STRAIGHTEN, 0, 10);
			widthBlend = variable ? number("width blend", RacewayLoop.WIDTH_BLEND, 0, 200) : 0;
			round = yes("round tight corners", true);
			project.tightTurnBlend = number("tight turn blend", project.tightTurnBlend, 0, TightTurnBlend.MOST);
			if (variable && given.containsKey("tight turn blend"))
				problem("tight turn blend", "not for csr with csr experimental = yes: its zippers end those sides");
			spline = number("spline tolerance", SmoothingSpline.TOLERANCE, 0.01, 5);
			kerbEnds = yes("kerb segment ends", true);
			// the fit, as the dialog's Import sets it
			options.sampleSpacing = number("sample spacing", options.sampleSpacing, 0.1, 1e9);
			options.trackStep = number("track step", options.trackStep, 0.1, 1e9);
			options.widthSmoothing = variable ? number("width smoothing", 0, 0, 1e9) : 0;
			heightsWithin = number("heights within", Double.NaN, 0, 1e9);
			options.headingTolerance = number("heading tolerance", options.headingTolerance, 0.0001, 1e9);
			options.widthTolerance = variable ? number("width tolerance", options.widthTolerance, 0.001, 1e9) : 1e9;
			// (on unless the section says no, as the dialog's check box is)
			options.spirals = yes("spirals", true);
			options.spiralTolerance = number("spiral tolerance", options.spiralTolerance, 0.01, 1e9);
			borderMargin = number("border margin", Double.NaN, 0, MAX_BORDER_MARGIN);
			barriers = yes("then barriers", true);
			// (fitted in CSR's experimental mode, whose borders Fit the Lane needs, else
			// added with the pit generator)
			pits = yes("then pits", true);
			backgroundImage = yes("then background image", true);
			elevationMap = yes("then elevation map", true);
			// (not unless it's asked for: it runs the game's programs, and a file from before it has no such line)
			exportAll = yes("then export all", false);
			// and the fit's options the dialog doesn't set
			options.smoothing = number("fit smoothing", options.smoothing, 0, 1e9);
			options.foldOffset = yes("fit fold offset", options.foldOffset);
			options.straightRadius = number("fit straight radius", options.straightRadius, 1e-9, 1e12);
			options.defaultHalfWidth = number("fit default half width", options.defaultHalfWidth, 1e-9, 1e9);
			options.turnFreedom = number("fit turn freedom", options.turnFreedom, 0, 1e9);
			options.snapDistance = number("fit snap distance", options.snapDistance, 0, 1e9);
			if (variable)
			{
				String z = text("fit zipped corners", null);
				if (z != null)
				{
					TrackFitter.Zipped found = null;
					for (TrackFitter.Zipped k : TrackFitter.Zipped.values())
						if (k.name().toLowerCase(Locale.ROOT).replace('_', ' ').equals(z))
							found = k;
					if (found == null)
						problem("fit zipped corners", "not one of the zipped corners' fits: " + z);
					else
						options.zippedCorners = found;
				}
				options.zippedTolerance = number("fit zipped tolerance", options.zippedTolerance, 0, 1e9);
			}
			// the experimental options without the experimental preference
			for (String name : new String[] { "width blend", "width smoothing", "width tolerance", "fit zipped corners", "fit zipped tolerance" })
				if (!variable && given.containsKey(name))
					problem(name, "only for csr with csr experimental = yes");
			// (fit height smoothing, fit height tolerance and fit height inset are worked
			// out as the dialog does: from heights within, and whether there are heights)
			sortProblems();
		}

		/**
		 * A latitude and longitude in degrees, separated by a comma.
		 *
		 * @param name a value's name
		 * @return its latitude and longitude, or null when it isn't given (or isn't a
		 *         latitude and a longitude)
		 */
		private double[] latLon(String name)
		{
			String v = text(name, null);
			if (v == null || v.isEmpty())
				return null;
			double[] at = numbers(name, v, 2);
			if (at == null)
				return null;
			if (!latitude(at[0]) || !longitude(at[1]))
			{
				problem(name, "not a latitude and a longitude in degrees: " + v);
				return null;
			}
			return at;
		}

		/**
		 * Numbers separated by commas: too many or too few, or not numbers, is a mistake.
		 *
		 * @param name the value's name, for a mistake
		 * @param text numbers separated by commas
		 * @param count how many there are to be
		 * @return them, or null when they aren't
		 */
		private double[] numbers(String name, String text, int count)
		{
			String[] parts = text.trim().split("\\s*,\\s*");
			if (parts.length == count)
			{
				try
				{
					double[] d = new double[count];
					for (int i = 0; i < count; i++)
						d[i] = Double.parseDouble(parts[i]);
					return d;
				}
				catch (NumberFormatException e)
				{
					// below
				}
			}
			problem(name, "not " + count + " numbers separated by commas: " + text.trim());
			return null;
		}

		/**
		 * Whether a number is a latitude in degrees.
		 *
		 * @param v the number
		 * @return whether it's within 90 of 0
		 */
		private static boolean latitude(double v)
		{
			return Math.abs(v) <= 90;
		}

		/**
		 * Whether a number is a longitude in degrees.
		 *
		 * @param v the number
		 * @return whether it's within 180 of 0
		 */
		private static boolean longitude(double v)
		{
			return Math.abs(v) <= 180;
		}
	}

	/**
	 * The features section's values ([osm features import], the section the barriers'
	 * saved report ends with: utils.geo.FeaturesImport.section), as the barriers'
	 * import uses them after the track's (then barriers): the options, each checked as
	 * its name says, the ones not given as the dialog has them at first for a new
	 * project's track (FeaturesImport.Settings); where the download and the ground's
	 * heights are read from; the side heights' source; the answer about the plan
	 * borders with no run-off beside them; and whether the track is fitted again. An
	 * option the dialog doesn't show for the track (CSR's experimental ones without
	 * the experimental preference and a version 4 file, and without the preference the
	 * guard rails' fences, the barriers in front of another, the segment ends at
	 * barriers and the run-offs; no barrier where there's none in TORCS; marshal posts
	 * without objects), and a game or preference other than the import's, are
	 * mistakes.
	 */
	static final class FeaturesSettings extends Values
	{
		/** the options */
		final FeaturesImport.Settings	options;
		/** where the download is read from in the project's folder, when it's there (else it's downloaded) */
		final String					barriers;
		/** where the ground's heights along the barriers are read from in the project's folder, when they're there; null for nowhere */
		final String					groundHeights;
		/** the side heights' source, or null to choose it as the dialog does (FeaturesImport.elevationSource) */
		ElevationSource					heightsSource;
		/** whether the plan borders with no run-off beside them are cleared (the dialog asks) */
		final boolean					clearStaleRunoffs;
		/** whether the track is fitted again just after its import, its segments ending where the barriers end */
		final boolean					fitAgain;

		/**
		 * Reads the values.
		 *
		 * @param file the file, for the mistakes
		 * @param values the section's values, their names known and each there once
		 *            (none when there's no section)
		 * @param track the track's import's settings, without mistakes
		 */
		FeaturesSettings(String file, List<CommandFile.Value> values, Settings track)
		{
			super(file, values);
			// the track as the import makes it: its game, CSR's experimental preference and its file's version
			LoadedTrack context = new LoadedTrack(track.game, null, null);
			context.setVariableBorderWidthPreference(track.csrExperimental);
			context.setTrackData(new TrackData());
			context.getTrackData().getHeader().setVersion(track.project.version);
			boolean variable = context.getVariableBorderWidth();
			options = new FeaturesImport.Settings(context);
			String g = text("game", null);
			if (g != null && !g.equals(gameName(track.game)))
				problem("game", "not the track's game, " + gameName(track.game) + ": " + g);
			if (given.containsKey("csr experimental") && yes("csr experimental", track.csrExperimental) != track.csrExperimental)
				problem("csr experimental", "not as the track's import has it: " + text("csr experimental", ""));
			barriers = text("barriers", SourceFolder.NAME + "/" + FeaturesImport.SAVED);
			if (barriers.isEmpty())
				problem("barriers", "no file given");
			options.distance = number("barriers within", Double.NaN, 1, 500);
			options.walls = yes("walls", options.walls);
			options.guardRailFence = yes("guard rail fences", options.guardRailFence);
			options.combine = yes("in front of another", options.combine);
			options.innerGap = number("in front within", options.innerGap, 0.01, 1e9);
			options.tightTurnBlend = number("tight turn blend", options.tightTurnBlend, 0, TightTurnBlend.MOST);
			if (variable && given.containsKey("tight turn blend"))
				problem("tight turn blend", "not for csr with csr experimental = yes: its zippers end those sides");
			options.wallLevel = yes("walls at the road's level", options.wallLevel);
			options.wallNear = number("road's level within", options.wallNear, 0.01, 1e9);
			options.wallOff = number("road's level off", options.wallOff, 0.01, 1e9);
			options.fences = yes("fences", options.fences);
			options.gaps = yes("gaps", options.gaps);
			options.positions = yes("side widths", options.positions);
			options.ends = yes("segment ends at barriers", options.ends);
			options.heights = yes("side heights", options.heights);
			String source = text("side heights source", "none");
			if (!source.equals("none"))
			{
				heightsSource = ElevationSource.find(source);
				if (heightsSource == null)
					problem("side heights source", "not an elevation source's id: " + source);
			}
			// (not given: the ones kept in the track's folder, as the dialog reads them)
			String ground = text("ground heights", SourceFolder.NAME + "/" + BarrierHeights.SAVED);
			groundHeights = ground.equals("none") || ground.isEmpty() ? null : ground;
			options.fit = yes("split off the ground", options.fit);
			options.off = number("off the ground", options.off, 0.01, 1e9);
			options.widths = yes("track widths", options.widths);
			options.curbs = yes("curbs", options.curbs);
			options.surfaces = yes("side surfaces", options.surfaces);
			options.runoffs = yes("run-offs", options.runoffs);
			clearStaleRunoffs = yes("clear stale run-off borders", true);
			options.marshal = yes("marshal posts", options.marshal);
			options.buildings = yes("buildings", options.buildings);
			options.trees = yes("trees", options.trees);
			options.forestSpacing = number("tree spacing", options.forestSpacing, Properties.CLOSEST_FOREST_SPACING, 1e9);
			String z = text("zipped corners", null);
			if (z != null)
			{
				TrackFitter.Zipped found = null;
				for (TrackFitter.Zipped k : TrackFitter.Zipped.values())
					if (k.name().toLowerCase(Locale.ROOT).replace('_', ' ').equals(z))
						found = k;
				if (found == null)
					problem("zipped corners", "not one of the zipped corners' fits: " + z);
				else
					options.zippedCorners = found;
			}
			options.zippedTolerance = number("zipped tolerance", options.zippedTolerance, 0.001, 1e9);
			fitAgain = yes("fit again", true);
			options.deletePits = yes("delete pits", options.deletePits);
			// the options the dialog doesn't show for the track: the import doesn't use them
			for (String name : new String[] { "walls at the road's level", "road's level within", "road's level off", "side heights", "side heights source",
				"ground heights", "split off the ground", "off the ground", "track widths", "zipped corners", "zipped tolerance" })
				if (!variable && given.containsKey(name))
					problem(name, "only for csr with csr experimental = yes and project version = 4");
			for (String name : new String[] { "guard rail fences", "in front of another", "in front within", "segment ends at barriers", "run-offs",
				"clear stale run-off borders" })
				if (!context.getCsrExperimental() && given.containsKey(name))
					problem(name, "only for csr with csr experimental = yes");
			if (!context.hasGraphicObjects() && given.containsKey("marshal posts"))
				problem("marshal posts", "only for a game with objects: sd, or csr with csr experimental = yes");
			if (BarrierSides.gapStyle(context) == null && given.containsKey("gaps"))
				problem("gaps", "not for torcs: it builds every barrier style but a fence as a wall, and a fence is a barrier too");
			sortProblems();
		}
	}

	/**
	 * The background image's section's values ([background image], the section the
	 * image's saved report ends with: utils.geo.BackgroundImageJob.section), as the
	 * image is got after the barriers (then background image): its source, an image
	 * source's name as the dialog lists it, or own image with the image's file and
	 * its coordinates (one of BackgroundImageJob.PROJECTIONS); the margin round the
	 * track and the pixels, m; the file it's saved as. The ones not given are as the
	 * dialog has them at first (null or NaN here): the best source there, the
	 * terrain's border margin, the source's finest pixels unless the image would be
	 * too large, background.jpg (background-sentinel2.jpg for the world's source).
	 */
	static final class ImageSettings extends Values
	{
		/** the source, or null for the user's own image or the best there (own) */
		Imagery.Source	source;
		/** whether it's the user's own image */
		boolean			own;
		/** the user's own image, as given (the section's own image), or null */
		String			ownImage;
		/** its coordinates' place in BackgroundImageJob.PROJECTIONS (0, from its .prj, when not given) */
		int				coordinates;
		/** how far round the track it goes, m; NaN for the terrain's border margin */
		final double	margin;
		/** its pixels, m; NaN for the source's finest, unless the image would be too large */
		final double	pixels;
		/** the file it's saved as in the track's folder, or null for the dialog's first */
		final String	saveAs;

		/**
		 * Reads the values.
		 *
		 * @param file the file, for the mistakes
		 * @param values the section's values, their names known and each there once
		 *            (none when there's no section)
		 */
		ImageSettings(String file, List<CommandFile.Value> values)
		{
			super(file, values);
			String s = text("source", null);
			own = BackgroundImageJob.OWN.equals(s);
			if (s != null && !own)
			{
				source = BackgroundImageJob.source(s);
				if (source == null)
					problem("source", "not an image source's name, or " + BackgroundImageJob.OWN + ": " + s);
			}
			ownImage = text("own image", null);
			String c = text("own image coordinates", null);
			if (own)
			{
				if (ownImage == null || ownImage.isEmpty())
					problems.add(file + ": own image isn't given: the image's file, for source = " + BackgroundImageJob.OWN);
				else if (!new File(ownImage).isFile())
					problem("own image", "no such file: " + ownImage);
				if (c != null)
				{
					coordinates = BackgroundImageJob.PROJECTIONS.indexOf(c);
					if (coordinates < 0)
						problem("own image coordinates", "not one of " + String.join(", ", BackgroundImageJob.PROJECTIONS) + ": " + c);
				}
			}
			else
			{
				if (ownImage != null)
					problem("own image", "only for source = " + BackgroundImageJob.OWN);
				if (c != null)
					problem("own image coordinates", "only for source = " + BackgroundImageJob.OWN);
			}
			margin = number("margin", Double.NaN, 0, MAX_BORDER_MARGIN);
			pixels = number("pixels", Double.NaN, 0.001, 10000);
			saveAs = text("save as", null);
			sortProblems();
		}
	}

	/**
	 * The elevation map's section's values ([elevation map], the section the map's
	 * saved report ends with: utils.geo.ElevationMapJob.section), as the map is made
	 * after the barriers (then elevation map): its source, an elevation source's id
	 * (or name), and whether the ground is flat under the buildings, yes or no; the
	 * ones not given as the dialog has them at first (null here).
	 */
	static final class MapSettings extends Values
	{
		/** where the heights come from, or null for the dialog's first (ElevationMapJob.chosen) */
		ElevationSource	source;
		/** whether the ground is flat under the buildings, or null for the dialog's first: when there are some */
		Boolean			buildings;

		/**
		 * Reads the values.
		 *
		 * @param file the file, for the mistakes
		 * @param values the section's values, their names known and each there once
		 *            (none when there's no section)
		 */
		MapSettings(String file, List<CommandFile.Value> values)
		{
			super(file, values);
			String s = text("source", null);
			if (s != null)
			{
				source = ElevationSource.find(s);
				if (source == null)
					problem("source", "not an elevation source's id: " + s);
			}
			if (given.containsKey("buildings"))
				buildings = yes("buildings", false);
			sortProblems();
		}
	}

	/**
	 * The export's section's values ([export all]: utils.TrackExport), as the track is
	 * exported once its files are written (then export all), or by the export command.
	 */
	static final class ExportSettings extends Values
	{
		/** whether to make an .acc track, and with the raceline layer */
		final boolean	acc, raceline;
		/** whether trackgen makes the start bridge, or null for the project's choice */
		final Boolean	startBridge;
		/** whether to export a track with no elevation map that could have one */
		final boolean	withoutElevationMap;
		/** where trackgen and accc are, or null for the folder set in the editor's Preferences */
		final String	binDirectory;
		/** how long each program may take, minutes; 0 for no limit */
		final double	timeLimit;

		/**
		 * Reads the values.
		 *
		 * @param file the file, for the mistakes
		 * @param values the section's values, their names known and each there once
		 *            (none when there's no section)
		 * @param s the import's settings
		 * @param exporting whether it's the export command
		 */
		ExportSettings(String file, List<CommandFile.Value> values, Settings s, boolean exporting)
		{
			super(file, values);
			String type = text("type", "ac");
			acc = type.equals("acc");
			if (!acc && !type.equals("ac"))
				problem("type", "not ac or acc: " + type);
			raceline = yes("raceline", false);
			if (raceline && type.equals("ac"))
				problem("raceline", "only with type = acc");
			startBridge = given.containsKey("start bridge") ? yes("start bridge", true) : null;
			if (Boolean.FALSE.equals(startBridge) && !s.game.hasNoBridgeTrackgen())
				problem("start bridge", s.game.getName() + "' trackgen can't leave it out");
			withoutElevationMap = yes("without elevation map", false);
			if (!exporting && !s.elevationMap && !withoutElevationMap)
				problems.add(file + ": then export all needs the elevation map: then elevation map = yes, or without elevation map = yes in the ["
					+ TrackExport.SECTION + "] section");
			String bin = text("bin folder", "");
			if (!bin.isEmpty() && !new File(bin).isDirectory())
				problem("bin folder", "not a folder: " + bin);
			binDirectory = bin.isEmpty() ? null : bin;
			timeLimit = number("time limit", 0, 0, 1e6);
			sortProblems();
		}

		/**
		 * The export these settings say, with the game's folders: the one the track is in
		 * a tracks folder of, else the editor's (Preferences).
		 *
		 * @param s the import's settings
		 * @return the export
		 */
		TrackExport make(Settings s)
		{
			TrackExport export = new TrackExport();
			export.acc = acc;
			export.raceline = raceline;
			export.startBridge = startBridge;
			export.withoutElevationMap = withoutElevationMap;
			export.speedDreamsAccc = s.game.canExportAcc() && utils.check.TrackCheck.editorAccWithAccc();
			// (as gui.EditorFrame's DATA_DIRECTORY and so on: 0 data, 1 bin, 3 local)
			export.binDirectory = binDirectory != null ? binDirectory : utils.check.TrackCheck.editorFolder(s.game, 1);
			String data = TrackFolders.dataDirectoryOf(new File(s.project.path).getAbsoluteFile());
			export.dataDirectory = data != null ? data : utils.check.TrackCheck.editorFolder(s.game, 0);
			export.localDirectory = s.game.hasLocalTracks() ? TrackFolders.localDirectory(s.game, utils.check.TrackCheck.editorFolder(s.game, 3)) : null;
			export.timeLimit = timeLimit;
			return export;
		}
	}

	/**
	 * The export command: exports the track as it is in the project folder, as the
	 * editor's Export, All does. Its file is left as it is, but for the 3D file it
	 * names (3d description) when that's of the other type.
	 *
	 * @param s the import's settings: the game and the project folder are used
	 * @param settings the export's
	 * @param out where what's done goes
	 * @param err where problems go
	 * @return the exit code
	 */
	private static int exportTrack(Settings s, ExportSettings settings, PrintStream out, PrintStream err)
	{
		File folder = new File(s.project.path).getAbsoluteFile().toPath().normalize().toFile();
		File trackFile = new File(folder, folder.getName() + ".xml"), projectFile = new File(folder, folder.getName() + ".prj.xml");
		if (!trackFile.isFile())
		{
			err.println("Not exported: there's no " + trackFile + ": import the track first");
			return FAILED;
		}
		List<String> messages = new ArrayList<String>();
		Reports.Run run = Reports.beginChain(TrackExport.SECTION);
		out.println("Run: " + run.line());
		boolean made;
		try
		{
			Properties project = projectFile.isFile() ? ProjectFile.read(projectFile) : new Properties();
			project.setPath(folder.getPath());
			TrackExport export = settings.make(s);
			LoadedTrack track = new LoadedTrack(s.game, export.dataDirectory, export.localDirectory);
			track.setVariableBorderWidthPreference(s.csrExperimental);
			track = TrackLoader.load(trackFile, track, (title, message, error) -> {
				if (error)
					messages.add(title + ": " + message);
			});
			// (after the load, which has settings of its own)
			Properties.setInstance(project);
			// (kept in the project where the track's file doesn't keep it)
			utils.circuit.Georeference geo = track.getTrackData().getGeoreference(), kept = project.getGeoreference();
			if (kept != null && (geo == null || geo.isEmpty()))
				track.getTrackData().setGeoreference(kept);
			NewTrack.shapes(track);
			utils.circuit.Graphic graphic = track.getTrackData().getGraphic();
			String description = export.description(graphic.getDescription(), folder.getName());
			if (!description.equals(graphic.getDescription()))
			{
				name3dFile(trackFile, description);
				out.println("The track's 3D file is now " + description + " (was " + graphic.getDescription() + ")");
				graphic.setDescription(description);
			}
			String name = track.getTrackData().getHeader().getName();
			made = export.run(track, folder.getPath(), name == null ? folder.getName() : name, out, messages);
		}
		catch (Exception e)
		{
			for (String m : messages)
				err.println(m);
			err.println("Not exported: " + (e instanceof IOException && e.getMessage() != null ? e.getMessage() : e));
			return FAILED;
		}
		finally
		{
			Reports.endChain(run);
		}
		for (String m : messages)
			err.println(m);
		return !made ? FAILED : messages.isEmpty() ? OK : MESSAGES;
	}

	/** the track file's 3d description, its value between the two groups */
	private static final java.util.regex.Pattern	DESCRIPTION	= java.util.regex.Pattern.compile("(<attstr\\s+name=\"3d description\"\\s+val=\")[^\"]*(\")");

	/**
	 * Has a track's file name another 3D file, the rest of it left as it is.
	 *
	 * @param trackFile the track's file
	 * @param description the 3D file's name
	 * @throws IOException when it can't be written, or doesn't name one
	 */
	static void name3dFile(File trackFile, String description) throws IOException
	{
		// (a character for each byte, so every one stays as it is)
		java.nio.charset.Charset bytes = java.nio.charset.StandardCharsets.ISO_8859_1;
		String text = new String(java.nio.file.Files.readAllBytes(trackFile.toPath()), bytes);
		java.util.regex.Matcher m = DESCRIPTION.matcher(text);
		if (!m.find())
			throw new IOException(trackFile + " has no 3d description to change to " + description);
		String name = new String(description.getBytes(java.nio.charset.StandardCharsets.UTF_8), bytes).replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;");
		String changed = text.substring(0, m.end(1)) + name + text.substring(m.start(2));
		AtomicFile.write(trackFile.toPath(), f -> java.nio.file.Files.write(f.toPath(), changed.getBytes(bytes)));
	}

	/**
	 * The pits' section's values ([osm pits import], the section the pits dialog's
	 * saved report ends with: utils.geo.PitsJob.section), as the pits are fitted
	 * or added after the barriers (then pits): the downloads they're had from (the raceways and
	 * the barriers, each a file's path in the track's folder, or a full path), how
	 * many pits and the speed limit; the ones not given as the dialog has them at
	 * first: the downloads the import keeps in the track's source folder, and
	 * OpenStreetMap's number and speed limit.
	 */
	static final class PitsSettings extends Values
	{
		/** the raceways' download, as given (a path in the track's folder, or a full one); null for the source folder's */
		final String	raceways;
		/** the features' download, as given; null for the source folder's, when it has one */
		final String	barriers;
		/** how many pits; 0 for as many as OpenStreetMap's pit buildings hold */
		final int		pits;
		/** the pit lane's speed limit, km/h; NaN for OpenStreetMap's */
		final double	speed;

		/**
		 * Reads the values.
		 *
		 * @param file the file, for the mistakes
		 * @param values the section's values, their names known and each there once
		 *            (none when there's no section)
		 */
		PitsSettings(String file, List<CommandFile.Value> values)
		{
			super(file, values);
			raceways = path("raceways");
			barriers = path("barriers");
			// (empty, as the dialog's field may be: as OpenStreetMap has them)
			String count = text("pits", "").trim();
			int n = 0;
			if (!count.isEmpty())
			{
				try
				{
					n = Integer.parseInt(count);
					if (n < 1)
						problem("pits", "less than 1: " + count);
				}
				catch (NumberFormatException e)
				{
					problem("pits", "not a whole number: " + count);
				}
			}
			pits = Math.max(n, 0);
			speed = text("speed limit", "").trim().isEmpty() ? Double.NaN : number("speed limit", Double.NaN, 1, 1000);
			sortProblems();
		}

		/**
		 * A download's path.
		 *
		 * @param name the value's name
		 * @return it as given, or null when it isn't (or is empty: a mistake)
		 */
		private String path(String name)
		{
			String v = text(name, null);
			if (v != null && v.trim().isEmpty())
			{
				problem(name, "empty: a file's path in the track's folder, or the line left out for the " + SourceFolder.NAME + " folder's");
				return null;
			}
			return v == null ? null : v.trim();
		}

		/**
		 * A download's file.
		 *
		 * @param path the track's folder
		 * @param given the file as given, or null
		 * @param otherwise the file when it isn't given
		 * @return the file: in the track's folder unless it's a full path
		 */
		static File file(String path, String given, File otherwise)
		{
			if (given == null)
				return otherwise;
			File f = new File(given);
			return f.isAbsolute() ? f : new File(path, given);
		}
	}

	/**
	 * A game's name as the file has it (and the import dialog's section, and check's
	 * --game).
	 *
	 * @param game the game
	 * @return torcs, sd or csr
	 */
	static String gameName(GameType game)
	{
		return game == GameType.SPEED_DREAMS ? "sd" : game.getShortName().toLowerCase(Locale.ROOT);
	}

	/**
	 * A number as the messages have it.
	 *
	 * @param v the number
	 * @return it with at most four decimals, none after its last digit
	 */
	static String plain(double v)
	{
		String s = String.format(Locale.US, "%.4f", v).replaceFirst("0+$", "");
		return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
	}

	/** A step that can't be done: the import stops, with why. */
	private static final class Stop extends Exception
	{
		/** (an exception's: serializable) */
		private static final long	serialVersionUID	= 1L;

		/**
		 * Why it stops.
		 *
		 * @param why what can't be done
		 */
		Stop(String why)
		{
			super(why);
		}
	}

	/**
	 * Imports the track as the settings say, the way the dialog's steps go: the
	 * raceways (read from the project's folder when they're kept there, else
	 * downloaded), the roads joining them when they need it, the circuit and its loop,
	 * the start and the straights, the bridges and tunnels, the heights, the fit; then
	 * the new project, its report (the track as imported), the barriers when they're
	 * asked for (importFeatures), the pits (importPits), the background image
	 * (importBackgroundImage) and the elevation map (importElevationMap) when they're
	 * asked for, and its track and project files, and what was downloaded in its
	 * source folder.
	 *
	 * @param s the settings
	 * @param features the barriers' settings, or null without barriers
	 * @param pits the pits' settings, or null without the pits
	 * @param image the background image's settings, or null without a background image
	 * @param map the elevation map's settings, or null without an elevation map
	 * @param out where what's done is said
	 * @param err where problems go
	 * @return the exit code: OK, MESSAGES (imported, with something to say) or FAILED
	 */
	private static int importTrack(Settings s, FeaturesSettings features, PitsSettings pits, ImageSettings image, MapSettings map, ExportSettings export,
		PrintStream out, PrintStream err)
	{
		List<String> messages = new ArrayList<String>(s.notes);
		try
		{
			boolean variable = s.csrExperimental && s.game == GameType.CARS_SPORTS_RACING;
			RacewayImport imp = new RacewayImport(variable);
			// the raceways: the ones kept in the folder, else downloaded
			File saved = new File(s.project.path, s.raceways);
			String json;
			if (saved.isFile())
			{
				long started = System.currentTimeMillis();
				json = new String(java.nio.file.Files.readAllBytes(saved.toPath()), java.nio.charset.StandardCharsets.UTF_8);
				out.println("Raceways: read from " + saved);
				imp.logDownload("Raceways and kerbs, read from " + saved, started, json.length(), 0, "read, not downloaded");
			}
			else
			{
				if (s.center == null)
					throw new Stop("center isn't given, and the folder has no " + s.raceways + " to read the raceways from");
				out.println(String.format(Locale.US, "Raceways: downloading from OpenStreetMap, within %s km of %.5f, %.5f...", plain(s.radius / 1000),
					s.center[0], s.center[1]));
				String what = String.format(Locale.US, "Raceways and kerbs (OpenStreetMap's Overpass), within %s km of %.5f, %.5f", plain(s.radius / 1000),
					s.center[0], s.center[1]);
				long started = System.currentTimeMillis();
				final int[] attempt = { 0 };
				try
				{
					json = Raceways.download(s.center[0], s.center[1], s.radius, (bytes, tried) -> attempt[0] = tried);
				}
				catch (IOException e)
				{
					imp.logDownload(what, started, -1, attempt[0] + 1, "failed: " + e.getMessage());
					throw new Stop("can't download the raceways: " + e.getMessage());
				}
				imp.logDownload(what, started, json.length(), attempt[0] + 1, "downloaded");
				out.println(String.format(Locale.US, "  %,d KB", (json.length() + 1023) / 1024));
			}
			try
			{
				imp.setRaceways(json, 0);
			}
			catch (IOException e)
			{
				throw new Stop("can't read the raceways: " + e.getMessage());
			}
			if (imp.allWays.isEmpty())
				throw new Stop("no raceways there: check center and radius");
			// the layout: the one asked for, else the first OpenStreetMap has, else the main circuit
			Raceways.Layout layout = null;
			if (s.layout > 0)
			{
				for (Raceways.Layout l : imp.layouts)
					if (l.id == s.layout)
						layout = l;
				if (layout == null)
				{
					StringBuilder there = new StringBuilder();
					for (Raceways.Layout l : imp.layouts)
						there.append(there.length() == 0 ? "" : ", ").append(l.id).append(" (").append(l).append(")");
					throw new Stop("layout " + s.layout + " isn't one OpenStreetMap maps here" + (there.length() == 0 ? " (it maps none)" : ": " + there));
				}
			}
			else if (s.layout < 0 && !imp.layouts.isEmpty())
				layout = imp.layouts.get(0);
			out.println("Circuit: " + (layout != null ? layout + " (relation " + layout.id + ")" : "the main circuit of the raceways"));
			imp.chooseMainCircuit(layout, s.leaveOut);
			if (imp.layoutJoinedReport() != null)
				out.println("Layout: " + imp.layoutJoinedReport());
			imp.marks.addAll(s.straights);
			boolean built = imp.buildLoop(layout, s.width, s.straighten, s.widthBlend, s.spline, s.round);
			// the raceways don't make a lap on their own: the public roads that may join them
			if (!built && !imp.mainWays.isEmpty() && layout == null)
			{
				String query = imp.roadsQuery(s.leaveOut);
				if (query != null)
				{
					out.println("Roads: the raceways don't join up into one lap: downloading the public roads between them...");
					String what = "Public roads between the raceways (OpenStreetMap's Overpass)";
					long started = System.currentTimeMillis();
					try
					{
						String roads = Raceways.overpass(query, null);
						imp.setRoads(roads);
						imp.logDownload(what, started, roads.length(), 0, imp.roads.isEmpty() ? "no roads" : "roads found");
					}
					catch (IOException e)
					{
						imp.logDownload(what, started, -1, 0, "failed: " + e.getMessage());
						throw new Stop("the raceways don't join up into one loop, and the roads between them can't be downloaded: " + e.getMessage());
					}
					imp.chooseMainCircuit(layout, s.leaveOut);
					built = imp.buildLoop(layout, s.width, s.straighten, s.widthBlend, s.spline, s.round);
				}
			}
			if (!built)
				throw new Stop(imp.mainWays.isEmpty() ? imp.allWays.size() + " raceway ways, none joined into a circuit: check leave out"
					: "the circuit's ways don't join up into one loop: check leave out");
			if (s.start != null && !imp.setStart(s.start[0], s.start[1]))
				throw new Stop(String.format(Locale.US, "start is more than %s m from the track", plain(RacewayImport.START_REACH)));
			double[] at = imp.loop.latLon(imp.loop.x[imp.loopStart], imp.loop.y[imp.loopStart]);
			out.println(String.format(Locale.US, "Loop: %.3f km, start %.7f, %.7f (%s)", imp.loop.length() / 1000, at[0], at[1],
				imp.startClicked ? "as given" : imp.startFromLayout ? "the layout's" : imp.startFromTag ? "marked on the raceway" : "the middle of the longest straight"));
			if (imp.marks.size() > 0)
				out.println(String.format(Locale.US, "Straights: %d marked, %.0f m in all", imp.marks.size(), imp.marked));
			out.println("Tight corners: " + imp.tightReport());
			if (imp.tightLeft > 0)
				messages.add(imp.tightLeft + (imp.tightLeft == 1 ? " place where" : " places where") + " OpenStreetMap's line still turns tighter than the road is wide");
			// the bridges and tunnels: for the heights across them
			String crossings = imp.crossingsQuery();
			if (crossings != null)
			{
				String what = "Bridges and tunnels the track crosses (OpenStreetMap's Overpass)";
				long started = System.currentTimeMillis();
				try
				{
					RacewayImport.Crossings found = RacewayImport.findCrossings(crossings);
					imp.setCrossings(found);
					String said = String.format(Locale.US, "%d crossing%s, from %d ways", found.found.size(), found.found.size() == 1 ? "" : "s", found.ways());
					out.println("Bridges and tunnels: " + said);
					imp.logDownload(what, started, found.length(), 0, said);
				}
				catch (IOException e)
				{
					imp.logDownload(what, started, -1, 0, "failed: " + e.getMessage());
					// the ones an import before kept with the track, else none
					RacewayImport.Crossings kept = imp.keptCrossings(SourceFolder.of(s.project.path));
					if (kept != null)
					{
						imp.setCrossings(kept);
						String asOf = Raceways.osmTimestamp(imp.crossingsJson);
						String said = "the ones kept in the track's " + SourceFolder.NAME + " folder are used" + (asOf == null ? "" : " (OpenStreetMap's data as of " + asOf + ")");
						out.println("Bridges and tunnels: can't be downloaded; " + said);
						imp.logDownload("Bridges and tunnels the track crosses, read from the track's " + SourceFolder.NAME + " folder (" + RacewayImport.CROSSINGS_SAVED + ")",
							System.currentTimeMillis(), kept.length(), 0, String.format(Locale.US, "%d crossing%s, from %d ways", kept.found.size(), kept.found.size() == 1 ? "" : "s", kept.ways()));
						messages.add("the bridges and tunnels can't be downloaded from OpenStreetMap (" + e.getMessage() + "): " + said);
					}
					else
					{
						imp.crossingsFailed(e.getMessage(), e.getMessage());
						messages.add("the bridges and tunnels can't be downloaded from OpenStreetMap (" + e.getMessage() + "), so the heights aren't straightened across them");
					}
				}
			}
			// the heights: the source given, else the finest there
			double[] first = imp.loop.latLon(imp.loop.x[0], imp.loop.y[0]);
			ElevationSource best = ElevationSource.best(first[0], first[1]);
			ElevationSource source = s.sourceGiven ? s.source : best;
			double suggested = RacewayImport.heightSpline(best != null ? best.resolution : 1);
			if (source != null)
			{
				if (!imp.coversStart(source))
					throw new Stop(source.name + " doesn't cover this track: choose another elevation source");
				suggested = RacewayImport.heightSpline(source.resolution);
				double spacing = Double.isNaN(s.spacing) ? source.spacing : s.spacing;
				out.println("Heights: downloading from " + source.name + ", every " + plain(spacing) + " m along each edge...");
				RacewayImport.HeightsJob job = imp.heightsJob(source, spacing);
				EdgeHeights got;
				String what = String.format(Locale.US, "Elevations along the edges (%s), every %s m", source.name, plain(spacing));
				long started = System.currentTimeMillis();
				try
				{
					got = job.download((count, of) -> true);
				}
				catch (IOException e)
				{
					imp.logDownload(what, started, -1, 0, "failed: " + e.getMessage());
					throw new Stop("can't download the heights: " + e.getMessage());
				}
				int sampled = got.sampled;
				RacewayImport.Bridged bridged = imp.setHeights(job, got);
				out.println(String.format(Locale.US, "  %,d heights%s%s, from %s", sampled, got.missing > 0 ? String.format(Locale.US, ", %,d missing", got.missing) : "",
					got.putRight > 0 ? String.format(Locale.US, ", %,d edge heights put right", got.putRight) : "", imp.heightsSource));
				messages.addAll(got.problems);
				if (bridged.text != null)
					out.println("  " + bridged.text);
				if (bridged.unknown > 0)
					messages.add(bridged.unknown + (bridged.unknown == 1 ? " crossing" : " crossings")
						+ " with the track had no bridge, tunnel or layer tags in OpenStreetMap: check the profile for dips there");
				if (!Double.isNaN(got.resolution))
					suggested = RacewayImport.heightSpline(got.resolution);
				// banking: as the file says, unless the data is too coarse for it
				RacewayImport.Banking rule = RacewayImport.banking(got.resolution);
				if (rule == RacewayImport.Banking.LEVEL)
				{
					imp.bankingLevel = true;
					if (Boolean.TRUE.equals(s.banking))
						messages.add("the elevation data is " + plain(got.resolution) + " m apart: too coarse for banking, so the track is level across");
				}
				else if (s.banking != null)
					imp.bankingLevel = !s.banking;
				else
				{
					imp.bankingLevel = false;
					if (rule == RacewayImport.Banking.ASK)
						messages.add("the elevation data is at the limit for banking (" + plain(got.resolution) + " m apart) and banking isn't given: the heights bank the track");
				}
				out.println("  banking: " + (imp.bankingLevel ? "none (level across at the center line's heights)" : "from the heights"));
				String heights = String.format(Locale.US, "%,d heights downloaded in %d s", sampled, (System.currentTimeMillis() - started + 500) / 1000)
					+ (got.missing > 0 ? String.format(Locale.US, ", %,d missing (filled from their neighbors)", got.missing) : "")
					+ (got.putRight > 0 ? String.format(Locale.US, ", %,d edge heights put right from the other edge and the middle", got.putRight) : "")
					+ (imp.heightsSource.equals(source.name) ? "" : " (from " + imp.heightsSource + ": finer data where " + source.name + " has only coarser)")
					+ ".\n" + RacewayImport.heightRange(got.left, got.right) + (bridged.text != null ? "\n" + bridged.text : "")
					+ (imp.crossingsJson == null ? "\nThe bridges and tunnels weren't downloaded from OpenStreetMap, so the heights aren't straightened across them." : "")
					+ (imp.bankingLevel ? "\nLevel across (no banking), at the center line's heights." : "");
				imp.logDownload(what, started, -1, 0, heights);
			}
			else
				out.println("Heights: none (the track is flat)");
			// the fit, as the dialog's Import sets it
			TrackFitter.Options options = s.options;
			options.heightSmoothing = 0;
			options.heightSpline = Double.isNaN(s.heightsWithin) ? suggested : s.heightsWithin;
			if (options.heightSpline > 0)
				options.heightTolerance = Math.min(options.heightTolerance, Math.max(0.05, options.heightSpline));
			TrackFitter.Result result;
			try
			{
				result = imp.fit(options, s.kerbEnds);
			}
			catch (RuntimeException e)
			{
				throw new Stop("can't fit the track: " + e);
			}
			String name = s.trackName != null ? s.trackName : imp.circuitName(layout) != null ? imp.circuitName(layout) : "OpenStreetMap track";
			out.println("Fit: " + result.summary().split("\\R")[0]);
			// the new project
			NewProject project = s.project;
			if (project.description == null)
				project.description = name + ", from OpenStreetMap";
			File folder = new File(project.path);
			if (!folder.isDirectory() && !folder.mkdirs())
				throw new Stop("can't make the folder " + folder);
			Properties.setInstance(new Properties());
			Properties.getInstance().setPath(project.path);
			LoadedTrack track = new LoadedTrack(s.game, TrackFolders.dataDirectoryOf(folder), null);
			track.setVariableBorderWidthPreference(s.csrExperimental);
			TrackLoader.readDefaults(track, (title, message, error) -> {
				if (error)
					messages.add(title + ": " + message);
			});
			track.setTrackData(new TrackData());
			NewTrack.make(track, project, NewTrack.importedSegments(result), result);
			Properties.getInstance().setElevationSource(imp.projectSource());
			String then = (s.barriers ? "barriers" : "no barriers") + ", " + (s.pits ? "the pits" : "no pits") + ", "
				+ (s.backgroundImage ? "a background image" : "no background image") + ", "
				+ (s.elevationMap ? "an elevation map" : "no elevation map") + (s.exportAll ? ", export all" : "");
			Properties.getInstance().setOsmImport(imp.describe(options, layout, s.leaveOut, s.kerbEnds, then, EditorJar.editor(), result));
			List<String> kept = new ArrayList<String>(imp.saveDownloads(SourceFolder.of(project.path), project.name));
			NewTrack.shapes(track);
			if (NewTrack.keepImportRecord(track.getTrackData(), project.path, imp.importRecord(), result))
				kept.add(ImportRecord.SAVED);
			// (the messages so far, for the report: what's not done here is added below)
			List<String> said = new ArrayList<String>(messages);
			ElevationSource sectionSource = source;
			double sectionSpacing = source != null ? (Double.isNaN(s.spacing) ? source.spacing : s.spacing)
				: !Double.isNaN(s.spacing) ? s.spacing : best != null ? best.spacing : 4;
			// (the fit's warnings are in its summary, above)
			boolean warned = !result.warnings.isEmpty();
			// the import's report, as the editor's Save report writes it, in the track's
			// reports folder: the track as imported, before the barriers (the editor shows
			// it then)
			String osm = imp.osmTimestamp();
			String downloads = imp.downloadsReport();
			// what failed or was left unfinished: the fit's warnings, and the messages (a download that
			// failed among them, with what came of it: the downloads list it again)
			List<String> notDone = new ArrayList<String>(result.warnings);
			notDone.addAll(said);
			List<utils.check.CheckMessage> checked = Reports.messages(track);
			Reports.stepChecked("OSM track import", checked);
			Reports.Figures figures = new Reports.Figures().track(track).fit(result).add("failed or unfinished", notDone.size()).check(checked, null);
			String report = "Imported " + name + ":\n" + result.summary() + (osm != null ? "\nOpenStreetMap's data as of " + osm + "." : "")
				+ (kept.isEmpty() ? "" : "\n\nKept in the track's " + SourceFolder.NAME + " folder: " + String.join(", ", kept) + ".")
				+ (said.isEmpty() ? "" : "\n\nMessages\n" + String.join("\n", said).replaceAll("(?m)^", "  "))
				+ "\n\n" + Reports.unfinished(notDone) + "\n" + figures.lines()
				+ "\nDownloads\n" + (downloads != null ? downloads : "none").replaceAll("(?m)^(?! )", "  ")
				+ "\n\nElevations\n" + imp.elevationReport(sectionSource, plain(sectionSpacing)).replaceAll("(?m)^", "  ")
				+ "\nCheck: " + Reports.check(checked)
				+ "\nHow it was imported\n" + Properties.getInstance().getOsmImport().replaceAll("(?m)^", "  ") + "\n"
				+ "\nTo run it again (a command file's section)\n\n"
				+ section(s, imp, layout, options, sectionSource, sectionSpacing, name);
			try
			{
				out.println("Report: " + Reports.save(project.path, "OSM track import", name, report));
			}
			catch (IOException e)
			{
				messages.add("the report can't be saved: " + e.getMessage());
			}
			// the barriers, as the editor's Import adds them after the track's: fitted
			// again first, so the segments end where the barriers end
			TrackFitter.Result fitted = result;
			if (s.barriers)
			{
				File barriersKept = SourceFolder.file(project.path, FeaturesImport.SAVED);
				File heightsKept = SourceFolder.file(project.path, BarrierHeights.SAVED);
				boolean hadBarriers = barriersKept != null && barriersKept.isFile(), hadHeights = heightsKept != null && heightsKept.isFile();
				fitted = importFeatures(s, features, track, imp, result, out, messages);
				warned |= fitted != result && !fitted.warnings.isEmpty();
				if (!hadBarriers && barriersKept != null && barriersKept.isFile())
					kept.add(FeaturesImport.SAVED);
				if (!hadHeights && heightsKept != null && heightsKept.isFile())
					kept.add(BarrierHeights.SAVED);
			}
			// the pits, as the editor's Import fits them after the barriers (adding them
			// fits the track again, which would leave the pit lane behind)
			if (s.pits)
				importPits(pits, track, project.path, name, out, messages);
			// the terrain's border margin, as Properties > Terrain sets it: after the
			// barriers (adding them builds the track again, with new terrain settings),
			// before the background image and the elevation map, which go round the
			// track by it
			if (!Double.isNaN(s.borderMargin))
				track.getTerrainGeneration().setBorderMargin(s.borderMargin);
			// the background image, then the terrain's elevation map, as the editor's
			// Import gets them after the barriers and the pits
			boolean imaged = s.backgroundImage && importBackgroundImage(image, track, out, messages);
			if (s.elevationMap)
				importElevationMap(map, track, out, messages);
			// the files are named after the folder, as the editor names them
			String file = folder.getName();
			// the export's choices that are the project's and the track's
			TrackExport exporting = export != null ? export.make(s) : null;
			if (exporting != null)
			{
				if (exporting.startBridge != null)
					Properties.getInstance().setStartBridge(exporting.startBridge);
				utils.circuit.Graphic graphic = track.getTrackData().getGraphic();
				graphic.setDescription(exporting.description(graphic.getDescription(), file));
			}
			ProjectFile.storeGeoreference(Properties.getInstance(), track);
			ProjectFile.storeGame(Properties.getInstance(), s.game, s.csrExperimental, track.getTrackData());
			File projectFile = new File(folder, file + ".prj.xml"), trackFile = new File(folder, file + ".xml");
			// the files this run replaces, kept as they were (the replaced folder) and named in its report
			List<String> replaced = replace(folder, projectFile, trackFile, messages);
			try
			{
				ProjectFile.write(Properties.getInstance(), projectFile.toPath(), null);
			}
			catch (Exception e)
			{
				throw new Stop("can't write " + projectFile + ": " + e.getMessage());
			}
			// a JPEG background keeps its scale and place in itself, as the editor's save does
			String notKept = imaged ? BackgroundImageJob.storeInImage(track) : null;
			if (notKept != null)
				messages.add(notKept);
			try
			{
				new XmlWriter(track).writeXml(trackFile.getPath(), file);
			}
			catch (XmlWriter.ReferencedFileException e)
			{
				messages.add("wrote " + trackFile + " but not the files it refers to: " + e.getMessage());
			}
			catch (IOException e)
			{
				throw new Stop("can't write " + trackFile + ": " + e.getMessage());
			}
			out.println("Imported " + name + ": " + trackFile + ", " + projectFile.getName());
			for (String line : fitted.summary().split("\\R"))
				out.println("  " + line);
			// what the file has, read back, beside what the section asked for: a report of its own, of this run
			try
			{
				out.println("Report: " + Reports.save(project.path, WRITTEN, name, written(s, trackFile, projectFile, imaged, replaced)));
			}
			catch (IOException e)
			{
				messages.add("the report of what was written can't be saved: " + e.getMessage());
			}
			if (!kept.isEmpty())
				out.println("Kept in its " + SourceFolder.NAME + " folder: " + String.join(", ", kept));
			// the 3D files, from the track's file as it's written
			if (exporting != null)
				exporting.run(track, folder.getPath(), name, out, messages);
			for (String m : messages)
				err.println(m);
			return messages.isEmpty() && !warned ? OK : MESSAGES;
		}
		catch (Stop e)
		{
			for (String m : messages)
				err.println(m);
			err.println("Not imported: " + e.getMessage());
			return FAILED;
		}
		catch (Exception e)
		{
			// a segment's shape, or the track's data: say what, as for a bug
			for (String m : messages)
				err.println(m);
			err.println("Not imported: " + e);
			return FAILED;
		}
	}

	/** the report of what an import wrote, beside what it was asked for (written), as its file's name has it */
	static final String	WRITTEN	= "OSM import written";
	/** the track's folder where the files an import replaces are kept, in a folder named for when its run started (replace) */
	static final String	REPLACED	= "replaced";

	/**
	 * Keeps the files an import is about to write over, as they are, in the track's
	 * replaced folder, in a folder named for when this run started (as the folders
	 * there are named): what it replaced can be compared, or put back.
	 *
	 * @param folder the track's folder
	 * @param projectFile the project's file it's about to write
	 * @param trackFile the track's file it's about to write
	 * @param messages where it says a file couldn't be kept
	 * @return a line for each file that was there: its name, what it was, and where it's kept
	 */
	static List<String> replace(File folder, File projectFile, File trackFile, List<String> messages)
	{
		List<String> lines = new ArrayList<String>();
		File kept = new File(new File(folder, REPLACED), Reports.run(WRITTEN).folderName());
		for (File f : new File[] { trackFile, projectFile })
		{
			if (!f.isFile())
				continue;
			String was = Reports.identity(f, null);
			File copy = new File(kept, f.getName());
			try
			{
				java.nio.file.Files.createDirectories(kept.toPath());
				java.nio.file.Files.copy(f.toPath(), copy.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
					java.nio.file.StandardCopyOption.COPY_ATTRIBUTES);
				lines.add(f.getName() + ": " + was + "; kept as " + REPLACED + File.separator + kept.getName() + File.separator + f.getName());
			}
			catch (IOException e)
			{
				lines.add(f.getName() + ": " + was + "; not kept: " + e.getMessage());
				messages.add("the " + f.getName() + " this import replaces can't be kept in " + kept + ": " + e.getMessage());
			}
		}
		return lines;
	}

	/**
	 * What an import wrote, beside what its section asked for, for a report: the
	 * track's file and the project's read back (as the editor or the checker reads
	 * them). A value that isn't as asked says so; how many aren't is the report's
	 * first line, and in its figures.
	 *
	 * @param s the section's values
	 * @param trackFile the track's file, written
	 * @param projectFile the project's file, written
	 * @param imaged whether the background image was got
	 * @param replaced the files it replaced (replace), a line each
	 * @return the report's text
	 */
	static String written(Settings s, File trackFile, File projectFile, boolean imaged, List<String> replaced)
	{
		List<String> lines = new ArrayList<String>();
		int[] differ = { 0 };
		// (asked, what the file has, whether the two should be the same)
		java.util.function.BiConsumer<String, String[]> line = (what, v) -> {
			boolean as = v[2] == null || v[0].equals(v[1]);
			if (!as)
				differ[0]++;
			lines.add(what + ": " + v[0] + "; written: " + v[1] + (as ? "" : "  (not as asked)"));
		};
		utils.check.LoadedTrack read;
		try
		{
			read = new utils.check.LoadedTrack(s.game, "", "");
			read.setVariableBorderWidthPreference(s.csrExperimental);
			read = utils.check.TrackLoader.load(trackFile, read, (title, message, error) -> {});
		}
		catch (Exception e)
		{
			return "The track's file can't be read back: " + e + "\n";
		}
		Properties kept;
		try
		{
			kept = ProjectFile.read(projectFile);
		}
		catch (IOException e)
		{
			return "The project's file can't be read back: " + e + "\n";
		}
		utils.circuit.Header header = read.getTrackData().getHeader();
		utils.circuit.MainTrack main = read.getTrackData().getMainTrack();
		utils.circuit.TerrainGeneration terrain = read.getTrackData().getTerrainGeneration();
		java.util.function.Function<String, String> none = v -> v == null || v.trim().isEmpty() || v.trim().equals("none") ? "none" : v.trim();
		java.util.function.DoubleFunction<String> m = v -> Double.isNaN(v) ? "not set" : plain(v) + " m";
		line.accept("project name (the track's name in the file)", new String[] { s.project.name, String.valueOf(header.getName()), "" });
		line.accept("project category", new String[] { none.apply(s.project.category), none.apply(header.getCategory()), "" });
		line.accept("project subcategory", new String[] { none.apply(s.project.subcategory), none.apply(header.getSubcategory()), "" });
		line.accept("project version", new String[] { String.valueOf(s.project.version), String.valueOf(header.getVersion()), "" });
		GameType game = null;
		try
		{
			game = GameType.valueOf(kept.getGameType());
		}
		catch (RuntimeException e)
		{
			// (not known: said as it is)
		}
		line.accept("game (the project's)", new String[] { s.game.getName(), game != null ? game.getName() : String.valueOf(kept.getGameType()), "" });
		line.accept("track step (Main Track's profil steps length)", new String[] { m.apply(s.options.trackStep), m.apply(main.getProfilStepsLength()), "" });
		line.accept("track step (Terrain Generation's track step)", new String[] { m.apply(s.options.trackStep), m.apply(terrain.getTrackStep()), "" });
		line.accept("width, where the data has none", new String[] { m.apply(s.width), "Main Track width " + m.apply(main.getWidth()) + " (the typical width)", null });
		line.accept("border margin", new String[] { Double.isNaN(s.borderMargin) ? "not given (the default)" : m.apply(s.borderMargin),
			m.apply(terrain.getBorderMargin()), Double.isNaN(s.borderMargin) ? null : "" });
		int barriers = 0;
		for (utils.circuit.Segment segment : read.getTrackData().getSegments())
			for (utils.circuit.SegmentSide side : new utils.circuit.SegmentSide[] { segment.getLeft(), segment.getRight() })
				if (side.getBarrierStyle() != null && !side.getBarrierStyle().isEmpty())
					barriers++;
		line.accept("barriers", new String[] { yesNo(s.barriers), barriers > 0 ? "yes" : "no", "" });
		lines.set(lines.size() - 1, lines.get(lines.size() - 1).replaceFirst("written: (yes|no)", "written: $1 (" + barriers + " segment sides with a barrier style)"));
		utils.circuit.Pits pits = main.getPits();
		boolean hasPits = pits != null && pits.getEntry() != null && !pits.getEntry().isEmpty();
		line.accept("pits", new String[] { yesNo(s.pits), yesNo(hasPits), "" });
		line.accept("background image", new String[] { yesNo(s.backgroundImage), yesNo(imaged) + ", the project's image: " + none.apply(kept.getImage()),
			null });
		if (s.backgroundImage != imaged)
		{
			differ[0]++;
			lines.set(lines.size() - 1, lines.get(lines.size() - 1) + "  (not as asked)");
		}
		String map = terrain.getElevationMap();
		boolean hasMap = map != null && !map.isEmpty();
		line.accept("elevation map", new String[] { yesNo(s.elevationMap), yesNo(hasMap) + (hasMap ? " (" + map + ", " + m.apply(terrain.getMinimumAltitude()) + " to "
			+ m.apply(terrain.getMaximumAltitude()) + ")" : ""), null });
		if (s.elevationMap != hasMap)
		{
			differ[0]++;
			lines.set(lines.size() - 1, lines.get(lines.size() - 1) + "  (not as asked)");
		}
		if (s.game == GameType.CARS_SPORTS_RACING)
			line.accept("CSR experimental", new String[] { yesNo(s.csrExperimental), "the project's " + yesNo(Boolean.TRUE.equals(kept.getVariableBorderWidth()))
				+ ", the file's loader precision " + none.apply(header.getLoaderPrecision()) + ", wall width "
				+ none.apply(header.getWallWidth()), null });
		StringBuilder b = new StringBuilder("What was written, beside what the section asked for: " + (differ[0] == 0 ? "all as asked" : differ[0]
			+ (differ[0] == 1 ? " value isn't" : " values aren't") + " as asked") + "\n");
		b.append("(the track's file read back: ").append(trackFile).append(")\n");
		for (String l : lines)
			b.append("  ").append(l).append('\n');
		b.append("\nReplaced: ").append(replaced.isEmpty() ? "nothing (the files are new)" : String.valueOf(replaced.size())).append('\n');
		for (String r : replaced)
			b.append("  ").append(r).append('\n');
		b.append('\n').append(new Reports.Figures().track(read).add("not as asked", differ[0]).lines());
		return b.toString();
	}

	/**
	 * Fits the pits, as the editor's Import does after the barriers (the pits
	 * dialog's Fit the Lane, gui.OsmPitsDialog: utils.geo.PitsJob, PitLaneFit): to
	 * what OpenStreetMap has for them in the downloads the import keeps in the track's
	 * source folder (or the section's), with how many pits and the speed limit the
	 * section says, else OpenStreetMap's; the rest (the side, the entry and exit, the
	 * pits' start and end, the lane's width) the fit takes from OpenStreetMap itself.
	 * What OpenStreetMap has must be enough to go on, as the dialog's Fit the Lane
	 * needs: a pit lane beside the track with an outline, and an entry or exit attached
	 * to the track. Its report, as the dialog's Save report writes it, is kept in the
	 * track's reports folder. What can't be done is said (messages), the track left
	 * as it was. In the games and modes without the borders Fit the Lane needs, the
	 * pits are added with the pit generator instead (addPits).
	 *
	 * @param settings the pits' values
	 * @param track the track, as imported (and with its barriers)
	 * @param path the track's folder
	 * @param name the track's name, for its report
	 * @param out where what's done is said
	 * @param messages where what can't be done goes
	 * @return whether the pits were fitted, or added
	 */
	private static boolean importPits(PitsSettings settings, LoadedTrack track, String path, String name, PrintStream out, List<String> messages)
	{
		File raceways = PitsSettings.file(path, settings.raceways, PitsJob.raceways(path));
		File features = PitsSettings.file(path, settings.barriers, PitsJob.features(path));
		String problem = BackgroundImageJob.problem(track);
		if (problem == null && !raceways.isFile())
			problem = settings.raceways != null ? "raceways: no such file: " + raceways : PitsJob.problem(track, path);
		if (problem == null && settings.barriers != null && !features.isFile())
			problem = "barriers: no such file: " + features;
		if (problem != null)
		{
			messages.add("the pits aren't " + (track.getVariableBorderWidth() ? "fitted: " : "added: ") + problem.replace('\n', ' '));
			return false;
		}
		out.println("Pits: from " + raceways.getName() + (features.isFile() ? " and " + features.getName() : "") + "...");
		OsmPits.Proposal p;
		try
		{
			p = PitsJob.find(track, raceways, features);
		}
		catch (IOException e)
		{
			messages.add("the pits aren't " + (track.getVariableBorderWidth() ? "fitted" : "added") + ": the downloads can't be read: " + e.getMessage());
			return false;
		}
		String status = PitsJob.status(raceways, features);
		String racewaysName = settings.raceways != null ? settings.raceways : SourceFolder.NAME + "/" + RacewayImport.RACEWAYS_SAVED;
		String barriersName = !features.isFile() ? null : settings.barriers != null ? settings.barriers : SourceFolder.NAME + "/" + FeaturesImport.SAVED;
		// without the borders Fit the Lane needs (another game, or CSR without its
		// experimental mode): the pit generator
		if (!track.getVariableBorderWidth())
			return addPits(settings, track, p, status, racewaysName, raceways, barriersName, features, path, name, out, messages);
		String unusable = PitsJob.unusable(p), fitted, parameters;
		Reports.Found before = null;
		// what Check found after each stage of the fit
		Reports.Stages stages = null;
		if (unusable != null)
		{
			messages.add("the pits aren't fitted: " + unusable);
			fitted = "Fit the Lane wasn't run: what OpenStreetMap has can't be used.";
			parameters = pitsSection(p, settings, false, racewaysName, raceways, barriersName, features);
		}
		else
		{
			String leftOut = PitsJob.leftOut(p);
			if (leftOut != null)
				out.println("  " + leftOut);
			// every value the fit uses, as the dialog keeps them before it
			parameters = pitsSection(p, settings, true, racewaysName, raceways, barriersName, features);
			// as many as the section says, else as OpenStreetMap has; the same for the speed limit
			p.pits = settings.pits > 0 ? settings.pits : p.pits;
			p.speedLimit = !Double.isNaN(settings.speed) ? settings.speed : p.speedLimit;
			Reports.Found checked = Reports.found(track);
			// (on a problem the track is put back as it was: a split may have been made)
			utils.undo.UndoPitGeneration undo = new utils.undo.UndoPitGeneration(track, () -> {
			});
			String barriers = null;
			PitLaneFit.Result r;
			try
			{
				if (features.isFile())
					barriers = new String(java.nio.file.Files.readAllBytes(features.toPath()), "UTF-8");
				stages = new Reports.Stages(checked);
				r = PitLaneFit.fit(track, p, PitsJob.frame(track), barriers, stages);
			}
			catch (Exception e)
			{
				r = new PitLaneFit.Result();
				r.problem = "The pit lane couldn't be fitted: " + e;
			}
			if (r.problem != null)
			{
				undo.undo();
				stages = null;
				fitted = "Fit the Lane didn't change the track: " + r.problem;
				messages.add("the pits aren't fitted: " + r.problem);
			}
			else
			{
				before = checked;
				fitted = r.report() + (barriers == null ? "\nThere's no features' download, so no pit wall or guard rails were looked for.\n" : "");
				for (String line : fitted.trim().split("\\R"))
					out.println("  " + line);
			}
			// what OpenStreetMap has beside the track as it is now
			try
			{
				p = PitsJob.find(track, raceways, features);
			}
			catch (IOException e)
			{
				// (what it had before the fit, then)
			}
		}
		Reports.Found now = Reports.found(track);
		if (stages != null)
			stages.counted(now);
		String[] report = PitsJob.report(status, pitsValues(p), fitted, now, before != null ? Reports.changes(before, now) : null, p.report(), parameters,
			stages, PitsJob.unfinished(p, fitted, features.isFile()));
		try
		{
			out.println("Report: " + Reports.save(path, PitsJob.REPORT, name, report[1]));
		}
		catch (IOException e)
		{
			messages.add("the pits' report can't be saved: " + e.getMessage());
		}
		return before != null;
	}

	/**
	 * Adds the pits where OpenStreetMap has them, as Properties > Pits' Add Pits using
	 * lengths does (utils.geo.OsmPitInputs, utils.circuit.PitGenerator): for the games
	 * and modes without the borders Fit the Lane needs. How many pits and the speed
	 * limit are the section's, else OpenStreetMap's; the side and the lengths are
	 * OpenStreetMap's, and the surfaces and borders the pits dialog's defaults. Its
	 * report is kept in the track's reports folder as the fit's is. What can't be done
	 * is said (messages), the track left as it was.
	 *
	 * @param settings the pits' values
	 * @param track the track, as imported (and with its barriers)
	 * @param p what OpenStreetMap has for the pits
	 * @param status where they were looked for
	 * @param racewaysName the raceways' download as the section names it
	 * @param raceways the raceways' download
	 * @param barriersName the features' download as the section names it; null for none
	 * @param features the features' download
	 * @param path the track's folder
	 * @param name the track's name, for the report
	 * @param out where what's done is said
	 * @param messages where what can't be done goes
	 * @return whether the pits were added
	 */
	private static boolean addPits(PitsSettings settings, LoadedTrack track, OsmPits.Proposal p, String status, String racewaysName, File raceways,
		String barriersName, File features, String path, String name, PrintStream out, List<String> messages)
	{
		Reports.Found before = Reports.found(track);
		OsmPitInputs in = OsmPitInputs.of(track, p, settings.pits, settings.speed);
		String problem = in.problem;
		if (problem == null)
		{
			// (on a problem the track is put back as it was: a split may have been made)
			utils.undo.UndoPitGeneration undo = new utils.undo.UndoPitGeneration(track, () -> {
			});
			try
			{
				problem = in.add(track);
			}
			catch (RuntimeException e)
			{
				problem = "The pits couldn't be added: " + e;
			}
			if (problem != null)
			{
				undo.undo();
				utils.geo.PitLaneFit.reshape(track);
			}
			else
				// (the project keeps the generator's settings, for the pits dialog)
				Properties.getInstance().setPitGenerator(track.getPits().getGenerator().copy());
		}
		boolean added = problem == null;
		List<String> notDone = OsmPitInputs.unfinished(problem, features.isFile());
		String did = added ? in.report(track) : "The pits weren't added: " + problem + "\n";
		if (added)
			for (String line : (String.join("\n", in.lines()) + "\n" + did).trim().split("\\R"))
				out.println("  " + line);
		else
			messages.add("the pits aren't added: " + problem);
		// the values, for a command line to add them again with
		boolean usable = in.problem == null;
		int pits = usable ? in.driven.pitCount : settings.pits;
		CommandFile.Text section = new CommandFile.Text(PitsJob.SECTION);
		PitsJob.generatorSection(section, added, racewaysName, raceways, barriersName, features, pits, settings.pits > 0 ? "the command file"
			: !usable ? "" : p.pits > 0 ? "OpenStreetMap: the pit buildings" : "as many as fit where the lane runs beside the track",
			usable ? in.speedLimit : settings.speed, !Double.isNaN(settings.speed) ? "the command file" : Double.isNaN(p.speedLimit)
				? "OpenStreetMap doesn't say" : "OpenStreetMap: its maxspeed tag", usable ? String.join("\n", in.lines()) : "none: " + in.problem);
		Reports.Found now = Reports.found(track);
		String[] report = PitsJob.report(status, usable ? "The pits from OpenStreetMap:\n  " + String.join("\n  ", in.lines()) + "\n"
			: "The pits can't be had from OpenStreetMap: " + in.problem + "\n", did, "they were added", now, added ? Reports.changes(before, now) : null,
			p.report(), section.toString(), null, notDone);
		try
		{
			out.println("Report: " + Reports.save(path, PitsJob.REPORT, name, report[1]));
		}
		catch (IOException e)
		{
			messages.add("the pits' report can't be saved: " + e.getMessage());
		}
		return added;
	}

	/**
	 * The pits' values as the dialog shows them, OpenStreetMap's, for the report
	 * (PitsJob.values): each with where it is along the lap and where it's from.
	 *
	 * @param p what OpenStreetMap has
	 * @param leftOut rows not wanted (PitsJob.PIT_COUNT, PitsJob.SPEED_LIMIT)
	 * @return the lines, each ending with a line break
	 */
	private static String pitsValues(OsmPits.Proposal p, int... leftOut)
	{
		if (PitsJob.unusable(p) != null)
			return PitsJob.values(p, null, null, null, null, null);
		String[] found = PitsJob.found(p), origins = PitsJob.origins(p);
		// (an entry or exit that can't be used is left out, as the dialog has it)
		if (!PitsJob.entryOk(p))
			origins[PitsJob.ENTRY] = PitsJob.leftOutOrigin(p, false);
		if (!PitsJob.exitOk(p))
			origins[PitsJob.EXIT] = PitsJob.leftOutOrigin(p, true);
		return PitsJob.values(p, p.side, PitsJob.sideOrigin(), found, PitsJob.wheres(p, found), origins, leftOut);
	}

	/**
	 * Every value the fit uses, as a command file's section (PitsJob.section), as the
	 * dialog keeps it before Fit the Lane: how many pits and the speed limit, each
	 * from the command file when it gives one OpenStreetMap doesn't, else as
	 * OpenStreetMap has it.
	 *
	 * @param p what OpenStreetMap has
	 * @param settings the pits' values
	 * @param used whether the fit uses them (else it would)
	 * @param racewaysName the raceways' download as the section names it
	 * @param raceways the raceways' download
	 * @param barriersName the features' download as the section names it; null for none
	 * @param features the features' download
	 * @return the section, a line each
	 */
	private static String pitsSection(OsmPits.Proposal p, PitsSettings settings, boolean used, String racewaysName, File raceways, String barriersName,
		File features)
	{
		boolean usable = PitsJob.unusable(p) == null;
		String[] found = usable ? PitsJob.found(p) : new String[PitsJob.SPEED_LIMIT + 1], origins = usable ? PitsJob.origins(p) : null;
		int pits = settings.pits > 0 ? settings.pits : p.pits;
		double speed = !Double.isNaN(settings.speed) ? settings.speed : p.speedLimit;
		String pitsFrom = !usable ? "" : settings.pits > 0 && !Integer.toString(settings.pits).equals(found[PitsJob.PIT_COUNT]) ? "the command file"
			: origins[PitsJob.PIT_COUNT];
		String speedFrom = !usable ? "" : !Double.isNaN(settings.speed) && !PitsJob.size(settings.speed).equals(found[PitsJob.SPEED_LIMIT]) ? "the command file"
			: origins[PitsJob.SPEED_LIMIT];
		CommandFile.Text section = new CommandFile.Text(PitsJob.SECTION);
		PitsJob.section(section, used, racewaysName, raceways, barriersName, features, pits, pitsFrom, speed, speedFrom,
			pitsValues(p, PitsJob.PIT_COUNT, PitsJob.SPEED_LIMIT));
		return section.toString();
	}

	/**
	 * Gets the 2D view's background image, as the editor's Import does after the
	 * barriers (gui.BackgroundImageDialog, utils.geo.BackgroundImageJob): from the
	 * section's source (else the best there), the sources after it filling in where
	 * it has no image, or the user's own image with its world file; round the track
	 * by the section's margin (else the terrain's border margin) at its pixels (else
	 * the source's finest, unless the image would be too large); saved in the
	 * track's folder as the section says (else background.jpg). It's made the
	 * background (Properties > Image) with its record (the track's file's data
	 * sources), and its report, as the dialog's Save report writes it, is kept in
	 * the track's reports folder. What can't be done is said (messages), the track
	 * left as it is then.
	 *
	 * @param settings the image's settings
	 * @param track the track, as imported (and with its barriers)
	 * @param out where what's done is said
	 * @param messages where what can't be done goes
	 * @return whether the image was got and made the background
	 */
	private static boolean importBackgroundImage(ImageSettings settings, LoadedTrack track, PrintStream out, List<String> messages)
	{
		String problem = BackgroundImageJob.problem(track);
		if (problem != null)
		{
			messages.add("the background image isn't got: " + problem.replace('\n', ' '));
			return false;
		}
		BackgroundImageJob job = new BackgroundImageJob(track);
		Imagery.Source source = settings.own ? null : settings.source != null ? settings.source : Imagery.best(job.lat0, job.lon0);
		if (source != null && !source.covers(job.lat0, job.lon0))
		{
			messages.add("the background image isn't got: " + source.name + " doesn't cover this track (choose another source)");
			return false;
		}
		double margin = !Double.isNaN(settings.margin) ? settings.margin : BackgroundImageJob.terrainMargin(track);
		double res = !Double.isNaN(settings.pixels) ? settings.pixels : job.resolution(source, margin);
		String fileName = BackgroundImageJob.saveAs(settings.saveAs != null ? settings.saveAs : BackgroundImageJob.fileName(source));
		File ownFile = settings.own ? new File(settings.ownImage) : null;
		Imagery.Projection projection = null;
		if (ownFile != null)
		{
			if (Imagery.worldFileFor(ownFile) == null)
			{
				messages.add("the background image isn't got: " + ownFile.getName()
					+ " has no world file (name.pgw, name.jgw or name.wld) to say where it is (the editor's Get image can place it by matching points)");
				return false;
			}
			projection = job.projection(settings.coordinates, ownFile);
			if (projection == null)
			{
				messages.add("the background image isn't got: " + ownFile.getName() + "'s .prj isn't one the editor knows: give its own image coordinates");
				return false;
			}
		}
		String coordinates = BackgroundImageJob.PROJECTIONS.get(settings.coordinates);
		BackgroundImageJob.Run run = job.new Run(source, ownFile, projection, coordinates, margin, res, fileName);
		if (run.width > 2 * BackgroundImageJob.MAX_PIXELS || run.height > 2 * BackgroundImageJob.MAX_PIXELS)
		{
			messages.add(String.format(Locale.US, "the background image isn't got: %d by %d pixels is too large: make the pixels larger", run.width, run.height));
			return false;
		}
		CommandFile.Text section = new CommandFile.Text(BackgroundImageJob.SECTION);
		job.section(section, source, settings.ownImage, coordinates, margin, res, fileName);
		run.parameters = section.toString();
		out.println(String.format(Locale.US, "Background image: %s, %d by %d pixels of %s m (the track and %s m around it)...",
			source == null ? "your image " + ownFile.getName() : "asking " + source.name, run.width, run.height, plain(res), plain(margin)));
		boolean got = false;
		try
		{
			run.make(new BackgroundImageJob.Watch()
			{
				@Override
				public void stage(String stage)
				{
				}

				@Override
				public void source(String from)
				{
					out.println("  asking " + from + "...");
				}

				@Override
				public void done(int count, int of)
				{
				}

				@Override
				public void received(long bytes, int attempt, String from)
				{
				}

				@Override
				public boolean stopped()
				{
					return false;
				}
			});
			BackgroundImageJob.apply(track, fileName, run.left, run.top, res);
			run.keepRecord();
			run.result = run.saved();
			run.image = run.imageReport();
			out.println("  " + run.result);
			got = true;
		}
		catch (IOException e)
		{
			String why = e.getMessage() == null ? e.toString() : e.getMessage();
			run.result = "Can't get the image: " + why;
			run.failed = true;
			messages.add("the background image can't be got: " + why);
		}
		try
		{
			out.println("Report: " + Reports.save(Properties.getInstance().getPath(), BackgroundImageJob.SECTION, job.reportName(),
				run.report(Reports.messages(track)).text));
		}
		catch (IOException e)
		{
			messages.add("the background image's report can't be saved: " + e.getMessage());
		}
		return got;
	}

	/**
	 * Makes the terrain's elevation map, as the editor's Import does after the
	 * barriers (gui.ElevationMapDialog, utils.geo.ElevationMapJob): over the track and
	 * the terrain's border margin, from the section's source (else the project's
	 * elevation source, else the best there), the ground flat under the buildings as
	 * the section says (else when there are some); the map's file, minimum and
	 * maximum altitude set on the track, with the lines along the buildings (as the
	 * editor sets them); then the map's report, as the dialog's Save report writes
	 * it, in the track's reports folder. What can't be done is said (messages), the
	 * track left as it is then.
	 *
	 * @param settings the map's settings
	 * @param track the track, as imported (and with its barriers)
	 * @param out where what's done is said
	 * @param messages where what can't be done goes
	 */
	private static void importElevationMap(MapSettings settings, LoadedTrack track, PrintStream out, List<String> messages)
	{
		TerrainGeneration terrain = track.getTerrainGeneration();
		ElevationMapJob job = new ElevationMapJob(track, ElevationMapJob.margin(terrain));
		if (job.problem != null)
		{
			messages.add("the elevation map isn't made: " + job.problem);
			return;
		}
		ElevationSource source = settings.source != null ? settings.source : job.chosen();
		if (!job.covers(source))
		{
			messages.add("the elevation map isn't made: " + source.name + " doesn't cover this track (choose another source)");
			return;
		}
		boolean flatten = settings.buildings != null ? settings.buildings : job.buildingsFile != null;
		if (flatten && job.buildingsFile == null)
			messages.add("buildings = yes, but there are none downloaded (" + FeaturesImport.SAVED + "): the elevation map's ground isn't flat under any");
		ElevationMapJob.Run run = job.new Run(source, flatten);
		CommandFile.Text section = new CommandFile.Text(ElevationMapJob.SECTION);
		job.section(section, run.source, run.flatten);
		run.parameters = section.toString();
		out.println("Elevation map: getting the ground's heights from " + source.name + ", " + job.areaText(source) + "...");
		try
		{
			run.make(ElevationMapJob.terrainBorder(track), (count, of) -> true);
			terrain.setElevationMap(run.file.getName());
			terrain.setMinimumAltitude(run.result.minimum);
			terrain.setMaximumAltitude(run.result.maximum);
			// the lines along the buildings go with the map that's flat under them
			List<ObjShapeRelief> lines = run.buildingLines();
			if (!lines.isEmpty() || !track.getReliefs().getBuildingReliefs().isEmpty())
				track.getReliefs().setBuildingReliefs(lines);
			run.outcome = run.saved();
			out.println("  " + run.outcome);
		}
		catch (IOException e)
		{
			String why = e.getMessage() == null ? e.toString() : e.getMessage();
			run.stop("Can't make the elevation map: " + why, false);
			messages.add("the elevation map can't be made: " + why);
		}
		try
		{
			out.println("Report: " + Reports.save(Properties.getInstance().getPath(), ElevationMapJob.SECTION, job.reportName(),
				run.report(Reports.messages(track)).text));
		}
		catch (IOException e)
		{
			messages.add("the elevation map's report can't be saved: " + e.getMessage());
		}
	}

	/**
	 * Adds the barriers and the features around the track, as the editor's Import
	 * does after the track's (gui.OsmFeaturesDialog, utils.geo.FeaturesImport): the
	 * download kept in the project's folder (the section's barriers), else downloaded;
	 * the track fitted again with its segments ending where the barriers, kerbs and
	 * run-offs end (unless fit again = no); the ground's heights along the barriers
	 * (side heights) and Apply; then the options kept in the project, and the
	 * features' report, as the dialog's Save report writes it, in the track's reports
	 * folder. What can't be done is said (messages), the track left as it is then.
	 *
	 * @param s the import's settings
	 * @param fs the features' settings
	 * @param track the track, as just imported
	 * @param imp the import, for fitting the track again
	 * @param result the import's fit
	 * @param out where what's done goes
	 * @param messages gets what can't be done
	 * @return the fit the track is built from now: the one fitted again, or result
	 */
	private static TrackFitter.Result importFeatures(Settings s, FeaturesSettings fs, LoadedTrack track, RacewayImport imp, TrackFitter.Result result,
		PrintStream out, List<String> messages)
	{
		NewProject project = s.project;
		// (a new track's project: nothing to undo, as the editor's createNewCircuit leaves it)
		utils.undo.Undo.clear();
		CommandHost host = new CommandHost(track, fs.clearStaleRunoffs);
		FeaturesImport features = new FeaturesImport(track, host, fs.options);
		features.sourceAsked = fs.heightsSource;
		// the options as the dialog shows them for the track: its pits as they are now (none)
		FeaturesImport.View view = features.new Shown();
		// the ground's heights along the barriers, when the folder has them (the dialog reads the ones kept)
		if (fs.groundHeights != null)
			features.readKeptHeights(new File(project.path, fs.groundHeights), track.getVariableBorderWidth());
		// the barriers and the features around the track: the ones kept, else downloaded
		File saved = new File(project.path, fs.barriers);
		String read = features.readKept(saved);
		if (read != null)
		{
			out.println("Barriers: " + read.replaceFirst("\\.$", "") + " (" + saved + ")");
			// kept as the track's own, so the editor finds them
			File keep = features.keptFile();
			if (keep != null && !keep.getAbsoluteFile().equals(saved.getAbsoluteFile()))
			{
				try
				{
					SourceFolder.makeFolderOf(keep);
					java.nio.file.Files.copy(saved.toPath(), keep.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				}
				catch (IOException e)
				{
					messages.add("the barriers read from " + saved + " can't be kept in the track's " + SourceFolder.NAME + " folder: " + e.getMessage());
				}
			}
		}
		else
		{
			FeaturesImport.Download download = features.download(fs.options.buildings(), fs.options.trees());
			out.println(String.format(Locale.US, "Barriers: downloading from OpenStreetMap, within %.0f m of %.5f, %.5f...", download.area[2],
				download.area[0], download.area[1]));
			final int[] attempt = { 0 };
			try
			{
				String json = download.get((bytes, tried) -> attempt[0] = tried);
				out.println("  " + features.downloaded(download, json, attempt[0] + 1));
			}
			catch (IOException e)
			{
				features.notDownloaded(download, attempt[0] + 1, "failed: " + (e.getMessage() == null ? e.toString() : e.getMessage()));
				messages.add("the barriers can't be downloaded: " + (e.getMessage() == null ? e.toString() : e.getMessage())
					+ "; the track is as imported, without them");
				return result;
			}
		}
		// just imported: fitted again once the barriers are in, so its segments end where they end
		NewTrack.Imported built = new NewTrack.Imported(track.getTrackData(), result);
		built.settings = Properties.getInstance().getOsmImport();
		FeaturesImport.Rebuild rebuild = (breaks, starts, zipped, corners, tolerance) -> NewTrack.again(track,
			(b, z) -> imp.reimport(b, z, corners, tolerance), again -> {
				// a new track's project, as the editor makes it (createNewCircuit)
				Properties.setInstance(new Properties());
				Properties.getInstance().setPath(project.path);
				utils.undo.Undo.clear();
				track.setTrackData(new TrackData());
				NewTrack.make(track, project, NewTrack.importedSegments(again), again);
			}, host::refresh, built, breaks, starts, zipped, corners, tolerance);
		features.refit = rebuild;
		features.rebuild = fs.fitAgain ? rebuild : null;
		features.match();
		for (String fit : features.fits)
			out.println("Fitted again: " + fit);
		if (!features.canApply())
		{
			messages.add("the barriers have nothing to change: no side has a barrier beside it for most of a segment"
				+ " (Apply is greyed out then); the track is as imported");
			features.keepOptions();
			return built.result;
		}
		// Apply: the plan borders with no run-off beside them as the section says, then
		// with side heights the ground's heights along the barriers first
		features.askStaleRunoffs();
		boolean withHeights = fs.options.heights();
		if (withHeights)
		{
			FeaturesImport.HeightsJob job = features.heightsJob();
			if (!job.covered)
			{
				out.println("Side heights: downloading the ground's heights along " + job.near.size() + " barriers from " + job.source.name + "...");
				try
				{
					out.println("  " + features.heightsDownloaded(job, job.download((count, of) -> true)));
				}
				catch (IOException e)
				{
					String why = e.getMessage() == null ? e.toString() : e.getMessage();
					features.heightsNotDownloaded(job, "failed: " + why);
					messages.add("the ground's heights along the barriers can't be downloaded: " + why + "; the barriers aren't added (the track is as imported)");
					features.keepOptions();
					return built.result;
				}
			}
		}
		features.checkBefore();
		features.apply(withHeights);
		if (host.failed != null)
			messages.add(host.failed.replace('\n', ' '));
		// the options kept in the project, as the dialog keeps them when it closes
		features.keepOptions();
		if (host.applied != null)
		{
			// (what it did, a line each: - for the report's bullet, which a console may not show)
			for (String line : host.applied.split("\\R"))
				if (!line.isEmpty())
					out.println("  " + line.replaceFirst("^\u2022 ", "- "));
			CommandFile.Text section = new CommandFile.Text(FeaturesImport.SECTION);
			features.section(section, view, host.withHeights);
			FeaturesImport.Report report = features.report(host.applied, host.withHeights, features.settings(view), section.toString(), view);
			try
			{
				out.println("Report: " + Reports.save(project.path, "OSM features import", features.reportName(), report.text));
			}
			catch (IOException e)
			{
				messages.add("the barriers' report can't be saved: " + e.getMessage());
			}
		}
		return built.result;
	}

	/** What the barriers' import needs from where it runs, without a window (importFeatures). */
	private static final class CommandHost implements FeaturesImport.Host
	{
		/** the track */
		private final LoadedTrack	track;
		/** whether the plan borders with no run-off beside them are cleared (the section's answer) */
		private final boolean		clearStaleRunoffs;
		/** what Apply did, or null before it's done */
		String						applied;
		/** whether the sides' heights are the ground's at the barriers */
		boolean						withHeights;
		/** why Apply failed, or null */
		String						failed;

		/**
		 * Where the import runs: nowhere it shows anything.
		 *
		 * @param track the track
		 * @param clearStaleRunoffs whether the plan borders with no run-off beside them are cleared
		 */
		CommandHost(LoadedTrack track, boolean clearStaleRunoffs)
		{
			this.track = track;
			this.clearStaleRunoffs = clearStaleRunoffs;
		}

		@Override
		public void refresh()
		{
			try
			{
				NewTrack.shapes(track);
			}
			catch (Exception e)
			{
				throw new IllegalStateException("a segment's shape can't be worked out: " + e, e);
			}
		}

		@Override
		public void progress(String text)
		{
			// (no status line)
		}

		@Override
		public <T> T during(String text, java.util.function.Supplier<T> work)
		{
			return work.get();
		}

		@Override
		public void modified()
		{
			// (the project is written after)
		}

		@Override
		public void invisibleMatched()
		{
			// (no view)
		}

		@Override
		public void busy(boolean busy)
		{
			// (no cursor)
		}

		@Override
		public Boolean clearStaleRunoffs(List<String> names)
		{
			return clearStaleRunoffs;
		}

		@Override
		public utils.undo.UndoInterface deletePits()
		{
			// a track just imported has no pits
			return null;
		}

		@Override
		public void report(String message, boolean withHeights)
		{
			applied = message;
			this.withHeights = withHeights;
		}

		@Override
		public void failed(String message)
		{
			failed = message;
		}
	}

	/**
	 * The section the import used, as the dialog's report has it (its names in the
	 * dialog's order, OsmImportDialog.importParameters): every value as it was used,
	 * the ones not given as they were worked out (the start found, the source chosen,
	 * the heights' tolerance the data suggests), so the report's section imports the
	 * track again, the same way.
	 *
	 * @param s the settings
	 * @param imp the import, done
	 * @param layout the layout the lap is made of, null for the main circuit
	 * @param options the fit's options, as used
	 * @param source the elevation source, null for none
	 * @param spacing how far apart the heights were sampled along each edge, m
	 * @param name the track's name
	 * @return the section, each line ending with a line break
	 */
	private static String section(Settings s, RacewayImport imp, Raceways.Layout layout, TrackFitter.Options options, ElevationSource source, double spacing,
		String name)
	{
		boolean variable = s.csrExperimental && s.game == GameType.CARS_SPORTS_RACING;
		StringBuilder b = new StringBuilder("[" + SECTION + "]\n");
		java.util.function.BiConsumer<String, Object> line = (k, v) -> b.append(k).append(" = ").append(v).append('\n');
		java.util.function.Consumer<String> comment = c -> b.append("# ").append(c).append('\n');
		comment.accept("the values this import used: a command-line import runs it again with them");
		line.accept("game", gameName(s.game));
		line.accept("csr experimental", yesNo(s.csrExperimental));
		comment.accept("the new project (the folder: its tracks folder's category folder and its own name)");
		line.accept("track name", oneLine(name));
		line.accept("project name", oneLine(s.project.name));
		line.accept("project category", oneLine(s.project.category));
		line.accept("project subcategory", s.project.subcategory != null ? oneLine(s.project.subcategory) : "none");
		line.accept("project version", s.project.version);
		line.accept("project folder", oneLine(s.project.path));
		line.accept("project author", oneLine(s.project.author));
		line.accept("project email", oneLine(s.project.email));
		line.accept("project copyright", oneLine(s.project.copyright));
		line.accept("project description", oneLine(s.project.description));
		line.accept("raceways", s.raceways);
		String osm = imp.osmTimestamp();
		if (osm != null)
			comment.accept("OpenStreetMap's data as of " + osm);
		line.accept("center", s.center == null ? "" : exact(s.center[0]) + ", " + exact(s.center[1]));
		line.accept("radius", exact(s.radius / 1000));
		comment.accept("km");
		line.accept("leave out", s.leaveOut);
		line.accept("layout", layout != null ? layout.id + "" : "main circuit");
		if (layout != null)
			comment.accept(layout + " (relation " + layout.id + ")");
		double[] at = imp.loop.latLon(imp.loop.x[imp.loopStart], imp.loop.y[imp.loopStart]);
		line.accept("start", String.format(Locale.US, "%.7f, %.7f", at[0], at[1]));
		StringBuilder straights = new StringBuilder();
		for (double[] m : imp.marks)
			straights.append(straights.length() == 0 ? "" : "; ").append(exact(m[0]) + ", " + exact(m[1]) + ", " + exact(m[2]) + ", " + exact(m[3]));
		line.accept("straights", straights.length() == 0 ? "none" : straights.toString());
		comment.accept("each marked straight's ends: latitude, longitude, latitude, longitude; \"; \" between straights");
		line.accept("elevation source", source == null ? "none" : source.id);
		if (source != null)
			comment.accept(source.name + (imp.heightsSource == null || source.name.equals(imp.heightsSource) ? "" : "; the heights came from " + imp.heightsSource));
		line.accept("elevation spacing", exact(spacing));
		comment.accept("m along each edge");
		line.accept("banking", yesNo(imp.heights != null && !imp.bankingLevel));
		line.accept("width", exact(s.width));
		line.accept("straighten", exact(s.straighten));
		if (variable)
			line.accept("width blend", exact(s.widthBlend));
		line.accept("round tight corners", yesNo(s.round));
		if (!variable)
		{
			line.accept("tight turn blend", exact(s.project.tightTurnBlend));
			comment.accept(TIGHT_TURN_BLEND_COMMENT);
		}
		line.accept("spline tolerance", exact(s.spline));
		line.accept("kerb segment ends", yesNo(s.kerbEnds));
		line.accept("sample spacing", exact(options.sampleSpacing));
		line.accept("track step", exact(options.trackStep));
		if (variable)
			line.accept("width smoothing", exact(options.widthSmoothing));
		line.accept("heights within", exact(options.heightSpline));
		line.accept("heading tolerance", exact(options.headingTolerance));
		if (variable)
			line.accept("width tolerance", exact(options.widthTolerance));
		line.accept("spirals", yesNo(options.spirals));
		line.accept("spiral tolerance", exact(options.spiralTolerance));
		line.accept("border margin", exact(Double.isNaN(s.borderMargin) ? TerrainGeneration.DEFAULT_BORDER_MARGIN : s.borderMargin));
		comment.accept(BORDER_MARGIN_COMMENT);
		line.accept("then barriers", yesNo(s.barriers));
		line.accept("then pits", yesNo(s.pits));
		line.accept("then background image", yesNo(s.backgroundImage));
		line.accept("then elevation map", yesNo(s.elevationMap));
		if (s.exportAll)
			line.accept("then export all", "yes");
		comment.accept("lengths in m, the heading tolerance in rad");
		line.accept("fit smoothing", exact(options.smoothing));
		line.accept("fit height smoothing", exact(options.heightSmoothing));
		line.accept("fit height tolerance", exact(options.heightTolerance));
		line.accept("fit fold offset", yesNo(options.foldOffset));
		line.accept("fit straight radius", exact(options.straightRadius));
		line.accept("fit default half width", exact(options.defaultHalfWidth));
		line.accept("fit turn freedom", exact(options.turnFreedom));
		line.accept("fit snap distance", exact(options.snapDistance));
		if (variable)
		{
			line.accept("fit zipped corners", options.zippedCorners.name().toLowerCase(Locale.ROOT).replace('_', ' '));
			line.accept("fit zipped tolerance", exact(options.zippedTolerance));
		}
		line.accept("fit height inset", exact(options.heightInset));
		return b.toString();
	}

	/** the comment after the tight turn blend, in both sections that have it */
	public static final String	TIGHT_TURN_BLEND_COMMENT	= "m each side of a tight turn: where the side inside it stops short of the curve's center, the barrier goes back out over that far (0 for a step)";
	/** what the sections' border margin line is, in a comment (section, gui.OsmImportDialog.importParameters) */
	public static final String	BORDER_MARGIN_COMMENT	= "m around the track: the terrain's Border Margin (Properties > Terrain), trackgen's default when the track has none";

	/**
	 * A yes or no value, as the file has it.
	 *
	 * @param v the value
	 * @return yes or no
	 */
	private static String yesNo(boolean v)
	{
		return v ? "yes" : "no";
	}

	/**
	 * A number as the section has it: all of it, so it's read back the same.
	 *
	 * @param v the number
	 * @return its shortest decimal, without a trailing .0
	 */
	private static String exact(double v)
	{
		return java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString();
	}

	/**
	 * Text on one line, as a value has it.
	 *
	 * @param text the text, maybe null
	 * @return it with its line breaks made spaces and its ends trimmed; empty for null
	 */
	private static String oneLine(String text)
	{
		return text == null ? "" : text.replaceAll("\\R+", " ").trim();
	}

	/**
	 * What's wrong with the values' names: each that isn't one of the names known,
	 * and each that's there again.
	 *
	 * @param values the section's values
	 * @param known the names the section's values may have
	 * @return a line each, its line in the file first ("12: ..."), in the file's
	 *         order; none when they're all right
	 */
	static List<String> names(List<CommandFile.Value> values, List<String> known)
	{
		List<String> problems = new ArrayList<String>();
		Map<String, Integer> first = new HashMap<String, Integer>();
		for (CommandFile.Value v : values)
		{
			if (!known.contains(v.name))
				problems.add(v.line + ": unknown name: " + v.name);
			else if (first.containsKey(v.name))
				problems.add(v.line + ": " + v.name + " is there already, on line " + first.get(v.name));
			else
				first.put(v.name, v.line);
		}
		return problems;
	}

	/**
	 * A list as --help has it: comma separated, two spaces in, its lines at most 80
	 * characters.
	 *
	 * @param items the list's items
	 * @param n the line separator
	 * @return the list's lines, each ending with n
	 */
	private static String wrapped(List<String> items, String n)
	{
		StringBuilder b = new StringBuilder(), line = new StringBuilder("  ");
		for (int i = 0; i < items.size(); i++)
		{
			String item = items.get(i) + (i + 1 < items.size() ? "," : "");
			if (line.length() > 2 && line.length() + 1 + item.length() > 80)
			{
				b.append(line).append(n);
				line.setLength(2);
			}
			line.append(line.length() > 2 ? " " : "").append(item);
		}
		return b.append(line).append(n).toString();
	}

	/**
	 * Says what's wrong with the arguments, and where --help is.
	 *
	 * @param command how it was run
	 * @param err where it goes
	 * @param problem what's wrong
	 * @return FAILED
	 */
	private static int usage(String command, PrintStream err, String problem)
	{
		err.println(problem);
		err.println("Try " + command + " --help for the options.");
		return FAILED;
	}

	/** the editor's preferences (gui.EditorFrame's, by its package), where it saves the DGT account */
	static final String	EDITOR_PREFERENCES	= "/gui";

	/**
	 * The free DGT account Portugal's LIDAR terrain needs (Dgt.login), for the
	 * command: the one saved on this computer when there is one (the editor's sign-in
	 * saves it when asked, utils.SavedLogin), else asked for on the terminal, the
	 * password unseen as it's typed, with the choice to save it the same way once the
	 * DGT accepts it. Without a terminal to ask on (the input or output redirected, or
	 * Git Bash's own window, where Java has none) only a saved account will do: it
	 * says how to get one. Dgt keeps the account in memory for the rest of the run,
	 * and it's written nowhere else.
	 */
	static final class DgtLogin implements Dgt.Login
	{
		/** where it asks: the terminal the command runs in (see terminal) */
		interface Terminal
		{
			/**
			 * Asks for a line.
			 *
			 * @param prompt what's asked
			 * @return the line typed, or null at the input's end
			 */
			String readLine(String prompt);

			/**
			 * Asks for a password, unseen as it's typed.
			 *
			 * @param prompt what's asked
			 * @return the password typed; null at the input's end
			 */
			char[] readPassword(String prompt);
		}

		/** where it says what it does */
		private final PrintStream	out;
		/** where it asks, or null for nowhere */
		private final Terminal		terminal;
		/** the preferences' node the account's saved in (EDITOR_PREFERENCES) */
		private final String		node;
		/** whether to save the account being signed in with once the DGT accepts it */
		private volatile boolean	save;
		/** whether the account being signed in with is the saved one */
		private volatile boolean	usingSaved;

		/**
		 * A sign-in for the command.
		 *
		 * @param out where it says what it does
		 * @param terminal where it asks, or null for nowhere (terminal())
		 * @param node the preferences' node the account's saved in: EDITOR_PREFERENCES
		 */
		DgtLogin(PrintStream out, Terminal terminal, String node)
		{
			this.out = out;
			this.terminal = terminal;
			this.node = node;
		}

		@Override
		public String[] ask(String problem)
		{
			save = false;
			if (problem != null)
				out.println("  DGT: " + problem + (usingSaved ? " (the account saved on this computer)" : ""));
			boolean wasSaved = usingSaved;
			usingSaved = false;
			SavedLogin saved = saved(false);
			if (problem == null && saved != null && saved.saved())
			{
				String[] account = saved.load();
				if (account != null)
				{
					out.println("  DGT: signing in as " + account[0] + " (the account saved on this computer)");
					usingSaved = true;
					return account;
				}
				out.println("  DGT: the account saved on this computer (" + saved.email() + ") can't be read");
			}
			if (terminal == null)
			{
				out.println("  DGT: "
					+ (wasSaved ? "no terminal to ask for another account on" : "no account is saved on this computer, and there's no terminal to ask for one on")
					+ ". Sign in once in the editor (an import with the DGT's terrain) and let it save the password, or run this where it can ask: "
					+ (windows() ? "in cmd, PowerShell or Windows Terminal (in Git Bash, through winpty: winpty java ...)" : "in a terminal, its input and output not redirected")
					+ ".");
				return null;
			}
			out.println("  DGT: Portugal's 0.5 m LIDAR terrain comes from the DGT data centre, which needs a free account: make one at " + Dgt.REGISTER
				+ " and confirm its e-mail. The password is sent only to the DGT's sign-in page, and kept only while this runs unless you save it.");
			out.flush();
			String known = Dgt.email() != null ? Dgt.email() : saved != null ? saved.email() : null;
			String email = terminal.readLine("  DGT e-mail" + (known != null ? " [" + known + "]" : "") + ": ");
			if (email == null)
				return null;
			email = email.trim();
			if (email.isEmpty() && known != null)
				email = known;
			if (email.isEmpty())
				return null;
			char[] typed = terminal.readPassword("  DGT password: ");
			if (typed == null || typed.length == 0)
				return null;
			String password = new String(typed);
			java.util.Arrays.fill(typed, ' ');
			if (SavedLogin.available())
			{
				String answer = terminal.readLine("  Save the e-mail and password on this computer, so you aren't asked again (the password "
					+ SavedLogin.where() + ", once the DGT accepts it)? [y/N]: ");
				save = answer != null && answer.trim().toLowerCase(Locale.ROOT).startsWith("y");
			}
			return new String[] { email, password };
		}

		@Override
		public void accepted(String email, String password)
		{
			if (!save)
				return;
			save = false;
			SavedLogin saved = saved(true);
			if (saved != null && saved.save(email, password))
				out.println("  DGT: the account is saved on this computer");
			else
				out.println("  DGT: the account couldn't be saved on this computer: you'll be asked for it again next time");
		}

		@Override
		public boolean hasSaved()
		{
			SavedLogin saved = saved(false);
			return saved != null && saved.saved();
		}

		/**
		 * The account saved on this computer, in the preferences' node.
		 *
		 * @param make whether to make the node when it isn't there (to save in it)
		 * @return the saved account, null when the node isn't there (looked up without
		 *         making it, as on a CI computer) or can't be read
		 */
		private SavedLogin saved(boolean make)
		{
			return savedLogin(node, Dgt.SAVED_AS, make);
		}

		/**
		 * Whether this is Windows, where Git Bash's own window is no terminal to Java.
		 *
		 * @return whether it is
		 */
		static boolean windows()
		{
			return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
		}

		/**
		 * The terminal the command runs in, to ask on.
		 *
		 * @return it, or null when there's none: the input or output redirected, or a
		 *         window Java can't ask in (Git Bash's own)
		 */
		static Terminal terminal()
		{
			final java.io.Console console = System.console();
			if (console == null)
				return null;
			// (from Java 22 there's a console when there's no terminal too: a password typed into it would show)
			try
			{
				if (Boolean.FALSE.equals(java.io.Console.class.getMethod("isTerminal").invoke(console)))
					return null;
			}
			catch (ReflectiveOperationException e)
			{
				// (before Java 22 a console is a terminal)
			}
			return new Terminal()
			{
				@Override
				public String readLine(String prompt)
				{
					return console.readLine("%s", prompt);
				}

				@Override
				public char[] readPassword(String prompt)
				{
					return console.readPassword("%s", prompt);
				}
			};
		}
	}

	/**
	 * What's saved on this computer for a service (the DGT's account, an image
	 * source's key), in the preferences' node.
	 *
	 * @param node the node: EDITOR_PREFERENCES
	 * @param service what it's saved as (Dgt.SAVED_AS, Imagery.Key.savedAs)
	 * @param make whether to make the node when it isn't there (to save in it)
	 * @return what's saved, null when the node isn't there (looked up without making
	 *         it, as on a CI computer) or can't be read
	 */
	static SavedLogin savedLogin(String node, String service, boolean make)
	{
		try
		{
			java.util.prefs.Preferences root = java.util.prefs.Preferences.userRoot();
			return make || root.nodeExists(node) ? new SavedLogin(root.node(node), service) : null;
		}
		catch (java.util.prefs.BackingStoreException | SecurityException | IllegalStateException e)
		{
			return null;
		}
	}

	/**
	 * The free key an image source needs (Imagery.Key.asker: Finland's NLS's), for
	 * the command: the one saved on this computer when there is one (the editor saves
	 * it when asked, utils.SavedLogin), else asked for on the terminal, unseen as it's
	 * typed, with the choice to save it the same way once the service accepts it.
	 * Without a terminal to ask on (see DgtLogin) only a saved key will do: it says
	 * how to get one. Imagery keeps the key in memory for the rest of the run, and
	 * it's written nowhere else.
	 */
	static final class KeyLogin implements Imagery.Key.Asker
	{
		/** where it says what it does */
		private final PrintStream			out;
		/** where it asks, or null for nowhere */
		private final DgtLogin.Terminal		terminal;
		/** the preferences' node keys are saved in (EDITOR_PREFERENCES) */
		private final String				node;
		/** the keys (by what they're saved as) to save once their service accepts them */
		private final java.util.Set<String>	save		= java.util.concurrent.ConcurrentHashMap.newKeySet();
		/** the keys (by what they're saved as) being tried that are the saved ones */
		private final java.util.Set<String>	usingSaved	= java.util.concurrent.ConcurrentHashMap.newKeySet();

		/**
		 * The keys' asker for the command.
		 *
		 * @param out where it says what it does
		 * @param terminal where it asks, or null for nowhere (DgtLogin.terminal())
		 * @param node the preferences' node keys are saved in: EDITOR_PREFERENCES
		 */
		KeyLogin(PrintStream out, DgtLogin.Terminal terminal, String node)
		{
			this.out = out;
			this.terminal = terminal;
			this.node = node;
		}

		@Override
		public String ask(Imagery.Key key, String problem)
		{
			save.remove(key.savedAs);
			boolean wasSaved = usingSaved.remove(key.savedAs);
			if (problem != null)
				out.println("  " + key.service + ": " + problem + (wasSaved ? " (the key saved on this computer)" : ""));
			SavedLogin saved = savedLogin(node, key.savedAs, false);
			if (problem == null && saved != null && saved.saved())
			{
				String[] account = saved.load();
				if (account != null)
				{
					out.println("  " + key.service + ": using the key saved on this computer");
					usingSaved.add(key.savedAs);
					return account[1];
				}
				out.println("  " + key.service + ": the key saved on this computer can't be read");
			}
			if (terminal == null)
			{
				out.println("  " + key.service + ": "
					+ (wasSaved ? "no terminal to ask for another key on" : "no key is saved on this computer, and there's no terminal to ask for one on")
					+ ". Give it once in the editor (getting a background image from it) and let it save the key, or run this where it can ask: "
					+ (DgtLogin.windows() ? "in cmd, PowerShell or Windows Terminal (in Git Bash, through winpty: winpty java ...)"
						: "in a terminal, its input and output not redirected")
					+ ".");
				return null;
			}
			out.println("  " + key.service + ": its images need a free key: make one at " + key.register
				+ ". The key is sent only to its own address, and kept only while this runs unless you save it.");
			out.flush();
			char[] typed = terminal.readPassword("  " + key.service + " key: ");
			if (typed == null)
				return null;
			String value = new String(typed).trim();
			Arrays.fill(typed, ' ');
			if (value.isEmpty())
				return null;
			if (SavedLogin.available())
			{
				String answer = terminal.readLine("  Save the key on this computer, so you aren't asked again (" + SavedLogin.where()
					+ ", once it's accepted)? [y/N]: ");
				if (answer != null && answer.trim().toLowerCase(Locale.ROOT).startsWith("y"))
					save.add(key.savedAs);
			}
			return value;
		}

		@Override
		public void accepted(Imagery.Key key, String value)
		{
			if (!save.remove(key.savedAs))
				return;
			SavedLogin saved = savedLogin(node, key.savedAs, true);
			if (saved != null && saved.save(Imagery.Key.SAVED_ACCOUNT, value))
				out.println("  " + key.service + ": the key is saved on this computer");
			else
				out.println("  " + key.service + ": the key couldn't be saved on this computer: you'll be asked for it again next time");
		}

		/**
		 * Whether a key is saved on this computer.
		 *
		 * @param key the service's key
		 * @return whether one is
		 */
		boolean hasSaved(Imagery.Key key)
		{
			SavedLogin saved = savedLogin(node, key.savedAs, false);
			return saved != null && saved.saved();
		}
	}

	/**
	 * The export's names, for the two commands' help.
	 *
	 * @param n the line separator
	 * @return the lines
	 */
	private static String exportNames(String n)
	{
		return "The export's names (each once at most):" + n
			+ wrapped(TrackExport.NAMES, n)
			+ "type is ac (trackgen's) or acc (made with accc; Speed Dreams' by its trackgen," + n
			+ "unless the editor's Preferences say accc): ac when it isn't given. raceline =" + n
			+ "yes adds an .acc track's raceline layer. start bridge = no has trackgen leave" + n
			+ "the start bridge out (not TORCS'); as the project says when not given. A track" + n
			+ "without an elevation map, which could have one, is only exported with without" + n
			+ "elevation map = yes. bin folder is where trackgen and accc are: when not given" + n
			+ "the one set in the editor's Preferences, else the PATH. time limit is how many" + n
			+ "minutes each of the programs may take, 0 (none) when not given." + n;
	}

	/**
	 * The export command's help.
	 *
	 * @param command how it was run
	 * @return the --help text
	 */
	private static String exportHelp(String command)
	{
		String n = System.lineSeparator();
		return "Usage: " + command + " [options] file" + n
			+ n
			+ "Makes a track's 3D files without opening the editor, as its Export, All does:" + n
			+ "it runs the game's trackgen, and accc for an .acc track. The file is the import" + n
			+ "command's: the track is the one in the project folder its [osm track import]" + n
			+ "section says, as it is now (nothing is imported, and then export all doesn't" + n
			+ "matter), for the game it says; the options are its [export all] section's. The" + n
			+ "track's file is left as it is, but for the 3D file's name in it (3d description)" + n
			+ "when that's of the other type. Its report is saved in the reports folder." + n
			+ n
			+ exportNames(n)
			+ n
			+ "Options:" + n
			+ "  --                   what follows is the file, even if it starts with -" + n
			+ "  -h, --help           show this help" + n
			+ "  --version            show the editor's version" + n
			+ n
			+ "Exit codes:" + n
			+ "  0  the track is exported" + n
			+ "  1  it is, with something to say: errors trackgen or accc went on after" + n
			+ "  2  it isn't: a bad option or file, no track there, no trackgen, or it failed" + n;
	}

	/**
	 * The help, as --help shows it.
	 *
	 * @param command how it was run
	 * @return the --help text
	 */
	private static String help(String command)
	{
		String n = System.lineSeparator();
		return "Usage: " + command + " [options] file" + n
			+ n
			+ "Imports a track from OpenStreetMap without opening the editor, as the file's" + n
			+ "[osm track import] section says: the section the OpenStreetMap import's saved" + n
			+ "report ends with, under \"To run it again\"." + n
			+ n
			+ "It makes the new project the way the editor's Import does: the track file and" + n
			+ "the project file in the project folder, what was downloaded in its source" + n
			+ "folder, and the import's report (as Save report writes it, with the section it" + n
			+ "used) in its reports folder. The raceways are read from the folder when it has" + n
			+ "them (raceways, as the section says), else downloaded." + n
			+ n
			+ "With then barriers = yes (as the section has it unless it says no) it then adds" + n
			+ "the barriers and the features around the track as the editor's Import does: the" + n
			+ "track fitted again so its segments end where the barriers end, then the sides'" + n
			+ "widths, barriers, heights, curbs and surfaces, with its own report in the" + n
			+ "reports folder. Its options are the file's [osm features import] section's: the" + n
			+ "section the barriers' saved report ends with, under \"To run it again\"; the ones" + n
			+ "it leaves out (or all, with no such section) are as the dialog has them at first." + n
			+ "The barriers are read from the folder when it has them (barriers, as that" + n
			+ "section says), else downloaded." + n
			+ n
			+ "With then pits = yes (as the section has it unless it says no) it then puts the" + n
			+ "pits on after the barriers, from what OpenStreetMap has for them in the raceways" + n
			+ "and the features' downloads, with its own report in the reports folder. In CSR's" + n
			+ "experimental mode they're fitted as the editor's Import does (the pits dialog's" + n
			+ "Fit the Lane), which needs a pit lane beside the track with an outline (or the" + n
			+ "pit buildings to make one from) and an entry or exit attached to the track. In" + n
			+ "the other games, and CSR without it, they're added as Properties > Pits' Add Pits" + n
			+ "using lengths does, where OpenStreetMap has them (pits across the start line" + n
			+ "moved a little so it's a whole number of pits from the first), which needs a pit" + n
			+ "lane beside the track with both its entry and exit attached to it. Their" + n
			+ "values are the file's [osm pits import] section's: the section the pits' saved" + n
			+ "report ends with, under \"To run it again\"; the ones it leaves out (or all, with" + n
			+ "no such section) are as the dialog has them at first." + n
			+ n
			+ "With then background image = yes (as the section has it unless it says no) it" + n
			+ "then gets the 2D view's background image as the editor's Import does, saved in" + n
			+ "the project folder and set as the track's (Properties > Image), with its own" + n
			+ "report in the reports folder. Its options are the file's [background image]" + n
			+ "section's: the section the image's saved report ends with, under \"To run it" + n
			+ "again\"; the ones it leaves out (or all, with no such section) are as the" + n
			+ "dialog has them at first." + n
			+ n
			+ "With then elevation map = yes (as the section has it unless it says no) it then" + n
			+ "makes the terrain's elevation map as the editor's Import does: over the track" + n
			+ "and the terrain's border margin, saved in the project folder and set as the" + n
			+ "track's, with its own report in the reports folder. Its options are the file's" + n
			+ "[elevation map] section's: the section the map's saved report ends with, under" + n
			+ "\"To run it again\"; the ones it leaves out (or all, with no such section) are as" + n
			+ "the dialog has them at first." + n
			+ n
			+ "With then export all = yes (no when it isn't given) it then makes the track's 3D" + n
			+ "files as the editor's Export, All does, once its own files are written: it runs" + n
			+ "the game's trackgen, and accc for an .acc track, with its own report in the" + n
			+ "reports folder. Its options are the file's [export all] section's. When that" + n
			+ "fails the track is still imported. The export command does only this, to a track" + n
			+ "that's there already: --help after it shows how." + n
			+ n
			+ "Portugal's 0.5 m LIDAR terrain (DGT) needs a free account, made at" + n
			+ Dgt.REGISTER + ". It signs in with the one saved on this computer" + n
			+ "when there is one (the editor's sign-in saves it when asked, and so does this" + n
			+ "command), else asks for it on the terminal, the password unseen. Without a" + n
			+ "terminal to ask on (the input or output redirected; Git Bash's own window: run" + n
			+ "it through winpty) only a saved account will do." + n
			+ n
			+ "Finland's orthophotos (NLS) need a free key, made as" + n
			+ Imagery.NLS_KEY.register + " says. It uses the one saved on" + n
			+ "this computer when there is one (the editor saves it when asked, and so does" + n
			+ "this command), else asks for it on the terminal, unseen; without a terminal" + n
			+ "only a saved key will do." + n
			+ n
			+ "The file (UTF-8, with or without a byte order mark; CRLF or LF line ends):" + n
			+ "  [osm track import]   starts the section the import uses, up to the next" + n
			+ "                       [section]; the values in other sections, and before the" + n
			+ "                       first, are left out" + n
			+ "  [osm features import]" + n
			+ "                       starts the barriers' section, the same way" + n
			+ "  [background image]   starts the background image's section, the same way" + n
			+ "  [elevation map]      starts the elevation map's section, the same way" + n
			+ "  [osm pits import]    starts the pits' section, the same way" + n
			+ "  [export all]         starts the export's section, the same way" + n
			+ "  name = value         a value: the name is everything before the first =, the" + n
			+ "                       value everything after it (it may be empty, and may have =" + n
			+ "                       and # in it), each trimmed" + n
			+ "  # comment            a comment: # first on the line, but for spaces" + n
			+ "Blank lines are left out too. Any other line is a mistake." + n
			+ n
			+ "The names, as the OpenStreetMap import's report has them (each once at most):" + n
			+ wrapped(NAMES, n)
			+ "game (torcs, sd or csr) and project folder are needed, and center when the" + n
			+ "folder has no raceways; the rest are as the import dialog has them at first," + n
			+ "or as the data suggests. fit height smoothing, fit height tolerance and fit" + n
			+ "height inset are worked out, as the dialog does. border margin is the" + n
			+ "terrain's Border Margin (Properties > Terrain), 0 to 10000 m: how far round the" + n
			+ "track trackgen builds terrain, and the elevation map goes; none (trackgen's" + n
			+ "default, 100 m) when it isn't given." + n
			+ n
			+ "The barriers' names, as their report has them (each once at most; game and csr" + n
			+ "experimental as the track's, when they're there):" + n
			+ wrapped(FeaturesImport.NAMES, n)
			+ "CSR's experimental options (walls at the road's level, side heights, track" + n
			+ "widths, zipped corners, run-offs and the ones that go with them) are only for csr" + n
			+ "with csr experimental = yes (the side heights' and track widths' also with" + n
			+ "project version = 4), and marshal posts only for a game with objects." + n
			+ n
			+ "The background image's names, as its report has them (each once at most):" + n
			+ wrapped(BackgroundImageJob.NAMES, n)
			+ "source is an image source's name, as the dialog lists it, or own image (then" + n
			+ "own image is its file, with its world file next to it, and own image" + n
			+ "coordinates one of " + String.join(", ", BackgroundImageJob.PROJECTIONS.subList(0, 2)) + "," + n
			+ "  " + String.join(", ", BackgroundImageJob.PROJECTIONS.subList(2, BackgroundImageJob.PROJECTIONS.size())) + ";" + n
			+ "from its .prj file when not given); margin and pixels are in m (margin 0 to" + n
			+ "10000); save as is the file in the project folder. Those not given are as the" + n
			+ "dialog has them at first: the best source there, the terrain's border margin," + n
			+ "the source's finest pixels unless the image would be too large, background.jpg." + n
			+ n
			+ "The elevation map's names, as its report has them (each once at most):" + n
			+ wrapped(ElevationMapJob.NAMES, n)
			+ "source is an elevation source's id (or its name): the project's elevation" + n
			+ "source, else the best there, when it isn't given; buildings is yes or no (flat" + n
			+ "ground under the barriers' buildings), yes when there are some if not given." + n
			+ n
			+ "The pits' names, as their report has them (each once at most):" + n
			+ wrapped(PitsJob.NAMES, n)
			+ "raceways and barriers are the downloads the pits are had from, each a file's" + n
			+ "path in the project folder (or a full path): the raceways' and the features'" + n
			+ "downloads in its source folder when not given (the barriers only when it has" + n
			+ "them). pits is how many (1 or more), speed limit the pit lane's in km/h; as" + n
			+ "OpenStreetMap has them when not given, or empty. The rest (the side, the entry" + n
			+ "and exit, the pits' start and end, the lane's width for the fit) is taken from" + n
			+ "OpenStreetMap itself." + n
			+ n
			+ exportNames(n)
			+ n
			+ "Options:" + n
			+ "  --                   what follows is the file, even if it starts with -" + n
			+ "  -h, --help           show this help" + n
			+ "  --version            show the editor's version" + n
			+ n
			+ "Exit codes:" + n
			+ "  0  the track is imported" + n
			+ "  1  it is, with something to say: the fit's warnings, what isn't done here (the" + n
			+ "     barriers that can't be downloaded, or have nothing to change; pits that" + n
			+ "     can't be fitted or added; a background image or an elevation map that" + n
			+ "     can't be downloaded; an export that fails, or has errors)" + n
			+ "  2  it isn't: a bad option, no file or more than one, a file that can't be read," + n
			+ "     a line that's none of the above, no [osm track import] section, a name in" + n
			+ "     any section that's unknown or there twice, a value that isn't what its" + n
			+ "     name needs, or a step that can't be done (a download, no lap, the files)" + n;
	}
}
