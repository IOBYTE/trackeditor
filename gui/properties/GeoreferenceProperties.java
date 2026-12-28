package gui.properties;

import javax.swing.JLabel;
import javax.swing.JTextField;

import gui.EditorFrame;
import utils.MutableDouble;
import utils.circuit.Georeference;

/**
 * The Georeference section: where the main road center is at the start of the
 * first segment, and the heading there. Only TORCS's track file and CSR's
 * experimental one have it; for the other games it's kept in the project file.
 */
public final class GeoreferenceProperties extends PropertyPanel
{
	private static final long serialVersionUID = 1L;

	private JLabel		latitudeLabel		= new JLabel();
	private JTextField	latitudeTextField	= new JTextField();
	private JLabel		longitudeLabel		= new JLabel();
	private JTextField	longitudeTextField	= new JTextField();
	private JLabel		altitudeLabel		= new JLabel();
	private JTextField	altitudeTextField	= new JTextField();
	private JLabel		headingLabel		= new JLabel();
	private JTextField	headingTextField	= new JTextField();
	private JLabel		noteLabel			= new JLabel();

	public GeoreferenceProperties(EditorFrame editorFrame)
	{
		super(editorFrame);
		initialize();
	}

	private Georeference georeference()
	{
		return getEditorFrame().getTrackData().getGeoreference();
	}

	private void initialize()
	{
		setLayout(null);
		setBorder(javax.swing.BorderFactory.createEtchedBorder(javax.swing.border.EtchedBorder.LOWERED));

		addLabel(this, 0, latitudeLabel, "Latitude (deg)", 150);
		addLabel(this, 1, longitudeLabel, "Longitude (deg)", 150);
		addLabel(this, 2, altitudeLabel, "Altitude (m)", 150);
		addLabel(this, 3, headingLabel, "Heading (deg)", 150);
		String where = "";
		if (!getEditorFrame().keepsGeoreference())
			where = " " + getEditorFrame().getGameType().getName() + "'s track file has no Georeference: it's kept in the project file, "
				+ "for placing OpenStreetMap's barriers and aerial images" + (getEditorFrame().getGameType().hasSpeedDreamsExtensions()
					? " (the sun's place is Local Info's latitude and longitude)." : ".");
		else if (getEditorFrame().getCarsSportsRacing())
			where = " CSR's track loader doesn't read it: the file carries it for the tools that "
				+ "put the track on a map (the sun's place is Local Info's latitude and longitude).";
		addLabel(this, 5, noteLabel, "<html>The main road center at the start of the first segment: north latitude, " +
			"east longitude, altitude above mean sea level, and heading clockwise from true north." + where + "</html>", 10, 480);
		noteLabel.setSize(480, where.isEmpty() ? 50 : 80);

		addTextField(this, 0, latitudeTextField, georeference().getLatitude(), 170, 125);
		showFileText(latitudeTextField, null, "Georeference/latitude");
		addTextField(this, 1, longitudeTextField, georeference().getLongitude(), 170, 125);
		showFileText(longitudeTextField, null, "Georeference/longitude");
		addTextField(this, 2, altitudeTextField, georeference().getAltitude(), 170, 125);
		showFileText(altitudeTextField, null, "Georeference/altitude");
		addTextField(this, 3, headingTextField, georeference().getHeading(), 170, 125);
		showFileText(headingTextField, null, "Georeference/heading");

		// red with why while TORCS can't use them, as Check reports
		javax.swing.event.DocumentListener listener = new javax.swing.event.DocumentListener()
		{
			public void insertUpdate(javax.swing.event.DocumentEvent e)
			{
				showProblems();
			}

			public void removeUpdate(javax.swing.event.DocumentEvent e)
			{
				showProblems();
			}

			public void changedUpdate(javax.swing.event.DocumentEvent e)
			{
				showProblems();
			}
		};
		latitudeTextField.getDocument().addDocumentListener(listener);
		longitudeTextField.getDocument().addDocumentListener(listener);
		showProblems();
	}

	/**
	 * Shows the latitude or longitude TORCS can't use in red, with why in its
	 * tool tip: out of range, or set without the other
	 */
	private void showProblems()
	{
		double latitude = getDouble(numberText(latitudeTextField).trim());
		double longitude = getDouble(numberText(longitudeTextField).trim());
		String latitudeProblem = null;
		String longitudeProblem = null;
		if (!Double.isNaN(latitude) && !(Math.abs(latitude) <= 90))
			latitudeProblem = Georeference.problem(latitude, 0);
		if (!Double.isNaN(longitude) && !(Math.abs(longitude) <= 180))
			longitudeProblem = Georeference.problem(0, longitude);
		// the one that is set is red: the other is empty
		if (latitudeProblem == null && longitudeProblem == null && Double.isNaN(latitude) != Double.isNaN(longitude))
		{
			String problem = Georeference.problem(latitude, longitude, getEditorFrame().getGameType() == utils.GameType.TORCS);
			if (Double.isNaN(longitude))
				latitudeProblem = problem;
			else
				longitudeProblem = problem;
		}
		show(latitudeTextField, latitudeProblem);
		show(longitudeTextField, longitudeProblem);
	}

	private void show(JTextField field, String problem)
	{
		if (problem == null && showFileTextTip(field))
			return;
		field.setForeground(problem == null ? javax.swing.UIManager.getColor("TextField.foreground") : java.awt.Color.RED);
		field.setToolTipText(problem == null ? null : ignoredBy() + " the latitude and longitude: " + problem);
	}

	/** @return who ignores a latitude and longitude it can't use, as Check says */
	private String ignoredBy()
	{
		return getEditorFrame().getCarsSportsRacing() ? "The tools that read it ignore" : "TORCS ignores";
	}

	/**
	 * @return what TORCS (or a tool reading CSR's file) can't use, or null: a latitude
	 * or longitude out of range, or one without the other.
	 */
	public String problem()
	{
		double latitude = getDouble(numberText(latitudeTextField).trim());
		double longitude = getDouble(numberText(longitudeTextField).trim());

		// as Check reports one read from the file
		String problem = Georeference.problem(latitude, longitude, getEditorFrame().getGameType() == utils.GameType.TORCS);
		return problem == null ? null : "Georeference: " + problem + ".";
	}

	public void exit()
	{
		MutableDouble doubleResult = new MutableDouble();

		if (isDifferent(numberText(latitudeTextField), georeference().getLatitude(), doubleResult))
		{
			georeference().setLatitude(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(numberText(longitudeTextField), georeference().getLongitude(), doubleResult))
		{
			georeference().setLongitude(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(numberText(altitudeTextField), georeference().getAltitude(), doubleResult))
		{
			georeference().setAltitude(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(numberText(headingTextField), georeference().getHeading(), doubleResult))
		{
			georeference().setHeading(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}
	}
}
