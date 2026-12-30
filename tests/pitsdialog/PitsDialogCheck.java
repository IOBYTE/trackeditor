/*
 *   PitsDialogCheck.java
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
package gui.properties;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;

import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JOptionPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/**
 * Drives Properties > Pits (PitProperties) on a track as someone would, from a
 * scenario: ticks Add Pits using lengths or using existing segments, types in its
 * fields and its Entry, Pit and Exit tabs, clicks Apply, Undo, Redo, Fit Segments,
 * Cancel or Ok, and answers the questions it asks. At each dump it writes what the
 * dialog left: the track as the editor saves it (only what differs from the track
 * as it was opened: each section of its file that's new, changed or gone), the
 * track's pits and the pit generator's settings, every field, choice, tick and
 * button of the dialog and its tabs, what the tabs were filled with, the messages
 * and questions it showed and how they were answered, and the undo step.
 *
 * With what it should write, it fails when it writes anything else. The editor's
 * preferences are kept in memory, so the editor's own aren't read or changed.
 *
 *   PitsDialogCheck repository scenario output [expected]
 *
 * A scenario is a line of scenarios.txt: its name, the game (as GameType names it),
 * whether CSR's experimental preference is on, the track's file (from the
 * repository, or a full path) and the steps (see README.md).
 */
public class PitsDialogCheck
{
	/** the editor */
	private static gui.EditorFrame							frame;
	/** the Pits properties */
	private static PitProperties							panel;
	/** the answers to give, by the question's title, in order */
	private static final Map<String, LinkedList<String>>	answers	= new HashMap<String, LinkedList<String>>();
	/** what was shown since the last dump */
	private static final List<String>						shown	= Collections.synchronizedList(new ArrayList<String>());
	/** the dialogs answered already */
	private static final Map<Object, Boolean>				handled	= Collections.synchronizedMap(new IdentityHashMap<Object, Boolean>());
	/** the track's file as it was opened, by section */
	private static Map<String, List<String>>				opened	= null;
	/** the track's file at each dump, by its label */
	private static final Map<String, Map<String, List<String>>>	tracks	= new LinkedHashMap<String, Map<String, List<String>>>();
	/** the dialog's fields at the last dump, by tab and field */
	private static Map<String, String>						dialog	= null;
	/** what's written */
	private static final StringBuilder						output	= new StringBuilder();
	/** paths replaced in what's written, so it's the same wherever it's run */
	private static final Map<String, String>				paths	= new LinkedHashMap<String, String>();

	/** Not made: it's only run */
	private PitsDialogCheck()
	{
	}

	/**
	 * Runs a scenario.
	 *
	 * @param args the repository's folder, the scenario's line, the file to write
	 *        to, and the file of what should be written, if it's checked
	 * @throws Exception when it can't be run
	 */
	public static void main(String[] args) throws Exception
	{
		if (GraphicsEnvironment.isHeadless())
		{
			System.out.println("skipped: no screen to make the dialog on");
			System.exit(0);
		}
		File repository = new File(args[0]);
		String[] fields = args[1].split("\\|", 5);
		String name = fields[0], game = fields[1];
		boolean experimental = Boolean.parseBoolean(fields[2]);
		File track = new File(fields[3]);
		if (!track.isAbsolute())
			track = new File(repository, fields[3]);
		List<String> steps = steps(fields.length > 4 ? fields[4] : "");
		File out = new File(args[2]);
		File data = Files.createTempDirectory("pitsdialog").toFile();
		paths.put(track.getParentFile().getAbsolutePath(), "TRACK");
		paths.put(data.getAbsolutePath(), "DATA");

		// the editor's preferences: the game, the experimental preference, a data
		// directory (an empty one: the track's own surfaces), so nothing asks for one
		Preferences p = Preferences.userNodeForPackage(gui.EditorFrame.class);
		p.put("GameType", game);
		p.putBoolean("VariableBorderWidth", experimental);
		p.put(game + ".DataDirectory", data.getAbsolutePath());
		Thread watcher = new Thread(PitsDialogCheck::watch);
		watcher.setDaemon(true);
		watcher.start();
		File file = track;
		edt(() -> frame = new gui.EditorFrame());
		edt(() -> call(frame, file.getName().endsWith(".prj.xml") ? "openProject" : "importTrackFile",
			new Class<?>[] { String.class }, file.getAbsolutePath()));
		edt(() -> panel = new PitProperties(frame));
		settle();
		// what opening the editor showed isn't the dialog's
		shown.clear();
		output.append("scenario ").append(name).append('\n');
		dump("opened");
		for (String step : steps)
		{
			shown.add("step " + step);
			step(step);
		}
		dump("end");
		// the dialog's messages have the system's line ends (on Windows, \r\n): the same everywhere
		String written = output.toString().replace("\r", "");
		Files.write(out.toPath(), written.getBytes(StandardCharsets.UTF_8));
		int result = 0;
		if (args.length > 3 && new File(args[3]).isFile())
			result = compare(new String(Files.readAllBytes(new File(args[3]).toPath()), StandardCharsets.UTF_8), written, name);
		delete(data);
		System.exit(result);
	}

	/**
	 * The steps of a scenario.
	 *
	 * @param text the steps, separated by spaces (a value can have spaces: a step
	 *        starts with its keyword)
	 * @return them
	 */
	private static List<String> steps(String text)
	{
		List<String> steps = new ArrayList<String>();
		for (String s : text.trim().split(" (?=(?:lengths|existing|text:|combo:|tab:|tabcombo:|answer:|apply|undo|redo|dump:|fit|cancel|ok)(?:\\b|:))"))
			if (!s.isEmpty())
				steps.add(s);
		return steps;
	}

	/**
	 * Does a step.
	 *
	 * @param step the step
	 * @throws Exception when it can't be done
	 */
	private static void step(String step) throws Exception
	{
		if (step.equals("lengths"))
			edt(() -> ((AbstractButton) get(panel, "getLengthsCheckBox")).doClick());
		else if (step.equals("existing"))
			edt(() -> ((AbstractButton) get(panel, "getAddPitsCheckBox")).doClick());
		else if (step.startsWith("text:"))
		{
			String[] kv = step.substring(5).split("=", 2);
			edt(() -> ((JTextField) field(panel, kv[0])).setText(kv[1]));
		}
		else if (step.startsWith("combo:"))
		{
			String[] kv = step.substring(6).split("=", 2);
			edt(() -> ((JComboBox<?>) get(panel, kv[0])).setSelectedItem(kv[1]));
		}
		else if (step.startsWith("tab:") || step.startsWith("tabcombo:"))
		{
			boolean combo = step.startsWith("tabcombo:");
			String rest = step.substring(combo ? 9 : 4);
			int tab = Integer.parseInt(rest.substring(0, rest.indexOf(':')));
			String[] kv = rest.substring(rest.indexOf(':') + 1).split("=", 2);
			edt(() -> {
				Object pitPanel = ((JTabbedPane) field(panel, "tabbedPane")).getComponentAt(tab);
				if (combo)
					((JComboBox<?>) get(pitPanel, kv[0])).setSelectedItem(kv[1].equals("null") ? null : kv[1]);
				else
					((JTextField) field(pitPanel, kv[0])).setText(kv[1]);
			});
		}
		else if (step.startsWith("answer:"))
		{
			String[] kv = step.substring(7).split("=", 2);
			synchronized (answers)
			{
				LinkedList<String> list = answers.get(kv[0]);
				if (list == null)
					answers.put(kv[0], list = new LinkedList<String>());
				list.add(kv[1]);
			}
		}
		else if (step.equals("apply"))
			edt(() -> ((AbstractButton) get(panel, "getApplyButton")).doClick());
		else if (step.equals("undo"))
			edt(() -> ((AbstractButton) get(panel, "getUndoButton")).doClick());
		else if (step.equals("redo"))
			edt(() -> ((AbstractButton) get(panel, "getRedoButton")).doClick());
		else if (step.equals("fit"))
			edt(() -> ((AbstractButton) get(panel, "getFitButton")).doClick());
		else if (step.equals("cancel"))
			edt(() -> panel.cancel());
		else if (step.equals("ok"))
			edt(() -> panel.exit());
		else if (step.startsWith("dump:"))
			dump(step.substring(5));
		else
			throw new IllegalArgumentException("no step " + step);
	}

	/**
	 * Lets what the last step started finish: the events it queued, and the check
	 * whether the pits fit their segments, done again now rather than on its timer.
	 *
	 * @throws Exception when it can't wait
	 */
	private static void settle() throws Exception
	{
		Thread.sleep(400);
		edt(() -> call(panel, "updateFitButton", new Class<?>[0]));
		edt(() -> {
		});
	}

	/**
	 * Runs on the event thread and waits for it: what goes wrong is shown as the
	 * dialog's.
	 *
	 * @param r what's run
	 * @throws Exception when it can't be run there
	 */
	private static void edt(Runnable r) throws Exception
	{
		Throwable[] thrown = new Throwable[1];
		SwingUtilities.invokeAndWait(() -> {
			try
			{
				r.run();
			}
			catch (Throwable e)
			{
				thrown[0] = e;
			}
		});
		if (thrown[0] != null)
			shown.add("EXCEPTION " + (thrown[0].getCause() != null ? thrown[0].getCause() : thrown[0]));
	}

	/** Answers the dialogs shown: the scenario's answer for the title, else the first option or OK */
	private static void watch()
	{
		while (true)
		{
			try
			{
				Thread.sleep(25);
				for (Window w : Window.getWindows())
				{
					if (!(w instanceof Dialog) || !w.isShowing())
						continue;
					JOptionPane pane = find(w);
					if (pane == null)
					{
						if (handled.put(w, true) == null)
						{
							shown.add("DIALOG (closed) " + ((Dialog) w).getTitle());
							SwingUtilities.invokeLater(() -> w.dispose());
						}
						continue;
					}
					if (handled.put(pane, true) != null)
						continue;
					String title = ((Dialog) w).getTitle();
					Object[] options = pane.getOptions();
					String answer;
					synchronized (answers)
					{
						LinkedList<String> list = answers.get(title);
						answer = list == null || list.isEmpty() ? null : list.removeFirst();
					}
					Object value = JOptionPane.OK_OPTION;
					String chosen = "OK";
					if (options != null)
					{
						value = options[0];
						for (Object o : options)
							if (o.toString().equals(answer))
								value = o;
						chosen = value.toString();
					}
					String type = pane.getMessageType() == JOptionPane.ERROR_MESSAGE ? "error"
						: pane.getMessageType() == JOptionPane.WARNING_MESSAGE ? "warning"
							: pane.getMessageType() == JOptionPane.INFORMATION_MESSAGE ? "information" : "message " + pane.getMessageType();
					shown.add("SHOWN [" + title + "] " + type + (options == null ? "" : " " + Arrays.toString(options)) + ", answered "
						+ chosen + "\n  " + pane.getMessage());
					Object v = value;
					SwingUtilities.invokeLater(() -> pane.setValue(v));
				}
			}
			catch (Throwable e)
			{
				// the windows changed while they were looked at
			}
		}
	}

	/**
	 * The option pane in a dialog.
	 *
	 * @param c the dialog
	 * @return its option pane, or null
	 */
	private static JOptionPane find(Container c)
	{
		for (Component child : c.getComponents())
		{
			if (child instanceof JOptionPane)
				return (JOptionPane) child;
			if (child instanceof Container)
			{
				JOptionPane pane = find((Container) child);
				if (pane != null)
					return pane;
			}
		}
		return null;
	}

	/**
	 * A field's value.
	 *
	 * @param o the object
	 * @param name the field's name, in its class or one it extends
	 * @return its value
	 */
	private static Object field(Object o, String name)
	{
		for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass())
		{
			try
			{
				Field f = c.getDeclaredField(name);
				f.setAccessible(true);
				return f.get(o);
			}
			catch (NoSuchFieldException e)
			{
				// in the class it extends
			}
			catch (IllegalAccessException e)
			{
				throw new RuntimeException(e);
			}
		}
		throw new IllegalArgumentException("no field " + name);
	}

	/**
	 * Calls a method without arguments.
	 *
	 * @param o the object
	 * @param getter the method's name
	 * @return what it returns
	 */
	private static Object get(Object o, String getter)
	{
		return call(o, getter, new Class<?>[0]);
	}

	/**
	 * Calls a method.
	 *
	 * @param o the object
	 * @param name the method's name, in its class or one it extends
	 * @param types its parameters' types
	 * @param args the arguments
	 * @return what it returns
	 */
	private static Object call(Object o, String name, Class<?>[] types, Object... args)
	{
		for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass())
		{
			try
			{
				Method m = c.getDeclaredMethod(name, types);
				m.setAccessible(true);
				return m.invoke(o, args);
			}
			catch (NoSuchMethodException e)
			{
				// in the class it extends
			}
			catch (java.lang.reflect.InvocationTargetException e)
			{
				throw new RuntimeException(e.getCause());
			}
			catch (IllegalAccessException e)
			{
				throw new RuntimeException(e);
			}
		}
		throw new IllegalArgumentException("no method " + name);
	}

	/**
	 * Writes what the dialog left.
	 *
	 * @param label what it's called
	 * @throws Exception when it can't be written
	 */
	private static void dump(String label) throws Exception
	{
		settle();
		StringBuilder b = new StringBuilder("=== ").append(label).append('\n');
		edt(() -> {
			try
			{
				dump(label, b);
			}
			catch (Exception e)
			{
				b.append("dump failed: ").append(e).append('\n');
			}
		});
		b.append("== shown\n");
		synchronized (shown)
		{
			for (String s : shown)
				b.append(s).append('\n');
			shown.clear();
		}
		String text = b.toString();
		for (Map.Entry<String, String> e : paths.entrySet())
			text = text.replace(e.getKey(), e.getValue());
		output.append(text);
	}

	/**
	 * Writes the track, its pits and the dialog: the track's file as it differs from
	 * the track as it was opened (or that it's as at an earlier dump), the dialog's
	 * fields that changed since the last dump.
	 *
	 * @param label the dump's
	 * @param b where to
	 * @throws Exception when it can't be written
	 */
	private static void dump(String label, StringBuilder b) throws Exception
	{
		b.append("== track\n");
		File xml = File.createTempFile("pitsdialog", ".xml");
		try
		{
			new plugin.torcs.XmlWriter(frame).writeXml(xml.getPath(), frame.getTrackData().getHeader().getName());
			Map<String, List<String>> sections = sections(Files.readAllLines(xml.toPath(), StandardCharsets.UTF_8));
			String same = null;
			for (Map.Entry<String, Map<String, List<String>>> e : tracks.entrySet())
				if (same == null && e.getValue().equals(sections))
					same = e.getKey();
			if (opened == null)
			{
				opened = sections;
				b.append(sections.size()).append(" sections\n");
			}
			else if (same != null)
				b.append("as at ").append(same).append('\n');
			else
				trackChanges(sections, b);
			tracks.put(label, sections);
		}
		catch (Exception e)
		{
			b.append("not written: ").append(e).append('\n');
		}
		finally
		{
			xml.delete();
		}
		utils.circuit.Pits pits = frame.getPits();
		b.append("== pits\n");
		for (String g : new String[] { "getSide", "getEntry", "getStart", "getStartBuildings", "getStopBuildings", "getMaxPits", "getEnd",
			"getExit", "getWidth", "getLength", "getStyle", "getIndicator", "getSpeedLimitValue", "getSpeedLimitUnits" })
			b.append(g.substring(3)).append(" = ").append(get(pits, g)).append('\n');
		utils.circuit.Pits.Generator generator = pits.getGenerator();
		// (whether it was made for the pit segments as they are, not its key: a hash of
		// their values written out, which Java writes differently from version 19)
		b.append("generator ").append(generator == null ? "none"
			: generator.getSegmentsKey() == null ? "for segments not known"
				: generator.getSegmentsKey().intValue() == (Integer) call(panel, "pitSegmentsKey", new Class<?>[0]) ? "for the pit segments as they are"
					: "for the pit segments as they were").append('\n');
		if (generator != null)
			for (String part : new String[] { "getEntry", "getPits", "getExit" })
				b.append("  ").append(part.substring(3)).append(':').append(part(get(generator, part))).append('\n');
		b.append("modified ").append(frame.documentIsModified).append('\n');
		b.append("undo ").append(utils.undo.Undo.undoDescription()).append(", redo ").append(utils.undo.Undo.redoDescription()).append('\n');
		b.append("next names ").append(utils.Properties.getInstance().getStraightNameCount()).append(' ')
			.append(utils.Properties.getInstance().getCurveNameCount()).append('\n');
		Map<String, String> now = new LinkedHashMap<String, String>();
		components(panel, "dialog", now);
		JTabbedPane tabs = (JTabbedPane) field(panel, "tabbedPane");
		for (int i = 0; tabs != null && i < tabs.getTabCount(); i++)
			components(tabs.getComponentAt(i), "tab " + tabs.getTitleAt(i), now);
		// what the tabs were filled with
		for (String info : new String[] { "entryPitInfo", "pitsPitInfo", "exitPitInfo" })
		{
			Object pitInfo = field(panel, info);
			for (Field f : pitInfo.getClass().getDeclaredFields())
			{
				if (f.isSynthetic())
					continue;
				f.setAccessible(true);
				now.put(info + "|" + f.getName(), f.getName() + " = " + f.get(pitInfo));
			}
		}
		b.append(dialog == null ? "== dialog\n" : "== dialog, as at the last dump but\n");
		String block = null;
		for (Map.Entry<String, String> e : now.entrySet())
		{
			if (dialog != null && e.getValue().equals(dialog.get(e.getKey())))
				continue;
			String in = e.getKey().substring(0, e.getKey().indexOf('|'));
			if (!in.equals(block))
				b.append("  ").append(block = in).append('\n');
			b.append("    ").append(e.getValue()).append('\n');
		}
		if (dialog != null)
			for (String key : dialog.keySet())
				if (!now.containsKey(key))
					b.append("  gone ").append(key.replace('|', ' ')).append('\n');
		dialog = now;
	}

	/**
	 * A pit generator part's settings.
	 *
	 * @param part the part
	 * @return them, in a line
	 */
	private static String part(Object part)
	{
		StringBuilder b = new StringBuilder();
		for (String g : new String[] { "getSurface", "getBorderType", "getBorderSurface", "getBorderWidth", "getBorderHeight",
			"getBorderStartWidth", "getBorderEndWidth", "getSideStartWidth", "getSideEndWidth" })
			b.append(' ').append(g.substring(3)).append('=').append(get(part, g));
		return b.toString();
	}

	/**
	 * Every text field, choice, tick and button an object has, by its field's name,
	 * and the names and flags it keeps.
	 *
	 * @param o the object
	 * @param in what it is: the dialog or a tab
	 * @param fields where they're put, by what it is and the field's name
	 * @throws Exception when they can't be read
	 */
	private static void components(Object o, String in, Map<String, String> fields) throws Exception
	{
		List<Field> all = new ArrayList<Field>();
		for (Class<?> c = o.getClass(); c != null && c.getName().startsWith("gui."); c = c.getSuperclass())
			all.addAll(Arrays.asList(c.getDeclaredFields()));
		Collections.sort(all, (x, y) -> x.getName().compareTo(y.getName()));
		for (Field f : all)
		{
			if (Modifier.isStatic(f.getModifiers()) || f.isSynthetic() || f.getName().equals("sideSurfaceItems"))
				continue;
			f.setAccessible(true);
			Object v = f.get(o);
			StringBuilder b = new StringBuilder(f.getName()).append(" = ");
			if (v instanceof JTextField)
			{
				JTextField t = (JTextField) v;
				b.append('\'').append(t.getText()).append('\'').append(t.isEnabled() ? "" : " disabled").append(t.isEditable() ? "" : " read only");
			}
			else if (v instanceof JComboBox)
			{
				JComboBox<?> c = (JComboBox<?>) v;
				b.append(c.getSelectedItem()).append(" of ").append(c.getItemCount()).append(c.isEnabled() ? "" : " disabled");
			}
			else if (v instanceof AbstractButton)
			{
				AbstractButton a = (AbstractButton) v;
				b.append(a.isSelected() ? "ticked " : "").append(a.isVisible() ? "shown" : "hidden").append(a.isEnabled() ? "" : " disabled")
					.append(a.getToolTipText() == null ? "" : ", tip " + a.getToolTipText());
			}
			else if (v instanceof String[] || v instanceof String || v instanceof Boolean || v instanceof Integer)
				b.append(v instanceof String[] ? Arrays.toString((String[]) v) : v);
			else
				continue;
			fields.put(in + "|" + f.getName(), b.toString());
		}
	}

	/**
	 * The sections of a track's file, by their place in it ("Main Track/Track
	 * Segments/front/Left Side"), each with its own values' lines (not its
	 * sections'), in order; comments left out.
	 *
	 * @param lines the file's lines
	 * @return the sections
	 */
	private static Map<String, List<String>> sections(List<String> lines)
	{
		Map<String, List<String>> sections = new LinkedHashMap<String, List<String>>();
		List<String> path = new ArrayList<String>();
		boolean comment = false;
		for (String line : lines)
		{
			String s = line.trim();
			if (comment)
			{
				comment = !s.contains("-->");
				continue;
			}
			if (s.startsWith("<!--"))
			{
				comment = !s.contains("-->");
				continue;
			}
			if (s.startsWith("<section "))
			{
				String name = s.replaceAll("^<section name=\"([^\"]*)\".*$", "$1");
				String key = key(path, name, sections);
				if (s.endsWith("/>"))
					sections.put(key, new ArrayList<String>());
				else
				{
					path.add(key.substring(key.lastIndexOf('/') + 1));
					sections.put(key, new ArrayList<String>());
				}
			}
			else if (s.startsWith("</section>"))
			{
				if (!path.isEmpty())
					path.remove(path.size() - 1);
			}
			else if (s.startsWith("<att") && !path.isEmpty())
				sections.get(String.join("/", path)).add(s);
		}
		return sections;
	}

	/**
	 * A section's place in the file, numbered when the same place has another.
	 *
	 * @param path the sections it's in
	 * @param name its name
	 * @param sections those found so far
	 * @return its place
	 */
	private static String key(List<String> path, String name, Map<String, List<String>> sections)
	{
		String prefix = path.isEmpty() ? "" : String.join("/", path) + "/";
		String key = prefix + name;
		for (int n = 2; sections.containsKey(key); n++)
			key = prefix + name + " #" + n;
		return key;
	}

	/**
	 * Writes the sections of the track's file that aren't as they were when it was
	 * opened, and the segments' order when it changed.
	 *
	 * @param sections the file's sections now
	 * @param b where to
	 */
	private static void trackChanges(Map<String, List<String>> sections, StringBuilder b)
	{
		String segments = "Main Track/Track Segments/";
		List<String> order = new ArrayList<String>(), wasOrder = new ArrayList<String>();
		for (String key : sections.keySet())
			if (key.startsWith(segments) && key.indexOf('/', segments.length()) < 0)
				order.add(key.substring(segments.length()));
		for (String key : opened.keySet())
			if (key.startsWith(segments) && key.indexOf('/', segments.length()) < 0)
				wasOrder.add(key.substring(segments.length()));
		if (!order.equals(wasOrder))
			b.append("segments ").append(String.join(", ", order)).append('\n');
		int changes = 0;
		for (Map.Entry<String, List<String>> e : sections.entrySet())
		{
			List<String> was = opened.get(e.getKey());
			if (was != null && was.equals(e.getValue()))
				continue;
			b.append(was == null ? "+ " : "~ ").append(e.getKey()).append('\n');
			for (String line : e.getValue())
				b.append("    ").append(line).append('\n');
			changes++;
		}
		for (String key : opened.keySet())
			if (!sections.containsKey(key))
			{
				b.append("- ").append(key).append('\n');
				changes++;
			}
		if (changes == 0)
			b.append("as it was opened\n");
	}

	/**
	 * Compares what was written with what should have been, and says where they differ.
	 *
	 * @param expected what should have been written
	 * @param actual what was
	 * @param name the scenario's name
	 * @return 0 when they're the same, 1 when they aren't
	 */
	private static int compare(String expected, String actual, String name)
	{
		List<String> e = Arrays.asList(expected.replace("\r", "").split("\n", -1));
		List<String> a = Arrays.asList(actual.split("\n", -1));
		if (e.equals(a))
		{
			System.out.println("ok      " + name);
			return 0;
		}
		System.out.println("FAILED  " + name + ": not as expected");
		String dump = "";
		int shownLines = 0;
		for (int i = 0; i < Math.max(e.size(), a.size()) && shownLines < 30; i++)
		{
			String x = i < e.size() ? e.get(i) : "(nothing)", y = i < a.size() ? a.get(i) : "(nothing)";
			if (x.startsWith("=== "))
				dump = x;
			if (x.equals(y))
				continue;
			System.out.println("  line " + (i + 1) + " (" + dump + ")\n    expected: " + x + "\n    written:  " + y);
			shownLines++;
		}
		return 1;
	}

	/**
	 * Deletes a folder and what's in it.
	 *
	 * @param f the folder
	 */
	private static void delete(File f)
	{
		File[] files = f.listFiles();
		if (files != null)
			for (File child : files)
				delete(child);
		f.delete();
	}

	/**
	 * The editor's preferences, in memory: the test's, so the editor's own aren't read
	 * or changed (java -Djava.util.prefs.PreferencesFactory=gui.properties.PitsDialogCheck$MemoryFactory).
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
