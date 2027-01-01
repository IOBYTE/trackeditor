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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
import utils.geo.EdgeHeights;
import utils.geo.ElevationSource;
import utils.geo.RacewayFit;
import utils.geo.RacewayImport;
import utils.geo.RacewayLoop;
import utils.geo.Raceways;

/**
 * Imports a track from OpenStreetMap: the map to find the circuit, its raceways
 * downloaded and the main circuit's ways (or a layout OpenStreetMap maps) chained
 * into the center line, already in place on the earth (the start's latitude,
 * longitude and heading, the Georeference), and its edges' heights from a terrain
 * service (USGS in the United States). Once the track is made, what was downloaded
 * for it is kept in the new track's source folder (saveDownloads, utils.SourceFolder).
 */
public final class OsmImportDialog extends JDialog
{
	private static final long		serialVersionUID	= 1L;
	private static final Color		OK					= new Color(0x3B, 0x6D, 0x11);
	private static final Color		BAD					= new Color(0xA3, 0x2D, 0x2D);
	private static final Color		WARN				= new Color(0x85, 0x4F, 0x0B);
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
	/** Pits from OpenStreetMap after the import (and after the barriers, when they're added too) */
	private final JCheckBox			pitsCheck			= new JCheckBox("Then add the pits from OpenStreetMap", true);
	/** Get Background Image after the import (and after the barriers and the pits, when they're asked for too) */
	private final JCheckBox			backgroundCheck		= new JCheckBox("Then get a background image", true);
	/** the terrain's elevation map made after the import (and after the barriers and the pits, when they're asked for too) */
	private final JCheckBox			elevationMapCheck	= new JCheckBox("Then generate a terrain elevation map", true);
	/** whether the barriers can be added: as File > Import shows them (EditorFrame.barriersShown) */
	private final boolean			barriersAllowed;
	private final JTextField		widthField			= new JTextField("12", 4);
	private final JTextField		straightenField		= new JTextField(number(RacewayLoop.STRAIGHTEN), 4);
	private final JTextField		widthBlendField		= new JTextField(number(RacewayLoop.WIDTH_BLEND), 4);
	/** how far each side of a tight turn the barrier it brings in is blended (not with variable widths) */
	private final JTextField		tightBlendField		= new JTextField(number(utils.circuit.TightTurnBlend.LENGTH), 4);
	private final JCheckBox			kerbCheck			= new JCheckBox(KERB_TEXT, true);
	private static final String		KERB_TEXT			= "Put segment ends where kerbs end";
	private final JLabel			startInfo			= new JLabel(" ");
	/** what a click on the map does: sets the start, marks a straight or moves the search center */
	private final javax.swing.JRadioButton	clickStart	= new javax.swing.JRadioButton("Sets the start");
	private final javax.swing.JRadioButton	clickCenter	= new javax.swing.JRadioButton("Moves the search center", true);
	private final javax.swing.JRadioButton	clickStraight	= new javax.swing.JRadioButton("Marks a straight");
	private final JButton			clearMarksButton	= new JButton("Clear");
	private final JLabel			marksInfo			= new JLabel("None: choose Marks a straight, then click both ends of one.");
	private final JCheckBox			roundCheck			= new JCheckBox("Round the center line where it turns tighter than the road is wide", true);
	private final JLabel			tightInfo			= new JLabel(" ");
	/** one end of a straight clicked, waiting for the other, or null */
	private double[]				markStart;

	/** the map's marked straights, and the end waiting for the other */
	private void buildLoopMarksShown()
	{
		map.setMarks(imp.marksShown, markStart);
	}
	private final JButton			importButton		= new JButton("Import...");

	/**
	 * whether the track is imported with its widths as they change along it (CSR's
	 * experimental preference): else it's one width all round, and the width
	 * smoothing and tolerance aren't shown or used
	 */
	private final boolean			variableWidths;
	/** the import: what's read, chosen and fitted, step by step (the dialog's controls say how) */
	private final RacewayImport		imp;
	/** the bridges' and tunnels' download in a track's source folder */
	public static final String		CROSSINGS_SAVED		= RacewayImport.CROSSINGS_SAVED;
	/** how long the elevations wait at their end for the crossings' download, s */
	private static final long		CROSSINGS_WAIT		= 150;
	/** the crossings' download: apart from worker, so the elevations can be downloaded while it runs */
	private SwingWorker<?, ?>		crossingsWorker;
	/** the new project the import was made as (setNewProject), for importParameters; null when not known */
	private utils.NewProject			newProject;

	private SwingWorker<?, ?>		worker;

	private TrackFitter.Result	result;

	// the circuit's layouts OpenStreetMap maps (route=raceway relations), the one the
	// lap is made of (none chosen: the raceways' main circuit), and the one Find found
	private final JComboBox<Object>	layoutCombo			= new JComboBox<Object>();
	private boolean					choosingLayout		= false;
	private long					foundLayout			= 0;
	private static final String		NO_LAYOUT			= "None: the main circuit of the raceways";
	private static final String		TITLE				= "Import Track from OpenStreetMap";
	/** how near the loop a click must be to move the start there, m */
	private static final double		START_REACH			= RacewayImport.START_REACH;

	/** @return the elevation source the imported track's heights were downloaded from; null for none */
	public String elevationSource()
	{
		return imp.projectSource();
	}

	/** @return whether to open Pits from OpenStreetMap after the import (OsmPitsDialog), after the barriers */
	public boolean wantsPits()
	{
		return barriersAllowed && pitsCheck.isSelected();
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

	/**
	 * @return every value the import used, as a command file's section ("[osm track
	 *         import]", then "name = value" a line, "#" starting a comment): what a
	 *         command-line import needs to run it again, the same way. The new project
	 *         it was made as (setNewProject), the data it read (the raceways in the
	 *         track's source folder), the circuit and its start, the straights marked,
	 *         every setting in this dialog (CSR's experimental ones only when the
	 *         track is, as the dialog shows them), whether the heights bank the track (asked
	 *         when the elevation data is at the limit for banking), and the fit's
	 *         options this dialog doesn't set (TrackFitter.Options' defaults); a
	 *         control this list leaves out is named in a comment at the end, so it's
	 *         not missed. Null before an import.
	 */
	public String importParameters()
	{
		if (imp.importedOptions == null)
			return null;
		TrackFitter.Options o = imp.importedOptions;
		CommandSection section = new CommandSection(this, "osm track import");
		java.util.function.BiConsumer<String, Object> line = section::line;
		java.util.function.BiConsumer<String, JComponent> control = section::control;
		section.comment("the values this import used: a command-line import runs it again with them");
		if (getOwner() instanceof EditorFrame)
		{
			EditorFrame frame = (EditorFrame) getOwner();
			// (as the command line's check names it: torcs, sd or csr)
			line.accept("game", frame.getGameType() == utils.GameType.SPEED_DREAMS ? "sd" : frame.getGameType().getShortName().toLowerCase(Locale.ROOT));
			line.accept("csr experimental", frame.getCsrExperimental() ? "yes" : "no");
		}
		if (newProject != null)
		{
			section.comment("the new project, as the New Project dialog made it (the folder: its tracks folder's category folder and its own name)");
			line.accept("track name", CommandSection.oneLine(getTrackName()));
			line.accept("project name", CommandSection.oneLine(newProject.name));
			line.accept("project category", CommandSection.oneLine(newProject.category));
			line.accept("project subcategory", newProject.subcategory != null ? CommandSection.oneLine(newProject.subcategory) : "none");
			line.accept("project version", newProject.version);
			line.accept("project folder", CommandSection.oneLine(newProject.path));
			line.accept("project author", CommandSection.oneLine(newProject.author));
			line.accept("project email", CommandSection.oneLine(newProject.email));
			line.accept("project copyright", CommandSection.oneLine(newProject.copyright));
			line.accept("project description", CommandSection.oneLine(newProject.description));
		}
		line.accept("raceways", utils.SourceFolder.NAME + "/" + RACEWAYS_SAVED);
		String osm = osmTimestamp();
		if (osm != null)
			section.comment("OpenStreetMap's data as of " + osm);
		control.accept("center", centerField);
		control.accept("radius", radiusField);
		section.comment("km");
		control.accept("leave out", excludeField);
		Raceways.Layout layout = chosenLayout();
		section.covered("layoutCombo");
		line.accept("layout", layout != null ? layout.id + "" : "main circuit");
		if (layout != null)
			section.comment(layout + " (relation " + layout.id + ")");
		if (imp.loop != null)
		{
			double[] at = imp.loop.latLon(imp.loop.x[imp.loopStart], imp.loop.y[imp.loopStart]);
			line.accept("start", String.format(Locale.US, "%.7f, %.7f", at[0], at[1]));
		}
		StringBuilder straights = new StringBuilder();
		for (double[] m : imp.marks)
			straights.append(straights.length() == 0 ? "" : "; ").append(String.format(Locale.US, "%.7f, %.7f, %.7f, %.7f", m[0], m[1], m[2], m[3]));
		line.accept("straights", straights.length() == 0 ? "none" : straights.toString());
		section.comment("each marked straight's ends: latitude, longitude, latitude, longitude; \"; \" between straights");
		section.covered("sourceCombo");
		// the source the heights were asked of, by its id (ElevationSource.find): what
		// a command-line import asks again, the finer ones filling in as they did
		line.accept("elevation source", imp.heights == null ? "none" : imp.heightsAsked != null ? imp.heightsAsked.id : imp.heightsSource);
		if (imp.heights != null && imp.heightsAsked != null)
			section.comment(imp.heightsAsked.name + (imp.heightsAsked.name.equals(imp.heightsSource) ? "" : "; the heights came from " + imp.heightsSource));
		control.accept("elevation spacing", spacingField);
		section.comment("m along each edge");
		line.accept("banking", imp.heights != null && !imp.bankingLevel ? "yes" : "no");
		String spacing = number(EdgeHeights.BANKING_SPACING);
		section.comment("no: level across at the center line's heights (no heights; the elevation data more than " + spacing + " m apart; or " + spacing
			+ " m apart, and the answer when asked was not to bank)");
		control.accept("width", widthField);
		control.accept("straighten", straightenField);
		// CSR's experimental options (variable widths) only when the track is: the
		// dialog shows them only then
		if (variableWidths)
			control.accept("width blend", widthBlendField);
		else
			section.hidden(widthBlendField, widthSmoothField, widthTolField);
		control.accept("round tight corners", roundCheck);
		if (variableWidths)
			section.hidden(tightBlendField);
		else
		{
			control.accept("tight turn blend", tightBlendField);
			section.comment(utils.OsmTrackImport.TIGHT_TURN_BLEND_COMMENT);
		}
		control.accept("spline tolerance", splineTolField);
		control.accept("kerb segment ends", kerbCheck);
		control.accept("sample spacing", sampleField);
		control.accept("track step", trackStepField);
		if (variableWidths)
			control.accept("width smoothing", widthSmoothField);
		control.accept("heights within", heightSmoothField);
		control.accept("heading tolerance", headingTolField);
		if (variableWidths)
			control.accept("width tolerance", widthTolField);
		control.accept("spirals", spiralCheck);
		control.accept("spiral tolerance", spiralTolField);
		// the new track's terrain's: the dialog doesn't set it (Properties > Terrain does)
		double margin = getOwner() instanceof EditorFrame ? ((EditorFrame) getOwner()).getTerrainGeneration().getBorderMargin() : Double.NaN;
		line.accept("border margin", number(Double.isNaN(margin) ? utils.circuit.TerrainGeneration.DEFAULT_BORDER_MARGIN : margin));
		section.comment(utils.OsmTrackImport.BORDER_MARGIN_COMMENT);
		control.accept("then barriers", barriersCheck);
		control.accept("then pits", pitsCheck);
		control.accept("then background image", backgroundCheck);
		control.accept("then elevation map", elevationMapCheck);
		section.comment("lengths in m, the heading tolerance in rad");
		// the fit's options the dialog doesn't set: as the editor has them
		line.accept("fit smoothing", number(o.smoothing));
		line.accept("fit height smoothing", number(o.heightSmoothing));
		line.accept("fit height tolerance", number(o.heightTolerance));
		line.accept("fit fold offset", o.foldOffset ? "yes" : "no");
		line.accept("fit straight radius", number(o.straightRadius));
		line.accept("fit default half width", number(o.defaultHalfWidth));
		line.accept("fit turn freedom", number(o.turnFreedom));
		line.accept("fit snap distance", number(o.snapDistance));
		// (the zipped corners are fitted again with variable widths only)
		if (variableWidths)
		{
			line.accept("fit zipped corners", o.zippedCorners.name().toLowerCase(Locale.ROOT).replace('_', ' '));
			line.accept("fit zipped tolerance", number(o.zippedTolerance));
		}
		line.accept("fit height inset", number(o.heightInset));
		section.comment("worked out from the data, not set: " + (o.centre != null ? "the center line's spline" : "a smoothed center line")
			+ (o.edges != null ? ", the outline's edges" : "") + (o.preferredEnds != null ? ", " + o.preferredEnds.length + " kerb ends" : "")
			+ (o.breaks != null ? ", " + o.breaks.length + " segment ends asked for" : ""));
		// what a click on the map does, and the place search, aren't values the import uses
		section.covered("findField", "clickStart", "clickCenter", "clickStraight");
		return section.finish();
	}


	/** @return the downloads this dialog made or tried (logDownload), a line each and its result under it, for the import's report */
	public String downloadsReport()
	{
		String downloads = imp.downloadsReport();
		return downloads != null ? downloads : "none in this dialog";
	}
	/**
	 * @return the elevation source and what the heights came from, a line each, for
	 *         the import's report: the source chosen (its credit, resolution, the
	 *         spacing asked for, whether it sends areas whole), and with heights the
	 *         sources they came from (finest first), how many points at each data
	 *         spacing, the coarsest, missing points, banking and the edges' range
	 */
	public String elevationReport()
	{
		return imp.elevationReport(source(), spacingField.getText().trim());
	}
	/**
	 * Tells the import which new project it was made as, for its command file's
	 * section (importParameters).
	 *
	 * @param info the project's name, category, folder and the rest, as the New
	 *            Project dialog made them; null for none
	 */
	public void setNewProject(utils.NewProject info)
	{
		newProject = info;
	}

	/**
	 * @return what the import fitted the track to, to fit it again later
	 *         (utils.ImportRecord: kept in the track's source folder), or null before
	 *         an import
	 */
	public utils.ImportRecord importRecord()
	{
		return imp.importRecord();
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
		imp = new RacewayImport(variableWidths);
		// another circuit's: the bridges' and tunnels' download stopped
		imp.crossingsForgotten = () -> {
			if (crossingsWorker != null)
				crossingsWorker.cancel(true);
			crossingsWorker = null;
		};
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		addWindowListener(new WindowAdapter()
		{
			@Override
			public void windowClosed(WindowEvent e)
			{
				if (worker != null)
					worker.cancel(true);
				// the bridges' and tunnels' download stopped if it's still running, but
				// what came of it kept: Import closes the dialog before the editor keeps
				// the downloads in the new track's source folder (saveDownloads)
				if (crossingsWorker != null)
					crossingsWorker.cancel(true);
				crossingsWorker = null;
				map.dispose();
			}
		});

		TrackFitter.Options defaults = new TrackFitter.Options();
		sampleField.setText(number(defaults.sampleSpacing));
		trackStepField.setText(number(defaults.trackStep));
		// the widths measured to the outline's splines, or OpenStreetMap's width tags: not smoothed again
		widthSmoothField.setText(number(0));
		suggestHeightSpline(RacewayImport.heightSpline(1));
		headingTolField.setText(number(defaults.headingTolerance));
		widthTolField.setText(number(defaults.widthTolerance));
		// spirals in corners on unless unchecked (the fitter's own default stays off: an import kept before
		// the option was saved is fitted again as it was, ImportRecord)
		spiralCheck.setSelected(true);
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
		widthBlendField.addActionListener(e -> buildLoop());
		widthBlendField.addFocusListener(new java.awt.event.FocusAdapter()
		{
			@Override
			public void focusLost(java.awt.event.FocusEvent e)
			{
				if (imp.loop != null && Math.abs(widthBlend() - imp.loopWidthBlend) > 1e-9)
					buildLoop();
			}
		});
		roundCheck.addActionListener(e -> buildLoop());
		splineTolField.addActionListener(e -> buildLoop());
		splineTolField.addFocusListener(new java.awt.event.FocusAdapter()
		{
			@Override
			public void focusLost(java.awt.event.FocusEvent e)
			{
				if (imp.loop != null && Math.abs(spline() - imp.loopSpline) > 1e-9)
					buildLoop();
			}
		});
		straightenField.addFocusListener(new java.awt.event.FocusAdapter()
		{
			@Override
			public void focusLost(java.awt.event.FocusEvent e)
			{
				if (imp.loop != null && Math.abs(straighten() - imp.loopStraighten) > 1e-9)
					buildLoop();
			}
		});
		widthField.addFocusListener(new java.awt.event.FocusAdapter()
		{
			@Override
			public void focusLost(java.awt.event.FocusEvent e)
			{
				if (imp.loop != null && Math.abs(trackWidth() - imp.loopWidth) > 1e-9)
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
			imp.marks.clear();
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
		return imp.reimport(breaks, zipped, corners, cornersTolerance);
	}

	/** @return the imported track, or null when cancelled */
	public TrackFitter.Result getResult()
	{
		return result;
	}

	/** @return when OpenStreetMap's data the raceways are from was (UTC), or null when not known */
	public String osmTimestamp()
	{
		return imp.osmTimestamp();
	}

	/** the raceways' download in a track's source folder */
	public static final String	RACEWAYS_SAVED	= RacewayImport.RACEWAYS_SAVED;
	/** the edges' heights downloaded, in a track's source folder (EdgeHeights.writeBounds) */
	public static final String	HEIGHTS_SAVED	= RacewayImport.HEIGHTS_SAVED;
	/** the public roads' download (for a circuit on public roads) in a track's source folder */
	public static final String	ROADS_SAVED		= RacewayImport.ROADS_SAVED;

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
		return imp.saveDownloads(folder, name);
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
				imp.startClicked = false;
				chooseMainCircuit();
			}
		});
		row(p, c, "Layout", layoutCombo);
		row(p, c, null, racewayInfo);
		row(p, c, "Map click", flow(clickStart, clickStraight));
		row(p, c, null, clickCenter);
		row(p, c, "Width", flow(widthField, new JLabel("m where OpenStreetMap has none")));
		if (variableWidths)
		{
			widthBlendField.setToolTipText("<html>Where OpenStreetMap's width changes from one way to the next (their width tags, or the default where a way has none),<br>"
				+ "the width goes from one to the other in a straight ramp this far each side of the change, rather than in a step.<br>"
				+ "Only where the outline gives no edge: the outline's edges are the surface's own. 0 for a step.</html>");
			row(p, c, "Width changes", flow(new JLabel("blended over"), widthBlendField, new JLabel("m each side (0 for a step)")));
		}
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
		// (with variable widths the zippers end the sides inside tight turns)
		if (!variableWidths)
		{
			tightBlendField.setToolTipText("<html>A side on the inside of a tight turn stops short of the curve's center (past it the game folds the side over),<br>"
			+ "which brings its barrier closer to the track there. The sides before and after go back out to where they were<br>"
			+ "in a straight ramp this long, segments split where it ends. 0 for a step.</html>");
			row(p, c, "Tight turns", flow(new JLabel("barriers brought in blended over"), tightBlendField, new JLabel("m each side (0 for a step)")));
		}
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
		// after the barriers: adding them fits the track again, which would leave the pit
		// lane behind. Shown and checked as the barriers are (File > Import shows Pits from
		// OpenStreetMap as it does Features from OpenStreetMap; Fit the Lane needs CSR's
		// experimental borders)
		pitsCheck.setToolTipText("<html>After the import (and after the barriers, when they're added too), Pits from OpenStreetMap opens:<br>"
			+ "what OpenStreetMap has for the pits beside the track, from the raceways the import keeps, with Fit the Lane to fit<br>"
			+ "the pit lane, the pit wall and the pits to it (CSR, experimental), or Add Pits to add them (the others). It doesn't block the editor, so the map can be looked at;<br>"
			+ "the background image and the elevation map, when they're asked for too, come once it's closed.</html>");
		pitsCheck.setSelected(variableWidths);
		if (barriersAllowed)
			row(p, c, null, flow(pitsCheck));
		// last, after the barriers and the pits: adding the barriers builds the track again,
		// which starts its project and terrain settings afresh
		backgroundCheck.setToolTipText("<html>After the import (and after the barriers and the pits, when they're asked for too), Get Background Image opens:<br>"
			+ "an aerial image where the track is, turned and scaled to it.</html>");
		row(p, c, null, flow(backgroundCheck));
		elevationMapCheck.setToolTipText("<html>After the import (and after the barriers, the pits and the background image, when they're asked for too),<br>"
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
		if (!imp.allWays.isEmpty())
		{
			double[] mid = middle(imp.allWays);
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
		imp.clearLocation();
		map.setRaceways(null);
		map.setTrack(null);
		racewayInfo.setText(" ");
		clickCenter.setSelected(true);
		markStart = null;
		map.setMarks(null, null);
		marksInfo.setText("None: choose Marks a straight, then click both ends of one.");
		startInfo.setText(" ");
		heightsInfo.setText(" ");
		profile.setHeights(null);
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
				String what = String.format(Locale.US, "Raceways and kerbs (OpenStreetMap's Overpass), within %s km of %.5f, %.5f", number(r / 1000), c[0], c[1]);
				if (isCancelled())
				{
					imp.logDownload(what, started, -1, (int) arrived[1] + 1, "stopped (another download or search started)");
					return;
				}
				try
				{
					String json = get();
					setRaceways(json, "downloaded");
					imp.logDownload(what, started, json.length(), (int) arrived[1] + 1, racewayInfo.getText() + "<br>" + fileInfo.getText());
				}
				catch (InterruptedException | ExecutionException e)
				{
					racewayInfo.setText(html("Can't download the raceways: " + cause(e), BAD));
					imp.logDownload(what, started, -1, (int) arrived[1] + 1, "failed: " + cause(e));
				}
				updateState();
			}
		});
		mine[0] = worker;
	}

	private void setRaceways(String json, String how)
	{
		try
		{
			// the layouts there, the one Find found first, then the longest
			imp.setRaceways(json, foundLayout);
			choosingLayout = true;
			layoutCombo.removeAllItems();
			for (Raceways.Layout l : imp.layouts)
				layoutCombo.addItem(l);
			layoutCombo.addItem(NO_LAYOUT);
			layoutCombo.setSelectedIndex(0);
			choosingLayout = false;
		}
		catch (IOException e)
		{
			racewayInfo.setText(html("Can't read the raceways: " + e.getMessage(), BAD));
		}
		kerbCheck.setText(imp.kerbs.isEmpty() ? KERB_TEXT + " (none mapped here)" : String.format(Locale.US, "%s (%d mapped)", KERB_TEXT, imp.kerbs.size()));
		chooseMainCircuit();
		if (!imp.mainWays.isEmpty() && centerField.getText().trim().isEmpty())
		{
			double[] mid = middle(imp.mainWays);
			setCenter(mid[0], mid[1], 14);
		}
		racewayInfo.setText(html(racewayInfo.getText().replaceAll("<[^>]+>", "") + " (" + how + ")", imp.mainWays.isEmpty() ? BAD : OK));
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
			// the layout's ways, else the raceways' main circuit, with the public roads
			// joining the raceways' ends when they're here
			imp.chooseMainCircuit(chosenLayout(), excludeField.getText());
		}
		catch (java.util.regex.PatternSyntaxException e)
		{
			racewayInfo.setText(html("Leave out isn't a regular expression: " + e.getDescription(), BAD));
			return;
		}
		List<double[][]> shown = new ArrayList<double[][]>();
		double length = 0;
		for (Raceways.Way w : imp.mainWays)
		{
			shown.add(new double[][] { w.lat, w.lon });
			double kx = RacewayFit.EARTH_RADIUS * Math.cos(Math.toRadians(w.lat[0])) * Math.PI / 180, ky = RacewayFit.EARTH_RADIUS * Math.PI / 180;
			for (int i = 1; i < w.lat.length; i++)
				length += Math.hypot((w.lon[i] - w.lon[i - 1]) * kx, (w.lat[i] - w.lat[i - 1]) * ky);
		}
		map.setRaceways(shown);
		if (imp.allWays.isEmpty())
			racewayInfo.setText("No raceways there: check the search center and radius");
		else if (imp.mainWays.isEmpty())
			racewayInfo.setText(imp.allWays.size() + " raceway ways, none joined into a circuit: check Leave out");
		else if (chosenLayout() != null && imp.layoutJoinedReport() != null)
			racewayInfo.setText(html(String.format(Locale.US, "Layout: %d ways, %.2f km: %s", imp.mainWays.size(), length / 1000, imp.layoutJoinedReport()), null));
		else if (chosenLayout() != null)
			racewayInfo.setText(String.format(Locale.US, "Layout: %d ways, %.2f km, as OpenStreetMap maps it", imp.mainWays.size(), length / 1000));
		else
			racewayInfo.setText(String.format(Locale.US, "Main circuit: %d of %d ways, %.2f km", imp.mainWays.size(), imp.allWays.size(), length / 1000));
		if (imp.bridged != null && !imp.bridged.bridges.isEmpty())
			racewayInfo.setText(html(racewayInfo.getText() + String.format(Locale.US, ", %.2f km of it on public roads%s", imp.bridged.length / 1000,
				imp.bridged.names.isEmpty() ? "" : " (" + String.join(", ", imp.bridged.names.subList(0, Math.min(3, imp.bridged.names.size()))) + ")"), null));
		buildLoop();
		// the raceways don't make a lap on their own: the roads that may join them
		if (imp.loop == null && !imp.roadsAsked && !imp.allWays.isEmpty() && chosenLayout() == null)
			downloadRoads();
		else if (!imp.mainWays.isEmpty() && !imp.crossingsAsked)
		    downloadCrossings();
		updateState();
	}

	/** the folders the editor's tracks are in, where a circuit's bridges and tunnels may be kept from an import before */
	private List<File>	tracksFolders	= new ArrayList<File>();

	/**
	 * Says where the tracks are: when the bridges and tunnels can't be downloaded, the
	 * ones an import of the same circuit before kept with its track are used.
	 *
	 * @param folders the folders the tracks' categories are in (EditorFrame.getTracksDirectories)
	 */
	public void setTracksFolders(List<File> folders)
	{
		tracksFolders = new ArrayList<File>(folders);
	}

	/** The crossings before (another place's, or another layout's) forgotten, and their download stopped. */
	private void forgetCrossings()
	{
		// (their download stopped: imp.crossingsForgotten)
		imp.forgetCrossings();
	}

	/**
	 * The ways the track crosses, for its bridges and tunnels, downloaded in the
	 * background: the elevations can be downloaded meanwhile (they wait for it at their
	 * end, where they are straightened across the bridges).
	 */
	private void downloadCrossings()
	{
		final String query = imp.crossingsQuery();
		if (query == null)
			return;
		final long started = System.currentTimeMillis();
		final java.util.Set<Long> ways = imp.circuitWays();
		final List<File> tracks = new ArrayList<File>(tracksFolders);
		SwingWorker<RacewayImport.Crossings, Void> w = new SwingWorker<RacewayImport.Crossings, Void>()
		{
			@Override
			protected RacewayImport.Crossings doInBackground() throws Exception
			{
				try
				{
					return RacewayImport.findCrossings(query);
				}
				catch (java.io.IOException e)
				{
					// the ones an import of this circuit before kept with its track, else none
					RacewayImport.Crossings kept = isCancelled() ? null : RacewayImport.keptCrossings(tracks, ways);
					if (kept == null)
						throw e;
					kept.failed = e.getMessage() == null ? e.toString() : e.getMessage();
					return kept;
				}
			}

			@Override
			protected void done()
			{
				if (crossingsWorker != this || isCancelled())
					return;
				crossingsWorker = null;
				String what = "Bridges and tunnels the track crosses (OpenStreetMap's Overpass)";
				try
				{
					RacewayImport.Crossings found = get();
					imp.setCrossings(found);
					if (found.keptWith != null)
					{
						imp.logDownload(what, started, -1, 0, "failed: " + found.failed);
						what = "Bridges and tunnels the track crosses, read from " + new File(new File(found.keptWith, utils.SourceFolder.NAME), CROSSINGS_SAVED);
					}
					imp.logDownload(what, found.keptWith != null ? System.currentTimeMillis() : started, found.length(), 0, (found.keptWith != null ? imp.crossingsKept + ": " : "")
						+ String.format(Locale.US, "%d crossing%s, from %d ways", found.found.size(), found.found.size() == 1 ? "" : "s", found.ways()));
				}
				catch (InterruptedException | ExecutionException e)
				{
					// not fatal: the heights aren't straightened across the bridges (their download says so)
					String detail = cause(e);
					imp.crossingsFailed(detail, briefly(detail));
					imp.logDownload(what, started, -1, 0, "failed: " + detail);
				}
				updateState();
			}
		};
		crossingsWorker = w;
		w.execute();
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
		final String query = imp.roadsQuery(excludeField.getText());
		if (query == null)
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
				return Raceways.overpass(query, null);
			}

			@Override
			protected void done()
			{
				clock.stop();
				if (worker == this)
					worker = null;
				if (isCancelled())
					return;
				String what = "Public roads between the raceways (OpenStreetMap's Overpass)";
				try
				{
					String json = get();
					imp.setRoads(json);
					chooseMainCircuit();
					if (imp.loop == null)
						fileInfo.setText(html(imp.bridged == null || imp.bridged.ends < 2 ? "The main circuit's ways don't join up into one loop: check Leave out."
							: String.format(Locale.US, "The raceways don't join up into one loop, even along the public roads (%d of %d loose ends joined): check Leave out.",
								imp.bridged.joined, imp.bridged.ends), BAD));
					imp.logDownload(what, started, json.length(), 0, (imp.roads.isEmpty() ? "no roads" : "roads found") + "<br>" + fileInfo.getText());
				}
				catch (InterruptedException | ExecutionException | IOException e)
				{
					fileInfo.setText(html("The raceways don't join up into one loop, and the roads between them can't be downloaded: " + cause(e), BAD));
					imp.logDownload(what, started, -1, 0, "failed: " + cause(e));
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
		imp.layouts = new ArrayList<Raceways.Layout>();
		foundLayout = 0;
		choosingLayout = true;
		layoutCombo.removeAllItems();
		layoutCombo.addItem(NO_LAYOUT);
		layoutCombo.setSelectedIndex(0);
		choosingLayout = false;
		// what the search is doing, how long it's taken, and which try it's on
		final String[] stage = { "Looking for places called " + name + " (OpenStreetMap's place search)" };
		final long searchStarted = System.currentTimeMillis();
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
				String what = "Place search for \"" + name + "\" (OpenStreetMap's place search, then its circuit layouts)";
				try
				{
					places = get();
				}
				catch (InterruptedException | ExecutionException e)
				{
					racewayInfo.setText(html("Can't search OpenStreetMap: " + cause(e), BAD));
					imp.logDownload(what, searchStarted, -1, attempt[0] + 1, "failed: " + cause(e));
					return;
				}
				imp.logDownload(what, searchStarted, -1, attempt[0] + 1, places.isEmpty() ? "nothing found"
					: String.format(Locale.US, "%d place%s, first %s", places.size(), places.size() == 1 ? "" : "s", places.get(0).name));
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

	/** how far each side of a change in OpenStreetMap's width it blends, m; 0 for a step (fixed width: none) */
	private double widthBlend()
	{
		if (!variableWidths)
			return 0;
		try
		{
			double v = Double.parseDouble(widthBlendField.getText().trim());
			return v >= 0 && v <= 200 ? v : RacewayLoop.WIDTH_BLEND;
		}
		catch (NumberFormatException e)
		{
			return RacewayLoop.WIDTH_BLEND;
		}
	}

	/** @return how far each side of a tight turn the barrier it brings in is blended, m; 0 for a step (tightBlendField) */
	public double tightTurnBlend()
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
		if (imp.loop != null && clickStraight.isSelected())
		{
			double[] p = imp.loop.xy(lat, lon);
			int i = imp.loop.nearest(p[0], p[1]);
			if (Math.hypot(imp.loop.x[i] - p[0], imp.loop.y[i] - p[1]) > START_REACH)
			{
				startInfo.setText(html(String.format(Locale.US, "That's more than %.0f m from the track: click on the track where the straight begins and ends.",
					START_REACH), WARN));
				return;
			}
			double[] at = imp.loop.latLon(imp.loop.x[i], imp.loop.y[i]);
			if (markStart == null)
			{
				markStart = at;
				buildLoopMarksShown();
				startInfo.setText(html("Now click where the straight ends.", null));
				updateState();
				return;
			}
			double[] first = imp.loop.xy(markStart[0], markStart[1]);
			if (Math.hypot(first[0] - imp.loop.x[i], first[1] - imp.loop.y[i]) < RacewayLoop.MIN_STRAIGHT)
			{
				startInfo.setText(html(String.format(Locale.US, "The ends are less than %s m apart: click where the straight ends, farther along.",
					number(RacewayLoop.MIN_STRAIGHT)), WARN));
				return;
			}
			imp.marks.add(new double[] { markStart[0], markStart[1], at[0], at[1] });
			markStart = null;
			buildLoop();
			return;
		}
		if (imp.loop != null && clickStart.isSelected())
		{
			if (imp.setStart(lat, lon))
				showLoop();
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
		boolean had = imp.loop != null;
		if (!imp.buildLoop(chosenLayout(), trackWidth(), straighten(), widthBlend(), spline(), roundCheck.isSelected()))
		{
			clickCenter.setSelected(true);
			map.setTrack(null);
			profile.setHeights(null);
			startInfo.setText(" ");
			fileInfo.setText(html(imp.mainWays.isEmpty() ? "No circuit yet: download the raceways." : "The main circuit's ways don't join up into one loop: check Leave out.",
				imp.mainWays.isEmpty() ? null : BAD));
			updateState();
			return;
		}
		// the circuit, near, and clicks set its start
		if (!had)
		{
			clickStart.setSelected(true);
			double[] mid = imp.loop.latLon(0, 0);
			map.setView(mid[0], mid[1], 15);
		}
		// the straights marked, exactly straight
		map.setMarks(imp.marksShown, markStart);
		marksInfo.setText(imp.marks.isEmpty() ? "None: choose Marks a straight, then click both ends of one."
			: String.format(Locale.US, "%d marked, %.0f m in all", imp.marks.size(), imp.marked));
		fillSources();
		// the finest terrain there
		double[] at = imp.loop.latLon(imp.loop.x[0], imp.loop.y[0]);
		if (source() != null)
			setSource(ElevationSource.best(at[0], at[1]));
		showLoop();
		updateState();
	}

	/** the track on the map, from its start, and what it is */
	private void showLoop()
	{
		if (imp.loop == null || imp.fit == null)
			return;
		double[][] c = imp.oriented();
		int n = c[0].length;
		double[][] line = new double[2][n];
		for (int i = 0; i < n; i++)
		{
			double[] ll = imp.fit.toLatLon(c[0][i], c[1][i]);
			line[0][i] = ll[0];
			line[1][i] = ll[1];
		}
		map.setTrack(line);
		profile.setHeights(c);
		int tagged = 0;
		for (boolean t : imp.loop.tagged)
			if (t)
				tagged++;
		String width = tagged == 0 ? String.format(Locale.US, "%s m wide (OpenStreetMap has no widths)", number(imp.loopWidth))
			: tagged == imp.loop.size() ? "as wide as OpenStreetMap says"
				: String.format(Locale.US, "as wide as OpenStreetMap says on %.0f%%, %s m elsewhere", 100.0 * tagged / imp.loop.size(), number(imp.loopWidth));
		if (imp.loop.fixedWidth() > 0)
		{
			int[] from = imp.loop.fixedWidthFrom();
			int points = imp.loop.size();
			String source = from[1] == 0 ? width
				: from[0] == 0 ? String.format(Locale.US, "its surface's outline on %.0f%%%s", 100.0 * from[1] / points,
					from[1] < points ? ", " + number(imp.loopWidth) + " m elsewhere" : "")
				: String.format(Locale.US, "OpenStreetMap's widths on %.0f%%, its surface's outline on %.0f%%%s", 100.0 * from[0] / points,
					100.0 * from[1] / points, from[0] + from[1] < points ? ", " + number(imp.loopWidth) + " m elsewhere" : "");
			width = String.format(Locale.US, "%s m wide all round, the width most of it has (%s)", number(imp.loop.fixedWidth()), source);
		}
		// and the edges where OpenStreetMap maps the surface's outline
		int outlined = imp.loop.outlined();
		if (outlined > 0)
			width += String.format(Locale.US, "; the edges are the outline of its surface on %.0f%%", 100.0 * outlined / imp.loop.size());
		String straight = imp.loop.straights == 0 ? "" : String.format(Locale.US, " %d straight%s made straight.", imp.loop.straights, imp.loop.straights == 1 ? "" : "s");
		tightInfo.setText(tightText());
		String name = circuitName();
		fileInfo.setText(html(String.format(Locale.US, "%s: %.2f km, %s.%s", name != null ? name : "The circuit", imp.loop.length() / 1000, width, straight), OK));
		String direction = imp.loop.directed ? "OpenStreetMap's one-way tags say which way round it goes"
			: "OpenStreetMap doesn't say which way round it goes, so it goes the way it's drawn";
		startInfo.setText(html((imp.startClicked ? "The start is where you clicked."
			: imp.startFromLayout ? "The start is the layout's " + kindName() + "." + (clickStart.isSelected() ? " Click the track to move it." : "")
			: imp.startFromTag ? "The start is the " + kindName() + " OpenStreetMap marks on the raceway." + (clickStart.isSelected() ? " Click the track to move it." : "")
			: "The start is a guess: the middle of the longest straight." + (clickStart.isSelected() ? " Click the track where the start line is."
				: " Choose Sets the start, then click the track where the start line is."))
			+ "<br>The arrow shows the way round. " + direction + ".", null));
	}

	/** @return what the dialog says about the tight places (tightFound), as HTML */
	private String tightText()
	{
		if (imp.loop == null || imp.tightFound == null)
			return " ";
		if (imp.tightFound.isEmpty())
			return html("None: OpenStreetMap's line is nowhere tighter than the road is wide.", OK);
		int count = imp.tightFound.size();
		String found = String.format(Locale.US, "OpenStreetMap's line turns tighter than the road is wide in %d place%s (%s): it's mapped badly there.",
			count, count == 1 ? "" : "s", imp.tightWhere());
		if (imp.tightMoved == 0)
			return html(found + "<br>The track's inside edge folds over there (the segments' sides cross): tick the box to round it.", BAD);
		return html(found + String.format(Locale.US, "<br>Rounded there: the line moved %s m at most%s.", number(Math.round(imp.tightMoved * 100) / 100.0),
			imp.tightLeft == 0 ? "" : String.format(Locale.US, "; %d place%s still tight", imp.tightLeft, imp.tightLeft == 1 ? " is" : "s are")), WARN);
	}

	/** @return a name for the imported track: the circuit's */
	public String getTrackName()
	{
		String name = imp.loop != null ? circuitName() : null;
		return name != null ? name : "OpenStreetMap track";
	}

	/** @return which line the start is at (startKind), as it's named to the user */
	private String kindName()
	{
		if (imp.startKind < 0 || imp.startKind >= Raceways.START_KINDS.length)
			return Raceways.START_KINDS[0];
		// where a circuit's start and finish are apart, the game's one line is its finish
		return Raceways.START_KINDS[imp.startKind] + (imp.startKind == 1 ? " (the game's start-finish line, where a lap ends and the next starts)" : "");
	}

	/**
	 * @return the circuit's name: its layout's (in English when it has one), else
	 *         the one most of its ways have; null for none
	 */
	private String circuitName()
	{
		return imp.circuitName(chosenLayout());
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

	/**
	 * the sources, and none: once the loop is found, only those that cover some of
	 * it (Copernicus covers the world, so there's always one); before that, all
	 */
	private void fillSources()
	{
		choosingSource = true;
		sourceCombo.removeAllItems();
		for (ElevationSource s : ElevationSource.ALL)
			if (imp.loop == null || imp.coversLoop(s))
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
			suggestHeightSpline(RacewayImport.heightSpline(s.resolution));
		}
		if (s != null && imp.fit != null && imp.data != null && !sourceCovers())
			heightsInfo.setText(html(s.name + " doesn't cover this track: choose another source.", BAD));
		else if (imp.heights == null)
			heightsInfo.setText(" ");
		updateState();
	}

	/** @return whether the chosen source covers the track (false before there's one) */
	private boolean sourceCovers()
	{
		return imp.coversStart(source());
	}

	private void downloadHeights()
	{
		if (imp.fit == null || imp.data == null || imp.data[2] == null)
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
		final ElevationSource source = source();
		if (source == null)
			return;
		// the heights along the loop's edges, checked across the track's bridges and
		// tunnels for the terrain under (or a deck over) them
		final RacewayImport.HeightsJob job = imp.heightsJob(source, spacing);
		// the crossings' download again when it failed (or never ran): the heights wait for it
		if (imp.crossingsJson == null && crossingsWorker == null && !imp.mainWays.isEmpty())
		{
			imp.crossingsFailed(null, null);
			downloadCrossings();
		}
		// the crossings' download, if it's still going: the heights wait for it at their end
		final SwingWorker<?, ?> crossingsBusy = crossingsWorker;
		final DownloadClock clock = new DownloadClock(text -> heightsInfo.setText(html(text, null)));
		final long started = System.currentTimeMillis();
		final String what = String.format(Locale.US, "Elevations along the edges (%s), every %s m", source.name, number(spacing));
		heightsInfo.setToolTipText(null);
		clock.start("Downloading from " + source.name + "...");
		start(new SwingWorker<EdgeHeights, int[]>()
		{
			@Override
			protected EdgeHeights doInBackground() throws Exception
			{
				EdgeHeights got = job.download((count, of) -> {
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
				{
					imp.logDownload(what, started, -1, 0, "stopped (another download started)");
					return;
				}
				try
				{
					EdgeHeights got = get();
					String text = String.format(Locale.US, "%,d heights downloaded in %d s", got.sampled, took);
					// before the heights are written or shown: across the bridges and tunnels
					RacewayImport.Bridged bridges = imp.setHeights(job, got);
					String across = bridges.text;
					if (imp.heights.missing > 0)
						text += String.format(Locale.US, ", %,d missing (filled from their neighbors)", imp.heights.missing);
					if (imp.heights.putRight > 0)
						text += String.format(Locale.US, ", %,d edge heights put right from the other edge and the middle", imp.heights.putRight);
					if (!imp.heightsSource.equals(source.name))
						text += " (from " + imp.heightsSource + ": finer data where " + source.name + " has only coarser)";
					text += ".<br>" + RacewayImport.heightRange(imp.heights.left, imp.heights.right);
					for (String problem : got.problems)
						text += "<br><span style='color:#854F0B'>" + escape(problem) + "</span>";
					if (across != null)
						text += "<br>" + across;
					if (imp.crossingsJson == null)
						text += "<br><span style='color:#854F0B'>" + (imp.crossingsFailed != null ? "The bridges and tunnels can't be downloaded from OpenStreetMap: " + escape(imp.crossingsFailed)
							: "The bridges and tunnels from OpenStreetMap hadn't arrived") + ", so the heights aren't straightened across them: download the elevations again.</span>";
					if (imp.crossingsKept != null)
						text += "<br><span style='color:#854F0B'>The bridges and tunnels can't be downloaded from OpenStreetMap: " + escape(imp.crossingsKept) + ".</span>";
					if (bridges.unknown > 0)
						text += String.format(Locale.US, "<br><span style='color:#854F0B'>%d crossing%s with the track had no bridge, tunnel or layer tags in OpenStreetMap: check the profile for dips there.</span>",
							bridges.unknown, bridges.unknown == 1 ? "" : "s");
					imp.bankingLevel = askBanking(imp.heights.resolution);
					// the heights' spline as close as the data the heights came from is fine
					if (!Double.isNaN(imp.heights.resolution))
						suggestHeightSpline(RacewayImport.heightSpline(imp.heights.resolution));
					if (imp.bankingLevel)
						text += "<br>Level across (no banking), at the center line's heights: the elevation data is " + number(imp.heights.resolution) + " m apart.";
					heightsInfo.setText(html(text, OK));
					imp.logDownload(what, started, -1, 0, text);
					// (why the bridges' download failed, each server's answer, when it did)
					heightsInfo.setToolTipText(imp.crossingsJson == null && imp.crossingsFailedDetail != null
						? html("Why the bridges and tunnels couldn't be downloaded: " + escape(imp.crossingsFailedDetail), null) : null);
					profile.setHeights(imp.oriented());
				}
				catch (InterruptedException | ExecutionException e)
				{
					heightsInfo.setText(html("Can't download the heights: " + cause(e), BAD));
					imp.logDownload(what, started, -1, 0, "failed: " + cause(e));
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
		RacewayImport.Banking banking = RacewayImport.banking(spacing);
		if (banking == RacewayImport.Banking.BANK)
			return false;
		String why = String.format(Locale.US, "The elevation data here has its samples %s m apart.%n"
			+ "Across a track %s m wide, the difference between its edges' heights is then mostly the%n"
			+ "terrain's slope over tens of meters, not the road's banking.", number(spacing), number(imp.loopWidth));
		if (banking == RacewayImport.Banking.LEVEL)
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
		boolean have = imp.data != null;
		racewaysButton.setEnabled(!busy);
		widthField.setEnabled(!busy);
		straightenField.setEnabled(!busy);
		widthBlendField.setEnabled(!busy);
		roundCheck.setEnabled(!busy);
		clickStart.setEnabled(imp.loop != null);
		clickStraight.setEnabled(imp.loop != null);
		clearMarksButton.setEnabled(!imp.marks.isEmpty() || markStart != null);
		boolean download = have && source() != null;
		sourceCombo.setEnabled(have);
		spacingField.setEnabled(download);
		heightsButton.setEnabled(download && imp.fit != null && sourceCovers() && !busy);
		heightsButton.setToolTipText(imp.fit == null ? "Download the raceways first: the heights are looked up where the track is"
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
		if (imp.data == null)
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
		if (imp.heights == null && source() != null)
		{
			int answer = JOptionPane.showConfirmDialog(this, "The elevations aren't downloaded: import the track flat?", getTitle(),
				JOptionPane.OK_CANCEL_OPTION);
			if (answer != JOptionPane.OK_OPTION)
				return;
		}
		try
		{
			// with its center line's spline, its outline's edges, the kerbs' ends and the heights
			result = imp.fit(options, kerbCheck.isSelected());
			importedSettings = imp.describe(options, chosenLayout(), excludeField.getText(), kerbCheck.isSelected(),
				(wantsBarriers() ? "barriers" : "no barriers") + ", " + (wantsPits() ? "the pits" : "no pits") + ", "
					+ (wantsBackgroundImage() ? "a background image" : "no background image") + ", "
					+ (wantsElevationMap() ? "an elevation map" : "no elevation map"), utils.EditorJar.editor(), result);
		}
		catch (RuntimeException e)
		{
			JOptionPane.showMessageDialog(this, "Can't import " + getTrackName() + ":\n" + e, getTitle(), JOptionPane.ERROR_MESSAGE);
			return;
		}
		dispose();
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
