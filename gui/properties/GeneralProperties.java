/*
 *   GeneralProperties.java
 *   Created on 27 ??? 2005
 *
 *    The GeneralProperties.java is part of TrackEditor-0.3.1.
 *
 *    TrackEditor-0.3.1 is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    TrackEditor-0.3.1 is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 *
 *    You should have received a copy of the GNU General Public License
 *    along with TrackEditor-0.3.1; if not, write to the Free Software
 *    Foundation, Inc., 59 Temple Place, Suite 330, Boston, MA  02111-1307  USA
 */
package gui.properties;

import java.io.File;

import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JTextField;

import gui.EditorFrame;
import utils.Properties;
import utils.MutableString;

/**
 * @author babis
 *
 * TODO To change the template for this generated type comment go to Window -
 * Preferences - Java - Code Style - Code Templates
 */
public final class GeneralProperties extends PropertyPanel
{
	private static final long serialVersionUID = 1L;

	private JLabel				nameLabel				= new JLabel();
	private JTextField			nameTextField			= new JTextField();
	private JLabel				shortNameLabel			= new JLabel();
	private JTextField			shortNameTextField		= new JTextField();
	private JLabel				categoryLabel			= new JLabel();
	private JComboBox<String>	categoryComboBox		= null;
	private JLabel				subcategoryLabel		= new JLabel();
	private JComboBox<String>	subcategoryComboBox		= null;
	private JLabel				versionLabel			= new JLabel();
	private JComboBox<String>	versionComboBox			= null;
	private JLabel				loaderPrecisionLabel	= new JLabel();
	private JComboBox<String>	loaderPrecisionComboBox	= null;
	private JLabel				wallWidthLabel			= new JLabel();
	private JComboBox<String>	wallWidthComboBox		= null;
	private JLabel				authorLabel				= new JLabel();
	private JTextField			authorTextField			= new JTextField();
	private JLabel				emailLabel				= new JLabel();
	private JTextField			emailTextField			= new JTextField();
	private JLabel				copyrightLabel			= new JLabel();
	private JTextField			copyrightTextField		= new JTextField();
	private JLabel				descriptionLabel		= new JLabel();
	private JTextField			descriptionTextField	= new JTextField();
	private JLabel				carCategoryLabel		= new JLabel();
	private JTextField			carCategoryTextField	= new JTextField();
	private JLabel				disabledPenaltiesLabel	= new JLabel();
	private JCheckBox			slowdownCheckBox		= new JCheckBox("Slowdown");
	private JCheckBox			wallHitCheckBox			= new JCheckBox("Wall hit invalidates lap time");

	private static final String	SLOWDOWN				= "slowdown";
	private static final String	WALL_HIT				= "wallhittimeinvalidate";

	private String				lastSubcategory			= null;

	/**
	 *
	 */
	public GeneralProperties(EditorFrame editorFrame)
	{
		super(editorFrame);
		initialize();
	}

	/**
	 *
	 */
	private void initialize()
	{
		setLayout(null);
		setBorder(javax.swing.BorderFactory.createEtchedBorder(javax.swing.border.EtchedBorder.LOWERED));

		// TORCS has no subcategory, email or copyright
		boolean extensions = getEditorFrame().getGameType().hasSpeedDreamsExtensions();
		int row = 0;

		addLabel(this, row, nameLabel, "Name", 110);
		addTextField(this, row++, nameTextField, getEditorFrame().getTrackData().getHeader().getName(), 130, 200);
		// only CSR has a short name
		if (getEditorFrame().getGameType().hasShortName())
		{
			addLabel(this, row, shortNameLabel, "Short Name", 110);
			addTextField(this, row++, shortNameTextField, getEditorFrame().getTrackData().getHeader().getShortName(), 130, 200);
		}
		addLabel(this, row, categoryLabel, "Category", 110);
		add(getCategoryComboBox(), null);
		getCategoryComboBox().setBounds(130, rowY(row++), 125, 23);
		if (extensions)
		{
			addLabel(this, row, subcategoryLabel, "Subcategory", 110);
			add(getSubcategoryComboBox(), null);
			getSubcategoryComboBox().setBounds(130, rowY(row++), 125, 23);
		}
		addLabel(this, row, versionLabel, "Version", 110);
		add(getVersionComboBox(), null);
		getVersionComboBox().setBounds(130, rowY(row++), 125, 23);
		if (showsLoaderPrecision())
		{
			addLabel(this, row, loaderPrecisionLabel, "Loader Precision", 120);
			add(getLoaderPrecisionComboBox(), null);
			getLoaderPrecisionComboBox().setBounds(130, rowY(row++), 125, 23);
		}
		if (showsWallWidth())
		{
			addLabel(this, row, wallWidthLabel, "Wall Width", 120);
			add(getWallWidthComboBox(), null);
			getWallWidthComboBox().setBounds(130, rowY(row++), 125, 23);
		}
		addLabel(this, row, authorLabel, "Author", 80);
		addTextField(this, row++, authorTextField, getEditorFrame().getTrackData().getHeader().getAuthor(), 85, 435);
		if (extensions)
		{
			addLabel(this, row, emailLabel, "Email", 80);
			addTextField(this, row++, emailTextField, getEditorFrame().getTrackData().getHeader().getEmail(), 85, 435);
			addLabel(this, row, copyrightLabel, "Copyright", 80);
			addTextField(this, row++, copyrightTextField, getEditorFrame().getTrackData().getHeader().getCopyright(), 85, 435);
		}
		addLabel(this, row, descriptionLabel, "Description", 80);
		addTextField(this, row++, descriptionTextField, getEditorFrame().getTrackData().getHeader().getDescription(), 85, 435);
		if (getEditorFrame().getGameType().hasCarCategory())
		{
			addLabel(this, row, carCategoryLabel, "Car Category", 110);
			addTextField(this, row++, carCategoryTextField, getEditorFrame().getTrackData().getHeader().getCarCategory(), 130, 390);
			carCategoryTextField.setToolTipText("Car category this track is meant for (empty = any)");
		}
		else if (getEditorFrame().getGameType().hasDisabledPenalties())
		{
			addLabel(this, row, disabledPenaltiesLabel, "Disabled Penalties", 120);
			slowdownCheckBox.setBounds(130, rowY(row), 100, 23);
			slowdownCheckBox.setSelected(getEditorFrame().getTrackData().getHeader().hasDisabledPenalty(SLOWDOWN));
			slowdownCheckBox.setToolTipText("No slowdown penalty for cutting corners on this track");
			add(slowdownCheckBox);
			wallHitCheckBox.setBounds(240, rowY(row++), 220, 23);
			wallHitCheckBox.setSelected(getEditorFrame().getTrackData().getHeader().hasDisabledPenalty(WALL_HIT));
			wallHitCheckBox.setToolTipText("Hitting a wall doesn't invalidate the lap time on this track");
			add(wallHitCheckBox);
		}
	}

	private static int rowY(int row)
	{
		return 10 + row * 27;
	}

	/**
	 * This method initializes categoryComboBox
	 *
	 * @return javax.swing.JComboBox
	 */
	public JComboBox<String> getCategoryComboBox()
	{
		if (categoryComboBox == null)
		{
			// (CSR's experimental category too, with its experimental preference on)
			String[] items = getEditorFrame().getGameType().getTrackCategories(getEditorFrame().getCsrExperimental());
			categoryComboBox = new JComboBox<String>(items);
			categoryComboBox.setBounds(130, 64, 125, 23);
			selectItem(categoryComboBox, getEditorFrame().getTrackData().getHeader().getCategory());
			categoryComboBox.addActionListener(new java.awt.event.ActionListener()
			{
				public void actionPerformed(java.awt.event.ActionEvent e)
				{
					if ("speedway".equals(categoryComboBox.getSelectedItem()))
					{
						if (lastSubcategory != null)
						{
							subcategoryComboBox.setSelectedItem(lastSubcategory);
						}
						else
						{
							subcategoryComboBox.setSelectedItem("none");
						}
						subcategoryComboBox.setEnabled(true);
					}
					else
					{
						subcategoryComboBox.setEnabled(false);
						subcategoryComboBox.setSelectedItem("none");
					}
				}
			});
		}
		return categoryComboBox;
	}

	/**
	 * This method initializes subcategoryComboBox
	 *
	 * @return javax.swing.JComboBox
	 */
	public JComboBox<String> getSubcategoryComboBox()
	{
		if (subcategoryComboBox == null)
		{
			String[] items = {"none", "short", "long"};
			subcategoryComboBox = new JComboBox<String>(items);
			subcategoryComboBox.setBounds(130, 91, 125, 23);
			String subcategory = getEditorFrame().getTrackData().getHeader().getSubcategory();
			if (subcategory == null)
				subcategory = "none";
			selectItem(subcategoryComboBox, subcategory);
			lastSubcategory = new String(subcategory);
			subcategoryComboBox.setEnabled("speedway".equals(getEditorFrame().getTrackData().getHeader().getCategory()));
			subcategoryComboBox.addActionListener(new java.awt.event.ActionListener()
			{
				public void actionPerformed(java.awt.event.ActionEvent e)
				{
					if (subcategoryComboBox.isEnabled())
					{
						lastSubcategory = new String(subcategoryComboBox.getSelectedItem().toString());
					}
				}
			});
		}
		return subcategoryComboBox;
	}

	/**
	 * @return whether the Loader Precision is shown: CSR's, with the experimental
	 *         preference on or set in the track (saving keeps it whenever it's set)
	 */
	private boolean showsLoaderPrecision()
	{
		return getEditorFrame().getCarsSportsRacing()
			&& (getEditorFrame().getCsrExperimental() || getEditorFrame().getTrackData().getHeader().getLoaderPrecision() != null);
	}

	/**
	 * @return whether the Wall Width is shown: CSR's, with the experimental preference
	 *         on or set in the track (saving keeps it whenever it's set)
	 */
	private boolean showsWallWidth()
	{
		return getEditorFrame().getCarsSportsRacing()
			&& (getEditorFrame().getCsrExperimental() || getEditorFrame().getTrackData().getHeader().getWallWidth() != null);
	}

	/** how CSR's trackgen measures a wall's width: square to the road when the track doesn't set it */
	private static final String[]	WALL_WIDTHS	= { utils.circuit.Header.WALL_WIDTH_ROAD, utils.circuit.Header.WALL_WIDTH_EDGE };

	/** @return the Wall Width's choices, the track's selected (road when it doesn't set one) */
	public JComboBox<String> getWallWidthComboBox()
	{
		if (wallWidthComboBox == null)
		{
			String width = getEditorFrame().getTrackData().getHeader().getWallWidth();
			java.util.List<String> items = new java.util.ArrayList<String>(java.util.Arrays.asList(WALL_WIDTHS));
			// a value CSR doesn't know is shown as it is, so it isn't changed unseen
			if (width != null && !items.contains(width))
				items.add(width);
			wallWidthComboBox = new JComboBox<String>(items.toArray(new String[0]));
			wallWidthComboBox.setSelectedItem(width != null ? width : WALL_WIDTHS[0]);
			wallWidthComboBox.setToolTipText("<html>How CSR's trackgen measures a barrier wall's width. road: square to the road, as the games"
				+ " always have,<br>so a wall on a side that widens or narrows is thinner than its width and its ends are cut at a slant;"
				+ "<br>edge: square to the side's edge it stands on, the wall mitred where the edge bends and its ends square,"
				+ "<br>so it's as thick as its width all along. Regenerate the track's 3D model after changing it.</html>");
		}
		return wallWidthComboBox;
	}

	/** the loader precisions CSR reads: float when the track doesn't set one */
	private static final String[]	LOADER_PRECISIONS	= { "float", utils.circuit.Header.LOADER_PRECISION_DOUBLE };

	/**
	 * @return the Loader Precision's choices, the track's selected (float when it
	 *         doesn't set one)
	 */
	public JComboBox<String> getLoaderPrecisionComboBox()
	{
		if (loaderPrecisionComboBox == null)
		{
			String precision = getEditorFrame().getTrackData().getHeader().getLoaderPrecision();
			java.util.List<String> items = new java.util.ArrayList<String>(java.util.Arrays.asList(LOADER_PRECISIONS));
			// a value CSR doesn't know is shown as it is, so it isn't changed unseen
			if (precision != null && !items.contains(precision))
				items.add(precision);
			loaderPrecisionComboBox = new JComboBox<String>(items.toArray(new String[0]));
			loaderPrecisionComboBox.setSelectedItem(precision != null ? precision : LOADER_PRECISIONS[0]);
			loaderPrecisionComboBox.setToolTipText("<html>The precision CSR's track loader builds the track in. In float, rounding adds up"
				+ " around the lap,<br>a few centimeters on a track of long, wide curves, so the track doesn't end where it"
				+ " starts;<br>in double it does. Changing it moves the track a little: regenerate its 3D model after.</html>");
		}
		return loaderPrecisionComboBox;
	}

	/**
	 * This method initializes versionComboBox
	 *
	 * @return javax.swing.JComboBox
	 */
	public JComboBox<String> getVersionComboBox()
	{
		if (versionComboBox == null)
		{
			// a version 3 or 5 track can stay as it is or become version 4, but a
			// version 4 track can't become version 3 or 5
			int version = getEditorFrame().getTrackData().getHeader().getVersion();
			String[] items;
			if (version == 4)
				items = new String[] {"4"};
			else if (version < 4)
				items = new String[] {version + "", "4"};
			else
				items = new String[] {"4", version + ""};
			versionComboBox = new JComboBox<String>(items);
			versionComboBox.setBounds(130, 118, 125, 23);
			versionComboBox.setSelectedItem(version + "");
			versionComboBox.setEnabled(items.length > 1);
		}
		return versionComboBox;
	}

	public void exit()
	{
		MutableString stringResult = new MutableString();

		// the path is something/category/track
		String tmpPath = Properties.getInstance().getPath();

		if (isDifferent(nameTextField.getText(), getEditorFrame().getTrackData().getHeader().getName(), stringResult))
		{
			getEditorFrame().getTrackData().getHeader().setName(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		// the fields TORCS doesn't have aren't shown, so they are left as they are
		boolean extensions = getEditorFrame().getGameType().hasSpeedDreamsExtensions();

		if (getEditorFrame().getGameType().hasShortName() &&
			isDifferent(shortNameTextField.getText(), getEditorFrame().getTrackData().getHeader().getShortName(), stringResult))
		{
			getEditorFrame().getTrackData().getHeader().setShortName(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent((String) getCategoryComboBox().getSelectedItem(), getEditorFrame().getTrackData().getHeader().getCategory(), stringResult))
		{
			getEditorFrame().getTrackData().getHeader().setCategory(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		// (the category used to be compared with the track's folder here, only to print a
		// note; it threw for a path without a folder separator, so Ok applied nothing)

		// the track is saved in its folder: one that has gone (moved or deleted
		// since the track was opened) is made again, and if it can't be, saving
		// would fail, so say so now
		File path = new File(tmpPath);
		if (!tmpPath.isEmpty() && !path.isDirectory())
		{
			String problem = gui.NewProjectDialog.folderProblem(path, false);
			if (problem != null)
			{
				javax.swing.JOptionPane.showMessageDialog(getEditorFrame(), problem
					+ "\n\nThe track can't be saved until its folder can be made.", "Track Folder",
					javax.swing.JOptionPane.WARNING_MESSAGE);
			}
		}

		if (extensions && isDifferent((String) getSubcategoryComboBox().getSelectedItem(),
			getEditorFrame().getTrackData().getHeader().getSubcategory(), stringResult))
		{
			getEditorFrame().getTrackData().getHeader().setSubcategory(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		int version = Integer.parseInt((String) getVersionComboBox().getSelectedItem());
		int oldVersion = getEditorFrame().getTrackData().getHeader().getVersion();
		// only version 4 is offered instead of a version 3 or 5 track's own version
		if (version != oldVersion && version == 4)
		{
			String message = "Convert this version " + oldVersion + " track to version 4?";
			// what converting can't keep
			for (String warning : utils.circuit.Version3.getReboundWarnings(getEditorFrame()))
				message += "\n\nConverting: " + warning;
			message += "\n\n" + EditorFrame.CONVERTING_CANT_BE_UNDONE;
			String[] options = {"Convert", "Cancel"};
			int choice = javax.swing.JOptionPane.showOptionDialog(getEditorFrame(), message, "Track Version",
				javax.swing.JOptionPane.DEFAULT_OPTION, javax.swing.JOptionPane.WARNING_MESSAGE, null, options, options[1]);
			// Cancel keeps the track's version
			if (choice == 0)
				getEditorFrame().convertToVersion4();
		}

		if (showsLoaderPrecision())
		{
			String precision = (String) getLoaderPrecisionComboBox().getSelectedItem();
			String oldPrecision = getEditorFrame().getTrackData().getHeader().getLoaderPrecision();
			// float is what an unset one is: left unset
			if (!precision.equals(oldPrecision != null ? oldPrecision : LOADER_PRECISIONS[0]))
			{
				getEditorFrame().getTrackData().getHeader().setLoaderPrecision(precision);
				getEditorFrame().documentIsModified = true;
			}
		}

		if (showsWallWidth())
		{
			String width = (String) getWallWidthComboBox().getSelectedItem();
			String oldWidth = getEditorFrame().getTrackData().getHeader().getWallWidth();
			// road is what an unset one is: left unset
			if (!width.equals(oldWidth != null ? oldWidth : WALL_WIDTHS[0]))
			{
				getEditorFrame().getTrackData().getHeader().setWallWidth(width);
				getEditorFrame().documentIsModified = true;
			}
		}

		if (isDifferent(authorTextField.getText(),
			getEditorFrame().getTrackData().getHeader().getAuthor(), stringResult))
		{
			getEditorFrame().getTrackData().getHeader().setAuthor(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (extensions && isDifferent(emailTextField.getText(),
			getEditorFrame().getTrackData().getHeader().getEmail(), stringResult))
		{
			getEditorFrame().getTrackData().getHeader().setEmail(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (extensions && isDifferent(copyrightTextField.getText(),
			getEditorFrame().getTrackData().getHeader().getCopyright(), stringResult))
		{
			getEditorFrame().getTrackData().getHeader().setCopyright(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(descriptionTextField.getText(),
			getEditorFrame().getTrackData().getHeader().getDescription(), stringResult))
		{
			getEditorFrame().getTrackData().getHeader().setDescription(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (getEditorFrame().getGameType().hasCarCategory())
		{
			if (isDifferent(carCategoryTextField.getText(),
				getEditorFrame().getTrackData().getHeader().getCarCategory(), stringResult))
			{
				getEditorFrame().getTrackData().getHeader().setCarCategory(stringResult.getValue());
				getEditorFrame().documentIsModified = true;
			}
		}
		else if (getEditorFrame().getGameType().hasDisabledPenalties())
		{
			String oldPenalties = getEditorFrame().getTrackData().getHeader().getDisabledPenalties();
			getEditorFrame().getTrackData().getHeader().setDisabledPenalty(SLOWDOWN, slowdownCheckBox.isSelected());
			getEditorFrame().getTrackData().getHeader().setDisabledPenalty(WALL_HIT, wallHitCheckBox.isSelected());
			String newPenalties = getEditorFrame().getTrackData().getHeader().getDisabledPenalties();
			if (oldPenalties == null ? newPenalties != null : !oldPenalties.equals(newPenalties))
				getEditorFrame().documentIsModified = true;
		}
	}
} //  @jve:decl-index=0:visual-constraint="10,10"
