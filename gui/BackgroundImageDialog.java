package gui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.ExecutionException;

import javax.imageio.ImageIO;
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

import utils.EditorPoint;
import utils.Properties;
import utils.circuit.Georeference;
import utils.circuit.Point3D;
import utils.circuit.Segment;
import utils.geo.Imagery;

/**
 * Gets an aerial image for the 2D view's background, where the track is on the
 * earth (its Georeference): from a source that allows it to be saved, or the
 * user's own image with its world file. It's turned and scaled to the editor's
 * frame and saved in the track's folder, so the image settings (Properties >
 * Image) place it: file, scale and offset.
 */
public class BackgroundImageDialog extends JDialog
{
	private static final long		serialVersionUID	= 1L;
	private static final String		OWN					= "Your own image, with its world file...";
	private static final String[]	PROJECTIONS			= { "From its .prj file", "Latitude and longitude", "Web Mercator (EPSG:3857)",
		"UTM, the track's zone", "RD New (the Netherlands)" };
	/** the image's size limit, pixels, so the 2D view can hold it */
	private static final int		MAX_PIXELS			= 8192;

	private final EditorFrame		editorFrame;
	private final JComboBox<Object>	sourceCombo			= new JComboBox<Object>();
	private final JLabel			creditLabel			= new JLabel(" ");
	private final JTextField		ownField			= new JTextField(24);
	private final JButton			ownBrowse			= new JButton("Browse...");
	private final JComboBox<String>	projectionCombo		= new JComboBox<String>(PROJECTIONS);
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

	/** the track's extent in the editor's frame, m: left, bottom, right, top */
	private final double[]			extent;
	private final Imagery.Frame		frame;
	private final double			lat0, lon0;

	public BackgroundImageDialog(EditorFrame editorFrame)
	{
		super(editorFrame, "Get Background Image", true);
		this.editorFrame = editorFrame;
		// closing it (its X too) disposes it, which keeps where it is for next time
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		Georeference geo = editorFrame.getTrackData().getGeoreference();
		lat0 = geo.getLatitude();
		lon0 = geo.getLongitude();
		frame = new Imagery.Frame(lat0, lon0, Double.isNaN(geo.getHeading()) ? 90 : geo.getHeading());
		extent = extent(editorFrame);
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
		buttons.add(close);
		buttons.add(getButton);
		JPanel content = new JPanel(new BorderLayout());
		content.add(p, BorderLayout.CENTER);
		content.add(buttons, BorderLayout.SOUTH);
		setContentPane(content);
		getRootPane().setDefaultButton(getButton);

		sourceCombo.addActionListener(e -> sourceChosen());
		ownBrowse.addActionListener(e -> browse());
		marginField.addActionListener(e -> suggestResolution());
		close.addActionListener(e -> dispose());
		getButton.addActionListener(e -> {
			// while it's getting one, the button stops it
			if (worker != null)
			{
				// it stops at once here; the download's thread stops at its next piece
				worker.cancel(true);
				worker = null;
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

	/** @return why the open track can't have one, or null */
	public static String problem(EditorFrame editorFrame)
	{
		if (editorFrame.getTrackData() == null || editorFrame.getTrackData().getSegments().isEmpty())
			return "There's no track.";
		Georeference geo = editorFrame.getTrackData().getGeoreference();
		if (geo == null || Double.isNaN(geo.getLatitude()) || Double.isNaN(geo.getLongitude()))
			return "The track has no place on the earth: set its latitude, longitude and heading in Properties > Georeference\n"
				+ "(File > Import > Track from OpenStreetMap sets them).";
		if (Double.isNaN(geo.getHeading()))
			return "The track's Georeference has no heading: set it in Properties > Georeference\n"
				+ "(the direction the track starts in, degrees clockwise from north).";
		return null;
	}

	/** @return the track's terrain border margin, m: Terrain Generation's border margin, or trackgen's 100 m when it has none */
	static double terrainMargin(EditorFrame editorFrame)
	{
		double margin = editorFrame.getTrackData().getGraphic().getTerrainGeneration().getBorderMargin();
		return Double.isNaN(margin) || margin < 0 ? utils.circuit.TerrainGeneration.DEFAULT_BORDER_MARGIN : margin;
	}

	/** @return a number of meters without a needless .0 */
	private static String format(double meters)
	{
		return meters == Math.rint(meters) ? String.format(Locale.US, "%.0f", meters) : String.format(Locale.US, "%.1f", meters);
	}

	private static double[] extent(EditorFrame editorFrame)
	{
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
		for (Segment s : editorFrame.getTrackData().getSegments())
		{
			Point3D[] points = s.getPoints();
			if (points == null)
				continue;
			for (Point3D q : points)
				if (q != null && !Double.isNaN(q.x) && !Double.isNaN(q.y))
				{
					minX = Math.min(minX, q.x);
					maxX = Math.max(maxX, q.x);
					minY = Math.min(minY, q.y);
					maxY = Math.max(maxY, q.y);
				}
		}
		return new double[] { minX, minY, maxX, maxY };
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
		// (the world's source, the last: sources() makes them anew each time, so by name)
		java.util.List<Imagery.Source> all = Imagery.sources();
		boolean world = !own && s != null && s.name.equals(all.get(all.size() - 1).name);
		fileField.setText(world ? "background-sentinel2.jpg" : "background.jpg");
		suggestResolution();
	}

	/** the finest pixels the source has, unless the image would be larger than MAX_PIXELS */
	private void suggestResolution()
	{
		Imagery.Source s = source();
		double finest = s == null ? 0.25 : s.resolution;
		double margin = number(marginField, terrainMargin(editorFrame));
		double width = extent[2] - extent[0] + 2 * margin, height = extent[3] - extent[1] + 2 * margin;
		double res = Math.max(finest, Math.max(width, height) / MAX_PIXELS);
		resolutionField.setText(String.format(Locale.US, "%.2f", Math.ceil(res * 100) / 100));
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
		final double left = extent[0] - margin, right = extent[2] + margin, bottom = extent[1] - margin, top = extent[3] + margin;
		final int width = (int) Math.ceil((right - left) / res), height = (int) Math.ceil((top - bottom) / res);
		if (width > 2 * MAX_PIXELS || height > 2 * MAX_PIXELS)
		{
			info.setText(String.format(Locale.US, "<html><div width=320 style='color:#a32d2d'>%d by %d pixels is too large: make the pixels larger.</div></html>",
				width, height));
			return;
		}
		String name = fileField.getText().trim();
		if (name.isEmpty())
			name = "background.jpg";
		if (!name.toLowerCase(Locale.ROOT).endsWith(".jpg") && !name.toLowerCase(Locale.ROOT).endsWith(".jpeg"))
			name += ".jpg";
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
			ownProjection = ownProjection(ownFile);
			if (ownProjection == null)
			{
				stop("Its .prj isn't one the editor knows: choose its coordinates.");
				return;
			}
		}
		else
			ownProjection = null;

		// the area on the earth: the corners of the editor's rectangle
		double south = 90, north = -90, west = 180, east = -180;
		for (double[] corner : new double[][] { { left, bottom }, { left, top }, { right, bottom }, { right, top } })
		{
			double[] ll = frame.latLon(corner[0], corner[1]);
			south = Math.min(south, ll[0]);
			north = Math.max(north, ll[0]);
			west = Math.min(west, ll[1]);
			east = Math.max(east, ll[1]);
		}
		final double s0 = south, n0 = north, w0 = west, e0 = east;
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
				Imagery.Picture picture;
				String credit;
				if (s == null)
				{
					BufferedImage image = ImageIO.read(ownFile);
					if (image == null)
						throw new IOException("can't read " + ownFile.getName());
					picture = new Imagery.Picture(image, ownProjection, Imagery.readWorldFile(Imagery.worldFileFor(ownFile)));
					credit = null;
				}
				else
				{
					picture = s.fetch(s0, w0, n0, e0, res, new Imagery.Progress()
					{
						@Override
						public boolean done(int count, int of)
						{
							// stopped: another download may be showing its progress now
							if (isCancelled())
								return false;
							pieces = count;
							piecesOf = of;
							bytes = -1;
							return !isCancelled();
						}

						@Override
						public void received(long b, int a)
						{
							if (isCancelled())
								return;
							if (bytes < 0 && pieces == 0)
								setStage("Downloading from " + s.name);
							bytes = b;
							attempt = a;
						}
					});
					credit = s.credit;
				}
				if (isCancelled())
					return null;
				setStage("Turning it to the track");
				BufferedImage image = Imagery.warp(picture, frame, left, top, res, width, height, credit);
				if (isCancelled())
					return null;
				setStage("Saving " + out.getName());
				Imagery.writeJpeg(image, out);
				return image;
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
					info.setText("<html><div width=320>Stopped.</div></html>");
					return;
				}
				try
				{
					get();
					apply(fileName, left, top, res);
					// (the picture and where it is are kept, in the track's folder and the project)
					utils.undo.Undo.addReproducible(undo.finish(), null);
					info.setText(String.format(Locale.US, "<html><div width=320 style='color:#3b6d11'>Saved %s, %d by %d pixels of %.2f m: "
						+ "it's the 2D view's background (Properties > Image).</div></html>", fileName, width, height, res));
				}
				catch (InterruptedException | ExecutionException e)
				{
					Throwable t = e.getCause() != null ? e.getCause() : e;
					stop("Can't get the image: " + (t.getMessage() == null ? t.toString() : t.getMessage()));
				}
			}
		};
		worker.execute();
	}

	/** the bar and the clock away, the button back */
	private void endProgress()
	{
		if (clock != null)
			clock.stop();
		bar.setIndeterminate(false);
		barCards.show(barCard, "idle");
		getButton.setText("Get image");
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

	private Imagery.Projection ownProjection(File image)
	{
		switch (projectionCombo.getSelectedIndex())
		{
			case 0:
				return Imagery.projectionFor(image, new StringBuilder());
			case 1:
				return Imagery.LAT_LON;
			case 2:
				return Imagery.WEB_MERCATOR;
			case 3:
				int zone = (int) Math.floor((lon0 + 180) / 6) + 1;
				return Imagery.utm(Math.max(1, Math.min(60, zone)), lat0 < 0);
			default:
				return Imagery.RD_NEW;
		}
	}

	/** makes the saved image the background: its top left at left, top (editor m) */
	private void apply(String fileName, double left, double top, double res)
	{
		apply(editorFrame, fileName, left, top, res);
	}

	/** makes an image saved in the track's folder the background: its top left at left, top (editor m), res m a pixel */
	static void apply(EditorFrame editorFrame, String fileName, double left, double top, double res)
	{
		Properties properties = Properties.getInstance();
		// the view places the image's top left at the first segment's first point plus the offset
		Point3D first = editorFrame.getTrackData().getSegments().get(0).getPoints()[0];
		// the view loads it by name, and Java keeps images by name: forget the old one
		java.awt.Toolkit.getDefaultToolkit().getImage(new File(properties.getPath(), fileName).getPath()).flush();
		properties.setImage(fileName);
		properties.setImageScale(res);
		properties.setImgOffset(new EditorPoint(left - first.x, top - first.y));
		// placed where it is on the earth: locked, so a drag can't move it off
		properties.setImageLocked(true);
		editorFrame.documentIsModified = true;
		editorFrame.getCircuitView().setBackgroundImage(fileName);
	}
}
