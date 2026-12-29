/*
 *   ReportDialog.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.io.File;
import java.io.IOException;
import java.util.function.Supplier;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;

/**
 * A step's report, as the popup at its end shows it, with Save report next to OK:
 * Save report keeps the report (utils.Reports: the popup's text, then every value
 * the step used) in the track's reports folder, and says where.
 */
public final class ReportDialog
{
	private ReportDialog()
	{
	}

	/**
	 * Shows the report and waits until it's closed.
	 *
	 * @param parent the window it's over
	 * @param title its title
	 * @param message what it says (text, as JOptionPane takes it)
	 * @param messageType a JOptionPane message type (INFORMATION_MESSAGE...)
	 * @param trackPath the track's folder, where the reports folder is; null for none (Save report is off)
	 * @param step the step, as the report's file name has it (such as "OSM track import")
	 * @param track the track's name, for the report's heading
	 * @param report the whole report to save: the popup's text and the values used
	 */
	public static void show(Component parent, String title, Object message, int messageType, String trackPath, String step, String track,
		Supplier<String> report)
	{
		// the run of the chain it's of, as the step ends (Save report may be pressed after the chain)
		utils.Reports.Run run = utils.Reports.run(step);
		JLabel saved = new JLabel(" ");
		saved.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));
		JPanel body = new JPanel(new BorderLayout());
		body.add(message instanceof Component ? (Component) message : new JLabel(), BorderLayout.CENTER);
		if (!(message instanceof Component))
		{
			// as JOptionPane lays out text: a line a row
			JPanel lines = new JPanel();
			lines.setLayout(new javax.swing.BoxLayout(lines, javax.swing.BoxLayout.Y_AXIS));
			for (String line : String.valueOf(message).split("\\R", -1))
				lines.add(new JLabel(line.isEmpty() ? " " : line));
			body.removeAll();
			body.add(lines, BorderLayout.CENTER);
		}
		body.add(saved, BorderLayout.SOUTH);
		JButton save = new JButton("Save report");
		JButton ok = new JButton("OK");
		JOptionPane pane = new JOptionPane(body, messageType, JOptionPane.DEFAULT_OPTION, null, new Object[] { save, ok }, ok);
		save.setEnabled(trackPath != null && report != null);
		save.setToolTipText("<html>Saves this report, with every value the " + step + " used, as a text file in the track's "
			+ utils.Reports.NAME + " folder<br>(its name starts with the date and time, so the reports sort in the order they were made)</html>");
		save.addActionListener(e -> {
			try
			{
				File file = utils.Reports.save(trackPath, step, track, run, report.get());
				saved.setText("Saved: " + utils.Reports.NAME + File.separator + file.getName());
				saved.setToolTipText(file.getAbsolutePath());
				save.setEnabled(false);
			}
			catch (IOException | RuntimeException ex)
			{
				JOptionPane.showMessageDialog(pane, "The report couldn't be saved: " + ex.getMessage(), title, JOptionPane.ERROR_MESSAGE);
			}
			JDialog dialog = (JDialog) javax.swing.SwingUtilities.getWindowAncestor(pane);
			if (dialog != null)
				dialog.pack();
		});
		ok.addActionListener(e -> pane.setValue(ok));
		JDialog dialog = pane.createDialog(parent, title);
		dialog.setVisible(true);
		dialog.dispose();
	}
}
