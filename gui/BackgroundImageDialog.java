package gui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutionException;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;

import utils.Properties;
import utils.geo.BackgroundImageJob;
import utils.geo.Imagery;

/**
 * Gets an aerial image for the 2D view's background, where the track is on the
 * earth (its Georeference): from a source that allows it to be saved, or the
 * user's own image with its world file. It's turned and scaled to the editor's
 * frame and saved in the track's folder, so the image settings (Properties >
 * Image) place it: file, scale and offset. Report shows what the last Get image
 * did, with Save report to keep it in the track's reports folder (ReportDialog):
 * what was downloaded and what came of it, the image made, what Check finds, how
 * it was asked for, and every value it used as a command file's section. What
 * Get image does is utils.geo.BackgroundImageJob's, which the import command uses
 * too (then background image).
 */
public final class BackgroundImageDialog extends JDialog
{
	private static final long		serialVersionUID	= 1L;
	private static final String		OWN					= "Your own image, with its world file...";
	/** the image's size limit, pixels, so the 2D view can hold it */
	private static final int		MAX_PIXELS			= BackgroundImageJob.MAX_PIXELS;

	private final EditorFrame		editorFrame;
	private final JComboBox<Object>	sourceCombo			= new JComboBox<Object>();
	private final JLabel			creditLabel			= new JLabel(" ");
	private final JTextField		ownField			= new JTextField(24);
	private final JButton			ownBrowse			= new JButton("Browse...");
	private final JComboBox<String>	projectionCombo		= new JComboBox<String>(BackgroundImageJob.PROJECTIONS.toArray(new String[0]));
	private final JTextField		marginField			= new JTextField("50", 5);
	private final JTextField		resolutionField		= new JTextField(5);
	private final JTextField		fileField			= new JTextField("background.jpg", 16);
	/** what it's doing or did: room for three lines from the start, so a longer one isn't cut off */
	private final JLabel			info				= new JLabel(" ")
	{
		private static final long serialVersionUID = 1L;

		@Override
		public java.awt.Dimension getPreferredSize()
		{
			java.awt.Dimension d = super.getPreferredSize();
			return new java.awt.Dimension(Math.max(d.width, 330), Math.max(d.height, 3 * getFontMetrics(getFont()).getHeight()));
		}
	};
	private final JButton			getButton			= new JButton("Get image");
	/** shows the last Get image's report (showReport): off until there's been one, and while one is going */
	private final JButton			reportButton		= new JButton("Report");
	/** the last Get image, for its report (showReport): null before the first */
	private transient BackgroundImageJob.Run	last;
	/** whether an image was got: the button says Get image again */
	private boolean					got;
	/** how far the download is: a bar, and in words with the time it's taken */
	private final javax.swing.JProgressBar	bar		= new javax.swing.JProgressBar(0, 1000);
	private javax.swing.Timer		clock;
	private final java.awt.CardLayout	barCards	= new java.awt.CardLayout();
	private final JPanel			barCard				= new JPanel(barCards);
	/** what the download is doing, set by its thread, shown by clock */
	private volatile String			stage;
	private volatile int			pieces, piecesOf, attempt;
	private volatile long			bytes, stageStarted;
	private SwingWorker<?, ?>		worker;

	/** what Get image does: the image's area and pixels, getting it, its report */
	private final transient BackgroundImageJob	job;
	/** where the track is on the earth (its Georeference): degrees */
	private final double			lat0, lon0;

	public BackgroundImageDialog(EditorFrame editorFrame)
	{
		super(editorFrame, "Get Background Image", true);
		this.editorFrame = editorFrame;
		// closing it (its X too) disposes it, which keeps where it is for next time
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		job = new BackgroundImageJob(editorFrame);
		lat0 = job.lat0;
		lon0 = job.lon0;
		// the margin the terrain has (trackgen's border margin), so the image covers it all
		marginField.setText(format(terrainMargin(editorFrame)));

		for (Imagery.Source s : Imagery.sources())
			sourceCombo.addItem(s);
		sourceCombo.addItem(OWN);
		sourceCombo.setSelectedItem(Imagery.best(lat0, lon0));

		JPanel p = new JPanel(new GridBagLayout());
		p.setBorder(BorderFactory.createEmptyBorder(10, 10, 4, 10));
		GridBagConstraints c = new GridBagConstraints();
		c.gridy = 0;
		c.insets = new Insets(3, 3, 3, 3);
		c.anchor = GridBagConstraints.WEST;
		row(p, c, "Source", sourceCombo);
		row(p, c, null, creditLabel);
		JPanel own = new JPanel(new BorderLayout(4, 0));
		own.add(ownField, BorderLayout.CENTER);
		own.add(ownBrowse, BorderLayout.EAST);
		row(p, c, "Your image", own);
		row(p, c, "Its coordinates", projectionCombo);
		row(p, c, "Margin", flow(marginField, new JLabel("m around the track (the terrain's border margin: " + format(terrainMargin(editorFrame)) + " m)")));
		row(p, c, "Pixels", flow(resolutionField, new JLabel("m each")));
		row(p, c, "Save as", flow(fileField, new JLabel("in the track's folder")));
		c.gridx = 0;
		c.gridwidth = 2;
		c.fill = GridBagConstraints.HORIZONTAL;
		// the bar's place is kept while it's hidden, so the dialog's size doesn't change
		barCard.add(new JPanel(), "idle");
		barCard.add(bar, "busy");
		p.add(barCard, c);
		c.gridy++;
		c.fill = GridBagConstraints.NONE;
		info.setVerticalAlignment(javax.swing.SwingConstants.TOP);
		p.add(info, c);

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		JButton close = new JButton("Close");
		buttons.add(getButton);
		buttons.add(reportButton);
		buttons.add(close);
		reportButton.setEnabled(false);
		reportButton.setToolTipText("<html>What the last Get image did: what it downloaded and what came of it, the image, what Check finds,<br>"
			+ "how it was asked for and every value it used, with Save report to keep it in the track's " + utils.Reports.NAME + " folder</html>");
		JPanel content = new JPanel(new BorderLayout());
		content.add(p, BorderLayout.CENTER);
		content.add(buttons, BorderLayout.SOUTH);
		setContentPane(content);
		getRootPane().setDefaultButton(getButton);

		sourceCombo.addActionListener(e -> sourceChosen());
		ownBrowse.addActionListener(e -> browse());
		marginField.addActionListener(e -> suggestResolution());
		close.addActionListener(e -> dispose());
		reportButton.addActionListener(e -> showReport());
		getButton.addActionListener(e -> {
			// while it's getting one, the button stops it
			if (worker != null)
			{
				// it stops at once here; the download's thread stops at its next piece
				worker.cancel(true);
				worker = null;
				// (the download going on noted as stopped: its thread notes nothing more)
				last.stop("Stopped.");
				endProgress();
				info.setText("<html><div width=320>Stopped.</div></html>");
				return;
			}
			getImage();
		});
		addWindowListener(new java.awt.event.WindowAdapter()
		{
			@Override
			public void windowClosed(java.awt.event.WindowEvent e)
			{
				if (worker != null)
					worker.cancel(true);
			}
		});
		sourceChosen();
		pack();
		// where it was last time (the editor keeps it in its preferences, like the other dialogs)
		utils.Project project = editorFrame.getProject();
		java.awt.Rectangle last = project.getBackgroundImageDialogWidth() <= 0 || project.getBackgroundImageDialogHeight() <= 0 ? null
			: new java.awt.Rectangle(project.getBackgroundImageDialogX(), project.getBackgroundImageDialogY(),
				Math.max(project.getBackgroundImageDialogWidth(), getWidth()), Math.max(project.getBackgroundImageDialogHeight(), getHeight()));
		if (last != null && OsmFeaturesDialog.onScreen(last))
			setBounds(last);
		else
			setLocationRelativeTo(editorFrame);
	}

	/** Keeps where it is and how big for next time, however it closes. */
	@Override
	public void dispose()
	{
		if (isShowing())
		{
			utils.Project project = editorFrame.getProject();
			project.setBackgroundImageDialogX(getX());
			project.setBackgroundImageDialogY(getY());
			project.setBackgroundImageDialogWidth(getWidth());
			project.setBackgroundImageDialogHeight(getHeight());
		}
		super.dispose();
	}

	/**
	 * Why the open track can't have one (BackgroundImageJob.problem).
	 *
	 * @param editorFrame the editor
	 * @return why, or null
	 */
	public static String problem(EditorFrame editorFrame)
	{
		return BackgroundImageJob.problem(editorFrame);
	}

	/**
	 * The margin the image goes round the track by at first (BackgroundImageJob.terrainMargin).
	 *
	 * @param editorFrame the editor
	 * @return the track's terrain border margin, m: Terrain Generation's border margin, or trackgen's 100 m when it has none
	 */
	static double terrainMargin(EditorFrame editorFrame)
	{
		return BackgroundImageJob.terrainMargin(editorFrame);
	}

	/**
	 * A length for the labels.
	 *
	 * @param meters the length, m
	 * @return it without a needless .0
	 */
	private static String format(double meters)
	{
		return BackgroundImageJob.format(meters);
	}

	private static void row(JPanel p, GridBagConstraints c, String label, JComponent field)
	{
		c.gridx = 0;
		c.gridwidth = 1;
		c.fill = GridBagConstraints.NONE;
		c.weightx = 0;
		if (label != null)
			p.add(new JLabel(label), c);
		c.gridx = 1;
		c.weightx = 1;
		c.fill = field instanceof JComboBox || field instanceof JPanel && ((JPanel) field).getLayout() instanceof BorderLayout
			? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
		p.add(field, c);
		c.gridy++;
	}

	private static JPanel flow(JComponent... parts)
	{
		JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		for (JComponent part : parts)
			p.add(part);
		return p;
	}

	private Imagery.Source source()
	{
		Object s = sourceCombo.getSelectedItem();
		return s instanceof Imagery.Source ? (Imagery.Source) s : null;
	}

	private void sourceChosen()
	{
		Imagery.Source s = source();
		boolean own = s == null;
		ownField.setEnabled(own);
		ownBrowse.setEnabled(own);
		projectionCombo.setEnabled(own);
		creditLabel.setText(own ? "<html><div width=320>A PNG or JPEG with its world file (name.pgw, name.jgw or name.wld) "
			+ "and, best, its .prj; use only an image you may use.</div></html>"
			: "<html><div width=320>" + s.credit + "</div></html>");
		if (s != null && !s.covers(lat0, lon0))
			info.setText("<html><div width=320 style='color:#a32d2d'>" + s.name + " doesn't cover this track.</div></html>");
		else
			info.setText(" ");
		fileField.setText(BackgroundImageJob.fileName(s));
		suggestResolution();
	}

	/** the finest pixels the source has, unless the image would be larger than MAX_PIXELS */
	private void suggestResolution()
	{
		double margin = number(marginField, terrainMargin(editorFrame));
		resolutionField.setText(String.format(Locale.US, "%.2f", job.resolution(source(), margin)));
	}

	private static double number(JTextField field, double otherwise)
	{
		try
		{
			return Double.parseDouble(field.getText().trim());
		}
		catch (NumberFormatException e)
		{
			return otherwise;
		}
	}

	private void browse()
	{
		JFileChooser fc = new JFileChooser();
		fc.setDialogTitle("Your georeferenced image");
		fc.setFileFilter(new FileNameExtensionFilter("PNG or JPEG with a world file", "png", "jpg", "jpeg"));
		String path = Properties.getInstance().getPath();
		if (path != null && !path.isEmpty())
			fc.setCurrentDirectory(new File(path));
		if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION)
			return;
		File f = fc.getSelectedFile();
		ownField.setText(f.getPath());
		StringBuilder what = new StringBuilder();
		Imagery.Projection p = Imagery.projectionFor(f, what);
		projectionCombo.setSelectedIndex(0);
		info.setText(Imagery.worldFileFor(f) == null ? "<html><div width=320 style='color:#a32d2d'>There's no world file next to it.</div></html>"
			: p == null ? "<html><div width=320>No .prj next to it: choose its coordinates.</div></html>"
				: "<html><div width=320>Its .prj says " + what + ".</div></html>");
		if (p == null)
			projectionCombo.setSelectedIndex(2);
	}

	private void getImage()
	{
		final Imagery.Source s = source();
		final double margin = number(marginField, terrainMargin(editorFrame)), res = number(resolutionField, Double.NaN);
		if (!(res > 0))
		{
			info.setText("<html><div style='color:#a32d2d'>Pixels needs a size in meters.</div></html>");
			return;
		}
		final double left = job.extent[0] - margin, right = job.extent[2] + margin, bottom = job.extent[1] - margin, top = job.extent[3] + margin;
		final int width = (int) Math.ceil((right - left) / res), height = (int) Math.ceil((top - bottom) / res);
		if (width > 2 * MAX_PIXELS || height > 2 * MAX_PIXELS)
		{
			info.setText(String.format(Locale.US, "<html><div width=320 style='color:#a32d2d'>%d by %d pixels is too large: make the pixels larger.</div></html>",
				width, height));
			return;
		}
		String name = BackgroundImageJob.saveAs(fileField.getText());
		final File out = new File(Properties.getInstance().getPath(), name);
		final String fileName = name;
		// the image as it is, and the file the new one replaces, for Undo
		final utils.undo.UndoBackgroundImage undo = new utils.undo.UndoBackgroundImage(editorFrame, out, "getting the background image");
		final Imagery.Projection ownProjection;
		final File ownFile = s == null ? new File(ownField.getText().trim()) : null;
		if (s == null)
		{
			if (!ownFile.isFile())
			{
				stop("Choose your image.");
				return;
			}
			if (Imagery.worldFileFor(ownFile) == null)
			{
				int answer = JOptionPane.showConfirmDialog(this, ownFile.getName() + " has no world file (name.pgw, name.jgw or name.wld) to say where it is.\n"
					+ "Place it by matching points on it and on the track instead?", "Get Background Image", JOptionPane.YES_NO_OPTION);
				if (answer == JOptionPane.YES_OPTION)
				{
					dispose();
					AlignImageDialog align = new AlignImageDialog(editorFrame);
					align.open(ownFile);
					align.setVisible(true);
				}
				return;
			}
			ownProjection = job.projection(projectionCombo.getSelectedIndex(), ownFile);
			if (ownProjection == null)
			{
				stop("Its .prj isn't one the editor knows: choose its coordinates.");
				return;
			}
		}
		else
			ownProjection = null;

		// what it's asked for and every value it uses, for its report, as they are now
		final BackgroundImageJob.Run run = job.new Run(s, ownFile, ownProjection, String.valueOf(projectionCombo.getSelectedItem()), margin, res, fileName);
		run.parameters = parameters(s, margin, res, fileName);
		last = run;
		reportButton.setEnabled(false);
		final long started = System.currentTimeMillis();
		setStage(s == null ? "Reading " + ownFile.getName() : "Asking " + s.name + " for the image");
		pieces = piecesOf = 0;
		bytes = -1;
		attempt = 0;
		barCards.show(barCard, "busy");
		bar.setIndeterminate(true);
		getButton.setText("Stop");
		clock = new javax.swing.Timer(250, e -> showProgress(started));
		clock.setInitialDelay(0);
		clock.start();
		worker = new SwingWorker<BufferedImage, Void>()
		{
			@Override
			protected BufferedImage doInBackground() throws Exception
			{
				return run.make(new BackgroundImageJob.Watch()
				{
					@Override
					public void stage(String what)
					{
						setStage(what);
					}

					@Override
					public void source(String from)
					{
						setStage("Asking " + from);
						bytes = -1;
					}

					@Override
					public void done(int count, int of)
					{
						pieces = count;
						piecesOf = of;
						bytes = -1;
					}

					@Override
					public void received(long b, int a, String from)
					{
						if (bytes < 0 && pieces == 0)
							setStage("Downloading from " + from);
						bytes = b;
						attempt = a;
					}

					@Override
					public boolean stopped()
					{
						return isCancelled();
					}
				});
			}

			@Override
			protected void done()
			{
				// stopped, and maybe another started since: this one says nothing
				if (worker != this)
					return;
				worker = null;
				endProgress();
				if (isCancelled())
				{
					run.stop("Stopped.");
					info.setText("<html><div width=320>Stopped.</div></html>");
					return;
				}
				try
				{
					get();
					apply(fileName, left, top, res);
					// where it came from and when, for the track's file's data sources (DataCredits):
					// before the undo step is finished, which keeps it as it is after
					run.keepRecord();
					// (the picture and where it is are kept, in the track's folder and the project)
					utils.undo.Undo.addReproducible(undo.finish(), null);
					got = true;
					getButton.setText("Get image again");
					info.setText("<html><div width=320 style='color:#3b6d11'>" + run.saved() + "</div></html>");
					run.image = run.imageReport();
					run.result = plain(info.getText());
				}
				catch (InterruptedException | ExecutionException e)
				{
					Throwable t = e.getCause() != null ? e.getCause() : e;
					String why = "Can't get the image: " + (t.getMessage() == null ? t.toString() : t.getMessage());
					run.result = why;
					run.failed = true;
					stop(why);
				}
			}
		};
		worker.execute();
	}

	/**
	 * Shows the last Get image's report, with Save report next to OK
	 * (ReportDialog): what came of it, then what Check finds on the track now (its
	 * count; Save report lists them); the report kept in the track's reports folder
	 * (utils.Reports) adds what was downloaded and what came of each (Download), the
	 * image made (imageReport), Check's messages, how it was asked for (settings) and
	 * every value it used as a command file's section (parameters).
	 */
	private void showReport()
	{
		final BackgroundImageJob.Run run = last;
		if (run == null)
			return;
		final BackgroundImageJob.Report report = run.report(utils.Reports.messages(editorFrame));
		ReportDialog.show(this, getTitle(), report.shown, run.failed ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE,
			Properties.getInstance().getPath(), "background image", job.reportName(), () -> report.text);
	}

	/**
	 * Every value Get image uses, as a command file's section ("[background image]",
	 * BackgroundImageJob.section, CommandSection): what a command line needs to get
	 * the same image again. A control the section leaves out is named in a comment
	 * at the end, so it's not missed.
	 *
	 * @param s the source, null for the user's own image
	 * @param margin how far round the track it goes, m, as used
	 * @param res its pixels, m, as used
	 * @param fileName the file it's saved as, as used
	 * @return the section, a line each
	 */
	private String parameters(Imagery.Source s, double margin, double res, String fileName)
	{
		CommandSection section = new CommandSection(this, BackgroundImageJob.SECTION);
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
		}, s, ownField.getText(), String.valueOf(projectionCombo.getSelectedItem()), margin, res, fileName);
		return section.finish();
	}

	/** @return the dialog's text (HTML) as plain text */
	private static String plain(String html)
	{
		return html.replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("<[^>]*>", "").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
			.replace("&amp;", "&").replaceAll("[ \\t]+", " ").trim();
	}

	/** the bar and the clock away, the buttons back */
	private void endProgress()
	{
		if (clock != null)
			clock.stop();
		bar.setIndeterminate(false);
		barCards.show(barCard, "idle");
		getButton.setText(got ? "Get image again" : "Get image");
		reportButton.setEnabled(last != null);
	}

	private void setStage(String s)
	{
		stage = s;
		stageStarted = System.currentTimeMillis();
	}

	/** how far it's got: the bar, and in words */
	private void showProgress(long started)
	{
		int of = piecesOf, done = pieces;
		long b = bytes;
		String what = stage;
		StringBuilder text = new StringBuilder(what);
		boolean downloading = what.startsWith("Downloading") || what.startsWith("Asking");
		if (downloading && of > 1)
			text.append(String.format(Locale.US, ": %s %d of %d", of > 20 ? "tiles, " : "piece", Math.min(done + (of > 20 ? 0 : 1), of), of));
		if (downloading && b > 0)
			text.append(String.format(Locale.US, ", %s%s", b < 1048576 ? String.format(Locale.US, "%,d KB", b / 1024) : String.format(Locale.US, "%.1f MB", b / 1048576.0),
				of > 1 ? " of this piece" : ""));
		if (attempt > 0)
			text.append(String.format(Locale.US, " (try %d)", attempt + 1));
		long seconds = (System.currentTimeMillis() - started) / 1000;
		text.append(String.format(Locale.US, "... %d:%02d", seconds / 60, seconds % 60));
		if (what.startsWith("Asking") && System.currentTimeMillis() - stageStarted > 10000)
			text.append("<br>The server makes the image before it sends any of it: a large one can take a minute or more.");
		info.setText("<html><div width=320>" + text + "</div></html>");
		// the bar: the pieces done, where there's more than one
		if (downloading && of > 1)
		{
			bar.setIndeterminate(false);
			bar.setValue((int) (1000L * done / of));
		}
		else
			bar.setIndeterminate(true);
	}

	/** says why it stopped, where it can't be missed */
	private void stop(String why)
	{
		info.setText("<html><div width=320 style='color:#a32d2d'>" + why + "</div></html>");
		JOptionPane.showMessageDialog(this, why, "Get Background Image", JOptionPane.WARNING_MESSAGE);
	}

	/** makes the saved image the background: its top left at left, top (editor m) */
	private void apply(String fileName, double left, double top, double res)
	{
		apply(editorFrame, fileName, left, top, res);
	}

	/**
	 * Makes an image saved in the track's folder the background
	 * (BackgroundImageJob.apply), and shows it.
	 *
	 * @param editorFrame the editor
	 * @param fileName the image, in the track's folder
	 * @param left its left edge in the editor's frame, m
	 * @param top its top edge
	 * @param res its pixels, m
	 */
	static void apply(EditorFrame editorFrame, String fileName, double left, double top, double res)
	{
		// the view loads it by name, and Java keeps images by name: forget the old one
		java.awt.Toolkit.getDefaultToolkit().getImage(new File(Properties.getInstance().getPath(), fileName).getPath()).flush();
		BackgroundImageJob.apply(editorFrame, fileName, left, top, res);
		editorFrame.documentIsModified = true;
		editorFrame.getCircuitView().setBackgroundImage(fileName);
	}
}
