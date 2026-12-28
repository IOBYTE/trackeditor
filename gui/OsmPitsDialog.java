package gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import utils.Properties;
import utils.circuit.Georeference;
import utils.geo.Imagery;
import utils.geo.OsmPits;

/**
 * File > Import > Pits from OpenStreetMap: what OpenStreetMap has for the pits
 * beside the track (OsmPits, from the downloads the track's import kept in its
 * source folder), shown in words and on the map, with the values the pits would
 * get, each from OpenStreetMap or a default, to change. It doesn't change the
 * track. Report shows what it found and the last Fit the Lane did, with Save
 * report, ending with every value the fit used as a command file's section
 * ([osm pits import]), so a command line can fit the pits again the same way.
 */
public final class OsmPitsDialog extends JDialog
{
	private static final long 		serialVersionUID = 1L;

	public static final String		TITLE	= "Pits from OpenStreetMap";
	/** the step, as its saved reports' names have it (utils.Reports) */
	public static final String		REPORT	= "OSM pits import";
	/** its command file's section (parameters), as its report ends with it */
	public static final String		SECTION	= "osm pits import";

	private final EditorFrame		editorFrame;
	private OsmPits.Proposal		proposal;

	private final JComboBox<String>	sideCombo		= new JComboBox<String>(new String[] { "right", "left" });
	private final JTextField		entryField		= new JTextField(7);
	private final JTextField		startField		= new JTextField(7);
	private final JTextField		endField		= new JTextField(7);
	private final JTextField		exitField		= new JTextField(7);
	private final JTextField		laneWidthField	= new JTextField(7);
	private final JTextField		pitsField		= new JTextField(7);
	private final JTextField		pitLengthField	= new JTextField(7);
	private final JTextField		speedField		= new JTextField(7);
	/** where each place along the lap is, in words */
	private final JLabel			entryWhere		= new JLabel(), startWhere = new JLabel(), endWhere = new JLabel(), exitWhere = new JLabel();
	/** where each value is from */
	private final JLabel			sideFrom		= new JLabel(), entryFrom = new JLabel(), startFrom = new JLabel(), endFrom = new JLabel(),
		exitFrom = new JLabel(), laneWidthFrom = new JLabel(), pitsFrom = new JLabel(), pitLengthFrom = new JLabel(), speedFrom = new JLabel();
	private final JTextArea			reportArea		= new JTextArea(14, 80);
	private final JLabel			status			= new JLabel();
	private final JCheckBox			showCheck		= new JCheckBox("Show on the map", true);
	private final JButton			fitButton		= new JButton("Fit the Lane");
	/** shows what was found and what the last Fit the Lane did (showReport) */
	private final JButton			reportButton	= new JButton("Report");
	/** why what OpenStreetMap has can't be used, or null when it can (find) */
	private String					unusable;
	/** what the last Fit the Lane did or why it couldn't, for the report; null before the first */
	private String					fitted;
	/** what Check found before the last Fit the Lane that changed the track, to compare with now; null for none */
	private transient utils.Reports.Found	checkedBeforeFit;
	/** every value the last Fit the Lane used, as a command file's section (parameters); null before the first */
	private String					fitParameters;
	/** the values as OpenStreetMap gave them (Reset puts them back), in the fields' order */
	private String[]				found;
	/** while the fields are filled in: not an edit */
	private boolean					filling;

	public OsmPitsDialog(EditorFrame editorFrame)
	{
		super(editorFrame, TITLE, ModalityType.MODELESS);
		this.editorFrame = editorFrame;
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);

		JPanel values = new JPanel(new GridBagLayout());
		values.setBorder(BorderFactory.createTitledBorder("The pits"));
		GridBagConstraints c = new GridBagConstraints();
		c.anchor = GridBagConstraints.WEST;
		c.insets = new Insets(2, 4, 2, 8);
		int row = 0;
		row = add(values, c, row, "Side", sideCombo, null, null, sideFrom,
			"The side of the track the pit lane is on: where most of it is, off the road.");
		row = add(values, c, row, "Entry", entryField, "m along the lap", entryWhere, entryFrom,
			"<html>Where the pit lane leaves the track, m from the start line along the lap: where its outline starts to split from the track<br>"
				+ "(its first node shared with the track's surface, else its first point on the road). Left out when it's detached<br>"
				+ "(too far from the track as OpenStreetMap has it), or the outline doesn't meet the track.</html>");
		row = add(values, c, row, "Pits start", startField, "m along the lap", startWhere, startFrom,
			"Where the pits themselves start: beside the pit buildings, else where the lane runs alongside the track at one distance.");
		row = add(values, c, row, "Pits end", endField, "m along the lap", endWhere, endFrom, "Where the pits themselves end.");
		row = add(values, c, row, "Exit", exitField, "m along the lap", exitWhere, exitFrom,
			"<html>Where the pit lane joins the track: where its outline finishes merging with the track (its last node shared with the track's surface,<br>"
				+ "else its last point on the road). Left out when it's detached (too far from the track as OpenStreetMap has it), or the outline doesn't meet the track.</html>");
		row = add(values, c, row, "Lane width", laneWidthField, "m", null, laneWidthFrom, "The pit lane's width: OpenStreetMap's width tag, else "
			+ size(OsmPits.LANE_WIDTH) + " m.");
		row = add(values, c, row, "Pits", pitsField, "", null, pitsFrom, "How many pits: as many as the pit buildings beside the pits hold, one a pit length long.");
		row = add(values, c, row, "Pit length", pitLengthField, "m", null, pitLengthFrom, "Each pit's length along the lane.");
		row = add(values, c, row, "Speed limit", speedField, "km/h", null, speedFrom, "The pit lane's speed limit: OpenStreetMap's maxspeed tag, if it has one.");

		reportArea.setEditable(false);
		reportArea.setLineWrap(true);
		reportArea.setWrapStyleWord(true);
		reportArea.setFont(UIManager.getFont("Label.font"));
		JScrollPane reportScroll = new JScrollPane(reportArea);
		reportScroll.setBorder(BorderFactory.createTitledBorder("What OpenStreetMap has"));

		JButton findButton = new JButton("Find again");
		findButton.setToolTipText("Looks again, for the track as it is now (after its segments change, say). What you typed is replaced.");
		findButton.addActionListener(e -> find());
		JButton resetButton = new JButton("Reset");
		resetButton.setToolTipText("Puts back the values OpenStreetMap gave (or their defaults).");
		resetButton.addActionListener(e -> fill(found));
		showCheck.setToolTipText("<html>Shows the pit lane OpenStreetMap has on the 2D view, in orange as wide as it is,<br>"
			+ "and where the entry, the pits' start and end, and the exit are.</html>");
		showCheck.addActionListener(e -> preview());
		fitButton.setToolTipText("<html>Fits the pit lane to OpenStreetMap's outline (with none, one made from the lane's line, the fast lane, and the pit buildings<br>"
			+ "or an area in front of the garages beside the pits): the pit side's border and side segment by segment from where the lane<br>"
			+ "leaves the track to where it joins it, the pit wall and guard rails from the features' download, the segments split where<br>"
			+ "the pit buildings start and end, and the pits' settings. The lane is the side the whole way. Undo puts the track back.<br>"
			+ "It needs borders whose width changes along a segment (CSR, experimental).</html>");
		fitButton.addActionListener(e -> fitLane());
		reportButton.setToolTipText("<html>What OpenStreetMap has for the pits, the values as they are here and where each is from, what the last<br>"
			+ "Fit the Lane did and what Check finds, with Save report to keep it in the track's " + utils.Reports.NAME + " folder</html>");
		reportButton.addActionListener(e -> showReport());
		JButton closeButton = new JButton("Close");
		closeButton.addActionListener(e -> dispose());
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		buttons.add(showCheck);
		buttons.add(findButton);
		buttons.add(resetButton);
		buttons.add(fitButton);
		buttons.add(reportButton);
		buttons.add(closeButton);

		JLabel note = new JLabel("<html>This shows what OpenStreetMap has for the pits and what they'd be. Only Fit the Lane changes the track.<br>"
			+ "Only a pit lane with an outline is used (or with the pit buildings beside it to make one from), and only its entry and exit that are<br>"
			+ "attached to the track as OpenStreetMap has them.</html>");
		JPanel top = new JPanel(new BorderLayout(0, 4));
		top.setBorder(BorderFactory.createEmptyBorder(6, 6, 0, 6));
		top.add(status, BorderLayout.NORTH);
		top.add(note, BorderLayout.SOUTH);

		JPanel middle = new JPanel(new BorderLayout(0, 6));
		middle.setBorder(BorderFactory.createEmptyBorder(6, 6, 0, 6));
		middle.add(values, BorderLayout.NORTH);
		middle.add(reportScroll, BorderLayout.CENTER);

		getContentPane().setLayout(new BorderLayout());
		getContentPane().add(top, BorderLayout.NORTH);
		getContentPane().add(middle, BorderLayout.CENTER);
		getContentPane().add(buttons, BorderLayout.SOUTH);

		DocumentListener changed = new DocumentListener()
		{
			public void insertUpdate(DocumentEvent e)
			{
				edited();
			}

			public void removeUpdate(DocumentEvent e)
			{
				edited();
			}

			public void changedUpdate(DocumentEvent e)
			{
				edited();
			}
		};
		for (JTextField f : fields())
			f.getDocument().addDocumentListener(changed);
		sideCombo.addActionListener(e -> edited());

		find();
		pack();
		setLocationRelativeTo(editorFrame);
	}

	/** @return why the track can't have its pits from OpenStreetMap, or null */
	public static String problem(EditorFrame editorFrame)
	{
		String problem = BackgroundImageDialog.problem(editorFrame);
		if (problem != null)
			return problem;
		if (!racewaysFile().isFile())
			return "The track's " + utils.SourceFolder.NAME + " folder has no " + OsmImportDialog.RACEWAYS_SAVED
				+ ": the pits are found in the raceways the track was imported from\n(File > Import > Track from OpenStreetMap keeps them there).";
		return null;
	}

	/** @return the raceways the track was imported from, kept in its source folder */
	private static File racewaysFile()
	{
		return utils.SourceFolder.file(Properties.getInstance().getPath(), OsmImportDialog.RACEWAYS_SAVED);
	}

	/** @return the features' download (buildings, walls), kept in the track's source folder */
	private static File featuresFile()
	{
		return utils.SourceFolder.file(Properties.getInstance().getPath(), OsmFeaturesDialog.SAVED);
	}

	/** a row: its name, field, unit, where it is (for a place along the lap) and where its value is from */
	private int add(JPanel panel, GridBagConstraints c, int row, String name, java.awt.Component field, String unit, JLabel where, JLabel from, String tip)
	{
		c.gridy = row;
		c.gridx = 0;
		JLabel label = new JLabel(name);
		label.setToolTipText(tip);
		panel.add(label, c);
		c.gridx = 1;
		JPanel box = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		box.add(field);
		if (unit != null && !unit.isEmpty())
			box.add(new JLabel(unit));
		((javax.swing.JComponent) field).setToolTipText(tip);
		panel.add(box, c);
		c.gridx = 2;
		panel.add(where != null ? where : new JLabel(), c);
		c.gridx = 3;
		from.setForeground(Color.GRAY);
		panel.add(from, c);
		return row + 1;
	}

	private JTextField[] fields()
	{
		return new JTextField[] { entryField, startField, endField, exitField, laneWidthField, pitsField, pitLengthField, speedField };
	}

	private JLabel[] froms()
	{
		return new JLabel[] { entryFrom, startFrom, endFrom, exitFrom, laneWidthFrom, pitsFrom, pitLengthFrom, speedFrom };
	}

	/** Looks for the pits in the downloads, for the track as it is, and fills the fields in from what's found. */
	private void find()
	{
		proposal = null;
		usable = false;
		unusable = null;
		File raceways = racewaysFile(), features = featuresFile();
		try
		{
			Georeference geo = editorFrame.getTrackData().getGeoreference();
			Imagery.Frame frame = new Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
			editorFrame.getTrackData().calculateSegmentValues(editorFrame);
			proposal = OsmPits.propose(editorFrame, frame, new String(Files.readAllBytes(raceways.toPath()), "UTF-8"),
				features.isFile() ? new String(Files.readAllBytes(features.toPath()), "UTF-8") : null);
		}
		catch (Exception e)
		{
			e.printStackTrace();
			status.setText("The pits couldn't be looked for: " + e);
			reportArea.setText("");
			enableValues(false);
			preview();
			return;
		}
		SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
		status.setText("From the raceways downloaded " + date.format(new Date(raceways.lastModified())) + (features.isFile()
			? " and the features downloaded " + date.format(new Date(features.lastModified())) : " (no features' download: no buildings or pit wall looked for)")
			+ ", in the track's " + utils.SourceFolder.NAME + " folder.");
		reportArea.setText(proposal.report());
		reportArea.setCaretPosition(0);
		OsmPits.Proposal p = proposal;
		// only with enough to go on: a lane beside the track with an outline, and an
		// entry or exit attached to the track as OpenStreetMap has them (none made up)
		// (the entry where the outline starts to split from the track, the exit where it finishes merging with it)
		boolean entryAttached = p.entryAttached && !p.entryMadeUp, exitAttached = p.exitAttached && !p.exitMadeUp;
		boolean entryOk = entryAttached && p.entryFromOutline, exitOk = exitAttached && p.exitFromOutline;
		String why = p.side == null ? "OpenStreetMap has no pit lane beside the track."
			: !p.pitsAttached ? "The pit lane beside the pits is detached from the track as OpenStreetMap has it: the games have pits only on the track's side."
			: p.outline == null ? "OpenStreetMap has no outline for the pit lane: no area tagged as the pit lane, and no road's surface (area:highway=raceway) "
				+ "around it that isn't the track's too. Nor is there enough to make one from: an area in front of the garages, or the pit buildings, beside "
				+ "the pits. Without one, there isn't enough to go on."
			: !entryOk && !exitOk ? "Neither the pit lane's entry nor its exit can be used: its entry " + whyNot(entryAttached, "before") + ", and its exit "
				+ whyNot(exitAttached, "after") + "."
			: null;
		usable = why == null;
		unusable = why;
		if (!usable)
		{
			found = new String[fields().length];
			fill(found);
			sideFrom.setText(p.side == null ? "no pit lane beside the track" : "can't be used: see below");
			enableValues(false);
			preview();
			tell(why + "\n\nSee the dialog's report for what OpenStreetMap has.", javax.swing.JOptionPane.WARNING_MESSAGE);
			return;
		}
		enableValues(true);
		entryField.setEnabled(entryOk);
		exitField.setEnabled(exitOk);
		found = new String[] { entryOk ? along(p.entry) : "", along(p.pitsStart()), along(p.pitsEnd()), exitOk ? along(p.exit) : "", size(p.laneWidth),
			p.pits > 0 ? Integer.toString(p.pits) : "", size(OsmPits.PIT_LENGTH), size(p.speedLimit) };
		if (!entryOk || !exitOk)
			tell("The pit lane's " + (entryOk ? "exit " + whyNot(exitAttached, "after") : "entry " + whyNot(entryAttached, "before")) + ", so it's left out: only its "
				+ (entryOk ? "entry" : "exit") + " is used.\n\nSee the dialog's report for what OpenStreetMap has.", javax.swing.JOptionPane.INFORMATION_MESSAGE);
		filling = true;
		sideCombo.setSelectedItem(p.side);
		filling = false;
		fill(found);
	}

	/** whether the values can be used: a lane with an outline and an attached entry or exit */
	private boolean	usable;

	/** @return why an entry or exit can't be used: it's detached, or the outline doesn't meet the track there ("before" or "after" the pits) */
	private static String whyNot(boolean attached, String where)
	{
		return attached ? "isn't known well enough (the outline doesn't meet the track " + where + " the pits)"
			: "is detached from the track as OpenStreetMap has it";
	}

	/** says something in a popup, once the dialog is showing */
	private void tell(String message, int type)
	{
		javax.swing.SwingUtilities.invokeLater(() -> javax.swing.JOptionPane.showMessageDialog(isShowing() ? this : editorFrame, message, TITLE, type));
	}

	private void enableValues(boolean on)
	{
		sideCombo.setEnabled(on);
		for (JTextField f : fields())
			f.setEnabled(on);
		fitButton.setEnabled(on && proposal != null && proposal.outline != null && editorFrame.getVariableBorderWidth());
	}

	/**
	 * Fits the pit lane to OpenStreetMap's outline (PitLaneFit), as one undo step,
	 * then looks again for the track as it is now.
	 */
	private void fitLane()
	{
		OsmPits.Proposal p = proposal;
		if (p == null || !usable)
			return;
		int answer = javax.swing.JOptionPane.showConfirmDialog(this, "<html>This fits the pit lane to " + (p.outlineMade ? "an outline made from " + p.outlineMadeFrom
			+ ",<br>OpenStreetMap having none" : "OpenStreetMap's outline") + ": it changes the pit side's<br>"
			+ "border and side from the lane's entry to its exit, splits the segments where the pit buildings start and end,<br>"
			+ "and sets the pits (how many and the speed limit as typed here). Undo puts the track back.</html>", TITLE, javax.swing.JOptionPane.OK_CANCEL_OPTION);
		if (answer != javax.swing.JOptionPane.OK_OPTION)
			return;
		// what's typed for how many pits and the speed limit, else OpenStreetMap's
		p.pits = pitsToUse(p);
		p.speedLimit = speedToUse(p);
		// every value it uses, for the report, as the dialog has them before the fit
		fitParameters = parameters(p.pits, p.speedLimit, true);
		String barriers = null;
		File features = featuresFile();
		// what Check finds before the fit, for the report
		utils.Reports.Found before = checked();
		boolean wasModified = editorFrame.documentIsModified;
		utils.undo.UndoPitGeneration undo = new utils.undo.UndoPitGeneration(editorFrame, editorFrame::redrawCircuit);
		gui.PitLaneFit.Result r;
		try
		{
			if (features.isFile())
				barriers = new String(Files.readAllBytes(features.toPath()), "UTF-8");
			Georeference geo = editorFrame.getTrackData().getGeoreference();
			Imagery.Frame frame = new Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
			r = gui.PitLaneFit.fit(editorFrame, p, frame, barriers);
		}
		catch (Exception e)
		{
			e.printStackTrace();
			r = new gui.PitLaneFit.Result();
			r.problem = "The pit lane couldn't be fitted: " + e;
		}
		if (r.problem != null)
		{
			// the track as it was (a split may have been made): no undo step, and not modified if it wasn't
			undo.undo();
			editorFrame.documentIsModified = wasModified;
			refreshView();
			fitted = "Fit the Lane didn't change the track: " + r.problem;
			checkedBeforeFit = null;
			tell(r.problem, javax.swing.JOptionPane.WARNING_MESSAGE);
			return;
		}
		undo.captureAfter();
		utils.undo.Undo.add(undo);
		editorFrame.documentIsModified = true;
		refreshView();
		fitted = r.report() + (barriers == null ? "\nThere's no features' download, so no pit wall or guard rails were looked for.\n" : "");
		checkedBeforeFit = before;
		// what OpenStreetMap has beside the track as it is now
		find();
		tell(fitted + "\nCheck says whether anything else needs fixing.", javax.swing.JOptionPane.INFORMATION_MESSAGE);
	}

	/**
	 * What Check finds on the track as it is now, with the wait cursor while it looks.
	 *
	 * @return its messages and where they are (utils.Reports.found)
	 */
	private utils.Reports.Found checked()
	{
		setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
		try
		{
			return utils.Reports.found(editorFrame);
		}
		finally
		{
			setCursor(null);
		}
	}

	/**
	 * How many pits Fit the Lane makes: as many as typed, else as OpenStreetMap has.
	 *
	 * @param p what OpenStreetMap has
	 * @return how many; 0 for none known
	 */
	private int pitsToUse(OsmPits.Proposal p)
	{
		try
		{
			int count = Integer.parseInt(pitsField.getText().trim());
			if (count > 0)
				return count;
		}
		catch (NumberFormatException e)
		{
			// as OpenStreetMap has it
		}
		return p != null ? p.pits : 0;
	}

	/**
	 * The pit lane's speed limit Fit the Lane sets: as typed, else as OpenStreetMap
	 * has it.
	 *
	 * @param p what OpenStreetMap has
	 * @return km/h; NaN for none
	 */
	private double speedToUse(OsmPits.Proposal p)
	{
		try
		{
			return Double.parseDouble(speedField.getText().trim());
		}
		catch (NumberFormatException e)
		{
			return p != null ? p.speedLimit : Double.NaN;
		}
	}

	/**
	 * Every value Fit the Lane uses, as a command file's section ("[osm pits import]",
	 * CommandSection): the downloads it fits to, from the track's source folder (the
	 * raceways; the barriers, the features' download, when there is one), how many
	 * pits and the speed limit, each with where it's from in a comment. The rest
	 * (the side, the entry, the pits' start and end, the exit, the lane's width, the
	 * pit length) Fit the Lane takes from OpenStreetMap itself, not from the dialog:
	 * they're in comments, as the dialog shows them. A control this leaves out is
	 * named in a comment at the end, so it's not missed.
	 *
	 * @param pits how many pits, 0 for none known
	 * @param speed the speed limit, km/h, NaN for none
	 * @param used whether Fit the Lane used them (else it would)
	 * @return the section, a line each
	 */
	private String parameters(int pits, double speed, boolean used)
	{
		CommandSection section = new CommandSection(this, SECTION);
		section.comment(used ? "the values the last Fit the Lane used: a command line fits the pits again with them"
			: "the values Fit the Lane would use (it hasn't been run since the dialog opened): a command line fits the pits with them");
		File raceways = racewaysFile(), features = featuresFile();
		section.line("raceways", utils.SourceFolder.NAME + "/" + OsmImportDialog.RACEWAYS_SAVED);
		section.comment("in the track's folder: the pit lane, its outline and the pit buildings" + downloaded(raceways));
		if (features.isFile())
		{
			section.line("barriers", utils.SourceFolder.NAME + "/" + OsmFeaturesDialog.SAVED);
			section.comment("in the track's folder: the pit wall and guard rails" + downloaded(features));
		}
		else
			section.comment("barriers: none (no features' download), so no pit wall or guard rails are looked for");
		section.control("pits", pitsField, pits > 0 ? Integer.toString(pits) : "");
		section.comment("how many" + from(pitsFrom, pits <= 0 ? "none known" : ""));
		section.control("speed limit", speedField, size(speed));
		section.comment("km/h, empty for none" + from(speedFrom, ""));
		section.comment("the rest Fit the Lane takes from OpenStreetMap itself, as the dialog shows it:");
		section.comment(values(pitsField, speedField).replaceFirst("^The pits as they are here:\\R", "").replaceAll("(?m)^[ \\t]+", "").trim());
		section.hidden(sideCombo, entryField, startField, endField, exitField, laneWidthField, pitLengthField);
		// (not settings: what OpenStreetMap has, in words, and whether it's shown on the map)
		section.covered("reportArea", "showCheck");
		return section.finish();
	}

	/** @return ", downloaded" and the file's date, as the dialog says it; ": not there" for none */
	private static String downloaded(File file)
	{
		return file.isFile() ? ", downloaded " + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(file.lastModified())) : ": not there";
	}

	/** @return ": " and where a value is from, as the dialog says it (else otherwise); empty for neither */
	private static String from(JLabel from, String otherwise)
	{
		String text = from.getText().trim();
		return !text.isEmpty() ? ": " + text : !otherwise.isEmpty() ? ": " + otherwise : "";
	}

	/**
	 * Shows the report, with Save report next to OK (ReportDialog): where the pits
	 * were looked for, the values as they are here, what the last Fit the Lane did
	 * and how many messages Check finds now. The report kept in the track's reports
	 * folder (utils.Reports) adds Check's messages, what the fit changed in them,
	 * what OpenStreetMap has (OsmPits.Proposal.report), and every value the last fit
	 * used as a command file's section (parameters; before the first, the values it
	 * would use).
	 */
	private void showReport()
	{
		utils.Reports.Found now = checked();
		utils.Reports.Changes changed = checkedBeforeFit != null ? utils.Reports.changes(checkedBeforeFit, now) : null;
		String shown = status.getText() + "\n\n" + values() + "\n" + (fitted != null ? fitted.trim() : "Fit the Lane hasn't been run since the dialog opened.")
			+ "\n\nCheck: " + now.messages.size() + (now.messages.size() == 1 ? " message" : " messages")
			+ (changed != null ? String.format(Locale.US, ", %s new since the fit, %s gone", changed.brought.isEmpty() ? "none" : changed.brought.size() + "",
				changed.gone.isEmpty() ? "none" : changed.gone.size() + "") : "")
			+ " (Save report lists them).";
		String found = proposal != null ? proposal.report() : "Nothing: the pits couldn't be looked for.";
		String parameters = fitParameters != null ? fitParameters : parameters(pitsToUse(proposal), speedToUse(proposal), false);
		String text = shown + "\n\nCheck: " + utils.Reports.check(now.messages) + (changed != null ? changed.lines("the fit") : "")
			+ "\nWhat OpenStreetMap has\n" + found.replaceAll("(?m)^", "  ") + "\n"
			+ "\nTo run it again (a command file's section)\n\n" + parameters;
		boolean warn = !usable || fitted != null && fitted.startsWith("Fit the Lane didn't");
		ReportDialog.show(this, TITLE, shown, warn ? javax.swing.JOptionPane.WARNING_MESSAGE : javax.swing.JOptionPane.INFORMATION_MESSAGE,
			Properties.getInstance().getPath(), REPORT, reportName(), () -> text);
	}

	/**
	 * The pits' values as the dialog has them, for the report: each with where it
	 * is along the lap and where it's from, as the dialog shows them; or why what
	 * OpenStreetMap has can't be used.
	 *
	 * @param leftOut fields whose values aren't wanted
	 * @return the lines, each ending with a line break
	 */
	private String values(JTextField... leftOut)
	{
		if (proposal == null)
			return "The pits couldn't be looked for.\n";
		if (!usable)
			return "The pits can't be had from OpenStreetMap: " + unusable + "\n";
		StringBuilder b = new StringBuilder("The pits as they are here:\n");
		b.append("  Side: ").append(sideCombo.getSelectedItem()).append(" (").append(sideFrom.getText()).append(")\n");
		String[] names = { "Entry", "Pits start", "Pits end", "Exit", "Lane width", "Pits", "Pit length", "Speed limit" };
		String[] units = { " m along the lap", " m along the lap", " m along the lap", " m along the lap", " m", "", " m", " km/h" };
		JLabel[] wheres = { entryWhere, startWhere, endWhere, exitWhere, null, null, null, null };
		JTextField[] fields = fields();
		JLabel[] froms = froms();
		for (int i = 0; i < fields.length; i++)
		{
			if (java.util.Arrays.asList(leftOut).contains(fields[i]))
				continue;
			String value = fields[i].getText().trim();
			b.append("  ").append(names[i]).append(": ").append(value.isEmpty() ? "none" : value + units[i]);
			if (wheres[i] != null && !wheres[i].getText().isEmpty())
				b.append(", ").append(wheres[i].getText());
			b.append(" (").append(froms[i].getText()).append(")\n");
		}
		return b.toString();
	}

	/**
	 * The track's name, for its report.
	 *
	 * @return the header's, else its folder's
	 */
	private String reportName()
	{
		String name = editorFrame.getTrackData().getHeader().getName();
		String path = Properties.getInstance().getPath();
		if (name == null || name.trim().isEmpty())
			name = path != null ? new File(path).getName() : "track";
		return name;
	}

	private void refreshView()
	{
		editorFrame.getCircuitView().redrawCircuit();
		editorFrame.getCircuitView().invalidate();
		editorFrame.getCircuitView().repaint();
	}

	/** puts values in the fields, and says where each is from */
	private void fill(String[] values)
	{
		if (values == null)
			return;
		filling = true;
		JTextField[] fields = fields();
		for (int i = 0; i < fields.length; i++)
			fields[i].setText(values[i] == null ? "" : values[i]);
		if (proposal != null && proposal.side != null)
			sideCombo.setSelectedItem(proposal.side);
		filling = false;
		edited();
	}

	/** after a value changes: says where each is from, checks it, and shows them on the map */
	private void edited()
	{
		OsmPits.Proposal p = proposal;
		if (filling || p == null)
			return;
		JTextField[] fields = fields();
		JLabel[] froms = froms();
		String[] origins = usable ? origins(p) : new String[fields.length];
		for (int i = 0; i < fields.length; i++)
		{
			boolean same = found != null && fields[i].getText().trim().equals(found[i] == null ? "" : found[i]);
			boolean attached = fields[i] == exitField ? p.exitAttached && !p.exitMadeUp : p.entryAttached && !p.entryMadeUp;
			froms[i].setText(!usable ? "" : !fields[i].isEnabled() ? (attached ? "the outline doesn't meet the track: left out"
				: "detached as OpenStreetMap has it: left out") : same ? origins[i] : "typed in");
			// a number, or empty where that's allowed (pits, speed limit, a detached end)
			boolean emptyOk = fields[i] == pitsField || fields[i] == speedField || !fields[i].isEnabled();
			String text = fields[i].getText().trim();
			boolean ok = !usable || (text.isEmpty() ? emptyOk : !Double.isNaN(number(text)) && (fields[i] == entryField || fields[i] == startField
				|| fields[i] == endField || fields[i] == exitField || number(text) > 0));
			fields[i].setBackground(ok ? UIManager.getColor("TextField.background") : new Color(0xFF, 0xD0, 0xD0));
		}
		sideFrom.setText(!usable ? sideFrom.getText() : p.side.equals(sideCombo.getSelectedItem()) ? "OpenStreetMap: where most of the lane is" : "typed in");
		JLabel[] wheres = { entryWhere, startWhere, endWhere, exitWhere };
		JTextField[] places = { entryField, startField, endField, exitField };
		for (int i = 0; i < places.length; i++)
		{
			double a = number(places[i].getText());
			wheres[i].setText(!usable || Double.isNaN(a) ? "" : p.where(a));
		}
		preview();
	}

	/** @return where each value is from, as OpenStreetMap gave it, in the fields' order */
	private static String[] origins(OsmPits.Proposal p)
	{
		String entry = p.entryFromOutline && p.outlineMade ? "OpenStreetMap: where the lane leaves the track" + (p.entryNode != 0 ? " (node " + p.entryNode + ")" : "")
			: p.entryFromOutline ? "OpenStreetMap: where the outline starts to split" + (p.entryNode != 0 ? " (node " + p.entryNode + ")" : "")
			: p.entryMadeUp ? "made up: a ramp to where the lane is attached"
			: p.entryBranch != null ? "OpenStreetMap: " + p.entryBranch + (p.entryNode != 0 ? ", node " + p.entryNode : "") + " (the lane's own is detached)"
			: p.entryNode != 0 ? "OpenStreetMap: node " + p.entryNode + ", shared with the track" : "OpenStreetMap: the lane's first point";
		String exit = p.exitFromOutline && p.outlineMade ? "OpenStreetMap: where the lane joins the track" + (p.exitNode != 0 ? " (node " + p.exitNode + ")" : "")
			: p.exitFromOutline ? "OpenStreetMap: where the outline finishes merging" + (p.exitNode != 0 ? " (node " + p.exitNode + ")" : "")
			: p.exitMadeUp ? "made up: a ramp from where the lane is attached"
			: p.exitNode != 0 ? "OpenStreetMap: node " + p.exitNode + ", shared with the track" : "OpenStreetMap: the lane's last point";
		boolean buildings = !Double.isNaN(p.buildingsStart);
		String place = buildings ? "OpenStreetMap: the pit buildings" : "OpenStreetMap: where the lane runs alongside";
		return new String[] { entry, place, place, exit, p.laneWidthMapped ? "OpenStreetMap: its width tag" : "default: OpenStreetMap doesn't say",
			p.pits > 0 ? "OpenStreetMap: the pit buildings" : "OpenStreetMap has no pit buildings", "default", Double.isNaN(p.speedLimit)
				? "OpenStreetMap doesn't say" : "OpenStreetMap: its maxspeed tag" };
	}

	/** shows the lane and the places on the 2D view (or nothing, when Show on the map is off) */
	private void preview()
	{
		if (editorFrame.view == null)
			return;
		OsmPits.Proposal p = proposal;
		if (!showCheck.isSelected() || p == null || p.lane == null)
		{
			editorFrame.view.setPitsPreview(null);
			return;
		}
		gui.view.CircuitView.PitsPreview preview = new gui.view.CircuitView.PitsPreview();
		preview.lane = p.lane;
		preview.outline = p.outline;
		preview.outlineMade = p.outlineMade;
		double width = number(laneWidthField.getText());
		preview.laneWidth = Double.isNaN(width) || width <= 0 ? p.laneWidth : width;
		if (usable)
		{
			double sign = "left".equals(sideCombo.getSelectedItem()) ? -1 : 1;
			// the entry and exit at the road's edge, the pits' start and end on the lane
			double halfRoad = p.laneOffset - p.gap - p.laneWidth / 2;
			mark(preview, p, "Entry", entryField, sign * halfRoad);
			mark(preview, p, "Pits start", startField, sign * p.laneOffset);
			mark(preview, p, "Pits end", endField, sign * p.laneOffset);
			mark(preview, p, "Exit", exitField, sign * halfRoad);
		}
		editorFrame.view.setPitsPreview(preview);
	}

	private static void mark(gui.view.CircuitView.PitsPreview preview, OsmPits.Proposal p, String name, JTextField field, double right)
	{
		double a = number(field.getText());
		if (Double.isNaN(a))
			return;
		double[] at = p.point(a, right);
		if (at == null)
			return;
		preview.marks.add(at);
		preview.names.add(name);
	}

	@Override
	public void dispose()
	{
		if (editorFrame.view != null)
			editorFrame.view.setPitsPreview(null);
		super.dispose();
	}

	/** @return a place along the lap, from the start line round to the lap's length, to 0.1 m */
	private String along(double v)
	{
		double lap = proposal == null ? Double.NaN : proposal.lap();
		return size(Double.isNaN(lap) || Double.isNaN(v) ? v : ((v % lap) + lap) % lap);
	}

	/** @return a value to 0.1, without a needless ".0"; empty for NaN */
	private static String size(double v)
	{
		if (Double.isNaN(v))
			return "";
		double r = Math.round(v * 10) / 10.0;
		return r == Math.rint(r) ? Long.toString((long) r) : String.format(Locale.US, "%.1f", r);
	}

	private static double number(String s)
	{
		try
		{
			return Double.parseDouble(s.trim());
		}
		catch (NumberFormatException e)
		{
			return Double.NaN;
		}
	}
}
