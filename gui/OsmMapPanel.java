package gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * A map of OpenStreetMap's standard tiles: drag to pan, the wheel to zoom, a
 * click reports where. Tiles are kept on disk for a week (OpenStreetMap's tile
 * policy asks apps to keep what they download and to name themselves), and
 * shown with OpenStreetMap's attribution. It draws the raceways found and the
 * track fitted to them over the map.
 */
public final class OsmMapPanel extends JPanel
{
	private static final long serialVersionUID = 1L;

	private static final String				TILES		= "https://tile.openstreetmap.org/%d/%d/%d.png";
	private static final int				TILE		= 256;
	private static final long				KEEP		= 7L * 24 * 3600 * 1000;
	private static final Color				RACEWAY		= new Color(0x88, 0x87, 0x80);
	private static final Color				TRACK		= new Color(0xD8, 0x5A, 0x30);
	private static final Color				CENTER		= new Color(0x18, 0x5F, 0xA5);

	public interface ClickListener
	{
		void clicked(double latitude, double longitude);
	}

	private double							latitude	= 30, longitude = 0;
	private int								zoom		= 2;
	private ClickListener					clickListener;

	private List<double[][]>				raceways	= new ArrayList<double[][]>();
	private double[][]						track;
	/** straights marked on the track: each its two ends' latitude, longitude; and one end waiting for the other */
	private List<double[]>					marks		= new ArrayList<double[]>();
	private double[]						markStart;
	private double[]						searchCenter;
	private double							searchRadius;

	private final Map<String, BufferedImage>	tiles		= Collections.synchronizedMap(new LinkedHashMap<String, BufferedImage>(64, 0.75f, true)
	{
		private static final long serialVersionUID = 1L;

		@Override
		protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> eldest)
		{
			return size() > 300;
		}
	});
	private final Set<String>				loading		= Collections.synchronizedSet(new HashSet<String>());
	private final Set<String>				failed		= Collections.synchronizedSet(new HashSet<String>());
	private final ExecutorService			loader		= Executors.newFixedThreadPool(2, r -> {
		Thread t = new Thread(r, "OSM tiles");
		t.setDaemon(true);
		return t;
	});
	private volatile String					problem;

	public OsmMapPanel()
	{
		setPreferredSize(new Dimension(480, 420));
		setBackground(new Color(0xE8, 0xE6, 0xDF));
		MouseAdapter mouse = new MouseAdapter()
		{
			private int		pressX, pressY, lastX, lastY;
			private boolean	dragged;

			@Override
			public void mousePressed(MouseEvent e)
			{
				pressX = lastX = e.getX();
				pressY = lastY = e.getY();
				dragged = false;
			}

			@Override
			public void mouseDragged(MouseEvent e)
			{
				if (Math.abs(e.getX() - pressX) + Math.abs(e.getY() - pressY) > 3)
					dragged = true;
				double[] c = world(latitude, longitude, zoom);
				setCenterWorld(c[0] - (e.getX() - lastX), c[1] - (e.getY() - lastY));
				lastX = e.getX();
				lastY = e.getY();
			}

			@Override
			public void mouseReleased(MouseEvent e)
			{
				if (!dragged && SwingUtilities.isLeftMouseButton(e) && clickListener != null)
				{
					double[] ll = latLonAt(e.getX(), e.getY());
					clickListener.clicked(ll[0], ll[1]);
				}
			}

			@Override
			public void mouseWheelMoved(MouseWheelEvent e)
			{
				int z = Math.max(2, Math.min(19, zoom - e.getWheelRotation()));
				if (z == zoom)
					return;
				// keep the place under the cursor where it is
				double[] at = latLonAt(e.getX(), e.getY());
				double[] w = world(at[0], at[1], z);
				zoom = z;
				setCenterWorld(w[0] - (e.getX() - getWidth() / 2.0), w[1] - (e.getY() - getHeight() / 2.0));
			}
		};
		addMouseListener(mouse);
		addMouseMotionListener(mouse);
		addMouseWheelListener(mouse);
	}

	public void setClickListener(ClickListener listener)
	{
		clickListener = listener;
	}

	public void setView(double latitude, double longitude, int zoom)
	{
		this.latitude = latitude;
		this.longitude = longitude;
		this.zoom = Math.max(2, Math.min(19, zoom));
		repaint();
	}

	public int getZoom()
	{
		return zoom;
	}

	/** the raceway ways to draw: each a latitude array and a longitude array */
	public void setRaceways(List<double[][]> ways)
	{
		raceways = ways == null ? new ArrayList<double[][]>() : ways;
		repaint();
	}

	/** the fitted track to draw, closed: latitudes and longitudes; null for none */
	public void setTrack(double[][] latLon)
	{
		track = latLon;
		repaint();
	}

	/**
	 * @param marks the straights marked: each its ends' latitude and longitude
	 *            (lat1, lon1, lat2, lon2); null for none
	 * @param start an end clicked, waiting for the other (latitude, longitude), or null
	 */
	public void setMarks(List<double[]> marks, double[] start)
	{
		this.marks = marks == null ? new ArrayList<double[]>() : new ArrayList<double[]>(marks);
		this.markStart = start;
		repaint();
	}

	public void setSearch(double latitude, double longitude, double radius)
	{
		searchCenter = Double.isNaN(latitude) ? null : new double[] { latitude, longitude };
		searchRadius = radius;
		repaint();
	}

	/** @return the world pixel (at zoom z) of a place, Web Mercator */
	static double[] world(double lat, double lon, int z)
	{
		double size = TILE * Math.pow(2, z);
		double s = Math.sin(Math.toRadians(Math.max(-85.0511, Math.min(85.0511, lat))));
		return new double[] { (lon + 180) / 360 * size, (0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)) * size };
	}

	static double[] latLon(double wx, double wy, int z)
	{
		double size = TILE * Math.pow(2, z);
		double lon = wx / size * 360 - 180;
		double n = Math.PI - 2 * Math.PI * wy / size;
		return new double[] { Math.toDegrees(Math.atan(Math.sinh(n))), lon };
	}

	private void setCenterWorld(double wx, double wy)
	{
		double[] ll = latLon(wx, wy, zoom);
		latitude = Math.max(-85, Math.min(85, ll[0]));
		longitude = ((ll[1] + 540) % 360) - 180;
		repaint();
	}

	private double[] latLonAt(int px, int py)
	{
		double[] c = world(latitude, longitude, zoom);
		return latLon(c[0] + px - getWidth() / 2.0, c[1] + py - getHeight() / 2.0, zoom);
	}

	@Override
	protected void paintComponent(Graphics g0)
	{
		super.paintComponent(g0);
		Graphics2D g = (Graphics2D) g0.create();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		int w = getWidth(), h = getHeight();
		double[] c = world(latitude, longitude, zoom);
		double left = c[0] - w / 2.0, top = c[1] - h / 2.0;
		int n = 1 << zoom;
		int tx0 = (int) Math.floor(left / TILE), ty0 = (int) Math.floor(top / TILE);
		int tx1 = (int) Math.floor((left + w) / TILE), ty1 = (int) Math.floor((top + h) / TILE);
		for (int ty = ty0; ty <= ty1; ty++)
		{
			if (ty < 0 || ty >= n)
				continue;
			for (int tx = tx0; tx <= tx1; tx++)
			{
				int x = (int) Math.round(tx * TILE - left), y = (int) Math.round(ty * TILE - top);
				BufferedImage tile = tile(zoom, ((tx % n) + n) % n, ty);
				if (tile != null)
					g.drawImage(tile, x, y, null);
			}
		}

		g.setStroke(new BasicStroke(7, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g.setColor(new Color(RACEWAY.getRed(), RACEWAY.getGreen(), RACEWAY.getBlue(), 190));
		for (double[][] way : raceways)
			g.draw(path(way, false, left, top));
		if (track != null)
		{
			g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.setColor(TRACK);
			g.draw(path(track, true, left, top));
			double[] s = world(track[0][0], track[1][0], zoom);
			g.fillOval((int) Math.round(s[0] - left) - 5, (int) Math.round(s[1] - top) - 5, 10, 10);
			// the way round: an arrow from the start along the track
			for (int i = 1; i < track[0].length; i++)
			{
				double[] e = world(track[0][i], track[1][i], zoom);
				double dx = e[0] - s[0], dy = e[1] - s[1], d = Math.hypot(dx, dy);
				if (d < 22)
					continue;
				dx /= d;
				dy /= d;
				double ax = s[0] - left + dx * 22, ay = s[1] - top + dy * 22;
				g.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.drawLine((int) Math.round(s[0] - left), (int) Math.round(s[1] - top), (int) Math.round(ax), (int) Math.round(ay));
				Path2D.Double head = new Path2D.Double();
				head.moveTo(ax + dx * 4, ay + dy * 4);
				head.lineTo(ax - dx * 6 - dy * 6, ay - dy * 6 + dx * 6);
				head.lineTo(ax - dx * 6 + dy * 6, ay - dy * 6 - dx * 6);
				head.closePath();
				g.fill(head);
				break;
			}
		}
		// the straights marked: a band along each, ends marked
		g.setColor(new Color(CENTER.getRed(), CENTER.getGreen(), CENTER.getBlue(), 150));
		for (double[] m : marks)
		{
			double[] a = world(m[0], m[1], zoom), b = world(m[2], m[3], zoom);
			g.setStroke(new BasicStroke(9, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.drawLine((int) Math.round(a[0] - left), (int) Math.round(a[1] - top), (int) Math.round(b[0] - left), (int) Math.round(b[1] - top));
		}
		g.setColor(CENTER);
		for (double[] m : marks)
			for (int e = 0; e < 2; e++)
			{
				double[] p = world(m[2 * e], m[2 * e + 1], zoom);
				g.fillRect((int) Math.round(p[0] - left) - 4, (int) Math.round(p[1] - top) - 4, 8, 8);
			}
		if (markStart != null)
		{
			double[] p = world(markStart[0], markStart[1], zoom);
			g.fillRect((int) Math.round(p[0] - left) - 5, (int) Math.round(p[1] - top) - 5, 10, 10);
		}
		if (searchCenter != null)
		{
			double[] s = world(searchCenter[0], searchCenter[1], zoom);
			int sx = (int) Math.round(s[0] - left), sy = (int) Math.round(s[1] - top);
			// meters per pixel at this latitude
			double mpp = 2 * Math.PI * 6378137 * Math.cos(Math.toRadians(searchCenter[0])) / (TILE * Math.pow(2, zoom));
			int r = (int) Math.round(searchRadius / mpp);
			g.setColor(CENTER);
			g.setStroke(new BasicStroke(2));
			g.drawLine(sx - 8, sy, sx + 8, sy);
			g.drawLine(sx, sy - 8, sx, sy + 8);
			if (r > 10 && r < 4 * Math.max(w, h))
			{
				g.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[] { 6, 5 }, 0));
				g.drawOval(sx - r, sy - r, 2 * r, 2 * r);
			}
		}

		String attribution = "\u00a9 OpenStreetMap contributors";
		FontMetrics fm = g.getFontMetrics();
		int aw = fm.stringWidth(attribution) + 8;
		g.setColor(new Color(255, 255, 255, 210));
		g.fillRect(w - aw, h - fm.getHeight() - 2, aw, fm.getHeight() + 2);
		g.setColor(Color.DARK_GRAY);
		g.drawString(attribution, w - aw + 4, h - fm.getDescent() - 2);
		if (problem != null)
		{
			int pw = fm.stringWidth(problem) + 12;
			g.setColor(new Color(255, 255, 255, 220));
			g.fillRect(6, 6, pw, fm.getHeight() + 6);
			g.setColor(new Color(0xA3, 0x2D, 0x2D));
			g.drawString(problem, 12, 6 + fm.getAscent() + 3);
		}
		g.dispose();
	}

	private Path2D path(double[][] latLon, boolean closed, double left, double top)
	{
		Path2D.Double p = new Path2D.Double();
		for (int i = 0; i < latLon[0].length; i++)
		{
			double[] s = world(latLon[0][i], latLon[1][i], zoom);
			if (i == 0)
				p.moveTo(s[0] - left, s[1] - top);
			else
				p.lineTo(s[0] - left, s[1] - top);
		}
		if (closed)
			p.closePath();
		return p;
	}

	private BufferedImage tile(int z, int x, int y)
	{
		String key = z + "/" + x + "/" + y;
		BufferedImage image = tiles.get(key);
		if (image != null || failed.contains(key) || !loading.add(key))
			return image;
		loader.execute(() -> {
			try
			{
				BufferedImage loaded = load(z, x, y);
				if (loaded != null)
				{
					tiles.put(key, loaded);
					problem = null;
				}
				else
					failed.add(key);
			}
			catch (Exception e)
			{
				failed.add(key);
				problem = "Map tiles can't be downloaded: " + e.getMessage();
			}
			finally
			{
				loading.remove(key);
			}
			repaint();
		});
		return null;
	}

	private static File cacheFolder()
	{
		return new File(new File(System.getProperty("user.home"), ".trackeditor"), "osm-tiles");
	}

	private static BufferedImage load(int z, int x, int y) throws Exception
	{
		File file = new File(cacheFolder(), z + File.separator + x + File.separator + y + ".png");
		if (file.isFile() && System.currentTimeMillis() - file.lastModified() < KEEP)
		{
			BufferedImage image = ImageIO.read(file);
			if (image != null)
				return image;
		}
		byte[] bytes;
		try
		{
			bytes = utils.geo.Web.getOnce(String.format(TILES, z, x, y));
		}
		catch (Exception e)
		{
			// an old tile is better than none
			if (file.isFile())
				return ImageIO.read(file);
			throw e;
		}
		BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
		if (image != null)
		{
			file.getParentFile().mkdirs();
			try (FileOutputStream out = new FileOutputStream(file))
			{
				out.write(bytes);
			}
			catch (Exception e)
			{
				// not kept: it's downloaded again next time
			}
		}
		return image;
	}

	/** stops loading tiles: call when the dialog closes */
	public void dispose()
	{
		loader.shutdownNow();
	}
}
