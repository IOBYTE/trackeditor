package gui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
import utils.circuit.Georeference;
import utils.circuit.Point3D;
import utils.circuit.RoadSurface;
import utils.circuit.Segment;
import utils.geo.BarrierHeights;
import utils.geo.Barriers;
import utils.geo.ElevationSource;
import utils.geo.Raceways;
import utils.geo.Imagery;

/**
 * Sides from OpenStreetMap's barriers (Track > Features from OpenStreetMap, and
 * after a track import from OpenStreetMap): downloads the walls, guard rails, tyre walls and fences
 * around the track (where its Georeference puts it), finds which segments' sides
 * have one beside them, shows what it found, and on Apply gives those sides their
 * widths and barrier (see BarrierSides). The download is kept in the track's source folder, to find
 * again without it.
 */
public class OsmFeaturesDialog extends JDialog
{
	private static final long		serialVersionUID	= 1L;
	private static final String		TITLE				= "Features from OpenStreetMap";
	/** the download kept in the track's source folder */
	public static final String		SAVED				= "osm_barriers.json";

	private final EditorFrame		editorFrame;
	/** the track's frame on the earth, as its georeference is (imported again, the track's start can move) */
	private Imagery.Frame			frame;
	/**
	 * the outline's edges as smoothing splines in the track's frame, for the track's
	 * widths: the import's (utils.geo.RacewaySplines.SAVED in the source folder), else
	 * made from the download's outline (edgeSplines); null until asked for
	 */
	private utils.geo.SmoothingSpline.Index	splineEdges;
	/** where splineEdges are from, for the summary; null when the outline's lines are used */
	private String					splinesFrom;
	/** whether splineEdges has been worked out for the frame and outline as they are */
	private boolean					splinesDone;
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
	private final JTextField		forestField			= new JTextField(format(utils.Properties.DEFAULT_FOREST_SPACING).replaceFirst("\\.0$", ""), 3);
	/** the areas of ground with a surface in the download (grass, sand, gravel) */
	private List<Barriers.SurfaceArea>	grounds			= new ArrayList<Barriers.SurfaceArea>();
	private List<Barriers.Runoff>		runoffs			= new ArrayList<Barriers.Runoff>();
	/** the kerbs and the outline of the track's surface in the download (CSR, experimental) */
	private List<Barriers.Kerb>		kerbs				= new ArrayList<Barriers.Kerb>();
	/** the marshal posts OpenStreetMap has (motorsport=marshal_post) */
	private List<Barriers.MarshalPost>	marshalPosts		= new ArrayList<Barriers.MarshalPost>();
	/** the features' download as read (readRoad), for the pits' buildings and wall */
	private String					featuresJson;
	private List<Raceways.Outline>	outlines			= new ArrayList<Raceways.Outline>();
	/** what the outline and the kerbs give the track, null when they can't (not CSR, experimental) */
	private RoadSurface.Plan		road;
	/**
	 * whether the import clears the plan borders with no run-off beside them now
	 * (RoadSurface.staleRunoffBorders): asked when Import is clicked, as the file
	 * doesn't say whether they're run-offs' from an import before or the user's own
	 */
	private boolean					clearStaleRunoffs	= true;
	/** how many sides' plan borders this import cleared (clearStaleRunoffs) */
	private int						runoffsCleared;
	/** how far off the ground a side's edge may be when the field has no number, m */
	private static final double		OFF					= 0.25;
	/**
	 * walls at the road's level: no further from the road's edge than this, m, where
	 * the ground at them is no further off the road's edge's height than this, m (the
	 * fields' defaults). The elevation source's points (1 m apart at the best) fall
	 * either side of a wall a few tenths of a meter thick, so the ground on its line can
	 * be what's behind it (a pit lane, a car park) rather than the strip beside the road
	 */
	private static final double		WALL_NEAR			= 3, WALL_OFF = 1;
	/** the barriers that stand at the road's level (Barriers.kind): walls, not a retaining wall (it holds up a difference) */
	private static final java.util.Set<String>	LEVEL_KINDS	= new java.util.HashSet<String>(
		java.util.Arrays.asList("wall", "concrete barrier", "stone wall", "noise barrier"));
	/** where the dialog keeps the widths option between times */
	private static final java.util.prefs.Preferences	PREFERENCES	= java.util.prefs.Preferences.userNodeForPackage(OsmFeaturesDialog.class);
	private static final String		WIDTHS_PREF			= "BarrierDialogTrackWidths";
	/** how long each piece of a segment split for the ground has to be, m */
	private static final double		MIN_PIECE			= 2;
	/** how many times the sides are compared with the ground and split at most */
	private static final int		FIT_ROUNDS			= 12;
	/** the barriers chosen, in the editor's frame, as the plan was made with them */
	private List<BarrierSides.Line>	lines				= null;
	/** the same barriers, as OpenStreetMap has them */
	private List<Barriers.Barrier>	chosen				= null;
	/** the ground's heights along the barriers, kept in the track's source folder (null until there are some) */
	private BarrierHeights			heights;
	/** a barrier further from the track than the distance and this is left out of the heights, m */
	private static final double		HEIGHTS_MARGIN		= 20;
	/** the most a side's outer corner may be from a barrier and take the ground's height there, m */
	private static final double		ON_BARRIER			= 2;
	/** a segment end nearer a barrier's end than this is left where it is, m */
	private static final double		NEAR_END			= gui.view.SegmentCuts.NEAR_END;
	/**
	 * a segment end already this near an end asked for is used rather than splitting
	 * again, m: importing again, the kerbs' and run-offs' ends come out a sample or two
	 * (RoadSurface.SAMPLE) from where they did, as the segments and the track's widths
	 * the last import made move the samples and the borders' tapers, and each import
	 * would add a sliver of a segment beside the last one's end
	 */
	private static final double		KEEP_END			= gui.view.SegmentCuts.KEEP_END;
	/** how many times at most an imported track is built again for the barriers' ends */
	private static final int		REBUILDS			= 4;
	private final JButton			downloadButton		= new JButton("Download");
	/** how the corners whose sides are zipped are fitted when the track is fitted again (TrackFitter.Options.zippedCorners) */
	private final javax.swing.JComboBox<utils.TrackFitter.Zipped>	zippedCombo	= new javax.swing.JComboBox<utils.TrackFitter.Zipped>(
		utils.TrackFitter.Zipped.values());
	private final JTextField		zippedTolField		= new JTextField(format(new utils.TrackFitter.Options().zippedTolerance).replaceFirst("\\.0$", ""), 3);
	private final JButton			refitButton			= new JButton("Fit again");
	private final JLabel			zippedLabel			= new JLabel("Zipped corners ");
	private final JLabel			status				= new JLabel(" ");
	private final JTextArea			summary				= new JTextArea(14, 56);
	private final JButton			applyButton			= new JButton("Apply");

	private List<Barriers.Barrier>	barriers;
	/** the download's buildings in the track's frame (none when it was downloaded without them) */
	private List<gui.view.CircuitView.OsmBuilding>	buildings	= new ArrayList<gui.view.CircuitView.OsmBuilding>();
	/** the download's trees, where they stand in the track's frame (see readBuildings) */
	private List<utils.geo.Trees.Placed>			trees		= new ArrayList<utils.geo.Trees.Placed>();
	/** the download's towers, poles and power lines (see readBuildings) */
	private utils.geo.Poles.Found					poles		= new utils.geo.Poles.Found();
	/** the download's woods (see readBuildings) */
	private List<utils.geo.Trees.Wood>				woods		= new ArrayList<utils.geo.Trees.Wood>();
	private BarrierSides.Plan		plan;
	private SwingWorker<String, Void>	worker;
	/**
	 * builds the track again with segments that end where barriers end (m along
	 * it, then where the segments start), once, when it's just been imported: true when it did
	 */
	private Rebuild									rebuild;
	/** fits the track again (from the import just made, or what a saved one's import kept), whenever asked (Fit again); null when it can't be */
	private Rebuild									refit;
	/** how the track was fitted again last: the zipped corners' setting, for the summary */
	private utils.TrackFitter.Zipped				refittedAs;

	/**
	 * The track fitted again from its OpenStreetMap import (EditorFrame.rebuildImported
	 * just after it, EditorFrame.savedRefit from what the import kept).
	 */
	public interface Rebuild
	{
		/**
		 * @param breaks where segments are to end, m along the track as it is
		 * @param starts where its segments start along it, and the lap's length last, m
		 * @param zipped where the sides are zipped (TrackFitter.Options.zipped), from
		 *            and to, m along the track as it is
		 * @param corners how the corners whose sides are zipped are fitted
		 * @param tolerance how far their edges may be from the data's, m
		 * @return whether it was built again
		 */
		boolean test(double[] breaks, double[] starts, double[] zipped, utils.TrackFitter.Zipped corners, double tolerance);
	}

	public OsmFeaturesDialog(EditorFrame editorFrame)
	{
		this(editorFrame, editorFrame);
	}

	/** @param owner the window it is in front of: the editor's, or another for a test */
	OsmFeaturesDialog(java.awt.Window owner, EditorFrame editorFrame)
	{
		super(owner, TITLE, ModalityType.APPLICATION_MODAL);
		this.editorFrame = editorFrame;
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		Georeference geo = editorFrame.getTrackData().getGeoreference();
		frame = new Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());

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
		distanceField.setText(format(Properties.getInstance().getBarrierDistance()).replaceFirst("\\.0$", ""));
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
		combineCheck.setAlignmentX(0);
		wallOptions.add(combineCheck);
		// (a wall inside the border: CSR's experimental variable widths)
		combineCheck.setVisible(editorFrame.getVariableBorderWidth());
		combineCheck.setToolTipText("<html>Where OpenStreetMap has a wall and a fence touching (the fence within " + COMBINE_TOUCH + " m of the wall's face) off the road's edge,<br>"
			+ "and another barrier further out: the border is a run-off out to past the wall, the wall in it with the fence on its back,<br>"
			+ "and the side goes on to the barrier beyond. Stretches " + (int) COMBINE_LENGTH + " m long at least.</html>");
		combineCheck.addActionListener(e -> match());
		wallOptions.add(javax.swing.Box.createVerticalStrut(4));
		wallOptions.add(wallRow);
		options.add(wallOptions, c);
		// (with the side heights it sets: CSR's experimental variable widths)
		wallRow.setVisible(editorFrame.getVariableBorderWidth());
		c.insets = new Insets(2, 0, 2, 8);
		guardRailFenceCheck.setToolTipText("<html>Builds OpenStreetMap's guard rails as the catch fence on them, " + format(Barriers.profile(Barriers.GUARD_RAIL_FENCE).height).replaceFirst("\\.0$", "")
			+ " m high,<br>for a track where OpenStreetMap has the rail but not the fence. Kept in the project.</html>");
		c.gridy = 3;
		options.add(fencesCheck, c);
		c.gridy = 4;
		options.add(gapsCheck, c);
		String gapStyle = BarrierSides.gapStyle(editorFrame);
		if (gapStyle == null)
		{
			gapsCheck.setSelected(false);
			gapsCheck.setEnabled(false);
			gapsCheck.setToolTipText("TORCS builds every barrier style but a fence as a wall, and a fence is a barrier too: its sides keep their barriers");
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
			+ "is furthest off the ground (no piece shorter than " + format(MIN_PIECE).replaceFirst("\\.0$", "") + " m), and again until no edge is further off than this.</html>");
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
				+ format(RoadSurface.KERB_LINE_WIDTH).replaceFirst("\\.0$", "") + " m),<br>and segments are split where kerbs start and end. "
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
				+ "A width more than " + format(RoadSurface.MAX_CHANGE).replaceFirst("\\.0$", "") + " m from the track's is left out: it's another road's outline.<br>"
				+ "It replaces track edges edited by hand (View, Edit track edges), so editing them turns it off for the track.<br>"
				+ "It's on for a new track, and stays as you leave it for each track (kept in the project).</html>");
			curbsCheck.setToolTipText("<html>Where OpenStreetMap has a kerb beside the road's edge (raceway=kerb, motorsport=kerb, barrier=kerb),<br>"
				+ "the side's border is a curb as wide as the kerb "
				+ (editorFrame.getVariableBorderWidth() ? "at the segment's start and end" : "(its widest, one width along each segment)")
				+ " (a kerb line with no width tag: "
				+ format(RoadSurface.KERB_LINE_WIDTH).replaceFirst("\\.0$", "") + " m),<br>and segments are split where kerbs start and end. "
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
			+ "Where a run-off (any surface: asphalt, concrete, gravel...) is long and narrow along the road (from within " + format(RoadSurface.RUNOFF_TOUCH) + " m of its edge or of a kerb's outer edge, no more than "
			+ format(RoadSurface.NARROW_RUNOFF) + " m wide, along " + format(RoadSurface.LONG_RUNOFF) + " m or more),<br>"
			+ "the side's border becomes the run-off: plan, of its surface (an untagged, painted or artificial turf one is taken to be paved: asphalt), as wide as it reaches out at the segment's start and end,<br>"
			+ "with the kerb between the road and it, where there's one, as the curb inside the border. Each end tapers from the border beside it<br>"
			+ "along a short piece split off for it (twice the run-off's width, at least " + format(RoadSurface.TAPER_MIN) + " m), so the border and side meet without a step.<br>"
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
			+ "(" + format(utils.Properties.CLOSEST_FOREST_SPACING).replaceFirst("\\.0$", "") + " m at the closest; 10 m is about a hundred a hectare), "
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
			if (refit == null || barriers == null)
				return;
			rebuild = refit;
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
			zippedTolField.setText(format(kept.getZippedTolerance()).replaceFirst("\\.0$", ""));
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
		heights = BarrierHeights.read(heightsFile());
		// the last download, when the track's source folder has it
		File saved = savedFile();
		if (saved != null && saved.isFile())
		{
			try
			{
				String json = new String(Files.readAllBytes(saved.toPath()), StandardCharsets.UTF_8);
				barriers = Barriers.parse(json);
				readRoad(json);
				readBuildings(json);
				downloadButton.setText("Download again");
				String osmTime = utils.geo.Raceways.osmTimestamp(json);
				status.setText(String.format(Locale.US, "%d barrier lines from the download of %tF in the track's source folder%s.", barriers.size(),
					saved.lastModified(), osmTime != null ? " (OpenStreetMap as of " + osmTime + ")" : ""));
				match();
			}
			catch (IOException e)
			{
				barriers = null;
			}
		}
	}

	/**
	 * The options as the project has them (Properties), the ones it doesn't have
	 * staying as they are. One the track can't have (not shown, or TORCS's gaps) is
	 * left off, and what's kept for it stays for when it can.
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
			offField.setText(format(p.getBarrierSplitOff()).replaceFirst("\\.0$", ""));
		load(wallLevelCheck, p.getBarrierWallLevel());
		if (!Double.isNaN(p.getBarrierWallLevelNear()))
			wallNearField.setText(format(p.getBarrierWallLevelNear()).replaceFirst("\\.0$", ""));
		if (!Double.isNaN(p.getBarrierWallLevelOff()))
			wallOffField.setText(format(p.getBarrierWallLevelOff()).replaceFirst("\\.0$", ""));
		load(curbsCheck, p.getBarrierCurbs());
		load(surfacesCheck, p.getBarrierSideSurfaces());
		load(runoffsCheck, p.getBarrierRunoffs());
		load(buildingsCheck, p.getBarrierBuildings());
		load(treesCheck, p.getBarrierTrees());
		if (!Double.isNaN(p.getForestSpacing()))
			forestField.setText(format(p.getForestSpacing()).replaceFirst("\\.0$", ""));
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
	 * @return whether the track can have the option: the experimental ones only with
	 *         CSR's experimental preference (and its version 4 file, for the ones the
	 *         variable widths need), no barrier where there's none only where the game
	 *         has a style for it, marshal posts only where the track has objects
	 */
	private boolean available(JCheckBox check)
	{
		if (check == gapsCheck)
			return BarrierSides.gapStyle(editorFrame) != null;
		if (check == heightsCheck || check == fitCheck || check == wallLevelCheck || check == widthsCheck)
			return editorFrame.getVariableBorderWidth();
		if (check == runoffsCheck)
			return editorFrame.getCsrExperimental();
		if (check == marshalCheck)
			return editorFrame.hasGraphicObjects();
		return true;
	}

	/**
	 * Keeps the options in the project (Properties): each one the track can have,
	 * and the project is modified when one changes.
	 */
	private void saveOptions()
	{
		Properties p = Properties.getInstance();
		boolean changed = false;
		changed |= save(wallsCheck, p.getBarrierWalls(), p::setBarrierWalls);
		changed |= save(guardRailFenceCheck, p.getBarrierGuardRailFence(), p::setBarrierGuardRailFence);
		changed |= save(fencesCheck, p.getBarrierFences(), p::setBarrierFences);
		changed |= save(gapsCheck, p.getBarrierGaps(), p::setBarrierGaps);
		changed |= save(endsCheck, p.getBarrierEnds(), p::setBarrierEnds);
		changed |= save(positionsCheck, p.getBarrierSideWidths(), p::setBarrierSideWidths);
		changed |= save(heightsCheck, p.getBarrierSideHeights(), p::setBarrierSideHeights);
		changed |= save(fitCheck, p.getBarrierSplitHeights(), p::setBarrierSplitHeights);
		if (available(fitCheck) && off() != (Double.isNaN(p.getBarrierSplitOff()) ? OFF : p.getBarrierSplitOff()))
		{
			p.setBarrierSplitOff(off());
			changed = true;
		}
		changed |= save(wallLevelCheck, p.getBarrierWallLevel(), p::setBarrierWallLevel);
		if (available(wallLevelCheck) && wallNear() != (Double.isNaN(p.getBarrierWallLevelNear()) ? WALL_NEAR : p.getBarrierWallLevelNear()))
		{
			p.setBarrierWallLevelNear(wallNear() == WALL_NEAR ? Double.NaN : wallNear());
			changed = true;
		}
		if (available(wallLevelCheck) && wallOff() != (Double.isNaN(p.getBarrierWallLevelOff()) ? WALL_OFF : p.getBarrierWallLevelOff()))
		{
			p.setBarrierWallLevelOff(wallOff() == WALL_OFF ? Double.NaN : wallOff());
			changed = true;
		}
		changed |= save(widthsCheck, p.getBarrierTrackWidths(), p::setBarrierTrackWidths);
		if (refit != null && (!zippedMode().name().equals(p.getZippedCorners()) || p.getZippedTolerance() == null
			|| zippedTolerance() != p.getZippedTolerance()))
		{
			p.setZippedCorners(zippedMode().name());
			p.setZippedTolerance(zippedTolerance());
			changed = true;
		}
		changed |= save(curbsCheck, p.getBarrierCurbs(), p::setBarrierCurbs);
		changed |= save(surfacesCheck, p.getBarrierSideSurfaces(), p::setBarrierSideSurfaces);
		changed |= save(runoffsCheck, p.getBarrierRunoffs(), p::setBarrierRunoffs);
		changed |= save(marshalCheck, p.getBarrierMarshalPosts(), p::setBarrierMarshalPosts);
		changed |= save(buildingsCheck, p.getBarrierBuildings(), p::setBarrierBuildings);
		changed |= save(treesCheck, p.getBarrierTrees(), p::setBarrierTrees);
		double spacing = forestSpacing();
		if (spacing != p.forestSpacingOrDefault())
		{
			p.setForestSpacing(spacing == utils.Properties.DEFAULT_FOREST_SPACING ? Double.NaN : spacing);
			changed = true;
		}
		distance();
		if (changed)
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

	/** @return whether it changed what's kept: not for a check box the track can't have */
	/**
	 * @return whether an option is on when the project keeps nothing for it: all are,
	 *         but outside CSR's experimental mode the side widths from where the
	 *         barriers are, and no barrier where OpenStreetMap has none, which are off
	 *         there (the sides keep their widths and barriers unless asked)
	 */
	private boolean defaultOn(JCheckBox check)
	{
		if (check == positionsCheck || check == gapsCheck)
			return editorFrame.getCsrExperimental();
		if (check == guardRailFenceCheck)
			return false;
		return true;
	}

	private boolean save(JCheckBox check, Boolean saved, java.util.function.Consumer<Boolean> set)
	{
		if (!available(check))
			return false;
		boolean now = check.isSelected();
		// the same as kept, or nothing kept and the default: nothing to keep
		if (saved != null ? saved == now : now == defaultOn(check))
			return false;
		set.accept(now);
		return true;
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
	 */
	public void setRebuild(Rebuild rebuild, String noRebuild, boolean now)
	{
		this.refit = rebuild;
		this.rebuild = now ? rebuild : null;
		boolean can = rebuild != null;
		zippedCombo.setEnabled(can);
		zippedTolField.setEnabled(can && ((utils.TrackFitter.Zipped) zippedCombo.getSelectedItem()).refits());
		refitButton.setEnabled(can);
		String why = can ? null : noRebuild != null ? noRebuild : "The track can only be fitted again when it was imported from OpenStreetMap.";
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
		if (barriers == null)
			download();
	}

	/** @return the barriers' download, in the track's source folder (utils.SourceFolder), or null with no track folder */
	private File savedFile()
	{
		return utils.SourceFolder.file(Properties.getInstance().getPath(), SAVED);
	}

	/** @return the heights along the barriers, in the track's source folder, or null with no track folder */
	private File heightsFile()
	{
		return utils.SourceFolder.file(Properties.getInstance().getPath(), BarrierHeights.SAVED);
	}

	/** @return the track's middle (latitude, longitude) and how far out to look, m */
	private double[] searchArea(double distance)
	{
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
		for (Segment s : editorFrame.getTrackData().getSegments())
			if (s.getPoints() != null)
				for (Point3D p : s.getPoints())
				{
					minX = Math.min(minX, p.x);
					maxX = Math.max(maxX, p.x);
					minY = Math.min(minY, p.y);
					maxY = Math.max(maxY, p.y);
				}
		double[] middle = frame.latLon((minX + maxX) / 2, (minY + maxY) / 2);
		double radius = Math.hypot(maxX - minX, maxY - minY) / 2 + distance + 50;
		return new double[] { middle[0], middle[1], radius };
	}

	/** @return the distance asked for, kept in the project when it changes (the project is then modified) */
	private double distance()
	{
		double d;
		try
		{
			d = Double.parseDouble(distanceField.getText().trim());
			d = d > 0 ? Math.min(d, 500) : Properties.getInstance().getBarrierDistance();
		}
		catch (NumberFormatException e)
		{
			d = Properties.getInstance().getBarrierDistance();
		}
		if (d != Properties.getInstance().getBarrierDistance())
		{
			Properties.getInstance().setBarrierDistance(d);
			editorFrame.documentIsModified = true;
		}
		return d;
	}

	private void download()
	{
		if (worker != null)
			return;
		final double[] area = searchArea(Math.max(distance(), 100));
		final boolean withBuildings = buildingsCheck.isSelected(), withTrees = treesCheck.isSelected();
		// the Overpass server searches first, then answers: while it searches
		// there's only the time to show, then what has arrived
		final long started = System.currentTimeMillis();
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
				return Barriers.download(area[0], area[1], area[2], withBuildings, withTrees, (bytes, attempt) -> {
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
				if (isCancelled())
					return;
				try
				{
					String json = get();
					barriers = Barriers.parse(json);
					readRoad(json);
					readBuildings(json);
					File saved = savedFile();
					if (saved != null)
					{
						try
						{
							utils.SourceFolder.makeFolderOf(saved);
							Files.write(saved.toPath(), json.getBytes(StandardCharsets.UTF_8));
						}
						catch (IOException e)
						{
							// not kept: it's downloaded again next time
						}
					}
					downloadButton.setText("Download again");
					String osmTime = utils.geo.Raceways.osmTimestamp(json);
					String withThem = (withBuildings ? String.format(Locale.US, ", %d building%s, %d tower%s and pole%s", buildings.size(), buildings.size() == 1 ? "" : "s",
						poles.poles.size(), poles.poles.size() == 1 ? "" : "s", poles.poles.size() == 1 ? "" : "s") : "")
						+ (withTrees ? String.format(Locale.US, ", %d tree%s", trees.size(), trees.size() == 1 ? "" : "s") : "");
					status.setText(String.format(Locale.US, "%d barrier lines%s within %.0f m of the track's middle%s.", barriers.size(), withThem, area[2],
						osmTime != null ? " (OpenStreetMap as of " + osmTime + ")" : ""));
					// the 2D view draws what was downloaded, when it's showing them
					editorFrame.osmDownloaded();
					match();
				}
				catch (InterruptedException | ExecutionException | IOException e)
				{
					Throwable t = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
					status.setText("<html><span style='color:#a32d2d'>Can't download the barriers: "
						+ (t.getMessage() == null ? t.toString() : t.getMessage()) + "</span></html>");
				}
			}
		};
		worker.execute();
	}

	/** Keeps the download's kerbs and the outline of the track's surface (CSR, experimental). */
	/** Reads the buildings and trees in a download, in the track's frame (none when it has none, or can't be read). */
	private void readBuildings(String json)
	{
		buildings = new ArrayList<gui.view.CircuitView.OsmBuilding>();
		trees = new ArrayList<utils.geo.Trees.Placed>();
		poles = new utils.geo.Poles.Found();
		try
		{
			poles = utils.geo.Poles.read(json, frame);
		}
		catch (IOException e)
		{
			// none
		}
		woods = new ArrayList<utils.geo.Trees.Wood>();
		try
		{
			trees = utils.geo.Trees.place(utils.geo.Trees.parseTrees(json), utils.geo.Trees.parseRows(json), frame);
			woods = utils.geo.Trees.parseWoods(json);
		}
		catch (IOException e)
		{
			// none
		}
		try
		{
			for (Barriers.Building b : Barriers.parseBuildings(json))
			{
				List<double[][]> lines = new ArrayList<double[][]>();
				for (double[][] outline : b.outlines)
				{
					double[][] points = new double[outline.length][];
					for (int i = 0; i < points.length; i++)
						points[i] = frame.xy(outline[i][0], outline[i][1]);
					lines.add(points);
				}
				buildings.add(new gui.view.CircuitView.OsmBuilding(b, lines));
			}
		}
		catch (IOException e)
		{
			// none
		}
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
		utils.geo.Poles.Found poles = view != null ? this.poles.within(view.terrainBorder()) : this.poles;
		int outside = this.poles.poles.size() + this.poles.boards.size() - poles.poles.size() - poles.boards.size();
		if (poles.poles.isEmpty() && poles.boards.isEmpty())
			return this.poles.poles.isEmpty() && this.poles.boards.isEmpty() ? ""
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
		String woodStats = woods.isEmpty() ? "" : String.format(Locale.US, "\n  %d wood%s, filled with a tree every %s m (made up: 15 to 25 m high)",
			woods.size(), woods.size() == 1 ? "" : "s", format(forestSpacing()).replaceFirst("\\.0$", ""));
		if (trees.isEmpty())
			return !woods.isEmpty() ? "\n\nTrees:" + woodStats
				: treesCheck.isSelected() ? "\n\nTrees: the download has none. One from before the Trees option has none: Download again." : "";
		gui.view.CircuitView view = editorFrame.getCircuitView();
		List<utils.geo.Trees.Placed> inside = view != null ? view.osmTreesInside(trees) : trees;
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
			+ "(one every %.0f m)\n  %d conifers\n  Heights: %d tagged%s, the others %.0f m", trees.size() - inside.size(), inside.size() - rows, rows,
			rowSet.size(), rowSet.size() == 1 ? "" : "s", utils.geo.Trees.ROW_SPACING, conifers, tagged,
			tagged > 0 ? String.format(Locale.US, " (tallest %.0f m)", tallest) : "", utils.geo.Trees.DEFAULT_HEIGHT) + woodStats;
	}

	private String buildingsOnly()
	{
		if (buildings.isEmpty())
			return buildingsCheck.isSelected()
				? "\n\nBuildings: the download has none. One from before the Buildings option has none: Download again." : "";
		gui.view.CircuitView view = editorFrame.getCircuitView();
		List<gui.view.CircuitView.OsmBuilding> inside = view != null ? view.osmBuildingsInside(buildings) : buildings;
		StringBuilder text = new StringBuilder(String.format(Locale.US,
			"\n\nBuildings within the terrain border (the track's bounds and its border margin; %d more in the download are outside it):",
			buildings.size() - inside.size()));
		for (String line : gui.view.CircuitView.osmBuildingStats(inside))
			text.append("\n  ").append(line);
		return text.toString();
	}

	private void readRoad(String json)
	{
		try
		{
			featuresJson = json;
			kerbs = Barriers.parseKerbs(json);
			outlines = Raceways.parseOutlines(json);
			splinesDone = false;
			grounds = Barriers.parseSurfaces(json);
			runoffs = Barriers.parseRunoffs(json);
			marshalPosts = Barriers.parseMarshalPosts(json);
		}
		catch (IOException e)
		{
			marshalPosts = new ArrayList<Barriers.MarshalPost>();
			kerbs = new ArrayList<Barriers.Kerb>();
			outlines = new ArrayList<Raceways.Outline>();
			grounds = new ArrayList<Barriers.SurfaceArea>();
			runoffs = new ArrayList<Barriers.Runoff>();
		}
	}

	/**
	 * @return what the outline and the kerbs asked for give the track as it is now,
	 *         null when they can't (not CSR, experimental) or neither is asked for
	 */
	private RoadSurface.Plan roadPlan(boolean widths, boolean curbs, boolean withRunoffs)
	{
		if (!editorFrame.getVariableBorderWidth() && !withRunoffs && !curbs || !widths && !curbs && !withRunoffs)
			return null;
		List<double[][]> lines = new ArrayList<double[][]>();
		utils.geo.SmoothingSpline.Index edges = null;
		if (widths && editorFrame.getVariableBorderWidth())
		{
			for (Raceways.Outline o : outlines)
				lines.add(xy(o.lat, o.lon));
			edges = edgeSplines(lines);
		}
		List<RoadSurface.Kerb> nearKerbs = new ArrayList<RoadSurface.Kerb>();
		// curbs of the kerbs' widths: at each segment's start and end, or (variable
		// widths being experimental) one width along it, see RoadSurface.applyCurbs
		if (curbs)
		{
			for (Barriers.Kerb k : kerbs)
				nearKerbs.add(new RoadSurface.Kerb(xy(k.lat, k.lon), k.area, k.width));
		}
		List<RoadSurface.Runoff> nearRunoffs = new ArrayList<RoadSurface.Runoff>();
		if (withRunoffs)
		{
			for (Barriers.Runoff r : runoffs)
			{
				List<double[][]> ways = new ArrayList<double[][]>();
				ways.add(xy(r.lat, r.lon));
				// painted: asphalt painted its colour, when the game has it (a border of it isn't the track's asphalt)
				String surface = r.gameSurface(this::hasSurface);
				RoadSurface.Runoff near = new RoadSurface.Runoff(surface, ways, r.area, r.width);
				near.paved = r.isPaved();
				near.likeTrack = r.isLikeTrack() && surface.equals(r.surface);
				nearRunoffs.add(near);
			}
		}
		// the barriers the run-off borders stop at, out to their faces: a wall's half
		// its width in from its line (OpenStreetMap's, or as it's built), a fence's on it
		List<RoadSurface.Wall> walls = new ArrayList<RoadSurface.Wall>();
		if (withRunoffs && this.lines != null)
			for (BarrierSides.Line l : this.lines)
			{
				double width = Barriers.FENCE.equals(l.style) ? 0 : !Double.isNaN(l.width) ? l.width : Barriers.profile(l.kind).width;
				walls.add(new RoadSurface.Wall(l.points, Math.max(0, width) / 2));
			}
		return RoadSurface.plan(editorFrame, lines, edges, nearKerbs, nearRunoffs, walls);
	}

	/**
	 * @param lines the outline's lines in the track's frame
	 * @return the outline's edges as smoothing splines in the track's frame, for the
	 *         track's widths: the import's (utils.geo.RacewaySplines.SAVED in the track's
	 *         source folder, made from OpenStreetMap's points as the track was), else
	 *         ones through the outline's lines within the tolerance the import used
	 *         (Properties.getOsmImport; SmoothingSpline.TOLERANCE when it doesn't say);
	 *         null for the lines themselves (the import used none)
	 */
	private utils.geo.SmoothingSpline.Index edgeSplines(List<double[][]> lines)
	{
		if (splinesDone)
			return splineEdges;
		splinesDone = true;
		splineEdges = null;
		splinesFrom = null;
		java.io.File file = utils.SourceFolder.file(Properties.getInstance().getPath(), utils.geo.RacewaySplines.SAVED);
		try
		{
			utils.geo.RacewaySplines saved = utils.geo.RacewaySplines.read(file);
			if (saved != null && !saved.edges.isEmpty())
			{
				splineEdges = new utils.geo.SmoothingSpline.Index(saved.inFrame(frame).edges);
				splinesFrom = String.format(Locale.US, "the import's splines (%s/%s, within %s m of OpenStreetMap's points)", utils.SourceFolder.NAME,
					utils.geo.RacewaySplines.SAVED, format(saved.tolerance).replaceFirst("\\.0$", ""));
				return splineEdges;
			}
		}
		catch (IOException e)
		{
			// made again below
		}
		double tolerance = importedSplines();
		if (tolerance <= 0 || lines.isEmpty())
			return null;
		double[][] centre = trackCentre();
		if (centre[0].length < 3)
			return null;
		splineEdges = new utils.geo.SmoothingSpline.Index(utils.geo.RacewayLoop.edgeSplines(lines, centre[0], centre[1], tolerance));
		splinesFrom = String.format(Locale.US, "splines through the outline's points (within %s m)", format(tolerance).replaceFirst("\\.0$", ""));
		return splineEdges;
	}

	/**
	 * @return how far the import's splines were from OpenStreetMap's points, m, as the
	 *         project's record of the import says (Properties.getOsmImport): 0 for none,
	 *         SmoothingSpline.TOLERANCE when it doesn't say (no record)
	 */
	private static double importedSplines()
	{
		String record = Properties.getInstance().getOsmImport();
		if (record == null)
			return utils.geo.SmoothingSpline.TOLERANCE;
		for (String line : record.split("\n"))
		{
			String key = "Splines through OpenStreetMap's points: ";
			if (!line.startsWith(key))
				continue;
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("within ([0-9.]+) m").matcher(line);
			return m.find() ? Double.parseDouble(m.group(1)) : 0;
		}
		return utils.geo.SmoothingSpline.TOLERANCE;
	}

	/** @return the track's center line as it is now, x and y (m, the track's frame), each segment's (Segment.centerLine) */
	private double[][] trackCentre()
	{
		List<double[]> points = new ArrayList<double[]>();
		for (Segment segment : editorFrame.getTrackData().getSegments())
		{
			java.awt.geom.Path2D.Double line = segment.centerLine();
			if (line == null)
				continue;
			double[] q = new double[6];
			for (java.awt.geom.PathIterator it = line.getPathIterator(null, 0.05); !it.isDone(); it.next())
			{
				it.currentSegment(q);
				if (points.isEmpty() || Math.hypot(q[0] - points.get(points.size() - 1)[0], q[1] - points.get(points.size() - 1)[1]) > 0.01)
					points.add(new double[] { q[0], q[1] });
			}
		}
		double[][] c = new double[2][points.size()];
		for (int i = 0; i < points.size(); i++)
		{
			c[0][i] = points.get(i)[0];
			c[1][i] = points.get(i)[1];
		}
		return c;
	}

	/**
	 * @return what the run-off borders found along the road's edges, as a sentence:
	 *         how much of the edges has a narrow run-off touching it, and how much has
	 *         one that's too short, too wide or too far out
	 */
	private static String runoffBorderStats(RoadSurface.Plan road)
	{
		if (road.runoffEdge <= 0)
			return "";
		double kept = road.runoffTouching - road.runoffTooShort;
		StringBuilder s = new StringBuilder(String.format(Locale.US, " Of the road's edges (%.0f m, both sides): %.0f m has a narrow run-off along it",
			road.runoffEdge, Math.max(0, kept)));
		if (road.runoffTooShort > 0)
			s.append(String.format(Locale.US, ", %.0f m in stretches shorter than %s m", road.runoffTooShort, format(RoadSurface.LONG_RUNOFF)));
		if (road.runoffTooWide > 0)
			s.append(String.format(Locale.US, ", %.0f m has one wider than %s m", road.runoffTooWide, format(RoadSurface.NARROW_RUNOFF)));
		if (road.runoffTooFar > 0)
			s.append(String.format(Locale.US, ", %.0f m has one starting more than %s m out (%.1f m on average)", road.runoffTooFar,
				format(RoadSurface.RUNOFF_TOUCH), road.runoffFarGap / road.runoffTooFar));
		s.append('.');
		if (road.runoffsAtWalls > 0)
			s.append(String.format(Locale.US, " %d run-off border end%s stop%s at a barrier's face, where OpenStreetMap's run-off goes out to its line.",
				road.runoffsAtWalls, road.runoffsAtWalls == 1 ? "" : "s", road.runoffsAtWalls == 1 ? "s" : ""));
		if (road.grassTapers > 0)
			s.append(String.format(Locale.US, " %d run-off%s ending square get%s a grass taper beside the end, narrowing to the border there, so the side's ground doesn't step.",
				road.grassTapers, road.grassTapers == 1 ? "" : "s", road.grassTapers == 1 ? "s" : ""));
		return s.toString();
	}

	/** @return the areas of ground with a surface in the editor's frame */
	private List<RoadSurface.Ground> grounds()
	{
		List<RoadSurface.Ground> list = new ArrayList<RoadSurface.Ground>();
		if (surfacesCheck.isSelected())
		{
			for (Barriers.SurfaceArea a : grounds)
			{
				List<double[][]> ways = new ArrayList<double[][]>();
				for (int i = 0; i < a.lat.size(); i++)
					ways.add(xy(a.lat.get(i), a.lon.get(i)));
				list.add(new RoadSurface.Ground(a.gameSurface(this::hasSurface), ways));
			}
			// and the run-offs' areas, with their surfaces (asphalt when they have no
			// surface tag): beside a run-off border its side starts where it ends, so
			// only what's past the border counts
			for (Barriers.Runoff r : runoffs)
				if (r.area)
				{
					List<double[][]> ways = new ArrayList<double[][]>();
					ways.add(xy(r.lat, r.lon));
					list.add(new RoadSurface.Ground(r.gameSurface(this::hasSurface), ways));
				}
		}
		return list;
	}

	/** @return whether the game's surfaces have this one (painted asphalt for the painted run-offs: Barriers.paintedAsphalt) */
	private boolean hasSurface(String name)
	{
		for (utils.circuit.Surface surface : editorFrame.getDefaultSurfaces())
			if (name.equals(surface.getName()))
				return true;
		return false;
	}

	/** @return the points in the editor's frame */
	private double[][] xy(double[] lat, double[] lon)
	{
		double[][] points = new double[lat.length][];
		for (int i = 0; i < points.length; i++)
			points[i] = frame.xy(lat[i], lon[i]);
		return points;
	}

	/** @return whether the road's plan changes the track: widths from the outline, or curbs */
	private boolean roadChanges()
	{
		return road != null && (widthsCheck.isSelected() && road.outlined + road.refused > 0
			|| curbsCheck.isSelected() && !road.curbs.isEmpty()
			|| runoffsCheck.isSelected() && road.hasRunoffs && !road.ends.isEmpty());
	}

	/** the invisible barriers drawn in the 2D view, and those the import added that were removed there (read as the sides are matched) */
	private utils.geo.InvisibleBarriers	invisible	= new utils.geo.InvisibleBarriers();

	/** @return the sides matched to the barriers chosen, and the invisible ones drawn (InvisibleBarriers) */
	private BarrierSides.Plan planSides()
	{
		List<double[][]> yours = new ArrayList<double[][]>(), removed = new ArrayList<double[][]>();
		for (utils.geo.InvisibleBarriers.Line line : invisible.yours())
		{
			double[][] points = new double[line.lat.length][];
			for (int i = 0; i < points.length; i++)
				points[i] = frame.xy(line.lat[i], line.lon[i]);
			yours.add(points);
		}
		for (double[] r : invisible.removed)
			removed.add(new double[][] { frame.xy(r[0], r[1]), frame.xy(r[2], r[3]) });
		yoursXY = yours;
		return BarrierSides.plan(editorFrame, lines, distance(), gapsCheck.isSelected(), yours, removed);
	}

	/** the invisible barriers drawn, in the editor's frame, as planSides last used them */
	private List<double[][]>	yoursXY	= new ArrayList<double[][]>();

	/**
	 * @return the barriers the hairpins' zippers grow the sides out to: the ones
	 *         chosen, and the invisible ones, drawn and added across gaps (as the
	 *         sides are matched to them, see planSides)
	 */
	/**
	 * @param first the first round after the import: every zipped stretch, when the
	 *            zipped corners are fitted again (TrackFitter.Zipped.refits); after it,
	 *            and for Zipped.ARCS, only where a spiral would be split
	 * @return where the zippers (CSR, experimental) zip the sides, from and to, m along
	 *         the track, for the import again (TrackFitter.Options.zipped). None when
	 *         there are no zippers, or the zipped corners are as fitted, or for
	 *         Zipped.ARCS no spirals
	 */
	private double[] zippedStretches(boolean first)
	{
		utils.TrackFitter.Zipped zippedCorners = zippedMode();
		if (zippedCorners == utils.TrackFitter.Zipped.AS_FITTED || !editorFrame.getVariableBorderWidth() || !positionsCheck.isSelected())
			return new double[0];
		boolean any = false;
		for (utils.circuit.Segment s : editorFrame.getTrackData().getSegments())
			any |= s instanceof utils.circuit.Curve
				&& ((utils.circuit.Curve) s).getValidRadiusEnd() != ((utils.circuit.Curve) s).getRadiusStart();
		boolean all = first && zippedCorners.refits();
		if (!any && !all)
			return new double[0];
		utils.circuit.Zipper.Result zip = utils.circuit.Zipper.zip(editorFrame, plan, zipperLines());
		List<double[]> found = new ArrayList<double[]>(zip.spirals);
		if (all)
		{
			found.addAll(zip.regions);
			found.addAll(zip.failed);
		}
		double[] pairs = new double[2 * found.size()];
		for (int i = 0; i < found.size(); i++)
		{
			pairs[2 * i] = found.get(i)[1];
			pairs[2 * i + 1] = found.get(i)[2];
		}
		return pairs;
	}

	private List<BarrierSides.Line> zipperLines()
	{
		List<BarrierSides.Line> all = new ArrayList<BarrierSides.Line>(lines);
		String none = BarrierSides.gapStyle(editorFrame);
		List<double[][]> invisibleLines = new ArrayList<double[][]>(yoursXY);
		invisibleLines.addAll(plan.invisibleBridges);
		for (double[][] points : invisibleLines)
			if (points.length >= 2)
				all.add(new BarrierSides.Line(none, BarrierSides.INVISIBLE_KIND, Double.NaN, 0, points));
		return all;
	}

	/** @return the file the invisible barriers are kept in */
	private File invisibleFile()
	{
		return utils.SourceFolder.file(Properties.getInstance().getPath(), utils.geo.InvisibleBarriers.SAVED);
	}

	/**
	 * Keeps the invisible barriers the plan added across gaps (the editor's), so the
	 * 2D view shows them with OpenStreetMap's barriers, where they can be moved or
	 * deleted (then they're yours, or removed)
	 */
	private void keepEditorsInvisible()
	{
		List<utils.geo.InvisibleBarriers.Line> editors = new ArrayList<utils.geo.InvisibleBarriers.Line>();
		for (double[][] points : plan.invisibleBridges)
		{
			double[] lat = new double[points.length], lon = new double[points.length];
			for (int i = 0; i < points.length; i++)
			{
				double[] ll = frame.latLon(points[i][0], points[i][1]);
				lat[i] = ll[0];
				lon[i] = ll[1];
			}
			editors.add(new utils.geo.InvisibleBarriers.Line(false, lat, lon));
		}
		if (same(editors, invisible.editors()))
			return;
		invisible.lines.removeAll(invisible.editors());
		invisible.lines.addAll(editors);
		File file = invisibleFile();
		if (file == null)
			return;
		try
		{
			invisible.write(file);
			editorFrame.invisibleBarriersMatched();
		}
		catch (IOException e)
		{
			// not shown: matched again next time
		}
	}

	/** @return whether two lists of the editor's invisible barriers are the same, to a centimeter or so */
	private static boolean same(List<utils.geo.InvisibleBarriers.Line> a, List<utils.geo.InvisibleBarriers.Line> b)
	{
		if (a.size() != b.size())
			return false;
		for (int k = 0; k < a.size(); k++)
		{
			utils.geo.InvisibleBarriers.Line p = a.get(k), q = b.get(k);
			if (p.lat.length != q.lat.length)
				return false;
			for (int i = 0; i < p.lat.length; i++)
				if (Math.abs(p.lat[i] - q.lat[i]) > 1e-7 || Math.abs(p.lon[i] - q.lon[i]) > 1e-7)
					return false;
		}
		return true;
	}

	/**
	 * The barrier lines chosen (walls, fences), in the track's frame as it is now.
	 *
	 * @return how many walls and the like, and how many fences
	 */
	private int[] buildLines()
	{
		lines = new ArrayList<BarrierSides.Line>();
		chosen = new ArrayList<Barriers.Barrier>();
		int[] counts = new int[2];
		List<Barriers.Barrier> owners = new ArrayList<Barriers.Barrier>();
		List<double[][]> pieces = new ArrayList<double[][]>();
		for (Barriers.Barrier b : barriers)
		{
			boolean fence = Barriers.FENCE.equals(b.style);
			if (fence ? !fencesCheck.isSelected() : !wallsCheck.isSelected())
				continue;
			double[][] points = new double[b.lat.length][];
			for (int i = 0; i < points.length; i++)
				points[i] = frame.xy(b.lat[i], b.lon[i]);
			owners.add(b);
			pieces.add(points);
			chosen.add(b);
			counts[fence ? 1 : 0]++;
		}
		// a wall and a fence side by side at the road's edge, with a barrier beyond
		// them: one wall with a catch fence in the border (combinedWalls), the side on
		// to the barrier beyond
		combinedBins[0].clear();
		combinedBins[1].clear();
		if (combineCheck.isSelected() && combineCheck.isVisible() && wallsCheck.isSelected() && fencesCheck.isSelected())
			pieces = combine(owners, pieces);
		for (int k = 0; k < pieces.size(); k++)
		{
			Barriers.Barrier b = owners.get(k);
			double[][] piece = pieces.get(k);
			if (piece == null || piece.length < 2)
				continue;
			// a guard rail with a fence on it: built as the fence (its own height is the rail's)
			if (guardRailFenceCheck.isSelected() && "guard rail".equals(b.kind))
				lines.add(new BarrierSides.Line(Barriers.FENCE, Barriers.GUARD_RAIL_FENCE, Double.NaN, Double.NaN, piece));
			else
				lines.add(new BarrierSides.Line(b.style, b.kind, b.height, b.width, piece));
		}
		return counts;
	}

	/**
	 * CSR, experimental: a wall and a fence side by side at the road's edge, with a
	 * barrier beyond them, are one wall with a catch fence in the border
	 * (combinedWalls), the side on to the barrier beyond
	 */
	private final JCheckBox	combineCheck	= new JCheckBox("A wall and a fence side by side, with a barrier beyond: one wall with a catch fence in the border", true);
	/**
	 * what combine found, by side (0 left, 1 right) and by metre along the lap: how far
	 * the wall's inner face is out from the road's edge, its width and height, and the
	 * fence's height
	 */
	@SuppressWarnings("unchecked")
	private final java.util.TreeMap<Integer, double[]>[]	combinedBins	= new java.util.TreeMap[] { new java.util.TreeMap<Integer, double[]>(),
		new java.util.TreeMap<Integer, double[]>() };
	/** how many segment sides combinedWalls gave a wall with a fence, the last time */
	private int												combinedMade;
	/**
	 * how far a fence can be from a wall's face and still be one with it, m: touching
	 * it, as OpenStreetMap maps them (its lines are their middles, a few tenths of a
	 * meter out either way)
	 */
	private static final double								COMBINE_TOUCH	= 0.2;
	/** the furthest apart a wall's and a fence's lines are looked at, m (the widest wall's half and COMBINE_TOUCH) */
	private static final double								COMBINE_APART	= 1.5;
	/** how much further out than them the barrier beyond has to be, m */
	private static final double								COMBINE_BEYOND	= 1;
	/** how far apart the points of the barriers are put to find where they touch, m */
	private static final double								COMBINE_STEP	= 1;
	/** the shortest stretch of a wall and a fence side by side that's one, m */
	private static final double								COMBINE_LENGTH	= 10;
	/** the track's center line for where barriers are beside it, and what it's for */
	private utils.geo.OsmPits.Centre						centre;
	private Object[]										centreFor;

	/** @return the track's center line as it is now (worked out again when it's changed) */
	private utils.geo.OsmPits.Centre centre()
	{
		double[] starts = BarrierSides.segmentStarts(editorFrame.getTrackData().getSegments());
		Object[] key = { editorFrame.getTrackData().getSegments().size(), starts[starts.length - 1], frame };
		if (centre == null || !java.util.Arrays.equals(centreFor, key))
		{
			centre = new utils.geo.OsmPits.Centre(editorFrame);
			centreFor = key;
		}
		return centre;
	}

	/**
	 * @return the pieces of barriers, without where a wall and a fence run side by side
	 *         (touching: the fence no more than COMBINE_TOUCH from the wall's face) off the road's edge with another barrier
	 *         beyond them on that side, within the distance looked at: those stretches
	 *         (COMBINE_LENGTH long at least) kept in combinedBins for combinedWalls.
	 *         A piece cut into two is null, its parts added at the end with the same owner.
	 */
	private List<double[][]> combine(List<Barriers.Barrier> owners, List<double[][]> pieces)
	{
		utils.geo.OsmPits.Centre track = centre();
		double reach = distance();
		int n = pieces.size();
		// every piece's points a metre apart, where they are beside the track
		List<List<double[]>> fine = new ArrayList<List<double[]>>();
		List<List<double[]>> at = new ArrayList<List<double[]>>();
		for (double[][] piece : pieces)
		{
			List<double[]> f = new ArrayList<double[]>(), a = new ArrayList<double[]>();
			for (int i = 0; i < piece.length; i++)
			{
				if (i == 0)
					f.add(piece[0]);
				else
				{
					double[] p = piece[i - 1], q = piece[i];
					int steps = Math.max(1, (int) Math.ceil(Math.hypot(q[0] - p[0], q[1] - p[1]) / COMBINE_STEP));
					for (int k = 1; k <= steps; k++)
						f.add(k == steps ? q : new double[] { p[0] + (q[0] - p[0]) * k / steps, p[1] + (q[1] - p[1]) * k / steps });
				}
			}
			for (double[] p : f)
				a.add(track.locate(p[0], p[1]));
			fine.add(f);
			at.add(a);
		}
		// the points by where they are: a grid for the nearest, and by side and metre along for what's beyond
		double cell = 2 * COMBINE_APART;
		java.util.Map<Long, List<int[]>> grid = new java.util.HashMap<Long, List<int[]>>();
		java.util.Map<Long, List<int[]>> along = new java.util.HashMap<Long, List<int[]>>();
		for (int k = 0; k < n; k++)
			for (int i = 0; i < fine.get(k).size(); i++)
			{
				double[] p = fine.get(k).get(i), l = at.get(k).get(i);
				if (l == null || !(l[2] > -0.5) || l[2] > reach)
					continue;
				grid.computeIfAbsent(cellKey(Math.floor(p[0] / cell), Math.floor(p[1] / cell)), x -> new ArrayList<int[]>()).add(new int[] { k, i });
				along.computeIfAbsent(alongKey(l[1] > 0, (int) Math.floor(l[0])), x -> new ArrayList<int[]>()).add(new int[] { k, i });
			}
		double lap = track.lap;
		boolean[][] cut = new boolean[n][];
		for (int k = 0; k < n; k++)
			cut[k] = new boolean[fine.get(k).size()];
		java.util.TreeMap<Integer, double[]>[] found = new java.util.TreeMap[] { new java.util.TreeMap<Integer, double[]>(), new java.util.TreeMap<Integer, double[]>() };
		for (int k = 0; k < n; k++)
		{
			Barriers.Barrier wall = owners.get(k);
			if (!Barriers.WALL.equals(wall.style))
				continue;
			Barriers.Profile wallProfile = Barriers.profile(wall.kind);
			double wallWidth = Double.isNaN(wall.width) ? wallProfile.width : wall.width;
			double wallHeight = Double.isNaN(wall.height) ? wallProfile.height : wall.height;
			for (int i = 0; i < fine.get(k).size(); i++)
			{
				double[] p = fine.get(k).get(i), l = at.get(k).get(i);
				if (l == null || !(l[2] > -0.5) || l[2] > reach)
					continue;
				boolean right = l[1] > 0;
				// a fence beside it, on the same side of the track
				int[] partner = null;
				// (touching it: no further than its face and COMBINE_TOUCH)
				double best = Math.min(COMBINE_APART, wallWidth / 2 + COMBINE_TOUCH);
				long cx = (long) Math.floor(p[0] / cell), cy = (long) Math.floor(p[1] / cell);
				for (long gx = cx - 1; gx <= cx + 1; gx++)
					for (long gy = cy - 1; gy <= cy + 1; gy++)
						for (int[] q : grid.getOrDefault(cellKey(gx, gy), java.util.Collections.<int[]> emptyList()))
						{
							if (q[0] == k || !Barriers.FENCE.equals(owners.get(q[0]).style))
								continue;
							double[] qp = fine.get(q[0]).get(q[1]), ql = at.get(q[0]).get(q[1]);
							double d = Math.hypot(qp[0] - p[0], qp[1] - p[1]);
							if (d <= best && (ql[1] > 0) == right)
							{
								best = d;
								partner = q;
							}
						}
				if (partner == null)
					continue;
				double[] fl = at.get(partner[0]).get(partner[1]);
				double outer = Math.max(l[2] + wallWidth / 2, fl[2]);
				// and another barrier beyond them
				boolean beyond = false;
				for (int m = -2; m <= 2 && !beyond; m++)
				{
					int key = (int) (((Math.floor(l[0]) + m) % lap + lap) % lap);
					for (int[] r : along.getOrDefault(alongKey(right, key), java.util.Collections.<int[]> emptyList()))
					{
						if (r[0] == k || r[0] == partner[0])
							continue;
						double[] rl = at.get(r[0]).get(r[1]);
						if (rl[2] > outer + COMBINE_BEYOND)
						{
							beyond = true;
							break;
						}
					}
				}
				if (!beyond)
					continue;
				cut[k][i] = true;
				cut[partner[0]][partner[1]] = true;
				Barriers.Barrier fence = owners.get(partner[0]);
				double fenceHeight = Double.isNaN(fence.height) ? Barriers.profile(fence.kind).height : fence.height;
				found[right ? 1 : 0].put((int) Math.floor(l[0]), new double[] { Math.max(0, l[2] - wallWidth / 2), wallWidth, wallHeight, fenceHeight });
			}
		}
		// only stretches COMBINE_LENGTH long at least: the shorter ones as they are
		for (int side = 0; side < 2; side++)
		{
			List<Integer> run = new ArrayList<Integer>();
			Integer previous = null;
			for (Integer key : new ArrayList<Integer>(found[side].keySet()))
			{
				if (previous != null && key - previous > 3)
				{
					keepIfLong(run, found[side], side);
					run.clear();
				}
				run.add(key);
				previous = key;
			}
			keepIfLong(run, found[side], side);
		}
		// the barriers cut where they're one, along the stretches kept
		List<double[][]> result = new ArrayList<double[][]>(pieces);
		for (int k = 0; k < n; k++)
		{
			boolean any = false;
			for (int i = 0; i < cut[k].length; i++)
			{
				double[] l = at.get(k).get(i);
				cut[k][i] &= l != null && combinedBins[l[1] > 0 ? 1 : 0].containsKey((int) Math.floor(l[0]));
				any |= cut[k][i];
			}
			if (!any)
				continue;
			result.set(k, null);
			List<double[]> part = new ArrayList<double[]>();
			for (int i = 0; i <= cut[k].length; i++)
			{
				if (i == cut[k].length || cut[k][i])
				{
					if (part.size() >= 2)
					{
						owners.add(owners.get(k));
						result.add(part.toArray(new double[0][]));
					}
					part = new ArrayList<double[]>();
				}
				else
					part.add(fine.get(k).get(i));
			}
		}
		return result;
	}

	/** Keeps a stretch of a wall and a fence side by side in combinedBins when it's COMBINE_LENGTH long at least */
	private void keepIfLong(List<Integer> run, java.util.TreeMap<Integer, double[]> found, int side)
	{
		if (run.size() < 2 || run.get(run.size() - 1) - run.get(0) < COMBINE_LENGTH)
			return;
		for (Integer key : run)
			combinedBins[side].put(key, found.get(key));
	}

	private static long cellKey(double x, double y)
	{
		return ((long) x << 32) ^ ((long) y & 0xffffffffL);
	}

	private static long alongKey(boolean right, int metre)
	{
		return (right ? 1L << 40 : 0) | metre;
	}

	/**
	 * Where combine found a wall and a fence side by side (most of a segment side): the
	 * border out to past the wall, its strips (BorderStrip) a plan up to the wall (a
	 * curb border keeps its curb as its own slice before it), the wall where the barrier
	 * is with the fence on its rear, and a plan beyond out to the border's edge (the
	 * run-off: what the border had, or the side's surface); the side on to the barrier
	 * beyond as it was matched. The side after one has its own border again, and no
	 * strips.
	 *
	 * @return how many segment sides got a wall with a fence
	 */
	private int combinedWalls(utils.undo.UndoGroup undo)
	{
		utils.SegmentVector segments = editorFrame.getTrackData().getSegments();
		double[] starts = BarrierSides.segmentStarts(segments);
		int n = segments.size();
		int lap = (int) Math.ceil(starts[n]);
		int made = 0;
		for (int sideIndex = 0; sideIndex < 2; sideIndex++)
		{
			boolean right = sideIndex == 1;
			java.util.TreeMap<Integer, double[]> bins = combinedBins[sideIndex];
			if (bins.isEmpty())
				continue;
			List<utils.circuit.GameSides.State> was = new ArrayList<utils.circuit.GameSides.State>();
			List<double[]> walls = new ArrayList<double[]>();
			for (int i = 0; i < n; i++)
			{
				was.add(utils.circuit.GameSides.of(segments.get(i), right, editorFrame));
				int from = (int) Math.floor(starts[i]), to = (int) Math.ceil(starts[i + 1]), count = 0;
				double[] sum = new double[5];
				for (int m = from; m < to; m++)
				{
					double[] bin = bins.get(((m % lap) + lap) % lap);
					if (bin == null)
						continue;
					count++;
					for (int v = 0; v < bin.length; v++)
						sum[v] += bin[v];
				}
				if (count < 0.5 * (starts[i + 1] - starts[i]))
				{
					walls.add(null);
					continue;
				}
				for (int v = 0; v < 5; v++)
					sum[v] /= count;
				walls.add(sum);
			}
			// where two meet, the wall halfway between theirs, so it has no step
			for (int i = 0; i < n; i++)
			{
				utils.circuit.Segment segment = segments.get(i);
				utils.circuit.SegmentSide side = right ? segment.getRight() : segment.getLeft();
				utils.circuit.GameSides.State state = was.get(i);
				double[] w = walls.get(i), before = walls.get((i + n - 1) % n), after = walls.get((i + 1) % n);
				if (w != null)
				{
					undo.add(new utils.undo.UndoSegmentChange(editorFrame, segment));
					double dStart = before == null ? w[0] : (before[0] + w[0]) / 2, dEnd = after == null ? w[0] : (w[0] + after[0]) / 2;
					double total0 = state.borderStartWidth + state.sideStartWidth, total1 = state.borderEndWidth + state.sideEndWidth;
					// (a run-off: a plan border, or a curb border whose own slice is the kerb before the run-off's plan strip)
					boolean kerbRunoff = "curb".equals(state.borderStyle) && utils.circuit.BorderStrip.isRunoff(state.borderStrips);
					boolean plan = "plan".equals(state.borderStyle) || kerbRunoff;
					// the border out to past the wall, at least: no further than the side's outer edge
					double b0 = Math.min(total0, Math.max(plan ? state.borderStartWidth : 0, dStart + w[1]));
					double b1 = Math.min(total1, Math.max(plan ? state.borderEndWidth : 0, dEnd + w[1]));
					// a curb border keeps its curb as its own slice, no wider than the wall's distance, a plan strip on
					// to the wall (BorderStrip); any other is a plan up to the wall
					boolean curb = "curb".equals(state.borderStyle);
					// (a run-off's kerb: only its own slice)
					double own0 = kerbRunoff ? utils.circuit.BorderStrip.ownWidth(state.borderStrips, 0, state.borderStartWidth) : state.borderStartWidth;
					double own1 = kerbRunoff ? utils.circuit.BorderStrip.ownWidth(state.borderStrips, 1, state.borderEndWidth) : state.borderEndWidth;
					double c0 = curb ? Math.min(own0, dStart) : 0, c1 = curb ? Math.min(own1, dEnd) : 0;
					if (!plan && !curb)
					{
						side.setBorderStyle("plan");
						side.setBorderSurface(state.sideSurface);
						side.setBorderHeight(0);
						side.setBorderStartHeight(Double.NaN);
						side.setBorderEndHeight(Double.NaN);
					}
					side.setBorderWidth(Math.round(Math.min(b0, b1) * 100) / 100.0);
					side.setBorderStartWidth(Math.round(b0 * 100) / 100.0);
					side.setBorderEndWidth(Math.round(b1 * 100) / 100.0);
					side.setSideStartWidth(Math.max(0, Math.round((total0 - b0) * 100) / 100.0));
					side.setSideEndWidth(Math.max(0, Math.round((total1 - b1) * 100) / 100.0));
					// the wall with its fence on its back, away from the road, then the plan out to the border's edge
					String around = kerbRunoff ? state.borderStrips.get(0).getSurface() : plan ? null : state.sideSurface;
					List<utils.circuit.BorderStrip> strips = new ArrayList<utils.circuit.BorderStrip>();
					double width = cm(w[1]);
					utils.circuit.BorderStrip wall = new utils.circuit.BorderStrip(utils.circuit.BorderStrip.WALL, Double.NaN, Double.NaN, width, width,
						cm(w[2]), Double.NaN, null, null, cm(w[3]), Barriers.profile("fence").surface, utils.circuit.BorderStrip.REAR);
					if (curb && (c0 > 0 || c1 > 0))
					{
						strips.add(new utils.circuit.BorderStrip(null, cm(c0), cm(c1), cm(dStart - c0), cm(dEnd - c1), Double.NaN, Double.NaN, around, null,
							Double.NaN, null, null));
						strips.add(wall);
					}
					else
						strips.add(wall.withDistances(cm(dStart), cm(dEnd)));
					strips.add(new utils.circuit.BorderStrip(null, Double.NaN, Double.NaN, around));
					side.setBorderStrips(strips);
					made++;
				}
				else if (before != null)
				{
					// after one: its own border again, no wall or fence carried on
					undo.add(new utils.undo.UndoSegmentChange(editorFrame, segment));
					side.setBorderStyle(state.borderStyle);
					side.setBorderSurface(state.borderSurface);
					side.setBorderWidth(state.borderWidth);
					if (state.borderStartWidth != state.borderEndWidth)
					{
						side.setBorderStartWidth(state.borderStartWidth);
						side.setBorderEndWidth(state.borderEndWidth);
					}
					side.setBorderHeight(state.borderHeight);
					side.setBorderStrips(null);
				}
			}
		}
		return made;
	}

	/** @return a length to a centimetre */
	private static double cm(double v)
	{
		return Math.round(v * 100) / 100.0;
	}

	/**
	 * @return whether the track has its pits (Properties > Pits: a side, and a pit start
	 *         and end it has), whose border stands for the pit wall
	 */
	private boolean pitsMade()
	{
		utils.circuit.Pits pits = editorFrame.getTrackData().getMainTrack().getPits();
		if (pits == null || pits.getSide() == null || pits.getStart() == null || pits.getEnd() == null)
			return false;
		boolean start = false, end = false;
		for (utils.circuit.Segment segment : editorFrame.getTrackData().getSegments())
		{
			start |= pits.getStart().equals(segment.getName());
			end |= pits.getEnd().equals(segment.getName());
		}
		return start && end;
	}

	/**
	 * Takes out the walls in the borders that Import features put there before (a wall
	 * and a fence touching, or, before, a barrier along the pit entry or exit: wall and
	 * fence strips, BorderStrip), so one that isn't found again isn't left behind. Not along the pits once they're made: the pit wall is theirs.
	 */
	private void clearImportedWalls(utils.undo.UndoGroup undo)
	{
		utils.SegmentVector segments = editorFrame.getTrackData().getSegments();
		utils.circuit.Pits pits = editorFrame.getTrackData().getMainTrack().getPits();
		boolean[] pitsProper = new boolean[segments.size()];
		if (pitsMade())
		{
			int n = segments.size(), from = -1, to = -1;
			for (int i = 0; i < n; i++)
			{
				if (pits.getStart().equals(segments.get(i).getName()))
					from = i;
				if (pits.getEnd().equals(segments.get(i).getName()))
					to = i;
			}
			for (int i = from; ; i = (i + 1) % n)
			{
				pitsProper[i] = true;
				if (i == to)
					break;
			}
		}
		boolean pitRight = pits != null && "right".equals(pits.getSide());
		for (int i = 0; i < segments.size(); i++)
		{
			utils.circuit.Segment segment = segments.get(i);
			for (boolean right : new boolean[] { false, true })
			{
				if (pitsProper[i] && right == pitRight)
					continue;
				utils.circuit.SegmentSide side = right ? segment.getRight() : segment.getLeft();
				List<utils.circuit.BorderStrip> strips = side.getBorderStrips(), kept = new ArrayList<utils.circuit.BorderStrip>();
				for (utils.circuit.BorderStrip s : strips)
					if (!s.isWall() && !s.isFence())
						kept.add(s);
				if (kept.size() == strips.size())
					continue;
				undo.add(new utils.undo.UndoSegmentChange(editorFrame, segment));
				// what's left of the strips without the walls and fences: plans (and curbs) one after another; a run-off's
				// plan from its kerb out to the border's edge where they're plans only, else as they are
				boolean plans = true;
				for (utils.circuit.BorderStrip s : kept)
					plans &= s.isPlan();
				utils.circuit.BorderStrip first = kept.isEmpty() ? null : kept.get(0);
				if (plans && first != null && first.hasDistance() && (first.getStartDistance() > 0 || first.getEndDistance() > 0))
				{
					List<utils.circuit.BorderStrip> runoff = new ArrayList<utils.circuit.BorderStrip>();
					runoff.add(first.withWidths(Double.NaN, Double.NaN));
					side.setBorderStrips(runoff);
				}
				else if (plans)
					side.setBorderStrips(null);
				else
				{
					// (the last one out to the border's edge)
					utils.circuit.BorderStrip last = kept.get(kept.size() - 1);
					kept.set(kept.size() - 1, last.withWidths(Double.NaN, Double.NaN));
					side.setBorderStrips(kept);
				}
			}
		}
	}


	/**
	 * The track's frame from its georeference as it is now, and what the download
	 * placed by the old one (buildings, trees, poles) placed again.
	 */
	private void reframe()
	{
		Georeference geo = editorFrame.getTrackData().getGeoreference();
		frame = new Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
		splinesDone = false;
		File saved = savedFile();
		if (saved != null && saved.isFile())
		{
			try
			{
				readBuildings(new String(Files.readAllBytes(saved.toPath()), StandardCharsets.UTF_8));
			}
			catch (IOException e)
			{
				// as they were
			}
		}
	}

	/** Finds the sides that follow the barriers chosen, and shows it. */
	private void match()
	{
		if (barriers == null)
			return;
		try
		{
			invisible = utils.geo.InvisibleBarriers.read(invisibleFile());
		}
		catch (IOException e)
		{
			// none: the file can't be read
			invisible = new utils.geo.InvisibleBarriers();
		}
		int[] counts = buildLines();
		plan = planSides();
		// just imported: built again with segments ending where the barriers end and
		// where kerbs and paved run-offs start and end, all in one fit, so none of them
		// splits a segment afterwards
		boolean rebuilt = false, refitted = false;
		Rebuild once = rebuild;
		rebuild = null;
		double[] zipped = new double[0];
		if (once != null)
		{
			road = roadPlan(false, curbsCheck.isSelected(), runoffsCheck.isSelected());
			zipped = zippedStretches(true);
		}
		if (once != null && (!rebuildCuts().isEmpty() || zipped.length > 0))
		{
			setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
			try
			{
				// again while ends are off: where a barrier or a kerb ends moves a little
				// as the segments do, and from one round to the next ends are only off by
				// that; and while a corner whose sides are zipped still has a spiral
				for (int round = 0; round < REBUILDS && (!rebuildCuts().isEmpty() || zipped.length > 0); round++)
				{
					if (!once.test(merged(endsAsked()), plan.alongStart, zipped, zippedMode(), zippedTolerance()))
						break;
					refittedAs = zippedMode();
					rebuilt = true;
					refitted |= zipped.length > 0;
					// fitted again, the track starts a little elsewhere on the earth (its
					// georeference): OpenStreetMap's barriers, kerbs, outline and the rest
					// placed by it, as importing again after it's saved would
					reframe();
					counts = buildLines();
					plan = planSides();
					road = roadPlan(false, curbsCheck.isSelected(), runoffsCheck.isSelected());
					zipped = zippedStretches(false);
				}
			}
			finally
			{
				setCursor(null);
			}
		}
		road = roadPlan(widthsCheck.isSelected(), curbsCheck.isSelected(), runoffsCheck.isSelected());
		keepEditorsInvisible();
		StringBuilder text = new StringBuilder();
		if (rebuilt)
			text.append("The track was imported again with its segments ending where the barriers"
				+ (road != null && road.hasKerbs && curbsCheck.isSelected() ? ", kerbs" : "")
				+ (road != null && road.hasRunoffs && runoffsCheck.isSelected() ? ", run-offs" : "") + " end"
				+ (refitted ? ", and the corners whose sides are zipped fitted as " + refittedAs.toString().toLowerCase(java.util.Locale.ROOT) : "") + ".\n\n");
		text.append(String.format(Locale.US, "OpenStreetMap has %d walls and the like and %d fences here (%s).\n\n", counts[0], counts[1], kinds()));
		text.append(BarrierSides.summary(plan, lines.size()));
		if (!combinedBins[0].isEmpty() || !combinedBins[1].isEmpty())
			text.append(String.format(Locale.US, "\n\nA wall and a fence side by side, with a barrier beyond: %d m on the left, %d m on the right, built as one wall with a catch fence in the border, the side on to the barrier beyond.",
				combinedBins[0].size(), combinedBins[1].size()));
		if (!positionsCheck.isSelected())
			text.append("\n\nOnly the barriers' types go on the sides: their widths stay as they are, and no segment is split for barriers.");
		if (editorFrame.getVariableBorderWidth())
			text.append(String.format(Locale.US, "\n\nOpenStreetMap has %d kerb%s here, and %s.", kerbs.size(), kerbs.size() == 1 ? "" : "s",
				outlines.isEmpty() ? "no outline of the track's surface" : "the outline of the track's surface"));
		else if (curbsCheck.isSelected())
			text.append(String.format(Locale.US, "\n\nOpenStreetMap has %d kerb%s here.", kerbs.size(), kerbs.size() == 1 ? "" : "s"));
		if (road != null && widthsCheck.isSelected() && road.hasKerbOutline)
			text.append(String.format(Locale.US, "\nTrack widths: the outline gives both at %d of %d segment ends%s%s.", road.outlined,
				road.halves.length - 1, road.refused > 0 ? String.format(Locale.US, " (%d width%s too far from the track's, left out)",
					road.refused, road.refused == 1 ? "" : "s") : "",
				splinesFrom != null ? ", measured to " + splinesFrom : ""));
		if (road != null && curbsCheck.isSelected() && road.hasKerbs)
			text.append(String.format(Locale.US, "\nCurbs: %d segment side%s%s, split where kerbs start and end.", road.curbs.size(),
				road.curbs.size() == 1 ? "" : "s", editorFrame.getVariableBorderWidth() ? "" : " (one width along each segment)"));
		if (surfacesCheck.isSelected())
		{
			java.util.Map<String, Integer> bySurface = new java.util.TreeMap<String, Integer>();
			for (Barriers.SurfaceArea a : grounds)
				bySurface.merge(a.surface, 1, Integer::sum);
			text.append(grounds.isEmpty() ? "\n\nOpenStreetMap has no areas of grass, sand or gravel here."
				: "\n\nOpenStreetMap has " + grounds.size() + " area" + (grounds.size() == 1 ? "" : "s") + " of ground here " + bySurface
					+ ": the sides get the surface most of each is on, once the barriers give them their widths.");
		}
		if (marshalCheck.isSelected())
			text.append(marshalPosts.isEmpty() ? "\n\nOpenStreetMap has no marshal posts here."
				: "\n\nOpenStreetMap has " + marshalPosts.size() + " marshal post" + (marshalPosts.size() == 1 ? "" : "s")
					+ " here: each gets an object of the type \"" + utils.circuit.MarshalPosts.TYPE + "\".");
		if (runoffsCheck.isSelected())
		{
			java.util.Map<String, Integer> bySurface = new java.util.TreeMap<String, Integer>();
			for (Barriers.Runoff r : runoffs)
				bySurface.merge(r.surface == null ? "asphalt" : r.surface, 1, Integer::sum);
			text.append(runoffs.isEmpty() ? "\n\nOpenStreetMap has no run-off areas here."
				: "\n\nOpenStreetMap has " + runoffs.size() + " run-off area" + (runoffs.size() == 1 ? "" : "s") + " here " + bySurface
					+ ": segments are split where they start and end (the sides don't get their surface).");
			if (!editorFrame.getVariableTrackWidth())
				text.append(" No run-off becomes a border: that needs CSR with the experimental variable widths preference on, and a version 4 track.");
			else if (!RoadSurface.runoffBordersAllowed(editorFrame))
				text.append(" No run-off becomes a border: the road is one width all round (no widths of its own from OpenStreetMap's outline).");
			else if (road != null)
			{
				if (!road.runoffBorders.isEmpty())
				{
					int withCurb = 0;
					for (RoadSurface.RunoffBorder r : road.runoffBorders)
						if (r.hasCurb())
							withCurb++;
					text.append(String.format(Locale.US, " %d segment side%s narrow run-off along the road: %s border%s it (%d with the kerb between as its curb).",
						road.runoffBorders.size(), road.runoffBorders.size() == 1 ? " has a" : "s have a", road.runoffBorders.size() == 1 ? "its" : "their",
						road.runoffBorders.size() == 1 ? " becomes" : "s become", withCurb));
				}
				else
					text.append(" No run-off becomes a border.");
				text.append(runoffBorderStats(road));
			}
		}
		if (endsCheck.isSelected() || roadChanges())
		{
			int splits = cuts().size();
			text.append(splits == 0 ? "\nEvery barrier ends at a segment end already."
				: String.format(Locale.US, "\n%d segment%s split where barriers end or start.", splits, splits == 1 ? " is" : "s are"));
		}
		if (plan.changes.isEmpty())
		{
			text.append("\n\nNo side has a barrier beside it for most of a segment: nothing to change. "
				+ "If the barriers are further out than " + format(distance()) + " m, raise the distance.");
		}
		else
		{
			text.append("\n\nSegments:");
			for (BarrierSides.Change ch : plan.changes)
			{
				if (ch.filled)
					text.append(String.format(Locale.US, "\n  %s %s: a hole in the barrier, %s across it, %s to %s m out", ch.segment.getName(),
						ch.right ? "right" : "left", ch.style == null ? "no barrier" : ch.style, format(ch.startWidth), format(ch.endWidth)));
				else if (ch.gap)
					text.append(String.format(Locale.US, "\n  %s %s: %s", ch.segment.getName(), ch.right ? "right" : "left",
						ch.style == null ? "no barrier" : ch.style));
				else if (ch.foreign)
					// no barrier of its own: out to another part of the track's
					text.append(String.format(Locale.US, "\n  %s %s: no barrier, out to another part's %s, %s to %s m out", ch.segment.getName(),
						ch.right ? "right" : "left", ch.startKind() != null ? ch.startKind() : "barrier",
						format(ch.startWidth), format(ch.endWidth)));
				else
					text.append(String.format(Locale.US, "\n  %s %s: %s, %s to %s m out%s", ch.segment.getName(), ch.right ? "right" : "left",
						kindsOf(ch), format(ch.startWidth), format(ch.endWidth), ch.found < 0.95 ? String.format(Locale.US, " (%.0f%% of it)", ch.found * 100) : ""));
			}
		}
		text.append(buildingStats());
		summary.setText(text.toString());
		summary.setCaretPosition(0);
		// not while the barriers or the ground's heights are downloading: the download
		// turns it back on when it's done
		applyButton.setEnabled(worker == null && (!plan.changes.isEmpty() || roadChanges() || !cuts().isEmpty()
				|| surfacesCheck.isSelected() && (!grounds.isEmpty() || !runoffs.isEmpty())
				|| runoffsCheck.isSelected() && !runoffs.isEmpty()));
	}

	/**
	 * @return where along the track segments get split, m, largest first: where
	 *         barriers end (asked for) and kerbs start and end (curbs asked for)
	 */
	private List<Double> cuts()
	{
		List<Double> ends = new ArrayList<Double>();
		if (endsCheck.isSelected() && positionsCheck.isSelected())
		{
			ends.addAll(plan.ends);
			ends.addAll(plan.bulgeEnds);
		}
		if (road != null && (curbsCheck.isSelected() || runoffsCheck.isSelected()))
			return cuts(ends, road, plan.alongStart);
		return cuts(ends, plan.alongStart, KEEP_END);
	}

	/** @return as SegmentCuts.cuts(List, RoadSurface.Plan, double[]) */
	private static List<Double> cuts(List<Double> barrierEnds, RoadSurface.Plan road, double[] starts)
	{
		return gui.view.SegmentCuts.cuts(barrierEnds, road, starts);
	}

	/**
	 * @return as cuts(), for building a just-imported track again with its segments
	 *         ending there: the ends asked for as near as NEAR_END (the track is
	 *         fitted to them anew, so they don't move from one import to the next)
	 */
	private List<Double> rebuildCuts()
	{
		return cuts(endsAsked(), plan.alongStart, NEAR_END);
	}

	/**
	 * @return where segments are asked to end, m along the track: where barriers end
	 *         (asked for), and where kerbs and paved run-offs start and end (curbs or
	 *         run-offs asked for: the road's plan has the ones asked for)
	 */
	private List<Double> endsAsked()
	{
		List<Double> ends = new ArrayList<Double>();
		if (endsCheck.isSelected() && positionsCheck.isSelected())
			ends.addAll(plan.ends);
		if (road != null && (curbsCheck.isSelected() || runoffsCheck.isSelected()))
			ends.addAll(road.ends);
		return ends;
	}

	/**
	 * @return the ends, those within MERGE_ENDS of each other made one in their
	 *         middle, so each is within NEAR_END of it (and isn't split again)
	 */
	private static double[] merged(List<Double> ends)
	{
		List<Double> sorted = new ArrayList<Double>(ends);
		java.util.Collections.sort(sorted);
		List<Double> out = new ArrayList<Double>();
		for (int i = 0; i < sorted.size();)
		{
			int j = i + 1;
			while (j < sorted.size() && sorted.get(j) - sorted.get(i) <= MERGE_ENDS)
				j++;
			out.add((sorted.get(i) + sorted.get(j - 1)) / 2);
			i = j;
		}
		double[] a = new double[out.size()];
		for (int i = 0; i < a.length; i++)
			a[i] = out.get(i);
		return a;
	}

	/** how near ends asked for the track imported again are made one, m (twice NEAR_END) */
	private static final double		MERGE_ENDS			= 2 * NEAR_END;

	/** how many times segments are split where the sides need ends and the sides matched again, at most */
	private static final int		SPLIT_ROUNDS		= 4;

	/** how many times the zippers' segments are split and the sides matched again, at most */
	private static final int		ZIP_ROUNDS			= 6;

	/**
	 * @return where along the track segments get split for the zippers, largest
	 *         first: exactly where they are, none at a segment end already
	 */
	private static List<Double> exactCuts(List<Double> ends, double[] starts)
	{
		List<Double> sorted = new ArrayList<Double>(ends);
		java.util.Collections.sort(sorted);
		List<Double> cuts = new ArrayList<Double>();
		for (double a : sorted)
		{
			if (!cuts.isEmpty() && a - cuts.get(cuts.size() - 1) < SAME_CUT)
				continue;
			int s = java.util.Arrays.binarySearch(starts, a);
			if (s < 0)
				s = -s - 2;
			if (s < 0 || s >= starts.length - 1)
				continue;
			if (a - starts[s] < SAME_CUT || starts[s + 1] - a < SAME_CUT)
				continue;
			cuts.add(a);
		}
		java.util.Collections.reverse(cuts);
		return cuts;
	}

	/** @return both lists of cuts as one, largest first, those within SAME_CUT of another one */
	private static List<Double> mergedCuts(List<Double> a, List<Double> b)
	{
		List<Double> all = new ArrayList<Double>(a);
		all.addAll(b);
		java.util.Collections.sort(all, java.util.Collections.reverseOrder());
		List<Double> cuts = new ArrayList<Double>();
		for (double x : all)
			if (cuts.isEmpty() || cuts.get(cuts.size() - 1) - x >= SAME_CUT)
				cuts.add(x);
		return cuts;
	}

	/** how near a zipper's join is to a segment end for it to be that end, m */
	private static final double		JOIN_NEAR			= 0.02;

	/**
	 * @param starts where along the track each segment starts, as the joins were
	 *        measured (the plan they're from)
	 * @return for each of the joins (a segment end, m along the track), the segment
	 *         after it
	 */
	private List<utils.circuit.Segment> segmentsAfter(List<Double> joins, double[] starts)
	{
		utils.SegmentVector segments = editorFrame.getTrackData().getSegments();
		List<utils.circuit.Segment> after = new ArrayList<utils.circuit.Segment>();
		for (double a : joins)
			for (int s = 1; s < segments.size() && s < starts.length; s++)
				if (Math.abs(starts[s] - a) <= JOIN_NEAR)
				{
					after.add(segments.get(s));
					break;
				}
		return after;
	}

	/**
	 * Joins the segment before each of these to it (SegmentJoiner: only two pieces of
	 * one shape), with an undo step for each.
	 *
	 * @return how many were joined
	 */
	private int joinAt(List<utils.circuit.Segment> after, utils.undo.UndoGroup undo)
	{
		if (after.isEmpty())
			return 0;
		editorFrame.getTrackData().calculateSegmentValues(editorFrame);
		utils.SegmentVector segments = editorFrame.getTrackData().getSegments();
		int joined = 0;
		for (utils.circuit.Segment next : after)
		{
			int at = segments.indexOf(next);
			if (at < 1)
				continue;
			utils.undo.UndoInterface join = gui.view.SegmentJoiner.join(editorFrame, segments.get(at - 1), next.getName());
			if (join != null)
			{
				undo.add(join);
				joined++;
			}
		}
		return joined;
	}

	/** @return what the zippers did to the segments, for the summary: " (n segments split, m joined)", or nothing */
	private static String zipEdits(int split, int joined)
	{
		if (split == 0 && joined == 0)
			return "";
		List<String> parts = new ArrayList<String>();
		if (split > 0)
			parts.add(split + " segment" + (split == 1 ? "" : "s") + " split");
		if (joined > 0)
			parts.add(joined + " joined to the next");
		return " (" + String.join(", ", parts) + " for them)";
	}

	/** how near a zipper's cut may be to a segment end and be it, m */
	private static final double		SAME_CUT			= 0.01;

	/**
	 * @return where along the track barriers end, and where sides need ends to
	 *         follow their barriers' curves, as cuts(List, double[], double)
	 */
	private static List<Double> cuts(BarrierSides.Plan plan)
	{
		return cuts(plan, null);
	}

	/**
	 * @return as cuts(Plan), and where a side planned with a curved edge needs ends
	 *         to follow its barrier straight, if it touches one of the zippers (a
	 *         zipper changes its end's width, and makes it straight)
	 */
	private static List<Double> cuts(BarrierSides.Plan plan, utils.circuit.Zipper.Result zip)
	{
		List<Double> ends = new ArrayList<Double>(plan.ends);
		ends.addAll(plan.bulgeEnds);
		if (zip != null)
			for (double[] bulge : plan.curvedBulges)
				for (double[] region : zip.regions)
					if ((int) region[0] == (int) bulge[3] && bulge[1] <= region[2] + ZIP_TOUCH && bulge[2] >= region[1] - ZIP_TOUCH)
					{
						ends.add(bulge[0]);
						break;
					}
		return cuts(ends, plan.alongStart, KEEP_END);
	}

	/** how near a side's end a zipper's region can be to change it, m */
	private static final double	ZIP_TOUCH	= 0.5;

	/** @return as SegmentCuts.cuts(List, double[], double) */
	private static List<Double> cuts(List<Double> ends, double[] starts, double keep)
	{
		return gui.view.SegmentCuts.cuts(ends, starts, keep);
	}

	/** how many segment ends the last split moved to a feature's change, rather than splitting near them */
	private int moved;

	/** Splits the segments at the cuts, as the sides' plan measures the track (see SegmentCuts.split) */
	private int split(List<Double> cuts, utils.undo.UndoGroup undo)
	{
		return split(cuts, plan.alongStart, undo);
	}

	/**
	 * Splits the segments at the cuts, moving segment ends near a feature's change
	 * to it (see SegmentCuts.split), with an undo step for each split and join.
	 *
	 * @param starts where along the track each segment starts, as the cuts were
	 *        measured (the plan they're from)
	 * @return how many were split
	 */
	private int split(List<Double> cuts, double[] starts, utils.undo.UndoGroup undo)
	{
		gui.view.SegmentCuts.Result result = gui.view.SegmentCuts.split(editorFrame, cuts, starts,
			road == null ? java.util.Collections.<Double> emptyList() : road.featureEnds, undo);
		moved = result.moved;
		return result.split;
	}

	/** @return how many of each kind the download has, in words */
	private String kinds()
	{
		java.util.Map<String, Integer> count = new java.util.TreeMap<String, Integer>();
		for (Barriers.Barrier b : barriers)
			count.put(b.kind, count.containsKey(b.kind) ? count.get(b.kind) + 1 : 1);
		if (count.isEmpty())
			return "none";
		StringBuilder s = new StringBuilder();
		for (java.util.Map.Entry<String, Integer> e : count.entrySet())
			s.append(s.length() == 0 ? "" : ", ").append(e.getValue()).append(' ').append(e.getKey());
		return s.toString();
	}

	private static String kindsOf(BarrierSides.Change ch)
	{
		StringBuilder s = new StringBuilder();
		for (String k : ch.kinds.keySet())
			s.append(s.length() == 0 ? "" : " and ").append(k);
		return s.toString();
	}

	private static String format(double v)
	{
		return String.format(Locale.US, "%.1f", v);
	}

	/**
	 * Applies the plan: with side heights, once the ground's heights along the
	 * barriers near the track are here (downloaded first when the track's folder
	 * doesn't have them all).
	 */
	/**
	 * With run-off borders on: asks whether to clear the plan borders that have no
	 * run-off beside them now (clearStaleRunoffs). None found: nothing to ask, they're
	 * cleared (any plan border the import comes across then is a run-off's it set).
	 *
	 * @return false when the user cancels the import
	 */
	private boolean askStaleRunoffs()
	{
		clearStaleRunoffs = true;
		runoffsCleared = 0;
		wallEnds = 0;
		if (!runoffsCheck.isSelected() || road == null)
			return true;
		List<String> names = new ArrayList<String>();
		RoadSurface.staleRunoffBorders(editorFrame, road, names);
		if (names.isEmpty())
			return true;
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
		int answer = JOptionPane.showConfirmDialog(this, message, TITLE, JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
		if (answer != JOptionPane.YES_OPTION && answer != JOptionPane.NO_OPTION)
			return false;
		clearStaleRunoffs = answer == JOptionPane.YES_OPTION;
		return true;
	}

	private void apply()
	{
		if (plan == null || worker != null)
			return;
		if (!askStaleRunoffs())
			return;
		if (!heightsCheck.isSelected())
		{
			applyPlan(false);
			return;
		}
		final List<Barriers.Barrier> near = nearTrack(chosen);
		final ElevationSource source = elevationSource();
		// the ground under the road ties the heights to the track's (see ground)
		roadPoints();
		final double[] lat = roadLat, lon = roadLon;
		if (heights != null && heights.covers(near, source, lat, lon))
		{
			applyPlan(true);
			return;
		}
		final BarrierHeights got = heights != null ? heights : new BarrierHeights();
		downloadButton.setEnabled(false);
		applyButton.setEnabled(false);
		final DownloadClock clock = new DownloadClock(status::setText);
		clock.start("Getting the ground's heights along the barriers from " + source.name + "...");
		worker = new SwingWorker<String, Void>()
		{
			@Override
			protected String doInBackground() throws Exception
			{
				got.download(near, source, lat, lon, (count, of) -> {
					clock.doing(String.format(Locale.US, "Getting the ground's heights along the barriers from %s... %d of %d", source.name, count, of));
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
					return;
				try
				{
					get();
					heights = got;
					File file = heightsFile();
					if (file != null)
					{
						try
						{
							utils.SourceFolder.makeFolderOf(file);
							heights.write(file);
						}
						catch (IOException e)
						{
							// not kept: they're downloaded again next time
						}
					}
					status.setText(String.format(Locale.US, "The ground's heights along %d barriers, from %s.", heights.ways.size(), source.name));
					applyPlan(true);
				}
				catch (InterruptedException | ExecutionException e)
				{
					Throwable t = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
					status.setText("<html><span style='color:#a32d2d'>Can't get the ground's heights: "
						+ (t.getMessage() == null ? t.toString() : t.getMessage()) + "</span></html>");
				}
			}
		};
		worker.execute();
	}

	/**
	 * @return where the heights come from: the one the track's heights were imported
	 *         from (Properties.elevationSource, else as the import's heights file in the
	 *         source folder says), else the kept ones' source, when it covers the track;
	 *         else the best that does
	 */
	private ElevationSource elevationSource()
	{
		Georeference geo = editorFrame.getTrackData().getGeoreference();
		for (String name : new String[] { Properties.getInstance().getElevationSource(), importedSource(),
			heights == null ? null : heights.source })
			if (name != null)
				for (ElevationSource s : ElevationSource.ALL)
					if (s.name.equals(name) && s.covers(geo.getLatitude(), geo.getLongitude()))
						return s;
		return ElevationSource.best(geo.getLatitude(), geo.getLongitude());
	}

	/**
	 * @return the source the import's heights file in the track's source folder
	 *         (OsmImportDialog.HEIGHTS_SAVED, or name_bounds_3d.csv as it was called
	 *         before) says the track's heights are from: the source whose credit, or
	 *         name, its first comment lines give; null for none
	 */
	private static String importedSource()
	{
		java.io.File folder = utils.SourceFolder.of(Properties.getInstance().getPath());
		if (folder == null || !folder.isDirectory())
			return null;
		List<java.io.File> files = new ArrayList<java.io.File>();
		files.add(new java.io.File(folder, OsmImportDialog.HEIGHTS_SAVED));
		java.io.File[] older = folder.listFiles((dir, name) -> name.endsWith("_bounds_3d.csv"));
		if (older != null)
			files.addAll(java.util.Arrays.asList(older));
		for (java.io.File file : files)
		{
			if (!file.isFile())
				continue;
			try (java.io.BufferedReader in = java.nio.file.Files.newBufferedReader(file.toPath(), java.nio.charset.StandardCharsets.UTF_8))
			{
				for (int i = 0; i < 3; i++)
				{
					String line = in.readLine();
					if (line == null || !line.startsWith("#"))
						break;
					for (ElevationSource s : ElevationSource.ALL)
						if (line.contains(s.credit) || line.contains(s.name.split(",")[0]))
							return s.name;
				}
			}
			catch (java.io.IOException | RuntimeException e)
			{
				// not known from it
			}
		}
		return null;
	}

	/** how many points around the lap the ground under the road is compared with the track's heights at */
	private static final int	ROAD_POINTS	= 60;
	/** the points: where they are on the earth, and in the editor's frame with the road's height there */
	private double[]			roadLat, roadLon, roadX, roadY, roadZ;

	/**
	 * Works out the road points: ROAD_POINTS of the track's steps, evenly around the
	 * lap, at the middle of the road at the step's start, as the game builds it.
	 */
	private void roadPoints()
	{
		utils.circuit.GameTrack track = utils.circuit.GameTrack.build(editorFrame);
		List<utils.circuit.GameTrack.Seg> steps = track == null ? new ArrayList<utils.circuit.GameTrack.Seg>() : track.segs;
		int n = Math.min(ROAD_POINTS, steps.size());
		roadLat = new double[n];
		roadLon = new double[n];
		roadX = new double[n];
		roadY = new double[n];
		roadZ = new double[n];
		for (int i = 0; i < n; i++)
		{
			utils.circuit.GameTrack.Seg m = steps.get((int) ((long) i * steps.size() / n));
			float[] l = m.vertex[utils.circuit.GameTrack.TR_SL], r = m.vertex[utils.circuit.GameTrack.TR_SR];
			roadX[i] = (l[0] + r[0]) / 2.0;
			roadY[i] = (l[1] + r[1]) / 2.0;
			roadZ[i] = (l[2] + r[2]) / 2.0;
			double[] ll = frame.latLon(roadX[i], roadY[i]);
			// as the file keeps them, so the next time's points are the same
			roadLat[i] = Math.round(ll[0] * 1e7) / 1e7;
			roadLon[i] = Math.round(ll[1] * 1e7) / 1e7;
		}
	}

	/** how far the ground's heights were moved to be the track's, m, and from how many road points (see ground) */
	private double	groundOffset	= Double.NaN;
	private int		groundPoints;

	/** @return the barriers with a point no further from the track's points than the distance (and a margin) */
	private List<Barriers.Barrier> nearTrack(List<Barriers.Barrier> all)
	{
		double reach = distance() + HEIGHTS_MARGIN;
		java.util.Set<Long> cells = new java.util.HashSet<Long>();
		for (Segment s : editorFrame.getTrackData().getSegments())
			if (s.getPoints() != null)
				for (Point3D p : s.getPoints())
					cells.add(cell(Math.floor(p.x / reach), Math.floor(p.y / reach)));
		List<Barriers.Barrier> near = new ArrayList<Barriers.Barrier>();
		for (Barriers.Barrier b : all)
		{
			boolean in = false;
			double[][] line = new double[b.lat.length][];
			for (int i = 0; i < line.length; i++)
				line[i] = frame.xy(b.lat[i], b.lon[i]);
			// along the barrier at less than a cell apart, so a long straight piece counts too
			for (int i = 0; i < line.length && !in; i++)
			{
				int pieces = i == 0 ? 1 : (int) Math.ceil(Math.hypot(line[i][0] - line[i - 1][0], line[i][1] - line[i - 1][1]) / reach) + 1;
				for (int j = 1; j <= pieces && !in; j++)
				{
					double t = (double) j / pieces;
					double x = i == 0 ? line[0][0] : line[i - 1][0] + (line[i][0] - line[i - 1][0]) * t;
					double y = i == 0 ? line[0][1] : line[i - 1][1] + (line[i][1] - line[i - 1][1]) * t;
					double cx = Math.floor(x / reach), cy = Math.floor(y / reach);
					for (int dx = -1; dx <= 1 && !in; dx++)
						for (int dy = -1; dy <= 1 && !in; dy++)
							in = cells.contains(cell(cx + dx, cy + dy));
				}
			}
			if (in)
				near.add(b);
		}
		return near;
	}

	private static long cell(double x, double y)
	{
		return ((long) x << 32) ^ ((long) y & 0xffffffffL);
	}

	/**
	 * @return the ground's height at a place in the editor's frame, from the heights
	 *         along the barrier nearest it (no further than ON_BARRIER), made as high as
	 *         the track is: the track's start is the Georeference's altitude, or the
	 *         ground's height there when it has none
	 */
	private BarrierSides.Ground ground()
	{
		// the typical difference between the track's road and the ground under it
		// (the median, so a bridge or a cutting doesn't count): it takes out the
		// difference between the source the track's heights are from and this one
		// (their sea levels, their accuracy), and the track raised or lowered since
		List<Double> differences = new ArrayList<Double>();
		if (roadZ != null && heights.road.size() == roadZ.length)
			for (int i = 0; i < roadZ.length; i++)
				if (!Double.isNaN(heights.road.get(i)[2]))
					differences.add(roadZ[i] - heights.road.get(i)[2]);
		double offset;
		if (!differences.isEmpty())
		{
			java.util.Collections.sort(differences);
			int n = differences.size();
			offset = n % 2 == 1 ? differences.get(n / 2) : (differences.get(n / 2 - 1) + differences.get(n / 2)) / 2;
		}
		else
		{
			// none: the Georeference's altitude is the track's start's
			Georeference geo = editorFrame.getTrackData().getGeoreference();
			utils.SegmentVector segments = editorFrame.getTrackData().getSegments();
			offset = segments.isEmpty() || Double.isNaN(geo.getAltitude()) ? 0 : segments.get(0).getCalculatedHeightStart() - geo.getAltitude();
		}
		groundOffset = offset;
		groundPoints = differences.size();
		final List<double[][]> ways = new ArrayList<double[][]>();
		// each way's kind (Barriers.kind), for the walls at the road's level
		final List<String> kinds = new ArrayList<String>();
		java.util.Map<Long, String> kindOf = new java.util.HashMap<Long, String>();
		if (barriers != null)
			for (Barriers.Barrier b : barriers)
				kindOf.put(b.id, b.kind);
		double sigma = heightSmoothing();
		for (BarrierHeights.Way w : heights.ways.values())
		{
			double[][] points = new double[w.lat.length][];
			for (int i = 0; i < points.length; i++)
			{
				double[] xy = frame.xy(w.lat[i], w.lon[i]);
				points[i] = new double[] { xy[0], xy[1], w.z[i] };
			}
			smoothAlong(points, sigma);
			ways.add(points);
			kinds.add(kindOf.get(w.id));
		}
		// the road's edges, both sides, with their heights: each step's edge from its
		// start to its end (x, y, z there), for the walls at the road's level
		final List<float[]> edges = new ArrayList<float[]>();
		final boolean level = wallLevelCheck.isEnabled() && wallLevelCheck.isSelected();
		final double near = wallNear(), most = wallOff();
		wallsLevelled.clear();
		wallsLevelledBy = 0;
		if (level)
		{
			utils.circuit.GameTrack track = utils.circuit.GameTrack.build(editorFrame);
			if (track != null)
				for (utils.circuit.GameTrack.Seg m : track.segs)
				{
					float[] sl = m.vertex[utils.circuit.GameTrack.TR_SL], el = m.vertex[utils.circuit.GameTrack.TR_EL];
					float[] sr = m.vertex[utils.circuit.GameTrack.TR_SR], er = m.vertex[utils.circuit.GameTrack.TR_ER];
					edges.add(new float[] { sl[0], sl[1], sl[2], el[0], el[1], el[2] });
					edges.add(new float[] { sr[0], sr[1], sr[2], er[0], er[1], er[2] });
				}
		}
		return (x, y) -> {
			double best = ON_BARRIER * ON_BARRIER, z = Double.NaN;
			String kind = null;
			for (int k = 0; k < ways.size(); k++)
			{
				double[][] w = ways.get(k);
				for (int i = 1; i < w.length; i++)
				{
					double[] a = w[i - 1], b = w[i];
					double dx = b[0] - a[0], dy = b[1] - a[1], lg = dx * dx + dy * dy;
					double t = lg > 0 ? Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / lg)) : 0;
					double ex = a[0] + dx * t - x, ey = a[1] + dy * t - y, d = ex * ex + ey * ey;
					if (d < best && !Double.isNaN(a[2]) && !Double.isNaN(b[2]))
					{
						best = d;
						z = a[2] + (b[2] - a[2]) * t + offset;
						kind = kinds.get(k);
					}
				}
			}
			// a wall near the road: at the height of the road's edge nearest it, where
			// the ground at it is near that (see WALL_NEAR)
			if (level && !Double.isNaN(z) && kind != null && LEVEL_KINDS.contains(kind))
			{
				double nearest = near * near, road = Double.NaN;
				for (float[] e : edges)
				{
					double dx = e[3] - e[0], dy = e[4] - e[1], lg = dx * dx + dy * dy;
					double t = lg > 0 ? Math.max(0, Math.min(1, ((x - e[0]) * dx + (y - e[1]) * dy) / lg)) : 0;
					double ex = e[0] + dx * t - x, ey = e[1] + dy * t - y, d = ex * ex + ey * ey;
					if (d <= nearest)
					{
						nearest = d;
						road = e[2] + (e[5] - e[2]) * t;
					}
				}
				if (!Double.isNaN(road) && Math.abs(z - road) <= most)
				{
					wallsLevelled.add(Math.round(x * 10) * 1_000_003L + Math.round(y * 10));
					wallsLevelledBy = Math.max(wallsLevelledBy, Math.abs(z - road));
					z = road;
				}
			}
			return z;
		};
	}

	/** the places (x, y to a decimeter) ground put at the road's level, and the most the ground there was off it, m (see WALL_NEAR) */
	private final java.util.Set<Long>	wallsLevelled	= new java.util.HashSet<Long>();
	private double						wallsLevelledBy;
	/** how many side corners (one shared by two sides counted once) this import put at the road's level at walls, and the most the ground there was off it, m */
	private int							wallEnds;
	private double						wallEndsBy;

	/** the least and most smoothing of the ground's heights along a barrier (Gaussian sigma), m */
	private static final double	LEAST_SMOOTHING	= 3, MOST_SMOOTHING = 15;
	/** at least a cell of the source, up to this, m */
	private static final double	CELL_SMOOTHING	= 5;

	/**
	 * @return how much the ground's heights along the barriers are smoothed (a
	 *         Gaussian's sigma along each barrier), m: half the resolution of the
	 *         source they're from, and at least one of its cells up to
	 *         CELL_SMOOTHING, within LEAST_SMOOTHING and MOST_SMOOTHING. Coarse
	 *         elevation data (SRTM, 30 m) has bumps from its own noise a barrier's
	 *         ground doesn't; lidar's (1 m) are mostly real (a berm, a ditch), so
	 *         it's smoothed least. A 5 m model's steps from cell to cell (MDT05 has
	 *         stretches in whole metres) are smoothed over a cell.
	 */
	private double heightSmoothing()
	{
		double resolution = Double.NaN;
		for (ElevationSource s : ElevationSource.ALL)
			if (heights != null && s.name.equals(heights.source))
				resolution = s.resolution;
		if (Double.isNaN(resolution))
			return LEAST_SMOOTHING;
		return Math.max(LEAST_SMOOTHING, Math.min(MOST_SMOOTHING, Math.max(resolution / 2, Math.min(resolution, CELL_SMOOTHING))));
	}

	/**
	 * Smooths the heights (z, the third of each point) along one barrier, by how far
	 * along it each point is: a Gaussian of sigma m, as the track's heights are
	 * smoothed along the lap. Only along the barrier, to its ends (another barrier's
	 * heights are another's); a point with no height keeps none, and the others are
	 * from those that have one.
	 */
	static void smoothAlong(double[][] points, double sigma)
	{
		int n = points.length;
		if (n < 3 || !(sigma > 0))
			return;
		double[] along = new double[n];
		for (int i = 1; i < n; i++)
			along[i] = along[i - 1] + Math.hypot(points[i][0] - points[i - 1][0], points[i][1] - points[i - 1][1]);
		double[] z = new double[n];
		double reach = 3 * sigma;
		for (int i = 0; i < n; i++)
		{
			z[i] = points[i][2];
			if (Double.isNaN(points[i][2]))
				continue;
			double sum = 0, weights = 0;
			for (int j = i; j >= 0 && along[i] - along[j] <= reach; j--)
				if (!Double.isNaN(points[j][2]))
				{
					double d = (along[i] - along[j]) / sigma, w = Math.exp(-d * d / 2);
					sum += w * points[j][2];
					weights += w;
				}
			for (int j = i + 1; j < n && along[j] - along[i] <= reach; j++)
				if (!Double.isNaN(points[j][2]))
				{
					double d = (along[j] - along[i]) / sigma, w = Math.exp(-d * d / 2);
					sum += w * points[j][2];
					weights += w;
				}
			z[i] = sum / weights;
		}
		for (int i = 0; i < n; i++)
			points[i][2] = z[i];
	}

	/** @return how far off the ground a side's edge may be before its segment is split, m */
	/** @return how near the road a wall stands at its level: the field's, WALL_NEAR when it isn't a number above 0, m */
	private double wallNear()
	{
		return positive(wallNearField, WALL_NEAR);
	}

	/** @return how far off the road's level the ground at a wall near it may be: the field's, WALL_OFF when it isn't a number above 0, m */
	private double wallOff()
	{
		return positive(wallOffField, WALL_OFF);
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

	private double off()
	{
		try
		{
			double d = Double.parseDouble(offField.getText().trim());
			return d > 0 ? d : OFF;
		}
		catch (NumberFormatException e)
		{
			return OFF;
		}
	}

	/**
	 * Splits the segments whose sides' outer edge leaves the ground at the barriers
	 * between the segment's ends by more than off(): at the step where it's furthest
	 * off, giving the pieces the ground's heights at their ends, until none is (or it
	 * has tried FIT_ROUNDS times), with an undo step for each split and the heights.
	 *
	 * @return how many segments were split
	 */
	private int fit(BarrierSides.Ground ground, utils.undo.UndoGroup undo)
	{
		List<BarrierSides.SideRef> sides = new ArrayList<BarrierSides.SideRef>();
		// (not a hairpin's zipped sides: split on one leg only, the seam's corners
		// wouldn't be the other's; their heights, the ground's at the seam, are set)
		for (BarrierSides.Change c : plan.changes)
			if (!c.gap && !c.exact)
				sides.add(new BarrierSides.SideRef(c.segment, c.right, true));
		gui.view.SegmentSplitter splitter = new gui.view.SegmentSplitter(editorFrame);
		double off = off();
		int split = 0;
		for (int round = 0; round < FIT_ROUNDS; round++)
		{
			editorFrame.refresh();
			if (round > 0)
			{
				// every side's heights again: the pieces' at their ends
				int[] count = new int[1];
				undo.add(BarrierSides.sideHeights(editorFrame, sides, ground, count));
				plan.heights = count[0];
				editorFrame.refresh();
			}
			progress(String.format(Locale.US, "Comparing the sides' edges with the ground%s...",
				round == 0 ? "" : " again (" + split + " segment" + (split == 1 ? "" : "s") + " split so far)"));
			List<BarrierSides.Misfit> misfits = BarrierSides.misfits(editorFrame, sides, ground, off, MIN_PIECE);
			if (misfits.isEmpty())
				break;
			progress("Splitting " + misfits.size() + " segment" + (misfits.size() == 1 ? "" : "s") + " where a side's edge leaves the ground...");
			int before = split;
			for (BarrierSides.Misfit m : misfits)
			{
				Segment shape = m.segment;
				double t = (m.step + 1.0) / shape.nbSteps;
				Segment original = (Segment) shape.clone();
				utils.undo.NameCounters counters = new utils.undo.NameCounters();
				Segment piece = splitter.splitAtFraction(shape, t);
				if (piece == null)
					continue;
				undo.add(new utils.undo.UndoSplitSegment(editorFrame, shape, original, piece, counters));
				split++;
				// the piece's sides that follow a barrier, as the segment's do
				for (BarrierSides.SideRef r : new ArrayList<BarrierSides.SideRef>(sides))
					if (r.segment == shape)
						sides.add(new BarrierSides.SideRef(piece, r.right, true));
			}
			if (split == before)
				break;
			// the pieces as the file will have them (see split)
			plugin.torcs.RoundTrip.normalize(editorFrame);
			if (round == FIT_ROUNDS - 1)
			{
				editorFrame.refresh();
				int[] count = new int[1];
				undo.add(BarrierSides.sideHeights(editorFrame, sides, ground, count));
				plan.heights = count[0];
			}
		}
		return split;
	}

	/** Applies the plan, and with side heights from the ground's heights along the barriers. */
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
		if (plan == null)
			return;
		setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
		editorFrame.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
		applyButton.setEnabled(false);
		downloadButton.setEnabled(false);
		boolean done = false;
		try
		{
			done = applying(withHeights);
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
	 * CSR, experimental: the track's widths from the outline, the curbs of the kerbs,
	 * and the narrow run-offs as the sides' borders, for the segments as they are now
	 * (as asked for). Where the track's new widths move where a run-off or a kerb
	 * starts or ends (the edge further out, at a run-off's step), the segments are
	 * split there first, and those ends get their widths, so importing again finds
	 * nothing more to split.
	 *
	 * @param note gets what the run-off borders found, or why there are none
	 * @param splitEnds split where kerbs and run-offs end, the widths given
	 * @return how many segment ends got the outline's widths, sides curbs, and sides run-off borders
	 */
	private int[] surfaces(utils.undo.UndoGroup undo, String[] note, boolean splitEnds)
	{
		int widened = 0, curbed = 0, runoffBordered = 0;
		if (widthsCheck.isSelected() && editorFrame.getVariableBorderWidth() && !outlines.isEmpty())
		{
			editorFrame.refresh();
			progress("Giving the track the widths of its surface's outline...");
			widened = outlineWidths(undo);
			if (splitEnds && (curbsCheck.isSelected() || runoffsCheck.isSelected()))
			{
				road = roadPlan(false, curbsCheck.isSelected(), runoffsCheck.isSelected());
				// (where along the track as the road's plan measures it, the widths just
				// given: the sides' plan was made before them)
				List<Double> cuts = road == null ? new ArrayList<Double>() : cuts(new ArrayList<Double>(), road, road.alongStart);
				if (!cuts.isEmpty() && split(cuts, road.alongStart, undo) > 0)
				{
					editorFrame.refresh();
					plan = planSides();
					int again = outlineWidths(undo);
					if (again > 0)
						widened = again;
				}
			}
		}
		if (curbsCheck.isSelected() && !kerbs.isEmpty())
		{
			editorFrame.refresh();
			progress("Giving the sides the curbs of the kerbs...");
			road = roadPlan(false, true, false);
			// one width all round (variable widths being experimental): every barrier stays
			// where it is as the curbs go in, as if locked, the sides narrower by the curbs
			utils.circuit.BarrierLock.Held all = editorFrame.getVariableBorderWidth() ? null : utils.circuit.BarrierLock.holdAll(editorFrame);
			utils.undo.UndoInterface step = road == null ? null : RoadSurface.applyCurbs(editorFrame, road);
			if (step != null)
			{
				undo.add(step);
				curbed = road.curbs.size();
				if (all != null)
				{
					utils.circuit.BarrierLock.Result kept = utils.circuit.BarrierLock.restore(editorFrame, all, null);
					undo.add(kept.step);
				}
			}
		}
		// CSR, experimental: the narrow run-offs along the road, where there's no kerb, as the sides' borders
		// (with no run-offs at all, still: a plan border left from an import before is cleared, if the user said so)
		if (runoffsCheck.isSelected() && (!runoffs.isEmpty() || clearStaleRunoffs) && RoadSurface.runoffBordersAllowed(editorFrame))
		{
			editorFrame.refresh();
			progress("Giving the sides the borders of the narrow run-offs...");
			road = roadPlan(false, curbsCheck.isSelected(), true);
			utils.undo.UndoInterface step = road == null ? null : RoadSurface.applyRunoffBorders(editorFrame, road, clearStaleRunoffs);
			if (step != null)
			{
				undo.add(step);
				runoffBordered = road.runoffBorders.size();
				runoffsCleared += road.runoffBordersCleared;
			}
			if (road != null && !runoffs.isEmpty())
				note[0] = (runoffBordered == 0 ? "No run-off became a border." : "") + runoffBorderStats(road);
		}
		else if (runoffsCheck.isSelected() && !runoffs.isEmpty())
		{
			note[0] = !editorFrame.getVariableTrackWidth()
				? "No run-off became a border: that needs CSR with the experimental variable widths preference on, and a version 4 track."
				: "No run-off became a border: the road is one width all round (no widths of its own from OpenStreetMap's outline).";
		}
		// the track drawn as it is now: what's measured next (the sides out to the
		// barriers, the zippers) goes out from the borders just given
		editorFrame.refresh();
		// CSR, experimental: the short pieces the curbs' and borders' ends taper into
		// split off now (tapered at the end of the import), every time the borders
		// are given (after a split, a border can start somewhere new), and their ends
		// given the outline's widths and borders like every other end
		if (taperDepth < TAPER_ROUNDS && editorFrame.getVariableBorderWidth() && (curbsCheck.isSelected() || runoffsCheck.isSelected()))
		{
			int split = BorderTapering.split(editorFrame, undo);
			if (split > 0)
			{
				taperSplits += split;
				taperDepth++;
				try
				{
					int[] again = surfaces(undo, note, false);
					widened = Math.max(widened, again[0]);
					curbed = Math.max(curbed, again[1]);
					runoffBordered = Math.max(runoffBordered, again[2]);
				}
				finally
				{
					taperDepth--;
				}
			}
		}
		return new int[] { widened, curbed, runoffBordered };
	}

	/** the taper pieces split off in this import so far (surfaces) */
	private int					taperSplits;
	/** how many times surfaces is splitting taper pieces inside itself */
	private int					taperDepth;
	/** how many times the borders are given again for new taper pieces, at most */
	private static final int	TAPER_ROUNDS	= 3;

	/**
	 * Gives the track the widths of its surface's outline where the outline gives
	 * them (Track widths from the outline asked for, CSR's variable widths), at every
	 * segment end as the segments are now.
	 *
	 * @return how many segment ends the outline gave widths, 0 when it gave none or
	 *         isn't asked for
	 */
	private int outlineWidths(utils.undo.UndoGroup undo)
	{
		if (!widthsCheck.isSelected() || !editorFrame.getVariableBorderWidth() || outlines.isEmpty())
			return 0;
		RoadSurface.Plan widths = roadPlan(true, false, false);
		utils.undo.UndoInterface step = widths == null ? null : RoadSurface.applyWidths(editorFrame, widths);
		if (step == null)
			return 0;
		undo.add(step);
		editorFrame.refresh();
		return widths.outlined;
	}

	/** @return whether it's done (and the dialog can close) */
	private boolean applying(boolean withHeights)
	{
		utils.undo.UndoGroup undo = new utils.undo.UndoGroup();
		// the track as the file has it (just built from OpenStreetMap, its arcs and
		// radii aren't yet the floats saving keeps): measured as importing again after
		// it's saved would measure it, so that import finds what this one did
		plugin.torcs.RoundTrip.normalize(editorFrame);
		editorFrame.refresh();
		// the locked barriers stay where they are as the road and its curbs change
		utils.circuit.BarrierLock.Held held = utils.circuit.BarrierLock.hold(editorFrame);
		List<Double> cuts = cuts();
		if (!cuts.isEmpty())
			progress("Splitting " + cuts.size() + " segment" + (cuts.size() == 1 ? "" : "s") + " where barriers or kerbs end...");
		int splits = cuts.isEmpty() ? 0 : split(cuts, undo);
		if (splits > 0)
		{
			// the sides again, for the segments as they are now
			editorFrame.refresh();
			progress("Matching the sides to the barriers again, for the segments as they are now...");
			plan = planSides();
			// once more where the sides matched again still need segment ends (a long
			// side's barrier curving in towards the track: BarrierSides.bulges)
			List<Double> again = endsCheck.isSelected() && positionsCheck.isSelected() ? cuts(plan) : new ArrayList<Double>();
			int more = again.isEmpty() ? 0 : split(again, undo);
			if (more > 0)
			{
				splits += more;
				editorFrame.refresh();
				plan = planSides();
			}
		}
		// CSR, experimental: the track's widths from the outline, then the curbs from
		// the kerbs on the road as it is then, then the barriers beyond them
		String[] runoffNoteOut = { null };
		taperSplits = 0;
		int[] roadDone = surfaces(undo, runoffNoteOut, true);
		int widened = roadDone[0], curbed = roadDone[1], runoffBordered = roadDone[2];
		// what the run-off borders found, or why there are none (for the summary)
		String runoffNote = runoffNoteOut[0];
		if (widened + curbed + runoffBordered + taperSplits > 0)
		{
			utils.circuit.BarrierLock.Result kept = utils.circuit.BarrierLock.restore(editorFrame, held, null);
			undo.add(kept.step);
			// the barriers again, out from the road and curbs as they are now
			editorFrame.refresh();
			progress("Matching the sides to the barriers again, for the road as it is now...");
			plan = planSides();
			// the ends that plan asks for (out from the borders the road has now, a
			// barrier can need one the plan before them didn't: a long side's barrier
			// curving in), split now, their ends given their widths and curbs too, till
			// the sides on the pieces need no more (how many pieces a curving barrier
			// needs is worked out from the side before it's split)
			for (int round = 0; round < SPLIT_ROUNDS; round++)
			{
				List<Double> again = endsCheck.isSelected() && positionsCheck.isSelected() ? cuts(plan) : new ArrayList<Double>();
				int more = again.isEmpty() ? 0 : split(again, undo);
				if (more == 0)
					break;
				splits += more;
				editorFrame.refresh();
				int[] road = surfaces(undo, runoffNoteOut, false);
				widened = Math.max(widened, road[0]);
				curbed = Math.max(curbed, road[1]);
				runoffBordered = Math.max(runoffBordered, road[2]);
				runoffNote = runoffNoteOut[0];
				plan = planSides();
			}
		}
		// CSR, experimental: the hairpins' zippers: segments split where they need
		// segment ends, the sides matched again, until they need none, then their sides
		// given the zippers' widths
		int zipped = 0, zips = 0, zipSplits = 0, zipJoins = 0;
		if (editorFrame.getVariableBorderWidth() && positionsCheck.isSelected())
		{
			utils.circuit.Zipper.Result zip = null;
			for (int round = 0; round < ZIP_ROUNDS; round++)
			{
				progress("Working out the sides inside the hairpins...");
				zip = utils.circuit.Zipper.zip(editorFrame, plan, zipperLines(), zip, round == ZIP_ROUNDS - 1);
				// the ends the sides matched again ask for too (as the track's sides are
				// now, split for the zippers: a long side's barrier curving away), so the
				// plan the sides get has every end it asks for, as importing again would
				List<Double> planCuts = endsCheck.isSelected() ? cuts(plan, zip) : new ArrayList<Double>();
				// (the last time round: as they are, the zippers that need more cuts left out)
				if (zip.cuts.isEmpty() && zip.joins.isEmpty() && planCuts.isEmpty() || round == ZIP_ROUNDS - 1)
					break;
				progress("Splitting segments inside " + zip.regions.size() + " hairpin" + (zip.regions.size() == 1 ? "" : "s") + "...");
				// the ends the seams don't have, by the segment after each (the splits move
				// where along the track the plan has them a little)
				List<utils.circuit.Segment> joinBefore = segmentsAfter(zip.joins, plan.alongStart);
				int split = split(mergedCuts(exactCuts(zip.cuts, plan.alongStart), planCuts), undo);
				zipSplits += split;
				// each joined to the one after (an end moved: a cut where it goes, and this
				// where it was)
				int joined = joinAt(joinBefore, undo);
				zipJoins += joined;
				if (split + joined == 0)
					break;
				editorFrame.refresh();
				// the new segment ends their widths, curbs and run-off borders too (split,
				// they're between their neighbours'), as importing again would give them
				int[] again = surfaces(undo, runoffNoteOut, false);
				if (again[0] > 0)
					widened = again[0];
				curbed = Math.max(curbed, again[1]);
				runoffBordered = Math.max(runoffBordered, again[2]);
				runoffNote = runoffNoteOut[0];
				plan = planSides();
			}
			if (zip != null)
			{
				// the zippers that need no more cuts (the others' sides as matched)
				zipped = utils.circuit.Zipper.apply(editorFrame, plan, zip);
				zips = zip.ready;
			}
		}
		if (!plan.changes.isEmpty())
		{
			progress("Adding the barriers to " + plan.changes.size() + " segment side" + (plan.changes.size() == 1 ? "" : "s") + "...");
			// only the barriers' types: the sides keep their widths
			plan.typesOnly = !positionsCheck.isSelected();
			undo.add(BarrierSides.apply(editorFrame, plan));
		}
		// the walls an import before put in the borders (at a distance out), gone: made again below where they still are
		if (!plan.changes.isEmpty() && positionsCheck.isSelected() && editorFrame.getVariableBorderWidth())
			clearImportedWalls(undo);
		// a wall and a fence side by side, with a barrier beyond: one wall with a fence in the border
		combinedMade = 0;
		if (!plan.changes.isEmpty() && positionsCheck.isSelected() && editorFrame.getVariableBorderWidth()
			&& (!combinedBins[0].isEmpty() || !combinedBins[1].isEmpty()))
		{
			editorFrame.refresh();
			combinedMade = combinedWalls(undo);
		}
		// two parts of the track's sides that end on one barrier, or on barriers close
		// together, kept apart: trackgen's terrain goes round their edges as one outline
		int[] untangled = new int[2];
		if (!plan.changes.isEmpty() && positionsCheck.isSelected())
		{
			editorFrame.refresh();
			progress("Keeping the sides of two parts of the track apart for trackgen's terrain...");
			utils.undo.UndoInterface step = BarrierSides.untangle(editorFrame, untangled);
			if (step != null)
				undo.add(step);
		}
		// the sides with no barrier meeting a side with none at one corner, not
		// stepping to their own width there (a crack once they have the ground's heights)
		int[] gapsJoined = new int[1];
		if (!plan.changes.isEmpty() && positionsCheck.isSelected() && editorFrame.getVariableBorderWidth())
		{
			editorFrame.refresh();
			undo.add(BarrierSides.joinGaps(editorFrame, plan, gapsJoined));
		}
		int fitted = 0;
		if (withHeights && positionsCheck.isSelected() && heights != null && !plan.changes.isEmpty())
		{
			// the sides built first: their outer corners are on the barriers then
			editorFrame.refresh();
			progress("Giving the sides the ground's heights at the barriers...");
			BarrierSides.Ground ground = ground();
			undo.add(BarrierSides.sideHeights(editorFrame, plan, ground));
			// (the side ends at walls put at the road's level: what the side heights
			// asked for; the splits after also ask along the sides between their ends)
			wallEnds = wallsLevelled.size();
			wallEndsBy = wallsLevelledBy;
			if (fitCheck.isSelected())
				fitted = fit(ground, undo);
		}
		// the sides' corners where they meet at one height (no vertical holes): each side
		// builds its corners from its own segment's edge, and the track climbs across a
		// corner (a zipper's shared corners, and corners partway along another's edge)
		int levelled = 0;
		if (!plan.changes.isEmpty() && editorFrame.getVariableBorderWidth())
		{
			editorFrame.refresh();
			int[] count = new int[1];
			undo.add(BarrierSides.levelSharedCorners(editorFrame, count));
			levelled = count[0];
		}
		// the sides' surfaces, from the ground they're on with their widths as they are now
		int surfaced = 0, stripped = 0;
		if (surfacesCheck.isSelected() && (!grounds.isEmpty() || !runoffs.isEmpty()))
		{
			editorFrame.refresh();
			progress("Giving the sides the surfaces of the ground beside the track...");
			// CSR, experimental: the surfaces across each side, as strips (SideStrip)
			List<RoadSurface.SideSurface> sides = editorFrame.getVariableBorderWidth() ? RoadSurface.sideStrips(editorFrame, grounds())
				: RoadSurface.sideSurfaces(editorFrame, grounds());
			utils.undo.UndoInterface step = RoadSurface.applySideSurfaces(editorFrame, sides);
			if (step != null)
			{
				undo.add(step);
				surfaced = sides.size();
				for (RoadSurface.SideSurface side : sides)
					if (side.strips != null && !side.strips.isEmpty())
						stripped++;
			}
		}
		// CSR, experimental: a curb's or a plan border's end next to a side with none
		// tapers into it, so the side's edge doesn't drop there (a vertical gap)
		int[] tapered = { 0, 0 };
		if (editorFrame.getVariableBorderWidth() && (curbsCheck.isSelected() || runoffsCheck.isSelected()))
		{
			editorFrame.refresh();
			progress("Tapering the curbs' and borders' ends...");
			tapered = BorderTapering.apply(editorFrame, undo);
			tapered[0] += taperSplits;
			taperSplits = 0;
		}
		// CSR, experimental: no side past its curve's centre (the game would fold it over)
		int[] capped = { 0 };
		if (editorFrame.getVariableBorderWidth())
			undo.add(RoadSurface.capSidesAtCentres(editorFrame, capped));
		// CSR, experimental: one height along each kerb's curbs, so they meet
		int[] curbsLevelled = { 0 };
		if (editorFrame.getVariableBorderWidth())
			undo.add(RoadSurface.levelCurbHeights(editorFrame, curbsLevelled));
		// no start width or height where a border or its curb carries on from the segment before
		int[] tidied = { 0 };
		undo.add(RoadSurface.tidyStarts(editorFrame, tidied));
		// the paved run-offs don't give the sides a surface (they only split segments)
		// the marshal posts, as objects
		int marshals = 0;
		if (marshalCheck.isSelected() && editorFrame.hasGraphicObjects() && !marshalPosts.isEmpty())
		{
			List<double[]> xy = new ArrayList<double[]>();
			List<String> labels = new ArrayList<String>();
			for (Barriers.MarshalPost p : marshalPosts)
			{
				xy.add(frame.xy(p.lat, p.lon));
				labels.add(p.label);
			}
			utils.undo.UndoInterface step = utils.circuit.MarshalPosts.place(editorFrame, xy, labels);
			if (step != null)
			{
				undo.add(step);
				marshals = xy.size();
			}
		}
		if (undo.isEmpty())
		{
			progress("Done: nothing to change.");
			JOptionPane.showMessageDialog(this, "Done: nothing to change. The sides already follow the barriers as planned.", TITLE,
				JOptionPane.INFORMATION_MESSAGE);
			return false;
		}
		int allSplits = splits + fitted + tapered[0];
		// (made again from the download and the dialog's settings, kept in the project)
		utils.undo.Undo.addReproducible(undo, "adding the barriers from OpenStreetMap" + (allSplits > 0 ? " and splitting " + allSplits + " segment" + (allSplits == 1 ? "" : "s") : ""));
		editorFrame.documentIsModified = true;
		progress("Drawing the track...");
		editorFrame.refresh();
		progress("Done: the barriers are added.");
		int follow = plan.matched[0] + plan.matched[1], gaps = plan.gaps[0] + plan.gaps[1];
		// one result a line
		List<String> results = new ArrayList<String>();
		results.add(follow + " segment side" + (follow == 1 ? " follows" : "s follow") + " a barrier now.");
		if (gaps > 0)
			results.add(gaps + " segment side" + (gaps == 1 ? " has" : "s have") + " no barrier.");
		if (plan.shortOfCenter > 0 && !plan.typesOnly)
			results.add(plan.shortOfCenter + " segment side" + (plan.shortOfCenter == 1 ? " stops" : "s stop")
				+ " short of the center of the curve it's the inside of: out to its barrier the game would fold it over"
				+ " (with one width all round the hairpins aren't zipped).");
		if (splits > 0)
			results.add(splits + " segment" + (splits == 1 ? " was" : "s were") + " split where barriers or kerbs end.");
		if (widened > 0)
			results.add(widened + " segment end" + (widened == 1 ? " has" : "s have") + " the track widths of its surface's outline.");
		if (zips > 0)
			results.add(zipped + " segment side" + (zipped == 1 ? " is" : "s are") + " zipped in " + zips + " corner" + (zips == 1 ? "" : "s")
				+ " where the sides would overlap: they end where they meet, every corner shared" + zipEdits(zipSplits, zipJoins)
				+ ".");
		if (untangled[0] > 0)
			results.add(String.format(Locale.US, "%d side%s pulled in up to %.2f m: %s outer edge came within %.1f m of another part of the track's,"
				+ " which trackgen's terrain can't go between.", untangled[0], untangled[0] == 1 ? " was" : "s were", untangled[1] / 100.0,
				untangled[0] == 1 ? "its" : "their", BarrierSides.EDGE_GAP));
		if (wallEnds > 0)
			results.add(String.format(Locale.US, "%d side corner%s at walls near the road %s at its level (the ground there was up to %.2f m off it).",
				wallEnds, wallEnds == 1 ? "" : "s", wallEnds == 1 ? "is" : "are", wallEndsBy));
		if (levelled > 0)
			results.add(levelled + " corner" + (levelled == 1 ? " where sides meet was" : "s where sides meet were") + " given one height, so there's no vertical hole there.");
		if (marshals > 0)
			results.add(marshals + " marshal post" + (marshals == 1 ? " is an object" : "s are objects") + " of the type \"" + utils.circuit.MarshalPosts.TYPE + "\".");
		if (surfaced > 0)
			results.add(surfaced + " segment side" + (surfaced == 1 ? " has the surface of the ground it's on" : "s have the surfaces of the ground they're on")
				+ (stripped > 0 ? ", " + stripped + " with strips of other surfaces across " + (stripped == 1 ? "it." : "them.") : "."));
		if (curbed > 0)
			results.add(curbed + " segment side" + (curbed == 1 ? " has a curb" : "s have curbs") + " from the kerbs.");
		if (tapered[1] > 0)
			results.add(tapered[1] + " segment side" + (tapered[1] == 1 ? " tapers" : "s taper") + " a curb's or a border's end into a side with none"
				+ (tapered[0] > 0 ? " (" + tapered[0] + " split off for it)" : "") + ".");
		if (runoffBordered > 0)
			results.add(runoffBordered + " segment side" + (runoffBordered == 1 ? "'s border is" : "s' borders are") + " a narrow run-off.");
		if (runoffsCleared > 0)
			results.add(runoffsCleared + " segment side" + (runoffsCleared == 1 ? "'s plan border was" : "s' plan borders were")
				+ " cleared, with no run-off beside " + (runoffsCleared == 1 ? "it" : "them") + " (a curb inside one kept as its border).");
		if (runoffNote != null && !runoffNote.trim().isEmpty())
			results.add(runoffNote.trim());
		if (withHeights && heights != null)
		{
			results.add(plan.heights + " side height" + (plan.heights == 1 ? " is" : "s are") + " the ground's at the barriers (" + heights.source + ").");
			if (groundPoints > 0)
				results.add(String.format(Locale.US, "The ground's heights were moved %+.2f m to the road's (the middle difference at %d points around the lap).",
					groundOffset, groundPoints));
		}
		if (fitted > 0)
			results.add(fitted + " segment" + (fitted == 1 ? " was" : "s were") + " split where a side's edge was more than "
				+ String.format(Locale.US, "%.2f", off()).replaceFirst("0$", "") + " m off the ground.");
		StringBuilder message = new StringBuilder("Done: the barriers are added.\n");
		for (String r : results)
			message.append("\n\u2022 ").append(r);
		JOptionPane.showMessageDialog(this, message.toString(), TITLE, JOptionPane.INFORMATION_MESSAGE);
		return true;
	}
}
