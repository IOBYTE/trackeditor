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

	/**
	 * a short name for it that doesn't change when name does, as a command file names
	 * it (find): lower case, words joined with hyphens
	 */
	public final String		id;
	/** shown in the source list */
	public final String		name;
	/** what to write in the saved file and show: where the heights come from */
	public final String		credit;
	/** the terrain's resolution, m */
	public final double		resolution;
	/** a sensible spacing of samples along each edge, m */
	public final double		spacing;

	/**
	 * A source whose id is made from its name (lower case, the words joined with
	 * hyphens).
	 *
	 * @param name shown in the source list
	 * @param credit where the heights come from
	 * @param resolution the terrain's resolution, m
	 * @param spacing a sensible spacing of samples along each edge, m
	 */
	protected ElevationSource(String name, String credit, double resolution, double spacing)
	{
		this(name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", ""), name, credit, resolution, spacing);
	}

	/**
	 * A source.
	 *
	 * @param id a short name for it that doesn't change (find)
	 * @param name shown in the source list
	 * @param credit where the heights come from
	 * @param resolution the terrain's resolution, m
	 * @param spacing a sensible spacing of samples along each edge, m
	 */
	protected ElevationSource(String id, String name, String credit, double resolution, double spacing)
	{
		this.id = id;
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

	/**
	 * Heights with the survey each came from (sample): a source that knows which, and
	 * when it was, says so here, by the point's index in the heights asked for.
	 */
	private static final ThreadLocal<String[]>	SURVEYS		= new ThreadLocal<String[]>();

	/** Says which survey the height at point i came from and when it was (see SURVEYS). */
	protected static void surveyed(int i, String survey)
	{
		String[] s = SURVEYS.get();
		if (s != null && i < s.length)
			s[i] = survey;
	}

	/** when a source's heights are from, by its id, where it has no record of each place's: as its makers say */
	private static final java.util.Map<String, String>	WHEN	= new java.util.HashMap<String, String>();
	static
	{
		WHEN.put("ahn4", "surveyed 2020 to 2022");
		WHEN.put("navarra-mdt", "surveyed July to September 2024 (earlier where that has none)");
		WHEN.put("flanders-wallonia", "surveyed 2013 to 2015 in Flanders, 2021 and 2022 in Wallonia");
		WHEN.put("emilia-romagna-dtm", "surveyed 2022 to 2026");
		WHEN.put("virtual-shizuoka", "surveyed 2019 to 2025");
		WHEN.put("pmsp-lidar", "surveyed in 2017");
		WHEN.put("gem-15", "from satellite images up to 2024");
		WHEN.put("srtm", "measured in February 2000");
		WHEN.put("copernicus-dem", "measured December 2010 to January 2015");
	}

	/** @return this source's heights' survey where it has no record of each place's: its name and when, as far as its makers say */
	String survey()
	{
		String when = WHEN.get(id);
		return name + ": " + (when == null ? "date not known" : when);
	}

	/**
	 * @return surveys by how many heights are from each, the most first
	 * @param surveys each height's (surveyed); null for none
	 */
	static java.util.Map<String, Integer> mostFirst(Iterable<String> surveys)
	{
		java.util.Map<String, Integer> count = new java.util.LinkedHashMap<String, Integer>();
		for (String s : surveys)
			if (s != null)
				count.merge(s, 1, Integer::sum);
		return mostFirst(count);
	}

	static java.util.Map<String, Integer> mostFirst(java.util.Map<String, Integer> count)
	{
		List<java.util.Map.Entry<String, Integer>> most = new ArrayList<java.util.Map.Entry<String, Integer>>(count.entrySet());
		most.sort((a, b) -> b.getValue() - a.getValue());
		java.util.Map<String, Integer> sorted = new java.util.LinkedHashMap<String, Integer>();
		for (java.util.Map.Entry<String, Integer> e : most)
			sorted.put(e.getKey(), e.getValue());
		return sorted;
	}

	/**
	 * @return when a survey was, in words, from its first and last days: both, one when
	 *         they're the same or there's only one, the years when they're years apart
	 *         (a model put together from many)
	 * @param first, last days as yyyymmdd, 0 for not known
	 */
	static String days(int first, int last)
	{
		if (first <= 0 && last <= 0)
			return "date not known";
		if (first <= 0 || last <= 0 || first == last)
			return "surveyed " + (first <= 0 ? "up to " : last <= 0 ? "from " : "") + day(first > 0 ? first : last);
		if (last / 10000 - first / 10000 > 3)
			return "put together from surveys of " + first / 10000 + " to " + last / 10000;
		return "surveyed " + day(first) + " to " + day(last);
	}

	private static String day(int ymd)
	{
		return String.format(Locale.US, "%d-%02d-%02d", ymd / 10000, ymd / 100 % 100, ymd % 100);
	}

	/** @return heights from another source within this one's (filling in): its fill-ins said by index into its own points, not this one's */
	double[] inner(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
	{
		double[] outer = RESOLUTIONS.get();
		RESOLUTIONS.set(null);
		String[] outerSurveys = SURVEYS.get();
		SURVEYS.set(null);
		try
		{
			return heights(lat, lon, progress);
		}
		finally
		{
			RESOLUTIONS.set(outer);
			SURVEYS.set(outerSurveys);
		}
	}

	/** the sources that failed while heights are being got, and what came of it (noting), by what failed: each said once */
	private static final ThreadLocal<java.util.Map<String, String>>	PROBLEMS	= new ThreadLocal<java.util.Map<String, String>>();

	/** gets heights (see noting) */
	interface Getting<T>
	{
		T get() throws IOException;
	}

	/**
	 * Gets heights, noting the sources that failed on the way but were done without
	 * (another's heights, or none, in their place): the heights come, not the best
	 * there are.
	 *
	 * @param problems where they go, a sentence each
	 * @param getting gets the heights, on this thread
	 */
	static <T> T noting(List<String> problems, Getting<T> getting) throws IOException
	{
		java.util.Map<String, String> outer = PROBLEMS.get(), mine = new java.util.LinkedHashMap<String, String>();
		PROBLEMS.set(mine);
		try
		{
			return getting.get();
		}
		finally
		{
			PROBLEMS.set(outer);
			for (java.util.Map.Entry<String, String> e : mine.entrySet())
			{
				problems.add(e.getValue());
				if (outer != null)
					outer.putIfAbsent(e.getKey(), e.getValue());
			}
		}
	}

	/** Notes that something failed and was done without (see noting). */
	static void doneWithout(String what, IOException why, String instead)
	{
		java.util.Map<String, String> problems = PROBLEMS.get();
		if (problems == null)
			return;
		String said = why.getMessage() == null ? why.toString() : why.getMessage().replaceAll("\\s+", " ").trim();
		if (said.length() > 200)
			said = said.substring(0, 200) + "...";
		problems.putIfAbsent(what, what + " failed (" + said + "): " + instead);
	}

	/** Thrown for a place a survey doesn't take in: it has no heights there, rather than failing to send them. */
	static final class NoSurvey extends IOException
	{
		private static final long serialVersionUID = 1L;

		NoSurvey(String message)
		{
			super(message);
		}
	}

	/** Heights, and how far apart the data each came from has its samples, m (NaN where none). */
	public static final class Sampled
	{
		/** what failed and was done without, a sentence each (noting) */
		public final List<String>	problems	= new ArrayList<String>();
		public final double[]		heights, resolution;
		/** the source each height came from (null where there's none) */
		public final ElevationSource[]	from;
		/** the survey each height came from and when it was, as far as the source says (null where there's no height) */
		public final String[]		surveys;
		/** the sources the heights came from, the finest first */
		public final List<ElevationSource>	sources	= new ArrayList<ElevationSource>();

		Sampled(double[] heights, double[] resolution)
		{
			this.heights = heights;
			this.resolution = resolution;
			this.from = new ElevationSource[heights.length];
			this.surveys = new String[heights.length];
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
		String[] outerSurveys = SURVEYS.get(), surveys = new String[lat.length];
		SURVEYS.set(surveys);
		double[] z;
		List<String> problems = new ArrayList<String>();
		try
		{
			z = noting(problems, () -> heights(lat, lon, progress));
		}
		finally
		{
			SURVEYS.set(outerSurveys);
			RESOLUTIONS.set(outer);
		}
		for (int i = 0; i < z.length; i++)
			if (Double.isNaN(z[i]))
				r[i] = Double.NaN;
		Sampled s = new Sampled(z, r);
		s.problems.addAll(problems);
		for (int i = 0; i < z.length; i++)
			if (!Double.isNaN(z[i]))
			{
				s.from[i] = this;
				s.surveys[i] = surveys[i] != null ? surveys[i] : survey();
			}
		s.sources.add(this);
		return s;
	}

	/**
	 * @return the heights at the points from the finest data there is: this source's,
	 *         and where it has none, or only coarser data (it filled in from a coarser
	 *         one), any finer source that covers the place, GeoTIFF or points, finest
	 *         first. A finer source that doesn't answer is passed over, and noted
	 *         (Sampled.problems).
	 */
	public Sampled finest(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
	{
		return finest(lat, lon, progress, ALL);
	}

	/** @param others the sources that may be finer (finest's: ALL) */
	Sampled finest(double[] lat, double[] lon, EdgeHeights.Progress progress, List<ElevationSource> others) throws IOException
	{
		List<String> passed = new ArrayList<String>();
		Sampled s = noting(passed, () -> finestOf(lat, lon, progress, others));
		// (each failure once, whichever of the sources it was met in)
		s.problems.clear();
		s.problems.addAll(passed);
		return s;
	}

	private Sampled finestOf(double[] lat, double[] lon, EdgeHeights.Progress progress, List<ElevationSource> others) throws IOException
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
				if (Web.isCancelled(e))
					throw e;
				// (no answer: what there is stays)
				doneWithout(other.name, e, "its heights aren't used");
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
					s.surveys[i] = o.surveys[k];
					used = true;
				}
			}
			if (used)
				s.sources.add(0, other);
		}
		// (one whose every height is another's since isn't credited; with no heights at all, the one asked)
		List<ElevationSource> kept = new ArrayList<ElevationSource>(s.sources);
		kept.retainAll(Arrays.asList(s.from));
		if (!kept.isEmpty())
		{
			s.sources.clear();
			s.sources.addAll(kept);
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

		/** @return which survey the height there is from and when it was (see surveyed); null where only the source as a whole says (survey) */
		default String survey(double lat, double lon)
		{
			return null;
		}
	}

	/** the most pixels across or down an area's piece is asked for in */
	public static final int		AREA_PIECE	= 2000;

	/**
	 * @return the heights over an area (latitude and longitude, degrees) at about
	 *         resolution m a pixel, from a source that can send them whole (an
	 *         elevation map, see ElevationMap); null when this one can't: ask for
	 *         points instead
	 * @throws IOException when it can but this time didn't, or progress stopped it (Web.Cancelled: see Web.isCancelled)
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

	public static final ElevationSource			USGS		= new ElevationSource("usgs-3dep", "USGS 3DEP, 1 to 10 m (United States)",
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
				if (Web.isCancelled(e))
					throw e;
				// too far apart, or the image service didn't answer: point by point
				return EdgeHeights.usgs(lat, lon, progress);
			}
			double[] z = new double[lat.length];
			// how fine the data under each is: 1 m where there's lidar, 3 to 30 m where not (as far as the catalog says)
			Grid grid = grid((south + north) / 2, (west + east) / 2, resolution);
			double size = PIECE * grid.px;
			for (int i = 0; i < lat.length; i++)
			{
				z[i] = valid(lat[i], lon[i]) ? area.at(lat[i], lon[i]) : Double.NaN;
				if (Double.isNaN(z[i]))
					continue;
				double[] p = grid.projection.project(lat[i], lon[i]);
				int pi = (int) Math.floor(p[0] / size), pj = (int) Math.floor(p[1] / size);
				String key = key(grid, pi, pj);
				double[] fine = fineness(key);
				if (fine.length > 0)
				{
					int cell = cell(fine.length, p[0] / size - pi, p[1] / size - pj);
					if (fine[cell] > 0)
						fellBack(i, fine[cell]);
				}
				String survey = surveyAt(grid, p);
				if (survey != null)
					surveyed(i, survey);
			}
			return z;
		}

		/** the cells across and down a piece its data's resolution is kept for (about 20 m each) */
		private static final int					CELLS		= 50;
		/** each piece's data's resolution by cell, rows from the south (one for the whole piece when it's all the same; none when not known), as read */
		private final java.util.Map<String, double[]>	fineness	= new java.util.HashMap<String, double[]>();

		/** each piece's data's survey by cell, as fineness has its resolution (null for one not known) */
		private final java.util.Map<String, String[]>	surveys		= new java.util.HashMap<String, String[]>();

		/** @return which of a piece's cells (one, or CELLS across and down) a place is in, x and y from its south west corner, 0 to 1 */
		private int cell(int count, double x, double y)
		{
			int cells = (int) Math.round(Math.sqrt(count));
			return Math.min(cells - 1, (int) (y * cells)) * cells + Math.min(cells - 1, (int) (x * cells));
		}

		/** @return the survey the data at a point of the grid is from and when it was, null for not known */
		private String surveyAt(Grid grid, double[] p)
		{
			double size = PIECE * grid.px;
			int i = (int) Math.floor(p[0] / size), j = (int) Math.floor(p[1] / size);
			String[] of = surveys(key(grid, i, j));
			return of.length == 0 ? null : of[cell(of.length, p[0] / size - i, p[1] / size - j)];
		}

		/** @return the survey a piece's data is from and when it was, by cell (see surveys), from its record */
		private String[] surveys(String key)
		{
			synchronized (surveys)
			{
				String[] had = surveys.get(key);
				if (had != null)
					return had;
				Object record = record(key);
				List<Object> names = Json.array(record, "surveys"), from = Json.array(record, "from");
				String[] cells = new String[from.size()];
				for (int k = 0; k < cells.length; k++)
				{
					int n = from.get(k) instanceof Number ? ((Number) from.get(k)).intValue() : -1;
					cells[k] = n >= 0 && n < names.size() && names.get(n) instanceof String ? (String) names.get(n) : null;
				}
				if (cells.length != 1 && cells.length != CELLS * CELLS)
					cells = new String[0];
				surveys.put(key, cells);
				return cells;
			}
		}

		/** @return how far apart a piece's data has its heights, m, by cell (see fineness; 0 for one not known), from its record */
		private double[] fineness(String key)
		{
			synchronized (fineness)
			{
				double[] had = fineness.get(key);
				if (had != null)
					return had;
				List<Object> list = Json.array(record(key), "resolutions");
				double[] cells = new double[list.size()];
				for (int k = 0; k < cells.length; k++)
					cells[k] = list.get(k) instanceof Number ? ((Number) list.get(k)).doubleValue() : 0;
				if (cells.length != 1 && cells.length != CELLS * CELLS)
					cells = new double[0];
				fineness.put(key, cells);
				return cells;
			}
		}

		/**
		 * Which raster the data under a piece is from, by cell: the finest of those
		 * whose outline a cell's middle is in, of those as fine the one the service
		 * puts on top (the lowest "Best").
		 *
		 * @param rasters the catalog's: id, publication date, pixel size, "Best"
		 * @param outlines each one's rings (the grid's units); null when the catalog gave none: taken as all over
		 * @return for each cell the raster's place in the list, or one for all when they're the same; -1 where no raster is
		 */
		private int[] rasterUnder(Grid grid, int i, int j, List<double[]> rasters, List<List<double[][]>> outlines)
		{
			double size = PIECE * grid.px;
			int[] cells = new int[CELLS * CELLS];
			boolean same = true;
			for (int r = 0; r < CELLS; r++)
				for (int c = 0; c < CELLS; c++)
				{
					double x = (i + (c + 0.5) / CELLS) * size, y = (j + (r + 0.5) / CELLS) * size, finest = 0;
					int which = -1;
					for (int k = 0; k < rasters.size(); k++)
					{
						double apart = EdgeHeights.usgsResolution(rasters.get(k)[2]);
						if (apart > 0 && (which < 0 || apart < finest || apart == finest && rasters.get(k)[3] < rasters.get(which)[3])
							&& (outlines.get(k) == null || inRings(outlines.get(k), x, y)))
						{
							finest = apart;
							which = k;
						}
					}
					cells[r * CELLS + c] = which;
					same &= which == cells[0];
				}
			return same ? new int[] { cells[0] } : cells;
		}

		/** @return whether a point is inside a polygon's rings (in a hole: not) */
		private boolean inRings(List<double[][]> rings, double x, double y)
		{
			boolean in = false;
			for (double[][] ring : rings)
				for (int a = 0, b = ring.length - 1; a < ring.length; b = a++)
					if (ring[a][1] > y != ring[b][1] > y && x < (ring[b][0] - ring[a][0]) * (y - ring[a][1]) / (ring[b][1] - ring[a][1]) + ring[a][0])
						in = !in;
			return in;
		}

		/** @return a catalog feature's outline: its rings, or null when it has none */
		private List<double[][]> rings(Object feature)
		{
			List<double[][]> rings = new ArrayList<double[][]>();
			for (Object ring : Json.array(Json.object(feature, "geometry"), "rings"))
			{
				List<?> points = (List<?>) ring;
				double[][] xy = new double[points.size()][];
				for (int k = 0; k < xy.length; k++)
				{
					List<?> p = (List<?>) points.get(k);
					xy[k] = new double[] { ((Number) p.get(0)).doubleValue(), ((Number) p.get(1)).doubleValue() };
				}
				rings.add(xy);
			}
			return rings.isEmpty() ? null : rings;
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
			Web.check(progress == null || progress.done(0, tiffs.length));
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
					Web.check(progress == null || progress.done(++done[0], tiffs.length));
				}
			downloadAll(grid, fresh, tiffs, done, tiffs.length, progress);
			if (!fresh.isEmpty() || !due.isEmpty())
				checkNewer(grid, fresh, due, tiffs);
			return new Area()
			{
				@Override
				public double at(double lat, double lon)
				{
					double[] p = grid.projection.project(lat, lon);
					int i = (int) Math.floor(p[0] / size), j = (int) Math.floor(p[1] / size);
					if (i < i0 || i > i1 || j < j0 || j > j1)
						return Double.NaN;
					double z = tiffs[(j - j0) * across + (i - i0)].at(p[0], p[1]);
					return !Double.isNaN(z) && z > -1000 ? z : Double.NaN;
				}

				@Override
				public String survey(double lat, double lon)
				{
					return surveyAt(grid, grid.projection.project(lat, lon));
				}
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
						throw new Web.Cancelled(e);
					}
					catch (java.util.concurrent.ExecutionException e)
					{
						Throwable cause = e.getCause();
						throw cause instanceof IOException ? (IOException) cause : new IOException(String.valueOf(cause), cause);
					}
					Web.check(progress == null || progress.done(++done[0], total));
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
					if (Web.isCancelled(e))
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

		/** @return whether a kept piece's sources were last looked at longer ago than CHECK_EVERY (or never), or its record doesn't say how fine they are or which surveys */
		private boolean checkDue(String key)
		{
			Object record = record(key);
			if (Json.array(record, "resolutions").isEmpty() || Json.array(record, "from").isEmpty())
				return true;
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
		 * (their id, publication date, finest pixel size and outline), and keeps that
		 * beside each piece with when, how fine the data under it is (fineness) and which
		 * surveys it's from (surveys). A kept piece due a check whose finest raster is now
		 * newer, or that now has a raster as fine or finer it didn't have, is
		 * downloaded again. When the catalog doesn't answer, or the new one can't be
		 * downloaded, the pieces are as they are, and checked next time.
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
			List<List<double[][]>> outlines = new ArrayList<List<double[][]>>();
			List<String> names = new ArrayList<String>();
			boolean allSent;
			try
			{
				String envelope = String.format(Locale.US, "{\"xmin\":%.3f,\"ymin\":%.3f,\"xmax\":%.3f,\"ymax\":%.3f,\"spatialReference\":{\"wkid\":%d}}",
					left, bottom, right, top, grid.wkid);
				String u = usgsCatalog + "?where=" + URLEncoder.encode("Category=1", "UTF-8") + "&geometry=" + URLEncoder.encode(envelope, "UTF-8")
					+ "&geometryType=esriGeometryEnvelope&spatialRel=esriSpatialRelIntersects&outFields=OBJECTID,pubdate,LowPS,Best,Name,StartDate,EndDate&returnGeometry=true&outSR="
					+ grid.wkid + "&maxAllowableOffset=2&geometryPrecision=1&f=json";
				Object answer = Json.parse(Web.text(Web.get(u)));
				List<Object> features = Json.array(answer, "features");
				if (Json.object(answer, "error") != null)
					return;
				// (more rasters than it sends at once: a finer one may be among the rest)
				allSent = !"true".equals(Json.string(answer, "exceededTransferLimit"));
				for (Object feature : features)
				{
					outlines.add(rings(feature));
					Object a = Json.object(feature, "attributes");
					rasters.add(new double[] { Json.number(a, "OBJECTID"), Json.number(a, "pubdate"), Json.number(a, "LowPS"), Json.number(a, "Best") });
					String survey = Json.string(a, "Name");
					names.add(survey == null || survey.isEmpty() ? null : survey + ": " + days(yyyymmdd(a, "StartDate"), yyyymmdd(a, "EndDate")));
				}
			}
			catch (IOException | RuntimeException e)
			{
				if (Web.isCancelled(e))
					throw new Web.Cancelled(e);
				// no answer: checked next time
				return;
			}
			List<int[]> again = new ArrayList<int[]>();
			for (int[] p : due)
			{
				String key = key(grid, p[0], p[1]);
				if (newer(record(key), rasters))
					again.add(p);
			}
			// (each new one takes the kept one's place when it's here)
			try
			{
				downloadAll(grid, again, tiffs, new int[] { 0 }, again.size(), null);
			}
			catch (IOException e)
			{
				if (Web.isCancelled(e))
					throw e;
				// the kept ones do; not noted as checked, so they're looked at again next time
				doneWithout("USGS 3DEP's newer survey", e, "the heights are the ones kept from before it");
				all.removeAll(again);
			}
			StringBuilder text = new StringBuilder("{\"checked\": ").append(System.currentTimeMillis()).append(", \"rasters\": [");
			for (int r = 0; r < rasters.size(); r++)
				text.append(r == 0 ? "" : ", ").append(String.format(Locale.US, "[%.0f, %.0f, %s]", rasters.get(r)[0], rasters.get(r)[1],
					Double.isNaN(rasters.get(r)[2]) ? "null" : String.format(Locale.US, "%.6f", rasters.get(r)[2])));
			text.append("]");
			for (int[] p : all)
			{
				StringBuilder own = new StringBuilder(text);
				int[] from = allSent ? rasterUnder(grid, p[0], p[1], rasters, outlines) : new int[0];
				double[] cells = new double[from.length];
				String[] of = new String[from.length];
				for (int k = 0; k < from.length; k++)
				{
					cells[k] = from[k] < 0 ? 0 : EdgeHeights.usgsResolution(rasters.get(from[k])[2]);
					of[k] = from[k] < 0 ? null : names.get(from[k]);
				}
				if (allSent)
				{
					own.append(", \"surveys\": [");
					for (int k = 0; k < names.size(); k++)
						own.append(k == 0 ? "" : ", ").append(names.get(k) == null ? "null" : "\"" + names.get(k).replace("\\", "\\\\").replace("\"", "\\\"") + "\"");
					own.append("], \"from\": [");
					for (int k = 0; k < from.length; k++)
						own.append(k == 0 ? "" : ", ").append(from[k]);
					own.append("]");
					own.append(", \"resolutions\": [");
					for (int k = 0; k < cells.length; k++)
						own.append(k == 0 ? "" : ", ").append(String.format(Locale.US, "%.1f", cells[k]));
					own.append("]");
				}
				String key = key(grid, p[0], p[1]);
				keep(own.append("}\n").toString().getBytes(java.nio.charset.StandardCharsets.UTF_8), new java.io.File(folder, key + ".json"));
				synchronized (fineness)
				{
					fineness.put(key, cells);
				}
				synchronized (surveys)
				{
					surveys.put(key, of);
				}
			}
		}

		/** @return a day the catalog gives as yyyymmdd, a number or text; 0 for none */
		private int yyyymmdd(Object attributes, String name)
		{
			double n = Json.number(attributes, name);
			String text = Double.isNaN(n) ? Json.string(attributes, name) : String.format(Locale.US, "%.0f", n);
			return text != null && text.trim().matches("(19|20)\\d{6}") ? Integer.parseInt(text.trim()) : 0;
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
	public static final ElevationSource			AHN			= new ElevationSource("ahn4", "AHN4, 0.5 m (the Netherlands)",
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
				Web.check(progress == null || progress.done(done, lat.length));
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
						if (Web.isCancelled(e) || Web.tooMany(e))
							throw e;
						last = e;
						if (!(e instanceof NoSurvey))
							doneWithout("Part of " + name, e, "the heights there are from other sources, or missing");
					}
					done++;
					Web.check(progress == null || progress.done(done, count));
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
				if (!"GEOTIFF_FLOAT32".equals(format) || Web.isCancelled(ex) || Web.tooMany(ex))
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
				throw new NoSurvey("PDOK: " + (text.length() > 300 ? text.substring(0, 300) + "..." : text));
			}
			return bytes;
		}
	};

	/**
	 * France's IGN (Geoplateforme altimetry service): LiDAR HD's ground model, 0.5
	 * m, where it's been flown, and RGE ALTI, 1 m (lidar and aerial survey), where
	 * not yet
	 */
	public static final ElevationSource			IGN			= new ElevationSource("ign-france", "IGN LiDAR HD and RGE ALTI, 0.5 to 1 m (France)",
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
						throw new IOException("IGN: " + ex.getMessage(), ex);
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
					Web.check(progress == null || progress.done(done, total));
				}
			}
			return z;
		}
	};

	/**
	 * England's Environment Agency: its LIDAR composite ground model (DTM), 1 m,
	 * from its coverage service, in squares around the track in the National Grid
	 */
	public static final ElevationSource			EA			= new ElevationSource("ea-england", "Environment Agency LIDAR, 1 m (England)",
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
					if (Web.isCancelled(e))
						throw e;
					// still too many after waiting: the other squares would be turned away too
					// (the cause kept: still too many, HTTP 429, to those that ask)
					if (Web.tooMany(e))
						throw new IOException(Web.describeError(e, "the Environment Agency's service"), e);
					last = e;
					if (!(e instanceof NoSurvey))
						doneWithout("Part of " + name, e, "the heights there are from other sources, or missing");
				}
				done++;
				Web.check(progress == null || progress.done(done, squares.size()));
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
			String url = String.format(Locale.US,
				"%s?service=WCS&version=2.0.1&request=GetCoverage&coverageId=13787b9a-26a4-4775-8523-806d13af58fc__Lidar_Composite_Elevation_DTM_1m"
					+ "&format=image/tiff&geotiff:compression=Deflate&subset=E(%.0f,%.0f)&subset=N(%.0f,%.0f)",
				eaLidar, box[0], box[2], box[1], box[3]);
			byte[] bytes;
			try
			{
				bytes = size > SMALLEST ? Web.getOnceWaitBusy(url) : Web.get(url);
			}
			catch (IOException e)
			{
				if (Web.wasBusy())
					areaPause = Math.min(SLOWEST_PAUSE, 2 * areaPause);
				if (size <= SMALLEST || !Web.tooSlow(e))
					throw e;
				quarters(x0, y0, size, pieces);
				return;
			}
			// slower while the service is busy, faster again as it answers
			areaPause = Web.wasBusy() ? Math.min(SLOWEST_PAUSE, 2 * areaPause) : Math.max(AREA_PAUSE, areaPause * 3 / 4);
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
				if (Web.isCancelled(e) || Web.tooMany(e))
					throw e;
				// the tiles can't be had: the coverage service
				fetch(x0, y0, size, pieces);
				return;
			}
			if (!any)
				throw new NoSurvey("Environment Agency: no survey here");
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
					zip = Web.get(eaTiles + "/" + TILES_YEAR + "/1/" + name[1]);
				}
				catch (IOException e)
				{
					if (Web.statusCode(e) == 404)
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
					if (Web.isCancelled(quarter) || Web.tooMany(quarter))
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


	/** the Welsh Government's LiDAR terrain model: one cloud-optimised GeoTIFF of all Wales (WALES) */
	public static String	walesDtm	= "https://dmwproductionblob.blob.core.windows.net/cogs/lidar/wales_dtm_32bit_cog.tif";

	/**
	 * Wales: the Welsh Government's national LiDAR composite terrain model (DTM), 1
	 * m, all Wales in one cloud-optimised GeoTIFF on the National Grid (EPSG:27700),
	 * the one DataMapWales's LiDAR download page links (walesDtm): a place's pixels
	 * read from it a part at a time (RemoteTiff), at full resolution or the overview
	 * as fine as asked for. The survey stops at the coast and has gaps inland: no
	 * height there, where another source fills in (ElevationSource.finest). England's
	 * Environment Agency model (EA) stops at the border.
	 */
	public static final ElevationSource			WALES		= new ElevationSource("wg-wales", "Welsh Government LiDAR DTM, 1 m (Wales)",
		"Welsh Government LiDAR composite DTM 1 m (contains Welsh Government LiDAR data, DataMapWales, Open Government Licence v3.0)", 1, 2)
	{
		/** the model, opened once a session (its header and directories), and the address it's from */
		private RemoteTiff	tiff;
		private String		opened;

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, WALES_OUTLINE);
		}

		@Override
		public boolean sendsAreas()
		{
			return true;
		}

		private synchronized RemoteTiff tiff() throws IOException
		{
			if (tiff == null || !walesDtm.equals(opened))
			{
				tiff = RemoteTiff.open(walesDtm);
				opened = walesDtm;
			}
			return tiff;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			double[] x = new double[lat.length], y = new double[lat.length];
			boolean any = false;
			for (int i = 0; i < lat.length; i++)
			{
				x[i] = y[i] = Double.NaN;
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
					continue;
				double[] g = BritishGrid.fromLatLon(lat[i], lon[i]);
				x[i] = g[0];
				y[i] = g[1];
				any = true;
			}
			if (!any)
				return z;
			RemoteTiff.Part t = tiff().loadPoints(0, x, y, progress);
			for (int i = 0; i < lat.length; i++)
				if (!Double.isNaN(x[i]))
					z[i] = t.at(x[i], y[i]);
			return z;
		}

		/** The heights over the box: its outline on the Grid (points along its sides), at the overview as fine as asked for. */
		@Override
		public Area area(double south, double west, double north, double east, double resolution, EdgeHeights.Progress progress) throws IOException
		{
			final int along = 16;
			double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
			for (int k = 0; k <= along; k++)
			{
				double t = (double) k / along;
				for (double[] ll : new double[][] { { south, west + (east - west) * t }, { north, west + (east - west) * t }, { south + (north - south) * t, west },
					{ south + (north - south) * t, east } })
				{
					double[] g = BritishGrid.fromLatLon(ll[0], ll[1]);
					x0 = Math.min(x0, g[0]);
					y0 = Math.min(y0, g[1]);
					x1 = Math.max(x1, g[0]);
					y1 = Math.max(y1, g[1]);
				}
			}
			final RemoteTiff t = tiff();
			if (x1 < t.left || x0 > t.right() || y1 < t.bottom() || y0 > t.top)
				throw new IOException("Welsh Government LiDAR: no heights here");
			final int level = t.levelFor(Math.max(resolution, 1e-3));
			final RemoteTiff.Part part = t.load(level, Math.max(x0, t.left), Math.max(y0, t.bottom()), Math.min(x1, t.right()), Math.min(y1, t.top), progress);
			return (lat, lon) -> {
				double[] g = BritishGrid.fromLatLon(lat, lon);
				return part.at(g[0], g[1]);
			};
		}
	};

	/**
	 * Wales, roughly (latitude, longitude, degrees): generous out to sea, close along
	 * the border with England (the Dee, Offa's Dyke's line, the Wye), so a track in
	 * England near it (Oulton Park) isn't in it
	 */
	private static final double[][]	WALES_OUTLINE	= { { 53.50, -3.30 }, { 53.33, -3.20 }, { 53.22, -3.02 }, { 53.18, -2.95 }, { 53.09, -2.90 },
		{ 52.98, -2.73 }, { 52.93, -3.05 }, { 52.83, -3.12 }, { 52.76, -3.07 }, { 52.66, -3.01 }, { 52.55, -3.10 }, { 52.46, -3.14 },
		{ 52.35, -3.02 }, { 52.25, -2.97 }, { 52.18, -3.08 }, { 52.07, -3.10 }, { 51.93, -2.97 }, { 51.83, -2.68 }, { 51.64, -2.65 },
		{ 51.50, -2.85 }, { 51.35, -3.20 }, { 51.45, -4.40 }, { 51.55, -5.40 }, { 52.10, -5.40 }, { 52.80, -4.90 }, { 53.00, -4.85 },
		{ 53.45, -4.75 }, { 53.50, -4.20 }, { 53.40, -3.60 } };

	/**
	 * Mainland Norway: Kartverket's National Detailed Elevation Model (NDH),
	 * Digital Terrain Model (DTM1), at 1 m. The WCS services are split among
	 * ETRS89 / UTM zones 32N, 33N and 35N (EPSG:25832, 25833 and 25835).
	 * Heights are metres in the Norwegian NN2000 vertical datum.
	 */
	public static final ElevationSource			NORWAY		= new ElevationSource("kartverket-dtm1", "Kartverket NDH DTM1, 1 m (mainland Norway)",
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
					new double[] { x0 - 1, y0 - 1, x0 + TILE + 1, y0 + TILE + 1 });
				for (int i : points)
					z[i] = tiff.at(x[i], y[i]);
				done += points.size();
				Web.check(progress == null || progress.done(done, lat.length));
			}
			return z;
		}

		/** @return a 1 m GeoTIFF for a square in the selected UTM zone, a pixel more all round (the blend at its edge has its neighbors) */
		private byte[] coverage(int zone, double x0, double y0) throws IOException
		{
			String url = String.format(Locale.US,
				"%s?SERVICE=WCS&VERSION=1.0.0&REQUEST=GetCoverage&COVERAGE=%s&CRS=EPSG:%d"
					+ "&BBOX=%.0f,%.0f,%.0f,%.0f&WIDTH=%d&HEIGHT=%d&FORMAT=GeoTIFF",
				services[zone], coverages[zone], zone == 0 ? 25832 : zone == 1 ? 25833 : 25835,
				x0 - 1, y0 - 1, x0 + TILE + 1, y0 + TILE + 1, TILE + 2, TILE + 2);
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
	public static final ElevationSource			SPAIN		= new ElevationSource("ign-mdt05", "IGN MDT05, 5 m (Spain)",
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
				Web.check(progress == null || progress.done(done, lat.length));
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
	 * tiles of 256 by 256 heights, each the height at its pixel's middle. The 1 m one
	 * at zoom 17 where Japan has it (DEM1A from airborne laser, served only as PNG:
	 * see parsePngTile), else the 5 m ones at zoom 15 (DEM5A from airborne laser,
	 * 0.3 m; DEM5B and DEM5C from photos), else the 10 m one at zoom 14 (DEM10B from
	 * the maps' contours, 5 m); those as text (rows north to south, commas between,
	 * "e" for none, metres).
	 */
	public static final ElevationSource			JAPAN		= new ElevationSource("gsi-dem", "GSI DEM, 1 to 10 m (Japan)",
		"GSI Tiles elevation tiles (Fundamental Geospatial Data Digital Elevation Model), Geospatial Information Authority of Japan", 1, 2)
	{
		/** the layers, finest first, the zoom each is at, and how far apart its heights are, m (a coarser one's said: fellBack) */
		private final String[]						LAYERS	= { "dem1a_png", "dem5a", "dem5b", "dem5c", "dem" };
		private final int[]							ZOOMS	= { 17, 15, 15, 15, 14 };
		private final double[]						APART	= { 1, 5, 5, 5, 10 };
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
						// (a 5 m layer where there's no 1 m one, the 10 m one where there's neither)
						if (!Double.isNaN(z[i]) && APART[k] > 1)
							fellBack(i, APART[k]);
					}
				if (progress != null && (i % 50 == 49 || i == lat.length - 1) && !progress.done(i + 1, lat.length))
					throw new Web.Cancelled();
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
				heights = layer.endsWith("_png") ? parsePngTile(Web.get(gsiTiles + "/" + key + ".png"))
					: parseTile(Web.text(Web.get(gsiTiles + "/" + key + ".txt")));
			}
			catch (IOException e)
			{
				// none there: the 1 m and 5 m ones cover parts of Japan only
				if (Web.statusCode(e) != 404)
					throw new IOException("GSI elevation tiles: " + e.getMessage(), e);
			}
			synchronized (tiles)
			{
				tiles.put(key, heights);
			}
			return heights;
		}
	};

	/** VIRTUAL SHIZUOKA's open data bucket, its files on the JGD2024 datum (heights as the GSI's are now) */
	public static String	virtualShizuoka	= "https://virtual-shizuoka.s3.ap-northeast-1.amazonaws.com/JGD2024";

	/**
	 * Shizuoka Prefecture's VIRTUAL SHIZUOKA airborne laser survey: its ground grid
	 * (LP Grid), a height every 0.5 m made from the ground points (16 a square metre
	 * or more), as zipped text, a line each: easting, northing (m, Japan Plane
	 * Rectangular CS VIII, EPSG:6676) and height (m) at the cell's middle, a cell
	 * with no ground left out. A file is one of the National Basic Map Grid's 1:500
	 * sheets, 400 m by 300 m, named by its code (08ME3916: zone 8, sheet ME of
	 * 1:50000, 39 of 1:5000, 16 of 1:500). The surveys were flown over several
	 * years; where two meet each has part of a sheet, so a sheet's heights are put
	 * together from every survey that has it, newest first. Downloaded sheets are
	 * kept between sessions (the surveys don't change). Where there are none, the
	 * GSI's tiles fill in (JAPAN).
	 */
	public static final ElevationSource			SHIZUOKA	= new ElevationSource("virtual-shizuoka", "VIRTUAL SHIZUOKA, 0.5 m (Shizuoka, Japan)",
		"VIRTUAL SHIZUOKA point cloud data, LP ground grid (Shizuoka Prefecture, CC BY 4.0); where it has none, GSI Tiles elevation tiles (Fundamental Geospatial Data Digital Elevation Model), Geospatial Information Authority of Japan",
		0.5, 1)
	{
		/** the surveys, as the bucket names them (year, then part), oldest first: BLOCKS gives each by its place here */
		private final String[]		SURVEYS		= { "2019/01", "2020/01", "2021/01", "2021/02", "2022/01", "2023/01", "2025/01" };
		/**
		 * the 1:5000 sheets (4 km by 3 km) the surveys have any of, each followed by
		 * the surveys (their places in SURVEYS) that do, from the bucket's list in
		 * December 2026
		 */
		private final String		BLOCKS		= 		"LD334 LD344 LD434 LD444 LD524 LD534 LD544 LD614 LD624 LD634 LD644 LD714 LD724 LD734 LD744 LD814 LD824 LD834 "
		+ "LD844 LD914 LD924 LD934 LD944 MC496 MC586 MC596 MC666 MC676 MC686 MC696 MC756 MC7636 MC7736 MC786 MC796 MC843 "
		+ "MC8536 MC8636 MC8736 MC886 MC896 MC9435 MC953 MC963 MC9736 MC986 MC996 MD014 MD024 MD034 MD044 MD114 MD124 "
		+ "MD134 MD144 MD214 MD224 MD234 MD244 MD304 MD314 MD324 MD334 MD344 MD4046 MD414 MD4234 MD434 MD444 MD456 MD466 "
		+ "MD5046 MD5146 MD5234 MD5334 MD5445 MD553456 MD56356 MD576 MD606 MD6146 MD62346 MD63345 MD64456 MD653456 MD6635 "
		+ "MD6756 MD706 MD7146 MD7246 MD73346 MD743456 MD75356 MD7635 MD7735 MD806 MD816 MD826 MD8336 MD843 MD8535 MD8635 "
		+ "MD8735 MD906 MD916 MD9236 MD933 MD943 MD953 MD963 MD97356 MD9856 ME012 ME022 ME102 ME112 ME122 ME202 ME212 "
		+ "ME222 ME232 ME242 ME252 ME262 ME272 ME2802 ME290 ME302 ME312 ME322 ME332 ME342 ME352 ME362 ME372 ME3802 ME390 "
		+ "ME402 ME412 ME422 ME432 ME442 ME452 ME462 ME472 ME4802 ME490 ME502 ME512 ME522 ME532 ME542 ME552 ME562 ME572 "
		+ "ME5802 ME590 ME602 ME612 ME622 ME632 ME642 ME652 ME662 ME672 ME6802 ME690 ME702 ME712 ME722 ME732 ME742 ME752 "
		+ "ME762 ME772 ME7802 ME790 ME802 ME812 ME822 ME832 ME842 ME852 ME862 ME872 ME8802 ME890 ME90235 ME912 ME922 "
		+ "ME932 ME942 ME952 ME962 ME972 ME9802 ME990 MF100 MF200 MF210 MF300 MF310 MF400 MF410 MF500 MF510 MF600 MF610 "
		+ "MF700 MF800 MF810 MF900 MF910 NC0435 NC053 NC063 NC0736 NC086 NC096 NC135 NC1435 NC1535 NC1636 NC176 NC186 "
		+ "NC1946 NC235 NC2435 NC253 NC2636 NC276 NC286 NC2946 NC3335 NC343 NC353 NC3636 NC376 NC386 NC39346 NC423 NC433 "
		+ "NC443 NC453 NC4636 NC4736 NC4836 NC4936 NC5235 NC533 NC543 NC553 NC5636 NC5736 NC5836 NC5936 NC6135 NC6235 "
		+ "NC633 NC643 NC653 NC663 NC673 NC683 NC693 NC7135 NC723 NC733 NC743 NC753 NC763 NC773 NC783 NC793 NC803 NC813 "
		+ "NC823 NC833 NC843 NC853 NC863 NC873 NC883 NC893 NC903 NC913 NC923 NC933 NC943 NC953 NC963 NC973 NC983 NC993 "
		+ "ND0036 ND0136 ND023 ND033 ND043 ND053 ND063 ND07356 ND0835 ND0935 ND10346 ND113 ND123 ND133 ND143 ND153 ND163 "
		+ "ND17356 ND183 ND193 ND20346 ND213 ND223 ND233 ND243 ND253 ND263 ND273 ND283 ND293 ND30346 ND313 ND323 ND333 "
		+ "ND343 ND353 ND363 ND373 ND383 ND393 ND403 ND413 ND423 ND433 ND443 ND453 ND463 ND473 ND483 ND493 ND503 ND513 "
		+ "ND523 ND533 ND543 ND553 ND563 ND573 ND583 ND593 ND603 ND613 ND623 ND633 ND643 ND653 ND663 ND673 ND683 ND693 "
		+ "ND703 ND713 ND723 ND733 ND743 ND753 ND763 ND773 ND783 ND793 ND803 ND813 ND823 ND833 ND843 ND853 ND863 ND873 "
		+ "ND883 ND893 ND903 ND913 ND923 ND933 ND943 ND953 ND963 ND973 ND983 NE00235 NE012 NE022 NE032 NE042 NE052 NE062 "
		+ "NE072 NE0802 NE090 NE10235 NE11235 NE12235 NE132 NE142 NE1502 NE1602 NE1702 NE1802 NE190 NE2035 NE2135 NE22235 "
		+ "NE2325 NE242 NE2502 NE260 NE270 NE280 NE290 NE303 NE313 NE370 NE380 NE390 NE403 NE413 NE480 NE490 NE503 NE561 "
		+ "NE580 NE590 NE603 NE661 NE671 NE6801 NE6901 NE703 NE751 NE761 NE771 NE781 NE7901 NE851 NE861 NE871 NE881 NE891 "
		+ "NE961 NE971 NE981 NE991 NF000 NF010 NF020 NF100 NF110 NF120 NF130 NF200 NF210 NF220 NF230 NF300 NF310 NF320 "
		+ "NF330 NF400 NF410 NF420 NF430 NF500 NF510 NF520 NF530 NF550 NF600 NF610 NF620 NF630 NF7001 NF710 NF720 NF730 "
		+ "NF740 NF8001 NF810 NF820 NF830 NF840 NF9001 NF9101 NF920 NF930 NF940 OB193 OB273 OB283 OB293 OB363 OB373 OB383 "
		+ "OB393 OB463 OB473 OB483 OB493 OB563 OB573 OB583 OB593 OB663 OB673 OB683 OB693 OB763 OB773 OB783 OB793 OB863 "
		+ "OB873 OB883 OB893 OC003 OC013 OC023 OC033 OC043 OC053 OC063 OC073 OC083 OC093 OC103 OC113 OC123 OC133 OC143 "
		+ "OC153 OC163 OC173 OC183 OC193 OC203 OC213 OC223 OC233 OC243 OC253 OC263 OC273 OC283 OC293 OC303 OC313 OC323 "
		+ "OC333 OC343 OC353 OC363 OC373 OC383 OC393 OC403 OC413 OC423 OC433 OC443 OC453 OC463 OC473 OC483 OC493 OC503 "
		+ "OC513 OC523 OC533 OC543 OC553 OC563 OC573 OC583 OC593 OC603 OC613 OC623 OC633 OC643 OC653 OC663 OC673 OC683 "
		+ "OC693 OC703 OC713 OC723 OC733 OC743 OC753 OC763 OC773 OC783 OC793 OC803 OC813 OC823 OC833 OC843 OC853 OC863 "
		+ "OC873 OC883 OC893 OC903 OC913 OC923 OC933 OC943 OC953 OC963 OC973 OC983 OC993 OD003 OD013 OD023 OD033 OD043 "
		+ "OD053 OD063 OD103 OD113 OD123 OD133 OD143 OD153 OD163 OD203 OD213 OD223 OD233 OD243 OD253 OD263 OD303 OD313 "
		+ "OD323 OD333 OD343 OD353 OD363 OD403 OD413 OD423 OD433 OD443 OD453 OD503 OD513 OD523 OD533 OD543 OD553 OD603 "
		+ "OD613 OD623 OD633 OD643 OD703 OD713 OD723 OD733 OD803 OD813 OD823 OD833 OD903 OD913 OD923 OD933 OE061 OE071 "
		+ "OE081 OE091 OE151 OE161 OE171 OE181 OE191 OE251 OE261 OE271 OE281 OE291 OE351 OE361 OE371 OE3801 OE3901 OE451 "
		+ "OE461 OE471 OE4801 OE490 OE551 OE561 OE571 OE5801 OE5901 OE651 OE661 OE671 OE6801 OE690 OE751 OE761 OE7701 "
		+ "OE7801 OE790 OE851 OE861 OE871 OE8801 OE8901 OE961 OE971 OE9801 OE9901 OF001 OF0101 OF020 OF030 OF040 OF1001 "
		+ "OF1101 OF120 OF130 OF140 OF2001 OF210 OF220 OF230 OF3001 OF310 OF320 OF330 OF400 OF410 OF420 OF500 OF510 OF520 "
		+ "OF600 OF610 OF700 OF710 OF800 OF810 OF900 OF910 PC093 PD003 PD013 PD023 PD033 PD113 PD123 PD133 PE061 PE071 "
		+ "PE081 PE0901 PE171 PE181 PE191 PF201 ";
		/** a sheet's size, m, and its cells across and up */
		private static final int	SHEET_X		= 400, SHEET_Y = 300, CELLS_X = 800, CELLS_Y = 600;
		/** the grid's cell size, m */
		private static final double	CELL		= 0.5;
		/** Japan Plane Rectangular CS VIII (GRS80, origin 36 N 138.5 E, scale 0.9999); JGD2011 and WGS84 are within centimetres here */
		private final Projections.Projection	projection	= Projections.tm(36, 138.5, 0.9999, 0, 0);
		/** BLOCKS read: the surveys of each 1:5000 sheet, newest first */
		private java.util.Map<String, int[]>	blocks;
		/** the sheets' heights read this session, by code; NO_SHEET for one no survey has */
		private final java.util.Map<String, java.lang.ref.SoftReference<float[]>>	sheets	= new java.util.HashMap<String, java.lang.ref.SoftReference<float[]>>();
		private final float[]		NO_SHEET	= new float[0];
		/** where downloaded sheets are kept: each as downloaded, and an empty .none file for one a survey hasn't */
		private final java.io.File	keptFolder	= new java.io.File(new java.io.File(System.getProperty("user.home"), ".trackeditor"), "virtual-shizuoka");

		private synchronized java.util.Map<String, int[]> blocks()
		{
			if (blocks == null)
			{
				blocks = new java.util.HashMap<String, int[]>();
				for (String b : BLOCKS.trim().split(" +"))
				{
					int[] s = new int[b.length() - 4];
					for (int k = 0; k < s.length; k++)
						s[k] = b.charAt(b.length() - 1 - k) - '0';
					blocks.put(b.substring(0, 4), s);
				}
			}
			return blocks;
		}

		/**
		 * @return the 1:500 sheet's code at (x, y) on the plane (ME3916, without the
		 *         zone) and its south west corner; null outside the 1:50000 sheets
		 */
		private Object[] sheet(double x, double y)
		{
			int row = (int) Math.floor((300000 - y) / 30000), col = (int) Math.floor((x + 160000) / 40000);
			if (row < 0 || row >= 20 || col < 0 || col >= 8)
				return null;
			double top = 300000 - row * 30000.0, left = -160000 + col * 40000.0;
			int r2 = (int) Math.floor((top - y) / 3000), c2 = (int) Math.floor((x - left) / 4000);
			top -= r2 * 3000;
			left += c2 * 4000;
			int r3 = (int) Math.floor((top - y) / SHEET_Y), c3 = (int) Math.floor((x - left) / SHEET_X);
			String code = "" + (char) ('A' + row) + (char) ('A' + col) + r2 + c2 + r3 + c3;
			return new Object[] { code, left + c3 * SHEET_X, top - (r3 + 1) * SHEET_Y };
		}

		@Override
		public boolean covers(double lat, double lon)
		{
			if (lat < 34.4 || lat > 35.8 || lon < 137.3 || lon > 139.3)
				return false;
			double[] xy = projection.project(lat, lon);
			Object[] s = sheet(xy[0], xy[1]);
			return s != null && blocks().containsKey(((String) s[0]).substring(0, 4));
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			for (int i = 0; i < lat.length; i++)
			{
				if (valid(lat[i], lon[i]) && covers(lat[i], lon[i]))
				{
					double[] xy = projection.project(lat[i], lon[i]);
					// between the four nearest cells' middles
					double gx = (xy[0] - CELL / 2) / CELL, gy = (xy[1] - CELL / 2) / CELL;
					long i0 = (long) Math.floor(gx), j0 = (long) Math.floor(gy);
					double fx = gx - i0, fy = gy - j0;
					double a = cell(i0, j0), b = cell(i0 + 1, j0), c = cell(i0, j0 + 1), d = cell(i0 + 1, j0 + 1);
					z[i] = (a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy;
				}
				if (progress != null && (i % 50 == 49 || i == lat.length - 1) && !progress.done(i + 1, lat.length))
					throw new Web.Cancelled();
			}
			fillIn(z, lat, lon, progress, JAPAN);
			return z;
		}

		/** @return the height of the grid's cell i across, j up (its middle at 0.5 i + 0.25, 0.5 j + 0.25), NaN for none */
		private double cell(long i, long j) throws IOException
		{
			double x = i * CELL + CELL / 2, y = j * CELL + CELL / 2;
			Object[] s = sheet(x, y);
			if (s == null)
				return Double.NaN;
			float[] h = heights((String) s[0], (Double) s[1], (Double) s[2]);
			if (h.length == 0)
				return Double.NaN;
			int col = (int) Math.floor((x - (Double) s[1]) / CELL), row = (int) Math.floor((y - (Double) s[2]) / CELL);
			return col < 0 || col >= CELLS_X || row < 0 || row >= CELLS_Y ? Double.NaN : h[row * CELLS_X + col];
		}

		/** @return a sheet's heights, row by row from the south (NaN for none), from every survey that has it; NO_SHEET for none */
		private synchronized float[] heights(String code, double x0, double y0) throws IOException
		{
			java.lang.ref.SoftReference<float[]> held = sheets.get(code);
			float[] h = held == null ? null : held.get();
			if (h != null)
				return h;
			int[] surveys = blocks().get(code.substring(0, 4));
			h = new float[CELLS_X * CELLS_Y];
			Arrays.fill(h, Float.NaN);
			boolean any = false;
			for (int k = 0; surveys != null && k < surveys.length; k++)
			{
				byte[] text = sheetText(SURVEYS[surveys[k]], code);
				if (text != null)
					any |= readSheet(text, x0, y0, h);
			}
			if (!any)
				h = NO_SHEET;
			sheets.put(code, new java.lang.ref.SoftReference<float[]>(h));
			return h;
		}

		/** @return the text of a survey's sheet: kept, else downloaded and kept; null when the survey hasn't it */
		private byte[] sheetText(String survey, String code) throws IOException
		{
			String name = survey.replace('/', '-') + "-08" + code;
			java.io.File file = new java.io.File(keptFolder, name + ".zip"), none = new java.io.File(keptFolder, name + ".none");
			if (none.isFile())
				return null;
			if (file.isFile())
				try
				{
					return textIn(java.nio.file.Files.readAllBytes(file.toPath()));
				}
				catch (IOException | RuntimeException damaged)
				{
					file.delete();
				}
			pause(100);
			byte[] zip;
			try
			{
				zip = Web.get(virtualShizuoka + "/" + survey + "/LP/Grid/08/" + code.substring(0, 2) + "/" + code.substring(2, 4) + "/08" + code + ".zip");
			}
			catch (IOException e)
			{
				int status = Web.statusCode(e);
				// (the bucket says 403 for a file it hasn't)
				if (status == 404 || status == 403)
				{
					keep(none, new byte[0]);
					return null;
				}
				throw new IOException("VIRTUAL SHIZUOKA: " + e.getMessage(), e);
			}
			byte[] text = textIn(zip);
			keep(file, zip);
			return text;
		}

		/** @return the text file in a sheet's zip */
		private byte[] textIn(byte[] zip) throws IOException
		{
			try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip)))
			{
				for (java.util.zip.ZipEntry e; (e = in.getNextEntry()) != null;)
					if (e.getName().toLowerCase(Locale.ROOT).endsWith(".txt"))
					{
						java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(e.getSize() > 0 ? (int) e.getSize() : 1 << 20);
						byte[] buffer = new byte[1 << 16];
						for (int r; (r = in.read(buffer)) > 0;)
							out.write(buffer, 0, r);
						return out.toByteArray();
					}
			}
			throw new IOException("VIRTUAL SHIZUOKA: the sheet has no grid");
		}

		/** keeps a download; not kept when it can't be written: downloaded again next time */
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

		/** Puts a sheet's heights in its cells that have none yet; @return whether it had any */
		private boolean readSheet(byte[] text, double x0, double y0, float[] h)
		{
			int[] at = { 0 };
			boolean any = false;
			while (true)
			{
				double x = number(text, at), y = number(text, at), z = number(text, at);
				if (Double.isNaN(z))
					return any;
				int col = (int) Math.floor((x - x0) / CELL), row = (int) Math.floor((y - y0) / CELL);
				if (col >= 0 && col < CELLS_X && row >= 0 && row < CELLS_Y && z > -1000 && z < 10000 && Float.isNaN(h[row * CELLS_X + col]))
				{
					h[row * CELLS_X + col] = (float) z;
					any = true;
				}
			}
		}
	};

	/** @return the next number in text from at[0] (moved past it): digits, a point and more, maybe a sign first; NaN at the end */
	static double number(byte[] text, int[] at)
	{
		int i = at[0], n = text.length;
		while (i < n && (text[i] == ' ' || text[i] == '\t' || text[i] == '\r' || text[i] == '\n' || text[i] == ','))
			i++;
		if (i >= n)
		{
			at[0] = i;
			return Double.NaN;
		}
		boolean negative = text[i] == '-';
		if (negative || text[i] == '+')
			i++;
		double v = 0, scale = 1;
		boolean digits = false;
		for (; i < n && text[i] >= '0' && text[i] <= '9'; i++, digits = true)
			v = v * 10 + (text[i] - '0');
		if (i < n && text[i] == '.')
			for (i++; i < n && text[i] >= '0' && text[i] <= '9'; i++, digits = true)
				v += (text[i] - '0') * (scale /= 10);
		// (anything else: skipped to the next space)
		for (; i < n && text[i] != ' ' && text[i] != '\t' && text[i] != '\r' && text[i] != '\n' && text[i] != ','; i++)
			digits = false;
		at[0] = i;
		return digits ? (negative ? -v : v) : number(text, at);
	}

	/**
	 * @return a GSI elevation PNG tile's heights, row by row from the north: each
	 *         pixel's red, green and blue make a 24-bit number x (red the highest), the
	 *         height 0.01 x m, negative from 2^23 up (x - 2^24); 2^23 itself (128, 0,
	 *         0) none (NaN)
	 */
	static float[] parsePngTile(byte[] png) throws IOException
	{
		java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
		if (image == null || image.getWidth() < 256 || image.getHeight() < 256)
			throw new IOException("GSI elevation tile: not a 256 by 256 PNG");
		float[] heights = new float[256 * 256];
		for (int r = 0; r < 256; r++)
			for (int c = 0; c < 256; c++)
			{
				int x = image.getRGB(c, r) & 0xFFFFFF;
				if (x == 1 << 23)
				{
					heights[r * 256 + c] = Float.NaN;
					continue;
				}
				if (x > 1 << 23)
					x -= 1 << 24;
				heights[r * 256 + c] = (float) (x * 0.01);
			}
		return heights;
	}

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

	public static final ElevationSource			NZ_DEM		= new OpenTopoData("nz-dem", "NZ DEM, 8 m (New Zealand)",
		"LINZ NZ 8m DEM (CC BY 4.0) via Open Topo Data", "nzdem8m", 8, 4)
	{
		@Override
		public boolean covers(double lat, double lon)
		{
			return lat >= -48 && lat <= -34 && lon >= 166 && lon <= 179;
		}
	};

	/** Baden-Wuerttemberg's Open GeoData portal's terrain model downloads (BW_DGM1): its 2 km zips */
	public static String	bwOpenGeoData	= "https://opengeodata.lgl-bw.de/data/dgm";

	/**
	 * Baden-Wuerttemberg's DGM1 bare-earth terrain model, 1 m, its heights to the
	 * centimeter, from the LGL's Open GeoData portal (bwOpenGeoData): 2 km zips in
	 * ETRS89 / UTM zone 32N (EPSG:25832), each with four 1 km squares as XYZ text, a
	 * height for each meter's middle. Only the squares wanted are read out of a zip,
	 * parts of it at a time (its directory, then the square's file), else the zip is
	 * downloaded whole (a server that doesn't send parts of files). What's read is
	 * kept between sessions (bwKept), as the zip has it, and not asked for again; a zip
	 * downloaded by hand from the portal can be put there too. The LGL's INSPIRE
	 * coverage service sends the same model rounded to whole meters: steps of a meter
	 * along a flat track, each a crest or a dip.
	 */
	public static final ElevationSource			BW_DGM1		= new ElevationSource("bw-dgm1", "Baden-Wuerttemberg DGM1, 1 m",
		"Digitales Gelaendemodell DGM1 (LGL Baden-Wuerttemberg, dl-de/by-2-0) via LGL Open GeoData", 1, 2)
	{
		/** a square's side, m: a zip's files are 1 km squares of the Grid, the zips 2 km */
		private static final int					SQUARE		= 1000;
		/** the time between requests to the portal, ms */
		private static final int					PAUSE		= 250;
		/** how long a square read is kept, ms (the model is remade every few years) */
		private static final long					KEEP		= 365L * 24 * 60 * 60 * 1000;
		/** how much of a zip's end its directory is read from, bytes (four squares' files and a few more) */
		private static final int					TAIL		= 65536;
		private final Projections.Projection		projection	= Projections.utm(32, false);
		/** the squares read this session (a float a meter, NaN for none), by key; let go when memory's short */
		private final java.util.Map<Long, java.lang.ref.SoftReference<float[]>>	held	= new java.util.HashMap<Long, java.lang.ref.SoftReference<float[]>>();
		/** the squares the portal hasn't (outside the state, say), by key, this session */
		private final java.util.Set<Long>			none		= new java.util.HashSet<Long>();
		/** the zips' directories read this session: each file's name, then its place, compressed and full sizes */
		private final java.util.Map<String, List<Object[]>>	directories	= new java.util.HashMap<String, List<Object[]>>();
		/** whether the portal turned down a request for part of a zip this session (sent it whole): the zips are downloaded whole */
		private boolean								wholeZips;

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, BADEN_WUERTTEMBERG);
		}

		/** The heights at the points, from the 1 km squares they're in (and those beside them for a point within half a meter of one). */
		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			double[][] xy = new double[lat.length][];
			java.util.Set<Long> keys = new java.util.HashSet<Long>();
			List<long[]> squares = new ArrayList<long[]>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
					continue;
				xy[i] = projection.project(lat[i], lon[i]);
				for (double dx = -0.5; dx <= 0.5; dx++)
					for (double dy = -0.5; dy <= 0.5; dy++)
					{
						long sx = (long) Math.floor((xy[i][0] + dx) / SQUARE), sy = (long) Math.floor((xy[i][1] + dy) / SQUARE);
						if (keys.add(key(sx, sy)))
							squares.add(new long[] { sx, sy });
					}
			}
			if (squares.isEmpty())
				return z;
			java.util.Map<Long, float[]> read = squares(squares, progress);
			java.util.Map<Long, Integer> years = years(squares, read);
			for (int i = 0; i < lat.length; i++)
				if (xy[i] != null)
				{
					z[i] = heightAt(read, xy[i][0], xy[i][1]);
					String survey = surveyAt(years, xy[i]);
					if (survey != null)
						surveyed(i, survey);
				}
			return z;
		}

		/** @return the years the files of the squares read are of, by key (0 for not known) */
		private java.util.Map<Long, Integer> years(List<long[]> squares, java.util.Map<Long, float[]> read) throws IOException
		{
			java.util.Map<Long, Integer> years = new java.util.HashMap<Long, Integer>();
			for (long[] s : squares)
				if (read.containsKey(key(s[0], s[1])))
					years.put(key(s[0], s[1]), year(s[0], s[1]));
			return years;
		}

		/** @return what's said of the survey at a point of the Grid, null for not known */
		private String surveyAt(java.util.Map<Long, Integer> years, double[] p)
		{
			Integer year = years.get(key((long) Math.floor(p[0] / SQUARE), (long) Math.floor(p[1] / SQUARE)));
			return year == null || year <= 0 ? null : name + ": its files of " + year;
		}

		@Override
		public boolean sendsAreas()
		{
			return true;
		}

		/** The heights over the box: the 1 km squares its outline on the Grid (points along its sides) takes in, a meter more all round. */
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
					double[] p = projection.project(ll[0], ll[1]);
					minX = Math.min(minX, p[0]);
					minY = Math.min(minY, p[1]);
					maxX = Math.max(maxX, p[0]);
					maxY = Math.max(maxY, p[1]);
				}
			}
			List<long[]> squares = new ArrayList<long[]>();
			for (long sx = (long) Math.floor((minX - 1) / SQUARE); sx <= (long) Math.floor((maxX + 1) / SQUARE); sx++)
				for (long sy = (long) Math.floor((minY - 1) / SQUARE); sy <= (long) Math.floor((maxY + 1) / SQUARE); sy++)
					squares.add(new long[] { sx, sy });
			final java.util.Map<Long, float[]> read = squares(squares, progress);
			if (read.isEmpty())
				throw new IOException("Baden-Wuerttemberg DGM1: no heights here");
			final java.util.Map<Long, Integer> years = years(squares, read);
			return new Area()
			{
				@Override
				public double at(double lat, double lon)
				{
					double[] p = projection.project(lat, lon);
					return heightAt(read, p[0], p[1]);
				}

				@Override
				public String survey(double lat, double lon)
				{
					return surveyAt(years, projection.project(lat, lon));
				}
			};
		}

		/** @return the height at a point of the Grid (m east and north): between the four nearest meters' middles; NaN where they've none */
		private double heightAt(java.util.Map<Long, float[]> read, double x, double y)
		{
			double fx = x - 0.5, fy = y - 0.5;
			long i0 = (long) Math.floor(fx), j0 = (long) Math.floor(fy);
			double tx = fx - i0, ty = fy - j0, sum = 0, weights = 0;
			for (int dj = 0; dj <= 1; dj++)
				for (int di = 0; di <= 1; di++)
				{
					long i = i0 + di, j = j0 + dj, sx = Math.floorDiv(i, SQUARE), sy = Math.floorDiv(j, SQUARE);
					float[] square = read.get(key(sx, sy));
					if (square == null)
						continue;
					float v = square[(int) ((j - sy * SQUARE) * SQUARE + (i - sx * SQUARE))];
					if (Float.isNaN(v))
						continue;
					double w = (di == 0 ? 1 - tx : tx) * (dj == 0 ? 1 - ty : ty);
					sum += w * v;
					weights += w;
				}
			// no data around, or only a little: none
			return weights > 0.5 ? sum / weights : Double.NaN;
		}

		private long key(long sx, long sy)
		{
			return (sx << 32) ^ (sy & 0xffffffffL);
		}

		/**
		 * @return the squares (their numbers east and north, km) that can be had, by
		 *         key: one the portal hasn't left out; fails only when none can be had
		 *         and one failed
		 */
		private java.util.Map<Long, float[]> squares(List<long[]> squares, EdgeHeights.Progress progress) throws IOException
		{
			java.util.Map<Long, float[]> read = new java.util.HashMap<Long, float[]>();
			IOException last = null;
			int done = 0;
			for (long[] s : squares)
			{
				try
				{
					float[] square = square(s[0], s[1]);
					if (square != null)
						read.put(key(s[0], s[1]), square);
				}
				catch (IOException e)
				{
					if (Web.isCancelled(e))
						throw e;
					last = e;
					doneWithout("Part of " + name, e, "the heights there are from other sources, or missing");
				}
				done++;
				Web.check(progress == null || progress.done(done, squares.size()));
			}
			if (read.isEmpty() && last != null)
				throw new IOException("Baden-Wuerttemberg DGM1: " + Web.describeError(last), last);
			return read;
		}

		/**
		 * @return the 1 km square sx, sy (km east and north on the Grid): a height for
		 *         each meter, by row from the south, NaN where it has none; read this
		 *         session, else kept, else downloaded (and kept); null when the portal
		 *         hasn't it
		 */
		private synchronized float[] square(long sx, long sy) throws IOException
		{
			long key = key(sx, sy);
			if (none.contains(key))
				return null;
			java.lang.ref.SoftReference<float[]> ref = held.get(key);
			float[] square = ref == null ? null : ref.get();
			if (square != null)
				return square;
			java.io.InputStream had = kept(sx, sy);
			if (had != null)
				try (java.io.InputStream in = had)
				{
					square = parseXyz(in, sx * SQUARE, sy * SQUARE, SQUARE);
				}
				catch (IOException spoiled)
				{
					// (its own file cut short or damaged: a whole zip that is, kept has dealt with)
					square = null;
				}
			if (square == null)
			{
				if (had != null)
					keptFile(sx, sy).delete();
				java.io.InputStream xyz = download(sx, sy);
				if (xyz == null)
				{
					none.add(key);
					return null;
				}
				try (java.io.InputStream in = xyz)
				{
					square = parseXyz(in, sx * SQUARE, sy * SQUARE, SQUARE);
				}
			}
			held.put(key, new java.lang.ref.SoftReference<float[]>(square));
			return square;
		}

		/** @return the name of the zip square sx, sy is in on the portal: dgm1_32_467_5462_2_bw.zip (its south west corner: an odd km east, an even km north) */
		private String zipName(long sx, long sy)
		{
			return "dgm1_32_" + (2 * Math.floorDiv(sx - 1, 2) + 1) + "_" + 2 * Math.floorDiv(sy, 2) + "_2_bw.zip";
		}

		/** whether the portal didn't say a kept square's year this session: not asked again */
		private boolean								noYears;

		/**
		 * @return the year in the name of square sx, sy's file in its zip, as kept
		 *         beside the square; a square kept from before that was has it looked up in
		 *         the zip's directory; 0 when it can't be had
		 */
		private synchronized int year(long sx, long sy) throws IOException
		{
			java.io.File file = new java.io.File(bwKept(), keptFile(sx, sy).getName() + ".year");
			if (file.isFile())
				try
				{
					return Integer.parseInt(new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.US_ASCII).trim());
				}
				catch (IOException | NumberFormatException spoiled)
				{
					file.delete();
				}
			if (noYears || wholeZips)
				return 0;
			try
			{
				String zip = zipName(sx, sy);
				List<Object[]> files = directories.get(zip);
				if (files == null)
				{
					pause(PAUSE);
					directories.put(zip, files = zipDirectory(Web.getTail(bwOpenGeoData + "/" + zip, TAIL)));
				}
				for (Object[] f : files)
				{
					java.util.regex.Matcher m = java.util.regex.Pattern.compile("_((?:19|20)\\d\\d)\\.xyz$").matcher(((String) f[0]).toLowerCase(Locale.ROOT));
					if (isSquare((String) f[0], sx, sy) && m.find())
					{
						keep(file, m.group(1).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
						return Integer.parseInt(m.group(1));
					}
				}
			}
			catch (IOException e)
			{
				if (Web.isCancelled(e))
					throw e;
				// (the heights are here: only their year isn't)
				noYears = true;
			}
			return 0;
		}

		/** @return whether a zip's file is square sx, sy's heights (dgm1_32_468_5463_1_bw_2022.xyz, its year the survey's) */
		private boolean isSquare(String name, long sx, long sy)
		{
			String file = name.substring(name.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
			return file.startsWith("dgm1_32_" + sx + "_" + sy + "_1_") && file.endsWith(".xyz");
		}

		/** @return square sx, sy's heights (XYZ text) as kept: its file out of a zip, or a whole zip it's in; null when it isn't (or is spoiled: then it's deleted) */
		private java.io.InputStream kept(long sx, long sy)
		{
			java.io.File file = keptFile(sx, sy);
			if (file.isFile() && System.currentTimeMillis() - file.lastModified() < KEEP)
				try
				{
					return new java.util.zip.InflaterInputStream(new java.io.BufferedInputStream(new java.io.FileInputStream(file), 1 << 16),
						new java.util.zip.Inflater(true), 1 << 16);
				}
				catch (IOException e)
				{
					file.delete();
				}
			java.io.File zip = new java.io.File(bwKept(), zipName(sx, sy));
			if (zip.isFile())
				try
				{
					byte[] xyz = fromZip(java.nio.file.Files.readAllBytes(zip.toPath()), sx, sy);
					if (xyz != null)
						return new java.io.ByteArrayInputStream(xyz);
				}
				catch (IOException | RuntimeException spoiled)
				{
					zip.delete();
				}
			return null;
		}

		/** @return the file square sx, sy is kept in: its file out of the zip, as compressed there (deflate) */
		private java.io.File keptFile(long sx, long sy)
		{
			return new java.io.File(bwKept(), "dgm1_32_" + sx + "_" + sy + "_1_bw.xyz.deflate");
		}

		/**
		 * @return square sx, sy's heights (XYZ text), downloaded: its file out of its
		 *         zip (the zip's directory, then the file: parts of the zip), kept; the
		 *         whole zip (kept) from a server that doesn't send parts of files; null
		 *         when the portal hasn't the zip or the zip hasn't the square
		 */
		private java.io.InputStream download(long sx, long sy) throws IOException
		{
			String name = zipName(sx, sy), url = bwOpenGeoData + "/" + name;
			if (!wholeZips)
			{
				try
				{
					List<Object[]> files = directories.get(name);
					if (files == null)
					{
						pause(PAUSE);
						directories.put(name, files = zipDirectory(Web.getTail(url, TAIL)));
					}
					for (Object[] f : files)
						if (isSquare((String) f[0], sx, sy))
						{
							long at = (Long) f[1], compressed = (Long) f[2];
							// its local header, the file and a little more (its extra field may be longer here)
							pause(PAUSE);
							byte[] part = Web.getRange(url, at, at + 30 + ((String) f[0]).length() + 1024 + compressed - 1);
							java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(part).order(java.nio.ByteOrder.LITTLE_ENDIAN);
							if (part.length < 30 || b.getInt(0) != 0x04034b50)
								throw new IOException("Baden-Wuerttemberg DGM1: " + name + " isn't a zip as its directory has it");
							int method = b.getShort(8) & 0xffff, start = 30 + (b.getShort(26) & 0xffff) + (b.getShort(28) & 0xffff);
							if (start + compressed > part.length)
								part = Web.getRange(url, at, at + start + compressed - 1);
							if (start + compressed > part.length)
								throw new IOException("Baden-Wuerttemberg DGM1: " + f[0] + " in " + name + " came short");
							byte[] data = Arrays.copyOfRange(part, start, (int) (start + compressed));
							// stored as it is (not kept: what's kept is as compressed)
							if (method == 0)
								return new java.io.ByteArrayInputStream(data);
							if (method != 8)
								throw new IOException("Baden-Wuerttemberg DGM1: " + f[0] + " in " + name + " is compressed in a way that can't be read (" + method + ")");
							keep(keptFile(sx, sy), data);
							return new java.util.zip.InflaterInputStream(new java.io.ByteArrayInputStream(data), new java.util.zip.Inflater(true), 1 << 16);
						}
					return null;
				}
				catch (IOException e)
				{
					if (Web.statusCode(e) == 404)
						return null;
					// (a server that doesn't send parts of files answers 200: the whole zip)
					if (Web.isCancelled(e) || Web.statusCode(e) != 200)
						throw e;
					wholeZips = true;
				}
			}
			// a server that doesn't send parts of files: the zip whole
			pause(PAUSE);
			byte[] zip;
			try
			{
				zip = Web.get(url);
			}
			catch (IOException e)
			{
				if (Web.statusCode(e) == 404)
					return null;
				throw e;
			}
			byte[] xyz = fromZip(zip, sx, sy);
			keep(new java.io.File(bwKept(), name), zip);
			return xyz == null ? null : new java.io.ByteArrayInputStream(xyz);
		}

		/** @return square sx, sy's heights (XYZ text) out of a whole zip, or null when it hasn't them */
		private byte[] fromZip(byte[] zip, long sx, long sy) throws IOException
		{
			try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip)))
			{
				for (java.util.zip.ZipEntry e; (e = in.getNextEntry()) != null;)
					if (isSquare(e.getName(), sx, sy))
					{
						java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(e.getSize() > 0 ? (int) e.getSize() : 1 << 20);
						byte[] buffer = new byte[1 << 16];
						for (int r; (r = in.read(buffer)) > 0;)
							out.write(buffer, 0, r);
						return out.toByteArray();
					}
			}
			return null;
		}

		/** keeps what's downloaded; not kept when it can't be written: downloaded again next time */
		private void keep(java.io.File file, byte[] bytes)
		{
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
		}
	};

	/** @return where BW_DGM1 keeps what it's read between sessions */
	static java.io.File bwKept()
	{
		return new java.io.File(new java.io.File(System.getProperty("user.home"), ".trackeditor"), "bw-dgm1");
	}

	/**
	 * @return a zip's directory, from its end (its last bytes, which take in the
	 *         directory and the record after it): each file's name, then where its
	 *         local header is, and how long it is compressed and whole (Longs)
	 * @throws IOException when it isn't a zip's end, or the directory isn't all in it
	 */
	static List<Object[]> zipDirectory(byte[] tail) throws IOException
	{
		java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(tail).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		int end = -1;
		for (int i = tail.length - 22; i >= 0 && end < 0; i--)
			if (b.getInt(i) == 0x06054b50)
				end = i;
		if (end < 0)
			throw new IOException("not a zip: no end of its directory");
		int count = b.getShort(end + 10) & 0xffff;
		long size = b.getInt(end + 12) & 0xffffffffL, offset = b.getInt(end + 16) & 0xffffffffL;
		// the directory ends where its end record starts: where that is in the zip says where the tail starts
		long tailStart = offset + size - end;
		int p = (int) (offset - tailStart);
		if (p < 0)
			throw new IOException("the zip's directory isn't all in its last " + tail.length + " bytes");
		List<Object[]> files = new ArrayList<Object[]>();
		for (int k = 0; k < count; k++)
		{
			if (p + 46 > tail.length || b.getInt(p) != 0x02014b50)
				throw new IOException("the zip's directory is spoiled");
			long compressed = b.getInt(p + 20) & 0xffffffffL, whole = b.getInt(p + 24) & 0xffffffffL;
			int nameLength = b.getShort(p + 28) & 0xffff, extra = b.getShort(p + 30) & 0xffff, comment = b.getShort(p + 32) & 0xffff;
			long local = b.getInt(p + 42) & 0xffffffffL;
			String name = new String(tail, p + 46, nameLength, java.nio.charset.StandardCharsets.UTF_8);
			files.add(new Object[] { name, local, compressed, whole });
			p += 46 + nameLength + extra + comment;
		}
		return files;
	}

	/** powers of ten, for a number's decimals (parseXyz) */
	private static final double[]	TENS	= { 1, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9, 1e10, 1e11, 1e12, 1e13, 1e14, 1e15, 1e16, 1e17, 1e18 };

	/**
	 * @return heights as XYZ text has them (a line a point: east, north and height,
	 *         m, apart by spaces, tabs, commas or semicolons; a line that isn't is
	 *         passed over), the points in the square size m across from (x0, y0) put
	 *         each in its meter: a float a meter, by row from the south; NaN for none
	 *         (a meter the text leaves out, or gives 0 or less than -1000: no data)
	 */
	static float[] parseXyz(java.io.InputStream in, long x0, long y0, int size) throws IOException
	{
		float[] values = new float[size * size];
		Arrays.fill(values, Float.NaN);
		byte[] buffer = new byte[1 << 16];
		double[] point = new double[3];
		int fields = 0;
		boolean spoiled = false;
		// the number being read: its digits, how many of them after its point (-1: no point yet), its sign
		long digits = 0;
		int decimals = -1, count = 0;
		boolean negative = false, reading = false;
		int length = in.read(buffer), at = 0;
		while (true)
		{
			int c;
			if (at < length)
				c = buffer[at++] & 0xff;
			else if (length < 0)
				c = -1;
			else
			{
				length = in.read(buffer);
				at = 0;
				continue;
			}
			if (c >= '0' && c <= '9')
			{
				digits = digits * 10 + (c - '0');
				if (decimals >= 0)
					decimals++;
				spoiled |= ++count > 18;
				reading = true;
				continue;
			}
			if (c == '.' && decimals < 0)
			{
				decimals = 0;
				reading = true;
				continue;
			}
			if ((c == '-' || c == '+') && !reading)
			{
				negative = c == '-';
				reading = true;
				continue;
			}
			// a number's end: the next field
			if (reading)
			{
				if (fields < 3)
					point[fields] = (negative ? -digits : digits) / TENS[Math.max(0, Math.min(18, decimals))];
				spoiled |= count == 0;
				fields++;
				digits = 0;
				decimals = -1;
				count = 0;
				negative = false;
				reading = false;
			}
			if (c == '\n' || c == '\r' || c < 0)
			{
				if (fields >= 3 && !spoiled && point[2] > -1000 && point[2] != 0)
				{
					long i = (long) Math.floor(point[0]) - x0, j = (long) Math.floor(point[1]) - y0;
					if (i >= 0 && i < size && j >= 0 && j < size)
						values[(int) (j * size + i)] = (float) point[2];
				}
				fields = 0;
				spoiled = false;
				if (c < 0)
					break;
			}
			else if (c != ' ' && c != '\t' && c != ',' && c != ';')
				spoiled = true;
		}
		return values;
	}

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
	public static final ElevationSource			BELGIUM		= new ElevationSource("flanders-wallonia", "Flanders DHMV II 1 m, Wallonia LIDAR 0.5 m (Belgium)",
		"Digitaal Hoogtemodel Vlaanderen II DTM (Digitaal Vlaanderen) via its WCS; Relief de la Wallonie MNT 2021-2022 (Service public de Wallonie) via its map service",
		0.5, 2)
	{
		/** a piece of Flanders' model asked for, degrees: about 450 m by 420 m */
		private static final double	TILE_LAT	= 0.004, TILE_LON = 0.006;
		/** how much more is asked for all round a piece, degrees: 2 or 3 m, so the blend at its edge has its neighbors */
		private static final double	MORE		= 0.00003;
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
				Web.check(progress == null || progress.done(asked, lat.length));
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
			Web.check(progress == null || progress.done(done, lat.length));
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
						throw new Web.Cancelled(e);
					}
					Web.check(progress == null || progress.done(++done, lat.length));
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
			return orOld(new java.io.File(kept, "flanders-" + i + "-" + j + ".tif"),
				() -> flandersPiece(i, j, new java.io.File(kept, "flanders-" + i + "-" + j + MARGIN + ".tif")));
		}

		private GeoTiff flandersPiece(long i, long j, java.io.File file) throws IOException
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
			byte[] tif = flanders(j * TILE_LAT - MORE, i * TILE_LON - MORE, (j + 1) * TILE_LAT + MORE, (i + 1) * TILE_LON + MORE);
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
			// (an answer with no list of results doesn't say there's none: not to be kept as that)
			if (!(answer instanceof java.util.Map) || !(((java.util.Map<?, ?>) answer).get("results") instanceof List))
				throw new IOException("Wallonia MNT: an answer without results");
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
	 * kept between sessions (pieces with no data too), and not asked for again. A
	 * survey's service answers 404 for a piece that's wholly off its rectangle (on
	 * its own grid, UTM 32N), where it has nothing: the next survey's taken, once the
	 * service itself is seen to be there, and that answer's kept too.
	 */
	public static final ElevationSource			EMILIA_ROMAGNA	= new ElevationSource("emilia-romagna-dtm", "Emilia-Romagna LIDAR DTM, 0.5 m (Italy)",
		"DTM 0,5x0,5m RER 2022, 2023-24 and 2025-26 (Regione Emilia-Romagna, CC BY 4.0) via its WCS; elsewhere EU-DEM", 0.5, 2)
	{
		/** a piece asked for, degrees: about 320 m by 330 m */
		private static final double	TILE_LAT	= 0.003, TILE_LON = 0.004;
		/** its pixels, m */
		private static final double	PIXEL		= 0.5;
		/** where downloads are kept between sessions: the pieces as downloaded (GeoTIFFs), by survey and place */
		private final java.io.File	kept		= new java.io.File(new java.io.File(System.getProperty("user.home"), ".trackeditor"), "emilia-romagna");
		/** the services seen to be there this session (their addresses): a 404 from one is a piece off its survey */
		private final java.util.Set<String>	there	= java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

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
					if (tiff == null)
						continue;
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
				Web.check(progress == null || progress.done(asked, lat.length));
			}

			// where no survey reaches: EU-DEM's
			fillIn(z, lat, lon, progress, EU_DEM);
			return z;
		}

		/**
		 * @return a survey's piece i across and j up (TILE_LON by TILE_LAT), as kept, else
		 *         downloaded and kept; null where the survey has nothing (its service's 404
		 *         for a piece off its rectangle), kept as such too
		 */
		private GeoTiff piece(String survey, long i, long j) throws IOException
		{
			return orOld(new java.io.File(kept, survey + "-" + i + "-" + j + ".tif"),
				() -> piece(survey, i, j, new java.io.File(kept, survey + "-" + i + "-" + j + MARGIN + ".tif")));
		}

		private GeoTiff piece(String survey, long i, long j, java.io.File file) throws IOException
		{
			java.io.File none = new java.io.File(kept, survey + "-" + i + "-" + j + ".none");
			if (none.isFile())
				return null;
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
			// a pixel more all round: the blend at its edge has its neighbors
			double dx = TILE_LON / width, dy = TILE_LAT / height;
			String url = emiliaRomagnaWcs + survey + String.format(Locale.US,
				"?SERVICE=WCS&VERSION=1.0.0&REQUEST=GetCoverage&COVERAGE=1&CRS=EPSG:4326&BBOX=%.9f,%.9f,%.9f,%.9f&WIDTH=%d&HEIGHT=%d&FORMAT=GeoTIFF",
				west - dx, south - dy, east + dx, north + dy, width + 2, height + 2);
			pause(200);
			byte[] bytes;
			try
			{
				bytes = Web.get(url);
			}
			catch (IOException ex)
			{
				if (Web.isCancelled(ex) || Web.statusCode(ex) != 404 || !serviceThere(survey))
					throw ex;
				try
				{
					kept.mkdirs();
					none.createNewFile();
				}
				catch (IOException | RuntimeException e)
				{
					// asked again next time
				}
				return null;
			}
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

		/** @return whether a survey's service is there (its capabilities), asked once a session */
		private boolean serviceThere(String survey) throws IOException
		{
			String service = emiliaRomagnaWcs + survey;
			if (there.contains(service))
				return true;
			try
			{
				Web.get(service + "?SERVICE=WCS&VERSION=1.0.0&REQUEST=GetCapabilities");
			}
			catch (IOException ex)
			{
				if (Web.isCancelled(ex))
					throw ex;
				return false;
			}
			there.add(service);
			return true;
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
	public static final ElevationSource			TINITALY	= new ElevationSource("tinitaly", "TINITALY, 10 m (Italy)",
		"TINITALY/1.1 (Tarquini et al. 2023, INGV, CC BY 4.0, doi:10.13127/tinitaly/1.1) via its WCS; elsewhere EU-DEM", 10, 10)
	{
		/** a square asked for, m (in the DEM's grid: 200 by 200 of its 10 m cells) */
		private static final double		SQUARE		= 2000;
		/** its cells, m */
		private static final double		CELL		= 10;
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
				Web.check(progress == null || progress.done(asked, lat.length));
			}

			// where it has none: EU-DEM's
			fillIn(z, lat, lon, progress, EU_DEM);
			return z;
		}

		/** @return the square i across and j up (SQUARE), as kept, else downloaded and kept; null outside the DEM's grid */
		private GeoTiff square(long i, long j) throws IOException
		{
			GeoTiff tiff = orOld(new java.io.File(kept, i + "-" + j + ".tif"), () -> square(i, j, new java.io.File(kept, i + "-" + j + MARGIN + ".tif")));
			return tiff == null ? null : noData(tiff);
		}

		private GeoTiff square(long i, long j, java.io.File file) throws IOException
		{
			// a cell more all round: the blend at its edge has its neighbors
			double x0 = i * SQUARE - CELL, y0 = j * SQUARE - CELL, x1 = x0 + SQUARE + 2 * CELL, y1 = y0 + SQUARE + 2 * CELL;
			// the DEM's grid: 312500 to 1320000 east, 3930000 to 5222500 north
			x0 = Math.max(x0, 312500);
			y0 = Math.max(y0, 3930000);
			x1 = Math.min(x1, 1320000);
			y1 = Math.min(y1, 5222500);
			if (x1 <= x0 || y1 <= y0)
				return null;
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
					if (!Web.isClientError(e))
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
	public static final ElevationSource			MASE_LOMBARDY	= new ElevationSource("mase-lombardy", "MASE PST LiDAR DTM, 1 m (Lombardy, along its rivers)",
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
			Web.check(progress == null || progress.done(done, lat.length));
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
							Double answer = answers.get(k).get();
							// (one that isn't plainly a height or none isn't kept: asked for again next time)
							if (answer != null)
							{
								z[i] = answer;
								got.add(new double[] { lat[i], lon[i], z[i] });
							}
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
							throw new Web.Cancelled(e);
						}
						Web.check(progress == null || progress.done(++done, lat.length));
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
			// (the outline's edge past TINITALY's: EU-DEM's, as TINITALY has it)
			fillIn(z, lat, lon, null, TINITALY, EU_DEM);
			return z;
		}

		/**
		 * @return the model's height at a point (its map service's GetFeatureInfo), NaN
		 *         where it has none, null when the answer doesn't say
		 */
		private Double ask(double lat, double lon) throws IOException
		{
			// (WMS 1.3.0 in EPSG:4326: the box's latitude first)
			String url = maseWms + "?map=" + MASE_LOMBARDY_MAP + String.format(Locale.US,
				"&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetFeatureInfo&LAYERS=%s&QUERY_LAYERS=%s&STYLES=&CRS=EPSG:4326&BBOX=%.7f,%.7f,%.7f,%.7f"
					+ "&WIDTH=101&HEIGHT=101&I=50&J=50&INFO_FORMAT=text/plain&FEATURE_COUNT=1",
				MASE_LOMBARDY_DTM, MASE_LOMBARDY_DTM, lat - BOX, lon - BOX, lat + BOX, lon + BOX);
			for (int attempt = 1;; attempt++)
			{
				pause(attempt == 1 ? BETWEEN : 1000 * attempt);
				String text = Web.text(Web.get(url));
				double z = maseHeight(text);
				if (!Double.isNaN(z) || maseNone(text))
					return z;
				// a page (busy, an error) where the heights should be: asked again
				if (!text.contains("ServiceException") && !text.trim().startsWith("<"))
					return null;
				if (attempt < 3 && !text.contains("ServiceException"))
					continue;
				String said = text.replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
				throw new IOException("MASE LiDAR: " + (said.length() > 300 ? said.substring(0, 300) + "..." : said));
			}
		}
	};

	/** @return whether a MASE LIDAR map's answer says it has no height there: NoData, or nothing at all (outside its extent) */
	static boolean maseNone(String text)
	{
		return text != null && (text.trim().isEmpty() || !text.trim().startsWith("<") && (text.contains("NoData") || text.contains("no results")));
	}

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

	/** @return whether a place is in Lombardy, roughly (see LOMBARDY) */
	public static boolean inLombardy(double lat, double lon)
	{
		return inside(lat, lon, LOMBARDY);
	}

	/**
	 * Lombardy, roughly (latitude, longitude, degrees): a little generous along its
	 * borders, Switzerland's Ticino (Lugano) left out
	 */
	private static final double[][]	LOMBARDY	= { { 46.12, 8.70 }, { 45.72, 8.55 }, { 45.40, 8.65 }, { 45.30, 8.35 }, { 45.05, 8.50 },
		{ 44.65, 9.10 }, { 44.75, 9.45 }, { 45.05, 9.85 }, { 44.95, 10.45 }, { 44.88, 11.00 }, { 44.95, 11.50 }, { 45.15, 11.45 },
		{ 45.45, 10.70 }, { 45.80, 10.90 }, { 46.05, 10.60 }, { 46.65, 10.55 }, { 46.70, 10.10 }, { 46.45, 10.05 }, { 46.30, 9.60 },
		{ 46.55, 9.35 }, { 46.20, 9.10 }, { 46.00, 9.08 }, { 45.82, 9.05 }, { 45.85, 8.98 }, { 45.98, 8.85 } };

	/**
	 * where NRCan keeps its HRDEM mosaic at 1 m (CanElevation series): its
	 * cloud-optimised GeoTIFFs on AWS's open data registry, a terrain model ("dtm")
	 * for each tile
	 */
	public static String	canadaCogs		= "https://canelevation-dem.s3.ca-central-1.amazonaws.com/hrdem-mosaic-1m";

	/**
	 * Canada's HRDEM mosaic (Natural Resources Canada, 1 m, from airborne LIDAR,
	 * Open Government Licence - Canada): 500 km tiles on Canada Atlas Lambert
	 * (EPSG:3979), cloud-optimised GeoTIFFs a place's pixels are read from a part at a
	 * time (RemoteTiff), at full resolution or the overview as fine as asked for.
	 * Tile i_j has its lower left corner at x -3000 km + 500 km i, y -1500 km + 500 km
	 * j; a tile at the mosaic's edge reaches into the next square, which has none of
	 * its own (5_3 50 km south, 7_8 and 11_4 50 km east). Where it has no data (it
	 * covers the populated south, not all the north): SRTM, or Copernicus north of 60.
	 * (NRCan's coverage service, WCS, closes on April 1st 2027 and already turns
	 * requests away; its catalog, STAC, finds the same tiles.)
	 */
	public static final ElevationSource			CANADA		= new ElevationSource("hrdem", "HRDEM, 1 m (Canada)",
		"HRDEM Mosaic, CanElevation Series (Natural Resources Canada, Open Government Licence - Canada), its cloud-optimised GeoTIFFs; elsewhere SRTM", 1, 2)
	{
		/** the tiles' size and the grid's lower left corner, EPSG:3979 m */
		private static final double	TILE	= 500000, WEST = -3000000, SOUTH = -1500000;
		/** the tiles opened (null for one that isn't there), by name */
		private final java.util.Map<String, RemoteTiff> opened = new java.util.HashMap<String, RemoteTiff>();

		@Override
		public boolean covers(double lat, double lon)
		{
			return inCanada(lat, lon);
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
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
					continue;
				double[] xy = Projections.CANADA_ATLAS_LAMBERT.project(lat[i], lon[i]);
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
				RemoteTiff.Part part = tiff.loadPoints(0, px, py, progress);
				for (int i : e.getValue())
					z[i] = part.at(x[i], y[i]);
			}
			fillIn(z, lat, lon, progress);
			return z;
		}

		/** The heights over the box: its outline on the grid (points along its sides), at the overview as fine as asked for. */
		@Override
		public Area area(double south, double west, double north, double east, double resolution, EdgeHeights.Progress progress)
			throws IOException
		{
			final int along = 16;
			double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
			for (int k = 0; k <= along; k++)
			{
				double t = (double) k / along;
				for (double[] ll : new double[][] { { south, west + (east - west) * t }, { north, west + (east - west) * t }, { south + (north - south) * t, west },
					{ south + (north - south) * t, east } })
				{
					double[] xy = Projections.CANADA_ATLAS_LAMBERT.project(ll[0], ll[1]);
					x0 = Math.min(x0, xy[0]);
					y0 = Math.min(y0, xy[1]);
					x1 = Math.max(x1, xy[0]);
					y1 = Math.max(y1, xy[1]);
				}
			}
			List<RemoteTiff> tiles = new ArrayList<RemoteTiff>();
			final List<RemoteTiff.Part> parts = new ArrayList<RemoteTiff.Part>();
			for (long j = (long) Math.floor((y0 - SOUTH) / TILE); j <= (long) Math.floor((y1 - SOUTH) / TILE); j++)
				for (long i = (long) Math.floor((x0 - WEST) / TILE); i <= (long) Math.floor((x1 - WEST) / TILE); i++)
				{
					// a point of the box in this square of the grid finds its tile
					double cx = Math.max(x0, Math.min(x1, WEST + (i + 0.5) * TILE)), cy = Math.max(y0, Math.min(y1, SOUTH + (j + 0.5) * TILE));
					RemoteTiff tiff = tileAt(cx, cy);
					if (tiff == null || tiles.contains(tiff))
						continue;
					int level = tiff.levelFor(Math.max(resolution, 1e-3));
					parts.add(tiff.load(level, Math.max(x0, tiff.left), Math.max(y0, tiff.bottom()), Math.min(x1, tiff.right()), Math.min(y1, tiff.top), progress));
					tiles.add(tiff);
				}
			if (tiles.isEmpty())
				throw new IOException("HRDEM: no tile there");
			return (lat, lon) -> {
				double[] xy = Projections.CANADA_ATLAS_LAMBERT.project(lat, lon);
				for (RemoteTiff.Part part : parts)
					if (part.contains(xy[0], xy[1]))
						return part.at(xy[0], xy[1]);
				return Double.NaN;
			};
		}

		/**
		 * @return the tile with a point (EPSG:3979 m), or null where there's none: its
		 *         square's, else a neighbour's that reaches into it
		 */
		private RemoteTiff tileAt(double x, double y) throws IOException
		{
			long i = (long) Math.floor((x - WEST) / TILE), j = (long) Math.floor((y - SOUTH) / TILE);
			RemoteTiff tiff = tile(i, j);
			if (tiff != null && tiff.contains(x, y))
				return tiff;
			for (long dj = -1; dj <= 1; dj++)
				for (long di = -1; di <= 1; di++)
				{
					if (di == 0 && dj == 0)
						continue;
					tiff = tile(i + di, j + dj);
					if (tiff != null && tiff.contains(x, y))
						return tiff;
				}
			return null;
		}

		/** @return tile i_j, opened once a session (its header and directories), or null where there's none (404) */
		private RemoteTiff tile(long i, long j) throws IOException
		{
			String key = i + "_" + j, url = canadaCogs + "/" + key + "-mosaic-1m-dtm.tif";
			synchronized (opened)
			{
				if (opened.containsKey(url))
					return opened.get(url);
			}
			RemoteTiff found = null;
			try
			{
				found = RemoteTiff.open(url);
			}
			catch (IOException ex)
			{
				if (Web.isCancelled(ex) || Web.statusCode(ex) != 404)
					throw ex;
			}
			synchronized (opened)
			{
				opened.put(url, found);
			}
			return found;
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
	public static final ElevationSource			AUSTRALIA	= new ElevationSource("ga-dem", "GA LIDAR DEM, 5 m (Australia)",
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
				// a cell more all round: the blend at its edge has its neighbors
				double west = WEST + (i * cells - 1) * DX, north = NORTH - (j * cells - 1) * DY;
				int size = cells + 2;
				String url = australiaWcs + String.format(Locale.US,
					"?service=WCS&version=1.0.0&request=GetCoverage&coverage=1&format=GeoTIFF&crs=EPSG:4283&bbox=%.9f,%.9f,%.9f,%.9f&width=%d&height=%d",
					west, north - size * DY, west + size * DX, north, size, size);
				String name = i + "_" + j + "_" + cells;
				GeoTiff tiff = orOld(new java.io.File(kept, name + ".tif"), () -> keptTiff(new java.io.File(kept, name + MARGIN + ".tif"), url, "Geoscience Australia"));
				// its no data is 0 (there's no tag for it)
				for (int v = 0; v < tiff.values.length; v++)
					if (tiff.values[v] == 0)
						tiff.values[v] = Float.NaN;
				withoutNoData(tiff);
				for (int p : square.getValue())
					z[p] = tiff.at(lon[p], lat[p]);
				asked += square.getValue().size();
				Web.check(progress == null || progress.done(asked, lat.length));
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
	public static final ElevationSource			PORTUGAL	= new ElevationSource("dgt-mdt", "DGT LIDAR MDT, 0.5 m (Portugal)",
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
				Web.check(progress == null || progress.done(asked, lat.length));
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

	/**
	 * Fills in the heights a source has none for from others, the first that covers
	 * each point. One that fails is noted (doneWithout) and the next one asked; the
	 * heights it leaves out are none, rather than losing those there are. Only when
	 * there are none at all is it the failure.
	 */
	static void fillIn(double[] z, double[] lat, double[] lon, EdgeHeights.Progress progress, ElevationSource... sources) throws IOException
	{
		IOException failed = null;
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
			double[] rz;
			try
			{
				rz = source.inner(rl, ro, progress == null ? null : (count, of) -> progress.done(before + count, z.length));
			}
			catch (IOException e)
			{
				if (Web.isCancelled(e))
					throw e;
				doneWithout(source.name, e, "the holes it would have filled are from other sources, or stay");
				failed = e;
				continue;
			}
			for (int k = 0; k < rz.length; k++)
			{
				z[rest.get(k)] = rz[k];
				fellBack(rest.get(k), source.resolution);
				surveyed(rest.get(k), source.survey());
			}
		}
		if (failed != null)
		{
			for (double h : z)
				if (!Double.isNaN(h))
					return;
			throw failed;
		}
	}

	/** in the names of pieces kept with a pixel or more all round them (see orOld) */
	private static final String	MARGIN	= "-m";

	/**
	 * A piece of a terrain model with a pixel or more all round it, so the heights near
	 * its edge blend with the next piece's: without, they stop half a pixel short, a
	 * step along the edge as high as the ground rises over a pixel. Where it can't be
	 * had, the one kept from before pieces had that.
	 *
	 * @param old where the one without is kept: deleted once there's the other
	 * @param piece gets it, kept or downloaded; null for none there
	 */
	private static GeoTiff orOld(java.io.File old, Getting<GeoTiff> piece) throws IOException
	{
		try
		{
			GeoTiff tiff = piece.get();
			if (tiff != null)
				old.delete();
			return tiff;
		}
		catch (IOException e)
		{
			if (!Web.isCancelled(e) && old.isFile())
				try
				{
					return GeoTiff.read(java.nio.file.Files.readAllBytes(old.toPath()));
				}
				catch (IOException | RuntimeException spoiled)
				{
					old.delete();
				}
			throw e;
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
	 * as fine as asked for. The newest edition there is used (an older one, noted, when
	 * the newest fails); a tile is named by its corner (N northing E easting, in m).
	 */
	public static final ElevationSource			BEV			= new ElevationSource("bev-dtm", "BEV ALS DTM, 1 m (Austria)",
		"ALS DTM (BEV, CC BY 4.0)", 1, 2)
	{
		/** the editions to look for, newest first, and how their tiles are named */
		private final String[][] editions = { { "20240915", "ALS_DTM_" }, { "20230915", "ALS_DTM_" }, { "20220915", "ALS_DTM_" },
			{ "20190915", "" } };
		private static final int TILE = 50000;
		/** the tiles opened (null for one that isn't there), by their corner's name */
		private final java.util.Map<String, RemoteTiff> opened = new java.util.HashMap<String, RemoteTiff>();
		/** those of them opened in an older edition, a newer one having failed (rather than not being there) */
		private final java.util.Set<String> older = new java.util.HashSet<String>();

		/** Forgets the tiles opened in an older edition for want of a newer one: looked for again. */
		private void newestAgain()
		{
			synchronized (opened)
			{
				opened.keySet().removeAll(older);
				older.clear();
			}
		}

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
			newestAgain();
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
				RemoteTiff.Part part = tiff.loadPoints(0, px, py, progress);
				for (int i : e.getValue())
					z[i] = part.at(x[i], y[i]);
			}
			return z;
		}

		@Override
		public Area area(double south, double west, double north, double east, double resolution, EdgeHeights.Progress progress)
			throws IOException
		{
			newestAgain();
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
			List<RemoteTiff> tiles = new ArrayList<RemoteTiff>();
			final List<RemoteTiff.Part> parts = new ArrayList<RemoteTiff.Part>();
			for (long ty = (long) Math.floor(y0 / TILE); ty <= (long) Math.floor(y1 / TILE); ty++)
				for (long tx = (long) Math.floor(x0 / TILE); tx <= (long) Math.floor(x1 / TILE); tx++)
				{
					// a point well inside this square of the grid finds its tile, however they're named
					RemoteTiff tiff = tileAt(Math.max(x0, Math.min(x1, tx * TILE + TILE / 2.0)), Math.max(y0, Math.min(y1, ty * TILE + TILE / 2.0)));
					if (tiff == null || tiles.contains(tiff))
						continue;
					int level = tiff.levelFor(Math.max(resolution, 1e-3));
					parts.add(tiff.load(level, Math.max(x0, tiff.left), Math.max(y0, tiff.bottom()), Math.min(x1, tiff.right()), Math.min(y1, tiff.top), progress));
					tiles.add(tiff);
				}
			if (tiles.isEmpty())
				throw new IOException("BEV ALS DTM: no tile there");
			return (lat, lon) -> {
				double[] xy = Projections.LAEA_EUROPE.project(lat, lon);
				for (RemoteTiff.Part part : parts)
					if (part.contains(xy[0], xy[1]))
						return part.at(xy[0], xy[1]);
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
					if (Web.isCancelled(ex))
						throw ex;
					// not there (404): an older edition, or no tile; anything else is a problem
					if (Web.statusCode(ex) != 404)
						failed = ex;
				}
			}
			if (found == null && failed != null)
				throw failed;
			if (failed != null)
				doneWithout("The newest edition of " + name, failed, "the heights are an older edition's");
			synchronized (opened)
			{
				opened.put(key, found);
				if (failed != null)
					older.add(key);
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

	/** where São Paulo's LiDAR point cloud is: its EPT folder (SAO_PAULO) */
	public static String	saoPauloLidar	= "https://ept-m3dc-pmsp.s3.sa-east-1.amazonaws.com";

	/**
	 * the São Paulo cloud's survey, roughly: its points' extent (EPT's
	 * boundsConforming) on SIRGAS 2000 / UTM zone 23 south (m): west, south, east,
	 * north
	 */
	private static final double[]	SAO_PAULO_SURVEY	= { 313140, 7343492, 360867, 7416407 };

	/**
	 * São Paulo city: the City Hall's LiDAR survey of 2017 (Mapa 3D Digital da
	 * Cidade), 5 to 30 points a square meter, a point cloud published as Entwine
	 * Point Tiles on AWS (EptCloud), on SIRGAS 2000 / UTM zone 23 south (EPSG:31983,
	 * WGS84's UTM to a few centimeters), heights above the geoid (they match GEM-15's
	 * to a meter at Interlagos). The terrain is its points classed 2 (the ground) and
	 * 20 (ground too: roads and paving, most of a race track's); 19 (low objects), 5
	 * (trees) and 6 (buildings) aren't. Heights at points from the cloud's nodes near
	 * them (CloudTerrain.POINTS a square meter at 1 m); an elevation map's area from fewer (as for 2
	 * m pixels, however fine they are: an area's every point at 1 m would be hundreds
	 * of megabytes). Outside the city, no heights: another source fills in
	 * (ElevationSource.finest).
	 */
	public static final ElevationSource			SAO_PAULO	= new ElevationSource("pmsp-lidar", "S\u00e3o Paulo LiDAR 2017, 1 m (S\u00e3o Paulo city)",
		"Prefeitura Municipal de S\u00e3o Paulo LiDAR point cloud 2017, Mapa 3D Digital da Cidade (GPL v3) via AWS Open Data", 1, 2)
	{
		/** the cloud, opened once a session, and the address it's from */
		private EptCloud						cloud;
		private final Projections.Projection	utm	= Projections.utm(23, true);

		@Override
		public boolean covers(double lat, double lon)
		{
			if (lat < -24.2 || lat > -23.2 || lon < -47.0 || lon > -46.2)
				return false;
			double[] g = utm.project(lat, lon);
			return g[0] >= SAO_PAULO_SURVEY[0] && g[0] <= SAO_PAULO_SURVEY[2] && g[1] >= SAO_PAULO_SURVEY[1] && g[1] <= SAO_PAULO_SURVEY[3];
		}

		@Override
		public boolean sendsAreas()
		{
			return true;
		}

		private synchronized EptCloud cloud()
		{
			if (cloud == null || !cloud.url.equals(saoPauloLidar))
				cloud = new EptCloud(saoPauloLidar, utm,
					new java.io.File(new java.io.File(new java.io.File(System.getProperty("user.home"), ".trackeditor"), "ept"), id), 2, 20);
			return cloud;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			final double[] x = new double[lat.length], y = new double[lat.length];
			int any = 0;
			for (int i = 0; i < lat.length; i++)
			{
				x[i] = y[i] = Double.NaN;
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
					continue;
				double[] g = utm.project(lat[i], lon[i]);
				x[i] = g[0];
				y[i] = g[1];
				any++;
			}
			if (any == 0)
				return z;
			EptCloud c = cloud();
			CloudTerrain t = c.terrain(c.nodes(CloudTerrain.near(x, y, CloudTerrain.RADII[CloudTerrain.RADII.length - 1]),
				CloudTerrain.POINTS / (resolution * resolution)), progress);
			for (int i = 0; i < x.length; i++)
				if (!Double.isNaN(x[i]))
					z[i] = t.heightAt(x[i], y[i]);
			return z;
		}

		/** The terrain over the box (on the zone, points along its sides), from as many of the cloud's points as 2 m pixels want, or coarser ones. */
		@Override
		public Area area(double south, double west, double north, double east, double resolution, EdgeHeights.Progress progress) throws IOException
		{
			final int along = 16;
			double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
			for (int k = 0; k <= along; k++)
			{
				double t = (double) k / along;
				for (double[] ll : new double[][] { { south, west + (east - west) * t }, { north, west + (east - west) * t }, { south + (north - south) * t, west },
					{ south + (north - south) * t, east } })
				{
					double[] g = utm.project(ll[0], ll[1]);
					x0 = Math.min(x0, g[0]);
					y0 = Math.min(y0, g[1]);
					x1 = Math.max(x1, g[0]);
					y1 = Math.max(y1, g[1]);
				}
			}
			if (x1 < SAO_PAULO_SURVEY[0] || x0 > SAO_PAULO_SURVEY[2] || y1 < SAO_PAULO_SURVEY[1] || y0 > SAO_PAULO_SURVEY[3])
				throw new IOException("S\u00e3o Paulo LiDAR: no heights here");
			final double bx0 = x0, by0 = y0, bx1 = x1, by1 = y1, pixel = Math.max(resolution, 2);
			EptCloud c = cloud();
			final CloudTerrain t = c.terrain(c.nodes((w, s, e, n) -> e >= bx0 && w <= bx1 && n >= by0 && s <= by1, CloudTerrain.POINTS / (pixel * pixel)), progress);
			return (lat, lon) -> {
				double[] g = utm.project(lat, lon);
				return t.heightAt(g[0], g[1]);
			};
		}
	};

	/** where Spain's PNOA-LiDAR is in the Open LiDAR Data collection on AWS: its surveys' folders (SPAIN_LIDAR) */
	public static String	pnoaLidar	= "https://open-lidar-data.s3.eu-central-1.amazonaws.com/data/ES/CNIG";

	/**
	 * PNOA-LiDAR's surveys in the collection, newest first: each one's folder and the
	 * UTM zone (north) its tiles are on (ETRS89, the Canary Islands' REGCAN95: WGS84's
	 * UTM to well under a meter)
	 */
	private static final Object[][]	PNOA_SURVEYS	= { { "Lidar_2015-2021_epsg25830", 30 }, { "Lidar_2015-2021_epsg25831", 31 },
		{ "Lidar_2015-2021_epsg25829", 29 }, { "Lidar_2015-2021_epsg4083", 28 }, { "Lidar_2008-2015_epsg25830", 30 }, { "Lidar_2008-2015_epsg25831", 31 },
		{ "Lidar_2008-2015_epsg25829", 29 }, { "Lidar_2008-2015_epsg4083", 28 } };

	/**
	 * Spain: the national PNOA-LiDAR surveys (IGN and CNIG, 2008 to 2015 and 2015 to
	 * 2021, about a point a square meter; heights above the geoid), point clouds in
	 * 2 km tiles, as the Open LiDAR Data collection on AWS (Flai) has them: each
	 * survey a folder per UTM zone (PNOA_SURVEYS) with its tiles as cloud optimized
	 * point clouds (copc/, CopcFile) and an index of them (shp/, TileIndex). The
	 * terrain is the points classed 2 (the ground). A place's height from the newest
	 * survey that has terrain near it; none from any (outside the tiles, or no ground
	 * there): another source fills in (ElevationSource.finest: IGN MDT05, 5 m). Heights
	 * at points from all of a tile's points near them; an elevation map's area from as
	 * many as 2 m pixels want.
	 */
	public static final ElevationSource			SPAIN_LIDAR	= new ElevationSource("pnoa-lidar", "PNOA-LiDAR, 2 m (Spain)",
		"PNOA-LiDAR point clouds 2008-2021 (CC BY 4.0 scne.es) via the Open LiDAR Data collection on AWS", 2, 2)
	{
		/** a survey of one zone: its index, its tiles opened this session, the zone */
		final class Survey
		{
			final String					folder;
			final Projections.Projection	utm;
			final TileIndex					index;
			final java.util.Map<String, CopcFile>	tiles	= new java.util.HashMap<String, CopcFile>();
			double[]						bounds;

			Survey(String folder, int zone)
			{
				this.folder = folder;
				utm = Projections.utm(zone, false);
				index = new TileIndex(pnoaLidar + "/" + folder + "/shp/files_bbox_" + folder, new java.io.File(kept(), folder + "-index"), "fname");
			}

			/** @return whether its tiles' extent meets a rectangle on its zone (none when the collection hasn't the survey) */
			synchronized boolean meets(double west, double south, double east, double north) throws IOException
			{
				if (bounds == null)
					try
					{
						bounds = index.bounds();
					}
					catch (IOException e)
					{
						int code = Web.statusCode(e);
						if (code != 404 && code != 403)
							throw e;
						bounds = new double[] { 1, 1, 0, 0 };
					}
				return east >= bounds[0] && west <= bounds[2] && north >= bounds[1] && south <= bounds[3];
			}

			/** @return its tiles over places wanted (on its zone) */
			List<CopcFile> files(CloudTerrain.Wanted wanted) throws IOException
			{
				List<CopcFile> files = new ArrayList<CopcFile>();
				for (String name : index.tiles(wanted))
				{
					CopcFile f;
					synchronized (this)
					{
						f = tiles.get(name);
						if (f == null)
							tiles.put(name, f = new CopcFile(pnoaLidar + "/" + folder + "/copc/" + name, new java.io.File(kept(), folder + java.io.File.separator + name),
								CloudTerrain.classes(2)));
					}
					files.add(f);
				}
				return files;
			}

			/** @return the terrain of tiles (files) over places wanted, as dense as wanted */
			CloudTerrain terrain(List<CopcFile> files, CloudTerrain.Wanted wanted, double density, EdgeHeights.Progress progress) throws IOException
			{
				List<CloudTerrain.Piece> pieces = new ArrayList<CloudTerrain.Piece>();
				for (CopcFile f : files)
					pieces.addAll(f.pieces(f.nodes(wanted, density), progress));
				return new CloudTerrain(pieces);
			}
		}

		/** the surveys, made once a session (again if the address changes), and the address they're from */
		private List<Survey>	surveys;
		private String			opened;

		private java.io.File kept()
		{
			return new java.io.File(new java.io.File(new java.io.File(System.getProperty("user.home"), ".trackeditor"), "copc"), id);
		}

		private synchronized List<Survey> surveys()
		{
			if (surveys == null || !pnoaLidar.equals(opened))
			{
				surveys = new ArrayList<Survey>();
				for (Object[] s : PNOA_SURVEYS)
					surveys.add(new Survey((String) s[0], (Integer) s[1]));
				opened = pnoaLidar;
			}
			return surveys;
		}

		@Override
		public boolean covers(double lat, double lon)
		{
			return SPAIN.covers(lat, lon);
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
			double reach = CloudTerrain.RADII[CloudTerrain.RADII.length - 1];
			for (Survey s : surveys())
			{
				// the places with no height yet, on the survey's zone
				double[] x = new double[lat.length], y = new double[lat.length];
				double west = Double.MAX_VALUE, south = Double.MAX_VALUE, east = -Double.MAX_VALUE, north = -Double.MAX_VALUE;
				for (int i = 0; i < lat.length; i++)
				{
					x[i] = y[i] = Double.NaN;
					if (!Double.isNaN(z[i]) || !valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
						continue;
					double[] g = s.utm.project(lat[i], lon[i]);
					x[i] = g[0];
					y[i] = g[1];
					west = Math.min(west, g[0]);
					south = Math.min(south, g[1]);
					east = Math.max(east, g[0]);
					north = Math.max(north, g[1]);
				}
				if (west > east || !s.meets(west - reach, south - reach, east + reach, north + reach))
					continue;
				CloudTerrain.Wanted wanted = CloudTerrain.near(x, y, reach);
				List<CopcFile> files = s.files(wanted);
				CloudTerrain t = s.terrain(files, wanted, CloudTerrain.POINTS / (resolution * resolution), progress);
				String[] flights = flights(files);
				for (int i = 0; i < lat.length; i++)
					if (!Double.isNaN(x[i]))
					{
						z[i] = t.heightAt(x[i], y[i]);
						String flight = flightAt(files, flights, x[i], y[i]);
						if (flight != null && !Double.isNaN(z[i]))
							surveyed(i, flight);
					}
			}
			return z;
		}

		/** @return the flight over a place: that of the tile it's on (the nearest one, for a place just off them all); null with no tiles */
		private String flightAt(List<CopcFile> files, String[] flights, double x, double y)
		{
			int on = -1;
			for (int k = 0; k < flights.length; k++)
				if (on < 0 || files.get(k).away(x, y) < files.get(on).away(x, y))
					on = k;
			return on < 0 ? null : flights[on];
		}

		/** @return each tile's flight (see flight) */
		private String[] flights(List<CopcFile> files)
		{
			String[] flights = new String[files.size()];
			for (int k = 0; k < flights.length; k++)
				flights[k] = flight(files.get(k));
			return flights;
		}

		/**
		 * @return the survey a tile is from and when it was flown over it: its name's
		 *         start ("PNOA_2017_NAV") and the days its points' times say, where
		 *         they're of the name's year or the next to it (some tiles' times are
		 *         seconds of the week, or have points with none)
		 */
		private String flight(CopcFile tile)
		{
			String file = tile.url.substring(tile.url.lastIndexOf('/') + 1);
			String survey = file.replaceFirst("_\\d+-\\d+_.*$", "").replaceFirst("\\.copc\\.laz$", "");
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("_((?:19|20)\\d\\d)(?:_|$)").matcher(survey);
			int year = m.find() ? Integer.parseInt(m.group(1)) : 0;
			int[] days = tile.days(year);
			if (days[0] == 0 && days[1] == 0 && year > 0)
				return survey + ": surveyed in " + year;
			return survey + ": " + days(days[0], days[1]);
		}

		/** The terrain over the box: from each survey whose tiles meet it (on its zone, points along its sides), as many points as 2 m pixels want, or coarser ones. */
		@Override
		public Area area(double south, double west, double north, double east, double resolution, EdgeHeights.Progress progress) throws IOException
		{
			final int along = 16;
			final double pixel = Math.max(resolution, 2);
			final List<Object[]> found = new ArrayList<Object[]>();
			for (Survey s : surveys())
			{
				double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
				for (int k = 0; k <= along; k++)
				{
					double t = (double) k / along;
					for (double[] ll : new double[][] { { south, west + (east - west) * t }, { north, west + (east - west) * t }, { south + (north - south) * t, west },
						{ south + (north - south) * t, east } })
					{
						double[] g = s.utm.project(ll[0], ll[1]);
						x0 = Math.min(x0, g[0]);
						y0 = Math.min(y0, g[1]);
						x1 = Math.max(x1, g[0]);
						y1 = Math.max(y1, g[1]);
					}
				}
				if (!s.meets(x0, y0, x1, y1))
					continue;
				final double bx0 = x0, by0 = y0, bx1 = x1, by1 = y1;
				CloudTerrain.Wanted wanted = (w, so, e, n) -> e >= bx0 && w <= bx1 && n >= by0 && so <= by1;
				List<CopcFile> files = s.files(wanted);
				CloudTerrain t = s.terrain(files, wanted, CloudTerrain.POINTS / (pixel * pixel), progress);
				if (t.size() > 0)
					found.add(new Object[] { s, t, files, flights(files) });
			}
			if (found.isEmpty())
				throw new IOException("PNOA-LiDAR: no heights here");
			return new Area()
			{
				@Override
				public double at(double lat, double lon)
				{
					for (Object[] f : found)
					{
						double[] g = ((Survey) f[0]).utm.project(lat, lon);
						double h = ((CloudTerrain) f[1]).heightAt(g[0], g[1]);
						if (!Double.isNaN(h))
							return h;
					}
					return Double.NaN;
				}

				@Override
				@SuppressWarnings("unchecked")
				public String survey(double lat, double lon)
				{
					for (Object[] f : found)
					{
						double[] g = ((Survey) f[0]).utm.project(lat, lon);
						if (!Double.isNaN(((CloudTerrain) f[1]).heightAt(g[0], g[1])))
							return flightAt((List<CopcFile>) f[2], (String[]) f[3], g[0], g[1]);
					}
					return null;
				}
			};
		}
	};

	/** Navarra's IDENA coverage service, see NAVARRA */
	public static String	navarraWcs	= "https://idena.navarra.es/ogc/wcs";

	/**
	 * Navarra's digital terrain model of 2024 (Gobierno de Navarra, MDT, 2 m, CC BY
	 * 4.0), from the lidar flown from July to September 2024: newer than the surveys
	 * SPAIN_LIDAR has (2008 to 2021), so it has what was built since (the Circuito de
	 * Navarra's extension of 2024). From IDENA's coverage service (WCS 2.0.1), squares
	 * of its own cells (ETRS89 / UTM zone 30N) as GeoTIFFs, kept between sessions.
	 * Where it has none (outside Navarra): none, another source fills in (finest); an
	 * elevation map's area takes PNOA-LiDAR's there.
	 */
	public static final ElevationSource			NAVARRA		= new ElevationSource("navarra-mdt", "Navarra MDT 2024, 2 m (Navarra, Spain)",
		"Informaci\u00f3n geogr\u00e1fica propiedad del Gobierno de Navarra (MDT 2024, 2 m, CC BY 4.0) via IDENA's WCS; elevation maps past Navarra's border PNOA-LiDAR (CC BY 4.0 scne.es)",
		2, 2)
	{
		/** the model's grid: its left and top edges (UTM zone 30N, m), its cells' size, and how many there are across and down */
		private static final double				LEFT		= 539160.375, TOP = 4796999.625, CELL = 2;
		private static final int				ACROSS		= 73707, DOWN = 78500;
		/** a square asked for, and how many more all round it (the blend at its edge has its neighbors), cells */
		private static final int				SQUARE		= 500, MORE = 2;
		private final Projections.Projection	utm			= Projections.utm(30, false);
		private final java.io.File				kept		= new java.io.File(new java.io.File(System.getProperty("user.home"), ".trackeditor"), "navarra");

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, NAVARRA_OUTLINE);
		}

		@Override
		public boolean sendsAreas()
		{
			return true;
		}

		private long column(double x)
		{
			return (long) Math.floor((x - LEFT) / (SQUARE * CELL));
		}

		private long row(double y)
		{
			return (long) Math.floor((TOP - y) / (SQUARE * CELL));
		}

		/** @return the square i across and j down, as kept, else downloaded and kept; null outside the model's grid */
		private GeoTiff square(long i, long j) throws IOException
		{
			long c0 = Math.max(0, i * SQUARE - MORE), c1 = Math.min(ACROSS, (i + 1) * SQUARE + MORE);
			long r0 = Math.max(0, j * SQUARE - MORE), r1 = Math.min(DOWN, (j + 1) * SQUARE + MORE);
			if (i < 0 || j < 0 || i * SQUARE >= ACROSS || j * SQUARE >= DOWN)
				return null;
			String url = navarraWcs + String.format(Locale.US,
				"?service=WCS&version=2.0.1&request=GetCoverage&coverageId=IDENA.WCS__ELEVAC_Ras_MDT_2M&format=image/tiff&subset=E(%.3f,%.3f)&subset=N(%.3f,%.3f)&geotiff:compression=DEFLATE",
				LEFT + c0 * CELL, LEFT + c1 * CELL, TOP - r1 * CELL, TOP - r0 * CELL);
			return withoutNoData(keptTiff(new java.io.File(kept, "mdt-2024-" + i + "-" + j + ".tif"), url, "IDENA"));
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			double[][] xy = new double[lat.length][];
			java.util.Map<String, List<Integer>> squares = new java.util.TreeMap<String, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
					continue;
				xy[i] = utm.project(lat[i], lon[i]);
				String key = column(xy[i][0]) + " " + row(xy[i][1]);
				List<Integer> points = squares.get(key);
				if (points == null)
					squares.put(key, points = new ArrayList<Integer>());
				points.add(i);
			}
			int asked = 0;
			for (List<Integer> points : squares.values())
			{
				double[] first = xy[points.get(0)];
				GeoTiff tiff = square(column(first[0]), row(first[1]));
				for (int p : points)
					z[p] = tiff == null ? Double.NaN : tiff.at(xy[p][0], xy[p][1]);
				asked += points.size();
				Web.check(progress == null || progress.done(asked, lat.length));
			}
			return z;
		}

		/** The model over the box, its own cells; where it has none (past Navarra's border), PNOA-LiDAR's. */
		@Override
		public Area area(double south, double west, double north, double east, double resolution, EdgeHeights.Progress progress) throws IOException
		{
			// the box on the model's grid: from points along its sides
			final int along = 16;
			double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
			for (int k = 0; k <= along; k++)
			{
				double t = (double) k / along;
				for (double[] ll : new double[][] { { south, west + (east - west) * t }, { north, west + (east - west) * t }, { south + (north - south) * t, west },
					{ south + (north - south) * t, east } })
				{
					double[] g = utm.project(ll[0], ll[1]);
					x0 = Math.min(x0, g[0]);
					y0 = Math.min(y0, g[1]);
					x1 = Math.max(x1, g[0]);
					y1 = Math.max(y1, g[1]);
				}
			}
			final long i0 = column(x0), i1 = column(x1), j0 = row(y1), j1 = row(y0);
			final int across = (int) (i1 - i0 + 1), down = (int) (j1 - j0 + 1);
			final GeoTiff[] squares = new GeoTiff[across * down];
			for (int k = 0; k < squares.length; k++)
			{
				squares[k] = square(i0 + k % across, j0 + k / across);
				Web.check(progress == null || progress.done(k + 1, squares.length));
			}
			final Area own = (lat, lon) -> {
				double[] g = utm.project(lat, lon);
				long i = column(g[0]) - i0, j = row(g[1]) - j0;
				GeoTiff tiff = i < 0 || j < 0 || i >= across || j >= down ? null : squares[(int) (j * across + i)];
				return tiff == null ? Double.NaN : tiff.at(g[0], g[1]);
			};
			// any of the box with none: a height each 8 m or so
			int nx = (int) Math.ceil((x1 - x0) / 8) + 1, ny = (int) Math.ceil((y1 - y0) / 8) + 1;
			boolean none = false;
			for (int k = 0; k < nx * ny && !none; k++)
				none = Double.isNaN(own.at(south + (north - south) * (k / nx) / (ny - 1), west + (east - west) * (k % nx) / (nx - 1)));
			if (!none)
				return own;
			final Area rest;
			try
			{
				rest = SPAIN_LIDAR.area(south, west, north, east, resolution, progress);
			}
			catch (IOException e)
			{
				if (Web.isCancelled(e))
					throw e;
				doneWithout(SPAIN_LIDAR.name, e, "no heights where " + name + " has none");
				return own;
			}
			return new Area()
			{
				@Override
				public double at(double lat, double lon)
				{
					double h = own.at(lat, lon);
					return Double.isNaN(h) ? rest.at(lat, lon) : h;
				}

				@Override
				public String survey(double lat, double lon)
				{
					return Double.isNaN(own.at(lat, lon)) ? rest.survey(lat, lon) : null;
				}
			};
		}
	};

	/** where Google's GEM-15 v1.1 is: its cells' folders under it (GEM15) */
	public static String	gem15	= "https://storage.googleapis.com/climate-and-sustainability/gem-15_v1.1.0";

	/**
	 * @return the GEM-15 cell a place is in (GEM15), as a path under gem15: its
	 *         ten-degree folder, then its one-degree square, both named by their
	 *         south-west corners, "m" for minus and "p" for plus in the folder's name,
	 *         "m" for minus in the square's ("m30_m50/wm47sm24" for 23.7 S, 46.7 W;
	 *         "p40_p0/w8s49" for 49.3 N, 8.6 E)
	 */
	static String gem15Cell(double lat, double lon)
	{
		int la = (int) Math.floor(lat), lo = (int) Math.floor(lon);
		int folderLat = Math.floorDiv(la, 10) * 10, folderLon = Math.floorDiv(lo, 10) * 10;
		return (folderLat < 0 ? "m" + -folderLat : "p" + folderLat) + "_" + (folderLon < 0 ? "m" + -folderLon : "p" + folderLon) + "/w"
			+ (lo < 0 ? "m" + -lo : "" + lo) + "s" + (la < 0 ? "m" + -la : "" + la);
	}

	/** @return UTM (WGS84) for an EPSG code (326zz north, 327zz south), else null */
	static Projections.Projection utmFor(int epsg)
	{
		if (epsg > 32600 && epsg <= 32660)
			return Projections.utm(epsg - 32600, false);
		if (epsg > 32700 && epsg <= 32760)
			return Projections.utm(epsg - 32700, true);
		return null;
	}

	/** a GEM-15 cell's terrain model (its header and directories) and the UTM zone it's on */
	private static final class Gem15Cell
	{
		final RemoteTiff			tiff;
		final Projections.Projection	utm;

		Gem15Cell(RemoteTiff tiff, Projections.Projection utm)
		{
			this.tiff = tiff;
			this.utm = utm;
		}
	}

	/**
	 * The world, where the national sources stop: Google's GEM-15 v1.1 terrain model
	 * (its "dtm", the bare ground, trees and buildings taken off), 15 m, made from
	 * stereo satellite images taken up to 2024 (experimental, under review). One
	 * cloud-optimised GeoTIFF a one-degree square (gem15Cell), on that square's UTM
	 * zone, heights above EGM2008's geoid: a place's pixels read from it a part at a
	 * time (RemoteTiff), at full resolution or the overview as fine as asked for. No
	 * square at sea (its file isn't there: asked for once a session); where a square
	 * has no height (NaN), another source fills in (ElevationSource.finest), as it
	 * does where this one's coarser than a national one.
	 */
	public static final ElevationSource			GEM15		= new ElevationSource("gem-15", "GEM-15 v1.1, 15 m bare ground (world)",
		"GEM-15 v1.1 terrain model, 15 m (experimental; this dataset is produced by Google, CC BY 4.0)", 15, 5)
	{
		/** the squares opened this session, by their address */
		private final java.util.Map<String, Gem15Cell>	cells	= new java.util.HashMap<String, Gem15Cell>();
		/** the addresses of squares there are none of (the sea) */
		private final java.util.Set<String>				none	= new java.util.HashSet<String>();

		@Override
		public boolean covers(double lat, double lon)
		{
			return lat >= -90 && lat < 90 && lon >= -180 && lon < 180;
		}

		@Override
		public boolean sendsAreas()
		{
			return true;
		}

		/** @return the square a place is in, opened once a session; null where there's none */
		private Gem15Cell cell(double lat, double lon) throws IOException
		{
			String url = gem15 + "/" + gem15Cell(lat, lon) + "/dtm/zall/mosaic.tif";
			synchronized (this)
			{
				if (none.contains(url))
					return null;
				Gem15Cell c = cells.get(url);
				if (c != null)
					return c;
			}
			RemoteTiff t;
			try
			{
				t = RemoteTiff.open(url);
			}
			catch (IOException e)
			{
				// (a square that isn't there: the bucket says 404, or 403 to those who may not list it)
				int code = Web.statusCode(e);
				if (code != 404 && code != 403)
					throw e;
				synchronized (this)
				{
					none.add(url);
				}
				return null;
			}
			Projections.Projection utm = utmFor(t.epsg);
			if (utm == null)
				throw new IOException("GEM-15: " + url + " isn't on UTM (EPSG " + t.epsg + ")");
			Gem15Cell c = new Gem15Cell(t, utm);
			synchronized (this)
			{
				cells.put(url, c);
			}
			return c;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			// the points by square, in the order they come
			java.util.Map<String, List<Integer>> bySquare = new java.util.LinkedHashMap<String, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
				if (valid(lat[i], lon[i]) && covers(lat[i], lon[i]))
					bySquare.computeIfAbsent(gem15Cell(lat[i], lon[i]), k -> new ArrayList<Integer>()).add(i);
			for (List<Integer> points : bySquare.values())
			{
				int first = points.get(0);
				Gem15Cell c = cell(lat[first], lon[first]);
				if (c == null)
					continue;
				double[] x = new double[points.size()], y = new double[points.size()];
				for (int k = 0; k < x.length; k++)
				{
					double[] g = c.utm.project(lat[points.get(k)], lon[points.get(k)]);
					x[k] = g[0];
					y[k] = g[1];
				}
				RemoteTiff.Part part = c.tiff.loadPoints(0, x, y, progress);
				for (int k = 0; k < x.length; k++)
					z[points.get(k)] = part.at(x[k], y[k]);
			}
			return z;
		}

		/**
		 * The heights over the box: from each square it reaches, the part of the box in
		 * the square (its outline on the square's zone, points along its sides), at the
		 * overview as fine as asked for.
		 */
		@Override
		public Area area(double south, double west, double north, double east, double resolution, EdgeHeights.Progress progress) throws IOException
		{
			final java.util.Map<String, Gem15Cell> squares = new java.util.HashMap<String, Gem15Cell>();
			final java.util.Map<String, RemoteTiff.Part> parts = new java.util.HashMap<String, RemoteTiff.Part>();
			final int along = 16;
			for (int la = (int) Math.floor(south); la <= (int) Math.floor(north); la++)
				for (int lo = (int) Math.floor(west); lo <= (int) Math.floor(east); lo++)
				{
					Gem15Cell c = cell(la + 0.5, lo + 0.5);
					if (c == null)
						continue;
					double s = Math.max(south, la), n = Math.min(north, la + 1), w = Math.max(west, lo), e = Math.min(east, lo + 1);
					double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
					for (int k = 0; k <= along; k++)
					{
						double t = (double) k / along;
						for (double[] ll : new double[][] { { s, w + (e - w) * t }, { n, w + (e - w) * t }, { s + (n - s) * t, w }, { s + (n - s) * t, e } })
						{
							double[] g = c.utm.project(ll[0], ll[1]);
							x0 = Math.min(x0, g[0]);
							y0 = Math.min(y0, g[1]);
							x1 = Math.max(x1, g[0]);
							y1 = Math.max(y1, g[1]);
						}
					}
					RemoteTiff t = c.tiff;
					if (x1 < t.left || x0 > t.right() || y1 < t.bottom() || y0 > t.top)
						continue;
					int level = t.levelFor(Math.max(resolution, 1e-3));
					String square = gem15Cell(la + 0.5, lo + 0.5);
					parts.put(square, t.load(level, Math.max(x0, t.left), Math.max(y0, t.bottom()), Math.min(x1, t.right()), Math.min(y1, t.top), progress));
					squares.put(square, c);
				}
			if (squares.isEmpty())
				throw new IOException("GEM-15: no heights here (no square of it: the sea?)");
			return (lat, lon) -> {
				String square = gem15Cell(lat, lon);
				Gem15Cell c = squares.get(square);
				if (c == null)
					return Double.NaN;
				double[] g = c.utm.project(lat, lon);
				return parts.get(square).at(g[0], g[1]);
			};
		}
	};

	public static final ElevationSource			EU_DEM		= new OpenTopoData("eu-dem", "EU-DEM, 25 m (Europe)",
		"Copernicus EU-DEM v1.1 via Open Topo Data", "eudem25m", 25, 8)
	{
		@Override
		public boolean covers(double lat, double lon)
		{
			return lat >= 34 && lat <= 72 && lon >= -25 && lon <= 45 || lat >= 27 && lat <= 30 && lon >= -18.5 && lon <= -13;
		}
	};

	public static final ElevationSource			SRTM		= new OpenTopoData("srtm", "SRTM, 30 m (60\u00b0N to 56\u00b0S)",
		"NASA SRTM GL1 v3 (public domain) via Open Topo Data", "srtm30m", 30, 10)
	{
		@Override
		public boolean covers(double lat, double lon)
		{
			return lat >= -56 && lat <= 60;
		}
	};

	public static final ElevationSource			COPERNICUS	= new ElevationSource("copernicus-dem", "Copernicus DEM, 90 m (world)",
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
				Web.check(progress == null || progress.done(e, lat.length));
			}
			return z;
		}
	};

	/**
	 * the sources, best first where they overlap (Belgium before the Netherlands, whose
	 * rough box takes in Flanders and Brussels; TINITALY before MASE's Lombardy, which
	 * gives a height at a time: too slow for an elevation map's area, so it isn't the
	 * best there, but finest takes its heights for the edges; Navarra's model before
	 * PNOA-LiDAR, as fine but newer; GEM-15 where no national
	 * one is, before EU-DEM, SRTM and Copernicus: finer, and bare ground)
	 */
	public static final List<ElevationSource>	ALL			= Collections.unmodifiableList(new ArrayList<ElevationSource>(
		Arrays.asList(USGS, CANADA, BELGIUM, AHN, IGN, EA, WALES, NORWAY, NAVARRA, SPAIN_LIDAR, SPAIN, SHIZUOKA, JAPAN, NZ_DEM, BW_DGM1, BEV, EMILIA_ROMAGNA, TINITALY, MASE_LOMBARDY, AUSTRALIA, PORTUGAL,
			SAO_PAULO, GEM15, EU_DEM, SRTM,
			COPERNICUS)));

	/**
	 * One of the sources (ALL), by its id or its name, as a command file or a
	 * project names it.
	 *
	 * @param idOrName the source's id (any case) or its name, as shown in the list
	 * @return the source, or null for none of them
	 */
	public static ElevationSource find(String idOrName)
	{
		if (idOrName == null)
			return null;
		String wanted = idOrName.trim();
		for (ElevationSource source : ALL)
			if (source.id.equalsIgnoreCase(wanted) || source.name.equals(wanted))
				return source;
		return null;
	}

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
	 * Navarra (latitude, longitude, degrees): where its terrain model has heights
	 * (NAVARRA), to a kilometer or so; not Petilla de Aragon, apart from the rest
	 */
	private static final double[][]	NAVARRA_OUTLINE	= { { 43.315, -1.779 }, { 43.253, -1.854 }, { 43.226, -1.941 }, { 43.127, -1.943 }, { 43.083, -2.005 },
		{ 43.075, -2.079 }, { 42.958, -2.106 }, { 42.941, -2.278 }, { 42.833, -2.279 }, { 42.824, -2.316 }, { 42.761, -2.317 }, { 42.752, -2.354 },
		{ 42.671, -2.354 }, { 42.663, -2.514 }, { 42.546, -2.515 }, { 42.528, -2.441 }, { 42.455, -2.442 }, { 42.446, -2.357 }, { 42.419, -2.357 },
		{ 42.372, -2.102 }, { 42.336, -2.102 }, { 42.290, -1.933 }, { 42.227, -1.922 }, { 42.207, -1.776 }, { 42.180, -1.777 }, { 42.172, -1.850 },
		{ 42.127, -1.850 }, { 42.110, -1.936 }, { 42.002, -1.937 }, { 41.944, -1.624 }, { 41.908, -1.600 }, { 41.907, -1.496 }, { 41.923, -1.375 },
		{ 42.039, -1.275 }, { 42.075, -1.286 }, { 42.085, -1.347 }, { 42.220, -1.392 }, { 42.354, -1.303 }, { 42.426, -1.313 }, { 42.453, -1.264 },
		{ 42.534, -1.262 }, { 42.541, -1.176 }, { 42.585, -1.114 }, { 42.621, -1.113 }, { 42.638, -1.014 }, { 42.691, -0.988 }, { 42.699, -0.927 },
		{ 42.752, -0.839 }, { 42.833, -0.836 }, { 42.895, -0.797 }, { 42.911, -0.711 }, { 42.947, -0.709 }, { 42.966, -0.733 }, { 42.979, -0.966 },
		{ 43.056, -1.235 }, { 43.119, -1.258 }, { 43.130, -1.381 }, { 43.237, -1.353 }, { 43.274, -1.377 }, { 43.313, -1.586 } };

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


	/**
	 * Mainland Norway and the islands along its coast (latitude, longitude, degrees):
	 * from Natural Earth's 1:10m borders (public domain), to about 2 km along the
	 * borders with Sweden, Finland and Russia, generous out to sea.
	 */
	private static final double[][]	NORWAY_MAINLAND	= {
		{ 61.05, 4.49 }, { 61.13, 4.51 }, { 61.28, 4.66 }, { 61.40, 4.72 }, { 61.50, 4.72 }, { 61.82, 4.66 }, { 61.90, 4.67 }, { 62.04, 4.81 },
		{ 62.32, 5.00 }, { 62.39, 5.28 }, { 62.52, 5.49 }, { 62.51, 5.69 }, { 62.60, 6.00 }, { 62.73, 6.22 }, { 62.77, 6.43 }, { 62.81, 6.53 },
		{ 62.96, 6.68 }, { 63.06, 6.83 }, { 63.23, 7.45 }, { 63.32, 7.56 }, { 63.53, 7.69 }, { 63.64, 8.01 }, { 63.82, 8.22 }, { 63.88, 8.53 },
		{ 63.95, 8.69 }, { 63.96, 8.81 }, { 63.95, 8.88 }, { 63.85, 8.99 }, { 63.81, 9.09 }, { 63.80, 9.22 }, { 63.83, 9.35 }, { 63.97, 9.61 },
		{ 64.16, 9.76 }, { 64.44, 10.29 }, { 64.65, 10.50 }, { 64.74, 10.55 }, { 64.93, 10.58 }, { 65.04, 10.69 }, { 65.14, 11.01 },
		{ 65.13, 11.29 }, { 65.16, 11.38 }, { 65.24, 11.50 }, { 65.39, 11.60 }, { 65.49, 11.62 }, { 65.66, 11.62 }, { 65.79, 11.70 },
		{ 65.83, 11.77 }, { 65.87, 11.94 }, { 65.92, 12.04 }, { 65.99, 12.11 }, { 66.18, 12.22 }, { 66.29, 12.34 }, { 66.40, 12.58 },
		{ 66.56, 12.73 }, { 66.70, 13.00 }, { 66.84, 13.14 }, { 66.91, 13.30 }, { 67.05, 13.47 }, { 67.16, 13.85 }, { 67.28, 14.00 },
		{ 67.37, 14.06 }, { 67.52, 14.11 }, { 67.69, 14.10 }, { 67.83, 14.00 }, { 67.91, 13.85 }, { 67.92, 13.66 }, { 67.88, 13.47 },
		{ 67.83, 13.24 }, { 67.67, 12.88 }, { 67.68, 12.71 }, { 67.76, 12.65 }, { 67.84, 12.64 }, { 68.09, 12.81 }, { 68.24, 13.00 },
		{ 68.27, 13.20 }, { 68.44, 13.60 }, { 68.45, 13.75 }, { 68.53, 14.06 }, { 68.62, 14.17 }, { 68.77, 14.25 }, { 68.91, 14.39 },
		{ 69.00, 14.67 }, { 69.15, 15.02 }, { 69.16, 15.35 }, { 69.30, 15.68 }, { 69.39, 15.81 }, { 69.46, 16.09 }, { 69.45, 16.19 },
		{ 69.33, 16.39 }, { 69.32, 16.50 }, { 69.34, 16.60 }, { 69.53, 16.86 }, { 69.74, 17.42 }, { 69.74, 17.88 }, { 69.79, 18.04 },
		{ 69.99, 18.42 }, { 70.24, 18.63 }, { 70.28, 18.88 }, { 70.39, 19.07 }, { 70.41, 19.21 }, { 70.38, 19.41 }, { 70.44, 19.69 },
		{ 70.29, 20.10 }, { 70.27, 20.20 }, { 70.39, 20.60 }, { 70.38, 20.76 }, { 70.33, 20.96 }, { 70.33, 21.06 }, { 70.50, 21.60 },
		{ 70.60, 21.75 }, { 70.76, 21.86 }, { 70.81, 21.94 }, { 70.81, 22.12 }, { 70.86, 22.37 }, { 70.87, 22.60 }, { 70.97, 23.14 },
		{ 70.97, 29.33 }, { 70.89, 29.57 }, { 70.89, 29.76 }, { 70.86, 29.88 }, { 70.85, 30.16 }, { 70.72, 30.45 }, { 70.69, 30.62 },
		{ 70.62, 30.77 }, { 70.59, 31.01 }, { 70.48, 31.16 }, { 70.42, 31.20 }, { 70.25, 31.22 }, { 70.01, 31.05 }, { 69.88, 31.03 },
		{ 69.78, 31.05 }, { 69.81, 30.84 }, { 69.70, 30.88 }, { 69.67, 30.93 }, { 69.58, 30.93 }, { 69.54, 30.90 }, { 69.52, 30.76 },
		{ 69.54, 30.51 }, { 69.64, 30.23 }, { 69.63, 30.12 }, { 69.61, 30.21 }, { 69.56, 30.23 }, { 69.51, 30.16 }, { 69.44, 30.12 },
		{ 69.37, 29.95 }, { 69.30, 29.38 }, { 69.28, 29.33 }, { 69.12, 29.24 }, { 69.03, 29.06 }, { 69.03, 28.95 }, { 69.08, 28.84 },
		{ 69.11, 28.83 }, { 69.22, 28.86 }, { 69.38, 29.23 }, { 69.46, 29.35 }, { 69.59, 29.20 }, { 69.66, 29.15 }, { 69.79, 28.44 },
		{ 69.82, 28.38 }, { 69.86, 28.38 }, { 69.89, 28.17 }, { 70.07, 27.90 }, { 70.07, 27.66 }, { 69.97, 27.33 }, { 69.95, 27.35 },
		{ 69.93, 27.31 }, { 69.90, 27.10 }, { 69.94, 26.87 }, { 69.92, 26.50 }, { 69.84, 26.42 }, { 69.72, 26.20 }, { 69.69, 26.00 },
		{ 69.65, 25.96 }, { 69.59, 26.00 }, { 69.52, 25.89 }, { 69.50, 25.91 }, { 69.42, 25.84 }, { 69.37, 25.88 }, { 69.31, 25.79 },
		{ 69.22, 25.74 }, { 69.13, 25.77 }, { 69.06, 25.75 }, { 68.99, 25.80 }, { 68.87, 25.63 }, { 68.88, 25.43 }, { 68.81, 25.20 },
		{ 68.76, 25.15 }, { 68.65, 25.13 }, { 68.61, 24.95 }, { 68.56, 24.91 }, { 68.67, 24.66 }, { 68.71, 24.33 }, { 68.82, 23.93 },
		{ 68.80, 23.79 }, { 68.72, 23.73 }, { 68.69, 23.48 }, { 68.62, 23.20 }, { 68.69, 23.02 }, { 68.67, 22.85 }, { 68.73, 22.57 },
		{ 68.71, 22.41 }, { 68.82, 22.37 }, { 68.86, 22.28 }, { 68.96, 22.16 }, { 69.01, 22.02 }, { 69.26, 21.66 }, { 69.29, 21.31 },
		{ 69.22, 21.06 }, { 69.18, 21.03 }, { 69.09, 21.16 }, { 69.04, 21.07 }, { 69.10, 20.75 }, { 69.04, 20.62 }, { 69.02, 20.10 },
		{ 68.91, 20.34 }, { 68.81, 20.36 }, { 68.66, 20.24 }, { 68.54, 19.96 }, { 68.48, 20.24 }, { 68.35, 19.97 }, { 68.51, 19.04 },
		{ 68.50, 18.64 }, { 68.57, 18.44 }, { 68.54, 18.17 }, { 68.40, 18.14 }, { 68.20, 18.19 }, { 68.16, 18.17 }, { 67.97, 17.92 },
		{ 68.11, 17.32 }, { 68.04, 17.22 }, { 67.90, 16.78 }, { 67.63, 16.59 }, { 67.53, 16.43 }, { 67.51, 16.20 }, { 67.42, 16.13 },
		{ 67.20, 16.44 }, { 67.05, 16.41 }, { 66.89, 16.04 }, { 66.60, 15.67 }, { 66.49, 15.43 }, { 66.34, 15.48 }, { 66.28, 15.48 },
		{ 66.15, 15.05 }, { 66.13, 14.54 }, { 65.80, 14.65 }, { 65.70, 14.56 }, { 65.47, 14.51 }, { 65.32, 14.51 }, { 65.24, 14.38 },
		{ 65.08, 14.31 }, { 64.58, 13.64 }, { 64.47, 14.10 }, { 64.21, 14.16 }, { 64.17, 14.15 }, { 64.01, 13.96 }, { 64.09, 13.24 },
		{ 64.06, 12.98 }, { 63.96, 12.68 }, { 63.66, 12.29 }, { 63.60, 12.17 }, { 63.47, 12.22 }, { 63.29, 11.99 }, { 63.00, 12.22 },
		{ 62.91, 12.09 }, { 62.71, 12.16 }, { 62.59, 12.09 }, { 62.29, 12.31 }, { 62.23, 12.32 }, { 61.72, 12.16 }, { 61.58, 12.41 },
		{ 61.55, 12.61 }, { 61.35, 12.89 }, { 61.23, 12.84 }, { 61.14, 12.74 }, { 61.05, 12.70 }, { 61.05, 12.51 }, { 61.00, 12.25 },
		{ 60.79, 12.35 }, { 60.51, 12.59 }, { 60.42, 12.61 }, { 60.31, 12.49 }, { 60.16, 12.53 }, { 60.08, 12.48 }, { 59.96, 12.29 },
		{ 59.90, 12.14 }, { 59.90, 11.94 }, { 59.87, 11.85 }, { 59.84, 11.84 }, { 59.78, 11.90 }, { 59.71, 11.89 }, { 59.61, 11.68 },
		{ 59.56, 11.68 }, { 59.36, 11.78 }, { 59.25, 11.81 }, { 58.92, 11.67 }, { 58.89, 11.61 }, { 58.90, 11.45 }, { 58.99, 11.44 },
		{ 59.02, 11.39 }, { 59.09, 11.36 }, { 59.10, 11.32 }, { 59.09, 11.22 }, { 59.02, 11.12 }, { 58.99, 11.12 }, { 58.99, 11.18 },
		{ 58.95, 11.11 }, { 58.92, 11.20 }, { 58.87, 11.20 }, { 58.87, 10.99 }, { 58.99, 10.66 }, { 58.99, 10.52 }, { 58.86, 10.21 },
		{ 58.81, 9.99 }, { 58.81, 9.75 }, { 58.79, 9.66 }, { 58.67, 9.49 }, { 58.46, 9.11 }, { 58.13, 8.57 }, { 58.07, 8.40 }, { 57.98, 8.25 },
		{ 57.92, 7.78 }, { 57.87, 7.59 }, { 57.88, 7.22 }, { 57.84, 7.01 }, { 57.90, 6.81 }, { 57.93, 6.57 }, { 57.99, 6.46 }, { 58.09, 6.36 },
		{ 58.15, 6.27 }, { 58.25, 5.95 }, { 58.31, 5.85 }, { 58.43, 5.56 }, { 58.68, 5.35 }, { 58.84, 5.30 }, { 58.92, 5.25 }, { 59.09, 5.05 },
		{ 59.21, 5.01 }, { 59.45, 5.02 }, { 59.77, 4.92 }, { 60.00, 4.93 }, { 60.21, 4.80 }, { 60.38, 4.75 }, { 60.54, 4.64 }, { 60.78, 4.62 },
		{ 60.96, 4.51 }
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
			Web.sleep(wait);
		lastCall = System.currentTimeMillis();
	}

	/**
	 * Open Topo Data's free public API (api.opentopodata.org): at most 100 points a
	 * request and a request a second (and 1000 a day).
	 */
	static class OpenTopoData extends ElevationSource
	{
		private final String	dataset;

		OpenTopoData(String id, String name, String credit, String dataset, double resolution, double spacing)
		{
			super(id, name, credit, resolution, spacing);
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
					if (Web.tooMany(ex))
						throw new IOException("Open Topo Data's free API allows 1000 requests a day, and they're used up: try again tomorrow, or another source", ex);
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
				Web.check(progress == null || progress.done(e, lat.length));
			}
			return z;
		}
	}
}
