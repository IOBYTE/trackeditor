package utils.geo;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Where terrain heights come from: web services that answer heights at points
 * given as latitude and longitude. Each covers part of the world at its own
 * resolution, and says how to credit it.
 */
public abstract class ElevationSource
{
	/** the services' addresses (a test can point them elsewhere) */
	public static String	openTopoData	= "https://api.opentopodata.org";
	public static String	openMeteo		= "https://api.open-meteo.com";
	public static String	pdokAhn			= "https://service.pdok.nl/rws/ahn/wcs/v1_0";
	public static String	ignAltimetry	= "https://data.geopf.fr/altimetrie/1.0/calcul/alti/rest/elevation.json";
	public static String	eaLidar			= "https://environment.data.gov.uk/geoservices/datasets/13787b9a-26a4-4775-8523-806d13af58fc/wcs";
	/** the Environment Agency's LIDAR composite DTM, as 5 km tiles (zipped GeoTIFFs): then the year, 1 (m), and the tile */
	public static String	eaTiles			= "https://environment.data.gov.uk/tiles/collections/survey/lidar_composite_dtm";
	/** the composite's year the tiles are from */
	static final int		TILES_YEAR		= 2022;

	/**
	 * @return a 5 km tile's names, from its south west corner on the National Grid:
	 *         the download page's (SP64se) and its address's (SP6540); null outside
	 *         the Grid
	 */
	static String[] tileNames(double x0, double y0)
	{
		long e = (long) Math.floor(x0 / 5000) * 5000, n = (long) Math.floor(y0 / 5000) * 5000;
		if (e < 0 || n < 0 || e >= 700000 || n >= 1300000)
			return null;
		int e100 = (int) (e / 100000), n100 = (int) (n / 100000);
		int l1 = (19 - n100) - (19 - n100) % 5 + (e100 + 10) / 5, l2 = (19 - n100) * 5 % 25 + e100 % 5;
		// no I
		char c1 = (char) ('A' + (l1 > 7 ? l1 + 1 : l1)), c2 = (char) ('A' + (l2 > 7 ? l2 + 1 : l2));
		long ek = e % 100000 / 1000, nk = n % 100000 / 1000;
		String letters = "" + c1 + c2;
		String quarter = (nk % 10 >= 5 ? "n" : "s") + (ek % 10 >= 5 ? "e" : "w");
		return new String[] { letters + (ek / 10) + (nk / 10) + quarter, String.format(Locale.US, "%s%02d%02d", letters, ek, nk) };
	}
	public static String	ideeMdt			= "https://servicios.idee.es/wcs-inspire/mdt";
	public static String	gsiTiles		= "https://cyberjapandata.gsi.go.jp/xyz";
	/** USGS 3DEP's image service, for an area as a GeoTIFF (USGS.area) */
	public static String	usgsExport		= "https://elevation.nationalmap.gov/arcgis/rest/services/3DEPElevation/ImageServer/exportImage";
	/** its catalog of the rasters it's made from: which, when published, how fine (see USGS's check for newer data) */
	public static String	usgsCatalog		= "https://elevation.nationalmap.gov/arcgis/rest/services/3DEPElevation/ImageServer/query";

	/** shown in the source list */
	public final String		name;
	/** what to write in the saved file and show: where the heights come from */
	public final String		credit;
	/** the terrain's resolution, m */
	public final double		resolution;
	/** a sensible spacing of samples along each edge, m */
	public final double		spacing;

	protected ElevationSource(String name, String credit, double resolution, double spacing)
	{
		this.name = name;
		this.credit = credit;
		this.resolution = resolution;
		this.spacing = spacing;
	}

	/**
	 * Heights with how fine the data each came from is (sample): a source filling in
	 * where it has none from a coarser one (fillIn) says so here, by the point's index
	 * in the heights asked for.
	 */
	private static final ThreadLocal<double[]>	RESOLUTIONS	= new ThreadLocal<double[]>();

	/** Says the height at point i came from data resolution m apart (see RESOLUTIONS). */
	protected static void fellBack(int i, double resolution)
	{
		double[] r = RESOLUTIONS.get();
		if (r != null && i < r.length)
			r[i] = resolution;
	}

	/** @return heights from another source within this one's (filling in): its fill-ins said by index into its own points, not this one's */
	double[] inner(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
	{
		double[] outer = RESOLUTIONS.get();
		RESOLUTIONS.set(null);
		try
		{
			return heights(lat, lon, progress);
		}
		finally
		{
			RESOLUTIONS.set(outer);
		}
	}

	/** Heights, and how far apart the data each came from has its samples, m (NaN where none). */
	public static final class Sampled
	{
		public final double[]		heights, resolution;
		/** the source each height came from (null where there's none) */
		public final ElevationSource[]	from;
		/** the sources the heights came from, the finest first */
		public final List<ElevationSource>	sources	= new ArrayList<ElevationSource>();

		Sampled(double[] heights, double[] resolution)
		{
			this.heights = heights;
			this.resolution = resolution;
			this.from = new ElevationSource[heights.length];
		}

		/** @return how far apart the coarsest data any height came from has its samples, m; NaN when there are none */
		public double coarsest()
		{
			double worst = Double.NaN;
			for (int i = 0; i < heights.length; i++)
				if (!Double.isNaN(heights[i]) && !(resolution[i] <= worst))
					worst = resolution[i];
			return worst;
		}

		/** @return the credits of the sources the heights came from */
		public String credit()
		{
			StringBuilder b = new StringBuilder();
			for (ElevationSource s : sources)
				b.append(b.length() == 0 ? "" : "; ").append(s.credit);
			return b.toString();
		}

		/** @return the sources' names */
		public String names()
		{
			StringBuilder b = new StringBuilder();
			for (ElevationSource s : sources)
				b.append(b.length() == 0 ? "" : ", ").append(s.name);
			return b.toString();
		}
	}

	/** @return the heights at the points (heights), with how fine the data each came from is */
	public Sampled sample(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
	{
		double[] r = new double[lat.length];
		Arrays.fill(r, resolution);
		double[] outer = RESOLUTIONS.get();
		RESOLUTIONS.set(r);
		double[] z;
		try
		{
			z = heights(lat, lon, progress);
		}
		finally
		{
			RESOLUTIONS.set(outer);
		}
		for (int i = 0; i < z.length; i++)
			if (Double.isNaN(z[i]))
				r[i] = Double.NaN;
		Sampled s = new Sampled(z, r);
		for (int i = 0; i < z.length; i++)
			if (!Double.isNaN(z[i]))
				s.from[i] = this;
		s.sources.add(this);
		return s;
	}

	/**
	 * @return the heights at the points from the finest data there is: this source's,
	 *         and where it has none, or only coarser data (it filled in from a coarser
	 *         one), any finer source that covers the place, GeoTIFF or points, finest
	 *         first. A finer source that doesn't answer is passed over.
	 */
	public Sampled finest(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
	{
		return finest(lat, lon, progress, ALL);
	}

	/** @param others the sources that may be finer (finest's: ALL) */
	Sampled finest(double[] lat, double[] lon, EdgeHeights.Progress progress, List<ElevationSource> others) throws IOException
	{
		Sampled s = sample(lat, lon, progress);
		List<ElevationSource> finer = new ArrayList<ElevationSource>(others);
		finer.sort((a, b) -> Double.compare(a.resolution, b.resolution));
		for (ElevationSource other : finer)
		{
			// (one that would ask the user to sign in only when it's the one chosen, or signed in to already)
			if (other == this || !other.asksNothing())
				continue;
			List<Integer> rest = new ArrayList<Integer>();
			for (int i = 0; i < lat.length; i++)
				if ((Double.isNaN(s.heights[i]) || s.resolution[i] > other.resolution) && valid(lat[i], lon[i]) && other.covers(lat[i], lon[i]))
					rest.add(i);
			if (rest.isEmpty())
				continue;
			double[] rl = new double[rest.size()], ro = new double[rest.size()];
			for (int k = 0; k < rl.length; k++)
			{
				rl[k] = lat[rest.get(k)];
				ro[k] = lon[rest.get(k)];
			}
			Sampled o;
			try
			{
				o = other.sample(rl, ro, progress);
			}
			catch (IOException e)
			{
				if ("cancelled".equals(e.getMessage()))
					throw e;
				// (no answer: what there is stays)
				continue;
			}
			boolean used = false;
			for (int k = 0; k < rl.length; k++)
			{
				int i = rest.get(k);
				if (!Double.isNaN(o.heights[k]) && (Double.isNaN(s.heights[i]) || o.resolution[k] < s.resolution[i]))
				{
					s.heights[i] = o.heights[k];
					s.resolution[i] = o.resolution[k];
					s.from[i] = other;
					used = true;
				}
			}
			if (used)
				s.sources.add(0, other);
		}
		return s;
	}

	/** @return whether the source may have terrain there (a rough test) */
	public abstract boolean covers(double lat, double lon);

	/**
	 * @return whether heights can be asked of it without asking the user anything (an
	 *         account to sign in to, say): only such a source fills in finer data for
	 *         another (finest), so choosing another source never brings up its sign-in
	 */
	public boolean asksNothing()
	{
		return true;
	}

	/** @return the heights (NaN where there's none) at points given as latitude and longitude, degrees */
	public abstract double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException;

	/** Heights over an area a source sends whole (see area). */
	public interface Area
	{
		/** @return the height at a latitude and longitude (degrees), NaN where there's none */
		double at(double lat, double lon);
	}

	/** the most pixels across or down an area's piece is asked for in */
	public static final int		AREA_PIECE	= 2000;

	/**
	 * @return the heights over an area (latitude and longitude, degrees) at about
	 *         resolution m a pixel, from a source that can send them whole (an
	 *         elevation map, see ElevationMap); null when this one can't: ask for
	 *         points instead
	 * @throws IOException when it can but this time didn't, or progress stopped it ("cancelled")
	 */
	public Area area(double south, double west, double north, double east, double resolution, EdgeHeights.Progress progress) throws IOException
	{
		return null;
	}

	/** @return whether area can send an area whole */
	public boolean sendsAreas()
	{
		return false;
	}

	@Override
	public String toString()
	{
		return name;
	}

	public static final ElevationSource			USGS		= new ElevationSource("USGS 3DEP, 1 to 10 m (United States)",
		"USGS 3DEP (public domain)", 1, 4)
	{
		@Override
		public boolean covers(double lat, double lon)
		{
			return EdgeHeights.covers(lat, lon);
		}

		/**
		 * The heights at the points, from the same pieces area sends (so the track's
		 * edges, the barriers and the terrain map read the same pixels); from the point
		 * service when they can't be had, or the points are spread too far for them
		 */
		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double south = Double.MAX_VALUE, west = Double.MAX_VALUE, north = -Double.MAX_VALUE, east = -Double.MAX_VALUE;
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]))
					continue;
				south = Math.min(south, lat[i]);
				north = Math.max(north, lat[i]);
				west = Math.min(west, lon[i]);
				east = Math.max(east, lon[i]);
			}
			if (south > north)
				return EdgeHeights.usgs(lat, lon, progress);
			Area area;
			try
			{
				area = area(south, west, north, east, resolution, progress);
			}
			catch (IOException e)
			{
				if ("cancelled".equals(e.getMessage()))
					throw e;
				// too far apart, or the image service didn't answer: point by point
				return EdgeHeights.usgs(lat, lon, progress);
			}
			double[] z = new double[lat.length];
			for (int i = 0; i < lat.length; i++)
				z[i] = valid(lat[i], lon[i]) ? area.at(lat[i], lon[i]) : Double.NaN;
			return z;
		}

		@Override
		public boolean sendsAreas()
		{
			return true;
		}

		/** the pixels across and down a piece */
		private static final int					PIECE		= 1000;
		/** the most pieces one area is downloaded in, and the most kept in memory (about 4 MB each) */
		private static final int					MOST_PIECES	= 48, KEPT = 64;
		/** how many times a piece is asked for before giving up */
		private static final int					TRIES		= 3;
		/** how often a kept piece is checked for newer data, ms */
		private static final long					CHECK_EVERY	= 30L * 24 * 60 * 60 * 1000;
		/**
		 * where the pieces are kept between sessions, as downloaded (GeoTIFFs), each
		 * with what it was made from (a .json beside it, see checkNewer)
		 */
		private final java.io.File					folder		= new java.io.File(
			new java.io.File(System.getProperty("user.home"), ".trackeditor"), "usgs-3dep");
		/** the pieces read this session, by their grid and place */
		private final java.util.Map<String, GeoTiff>	pieces		= new java.util.LinkedHashMap<String, GeoTiff>(16, 0.75f, true)
		{
			@Override
			protected boolean removeEldestEntry(java.util.Map.Entry<String, GeoTiff> eldest)
			{
				return size() > KEPT;
			}
		};

		/**
		 * A grid the pieces are on: its spatial reference, its pixel size (in its
		 * units), its name in the kept files, and where a latitude and longitude (GPS,
		 * WGS84) is on it.
		 */
		final class Grid
		{
			final int					wkid;
			final double				px;
			final String				name;
			final Projections.Projection	projection;

			Grid(int wkid, double px, String name, Projections.Projection projection)
			{
				this.wkid = wkid;
				this.px = px;
				this.name = name;
				this.projection = projection;
			}
		}

		/**
		 * @return the grid for an area around a place: Web Mercator, resolution at the
		 *         whole degree of latitude nearest. Not the lidar's own NAD83 UTM grid:
		 *         its pixels would be blended once rather than twice, but that changes
		 *         heights by 3 mm RMS (13 mm at most, across COTA's banks), and needs
		 *         the service's datum shift (about 1 m) copied here, where Web
		 *         Mercator has the service make it.
		 */
		private Grid grid(double lat, double lon, double resolution)
		{
			double px = resolution / Math.cos(Math.toRadians(Math.round(lat)));
			return new Grid(3857, px, String.format(Locale.US, "%d", Math.round(px * 1e6)), Projections.WEB_MERCATOR);
		}

		/**
		 * The 3DEP image service's exportImage: 32 bit float GeoTIFFs in pieces of
		 * PIECE pixels on a grid fixed in Web Mercator (see grid), a pixel more all round each so the
		 * blend at a piece's edge has its neighbors, kept for the session and in the
		 * folder: so the areas a track asks for have the same pixels.
		 *
		 * @throws IOException also when the area needs more than MOST_PIECES pieces
		 */
		@Override
		public Area area(double south, double west, double north, double east, double resolution, EdgeHeights.Progress progress)
			throws IOException
		{
			final Grid grid = grid((south + north) / 2, (west + east) / 2, resolution);
			// the area's corners and the middles of its sides on the grid
			double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
			for (double la : new double[] { south, (south + north) / 2, north })
				for (double lo : new double[] { west, (west + east) / 2, east })
				{
					double[] p = grid.projection.project(la, lo);
					minX = Math.min(minX, p[0]);
					maxX = Math.max(maxX, p[0]);
					minY = Math.min(minY, p[1]);
					maxY = Math.max(maxY, p[1]);
				}
			final double size = PIECE * grid.px;
			final int i0 = (int) Math.floor((minX - 2 * grid.px) / size), i1 = (int) Math.floor((maxX + 2 * grid.px) / size);
			final int j0 = (int) Math.floor((minY - 2 * grid.px) / size), j1 = (int) Math.floor((maxY + 2 * grid.px) / size);
			final int across = i1 - i0 + 1, down = j1 - j0 + 1;
			if ((long) across * down > MOST_PIECES)
				throw new IOException(String.format(Locale.US, "the area is too big to download whole (%d pieces of %.0f m)", across * down,
					PIECE * resolution));
			final GeoTiff[] tiffs = new GeoTiff[across * down];
			// the pieces downloaded now, and the kept ones due a check for newer data
			List<int[]> fresh = new ArrayList<int[]>(), due = new ArrayList<int[]>();
			if (progress != null && !progress.done(0, tiffs.length))
				throw new IOException("cancelled");
			// the ones in memory or in the folder first, then the rest downloaded a few at once
			int[] done = { 0 };
			for (int j = j0, k = 0; j <= j1; j++)
				for (int i = i0; i <= i1; i++, k++)
				{
					String key = key(grid, i, j);
					GeoTiff tiff;
					synchronized (pieces)
					{
						tiff = pieces.get(key);
					}
					if (tiff == null)
					{
						tiff = kept(grid, i, j);
						if (tiff != null && checkDue(key))
							due.add(new int[] { i, j, k });
					}
					if (tiff == null)
					{
						fresh.add(new int[] { i, j, k });
						continue;
					}
					tiffs[k] = tiff;
					if (progress != null && !progress.done(++done[0], tiffs.length))
						throw new IOException("cancelled");
				}
			downloadAll(grid, fresh, tiffs, done, tiffs.length, progress);
			if (!fresh.isEmpty() || !due.isEmpty())
				checkNewer(grid, fresh, due, tiffs);
			return (lat, lon) -> {
				double[] p = grid.projection.project(lat, lon);
				int i = (int) Math.floor(p[0] / size), j = (int) Math.floor(p[1] / size);
				if (i < i0 || i > i1 || j < j0 || j > j1)
					return Double.NaN;
				double z = tiffs[(j - j0) * across + (i - i0)].at(p[0], p[1]);
				return !Double.isNaN(z) && z > -1000 ? z : Double.NaN;
			};
		}

		/** how many pieces are downloaded at once */
		private static final int					AT_ONCE		= 4;

		/**
		 * Downloads the pieces (i across, j up, and where in tiffs) into tiffs, AT_ONCE
		 * at a time, counting each in done and telling progress (null for none) of
		 * total. The first that can't be had stops the rest.
		 */
		private void downloadAll(final Grid grid, List<int[]> wanted, final GeoTiff[] tiffs, int[] done, int total,
			EdgeHeights.Progress progress) throws IOException
		{
			if (wanted.isEmpty())
				return;
			java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(Math.min(AT_ONCE, wanted.size()), r -> {
				Thread t = new Thread(r, "USGS 3DEP pieces");
				t.setDaemon(true);
				return t;
			});
			java.util.concurrent.CompletionService<int[]> downloads = new java.util.concurrent.ExecutorCompletionService<int[]>(pool);
			try
			{
				for (final int[] p : wanted)
					downloads.submit(() -> {
						tiffs[p[2]] = download(grid, p[0], p[1]);
						return p;
					});
				for (int n = 0; n < wanted.size(); n++)
				{
					try
					{
						downloads.take().get();
					}
					catch (InterruptedException e)
					{
						// stopped (the dialog's Cancel)
						Thread.currentThread().interrupt();
						throw new IOException("cancelled");
					}
					catch (java.util.concurrent.ExecutionException e)
					{
						Throwable cause = e.getCause();
						throw cause instanceof IOException ? (IOException) cause : new IOException(String.valueOf(cause), cause);
					}
					if (progress != null && !progress.done(++done[0], total))
						throw new IOException("cancelled");
				}
			}
			finally
			{
				// the rest stop: those still downloading finish in the background and are kept
				pool.shutdownNow();
			}
		}

		/** @return a piece's name, in memory and in the folder */
		private String key(Grid grid, int i, int j)
		{
			return grid.name + "_" + i + "_" + j;
		}

		/** @return the piece i across and j up, with a pixel more all round: left, bottom, right, top (the grid's units) */
		private double[] box(Grid grid, int i, int j)
		{
			double size = PIECE * grid.px;
			return new double[] { i * size - grid.px, j * size - grid.px, (i + 1) * size + grid.px, (j + 1) * size + grid.px };
		}

		/** @return the piece as kept in the folder (and now in memory), or null when it isn't, or is spoiled (then it's deleted) */
		private GeoTiff kept(Grid grid, int i, int j)
		{
			String key = key(grid, i, j);
			java.io.File file = new java.io.File(folder, key + ".tif");
			if (!file.isFile())
				return null;
			try
			{
				GeoTiff tiff = noData(GeoTiff.read(java.nio.file.Files.readAllBytes(file.toPath()), box(grid, i, j)));
				synchronized (pieces)
				{
					pieces.put(key, tiff);
				}
				return tiff;
			}
			catch (IOException | RuntimeException e)
			{
				// spoiled (a write cut short): downloaded again
				file.delete();
				return null;
			}
		}

		/** @return the piece downloaded (and kept, in the folder and in memory) */
		private GeoTiff download(Grid grid, int i, int j) throws IOException
		{
			String key = key(grid, i, j);
			double[] b = box(grid, i, j);
			String u = String.format(Locale.US, "%s?bbox=%.3f,%.3f,%.3f,%.3f&bboxSR=%d&imageSR=%d&size=%d,%d&format=tiff"
				+ "&pixelType=F32&noData=-9999&interpolation=RSP_BilinearInterpolation&compression=LZ77&f=image",
				usgsExport, b[0], b[1], b[2], b[3], grid.wkid, grid.wkid, PIECE + 2, PIECE + 2);
			IOException last = null;
			for (int attempt = 0; attempt < TRIES; attempt++)
			{
				if (attempt > 0)
					pause(2000 * attempt);
				byte[] bytes;
				try
				{
					bytes = Web.get(u);
				}
				catch (IOException e)
				{
					if ("cancelled".equals(e.getMessage()))
						throw e;
					last = e;
					continue;
				}
				GeoTiff tiff;
				try
				{
					tiff = noData(GeoTiff.read(bytes, b));
				}
				catch (IOException e)
				{
					// an error instead of a picture: the service is busy at times, so it's asked again
					last = new IOException("USGS: " + Web.text(bytes).replaceAll("\\s+", " ").trim());
					continue;
				}
				keep(bytes, new java.io.File(folder, key + ".tif"));
				synchronized (pieces)
				{
					pieces.put(key, tiff);
				}
				return tiff;
			}
			throw last;
		}

		/** @return whether a kept piece's sources were last looked at longer ago than CHECK_EVERY (or never) */
		private boolean checkDue(String key)
		{
			Object record = record(key);
			double checked = record == null ? Double.NaN : Json.number(record, "checked");
			return !(System.currentTimeMillis() - checked < CHECK_EVERY);
		}

		/** @return what's kept beside a piece about where it's from, or null */
		private Object record(String key)
		{
			java.io.File file = new java.io.File(folder, key + ".json");
			try
			{
				return file.isFile() ? Json.parse(new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8))
					: null;
			}
			catch (IOException | RuntimeException e)
			{
				return null;
			}
		}

		/**
		 * Asks the service's catalog once which of its rasters are where the pieces are
		 * (their id, publication date and finest pixel size), and keeps that beside
		 * each piece with when. A kept piece due a check whose finest raster is now
		 * newer, or that now has a raster as fine or finer it didn't have, is
		 * downloaded again. When the catalog doesn't answer, the pieces are as they
		 * are, and checked next time.
		 */
		private void checkNewer(Grid grid, List<int[]> fresh, List<int[]> due, GeoTiff[] tiffs) throws IOException
		{
			double left = Double.MAX_VALUE, bottom = Double.MAX_VALUE, right = -Double.MAX_VALUE, top = -Double.MAX_VALUE;
			List<int[]> all = new ArrayList<int[]>(fresh);
			all.addAll(due);
			for (int[] p : all)
			{
				double[] b = box(grid, p[0], p[1]);
				left = Math.min(left, b[0]);
				bottom = Math.min(bottom, b[1]);
				right = Math.max(right, b[2]);
				top = Math.max(top, b[3]);
			}
			List<double[]> rasters = new ArrayList<double[]>();
			try
			{
				String envelope = String.format(Locale.US, "{\"xmin\":%.3f,\"ymin\":%.3f,\"xmax\":%.3f,\"ymax\":%.3f,\"spatialReference\":{\"wkid\":%d}}",
					left, bottom, right, top, grid.wkid);
				String u = usgsCatalog + "?where=" + URLEncoder.encode("Category=1", "UTF-8") + "&geometry=" + URLEncoder.encode(envelope, "UTF-8")
					+ "&geometryType=esriGeometryEnvelope&spatialRel=esriSpatialRelIntersects&outFields=OBJECTID,pubdate,LowPS&returnGeometry=false&f=json";
				Object answer = Json.parse(Web.text(Web.get(u)));
				List<Object> features = Json.array(answer, "features");
				if (features == null)
					return;
				for (Object feature : features)
				{
					Object a = Json.object(feature, "attributes");
					rasters.add(new double[] { Json.number(a, "OBJECTID"), Json.number(a, "pubdate"), Json.number(a, "LowPS") });
				}
			}
			catch (IOException | RuntimeException e)
			{
				// no answer: checked next time
				return;
			}
			List<int[]> again = new ArrayList<int[]>();
			for (int[] p : due)
			{
				String key = key(grid, p[0], p[1]);
				if (!newer(record(key), rasters))
					continue;
				synchronized (pieces)
				{
					pieces.remove(key);
				}
				new java.io.File(folder, key + ".tif").delete();
				again.add(p);
			}
			downloadAll(grid, again, tiffs, new int[] { 0 }, again.size(), null);
			StringBuilder text = new StringBuilder("{\"checked\": ").append(System.currentTimeMillis()).append(", \"rasters\": [");
			for (int r = 0; r < rasters.size(); r++)
				text.append(r == 0 ? "" : ", ").append(String.format(Locale.US, "[%.0f, %.0f, %s]", rasters.get(r)[0], rasters.get(r)[1],
					Double.isNaN(rasters.get(r)[2]) ? "null" : String.format(Locale.US, "%.6f", rasters.get(r)[2])));
			text.append("]}\n");
			byte[] bytes = text.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
			for (int[] p : all)
				keep(bytes, new java.io.File(folder, key(grid, p[0], p[1]) + ".json"));
		}

		/**
		 * @return whether the catalog has a raster now that the piece's record (null:
		 *         none) didn't, or a newer publication of one, as fine as the finest it
		 *         had or finer: what the service sends there may be different
		 */
		private boolean newer(Object record, List<double[]> rasters)
		{
			List<Object> had = record == null ? null : Json.array(record, "rasters");
			if (had == null)
				// a piece kept before records were: as it is, checked from now on
				return false;
			double finest = Double.MAX_VALUE;
			java.util.Set<String> known = new java.util.HashSet<String>();
			for (Object r : had)
			{
				@SuppressWarnings("unchecked")
				List<Object> v = (List<Object>) r;
				known.add(((Number) v.get(0)).longValue() + " " + ((Number) v.get(1)).longValue());
				if (v.size() > 2 && v.get(2) instanceof Number)
					finest = Math.min(finest, ((Number) v.get(2)).doubleValue());
			}
			for (double[] r : rasters)
				if (!(r[2] > finest * 1.01) && !known.contains((long) r[0] + " " + (long) r[1]))
					return true;
			return false;
		}

		/** @return the piece with no data (the asked for value, or another the file gives) as none, so it isn't blended in */
		private GeoTiff noData(GeoTiff tiff)
		{
			for (int k = 0; k < tiff.values.length; k++)
				if (!(tiff.values[k] > -1000) || tiff.values[k] == tiff.noData)
					tiff.values[k] = Float.NaN;
			return tiff;
		}

		/** Keeps a file in the folder, whole or not at all; one that can't be is made again next time. */
		private void keep(byte[] bytes, java.io.File file)
		{
			try
			{
				java.nio.file.Files.createDirectories(folder.toPath());
				java.io.File temp = new java.io.File(folder, file.getName() + "." + Thread.currentThread().getId() + ".tmp");
				java.nio.file.Files.write(temp.toPath(), bytes);
				java.nio.file.Files.move(temp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
			catch (IOException | RuntimeException e)
			{
				// not kept
			}
		}
	};

	/**
	 * The Netherlands' AHN (lidar, 2020 to 2022): its ground model (DTM, without
	 * buildings and trees) from PDOK's coverage service, in squares of the RD grid
	 * TILE m across (and a meter more all round, so a point near a square's side
	 * blends pixels on both sides of it), a meter a pixel: for points (the edges'
	 * heights), and whole for an area (an elevation map, see area). The squares got
	 * this session are kept in memory (KEPT of them), so the edges, the barriers and
	 * the map share them.
	 */
	public static final ElevationSource			AHN			= new ElevationSource("AHN4, 0.5 m (the Netherlands)",
		"AHN4 DTM (Rijkswaterstaat, CC0) via PDOK", 1, 2)
	{
		/** each square fetched, m, and its pixels across (without the meter more all round) */
		private static final int	TILE	= 400, PIXELS = 400;
		/** how many squares are kept in memory: about 26 MB, the elevation map of a track 2.5 km across */
		private static final int	KEPT	= 40;
		/** the format the service is asked for: GEOTIFF_FLOAT32, else image/tiff once it's turned that away (another name for it) */
		private volatile String		format	= "GEOTIFF_FLOAT32";
		/** the squares got this session, by squareKey: the least recently used dropped past KEPT */
		private final java.util.Map<Long, GeoTiff>	squares	= new java.util.LinkedHashMap<Long, GeoTiff>(16, 0.75f, true)
		{
			private static final long serialVersionUID = 1L;

			@Override
			protected boolean removeEldestEntry(java.util.Map.Entry<Long, GeoTiff> eldest)
			{
				return size() > KEPT;
			}
		};

		@Override
		public boolean covers(double lat, double lon)
		{
			return lat >= 50.74 && lat <= 53.56 && lon >= 3.35 && lon <= 7.23;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			double[][] rd = new double[lat.length][];
			java.util.Map<Long, List<Integer>> tiles = new java.util.TreeMap<Long, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]))
					continue;
				rd[i] = RdNew.fromLatLon(lat[i], lon[i]);
				long key = squareKey(rd[i][0], rd[i][1]);
				List<Integer> list = tiles.get(key);
				if (list == null)
					tiles.put(key, list = new ArrayList<Integer>());
				list.add(i);
			}
			int done = 0;
			for (java.util.Map.Entry<Long, List<Integer>> e : tiles.entrySet())
			{
				List<Integer> points = e.getValue();
				double[] p = rd[points.get(0)];
				GeoTiff tiff = square((long) Math.floor(p[0] / TILE), (long) Math.floor(p[1] / TILE));
				for (int i : points)
					z[i] = tiff.at(rd[i][0], rd[i][1]);
				done += points.size();
				if (progress != null && !progress.done(done, lat.length))
					throw new IOException("cancelled");
			}
			return z;
		}

		@Override
		public boolean sendsAreas()
		{
			return true;
		}

		/**
		 * The area's outline (the box's sides, turned on the RD grid) and the squares
		 * of the grid it touches, each fetched (or kept from before). A square the
		 * service has nothing for (the sea) has no heights; the area fails only when
		 * no square could be got.
		 */
		@Override
		public Area area(double south, double west, double north, double east, double resolution, EdgeHeights.Progress progress) throws IOException
		{
			final int along = 16;
			double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
			for (int k = 0; k <= along; k++)
			{
				double t = (double) k / along;
				for (double[] ll : new double[][] { { south, west + (east - west) * t }, { north, west + (east - west) * t }, { south + (north - south) * t, west },
					{ south + (north - south) * t, east } })
				{
					double[] g = RdNew.fromLatLon(ll[0], ll[1]);
					minX = Math.min(minX, g[0]);
					minY = Math.min(minY, g[1]);
					maxX = Math.max(maxX, g[0]);
					maxY = Math.max(maxY, g[1]);
				}
			}
			final java.util.Map<Long, GeoTiff> got = new java.util.HashMap<Long, GeoTiff>();
			long i0 = (long) Math.floor(minX / TILE), i1 = (long) Math.floor(maxX / TILE), j0 = (long) Math.floor(minY / TILE), j1 = (long) Math.floor(maxY / TILE);
			int count = (int) ((i1 - i0 + 1) * (j1 - j0 + 1)), done = 0;
			IOException last = null;
			for (long i = i0; i <= i1; i++)
				for (long j = j0; j <= j1; j++)
				{
					try
					{
						got.put(squareKey(i * TILE, j * TILE), square(i, j));
					}
					catch (IOException e)
					{
						if ("cancelled".equals(e.getMessage()) || Web.tooMany(e))
							throw e;
						last = e;
					}
					done++;
					if (progress != null && !progress.done(done, count))
						throw new IOException("cancelled");
				}
			if (got.isEmpty())
				throw last != null ? last : new IOException("AHN: no heights here");
			return (lat, lon) -> {
				double[] g = RdNew.fromLatLon(lat, lon);
				GeoTiff tiff = got.get(squareKey(g[0], g[1]));
				return tiff == null ? Double.NaN : tiff.at(g[0], g[1]);
			};
		}

		private long squareKey(double x, double y)
		{
			return ((long) Math.floor(x / TILE) << 32) ^ ((long) Math.floor(y / TILE) & 0xffffffffL);
		}

		/** @return the square i across and j up (TILE m each, RD New) with a meter more all round, kept this session, else downloaded */
		private GeoTiff square(long i, long j) throws IOException
		{
			long key = squareKey(i * TILE, j * TILE);
			synchronized (squares)
			{
				GeoTiff had = squares.get(key);
				if (had != null)
					return had;
			}
			double x0 = i * TILE - 1, y0 = j * TILE - 1, size = TILE + 2;
			double[] box = { x0, y0, x0 + size, y0 + size };
			pause(300);
			GeoTiff tiff;
			try
			{
				tiff = GeoTiff.read(coverage(x0, y0, size, format), box);
			}
			catch (IOException ex)
			{
				// another name for the same format
				if (!"GEOTIFF_FLOAT32".equals(format) || "cancelled".equals(ex.getMessage()) || Web.tooMany(ex))
					throw ex;
				format = "image/tiff";
				tiff = GeoTiff.read(coverage(x0, y0, size, format), box);
			}
			synchronized (squares)
			{
				squares.put(key, tiff);
			}
			return tiff;
		}

		/** @return a GeoTIFF of the square size m across from x0, y0 (RD New, m), a meter a pixel */
		private byte[] coverage(double x0, double y0, double size, String format) throws IOException
		{
			int pixels = (int) Math.round(size * PIXELS / TILE);
			String url = String.format(Locale.US,
				"%s?SERVICE=WCS&VERSION=1.0.0&REQUEST=GetCoverage&COVERAGE=dtm_05m&CRS=EPSG:28992&RESPONSE_CRS=EPSG:28992"
					+ "&BBOX=%.0f,%.0f,%.0f,%.0f&WIDTH=%d&HEIGHT=%d&FORMAT=%s",
				pdokAhn, x0, y0, x0 + size, y0 + size, pixels, pixels, URLEncoder.encode(format, "UTF-8"));
			byte[] bytes = Web.get(url);
			if (bytes.length > 0 && bytes[0] == '<')
			{
				// a service exception: its text
				String text = Web.text(bytes).replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
				throw new IOException("PDOK: " + (text.length() > 300 ? text.substring(0, 300) + "..." : text));
			}
			return bytes;
		}
	};

	/**
	 * France's IGN (Geoplateforme altimetry service): LiDAR HD's ground model, 0.5
	 * m, where it's been flown, and RGE ALTI, 1 m (lidar and aerial survey), where
	 * not yet
	 */
	public static final ElevationSource			IGN			= new ElevationSource("IGN LiDAR HD and RGE ALTI, 0.5 to 1 m (France)",
		"IGN LiDAR HD and RGE ALTI (Licence Ouverte 2.0) via the Geoplateforme", 1, 2)
	{
		/** the service's most points a request; its resources, finest first */
		private static final int		MOST		= 5000;
		private final String[]			resources	= { "ign_lidar_hd_mnt_mono_wld", "ign_rge_alti_wld" };

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, FRANCE) && !(lat >= 43.72 && lat <= 43.76 && lon >= 7.40 && lon <= 7.44)
				|| lat >= 41.3 && lat <= 43.1 && lon >= 8.5 && lon <= 9.6;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			int done = 0, total = 0;
			for (String resource : resources)
			{
				// the points the finer resources had nothing at
				List<Integer> left = new ArrayList<Integer>();
				for (int i = 0; i < lat.length; i++)
					if (Double.isNaN(z[i]) && valid(lat[i], lon[i]))
						left.add(i);
				total += left.size();
				for (int s = 0; s < left.size(); s += MOST)
				{
					int e = Math.min(left.size(), s + MOST);
					StringBuilder la = new StringBuilder(), lo = new StringBuilder();
					for (int k = s; k < e; k++)
					{
						la.append(k > s ? "|" : "").append(String.format(Locale.US, "%.7f", lat[left.get(k)]));
						lo.append(k > s ? "|" : "").append(String.format(Locale.US, "%.7f", lon[left.get(k)]));
					}
					// five requests a second at most
					pause(250);
					String json = "{\"lon\":\"" + lo + "\",\"lat\":\"" + la + "\",\"resource\":\"" + resource
						+ "\",\"delimiter\":\"|\",\"zonly\":\"true\",\"measures\":\"false\"}";
					byte[] bytes;
					try
					{
						bytes = Web.postJson(ignAltimetry, json);
					}
					catch (IOException ex)
					{
						throw new IOException("IGN: " + ex.getMessage());
					}
					Object answer = Json.parse(Web.text(bytes));
					List<Object> values = Json.array(answer, "elevations");
					if (values == null)
						throw new IOException("IGN: " + Web.text(bytes).replaceAll("\\s+", " ").trim());
					for (int k = s; k < e && k - s < values.size(); k++)
					{
						Object v = values.get(k - s);
						// -99999: nothing there
						if (v instanceof Double && (Double) v > -1000)
							z[left.get(k)] = (Double) v;
					}
					done += e - s;
					if (progress != null && !progress.done(done, total))
						throw new IOException("cancelled");
				}
			}
			return z;
		}
	};

	/**
	 * England's Environment Agency: its LIDAR composite ground model (DTM), 1 m,
	 * from its coverage service, in squares around the track in the National Grid
	 */
	public static final ElevationSource			EA			= new ElevationSource("Environment Agency LIDAR, 1 m (England)",
		"Environment Agency LIDAR Composite DTM 1 m (\u00a9 Environment Agency, Open Government Licence)", 1, 2)
	{
		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, ENGLAND);
		}

		/**
		 * The heights at the points, from the same 1 km GeoTIFF squares area fetches
		 * (so the track's edges, the barriers and the terrain map read the same
		 * pixels), only the squares the points are in: far fewer requests than a
		 * small square for each few points
		 */
		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			double[][] grid = new double[lat.length][];
			java.util.Set<Long> keys = new java.util.LinkedHashSet<Long>();
			List<long[]> squares = new ArrayList<long[]>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]))
					continue;
				grid[i] = BritishGrid.fromLatLon(lat[i], lon[i]);
				long sx = (long) Math.floor(grid[i][0] / AREA_TILE), sy = (long) Math.floor(grid[i][1] / AREA_TILE);
				if (keys.add(squareKey(grid[i][0], grid[i][1])))
					squares.add(new long[] { sx, sy });
			}
			if (squares.isEmpty())
				return z;
			java.util.Map<Long, List<GeoTiff>> bySquare = fetchSquares(squares, progress);
			for (int i = 0; i < lat.length; i++)
				if (grid[i] != null)
					z[i] = at(bySquare, grid[i][0], grid[i][1]);
			return z;
		}

		/** the squares a whole area is fetched in, m (a pixel a meter): halved where the service is too slow for one */
		private static final int	AREA_TILE	= 1000;
		/** the smallest square halving goes to, m */
		private static final int	SMALLEST	= 250;
		/** the least time between a whole area's requests, ms: longer, up to SLOWEST_PAUSE, each time the service says it's had too many */
		private static final int	AREA_PAUSE	= 2000;
		/** the longest time between a whole area's requests, ms */
		private static final int	SLOWEST_PAUSE	= 16000;
		/** the time between this area's requests, ms (see AREA_PAUSE) */
		private volatile int		areaPause	= AREA_PAUSE;

		@Override
		public boolean sendsAreas()
		{
			return true;
		}

		/**
		 * The terrain's outline (the box's sides, turned on the National Grid) and
		 * the 1 km squares of the Grid it touches, each fetched from the coverage
		 * service with a meter more all round, so a point near a square's side blends
		 * pixels on both sides of it. A square outside the survey (the sea, Wales,
		 * Scotland) has no heights; the area fails only when no square has any.
		 */
		@Override
		public Area area(double south, double west, double north, double east, double resolution, EdgeHeights.Progress progress)
			throws IOException
		{
			// the outline on the Grid: points along the box's sides, as the Grid is turned to latitude and longitude
			final int along = 16;
			double[][] outline = new double[4 * along][];
			for (int k = 0; k < along; k++)
			{
				double t = (double) k / along;
				outline[k] = BritishGrid.fromLatLon(south, west + (east - west) * t);
				outline[along + k] = BritishGrid.fromLatLon(south + (north - south) * t, east);
				outline[2 * along + k] = BritishGrid.fromLatLon(north, east - (east - west) * t);
				outline[3 * along + k] = BritishGrid.fromLatLon(north - (north - south) * t, west);
			}
			double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
			for (double[] p : outline)
			{
				minX = Math.min(minX, p[0]);
				minY = Math.min(minY, p[1]);
				maxX = Math.max(maxX, p[0]);
				maxY = Math.max(maxY, p[1]);
			}
			List<long[]> squares = new ArrayList<long[]>();
			for (long i = (long) Math.floor(minX / AREA_TILE); i * AREA_TILE < maxX; i++)
				for (long j = (long) Math.floor(minY / AREA_TILE); j * AREA_TILE < maxY; j++)
					if (touches(outline, i * AREA_TILE, j * AREA_TILE, AREA_TILE))
						squares.add(new long[] { i, j });

			final java.util.Map<Long, List<GeoTiff>> bySquare = fetchSquares(squares, progress);
			return (lat, lon) -> {
				double[] g = BritishGrid.fromLatLon(lat, lon);
				return at(bySquare, g[0], g[1]);
			};
		}

		/**
		 * Fetches the 1 km squares of the National Grid (their numbers east and north),
		 * two seconds or more apart (see areaPause). A square outside the survey (the sea,
		 * Wales, Scotland) has no heights; they fail only when no square has any, or
		 * the service still has too many requests after waiting.
		 * @return the pieces by the square they're for (squareKey)
		 */
		private java.util.Map<Long, List<GeoTiff>> fetchSquares(List<long[]> squares, EdgeHeights.Progress progress) throws IOException
		{
			final List<GeoTiff> pieces = new ArrayList<GeoTiff>();
			IOException last = null;
			int done = 0;
			areaPause = AREA_PAUSE;
			for (long[] square : squares)
			{
				try
				{
					fromTiles(square[0] * AREA_TILE, square[1] * AREA_TILE, AREA_TILE, pieces);
				}
				catch (IOException e)
				{
					if ("cancelled".equals(e.getMessage()))
						throw e;
					// still too many after waiting: the other squares would be turned away too
					if (Web.tooMany(e))
						throw new IOException("HTTP 429 from environment.data.gov.uk: the Environment Agency's service still had too many requests after waiting and asking again " + Web.RATE_WAITS + " times."
							+ " Try again later (its limit is for everyone asking from your network)"
							+ (Web.lastBusy().isEmpty() ? "." : ". It said: " + Web.lastBusy()));
					last = e;
				}
				done++;
				if (progress != null && !progress.done(done, squares.size()))
					throw new IOException("cancelled");
			}
			if (pieces.isEmpty())
				throw last != null ? last : new IOException("Environment Agency: no heights here");
			// each piece by its 1 km square, to find a point's quickly
			final java.util.Map<Long, List<GeoTiff>> bySquare = new java.util.HashMap<Long, List<GeoTiff>>();
			for (GeoTiff piece : pieces)
			{
				long key = squareKey(piece.left + piece.pixelX * piece.width / 2, piece.top - piece.pixelY * piece.height / 2);
				List<GeoTiff> list = bySquare.get(key);
				if (list == null)
					bySquare.put(key, list = new ArrayList<GeoTiff>());
				list.add(piece);
			}
			return bySquare;
		}

		/** @return the height at a point of the Grid, from the piece whose own square has it (each has a meter more all round, to blend across its sides); NaN for none */
		private double at(java.util.Map<Long, List<GeoTiff>> bySquare, double x, double y)
		{
			List<GeoTiff> list = bySquare.get(squareKey(x, y));
			if (list != null)
				for (GeoTiff piece : list)
					if (x >= piece.left + 1 && x <= piece.left + piece.pixelX * piece.width - 1 && y <= piece.top - 1
						&& y >= piece.top - piece.pixelY * piece.height + 1)
						return piece.at(x, y);
			return Double.NaN;
		}

		private long squareKey(double x, double y)
		{
			return ((long) Math.floor(x / AREA_TILE) << 32) ^ ((long) Math.floor(y / AREA_TILE) & 0xffffffffL);
		}

		/**
		 * Fetches the square size m across from (x0, y0) with a meter more all round,
		 * or its four quarters when the service is too slow or busy for it (HTTP 502,
		 * 503 or 504, or no answer in time)
		 */
		private void fetch(double x0, double y0, int size, List<GeoTiff> pieces) throws IOException
		{
			double[] box = { x0 - 1, y0 - 1, x0 + size + 1, y0 + size + 1 };
			// downloaded before (by the import, the barriers, the terrain map, or an
			// earlier try): not asked for again
			java.io.File file = kept(x0, y0, size);
			if (fresh(file))
				try
				{
					pieces.add(GeoTiff.read(java.nio.file.Files.readAllBytes(file.toPath()), box));
					return;
				}
				catch (IOException | RuntimeException damaged)
				{
					file.delete();
				}
			// its quarters were downloaded before, the service being too slow for it
			if (size > SMALLEST && quartersKept(x0, y0, size))
			{
				quarters(x0, y0, size, pieces);
				return;
			}
			// two seconds or more apart, longer each time the service turns one away (HTTP 429), which Web waits out
			pause(areaPause);
			int busy = Web.busyAnswers();
			String url = String.format(Locale.US,
				"%s?service=WCS&version=2.0.1&request=GetCoverage&coverageId=13787b9a-26a4-4775-8523-806d13af58fc__Lidar_Composite_Elevation_DTM_1m"
					+ "&format=image/tiff&geotiff:compression=Deflate&subset=E(%.0f,%.0f)&subset=N(%.0f,%.0f)",
				eaLidar, box[0], box[2], box[1], box[3]);
			byte[] bytes;
			try
			{
				bytes = size > SMALLEST ? Web.getOnce(url, null) : Web.getPatiently(url);
			}
			catch (IOException e)
			{
				if (Web.busyAnswers() != busy)
					areaPause = Math.min(SLOWEST_PAUSE, 2 * areaPause);
				if (size <= SMALLEST || !Web.tooSlow(e))
					throw e;
				quarters(x0, y0, size, pieces);
				return;
			}
			// slower while the service is busy, faster again as it answers
			areaPause = Web.busyAnswers() != busy ? Math.min(SLOWEST_PAUSE, 2 * areaPause) : Math.max(AREA_PAUSE, areaPause * 3 / 4);
			if (bytes.length > 0 && bytes[0] == '<')
			{
				// a service exception (outside the survey, say): its text
				String text = Web.text(bytes).replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
				throw new IOException("Environment Agency: " + (text.length() > 300 ? text.substring(0, 300) + "..." : text));
			}
			GeoTiff piece = GeoTiff.read(bytes, box);
			pieces.add(piece);
			keep(file, bytes);
		}

		/**
		 * The square size m across from (x0, y0), with a meter more all round, from the
		 * survey's 5 km tiles (downloaded once each and kept, see tile): a few large
		 * downloads, where the coverage service is asked for each square and turns
		 * many away (HTTP 429). From the coverage service when a tile can't be had.
		 */
		private void fromTiles(double x0, double y0, int size, List<GeoTiff> pieces) throws IOException
		{
			int w = size + 2;
			double left = x0 - 1, top = y0 + size + 1;
			float[] values = new float[w * w];
			Arrays.fill(values, Float.NaN);
			boolean any = false;
			try
			{
				for (long tx = (long) Math.floor(left / TILE_SIZE); tx * TILE_SIZE < left + w; tx++)
					for (long ty = (long) Math.floor((top - w) / TILE_SIZE); ty * TILE_SIZE < top; ty++)
					{
						// the square's own tile (a square is in one), and its neighbors' only
						// for the meter more all round when they're here already: not
						// downloaded for that
						boolean own = tx == (long) Math.floor(x0 / TILE_SIZE) && ty == (long) Math.floor(y0 / TILE_SIZE);
						byte[] tif = tile(tx * TILE_SIZE, ty * TILE_SIZE, own);
						if (tif == null)
							continue;
						GeoTiff part = GeoTiff.readWindow(tif, left, top, w, w);
						for (int i = 0; i < values.length; i++)
							if (!Float.isNaN(part.values[i]))
							{
								values[i] = part.values[i];
								any = true;
							}
					}
			}
			catch (IOException e)
			{
				if ("cancelled".equals(e.getMessage()) || Web.tooMany(e))
					throw e;
				// the tiles can't be had: the coverage service
				fetch(x0, y0, size, pieces);
				return;
			}
			if (!any)
				throw new IOException("Environment Agency: no survey here");
			pieces.add(GeoTiff.of(w, w, values, left, top, 1, 1));
		}

		/** the survey's tiles, m across */
		private static final int	TILE_SIZE	= 5000;
		/** the tiles read this session (the GeoTIFFs, about 70 MB each), by name; let go when memory's short */
		private final java.util.Map<String, java.lang.ref.SoftReference<byte[]>>	tiles	= new java.util.HashMap<String, java.lang.ref.SoftReference<byte[]>>();
		/** the tiles the survey doesn't have (the sea, say), by name, this session */
		private final java.util.Set<String>	noTiles	= new java.util.HashSet<String>();

		/**
		 * @return the GeoTIFF of the 5 km tile with its south west corner at (x0, y0):
		 *         kept (as the download page names it,
		 *         lidar_composite_dtm-2022-1-SP64se.zip; one downloaded by hand can be
		 *         put there), else downloaded and kept; null when the survey has none,
		 *         or it isn't here and isn't to be downloaded
		 */
		private synchronized byte[] tile(double x0, double y0, boolean download) throws IOException
		{
			String[] name = tileNames(x0, y0);
			if (name == null || noTiles.contains(name[0]))
				return null;
			java.lang.ref.SoftReference<byte[]> held = tiles.get(name[0]);
			byte[] tif = held == null ? null : held.get();
			if (tif != null)
				return tif;
			java.io.File file = new java.io.File(keptFolder, "lidar_composite_dtm-" + TILES_YEAR + "-1-" + name[0] + ".zip");
			if (file.isFile())
				try
				{
					tif = tifIn(java.nio.file.Files.readAllBytes(file.toPath()));
				}
				catch (IOException | RuntimeException damaged)
				{
					file.delete();
				}
			if (tif == null && !download)
				return null;
			if (tif == null)
			{
				pause(areaPause);
				byte[] zip;
				try
				{
					zip = Web.getPatiently(eaTiles + "/" + TILES_YEAR + "/1/" + name[1]);
				}
				catch (IOException e)
				{
					if (e.getMessage() != null && e.getMessage().startsWith("HTTP 404"))
					{
						noTiles.add(name[0]);
						return null;
					}
					throw e;
				}
				tif = tifIn(zip);
				keep(file, zip);
			}
			tiles.put(name[0], new java.lang.ref.SoftReference<byte[]>(tif));
			return tif;
		}

		/** @return the DTM GeoTIFF in a tile's zip */
		private byte[] tifIn(byte[] zip) throws IOException
		{
			try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip)))
			{
				for (java.util.zip.ZipEntry e; (e = in.getNextEntry()) != null;)
				{
					String n = e.getName().toLowerCase(Locale.ROOT);
					if (n.endsWith(".tif") || n.endsWith(".tiff"))
					{
						java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(e.getSize() > 0 ? (int) e.getSize() : 1 << 20);
						byte[] buffer = new byte[1 << 16];
						for (int r; (r = in.read(buffer)) > 0;)
							out.write(buffer, 0, r);
						return out.toByteArray();
					}
				}
			}
			throw new IOException("Environment Agency: the tile has no GeoTIFF");
		}

		/** fetches a square's four quarters, each on its own: one outside the survey doesn't lose the others */
		private void quarters(double x0, double y0, int size, List<GeoTiff> pieces) throws IOException
		{
			int half = size / 2, fetched = pieces.size();
			IOException last = null;
			for (double[] q : new double[][] { { x0, y0 }, { x0 + half, y0 }, { x0, y0 + half }, { x0 + half, y0 + half } })
				try
				{
					fetch(q[0], q[1], half, pieces);
				}
				catch (IOException quarter)
				{
					if ("cancelled".equals(quarter.getMessage()) || Web.tooMany(quarter))
						throw quarter;
					last = quarter;
				}
			if (pieces.size() == fetched && last != null)
				throw last;
		}

		/** how long a downloaded square is kept, ms (the composite is remade once a year) */
		private static final long	KEEP		= 180L * 24 * 60 * 60 * 1000;
		/** where the downloaded squares are kept between sessions, as downloaded (GeoTIFFs) */
		private final java.io.File	keptFolder	= new java.io.File(new java.io.File(System.getProperty("user.home"), ".trackeditor"), "ea-lidar");

		/** @return the file the square size m across from (x0, y0) is kept in */
		private java.io.File kept(double x0, double y0, int size)
		{
			return new java.io.File(keptFolder, String.format(Locale.US, "%.0f-%.0f-%d.tif", x0, y0, size));
		}

		private boolean fresh(java.io.File file)
		{
			return file.isFile() && System.currentTimeMillis() - file.lastModified() < KEEP;
		}

		/** @return whether any of a square's quarters (or theirs) was downloaded before */
		private boolean quartersKept(double x0, double y0, int size)
		{
			int half = size / 2;
			if (half < SMALLEST)
				return false;
			for (double[] q : new double[][] { { x0, y0 }, { x0 + half, y0 }, { x0, y0 + half }, { x0 + half, y0 + half } })
				if (fresh(kept(q[0], q[1], half)) || quartersKept(q[0], q[1], half))
					return true;
			return false;
		}

		/** keeps a downloaded square; not kept when it can't be written: downloaded again next time */
		private void keep(java.io.File file, byte[] bytes)
		{
			try
			{
				keptFolder.mkdirs();
				java.io.File part = new java.io.File(keptFolder, file.getName() + ".part");
				java.nio.file.Files.write(part.toPath(), bytes);
				java.nio.file.Files.move(part.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
			catch (IOException | RuntimeException e)
			{
				// downloaded again next time
			}
		}

		/** @return whether a point is inside a ring */
		private boolean inside(double[][] ring, double x, double y)
		{
			boolean in = false;
			for (int i = 0, j = ring.length - 1; i < ring.length; j = i++)
				if ((ring[i][1] > y) != (ring[j][1] > y) && x < (ring[j][0] - ring[i][0]) * (y - ring[i][1]) / (ring[j][1] - ring[i][1]) + ring[i][0])
					in = !in;
			return in;
		}

		/** @return whether the segments p to q and r to s cross */
		private boolean crosses(double[] p, double[] q, double[] r, double[] s)
		{
			double d1 = side(r, s, p), d2 = side(r, s, q), d3 = side(p, q, r), d4 = side(p, q, s);
			return ((d1 > 0) != (d2 > 0)) && ((d3 > 0) != (d4 > 0));
		}

		private double side(double[] a, double[] b, double[] c)
		{
			return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
		}

		/** @return whether a square (from x0, y0, size m across) touches the outline (a ring of points, inside included) */
		private boolean touches(double[][] outline, double x0, double y0, double size)
		{
			double x1 = x0 + size, y1 = y0 + size;
			for (double[] p : outline)
				if (p[0] >= x0 && p[0] <= x1 && p[1] >= y0 && p[1] <= y1)
					return true;
			double[][] corners = { { x0, y0 }, { x1, y0 }, { x1, y1 }, { x0, y1 } };
			for (double[] c : corners)
				if (inside(outline, c[0], c[1]))
					return true;
			for (int i = 0; i < outline.length; i++)
			{
				double[] a = outline[i], b = outline[(i + 1) % outline.length];
				for (int k = 0; k < 4; k++)
					if (crosses(a, b, corners[k], corners[(k + 1) % 4]))
						return true;
			}
			return false;
		}
	};


	/**
	 * Mainland Norway: Kartverket's National Detailed Elevation Model (NDH),
	 * Digital Terrain Model (DTM1), at 1 m. The WCS services are split among
	 * ETRS89 / UTM zones 32N, 33N and 35N (EPSG:25832, 25833 and 25835).
	 * Heights are metres in the Norwegian NN2000 vertical datum.
	 */
	public static final ElevationSource			NORWAY		= new ElevationSource("Kartverket NDH DTM1, 1 m (mainland Norway)",
		"Kartverket Nasjonal detaljert høydemodell (NDH), DTM1 (CC BY 4.0) via Geonorge WCS", 1, 2)
	{
		/** A modest square around each group of points; WCS requests stay well below its pixel limit. */
		private static final int TILE = 400;
		private final Projections.Projection[] projections = {
			Projections.utm(32, false), Projections.utm(33, false), Projections.utm(35, false)
		};
		private final String	kartverketDtm32	= "https://wcs.geonorge.no/skwms1/wcs.hoyde-dtm-nhm-25832";
		private final String	kartverketDtm33	= "https://wcs.geonorge.no/skwms1/wcs.hoyde-dtm-nhm-25833";
		private final String	kartverketDtm35	= "https://wcs.geonorge.no/skwms1/wcs.hoyde-dtm-nhm-25835";
		private final String[] services = { kartverketDtm32, kartverketDtm33, kartverketDtm35 };
		private final String[] coverages = { "nhm_dtm_topo_25832", "nhm_dtm_topo_25833", "nhm_dtm_topo_25835" };

		/** Select the national UTM service used for this longitude. */
		private int zone(double lon)
		{
			return lon < 12 ? 0 : lon < 24 ? 1 : 2;
		}

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, NORWAY_MAINLAND);
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			double[] x = new double[lat.length], y = new double[lat.length];
			int[] zones = new int[lat.length];
			java.util.Map<String, List<Integer>> tiles = new java.util.TreeMap<String, List<Integer>>();

			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
					continue;
				int zone = zone(lon[i]);
				zones[i] = zone;
				double[] p = projections[zone].project(lat[i], lon[i]);
				x[i] = p[0];
				y[i] = p[1];
				String key = zone + " " + (long) Math.floor(x[i] / TILE) + " " + (long) Math.floor(y[i] / TILE);
				List<Integer> list = tiles.get(key);
				if (list == null)
					tiles.put(key, list = new ArrayList<Integer>());
				list.add(i);
			}

			int done = 0;
			for (List<Integer> points : tiles.values())
			{
				int first = points.get(0), zone = zones[first];
				double x0 = Math.floor(x[first] / TILE) * TILE;
				double y0 = Math.floor(y[first] / TILE) * TILE;
				pause(300);
				GeoTiff tiff = GeoTiff.read(coverage(zone, x0, y0),
					new double[] { x0, y0, x0 + TILE, y0 + TILE });
				for (int i : points)
					z[i] = tiff.at(x[i], y[i]);
				done += points.size();
				if (progress != null && !progress.done(done, lat.length))
					throw new IOException("cancelled");
			}
			return z;
		}

		/** @return a 1 m GeoTIFF for a square in the selected UTM zone */
		private byte[] coverage(int zone, double x0, double y0) throws IOException
		{
			String url = String.format(Locale.US,
				"%s?SERVICE=WCS&VERSION=1.0.0&REQUEST=GetCoverage&COVERAGE=%s&CRS=EPSG:%d"
					+ "&BBOX=%.0f,%.0f,%.0f,%.0f&WIDTH=%d&HEIGHT=%d&FORMAT=GeoTIFF",
				services[zone], coverages[zone], zone == 0 ? 25832 : zone == 1 ? 25833 : 25835,
				x0, y0, x0 + TILE, y0 + TILE, TILE, TILE);
			byte[] bytes = Web.get(url);
			if (bytes.length > 0 && bytes[0] == '<')
			{
				String text = Web.text(bytes).replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
				throw new IOException("Kartverket: " + (text.length() > 300 ? text.substring(0, 300) + "..." : text));
			}
			return bytes;
		}
	};

	/**
	 * Spain's IGN: its digital terrain model MDT05 (5 m, from the PNOA lidar flights)
	 * from IDEE's INSPIRE coverage service, in squares around the track in latitude
	 * and longitude (ETRS89, which GPS's WGS84 matches to well under a meter there)
	 */
	public static final ElevationSource			SPAIN		= new ElevationSource("IGN MDT05, 5 m (Spain)",
		"IGN MDT05 (CC BY 4.0 scne.es) via IDEE", 5, 4)
	{
		/**
		 * each square fetched, m, and its pixels across: the model's own 5 m cells. It's
		 * asked for in UTM metres, where the service has it at full precision: in
		 * latitude and longitude it has much of it in whole metres.
		 */
		private static final double					TILE		= 500;
		private static final int					PIXELS		= 100;
		/** the mainland, the Balearic Islands, Ceuta and Melilla: ETRS89 / UTM zone 30N, EPSG:25830 */
		private final Projections.Projection			mainland	= Projections.utm(30, false);
		/** the Canary Islands: REGCAN95 / UTM zone 28N, EPSG:4083 */
		private final Projections.Projection			islands		= Projections.utm(28, false);

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, SPAIN_MAINLAND) && !(lat >= 42.42 && lat <= 42.66 && lon >= 1.40 && lon <= 1.79)
				// the Balearic and Canary Islands, Ceuta and Melilla
				|| lat >= 38.6 && lat <= 40.15 && lon >= 1.15 && lon <= 4.4
				|| canaries(lat, lon)
				|| lat >= 35.85 && lat <= 35.93 && lon >= -5.40 && lon <= -5.26
				|| lat >= 35.25 && lat <= 35.33 && lon >= -2.98 && lon <= -2.91;
		}

		private boolean canaries(double lat, double lon)
		{
			return lat >= 27.6 && lat <= 29.45 && lon >= -18.2 && lon <= -13.3;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			// each point in its UTM zone's metres, and the squares they're in
			double[] x = new double[lat.length], y = new double[lat.length];
			boolean[] island = new boolean[lat.length];
			java.util.Map<String, List<Integer>> tiles = new java.util.TreeMap<String, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]))
					continue;
				island[i] = canaries(lat[i], lon[i]);
				double[] p = (island[i] ? islands : mainland).project(lat[i], lon[i]);
				x[i] = p[0];
				y[i] = p[1];
				String key = (island[i] ? "28 " : "30 ") + (long) Math.floor(x[i] / TILE) + " " + (long) Math.floor(y[i] / TILE);
				List<Integer> list = tiles.get(key);
				if (list == null)
					tiles.put(key, list = new ArrayList<Integer>());
				list.add(i);
			}
			int done = 0;
			for (List<Integer> points : tiles.values())
			{
				int first = points.get(0);
				double x0 = Math.floor(x[first] / TILE) * TILE, y0 = Math.floor(y[first] / TILE) * TILE;
				pause(300);
				AsciiGrid grid = AsciiGrid.read(coverage(island[first], x0, y0));
				for (int i : points)
					z[i] = grid.at(x[i], y[i]);
				done += points.size();
				if (progress != null && !progress.done(done, lat.length))
					throw new IOException("cancelled");
			}
			return z;
		}

		/**
		 * @return an ASCII grid (ArcGrid) of the square from x0, y0 (UTM metres, zone 28
		 *         for the Canary Islands, else 30), a cell bigger all round, so a point
		 *         anywhere in the square is between four cells' centers
		 */
		private byte[] coverage(boolean canaries, double x0, double y0) throws IOException
		{
			double cell = TILE / PIXELS;
			String url = String.format(Locale.US,
				"%s?SERVICE=WCS&VERSION=1.0.0&REQUEST=GetCoverage&COVERAGE=%s&CRS=%s"
					+ "&BBOX=%.1f,%.1f,%.1f,%.1f&WIDTH=%d&HEIGHT=%d&FORMAT=ArcGrid&INTERPOLATIONMETHOD=bilinear",
				ideeMdt, canaries ? "Elevacion4083_5" : "Elevacion25830_5", canaries ? "EPSG:4083" : "EPSG:25830",
				x0 - cell, y0 - cell, x0 + TILE + cell, y0 + TILE + cell, PIXELS + 2, PIXELS + 2);
			byte[] bytes = Web.get(url);
			if (bytes.length > 0 && bytes[0] == '<')
			{
				// a service exception: its text
				String text = Web.text(bytes).replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
				throw new IOException("IDEE: " + (text.length() > 300 ? text.substring(0, 300) + "..." : text));
			}
			return bytes;
		}
	};

	/**
	 * Japan: the Geospatial Information Authority of Japan's elevation tiles (GSI
	 * Tiles, Fundamental Geospatial Data Digital Elevation Model), in Web Mercator
	 * tiles of 256 by 256 heights (text: rows north to south, commas between, "e"
	 * for none, metres; each the height at its pixel's middle). The 5 m ones at zoom
	 * 15 where Japan has them (DEM5A from airborne laser, 0.3 m; DEM5B and DEM5C from
	 * photos), else the 10 m one at zoom 14 (DEM10B from the maps' contours, 5 m).
	 */
	public static final ElevationSource			JAPAN		= new ElevationSource("GSI DEM, 5 to 10 m (Japan)",
		"GSI Tiles elevation tiles (Fundamental Geospatial Data Digital Elevation Model), Geospatial Information Authority of Japan", 5, 4)
	{
		/** the layers, finest first, and the zoom each is at */
		private final String[]						LAYERS	= { "dem5a", "dem5b", "dem5c", "dem" };
		private final int[]							ZOOMS	= { 15, 15, 15, 14 };
		/** the tiles fetched: their heights, row by row from the north, null for none there */
		private final java.util.Map<String, float[]>	tiles	= new java.util.HashMap<String, float[]>();

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, JAPAN_MAIN)
				// the Ryukyu Islands, short of Taiwan
				|| lat >= 24.0 && lat <= 29.0 && lon >= 122.9 && lon <= 131.4;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			// each tile fetched once a time (a tile's heights are 256 KB: not kept after)
			synchronized (tiles)
			{
				tiles.clear();
			}
			for (int i = 0; i < lat.length; i++)
			{
				if (valid(lat[i], lon[i]) && Math.abs(lat[i]) < 85)
					for (int k = 0; k < LAYERS.length && Double.isNaN(z[i]); k++)
					{
						z[i] = height(LAYERS[k], ZOOMS[k], lat[i], lon[i]);
						// (the 10 m layer where there's no 5 m one)
						if (!Double.isNaN(z[i]) && LAYERS[k].equals("dem"))
							fellBack(i, 10);
					}
				if (progress != null && (i % 50 == 49 || i == lat.length - 1) && !progress.done(i + 1, lat.length))
					throw new IOException("cancelled");
			}
			return z;
		}

		/** @return the layer's height there, between the four nearest; NaN where any of them has none */
		private double height(String layer, int zoom, double lat, double lon) throws IOException
		{
			double size = 256 * Math.pow(2, zoom);
			double s = Math.sin(Math.toRadians(lat));
			// the pixels' middles are half a pixel in
			double px = (lon + 180) / 360 * size - 0.5;
			double py = (0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)) * size - 0.5;
			long x0 = (long) Math.floor(px), y0 = (long) Math.floor(py);
			double fx = px - x0, fy = py - y0;
			double a = at(layer, zoom, x0, y0), b = at(layer, zoom, x0 + 1, y0);
			double c = at(layer, zoom, x0, y0 + 1), d = at(layer, zoom, x0 + 1, y0 + 1);
			return (a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy;
		}

		/** @return the layer's height at a pixel of the whole map at that zoom, NaN for none */
		private double at(String layer, int zoom, long x, long y) throws IOException
		{
			long n = 1L << zoom;
			if (y < 0 || y >= n * 256)
				return Double.NaN;
			x = ((x % (n * 256)) + n * 256) % (n * 256);
			float[] tile = tile(layer, zoom, x / 256, y / 256);
			return tile == null ? Double.NaN : tile[(int) (y % 256) * 256 + (int) (x % 256)];
		}

		private float[] tile(String layer, int zoom, long tx, long ty) throws IOException
		{
			String key = layer + "/" + zoom + "/" + tx + "/" + ty;
			synchronized (tiles)
			{
				if (tiles.containsKey(key))
					return tiles.get(key);
			}
			float[] heights = null;
			pause(100);
			try
			{
				heights = parseTile(Web.text(Web.get(gsiTiles + "/" + key + ".txt")));
			}
			catch (IOException e)
			{
				// none there: the 5 m ones cover parts of Japan only
				if (e.getMessage() == null || !e.getMessage().startsWith("HTTP 404"))
					throw new IOException("GSI elevation tiles: " + e.getMessage(), e);
			}
			synchronized (tiles)
			{
				tiles.put(key, heights);
			}
			return heights;
		}
	};

	/** @return a GSI elevation tile's heights, row by row from the north: NaN for "e" (none) */
	static float[] parseTile(String text) throws IOException
	{
		float[] heights = new float[256 * 256];
		Arrays.fill(heights, Float.NaN);
		String[] rows = text.split("\r?\n");
		for (int r = 0; r < rows.length && r < 256; r++)
		{
			String[] values = rows[r].split(",");
			for (int c = 0; c < values.length && c < 256; c++)
			{
				String v = values[c].trim();
				if (v.isEmpty() || v.equals("e"))
					continue;
				try
				{
					heights[r * 256 + c] = Float.parseFloat(v);
				}
				catch (NumberFormatException e)
				{
					throw new IOException("GSI elevation tile: not a height: " + (v.length() > 20 ? v.substring(0, 20) : v));
				}
			}
		}
		return heights;
	}

	/**
	 * Japan's main islands, Tsushima and the islands south to Yakushima, roughly
	 * (latitude, longitude, degrees): short of Korea and Russia
	 */
	private static final double[][]	JAPAN_MAIN	= { { 30.2, 129.4 }, { 33.0, 128.9 }, { 34.1, 129.1 }, { 34.75, 129.2 }, { 34.75, 129.6 },
		{ 34.3, 130.6 }, { 35.6, 132.3 }, { 36.6, 133.0 }, { 37.6, 136.5 }, { 38.4, 138.0 }, { 41.3, 139.7 }, { 42.3, 139.2 }, { 43.4, 140.2 },
		{ 45.6, 141.4 }, { 45.6, 142.1 }, { 44.4, 145.4 }, { 43.8, 145.6 }, { 43.4, 146.0 }, { 42.8, 144.0 }, { 41.3, 141.6 }, { 39.9, 142.3 },
		{ 37.9, 141.3 }, { 35.6, 141.0 }, { 34.5, 140.1 }, { 33.0, 140.0 }, { 33.3, 135.9 }, { 32.6, 134.3 }, { 31.0, 131.6 },
		{ 30.2, 131.2 }, { 30.0, 130.3 } };

	public static final ElevationSource			NZ_DEM		= new OpenTopoData("NZ DEM, 8 m (New Zealand)",
		"LINZ NZ 8m DEM (CC BY 4.0) via Open Topo Data", "nzdem8m", 8, 4)
	{
		@Override
		public boolean covers(double lat, double lon)
		{
			return lat >= -48 && lat <= -34 && lon >= 166 && lon <= 179;
		}
	};

	/**
	 * Baden-Wuerttemberg's DGM1 bare-earth terrain model, downloaded as GeoTIFF
	 * from the LGL INSPIRE WCS. The service uses ETRS89 / UTM zone 32N (EPSG:25832).
	 */
	public static final ElevationSource			BW_DGM1		= new ElevationSource("Baden-Wuerttemberg DGM1, 1 m",
		"Digitales Gelaendemodell DGM1 (LGL Baden-Wuerttemberg, DL-DE BY 2.0) via LGL INSPIRE WCS", 1, 2)
	{
		private static final int TILE = 400;
		private static final String WCS = "https://owsproxy.lgl-bw.de/owsproxy/wcs/WCS_INSP_BW_Hoehe_Coverage_DGM1";
		private static final String COVERAGE = "EL.ElevationGridCoverage";
		private static final String CRS = "http://www.opengis.net/def/crs/EPSG/0/25832";
		private final Projections.Projection projection = Projections.utm(32, false);

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, BADEN_WUERTTEMBERG);
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			double[][] xy = new double[lat.length][];
			java.util.Map<Long, List<Integer>> tiles = new java.util.TreeMap<Long, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
					continue;
				xy[i] = projection.project(lat[i], lon[i]);
				long key = ((long) Math.floor(xy[i][0] / TILE) << 32)
					^ ((long) Math.floor(xy[i][1] / TILE) & 0xffffffffL);
				List<Integer> points = tiles.get(key);
				if (points == null)
					tiles.put(key, points = new ArrayList<Integer>());
				points.add(i);
			}

			int done = 0;
			for (List<Integer> points : tiles.values())
			{
				int first = points.get(0);
				double x0 = Math.floor(xy[first][0] / TILE) * TILE;
				double y0 = Math.floor(xy[first][1] / TILE) * TILE;
				pause(300);
				GeoTiff tiff = GeoTiff.read(coverage(x0, y0), new double[] { x0, y0, x0 + TILE, y0 + TILE });
				for (int i : points)
					z[i] = tiff.at(xy[i][0], xy[i][1]);
				done += points.size();
				if (progress != null && !progress.done(done, lat.length))
					throw new IOException("cancelled");
			}
			return z;
		}

		/** Download one 400 m square in EPSG:25832 as a native-resolution GeoTIFF. */
		private byte[] coverage(double x0, double y0) throws IOException
		{
			String e = "E," + CRS + "(" + String.format(Locale.US, "%.0f,%.0f", x0, x0 + TILE) + ")";
			String n = "N," + CRS + "(" + String.format(Locale.US, "%.0f,%.0f", y0, y0 + TILE) + ")";
			String url = WCS + "?SERVICE=WCS&VERSION=2.0.1&REQUEST=GetCoverage&COVERAGEID=" + COVERAGE
				+ "&SUBSETTINGCRS=" + URLEncoder.encode(CRS, "UTF-8")
				+ "&SUBSET=" + URLEncoder.encode(e, "UTF-8")
				+ "&SUBSET=" + URLEncoder.encode(n, "UTF-8")
				+ "&FORMAT=" + URLEncoder.encode("image/tiff", "UTF-8");
			byte[] bytes = Web.get(url);
			if (bytes.length > 0 && bytes[0] == '<')
			{
				String text = Web.text(bytes).replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
				throw new IOException("Baden-Wuerttemberg DGM1: "
					+ (text.length() > 300 ? text.substring(0, 300) + "..." : text));
			}
			return bytes;
		}
	};

	/** Baden-Wuerttemberg, approximate state boundary (latitude, longitude). */
	private static final double[][]	BADEN_WUERTTEMBERG	= {
		{ 49.80, 7.60 }, { 49.80, 8.10 }, { 49.72, 8.45 }, { 49.62, 8.65 }, { 49.55, 8.95 },
		{ 49.55, 9.35 }, { 49.50, 9.65 }, { 49.40, 10.05 }, { 49.35, 10.45 }, { 48.95, 10.50 },
		{ 48.65, 10.45 }, { 48.35, 10.45 }, { 48.10, 10.40 }, { 47.80, 10.35 }, { 47.55, 10.25 },
		{ 47.55, 9.70 }, { 47.60, 9.35 }, { 47.55, 9.00 }, { 47.55, 8.60 }, { 47.55, 8.25 },
		{ 47.55, 7.80 }, { 47.65, 7.55 }, { 47.85, 7.55 }, { 48.05, 7.60 }, { 48.30, 7.55 },
		{ 48.55, 7.55 }, { 48.80, 7.60 }, { 49.05, 7.55 }, { 49.30, 7.55 }, { 49.55, 7.55 } };

	/** Flanders' terrain model's coverage service (DHMV II DTM, 1 m, ETRS89 latitude and longitude) */
	public static String	flandersDtm		= "https://geo.api.vlaanderen.be/el-dtm/wcs";
	/** Wallonia's terrain model's map service (MNT 2021-2022, 0.5 m), asked for a height at a time */
	public static String	walloniaMnt		= "https://geoservices.wallonie.be/arcgis/rest/services/RELIEF/WALLONIE_MNT_2021_2022/MapServer/identify";

	/**
	 * Belgium's regions' LIDAR terrain models: Flanders' DHMV II (1 m) from its
	 * coverage service, a piece of about 450 m at a time; and Wallonia's MNT
	 * 2021-2022 (0.5 m), which its map service only gives a height at a time
	 * (identify), so a few are asked at once. A point in Flanders' model's extent is
	 * asked of it first; one it has no height for (in Wallonia, or across the
	 * language border) of Wallonia's. Brussels has neither: no height there.
	 * What's downloaded is kept between sessions (see kept), and not asked for again.
	 */
	public static final ElevationSource			BELGIUM		= new ElevationSource("Flanders DHMV II 1 m, Wallonia LIDAR 0.5 m (Belgium)",
		"Digitaal Hoogtemodel Vlaanderen II DTM (Digitaal Vlaanderen) via its WCS; Relief de la Wallonie MNT 2021-2022 (Service public de Wallonie) via its map service",
		0.5, 2)
	{
		/** a piece of Flanders' model asked for, degrees: about 450 m by 420 m */
		private static final double	TILE_LAT	= 0.004, TILE_LON = 0.006;
		/** Flanders' model's extent (its coverage's), degrees */
		private static final double	FLANDERS_SOUTH	= 50.6275, FLANDERS_NORTH = 51.5595, FLANDERS_WEST = 2.4612, FLANDERS_EAST = 6.0122;
		/** how many heights are asked of Wallonia's map service at once */
		private static final int	AT_ONCE		= 6;
		/** a cell of Wallonia's heights as kept: about its model's pixel, m */
		private static final double	CELL		= 0.5;
		/** a block of kept cells, one file each, degrees: about 1.1 km by 0.7 km */
		private static final double	BLOCK		= 0.01;
		/** how many of Wallonia's heights are got before the new ones are kept (a stop doesn't lose them all) */
		private static final int	KEEP_EVERY	= 200;

		/**
		 * where downloads are kept between sessions: Flanders' pieces as downloaded
		 * (GeoTIFFs), and Wallonia's heights in blocks (text: each cell and its
		 * height, NaN where there's none). The models don't change, so they're kept
		 * until deleted
		 */
		private final java.io.File	kept		= new java.io.File(new java.io.File(System.getProperty("user.home"), ".trackeditor"), "belgium");
		/** Wallonia's kept heights read this session, by block, then cell */
		private final java.util.Map<String, java.util.Map<Long, Double>>	blocks	= new java.util.HashMap<String, java.util.Map<Long, Double>>();

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, BELGIUM_OUTLINE);
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			// Flanders' model: the points in its extent, by the piece they're in
			java.util.Map<Long, List<Integer>> tiles = new java.util.TreeMap<Long, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]) || lat[i] < FLANDERS_SOUTH || lat[i] > FLANDERS_NORTH
					|| lon[i] < FLANDERS_WEST || lon[i] > FLANDERS_EAST)
					continue;
				long key = ((long) Math.floor(lon[i] / TILE_LON) << 32) ^ ((long) Math.floor(lat[i] / TILE_LAT) & 0xffffffffL);
				List<Integer> points = tiles.get(key);
				if (points == null)
					tiles.put(key, points = new ArrayList<Integer>());
				points.add(i);
			}
			int asked = 0;
			for (List<Integer> points : tiles.values())
			{
				int first = points.get(0);
				GeoTiff tiff = flandersPiece((long) Math.floor(lon[first] / TILE_LON), (long) Math.floor(lat[first] / TILE_LAT));
				for (int i : points)
					z[i] = tiff.at(lon[i], lat[i]);
				asked += points.size();
				if (progress != null && !progress.done(asked, lat.length))
					throw new IOException("cancelled");
			}

			// Wallonia's: the rest in Belgium, kept ones from where they're kept, the
			// others a few at once
			final List<Integer> rest = new ArrayList<Integer>();
			for (int i = 0; i < lat.length; i++)
				if (Double.isNaN(z[i]) && valid(lat[i], lon[i]) && covers(lat[i], lon[i]))
				{
					Double had = keptHeight(lat[i], lon[i]);
					if (had != null)
						z[i] = had;
					else
						rest.add(i);
				}
			int done = lat.length - rest.size();
			if (progress != null && !progress.done(done, lat.length))
				throw new IOException("cancelled");
			if (rest.isEmpty())
				return z;
			// the heights got and not kept yet: latitude, longitude, height
			List<double[]> got = new ArrayList<double[]>();
			java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(AT_ONCE);
			try
			{
				List<java.util.concurrent.Future<Double>> answers = new ArrayList<java.util.concurrent.Future<Double>>();
				for (final int i : rest)
				{
					final double a = lat[i], o = lon[i];
					answers.add(pool.submit(() -> wallonia(a, o)));
				}
				for (int k = 0; k < rest.size(); k++)
				{
					try
					{
						int i = rest.get(k);
						z[i] = answers.get(k).get();
						got.add(new double[] { lat[i], lon[i], z[i] });
						if (got.size() >= KEEP_EVERY)
						{
							keepHeights(got);
							got.clear();
						}
					}
					catch (java.util.concurrent.ExecutionException e)
					{
						Throwable cause = e.getCause();
						throw cause instanceof IOException ? (IOException) cause : new IOException("Wallonia MNT: " + cause, cause);
					}
					catch (InterruptedException e)
					{
						Thread.currentThread().interrupt();
						throw new IOException("cancelled");
					}
					if (progress != null && !progress.done(++done, lat.length))
						throw new IOException("cancelled");
				}
			}
			finally
			{
				pool.shutdownNow();
				keepHeights(got);
			}
			return z;
		}

		/** @return Flanders' piece i across and j up (TILE_LON by TILE_LAT), as kept, else downloaded and kept */
		private GeoTiff flandersPiece(long i, long j) throws IOException
		{
			java.io.File file = new java.io.File(kept, "flanders-" + i + "-" + j + ".tif");
			if (file.isFile())
				try
				{
					return GeoTiff.read(java.nio.file.Files.readAllBytes(file.toPath()));
				}
				catch (IOException | RuntimeException spoiled)
				{
					file.delete();
				}
			pause(200);
			byte[] tif = flanders(j * TILE_LAT, i * TILE_LON, (j + 1) * TILE_LAT, (i + 1) * TILE_LON);
			GeoTiff tiff = GeoTiff.read(tif);
			write(file, tif);
			return tiff;
		}

		/** @return the block a point's in: its name (the file it's kept in) */
		private String block(double lat, double lon)
		{
			return "wallonia-" + (long) Math.floor(lat / BLOCK) + "-" + (long) Math.floor(lon / BLOCK);
		}

		/**
		 * @return the cell a point's in, about CELL m across, numbered in its block
		 *         (its east-west size from the block's middle latitude, so a block's
		 *         cells are the same however a point in it is reached)
		 */
		private long cell(double lat, double lon)
		{
			double middle = (Math.floor(lat / BLOCK) + 0.5) * BLOCK;
			long y = (long) Math.floor(lat * RacewayFit.EARTH_RADIUS * Math.PI / 180 / CELL);
			long x = (long) Math.floor(lon * RacewayFit.EARTH_RADIUS * Math.PI / 180 * Math.cos(Math.toRadians(middle)) / CELL);
			return (y << 32) ^ (x & 0xffffffffL);
		}

		/** @return the height kept for the cell a point's in (NaN: Wallonia's has none), or null when none is kept */
		private synchronized Double keptHeight(double lat, double lon)
		{
			return heightsIn(block(lat, lon)).get(cell(lat, lon));
		}

		/** @return a block's kept heights, read from its file the first time */
		private synchronized java.util.Map<Long, Double> heightsIn(String block)
		{
			java.util.Map<Long, Double> cells = blocks.get(block);
			if (cells != null)
				return cells;
			cells = new java.util.HashMap<Long, Double>();
			blocks.put(block, cells);
			java.io.File file = new java.io.File(kept, block + ".txt");
			if (file.isFile())
				try
				{
					for (String line : java.nio.file.Files.readAllLines(file.toPath(), java.nio.charset.StandardCharsets.US_ASCII))
					{
						String[] parts = line.trim().split(" ");
						if (parts.length == 2)
							cells.put(Long.parseLong(parts[0]), Double.parseDouble(parts[1]));
					}
				}
				catch (IOException | RuntimeException spoiled)
				{
					// what was read is used; the rest is asked for again
				}
			return cells;
		}

		/** Keeps heights got (latitude, longitude, height each), adding them to their blocks' files. */
		private synchronized void keepHeights(List<double[]> got)
		{
			java.util.Map<String, StringBuilder> lines = new java.util.TreeMap<String, StringBuilder>();
			for (double[] g : got)
			{
				String block = block(g[0], g[1]);
				long cell = cell(g[0], g[1]);
				java.util.Map<Long, Double> cells = heightsIn(block);
				if (cells.containsKey(cell))
					continue;
				cells.put(cell, g[2]);
				StringBuilder text = lines.get(block);
				if (text == null)
					lines.put(block, text = new StringBuilder());
				text.append(cell).append(' ').append(Double.isNaN(g[2]) ? "NaN" : String.format(Locale.US, "%.3f", g[2])).append('\n');
			}
			for (java.util.Map.Entry<String, StringBuilder> e : lines.entrySet())
				try
				{
					kept.mkdirs();
					java.nio.file.Files.write(new java.io.File(kept, e.getKey() + ".txt").toPath(),
						e.getValue().toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII), java.nio.file.StandardOpenOption.CREATE,
						java.nio.file.StandardOpenOption.APPEND);
				}
				catch (IOException | RuntimeException notKept)
				{
					// asked for again next time
				}
		}

		/** Writes a downloaded piece where it's kept (through a temporary file, so a stop doesn't leave half a one). */
		private void write(java.io.File file, byte[] bytes)
		{
			try
			{
				kept.mkdirs();
				java.io.File part = new java.io.File(kept, file.getName() + ".part");
				java.nio.file.Files.write(part.toPath(), bytes);
				java.nio.file.Files.move(part.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
			catch (IOException | RuntimeException e)
			{
				// downloaded again next time
			}
		}

		/**
		 * @return a piece of Flanders' model, its GeoTIFF: latitude and longitude
		 *         (ETRS89), the service's own axes (a request in another frame is
		 *         turned away by its firewall)
		 */
		private byte[] flanders(double south, double west, double north, double east) throws IOException
		{
			String url = flandersDtm + "?SERVICE=WCS&VERSION=2.0.1&REQUEST=GetCoverage&COVERAGEID=EL.GridCoverage.DTM&FORMAT=image/tiff"
				+ String.format(Locale.US, "&SUBSET=y(%.6f,%.6f)&SUBSET=x(%.6f,%.6f)", south, north, west, east);
			byte[] bytes = Web.get(url);
			// the answer is multipart: its description, then the GeoTIFF
			for (int i = 0; i + 3 < bytes.length; i++)
				if (bytes[i] == 'I' && bytes[i + 1] == 'I' && bytes[i + 2] == 42 && bytes[i + 3] == 0
					|| bytes[i] == 'M' && bytes[i + 1] == 'M' && bytes[i + 2] == 0 && bytes[i + 3] == 42)
					return Arrays.copyOfRange(bytes, i, bytes.length);
			String text = Web.text(bytes).replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
			throw new IOException("Flanders DHMV: " + (text.length() > 300 ? text.substring(0, 300) + "..." : text));
		}

		/** @return Wallonia's model's height at a point (its map service's identify), NaN where it has none */
		private double wallonia(double lat, double lon) throws IOException
		{
			String url = walloniaMnt + String.format(Locale.US,
				"?f=json&geometryType=esriGeometryPoint&sr=4326&layers=all&tolerance=0&returnGeometry=false&imageDisplay=100,100,96"
					+ "&geometry=%.7f,%.7f&mapExtent=%.7f,%.7f,%.7f,%.7f",
				lon, lat, lon - 0.001, lat - 0.001, lon + 0.001, lat + 0.001);
			Object answer = Json.parse(Web.text(Web.get(url)));
			Object error = Json.object(answer, "error");
			if (error != null)
				throw new IOException("Wallonia MNT: " + Json.string(error, "message"));
			for (Object result : Json.array(answer, "results"))
			{
				java.util.Map<String, Object> attributes = Json.object(result, "attributes");
				if (attributes == null)
					continue;
				// the raster's value: "Pixel Value" ("Stretch.Pixel Value" as it's drawn), NoData where it has none
				for (java.util.Map.Entry<String, Object> a : attributes.entrySet())
					if (a.getKey().endsWith("Pixel Value"))
					{
						try
						{
							return Double.parseDouble(String.valueOf(a.getValue()).trim());
						}
						catch (NumberFormatException e)
						{
							return Double.NaN;
						}
					}
			}
			return Double.NaN;
		}
	};

	/** Belgium, roughly (latitude, longitude, degrees): a little generous along its borders and coast */
	private static final double[][]	BELGIUM_OUTLINE	= { { 51.37, 3.36 }, { 51.12, 2.52 }, { 50.82, 2.58 }, { 50.70, 2.88 }, { 50.69, 3.22 },
		{ 50.52, 3.38 }, { 50.47, 3.65 }, { 50.33, 3.78 }, { 50.29, 4.03 }, { 50.12, 4.18 }, { 49.96, 4.12 }, { 49.97, 4.48 },
		{ 50.16, 4.86 }, { 49.78, 4.84 }, { 49.78, 5.12 }, { 49.53, 5.45 }, { 49.48, 5.83 }, { 49.65, 5.92 }, { 49.86, 5.76 },
		{ 50.14, 6.15 }, { 50.34, 6.42 }, { 50.51, 6.35 }, { 50.65, 6.29 }, { 50.77, 6.05 }, { 50.79, 5.71 }, { 50.86, 5.65 },
		{ 51.04, 5.81 }, { 51.16, 5.86 }, { 51.28, 5.58 }, { 51.46, 5.06 }, { 51.51, 4.79 }, { 51.45, 4.55 }, { 51.38, 4.25 },
		{ 51.39, 4.21 }, { 51.28, 3.95 }, { 51.22, 3.56 }, { 51.27, 3.38 } };

	/** Emilia-Romagna's coverage services: the region's 0.5 m LIDAR terrain models, newest first */
	public static String	emiliaRomagnaWcs	= "https://servizigis.regione.emilia-romagna.it/wcs/";
	/** the surveys, newest first: the services' names */
	public static final String[]	EMILIA_ROMAGNA_SURVEYS	= { "dtmrer2025_26", "dtmrer2023_24", "dtmrer2022" };

	/**
	 * Emilia-Romagna's LIDAR terrain models, 0.5 m (RER 2022, 2023-24 and 2025-26,
	 * each covering part of the region: Imola and Faenza in 2022), from its coverage
	 * services, a piece of about 330 m at a time: at each point the newest survey
	 * with a height there. Where none has one, EU-DEM's (25 m). What's downloaded is
	 * kept between sessions (pieces with no data too), and not asked for again.
	 */
	public static final ElevationSource			EMILIA_ROMAGNA	= new ElevationSource("Emilia-Romagna LIDAR DTM, 0.5 m (Italy)",
		"DTM 0,5x0,5m RER 2022, 2023-24 and 2025-26 (Regione Emilia-Romagna, CC BY 4.0) via its WCS; elsewhere EU-DEM", 0.5, 2)
	{
		/** a piece asked for, degrees: about 320 m by 330 m */
		private static final double	TILE_LAT	= 0.003, TILE_LON = 0.004;
		/** its pixels, m */
		private static final double	PIXEL		= 0.5;
		/** where downloads are kept between sessions: the pieces as downloaded (GeoTIFFs), by survey and place */
		private final java.io.File	kept		= new java.io.File(new java.io.File(System.getProperty("user.home"), ".trackeditor"), "emilia-romagna");

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, EMILIA_ROMAGNA_OUTLINE);
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			java.util.Map<Long, List<Integer>> tiles = new java.util.TreeMap<Long, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
					continue;
				long key = ((long) Math.floor(lon[i] / TILE_LON) << 32) ^ ((long) Math.floor(lat[i] / TILE_LAT) & 0xffffffffL);
				List<Integer> points = tiles.get(key);
				if (points == null)
					tiles.put(key, points = new ArrayList<Integer>());
				points.add(i);
			}
			int asked = 0;
			for (List<Integer> points : tiles.values())
			{
				int first = points.get(0);
				long i = (long) Math.floor(lon[first] / TILE_LON), j = (long) Math.floor(lat[first] / TILE_LAT);
				// the newest survey first; an older one only for the points it left without
				List<Integer> left = points;
				for (String survey : EMILIA_ROMAGNA_SURVEYS)
				{
					if (left.isEmpty())
						break;
					GeoTiff tiff = piece(survey, i, j);
					List<Integer> still = new ArrayList<Integer>();
					for (int p : left)
					{
						z[p] = tiff.at(lon[p], lat[p]);
						if (Double.isNaN(z[p]))
							still.add(p);
					}
					left = still;
				}
				asked += points.size();
				if (progress != null && !progress.done(asked, lat.length))
					throw new IOException("cancelled");
			}

			// where no survey reaches: EU-DEM's
			List<Integer> rest = new ArrayList<Integer>();
			for (int i = 0; i < lat.length; i++)
				if (Double.isNaN(z[i]) && valid(lat[i], lon[i]))
					rest.add(i);
			if (!rest.isEmpty())
			{
				double[] rl = new double[rest.size()], ro = new double[rest.size()];
				for (int k = 0; k < rl.length; k++)
				{
					rl[k] = lat[rest.get(k)];
					ro[k] = lon[rest.get(k)];
				}
				double[] rz = EU_DEM.inner(rl, ro, progress == null ? null : (count, of) -> progress.done(lat.length - rest.size() + count, lat.length));
				for (int k = 0; k < rz.length; k++)
				{
					z[rest.get(k)] = rz[k];
					fellBack(rest.get(k), EU_DEM.resolution);
				}
			}
			return z;
		}

		/** @return a survey's piece i across and j up (TILE_LON by TILE_LAT), as kept, else downloaded and kept */
		private GeoTiff piece(String survey, long i, long j) throws IOException
		{
			java.io.File file = new java.io.File(kept, survey + "-" + i + "-" + j + ".tif");
			if (file.isFile())
				try
				{
					return GeoTiff.read(java.nio.file.Files.readAllBytes(file.toPath()));
				}
				catch (IOException | RuntimeException spoiled)
				{
					file.delete();
				}
			double south = j * TILE_LAT, west = i * TILE_LON, north = south + TILE_LAT, east = west + TILE_LON;
			double metersPerDegree = RacewayFit.EARTH_RADIUS * Math.PI / 180;
			int width = (int) Math.round(TILE_LON * metersPerDegree * Math.cos(Math.toRadians((south + north) / 2)) / PIXEL);
			int height = (int) Math.round(TILE_LAT * metersPerDegree / PIXEL);
			String url = emiliaRomagnaWcs + survey + String.format(Locale.US,
				"?SERVICE=WCS&VERSION=1.0.0&REQUEST=GetCoverage&COVERAGE=1&CRS=EPSG:4326&BBOX=%.6f,%.6f,%.6f,%.6f&WIDTH=%d&HEIGHT=%d&FORMAT=GeoTIFF",
				west, south, east, north, width, height);
			pause(200);
			byte[] bytes = Web.get(url);
			if (bytes.length < 4 || !(bytes[0] == 'I' && bytes[1] == 'I' || bytes[0] == 'M' && bytes[1] == 'M'))
			{
				String text = Web.text(bytes).replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
				throw new IOException("Emilia-Romagna DTM: " + (text.length() > 300 ? text.substring(0, 300) + "..." : text));
			}
			GeoTiff tiff = GeoTiff.read(bytes);
			try
			{
				kept.mkdirs();
				java.io.File part = new java.io.File(kept, file.getName() + ".part");
				java.nio.file.Files.write(part.toPath(), bytes);
				java.nio.file.Files.move(part.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
			catch (IOException | RuntimeException e)
			{
				// downloaded again next time
			}
			return tiff;
		}
	};

	/** Emilia-Romagna, roughly (latitude, longitude, degrees): a little generous along its borders and coast */
	private static final double[][]	EMILIA_ROMAGNA_OUTLINE	= { { 44.62, 9.16 }, { 45.02, 9.45 }, { 45.16, 9.85 }, { 45.08, 10.45 }, { 44.97, 10.90 },
		{ 45.00, 11.45 }, { 44.97, 12.05 }, { 44.85, 12.45 }, { 44.40, 12.38 }, { 44.10, 12.50 }, { 43.93, 12.80 }, { 43.82, 12.55 },
		{ 43.70, 12.15 }, { 43.88, 11.75 }, { 44.07, 11.40 }, { 44.17, 10.95 }, { 44.10, 10.30 }, { 44.38, 9.75 }, { 44.50, 9.25 } };

	/** INGV's WCS (2.0.1) of TINITALY, see TINITALY */
	public static String	tinitalyWcs		= "https://tinitaly.pi.ingv.it/TINItaly_1_1/wcs";

	/**
	 * Italy's TINITALY/1.1 DEM (INGV, 10 m, CC BY 4.0, cited as its doi asks): from
	 * the WCS, squares SQUARE across in its grid (UTM zone 32N, WGS84, 10 m cells
	 * from easting 312500 and northing 3930000), as GeoTIFFs kept between sessions;
	 * where it has none (the sea, across a border), EU-DEM's.
	 */
	public static final ElevationSource			TINITALY	= new ElevationSource("TINITALY, 10 m (Italy)",
		"TINITALY/1.1 (Tarquini et al. 2023, INGV, CC BY 4.0, doi:10.13127/tinitaly/1.1) via its WCS; elsewhere EU-DEM", 10, 10)
	{
		/** a square asked for, m (in the DEM's grid: 200 by 200 of its 10 m cells) */
		private static final double		SQUARE		= 2000;
		/** the coverage, and the names the WCS may give its grid's axes (tried in turn, the one that works kept) */
		private static final String		COVERAGE	= "TINItaly_1_1__tinitaly_dem";
		private final String[][]		AXES		= { { "E", "N" }, { "x", "y" }, { "Easting", "Northing" } };
		private volatile int			axes		= 0;
		private final Projections.Projection	utm			= Projections.utm(32, false);
		/** where downloads are kept between sessions: the squares as downloaded (GeoTIFFs), by place */
		private final java.io.File		kept		= new java.io.File(new java.io.File(System.getProperty("user.home"), ".trackeditor"), "tinitaly");

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, ITALY) || inside(lat, lon, SICILY) || inside(lat, lon, SARDINIA);
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			// the points by the square they're in, in the DEM's grid
			double[][] xy = new double[lat.length][];
			java.util.Map<Long, List<Integer>> squares = new java.util.TreeMap<Long, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
					continue;
				xy[i] = utm.project(lat[i], lon[i]);
				long key = ((long) Math.floor(xy[i][0] / SQUARE) << 32) ^ ((long) Math.floor(xy[i][1] / SQUARE) & 0xffffffffL);
				List<Integer> points = squares.get(key);
				if (points == null)
					squares.put(key, points = new ArrayList<Integer>());
				points.add(i);
			}
			int asked = 0;
			for (List<Integer> points : squares.values())
			{
				int first = points.get(0);
				GeoTiff tiff = square((long) Math.floor(xy[first][0] / SQUARE), (long) Math.floor(xy[first][1] / SQUARE));
				for (int p : points)
					z[p] = tiff == null ? Double.NaN : tiff.at(xy[p][0], xy[p][1]);
				asked += points.size();
				if (progress != null && !progress.done(asked, lat.length))
					throw new IOException("cancelled");
			}

			// where it has none: EU-DEM's
			List<Integer> rest = new ArrayList<Integer>();
			for (int i = 0; i < lat.length; i++)
				if (Double.isNaN(z[i]) && valid(lat[i], lon[i]))
					rest.add(i);
			if (!rest.isEmpty())
			{
				double[] rl = new double[rest.size()], ro = new double[rest.size()];
				for (int k = 0; k < rl.length; k++)
				{
					rl[k] = lat[rest.get(k)];
					ro[k] = lon[rest.get(k)];
				}
				double[] rz = EU_DEM.inner(rl, ro, progress == null ? null : (count, of) -> progress.done(lat.length - rest.size() + count, lat.length));
				for (int k = 0; k < rz.length; k++)
				{
					z[rest.get(k)] = rz[k];
					fellBack(rest.get(k), EU_DEM.resolution);
				}
			}
			return z;
		}

		/** @return the square i across and j up (SQUARE), as kept, else downloaded and kept; null outside the DEM's grid */
		private GeoTiff square(long i, long j) throws IOException
		{
			double x0 = i * SQUARE, y0 = j * SQUARE, x1 = x0 + SQUARE, y1 = y0 + SQUARE;
			// the DEM's grid: 312500 to 1320000 east, 3930000 to 5222500 north
			x0 = Math.max(x0, 312500);
			y0 = Math.max(y0, 3930000);
			x1 = Math.min(x1, 1320000);
			y1 = Math.min(y1, 5222500);
			if (x1 <= x0 || y1 <= y0)
				return null;
			java.io.File file = new java.io.File(kept, i + "-" + j + ".tif");
			if (file.isFile())
				try
				{
					return noData(GeoTiff.read(java.nio.file.Files.readAllBytes(file.toPath())));
				}
				catch (IOException | RuntimeException spoiled)
				{
					file.delete();
				}
			byte[] bytes = null;
			String problem = null;
			// the axes' names as the WCS has them: the ones that worked before first
			for (int n = 0; n < AXES.length; n++)
			{
				int a = (axes + n) % AXES.length;
				String url = tinitalyWcs + String.format(Locale.US,
					"?service=WCS&version=2.0.1&request=GetCoverage&coverageId=%s&format=image/tiff&subset=%s(%.0f,%.0f)&subset=%s(%.0f,%.0f)",
					COVERAGE, AXES[a][0], x0, x1, AXES[a][1], y0, y1);
				pause(200);
				byte[] answer;
				String text;
				try
				{
					answer = Web.get(url);
					text = null;
				}
				catch (IOException e)
				{
					// a WCS's exception comes as an error (HTTP 400 or 404), its text after
					if (e.getMessage() == null || !e.getMessage().startsWith("HTTP 4") || e.getMessage().startsWith("HTTP 429"))
						throw e;
					answer = new byte[0];
					text = e.getMessage();
				}
				if (answer.length >= 4 && (answer[0] == 'I' && answer[1] == 'I' || answer[0] == 'M' && answer[1] == 'M'))
				{
					bytes = answer;
					axes = a;
					break;
				}
				if (text == null)
					text = Web.text(answer).replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
				if (problem == null)
					problem = text;
				// another axis name only where the WCS says the name was wrong
				if (!text.toLowerCase(Locale.ROOT).contains("axis"))
					break;
			}
			if (bytes == null)
				throw new IOException("TINITALY: " + (problem == null ? "no answer" : problem.length() > 300 ? problem.substring(0, 300) + "..." : problem));
			GeoTiff tiff = noData(GeoTiff.read(bytes));
			try
			{
				kept.mkdirs();
				java.io.File part = new java.io.File(kept, file.getName() + ".part");
				java.nio.file.Files.write(part.toPath(), bytes);
				java.nio.file.Files.move(part.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
			catch (IOException | RuntimeException e)
			{
				// downloaded again next time
			}
			return tiff;
		}

		/** @return the DEM with its no-data cells (-9999) as NaN */
		private GeoTiff noData(GeoTiff tiff)
		{
			for (int k = 0; k < tiff.values.length; k++)
				if (!(tiff.values[k] > -1000) || tiff.values[k] == tiff.noData)
					tiff.values[k] = Float.NaN;
			return tiff;
		}
	};

	/**
	 * Italy's mainland, roughly (latitude, longitude, degrees): a little generous
	 * along the coasts (and Elba), close along the borders, Switzerland's Ticino left out
	 */
	private static final double[][]	ITALY		= { { 43.75, 7.48 }, { 44.13, 7.66 }, { 44.36, 6.88 }, { 44.68, 6.93 }, { 45.10, 6.62 }, { 45.45, 7.08 },
		{ 45.83, 6.78 }, { 45.93, 7.05 }, { 45.92, 7.88 }, { 46.47, 8.42 }, { 46.10, 8.70 }, { 45.98, 8.92 }, { 45.82, 9.03 }, { 46.02, 9.05 },
		{ 46.42, 9.28 }, { 46.50, 9.95 }, { 46.85, 10.45 }, { 46.88, 11.00 }, { 47.01, 11.50 }, { 47.10, 12.20 }, { 46.70, 12.90 },
		{ 46.56, 13.72 }, { 46.35, 13.62 }, { 45.95, 13.65 }, { 45.58, 13.92 }, { 45.62, 13.45 }, { 45.75, 13.10 }, { 45.45, 12.65 },
		{ 44.90, 12.70 }, { 44.15, 12.70 }, { 43.65, 13.70 }, { 42.95, 14.05 }, { 42.45, 14.40 }, { 42.05, 15.30 }, { 42.05, 16.30 },
		{ 41.30, 16.80 }, { 40.75, 18.05 }, { 40.20, 18.70 }, { 39.70, 18.55 }, { 40.30, 17.30 }, { 39.95, 16.80 }, { 39.40, 17.35 },
		{ 38.80, 17.40 }, { 37.82, 16.15 }, { 37.85, 15.55 }, { 38.30, 15.50 }, { 38.80, 15.70 }, { 39.45, 15.85 }, { 40.00, 15.45 },
		{ 40.50, 14.70 }, { 40.65, 13.75 }, { 41.20, 12.90 }, { 41.65, 12.10 }, { 42.30, 10.90 }, { 42.70, 9.95 }, { 43.50, 10.05 },
		{ 44.00, 9.65 }, { 44.25, 9.05 }, { 44.25, 8.40 }, { 43.80, 7.95 } };

	/** Sicily, roughly: a little generous along the coasts */
	private static final double[][]	SICILY		= { { 38.40, 12.20 }, { 37.60, 12.30 }, { 37.40, 12.80 }, { 36.90, 14.00 }, { 36.55, 15.05 },
		{ 37.00, 15.45 }, { 37.60, 15.35 }, { 38.35, 15.75 }, { 38.35, 14.50 }, { 38.30, 13.20 } };

	/** Sardinia, roughly: a little generous along the coasts */
	private static final double[][]	SARDINIA	= { { 41.35, 9.05 }, { 41.30, 9.60 }, { 40.90, 9.85 }, { 40.20, 9.80 }, { 39.40, 9.75 },
		{ 39.00, 9.65 }, { 38.80, 8.85 }, { 39.00, 8.30 }, { 39.40, 8.25 }, { 40.20, 8.30 }, { 40.60, 8.05 }, { 41.00, 8.10 }, { 41.15, 8.60 } };

	/** the Geoportale Nazionale's (MASE's) map service, where each region's LIDAR products are a map of their own */
	public static String	maseWms			= "http://wms.pcn.minambiente.it/ogc";
	/** Lombardy's LIDAR products' map on it, and its terrain model's layer (1 m) */
	public static final String	MASE_LOMBARDY_MAP	= "/ms_ogc/WMS_v1.3/servizi-LiDAR/LIDAR_LOMBARDIA.map", MASE_LOMBARDY_DTM = "EL.LIDAR.LOMBARDIA.1x1.DTM";

	/**
	 * Lombardy's LIDAR terrain model (DTM, 1 m) from the Ministry of the Environment's
	 * Piano Straordinario di Telerilevamento Ambientale (PST-A): surveyed along the
	 * rivers (the Lambro's takes in Monza's park), the coasts and some areas at risk,
	 * not the whole region. Its map service gives no heights but a height at a time
	 * (GetFeatureInfo: no coverage service, its images are colours), so a few are
	 * asked at once. Where it has none ("NoData"), TINITALY's (10 m). The heights got
	 * are kept between sessions (see kept), and not asked for again.
	 *
	 * Listed after TINITALY (ALL), so TINITALY stays the best source there for an
	 * elevation map (an area, which a height at a time is far too slow for), while the
	 * edges' heights (finest) take this one's wherever it has them.
	 */
	public static final ElevationSource			MASE_LOMBARDY	= new ElevationSource("MASE PST LiDAR DTM, 1 m (Lombardy, along its rivers)",
		"DTM LiDAR 1 m, Piano Straordinario di Telerilevamento Ambientale (Ministero dell'Ambiente e della Sicurezza Energetica, Geoportale Nazionale) via its map service; elsewhere TINITALY",
		1, 2)
	{
		/** how many heights are asked at once */
		private static final int		AT_ONCE		= 6;
		/** the least time between two asks, ms (an old map server: not too many at once) */
		private static final long		BETWEEN		= 100;
		/** a point's box as asked (its middle pixel answered), degrees either way: as the map service's viewer asks, about 100 m across */
		private static final double		BOX			= 0.0005;
		/** how many heights are got before the new ones are kept (a stop doesn't lose them all) */
		private static final int		KEEP_EVERY	= 200;
		/** the heights got, kept between sessions by cell (about the model's pixel), NaN where it has none: the model doesn't change */
		private final KeptHeights		kept		= new KeptHeights(new java.io.File(new java.io.File(System.getProperty("user.home"), ".trackeditor"), "mase"),
			"lombardy", 1, 0.01);

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, LOMBARDY);
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			// the kept ones from where they're kept, the others a few at once: one for
			// each cell, which the other points in it share
			List<Integer> rest = new ArrayList<Integer>();
			java.util.Map<String, Integer> asked = new java.util.HashMap<String, Integer>();
			int[] sameAs = new int[lat.length];
			Arrays.fill(sameAs, -1);
			for (int i = 0; i < lat.length; i++)
				if (valid(lat[i], lon[i]) && covers(lat[i], lon[i]))
				{
					Double had = kept.height(lat[i], lon[i]);
					if (had != null)
						z[i] = had;
					else
					{
						Integer first = asked.putIfAbsent(kept.key(lat[i], lon[i]), i);
						if (first == null)
							rest.add(i);
						else
							sameAs[i] = first;
					}
				}
			int done = lat.length - rest.size();
			if (progress != null && !progress.done(done, lat.length))
				throw new IOException("cancelled");
			if (!rest.isEmpty())
			{
				// the heights got and not kept yet: latitude, longitude, height
				List<double[]> got = new ArrayList<double[]>();
				java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(AT_ONCE);
				try
				{
					List<java.util.concurrent.Future<Double>> answers = new ArrayList<java.util.concurrent.Future<Double>>();
					for (final int i : rest)
					{
						final double a = lat[i], o = lon[i];
						answers.add(pool.submit(() -> ask(a, o)));
					}
					for (int k = 0; k < rest.size(); k++)
					{
						try
						{
							int i = rest.get(k);
							z[i] = answers.get(k).get();
							got.add(new double[] { lat[i], lon[i], z[i] });
							if (got.size() >= KEEP_EVERY)
							{
								kept.keep(got);
								got.clear();
							}
						}
						catch (java.util.concurrent.ExecutionException e)
						{
							Throwable cause = e.getCause();
							throw cause instanceof IOException ? (IOException) cause : new IOException("MASE LiDAR: " + cause, cause);
						}
						catch (InterruptedException e)
						{
							Thread.currentThread().interrupt();
							throw new IOException("cancelled");
						}
						if (progress != null && !progress.done(++done, lat.length))
							throw new IOException("cancelled");
					}
				}
				finally
				{
					pool.shutdownNow();
					kept.keep(got);
				}
				for (int i = 0; i < lat.length; i++)
					if (sameAs[i] >= 0)
						z[i] = z[sameAs[i]];
			}

			// where it has none: TINITALY's
			List<Integer> none = new ArrayList<Integer>();
			for (int i = 0; i < lat.length; i++)
				if (Double.isNaN(z[i]) && valid(lat[i], lon[i]))
					none.add(i);
			if (!none.isEmpty())
			{
				double[] nl = new double[none.size()], no = new double[none.size()];
				for (int k = 0; k < nl.length; k++)
				{
					nl[k] = lat[none.get(k)];
					no[k] = lon[none.get(k)];
				}
				double[] nz = TINITALY.inner(nl, no, null);
				for (int k = 0; k < nz.length; k++)
				{
					z[none.get(k)] = nz[k];
					fellBack(none.get(k), TINITALY.resolution);
				}
			}
			return z;
		}

		/** @return the model's height at a point (its map service's GetFeatureInfo), NaN where it has none */
		private double ask(double lat, double lon) throws IOException
		{
			// (WMS 1.3.0 in EPSG:4326: the box's latitude first)
			String url = maseWms + "?map=" + MASE_LOMBARDY_MAP + String.format(Locale.US,
				"&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetFeatureInfo&LAYERS=%s&QUERY_LAYERS=%s&STYLES=&CRS=EPSG:4326&BBOX=%.7f,%.7f,%.7f,%.7f"
					+ "&WIDTH=101&HEIGHT=101&I=50&J=50&INFO_FORMAT=text/plain&FEATURE_COUNT=1",
				MASE_LOMBARDY_DTM, MASE_LOMBARDY_DTM, lat - BOX, lon - BOX, lat + BOX, lon + BOX);
			pause(BETWEEN);
			String text = Web.text(Web.get(url));
			double z = maseHeight(text);
			if (Double.isNaN(z) && text.contains("ServiceException"))
			{
				String said = text.replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
				throw new IOException("MASE LiDAR: " + (said.length() > 300 ? said.substring(0, 300) + "..." : said));
			}
			return z;
		}
	};

	/**
	 * @return the height in a MASE LIDAR map's GetFeatureInfo answer (text/plain), NaN
	 *         when it has none: a block for each of the layer's rasters ("@2
	 *         Stretched value;Pixel Value;objectid;count; 183;183;184;243213157; @3
	 *         Stretched value;Pixel Value; 27;183.115997;"), the terrain model's the
	 *         one without an objectid (the other is an index), its "Pixel Value";
	 *         "NoData" (or nothing, outside its extent) where it has none
	 */
	static double maseHeight(String text)
	{
		double z = Double.NaN;
		if (text == null)
			return z;
		for (String block : text.split("@"))
		{
			String[] parts = block.trim().split(";");
			// the names, then as many values: the first part starts with the raster's number
			List<String> names = new ArrayList<String>(), values = new ArrayList<String>();
			boolean naming = true;
			for (int k = 0; k < parts.length; k++)
			{
				String p = parts[k].trim();
				if (k == 0)
					p = p.replaceFirst("^\\d+\\s*", "");
				if (p.isEmpty())
					continue;
				if (naming && (p.equals("NoData") || p.matches("[-+0-9.eE]+")))
					naming = false;
				(naming ? names : values).add(p);
			}
			int at = names.indexOf("Pixel Value");
			if (at < 0 || names.contains("objectid"))
				continue;
			z = Double.NaN;
			if (at < values.size())
				try
				{
					z = Double.parseDouble(values.get(at));
				}
				catch (NumberFormatException e)
				{
					// NoData
				}
		}
		return z;
	}

	/**
	 * Heights got a point at a time, kept between sessions: in blocks of about BLOCK
	 * degrees, a text file each (each cell and its height, NaN where there's none),
	 * by cells about CELL m across.
	 */
	static final class KeptHeights
	{
		private final java.io.File	folder;
		private final String		prefix;
		private final double		cell, block;
		/** the kept heights read this session, by block, then cell */
		private final java.util.Map<String, java.util.Map<Long, Double>>	blocks	= new java.util.HashMap<String, java.util.Map<Long, Double>>();

		KeptHeights(java.io.File folder, String prefix, double cell, double block)
		{
			this.folder = folder;
			this.prefix = prefix;
			this.cell = cell;
			this.block = block;
		}

		/** @return the block a point's in: its name (the file it's kept in) */
		private String block(double lat, double lon)
		{
			return prefix + "-" + (long) Math.floor(lat / block) + "-" + (long) Math.floor(lon / block);
		}

		/**
		 * @return the cell a point's in, numbered in its block (its east-west size from
		 *         the block's middle latitude, so a block's cells are the same however a
		 *         point in it is reached)
		 */
		private long cell(double lat, double lon)
		{
			double middle = (Math.floor(lat / block) + 0.5) * block;
			long y = (long) Math.floor(lat * RacewayFit.EARTH_RADIUS * Math.PI / 180 / cell);
			long x = (long) Math.floor(lon * RacewayFit.EARTH_RADIUS * Math.PI / 180 * Math.cos(Math.toRadians(middle)) / cell);
			return (y << 32) ^ (x & 0xffffffffL);
		}

		/** @return the cell a point's in, named: points with the same are kept as one */
		String key(double lat, double lon)
		{
			return block(lat, lon) + ":" + cell(lat, lon);
		}

		/** @return the height kept for the cell a point's in (NaN: none there), or null when none is kept */
		synchronized Double height(double lat, double lon)
		{
			return heightsIn(block(lat, lon)).get(cell(lat, lon));
		}

		/** @return a block's kept heights, read from its file the first time */
		private synchronized java.util.Map<Long, Double> heightsIn(String name)
		{
			java.util.Map<Long, Double> cells = blocks.get(name);
			if (cells != null)
				return cells;
			cells = new java.util.HashMap<Long, Double>();
			blocks.put(name, cells);
			java.io.File file = new java.io.File(folder, name + ".txt");
			if (file.isFile())
				try
				{
					for (String line : java.nio.file.Files.readAllLines(file.toPath(), java.nio.charset.StandardCharsets.US_ASCII))
					{
						String[] parts = line.trim().split(" ");
						if (parts.length == 2)
							cells.put(Long.parseLong(parts[0]), Double.parseDouble(parts[1]));
					}
				}
				catch (IOException | RuntimeException spoiled)
				{
					// what was read is used; the rest is asked for again
				}
			return cells;
		}

		/** Keeps heights got (latitude, longitude, height each), adding them to their blocks' files. */
		synchronized void keep(List<double[]> got)
		{
			java.util.Map<String, StringBuilder> lines = new java.util.TreeMap<String, StringBuilder>();
			for (double[] g : got)
			{
				String name = block(g[0], g[1]);
				long c = cell(g[0], g[1]);
				java.util.Map<Long, Double> cells = heightsIn(name);
				if (cells.containsKey(c))
					continue;
				cells.put(c, g[2]);
				StringBuilder text = lines.get(name);
				if (text == null)
					lines.put(name, text = new StringBuilder());
				text.append(c).append(' ').append(Double.isNaN(g[2]) ? "NaN" : String.format(Locale.US, "%.3f", g[2])).append('\n');
			}
			for (java.util.Map.Entry<String, StringBuilder> e : lines.entrySet())
				try
				{
					folder.mkdirs();
					java.nio.file.Files.write(new java.io.File(folder, e.getKey() + ".txt").toPath(),
						e.getValue().toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII), java.nio.file.StandardOpenOption.CREATE,
						java.nio.file.StandardOpenOption.APPEND);
				}
				catch (IOException | RuntimeException notKept)
				{
					// asked for again next time
				}
		}
	}

	/**
	 * Lombardy, roughly (latitude, longitude, degrees): a little generous along its
	 * borders, Switzerland's Ticino (Lugano) left out
	 */
	private static final double[][]	LOMBARDY	= { { 46.12, 8.70 }, { 45.72, 8.55 }, { 45.40, 8.65 }, { 45.30, 8.35 }, { 45.05, 8.50 },
		{ 44.65, 9.10 }, { 44.75, 9.45 }, { 45.05, 9.85 }, { 44.95, 10.45 }, { 44.88, 11.00 }, { 44.95, 11.50 }, { 45.15, 11.45 },
		{ 45.45, 10.70 }, { 45.80, 10.90 }, { 46.05, 10.60 }, { 46.65, 10.55 }, { 46.70, 10.10 }, { 46.45, 10.05 }, { 46.30, 9.60 },
		{ 46.55, 9.35 }, { 46.20, 9.10 }, { 46.00, 9.08 }, { 45.82, 9.05 }, { 45.85, 8.98 }, { 45.98, 8.85 } };

	/** NRCan's coverage service for its HRDEM mosaic (CanElevation series): the LIDAR terrain model, "dtm" */
	public static String	canadaWcs		= "https://datacube.services.geo.ca/wrapper/ogc/elevation-hrdem-mosaic";
	/** the pixels across a square asked for from it, each about 1 m on the ground */
	public static int		canadaPixels	= 512;

	/**
	 * Canada's HRDEM mosaic (Natural Resources Canada, 1 m, from airborne LIDAR,
	 * Open Government Licence - Canada): squares of about 512 m around the track from
	 * its WCS, in Web Mercator with pixels of about a meter on the ground (the
	 * scale for the latitude to the nearest degree, so squares at the same place
	 * are the same), kept in ~/.trackeditor/canada. Where it has no data (it covers
	 * the populated south, not all the north): SRTM, or Copernicus north of 60.
	 */
	public static final ElevationSource			CANADA		= new ElevationSource("HRDEM, 1 m (Canada)",
		"HRDEM Mosaic, CanElevation Series (Natural Resources Canada, Open Government Licence - Canada) via its WCS; elsewhere SRTM", 1, 2)
	{
		private final java.io.File	kept	= new java.io.File(new java.io.File(System.getProperty("user.home"), ".trackeditor"), "canada");

		@Override
		public boolean covers(double lat, double lon)
		{
			return inCanada(lat, lon);
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			int pixels = canadaPixels;
			// the points by square: the latitude's degree (the scale), and the square across and up
			double[][] xy = new double[lat.length][];
			java.util.Map<String, List<Integer>> squares = new java.util.TreeMap<String, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
					continue;
				xy[i] = Projections.WEB_MERCATOR.project(lat[i], lon[i]);
				long band = Math.round(lat[i]);
				double size = pixels / Math.cos(Math.toRadians(band));
				String key = band + " " + (long) Math.floor(xy[i][0] / size) + " " + (long) Math.floor(xy[i][1] / size);
				List<Integer> points = squares.get(key);
				if (points == null)
					squares.put(key, points = new ArrayList<Integer>());
				points.add(i);
			}
			int asked = 0;
			for (java.util.Map.Entry<String, List<Integer>> square : squares.entrySet())
			{
				String[] k = square.getKey().split(" ");
				GeoTiff tiff = square(Long.parseLong(k[0]), Long.parseLong(k[1]), Long.parseLong(k[2]), pixels);
				for (int p : square.getValue())
					z[p] = tiff.at(xy[p][0], xy[p][1]);
				asked += square.getValue().size();
				if (progress != null && !progress.done(asked, lat.length))
					throw new IOException("cancelled");
			}
			fillIn(z, lat, lon, progress);
			return z;
		}

		/** @return the square i across and j up (in the band's scale), as kept, else downloaded and kept */
		private GeoTiff square(long band, long i, long j, int pixels) throws IOException
		{
			double pixel = 1 / Math.cos(Math.toRadians(band)), size = pixels * pixel;
			double x0 = i * size, y0 = j * size;
			// WCS 1.1's box runs between the corner pixels' centers
			String url = canadaWcs + String.format(Locale.US,
				"?service=WCS&version=1.1.1&request=GetCoverage&identifier=dtm&format=image/geotiff"
					+ "&BoundingBox=%.4f,%.4f,%.4f,%.4f,urn:ogc:def:crs:EPSG::3857&GridBaseCRS=urn:ogc:def:crs:EPSG::3857&GridOffsets=%.7f,%.7f",
				x0 + pixel / 2, y0 + pixel / 2, x0 + size - pixel / 2, y0 + size - pixel / 2, pixel, -pixel);
			return withoutNoData(keptTiff(new java.io.File(kept, band + "_" + i + "_" + j + "_" + pixels + ".tif"), url, "HRDEM"));
		}
	};

	/** Geoscience Australia's coverage service for its 5 m terrain model from LIDAR */
	public static String	australiaWcs	= "https://services.ga.gov.au/gis/services/DEM_LiDAR_5m_2025/MapServer/WCSServer";
	/** the model's cells across a square asked for from it */
	public static int		australiaCells	= 400;

	/**
	 * Australia's 5 m terrain model derived from LIDAR (Geoscience Australia, CC BY
	 * 4.0): squares of 400 of its cells (about 2 km) on its own grid in GDA94
	 * latitude and longitude, so it sends its cells as they are, from its WCS, kept
	 * in ~/.trackeditor/australia. GDA94 is about 2 m from GPS's WGS84 now (the
	 * continent has moved), under half a cell, so the two are taken as one. It covers
	 * the populated coast and the larger towns; where it has no data (its no data is
	 * 0, so the sea and rivers are none too): SRTM.
	 */
	public static final ElevationSource			AUSTRALIA	= new ElevationSource("GA LIDAR DEM, 5 m (Australia)",
		"Digital Elevation Model (DEM) of Australia derived from LiDAR 5 Metre Grid (Geoscience Australia, CC BY 4.0) via its WCS; elsewhere SRTM", 5, 4)
	{
		/** the model's grid: the top left corner, and the cells' size (degrees) */
		private static final double	WEST	= 114.098579728147413 - 5.5063478185957097e-05 / 2, NORTH = -9.86610996464120404 + 5.16012325277870332e-05 / 2;
		private static final double	DX		= 5.5063478185957097e-05, DY = 5.16012325277870332e-05;
		private final java.io.File	kept	= new java.io.File(new java.io.File(System.getProperty("user.home"), ".trackeditor"), "australia");

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, AUSTRALIA_MAINLAND) || inside(lat, lon, TASMANIA);
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			int cells = australiaCells;
			java.util.Map<String, List<Integer>> squares = new java.util.TreeMap<String, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
					continue;
				String key = (long) Math.floor((lon[i] - WEST) / (cells * DX)) + " " + (long) Math.floor((NORTH - lat[i]) / (cells * DY));
				List<Integer> points = squares.get(key);
				if (points == null)
					squares.put(key, points = new ArrayList<Integer>());
				points.add(i);
			}
			int asked = 0;
			for (java.util.Map.Entry<String, List<Integer>> square : squares.entrySet())
			{
				String[] k = square.getKey().split(" ");
				long i = Long.parseLong(k[0]), j = Long.parseLong(k[1]);
				double west = WEST + i * cells * DX, north = NORTH - j * cells * DY;
				String url = australiaWcs + String.format(Locale.US,
					"?service=WCS&version=1.0.0&request=GetCoverage&coverage=1&format=GeoTIFF&crs=EPSG:4283&bbox=%.9f,%.9f,%.9f,%.9f&width=%d&height=%d",
					west, north - cells * DY, west + cells * DX, north, cells, cells);
				GeoTiff tiff = keptTiff(new java.io.File(kept, i + "_" + j + "_" + cells + ".tif"), url, "Geoscience Australia");
				// its no data is 0 (there's no tag for it)
				for (int v = 0; v < tiff.values.length; v++)
					if (tiff.values[v] == 0)
						tiff.values[v] = Float.NaN;
				withoutNoData(tiff);
				for (int p : square.getValue())
					z[p] = tiff.at(lon[p], lat[p]);
				asked += square.getValue().size();
				if (progress != null && !progress.done(asked, lat.length))
					throw new IOException("cancelled");
			}
			fillIn(z, lat, lon, progress);
			return z;
		}
	};

	/** the PT-TM06 grid (EPSG:3763) the DGT's terrain models are on */
	private static final Projections.Projection	PT_TM06	= Projections.tm(39.6682583333333, -8.13310833333333, 1, 0, 0);

	/**
	 * Portugal's mainland LIDAR terrain model (DGT, MDT 50 cm, CC BY 4.0), from the
	 * DGT's data centre (Dgt): its 1 km tiles on the PT-TM06 grid, found in its
	 * catalogue and downloaded whole (about 16 MB each: its download addresses answer
	 * once, so a part can't be read), with the free account the user gives; kept in
	 * ~/.trackeditor/portugal. Where there's no tile (the north-west wasn't published
	 * yet when this was written; a tile found missing is looked for again after a
	 * month): EU-DEM.
	 */
	public static final ElevationSource			PORTUGAL	= new ElevationSource("DGT LIDAR MDT, 0.5 m (Portugal)",
		"MDT 50 cm (Direção-Geral do Território, CC BY 4.0) via the DGT data centre; elsewhere EU-DEM", 0.5, 2)
	{
		private static final double	TILE	= 1000;
		private final java.io.File	kept	= new java.io.File(new java.io.File(System.getProperty("user.home"), ".trackeditor"), "portugal");

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, PORTUGAL_MAINLAND);
		}

		/** (the DGT's tiles need its free account: once it's been accepted this run, or saved on this computer) */
		@Override
		public boolean asksNothing()
		{
			return Dgt.signsInQuietly();
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			double[][] xy = new double[lat.length][];
			java.util.Map<String, List<Integer>> tiles = new java.util.TreeMap<String, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
					continue;
				xy[i] = PT_TM06.project(lat[i], lon[i]);
				String key = (long) Math.floor(xy[i][0] / TILE) + "_" + (long) Math.floor(xy[i][1] / TILE);
				List<Integer> points = tiles.get(key);
				if (points == null)
					tiles.put(key, points = new ArrayList<Integer>());
				points.add(i);
			}
			int asked = 0;
			for (java.util.Map.Entry<String, List<Integer>> tile : tiles.entrySet())
			{
				GeoTiff tiff = tile(tile.getKey(), tile.getValue(), lat, lon);
				if (tiff != null)
					for (int p : tile.getValue())
						z[p] = tiff.at(xy[p][0], xy[p][1]);
				asked += tile.getValue().size();
				if (progress != null && !progress.done(asked, lat.length))
					throw new IOException("cancelled");
			}
			fillIn(z, lat, lon, progress, EU_DEM, SRTM);
			return z;
		}

		/** @return the tile (its key: the km across and up), as kept, else found and downloaded; null where there's none */
		private GeoTiff tile(String key, List<Integer> points, double[] lat, double[] lon) throws IOException
		{
			java.io.File file = new java.io.File(kept, key + ".tif"), none = new java.io.File(kept, key + ".none");
			if (file.isFile())
				try
				{
					return noData(GeoTiff.read(java.nio.file.Files.readAllBytes(file.toPath())));
				}
				catch (IOException | RuntimeException spoiled)
				{
					file.delete();
				}
			if (none.isFile() && System.currentTimeMillis() - none.lastModified() < 30L * 24 * 3600 * 1000)
				return null;
			String[] k = key.split("_");
			long tx = Long.parseLong(k[0]), ty = Long.parseLong(k[1]);
			byte[] bytes = null;
			for (int attempt = 0; attempt < 2 && bytes == null; attempt++)
			{
				String href = find(tx, ty, points, lat, lon);
				if (href == null)
				{
					kept.mkdirs();
					try
					{
						java.nio.file.Files.write(none.toPath(), new byte[0]);
					}
					catch (IOException e)
					{
						// looked for again next time
					}
					return null;
				}
				pause(200);
				bytes = Dgt.download(href);
			}
			if (bytes == null)
				throw new IOException("DGT: the download of tile " + key + " gave a page, not the file");
			GeoTiff tiff = noData(GeoTiff.read(bytes));
			try
			{
				kept.mkdirs();
				java.io.File part = new java.io.File(kept, file.getName() + ".part");
				java.nio.file.Files.write(part.toPath(), bytes);
				java.nio.file.Files.move(part.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				none.delete();
			}
			catch (IOException | RuntimeException e)
			{
				// downloaded again next time
			}
			return tiff;
		}

		/** @return the download address of the newest MDT 50 cm item that is the tile tx, ty, or null if there's none */
		private String find(long tx, long ty, List<Integer> points, double[] lat, double[] lon) throws IOException
		{
			double south = 90, west = 180, north = -90, east = -180;
			for (int p : points)
			{
				south = Math.min(south, lat[p]);
				north = Math.max(north, lat[p]);
				west = Math.min(west, lon[p]);
				east = Math.max(east, lon[p]);
			}
			pause(200);
			Object answer = Json.parse(Dgt.find("MDT-50cm", west - 1e-5, south - 1e-5, east + 1e-5, north + 1e-5));
			String best = null, bestDate = "";
			List<Object> features = Json.array(answer, "features");
			if (features != null)
				for (Object feature : features)
				{
					// the tile it is: the middle of its outline, on the grid
					List<Object> rings = Json.array(Json.object(feature, "geometry"), "coordinates");
					if (rings == null || rings.isEmpty() || !(rings.get(0) instanceof List))
						continue;
					double sx = 0, sy = 0;
					int n = 0;
					for (Object corner : (List<?>) rings.get(0))
					{
						List<?> c = (List<?>) corner;
						double[] g = PT_TM06.project(((Number) c.get(1)).doubleValue(), ((Number) c.get(0)).doubleValue());
						sx += g[0];
						sy += g[1];
						n++;
					}
					if (n == 0 || (long) Math.floor(sx / n / TILE) != tx || (long) Math.floor(sy / n / TILE) != ty)
						continue;
					String href = Json.string(Json.object(Json.object(feature, "assets"), "data"), "href");
					String date = Json.string(Json.object(feature, "properties"), "datetime");
					if (href != null && (best == null || date != null && date.compareTo(bestDate) > 0))
					{
						best = href;
						bestDate = date == null ? "" : date;
					}
				}
			return best;
		}

		/** @return the tile with its no data (-999) as NaN */
		private GeoTiff noData(GeoTiff tiff)
		{
			for (int v = 0; v < tiff.values.length; v++)
				if (tiff.values[v] <= -998)
					tiff.values[v] = Float.NaN;
			return withoutNoData(tiff);
		}
	};

	/** Portugal's mainland, roughly (latitude, longitude, degrees): close along the Spanish border, generous along the coast */
	private static final double[][]	PORTUGAL_MAINLAND	= { { 41.87, -8.88 }, { 42.05, -8.65 }, { 42.15, -8.20 }, { 41.95, -8.05 }, { 41.82, -7.90 },
		{ 41.92, -7.45 }, { 41.88, -7.15 }, { 41.99, -6.95 }, { 41.95, -6.55 }, { 41.66, -6.19 }, { 41.38, -6.40 }, { 41.03, -6.80 },
		{ 40.85, -6.82 }, { 40.33, -6.80 }, { 40.25, -7.00 }, { 39.87, -7.00 }, { 39.66, -7.53 }, { 39.40, -7.30 }, { 39.03, -7.03 },
		{ 38.85, -7.05 }, { 38.70, -7.25 }, { 38.43, -7.30 }, { 38.20, -7.08 }, { 37.95, -6.95 }, { 37.55, -7.50 }, { 37.18, -7.40 },
		{ 36.90, -7.40 }, { 36.90, -9.10 }, { 37.95, -9.00 }, { 38.40, -9.35 }, { 38.70, -9.60 }, { 39.50, -9.50 }, { 40.50, -8.85 },
		{ 41.30, -8.80 } };

	/**
	 * Fills in the heights a national source has none for (outside its surveys): from
	 * SRTM, or Copernicus north of 60 where SRTM ends
	 */
	static void fillIn(double[] z, double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
	{
		fillIn(z, lat, lon, progress, SRTM, COPERNICUS);
	}

	/** Fills in the heights a source has none for from others, the first that covers each point */
	static void fillIn(double[] z, double[] lat, double[] lon, EdgeHeights.Progress progress, ElevationSource... sources) throws IOException
	{
		for (ElevationSource source : sources)
		{
			List<Integer> rest = new ArrayList<Integer>();
			for (int i = 0; i < z.length; i++)
				if (Double.isNaN(z[i]) && valid(lat[i], lon[i]) && source.covers(lat[i], lon[i]))
					rest.add(i);
			if (rest.isEmpty())
				continue;
			double[] rl = new double[rest.size()], ro = new double[rest.size()];
			for (int k = 0; k < rl.length; k++)
			{
				rl[k] = lat[rest.get(k)];
				ro[k] = lon[rest.get(k)];
			}
			int before = z.length - rest.size();
			double[] rz = source.inner(rl, ro, progress == null ? null : (count, of) -> progress.done(before + count, z.length));
			for (int k = 0; k < rz.length; k++)
			{
				z[rest.get(k)] = rz[k];
				fellBack(rest.get(k), source.resolution);
			}
		}
	}

	/**
	 * @return a GeoTIFF as kept in file, else downloaded from url and kept (a square
	 *         with no data at all is kept too: it's small, and asking again won't help)
	 */
	static GeoTiff keptTiff(java.io.File file, String url, String who) throws IOException
	{
		if (file.isFile())
			try
			{
				return GeoTiff.read(java.nio.file.Files.readAllBytes(file.toPath()));
			}
			catch (IOException | RuntimeException spoiled)
			{
				file.delete();
			}
		pause(200);
		byte[] bytes = Web.get(url);
		if (bytes.length < 4 || !(bytes[0] == 'I' && bytes[1] == 'I' || bytes[0] == 'M' && bytes[1] == 'M'))
		{
			String text = Web.text(bytes).replaceAll("(?s)<style.*?</style>", " ").replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
			throw new IOException(who + ": " + (text.length() > 300 ? text.substring(0, 300) + "..." : text));
		}
		GeoTiff tiff = GeoTiff.read(bytes);
		try
		{
			file.getParentFile().mkdirs();
			java.io.File part = new java.io.File(file.getParentFile(), file.getName() + ".part");
			java.nio.file.Files.write(part.toPath(), bytes);
			java.nio.file.Files.move(part.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		}
		catch (IOException | RuntimeException e)
		{
			// downloaded again next time
		}
		return tiff;
	}

	/** @return the DEM with its no-data cells (the file's value, or anything below -1000 m) as NaN */
	static GeoTiff withoutNoData(GeoTiff tiff)
	{
		for (int k = 0; k < tiff.values.length; k++)
			if (!(tiff.values[k] > -1000) || tiff.values[k] == tiff.noData)
				tiff.values[k] = Float.NaN;
		return tiff;
	}

	/**
	 * @return whether a place is in Canada, roughly: close along the border with the
	 *         United States (the lakes and rivers it follows, Windsor south of Detroit,
	 *         Alaska's panhandle left out), generous along the coasts and in the north
	 */
	public static boolean inCanada(double lat, double lon)
	{
		return inside(lat, lon, CANADA_OUTLINE);
	}

	/** Canada, roughly (latitude, longitude, degrees): see inCanada */
	private static final double[][]	CANADA_OUTLINE		= {
		// Juan de Fuca and Haro Straits, then the 49th parallel to the Lake of the Woods
		{ 48.48, -124.80 }, { 48.27, -123.40 }, { 48.45, -123.22 }, { 48.75, -123.20 }, { 48.80, -123.00 }, { 49.00, -123.30 }, { 49.00, -95.15 },
		// the Lake of the Woods, the Rainy River and the lakes to Lake Superior
		{ 49.35, -95.15 }, { 49.32, -94.82 }, { 48.84, -94.70 }, { 48.72, -94.60 }, { 48.61, -93.40 }, { 48.63, -93.00 }, { 48.45, -92.50 },
		{ 48.25, -91.00 }, { 48.10, -90.00 }, { 48.00, -89.57 },
		// Lake Superior (Isle Royale on the American side), the St Marys River, Lake Huron
		{ 48.30, -88.40 }, { 47.80, -86.50 }, { 47.00, -85.00 }, { 46.51, -84.55 }, { 46.505, -84.30 }, { 46.45, -84.12 }, { 46.25, -84.10 }, { 46.03, -83.55 }, { 45.33, -82.50 },
		{ 43.00, -82.42 },
		// the St Clair River, Lake St Clair, the Detroit River
		{ 42.60, -82.52 }, { 42.40, -82.70 }, { 42.34, -82.95 }, { 42.32, -83.06 }, { 42.28, -83.12 }, { 42.03, -83.14 },
		// Lake Erie (Pelee Island on the Canadian side), the Niagara River, Lake Ontario
		{ 41.70, -82.95 }, { 41.67, -82.40 }, { 42.10, -81.00 }, { 42.70, -79.30 }, { 42.87, -78.92 }, { 42.90, -78.905 }, { 43.00, -79.00 }, { 43.08, -79.065 },
		{ 43.16, -79.05 }, { 43.27, -79.06 },
		{ 43.55, -78.00 }, { 43.65, -77.00 }, { 44.10, -76.45 },
		// the St Lawrence, the 45th parallel, Maine
		{ 44.20, -76.15 }, { 44.35, -75.90 }, { 44.70, -75.50 }, { 44.99, -74.75 }, { 45.00, -71.50 }, { 45.25, -71.10 }, { 45.85, -70.40 },
		{ 46.40, -70.05 }, { 46.70, -70.00 }, { 47.45, -69.22 }, { 47.35, -68.40 }, { 47.25, -68.00 }, { 47.07, -67.79 }, { 45.95, -67.78 },
		{ 45.60, -67.45 }, { 45.15, -67.28 }, { 44.80, -66.95 },
		// the Atlantic, Labrador, Baffin Bay and Nares Strait (Greenland left out)
		{ 44.55, -66.90 }, { 43.20, -66.30 }, { 42.80, -65.00 }, { 43.00, -60.00 }, { 44.50, -57.00 }, { 46.30, -52.30 }, { 47.60, -52.40 },
		{ 52.00, -55.00 }, { 56.00, -60.00 }, { 60.50, -64.50 }, { 63.50, -64.00 }, { 66.50, -61.50 }, { 70.00, -66.00 }, { 72.00, -68.00 },
		{ 74.50, -77.00 }, { 76.00, -76.50 }, { 78.30, -74.00 }, { 80.00, -69.50 }, { 81.50, -64.00 }, { 82.50, -60.00 }, { 84.00, -60.00 },
		// the Arctic, the 141st meridian, Alaska's panhandle, the Pacific
		{ 84.00, -141.00 }, { 60.30, -141.00 }, { 60.00, -139.10 }, { 59.45, -136.40 }, { 59.62, -135.20 }, { 58.85, -133.45 }, { 56.70, -131.80 },
		{ 56.10, -130.10 }, { 55.93, -130.02 }, { 54.70, -130.65 }, { 54.60, -132.00 }, { 54.35, -133.50 }, { 51.50, -131.50 } };

	/** Australia's mainland, roughly (latitude, longitude, degrees): generous along the coasts, New Guinea left out */
	private static final double[][]	AUSTRALIA_MAINLAND	= { { -11.00, 130.00 }, { -10.80, 132.60 }, { -11.00, 136.50 }, { -12.00, 137.00 },
		{ -15.00, 135.60 }, { -17.40, 140.80 }, { -10.50, 141.50 }, { -10.00, 142.80 }, { -14.00, 144.00 }, { -16.00, 145.80 }, { -19.00, 147.50 },
		{ -23.50, 151.50 }, { -28.00, 154.00 }, { -33.00, 152.50 }, { -37.60, 150.40 }, { -39.30, 146.50 }, { -39.20, 143.50 }, { -38.60, 140.50 },
		{ -36.50, 136.50 }, { -35.80, 135.40 }, { -33.00, 133.00 }, { -31.80, 129.00 }, { -33.80, 124.50 }, { -35.30, 117.80 }, { -34.60, 114.80 },
		{ -31.00, 114.60 }, { -26.00, 112.80 }, { -21.50, 113.60 }, { -20.00, 118.50 }, { -16.50, 121.80 }, { -13.80, 126.00 }, { -14.00, 128.80 },
		{ -12.00, 130.00 } };

	/** Tasmania and the Bass Strait islands, roughly */
	private static final double[][]	TASMANIA			= { { -39.40, 143.70 }, { -43.80, 145.80 }, { -43.80, 148.50 }, { -39.40, 148.50 } };

	/** BEV's downloads of the ALS terrain model (cloud-optimised GeoTIFF tiles, see BEV) */
	public static String	bevDownload		= "https://data.bev.gv.at/download/ALS/DTM";

	/**
	 * Austria's airborne laser scan terrain model (BEV ALS DTM, 1 m, CC BY 4.0): 50
	 * km tiles in ETRS89 LAEA (EPSG:3035), cloud-optimised GeoTIFFs a place's pixels
	 * are read from a part at a time (RemoteTiff), at full resolution or the overview
	 * as fine as asked for. The newest edition there is used; a tile is named by its
	 * corner (N northing E easting, in m).
	 */
	public static final ElevationSource			BEV			= new ElevationSource("BEV ALS DTM, 1 m (Austria)",
		"ALS DTM (BEV, CC BY 4.0)", 1, 2)
	{
		/** the editions to look for, newest first, and how their tiles are named */
		private final String[][] editions = { { "20240915", "ALS_DTM_" }, { "20230915", "ALS_DTM_" }, { "20220915", "ALS_DTM_" },
			{ "20190915", "" } };
		private static final int TILE = 50000;
		/** the tiles opened (null for one that isn't there), by their corner's name */
		private final java.util.Map<String, RemoteTiff> opened = new java.util.HashMap<String, RemoteTiff>();

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, AUSTRIA);
		}

		@Override
		public boolean sendsAreas()
		{
			return true;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			double[] x = new double[lat.length], y = new double[lat.length];
			java.util.Map<RemoteTiff, List<Integer>> byTile = new java.util.LinkedHashMap<RemoteTiff, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
			{
				x[i] = Double.NaN;
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
					continue;
				double[] xy = Projections.LAEA_EUROPE.project(lat[i], lon[i]);
				RemoteTiff tiff = tileAt(xy[0], xy[1]);
				if (tiff == null)
					continue;
				x[i] = xy[0];
				y[i] = xy[1];
				List<Integer> points = byTile.get(tiff);
				if (points == null)
					byTile.put(tiff, points = new ArrayList<Integer>());
				points.add(i);
			}
			for (java.util.Map.Entry<RemoteTiff, List<Integer>> e : byTile.entrySet())
			{
				RemoteTiff tiff = e.getKey();
				double[] px = new double[e.getValue().size()], py = new double[px.length];
				for (int k = 0; k < px.length; k++)
				{
					px[k] = x[e.getValue().get(k)];
					py[k] = y[e.getValue().get(k)];
				}
				tiff.loadPoints(0, px, py, progress);
				for (int i : e.getValue())
					z[i] = tiff.at(0, x[i], y[i]);
			}
			return z;
		}

		@Override
		public Area area(double south, double west, double north, double east, double resolution, EdgeHeights.Progress progress)
			throws IOException
		{
			// the area's extent in the tiles' grid: its edges projected (LAEA's lines of latitude curve)
			double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
			for (int i = 0; i <= 8; i++)
				for (int j = 0; j <= 8; j++)
				{
					if (i != 0 && i != 8 && j != 0 && j != 8)
						continue;
					double[] xy = Projections.LAEA_EUROPE.project(south + (north - south) * i / 8, west + (east - west) * j / 8);
					x0 = Math.min(x0, xy[0]);
					x1 = Math.max(x1, xy[0]);
					y0 = Math.min(y0, xy[1]);
					y1 = Math.max(y1, xy[1]);
				}
			final List<RemoteTiff> tiles = new ArrayList<RemoteTiff>();
			final List<Integer> levels = new ArrayList<Integer>();
			for (long ty = (long) Math.floor(y0 / TILE); ty <= (long) Math.floor(y1 / TILE); ty++)
				for (long tx = (long) Math.floor(x0 / TILE); tx <= (long) Math.floor(x1 / TILE); tx++)
				{
					// a point well inside this square of the grid finds its tile, however they're named
					RemoteTiff tiff = tileAt(Math.max(x0, Math.min(x1, tx * TILE + TILE / 2.0)), Math.max(y0, Math.min(y1, ty * TILE + TILE / 2.0)));
					if (tiff == null || tiles.contains(tiff))
						continue;
					int level = tiff.levelFor(Math.max(resolution, 1e-3));
					tiff.load(level, Math.max(x0, tiff.left), Math.max(y0, tiff.bottom()), Math.min(x1, tiff.right()), Math.min(y1, tiff.top), progress);
					tiles.add(tiff);
					levels.add(level);
				}
			if (tiles.isEmpty())
				throw new IOException("BEV ALS DTM: no tile there");
			return (lat, lon) -> {
				double[] xy = Projections.LAEA_EUROPE.project(lat, lon);
				for (int k = 0; k < tiles.size(); k++)
					if (tiles.get(k).contains(xy[0], xy[1]))
						return tiles.get(k).at(levels.get(k), xy[0], xy[1]);
				return Double.NaN;
			};
		}

		/**
		 * @return the tile with a point (EPSG:3035 m), the newest edition there, or null
		 *         where there's none; a tile's name is taken as its lower left corner, else
		 *         its upper left one
		 */
		private RemoteTiff tileAt(double x, double y) throws IOException
		{
			long e = (long) Math.floor(x / TILE) * TILE, n = (long) Math.floor(y / TILE) * TILE;
			for (long corner : new long[] { n, n + TILE })
			{
				RemoteTiff tiff = tile(e, corner);
				if (tiff != null && tiff.contains(x, y))
					return tiff;
			}
			return null;
		}

		private RemoteTiff tile(long e, long n) throws IOException
		{
			String key = "N" + n + "E" + e;
			synchronized (opened)
			{
				if (opened.containsKey(key))
					return opened.get(key);
			}
			RemoteTiff found = null;
			IOException failed = null;
			for (String[] edition : editions)
			{
				String url = bevDownload + "/" + edition[0] + "/" + edition[1] + "CRS3035RES50000m" + key + ".tif";
				try
				{
					found = RemoteTiff.open(url);
					break;
				}
				catch (IOException ex)
				{
					if ("cancelled".equals(ex.getMessage()))
						throw ex;
					// not there (404): an older edition, or no tile; anything else is a problem
					if (ex.getMessage() == null || !ex.getMessage().startsWith("HTTP 404"))
						failed = ex;
				}
			}
			if (found == null && failed != null)
				throw failed;
			synchronized (opened)
			{
				opened.put(key, found);
			}
			return found;
		}
	};

	/** Austria, roughly (latitude, longitude, degrees): a little generous along its borders */
	private static final double[][]	AUSTRIA	= { { 47.27, 9.50 }, { 47.60, 9.53 }, { 47.56, 9.97 }, { 47.60, 10.45 }, { 47.45, 10.47 },
		{ 47.58, 10.90 }, { 47.50, 11.40 }, { 47.73, 12.10 }, { 47.65, 12.60 }, { 47.72, 13.02 }, { 47.98, 12.88 }, { 48.27, 13.02 },
		{ 48.58, 13.45 }, { 48.80, 13.82 }, { 48.64, 14.05 }, { 48.62, 14.70 }, { 49.04, 15.00 }, { 48.98, 15.30 }, { 48.88, 16.00 },
		{ 48.78, 16.56 }, { 48.62, 16.97 }, { 48.16, 17.12 }, { 47.85, 17.18 }, { 47.70, 17.03 }, { 47.44, 16.68 }, { 46.98, 16.52 },
		{ 46.84, 16.15 }, { 46.73, 16.00 }, { 46.59, 15.70 }, { 46.60, 15.10 }, { 46.40, 14.60 }, { 46.40, 14.20 }, { 46.53, 13.70 },
		{ 46.53, 13.10 }, { 46.66, 12.50 }, { 46.76, 12.20 }, { 46.94, 11.60 }, { 46.78, 11.00 }, { 46.83, 10.45 }, { 46.86, 10.13 },
		{ 46.98, 9.85 }, { 47.03, 9.58 } };

	public static final ElevationSource			EU_DEM		= new OpenTopoData("EU-DEM, 25 m (Europe)",
		"Copernicus EU-DEM v1.1 via Open Topo Data", "eudem25m", 25, 8)
	{
		@Override
		public boolean covers(double lat, double lon)
		{
			return lat >= 34 && lat <= 72 && lon >= -25 && lon <= 45 || lat >= 27 && lat <= 30 && lon >= -18.5 && lon <= -13;
		}
	};

	public static final ElevationSource			SRTM		= new OpenTopoData("SRTM, 30 m (60\u00b0N to 56\u00b0S)",
		"NASA SRTM GL1 v3 (public domain) via Open Topo Data", "srtm30m", 30, 10)
	{
		@Override
		public boolean covers(double lat, double lon)
		{
			return lat >= -56 && lat <= 60;
		}
	};

	public static final ElevationSource			COPERNICUS	= new ElevationSource("Copernicus DEM, 90 m (world)",
		"Copernicus DEM GLO-90 (\u00a9 DLR e.V. 2010-2014 and \u00a9 Airbus Defence and Space GmbH 2014-2018, provided under COPERNICUS by the European Union and ESA) via Open-Meteo",
		90, 20)
	{
		@Override
		public boolean covers(double lat, double lon)
		{
			return Math.abs(lat) <= 85;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			for (int s = 0; s < lat.length; s += 100)
			{
				int e = Math.min(lat.length, s + 100);
				StringBuilder la = new StringBuilder(), lo = new StringBuilder();
				for (int i = s; i < e; i++)
				{
					la.append(i > s ? "," : "").append(String.format(Locale.US, "%.6f", valid(lat[i], lon[i]) ? lat[i] : 0));
					lo.append(i > s ? "," : "").append(String.format(Locale.US, "%.6f", valid(lat[i], lon[i]) ? lon[i] : 0));
				}
				pause(200);
				Object answer = Json.parse(Web.text(Web.get(openMeteo + "/v1/elevation?latitude=" + la + "&longitude=" + lo)));
				if (Json.string(answer, "reason") != null)
					throw new IOException("Open-Meteo: " + Json.string(answer, "reason"));
				List<Object> values = Json.array(answer, "elevation");
				for (int i = s; i < e && i - s < values.size(); i++)
				{
					Object v = values.get(i - s);
					if (v instanceof Double && valid(lat[i], lon[i]))
						z[i] = (Double) v;
				}
				if (progress != null && !progress.done(e, lat.length))
					throw new IOException("cancelled");
			}
			return z;
		}
	};

	/**
	 * the sources, best first where they overlap (Belgium before the Netherlands, whose
	 * rough box takes in Flanders and Brussels; TINITALY before MASE's Lombardy, which
	 * gives a height at a time: too slow for an elevation map's area, so it isn't the
	 * best there, but finest takes its heights for the edges)
	 */
	public static final List<ElevationSource>	ALL			= Collections.unmodifiableList(new ArrayList<ElevationSource>(
		Arrays.asList(USGS, CANADA, BELGIUM, AHN, IGN, EA, NORWAY, SPAIN, JAPAN, NZ_DEM, BW_DGM1, BEV, EMILIA_ROMAGNA, TINITALY, MASE_LOMBARDY, AUSTRALIA, PORTUGAL,
			EU_DEM, SRTM,
			COPERNICUS)));

	/** @return the best source there: the finest that covers it */
	public static ElevationSource best(double lat, double lon)
	{
		for (ElevationSource source : ALL)
			if (source.covers(lat, lon))
				return source;
		return COPERNICUS;
	}

	/**
	 * metropolitan France's mainland, roughly (latitude, longitude, degrees): a little
	 * generous along the coasts, close along the borders
	 */
	private static final double[][]	FRANCE	= { { 51.09, 2.54 }, { 50.80, 3.10 }, { 50.33, 4.10 }, { 50.17, 4.82 }, { 49.80, 4.90 }, { 49.55, 5.80 }, { 49.47, 6.37 },
		{ 49.20, 6.75 }, { 49.05, 7.60 }, { 48.97, 8.23 }, { 48.60, 7.80 }, { 47.60, 7.59 }, { 47.45, 7.00 }, { 46.95, 6.45 },
		{ 46.45, 6.10 }, { 46.13, 5.96 }, { 46.17, 6.20 }, { 46.31, 6.24 }, { 46.42, 6.60 }, { 46.38, 6.80 }, { 46.10, 6.90 },
		{ 45.92, 7.04 }, { 45.60, 7.00 }, { 45.10, 6.80 }, { 44.90, 7.00 }, { 44.40, 6.90 }, { 44.15, 7.60 }, { 43.79, 7.53 },
		{ 43.20, 6.70 }, { 43.05, 5.90 }, { 43.35, 4.60 }, { 43.25, 3.40 }, { 42.43, 3.17 }, { 42.45, 2.00 }, { 42.70, 1.75 },
		{ 42.62, 1.40 }, { 42.85, 0.70 }, { 42.70, 0.00 }, { 42.95, -0.60 }, { 43.10, -1.40 }, { 43.35, -1.79 },
		{ 44.70, -1.30 }, { 46.20, -1.60 }, { 47.30, -2.60 }, { 47.80, -4.40 }, { 48.40, -4.90 }, { 48.80, -3.00 },
		{ 48.60, -1.60 }, { 49.70, -1.95 }, { 49.50, 0.10 }, { 50.10, 1.50 } };

	/**
	 * mainland Spain, roughly (latitude, longitude, degrees): a little generous along
	 * the coasts, close along the borders with Portugal and France (Andorra is left
	 * out in covers)
	 */
	private static final double[][]	SPAIN_MAINLAND	= { { 41.87, -8.90 }, { 42.90, -9.40 }, { 43.85, -7.70 }, { 43.65, -5.80 },
		{ 43.55, -3.80 }, { 43.42, -1.79 }, { 43.25, -1.40 }, { 42.95, -0.60 }, { 42.70, 0.00 }, { 42.85, 0.70 },
		{ 42.60, 1.40 }, { 42.45, 1.75 }, { 42.43, 2.00 }, { 42.45, 3.25 }, { 41.90, 3.35 }, { 41.10, 1.30 },
		{ 40.45, 0.65 }, { 39.50, -0.15 }, { 38.70, 0.35 }, { 37.55, -0.55 }, { 36.65, -2.10 }, { 36.65, -4.30 },
		{ 35.95, -5.65 }, { 36.45, -6.40 }, { 37.15, -7.42 }, { 37.60, -7.50 }, { 38.20, -7.00 }, { 38.80, -7.00 },
		{ 39.40, -7.30 }, { 39.70, -7.00 }, { 40.20, -6.90 }, { 41.00, -6.80 }, { 41.60, -6.20 }, { 41.95, -6.50 },
		{ 41.90, -7.20 }, { 42.15, -8.10 } };

	/**
	 * An ASCII grid (Esri's ArcGrid, as a coverage service sends it): its header
	 * (ncols, nrows, the lower left corner or center, cellsize or dx and dy,
	 * NODATA_value) and its rows of heights from the top
	 */
	static final class AsciiGrid
	{
		int		cols, rows;
		/** the lower left corner, and a cell's size across and up */
		double	x0, y0, dx, dy;
		double	noData	= Double.NaN;
		double[]	z;

		static AsciiGrid read(byte[] bytes) throws IOException
		{
			AsciiGrid g = new AsciiGrid();
			String[] tokens = Web.text(bytes).trim().split("\\s+");
			double xCenter = Double.NaN, yCenter = Double.NaN, x = Double.NaN, y = Double.NaN;
			int k = 0;
			try
			{
				while (k + 1 < tokens.length && Character.isLetter(tokens[k].charAt(0)))
				{
					String key = tokens[k].toLowerCase(Locale.ROOT);
					double value = Double.parseDouble(tokens[k + 1]);
					switch (key)
					{
					case "ncols":
						g.cols = (int) value;
						break;
					case "nrows":
						g.rows = (int) value;
						break;
					case "xllcorner":
						x = value;
						break;
					case "yllcorner":
						y = value;
						break;
					case "xllcenter":
						xCenter = value;
						break;
					case "yllcenter":
						yCenter = value;
						break;
					case "cellsize":
						g.dx = g.dy = value;
						break;
					case "dx":
						g.dx = value;
						break;
					case "dy":
						g.dy = value;
						break;
					case "nodata_value":
						g.noData = value;
						break;
					default:
						break;
					}
					k += 2;
				}
				if (g.cols <= 0 || g.rows <= 0 || !(g.dx > 0) || !(g.dy > 0))
					throw new IOException("not a grid");
				g.x0 = Double.isNaN(x) ? xCenter - g.dx / 2 : x;
				g.y0 = Double.isNaN(y) ? yCenter - g.dy / 2 : y;
				if (Double.isNaN(g.x0) || Double.isNaN(g.y0))
					throw new IOException("no corner");
				g.z = new double[g.cols * g.rows];
				for (int i = 0; i < g.z.length; i++)
				{
					double v = Double.parseDouble(tokens[k + i]);
					g.z[i] = v == g.noData ? Double.NaN : v;
				}
			}
			catch (NumberFormatException | ArrayIndexOutOfBoundsException ex)
			{
				throw new IOException("not an ASCII grid");
			}
			return g;
		}

		/** @return the height at x, y between the cells' centers (NaN off the grid or next to a cell without one) */
		double at(double x, double y)
		{
			// the cells' centers: columns from the left, rows from the top
			double c = (x - x0) / dx - 0.5, r = rows - 0.5 - (y - y0) / dy;
			if (c < -0.5 || r < -0.5 || c > cols - 0.5 || r > rows - 0.5)
				return Double.NaN;
			c = Math.max(0, Math.min(cols - 1, c));
			r = Math.max(0, Math.min(rows - 1, r));
			int c0 = Math.min((int) c, cols - 2 < 0 ? 0 : cols - 2), r0 = Math.min((int) r, rows - 2 < 0 ? 0 : rows - 2);
			int c1 = Math.min(c0 + 1, cols - 1), r1 = Math.min(r0 + 1, rows - 1);
			double fc = c - c0, fr = r - r0;
			double a = z[r0 * cols + c0], b = z[r0 * cols + c1], d = z[r1 * cols + c0], e = z[r1 * cols + c1];
			return (a * (1 - fc) + b * fc) * (1 - fr) + (d * (1 - fc) + e * fc) * fr;
		}
	}

	/** England, roughly (latitude, longitude, degrees): Wales and Scotland have their own surveys */
	private static final double[][]	ENGLAND	= { { 55.81, -2.03 }, { 55.60, -2.25 }, { 55.30, -2.70 }, { 55.05, -3.05 }, { 54.90, -3.60 },
		{ 54.50, -3.70 }, { 53.40, -3.20 }, { 53.25, -3.05 }, { 53.00, -2.75 }, { 52.75, -3.05 }, { 52.40, -3.00 }, { 52.10, -3.10 },
		{ 51.85, -2.70 }, { 51.60, -2.65 }, { 51.40, -3.30 }, { 51.20, -4.50 }, { 50.60, -5.80 }, { 49.85, -6.50 }, { 50.00, -5.00 },
		{ 50.50, -3.50 }, { 50.55, -1.00 }, { 50.70, 0.50 }, { 51.00, 1.50 }, { 51.40, 1.50 }, { 52.50, 1.90 }, { 53.00, 0.60 },
		{ 53.60, 0.20 }, { 54.50, -0.40 }, { 55.00, -1.30 }, { 55.81, -1.90 } };


	/** Mainland Norway, approximate outline for source selection (latitude, longitude). */
	private static final double[][]	NORWAY_MAINLAND	= {
		{ 57.85, 6.00 }, { 58.10, 6.20 }, { 58.35, 6.00 }, { 58.65, 6.30 },
		{ 59.00, 5.10 }, { 59.55, 5.00 }, { 60.10, 4.50 }, { 60.70, 4.60 },
		{ 61.20, 5.00 }, { 61.80, 4.70 }, { 62.40, 5.00 }, { 63.00, 5.00 },
		{ 63.70, 5.20 }, { 64.30, 6.00 }, { 65.00, 7.00 }, { 65.70, 9.00 },
		{ 66.30, 11.00 }, { 67.00, 13.00 }, { 67.60, 13.50 }, { 68.20, 13.50 },
		{ 68.80, 14.00 }, { 69.30, 15.00 }, { 69.80, 17.00 }, { 70.20, 19.00 },
		{ 70.70, 21.00 }, { 71.30, 25.00 }, { 71.15, 28.00 }, { 70.70, 30.00 },
		{ 70.10, 31.30 }, { 69.50, 30.00 }, { 68.90, 29.00 }, { 68.30, 28.50 },
		{ 67.80, 27.50 }, { 67.20, 26.00 }, { 66.60, 24.50 }, { 66.00, 23.50 },
		{ 65.30, 22.00 }, { 64.70, 21.00 }, { 64.00, 20.50 }, { 63.30, 19.00 },
		{ 62.70, 18.00 }, { 62.00, 17.00 }, { 61.30, 14.50 }, { 60.70, 13.00 },
		{ 60.00, 12.00 }, { 59.30, 11.00 }, { 58.70, 9.50 }, { 58.20, 8.50 },
		{ 57.85, 7.50 }
	};

	/** @return whether a place is inside a polygon of latitudes and longitudes */
	static boolean inside(double lat, double lon, double[][] polygon)
	{
		boolean in = false;
		for (int i = 0, j = polygon.length - 1; i < polygon.length; j = i++)
		{
			double[] a = polygon[i], b = polygon[j];
			if (a[0] > lat != b[0] > lat && lon < (b[1] - a[1]) * (lat - a[0]) / (b[0] - a[0]) + a[1])
				in = !in;
		}
		return in;
	}

	static boolean valid(double lat, double lon)
	{
		return Math.abs(lat) <= 90 && Math.abs(lon) <= 180;
	}

	private static long	lastCall;

	/** waits until ms have passed since the last call (the services ask for no more than so many a second) */
	static synchronized void pause(long ms) throws IOException
	{
		long wait = lastCall + ms - System.currentTimeMillis();
		if (wait > 0)
		{
			try
			{
				Thread.sleep(wait);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
				throw new IOException("cancelled");
			}
		}
		lastCall = System.currentTimeMillis();
	}

	/**
	 * Open Topo Data's free public API (api.opentopodata.org): at most 100 points a
	 * request and a request a second (and 1000 a day).
	 */
	static class OpenTopoData extends ElevationSource
	{
		private final String	dataset;

		OpenTopoData(String name, String credit, String dataset, double resolution, double spacing)
		{
			super(name, credit, resolution, spacing);
			this.dataset = dataset;
		}

		@Override
		public boolean covers(double lat, double lon)
		{
			return true;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			for (int s = 0; s < lat.length; s += 100)
			{
				int e = Math.min(lat.length, s + 100);
				StringBuilder locations = new StringBuilder();
				for (int i = s; i < e; i++)
					locations.append(i > s ? "|" : "").append(
						String.format(Locale.US, "%.6f,%.6f", valid(lat[i], lon[i]) ? lat[i] : 0, valid(lat[i], lon[i]) ? lon[i] : 0));
				pause(1100);
				String url = openTopoData + "/v1/" + dataset + "?interpolation=bilinear&locations=" + URLEncoder.encode(locations.toString(), "UTF-8");
				byte[] bytes;
				try
				{
					bytes = Web.get(url);
				}
				catch (IOException ex)
				{
					if (ex.getMessage() != null && ex.getMessage().startsWith("HTTP 429"))
						throw new IOException("Open Topo Data's free API allows 1000 requests a day, and they're used up: try again tomorrow, or another source");
					throw ex;
				}
				Object answer = Json.parse(Web.text(bytes));
				if (!"OK".equals(Json.string(answer, "status")))
					throw new IOException("Open Topo Data: " + (Json.string(answer, "error") != null ? Json.string(answer, "error") : Json.string(answer, "status")));
				List<Object> results = Json.array(answer, "results");
				for (int i = s; i < e && i - s < results.size(); i++)
				{
					double v = Json.number(results.get(i - s), "elevation");
					if (!Double.isNaN(v) && valid(lat[i], lon[i]))
						z[i] = v;
				}
				if (progress != null && !progress.done(e, lat.length))
					throw new IOException("cancelled");
			}
			return z;
		}
	}
}
