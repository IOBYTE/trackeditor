package gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Path2D;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingWorker;

import utils.TrackFitter;
import utils.geo.Barriers;
import utils.geo.RacewayCrossings;
import utils.geo.EdgeHeights;
import utils.geo.ElevationSource;
import utils.geo.RacewayFit;
import utils.geo.RacewayLoop;
import utils.geo.Raceways;
import utils.geo.RoadBridges;

/**
 * Imports a track from OpenStreetMap: the map to find the circuit, its raceways
 * downloaded and the main circuit's ways (or a layout OpenStreetMap maps) chained
 * into the center line, already in place on the earth (the start's latitude,
 * longitude and heading, the Georeference), and its edges' heights from a terrain
 * service (USGS in the United States). Once the track is made, what was downloaded
 * for it is kept in the new track's source folder (saveDownloads, utils.SourceFolder).
 */
public class OsmImportDialog extends JDialog
{
	private static final long		serialVersionUID	= 1L;
	private static final Color		OK					= new Color(0x3B, 0x6D, 0x11);
	private static final Color		BAD					= new Color(0xA3, 0x2D, 0x2D);
	private static final Color		WARN				= new Color(0x85, 0x4F, 0x0B);
	private static final double		INSET				= 0.5;
	private static final String		FLAT				= "None (flat)";

	private final JLabel			fileInfo			= new JLabel(" ");
	private final OsmMapPanel		map					= new OsmMapPanel();
	private final ProfilePanel		profile				= new ProfilePanel();

	private final JTextField		findField			= new JTextField(16);
	private final JButton			findButton			= new JButton("Find");
	// the place search running, null for none
	private SwingWorker<?, ?>		finding				= null;
	private final JTextField		centerField			= new JTextField(16);
	private final JTextField		radiusField			= new JTextField("3", 3);
	private final JTextField		excludeField		= new JTextField(Raceways.DEFAULT_EXCLUDE, 16);
	private final JButton			racewaysButton		= new JButton("Download raceways");
	private final JLabel			racewayInfo			= new JLabel(" ");

	private final JComboBox<Object>	sourceCombo			= new JComboBox<Object>();
	private final JLabel			creditLabel			= new JLabel(" ");
	/** true while the dialog sets the source itself */
	private boolean					choosingSource;
	private final JTextField		spacingField		= new JTextField("4", 4);
	private final JButton			heightsButton		= new JButton("Download elevations");
	private final JLabel			heightsInfo			= new JLabel(" ");

	private final JTextField		sampleField			= new JTextField(4);
	private final JTextField		trackStepField		= new JTextField(4);
	private final JTextField		widthSmoothField	= new JTextField(4);
	private final JTextField		heightSmoothField	= new JTextField(4);
	/** what the editor last put in heightSmoothField (from the elevation data's resolution); null: the user's own value is there */
	private String					heightSuggested;
	private final JTextField		headingTolField		= new JTextField(4);
	private final JTextField		widthTolField		= new JTextField(4);
	private final JCheckBox			spiralCheck			= new JCheckBox("Spirals in corners, where the edges stay within");
	private final JTextField		spiralTolField		= new JTextField(4);
	/** how far the center line's and the outline's smoothing splines through OpenStreetMap's points may be from them (RacewayLoop, SmoothingSpline) */
	private final JTextField		splineTolField		= new JTextField(number(utils.geo.SmoothingSpline.TOLERANCE), 4);
	private final JCheckBox			barriersCheck		= new JCheckBox("Then add barriers from OpenStreetMap", true);
	/** Get Background Image after the import (and after the barriers, when they're added too) */
	private final JCheckBox			backgroundCheck		= new JCheckBox("Then get a background image", true);
	/** the terrain's elevation map made after the import (and after the barriers, when they're added too) */
	private final JCheckBox			elevationMapCheck	= new JCheckBox("Then generate a terrain elevation map", true);
	/** whether the barriers can be added: as File > Import shows them (EditorFrame.barriersShown) */
	private final boolean			barriersAllowed;
	private final JTextField		widthField			= new JTextField("12", 4);
	private final JTextField		straightenField		= new JTextField(number(RacewayLoop.STRAIGHTEN), 4);
	private final JCheckBox			kerbCheck			= new JCheckBox(KERB_TEXT, true);
	private static final String		KERB_TEXT			= "Put segment ends where kerbs end";
	/** the kerbs OpenStreetMap maps beside the raceways (Barriers.parseKerbs) */
	private List<Barriers.Kerb>		kerbs				= new ArrayList<Barriers.Kerb>();
	/** how far beyond the track's edge a kerb can be and be beside it, m */
	private static final double		KERB_NEAR			= 3;
	/** a kerb shorter than this along the track has no ends of its own, m */
	private static final double		KERB_MIN			= 2;
	/** an area kerb's taper ends where it's this much of its full width across */
	private static final double		KERB_FULL			= 0.8;
	/** an area kerb narrower than this has no tapers to find, m */
	private static final double		KERB_TAPER_WIDTH	= 0.3;
	private final JLabel			startInfo			= new JLabel(" ");
	/** what a click on the map does: sets the start, marks a straight or moves the search center */
	private final javax.swing.JRadioButton	clickStart	= new javax.swing.JRadioButton("Sets the start");
	private final javax.swing.JRadioButton	clickCenter	= new javax.swing.JRadioButton("Moves the search center", true);
	private final javax.swing.JRadioButton	clickStraight	= new javax.swing.JRadioButton("Marks a straight");
	private final JButton			clearMarksButton	= new JButton("Clear");
	private final JLabel			marksInfo			= new JLabel("None: choose Marks a straight, then click both ends of one.");
	private final JCheckBox			roundCheck			= new JCheckBox("Round the center line where it turns tighter than the road is wide", true);
	private final JLabel			tightInfo			= new JLabel(" ");
	/** where OpenStreetMap's line turned tighter than the road is wide (RacewayLoop.tightPlaces), before it was rounded; null for no loop */
	private List<int[]>				tightFound;
	/** how far rounding them moved the line at most, m (0 when it wasn't), and how many places are still tight */
	private double					tightMoved;
	private int						tightLeft;
	/** the straights marked: each its two ends' latitude and longitude, on OpenStreetMap's line */
	private final List<double[]>	marks				= new ArrayList<double[]>();
	/** one end of a straight clicked, waiting for the other, or null */
	private double[]				markStart;
	/** the marked straights as they are on the loop, for the map */
	private List<double[]>			marksShown			= new ArrayList<double[]>();

	/** the map's marked straights, and the end waiting for the other */
	private void buildLoopMarksShown()
	{
		map.setMarks(marksShown, markStart);
	}
	private final JButton			importButton		= new JButton("Import...");

	/** the loop's center line and widths from its first point, as RacewayLoop.data has them (no heights) */
	private double[][]				data;
	private List<Raceways.Way>		allWays				= new ArrayList<Raceways.Way>();
	// the outline of the track's surface where OpenStreetMap maps it, for the edges: with
	// variable widths (CSR, experimental) the track's, else the one width it gets all
	// round (the width most of it has)
	private List<Raceways.Outline>	outlines			= new ArrayList<Raceways.Outline>();
	/**
	 * whether the track is imported with its widths as they change along it (CSR's
	 * experimental preference): else it's one width all round, and the width
	 * smoothing and tolerance aren't shown or used
	 */
	private final boolean			variableWidths;
	// the public roads around the raceways, when they don't join up into a lap
	// on their own (a circuit like Le Mans), and the stretches of them joining it
	private RoadBridges.Roads		roads				= null;
	private boolean					roadsAsked			= false;
	private RoadBridges.Result		bridged				= null;
	private List<Raceways.Way>		mainWays			= new ArrayList<Raceways.Way>();
	private List<RacewayCrossings.Crossing> crossings 	= new ArrayList<RacewayCrossings.Crossing>();
	private boolean 				crossingsAsked	 	= false;
	private String 					crossingsJson;
	public static final String 		CROSSINGS_SAVED 	= "osm_crossings.json";
	private List<RacewayCrossings.Feature> crossingFeatures = new ArrayList<RacewayCrossings.Feature>();
	/** why the crossings' download failed, in short, or null */
	private String					crossingsFailed;
	/** why the crossings' download failed, in full (each server's answer), for the tooltip; null when it didn't */
	private String					crossingsFailedDetail;
	/** how long the elevations wait at their end for the crossings' download, s */
	private static final long		CROSSINGS_WAIT		= 150;
	/** the crossings' download: apart from worker, so the elevations can be downloaded while it runs */
	private SwingWorker<?, ?>		crossingsWorker;
	private RacewayFit				fit;
	private EdgeHeights				heights;
	/** the source the heights were downloaded from (ElevationSource.name) */
	private String					heightsSource;
	/**
	 * whether the track is level across (no banking), its climbs and dips kept: the
	 * heights' data too coarse for banking (EdgeHeights.BANKING_SPACING), or at that
	 * spacing and not wanted for it
	 */
	private boolean					bankingLevel;
	/** the raceways' download and the roads', kept in the track's source folder (saveDownloads) */
	private String					racewaysJson, roadsJson;
	/** writes the edges' heights downloaded (EdgeHeights.writeBounds), or null when none were downloaded */
	private BoundsWriter			boundsWriter;

	private interface BoundsWriter
	{
		void write(File file, String name) throws IOException;
	}
	private SwingWorker<?, ?>		worker;

	private TrackFitter.Result	result;
	/** what the track was imported from and how, to import it again (reimport) */
	private double[][]				importedData;
	private double[]				importedStart;
	private TrackFitter.Options	importedOptions;

	/** the raceway's loop: data is it from its first point, as drawn */
	private RacewayLoop				loop;
	/** the loop's point the track starts at */
	private int						loopStart;
	/** whether the start was clicked, not guessed */
	private boolean					startClicked;
	// the circuit's layouts OpenStreetMap maps (route=raceway relations), the one
	// the lap is made of (null for the raceways' main circuit), the one Find found,
	// and whether the start is the layout's start-finish line
	private List<Raceways.Layout>	layouts				= new ArrayList<Raceways.Layout>();
	private final JComboBox<Object>	layoutCombo			= new JComboBox<Object>();
	private boolean					choosingLayout		= false;
	private long					foundLayout			= 0;
	private boolean					startFromLayout		= false;
	// the start and finish lines OpenStreetMap marks on the raceways (Raceways.parseStarts),
	// and whether the start is one of them
	private List<double[]>			starts				= new ArrayList<double[]>();
	private boolean					startFromTag		= false;
	/** which line the start is at, from the layout or the raceway's tags: its place in Raceways.START_KINDS */
	private int						startKind			= -1;
	/** how far from the lap a marked start or finish line can be and be its, m */
	private static final double		START_NEAR			= 20;
	private static final String		NO_LAYOUT			= "None: the main circuit of the raceways";
	/** the width the loop was built with */
	private double					loopWidth;
	private static final String		TITLE				= "Import Track from OpenStreetMap";
	/** how near the loop a click must be to move the start there, m */
	private static final double		START_REACH			= 150;

	/** @return the elevation source the imported track's heights were downloaded from; null for none */
	public String elevationSource()
	{
		return heights != null ? heightsSource : null;
	}

	/** @return whether to get a background image after the import (BackgroundImageDialog) */
	public boolean wantsBackgroundImage()
	{
		return backgroundCheck.isSelected();
	}

	/** @return whether to generate the terrain's elevation map after the import (ElevationMapDialog) */
	public boolean wantsElevationMap()
	{
		return elevationMapCheck.isSelected();
	}

	/** how the track was imported: importSettings, worked out on Import */
	private String					importedSettings;

	/**
	 * @return how the track was imported, a line each: when, from which of
	 *         OpenStreetMap's data, the circuit and its start, and every setting the
	 *         import used (for the project: Properties.getOsmImport); null before an import
	 */
	public String importSettings()
	{
		return importedSettings;
	}

	/** @return the import's settings as importSettings has them */
	private String describe(TrackFitter.Options options)
	{
		StringBuilder b = new StringBuilder();
		java.util.function.BiConsumer<String, String> line = (k, v) -> b.append(b.length() == 0 ? "" : "\n").append(k).append(": ").append(v);
		line.accept("Imported from OpenStreetMap", java.time.format.DateTimeFormatter.ISO_INSTANT.format(java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)));
		String built = utils.TrackEditor.jarCreated();
		line.accept("Editor's jar created", built != null ? built : "not known (not run from a jar)");
		String osm = osmTimestamp();
		line.accept("OpenStreetMap's data as of", osm != null ? osm : "not known");
		Raceways.Layout layout = chosenLayout();
		line.accept("Circuit", layout != null ? layout.toString() + " (relation " + layout.id + ")"
			: "the main circuit of the raceways, leaving out " + excludeField.getText());
		if (loop != null)
		{
			double[] at = loop.latLon(loop.x[loopStart], loop.y[loopStart]);
			line.accept("Loop", String.format(Locale.US, "%.3f km, %d of its %d points with both edges from the outline", loop.length() / 1000, loop.outlined(), loop.size()));
			line.accept("Start", String.format(Locale.US, "%.7f, %.7f", at[0], at[1]));
		}
		line.accept("Width where OpenStreetMap has none", number(loopWidth) + " m");
		line.accept("Straighten", loopStraighten > 0 ? number(loopStraighten) + " m" : "none");
		line.accept("Tight corners", tightReport());
		line.accept("Splines through OpenStreetMap's points", loopSpline > 0 ? "within " + number(loopSpline) + " m, sharp corners kept" : "none");
		line.accept("Sample spacing", number(options.sampleSpacing) + " m");
		line.accept("Track step", number(options.trackStep) + " m");
		line.accept("Line smoothing", options.centre != null ? "none (the center line is the spline)" : number(options.smoothing) + " m (made straight, off the spline)");
		line.accept("Width smoothing", number(options.widthSmoothing) + " m");
		line.accept("Height profile", options.heightSpline > 0 ? "a spline within " + number(options.heightSpline) + " m of the elevation data, segments within "
			+ number(options.heightTolerance) + " m" : options.heightSmoothing > 0 ? "smoothed " + number(options.heightSmoothing) + " m" : "as the data has them");
		line.accept("Heading tolerance", number(options.headingTolerance) + " rad");
		line.accept("Width tolerance", options.widthTolerance >= 1e9 ? "none (one width all round)" : number(options.widthTolerance) + " m");
		line.accept("Spirals", options.spirals ? "within " + number(options.spiralTolerance) + " m" : "none");
		line.accept("Segments ending at kerbs", kerbCheck.isSelected() ? "yes" : "no");
		line.accept("Heights", heights != null ? heightsSource + (Double.isNaN(heights.resolution) ? ""
			: String.format(Locale.US, ", data %s m apart at the coarsest", number(heights.resolution))) : "none (flat)");
		if (heights != null)
			line.accept("Banking", bankingLevel ? "none (level across at the center line's heights: the elevation data too coarse, or not wanted, for banking)"
				: "from the heights");
		line.accept("Then", (wantsBarriers() ? "barriers" : "no barriers") + ", " + (wantsBackgroundImage() ? "a background image" : "no background image") + ", "
			+ (wantsElevationMap() ? "an elevation map" : "no elevation map"));
		if (result != null)
			line.accept("Result", result.summary().split("\\R")[0]);
		return b.toString();
	}

	/**
	 * @return what the import fitted the track to, to fit it again later
	 *         (utils.ImportRecord: kept in the track's source folder), or null before
	 *         an import
	 */
	public utils.ImportRecord importRecord()
	{
		if (importedData == null || importedOptions == null)
			return null;
		double from = loop != null && importedOptions.centre != null ? loop.alongSpline()[loopStart] : 0;
		return utils.ImportRecord.of(importedData, importedStart, importedOptions, importedOptions.centre, from);
	}

	/** @return whether to add the barriers from OpenStreetMap after the import (OsmFeaturesDialog) */
	public boolean wantsBarriers()
	{
		return barriersAllowed && barriersCheck.isSelected();
	}

	/** Keeps where it is and how big for next time, however it closes. */
	@Override
	public void dispose()
	{
		utils.Project project = getOwner() instanceof EditorFrame ? ((EditorFrame) getOwner()).getProject() : null;
		if (project != null && isShowing())
		{
			project.setOsmImportDialogX(getX());
			project.setOsmImportDialogY(getY());
			project.setOsmImportDialogWidth(getWidth());
			project.setOsmImportDialogHeight(getHeight());
		}
		super.dispose();
	}

	public OsmImportDialog(JFrame owner)
	{
		super(owner, TITLE, true);
		barriersAllowed = !(owner instanceof EditorFrame) || ((EditorFrame) owner).barriersShown();
		variableWidths = owner instanceof EditorFrame && ((EditorFrame) owner).getCsrExperimental();
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		addWindowListener(new WindowAdapter()
		{
			@Override
			public void windowClosed(WindowEvent e)
			{
				if (worker != null)
					worker.cancel(true);
				forgetCrossings();
				map.dispose();
			}
		});

		TrackFitter.Options defaults = new TrackFitter.Options();
		sampleField.setText(number(defaults.sampleSpacing));
		trackStepField.setText(number(defaults.trackStep));
		// the widths measured to the outline's splines, or OpenStreetMap's width tags: not smoothed again
		widthSmoothField.setText(number(0));
		suggestHeightSpline(heightSpline(1));
		headingTolField.setText(number(defaults.headingTolerance));
		widthTolField.setText(number(defaults.widthTolerance));
		spiralCheck.setSelected(defaults.spirals);
		spiralTolField.setText(number(defaults.spiralTolerance));
		spiralTolField.setEnabled(spiralCheck.isSelected());
		spiralCheck.addActionListener(e -> spiralTolField.setEnabled(spiralCheck.isSelected()));

		JPanel left = new JPanel(new BorderLayout(0, 6));
		JPanel top = new JPanel(new BorderLayout(0, 2));
		top.add(fileInfo, BorderLayout.SOUTH);
		left.add(top, BorderLayout.NORTH);
		map.setBorder(BorderFactory.createLineBorder(Color.GRAY));
		left.add(map, BorderLayout.CENTER);
		JPanel bottom = new JPanel(new BorderLayout(0, 2));
		JLabel hint = new JLabel("Drag to pan, the wheel to zoom. A click sets the start, marks a straight or moves the search center: choose under Map click.");
		hint.setFont(hint.getFont().deriveFont(Font.PLAIN, hint.getFont().getSize2D() - 1));
		bottom.add(hint, BorderLayout.NORTH);
		bottom.add(profile, BorderLayout.CENTER);
		left.add(bottom, BorderLayout.SOUTH);

		JPanel right = new JPanel();
		right.setLayout(new BoxLayout(right, BoxLayout.Y_AXIS));
		right.add(locationGroup());
		right.add(Box.createVerticalStrut(6));
		right.add(elevationGroup());
		right.add(Box.createVerticalStrut(6));
		right.add(optionsGroup());
		right.add(Box.createVerticalGlue());

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		JButton cancel = new JButton("Cancel");
		buttons.add(cancel);
		buttons.add(importButton);

		JPanel content = new JPanel(new BorderLayout(10, 8));
		content.setBorder(BorderFactory.createEmptyBorder(10, 10, 6, 10));
		content.add(left, BorderLayout.CENTER);
		// the options scroll when they don't fit: their messages (raceways, start,
		// heights) wrap to more lines once they're filled in, after the dialog is sized
		final javax.swing.JScrollPane rightScroll = new javax.swing.JScrollPane(right,
			javax.swing.ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER)
		{
			private static final long serialVersionUID = 1L;

			// wide enough for the options and the scroll bar, so its showing doesn't squeeze them
			@Override
			public java.awt.Dimension getPreferredSize()
			{
				java.awt.Dimension d = super.getPreferredSize();
				d.width += getVerticalScrollBar().getPreferredSize().width;
				return d;
			}
		};
		rightScroll.setBorder(BorderFactory.createEmptyBorder());
		rightScroll.getVerticalScrollBar().setUnitIncrement(16);
		content.add(rightScroll, BorderLayout.EAST);
		content.add(buttons, BorderLayout.SOUTH);
		setContentPane(content);
		getRootPane().setDefaultButton(importButton);

		centerField.addActionListener(e -> {
			double[] c = center();
			if (c != null)
				setCenter(c[0], c[1], map.getZoom() < 12 ? 14 : map.getZoom());
		});
		map.setClickListener((lat, lon) -> clicked(lat, lon));
		widthField.addActionListener(e -> buildLoop());
		straightenField.addActionListener(e -> buildLoop());
		roundCheck.addActionListener(e -> buildLoop());
		splineTolField.addActionListener(e -> buildLoop());
		splineTolField.addFocusListener(new java.awt.event.FocusAdapter()
		{
			@Override
			public void focusLost(java.awt.event.FocusEvent e)
			{
				if (loop != null && Math.abs(spline() - loopSpline) > 1e-9)
					buildLoop();
			}
		});
		straightenField.addFocusListener(new java.awt.event.FocusAdapter()
		{
			@Override
			public void focusLost(java.awt.event.FocusEvent e)
			{
				if (loop != null && Math.abs(straighten() - loopStraighten) > 1e-9)
					buildLoop();
			}
		});
		widthField.addFocusListener(new java.awt.event.FocusAdapter()
		{
			@Override
			public void focusLost(java.awt.event.FocusEvent e)
			{
				if (loop != null && Math.abs(trackWidth() - loopWidth) > 1e-9)
					buildLoop();
			}
		});
		javax.swing.ButtonGroup clickGroup = new javax.swing.ButtonGroup();
		clickGroup.add(clickStart);
		clickGroup.add(clickCenter);
		clickGroup.add(clickStraight);
		clickStraight.setToolTipText("Click where a straight begins, then where it ends: the track is made exactly straight between them. "
			+ "OpenStreetMap's line can wander a few meters along a long straight.");
		clickStraight.addActionListener(e -> showLoop());
		clearMarksButton.addActionListener(e -> {
			marks.clear();
			markStart = null;
			buildLoop();
		});
		clickStart.addActionListener(e -> showLoop());
		clickCenter.addActionListener(e -> showLoop());
		fileInfo.setText(html("Find the circuit: choose it, give the search center or click it on the map, then Download raceways.", null));
		racewaysButton.addActionListener(e -> downloadRaceways());
		findField.addActionListener(e -> find());
		findButton.addActionListener(e -> find());
		excludeField.addActionListener(e -> chooseMainCircuit());
		sourceCombo.addActionListener(e -> sourceChosen());
		heightsButton.addActionListener(e -> downloadHeights());
		cancel.addActionListener(e -> dispose());
		importButton.addActionListener(e -> doImport());

		map.setView(30, 0, 2);
		fillSources();
		updateState();
		pack();
		setMinimumSize(getSize());
		// where it was last time (the editor keeps it in its preferences, like the other dialogs)
		utils.Project project = owner instanceof EditorFrame ? ((EditorFrame) owner).getProject() : null;
		java.awt.Rectangle last = project == null || project.getOsmImportDialogWidth() <= 0 || project.getOsmImportDialogHeight() <= 0 ? null
			: new java.awt.Rectangle(project.getOsmImportDialogX(), project.getOsmImportDialogY(),
				Math.max(project.getOsmImportDialogWidth(), getWidth()), Math.max(project.getOsmImportDialogHeight(), getHeight()));
		if (last != null && OsmFeaturesDialog.onScreen(last))
			setBounds(last);
		else
			setLocationRelativeTo(owner);
	}

	/**
	 * @param zipped where the barriers' sides are zipped, m along the data's center
	 *            line (TrackFitter.Options.zipped)
	 * @return the track imported again as it was, with segments that end at
	 *         breaks (m along the data's center line), or null when it can't be
	 */
	public TrackFitter.Result reimport(double[] breaks, double[] zipped, TrackFitter.Zipped corners, double cornersTolerance)
	{
		if (importedData == null)
			return null;
		TrackFitter.Options options = importedOptions;
		TrackFitter.Zipped was = options.zippedCorners;
		double wasTolerance = options.zippedTolerance;
		options.breaks = breaks;
		options.zipped = zipped;
		if (corners != null)
		{
			options.zippedCorners = corners;
			options.zippedTolerance = cornersTolerance;
		}
		try
		{
			return TrackFitter.importData(importedData, importedStart, options);
		}
		catch (RuntimeException e)
		{
			return null;
		}
		finally
		{
			options.breaks = null;
			options.zipped = null;
			options.zippedCorners = was;
			options.zippedTolerance = wasTolerance;
		}
	}

	/** @return the imported track, or null when cancelled */
	public TrackFitter.Result getResult()
	{
		return result;
	}

	/** @return when OpenStreetMap's data the raceways are from was (UTC), or null when not known */
	public String osmTimestamp()
	{
		return Raceways.osmTimestamp(racewaysJson);
	}

	/** the raceways' download in a track's source folder */
	public static final String	RACEWAYS_SAVED	= "osm_raceways.json";
	/** the edges' heights downloaded, in a track's source folder (EdgeHeights.writeBounds) */
	public static final String	HEIGHTS_SAVED	= "edge_heights.csv";
	/** the public roads' download (for a circuit on public roads) in a track's source folder */
	public static final String	ROADS_SAVED		= "osm_roads.json";

	/**
	 * Keeps what was downloaded for the imported track in its source folder
	 * (utils.SourceFolder): OpenStreetMap's raceways (RACEWAYS_SAVED), the edges'
	 * heights (HEIGHTS_SAVED) and the public roads (ROADS_SAVED), each when it was
	 * downloaded, and the splines the track was made from (RacewaySplines.SAVED)
	 * when it was made with them.
	 *
	 * @param folder the track's source folder
	 * @param name the track's name, for the heights' file
	 * @return the files written
	 */
	public List<String> saveDownloads(File folder, String name) throws IOException
	{
		List<String> written = new ArrayList<String>();
		utils.geo.RacewaySplines splines = utils.geo.RacewaySplines.of(loop, osmTimestamp());
		boolean any = racewaysJson != null || roadsJson != null || crossingsJson != null || boundsWriter != null || splines != null;
		if (!any)
			return written;
		if (!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory())
			throw new IOException("can't make the folder " + folder);
		if (racewaysJson != null)
		{
			Files.write(new File(folder, RACEWAYS_SAVED).toPath(), racewaysJson.getBytes(StandardCharsets.UTF_8));
			written.add(RACEWAYS_SAVED);
		}
		if (boundsWriter != null)
		{
			boundsWriter.write(new File(folder, HEIGHTS_SAVED), name);
			written.add(HEIGHTS_SAVED);
		}
		if (roadsJson != null)
		{
			Files.write(new File(folder, ROADS_SAVED).toPath(), roadsJson.getBytes(StandardCharsets.UTF_8));
			written.add(ROADS_SAVED);
		}
		if (crossingsJson != null)
		{
		    Files.write(new File(folder, CROSSINGS_SAVED).toPath(), crossingsJson.getBytes(StandardCharsets.UTF_8));
		    written.add(CROSSINGS_SAVED);
		}
		// the splines the track was made from, for Import features; none left from an
		// import before when this one has none
		File splinesFile = new File(folder, utils.geo.RacewaySplines.SAVED);
		if (splines != null)
		{
			splines.write(splinesFile);
			written.add(utils.geo.RacewaySplines.SAVED);
		}
		else if (splinesFile.isFile())
			splinesFile.delete();
		return written;
	}

	private JPanel locationGroup()
	{
		JPanel p = group("1. Location and fit");
		GridBagConstraints c = cell();
		findField.setToolTipText("A track's name, like Roebling Road Raceway: OpenStreetMap's place search finds where it is");
		// as wide as the rows below it, the button at its end
		JPanel find = new JPanel(new BorderLayout(6, 0));
		find.add(findField, BorderLayout.CENTER);
		find.add(findButton, BorderLayout.EAST);
		find.putClientProperty("fill", Boolean.TRUE);
		row(p, c, "Find", find);
		row(p, c, "Search center", centerField);
		JPanel radius = flow(radiusField, new JLabel("km"), Box.createHorizontalStrut(8), racewaysButton);
		row(p, c, "Radius", radius);
		excludeField.setToolTipText("Raceways named like this (a regular expression) aren't the main circuit: pit lanes, short courses, karting");
		row(p, c, "Leave out", excludeField);
		layoutCombo.setToolTipText("<html>A layout OpenStreetMap maps (a route=raceway or type=circuit relation) is the lap's ways as they are,<br>"
				+ "public roads too, and says where the start-finish line is. None makes the lap of the raceways' main circuit.</html>");
			layoutCombo.addItem(NO_LAYOUT);
		layoutCombo.addActionListener(e -> {
			if (!choosingLayout)
			{
				startClicked = false;
				chooseMainCircuit();
			}
		});
		row(p, c, "Layout", layoutCombo);
		row(p, c, null, racewayInfo);
		row(p, c, "Map click", flow(clickStart, clickStraight));
		row(p, c, null, clickCenter);
		row(p, c, "Width", flow(widthField, new JLabel("m where OpenStreetMap has none")));
		straightenField.setToolTipText(String.format(Locale.US, "Where the raceway keeps this near a line for %s m or more, it's made straight: "
			+ "OpenStreetMap's points are a little off a straight's line, which makes shallow curves one way then the other. 0 leaves it as it is.",
			number(RacewayLoop.MIN_STRAIGHT)));
		row(p, c, "Straighten", flow(straightenField, new JLabel(String.format(Locale.US, "m from a line over %s m (0 for none)", number(RacewayLoop.MIN_STRAIGHT)))));
		row(p, c, "Straights", flow(marksInfo, clearMarksButton));
		roundCheck.setToolTipText(String.format(Locale.US, "<html>Where OpenStreetMap's line turns tighter than the road is wide (its radius less than the inside half width),<br>"
			+ "the track's inside edge folds over (the segments' sides cross): that's OpenStreetMap's line mapped badly there.<br>"
			+ "Rounds it there, and only there: the points smoothed until its radius is %s m more than the inside half width,<br>"
			+ "its spline with no sharp corners.</html>", number(RacewayLoop.TIGHT_MARGIN)));
		row(p, c, "Tight corners", flow(roundCheck));
		row(p, c, null, tightInfo);
		row(p, c, null, startInfo);
		return p;
	}

	private JPanel elevationGroup()
	{
		JPanel p = group("2. Elevation");
		GridBagConstraints c = cell();
		row(p, c, "Source", sourceCombo);
		creditLabel.setFont(creditLabel.getFont().deriveFont(Font.PLAIN, creditLabel.getFont().getSize2D() - 1));
		row(p, c, null, creditLabel);
		spacingField.setToolTipText("Sample the terrain about this far apart along each edge; the points between get heights in between");
		row(p, c, "Sample every", flow(spacingField, new JLabel("m along each edge")));
		row(p, c, null, heightsButton);
		row(p, c, null, heightsInfo);
		return p;
	}

	private JPanel optionsGroup()
	{
		JPanel p = group("3. Import options");
		GridBagConstraints c = cell();
		sampleField.setToolTipText("The center line is resampled this far apart, m");
		trackStepField.setToolTipText("Terrain Generation track step and Main Track profile steps length, m");
		widthSmoothField.setToolTipText("Smoothing of the widths along the track (Gaussian sigma), m; 0 for none");
		heightSmoothField.setToolTipText("<html>The edges' heights are the smoothest spline along the track that keeps this close to the elevation data, m:<br>"
			+ "its noise smoothed out, the track's real crests and drops kept. Set from how fine the data is (5 cm for lidar);<br>"
			+ "the segments' heights then keep within it too (at most 0.1 m). 0 for the data as it is</html>");
		headingTolField.setToolTipText("A segment's heading may differ from the data's by this much, rad");
		widthTolField.setToolTipText("A segment's half widths may differ from the data's by this much, m");
		row(p, c, "Sample spacing", flow(sampleField, new JLabel("m   Track step"), trackStepField, new JLabel("m")));
		if (variableWidths)
			row(p, c, "Width smoothing", flow(widthSmoothField, new JLabel("m")));
		row(p, c, "Heights within", flow(heightSmoothField, new JLabel("m of the elevation data")));
		splineTolField.setToolTipText("<html>The center line, and the outline where OpenStreetMap maps the track's surface, are smoothing splines:<br>"
			+ "the smoothest curves that keep this close to each of OpenStreetMap's points, sharp corners kept (where a pit exit merges, say).<br>"
			+ "The fit follows the center line's spline exactly (where it is, and which way it goes, anywhere along it); the widths are measured<br>"
			+ "to the outline's splines, square to it. How far they may be from the points, m.</html>");
		row(p, c, "Splines", flow(new JLabel("through OpenStreetMap's points, within"), splineTolField, new JLabel("m (sharp corners kept)")));
		if (variableWidths)
			row(p, c, "Tolerances", flow(headingTolField, new JLabel("rad   "), widthTolField, new JLabel("m width")));
		else
			row(p, c, "Tolerance", flow(headingTolField, new JLabel("rad")));
		spiralCheck.setToolTipText("<html>A corner's many short arcs become a spiral in, an arc and a spiral out (curves with an end radius)<br>"
			+ "where the road's edges stay this close to the data's: fewer segments, the radius changing smoothly.<br>"
			+ "A hairpin's tip as one arc lets the sides inside it meet at its center</html>");
		spiralTolField.setToolTipText("How far the road's edges may be from the data's where a corner becomes spirals, m");
		row(p, c, null, flow(spiralCheck, spiralTolField, new JLabel("m of the data")));
		kerbCheck.setToolTipText(String.format(Locale.US, "<html>Where a segment has to end within %s m of where a kerb OpenStreetMap maps beside the track<br>"
			+ "starts, ends or finishes tapering, it ends there instead: no segments are added for the kerbs</html>", number(new TrackFitter.Options().snapDistance)));
		// in a flow as the Spirals row is, so the check boxes line up with it
		row(p, c, null, flow(kerbCheck));
		barriersCheck.setToolTipText("After the import, the walls, guard rails, tyre walls and fences OpenStreetMap has beside the track: "
			+ "the sides get their widths and barriers from them.");
		// checked in CSR's experimental mode (CSR with the experimental preference on),
		// else unchecked: asked for
		barriersCheck.setSelected(variableWidths);
		// where the track keeps where it is on the earth (every game: in its file or its project)
		if (barriersAllowed)
			row(p, c, null, flow(barriersCheck));
		// last, after the barriers: adding them builds the track again, which starts its
		// project and terrain settings afresh
		backgroundCheck.setToolTipText("<html>After the import (and after the barriers, when they're added too), Get Background Image opens:<br>"
			+ "an aerial image where the track is, turned and scaled to it.</html>");
		row(p, c, null, flow(backgroundCheck));
		elevationMapCheck.setToolTipText("<html>After the import (and after the barriers and the background image, when they're asked for too),<br>"
			+ "Generate Elevation Map opens: the ground's real heights around the track, for the terrain trackgen adds,<br>"
			+ "from the same source as the track's heights when they were downloaded. It sets the Elevation Map,<br>"
			+ "Minimum Altitude and Maximum Altitude in Properties &gt; Terrain.</html>");
		row(p, c, null, flow(elevationMapCheck));
		return p;
	}

	private static JPanel group(String title)
	{
		JPanel p = new JPanel(new GridBagLayout());
		p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder(title), BorderFactory.createEmptyBorder(2, 4, 4, 4)));
		p.setAlignmentX(LEFT_ALIGNMENT);
		return p;
	}

	private static GridBagConstraints cell()
	{
		GridBagConstraints c = new GridBagConstraints();
		c.gridy = 0;
		c.insets = new Insets(2, 2, 2, 2);
		c.anchor = GridBagConstraints.WEST;
		return c;
	}

	private static void row(JPanel p, GridBagConstraints c, String label, JComponent field)
	{
		c.gridx = 0;
		c.weightx = 0;
		c.fill = GridBagConstraints.NONE;
		c.gridwidth = 1;
		if (label != null)
			p.add(new JLabel(label), c);
		c.gridx = 1;
		c.weightx = 1;
		c.fill = field instanceof JTextField || field instanceof JComboBox || Boolean.TRUE.equals(field.getClientProperty("fill"))
			? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
		p.add(field, c);
		c.gridy++;
	}

	private static JPanel flow(java.awt.Component... parts)
	{
		JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		for (java.awt.Component part : parts)
			p.add(part);
		return p;
	}

	private static String number(double v)
	{
		String s = String.format(Locale.US, "%.4f", v).replaceFirst("0+$", "");
		return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
	}

	private void setCenter(double lat, double lon, int zoom)
	{
		// somewhere else: the raceways found, and the fit to them, aren't for it
		if (!allWays.isEmpty())
		{
			double[] mid = middle(allWays);
			double ky = RacewayFit.EARTH_RADIUS * Math.PI / 180, kx = ky * Math.cos(Math.toRadians(lat));
			if (Math.hypot((mid[0] - lat) * ky, (mid[1] - lon) * kx) > Math.max(radius(), 5000))
				clearLocation();
		}
		centerField.setText(String.format(Locale.US, "%.5f, %.5f", lat, lon));
		map.setSearch(lat, lon, radius());
		if (zoom > 0)
			map.setView(lat, lon, zoom);
	}

	/** forgets the raceways, the circuit made of them and the heights downloaded for it */
	private void clearLocation()
	{
		allWays = new ArrayList<Raceways.Way>();
		outlines = new ArrayList<Raceways.Outline>();
		starts = new ArrayList<double[]>();
		mainWays = new ArrayList<Raceways.Way>();
		roads = null;
		roadsAsked = false;
		bridged = null;
		fit = null;
		heights = null;
		bankingLevel = false;
		map.setRaceways(null);
		map.setTrack(null);
		racewayInfo.setText(" ");
		clickCenter.setSelected(true);
		marks.clear();
		markStart = null;
		map.setMarks(null, null);
		marksInfo.setText("None: choose Marks a straight, then click both ends of one.");
		loop = null;
		data = null;
		startInfo.setText(" ");
		heightsInfo.setText(" ");
		profile.setHeights(null);
		forgetCrossings();
		updateState();
	}

	/** @return the search center, or null (with a message) when it isn't latitude, longitude */
	private double[] center()
	{
		String[] parts = centerField.getText().trim().split("\\s*[,; ]\\s*");
		try
		{
			if (parts.length == 2)
			{
				double lat = Double.parseDouble(parts[0]), lon = Double.parseDouble(parts[1]);
				if (Math.abs(lat) <= 90 && Math.abs(lon) <= 180)
					return new double[] { lat, lon };
			}
		}
		catch (NumberFormatException e)
		{
			// below
		}
		JOptionPane.showMessageDialog(this, "Give the search center as latitude, longitude in degrees (like 30.1328, -97.6411),\nor click the circuit on the map.",
			TITLE, JOptionPane.WARNING_MESSAGE);
		return null;
	}

	private double radius()
	{
		try
		{
			double km = Double.parseDouble(radiusField.getText().trim());
			return km > 0 ? Math.min(km, 20) * 1000 : 3000;
		}
		catch (NumberFormatException e)
		{
			return 3000;
		}
	}

	private void downloadRaceways()
	{
		final double[] c = center();
		if (c == null)
			return;
		final double r = radius();
		map.setSearch(c[0], c[1], r);
		// OpenStreetMap's Overpass server searches first, then answers: while it
		// searches there's only the time to show, then what has arrived
		final long started = System.currentTimeMillis();
		final long[] arrived = { -1, 0 };
		final javax.swing.Timer clock = new javax.swing.Timer(250, null);
		// (its download, so it stops when that's stopped for another)
		final SwingWorker<?, ?>[] mine = { null };
		clock.addActionListener(e -> {
			if (mine[0] != null && worker != mine[0])
			{
				clock.stop();
				return;
			}
			long seconds = (System.currentTimeMillis() - started) / 1000;
			String again = arrived[1] > 0 ? String.format(Locale.US, " (try %d)", arrived[1] + 1) : "";
			racewayInfo.setText(html(arrived[0] < 0
				? String.format(Locale.US, "Waiting for OpenStreetMap to find the raceways%s... %d s", again, seconds)
				: String.format(Locale.US, "Downloading from OpenStreetMap%s... %,d KB, %d s", again, arrived[0] / 1024, seconds), null));
		});
		clock.setInitialDelay(0);
		clock.start();
		start(new SwingWorker<String, Void>()
		{
			@Override
			protected String doInBackground() throws Exception
			{
				return Raceways.download(c[0], c[1], r, (bytes, attempt) -> {
					if (attempt != arrived[1])
						arrived[0] = -1;
					arrived[1] = attempt;
					if (bytes > 0 || arrived[0] < 0)
						arrived[0] = bytes > 0 ? bytes : arrived[0];
				});
			}

			@Override
			protected void done()
			{
				clock.stop();
				if (worker == this)
					worker = null;
				if (isCancelled())
					return;
				try
				{
					setRaceways(get(), "downloaded");
				}
				catch (InterruptedException | ExecutionException e)
				{
					racewayInfo.setText(html("Can't download the raceways: " + cause(e), BAD));
				}
				updateState();
			}
		});
		mine[0] = worker;
	}

	private void setRaceways(String json, String how)
	{
		racewaysJson = json;
		try
		{
			allWays = Raceways.parse(json);
			// new raceways: the roads are looked for again if they're needed
			roads = null;
			roadsAsked = false;
			// and the layouts there, the one Find found first, then the longest
			layouts = Raceways.parseLayouts(json, allWays);
			starts = Raceways.parseStarts(json);
			layouts.sort((a, b) -> a.id == foundLayout ? -1 : b.id == foundLayout ? 1 : Double.compare(b.length, a.length));
			choosingLayout = true;
			layoutCombo.removeAllItems();
			for (Raceways.Layout l : layouts)
				layoutCombo.addItem(l);
			layoutCombo.addItem(NO_LAYOUT);
			layoutCombo.setSelectedIndex(0);
			choosingLayout = false;
			startClicked = false;
			outlines = Raceways.parseOutlines(json);
			// the areas mapped the older way, for where those give no edge
			outlines.addAll(Raceways.parseAreaOutlines(json));
			kerbs = Barriers.parseKerbs(json);
			forgetCrossings();
		}
		catch (IOException e)
		{
			racewayInfo.setText(html("Can't read the raceways: " + e.getMessage(), BAD));
			allWays = new ArrayList<Raceways.Way>();
			outlines = new ArrayList<Raceways.Outline>();
			kerbs = new ArrayList<Barriers.Kerb>();
		}
		kerbCheck.setText(kerbs.isEmpty() ? KERB_TEXT + " (none mapped here)" : String.format(Locale.US, "%s (%d mapped)", KERB_TEXT, kerbs.size()));
		chooseMainCircuit();
		if (!mainWays.isEmpty() && centerField.getText().trim().isEmpty())
		{
			double[] mid = middle(mainWays);
			setCenter(mid[0], mid[1], 14);
		}
		racewayInfo.setText(html(racewayInfo.getText().replaceAll("<[^>]+>", "") + " (" + how + ")", mainWays.isEmpty() ? BAD : OK));
	}

	private static double[] middle(List<Raceways.Way> ways)
	{
		double lat = 0, lon = 0;
		int n = 0;
		for (Raceways.Way w : ways)
		{
			for (int i = 0; i < w.lat.length; i++, n++)
			{
				lat += w.lat[i];
				lon += w.lon[i];
			}
		}
		return new double[] { lat / n, lon / n };
	}

	private void chooseMainCircuit()
	{
		try
		{
			// and the public roads joining the raceways' ends, when they're here
			List<Raceways.Way> ways = allWays;
			bridged = null;
			Raceways.Layout layout = chosenLayout();
			if (layout != null)
			{
				// the layout's ways are the lap's
				ways = layout.ways;
			}
			else if (roads != null)
			{
				bridged = RoadBridges.bridges(Raceways.racing(allWays, excludeField.getText()), roads);
				ways = new ArrayList<Raceways.Way>(allWays);
				ways.addAll(bridged.bridges);
			}
			forgetCrossings();
			mainWays = layout != null ? layout.ways : Raceways.mainCircuit(ways, excludeField.getText());
		}
		catch (java.util.regex.PatternSyntaxException e)
		{
			racewayInfo.setText(html("Leave out isn't a regular expression: " + e.getDescription(), BAD));
			return;
		}
		List<double[][]> shown = new ArrayList<double[][]>();
		double length = 0;
		for (Raceways.Way w : mainWays)
		{
			shown.add(new double[][] { w.lat, w.lon });
			double kx = RacewayFit.EARTH_RADIUS * Math.cos(Math.toRadians(w.lat[0])) * Math.PI / 180, ky = RacewayFit.EARTH_RADIUS * Math.PI / 180;
			for (int i = 1; i < w.lat.length; i++)
				length += Math.hypot((w.lon[i] - w.lon[i - 1]) * kx, (w.lat[i] - w.lat[i - 1]) * ky);
		}
		map.setRaceways(shown);
		if (allWays.isEmpty())
			racewayInfo.setText("No raceways there: check the search center and radius");
		else if (mainWays.isEmpty())
			racewayInfo.setText(allWays.size() + " raceway ways, none joined into a circuit: check Leave out");
		else if (chosenLayout() != null)
			racewayInfo.setText(String.format(Locale.US, "Layout: %d ways, %.2f km, as OpenStreetMap maps it", mainWays.size(), length / 1000));
		else
			racewayInfo.setText(String.format(Locale.US, "Main circuit: %d of %d ways, %.2f km", mainWays.size(), allWays.size(), length / 1000));
		if (bridged != null && !bridged.bridges.isEmpty())
			racewayInfo.setText(html(racewayInfo.getText() + String.format(Locale.US, ", %.2f km of it on public roads%s", bridged.length / 1000,
				bridged.names.isEmpty() ? "" : " (" + String.join(", ", bridged.names.subList(0, Math.min(3, bridged.names.size()))) + ")"), null));
		buildLoop();
		// the raceways don't make a lap on their own: the roads that may join them
		if (loop == null && !roadsAsked && !allWays.isEmpty() && chosenLayout() == null)
			downloadRoads();
		else if (!mainWays.isEmpty() && !crossingsAsked)
		    downloadCrossings();
		updateState();
	}

	/** The track's bridges and tunnels, as OSM has them, where the heights are to be checked for the terrain under or over them. */
	private static final class TrackCrossings
	{
		/** each: the first and last point known to be on it (the crossing's point twice, for a crossing), forward around the lap */
		final List<int[]> spans = new ArrayList<int[]>();
		/** each: whether its span is a mapped bridge or tunnel (rather than a crossing's point) */
		final List<Boolean> mapped = new ArrayList<Boolean>();
		/** each: whether the track is the upper way (a bridge), else the lower (a tunnel) */
		final List<Boolean> above = new ArrayList<Boolean>();
		/** the crossings with the track OSM gives no order for */
		int unknown;

		void add(int from, int to, boolean isMapped, boolean isAbove)
		{
			spans.add(new int[] { from, to });
			mapped.add(isMapped);
			above.add(isAbove);
		}
	}

	/** crossings closer than this along the track are one bridge (the pit lane beside the track over the same road), m */
	private static final double SAME_BRIDGE = EdgeHeights.BRIDGE_SEARCH / 2;

	/**
	 * The track's bridges and tunnels as OSM tags them: the track's own ways tagged as a
	 * bridge or tunnel (or a layer other than 0), over their length, and the other ways
	 * the track crosses whose order OSM gives, at the crossing.
	 *
	 * @param d the track's points (x, y, widths), from the loop's first
	 * @param at how far along the center line each point is, and (last) the lap's length
	 */
	private TrackCrossings trackCrossings(double[][] d, double[] at)
	{
		int n = d[0].length;
		TrackCrossings result = new TrackCrossings();
		if (loop == null || (crossings.isEmpty() && crossingFeatures.isEmpty()))
			return result;
		double total = at[n];

		Set<Long> trackIds = new HashSet<Long>();
		for (Raceways.Way w : mainWays)
			if (w.id != 0)
				trackIds.add(w.id);

		// 1. the track's own ways tagged as a bridge or tunnel: from end to end
		Set<Long> mappedWayIds = new HashSet<Long>();
		for (RacewayCrossings.Feature f : crossingFeatures)
		{
			if (!trackIds.contains(f.id) || f.lat.length < 2)
				continue;
			Integer level = f.level();
			if (level == null || level.intValue() == 0)
				continue;
			double[] pStart = loop.xy(f.lat[0], f.lon[0]);
			double[] pEnd = loop.xy(f.lat[f.lat.length - 1], f.lon[f.lon.length - 1]);
			int iStart = loop.nearest(pStart[0], pStart[1]);
			int iEnd = loop.nearest(pEnd[0], pEnd[1]);
			int forwardSteps = (iEnd - iStart + n) % n;
			int backwardSteps = (iStart - iEnd + n) % n;
			if (forwardSteps <= backwardSteps && forwardSteps < n / 2)
				result.add(iStart, iEnd, true, level.intValue() > 0);
			else if (backwardSteps < n / 2)
				result.add(iEnd, iStart, true, level.intValue() > 0);
			else
				continue;
			mappedWayIds.add(f.id);
		}

		// 2. the other crossings with the track whose order OSM gives: at the crossing
		for (RacewayCrossings.Crossing c : crossings)
		{
			boolean firstIsTrack = trackIds.contains(c.firstWayId);
			boolean secondIsTrack = trackIds.contains(c.secondWayId);
			if (!firstIsTrack && !secondIsTrack)
				continue;
			if (c.firstWay == RacewayCrossings.Crossing.Relation.UNKNOWN)
			{
				result.unknown++;
				continue;
			}
			// the track's way at the crossing; both the track's (a figure 8): the upper one
			long trackWay = firstIsTrack && secondIsTrack ? c.aboveWayId() : firstIsTrack ? c.firstWayId : c.secondWayId;
			if (mappedWayIds.contains(trackWay))
				continue;
			double[] xy = loop.xy(c.latitude, c.longitude);
			int mid = loop.nearest(xy[0], xy[1]);
			boolean same = false;
			for (int[] span : result.spans)
			{
				double before = at[span[0]] - at[mid], after = at[mid] - at[span[1]];
				before = before < -total / 2 ? before + total : before > total / 2 ? before - total : before;
				after = after < -total / 2 ? after + total : after > total / 2 ? after - total : after;
				same |= before <= SAME_BRIDGE && after <= SAME_BRIDGE;
			}
			if (!same)
				result.add(mid, mid, false, trackWay == c.aboveWayId());
		}
		return result;
	}

	/**
	 * The heights straight across each of the track's bridges and tunnels where the
	 * elevation data has the terrain under (or a deck over) the track there.
	 *
	 * @return what was done, for the heights' report: null for nothing
	 */
	private static String bridgeHeights(EdgeHeights h, double[] at, TrackCrossings found)
	{
		int n = h.left.length;
		// the profile the gaps are looked for in: the center line's, else the edges' middle
		double[] z = new double[n];
		for (int i = 0; i < n; i++)
			z[i] = h.centre != null ? h.centre[i] : (h.left[i] + h.right[i]) / 2;
		List<String> done = new ArrayList<String>();
		int without = 0;
		// the points whose heights are straightened: their data isn't the track's (see recount)
		boolean[] replaced = new boolean[n];
		for (int k = 0; k < found.spans.size(); k++)
		{
			int[] span = found.spans.get(k);
			int[] ab = EdgeHeights.bridgeSpan(z, at, span[0], span[1], found.mapped.get(k), h.resolutions);
			if (ab == null)
			{
				without++;
				continue;
			}
			EdgeHeights.bridge(h.left, at, ab[0], ab[1]);
			EdgeHeights.bridge(h.right, at, ab[0], ab[1]);
			EdgeHeights.bridge(h.centre, at, ab[0], ab[1]);
			EdgeHeights.bridge(z, at, ab[0], ab[1]);
			for (int i = (ab[0] + 1) % n; i != ab[1]; i = (i + 1) % n)
				replaced[i] = true;
			double length = at[ab[1]] - at[ab[0]];
			if (length < 0)
				length += at[n];
			done.add(String.format(Locale.US, "%s (%.0f m)", found.above.get(k) ? "a bridge" : "a tunnel", length));
		}
		// what the heights came from now, without the data straightened over
		h.recount(replaced);
		String text = done.isEmpty() ? "" : "Heights straight across the elevation data's gap at " + String.join(", ", done) + ".";
		if (without > 0)
			text += String.format(Locale.US, "%s%d bridge%s or tunnel%s with no gap in the elevation data (left as it is).", text.isEmpty() ? "" : " ",
				without, without == 1 ? "" : "s", without == 1 ? "" : "s");
		return text.isEmpty() ? null : text;
	}

	/** The crossings before (another place's, or another layout's) forgotten, and their download stopped. */
	private void forgetCrossings()
	{
		if (crossingsWorker != null)
			crossingsWorker.cancel(true);
		crossingsWorker = null;
		crossings = new ArrayList<RacewayCrossings.Crossing>();
		crossingFeatures = new ArrayList<RacewayCrossings.Feature>();
		crossingsAsked = false;
		crossingsJson = null;
		crossingsFailed = null;
		crossingsFailedDetail = null;
	}

	/**
	 * The ways the track crosses, for its bridges and tunnels, downloaded in the
	 * background: the elevations can be downloaded meanwhile (they wait for it at their
	 * end, where they are straightened across the bridges).
	 */
	private void downloadCrossings()
	{
		crossingsAsked = true;
		final List<Raceways.Way> ways = new ArrayList<Raceways.Way>(mainWays);
		if (ways.isEmpty())
			return;
		SwingWorker<List<RacewayCrossings.Crossing>, Void> w = new SwingWorker<List<RacewayCrossings.Crossing>, Void>()
		{
			private String json;
			private List<RacewayCrossings.Feature> features;

			@Override
			protected List<RacewayCrossings.Crossing> doInBackground() throws Exception
			{
				json = Raceways.overpass(RacewayCrossings.query(ways), null);
				features = RacewayCrossings.parse(json);
				return RacewayCrossings.find(features);
			}

			@Override
			protected void done()
			{
				if (crossingsWorker != this || isCancelled())
					return;
				crossingsWorker = null;
				try
				{
					crossings = get();
					crossingsJson = json;
					crossingFeatures = features;
				}
				catch (InterruptedException | ExecutionException e)
				{
					// not fatal: the heights aren't straightened across the bridges (their download says so)
					crossingsFailedDetail = cause(e);
					crossingsFailed = briefly(crossingsFailedDetail);
				}
				updateState();
			}
		};
		crossingsWorker = w;
		w.execute();
	}

	/**
	 * @return the lap's point at the line OpenStreetMap marks on the raceway
	 *         (raceway=start-finish, else finish, else start: Raceways.START_KINDS)
	 *         within START_NEAR of the lap, the nearest of the best kind; -1 for
	 *         none. Which kind it is goes in startKind.
	 */
	private int taggedStart()
	{
		startKind = -1;
		int best = -1;
		double bestKind = Double.MAX_VALUE, bestDistance = Double.MAX_VALUE;
		for (double[] s : starts)
		{
			double[] p = loop.xy(s[0], s[1]);
			int i = loop.nearest(p[0], p[1]);
			double d = Math.hypot(loop.x[i] - p[0], loop.y[i] - p[1]);
			if (d > START_NEAR)
				continue;
			if (s[2] < bestKind || s[2] == bestKind && d < bestDistance)
			{
				best = i;
				bestKind = s[2];
				bestDistance = d;
			}
		}
		if (best >= 0)
			startKind = (int) bestKind;
		return best;
	}

	/** @return the layout chosen, null for the raceways' main circuit */
	private Raceways.Layout chosenLayout()
	{
		Object o = layoutCombo.getSelectedItem();
		return o instanceof Raceways.Layout ? (Raceways.Layout) o : null;
	}

	/**
	 * Downloads the public roads around the raceways, for a circuit whose lap is
	 * partly on roads open the rest of the year (Le Mans): OpenStreetMap maps those
	 * stretches as roads, not raceways, so the raceways stop at them.
	 */
	private void downloadRoads()
	{
		roadsAsked = true;
		final List<Raceways.Way> near = Raceways.racing(allWays, excludeField.getText());
		if (near.isEmpty())
			return;
		final long started = System.currentTimeMillis();
		final javax.swing.Timer clock = new javax.swing.Timer(250, null);
		final SwingWorker<?, ?>[] mine = { null };
		clock.addActionListener(e -> {
			if (mine[0] != null && worker != mine[0])
			{
				clock.stop();
				return;
			}
			fileInfo.setText(html(String.format(Locale.US, "The raceways don't join up into one lap: looking for the public roads between them... %d s",
				(System.currentTimeMillis() - started) / 1000), null));
		});
		clock.setInitialDelay(0);
		clock.start();
		start(new SwingWorker<String, Void>()
		{
			@Override
			protected String doInBackground() throws Exception
			{
				return Raceways.overpass(RoadBridges.query(near), null);
			}

			@Override
			protected void done()
			{
				clock.stop();
				if (worker == this)
					worker = null;
				if (isCancelled())
					return;
				try
				{
					String json = get();
					roads = RoadBridges.parse(json);
					roadsJson = json;
					chooseMainCircuit();
					if (loop == null)
						fileInfo.setText(html(bridged == null || bridged.ends < 2 ? "The main circuit's ways don't join up into one loop: check Leave out."
							: String.format(Locale.US, "The raceways don't join up into one loop, even along the public roads (%d of %d loose ends joined): check Leave out.",
								bridged.joined, bridged.ends), BAD));
				}
				catch (InterruptedException | ExecutionException | IOException e)
				{
					fileInfo.setText(html("The raceways don't join up into one loop, and the roads between them can't be downloaded: " + cause(e), BAD));
				}
				updateState();
			}
		});
		mine[0] = worker;
	}

	/** looks the track's name up with OpenStreetMap's place search, and goes there */
	private void find()
	{
		final String name = findField.getText().trim();
		// one search at a time (Enter in the field as well as Find)
		if (name.isEmpty() || finding != null)
			return;
		// a download for the place before is for somewhere else now: stopped, so
		// it doesn't write over the search's messages, or build its circuit after
		if (worker != null)
		{
			worker.cancel(true);
			worker = null;
		}
		forgetCrossings();
		// the layouts are the place before's: none until the new place's raceways arrive
		layouts = new ArrayList<Raceways.Layout>();
		foundLayout = 0;
		choosingLayout = true;
		layoutCombo.removeAllItems();
		layoutCombo.addItem(NO_LAYOUT);
		layoutCombo.setSelectedIndex(0);
		choosingLayout = false;
		// what the search is doing, how long it's taken, and which try it's on
		final String[] stage = { "Looking for places called " + name + " (OpenStreetMap's place search)" };
		final long[] since = { System.currentTimeMillis() };
		final int[] attempt = { 0 };
		final javax.swing.Timer clock = new javax.swing.Timer(250, null);
		clock.addActionListener(e -> racewayInfo.setText(html(String.format(Locale.US, "%s... %d s%s", stage[0],
			(System.currentTimeMillis() - since[0]) / 1000, attempt[0] > 0 ? String.format(Locale.US, " (try %d)", attempt[0] + 1) : ""), null)));
		clock.setInitialDelay(0);
		clock.start();
		SwingWorker<List<utils.geo.Places.Place>, Void> search = new SwingWorker<List<utils.geo.Places.Place>, Void>()
		{
			@Override
			protected List<utils.geo.Places.Place> doInBackground() throws Exception
			{
				// the places, then the circuit layouts named so (OpenStreetMap's
				// place search leaves them out), shown first. The layouts come from
				// Overpass, which can be slow: waited for only when the place search
				// finds nothing (a circuit known by its layout's name), and otherwise
				// shown when they're known already (downloaded before, kept a week),
				// or downloaded meanwhile for the next search. A layout there comes
				// with the raceways anyway.
				List<utils.geo.Places.Place> places = new ArrayList<utils.geo.Places.Place>();
				IOException failed = null;
				try
				{
					places.addAll(utils.geo.Places.search(name));
				}
				catch (IOException e)
				{
					failed = e;
				}
				List<utils.geo.Places.Place> known = utils.geo.Places.knownLayouts(name);
				if (known != null)
					places.addAll(0, known);
				else if (places.isEmpty())
				{
					stage[0] = "Looking for circuit layouts called " + name + " (OpenStreetMap's Overpass)";
					since[0] = System.currentTimeMillis();
					try
					{
						places.addAll(0, utils.geo.Places.searchLayouts(name, (bytes, tries) -> attempt[0] = tries));
					}
					catch (IOException e)
					{
						if (failed == null)
							failed = e;
					}
				}
				else
				{
					Thread fetch = new Thread(utils.geo.Places::fetchLayouts, "circuit layouts");
					fetch.setDaemon(true);
					fetch.start();
				}
				if (places.isEmpty() && failed != null)
					throw failed;
				return places;
			}

			@Override
			protected void done()
			{
				clock.stop();
				if (finding == this)
					finding = null;
				updateState();
				List<utils.geo.Places.Place> places;
				try
				{
					places = get();
				}
				catch (InterruptedException | ExecutionException e)
				{
					racewayInfo.setText(html("Can't search OpenStreetMap: " + cause(e), BAD));
					return;
				}
				if (places.isEmpty())
					racewayInfo.setText(html("OpenStreetMap has nothing called " + name + ".", BAD));
				else if (places.size() == 1 || places.get(0).isTrack() && !places.get(1).isTrack())
					goTo(places.get(0));
				else
				{
					// more than one: choose
					racewayInfo.setText(html("Choose which " + name + ".", null));
					javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
					for (utils.geo.Places.Place place : places)
					{
						String text = place.name.length() > 90 ? place.name.substring(0, 87) + "..." : place.name;
						javax.swing.JMenuItem item = new javax.swing.JMenuItem(place.isTrack() ? "<html><b>" + text.replace("&", "&amp;").replace("<", "&lt;") + "</b></html>" : text);
						item.addActionListener(e -> goTo(place));
						menu.add(item);
					}
					menu.show(findField, 0, findField.getHeight());
				}
			}
		};
		finding = search;
		updateState();
		search.execute();
	}

	/** the search there, and its raceways */
	private void goTo(utils.geo.Places.Place place)
	{
		// a layout found: it's chosen when the raceways arrive
		foundLayout = place.layout;
		// the place chosen, so Find shows what's there
		findField.setText(place.name.split(",")[0].trim());
		racewayInfo.setText(html(place.name, null));
		setCenter(place.lat, place.lon, 15);
		downloadRaceways();
	}

	/** how near a line the raceway must keep to be made straight, m; 0 for not */
	private double straighten()
	{
		try
		{
			double v = Double.parseDouble(straightenField.getText().trim());
			return v >= 0 && v <= 10 ? v : RacewayLoop.STRAIGHTEN;
		}
		catch (NumberFormatException e)
		{
			return RacewayLoop.STRAIGHTEN;
		}
	}

	/** the straightening the loop was built with */
	private double loopStraighten;

	/** @return how far the splines may be from OpenStreetMap's points, m (splineTolField) */
	private double spline()
	{
		try
		{
			double v = Double.parseDouble(splineTolField.getText().trim());
			return v >= 0.01 && v <= 5 ? v : utils.geo.SmoothingSpline.TOLERANCE;
		}
		catch (NumberFormatException e)
		{
			return utils.geo.SmoothingSpline.TOLERANCE;
		}
	}

	/** the splines' tolerance the loop was built with (0 for none) */
	private double loopSpline;

	/** the width where OpenStreetMap has none, m */
	private double trackWidth()
	{
		try
		{
			double w = Double.parseDouble(widthField.getText().trim());
			return w >= 3 && w <= 60 ? w : 12;
		}
		catch (NumberFormatException e)
		{
			return 12;
		}
	}

	/** A map click: the start, on the loop; elsewhere the search center. */
	private void clicked(double lat, double lon)
	{
		if (loop != null && clickStraight.isSelected())
		{
			double[] p = loop.xy(lat, lon);
			int i = loop.nearest(p[0], p[1]);
			if (Math.hypot(loop.x[i] - p[0], loop.y[i] - p[1]) > START_REACH)
			{
				startInfo.setText(html(String.format(Locale.US, "That's more than %.0f m from the track: click on the track where the straight begins and ends.",
					START_REACH), WARN));
				return;
			}
			double[] at = loop.latLon(loop.x[i], loop.y[i]);
			if (markStart == null)
			{
				markStart = at;
				buildLoopMarksShown();
				startInfo.setText(html("Now click where the straight ends.", null));
				updateState();
				return;
			}
			double[] first = loop.xy(markStart[0], markStart[1]);
			if (Math.hypot(first[0] - loop.x[i], first[1] - loop.y[i]) < RacewayLoop.MIN_STRAIGHT)
			{
				startInfo.setText(html(String.format(Locale.US, "The ends are less than %s m apart: click where the straight ends, farther along.",
					number(RacewayLoop.MIN_STRAIGHT)), WARN));
				return;
			}
			marks.add(new double[] { markStart[0], markStart[1], at[0], at[1] });
			markStart = null;
			buildLoop();
			return;
		}
		if (loop != null && clickStart.isSelected())
		{
			double[] p = loop.xy(lat, lon);
			int i = loop.nearest(p[0], p[1]);
			if (Math.hypot(loop.x[i] - p[0], loop.y[i] - p[1]) <= START_REACH)
			{
				loopStart = i;
				startClicked = true;
				showLoop();
			}
			else
				startInfo.setText(html(String.format(Locale.US, "That's more than %.0f m from the track: click on the track to set the start, "
					+ "or choose Moves the search center to search there.", START_REACH), WARN));
			return;
		}
		setCenter(lat, lon, -1);
	}

	/** The center line: the main circuit's ways (or the layout's) chained into a loop. */
	private void buildLoop()
	{
		double[] keep = loop != null ? new double[] { loop.x[loopStart], loop.y[loopStart] } : null;
		loopWidth = trackWidth();
		loopStraighten = straighten();
		loopSpline = spline();
		// the start-finish lines OpenStreetMap marks: the lap goes through one (at a fork, not into a pit lane)
		List<double[]> lines = new ArrayList<double[]>();
		Raceways.Layout chosen = chosenLayout();
		if (chosen != null && !Double.isNaN(chosen.startLat))
			lines.add(new double[] { chosen.startLat, chosen.startLon });
		if (starts != null)
			for (double[] s : starts)
				lines.add(new double[] { s[0], s[1] });
		loop = mainWays.isEmpty() ? null : RacewayLoop.build(mainWays, loopWidth, loopStraighten, lines, loopSpline);
		// a variable-width track's edges are its surface's outline; a fixed-width track has
		// none: the same width each side all round, the edge heights sampled there
		if (loop != null && variableWidths)
			loop.setOutlines(outlines, loopSpline);
		else if (loop != null)
			// (the width from the outline where OpenStreetMap has no width tags)
			loop.setFixedWidth(outlines, loopSpline);
		// where OpenStreetMap's line turns tighter than the road is wide: rounded when asked
		tightFound = loop == null ? null : loop.tightPlaces();
		tightMoved = loop != null && roundCheck.isSelected() && !tightFound.isEmpty() ? loop.roundTight() : 0;
		tightLeft = loop == null || tightMoved == 0 ? (tightFound == null ? 0 : tightFound.size()) : loop.tightPlaces().size();
		heights = null;
		bankingLevel = false;
		fit = null;
		if (loop == null)
		{
			clickCenter.setSelected(true);
			data = null;
			map.setTrack(null);
			profile.setHeights(null);
			startInfo.setText(" ");
			fileInfo.setText(html(mainWays.isEmpty() ? "No circuit yet: download the raceways." : "The main circuit's ways don't join up into one loop: check Leave out.",
				mainWays.isEmpty() ? null : BAD));
			updateState();
			return;
		}
		// the circuit, near, and clicks set its start
		if (keep == null)
		{
			clickStart.setSelected(true);
			double[] mid = loop.latLon(0, 0);
			map.setView(mid[0], mid[1], 15);
		}
		// the straights marked, exactly straight
		double marked = 0;
		List<double[]> shown = new ArrayList<double[]>();
		for (double[] m : marks)
		{
			double[] a = loop.xy(m[0], m[1]), b = loop.xy(m[2], m[3]);
			int ia = loop.nearest(a[0], a[1]), ib = loop.nearest(b[0], b[1]);
			double length = loop.straightBetween(ia, ib);
			marked += length;
			if (length > 0)
			{
				double[] la = loop.latLon(loop.x[ia], loop.y[ia]), lb = loop.latLon(loop.x[ib], loop.y[ib]);
				shown.add(new double[] { la[0], la[1], lb[0], lb[1] });
			}
		}
		marksShown = shown;
		map.setMarks(shown, markStart);
		marksInfo.setText(marks.isEmpty() ? "None: choose Marks a straight, then click both ends of one."
			: String.format(Locale.US, "%d marked, %.0f m in all", marks.size(), marked));
		// the start where it was (a new width), else the guess
		Raceways.Layout layout = chosenLayout();
		startFromLayout = false;
		startFromTag = false;
		int tagged = keep != null && startClicked ? -1 : taggedStart();
		int taggedKind = startKind;
		if (keep != null && startClicked)
			loopStart = loop.nearest(keep[0], keep[1]);
		else if (layout != null && !Double.isNaN(layout.startLat))
		{
			// the layout's start-finish line
			double[] s = loop.xy(layout.startLat, layout.startLon);
			loopStart = loop.nearest(s[0], s[1]);
			startFromLayout = true;
			startKind = layout.startKind;
		}
		else if (tagged >= 0)
		{
			// the start-finish line marked on the raceway
			loopStart = tagged;
			startFromTag = true;
			startKind = taggedKind;
		}
		else
		{
			loopStart = loop.longestStraightMiddle();
			startClicked = false;
		}
		data = loop.data(0);
		data[4] = data[5] = null;
		// the loop is OpenStreetMap's own line, already in place: fitting it to the
		// raceways could put it on another layout's ways, or nowhere near
		fit = RacewayFit.exact(loop.lat0, loop.lon0);
		fillSources();
		// the finest terrain there
		double[] at = loop.latLon(loop.x[0], loop.y[0]);
		if (source() != null)
			setSource(ElevationSource.best(at[0], at[1]));
		showLoop();
		updateState();
	}

	/** @return the center line from the start, the way round it goes, with the heights when they're downloaded */
	private double[][] oriented()
	{
		double[][] c = loop.data(loopStart);
		if (heights != null)
		{
			int n = loop.size();
			c[4] = new double[n];
			c[5] = new double[n];
			for (int k = 0; k < n; k++)
			{
				int i = (loopStart + k) % n;
				double l = heights.left[i], r = heights.right[i];
				if (bankingLevel)
					// level across (no banking): the center line's height (else the middle of the edges')
					l = r = heights.centre != null ? heights.centre[i] : (l + r) / 2;
				c[4][k] = l;
				c[5][k] = r;
			}
		}
		return c;
	}

	/** the track on the map, from its start, and what it is */
	private void showLoop()
	{
		if (loop == null || fit == null)
			return;
		double[][] c = oriented();
		int n = c[0].length;
		double[][] line = new double[2][n];
		for (int i = 0; i < n; i++)
		{
			double[] ll = fit.toLatLon(c[0][i], c[1][i]);
			line[0][i] = ll[0];
			line[1][i] = ll[1];
		}
		map.setTrack(line);
		profile.setHeights(c);
		int tagged = 0;
		for (boolean t : loop.tagged)
			if (t)
				tagged++;
		String width = tagged == 0 ? String.format(Locale.US, "%s m wide (OpenStreetMap has no widths)", number(loopWidth))
			: tagged == loop.size() ? "as wide as OpenStreetMap says"
				: String.format(Locale.US, "as wide as OpenStreetMap says on %.0f%%, %s m elsewhere", 100.0 * tagged / loop.size(), number(loopWidth));
		if (loop.fixedWidth() > 0)
		{
			int[] from = loop.fixedWidthFrom();
			int points = loop.size();
			String source = from[1] == 0 ? width
				: from[0] == 0 ? String.format(Locale.US, "its surface's outline on %.0f%%%s", 100.0 * from[1] / points,
					from[1] < points ? ", " + number(loopWidth) + " m elsewhere" : "")
				: String.format(Locale.US, "OpenStreetMap's widths on %.0f%%, its surface's outline on %.0f%%%s", 100.0 * from[0] / points,
					100.0 * from[1] / points, from[0] + from[1] < points ? ", " + number(loopWidth) + " m elsewhere" : "");
			width = String.format(Locale.US, "%s m wide all round, the width most of it has (%s)", number(loop.fixedWidth()), source);
		}
		// and the edges where OpenStreetMap maps the surface's outline
		int outlined = loop.outlined();
		if (outlined > 0)
			width += String.format(Locale.US, "; the edges are the outline of its surface on %.0f%%", 100.0 * outlined / loop.size());
		String straight = loop.straights == 0 ? "" : String.format(Locale.US, " %d straight%s made straight.", loop.straights, loop.straights == 1 ? "" : "s");
		tightInfo.setText(tightText());
		String name = circuitName();
		fileInfo.setText(html(String.format(Locale.US, "%s: %.2f km, %s.%s", name != null ? name : "The circuit", loop.length() / 1000, width, straight), OK));
		String direction = loop.directed ? "OpenStreetMap's one-way tags say which way round it goes"
			: "OpenStreetMap doesn't say which way round it goes, so it goes the way it's drawn";
		startInfo.setText(html((startClicked ? "The start is where you clicked."
			: startFromLayout ? "The start is the layout's " + kindName() + "." + (clickStart.isSelected() ? " Click the track to move it." : "")
			: startFromTag ? "The start is the " + kindName() + " OpenStreetMap marks on the raceway." + (clickStart.isSelected() ? " Click the track to move it." : "")
			: "The start is a guess: the middle of the longest straight." + (clickStart.isSelected() ? " Click the track where the start line is."
				: " Choose Sets the start, then click the track where the start line is."))
			+ "<br>The arrow shows the way round. " + direction + ".", null));
	}

	/** @return where the tight places are: how far each is from the start, m, round the track */
	private String tightWhere()
	{
		int n = loop.size();
		double step = loop.length() / n;
		List<Long> at = new ArrayList<Long>();
		for (int[] place : tightFound)
		{
			int len = ((place[1] - place[0]) % n + n) % n;
			at.add(Math.round(((place[0] + len / 2 - loopStart) % n + n) % n * step));
		}
		java.util.Collections.sort(at);
		StringBuilder s = new StringBuilder();
		for (int i = 0; i < at.size(); i++)
			s.append(i == 0 ? "" : i == at.size() - 1 ? " and " : ", ").append(at.get(i));
		return s.append(" m from the start").toString();
	}

	/** @return what the dialog says about the tight places (tightFound), as HTML */
	private String tightText()
	{
		if (loop == null || tightFound == null)
			return " ";
		if (tightFound.isEmpty())
			return html("None: OpenStreetMap's line is nowhere tighter than the road is wide.", OK);
		int count = tightFound.size();
		String found = String.format(Locale.US, "OpenStreetMap's line turns tighter than the road is wide in %d place%s (%s): it's mapped badly there.",
			count, count == 1 ? "" : "s", tightWhere());
		if (tightMoved == 0)
			return html(found + "<br>The track's inside edge folds over there (the segments' sides cross): tick the box to round it.", BAD);
		return html(found + String.format(Locale.US, "<br>Rounded there: the line moved %s m at most%s.", number(Math.round(tightMoved * 100) / 100.0),
			tightLeft == 0 ? "" : String.format(Locale.US, "; %d place%s still tight", tightLeft, tightLeft == 1 ? " is" : "s are")), WARN);
	}

	/** @return the import report's line on the tight places */
	private String tightReport()
	{
		if (tightFound == null || tightFound.isEmpty())
			return "none";
		String found = tightFound.size() + " where OpenStreetMap's line turns tighter than the road is wide (" + tightWhere() + ")";
		return tightMoved == 0 ? found + ", left as they are"
			: found + String.format(Locale.US, ", rounded: moved %s m at most%s", number(Math.round(tightMoved * 100) / 100.0),
				tightLeft == 0 ? "" : ", " + tightLeft + " still tight");
	}

	/** @return a name for the imported track: the circuit's */
	public String getTrackName()
	{
		String name = loop != null ? circuitName() : null;
		return name != null ? name : "OpenStreetMap track";
	}

	/** @return which line the start is at (startKind), as it's named to the user */
	private String kindName()
	{
		if (startKind < 0 || startKind >= Raceways.START_KINDS.length)
			return Raceways.START_KINDS[0];
		// where a circuit's start and finish are apart, the game's one line is its finish
		return Raceways.START_KINDS[startKind] + (startKind == 1 ? " (the game's start-finish line, where a lap ends and the next starts)" : "");
	}

	/**
	 * @return the circuit's name: its layout's (in English when it has one), else
	 *         the one most of its ways have; null for none
	 */
	private String circuitName()
	{
		Raceways.Layout layout = chosenLayout();
		if (layout != null && (layout.english != null || layout.name != null))
			return layout.english != null ? layout.english : layout.name;
		return loop != null ? loop.name : null;
	}

	/** @return the chosen terrain source, or null for none (flat) */
	private ElevationSource source()
	{
		Object s = sourceCombo.getSelectedItem();
		return s instanceof ElevationSource ? (ElevationSource) s : null;
	}

	private void setSource(ElevationSource source)
	{
		choosingSource = true;
		sourceCombo.setSelectedItem(source);
		choosingSource = false;
		sourceChosen();
	}

	/** the sources, and none */
	private void fillSources()
	{
		choosingSource = true;
		sourceCombo.removeAllItems();
		for (ElevationSource s : ElevationSource.ALL)
			sourceCombo.addItem(s);
		sourceCombo.addItem(FLAT);
		choosingSource = false;
		sourceChosen();
	}

	private void sourceChosen()
	{
		if (choosingSource)
			return;
		ElevationSource s = source();
		creditLabel.setText(s == null ? " " : html(s.credit, null));
		if (s != null)
		{
			spacingField.setText(number(s.spacing));
			suggestHeightSpline(heightSpline(s.resolution));
		}
		if (s != null && fit != null && data != null && !sourceCovers())
			heightsInfo.setText(html(s.name + " doesn't cover this track: choose another source.", BAD));
		else if (heights == null)
			heightsInfo.setText(" ");
		updateState();
	}

	/** @return whether the chosen source covers the track (false before there's one) */
	private boolean sourceCovers()
	{
		ElevationSource s = source();
		if (s == null || fit == null || data == null)
			return false;
		double[] at = fit.toLatLon(data[0][0], data[1][0]);
		return s.covers(at[0], at[1]);
	}

	private void downloadHeights()
	{
		if (fit == null || data == null || data[2] == null)
			return;
		final double spacing;
		try
		{
			spacing = Math.max(0, Double.parseDouble(spacingField.getText().trim()));
		}
		catch (NumberFormatException e)
		{
			JOptionPane.showMessageDialog(this, "Sample every needs a number of meters.", TITLE, JOptionPane.WARNING_MESSAGE);
			return;
		}
		final RacewayFit f = fit;
		final double[][] d = data;
		// the center line's spline, as data has it (from the loop's first point): the edges square to it, the samples along it
		final TrackFitter.CentreLine centre = loop == null ? null : loop.centreLine(0);
		final ElevationSource source = source();
		if (source == null)
			return;
		// the track's bridges and tunnels: their heights checked for the terrain under (or a deck over) them
		final double[] at = EdgeHeights.along(d[0], d[1], centre);
		// the crossings' download again when it failed (or never ran): the heights wait for it
		if (crossingsJson == null && crossingsWorker == null && !mainWays.isEmpty())
		{
			crossingsFailed = null;
			crossingsFailedDetail = null;
			downloadCrossings();
		}
		// the crossings' download, if it's still going: the heights wait for it at their end
		final SwingWorker<?, ?> crossingsBusy = crossingsWorker;
		final DownloadClock clock = new DownloadClock(text -> heightsInfo.setText(html(text, null)));
		heightsInfo.setToolTipText(null);
		clock.start("Downloading from " + source.name + "...");
		start(new SwingWorker<EdgeHeights, int[]>()
		{
			@Override
			protected EdgeHeights doInBackground() throws Exception
			{
				EdgeHeights got = EdgeHeights.edges(d[0], d[1], d[2], d[3], centre, f, INSET, spacing, source, (count, of) -> {
				    publish(new int[] { count, of });
				    return !isCancelled();
				});
				// the bridges and tunnels, if they're still downloading: wanted at the end, to straighten the heights across them
				if (crossingsBusy != null && !crossingsBusy.isDone())
				{
					publish(new int[] { -1, -1 });
					try
					{
						crossingsBusy.get(CROSSINGS_WAIT, java.util.concurrent.TimeUnit.SECONDS);
					}
					catch (java.util.concurrent.TimeoutException | ExecutionException | java.util.concurrent.CancellationException e)
					{
						// without them: the heights aren't straightened (done() says so)
					}
				}
				return got;
			}

			@Override
			protected void process(List<int[]> chunks)
			{
				int[] last = chunks.get(chunks.size() - 1);
				if (last[0] < 0)
					clock.doing("Waiting for the bridges and tunnels from OpenStreetMap...");
				else
					clock.doing(String.format(Locale.US, "Downloading from %s... %,d of %,d", source.name, last[0], last[1]));
			}

			@Override
			protected void done()
			{
				long took = clock.stop();
				if (worker == this)
					worker = null;
				if (isCancelled())
					return;
				try
				{
					heights = get();
					String text = String.format(Locale.US, "%,d heights downloaded in %d s", heights.sampled, took);
					// before the heights are written or shown: across the bridges and tunnels
					TrackCrossings bridges = trackCrossings(d, at);
					String bridged = bridgeHeights(heights, at, bridges);
					heightsSource = heights.sources != null ? heights.sources : source.name;
					final EdgeHeights got = heights;
					final String credit = heights.credit != null ? heights.credit : source.credit;
					boundsWriter = (out, name) -> EdgeHeights.writeBounds(out, name, d[0], d[1], d[2], d[3], got.left, got.right, centre, f, INSET, credit,
						Raceways.osmTimestamp(racewaysJson));
					if (heights.missing > 0)
						text += String.format(Locale.US, ", %,d missing (filled from their neighbors)", heights.missing);
					if (!heightsSource.equals(source.name))
						text += " (from " + heightsSource + ": finer data where " + source.name + " has only coarser)";
					text += ".<br>" + heightRange(heights.left, heights.right);
					if (bridged != null)
						text += "<br>" + bridged;
					if (crossingsJson == null)
						text += "<br><span style='color:#854F0B'>" + (crossingsFailed != null ? "The bridges and tunnels can't be downloaded from OpenStreetMap: " + escape(crossingsFailed)
							: "The bridges and tunnels from OpenStreetMap hadn't arrived") + ", so the heights aren't straightened across them: download the elevations again.</span>";
					if (bridges.unknown > 0)
						text += String.format(Locale.US, "<br><span style='color:#854F0B'>%d crossing%s with the track had no bridge, tunnel or layer tags in OpenStreetMap: check the profile for dips there.</span>",
							bridges.unknown, bridges.unknown == 1 ? "" : "s");
					bankingLevel = askBanking(heights.resolution);
					// the heights' spline as close as the data the heights came from is fine
					if (!Double.isNaN(heights.resolution))
						suggestHeightSpline(heightSpline(heights.resolution));
					if (bankingLevel)
						text += "<br>Level across (no banking), at the center line's heights: the elevation data is " + number(heights.resolution) + " m apart.";
					heightsInfo.setText(html(text, OK));
					// (why the bridges' download failed, each server's answer, when it did)
					heightsInfo.setToolTipText(crossingsJson == null && crossingsFailedDetail != null
						? html("Why the bridges and tunnels couldn't be downloaded: " + escape(crossingsFailedDetail), null) : null);
					profile.setHeights(oriented());
				}
				catch (InterruptedException | ExecutionException e)
				{
					heightsInfo.setText(html("Can't download the heights: " + cause(e), BAD));
				}
				updateState();
			}
		});
	}

	/**
	 * Whether the elevation data is fine enough for the track's banking: coarser than
	 * EdgeHeights.BANKING_SPACING, a warning, and the track level across; at it, the
	 * user's choice; finer, used.
	 *
	 * @param spacing how far apart the coarsest data the heights came from has its samples, m
	 * @return whether the track is to be level across (no banking)
	 */
	private boolean askBanking(double spacing)
	{
		double limit = EdgeHeights.BANKING_SPACING;
		if (Double.isNaN(spacing) || spacing < limit - 1e-9)
			return false;
		String why = String.format(Locale.US, "The elevation data here has its samples %s m apart.%n"
			+ "Across a track %s m wide, the difference between its edges' heights is then mostly the%n"
			+ "terrain's slope over tens of meters, not the road's banking.", number(spacing), number(loopWidth));
		if (spacing > limit + 1e-9)
		{
			JOptionPane.showMessageDialog(this, why + String.format(Locale.US, "%n%nThat isn't accurate enough for banking: the track is level across (no banking),%n"
				+ "at the center line's heights. Its climbs and dips along the lap are kept."), "Elevations not accurate enough for banking",
				JOptionPane.WARNING_MESSAGE);
			return true;
		}
		int answer = JOptionPane.showConfirmDialog(this, why + String.format(Locale.US, "%n%nUse it for the track's banking?%n"
			+ "(No: the track is level across at the center line's heights; its climbs and dips along the lap are kept.)"), "Elevations at the limit for banking",
			JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
		return answer != JOptionPane.YES_OPTION;
	}

	/**
	 * @param resolution how far apart the elevation data has its samples, m
	 * @return how close the heights' spline keeps to the data, m: about its noise (a few
	 *         centimeters for lidar, more for coarser data)
	 */
	static double heightSpline(double resolution)
	{
		return resolution <= 1 ? 0.05 : resolution <= 5 ? 0.1 : resolution <= 10 ? 0.25 : 1;
	}

	/**
	 * Puts how close the heights' spline keeps to the data in its field, unless the
	 * user has typed their own value there (anything other than the last one put there).
	 */
	private void suggestHeightSpline(double tolerance)
	{
		String now = heightSmoothField.getText().trim();
		if (heightSuggested != null && !now.equals(heightSuggested) && !now.isEmpty())
			return;
		heightSuggested = number(tolerance);
		heightSmoothField.setText(heightSuggested);
	}

	private static String heightRange(double[] zl, double[] zr)
	{
		double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
		for (double[] z : new double[][] { zl, zr })
			for (double v : z)
			{
				min = Math.min(min, v);
				max = Math.max(max, v);
			}
		return String.format(Locale.US, "Edges %.1f to %.1f m high, %.1f m range.", min, max, max - min);
	}

	private void start(SwingWorker<?, ?> w)
	{
		if (worker != null)
			worker.cancel(true);
		worker = w;
		updateState();
		w.execute();
	}

	private void updateState()
	{
		boolean busy = worker != null || finding != null;
		findButton.setEnabled(finding == null);
		boolean have = data != null;
		racewaysButton.setEnabled(!busy);
		widthField.setEnabled(!busy);
		straightenField.setEnabled(!busy);
		roundCheck.setEnabled(!busy);
		clickStart.setEnabled(loop != null);
		clickStraight.setEnabled(loop != null);
		clearMarksButton.setEnabled(!marks.isEmpty() || markStart != null);
		boolean download = have && source() != null;
		sourceCombo.setEnabled(have);
		spacingField.setEnabled(download);
		heightsButton.setEnabled(download && fit != null && sourceCovers() && !busy);
		heightsButton.setToolTipText(fit == null ? "Download the raceways first: the heights are looked up where the track is"
			: download && !sourceCovers() ? source().name + " doesn't cover this track" : null);
		importButton.setEnabled(have && !busy);
	}

	/** how long a reason for a failed download may be in the dialog's text, characters */
	private static final int	BRIEF	= 120;

	/** @return why a download failed, short enough for the dialog: Overpass's servers' answers summed up, a long one cut */
	private static String briefly(String why)
	{
		if (why == null)
			return null;
		if (why.startsWith("no Overpass server answered"))
			return "no Overpass server answered (busy, or the request took too long); the details are in the tooltip";
		return why.length() <= BRIEF ? why : why.substring(0, BRIEF).trim() + "...";
	}

	/** @return text with what HTML would take as markup escaped */
	private static String escape(String text)
	{
		return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	private static String cause(Exception e)
	{
		Throwable t = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
		return t.getMessage() == null ? t.toString() : t.getMessage();
	}

	private static String html(String text, Color color)
	{
		String style = color == null ? "" : String.format(" style='color:#%06x'", color.getRGB() & 0xffffff);
		return "<html><div width=300" + style + ">" + text + "</div></html>";
	}

	private double option(JTextField field, String name, double min) throws NumberFormatException
	{
		double v;
		try
		{
			v = Double.parseDouble(field.getText().trim());
		}
		catch (NumberFormatException e)
		{
			throw new NumberFormatException(name + " needs a number");
		}
		if (!(v >= min))
			throw new NumberFormatException(name + " must be at least " + number(min));
		return v;
	}

	private void doImport()
	{
		if (data == null)
			return;
		TrackFitter.Options options = new TrackFitter.Options();
		try
		{
			options.sampleSpacing = option(sampleField, "Sample spacing", 0.1);
			options.trackStep = option(trackStepField, "Track step", 0.1);
			options.widthSmoothing = option(widthSmoothField, "Width smoothing", 0);
			// the heights a spline within this of the data's, the segments' within it too (at most the default)
			options.heightSmoothing = 0;
			options.heightSpline = option(heightSmoothField, "The heights' tolerance", 0);
			if (options.heightSpline > 0)
				options.heightTolerance = Math.min(options.heightTolerance, Math.max(0.05, options.heightSpline));
			options.headingTolerance = option(headingTolField, "The heading tolerance", 0.0001);
			options.widthTolerance = option(widthTolField, "The width tolerance", 0.001);
			options.spirals = spiralCheck.isSelected();
			if (options.spirals)
				options.spiralTolerance = option(spiralTolField, "The spirals' tolerance", 0.01);
			// one width all round: the widths don't end segments
			if (!variableWidths)
				options.widthTolerance = 1e9;
		}
		catch (NumberFormatException e)
		{
			JOptionPane.showMessageDialog(this, e.getMessage() + ".", TITLE, JOptionPane.WARNING_MESSAGE);
			return;
		}
		double[][] c = oriented();
		if (heights == null && source() != null)
		{
			int answer = JOptionPane.showConfirmDialog(this, "The elevations aren't downloaded: import the track flat?", getTitle(),
				JOptionPane.OK_CANCEL_OPTION);
			if (answer != JOptionPane.OK_OPTION)
				return;
		}
		// the center line: the spline, from the start the way the track goes (none when
		// it's made straight: its points are then off the spline)
		options.centre = loop.centreLine(loopStart);
		// the outline's edges (a variable-width track): the widths measured from the fitted
		// center line out to them (none for a fixed-width track or without an outline)
		options.edges = options.centre != null && variableWidths ? TrackFitter.edges(loop.edgeSplines()) : null;
		if (kerbCheck.isSelected())
			options.preferredEnds = kerbEnds(c, options.centre);
		// the heights downloaded are sampled this far inside the edges
		if (heights != null)
			options.heightInset = INSET;
		double[] start = fit != null ? fit.start(c[0], c[1]) : null;
		try
		{
			result = TrackFitter.importData(c, start, options);
			importedData = c;
			importedStart = start;
			importedOptions = options;
			importedSettings = describe(options);
		}
		catch (RuntimeException e)
		{
			JOptionPane.showMessageDialog(this, "Can't import " + getTrackName() + ":\n" + e, getTitle(), JOptionPane.ERROR_MESSAGE);
			return;
		}
		dispose();
	}

	/**
	 * @return where the kerbs beside the lap start and end, and where those mapped
	 *         as areas finish tapering (reach their full width), m along the center
	 *         line c from its first point, as TrackFitter.Options.preferredEnds has
	 *         them; null for none
	 */
	private double[] kerbEnds(double[][] c, TrackFitter.CentreLine centre)
	{
		if (loop == null || kerbs.isEmpty())
			return null;
		int n = c[0].length;
		// along the center line: its spline's, or straight between its points
		double[] along = new double[n + 1];
		double[] onCurve = centre == null ? null : centre.dataAlong();
		for (int i = 0; i < n; i++)
			along[i + 1] = onCurve != null ? (i + 1 < n ? onCurve[i + 1] : centre.length())
				: along[i] + Math.hypot(c[0][(i + 1) % n] - c[0][i], c[1][(i + 1) % n] - c[1][i]);
		double total = along[n];
		List<Double> ends = new ArrayList<Double>();
		for (Barriers.Kerb kerb : kerbs)
		{
			// where its points are along the lap and how far from the center line
			// (left positive), those beside the track
			List<double[]> at = new ArrayList<double[]>();
			for (int j = 0; j < kerb.lat.length; j++)
			{
				if (kerb.area && j == kerb.lat.length - 1)
					break; // the first point again
				double[] p = loop.xy(kerb.lat[j], kerb.lon[j]);
				double nearest = Double.MAX_VALUE, where = 0, side = 0, reach = 0;
				for (int i = 0; i < n; i++)
				{
					int k = (i + 1) % n;
					double dx = c[0][k] - c[0][i], dy = c[1][k] - c[1][i], length2 = dx * dx + dy * dy;
					double t = length2 > 0 ? Math.max(0, Math.min(1, ((p[0] - c[0][i]) * dx + (p[1] - c[1][i]) * dy) / length2)) : 0;
					double d = Math.hypot(c[0][i] + t * dx - p[0], c[1][i] + t * dy - p[1]);
					if (d < nearest)
					{
						nearest = d;
						where = along[i] + t * (along[i + 1] - along[i]);
						side = dx * (p[1] - c[1][i]) - dy * (p[0] - c[0][i]) >= 0 ? 1 : -1;
						reach = c[2] == null || c[3] == null ? 6 : Math.max(Math.max(c[2][i], c[3][i]), Math.max(c[2][k], c[3][k]));
					}
				}
				if (centre != null)
					// exactly where on the spline it's square to it
					for (int it = 0; it < 4; it++)
					{
						double[] q = centre.at(where), t = centre.tangent(where);
						where += (p[0] - q[0]) * t[0] + (p[1] - q[1]) * t[1];
					}
				if (nearest <= reach + KERB_NEAR)
					at.add(new double[] { ((where % total) + total) % total, side * nearest });
			}
			if (at.size() < 2)
				continue;
			// the stretch of lap it's beside: round the lap from its points, less the widest gap between them
			at.sort((u, v) -> Double.compare(u[0], v[0]));
			int m = at.size(), after = 0;
			double gap = -1;
			for (int j = 0; j < m; j++)
			{
				double g = j + 1 < m ? at.get(j + 1)[0] - at.get(j)[0] : at.get(0)[0] + total - at.get(m - 1)[0];
				if (g > gap)
				{
					gap = g;
					after = (j + 1) % m;
				}
			}
			double from = at.get(after)[0], length = total - gap;
			if (length < KERB_MIN || length > total / 2)
				continue;
			ends.add(from);
			ends.add(at.get((after + m - 1) % m)[0]);
			if (kerb.area && m >= 4)
			{
				// its tapers: from each end to the first point at (nearly) its full width
				// across, measured out from its edge nearest the center line
				double sum = 0;
				for (double[] q : at)
					sum += q[1];
				double side = Math.signum(sum), inner = Double.MAX_VALUE, outer = 0;
				for (double[] q : at)
				{
					inner = Math.min(inner, side * q[1]);
					outer = Math.max(outer, side * q[1]);
				}
				double full = outer - inner;
				if (full < KERB_TAPER_WIDTH)
					continue;
				double first = Double.MAX_VALUE, last = -1;
				for (double[] q : at)
					if (side * q[1] - inner >= KERB_FULL * full)
					{
						double r = ((q[0] - from) % total + total) % total;
						first = Math.min(first, r);
						last = Math.max(last, r);
					}
				if (first >= KERB_MIN && first <= length - KERB_MIN)
					ends.add((from + first) % total);
				if (last > first && last >= KERB_MIN && last <= length - KERB_MIN)
					ends.add((from + last) % total);
			}
		}
		if (ends.isEmpty())
			return null;
		double[] out = new double[ends.size()];
		for (int i = 0; i < out.length; i++)
			out[i] = ends.get(i);
		return out;
	}

	/** the center height along the lap */
	private static class ProfilePanel extends JPanel
	{
		private static final long	serialVersionUID	= 1L;
		private double[]			along, height;
		private String				note				= "The elevation profile shows here.";

		ProfilePanel()
		{
			setPreferredSize(new Dimension(480, 90));
			setBorder(BorderFactory.createLineBorder(Color.GRAY));
		}

		/** @param data the center line with its edges' heights (data[4], data[5]), or null for none */
		void setHeights(double[][] data)
		{
			double[] zl = data == null ? null : data[4], zr = data == null ? null : data[5];
			if (zl == null)
			{
				along = height = null;
				note = data == null ? "The elevation profile shows here." : "The elevation profile shows here once downloaded.";
			}
			else
			{
				int n = zl.length;
				along = new double[n + 1];
				height = new double[n + 1];
				for (int i = 0; i <= n; i++)
				{
					if (i > 0)
						along[i] = along[i - 1] + Math.hypot(data[0][i % n] - data[0][i - 1], data[1][i % n] - data[1][i - 1]);
					height[i] = (zl[i % n] + zr[i % n]) / 2;
				}
			}
			repaint();
		}

		@Override
		protected void paintComponent(Graphics g0)
		{
			super.paintComponent(g0);
			Graphics2D g = (Graphics2D) g0.create();
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			int w = getWidth(), h = getHeight();
			if (along == null)
			{
				g.setColor(Color.GRAY);
				g.drawString(note, 8, h / 2 + 4);
				g.dispose();
				return;
			}
			double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
			for (double v : height)
			{
				min = Math.min(min, v);
				max = Math.max(max, v);
			}
			double range = Math.max(max - min, 1);
			int top = 18, bottom = h - 6, left = 6, right = w - 6;
			double total = along[along.length - 1];
			Path2D.Double p = new Path2D.Double();
			for (int i = 0; i < along.length; i++)
			{
				double x = left + (right - left) * along[i] / total;
				double y = bottom - (bottom - top) * (height[i] - min) / range;
				if (i == 0)
					p.moveTo(x, y);
				else
					p.lineTo(x, y);
			}
			g.setColor(new Color(0x1D, 0x9E, 0x75));
			g.draw(p);
			g.setColor(Color.DARK_GRAY);
			g.drawString(String.format(Locale.US, "center %.1f to %.1f m over %.2f km", min, max, total / 1000), 8, 14);
			g.dispose();
		}
	}
}
