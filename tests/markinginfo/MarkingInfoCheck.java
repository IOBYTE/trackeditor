package gui;

import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.prefs.Preferences;

import javax.swing.JDialog;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import gui.view.CircuitView;
import utils.circuit.Georeference;
import utils.geo.Imagery;

/**
 * Checks a right-click on one of OpenStreetMap's markings (the lines painted on the
 * ground) in the 2D view, driving the editor on the checker's oval, put on the earth,
 * with a download of three markings beside it. It fails when:
 * <ul>
 * <li>the menu has no Marking info on a line, on a ring's side that closes it, or in a
 * ring (a grid box); or has one away from them, or with the markings not shown;</li>
 * <li>the info isn't the marking's under the pointer: its way, colour, whether it's
 * chequered, its length or size, or its tags.</li>
 * </ul>
 * Without a screen it's skipped. Usage: MarkingInfoCheck track.xml
 */
public class MarkingInfoCheck
{
	/** the info's title */
	private static final String	INFO	= "OpenStreetMap marking";
	private static EditorFrame	frame;
	private static int			failed;

	private MarkingInfoCheck()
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
		File data = Files.createTempDirectory("markinginfo").toFile(), folder = new File(data, "oval"), source = new File(folder, utils.SourceFolder.NAME);
		source.mkdirs();
		File track = new File(folder, "oval.xml");
		Files.copy(new File(args[0]).toPath(), track.toPath());
		// in the editor's frame: a yellow line, a chequered one, and a ring with no colour, 6 by 3 m
		Imagery.Frame at = new Imagery.Frame(37.23, -8.63, 0);
		String json = "{\"elements\": [" + way(at, 11, "\"colour\": \"yellow\", \"name\": \"Pit entry line\"", new double[][] { { 200, 200 }, { 230, 200 }, { 230, 210 } }) + ","
			+ way(at, 12, "\"stroke\": \"chequered\"", new double[][] { { 200, 240 }, { 212, 240 } }) + ","
			+ way(at, 13, "\"lanes\": \"1\"", new double[][] { { 200, 280 }, { 206, 280 }, { 206, 283 }, { 200, 283 }, { 200, 280 } }) + "]}";
		Files.write(new File(source, OsmFeaturesDialog.SAVED).toPath(), json.getBytes(StandardCharsets.UTF_8));
		Preferences p = Preferences.userNodeForPackage(EditorFrame.class);
		p.put("GameType", "CARS_SPORTS_RACING");
		p.put("CARS_SPORTS_RACING.DataDirectory", data.getAbsolutePath());
		// what the editor has to say as it starts (no surfaces in the data folder, say) is closed
		Thread closer = new Thread(MarkingInfoCheck::closeOthers);
		closer.setDaemon(true);
		closer.start();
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
			Georeference geo = frame.getTrackData().getGeoreference();
			geo.setLatitude(37.23);
			geo.setLongitude(-8.63);
			geo.setHeading(0);
			// ten pixels a meter
			try
			{
				Field f = CircuitView.class.getDeclaredField("affineTransform");
				f.setAccessible(true);
				((AffineTransform) f.get(frame.view)).setTransform(10, 0, 0, -10, -1900, 3000);
			}
			catch (ReflectiveOperationException e)
			{
				throw new IllegalStateException(e);
			}
		});

		SwingUtilities.invokeAndWait(() -> frame.setShowOsmMarkings(false));
		check(items(215, 200) == null, "not shown: no menu on one", "");
		SwingUtilities.invokeAndWait(() -> frame.setShowOsmMarkings(true));
		check(items(215, 220) == null, "none away from them", "");
		String text = info(215, 200.3);
		check(has(text, "/way/11", "Name: Pit entry line", "Colour: yellow", "A line 40.0 m long, 3 points", "motorsport = marking", "colour = yellow") && !text.contains(", chequered"),
			"a line: its way, name, colour, length and tags", text);
		text = info(206, 240);
		check(has(text, "/way/12", ", chequered", "Colour: OpenStreetMap doesn't say", "A line 12.0 m long, 2 points", "stroke = chequered"), "a chequered line with no colour", text);
		text = info(199.8, 281.5);
		check(has(text, "/way/13", "A ring 18.0 m round, 18.0 m\u00b2 inside, 4 points", "lanes = 1"), "a ring, on the side that closes it", text);
		text = info(203, 281.5);
		check(has(text, "/way/13"), "and in it", text);
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** Closes each dialog that opens but the markings' info. */
	private static void closeOthers()
	{
		while (true)
			try
			{
				Thread.sleep(50);
				SwingUtilities.invokeAndWait(() -> {
					for (Window w : Window.getWindows())
						if (w instanceof JDialog && w.isShowing() && ((JDialog) w).isModal() && !INFO.equals(((JDialog) w).getTitle()))
							w.dispose();
				});
			}
			catch (Exception e)
			{
				return;
			}
	}

	/** @return a marking as Overpass answers it, its points given in the editor's frame */
	private static String way(Imagery.Frame at, long id, String tags, double[][] points)
	{
		StringBuilder s = new StringBuilder("{\"type\": \"way\", \"id\": " + id + ", \"tags\": {\"motorsport\": \"marking\", " + tags + "}, \"geometry\": [");
		for (int i = 0; i < points.length; i++)
		{
			double[] ll = at.latLon(points[i][0], points[i][1]);
			s.append(i == 0 ? "" : ", ").append(String.format(Locale.US, "{\"lat\": %.9f, \"lon\": %.9f}", ll[0], ll[1]));
		}
		return s.append("]}").toString();
	}

	/** Right-clicks a place (the editor's frame, m). @return the menu's items, or null when there's no menu; it's closed again */
	private static List<JMenuItem> items(double x, double y) throws Exception
	{
		List<JMenuItem> items = new ArrayList<JMenuItem>();
		boolean[] shown = new boolean[1];
		SwingUtilities.invokeAndWait(() -> {
			try
			{
				Field f = CircuitView.class.getDeclaredField("affineTransform");
				f.setAccessible(true);
				Point2D s = ((AffineTransform) f.get(frame.view)).transform(new Point2D.Double(x, y), null);
				java.lang.reflect.Method m = CircuitView.class.getDeclaredMethod("barrierEndPressed", MouseEvent.class);
				m.setAccessible(true);
				shown[0] = (Boolean) m.invoke(frame.view, new MouseEvent(frame.view, MouseEvent.MOUSE_PRESSED, 0, InputEvent.BUTTON3_DOWN_MASK, (int) Math.round(s.getX()),
					(int) Math.round(s.getY()), 1, true, MouseEvent.BUTTON3));
			}
			catch (ReflectiveOperationException e)
			{
				throw new IllegalStateException(e);
			}
			for (MenuElement menu : MenuSelectionManager.defaultManager().getSelectedPath())
				if (menu instanceof JPopupMenu)
					for (MenuElement item : menu.getSubElements())
						if (item instanceof JMenuItem)
							items.add((JMenuItem) item);
			MenuSelectionManager.defaultManager().clearSelectedPath();
		});
		return shown[0] ? items : null;
	}

	/** Right-clicks a place and picks Marking info. @return the info's text; what the menu has when it has none */
	private static String info(double x, double y) throws Exception
	{
		List<JMenuItem> items = items(x, y);
		if (items == null)
			return "no menu";
		for (JMenuItem item : items)
			if ("Marking info".equals(item.getText()))
			{
				SwingUtilities.invokeLater(item::doClick);
				for (int i = 0; i < 200; i++)
				{
					Thread.sleep(50);
					String[] text = new String[1];
					SwingUtilities.invokeAndWait(() -> {
						for (Window w : Window.getWindows())
							if (w instanceof JDialog && w.isShowing() && INFO.equals(((JDialog) w).getTitle()))
							{
								text[0] = text((JDialog) w);
								w.dispose();
							}
					});
					if (text[0] != null)
						return text[0];
				}
				return "no info shown";
			}
		return "no Marking info in the menu, only " + items.size() + " items";
	}

	private static String text(java.awt.Container in)
	{
		for (java.awt.Component c : in.getComponents())
		{
			String text = c instanceof JTextComponent ? ((JTextComponent) c).getText() : c instanceof java.awt.Container ? text((java.awt.Container) c) : null;
			if (text != null)
				return text;
		}
		return null;
	}

	private static boolean has(String text, String... parts)
	{
		for (String part : parts)
			if (!text.contains(part))
				return false;
		return true;
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (ok || detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
