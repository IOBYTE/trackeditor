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
 * polygon and kerbs (Track > Features from OpenStreetMap). The outline of the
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
		/**
		 * of the ends, where kerbs start and end: OpenStreetMap's own, from the kerbs
		 * alone, so they stay put whatever the segments are. Split where they are,
		 * however near a segment end (see the import's FEATURE_KEEP). (Where a
		 * run-off's outline meets the road's edge isn't one: it often runs along the
		 * edge, and the edge moves a little as the segments' ends do, the place it
		 * meets it a lot further; nor the ends worked out from them, a taper's.)
		 */
		public final List<Double>		featureEnds	= new ArrayList<Double>();
		/** whether there's an outline, and kerbs */
		public boolean					hasKerbOutline, hasKerbs;
		/** the sides that get paved run-off surfaces */
		public final List<SideSurface>	runoffs		= new ArrayList<SideSurface>();
		/** the barriers a run-off border stops at (see Wall); empty: none known */
		public final List<Wall>			walls		= new ArrayList<Wall>();
		/** CSR, experimental: how many grass tapers there are beside run-offs' square ends (see grassTaper) */
		public int						grassTapers;
		/** how many run-off border ends were narrowed to a barrier's inner face (see Wall) */
		public int						runoffsAtWalls;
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
		/** CSR, experimental: how many sides' plan borders applyRunoffBorders cleared, with no run-off beside them */
		public int						runoffBordersCleared;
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
		return plan(trackContext, kerbOutline, kerbs, runoffs, new ArrayList<Wall>());
	}

	/**
	 * CSR, experimental: a barrier a run-off border stops at, its line, editor m, and
	 * how far in from its line its face towards the track is, m (half a wall's width; a
	 * fence's 0). OpenStreetMap often draws a run-off area up to a wall's line, the
	 * wall's middle, sharing its points; the sides stop at the wall's face (half its
	 * width in), so a run-off border out to the line would put the wall half its
	 * width further out than the side beside it, a jog where the run-off starts.
	 */
	public static final class Wall
	{
		public final double[][]	points;
		public final double		face;

		public Wall(double[][] points, double face)
		{
			this.points = points;
			this.face = face;
		}
	}

	/**
	 * As plan, with the barriers a run-off border stops at: no further out at a
	 * segment's end than the nearest one's face (see Wall)
	 */
	public static Plan plan(TrackContext trackContext, List<double[][]> kerbOutline,
			List<Kerb> kerbs, List<Runoff> runoffs, List<Wall> walls)
	{
		return plan(trackContext, kerbOutline, null, kerbs, runoffs, walls);
	}

	/**
	 * As plan, the widths from the outline's edges as smoothing splines
	 * (utils.geo.RacewaySplines, the import's): at each segment's end, how far out
	 * along the square to the track each edge's spline is, exactly
	 *
	 * @param edgeSplines the outline's edges' splines in the editor's frame, or null
	 *            for the outline's lines (kerbOutline)
	 */
	public static Plan plan(TrackContext trackContext, List<double[][]> kerbOutline, utils.geo.SmoothingSpline.Index edgeSplines,
			List<Kerb> kerbs, List<Runoff> runoffs, List<Wall> walls)
	{
		if (edgeSplines != null && edgeSplines.isEmpty())
			edgeSplines = null;
		Plan plan = new Plan();
		plan.walls.addAll(walls);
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
				along += Segment.stepLength(p, k * stride);
		}
		plan.alongStart[count] = along;
		plan.hasKerbOutline = kerbOutline != null && !kerbOutline.isEmpty() || edgeSplines != null;
		plan.hasKerbs = kerbs != null && !kerbs.isEmpty();
		if (plan.hasKerbOutline)
			widths(trackContext, segments, kerbOutline, edgeSplines, plan);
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
		// the kerb there whether there's a run-off or not (for a grass taper beside one's square end)
		List<Double> anyKerbOf = new ArrayList<Double>();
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
				double middle = Segment.stepLength(p, o);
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
					double anyKerb = kerb;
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
					anyKerbOf.add(anyKerb);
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
		// the lap's start is no end: a stretch across it is one stretch. The samples
		// are taken from a gap between stretches on (the ones before it moved on a lap,
		// past its end), so each stretch is one run of them, measured and ended as any
		// other; where its ends are, back on the lap (onLap)
		double lap = plan.alongStart[count];
		int gap = 0;
		while (gap < n && has[gap])
			gap++;
		if (gap > 0 && gap < n)
		{
			List<double[]> moved = new ArrayList<double[]>(n);
			boolean[] movedHas = new boolean[n];
			for (int i = 0; i < n; i++)
			{
				int from = (gap + i) % n;
				double[] sample = samples.get(from);
				if (from < gap)
				{
					sample = sample.clone();
					sample[0] += lap;
				}
				moved.add(sample);
				movedHas[i] = has[from];
			}
			samples = moved;
			has = movedHas;
			java.util.Collections.rotate(surfaces, -gap);
			java.util.Collections.rotate(segmentOf, -gap);
			java.util.Collections.rotate(kerbOf, -gap);
			java.util.Collections.rotate(anyKerbOf, -gap);
		}
		// the first sample again, a lap on: what the last one's next is
		double[] lapOn = samples.get(0).clone();
		lapOn[0] += lap;
		// only long stretches
		for (int i = 0; i < n; i++)
		{
			if (!has[i] || i > 0 && has[i - 1])
				continue;
			int j = i;
			while (j + 1 < n && has[j + 1])
				j++;
			// (all the way round, none of it a gap: as long as the lap)
			double length = j - i + 1 == n ? lap : samples.get(j)[0] - samples.get(i)[0] + SAMPLE;
			if (length < LONG_RUNOFF)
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
		for (int i = 0; i < n; i++)
			edgeAt[i] = has[i] != has[(i + 1) % n] ? crossing(samples.get(i), i + 1 < n ? samples.get(i + 1) : lapOn, 3, narrow) : Double.NaN;
		for (int i = 0; i < n; i++)
			if (!Double.isNaN(edgeAt[i]))
				plan.ends.add(onLap(edgeAt[i], lap));
		// where a stretch ends square (along the track, and the run-off's width there)
		List<double[]> squareEnds = new ArrayList<double[]>();
		// beside each square end, a grass taper's: where the end is, how long, and before (1) or after (0) the run-off
		List<double[]> grassTapers = new ArrayList<double[]>();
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
			// (the samples start in a gap, so the stretch ends: at the last one, before
			// the first a lap on)
			double start = edgeAt[i - 1];
			double end = edgeAt[j];
			boolean ends = !Double.isNaN(end);
			if (!ends)
				end = samples.get(j)[0] + SAMPLE / 2;
			double length = end - start;
			double in = taper(samples, i, j, true), out = ends ? taper(samples, i, j, false) : 0;
			// a run-off whose outline ends square across (still about as wide at its
			// last bit as near its end): its border as wide right to the end, no
			// tapered piece (that's for a run-off that narrows to its end)
			if (square(samples, i, j, true))
			{
				in = 0;
				squareEnds.add(new double[] { onLap(start, lap), samples.get(i)[2] });
				grassTaper(samples, has, anyKerbOf, i, true, start, lap, plan, grassTapers);
			}
			if (ends && square(samples, i, j, false))
			{
				out = 0;
				squareEnds.add(new double[] { onLap(end, lap), samples.get(j)[2] });
				grassTaper(samples, has, anyKerbOf, j, false, end, lap, plan, grassTapers);
			}
			// at most half the stretch
			if (in + out > length / 2)
			{
				double k = length / 2 / (in + out);
				in *= k;
				out *= k;
			}
			if (in > 0)
				plan.ends.add(onLap(start + in, lap));
			if (ends && out > 0)
				plan.ends.add(onLap(end - out, lap));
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
			// (or a kerb at either end: one starting or ending in the segment, too near
			// its end to split it there, tapers across it, not dropped)
			if (kerbed * 2 >= with || kerbAt[s][0] > 0 || kerbAt[s][1] > 0)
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
			double[] squareStart = squareEnd(squareEnds, plan.alongStart, s, lap);
			double[] squareEnd = squareEnd(squareEnds, plan.alongStart, s + 1, lap);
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
			// and short of a barrier: out to its face, no further (see Wall)
			double startWall = wallRoom(r.segment, right, false, plan.walls), endWall = wallRoom(r.segment, right, true, plan.walls);
			if (startWall < startWidth)
			{
				startWidth = Math.max(0, round(startWall));
				plan.runoffsAtWalls++;
			}
			if (endWall < endWidth)
			{
				endWidth = Math.max(0, round(endWall));
				plan.runoffsAtWalls++;
			}
			curbStart = Math.min(curbStart, startWidth);
			curbEnd = Math.min(curbEnd, endWidth);
			plan.runoffBorders.add(new RunoffBorder(r.segment, right, startWidth, endWidth, r.surface, curbStart, curbEnd));
		}
		grassTapers(trackContext, segments, right, grassTapers, bordered, plan);
	}

	/** how much narrower the border beside a run-off's square end must be for a grass taper there, m */
	private static final double	GRASS_TAPER_STEP	= 0.1;

	/**
	 * CSR, experimental: a grass taper beside a run-off's square end. Where a run-off
	 * ends square, the border beside it (a curb, or none) is narrower, and the side's
	 * inner edge jumps in there: its ground, sloping out to the same outer edge from
	 * there, stands above or below the side before's, a crack between them. The border
	 * carries on past the end instead, of grass, narrowing to the border beside it
	 * along a short piece split off for it (twice as long as it narrows, at least
	 * TAPER_MIN, at most half the way to the next run-off), the curb inside it: the
	 * side's inner edge moves in along it, with no step.
	 *
	 * @param at the stretch's first sample (start) or last (else)
	 * @param edge where the stretch starts or ends, along the track
	 * @param tapers gets where the end is (on the lap), how long the taper is, and 1 when it's before the stretch's start, 0 after its end
	 */
	private static void grassTaper(List<double[]> samples, boolean[] has, List<Double> anyKerbOf, int at, boolean atStart, double edge, double lap,
		Plan plan, List<double[]> tapers)
	{
		int n = samples.size();
		// the sample just past the end, and how far the next stretch is (a lap round, past the last or first)
		int beyond = atStart ? at - 1 : at + 1;
		double room = Double.POSITIVE_INFINITY;
		for (int k = 1; k < n; k++)
		{
			int i = atStart ? at - k : at + k;
			double shift = i < 0 ? -lap : i >= n ? lap : 0;
			int m = ((i % n) + n) % n;
			if (has[m])
			{
				room = Math.abs(samples.get(m)[0] + shift - edge);
				break;
			}
		}
		int b = ((beyond % n) + n) % n;
		double width = samples.get(at)[2], kerb = anyKerbOf.get(b);
		double step = width - (Double.isNaN(kerb) ? 0 : kerb);
		if (Double.isNaN(width) || step < GRASS_TAPER_STEP)
			return;

		double length = Math.min(Math.max(TAPER_MIN, 2 * step), room / 2);
		// (a cut nearer a segment end than that isn't made)
		if (length < SQUARE_NEAR)
			return;
		double cut = atStart ? edge - length : edge + length;
		plan.ends.add(onLap(cut, lap));
		tapers.add(new double[] { onLap(edge, lap), length, atStart ? 1 : 0 });
	}

	/**
	 * The grass tapers' borders (see grassTaper): on the segment split off beside a
	 * run-off's square end, a plan border of grass from the run-off border's width
	 * there to the width of the border beside it, the curb inside it from the run-off
	 * border's to that border's, when it's a curb (none, else).
	 */
	private static void grassTapers(TrackContext trackContext, SegmentVector segments, boolean right, List<double[]> tapers,
		java.util.Set<Segment> bordered, Plan plan)
	{
		int count = segments.size();
		double lap = plan.alongStart[count];
		Map<Segment, RunoffBorder> runoffOf = new IdentityHashMap<Segment, RunoffBorder>();
		for (RunoffBorder r : plan.runoffBorders)
			if (r.right == right)
				runoffOf.put(r.segment, r);
		for (double[] taper : tapers)
		{
			boolean before = taper[2] > 0;
			for (int s = 0; s < count; s++)
			{
				Segment segment = segments.get(s);
				// the segment beside the end: starting there (after it), or ending there (before it)
				double at = before ? plan.alongStart[s + 1] : plan.alongStart[s];
				double apart = lapApart(at, taper[0], lap);
				boolean nearest = true;
				for (int k = 0; k + 1 < plan.alongStart.length && nearest; k++)
					nearest = lapApart(plan.alongStart[k], taper[0], lap) >= apart - 1e-9;
				if (apart > SQUARE_NEAR || !nearest || bordered.contains(segment)
					|| plan.alongStart[s + 1] - plan.alongStart[s] > taper[1] + SQUARE_NEAR)
					continue;
				Segment runoffSide = segments.get(before ? (s + 1) % count : (s - 1 + count) % count);
				Segment other = segments.get(before ? (s - 1 + count) % count : (s + 1) % count);
				RunoffBorder runoff = runoffOf.get(runoffSide);
				if (runoff == null)
					continue;
				// the run-off border's width and curb at its end, and the border beside's
				double from = before ? runoff.startWidth : runoff.endWidth, fromCurb = before ? runoff.curbStartWidth : runoff.curbEndWidth;
				RunoffBorder otherRunoff = runoffOf.get(other);
				double to;
				double toCurb = 0;
				if (otherRunoff != null)
				{
					to = before ? otherRunoff.endWidth : otherRunoff.startWidth;
					toCurb = before ? otherRunoff.curbEndWidth : otherRunoff.curbStartWidth;
				}
				else
				{
					// (as wide as it is, not to the centimetre: no step at all there)
					GameSides.State state = GameSides.of(other, right, trackContext);
					to = state == null || "no border".equals(state.borderStyle) ? 0 : before ? state.borderEndWidth : state.borderStartWidth;
					if (Double.isNaN(to) || to < 0)
						to = 0;
					if (state != null && "curb".equals(state.borderStyle))
						toCurb = to;
				}
				if (from - to < GRASS_TAPER_STEP)
					continue;
				double startWidth = before ? to : from, endWidth = before ? from : to;
				double curbStart = before ? toCurb : fromCurb, curbEnd = before ? fromCurb : toCurb;
				// short of the inside of a curve's centre and of a barrier's face, as the run-off is
				startWidth = Math.min(startWidth, insideRoom(trackContext, segments, s, right));
				endWidth = Math.min(endWidth, insideRoom(trackContext, segments, (s + 1) % count, right));
				startWidth = Math.max(0, Math.min(startWidth, round(wallRoom(segment, right, false, plan.walls))));
				endWidth = Math.max(0, Math.min(endWidth, round(wallRoom(segment, right, true, plan.walls))));
				plan.runoffBorders.add(new RunoffBorder(segment, right, startWidth, endWidth, GRASS, Math.min(curbStart, startWidth),
					Math.min(curbEnd, endWidth)));
				plan.grassTapers++;
				break;
			}
		}
	}

	/** the surface of a grass taper's border */
	public static final String	GRASS	= "grass";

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
	private static final double	CENTRE_GAP		= 0.1;
	/**
	 * how far short of a curve's centre a side on its inside ends (its barrier, if it has
	 * a width, inside that), m: as far short as a hairpin zipper's sides end round its
	 * nose (Zipper's TIP_SHORT), so the corners they share there stay shared
	 */
	public static final double	SIDE_CENTRE_GAP	= 0.02;
	/** how much wider than its room a side may be and be left as it is, m: the widths a zipper writes are rounded to a tenth of a millimetre */
	private static final double	ROOM_SLACK		= 0.0001;

	/**
	 * How wide a side may be, at a place along its segment, before it reaches its
	 * curve's centre (where the game folds it over): the curve's radius there less the
	 * road's half width, the border and the barrier's width, each straight between the
	 * segment's ends; unlimited where the segment isn't a curve to the side's hand.
	 *
	 * @param segment the segment
	 * @param state its side's state there (GameSides.of)
	 * @param right whether the side is the right one
	 * @param frac how far along the segment, 0 (its start) to 1 (its end)
	 * @return how wide, m (not rounded; it may be less than 0); infinite where the
	 *         segment isn't a curve to that hand
	 */
	private static double sideRoom(TrackContext trackContext, Segment segment, GameSides.State state, boolean right, double frac)
	{
		if (!(segment instanceof Curve) || right != segment.getType().equals("rgt"))
			return Double.POSITIVE_INFINITY;
		Curve curve = (Curve) segment;
		double[] widths = segment.getValidMainWidths(trackContext);
		double half = widths[right ? 1 : 0] + (widths[right ? 3 : 2] - widths[right ? 1 : 0]) * frac;
		double radius = curve.getRadiusStart() + (curve.getValidRadiusEnd() - curve.getRadiusStart()) * frac;
		double startBorder = Double.isNaN(state.borderStartWidth) ? 0 : state.borderStartWidth;
		double endBorder = Double.isNaN(state.borderEndWidth) ? 0 : state.borderEndWidth;
		double barrier = Double.isNaN(state.barrierWidth) ? 0 : state.barrierWidth;
		return radius - half - (startBorder + (endBorder - startBorder) * frac) - barrier;
	}

	/**
	 * Sides on the inside of a curve made no wider than their room (sideRoom) less
	 * SIDE_CENTRE_GAP: past the centre the game folds the side and its barrier over.
	 * At an end where two segments' sides share their corner (as wide there), the
	 * least room of both, so the corner stays one; where they step, each its own. A
	 * side as wide as that, or a hair wider (ROOM_SLACK: a zipper's corners round a
	 * hairpin's nose), is left as it is, so the corners a zipper shares with the other
	 * leg stay shared; one narrowed is made it rounded down to the centimetre. The
	 * last step of the barrier import, whatever made the side that wide (a barrier
	 * beyond the centre).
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
			// each side's room at its start and end, not rounded
			double[] startRoom = new double[n], endRoom = new double[n];
			for (int s = 0; s < n; s++)
			{
				GameSides.State st = states[s];
				startRoom[s] = sideRoom(trackContext, segments.get(s), st, right, 0) - SIDE_CENTRE_GAP;
				endRoom[s] = sideRoom(trackContext, segments.get(s), st, right, 1) - SIDE_CENTRE_GAP;
			}
			// at each segment's start, whether its side shares its corner with the one
			// before's end (as wide there): then both the least room of the two
			boolean[] shared = new boolean[n];
			for (int c = 0; c < n; c++)
				shared[c] = Math.abs(states[c].sideStartWidth - states[(c - 1 + n) % n].sideEndWidth) <= ROOM_SLACK;
			for (int s = 0; s < n; s++)
			{
				GameSides.State st = states[s];
				double start = st.sideStartWidth, end = st.sideEndWidth;
				int next = (s + 1) % n;
				double capStart = shared[s] ? Math.min(startRoom[s], endRoom[(s - 1 + n) % n]) : startRoom[s];
				double capEnd = shared[next] ? Math.min(endRoom[s], startRoom[next]) : endRoom[s];
				boolean narrowStart = start > capStart + ROOM_SLACK, narrowEnd = end > capEnd + ROOM_SLACK;
				if (!narrowStart && !narrowEnd)
					continue;
				Segment segment = segments.get(s);
				SegmentSide side = right ? segment.getRight() : segment.getLeft();
				step.before(segment);
				side.setSideStartWidth(narrowStart ? Math.max(0, Math.floor(capStart * 100) / 100) : start);
				side.setSideEndWidth(narrowEnd ? Math.max(0, Math.floor(capEnd * 100) / 100) : end);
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

	/**
	 * @return the square stretch end at the segment end (the start of segment s, or
	 *         the lap's end for the last): within SQUARE_NEAR, either way round the lap
	 *         (at its end too, for one at its start), and no other segment end nearer
	 *         to it (a kerb's end can be split nearer); null for none
	 */
	private static double[] squareEnd(List<double[]> squareEnds, double[] alongStart, int s, double lap)
	{
		double along = alongStart[s];
		for (double[] end : squareEnds)
		{
			double apart = lapApart(end[0], along, lap);
			if (apart > SQUARE_NEAR)
				continue;
			boolean nearest = true;
			for (int k = 0; k + 1 < alongStart.length && nearest; k++)
				nearest = lapApart(end[0], alongStart[k], lap) >= apart - 1e-9;
			if (nearest)
				return end;
		}
		return null;
	}

	/** @return how far apart two places along the lap are, either way round it */
	private static double lapApart(double a, double b, double lap)
	{
		double apart = Math.abs(a - b) % lap;
		return Math.min(apart, lap - apart);
	}

	/** @return where along the lap that is, from its start (along may be past its end) */
	private static double onLap(double along, double lap)
	{
		return lap > 0 ? ((along % lap) + lap) % lap : along;
	}

	/** how far a segment end can be from where a run-off ends square and be that end, m (a cut no nearer an end than the import's KEEP_END isn't made); the nearest segment end to it only (a kerb's end can be split nearer) */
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
	 * @return how far out from the road's edge, at the segment's start or end on that
	 *         hand, along the line across the track there, the nearest barrier's face
	 *         is (see Wall), m; infinite for none
	 */
	private static double wallRoom(Segment segment, boolean right, boolean atEnd, List<Wall> walls)
	{
		Point3D[] p = segment.getPoints();
		if (walls.isEmpty() || p == null || segment.nbSteps <= 0 || p.length % segment.nbSteps != 0)
			return Double.POSITIVE_INFINITY;
		int o = (atEnd ? segment.nbSteps - 1 : 0) * (p.length / segment.nbSteps);
		Point3D edge = p[o + (right ? (atEnd ? Segment.TRACK_END_RIGHT : Segment.TRACK_START_RIGHT) : (atEnd ? Segment.TRACK_END_LEFT : Segment.TRACK_START_LEFT))];
		Point3D other = p[o + (right ? (atEnd ? Segment.TRACK_END_LEFT : Segment.TRACK_START_LEFT) : (atEnd ? Segment.TRACK_END_RIGHT : Segment.TRACK_START_RIGHT))];
		double dx = edge.x - other.x, dy = edge.y - other.y, lg = Math.hypot(dx, dy);
		if (lg < 1e-9)
			return Double.POSITIVE_INFINITY;
		return wallRoom(edge.x, edge.y, dx / lg, dy / lg, walls);
	}

	/** @return how far out from (x, y) along (dx, dy), a unit way, the nearest barrier's face is, m; infinity for none */
	private static double wallRoom(double x, double y, double dx, double dy, List<Wall> walls)
	{
		double room = Double.POSITIVE_INFINITY;
		for (Wall w : walls)
			for (int i = 1; i < w.points.length; i++)
			{
				double[] a = w.points[i - 1], b = w.points[i];
				double ex = b[0] - a[0], ey = b[1] - a[1];
				double den = dx * ey - dy * ex;
				if (Math.abs(den) < 1e-12)
					continue;
				double wx = a[0] - x, wy = a[1] - y;
				double t = (wx * ey - wy * ex) / den, u = (wx * dy - wy * dx) / den;
				if (u >= 0 && u <= 1 && t > 0)
					room = Math.min(room, t - w.face);
			}
		return room;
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
	 * @param nearest2 gets the nearest run-off's gap beyond the edge (or the kerb's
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
				double middle = Segment.stepLength(p, o);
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
		// (and where one starts or ends between the lap's last sample and its first, a
		// lap on: back on the lap)
		double lap = plan.alongStart[count];
		double[] lapOn = samples.get(0).clone();
		lapOn[0] += lap;
		for (int i = 0; i < n; i++)
			if (has[i] != has[(i + 1) % n])
				plan.ends.add(onLap(crossing(samples.get(i), i + 1 < n ? samples.get(i + 1) : lapOn, 2, inside), lap));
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

	/**
	 * The half widths at each segment's start (and the lap's end) from the outline:
	 * from its edges' splines when there are some, square to the track at the end
	 * exactly, else from its lines, the middle of five places around the end.
	 */
	private static void widths(TrackContext trackContext, SegmentVector segments, List<double[][]> outline, utils.geo.SmoothingSpline.Index splines,
		Plan plan)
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
				if (splines != null)
				{
					// the edge's spline, where the square to the track meets it
					double h = splines.ray(cx, cy, dx, dy, MIN_HALF, MAX_HALF);
					if (!Double.isNaN(h) && Math.abs(h - (side == 0 ? nowLeft : nowRight)) > MAX_CHANGE)
					{
						plan.refused++;
						h = Double.NaN;
					}
					half[side] = Double.isNaN(h) ? Double.NaN : Math.round(h * 1000) / 1000.0;
					continue;
				}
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
	 *         edge, either side, as Import features finds them (one beyond another isn't)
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
				double middle = Segment.stepLength(p, o);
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
			{
				double end = kerbEnd(samples, kerb, i, kerbs);
				plan.ends.add(end);
				plan.featureEnds.add(end);
			}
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
		if (index < 0)
			return halfway;
		double ex = b[2] - a[2], ey = b[3] - a[3], lg = ex * ex + ey * ey;
		if (lg < 1e-12)
			return halfway;
		double[][] q = kerbs.get(index).points;
		if (kerbs.get(index).area)
		{
			// an area: where its outline reaches furthest along the road past the
			// samples, its tip (of its corners near the road's edge, within
			// KERB_END_SAMPLES samples): where it ends after the one with it, or starts
			// before it
			double reach = KERB_REACH + MAX_KERB, best = Double.NaN;
			for (double[] corner : q)
			{
				double f = ((corner[0] - a[2]) * ex + (corner[1] - a[3]) * ey) / lg;
				double across = Math.abs((corner[0] - a[2]) * ey - (corner[1] - a[3]) * ex) / Math.sqrt(lg);
				if (f < -KERB_END_SAMPLES || f > 1 + KERB_END_SAMPLES || across > reach)
					continue;
				if (Double.isNaN(best) || (kerb[i] ? f > best : f < best))
					best = f;
			}
			return Double.isNaN(best) ? halfway : a[0] + best * (b[0] - a[0]);
		}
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
	 * @param chosen gets the index in kerbs of the kerb whose width it is, -1 for none (null: not wanted)
	 * @param fixed the track is one width all round (variable widths being
	 *            experimental): its edge is off the real road's, so a kerb can start
	 *            further out (KERB_REACH_FIXED), and the width is the kerb's own, from
	 *            where it starts, not from the track's edge (that would take in the road
	 *            between them)
	 * @return how wide a kerb is out from the road's edge at (ex, ey), the way out (ux,
	 *         uy); 0 for none. Only the kerb nearest the road, the one touching it: one
	 *         beyond it (a second kerb against its outer edge, like a sausage kerb at an
	 *         apex) isn't the road's.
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
			// no curb inside it (only a plan border has one): none left from when the side
			// was a run-off's, or a piece split off one
			noCurb(side);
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
	 * @return whether a border is a run-off's as applyRunoffBorders makes one with a
	 *         kerb: its own curb, then one plan strip out to its outer edge
	 */
	private static boolean runoffStrips(GameSides.State state)
	{
		return BorderStrip.isRunoff(state.borderStrips);
	}

	/**
	 * CSR, experimental: the sides with a plan border (with a width), or a run-off's
	 * curb and plan strip (runoffStrips), that the plan gives no run-off border: where OpenStreetMap has no narrow run-off beside them
	 * now. A plan border there may be a run-off's from an import before (the run-off
	 * since gone, or never there) or the user's own: the file doesn't say which, so
	 * the user's asked before applyRunoffBorders clears them.
	 *
	 * @param names
	 *            if not null, gets each side's name, as "curve 12 (left)"
	 * @return the sides, in the segments' order, left then right
	 */
	public static List<SegmentSide> staleRunoffBorders(TrackContext trackContext, Plan plan, List<String> names)
	{
		List<SegmentSide> stale = new ArrayList<SegmentSide>();
		if (plan == null || !runoffBordersAllowed(trackContext))
			return stale;
		java.util.Set<SegmentSide> bordered = java.util.Collections.newSetFromMap(new IdentityHashMap<SegmentSide, Boolean>());
		for (RunoffBorder r : plan.runoffBorders)
			bordered.add(r.right ? r.segment.getRight() : r.segment.getLeft());
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State state = GameSides.first(right, trackContext);
			for (Segment segment : trackContext.getTrackData().getSegments())
			{
				state = GameSides.next(state, segment, right, trackContext);
				SegmentSide side = right ? segment.getRight() : segment.getLeft();
				boolean runoff = "plan".equals(state.borderStyle) && (state.borderStartWidth > 0 || state.borderEndWidth > 0) || runoffStrips(state);
				if (runoff && !bordered.contains(side))
				{
					stale.add(side);
					if (names != null)
						names.add(segment.getName() + (right ? " (right)" : " (left)"));
				}
			}
		}
		return stale;
	}

	/**
	 * CSR, experimental: gives the sides of the plan's narrow run-offs along the road
	 * their run-off borders (plan, of the run-off's surface, as wide as it reaches out
	 * at the segment's start and end). With clearStale (the user asked: see
	 * staleRunoffBorders), a side with a plan border and no run-off beside it now
	 * loses it: the curb inside it becomes its border, else it has none. Every other
	 * side's border is left as it was.
	 *
	 * @return the undo step, or null when there are none
	 */
	public static UndoInterface applyRunoffBorders(TrackContext trackContext, Plan plan, boolean clearStale)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		plan.runoffBordersCleared = 0;
		if (!runoffBordersAllowed(trackContext))
			return null;
		java.util.Set<SegmentSide> stale = java.util.Collections.newSetFromMap(new IdentityHashMap<SegmentSide, Boolean>());
		if (clearStale)
			stale.addAll(staleRunoffBorders(trackContext, plan, null));
		if (plan.runoffBorders.isEmpty() && stale.isEmpty())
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
			// the kerb between the road and the run-off as the border's own curb (its height
			// and surface the curb's the side had, else the editor's defaults), the run-off
			// a plan strip from it out to the border's edge (BorderStrip); none where
			// there's no kerb: a plan border
			GameSides.State was = before.get(side);
			boolean curb = "curb".equals(was.borderStyle) && (was.borderStartWidth > 0 || was.borderEndWidth > 0);
			side.setBorderStrips(null);
			if (r.hasCurb())
			{
				double height = curb ? Math.max(was.borderStartHeight, was.borderEndHeight) : SegmentSide.DEFAULT_BORDER_CURB_HEIGHT;
				side.setBorderStyle("curb");
				side.setBorderHeight(height > 0 ? height : SegmentSide.DEFAULT_BORDER_CURB_HEIGHT);
				side.setBorderSurface(curb ? was.borderSurface
					: r.right ? SegmentSide.DEFAULT_BORDER_CURB_RIGHT_SURFACE : SegmentSide.DEFAULT_BORDER_CURB_LEFT_SURFACE);
				java.util.List<BorderStrip> strips = new ArrayList<BorderStrip>();
				strips.add(new BorderStrip(null, r.curbStartWidth, r.curbEndWidth == r.curbStartWidth ? Double.NaN : r.curbEndWidth, Double.NaN,
					Double.NaN, Double.NaN, Double.NaN, r.surface, null, Double.NaN, null, null));
				side.setBorderStrips(strips);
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
		// the run-off borders with no run-off beside them now: a kerb's own curb as the
		// border (its width, the first strip's distances; its heights and surface),
		// else none (0 wide)
		java.util.Set<SegmentSide> cleared = java.util.Collections.newSetFromMap(new IdentityHashMap<SegmentSide, Boolean>());
		for (Segment segment : segments)
			for (boolean right : new boolean[] { false, true })
			{
				SegmentSide side = right ? segment.getRight() : segment.getLeft();
				if (!stale.contains(side))
					continue;
				GameSides.State was = before.get(side);
				// (the border's own curb, as wide as its first strip leaves it)
				boolean kerb = "curb".equals(was.borderStyle) && runoffStrips(was);
				double curbStart = kerb ? round(BorderStrip.ownWidth(was.borderStrips, 0, was.borderStartWidth)) : 0;
				double curbEnd = kerb ? round(BorderStrip.ownWidth(was.borderStrips, 1, was.borderEndWidth)) : 0;
				boolean curb = curbStart > 0 || curbEnd > 0;
				step.before(segment);
				side.setBorderStyle("curb");
				side.setBorderWidth(Double.NaN);
				side.setBorderStartWidth(curbStart);
				side.setBorderEndWidth(curbEnd);
				side.setBorderHeight(Double.NaN);
				double heightStart = 0, heightEnd = 0;
				if (curb)
				{
					heightStart = was.borderStartHeight > 0 ? was.borderStartHeight : SegmentSide.DEFAULT_BORDER_CURB_HEIGHT;
					heightEnd = was.borderEndHeight > 0 ? was.borderEndHeight : heightStart;
					side.setBorderSurface(was.borderSurface != null ? was.borderSurface
						: right ? SegmentSide.DEFAULT_BORDER_CURB_RIGHT_SURFACE : SegmentSide.DEFAULT_BORDER_CURB_LEFT_SURFACE);
				}
				else
					side.setBorderSurface(was.borderSurface);
				side.setBorderStartHeight(heightStart);
				side.setBorderEndHeight(heightEnd);
				if (curbStart == curbEnd)
				{
					side.setBorderStartWidth(Double.NaN);
					side.setBorderEndWidth(Double.NaN);
					side.setBorderWidth(curbStart);
				}
				if (heightStart == heightEnd)
				{
					side.setBorderStartHeight(Double.NaN);
					side.setBorderEndHeight(Double.NaN);
					side.setBorderHeight(heightStart);
				}
				noCurb(side);
				cleared.add(side);
			}
		plan.runoffBordersCleared = cleared.size();
		// the others' borders as they were (the next ones would carry these on)
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State previous = GameSides.first(right, trackContext);
			for (Segment segment : segments)
			{
				SegmentSide side = right ? segment.getRight() : segment.getLeft();
				GameSides.State state = GameSides.next(previous, segment, right, trackContext);
				GameSides.State was = before.get(side);
				if (!changed.containsKey(side) && !cleared.contains(side) && !sameBorder(state, was))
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
	 *         run-off's (a plan border, or a curb border that's a run-off with a kerb:
	 *         BorderStrip.isRunoff): it ends as its run-off does, narrowing along its
	 *         own end where the run-off narrows to it (RoadSurface.runoffBorders),
	 *         square where it ends square
	 */
	private static boolean tapers(GameSides.State s)
	{
		return "curb".equals(s.borderStyle) && !BorderStrip.isRunoff(s.borderStrips) || "wall".equals(s.borderStyle);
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
				Bare bare = new Bare(segments.get(s), right, SegmentSplitter.drivenLength(trackContext, segments.get(s)));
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
		// (in order along the track: the pieces split off are named in it, the same each time)
		Map<Segment, List<Double>> cuts = new java.util.LinkedHashMap<Segment, List<Double>>();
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
			// its strips (BorderStrip), from the border's at its end down to nothing, or up
			// from nothing to the next one's at its start: none where neither has any
			side.setBorderStrips(taperStrips(bare.before, bare.after));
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
				if (!changed.containsKey(side) && !sameBorder(state, was))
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
	 * Curbs' heights along each run of curb borders that meet (one after another, of
	 * one surface, as wide where they meet): one height for the run, at its widest,
	 * going down in proportion to the width, each segment's start and end heights set
	 * to that. A segment's own "height" makes its height go with its width from its
	 * own widest end, and two segments of one kerb, widest at different widths, then
	 * meet at different heights (a step, though they're as wide there). The run's
	 * height is its highest (each segment's at its widest), so importing again finds
	 * the same.
	 *
	 * @param count set to how many curbs' heights changed
	 * @return the undo step, null when nothing changed
	 */
	public static UndoInterface levelCurbHeights(TrackContext trackContext, int[] count)
	{
		count[0] = 0;
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int n = segments.size();
		Step step = new Step(segments, "giving the curbs one height along each kerb");
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State[] states = new GameSides.State[n];
			GameSides.State state = GameSides.first(right, trackContext);
			for (int s = 0; s < n; s++)
				states[s] = state = GameSides.next(state, segments.get(s), right, trackContext);
			boolean[] curb = new boolean[n];
			for (int s = 0; s < n; s++)
				curb[s] = "curb".equals(states[s].borderStyle) && (states[s].borderStartWidth > 0 || states[s].borderEndWidth > 0);
			// where a run starts: a curb not joined to the one before it (a lap of
			// curbs all joined isn't levelled)
			int first = -1;
			for (int s = 0; s < n && first < 0; s++)
				if (curb[s] && !joined(states[(s - 1 + n) % n], states[s], curb[(s - 1 + n) % n]))
					first = s;
			if (first < 0)
				continue;
			for (int k = 0; k < n; k++)
			{
				int s = (first + k) % n;
				if (!curb[s] || joined(states[(s - 1 + n) % n], states[s], curb[(s - 1 + n) % n]))
					continue;
				// the run from s
				List<Integer> run = new ArrayList<Integer>();
				for (int t = s; run.size() < n; t = (t + 1) % n)
				{
					run.add(t);
					int u = (t + 1) % n;
					if (!curb[u] || !joined(states[t], states[u], true))
						break;
				}
				double wide = 0, high = 0;
				for (int t : run)
				{
					GameSides.State st = states[t];
					wide = Math.max(wide, Math.max(st.borderStartWidth, st.borderEndWidth));
					high = Math.max(high, Math.max(st.borderStartHeight, st.borderEndHeight));
				}
				if (wide <= 0 || high <= 0)
					continue;
				for (int t : run)
				{
					GameSides.State st = states[t];
					double start = Math.round(high * st.borderStartWidth / wide * 10000) / 10000.0;
					double end = Math.round(high * st.borderEndWidth / wide * 10000) / 10000.0;
					Segment segment = segments.get(t);
					SegmentSide side = right ? segment.getRight() : segment.getLeft();
					// (set as they are, rounded, even where they're about that already:
					// importing again then finds them the same)
					if (Double.isNaN(side.getBorderHeight()) && side.getBorderStartHeight() == start && side.getBorderEndHeight() == end)
						continue;
					step.before(segment);
					side.setBorderHeight(Double.NaN);
					side.setBorderStartHeight(start);
					side.setBorderEndHeight(end);
					if (Math.abs(start - st.borderStartHeight) >= 0.00005 || Math.abs(end - st.borderEndHeight) >= 0.00005)
						count[0]++;
				}
			}
		}
		return step.finish();
	}

	/** @return whether a curb border (after) carries on from the one before it: a curb, of its surface, as wide where they meet */
	private static boolean joined(GameSides.State before, GameSides.State after, boolean beforeIsCurb)
	{
		return beforeIsCurb && "curb".equals(after.borderStyle) && java.util.Objects.equals(before.borderSurface, after.borderSurface)
			&& Math.abs(before.borderEndWidth - after.borderStartWidth) < 0.001 && after.borderStartWidth > 0;
	}

	/** clears a side's border strips: none of its own */
	private static void noCurb(SegmentSide side)
	{
		side.setBorderStrips(null);
	}

	/**
	 * @return the strips of a bare side a border tapers into (applyBorderTapers): the
	 *         border's before it as they end, going down to nothing at the side's end
	 *         (their distances and widths, so each keeps its share of the narrowing
	 *         border), or the one's after it, up from nothing at its start, as they start
	 *         there; null when the border it takes them from has none, or both have them
	 *         and they differ in their styles
	 */
	private static java.util.List<BorderStrip> taperStrips(GameSides.State before, GameSides.State after)
	{
		java.util.List<BorderStrip> a = before == null ? java.util.Collections.<BorderStrip> emptyList() : before.borderStrips;
		java.util.List<BorderStrip> b = after == null ? java.util.Collections.<BorderStrip> emptyList() : after.borderStrips;
		if (a.isEmpty() && b.isEmpty())
			return null;
		if (!a.isEmpty() && !b.isEmpty())
		{
			if (a.size() != b.size())
				return null;
			for (int i = 0; i < a.size(); i++)
				if (!a.get(i).style().equals(b.get(i).style()))
					return null;
		}
		java.util.List<BorderStrip> from = a.isEmpty() ? b : a;
		java.util.List<BorderStrip> strips = new ArrayList<BorderStrip>();
		for (int i = 0; i < from.size(); i++)
		{
			BorderStrip s = from.get(i);
			BorderStrip x = a.isEmpty() ? null : a.get(i).between(1, 1), y = b.isEmpty() ? null : b.get(i).between(0, 0);
			double d0 = x == null ? 0 : x.getStartDistance(), d1 = y == null ? 0 : y.getStartDistance();
			double w0 = x == null ? 0 : x.getStartWidth(), w1 = y == null ? 0 : y.getStartWidth();
			BorderStrip t = (x != null ? x : y);
			strips.add(t.withDistances(s.hasDistance() ? d0 : Double.NaN, s.hasDistance() ? d1 : Double.NaN)
				.withWidths(Double.isNaN(s.getStartWidth()) ? Double.NaN : w0, Double.isNaN(s.getStartWidth()) ? Double.NaN : w1));
		}
		return strips;
	}

	/**
	 * @return which of the run-offs give the road a run-off somewhere: the ones nearest its
	 *         edge, either side, as Import features finds them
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
		/** whether it's over any other ground where they overlap (the pit lane's own asphalt), not the smaller one */
		final boolean		over;

		public Ground(String surface, List<double[][]> ways)
		{
			this(surface, ways, false);
		}

		/** @param over whether it's over any other ground where they overlap, not the smaller one */
		public Ground(String surface, List<double[][]> ways, boolean over)
		{
			this.surface = surface;
			this.ways = ways;
			this.over = over;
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
			// its area: its rings', the largest less the others (a multipolygon's holes); a way in pieces adds up as one ring
			double total = 0, largest = 0;
			for (double[][] way : ways)
			{
				double a = 0;
				for (int i = 0; i + 1 < way.length; i++)
					a += way[i][0] * way[i + 1][1] - way[i + 1][0] * way[i][1];
				a = Math.abs(a) / 2;
				total += a;
				largest = Math.max(largest, a);
			}
			double area = largest - (total - largest);
			this.area = area > 0 ? area : (x1 - x0) * (y1 - y0);
		}

		/** m², what it covers (its bounding box's when its rings don't add up) */
		private final double	area;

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

		/** @return how much it covers, to pick the smallest area at a place (a run-off painted on a lane, a gravel trap in a field) */
		double size()
		{
			return area;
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
		/**
		 * CSR, experimental: the strips across it with other surfaces, out from its inner
		 * edge to the barrier (surface is then the innermost ground's); empty for none; null
		 * when the side's strips are left as they are
		 */
		public final List<SideStrip>	strips;

		SideSurface(Segment segment, boolean right, String surface, double found)
		{
			this(segment, right, surface, found, null);
		}

		SideSurface(Segment segment, boolean right, String surface, double found, List<SideStrip> strips)
		{
			this.segment = segment;
			this.right = right;
			this.surface = surface;
			this.found = found;
			this.strips = strips;
		}
	}

	/** across a side, how far apart the ground is looked at, m */
	private static final double	STRIP_SAMPLE	= 0.1;
	/** a strip narrower than this at both of the segment's ends goes to its neighbour, m */
	public static final double	NARROWEST_STRIP	= 0.3;

	/**
	 * CSR, experimental: the sides' surfaces across them, from the ground they're on
	 * (OpenStreetMap's run-offs and surface areas, the smallest at each place): at
	 * the segment's start and end the ground is looked at across the side, from its
	 * inner edge out, every STRIP_SAMPLE m; ground no area covers goes to the
	 * ground beside it, and so do strips under NARROWEST_STRIP m. The two ends are
	 * paired as sequences of surfaces (the longest common one), a strip at one end
	 * only having no width at the other. The innermost ground is the side's own
	 * surface, the others its strips (SideStrip), out from its inner edge: the first
	 * with distances, the last without widths (it reaches the barrier). A side not
	 * enough on mapped ground keeps its strips, unless they no longer fit it
	 * (SideStrip.fits, reaching a locked barrier: a fit before's, the side another
	 * width since): it loses them. A side gets them when at least
	 * half of it is on ground with a surface at both ends; a side all of one ground
	 * has no strips. The track's points must be worked out.
	 *
	 * @return the sides whose surface or strips change
	 */
	public static List<SideSurface> sideStrips(TrackContext trackContext, List<Ground> grounds)
	{
		return sideStrips(trackContext, grounds, null, null, false);
	}

	/**
	 * As sideStrips(trackContext, grounds), for some sides only, as Fit the Lane
	 * gives the sides it fits their surfaces.
	 *
	 * @param which the sides to look at (a segment, and whether its right side);
	 *            null for all
	 * @param rename a ground's surface as it's used on a side (the pit lane's
	 *            asphalt as the pits' along the stalls, say); null for as it is
	 * @param unknownKeepsSide whether ground no area covers keeps the side's surface
	 *            (one at least partly covered gets strips), rather than going to the
	 *            ground beside it (half of the side must be covered)
	 */
	public static List<SideSurface> sideStrips(TrackContext trackContext, List<Ground> grounds,
		java.util.function.BiPredicate<Segment, Boolean> which, java.util.function.BiFunction<Segment, String, String> rename,
		boolean unknownKeepsSide)
	{
		List<SideSurface> result = new ArrayList<SideSurface>();
		if (grounds == null || grounds.isEmpty())
			return result;
		Map<SegmentSide, String> now = surfaces(trackContext);
		for (Segment segment : trackContext.getTrackData().getSegments())
			for (boolean right : new boolean[] { false, true })
			{
				if (which != null && !which.test(segment, right))
					continue;
				Point3D[] points = segment.getPoints();
				if (points == null || segment.nbSteps <= 0 || points.length % segment.nbSteps != 0)
					continue;
				int stride = points.length / segment.nbSteps, last = (segment.nbSteps - 1) * stride;
				if (stride < Segment.RIGHT_SIDE_START_LEFT + 1)
					continue;
				SegmentSide side = right ? segment.getRight() : segment.getLeft();
				String unknown = unknownKeepsSide ? now.get(side) : null;
				java.util.function.Function<String, String> as = rename == null ? null : g -> rename.apply(segment, g);
				int is = right ? Segment.RIGHT_SIDE_START_LEFT : Segment.LEFT_SIDE_START_RIGHT;
				int ie = right ? Segment.RIGHT_SIDE_END_LEFT : Segment.LEFT_SIDE_END_RIGHT;
				int os = right ? Segment.RIGHT_SIDE_START_RIGHT : Segment.LEFT_SIDE_START_LEFT;
				int oe = right ? Segment.RIGHT_SIDE_END_RIGHT : Segment.LEFT_SIDE_END_LEFT;
				double[] found = new double[1];
				List<Run> start = across(points[is], points[os], grounds, found, unknown, as);
				double foundStart = found[0];
				List<Run> end = across(points[last + ie], points[last + oe], grounds, found, unknown, as);
				double needed = unknown != null ? 1e-9 : SURFACE_FOUND;
				List<Run[]> pairs = start == null || end == null || foundStart < needed || found[0] < needed ? null : align(start, end);
				if (pairs == null || pairs.isEmpty())
				{
					// not enough of the side on mapped ground to fit its strips: its strips as they
					// are, unless they no longer fit it (from a fit before, with the side another
					// width since): then none, as they'd be cut off or leave a gap to a locked barrier
					double[] widths = segment.sideWidthsAtEnds(right);
					if (side.hasStrips() && widths != null && !SideStrip.fits(side.getStrips(), widths[0], widths[1], side.isBarrierLocked()))
						result.add(new SideSurface(segment, right, now.get(side), Math.min(foundStart, found[0]), new ArrayList<SideStrip>()));
					continue;
				}
				// the innermost ground is the side's own surface, the others its strips out from its inner edge: the
				// first starts as far out as the own surface reaches (its distances), each next where the one before it
				// ends (their edges to a centimetre), and the last has no widths, so it reaches the barrier however
				// the side's outer edge moves
				String surface = pairs.get(0)[0].surface;
				List<SideStrip> strips = new ArrayList<SideStrip>();
				for (int k = 1; k < pairs.size(); k++)
				{
					double in0 = cm(pairs.get(k)[0].from), in1 = cm(pairs.get(k)[1].from);
					boolean lastOne = k + 1 == pairs.size();
					double w0 = lastOne ? Double.NaN : round(Math.max(0, cm(pairs.get(k + 1)[0].from) - in0));
					double w1 = lastOne ? Double.NaN : round(Math.max(0, cm(pairs.get(k + 1)[1].from) - in1));
					strips.add(k == 1 ? new SideStrip(round(in0), round(in1), w0, w1, pairs.get(k)[0].surface)
						: new SideStrip(w0, w1, pairs.get(k)[0].surface));
				}
				if (surface.equals(now.get(side)) && strips.equals(side.getStrips()))
					continue;
				result.add(new SideSurface(segment, right, surface, Math.min(foundStart, found[0]), strips));
			}
		return result;
	}

	/** @return a distance down to a centimetre */
	private static double cm(double d)
	{
		return Math.floor(d * 100 + 1e-6) / 100;
	}

	/** a stretch of one ground across a side: its surface, from and to (m out from the side's inner edge) */
	private static final class Run
	{
		final String	surface;
		double			from, to;

		Run(String surface, double from, double to)
		{
			this.surface = surface;
			this.from = from;
			this.to = to;
		}

		double width()
		{
			return to - from;
		}
	}

	/**
	 * @return the ground across from inner to outer, in runs of one surface: ground
	 *         no area covers and runs narrower than NARROWEST_STRIP go to the run
	 *         outside them (the outermost to the one inside it); null when it's
	 *         too narrow or nothing covers it. found[0]: how much of it is covered.
	 *         unknown: the surface of ground no area covers (null: it goes to the run
	 *         beside it); rename: a ground's surface as it's used (null: as it is)
	 */
	private static List<Run> across(Point3D inner, Point3D outer, List<Ground> grounds, double[] found, String unknown,
		java.util.function.Function<String, String> rename)
	{
		found[0] = 0;
		if (inner == null || outer == null)
			return null;
		double width = Math.hypot(outer.x - inner.x, outer.y - inner.y);
		if (width < STRIP_SAMPLE)
			return null;
		int n = Math.max(1, (int) Math.round(width / STRIP_SAMPLE));
		List<Run> runs = new ArrayList<Run>();
		int covered = 0;
		for (int i = 0; i < n; i++)
		{
			double t = (i + 0.5) / n, x = inner.x + (outer.x - inner.x) * t, y = inner.y + (outer.y - inner.y) * t;
			Ground ground = null;
			// (the smallest there, one that's over the others first)
			for (Ground g : grounds)
				if ((ground == null || g.over && !ground.over || g.over == ground.over && g.size() < ground.size()) && g.contains(x, y))
					ground = g;
			String surface = ground == null ? null : rename == null ? ground.surface : rename.apply(ground.surface);
			if (surface != null)
				covered++;
			else
				surface = unknown;
			double from = width * i / n, to = width * (i + 1) / n;
			Run lastRun = runs.isEmpty() ? null : runs.get(runs.size() - 1);
			if (lastRun != null && java.util.Objects.equals(lastRun.surface, surface))
				lastRun.to = to;
			else
				runs.add(new Run(surface, from, to));
		}
		found[0] = (double) covered / n;
		if (covered == 0)
			return null;
		// no ground, then slivers: to the run outside (the outermost to the one inside)
		for (boolean slivers : new boolean[] { false, true })
			for (int k = 0; k < runs.size() && runs.size() > 1; k++)
			{
				Run r = runs.get(k);
				if (slivers ? r.width() >= NARROWEST_STRIP : r.surface != null)
					continue;
				if (k + 1 < runs.size())
					runs.get(k + 1).from = r.from;
				else
					runs.get(k - 1).to = r.to;
				runs.remove(k);
				// neighbours of one surface joined
				for (int j = 1; j < runs.size(); j++)
					if (java.util.Objects.equals(runs.get(j).surface, runs.get(j - 1).surface))
					{
						runs.get(j - 1).to = runs.get(j).to;
						runs.remove(j--);
					}
				k = -1;
			}
		return runs.get(0).surface == null ? null : runs;
	}

	/**
	 * @return the runs at a segment's start and end paired by surface, as sequences
	 *         (the longest common one); a run at one end only has no width at the other
	 */
	private static List<Run[]> align(List<Run> a, List<Run> b)
	{
		int n = a.size(), m = b.size();
		int[][] l = new int[n + 1][m + 1];
		for (int i = n - 1; i >= 0; i--)
			for (int j = m - 1; j >= 0; j--)
				l[i][j] = a.get(i).surface.equals(b.get(j).surface) ? l[i + 1][j + 1] + 1 : Math.max(l[i + 1][j], l[i][j + 1]);
		List<Run[]> pairs = new ArrayList<Run[]>();
		int i = 0, j = 0;
		while (i < n || j < m)
		{
			if (i < n && j < m && a.get(i).surface.equals(b.get(j).surface))
				pairs.add(new Run[] { a.get(i++), b.get(j++) });
			else if (j >= m || i < n && l[i + 1][j] >= l[i][j + 1])
			{
				double at = j < m ? b.get(j).from : b.get(m - 1).to;
				pairs.add(new Run[] { a.get(i), new Run(a.get(i).surface, at, at) });
				i++;
			}
			else
			{
				double at = i < n ? a.get(i).from : a.get(n - 1).to;
				pairs.add(new Run[] { new Run(b.get(j).surface, at, at), b.get(j) });
				j++;
			}
		}
		return pairs;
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
			if (s.strips != null)
				side.setStrips(s.strips);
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
					double[] was = { side.getBorderStartWidth(), side.getBorderStartHeight() };
					double[] before = { previous.borderEndWidth, previous.borderEndHeight };
					boolean[] drop = new boolean[2];
					boolean dropping = false;
					for (int i = 0; i < 2; i++)
					{
						drop[i] = !Double.isNaN(was[i]) && Math.abs(was[i] - before[i]) < CARRIES_ON;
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
		double[] x = { a.borderStartWidth, a.borderEndWidth, a.borderStartHeight, a.borderEndHeight, a.sideStartWidth, a.sideEndWidth };
		double[] y = { b.borderStartWidth, b.borderEndWidth, b.borderStartHeight, b.borderEndHeight, b.sideStartWidth, b.sideEndWidth };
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
