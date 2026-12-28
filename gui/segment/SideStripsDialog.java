/*
 *   SideStripsDialog.java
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
package gui.segment;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.Vector;

import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;

import utils.circuit.SideStrip;

/**
 * CSR, experimental: edits a side's strips (SideStrip), laid out from its inner
 * edge, each with its start and end distances, its start and end widths and its
 * surface. A blank one of a pair is the other one all along.
 */
public final class SideStripsDialog extends JDialog
{
	private static final long serialVersionUID	= 1L;
	private final DefaultTableModel	model;
	private final JTable			table;
	private final Vector<String>	surfaces;
	private List<SideStrip>			result		= null;

	public SideStripsDialog(Window owner, String title, List<SideStrip> strips, Vector<String> surfaces)
	{
		super(owner, title, ModalityType.APPLICATION_MODAL);
		this.surfaces = new Vector<String>(surfaces);
		for (SideStrip strip : strips)
			if (strip.getSurface() != null && !this.surfaces.contains(strip.getSurface()))
				this.surfaces.add(strip.getSurface());
		model = new DefaultTableModel(new Object[] { "Start distance (m)", "End distance (m)", "Start width (m)", "End width (m)", "Surface" }, 0);
		for (SideStrip strip : strips)
			model.addRow(new Object[] { text(strip.getStartDistance()), text(strip.getEndDistance()), text(strip.getStartWidth()),
				text(strip.getEndWidth()), strip.getSurface() });
		table = new JTable(model);
		table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		table.getColumnModel().getColumn(4).setCellEditor(new DefaultCellEditor(new JComboBox<String>(this.surfaces)));
		table.getColumnModel().getColumn(4).setPreferredWidth(200);
		table.setRowHeight(22);

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
		buttons.add(button("Add", () -> {
			stopEditing();
			int row = table.getSelectedRow() < 0 ? model.getRowCount() : table.getSelectedRow() + 1;
			model.insertRow(row, new Object[] { "", "", "1", "1", this.surfaces.isEmpty() ? null : this.surfaces.get(0) });
			table.setRowSelectionInterval(row, row);
		}));
		buttons.add(button("Remove", () -> {
			stopEditing();
			int row = table.getSelectedRow();
			if (row >= 0)
				model.removeRow(row);
		}));
		buttons.add(button("Up", () -> move(-1)));
		buttons.add(button("Down", () -> move(1)));

		JPanel ok = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		ok.add(button("OK", () -> {
			stopEditing();
			List<SideStrip> list = new ArrayList<SideStrip>();
			for (int i = 0; i < model.getRowCount(); i++)
				list.add(new SideStrip(number(model.getValueAt(i, 0)), number(model.getValueAt(i, 1)), number(model.getValueAt(i, 2)),
					number(model.getValueAt(i, 3)), (String) model.getValueAt(i, 4)));
			result = list;
			dispose();
		}));
		ok.add(button("Cancel", this::dispose));

		JPanel south = new JPanel(new BorderLayout());
		south.add(buttons, BorderLayout.WEST);
		south.add(ok, BorderLayout.EAST);
		JLabel note = new JLabel("<html>Strips are laid out from the side's inner edge: one without distances starts where the one before it ends;<br>"
			+ "the last can go without widths and reaches the barrier. The side's own surface fills the rest.<br>"
			+ "A blank one of a pair is the other one all along. They don't carry on to the next segment.</html>");
		note.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
		getContentPane().add(note, BorderLayout.NORTH);
		getContentPane().add(new JScrollPane(table), BorderLayout.CENTER);
		getContentPane().add(south, BorderLayout.SOUTH);
		setSize(720, 320);
		setLocationRelativeTo(owner);
	}

	/** @return the strips after OK, null after Cancel */
	public List<SideStrip> getResult()
	{
		return result;
	}

	private void move(int by)
	{
		stopEditing();
		int row = table.getSelectedRow(), to = row + by;
		if (row < 0 || to < 0 || to >= model.getRowCount())
			return;
		model.moveRow(row, row, to);
		table.setRowSelectionInterval(to, to);
	}

	private void stopEditing()
	{
		if (table.isEditing())
			table.getCellEditor().stopCellEditing();
	}

	private static JButton button(String text, Runnable action)
	{
		JButton b = new JButton(text);
		b.addActionListener(e -> action.run());
		return b;
	}

	private static String text(double v)
	{
		return Double.isNaN(v) ? "" : (v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v));
	}

	private static double number(Object o)
	{
		if (o == null)
			return Double.NaN;
		try
		{
			return Double.parseDouble(o.toString().trim());
		}
		catch (NumberFormatException e)
		{
			return Double.NaN;
		}
	}
}
