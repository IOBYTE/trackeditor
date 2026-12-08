package utils.circuit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import utils.SegmentVector;
import utils.check.TrackContext;
import utils.undo.UndoInterface;

/**
 * CSR, experimental: the track's road and curbs from OpenStreetMap's 2D road
 * polygon and kerbs (Track > Barriers from OpenStreetMap). The outline of the
 * track's surface (area:highway=raceway) gives each segment's track widths, the
 * distances to it straight across from the center line where the segments start
 * and end; the kerbs (raceway=kerb, motorsport=kerb, barrier=kerb) beside the road's edge give the
 * sides' borders, curbs as wide as the kerbs at the segments' ends. Segments are
 * split where kerbs start and end (Plan.ends), so a curb goes from one segment end
 * to another.
 */
public final class RoadSurface
{
	/** how far apart the road's edge is looked along for kerbs, m */
	public static final double	SAMPLE			= 1;
	/** how far inside the road the look for a kerb starts, m: a kerb's area can overlap the road a little */
	public static final double	INSIDE			= 0.5;
	/** how far out from the road's edge a kerb can start and be the road's, m */
	public static final double	KERB_REACH		= 1.5;
	/**
	 * the same for a track of one width all round, m: its edges are off the real
	 * road's where the road is wider or narrower, so its kerbs can be further out
	 */
	public static final double	KERB_REACH_FIXED	= 6;
	/**
	 * how far inside the road the look for a kerb starts on a track of one width all
	 * round, m: where the real road is narrower, its kerbs are inside the track's edge
	 */
	public static final double	INSIDE_FIXED	= 3;
	/** the widest a curb is made, m */
	public static final double	MAX_KERB		= 4;
	/** a kerb line's width when it has no width tag, m: OpenStreetMap's lines don't say */
	public static final double	KERB_LINE_WIDTH	= 1;
	/** how short a kerb, or a gap between kerbs, can be and be left out, m */
	public static final double	MIN_RUN			= 2;
	/** how far out from the center line the outline is looked for, m */
	public static final double	MAX_HALF		= 30;
	/** how near the center line the outline can be, m: a nearer one is an island or a mistake */
	public static final double	MIN_HALF		= 1.5;
	/** how much a half width from the outline can differ from the track's and be used, m: more is another road's outline */
	public static final double	MAX_CHANGE		= 5;
	/** how far either way along the track the outline is looked for around a segment's end, m (the middle one of the five is used) */
	public static final double	END_SPREAD		= 2;
	/** how far out from the road's edge a run-off can start (beyond a kerb), m */
	public static final double	RUNOFF_REACH		= 6;
	/** the widest a run-off is made, m */
	public static final double	MAX_RUNOFF			= 80;
	/** a run-off line's width when it has no width tag, m */
	public static final double	RUNOFF_LINE_WIDTH	= 5;
	/**
	 * CSR, experimental: a narrow run-off along the road becomes the side's plan
	 * border where it starts this near the road's edge, m (it touches the track)
	 */
	public static final double	RUNOFF_TOUCH		= 1.5;
	/** and is no wider than this, m, from the road's edge out */
	public static final double	NARROW_RUNOFF		= 8;
	/** and is like that along at least this much of the road, m */
	public static final double	LONG_RUNOFF			= 30;

	private static double runoffWidth(double ex, double ey, double ux, double uy, List<Runoff> runoffs, int[] chosen)
	{
		if (chosen != null)
			chosen[0] = -1;
		double ox = ex - ux * INSIDE, oy = ey - uy * INSIDE, reach = INSIDE + RUNOFF_REACH + MAX_RUNOFF;
		double qx = ox + ux * reach, qy = oy + uy * reach;
		double x0 = Math.min(ox, qx), x1 = Math.max(ox, qx), y0 = Math.min(oy, qy), y1 = Math.max(oy, qy);
		double best = 0, nearest = Double.POSITIVE_INFINITY;
		for (int index = 0; index < runoffs.size(); index++)
		{
			Runoff runoff = runoffs.get(index);
			if (runoff.maxX < x0 || runoff.minX > x1 || runoff.maxY < y0 || runoff.minY > y1)
				continue;
			for (double[][] q : runoff.ways)
			{
				double[] ts = new double[q.length];
				int hits = 0;
				for (int i = 0; i + 1 < q.length; i++)
				{
					double t = hit(ox, oy, ux, uy, q[i], q[i + 1]);
					if (!Double.isNaN(t) && t <= reach)
						ts[hits++] = t;
				}
				if (hits == 0)
					continue;
				Arrays.sort(ts, 0, hits);
				boolean inside = inside(ox, oy, q);
				double enter = inside ? 0 : Double.NaN;
				for (int i = 0; i < hits; i++)
				{
					if (!inside)
						enter = ts[i];
					else if (enter <= INSIDE + RUNOFF_REACH && ts[i] > INSIDE + 0.1)
					{
						double w = Math.min(MAX_RUNOFF, ts[i] - enter);
						if (enter < nearest - NEAR_SAME || enter < nearest + NEAR_SAME && w > best)
						{
							best = w;
							nearest = Math.min(nearest, enter);
							if (chosen != null)
								chosen[0] = index;
						}
						break;
					}
					inside = !inside;
				}
			}
		}
		return best;
	}

	private RoadSurface()
	{
	}

	/** a kerb in the editor's frame: an area (its outline closed) or a line along the road's edge */
	public static final class Kerb
	{
		public final double[][]	points;
		public final boolean	area;
		/** m, NaN when OpenStreetMap doesn't say */
		public final double		width;
		final double			minX, minY, maxX, maxY;

		public Kerb(double[][] points, boolean area, double width)
		{
			this.points = points;
			this.area = area;
			this.width = width;
			double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
			for (double[] p : points)
			{
				x0 = Math.min(x0, p[0]);
				y0 = Math.min(y0, p[1]);
				x1 = Math.max(x1, p[0]);
				y1 = Math.max(y1, p[1]);
			}
			minX = x0;
			minY = y0;
			maxX = x1;
			maxY = y1;
		}
	}

	/** a side's curb: its widths at the segment's start and end */
	public static final class Curb
	{
		public final Segment	segment;
		public final boolean	right;
		public final double		startWidth, endWidth;
		/** how much of the side has a kerb beside it, 0 to 1 */
		public final double		found;

		Curb(Segment segment, boolean right, double startWidth, double endWidth, double found)
		{
			this.segment = segment;
			this.right = right;
			this.startWidth = startWidth;
			this.endWidth = endWidth;
			this.found = found;
		}
	}

	/** a paved run-off area in the editor's frame */
	public static final class Runoff
	{
		public final String				surface;
		public final List<double[][]>	ways;
		public final boolean			area;
		public final double				width;
		final double					minX, minY, maxX, maxY;
		/**
		 * whether OpenStreetMap tags it asphalt, tarmac or concrete (any run-off at the
		 * road's edge can be a side's border, RoadSurface.runoffBorders)
		 */
		public boolean					paved;
		/**
		 * CSR, experimental: whether it's taken to be paved, an asphalt border:
		 * untagged, painted or artificial turf (Barriers.Runoff.isLikeTrack)
		 */
		public boolean					likeTrack;

		public Runoff(String surface, List<double[][]> ways, boolean area, double width)
		{
			this.surface = surface;
			this.ways = ways;
			this.area = area;
			this.width = width;
			double x0 = Double.POSITIVE_INFINITY, y0 = x0, x1 = Double.NEGATIVE_INFINITY, y1 = x1;
			for (double[][] way : ways)
			{
				for (double[] p : way)
				{
					x0 = Math.min(x0, p[0]);
					y0 = Math.min(y0, p[1]);
					x1 = Math.max(x1, p[0]);
					y1 = Math.max(y1, p[1]);
				}
			}
			minX = x0;
			minY = y0;
			maxX = x1;
			maxY = y1;
		}

		boolean contains(double x, double y)
		{
			if (x < minX || x > maxX || y < minY || y > maxY)
				return false;
			boolean in = false;
			for (double[][] way : ways)
				for (int i = 0; i + 1 < way.length; i++)
				{
					double[] a = way[i], b = way[i + 1];
					if ((a[1] > y) != (b[1] > y) && x < a[0] + (y - a[1]) * (b[0] - a[0]) / (b[1] - a[1]))
						in = !in;
				}
			return in;
		}
	}

	/** what the outline and the kerbs give the track */
	public static final class Plan
	{
		/** how far along the track each segment starts, and (last) the lap's length, m */
		public double[]					alongStart;
		/** the half widths at each segment's start from the outline, left and right (NaN where it gives none); the last is the lap's end */
		public double[][]				halves;
		/** how many segment ends the outline gives both widths, and how many it gives none for */
		public int						outlined, missed;
		/** how many half widths were too far from the track's to be its road's edge */
		public int						refused;
		/** the sides that get curbs */
		public final List<Curb>			curbs	= new ArrayList<Curb>();
		/** where kerbs start and end along the track, m: segments are split there */
		public final List<Double>		ends	= new ArrayList<Double>();
		/** whether there's an outline, and kerbs */
		public boolean					hasKerbOutline, hasKerbs;
		/** the sides that get paved run-off surfaces */
		public final List<SideSurface>	runoffs		= new ArrayList<SideSurface>();
		/** whether there are paved run-off areas */
		public boolean					hasRunoffOutline, hasRunoffs;
		/**
		 * CSR, experimental: the sides whose border becomes a narrow run-off along the
		 * road with no kerb there (a plan border of the run-off's surface, as wide as
		 * it reaches out from the road's edge at the segment's start and end)
		 */
		public final List<RunoffBorder>	runoffBorders	= new ArrayList<RunoffBorder>();
		/**
		 * CSR, experimental: what the run-off borders found along the road's edges
		 * (both sides), in meters of edge: all of it looked at; with a narrow run-off
		 * touching it (before dropping short stretches); in stretches dropped as
		 * shorter than LONG_RUNOFF; with one touching it but wider than NARROW_RUNOFF;
		 * with the nearest one starting further out than RUNOFF_TOUCH (within
		 * RUNOFF_NEAR), and how far out on average
		 */
		public double					runoffEdge, runoffTouching, runoffTooShort, runoffTooWide, runoffTooFar, runoffFarGap;
	}

	/** a side whose border becomes a narrow run-off along the road (CSR, experimental) */
	public static final class RunoffBorder
	{
		public final Segment	segment;
		public final boolean	right;
		/** how far out from the road's edge the run-off reaches at the segment's start and end, m */
		public final double		startWidth, endWidth;
		/** the border's surface: the game's for the run-off's (asphalt or concrete) */
		public final String		surface;
		/**
		 * the kerb between the road and the run-off, at the segment's start and end, m:
		 * the curb inside the border (SegmentSide.curbStartWidth); 0 for none
		 */
		public final double		curbStartWidth, curbEndWidth;

		RunoffBorder(Segment segment, boolean right, double startWidth, double endWidth, String surface, double curbStartWidth,
			double curbEndWidth)
		{
			this.segment = segment;
			this.right = right;
			this.startWidth = startWidth;
			this.endWidth = endWidth;
			this.surface = surface;
			this.curbStartWidth = curbStartWidth;
			this.curbEndWidth = curbEndWidth;
		}

		/** @return whether there's a kerb between the road and the run-off: a curb inside the border */
		public boolean hasCurb()
		{
			return curbStartWidth > 0 || curbEndWidth > 0;
		}
	}

	/**
	 * @param kerbOutline the outline's lines in the editor's frame (null or empty for none)
	 * @param kerbs the kerbs in the editor's frame (null or empty for none)
	 */
	public static Plan plan(TrackContext trackContext, List<double[][]> kerbOutline, 
			List<Kerb> kerbs, List<Runoff> runoffs)
	{
		Plan plan = new Plan();
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int count = segments.size();
		plan.alongStart = new double[count + 1];
		double along = 0;
		for (int s = 0; s < count; s++)
		{
			plan.alongStart[s] = along;
			Point3D[] p = segments.get(s).getPoints();
			int steps = segments.get(s).nbSteps;
			if (p == null || steps <= 0)
				continue;
			int stride = p.length / steps;
			for (int k = 0; k < steps; k++)
				along += stepLength(p, k * stride);
		}
		plan.alongStart[count] = along;
		plan.hasKerbOutline = kerbOutline != null && !kerbOutline.isEmpty();
		plan.hasKerbs = kerbs != null && !kerbs.isEmpty();
		if (plan.hasKerbOutline)
			widths(trackContext, segments, kerbOutline, plan);
		if (plan.hasKerbs)
			for (int hand = 0; hand < 2; hand++)
				curbs(trackContext, segments, hand == 1, kerbs, plan, !trackContext.getVariableBorderWidth());
		plan.hasRunoffs = runoffs != null && !runoffs.isEmpty();
		if (plan.hasRunoffs)
		{
			for (int hand = 0; hand < 2; hand++)
				runoffs(segments, hand == 1, runoffs, plan);
			// CSR, experimental: borders of the narrow run-offs along the road
			if (runoffBordersAllowed(trackContext))
				for (int hand = 0; hand < 2; hand++)
					runoffBorders(trackContext, segments, hand == 1, runoffs, kerbs, plan);
		}
		return plan;
	}

	/**
	 * CSR, experimental: where a run-off of any surface (asphalt, concrete, gravel...;
	 * one like the track, untagged, painted or artificial turf, is paved: asphalt)
	 * starts at the road's edge (within
	 * RUNOFF_TOUCH of it, or of a kerb's outer edge where a kerb is between) and is no
	 * more than NARROW_RUNOFF wide, along at least LONG_RUNOFF of the road, the side's
	 * border becomes the run-off: a plan border of its surface, as wide as it reaches
	 * out at the segment's start and end (where most of the segment is like that), with
	 * the kerb as the curb inside it where there's one. Segments are split where such
	 * a stretch starts and ends.
	 */
	private static void runoffBorders(TrackContext trackContext, SegmentVector segments, boolean right, List<Runoff> runoffs, List<Kerb> kerbs, Plan plan)
	{
		int count = segments.size();
		List<double[]> samples = new ArrayList<double[]>();
		List<Integer> segmentOf = new ArrayList<Integer>();
		List<String> surfaces = new ArrayList<String>();
		// each segment's reach at its start and end, NaN where there's no narrow run-off
		// there, and the kerb between there (0 for none)
		double[][] reach = new double[count][2], kerbAt = new double[count][2];
		List<Double> kerbOf = new ArrayList<Double>();
		for (int s = 0; s < count; s++)
		{
			Segment segment = segments.get(s);
			reach[s][0] = reach[s][1] = Double.NaN;
			Point3D[] p = segment.getPoints();
			if (p == null || segment.nbSteps <= 0)
				continue;
			int stride = p.length / segment.nbSteps;
			double along = plan.alongStart[s];
			for (int k = 0; k < segment.nbSteps; k++)
			{
				int o = k * stride;
				Point3D a = p[o + (right ? Segment.TRACK_START_RIGHT : Segment.TRACK_START_LEFT)];
				Point3D b = p[o + (right ? Segment.TRACK_END_RIGHT : Segment.TRACK_END_LEFT)];
				Point3D oa = p[o + (right ? Segment.TRACK_START_LEFT : Segment.TRACK_START_RIGHT)];
				Point3D ob = p[o + (right ? Segment.TRACK_END_LEFT : Segment.TRACK_END_RIGHT)];
				double middle = stepLength(p, o);
				double dx = b.x - a.x, dy = b.y - a.y, lg = Math.hypot(dx, dy);
				int n = (int) Math.max(1, Math.ceil(lg / SAMPLE));
				// the samples along the step, and at the segment's very start and end
				for (int j = (k == 0 ? -1 : 0); j < n + (k == segment.nbSteps - 1 ? 1 : 0); j++)
				{
					double f = j < 0 ? 0 : j >= n ? 1 : (j + 0.5) / n;
					double ex = a.x + dx * f, ey = a.y + dy * f;
					double ox = ex - (oa.x + (ob.x - oa.x) * f), oy = ey - (oa.y + (ob.y - oa.y) * f), ol = Math.hypot(ox, oy);
					if (ol < 1e-9)
						continue;
					String[] surface = new String[1];
					// a kerb at the road's edge: the run-off is beyond it
					double kerb = kerbs != null && !kerbs.isEmpty() ? width(ex, ey, ox / ol, oy / ol, kerbs, null, false) : 0;
					double[] near = new double[2];
					double out = narrowRunoff(ex, ey, ox / ol, oy / ol, runoffs, surface, kerb, near);
					if (j >= 0 && j < n)
					{
						// the stats: what's beside this bit of the edge
						double bit = middle / n;
						plan.runoffEdge += bit;
						if (!Double.isNaN(out))
							plan.runoffTouching += bit;
						else if (!Double.isNaN(near[0]) && near[0] <= RUNOFF_TOUCH)
							plan.runoffTooWide += bit;
						else if (!Double.isNaN(near[0]) && near[0] <= RUNOFF_NEAR)
						{
							plan.runoffTooFar += bit;
							plan.runoffFarGap += near[0] * bit;
						}
					}
					if (Double.isNaN(out))
						kerb = 0;
					if (j < 0 || j >= n)
					{
						reach[s][j < 0 ? 0 : 1] = out;
						kerbAt[s][j < 0 ? 0 : 1] = kerb;
						continue;
					}
					// along, whether it's there, its reach, and where on the edge and which way out
					samples.add(new double[] { along + middle * f, Double.isNaN(out) ? 0 : 1, out, ex, ey, ox / ol, oy / ol });
					surfaces.add(surface[0]);
					segmentOf.add(s);
					kerbOf.add(kerb);
				}
				along += middle;
			}
		}
		int n = samples.size();
		if (n == 0)
			return;
		boolean[] has = new boolean[n];
		for (int i = 0; i < n; i++)
			has[i] = samples.get(i)[1] > 0;
		settle(has, samples, true);
		settle(has, samples, false);
		// only long stretches
		double lap = samples.get(n - 1)[0] + SAMPLE;
		for (int i = 0; i < n; i++)
		{
			if (!has[i] || i > 0 && has[i - 1])
				continue;
			int j = i;
			while (j + 1 < n && has[j + 1])
				j++;
			boolean wraps = i == 0 && has[n - 1];
			double length = samples.get(j)[0] - samples.get(i)[0] + SAMPLE;
			if (!wraps && length < LONG_RUNOFF)
			{
				for (int m = i; m <= j; m++)
					has[m] = false;
				plan.runoffTooShort += length;
			}
		}
		// where a stretch starts or ends: where the run-off's outline meets the edge
		java.util.function.Predicate<double[]> narrow = q -> {
			double kerb = kerbs != null && !kerbs.isEmpty() ? width(q[0], q[1], q[2], q[3], kerbs, null, false) : 0;
			return !Double.isNaN(narrowRunoff(q[0], q[1], q[2], q[3], runoffs, new String[1], kerb, new double[2]));
		};
		double[] edgeAt = new double[n];
		for (int i = 0; i + 1 < n; i++)
			edgeAt[i] = has[i] != has[i + 1] ? crossing(samples.get(i), samples.get(i + 1), 3, narrow) : Double.NaN;
		for (int i = 0; i < n; i++)
			if (has[i] != has[(i + 1) % n] && (i + 1 < n))
				plan.ends.add(edgeAt[i]);
		// where a stretch ends square (along the track, and the run-off's width there)
		List<double[]> squareEnds = new ArrayList<double[]>();
		// a short piece at each end of a stretch, split off, where the border tapers from
		// its neighbour's width (see the ends below): the border and side strips meet
		// there, with no step across (a crack where their heights differ)
		for (int i = 1; i < n; i++)
		{
			if (!has[i] || has[i - 1])
				continue;
			int j = i;
			while (j + 1 < n && has[j + 1])
				j++;
			double start = edgeAt[i - 1];
			boolean ends = j + 1 < n;
			double end = ends ? edgeAt[j] : samples.get(j)[0] + SAMPLE / 2;
			double length = end - start;
			double in = taper(samples, i, j, true), out = ends ? taper(samples, i, j, false) : 0;
			// a run-off whose outline ends square across (still about as wide at its
			// last bit as near its end): its border as wide right to the end, no
			// tapered piece (that's for a run-off that narrows to its end)
			if (square(samples, i, j, true))
			{
				in = 0;
				squareEnds.add(new double[] { start, samples.get(i)[2] });
			}
			if (ends && square(samples, i, j, false))
			{
				out = 0;
				squareEnds.add(new double[] { end, samples.get(j)[2] });
			}
			// at most half the stretch
			if (in + out > length / 2)
			{
				double k = length / 2 / (in + out);
				in *= k;
				out *= k;
			}
			if (in > 0)
				plan.ends.add(start + in);
			if (ends && out > 0)
				plan.ends.add(end - out);
		}
		List<RunoffBorder> found = new ArrayList<RunoffBorder>();
		for (int s = 0; s < count; s++)
		{
			int with = 0, all = 0, kerbed = 0;
			double widestKerb = 0;
			Map<String, Integer> counts = new java.util.LinkedHashMap<String, Integer>();
			for (int i = 0; i < n; i++)
				if (segmentOf.get(i) == s)
				{
					all++;
					if (has[i])
					{
						with++;
						counts.merge(surfaces.get(i), 1, Integer::sum);
						if (kerbOf.get(i) > 0)
						{
							kerbed++;
							widestKerb = Math.max(widestKerb, kerbOf.get(i));
						}
					}
				}
			if (all == 0 || with * 2 < all)
				continue;
			String best = null;
			for (Map.Entry<String, Integer> e : counts.entrySet())
				if (best == null || e.getValue() > counts.get(best))
					best = e.getKey();
			// the reach at its ends; where one end has none (the stretch starts or ends
			// just inside the segment), the other end's; neither, the border stays
			double start = reach[s][0], end = reach[s][1];
			if (Double.isNaN(start))
				start = end;
			if (Double.isNaN(end))
				end = start;
			if (Double.isNaN(start))
				continue;
			// the kerb between, where most of it has one: as wide as at its ends, else its widest
			double curbStart = 0, curbEnd = 0;
			if (kerbed * 2 >= with)
			{
				// (no kerb at one end, but at the other: the kerb starts or stops there, or
				// tapers to a point there, and the curb tapers from nothing at that end;
				// none at either, the kerb is inside the segment: its widest)
				boolean atStart = kerbAt[s][0] > 0, atEnd = kerbAt[s][1] > 0;
				curbStart = atStart ? kerbAt[s][0] : atEnd ? 0 : widestKerb;
				curbEnd = atEnd ? kerbAt[s][1] : atStart ? 0 : widestKerb;
			}
			String surface = gameSurface(best);
			found.add(new RunoffBorder(segments.get(s), right, round(Math.max(start, curbStart)), round(Math.max(end, curbEnd)),
				surface, round(curbStart), round(curbEnd)));
		}
		// the ends of each stretch: the border tapers from the width of the border
		// beside it (none: 0), along the short end piece split off for it, so the strips
		// meet; the curb inside too, no wider than the border
		java.util.Set<Segment> bordered = java.util.Collections.newSetFromMap(new IdentityHashMap<Segment, Boolean>());
		for (RunoffBorder r : found)
			bordered.add(r.segment);
		for (RunoffBorder r : found)
		{
			int s = segments.indexOf(r.segment);
			Segment previous = segments.get((s - 1 + count) % count), next = segments.get((s + 1) % count);
			double startWidth = r.startWidth, endWidth = r.endWidth, curbStart = r.curbStartWidth, curbEnd = r.curbEndWidth;
			double[] squareStart = squareEnd(squareEnds, plan.alongStart[s]);
			double[] squareEnd = s + 1 < count ? squareEnd(squareEnds, plan.alongStart[s + 1]) : null;
			if (!bordered.contains(previous))
			{
				// (a square end: as wide as the run-off there)
				startWidth = squareStart != null ? round(squareStart[1]) : neighbourWidth(trackContext, previous, right, false);
				curbStart = Math.min(curbStart, startWidth);
			}
			if (!bordered.contains(next))
			{
				endWidth = squareEnd != null ? round(squareEnd[1]) : neighbourWidth(trackContext, next, right, true);
				curbEnd = Math.min(curbEnd, endWidth);
			}
			// on the inside of a curve, short of its centre (the road's apex wide for its
			// radius): past it the game folds the border over, and the side's inner edge
			// with it, which nothing then can be built out from
			double startMost = insideRoom(trackContext, segments, s, right), endMost = insideRoom(trackContext, segments, (s + 1) % count, right);
			startWidth = Math.min(startWidth, startMost);
			endWidth = Math.min(endWidth, endMost);
			curbStart = Math.min(curbStart, startWidth);
			curbEnd = Math.min(curbEnd, endWidth);
			plan.runoffBorders.add(new RunoffBorder(r.segment, right, startWidth, endWidth, r.surface, curbStart, curbEnd));
		}
	}

	/**
	 * @return how wide a border (a run-off's or a curb) can be at the segment end (the start of segment s,
	 *         the end of the one before it) on that hand, m: on the inside of a curve
	 *         either side of it, its radius there less the road's half width and
	 *         CENTRE_GAP (rounded down to the centimetre); else no limit
	 */
	private static double insideRoom(TrackContext trackContext, SegmentVector segments, int s, boolean right)
	{
		int count = segments.size();
		double room = Double.POSITIVE_INFINITY;
		for (int k = 0; k < 2; k++)
		{
			// the segment starting there (k 0), and the one ending there (k 1)
			Segment segment = segments.get(k == 0 ? s : (s - 1 + count) % count);
			if (!(segment instanceof Curve) || right != segment.getType().equals("rgt"))
				continue;
			Curve curve = (Curve) segment;
			double[] widths = segment.getValidMainWidths(trackContext);
			double half = k == 0 ? widths[right ? 1 : 0] : widths[right ? 3 : 2];
			double radius = k == 0 ? curve.getRadiusStart() : curve.getValidRadiusEnd();
			room = Math.min(room, Math.max(0, Math.floor((radius - half - CENTRE_GAP) * 100) / 100));
		}
		return room;
	}

	/** how far short of a curve's centre a border on its inside ends, m */
	private static final double	CENTRE_GAP	= 0.1;

	/**
	 * Sides on the inside of a curve made no wider than to reach CENTRE_GAP short of
	 * its centre (with the border inside them and the barrier's width): past it the
	 * game folds the side and its barrier over. At an end two segments share, the
	 * least room of both, so the corner stays one. The last step of the barrier
	 * import, whatever made the side that wide (a barrier beyond the centre, a
	 * zipper's lines meeting past it).
	 *
	 * @param count set to how many sides were narrowed
	 * @return the undo step, null when nothing changed
	 */
	public static UndoInterface capSidesAtCentres(TrackContext trackContext, int[] count)
	{
		count[0] = 0;
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int n = segments.size();
		Step step = new Step(segments, "narrowing the sides that reach past their curves' centres");
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State[] states = new GameSides.State[n];
			GameSides.State state = GameSides.first(right, trackContext);
			for (int s = 0; s < n; s++)
				states[s] = state = GameSides.next(state, segments.get(s), right, trackContext);
			// the room at each segment's start (the end of the one before)
			double[] room = new double[n];
			for (int c = 0; c < n; c++)
			{
				room[c] = Double.POSITIVE_INFINITY;
				for (int k = 0; k < 2; k++)
				{
					int s = k == 0 ? c : (c - 1 + n) % n;
					Segment segment = segments.get(s);
					if (!(segment instanceof Curve) || right != segment.getType().equals("rgt"))
						continue;
					Curve curve = (Curve) segment;
					double[] widths = segment.getValidMainWidths(trackContext);
					GameSides.State st = states[s];
					double half = k == 0 ? widths[right ? 1 : 0] : widths[right ? 3 : 2];
					double radius = k == 0 ? curve.getRadiusStart() : curve.getValidRadiusEnd();
					double border = k == 0 ? st.borderStartWidth : st.borderEndWidth;
					double barrier = Double.isNaN(st.barrierWidth) ? 0 : st.barrierWidth;
					double r = radius - half - (Double.isNaN(border) ? 0 : border) - barrier - CENTRE_GAP;
					room[c] = Math.min(room[c], Math.max(0, Math.floor(r * 100) / 100));
				}
			}
			for (int s = 0; s < n; s++)
			{
				GameSides.State st = states[s];
				double start = st.sideStartWidth, end = st.sideEndWidth;
				double capStart = room[s], capEnd = room[(s + 1) % n];
				if (!(start > capStart) && !(end > capEnd))
					continue;
				Segment segment = segments.get(s);
				SegmentSide side = right ? segment.getRight() : segment.getLeft();
				step.before(segment);
				side.setSideStartWidth(Math.min(start, capStart));
				side.setSideEndWidth(Math.min(end, capEnd));
				count[0]++;
			}
		}
		return step.finish();
	}

	/**
	 * @return whether a stretch of run-off ends square at its start (else its end):
	 *         its reach at the stretch's end-most bit SQUARE_END or more of its widest
	 *         near there (within TAPER_MIN * 3)
	 */
	private static boolean square(List<double[]> samples, int first, int last, boolean atStart)
	{
		double[] end = samples.get(atStart ? first : last);
		if (end.length <= 2 || Double.isNaN(end[2]))
			return false;
		double widest = 0;
		for (int i = first; i <= last; i++)
		{
			double[] sample = samples.get(i);
			if (Math.abs(sample[0] - end[0]) <= TAPER_MIN * 3 && !Double.isNaN(sample[2]))
				widest = Math.max(widest, sample[2]);
		}
		return widest > 0 && end[2] >= SQUARE_END * widest;
	}

	/** how wide a run-off still is at its end-most bit, of its widest near there, to end square */
	private static final double	SQUARE_END	= 0.7;

	/** @return the square stretch end at a segment end there (within SQUARE_NEAR), null for none */
	private static double[] squareEnd(List<double[]> squareEnds, double along)
	{
		for (double[] end : squareEnds)
			if (Math.abs(end[0] - along) <= SQUARE_NEAR)
				return end;
		return null;
	}

	/** how far a segment end can be from where a run-off ends square and be that end, m (a cut no nearer an end than the import's KEEP_END isn't made) */
	private static final double	SQUARE_NEAR	= 2.5;

	/** how long a run-off border's tapered end is at least, m */
	public static final double	TAPER_MIN	= 3;

	/**
	 * @return how long the tapered end of a stretch of run-off is: twice as long as
	 *         the run-off is wide near that end (its widest within TAPER_MIN * 3),
	 *         at least TAPER_MIN
	 * @param first the stretch's first sample, last its last
	 * @param atStart the stretch's start, else its end
	 */
	private static double taper(List<double[]> samples, int first, int last, boolean atStart)
	{
		double from = samples.get(atStart ? first : last)[0], widest = 0;
		for (int i = first; i <= last; i++)
		{
			double[] sample = samples.get(i);
			if (Math.abs(sample[0] - from) <= TAPER_MIN * 3 && sample.length > 2 && !Double.isNaN(sample[2]))
				widest = Math.max(widest, sample[2]);
		}
		return Math.max(TAPER_MIN, 2 * widest);
	}

	/**
	 * @return the width of the border of the side beside a stretch of run-off, where
	 *         it meets it: at the end of the side before it, or the start of the one
	 *         after it; 0 for none
	 */
	private static double neighbourWidth(TrackContext trackContext, Segment segment, boolean right, boolean atStart)
	{
		GameSides.State state = GameSides.of(segment, right, trackContext);
		if (state == null || "no border".equals(state.borderStyle))
			return 0;
		double width = atStart ? state.borderStartWidth : state.borderEndWidth;
		return Double.isNaN(width) || width < 0 ? 0 : round(width);
	}

	/**
	 * @return whether narrow run-offs can become the sides' borders: CSR's variable
	 *         widths (experimental), and a road whose segments have their own widths,
	 *         from the outline: with one width all round, the track's edge isn't the
	 *         real road's, so where a run-off starts from it means nothing
	 */
	public static boolean runoffBordersAllowed(TrackContext trackContext)
	{
		return trackContext.getVariableTrackWidth() && trackContext.getTrackData() != null && trackContext.getTrackData().hasVariableWidth();
	}

	/** to a centimetre */
	private static double round(double v)
	{
		return Math.round(v * 100.0) / 100.0;
	}

	/**
	 * @return the game's surface for a run-off's (Barriers.surface already gave the
	 *         game's: asphalt, concrete, gravel, sand, grass, dirt), asphalt for none
	 */
	private static String gameSurface(String surface)
	{
		return surface == null || surface.isEmpty() ? "asphalt" : surface;
	}

	/**
	 * @return how far out from the road's edge (ex, ey) the narrow run-off there
	 *         reaches, m, looking out along (ux, uy): the nearest run-off that starts
	 *         within RUNOFF_TOUCH of the edge, or of the kerb's outer edge, and is no
	 *         more than NARROW_RUNOFF wide beyond the kerb; NaN for none
	 * @param surface gets its surface
	 * @param kerb how wide the kerb at the edge is, m (0 for none)
	 */
	private static double narrowRunoff(double ex, double ey, double ux, double uy, List<Runoff> runoffs, String[] surface, double kerb)
	{
		return narrowRunoff(ex, ey, ux, uy, runoffs, surface, kerb, null);
	}

	/** how far out from the road's edge a run-off counts as near it, for the run-off borders' stats */
	private static final double	RUNOFF_NEAR	= 15;

	/**
	 * @param nearest gets the nearest run-off's gap beyond the edge (or the kerb's
	 *        outer edge) and its width beyond the kerb, m (NaN for none); null for none
	 */
	private static double narrowRunoff(double ex, double ey, double ux, double uy, List<Runoff> runoffs, String[] surface, double kerb,
		double[] nearest2)
	{
		double nearestAny = Double.POSITIVE_INFINITY;
		if (nearest2 != null)
			nearest2[0] = nearest2[1] = Double.NaN;
		double ox = ex - ux * INSIDE, oy = ey - uy * INSIDE, reach = INSIDE + MAX_RUNOFF;
		double qx = ox + ux * reach, qy = oy + uy * reach;
		double x0 = Math.min(ox, qx), x1 = Math.max(ox, qx), y0 = Math.min(oy, qy), y1 = Math.max(oy, qy);
		double nearest = Double.POSITIVE_INFINITY, out = Double.NaN;
		// every stretch of the ray inside a run-off (enter, leave)
		List<double[]> spans = new ArrayList<double[]>();
		for (Runoff runoff : runoffs)
		{
			// any surface: a narrow one at the road's edge is part of the track's side
			// (paved, gravel...), and one like the track (untagged, painted, artificial
			// turf) is paved: asphalt
			if (runoff.maxX < x0 || runoff.minX > x1 || runoff.maxY < y0 || runoff.minY > y1)
				continue;
			for (double[][] q : runoff.ways)
			{
				double[] ts = new double[q.length];
				// (and how much each edge it crosses runs out along the line: |cos|)
				double[][] crossed = new double[q.length][];
				int hits = 0;
				for (int i = 0; i + 1 < q.length; i++)
				{
					double t = hit(ox, oy, ux, uy, q[i], q[i + 1]);
					if (!Double.isNaN(t) && t <= reach)
					{
						double ex2 = q[i + 1][0] - q[i][0], ey2 = q[i + 1][1] - q[i][1], el = Math.hypot(ex2, ey2);
						crossed[hits] = new double[] { t, el < 1e-9 ? 0 : Math.abs(ex2 * ux + ey2 * uy) / el };
						ts[hits++] = t;
					}
				}
				if (hits == 0)
					continue;
				Arrays.sort(ts, 0, hits);
				Arrays.sort(crossed, 0, hits, (u, v) -> Double.compare(u[0], v[0]));
				boolean inside = inside(ox, oy, q);
				double enter = inside ? 0 : Double.NaN;
				boolean inFirst = inside;
				double first = enter, firstAlong = 1;
				for (int i = 0; i < hits; i++)
				{
					if (!inFirst)
					{
						first = ts[i];
						firstAlong = crossed[i][1];
					}
					else
						spans.add(new double[] { first, ts[i], firstAlong, crossed[i][1] });
					inFirst = !inFirst;
				}
				for (int i = 0; i < hits; i++)
				{
					if (!inside)
						enter = ts[i];
					else
					{
						// the nearest run-off of all, for the stats
						if (nearest2 != null && ts[i] > INSIDE + kerb + 0.1 && enter < nearestAny)
						{
							nearestAny = enter;
							nearest2[0] = Math.max(0, enter - INSIDE - kerb);
							nearest2[1] = ts[i] - Math.max(enter, INSIDE + kerb);
						}
						// from the road's edge: where it starts, and how far out it reaches
						if (enter <= INSIDE + kerb + RUNOFF_TOUCH && ts[i] > INSIDE + kerb + 0.1 && enter < nearest)
						{
							nearest = enter;
							out = ts[i] - INSIDE;
							surface[0] = runoff.likeTrack ? "asphalt" : runoff.surface;
						}
						break;
					}
					inside = !inside;
				}
			}
		}
		// on into a run-off beside it: two areas mapped side by side along the road,
		// with an edge between them that runs out across the run-off, are one run-off
		// (out to the shared edge, where the line out crosses it near the road, the
		// border would narrow to a notch there). Not over an edge along the road: a wider
		// run-off mapped beyond a narrow one is the side's
		if (!Double.isNaN(out))
			for (boolean longer = true; longer;)
			{
				longer = false;
				for (double[] span : spans)
					if (Math.abs(span[0] - (out + INSIDE)) <= RUNOFF_JOIN && span[2] >= RUNOFF_ACROSS && span[1] - INSIDE > out + 1e-9
						&& leftAcross(spans, out + INSIDE))
					{
						out = span[1] - INSIDE;
						longer = true;
					}
			}
		return out - kerb <= NARROW_RUNOFF ? out : Double.NaN;
	}

	/** how near a run-off can start to where the one before it ends along a line out from the road, and go on from it, m */
	private static final double	RUNOFF_JOIN	= 0.05;
	/** how much an edge between two run-offs runs out along the line out, at least (|cos|, 45 degrees), for one to go on from the other */
	private static final double	RUNOFF_ACROSS	= 0.7;

	/** @return whether a run-off the line out leaves at t is left over an edge that runs out across the run-off */
	private static boolean leftAcross(List<double[]> spans, double t)
	{
		for (double[] span : spans)
			if (Math.abs(span[1] - t) <= 1e-9)
				return span[3] >= RUNOFF_ACROSS;
		return false;
	}

	private static void runoffs(SegmentVector segments, boolean right, List<Runoff> runoffs, Plan plan)
	{
		int count = segments.size();
		List<double[]> samples = new ArrayList<double[]>();
		List<String> surfaces = new ArrayList<String>();
		List<Integer> segmentOf = new ArrayList<Integer>();
		for (int s = 0; s < count; s++)
		{
			Segment segment = segments.get(s);
			Point3D[] p = segment.getPoints();
			if (p == null || segment.nbSteps <= 0)
				continue;
			int stride = p.length / segment.nbSteps;
			double along = plan.alongStart[s];
			for (int k = 0; k < segment.nbSteps; k++)
			{
				int o = k * stride;
				Point3D a = p[o + (right ? Segment.TRACK_START_RIGHT : Segment.TRACK_START_LEFT)];
				Point3D b = p[o + (right ? Segment.TRACK_END_RIGHT : Segment.TRACK_END_LEFT)];
				Point3D oa = p[o + (right ? Segment.TRACK_START_LEFT : Segment.TRACK_START_RIGHT)];
				Point3D ob = p[o + (right ? Segment.TRACK_END_LEFT : Segment.TRACK_END_RIGHT)];
				double middle = stepLength(p, o);
				double dx = b.x - a.x, dy = b.y - a.y, lg = Math.hypot(dx, dy);
				int n = (int) Math.max(1, Math.ceil(lg / SAMPLE));
				for (int j = 0; j < n; j++)
				{
					double f = (j + 0.5) / n;
					double ex = a.x + dx * f, ey = a.y + dy * f;
					double ox = ex - (oa.x + (ob.x - oa.x) * f), oy = ey - (oa.y + (ob.y - oa.y) * f), ol = Math.hypot(ox, oy);
					if (ol < 1e-9)
						continue;
					// sample just outside the road/curb edge
					double sx = ex + (ox / ol) * (KERB_REACH + 0.5);
					double sy = ey + (oy / ol) * (KERB_REACH + 0.5);
					String found = null;
					for (Runoff r : runoffs)
						if (r.contains(sx, sy))
						{
							found = r.surface;
							break;
						}
					// along, whether it's there, and where it's looked for
					samples.add(new double[] { along + middle * f, found != null ? 1 : 0, sx, sy });
					surfaces.add(found);
					segmentOf.add(s);
				}
				along += middle;
			}
		}
		int n = samples.size();
		if (n == 0)
			return;
		boolean[] has = new boolean[n];
		for (int i = 0; i < n; i++)
			has[i] = samples.get(i)[1] > 0;
		settle(has, samples, true);
		settle(has, samples, false);
		// where the run-off's outline is, between the two samples
		java.util.function.Predicate<double[]> inside = q -> {
			for (Runoff r : runoffs)
				if (r.contains(q[0], q[1]))
					return true;
			return false;
		};
		for (int i = 0; i + 1 < n; i++)
			if (has[i] != has[i + 1])
				plan.ends.add(crossing(samples.get(i), samples.get(i + 1), 2, inside));
		for (int s = 0; s < count; s++)
		{
			int with = 0, all = 0;
			Map<String, Integer> counts = new java.util.LinkedHashMap<String, Integer>();
			for (int i = 0; i < n; i++)
				if (segmentOf.get(i) == s)
				{
					all++;
					if (has[i] && surfaces.get(i) != null)
					{
						with++;
						counts.merge(surfaces.get(i), 1, Integer::sum);
					}
				}
			if (all == 0 || with * 2 < all)
				continue;
			String best = null;
			for (Map.Entry<String, Integer> e : counts.entrySet())
				if (best == null || e.getValue() > counts.get(best))
					best = e.getKey();
			if (best != null)
				plan.runoffs.add(new SideSurface(segments.get(s), right, best, with / (double) all));
		}
	}

	/** @return how long the step from point o is, along the road's middle, m */
	private static double stepLength(Point3D[] p, int o)
	{
		double sx = (p[o + Segment.TRACK_START_LEFT].x + p[o + Segment.TRACK_START_RIGHT].x) / 2;
		double sy = (p[o + Segment.TRACK_START_LEFT].y + p[o + Segment.TRACK_START_RIGHT].y) / 2;
		double ex = (p[o + Segment.TRACK_END_LEFT].x + p[o + Segment.TRACK_END_RIGHT].x) / 2;
		double ey = (p[o + Segment.TRACK_END_LEFT].y + p[o + Segment.TRACK_END_RIGHT].y) / 2;
		return Math.hypot(ex - sx, ey - sy);
	}

	/** The half widths at each segment's start (and the lap's end) from the outline. */
	private static void widths(TrackContext trackContext, SegmentVector segments, List<double[][]> outline, Plan plan)
	{
		int count = segments.size();
		plan.halves = new double[count + 1][];
		for (int s = 0; s <= count; s++)
		{
			// where the segment starts, or (the last) where the last one ends
			Segment segment = segments.get(Math.min(s, count - 1));
			Point3D[] p = segment.getPoints();
			if (p == null || segment.nbSteps <= 0)
			{
				plan.halves[s] = new double[] { Double.NaN, Double.NaN };
				continue;
			}
			int o = s < count ? 0 : (segment.nbSteps - 1) * (p.length / segment.nbSteps);
			Point3D l = p[o + (s < count ? Segment.TRACK_START_LEFT : Segment.TRACK_END_LEFT)];
			Point3D r = p[o + (s < count ? Segment.TRACK_START_RIGHT : Segment.TRACK_END_RIGHT)];
			double nx = r.x - l.x, ny = r.y - l.y, lg = Math.hypot(nx, ny);
			if (lg < 1e-9)
			{
				plan.halves[s] = new double[] { Double.NaN, Double.NaN };
				continue;
			}
			nx /= lg;
			ny /= lg;
			// the track's half widths there now
			double[] now = segment.getValidMainWidths(trackContext);
			double nowLeft = s < count ? now[0] : now[2], nowRight = s < count ? now[1] : now[3];
			// from the center line (the half widths are from it, not from halfway between
			// the edges: with the edges unequal that's to one side of it, and the widths
			// measured from there would shift the road sideways)
			double cx = l.x + nx * nowLeft, cy = l.y + ny * nowLeft;
			double[] half = new double[2];
			for (int side = 0; side < 2; side++)
			{
				// to the left (side 0) and the right, each at five places around the end, the middle one used
				double dx = side == 0 ? -nx : nx, dy = side == 0 ? -ny : ny;
				List<Double> found = new ArrayList<Double>();
				for (int k = -2; k <= 2; k++)
				{
					double ox = cx + ny * k * END_SPREAD / 2, oy = cy - nx * k * END_SPREAD / 2;
					double t = cast(ox, oy, dx, dy, outline);
					if (!Double.isNaN(t))
						found.add(t);
				}
				if (found.size() < 3)
				{
					half[side] = Double.NaN;
					continue;
				}
				java.util.Collections.sort(found);
				double h = found.get(found.size() / 2);
				if (Math.abs(h - (side == 0 ? nowLeft : nowRight)) > MAX_CHANGE)
				{
					plan.refused++;
					half[side] = Double.NaN;
					continue;
				}
				half[side] = Math.round(h * 1000) / 1000.0;
			}
			plan.halves[s] = half;
			// (the lap's end is where it starts)
			if (s == count)
				continue;
			if (!Double.isNaN(half[0]) && !Double.isNaN(half[1]))
				plan.outlined++;
			else if (Double.isNaN(half[0]) && Double.isNaN(half[1]))
				plan.missed++;
		}
	}

	/** @return how far the nearest of the lines is from (ox, oy) the way (dx, dy) goes, between MIN_HALF and MAX_HALF; NaN for none */
	private static double cast(double ox, double oy, double dx, double dy, List<double[][]> lines)
	{
		double best = Double.NaN;
		double qx = ox + dx * MAX_HALF, qy = oy + dy * MAX_HALF;
		double x0 = Math.min(ox, qx), x1 = Math.max(ox, qx), y0 = Math.min(oy, qy), y1 = Math.max(oy, qy);
		for (double[][] q : lines)
			for (int i = 0; i + 1 < q.length; i++)
			{
				if (Math.max(q[i][0], q[i + 1][0]) < x0 || Math.min(q[i][0], q[i + 1][0]) > x1 || Math.max(q[i][1], q[i + 1][1]) < y0
					|| Math.min(q[i][1], q[i + 1][1]) > y1)
					continue;
				double t = hit(ox, oy, dx, dy, q[i], q[i + 1]);
				if (!Double.isNaN(t) && t >= MIN_HALF && t <= MAX_HALF && (Double.isNaN(best) || t < best))
					best = t;
			}
		return best;
	}

	/** @return how far along the ray o + t d the piece a to b is, NaN when the ray's line misses it or it's behind */
	private static double hit(double ox, double oy, double dx, double dy, double[] a, double[] b)
	{
		double ex = b[0] - a[0], ey = b[1] - a[1];
		double den = dx * ey - dy * ex;
		if (Math.abs(den) < 1e-12)
			return Double.NaN;
		double wx = a[0] - ox, wy = a[1] - oy;
		double t = (wx * ey - wy * ex) / den, u = (wx * dy - wy * dx) / den;
		return u < 0 || u > 1 || t < 0 ? Double.NaN : t;
	}

	/**
	 * @return which of the kerbs give the road a curb somewhere: the ones nearest its
	 *         edge, either side, as Import barriers finds them (one beyond another isn't)
	 */
	public static boolean[] usedKerbs(TrackContext trackContext, List<Kerb> kerbs)
	{
		boolean[] used = new boolean[kerbs.size()];
		if (kerbs.isEmpty())
			return used;
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int[] chosen = new int[1];
		for (int hand = 0; hand < 2; hand++)
		{
			boolean right = hand == 1;
			for (Segment segment : segments)
			{
				Point3D[] p = segment.getPoints();
				if (p == null || segment.nbSteps <= 0)
					continue;
				int stride = p.length / segment.nbSteps;
				for (int k = 0; k < segment.nbSteps; k++)
				{
					int o = k * stride;
					Point3D a = p[o + (right ? Segment.TRACK_START_RIGHT : Segment.TRACK_START_LEFT)];
					Point3D b = p[o + (right ? Segment.TRACK_END_RIGHT : Segment.TRACK_END_LEFT)];
					Point3D oa = p[o + (right ? Segment.TRACK_START_LEFT : Segment.TRACK_START_RIGHT)];
					Point3D ob = p[o + (right ? Segment.TRACK_END_LEFT : Segment.TRACK_END_RIGHT)];
					double dx = b.x - a.x, dy = b.y - a.y, lg = Math.hypot(dx, dy);
					int n = (int) Math.max(1, Math.ceil(lg / SAMPLE));
					for (int j = 0; j < n; j++)
					{
						double f = (j + 0.5) / n;
						double ex = a.x + dx * f, ey = a.y + dy * f;
						double ox = ex - (oa.x + (ob.x - oa.x) * f), oy = ey - (oa.y + (ob.y - oa.y) * f), ol = Math.hypot(ox, oy);
						if (ol < 1e-9)
							continue;
						width(ex, ey, ox / ol, oy / ol, kerbs, chosen, !trackContext.getVariableBorderWidth());
						if (chosen[0] >= 0)
							used[chosen[0]] = true;
					}
				}
			}
		}
		return used;
	}

	/** The curbs on one hand's sides, and where the kerbs along them start and end. */
	private static void curbs(TrackContext trackContext, SegmentVector segments, boolean right, List<Kerb> kerbs, Plan plan, boolean fixed)
	{
		int count = segments.size();
		// along the road's edge, the kerb's width out from it at each place (0 for none)
		List<double[]> samples = new ArrayList<double[]>();
		List<Integer> segmentOf = new ArrayList<Integer>();
		for (int s = 0; s < count; s++)
		{
			Segment segment = segments.get(s);
			Point3D[] p = segment.getPoints();
			if (p == null || segment.nbSteps <= 0)
				continue;
			int stride = p.length / segment.nbSteps;
			double along = plan.alongStart[s];
			for (int k = 0; k < segment.nbSteps; k++)
			{
				int o = k * stride;
				Point3D a = p[o + (right ? Segment.TRACK_START_RIGHT : Segment.TRACK_START_LEFT)];
				Point3D b = p[o + (right ? Segment.TRACK_END_RIGHT : Segment.TRACK_END_LEFT)];
				Point3D oa = p[o + (right ? Segment.TRACK_START_LEFT : Segment.TRACK_START_RIGHT)];
				Point3D ob = p[o + (right ? Segment.TRACK_END_LEFT : Segment.TRACK_END_RIGHT)];
				double middle = stepLength(p, o);
				double dx = b.x - a.x, dy = b.y - a.y, lg = Math.hypot(dx, dy);
				int n = (int) Math.max(1, Math.ceil(lg / SAMPLE));
				for (int j = 0; j < n; j++)
				{
					double f = (j + 0.5) / n;
					double ex = a.x + dx * f, ey = a.y + dy * f;
					// out: from the other edge across to this one
					double ox = ex - (oa.x + (ob.x - oa.x) * f), oy = ey - (oa.y + (ob.y - oa.y) * f), ol = Math.hypot(ox, oy);
					if (ol < 1e-9)
						continue;
					int[] chosen = new int[1];
					double w = width(ex, ey, ox / ol, oy / ol, kerbs, chosen, fixed);
					// along, the kerb's width, where on the edge, and which kerb
					samples.add(new double[] { along + middle * f, w, ex, ey, chosen[0] });
					segmentOf.add(s);
				}
				along += middle;
			}
		}
		int n = samples.size();
		if (n == 0)
			return;
		// short kerbs and short gaps between them left out
		boolean[] kerb = new boolean[n];
		for (int i = 0; i < n; i++)
			kerb[i] = samples.get(i)[1] > 0;
		settle(kerb, samples, true);
		settle(kerb, samples, false);
		// (where the lap starts is a segment end already)
		for (int i = 0; i + 1 < n; i++)
			if (kerb[i] != kerb[i + 1])
				plan.ends.add(kerbEnd(samples, kerb, i, kerbs));
		// each segment's side: a curb where most of it has a kerb, as wide as the kerbs nearest its ends
		double[][] widths = new double[count][];
		double[] found = new double[count];
		for (int s = 0; s < count; s++)
		{
			int first = -1, last = -1, with = 0, all = 0;
			for (int i = 0; i < n; i++)
				if (segmentOf.get(i) == s)
				{
					all++;
					if (kerb[i])
					{
						with++;
						if (first < 0)
							first = i;
						last = i;
					}
				}
			if (all == 0 || with * 2 < all)
				continue;
			widths[s] = new double[] { nearWidth(samples, kerb, first, 1), nearWidth(samples, kerb, last, -1) };
			found[s] = with / (double) all;
		}
		// where one segment's curb goes on into the next's, one width at the end between
		// them, the kerb's there (both sides of it), so a kerb that narrows or widens is
		// one taper, not a step at each segment's end
		for (int s = 0; s < count; s++)
		{
			int t = (s + 1) % count;
			if (t == s || widths[s] == null || widths[t] == null)
				continue;
			double join = Math.round((widths[s][1] + widths[t][0]) / 2 * 1000) / 1000.0;
			widths[s][1] = join;
			widths[t][0] = join;
		}
		for (int s = 0; s < count; s++)
			if (widths[s] != null)
			{
				// on the inside of a curve, short of its centre, as a run-off's border
				// (insideRoom: the same at an end two segments share)
				double start = Math.min(widths[s][0], insideRoom(trackContext, segments, s, right));
				double end = Math.min(widths[s][1], insideRoom(trackContext, segments, (s + 1) % count, right));
				plan.curbs.add(new Curb(segments.get(s), right, start, end, found[s]));
			}
	}

	/**
	 * @return how far along the track the kerb starts or ends between samples i and
	 *         i + 1 (one has a kerb, the other none): where the line across the track
	 *         through OpenStreetMap's kerb's end is, so it's the same place however the
	 *         segments (and so the samples) fall; halfway between them when the kerb
	 *         there is an area, or none of its ends is near
	 */
	private static double kerbEnd(List<double[]> samples, boolean[] kerb, int i, List<Kerb> kerbs)
	{
		double[] a = samples.get(i), b = samples.get(i + 1);
		double halfway = (a[0] + b[0]) / 2;
		// the kerb: the one found at the sample with it, else the nearest found that way
		int with = kerb[i] ? i : i + 1, way = kerb[i] ? -1 : 1;
		int index = -1;
		for (int k = with, m = 0; k >= 0 && k < samples.size() && m <= KERB_END_SAMPLES && index < 0; k += way, m++)
			if (kerb[k] && samples.get(k)[4] >= 0)
				index = (int) samples.get(k)[4];
		if (index < 0 || kerbs.get(index).area)
			return halfway;
		double ex = b[2] - a[2], ey = b[3] - a[3], lg = ex * ex + ey * ey;
		if (lg < 1e-12)
			return halfway;
		double[][] q = kerbs.get(index).points;
		double best = Double.NaN, score = Double.POSITIVE_INFINITY;
		for (double[] end : new double[][] { q[0], q[q.length - 1] })
		{
			double f = ((end[0] - a[2]) * ex + (end[1] - a[3]) * ey) / lg;
			if (f < -KERB_END_SAMPLES || f > 1 + KERB_END_SAMPLES || Math.abs(f - 0.5) >= score)
				continue;
			score = Math.abs(f - 0.5);
			best = a[0] + f * (b[0] - a[0]);
		}
		return Double.isNaN(best) ? halfway : best;
	}

	/**
	 * @return how far along the track a run-off starts or ends between two samples
	 *         (along first, then the place, from index at: x, y, and for a narrow
	 *         run-off the way out), where the test of whether it's there changes: found
	 *         by halving, so it's where its outline is, however the segments (and the
	 *         samples) fall; halfway when the test is the same at both (a stretch
	 *         settle joined up or left out)
	 */
	private static double crossing(double[] a, double[] b, int at, java.util.function.Predicate<double[]> there)
	{
		double halfway = (a[0] + b[0]) / 2;
		int k = b.length - at;
		java.util.function.DoubleFunction<double[]> place = f -> {
			double[] q = new double[k];
			for (int m = 0; m < k; m++)
				q[m] = a[at + m] + (b[at + m] - a[at + m]) * f;
			if (k >= 4)
			{
				double l = Math.hypot(q[2], q[3]);
				if (l > 1e-9)
				{
					q[2] /= l;
					q[3] /= l;
				}
			}
			return q;
		};
		boolean from = there.test(place.apply(0));
		if (from == there.test(place.apply(1)))
			return halfway;
		double lo = 0, hi = 1;
		for (int m = 0; m < CROSSING_STEPS; m++)
		{
			double mid = (lo + hi) / 2;
			if (there.test(place.apply(mid)) == from)
				lo = mid;
			else
				hi = mid;
		}
		return a[0] + (lo + hi) / 2 * (b[0] - a[0]);
	}

	/** how many times crossing halves the gap between two samples (a metre to a millimetre) */
	private static final int	CROSSING_STEPS	= 10;

	/** how many samples from where the kerb is found to change its end may be (kerbEnd) */
	private static final int	KERB_END_SAMPLES	= 2;

	/** @return the kerb's width at the sample, the middle one of it and the next two the way given that have one */
	private static double nearWidth(List<double[]> samples, boolean[] kerb, int from, int way)
	{
		List<Double> w = new ArrayList<Double>();
		for (int i = from; i >= 0 && i < samples.size() && w.size() < 3; i += way)
			if (kerb[i] && samples.get(i)[1] > 0)
				w.add(samples.get(i)[1]);
		if (w.isEmpty())
			return KERB_LINE_WIDTH;
		java.util.Collections.sort(w);
		return Math.round(w.get(w.size() / 2) * 1000) / 1000.0;
	}

	/** Leaves out the runs of kerb (or of no kerb, when kerbs is false) shorter than MIN_RUN. */
	private static void settle(boolean[] kerb, List<double[]> samples, boolean kerbs)
	{
		int n = kerb.length;
		int start = -1;
		for (int i = 0; i < n; i++)
			if (kerb[i] != kerbs)
			{
				start = i;
				break;
			}
		if (start < 0)
			return;
		double lap = samples.get(n - 1)[0] + SAMPLE;
		for (int k = 1; k <= n; k++)
		{
			int i = (start + k) % n;
			if (kerb[i] != kerbs)
				continue;
			// a run from i on
			int j = i;
			int length = 0;
			while (kerb[j] == kerbs && length < n)
			{
				j = (j + 1) % n;
				length++;
			}
			double from = samples.get(i)[0], to = samples.get((j - 1 + n) % n)[0];
			double long_ = (to - from + lap) % lap + SAMPLE;
			if (long_ < MIN_RUN)
				for (int m = 0; m < length; m++)
					kerb[(i + m) % n] = !kerbs;
			k += length;
		}
	}

	/**
	 * @return how wide a kerb is out from the road's edge at (ex, ey), the way out (ux,
	 *         uy); 0 for none. Only the kerb nearest the road, the one touching it: one
	 *         beyond it (a second kerb against its outer edge, like a sausage kerb at an
	 *         apex) isn't the road's.
	 */
	/**
	 * @param chosen gets the index in kerbs of the kerb whose width it is, -1 for none (null: not wanted)
	 * @param fixed the track is one width all round (variable widths being
	 *            experimental): its edge is off the real road's, so a kerb can start
	 *            further out (KERB_REACH_FIXED), and the width is the kerb's own, from
	 *            where it starts, not from the track's edge (that would take in the road
	 *            between them)
	 */
	private static double width(double ex, double ey, double ux, double uy, List<Kerb> kerbs, int[] chosen, boolean fixed)
	{
		if (chosen != null)
			chosen[0] = -1;
		double start = fixed ? KERB_REACH_FIXED : KERB_REACH, in = fixed ? INSIDE_FIXED : INSIDE;
		double ox = ex - ux * in, oy = ey - uy * in, reach = in + start + MAX_KERB;
		double qx = ox + ux * reach, qy = oy + uy * reach;
		double x0 = Math.min(ox, qx), x1 = Math.max(ox, qx), y0 = Math.min(oy, qy), y1 = Math.max(oy, qy);
		double best = 0, nearest = Double.POSITIVE_INFINITY;
		for (int index = 0; index < kerbs.size(); index++)
		{
			Kerb kerb = kerbs.get(index);
			if (kerb.maxX < x0 || kerb.minX > x1 || kerb.maxY < y0 || kerb.minY > y1)
				continue;
			double[][] q = kerb.points;
			if (!kerb.area)
			{
				for (int i = 0; i + 1 < q.length; i++)
				{
					double t = hit(ox, oy, ux, uy, q[i], q[i + 1]);
					if (!Double.isNaN(t) && t <= in + start)
					{
						double w = Double.isNaN(kerb.width) ? KERB_LINE_WIDTH : kerb.width;
						if (t < nearest - NEAR_SAME || t < nearest + NEAR_SAME && w > best)
						{
							best = w;
							nearest = Math.min(nearest, t);
							if (chosen != null)
								chosen[0] = index;
						}
					}
				}
				continue;
			}
			// an area: where the ray is inside it, from where it starts
			double[] ts = new double[q.length];
			int hits = 0;
			for (int i = 0; i + 1 < q.length; i++)
			{
				double t = hit(ox, oy, ux, uy, q[i], q[i + 1]);
				if (!Double.isNaN(t) && t <= reach)
					ts[hits++] = t;
			}
			if (hits == 0)
				continue;
			Arrays.sort(ts, 0, hits);
			boolean inside = inside(ox, oy, q);
			double enter = inside ? 0 : Double.NaN;
			for (int i = 0; i < hits; i++)
			{
				if (!inside)
					enter = ts[i];
				// (one width all round: the kerb anywhere from inside the edge out, as wide as
				// it is; else out past the road's edge, as wide as it is from there)
				else if (enter <= in + start && ts[i] > (fixed ? enter : in) + 0.1)
				{
					double w = Math.min(MAX_KERB, fixed ? ts[i] - enter : ts[i] - in);
					if (enter < nearest - NEAR_SAME || enter < nearest + NEAR_SAME && w > best)
					{
						best = w;
						nearest = Math.min(nearest, enter);
						if (chosen != null)
							chosen[0] = index;
					}
					break;
				}
				inside = !inside;
			}
		}
		return best;
	}

	/** how near the road two kerbs can start and both be the one touching it (the wider one is), m */
	private static final double	NEAR_SAME	= 0.1;

	/** @return whether (x, y) is inside the closed outline */
	private static boolean inside(double x, double y, double[][] q)
	{
		boolean in = false;
		for (int i = 0, j = q.length - 1; i < q.length; j = i++)
			if ((q[i][1] > y) != (q[j][1] > y) && x < (q[j][0] - q[i][0]) * (y - q[i][1]) / (q[j][1] - q[i][1]) + q[i][0])
				in = !in;
		return in;
	}

	/**
	 * Gives the segments the track widths the outline gives at their ends: the
	 * start's of one is the end's of the one before.
	 *
	 * @return the undo step, null when nothing changed
	 */
	public static UndoInterface applyWidths(TrackContext trackContext, Plan plan)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		if (plan.halves == null || plan.halves.length != segments.size() + 1)
			return null;
		Step step = new Step(segments, "giving the track the widths of its surface's outline from OpenStreetMap");
		int count = segments.size();
		for (int s = 0; s < count; s++)
		{
			Segment segment = segments.get(s);
			double[] start = plan.halves[s], end = plan.halves[s + 1];
			// the lap's end is its start
			if (s == count - 1)
				end = merge(end, plan.halves[0]);
			double[] values = { start[0], end[0], start[1], end[1] };
			double[] now = { segment.getWidthStartLeft(), segment.getWidthEndLeft(), segment.getWidthStartRight(), segment.getWidthEndRight() };
			// a width the outline doesn't give stays what the track has there
			double[] valid = segment.getValidMainWidths(trackContext);
			double[] used = { valid[0], valid[2], valid[1], valid[3] };
			boolean changes = false;
			for (int i = 0; i < 4; i++)
			{
				if (Double.isNaN(values[i]))
					values[i] = Double.isNaN(now[i]) ? Double.NaN : now[i];
				if (!Double.isNaN(values[i]) && values[i] != used[i])
					changes = true;
			}
			if (!changes)
				continue;
			step.before(segment);
			// both ends set: an end that isn't set would follow its start
			segment.setWidthStartLeft(Double.isNaN(values[0]) ? used[0] : values[0]);
			segment.setWidthEndLeft(Double.isNaN(values[1]) ? used[1] : values[1]);
			segment.setWidthStartRight(Double.isNaN(values[2]) ? used[2] : values[2]);
			segment.setWidthEndRight(Double.isNaN(values[3]) ? used[3] : values[3]);
		}
		return step.finish();
	}

	/** @return a, with b's values where a has none */
	private static double[] merge(double[] a, double[] b)
	{
		return new double[] { Double.isNaN(a[0]) ? b[0] : a[0], Double.isNaN(a[1]) ? b[1] : a[1] };
	}

	/**
	 * Gives the sides their curbs, and keeps every other side's border as it was:
	 * a border's values that aren't set are the side before's.
	 *
	 * @return the undo step, null when nothing changed
	 */
	public static UndoInterface applyCurbs(TrackContext trackContext, Plan plan)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		if (plan.curbs.isEmpty())
			return null;
		Step step = new Step(segments, "giving the track the curbs of OpenStreetMap's kerbs");
		// every side's border as it is now
		Map<SegmentSide, GameSides.State> before = new IdentityHashMap<SegmentSide, GameSides.State>();
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State state = GameSides.first(right, trackContext);
			for (Segment segment : segments)
			{
				state = GameSides.next(state, segment, right, trackContext);
				before.put(right ? segment.getRight() : segment.getLeft(), state);
			}
		}
		Map<SegmentSide, Curb> curbs = new IdentityHashMap<SegmentSide, Curb>();
		// a curb's start and end widths are experimental (CSR's version 4 file with the
		// preference on): else it's one width along the segment, the kerb's widest there
		boolean variable = trackContext.getVariableBorderWidth();
		for (Curb c : plan.curbs)
		{
			SegmentSide side = c.right ? c.segment.getRight() : c.segment.getLeft();
			curbs.put(side, c);
			GameSides.State was = before.get(side);
			step.before(c.segment);
			boolean curb = "curb".equals(was.borderStyle) && was.borderWidth > 0;
			side.setBorderStyle("curb");
			side.setBorderSurface(curb ? was.borderSurface
				: c.right ? SegmentSide.DEFAULT_BORDER_CURB_RIGHT_SURFACE : SegmentSide.DEFAULT_BORDER_CURB_LEFT_SURFACE);
			// a curb's height goes with its width where the widths differ: a kerb's
			// pointed end is low (GameSides)
			side.setBorderStartHeight(Double.NaN);
			side.setBorderEndHeight(Double.NaN);
			// the curb's own height: its wide end's (a curb that narrows is lower at its
			// narrow end, its height going with its width; that end's height, taken as the
			// curb's, would be scaled down again each time, the curb lower each import)
			double high = Math.max(was.borderStartHeight, was.borderEndHeight);
			side.setBorderHeight(curb && high > 0 ? high : SegmentSide.DEFAULT_BORDER_CURB_HEIGHT);
			if (c.startWidth == c.endWidth || !variable)
			{
				side.setBorderStartWidth(Double.NaN);
				side.setBorderEndWidth(Double.NaN);
				side.setBorderWidth(Math.max(c.startWidth, c.endWidth));
			}
			else
			{
				side.setBorderWidth(Double.NaN);
				side.setBorderStartWidth(c.startWidth);
				side.setBorderEndWidth(c.endWidth);
			}
		}
		// OpenStreetMap has the kerbs here: no curb where it has none (the curb the
		// track has everywhere unless a segment says otherwise is none of them)
		if (plan.hasKerbs)
			for (Map.Entry<SegmentSide, GameSides.State> e : before.entrySet())
			{
				GameSides.State was = e.getValue();
				if (curbs.containsKey(e.getKey()) || !"curb".equals(was.borderStyle) || !(was.borderStartWidth > 0 || was.borderEndWidth > 0))
					continue;
				GameSides.State none = was.copy();
				none.borderWidth = 0;
				none.borderStartWidth = 0;
				none.borderEndWidth = 0;
				e.setValue(none);
			}
		// the others' borders as they were (none for a curb OpenStreetMap doesn't have)
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State previous = GameSides.first(right, trackContext);
			for (Segment segment : segments)
			{
				SegmentSide side = right ? segment.getRight() : segment.getLeft();
				GameSides.State state = GameSides.next(previous, segment, right, trackContext);
				GameSides.State was = before.get(side);
				if (!curbs.containsKey(side) && !sameBorder(state, was))
				{
					step.before(segment);
					side.setBorderStyle(was.borderStyle);
					side.setBorderSurface(was.borderSurface);
					side.setBorderHeight(Double.NaN);
					side.setBorderStartHeight(was.borderStartHeight);
					side.setBorderEndHeight(was.borderEndHeight);
					side.setBorderWidth(Double.NaN);
					side.setBorderStartWidth(was.borderStartWidth);
					side.setBorderEndWidth(was.borderEndWidth);
					if (was.borderStartWidth == was.borderEndWidth)
					{
						side.setBorderStartWidth(Double.NaN);
						side.setBorderEndWidth(Double.NaN);
						side.setBorderWidth(was.borderStartWidth);
					}
					if (was.borderStartHeight == was.borderEndHeight)
					{
						side.setBorderStartHeight(Double.NaN);
						side.setBorderEndHeight(Double.NaN);
						side.setBorderHeight(was.borderStartHeight);
					}
					state = GameSides.next(previous, segment, right, trackContext);
				}
				previous = state;
			}
		}
		return step.finish();
	}

	/**
	 * CSR, experimental: gives the sides of the plan's narrow run-offs along the road
	 * their run-off borders (plan, of the run-off's surface, as wide as it reaches out
	 * at the segment's start and end), leaving every other side's border as it was.
	 *
	 * @return the undo step, or null when there are none
	 */
	public static UndoInterface applyRunoffBorders(TrackContext trackContext, Plan plan)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		if (plan.runoffBorders.isEmpty() || !runoffBordersAllowed(trackContext))
			return null;
		Step step = new Step(segments, "giving the track borders of OpenStreetMap's narrow run-offs");
		Map<SegmentSide, GameSides.State> before = new IdentityHashMap<SegmentSide, GameSides.State>();
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State state = GameSides.first(right, trackContext);
			for (Segment segment : segments)
			{
				state = GameSides.next(state, segment, right, trackContext);
				before.put(right ? segment.getRight() : segment.getLeft(), state);
			}
		}
		Map<SegmentSide, RunoffBorder> changed = new IdentityHashMap<SegmentSide, RunoffBorder>();
		for (RunoffBorder r : plan.runoffBorders)
		{
			SegmentSide side = r.right ? r.segment.getRight() : r.segment.getLeft();
			changed.put(side, r);
			step.before(r.segment);
			side.setBorderStyle("plan");
			side.setBorderSurface(r.surface);
			side.setBorderHeight(Double.NaN);
			side.setBorderStartHeight(Double.NaN);
			side.setBorderEndHeight(Double.NaN);
			// the kerb between the road and the run-off as the curb inside it (its height
			// and surface the curb's the side had, else the editor's defaults); none
			// where there's no kerb
			GameSides.State was = before.get(side);
			boolean curb = "curb".equals(was.borderStyle) && (was.borderStartWidth > 0 || was.borderEndWidth > 0);
			side.setCurbStartWidth(r.curbStartWidth);
			side.setCurbEndWidth(r.curbEndWidth == r.curbStartWidth ? Double.NaN : r.curbEndWidth);
			if (r.hasCurb())
			{
				double height = curb ? Math.max(was.borderStartHeight, was.borderEndHeight) : SegmentSide.DEFAULT_BORDER_CURB_HEIGHT;
				side.setCurbStartHeight(height > 0 ? height : SegmentSide.DEFAULT_BORDER_CURB_HEIGHT);
				side.setCurbEndHeight(Double.NaN);
				side.setCurbSurface(curb ? was.borderSurface
					: r.right ? SegmentSide.DEFAULT_BORDER_CURB_RIGHT_SURFACE : SegmentSide.DEFAULT_BORDER_CURB_LEFT_SURFACE);
			}
			if (r.startWidth == r.endWidth)
			{
				side.setBorderStartWidth(Double.NaN);
				side.setBorderEndWidth(Double.NaN);
				side.setBorderWidth(r.startWidth);
			}
			else
			{
				side.setBorderWidth(Double.NaN);
				side.setBorderStartWidth(r.startWidth);
				side.setBorderEndWidth(r.endWidth);
			}
		}
		// the others' borders as they were (the next ones would carry these on)
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State previous = GameSides.first(right, trackContext);
			for (Segment segment : segments)
			{
				SegmentSide side = right ? segment.getRight() : segment.getLeft();
				GameSides.State state = GameSides.next(previous, segment, right, trackContext);
				GameSides.State was = before.get(side);
				if (!changed.containsKey(side) && (!sameBorder(state, was) || state.runoffCurbStartWidth() != was.runoffCurbStartWidth()
					|| state.runoffCurbEndWidth() != was.runoffCurbEndWidth()))
				{
					step.before(segment);
					side.setBorderStyle(was.borderStyle);
					side.setBorderSurface(was.borderSurface);
					side.setBorderHeight(Double.NaN);
					side.setBorderStartHeight(was.borderStartHeight);
					side.setBorderEndHeight(was.borderEndHeight);
					side.setBorderWidth(Double.NaN);
					side.setBorderStartWidth(was.borderStartWidth);
					side.setBorderEndWidth(was.borderEndWidth);
					if (was.borderStartWidth == was.borderEndWidth)
					{
						side.setBorderStartWidth(Double.NaN);
						side.setBorderEndWidth(Double.NaN);
						side.setBorderWidth(was.borderStartWidth);
					}
					if (was.borderStartHeight == was.borderEndHeight)
					{
						side.setBorderStartHeight(Double.NaN);
						side.setBorderEndHeight(Double.NaN);
						side.setBorderHeight(was.borderStartHeight);
					}
					// and the curb it carried on
					side.setCurbStartWidth(was.curbStartWidth);
					side.setCurbEndWidth(was.curbEndWidth);
					side.setCurbStartHeight(was.curbStartHeight);
					side.setCurbEndHeight(was.curbEndHeight);
					side.setCurbSurface(was.curbSurface);
					state = GameSides.next(previous, segment, right, trackContext);
				}
				previous = state;
			}
		}
		return step.finish();
	}

	/*
	 * CSR, experimental: tapered border ends. Where a curb or a wall ends with a
	 * width and the next segment's side has no border (or one starts after a side with
	 * none), the side's inner edge jumps from the border's outer edge to the road's
	 * edge: a curb's or a raised border's height, and the slope across it, leave a
	 * vertical gap there. A short piece of the bare side is split off and given the
	 * border tapering to nothing (a curb's height going with its width, a plan border's
	 * heights and the curb inside it down to none, a wall narrowing to nothing at its
	 * own height, ending in an edge as seen from above), so the edge comes down smoothly.
	 */

	/** the shortest and longest a tapered border end is, m (twice the border's width between) */
	public static final double	TAPER_SHORTEST	= 1.5, TAPER_LONGEST = 10;

	/** @return how long a border's tapered end is for a border that wide: twice its width, TAPER_SHORTEST to TAPER_LONGEST */
	public static double borderTaperLength(double width)
	{
		return Math.max(TAPER_SHORTEST, Math.min(TAPER_LONGEST, 2 * width));
	}

	/** a bare side next to a border's end: the border before it (its start) and after it (its end), null where there's none */
	private static final class Bare
	{
		final Segment			segment;
		final boolean			right;
		final double			length;
		GameSides.State			before, after;

		Bare(Segment segment, boolean right, double length)
		{
			this.segment = segment;
			this.right = right;
			this.length = length;
		}

		double startTaper()
		{
			return before == null ? 0 : borderTaperLength(before.borderEndWidth);
		}

		double endTaper()
		{
			return after == null ? 0 : borderTaperLength(after.borderStartWidth);
		}

		/** whether one border tapers across all of it, from the one before to the one after: both of the same style */
		boolean fills()
		{
			return before != null && after != null && before.borderStyle.equals(after.borderStyle);
		}
	}

	/**
	 * @return whether a border can taper into a bare side: a curb or a wall. Not a
	 *         plan border (a run-off's): it ends as its run-off does, narrowing along
	 *         its own end where the run-off narrows to it (RoadSurface.runoffBorders),
	 *         square where it ends square
	 */
	private static boolean tapers(GameSides.State s)
	{
		return "curb".equals(s.borderStyle) || "wall".equals(s.borderStyle);
	}

	/** @return the sides with no border next to a curb's, a plan border's or a wall's end with a width (CSR, experimental) */
	private static List<Bare> bareSides(TrackContext trackContext)
	{
		List<Bare> found = new ArrayList<Bare>();
		if (!trackContext.getVariableBorderWidth())
			return found;
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int n = segments.size();
		if (n < 3)
			return found;
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State[] states = new GameSides.State[n];
			GameSides.State state = GameSides.first(right, trackContext);
			for (int s = 0; s < n; s++)
				states[s] = state = GameSides.next(state, segments.get(s), right, trackContext);
			for (int s = 0; s < n; s++)
			{
				GameSides.State here = states[s], before = states[(s + n - 1) % n], after = states[(s + 1) % n];
				if (here.borderStartWidth > 0 || here.borderEndWidth > 0)
					continue;
				Bare bare = new Bare(segments.get(s), right, here.length);
				if (tapers(before) && before.borderEndWidth > 0)
					bare.before = before;
				if (tapers(after) && after.borderStartWidth > 0)
					bare.after = after;
				if (bare.before != null || bare.after != null)
					found.add(bare);
			}
		}
		return found;
	}

	/** how much longer than its taper a bare side may be and still taper all along (it isn't split) */
	private static final double	TAPER_SLACK	= 1.5;

	/**
	 * @return where to split segments for tapered border ends: for each segment, the
	 *         distances from its start (m, from the game's lengths) where its pieces
	 *         start, largest first; none for a side short enough to taper all along
	 */
	public static Map<Segment, List<Double>> borderTaperCuts(TrackContext trackContext)
	{
		Map<Segment, List<Double>> cuts = new IdentityHashMap<Segment, List<Double>>();
		for (Bare bare : bareSides(trackContext))
		{
			double first = bare.startTaper(), last = bare.endTaper();
			if (bare.length <= TAPER_SLACK * (first + last))
				continue;
			List<Double> at = cuts.get(bare.segment);
			if (at == null)
				cuts.put(bare.segment, at = new ArrayList<Double>());
			if (first > 0)
				at.add(first);
			if (last > 0)
				at.add(bare.length - last);
		}
		for (List<Double> at : cuts.values())
		{
			java.util.Collections.sort(at, java.util.Collections.reverseOrder());
			// cuts for the two hands close together are one
			for (int i = at.size() - 1; i > 0; i--)
				if (at.get(i - 1) - at.get(i) < SAME_TAPER_CUT)
					at.remove(i);
		}
		return cuts;
	}

	/** how near two cuts for tapers can be and be one, m */
	private static final double	SAME_TAPER_CUT	= 0.5;

	/**
	 * Tapers the borders' ends into the bare sides next to them that are short enough
	 * (split off by borderTaperCuts): the border carried on from its end to nothing,
	 * or from nothing to its start, or across from one to the other (both the same
	 * style). A curb keeps its surface and its height, which goes with its width; a
	 * plan border keeps its surface, its height and the curb inside it go down to none;
	 * a wall keeps its surface and its height, narrowing to nothing.
	 *
	 * @param count set to how many sides were tapered
	 * @return the undo step, null when nothing changed
	 */
	public static UndoInterface applyBorderTapers(TrackContext trackContext, int[] count)
	{
		count[0] = 0;
		SegmentVector segments = trackContext.getTrackData().getSegments();
		List<Bare> bares = new ArrayList<Bare>();
		for (Bare bare : bareSides(trackContext))
		{
			if (bare.before != null && bare.after != null && !bare.fills())
			{
				// two different borders: only one, if it's short enough for it
				if (bare.length <= TAPER_SLACK * bare.startTaper())
					bare.after = null;
				else if (bare.length <= TAPER_SLACK * bare.endTaper())
					bare.before = null;
				else
					continue;
			}
			if (bare.length <= TAPER_SLACK * (bare.startTaper() + bare.endTaper()))
				bares.add(bare);
		}
		if (bares.isEmpty())
			return null;
		Step step = new Step(segments, "tapering the borders' ends");
		Map<SegmentSide, GameSides.State> before = new IdentityHashMap<SegmentSide, GameSides.State>();
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State state = GameSides.first(right, trackContext);
			for (Segment segment : segments)
			{
				state = GameSides.next(state, segment, right, trackContext);
				before.put(right ? segment.getRight() : segment.getLeft(), state);
			}
		}
		Map<SegmentSide, Bare> changed = new IdentityHashMap<SegmentSide, Bare>();
		for (Bare bare : bares)
		{
			SegmentSide side = bare.right ? bare.segment.getRight() : bare.segment.getLeft();
			changed.put(side, bare);
			step.before(bare.segment);
			GameSides.State from = bare.before != null ? bare.before : bare.after;
			double startWidth = bare.before != null ? bare.before.borderEndWidth : 0;
			double endWidth = bare.after != null ? bare.after.borderStartWidth : 0;
			side.setBorderStyle(from.borderStyle);
			side.setBorderSurface(from.borderSurface);
			side.setBorderWidth(Double.NaN);
			side.setBorderStartWidth(startWidth);
			side.setBorderEndWidth(endWidth);
			if ("curb".equals(from.borderStyle))
			{
				// the wide end's height, the other end's going with its width
				GameSides.State wide = bare.after != null && (bare.before == null || endWidth > startWidth) ? bare.after : bare.before;
				double height = wide == bare.before ? wide.borderEndHeight : wide.borderStartHeight;
				side.setBorderHeight(height > 0 ? height : SegmentSide.DEFAULT_BORDER_CURB_HEIGHT);
				side.setBorderStartHeight(Double.NaN);
				side.setBorderEndHeight(Double.NaN);
			}
			else if ("wall".equals(from.borderStyle))
			{
				// its own height all along (a wall doesn't ramp down): from one wall's to the other's across a gap between two
				double startHeight = bare.before != null ? bare.before.borderEndHeight : bare.after.borderStartHeight;
				double endHeight = bare.after != null ? bare.after.borderStartHeight : bare.before.borderEndHeight;
				side.setBorderHeight(startHeight == endHeight ? startHeight : Double.NaN);
				side.setBorderStartHeight(startHeight == endHeight ? Double.NaN : startHeight);
				side.setBorderEndHeight(startHeight == endHeight ? Double.NaN : endHeight);
			}
			else
			{
				double startHeight = bare.before != null ? bare.before.borderEndHeight : 0;
				double endHeight = bare.after != null ? bare.after.borderStartHeight : 0;
				side.setBorderHeight(Double.NaN);
				side.setBorderStartHeight(Math.max(0, startHeight));
				side.setBorderEndHeight(Math.max(0, endHeight));
				// the curb inside it, down to none (or up from none), and none where neither has one
				double curbStart = bare.before != null ? bare.before.runoffCurbEndWidth() : 0;
				double curbEnd = bare.after != null ? bare.after.runoffCurbStartWidth() : 0;
				side.setCurbStartWidth(curbStart);
				side.setCurbEndWidth(curbEnd);
				side.setCurbStartHeight(curbStart > 0 ? bare.before.curbEndHeight : 0);
				side.setCurbEndHeight(curbEnd > 0 ? bare.after.curbStartHeight : 0);
				GameSides.State withCurb = curbStart > 0 ? bare.before : curbEnd > 0 ? bare.after : null;
				if (withCurb != null)
					side.setCurbSurface(withCurb.curbSurface);
			}
			count[0]++;
		}
		// the others' borders as they were (the next ones would carry these on)
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State previous = GameSides.first(right, trackContext);
			for (Segment segment : segments)
			{
				SegmentSide side = right ? segment.getRight() : segment.getLeft();
				GameSides.State state = GameSides.next(previous, segment, right, trackContext);
				GameSides.State was = before.get(side);
				if (!changed.containsKey(side) && (!sameBorder(state, was) || state.curbStartWidth != was.curbStartWidth
					|| state.curbEndWidth != was.curbEndWidth || state.curbStartHeight != was.curbStartHeight
					|| state.curbEndHeight != was.curbEndHeight))
				{
					step.before(segment);
					side.setBorderStyle(was.borderStyle);
					side.setBorderSurface(was.borderSurface);
					side.setBorderHeight(Double.NaN);
					side.setBorderStartHeight(was.borderStartHeight);
					side.setBorderEndHeight(was.borderEndHeight);
					side.setBorderWidth(Double.NaN);
					side.setBorderStartWidth(was.borderStartWidth);
					side.setBorderEndWidth(was.borderEndWidth);
					if (was.borderStartWidth == was.borderEndWidth)
					{
						side.setBorderStartWidth(Double.NaN);
						side.setBorderEndWidth(Double.NaN);
						side.setBorderWidth(was.borderStartWidth);
					}
					if (was.borderStartHeight == was.borderEndHeight)
					{
						side.setBorderStartHeight(Double.NaN);
						side.setBorderEndHeight(Double.NaN);
						side.setBorderHeight(was.borderStartHeight);
					}
					side.setCurbStartWidth(was.curbStartWidth);
					side.setCurbEndWidth(was.curbEndWidth);
					side.setCurbStartHeight(was.curbStartHeight);
					side.setCurbEndHeight(was.curbEndHeight);
					side.setCurbSurface(was.curbSurface);
					state = GameSides.next(previous, segment, right, trackContext);
				}
				previous = state;
			}
		}
		return step.finish();
	}

	/**
	 * @return which of the run-offs give the road a run-off somewhere: the ones nearest its
	 *         edge, either side, as Import barriers finds them
	 */
	public static boolean[] usedRunoffs(TrackContext trackContext, List<Runoff> runoffs)
	{
		boolean[] used = new boolean[runoffs.size()];
		if (runoffs.isEmpty())
			return used;
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int[] chosen = new int[1];
		for (int hand = 0; hand < 2; hand++)
		{
			boolean right = hand == 1;
			for (Segment segment : segments)
			{
				Point3D[] p = segment.getPoints();
				if (p == null || segment.nbSteps <= 0)
					continue;
				int stride = p.length / segment.nbSteps;
				for (int k = 0; k < segment.nbSteps; k++)
				{
					int o = k * stride;
					Point3D a = p[o + (right ? Segment.TRACK_START_RIGHT : Segment.TRACK_START_LEFT)];
					Point3D b = p[o + (right ? Segment.TRACK_END_RIGHT : Segment.TRACK_END_LEFT)];
					Point3D oa = p[o + (right ? Segment.TRACK_START_LEFT : Segment.TRACK_START_RIGHT)];
					Point3D ob = p[o + (right ? Segment.TRACK_END_LEFT : Segment.TRACK_END_RIGHT)];
					double dx = b.x - a.x, dy = b.y - a.y, lg = Math.hypot(dx, dy);
					int n = (int) Math.max(1, Math.ceil(lg / SAMPLE));
					for (int j = 0; j < n; j++)
					{
						double f = (j + 0.5) / n;
						double ex = a.x + dx * f, ey = a.y + dy * f;
						double ox = ex - (oa.x + (ob.x - oa.x) * f), oy = ey - (oa.y + (ob.y - oa.y) * f), ol = Math.hypot(ox, oy);
						if (ol < 1e-9)
							continue;
						runoffWidth(ex, ey, ox / ol, oy / ol, runoffs, chosen);
						if (chosen[0] >= 0)
							used[chosen[0]] = true;
					}
				}
			}
		}
		return used;
	}

	/** an area of ground with a surface, in the editor's frame: its ways (a closed way, or a multipolygon's in pieces) */
	public static final class Ground
	{
		final String		surface;
		final List<double[][]>	ways;
		final double		minX, minY, maxX, maxY;

		public Ground(String surface, List<double[][]> ways)
		{
			this.surface = surface;
			this.ways = ways;
			double x0 = Double.POSITIVE_INFINITY, y0 = x0, x1 = Double.NEGATIVE_INFINITY, y1 = x1;
			for (double[][] way : ways)
				for (double[] p : way)
				{
					x0 = Math.min(x0, p[0]);
					y0 = Math.min(y0, p[1]);
					x1 = Math.max(x1, p[0]);
					y1 = Math.max(y1, p[1]);
				}
			minX = x0;
			minY = y0;
			maxX = x1;
			maxY = y1;
		}

		/** @return whether the point is in it: inside an odd number of its ways' edges (its outer rings, not its inner ones) */
		boolean contains(double x, double y)
		{
			if (x < minX || x > maxX || y < minY || y > maxY)
				return false;
			boolean in = false;
			for (double[][] way : ways)
				for (int i = 0; i + 1 < way.length; i++)
				{
					double[] a = way[i], b = way[i + 1];
					if ((a[1] > y) != (b[1] > y) && x < a[0] + (y - a[1]) * (b[0] - a[0]) / (b[1] - a[1]))
						in = !in;
				}
			return in;
		}

		double size()
		{
			return (maxX - minX) * (maxY - minY);
		}
	}

	/** a side's surface from the ground beside the track */
	public static final class SideSurface
	{
		public final Segment	segment;
		public final boolean	right;
		public final String		surface;
		/** how much of the side is on that ground, 0 to 1 */
		public final double		found;

		SideSurface(Segment segment, boolean right, String surface, double found)
		{
			this.segment = segment;
			this.right = right;
			this.surface = surface;
			this.found = found;
		}
	}

	/** how much of a side must be on ground with a surface for it to get one */
	private static final double	SURFACE_FOUND	= 0.5;

	/**
	 * @return the sides whose surface the ground beside them has, where it isn't
	 *         theirs already: the surface most of the side is on (the smallest area
	 *         at each place: a gravel trap in a field of grass), when at least half
	 *         of it is on ground with one. The track's points must be worked out.
	 */
	public static List<SideSurface> sideSurfaces(TrackContext trackContext, List<Ground> grounds)
	{
		List<SideSurface> surfaces = new ArrayList<SideSurface>();
		if (grounds == null || grounds.isEmpty())
			return surfaces;
		Map<SegmentSide, String> now = surfaces(trackContext);
		for (Segment segment : trackContext.getTrackData().getSegments())
			for (boolean right : new boolean[] { false, true })
			{
				Point3D[] points = segment.getPoints();
				if (points == null || segment.nbSteps <= 0 || points.length % segment.nbSteps != 0)
					continue;
				int stride = points.length / segment.nbSteps;
				if (stride < Segment.RIGHT_SIDE_START_LEFT + 1)
					continue;
				// a side's quad at each step: inner start and end, outer start and end
				int is = right ? Segment.RIGHT_SIDE_START_LEFT : Segment.LEFT_SIDE_START_RIGHT;
				int ie = right ? Segment.RIGHT_SIDE_END_LEFT : Segment.LEFT_SIDE_END_RIGHT;
				int os = right ? Segment.RIGHT_SIDE_START_RIGHT : Segment.LEFT_SIDE_START_LEFT;
				int oe = right ? Segment.RIGHT_SIDE_END_RIGHT : Segment.LEFT_SIDE_END_LEFT;
				Map<String, Double> on = new java.util.LinkedHashMap<String, Double>();
				double all = 0, found = 0;
				for (int step = 0; step < segment.nbSteps; step++)
				{
					int o = step * stride;
					Point3D a = points[o + is], b = points[o + ie], c = points[o + oe], d = points[o + os];
					double area = Math.abs((c.x - a.x) * (d.y - b.y) - (d.x - b.x) * (c.y - a.y)) / 2;
					if (area < 1e-6)
						continue;
					// across it halfway along, at a quarter, half and three quarters out
					double ix = (a.x + b.x) / 2, iy = (a.y + b.y) / 2, ox = (c.x + d.x) / 2, oy = (c.y + d.y) / 2;
					for (double t : new double[] { 0.25, 0.5, 0.75 })
					{
						double x = ix + (ox - ix) * t, y = iy + (oy - iy) * t, w = area / 3;
						all += w;
						Ground ground = null;
						for (Ground g : grounds)
							if ((ground == null || g.size() < ground.size()) && g.contains(x, y))
								ground = g;
						if (ground == null)
							continue;
						found += w;
						Double old = on.get(ground.surface);
						on.put(ground.surface, old == null ? w : old + w);
					}
				}
				if (all <= 0 || found < SURFACE_FOUND * all)
					continue;
				String best = null;
				for (Map.Entry<String, Double> e : on.entrySet())
					if (best == null || e.getValue() > on.get(best))
						best = e.getKey();
				if (!best.equals(now.get(right ? segment.getRight() : segment.getLeft())))
					surfaces.add(new SideSurface(segment, right, best, found / all));
			}
		return surfaces;
	}

	/**
	 * Gives the sides their surfaces; the sides after them keep theirs (a side's
	 * surface goes on to the sides after it that don't set one).
	 *
	 * @return the undo step, or null when nothing changed
	 */
	public static UndoInterface applySideSurfaces(TrackContext trackContext, List<SideSurface> surfaces)
	{
		if (surfaces.isEmpty())
			return null;
		SegmentVector segments = trackContext.getTrackData().getSegments();
		Step step = new Step(segments, "giving the sides the surfaces of the ground beside them");
		Map<SegmentSide, String> before = surfaces(trackContext);
		Map<SegmentSide, String> set = new IdentityHashMap<SegmentSide, String>();
		for (SideSurface s : surfaces)
		{
			SegmentSide side = s.right ? s.segment.getRight() : s.segment.getLeft();
			step.before(s.segment);
			side.setSideSurface(s.surface);
			set.put(side, s.surface);
		}
		// the others' surfaces as they were
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State previous = GameSides.first(right, trackContext);
			for (Segment segment : segments)
			{
				SegmentSide side = right ? segment.getRight() : segment.getLeft();
				GameSides.State state = GameSides.next(previous, segment, right, trackContext);
				String was = before.get(side);
				if (!set.containsKey(side) && was != null && !was.equals(state.sideSurface))
				{
					step.before(segment);
					side.setSideSurface(was);
					state = GameSides.next(previous, segment, right, trackContext);
				}
				previous = state;
			}
		}
		return step.finish();
	}

	/** @return each side's surface as the game has it */
	private static Map<SegmentSide, String> surfaces(TrackContext trackContext)
	{
		Map<SegmentSide, String> surfaces = new IdentityHashMap<SegmentSide, String>();
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State state = GameSides.first(right, trackContext);
			for (Segment segment : trackContext.getTrackData().getSegments())
			{
				state = GameSides.next(state, segment, right, trackContext);
				surfaces.put(right ? segment.getRight() : segment.getLeft(), state.sideSurface);
			}
		}
		return surfaces;
	}

	private static boolean sameBorder(GameSides.State a, GameSides.State b)
	{
		return java.util.Objects.equals(a.borderStyle, b.borderStyle) && java.util.Objects.equals(a.borderSurface, b.borderSurface)
			&& Math.abs(a.borderStartWidth - b.borderStartWidth) < 1e-6 && Math.abs(a.borderEndWidth - b.borderEndWidth) < 1e-6
			&& Math.abs(a.borderStartHeight - b.borderStartHeight) < 1e-6 && Math.abs(a.borderEndHeight - b.borderEndHeight) < 1e-6;
	}

	/**
	 * CSR, experimental: leaves out a border's or its curb's start width or height
	 * that only says what the segment before ends with, where the border carries on
	 * (the same style and surface): a start not set is the end before it (GameSides),
	 * so the track is the same, with no discontinuity to set. Each is left out only
	 * where the side's values come out the same without it.
	 *
	 * @param count set to how many start values were left out
	 * @return the undo step, null when nothing changed
	 */
	public static UndoInterface tidyStarts(TrackContext trackContext, int[] count)
	{
		count[0] = 0;
		if (!trackContext.getVariableBorderWidth())
			return null;
		SegmentVector segments = trackContext.getTrackData().getSegments();
		Step step = new Step(segments, "leaving out the borders' start values that carry on from the segment before");
		boolean any = false;
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State previous = GameSides.first(right, trackContext);
			for (Segment segment : segments)
			{
				SegmentSide side = right ? segment.getRight() : segment.getLeft();
				GameSides.State now = GameSides.next(previous, segment, right, trackContext);
				if (same(previous.borderStyle, now.borderStyle) && same(previous.borderSurface, now.borderSurface))
				{
					boolean curbOn = same(previous.curbSurface, now.curbSurface);
					double[] was = { side.getBorderStartWidth(), side.getBorderStartHeight(), side.getCurbStartWidth(), side.getCurbStartHeight() };
					double[] before = { previous.borderEndWidth, previous.borderEndHeight, previous.curbEndWidth, previous.curbEndHeight };
					boolean[] drop = new boolean[4];
					boolean dropping = false;
					for (int i = 0; i < 4; i++)
					{
						drop[i] = !Double.isNaN(was[i]) && (i < 2 || curbOn) && Math.abs(was[i] - before[i]) < CARRIES_ON;
						dropping |= drop[i];
					}
					if (dropping)
					{
						SegmentSide kept = (SegmentSide) side.clone();
						step.before(segment);
						if (drop[0])
							side.setBorderStartWidth(Double.NaN);
						if (drop[1])
							side.setBorderStartHeight(Double.NaN);
						if (drop[2])
							side.setCurbStartWidth(Double.NaN);
						if (drop[3])
							side.setCurbStartHeight(Double.NaN);
						// only where it changes nothing
						if (sameState(now, GameSides.next(previous, segment, right, trackContext)))
						{
							for (boolean d : drop)
								if (d)
									count[0]++;
							any = true;
						}
						else
							side.set(kept);
					}
				}
				previous = now;
			}
		}
		return any ? step.finish() : null;
	}

	/** how near a start value is to the end before it to be that end, m */
	private static final double	CARRIES_ON	= 0.0005;

	private static boolean same(String a, String b)
	{
		return a == null ? b == null : a.equals(b);
	}

	/** @return whether two sides' states are the same where a start value left out could change them */
	private static boolean sameState(GameSides.State a, GameSides.State b)
	{
		double[] x = { a.borderStartWidth, a.borderEndWidth, a.borderStartHeight, a.borderEndHeight, a.curbStartWidth, a.curbEndWidth, a.curbStartHeight,
			a.curbEndHeight, a.sideStartWidth, a.sideEndWidth };
		double[] y = { b.borderStartWidth, b.borderEndWidth, b.borderStartHeight, b.borderEndHeight, b.curbStartWidth, b.curbEndWidth, b.curbStartHeight,
			b.curbEndHeight, b.sideStartWidth, b.sideEndWidth };
		for (int i = 0; i < x.length; i++)
			if (!(Math.abs(x[i] - y[i]) < 1e-9 || Double.isNaN(x[i]) && Double.isNaN(y[i])))
				return false;
		return a.borderHeightsFromWidths == b.borderHeightsFromWidths;
	}

	/**
	 * The undo step: each segment's track widths and sides before and after.
	 * Segments are found by their uid, as other undo steps put copies in their place.
	 */
	private static final class Step implements UndoInterface
	{
		private final SegmentVector			segments;
		private final String				description;
		private final List<Object[]>		changed	= new ArrayList<Object[]>();
		private final Map<Segment, Object[]>	started	= new IdentityHashMap<Segment, Object[]>();

		Step(SegmentVector segments, String description)
		{
			this.segments = segments;
			this.description = description;
		}

		@Override
		public String getDescription()
		{
			return description;
		}

		void before(Segment segment)
		{
			if (started.containsKey(segment))
				return;
			Object[] entry = { segment.getUid(), values(segment), null };
			started.put(segment, entry);
			changed.add(entry);
		}

		UndoInterface finish()
		{
			if (changed.isEmpty())
				return null;
			for (Map.Entry<Segment, Object[]> e : started.entrySet())
				e.getValue()[2] = values(e.getKey());
			return this;
		}

		private static Object[] values(Segment segment)
		{
			return new Object[] { new double[] { segment.getWidthStartLeft(), segment.getWidthEndLeft(), segment.getWidthStartRight(),
				segment.getWidthEndRight() }, segment.getLeft().clone(), segment.getRight().clone() };
		}

		private void set(int which)
		{
			for (Object[] entry : changed)
				for (Segment segment : segments)
					if (segment.getUid() == (Long) entry[0])
					{
						Object[] v = (Object[]) entry[which];
						double[] w = (double[]) v[0];
						segment.setWidthStartLeft(w[0]);
						segment.setWidthEndLeft(w[1]);
						segment.setWidthStartRight(w[2]);
						segment.setWidthEndRight(w[3]);
						segment.getLeft().set((SegmentSide) v[1]);
						segment.getRight().set((SegmentSide) v[2]);
						break;
					}
		}

		@Override
		public void undo()
		{
			set(1);
		}

		@Override
		public void redo()
		{
			set(2);
		}
	}
}
