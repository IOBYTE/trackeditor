/*
 *   TerrainProperties.java
 *   Created on 31 May 2022
 *
 *    The TerrainProperties.java is part of TrackEditor-0.7.0.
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

import java.awt.Component;
import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.Vector;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;
import gui.EditorFrame;
import utils.GameType;
import utils.Properties;
import utils.MutableDouble;
import utils.MutableInteger;
import utils.MutableString;
import utils.SurfaceComboBox;
import utils.circuit.Reliefs;
import utils.circuit.TerrainGeneration;

/**
 * @author Robert Reif
 *
 * TODO To change the template for this generated type comment go to Window -
 * Preferences - Java - Code Style - Code Templates
 */
public class TerrainProperties extends PropertyPanel
{
	private static final long serialVersionUID = 1L;

	private JLabel				trackStepLabel				= new JLabel();
	private JTextField			trackStepTextField			= hintTextField(() -> getEditorFrame().getGameType()
		== GameType.TORCS ? "5.0 (default)" : "10.0 (default)");
	private JLabel				borderMarginLabel			= new JLabel();
	private JTextField			borderMarginTextField		= hintTextField("100.0 (default)");
	private JLabel				borderStepLabel				= new JLabel();
	private JTextField			borderStepTextField			= hintTextField("10.0 (default)");
	private JLabel				borderHeightLabel			= new JLabel();
	private JTextField			borderHeightTextField		= hintTextField("0.0 (default)");
	private JLabel				orientationLabel			= new JLabel();
	private JComboBox<String>	orientationComboBox			= null;
	private JLabel				maximumAltitudeLabel		= new JLabel();
	private JTextField			maximumAltitudeTextField	= hintTextField("track's highest");
	private JLabel				minimumAltitudeLabel		= new JLabel();
	private JTextField			minimumAltitudeTextField	= hintTextField("track's lowest");
	private JLabel				groupSizeLabel				= new JLabel();
	private JTextField			groupSizeTextField			= hintTextField("100.0 (default)");
	private JLabel				elevationMapLabel			= new JLabel();
	private JTextField			elevationMapTextField		= hintTextField("none");
	private JLabel				reliefFileLabel				= new JLabel();
	private JTextField			reliefFileTextField			= hintTextField("none");
	private JLabel				reliefBorderLabel			= new JLabel();
	// a project setting, not the track's: trackgen -nb leaves out the start bridge
	private JCheckBox			startBridgeCheckBox			= new JCheckBox("Start Bridge");
	// a project setting, not the track's: trackgen -H for the stepped elevation map
	private static final int	DEFAULT_HEIGHT_STEPS		= 30;
	private static final String	HEIGHT_STEPS_TIP			= "Height bands in the stepped elevation map (-elv4.png) that the "
		+ "elevation map exports make (trackgen -H; empty = " + DEFAULT_HEIGHT_STEPS + "). Saved in the project, not the track.";
	private JLabel				heightStepsLabel			= new JLabel();
	private JTextField			heightStepsTextField		= hintTextField(DEFAULT_HEIGHT_STEPS + " (default)");
	private JComboBox<String>	reliefBorderComboBox		= null;
	private JLabel				surfaceLabel				= new JLabel();
	private SurfaceComboBox		surfaceComboBox				= null;
	private JLabel				randomSeedLabel				= new JLabel();
	private JTextField			randomSeedTextField			= hintTextField("1 (default)");
	private JLabel				useObjectMaterialsLabel		= new JLabel();
	private JComboBox<String>	useObjectMaterialsComboBox	= null;	
	private JLabel				tiledFileLabel				= new JLabel();
	private JTextField			tiledFileTextField			= hintTextField("none");	
	private JButton				defaultButton				= null;
	private JButton				deleteButton				= null;
	private JTabbedPane			tabbedPane					= null;
	private JButton				elevationMapButton			= null;
	/** makes the elevation map from the ground's real heights (see gui.ElevationMapDialog) */
	private JButton				generateElevationMapButton	= null;
	private JButton				reliefFileButton			= null;
	private JButton				tiledFileButton				= null;
	// TORCS
	private JLabel				terrainTransitionLabel		= new JLabel();
	private JTextField			terrainTransitionTextField	= hintTextField(() -> borderMargin() + " (border margin)");
	private JComboBox<String>	crossingModeComboBox		= null;
	private JTextField			socketGapTextField			= hintTextField(TerrainGeneration.DEFAULT_CROSSING_BRIDGE_SOCKET_GAP + " (default)");
	private JTextField			thicknessTextField			= hintTextField(TerrainGeneration.DEFAULT_CROSSING_BRIDGE_THICKNESS + " (default)");
	private SurfaceComboBox[]	bridgeSurfaceComboBoxes		= new SurfaceComboBox[TerrainGeneration.CROSSING_BRIDGE_SURFACE_KEYS.length];
	// accc
	private JTextField[]		accGroupDistanceTextFields	= new JTextField[TerrainGeneration.ACC_GROUP_DISTANCE_KEYS.length];
	private JTextField			accSplitDistanceTextField	= hintTextField(acccHint(TerrainGeneration.DEFAULT_ACC_SPLIT_DISTANCE));
	private JComboBox<String>	accExtendedStripsComboBox	= null;
	// CSR, experimental: how trackgen builds the road's surface
	private JComboBox<String>	roadLanesComboBox			= null;
	private JComboBox<String>	stepSpacingComboBox			= null;
	private JTextField			minStepTextField			= hintTextField("none (no minimum)");
	private JComboBox<String>	textureAlongComboBox		= null;


	private String[]			roadSurfaceItems			=
		{"asphalt-lines", "asphalt-l-left", "asphalt-l-right",
				"asphalt-l-both", "asphalt-pits", "asphalt", "dirt", "dirt-b", "asphalt2", "road1", "road1-pits",
				"road1-asphalt", "asphalt-road1", "b-road1", "b-road1-l2", "b-road1-l2p", "concrete", "concrete2",
				"concrete3", "b-asphalt", "b-asphalt-l1", "b-asphalt-l1p", "asphalt2-lines", "asphalt2-l-left",
				"asphalt2-l-right", "asphalt2-l-both", "grass", "grass3", "grass5", "grass6", "grass7", "gravel", "sand3",
				"sand", "curb-5cm-r", "curb-5cm-l", "curb-l", "tar-grass3-l", "tar-grass3-r", "tar-sand", "b-road1-grass6",
				"b-road1-grass6-l2", "b-road1-gravel-l2", "b-road1-sand3", "b-road1-sand3-l2", "b-asphalt-grass7",
				"b-asphalt-grass7-l1", "b-asphalt-grass6", "b-asphalt-grass6-l1", "b-asphalt-sand3", "b-asphalt-sand3-l1",
				"barrier", "barrier2", "barrier-turn", "barrier-grille", "wall", "wall2", "tire-wall"};
	private Vector<String>	roadSurfaceVector				= new Vector<String>(Arrays.asList(roadSurfaceItems));

	/**
	 *
	 */
	public TerrainProperties(EditorFrame editorFrame)
	{
		super(editorFrame);
		initialize();
	}

	/**
	 * This method initializes this
	 *
	 * @return void
	 */
	private void initialize()
	{
		addDefaultSurfaces(roadSurfaceVector);
		// no surface: trackgen's default, first
		roadSurfaceVector.add(0, "none (grass)");

		setLayout(null);
		setBorder(javax.swing.BorderFactory.createEtchedBorder(javax.swing.border.EtchedBorder.LOWERED));

		addLabel(this, 0, trackStepLabel, "Track Step", 120);
		addLabel(this, 1, borderMarginLabel, "Border Margin", 120);
		addLabel(this, 2, borderStepLabel, "Border Step", 120);
		addLabel(this, 3, borderHeightLabel, "Border Height", 120);
		addLabel(this, 4, orientationLabel, "Orientation", 120);
		addLabel(this, 5, maximumAltitudeLabel, "Maximum Altitude", 120);
		addLabel(this, 6, minimumAltitudeLabel, "Minimum Altitude", 120);
		addLabel(this, 7, groupSizeLabel, "Group Size", 120);
		addLabel(this, 8, elevationMapLabel, "Elevation Map", 120);
		addLabel(this, 9, reliefFileLabel, "Relief File", 120);
		addLabel(this, 10, reliefBorderLabel, "Relief Border", 120);
		addLabel(this, 11, surfaceLabel, "Surface", 120);
		addLabel(this, 12, randomSeedLabel, "Random Seed", 120);
		// TORCS trackgen doesn't read "use object materials", but has a terrain
		// transition (in that row)
		boolean speedDreams = getEditorFrame().getGameType().hasSpeedDreamsTrackgenKeys();
		if (speedDreams)
			addLabel(this, 13, useObjectMaterialsLabel, "Use Object Materials", 120);
		if (getEditorFrame().getGameType().hasTorcsTrackgenKeys())
		{
			addLabel(this, 13, terrainTransitionLabel, "Terrain Transition", 120);
			addTextField(this, 13, terrainTransitionTextField, getEditorFrame().getTerrainGeneration().getTerrainTransition(), 140, 125);
			terrainTransitionTextField.setToolTipText("Distance from the track over which the terrain grid widens to the border step (empty = border margin; 0 or less = off)");
			showFileText(terrainTransitionTextField, null, "Graphic/Terrain Generation/terrain transition");
			// its hint is the border margin
			borderMarginTextField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener()
			{
				public void insertUpdate(javax.swing.event.DocumentEvent e)
				{
					terrainTransitionTextField.repaint();
				}

				public void removeUpdate(javax.swing.event.DocumentEvent e)
				{
					terrainTransitionTextField.repaint();
				}

				public void changedUpdate(javax.swing.event.DocumentEvent e)
				{
					terrainTransitionTextField.repaint();
				}
			});
		}

		addTextField(this, 0, trackStepTextField, getEditorFrame().getTerrainGeneration().getTrackStep(), 140, 125);
		showFileText(trackStepTextField, null, "Graphic/Terrain Generation/track step");
		addTextField(this, 1, borderMarginTextField, getEditorFrame().getTerrainGeneration().getBorderMargin(), 140, 125);
		showFileText(borderMarginTextField, null, "Graphic/Terrain Generation/border margin");
		addTextField(this, 2, borderStepTextField, getEditorFrame().getTerrainGeneration().getBorderStep(), 140, 125);
		showFileText(borderStepTextField, null, "Graphic/Terrain Generation/border step");
		addTextField(this, 3, borderHeightTextField, getEditorFrame().getTerrainGeneration().getBorderHeight(), 140, 125);
		showFileText(borderHeightTextField, null, "Graphic/Terrain Generation/border height");

		this.add(getOrientationComboBox(), null);

		addTextField(this, 5, maximumAltitudeTextField, getEditorFrame().getTerrainGeneration().getMaximumAltitude(), 140, 125);
		showFileText(maximumAltitudeTextField, null, "Graphic/Terrain Generation/maximum altitude");
		addTextField(this, 6, minimumAltitudeTextField, getEditorFrame().getTerrainGeneration().getMinimumAltitude(), 140, 125);
		showFileText(minimumAltitudeTextField, null, "Graphic/Terrain Generation/minimum altitude");
		addTextField(this, 7, groupSizeTextField, getEditorFrame().getTerrainGeneration().getGroupSize(), 140, 125);
		showFileText(groupSizeTextField, null, "Graphic/Terrain Generation/group size");
		// narrower than the relief file's, for Browse and Generate after it
		addTextField(this, 8, elevationMapTextField, getEditorFrame().getTerrainGeneration().getElevationMap(), 140, 210);
		addTextField(this, 9, reliefFileTextField, getEditorFrame().getTerrainGeneration().getReliefFile(), 140, 295);
		// files that aren't found are shown in red, where Check looks for them
		String trackFolder = Properties.getInstance().getPath();
		showFileFound(elevationMapTextField, "in the track's folder", trackFolder);
		// like trackgen, only in the track's folder
		showFileFound(reliefFileTextField, "in the track's folder", trackFolder);
		addTextField(this, 12, randomSeedTextField, getEditorFrame().getTerrainGeneration().getRandomSeed(), 140, 125);
		showFileText(randomSeedTextField, null, "Graphic/Terrain Generation/random seed");

		this.add(getSurfaceComboBox(), null);
		this.add(getDefaultButton(), null);
		this.add(getDeleteButton(), null);
		this.add(getTabbedPane(), null);
		this.add(getElevationMapButton(), null);
		this.add(getGenerateElevationMapButton(), null);
		this.add(getReliefFileButton(), null);
		this.add(getReliefBorderComboBox(), null);
		if (getEditorFrame().getGameType().hasNoBridgeTrackgen())
		{
			startBridgeCheckBox.setSelected(Properties.getInstance().isStartBridge());
			startBridgeCheckBox.setToolTipText("Whether trackgen makes the bridge over the start line (off: trackgen -nb). "
				+ "Saved in the project, not the track.");
			startBridgeCheckBox.setBounds(290, 280, 150, 23);
			this.add(startBridgeCheckBox, null);
		}
		// for the exports with a stepped elevation map: all the games' trackgen have -H
		addLabel(this, 5, heightStepsLabel, "Height Steps", 290, 100);
		addTextField(this, 5, heightStepsTextField, Properties.getInstance().getElevationHeightSteps() > 0
			? Integer.toString(Properties.getInstance().getElevationHeightSteps()) : "", 395, 125);
		heightStepsLabel.setToolTipText(HEIGHT_STEPS_TIP);
		heightStepsTextField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener()
		{
			public void insertUpdate(javax.swing.event.DocumentEvent e)
			{
				showHeightSteps();
			}

			public void removeUpdate(javax.swing.event.DocumentEvent e)
			{
				showHeightSteps();
			}

			public void changedUpdate(javax.swing.event.DocumentEvent e)
			{
				showHeightSteps();
			}
		});
		showHeightSteps();
		if (speedDreams)
			this.add(getUseObjectMaterialsComboBox(), null);
		// only Speed Dreams trackgen reads the tiled file
		if (getEditorFrame().getGameType().hasTiledFile())
		{
			addLabel(this, 14, tiledFileLabel, "Tiled File", 120);
			addTextField(this, 14, tiledFileTextField, getEditorFrame().getTerrainGeneration().getTiledFile(), 140, 295);
			showFileFound(tiledFileTextField, "in the track's folder", Properties.getInstance().getPath());
			this.add(getTiledFileButton(), null);
		}
		selectItem(getReliefBorderComboBox(), getEditorFrame().getTerrainGeneration().getReliefBorder());
		selectItem(getUseObjectMaterialsComboBox(), getEditorFrame().getTerrainGeneration().getUseObjectMaterials());
	}

	/** @return the border margin typed, or trackgen's when there's none */
	private String borderMargin()
	{
		String text = numberText(borderMarginTextField).trim();
		return text.isEmpty() ? "100.0" : text;
	}

	/** @return the height steps typed, 0 when empty (the default), -1 when it isn't a whole number of 1 or more */
	private int heightSteps()
	{
		String text = heightStepsTextField.getText().trim();
		if (text.isEmpty())
			return 0;
		try
		{
			int steps = Integer.parseInt(text);
			return steps >= 1 ? steps : -1;
		}
		catch (NumberFormatException e)
		{
			return -1;
		}
	}

	/** Shows height steps that aren't a whole number of 1 or more in red */
	private void showHeightSteps()
	{
		boolean bad = heightSteps() < 0;
		heightStepsTextField.setForeground(bad ? java.awt.Color.RED : javax.swing.UIManager.getColor("TextField.foreground"));
		heightStepsTextField.setToolTipText(bad ? "Height steps \"" + heightStepsTextField.getText().trim()
			+ "\" must be a whole number, 1 or higher. It won't be saved." : HEIGHT_STEPS_TIP);
	}

	/**
	 * This method initializes orientationComboBox
	 *
	 * @return javax.swing.JComboBox
	 */
	private JComboBox<String> getOrientationComboBox()
	{
		if (orientationComboBox == null)
		{
			String[] items =
				{"none (ignored)", "clockwise", "counter-clockwise"};
			orientationComboBox = new JComboBox<String>(items);
			orientationComboBox.setBounds(140, 118, 125, 23);
			// no trackgen reads it
			selectItem(orientationComboBox, getEditorFrame().getTerrainGeneration().getOrientation());
		}
		return orientationComboBox;
	}

	/**
	 * This method initializes surfaceComboBox
	 *
	 * @return javax.swing.JComboBox
	 */
	private SurfaceComboBox getSurfaceComboBox()
	{
		if (surfaceComboBox == null)
		{
			String surface = getEditorFrame().getTerrainGeneration().getSurface();
			addSurface(roadSurfaceVector, surface);
			surfaceComboBox = new SurfaceComboBox(getEditorFrame(), roadSurfaceVector);
			surfaceComboBox.setBounds(140, 307, 200, 23);
			selectItem(surfaceComboBox, surface);
		}
		return surfaceComboBox;
	}

	/**
	 * This method initializes reliefBorderComboBox
	 *
	 * @return javax.swing.JComboBox
	 */
	private JComboBox<String> getReliefBorderComboBox()
	{
		if (reliefBorderComboBox == null)
		{
			// TORCS trackgen doesn't read it
			String none = getEditorFrame().getGameType() == GameType.TORCS ? "none (ignored)" : "none (no)";
			String[] items = {none, "yes", "no"};
			reliefBorderComboBox = new JComboBox<String>(items);
			reliefBorderComboBox.setBounds(140, 280, 125, 23);
		}
		return reliefBorderComboBox;
	}

	/**
	 * This method initializes useObjectMaterialsComboBox
	 *
	 * @return javax.swing.JComboBox
	 */
	private JComboBox<String> getUseObjectMaterialsComboBox()
	{
		if (useObjectMaterialsComboBox == null)
		{
			String[] items = {"none (no)", "yes", "no"};
			useObjectMaterialsComboBox = new JComboBox<String>(items);
			useObjectMaterialsComboBox.setBounds(140, 361, 125, 23);
		}
		return useObjectMaterialsComboBox;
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

	private void addSurface(Vector<String> surfaceVector, String surface)
	{
		// add this surface if it's not found in default list
		if (surface != null)
		{
			boolean found = false;
			for (int i = 0; i < surfaceVector.size(); i++)
			{
				if (surfaceVector.elementAt(i).equals(surface))
				{
					found = true;
					break;
				}
			}
			if (!found)
			{
				surfaceVector.add(surface);
				// the "none" choice stays first
				int first = !surfaceVector.isEmpty() && isNone(surfaceVector.get(0)) ? 1 : 0;
				Collections.sort(surfaceVector.subList(first, surfaceVector.size()));
			}
		}
	}

	/**
	 * This method initializes elevationMapButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getElevationMapButton()
	{
		if (elevationMapButton == null)
		{
			elevationMapButton = new JButton();
			elevationMapButton.setBounds(355, 225, 80, 25);
			elevationMapButton.setText("Browse");
			elevationMapButton.addActionListener(new java.awt.event.ActionListener()
			{
				public void actionPerformed(java.awt.event.ActionEvent e)
				{
					elevationMapFile();
				}
			});
		}
		return elevationMapButton;
	}

	/**
	 * @return the button that makes the elevation map from the ground's real heights
	 */
	private JButton getGenerateElevationMapButton()
	{
		if (generateElevationMapButton == null)
		{
			generateElevationMapButton = new JButton();
			generateElevationMapButton.setBounds(440, 225, 80, 25);
			generateElevationMapButton.setText("Generate");
			generateElevationMapButton.setToolTipText("Make the elevation map from the ground's real heights, where the Georeference puts the track");
			generateElevationMapButton.addActionListener(e -> generateElevationMap());
		}
		return generateElevationMapButton;
	}

	/**
	 * Makes the elevation map from the ground's real heights, over the track and the
	 * border margin shown here (trackgen's default when empty), and shows its file,
	 * minimum and maximum altitude here, kept with OK as when they're typed.
	 */
	protected void generateElevationMap()
	{
		double margin = getDouble(numberText(borderMarginTextField));
		if (Double.isNaN(margin))
			margin = TerrainGeneration.DEFAULT_BORDER_MARGIN;
		new gui.ElevationMapDialog(SwingUtilities.getWindowAncestor(this), getEditorFrame(), margin, (fileName, minimum, maximum, buildingLines) -> {
			elevationMapTextField.setText(fileName);
			// the map's file is saved already, so the lines along its buildings are kept
			// now too (they aren't on the Relief tab, so OK there doesn't replace them)
			if (!buildingLines.isEmpty() || !getEditorFrame().getReliefs().getBuildingReliefs().isEmpty())
			{
				getEditorFrame().getReliefs().setBuildingReliefs(buildingLines);
				getEditorFrame().documentIsModified = true;
			}
			setTextField(minimumAltitudeTextField, minimum);
			setTextField(maximumAltitudeTextField, maximum);
		}).setVisible(true);
	}

	/**
	 * This method initializes reliefFileButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getReliefFileButton()
	{
		if (reliefFileButton == null)
		{
			reliefFileButton = new JButton();
			reliefFileButton.setBounds(440, 252, 80, 25);
			reliefFileButton.setText("Browse");
			reliefFileButton.addActionListener(new java.awt.event.ActionListener()
			{
				public void actionPerformed(java.awt.event.ActionEvent e)
				{
					reliefFile();
				}
			});
		}
		return reliefFileButton;
	}

	protected void elevationMapFile()
	{
		Boolean old = UIManager.getBoolean("FileChooser.readOnly");  
		UIManager.put("FileChooser.readOnly", Boolean.TRUE);  
		JFileChooser fc = new JFileChooser();
		fc.setSelectedFiles(null);
		fc.setSelectedFile(null);
		fc.rescanCurrentDirectory();
		fc.setApproveButtonMnemonic(0);
		fc.setDialogTitle("Elevation map image file selection");
		fc.setFileHidingEnabled(false);
		fc.setVisible(true);
		fc.setAcceptAllFileFilterUsed(false);
		FileNameExtensionFilter filter = new FileNameExtensionFilter("PNG images", "png");
		fc.addChoosableFileFilter(filter);
		fc.setCurrentDirectory(new File(Properties.getInstance().getPath()));
		int result = fc.showOpenDialog(this);
		UIManager.put("FileChooser.readOnly", old);
		if (result == JFileChooser.APPROVE_OPTION)
		{
			// as the track names its files: from where the game looks for it (see chosenFileName)
			String fileName = chosenFileName(fc.getSelectedFile(), "elevation maps", false, null, Properties.getInstance().getPath());
			if (fileName == null)
				return;
			elevationMapTextField.setText(fileName);
		}
	}

	/**
	 * @param reliefs the reliefs of a file chosen with Browse, or null for the track's
	 */
	private ReliefProperties newReliefProperties(Reliefs reliefs)
	{
		ReliefProperties properties = reliefs == null ? new ReliefProperties(getEditorFrame())
			: new ReliefProperties(getEditorFrame(), reliefs);
		properties.setReliefAdded(new Runnable()
		{
			public void run()
			{
				reliefAdded();
			}
		});
		properties.setAllReliefsDeleted(new Runnable()
		{
			public void run()
			{
				allReliefsDeleted();
			}
		});
		return properties;
	}

	// the relief file name Delete Relief cleared, for Add Relief to put back
	private String clearedReliefFile = null;

	/**
	 * With every relief deleted the track no longer needs a relief file: the
	 * field is cleared, which OK makes the track's. The file itself is left as it is.
	 */
	private void allReliefsDeleted()
	{
		String fileName = reliefFileTextField.getText().trim();
		if (!fileName.isEmpty())
		{
			clearedReliefFile = fileName;
			reliefFileTextField.setText(null);
		}
	}

	/**
	 * A relief added on the Reliefs tab needs a file to be saved to: with no
	 * relief file the field gets back the name Delete Relief cleared, or else
	 * &lt;track folder&gt;-relief.ac, which OK makes the track's relief file.
	 */
	private void reliefAdded()
	{
		if (reliefFileTextField.getText().trim().isEmpty())
		{
			String fileName = clearedReliefFile != null ? clearedReliefFile : Reliefs.newFileName();
			if (fileName != null)
				reliefFileTextField.setText(fileName);
		}
	}

	protected void reliefFile()
	{
		Boolean old = UIManager.getBoolean("FileChooser.readOnly");  
		UIManager.put("FileChooser.readOnly", Boolean.TRUE);  
		JFileChooser fc = new JFileChooser();
		fc.setSelectedFiles(null);
		fc.setSelectedFile(null);
		fc.rescanCurrentDirectory();
		fc.setApproveButtonMnemonic(0);
		fc.setDialogTitle("Relief file selection");
		fc.setFileHidingEnabled(false);
		fc.setVisible(true);
		fc.setAcceptAllFileFilterUsed(false);
		FileNameExtensionFilter filter = new FileNameExtensionFilter("AC", "ac");
		fc.addChoosableFileFilter(filter);
		fc.setCurrentDirectory(new File(Properties.getInstance().getPath()));
		int result = fc.showOpenDialog(this);
		UIManager.put("FileChooser.readOnly", old);
		if (result == JFileChooser.APPROVE_OPTION)
		{
			// as the track names its files: from where the game looks for it (see chosenFileName)
			String fileName = chosenFileName(fc.getSelectedFile(), "relief files", false, null, Properties.getInstance().getPath());
			if (fileName == null)
				return;
			reliefFileTextField.setText(fileName);

			Reliefs reliefs = new Reliefs();

			try
			{
				reliefs.setFileName(fileName);
				// replace the Reliefs tab in its place, which depends on the game
				int reliefTab = tabbedPane.indexOfTab("Reliefs");
				tabbedPane.remove(reliefTab);
				tabbedPane.insertTab("Reliefs", null, newReliefProperties(reliefs), null, reliefTab);
				tabbedPane.setSelectedIndex(reliefTab);
			}
			catch (Exception e)
			{
				JOptionPane.showMessageDialog(getEditorFrame(), Reliefs.problem(fileName, e), "Relief File", JOptionPane.ERROR_MESSAGE);
			}
		}
	}

	/**
	 * This method initializes tiledFileButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getTiledFileButton()
	{
		if (tiledFileButton == null)
		{
			tiledFileButton = new JButton();
			tiledFileButton.setBounds(440, 387, 80, 25);
			tiledFileButton.setText("Browse");
			tiledFileButton.addActionListener(new java.awt.event.ActionListener()
			{
				public void actionPerformed(java.awt.event.ActionEvent e)
				{
					tiledFile();
				}
			});
		}
		return tiledFileButton;
	}

	protected void tiledFile()
	{
		Boolean old = UIManager.getBoolean("FileChooser.readOnly");  
		UIManager.put("FileChooser.readOnly", Boolean.TRUE);  
		JFileChooser fc = new JFileChooser();
		fc.setSelectedFiles(null);
		fc.setSelectedFile(null);
		fc.rescanCurrentDirectory();
		fc.setApproveButtonMnemonic(0);
		fc.setDialogTitle("Tiled file selection");
		fc.setFileHidingEnabled(false);
		fc.setVisible(true);
		fc.setAcceptAllFileFilterUsed(false);
		FileNameExtensionFilter filter = new FileNameExtensionFilter("JPG images", "jpg");
		fc.addChoosableFileFilter(filter);
		fc.setCurrentDirectory(new File(Properties.getInstance().getPath()));
		int result = fc.showOpenDialog(this);
		UIManager.put("FileChooser.readOnly", old);
		if (result == JFileChooser.APPROVE_OPTION)
		{
			// as the track names its files: from where the game looks for it (see chosenFileName)
			String fileName = chosenFileName(fc.getSelectedFile(), "tiled files", false, null, Properties.getInstance().getPath());
			if (fileName == null)
				return;
			tiledFileTextField.setText(fileName);
		}
	}	
	
	/**
	 * This method initializes defaultButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getDefaultButton()
	{
		if (defaultButton == null)
		{
			defaultButton = new JButton();
			defaultButton.setBounds(300, 15, 80, 25);
			defaultButton.setText("Default");
			defaultButton.addActionListener(new java.awt.event.ActionListener()
			{
				public void actionPerformed(java.awt.event.ActionEvent e)
				{
					setTextField(trackStepTextField, TerrainGeneration.DEFAULT_TRACK_STEP);
					setTextField(borderMarginTextField, TerrainGeneration.DEFAULT_BORDER_MARGIN);
					setTextField(borderStepTextField, TerrainGeneration.DEFAULT_BORDER_STEP);
					setTextField(borderHeightTextField, TerrainGeneration.DEFAULT_BORDER_HEIGHT);
					selectItem(orientationComboBox, TerrainGeneration.DEFAULT_ORIENTATION);
					setTextField(maximumAltitudeTextField, TerrainGeneration.DEFAULT_MAXIMUM_ALTITUDE);
					setTextField(minimumAltitudeTextField, TerrainGeneration.DEFAULT_MINIMUM_ALTITUDE);
					setTextField(groupSizeTextField, TerrainGeneration.DEFAULT_GROUP_SIZE);
					setTextField(elevationMapTextField, TerrainGeneration.DEFAULT_ELEVATION_MAP);
					setTextField(reliefFileTextField, TerrainGeneration.DEFAULT_RELIEF_FILE);
					selectItem(surfaceComboBox, TerrainGeneration.DEFAULT_SURFACE);
					setTextField(randomSeedTextField, TerrainGeneration.DEFAULT_RANDOM_SEED);
					selectItem(reliefBorderComboBox, TerrainGeneration.DEFAULT_RELIEF_BORDER);
					selectItem(useObjectMaterialsComboBox, TerrainGeneration.DEFAULT_USE_OBJECT_MATERIALS);
					startBridgeCheckBox.setSelected(true);
					heightStepsTextField.setText("");
				}
			});
		}
		return defaultButton;
	}

	/**
	 * This method initializes deleteButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getDeleteButton()
	{
		if (deleteButton == null)
		{
			deleteButton = new JButton();
			deleteButton.setBounds(300, 50, 80, 25);
			deleteButton.setText("Delete");
			deleteButton.addActionListener(new java.awt.event.ActionListener()
			{
				public void actionPerformed(java.awt.event.ActionEvent e)
				{
					trackStepTextField.setText(null);
					borderMarginTextField.setText(null);
					borderStepTextField.setText(null);
					borderHeightTextField.setText(null);
					selectItem(orientationComboBox, null);
					maximumAltitudeTextField.setText(null);
					minimumAltitudeTextField.setText(null);
					groupSizeTextField.setText(null);
					elevationMapTextField.setText(null);
					reliefFileTextField.setText(null);
					selectItem(surfaceComboBox, null);
					randomSeedTextField.setText(null);
					selectItem(reliefBorderComboBox, null);
					selectItem(useObjectMaterialsComboBox, null);
					startBridgeCheckBox.setSelected(true);
					heightStepsTextField.setText("");
				}
			});
		}
		return deleteButton;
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
			tabbedPane.setBounds(10, 420, 510, 395);

			// only Speed Dreams trackgen places individual graphic objects
			if (getEditorFrame().hasGraphicObjects())
				tabbedPane.addTab("Objects", null, new GraphicObjectProperties(getEditorFrame()));
			tabbedPane.addTab("Object Maps", null, new ObjectMapProperties(getEditorFrame()));
			tabbedPane.addTab("Reliefs", null, newReliefProperties(null));
			// last, so the other tabs keep their places
			if (getEditorFrame().getGameType().hasTorcsTrackgenKeys())
				tabbedPane.addTab("Bridges", null, getBridgesPanel());
			tabbedPane.addTab("ACC", null, getAccPanel());
			// CSR only, experimental
			if (getEditorFrame().getCarsSportsRacing())
				tabbedPane.addTab("Road Surface", null, getRoadSurfacePanel());
			SwingUtilities.invokeLater( new Runnable()
			{
				public void run()
				{
					// by title, as the tabs depend on the game
					int lastTab = tabbedPane.indexOfTab(getEditorFrame().getProject().getPropertiesEditorTerrainTab());
					if (lastTab != -1)
					{
						tabbedPane.setSelectedIndex(lastTab);
					}
				}
			});
		}
		return tabbedPane;
	}

	/**
	 *
	 */
	/**
	 * @return the TORCS settings for the bridges trackgen makes where the track crosses itself
	 */
	private javax.swing.JPanel getBridgesPanel()
	{
		javax.swing.JPanel panel = new javax.swing.JPanel();
		panel.setLayout(null);
		TerrainGeneration terrain = getEditorFrame().getTerrainGeneration();

		addLabel(panel, 0, new JLabel(), "Crossing Mode", 120);
		String[] items = {"none", "auto"};
		crossingModeComboBox = new JComboBox<String>(items);
		crossingModeComboBox.setBounds(140, 10, 125, 23);
		String crossingMode = getEditorFrame().getTerrainGeneration().getCrossingMode();
		if (crossingMode == null || crossingMode.isEmpty())
			crossingMode = "none";
		selectItem(crossingModeComboBox, crossingMode);
		panel.add(crossingModeComboBox);
		addLabel(panel, 1, new JLabel(), "Socket Gap", 120);
		addTextField(panel, 1, socketGapTextField, terrain.getCrossingBridgeSocketGap(), 140, 125);
		socketGapTextField.setToolTipText("Clearance beside the lower track, to the bridge's support walls (empty = "
			+ TerrainGeneration.DEFAULT_CROSSING_BRIDGE_SOCKET_GAP + " m)");
		showFileText(socketGapTextField, null, "Graphic/Terrain Generation/crossing bridge socket gap");
		addLabel(panel, 2, new JLabel(), "Thickness", 120);
		addTextField(panel, 2, thicknessTextField, terrain.getCrossingBridgeThickness(), 140, 125);
		thicknessTextField.setToolTipText("Minimum thickness under the upper track (empty = "
			+ TerrainGeneration.DEFAULT_CROSSING_BRIDGE_THICKNESS + " m)");
		showFileText(thicknessTextField, null, "Graphic/Terrain Generation/crossing bridge thickness");

		for (int i = 0; i < bridgeSurfaceComboBoxes.length; i++)
		{
			String surface = terrain.getCrossingBridgeSurface(i);
			Vector<String> surfaces = new Vector<String>(roadSurfaceVector);
			// not the terrain's "none"
			surfaces.remove(0);
			addSurface(surfaces, surface);
			surfaces.add(0, "none (" + TerrainGeneration.DEFAULT_CROSSING_BRIDGE_SURFACES[i] + ")");
			addLabel(panel, 3 + i, new JLabel(), TerrainGeneration.CROSSING_BRIDGE_SURFACE_NAMES[i] + " Surface", 120);
			bridgeSurfaceComboBoxes[i] = new SurfaceComboBox(getEditorFrame(), surfaces);
			bridgeSurfaceComboBoxes[i].setBounds(140, 10 + (3 + i) * 27, 200, 23);
			selectItem(bridgeSurfaceComboBoxes[i], surface);
			bridgeSurfaceComboBoxes[i].setToolTipText("none = " + TerrainGeneration.DEFAULT_CROSSING_BRIDGE_SURFACES[i]);
			panel.add(bridgeSurfaceComboBoxes[i]);
		}

		return panel;
	}

	/**
	 * @return what accc needs to make a .acc track from trackgen's .ac files (kept in
	 *         the track for every game: no game or trackgen reads them)
	 */
	/** @return a field's hint for accc's default distance: "300 (default)" */
	private static String acccHint(double meters)
	{
		return (meters == Math.rint(meters) ? String.valueOf((long) meters) : String.valueOf(meters)) + " (default)";
	}

	private javax.swing.JPanel getAccPanel()
	{
		javax.swing.JPanel panel = new javax.swing.JPanel();
		panel.setLayout(null);
		TerrainGeneration terrain = getEditorFrame().getTerrainGeneration();

		String[] names = {"Group 1 Distance", "Group 2 Distance", "Group 3 Distance"};
		String[] tips = {"accc -d1: objects closer than this go in group 1 (default 300 m)",
			"accc -d2: objects closer than this go in group 2 (default 500 m)",
			"accc -d3: objects closer than this go in group 3; the largest of the three, as farther ones are left out (default 1000 m)"};
		for (int i = 0; i < accGroupDistanceTextFields.length; i++)
		{
			accGroupDistanceTextFields[i] = hintTextField(acccHint(TerrainGeneration.DEFAULT_ACC_GROUP_DISTANCES[i]));
			addLabel(panel, i, new JLabel(), names[i], 120);
			addTextField(panel, i, accGroupDistanceTextFields[i], terrain.getAccGroupDistance(i), 140, 125);
			accGroupDistanceTextFields[i].setToolTipText(tips[i]);
			showFileText(accGroupDistanceTextFields[i], null, "Graphic/Terrain Generation/" + utils.circuit.TerrainGeneration.ACC_GROUP_DISTANCE_KEYS[i]);
		}
		addLabel(panel, 3, new JLabel(), "Split Distance", 120);
		addTextField(panel, 3, accSplitDistanceTextField, terrain.getAccSplitDistance(), 140, 125);
		accSplitDistanceTextField.setToolTipText("accc -S: the distance at which TERRAIN objects are split (default 300 m)");
		showFileText(accSplitDistanceTextField, null, "Graphic/Terrain Generation/" + utils.circuit.TerrainGeneration.ACC_SPLIT_DISTANCE_KEY);

		addLabel(panel, 4, new JLabel(), "Extended Strips", 120);
		String[] items = {"none (" + TerrainGeneration.DEFAULT_ACC_EXTENDED_STRIPS + ")", "yes", "no"};
		accExtendedStripsComboBox = new JComboBox<String>(items);
		accExtendedStripsComboBox.setBounds(140, 10 + 4 * 27, 125, 23);
		selectItem(accExtendedStripsComboBox, terrain.getAccExtendedStrips());
		accExtendedStripsComboBox.setToolTipText("accc -es: the extended file format for strips (default yes)");
		panel.add(accExtendedStripsComboBox);

		JLabel note = new JLabel("<html>The settings accc needs to make a .acc track from trackgen's .ac files. " +
			"Ones left empty get the defaults shown, which aren't written to the track.</html>");
		note.setBounds(10, 10 + 6 * 27, 480, 50);
		panel.add(note);

		return panel;
	}

	/**
	 * @return CSR's experimental settings for how trackgen builds the road's surface: the
	 *         lanes it's built in, where a curve's points go on each line between them and
	 *         where the texture's position along the road comes from. Only trackgen reads
	 *         them (the editor's 3D view builds the road the same way).
	 */
	private javax.swing.JPanel getRoadSurfacePanel()
	{
		javax.swing.JPanel panel = new javax.swing.JPanel();
		panel.setLayout(null);
		TerrainGeneration terrain = getEditorFrame().getTerrainGeneration();
		String key = "Graphic/Terrain Generation/";

		addLabel(panel, 0, new JLabel(), "Road Lanes", 120);
		// 1, or an even number up to the most the 3D view builds: the middle is then a line between two
		Vector<String> lanes = new Vector<String>();
		lanes.add("none (" + TerrainGeneration.DEFAULT_ROAD_LANES + ")");
		lanes.add(String.valueOf(TerrainGeneration.DEFAULT_ROAD_LANES));
		for (int n = 2; n <= TerrainGeneration.MAX_ROAD_LANES; n += 2)
			lanes.add(String.valueOf(n));
		roadLanesComboBox = new JComboBox<String>(lanes);
		roadLanesComboBox.setBounds(140, 10 + 0 * 27, 125, 23);
		// a value the list doesn't have (an odd number, or more) is added, so it isn't lost
		selectItem(roadLanesComboBox, terrain.getRoadLanes() == Integer.MAX_VALUE ? null : String.valueOf(terrain.getRoadLanes()));
		int suggested = suggestedRoadLanes();
		roadLanesComboBox.setToolTipText("<html>How many lanes the road is built in, side by side: an even number "
			+ "puts the middle on a line between two,<br>so a line painted down the middle stays straight where the "
			+ "road's width changes. 1 is the road between its two edges."
			+ (suggested > 0 ? "<br>This track: " + suggested + " (lanes up to 3 m wide where it's widest)." : "") + "</html>");
		panel.add(roadLanesComboBox);

		addLabel(panel, 1, new JLabel(), "Step Spacing", 120);
		String[] spacing = {"none (" + TerrainGeneration.DEFAULT_STEP_SPACING + ")", TerrainGeneration.STEP_SPACING_OUTSIDE,
			TerrainGeneration.STEP_SPACING_EACH_LINE};
		stepSpacingComboBox = new JComboBox<String>(spacing);
		stepSpacingComboBox.setBounds(140, 10 + 1 * 27, 125, 23);
		selectItem(stepSpacingComboBox, terrain.getStepSpacing());
		stepSpacingComboBox.setToolTipText("<html>outside: a curve's points at the same angles on every line, a track step "
			+ "apart on its outside edge (as always).<br>each line: each line between the lanes has its own points, a track "
			+ "step apart along it, so the inside of a turn isn't crowded.<br>The road's two edges keep the outside's points, "
			+ "which its borders and sides share.</html>");
		panel.add(stepSpacingComboBox);

		addLabel(panel, 2, new JLabel(), "Min Step", 120);
		addTextField(panel, 2, minStepTextField, terrain.getMinStep(), 140, 125);
		minStepTextField.setToolTipText("<html>The closest two points on a line between the lanes can be, m: "
			+ "a line on the inside of a tight turn<br>has fewer points when it would have them closer.</html>");
		showFileText(minStepTextField, null, key + TerrainGeneration.MIN_STEP_KEY);

		addLabel(panel, 3, new JLabel(), "Texture Along", 120);
		String[] along = {"none (" + TerrainGeneration.DEFAULT_TEXTURE_ALONG + ")", TerrainGeneration.TEXTURE_ALONG_CENTER_LINE,
			TerrainGeneration.TEXTURE_ALONG_EACH_LINE};
		textureAlongComboBox = new JComboBox<String>(along);
		textureAlongComboBox.setBounds(140, 10 + 3 * 27, 125, 23);
		selectItem(textureAlongComboBox, terrain.getTextureAlong());
		textureAlongComboBox.setToolTipText("<html>center line: the texture's position along the road from the center line's "
			+ "length: lines across the road stay square,<br>and the texture is squeezed on the inside of a turn.<br>"
			+ "each line: from each line's own length: the texture is even, and lines across the road lean in turns.</html>");
		panel.add(textureAlongComboBox);

		JLabel note = new JLabel("<html>Experimental: how CSR's trackgen is to build the road's surface. The 3D view "
			+ "builds it so; trackgen doesn't read these yet. The track's shape, physics and the other games aren't "
			+ "changed by them.</html>");
		note.setBounds(10, 10 + 5 * 27, 480, 50);
		panel.add(note);

		return panel;
	}

	/** @return the road lanes to suggest for the open track (see TerrainGeneration.suggestedRoadLanes), or 0 when it can't be built */
	private int suggestedRoadLanes()
	{
		try
		{
			utils.circuit.GameTrack track = utils.circuit.GameTrack.build(getEditorFrame());
			if (track == null)
				return 0;
			float widest = 0;
			for (utils.circuit.GameTrack.Seg seg : track.segs)
				widest = Math.max(widest, Math.max(seg.startWidth, seg.endWidth));
			return Math.min(TerrainGeneration.suggestedRoadLanes(widest), TerrainGeneration.MAX_ROAD_LANES);
		}
		catch (RuntimeException e)
		{
			return 0;
		}
	}

	public void exit()
	{
		MutableString stringResult = new MutableString();
		MutableDouble doubleResult = new MutableDouble();
		MutableInteger integerResult = new MutableInteger();

		if (isDifferent(numberText(trackStepTextField),
			getEditorFrame().getTerrainGeneration().getTrackStep(), doubleResult))
		{
			getEditorFrame().getTerrainGeneration().setTrackStep(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(numberText(borderMarginTextField),
			getEditorFrame().getTerrainGeneration().getBorderMargin(), doubleResult))
		{
			getEditorFrame().getTerrainGeneration().setBorderMargin(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(numberText(borderStepTextField),
			getEditorFrame().getTerrainGeneration().getBorderStep(), doubleResult))
		{
			getEditorFrame().getTerrainGeneration().setBorderStep(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(numberText(borderHeightTextField),
			getEditorFrame().getTerrainGeneration().getBorderHeight(), doubleResult))
		{
			getEditorFrame().getTerrainGeneration().setBorderHeight(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(numberText(maximumAltitudeTextField),
			getEditorFrame().getTerrainGeneration().getMaximumAltitude(), doubleResult))
		{
			getEditorFrame().getTerrainGeneration().setMaximumAltitude(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(numberText(minimumAltitudeTextField),
			getEditorFrame().getTerrainGeneration().getMinimumAltitude(), doubleResult))
		{
			getEditorFrame().getTerrainGeneration().setMinimumAltitude(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(numberText(groupSizeTextField),
			getEditorFrame().getTerrainGeneration().getGroupSize(), doubleResult))
		{
			getEditorFrame().getTerrainGeneration().setGroupSize(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(chosenItem(getOrientationComboBox()),
			getEditorFrame().getTerrainGeneration().getOrientation(), stringResult))
		{
			getEditorFrame().getTerrainGeneration().setOrientation(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(elevationMapTextField.getText(),
			getEditorFrame().getTerrainGeneration().getElevationMap(), stringResult))
		{
			getEditorFrame().getTerrainGeneration().setElevationMap(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		// the Reliefs tab shows the reliefs of the file that was open: after another
		// file is read it must not copy them over that file's reliefs. A new name
		// (typed, or given by Add Relief) keeps the reliefs, so the tab's edits stay.
		boolean keepReliefEdits = true;
		if (isDifferent(reliefFileTextField.getText(),
			getEditorFrame().getTerrainGeneration().getReliefFile(), stringResult))
		{
			try
			{
				keepReliefEdits = !getEditorFrame().getTerrainGeneration().setReliefFile(stringResult.getValue());
			}
			catch (Exception e)
			{
				keepReliefEdits = false;
				JOptionPane.showMessageDialog(getEditorFrame(), Reliefs.problem(stringResult.getValue(), e), "Relief File", JOptionPane.ERROR_MESSAGE);
			}
			getEditorFrame().documentIsModified = true;
		}

		if (getEditorFrame().getGameType().hasNoBridgeTrackgen()
			&& startBridgeCheckBox.isSelected() != Properties.getInstance().isStartBridge())
		{
			Properties.getInstance().setStartBridge(startBridgeCheckBox.isSelected());
			getEditorFrame().documentIsModified = true;
		}

		// a value that isn't a whole number of 1 or more stays as it was (it is shown in red)
		int heightSteps = heightSteps();
		if (heightSteps >= 0 && heightSteps != Properties.getInstance().getElevationHeightSteps())
		{
			Properties.getInstance().setElevationHeightSteps(heightSteps);
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(chosenItem(reliefBorderComboBox),
			getEditorFrame().getTerrainGeneration().getReliefBorder(), stringResult))
		{
			getEditorFrame().getTerrainGeneration().setReliefBorder(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(chosenItem(surfaceComboBox),
			getEditorFrame().getTerrainGeneration().getSurface(), stringResult))
		{
			getEditorFrame().getTerrainGeneration().setSurface(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(numberText(randomSeedTextField),
			getEditorFrame().getTerrainGeneration().getRandomSeed(), integerResult))
		{
			getEditorFrame().getTerrainGeneration().setRandomSeed(integerResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		// the settings a game doesn't have aren't shown, so they are left as they are
		if (getEditorFrame().getGameType().hasSpeedDreamsTrackgenKeys() &&
			isDifferent(chosenItem(useObjectMaterialsComboBox),
			getEditorFrame().getTerrainGeneration().getUseObjectMaterials(), stringResult))
		{
			getEditorFrame().getTerrainGeneration().setUseObjectMaterials(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (getEditorFrame().getGameType().hasTiledFile() && isDifferent(tiledFileTextField.getText(),
			getEditorFrame().getTerrainGeneration().getTiledFile(), stringResult))
		{
			getEditorFrame().getTerrainGeneration().setTiledFile(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (getEditorFrame().getGameType().hasTorcsTrackgenKeys())
		{
			TerrainGeneration terrain = getEditorFrame().getTerrainGeneration();
			if (isDifferent(numberText(terrainTransitionTextField), terrain.getTerrainTransition(), doubleResult))
			{
				terrain.setTerrainTransition(doubleResult.getValue());
				getEditorFrame().documentIsModified = true;
			}
			if (isDifferent(chosenItem(crossingModeComboBox), terrain.getCrossingMode(), stringResult))
			{
				terrain.setCrossingMode(stringResult.getValue());
				getEditorFrame().documentIsModified = true;
			}
			if (isDifferent(numberText(socketGapTextField), terrain.getCrossingBridgeSocketGap(), doubleResult))
			{
				terrain.setCrossingBridgeSocketGap(doubleResult.getValue());
				getEditorFrame().documentIsModified = true;
			}
			if (isDifferent(numberText(thicknessTextField), terrain.getCrossingBridgeThickness(), doubleResult))
			{
				terrain.setCrossingBridgeThickness(doubleResult.getValue());
				getEditorFrame().documentIsModified = true;
			}
			for (int i = 0; i < bridgeSurfaceComboBoxes.length; i++)
			{
				if (isDifferent(chosenItem(bridgeSurfaceComboBoxes[i]), terrain.getCrossingBridgeSurface(i), stringResult))
				{
					terrain.setCrossingBridgeSurface(i, stringResult.getValue());
					getEditorFrame().documentIsModified = true;
				}
			}
		}

		TerrainGeneration accTerrain = getEditorFrame().getTerrainGeneration();
		for (int i = 0; i < accGroupDistanceTextFields.length; i++)
		{
			if (isDifferent(numberText(accGroupDistanceTextFields[i]), accTerrain.getAccGroupDistance(i), doubleResult))
			{
				accTerrain.setAccGroupDistance(i, doubleResult.getValue());
				getEditorFrame().documentIsModified = true;
			}
		}
		if (isDifferent(numberText(accSplitDistanceTextField), accTerrain.getAccSplitDistance(), doubleResult))
		{
			accTerrain.setAccSplitDistance(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}
		if (isDifferent(chosenItem(accExtendedStripsComboBox), accTerrain.getAccExtendedStrips(), stringResult))
		{
			accTerrain.setAccExtendedStrips(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		// CSR's road surface: only shown for CSR, so left as they are otherwise
		if (stepSpacingComboBox != null)
		{
			String lanes = chosenItem(roadLanesComboBox);
			if (isDifferent(lanes == null ? "" : lanes, accTerrain.getRoadLanes(), integerResult))
			{
				accTerrain.setRoadLanes(integerResult.getValue());
				getEditorFrame().documentIsModified = true;
			}
			if (isDifferent(chosenItem(stepSpacingComboBox), accTerrain.getStepSpacing(), stringResult))
			{
				accTerrain.setStepSpacing(stringResult.getValue());
				getEditorFrame().documentIsModified = true;
			}
			if (isDifferent(numberText(minStepTextField), accTerrain.getMinStep(), doubleResult))
			{
				accTerrain.setMinStep(doubleResult.getValue());
				getEditorFrame().documentIsModified = true;
			}
			if (isDifferent(chosenItem(textureAlongComboBox), accTerrain.getTextureAlong(), stringResult))
			{
				accTerrain.setTextureAlong(stringResult.getValue());
				getEditorFrame().documentIsModified = true;
			}
		}

		// the Objects tab only exists for Speed Dreams
		for (int i = 0; i < tabbedPane.getTabCount(); i++)
		{
			Component component = tabbedPane.getComponentAt(i);
			if (component instanceof GraphicObjectProperties)
				((GraphicObjectProperties)component).exit();
			else if (component instanceof ObjectMapProperties)
				((ObjectMapProperties)component).exit();
			else if (component instanceof ReliefProperties && keepReliefEdits)
				((ReliefProperties)component).exit();
		}

		rememberTab();
	}

	/**
	 * Keeps the selected tab for the next time, also when the dialog is canceled or
	 * closed
	 */
	public void rememberTab()
	{
		int tab = tabbedPane == null ? -1 : tabbedPane.getSelectedIndex();
		if (tab != -1)
			getEditorFrame().getProject().setPropertiesEditorTerrainTab(tabbedPane.getTitleAt(tab));
	}
} //  @jve:decl-index=0:visual-constraint="10,10"
