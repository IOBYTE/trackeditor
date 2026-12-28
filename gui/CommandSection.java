/*
 *   CommandSection.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package gui;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JToggleButton;
import javax.swing.text.JTextComponent;

/**
 * A command file's section, for a dialog's report (ReportDialog): "[name]", then
 * "name = value" a line, "#" starting a comment. It has every value the dialog
 * used, so a command-line import can run what the dialog did again, the same way
 * (OsmImportDialog.importParameters, OsmFeaturesDialog's). A control whose value
 * goes in (control) counts as in the section, as do the ones the dialog doesn't
 * show for the track (hidden: CSR's experimental options when it isn't
 * experimental) and the fields named as in it (covered: a value worked out from
 * them, or a control that isn't a setting).
 * Finish then names each of the dialog's other controls that holds a value in a
 * comment at the end, so a control added to the dialog and not to its section
 * isn't missed.
 */
final class CommandSection
{
	/** the dialog whose values these are */
	private final Object		dialog;
	/** the section so far */
	private final StringBuilder	text	= new StringBuilder();
	/** the names of the dialog's fields the section has */
	private final Set<String>	covered	= new HashSet<String>();

	/**
	 * A section with only its name, in brackets on its first line.
	 *
	 * @param dialog the dialog whose values it has (its controls are its fields)
	 * @param name the section's name
	 */
	CommandSection(Object dialog, String name)
	{
		this.dialog = dialog;
		text.append('[').append(name).append("]\n");
	}

	/**
	 * Adds a comment.
	 *
	 * @param comment the comment, each of its lines starting "# "
	 */
	void comment(String comment)
	{
		for (String line : comment.split("\\R"))
			text.append("# ").append(line).append('\n');
	}

	/**
	 * Adds a value.
	 *
	 * @param name its name
	 * @param value the value, as a command file has it (yes or no, a number, text on
	 *            one line: oneLine)
	 */
	void line(String name, Object value)
	{
		text.append(name).append(" = ").append(value).append('\n');
	}

	/**
	 * Adds a control's value (value), the control counting as in the section.
	 *
	 * @param name the value's name
	 * @param control one of the dialog's controls
	 */
	void control(String name, JComponent control)
	{
		control(name, control, value(control));
	}

	/**
	 * Adds a value worked out from a control (a number as it was used, not as it was
	 * typed), the control counting as in the section.
	 *
	 * @param name the value's name
	 * @param control one of the dialog's controls
	 * @param value its value as it was used
	 */
	void control(String name, JComponent control, Object value)
	{
		cover(control);
		line(name, value);
	}

	/**
	 * Counts controls as in the section with no line for them: ones the dialog
	 * doesn't show for this track (CSR's experimental options when the track isn't
	 * experimental, another game's), whose values the import doesn't use.
	 *
	 * @param controls some of the dialog's controls
	 */
	void hidden(JComponent... controls)
	{
		for (JComponent control : controls)
			cover(control);
	}

	/**
	 * Counts a control as in the section: the dialog's fields holding it.
	 *
	 * @param control one of the dialog's controls
	 */
	private void cover(JComponent control)
	{
		for (Field field : dialog.getClass().getDeclaredFields())
		{
			try
			{
				field.setAccessible(true);
				if (field.get(dialog) == control)
					covered.add(field.getName());
			}
			catch (ReflectiveOperationException | RuntimeException e)
			{
				// (not this one)
			}
		}
	}

	/**
	 * Counts some of the dialog's controls as in the section: a value worked out from
	 * them, or ones that aren't settings (what a click on a map does, a search).
	 *
	 * @param fields the fields' names
	 */
	void covered(String... fields)
	{
		covered.addAll(Arrays.asList(fields));
	}

	/**
	 * The section, with a comment at the end for each of the dialog's controls with a
	 * value that it doesn't have.
	 *
	 * @return the section, each line ending with a line break
	 */
	String finish()
	{
		StringBuilder b = new StringBuilder(text);
		for (Field field : dialog.getClass().getDeclaredFields())
		{
			if (Modifier.isStatic(field.getModifiers()) || !JComponent.class.isAssignableFrom(field.getType()) || covered.contains(field.getName()))
				continue;
			try
			{
				field.setAccessible(true);
				Object c = field.get(dialog);
				if (c instanceof JComponent && value((JComponent) c) != null && !(c instanceof JLabel))
					b.append("# also in the dialog, not in this list: ").append(field.getName()).append(" = ").append(value((JComponent) c)).append('\n');
			}
			catch (ReflectiveOperationException | RuntimeException e)
			{
				// (not readable)
			}
		}
		return b.toString();
	}

	/**
	 * A control's value as a command file has it.
	 *
	 * @param control a control
	 * @return yes or no, the item chosen, or the text as typed; null for a control
	 *         that holds none (a button, a label)
	 */
	static String value(JComponent control)
	{
		if (control instanceof JToggleButton)
			return ((JToggleButton) control).isSelected() ? "yes" : "no";
		if (control instanceof JComboBox)
		{
			Object item = ((JComboBox<?>) control).getSelectedItem();
			return item == null ? "none" : String.valueOf(item);
		}
		if (control instanceof JTextComponent && !(control instanceof JEditorPane))
			return ((JTextComponent) control).getText().trim();
		return null;
	}

	/**
	 * Some text on one line, as a command file's value has it.
	 *
	 * @param text the text, maybe null
	 * @return it with its line breaks made spaces and its ends trimmed; empty for null
	 */
	static String oneLine(String text)
	{
		return text == null ? "" : text.replaceAll("\\R+", " ").trim();
	}
}
