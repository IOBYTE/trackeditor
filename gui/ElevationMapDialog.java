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
	private static final long 	serialVersionUID	= 1L;
	private static final String	TITLE				= "Generate Elevation Map";

	/**
	 * told the map's file name (in the track's folder) and its minimum and maximum
	 * altitude once it is saved, and the relief lines around the buildings with flat
	 * ground under them (see utils.circuit.BuildingReliefs), none without
	 */
	public interface Done
	{
		void saved(String fileName, double minimum, double maximum, java.util.List<utils.circuit.ObjShapeRelief> buildingLines);
	}

	private final EditorFrame							editorFrame;
	private final double								margin;
	private final Done									done;
	private final JComboBox<ElevationSource>			sourceCombo	= new JComboBox<ElevationSource>();
	private final JLabel								areaLabel	= new JLabel(" ");
	private final JLabel								status		= new JLabel(" ");
	private final JButton								generateButton	= new JButton("Generate");
	/** whether the ground is flat under the buildings, with relief lines around them */
	private final javax.swing.JCheckBox					buildingsBox	= new javax.swing.JCheckBox(
		"Flat ground under the buildings, sloped around them, and relief lines along them");
	/** the barrier import's buildings (osm_barriers.json), or null when there are none */
	private final java.io.File							buildingsFile;
	private final JButton								closeButton	= new JButton("Close");
	private SwingWorker<ElevationMap.Result, Void>		worker;
	/** what the download is doing, shown with the seconds it's taken (see ticks) */
	private volatile String								doing;
	/** when the download started, ms */
	private long										started;
	/** shows the seconds the download has taken, and the wait for a busy service, every second */
	private final javax.swing.Timer						ticks			= new javax.swing.Timer(1000, e -> showDoing());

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
		java.io.File saved = path == null ? null : utils.SourceFolder.file(path, OsmFeaturesDialog.SAVED);
		buildingsFile = saved != null && saved.isFile() ? saved : null;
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
		ElevationSource source = (ElevationSource) sourceCombo.getSelectedItem();
		if (source.sendsAreas())
		{
			areaLabel.setText(String.format(Locale.US, "%.0f by %.0f m (the track and %.0f m around it): from a GeoTIFF, into a map of %.2g m pixels",
				area.width(), area.height(), margin, ElevationMap.pixelSize(area, source)));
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
		final boolean flatten = buildingsBox.isSelected() && buildingsFile != null;
		final java.awt.geom.Rectangle2D border = editorFrame.getCircuitView() == null ? null : editorFrame.getCircuitView().terrainBorder();
		final utils.circuit.BuildingReliefs.Result[] lines = { null };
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
				java.util.List<utils.geo.BuildingPads.Pad> pads = null;
				if (flatten)
				{
					java.util.List<utils.geo.Barriers.Building> buildings = utils.geo.Barriers.parseBuildings(
						new String(java.nio.file.Files.readAllBytes(buildingsFile.toPath()), java.nio.charset.StandardCharsets.UTF_8));
					pads = utils.geo.BuildingPads.pads(buildings, frame, border);
				}
				ElevationMap.Result result = ElevationMap.make(area, road, frame, source, (count, of) -> {
					doing = String.format(Locale.US, "Getting the ground's heights from %s... %d of %d", source.name, count, of);
					SwingUtilities.invokeLater(() -> {
						showDoing();
					});
					return !isCancelled();
				}, pads);
				if (pads != null)
					lines[0] = utils.circuit.BuildingReliefs.make(pads, track, area);
				// for TORCS, a format its trackgen reads (it turns gray down)
				result.image = ElevationMap.forGame(result.image, editorFrame.getGameType());
				ElevationMap.write(result.image, file, ElevationMap.creditOf(source));
				return result;
			}

			@Override
			protected void done()
			{
				worker = null;
				ticks.stop();
				long took = (System.currentTimeMillis() - started + 500) / 1000;
				generateButton.setEnabled(true);
				sourceCombo.setEnabled(true);
				buildingsBox.setEnabled(buildingsFile != null);
				closeButton.setText("Close");
				if (isCancelled())
				{
					status.setText("Cancelled.");
					return;
				}
				try
				{
					ElevationMap.Result r = get();
					utils.circuit.BuildingReliefs.Result b = lines[0];
					done.saved(file.getName(), r.minimum, r.maximum, b == null ? new java.util.ArrayList<utils.circuit.ObjShapeRelief>() : b.lines);
					String pads = b == null ? "" : String.format(Locale.US, "; flat ground under %d building%s, relief lines along %d", r.pads,
						r.pads == 1 ? "" : "s", b.buildings)
						+ (b.nearTrack + b.nearEdge + b.crowded + b.small == 0 ? "" : String.format(Locale.US,
							" (none along %d too near the track, %d near the terrain's edge, %d near another building, %d too small)", b.nearTrack,
							b.nearEdge, b.crowded, b.small));
					String moved = r.roadPoints == 0 ? "not moved to the track's heights (no heights where the road is)"
						: String.format(Locale.US, "moved %+.2f m to the track's heights (%d road points)", r.offset, r.roadPoints);
					String missing = r.missing == 0 ? "" : String.format(Locale.US, "; %d of %d heights missing, filled from around them", r.missing, r.samples);
					String from = r.fromArea ? "from a GeoTIFF of the area"
						: String.format(Locale.US, "from %d heights %.0f m apart", r.samples, r.spacing)
							+ (r.fallback == null ? "" : " (" + source.name + " couldn't send it as a GeoTIFF: " + r.fallback + ")");
					// green: the map is made (in red, an error)
					status.setText(String.format(Locale.US, "<html><body style='width:420px'><span style='color:#3b6d11'>Saved %s in %d s, %d by %d pixels of %.2g m, %.1f to %.1f m, %s, %s%s%s.</span></body></html>",
						file.getName(), took, r.image.getWidth(), r.image.getHeight(), r.pixel, r.minimum, r.maximum, from, moved, missing, pads));
					pack();
				}
				catch (InterruptedException | ExecutionException e)
				{
					Throwable t = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
					if (utils.geo.Web.isCancelled(e))
						status.setText("Cancelled.");
					else
						error("Can't make the elevation map: " + (t.getMessage() == null ? t.toString() : t.getMessage()));
				}
			}
		};
		worker.execute();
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

	private void error(String text)
	{
		status.setText("<html><body style='width:420px'><span style='color:#a32d2d'>" + text + "</span></body></html>");
		pack();
	}
}
