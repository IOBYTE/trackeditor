package utils;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import utils.check.LoadedTrack;
import utils.check.TrackLoader;
import utils.circuit.Segment;

/**
 * Checks making a track's 3D files without a window (utils.TrackExport): the
 * commands each choice runs, the [export all] section's mistakes, and the export
 * command on a track with stand-ins for trackgen and accc, shell scripts that note
 * their arguments and do as a file beside them says (not on Windows, which can't
 * run those). The import's own export needs a download, so only its settings are
 * checked.
 */
public class ExportAllCheck
{
	private static int	bad;
	private static File	temp, bin, folder, config;

	private static void check(String what, boolean ok, Object got)
	{
		System.out.println((ok ? "ok: " : "FAILED: ") + what + (ok ? "" : ": " + got));
		if (!ok)
			bad++;
	}

	private static void same(String what, Object wanted, Object got)
	{
		check(what, wanted.equals(got), "\n  wanted " + wanted + "\n  got    " + got);
	}

	private static void write(File file, String text) throws Exception
	{
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private static String read(File file) throws Exception
	{
		return file.isFile() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : "";
	}

	/** the last run's output, errors and exit code */
	private static String	out, err;
	private static int		code;

	/** Runs the export command (or the import's) with a section. */
	private static void run(boolean exporting, String track, String export) throws Exception
	{
		write(config, "[osm track import]\ngame = csr\nproject folder = " + folder.getPath() + "\n" + track + "\n[export all]\n" + export + "\n");
		ByteArrayOutputStream o = new ByteArrayOutputStream(), e = new ByteArrayOutputStream();
		String[] args = { config.getPath() };
		code = exporting ? OsmTrackImport.runExport("export", args, new PrintStream(o, true), new PrintStream(e, true))
			: OsmTrackImport.run("import", args, new PrintStream(o, true), new PrintStream(e, true));
		out = o.toString();
		err = e.toString();
	}

	/** A stand-in program: notes its arguments, then does as the file told beside it says. */
	private static void program(String name) throws Exception
	{
		File file = new File(bin, name);
		write(file, "#!/bin/sh\necho \"$(basename \"$0\") $*\" >> '" + bin + "/ran'\n. '" + bin + "/told'\n");
		file.setExecutable(true);
	}

	/** What the stand-ins do next: shell commands, $0 the program and $* its arguments. */
	private static void told(String what) throws Exception
	{
		new File(bin, "ran").delete();
		for (File f : folder.listFiles())
			if (f.getName().startsWith("oval") && (f.getName().endsWith(".ac") || f.getName().endsWith(".acc")))
				f.delete();
		write(new File(bin, "told"), what + "\n");
	}

	private static String report()
	{
		File[] reports = new File(folder, "reports").listFiles();
		if (reports == null || reports.length == 0)
			return "";
		Arrays.sort(reports, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
		try
		{
			return read(reports[reports.length - 1]);
		}
		catch (Exception e)
		{
			return "";
		}
	}

	public static void main(String[] args) throws Exception
	{
		temp = Files.createTempDirectory("exportall").toFile().getCanonicalFile();
		try
		{
			bin = new File(temp, "bin");
			folder = new File(temp, "game/data/tracks/road/oval");
			config = new File(temp, "import.txt");
			bin.mkdirs();
			folder.mkdirs();
			File source = new File(args[0]);
			for (File f : source.getParentFile().listFiles())
				if (f.isFile())
					Files.copy(f.toPath(), new File(folder, f.getName()).toPath());
			for (String shared : new String[] { "surfaces.xml", "objects.xml" })
				write(new File(temp, "game/data/tracks/" + shared), "<?xml version=\"1.0\"?>\n<params name=\"x\" type=\"param\" mode=\"mw\"></params>\n");
			commands();
			mistakes();
			if (File.separatorChar == '\\')
				System.out.println("(the runs are left out on Windows: the stand-ins are shell scripts)");
			else
				runs();
		}
		finally
		{
			delete(temp);
		}
		System.out.println(bad == 0 ? "ExportAllCheck: all ok" : "ExportAllCheck: " + bad + " FAILED");
		System.exit(bad == 0 ? 0 : 1);
	}

	private static void delete(File f)
	{
		File[] in = f.listFiles();
		if (in != null)
			for (File g : in)
				delete(g);
		f.delete();
	}

	/** The commands, as the editor's Export, All has always run them. */
	private static void commands() throws Exception
	{
		String dir = folder.getCanonicalPath().replace(File.separatorChar, '/'), base = folder.getPath() + File.separator + "oval";
		String where = " -c road -n oval -i " + dir + " -o " + dir;
		for (GameType game : GameType.values())
		{
			LoadedTrack track = new LoadedTrack(game, null, null);
			track = TrackLoader.load(new File(folder, "oval.xml"), track, (t, m, e) -> {});
			track.getTrackData().getHeader().setCategory("road");
			String gen = game.getTrackgen() + (game == GameType.TORCS ? " -c road -n oval" : where);
			String accc = " -d3 1000 -d2 500 -d1 300 -S 300 -es";
			Properties.setInstance(new Properties());
			TrackExport e = new TrackExport();
			same(game + ": ac", Arrays.asList(gen + " -a"), lines(e, track));
			e.acc = true;
			String all = gen + " -a" + (game == GameType.TORCS ? " -q" : "");
			List<String> made = Arrays.asList(gen + " -z", all, game.getAccc() + " -g " + base + ".acc -l0 " + base + ".ac" + accc);
			same(game + ": acc", game == GameType.SPEED_DREAMS ? Arrays.asList(gen + " --acc") : made, lines(e, track));
			e.raceline = true;
			List<String> withRaceline = Arrays.asList(gen + " -z", all, gen + " -r",
				game.getAccc() + " -g " + base + ".acc -l0 " + base + ".ac -l1 " + base + "-trk-raceline.ac" + accc);
			same(game + ": acc raceline", game == GameType.SPEED_DREAMS ? Arrays.asList(gen + " -r --acc") : withRaceline, lines(e, track));
			if (game == GameType.SPEED_DREAMS)
			{
				e.speedDreamsAccc = true;
				same(game + ": acc raceline, with accc", withRaceline, lines(e, track));
			}
			// the project's choice, the section's over it, and the track's relief border
			e = new TrackExport();
			Properties.getInstance().setStartBridge(false);
			String no = game == GameType.TORCS ? "" : " -nb";
			same(game + ": the project's no start bridge", Arrays.asList(gen + no + " -a"), lines(e, track));
			e.startBridge = true;
			same(game + ": the section's start bridge", Arrays.asList(gen + " -a"), lines(e, track));
			e.startBridge = false;
			track.getTerrainGeneration().setReliefBorder("yes");
			same(game + ": relief border", Arrays.asList(gen + " -B" + no + " -a"), lines(e, track));
			// Export's elevation files, from the editor's window
			Properties.getInstance().setElevationHeightSteps(12);
			same(game + ": elevation files", " -E 4 -B -H 12", TrackExport.options(track, true, " -E 4"));
			same(game + ": elevation file 1", " -E 1 -B", TrackExport.options(track, true, " -E 1"));
		}
		TrackExport e = new TrackExport();
		same("ac: an acc track's name", "oval.ac", e.description("oval.acc", "oval"));
		same("ac: its own name", "other.ac", e.description("other.ac", "oval"));
		e.acc = true;
		same("acc: no name", "oval.acc", e.description(null, "oval"));
		same("acc: an ac track's name", "other.acc", e.description("other.ac", "oval"));
		same("acc: another kind's name", "oval.obj", e.description("oval.obj", "oval"));
	}

	private static List<String> lines(TrackExport e, LoadedTrack track)
	{
		List<String> lines = new ArrayList<String>();
		for (List<String> c : e.commands(track, folder.getPath()))
			lines.add(String.join(" ", c));
		return lines;
	}

	/** A mistake in the section: said with its line, and nothing done. */
	private static void mistake(String what, boolean exporting, String track, String export, String says) throws Exception
	{
		run(exporting, track, export);
		check(what, code == OsmTrackImport.FAILED && err.contains(says), code + " " + err);
	}

	private static void mistakes() throws Exception
	{
		mistake("an unknown type", true, "", "type = acb", "import.txt:6: type: not ac or acc: acb");
		mistake("an unknown name", true, "", "raceline layer = yes", "import.txt:6: unknown name: raceline layer");
		mistake("a raceline for an ac track", true, "", "raceline = yes", "raceline: only with type = acc");
		mistake("no such bin folder", true, "", "bin folder = " + temp + "/nowhere", "bin folder: not a folder: ");
		mistake("a time limit below 0", true, "", "time limit = -1", "time limit: less than 0");
		mistake("a bin folder without trackgen", true, "", "bin folder = " + bin, "can't export: csr-trackgen isn't in " + bin);
		// the import: told before it starts
		mistake("the import: no elevation map to come", false, "then export all = yes\nthen elevation map = no", "type = ac", "then export all needs the elevation map");
		mistake("the import: no trackgen", false, "then export all = yes", "bin folder = " + bin, "can't export: csr-trackgen isn't in " + bin);
		mistake("the import: then export all isn't yes or no", false, "then export all = acc", "", "then export all: not yes or no: acc");
		// a file from before: no export, and its section, if there is one, is said to be left out
		List<CommandFile.Value> none = new ArrayList<CommandFile.Value>();
		check("no export when it isn't asked for", !new OsmTrackImport.Settings("f", none).exportAll, "");
	}

	private static void runs() throws Exception
	{
		program("csr-trackgen");
		String section = "bin folder = " + bin + "\nwithout elevation map = yes\n";
		// a new track in a folder whose game files trackgen can't find: told before the import starts
		File there = folder;
		folder = new File(temp, "elsewhere/road/oval");
		run(false, "then export all = yes", section);
		folder = there;
		check("the import: a folder trackgen can't read the track from", code == OsmTrackImport.FAILED && out.isEmpty()
			&& err.contains("can't export: csr-trackgen can't read the default surfaces and objects"), code + out + err);
		String ac = "case \"$0 $*\" in */csr-accc*) echo made > '" + folder + "/oval.acc';; *-a) echo made > '" + folder + "/oval.ac';; *-r) echo r > '"
			+ folder + "/oval-trk-raceline.ac';; esac";
		byte[] before = Files.readAllBytes(new File(folder, "oval.xml").toPath());
		told(ac);
		run(true, "", section);
		check("an ac track", code == OsmTrackImport.OK && new File(folder, "oval.ac").isFile() && err.isEmpty(), code + "\n" + out + err);
		check("its report", report().contains("Made oval.ac (1 KB)") && report().contains("Failed or left unfinished: nothing") && report().contains("[export all]\n"), report());
		check("the track's file as it was", Arrays.equals(before, Files.readAllBytes(new File(folder, "oval.xml").toPath())), "changed");

		told(ac);
		run(true, "", section + "type = acc");
		check("an acc track without accc", code == OsmTrackImport.FAILED && err.contains("csr-accc isn't in") && read(new File(bin, "ran")).isEmpty(), code + err);
		program("csr-accc");
		run(true, "", section + "type = acc\nraceline = yes");
		String[] ran = read(new File(bin, "ran")).split("\n");
		check("an acc track, with its raceline", code == OsmTrackImport.OK && new File(folder, "oval.acc").isFile() && ran.length == 4 && ran[0].endsWith("-z")
			&& ran[1].endsWith("-a") && ran[2].endsWith("-r") && ran[3].startsWith("csr-accc -g"), code + "\n" + out + err + Arrays.toString(ran));
		String xml = new String(before, StandardCharsets.ISO_8859_1).replace("val=\"oval.ac\"", "val=\"oval.acc\"");
		check("the track's file names the acc file, the rest as it was", xml.equals(new String(Files.readAllBytes(new File(folder, "oval.xml").toPath()),
			StandardCharsets.ISO_8859_1)) && !xml.equals(new String(before, StandardCharsets.ISO_8859_1)), "not so");
		run(true, "", section);
		check("an ac track beside its acc", code == OsmTrackImport.MESSAGES && err.contains("delete oval.acc")
			&& Arrays.equals(before, Files.readAllBytes(new File(folder, "oval.xml").toPath())), code + err);

		// trackgen's exit status 0 isn't enough
		told("echo 'Error: EasyMesh cannot recover the boundary side' >&2");
		write(new File(folder, "oval.ac"), "old\n");
		new File(folder, "oval.ac").setLastModified(System.currentTimeMillis() - 60000);
		run(true, "", section);
		check("no new file, exit status 0", code == OsmTrackImport.FAILED && err.contains("oval.ac wasn't written anew")
			&& err.contains("1 error from csr-trackgen:\n  Error: EasyMesh cannot recover"), code + err);
		told(ac + "; for i in 1 2 3; do echo 'x Error: no terrain' >&2; done; echo 'Warning: a texture' >&2");
		run(true, "", section);
		check("made, with errors", code == OsmTrackImport.MESSAGES && err.contains("3 errors") && err.contains("(3 times)") && !err.contains("a texture")
			&& report().contains("Warnings: 1\n  Warning: a texture"), code + err + report());
		told("echo 'no terrain, on its other output'");
		run(true, "", section);
		check("no new file, and why on the other output", code == OsmTrackImport.FAILED && err.contains("oval.ac wasn't written\n  no terrain, on its other output"), code + err);
		told("echo 'the last it said'; exit 139");
		run(true, "", section);
		check("a crash", code == OsmTrackImport.FAILED && err.contains("csr-trackgen crashed: segmentation fault") && err.contains("the last it said"), code + err);
		told("case \"$*\" in *-a) exit 3;; esac");
		run(true, "", section + "type = acc");
		check("nothing more is run after a failure", code == OsmTrackImport.FAILED && read(new File(bin, "ran")).split("\n").length == 2, read(new File(bin, "ran")));
		told("exec sleep 60");
		long started = System.currentTimeMillis();
		run(true, "", section + "time limit = 0.02");
		check("the time limit", code == OsmTrackImport.FAILED && err.contains("took more than 0.02 minutes and was stopped") && System.currentTimeMillis() - started < 30000,
			code + err);

		// a track that could have an elevation map, and has none
		told(ac);
		run(true, "", "bin folder = " + bin);
		check("no elevation map, and none can be made: exported", code == OsmTrackImport.OK, code + err);
		Properties project = new Properties();
		utils.circuit.Georeference geo = new utils.circuit.Georeference();
		geo.setLatitude(30.13);
		geo.setLongitude(-97.64);
		project.storeGeoreference(geo);
		project.setStartBridge(false);
		ProjectFile.write(project, new File(folder, "oval.prj.xml").toPath(), null);
		told(ac);
		run(true, "", "bin folder = " + bin);
		check("no elevation map, and one could be made", code == OsmTrackImport.FAILED && err.contains("The track has no elevation map")
			&& err.contains("without elevation map = yes") && read(new File(bin, "ran")).isEmpty(), code + err);
		run(true, "", section);
		check("exported without one, as the project has it", code == OsmTrackImport.OK && read(new File(bin, "ran")).trim().endsWith("-nb -a"), code + err + read(new File(bin, "ran")));
		new File(folder, "oval.xml").renameTo(new File(folder, "kept"));
		run(true, "", section);
		check("no track there", code == OsmTrackImport.FAILED && err.contains("import the track first"), code + err);
		new File(folder, "kept").renameTo(new File(folder, "oval.xml"));
	}
}
