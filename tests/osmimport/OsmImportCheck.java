package gui;

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/**
 * Checks what the OpenStreetMap import dialog (OsmImportDialog) keeps for the new
 * track and its report. It fails when:
 * <ul>
 * <li>the report's command file's section (importParameters) doesn't say whether
 * the heights bank the track ("banking", asked when the elevation data is at the
 * limit for banking), or leaves out the new project the import was made as (its
 * name, category, subcategory, version, folder, author, email, copyright and
 * description, each on one line), or names the elevation source the heights were
 * asked of other than by its id (ElevationSource.find), its name and the sources
 * the heights came from in a comment;</li>
 * <li>the section leaves out one of the dialog's controls (it then names it in a
 * comment at the end, "also in the dialog, not in this list"), or the shared
 * section (CommandSection, the features import's too) doesn't name a control left
 * out that way, or names one that's in it;</li>
 * <li>the bridges and tunnels it downloaded (for the heights across them) aren't
 * written as osm_crossings.json once it's closed, as Import closes it before the
 * editor keeps the downloads in the new track's source folder
 * (EditorFrame.createImported, OsmImportDialog.saveDownloads).</li>
 * </ul>
 * It needs a screen (the dialog is made, never shown): without one it says so and
 * passes.
 */
public class OsmImportCheck
{
	/** the checks failed so far */
	private static int			failed;
	/** how a section's comment names a control it leaves out (CommandSection.finish) */
	private static final String	LEFT_OUT	= "# also in the dialog, not in this list: ";

	/** a dialog's controls, for the shared section: one in it, one left out */
	private static final class TwoControls
	{
		/** in the section */
		final javax.swing.JCheckBox		inIt	= new javax.swing.JCheckBox("in it", true);
		/** not in it */
		final javax.swing.JTextField	leftOut	= new javax.swing.JTextField("5");
	}

	/** Not made: the checks are static. */
	private OsmImportCheck()
	{
	}

	/**
	 * Runs the checks, then exits 0 when they all passed, else 1.
	 *
	 * @param args none
	 * @throws Exception when the dialog can't be made or the folder written
	 */
	public static void main(String[] args) throws Exception
	{
		if (GraphicsEnvironment.isHeadless())
		{
			System.out.println("skipped: no screen to make the dialog on");
			System.exit(0);
		}
		File folder = Files.createTempDirectory("osmimport").toFile();
		final OsmImportDialog[] dialog = new OsmImportDialog[1];
		final JFrame[] owner = new JFrame[1];
		final List<String> parameters = new ArrayList<String>();
		SwingUtilities.invokeAndWait(() -> {
			owner[0] = new JFrame();
			dialog[0] = new OsmImportDialog(owner[0]);
			try
			{
				// as if a track had been imported: its section, the heights not banking it,
				// banking it, then none; the new project as New Project makes it
				set(dialog[0], "importedOptions", new utils.TrackFitter.Options());
				EditorFrame.NewProjectInfo info = EditorFrame.NewProjectInfo.class.getDeclaredConstructor(EditorFrame.class).newInstance((Object) null);
				info.name = "check-track";
				info.category = "development";
				info.version = 4;
				info.path = folder.getPath() + File.separator + "check-track";
				info.author = "An Author";
				info.email = "author@example.com";
				info.copyright = "";
				info.description = "Check Track,\nfrom OpenStreetMap";
				dialog[0].setNewProject(info);
				java.lang.reflect.Constructor<utils.geo.EdgeHeights> made = utils.geo.EdgeHeights.class.getDeclaredConstructor();
				made.setAccessible(true);
				set(dialog[0], "heights", made.newInstance());
				set(dialog[0], "heightsAsked", utils.geo.ElevationSource.USGS);
				set(dialog[0], "heightsSource", utils.geo.ElevationSource.USGS.name + ", " + utils.geo.ElevationSource.COPERNICUS.name);
				set(dialog[0], "bankingLevel", true);
				parameters.add(dialog[0].importParameters());
				set(dialog[0], "bankingLevel", false);
				parameters.add(dialog[0].importParameters());
				set(dialog[0], "heights", null);
				parameters.add(dialog[0].importParameters());
				// as if the bridges and tunnels had come
				set(dialog[0], "crossingsJson", "{\"elements\":[]}");
			}
			catch (ReflectiveOperationException e)
			{
				throw new RuntimeException(e);
			}
			// closed as Import closes it
			dialog[0].dispose();
		});
		// its window's closing handled, as it is before the editor keeps the downloads
		SwingUtilities.invokeAndWait(() -> {});
		SwingUtilities.invokeAndWait(() -> {});
		final List<String> written = new ArrayList<String>();
		SwingUtilities.invokeAndWait(() -> {
			try
			{
				written.addAll(dialog[0].saveDownloads(folder, "check"));
			}
			catch (java.io.IOException e)
			{
				throw new RuntimeException(e);
			}
			owner[0].dispose();
		});
		check(has(parameters.get(0), "banking = no") && has(parameters.get(1), "banking = yes") && has(parameters.get(2), "banking = no"),
			"the section says whether the heights bank the track", "level: " + value(parameters.get(0), "banking") + ", banked: "
				+ value(parameters.get(1), "banking") + ", no heights: " + value(parameters.get(2), "banking"));
		String section = parameters.get(1);
		check(has(section, "elevation source = usgs-3dep") && has(parameters.get(2), "elevation source = none")
			&& has(section, "# " + utils.geo.ElevationSource.USGS.name + "; the heights came from " + utils.geo.ElevationSource.USGS.name + ", "
				+ utils.geo.ElevationSource.COPERNICUS.name),
			"the section names the elevation source by its id, its name and where the heights came from in a comment",
			"with heights: " + value(section, "elevation source") + ", none: " + value(parameters.get(2), "elevation source"));
		String[][] project = { { "project name", "check-track" }, { "project category", "development" }, { "project subcategory", "none" },
			{ "project version", "4" }, { "project folder", folder.getPath() + File.separator + "check-track" }, { "project author", "An Author" },
			{ "project email", "author@example.com" }, { "project copyright", "" }, { "project description", "Check Track, from OpenStreetMap" },
			{ "track name", "OpenStreetMap track" } };
		StringBuilder wrong = new StringBuilder();
		for (String[] p : project)
			if (!has(section, (p[0] + " = " + p[1]).trim()))
				wrong.append(wrong.length() == 0 ? "" : "; ").append(p[0]).append(": ").append(value(section, p[0]));
		check(wrong.length() == 0, "the section has the new project", wrong.length() == 0 ? project.length + " lines" : wrong.toString());
		List<String> missed = new ArrayList<String>();
		for (String l : section.split("\\R"))
			if (l.startsWith(LEFT_OUT))
				missed.add(l.substring(LEFT_OUT.length()));
		check(missed.isEmpty(), "the section has every control of the dialog", missed.isEmpty() ? "none left out" : "left out: " + String.join(", ", missed));
		// a section of two controls with one in it, and one left out
		final String[] shared = new String[1];
		SwingUtilities.invokeAndWait(() -> {
			TwoControls two = new TwoControls();
			CommandSection s = new CommandSection(two, "check");
			s.control("in it", two.inIt);
			shared[0] = s.finish();
		});
		check(has(shared[0], "[check]") && has(shared[0], "in it = yes") && has(shared[0], LEFT_OUT + "leftOut = 5")
			&& !shared[0].contains(LEFT_OUT + "inIt"), "the shared section names a control left out, and only that one",
			shared[0].trim().replace("\n", " | "));
		File crossings = new File(folder, OsmImportDialog.CROSSINGS_SAVED);
		check(crossings.isFile() && written.contains(OsmImportDialog.CROSSINGS_SAVED), "the bridges and tunnels kept once the dialog is closed",
			"written: " + (written.isEmpty() ? "nothing" : String.join(", ", written)));
		for (File f : folder.listFiles())
			f.delete();
		keptCrossings(folder);
		folder.delete();
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * The bridges and tunnels when OpenStreetMap's servers don't answer: the newest an
	 * import of the same circuit before kept with its track, not another circuit's.
	 *
	 * @param folder an empty folder, left empty
	 * @throws Exception when the dialog can't be made or the folder written
	 */
	private static void keptCrossings(File folder) throws Exception
	{
		com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", x -> {
			x.sendResponseHeaders(400, -1);
			x.close();
		});
		server.start();
		java.lang.reflect.Field servers = utils.geo.Raceways.class.getDeclaredField("servers");
		servers.setAccessible(true);
		Object before = servers.get(null);
		servers.set(null, new String[] { "http://127.0.0.1:" + server.getAddress().getPort() + "/" });
		String way = "{\"type\":\"way\",\"id\":%d,\"nodes\":[1,2],\"geometry\":[{\"lat\":42.5,\"lon\":-2.1},{\"lat\":42.5,\"lon\":-2.0}],\"tags\":{\"highway\":\"raceway\"}}";
		String json = "{\"osm3s\":{\"timestamp_osm_base\":\"%s\"},\"elements\":[" + way + "]}";
		// the same circuit's, an older and a newer, and another's newer still
		Object[][] kept = { { "development/old", "2026-01-01T00:00:00Z", 11 }, { "development/new", "2026-06-01T00:00:00Z", 11 }, { "road/other", "2026-12-01T00:00:00Z", 12 } };
		List<File> made = new ArrayList<File>();
		for (Object[] k : kept)
		{
			File source = new File(folder, "tracks/" + k[0] + "/source");
			source.mkdirs();
			File f = new File(source, OsmImportDialog.CROSSINGS_SAVED);
			Files.write(f.toPath(), String.format(java.util.Locale.ROOT, json, k[1], k[2]).getBytes(java.nio.charset.StandardCharsets.UTF_8));
			for (File g = f; !g.equals(folder); g = g.getParentFile())
				made.add(g);
		}
		String used = download(folder, 11), none = download(folder, 13);
		check(used.startsWith("the ones kept with the track new are used (OpenStreetMap's data as of 2026-06-01T00:00:00Z)"),
			"the servers not answering: the newest bridges and tunnels kept with a track of the same circuit", used);
		check(none.startsWith("failed: "), "none kept of it: they failed", none);
		servers.set(null, before);
		server.stop(0);
		for (int pass = 0; pass < 5; pass++)
			for (File f : made)
				f.delete();
	}

	/**
	 * Downloads the bridges and tunnels of a circuit of one way in a dialog.
	 *
	 * @param folder where the tracks folder is
	 * @param id the way's id
	 * @return which kept ones are used, or "failed: " and why
	 * @throws Exception when it can't be made
	 */
	private static String download(File folder, long id) throws Exception
	{
		String raceways = "{\"elements\":[{\"type\":\"way\",\"id\":" + id + ",\"nodes\":[1,2],\"geometry\":[{\"lat\":42.5,\"lon\":-2.1},{\"lat\":42.5,\"lon\":-2.0}],"
			+ "\"tags\":{\"highway\":\"raceway\"}}]}";
		final OsmImportDialog[] dialog = new OsmImportDialog[1];
		final String[] got = new String[1];
		SwingUtilities.invokeAndWait(() -> {
			try
			{
				dialog[0] = new OsmImportDialog(new JFrame());
				List<File> tracks = new ArrayList<File>();
				tracks.add(new File(folder, "tracks"));
				dialog[0].setTracksFolders(tracks);
				set(dialog[0], "mainWays", new ArrayList<Object>(utils.geo.Raceways.parse(raceways)));
				java.lang.reflect.Method m = OsmImportDialog.class.getDeclaredMethod("downloadCrossings");
				m.setAccessible(true);
				m.invoke(dialog[0]);
			}
			catch (ReflectiveOperationException | java.io.IOException e)
			{
				throw new RuntimeException(e);
			}
		});
		for (int i = 0; i < 300 && got[0] == null; i++)
		{
			Thread.sleep(100);
			SwingUtilities.invokeAndWait(() -> {
				try
				{
					java.lang.reflect.Field f = OsmImportDialog.class.getDeclaredField("imp");
					f.setAccessible(true);
					utils.geo.RacewayImport imp = (utils.geo.RacewayImport) f.get(dialog[0]);
					got[0] = imp.crossingsKept != null ? imp.crossingsKept + (imp.crossingsJson == null ? " (no json)" : "")
						: imp.crossingsFailed != null ? "failed: " + imp.crossingsFailed : null;
				}
				catch (ReflectiveOperationException e)
				{
					throw new RuntimeException(e);
				}
			});
		}
		SwingUtilities.invokeAndWait(() -> dialog[0].dispose());
		return String.valueOf(got[0]);
	}

	/**
	 * Sets one of the dialog's fields, as an import would have: the dialog's own, or
	 * its import's (what's read and fitted is the dialog's utils.geo.RacewayImport's).
	 *
	 * @param dialog the dialog
	 * @param name the field's name
	 * @param value its value
	 * @throws ReflectiveOperationException when neither has such a field
	 */
	private static void set(OsmImportDialog dialog, String name, Object value) throws ReflectiveOperationException
	{
		Object owner = dialog;
		java.lang.reflect.Field field;
		try
		{
			field = OsmImportDialog.class.getDeclaredField(name);
		}
		catch (NoSuchFieldException e)
		{
			java.lang.reflect.Field imp = OsmImportDialog.class.getDeclaredField("imp");
			imp.setAccessible(true);
			owner = imp.get(dialog);
			field = owner.getClass().getDeclaredField(name);
		}
		field.setAccessible(true);
		field.set(owner, value);
	}

	/**
	 * Whether a command file's section has a line.
	 *
	 * @param section the section
	 * @param line the line, whole
	 * @return whether it's there
	 */
	private static boolean has(String section, String line)
	{
		for (String l : section.split("\\R"))
			if (l.trim().equals(line))
				return true;
		return false;
	}

	/**
	 * A value in a command file's section.
	 *
	 * @param section the section
	 * @param name the value's name
	 * @return the value, or "missing" when the section has none
	 */
	private static String value(String section, String name)
	{
		for (String l : section.split("\\R"))
			if (l.startsWith(name + " ="))
				return "\"" + l.substring(name.length() + 2).trim() + "\"";
		return "missing";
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
