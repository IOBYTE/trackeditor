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
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;

import utils.TumftmImporter;
import utils.geo.EdgeHeights;
import utils.geo.ElevationSource;
import utils.geo.KnownCircuits;
import utils.geo.RacewayFit;
import utils.geo.RacewayLoop;
import utils.geo.Raceways;

/**
 * Imports a TUM racetrack CSV, and places it on the earth: OpenStreetMap's map to
 * find the circuit, its raceway downloaded and the center line fitted to it (the
 * start's latitude, longitude and heading, the Georeference), and for a 2D file
 * (center line and widths) its edges' heights from a terrain service (USGS in the United
 * States). This does what TUMFTM's tools/tum_add_elevation.py did, and saves what
 * it downloads next to the file: name_osm.json and name_bounds_3d.csv, a 3D
 * track bounds file that imports again without downloading.
 */
public class TumImportDialog extends JDialog
{
	private static final long		serialVersionUID	= 1L;
	private static final Color		OK					= new Color(0x3B, 0x6D, 0x11);
	private static final Color		BAD					= new Color(0xA3, 0x2D, 0x2D);
	private static final Color		WARN				= new Color(0x85, 0x4F, 0x0B);
	private static final double		INSET				= 0.5;
	private static final String		FLAT				= "None (flat)";
	private static final String		FROM_FILE			= "From the file";

	private final JTextField		fileField			= new JTextField(22);
	private final JLabel			fileInfo			= new JLabel(" ");
	private final OsmMapPanel		map					= new OsmMapPanel();
	private final ProfilePanel		profile				= new ProfilePanel();

	private final JComboBox<String>	circuitCombo		= new JComboBox<String>();
	/** downloads the chosen circuit's file from the TUM racetrack database, and opens it */
	private final JButton			downloadButton		= new JButton("Download");
	/** the TUM racetrack database's files (GitHub): a circuit's center line and widths, its file name then .csv */
	public static String			tumDatabase			= "https://raw.githubusercontent.com/TUMFTM/racetrack-database/master/tracks/";
	private final JTextField		findField			= new JTextField(16);
	private final JButton			findButton			= new JButton("Find");
	private final JTextField		centerField			= new JTextField(16);
	private final JTextField		radiusField			= new JTextField("3", 3);
	private final JTextField		excludeField		= new JTextField(Raceways.DEFAULT_EXCLUDE, 16);
	private final JButton			racewaysButton		= new JButton("Download raceways");
	private final JButton			fitButton			= new JButton("Fit to raceway");
	private final JCheckBox			scaleCheck			= new JCheckBox("Allow scale", true);
	private final JLabel			racewayInfo			= new JLabel(" ");
	private final JLabel			fitInfo				= new JLabel(" ");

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
	private final JTextField		lineSmoothField		= new JTextField(4);
	private final JTextField		heightSmoothField	= new JTextField(4);
	private final JTextField		headingTolField		= new JTextField(4);
	private final JTextField		widthTolField		= new JTextField(4);

	private final JCheckBox			barriersCheck		= new JCheckBox("Then add barriers from OpenStreetMap", true);
	/** whether the barriers can be added: as File > Import shows them (EditorFrame.barriersShown) */
	private final boolean			barriersAllowed;
	private final JTextField		widthField			= new JTextField("12", 4);
	private final JTextField		straightenField		= new JTextField(number(RacewayLoop.STRAIGHTEN), 4);
	private final JCheckBox			reverseCheck		= new JCheckBox("Reverse");
	private final JLabel			startInfo			= new JLabel(" ");
	/** what a click on the map does (OpenStreetMap import): sets the start, or moves the search center */
	private final javax.swing.JRadioButton	clickStart	= new javax.swing.JRadioButton("Sets the start");
	private final javax.swing.JRadioButton	clickCenter	= new javax.swing.JRadioButton("Moves the search center", true);
	private final javax.swing.JRadioButton	clickStraight	= new javax.swing.JRadioButton("Marks a straight");
	private final JButton			clearMarksButton	= new JButton("Clear");
	private final JLabel			marksInfo			= new JLabel("None: choose Marks a straight, then click both ends of one.");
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

	private File					file;
	private File					directory;
	/** the file's center line, widths and heights, as TumftmImporter.read has them */
	private double[][]				data;
	/** where the file says it is (its Start comment), or null */
	private double[]				fileStart;
	private List<Raceways.Way>		allWays				= new ArrayList<Raceways.Way>();
	// CSR, experimental: the outline of the track's surface where OpenStreetMap maps it, for the edges
	private List<Raceways.Outline>	outlines			= new ArrayList<Raceways.Outline>();
	// whether the edges can come from the outline: CSR, with the experimental preference on
	private final boolean			outlinesAllowed;
	private List<Raceways.Way>		mainWays			= new ArrayList<Raceways.Way>();
	private RacewayFit				fit;
	private EdgeHeights				heights;
	/** the source the heights were downloaded from (ElevationSource.name) */
	private String					heightsSource;
	private SwingWorker<?, ?>		worker;

	private TumftmImporter.Result	result;
	/** what the track was imported from and how, to import it again (reimport) */
	private double[][]				importedData;
	private double[]				importedStart;
	private TumftmImporter.Options	importedOptions;

	/** importing OpenStreetMap's raceway itself: no file, the center line is the raceway's loop */
	private final boolean			osm;
	/** the raceway's loop (OpenStreetMap import): data is it from its first point, as drawn */
	private RacewayLoop				loop;
	/** the loop's point the track starts at */
	private int						loopStart;
	/** whether the start was clicked, not guessed */
	private boolean					startClicked;
	/** the width the loop was built with */
	private double					loopWidth;
	private static final String		TITLE_OSM			= "Import Track from OpenStreetMap";
	/** how near the loop a click must be to move the start there, m */
	private static final double		START_REACH			= 150;

	/**
	 * @return the elevation source the imported track's heights are from: the one
	 *         they were downloaded from here, or the one the file's header names (as
	 *         a file saved here after a download does); null when not known
	 */
	public String elevationSource()
	{
		if (heights != null && heightsSource != null)
			return heightsSource;
		if (file == null || result == null || !result.hasHeights)
			return null;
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
		catch (IOException | RuntimeException e)
		{
			// not known
		}
		return null;
	}

	/** @return whether to add the barriers from OpenStreetMap after the import (BarrierDialog) */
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
			project.setTumImportDialogX(getX());
			project.setTumImportDialogY(getY());
			project.setTumImportDialogWidth(getWidth());
			project.setTumImportDialogHeight(getHeight());
		}
		super.dispose();
	}

	public TumImportDialog(JFrame owner, File directory)
	{
		this(owner, directory, false);
	}

	/**
	 * @param osm import OpenStreetMap's raceway itself, with no file: the main
	 *            circuit's ways as the center line
	 */
	public TumImportDialog(JFrame owner, File directory, boolean osm)
	{
		super(owner, osm ? TITLE_OSM : "Import TUM Racetrack", true);
		this.osm = osm;
		this.directory = directory;
		barriersAllowed = !(owner instanceof EditorFrame) || ((EditorFrame) owner).barriersShown();
		outlinesAllowed = owner instanceof EditorFrame && ((EditorFrame) owner).getCsrExperimental();
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		addWindowListener(new WindowAdapter()
		{
			@Override
			public void windowClosed(WindowEvent e)
			{
				if (worker != null)
					worker.cancel(true);
				map.dispose();
			}
		});

		TumftmImporter.Options defaults = new TumftmImporter.Options();
		sampleField.setText(number(defaults.sampleSpacing));
		trackStepField.setText(number(defaults.trackStep));
		widthSmoothField.setText(number(defaults.widthSmoothing));
		lineSmoothField.setText(number(defaults.smoothing));
		heightSmoothField.setText(number(defaults.heightSmoothing));
		headingTolField.setText(number(defaults.headingTolerance));
		widthTolField.setText(number(defaults.widthTolerance));

		circuitCombo.addItem("Choose a TUM circuit...");
		for (int i = 0; i < KnownCircuits.count(); i++)
			circuitCombo.addItem(KnownCircuits.name(i));

		JPanel left = new JPanel(new BorderLayout(0, 6));
		JPanel fileRow = new JPanel(new BorderLayout(6, 0));
		fileRow.add(fileField, BorderLayout.CENTER);
		JButton browse = new JButton("Browse...");
		downloadButton.setToolTipText("Download the circuit chosen under Circuit from the TUM racetrack database (GitHub), save it, and open it");
		downloadButton.setEnabled(false);
		JPanel fileButtons = new JPanel(new java.awt.GridLayout(1, 2, 6, 0));
		fileButtons.add(browse);
		fileButtons.add(downloadButton);
		fileRow.add(fileButtons, BorderLayout.EAST);
		JPanel top = new JPanel(new BorderLayout(0, 2));
		if (!osm)
			top.add(fileRow, BorderLayout.NORTH);
		top.add(fileInfo, BorderLayout.SOUTH);
		left.add(top, BorderLayout.NORTH);
		map.setBorder(BorderFactory.createLineBorder(Color.GRAY));
		left.add(map, BorderLayout.CENTER);
		JPanel bottom = new JPanel(new BorderLayout(0, 2));
		JLabel hint = new JLabel(osm ? "Drag to pan, the wheel to zoom. A click sets the start, marks a straight or moves the search center: choose under Map click."
			: "Drag to pan, the wheel to zoom, click the circuit to search there.");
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
		content.add(right, BorderLayout.EAST);
		content.add(buttons, BorderLayout.SOUTH);
		setContentPane(content);
		getRootPane().setDefaultButton(importButton);

		browse.addActionListener(e -> browse());
		downloadButton.addActionListener(e -> downloadTrack());
		fileField.addActionListener(e -> open(new File(fileField.getText().trim())));
		circuitCombo.addActionListener(e -> {
			int i = circuitCombo.getSelectedIndex() - 1;
			if (i >= 0)
				setCenter(KnownCircuits.latitude(i), KnownCircuits.longitude(i), 14);
			updateState();
		});
		centerField.addActionListener(e -> {
			double[] c = center();
			if (c != null)
				setCenter(c[0], c[1], map.getZoom() < 12 ? 14 : map.getZoom());
		});
		map.setClickListener((lat, lon) -> clicked(lat, lon));
		widthField.addActionListener(e -> buildLoop());
		straightenField.addActionListener(e -> buildLoop());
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
		reverseCheck.addActionListener(e -> showLoop());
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
		if (osm)
		{
			scaleCheck.setSelected(false);
			fileInfo.setText(html("Find the circuit: choose it, give the search center or click it on the map, then Download raceways.", null));
		}
		racewaysButton.addActionListener(e -> downloadRaceways());
		findField.addActionListener(e -> find());
		findButton.addActionListener(e -> find());
		fitButton.addActionListener(e -> fit());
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
		java.awt.Rectangle last = project == null || project.getTumImportDialogWidth() <= 0 || project.getTumImportDialogHeight() <= 0 ? null
			: new java.awt.Rectangle(project.getTumImportDialogX(), project.getTumImportDialogY(),
				Math.max(project.getTumImportDialogWidth(), getWidth()), Math.max(project.getTumImportDialogHeight(), getHeight()));
		if (last != null && BarrierDialog.onScreen(last))
			setBounds(last);
		else
			setLocationRelativeTo(owner);
		// the file first: there's nothing to do without it
		if (!osm)
			javax.swing.SwingUtilities.invokeLater(() -> {
				if (data == null && isVisible())
					browse();
			});
	}

	/**
	 * @return the track imported again as it was, with segments that end at
	 *         breaks (m along the data's center line), or null when it can't be
	 */
	public TumftmImporter.Result reimport(double[] breaks)
	{
		if (importedData == null)
			return null;
		TumftmImporter.Options options = importedOptions;
		options.breaks = breaks;
		try
		{
			return TumftmImporter.importData(importedData, importedStart, options);
		}
		catch (RuntimeException e)
		{
			return null;
		}
		finally
		{
			options.breaks = null;
		}
	}

	/** @return the imported track, or null when cancelled */
	public TumftmImporter.Result getResult()
	{
		return result;
	}

	public File getFile()
	{
		return file;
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
		// the TUM racetrack database's circuits: not for OpenStreetMap's import, where
		// Find finds any circuit
		if (!osm)
			row(p, c, "Circuit", circuitCombo);
		row(p, c, "Search center", centerField);
		JPanel radius = flow(radiusField, new JLabel("km"), Box.createHorizontalStrut(8), racewaysButton);
		row(p, c, "Radius", radius);
		excludeField.setToolTipText("Raceways named like this (a regular expression) aren't the main circuit: pit lanes, short courses, karting");
		row(p, c, "Leave out", excludeField);
		row(p, c, null, racewayInfo);
		if (osm)
		{
			row(p, c, "Map click", flow(clickStart, clickStraight));
			row(p, c, null, clickCenter);
			row(p, c, "Width", flow(widthField, new JLabel("m where OpenStreetMap has none   "), reverseCheck));
			straightenField.setToolTipText(String.format(Locale.US, "Where the raceway keeps this near a line for %s m or more, it's made straight: "
				+ "OpenStreetMap's points are a little off a straight's line, which makes shallow curves one way then the other. 0 leaves it as it is.",
				number(RacewayLoop.MIN_STRAIGHT)));
			row(p, c, "Straighten", flow(straightenField, new JLabel(String.format(Locale.US, "m from a line over %s m (0 for none)", number(RacewayLoop.MIN_STRAIGHT)))));
			row(p, c, "Straights", flow(marksInfo, clearMarksButton));
			row(p, c, null, startInfo);
			return p;
		}
		row(p, c, null, flow(fitButton, scaleCheck));
		scaleCheck.setToolTipText("Let the fit stretch the center line a little, as well as turn and move it");
		row(p, c, null, fitInfo);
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
		lineSmoothField.setToolTipText("Smoothing of the center line (Gaussian sigma), m; 0 for none");
		heightSmoothField.setToolTipText("<html>Smoothing of the edges' heights along the track (Gaussian sigma), m: elevation data has bumps a road<br>"
			+ "doesn't, and its grade changes slowly. 0 for the line smoothing's. Downloaded heights only: a 3D file's are the line smoothing's</html>");
		headingTolField.setToolTipText("A segment's heading may differ from the data's by this much, rad");
		widthTolField.setToolTipText("A segment's half widths may differ from the data's by this much, m");
		row(p, c, "Sample spacing", flow(sampleField, new JLabel("m   Track step"), trackStepField, new JLabel("m")));
		row(p, c, "Width smoothing", flow(widthSmoothField, new JLabel("m   Line smoothing"), lineSmoothField, new JLabel("m")));
		row(p, c, "Height smoothing", flow(heightSmoothField, new JLabel("m")));
		row(p, c, "Tolerances", flow(headingTolField, new JLabel("rad   "), widthTolField, new JLabel("m width")));
		barriersCheck.setToolTipText("After the import, the walls, guard rails, tyre walls and fences OpenStreetMap has beside the track: "
			+ "the sides get their widths and barriers from them (with CSR's spline sides, following them). Needs the track fitted to the raceway.");
		// only for TORCS and CSR (experimental): Speed Dreams' track file can't keep
		// where the track is on the earth
		if (barriersAllowed)
			row(p, c, null, barriersCheck);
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

	private void browse()
	{
		JFileChooser fc = new JFileChooser();
		fc.setDialogTitle("Import track from the TUM racetrack database");
		fc.setFileHidingEnabled(false);
		if (directory != null)
			fc.setCurrentDirectory(directory);
		fc.setFileFilter(new FileNameExtensionFilter("TUM racetrack CSV: center line and widths, with banking_rad, 3D track bounds or a 3D track", "csv"));
		if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
			open(fc.getSelectedFile());
	}

	/**
	 * Downloads the chosen circuit's file from the TUM racetrack database, saves it
	 * where the user says (the TUM folder, with the database's name, to start), and
	 * opens it.
	 */
	private void downloadTrack()
	{
		int i = circuitCombo.getSelectedIndex() - 1;
		if (i < 0)
			return;
		final String name = KnownCircuits.file(i) + ".csv";
		JFileChooser fc = new JFileChooser();
		fc.setDialogTitle("Save " + KnownCircuits.name(i) + " from the TUM racetrack database");
		if (directory != null)
			fc.setCurrentDirectory(directory);
		fc.setSelectedFile(new File(directory != null ? directory : new File("."), name));
		fc.setFileFilter(new FileNameExtensionFilter("TUM racetrack CSV", "csv"));
		if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION)
			return;
		final File target = fc.getSelectedFile();
		if (target.exists() && JOptionPane.showConfirmDialog(this, target.getName() + " is there already: download it again over it?", getTitle(),
			JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION)
		{
			open(target);
			return;
		}
		final String url = tumDatabase + name;
		fileInfo.setText(html("Downloading " + name + " from the TUM racetrack database...", null));
		downloadButton.setEnabled(false);
		new SwingWorker<byte[], Void>()
		{
			@Override
			protected byte[] doInBackground() throws Exception
			{
				return utils.geo.Web.get(url);
			}

			@Override
			protected void done()
			{
				updateState();
				try
				{
					byte[] bytes = get();
					// a center line, not a web page
					String head = new String(bytes, 0, Math.min(bytes.length, 200), StandardCharsets.UTF_8);
					if (!head.trim().startsWith("#") && !head.matches("(?s)\\s*-?[0-9].*"))
						throw new IOException("that isn't a TUM track file");
					Files.write(target.toPath(), bytes);
					open(target);
				}
				catch (InterruptedException | ExecutionException | IOException e)
				{
					fileInfo.setText(html("Can't download " + name + ": " + cause(e) + "<br>From " + url, BAD));
				}
			}
		}.execute();
	}

	/** reads the file, and anything saved for it before */
	public void open(File f)
	{
		try
		{
			double[][] read = TumftmImporter.read(f);
			file = f;
			directory = f.getParentFile();
			data = read;
			fileStart = TumftmImporter.readStart(f);
		}
		catch (IOException e)
		{
			JOptionPane.showMessageDialog(this, "Can't read " + f.getName() + ":\n" + e.getMessage(), "Import TUM Track", JOptionPane.ERROR_MESSAGE);
			return;
		}
		fileField.setText(file.getPath());
		fit = null;
		heights = null;
		allWays.clear();
		outlines.clear();
		mainWays.clear();
		map.setRaceways(null);
		map.setTrack(null);
		fitInfo.setText(" ");
		heightsInfo.setText(" ");
		racewayInfo.setText(" ");

		int n = data[0].length;
		double length = 0;
		for (int i = 0; i < n; i++)
			length += Math.hypot(data[0][(i + 1) % n] - data[0][i], data[1][(i + 1) % n] - data[1][i]);
		String kind = data[4] != null ? "3D: the edges have heights" : data[2] != null ? "2D: center line and widths" : "2D: center line only";
		fileInfo.setText(String.format(Locale.US, "%s. %,d points, %.2f km", kind, n, length / 1000));

		if (data[4] != null)
		{
			choosingSource = true;
			sourceCombo.removeAllItems();
			sourceCombo.addItem(FROM_FILE);
			choosingSource = false;
			sourceChosen();
		}
		else
			fillSources();

		int known = KnownCircuits.forFile(file.getName());
		if (fileStart != null)
		{
			setCenter(fileStart[0], fileStart[1], 14);
			fitInfo.setText(html(String.format(Locale.US, "The file says the start is at %.7f, %.7f.", fileStart[0], fileStart[1]), null));
		}
		else if (known >= 0)
			circuitCombo.setSelectedIndex(known + 1);

		// raceways saved before
		File saved = osmFile();
		if (saved.isFile())
		{
			try
			{
				setRaceways(new String(Files.readAllBytes(saved.toPath()), StandardCharsets.UTF_8), "saved in " + saved.getName());
			}
			catch (IOException e)
			{
				racewayInfo.setText(html("Can't read " + saved.getName() + ": " + e.getMessage(), BAD));
			}
		}
		profile.setHeights(data, null);
		if (data[4] != null)
			heightsInfo.setText(html(heightRange(data[4], data[5]), null));
		updateState();
	}

	/** @return the raceways' file next to the TUM file, or null when there's no file (OpenStreetMap import) */
	private File osmFile()
	{
		if (file == null)
			return null;
		return new File(file.getParentFile(), baseName() + "_osm.json");
	}

	private String baseName()
	{
		return file.getName().replaceFirst("(?i)\\.csv$", "").replaceFirst("(?i)_bounds_3d$", "");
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

	/** forgets the raceways, the fit and the heights downloaded for them */
	private void clearLocation()
	{
		allWays = new ArrayList<Raceways.Way>();
		outlines = new ArrayList<Raceways.Outline>();
		mainWays = new ArrayList<Raceways.Way>();
		fit = null;
		heights = null;
		map.setRaceways(null);
		map.setTrack(null);
		racewayInfo.setText(" ");
		fitInfo.setText(" ");
		if (osm)
		{
			clickCenter.setSelected(true);
			marks.clear();
			markStart = null;
			map.setMarks(null, null);
			marksInfo.setText("None: choose Marks a straight, then click both ends of one.");
			loop = null;
			data = null;
			startInfo.setText(" ");
			profile.setHeights(new double[6][], null);
		}
		if (data != null && data[4] == null)
		{
			heightsInfo.setText(" ");
			profile.setHeights(data, null);
		}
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
			"Import TUM Track", JOptionPane.WARNING_MESSAGE);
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
		clock.addActionListener(e -> {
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
					String json = get();
					try
					{
						if (osmFile() != null)
							Files.write(osmFile().toPath(), json.getBytes(StandardCharsets.UTF_8));
					}
					catch (IOException e)
					{
						// not saved: it's downloaded again next time
					}
					setRaceways(json, "downloaded");
				}
				catch (InterruptedException | ExecutionException e)
				{
					racewayInfo.setText(html("Can't download the raceways: " + cause(e), BAD));
				}
				updateState();
			}
		});
	}

	private void setRaceways(String json, String how)
	{
		try
		{
			allWays = Raceways.parse(json);
			outlines = outlinesAllowed ? Raceways.parseOutlines(json) : new ArrayList<Raceways.Outline>();
		}
		catch (IOException e)
		{
			racewayInfo.setText(html("Can't read the raceways: " + e.getMessage(), BAD));
			allWays = new ArrayList<Raceways.Way>();
			outlines = new ArrayList<Raceways.Outline>();
		}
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
			for (int i = 0; i < w.lat.length; i++, n++)
			{
				lat += w.lat[i];
				lon += w.lon[i];
			}
		return new double[] { lat / n, lon / n };
	}

	private void chooseMainCircuit()
	{
		try
		{
			mainWays = Raceways.mainCircuit(allWays, excludeField.getText());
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
		else
			racewayInfo.setText(String.format(Locale.US, "Main circuit: %d of %d ways, %.2f km", mainWays.size(), allWays.size(), length / 1000));
		if (osm)
			buildLoop();
		updateState();
	}

	/** looks the track's name up with OpenStreetMap's place search, and goes there */
	private void find()
	{
		final String name = findField.getText().trim();
		if (name.isEmpty())
			return;
		findButton.setEnabled(false);
		racewayInfo.setText(html("Looking for " + name + "...", null));
		new SwingWorker<List<utils.geo.Places.Place>, Void>()
		{
			@Override
			protected List<utils.geo.Places.Place> doInBackground() throws Exception
			{
				return utils.geo.Places.search(name);
			}

			@Override
			protected void done()
			{
				findButton.setEnabled(true);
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
		}.execute();
	}

	/** the search there, and in an OpenStreetMap import, its raceways */
	private void goTo(utils.geo.Places.Place place)
	{
		circuitCombo.setSelectedIndex(0);
		racewayInfo.setText(html(place.name, null));
		setCenter(place.lat, place.lon, 15);
		if (osm)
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
		if (osm && loop != null && clickStraight.isSelected())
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
		if (osm && loop != null && clickStart.isSelected())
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

	/**
	 * The OpenStreetMap import's center line: the main circuit's ways chained
	 * into a loop, fitted to them (as near as the same) to place it.
	 */
	private void buildLoop()
	{
		double[] keep = loop != null ? new double[] { loop.x[loopStart], loop.y[loopStart] } : null;
		loopWidth = trackWidth();
		loopStraighten = straighten();
		loop = mainWays.isEmpty() ? null : RacewayLoop.build(mainWays, loopWidth, loopStraighten);
		if (loop != null)
			loop.setOutlines(outlines);
		heights = null;
		fit = null;
		if (loop == null)
		{
			clickCenter.setSelected(true);
			data = null;
			map.setTrack(null);
			profile.setHeights(new double[6][], null);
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
		if (keep != null && startClicked)
			loopStart = loop.nearest(keep[0], keep[1]);
		else
		{
			loopStart = loop.longestStraightMiddle();
			startClicked = false;
		}
		data = loop.data(0, false);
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

	/**
	 * @return the OpenStreetMap import's center line from the start, the way
	 *         round it goes, with the heights when they're downloaded
	 */
	private double[][] oriented()
	{
		boolean reverse = reverseCheck.isSelected();
		double[][] c = loop.data(loopStart, reverse);
		if (heights != null)
		{
			int n = loop.size();
			c[4] = new double[n];
			c[5] = new double[n];
			for (int k = 0; k < n; k++)
			{
				int i = reverse ? ((loopStart - k) % n + n) % n : (loopStart + k) % n;
				// the other way round, the left edge is the right
				c[4][k] = reverse ? heights.right[i] : heights.left[i];
				c[5][k] = reverse ? heights.left[i] : heights.right[i];
			}
		}
		return c;
	}

	/** the OpenStreetMap import's track on the map, from its start, and what it is */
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
		profile.setHeights(c, null);
		int tagged = 0;
		for (boolean t : loop.tagged)
			if (t)
				tagged++;
		String width = tagged == 0 ? String.format(Locale.US, "%s m wide (OpenStreetMap has no widths)", number(loopWidth))
			: tagged == loop.size() ? "as wide as OpenStreetMap says"
				: String.format(Locale.US, "as wide as OpenStreetMap says on %.0f%%, %s m elsewhere", 100.0 * tagged / loop.size(), number(loopWidth));
		// and the edges where OpenStreetMap maps the surface's outline
		int outlined = loop.outlined();
		if (outlined > 0)
			width += String.format(Locale.US, "; the edges are the outline of its surface on %.0f%%", 100.0 * outlined / loop.size());
		String straight = loop.straights == 0 ? "" : String.format(Locale.US, " %d straight%s made straight.", loop.straights, loop.straights == 1 ? "" : "s");
		fileInfo.setText(html(String.format(Locale.US, "%s: %.2f km, %s.%s", loop.name != null ? loop.name : "The circuit", loop.length() / 1000, width, straight), OK));
		String direction = loop.directed ? "OpenStreetMap's one-way tags say which way round it goes"
			: "OpenStreetMap doesn't say which way round it goes, so it goes the way it's drawn";
		startInfo.setText(html((startClicked ? "The start is where you clicked."
			: "The start is a guess: the middle of the longest straight." + (clickStart.isSelected() ? " Click the track where the start line is."
				: " Choose Sets the start, then click the track where the start line is."))
			+ "<br>The arrow shows the way round. " + direction + (reverseCheck.isSelected() ? ", reversed." : ". Tick Reverse if it's the other way."), null));
	}

	/** @return a name for the imported track: the circuit's, or the file's */
	public String getTrackName()
	{
		if (file != null)
			return file.getName().replaceFirst("(?i)\\.csv$", "");
		return loop != null && loop.name != null ? loop.name : "OpenStreetMap track";
	}

	private void fit()
	{
		if (data == null || mainWays.isEmpty())
			return;
		fit = RacewayFit.fit(data[0], data[1], mainWays, scaleCheck.isSelected());
		heights = null;
		if (fit == null)
			return;
		int n = data[0].length;
		double[][] line = new double[2][n];
		for (int i = 0; i < n; i++)
		{
			double[] ll = fit.toLatLon(data[0][i], data[1][i]);
			line[0][i] = ll[0];
			line[1][i] = ll[1];
		}
		if (!osm)
			map.setTrack(line);
		// poor: far off where the raceway is, or the raceway isn't near much of the track
		boolean good = fit.median <= 3 && fit.far < 0.3 * n;
		String text = Double.isInfinite(fit.mean) ? "The raceway is nowhere near the track."
			: String.format(Locale.US, "Within %.1f m of the raceway (median %.1f, 95%% %.1f, max %.1f m)%s.<br>Turned %.2f\u00b0, scale %.4f.",
				fit.mean, fit.median, fit.p95, fit.max, fit.far == 0 ? "" : String.format(Locale.US, ", where it's within %.0f m", RacewayFit.FAR),
				Math.toDegrees(fit.theta), fit.scale);
		if (Math.abs(fit.racewayLength - fit.lineLength) > 0.05 * fit.lineLength)
			text += String.format(Locale.US, "<br>The raceway is %.2f km, the track %.2f km: it may include other layouts (see Leave out).", fit.racewayLength / 1000,
				fit.lineLength / 1000);
		if (!good)
			text += "<br>A poor fit: the raceway may not be this circuit.";
		// where the track isn't the raceway: the file may have an older layout there
		double[] along = new double[n];
		for (int i = 1; i < n; i++)
			along[i] = along[i - 1] + Math.hypot(data[0][i] - data[0][i - 1], data[1][i] - data[1][i - 1]);
		List<double[]> stretches = fit.offStretches();
		boolean off = false, far = false;
		for (double[] s : stretches)
		{
			// a point or two a little off is noise
			if (s[2] < 4 && s[1] - s[0] < 3)
				continue;
			if (s[2] > RacewayFit.FAR)
			{
				// no raceway near: the raceways found don't have this part of the circuit
				far = true;
				text += String.format(Locale.US, "<br>At %.0f to %.0f m there's no raceway within %.0f m: OpenStreetMap may not have that part, "
					+ "or it was left out (see Leave out).", along[(int) s[0]], along[(int) s[1]], RacewayFit.FAR);
				continue;
			}
			off = true;
			String name = fit.nameNear((int) s[0], (int) s[1]);
			text += String.format(Locale.US, "<br>At %.0f to %.0f m%s the track is up to %.1f m from the raceway: the file may have an older layout there.",
				along[(int) s[0]], along[(int) s[1]], name == null ? "" : " (" + name + ")", s[2]);
		}
		if (off && data[4] == null)
			text += "<br>Heights there are taken across the raceway.";
		if (far && data[4] == null)
			text += "<br>Where there's no raceway near, heights are taken where the track is.";
		off |= far;
		fitInfo.setText(html(text, good ? (off ? WARN : OK) : BAD));
		if (data[4] == null)
		{
			// the finest terrain there
			double[] at = fit.toLatLon(data[0][0], data[1][0]);
			ElevationSource best = ElevationSource.best(at[0], at[1]);
			if (source() != null)
				setSource(best);
			heightsInfo.setText(" ");
		}
		if (!osm)
			profile.setHeights(data, null);
		updateState();
	}

	/** @return the chosen terrain source, or null for none (flat, or the file's heights) */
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
			spacingField.setText(number(s.spacing));
		if (s != null && fit != null && data != null && data[4] == null && !sourceCovers())
			heightsInfo.setText(html(s.name + " doesn't cover this track: choose another source.", BAD));
		else if (heights == null)
			heightsInfo.setText(" ");
		updateState();
	}

	/** @return whether the chosen source covers the fitted track (false before a fit) */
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
			JOptionPane.showMessageDialog(this, "Sample every needs a number of meters.", "Import TUM Track", JOptionPane.WARNING_MESSAGE);
			return;
		}
		final RacewayFit f = fit;
		final double[][] d = data;
		final ElevationSource source = source();
		if (source == null)
			return;
		heightsInfo.setText(html("Downloading from " + source.name + "...", null));
		start(new SwingWorker<EdgeHeights, int[]>()
		{
			@Override
			protected EdgeHeights doInBackground() throws Exception
			{
				return EdgeHeights.edges(d[0], d[1], d[2], d[3], f, INSET, spacing, source, (count, of) -> {
					publish(new int[] { count, of });
					return !isCancelled();
				});
			}

			@Override
			protected void process(List<int[]> chunks)
			{
				int[] last = chunks.get(chunks.size() - 1);
				heightsInfo.setText(html(String.format(Locale.US, "Downloading from %s... %,d of %,d", source.name, last[0], last[1]), null));
			}

			@Override
			protected void done()
			{
				if (worker == this)
					worker = null;
				if (isCancelled())
					return;
				try
				{
					heights = get();
					heightsSource = source.name;
					String text = String.format(Locale.US, "%,d heights downloaded", heights.sampled);
					if (heights.onRaceway > 0)
						text += String.format(Locale.US, " (%,d points across the raceway, where the track is off it)", heights.onRaceway);
					if (heights.missing > 0)
						text += String.format(Locale.US, ", %,d missing (filled from their neighbors)", heights.missing);
					text += ".<br>" + heightRange(heights.left, heights.right);
					if (file != null)
					{
						File bounds = new File(file.getParentFile(), baseName() + "_bounds_3d.csv");
						try
						{
							EdgeHeights.writeBounds(bounds, baseName(), d[0], d[1], d[2], d[3], heights.left, heights.right, f, INSET, source.credit);
							text += "<br>Saved as " + bounds.getName() + ", to import again without downloading.";
						}
						catch (IOException e)
						{
							text += "<br>Not saved: " + e.getMessage();
						}
					}
					heightsInfo.setText(html(text, OK));
					if (osm)
						profile.setHeights(oriented(), null);
					else
						profile.setHeights(d, heights);
				}
				catch (InterruptedException | ExecutionException e)
				{
					heightsInfo.setText(html("Can't download the heights: " + cause(e), BAD));
				}
				updateState();
			}
		});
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
		boolean busy = worker != null;
		boolean have = data != null;
		racewaysButton.setEnabled((have || osm) && !busy);
		downloadButton.setEnabled(!osm && circuitCombo.getSelectedIndex() > 0 && !busy);
		widthField.setEnabled(osm && !busy);
		straightenField.setEnabled(osm && !busy);
		reverseCheck.setEnabled(have && !busy);
		clickStart.setEnabled(loop != null);
		clickStraight.setEnabled(loop != null);
		clearMarksButton.setEnabled(!marks.isEmpty() || markStart != null);
		fitButton.setEnabled(have && !mainWays.isEmpty() && !busy);
		boolean twoD = have && data[4] == null;
		boolean download = twoD && source() != null;
		sourceCombo.setEnabled(twoD);
		spacingField.setEnabled(download);
		heightsButton.setEnabled(download && fit != null && data[2] != null && sourceCovers() && !busy);
		heightsButton.setToolTipText(fit == null ? "Fit the track to the raceway first: the heights are looked up where it is"
			: download && !sourceCovers() ? source().name + " doesn't cover this track" : null);
		importButton.setEnabled(have && !busy);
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
		TumftmImporter.Options options = new TumftmImporter.Options();
		try
		{
			options.sampleSpacing = option(sampleField, "Sample spacing", 0.1);
			options.trackStep = option(trackStepField, "Track step", 0.1);
			options.widthSmoothing = option(widthSmoothField, "Width smoothing", 0);
			options.smoothing = option(lineSmoothField, "Line smoothing", 0);
			options.heightSmoothing = option(heightSmoothField, "Height smoothing", 0);
			// heights the file has (a 3D track) are a road's already: the line smoothing's
			if (!osm && data[4] != null)
				options.heightSmoothing = 0;
			options.headingTolerance = option(headingTolField, "The heading tolerance", 0.0001);
			options.widthTolerance = option(widthTolField, "The width tolerance", 0.001);
		}
		catch (NumberFormatException e)
		{
			JOptionPane.showMessageDialog(this, e.getMessage() + ".", "Import TUM Track", JOptionPane.WARNING_MESSAGE);
			return;
		}
		double[][] c = osm ? oriented() : data.clone();
		if (!osm && data[4] == null && heights != null)
		{
			c[4] = heights.left;
			c[5] = heights.right;
		}
		else if (data[4] == null && heights == null && source() != null && data[2] != null)
		{
			int answer = JOptionPane.showConfirmDialog(this, "The elevations aren't downloaded: import the track flat?", getTitle(),
				JOptionPane.OK_CANCEL_OPTION);
			if (answer != JOptionPane.OK_OPTION)
				return;
		}
		double[] start = fit != null ? fit.start(c[0], c[1]) : fileStart;
		try
		{
			result = TumftmImporter.importData(c, start, options);
			importedData = c;
			importedStart = start;
			importedOptions = options;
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

		void setHeights(double[][] data, EdgeHeights heights)
		{
			double[] zl = heights != null ? heights.left : data[4], zr = heights != null ? heights.right : data[5];
			if (zl == null)
			{
				along = height = null;
				note = data[2] == null ? "The file has no widths: no heights to look up." : "The elevation profile shows here once downloaded.";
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
