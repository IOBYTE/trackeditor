package gui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;

import utils.Properties;
import utils.circuit.BarrierSides;
import utils.circuit.RoadSurface;
import utils.circuit.Segment;
import utils.geo.BarrierHeights;
import utils.geo.Barriers;
import utils.geo.FeaturesImport;

/**
 * Sides from OpenStreetMap's barriers (Track > Features from OpenStreetMap, and
 * after a track import from OpenStreetMap): downloads the walls, guard rails, tyre walls and fences
 * around the track (where its Georeference puts it), finds which segments' sides
 * have one beside them, shows what it found, and on Apply gives those sides their
 * widths and barrier (see BarrierSides). The download is kept in the track's source folder, to find
 * again without it. What it does is utils.geo.FeaturesImport's, which the import
 * command uses too (then barriers): this is its window, with the options' controls.
 */
public final class OsmFeaturesDialog extends JDialog
{
	private static final long		serialVersionUID	= 1L;
	private static final String		TITLE				= "Features from OpenStreetMap";
	/** the download kept in the track's source folder */
	public static final String		SAVED				= FeaturesImport.SAVED;

	private final EditorFrame		editorFrame;
	/** the import: what this dialog shows and does, without the window (utils.geo.FeaturesImport) */
	private final FeaturesImport	features;
	private final JTextField		distanceField		= new JTextField("80", 4);
	private final JCheckBox			wallsCheck			= new JCheckBox("Walls, guard rails and tyre walls", true);
	/** guard rails built as the catch fence on top of them (OpenStreetMap maps only the rail at some tracks) */
	private final JCheckBox			guardRailFenceCheck	= new JCheckBox("Guard rails have a fence on them", false);
	private final JCheckBox			fencesCheck			= new JCheckBox("Fences", true);
	private final JCheckBox			gapsCheck			= new JCheckBox("No barrier where OpenStreetMap has none", true);
	private final JCheckBox			endsCheck			= new JCheckBox("Segment ends where barriers end", true);
	private final JCheckBox			positionsCheck		= new JCheckBox("Side widths from where the barriers are", true);
	private final JCheckBox			heightsCheck		= new JCheckBox("Side heights from the ground at the barriers", true);
	private final JCheckBox			fitCheck			= new JCheckBox("Split segments where a side's edge is more than", true);
	private final JTextField		offField			= new JTextField("0.25", 4);
	// CSR, experimental: walls near the road at its level, where the ground at them is near it
	private final JCheckBox			wallLevelCheck		= new JCheckBox("Walls within", true);
	private final JTextField		wallNearField		= new JTextField("3", 3);
	private final JTextField		wallOffField		= new JTextField("1", 3);
	/** what the side heights' options (and the walls' at the road's level) can be used as the options are now */
	private Runnable				heightOptionsEnabled;
	// CSR, experimental: the track's widths from the outline of its surface, and curbs from the kerbs
	private final JCheckBox			widthsCheck			= new JCheckBox("Track widths from the outline of its surface", true);
	private final JCheckBox			curbsCheck			= new JCheckBox("Curbs where OpenStreetMap has kerbs", true);
	private final JCheckBox			surfacesCheck		= new JCheckBox("Side surfaces from the ground beside the track", true);
	// run-offs don't give the sides a surface: the segments are split where they start and end
	private final JCheckBox			runoffsCheck		= new JCheckBox("Run-offs: split segments, narrow ones become borders", true);
	private final JCheckBox			marshalCheck		= new JCheckBox("Marshal posts as objects", true);
	private static final String		MARSHAL_PREF		= "BarrierDialogMarshalPosts";
	/** OpenStreetMap's buildings downloaded too (off unless asked: they're many), for the Show OpenStreetMap buildings button */
	private final JCheckBox			buildingsCheck		= new JCheckBox("Buildings, towers, poles and advertising", true);
	private final JCheckBox			treesCheck			= new JCheckBox("Trees", true);
	/** the track's pits deleted before the import (utils.geo.PitLaneFit.deletePits): its steps would otherwise go over the pit side */
	private final JCheckBox			deletePitsCheck		= new JCheckBox("Delete the pits first", false);
	private final JTextField		forestField			= new JTextField(FeaturesImport.format(utils.Properties.DEFAULT_FOREST_SPACING).replaceFirst("\\.0$", ""), 3);
	/** where the dialog keeps the widths option between times */
	private static final java.util.prefs.Preferences	PREFERENCES	= java.util.prefs.Preferences.userNodeForPackage(OsmFeaturesDialog.class);
	private static final String		WIDTHS_PREF			= "BarrierDialogTrackWidths";
	private final JButton			downloadButton		= new JButton("Download");
	/** how the corners whose sides are zipped are fitted when the track is fitted again (TrackFitter.Options.zippedCorners) */
	private final javax.swing.JComboBox<utils.TrackFitter.Zipped>	zippedCombo	= new javax.swing.JComboBox<utils.TrackFitter.Zipped>(
		utils.TrackFitter.Zipped.values());
	private final JTextField		zippedTolField		= new JTextField(FeaturesImport.format(new utils.TrackFitter.Options().zippedTolerance).replaceFirst("\\.0$", ""), 3);
	private final JButton			refitButton			= new JButton("Fit again");
	private final JLabel			zippedLabel			= new JLabel("Zipped corners ");
	private final JLabel			status				= new JLabel(" ");
	private final JTextArea			summary				= new JTextArea(14, 56);
	private final JButton			applyButton			= new JButton("Apply");
	private SwingWorker<String, Void>	worker;

	public OsmFeaturesDialog(EditorFrame editorFrame)
	{
		this(editorFrame, editorFrame);
	}

	/** @param owner the window it is in front of: the editor's, or another for a test */
	OsmFeaturesDialog(java.awt.Window owner, EditorFrame editorFrame)
	{
		super(owner, TITLE, ModalityType.APPLICATION_MODAL);
		this.editorFrame = editorFrame;
		features = new FeaturesImport(editorFrame, new Host(), new DialogOptions());
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);

		JPanel options = new JPanel(new GridBagLayout());
		GridBagConstraints c = new GridBagConstraints();
		c.anchor = GridBagConstraints.WEST;
		c.insets = new Insets(2, 0, 2, 8);
		c.gridx = 0;
		c.gridy = 0;
		options.add(new JLabel("Barriers up to"), c);
		c.gridx = 1;
		JPanel distanceRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		distanceRow.add(distanceField);
		distanceRow.add(new JLabel("m out from the border's edge"));
		options.add(distanceRow, c);
		distanceField.setToolTipText("A barrier further out is left out: often the perimeter fence, the only one some circuits have mapped. "
			+ "Kept in the project.");
		distanceField.setText(FeaturesImport.format(Properties.getInstance().getBarrierDistance()).replaceFirst("\\.0$", ""));
		c.gridx = 1;
		c.gridy = 1;
		options.add(wallsCheck, c);
		c.gridy = 2;
		c.insets = new Insets(2, 20, 2, 8);
		// the walls' own options, under them: guard rails' fences, and walls at the road's level
		JPanel wallRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
		wallRow.add(wallLevelCheck);
		wallRow.add(javax.swing.Box.createHorizontalStrut(4));
		wallRow.add(wallNearField);
		wallRow.add(javax.swing.Box.createHorizontalStrut(4));
		wallRow.add(new JLabel("m of the road stand at its level, unless the ground there is more than"));
		wallRow.add(javax.swing.Box.createHorizontalStrut(4));
		wallRow.add(wallOffField);
		wallRow.add(javax.swing.Box.createHorizontalStrut(4));
		wallRow.add(new JLabel("m above or below it"));
		JPanel wallOptions = new JPanel();
		wallOptions.setLayout(new javax.swing.BoxLayout(wallOptions, javax.swing.BoxLayout.Y_AXIS));
		guardRailFenceCheck.setAlignmentX(0);
		wallRow.setAlignmentX(0);
		wallOptions.add(guardRailFenceCheck);
		JPanel innerRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
		innerRow.add(combineCheck);
		innerRow.add(javax.swing.Box.createHorizontalStrut(4));
		innerRow.add(innerGapField);
		innerRow.add(javax.swing.Box.createHorizontalStrut(4));
		innerRow.add(new JLabel("m behind them: in the border, the side on to the one behind"));
		innerRow.setAlignmentX(0);
		wallOptions.add(innerRow);
		combineCheck.setToolTipText("<html>Out from the road, a wall or a fence no further out than a narrow run-off (" + (int) RoadSurface.NARROW_RUNOFF + " m from the road's edge: a border is a curb's or a narrow run-off's)<br>"
			+ "with another barrier behind it, no more than this far (and more than " + (int) FeaturesImport.COMBINE_BEYOND + " m: nearer, they touch):<br>"
			+ "CSR's experimental variable widths: each one a strip in the border where it is (a wall touching a fence, the fence within " + FeaturesImport.COMBINE_TOUCH + " m of its face,<br>"
			+ "one wall with the fence on its back), run-off between them, and the side goes on to the first barrier with none that near behind it.<br>"
			+ "Others: a wall at the road's edge is the border, and the side goes on to the barrier behind it; any other is the side's barrier as before.<br>"
			+ "Barriers further out (a spectators' area's fences) are left as they are. Stretches " + (int) FeaturesImport.COMBINE_LENGTH + " m long at least. Kept in the project.</html>");
		innerGapField.setToolTipText(combineCheck.getToolTipText());
		combineCheck.addActionListener(e -> {
			innerGapField.setEnabled(combineCheck.isSelected());
			match();
		});
		innerGapField.addActionListener(e -> match());
		wallOptions.add(javax.swing.Box.createVerticalStrut(4));
		wallOptions.add(wallRow);
		options.add(wallOptions, c);
		// (with the side heights it sets: CSR's experimental variable widths)
		wallRow.setVisible(editorFrame.getVariableBorderWidth());
		// experimental: not shown without CSR's experimental preference
		if (!available(guardRailFenceCheck))
		{
			guardRailFenceCheck.setSelected(false);
			guardRailFenceCheck.setVisible(false);
		}
		if (!available(combineCheck))
		{
			combineCheck.setSelected(false);
			innerRow.setVisible(false);
		}
		// (none of the walls' options shown: no room kept for them)
		wallOptions.setVisible(guardRailFenceCheck.isVisible() || innerRow.isVisible() || wallRow.isVisible());
		c.insets = new Insets(2, 0, 2, 8);
		guardRailFenceCheck.setToolTipText("<html>Builds OpenStreetMap's guard rails as the catch fence on them, " + FeaturesImport.format(Barriers.profile(Barriers.GUARD_RAIL_FENCE).height).replaceFirst("\\.0$", "")
			+ " m high,<br>for a track where OpenStreetMap has the rail but not the fence. Kept in the project.</html>");
		c.gridy = 3;
		options.add(fencesCheck, c);
		c.gridy = 4;
		options.add(gapsCheck, c);
		String gapStyle = BarrierSides.gapStyle(editorFrame);
		if (gapStyle == null)
		{
			// not shown: TORCS builds every barrier style but a fence as a wall, and a
			// fence is a barrier too, so the sides keep their barriers
			gapsCheck.setSelected(false);
			gapsCheck.setVisible(false);
		}
		else
		{
			// CSR: an invisible barrier, which the cars still hit and trackgen's terrain still meets
			if (gapStyle.equals(utils.circuit.GameSides.INVISIBLE))
				gapsCheck.setText("Invisible barrier where OpenStreetMap has none");
			gapsCheck.setToolTipText("The sides with no barrier beside them (the inside of a corner, a gap for a service road) get "
				+ (gapStyle.equals(utils.circuit.GameSides.INVISIBLE) ? "an invisible barrier (the cars still hit it, and trackgen's terrain still meets the side)"
					: "no barrier")
				+ ", their edges going on from the sides beside them; else they're left as they are. OpenStreetMap may just not have them.");
		}
		c.gridy = 5;
		// the side widths, then (with them) the segment ends where barriers end
		JPanel positionsRow = new JPanel();
		positionsRow.setLayout(new javax.swing.BoxLayout(positionsRow, javax.swing.BoxLayout.Y_AXIS));
		positionsCheck.setAlignmentX(LEFT_ALIGNMENT);
		endsCheck.setAlignmentX(LEFT_ALIGNMENT);
		positionsRow.add(positionsCheck);
		positionsRow.add(endsCheck);
		// (with CSR's experimental variable widths the zippers end the sides inside tight turns)
		if (!editorFrame.getVariableBorderWidth())
		{
			JPanel blendRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
			blendRow.setAlignmentX(LEFT_ALIGNMENT);
			blendRow.add(new JLabel("Blend the barriers tight turns bring in over"));
			blendRow.add(javax.swing.Box.createHorizontalStrut(4));
			blendRow.add(tightBlendField);
			blendRow.add(javax.swing.Box.createHorizontalStrut(4));
			blendRow.add(new JLabel("m each side (0 for a step)"));
			positionsRow.add(blendRow);
			tightBlendField.setToolTipText("<html>A side on the inside of a tight turn stops short of the curve's center (past it the game folds the side over),<br>"
			+ "which brings its barrier closer to the track there. The sides before and after go back out to where they were<br>"
			+ "in a straight ramp this long, segments split where it ends. 0 for a step.</html>");
		}
		options.add(positionsRow, c);
		positionsCheck.setToolTipText("<html>Each side's outer edge goes to where OpenStreetMap's barrier is: its widths change, and the barrier is there.<br>"
			+ "Off, only the barrier's type goes on the side (wall, guard rail, tyre wall or fence, with its height, width and surface):<br>"
			+ "the side keeps its widths, so the barrier stays where the side ends (where the game's cars hit it), and no segment is split for barriers.</html>");
		positionsCheck.addActionListener(e -> {
			endsCheck.setEnabled(positionsCheck.isSelected());
			match();
		});
		endsCheck.setToolTipText("<html>Splits segments where the barrier nearest the track ends or starts, so the side's width steps there,<br>"
			+ "across the track, with no barrier along the step (where two overlap, an opening to get on and off the track)</html>");
		// experimental: not shown without CSR's experimental preference
		if (!available(endsCheck))
		{
			endsCheck.setSelected(false);
			endsCheck.setVisible(false);
		}
		c.gridy = 6;
		options.add(heightsCheck, c);
		if (!editorFrame.getVariableBorderWidth())
		{
			// experimental: not shown without CSR's version 4 file and the experimental preference
			heightsCheck.setSelected(false);
			heightsCheck.setEnabled(false);
			heightsCheck.setVisible(false);
		}
		else
		{
			heightsCheck.setToolTipText("<html>CSR, experimental: each side that follows a barrier gets the ground's height where its outer edge<br>"
				+ "is at the segment's start and end, as a height above the side's edge there like a curb's (the Side's \"start height\" and \"end height\"),<br>"
				+ "from the elevation source that covers the track. The heights along the barriers are kept in the track's " + utils.SourceFolder.NAME + " folder (" + BarrierHeights.SAVED + ").</html>");
		}
		c.gridy = 7;
		// no gap before the check box, so it lines up with the ones above it
		JPanel fitRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
		fitRow.add(fitCheck);
		fitRow.add(javax.swing.Box.createHorizontalStrut(4));
		fitRow.add(offField);
		fitRow.add(javax.swing.Box.createHorizontalStrut(4));
		fitRow.add(new JLabel("m off the ground"));
		options.add(fitRow, c);
		// with the side heights it splits for
		fitRow.setVisible(heightsCheck.isVisible());
		wallLevelCheck.setToolTipText("<html>CSR, experimental: the elevation source's points fall either side of a wall a few tenths of a meter thick, so the ground<br>"
			+ "on its line can be what's behind it (a pit lane, a car park) rather than the strip beside the road. A wall, concrete barrier<br>"
			+ "or stone wall (not a retaining wall) no further from the road's edge than the first distance stands at the height of the road's<br>"
			+ "edge nearest it, unless the ground there is more than the second distance above or below it: then the difference is taken to be<br>"
			+ "real (a bank, a cutting, a bridge) and the ground's height is kept. With the side heights from the ground at the barriers, below. The heights kept in the track's<br>"
			+ utils.SourceFolder.NAME + " folder stay as downloaded.</html>");
		wallNearField.setToolTipText(wallLevelCheck.getToolTipText());
		wallOffField.setToolTipText(wallLevelCheck.getToolTipText());
		fitCheck.setToolTipText("<html>CSR, experimental: a side's height changes linearly between its segment's ends, so where the ground<br>"
			+ "at the barrier rises or falls in between, the side's edge leaves it. The segment is split at the step where the edge<br>"
			+ "is furthest off the ground (no piece shorter than " + FeaturesImport.format(FeaturesImport.MIN_PIECE).replaceFirst("\\.0$", "") + " m), and again until no edge is further off than this.</html>");
		offField.setToolTipText(fitCheck.getToolTipText());
		Runnable fitEnabled = () -> {
			fitCheck.setEnabled(heightsCheck.isEnabled() && heightsCheck.isSelected());
			offField.setEnabled(fitCheck.isEnabled() && fitCheck.isSelected());
			// a walls' option, for the side heights
			wallLevelCheck.setEnabled(wallsCheck.isSelected() && heightsCheck.isEnabled() && heightsCheck.isSelected());
			wallNearField.setEnabled(wallLevelCheck.isEnabled() && wallLevelCheck.isSelected());
			wallOffField.setEnabled(wallNearField.isEnabled());
		};
		heightOptionsEnabled = fitEnabled;
		heightsCheck.addActionListener(e -> fitEnabled.run());
		fitCheck.addActionListener(e -> fitEnabled.run());
		wallLevelCheck.addActionListener(e -> fitEnabled.run());
		fitEnabled.run();
		c.gridy = 8;
		options.add(widthsCheck, c);
		c.gridy = 9;
		options.add(curbsCheck, c);
		if (!editorFrame.getVariableBorderWidth())
		{
			// experimental: not shown without CSR's version 4 file and the experimental preference
			widthsCheck.setSelected(false);
			widthsCheck.setEnabled(false);
			widthsCheck.setVisible(false);
			// curbs of one width along each segment (variable widths are experimental)
			curbsCheck.setToolTipText("<html>Where OpenStreetMap has a kerb beside the road's edge (raceway=kerb, motorsport=kerb, barrier=kerb),<br>"
				+ "the side's border is a curb of one width along the segment: as wide as the kerb is at its widest there (a kerb line with no width tag: "
				+ FeaturesImport.format(RoadSurface.KERB_LINE_WIDTH).replaceFirst("\\.0$", "") + " m),<br>and segments are split where kerbs start and end. "
				+ "The other sides' borders stay as they are.</html>");
		}
		else
		{
			// on for a new track; for this track as it was last time, and off once its edges
			// are edited by hand (see trackEdgesEdited), so applying the barriers again doesn't
			// put the outline's widths back
			Boolean savedWidths = Properties.getInstance().getBarrierTrackWidths();
			// (before the project kept it, the editor's preferences did, by the track's folder)
			widthsCheck.setSelected(savedWidths != null ? savedWidths : PREFERENCES.getBoolean(widthsPref(), true));
			widthsCheck.setToolTipText("<html>CSR, experimental: where OpenStreetMap maps the outline of the track's surface (area:highway=raceway),<br>"
				+ "each segment's track widths at its start and end are as far as the outline is from the center line, to the left and right.<br>"
				+ "A width more than " + FeaturesImport.format(RoadSurface.MAX_CHANGE).replaceFirst("\\.0$", "") + " m from the track's is left out: it's another road's outline.<br>"
				+ "It replaces track edges edited by hand (View, Edit track edges), so editing them turns it off for the track.<br>"
				+ "It's on for a new track, and stays as you leave it for each track (kept in the project).</html>");
			curbsCheck.setToolTipText("<html>Where OpenStreetMap has a kerb beside the road's edge (raceway=kerb, motorsport=kerb, barrier=kerb),<br>"
				+ "the side's border is a curb as wide as the kerb "
				+ (editorFrame.getVariableBorderWidth() ? "at the segment's start and end" : "(its widest, one width along each segment)")
				+ " (a kerb line with no width tag: "
				+ FeaturesImport.format(RoadSurface.KERB_LINE_WIDTH).replaceFirst("\\.0$", "") + " m),<br>and segments are split where kerbs start and end. "
				+ "The other sides' borders stay as they are.</html>");
			runoffsCheck.setToolTipText("<html>Where OpenStreetMap maps a run-off area beside the road (motorsport=runoff, raceway=runoff),<br>"
					+ "segments are split where run-offs start and end. The sides don't get the run-off's surface. Downloads from before need downloading again.</html>");
		}
		widthsCheck.addActionListener(e -> match());
		curbsCheck.addActionListener(e -> match());
		c.gridy = 10;
		options.add(surfacesCheck, c);
		surfacesCheck.setToolTipText("<html>Each side gets the surface of the ground most of it is on, where OpenStreetMap maps it (grass, sand, gravel, asphalt, concrete, dirt:<br>"
			+ "an area's or a run-off's surface tag, else landuse=grass, natural=sand and the like, a run-off with none asphalt; the smallest area at each place,<br>"
			+ "a gravel trap in a field of grass), when at least half of the side is on such ground, once the barriers have given the sides their widths.<br>"
			+ "With CSR's experimental preference on, the side gets the surfaces across it: the innermost is the side's own, the others strips out from<br>"
			+ "its inner edge, the last reaching the barrier (none narrower than " + utils.circuit.RoadSurface.NARROWEST_STRIP + " m). Downloads from before need downloading again.</html>");
		surfacesCheck.addActionListener(e -> match());
		c.gridy = 11;
		options.add(runoffsCheck, c);
		// experimental: run-offs, with CSR's experimental preference on
		if (!editorFrame.getCsrExperimental())
		{
			runoffsCheck.setSelected(false);
			runoffsCheck.setEnabled(false);
			runoffsCheck.setVisible(false);
		}
		runoffsCheck.setToolTipText("<html>Segments are split where OpenStreetMap's run-offs (motorsport=runoff, raceway=runoff) start and end beside the road.<br>"
			+ "Where a run-off (any surface: asphalt, concrete, gravel...) is long and narrow along the road (from within " + FeaturesImport.format(RoadSurface.RUNOFF_TOUCH) + " m of its edge or of a kerb's outer edge, no more than "
			+ FeaturesImport.format(RoadSurface.NARROW_RUNOFF) + " m wide, along " + FeaturesImport.format(RoadSurface.LONG_RUNOFF) + " m or more),<br>"
			+ "the side's border becomes the run-off: plan, of its surface (an untagged, painted or artificial turf one is taken to be paved: asphalt), as wide as it reaches out at the segment's start and end,<br>"
			+ "with the kerb between the road and it, where there's one, as the curb inside the border. Each end tapers from the border beside it<br>"
			+ "along a short piece split off for it (twice the run-off's width, at least " + FeaturesImport.format(RoadSurface.TAPER_MIN) + " m), so the border and side meet without a step.<br>"
			+ "Only on a road with its own widths<br>"
			+ "(imported with variable widths, from OpenStreetMap's outline): with one width all round the track's edge isn't the road's.<br>"
			+ "The sides don't get the run-off's surface (nor do the side surfaces from the ground count run-offs). Downloads from before need downloading again.</html>");
		runoffsCheck.addActionListener(e -> match());
		c.gridy = 12;
		options.add(marshalCheck, c);
		if (!editorFrame.hasGraphicObjects())
		{
			// objects placed one by one: Speed Dreams, and CSR with the experimental
			// preference on; not shown where the track can't have them
			marshalCheck.setSelected(false);
			marshalCheck.setEnabled(false);
			marshalCheck.setVisible(false);
		}
		else
		{
			Boolean savedMarshal = Properties.getInstance().getBarrierMarshalPosts();
			// (before the project kept it, the editor's preferences did)
			marshalCheck.setSelected(savedMarshal != null ? savedMarshal : PREFERENCES.getBoolean(MARSHAL_PREF, true));
			marshalCheck.setToolTipText("<html>An object of the type \"" + utils.circuit.MarshalPosts.TYPE + "\" at each marshal post OpenStreetMap has (motorsport=marshal_post),<br>"
				+ "facing the track, named with its number or name (the type is added when the track has none: its 3D model "
				+ utils.circuit.MarshalPosts.MODEL + ").<br>The ones placed from OpenStreetMap before are replaced; ones placed by hand stay. "
				+ "CSR doesn't build them yet. Downloads from before need downloading again.</html>");
		}
		marshalCheck.addActionListener(e -> match());
		buildingsCheck.addActionListener(e -> match());
		c.gridy = 13;
		options.add(buildingsCheck, c);
		buildingsCheck.setToolTipText("<html>The download has OpenStreetMap's buildings too, and the parts they're mapped in (building=*, building:part=*),<br>"
			+ "kept with the barriers. The summary below sums up the ones within the terrain border: how many, their footprint,<br>"
			+ "where their heights are from, the tallest and their kinds. The Show OpenStreetMap buildings button draws them in the 2D view,<br>"
			+ "and the 3D view's Buildings button shows them. Downloads from before need downloading again.<br>"
			+ "Towers and poles come with them: floodlight towers and masts, timing, camera and other towers (man_made=tower or mast, not mapped as buildings),<br>"
			+ "communication masts, flagpoles, street lamps within 200 m of the raceways, power pylons and poles and their power lines.<br>"
			+ "Advertising comes too: billboards and screens (facing the way OpenStreetMap says, else the nearest track), boards along the track,<br>"
			+ "advertising columns, and the gantries over the track; and open grandstands (leisure=bleachers, " + (int) Barriers.BLEACHERS_HEIGHT + " m unless OpenStreetMap says)<br>"
			+ "and the bridges near the track (man_made=bridge, a deck " + Barriers.BRIDGE_CLEARANCE + " m up unless OpenStreetMap says), made as buildings.<br>"
			+ "They're drawn and shown with the buildings, as tall as OpenStreetMap says, else their kind's usual height.</html>");
		treesCheck.addActionListener(e -> {
			forestField.setEnabled(treesCheck.isSelected());
			match();
		});
		c.gridy = 14;
		// no gap before the check box, so it lines up with the ones above it
		JPanel treesRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
		treesRow.add(treesCheck);
		treesRow.add(javax.swing.Box.createHorizontalStrut(8));
		treesRow.add(new JLabel("woods: a tree every "));
		treesRow.add(forestField);
		treesRow.add(new JLabel(" m"));
		options.add(treesRow, c);
		treesCheck.setToolTipText("<html>The download has OpenStreetMap's trees too: single ones (natural=tree), rows of them (natural=tree_row;<br>"
			+ "a tree every " + (int) utils.geo.Trees.ROW_SPACING + " m along a row) and woods (natural=wood, landuse=forest), filled with trees this far apart<br>"
			+ "(" + FeaturesImport.format(utils.Properties.CLOSEST_FOREST_SPACING).replaceFirst("\\.0$", "") + " m at the closest; 10 m is about a hundred a hectare), "
			+ "kept off the track and buildings, their heights made up (" + "15 to 25 m).<br>They're kept with the barriers; the summary below counts the ones "
			+ "within the terrain border.<br>The Show OpenStreetMap trees button draws them in the 2D view, and the 3D view's Trees button shows them.<br>"
			+ "Downloads from before need downloading again.</html>");
		forestField.setToolTipText(treesCheck.getToolTipText());
		// one width all round (not CSR's experimental mode): the sides keep their widths
		// and their barriers unless asked, as there are no zippers to fit sides that
		// reach far out (see defaultOn)
		positionsCheck.setSelected(defaultOn(positionsCheck));
		gapsCheck.setSelected(gapsCheck.isSelected() && defaultOn(gapsCheck));
		loadOptions();
		fitEnabled.run();
		zippedCombo.setToolTipText("<html>Where the barriers' sides are zipped (CSR, experimental: a hairpin's sides inside it, and where the sides would overlap),<br>"
			+ "the corner is fitted again as the track is (Fit again; just after an import, once the barriers are in).<br>"
			+ "The zipper can't zip a spiral, and its lines across a curve all meet at the curve's center:<br>"
			+ "<b>As fitted</b>: as any other corner (spirals split into a segment for each step).<br>"
			+ "<b>Arcs, no spirals</b>: the arcs as fitted.<br>"
			+ "<b>Three arcs, one center</b>: an arc in, the middle arc and an arc out.<br>"
			+ "<b>Five arcs, one center</b>: two arcs in, the middle arc and two arcs out, the radii closing in on the middle's.<br>"
			+ "<b>Spiral steps, one center</b>: a spiral in, the middle arc and a spiral out, the spirals an arc for each 4 m step.<br>"
			+ "A corner that can't be fitted so within the tolerance keeps its arcs.</html>");
		zippedTolField.setToolTipText("How far the road's edges may be from the data's where a zipped corner is fitted again, m");
		zippedCombo.addActionListener(e -> zippedTolField.setEnabled(zippedCombo.isEnabled() && zippedMode().refits()));
		refitButton.addActionListener(e -> {
			if (features.refit == null || features.barriers == null)
				return;
			features.rebuild = features.refit;
			features.fitAgainClicked = true;
			match();
		});
		utils.Properties kept = utils.Properties.getInstance();
		if (kept.getZippedCorners() != null)
			try
			{
				zippedCombo.setSelectedItem(utils.TrackFitter.Zipped.valueOf(kept.getZippedCorners()));
			}
			catch (IllegalArgumentException e)
			{
				// a setting this editor hasn't: the default
			}
		else
			zippedCombo.setSelectedItem(new utils.TrackFitter.Options().zippedCorners);
		if (kept.getZippedTolerance() != null)
			zippedTolField.setText(FeaturesImport.format(kept.getZippedTolerance()).replaceFirst("\\.0$", ""));
		setRebuild(null, null, false);
		c.gridx = 0;
		c.gridy = 15;
		c.gridwidth = 2;
		// the zippers are CSR's, experimental
		if (editorFrame.getVariableBorderWidth())
		{
			JPanel zippedRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
			zippedRow.add(zippedLabel);
			zippedRow.add(zippedCombo);
			zippedRow.add(new JLabel(" edges within "));
			zippedRow.add(zippedTolField);
			zippedRow.add(new JLabel(" m  "));
			zippedRow.add(refitButton);
			options.add(zippedRow, c);
		}
		c.gridy = 16;
		JPanel downloadRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
		downloadRow.add(downloadButton);
		options.add(downloadRow, c);
		c.gridy = 17;
		options.add(status, c);

		summary.setEditable(false);
		summary.setLineWrap(true);
		summary.setWrapStyleWord(true);
		summary.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		JButton close = new JButton("Close");
		// with the pits made: the import's curbs, run-offs, surfaces and walls would go over the pit side; deleting the pits
		// first leaves that side to the import, barriers and all, and the pits can be made again after
		utils.circuit.Pits pitsNow = editorFrame.getTrackData().getMainTrack().getPits();
		if (pitsNow != null && pitsNow.getSide() != null)
		{
			deletePitsCheck.setToolTipText("<html>Deletes the track's pits before the import: from the pit entry to the exit, the pit side gets the border, side "
				+ "and barrier the track has just before the entry<br>(no pit wall, lane or boxes), and Properties &gt; Pits has no side or segments "
				+ "(its style, indicator and speed limit kept).<br>The import then does that side as any other, barriers included; "
				+ "the barriers shown matched now leave it as it is. Make the pits again after (Pits from OpenStreetMap).<br>"
				+ "Without it, the curbs, run-offs, side surfaces and walls the import gives can go over the pits.</html>");
			buttons.add(deletePitsCheck);
		}
		buttons.add(close);
		buttons.add(applyButton);

		JPanel content = new JPanel(new BorderLayout(0, 8));
		content.setBorder(BorderFactory.createEmptyBorder(10, 10, 6, 10));
		JPanel top = new JPanel(new BorderLayout());
		top.add(options, BorderLayout.WEST);
		content.add(top, BorderLayout.NORTH);
		content.add(new JScrollPane(summary), BorderLayout.CENTER);
		content.add(buttons, BorderLayout.SOUTH);
		setContentPane(content);

		downloadButton.addActionListener(e -> download());
		applyButton.addActionListener(e -> apply());
		close.addActionListener(e -> dispose());
		distanceField.addActionListener(e -> match());
		// a distance typed in and left, without Enter, counts too
		distanceField.addFocusListener(new java.awt.event.FocusAdapter()
		{
			@Override
			public void focusLost(java.awt.event.FocusEvent e)
			{
				match();
			}
		});
		wallsCheck.addActionListener(e ->
		{
			guardRailFenceCheck.setEnabled(wallsCheck.isSelected());
			if (heightOptionsEnabled != null)
				heightOptionsEnabled.run();
			match();
		});
		guardRailFenceCheck.addActionListener(e -> match());
		fencesCheck.addActionListener(e -> match());
		gapsCheck.addActionListener(e -> match());
		endsCheck.addActionListener(e -> match());
		applyButton.setEnabled(false);
		addWindowListener(new java.awt.event.WindowAdapter()
		{
			@Override
			public void windowClosed(java.awt.event.WindowEvent e)
			{
				if (worker != null)
					worker.cancel(true);
			}
		});

		pack();
		setResizable(true);
		// where it was last time (the editor keeps it in its preferences, like the other dialogs)
		utils.Project project = editorFrame.getProject();
		java.awt.Rectangle last = project == null || project.getBarrierDialogWidth() <= 0 || project.getBarrierDialogHeight() <= 0 ? null
			: new java.awt.Rectangle(project.getBarrierDialogX(), project.getBarrierDialogY(), project.getBarrierDialogWidth(),
				project.getBarrierDialogHeight());
		if (last != null && onScreen(last))
			setBounds(last);
		else
			setLocationRelativeTo(getOwner());

		// the ground's heights along the barriers, when the track's source folder has them
		features.readKeptHeights(features.keptHeightsFile(), available(heightsCheck));
		// the last download, when the track's source folder has it
		String read = features.readKept(features.keptFile());
		if (read != null)
		{
			downloadButton.setText("Download again");
			status.setText(read);
			match();
		}
	}

	/**
	 * The options as the project has them (Properties), the ones it doesn't have
	 * staying as they are. One the track can't have (not shown) is left off, and
	 * what's kept for it stays for when it can.
	 */
	private void loadOptions()
	{
		Properties p = Properties.getInstance();
		load(wallsCheck, p.getBarrierWalls());
		load(guardRailFenceCheck, p.getBarrierGuardRailFence());
		guardRailFenceCheck.setEnabled(wallsCheck.isSelected());
		load(fencesCheck, p.getBarrierFences());
		load(gapsCheck, p.getBarrierGaps());
		load(endsCheck, p.getBarrierEnds());
		load(positionsCheck, p.getBarrierSideWidths());
		endsCheck.setEnabled(positionsCheck.isSelected());
		load(heightsCheck, p.getBarrierSideHeights());
		load(fitCheck, p.getBarrierSplitHeights());
		if (!Double.isNaN(p.getBarrierSplitOff()))
			offField.setText(FeaturesImport.format(p.getBarrierSplitOff()).replaceFirst("\\.0$", ""));
		load(combineCheck, p.getBarrierInner());
		if (!Double.isNaN(p.getBarrierInnerGap()))
			innerGapField.setText(FeaturesImport.format(p.getBarrierInnerGap()).replaceFirst("\\.0$", ""));
		innerGapField.setEnabled(combineCheck.isSelected());
		if (!Double.isNaN(p.getTightTurnBlend()))
			tightBlendField.setText(FeaturesImport.format(p.getTightTurnBlend()).replaceFirst("\\.0$", ""));
		load(wallLevelCheck, p.getBarrierWallLevel());
		if (!Double.isNaN(p.getBarrierWallLevelNear()))
			wallNearField.setText(FeaturesImport.format(p.getBarrierWallLevelNear()).replaceFirst("\\.0$", ""));
		if (!Double.isNaN(p.getBarrierWallLevelOff()))
			wallOffField.setText(FeaturesImport.format(p.getBarrierWallLevelOff()).replaceFirst("\\.0$", ""));
		load(curbsCheck, p.getBarrierCurbs());
		load(surfacesCheck, p.getBarrierSideSurfaces());
		load(runoffsCheck, p.getBarrierRunoffs());
		load(buildingsCheck, p.getBarrierBuildings());
		load(treesCheck, p.getBarrierTrees());
		if (!Double.isNaN(p.getForestSpacing()))
			forestField.setText(FeaturesImport.format(p.getForestSpacing()).replaceFirst("\\.0$", ""));
		forestField.setEnabled(treesCheck.isSelected());
		if (heightOptionsEnabled != null)
			heightOptionsEnabled.run();
	}

	private void load(JCheckBox check, Boolean saved)
	{
		if (saved != null && available(check))
			check.setSelected(saved);
	}

	/**
	 * Whether the track can have an option (FeaturesImport.available).
	 *
	 * @param check its check box
	 * @return whether it can
	 */
	private boolean available(JCheckBox check)
	{
		return FeaturesImport.available(editorFrame, name(check));
	}

	/**
	 * Keeps the options in the project (Properties, FeaturesImport.keepOptions): each
	 * one the track can have, and the project is modified when one changes.
	 */
	private void saveOptions()
	{
		if (features.keepOptions())
			editorFrame.documentIsModified = true;
	}

	/** @return how far apart the woods' trees are: the field's, CLOSEST_FOREST_SPACING at the least (the default when it isn't a number), m */
	private double forestSpacing()
	{
		try
		{
			double d = Double.parseDouble(forestField.getText().trim());
			return d > 0 ? Math.max(utils.Properties.CLOSEST_FOREST_SPACING, d) : utils.Properties.DEFAULT_FOREST_SPACING;
		}
		catch (NumberFormatException e)
		{
			return utils.Properties.DEFAULT_FOREST_SPACING;
		}
	}

	/**
	 * Whether an option is on at first (FeaturesImport.defaultOn).
	 *
	 * @param check its check box
	 * @return whether it's on when the project keeps nothing for it
	 */
	private boolean defaultOn(JCheckBox check)
	{
		return FeaturesImport.defaultOn(editorFrame, name(check));
	}

	/**
	 * A control's name.
	 *
	 * @param control one of the dialog's controls
	 * @return the name of the dialog's field that holds it
	 */
	private String name(java.awt.Component control)
	{
		for (java.lang.reflect.Field field : OsmFeaturesDialog.class.getDeclaredFields())
		{
			try
			{
				if (java.awt.Component.class.isAssignableFrom(field.getType()) && field.get(this) == control)
					return field.getName();
			}
			catch (IllegalAccessException e)
			{
				// (its own fields can be read)
			}
		}
		throw new IllegalArgumentException("not one of the dialog's controls: " + control);
	}

	/** Keeps where it is and how big for next time, however it closes, and its options in the project. */
	@Override
	public void dispose()
	{
		saveOptions();
		utils.Project project = editorFrame.getProject();
		if (project != null && isShowing())
		{
			project.setBarrierDialogX(getX());
			project.setBarrierDialogY(getY());
			project.setBarrierDialogWidth(getWidth());
			project.setBarrierDialogHeight(getHeight());
		}
		super.dispose();
	}

	/** @return whether enough of the place is on a screen to take hold of: a screen may be gone since */
	static boolean onScreen(java.awt.Rectangle r)
	{
		for (java.awt.GraphicsDevice d : java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
		{
			java.awt.Rectangle s = d.getDefaultConfiguration().getBounds().intersection(r);
			if (s.width >= 100 && s.height >= 50)
				return true;
		}
		return false;
	}

	/**
	 * Turns the track widths from the outline off for this track, for next time: its
	 * edges were edited by hand, and the outline's widths would replace them.
	 */
	public static void trackEdgesEdited()
	{
		Properties.getInstance().setBarrierTrackWidths(false);
	}

	/**
	 * @return the preference for the track widths from the outline for the track open
	 *         now, by its folder (the editor's preferences, not the track's files): a
	 *         track that has none is new, and has them
	 */
	private static String widthsPref()
	{
		String path = utils.Properties.getInstance().getPath();
		String folder = path == null || path.isEmpty() ? "" : new java.io.File(path).getAbsoluteFile().toString().toLowerCase(Locale.ROOT);
		return WIDTHS_PREF + "." + Integer.toHexString(folder.hashCode());
	}

	/** @return why the track can't have barriers from OpenStreetMap, or null */
	public static String problem(EditorFrame editorFrame)
	{
		return BackgroundImageDialog.problem(editorFrame);
	}

	/**
	 * After an import: the track is built again with the barriers' ends as
	 * segment ends, once the barriers are here, instead of splitting segments.
	 *
	 * @param rebuild fits the track again (Fit again), or null when it can't be
	 * @param noRebuild why it can't be, or null
	 * @param now fitted again at the next match, without asking (just imported)
	 */
	public void setRebuild(FeaturesImport.Rebuild rebuild, String noRebuild, boolean now)
	{
		features.refit = rebuild;
		features.rebuild = now ? rebuild : null;
		boolean can = rebuild != null;
		zippedCombo.setEnabled(can);
		zippedTolField.setEnabled(can && ((utils.TrackFitter.Zipped) zippedCombo.getSelectedItem()).refits());
		refitButton.setEnabled(can);
		String why = can ? null : noRebuild != null ? noRebuild : "The track can only be fitted again when it was imported from OpenStreetMap.";
		features.noRefit = why;
		zippedLabel.setToolTipText(why != null ? why : zippedCombo.getToolTipText());
		refitButton.setToolTipText(why != null ? why
			: "<html>Fits the track again as it was imported (what the import kept in the track's source folder, and the center line's spline),<br>"
				+ "with its segments ending where the barriers, kerbs and run-offs end, and the corners whose sides are zipped fitted as chosen.<br>"
				+ "The track's segments are made again: Apply then puts the features on them. One undo step.</html>");
		if (!can)
			zippedCombo.setToolTipText(why);
	}

	/** Downloads straight away: after an import, where there's nothing to choose first. */
	public void downloadNow()
	{
		if (features.barriers == null)
			download();
	}

	private void download()
	{
		if (worker != null)
			return;
		final FeaturesImport.Download download = features.download(buildingsCheck.isSelected(), treesCheck.isSelected());
		// the Overpass server searches first, then answers: while it searches
		// there's only the time to show, then what has arrived
		final long started = download.started;
		final long[] arrived = { -1, 0 };
		final javax.swing.Timer clock = new javax.swing.Timer(250, null);
		clock.addActionListener(e -> {
			long seconds = (System.currentTimeMillis() - started) / 1000;
			String again = arrived[1] > 0 ? String.format(Locale.US, " (try %d)", arrived[1] + 1) : "";
			status.setText(arrived[0] < 0 ? String.format(Locale.US, "Waiting for OpenStreetMap to find the barriers%s... %d s", again, seconds)
				: String.format(Locale.US, "Downloading from OpenStreetMap%s... %,d KB, %d s", again, arrived[0] / 1024, seconds));
		});
		clock.setInitialDelay(0);
		clock.start();
		downloadButton.setEnabled(false);
		applyButton.setEnabled(false);
		worker = new SwingWorker<String, Void>()
		{
			@Override
			protected String doInBackground() throws Exception
			{
				return download.get((bytes, attempt) -> {
					if (attempt != arrived[1])
						arrived[0] = -1;
					arrived[1] = attempt;
					if (bytes > 0)
						arrived[0] = bytes;
				});
			}

			@Override
			protected void done()
			{
				clock.stop();
				worker = null;
				downloadButton.setEnabled(true);
				int tries = (int) arrived[1] + 1;
				if (isCancelled())
				{
					features.notDownloaded(download, tries, "stopped");
					return;
				}
				try
				{
					String said = features.downloaded(download, get(), tries);
					downloadButton.setText("Download again");
					status.setText(said);
					// the 2D view draws what was downloaded, when it's showing them
					editorFrame.osmDownloaded();
					match();
				}
				catch (InterruptedException | ExecutionException | IOException e)
				{
					Throwable t = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
					status.setText("<html><span style='color:#a32d2d'>Can't download the barriers: "
						+ (t.getMessage() == null ? t.toString() : t.getMessage()) + "</span></html>");
					features.notDownloaded(download, tries, "failed: " + (t.getMessage() == null ? t.toString() : t.getMessage()));
				}
			}
		};
		worker.execute();
	}

	/**
	 * @return the buildings' stats for the summary: the ones wholly within the
	 *         terrain border (the track's bounds and its border margin, where trackgen
	 *         builds terrain); empty when there are none and Buildings is off
	 */
	private String buildingStats()
	{
		return buildingsOnly() + poleStats() + treeStats();
	}

	/** @return the towers and poles for the summary: how many of each kind, the tallest and the power lines; empty for none */
	private String poleStats()
	{
		// the ones within the terrain's border, as the buildings
		gui.view.CircuitView view = editorFrame.getCircuitView();
		utils.geo.Poles.Found poles = view != null ? features.poles.within(view.terrainBorder()) : features.poles;
		int outside = features.poles.poles.size() + features.poles.boards.size() - poles.poles.size() - poles.boards.size();
		if (poles.poles.isEmpty() && poles.boards.isEmpty())
			return features.poles.poles.isEmpty() && features.poles.boards.isEmpty() ? ""
				: String.format(Locale.US, "\n\nTowers, poles and advertising: none within the terrain border (%d in the download are outside it)", outside);
		java.util.Map<utils.geo.Poles.Kind, Integer> kinds = new java.util.EnumMap<utils.geo.Poles.Kind, Integer>(utils.geo.Poles.Kind.class);
		utils.geo.Poles.Placed tallest = null;
		int tagged = 0;
		for (utils.geo.Poles.Placed p : poles.poles)
		{
			kinds.merge(p.kind, 1, Integer::sum);
			if (!p.defaultHeight)
			{
				tagged++;
				if (tallest == null || p.height > tallest.height)
					tallest = p;
			}
		}
		StringBuilder text = new StringBuilder(String.format(Locale.US, "\n\nTowers and poles within the terrain border (%d more towers, poles and boards "
			+ "in the download are outside it): %d", outside, poles.poles.size()));
		String sep = " (";
		for (java.util.Map.Entry<utils.geo.Poles.Kind, Integer> k : kinds.entrySet())
		{
			text.append(sep).append(k.getValue()).append(' ').append(k.getKey().label).append(k.getValue() == 1 ? "" : "s");
			sep = ", ";
		}
		if (!kinds.isEmpty())
			text.append(')');
		text.append(String.format(Locale.US, ", %d with OpenStreetMap's height%s", tagged, tallest != null ? " (tallest: " + tallest.label() + ")" : ""));
		if (!poles.lines.isEmpty())
			text.append(String.format(Locale.US, "; %d power line%s", poles.lines.size(), poles.lines.size() == 1 ? "" : "s"));
		if (!poles.boards.isEmpty())
		{
			java.util.Map<utils.geo.Poles.BoardKind, Integer> boards = new java.util.EnumMap<utils.geo.Poles.BoardKind, Integer>(utils.geo.Poles.BoardKind.class);
			for (utils.geo.Poles.Board b : poles.boards)
				boards.merge(b.kind, 1, Integer::sum);
			text.append("\nAdvertising and gantries:");
			String between = " ";
			for (java.util.Map.Entry<utils.geo.Poles.BoardKind, Integer> k : boards.entrySet())
			{
				String label = k.getKey().label;
				text.append(between).append(k.getValue()).append(' ')
					.append(k.getValue() == 1 ? label : k.getKey() == utils.geo.Poles.BoardKind.GANTRY ? "gantries" : label + "s");
				between = ", ";
			}
		}
		return text.toString();
	}

	/**
	 * @return the trees' stats for the summary: how many within the terrain border,
	 *         single and in rows, conifers, and how many heights are tagged
	 */
	private String treeStats()
	{
		String woodStats = features.woods.isEmpty() ? "" : String.format(Locale.US, "\n  %d wood%s, filled with a tree every %s m (made up: 15 to 25 m high)",
			features.woods.size(), features.woods.size() == 1 ? "" : "s", FeaturesImport.format(forestSpacing()).replaceFirst("\\.0$", ""));
		if (features.trees.isEmpty())
			return !features.woods.isEmpty() ? "\n\nTrees:" + woodStats
				: treesCheck.isSelected() ? "\n\nTrees: the download has none. One from before the Trees option has none: Download again." : "";
		gui.view.CircuitView view = editorFrame.getCircuitView();
		List<utils.geo.Trees.Placed> inside = view != null ? view.osmTreesInside(features.trees) : features.trees;
		int rows = 0, conifers = 0, tagged = 0;
		double tallest = 0;
		java.util.Set<utils.geo.Trees.Row> rowSet = new java.util.HashSet<utils.geo.Trees.Row>();
		for (utils.geo.Trees.Placed t : inside)
		{
			if (t.row != null)
			{
				rows++;
				rowSet.add(t.row);
			}
			if (t.conifer)
				conifers++;
			if (t.tagged)
			{
				tagged++;
				tallest = Math.max(tallest, t.height);
			}
		}
		return String.format(Locale.US, "\n\nTrees within the terrain border (%d more in the download are outside it):\n  %d single trees, %d in %d row%s "
			+ "(one every %.0f m)\n  %d conifers\n  Heights: %d tagged%s, the others %.0f m", features.trees.size() - inside.size(), inside.size() - rows, rows,
			rowSet.size(), rowSet.size() == 1 ? "" : "s", utils.geo.Trees.ROW_SPACING, conifers, tagged,
			tagged > 0 ? String.format(Locale.US, " (tallest %.0f m)", tallest) : "", utils.geo.Trees.DEFAULT_HEIGHT) + woodStats;
	}

	private String buildingsOnly()
	{
		if (features.buildings.isEmpty())
			return buildingsCheck.isSelected()
				? "\n\nBuildings: the download has none. One from before the Buildings option has none: Download again." : "";
		gui.view.CircuitView view = editorFrame.getCircuitView();
		List<gui.view.CircuitView.OsmBuilding> all = new ArrayList<gui.view.CircuitView.OsmBuilding>();
		for (FeaturesImport.PlacedBuilding b : features.buildings)
			all.add(new gui.view.CircuitView.OsmBuilding(b.source, b.lines));
		List<gui.view.CircuitView.OsmBuilding> inside = view != null ? view.osmBuildingsInside(all) : all;
		StringBuilder text = new StringBuilder(String.format(Locale.US,
			"\n\nBuildings within the terrain border (the track's bounds and its border margin; %d more in the download are outside it):",
			features.buildings.size() - inside.size()));
		for (String line : gui.view.CircuitView.osmBuildingStats(inside))
			text.append("\n  ").append(line);
		return text.toString();
	}

	/**
	 * Barriers in front of another barrier (inner barriers, see combine): out from the
	 * road, each barrier no further out than a narrow run-off reaches (a border is a
	 * curb's or a narrow run-off's) with another no more than the gap (innerGapField)
	 * behind it.
	 * CSR, experimental: every one is a strip in the border (a wall touching a fence one
	 * wall with a catch fence on its back), the side on to the first barrier with none
	 * that near behind it; a standard track's border is at most one wall from the road's
	 * edge, so only a wall there, the nearest barrier, is its border, the side on to the
	 * barrier behind it. Any other barrier in front of another stays the side's barrier,
	 * the ones behind it left out (a standard track's border can't hold it).
	 */
	private final JCheckBox	combineCheck	= new JCheckBox("Barriers in front of another barrier no more than", true);
	/** how far each side of a tight turn the barrier it brings in is blended, m (one width all round only) */
	private final JTextField	tightBlendField	= new JTextField(FeaturesImport.format(utils.circuit.TightTurnBlend.LENGTH).replaceFirst("\\.0$", ""), 3);
	private final JTextField	innerGapField	= new JTextField(FeaturesImport.format(FeaturesImport.INNER_GAP).replaceFirst("\\.0$", ""), 3);

	/** @return how far behind a barrier the next one out can be for the barrier to be in front of it (inner), m */
	private double innerGap()
	{
		return positive(innerGapField, FeaturesImport.INNER_GAP);
	}

	/** @return how far each side of a tight turn the barrier it brings in is blended, m; 0 for a step */
	private double tightTurnBlend()
	{
		try
		{
			double v = Double.parseDouble(tightBlendField.getText().trim());
			return v >= 0 && v <= utils.circuit.TightTurnBlend.MOST ? v : utils.circuit.TightTurnBlend.LENGTH;
		}
		catch (NumberFormatException e)
		{
			return utils.circuit.TightTurnBlend.LENGTH;
		}
	}

	/** Finds the sides that follow the barriers chosen (FeaturesImport.match), and shows it. */
	private void match()
	{
		FeaturesImport.Matched found = features.match();
		if (found == null)
			return;
		int[] counts = found.counts;
		boolean rebuilt = found.rebuilt, refitted = found.refitted;
		StringBuilder text = new StringBuilder();
		if (rebuilt)
			text.append("The track was imported again with its segments ending where the barriers"
				+ (features.road != null && features.road.hasKerbs && curbsCheck.isSelected() ? ", kerbs" : "")
				+ (features.road != null && features.road.hasRunoffs && runoffsCheck.isSelected() ? ", run-offs" : "") + " end"
				+ (refitted ? ", and the corners whose sides are zipped fitted as " + features.refittedAs.toString().toLowerCase(java.util.Locale.ROOT) : "") + ".\n\n");
		text.append(String.format(Locale.US, "OpenStreetMap has %d walls and the like and %d fences here (%s).\n\n", counts[0], counts[1], features.kinds()));
		text.append(BarrierSides.summary(features.plan, features.lines.size()));
		if (features.combined(0) > 0 || features.combined(1) > 0)
			text.append(String.format(Locale.US, "\n\nBarriers in front of another barrier: %d m on the left, %d m on the right, %s, the side on to the barrier beyond.",
				features.combined(0), features.combined(1), editorFrame.getVariableBorderWidth()
					? "each built in the border where it is (a wall touching a fence as one wall with the fence on its back)"
					: "walls at the road's edge built as the border"));
		if (!positionsCheck.isSelected())
			text.append("\n\nOnly the barriers' types go on the sides: their widths stay as they are, and no segment is split for barriers.");
		if (editorFrame.getVariableBorderWidth())
			text.append(String.format(Locale.US, "\n\nOpenStreetMap has %d kerb%s here, and %s.", features.kerbs.size(), features.kerbs.size() == 1 ? "" : "s",
				features.outlines.isEmpty() ? "no outline of the track's surface" : "the outline of the track's surface"));
		else if (curbsCheck.isSelected())
			text.append(String.format(Locale.US, "\n\nOpenStreetMap has %d kerb%s here.", features.kerbs.size(), features.kerbs.size() == 1 ? "" : "s"));
		if (features.road != null && widthsCheck.isSelected() && features.road.hasKerbOutline)
			text.append(String.format(Locale.US, "\nTrack widths: the outline gives both at %d of %d segment ends%s%s.", features.road.outlined,
				features.road.halves.length - 1, features.road.refused > 0 ? String.format(Locale.US, " (%d width%s too far from the track's, left out)",
					features.road.refused, features.road.refused == 1 ? "" : "s") : "",
				features.splinesFrom != null ? ", measured to " + features.splinesFrom : ""));
		if (features.road != null && curbsCheck.isSelected() && features.road.hasKerbs)
			text.append(String.format(Locale.US, "\nCurbs: %d segment side%s%s, split where kerbs start and end.", features.road.curbs.size(),
				features.road.curbs.size() == 1 ? "" : "s", editorFrame.getVariableBorderWidth() ? "" : " (one width along each segment)"));
		if (surfacesCheck.isSelected())
		{
			java.util.Map<String, Integer> bySurface = new java.util.TreeMap<String, Integer>();
			for (Barriers.SurfaceArea a : features.grounds)
				bySurface.merge(a.surface, 1, Integer::sum);
			text.append(features.grounds.isEmpty() ? "\n\nOpenStreetMap has no areas of grass, sand or gravel here."
				: "\n\nOpenStreetMap has " + features.grounds.size() + " area" + (features.grounds.size() == 1 ? "" : "s") + " of ground here " + bySurface
					+ ": the sides get the surface most of each is on, once the barriers give them their widths.");
		}
		if (marshalCheck.isSelected())
			text.append(features.marshalPosts.isEmpty() ? "\n\nOpenStreetMap has no marshal posts here."
				: "\n\nOpenStreetMap has " + features.marshalPosts.size() + " marshal post" + (features.marshalPosts.size() == 1 ? "" : "s")
					+ " here: each gets an object of the type \"" + utils.circuit.MarshalPosts.TYPE + "\".");
		if (runoffsCheck.isSelected())
		{
			java.util.Map<String, Integer> bySurface = new java.util.TreeMap<String, Integer>();
			for (Barriers.Runoff r : features.runoffs)
				bySurface.merge(r.surface == null ? "asphalt" : r.surface, 1, Integer::sum);
			text.append(features.runoffs.isEmpty() ? "\n\nOpenStreetMap has no run-off areas here."
				: "\n\nOpenStreetMap has " + features.runoffs.size() + " run-off area" + (features.runoffs.size() == 1 ? "" : "s") + " here " + bySurface
					+ ": segments are split where they start and end (the sides don't get their surface).");
			if (!editorFrame.getVariableTrackWidth())
				text.append(" No run-off becomes a border: that needs CSR with the experimental variable widths preference on, and a version 4 track.");
			else if (!RoadSurface.runoffBordersAllowed(editorFrame))
				text.append(" No run-off becomes a border: the road is one width all round (no widths of its own from OpenStreetMap's outline).");
			else if (features.road != null)
			{
				if (!features.road.runoffBorders.isEmpty())
				{
					int withCurb = 0;
					for (RoadSurface.RunoffBorder r : features.road.runoffBorders)
						if (r.hasCurb())
							withCurb++;
					text.append(String.format(Locale.US, " %d segment side%s narrow run-off along the road: %s border%s it (%d with the kerb between as its curb).",
						features.road.runoffBorders.size(), features.road.runoffBorders.size() == 1 ? " has a" : "s have a", features.road.runoffBorders.size() == 1 ? "its" : "their",
						features.road.runoffBorders.size() == 1 ? " becomes" : "s become", withCurb));
				}
				else
					text.append(" No run-off becomes a border.");
				text.append(FeaturesImport.runoffBorderStats(features.road));
			}
		}
		if (endsCheck.isSelected() || features.roadChanges())
		{
			int splits = features.cuts().size();
			text.append(splits == 0 ? "\nEvery barrier ends at a segment end already."
				: String.format(Locale.US, "\n%d segment%s split where barriers end or start.", splits, splits == 1 ? " is" : "s are"));
		}
		if (features.plan.changes.isEmpty())
		{
			text.append("\n\nNo side has a barrier beside it for most of a segment: nothing to change. "
				+ "If the barriers are further out than " + FeaturesImport.format(features.distance()) + " m, raise the distance.");
		}
		// the segments' list last, after the buildings and trees: it's the long part
		StringBuilder segmentList = new StringBuilder();
		if (!features.plan.changes.isEmpty())
		{
			segmentList.append("\n\nSegments:");
			for (BarrierSides.Change ch : features.plan.changes)
			{
				if (ch.filled)
					segmentList.append(String.format(Locale.US, "\n  %s %s: a hole in the barrier, %s across it, %s to %s m out", ch.segment.getName(),
						ch.right ? "right" : "left", ch.style == null ? "no barrier" : ch.style, FeaturesImport.format(ch.startWidth), FeaturesImport.format(ch.endWidth)));
				else if (ch.gap)
					segmentList.append(String.format(Locale.US, "\n  %s %s: %s", ch.segment.getName(), ch.right ? "right" : "left",
						ch.style == null ? "no barrier" : ch.style));
				else if (ch.foreign)
					// no barrier of its own: out to another part of the track's
					segmentList.append(String.format(Locale.US, "\n  %s %s: no barrier, out to another part's %s, %s to %s m out", ch.segment.getName(),
						ch.right ? "right" : "left", ch.startKind() != null ? ch.startKind() : "barrier",
						FeaturesImport.format(ch.startWidth), FeaturesImport.format(ch.endWidth)));
				else
					segmentList.append(String.format(Locale.US, "\n  %s %s: %s, %s to %s m out%s", ch.segment.getName(), ch.right ? "right" : "left",
						FeaturesImport.kindsOf(ch), FeaturesImport.format(ch.startWidth), FeaturesImport.format(ch.endWidth), ch.found < 0.95 ? String.format(Locale.US, " (%.0f%% of it)", ch.found * 100) : ""));
			}
		}
		text.append(buildingStats());
		text.append(segmentList);
		summary.setText(text.toString());
		summary.setCaretPosition(0);
		// not while the barriers or the ground's heights are downloading: the download
		// turns it back on when it's done
		applyButton.setEnabled(worker == null && features.canApply());
	}


	/**
	 * Applies the plan, once it's asked about the plan borders with no run-off beside
	 * them (FeaturesImport.askStaleRunoffs): with side heights, once the ground's
	 * heights along the barriers near the track are here (downloaded first when the
	 * track's folder doesn't have them all: FeaturesImport.heightsJob).
	 */
	private void apply()
	{
		if (features.plan == null || worker != null)
			return;
		if (!features.askStaleRunoffs())
			return;
		if (!heightsCheck.isSelected())
		{
			applyPlan(false);
			return;
		}
		final FeaturesImport.HeightsJob job = features.heightsJob();
		if (job.covered)
		{
			applyPlan(true);
			return;
		}
		final int[] asked = { 0 };
		downloadButton.setEnabled(false);
		applyButton.setEnabled(false);
		final DownloadClock clock = new DownloadClock(status::setText);
		clock.start("Getting the ground's heights along the barriers from " + job.source.name + "...");
		worker = new SwingWorker<String, Void>()
		{
			@Override
			protected String doInBackground() throws Exception
			{
				asked[0] = job.download((count, of) -> {
					clock.doing(String.format(Locale.US, "Getting the ground's heights along the barriers from %s... %d of %d", job.source.name, count, of));
					return !isCancelled();
				});
				return null;
			}

			@Override
			protected void done()
			{
				clock.stop();
				worker = null;
				downloadButton.setEnabled(true);
				applyButton.setEnabled(true);
				if (isCancelled())
				{
					features.heightsNotDownloaded(job, "stopped");
					return;
				}
				try
				{
					get();
					status.setText(features.heightsDownloaded(job, asked[0]));
					applyPlan(true);
				}
				catch (InterruptedException | ExecutionException e)
				{
					Throwable t = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
					status.setText("<html><span style='color:#a32d2d'>Can't get the ground's heights: "
						+ (t.getMessage() == null ? t.toString() : t.getMessage()) + "</span></html>");
					features.heightsNotDownloaded(job, "failed: " + (t.getMessage() == null ? t.toString() : t.getMessage()));
				}
			}
		};
		worker.execute();
	}

	/** @return how near the road a wall stands at its level: the field's, WALL_NEAR when it isn't a number above 0, m */
	private double wallNear()
	{
		return positive(wallNearField, FeaturesImport.WALL_NEAR);
	}

	/** @return how far off the road's level the ground at a wall near it may be: the field's, WALL_OFF when it isn't a number above 0, m */
	private double wallOff()
	{
		return positive(wallOffField, FeaturesImport.WALL_OFF);
	}

	/** @return the field's number when above 0, else the default */
	private static double positive(JTextField field, double otherwise)
	{
		try
		{
			double d = Double.parseDouble(field.getText().trim());
			return d > 0 ? d : otherwise;
		}
		catch (NumberFormatException e)
		{
			return otherwise;
		}
	}

	/** @return how the corners whose sides are zipped are fitted again */
	private utils.TrackFitter.Zipped zippedMode()
	{
		return (utils.TrackFitter.Zipped) zippedCombo.getSelectedItem();
	}

	/** @return how far a zipped corner's edges may be from the data's, m */
	private double zippedTolerance()
	{
		try
		{
			double d = Double.parseDouble(zippedTolField.getText().trim());
			return d > 0 ? d : new utils.TrackFitter.Options().zippedTolerance;
		}
		catch (NumberFormatException e)
		{
			return new utils.TrackFitter.Options().zippedTolerance;
		}
	}

	/** @return how far off the ground a side's edge may be before its segment is split: the field's, OFF when it isn't a number above 0, m */
	private double off()
	{
		try
		{
			double d = Double.parseDouble(offField.getText().trim());
			return d > 0 ? d : FeaturesImport.OFF;
		}
		catch (NumberFormatException e)
		{
			return FeaturesImport.OFF;
		}
	}

	/**
	 * Shows what applying is doing in the status line now: applying runs on the event
	 * thread, which doesn't paint until it's done.
	 */
	private void progress(String text)
	{
		status.setText(text);
		status.paintImmediately(0, 0, status.getWidth(), status.getHeight());
		if (editorFrame.getContentPane() instanceof javax.swing.JComponent)
		{
			// the track as it is so far, behind the dialog
			javax.swing.JComponent pane = (javax.swing.JComponent) editorFrame.getContentPane();
			pane.paintImmediately(0, 0, pane.getWidth(), pane.getHeight());
		}
	}

	/** Applies the plan, showing how far it has got and when it's done, the dialog busy meanwhile. */
	private void applyPlan(boolean withHeights)
	{
		if (features.plan == null)
			return;
		setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
		editorFrame.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
		applyButton.setEnabled(false);
		downloadButton.setEnabled(false);
		boolean done = false;
		try
		{
			features.checkBefore();
			done = features.apply(withHeights);
		}
		finally
		{
			setCursor(null);
			editorFrame.setCursor(null);
			applyButton.setEnabled(true);
			downloadButton.setEnabled(true);
		}
		if (done)
			dispose();
	}

	/**
	 * Shows what Apply did, with Save report next to OK (ReportDialog): the report
	 * kept in the track's reports folder (utils.Reports) is FeaturesImport.report's,
	 * with how it was imported (importSettings) and every value it used as a command
	 * file's section (importParameters).
	 *
	 * @param message what Apply did
	 * @param withHeights whether the sides' heights are the ground's at the barriers
	 */
	private void report(String message, boolean withHeights)
	{
		String name = features.reportName();
		String path = Properties.getInstance().getPath();
		String settings = importSettings(), parameters = importParameters(withHeights);
		FeaturesImport.Report report = features.report(message, withHeights, settings, parameters, view);
		String text = report.text;
		ReportDialog.show(this, TITLE, report.shown, JOptionPane.INFORMATION_MESSAGE, path, "OSM features import", name, () -> text);
	}

	/**
	 * Every value the last Apply used, as a command file's section
	 * (FeaturesImport.section, CommandSection): a control the section leaves out is
	 * named in a comment at the end, so it's not missed.
	 *
	 * @param withHeights whether the sides' heights are the ground's at the barriers
	 * @return the section, each line ending with a line break
	 */
	private String importParameters(boolean withHeights)
	{
		CommandSection section = new CommandSection(this, FeaturesImport.SECTION);
		features.section(new utils.CommandFile.Section()
		{
			@Override
			public void line(String name, Object value)
			{
				section.line(name, value);
			}

			@Override
			public void comment(String comment)
			{
				section.comment(comment);
			}

			@Override
			public void control(String name, String control, Object value)
			{
				section.covered(control);
				section.line(name, value);
			}

			@Override
			public void hidden(String... controls)
			{
				section.covered(controls);
			}
		}, view, withHeights);
		// what's shown, not values the import uses
		section.covered("summary", "status");
		return section.finish();
	}

	/**
	 * How the features were imported, for the report (FeaturesImport.settings).
	 *
	 * @return a line each
	 */
	private String importSettings()
	{
		return features.settings(view);
	}

	/** the options as the dialog shows them, for the report and its section */
	private final FeaturesImport.View	view	= new DialogView();

	/** the options as the dialog shows them: its controls */
	private final class DialogView implements FeaturesImport.View
	{
		/** The dialog's controls, as they are each time they're asked about. */
		DialogView()
		{
		}

		@Override
		public boolean shown(String control)
		{
			return OsmFeaturesDialog.this.shown(control(control));
		}

		@Override
		public boolean enabled(String control)
		{
			return control(control).isEnabled();
		}

		@Override
		public String label(String control)
		{
			return ((javax.swing.AbstractButton) control(control)).getText();
		}

		/**
		 * A control of the dialog's.
		 *
		 * @param name its field's name
		 * @return the control
		 */
		private java.awt.Component control(String name)
		{
			try
			{
				java.lang.reflect.Field field = OsmFeaturesDialog.class.getDeclaredField(name);
				field.setAccessible(true);
				return (java.awt.Component) field.get(OsmFeaturesDialog.this);
			}
			catch (ReflectiveOperationException e)
			{
				throw new IllegalArgumentException("no control " + name, e);
			}
		}
	}

	/** what the import needs from the dialog and the editor */
	private final class Host implements FeaturesImport.Host
	{
		/** The dialog's status line, the editor and its 2D view. */
		Host()
		{
		}

		@Override
		public void refresh()
		{
			editorFrame.refresh();
		}

		@Override
		public void progress(String text)
		{
			OsmFeaturesDialog.this.progress(text);
		}

		@Override
		public <T> T during(String text, java.util.function.Supplier<T> work)
		{
			String said = status.getText();
			OsmFeaturesDialog.this.progress(text);
			T got = work.get();
			status.setText(said);
			return got;
		}

		@Override
		public void modified()
		{
			editorFrame.documentIsModified = true;
		}

		@Override
		public void invisibleMatched()
		{
			editorFrame.invisibleBarriersMatched();
		}

		@Override
		public void busy(boolean busy)
		{
			setCursor(busy ? java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR) : null);
		}

		@Override
		public Boolean clearStaleRunoffs(List<String> names)
		{
			int shown = Math.min(names.size(), 12);
			StringBuilder list = new StringBuilder();
			for (int i = 0; i < shown; i++)
				list.append(i == 0 ? "" : ", ").append(names.get(i));
			if (names.size() > shown)
				list.append(String.format(Locale.US, " and %d more", names.size() - shown));
			String message = String.format(Locale.US,
				"%d segment side%s a plan border, but OpenStreetMap shows no narrow run-off beside %s:%n%s.%n%n"
					+ "%s may be a run-off's border from an import before, or one you set yourself.%n"
					+ "Clear %s? A curb inside one stays as its border; otherwise the side has none.%n%n"
					+ "Yes: clear %s.   No: leave %s as %s.",
				names.size(), names.size() == 1 ? " has" : "s have", names.size() == 1 ? "it" : "them", list,
				names.size() == 1 ? "It" : "Each", names.size() == 1 ? "it" : "them", names.size() == 1 ? "it" : "them",
				names.size() == 1 ? "it" : "them", names.size() == 1 ? "it is" : "they are");
			int answer = JOptionPane.showConfirmDialog(OsmFeaturesDialog.this, message, TITLE, JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
			if (answer != JOptionPane.YES_OPTION && answer != JOptionPane.NO_OPTION)
				return null;
			return answer == JOptionPane.YES_OPTION;
		}

		@Override
		public utils.undo.UndoInterface deletePits()
		{
			return utils.geo.PitLaneFit.deletePits(editorFrame, editorFrame::redrawCircuit);
		}

		@Override
		public void report(String message, boolean withHeights)
		{
			OsmFeaturesDialog.this.report(message, withHeights);
		}

		@Override
		public void failed(String message)
		{
			JOptionPane.showMessageDialog(OsmFeaturesDialog.this, message, TITLE, JOptionPane.ERROR_MESSAGE);
		}
	}

	/** the options as the dialog's controls have them now */
	private final class DialogOptions implements FeaturesImport.Options
	{
		/** The controls, read each time an option is asked for. */
		DialogOptions()
		{
		}

		@Override
		public double distance()
		{
			try
			{
				double d = Double.parseDouble(distanceField.getText().trim());
				return d > 0 ? Math.min(d, 500) : Double.NaN;
			}
			catch (NumberFormatException e)
			{
				return Double.NaN;
			}
		}

		@Override
		public boolean walls()
		{
			return wallsCheck.isSelected();
		}

		@Override
		public boolean guardRailFence()
		{
			return guardRailFenceCheck.isSelected();
		}

		@Override
		public boolean fences()
		{
			return fencesCheck.isSelected();
		}

		@Override
		public boolean gaps()
		{
			return gapsCheck.isSelected();
		}

		@Override
		public boolean ends()
		{
			return endsCheck.isSelected();
		}

		@Override
		public boolean positions()
		{
			return positionsCheck.isSelected();
		}

		@Override
		public boolean heights()
		{
			return heightsCheck.isSelected();
		}

		@Override
		public boolean fit()
		{
			return fitCheck.isSelected();
		}

		@Override
		public double off()
		{
			return OsmFeaturesDialog.this.off();
		}

		@Override
		public boolean wallLevel()
		{
			return wallLevelCheck.isSelected();
		}

		@Override
		public double wallNear()
		{
			return OsmFeaturesDialog.this.wallNear();
		}

		@Override
		public double wallOff()
		{
			return OsmFeaturesDialog.this.wallOff();
		}

		@Override
		public boolean combine()
		{
			return combineCheck.isSelected();
		}

		@Override
		public double innerGap()
		{
			return OsmFeaturesDialog.this.innerGap();
		}

		@Override
		public double tightTurnBlend()
		{
			return OsmFeaturesDialog.this.tightTurnBlend();
		}

		@Override
		public boolean widths()
		{
			return widthsCheck.isSelected();
		}

		@Override
		public boolean curbs()
		{
			return curbsCheck.isSelected();
		}

		@Override
		public boolean surfaces()
		{
			return surfacesCheck.isSelected();
		}

		@Override
		public boolean runoffs()
		{
			return runoffsCheck.isSelected();
		}

		@Override
		public boolean marshal()
		{
			return marshalCheck.isSelected();
		}

		@Override
		public boolean buildings()
		{
			return buildingsCheck.isSelected();
		}

		@Override
		public boolean trees()
		{
			return treesCheck.isSelected();
		}

		@Override
		public double forestSpacing()
		{
			return OsmFeaturesDialog.this.forestSpacing();
		}

		@Override
		public boolean deletePits()
		{
			return deletePitsCheck.isSelected();
		}

		@Override
		public utils.TrackFitter.Zipped zippedCorners()
		{
			return zippedMode();
		}

		@Override
		public double zippedTolerance()
		{
			return OsmFeaturesDialog.this.zippedTolerance();
		}
	}

	/**
	 * Whether a control can be seen in the dialog: it, and each row it's in, shown
	 * (some are only for some games, or CSR's experimental options).
	 *
	 * @param c a control
	 * @return whether it's shown
	 */
	private boolean shown(java.awt.Component c)
	{
		for (; c != null; c = c.getParent())
		{
			if (c == this)
				return true;
			if (!c.isVisible())
				return false;
		}
		return false;
	}

	/**
	 * An option as the report has it.
	 *
	 * @param check an option
	 * @return yes or no, and whether it's greyed out (the option it goes with is off,
	 *         or the track can't have it); null when it isn't shown
	 */
	private String setting(JCheckBox check)
	{
		if (!shown(check))
			return null;
		return (check.isSelected() ? "yes" : "no") + (check.isEnabled() ? "" : " (greyed out)");
	}
}
