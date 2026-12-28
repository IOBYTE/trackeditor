package gui.properties;

import java.awt.Color;
import java.awt.Component;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Set;
import java.util.Vector;

import javax.swing.DefaultCellEditor;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableColumn;

import gui.EditorFrame;
import gui.TrackObjectDialog;
import utils.MutableString;
import utils.circuit.GraphicObject;

public final class GraphicObjectProperties extends PropertyPanel implements PropertyPanel.NameChecked
{
	private static final long serialVersionUID = 1L;

	private final int 					ROW_INDEX				= 0;
	private final int 					NAME_INDEX				= 1;
	private final int 					OBJECT_INDEX 			= 2;
	private final int 					COLOR_INDEX				= 3;
	private final int 					TRACK_X_INDEX			= 4;
	private final int 					TRACK_Y_INDEX			= 5;
	private final int 					ORIENTATION_INDEX		= 6;
	private final int 					HEIGHT_INDEX			= 7;

	private GraphicObjectTablePanel		graphicObjectTablePanel	= null;
	private Vector<GraphicObject>		graphicObjects			= null;
	private Vector<GraphicObjectData>	data					= new Vector<GraphicObjectData>();

	public GraphicObjectProperties(EditorFrame editorFrame)
	{
		super(editorFrame);
		initialize();
	}

	private void initialize()
	{
		setLayout(null);
		graphicObjects = getEditorFrame().getGraphicObjects();
		add(getGraphicObjectTablePanel(), null);
		getEditorFrame().setGraphicObjectProperties(this);
	}

	public Vector<GraphicObjectData> getData()
	{
		return data;
	}
	
	public void addData(GraphicObjectData graphicObjectData)
	{
		graphicObjectTablePanel.model.addRow(graphicObjectData);
	}

	private GraphicObjectTablePanel getGraphicObjectTablePanel()
	{
		if (graphicObjectTablePanel == null)
		{
			graphicObjectTablePanel = new GraphicObjectTablePanel(graphicObjects);
			graphicObjectTablePanel.setBounds(10, 10, 485, 347);
		}
		return graphicObjectTablePanel;
	}

	public class ColorRenderer extends DefaultTableCellRenderer
	{
		private static final long serialVersionUID = 1L;

		public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
				boolean hasFocus, int row, int column)
		{
			Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
			JLabel label = (JLabel)c;

			if (column == COLOR_INDEX)
			{
				int rgb = Integer.decode(value.toString());
				Color color = new Color((rgb >> 16) & 0xff, (rgb >> 8) & 0xff, rgb & 0xff);
				label.setBackground(color);
				if ((color.getRed()*0.299 + color.getGreen()*0.587 + color.getBlue()*0.114) > 186)
				{
					label.setForeground(Color.BLACK);
				}
				else
				{
					label.setForeground(Color.WHITE);
				}
			}
			else
			{
				if (column == NAME_INDEX)
				{
					// TODO this needs to change the other cells if there was a conflict that is now fixed
					label.setBackground(Color.WHITE);
					String newName = (String) value;
					for (int i = 0; i < data.size(); i++)
					{
						if (i != row)
						{
							if (data.get(i).name.equals(newName))
							{
								label.setBackground(Color.RED);
								break;
							}
						}
					}					
				}
				else					
					label.setBackground(Color.WHITE);
				label.setForeground(Color.BLACK);
			}

			return label;
		}
	}

	public void getDataFromGraphicObjects(Vector<GraphicObject> graphObjects)
	{
		data.clear();

		for (GraphicObject object : graphObjects)
		{
			String name = object.getName();

			if (name == null)
			{
				name = new String("Unknown");
			}

			data.add(new GraphicObjectData(object, name, object.getComment(), object.getColor(), object.getX(), object.getY(), object.getOrientation(), object.getHeight()));
		}
	}

	class GraphicObjectTableModel extends AbstractTableModel
	{
		private static final long serialVersionUID = 1L;

		private final String[] 		columnNames = { null, "Name", "Object", "Color", "Track X", "Track Y", "Orientation", "Height" };
		private final Class<?>[] 	columnClass = new Class[]
				{
						Integer.class, String.class, String.class, Integer.class, Double.class, Double.class, Double.class, Double.class
				};
		GraphicObjectTableModel(Vector<GraphicObject>	graphicObjects)
		{
			getDataFromGraphicObjects(graphicObjects);
		}

		public int getRowCount()
		{
			return data.size();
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
			if (columnIndex == ROW_INDEX || columnIndex == COLOR_INDEX)
			{
				return false;
			}
			return true;
		}

		public Object getValueAt(int rowIndex, int columnIndex)
		{
			GraphicObjectData datum = data.get(rowIndex);

			switch (columnIndex)
			{
			case ROW_INDEX:
				return rowIndex + 1;
			case NAME_INDEX:
				return datum.name;
			case OBJECT_INDEX:
				return getEditorFrame().getObjectColorName(datum.color);
			case COLOR_INDEX:
				return String.format("0x%06X", datum.color);
			case TRACK_X_INDEX:
				return datum.trackX;
			case TRACK_Y_INDEX:
				return datum.trackY;
			case ORIENTATION_INDEX:
				if (datum.orientation != null && !Double.isNaN(datum.orientation))
				{
					return datum.orientation;
				}
				return null;
			case HEIGHT_INDEX:
				if (datum.height != null && !Double.isNaN(datum.height))
				{
					return datum.height;
				}
				return null;
			}
			return null;
		}

		public void setValueAt(Object value, int rowIndex, int columnIndex)
		{
			GraphicObjectData datum = data.get(rowIndex);

			switch (columnIndex)
			{
			case NAME_INDEX:
				datum.name = (String) value;
				fireTableCellUpdated(rowIndex, columnIndex);
				break;
			case OBJECT_INDEX:
			{
				String objectName = (String) value;
				if ("Unknown".equals(objectName))
				{
					// the row's own color: rows can be deleted or added, so the row
					// number doesn't match the track's objects any more
					datum.color = datum.originalColor;
				}
				else
				{
					datum.color = getEditorFrame().getObjectColor(objectName);
				}
				fireTableCellUpdated(rowIndex, COLOR_INDEX);
				fireTableCellUpdated(rowIndex, columnIndex);
				break;
			}
			case COLOR_INDEX:
				datum.color = (Integer) value;
				fireTableCellUpdated(rowIndex, columnIndex);
				fireTableCellUpdated(rowIndex, OBJECT_INDEX);
				break;
			case TRACK_X_INDEX:
				datum.trackX = (Double) value;
				fireTableCellUpdated(rowIndex, columnIndex);
				break;
			case TRACK_Y_INDEX:
				datum.trackY = (Double) value;
				fireTableCellUpdated(rowIndex, columnIndex);
				break;
			case ORIENTATION_INDEX:
				datum.orientation = (Double) value;
				fireTableCellUpdated(rowIndex, columnIndex);
				break;
			case HEIGHT_INDEX:
				datum.height = (Double) value;
				fireTableCellUpdated(rowIndex, columnIndex);
				break;
			}
		}

		public void removeRowAt(int row)
		{
			data.removeElementAt(row);
			fireTableRowsDeleted(row - 1, data.size() - 1);
		}
		
		public void addRow(GraphicObjectData graphicObjectData)
		{
			data.add(graphicObjectData);
			fireTableRowsInserted(data.size() - 1, data.size() - 1);
		}
	}

	public void setUpNameColumn(JTable table, TableColumn nameColumn, Set<String> names)
	{
		//Set up the editor for the name cells.
		JComboBox<String> comboBox = new JComboBox<String>();

		Iterator<String> it = names.iterator();
		while (it.hasNext())
		{
			comboBox.addItem(it.next());
		}

		comboBox.addItem("Unknown");

		nameColumn.setCellEditor(new DefaultCellEditor(comboBox));

		//Set up tool tips for the name cells.
		DefaultTableCellRenderer renderer = new DefaultTableCellRenderer();
		//renderer.setToolTipText("Click to change object name");
		nameColumn.setCellRenderer(renderer);
	}

	class GraphicObjectTablePanel extends JPanel
	{
		private static final long serialVersionUID = 1L;

		JTable 					table		= null;
		JScrollPane 			scrollPane	= null;
		GraphicObjectTableModel	model		= null;

		public GraphicObjectTablePanel(Vector<GraphicObject> graphicObjects)
		{
			super(new GridLayout(1,0));

			model = new GraphicObjectTableModel(graphicObjects);
			table = new JTable(model);
			scrollPane = new JScrollPane(table);
			table.getColumnModel().getColumn(ROW_INDEX).setPreferredWidth(35);
			table.getColumnModel().getColumn(OBJECT_INDEX).setPreferredWidth(120);
			table.setDefaultRenderer(Integer.class, new ColorRenderer());
			table.setDefaultRenderer(String.class, new ColorRenderer());
			table.setAutoCreateRowSorter(true);
			// not terminateEditOnFocusLost: it silently drops a value the cell refuses,
			// instead Ok keeps a good value and reports a bad one (PropertyPanel.checkNumbers)

			Set<String> names = getEditorFrame().getObjectColorNames();

			setUpNameColumn(table, table.getColumnModel().getColumn(OBJECT_INDEX), names);
			table.getColumnModel().getColumn(TRACK_X_INDEX).setCellEditor(NumberCellEditor.decimal(false));
			table.getColumnModel().getColumn(TRACK_Y_INDEX).setCellEditor(NumberCellEditor.decimal(false));
			table.getColumnModel().getColumn(ORIENTATION_INDEX).setCellEditor(NumberCellEditor.decimal(true));
			table.getColumnModel().getColumn(HEIGHT_INDEX).setCellEditor(NumberCellEditor.decimal(true));

			table.addMouseListener(new MouseAdapter()
			{
				@Override
				public void mouseClicked(MouseEvent me)
				{
					if (SwingUtilities.isRightMouseButton(me) == true)
					{
						int row = table.rowAtPoint(me.getPoint());
						if (row != -1)
						{
							table.setRowSelectionInterval(row, row);
							if (me.getComponent() instanceof JTable )
							{
								JPopupMenu popup = createPopupMenu(graphicObjectTablePanel);
								popup.show(me.getComponent(), me.getX(), me.getY());
							}
						}
					}
				}
			});

			add(scrollPane);
		}

		void dataChanged()
		{
			model.fireTableDataChanged();
		}
	}

	public JPopupMenu createPopupMenu(GraphicObjectTablePanel panel)
	{
		if (panel.table.isEditing())
		{
			int row = panel.table.getEditingRow();
			int col = panel.table.getEditingColumn();
			if (row < panel.table.getRowCount())
			{
				TableCellEditor cellEditor = panel.table.getCellEditor(row, col);
				cellEditor.stopCellEditing();
			}
		}

		JPopupMenu popupMenu = new JPopupMenu();
		JMenuItem editItem = new JMenuItem("Edit Object");
		JMenuItem deleteItem = new JMenuItem("Delete Object");
		JMenuItem deleteAllColorItem = new JMenuItem("Delete All Objects With This Color");

		editItem.addActionListener(new ActionListener()
		{
			public void actionPerformed(ActionEvent e)
			{
				int row = panel.table.getSelectedRow();
				if (row != -1)
				{
					// the model row: with the table sorted the row on screen is a different one
					row = panel.table.convertRowIndexToModel(row);
					GraphicObjectData datum = data.elementAt(row);

					TrackObjectDialog editObjectDialog = new TrackObjectDialog(getEditorFrame(), false, datum, data);

					editObjectDialog.setModal(true);
					editObjectDialog.setVisible(true);

					if (editObjectDialog.isChanged())
					{
						panel.model.setValueAt(datum.name, row, NAME_INDEX);
						panel.model.setValueAt(datum.color, row, COLOR_INDEX);
						panel.model.setValueAt(datum.orientation, row, ORIENTATION_INDEX);
						panel.model.setValueAt(datum.height, row, HEIGHT_INDEX);

						getEditorFrame().documentIsModified = true;
					}
				}
			}
		});

		deleteItem.addActionListener(new ActionListener()
		{
			public void actionPerformed(ActionEvent e)
			{
				int row = panel.table.getSelectedRow();
				if (row != -1)
				{
					if (JOptionPane.showConfirmDialog(null, "Delete this object?", "Delete Object", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION)
					{
						panel.model.removeRowAt(panel.table.convertRowIndexToModel(row));
					}
				}
			}
		});
		deleteAllColorItem.addActionListener(new ActionListener()
		{
			public void actionPerformed(ActionEvent e)
			{
				int row = panel.table.getSelectedRow();
				if (row != -1)
				{
					if (JOptionPane.showConfirmDialog(null, "Delete all objects with this color?", "Delete Objects With Color", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION)
					{
						int color = data.elementAt(panel.table.convertRowIndexToModel(row)).color;
						Vector<Integer> toDelete = new Vector<Integer>();
						for (int i = 0; i < data.size(); i++)
						{
							if (color == data.elementAt(i).color)
							{
								toDelete.add(i);
							}
						}
						Collections.sort(toDelete, new Comparator<Integer>()
						{
							@Override
							public int compare(Integer o1, Integer o2)
							{
								// Changing the order of the elements
								return o2 - o1;
							}
						});
						for (int i = 0; i < toDelete.size(); i++)
						{
							panel.model.removeRowAt(toDelete.elementAt(i));
						}
					}
				}
			}
		});

		popupMenu.add(editItem);
		popupMenu.add(deleteItem);
		popupMenu.add(deleteAllColorItem);

		return popupMenu;
	}

	/**
	 * Each object is a section named after it: a missing name stops the track from
	 * being saved, and the game can't load a track with two objects of the same name.
	 */
	public String checkNames()
	{
		if (graphicObjectTablePanel == null)
			return null;
		JTable table = graphicObjectTablePanel.table;
		if (table.isEditing())
			table.getCellEditor().stopCellEditing();
		java.util.Map<String, Integer> first = new java.util.HashMap<String, Integer>();
		for (int i = 0; i < data.size(); i++)
		{
			String name = data.get(i).name;
			String problem = null;
			if (name == null || name.trim().isEmpty())
				problem = "needs a name";
			else if (name.contains("/"))
				problem = "the name \"" + name + "\" can't contain /";
			else if (first.containsKey(name))
				problem = "the name \"" + name + "\" is also used by row " + (first.get(name) + 1) + ", and the game can't load a track with two of the same name";
			else
				first.put(name, i);
			if (problem != null)
			{
				int row = table.convertRowIndexToView(i);
				table.setRowSelectionInterval(row, row);
				table.scrollRectToVisible(table.getCellRect(row, NAME_INDEX, true));
				return "row " + (i + 1) + ": " + problem;
			}
		}
		return null;
	}

	/**
	 * Writes the table back to the objects. Each row goes to the object it was
	 * read from, not to the object at its position: undo steps refer to the
	 * objects themselves, so after a row is deleted an undo must still find the
	 * object it changed. Deleted rows drop their objects and added rows make new
	 * ones; the list stays the same Vector, which undo steps also hold.
	 */
	public void exit()
	{
		MutableString stringResult = new MutableString();
		Vector<GraphicObject> rowObjects = new Vector<GraphicObject>(data.size());
		Set<GraphicObject> used = Collections.newSetFromMap(new IdentityHashMap<GraphicObject, Boolean>());
		boolean modified = false;

		for (GraphicObjectData datum : data)
		{
			GraphicObject object = datum.object;

			if (object == null || !graphicObjects.contains(object) || !used.add(object))
			{
				object = new GraphicObject(datum.name, datum.color, new Point2D.Double(datum.trackX, datum.trackY));
				object.setComment(datum.comment);

				if (datum.orientation != null && !Double.isNaN(datum.orientation))
				{
					object.setOrientation(datum.orientation);
				}

				if (datum.height != null && !Double.isNaN(datum.height))
				{
					object.setHeight(datum.height);
				}
				rowObjects.add(object);
				modified = true;
				continue;
			}
			rowObjects.add(object);

			if (isDifferent(datum.name, object.getName(), stringResult))
			{
				object.setName(stringResult.getValue());
				modified = true;
			}

			if (isDifferent(datum.comment, object.getComment(), stringResult))
			{
				object.setComment(stringResult.getValue());
				modified = true;
			}

			if (!datum.color.equals(object.getColor()))
			{
				object.setColor(datum.color);
				modified = true;
			}

			if (!datum.trackX.equals(object.getX()))
			{
				object.setX(datum.trackX);
				modified = true;
			}

			if (!datum.trackY.equals(object.getY()))
			{
				object.setY(datum.trackY);
				modified = true;
			}

			if (datum.orientation == null)
			{
				if (!Double.isNaN(object.getOrientation()))
				{
					object.setOrientation(Double.NaN);
					modified = true;
				}
			}
			else if (!datum.orientation.equals(object.getOrientation()))
			{
				object.setOrientation(datum.orientation);
				modified = true;
			}

			if (datum.height == null)
			{
				if (!Double.isNaN(object.getHeight()))
				{
					object.setHeight(Double.NaN);
					modified = true;
				}
			}
			else if (!datum.height.equals(object.getHeight()))
			{
				object.setHeight(datum.height);
				modified = true;
			}
		}

		if (replaceItems(graphicObjects, rowObjects))
		{
			modified = true;
		}

		if (modified)
		{
			getEditorFrame().documentIsModified = true;
		}
	}
}
