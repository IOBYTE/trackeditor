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
 * and end; the kerbs (raceway=kerb, barrier=kerb) beside the road's edge give the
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

	/** what the outline and the kerbs give the track */
	public static final class Plan
	{
		/** how far along the track each segment starts, and (last) the lap's length, m */
		public double[]			alongStart;
		/** the half widths at each segment's start from the outline, left and right (NaN where it gives none); the last is the lap's end */
		public double[][]		halves;
		/** how many segment ends the outline gives both widths, and how many it gives none for */
		public int				outlined, missed;
		/** how many half widths were too far from the track's to be its road's edge */
		public int				refused;
		/** the sides that get curbs */
		public final List<Curb>	curbs	= new ArrayList<Curb>();
		/** where kerbs start and end along the track, m: segments are split there */
		public final List<Double>	ends	= new ArrayList<Double>();
		/** whether there's an outline, and kerbs */
		public boolean			hasOutline, hasKerbs;
	}

	/**
	 * @param outline the outline's lines in the editor's frame (null or empty for none)
	 * @param kerbs the kerbs in the editor's frame (null or empty for none)
	 */
	public static Plan plan(TrackContext trackContext, List<double[][]> outline, List<Kerb> kerbs)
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
		plan.hasOutline = outline != null && !outline.isEmpty();
		plan.hasKerbs = kerbs != null && !kerbs.isEmpty();
		if (plan.hasOutline)
			widths(trackContext, segments, outline, plan);
		if (plan.hasKerbs)
			for (int hand = 0; hand < 2; hand++)
				curbs(segments, hand == 1, kerbs, plan);
		return plan;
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
			double cx = (l.x + r.x) / 2, cy = (l.y + r.y) / 2, nx = r.x - l.x, ny = r.y - l.y, lg = Math.hypot(nx, ny);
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

	/** The curbs on one hand's sides, and where the kerbs along them start and end. */
	private static void curbs(SegmentVector segments, boolean right, List<Kerb> kerbs, Plan plan)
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
					samples.add(new double[] { along + middle * f, width(ex, ey, ox / ol, oy / ol, kerbs) });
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
				plan.ends.add((samples.get(i)[0] + samples.get(i + 1)[0]) / 2);
		// each segment's side: a curb where most of it has a kerb, as wide as the kerbs nearest its ends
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
			double start = nearWidth(samples, kerb, first, 1), end = nearWidth(samples, kerb, last, -1);
			plan.curbs.add(new Curb(segments.get(s), right, start, end, with / (double) all));
		}
	}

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

	/** @return how wide a kerb is out from the road's edge at (ex, ey), the way out (ux, uy); 0 for none */
	private static double width(double ex, double ey, double ux, double uy, List<Kerb> kerbs)
	{
		double ox = ex - ux * INSIDE, oy = ey - uy * INSIDE, reach = INSIDE + KERB_REACH + MAX_KERB;
		double qx = ox + ux * reach, qy = oy + uy * reach;
		double x0 = Math.min(ox, qx), x1 = Math.max(ox, qx), y0 = Math.min(oy, qy), y1 = Math.max(oy, qy);
		double best = 0;
		for (Kerb kerb : kerbs)
		{
			if (kerb.maxX < x0 || kerb.minX > x1 || kerb.maxY < y0 || kerb.minY > y1)
				continue;
			double[][] q = kerb.points;
			if (!kerb.area)
			{
				for (int i = 0; i + 1 < q.length; i++)
				{
					double t = hit(ox, oy, ux, uy, q[i], q[i + 1]);
					if (!Double.isNaN(t) && t <= INSIDE + KERB_REACH)
						best = Math.max(best, Double.isNaN(kerb.width) ? KERB_LINE_WIDTH : kerb.width);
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
				else if (enter <= INSIDE + KERB_REACH && ts[i] > INSIDE + 0.1)
				{
					best = Math.max(best, Math.min(MAX_KERB, ts[i] - INSIDE));
					break;
				}
				inside = !inside;
			}
		}
		return best;
	}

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
			side.setBorderHeight(curb && was.borderHeight > 0 ? was.borderHeight : SegmentSide.DEFAULT_BORDER_CURB_HEIGHT);
			if (c.startWidth == c.endWidth)
			{
				side.setBorderStartWidth(Double.NaN);
				side.setBorderEndWidth(Double.NaN);
				side.setBorderWidth(c.startWidth);
			}
			else
			{
				side.setBorderWidth(Double.NaN);
				side.setBorderStartWidth(c.startWidth);
				side.setBorderEndWidth(c.endWidth);
			}
		}
		// the others' borders as they were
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

	private static boolean sameBorder(GameSides.State a, GameSides.State b)
	{
		return java.util.Objects.equals(a.borderStyle, b.borderStyle) && java.util.Objects.equals(a.borderSurface, b.borderSurface)
			&& Math.abs(a.borderStartWidth - b.borderStartWidth) < 1e-6 && Math.abs(a.borderEndWidth - b.borderEndWidth) < 1e-6
			&& Math.abs(a.borderStartHeight - b.borderStartHeight) < 1e-6 && Math.abs(a.borderEndHeight - b.borderEndHeight) < 1e-6;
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
