package utils.circuit;

import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import utils.SegmentVector;
import utils.check.TrackContext;

/**
 * CSR, experimental: the sides inside a hairpin, zipped. Where a hairpin's two
 * legs (one side of the track, going round its apex) come nearer each other
 * than their barriers are, each leg's sides end halfway between them, at the
 * seam. The lines square to the track at the segment ends would cross there, so
 * they are paired, a line on one leg with one on the other: both end where the
 * two meet, a corner they share. The pairs are nested from the hairpin's open
 * end in to its apex, so the sides neither overlap nor leave holes, and every
 * corner is shared. The lines of one arc all meet at its centre: at a round
 * apex the innermost ones share that corner (the nose). Where a segment end has
 * no partner, a line is put on the other leg through its corner (a cut: a new
 * segment end there); a step whose width, in between its segment's ends', would
 * leave a hole or touch another side is made a segment end as well. A segment
 * end at the hairpin's open end that crosses nothing keeps its own width.
 * <p>
 * Wherever the sides as planned would overlap (a hairpin, a tight corner whose
 * lines meet at its centre, anywhere two lines cross before their corners), the
 * stretch is clipped instead: each line out to its barrier, lines that cross
 * ending where they meet (those meeting as far out on each first, at the seam),
 * a line crossing another side's outer edge ending there, then each grown back
 * until it meets another side (no holes), every line a segment end.
 */
public final class Zipper
{
	private Zipper()
	{
	}

	/**
	 * how squarely another part of the inner edge must face a line's seam for it to
	 * be a hairpin's other leg (the cosine of the angle between the way its sides go
	 * out, square to the track there, and the way to the seam): a hairpin's legs face
	 * each other, some of the lines at its seam squarely, while a step in the edge (the
	 * track wider all at once, where a run-off starts, say) only has the inner edge
	 * near the lines before it, its sides going out alongside them, not toward them.
	 * A run of lines at the seam none of which it faces this squarely has no seam.
	 */
	private static final double	FACING		= 0.7;
	/** how far out a line is looked along for the seam or a barrier, m */
	private static final double	REACH		= 80;
	/** how far in from a barrier's middle its face is, m */
	private static final double	FACE		= 0.125;
	/** how much nearer than halfway the seam may be found, m */
	private static final double	TOL			= 0.02;
	/** the inner edge's samples, m apart */
	private static final double	SAMPLE		= 0.25;
	/** the inner edge's grid cells, m square */
	private static final double	CELL		= 10;
	/** how many lines may be between two runs at the seam for them to be one hairpin */
	private static final int	RUN_GAP		= 6;
	/** how many of the best zippers are kept at each stage */
	private static final int	K			= 12;
	/** what leaving a segment end unpaired costs, m */
	private static final double	FREE		= 5;
	/** what a line that isn't a segment end yet costs (a cut), m: the zipper keeps to the segment ends there are */
	private static final double	CUT			= 2;
	/** the fractions of a segment end's width out to where the line put through it on the other leg is */
	private static final double[]	FRACS		= { 1.0, 0.6 };
	/** corners nearer than this are one, and lines nearer than this touch, m */
	private static final double	SAME		= 1e-4;
	/** whether every step inside a zipper is made a segment end, not just those that would leave a hole or touch another side */
	private static final boolean	SPLIT_ALL_STEPS	= true;
	/** how many times steps are made segment ends and the zipper worked out again */
	private static final int	ROUNDS		= 8;

	private static final int[]	INNER_START	= { Segment.LEFT_SIDE_START_RIGHT, Segment.RIGHT_SIDE_START_LEFT };
	private static final int[]	INNER_END	= { Segment.LEFT_SIDE_END_RIGHT, Segment.RIGHT_SIDE_END_LEFT };

	/** a line square to the track, out from the side's inner edge */
	static final class ZLine
	{
		double		along;
		double[]	base, dir;
		/** how far out the nearest barrier is (NaN: none), the seam, and the inner edge's length to it */
		double		rail	= Double.NaN, seam, arc;
		/** a segment end whose line goes through an opening in the barrier near the track first (see opening) */
		boolean		opening;
		/** how far along the track the other leg is where the seam is (NaN: none) */
		double		aF		= Double.NaN;
		boolean		atSeam;
		/** whether it is a segment end (or must be one) */
		boolean		end;
		/** a line that isn't there yet: a cut, put there for the zipper */
		boolean		added;
		/** whether it is a segment end of a side that follows a barrier */
		boolean		onBarrier;
		/** whether it is a hairpin's mouth's line: its corner may be as far out as its barrier's middle */
		boolean		mouth;
		/** the segment it is in (its index), and how far along it, 0 to 1 */
		int			seg;
		double		frac;
		/** how wide the side is there as the plan has it (NaN: not worked out) */
		double		planned	= Double.NaN;

		ZLine copy()
		{
			ZLine l = new ZLine();
			l.along = along;
			l.base = base.clone();
			l.dir = dir.clone();
			l.rail = rail;
			l.seam = seam;
			l.arc = arc;
			l.aF = aF;
			l.atSeam = atSeam;
			l.end = end;
			l.opening = opening;
			l.added = added;
			l.onBarrier = onBarrier;
			l.mouth = mouth;
			l.seg = seg;
			l.frac = frac;
			l.planned = planned;
			return l;
		}
	}

	/** what the zippers need and give */
	public static final class Result
	{
		/** where segments must be split for the zippers, m along the track (none: the widths below are the zippers') */
		public final List<Double>			cuts		= new ArrayList<Double>();
		/** for each hand, the width at each segment end in a zipper that needs no cuts, by how far along the track it is */
		final List<Map<Double, Double>>		widths		= new ArrayList<Map<Double, Double>>();
		/** for each zipper: the hand, and how far along its first and last lines are, m */
		public final List<double[]>			regions		= new ArrayList<double[]>();
		/** whether zippers may need no cuts: those that would are left out */
		boolean								noCuts;
		/**
		 * for each hand, the width at the segment end just outside a zipper, for the
		 * side between it and the zipper only (outside), by how far along it is: used
		 * where the side beyond doesn't follow a barrier
		 */
		final List<Map<Double, Double>>		outer		= new ArrayList<Map<Double, Double>>();
		/**
		 * for each hand, at each line of a clipped stretch, whether its corner is on its
		 * barrier: a side with an end that isn't (it ends where it meets another, out
		 * from the barrier) has none, so no wall stands out in the infield
		 */
		final List<Map<Double, Boolean>>	walled		= new ArrayList<Map<Double, Boolean>>();
		/**
		 * for each hand, the segment ends whose line across goes through an opening in
		 * the barrier near the track (a gap between two barriers' ends: an access gap),
		 * by how far along they are: the barrier steps there
		 */
		final List<java.util.Set<Long>>		openings	= new ArrayList<java.util.Set<Long>>();
		/** each zipper's mouth: the hand, and how far along its two lines are, m */
		final List<double[]>				mouths		= new ArrayList<double[]>();
		/**
		 * for each hand, the lines of a clipped stretch with no barrier that were grown
		 * out to the seam (target), by how far along they are (to a mm): a side with no
		 * barrier between two of them gets their widths, filling the infield (no hole)
		 */
		final List<java.util.Set<Long>>		grown		= new ArrayList<java.util.Set<Long>>();
		/** how many zippers need no cuts: their widths are here */
		public int							ready;
		/** the hairpins no zipper was found for: the hand, and how far along, m */
		public final List<double[]>			failed		= new ArrayList<double[]>();

		Result()
		{
			widths.add(new HashMap<Double, Double>());
			widths.add(new HashMap<Double, Double>());
			outer.add(new HashMap<Double, Double>());
			outer.add(new HashMap<Double, Double>());
			walled.add(new HashMap<Double, Boolean>());
			walled.add(new HashMap<Double, Boolean>());
			openings.add(new java.util.HashSet<Long>());
			openings.add(new java.util.HashSet<Long>());
			grown.add(new java.util.HashSet<Long>());
			grown.add(new java.util.HashSet<Long>());
		}
	}

	/**
	 * @return the zippers of the track as it is: the cuts they need, or, when they
	 *         need none, the widths of their sides
	 */
	public static Result zip(TrackContext trackContext, BarrierSides.Plan plan, List<BarrierSides.Line> barriers)
	{
		return zip(trackContext, plan, barriers, null);
	}

	/**
	 * @param previous the zippers worked out the time before, the segments split for
	 *            them since: their mouths' lines are kept, where they are now
	 */
	public static Result zip(TrackContext trackContext, BarrierSides.Plan plan, List<BarrierSides.Line> barriers, Result previous)
	{
		return zip(trackContext, plan, barriers, previous, false);
	}

	/**
	 * @param noCuts the last time: zippers only of the segment ends there are, with
	 *            no steps in them that would need splitting (the others not zipped)
	 */
	public static Result zip(TrackContext trackContext, BarrierSides.Plan plan, List<BarrierSides.Line> barriers, Result previous, boolean noCuts)
	{
		// a side grown out to a barrier stops at a gap between two barriers' ends, not
		// at a barrier behind it
		if (barriers != null)
			barriers = BarrierSides.withEndGaps(barriers);
		Result result = new Result();
		result.noCuts = noCuts;
		SegmentVector segments = trackContext.getTrackData().getSegments();
		double[] alongStart = plan.alongStart;
		// the segment ends of the sides that follow a barrier, for the mouths
		List<java.util.Set<Long>> onBarrier = new ArrayList<java.util.Set<Long>>();
		onBarrier.add(new java.util.HashSet<Long>());
		onBarrier.add(new java.util.HashSet<Long>());
		Map<Segment, Integer> index = new IdentityHashMap<Segment, Integer>();
		for (int s = 0; s < segments.size(); s++)
			index.put(segments.get(s), s);
		for (BarrierSides.Change c : plan.changes)
		{
			Integer s = index.get(c.segment);
			if (s == null || c.gap || c.found <= 0)
				continue;
			onBarrier.get(c.right ? 1 : 0).add(Math.round(alongStart[s] * 1000));
			onBarrier.get(c.right ? 1 : 0).add(Math.round(alongStart[s + 1] * 1000));
		}
		for (int hand = 0; hand < 2; hand++)
		{
			List<ZLine> all = lines(segments, alongStart, hand);
			if (all.size() < 3)
				continue;
			for (ZLine l : all)
			{
				double rail = crossing(l, barriers);
				l.rail = Double.isNaN(rail) || rail > REACH ? Double.NaN : rail;
				l.opening = l.end && opening(l, barriers);
				l.onBarrier = l.end && onBarrier.get(hand).contains(Math.round(l.along * 1000));
			}
			planned(trackContext, segments, plan, all, hand);
			Edge edge = new Edge(all);
			double[] facing = new double[all.size()];
			for (int k = 0; k < all.size(); k++)
			{
				ZLine l = all.get(k);
				double lim = limit(l);
				double[] s = seam(edge, l, lim);
				l.seam = s[0];
				l.aF = s[1];
				l.atSeam = l.seam < lim - 1e-6;
				facing[k] = s[2];
			}
			// a run of lines at the seam that no other part of the inner edge faces
			// squarely: a step in the edge, not a hairpin (see FACING)
			for (int i = 0; i < all.size(); i++)
			{
				if (!all.get(i).atSeam)
					continue;
				int j = i;
				double most = facing[i];
				while (j + 1 < all.size() && all.get(j + 1).atSeam)
					most = Math.max(most, facing[++j]);
				if (!(most >= FACING))
					for (int k = i; k <= j; k++)
					{
						ZLine l = all.get(k);
						l.seam = limit(l);
						l.aF = Double.NaN;
						l.atSeam = false;
					}
				i = j;
			}
			// wherever the sides as the plan has them would overlap: clipped (a hairpin's
			// zipper below only where they wouldn't)
			List<int[]> crossed = crossings(all);
			for (int[] r : crossed)
				clipRun(all, r[0], r[1], hand, result, barriers);
			for (int[] run : runs(all))
			{
				int i = run[0], j = run[1];
				boolean clipped = false;
				for (int[] r : crossed)
					clipped |= i <= r[1] && r[0] <= j;
				if (clipped)
					continue;
				if (j - i < 4)
					continue;
				int own = 0;
				for (int k = i; k <= j; k++)
				{
					ZLine l = all.get(k);
					if (!Double.isNaN(l.aF) && all.get(i).along - 1 <= l.aF && l.aF <= all.get(j).along + 1)
						own++;
				}
				// another part of the track (not a hairpin's other leg): its sides meet halfway as they are
				if (own * 2 < j - i + 1)
					continue;
				zipRun(trackContext, segments, alongStart, all, i, j, hand, result, previous);
			}
		}
		Collections.sort(result.cuts);
		return result;
	}

	/**
	 * Gives the zippers' sides their widths: each side in a zipper is linear, from
	 * its segment start's width to its end's, with no step.
	 *
	 * @return how many sides got a zipper's widths
	 */
	public static int apply(TrackContext trackContext, BarrierSides.Plan plan, Result result)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		Map<Segment, BarrierSides.Change>[] changes = changes(plan);
		int count = 0;
		for (int hand = 0; hand < 2; hand++)
		{
			Map<Double, Double> widths = result.widths.get(hand), outer = result.outer.get(hand);
			if (widths.isEmpty())
				continue;
			for (int s = 0; s < segments.size(); s++)
			{
				Double start = width(widths, plan.alongStart[s]), end = width(widths, plan.alongStart[s + 1]);
				if (start == null && end == null)
					continue;
				boolean inside = start != null && end != null;
				Segment segment = segments.get(s);
				BarrierSides.Change c = changes[hand].get(segment);
				// the side just outside a zipper, or one in it with no barrier beside it, when
				// it doesn't follow a barrier itself: as wide as it would be, or narrower
				// where the zipper is:
				// it steps on the line where the side beyond follows a barrier. Carried out
				// to that side's width, its edge would cut across the gap from one end to
				// the other.
				// two sides that follow barriers, stepping on a line through an opening between
				// them near the track (an access gap): each its own width there, the step kept,
				// not the zipper's corner shared
				BarrierSides.Change next = s + 1 < segments.size() ? changes[hand].get(segments.get(s + 1)) : null;
				BarrierSides.Change previous = s > 0 ? changes[hand].get(segments.get(s - 1)) : null;
				java.util.Set<Long> openings = result.openings.get(hand);
				boolean keepStart = inside && follows(c) && follows(previous) && c.step && openings.contains(Math.round(plan.alongStart[s] * 1000));
				boolean keepEnd = inside && follows(c) && follows(next) && next.step && openings.contains(Math.round(plan.alongStart[s + 1] * 1000));
				if (keepStart)
					start = c.startWidth;
				if (keepEnd)
					end = c.endWidth;
				// (a side with no barrier with an end whose line was grown out to the seam: the
				// zipper's widths, so the infield is filled; its other end's at most its barrier)
				java.util.Set<Long> grown = result.grown.get(hand);
				boolean filled = inside && (grown.contains(Math.round(plan.alongStart[s] * 1000)) || grown.contains(Math.round(plan.alongStart[s + 1] * 1000)));
				if ((!inside || c != null && c.gap) && !follows(c) && !filled)
				{
					GameSides.State own = GameSides.of(segment, hand == 1, trackContext);
					double ownStart = c != null ? c.startWidth : own.sideStartWidth, ownEnd = c != null ? c.endWidth : own.sideEndWidth;
					start = start == null ? Double.valueOf(ownStart) : Double.valueOf(Math.min(start, ownStart));
					end = end == null ? Double.valueOf(ownEnd) : Double.valueOf(Math.min(end, ownEnd));
				}
				if (c == null)
				{
					// a side matched to nothing: its widths as they are, but the zipper's
					GameSides.State state = GameSides.of(segment, hand == 1, trackContext);
					c = new BarrierSides.Change(segment, hand == 1);
					c.startWidth = state.sideStartWidth;
					c.endWidth = state.sideEndWidth;
					c.style = state.barrierStyle;
					c.found = 0;
					plan.changes.add(c);
					changes[hand].put(segment, c);
				}
				c.exact = true;
				// its widths paired with the other leg's: straight between them
				c.spline = false;
				c.startTangent = c.endTangent = Double.NaN;
				if (start != null)
					c.startWidth = start;
				if (end != null)
					c.endWidth = end;
				if (inside)
				{
					// inside the zipper: no step at its ends, but those kept
					c.step = keepStart;
					if (!keepStart)
						c.startLine = null;
					if (!keepEnd)
						c.endLine = null;
					// clipped short of its barrier at an end: no wall out in the infield
					Map<Double, Boolean> walled = result.walled.get(hand);
					Boolean a = keepStart ? Boolean.TRUE : flag(walled, plan.alongStart[s]);
					Boolean b = keepEnd ? Boolean.TRUE : flag(walled, plan.alongStart[s + 1]);
					String none = BarrierSides.noBarrierStyle(trackContext);
					if (none != null && (Boolean.FALSE.equals(a) || Boolean.FALSE.equals(b)))
						c.style = none;
				}
				count++;
			}
		}
		return count;
	}

	/** @return how far the point is from the nearest of the barriers' lines, m */
	private static double nearest(double[] p, List<BarrierSides.Line> barriers)
	{
		double best = Double.POSITIVE_INFINITY;
		if (barriers != null)
			for (BarrierSides.Line line : barriers)
				// a gap between two barriers' ends is an opening: a side ending there has none
				if (!BarrierSides.GAP_KIND.equals(line.kind))
				for (int i = 0; i + 1 < line.points.length; i++)
				{
					double[] a = line.points[i], b = line.points[i + 1];
					double ex = b[0] - a[0], ey = b[1] - a[1], l = ex * ex + ey * ey;
					double t = l < 1e-12 ? 0 : Math.max(0, Math.min(1, ((p[0] - a[0]) * ex + (p[1] - a[1]) * ey) / l));
					best = Math.min(best, Math.hypot(a[0] + ex * t - p[0], a[1] + ey * t - p[1]));
				}
		return best;
	}

	/** @return the flag at the segment end that far along (within a centimetre), null for none */
	private static Boolean flag(Map<Double, Boolean> flags, double along)
	{
		for (Map.Entry<Double, Boolean> e : flags.entrySet())
			if (Math.abs(e.getKey() - along) < 0.01)
				return e.getValue();
		return null;
	}

	/** @return whether the side follows a barrier */
	private static boolean follows(BarrierSides.Change c)
	{
		return c != null && !c.gap && c.found > 0;
	}

	@SuppressWarnings("unchecked")
	private static Map<Segment, BarrierSides.Change>[] changes(BarrierSides.Plan plan)
	{
		Map<Segment, BarrierSides.Change>[] maps = new Map[] { new IdentityHashMap<Segment, BarrierSides.Change>(),
			new IdentityHashMap<Segment, BarrierSides.Change>() };
		for (BarrierSides.Change c : plan.changes)
			maps[c.right ? 1 : 0].put(c.segment, c);
		return maps;
	}

	/** @return the zipper's width at that segment end, within a centimetre; null for none */
	private static Double width(Map<Double, Double> widths, double along)
	{
		for (Map.Entry<Double, Double> e : widths.entrySet())
			if (Math.abs(e.getKey() - along) < 0.01)
				return e.getValue();
		return null;
	}

	// ------------------------------------------------------------------ the lines

	/** @return the lines at each step's start along the hand's side, the lap round, and the lap's end */
	static List<ZLine> lines(SegmentVector segments, double[] alongStart, int hand)
	{
		List<ZLine> all = new ArrayList<ZLine>();
		for (int s = 0; s < segments.size(); s++)
		{
			Segment segment = segments.get(s);
			Point3D[] p = segment.getPoints();
			if (p == null || segment.nbSteps <= 0 || p.length % segment.nbSteps != 0)
				continue;
			int n = segment.nbSteps, stride = p.length / n;
			if (stride < Segment.RIGHT_SIDE_START_LEFT + 1)
				continue;
			double along = alongStart[s];
			double length = alongStart[s + 1] - alongStart[s];
			for (int k = 0; k < n; k++)
			{
				ZLine line = line(p, k * stride, hand, false, along);
				line.end = k == 0;
				line.seg = s;
				line.frac = length > 0 ? (along - alongStart[s]) / length : 0;
				all.add(line);
				along += stepLength(p, k * stride);
			}
			if (s == segments.size() - 1)
			{
				ZLine line = line(p, (n - 1) * stride, hand, true, alongStart[s + 1]);
				line.end = true;
				line.seg = s;
				line.frac = 1;
				all.add(line);
			}
		}
		double arc = 0;
		for (int i = 0; i < all.size(); i++)
		{
			if (i > 0)
				arc += dist(all.get(i - 1).base, all.get(i).base);
			all.get(i).arc = arc;
		}
		return all;
	}

	private static ZLine line(Point3D[] p, int o, int hand, boolean end, double along)
	{
		ZLine line = new ZLine();
		line.along = along;
		line.base = xy(p[o + (end ? INNER_END[hand] : INNER_START[hand])]);
		double[] left = xy(p[o + (end ? Segment.TRACK_END_LEFT : Segment.TRACK_START_LEFT)]);
		double[] right = xy(p[o + (end ? Segment.TRACK_END_RIGHT : Segment.TRACK_START_RIGHT)]);
		double dx = left[0] - right[0], dy = left[1] - right[1], lg = Math.max(1e-9, Math.hypot(dx, dy));
		double sign = hand == 1 ? -1 : 1;
		line.dir = new double[] { sign * dx / lg, sign * dy / lg };
		return line;
	}

	private static double stepLength(Point3D[] p, int o)
	{
		double sx = (p[o + Segment.TRACK_START_LEFT].x + p[o + Segment.TRACK_START_RIGHT].x) / 2;
		double sy = (p[o + Segment.TRACK_START_LEFT].y + p[o + Segment.TRACK_START_RIGHT].y) / 2;
		double ex = (p[o + Segment.TRACK_END_LEFT].x + p[o + Segment.TRACK_END_RIGHT].x) / 2;
		double ey = (p[o + Segment.TRACK_END_LEFT].y + p[o + Segment.TRACK_END_RIGHT].y) / 2;
		return Math.hypot(ex - sx, ey - sy);
	}

	private static double[] xy(Point3D p)
	{
		return new double[] { p.x, p.y };
	}

	private static double dist(double[] a, double[] b)
	{
		return Math.hypot(a[0] - b[0], a[1] - b[1]);
	}

	/** @return how far out along the line the nearest barrier is; NaN for none */
	private static double crossing(ZLine line, List<BarrierSides.Line> barriers)
	{
		double best = Double.NaN;
		for (BarrierSides.Line b : barriers)
			for (int i = 0; i + 1 < b.points.length; i++)
			{
				double[] a = b.points[i], c = b.points[i + 1];
				double ex = c[0] - a[0], ey = c[1] - a[1];
				double den = line.dir[0] * ey - line.dir[1] * ex;
				if (Math.abs(den) < 1e-12)
					continue;
				double wx = a[0] - line.base[0], wy = a[1] - line.base[1];
				double t = (wx * ey - wy * ex) / den, u = (wx * line.dir[1] - wy * line.dir[0]) / den;
				if (u < -1e-9 || u > 1 + 1e-9 || t <= 0)
					continue;
				if (Double.isNaN(best) || t < best)
					best = t;
			}
		return best;
	}

	/** @return whether the line goes through a gap between two barriers' ends near the track first (an access gap) */
	private static boolean opening(ZLine line, List<BarrierSides.Line> barriers)
	{
		double best = Double.POSITIVE_INFINITY;
		boolean gap = false;
		for (BarrierSides.Line b : barriers)
			for (int i = 0; i + 1 < b.points.length; i++)
			{
				double[] a = b.points[i], c = b.points[i + 1];
				double ex = c[0] - a[0], ey = c[1] - a[1];
				double den = line.dir[0] * ey - line.dir[1] * ex;
				if (Math.abs(den) < 1e-12)
					continue;
				double wx = a[0] - line.base[0], wy = a[1] - line.base[1];
				double t = (wx * ey - wy * ex) / den, u = (wx * line.dir[1] - wy * line.dir[0]) / den;
				if (u < -1e-9 || u > 1 + 1e-9 || t <= 0 || t >= best)
					continue;
				best = t;
				gap = BarrierSides.GAP_KIND.equals(b.kind) && t < BarrierSides.BRIDGE_FROM;
			}
		return gap;
	}

	/** @return how far out a line may end: at its barrier's face, else REACH */
	private static double limit(ZLine l)
	{
		if (l.mouth)
			return Math.max(l.seam, reach(l));
		return Double.isNaN(l.rail) || l.rail > REACH ? REACH : Math.max(0, l.rail - FACE);
	}

	/**
	 * the side's inner edge, sampled SAMPLE apart: x, y, how far along the track, how
	 * far along the edge, and the way its sides go out there (square to the track)
	 */
	private static final class Edge
	{
		final Map<Long, List<double[]>>	cells	= new HashMap<Long, List<double[]>>();

		Edge(List<ZLine> all)
		{
			for (int i = 0; i + 1 < all.size(); i++)
			{
				ZLine a = all.get(i), b = all.get(i + 1);
				double lg = dist(a.base, b.base);
				int n = Math.max(1, (int) Math.ceil(lg / SAMPLE));
				for (int k = 0; k < n; k++)
				{
					double f = (double) k / n;
					double dx = a.dir[0] + (b.dir[0] - a.dir[0]) * f, dy = a.dir[1] + (b.dir[1] - a.dir[1]) * f, dl = Math.max(1e-9, Math.hypot(dx, dy));
					double[] e = { a.base[0] + (b.base[0] - a.base[0]) * f, a.base[1] + (b.base[1] - a.base[1]) * f, a.along + (b.along - a.along) * f,
						a.arc + lg * f, dx / dl, dy / dl };
					long key = key((int) Math.floor(e[0] / CELL), (int) Math.floor(e[1] / CELL));
					List<double[]> list = cells.get(key);
					if (list == null)
						cells.put(key, list = new ArrayList<double[]>());
					list.add(e);
				}
			}
		}

		static long key(int i, int j)
		{
			return ((long) i << 32) ^ (j & 0xffffffffL);
		}

		/**
		 * @return the nearest point within limit, leaving out the edge within reach of
		 *         own along it: distance, how far along the track, and how squarely its
		 *         sides go out toward the point (see FACING); null for none
		 */
		double[] nearest(double x, double y, double own, double reach, double limit)
		{
			int i0 = (int) Math.floor((x - limit) / CELL), i1 = (int) Math.floor((x + limit) / CELL);
			int j0 = (int) Math.floor((y - limit) / CELL), j1 = (int) Math.floor((y + limit) / CELL);
			double[] best = null;
			for (int i = i0; i <= i1; i++)
				for (int j = j0; j <= j1; j++)
				{
					List<double[]> list = cells.get(key(i, j));
					if (list == null)
						continue;
					for (double[] e : list)
					{
						if (Math.abs(e[3] - own) <= reach)
							continue;
						double d = Math.hypot(e[0] - x, e[1] - y);
						if (d <= limit && (best == null || d < best[0]))
							best = new double[] { d, e[2], d > 1e-9 ? ((x - e[0]) * e[4] + (y - e[1]) * e[5]) / d : 1 };
					}
				}
			return best;
		}
	}

	/**
	 * @return how far out along the line the seam is (halfway to another part of the
	 *         inner edge), at most lim, how far along that part is (NaN: none), and how
	 *         squarely that part faces it (see FACING)
	 */
	private static double[] seam(Edge edge, ZLine l, double lim)
	{
		double s = 0.05, step = 0.2;
		while (s < lim)
		{
			if (gap(edge, l, s)[0] < -TOL)
			{
				double lo = s - step, hi = s;
				for (int k = 0; k < 50; k++)
				{
					double m = (lo + hi) / 2;
					if (gap(edge, l, m)[0] < -TOL)
						hi = m;
					else
						lo = m;
				}
				double[] at = gap(edge, l, hi);
				return new double[] { lo, at[1], at[2] };
			}
			s += step;
		}
		return new double[] { lim, Double.NaN, Double.NaN };
	}

	private static double[] gap(Edge edge, ZLine l, double s)
	{
		double[] nb = edge.nearest(l.base[0] + l.dir[0] * s, l.base[1] + l.dir[1] * s, l.arc, Math.max(2 * s, 0.5), s + 1);
		return nb == null ? new double[] { 1, Double.NaN, Double.NaN } : new double[] { nb[0] - s, nb[1], nb[2] };
	}

	/** @return the runs of lines at the seam, from first to last, those a few lines apart as one */
	private static List<int[]> runs(List<ZLine> all)
	{
		List<int[]> runs = new ArrayList<int[]>();
		for (int i = 0; i < all.size(); i++)
		{
			if (!all.get(i).atSeam)
				continue;
			int j = i;
			while (j + 1 < all.size() && all.get(j + 1).atSeam)
				j++;
			int[] last = runs.isEmpty() ? null : runs.get(runs.size() - 1);
			if (last != null && i - last[1] <= RUN_GAP && j - i >= 3 && last[1] - last[0] >= 3)
				last[1] = j;
			else
				runs.add(new int[] { i, j });
			i = j;
		}
		return runs;
	}

	// ------------------------------------------------------------------ clipping

	/** how much nearer than its corner a line must be crossed for its side to overlap another, m */
	private static final double	CROSS		= 0.05;

	/**
	 * @return the stretches of lines (first and last index) whose sides, as the
	 *         plan has them, would overlap: where two lines cross before their
	 *         corners. Only
	 *         lines not much further apart along the inner edge than half round a
	 *         circle out to where they cross: further apart, another part of the track
	 */
	private static List<int[]> crossings(List<ZLine> all)
	{
		int n = all.size();
		double[][][] seg = new double[n][][];
		Map<Long, List<Integer>> cells = new HashMap<Long, List<Integer>>();
		for (int k = 0; k < n; k++)
		{
			ZLine l = all.get(k);
			if (!(l.planned > CROSS))
				continue;
			seg[k] = new double[][] { l.base, corner(l, l.planned) };
			int i0 = (int) Math.floor(Math.min(seg[k][0][0], seg[k][1][0]) / CELL), i1 = (int) Math.floor(Math.max(seg[k][0][0], seg[k][1][0]) / CELL);
			int j0 = (int) Math.floor(Math.min(seg[k][0][1], seg[k][1][1]) / CELL), j1 = (int) Math.floor(Math.max(seg[k][0][1], seg[k][1][1]) / CELL);
			for (int i = i0; i <= i1; i++)
				for (int j = j0; j <= j1; j++)
				{
					long key = Edge.key(i, j);
					List<Integer> list = cells.get(key);
					if (list == null)
						cells.put(key, list = new ArrayList<Integer>());
					list.add(k);
				}
		}
		List<int[]> found = new ArrayList<int[]>();
		java.util.Set<Long> seen = new java.util.HashSet<Long>();
		for (List<Integer> list : cells.values())
			for (int p = 0; p < list.size(); p++)
				for (int q = p + 1; q < list.size(); q++)
				{
					int k = Math.min(list.get(p), list.get(q)), m = Math.max(list.get(p), list.get(q));
					if (m == k || !seen.add(((long) k << 32) | m))
						continue;
					ZLine a = all.get(k), b = all.get(m);
					double[] x = meet(a, b);
					if (x == null || x[2] >= a.planned - CROSS || x[3] >= b.planned - CROSS)
						continue;
					// another part of the track, further along it than round a bend: not
					// zipped. Round a bend: as far round as half a circle out to where they meet
					// and a track's width more (BarrierSides carries sides out that far)
					if (Math.abs(b.arc - a.arc) > Math.PI * (x[2] + x[3] + BarrierSides.BEND_WIDTH) + 1)
						continue;
					found.add(new int[] { k, m });
				}
		Collections.sort(found, new Comparator<int[]>()
		{
			@Override
			public int compare(int[] a, int[] b)
			{
				return Integer.compare(a[0], b[0]);
			}
		});
		List<int[]> out = new ArrayList<int[]>();
		for (int[] f : found)
		{
			int[] last = out.isEmpty() ? null : out.get(out.size() - 1);
			if (last != null && f[0] <= last[1] + 1)
				last[1] = Math.max(last[1], f[1]);
			else
				out.add(f.clone());
		}
		return out;
	}

	/**
	 * Clips the sides of a stretch whose sides would overlap: each line out to its
	 * barrier, then, nearest first, where two lines cross both end there (a corner
	 * they share), and where a line crosses the outer edge of the side between two
	 * others it ends there, until none cross. Every line of the stretch is a
	 * segment end then (cuts for the steps), so the sides neither overlap nor leave
	 * holes.
	 */
	private static void clipRun(List<ZLine> all, int i, int j, int hand, Result result, List<BarrierSides.Line> barriers)
	{
		List<ZLine> run = new ArrayList<ZLine>(all.subList(i, j + 1));
		int n = run.size();
		// how far out each line goes: target, but a line with no barrier and no seam of its
		// own between lines at the seam (at an apex, pointing at the curve's centre: the
		// other leg isn't straight out) as far as it goes before it meets another side
		double[] targets = new double[n];
		for (int k = 0; k < n; k++)
		{
			targets[k] = target(run.get(k));
			ZLine l = run.get(k);
			if (Double.isNaN(l.rail) && !l.atSeam && seamWithin(run, k, -1) && seamWithin(run, k, 1))
				targets[k] = REACH;
		}
		double[] w = new double[n];
		for (int k = 0; k < n; k++)
			w[k] = Math.min(targets[k], target(run.get(k)));
		for (int grow = 0; grow < GROW_ROUNDS; grow++)
		{
			cap(run, w);
			// each line out again as far as it goes before it meets another side (no hole
			// left where it stopped short at a crossing), at most its own width
			boolean grew = false;
			for (int m = 0; m < n; m++)
			{
				double target = targets[m];
				if (target <= w[m] + GROWN)
					continue;
				double t = Math.min(target, hit(run, w, m, target));
				if (t > w[m] + GROWN)
				{
					w[m] = t;
					grew = true;
				}
			}
			if (!grew)
				break;
		}
		cap(run, w);
		boolean[] closed = closeMouths(run, w);
		boolean cut = false;
		for (ZLine l : run)
			if (!l.end)
			{
				result.cuts.add(l.along);
				cut = true;
			}
		result.regions.add(new double[] { hand, run.get(0).along, run.get(n - 1).along });
		if (cut)
		{
			if (result.noCuts)
				result.failed.add(new double[] { hand, run.get(0).along, run.get(n - 1).along });
			return;
		}
		result.ready++;
		for (int k = 0; k < n; k++)
		{
			result.widths.get(hand).put(run.get(k).along, w[k]);
			ZLine l = run.get(k);
			// out to the opening: nothing else stopped it there, the step can be kept
			if (l.opening && w[k] >= limit(l) - OPEN_NEAR)
				result.openings.get(hand).add(Math.round(l.along * 1000));
			// straight across to the nearest barrier: a line running along the barrier is far
			// from where it meets it, but its corner can be beside it
			result.walled.get(hand).put(l.along, !Double.isNaN(l.rail) && nearest(corner(l, w[k]), barriers) <= ON_BARRIER);
			if (Double.isNaN(l.rail) && (l.atSeam || targets[k] == REACH) && w[k] > (Double.isNaN(l.planned) ? 0 : l.planned) + GROWN
				// (a mouth's line too: past its barrier to the corner it shares)
				|| closed[k])
				result.grown.get(hand).add(Math.round(l.along * 1000));
		}
		outside(all, new Object[] { run.get(0), w[0] }, false, result.outer.get(hand));
		outside(all, new Object[] { run.get(n - 1), w[n - 1] }, true, result.outer.get(hand));
	}

	/** how near a clipped line's corner has to be to the opening it goes through to have stopped there, m */
	private static final double	OPEN_NEAR	= 0.05;
	/** how far from a barrier a clipped line's corner may be for its side to keep its barrier, m */
	private static final double	ON_BARRIER	= 1.5;
	/** what a line crossing a side's outer edge costs over two lines crossing: those come first */
	private static final double	EDGE_LAST	= 1e6;
	/** @return how far out a clipped line may go: out to its barrier's face, else as the plan has it */
	/** @return whether a line at the seam with no barrier is a few lines (RUN_GAP) before or after the kth, that way (-1 or 1) */
	private static boolean seamWithin(List<ZLine> run, int k, int way)
	{
		for (int d = 1; d <= RUN_GAP; d++)
		{
			int m = k + way * d;
			if (m < 0 || m >= run.size())
				return false;
			if (run.get(m).atSeam && Double.isNaN(run.get(m).rail))
				return true;
		}
		return false;
	}

	private static double target(ZLine l)
	{
		if (!Double.isNaN(l.rail))
			return limit(l);
		double planned = Double.isNaN(l.planned) ? 0 : Math.max(0, l.planned);
		// no barrier out to the seam with another part of the track (an infield the track
		// goes round): out to the seam, where it meets that part's side, so no hole is left
		// between them; else as planned
		return l.atSeam ? Math.max(planned, l.seam) : planned;
	}

	/** how many times the lines are grown back and clipped again */
	private static final int	GROW_ROUNDS	= 12;
	/** how much a line must grow for it to count, m */
	private static final double	GROWN		= 0.01;

	/**
	 * @return how far out along line m it first meets another line out to its width,
	 *         the outer edge of a side not its own, or the inner edge between two
	 *         other lines; infinity for none
	 */
	private static double hit(List<ZLine> run, double[] w, int m, double reach)
	{
		ZLine l = run.get(m);
		double[] far = corner(l, reach);
		double best = Double.POSITIVE_INFINITY;
		for (int k = 0; k < run.size(); k++)
		{
			if (k == m)
				continue;
			ZLine o = run.get(k);
			best = Math.min(best, rayHit(l, far, o.base, corner(o, w[k])));
			if (k + 1 < run.size() && k != m - 1 && k + 1 != m && k != m)
			{
				best = Math.min(best, rayHit(l, far, corner(o, w[k]), corner(run.get(k + 1), w[k + 1])));
				// the other leg's inner edge (its border's outer edge): a line grown across
				// the nose of a hairpin would go on over that leg's border and road
				best = Math.min(best, rayHit(l, far, o.base, run.get(k + 1).base));
			}
		}
		return best;
	}

	/** @return how far out along the line, up to far, it meets the line from p to q (ends included); infinity for not */
	private static double rayHit(ZLine l, double[] far, double[] p, double[] q)
	{
		double ex = q[0] - p[0], ey = q[1] - p[1];
		double den = l.dir[0] * ey - l.dir[1] * ex;
		if (Math.abs(den) < 1e-12)
			return Double.POSITIVE_INFINITY;
		double wx = p[0] - l.base[0], wy = p[1] - l.base[1];
		double t = (wx * ey - wy * ex) / den, u = (wx * l.dir[1] - wy * l.dir[0]) / den;
		double reach = Math.hypot(far[0] - l.base[0], far[1] - l.base[1]);
		return u < -1e-9 || u > 1 + 1e-9 || t <= CROSS || t > reach ? Double.POSITIVE_INFINITY : t;
	}

	/**
	 * Clips the lines: where two cross both end there, those meeting as far out on
	 * each first (at the seam), then where one crosses another side's outer edge, or
	 * the inner edge between two other lines, it ends there.
	 */
	private static void cap(List<ZLine> run, double[] w)
	{
		int n = run.size();
		for (int round = 0; round < 4 * n * n; round++)
		{
			double cost = Double.POSITIVE_INFINITY;
			int ca = -1, cb = -1;
			double wa = 0, wb = 0;
			for (int a = 0; a < n; a++)
				for (int b = a + 1; b < n; b++)
				{
					double[] x = meet(run.get(a), run.get(b));
					if (x == null || x[2] >= w[a] - CROSS || x[3] >= w[b] - CROSS)
						continue;
					// the pairs meeting at the seam (as far out on each) first: nested from there
					double c = Math.abs(x[2] - x[3]);
					if (c < cost)
					{
						cost = c;
						ca = a;
						cb = b;
						wa = x[2];
						wb = x[3];
					}
				}
			// a line through the outer edge of the side between two others, or through
			// their inner edge (the other leg's border's outer edge: a line out across a
			// hairpin's nose as planned, over that leg's border and road)
			for (int e = 0; e + 1 < n; e++)
				for (int inner = 0; inner < 2; inner++)
				{
					double[] p = inner == 1 ? run.get(e).base : corner(run.get(e), w[e]), q = inner == 1 ? run.get(e + 1).base : corner(run.get(e + 1), w[e + 1]);
					for (int m = 0; m < n; m++)
					{
						if (m == e || m == e + 1)
							continue;
						ZLine l = run.get(m);
						double[] r = corner(l, w[m]);
						if (!cross(l.base, r, p, q))
							continue;
						double t = along(l, p, q);
						// (only once no two lines cross)
						if (t > CROSS && t < w[m] - CROSS && EDGE_LAST + t < cost)
						{
							cost = EDGE_LAST + t;
							ca = m;
							cb = -1;
							wa = t;
						}
					}
				}
			if (ca < 0)
				break;
			w[ca] = wa;
			if (cb >= 0)
				w[cb] = wb;
		}
	}

	/**
	 * Closes a clipped stretch's mouth: two lines out to their barriers, one on each
	 * leg, whose neighbours inside the stretch share a corner, but that meet a little
	 * past their barriers (the seam reaching the barrier at its tip, a corner of it):
	 * both end where they meet (just short of it), so the two sides between them and
	 * their neighbours leave no notch between them and the barrier.
	 *
	 * @return which lines were
	 */
	private static boolean[] closeMouths(List<ZLine> run, double[] w)
	{
		int n = run.size();
		boolean[] closed = new boolean[n];
		for (int a = 0; a + 2 < n; a++)
			for (int b = n - 1; b > a + 1; b--)
			{
				ZLine la = run.get(a), lb = run.get(b);
				if (Double.isNaN(la.rail) || Double.isNaN(lb.rail) || w[a] < limit(la) - CROSS || w[b] < limit(lb) - CROSS)
					continue;
				if (dist(corner(run.get(a + 1), w[a + 1]), corner(run.get(b - 1), w[b - 1])) > SHARED)
					continue;
				double[] x = meet(la, lb);
				if (x == null || x[2] <= w[a] + GROWN || x[3] <= w[b] + GROWN || x[2] > w[a] + MOUTH_PAST || x[3] > w[b] + MOUTH_PAST)
					continue;
				// (MOUTH_SHORT short of it: two barriers' sides with one corner, worked
				// out from two lines, are a hair apart in floats, and their edges cross
				// there, which trackgen's terrain can't be built round)
				w[a] = x[2] - MOUTH_SHORT;
				w[b] = x[3] - MOUTH_SHORT;
				closed[a] = closed[b] = true;
			}
		return closed;
	}

	/** how far short of where they meet a mouth's lines end, m */
	private static final double	MOUTH_SHORT	= 0.05;
	/** how far a clipped stretch's mouth lines may go past their barriers to meet, m */
	private static final double	MOUTH_PAST	= 1;
	/** how near two corners are to be one, m */
	private static final double	SHARED		= 0.01;

	/** Works out each line's side width as the plan has it: straight between its segment's ends' widths. */
	private static void planned(TrackContext trackContext, SegmentVector segments, BarrierSides.Plan plan, List<ZLine> all, int hand)
	{
		Map<Segment, BarrierSides.Change> changes = changes(plan)[hand];
		Map<Integer, double[]> ends = new HashMap<Integer, double[]>();
		for (ZLine l : all)
		{
			double[] e = ends(trackContext, segments, changes, ends, l.seg, hand);
			l.planned = e[0] + (e[1] - e[0]) * l.frac;
			// between two segments: the side before ends here too, and where it steps
			// (one barrier ends, the next starts), its corner further out counts
			if (l.end && l.frac == 0 && segments.size() > 1)
				l.planned = Math.max(l.planned, ends(trackContext, segments, changes, ends, (l.seg - 1 + segments.size()) % segments.size(), hand)[1]);
		}
	}

	/** @return the side's widths the plan gives, at the segment's start and end (or the widths it has) */
	private static double[] ends(TrackContext trackContext, SegmentVector segments, Map<Segment, BarrierSides.Change> changes,
		Map<Integer, double[]> ends, int s, int hand)
	{
		double[] e = ends.get(s);
		if (e == null)
		{
			Segment segment = segments.get(s);
			BarrierSides.Change c = changes.get(segment);
			if (c != null)
				e = new double[] { c.startWidth, c.endWidth };
			else
			{
				GameSides.State state = GameSides.of(segment, hand == 1, trackContext);
				e = new double[] { state.sideStartWidth, state.sideEndWidth };
			}
			ends.put(s, e);
		}
		return e;
	}

	/** @return how far out along the line it crosses the line from p to q */
	private static double along(ZLine l, double[] p, double[] q)
	{
		double ex = q[0] - p[0], ey = q[1] - p[1];
		double den = l.dir[0] * ey - l.dir[1] * ex;
		if (Math.abs(den) < 1e-12)
			return Double.POSITIVE_INFINITY;
		double wx = p[0] - l.base[0], wy = p[1] - l.base[1];
		return (wx * ey - wy * ex) / den;
	}

	// ------------------------------------------------------------------ geometry

	/** @return where two lines meet: x, y, and how far out each is; null where they don't, out from both */
	static double[] meet(ZLine a, ZLine b)
	{
		double den = a.dir[0] * b.dir[1] - a.dir[1] * b.dir[0];
		if (Math.abs(den) < 1e-12)
			return null;
		double wx = b.base[0] - a.base[0], wy = b.base[1] - a.base[1];
		double sa = (wx * b.dir[1] - wy * b.dir[0]) / den, sb = (wx * a.dir[1] - wy * a.dir[0]) / den;
		if (sa <= 0 || sb <= 0)
			return null;
		return new double[] { a.base[0] + a.dir[0] * sa, a.base[1] + a.dir[1] * sa, sa, sb };
	}

	/**
	 * @return the line a fraction of the way from one to the other, as the track
	 *         between them is: an arc's lines meet at its centre, a straight's are
	 *         parallel
	 */
	static ZLine between(ZLine a, ZLine b, double f)
	{
		double ta = Math.atan2(a.dir[1], a.dir[0]), tb = Math.atan2(b.dir[1], b.dir[0]);
		double dt = tb - ta;
		while (dt > Math.PI)
			dt -= 2 * Math.PI;
		while (dt < -Math.PI)
			dt += 2 * Math.PI;
		double t = ta + dt * f;
		double[] d = { Math.cos(t), Math.sin(t) };
		double den = a.dir[0] * b.dir[1] - a.dir[1] * b.dir[0];
		double[] base;
		if (Math.abs(den) > 1e-9)
		{
			double wx = b.base[0] - a.base[0], wy = b.base[1] - a.base[1];
			double sa = (wx * b.dir[1] - wy * b.dir[0]) / den;
			double cx = a.base[0] + a.dir[0] * sa, cy = a.base[1] + a.dir[1] * sa;
			double ra = (a.base[0] - cx) * a.dir[0] + (a.base[1] - cy) * a.dir[1];
			double rb = (b.base[0] - cx) * b.dir[0] + (b.base[1] - cy) * b.dir[1];
			double r = ra + (rb - ra) * f;
			base = new double[] { cx + d[0] * r, cy + d[1] * r };
		}
		else
			base = new double[] { a.base[0] + (b.base[0] - a.base[0]) * f, a.base[1] + (b.base[1] - a.base[1]) * f };
		ZLine line = new ZLine();
		line.along = a.along + (b.along - a.along) * f;
		line.base = base;
		line.dir = d;
		line.rail = !Double.isNaN(a.rail) && !Double.isNaN(b.rail) ? Math.min(a.rail, b.rail) : Double.NaN;
		line.arc = a.arc + (b.arc - a.arc) * f;
		line.added = true;
		return line;
	}

	private static double side(ZLine l, double[] q)
	{
		return l.dir[0] * (q[1] - l.base[1]) - l.dir[1] * (q[0] - l.base[0]);
	}

	/** @return the line between two of the lines (in order along the track) through q, out from its base; null for none */
	private static ZLine through(List<ZLine> lines, double[] q)
	{
		List<ZLine> s = new ArrayList<ZLine>(lines);
		Collections.sort(s, ALONG);
		for (int i = 0; i + 1 < s.size(); i++)
		{
			ZLine a = s.get(i), b = s.get(i + 1);
			double fa = side(a, q), fb = side(b, q);
			if (fa * fb > 0)
				continue;
			double lo = 0, hi = 1;
			for (int k = 0; k < 60; k++)
			{
				double m = (lo + hi) / 2;
				if (fa * side(between(a, b, m), q) <= 0)
					hi = m;
				else
					lo = m;
			}
			ZLine ln = between(a, b, (lo + hi) / 2);
			if (Math.abs(side(ln, q)) < 1e-6 && (q[0] - ln.base[0]) * ln.dir[0] + (q[1] - ln.base[1]) * ln.dir[1] > 0.05)
			{
				if (Math.abs(ln.along - a.along) < 1e-6)
					return a;
				if (Math.abs(ln.along - b.along) < 1e-6)
					return b;
				return ln;
			}
		}
		return null;
	}

	private static final Comparator<ZLine>	ALONG	= new Comparator<ZLine>()
	{
		@Override
		public int compare(ZLine a, ZLine b)
		{
			return Double.compare(a.along, b.along);
		}
	};

	/** @return whether two lines out to their corners neither cross nor touch, except at a shared corner */
	static boolean apart(ZLine la, double[] ca, ZLine lb, double[] cb)
	{
		if (dist(ca, cb) < SAME)
			return true;
		return segmentDistance(la.base, ca, lb.base, cb) > SAME;
	}

	private static double segmentDistance(double[] a, double[] b, double[] c, double[] d)
	{
		if (cross(a, b, c, d))
			return 0;
		return Math.min(Math.min(pointSegment(a, c, d), pointSegment(b, c, d)), Math.min(pointSegment(c, a, b), pointSegment(d, a, b)));
	}

	private static boolean cross(double[] a, double[] b, double[] c, double[] d)
	{
		double d1 = orient(c, d, a), d2 = orient(c, d, b), d3 = orient(a, b, c), d4 = orient(a, b, d);
		return (d1 > 0 && d2 < 0 || d1 < 0 && d2 > 0) && (d3 > 0 && d4 < 0 || d3 < 0 && d4 > 0);
	}

	private static double orient(double[] a, double[] b, double[] c)
	{
		return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
	}

	private static double pointSegment(double[] p, double[] a, double[] b)
	{
		double ex = b[0] - a[0], ey = b[1] - a[1], lg = ex * ex + ey * ey;
		double t = lg < 1e-18 ? 0 : Math.max(0, Math.min(1, ((p[0] - a[0]) * ex + (p[1] - a[1]) * ey) / lg));
		return Math.hypot(a[0] + ex * t - p[0], a[1] + ey * t - p[1]);
	}

	/** @return whether the line goes through q, out from its base and within its reach */
	private static boolean onRay(ZLine l, double[] q)
	{
		double vx = q[0] - l.base[0], vy = q[1] - l.base[1], t = vx * l.dir[0] + vy * l.dir[1];
		return t > 0.05 && t <= limit(l) + 1e-9 && Math.abs(l.dir[0] * vy - l.dir[1] * vx) < SAME;
	}

	// ------------------------------------------------------------------ a run

	/** @return the lines a zipper may use: the run's, lines halfway between them, and lines on the other leg through segment ends' corners */
	private static List<ZLine> candidates(List<ZLine> run)
	{
		List<ZLine> c = new ArrayList<ZLine>(run);
		for (int i = 0; i + 1 < run.size(); i++)
		{
			ZLine m = between(run.get(i), run.get(i + 1), 0.5);
			m.end = false;
			m.seam = Math.min(run.get(i).seam, run.get(i + 1).seam);
			c.add(m);
		}
		for (ZLine h : run)
			if (h.end && Double.isNaN(h.aF))
			{
				// none found out from it (its line goes through where others meet): where
				// it first meets a line further round the run
				double best = Double.NaN, at = Double.NaN;
				for (ZLine m : run)
				{
					if (Math.abs(m.along - h.along) < 4)
						continue;
					double[] x = meet(h, m);
					if (x != null && x[2] <= limit(h) && x[3] <= limit(m) && (Double.isNaN(best) || x[2] < best))
					{
						best = x[2];
						at = m.along;
					}
				}
				if (!Double.isNaN(best))
				{
					h.seam = best;
					h.aF = at;
				}
			}
		for (ZLine h : run)
		{
			if (!h.end || Double.isNaN(h.aF) || h.seam >= REACH - 1)
				continue;
			double t = Math.min(h.seam, limit(h));
			List<ZLine> other = new ArrayList<ZLine>();
			for (ZLine m : run)
				if (Math.abs(m.along - h.aF) < 12 && Math.abs(m.along - h.along) > 2)
					other.add(m);
			if (other.size() < 2)
				continue;
			for (double f : FRACS)
			{
				double[] q = { h.base[0] + h.dir[0] * t * f, h.base[1] + h.dir[1] * t * f };
				ZLine p = through(other, q);
				if (p == null)
					continue;
				boolean near = false;
				for (ZLine x : c)
					near |= Math.abs(p.along - x.along) < 0.05;
				if (near)
					continue;
				p = p.copy();
				p.end = false;
				p.added = true;
				p.seam = ((q[0] - p.base[0]) * p.dir[0] + (q[1] - p.base[1]) * p.dir[1]) / f;
				c.add(p);
			}
		}
		Collections.sort(c, ALONG);
		for (ZLine l : c)
			if (l.seam >= REACH - 1)
				l.seam = 0;
		return c;
	}

	/** The zipper of a run of lines at the seam, if it has one: its cuts, or its widths. */
	private static void zipRun(TrackContext trackContext, SegmentVector segments, double[] alongStart, List<ZLine> all, int i, int j, int hand,
		Result result, Result previous)
	{
		// the hairpin's mouth: where the seam meets the barrier, a line on each leg,
		// both ending there, so the sides go on along the barrier from it
		ZLine[] mouth = previous == null ? null : keptMouth(all, i, j, hand, previous);
		if (mouth == null)
			mouth = mouth(all, i, j, !result.noCuts);
		if (mouth != null)
			result.mouths.add(new double[] { hand, mouth[0].along, mouth[1].along });
		if (mouth != null)
		{
			while (j + 1 < all.size() && all.get(j + 1).along <= mouth[1].along + 1e-9)
				j++;
			while (i > 0 && all.get(i - 1).along >= mouth[0].along - 1e-9)
				i--;
		}
		List<ZLine> run = new ArrayList<ZLine>(all.subList(i, j + 1));
		if (mouth != null)
		{
			for (ZLine m : mouth)
			{
				boolean there = false;
				for (ZLine l : run)
					there |= l == m;
				if (!there)
					run.add(m);
			}
			Collections.sort(run, ALONG);
			// none outside the mouth
			for (int k = run.size() - 1; k >= 0; k--)
				if (run.get(k).along < mouth[0].along - 1e-9 || run.get(k).along > mouth[1].along + 1e-9)
					run.remove(k);
		}
		List<Double> extra = new ArrayList<Double>();
		for (int round = 0; round < ROUNDS; round++)
		{
			List<ZLine> c = candidates(run);
			if (result.noCuts)
				for (int k = c.size() - 1; k >= 0; k--)
					if (c.get(k).added || !c.get(k).end)
						c.remove(k);
			for (double al : extra)
			{
				ZLine s = lineAt(all, al);
				if (s == null)
					continue;
				s = s.copy();
				s.end = true;
				s.added = true;
				s.along = al;
				// its width as its neighbours'
				List<ZLine> near = new ArrayList<ZLine>(c);
				Collections.sort(near, new Comparator<ZLine>()
				{
					@Override
					public int compare(ZLine x, ZLine y)
					{
						return Double.compare(Math.abs(x.along - al), Math.abs(y.along - al));
					}
				});
				s.seam = Math.min(near.get(0).seam, near.get(1).seam);
				for (int k = c.size() - 1; k >= 0; k--)
					if (Math.abs(c.get(k).along - al) <= 0.05)
						c.remove(k);
				c.add(s);
			}
			Collections.sort(c, ALONG);
			Solver solver = new Solver(c);
			// with a mouth, its two lines a pair round all the others; else (or with none
			// that way) whatever zips the run
			List<Sol> sols = new ArrayList<Sol>();
			if (mouth != null && c.get(0) == mouth[0] && c.get(c.size() - 1) == mouth[1])
				for (Sol s : solver.B(0, c.size() - 1))
					if (solver.valid(s.pairs))
					{
						sols.add(s);
						break;
					}
			if (sols.isEmpty())
				sols = solver.S(0, c.size() - 1);
			Sol good = null;
			for (Sol s : sols)
				if (solver.valid(s.pairs))
				{
					good = s;
					break;
				}
			if (good == null)
			{
				result.failed.add(new double[] { hand, all.get(i).along, all.get(j).along });
				return;
			}
			List<double[]> bad = badSteps(trackContext, segments, alongStart, all, solver, good.pairs);
			if (bad.isEmpty())
			{
				result.regions.add(new double[] { hand, all.get(i).along, all.get(j).along });
				boolean cut = false;
				for (Object[] lw : solver.chosen(good.pairs))
				{
					// a line that isn't a segment end yet: a step, or one put there
					ZLine l = (ZLine) lw[0];
					if (l.added || !l.end)
					{
						result.cuts.add(l.along);
						cut = true;
					}
				}
				if (!cut)
				{
					result.ready++;
					List<Object[]> chosen = solver.chosen(good.pairs);
					for (Object[] lw : chosen)
						result.widths.get(hand).put(((ZLine) lw[0]).along, (Double) lw[1]);
					outside(all, chosen.get(0), false, result.outer.get(hand));
					outside(all, chosen.get(chosen.size() - 1), true, result.outer.get(hand));
				}
				return;
			}
			if (result.noCuts)
				break;
			for (double[] b : bad)
				extra.add(b[0]);
		}
		result.failed.add(new double[] { hand, all.get(i).along, all.get(j).along });
	}

	/**
	 * @return the lines at the hairpin's mouth, one on each leg, in order along the
	 *         track, both ending at one corner on (or a little past) their barriers:
	 *         on one leg a segment end just outside the run of a side that follows a
	 *         barrier, out to its barrier, and on the other the line through that
	 *         corner (one there already within MOUTH_NEAR, else a cut). From the
	 *         run's start or its end, the one needing no cuts first; with cutting
	 *         false, only one needing none. Null for none.
	 */
	private static ZLine[] mouth(List<ZLine> all, int i, int j, boolean cutting)
	{
		// the one needing no cuts (the lines there already) first: the same each time
		ZLine[] s = mouthFrom(all, i, j, true), e = mouthFrom(all, i, j, false);
		if (!cutting)
		{
			s = s != null && cuts(s) ? null : s;
			e = e != null && cuts(e) ? null : e;
		}
		ZLine[] m = s == null ? e : e == null ? s : !cuts(s) || cuts(e) ? s : e;
		if (m == null)
			return null;
		double[] x = meet(m[0], m[1]);
		for (ZLine y : m)
		{
			// (a step there: a cut)
			if (!y.end)
				y.added = true;
			y.end = true;
			y.mouth = true;
			y.seam = y == m[0] ? x[2] : x[3];
		}
		return m;
	}

	/**
	 * @return the mouth worked out the time before, for the run: the segment ends
	 *         within MOUTH_KEPT of its lines, where they meet (a little past their
	 *         barriers' middles at most); null for none
	 */
	private static ZLine[] keptMouth(List<ZLine> all, int i, int j, int hand, Result previous)
	{
		for (double[] m : previous.mouths)
		{
			if (m[0] != hand || m[2] < all.get(i).along - 20 || m[1] > all.get(j).along + 20)
				continue;
			ZLine a = nearestEnd(all, m[1]), b = nearestEnd(all, m[2]);
			if (a == null || b == null || a == b)
				continue;
			double[] x = meet(a, b);
			if (x == null || x[2] > reach(a) + MOUTH_KEPT || x[3] > reach(b) + MOUTH_KEPT)
				continue;
			for (ZLine y : new ZLine[] { a, b })
			{
				y.mouth = true;
				y.seam = y == a ? x[2] : x[3];
			}
			return new ZLine[] { a, b };
		}
		return null;
	}

	private static ZLine nearestEnd(List<ZLine> all, double along)
	{
		ZLine best = null;
		for (ZLine l : all)
			if (l.end && Math.abs(l.along - along) < MOUTH_KEPT && (best == null || Math.abs(l.along - along) < Math.abs(best.along - along)))
				best = l;
		return best;
	}

	/** how far a kept mouth's line may have moved, and its corner be past its barrier's middle, m */
	private static final double	MOUTH_KEPT	= 0.5;

	/** @return whether a line of the mouth isn't a segment end yet */
	private static boolean cuts(ZLine[] m)
	{
		return m[0].added || !m[0].end || m[1].added || !m[1].end;
	}

	private static ZLine[] mouthFrom(List<ZLine> all, int i, int j, boolean fromStart)
	{
		// from the first line outside the run out to a barrier (past those with none, a
		// gap in the barrier, within MOUTH_OUT) inward, the first line there already
		// whose corner on its barrier a line on the other leg reaches before its own:
		// the same lines each time the zipper is worked out, as the segments are split
		int way = fromStart ? 1 : -1;
		int outside = fromStart ? i - 1 : j + 1;
		for (int n = 0; n < MOUTH_OUT && outside >= 0 && outside < all.size() && !mouthLine(all.get(outside)); n++)
			outside -= way;
		if (outside < 0 || outside >= all.size() || !mouthLine(all.get(outside)))
			return null;
		int other0 = fromStart ? j : i;
		for (int k = outside; k >= 0 && k < all.size() && (fromStart ? k <= i + MOUTH_LEFT : k >= j - MOUTH_LEFT); k += way)
		{
			ZLine a = all.get(k);
			if (Double.isNaN(a.rail))
				continue;
			double[] q = corner(a, limit(a));
			// the run's lines at its other end, and those past it
			List<ZLine> other = new ArrayList<ZLine>();
			for (int o = Math.max(0, other0 - 12); o < Math.min(all.size(), other0 + 12); o++)
				if (Math.abs(all.get(o).along - a.along) > 4 && (fromStart ? all.get(o).along > a.along : all.get(o).along < a.along))
					other.add(all.get(o));
			ZLine b = through(other, q);
			if (b == null)
				continue;
			// (one there already, within MOUTH_NEAR: that one, through where they meet, as
			// far out as the barriers' middles)
			double[] x = null;
			for (ZLine o : other)
				if (Math.abs(o.along - b.along) < MOUTH_NEAR)
				{
					double[] y = meet(a, o);
					if (y != null && y[2] <= reach(a) + 1e-9 && y[3] <= reach(o) + 1e-9 && y[2] > 0.05 && y[3] > 0.05
						&& (x == null || Math.abs(o.along - b.along) < Math.abs(x[4] - b.along)))
						x = new double[] { y[0], y[1], y[2], y[3], o.along };
				}
			if (x != null)
				for (ZLine o : other)
					if (o.along == x[4])
						b = o;
			if (x == null)
				x = meet(a, b);
			if (x == null || x[2] > reach(a) + 1e-9 || x[3] > reach(b) + 1e-9 || x[2] <= 0.05 || x[3] <= 0.05)
				continue;
			// not one leaving more than MOUTH_LEFT of the run's lines outside it
			double lo = Math.min(a.along, b.along), hi = Math.max(a.along, b.along);
			int left = 0;
			for (int r = i; r <= j; r++)
				if (all.get(r).along < lo - 1e-9 || all.get(r).along > hi + 1e-9)
					left++;
			if (left > MOUTH_LEFT)
				continue;
			return a.along < b.along ? new ZLine[] { a, b } : new ZLine[] { b, a };
		}
		return null;
	}

	/** @return how far out a mouth's line may end: its barrier's middle, else REACH */
	private static double reach(ZLine l)
	{
		return Double.isNaN(l.rail) || l.rail > REACH ? REACH : l.rail;
	}

	/** @return whether the line can be a mouth's: out to a barrier, the end of a side that follows it */
	private static boolean mouthLine(ZLine l)
	{
		return !Double.isNaN(l.rail) && l.onBarrier;
	}

	/** how many lines outside the run the mouth's line is looked for */
	private static final int	MOUTH_OUT	= 8;
	/** how many of the run's lines the mouth may leave outside it */
	private static final int	MOUTH_LEFT	= 2;

	/** how near a line already there may be to where the mouth's line goes, to be it, m */
	private static final double	MOUTH_NEAR	= 0.3;

	/**
	 * The side just outside a zipper, between its first (or last) line and the
	 * segment end before (after) it, where that isn't the end of a side that follows
	 * a barrier (a gap in the barrier, or none): as wide at that segment end as the
	 * zipper's line, at most out to its barrier, a step there to the side beyond, so
	 * its outer edge doesn't slant in from the zipper's corner leaving a slit.
	 */
	private static void outside(List<ZLine> all, Object[] edge, boolean after, Map<Double, Double> outer)
	{
		ZLine line = (ZLine) edge[0];
		double w = (Double) edge[1];
		ZLine next = null;
		if (after)
		{
			for (ZLine l : all)
				if (l.end && l.along > line.along + 1e-6)
				{
					next = l;
					break;
				}
		}
		else
			for (ZLine l : all)
				if (l.end && l.along < line.along - 1e-6)
					next = l;
		if (next == null)
			return;
		outer.put(next.along, Math.min(w, limit(next)));
	}

	/** @return the line that far along the track, between the lap's lines */
	private static ZLine lineAt(List<ZLine> all, double along)
	{
		for (int k = 0; k + 1 < all.size(); k++)
		{
			ZLine a = all.get(k), b = all.get(k + 1);
			if (a.along - 1e-9 <= along && along <= b.along + 1e-9)
			{
				if (along - a.along < 1e-6)
					return a;
				if (b.along - along < 1e-6)
					return b;
				return between(a, b, (along - a.along) / (b.along - a.along));
			}
		}
		return null;
	}

	/**
	 * @return the steps (how far along) whose corners, as the game builds them
	 *         between their segment's ends', would leave a hole, touch another
	 *         side, or overlap it
	 */
	private static List<double[]> badSteps(TrackContext trackContext, SegmentVector segments, double[] alongStart, List<ZLine> all, Solver solver,
		List<int[]> pairs)
	{
		List<Object[]> ls = solver.chosen(pairs);
		List<double[][]> quads = new ArrayList<double[][]>();
		List<Object[]> steps = new ArrayList<Object[]>();
		Snap snap = new Snap();
		for (int k = 0; k + 1 < ls.size(); k++)
		{
			ZLine l1 = (ZLine) ls.get(k)[0], l2 = (ZLine) ls.get(k + 1)[0];
			double w1 = (Double) ls.get(k)[1], w2 = (Double) ls.get(k + 1)[1];
			double a1 = l1.along, a2 = l2.along;
			List<Object[]> pts = new ArrayList<Object[]>();
			pts.add(new Object[] { l1, w1 });
			// a segment there already: its own steps; else the steps the game will build
			// it in, once it's split there
			List<ZLine> own = new ArrayList<ZLine>();
			boolean there = l1.end && !l1.added && l2.end && !l2.added;
			if (there)
				for (ZLine l : all)
					if (l.along > a1 + 1e-6 && l.along < a2 - 1e-6)
					{
						if (l.end)
						{
							there = false;
							break;
						}
						own.add(l);
					}
			int s = segmentOf(alongStart, (a1 + a2) / 2);
			int n = there ? own.size() + 1
				: s < 0 ? 1 : (int) Math.max(1, Math.min(Segment.MAX_STEPS, segments.get(s).getGameSteps(trackContext, a2 - a1)));
			for (int m = 1; m < n; m++)
			{
				ZLine st = there ? own.get(m - 1) : lineAt(all, a1 + (a2 - a1) * m / n);
				if (st == null)
					continue;
				double w = w1 + (w2 - w1) * m / n;
				pts.add(new Object[] { st, w });
				steps.add(new Object[] { st.along, st, w });
			}
			pts.add(new Object[] { l2, w2 });
			for (int m = 0; m + 1 < pts.size(); m++)
			{
				ZLine x = (ZLine) pts.get(m)[0], y = (ZLine) pts.get(m + 1)[0];
				double wx = (Double) pts.get(m)[1], wy = (Double) pts.get(m + 1)[1];
				quads.add(new double[][] { x.base, y.base, snap.at(corner(y, wy)), snap.at(corner(x, wx)) });
			}
		}
		List<double[]> bad = new ArrayList<double[]>();
		if (steps.isEmpty())
			return bad;
		// every step inside a zipper: a segment end (its in-between width can't put its
		// corner where the other leg's is)
		if (SPLIT_ALL_STEPS)
		{
			for (Object[] st : steps)
				bad.add(new double[] { (Double) st[0] });
			return bad;
		}
		List<double[][]> holes = holes(quads, 1e-5);
		for (Object[] st : steps)
		{
			double[] c = corner((ZLine) st[1], (Double) st[2]);
			boolean b = false;
			for (double[][] h : holes)
				b |= distanceToRing(c, h) < 1e-3;
			if (!b)
				for (double[][] q : quads)
				{
					boolean vertex = false;
					for (double[] v : q)
						vertex |= dist(v, c) < 1e-3;
					if (vertex)
						continue;
					if (distanceToRing(c, q) < 1e-3 || inside(c, q))
					{
						b = true;
						break;
					}
				}
			if (b)
				bad.add(new double[] { (Double) st[0] });
		}
		return bad;
	}

	/** @return the segment that far along is in; -1 for none */
	private static int segmentOf(double[] alongStart, double along)
	{
		for (int s = 0; s + 1 < alongStart.length; s++)
			if (alongStart[s] - 1e-6 <= along && along < alongStart[s + 1] + 1e-6)
				return s;
		return -1;
	}

	private static double[] corner(ZLine l, double w)
	{
		return new double[] { l.base[0] + l.dir[0] * w, l.base[1] + l.dir[1] * w };
	}

	/** corners a tenth of a millimetre apart are one (the game rounds widths) */
	private static final class Snap
	{
		final List<double[]>	seen	= new ArrayList<double[]>();

		double[] at(double[] c)
		{
			for (double[] s : seen)
				if (Math.abs(s[0] - c[0]) < SAME && Math.abs(s[1] - c[1]) < SAME)
					return s;
			seen.add(c);
			return c;
		}
	}

	// ------------------------------------------------------------------ polygons

	private static Path2D.Double path(double[][] q)
	{
		Path2D.Double p = new Path2D.Double();
		p.moveTo(q[0][0], q[0][1]);
		for (int i = 1; i < q.length; i++)
			p.lineTo(q[i][0], q[i][1]);
		p.closePath();
		return p;
	}

	/** @return the rings of a shape: its outlines and holes, each a list of points */
	private static List<double[][]> rings(Area area)
	{
		List<double[][]> rings = new ArrayList<double[][]>();
		List<double[]> ring = new ArrayList<double[]>();
		double[] c = new double[6];
		for (PathIterator it = area.getPathIterator(null); !it.isDone(); it.next())
		{
			int type = it.currentSegment(c);
			if (type == PathIterator.SEG_MOVETO)
			{
				if (ring.size() > 2)
					rings.add(ring.toArray(new double[0][]));
				ring = new ArrayList<double[]>();
				ring.add(new double[] { c[0], c[1] });
			}
			else if (type == PathIterator.SEG_LINETO)
				ring.add(new double[] { c[0], c[1] });
			else if (type == PathIterator.SEG_CLOSE)
			{
				if (ring.size() > 2)
					rings.add(ring.toArray(new double[0][]));
				ring = new ArrayList<double[]>();
			}
		}
		if (ring.size() > 2)
			rings.add(ring.toArray(new double[0][]));
		return rings;
	}

	private static double signedArea(double[][] r)
	{
		double a = 0;
		for (int i = 0; i < r.length; i++)
		{
			double[] p = r[i], q = r[(i + 1) % r.length];
			a += p[0] * q[1] - q[0] * p[1];
		}
		return a / 2;
	}

	private static double area(Area a)
	{
		double total = 0;
		for (double[][] r : rings(a))
			total += signedArea(r);
		return Math.abs(total);
	}

	/** @return the holes in the quads' union bigger than min, m² */
	private static List<double[][]> holes(List<double[][]> quads, double min)
	{
		Area union = new Area();
		for (double[][] q : quads)
			if (Math.abs(signedArea(q)) > 1e-9)
				union.add(new Area(path(q)));
		List<double[][]> rings = rings(union);
		// the outlines turn one way, the holes the other: the biggest ring is an outline
		double biggest = 0;
		for (double[][] r : rings)
			if (Math.abs(signedArea(r)) > Math.abs(biggest))
				biggest = signedArea(r);
		List<double[][]> holes = new ArrayList<double[][]>();
		for (double[][] r : rings)
			if (signedArea(r) * biggest < 0 && Math.abs(signedArea(r)) > min)
				holes.add(r);
		return holes;
	}

	private static double distanceToRing(double[] p, double[][] r)
	{
		double best = Double.MAX_VALUE;
		for (int i = 0; i < r.length; i++)
			best = Math.min(best, pointSegment(p, r[i], r[(i + 1) % r.length]));
		return best;
	}

	private static boolean inside(double[] p, double[][] q)
	{
		return Math.abs(signedArea(q)) > 1e-9 && path(q).contains(p[0], p[1]);
	}

	/** @return whether the quad's sides don't cross each other (it may have a corner twice, a triangle) */
	private static boolean simple(double[][] q)
	{
		for (int a = 0; a < 4; a++)
		{
			int b = (a + 2) % 4;
			if (cross(q[a], q[(a + 1) % 4], q[b], q[(b + 1) % 4]))
				return false;
		}
		return true;
	}

	// ------------------------------------------------------------------ the zipper

	/** a zipper of part of the run: its cost, its pairs, and its first and last lines with their corners */
	private static final class Sol
	{
		final double		cost;
		final List<int[]>	pairs;
		final int			first, last;
		final double[]		fc, lc;

		Sol(double cost, List<int[]> pairs, int first, double[] fc, int last, double[] lc)
		{
			this.cost = cost;
			this.pairs = pairs;
			this.first = first;
			this.fc = fc;
			this.last = last;
			this.lc = lc;
		}
	}

	private static final Sol	EMPTY	= new Sol(0, Collections.<int[]> emptyList(), -1, null, -1, null);

	private static final Comparator<Sol>	COST	= new Comparator<Sol>()
	{
		@Override
		public int compare(Sol a, Sol b)
		{
			return Double.compare(a.cost, b.cost);
		}
	};

	private static List<int[]> join(List<int[]> a, List<int[]> b)
	{
		List<int[]> c = new ArrayList<int[]>(a.size() + b.size());
		c.addAll(a);
		c.addAll(b);
		return c;
	}

	private static List<Sol> best(List<Sol> out)
	{
		Collections.sort(out, COST);
		return out.size() > K ? new ArrayList<Sol>(out.subList(0, K)) : out;
	}

	/** the best zippers of the lines: nested pairs, every segment end in one (or on its own outside them) */
	private static final class Solver
	{
		final List<ZLine>				c;
		final int						n;
		final boolean[]					hard;
		final int[]						pre;
		final Map<Long, double[]>		corners	= new HashMap<Long, double[]>();
		final Map<Long, List<Sol>>		memoS	= new HashMap<Long, List<Sol>>(), memoB = new HashMap<Long, List<Sol>>(),
			memoI = new HashMap<Long, List<Sol>>();
		static final double[]			NONE	= new double[0];

		Solver(List<ZLine> c)
		{
			this.c = c;
			n = c.size();
			hard = new boolean[n];
			pre = new int[n + 1];
			for (int i = 0; i < n; i++)
			{
				hard[i] = c.get(i).end;
				pre[i + 1] = pre[i] + (hard[i] ? 1 : 0);
			}
		}

		long key(int a, int b)
		{
			return (long) a * 100000 + b;
		}

		/** @return the corner of a pair: x, y and how far out each line is; null for none (a line on its own: out to its width) */
		double[] cor(int a, int b)
		{
			if (a == b)
			{
				ZLine l = c.get(a);
				double t = Math.min(l.seam, limit(l));
				return t > 0.05 ? new double[] { l.base[0] + l.dir[0] * t, l.base[1] + l.dir[1] * t, t, t } : null;
			}
			long k = key(a, b);
			double[] r = corners.get(k);
			if (r == null)
			{
				double[] m = meet(c.get(a), c.get(b));
				r = m != null && m[2] <= limit(c.get(a)) + 1e-9 && m[3] <= limit(c.get(b)) + 1e-9 ? m : NONE;
				corners.put(k, r);
			}
			return r == NONE ? null : r;
		}

		double[] q(double[] cor)
		{
			return new double[] { cor[0], cor[1] };
		}

		double dev(ZLine l, double w)
		{
			return Math.abs(w - Math.min(l.seam, limit(l)));
		}

		/** @return what using the line costs: CUT where it isn't a segment end yet */
		double cut(int i)
		{
			return c.get(i).added || !c.get(i).end ? CUT : 0;
		}

		boolean ok(int i, int j)
		{
			return i > j || pre[j + 1] - pre[i] == 0;
		}

		/** @return whether no line of one set of pairs crosses or touches one of the other's */
		boolean apart(List<int[]> p1, List<int[]> p2)
		{
			for (int[] ab : p1)
			{
				double[] qa = q(cor(ab[0], ab[1]));
				for (int[] cd : p2)
				{
					double[] qc = q(cor(cd[0], cd[1]));
					for (int x : ab)
						for (int y : cd)
							if (!Zipper.apart(c.get(x), qa, c.get(y), qc))
								return false;
				}
			}
			return true;
		}

		/** nothing, or one block, the rest of the lines (none a segment end) left out */
		List<Sol> Inner(int x, int y)
		{
			long k = key(x, y);
			List<Sol> memo = memoI.get(k);
			if (memo != null)
				return memo;
			List<Sol> out = new ArrayList<Sol>();
			if (ok(x, y))
				out.add(EMPTY);
			if (x <= y)
			{
				for (int b = x + 1; b <= y; b++)
					if (ok(b + 1, y))
						out.addAll(B(x, b));
				if (!hard[x])
					out.addAll(Inner(x + 1, y));
			}
			memo = best(out);
			memoI.put(k, memo);
			return memo;
		}

		/** a pair of i and k, and inside it one block or the nose */
		List<Sol> B(int i, int k)
		{
			long key = key(i, k);
			List<Sol> memo = memoB.get(key);
			if (memo != null)
				return memo;
			List<Sol> out = new ArrayList<Sol>();
			double[] cr = cor(i, k);
			if (cr != null)
			{
				double[] q = q(cr);
				double base = dev(c.get(i), cr[2]) + dev(c.get(k), cr[3]) + cut(i) + cut(k);
				List<Sol> inner = new ArrayList<Sol>(Inner(i + 1, k - 1));
				// the nose: the lines between whose lines all go through the corner (an arc's
				// lines meet at its centre) share it, the others (not segment ends) left out
				List<int[]> fan = new ArrayList<int[]>();
				boolean all = true;
				for (int m = i + 1; m < k; m++)
					if (onRay(c.get(m), q))
						fan.add(new int[] { m, k });
					else if (hard[m])
						all = false;
				if (!fan.isEmpty() && all)
				{
					double fdev = 0;
					for (int[] f : fan)
					{
						ZLine l = c.get(f[0]);
						fdev += dev(l, (q[0] - l.base[0]) * l.dir[0] + (q[1] - l.base[1]) * l.dir[1]) + cut(f[0]);
					}
					inner.add(new Sol(fdev, fan, -1, null, -1, null));
				}
				for (Sol r : inner)
				{
					if (r.first >= 0)
					{
						if (!Zipper.apart(c.get(i), q, c.get(r.first), r.fc) || !Zipper.apart(c.get(r.last), r.lc, c.get(k), q))
							continue;
						boolean bad = false;
						for (int[] ab : r.pairs)
						{
							double[] qa = q(cor(ab[0], ab[1]));
							for (int x : ab)
								if (!Zipper.apart(c.get(i), q, c.get(x), qa) || !Zipper.apart(c.get(k), q, c.get(x), qa))
								{
									bad = true;
									break;
								}
							if (bad)
								break;
						}
						if (bad)
							continue;
					}
					out.add(new Sol(base + r.cost, join(Collections.singletonList(new int[] { i, k }), r.pairs), i, q, k, q));
				}
			}
			memo = best(out);
			memoB.put(key, memo);
			return memo;
		}

		/** the zippers of the lines from i to j: blocks one after another, and segment ends on their own */
		List<Sol> S(int i, int j)
		{
			if (i > j)
				return Collections.singletonList(EMPTY);
			long key = key(i, j);
			List<Sol> memo = memoS.get(key);
			if (memo != null)
				return memo;
			List<Sol> out = new ArrayList<Sol>();
			if (!hard[i])
				out.addAll(S(i + 1, j));
			else if (cor(i, i) != null)
			{
				double[] q = q(cor(i, i));
				List<int[]> me = Collections.singletonList(new int[] { i, i });
				for (Sol r : S(i + 1, j))
				{
					if (r.first >= 0 && !apart(me, r.pairs))
						continue;
					out.add(new Sol(FREE + r.cost, join(me, r.pairs), i, q, r.last >= 0 ? r.last : i, r.last >= 0 ? r.lc : q));
				}
			}
			for (int k = i + 1; k <= j; k++)
				for (Sol b : B(i, k))
					for (Sol r : S(k + 1, j))
					{
						if (r.first >= 0 && !Zipper.apart(c.get(k), b.lc, c.get(r.first), r.fc))
							continue;
						if (r.first >= 0 && !apart(b.pairs, r.pairs))
							continue;
						out.add(new Sol(b.cost + r.cost, join(b.pairs, r.pairs), i, b.fc, r.last >= 0 ? r.last : k, r.last >= 0 ? r.lc : b.lc));
					}
			memo = best(out);
			memoS.put(key, memo);
			return memo;
		}

		/** @return the lines of the pairs in order along the track, each once, with its width */
		List<Object[]> chosen(List<int[]> pairs)
		{
			List<Object[]> ls = new ArrayList<Object[]>();
			for (int[] p : pairs)
			{
				double[] cr = cor(p[0], p[1]);
				ls.add(new Object[] { c.get(p[0]), cr[2] });
				ls.add(new Object[] { c.get(p[1]), cr[3] });
			}
			Collections.sort(ls, new Comparator<Object[]>()
			{
				@Override
				public int compare(Object[] a, Object[] b)
				{
					return Double.compare(((ZLine) a[0]).along, ((ZLine) b[0]).along);
				}
			});
			List<Object[]> once = new ArrayList<Object[]>();
			Map<ZLine, Boolean> seen = new IdentityHashMap<ZLine, Boolean>();
			for (Object[] x : ls)
				if (seen.put((ZLine) x[0], Boolean.TRUE) == null)
					once.add(x);
			return once;
		}

		/** @return whether the pairs make sides that neither cross, overlap nor leave holes, every corner shared */
		boolean valid(List<int[]> pairs)
		{
			List<Object[]> segs = new ArrayList<Object[]>();
			for (int[] p : pairs)
			{
				double[] q = q(cor(p[0], p[1]));
				segs.add(new Object[] { c.get(p[0]), q });
				segs.add(new Object[] { c.get(p[1]), q });
			}
			for (int x = 0; x < segs.size(); x++)
				for (int y = x + 1; y < segs.size(); y++)
					if (!Zipper.apart((ZLine) segs.get(x)[0], (double[]) segs.get(x)[1], (ZLine) segs.get(y)[0], (double[]) segs.get(y)[1]))
						return false;
			List<Object[]> ls = chosen(pairs);
			List<double[][]> quads = new ArrayList<double[][]>();
			Snap snap = new Snap();
			for (int k = 0; k + 1 < ls.size(); k++)
			{
				ZLine l1 = (ZLine) ls.get(k)[0], l2 = (ZLine) ls.get(k + 1)[0];
				quads.add(new double[][] { l1.base, l2.base, snap.at(corner(l2, (Double) ls.get(k + 1)[1])), snap.at(corner(l1, (Double) ls.get(k)[1])) });
			}
			for (double[][] q : quads)
				if (!simple(q))
					return false;
			for (int a = 0; a < quads.size(); a++)
				for (int b = a + 1; b < quads.size(); b++)
				{
					if (Math.abs(signedArea(quads.get(a))) < 1e-9 || Math.abs(signedArea(quads.get(b))) < 1e-9)
						continue;
					Area x = new Area(path(quads.get(a)));
					x.intersect(new Area(path(quads.get(b))));
					if (!x.isEmpty() && area(x) > 1e-6)
						return false;
				}
			if (!holes(quads, 1e-6).isEmpty())
				return false;
			// every corner shared: none on another quad's side
			for (int a = 0; a < quads.size(); a++)
				for (double[] v : quads.get(a))
					for (int b = 0; b < quads.size(); b++)
					{
						if (b == a)
							continue;
						boolean vertex = false;
						for (double[] w : quads.get(b))
							vertex |= dist(v, w) < 1e-3;
						if (!vertex && distanceToRing(v, quads.get(b)) < 1e-3)
							return false;
					}
			return true;
		}
	}
}
