package gui;

import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;

import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;

import utils.circuit.Georeference;
import utils.geo.ElevationMapJob;

/**
 * Checks that the Export menu's All items offer to make an elevation map when the
 * track has none, driving the editor on the checker's oval, put on the earth. The
 * dialogs that open are read and answered here. It fails when:
 * <ul>
 * <li>All, All ACC or All ACC raceline doesn't ask, before it writes the track;</li>
 * <li>Cancel writes the track, or Export Without doesn't;</li>
 * <li>Create One doesn't open Generate Elevation Map, doesn't ask again when that's
 * closed with no map made, or asks again when one was;</li>
 * <li>it asks for a track that has its map, or one with no place on the earth (none
 * can be made), or doesn't when the map's file is gone.</li>
 * </ul>
 * Without a screen it's skipped. Usage: ExportOfferCheck track.xml
 */
public class ExportOfferCheck
{
	private static final String			ASKS		= "No Elevation Map", MAP_TITLE = "Generate Elevation Map";
	private static EditorFrame			frame;
	/** the buttons to press on the offer, in order; then its last */
	private static final List<String>	answers		= Collections.synchronizedList(new ArrayList<String>());
	/** the dialogs shown since they were last cleared, by title */
	private static final List<String>	shown		= Collections.synchronizedList(new ArrayList<String>());
	/** whether the map dialog makes a map (it's put in the folder and set, as Generate does) */
	private static volatile boolean		makes;
	private static File					folder;
	private static int					failed;

	private ExportOfferCheck()
	{
	}

	/**
	 * Runs the checks.
	 *
	 * @param args the checker's oval
	 * @throws Exception it can't be run
	 */
	public static void main(String[] args) throws Exception
	{
		if (GraphicsEnvironment.isHeadless())
		{
			System.out.println("skipped: no screen");
			System.exit(0);
		}
		File data = Files.createTempDirectory("exportoffer").toFile();
		folder = new File(data, "oval");
		folder.mkdirs();
		File track = new File(folder, "oval.xml");
		Files.copy(new File(args[0]).toPath(), track.toPath());
		Preferences p = Preferences.userNodeForPackage(EditorFrame.class);
		p.put("GameType", "CARS_SPORTS_RACING");
		p.putBoolean("VariableBorderWidth", false);
		p.put("CARS_SPORTS_RACING.DataDirectory", data.getAbsolutePath());
		Thread watcher = new Thread(ExportOfferCheck::watch);
		watcher.setDaemon(true);
		watcher.start();
		SwingUtilities.invokeAndWait(() -> frame = new EditorFrame());
		SwingUtilities.invokeAndWait(() -> {
			try
			{
				java.lang.reflect.Method m = EditorFrame.class.getDeclaredMethod("importTrackFile", String.class);
				m.setAccessible(true);
				m.invoke(frame, track.getAbsolutePath());
			}
			catch (Exception e)
			{
				throw new IllegalStateException(e);
			}
		});

		// no place on the earth: nothing to offer
		frame.getTrackData().getGeoreference().setLatitude(Double.NaN);
		check(ElevationMapJob.missing(frame) == null, "a track with no place on the earth isn't asked for", "");
		Georeference geo = frame.getTrackData().getGeoreference();
		geo.setLatitude(37.23);
		geo.setLongitude(-8.63);
		geo.setHeading(0);

		for (String item : new String[] { "All", "All ACC", "All ACC raceline" })
		{
			boolean wrote = export(item, "Cancel");
			check(asked() == 1 && !wrote, item + ": asked, and Cancel exports nothing", shown.toString());
			wrote = export(item, "Export Without");
			check(asked() == 1 && wrote && shown.get(0).equals(ASKS), item + ": asked first, and Export Without exports", shown.toString());
		}
		makes = false;
		boolean wrote = export("All", "Create One...", "Cancel");
		check(asked() == 2 && shown.contains(MAP_TITLE) && !wrote, "Create One opens Generate Elevation Map, and asks again with none made", shown.toString());
		makes = true;
		wrote = export("All", "Create One...", "Cancel");
		check(asked() == 1 && shown.contains(MAP_TITLE) && wrote, "with one made it exports, not asking again", shown.toString());
		check(new String(Files.readAllBytes(track.toPath()), "UTF-8").contains("elevation.png"), "the track written has the map", "");
		wrote = export("All", "Cancel");
		check(asked() == 0 && wrote, "a track with its map isn't asked for", shown.toString());
		Files.delete(new File(folder, "elevation.png").toPath());
		wrote = export("All", "Cancel");
		check(asked() == 1 && !wrote, "asked when the map's file is gone", shown.toString());
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** Picks an item of the Export menu, answering the offer with these. @return whether the track was written */
	private static boolean export(String item, String... with) throws Exception
	{
		shown.clear();
		answers.clear();
		Collections.addAll(answers, with);
		File track = new File(folder, "oval.xml");
		track.setLastModified(1000000000000L);
		SwingUtilities.invokeAndWait(() -> {
			javax.swing.Action a = item.equals("All") ? frame.new ExportAllAction(item, null, "", null)
				: item.equals("All ACC") ? frame.new ExportAllACCAction(item, null, "", null) : frame.new ExportAllACCWithRacelineAction(item, null, "", null);
			a.actionPerformed(null);
		});
		return track.lastModified() != 1000000000000L;
	}

	/** @return how many times it was offered */
	private static int asked()
	{
		return Collections.frequency(shown, ASKS);
	}

	/** Reads and answers each dialog that opens. */
	private static void watch()
	{
		java.util.Set<Window> handled = Collections.newSetFromMap(new java.util.IdentityHashMap<Window, Boolean>());
		while (true)
		{
			try
			{
				Thread.sleep(50);
				SwingUtilities.invokeAndWait(() -> {
					for (Window w : Window.getWindows())
						if (w instanceof JDialog && w.isShowing() && ((Dialog) w).isModal() && handled.add(w))
							answer((JDialog) w);
				});
			}
			catch (Exception e)
			{
				e.printStackTrace();
			}
		}
	}

	private static void answer(JDialog dialog)
	{
		shown.add(dialog.getTitle());
		if (dialog instanceof ElevationMapDialog && makes)
		{
			try
			{
				Files.write(new File(folder, "elevation.png").toPath(), new byte[1]);
			}
			catch (java.io.IOException e)
			{
				throw new IllegalStateException(e);
			}
			frame.getTerrainGeneration().setElevationMap("elevation.png");
		}
		AbstractButton button = ASKS.equals(dialog.getTitle()) ? button(dialog, answers.isEmpty() ? "Cancel" : answers.remove(0)) : null;
		if (button != null)
			SwingUtilities.invokeLater(button::doClick);
		else
			SwingUtilities.invokeLater(dialog::dispose);
	}

	private static AbstractButton button(java.awt.Container in, String text)
	{
		for (java.awt.Component c : in.getComponents())
		{
			if (c instanceof AbstractButton && text.equals(((AbstractButton) c).getText()))
				return (AbstractButton) c;
			AbstractButton b = c instanceof java.awt.Container ? button((java.awt.Container) c, text) : null;
			if (b != null)
				return b;
		}
		return null;
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}

	/**
	 * The editor's preferences, in memory: the test's, so the editor's own aren't read
	 * or changed (java -Djava.util.prefs.PreferencesFactory=gui.ExportOfferCheck$MemoryFactory).
	 */
	public static class MemoryFactory implements PreferencesFactory
	{
		/** the user's preferences */
		private static final Memory	USER	= new Memory(null, "");
		/** the system's preferences */
		private static final Memory	SYSTEM	= new Memory(null, "");

		/** The factory, as Preferences makes it */
		public MemoryFactory()
		{
		}

		@Override
		public Preferences userRoot()
		{
			return USER;
		}

		@Override
		public Preferences systemRoot()
		{
			return SYSTEM;
		}
	}

	/** A node of the preferences in memory */
	private static class Memory extends AbstractPreferences
	{
		/** the values */
		private final Map<String, String>	values		= new HashMap<String, String>();
		/** the nodes in it */
		private final Map<String, Memory>	children	= new HashMap<String, Memory>();

		/**
		 * A node.
		 *
		 * @param parent the node it's in, or null for a root
		 * @param name its name
		 */
		Memory(Memory parent, String name)
		{
			super(parent, name);
		}

		@Override
		protected void putSpi(String key, String value)
		{
			values.put(key, value);
		}

		@Override
		protected String getSpi(String key)
		{
			return values.get(key);
		}

		@Override
		protected void removeSpi(String key)
		{
			values.remove(key);
		}

		@Override
		protected void removeNodeSpi()
		{
			// in memory: nothing to remove
		}

		@Override
		protected String[] keysSpi()
		{
			return values.keySet().toArray(new String[0]);
		}

		@Override
		protected String[] childrenNamesSpi()
		{
			return children.keySet().toArray(new String[0]);
		}

		@Override
		protected AbstractPreferences childSpi(String name)
		{
			Memory child = children.get(name);
			if (child == null)
				children.put(name, child = new Memory(this, name));
			return child;
		}

		@Override
		protected void syncSpi()
		{
			// in memory: nothing to read
		}

		@Override
		protected void flushSpi()
		{
			// in memory: nothing to write
		}
	}
}
