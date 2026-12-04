package gui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutionException;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

import utils.Properties;
import utils.circuit.GameTrack;
import utils.circuit.Georeference;
import utils.geo.ElevationMap;
import utils.geo.ElevationSource;
import utils.geo.Imagery;

/**
 * Makes the terrain's elevation map from the ground's real heights (see
 * ElevationMap): a PNG in the track's folder, which trackgen reads for the heights
 * of the terrain it adds, and the minimum and maximum altitude it is drawn
 * between. Needs the track's Georeference to know where the ground is.
 */
public class ElevationMapDialog extends JDialog
{
	private static final String	TITLE	= "Generate Elevation Map";

	/** told the map's file name (in the track's folder) and its minimum and maximum altitude once it is saved */
	public interface Done
	{
		void saved(String fileName, double minimum, double maximum);
	}

	private final EditorFrame							editorFrame;
	private final double								margin;
	private final Done									done;
	private final JComboBox<ElevationSource>			sourceCombo	= new JComboBox<ElevationSource>();
	private final JLabel								areaLabel	= new JLabel(" ");
	private final JLabel								status		= new JLabel(" ");
	private final JButton								generateButton	= new JButton("Generate");
	private final JButton								closeButton	= new JButton("Close");
	private SwingWorker<ElevationMap.Result, Void>		worker;

	private final Imagery.Frame							frame;
	private final GameTrack								track;
	private final ElevationMap.Area						area;

	/**
	 * @param margin the border margin trackgen puts around the track, m (Terrain Generation's)
	 */
	public ElevationMapDialog(java.awt.Window owner, EditorFrame editorFrame, double margin, Done done)
	{
		super(owner, TITLE, ModalityType.APPLICATION_MODAL);
		this.editorFrame = editorFrame;
		this.margin = margin;
		this.done = done;
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);

		Georeference geo = editorFrame.getTrackData().getGeoreference();
		String problem = geo == null || Double.isNaN(geo.getLatitude()) || Double.isNaN(geo.getLongitude())
			? "The track has no Georeference (Properties, Georeference tab): the editor needs it to know where the ground is."
			: null;
		frame = problem == null ? new Imagery.Frame(geo.getLatitude(), geo.getLongitude(), Double.isNaN(geo.getHeading()) ? 0 : geo.getHeading()) : null;
		track = problem == null ? GameTrack.build(editorFrame) : null;
		if (problem == null && track == null)
			problem = "The track has no segments.";
		String path = Properties.getInstance().getPath();
		if (problem == null && (path == null || !new File(path).isDirectory()))
			problem = "The track has no folder yet: save it first.";
		area = track == null ? null : ElevationMap.area(track, margin);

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
		options.add(status, c);
		content.add(options, BorderLayout.CENTER);

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		buttons.add(generateButton);
		buttons.add(closeButton);
		content.add(buttons, BorderLayout.SOUTH);
		setContentPane(content);

		if (problem == null)
		{
			ElevationSource chosen = null;
			for (ElevationSource s : ElevationSource.ALL)
				if (s.covers(geo.getLatitude(), geo.getLongitude()))
				{
					sourceCombo.addItem(s);
					if (s.name.equals(Properties.getInstance().getElevationSource()))
						chosen = s;
				}
			if (sourceCombo.getItemCount() == 0)
				sourceCombo.addItem(ElevationSource.best(geo.getLatitude(), geo.getLongitude()));
			sourceCombo.setSelectedItem(chosen != null ? chosen : ElevationSource.best(geo.getLatitude(), geo.getLongitude()));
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
		closeButton.addActionListener(e -> {
			if (worker != null)
				worker.cancel(true);
			else
				dispose();
		});
		pack();
		setLocationRelativeTo(owner);
	}

	/** Shows the map's size, and how many heights the source is asked for. */
	private void showArea()
	{
		ElevationSource source = (ElevationSource) sourceCombo.getSelectedItem();
		if (source.sendsAreas())
		{
			areaLabel.setText(String.format(Locale.US, "%.0f by %.0f m (the track and %.0f m around it): from a GeoTIFF, %.0f m a pixel, into a map of %.0f m pixels",
				area.width(), area.height(), margin, Math.min(ElevationMap.PIXEL, source.resolution), ElevationMap.PIXEL));
			return;
		}
		double spacing = ElevationMap.spacing(area, source);
		areaLabel.setText(String.format(Locale.US, "%.0f by %.0f m (the track and %.0f m around it): about %d heights, %.0f m apart",
			area.width(), area.height(), margin, Math.min(ElevationMap.MAX_SAMPLES,
				(long) Math.ceil(area.width() / spacing + 1) * (long) Math.ceil(area.height() / spacing + 1)), spacing));
	}

	/** @return the map's file: the track's name and -elevation.png, in its folder */
	private static File mapFile()
	{
		File folder = new File(Properties.getInstance().getPath());
		return new File(folder, folder.getName() + "-elevation.png");
	}

	private void generate()
	{
		final ElevationSource source = (ElevationSource) sourceCombo.getSelectedItem();
		final ElevationMap.Road road = ElevationMap.road(track);
		final File file = mapFile();
		generateButton.setEnabled(false);
		sourceCombo.setEnabled(false);
		closeButton.setText("Cancel");
		status.setText("Getting the ground's heights from " + source.name + "...");
		worker = new SwingWorker<ElevationMap.Result, Void>()
		{
			@Override
			protected ElevationMap.Result doInBackground() throws Exception
			{
				ElevationMap.Result result = ElevationMap.make(area, road, frame, source, (count, of) -> {
					SwingUtilities.invokeLater(() -> {
						if (worker != null)
							status.setText(String.format(Locale.US, "Getting the ground's heights from %s... %d of %d", source.name, count, of));
					});
					return !isCancelled();
				});
				ElevationMap.write(result.image, file, ElevationMap.creditOf(source));
				return result;
			}

			@Override
			protected void done()
			{
				worker = null;
				generateButton.setEnabled(true);
				sourceCombo.setEnabled(true);
				closeButton.setText("Close");
				if (isCancelled())
				{
					status.setText("Cancelled.");
					return;
				}
				try
				{
					ElevationMap.Result r = get();
					done.saved(file.getName(), r.minimum, r.maximum);
					String moved = r.roadPoints == 0 ? "not moved to the track's heights (no heights where the road is)"
						: String.format(Locale.US, "moved %+.2f m to the track's heights (%d road points)", r.offset, r.roadPoints);
					String missing = r.missing == 0 ? "" : String.format(Locale.US, "; %d of %d heights missing, filled from around them", r.missing, r.samples);
					String from = r.fromArea ? "from a GeoTIFF of the area"
						: String.format(Locale.US, "from %d heights %.0f m apart", r.samples, r.spacing)
							+ (r.fallback == null ? "" : " (" + source.name + " couldn't send it as a GeoTIFF: " + r.fallback + ")");
					status.setText(String.format(Locale.US, "<html><body style='width:420px'>Saved %s, %d by %d pixels, %.1f to %.1f m, %s, %s%s.</body></html>",
						file.getName(), r.image.getWidth(), r.image.getHeight(), r.minimum, r.maximum, from, moved, missing));
					pack();
				}
				catch (InterruptedException | ExecutionException e)
				{
					Throwable t = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
					if ("cancelled".equals(t.getMessage()))
						status.setText("Cancelled.");
					else
						error("Can't make the elevation map: " + (t.getMessage() == null ? t.toString() : t.getMessage()));
				}
			}
		};
		worker.execute();
	}

	private void error(String text)
	{
		status.setText("<html><body style='width:420px'><span style='color:#a32d2d'>" + text + "</span></body></html>");
		pack();
	}
}
