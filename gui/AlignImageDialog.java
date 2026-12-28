package gui;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.imageio.ImageIO;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;

import utils.Properties;
import utils.circuit.Point3D;
import utils.circuit.Segment;
import utils.geo.Imagery;

/**
 * Places a picture of the circuit (a screenshot, a scanned map, a photo without
 * a world file) under the track by matching points: a spot clicked on the
 * picture and the same spot clicked on the track, two pairs or more. Their best
 * fit (scale, turn and shift) turns and scales the picture to the editor's frame,
 * and it's saved as the 2D view's background, like Get Background Image's.
 */
public final class AlignImageDialog extends JDialog
{
	private static final long	serialVersionUID	= 1L;
	private static final Color	PAIR				= new Color(0xD8, 0x5A, 0x30);
	private static final Color	PENDING				= new Color(0x18, 0x5F, 0xA5);
	/** the selected marker: magenta shows on grass, tarmac, sand and white */
	private static final Color	SELECTED			= new Color(0xE0, 0x1E, 0x8C);
	private static final int	MAX_PIXELS			= 4096;

	/** a spot on the picture (its pixels, y down) and the same on the track (editor m, y up); null for not yet */
	private static final class Pair
	{
		double[]	image, track;

		boolean complete()
		{
			return image != null && track != null;
		}
	}

	private final EditorFrame		editorFrame;
	private final List<Pair>		pairs			= new ArrayList<Pair>();
	/** the selected marker: its pair, and on the picture or the track */
	private int						selected		= -1;
	private boolean					selectedOnImage	= true;

	private BufferedImage			image;
	private File					imageFile;
	/** the picture's pixels to the editor's frame, from two pairs or more; null before */
	private AffineTransform			fit;
	private double[]				offBy			= new double[0];

	private final JTextField		fileField		= new JTextField(28);
	private final View				imageView		= new View(false);
	private final View				trackView		= new View(true);
	private final JLabel			status			= new JLabel(" ");
	private final JSlider			overlay			= new JSlider(0, 100, 45);
	private final JCheckBox			magnifier		= new JCheckBox("Magnifier", true);
	private final JToggleButton		onePanel		= new JToggleButton("One panel");
	private final JToggleButton		fillScreen		= new JToggleButton("Fill screen");
	private final JButton			fitButton		= new JButton("Fit");
	private final JCheckBox			roadOnly		= new JCheckBox("Road only", Properties.getInstance().isRoadOnly());
	/** where the dialog was before it filled the screen */
	private java.awt.Rectangle		normalBounds;
	private final JTextField		saveField		= new JTextField("background.jpg", 14);
	private final JButton			saveButton		= new JButton("Save as background");
	private final PairModel			model			= new PairModel();
	private final JTable			table			= new JTable(model);
	private final JPanel			views			= new JPanel(new CardLayout());
	private final JSplitPane		split;
	private final JPanel			single			= new JPanel(new BorderLayout());
	private boolean					showingImage	= true;

	public AlignImageDialog(EditorFrame editorFrame)
	{
		this(editorFrame, editorFrame);
	}

	/** with another owner window (a test's) */
	AlignImageDialog(java.awt.Window owner, EditorFrame editorFrame)
	{
		super(owner, "Align Background Image", ModalityType.APPLICATION_MODAL);
		this.editorFrame = editorFrame;
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);

		JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
		top.add(new JLabel("Image"));
		top.add(fileField);
		JButton browse = new JButton("Browse...");
		top.add(browse);
		top.add(magnifier);
		top.add(onePanel);
		fillScreen.setToolTipText("The whole screen, for clicking accurately (F11); again for the size it was");
		top.add(fillScreen);
		fitButton.setToolTipText("Show all of your image and all of the track again");
		top.add(fitButton);
		roadOnly.setToolTipText("Draw only the road, not the borders, sides and barriers (Properties > Image > Road Only)");
		top.add(roadOnly);
		top.add(new JLabel("   Image over the track"));
		overlay.setPreferredSize(new Dimension(120, overlay.getPreferredSize().height));
		top.add(overlay);

		split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, titled(imageView, "Your image: click a spot you can recognize"),
			titled(trackView, "The track: click the same spot"));
		split.setResizeWeight(0.5);
		views.add(split, "both");
		views.add(single, "one");

		table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		table.getColumnModel().getColumn(0).setMaxWidth(30);
		table.getColumnModel().getColumn(1).setPreferredWidth(170);
		table.getColumnModel().getColumn(2).setPreferredWidth(170);
		table.getColumnModel().getColumn(3).setPreferredWidth(80);
		table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
		JScrollPane tableScroll = new JScrollPane(table);
		tableScroll.setPreferredSize(new Dimension(500, 110));
		JButton delete = new JButton("Delete pair");
		JPanel tableButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
		tableButtons.add(delete);
		tableButtons.add(status);
		JPanel bottom = new JPanel(new BorderLayout(0, 4));
		bottom.add(tableScroll, BorderLayout.CENTER);
		bottom.add(tableButtons, BorderLayout.SOUTH);
		JPanel save = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
		save.add(new JLabel("Save as"));
		save.add(saveField);
		save.add(new JLabel("in the track's folder"));
		JButton close = new JButton("Close");
		save.add(close);
		save.add(saveButton);
		JPanel south = new JPanel(new BorderLayout());
		south.add(bottom, BorderLayout.CENTER);
		south.add(save, BorderLayout.SOUTH);
		JLabel help = new JLabel("Wheel: zoom.  Drag: pan, or move a marker.  Arrow keys: nudge the selected marker a pixel.  Tab: the other panel (One panel).");
		help.setFont(help.getFont().deriveFont(Font.PLAIN, help.getFont().getSize2D() - 1));
		south.add(help, BorderLayout.NORTH);

		JPanel content = new JPanel(new BorderLayout(0, 4));
		content.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
		content.add(top, BorderLayout.NORTH);
		content.add(views, BorderLayout.CENTER);
		content.add(south, BorderLayout.SOUTH);
		setContentPane(content);

		browse.addActionListener(e -> browse());
		fileField.addActionListener(e -> open(new File(fileField.getText().trim())));
		magnifier.addActionListener(e -> repaint());
		onePanel.addActionListener(e -> layoutViews());
		fillScreen.addActionListener(e -> fillScreen(fillScreen.isSelected()));
		roadOnly.addActionListener(e -> {
			// the same setting as Properties > Image's: the 2D view follows it too
			if (Properties.getInstance().isRoadOnly() != roadOnly.isSelected())
			{
				Properties.getInstance().setRoadOnly(roadOnly.isSelected());
				editorFrame.documentIsModified = true;
				if (editorFrame.getCircuitView() != null)
					editorFrame.getCircuitView().repaint();
			}
			trackView.repaint();
		});
		fitButton.addActionListener(e -> {
			if (image != null)
				imageView.fitTo(new double[] { 0, 0, image.getWidth(), image.getHeight() });
			trackView.fitTo(trackBounds());
		});
		overlay.addChangeListener(e -> trackView.repaint());
		delete.addActionListener(e -> deleteSelected());
		close.addActionListener(e -> dispose());
		saveButton.addActionListener(e -> save());
		table.getSelectionModel().addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting() && table.getSelectedRow() >= 0)
			{
				selected = table.getSelectedRow();
				repaint();
			}
		});

		JComponent root = getRootPane();
		bind(root, "LEFT", () -> nudge(-1, 0));
		bind(root, "RIGHT", () -> nudge(1, 0));
		bind(root, "UP", () -> nudge(0, -1));
		bind(root, "DOWN", () -> nudge(0, 1));
		bind(root, "DELETE", this::deleteSelected);
		bind(root, "F11", () -> {
			fillScreen.setSelected(!fillScreen.isSelected());
			fillScreen(fillScreen.isSelected());
		});
		bind(root, "TAB", () -> {
			if (onePanel.isSelected())
			{
				showingImage = !showingImage;
				layoutViews();
			}
		});
		setFocusTraversalKeysEnabled(false);

		trackView.fitTo(trackBounds());
		updateFit();
		// the picture and points of the last time, kept in the track's folder
		loadPoints();
		// where it was last time (the editor keeps it in its preferences, like the
		// other dialogs), filling the screen if it was; else most of the screen
		utils.Project project = editorFrame.getProject();
		java.awt.Rectangle last = project == null || project.getAlignImageDialogWidth() <= 0 || project.getAlignImageDialogHeight() <= 0 ? null
			: new java.awt.Rectangle(project.getAlignImageDialogX(), project.getAlignImageDialogY(), project.getAlignImageDialogWidth(),
				project.getAlignImageDialogHeight());
		if (last != null && OsmFeaturesDialog.onScreen(last))
			setBounds(last);
		else
		{
			java.awt.Rectangle screen = usableScreen();
			setSize(Math.min(1400, screen.width * 9 / 10), Math.min(950, screen.height * 9 / 10));
			setLocationRelativeTo(getOwner());
		}
		// a dialog that can fill the screen, for clicking accurately
		setResizable(true);
		if (project != null && project.isAlignImageDialogFilled())
		{
			fillScreen.setSelected(true);
			fillScreen(true);
		}
	}

	/** the screen the dialog is on, without the task bar */
	private java.awt.Rectangle usableScreen()
	{
		java.awt.GraphicsConfiguration gc = getOwner() != null && getOwner().getGraphicsConfiguration() != null
			? getOwner().getGraphicsConfiguration()
			: java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
		java.awt.Rectangle r = gc.getBounds();
		java.awt.Insets in = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(gc);
		return new java.awt.Rectangle(r.x + in.left, r.y + in.top, r.width - in.left - in.right, r.height - in.top - in.bottom);
	}

	/** a dialog can't be maximized on Windows: fills the screen itself, or goes back to its size */
	private void fillScreen(boolean fill)
	{
		if (fill)
		{
			normalBounds = getBounds();
			// the screen its middle is on (before it's shown, Java may only know the main one)
			java.awt.GraphicsConfiguration gc = getGraphicsConfiguration();
			java.awt.Point middle = new java.awt.Point(normalBounds.x + normalBounds.width / 2, normalBounds.y + normalBounds.height / 2);
			for (java.awt.GraphicsDevice d : java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
				if (d.getDefaultConfiguration().getBounds().contains(middle))
					gc = d.getDefaultConfiguration();
			java.awt.Rectangle r = gc.getBounds();
			java.awt.Insets in = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(gc);
			setBounds(r.x + in.left, r.y + in.top, r.width - in.left - in.right, r.height - in.top - in.bottom);
		}
		else if (normalBounds != null)
			setBounds(normalBounds);
		validate();
	}

	private static JPanel titled(JComponent view, String title)
	{
		JPanel p = new JPanel(new BorderLayout());
		JLabel l = new JLabel(title);
		l.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
		p.add(l, BorderLayout.NORTH);
		p.add(view, BorderLayout.CENTER);
		view.setBorder(BorderFactory.createLineBorder(Color.GRAY));
		return p;
	}

	private void bind(JComponent c, String key, Runnable action)
	{
		c.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), key);
		c.getActionMap().put(key, new AbstractAction()
		{
			private static final long serialVersionUID = 1L;

			@Override
			public void actionPerformed(java.awt.event.ActionEvent e)
			{
				// keys typed in a field are the field's
				if (getFocusOwner() instanceof JTextField && !"TAB".equals(key))
					return;
				action.run();
			}
		});
	}

	private void layoutViews()
	{
		CardLayout cards = (CardLayout) views.getLayout();
		if (onePanel.isSelected())
		{
			single.removeAll();
			single.add(titled(showingImage ? imageView : trackView, showingImage ? "Your image (Tab: the track)" : "The track (Tab: your image)"),
				BorderLayout.CENTER);
			cards.show(views, "one");
		}
		else
		{
			split.setLeftComponent(titled(imageView, "Your image: click a spot you can recognize"));
			split.setRightComponent(titled(trackView, "The track: click the same spot"));
			cards.show(views, "both");
		}
		views.revalidate();
		views.repaint();
	}

	private void browse()
	{
		JFileChooser fc = new JFileChooser();
		fc.setDialogTitle("A picture of the circuit");
		fc.setFileFilter(new FileNameExtensionFilter("PNG, JPEG, GIF or BMP", "png", "jpg", "jpeg", "gif", "bmp"));
		String path = Properties.getInstance().getPath();
		if (imageFile != null)
			fc.setCurrentDirectory(imageFile.getParentFile());
		else if (path != null && !path.isEmpty())
			fc.setCurrentDirectory(new File(path));
		if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
			open(fc.getSelectedFile());
	}

	/** shows the picture; the pairs are kept, as the same picture may be opened again */
	public void open(File f)
	{
		BufferedImage read;
		try
		{
			read = ImageIO.read(f);
		}
		catch (IOException e)
		{
			read = null;
		}
		if (read == null)
		{
			JOptionPane.showMessageDialog(this, "Can't read " + f.getName() + " as a picture.", "Align Background Image", JOptionPane.ERROR_MESSAGE);
			return;
		}
		boolean same = f.equals(imageFile);
		image = read;
		imageFile = f;
		fileField.setText(f.getPath());
		if (!same)
		{
			pairs.clear();
			selected = -1;
		}
		imageView.fitTo(new double[] { 0, 0, image.getWidth(), image.getHeight() });
		updateFit();
	}

	/** keeps the points, and where it is and how big, however the dialog closes */
	@Override
	public void dispose()
	{
		savePoints();
		utils.Project project = editorFrame.getProject();
		if (project != null && isShowing())
		{
			// its own size when it fills the screen, to go back to
			boolean filled = fillScreen.isSelected() && normalBounds != null;
			java.awt.Rectangle r = filled ? normalBounds : getBounds();
			project.setAlignImageDialogX(r.x);
			project.setAlignImageDialogY(r.y);
			project.setAlignImageDialogWidth(r.width);
			project.setAlignImageDialogHeight(r.height);
			project.setAlignImageDialogFilled(filled);
		}
		super.dispose();
	}

	/**
	 * Keeps the picture and its points in the project, saved with the track, to go
	 * on with them next time. The picture goes by its name when it's in the track's
	 * folder, so the folder can move.
	 */
	void savePoints()
	{
		if (imageFile == null)
			return;
		Properties properties = Properties.getInstance();
		File folder = properties.getPath() == null ? null : new File(properties.getPath()).getAbsoluteFile();
		File parent = imageFile.getAbsoluteFile().getParentFile();
		String path = folder != null && folder.equals(parent) ? imageFile.getName() : imageFile.getAbsolutePath();
		StringBuilder s = new StringBuilder();
		for (Pair p : pairs)
		{
			if (s.length() > 0)
				s.append("; ");
			s.append(p.image == null ? "- -" : String.format(Locale.US, "%.3f %.3f", p.image[0], p.image[1])).append(' ')
				.append(p.track == null ? "- -" : String.format(Locale.US, "%.4f %.4f", p.track[0], p.track[1]));
		}
		String points = s.toString();
		if (path.equals(properties.getAlignImage()) && points.equals(properties.getAlignPoints()))
			return;
		properties.setAlignImage(path);
		properties.setAlignPoints(points);
		editorFrame.documentIsModified = true;
	}

	/** the picture and points kept in the project, if there are */
	void loadPoints()
	{
		Properties properties = Properties.getInstance();
		String name = properties.getAlignImage();
		if (name == null || name.trim().isEmpty())
			return;
		List<Pair> loaded = new ArrayList<Pair>();
		try
		{
			for (String pair : properties.getAlignPoints().split(";"))
			{
				String[] v = pair.trim().split("\\s+");
				if (v.length != 4)
					continue;
				Pair p = new Pair();
				p.image = "-".equals(v[0]) ? null : new double[] { Double.parseDouble(v[0]), Double.parseDouble(v[1]) };
				p.track = "-".equals(v[2]) ? null : new double[] { Double.parseDouble(v[2]), Double.parseDouble(v[3]) };
				if (p.image != null || p.track != null)
					loaded.add(p);
			}
		}
		catch (NumberFormatException e)
		{
			status.setText("The project's matching points can't be read: " + e.getMessage());
			return;
		}
		File picture = new File(name.trim());
		if (!picture.isAbsolute() && properties.getPath() != null)
			picture = new File(properties.getPath(), picture.getPath());
		if (!picture.isFile())
		{
			fileField.setText(picture.getPath());
			status.setText("The picture of the last time, " + picture.getName() + ", isn't there any more.");
			return;
		}
		open(picture);
		pairs.clear();
		pairs.addAll(loaded);
		selected = pairs.size() - 1;
		updateFit();
	}

	/** the track's extent, m: left, bottom, right, top */
	private double[] trackBounds()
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
		if (minX > maxX)
			return new double[] { -100, -100, 100, 100 };
		return new double[] { minX, minY, maxX, maxY };
	}

	/** a click on a view: one end of a pair */
	private void clicked(boolean onImage, double x, double y)
	{
		if (onImage && image == null)
			return;
		double[] p = { x, y };
		// the last pair still waiting for this end, or a new pair
		Pair last = pairs.isEmpty() ? null : pairs.get(pairs.size() - 1);
		if (last != null && !last.complete() && (onImage ? last.image == null : last.track == null))
		{
			if (onImage)
				last.image = p;
			else
				last.track = p;
		}
		else
		{
			Pair pair = new Pair();
			if (onImage)
				pair.image = p;
			else
				pair.track = p;
			pairs.add(pair);
		}
		selected = pairs.size() - 1;
		selectedOnImage = onImage;
		// one panel: on to the other side for the pair's other end
		if (onePanel.isSelected() && !pairs.get(selected).complete())
		{
			showingImage = !onImage;
			layoutViews();
		}
		updateFit();
	}

	private void nudge(int dx, int dy)
	{
		if (selected < 0 || selected >= pairs.size())
			return;
		View v = selectedOnImage ? imageView : trackView;
		double[] p = selectedOnImage ? pairs.get(selected).image : pairs.get(selected).track;
		if (p == null)
			return;
		// a screen pixel
		p[0] += dx / v.scale;
		p[1] += (v.flipY ? -dy : dy) / v.scale;
		updateFit();
	}

	private void deleteSelected()
	{
		if (selected < 0 || selected >= pairs.size())
			return;
		pairs.remove(selected);
		selected = Math.min(selected, pairs.size() - 1);
		updateFit();
	}

	/** the best fit of the complete pairs, and how far off each is */
	private void updateFit()
	{
		List<Pair> complete = new ArrayList<Pair>();
		for (Pair p : pairs)
			if (p.complete())
				complete.add(p);
		fit = complete.size() >= 2 ? similarity(complete) : null;
		offBy = new double[pairs.size()];
		double worst = 0;
		for (int i = 0; i < pairs.size(); i++)
		{
			Pair p = pairs.get(i);
			offBy[i] = Double.NaN;
			if (fit != null && p.complete())
			{
				double[] q = new double[2];
				fit.transform(p.image, 0, q, 0, 1);
				offBy[i] = Math.hypot(q[0] - p.track[0], q[1] - p.track[1]);
				worst = Math.max(worst, offBy[i]);
			}
		}
		if (image == null)
			status.setText("Open a picture of the circuit.");
		else if (fit == null)
			status.setText(complete.isEmpty() ? "Click a spot on your image, then the same spot on the track."
				: "One pair: one more fixes the scale and turn.");
		else
		{
			double scale = Math.hypot(fit.getScaleX(), fit.getShearY());
			double turn = Math.toDegrees(Math.atan2(fit.getShearY(), fit.getScaleX()));
			String agree = complete.size() == 2 ? "add a third pair to check them"
				: String.format(Locale.US, "they agree within %.1f m", worst);
			status.setText(String.format(Locale.US, "<html>%d pairs: %.2f m a pixel, turned %.1f\u00b0; %s.</html>", complete.size(), scale, turn, agree)
				.replace("<html>", worst > 3 ? "<html><span style='color:#a32d2d'>" : "<html>"));
		}
		saveButton.setEnabled(fit != null);
		model.fireTableDataChanged();
		if (selected >= 0 && selected < pairs.size())
			table.getSelectionModel().setSelectionInterval(selected, selected);
		repaint();
	}

	/**
	 * @return the picture's pixels (x right, y down) to the editor's frame (y up):
	 *         the least squares turn, scale and shift (no mirroring, as the
	 *         picture's y runs down and the editor's up)
	 */
	static AffineTransform similarity(List<Pair> pairs)
	{
		int n = pairs.size();
		double mpx = 0, mpy = 0, mqx = 0, mqy = 0;
		for (Pair p : pairs)
		{
			mpx += p.image[0];
			mpy += -p.image[1];
			mqx += p.track[0];
			mqy += p.track[1];
		}
		mpx /= n;
		mpy /= n;
		mqx /= n;
		mqy /= n;
		double sxx = 0, sxy = 0, saa = 0;
		for (Pair p : pairs)
		{
			double ax = p.image[0] - mpx, ay = -p.image[1] - mpy, bx = p.track[0] - mqx, by = p.track[1] - mqy;
			sxx += ax * bx + ay * by;
			sxy += ax * by - ay * bx;
			saa += ax * ax + ay * ay;
		}
		if (!(saa > 0))
			return null;
		double theta = Math.atan2(sxy, sxx), s = Math.hypot(sxx, sxy) / saa;
		double c = s * Math.cos(theta), si = s * Math.sin(theta);
		// x = c px - si py + tx, y = si px + c py + ty with py = -row
		double tx = mqx - (c * mpx - si * mpy), ty = mqy - (si * mpx + c * mpy);
		return new AffineTransform(c, si, si, -c, tx, ty);
	}

	/** turns and scales the picture to the editor's frame, saves it and makes it the background */
	private void save()
	{
		if (fit == null || image == null)
			return;
		double scale = Math.hypot(fit.getScaleX(), fit.getShearY());
		// the picture's corners in the editor's frame
		double[] corners = { 0, 0, image.getWidth(), 0, 0, image.getHeight(), image.getWidth(), image.getHeight() };
		double[] e = new double[8];
		fit.transform(corners, 0, e, 0, 4);
		double left = Math.min(Math.min(e[0], e[2]), Math.min(e[4], e[6])), right = Math.max(Math.max(e[0], e[2]), Math.max(e[4], e[6]));
		double bottom = Math.min(Math.min(e[1], e[3]), Math.min(e[5], e[7])), top = Math.max(Math.max(e[1], e[3]), Math.max(e[5], e[7]));
		double res = Math.max(scale, Math.max(right - left, top - bottom) / MAX_PIXELS);
		int w = (int) Math.ceil((right - left) / res), h = (int) Math.ceil((top - bottom) / res);
		AffineTransform toImage;
		try
		{
			toImage = fit.createInverse();
		}
		catch (java.awt.geom.NoninvertibleTransformException ex)
		{
			return;
		}
		BufferedImage out = warp(image, toImage, left, top, res, w, h);
		String name = saveField.getText().trim();
		if (name.isEmpty())
			name = "background.jpg";
		if (!name.toLowerCase(Locale.ROOT).matches(".*\\.jpe?g"))
			name += ".jpg";
		File file = new File(Properties.getInstance().getPath(), name);
		// the image as it is, and the file the aligned one replaces, for Undo
		utils.undo.UndoBackgroundImage undo = new utils.undo.UndoBackgroundImage(editorFrame, file, "aligning the background image");
		try
		{
			Imagery.writeJpeg(out, file);
		}
		catch (IOException ex)
		{
			JOptionPane.showMessageDialog(this, "Can't save " + file + ":\n" + ex.getMessage(), "Align Background Image", JOptionPane.ERROR_MESSAGE);
			return;
		}
		BackgroundImageDialog.apply(editorFrame, name, left, top, res);
		utils.undo.Undo.addReproducible(undo.finish(), null);
		savePoints();
		JOptionPane.showMessageDialog(this, String.format(Locale.US, "Saved %s, %d by %d pixels of %.2f m: it's the 2D view's background.", name, w, h, res),
			"Align Background Image", JOptionPane.INFORMATION_MESSAGE);
	}

	/**
	 * @return the picture in the editor's frame: left, top (m), res m a pixel, w by
	 *         h pixels; toImage takes the editor's frame to the picture's pixels
	 */
	static BufferedImage warp(BufferedImage image, AffineTransform toImage, double left, double top, double res, int w, int h)
	{
		BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		double[] p = new double[2];
		for (int row = 0; row < h; row++)
			for (int col = 0; col < w; col++)
			{
				p[0] = left + (col + 0.5) * res;
				p[1] = top - (row + 0.5) * res;
				toImage.transform(p, 0, p, 0, 1);
				// pixel centers at whole numbers
				int c = Imagery.bilinear(image, p[0] - 0.5, p[1] - 0.5);
				out.setRGB(col, row, c < 0 ? 0x555555 : c);
			}
		return out;
	}

	private final class PairModel extends AbstractTableModel
	{
		private static final long	serialVersionUID	= 1L;
		private final String[]		names				= { "#", "On the image (px)", "On the track (m)", "Off by" };

		@Override
		public int getRowCount()
		{
			return pairs.size();
		}

		@Override
		public int getColumnCount()
		{
			return names.length;
		}

		@Override
		public String getColumnName(int c)
		{
			return names[c];
		}

		@Override
		public Object getValueAt(int r, int c)
		{
			Pair p = pairs.get(r);
			switch (c)
			{
				case 0:
					return r + 1;
				case 1:
					return p.image == null ? "click on your image..." : String.format(Locale.US, "%.1f, %.1f", p.image[0], p.image[1]);
				case 2:
					return p.track == null ? "click on the track..." : String.format(Locale.US, "%.2f, %.2f", p.track[0], p.track[1]);
				default:
					return r < offBy.length && !Double.isNaN(offBy[r]) ? String.format(Locale.US, "%.2f m", offBy[r]) : "";
			}
		}
	}

	/**
	 * A zoomable view of the picture (its pixels, y down) or the track (editor m, y
	 * up), with the pairs' markers: the wheel zooms about the cursor, a drag pans
	 * or moves a marker, a click places one.
	 */
	private final class View extends JPanel
	{
		private static final long	serialVersionUID	= 1L;
		final boolean				flipY;
		/** screen pixels a unit, and the unit at the center */
		double						scale				= 1, cx, cy;
		private int					mouseX = -1, mouseY = -1;
		/** what was fitted (left, top or bottom, right, ...), while the view hasn't been zoomed or panned since; else null */
		private double[]			fitted;
		/** the size the scale was for */
		private int					lastW, lastH;

		View(boolean track)
		{
			this.flipY = track;
			setBackground(track ? new Color(0xF1, 0xEF, 0xE8) : new Color(0x2C, 0x2C, 0x2A));
			setPreferredSize(new Dimension(500, 450));
			MouseAdapter mouse = new MouseAdapter()
			{
				private int		pressX, pressY, lastX, lastY;
				private boolean	dragged;
				/** the marker being moved: its pair, or -1 */
				private int		moving	= -1;

				@Override
				public void mousePressed(MouseEvent e)
				{
					pressX = lastX = e.getX();
					pressY = lastY = e.getY();
					dragged = false;
					moving = markerAt(e.getX(), e.getY());
					if (moving >= 0)
					{
						selected = moving;
						selectedOnImage = !flipY;
						updateFit();
					}
				}

				@Override
				public void mouseDragged(MouseEvent e)
				{
					if (Math.abs(e.getX() - pressX) + Math.abs(e.getY() - pressY) > 3)
						dragged = true;
					if (moving >= 0 && SwingUtilities.isLeftMouseButton(e))
					{
						double[] w = toWorld(e.getX(), e.getY());
						double[] p = flipY ? pairs.get(moving).track : pairs.get(moving).image;
						p[0] = w[0];
						p[1] = w[1];
						updateFit();
					}
					else
					{
						cx -= (e.getX() - lastX) / scale;
						cy -= (flipY ? -(e.getY() - lastY) : e.getY() - lastY) / scale;
						fitted = null;
					}
					lastX = e.getX();
					lastY = e.getY();
					mouseX = e.getX();
					mouseY = e.getY();
					repaint();
				}

				@Override
				public void mouseReleased(MouseEvent e)
				{
					if (!dragged && moving < 0 && SwingUtilities.isLeftMouseButton(e))
					{
						double[] w = toWorld(e.getX(), e.getY());
						clicked(!flipY, w[0], w[1]);
					}
					moving = -1;
				}

				@Override
				public void mouseMoved(MouseEvent e)
				{
					mouseX = e.getX();
					mouseY = e.getY();
					if (magnifier.isSelected())
						repaint();
				}

				@Override
				public void mouseExited(MouseEvent e)
				{
					mouseX = mouseY = -1;
					repaint();
				}

				@Override
				public void mouseWheelMoved(MouseWheelEvent e)
				{
					double[] before = toWorld(e.getX(), e.getY());
					scale *= Math.pow(1.25, -e.getPreciseWheelRotation());
					fitted = null;
					scale = Math.max(1e-4, Math.min(200, scale));
					double[] after = toWorld(e.getX(), e.getY());
					cx += before[0] - after[0];
					cy += before[1] - after[1];
					repaint();
				}
			};
			addMouseListener(mouse);
			addMouseMotionListener(mouse);
			addMouseWheelListener(mouse);
			// a larger view shows the same, larger: what was fitted fitted again, or
			// the view zoomed with the size
			addComponentListener(new java.awt.event.ComponentAdapter()
			{
				@Override
				public void componentResized(java.awt.event.ComponentEvent e)
				{
					int w = getWidth(), h = getHeight();
					if (w <= 0 || h <= 0)
						return;
					if (fitted != null)
						fitTo(fitted);
					else if (lastW > 0 && lastH > 0)
						scale *= Math.min((double) w / lastW, (double) h / lastH);
					lastW = w;
					lastH = h;
					repaint();
				}
			});
		}

		void fitTo(double[] box)
		{
			fitted = box;
			if (getWidth() > 0 && getHeight() > 0)
			{
				lastW = getWidth();
				lastH = getHeight();
			}
			int w = Math.max(100, getWidth() > 0 ? getWidth() : 500), h = Math.max(100, getHeight() > 0 ? getHeight() : 450);
			cx = (box[0] + box[2]) / 2;
			cy = (box[1] + box[3]) / 2;
			scale = 0.92 * Math.min(w / Math.max(1e-6, box[2] - box[0]), h / Math.max(1e-6, box[3] - box[1]));
			repaint();
		}

		double[] toWorld(double sx, double sy)
		{
			return new double[] { cx + (sx - getWidth() / 2.0) / scale, cy + (flipY ? -1 : 1) * (sy - getHeight() / 2.0) / scale };
		}

		double[] toScreen(double wx, double wy)
		{
			return new double[] { getWidth() / 2.0 + (wx - cx) * scale, getHeight() / 2.0 + (flipY ? -1 : 1) * (wy - cy) * scale };
		}

		/** @return the pair whose marker on this view is under the screen point, or -1 */
		int markerAt(int x, int y)
		{
			for (int i = pairs.size() - 1; i >= 0; i--)
			{
				double[] p = flipY ? pairs.get(i).track : pairs.get(i).image;
				if (p == null)
					continue;
				double[] s = toScreen(p[0], p[1]);
				if (Math.hypot(s[0] - x, s[1] - y) <= 9)
					return i;
			}
			return -1;
		}

		@Override
		protected void paintComponent(Graphics g0)
		{
			super.paintComponent(g0);
			Graphics2D g = (Graphics2D) g0.create();
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			drawScene(g, worldTransform(getWidth() / 2.0, getHeight() / 2.0, cx, cy, scale), scale);
			drawMarkers(g);
			if (magnifier.isSelected() && mouseX >= 0)
				drawMagnifier(g);
			g.dispose();
		}

		private AffineTransform worldTransform(double screenX, double screenY, double worldX, double worldY, double s)
		{
			AffineTransform t = new AffineTransform();
			t.translate(screenX, screenY);
			t.scale(s, flipY ? -s : s);
			t.translate(-worldX, -worldY);
			return t;
		}

		/** the picture, or the track (with the picture faintly under it once it's placed) */
		private void drawScene(Graphics2D g, AffineTransform toScreen, double s)
		{
			Graphics2D w = (Graphics2D) g.create();
			w.transform(toScreen);
			if (!flipY)
			{
				if (image != null)
				{
					// pixels sharp when zoomed in, so a click can find one
					w.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
						s >= 1.5 ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
					w.drawImage(image, 0, 0, null);
				}
			}
			else
			{
				if (fit != null && image != null && overlay.getValue() > 0)
				{
					Graphics2D o = (Graphics2D) w.create();
					o.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, overlay.getValue() / 100f));
					o.drawImage(image, fit, null);
					o.dispose();
				}
				drawTrack(w, s);
			}
			w.dispose();
		}

		private void drawTrack(Graphics2D w, double s)
		{
			float px = (float) (1 / s);
			Color road = new Color(0x44, 0x44, 0x41, fit != null && overlay.getValue() > 0 ? 70 : 150);
			for (Segment seg : editorFrame.getTrackData().getSegments())
			{
				Point3D[] p = seg.getPoints();
				if (p == null || seg.nbSteps <= 0)
					continue;
				int stride = p.length / seg.nbSteps;
				for (int step = 0; step < seg.nbSteps; step++)
					for (int q = 0; q < 7 && q * 4 + 3 < stride; q++)
					{
						int o = step * stride + q * 4;
						Path2D.Double quad = new Path2D.Double();
						quad.moveTo(p[o].x, p[o].y);
						for (int k = 1; k < 4; k++)
							quad.lineTo(p[o + k].x, p[o + k].y);
						quad.closePath();
						if (q > 0 && roadOnly.isSelected())
							break;
						if (q == 0)
						{
							w.setColor(road);
							w.fill(quad);
							w.setColor(new Color(0x18, 0x5F, 0xA5));
							w.setStroke(new BasicStroke(1.5f * px));
							w.draw(new java.awt.geom.Line2D.Double(p[o].x, p[o].y, p[o + 1].x, p[o + 1].y));
							w.draw(new java.awt.geom.Line2D.Double(p[o + 3].x, p[o + 3].y, p[o + 2].x, p[o + 2].y));
						}
						else
						{
							w.setColor(new Color(0x88, 0x87, 0x80, 120));
							w.setStroke(new BasicStroke(0.75f * px));
							w.draw(quad);
						}
					}
			}
		}

		private void drawMarkers(Graphics2D g)
		{
			g.setFont(g.getFont().deriveFont(Font.BOLD, 11f));
			FontMetrics fm = g.getFontMetrics();
			Pair last = pairs.isEmpty() ? null : pairs.get(pairs.size() - 1);
			for (int i = 0; i < pairs.size(); i++)
			{
				Pair pair = pairs.get(i);
				double[] p = flipY ? pair.track : pair.image;
				if (p == null)
					continue;
				double[] s = toScreen(p[0], p[1]);
				boolean pending = pair == last && !pair.complete();
				boolean isSelected = i == selected && selectedOnImage == !flipY;
				// a ring around the spot, its center clear, and the number beside it,
				// outlined black and white so they show on any background
				Color color = isSelected ? SELECTED : pending ? PENDING : PAIR;
				Shape[] parts = { new Ellipse2D.Double(s[0] - 7, s[1] - 7, 14, 14), new java.awt.geom.Line2D.Double(s[0] - 11, s[1], s[0] - 4, s[1]),
					new java.awt.geom.Line2D.Double(s[0] + 4, s[1], s[0] + 11, s[1]), new java.awt.geom.Line2D.Double(s[0], s[1] - 11, s[0], s[1] - 4),
					new java.awt.geom.Line2D.Double(s[0], s[1] + 4, s[0], s[1] + 11) };
				float width = isSelected ? 3f : 2f;
				outlined(g, parts, color, width);
				String label = Integer.toString(i + 1);
				int lw = fm.stringWidth(label) + 6;
				g.setColor(color);
				g.fillRoundRect((int) s[0] + 9, (int) s[1] - 20, lw, fm.getHeight(), 6, 6);
				g.setColor(Color.WHITE);
				g.setStroke(new BasicStroke(1f));
				g.drawRoundRect((int) s[0] + 9, (int) s[1] - 20, lw, fm.getHeight(), 6, 6);
				g.drawString(label, (int) s[0] + 12, (int) s[1] - 20 + fm.getAscent());
				// where the picture's spot lands on the track, once it's placed
				if (flipY && fit != null && pair.complete())
				{
					double[] q = new double[2];
					fit.transform(pair.image, 0, q, 0, 1);
					double[] sq = toScreen(q[0], q[1]);
					g.setColor(PAIR);
					g.setStroke(new BasicStroke(1f));
					g.draw(new java.awt.geom.Line2D.Double(s[0], s[1], sq[0], sq[1]));
					g.fill(new Ellipse2D.Double(sq[0] - 2.5, sq[1] - 2.5, 5, 5));
				}
			}
		}

		/** draws the shapes in color with a black and a white edge, so they show on light and dark alike */
		private void outlined(Graphics2D g, Shape[] shapes, Color color, float width)
		{
			java.awt.Stroke before = g.getStroke();
			for (Object[] layer : new Object[][] { { Color.BLACK, width + 3f }, { Color.WHITE, width + 1.5f }, { color, width } })
			{
				g.setColor((Color) layer[0]);
				g.setStroke(new BasicStroke((Float) layer[1], BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				for (Shape s : shapes)
					g.draw(s);
			}
			g.setStroke(before);
		}

		/** six times nearer, around the cursor, beside it */
		private void drawMagnifier(Graphics2D g)
		{
			int r = 70;
			int x = mouseX + 30, y = mouseY - r * 2 - 20;
			if (x + 2 * r > getWidth())
				x = mouseX - 30 - 2 * r;
			if (y < 0)
				y = mouseY + 20;
			Shape circle = new Ellipse2D.Double(x, y, 2 * r, 2 * r);
			Graphics2D m = (Graphics2D) g.create();
			m.setColor(getBackground());
			m.fill(circle);
			m.clip(circle);
			double[] w = toWorld(mouseX, mouseY);
			double zoom = scale * 6;
			m.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
			drawScene(m, worldTransform(x + r, y + r, w[0], w[1], zoom), zoom);
			// the crosshair, outlined so it shows on any background, its center clear
			outlined(m, new Shape[] { new java.awt.geom.Line2D.Double(x + r - 14, y + r, x + r - 3, y + r),
				new java.awt.geom.Line2D.Double(x + r + 3, y + r, x + r + 14, y + r), new java.awt.geom.Line2D.Double(x + r, y + r - 14, x + r, y + r - 3),
				new java.awt.geom.Line2D.Double(x + r, y + r + 3, x + r, y + r + 14) }, SELECTED, 1.5f);
			m.dispose();
			g.setColor(Color.DARK_GRAY);
			g.setStroke(new BasicStroke(2f));
			g.draw(circle);
		}
	}

	/** for a test: the pairs as given, the picture's pixels and the editor's m */
	void setPairs(double[][] imagePoints, double[][] trackPoints)
	{
		pairs.clear();
		for (int i = 0; i < imagePoints.length; i++)
		{
			Pair p = new Pair();
			p.image = imagePoints[i];
			p.track = trackPoints[i];
			pairs.add(p);
		}
		updateFit();
	}

	AffineTransform getFit()
	{
		return fit;
	}
}
