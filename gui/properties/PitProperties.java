/*
 *   PitProperties.java
 *   Created on 27 ??? 2005
 *
 *    The PitProperties.java is part of TrackEditor-0.3.1.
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

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.Arrays;
import java.util.Collections;
import java.util.Vector;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;

import gui.EditorFrame;
import utils.DoubleValue;
import utils.undo.Undo;
import utils.undo.UndoPitGeneration;
import utils.MutableDouble;
import utils.MutableInteger;
import utils.MutableString;
import utils.SegmentVector;
import utils.SurfaceComboBox;
import utils.circuit.PitGenerator;
import utils.circuit.PitLengths;
import utils.circuit.Pits;
import utils.circuit.Segment;
import utils.circuit.SegmentSide;

/**
 * @author babis
 *
 * TODO To change the template for this generated type comment go to Window -
 * Preferences - Java - Code Style - Code Templates
 */
public final class PitProperties extends PropertyPanel
{
	private static final long serialVersionUID = 1L;

	private class PitInfo
	{
		public String	name			= null;
		public String	surface			= null;
		public String	borderType		= null;
		public String	borderSurface	= null;
		public double	borderWidth		= Double.NaN;
		public double	borderHeight	= Double.NaN;
		// entry and exit, with variable-width borders: NaN is from the track
		public double	borderStartWidth	= Double.NaN;
		public double	borderEndWidth		= Double.NaN;
		public double	sideStartWidth		= Double.NaN;
		public double	sideEndWidth		= Double.NaN;

		PitInfo(String name)
		{
			this.name = name;
		}
	}

	private JLabel				styleLabel				= new JLabel();
	private JComboBox<String>	styleComboBox			= null;
	private JLabel				sideLabel				= new JLabel();
	private JComboBox<String>	sideComboBox			= null;
	private JLabel				entryLabel				= new JLabel();
	private JTextField			entryTextField			= new JTextField();
	private JLabel				startLabel				= new JLabel();
	private JTextField			startTextField			= new JTextField();
	private JLabel				startBuildingsLabel		= new JLabel();
	private JTextField			startBuildingsTextField	= new JTextField();
	private JLabel				stopBuildingsLabel		= new JLabel();
	private JTextField			stopBuildingsTextField	= new JTextField();
	private JLabel				maxPitsLabel			= new JLabel();
	private JTextField			maxPitsTextField		= new JTextField();
	private JLabel				endLabel				= new JLabel();
	private JTextField			endTextField			= new JTextField();
	private JLabel				exitLabel				= new JLabel();
	private JTextField			exitTextField			= new JTextField();
	private JLabel				widthLabel				= new JLabel();
	// empty: the game's defaults, shown in gray
	private JTextField			widthTextField			= hintTextField("5.0 (default)");
	private JLabel				lengthLabel				= new JLabel();
	private JTextField			lengthTextField			= hintTextField("15.0 (default)");
	private JLabel				indicatorLabel			= new JLabel();
	private JComboBox<String>	indicatorComboBox		= null;
	private JLabel				speedLimitLabel			= new JLabel();
	private JTextField			speedLimitTextField		= hintTextField("25.0 m/s (default)");
	private JLabel				speedLimitUnitsLabel	= new JLabel();
	private JComboBox<String>	speedLimitUnitsComboBox	= null;
	private JCheckBox			addPitsCheckBox		= null;
	private JLabel				addPitsLabel		= new JLabel();
	// adding pits using lengths: the segments are split or resized to fit them
	private JCheckBox			lengthsCheckBox		= null;
	private JLabel				entryLengthLabel	= new JLabel();
	private JTextField			entryLengthTextField	= new JTextField();
	private JLabel				entryLengthUnitsLabel	= new JLabel();
	private JLabel				pitsOffsetLabel		= new JLabel();
	private JComboBox<String>	pitsOffsetComboBox	= null;
	private JTextField			pitsOffsetTextField	= new JTextField();
	private JLabel				pitsOffsetUnitsLabel	= new JLabel();
	private JLabel				pitsLengthLabel		= new JLabel();
	private JTextField			pitsLengthTextField	= new JTextField();
	private JLabel				pitsLengthUnitsLabel	= new JLabel();
	private JLabel				buildingsOffsetLabel	= new JLabel();
	private JTextField			buildingsOffsetTextField	= new JTextField();
	private JLabel				buildingsOffsetUnitsLabel	= new JLabel();
	private JLabel				pitCountLabel		= new JLabel();
	private JTextField			pitCountTextField	= new JTextField();
	private JLabel				pitCountUnitsLabel	= new JLabel();
	private JLabel				exitLengthLabel		= new JLabel();
	private JTextField			exitLengthTextField	= new JTextField();
	private JLabel				exitLengthUnitsLabel	= new JLabel();
	private static final String	CENTER_ON_LINE		= "center on start line";
	private static final String	OFFSET_FROM_LINE	= "offset from start line";
	private JButton				applyButton			= null;
	private JButton				undoButton			= null;
	private JButton				redoButton			= null;
	// shown when the pits, as typed, don't fit their segments
	private JButton				fitButton			= null;
	// checks that a moment after the last change, not on every key
	private javax.swing.Timer	fitCheckTimer		= null;
	// a "pit indicator" value the choices don't have, kept as it is
	private int					otherIndicator		= Integer.MAX_VALUE;
	// the generate steps added in this dialog, in order, and those undone in it (the
	// last the one Redo redoes): its Undo, Redo and Cancel take back only these, and
	// only while each is the newest step (Check's Fix folded sides, say, can add one
	// since: its window isn't blocked by this one)
	private final java.util.List<utils.undo.UndoInterface>	generated	= new java.util.ArrayList<utils.undo.UndoInterface>();
	private final java.util.List<utils.undo.UndoInterface>	undone		= new java.util.ArrayList<utils.undo.UndoInterface>();
	private Vector<Segment>		initialSegments		= null;
	// the segments themselves, put back with the values in initialSegments
	private Vector<Segment>		initialInstances	= null;
	private Pits				initialPits			= null;
	private boolean				initialModified		= false;
	private JTabbedPane			tabbedPane				= null;
	// told when the cameras change: renaming segments changes the cameras that use them
	private Runnable			camerasChanged			= null;

	private PitInfo				entryPitInfo			= new PitInfo("Entry");
	private PitInfo				pitsPitInfo				= new PitInfo("Pit");
	private PitInfo				exitPitInfo				= new PitInfo("Exit");

	private String[]			sideSurfaceItems		=
														{"grass", "grass3", "grass5", "grass6", "grass7", "gravel",
			"sand3", "sand", "asphalt-lines", "asphalt-l-left", "asphalt-l-right", "asphalt-l-both", "asphalt-pits",
			"asphalt", "dirt", "dirt-b", "asphalt2", "road1", "road1-pits", "road1-asphalt", "asphalt-road1",
			"b-road1", "b-road1-l2", "b-road1-l2p", "concrete", "concrete2", "concrete3", "b-asphalt", "b-asphalt-l1",
			"b-asphalt-l1p", "asphalt2-lines", "asphalt2-l-left", "asphalt2-l-right", "asphalt2-l-both", "curb-5cm-r",
			"curb-5cm-l", "curb-l", "tar-grass3-l", "tar-grass3-r", "tar-sand", "b-road1-grass6", "b-road1-grass6-l2",
			"b-road1-gravel-l2", "b-road1-sand3", "b-road1-sand3-l2", "b-asphalt-grass7", "b-asphalt-grass7-l1",
			"b-asphalt-grass6", "b-asphalt-grass6-l1", "b-asphalt-sand3", "b-asphalt-sand3-l1", "barrier", "barrier2",
			"barrier-turn", "barrier-grille", "wall", "wall2", "tire-wall"};
	private Vector<String>		sideSurfaceVector		= new Vector<String>(Arrays.asList(sideSurfaceItems));

	/**
	 *
	 */
	public PitProperties(EditorFrame editorFrame)
	{
		super(editorFrame);
		addDefaultSurfaces(sideSurfaceVector);
		initialize();
	}

	/** Makes the panel's controls and lays them out */
	private void initialize()
	{
		setLayout(null);
		setBorder(javax.swing.BorderFactory.createEtchedBorder(javax.swing.border.EtchedBorder.LOWERED));

		Pits pits = getEditorFrame().getPits();
		// TORCS only has track side pits, without buildings, max pits or an indicator
		boolean options = getEditorFrame().getGameType().hasPitOptions();
		int row = 0;

		addLabel(this, row, styleLabel, "Type", 110);
		add(getStyleComboBox(), null);
		getStyleComboBox().setBounds(120, rowY(row++), 125, 23);
		addLabel(this, row, sideLabel, "Side", 110);
		add(getSideComboBox(), null);
		getSideComboBox().setBounds(120, rowY(row++), 125, 23);
		addLabel(this, row, entryLabel, "Entry", 110);
		addTextField(this, row++, entryTextField, pits.getEntry(), 120, 200);
		addLabel(this, row, startLabel, "Start", 110);
		addTextField(this, row++, startTextField, pits.getStart(), 120, 200);
		if (options)
		{
			addLabel(this, row, startBuildingsLabel, "Start Buildings", 110);
			addTextField(this, row++, startBuildingsTextField, pits.getStartBuildings(), 120, 200);
			addLabel(this, row, stopBuildingsLabel, "Stop Buildings", 110);
			addTextField(this, row++, stopBuildingsTextField, pits.getStopBuildings(), 120, 200);
		}
		if (showMaxPitsAndIndicator())
		{
			addLabel(this, row, maxPitsLabel, "Max Pits", 110);
			addTextField(this, row++, maxPitsTextField, pits.getMaxPits(), 120, 125);
			showFileText(maxPitsTextField, null, "Main Track/Pits/max pits", "Main Track/max pits");
		}
		addLabel(this, row, endLabel, "End", 110);
		addTextField(this, row++, endTextField, pits.getEnd(), 120, 200);
		addLabel(this, row, exitLabel, "Exit", 110);
		addTextField(this, row++, exitTextField, pits.getExit(), 120, 200);
		// the segments picked from lists, or typed; a blank line for none
		for (JTextField field : new JTextField[] { entryTextField, startTextField, startBuildingsTextField,
			stopBuildingsTextField, endTextField, exitTextField })
		{
			if (field.getParent() != this)
				continue;
			java.awt.Rectangle bounds = field.getBounds();
			remove(field);
			SegmentChooser chooser = new SegmentChooser(field, true, () -> getEditorFrame().getTrackData().getSegments(),
				() -> field.getText().trim().isEmpty() ? null
					: closestSegmentName(field.getText().trim(), getEditorFrame().getTrackData().getSegments()));
			chooser.setBounds(bounds);
			add(chooser);
		}
		addLabel(this, row, widthLabel, "Width", 110);
		addTextField(this, row++, widthTextField, pits.getWidth(), 120, 125);
		widthTextField.setToolTipText("Width of each pit (empty = 5 m)");
		showFileText(widthTextField, null, "Main Track/Pits/width", "Main Track/pit width");
		addLabel(this, row, lengthLabel, "Length", 110);
		addTextField(this, row++, lengthTextField, pits.getLength(), 120, 125);
		lengthTextField.setToolTipText("Length of each pit (empty = 15 m)");
		showFileText(lengthTextField, null, "Main Track/Pits/length", "Main Track/pit length");
		if (showMaxPitsAndIndicator())
		{
			addLabel(this, row, indicatorLabel, "Indicator", 110);
			add(getIndicatorComboBox(), null);
			getIndicatorComboBox().setBounds(120, rowY(row++), 175, 23);
		}
		addLabel(this, row, speedLimitLabel, "Speed Limit", 110);
		addTextField(this, row, speedLimitTextField, pits.getSpeedLimitValue(), 120, 125);
		speedLimitTextField.setToolTipText("Pit lane speed limit (empty = 25 m/s, 90 km/h)");
		add(getSpeedLimitUnitsLabel(), null);
		getSpeedLimitUnitsLabel().setBounds(260, rowY(row), 40, 23);
		add(getSpeedLimitUnitsComboBox(), null);
		getSpeedLimitUnitsComboBox().setBounds(300, rowY(row), 140, 23);
		row += 2;

		addLabel(this, row, addPitsLabel, "Add Pits", 110);
		add(getAddPitsCheckBox(), null);
		getAddPitsCheckBox().setBounds(116, rowY(row) + 2, 185, 20);
		add(getLengthsCheckBox(), null);
		getLengthsCheckBox().setBounds(305, rowY(row) + 2, 150, 20);
		row++;
		// the lengths, in the order of the zones: entry, pits, buildings, exit
		addLabel(this, row, entryLengthLabel, "Entry Length", 110);
		addTextField(this, row, entryLengthTextField, "", 120, 125);
		addLabel(this, row++, entryLengthUnitsLabel, "m", 250, 30);
		entryLengthTextField.setToolTipText("Length of the pit entry, before the pits");
		addLabel(this, row, pitsOffsetLabel, "Pits Offset", 110);
		add(getPitsOffsetComboBox(), null);
		getPitsOffsetComboBox().setBounds(120, rowY(row), 175, 23);
		addTextField(this, row, pitsOffsetTextField, "", 300, 80);
		addLabel(this, row++, pitsOffsetUnitsLabel, "m", 385, 30);
		pitsOffsetTextField.setToolTipText("Distance from the start line to the start of the pits. A negative value puts them before the line.");
		addLabel(this, row, pitsLengthLabel, "Pits Length", 110);
		addTextField(this, row, pitsLengthTextField, "", 120, 125);
		addLabel(this, row++, pitsLengthUnitsLabel, "m", 250, 200);
		pitsLengthTextField.setToolTipText("Length of the pits, from the pit start to the pit end");
		if (options)
		{
			addLabel(this, row, buildingsOffsetLabel, "Buildings Offset", 110);
			addTextField(this, row, buildingsOffsetTextField, "", 120, 125);
			addLabel(this, row++, buildingsOffsetUnitsLabel, "m from pit start", 250, 150);
			buildingsOffsetTextField.setToolTipText("Where the pit buildings start, from the pit start");
			addLabel(this, row, pitCountLabel, "Number of Pits", 110);
			addTextField(this, row, pitCountTextField, "", 120, 125);
			addLabel(this, row++, pitCountUnitsLabel, "", 250, 200);
			pitCountTextField.setToolTipText("Number of pits. The buildings are this many pit lengths long.");
		}
		addLabel(this, row, exitLengthLabel, "Exit Length", 110);
		addTextField(this, row, exitLengthTextField, "", 120, 125);
		addLabel(this, row++, exitLengthUnitsLabel, "m", 250, 30);
		exitLengthTextField.setToolTipText("Length of the pit exit, after the pits");
		fillLengthFields();
		javax.swing.event.DocumentListener update = new javax.swing.event.DocumentListener()
		{
			public void insertUpdate(javax.swing.event.DocumentEvent e)
			{
				updateLengthReadOuts();
			}

			public void removeUpdate(javax.swing.event.DocumentEvent e)
			{
				updateLengthReadOuts();
			}

			public void changedUpdate(javax.swing.event.DocumentEvent e)
			{
				updateLengthReadOuts();
			}
		};
		pitsLengthTextField.getDocument().addDocumentListener(update);
		pitCountTextField.getDocument().addDocumentListener(update);
		lengthTextField.getDocument().addDocumentListener(update);
		updateLengthReadOuts();
		setLengthsEnabled(false);

		add(getTabbedPane(), null);
		getTabbedPane().setLocation(10, rowY(row));

		// under the tabs, whatever their height
		int buttonY = rowY(row) + getTabbedPane().getHeight() + 5;
		int buttonWidth = 70;
		int totalWidth = buttonWidth * 3 + 20;
		int startX = (530 - totalWidth) / 2;
		add(getApplyButton(), null);
		getApplyButton().setBounds(startX, buttonY, buttonWidth, 25);
		add(getUndoButton(), null);
		getUndoButton().setBounds(startX + buttonWidth + 10, buttonY, buttonWidth, 25);
		add(getRedoButton(), null);
		getRedoButton().setBounds(startX + buttonWidth * 2 + 20, buttonY, buttonWidth, 25);
		// beside the segment it fixes (see updateFitButton)
		add(getFitButton(), null);

		setButtonsVisible(false);

		// Fit Segments follows the values typed in the tab (the pit segments, max
		// pits, side...), but not the pit generator's tabs, which change nothing yet
		fitCheckTimer = new javax.swing.Timer(300, e -> updateFitButton());
		fitCheckTimer.setRepeats(false);
		watchForFitCheck(this);
		javax.swing.SwingUtilities.invokeLater(() -> updateFitButton());
	}

	/** Checks the fit again after a change to a field or choice in the container */
	private void watchForFitCheck(java.awt.Container container)
	{
		for (java.awt.Component component : container.getComponents())
		{
			if (component == tabbedPane)
				continue;
			if (component instanceof JTextField)
			{
				((JTextField) component).getDocument().addDocumentListener(new javax.swing.event.DocumentListener()
				{
					public void insertUpdate(javax.swing.event.DocumentEvent e)
					{
						fitCheckTimer.restart();
					}

					public void removeUpdate(javax.swing.event.DocumentEvent e)
					{
						fitCheckTimer.restart();
					}

					public void changedUpdate(javax.swing.event.DocumentEvent e)
					{
						fitCheckTimer.restart();
					}
				});
			}
			else if (component instanceof JComboBox)
				((JComboBox<?>) component).addActionListener(e -> fitCheckTimer.restart());
			else if (component instanceof java.awt.Container)
				watchForFitCheck((java.awt.Container) component);
		}
	}

	private JButton getFitButton()
	{
		if (fitButton == null)
		{
			fitButton = new JButton("Fit Segments");
			// it only shows when there is a problem to fix
			fitButton.setForeground(java.awt.Color.RED);
			fitButton.setVisible(false);
			fitButton.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					fitSegments();
					updateFitButton();
				}
			});
		}
		return fitButton;
	}

	/**
	 * Shows Fit Segments only when the pits, as typed in the dialog, don't fit
	 * their segments (see fitSegments), with the problem as its tool tip, beside
	 * the segment it changes: the stop buildings segment (the pit end in TORCS)
	 * when the last pit doesn't end where it should, otherwise the start
	 * buildings segment (the pit start in TORCS) when the pits don't line up
	 * across the finish line.
	 */
	private void updateFitButton()
	{
		String problem = null;
		JTextField field = null;
		try
		{
			utils.circuit.GameTrack.PitLayout layout = pitLayoutOfDialog();
			problem = layout == null ? null : layout.problem();
			if (problem != null)
			{
				boolean torcs = !getEditorFrame().getGameType().hasPitOptions();
				if (layout.endProblem() != null)
					field = torcs ? endTextField : stopBuildingsTextField;
				else
					field = torcs ? startTextField : startBuildingsTextField;
			}
		}
		catch (RuntimeException e)
		{
			// half-typed values: nothing to fit yet
		}
		// the field is in a segment chooser, which is what has the row's place
		java.awt.Component row = field;
		while (row != null && row.getParent() != this)
			row = row.getParent();
		if (row == null)
			problem = null;
		else
			getFitButton().setBounds(row.getX() + row.getWidth() + 10, row.getY(), 110, row.getHeight());
		getFitButton().setVisible(problem != null);
		getFitButton().setToolTipText(problem == null ? null : "<html><body style='width: 400px'>" + problem
			+ ".<br><br>Click to fit the segments to the pits.</body></html>");
	}

	private boolean isVersion3()
	{
		return getEditorFrame().getTrackData().getHeader().getVersion() == 3;
	}

	/** The version 3 loaders don't read max pits or an indicator */
	private boolean showMaxPitsAndIndicator()
	{
		return getEditorFrame().getGameType().hasPitOptions() && !isVersion3();
	}

	// the pit type choices, in pit style order ("none" is no pit style)
	private static final String[] STYLE_ITEMS = {"none", "no pits", "on track side", "on separate path", "no building"};

	/**
	 * The pit type choices, "none" saying what the game does without one: track
	 * side pits, but no pits for a version 3 track
	 */
	private String[] styleItems()
	{
		String[] items = STYLE_ITEMS.clone();
		items[0] = isVersion3() ? "none (no pits)" : "none (track side)";
		return items;
	}

	private static int rowY(int row)
	{
		return 10 + row * 27;
	}

	/**
	 * The surfaces the track can use: the default ones (the names it starts with,
	 * when the game's surfaces file wasn't found) only when it includes them, and
	 * its own
	 */
	private void addDefaultSurfaces(Vector<String> surfaceVector)
	{
		String[] fallback = surfaceVector.toArray(new String[0]);
		surfaceVector.clear();
		surfaceVector.addAll(getEditorFrame().getUsableSurfaceNames(fallback));
		Collections.sort(surfaceVector);
	}

	/**
	 * This method initializes styleComboBox
	 *
	 * @return javax.swing.JComboBox
	 */
	private JComboBox<String> getStyleComboBox()
	{
		if (styleComboBox == null)
		{
			int style = getEditorFrame().getPits().getStyle();
			int index = style == Integer.MAX_VALUE ? 0 : style + 1;
			String[] items = styleItems();
			if (isVersion3())
			{
				// the version 3 loaders only build track side pits; another type the
				// track already has stays listed, so looking doesn't change it
				items = java.util.Arrays.copyOf(styleItems(), 3);
				if (index >= 3 && index < STYLE_ITEMS.length)
				{
					items = java.util.Arrays.copyOf(items, 4);
					items[3] = STYLE_ITEMS[index];
				}
				styleComboBox = new JComboBox<String>(items);
				styleComboBox.setToolTipText("Version 3 tracks can only have pits on the track side.");
			}
			else if (!getEditorFrame().getGameType().hasPitOptions())
			{
				// TORCS doesn't support buildings, so hide "no building"
				items = java.util.Arrays.copyOf(styleItems(), STYLE_ITEMS.length - 1);
				styleComboBox = new JComboBox<String>(items);
			}
			else
			{
				styleComboBox = new JComboBox<String>(items);
			}
			styleComboBox.setBounds(120, 10, 125, 23);
			selectStyle();
		}
		return styleComboBox;
	}

	private void selectStyle()
	{
		int style = getEditorFrame().getPits().getStyle();
		int index = style == Integer.MAX_VALUE ? 0 : style + 1;
		if (index >= 0 && index < STYLE_ITEMS.length)
			styleComboBox.setSelectedItem(styleItems()[index]);
	}

	/**
	 * This method initializes sideComboBox
	 *
	 * @return javax.swing.JComboBox
	 */
	private JComboBox<String> getSideComboBox()
	{
		if (sideComboBox == null)
		{
			// the games use right when there's no side
			String[] items = {"none (right)", "right", "left"};
			sideComboBox = new JComboBox<String>(items);
			sideComboBox.setBounds(120, 37, 125, 23);
			selectSide();
		}
		return sideComboBox;
	}

	private void selectSide()
	{
		String side = getEditorFrame().getPits().getSide();
		if (side == null || side.isEmpty())
			sideComboBox.setSelectedIndex(0);
		else
			selectItem(sideComboBox, side);
	}

	/**
	 * This method initializes indicatorComboBox
	 *
	 * @return javax.swing.JComboBox
	 */
	private JComboBox<String> getIndicatorComboBox()
	{
		if (indicatorComboBox == null)
		{
			indicatorComboBox = new JComboBox<String>();
			indicatorComboBox.setBounds(120, 307, 175, 23);
			indicatorComboBox.setToolTipText("<html>The game shows it only for \"no building\" pits that have a car.<br>"
				+ "1 uses pit_indicator.ac; 2 or more uses normal_pit_indicator.ac.</html>");
			selectIndicator();
		}
		return indicatorComboBox;
	}

	/**
	 * The choices: none (no attribute), 1 (pit_indicator.ac) and 2
	 * (normal_pit_indicator.ac, which the game shows for any value above 1), and
	 * any other value the track has, kept as it is.
	 */
	private void selectIndicator()
	{
		int indicator = getEditorFrame().getPits().getIndicator();
		javax.swing.DefaultComboBoxModel<String> model = new javax.swing.DefaultComboBoxModel<String>(
			new String[] {"none", "1  pit_indicator.ac", "2  normal_pit_indicator.ac"});
		otherIndicator = Integer.MAX_VALUE;
		int index;
		if (indicator == Integer.MAX_VALUE)
			index = 0;
		else if (indicator == 1 || indicator == 2)
			index = indicator;
		else
		{
			otherIndicator = indicator;
			model.addElement(indicator + (indicator > 1 ? "  normal_pit_indicator.ac" : "  none in the game"));
			index = 3;
		}
		indicatorComboBox.setModel(model);
		indicatorComboBox.setSelectedIndex(index);
	}

	/**
	 * This method initializes speedLimitUnitsComboBox
	 *
	 * @return javax.swing.JComboBox
	 */
	private JLabel getSpeedLimitUnitsLabel()
	{
		speedLimitUnitsLabel.setText("Units");;
		speedLimitUnitsLabel.setBounds(260, 334, 40, 23);

		return speedLimitUnitsLabel;
	}

	/**
	 * This method initializes speedLimitUnitsComboBox
	 *
	 * @return javax.swing.JComboBox
	 */
	private JComboBox<String> getSpeedLimitUnitsComboBox()
	{
		if (speedLimitUnitsComboBox == null)
		{
			// a speed limit without units is in meters per second
			String[] items = {"none (m/s)", "meters per second", "kilometers per hour", "miles per hour"};
			// TORCS track files use km/h
			speedLimitUnitsComboBox = new JComboBox<String>(items);
			speedLimitUnitsComboBox.setBounds(300, 334, 140, 23);
			selectSpeedLimitUnits();
			speedLimitUnitsComboBox.addActionListener(new java.awt.event.ActionListener()
			{
				public void actionPerformed(java.awt.event.ActionEvent e)
				{
					// Should we convert the speed limit to the new units?
				}
			});
		}
		return speedLimitUnitsComboBox;
	}

	private void selectSpeedLimitUnits()
	{
		DoubleValue speedLimit = getEditorFrame().getPits().getSpeedLimit();
		int index = -1;

		if (speedLimit == null || speedLimit.units == null || Double.isNaN(speedLimit.value))
			index = 0;
		else if (speedLimit.units.equals("m") || speedLimit.units.equalsIgnoreCase("mps"))
			index = 1;
		else if (isKilometersPerHour(speedLimit.units))
			index = 2;
		else if (speedLimit.units.equalsIgnoreCase("mph"))
			index = 3;
		speedLimitUnitsComboBox.setSelectedIndex(index);
	}

	/**
	 * Shows the track's pit settings in the dialog's fields and generator
	 * tabs, after an undo or redo of a generation has put back other settings.
	 */
	private void refillFields()
	{
		Pits pits = getEditorFrame().getPits();
		boolean options = getEditorFrame().getGameType().hasPitOptions();

		selectStyle();
		selectSide();
		setTextField(entryTextField, pits.getEntry());
		setTextField(startTextField, pits.getStart());
		if (options)
		{
			setTextField(startBuildingsTextField, pits.getStartBuildings());
			setTextField(stopBuildingsTextField, pits.getStopBuildings());
		}
		if (showMaxPitsAndIndicator())
		{
			setTextField(maxPitsTextField, pits.getMaxPits());
			selectIndicator();
		}
		setTextField(endTextField, pits.getEnd());
		setTextField(exitTextField, pits.getExit());
		setTextField(widthTextField, pits.getWidth());
		setTextField(lengthTextField, pits.getLength());
		setTextField(speedLimitTextField, pits.getSpeedLimitValue());
		selectSpeedLimitUnits();
		refillTabs();
	}

	private JCheckBox getAddPitsCheckBox()
	{
		if (addPitsCheckBox == null)
		{
			addPitsCheckBox = new JCheckBox("using existing segments");
			addPitsCheckBox.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					// adding pits needs pit segments that exist
					// whether the pits fit their segments is checked on Apply and Ok
					if (addPitsCheckBox.isSelected() && (!checkSegmentNames(PitProperties.this) || !checkOrder(PitProperties.this)))
					{
						addPitsCheckBox.setSelected(false);
						return;
					}
					if (addPitsCheckBox.isSelected())
					{
						getLengthsCheckBox().setSelected(false);
						setLengthsEnabled(false);
						addTabs();
						refreshFromTrack();
					}
					setButtonsVisible(addPitsCheckBox.isSelected());
				}
			});
		}
		return addPitsCheckBox;
	}

	private void setButtonsVisible(boolean visible)
	{
		getApplyButton().setVisible(visible);
		getUndoButton().setVisible(visible);
		getRedoButton().setVisible(visible);
		getTabbedPane().setVisible(visible);
	}

	private JButton getApplyButton()
	{
		if (applyButton == null)
		{
			applyButton = new JButton("Apply");
			applyButton.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					doGenerate();
				}
			});
		}
		return applyButton;
	}

	/** @return where the game places the pits, or null */
	private utils.circuit.GameTrack.PitLayout pitLayout()
	{
		return generator().pitLayout();
	}

	/** @return the pit generator, for the track: the view is redrawn when it changes the segments */
	private PitGenerator generator()
	{
		return new PitGenerator(getEditorFrame(), this::refreshView);
	}

	/** The stop buildings segment (the pit end in TORCS): its name as the dialog calls it */
	private String stopLabel()
	{
		return getEditorFrame().getGameType().hasPitOptions() ? "Stop Buildings" : "End";
	}

	/**
	 * Checks that the pit segments typed in the dialog are segments of the track
	 * (the game finds them by their exact name), and that the entry, start, end
	 * and exit are all set when one is, and if not, asks for the right ones: for
	 * each, a list of the track's segments, the closest name picked, or none.
	 *
	 * @return true when they all exist or were fixed, false when the user cancelled
	 */
	public boolean checkSegmentNames(java.awt.Component parent)
	{
		boolean options = getEditorFrame().getGameType().hasPitOptions();
		JTextField[] fields = options
			? new JTextField[] { entryTextField, startTextField, startBuildingsTextField, stopBuildingsTextField, endTextField, exitTextField }
			: new JTextField[] { entryTextField, startTextField, endTextField, exitTextField };
		String[] labels = options
			? new String[] { "Entry", "Start", "Start Buildings", "Stop Buildings", "End", "Exit" }
			: new String[] { "Entry", "Start", "End", "Exit" };
		// entry, start, end and exit: the game has no pits without all four
		boolean[] needed = options ? new boolean[] { true, true, false, false, true, true } : new boolean[] { true, true, true, true };
		SegmentVector data = getEditorFrame().getTrackData().getSegments();
		boolean anySet = false;
		for (int i = 0; i < fields.length; i++)
			anySet |= needed[i] && !fields[i].getText().trim().isEmpty();

		java.util.List<JTextField> bad = new java.util.ArrayList<JTextField>();
		java.util.List<String> problems = new java.util.ArrayList<String>();
		java.util.List<String> guesses = new java.util.ArrayList<String>();
		for (int i = 0; i < fields.length; i++)
		{
			String name = fields[i].getText().trim();
			if (name.isEmpty())
			{
				if (!needed[i] || !anySet)
					continue;
				problems.add(labels[i] + ": missing, the game has no pits without it");
				// a segment named for it
				String guess = null;
				for (int j = 0; j < data.size(); j++)
					if (("pit " + labels[i]).equalsIgnoreCase(data.get(j).getName()))
						guess = data.get(j).getName();
				guesses.add(guess);
			}
			else if (data.getSegmentFromName(name) == null)
			{
				problems.add(labels[i] + ": \"" + name + "\" isn't a segment");
				guesses.add(closestSegmentName(name, data));
			}
			else
				continue;
			bad.add(fields[i]);
		}
		if (bad.isEmpty())
			return true;

		String[] picks = pickSegments(parent, "Pit Segments", problems, guesses, data, false);
		if (picks == null)
			return false;
		for (int i = 0; i < picks.length; i++)
			bad.get(i).setText(picks[i]);
		return true;
	}

	/** @return whether the pit segments typed in the dialog are in order round the track; says what isn't */
	public boolean checkOrder(java.awt.Component parent)
	{
		String problem = Pits.orderProblem(getEditorFrame().getTrackData().getSegments(), entryTextField.getText(),
			startTextField.getText(), startBuildingsTextField.getText(), stopBuildingsTextField.getText(),
			endTextField.getText(), exitTextField.getText(), getEditorFrame().getGameType().hasPitOptions());
		if (problem == null)
			return true;
		JOptionPane.showMessageDialog(parent, "<html><body style='width: 400px'>" + problem + ".</body></html>", "Pit Segments",
			JOptionPane.ERROR_MESSAGE);
		return false;
	}

	/**
	 * @return where the game places the pits with the values typed in the dialog,
	 *         without changing the track: the dialog's values are tried on a copy
	 *         of the pits
	 */
	private utils.circuit.GameTrack.PitLayout pitLayoutOfDialog()
	{
		utils.circuit.MainTrack mainTrack = getEditorFrame().getTrackData().getMainTrack();
		Pits pits = mainTrack.getPits();
		boolean modified = getEditorFrame().documentIsModified;
		try
		{
			mainTrack.setPits(clonePits(pits));
			applyFields();
			return pitLayout();
		}
		finally
		{
			mainTrack.setPits(pits);
			getEditorFrame().documentIsModified = modified;
		}
	}

	/**
	 * Warns when the last pit doesn't end where it should (see fitSegments),
	 * with the values typed in the dialog, and offers to fit the segments.
	 *
	 * @return true to go on (fitted, or ignored), false when the user cancelled
	 *         or the fit didn't work
	 */
	public boolean checkBuildingsEnd(java.awt.Component parent)
	{
		utils.circuit.GameTrack.PitLayout layout = pitLayoutOfDialog();
		String problem = layout == null ? null : layout.problem();
		if (problem == null)
			return true;
		String[] options = { "Fit Segments", "Ignore", "Cancel" };
		int answer = JOptionPane.showOptionDialog(parent, "<html><body style='width: 400px'>" + problem
			+ ".<br><br>Fit Segments fits the segments to the pits; Ignore leaves them as they are.</body></html>",
			"Pit Buildings", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
		if (answer == 1)
			return true;
		if (answer != 0)
			return false;
		fitSegments();
		// it may not have worked (a spiral), and says why
		layout = pitLayoutOfDialog();
		return layout == null || layout.problem() == null;
	}

	/**
	 * Moves where the pits start, so the finish line is a whole number of pits
	 * from it: splits the segment there, and makes its second piece the start
	 * buildings segment (the pit start in TORCS). The pits start earlier when
	 * there's room in the pit lane, otherwise later.
	 *
	 * @return what was done, and what went wrong or null
	 */
	private String[] fitStart(utils.circuit.GameTrack.PitLayout layout, boolean torcs)
	{
		Pits pits = getEditorFrame().getPits();
		SegmentVector data = getEditorFrame().getTrackData().getSegments();
		int n = data.size();
		double[] pos = new double[n + 1];
		for (int i = 0; i < n; i++)
			pos[i + 1] = pos[i] + utils.circuit.SegmentSplitter.drivenLength(getEditorFrame(), data.get(i));
		double trackLength = pos[n];
		Segment first = data.getSegmentFromName(layout.firstName);
		if (first == null)
			return new String[] { null, "The segment the pits start in, " + layout.firstName + ", wasn't found" };
		double len = layout.len;
		double from = pos[data.indexOf(first)];
		double toLine = trackLength - from;
		double rest = toLine % len;
		// the earliest the pits can start: the start of the pit start segment, or
		// in TORCS, where the pit start is, the segment after the pit entry
		Segment lowest = torcs ? data.getSegmentFromName(pits.getEntry()) : data.getSegmentFromName(pits.getStart());
		double room = 0;
		if (lowest != null)
		{
			int i = data.indexOf(lowest);
			double low = torcs ? pos[i + 1] : pos[i];
			room = ((from - low) % trackLength + trackLength) % trackLength;
		}
		double at = room >= len - rest - 0.005 ? from - (len - rest) : from + rest;
		if (at < 0)
			at += trackLength;
		if (at >= trackLength - 0.005)
			at = 0;

		int i = 0;
		while (i < n - 1 && pos[i + 1] <= at + 0.005)
			i++;
		Segment segment = data.get(i);
		Segment start;
		String message = "";
		if (Math.abs(at - pos[i]) < 0.005)
			start = segment;
		else
		{
			utils.circuit.SegmentSplitter splitter = new utils.circuit.SegmentSplitter(getEditorFrame());
			String name = segment.getName();
			start = splitter.splitAtFraction(segment, (at - pos[i]) / (pos[i + 1] - pos[i]));
			if (start == null)
				return new String[] { null, name + " couldn't be split where the pits should start: " + splitter.getProblem() };
			message = String.format("%s was split %.2f m from its start, and %s is its second piece.%n", name, at - pos[i], start.getName());
		}
		if (torcs)
			pits.setStart(start.getName());
		else
			pits.setStartBuildings(start.getName());
		double before = (trackLength - at) % trackLength;
		message += String.format("The pits now start at %s, %.2f m (%d pits) before the finish line, so the pit boxes line up across it.%n",
			start.getName(), before, Math.round(before / len));
		return new String[] { message, null };
	}

	/**
	 * Makes the pits fill whole segments: splits the segment the last pit ends
	 * in, there. In TORCS the first piece becomes the pit end. In Speed Dreams and
	 * CSR the segment after the pits becomes the stop buildings segment and max
	 * pits is set to the number of pits: the game leaves the stop buildings
	 * segment out of the pits' stretch, where it replaces the barrier with an
	 * invisible one, so the segments the pits stand on all have to come before
	 * it. The game places the pits from the start of the start buildings
	 * segment, so they always start at a segment's start.
	 */
	private void fitSegments()
	{
		// the pit segments have to exist, in order
		if (!checkSegmentNames(this) || !checkOrder(this))
			return;
		boolean wasModified = getEditorFrame().documentIsModified;
		saveInitialState();
		UndoPitGeneration undo = new UndoPitGeneration(getEditorFrame(), getEditorFrame()::redrawCircuit);
		// fit the pits as they are in the dialog
		applyFields();
		utils.circuit.GameTrack.PitLayout layout = pitLayout();
		if (layout == null || layout.endName == null)
		{
			undo.undo();
			getEditorFrame().documentIsModified = wasModified;
			JOptionPane.showMessageDialog(this, "There are no pits to fit: the pits need an entry, start, end, exit and side.",
				"Fit Segments", JOptionPane.INFORMATION_MESSAGE);
			return;
		}
		if (layout.endsOnStop() && layout.lineProblem() == null)
		{
			JOptionPane.showMessageDialog(this, "The pits already fit: the last pit ends at the end of " + layout.endName
				+ ", and the " + stopLabel() + " segment is " + layout.stopName + ".", "Fit Segments", JOptionPane.INFORMATION_MESSAGE);
			return;
		}

		Pits pits = getEditorFrame().getPits();
		boolean torcs = !getEditorFrame().getGameType().hasPitOptions();
		SegmentVector data = getEditorFrame().getTrackData().getSegments();
		String message = "";

		// first where the pits start, which moves where they end
		if (layout.lineProblem() != null)
		{
			String[] result = fitStart(layout, torcs);
			if (result[1] != null)
			{
				undo.undo();
				getEditorFrame().documentIsModified = wasModified;
				refillFields();
				refreshView();
				JOptionPane.showMessageDialog(this, result[1] + ", so nothing was changed.", "Fit Segments", JOptionPane.WARNING_MESSAGE);
				return;
			}
			message = result[0];
			refreshView();
			layout = pitLayout();
			if (layout == null || layout.endName == null)
			{
				undo.undo();
				getEditorFrame().documentIsModified = wasModified;
				refillFields();
				refreshView();
				JOptionPane.showMessageDialog(this, "Moving the start of the pits left no pits to fit, so nothing was changed.",
					"Fit Segments", JOptionPane.WARNING_MESSAGE);
				return;
			}
		}

		Segment segment = null;
		boolean spiral = false;
		if (!layout.endsOnStopSegment())
		{
			segment = data.getSegmentFromName(layout.endName);
			// before it is split
			spiral = segment instanceof utils.circuit.Curve
				&& ((utils.circuit.Curve) segment).getValidRadiusEnd() != ((utils.circuit.Curve) segment).getRadiusStart();
			String next = layout.nextName;
			if (Math.abs(layout.endInto - layout.endLength) >= 0.005f)
			{
				utils.circuit.SegmentSplitter splitter = new utils.circuit.SegmentSplitter(getEditorFrame());
				Segment piece2 = segment == null ? null : splitter.splitAtFraction(segment, layout.endInto / layout.endLength);
				if (piece2 == null)
				{
					undo.undo();
					getEditorFrame().documentIsModified = wasModified;
					JOptionPane.showMessageDialog(this, layout.endName + " couldn't be split: "
						+ (segment == null ? "it wasn't found" : splitter.getProblem()), "Fit Segments", JOptionPane.ERROR_MESSAGE);
					return;
				}
				// the pit lane keeps its end and exit: the end of the second piece; but
				// when the pits went on past the pit end, the first piece becomes the
				// pit end below, so the pit lane reaches the last pit
				if (!torcs && layout.endName.equals(pits.getEnd()) && !layout.pastPitEnd)
					pits.setEnd(piece2.getName());
				if (layout.endName.equals(pits.getExit()))
					pits.setExit(piece2.getName());
				next = piece2.getName();
				message += String.format("%s was split %.2f m from its start, and %s is its second piece.%n", layout.endName,
					layout.endInto, piece2.getName());
			}
			int count = layout.pits.size();
			if (torcs)
			{
				pits.setEnd(layout.endName);
				message += "The pit end is now " + layout.endName + ", where the last pit ends.";
			}
			else
			{
				pits.setStopBuildings(next);
				pits.setMaxPits(count);
				message += String.format("The stop buildings segment is now %s, the one after the pits, and max pits is %d.%n"
					+ "So %s is part of the pits: the game doesn't draw its barrier through them, but cars still hit it.",
					next, count, layout.endName);
				// the pit lane goes on to the end of the last pit
				if (layout.pastPitEnd)
				{
					pits.setEnd(layout.endName);
					message += String.format("%nThe pits went past the pit end %s, so the pit end is now %s and the pit lane reaches the last pit.",
						layout.pitEndName, layout.endName);
					int exit = data.indexOf(data.getSegmentFromName(pits.getExit()));
					int start = data.indexOf(data.getSegmentFromName(pits.getStart()));
					int newEnd = data.indexOf(data.getSegmentFromName(layout.endName));
					int n = data.size();
					if (exit >= 0 && start >= 0 && newEnd >= 0 && (exit - start + n) % n <= (newEnd - start + n) % n)
						message += String.format("%nThe pit exit %s is now at or before the pit end: it has to come after it.", pits.getExit());
				}
			}
		}

		// Speed Dreams and CSR leave out the barrier along all but the last step of
		// the stop buildings segment: make it one step long, where the pits end
		if (!torcs)
		{
			refreshView();
			utils.circuit.GameTrack.PitLayout now = pitLayout();
			if (now != null && now.endsOnStopSegment() && now.stopSteps > 1)
			{
				Segment stop = data.getSegmentFromName(now.stopName);
				double length = stop == null ? 0 : utils.circuit.SegmentSplitter.drivenLength(getEditorFrame(), stop);
				utils.circuit.SegmentSplitter splitter = new utils.circuit.SegmentSplitter(getEditorFrame());
				Segment piece2 = stop == null || !(length > 0) ? null : splitter.splitAtFraction(stop, now.stopStepLength / length);
				if (piece2 == null)
				{
					undo.undo();
					getEditorFrame().documentIsModified = wasModified;
					refillFields();
					refreshView();
					JOptionPane.showMessageDialog(this, now.stopName + " couldn't be split to make the stop buildings segment one step long: "
						+ (stop == null ? "it wasn't found" : splitter.getProblem()) + ", so nothing was changed.",
						"Fit Segments", JOptionPane.WARNING_MESSAGE);
					return;
				}
				// the pit lane and its exit keep their end
				if (now.stopName.equals(pits.getEnd()))
					pits.setEnd(piece2.getName());
				if (now.stopName.equals(pits.getExit()))
					pits.setExit(piece2.getName());
				message += String.format((message.isEmpty() ? "" : "%n") + "%s was split %.2f m from its start, and %s is its second piece: the stop buildings segment "
					+ "is one step long, as the game leaves out the barrier along all but its last step.", now.stopName,
					now.stopStepLength, piece2.getName());
			}
		}

		// a spiral is only split where one of the game's steps ends: not good enough
		// (the pieces' shapes are worked out when the track is drawn)
		refreshView();
		utils.circuit.GameTrack.PitLayout after = pitLayout();
		String problem = after == null ? "the pits are gone" : after.endProblem() != null ? after.endProblem() : after.lineProblem();
		if (problem != null)
		{
			double at = segment == null ? 0 : utils.circuit.SegmentSplitter.drivenLength(getEditorFrame(), segment);
			undo.undo();
			getEditorFrame().documentIsModified = wasModified;
			refillFields();
			refreshView();
			JOptionPane.showMessageDialog(this, spiral && after != null && after.endProblem() != null
				? String.format("The last pit ends %.2f m into %s, a spiral the game builds in steps.%n"
					+ "It can only be split where a step ends, and the nearest is %.2f m from its start, so nothing was changed.%n"
					+ "Change the pit length or max pits, or the segment, so the last pit ends elsewhere.",
					layout.endInto, layout.endName, at)
				: "The pits still wouldn't fit (" + problem + "), so nothing was changed.",
				"Fit Segments", JOptionPane.WARNING_MESSAGE);
			return;
		}
		refillFields();

		undo.captureAfter();
		Undo.add(undo);
		generated.add(undo);
		undone.clear();
		updateGenerateButtons();
		refreshView();
		getEditorFrame().documentIsModified = true;
		JOptionPane.showMessageDialog(this, message, "Fit Segments", JOptionPane.INFORMATION_MESSAGE);
	}

	private JButton getUndoButton()
	{
		if (undoButton == null)
		{
			undoButton = new JButton("Undo");
			undoButton.setEnabled(false);
			undoButton.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					doUndoGenerate();
				}
			});
		}
		return undoButton;
	}

	private JButton getRedoButton()
	{
		if (redoButton == null)
		{
			redoButton = new JButton("Redo");
			redoButton.setEnabled(false);
			redoButton.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					doRedoGenerate();
				}
			});
		}
		return redoButton;
	}

	/**
	 * Saves the initial state when the first generate is done, so cancel
	 * can restore it. Each generate can be individually undone.
	 */
	private void saveInitialState()
	{
		if (initialSegments == null)
		{
			initialInstances = new Vector<Segment>(getEditorFrame().getTrackData().getSegments());
			initialSegments = cloneSegments(getEditorFrame().getTrackData().getSegments());
			initialPits = clonePits(getEditorFrame().getPits());
			initialModified = getEditorFrame().documentIsModified;
		}
	}

	private static Vector<Segment> cloneSegments(SegmentVector data)
	{
		Vector<Segment> clones = new Vector<Segment>(data.size());
		for (int i = 0; i < data.size(); i++)
			clones.add((Segment) data.get(i).clone());
		return clones;
	}

	private static Pits clonePits(Pits original)
	{
		Pits copy = new Pits();
		copy.setSide(original.getSide());
		copy.setEntry(original.getEntry());
		copy.setStart(original.getStart());
		copy.setStartBuildings(original.getStartBuildings());
		copy.setStopBuildings(original.getStopBuildings());
		copy.setMaxPits(original.getMaxPits());
		copy.setEnd(original.getEnd());
		copy.setExit(original.getExit());
		copy.setWidth(original.getWidth());
		copy.setLength(original.getLength());
		copy.setStyle(original.getStyle());
		copy.setIndicator(original.getIndicator());
		copy.setSpeedLimitValue(original.getSpeedLimitValue());
		copy.setSpeedLimitUnits(original.getSpeedLimitUnits());
		copy.copyGeneratorFrom(original);
		return copy;
	}

	private void doGenerate()
	{
		if (getLengthsCheckBox().isSelected())
		{
			doGenerateFromLengths();
			return;
		}
		// the pit segments have to exist, be in order, and should fit the pits
		if (!checkSegmentNames(this) || !checkOrder(this) || !checkBuildingsEnd(this))
			return;
		// check the tabs first, so nothing is changed when something is missing
		String problem = generateProblem();
		if (problem != null)
		{
			JOptionPane.showMessageDialog(this, problem, "Add Pits", JOptionPane.ERROR_MESSAGE);
			return;
		}

		boolean wasModified = getEditorFrame().documentIsModified;
		saveInitialState();
		UndoPitGeneration undo = new UndoPitGeneration(getEditorFrame(), getEditorFrame()::redrawCircuit);
		// generate from what's in the dialog, not the last accepted values
		applyFields();
		storeTabs();
		boolean done;
		try
		{
			done = createPits();
		}
		catch (RuntimeException e)
		{
			e.printStackTrace();
			JOptionPane.showMessageDialog(this, "The pits couldn't be added: " + e, "Add Pits", JOptionPane.ERROR_MESSAGE);
			done = false;
		}
		if (!done)
		{
			// put back the track as it was: no undo step, and not modified
			// if it wasn't; the dialog keeps what was typed so it can be fixed
			undo.undo();
			getEditorFrame().documentIsModified = wasModified;
			return;
		}
		// so a later change to the pit segments shows their settings, not these
		getEditorFrame().getPits().getGenerator().setSegmentsKey(pitSegmentsKey());
		undo.captureAfter();
		Undo.add(undo);
		generated.add(undo);
		undone.clear();
		updateGenerateButtons();
		refreshView();
		getEditorFrame().documentIsModified = true;
	}

	private JCheckBox getLengthsCheckBox()
	{
		if (lengthsCheckBox == null)
		{
			lengthsCheckBox = new JCheckBox("using lengths");
			lengthsCheckBox.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					// the pit segments are made on Apply, so they needn't exist yet
					if (lengthsCheckBox.isSelected())
					{
						getAddPitsCheckBox().setSelected(false);
						addTabs();
					}
					setLengthsEnabled(lengthsCheckBox.isSelected());
					refreshFromTrack();
					setButtonsVisible(lengthsCheckBox.isSelected());
				}
			});
		}
		return lengthsCheckBox;
	}

	private JComboBox<String> getPitsOffsetComboBox()
	{
		if (pitsOffsetComboBox == null)
		{
			pitsOffsetComboBox = new JComboBox<String>(new String[] { CENTER_ON_LINE, OFFSET_FROM_LINE });
			pitsOffsetComboBox.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					// the offset starts from the centered one
					pitsOffsetTextField.setEditable(!centered());
					updateLengthReadOuts();
				}
			});
		}
		return pitsOffsetComboBox;
	}

	private boolean centered()
	{
		return CENTER_ON_LINE.equals(getPitsOffsetComboBox().getSelectedItem());
	}

	/** The lengths can only be changed when adding pits using lengths */
	private void setLengthsEnabled(boolean enabled)
	{
		JTextField[] fields = { entryLengthTextField, pitsOffsetTextField, pitsLengthTextField, buildingsOffsetTextField,
			pitCountTextField, exitLengthTextField };
		for (JTextField field : fields)
			field.setEnabled(enabled);
		getPitsOffsetComboBox().setEnabled(enabled);
		pitsOffsetTextField.setEditable(!centered());
	}

	/** @return the length of a pit: the dialog's, or the default */
	private double pitLength()
	{
		double length = getDouble(numberText(lengthTextField));
		return length > 0 ? length : 15.0;
	}

	/** @return the value without trailing zeros, to the cm */
	private static String meters(double value)
	{
		String text = String.format(java.util.Locale.US, "%.2f", value);
		if (text.contains("."))
			text = text.replaceAll("0+$", "").replaceAll("\\.$", "");
		return "-0".equals(text) ? "0" : text;
	}

	/** Shows the centered offset, and how long the buildings are or how many pits fit */
	private void updateLengthReadOuts()
	{
		double pitsLength = getDouble(pitsLengthTextField.getText());
		if (centered())
			pitsOffsetTextField.setText(pitsLength > 0 ? meters(-pitsLength / 2) : "");
		if (getEditorFrame().getGameType().hasPitOptions())
		{
			int count = getInteger(pitCountTextField.getText());
			pitCountUnitsLabel.setText(count != Integer.MAX_VALUE && count > 0 ? "buildings " + meters(count * pitLength()) + " m" : "");
			pitsLengthUnitsLabel.setText("m");
		}
		else
		{
			// TORCS fills the pits with as many pits as fit
			int count = pitsLength > 0 ? (int) Math.floor(pitsLength / pitLength() + 1e-6) : 0;
			pitsLengthUnitsLabel.setText(pitsLength > 0 ? "m (" + count + (count == 1 ? " pit)" : " pits)") : "m");
		}
		// using lengths, the entry's and exit's sides go on from where they'll be
		refreshFromTrack();
	}

	/**
	 * Fills the lengths from the track's pits, when it has them, otherwise with
	 * defaults: the pits centered on the start line (PitGenerator.lengthsOfPits).
	 */
	private void fillLengthFields()
	{
		PitLengths lengths = generator().lengthsOfPits(pitLength());
		entryLengthTextField.setText(meters(lengths.entryLength));
		pitsLengthTextField.setText(meters(lengths.pitsLength));
		buildingsOffsetTextField.setText(meters(lengths.buildingsOffset));
		pitCountTextField.setText(lengths.pitCount + "");
		exitLengthTextField.setText(meters(lengths.exitLength));
		getPitsOffsetComboBox().setSelectedItem(lengths.centered ? CENTER_ON_LINE : OFFSET_FROM_LINE);
		if (!lengths.centered)
			pitsOffsetTextField.setText(meters(lengths.pitsOffset));
	}

	/** @return the lengths typed in the dialog, as they are */
	private PitLengths typedLengths()
	{
		return new PitLengths(getDouble(entryLengthTextField.getText()), centered(), getDouble(pitsOffsetTextField.getText()),
			getDouble(pitsLengthTextField.getText()), getDouble(buildingsOffsetTextField.getText()),
			getInteger(pitCountTextField.getText()), getDouble(exitLengthTextField.getText()));
	}

	/**
	 * @return where the lengths in the dialog put the pits' parts along the track,
	 *         or null when one is wrong, after saying which
	 */
	private PitLengths.Positions readLengths(boolean torcs, double trackLength)
	{
		PitLengths lengths = typedLengths();
		String problem = lengths.problem(torcs, pitLength(), trackLength);
		if (problem != null)
		{
			JOptionPane.showMessageDialog(this, problem + ".", "Add Pits", JOptionPane.ERROR_MESSAGE);
			return null;
		}
		return lengths.positions(torcs, pitLength(), trackLength);
	}

	/**
	 * Trackgen starts the pit side's texture again at the start line, so when the
	 * pits go across it, the pit boxes after it only line up when it's a whole
	 * number of pits from the first pit. Offers to move the buildings (the pits in
	 * TORCS) so it is. Not with CSR's experimental features, whose trackgen starts
	 * the texture at the first pit (TrackContext.getPitsLineUpAtStart).
	 *
	 * @return false when the user cancelled
	 */
	private boolean checkLengthsLine(PitLengths.Positions lengths, boolean torcs, double trackLength)
	{
		if (!getEditorFrame().getPitsLineUpAtStart())
			return true;
		double pitLength = pitLength();
		PitLengths typed = typedLengths();
		PitLengths.LineUp lineUp = typed.lineUp(lengths, torcs, pitLength, trackLength);
		if (lineUp == null)
			return true;
		double toLine = lineUp.toLine, rest = lineUp.rest, shift = lineUp.shift;
		double offset = typed.offset();
		double buildings = typed.buildings(torcs);

		String message = String.format("The start line is %s m into the pits (%d pits and %s m): trackgen starts the pit box "
			+ "texture again at the line, so the boxes after it won't line up with the pits.", meters(toLine),
			(int) Math.floor(toLine / pitLength), meters(rest));
		String[] options;
		if (Double.isNaN(shift))
		{
			message += "<br><br>Change the lengths so the line is a whole number of pits from the first pit, or Ignore to go on.";
			options = new String[] { "Ignore", "Cancel" };
		}
		else
		{
			message += String.format("<br><br>Line Up moves the %s %s m %s, so %s.", torcs ? "pits" : "buildings",
				meters(Math.abs(shift)), shift < 0 ? "earlier" : "later",
				torcs ? "Pits Offset becomes " + meters(offset + shift) + " m" : "Buildings Offset becomes " + meters(buildings + shift) + " m");
			options = new String[] { "Line Up", "Ignore", "Cancel" };
		}
		int answer = JOptionPane.showOptionDialog(this, "<html><body style='width: 400px'>" + message + "</body></html>",
			"Pit Boxes", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
		if (answer < 0 || options[answer].equals("Cancel"))
			return false;
		if (options[answer].equals("Ignore"))
			return true;
		if (torcs)
		{
			getPitsOffsetComboBox().setSelectedItem(OFFSET_FROM_LINE);
			pitsOffsetTextField.setText(meters(offset + shift));
		}
		else
			buildingsOffsetTextField.setText(meters(buildings + shift));
		return true;
	}

	/**
	 * Makes the pit segments from the lengths (PitGenerator.placePitSegments), with
	 * the pits as they are in the dialog, and shows the pit segments made in the
	 * fields.
	 *
	 * @return what was done, and a problem or null
	 */
	private String[] placePitSegments(PitLengths.Positions lengths, boolean torcs)
	{
		applyFields();
		String[] result = generator().placePitSegments(lengths, torcs, pitLength(), showMaxPitsAndIndicator());
		Pits pits = getEditorFrame().getPits();
		entryTextField.setText(pits.getEntry());
		startTextField.setText(pits.getStart());
		if (!torcs)
		{
			startBuildingsTextField.setText(pits.getStartBuildings());
			stopBuildingsTextField.setText(pits.getStopBuildings());
			if (showMaxPitsAndIndicator())
				maxPitsTextField.setText(pits.getMaxPits() + "");
		}
		endTextField.setText(pits.getEnd());
		exitTextField.setText(pits.getExit());
		return result;
	}

	/**
	 * Adds the pits using lengths: makes the pit segments, then adds the pits to
	 * them as Add Pits using existing segments does, as one undo step.
	 */
	private void doGenerateFromLengths()
	{
		boolean torcs = !getEditorFrame().getGameType().hasPitOptions();
		double trackLength = PitGenerator.positions(getEditorFrame())[getEditorFrame().getTrackData().getSegments().size()];
		if (!(trackLength > 0))
			return;
		PitLengths.Positions lengths = readLengths(torcs, trackLength);
		if (lengths == null || !checkLengthsLine(lengths, torcs, trackLength))
			return;
		// lined up: read them again
		lengths = readLengths(torcs, trackLength);
		if (lengths == null)
			return;
		// check the tabs first, so nothing is changed when something is missing
		String problem = generateProblem();
		if (problem != null)
		{
			JOptionPane.showMessageDialog(this, problem, "Add Pits", JOptionPane.ERROR_MESSAGE);
			return;
		}

		JTextField[] names = { entryTextField, startTextField, startBuildingsTextField, stopBuildingsTextField, maxPitsTextField,
			endTextField, exitTextField };
		String[] typed = new String[names.length];
		for (int i = 0; i < names.length; i++)
			typed[i] = names[i].getText();
		boolean wasModified = getEditorFrame().documentIsModified;
		saveInitialState();
		UndoPitGeneration undo = new UndoPitGeneration(getEditorFrame(), getEditorFrame()::redrawCircuit);
		utils.undo.UndoCameras cameras = new utils.undo.UndoCameras(getEditorFrame().getTrackData());
		String[] result;
		try
		{
			result = placePitSegments(lengths, torcs);
			if (result[1] == null)
			{
				storeTabs();
				if (!createPits())
					result[1] = "";
			}
		}
		catch (RuntimeException e)
		{
			e.printStackTrace();
			result = new String[] { "", "The pits couldn't be added: " + e };
		}
		if (result[1] != null)
		{
			// put back the track as it was, and the names typed
			undo.undo();
			getEditorFrame().documentIsModified = wasModified;
			for (int i = 0; i < names.length; i++)
				names[i].setText(typed[i]);
			refreshView();
			// createPits() has said what was wrong
			if (!result[1].isEmpty())
				JOptionPane.showMessageDialog(this, "<html><body style='width: 400px'>" + result[1]
					+ ", so nothing was changed.</body></html>", "Add Pits", JOptionPane.ERROR_MESSAGE);
			return;
		}
		// so a later change to the pit segments shows their settings, not these
		getEditorFrame().getPits().getGenerator().setSegmentsKey(pitSegmentsKey());
		undo.captureAfter();
		Undo.add(undo);
		generated.add(undo);
		undone.clear();
		updateGenerateButtons();
		refreshView();
		getEditorFrame().documentIsModified = true;
		camerasChanged(cameras);
		if (!result[0].isEmpty())
			JOptionPane.showMessageDialog(this, result[0].trim(), "Add Pits", JOptionPane.INFORMATION_MESSAGE);
	}

	/** What to do when the cameras change: the Cameras tab shows them again */
	public void setCamerasChanged(Runnable camerasChanged)
	{
		this.camerasChanged = camerasChanged;
	}

	/** Tells when the cameras aren't as they were */
	private void camerasChanged(utils.undo.UndoCameras before)
	{
		before.captureAfter();
		if (before.changed() && camerasChanged != null)
			camerasChanged.run();
	}

	/** @return the last of the steps, or null */
	private static utils.undo.UndoInterface last(java.util.List<utils.undo.UndoInterface> steps)
	{
		return steps.isEmpty() ? null : steps.get(steps.size() - 1);
	}

	private void doUndoGenerate()
	{
		if (generated.isEmpty())
			return;
		if (Undo.undoStep() != last(generated))
		{
			JOptionPane.showMessageDialog(this, "A change was made since the pits were last added, in another window (Check's Fix folded sides, say),\n"
				+ "so the pits can't be taken back here: that change would be lost. Close this dialog with Ok and use the editor's Undo.", "Undo",
				JOptionPane.WARNING_MESSAGE);
			return;
		}
		utils.undo.UndoCameras cameras = new utils.undo.UndoCameras(getEditorFrame().getTrackData());
		Undo.undo();
		undone.add(generated.remove(generated.size() - 1));
		camerasChanged(cameras);
		refillFields();
		updateGenerateButtons();
		refreshView();
	}

	private void doRedoGenerate()
	{
		if (undone.isEmpty())
			return;
		if (Undo.redoStep() != last(undone))
		{
			// a change made since dropped what there was to redo
			undone.clear();
			updateGenerateButtons();
			JOptionPane.showMessageDialog(this, "A change was made since the pits were taken back, in another window (Check's Fix folded sides, say):\n"
				+ "there's nothing to redo any more.", "Redo", JOptionPane.WARNING_MESSAGE);
			return;
		}
		utils.undo.UndoCameras cameras = new utils.undo.UndoCameras(getEditorFrame().getTrackData());
		Undo.redo();
		generated.add(undone.remove(undone.size() - 1));
		camerasChanged(cameras);
		refillFields();
		updateGenerateButtons();
		refreshView();
	}

	private void updateGenerateButtons()
	{
		getUndoButton().setEnabled(!generated.isEmpty());
		getRedoButton().setEnabled(!undone.isEmpty());
		// adding the pits, or undoing it, changes the segments
		if (fitCheckTimer != null)
			fitCheckTimer.restart();
	}

	private void refreshView()
	{
		getEditorFrame().getCircuitView().redrawCircuit();
		getEditorFrame().getCircuitView().invalidate();
		getEditorFrame().getCircuitView().repaint();
	}

	/**
	 * Called when the dialog is cancelled. Restores the state from before
	 * any generation was done in this dialog session.
	 */
	public void cancel()
	{
		if (initialSegments != null)
		{
			// every generate step made here taken back: undone, newest first, then dropped
			// from the redo list with those undone here before (undoing one puts it there,
			// on them). Only while each is the newest step: one made since in another
			// window is newer, and undoing past it would lose it
			while (!generated.isEmpty() && Undo.undoStep() == last(generated))
			{
				Undo.undo();
				undone.add(generated.remove(generated.size() - 1));
			}
			boolean kept = !generated.isEmpty();
			while (!undone.isEmpty() && Undo.redoStep() == last(undone))
			{
				Undo.popRedo();
				undone.remove(undone.size() - 1);
			}
			generated.clear();
			undone.clear();
			updateGenerateButtons();
			if (kept)
				// the pits added stay, as steps the editor's Undo takes back
				JOptionPane.showMessageDialog(this, "The pits added here stay: a change was made since in another window (Check's Fix folded sides, say),\n"
					+ "and taking them back would lose it. Use the editor's Undo to take them back.", "Cancel", JOptionPane.WARNING_MESSAGE);
			else
			{
				// restore to the exact initial state, with the same segments: the other undo
				// steps and the segment dialog refer to them
				getEditorFrame().getTrackData().getSegments().replaceAll(
					utils.undo.UndoPitGeneration.restoreSegments(initialInstances, initialSegments));
				getEditorFrame().getTrackData().getMainTrack().setPits(initialPits);
				getEditorFrame().documentIsModified = initialModified;
			}
			refreshView();
			initialSegments = null;
			initialInstances = null;
			initialPits = null;
		}
	}

	/**
	 * Fills the tabbed pane with the entry, pit and exit tabs the first time
	 * the Add Pits checkbox is selected. The tabs are built only once, so the
	 * values the user enters stay when the checkbox is cleared and selected
	 * again, or when a generation is undone.
	 */
	private void addTabs()
	{
		if (getTabbedPane().getTabCount() > 0)
			return;

		readPitInfos();
		tabbedPane.addTab(entryPitInfo.name, null, new PitPanel(entryPitInfo, false), null);
		tabbedPane.addTab(pitsPitInfo.name, null, new PitPanel(pitsPitInfo, true), null);
		tabbedPane.addTab(exitPitInfo.name, null, new PitPanel(exitPitInfo, false), null);
		refreshFromTrack();
		listenForTaperWidths();
	}

	/**
	 * Fills the generator tabs' settings: the generator's last settings when the
	 * track's pits or its project have them, otherwise what the pit segments
	 * have, or defaults (PitGenerator.defaultParts).
	 */
	private void readPitInfos()
	{
		Pits.Generator parts = generator().defaultParts();
		fromPart(parts.getEntry(), entryPitInfo);
		fromPart(parts.getPits(), pitsPitInfo);
		fromPart(parts.getExit(), exitPitInfo);
	}

	/**
	 * With variable-width borders: the widths the generator uses for the entry
	 * and the exit, for the pits typed in the dialog (PitGenerator.taperWidths)
	 *
	 * @return the entry's border start and end widths and side start and end
	 *         widths, then the exit's; NaN for those of a segment that isn't
	 *         found
	 */
	private double[] taperWidths()
	{
		return generator().taperWidths(getDouble(widthTextField.getText().trim()), dialogRight(), neighbors());
	}

	/**
	 * @return whether the pits are on the right with the side chosen in the
	 *         dialog: no side is right, as in the games
	 */
	private boolean dialogRight()
	{
		int index = getSideComboBox().getSelectedIndex();
		if (index < 0)
			return !PitGenerator.onLeft(getEditorFrame().getPits());
		return index == 0 || "right".equals(getSideComboBox().getSelectedItem());
	}

	/**
	 * @return the segment before the pit entry and the one after the pit exit,
	 *         for the pits in the dialog: using lengths, the segments where the
	 *         entry will start and the exit will end, as the pit segments are
	 *         only made on Apply; null for one that isn't found
	 */
	private Segment[] neighbors()
	{
		return generator().neighbors(getLengthsCheckBox().isSelected() ? typedLengths() : null, entryTextField.getText(),
			exitTextField.getText());
	}

	/**
	 * With variable-width borders: shows the widths the generator uses in the
	 * entry's and exit's width fields that are empty or still show the ones
	 * shown before, so they follow the pit segments, side and width typed
	 */
	private void refreshTaperWidths()
	{
		if (tabbedPane == null || tabbedPane.getTabCount() < 3)
			return;
		PitPanel entryPanel = (PitPanel) tabbedPane.getComponentAt(0);
		PitPanel exitPanel = (PitPanel) tabbedPane.getComponentAt(2);
		if (!entryPanel.variable)
			return;
		double[] widths = taperWidths();
		entryPanel.showTaperWidths(java.util.Arrays.copyOfRange(widths, 0, 4));
		exitPanel.showTaperWidths(java.util.Arrays.copyOfRange(widths, 4, 8));
	}

	/**
	 * Shows what the entry and exit go on from: the sides of the segments before
	 * the entry and after the exit
	 */
	private void refreshFromTrack()
	{
		refreshSideSurfaces();
		refreshTaperWidths();
	}

	/**
	 * @return the side surfaces of the segment before the entry and the one after
	 *         the exit, for the pits typed in the dialog, as the game reads them;
	 *         null for one that isn't found
	 */
	private String[] neighborSideSurfaces()
	{
		return generator().neighborSideSurfaces(pavedByDefault(), dialogRight(), neighbors());
	}

	/**
	 * Shows the side surfaces of the segments before the entry and after the
	 * exit in the entry's and exit's side surface, when nothing is chosen there
	 * or it still shows the one shown before, so the side goes on as it was
	 */
	private void refreshSideSurfaces()
	{
		if (tabbedPane == null || tabbedPane.getTabCount() < 3)
			return;
		String[] surfaces = neighborSideSurfaces();
		((PitPanel) tabbedPane.getComponentAt(0)).showSideSurface(surfaces[0]);
		((PitPanel) tabbedPane.getComponentAt(2)).showSideSurface(surfaces[1]);
		// the border has the dotted line when the entry and exit are paved by default
		String border = PitGenerator.defaultEntryBorderSurface(pavedByDefault());
		((PitPanel) tabbedPane.getComponentAt(0)).showBorderSurface(border);
		((PitPanel) tabbedPane.getComponentAt(2)).showBorderSurface(border);
	}

	/**
	 * @return whether the entry and exit get an asphalt side and a dotted line
	 *         border by default: using lengths, without variable-width borders
	 */
	private boolean pavedByDefault()
	{
		return getLengthsCheckBox().isSelected() && !getEditorFrame().getVariableBorderWidth();
	}

	/** Refreshes the entry's and exit's widths and side surfaces when what they come from changes */
	private void listenForTaperWidths()
	{
		javax.swing.event.DocumentListener listener = new javax.swing.event.DocumentListener()
		{
			public void insertUpdate(javax.swing.event.DocumentEvent e)
			{
				refreshFromTrack();
			}
			public void removeUpdate(javax.swing.event.DocumentEvent e)
			{
				refreshFromTrack();
			}
			public void changedUpdate(javax.swing.event.DocumentEvent e)
			{
				refreshFromTrack();
			}
		};
		entryTextField.getDocument().addDocumentListener(listener);
		exitTextField.getDocument().addDocumentListener(listener);
		widthTextField.getDocument().addDocumentListener(listener);
		getSideComboBox().addActionListener(new ActionListener()
		{
			public void actionPerformed(ActionEvent e)
			{
				refreshFromTrack();
			}
		});
	}

	/**
	 * @return a key of the pit side of the segments the generator changes, from
	 *         the one before the pit entry to the one after the pit exit
	 */
	private int pitSegmentsKey()
	{
		return generator().pitSegmentsKey();
	}

	private static void fromPart(Pits.GeneratorPart part, PitInfo info)
	{
		info.surface = part.getSurface();
		info.borderType = part.getBorderType();
		info.borderSurface = part.getBorderSurface();
		info.borderWidth = part.getBorderWidth();
		info.borderHeight = part.getBorderHeight();
		info.borderStartWidth = part.getBorderStartWidth();
		info.borderEndWidth = part.getBorderEndWidth();
		info.sideStartWidth = part.getSideStartWidth();
		info.sideEndWidth = part.getSideEndWidth();
	}

	/** The settings in a generator tab */
	private Pits.GeneratorPart toPart(PitPanel panel)
	{
		Pits.GeneratorPart part = new Pits.GeneratorPart();
		Object surface = panel.getSurfaceComboBox().getSelectedItem();
		part.setSurface(surface == null ? null : surface.toString());
		Object borderSurface = panel.getBorderSurfaceComboBox().getSelectedItem();
		part.setBorderSurface(borderSurface == null ? null : borderSurface.toString());
		part.setBorderWidth(getDouble(panel.getBorderWidthTextField().getText()));
		if (panel.isPitZone)
		{
			Object type = panel.getBorderTypeComboBox().getSelectedItem();
			part.setBorderType(type == null ? null : type.toString());
			part.setBorderHeight(getDouble(panel.getBorderHeightTextField().getText()));
		}
		else
		{
			// entry/exit: always "plan" with height 0 (driveable surface)
			part.setBorderType("plan");
			part.setBorderHeight(0);
			// only the widths typed: those shown from the track go on following it
			double[] typed = panel.typedTaperWidths();
			part.setBorderStartWidth(typed[0]);
			part.setBorderEndWidth(typed[1]);
			part.setSideStartWidth(typed[2]);
			part.setSideEndWidth(typed[3]);
		}
		return part;
	}

	/**
	 * The settings in a generator tab as they're shown, the entry's and exit's
	 * widths shown from the track too: what the pits are added with
	 */
	private Pits.GeneratorPart shownPart(PitPanel panel)
	{
		Pits.GeneratorPart part = toPart(panel);
		if (!panel.isPitZone)
		{
			part.setBorderStartWidth(getDouble(panel.getBorderStartWidthTextField().getText()));
			part.setBorderEndWidth(getDouble(panel.getBorderEndWidthTextField().getText()));
			part.setSideStartWidth(getDouble(panel.getSideStartWidthTextField().getText()));
			part.setSideEndWidth(getDouble(panel.getSideEndWidthTextField().getText()));
		}
		return part;
	}

	/** Keeps the generator tabs' settings with the track's pits */
	private void storeTabs()
	{
		if (tabbedPane == null || tabbedPane.getTabCount() < 3)
			return;
		getEditorFrame().getPits().setGenerator(new Pits.Generator(
			toPart((PitPanel) tabbedPane.getComponentAt(0)),
			toPart((PitPanel) tabbedPane.getComponentAt(1)),
			toPart((PitPanel) tabbedPane.getComponentAt(2))));
	}

	/** Shows the generator settings the track's pits have, or those of its pit segments */
	private void refillTabs()
	{
		if (tabbedPane == null || tabbedPane.getTabCount() < 3)
			return;
		readPitInfos();
		PitInfo[] infos = {entryPitInfo, pitsPitInfo, exitPitInfo};
		for (int i = 0; i < 3; i++)
			((PitPanel) tabbedPane.getComponentAt(i)).refill(infos[i]);
		refreshFromTrack();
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
			// room for the pits' five rows
			tabbedPane.setBounds(10, 442, 510, 180);
		}
		return tabbedPane;
	}

	private class PitPanel extends JPanel
	{
		private static final long serialVersionUID = 1L;

		private PitInfo				pitInfo					= null;
		private JLabel				surfaceLabel			= new JLabel();
		private SurfaceComboBox		surfaceComboBox			= null;
		private JLabel				borderTypeLabel			= new JLabel();
		private JComboBox<String>	borderTypeComboBox		= null;
		private JLabel				borderSurfaceLabel		= new JLabel();
		private SurfaceComboBox		borderSurfaceComboBox	= null;
		private JLabel				borderHeightLabel		= new JLabel();
		private JTextField			borderHeightTextField	= new JTextField();
		private JLabel				borderWidthLabel		= new JLabel();
		private JTextField			borderWidthTextField	= new JTextField();
		// entry and exit, with variable-width borders: empty is from the track
		private JLabel				borderEndWidthLabel		= new JLabel();
		private JLabel				sideStartWidthLabel		= new JLabel();
		private JLabel				sideEndWidthLabel		= new JLabel();
		private JTextField			borderStartWidthTextField	= hintTextField(() -> this.isEntry ? "track" : "pit lane");
		private JTextField			borderEndWidthTextField		= hintTextField(() -> this.isEntry ? "pit lane" : "track");
		private JTextField			sideStartWidthTextField		= hintTextField(() -> this.isEntry ? "track" : "0");
		private JTextField			sideEndWidthTextField		= hintTextField(() -> this.isEntry ? "0" : "track");

		private final boolean isPitZone;
		/** the entry tab, not the exit's */
		private boolean isEntry;
		/** entry or exit with variable-width borders: start and end widths in place of the border width */
		private final boolean variable;
		/** the widths from the track last shown in the start and end width fields */
		private String[] shownTaperWidths = new String[4];
		/** the side surface from the track last shown */
		private String shownSideSurface = null;
		/** the default border surface last shown */
		private String shownBorderSurface = null;

		/**
		 * @param pitInfo the pit zone info
		 * @param isPitZone true for the pits tab (border type and height are
		 *        editable), false for entry/exit tabs (border is always "plan"
		 *        with height 0 since the surface must be driveable)
		 */
		public PitPanel(PitInfo pitInfo, boolean isPitZone)
		{
			super();
			this.isPitZone = isPitZone;
			isEntry = pitInfo == entryPitInfo;
			variable = !isPitZone && getEditorFrame().getVariableBorderWidth();
			initialize(pitInfo);
		}

		/**
		 *
		 */
		private void initialize(PitInfo pitInfo)
		{
			setLayout(null);

			if (isPitZone)
			{
				int row = 0;
				addLabel(this, row, surfaceLabel, "Surface", 120);
				add(getSurfaceComboBox(), null);
				getSurfaceComboBox().setBounds(130, rowY(row++), 200, 23);
				addLabel(this, row, borderTypeLabel, "Border Type", 120);
				add(getBorderTypeComboBox(), null);
				getBorderTypeComboBox().setBounds(130, rowY(row++), 125, 23);
				addLabel(this, row, borderSurfaceLabel, "Border Surface", 120);
				add(getBorderSurfaceComboBox(), null);
				getBorderSurfaceComboBox().setBounds(130, rowY(row++), 200, 23);
				addLabel(this, row, borderHeightLabel, "Border Height", 120);
				addTextField(this, row++, borderHeightTextField, Double.NaN, 130, 125);
				addLabel(this, row, borderWidthLabel, "Border Width", 120);
				addTextField(this, row++, borderWidthTextField, Double.NaN, 130, 125);
			}
			else
			{
				// the border, then the side: the entry's and exit's surface is their side's
				int row = 0;
				addLabel(this, row, borderSurfaceLabel, "Border Surface", 120);
				add(getBorderSurfaceComboBox(), null);
				getBorderSurfaceComboBox().setBounds(130, rowY(row++), 200, 23);
				if (variable)
				{
					// start and end side by side
					addLabel(this, row, borderWidthLabel, "Border Start Width", 120);
					addTextField(this, row, borderStartWidthTextField, Double.NaN, 130, 80);
					addLabel(this, row, borderEndWidthLabel, "Border End Width", 230, 110);
					addTextField(this, row++, borderEndWidthTextField, Double.NaN, 345, 80);
				}
				else
				{
					addLabel(this, row, borderWidthLabel, "Border Width", 120);
					addTextField(this, row++, borderWidthTextField, Double.NaN, 130, 125);
				}
				addLabel(this, row, surfaceLabel, "Side Surface", 120);
				add(getSurfaceComboBox(), null);
				getSurfaceComboBox().setBounds(130, rowY(row++), 200, 23);
				if (variable)
				{
					addLabel(this, row, sideStartWidthLabel, "Side Start Width", 120);
					addTextField(this, row, sideStartWidthTextField, Double.NaN, 130, 80);
					addLabel(this, row, sideEndWidthLabel, "Side End Width", 230, 110);
					addTextField(this, row++, sideEndWidthTextField, Double.NaN, 345, 80);
					String track = isEntry ? "before the entry" : "after the exit";
					String lane = "Empty: the pit lane, 3 times the pit width";
					String trackBorder = "Empty: the border width " + track;
					String trackSide = "Empty: the side width " + track;
					borderStartWidthTextField.setToolTipText(isEntry ? trackBorder : lane);
					borderEndWidthTextField.setToolTipText(isEntry ? lane : trackBorder);
					sideStartWidthTextField.setToolTipText(isEntry ? trackSide : "Empty: 0");
					sideEndWidthTextField.setToolTipText(isEntry ? "Empty: 0" : trackSide);
				}
			}

			if (!isPitZone)
			{
				// entry/exit: always "plan" with height 0 (driveable surface)
				pitInfo.borderType = "plan";
				pitInfo.borderHeight = 0;
			}

			setPitInfo(pitInfo);
		}

		/** Shows other settings, after an undo or redo */
		private void refill(PitInfo pitInfo)
		{
			if (!isPitZone)
			{
				pitInfo.borderType = "plan";
				pitInfo.borderHeight = 0;
			}
			setPitInfo(pitInfo);
		}

		private void setPitInfo(PitInfo pitInfo)
		{
			this.pitInfo = pitInfo;

			surfaceComboBox.setSelectedItem(listed(surfaceComboBox, this.pitInfo.surface));

			if (isPitZone)
			{
				String borderType = this.pitInfo.borderType;
				if (borderType == null || borderType.isEmpty())
					borderType = "none";
				selectItem(borderTypeComboBox, borderType);
				borderTypeChanged(true);
			}
			else
			{
				// entry/exit: populate surface and width only
				borderSurfaceComboBox.setSelectedItem(listed(borderSurfaceComboBox, this.pitInfo.borderSurface));
				setTextField(borderWidthTextField, this.pitInfo.borderWidth);
				setTextField(borderStartWidthTextField, this.pitInfo.borderStartWidth);
				setTextField(borderEndWidthTextField, this.pitInfo.borderEndWidth);
				setTextField(sideStartWidthTextField, this.pitInfo.sideStartWidth);
				setTextField(sideEndWidthTextField, this.pitInfo.sideEndWidth);
			}
		}

		/**
		 * A surface to show in a list: itself when the list has it; when it doesn't
		 * (a track without the game's surfaces), one like it, not just the first of
		 * the list (a curb, say): for a pit box surface another of those, else the
		 * main track's.
		 *
		 * @param list the list
		 * @param surface the surface, or null
		 * @return the one to show: the surface when the list has none like it either
		 */
		private Object listed(SurfaceComboBox list, String surface)
		{
			javax.swing.DefaultComboBoxModel<String> model = (javax.swing.DefaultComboBoxModel<String>) list.getModel();
			if (surface == null || model.getIndexOf(surface) >= 0)
				return surface;
			if (surface.endsWith("-pits"))
				for (int i = 0; i < model.getSize(); i++)
					if (model.getElementAt(i).endsWith("-pits"))
						return model.getElementAt(i);
			String road = getEditorFrame().getTrackData().getMainTrack().getSurface();
			return road != null && model.getIndexOf(road) >= 0 ? road : surface;
		}

		/**
		 * This method initializes entrySurfaceComboBox
		 *
		 * @return javax.swing.JComboBox
		 */
		public SurfaceComboBox getSurfaceComboBox()
		{
			if (surfaceComboBox == null)
			{
				surfaceComboBox = new SurfaceComboBox(getEditorFrame(), sideSurfaceVector);
				surfaceComboBox.setBounds(130, 10, 200, 23);
			}
			return surfaceComboBox;
		}

		/**
		 * This method initializes borderTypeComboBox
		 *
		 * @return javax.swing.JComboBox
		 */
		public JComboBox<String> getBorderTypeComboBox()
		{
			if (borderTypeComboBox == null)
			{
				String[] types = { "none", "plan", "curb", "wall" };
				borderTypeComboBox = new JComboBox<String>(types);
				borderTypeComboBox.setBounds(130, 38, 125, 23);
				borderTypeComboBox.addActionListener(new ActionListener()
				{
					public void actionPerformed(ActionEvent e)
					{
						if (pitInfo != null)
							borderTypeChanged(false);
					}
				});
			}
			return borderTypeComboBox;
		}

		/**
		 * Enables the border fields for the border type chosen in the combo box.
		 * fromPitInfo fills them from the track; otherwise (the user picked a type) empty
		 * fields get the track's border, or the default pit border if it had none.
		 */
		private void borderTypeChanged(boolean fromPitInfo)
		{
			String type = (String) borderTypeComboBox.getSelectedItem();
			if (type == null || type.isEmpty() || type.equals("none"))
			{
				borderSurfaceComboBox.setEnabled(false);
				borderSurfaceComboBox.setSelectedIndex(-1);
				borderHeightTextField.setEnabled(false);
				setTextField(borderHeightTextField, Double.NaN);
				borderWidthTextField.setEnabled(false);
				setTextField(borderWidthTextField, Double.NaN);
			}
			else if (fromPitInfo)
			{
				borderSurfaceComboBox.setEnabled(true);
				borderSurfaceComboBox.setSelectedItem(pitInfo.borderSurface);
				borderHeightTextField.setEnabled(true);
				setTextField(borderHeightTextField, pitInfo.borderHeight);
				borderWidthTextField.setEnabled(true);
				setTextField(borderWidthTextField, pitInfo.borderWidth);
			}
			else
			{
				boolean hadBorder = pitInfo.borderType != null && !pitInfo.borderType.isEmpty() && !pitInfo.borderType.equals("none");
				borderSurfaceComboBox.setEnabled(true);
				if (borderSurfaceComboBox.getSelectedItem() == null)
					borderSurfaceComboBox.setSelectedItem(hadBorder && pitInfo.borderSurface != null ? pitInfo.borderSurface : SegmentSide.DEFAULT_PIT_PITS_BORDER_SURFACE);
				borderHeightTextField.setEnabled(true);
				if (borderHeightTextField.getText().trim().isEmpty())
					setTextField(borderHeightTextField, hadBorder && !Double.isNaN(pitInfo.borderHeight) ? pitInfo.borderHeight : SegmentSide.DEFAULT_PIT_PITS_BORDER_HEIGHT);
				borderWidthTextField.setEnabled(true);
				if (borderWidthTextField.getText().trim().isEmpty())
					setTextField(borderWidthTextField, hadBorder && !Double.isNaN(pitInfo.borderWidth) ? pitInfo.borderWidth : SegmentSide.DEFAULT_PIT_PITS_BORDER_WIDTH);
			}
		}

		/**
		 * This method initializes borderSurfaceComboBox
		 *
		 * @return javax.swing.JComboBox
		 */
		public JComboBox<String> getBorderSurfaceComboBox()
		{
			if (borderSurfaceComboBox == null)
			{
				borderSurfaceComboBox = new SurfaceComboBox(getEditorFrame(), sideSurfaceVector);
				borderSurfaceComboBox.setBounds(130, 65, 180, 23);
			}
			return borderSurfaceComboBox;
		}

		/**
		 * This method initializes borderSurfaceComboBox
		 *
		 * @return javax.swing.JComboBox
		 */
		public JTextField getBorderHeightTextField()
		{
			return borderHeightTextField;
		}

		/**
		 * This method initializes borderSurfaceComboBox
		 *
		 * @return javax.swing.JComboBox
		 */
		public JTextField getBorderWidthTextField()
		{
			return borderWidthTextField;
		}

		public JTextField getBorderStartWidthTextField()
		{
			return borderStartWidthTextField;
		}

		public JTextField getBorderEndWidthTextField()
		{
			return borderEndWidthTextField;
		}

		public JTextField getSideStartWidthTextField()
		{
			return sideStartWidthTextField;
		}

		public JTextField getSideEndWidthTextField()
		{
			return sideEndWidthTextField;
		}

		/**
		 * Shows the side surface of the track next to the entry or exit, when
		 * nothing is chosen or the one shown before is: one chosen is kept
		 */
		private void showSideSurface(String surface)
		{
			Object selected = surfaceComboBox.getSelectedItem();
			if (surface == null || selected != null && !selected.equals(shownSideSurface))
				return;
			if (((javax.swing.DefaultComboBoxModel<String>) surfaceComboBox.getModel()).getIndexOf(surface) < 0)
				surfaceComboBox.addItem(surface);
			surfaceComboBox.setSelectedItem(surface);
			shownSideSurface = surface;
		}

		/**
		 * Shows the default border surface, when nothing is chosen or a default
		 * is shown: one chosen is kept
		 */
		private void showBorderSurface(String surface)
		{
			Object selected = borderSurfaceComboBox.getSelectedItem();
			boolean isDefault = selected == null || selected.equals(shownBorderSurface)
				|| shownBorderSurface == null && selected.equals(SegmentSide.DEFAULT_PIT_ENTRY_BORDER_SURFACE);
			if (!isDefault)
				return;
			if (((javax.swing.DefaultComboBoxModel<String>) borderSurfaceComboBox.getModel()).getIndexOf(surface) < 0)
				borderSurfaceComboBox.addItem(surface);
			borderSurfaceComboBox.setSelectedItem(surface);
			shownBorderSurface = surface;
		}

		/**
		 * Shows widths from the track in the start and end width fields that are
		 * empty or still show the ones shown before: those typed are kept
		 */
		private void showTaperWidths(double[] widths)
		{
			JTextField[] fields = {borderStartWidthTextField, borderEndWidthTextField, sideStartWidthTextField, sideEndWidthTextField};
			for (int i = 0; i < fields.length; i++)
			{
				String text = fields[i].getText().trim();
				if (!text.isEmpty() && !text.equals(shownTaperWidths[i]))
					continue;
				setTextField(fields[i], widths[i]);
				shownTaperWidths[i] = fields[i].getText();
			}
		}

		/**
		 * @return the start and end widths typed, NaN for those empty or still
		 *         showing the width from the track
		 */
		private double[] typedTaperWidths()
		{
			JTextField[] fields = {borderStartWidthTextField, borderEndWidthTextField, sideStartWidthTextField, sideEndWidthTextField};
			double[] typed = new double[fields.length];
			for (int i = 0; i < fields.length; i++)
			{
				String text = fields[i].getText().trim();
				typed[i] = text.equals(shownTaperWidths[i]) ? Double.NaN : getDouble(text);
			}
			return typed;
		}

		/**
		 * @return what is wrong with the start and end widths typed, or null:
		 *         empty ones are from the track
		 */
		private String widthsProblem()
		{
			JTextField[] fields = {borderStartWidthTextField, borderEndWidthTextField, sideStartWidthTextField, sideEndWidthTextField};
			String[] names = {"border start width", "border end width", "side start width", "side end width"};
			for (int i = 0; i < fields.length; i++)
			{
				String text = fields[i].getText().trim();
				if (text.isEmpty())
					continue;
				double value = getDouble(text);
				if (Double.isNaN(value) || value < 0)
					return "the " + names[i] + " needs to be a number of at least 0, or empty for the track's";
			}
			return null;
		}
	}

	/**
	 * Before anything is applied: when pits are to be generated, each part (entry,
	 * pit, exit) with a border needs its border surface, height and width.
	 *
	 * @return what is missing, with its tab selected, or null
	 */
	public String generateProblem()
	{
		if (!getAddPitsCheckBox().isSelected() && !getLengthsCheckBox().isSelected() || tabbedPane == null
			|| tabbedPane.getTabCount() == 0)
			return null;

		for (int i = 0; i < tabbedPane.getTabCount(); i++)
		{
			PitPanel panel = (PitPanel) tabbedPane.getComponentAt(i);
			String problem = null;
			if (panel.getSurfaceComboBox().getItemCount() == 0)
				problem = "the track needs surfaces: tick Default Surfaces on the Surfaces tab, or add some there, then reopen the properties";
			// the entry's and exit's sides are the track's next to them when none is
			// chosen: from lengths, that is only known once the segments are placed
			else if (panel.getSurfaceComboBox().getSelectedItem() == null && panel.isPitZone)
				problem = "choose a surface";
			else if (panel.isPitZone)
			{
				String type = (String) panel.getBorderTypeComboBox().getSelectedItem();
				if (type != null && !type.equals("none"))
				{
					if (panel.getBorderSurfaceComboBox().getSelectedItem() == null)
						problem = "choose a border surface";
					else if (Double.isNaN(getDouble(panel.getBorderHeightTextField().getText())))
						problem = "the border needs a height";
					else if (Double.isNaN(getDouble(panel.getBorderWidthTextField().getText())))
						problem = "the border needs a width";
				}
			}
			else
			{
				// entry/exit: just need a border surface and width
				if (panel.getBorderSurfaceComboBox().getSelectedItem() == null)
					problem = "choose a border surface";
				else if (panel.variable)
					problem = panel.widthsProblem();
				else if (Double.isNaN(getDouble(panel.getBorderWidthTextField().getText())))
					problem = "the border needs a width";
			}
			if (problem != null)
			{
				tabbedPane.setSelectedIndex(i);
				return "Pit > " + tabbedPane.getTitleAt(i) + ": to add pits, " + problem + ".";
			}
		}
		return null;
	}

	private static boolean isKilometersPerHour(String units)
	{
		return units != null && (units.equalsIgnoreCase("kph") || units.equalsIgnoreCase("km/h"));
	}

	public void exit()
	{
		applyFields();

		// generation is done via the Generate button, not on OK
		// clear the initial state so cancel doesn't undo accepted changes
		initialSegments = null;
		initialInstances = null;
		initialPits = null;
		// nor take back the generations accepted (Apply keeps the dialog open:
		// the next generate starts again from here)
		generated.clear();
		undone.clear();
		updateGenerateButtons();
	}

	/**
	 * Copies the dialog's fields onto the track's pits.
	 */
	private void applyFields()
	{
		// TORCS doesn't support buildings, max pits or indicator
		boolean options = getEditorFrame().getGameType().hasPitOptions();
		// the item, not its position: a version 3 track has fewer choices
		int index = java.util.Arrays.asList(styleItems()).indexOf(getStyleComboBox().getSelectedItem());
		int style = getEditorFrame().getPits().getStyle();
		if (index >= 0)
		{
			if (index == 0)
			{
				if (style != Integer.MAX_VALUE)
				{
					getEditorFrame().getPits().setStyle(Integer.MAX_VALUE);
					getEditorFrame().documentIsModified = true;
				}
			}
			else if (style == Integer.MAX_VALUE || style != index - 1)
			{
				getEditorFrame().getPits().setStyle(index - 1);
				getEditorFrame().documentIsModified = true;
			}
		}

		MutableString stringResult = new MutableString();
		MutableDouble doubleResult = new MutableDouble();
		MutableInteger integerResult = new MutableInteger();

		// the first choice is no side
		String side = getSideComboBox().getSelectedIndex() <= 0 ? null : (String) getSideComboBox().getSelectedItem();
		if (isDifferent(side, getEditorFrame().getPits().getSide(), stringResult))
		{
			getEditorFrame().getPits().setSide(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(entryTextField.getText(),
			getEditorFrame().getPits().getEntry(), stringResult))
		{
			getEditorFrame().getPits().setEntry(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(startTextField.getText(),
			getEditorFrame().getPits().getStart(), stringResult))
		{
			getEditorFrame().getPits().setStart(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (options && isDifferent(startBuildingsTextField.getText(),
			getEditorFrame().getPits().getStartBuildings(), stringResult))
		{
			getEditorFrame().getPits().setStartBuildings(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (options && isDifferent(stopBuildingsTextField.getText(),
			getEditorFrame().getPits().getStopBuildings(), stringResult))
		{
			getEditorFrame().getPits().setStopBuildings(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (showMaxPitsAndIndicator() && isDifferent(numberText(maxPitsTextField),
			getEditorFrame().getPits().getMaxPits(), integerResult))
		{
			getEditorFrame().getPits().setMaxPits(integerResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(endTextField.getText(),
			getEditorFrame().getPits().getEnd(), stringResult))
		{
			getEditorFrame().getPits().setEnd(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(exitTextField.getText(),
			getEditorFrame().getPits().getExit(), stringResult))
		{
			getEditorFrame().getPits().setExit(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(numberText(widthTextField),
			getEditorFrame().getPits().getWidth(), doubleResult))
		{
			getEditorFrame().getPits().setWidth(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(numberText(lengthTextField),
			getEditorFrame().getPits().getLength(), doubleResult))
		{
			getEditorFrame().getPits().setLength(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		index = getIndicatorComboBox().getSelectedIndex();
		int indicator = getEditorFrame().getPits().getIndicator();
		if (showMaxPitsAndIndicator() && index >= 0)
		{
			int value = index == 0 ? Integer.MAX_VALUE : index == 3 ? otherIndicator : index;
			if (value != indicator)
			{
				getEditorFrame().getPits().setIndicator(value);
				getEditorFrame().documentIsModified = true;
			}
		}

		if (isDifferent(speedLimitTextField.getText(),
			getEditorFrame().getPits().getSpeedLimitValue(), doubleResult))
		{
			getEditorFrame().getPits().setSpeedLimitValue(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		index = getSpeedLimitUnitsComboBox().getSelectedIndex();
		String	units = getEditorFrame().getPits().getSpeedLimitUnits();
		String[] items = {null, "m", options ? "kph" : "km/h", "mph"};
		if (index == 0)
		{
			if (units != null)
			{
				getEditorFrame().getPits().setSpeedLimitUnits(null);
				getEditorFrame().documentIsModified = true;
			}
		}
		else if (index != -1 && !items[index].equalsIgnoreCase(units) &&
			!(index == 2 && isKilometersPerHour(units)))
		{
			getEditorFrame().getPits().setSpeedLimitUnits(items[index]);
			getEditorFrame().documentIsModified = true;
		}
	}

	/**
	 * Gives the pit segments a pit lane with the generator tabs' settings as they're
	 * shown (PitGenerator.addPits), and says what stopped it.
	 *
	 * @return whether it was done
	 */
	private boolean createPits()
	{
		PitGenerator.Problem problem = generator().addPits(new Pits.Generator(shownPart((PitPanel) tabbedPane.getComponentAt(0)),
			shownPart((PitPanel) tabbedPane.getComponentAt(1)), shownPart((PitPanel) tabbedPane.getComponentAt(2))));
		if (problem == null)
			return true;
		if (problem.text != null)
			JOptionPane.showMessageDialog(this, problem.wrapped ? "<html><body style='width: 400px'>" + problem.text + "</body></html>"
				: problem.text, problem.title, problem.warning ? JOptionPane.WARNING_MESSAGE : JOptionPane.ERROR_MESSAGE);
		return false;
	}
} //  @jve:decl-index=0:visual-constraint="10,10"
