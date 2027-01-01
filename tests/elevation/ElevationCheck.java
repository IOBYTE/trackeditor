package utils.geo;

import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;

/**
 * Checks how fine the import's elevation data is, and what it's used for, offline
 * (made-up sources, no downloads):
 * <ul>
 * <li>each height says how far apart the data it came from has its samples: a
 * source's own, or a coarser one's where it fills in from it (ElevationSource.sample,
 * fillIn);</li>
 * <li>the finest data there is is used: where the chosen source has none, or only
 * coarser, a finer one's, and one that doesn't answer is passed over; the credit
 * names every source used (ElevationSource.finest);</li>
 * <li>a track level across (no banking) keeps its climbs and dips: each end the
 * middle of its edges' heights (EdgeHeights.level); data coarser than
 * EdgeHeights.BANKING_SPACING (5 m) isn't used for banking;</li>
 * <li>with data 5 m apart or coarser, the center line's heights are sampled too
 * (EdgeHeights.centre), which a track level across takes at both its edges.</li>
 * </ul>
 */
public class ElevationCheck
{
	private static int	failed;

	/** 25 m data everywhere: 100 m up plus the latitude */
	static final ElevationSource	COARSE	= new ElevationSource("coarse", "coarse data", 25, 8)
	{
		public boolean covers(double lat, double lon)
		{
			return true;
		}

		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress)
		{
			double[] z = new double[lat.length];
			for (int i = 0; i < z.length; i++)
				z[i] = 100 + lat[i];
			return z;
		}
	};

	/** 1 m data at every other point (200 m up plus the latitude), the coarse filling in the rest */
	static final ElevationSource	FINE	= new ElevationSource("fine", "fine data", 1, 2)
	{
		public boolean covers(double lat, double lon)
		{
			return true;
		}

		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			for (int i = 0; i < z.length; i++)
				z[i] = i % 2 == 0 ? 200 + lat[i] : Double.NaN;
			fillIn(z, lat, lon, null, COARSE);
			return z;
		}
	};

	/** 2 m data everywhere */
	static final ElevationSource	EVERYWHERE	= new ElevationSource("everywhere", "everywhere data", 2, 2)
	{
		public boolean covers(double lat, double lon)
		{
			return true;
		}

		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress)
		{
			return new double[lat.length];
		}
	};

	/** 0.5 m data, but it never answers */
	static final ElevationSource	DOWN	= new ElevationSource("down", "no answer", 0.5, 2)
	{
		public boolean covers(double lat, double lon)
		{
			return true;
		}

		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			throw new IOException("no answer");
		}
	};

	/** a hill rising north, 1 m in 10 */
	static double hill(double lat)
	{
		return (lat - 0.5) * RacewayFit.EARTH_RADIUS * Math.PI / 180 * 0.1;
	}

	static ElevationSource hillSource(String name, double resolution)
	{
		return new ElevationSource(name, name, resolution, 2)
		{
			public boolean covers(double lat, double lon)
			{
				return false;
			}

			public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress)
			{
				double[] z = new double[lat.length];
				for (int i = 0; i < z.length; i++)
					z[i] = hill(lat[i]);
				return z;
			}
		};
	}

	static final ElevationSource	HILL_FINE	= hillSource("hill, 1 m", 1), HILL_COARSE = hillSource("hill, 5 m", 5);

	/** whether a point is under the deck: 5 m either side of the circle's east point (see main) */
	static boolean underDeck(double lat, double lon)
	{
		return Math.abs(lat - 0.5) * RacewayFit.EARTH_RADIUS * Math.PI / 180 < 5 && lon > -150;
	}

	/** 25 m data on the hill, 0.2 m off it (another terrain's, a gentle step) */
	static final ElevationSource	HILL_OFF	= new ElevationSource("hill, 25 m", "hill, 25 m", 25, 8)
	{
		public boolean covers(double lat, double lon)
		{
			return true;
		}

		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress)
		{
			double[] z = new double[lat.length];
			for (int i = 0; i < z.length; i++)
				z[i] = hill(lat[i]) + 0.2;
			return z;
		}
	};

	/** 1 m data on the hill with a hole under a deck (a terrain model's), filled from HILL_OFF */
	static final ElevationSource	DECKED	= new ElevationSource("decked, 1 m", "decked", 1, 2)
	{
		public boolean covers(double lat, double lon)
		{
			return false;
		}

		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			for (int i = 0; i < z.length; i++)
				z[i] = underDeck(lat[i], lon[i]) ? Double.NaN : hill(lat[i]);
			fillIn(z, lat, lon, null, HILL_OFF);
			return z;
		}
	};

	/** the holes filled a whole grid at a time, each ring from a copy (as ElevationMap.fill was) */
	private static int fillPlainly(double[] grid, int nx, int ny)
	{
		int missing = 0;
		for (double v : grid)
			if (Double.isNaN(v))
				missing++;
		if (missing == 0 || missing == grid.length)
			return missing;
		boolean changed = true;
		while (changed)
		{
			changed = false;
			double[] next = grid.clone();
			for (int j = 0; j < ny; j++)
				for (int i = 0; i < nx; i++)
				{
					if (!Double.isNaN(grid[j * nx + i]))
						continue;
					double sum = 0;
					int count = 0;
					for (int b = Math.max(0, j - 1); b <= Math.min(ny - 1, j + 1); b++)
						for (int a = Math.max(0, i - 1); a <= Math.min(nx - 1, i + 1); a++)
							if (!Double.isNaN(grid[b * nx + a]))
							{
								sum += grid[b * nx + a];
								count++;
							}
					if (count > 0)
					{
						next[j * nx + i] = sum / count;
						changed = true;
					}
				}
			System.arraycopy(next, 0, grid, 0, grid.length);
		}
		return missing;
	}

	public static void main(String[] args) throws Exception
	{
		double[] lat = { 0.1, 0.2, 0.3, 0.4 }, lon = { -150, -150, -150, -150 };

		ElevationSource.Sampled s = FINE.sample(lat, lon, null);
		check(Arrays.equals(s.resolution, new double[] { 1, 25, 1, 25 }) && s.coarsest() == 25 && s.heights[0] == 200.1 && s.heights[1] == 100.2,
			"each height says how fine its data is: the source's own, or the coarser one it filled in from",
			"resolutions " + Arrays.toString(s.resolution) + ", the coarsest " + s.coarsest() + " m");

		ElevationSource.Sampled f = COARSE.finest(lat, lon, null, Arrays.asList(COARSE, DOWN, FINE));
		check(Arrays.equals(f.resolution, new double[] { 1, 25, 1, 25 }) && f.heights[0] == 200.1 && f.heights[1] == 100.2,
			"the finest data there is: a finer source's where it has some, the chosen one's elsewhere, one that doesn't answer passed over",
			"resolutions " + Arrays.toString(f.resolution) + ", heights " + Arrays.toString(f.heights));
		check(f.names().equals("fine, coarse") && f.credit().equals("fine data; coarse data"), "the credit names every source used, the finest first",
			"\"" + f.credit() + "\"");

		ElevationSource.Sampled none = COARSE.finest(lat, lon, null, Arrays.asList(COARSE, DOWN));
		check(none.coarsest() == 25 && none.names().equals("coarse"), "no finer data: the chosen source's", String.format(Locale.US, "%s m", none.coarsest()));

		// a finer source with all the heights: the chosen one, none of whose were used, isn't credited, but the project keeps it
		ElevationSource.Sampled better = HILL_COARSE.finest(lat, lon, null, Arrays.asList(HILL_COARSE, EVERYWHERE));
		check(better.names().equals("everywhere") && better.credit().equals("everywhere data"), "a source none of whose heights were used isn't credited",
			"\"" + better.names() + "\", \"" + better.credit() + "\"");

		// the DGT's password goes to its own hosts only
		String form = "<input name=\"password\"><form action=\"%s\">", page = "https://auth.cdd.dgterritorio.gov.pt/realms/x";
		String own = Dgt.signInAction(String.format(form, "/realms/x/login-actions/a?b=1&amp;c=2"), page), domain = Dgt.signInAction(String.format(form, "https://DGTerritorio.gov.pt/login-actions/a"), page);
		String alike = Dgt.signInAction(String.format(form, "https://evildgterritorio.gov.pt/login-actions/a"), page),
			other = Dgt.signInAction(String.format(form, "https://dgterritorio.gov.pt.example.com/login-actions/a"), page),
			bare = Dgt.signInAction(String.format(form, "http://auth.cdd.dgterritorio.gov.pt/login-actions/a"), page);
		check("https://auth.cdd.dgterritorio.gov.pt/realms/x/login-actions/a?b=1&c=2".equals(own) && domain != null && alike == null && other == null && bare == null,
			"the DGT's password goes to its own hosts over https, not one whose name ends the same", own + ", " + alike + ", " + other + ", " + bare);

		// MASE's Lombardy LIDAR: its map service's answers as it sends them, read; Monza's
		// park covered; TINITALY the best source there (an elevation map's), MASE's
		// finer for the edges (finest)
		double got = ElevationSource.maseHeight("@2 Stretched value;Pixel Value;objectid;count; 183;183;184;243213157; @3 Stretched value;Pixel Value; 27;183.115997; ");
		double noData = ElevationSource.maseHeight("@2 Pixel Value; NoData; @3 Pixel Value; NoData; ");
		double outside = ElevationSource.maseHeight("");
		check(got == 183.115997 && Double.isNaN(noData) && Double.isNaN(outside), "MASE LiDAR: the terrain model's height read from its answer, none where it says NoData",
			String.format(Locale.US, "%s, %s, %s", got, noData, outside));
		ElevationSource m = ElevationSource.MASE_LOMBARDY;
		boolean covers = m.covers(45.6189, 9.2812) && m.covers(45.4642, 9.19) && !m.covers(45.07, 7.69) && !m.covers(44.49, 11.34) && !m.covers(46.0, 8.95);
		int tinitaly = ElevationSource.ALL.indexOf(ElevationSource.TINITALY), mase = ElevationSource.ALL.indexOf(m);
		check(covers && ElevationSource.best(45.6189, 9.2812) == ElevationSource.TINITALY && mase > tinitaly && m.resolution < ElevationSource.TINITALY.resolution
			&& m.asksNothing(), "MASE LiDAR: covers Monza and Milan (not Turin, Bologna or Lugano); TINITALY the best source there, MASE's finer for the edges",
			"covers " + covers + ", best at Monza " + ElevationSource.best(45.6189, 9.2812).name);

		double[][] level = EdgeHeights.level(new double[] { 10, 12 }, new double[] { 11, 16 });
		check(Arrays.equals(level[0], new double[] { 10.5, 14 }) && Arrays.equals(level[1], level[0]),
			"level across (no banking): each end the middle of its edges, the climb kept", Arrays.toString(level[0]));
		check(EdgeHeights.BANKING_SPACING == 5, "data coarser than 5 m isn't used for banking (at 5 m, the user's choice)", "");

		// a circle 200 m round, 12 m wide, on a hill rising north: the edges' heights
		// differ by the hill's slope across the track, the center line's between them
		int n = 100;
		double[] x = new double[n], y = new double[n], wr = new double[n], wl = new double[n];
		for (int i = 0; i < n; i++)
		{
			double t = 2 * Math.PI * i / n;
			x[i] = 32 * Math.cos(t);
			y[i] = 32 * Math.sin(t);
			wr[i] = wl[i] = 6;
		}
		// (in the Pacific, where no real source finer than these covers: nothing is downloaded)
		RacewayFit fit = RacewayFit.exact(0.5, -150);
		EdgeHeights fine = EdgeHeights.edges(x, y, wr, wl, null, fit, 0.5, 0, HILL_FINE, null);
		EdgeHeights coarse = EdgeHeights.edges(x, y, wr, wl, null, fit, 0.5, 0, HILL_COARSE, null);
		RacewayImport imported = new RacewayImport(false);
		String nothing = imported.projectSource();
		imported.heights = fine;
		imported.heightsSource = "everywhere";
		imported.heightsAsked = HILL_COARSE;
		String both = imported.projectSource();
		imported.heightsSource = HILL_COARSE.name;
		check(nothing == null && both.equals("everywhere, hill, 5 m") && imported.projectSource().equals("hill, 5 m"),
			"the project keeps the source chosen with the ones the heights came from", nothing + "; " + both + "; " + imported.projectSource());
		double worst = 0, banked = 0;
		for (int i = 0; i < n; i++)
		{
			double[] ll = fit.mapToLatLon(x[i], y[i]);
			worst = Math.max(worst, Math.abs(coarse.centre[i] - hill(ll[0])));
			banked = Math.max(banked, Math.abs(coarse.left[i] - coarse.right[i]));
		}
		check(fine.centre == null && coarse.centre != null && worst < 1e-6 && banked > 0.1,
			"data 5 m apart or coarser: the center line's heights sampled too (finer: not)",
			String.format(Locale.US, "the center line's within %.1g m of the hill's there; the edges differ by up to %.2f m", worst, banked));

		// a bridge whose deck the 1 m data has a hole under, filled from 25 m data a
		// gentle step off: the bridge's span takes in the filled points, and the heights
		// straightened across them, they aren't counted (recount)
		EdgeHeights decked = EdgeHeights.edges(x, y, wr, wl, null, fit, 0.5, 0, DECKED, null);
		double[] at = EdgeHeights.along(x, y, null), z = new double[n];
		for (int i = 0; i < n; i++)
			z[i] = (decked.left[i] + decked.right[i]) / 2;
		int[] plain = EdgeHeights.bridgeSpan(z, at, 0, 0, false), span = EdgeHeights.bridgeSpan(z, at, 0, 0, false, decked.resolutions);
		boolean covered = span != null;
		boolean[] replaced = new boolean[n];
		if (covered)
			for (int i = (span[0] + 1) % n; i != span[1]; i = (i + 1) % n)
				replaced[i] = true;
		int under = 0;
		for (int i = 0; i < n; i++)
			if (decked.resolutions[i] > 1)
			{
				under++;
				covered &= replaced[i];
			}
		double before = decked.resolution;
		decked.recount(replaced);
		check(before == 25 && plain == null && under > 0 && covered && decked.resolution == 1,
			"a bridge: the points filled from coarser data under its deck taken into its span, and not counted once straightened",
			String.format(Locale.US, "%d points filled, the data %s m apart before and %s m after, the span %s (without the data's spacings: %s)", under, before,
				decked.resolution, span == null ? "none" : span[0] + " to " + span[1], plain == null ? "none" : plain[0] + " to " + plain[1]));

		// the map's holes filled ring by ring: as filling them a whole grid at a time does, to the last bit, and soon
		java.util.Random random = new java.util.Random(7);
		int differ = 0;
		for (int round = 0; round < 60; round++)
		{
			int w = 2 + random.nextInt(40), h = 2 + random.nextInt(40);
			double[] grid = new double[w * h];
			double empty = random.nextDouble();
			int x0 = random.nextInt(w), y0 = random.nextInt(h);
			for (int i = 0; i < grid.length; i++)
				grid[i] = random.nextDouble() < empty * 0.2 || i % w > x0 && i / w >= y0 ? Double.NaN : 100 * random.nextDouble();
			double[] plainly = grid.clone();
			int had = ElevationMap.fill(grid, w, h);
			if (had != fillPlainly(plainly, w, h) || !Arrays.equals(grid, plainly))
				differ++;
		}
		double[] sea = new double[3000 * 3000];
		for (int i = 0; i < sea.length; i++)
			sea[i] = i % 3000 < 1500 ? Double.NaN : 5;
		long began = System.currentTimeMillis();
		int empty = ElevationMap.fill(sea, 3000, 3000);
		long took = System.currentTimeMillis() - began;
		check(differ == 0 && empty == 1500 * 3000 && sea[0] == 5 && took < 5000, "the map's holes filled as before, and soon",
			differ + " of 60 differ; half of 3000 by 3000 in " + took + " ms");
		Thread.currentThread().interrupt();
		String stopped;
		try
		{
			ElevationMap.fill(new double[] { 1, Double.NaN, Double.NaN, Double.NaN }, 2, 2);
			stopped = "went on";
		}
		catch (IOException e)
		{
			stopped = Web.isCancelled(e) ? "stopped" : e.toString();
		}
		Thread.interrupted();
		check(stopped.equals("stopped"), "filling them can be stopped", stopped);

		// Norway's model: its circuits and towns near its borders, not its neighbors'
		double[][] norway = { { 59.367, 11.263 }, { 59.13, 11.39 }, { 59.21, 10.94 }, { 60.70, 11.89 }, { 66.43, 14.42 }, { 61.31, 12.26 }, { 69.73, 30.05 },
			{ 58.97, 5.73 }, { 68.23, 14.56 }, { 59.91, 10.75 }, { 63.43, 10.40 }, { 69.47, 25.5 } };
		double[][] beside = { { 63.40, 13.08 }, { 63.18, 14.64 }, { 67.86, 20.23 }, { 58.94, 11.17 }, { 59.65, 12.59 }, { 66.50, 25.73 }, { 57.73, 10.58 }, { 69.40, 30.9 } };
		int out = 0, in = 0;
		for (double[] p : norway)
			if (!ElevationSource.NORWAY.covers(p[0], p[1]) || ElevationSource.best(p[0], p[1]) != ElevationSource.NORWAY)
				out++;
		for (double[] p : beside)
			if (ElevationSource.NORWAY.covers(p[0], p[1]))
				in++;
		check(out == 0 && in == 0, "Norway's model covers Rudskogen, Halden, the Valerbanen, Kirkenes, not Are, Kiruna, Stromstad or Skagen", out + " left out, " + in + " taken in");

		// each source found by a short id that doesn't change with its name (a command file's)
		java.util.Set<String> ids = new java.util.HashSet<String>();
		StringBuilder wrong = new StringBuilder();
		for (ElevationSource source : ElevationSource.ALL)
		{
			boolean ok = source.id.matches("[a-z0-9]+(-[a-z0-9]+)*") && ids.add(source.id) && ElevationSource.find(source.id) == source
				&& ElevationSource.find(source.id.toUpperCase(Locale.ROOT)) == source && ElevationSource.find(source.name) == source;
			if (!ok)
				wrong.append(wrong.length() == 0 ? "" : "; ").append(source.id).append(" (").append(source.name).append(")");
		}
		check(wrong.length() == 0 && ElevationSource.find("usgs-3dep") == ElevationSource.USGS && ElevationSource.find("none") == null
			&& ElevationSource.find(null) == null && COARSE.id.equals("coarse") && HILL_OFF.id.equals("hill-25-m"),
			"each source found by its own short id (lower case, hyphens) and by its name; a made-up one's id from its name",
			wrong.length() == 0 ? ElevationSource.ALL.size() + " sources, ids " + String.join(", ", ids) : "wrong: " + wrong);

		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
