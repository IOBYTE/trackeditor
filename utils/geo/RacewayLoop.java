package utils.geo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A track's center line from OpenStreetMap's raceway, for importing a track: the
 * main circuit's ways (Raceways.mainCircuit) chained into one
 * closed loop, the way cars go round it when the ways' one-way tags say, its width
 * from their width tags, else a width given. Points are in meters east (x) and
 * north (y) of a reference, a few meters apart, as TrackFitter takes them.
 */
public final class RacewayLoop
{
	/** how far apart the loop's points are, m */
	public static final double	SPACING		= 2;
	/** how far each side of a change in OpenStreetMap's width it blends by default (setWidthBlend), m */
	public static final double	WIDTH_BLEND	= 20;
	/** how near two ways' ends must be to join, m: OpenStreetMap's ways share their end nodes */
	public static final double	JOIN		= 0.5;
	/**
	 * how near a line the loop must keep to be made straight there, m (straighten):
	 * by default 0, none, the loop as OpenStreetMap has it
	 */
	public static final double	STRAIGHTEN	= 0;
	/** how long a straight must be to be made one, m */
	public static final double	MIN_STRAIGHT	= 50;
	/** how far the ends of a straight ease into it, m */
	public static final double	EASE		= 10;

	/** the reference the points are east and north of */
	public final double			lat0, lon0;
	/** the points: east and north of the reference, m */
	public final double[]		x, y;
	/** the width at each point, m */
	public final double[]		width;
	/** whether each point's width came from a way's width tag */
	public final boolean[]		tagged;
	/** whether the ways' one-way tags said which way round it goes */
	public final boolean		directed;
	/** the name most of the loop's ways have, or null */
	public final String			name;

	private final double		kx, ky;

	/** CSR, experimental: the track surface's outline (Raceways.Outline), its pieces x1, y1, x2, y2 in meters, by grid cell; null for none */
	private Map<Long, List<double[]>>	outline;
	/** the half widths to the right and left of each point (halfWidths), worked out when first asked for */
	private double[][]					halves;
	/** how many points have both edges from the outline (halfWidths) */
	private int							outlined;
	/** the loop's pieces by grid cell (crossesLoop), worked out when first asked for */
	private Map<Long, List<Integer>>	loopGrid;
	/** the center line as a smoothing spline (build's spline), the points on it, or null when there's none */
	private SmoothingSpline.Curve		centre;
	/** how far along centre each point is, m */
	private double[]					along;
	/** the outline's edges as smoothing splines (setOutlines' spline), or null when there are none */
	private List<SmoothingSpline.Curve>	edgeCurves;
	/** where rays meet them (edge) */
	private SmoothingSpline.Index		edgeIndex;
	/** the splines' tolerance, m (0 for none) */
	private double						splineTolerance;
	/** a fixed-width track's width all round, m (setFixedWidth), or 0 */
	private double						oneWidth;
	/** of the points its width was taken from, how many had a width tag and how many the outline's width */
	private int							fixedFromTags, fixedFromOutline;
	/** the pit lanes' lines, x and y (m), or null for none (setPitLanes) */
	private List<double[][]>			pitLanes;
	/** for each point, whether the outline gave both its edges (halfWidths) */
	private boolean[]					outlinedAt;
	/** the outline and its splines' tolerance setOutlines last had (roundTight measures again to them), or null */
	private List<Raceways.Outline>		outlineLines;
	private double						outlineSpline;
	/** how far each side of a change in OpenStreetMap's width the width blends from one to the other, m (setWidthBlend), 0 for a step */
	private double						widthBlend;

	/** the outline's grid cells' size, m */
	private static final double	CELL			= 25;
	/** how far out from the center line an edge of the outline is looked for, m */
	public static final double	MAX_HALF		= 30;
	/** how near the center line an edge of the outline can be, m: a nearer one is an island or a mistake */
	public static final double	MIN_HALF		= 1.5;
	/** how far a half width can be from those around it (OUTLIER_SPAN) and be used, m: more is a gap in the outline, a pit lane's or another road's */
	public static final double	OUTLIER			= 2.5;
	/** how far either way along the loop the half widths an outlier is checked against go, m */
	public static final double	OUTLIER_SPAN	= 15;
	/** how long a gap in the outline's edges can be and have them carried across it, m; a longer one has half the width */
	public static final double	GAP				= 60;
	/** how much more than its inside half width roundTight makes a tight place's radius, m */
	public static final double	TIGHT_MARGIN	= 2;
	/** how many times at most roundTight smooths the tight places */
	private static final int	TIGHT_ROUNDS	= 2000;
	/** how many points either side of a tight place roundTight may smooth */
	private static final int	TIGHT_REACH		= 10;

	private RacewayLoop(double lat0, double lon0, double[] x, double[] y, double[] width, boolean[] tagged, boolean directed, String name)
	{
		this.lat0 = lat0;
		this.lon0 = lon0;
		this.x = x;
		this.y = y;
		this.width = width;
		this.tagged = tagged;
		this.directed = directed;
		this.name = name;
		ky = RacewayFit.EARTH_RADIUS * Math.PI / 180;
		kx = ky * Math.cos(Math.toRadians(lat0));
	}

	/** @return latitude and longitude of a point east and north of the reference, m */
	public double[] latLon(double east, double north)
	{
		return new double[] { lat0 + north / ky, lon0 + east / kx };
	}

	/** @return east and north of the reference, m, of a latitude and longitude */
	public double[] xy(double lat, double lon)
	{
		return new double[] { (lon - lon0) * kx, (lat - lat0) * ky };
	}

	public int size()
	{
		return x.length;
	}

	/** @return how long the loop is, m */
	public double length()
	{
		double l = 0;
		for (int i = 0; i < x.length; i++)
			l += Math.hypot(x[(i + 1) % x.length] - x[i], y[(i + 1) % x.length] - y[i]);
		return l;
	}

	/** @return the point nearest (east, north), m */
	public int nearest(double east, double north)
	{
		int best = 0;
		double d = Double.MAX_VALUE;
		for (int i = 0; i < x.length; i++)
		{
			double e = Math.hypot(x[i] - east, y[i] - north);
			if (e < d)
			{
				d = e;
				best = i;
			}
		}
		return best;
	}

	/**
	 * @return the middle of the longest straight: where a start line usually is,
	 *         on the pit straight (often, not always). Straight is where the line
	 *         strays less than half a meter from the chord 40 m either side.
	 */
	public int longestStraightMiddle()
	{
		int n = x.length;
		int w = Math.max(2, (int) Math.round(40 / SPACING));
		boolean[] straight = new boolean[n];
		for (int i = 0; i < n; i++)
		{
			int a = (i - w + n) % n, b = (i + w) % n;
			double dx = x[b] - x[a], dy = y[b] - y[a], lg = Math.hypot(dx, dy);
			double worst = 0;
			for (int k = -w + 1; k < w && lg > 0; k++)
			{
				int j = ((i + k) % n + n) % n;
				worst = Math.max(worst, Math.abs((x[j] - x[a]) * dy - (y[j] - y[a]) * dx) / lg);
			}
			straight[i] = lg > 0 && worst < 0.5;
		}
		// the longest run of straight points, round the loop
		int bestStart = 0, bestLength = 0;
		int first = 0;
		while (first < n && straight[first])
			first++;
		if (first == n)
			return 0;
		for (int k = 1, run = 0, runStart = 0; k <= n; k++)
		{
			int i = (first + k) % n;
			if (straight[i])
			{
				if (run == 0)
					runStart = i;
				run++;
				if (run > bestLength)
				{
					bestLength = run;
					bestStart = runStart;
				}
			}
			else
				run = 0;
		}
		return (bestStart + bestLength / 2) % n;
	}

	/**
	 * CSR, experimental: the track surface's outline, where OpenStreetMap maps it
	 * (area:highway=raceway), for the edges: each point's half widths to the right
	 * and left are as far as the outline is from it, square to the loop, where that
	 * is near enough and like its neighbours'. Fallback outlines (areas mapped the
	 * older way, Raceways.Outline.fallback) give the edges only where the others
	 * give none on that side, see addFallbacks.
	 */
	public void setOutlines(List<Raceways.Outline> lines)
	{
		setOutlines(lines, 0);
	}

	/**
	 * @param spline how far the outline may be from its points, m, as smoothing
	 *            splines through them (SmoothingSpline: the least bending within
	 *            that, sharp corners kept, such as where a pit exit merges); 0 for its
	 *            straight lines between them
	 */
	public void setOutlines(List<Raceways.Outline> lines, double spline)
	{
		outlineLines = lines;
		outlineSpline = spline;
		halves = null;
		outline = null;
		edgeCurves = null;
		edgeIndex = null;
		if (lines == null || lines.isEmpty())
			return;
		outline = new HashMap<Long, List<double[]>>();
		if (spline > 0)
		{
			edgeCurves = new ArrayList<SmoothingSpline.Curve>();
			splineTolerance = spline;
		}
		List<Raceways.Outline> fallbacks = new ArrayList<Raceways.Outline>();
		for (Raceways.Outline line : lines)
		{
			if (line.fallback)
			{
				fallbacks.add(line);
				continue;
			}
			int n = line.lat.length;
			double[] px = new double[n], py = new double[n];
			for (int i = 0; i < n; i++)
			{
				double[] a = xy(line.lat[i], line.lon[i]);
				px[i] = a[0];
				py[i] = a[1];
			}
			boolean closed = n > 2 && Math.hypot(px[0] - px[n - 1], py[0] - py[n - 1]) < 0.01;
			if (spline > 0 && n > 2)
				// the edges: the line without its pieces across the loop (where two areas
				// meet across the track), each run smoothed on its own, its ends held
				for (double[][] run : edgeRuns(px, py, closed))
				{
					SmoothingSpline.Curve curve = SmoothingSpline.fit(run[0], run[1], run[2][0] > 0, spline);
					edgeCurves.add(curve);
					double[] cx = curve.x, cy = curve.y;
					if (run[2][0] > 0)
					{
						// round to the first sample again
						cx = java.util.Arrays.copyOf(cx, cx.length + 1);
						cy = java.util.Arrays.copyOf(cy, cy.length + 1);
						cx[cx.length - 1] = cx[0];
						cy[cy.length - 1] = cy[0];
					}
					addOutline(cx, cy);
				}
			else
				addOutline(px, py);
		}
		if (edgeCurves != null)
			edgeIndex = new SmoothingSpline.Index(edgeCurves);
		if (!fallbacks.isEmpty())
		{
			addFallbacks(fallbacks, spline);
			if (edgeCurves != null)
				edgeIndex = new SmoothingSpline.Index(edgeCurves);
		}
		if (pitLanes != null && !outline.isEmpty() && addRoadEdges(spline) && edgeCurves != null)
			edgeIndex = new SmoothingSpline.Index(edgeCurves);
		if (outline.isEmpty())
		{
			// nothing near the loop: as without an outline
			outline = null;
			edgeCurves = null;
			edgeIndex = null;
		}
		halves = null;
	}

	/** how far apart a fallback outline's ring is looked at (addFallbacks), m */
	private static final double	FALLBACK_STEP	= 1;
	/** how long a fallback outline's edge must be to be used (addFallbacks), m */
	private static final double	FALLBACK_RUN	= 5;

	/**
	 * Adds the fallback outlines' edges (areas mapped the older way, as Salzburgring's
	 * chicane is) to the outline: of each area's ring, a metre apart, the points that
	 * are, for the loop's point nearest them (no further than MAX_HALF, no nearer than
	 * MIN_HALF), on a side the outline gives no edge on (as halfWidths finds them, gaps
	 * it carries across included), and in an area round that loop point; their runs
	 * at least FALLBACK_RUN long are the edges, each a smoothing spline on its own
	 * when spline > 0. So an area that also covers a stretch the outline gives edges
	 * for (the start straight, the pits) adds nothing there.
	 */
	private void addFallbacks(List<Raceways.Outline> areas, double spline)
	{
		int n = x.length;
		if (n < 3)
			return;
		double[][] found = foundHalfWidths();
		double[] tx = new double[n], ty = new double[n];
		for (int i = 0; i < n; i++)
		{
			double ax = x[(i + 1) % n] - x[(i - 1 + n) % n], ay = y[(i + 1) % n] - y[(i - 1 + n) % n];
			if (centre != null)
			{
				double[] t = centre.tangent(along[i]);
				ax = t[0];
				ay = t[1];
			}
			double lg = Math.hypot(ax, ay);
			tx[i] = lg < 1e-9 ? 0 : ax / lg;
			ty[i] = lg < 1e-9 ? 0 : ay / lg;
		}
		loopGrid();
		for (Raceways.Outline area : areas)
		{
			int m = area.lat.length;
			double[] px = new double[m], py = new double[m];
			for (int i = 0; i < m; i++)
			{
				double[] a = xy(area.lat[i], area.lon[i]);
				px[i] = a[0];
				py[i] = a[1];
			}
			// the ring a metre apart at most
			List<double[]> ring = new ArrayList<double[]>();
			for (int i = 0; i + 1 < m; i++)
			{
				int steps = Math.max(1, (int) Math.ceil(Math.hypot(px[i + 1] - px[i], py[i + 1] - py[i]) / FALLBACK_STEP));
				for (int s = 0; s < steps; s++)
					ring.add(new double[] { px[i] + (px[i + 1] - px[i]) * s / steps, py[i] + (py[i + 1] - py[i]) * s / steps });
			}
			int r = ring.size();
			boolean[] keep = new boolean[r];
			int kept = 0;
			for (int j = 0; j < r; j++)
			{
				double sx = ring.get(j)[0], sy = ring.get(j)[1];
				int i = nearestPoint(sx, sy);
				if (i < 0)
					continue;
				double d = Math.hypot(sx - x[i], sy - y[i]);
				if (d < MIN_HALF || d > MAX_HALF)
					continue;
				// right of the loop: (ty, -tx), as halfWidths looks
				int side = (sx - x[i]) * ty[i] - (sy - y[i]) * tx[i] > 0 ? 0 : 1;
				if (Double.isNaN(found[side][i]) && inside(px, py, x[i], y[i]))
				{
					keep[j] = true;
					kept++;
				}
			}
			if (kept == 0)
				continue;
			if (kept == r)
			{
				addFallbackRun(ring, 0, r, true, spline);
				continue;
			}
			// the runs, round the ring from a point not kept
			int start = 0;
			while (keep[start])
				start++;
			for (int k = 1; k <= r; k++)
			{
				int j = (start + k) % r;
				if (!keep[j])
					continue;
				int len = 0;
				while (keep[(j + len) % r])
					len++;
				addFallbackRun(ring, j, len, false, spline);
				k += len;
			}
		}
	}

	/** adds len points of the ring from the from'th (round it) as a fallback outline's edge, when long enough */
	private void addFallbackRun(List<double[]> ring, int from, int len, boolean closed, double spline)
	{
		if ((len - 1) * FALLBACK_STEP < FALLBACK_RUN && !closed)
			return;
		int r = ring.size(), count = closed ? len + 1 : len;
		double[] rx = new double[count], ry = new double[count];
		for (int k = 0; k < count; k++)
		{
			double[] p = ring.get((from + k) % r);
			rx[k] = p[0];
			ry[k] = p[1];
		}
		if (spline > 0)
		{
			SmoothingSpline.Curve curve = SmoothingSpline.fit(rx, ry, closed, spline);
			edgeCurves.add(curve);
			double[] cx = curve.x, cy = curve.y;
			if (closed)
			{
				cx = java.util.Arrays.copyOf(cx, cx.length + 1);
				cy = java.util.Arrays.copyOf(cy, cy.length + 1);
				cx[cx.length - 1] = cx[0];
				cy[cy.length - 1] = cy[0];
			}
			addOutline(cx, cy);
		}
		else
			addOutline(rx, ry);
	}

	/** @return the loop's point nearest (px, py) within MAX_HALF (about: its pieces' ends in the grid cells around), or -1 */
	private int nearestPoint(double px, double py)
	{
		int n = x.length, best = -1;
		double bestD = MAX_HALF * MAX_HALF;
		for (long cx = cell(px - MAX_HALF); cx <= cell(px + MAX_HALF); cx++)
			for (long cy = cell(py - MAX_HALF); cy <= cell(py + MAX_HALF); cy++)
			{
				List<Integer> near = loopGrid.get(key(cx, cy));
				if (near == null)
					continue;
				for (int i : near)
					for (int k = 0; k < 2; k++)
					{
						int p = (i + k) % n;
						double d = (x[p] - px) * (x[p] - px) + (y[p] - py) * (y[p] - py);
						if (d <= bestD)
						{
							bestD = d;
							best = p;
						}
					}
			}
		return best;
	}

	/** @return whether (qx, qy) is inside the ring px, py */
	private static boolean inside(double[] px, double[] py, double qx, double qy)
	{
		boolean in = false;
		for (int i = 0, j = px.length - 1; i < px.length; j = i++)
			if ((py[i] > qy) != (py[j] > qy) && qx < px[j] + (qy - py[j]) * (px[i] - px[j]) / (py[i] - py[j]))
				in = !in;
		return in;
	}

	/**
	 * Makes the track a fixed width: the same each side all round, the width most of
	 * it has (oneWidth), its edges the center line's either side. Each point's width is
	 * its way's width tag, else the outline's width there (its surface's edges, measured
	 * as a variable-width track's are), else the default; the track keeps no outline
	 * (an outline's edges are a variable-width track's).
	 *
	 * @param lines the outline (as setOutlines), or null for none
	 * @param spline the outline's splines' tolerance (as setOutlines)
	 */
	public void setFixedWidth(List<Raceways.Outline> lines, double spline)
	{
		oneWidth = 0;
		setOutlines(lines, spline);
		double[][] measured = halfWidths();
		int n = width.length;
		double[] w = new double[n];
		fixedFromTags = 0;
		fixedFromOutline = 0;
		for (int i = 0; i < n; i++)
		{
			if (tagged[i])
			{
				w[i] = width[i];
				fixedFromTags++;
			}
			else if (outlinedAt != null && outlinedAt[i])
			{
				w[i] = measured[0][i] + measured[1][i];
				fixedFromOutline++;
			}
			else
				w[i] = width[i];
		}
		setOutlines(null, 0);
		java.util.Arrays.sort(w);
		// (to 0.1 m, as the fitter gives a track's width)
		oneWidth = n == 0 ? 0 : Math.round(w[n / 2] * 10) / 10.0;
		halves = null;
	}

	/** @return of the points a fixed-width track's width was taken from (setFixedWidth), how many had a width tag and how many the outline's width */
	public int[] fixedWidthFrom()
	{
		return new int[] { fixedFromTags, fixedFromOutline };
	}

	/** @return the width a fixed-width track is all round (setFixedWidth), m, or 0 for none */
	public double fixedWidth()
	{
		return oneWidth;
	}

	/** @return the center line as a smoothing spline, its points on it (build's spline), or null when there's none */
	public SmoothingSpline.Curve centreSpline()
	{
		return centre;
	}

	/** @return how far along the center line's spline each point is, m, or null when there's none */
	public double[] alongSpline()
	{
		return along;
	}

	/** @return the outline's edges as smoothing splines (setOutlines' spline), or null when there are none */
	public List<SmoothingSpline.Curve> edgeSplines()
	{
		return edgeCurves;
	}

	/**
	 * @param start the point the track starts at
	 * @return the center line's spline as the importer's data has it (data's start):
	 *         from the start, the way the track goes; null when there's no spline
	 */
	public utils.TrackFitter.CentreLine centreLine(final int start)
	{
		if (centre == null)
			return null;
		final SmoothingSpline.Curve curve = centre;
		final double total = curve.length(), from = along[start];
		final int n = x.length;
		final double[] data = new double[n];
		for (int k = 0; k < n; k++)
		{
			int i = (start + k) % n;
			double d = along[i] - from;
			data[k] = k == 0 ? 0 : ((d % total) + total) % total;
		}
		return new utils.TrackFitter.CentreLine()
		{
			private double on(double s)
			{
				return from + s;
			}

			public double length()
			{
				return total;
			}

			public double[] at(double s)
			{
				return curve.at(on(s));
			}

			public double[] tangent(double s)
			{
				return curve.tangent(on(s));
			}

			public double[] dataAlong()
			{
				return data.clone();
			}
		};
	}

	/** @return how far the splines may be from OpenStreetMap's points, m; 0 when there are none */
	public double splineTolerance()
	{
		return centre != null || edgeCurves != null ? splineTolerance : 0;
	}

	/**
	 * @param lines the outline's lines, x and y (m)
	 * @param cx the center line's points, x (m), round
	 * @param cy and y
	 * @param spline how far the splines may be from the lines' points, m
	 * @return the outline's edges as smoothing splines, as setOutlines makes them: the
	 *         lines without their pieces across the center line, each run on its own
	 */
	public static List<SmoothingSpline.Curve> edgeSplines(List<double[][]> lines, double[] cx, double[] cy, double spline)
	{
		RacewayLoop centre = new RacewayLoop(0, 0, cx, cy, new double[cx.length], new boolean[cx.length], false, null);
		List<SmoothingSpline.Curve> curves = new ArrayList<SmoothingSpline.Curve>();
		for (double[][] line : lines)
		{
			int n = line.length;
			if (n < 2)
				continue;
			double[] px = new double[n], py = new double[n];
			for (int i = 0; i < n; i++)
			{
				px[i] = line[i][0];
				py[i] = line[i][1];
			}
			boolean closed = n > 2 && Math.hypot(px[0] - px[n - 1], py[0] - py[n - 1]) < 0.01;
			for (double[][] run : centre.edgeRuns(px, py, closed))
				curves.add(SmoothingSpline.fit(run[0], run[1], run[2][0] > 0, spline));
		}
		return curves;
	}

	/** adds a line's pieces to the outline's grid */
	private void addOutline(double[] px, double[] py)
	{
		for (int i = 0; i + 1 < px.length; i++)
		{
			double[] piece = { px[i], py[i], px[i + 1], py[i + 1] };
			for (long cx = cell(Math.min(px[i], px[i + 1])); cx <= cell(Math.max(px[i], px[i + 1])); cx++)
				for (long cy = cell(Math.min(py[i], py[i + 1])); cy <= cell(Math.max(py[i], py[i + 1])); cy++)
					outline.computeIfAbsent(key(cx, cy), k -> new ArrayList<double[]>()).add(piece);
		}
	}

	/**
	 * @return the line's runs between its pieces that cross the loop (not edges: a
	 *         line across the track, where two areas meet): x, y, and whether the run
	 *         is the whole closed line ({1}) or not ({0})
	 */
	private List<double[][]> edgeRuns(double[] px, double[] py, boolean closed)
	{
		int n = px.length, pieces = n - 1;
		boolean[] across = new boolean[pieces];
		boolean any = false;
		for (int i = 0; i < pieces; i++)
			any |= across[i] = crossesLoop(px[i], py[i], px[i + 1], py[i + 1]);
		List<double[][]> runs = new ArrayList<double[][]>();
		if (!any)
		{
			double[] rx = closed ? java.util.Arrays.copyOf(px, n - 1) : px, ry = closed ? java.util.Arrays.copyOf(py, n - 1) : py;
			runs.add(new double[][] { rx, ry, { closed ? 1 : 0 } });
			return runs;
		}
		// for a closed line, the runs start after a piece across, and may go round past its end
		int first = 0;
		if (closed)
			while (!across[first])
				first++;
		List<double[]> run = new ArrayList<double[]>();
		int count = closed ? pieces : pieces;
		int start = closed ? first + 1 : 0;
		if (!closed)
			run.add(new double[] { px[0], py[0] });
		else
			run.add(new double[] { px[start % pieces], py[start % pieces] });
		for (int k = 0; k < count; k++)
		{
			int i = (start + k) % pieces;
			if (across[i])
			{
				if (run.size() >= 2)
					runs.add(toRun(run));
				run = new ArrayList<double[]>();
				run.add(new double[] { px[i + 1], py[i + 1] });
				continue;
			}
			run.add(new double[] { px[i + 1], py[i + 1] });
		}
		if (run.size() >= 2)
			runs.add(toRun(run));
		return runs;
	}

	private static double[][] toRun(List<double[]> run)
	{
		double[] x = new double[run.size()], y = new double[run.size()];
		for (int i = 0; i < x.length; i++)
		{
			x[i] = run.get(i)[0];
			y[i] = run.get(i)[1];
		}
		return new double[][] { x, y, { 0 } };
	}

	/**
	 * how far past a piece's ends the loop's center line may be for the piece still to
	 * be across the track (crossesLoop), m: a line where two areas meet, drawn through a
	 * point on the center line, is two pieces that end there, and the test for the
	 * crossing can miss it at both
	 */
	private static final double	SEAM_REACH	= 0.5;

	/**
	 * @return whether the piece from (ax, ay) to (bx, by) crosses the loop's center
	 *         line, or would if it went on SEAM_REACH past either end (no road's edge
	 *         is that near its middle)
	 */
	private boolean crossesLoop(double ax, double ay, double bx, double by)
	{
		double length = Math.hypot(bx - ax, by - ay);
		if (length > 0)
		{
			double ux = (bx - ax) / length * SEAM_REACH, uy = (by - ay) / length * SEAM_REACH;
			ax -= ux;
			ay -= uy;
			bx += ux;
			by += uy;
		}
		int n = x.length;
		loopGrid();
		for (long cx = cell(Math.min(ax, bx)); cx <= cell(Math.max(ax, bx)); cx++)
			for (long cy = cell(Math.min(ay, by)); cy <= cell(Math.max(ay, by)); cy++)
			{
				List<Integer> near = loopGrid.get(key(cx, cy));
				if (near == null)
					continue;
				for (int i : near)
				{
					int j = (i + 1) % n;
					double ex = x[j] - x[i], ey = y[j] - y[i], dx = bx - ax, dy = by - ay;
					double denom = dx * ey - dy * ex;
					if (Math.abs(denom) < 1e-12)
						continue;
					double qx = x[i] - ax, qy = y[i] - ay;
					double t = (qx * ey - qy * ex) / denom, u = (qx * dy - qy * dx) / denom;
					// (u a hair past either end of the loop's piece: a line through one of
					// the loop's points exactly can be rounded off both pieces that meet there)
					if (t >= 0 && t <= 1 && u >= -1e-9 && u <= 1 + 1e-9)
						return true;
				}
			}
		return false;
	}

	/**
	 * @return where the center line turns tighter than the road is wide: its radius
	 *         (through the points two either side) less than its inside half width
	 *         (halfWidths), where the inside edge folds over (the segments' sides
	 *         cross); each place its first and last point, round the loop from point 0
	 */
	public List<int[]> tightPlaces()
	{
		boolean[] tight = tight(x, y, halfWidths(), 0);
		int n = x.length;
		List<int[]> places = new ArrayList<int[]>();
		int first = -1;
		for (int i = 0; i < n && first < 0; i++)
			if (!tight[i])
				first = i;
		if (first < 0)
		{
			if (n > 0)
				places.add(new int[] { 0, n - 1 });
			return places;
		}
		for (int k = 1; k <= n; k++)
		{
			int i = (first + k) % n;
			if (!tight[i])
				continue;
			int len = 0;
			while (tight[(i + len) % n])
				len++;
			places.add(new int[] { i, (i + len - 1) % n });
			k += len;
		}
		java.util.Collections.sort(places, (a, b) -> Integer.compare(a[0], b[0]));
		return places;
	}

	/** @return which of the points x, y are where the line turns tighter than the inside half width (halves) and margin, m */
	private static boolean[] tight(double[] x, double[] y, double[][] halves, double margin)
	{
		int n = x.length;
		boolean[] tight = new boolean[n];
		if (n < 5)
			return tight;
		for (int i = 0; i < n; i++)
		{
			int p = (i - 2 + n) % n, q = (i + 2) % n;
			double ax = x[i] - x[p], ay = y[i] - y[p], bx = x[q] - x[i], by = y[q] - y[i];
			double cross = ax * by - ay * bx;
			if (Math.abs(cross) < 1e-12)
				continue;
			// the circle through the three points
			double r = Math.hypot(ax, ay) * Math.hypot(bx, by) * Math.hypot(x[q] - x[p], y[q] - y[p]) / (2 * Math.abs(cross));
			// the inside: the left for a left turn
			double inside = cross > 0 ? halves[1][i] : halves[0][i];
			if (r < inside + margin)
				tight[i] = true;
		}
		return tight;
	}

	/**
	 * Rounds the center line where it turns tighter than the road is wide
	 * (tightPlaces): smooths the points there, and three either side, a little at a
	 * time, until its radius is TIGHT_MARGIN more than the inside half width (as far
	 * as TIGHT_REACH points either side: tight corners that aren't too tight stay as
	 * they are); the spline through them again, no sharp corners kept; the points
	 * evenly along it; the widths measured again (setOutlines).
	 *
	 * @return how far the point that moved furthest moved, m; 0 when none were tight
	 */
	public double roundTight()
	{
		int n = x.length;
		double[][] h = halfWidths();
		boolean[] near = new boolean[n];
		for (int[] place : tightPlaces())
			for (int i = place[0] - TIGHT_REACH, last = place[0] + ((place[1] - place[0]) % n + n) % n + TIGHT_REACH; i <= last; i++)
				near[(i % n + n) % n] = true;
		double[] px = x.clone(), py = y.clone();
		boolean any = false;
		for (int round = 0; round < TIGHT_ROUNDS; round++)
		{
			boolean[] tight = tight(px, py, h, TIGHT_MARGIN), smooth = new boolean[n];
			boolean found = false;
			for (int i = 0; i < n; i++)
				if (tight[i] && near[i])
				{
					found = true;
					for (int k = -3; k <= 3; k++)
						smooth[((i + k) % n + n) % n] = true;
				}
			if (!found)
				break;
			any = true;
			double[] nx = px.clone(), ny = py.clone();
			for (int i = 0; i < n; i++)
				if (smooth[i])
				{
					int p = (i - 1 + n) % n, q = (i + 1) % n;
					nx[i] = px[i] + 0.5 * ((px[p] + px[q]) / 2 - px[i]);
					ny[i] = py[i] + 0.5 * ((py[p] + py[q]) / 2 - py[i]);
				}
			px = nx;
			py = ny;
		}
		if (!any)
			return 0;
		double moved = 0;
		for (int i = 0; i < n; i++)
			moved = Math.max(moved, Math.hypot(px[i] - x[i], py[i] - y[i]));
		if (centre != null)
		{
			// the spline through them, its corners rounded too, the points evenly along it
			SmoothingSpline.Curve curve = SmoothingSpline.fit(px, py, true, splineTolerance, 180, SmoothingSpline.CORNER_ARM);
			double total = curve.length();
			double[] at = new double[n];
			for (int k = 0; k < n; k++)
			{
				at[k] = total * k / n;
				double[] point = curve.at(at[k]);
				x[k] = point[0];
				y[k] = point[1];
			}
			centre = curve;
			along = at;
		}
		else
		{
			System.arraycopy(px, 0, x, 0, n);
			System.arraycopy(py, 0, y, 0, n);
		}
		loopGrid = null;
		halves = null;
		// the widths measured again, from where it is now
		if (oneWidth == 0 && outlineLines != null)
			setOutlines(outlineLines, outlineSpline);
		return moved;
	}

	/** works out the loop's pieces by grid cell (loopGrid) when it hasn't been */
	private void loopGrid()
	{
		if (loopGrid != null)
			return;
		int n = x.length;
		loopGrid = new HashMap<Long, List<Integer>>();
		for (int i = 0; i < n; i++)
		{
			int j = (i + 1) % n;
			for (long cx = cell(Math.min(x[i], x[j])); cx <= cell(Math.max(x[i], x[j])); cx++)
				for (long cy = cell(Math.min(y[i], y[j])); cy <= cell(Math.max(y[i], y[j])); cy++)
					loopGrid.computeIfAbsent(key(cx, cy), k -> new ArrayList<Integer>()).add(i);
		}
	}

	private static long cell(double v)
	{
		return (long) Math.floor(v / CELL);
	}

	private static long key(long cx, long cy)
	{
		return (cx << 32) ^ (cy & 0xffffffffL);
	}

	/** @return how many of the points have both edges from the outline (setOutlines) */
	public int outlined()
	{
		halfWidths();
		return outlined;
	}

	/**
	 * @return the half widths to the right and left of each point, the way the loop
	 *         goes round: from the outline (setOutlines) where it gives them, carried
	 *         across short gaps in it, else half the width
	 */
	public double[][] halfWidths()
	{
		if (halves != null)
			return halves;
		int n = x.length;
		if (oneWidth > 0)
		{
			// a fixed-width track: the same each side all round
			double[] right = new double[n], left = new double[n];
			java.util.Arrays.fill(right, oneWidth / 2);
			java.util.Arrays.fill(left, oneWidth / 2);
			outlined = 0;
			halves = new double[][] { right, left };
			return halves;
		}
		double[][] found = foundHalfWidths();
		double[] right = found[0], left = found[1];
		outlined = 0;
		outlinedAt = new boolean[n];
		if (outline != null)
			for (int i = 0; i < n; i++)
				if (!Double.isNaN(right[i]) && !Double.isNaN(left[i]))
				{
					outlined++;
					outlinedAt[i] = true;
				}
		double[] w = blendedWidths();
		for (int i = 0; i < n; i++)
		{
			if (Double.isNaN(right[i]))
				right[i] = w[i] / 2;
			if (Double.isNaN(left[i]))
				left[i] = w[i] / 2;
		}
		halves = new double[][] { right, left };
		return halves;
	}

	/**
	 * Blends OpenStreetMap's widths (its ways' width tags, the default where a way has
	 * none) from one to the next over this far each side of where they change, rather
	 * than in a step where one way meets the next. Only where the outline gives no edge:
	 * its edges are the surface's own.
	 *
	 * @param blend m each side, 0 for a step
	 */
	public void setWidthBlend(double blend)
	{
		widthBlend = Math.max(0, blend);
		halves = null;
	}

	/** @return how far each side of a change in OpenStreetMap's width it blends, m (setWidthBlend) */
	public double widthBlend()
	{
		return widthBlend;
	}

	/**
	 * @return each point's width from OpenStreetMap (width), blended over widthBlend m
	 *         each side of where it changes: the mean of the widths within that far
	 *         along the loop either way, each by the length it covers. A step becomes a
	 *         straight ramp twice widthBlend long, centred on it; a taper stays one; a
	 *         way shorter than the ramps gets a width between its neighbours'.
	 */
	double[] blendedWidths()
	{
		int n = width.length;
		if (widthBlend <= 0 || n < 3)
			return width;
		// how far round each point is, and the length each covers (half to each neighbour)
		double[] s = new double[n + 1], cover = new double[n];
		for (int i = 0; i < n; i++)
			s[i + 1] = s[i] + Math.hypot(x[(i + 1) % n] - x[i], y[(i + 1) % n] - y[i]);
		double total = s[n];
		if (total <= 0 || 2 * widthBlend >= total)
			return width;
		for (int i = 0; i < n; i++)
			cover[i] = (s[i + 1] - s[i] + s[i == 0 ? n : i] - s[i == 0 ? n - 1 : i - 1]) / 2;
		double[] out = new double[n];
		for (int k = 0; k < n; k++)
		{
			double acc = width[k] * cover[k], sum = cover[k];
			for (int dir = -1; dir <= 1; dir += 2)
				for (int i = 1; i < n; i++)
				{
					int j = ((k + dir * i) % n + n) % n;
					double d = dir * (s[j] - s[k]);
					if (d < 0)
						d += total;
					if (d > widthBlend)
						break;
					acc += width[j] * cover[j];
					sum += cover[j];
				}
			out[k] = acc / sum;
		}
		return out;
	}

	/**
	 * @return the half widths to the right and left of each point the outline gives
	 *         (settled: see settle), NaN where it gives none
	 */
	private double[][] foundHalfWidths()
	{
		int n = x.length;
		double[] right = new double[n], left = new double[n];
		for (int i = 0; i < n; i++)
		{
			double tx = x[(i + 1) % n] - x[(i - 1 + n) % n], ty = y[(i + 1) % n] - y[(i - 1 + n) % n], lg = Math.hypot(tx, ty);
			if (centre != null)
			{
				// square to the spline exactly
				double[] t = centre.tangent(along[i]);
				tx = t[0];
				ty = t[1];
				lg = 1;
			}
			if (outline == null || lg < 1e-9)
			{
				right[i] = left[i] = Double.NaN;
				continue;
			}
			tx /= lg;
			ty /= lg;
			right[i] = edge(x[i], y[i], ty, -tx);
			left[i] = edge(x[i], y[i], -ty, tx);
		}
		if (outline != null)
		{
			right = settle(right);
			left = settle(left);
		}
		return new double[][] { right, left };
	}

	/**
	 * The pit lanes' lines, for a surface mapped as one area with the pit lane beside
	 * the road (Bahrain, Goodwood): there its edge is the lane's, not the road's
	 * (addRoadEdges). Before setOutlines.
	 *
	 * @param ways the raceways that are pit lanes, or null for none
	 */
	public void setPitLanes(List<Raceways.Way> ways)
	{
		pitLanes = null;
		if (ways != null && !ways.isEmpty())
		{
			pitLanes = new ArrayList<double[][]>();
			for (Raceways.Way way : ways)
			{
				double[] px = new double[way.lat.length], py = new double[way.lat.length];
				for (int i = 0; i < px.length; i++)
				{
					double[] a = xy(way.lat[i], way.lon[i]);
					px[i] = a[0];
					py[i] = a[1];
				}
				pitLanes.add(new double[][] { px, py });
			}
		}
		halves = null;
	}

	/** how long a pit lane must run inside the road's outline to have it end before the lane, m */
	private static final double	PIT_LANE_RUN	= 45;
	/** how far either way the road's other side beside a pit lane is looked at for how wide it mostly is, m */
	private static final double	PIT_LANE_OTHER	= 50;
	/** how fast the road widens back to its outline before and after a pit lane inside it, m per m */
	private static final double	PIT_LANE_TAPER	= 1.0 / 3;

	/**
	 * Takes a pit lane mapped as one area with the road out of the road: where a pit
	 * lane's line runs between the center line and the outline's edge on one side, that
	 * edge is the lane's, and the road gets one of its own before the lane, added to the
	 * outline (the nearest edge is the road's). The road there is as wide as it mostly
	 * is round the lap (less its other side; at least half of it), and no wider than
	 * the outline.
	 *
	 * @param spline how far the edges' splines may be from their points, m, 0 for none
	 * @return whether an edge was added
	 */
	private boolean addRoadEdges(double spline)
	{
		if (x.length < 3)
			return false;
		double[][] found = foundHalfWidths();
		double[] right = found[0], left = found[1];
		int n = x.length, run = (int) Math.round(PIT_LANE_RUN / SPACING);
		double[][] halves = { right, left };
		boolean[][] lane = new boolean[2][n];
		for (int i = 0; i < n; i++)
		{
			double[] t = tangentAt(i);
			for (int side = 0; side < 2; side++)
				lane[side][i] = !Double.isNaN(halves[side][i]) && laneAcross(x[i], y[i], side == 0 ? t[1] : -t[1], side == 0 ? -t[0] : t[0], halves[side][i]);
		}
		// only a lane along the road, not one that only crosses it
		boolean any = false;
		for (boolean[] l : lane)
			any |= longRuns(l, run);
		if (!any)
			return false;
		List<Double> widths = new ArrayList<Double>();
		for (int i = 0; i < n; i++)
			if (!lane[0][i] && !lane[1][i] && !Double.isNaN(right[i]) && !Double.isNaN(left[i]))
				widths.add(right[i] + left[i]);
		if (widths.isEmpty())
			return false;
		java.util.Collections.sort(widths);
		double usual = widths.get(widths.size() / 2);
		boolean added = false;
		for (int side = 0; side < 2; side++)
		{
			// (its other side's as it is for a while, not where a road joins it there)
			double[] other = medians(side == 0 ? left : right, (int) Math.round(PIT_LANE_OTHER / SPACING));
			double[] cap = new double[n];
			java.util.Arrays.fill(cap, Double.POSITIVE_INFINITY);
			for (int i = 0; i < n; i++)
				if (lane[side][i])
					cap[i] = Double.isNaN(other[i]) || lane[1 - side][i] ? usual / 2 : Math.max(usual - other[i], usual / 2);
			// and widening back either way
			for (int pass = 0; pass < 2; pass++)
				for (int k = 1; k < n; k++)
				{
					cap[k] = Math.min(cap[k], cap[k - 1] + PIT_LANE_TAPER * SPACING);
					cap[n - 1 - k] = Math.min(cap[n - 1 - k], cap[n - k] + PIT_LANE_TAPER * SPACING);
					if (k == n - 1)
					{
						cap[0] = Math.min(cap[0], cap[n - 1] + PIT_LANE_TAPER * SPACING);
						cap[n - 1] = Math.min(cap[n - 1], cap[0] + PIT_LANE_TAPER * SPACING);
					}
				}
			// the road's edge where that's before the outline's, each stretch a line of its own, from the outline's edge to it again
			boolean[] nearer = new boolean[n];
			int start = -1;
			for (int i = 0; i < n; i++)
			{
				nearer[i] = halves[side][i] > cap[i];
				if (!nearer[i])
					start = i;
			}
			for (int k = 1; start >= 0 && k <= n; k++)
			{
				int from = (start + k) % n, count = 0;
				if (!nearer[from])
					continue;
				while (nearer[(from + count) % n])
					count++;
				double[] ex = new double[count + 2], ey = new double[count + 2];
				for (int q = 0; q < count + 2; q++)
				{
					int i = ((from + q - 1) % n + n) % n;
					double[] t = tangentAt(i);
					double half = nearer[i] || Double.isNaN(halves[side][i]) ? cap[i] : halves[side][i], sign = side == 0 ? 1 : -1;
					ex[q] = x[i] + sign * t[1] * half;
					ey[q] = y[i] - sign * t[0] * half;
				}
				if (spline > 0)
				{
					SmoothingSpline.Curve curve = SmoothingSpline.fit(ex, ey, false, spline);
					edgeCurves.add(curve);
					addOutline(curve.x, curve.y);
				}
				else
					addOutline(ex, ey);
				added = true;
				k += count;
			}
		}
		return added;
	}

	/** @return the median of the values within reach points of each, round the loop; NaN where there are none */
	private static double[] medians(double[] values, int reach)
	{
		int n = values.length;
		double[] out = new double[n];
		List<Double> around = new ArrayList<Double>();
		for (int i = 0; i < n; i++)
		{
			around.clear();
			for (int k = -Math.min(reach, n / 2); k <= Math.min(reach, n / 2); k++)
			{
				double v = values[((i + k) % n + n) % n];
				if (!Double.isNaN(v))
					around.add(v);
			}
			java.util.Collections.sort(around);
			out[i] = around.isEmpty() ? Double.NaN : around.get(around.size() / 2);
		}
		return out;
	}

	/** @return the way the loop goes at a point (east, north), square to its half widths */
	private double[] tangentAt(int i)
	{
		if (centre != null)
			return centre.tangent(along[i]);
		int n = x.length;
		double tx = x[(i + 1) % n] - x[(i - 1 + n) % n], ty = y[(i + 1) % n] - y[(i - 1 + n) % n], lg = Math.hypot(tx, ty);
		return lg < 1e-9 ? new double[2] : new double[] { tx / lg, ty / lg };
	}

	/** @return whether a pit lane's line is less than a distance from a point the way (dx, dy) goes */
	private boolean laneAcross(double px, double py, double dx, double dy, double within)
	{
		for (double[][] line : pitLanes)
			for (int i = 0; i + 1 < line[0].length; i++)
			{
				double ex = line[0][i + 1] - line[0][i], ey = line[1][i + 1] - line[1][i], denom = dx * ey - dy * ex;
				if (Math.abs(denom) < 1e-12)
					continue;
				double ax = line[0][i] - px, ay = line[1][i] - py, t = (ax * ey - ay * ex) / denom, u = (ax * dy - ay * dx) / denom;
				if (t >= 0 && t < within && u >= 0 && u <= 1)
					return true;
			}
		return false;
	}

	/** Clears the runs (round the loop) shorter than some points. @return whether any are left */
	private static boolean longRuns(boolean[] on, int least)
	{
		int n = on.length, start = 0;
		while (start < n && on[start])
			start++;
		if (start == n)
			return true;
		boolean any = false;
		for (int k = 1, count = 0; k <= n; k++)
		{
			int i = (start + k) % n;
			if (on[i])
			{
				count++;
				continue;
			}
			if (count >= least)
				any = true;
			else
				for (int j = 1; j <= count; j++)
					on[((i - j) % n + n) % n] = false;
			count = 0;
		}
		return any;
	}

	/** @return how far the outline is from (px, py) the way (dx, dy) goes, NaN when it's nearer than MIN_HALF or further than MAX_HALF */
	private double edge(double px, double py, double dx, double dy)
	{
		if (edgeIndex != null)
		{
			// where the ray meets the edges' splines, exactly
			double t = edgeIndex.ray(px, py, dx, dy, 1e-9, MAX_HALF);
			return Double.isNaN(t) || t < MIN_HALF ? Double.NaN : t;
		}
		double qx = px + dx * MAX_HALF, qy = py + dy * MAX_HALF;
		double best = Double.NaN;
		java.util.Set<double[]> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<double[], Boolean>());
		for (long cx = cell(Math.min(px, qx)); cx <= cell(Math.max(px, qx)); cx++)
			for (long cy = cell(Math.min(py, qy)); cy <= cell(Math.max(py, qy)); cy++)
			{
				List<double[]> pieces = outline.get(key(cx, cy));
				if (pieces == null)
					continue;
				for (double[] s : pieces)
				{
					if (!seen.add(s))
						continue;
					double ex = s[2] - s[0], ey = s[3] - s[1];
					double denom = dx * ey - dy * ex;
					if (Math.abs(denom) < 1e-12)
						continue;
					double ax = s[0] - px, ay = s[1] - py;
					double t = (ax * ey - ay * ex) / denom, u = (ax * dy - ay * dx) / denom;
					if (t > 0 && t <= MAX_HALF && u >= 0 && u <= 1 && (Double.isNaN(best) || t < best))
						best = t;
				}
			}
		return Double.isNaN(best) || best < MIN_HALF ? Double.NaN : best;
	}

	/**
	 * @return the half widths found, without those far from the ones around them,
	 *         and with short gaps between them filled in linearly; NaN where none
	 */
	private static double[] settle(double[] found)
	{
		int n = found.length;
		int span = (int) Math.max(1, Math.round(OUTLIER_SPAN / SPACING));
		double[] kept = new double[n];
		List<Double> around = new ArrayList<Double>();
		for (int i = 0; i < n; i++)
		{
			kept[i] = Double.NaN;
			if (Double.isNaN(found[i]))
				continue;
			around.clear();
			for (int k = -span; k <= span; k++)
			{
				double v = found[((i + k) % n + n) % n];
				if (!Double.isNaN(v))
					around.add(v);
			}
			java.util.Collections.sort(around);
			double median = around.get(around.size() / 2);
			if (Math.abs(found[i] - median) <= OUTLIER)
				kept[i] = found[i];
		}
		// the gaps: carried across a short one, from the edge before it to the one after
		int first = -1;
		for (int i = 0; i < n && first < 0; i++)
			if (!Double.isNaN(kept[i]))
				first = i;
		if (first < 0)
			return kept;
		int gap = (int) Math.round(GAP / SPACING);
		double[] filled = kept.clone();
		int from = first;
		for (int k = 1; k <= n; k++)
		{
			int i = (first + k) % n;
			if (Double.isNaN(kept[i]))
				continue;
			int missing = ((i - from) % n + n) % n - 1;
			if (missing > 0 && missing <= gap)
				for (int j = 1; j <= missing; j++)
					filled[(from + j) % n] = kept[from] + (kept[i] - kept[from]) * j / (missing + 1);
			from = i;
		}
		return filled;
	}

	/**
	 * @param start the point the track starts at
	 * @return the importer's data from the start round (TrackFitter.importData):
	 *         x, y, the widths to the right and left (half each), and no heights
	 */
	public double[][] data(int start)
	{
		int n = x.length;
		double[][] c = new double[6][];
		c[0] = new double[n];
		c[1] = new double[n];
		c[2] = new double[n];
		c[3] = new double[n];
		for (int k = 0; k < n; k++)
		{
			int i = (start + k) % n;
			c[0][k] = x[i];
			c[1][k] = y[i];
			c[2][k] = halfWidths()[0][i];
			c[3][k] = halfWidths()[1][i];
		}
		return c;
	}

	/**
	 * Chains the ways into a closed loop: from a way's end, on along the way that
	 * goes on from there, round to the start; where more than one does (a
	 * layout's junction), the one that goes on straightest, but from a one-way way
	 * one going the same way before one that isn't one way (a chicane's ways rather
	 * than the way round it).
	 *
	 * @param ways the main circuit's
	 * @param defaultWidth the width where a way has none, m
	 * @return the loop, or null when the ways don't make one
	 */
	public static RacewayLoop build(List<Raceways.Way> ways, double defaultWidth)
	{
		return build(ways, defaultWidth, STRAIGHTEN);
	}

	/**
	 * @param straighten how near a line (m) the loop must keep for MIN_STRAIGHT m to
	 *            be made straight there; 0 to leave it as OpenStreetMap has it
	 */
	public static RacewayLoop build(List<Raceways.Way> ways, double defaultWidth, double straighten)
	{
		return build(ways, defaultWidth, straighten, null);
	}

	/**
	 * @param starts the start-finish lines OpenStreetMap marks (latitude,
	 *            longitude): a lap that goes the straightest way at each fork but
	 *            misses them all is tried again the other ways at its forks, for one
	 *            through one of them; null or empty for none
	 */
	public static RacewayLoop build(List<Raceways.Way> ways, double defaultWidth, double straighten, List<double[]> starts)
	{
		return build(ways, defaultWidth, straighten, starts, 0);
	}

	/**
	 * @param spline how far the loop may be from the ways' points, m, as a smoothing
	 *            spline through them (SmoothingSpline: the least bending within that,
	 *            sharp corners kept); 0 for a spline exactly through them
	 */
	public static RacewayLoop build(List<Raceways.Way> ways, double defaultWidth, double straighten, List<double[]> starts, double spline)
	{
		// pieces from junction to junction, without the spurs: OpenStreetMap's ways
		// often join another part way along it, where the lap turns off it
		ways = pieces(ways);
		if (ways.isEmpty())
			return null;
		double lat0 = 0, lon0 = 0;
		int count = 0;
		for (Raceways.Way w : ways)
			for (int i = 0; i < w.lat.length; i++, count++)
			{
				lat0 += w.lat[i];
				lon0 += w.lon[i];
			}
		lat0 /= count;
		lon0 /= count;
		double ky = RacewayFit.EARTH_RADIUS * Math.PI / 180, kx = ky * Math.cos(Math.toRadians(lat0));

		// the ways' points in meters, and which ways start or end where
		int m = ways.size();
		double[][][] p = new double[m][][];
		for (int k = 0; k < m; k++)
		{
			Raceways.Way w = ways.get(k);
			p[k] = new double[w.lat.length][];
			for (int i = 0; i < w.lat.length; i++)
				p[k][i] = new double[] { (w.lon[i] - lon0) * kx, (w.lat[i] - lat0) * ky };
		}
		int begin = startPiece(p);
		RacewayLoop first = chain(ways, p, lat0, lon0, defaultWidth, straighten, spline, begin, java.util.Collections.<Integer, Integer> emptyMap());
		if (starts == null || starts.isEmpty() || first != null && passes(first, starts))
			return first;
		// it misses the start-finish line: it went the wrong way at a fork (into a pit
		// lane, a penalty loop, another layout), or began on a piece that isn't the
		// lap's. From the piece it began on, then from the piece at the start line, try
		// the other ways at one fork, then at two (the straightest first). Of the laps
		// through the line with the fewest changes, the one that goes least against
		// its ways' one-way tags, then the longest: a short cut across can go through
		// it too
		int[] from = { begin, nearest(p, starts, lat0, lon0) };
		int tries = 0;
		RacewayLoop best = null;
		for (int changes = 0; changes <= 2 && best == null; changes++)
			for (int s = 0; s < from.length; s++)
			{
				if (from[s] < 0 || s > 0 && from[s] == begin)
					continue;
				RacewayLoop plain = s == 0 ? first
					: chain(ways, p, lat0, lon0, defaultWidth, straighten, spline, from[s], java.util.Collections.<Integer, Integer> emptyMap());
				int forks = plain != null ? plain.forks : MAX_FORKS;
				List<java.util.Map<Integer, Integer>> choices = new ArrayList<java.util.Map<Integer, Integer>>();
				if (changes == 0)
					choices.add(java.util.Collections.<Integer, Integer> emptyMap());
				else
					for (int f = 0; f < forks; f++)
						for (int rf = 1; rf < MAX_RANK; rf++)
							if (changes == 1)
								choices.add(java.util.Collections.singletonMap(f, rf));
							else
								for (int g = f + 1; g < forks; g++)
									for (int rg = 1; rg < MAX_RANK; rg++)
									{
										java.util.Map<Integer, Integer> choice = new java.util.HashMap<Integer, Integer>();
										choice.put(f, rf);
										choice.put(g, rg);
										choices.add(choice);
									}
				for (java.util.Map<Integer, Integer> choice : choices)
				{
					if (tries++ >= MAX_TRIES)
						break;
					RacewayLoop loop = choice.isEmpty() && plain != null ? plain
						: chain(ways, p, lat0, lon0, defaultWidth, straighten, spline, from[s], choice);
					if (loop != null && passes(loop, starts) && (best == null || better(loop, best)))
						best = loop;
				}
			}
		return best != null ? best : first;
	}

	/** laps going no more than this further than each other against their ways' one-way tags go as far against them, m (see better) */
	private static final double	AGAINST	= 1;

	/**
	 * @return whether a lap is better than the best so far: it goes less against its
	 *         ways' one-way tags (Croft's rallycross loop backwards, from its main
	 *         straight to its chicane, makes a longer lap than its circuit), else it's
	 *         longer
	 */
	private static boolean better(RacewayLoop loop, RacewayLoop best)
	{
		if (Math.abs(loop.against - best.against) > AGAINST)
			return loop.against < best.against;
		return length(loop) > length(best);
	}

	/** @return how long a lap is, m */
	private static double length(RacewayLoop loop)
	{
		double l = 0;
		for (int i = 0; i < loop.x.length; i++)
		{
			int j = (i + 1) % loop.x.length;
			l += Math.hypot(loop.x[j] - loop.x[i], loop.y[j] - loop.y[i]);
		}
		return l;
	}

	/** @return the piece nearest any of the starts (latitude, longitude), within START_NEAR; -1 for none */
	private static int nearest(double[][][] p, List<double[]> starts, double lat0, double lon0)
	{
		double ky = RacewayFit.EARTH_RADIUS * Math.PI / 180, kx = ky * Math.cos(Math.toRadians(lat0));
		int best = -1;
		double bestD = START_NEAR;
		for (double[] s : starts)
		{
			double sx = (s[1] - lon0) * kx, sy = (s[0] - lat0) * ky;
			for (int k = 0; k < p.length; k++)
				for (int i = 0; i + 1 < p[k].length; i++)
				{
					double[] a = p[k][i], b = p[k][i + 1];
					double dx = b[0] - a[0], dy = b[1] - a[1], l = dx * dx + dy * dy;
					double u = l > 0 ? Math.max(0, Math.min(1, ((sx - a[0]) * dx + (sy - a[1]) * dy) / l)) : 0;
					double d = Math.hypot(a[0] + u * dx - sx, a[1] + u * dy - sy);
					if (d < bestD)
					{
						bestD = d;
						best = k;
					}
				}
		}
		return best;
	}

	/** how near the start-finish line a lap must go, m (see build): it's a node of the lap's way, and a pit lane alongside is further (14 m at the Red Bull Ring) */
	static final double	START_NEAR	= 8;
	/** at a fork, how many of its ways are tried (the straightest first), how many laps at the most, and how many forks when no lap was made */
	private static final int	MAX_RANK	= 4, MAX_TRIES = 400, MAX_FORKS = 12;

	/** @return whether the lap goes within START_NEAR of one of the starts (latitude, longitude) */
	private static boolean passes(RacewayLoop loop, List<double[]> starts)
	{
		for (double[] s : starts)
		{
			double[] xy = loop.xy(s[0], s[1]);
			int i = loop.nearest(xy[0], xy[1]);
			if (Math.hypot(loop.x[i] - xy[0], loop.y[i] - xy[1]) <= START_NEAR)
				return true;
		}
		return false;
	}

	/**
	 * Chains the pieces into a closed loop, from the start one: at each junction on
	 * along the way that goes on straightest (from a one-way way, one going the same
	 * way first, then one not one way; on a way that goes round and meets itself, that
	 * way first: it's a whole lap, and what leaves it another layout), or at a fork listed in choice (the forks
	 * counted from 0 as they're met, ways from 0, the first), the one that many
	 * places down.
	 *
	 * @return the loop (its forks: how many it met), or null when they don't make one
	 */
	private static RacewayLoop chain(List<Raceways.Way> ways, double[][][] p, double lat0, double lon0, double defaultWidth, double straighten,
		double spline, int start, java.util.Map<Integer, Integer> choice)
	{
		int m = ways.size();
		int forks = 0;
		List<double[]> line = new ArrayList<double[]>();
		List<Integer> wayOf = new ArrayList<Integer>();
		List<Boolean> forward = new ArrayList<Boolean>();
		boolean[] used = new boolean[m];
		int current = start;
		boolean along = true;
		// where each piece was joined: the lap can close at a junction it went through
		List<Integer> joins = new ArrayList<Integer>();
		joins.add(0);
		for (int guard = 0; guard <= m; guard++)
		{
			used[current] = true;
			double[][] q = p[current];
			int from = line.isEmpty() ? 0 : 1;
			for (int i = from; i < q.length; i++)
			{
				line.add(q[along ? i : q.length - 1 - i]);
				wayOf.add(current);
				forward.add(along);
			}
			double[] end = line.get(line.size() - 1);
			int back = -1;
			for (int j : joins)
				if (line.size() - 1 - j > 2 && distance(end, line.get(j)) <= JOIN)
				{
					back = j;
					break;
				}
			joins.add(line.size() - 1);
			if (back >= 0)
			{
				// the lap: from the junction it came back to
				double against = against(ways, line, wayOf, forward, back);
				line = new ArrayList<double[]>(line.subList(back, line.size() - 1));
				wayOf = new ArrayList<Integer>(wayOf.subList(back, wayOf.size() - 1));
				forward = new ArrayList<Boolean>(forward.subList(back, forward.size() - 1));
				RacewayLoop loop = loop(ways, p, line, wayOf, forward, lat0, lon0, defaultWidth, spline);
				if (loop != null && straighten > 0)
				{
					loop.straights = straighten(loop.x, loop.y, straighten);
					// (points made straight are off the spline)
					if (loop.straights > 0)
						loop.centre = null;
				}
				if (loop != null)
				{
					loop.forks = forks;
					loop.against = against;
				}
				return loop;
			}
			// the ways that go on from here, the straightest first; on a one-way way, first
			// those one way the same way (a chicane's), then those not one way (a way
			// round it, an old layout's), then those one way against it
			double[] before = line.get(Math.max(0, line.size() - 2));
			double heading = Math.atan2(end[1] - before[1], end[0] - before[0]);
			int travel = ways.get(current).oneway * (along ? 1 : -1);
			List<double[]> candidates = new ArrayList<double[]>();
			for (int k = 0; k < m; k++)
			{
				if (used[k])
					continue;
				for (int e = 0; e < 2; e++)
				{
					double[][] q2 = p[k];
					double[] a = e == 0 ? q2[0] : q2[q2.length - 1], b = e == 0 ? q2[1] : q2[q2.length - 2];
					if (distance(a, end) > JOIN)
						continue;
					double turn = Math.abs(Math.IEEEremainder(Math.atan2(b[1] - a[1], b[0] - a[0]) - heading, 2 * Math.PI));
					int goes = ways.get(k).oneway * (e == 0 ? 1 : -1);
					int kind = travel == 0 ? 0 : goes == travel ? 0 : goes == 0 ? 1 : 2;
					Raceways.Way round = ways.get(current).round;
					int leaves = round != null && ways.get(k).round != round ? 1 : 0;
					candidates.add(new double[] { turn, k, e, kind, leaves });
				}
			}
			candidates.sort((x, y) -> x[3] != y[3] ? Double.compare(x[3], y[3]) : x[4] != y[4] ? Double.compare(x[4], y[4]) : Double.compare(x[0], y[0]));
			int rank = 0;
			if (candidates.size() > 1)
			{
				Integer chosen = choice.get(forks);
				rank = chosen == null ? 0 : chosen;
				forks++;
			}
			if (rank >= candidates.size())
				return null;
			int next = (int) candidates.get(rank)[1];
			boolean nextAlong = candidates.get(rank)[2] == 0;
			if (next < 0 || used[next])
				return null;
			current = next;
			along = nextAlong;
		}
		return null;
	}

	/**
	 * @return the ways in pieces from junction to junction (where another way joins
	 *         it, anywhere along either), without the pieces that lead nowhere (an
	 *         end that joins no other piece, again and again): what's left can only
	 *         go round. A taper's (width:start, width:end) widths are the piece's own.
	 */
	static List<Raceways.Way> pieces(List<Raceways.Way> ways)
	{
		java.util.Map<String, Integer> count = new java.util.HashMap<String, Integer>();
		for (Raceways.Way w : ways)
		{
			int n = w.lat.length;
			for (int i = 0; i < n; i++)
				// (a closed way's last point is its first; any other point it comes back to is a junction)
				if (i < n - 1 || !Raceways.key(w, i).equals(Raceways.key(w, 0)))
					count.merge(Raceways.key(w, i), 1, Integer::sum);
		}
		List<Raceways.Way> pieces = new ArrayList<Raceways.Way>();
		// a closed way longer than all the others together is the whole lap, the others
		// short cuts across it (Calabogie's); others as long are layouts of their own
		// (Atlanta Motorsports Park's loops)
		double all = 0;
		for (Raceways.Way w : ways)
			all += length(w);
		for (Raceways.Way w : ways)
		{
			int n = w.lat.length;
			// how far along the way each point is, for a taper's widths
			double[] at = new double[n];
			for (int i = 1; i < n; i++)
				at[i] = at[i - 1] + Math.hypot(w.lat[i] - w.lat[i - 1], (w.lon[i] - w.lon[i - 1]) * Math.cos(Math.toRadians(w.lat[i])));
			double total = at[n - 1] > 0 ? at[n - 1] : 1;
			boolean taper = !Double.isNaN(w.widthStart) || !Double.isNaN(w.widthEnd);
			boolean round = Raceways.meetsItself(w, 0) || Raceways.meetsItself(w, n - 1)
				|| Raceways.key(w, 0).equals(Raceways.key(w, n - 1)) && length(w) > all / 2;
			int start = 0;
			for (int i = 1; i < n; i++)
				if (i == n - 1 || count.get(Raceways.key(w, i)) >= 2)
				{
					double[] lat = java.util.Arrays.copyOfRange(w.lat, start, i + 1), lon = java.util.Arrays.copyOfRange(w.lon, start, i + 1);
					pieces.add(new Raceways.Way(w.name, w.sport, lat, lon, w.oneway, w.width, taper ? w.widthAt(at[start] / total) : Double.NaN,
						taper ? w.widthAt(at[i] / total) : Double.NaN));
					pieces.get(pieces.size() - 1).round = round ? w : null;
					start = i;
				}
		}
		// the pieces that lead nowhere, again and again (a closed piece is a lap of its own)
		boolean removed = true;
		while (removed)
		{
			removed = false;
			java.util.Map<String, Integer> ends = new java.util.HashMap<String, Integer>();
			for (Raceways.Way w : pieces)
			{
				ends.merge(Raceways.key(w, 0), 1, Integer::sum);
				ends.merge(Raceways.key(w, w.lat.length - 1), 1, Integer::sum);
			}
			for (java.util.Iterator<Raceways.Way> it = pieces.iterator(); it.hasNext();)
			{
				Raceways.Way w = it.next();
				String a = Raceways.key(w, 0), b = Raceways.key(w, w.lat.length - 1);
				if (!a.equals(b) && (ends.get(a) < 2 || ends.get(b) < 2))
				{
					it.remove();
					removed = true;
				}
			}
		}
		return pieces;
	}

	/** @return how long a way is, straight between its points, m */
	private static double length(Raceways.Way w)
	{
		double sum = 0;
		for (int i = 1; i < w.lat.length; i++)
			sum += Math.hypot(w.lat[i] - w.lat[i - 1], (w.lon[i] - w.lon[i - 1]) * Math.cos(Math.toRadians(w.lat[i])));
		return sum * RacewayFit.EARTH_RADIUS * Math.PI / 180;
	}

	/** how many straights were made straight, and how long they are in all, m */
	public int		straights;
	/** how many forks chaining the ways met (where more than one way went on: see build) */
	int				forks;
	/** how much of it goes against its ways' one-way tags, m (see build) */
	double			against;

	/**
	 * Makes the loop straight where it keeps within tolerance of a line for
	 * MIN_STRAIGHT or more: OpenStreetMap's points are a little off a straight's
	 * line, and a curve through them wanders from side to side, which the import
	 * makes into large curves turning one way then the other. The ends ease into
	 * the line over EASE, so it joins the corners smoothly.
	 *
	 * @return how many straights it made
	 */
	static int straighten(double[] x, double[] y, double tolerance)
	{
		int n = x.length;
		int min = (int) Math.ceil(MIN_STRAIGHT / SPACING), ease = (int) Math.round(EASE / SPACING);
		// from the most curved point: a straight doesn't run across where it begins
		int first = 0;
		double most = -1;
		for (int i = 0; i < n; i++)
		{
			int a = (i - 3 + n) % n, b = (i + 3) % n;
			double turn = Math.abs(Math.IEEEremainder(Math.atan2(y[b] - y[i], x[b] - x[i]) - Math.atan2(y[i] - y[a], x[i] - x[a]), 2 * Math.PI));
			if (turn > most)
			{
				most = turn;
				first = i;
			}
		}
		double[] px = new double[n], py = new double[n];
		for (int k = 0; k < n; k++)
		{
			px[k] = x[(first + k) % n];
			py[k] = y[(first + k) % n];
		}
		int made = 0;
		for (int i = 0; i < n - min;)
		{
			// as far on as it keeps within tolerance of the chord
			int j = i + min;
			if (!within(px, py, i, j, tolerance))
			{
				i++;
				continue;
			}
			while (j + 1 < n && within(px, py, i, j + 1, tolerance))
				j++;
			// the line that fits it best, and the points onto it, easing in and out
			double mx = 0, my = 0;
			for (int k = i; k <= j; k++)
			{
				mx += px[k];
				my += py[k];
			}
			mx /= j - i + 1;
			my /= j - i + 1;
			double sxx = 0, sxy = 0, syy = 0;
			for (int k = i; k <= j; k++)
			{
				double dx = px[k] - mx, dy = py[k] - my;
				sxx += dx * dx;
				sxy += dx * dy;
				syy += dy * dy;
			}
			double angle = 0.5 * Math.atan2(2 * sxy, sxx - syy), ux = Math.cos(angle), uy = Math.sin(angle);
			for (int k = i; k <= j; k++)
			{
				double t = (px[k] - mx) * ux + (py[k] - my) * uy;
				double w = Math.min(1, Math.min(k - i, j - k) / (double) Math.max(1, ease));
				px[k] += (mx + t * ux - px[k]) * w;
				py[k] += (my + t * uy - py[k]) * w;
			}
			made++;
			i = j;
		}
		for (int k = 0; k < n; k++)
		{
			x[(first + k) % n] = px[k];
			y[(first + k) % n] = py[k];
		}
		return made;
	}

	/**
	 * Makes the loop exactly straight between two of its points (a straight the
	 * user marked): the line between them, so the ends stay where they are, with
	 * the points moved straight across onto it, easing in over EASE at each end.
	 * It goes the shorter way round from one to the other.
	 *
	 * @return how long the straight is, m (0 when the points are too near)
	 */
	public double straightBetween(int a, int b)
	{
		// the edges are found again from where the points are now
		halves = null;
		int n = x.length;
		int count = ((b - a) % n + n) % n;
		if (count > n / 2)
		{
			int t = a;
			a = b;
			b = t;
			count = n - count;
		}
		if (count < 3)
			return 0;
		int ease = (int) Math.max(1, Math.round(EASE / SPACING));
		double ax = x[a], ay = y[a], dx = x[b] - ax, dy = y[b] - ay, lg2 = dx * dx + dy * dy;
		if (lg2 < 1e-9)
			return 0;
		for (int k = 1; k < count; k++)
		{
			int i = (a + k) % n;
			double t = Math.max(0, Math.min(1, ((x[i] - ax) * dx + (y[i] - ay) * dy) / lg2));
			double w = Math.min(1, Math.min(k, count - k) / (double) ease);
			x[i] += (ax + t * dx - x[i]) * w;
			y[i] += (ay + t * dy - y[i]) * w;
		}
		return Math.sqrt(lg2);
	}

	/** @return whether the points from i to j keep within tolerance of the line between them */
	private static boolean within(double[] x, double[] y, int i, int j, double tolerance)
	{
		double dx = x[j] - x[i], dy = y[j] - y[i], lg = Math.hypot(dx, dy);
		if (lg < 1e-9)
			return false;
		for (int k = i + 1; k < j; k++)
			if (Math.abs((x[k] - x[i]) * dy - (y[k] - y[i]) * dx) / lg > tolerance)
				return false;
		return true;
	}

	/**
	 * The piece to start the lap from: the one with the most points, of the pieces
	 * that join up with the most length between them. Pieces join where their ends
	 * are within JOIN of each other, as chain joins them. A side track that joins
	 * none of the circuit's ways isn't started from, however many points it has:
	 * Portland's motocross loop has 163 points, the circuit's ways 37 and 52, but
	 * it is 1 km long and the circuit's ways 3.3 km between them.
	 *
	 * @param p the pieces' points, m
	 * @return the piece; of pieces with as many points, or groups as long, the first
	 */
	private static int startPiece(double[][][] p)
	{
		int m = p.length;
		// the groups of pieces that join up, each by its first piece
		int[] group = new int[m];
		for (int k = 0; k < m; k++)
			group[k] = k;
		for (int a = 0; a < m; a++)
			for (int b = a + 1; b < m; b++)
				if (joined(p[a], p[b]))
				{
					int ga = group(group, a), gb = group(group, b);
					group[Math.max(ga, gb)] = Math.min(ga, gb);
				}
		double[] total = new double[m];
		for (int k = 0; k < m; k++)
			total[group(group, k)] += length(p[k]);
		int longest = 0;
		for (int k = 1; k < m; k++)
			if (group(group, k) == k && total[k] > total[longest])
				longest = k;
		int best = -1;
		for (int k = 0; k < m; k++)
			if (group(group, k) == longest && (best < 0 || p[k].length > p[best].length))
				best = k;
		return best;
	}

	/**
	 * The group a piece is in, by its first piece.
	 *
	 * @param group for each piece, a piece of its group nearer the group's first
	 *            (itself for the first)
	 * @param k the piece
	 * @return the first piece of the pieces it joins up with
	 */
	private static int group(int[] group, int k)
	{
		while (group[k] != k)
			k = group[k];
		return k;
	}

	/**
	 * Whether two pieces join, as chain joins them.
	 *
	 * @param a one piece's points, m
	 * @param b the other's
	 * @return whether an end of one is within JOIN of an end of the other
	 */
	private static boolean joined(double[][] a, double[][] b)
	{
		double[][] ends = { a[0], a[a.length - 1] }, others = { b[0], b[b.length - 1] };
		for (double[] e : ends)
			for (double[] o : others)
				if (distance(e, o) <= JOIN)
					return true;
		return false;
	}

	/**
	 * How long a piece is.
	 *
	 * @param points its points, m
	 * @return how long the line through them is, end to end, m
	 */
	private static double length(double[][] points)
	{
		double l = 0;
		for (int i = 1; i < points.length; i++)
			l += Math.hypot(points[i][0] - points[i - 1][0], points[i][1] - points[i - 1][1]);
		return l;
	}

	/**
	 * @return how much of the lap goes against its ways' one-way tags, m, the way
	 *         round that most of them go
	 */
	private static double against(List<Raceways.Way> ways, List<double[]> line, List<Integer> wayOf, List<Boolean> forward, int from)
	{
		double with = 0, against = 0;
		for (int i = from + 1; i < line.size(); i++)
		{
			// (the piece up to a point is that point's way's: chain leaves out a way's first point)
			int goes = ways.get(wayOf.get(i)).oneway * (forward.get(i) ? 1 : -1);
			double lg = distance(line.get(i - 1), line.get(i));
			if (goes > 0)
				with += lg;
			else if (goes < 0)
				against += lg;
		}
		return Math.min(with, against);
	}

	/** the loop from the chained points: resampled, in the direction cars go when the ways say, with widths */
	private static RacewayLoop loop(List<Raceways.Way> ways, double[][][] wayPoints, List<double[]> line, List<Integer> wayOf,
		List<Boolean> forward, double lat0, double lon0, double defaultWidth, double spline)
	{
		// the way cars go: the one-way tags, weighted by how much of the loop each has
		double vote = 0;
		Map<String, Double> names = new HashMap<String, Double>();
		int n = line.size();
		for (int i = 0; i < n; i++)
		{
			double lg = distance(line.get(i), line.get((i + 1) % n));
			Raceways.Way w = ways.get(wayOf.get(i));
			if (w.oneway != 0)
				vote += lg * w.oneway * (forward.get(i) ? 1 : -1);
			if (w.name != null && !w.name.trim().isEmpty())
				names.put(w.name, (names.containsKey(w.name) ? names.get(w.name) : 0) + lg);
		}
		boolean directed = vote != 0;
		if (vote < 0)
		{
			java.util.Collections.reverse(line);
			java.util.Collections.reverse(wayOf);
		}
		// OpenStreetMap's ways are straight between their nodes: a smooth curve
		// through the nodes (centripetal Catmull-Rom, which doesn't overshoot), else
		// every node is a kink
		List<double[]> nodes = new ArrayList<double[]>();
		List<Integer> nodeWay = new ArrayList<Integer>();
		for (int i = 0; i < n; i++)
			if (nodes.isEmpty() || distance(line.get(i), nodes.get(nodes.size() - 1)) > 0.5)
			{
				nodes.add(line.get(i));
				nodeWay.add(wayOf.get(i));
			}
		if (nodes.size() > 2 && distance(nodes.get(0), nodes.get(nodes.size() - 1)) <= 0.5)
		{
			nodes.remove(nodes.size() - 1);
			nodeWay.remove(nodeWay.size() - 1);
		}
		int m = nodes.size();
		if (m < 4)
			return null;
		List<double[]> fine = new ArrayList<double[]>();
		List<Integer> fineWay = new ArrayList<Integer>();
		if (spline > 0)
			return splineLoop(ways, wayPoints, nodes, nodeWay, names, directed, lat0, lon0, defaultWidth, spline);
		for (int i = 0; i < m; i++)
		{
			double[] p0 = nodes.get((i - 1 + m) % m), p1 = nodes.get(i), p2 = nodes.get((i + 1) % m), p3 = nodes.get((i + 2) % m);
			int steps = (int) Math.max(1, Math.ceil(distance(p1, p2) / 0.5));
			for (int k = 0; k < steps; k++)
			{
				fine.add(catmullRom(p0, p1, p2, p3, (double) k / steps));
				fineWay.add(nodeWay.get(i));
			}
		}
		// evenly round it, about SPACING m apart, with the width of the way each is on
		int f = fine.size();
		double[] at = new double[f + 1];
		for (int i = 0; i < f; i++)
			at[i + 1] = at[i] + distance(fine.get(i), fine.get((i + 1) % f));
		double total = at[f];
		int count = (int) Math.max(10, Math.round(total / SPACING));
		List<double[]> points = new ArrayList<double[]>();
		List<Double> widths = new ArrayList<Double>();
		List<Boolean> tags = new ArrayList<Boolean>();
		int piece = 0;
		for (int k = 0; k < count; k++)
		{
			double s = total * k / count;
			while (piece < f - 1 && at[piece + 1] <= s)
				piece++;
			double[] a = fine.get(piece), b = fine.get((piece + 1) % f);
			double lg = at[piece + 1] - at[piece], t = lg > 0 ? (s - at[piece]) / lg : 0;
			double[] point = { a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t };
			points.add(point);
			// its way's width there: a taper's (width:start, width:end) by how far along it is
			Raceways.Way w = ways.get(fineWay.get(piece));
			boolean tagged = w.hasWidth();
			widths.add(tagged ? w.widthAt(along(wayPoints[fineWay.get(piece)], point)) : defaultWidth);
			tags.add(tagged);
		}
		if (points.size() < 10)
			return null;
		double[] x = new double[points.size()], y = new double[points.size()], width = new double[points.size()];
		boolean[] tagged = new boolean[points.size()];
		for (int i = 0; i < x.length; i++)
		{
			x[i] = points.get(i)[0];
			y[i] = points.get(i)[1];
			width[i] = widths.get(i);
			tagged[i] = tags.get(i);
		}
		String name = null;
		for (Map.Entry<String, Double> e : names.entrySet())
			if (name == null || e.getValue() > names.get(name))
				name = e.getKey();
		return new RacewayLoop(lat0, lon0, x, y, width, tagged, directed, name);
	}

	/**
	 * @return the loop through the nodes as a smoothing spline (SmoothingSpline):
	 *         its points on the spline exactly, SPACING apart along it, each with the
	 *         width of the way it's on
	 */
	private static RacewayLoop splineLoop(List<Raceways.Way> ways, double[][][] wayPoints, List<double[]> nodes, List<Integer> nodeWay,
		Map<String, Double> names, boolean directed, double lat0, double lon0, double defaultWidth, double spline)
	{
		int m = nodes.size();
		double[] nx = new double[m], ny = new double[m];
		for (int i = 0; i < m; i++)
		{
			nx[i] = nodes.get(i)[0];
			ny[i] = nodes.get(i)[1];
		}
		SmoothingSpline.Curve curve = SmoothingSpline.fit(nx, ny, true, spline);
		double total = curve.length();
		int count = (int) Math.max(10, Math.round(total / SPACING));
		double[] x = new double[count], y = new double[count], width = new double[count], at = new double[count];
		boolean[] tagged = new boolean[count];
		for (int k = 0; k < count; k++)
		{
			at[k] = total * k / count;
			double[] point = curve.at(at[k]);
			x[k] = point[0];
			y[k] = point[1];
			// its way's width there: a taper's (width:start, width:end) by how far along it is
			int way = nodeWay.get(curve.pointAt(at[k]));
			Raceways.Way w = ways.get(way);
			tagged[k] = w.hasWidth();
			width[k] = tagged[k] ? w.widthAt(along(wayPoints[way], point)) : defaultWidth;
		}
		String name = null;
		for (Map.Entry<String, Double> e : names.entrySet())
			if (name == null || e.getValue() > names.get(name))
				name = e.getKey();
		RacewayLoop loop = new RacewayLoop(lat0, lon0, x, y, width, tagged, directed, name);
		loop.centre = curve;
		loop.along = at;
		loop.splineTolerance = spline;
		return loop;
	}

	/** @return how far along the line its nearest point to p is, 0 at its first point to 1 at its last */
	static double along(double[][] line, double[] p)
	{
		double total = 0, best = Double.MAX_VALUE, at = 0;
		for (int i = 0; i + 1 < line.length; i++)
		{
			double[] a = line[i], b = line[i + 1];
			double dx = b[0] - a[0], dy = b[1] - a[1], lg = Math.hypot(dx, dy);
			double t = lg > 0 ? Math.max(0, Math.min(1, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / (lg * lg))) : 0;
			double d = Math.hypot(a[0] + dx * t - p[0], a[1] + dy * t - p[1]);
			if (d < best)
			{
				best = d;
				at = total + lg * t;
			}
			total += lg;
		}
		return total > 0 ? at / total : 0;
	}

	/** @return the point t (0 to 1) between p1 and p2 on a centripetal Catmull-Rom curve */
	private static double[] catmullRom(double[] p0, double[] p1, double[] p2, double[] p3, double t)
	{
		double t0 = 0, t1 = t0 + Math.sqrt(Math.max(distance(p0, p1), 1e-6)), t2 = t1 + Math.sqrt(Math.max(distance(p1, p2), 1e-6)),
			t3 = t2 + Math.sqrt(Math.max(distance(p2, p3), 1e-6));
		double u = t1 + (t2 - t1) * t;
		double[] r = new double[2];
		for (int c = 0; c < 2; c++)
		{
			double a1 = (t1 - u) / (t1 - t0) * p0[c] + (u - t0) / (t1 - t0) * p1[c];
			double a2 = (t2 - u) / (t2 - t1) * p1[c] + (u - t1) / (t2 - t1) * p2[c];
			double a3 = (t3 - u) / (t3 - t2) * p2[c] + (u - t2) / (t3 - t2) * p3[c];
			double b1 = (t2 - u) / (t2 - t0) * a1 + (u - t0) / (t2 - t0) * a2;
			double b2 = (t3 - u) / (t3 - t1) * a2 + (u - t1) / (t3 - t1) * a3;
			r[c] = (t2 - u) / (t2 - t1) * b1 + (u - t1) / (t2 - t1) * b2;
		}
		return r;
	}

	private static double distance(double[] a, double[] b)
	{
		return Math.hypot(a[0] - b[0], a[1] - b[1]);
	}
}
