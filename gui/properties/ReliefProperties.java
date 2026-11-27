package gui.properties;

import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.util.Vector;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import gui.EditorFrame;
import utils.MutableString;
import utils.circuit.ObjShapeRelief;
import utils.circuit.Reliefs;

public class ReliefProperties extends PropertyPanel
{
	private static final long serialVersionUID = 1L;

	private JTabbedPane		tabbedPane			= null;
	private JButton			addReliefButton		= null;
	private JButton			deleteReliefButton	= null;
	private Reliefs			reliefs				= null;
	private Runnable		reliefAdded			= null;
	private Runnable		allReliefsDeleted	= null;

	ReliefProperties(EditorFrame editorFrame)
	{
		super(editorFrame);
		reliefs = getEditorFrame().getReliefs();
		initialize();
	}

	ReliefProperties(EditorFrame editorFrame, Reliefs reliefs)
	{
		super(editorFrame);
		this.reliefs = reliefs;
		initialize();
	}

	/**
	 * @param reliefAdded run when Add Relief adds a relief, so the Terrain tab
	 *        can name the file it will be saved to
	 */
	void setReliefAdded(Runnable reliefAdded)
	{
		this.reliefAdded = reliefAdded;
	}

	/**
	 * @param allReliefsDeleted run when Delete Relief deletes the last relief of a
	 *        file holding only relief lines, so the Terrain tab can drop the file name
	 */
	void setAllReliefsDeleted(Runnable allReliefsDeleted)
	{
		this.allReliefsDeleted = allReliefsDeleted;
	}

	private void initialize()
	{
		setLayout(null);

		add(getTabbedPane(), null);
		add(getAddReliefButton(), null);
		add(getDeleteReliefButton(), null);
	}

	private JTabbedPane getTabbedPane()
	{
		if (tabbedPane == null)
		{
			tabbedPane = new JTabbedPane();
			tabbedPane.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
			tabbedPane.setBounds(10, 10, 487, 313);

			for (int i = 0; i < reliefs.getReliefs().size(); i++)
			{
				tabbedPane.addTab(tabTitle(i), null, new ReliefPanel(reliefs.getReliefs().get(i)), null);
			}
		}
		return tabbedPane;
	}

	/**
	 * Tabs are numbered by their place, as they are when the dialog opens: the
	 * track's reliefs only change on OK, so they can't be counted for a new one.
	 */
	private static String tabTitle(int index)
	{
		return "relief " + String.valueOf(index + 1);
	}

	/** After a delete, number the tabs that are left 1, 2, 3... again. */
	private void numberTabs()
	{
		for (int i = 0; i < tabbedPane.getTabCount(); i++)
			tabbedPane.setTitleAt(i, tabTitle(i));
	}

	private JButton getAddReliefButton()
	{
		if (addReliefButton == null)
		{
			addReliefButton = new JButton();
			addReliefButton.setBounds(10, 333, 130, 25);
			addReliefButton.setText("Add Relief");
			addReliefButton.addActionListener(new java.awt.event.ActionListener()
			{
				public void actionPerformed(java.awt.event.ActionEvent e)
				{
					ObjShapeRelief relief = new ObjShapeRelief();

					// add points
					Rectangle2D.Double boundingRectangle = getEditorFrame().getBoundingRectangle();
					double center[] = { boundingRectangle.width / 2, boundingRectangle.height / 2 };
					double offset = tabbedPane.getTabCount() * 50;
					relief.setReliefType(ObjShapeRelief.ReliefType.Interior);
					relief.setLineType(ObjShapeRelief.LineType.Open);
					relief.addVertex(new double[] { center[0] - 50, 0, -(center[1] + offset) });
					relief.addVertex(new double[] { center[0] + 50, 0, -(center[1] + offset) });

					tabbedPane.addTab(tabTitle(tabbedPane.getTabCount()), null, new ReliefPanel(relief), null);
					tabbedPane.setSelectedIndex(tabbedPane.getTabCount() - 1);
					if (reliefAdded != null)
						reliefAdded.run();
				}
			});
		}
		return addReliefButton;
	}

	private JButton getDeleteReliefButton()
	{
		if (deleteReliefButton == null)
		{
			deleteReliefButton = new JButton();
			deleteReliefButton.setBounds(155, 333, 140, 25);
			deleteReliefButton.setText("Delete Relief");
			deleteReliefButton.addActionListener(new java.awt.event.ActionListener()
			{
				public void actionPerformed(java.awt.event.ActionEvent e)
				{
					if (tabbedPane.getTabCount() > 0)
					{
						tabbedPane.removeTabAt(tabbedPane.getSelectedIndex());
						numberTabs();
						if (tabbedPane.getTabCount() == 0 && !reliefs.hasOtherContent() && allReliefsDeleted != null)
							allReliefsDeleted.run();
					}
				}
			});
		}
		return deleteReliefButton;
	}

	private class ReliefPanel extends JPanel
	{
		private static final long serialVersionUID = 1L;

		private JLabel				reliefTypeLabel			= new JLabel();
		private JComboBox<String>	reliefTypeComboBox		= null;
		private JLabel				lineTypeLabel			= new JLabel();
		private JComboBox<String>	lineTypeComboBox		= null;
		private ReliefTablePanel	reliefTablePanel		= null;

		private final String[] 		reliefTypes 			= {"interior", "exterior"};
		private int					reliefTypeIndex			= 0;
		private final String[] 		lineTypes 				= {"closed", "open"};
		private int					lineTypeIndex			= 0;
		private Vector<double[]>	vertices				= new Vector<double[]>();
		private final ObjShapeRelief	item;	// what this tab shows and Ok changes

		public ReliefPanel(ObjShapeRelief reliefShape)
		{
			super();
			this.item = reliefShape;
			reliefTypeIndex = reliefShape.isInterior() ? 0 : 1;
			lineTypeIndex = reliefShape.isClosed() ? 0 : 1;
			for (int i = 0; i < reliefShape.getVertices().size(); i++)
			{
				vertices.add(new double[] { reliefShape.getVertices().get(i)[0], reliefShape.getVertices().get(i)[1], reliefShape.getVertices().get(i)[2]});
			}
			initialize();
		}

		private void initialize()
		{
			setLayout(null);

			reliefTypeLabel.setText("Relief Type");
			reliefTypeLabel.setBounds(10, 10, 120, 23);

			reliefTypeComboBox = new JComboBox<String>(reliefTypes);
			reliefTypeComboBox.setBounds(120, 10, 125, 23);
			reliefTypeComboBox.setSelectedIndex(reliefTypeIndex);

			reliefTypeComboBox.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
//					reliefTypeComboBoxChanged();
				}
			});

			lineTypeLabel.setText("Line Type");
			lineTypeLabel.setBounds(10, 37, 120, 23);

			lineTypeComboBox = new JComboBox<String>(lineTypes);
			lineTypeComboBox.setBounds(120, 37, 125, 23);
			lineTypeComboBox.setSelectedIndex(lineTypeIndex);

			lineTypeComboBox.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
//					lineTypeComboBoxChanged();
				}
			});

			add(reliefTypeLabel);
			add(reliefTypeComboBox);
			add(lineTypeLabel);
			add(lineTypeComboBox);
			add(getReliefTablePanel(vertices));
		}

		private ReliefTablePanel getReliefTablePanel(Vector<double[]> vertices)
		{
			if (reliefTablePanel == null)
			{
				reliefTablePanel = new ReliefTablePanel(vertices);
				reliefTablePanel.setBounds(10, 64, 465, 240);
			}
			return reliefTablePanel;
		}

		class ReliefTableModel extends AbstractTableModel
		{
			private static final long serialVersionUID = 1L;

			private final String[] 		columnNames = { null, "X", "Y", "Z" };
			private final Class<?>[] 	columnClass = new Class[]
					{
							Integer.class, Double.class, Double.class, Double.class
					};
			private Vector<double[]> vertices = null;

			ReliefTableModel(Vector<double[]> vertices)
			{
				this.vertices = vertices;
			}

			public int getRowCount()
			{
				return vertices.size();
			}

			public int getColumnCount()
			{
				return columnNames.length;
			}

			public String getColumnName(int columnIndex)
			{
				return columnNames[columnIndex];
			}

			public Class<?> getColumnClass(int columnIndex)
			{
				return columnClass[columnIndex];
			}

			public boolean isCellEditable(int row, int columnIndex)
			{
				if (columnIndex == 1 || columnIndex == 2 || columnIndex == 3)
				{
					return true;
				}
				return false;
			}

			public Object getValueAt(int rowIndex, int columnIndex)
			{
				switch (columnIndex)
				{
				case 0:
					return rowIndex + 1;
				case 1:
					return vertices.get(rowIndex)[0];
				case 2:
					return -vertices.get(rowIndex)[2];
				case 3:
					return vertices.get(rowIndex)[1];
				}
				return null;
			}

			public void setValueAt(Object value, int rowIndex, int columnIndex)
			{
				switch (columnIndex)
				{
				case 1:
					vertices.get(rowIndex)[0] = (Double) value;
					fireTableCellUpdated(rowIndex, columnIndex);
					break;
				case 2:
					vertices.get(rowIndex)[2] = -(Double) value;
					fireTableCellUpdated(rowIndex, columnIndex);
					break;
				case 3:
					vertices.get(rowIndex)[1] = (Double) value;
					fireTableCellUpdated(rowIndex, columnIndex);
					break;
				}
			}

			public void removeRowAt(int row)
			{
				vertices.removeElementAt(row);
				fireTableRowsDeleted(row - 1, vertices.size() - 1);
			}
		}

		class ReliefTablePanel extends JPanel
		{
			private static final long serialVersionUID = 1L;

			JTable 				table		= null;
			JScrollPane 		scrollPane	= null;
			ReliefTableModel	model		= null;

			public ReliefTablePanel(Vector<double[]> vertices)
			{
				super(new GridLayout(1,0));

				model = new ReliefTableModel(vertices);
				table = new JTable(model);
				scrollPane = new JScrollPane(table);
				table.getColumnModel().getColumn(0).setPreferredWidth(25);
				table.setAutoCreateRowSorter(true);
				// not terminateEditOnFocusLost: it silently drops a value the cell refuses,
				// instead Ok keeps a good value and reports a bad one (PropertyPanel.checkNumbers)
				for (int column = 1; column <= 3; column++)
					table.getColumnModel().getColumn(column).setCellEditor(NumberCellEditor.decimal(false));

				JPopupMenu popupMenu = new JPopupMenu();
				JMenuItem deleteItem = new JMenuItem("Delete Row");
				table.addMouseListener(new MouseAdapter()
				{
					public void mouseClicked(MouseEvent me)
					{
						if (SwingUtilities.isRightMouseButton(me) == true)
						{
							int row = table.rowAtPoint(me.getPoint());
							if (table.getSelectedRow() != row)
							{
								table.setRowSelectionInterval(row, row);
							}
						}
					}
				});
				deleteItem.addActionListener(new ActionListener()
				{
					public void actionPerformed(ActionEvent e)
					{
						int row = table.getSelectedRow();
						if (row != -1)
						{
							if (JOptionPane.showConfirmDialog(null, "Delete this row?", "Delete Row", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION)
							{
								model.removeRowAt(table.convertRowIndexToModel(row));
							}
						}
					}
				});
				popupMenu.add(deleteItem);
				table.setComponentPopupMenu(popupMenu);

				add(scrollPane);
			}
		}
	}

	public void exit()
	{
		MutableString stringResult = new MutableString();
		Reliefs reliefs = getEditorFrame().getReliefs();
		// each tab keeps the relief it shows, so deleting a tab can't move one relief's
		// name to another
		Vector<ObjShapeRelief> tabItems = new Vector<ObjShapeRelief>();
		for (int i = 0; i < tabbedPane.getTabCount(); i++)
		{
			ReliefPanel panel = (ReliefPanel) tabbedPane.getComponentAt(i);
			ObjShapeRelief relief = panel.item;
			tabItems.add(relief);
			String reliefType = panel.reliefTypes[panel.reliefTypeIndex];
			if (isDifferent(panel.reliefTypeComboBox.getSelectedItem().toString(), reliefType, stringResult))
			{
				relief.setReliefType(stringResult.getValue().equals(panel.reliefTypes[0]) ? ObjShapeRelief.ReliefType.Interior : ObjShapeRelief.ReliefType.Exterior);
				reliefs.setChanged(true);
				getEditorFrame().documentIsModified = true;
			}
			String lineType = panel.lineTypes[panel.lineTypeIndex];
			if (isDifferent(panel.lineTypeComboBox.getSelectedItem().toString(), lineType, stringResult))
			{
				relief.setLineType(stringResult.getValue().equals(panel.lineTypes[0]) ? ObjShapeRelief.LineType.Closed : ObjShapeRelief.LineType.Open);
				reliefs.setChanged(true);
				getEditorFrame().documentIsModified = true;
			}

			int minVertexCount = Math.min(panel.vertices.size(), relief.getVertices().size());

			if (panel.vertices.size() != relief.getVertices().size())
			{
				getEditorFrame().documentIsModified = true;
				reliefs.setChanged(true);
			}
			for (int j = 0; j < minVertexCount; j++)
			{
				for (int k = 0; k < 3; k++)
				{
					if (panel.vertices.get(j)[k] != relief.getVertices().get(j)[k])
					{
						relief.getVertices().get(j)[k] = panel.vertices.get(j)[k];
						getEditorFrame().documentIsModified = true;
						reliefs.setChanged(true);
					}
				}
			}
			if (panel.vertices.size() < relief.getVertices().size())
			{
				// need to trim vertices
				while (relief.getVertices().size() > panel.vertices.size())
				{
					relief.deleteVertexAt(relief.getVertices().size() - 1);
				}
			}
			else if (relief.getVertices().size() < panel.vertices.size())
			{
				// need to add to vertices
				while (relief.getVertices().size() < panel.vertices.size())
				{
					relief.addVertex(panel.vertices.get(relief.getVertices().size()));
				}
			}
		}
		if (replaceItems(reliefs.getReliefs(), tabItems))
		{
			getEditorFrame().documentIsModified = true;
			reliefs.setChanged(true);
		}
	}
}
