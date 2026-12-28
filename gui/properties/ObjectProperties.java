/*
 *   ObjectProperties.java
 *   Created on 14 June 2022
 *
 *    The ObjectProperties.java is part of TrackEditor-0.7.0.
 *
 *    TrackEditor-0.7.0 is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    TrackEditor-0.7.0 is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 *
 *    You should have received a copy of the GNU General Public License
 *    along with TrackEditor-0.7.0; if not, write to the Free Software
 *    Foundation, Inc., 59 Temple Place, Suite 330, Boston, MA  02111-1307  USA
 */
package gui.properties;

import java.awt.Color;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.Vector;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.colorchooser.AbstractColorChooserPanel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;

import gui.EditorFrame;
import utils.Properties;
import utils.MutableDouble;
import utils.MutableInteger;
import utils.MutableString;
import utils.circuit.TrackObject;

/**
 * @author Robert Reif
 *
 * TODO To change the template for this generated type comment go to Window -
 * Preferences - Java - Code Style - Code Templates
 */
public final class ObjectProperties extends PropertyPanel
{
	private static final long serialVersionUID = 1L;

	static private TrackObject	objectCopy				= null;
	private	Boolean				defaultObjects			= false;
	private int					offset					= 0;

	private JCheckBox			defaultObjectsCheckBox	= null;
	private JButton				addObjectButton			= null;
	private JButton				deleteObjectButton		= null;
	private	JButton				copyObjectButton		= null;
	private	JButton				pasteObjectButton		= null;
	private JTabbedPane			tabbedPane				= null;

	/**
	 *
	 */
	public ObjectProperties(EditorFrame editorFrame, Boolean defaultObjects)
	{
		super(editorFrame);
		this.defaultObjects = defaultObjects;
		initialize();
    }

	/**
	 * This method initializes this
	 *
	 * @return void
	 */
	private void initialize()
	{
		this.setLayout(null);
		this.setBorder(javax.swing.BorderFactory.createEtchedBorder(javax.swing.border.EtchedBorder.LOWERED));
		if (!defaultObjects)
		{
			offset = 33;
			this.add(getDefaultObjectsCheckBox());
		}
		this.add(getTabbedPane(), null);

		if (!defaultObjects)
		{
			this.add(getAddObjectButton(), null);
			this.add(getDeleteObjectButton(), null);
			this.add(getPasteObjectButton(), null);
		}
		this.add(getCopyObjectButton(), null);
	}

	private JCheckBox getDefaultObjectsCheckBox()
	{
		if (defaultObjectsCheckBox == null)
		{
			defaultObjectsCheckBox	= new JCheckBox("Default Objects");
			defaultObjectsCheckBox.setBounds(10, 10, 220, 23);
			defaultObjectsCheckBox.setSelected(getEditorFrame().getTrackData().getHasObjectsReference());
		}
		return defaultObjectsCheckBox;
	}

	/**
	 * This method initializes addObjectpingButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getAddObjectButton()
	{
		if (addObjectButton == null)
		{
			addObjectButton = new JButton();
			addObjectButton.setBounds(10, 414 + offset, 120, 25);
			addObjectButton.setText("Add Object");
			addObjectButton.addActionListener(new java.awt.event.ActionListener()
			{
				public void actionPerformed(java.awt.event.ActionEvent e)
				{
					String name = uniqueName(tabbedPane, "object");
					TrackObject object = new TrackObject();

					object.setName(name);

					tabbedPane.addTab(name, null, new ObjectPanel(object), null);
					tabbedPane.setSelectedIndex(tabbedPane.getTabCount() - 1);
				}
			});
		}
		return addObjectButton;
	}

	/**
	 * This method initializes deleteObjectButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getDeleteObjectButton()
	{
		if (deleteObjectButton == null)
		{
			deleteObjectButton = new JButton();
			deleteObjectButton.setBounds(140, 414 + offset, 120, 25);
			deleteObjectButton.setText("Delete Object");
			deleteObjectButton.addActionListener(new java.awt.event.ActionListener()
			{
				public void actionPerformed(java.awt.event.ActionEvent e)
				{
					if (tabbedPane.getTabCount() > 0)
					{
						tabbedPane.removeTabAt(tabbedPane.getSelectedIndex());
					}
				}
			});
		}
		return deleteObjectButton;
	}

	/**
	 * This method initializes copyObjectButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getCopyObjectButton()
	{
		if (copyObjectButton == null)
		{
			copyObjectButton = new JButton();
			copyObjectButton.setBounds(270, 414 + offset, 120, 25);
			copyObjectButton.setText("Copy Object");
			copyObjectButton.addActionListener(new java.awt.event.ActionListener()
			{
				public void actionPerformed(java.awt.event.ActionEvent e)
				{
					// nothing to copy when the track has no objects of its own
					if (getTabbedPane().getSelectedComponent() == null)
						return;
					objectCopy = new TrackObject();
					setObjectFromPanel(objectCopy, (ObjectPanel) getTabbedPane().getSelectedComponent());
				}
			});
		}
		return copyObjectButton;
	}

	/**
	 * This method initializes pasteObjectButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getPasteObjectButton()
	{
		if (pasteObjectButton == null)
		{
			pasteObjectButton = new JButton();
			pasteObjectButton.setBounds(400, 414 + offset, 120, 25);
			pasteObjectButton.setText("Paste Object");
			pasteObjectButton.addActionListener(new java.awt.event.ActionListener()
			{
				public void actionPerformed(java.awt.event.ActionEvent e)
				{
					if (objectCopy != null)
					{
						if (getTabbedPane().getSelectedIndex() == -1)
						{
							String name = uniqueName(tabbedPane, "object");
							TrackObject object = new TrackObject();

							object.setName(name);

							tabbedPane.addTab(name, null, new ObjectPanel(object), null);
							tabbedPane.setSelectedIndex(0);
						}

						// the tab keeps its own name: the copy's name would be used twice
						ObjectPanel panel = (ObjectPanel) getTabbedPane().getSelectedComponent();
						String name = panel.nameTextField.getText();
						setPanelFromObject(objectCopy, (ObjectPanel) getTabbedPane().getSelectedComponent());
						panel.nameTextField.setText(name);
					}
				}
			});
		}
		return pasteObjectButton;
	}

	/**
	 * This method initializes tabbedPane
	 *
	 * @return javax.swing.JTabbedPane
	 */
	private JTabbedPane getTabbedPane()
	{
		if (tabbedPane == null)
		{
			tabbedPane = new JTabbedPane();
			tabbedPane.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
			tabbedPane.setBounds(10, 10 + offset, 510, 394);

			Vector<TrackObject> objects = null;
			if (defaultObjects)
			{
				objects = getEditorFrame().getDefaultObjects();
			}
			else
			{
				objects = getEditorFrame().getTrackData().getObjects();
			}

			for (int i = 0; i < objects.size(); i++)
	        {
				TrackObject object = objects.elementAt(i);
				tabbedPane.addTab(object.getName(), null, new ObjectPanel(object), null);
			}
			SwingUtilities.invokeLater( new Runnable()
			{
				public void run()
				{
					int lastTab = getEditorFrame().getProject().getPropertiesEditorObjectTab();
					if (lastTab == -1 && tabbedPane.getTabCount() > 0)
					{
						lastTab = 0;
					}
					if (lastTab < tabbedPane.getTabCount())
					{
						tabbedPane.setSelectedIndex(lastTab);
					}
				}
			});
		}
		return tabbedPane;
	}

	private class ObjectPanel extends JPanel
	{
		private static final long serialVersionUID = 1L;

		private final TrackObject	item;	// what this tab shows and Ok changes
		private JLabel				nameLabel				= new JLabel();
		private JTextField 			nameTextField			= new JTextField();
		private JLabel				objectLabel				= new JLabel();
		private JTextField			objectTextField			= new JTextField();
		private JLabel				commentLabel			= new JLabel();
		private JTextField			commentTextField		= new JTextField();
		private JLabel				colorLabel				= new JLabel();
		private JTextField			colorTextField			= new JTextField();
		private JLabel				orientationTypeLabel	= new JLabel();
		private JComboBox<String>	orientationTypeComboBox	= null;
		private JLabel				orientationLabel		= new JLabel();
		private JTextField			borderDistanceTextField	= hintTextField("1.0 (default)");
		private JLabel				borderDistanceLabel		= new JLabel();
		private JTextField			orientationTextField	= hintTextField("0.0 (default)");
		private JLabel				deltaHeightLabel		= new JLabel();
		private JTextField			deltaHeightTextField	= hintTextField("0.0 (default)");
		private JLabel				deltaVertLabel			= new JLabel();
		private JTextField			deltaVertTextField		= hintTextField("5.0 (default)");
		private JLabel				scaleTypeLabel			= new JLabel();
		private JComboBox<String>	scaleTypeComboBox		= null;
		private JLabel				scaleLabel				= new JLabel();
		private JTextField			scaleTextField			= hintTextField("1.0 (default)");
		private JLabel				scaleMinLabel			= new JLabel();
		private JTextField			scaleMinTextField		= hintTextField("0.5 (default)");
		private JLabel				scaleMaxLabel			= new JLabel();
		private JTextField			scaleMaxTextField		= hintTextField("2.0 (default)");
		private JLabel				useMaterialLabel		= new JLabel();
		private JComboBox<String>	useMaterialComboBox		= null;
		private JButton				objectButton			= null;
		private JButton				colorButton				= null;

		private double				lastScale				= 1.0;
		private double				lastScaleMin			= 0.5;
		private double				lastScaleMax			= 2.0;


		/**
		 *
		 */
		public ObjectPanel(TrackObject object)
		{
			super();
			this.item = object;
			initialize(object);
		}

		/**
		 *
		 */
		private void initialize(TrackObject object)
		{
			if (object.getScaleType() != null && object.getScaleType().equals("random"))
			{
				lastScaleMin = object.getScaleMin();
				lastScaleMax = object.getScaleMax();
			}
			else if (object.getScaleType() != null && object.getScaleType().equals("fixed"))
			{
				lastScale = object.getScale();
			}

			setLayout(null);

			addLabel(this, 0, nameLabel, "Name", 160);
			addLabel(this, 1, objectLabel, "Object", 160);
			addLabel(this, 2, commentLabel, "Comment", 160);
			addLabel(this, 3, colorLabel, "Color", 160);
			addLabel(this, 4, orientationTypeLabel, "Orientation Type", 160);

			addTextField(this, 0, nameTextField, object.getName(), 120, 220);
			markItemName(nameTextField);
			addTextField(this, 1, objectTextField, object.getObject(), 120, 290);
			// the tool tip says where the model is, or that it isn't found (in red)
			showObjectFileFound(objectTextField);
			addTextField(this, 2, commentTextField, object.getComment(), 120, 380);
			addTextField(this, 3, colorTextField, toHexString(object.getColor()), 120, 125);
			setHexTextField(colorTextField, object.getColor());

			add(getOrientationTypeComboBox(), null);
			selectItem(getOrientationTypeComboBox(), object.getOrientationType());

			// TORCS trackgen reads neither the border distance nor the scale settings
			boolean speedDreams = getEditorFrame().getGameType().hasSpeedDreamsTrackgenKeys();
			int row = 5;
			if (speedDreams)
			{
				addLabel(this, row, borderDistanceLabel, "Border Distance", 160);
				addTextField(this, row++, borderDistanceTextField, object.getBorderDistance(), 120, 125);
				showFileText(borderDistanceTextField, object, "border distance");
			}
			addLabel(this, row, orientationLabel, "Orientation", 160);
			addTextField(this, row++, orientationTextField, object.getOrientation(), 120, 125);
			showFileText(orientationTextField, object, "orientation");
			addLabel(this, row, deltaHeightLabel, "Delta Height", 160);
			addTextField(this, row++, deltaHeightTextField, object.getDeltaHeight(), 120, 125);
			showFileText(deltaHeightTextField, object, "delta height");
			addLabel(this, row, deltaVertLabel, "Delta Vert", 160);
			addTextField(this, row++, deltaVertTextField, object.getDeltaVert(), 120, 125);
			showFileText(deltaVertTextField, object, "delta vert");

			// the scale fields are filled in even when they aren't shown, as the scale
			// type's listener uses them
			selectItem(getScaleTypeComboBox(), object.getScaleType());
			setTextField(scaleTextField, object.getScale());
			setTextField(scaleMinTextField, object.getScaleMin());
			setTextField(scaleMaxTextField, object.getScaleMax());
			if (speedDreams)
			{
				addLabel(this, row, scaleTypeLabel, "Scale Type", 160);
				add(getScaleTypeComboBox(), null);
				addLabel(this, row + 1, scaleLabel, "Scale", 160);
				addTextField(this, row + 1, scaleTextField, object.getScale(), 120, 125);
				showFileText(scaleTextField, object, "scale");
				addLabel(this, row + 2, scaleMinLabel, "Scale Min", 160);
				addTextField(this, row + 2, scaleMinTextField, object.getScaleMin(), 120, 125);
				showFileText(scaleMinTextField, object, "scale min");
				addLabel(this, row + 3, scaleMaxLabel, "Scale Max", 160);
				addTextField(this, row + 3, scaleMaxTextField, object.getScaleMax(), 120, 125);
				showFileText(scaleMaxTextField, object, "scale max");
			}

			// only Speed Dreams trackgen reads "use material"
			if (getEditorFrame().getGameType().hasUseMaterial())
			{
				addLabel(this, 4, useMaterialLabel, "Use Material", 265, 90);
				add(getUseMaterialComboBox(), null);
				selectItem(getUseMaterialComboBox(), object.getUseMaterial());
			}

			if (defaultObjects)
			{
				nameTextField.setEnabled(false);
				objectTextField.setEnabled(false);
				commentTextField.setEnabled(false);
				colorTextField.setEnabled(false);
				orientationTypeComboBox.setEnabled(false);
				orientationTextField.setEnabled(false);
				deltaHeightTextField.setEnabled(false);
				deltaVertTextField.setEnabled(false);
				scaleTypeComboBox.setEnabled(false);
				scaleTextField.setEnabled(false);
				scaleMinTextField.setEnabled(false);
				scaleMaxTextField.setEnabled(false);
				getUseMaterialComboBox().setEnabled(false);
			}
			else
			{
				add(getObjectButton(), null);
				add(getColorButton(object), null);
			}
			setColorTextFieldColor(new Color(object.getColor()));
			colorTextField.getDocument().addDocumentListener(new DocumentListener()
			{
				public void changedUpdate(DocumentEvent ev)
				{
					changed();
				}
				public void removeUpdate(DocumentEvent ev)
				{
					changed();
				}
				public void insertUpdate(DocumentEvent ev)
				{
					changed();
				}

				public void changed()
				{
					try
					{
						int rgb = Integer.decode(colorTextField.getText());
						Color color = new Color(rgb);
						colorTextField.setBackground(color);
						if ((color.getRed()*0.299 + color.getGreen()*0.587 + color.getBlue()*0.114) > 186)
						{
							colorTextField.setForeground(Color.BLACK);
						}
						else
						{
							colorTextField.setForeground(Color.WHITE);
						}
					}
					catch (Exception ex)
					{
					}
				}
			});
			colorTextField.addKeyListener(new KeyAdapter()
			{
				public void keyTyped(KeyEvent e)
				{
					String text = colorTextField.getText();
					char c = e.getKeyChar();

					// check length
					if (text.length() >= 8)
					{
						e.consume();
						return;
					}

					// check is starts with '0'
					if (text.length() == 0 && c != '0')
					{
						e.consume();
						return;
					}

					// check for valid use of 'x'
					if (text.length() == 1)
					{
						if (!(c == 'x' || c == 'X'))
						{
							e.consume();
						}
						return;
					}

					// check for valid hex digit
					if (!(Character.isDigit(c) || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')))
					{
						e.consume();
						return;
					}
				}
			});
		}

		public JComboBox<String> getOrientationTypeComboBox()
		{
			if (orientationTypeComboBox == null)
			{
				// trackgen: anything else is standard, turned by the orientation
				String[] items = {"none (standard)", "random", "standard", "track", "terrain", "border"};
				orientationTypeComboBox = new JComboBox<String>(items);
				orientationTypeComboBox.setBounds(120, 118, 125, 23);
			}
			return orientationTypeComboBox;
		}

		public JComboBox<String> getUseMaterialComboBox()
		{
			if (useMaterialComboBox == null)
			{
				String[] items = {"none (no)", "yes", "no"};
				useMaterialComboBox = new JComboBox<String>(items);
				useMaterialComboBox.setBounds(360, 118, 95, 23);
				useMaterialComboBox.setToolTipText("Use the object's own material instead of the terrain's");
			}
			return useMaterialComboBox;
		}

		public JComboBox<String> getScaleTypeComboBox()
		{
			if (scaleTypeComboBox == null)
			{
				String[] items = {"none (no scaling)", "random", "fixed"};
				scaleTypeComboBox = new JComboBox<String>(items);
				scaleTypeComboBox.setBounds(120, 255, 150, 23);
				scaleTypeComboBox.addActionListener(new java.awt.event.ActionListener()
				{
					public void actionPerformed(java.awt.event.ActionEvent e)
					{
						scaleTypeChanged();
					}
				});
			}
			return scaleTypeComboBox;
		}

		private void scaleTypeChanged()
		{
			if (scaleTextField.isEnabled())
			{
				String text = numberText(scaleTextField);
				if (text != null && !text.isEmpty())
				{
					lastScale = getDouble(text);
				}
			}
			else if (scaleMinTextField.isEnabled())
			{
				String text = numberText(scaleMinTextField);
				if (text != null && !text.isEmpty())
				{
					lastScaleMin = getDouble(text);
				}
				text = numberText(scaleMaxTextField);
				if (text != null && !text.isEmpty())
				{
					lastScaleMax = getDouble(text);
				}
			}

			String type = chosenItem(scaleTypeComboBox);
			if (type == null)
			{
				scaleTextField.setEnabled(false);
				scaleTextField.setText(null);
				scaleMinTextField.setEnabled(false);
				scaleMinTextField.setText(null);
				scaleMaxTextField.setEnabled(false);
				scaleMaxTextField.setText(null);
			}
			else if (type.equals("random"))
			{
				scaleTextField.setEnabled(false);
				scaleTextField.setText(null);
				scaleMinTextField.setEnabled(true);
				setTextField(scaleMinTextField, lastScaleMin);
				scaleMaxTextField.setEnabled(true);
				setTextField(scaleMaxTextField, lastScaleMax);
			}
			else if (type.equals("fixed"))
			{
				scaleTextField.setEnabled(true);
				setTextField(scaleTextField, lastScale);
				scaleMinTextField.setEnabled(false);
				scaleMinTextField.setText(null);
				scaleMaxTextField.setEnabled(false);
				scaleMaxTextField.setText(null);
			}
		}

		/**
		 * This method initializes objectButton
		 *
		 * @return javax.swing.JButton
		 */
		private JButton getObjectButton()
		{
			if (objectButton == null)
			{
				objectButton = new JButton();
				objectButton.setBounds(420, 36, 80, 25);
				objectButton.setText("Browse");
				objectButton.addActionListener(new java.awt.event.ActionListener()
				{
					public void actionPerformed(java.awt.event.ActionEvent e)
					{
						objectFile();
					}
				});
			}
			return objectButton;
		}

		protected void objectFile()
		{
			Boolean old = UIManager.getBoolean("FileChooser.readOnly");
			UIManager.put("FileChooser.readOnly", Boolean.TRUE);
			JFileChooser fc = new JFileChooser();
			fc.setSelectedFiles(null);
			fc.setSelectedFile(null);
			fc.rescanCurrentDirectory();
			fc.setApproveButtonMnemonic(0);
			fc.setDialogTitle("Object file selection");
			fc.setFileHidingEnabled(false);
			fc.setVisible(true);
			fc.setAcceptAllFileFilterUsed(false);
			FileNameExtensionFilter filter = new FileNameExtensionFilter("AC models", "ac");
			fc.addChoosableFileFilter(filter);
			fc.setCurrentDirectory(new File(Properties.getInstance().getPath()));
			int result = fc.showOpenDialog(this);
			UIManager.put("FileChooser.readOnly", old);
			if (result == JFileChooser.APPROVE_OPTION)
			{
				// as the track names its files: from where the game looks for it (see chosenFileName)
				String fileName = chosenFileName(fc.getSelectedFile(), "models", false, null, objectFolders());
				if (fileName == null)
					return;
				objectTextField.setText(fileName);
			}
		}

		class MyColorTracker implements ActionListener
		{
			JColorChooser chooser;
			Color color;

			public MyColorTracker(JColorChooser c)
			{
				chooser = c;
			}

			public void actionPerformed(ActionEvent e)
			{
				color = chooser.getColor();
			}

			public Color getColor()
			{
				return color;
			}
		}

		/**
		 * This method initializes colorButton
		 *
		 * @return javax.swing.JButton
		 */
		private JButton getColorButton(TrackObject object)
		{
			if (colorButton == null)
			{
				colorButton = new JButton();
				colorButton.setBounds(420, 90, 80, 25);
				colorButton.setText("Browse");
				colorButton.addActionListener(new java.awt.event.ActionListener()
				{
					public void actionPerformed(java.awt.event.ActionEvent e)
					{
						JColorChooser colorChooser = new JColorChooser(getColorTextFieldColor());

						// remove all panels except "RGB"
						AbstractColorChooserPanel[] panels = colorChooser.getChooserPanels();
						for (AbstractColorChooserPanel panel : panels)
						{
							if (!panel.getDisplayName().equals("RGB"))
							{
								colorChooser.removeChooserPanel(panel);
							}
						}

						MyColorTracker ok = new MyColorTracker(colorChooser);
						JDialog dialog = JColorChooser.createDialog(null, "Choose a color", true, colorChooser, ok, null);
						dialog.setVisible(true);

						Color newColor = ok.getColor();
						if (newColor != null)
						{
							setColorTextFieldColor(newColor);
						}
					}
				});
			}
			return colorButton;
		}

		private Color getColorTextFieldColor()
		{
			int rgb = 0;
			try
			{
				rgb = Integer.decode(colorTextField.getText());
			}
			catch (Exception e)
			{
			}
			return new Color(rgb);
		}

		private void setColorTextFieldColor(Color color)
		{
			if (color == null)
			{
				colorTextField.setBackground(Color.WHITE);
				colorTextField.setForeground(Color.BLACK);
				colorTextField.setText(null);
				return;
			}

			colorTextField.setBackground(color);
			if ((color.getRed()*0.299 + color.getGreen()*0.587 + color.getBlue()*0.114) > 186)
			{
				colorTextField.setForeground(Color.BLACK);
			}
			else
			{
				colorTextField.setForeground(Color.WHITE);
			}
			colorTextField.setText(toHexString(color.getRGB() & 0x00FFFFFF));
		}
	}

	/**
	 *
	 */
	public void exit()
	{
		// the default objects (View menu) are only shown, and applying them would
		// replace the track's own objects with them
		if (defaultObjects)
			return;

		if (defaultObjectsCheckBox.isSelected() != getEditorFrame().getTrackData().getHasObjectsReference())
		{
			getEditorFrame().getTrackData().setHasObjectsReference(defaultObjectsCheckBox.isSelected());
            getEditorFrame().documentIsModified = true;
		}

		MutableString stringResult = new MutableString();
		MutableDouble doubleResult = new MutableDouble();
		MutableInteger integerResult = new MutableInteger();

		Vector<TrackObject> objects = getEditorFrame().getTrackData().getObjects();
		// each tab keeps the item it shows, so deleting a tab can't move values the
		// tab doesn't show (like the unit of a camera's "to start") to another item
		Vector<TrackObject> tabItems = new Vector<TrackObject>();
		for (int i = 0; i < tabbedPane.getTabCount(); i++)
        {
            ObjectPanel panel = (ObjectPanel) tabbedPane.getComponentAt(i);
            TrackObject object = panel.item;

            if (isDifferent(panel.nameTextField.getText(), object.getName(), stringResult))
            {
                object.setName(stringResult.getValue());
                getEditorFrame().documentIsModified = true;
            }

            if (isDifferent(panel.objectTextField.getText(), object.getObject(), stringResult))
            {
                object.setObject(stringResult.getValue());
                getEditorFrame().documentIsModified = true;
            }

            if (isDifferent(panel.commentTextField.getText(), object.getComment(), stringResult))
            {
                object.setComment(stringResult.getValue());
                getEditorFrame().documentIsModified = true;
            }

            if (isDifferent(panel.colorTextField.getText(), object.getColor(), integerResult))
            {
                object.setColor(integerResult.getValue());
                getEditorFrame().documentIsModified = true;
            }

            if (isDifferent(chosenItem(panel.getOrientationTypeComboBox()), object.getOrientationType(), stringResult))
            {
                object.setOrientationType(stringResult.getValue());
                getEditorFrame().documentIsModified = true;
            }

			// the fields TORCS trackgen doesn't read aren't shown, so they are left as they are
			boolean speedDreams = getEditorFrame().getGameType().hasSpeedDreamsTrackgenKeys();
			if (speedDreams && isDifferent(numberText(panel.borderDistanceTextField), object.getBorderDistance(), doubleResult))
            {
                object.setBorderDistance(doubleResult.getValue());
                getEditorFrame().documentIsModified = true;
            }

            if (isDifferent(numberText(panel.orientationTextField), object.getOrientation(), doubleResult))
            {
                object.setOrientation(doubleResult.getValue());
                getEditorFrame().documentIsModified = true;
            }

            if (isDifferent(numberText(panel.deltaHeightTextField), object.getDeltaHeight(), doubleResult))
            {
                object.setDeltaHeight(doubleResult.getValue());
                getEditorFrame().documentIsModified = true;
            }

            if (isDifferent(numberText(panel.deltaVertTextField), object.getDeltaVert(), doubleResult))
            {
                object.setDeltaVert(doubleResult.getValue());
                getEditorFrame().documentIsModified = true;
            }

			if (speedDreams && isDifferent(chosenItem(panel.getScaleTypeComboBox()), object.getScaleType(), stringResult))
            {
                object.setScaleType(stringResult.getValue());
                getEditorFrame().documentIsModified = true;
            }

			if (speedDreams && isDifferent(numberText(panel.scaleTextField), object.getScale(), doubleResult))
            {
                object.setScale(doubleResult.getValue());
                getEditorFrame().documentIsModified = true;
            }

			if (speedDreams && isDifferent(numberText(panel.scaleMinTextField), object.getScaleMin(), doubleResult))
            {
                object.setScaleMin(doubleResult.getValue());
                getEditorFrame().documentIsModified = true;
            }

			if (speedDreams && isDifferent(numberText(panel.scaleMaxTextField), object.getScaleMax(), doubleResult))
            {
                object.setScaleMax(doubleResult.getValue());
                getEditorFrame().documentIsModified = true;
            }

			if (getEditorFrame().getGameType().hasUseMaterial() &&
                isDifferent(chosenItem(panel.getUseMaterialComboBox()), object.getUseMaterial(), stringResult))
            {
                object.setUseMaterial(stringResult.getValue());
                getEditorFrame().documentIsModified = true;
            }
            tabItems.add(object);
		}
		if (replaceItems(objects, tabItems))
		{
			getEditorFrame().documentIsModified = true;
		}

		rememberTab();
	}

	/**
	 * Keeps the selected tab for the next time, also when the dialog is canceled or
	 * closed
	 */
	public void rememberTab()
	{
		if (tabbedPane != null)
			getEditorFrame().getProject().setPropertiesEditorObjectTab(tabbedPane.getSelectedIndex());
	}

	private void setObjectFromPanel(TrackObject object, ObjectPanel panel)
	{
		object.setName(panel.nameTextField.getText());
		object.setObject(panel.objectTextField.getText());
		object.setColor(getInteger(panel.colorTextField.getText()));
		object.setOrientationType(chosenItem(panel.orientationTypeComboBox));
		object.setBorderDistance(getDouble(numberText(panel.borderDistanceTextField)));
		object.setOrientation(getDouble(numberText(panel.orientationTextField)));
		object.setDeltaHeight(getDouble(numberText(panel.deltaHeightTextField)));
		object.setDeltaVert(getDouble(numberText(panel.deltaVertTextField)));
		object.setScaleType(chosenItem(panel.scaleTypeComboBox));
		object.setScale(getDouble(numberText(panel.scaleTextField)));
		object.setScaleMin(getDouble(numberText(panel.scaleMinTextField)));
		object.setScaleMax(getDouble(numberText(panel.scaleMaxTextField)));
		if (getEditorFrame().getGameType().hasUseMaterial())
			object.setUseMaterial(chosenItem(panel.getUseMaterialComboBox()));
	}

	private void setPanelFromObject(TrackObject object, ObjectPanel panel)
	{
		setTextField(panel.nameTextField, object.getName());
		setTextField(panel.objectTextField, object.getObject());
		setHexTextField(panel.colorTextField, object.getColor());
		selectItem(panel.orientationTypeComboBox, object.getOrientationType());
		setTextField(panel.orientationTextField, object.getOrientation());
		setTextField(panel.deltaHeightTextField, object.getDeltaHeight());
		setTextField(panel.deltaVertTextField, object.getDeltaVert());
		selectItem(panel.scaleTypeComboBox, object.getScaleType());
		setTextField(panel.scaleTextField, object.getScale());
		setTextField(panel.scaleMinTextField, object.getScaleMin());
		setTextField(panel.scaleMaxTextField, object.getScaleMax());
		selectItem(panel.getUseMaterialComboBox(), object.getUseMaterial());
	}
} //  @jve:decl-index=0:visual-constraint="10,10"
