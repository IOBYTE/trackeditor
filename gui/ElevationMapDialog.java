package gui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.Locale;
import java.util.concurrent.ExecutionException;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

import utils.Properties;
import utils.geo.ElevationMap;
import utils.geo.ElevationMapJob;
import utils.geo.ElevationSource;

/**
 * Makes the terrain's elevation map from the ground's real heights (see
 * ElevationMap): a PNG in the track's folder, which trackgen reads for the heights
 * of the terrain it adds, and the minimum and maximum altitude it is drawn
 * between. Needs the track's Georeference to know where the ground is. What
 * Generate does is utils.geo.ElevationMapJob's, which the import command uses
 * too (then elevation map); Report shows what the last Generate did.
 */
public final class ElevationMapDialog extends JDialog
{
	/** (a dialog's: serializable) */
	private static final long 	serialVersionUID	= 1L;
	/** the dialog's title */
	private static final String	TITLE				= "Generate Elevation Map";

	/**
	 * told the map's file name (in the track's folder) and its minimum and maximum
	 * altitude once it is saved, and the relief lines around the buildings with flat
	 * ground under them (see utils.circuit.BuildingReliefs), none without
	 */
	public interface Done
	{
		/**
		 * The map is saved.
		 *
		 * @param fileName its file, in the track's folder
		 * @param minimum its black's height, m: Terrain Generation's minimum altitude
		 * @param maximum its white's: the maximum altitude
		 * @param buildingLines the relief lines along the buildings, none without
		 */
		void saved(String fileName, double minimum, double maximum, java.util.List<utils.circuit.ObjShapeRelief> buildingLines);
	}

	/** the editor, whose track it's for */
	private final EditorFrame							editorFrame;
	/** the border margin trackgen puts around the track, m */
	private final double								margin;
	/** told when the map is saved */
	private final transient Done						done;
	/** where the heights come from: the sources there are for the track's place */
	private final JComboBox<ElevationSource>			sourceCombo	= new JComboBox<ElevationSource>();
	/** the map's size, and how many heights the source is asked for */
	private final JLabel								areaLabel	= new JLabel(" ");
	/** what Generate is doing, or what came of it */
	private final JLabel								status		= new JLabel(" ");
	/** makes the map */
	private final JButton								generateButton	= new JButton("Generate");
	/** whether the ground is flat under the buildings, with relief lines around them */
	private final javax.swing.JCheckBox					buildingsBox	= new javax.swing.JCheckBox(
		"Flat ground under the buildings, sloped around them, and relief lines along them");
	/** the barrier import's buildings (osm_barriers.json), or null when there are none */
	private final java.io.File							buildingsFile;
	/** what Generate does: the map's area, its sources, making it, its report */
	private final transient ElevationMapJob				job;
	/** the last Generate, for its report; null before the first */
	private transient ElevationMapJob.Run				last;
	/** closes the dialog, or stops Generate while it's going on */
	private final JButton								closeButton	= new JButton("Close");
	/** shows what the last Generate did (showReport) */
	private final JButton								reportButton	= new JButton("Report");
	/** Generate's, while it's going on; null otherwise */
	private transient SwingWorker<ElevationMap.Result, Void>	worker;
	/** what the download is doing, shown with the seconds it's taken (see ticks) */
	private volatile String								doing;
	/** when the download started, ms */
	private long										started;
	/** shows the seconds the download has taken, and the wait for a busy service, every second */
	private final javax.swing.Timer						ticks			= new javax.swing.Timer(1000, e -> showDoing());

	/**
	 * The dialog for the editor's track, as it is now.
	 *
	 * @param owner the window it's over
	 * @param editorFrame the editor
	 * @param margin the border margin trackgen puts around the track, m (Terrain Generation's)
	 * @param done told when the map is saved
	 */
	public ElevationMapDialog(java.awt.Window owner, EditorFrame editorFrame, double margin, Done done)
	{
		super(owner, TITLE, ModalityType.APPLICATION_MODAL);
		this.editorFrame = editorFrame;
		this.margin = margin;
		this.done = done;
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);

		job = new ElevationMapJob(editorFrame, margin);
		String problem = job.problem;
		buildingsFile = job.buildingsFile;
		buildingsBox.setSelected(buildingsFile != null);
		buildingsBox.setEnabled(buildingsFile != null);
		buildingsBox.setToolTipText(buildingsFile != null
			? "So the buildings stand on the terrain trackgen makes: the map is flat under each at its lowest ground, and a relief line along it puts the terrain's points there"
			: "No buildings downloaded: File > Import > Features from OpenStreetMap, with Buildings");

		JPanel content = new JPanel(new BorderLayout(0, 8));
		content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
		JLabel intro = new JLabel("<html><body style='width:420px'>Makes the terrain's elevation map from the ground's real heights, "
			+ "for the heights of the terrain trackgen adds around the track (the track keeps its own). It covers the track and the "
			+ "border margin around it, and is moved to the track's heights where the road is. It's saved in the track's folder, "
			+ "and the Elevation Map, Minimum Altitude and Maximum Altitude are set"
			// from Properties > Terrain, its fields; otherwise (after an import) the track's
			+ (owner == editorFrame ? " in Properties &gt; Terrain." : "; OK in Properties keeps them.") + "</body></html>");
		content.add(intro, BorderLayout.NORTH);

		JPanel options = new JPanel(new GridBagLayout());
		GridBagConstraints c = new GridBagConstraints();
		c.anchor = GridBagConstraints.WEST;
		c.insets = new Insets(2, 0, 2, 8);
		c.gridx = 0;
		c.gridy = 0;
		options.add(new JLabel("Heights from"), c);
		c.gridx = 1;
		options.add(sourceCombo, c);
		c.gridx = 0;
		c.gridy = 1;
		c.gridwidth = 2;
		options.add(areaLabel, c);
		c.gridy = 2;
		options.add(buildingsBox, c);
		c.gridy = 3;
		options.add(status, c);
		content.add(options, BorderLayout.CENTER);

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		buttons.add(generateButton);
		buttons.add(reportButton);
		buttons.add(closeButton);
		reportButton.setEnabled(false);
		reportButton.setToolTipText("<html>What the last Generate did: what it downloaded and what came of it, the map, what Check finds,<br>"
			+ "how it was asked for and every value it used, with Save report to keep it in the track's " + utils.Reports.NAME + " folder</html>");
		content.add(buttons, BorderLayout.SOUTH);
		setContentPane(content);

		if (problem == null)
		{
			for (ElevationSource s : job.sources())
				sourceCombo.addItem(s);
			sourceCombo.setSelectedItem(job.chosen());
			sourceCombo.addActionListener(e -> showArea());
			showArea();
		}
		else
		{
			sourceCombo.setEnabled(false);
			generateButton.setEnabled(false);
			error(problem);
		}

		generateButton.addActionListener(e -> generate());
		reportButton.addActionListener(e -> showReport());
		closeButton.addActionListener(e -> {
			if (worker != null)
				worker.cancel(true);
			else
				dispose();
		});
		pack();
		setLocationRelativeTo(owner);
	}

	@Override
	public void dispose()
	{
		// closed while downloading (the window's close box): no more seconds to show
		ticks.stop();
		super.dispose();
	}

	/** Shows the map's size, and how many heights the source is asked for. */
	private void showArea()
	{
		areaLabel.setText(job.areaText((ElevationSource) sourceCombo.getSelectedItem()));
	}

	/**
	 * Makes the map (ElevationMapJob.Run.make) on a worker, as the source and the
	 * buildings box say, then tells done, says what it made and keeps it for the
	 * report (Report).
	 */
	private void generate()
	{
		final ElevationSource source = (ElevationSource) sourceCombo.getSelectedItem();
		final boolean flatten = buildingsBox.isSelected() && buildingsFile != null;
		final java.awt.geom.Rectangle2D border = editorFrame.getCircuitView() == null ? null : editorFrame.getCircuitView().terrainBorder();
		// what it's asked for and every value it uses, for its report, as they are now
		final ElevationMapJob.Run run = job.new Run(source, flatten);
		run.parameters = parameters(run);
		last = run;
		reportButton.setEnabled(false);
		generateButton.setEnabled(false);
		sourceCombo.setEnabled(false);
		buildingsBox.setEnabled(false);
		closeButton.setText("Cancel");
		doing = "Getting the ground's heights from " + source.name + "...";
		started = System.currentTimeMillis();
		ticks.start();
		showDoing();
		worker = new SwingWorker<ElevationMap.Result, Void>()
		{
			@Override
			protected ElevationMap.Result doInBackground() throws Exception
			{
				return run.make(border, (count, of) -> {
					doing = String.format(Locale.US, "Getting the ground's heights from %s... %d of %d", source.name, count, of);
					SwingUtilities.invokeLater(() -> {
						showDoing();
					});
					return !isCancelled();
				});
			}

			@Override
			protected void done()
			{
				worker = null;
				ticks.stop();
				generateButton.setEnabled(true);
				sourceCombo.setEnabled(true);
				buildingsBox.setEnabled(buildingsFile != null);
				closeButton.setText("Close");
				reportButton.setEnabled(true);
				if (isCancelled())
				{
					status.setText("Cancelled.");
					run.stop("Cancelled.", true);
					return;
				}
				try
				{
					ElevationMap.Result r = get();
					done.saved(run.file.getName(), r.minimum, r.maximum, run.buildingLines());
					run.outcome = run.saved();
					// green: the map is made (in red, an error)
					status.setText("<html><body style='width:420px'><span style='color:#3b6d11'>" + run.outcome + "</span></body></html>");
					// made: another goes over it
					generateButton.setText("Generate Again");
					pack();
				}
				catch (InterruptedException | ExecutionException e)
				{
					Throwable t = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
					if (utils.geo.Web.isCancelled(e))
					{
						status.setText("Cancelled.");
						run.stop("Cancelled.", true);
					}
					else
					{
						String why = "Can't make the elevation map: " + (t.getMessage() == null ? t.toString() : t.getMessage());
						run.stop(why, false);
						error(why);
					}
				}
			}
		};
		worker.execute();
	}

	/**
	 * Shows the last Generate's report, with Save report next to OK (ReportDialog):
	 * what came of it, then what Check finds on the track now (its count; Save report
	 * lists them); the report kept in the track's reports folder (utils.Reports) adds
	 * what was downloaded and read and what came of each, the map made, Check's
	 * messages, how it was asked for and every value it used as a command file's
	 * section (ElevationMapJob.Run.report).
	 */
	private void showReport()
	{
		final ElevationMapJob.Run run = last;
		if (run == null)
			return;
		final ElevationMapJob.Report report = run.report(utils.Reports.messages(editorFrame));
		ReportDialog.show(this, getTitle(), report.shown, run.failed ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE,
			Properties.getInstance().getPath(), ElevationMapJob.SECTION, job.reportName(), () -> report.text);
	}

	/**
	 * Every value Generate uses, as a command file's section (ElevationMapJob.section,
	 * CommandSection): a control the section leaves out is named in a comment at the
	 * end, so it's not missed.
	 *
	 * @param run the Generate
	 * @return the section, each line ending with a line break
	 */
	private String parameters(ElevationMapJob.Run run)
	{
		CommandSection section = new CommandSection(this, ElevationMapJob.SECTION);
		job.section(new utils.CommandFile.Section()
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
		}, run.source, run.flatten);
		return section.finish();
	}

	/** Shows what the download is doing, the seconds it's taken, and how long it's waiting for a busy service. */
	private void showDoing()
	{
		// only while downloading (the first time before the worker's made)
		if (!ticks.isRunning() || doing == null)
			return;
		long seconds = (System.currentTimeMillis() - started) / 1000;
		int busy = utils.geo.Web.busySeconds();
		status.setText(String.format(Locale.US, "%s (%d s)", doing, seconds)
			+ (busy > 0 ? String.format(Locale.US, ", the service says too many requests: asking again in %d s", busy)
				+ (utils.geo.Web.lastBusy().isEmpty() ? "" : " (" + utils.geo.Web.lastBusy() + ")") : ""));
	}

	/**
	 * Says what's wrong, in red.
	 *
	 * @param text what's wrong
	 */
	private void error(String text)
	{
		status.setText("<html><body style='width:420px'><span style='color:#a32d2d'>" + text + "</span></body></html>");
		pack();
	}
}
