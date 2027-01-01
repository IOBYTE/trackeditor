package utils.circuit;

import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.Arrays;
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
	/** how far apart along a line its seam is looked for, m; and for the track checker, which only needs to know whether there's one */
	private static final double	SEAM_STEP	= 0.2, CHECK_STEP = 2;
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

	/**
	 * how long a stretch of the track may be to be zipped as a hairpin, m: a longer one
	 * is two parts of the track beside each other for a long way with no barrier between
	 * them (Jeddah's, 4.5 km out along the shore and back), whose sides can't be zipped:
	 * the Solver, which works on all of a hairpin's lines at once, runs out of memory.
	 * Barriers between the two need to be added there (the track checker says so, see
	 * withoutBarriers)
	 */
	public static final double	TOO_LONG	= 500;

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
		/** a segment end where one barrier ends and the next starts on one line, kept there, not out between the two */
		boolean		stepped;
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
			l.stepped = stepped;
			l.added = added;
			l.onBarrier = onBarrier;
			l.mouth = mouth;
			l.seg = seg;
			l.frac = frac;
			l.planned = planned;
			return l;
		}
	}

	/**
	 * Something the zippers worked out, to be drawn for finding out why a hairpin zips as
	 * it does (SeamCheck --dump): what it is (kind: corner, outer, inner, turned, ...), a
	 * label, and lines (each a run of points; one point: a dot), in the editor's frame
	 */
	public static final class Sketch
	{
		public final int			hand;
		public final String			kind, label;
		public final List<double[][]>	lines;

		Sketch(int hand, String kind, String label, List<double[][]> lines)
		{
			this.hand = hand;
			this.kind = kind;
			this.label = label;
			this.lines = lines;
		}
	}

	/** Adds a sketch: one line through the points (one point: a dot) */
	private static void sketch(Result result, int hand, String kind, String label, double[]... points)
	{
		List<double[][]> lines = new ArrayList<double[][]>();
		lines.add(points);
		result.sketches.add(new Sketch(hand, kind, label, lines));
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
		/** for each hand, the zipped sides whose outer edge no other side meets, by where each starts: the barrier it runs along, null when it's along none */
		final List<Map<Double, BarrierSides.Line>>	open	= new ArrayList<Map<Double, BarrierSides.Line>>();
		/**
		 * for each hand, the segment ends whose line across goes through an opening in
		 * the barrier near the track (a gap between two barriers' ends: an access gap),
		 * by how far along they are: the barrier steps there
		 */
		final List<java.util.Set<Long>>		openings	= new ArrayList<java.util.Set<Long>>();
		/** each zipper's mouth: the hand, and how far along its two lines are, m */
		final List<double[]>				mouths		= new ArrayList<double[]>();
		/** the runs of lines at the seam no zipper fits (zipRun), clipped instead: their hand, and from and to along the track, m */
		final List<double[]>				unfitted	= new ArrayList<double[]>();
		/**
		 * for each hand, the lines of a clipped stretch with no barrier that were grown
		 * out to the seam (target), by how far along they are (to a mm): a side with no
		 * barrier between two of them gets their widths, filling the infield (no hole)
		 */
		final List<java.util.Set<Long>>		grown		= new ArrayList<java.util.Set<Long>>();
		/**
		 * where segment ends must go for the zippers, m along the track: each
		 * segment ending there joined to the one after it (see free), so the two legs
		 * of a seam share their corners with no end the other doesn't have
		 */
		public final List<Double>			joins		= new ArrayList<Double>();
		/** the sides apply gave a zipper's widths: segment name, then |L or |R */
		public final java.util.Set<String>	zipped		= new java.util.HashSet<String>();
		/** for each hand, the segment ends that can be moved or taken out without the track changing (see free), by how far along (to a mm) */
		final List<java.util.Set<Long>>		free		= new ArrayList<java.util.Set<Long>>();
		/** how long a seam's segments may be, m: one step each (see align) */
		double								stepMax		= Double.POSITIVE_INFINITY;
		/** how many zippers need no cuts: their widths are here */
		public int							ready;
		/** the zippers that need no cuts (ready): the hand, and how far along their first and last lines are, m */
		final List<double[]>				finished	= new ArrayList<double[]>();
		/**
		 * those of them whose sides still overlap or leave a hole between them (see
		 * findFlaws): the hand, how far along their first and last lines are,
		 * m, how much overlaps and how big the holes are, m^2, and how far along the worst
		 * of them is, m
		 */
		public final List<double[]>			flawed		= new ArrayList<double[]>();
		/** the hairpins no zipper was found for: the hand, and how far along, m */
		public final List<double[]>			failed		= new ArrayList<double[]>();
		/**
		 * whether no side of the track follows a barrier, so nothing's zipped: where its
		 * sides end isn't known until barriers are added
		 */
		public boolean						noBarriers;
		/** the stretches too long to be a hairpin, not zipped (see TOO_LONG): the hand, and how far along, m */
		public final List<double[]>			tooLong		= new ArrayList<double[]>();
		/**
		 * what the zippers did, a line for each step of each hairpin, for finding out why
		 * one zips as it does (see traceTo): how it was zipped, the seam's corners, what
		 * the Solver turned down and why, the cuts it asked for, and why it gave up
		 */
		public final List<String>			trace		= new ArrayList<String>();
		/** what the zippers worked out, to be drawn for finding out why (see Sketch): the seams' corners, what the Solver turned down and where */
		public final List<Sketch>			sketches	= new ArrayList<Sketch>();

		/**
		 * The zippers found that still need cuts, and aren't failed: in the last round
		 * (noCuts) they're left out, their sides as matched.
		 *
		 * @return each one's hand, and how far along its first and last lines are, m (as regions)
		 */
		public List<double[]> needingCuts()
		{
			List<double[]> left = new ArrayList<double[]>();
			for (double[] r : regions)
			{
				int hand = (int) r[0];
				boolean ready = false, gone = false;
				for (Double along : widths.get(hand).keySet())
					ready |= along >= r[1] - 1e-6 && along <= r[2] + 1e-6;
				for (double[] f : failed)
					gone |= (int) f[0] == hand && Math.abs(f[1] - r[1]) < 1e-6 && Math.abs(f[2] - r[2]) < 1e-6;
				if (!ready && !gone)
					left.add(r);
			}
			return left;
		}
		/**
		 * the zipped stretches with a spiral (a curve whose radius changes along it)
		 * that has to be split into a segment for each of its steps: the hand, and how
		 * far along its first and last lines are, m. An import fits arcs there instead
		 * (TrackFitter.Options.noSpirals)
		 */
		public final List<double[]>			spirals		= new ArrayList<double[]>();

		Result()
		{
			widths.add(new HashMap<Double, Double>());
			widths.add(new HashMap<Double, Double>());
			outer.add(new HashMap<Double, Double>());
			outer.add(new HashMap<Double, Double>());
			walled.add(new HashMap<Double, Boolean>());
			walled.add(new HashMap<Double, Boolean>());
			open.add(new HashMap<Double, BarrierSides.Line>());
			open.add(new HashMap<Double, BarrierSides.Line>());
			openings.add(new java.util.HashSet<Long>());
			openings.add(new java.util.HashSet<Long>());
			grown.add(new java.util.HashSet<Long>());
			grown.add(new java.util.HashSet<Long>());
			free.add(new java.util.HashSet<Long>());
			free.add(new java.util.HashSet<Long>());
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
		result.noBarriers = !anyFollows(plan);
		if (result.noBarriers)
		{
			result.trace.add("no side of the track follows a barrier: nothing zipped (barriers need to be added)");
			return result;
		}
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
		// and where a side steps from one barrier to the next, how wide the wider is there
		List<Map<Long, Double>> steps = new ArrayList<Map<Long, Double>>();
		Map<Segment, BarrierSides.Change>[] changes = changes(plan);
		for (int hand = 0; hand < 2; hand++)
		{
			steps.add(new HashMap<Long, Double>());
			for (int s = 1; s < segments.size(); s++)
			{
				BarrierSides.Change before = changes[hand].get(segments.get(s - 1)), c = changes[hand].get(segments.get(s));
				if (follows(before) && follows(c) && c.step)
					steps.get(hand).put(Math.round(alongStart[s] * 1000), Math.max(before.endWidth, c.startWidth));
			}
		}
		for (int hand = 0; hand < 2; hand++)
			result.free.set(hand, freeEnds(trackContext, segments, alongStart, plan, hand));
		result.stepMax = stepMax(trackContext);
		// each hand's lines, seams, crossings and runs first, then their zippers: an end in
		// one hand's hairpin isn't the other hand's to take out
		List<List<ZLine>> alls = new ArrayList<List<ZLine>>();
		List<List<int[]>> crosseds = new ArrayList<List<int[]>>(), runss = new ArrayList<List<int[]>>();
		for (int hand = 0; hand < 2; hand++)
		{
			alls.add(null);
			crosseds.add(null);
			runss.add(null);
			List<ZLine> all = lines(segments, alongStart, hand);
			if (all.size() < 3)
				continue;
			for (ZLine l : all)
			{
				double rail = crossing(l, barriers);
				l.rail = Double.isNaN(rail) || rail > REACH ? Double.NaN : rail;
				l.opening = l.end && opening(l, barriers);
				l.onBarrier = l.end && onBarrier.get(hand).contains(Math.round(l.along * 1000));
				// where one barrier ends and the next starts on one line (the plan's step): no
				// further than the wider of the two, however far apart their ends are (not on
				// out between them, to a barrier behind)
				Double step = l.end ? steps.get(hand).get(Math.round(l.along * 1000)) : null;
				if (step != null && !(l.rail <= step + STEP_PAST))
				{
					l.rail = step + FACE;
					l.opening = l.stepped = true;
				}
			}
			planned(trackContext, segments, plan, all, hand);
			seams(all, SEAM_STEP);
			alls.set(hand, all);
			List<int[]> crossed = crossings(all);
			crosseds.set(hand, extended(all, crossed));
			List<int[]> zipped = new ArrayList<int[]>();
			for (int[] run : runs(all))
			{
				int i = run[0], j = run[1];
				boolean clipped = false;
				for (int[] r : crossed)
					clipped |= i <= r[1] && r[0] <= j;
				if (clipped)
					continue;
				// (or another part of the track, not a hairpin's other leg: its sides meet halfway as they are)
				if (!hairpin(all, run))
					continue;
				if (tooLong(all, run))
				{
					note(result, hand, all.get(i).along, all.get(j).along, "longer than %.0f m, too long to be a hairpin: not zipped (barriers need to be added between its two parts)", TOO_LONG);
					result.tooLong.add(new double[] { hand, all.get(i).along, all.get(j).along });
					continue;
				}
				zipped.add(run);
			}
			runss.set(hand, zipped);
		}
		for (int hand = 0; hand < 2; hand++)
		{
			List<ZLine> other = alls.get(1 - hand);
			if (other == null)
				continue;
			// the segment ends where the other hand has a hairpin (its seam, or where its sides
			// cross): kept, not taken out to suit this hand's (its corners there would move)
			List<int[]> theirs = new ArrayList<int[]>(crosseds.get(1 - hand));
			theirs.addAll(runss.get(1 - hand));
			for (java.util.Iterator<Long> it = result.free.get(hand).iterator(); it.hasNext();)
			{
				double at = it.next() / 1000.0;
				for (int[] r : theirs)
					if (at >= other.get(r[0]).along - ALIGN_NEAR && at <= other.get(r[1]).along + ALIGN_NEAR)
					{
						it.remove();
						break;
					}
			}
		}
		for (int hand = 0; hand < 2; hand++)
		{
			List<ZLine> all = alls.get(hand);
			if (all == null)
				continue;
			// wherever the sides as the plan has them would overlap: clipped (a hairpin's
			// zipper below only where they wouldn't)
			List<int[]> crossed = crosseds.get(hand);
			for (int[] r : crossed)
				if (!spiralSteps(all, segments, r[0], r[1], hand, result))
					clipRun(all, r[0], r[1], hand, result, barriers, clippedMouth(all, r[0], r[1], hand, result, previous, barriers));
			for (int[] run : runss.get(hand))
				if (!spiralSteps(all, segments, run[0], run[1], hand, result))
				{
					// (one zipRun found no zipper for in a round before: clipped again)
					double[] clipped = previous == null ? null : clippedBefore(previous, hand, all.get(run[0]).along, all.get(run[1]).along);
					if (clipped == null)
						zipRun(trackContext, segments, alongStart, all, run[0], run[1], hand, result, previous, barriers);
					else
					{
						result.unfitted.add(clipped);
						clipRun(all, run[0], run[1], hand, result, barriers, clippedMouth(all, run[0], run[1], hand, result, previous, barriers));
					}
				}
		}
		Collections.sort(result.cuts);
		return result;
	}

	/**
	 * Works out each line's seam (halfway to another part of the inner edge), and which
	 * lines are at it, short of their barriers: not those of a run that no other part
	 * of the inner edge faces squarely (see FACING).
	 *
	 * @param step how far apart along a line its seam is looked for, m
	 */
	private static void seams(List<ZLine> all, double step)
	{
		Edge edge = new Edge(all);
		double[] facing = new double[all.size()];
		for (int k = 0; k < all.size(); k++)
		{
			ZLine l = all.get(k);
			double lim = limit(l);
			double[] s = seam(edge, l, lim, step);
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
	}

	/**
	 * @return whether the run of lines at the seam is a hairpin's: at least half of them
	 *         have the other leg in the run too. Else it's another part of the track:
	 *         its sides meet halfway as they are
	 */
	private static boolean hairpin(List<ZLine> all, int[] run)
	{
		int i = run[0], j = run[1];
		if (j - i < 4)
			return false;
		int own = 0;
		for (int k = i; k <= j; k++)
		{
			ZLine l = all.get(k);
			if (!Double.isNaN(l.aF) && all.get(i).along - 1 <= l.aF && l.aF <= all.get(j).along + 1)
				own++;
		}
		return own * 2 >= j - i + 1;
	}

	/** @return whether the run is too long to be a hairpin (see TOO_LONG) */
	private static boolean tooLong(List<ZLine> all, int[] run)
	{
		return all.get(run[1]).along - all.get(run[0]).along > TOO_LONG;
	}

	/**
	 * The stretches of the track as it is that the zipper gives up on (see TOO_LONG),
	 * for the track checker: two parts of the track beside each other with no barrier
	 * between them, for so long that they're taken for one long hairpin's legs. A side
	 * has a barrier where its own is one you can see: the import gives a side it finds
	 * none for an invisible one (BarrierSides.gapStyle), so that isn't one. A stretch
	 * can have a hairpin zipped in it: the import leaves the rest.
	 *
	 * @param drawn barriers that aren't in the track's sides, in the editor's frame:
	 *            the invisible ones drawn in the 2D view
	 * @return each one's hand (0 left, 1 right), how far along its first and last lines
	 *         are, m, and the segments they're in (their indexes)
	 */
	public static List<double[]> withoutBarriers(TrackContext trackContext, List<BarrierSides.Line> drawn)
	{
		List<double[]> found = new ArrayList<double[]>();
		SegmentVector segments = trackContext.getTrackData().getSegments();
		double[] alongStart = BarrierSides.segmentStarts(segments);
		for (int hand = 0; hand < 2; hand++)
		{
			List<ZLine> all = lines(segments, alongStart, hand);
			if (all.size() < 3)
				continue;
			GameSides.State[] sides = new GameSides.State[segments.size()];
			for (ZLine l : all)
			{
				GameSides.State side = sides[l.seg];
				if (side == null)
					side = sides[l.seg] = GameSides.of(segments.get(l.seg), hand == 1, trackContext);
				l.rail = crossing(l, drawn);
				boolean barrier = side.barrierStyle != null && !side.barrierStyle.equals("no barrier") && !side.barrierStyle.equals(GameSides.INVISIBLE) && side.barrierHeight > 0;
				if (barrier)
				{
					double width = side.sideStartWidth + (side.sideEndWidth - side.sideStartWidth) * l.frac;
					l.rail = Double.isNaN(l.rail) ? width : Math.min(l.rail, width);
				}
			}
			// (nothing to look for without a stretch that long whose sides have no barrier)
			double longest = 0;
			for (int k = 0, from = 0; k < all.size(); k++)
			{
				if (!Double.isNaN(all.get(k).rail) && all.get(k).rail < REACH)
					from = k + 1;
				else
					longest = Math.max(longest, all.get(k).along - all.get(Math.min(from, k)).along);
			}
			if (longest <= TOO_LONG / 2)
				continue;
			seams(all, CHECK_STEP);
			for (int[] run : runs(all))
				if (hairpin(all, run) && tooLong(all, run))
					found.add(new double[] { hand, all.get(run[0]).along, all.get(run[1]).along, all.get(run[0]).seg, all.get(run[1]).seg });
		}
		return found;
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
				// the side just outside a zipper that follows a barrier, where the zipper's
				// last corner isn't on a barrier (an open mouth: the legs meet out in the
				// infield): its own width there, a step. Carried out to that corner, its
				// barrier would end out in the infield, across the other leg's sides.
				if (!inside && follows(c))
				{
					Map<Double, Boolean> walledAt = result.walled.get(hand);
					if (start != null && Boolean.FALSE.equals(flag(walledAt, plan.alongStart[s])))
						start = c.startWidth;
					if (end != null && Boolean.FALSE.equals(flag(walledAt, plan.alongStart[s + 1])))
						end = c.endWidth;
				}
				// (a side with no barrier with an end whose line was grown out to the seam: the
				// zipper's widths, so the infield is filled; its other end's at most its barrier)
				java.util.Set<Long> grown = result.grown.get(hand);
				boolean filled = inside && (grown.contains(Math.round(plan.alongStart[s] * 1000)) || grown.contains(Math.round(plan.alongStart[s + 1] * 1000)));
				// (and one between two sides in the zipper too, its corners theirs: kept to its
				// own width it would leave a hole between them, out in the infield)
				filled |= inside && s > 0 && s + 2 < plan.alongStart.length && width(widths, plan.alongStart[s - 1]) != null
					&& width(widths, plan.alongStart[s + 2]) != null;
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
				result.zipped.add(segment.getName() + (hand == 1 ? "|R" : "|L"));
				// its widths paired with the other leg's: straight between them (one just
				// outside, with only an end in the zipper, keeps its curve along its barrier)
				if (inside || !c.spline)
				{
					c.spline = false;
					c.startTangent = c.endTangent = Double.NaN;
				}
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
					{
						c.style = none;
						// but where its edge is the infield's: the barrier it runs along, or as a
						// side with none beside it has, so cars don't leave it there and the
						// terrain meets it
						for (Map.Entry<Double, BarrierSides.Line> e : result.open.get(hand).entrySet())
							if (Math.abs(e.getKey() - plan.alongStart[s]) < 0.01)
							{
								BarrierSides.Line along = e.getValue();
								c.style = along == null ? BarrierSides.gapStyle(trackContext) : along.style;
								if (along != null && !Double.isNaN(along.height))
									c.height = along.height;
							}
					}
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

	/** @return whether any side of the track follows a barrier */
	private static boolean anyFollows(BarrierSides.Plan plan)
	{
		for (BarrierSides.Change c : plan.changes)
			if (follows(c))
				return true;
		return false;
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

	// ------------------------------------------------------------------ what they did

	/** Adds a line to the result's trace: the hairpin (its hand, and how far along it is), then what, as String.format has it */
	private static void note(Result result, int hand, double from, double to, String what, Object... args)
	{
		result.trace.add(String.format(java.util.Locale.US, "%s %.2f-%.2f m: ", hand == 1 ? "right" : "left", from, to) + String.format(java.util.Locale.US, what, args));
	}

	/** @return false, for align, with why it gave the hairpin no seam in the trace (its sides left as clipped) */
	private static boolean noSeam(Result result, int hand, double from, double to, String why)
	{
		note(result, hand, from, to, "no seam: %s", why);
		return false;
	}

	/** @return the points round, closed (the first again at the end) */
	private static double[][] ring(double[][] q)
	{
		double[][] r = Arrays.copyOf(q, q.length + 1);
		r[q.length] = q[0];
		return r;
	}

	/** @return how many, and what (with an s for more than one) */
	private static String count(int n, String what)
	{
		return n + " " + what + (n == 1 ? "" : "s");
	}

	/** @return where along the track, m: the first few, and how many more */
	private static String places(List<Double> along)
	{
		List<String> out = new ArrayList<String>();
		for (int k = 0; k < along.size() && k < 8; k++)
			out.add(String.format(java.util.Locale.US, "%.2f", along.get(k)));
		if (along.size() > 8)
			out.add("and " + (along.size() - 8) + " more");
		return along.isEmpty() ? "-" : String.join(", ", out);
	}

	/**
	 * Writes what the zippers did (the result's trace), after a heading, at the end of a
	 * file: the import does each round when run with -Dtrackeditor.zipperTrace=file, so
	 * how a hairpin came to be zipped as it is (or not) can be followed round by round.
	 *
	 * @param file the file; null for none: nothing written
	 */
	public static void traceTo(String file, String heading, Result result)
	{
		if (file == null || file.isEmpty())
			return;
		List<String> out = new ArrayList<String>();
		out.add(heading + ": " + count(result.cuts.size(), "cut") + ", " + count(result.joins.size(), "join") + ", " + count(result.regions.size(), "zipper") + ", " + result.ready
			+ " ready, " + result.failed.size() + " failed"
			+ (result.tooLong.isEmpty() ? "" : ", " + result.tooLong.size() + " too long"));
		for (String line : result.trace)
			out.add("  " + line);
		try
		{
			java.nio.file.Files.write(java.nio.file.Paths.get(file), out, java.nio.charset.StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE,
				java.nio.file.StandardOpenOption.APPEND);
		}
		catch (java.io.IOException e)
		{
			System.err.println("The zippers' trace couldn't be written to " + file + ": " + e.getMessage());
		}
	}

	// ------------------------------------------------------------------ the lines

	/**
	 * A spiral (a curve whose radius changes) can only be split where its steps meet
	 * without the road moving (SegmentSplitter), and the zipper needs segment ends
	 * anywhere: one in the lines i to j is cut where each of its steps ends first,
	 * which leaves an arc for each step, the road where it was; the zipper then works
	 * on those.
	 *
	 * @return whether there was one (its cuts in the result)
	 */
	private static boolean spiralSteps(List<ZLine> all, SegmentVector segments, int i, int j, int hand, Result result)
	{
		boolean any = false;
		for (int k = i; k <= j; k++)
		{
			ZLine l = all.get(k);
			if (l.end || l.added || l.seg < 0 || l.seg >= segments.size() || !(segments.get(l.seg) instanceof Curve))
				continue;
			Curve curve = (Curve) segments.get(l.seg);
			if (curve.getValidRadiusEnd() != curve.getRadiusStart())
			{
				result.cuts.add(l.along);
				any = true;
			}
		}
		if (any)
		{
			result.spirals.add(new double[] { hand, all.get(i).along, all.get(j).along });
			note(result, hand, all.get(i).along, all.get(j).along, "a spiral in it: cut where its steps end first (a spiral can only be split there)");
		}
		if (any && result.noCuts)
			result.failed.add(new double[] { hand, all.get(i).along, all.get(j).along });
		return any;
	}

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
				along += Segment.stepLength(p, k * stride);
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
						// (no nearer than it is across or along: past limit, or no nearer than the
						// best, it's left out without hypot, which is slow)
						double ax = Math.abs(e[0] - x), ay = Math.abs(e[1] - y);
						if (ax > limit || ay > limit || best != null && (ax >= best[0] || ay >= best[0]))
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
	private static double[] seam(Edge edge, ZLine l, double lim, double step)
	{
		double s = 0.05;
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
	private static void clipRun(List<ZLine> all, int i, int j, int hand, Result result, List<BarrierSides.Line> barriers, ZLine[] mouth)
	{
		// a hairpin's: out to its mouth (see clippedMouth), its two lines in it
		if (mouth != null)
		{
			while (j + 1 < all.size() && all.get(j + 1).along <= mouth[1].along + 1e-9)
				j++;
			while (i > 0 && all.get(i - 1).along >= mouth[0].along - 1e-9)
				i--;
		}
		// past a mouth's line out to its own barrier: the lines out to the end of the side
		// following it (see clippedMouth), each out to its barrier
		double lo = mouth == null ? 0 : mouth[0].along, hi = mouth == null ? 0 : mouth[1].along;
		if (mouth != null)
			for (double[] m : result.mouths)
				if (m[0] == hand && m[1] == mouth[0].along && m[2] == mouth[1].along && m.length > 4)
				{
					// (as far as the mouth's lines at least: they move a little as segments are split)
					lo = Math.min(m[3], mouth[0].along);
					hi = Math.max(m[4], mouth[1].along);
				}
		while (mouth != null && i > 0 && all.get(i - 1).along >= lo - 1e-9)
			i--;
		while (mouth != null && j + 1 < all.size() && all.get(j + 1).along <= hi + 1e-9)
			j++;
		List<ZLine> run = new ArrayList<ZLine>(all.subList(i, j + 1));
		if (mouth != null)
		{
			for (ZLine m : mouth)
				if (!run.contains(m))
					run.add(m);
			Collections.sort(run, ALONG);
			for (int k = run.size() - 1; k >= 0; k--)
				if (run.get(k).along < lo - 1e-9 || run.get(k).along > hi + 1e-9)
					run.remove(k);
		}
		int n = run.size();
		// how far out each line goes: target, but a line with no barrier and no seam of its
		// own between lines at the seam (at an apex, pointing at the curve's centre: the
		// other leg isn't straight out) as far as it goes before it meets another side
		double[] targets = new double[n];
		// a line with no barrier and no seam anywhere near: out to another side only when
		// it meets one (at a sharp corner's apex, pointing into the infield the other leg's
		// sides reach across), else as planned (into the open)
		boolean[] probe = new boolean[n];
		for (int k = 0; k < n; k++)
		{
			targets[k] = target(run.get(k));
			ZLine l = run.get(k);
			if (Double.isNaN(l.rail) && !l.atSeam && seamWithin(run, k, -1) && seamWithin(run, k, 1))
				targets[k] = REACH;
			else if (Double.isNaN(l.rail) && !l.atSeam && !l.mouth)
			{
				targets[k] = REACH;
				probe[k] = true;
			}
		}
		// the mouth's two lines: out to the corner they share on the barrier
		for (int k = 0; k < n; k++)
			if (run.get(k).mouth)
				targets[k] = run.get(k).seam;
		double[] w = new double[n];
		for (int k = 0; k < n; k++)
			w[k] = run.get(k).mouth ? targets[k] : Math.min(targets[k], target(run.get(k)));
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
				double h = hit(run, w, m, target);
				// (a probe that meets nothing stays as planned)
				if (probe[m] && !(h < target))
					continue;
				double t = Math.min(target, h);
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
		// the seam between the two legs: their corners shared, one segment end on each
		// leg for each (see align); the steps there no ends of their own
		boolean[] seamed = new boolean[n];
		note(result, hand, run.get(0).along, run.get(n - 1).along, "the sides as planned cross: clipped%s", mouth == null ? "" : String.format(java.util.Locale.US,
			" out to its mouth %.2f/%.2f", mouth[0].along, mouth[1].along));
		int cutsBefore = result.cuts.size();
		boolean cut = align(run, w, mouth, hand, result, seamed);
		if (!cut)
			cut = mend(run, w, seamed, hand, result);
		List<Double> own = new ArrayList<Double>();
		for (int k = 0; k < n; k++)
		{
			ZLine l = run.get(k);
			if (!seamed[k] && (!l.end || l.added))
			{
				result.cuts.add(l.along);
				own.add(l.along);
				cut = true;
			}
		}
		if (!own.isEmpty())
			note(result, hand, run.get(0).along, run.get(n - 1).along, "%s outside the seam (a step's end, or a mouth's line): %s", count(own.size(), "cut"), places(own));
		result.regions.add(new double[] { hand, run.get(0).along, run.get(n - 1).along });
		if (cut)
		{
			if (result.noCuts)
			{
				result.failed.add(new double[] { hand, run.get(0).along, run.get(n - 1).along });
				note(result, hand, run.get(0).along, run.get(n - 1).along, "left out: it still needs %d cut%s in the last round", result.cuts.size() - cutsBefore,
					result.cuts.size() - cutsBefore == 1 ? "" : "s");
			}
			return;
		}
		result.ready++;
		result.finished.add(new double[] { hand, run.get(0).along, run.get(n - 1).along });
		// no side past its step's curve's center, where the step's two lines meet (the
		// game would fold it over): where a hairpin's tip is one arc, its sides' corners
		// would all be there
		shortOfCenters(run, w, 0, n - 1);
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
				// (a mouth's line too: past its barrier to the corner it shares, or a
				// hairpin's out to where its seam meets the barrier)
				|| closed[k] || l.mouth
				// (and one past it out to its barrier: along the barrier to the side following it)
				|| mouth != null && (l.along < mouth[0].along - 1e-9 || l.along > mouth[1].along + 1e-9))
				result.grown.get(hand).add(Math.round(l.along * 1000));
		}
		openEdges(all, run, w, barriers, result.open.get(hand));
		outside(all, new Object[] { run.get(0), w[0] }, false, result.outer.get(hand));
		outside(all, new Object[] { run.get(n - 1), w[n - 1] }, true, result.outer.get(hand));
	}

	/** how far past a side's outer edge it's looked at for another side, m */
	private static final double	EDGE_PAST	= 0.25;
	/** how many places along a side's outer edge are looked at */
	private static final int	EDGE_PLACES	= 9;

	/**
	 * Finds the sides of a finished zipper whose outer edge, half of it or more, no
	 * other side is beyond: not the seam's, but where the legs' sides end at the mouth or
	 * out in the infield.
	 *
	 * @param open for each of them, by where it starts, the barrier it runs along (null: none)
	 */
	private static void openEdges(List<ZLine> all, List<ZLine> run, double[] w, List<BarrierSides.Line> barriers, Map<Double, BarrierSides.Line> open)
	{
		// the zipper's sides, and those of the rest of the track as planned
		List<Path2D.Double> sides = new ArrayList<Path2D.Double>();
		int n = run.size();
		for (int k = 0; k + 1 < n; k++)
			sides.add(path(new double[][] { run.get(k).base, run.get(k + 1).base, corner(run.get(k + 1), w[k + 1]), corner(run.get(k), w[k]) }));
		for (int k = 0; k + 1 < all.size(); k++)
			if (all.get(k + 1).along <= run.get(0).along + 1e-9 || all.get(k).along >= run.get(n - 1).along - 1e-9)
			{
				double[][] side = plannedSide(all, k, false);
				if (side != null)
					sides.add(path(side));
			}
		for (int k = 0; k + 1 < n; k++)
		{
			double[] p = corner(run.get(k), w[k]), q = corner(run.get(k + 1), w[k + 1]), b = run.get(k).base;
			double length = dist(p, q);
			if (length < 2 * EDGE_PAST)
				continue;
			double x = -(q[1] - p[1]) / length * EDGE_PAST, y = (q[0] - p[0]) / length * EDGE_PAST;
			if ((p[0] - b[0]) * x + (p[1] - b[1]) * y < 0)
			{
				x = -x;
				y = -y;
			}
			int clear = 0;
			for (int i = 0; i < EDGE_PLACES; i++)
			{
				double f = (i + 0.5) / EDGE_PLACES, px = p[0] + (q[0] - p[0]) * f + x, py = p[1] + (q[1] - p[1]) * f + y;
				boolean covered = false;
				for (int m = 0; m < sides.size() && !covered; m++)
					covered = m != k && sides.get(m).contains(px, py);
				if (!covered)
					clear++;
			}
			if (2 * clear >= EDGE_PLACES)
				open.put(run.get(k).along, alongside(p, q, barriers));
		}
	}

	/** @return the barrier an edge runs along, no further than ON_BARRIER from it from end to end; null when there's none */
	private static BarrierSides.Line alongside(double[] p, double[] q, List<BarrierSides.Line> barriers)
	{
		BarrierSides.Line best = null;
		double least = ON_BARRIER;
		for (BarrierSides.Line line : barriers)
		{
			List<BarrierSides.Line> one = java.util.Collections.singletonList(line);
			double far = 0;
			for (int i = 0; i <= 4 && far <= least; i++)
				far = Math.max(far, nearest(new double[] { p[0] + (q[0] - p[0]) * i / 4, p[1] + (q[1] - p[1]) * i / 4 }, one));
			if (far <= least)
			{
				least = far;
				best = line;
			}
		}
		return best;
	}

	/** how near two lines' ends are to be to where the two meet to share that corner, m */
	private static final double	MEETS		= 0.03;
	/** how much of the ground inside two lines that share a corner may be left or covered twice, m^2 (more: zipped again) */
	private static final double	MEND		= 0.05;

	/**
	 * Zips again what's left of a stretch: inside two lines that share a corner, where
	 * the sides overlap or leave a hole, as a nose is (see Nose), from the nearest two
	 * such lines round it that it can be. That's a bend whose legs don't face each other,
	 * with no seam, where each line ended where it first met another, and a nose the
	 * innermost corner of the seam is too near.
	 *
	 * @param widths the lines' widths, changed
	 * @param inSeam which lines are the seam's: no segment between two is split (align would
	 *        join it again)
	 * @return whether it needs segments split first (added to the result)
	 */
	private static boolean mend(List<ZLine> all, double[] widths, boolean[] inSeam, int hand, Result result)
	{
		// (not a step inside one of the seam's segments: it has no width of its own)
		List<ZLine> run = new ArrayList<ZLine>();
		List<Integer> at = new ArrayList<Integer>();
		for (int k = 0; k < all.size(); k++)
			if (!inSeam[k] || all.get(k).end && !all.get(k).added)
			{
				run.add(all.get(k));
				at.add(k);
			}
		int n = run.size();
		double[] w = new double[n];
		boolean[] seamed = new boolean[n];
		for (int k = 0; k < n; k++)
		{
			w[k] = widths[at.get(k)];
			seamed[k] = inSeam[at.get(k)];
		}
		java.util.Set<Long> tried = new java.util.HashSet<Long>();
		for (boolean again = true; again;)
		{
			again = false;
			for (int apart = 2; apart < n && apart < NOSE_LINES && !again; apart++)
				for (int a = 0; a + apart < n && !again; a++)
				{
					int b = a + apart;
					double[] x = meet(run.get(a), run.get(b));
					if (x == null || Math.abs(x[2] - w[a]) > MEETS || Math.abs(x[3] - w[b]) > MEETS || !tried.add((long) a * n + b))
						continue;
					double before = left(run, w, a, b);
					if (!(before > MEND))
						continue;
					Nose zip = Nose.zip(run.subList(a, b + 1), x[2], x[3], !result.noCuts);
					boolean seam = false;
					for (int k = a; zip != null && k < b; k++)
						for (double cut : zip.cutsAt)
							seam |= seamed[k] && seamed[k + 1] && cut > run.get(k).along && cut < run.get(k + 1).along;
					if (seam)
						zip = Nose.zip(run.subList(a, b + 1), x[2], x[3], false);
					if (zip == null)
						continue;
					if (!zip.cutsAt.isEmpty())
					{
						result.cuts.addAll(zip.cutsAt);
						note(result, hand, run.get(0).along, run.get(n - 1).along, "zipped again inside %.2f/%.2f, %s: %s", run.get(a).along, run.get(b).along,
							count(zip.cutsAt.size(), "cut"), places(zip.cutsAt));
						return true;
					}
					double[] mended = w.clone();
					boolean past = false;
					for (int k = a; k <= b; k++)
					{
						ZLine l = run.get(k);
						mended[k] = zip.widths[k - a];
						// (none past its barrier)
						past |= k > a && k < b && !Double.isNaN(l.rail) && mended[k] > Math.max(w[k], target(l)) + GROWN;
					}
					double after = past ? before : left(run, mended, a, b);
					if (!(after < before / 2))
						continue;
					for (int k = a; k <= b; k++)
						if (Math.abs(mended[k] - w[k]) > 1e-9)
						{
							w[k] = widths[at.get(k)] = mended[k];
							result.grown.get(hand).add(Math.round(run.get(k).along * 1000));
						}
					note(result, hand, run.get(0).along, run.get(n - 1).along, "zipped again inside %.2f/%.2f: %.2f m2 left or covered twice, %.2f before", run.get(a).along,
						run.get(b).along, after, before);
					again = true;
				}
		}
		return false;
	}

	/** Ends the sides between two lines of a run a little short of their curves' centers */
	private static void shortOfCenters(List<ZLine> run, double[] w, int a, int b)
	{
		for (int k = a; k < b; k++)
		{
			double[] x = meet(run.get(k), run.get(k + 1));
			if (x == null || !(x[2] > TIP_SHORT) || !(x[3] > TIP_SHORT))
				continue;
			w[k] = Math.min(w[k], x[2] - TIP_SHORT);
			w[k + 1] = Math.min(w[k + 1], x[3] - TIP_SHORT);
		}
	}

	/** @return how much the sides between two lines of a run overlap and leave between them, m^2 */
	private static double left(List<ZLine> run, double[] widths, int a, int b)
	{
		// (as they'll be ended)
		double[] w = widths.clone();
		shortOfCenters(run, w, a, b);
		List<double[][]> sides = new ArrayList<double[][]>();
		for (int k = a; k < b; k++)
			sides.add(new double[][] { run.get(k).base, run.get(k + 1).base, corner(run.get(k + 1), w[k + 1]), corner(run.get(k), w[k]) });
		double sum = 0;
		Area all = new Area();
		for (double[][] q : sides)
		{
			Area one = new Area(path(q));
			sum += area(one);
			all.add(one);
		}
		double covered = area(all);
		// (all of it: round their lines' inner ends, out to the corner)
		double[][] ring = new double[b - a + 2][];
		for (int k = a; k <= b; k++)
			ring[k - a] = run.get(k).base;
		ring[b - a + 1] = corner(run.get(a), w[a]);
		Area whole = new Area(path(ring));
		whole.subtract(all);
		return sum - covered + area(whole);
	}

	/** how far apart along the track a line's two legs have to be to face each other across the seam, m */
	private static final double	FACING_APART	= 20;
	/** how near along the track the line a seam point faces and the line through it on the other leg are, for the two legs to face each other there, m */
	private static final double	AGREE		= 2;
	/** how far from a seam's corner its two lines may meet to end there, m: further, they're nearly one line, and it's the corner */
	private static final double	PARALLEL_OFF	= 0.5;
	/** how near a segment end is to where a seam's corner is for it to be that corner's, m (more than the import's SAME_CUT) */
	private static final double	ALIGN_NEAR	= 0.05;
	/**
	 * how far short of where a line round a seam's apex meets the line beside it it ends,
	 * m: as far short of a curve's centre as RoadSurface.capSidesAtCentres leaves a side,
	 * so it leaves these corners where they are
	 */
	private static final double	TIP_SHORT	= RoadSurface.SIDE_CENTRE_GAP;
	/** of a seam's segments' length, at most: under the steps' length (stepMax), each is one step */
	private static final double	ALIGN_STEP	= 0.95;

	/** a corner the seam's two legs share: where on each, m along the track, and where it is */
	private static final class Corner
	{
		double		a, b;
		double[]	p;
		/** which leg's segment end that can't move it's at: 0 the first leg's (a), 1 the second's (b), -1 neither (the seam's ends, or added between) */
		int			fixed	= -1;

		Corner(double a, double b, double[] p)
		{
			this.a = a;
			this.b = b;
			this.p = p;
		}
	}

	/** an overlap of the sides beyond a clipped stretch with its own smaller than this doesn't make it longer, m^2 */
	private static final double	BEYOND			= 0.5;
	/** how far beyond a clipped stretch its own sides may reach over others, m along the track */
	private static final double	BEYOND_REACH	= 100;

	/**
	 * The stretches whose sides as planned cross, each on out to where the sides beyond
	 * it don't overlap its own: clipped (its lines with no barrier out to the seam) up to
	 * its own ends only, they'd be left across it.
	 */
	private static List<int[]> extended(List<ZLine> all, List<int[]> crossed)
	{
		List<int[]> out = new ArrayList<int[]>();
		for (int c = 0; c < crossed.size(); c++)
		{
			int i = crossed.get(c)[0], j = crossed.get(c)[1];
			int from = c == 0 ? 0 : out.get(c - 1)[1] + 1, to = c + 1 < crossed.size() ? crossed.get(c + 1)[0] - 1 : all.size() - 1;
			for (boolean more = true; more;)
			{
				more = false;
				for (int end = 0; end < 2; end++)
				{
					int far = -1;
					for (int k = end == 0 ? i - 1 : j; end == 0 ? k >= from && all.get(i).along - all.get(k).along < BEYOND_REACH
						: k + 1 <= to && all.get(k + 1).along - all.get(j).along < BEYOND_REACH; k += end == 0 ? -1 : 1)
					{
						double[][] side = plannedSide(all, k, false);
						if (side == null)
							continue;
						for (int m = i; m < j; m++)
							if (Math.abs(m - k) > 1 && over(side, plannedSide(all, m, true)) > BEYOND)
							{
								far = k;
								break;
							}
					}
					if (far < 0)
						continue;
					int a = end == 0 ? far : i, b = end == 0 ? j : far + 1;
					while (end == 0 && a > from && !all.get(a).end)
						a--;
					while (end == 1 && b < to && !all.get(b).end)
						b++;
					if (all.get(b).along - all.get(a).along > TOO_LONG)
						continue;
					more |= a < i || b > j;
					i = a;
					j = b;
				}
			}
			out.add(new int[] { i, j });
		}
		return out;
	}

	/** @return the side between line k and the next, as planned, or (clipped) with those with no barrier out to the seam */
	private static double[][] plannedSide(List<ZLine> all, int k, boolean clipped)
	{
		double[] w = new double[2];
		for (int e = 0; e < 2; e++)
		{
			ZLine l = all.get(k + e);
			w[e] = clipped && l.atSeam ? l.seam : l.planned;
			if (Double.isNaN(w[e]))
				return null;
		}
		ZLine a = all.get(k), b = all.get(k + 1);
		return new double[][] { a.base, b.base, corner(b, w[1]), corner(a, w[0]) };
	}

	private static double over(double[][] p, double[][] q)
	{
		if (q == null)
			return 0;
		Path2D pp = path(p), qp = path(q);
		if (!pp.getBounds2D().intersects(qp.getBounds2D()))
			return 0;
		Area both = new Area(pp);
		both.intersect(new Area(qp));
		return both.isEmpty() ? 0 : area(both);
	}

	/** @return the run's segment end at a point along the track, null when there's none */
	private static ZLine endNear(List<ZLine> run, double along)
	{
		ZLine near = null;
		for (ZLine l : run)
			if (l.end && !l.added && Math.abs(l.along - along) <= ALIGN_NEAR && (near == null || Math.abs(l.along - along) < Math.abs(near.along - along)))
				near = l;
		return near;
	}

	/**
	 * Where one leg's own barrier starts just past the seam's outermost corner, and the
	 * other leg's lines go out to it: the ground between the corner and where it starts is
	 * reached by neither leg, a hole there. The other leg's line through its start goes
	 * out to it instead, the seam from the corner inside that line, and the leg's lines
	 * from there to its barrier no further than the edge between the two.
	 * (That line outside the corner already: the seam as it is.)
	 */
	private static final class Wall
	{
		/** the seam's outermost corner */
		Corner	outer;
		/** the first line of the leg that ends at its barrier, and where */
		ZLine	at;
		double[]	start;
		/** where the other leg's line through it is, m along the track */
		double	across;
		/** whether the barrier is the first leg's */
		boolean	first;

		static Wall past(List<ZLine> legA, List<ZLine> legB, Corner outer)
		{
			for (int side = 0; side < 2; side++)
			{
				List<ZLine> own = new ArrayList<ZLine>(side == 0 ? legB : legA), other = new ArrayList<ZLine>(side == 0 ? legA : legB);
				// (each from inside, by the apex, out)
				if (side == 0)
					Collections.reverse(other);
				else
					Collections.reverse(own);
				double at = side == 0 ? outer.b : outer.a, across = side == 0 ? outer.a : outer.b;
				Wall w = new Wall();
				w.first = side == 1;
				for (ZLine l : own)
					if (w.at == null && l.end && !l.added && !l.atSeam && out(l.along, at, side == 0) > ALIGN_NEAR)
						w.at = l;
				if (w.at == null || Double.isNaN(w.at.rail) || out(w.at.along, at, side == 0) > WALL_NEAR)
					continue;
				w.start = corner(w.at, target(w.at));
				// the other leg's first line past the corner goes out to that barrier (further along it
				// than the stretch goes, maybe)
				ZLine past = null;
				for (ZLine l : other)
					if (past == null && l.end && !l.added && out(l.along, across, side == 1) > ALIGN_NEAR)
						past = l;
				if (past == null || !past.atSeam || Double.isNaN(past.rail) || !(past.rail > past.seam))
					continue;
				double[] hit = corner(past, past.rail);
				ZLine there = through(own, hit);
				if (there != null && (!(out(there.along, w.at.along, side == 0) > -ALIGN_NEAR) || Math.abs(dist(there.base, hit) - there.rail) > WALL_SAME))
					continue;
				ZLine a = through(other, w.start);
				if (a == null)
					continue;
				w.across = a.along;
				// (outside the corner: the seam as it is)
				if (out(a.along, across, side == 1) > WALL_INSIDE)
				{
					w.outer = outer;
					return w;
				}
				// the seam from the first line inside that one
				for (ZLine l : other)
				{
					if (!l.end || l.added || !l.atSeam || !(out(l.along, w.across, side == 1) < -WALL_INSIDE))
						continue;
					double[] p = corner(l, l.seam);
					ZLine o = through(own, p);
					if (o != null && Math.abs(o.along - l.aF) <= AGREE)
						w.outer = side == 0 ? new Corner(l.along, o.along, p) : new Corner(o.along, l.along, p);
				}
				if (w.outer != null)
					return w;
			}
			return null;
		}

		/** @return how much further out than from along is, on the second leg (up) or the first, m */
		private static double out(double along, double from, boolean up)
		{
			return up ? along - from : from - along;
		}

		/** @return where a line of the other leg meets the leg's own sides' edge along its barrier, null when it doesn't */
		private double[] edge(List<ZLine> run, ZLine l)
		{
			ZLine last = null;
			for (ZLine o : run)
			{
				if (!o.end || o.added || !(first ? o.along <= at.along + ALIGN_NEAR : o.along >= at.along - ALIGN_NEAR))
					continue;
				if (last != null && !last.atSeam && !o.atSeam && !Double.isNaN(last.rail) && !Double.isNaN(o.rail))
				{
					double[] x = crossing(l, corner(last, target(last)), corner(o, target(o)));
					if (x != null)
						return x;
				}
				last = o;
			}
			return null;
		}

		/** Gives the lines between the outermost corner and the barrier their widths */
		void close(List<ZLine> run, double[] w, boolean[] locked, java.util.Set<Long> grown)
		{
			for (int k = 0; k < run.size(); k++)
			{
				ZLine l = run.get(k);
				boolean own = first ? l.along < outer.a - ALIGN_NEAR && l.along > at.along + ALIGN_NEAR : l.along > outer.b + ALIGN_NEAR && l.along < at.along - ALIGN_NEAR;
				double beyond = first ? l.along - across : across - l.along;
				double[] x = null;
				// (the other leg's between the corner and its line out to the start too)
				boolean inside = beyond < -ALIGN_NEAR && (first ? l.along > outer.b + ALIGN_NEAR : l.along < outer.a - ALIGN_NEAR);
				if (own || inside)
					x = crossing(l, outer.p, start);
				else if (Math.abs(beyond) <= ALIGN_NEAR)
					x = start;
				else if (beyond > 0 && l.atSeam && l.rail > l.seam && (first ? l.along > outer.b : l.along < outer.a))
				{
					w[k] = target(l);
					// (the same barrier as the leg's own sides end at, which run straight from
					// one line's to the next: out to that edge, so there's no slit between)
					double[] edge = edge(run, l);
					if (edge == null || Math.abs(dist(l.base, edge) - w[k]) > WALL_SLIT)
						continue;
					x = edge;
				}
				if (x == null)
					continue;
				w[k] = dist(l.base, x);
				locked[k] = true;
				grown.add(Math.round(l.along * 1000));
			}
			int k = run.indexOf(at);
			if (k >= 0)
				w[k] = target(at);
		}
	}

	/** how far past the seam's outermost corner a leg's own barrier starts at most, m along the track */
	private static final double	WALL_NEAR	= 10;
	/** how near a line's barrier is to be to another leg's to be the same one, m */
	private static final double	WALL_SAME	= 1;
	/** a slit between the two legs' sides along a barrier up to this wide is closed, m */
	private static final double	WALL_SLIT	= 6;
	/** how far inside the line out to a barrier's start the seam's outermost corner is at least, m along the track */
	private static final double	WALL_INSIDE	= 1;

	/** @return whether the line across from one that faces the other leg faces it too: no barrier stops it before the seam */
	private static boolean facesBack(List<ZLine> run, ZLine l)
	{
		ZLine near = null;
		for (ZLine m : run)
			if (near == null || Math.abs(m.along - l.aF) < Math.abs(near.along - l.aF))
				near = m;
		return near != null && near != l && near.atSeam;
	}

	/** @return how far out along a leg from along its lines face the other leg with no barrier before the seam: up to its first segment end that stops at one */
	private static double reached(List<ZLine> leg, double from, boolean up)
	{
		double last = from;
		for (int i = 0; i < leg.size(); i++)
		{
			ZLine l = leg.get(up ? i : leg.size() - 1 - i);
			if (up ? l.along < from - 1e-9 : l.along > from + 1e-9)
				continue;
			if (l.end && !l.atSeam && !Double.isNaN(l.rail))
				break;
			last = l.along;
		}
		return last;
	}

	/** how near along each leg two corners at ends that can't move, one on each leg, are to be one corner, m */
	private static final double	MERGE_NEAR	= 0.25;

	/**
	 * @param corners sorted along the first leg
	 * @return them with each pair of corners at ends that can't move, one on each leg,
	 *         within MERGE_NEAR of each other along both legs, made one: at the first
	 *         leg's end and the second's, the corner between their two points
	 */
	private static List<Corner> mergeFixed(List<Corner> corners)
	{
		List<Corner> merged = new ArrayList<Corner>();
		for (int k = 0; k < corners.size(); k++)
		{
			Corner c = corners.get(k);
			Corner d = k + 1 < corners.size() ? corners.get(k + 1) : null;
			if (d != null && c.fixed >= 0 && d.fixed >= 0 && c.fixed != d.fixed && Math.abs(c.a - d.a) <= MERGE_NEAR && Math.abs(c.b - d.b) <= MERGE_NEAR)
			{
				Corner onA = c.fixed == 0 ? c : d, onB = c.fixed == 0 ? d : c;
				Corner one = new Corner(onA.a, onB.b, new double[] { (c.p[0] + d.p[0]) / 2, (c.p[1] + d.p[1]) / 2 });
				merged.add(one);
				k++;
				continue;
			}
			merged.add(c);
		}
		return merged;
	}

	/**
	 * @param at where a seam's corners are along one of its legs, m
	 * @param ends the leg's segment ends
	 * @param free those that can be moved or taken out, mm along the track
	 * @return for each corner the end that's its own: the nearest within ALIGN_NEAR, each
	 *         end one corner's, else the nearest left that can't move within MERGE_NEAR (a
	 *         cut beside it would move the corner onto it, the cut joined again, and so on,
	 *         the zipper never settling); null for none, a cut needed there
	 */
	static ZLine[] endsAt(double[] at, List<ZLine> ends, java.util.Set<Long> free)
	{
		ZLine[] theirs = new ZLine[at.length];
		java.util.Set<ZLine> used = java.util.Collections.newSetFromMap(new IdentityHashMap<ZLine, Boolean>());
		for (int pass = 0; pass < 2; pass++)
			for (int c = 0; c < at.length; c++)
			{
				if (theirs[c] != null)
					continue;
				for (ZLine l : ends)
				{
					double off = Math.abs(l.along - at[c]);
					if (!used.contains(l) && off <= (pass == 0 ? ALIGN_NEAR : MERGE_NEAR) && (pass == 0 || !free.contains(Math.round(l.along * 1000)))
						&& (theirs[c] == null || off < Math.abs(theirs[c].along - at[c])))
						theirs[c] = l;
				}
				if (theirs[c] != null)
					used.add(theirs[c]);
			}
		return theirs;
	}

	/**
	 * The seam between a clipped stretch's two legs, where they face each other: one
	 * set of corners on it, each a segment end on both legs, so the two sides share
	 * the seam's every corner (no hole between them, no overlap, no corner of one in
	 * the middle of the other's edge). Its corners: its two ends (the mouth's, and
	 * the innermost line facing the other leg's), every segment end on either leg that
	 * can't move (see free: its partner on the other leg through it), and between those,
	 * evenly, as few as keep each of the segments on both legs less than one step long
	 * (ALIGN_STEP: a step's corners would be another leg's T joint). Each leg then has
	 * an end at each: one already there (ALIGN_NEAR), one that can move put there, a
	 * cut where it has none (moved: cut, and the old end joined); its ends that aren't
	 * corners joined to the segment after them. All of it is from the road and the
	 * ends that can't move, so importing again puts the corners where they are.
	 *
	 * @param seamed set to which lines are the seam's (theirs no cuts of their own)
	 * @return whether it needs cuts or joins (added to the result); else the corners'
	 *         lines given the widths out to where each pair meets
	 */
	private static boolean align(List<ZLine> run, double[] w, ZLine[] mouth, int hand, Result result, boolean[] seamed)
	{
		int n = run.size();
		double lo = run.get(0).along, hi = run.get(n - 1).along;
		int cutsBefore = result.cuts.size(), joinsBefore = result.joins.size();
		// the lines facing the other leg: before the apex, the other leg after it
		double aIn = Double.NEGATIVE_INFINITY, aOut = Double.POSITIVE_INFINITY, bIn = Double.POSITIVE_INFINITY, bOut = Double.NEGATIVE_INFINITY;
		ZLine inA = null, inB = null, outA = null, outB = null;
		for (ZLine l : run)
		{
			if (!l.atSeam || Double.isNaN(l.aF) || l.aF < lo - 1 || l.aF > hi + 1 || Math.abs(l.aF - l.along) <= FACING_APART)
				continue;
			if (l.aF > l.along)
			{
				if (l.along > aIn)
				{
					aIn = l.along;
					inA = l;
				}
				if (l.along < aOut)
				{
					aOut = l.along;
					outA = l;
				}
			}
			else
			{
				if (l.along < bIn)
				{
					bIn = l.along;
					inB = l;
				}
				if (l.along > bOut)
				{
					bOut = l.along;
					outB = l;
				}
			}
		}
		if (inA == null || inB == null || !(aIn < bIn))
			return noSeam(result, hand, lo, hi, "no line on each leg facing the other");
		double apex = (aIn + bIn) / 2;
		List<ZLine> legA = new ArrayList<ZLine>(), legB = new ArrayList<ZLine>();
		for (ZLine l : run)
			(l.along <= apex ? legA : legB).add(l);
		double step = result.stepMax * ALIGN_STEP;
		// its two ends
		Corner outer, inner;
		if (mouth != null)
			outer = new Corner(mouth[0].along, mouth[1].along, corner(mouth[0], mouth[0].seam));
		else
		{
			// the outermost line of the first leg that faces the other with no barrier before
			// the seam all the way out to it, on either leg, its partner through its seam
			// point the line it faces
			// (none: the outermost line facing the other leg, on either leg, with a line on the
			// other through its seam point (one whose partner is just past the other leg's
			// end has none there: the other leg's outermost, then)
			outer = null;
			double limA = reached(legA, aIn, false), limB = reached(legB, bIn, true);
			for (ZLine l : legA)
			{
				if (outer != null || l.along < limA - 1e-9 || l.along > aIn || !l.atSeam || Double.isNaN(l.aF) || !(l.aF > l.along + FACING_APART))
					continue;
				double[] q = corner(l, l.seam);
				ZLine o = through(legB, q);
				if (o != null && o.along <= limB + 1e-9 && Math.abs(o.along - l.aF) <= AGREE)
					outer = new Corner(l.along, o.along, q);
			}
			double[] p = corner(outA, outA.seam);
			ZLine b = outer != null ? null : through(legB, p);
			if (b != null)
				outer = new Corner(outA.along, b.along, p);
			else if (outer == null && outB != null)
			{
				p = corner(outB, outB.seam);
				ZLine a = through(legA, p);
				if (a != null)
					outer = new Corner(a.along, outB.along, p);
			}
			if (outer == null)
				return noSeam(result, hand, lo, hi, String.format(java.util.Locale.US,
					"no outermost corner (the outermost lines facing the other leg, %.2f and %s, have no line on the other through their seam points)", outA.along,
					outB == null ? "-" : String.format(java.util.Locale.US, "%.2f", outB.along)));
		}
		// one leg's barrier starting past the outermost corner, the other leg's lines there
		// going out to it: one of them out to where it starts, the seam from inside that
		Wall wall = mouth != null ? null : Wall.past(legA, legB, outer);
		if (wall != null)
			outer = wall.outer;
		// the innermost where each faces the other: a line's partner through its seam
		// point the line the seam faces across from it (AGREE), and its own seam there
		// too (past it, round the apex, the seam branches)
		inner = null;
		for (int k = legA.size() - 1; k >= 0 && inner == null; k--)
		{
			ZLine l = legA.get(k);
			if (!l.atSeam || Double.isNaN(l.aF) || !(l.aF > l.along + FACING_APART) || l.along <= outer.a)
				continue;
			double[] p = corner(l, l.seam);
			ZLine b = through(legB, p);
			if (b == null || Math.abs(b.along - l.aF) > AGREE)
				continue;
			ZLine near = null;
			for (ZLine m : legB)
				if (m.atSeam && (near == null || Math.abs(m.along - b.along) < Math.abs(near.along - b.along)))
					near = m;
			// (one whose own facing line isn't known doesn't agree)
			if (near == null || !(Math.abs(near.aF - l.along) <= AGREE))
				continue;
			inner = new Corner(l.along, b.along, p);
		}
		if (inner == null)
			return noSeam(result, hand, lo, hi, "no innermost corner (no line facing the other leg whose partner faces it back, AGREE)");
		if (!(outer.a < inner.a) || !(outer.b > inner.b))
			return noSeam(result, hand, lo, hi, String.format(java.util.Locale.US, "the innermost corner %.2f/%.2f isn't inside the outermost %.2f/%.2f", inner.a, inner.b,
				outer.a, outer.b));
		// (and no further in than where another bend branches off it: zipped with the nose)
		Corner branch = branch(run, legA, legB, outer, inner);
		if (branch != null)
			inner = branch;
		// the ends that can't move: each a corner, its partner on the other leg through it
		java.util.Set<Long> free = result.free.get(hand);
		// (those whose seam point is past the seam's end)
		List<ZLine> past = new ArrayList<ZLine>();
		List<Corner> corners = new ArrayList<Corner>();
		corners.add(outer);
		corners.add(inner);
		for (ZLine l : run)
		{
			if (!l.end || l.added || free.contains(Math.round(l.along * 1000)))
				continue;
			boolean onA = l.along > outer.a + ALIGN_NEAR && l.along < inner.a - ALIGN_NEAR, onB = l.along > inner.b + ALIGN_NEAR && l.along < outer.b - ALIGN_NEAR;
			if (!onA && !onB)
				continue;
			double[] p = l.atSeam ? corner(l, l.seam) : null;
			if (p == null)
				continue;
			ZLine other = through(onA ? legB : legA, p);
			if (other == null)
				continue;
			// (its partner within the seam too: one past the mouth, or the innermost
			// corner, is the other leg's line going out to its barrier, or round the apex)
			double partner = other.along;
			if (onA ? !(partner > inner.b + ALIGN_NEAR && partner < outer.b - ALIGN_NEAR) : !(partner > outer.a + ALIGN_NEAR && partner < inner.a - ALIGN_NEAR))
			{
				past.add(l);
				continue;
			}
			Corner fixedHere = onA ? new Corner(l.along, other.along, p) : new Corner(other.along, l.along, p);
			fixedHere.fixed = onA ? 0 : 1;
			corners.add(fixedHere);
		}
		Collections.sort(corners, new Comparator<Corner>()
		{
			@Override
			public int compare(Corner x, Corner y)
			{
				return Double.compare(x.a, y.a);
			}
		});
		// (an end that can't move on each leg, each other's partner within a few cm: one
		// corner at both, else each asks for a cut a few cm from the other's end, one
		// that's never made, and the zipper never settles)
		corners = mergeFixed(corners);
		// (in order on both legs: one whose partner is out of order left out, but the
		// ends. On the first leg too: two ends of the second leg whose partners are the
		// same line of the first, a corner already, can't both be corners, or the second
		// asks for a cut where there's an end already, one that's never made, and the
		// zipper never settles, its sides left as planned, across the other leg's)
		List<Corner> kept = new ArrayList<Corner>();
		for (Corner c : corners)
		{
			if (!kept.isEmpty() && c != inner && !(c.b < kept.get(kept.size() - 1).b - ALIGN_NEAR && c.b > inner.b + ALIGN_NEAR
				&& c.a > kept.get(kept.size() - 1).a + ALIGN_NEAR))
			{
				// (an end that can't move left out: out to the seam's edge between the corners
				// either side of it, as one whose seam point is past the seam's end is, so
				// there's no hole beside it)
				if (c.fixed >= 0)
					for (ZLine l : run)
						if (l.end && !l.added && Math.abs(l.along - (c.fixed == 0 ? c.a : c.b)) < 1e-9 && !past.contains(l))
							past.add(l);
				continue;
			}
			while (c == inner && kept.size() > 1 && !(kept.get(kept.size() - 1).b > inner.b + ALIGN_NEAR))
				kept.remove(kept.size() - 1);
			kept.add(c);
		}
		corners = kept;
		// between them, as few more as keep each segment on both legs under a step
		List<Corner> all = new ArrayList<Corner>();
		for (int c = 0; c + 1 < corners.size(); c++)
		{
			Corner u = corners.get(c), v = corners.get(c + 1);
			all.add(u);
			int m = (int) Math.max(1, Math.ceil(Math.max(v.a - u.a, u.b - v.b) / step));
			for (int tries = 0; tries < 20; tries++)
			{
				List<Corner> fill = new ArrayList<Corner>();
				boolean ok = true;
				double prevB = u.b;
				for (int k = 1; k < m && ok; k++)
				{
					double a = u.a + (v.a - u.a) * k / m;
					double[] p = seamAt(legA, a);
					ZLine b = p == null ? null : through(legB, p);
					if (b == null || !(b.along < prevB - ALIGN_NEAR) || !(b.along > v.b + ALIGN_NEAR))
					{
						ok = false;
						break;
					}
					fill.add(new Corner(a, b.along, p));
					prevB = b.along;
				}
				if (ok)
				{
					double last = u.b;
					for (Corner f : fill)
					{
						ok &= last - f.b <= step;
						last = f.b;
					}
					ok &= last - v.b <= step;
				}
				if (ok || tries == 19)
				{
					all.addAll(fill);
					break;
				}
				m++;
			}
		}
		all.add(corners.get(corners.size() - 1));
		// each leg's ends at them: those there kept, those that can't move kept (corners
		// already), the others joined away; a cut where there's none
		boolean edits = false;
		if (wall != null && endNear(run, wall.across) == null)
		{
			result.cuts.add(wall.across);
			edits = true;
		}
		for (int leg = 0; leg < 2; leg++)
		{
			double from = leg == 0 ? outer.a : inner.b, to = leg == 0 ? inner.a : outer.b;
			List<ZLine> ends = new ArrayList<ZLine>();
			for (ZLine l : leg == 0 ? legA : legB)
				if (l.end && !l.added && l.along >= from - ALIGN_NEAR && l.along <= to + ALIGN_NEAR)
					ends.add(l);
			java.util.Set<ZLine> used = java.util.Collections.newSetFromMap(new IdentityHashMap<ZLine, Boolean>());
			double[] at = new double[all.size()];
			for (int c = 0; c < at.length; c++)
				at[c] = leg == 0 ? all.get(c).a : all.get(c).b;
			ZLine[] theirs = endsAt(at, ends, free);
			for (int c = 0; c < at.length; c++)
			{
				if (theirs[c] == null)
				{
					result.cuts.add(at[c]);
					edits = true;
					continue;
				}
				used.add(theirs[c]);
				if (Math.abs(theirs[c].along - at[c]) <= ALIGN_NEAR)
					continue;
				if (leg == 0)
					all.get(c).a = theirs[c].along;
				else
					all.get(c).b = theirs[c].along;
			}
			for (ZLine l : ends)
				if (!used.contains(l) && l.along > from + ALIGN_NEAR && l.along < to - ALIGN_NEAR && free.contains(Math.round(l.along * 1000)))
				{
					result.joins.add(l.along);
					edits = true;
				}
			// (the seam's lines: theirs no cuts of their own, the steps between gone with these)
			for (int k = 0; k < n; k++)
			{
				double al = run.get(k).along;
				if (al >= from - ALIGN_NEAR && al <= to + ALIGN_NEAR && (leg == 0 ? al <= apex : al > apex))
					seamed[k] = true;
			}
		}
		// (the mouth's lines kept as clipRun has them: cut if they aren't ends)
		for (int k = 0; k < n; k++)
			if (run.get(k).mouth)
				seamed[k] = false;
		sketch(result, hand, "outer", String.format(java.util.Locale.US, "outermost %.2f/%.2f", outer.a, outer.b), outer.p);
		sketch(result, hand, "inner", String.format(java.util.Locale.US, "innermost %.2f/%.2f", inner.a, inner.b), inner.p);
		for (Corner c : all)
			if (c != outer && c != inner)
				sketch(result, hand, "corner", String.format(java.util.Locale.US, "%.2f/%.2f", c.a, c.b), c.p);
		note(result, hand, lo, hi, "the seam from %.2f/%.2f (outermost) to %.2f/%.2f (innermost), %s: %s", outer.a, outer.b, inner.a, inner.b, count(corners.size(), "corner"),
			edits ? count(result.cuts.size() - cutsBefore, "cut") + " at " + places(result.cuts.subList(cutsBefore, result.cuts.size())) + ", "
				+ count(result.joins.size() - joinsBefore, "join") + " at " + places(result.joins.subList(joinsBefore, result.joins.size())) : "as it is");
		if (edits)
			return true;
		// none: each pair of ends out to where they meet
		boolean[] locked = new boolean[n];
		// past the outermost corner, a line with no barrier that faces the other leg: no
		// further than halfway to it
		for (int k = 0; k < n; k++)
		{
			ZLine l = run.get(k);
			if (!l.mouth && l.atSeam && !Double.isNaN(l.aF) && (l.along < outer.a - ALIGN_NEAR && l.aF > outer.b - AGREE || l.along > outer.b + ALIGN_NEAR && l.aF < outer.a + AGREE)
				&& (Double.isNaN(l.rail) || facesBack(run, l)))
				w[k] = Math.min(l.seam, target(l));
			// (and one stopped by its own barrier before halfway out to that: it was stopped
			// short of it by the other leg's sides as they were before that)
			else if (!l.mouth && !l.atSeam && !Double.isNaN(l.rail) && (l.along < outer.a - ALIGN_NEAR || l.along > outer.b + ALIGN_NEAR) && w[k] < target(l))
				w[k] = target(l);
		}
		if (wall != null)
			wall.close(run, w, locked, result.grown.get(hand));
		// an end that can't move between two of them, its own seam point past the seam's
		// end (its partner would be outside it): out to the seam's edge between them,
		// so there's no hole beside it (its corner on the other leg's edge)
		for (ZLine l : past)
		{
			int k = run.indexOf(l), leg = l.along <= apex ? 0 : 1;
			for (int c = 0; k >= 0 && c + 1 < all.size(); c++)
			{
				Corner u = all.get(c), v = all.get(c + 1);
				double ua = leg == 0 ? u.a : v.b, va = leg == 0 ? v.a : u.b;
				if (!(l.along > ua && l.along < va))
					continue;
				double[] x = crossing(l, u.p, v.p);
				if (x != null)
				{
					w[k] = dist(l.base, x);
					locked[k] = true;
				}
				break;
			}
		}
		for (Corner c : all)
		{
			int ka = nearestIndex(run, c.a), kb = nearestIndex(run, c.b);
			if (ka < 0 || kb < 0)
				continue;
			double[] x = meet(run.get(ka), run.get(kb));
			// (the legs parallel, the two one line: anywhere on it, or nowhere. The seam's
			// point, then)
			if (x == null || Math.hypot(x[0] - c.p[0], x[1] - c.p[1]) > PARALLEL_OFF)
				x = new double[] { c.p[0], c.p[1], dist(run.get(ka).base, c.p), dist(run.get(kb).base, c.p) };
			w[ka] = x[2];
			w[kb] = x[3];
			locked[ka] = locked[kb] = true;
			// a side with no barrier ending at a corner the legs share reaches it too (else
			// it keeps its own width, a hole between the corners)
			result.grown.get(hand).add(Math.round(run.get(ka).along * 1000));
			result.grown.get(hand).add(Math.round(run.get(kb).along * 1000));
		}
		// round the apex, past the innermost corner: the lines there all point at about
		// where the legs meet, each segment's two at its own curve's centre (the tip's
		// curves' centres scattered round it). Each ended where it first meets another
		// side they'd leave a hole there; each instead out to the innermost corner (where
		// it passes nearest it), or to where it meets a line beside it if that's nearer
		// (past that the side would fold over: a little short of it, TIP_SHORT, so it doesn't
		// reach the curve's centre). A side with no barrier there grown too.
		// (and no further than the nose: the infield inside both legs' borders, round from
		// the innermost corner's line on one leg to its line on the other. A line round the
		// tip facing the other leg more than the corner, pointing past it, would else go on
		// out over the other leg's border and road, the two legs' sides at their own heights
		// one over the other there: Austin's first turn)
		int first = -1, last = -1;
		for (int k = 0; k < n; k++)
		{
			if (first < 0 && run.get(k).along >= inner.a - ALIGN_NEAR)
				first = k;
			if (run.get(k).along <= inner.b + ALIGN_NEAR)
				last = k;
		}
		List<double[]> nose = new ArrayList<double[]>();
		if (first >= 0 && last > first)
		{
			for (int k = first; k <= last; k++)
				nose.add(run.get(k).base);
			nose.add(inner.p);
		}
		double[] tip = new double[n];
		for (int k = 0; k < n; k++)
		{
			ZLine l = run.get(k);
			tip[k] = Double.NaN;
			if (locked[k] || l.mouth || !(l.along > inner.a + ALIGN_NEAR && l.along < inner.b - ALIGN_NEAR))
				continue;
			double t = (inner.p[0] - l.base[0]) * l.dir[0] + (inner.p[1] - l.base[1]) * l.dir[1];
			if (t <= 0)
				continue;
			for (int e = 0; e < nose.size(); e++)
			{
				double[] p = nose.get(e), q = nose.get((e + 1) % nose.size());
				if (p == l.base || q == l.base)
					continue;
				double[] x = crossing(l, p, q);
				if (x != null)
					t = Math.min(t, Math.max(0, Math.hypot(x[0] - l.base[0], x[1] - l.base[1]) - TIP_SHORT));
			}
			for (int o = k - 1; o <= k + 1; o += 2)
			{
				if (o < 0 || o >= n)
					continue;
				double[] x = meet(l, run.get(o));
				if (x != null && x[2] > TIP_SHORT)
					t = Math.min(t, x[2] - TIP_SHORT);
			}
			tip[k] = t;
		}
		// The two legs' lines round the nose cross each other where one leg's point
		// sideways (along the seam, not at the corner): each leg's sides at its own heights
		// over the other's. The leg whose lines point at the innermost corner kept as they
		// are; the other's out to the edge of those, no further and no shorter, so the
		// legs meet on one edge (Austin's first turn)
		// (and first, the nose zipped as the seam is, on from its innermost corner: with
		// every corner shared or on the seam there's nothing over anything, and no hole)
		int na = nearestIndex(run, inner.a), nb = nearestIndex(run, inner.b);
		Nose zip = na < 0 || nb <= na || !locked[na] || !locked[nb] ? null : Nose.zip(run.subList(na, nb + 1), w[na], w[nb], !result.noCuts);
		if (zip != null && !zip.cutsAt.isEmpty())
		{
			result.cuts.addAll(zip.cutsAt);
			note(result, hand, lo, hi, "round the nose, %s: %s", count(zip.cutsAt.size(), "cut"), places(zip.cutsAt));
			return true;
		}
		if (zip != null)
			for (int k = na + 1; k < nb; k++)
				tip[k] = zip.widths[k - na];
		else
			meetNose(run, tip, inner, first, last);
		for (int k = 0; k < n; k++)
		{
			if (Double.isNaN(tip[k]))
				continue;
			w[k] = tip[k];
			locked[k] = true;
			result.grown.get(hand).add(Math.round(run.get(k).along * 1000));
		}
		capLocked(run, w, locked);
		return false;
	}

	/** how much further on along the other leg, than along its own, the next line faces where another bend branches off the seam, m, at least */
	private static final double	BRANCH			= 15;
	/** how many lines outside a branch are tried for the corner the seam ends at */
	private static final int	BRANCH_TRIES	= 8;

	/**
	 * Where another bend branches off a seam: along one leg the lines face the other
	 * further and further in, then the next one faces it much further in, the lines
	 * between those two facing into the other bend. Corners paired across from there in
	 * would leave those out.
	 *
	 * @return the seam's corner just outside the outermost branch, when everything inside
	 *         it can be zipped as a nose is (Nose, which forks); null for none
	 */
	private static Corner branch(List<ZLine> run, List<ZLine> legA, List<ZLine> legB, Corner outer, Corner inner)
	{
		for (int leg = 0; leg < 2; leg++)
		{
			List<ZLine> own = new ArrayList<ZLine>();
			for (ZLine l : leg == 0 ? legA : legB)
				if (l.atSeam && !Double.isNaN(l.aF) && (leg == 0 ? l.along > outer.a + ALIGN_NEAR && l.along < inner.a : l.along < outer.b - ALIGN_NEAR && l.along > inner.b))
					own.add(l);
			if (leg == 1)
				Collections.reverse(own);
			for (int k = 0; k + 1 < own.size(); k++)
			{
				ZLine u = own.get(k), v = own.get(k + 1);
				double on = leg == 0 ? u.aF - v.aF : v.aF - u.aF;
				if (!(on > BRANCH + 2 * Math.abs(v.along - u.along)))
					continue;
				for (int t = k; t >= 0 && t > k - BRANCH_TRIES; t--)
				{
					ZLine l = own.get(t);
					double[] p = corner(l, l.seam);
					ZLine o = through(leg == 0 ? legB : legA, p);
					if (o == null || Math.abs(o.along - l.aF) > AGREE)
						continue;
					ZLine a = leg == 0 ? l : o, b = leg == 0 ? o : l;
					if (!(a.along > outer.a + ALIGN_NEAR && b.along < outer.b - ALIGN_NEAR && a.along < inner.a && b.along > inner.b))
						continue;
					List<ZLine> nose = new ArrayList<ZLine>();
					nose.add(a);
					for (ZLine m : run)
						if (m.along > a.along + ALIGN_NEAR && m.along < b.along - ALIGN_NEAR)
							nose.add(m);
					nose.add(b);
					double[] x = meet(a, b);
					if (x != null && Nose.zip(nose, x[2], x[3], true) != null)
						return new Corner(a.along, b.along, p);
				}
				break;
			}
		}
		return null;
	}

	/** how many lines one after another on a leg may end on the seam between two corners, not at one */
	private static final int	NOSE_SKIP		= 6;
	/** a nose of more lines than this isn't zipped so */
	private static final int	NOSE_LINES		= 200;
	/** a line passing a fork's corner this near goes out to it, m */
	private static final double	NOSE_THROUGH	= 0.005;
	/** what a fork costs, in corners on the other leg's edge: at a line there, and at one to be cut */
	private static final double	NOSE_FORK		= 0.5, NOSE_CUT = 3;
	/** how far past where they cross two lines next to each other may go, m (at a curve's center) */
	private static final double	NOSE_FOLD		= 0.03;
	/** the same, tried one after another for a nose that can't be zipped within that: its curves' centers near each other, not at one place */
	private static final double[]	NOSE_LOOSE		= { 0.03, 0.1, 0.25 };

	/**
	 * Zips a hairpin's nose, from the innermost corner of its seam on round the tip:
	 * pairs of lines one inside another, one on each leg, each pair ending where the two
	 * meet; a line between two pairs ends on the seam between their corners. Where the
	 * seam forks (a nose of two tight curves), a line between the legs goes out to the
	 * fork's corner. When every side then is whole (not folded, turning the way the nose
	 * does) they fill it, with nothing left and nothing twice. The way with the fewest
	 * corners on the other leg's edge is taken.
	 */
	static final class Nose
	{
		/** the nose's lines in order, the first and the last ending at the innermost corner */
		final List<ZLine>			lines;
		private final int			size;
		/** which way the nose turns: the sign of its area */
		private final double		sign;
		/** whether a fork may ask for a line that isn't there */
		private final boolean		cuts;
		/** how far past where they cross two lines next to each other may go, m */
		private final double		fold;
		/** where each two lines meet: x, y, how far out on each; null when they don't, or too far out */
		private final double[][][]	at;
		/** for each two that end where they meet, what the cheapest way on inside them costs, and the next: two lines, LAST, or FORK and the lines either side of the fork's */
		private final double[][]	cost;
		private final int[][][]		next;
		private final ZLine[][]		fork;
		/** how far out each line may go: to its curve's center, where it meets a line beside it (clipRun ends it there) */
		private final double[]		most;
		/** each line's width, m */
		final double[]				widths;
		/** where segments must be split for it first, m along the track (none: the widths are right) */
		final List<Double>			cutsAt	= new ArrayList<Double>();

		private static final int	LAST	= -2, FORK = -1;

		/**
		 * @param lines the nose's lines, in order
		 * @param first how far out the first one's corner, the innermost one, is, m
		 * @param last and the last one's, the same corner
		 * @param cuts whether segments may be split for it
		 * @return the nose zipped, null when there's no way to: with no line past its
		 *         curve's center, or if there's none, those that are left for clipRun to end there
		 */
		static Nose zip(List<ZLine> lines, double first, double last, boolean cuts)
		{
			if (lines.size() < 2 || lines.size() > NOSE_LINES)
				return null;
			Nose nose = new Nose(lines, first, last, cuts, true, NOSE_FOLD);
			if (nose.find())
				return nose;
			for (double fold : NOSE_LOOSE)
			{
				nose = new Nose(lines, first, last, cuts, false, fold);
				if (nose.find())
					return nose;
			}
			return null;
		}

		private Nose(List<ZLine> lines, double first, double last, boolean cuts, boolean strict, double fold)
		{
			this.lines = lines;
			this.cuts = cuts;
			this.fold = fold;
			size = lines.size();
			widths = new double[size];
			Arrays.fill(widths, Double.NaN);
			cost = new double[size][size];
			next = new int[size][size][];
			fork = new ZLine[size][size];
			at = new double[size][size][];
			most = new double[size];
			Arrays.fill(most, Double.POSITIVE_INFINITY);
			for (int k = 0; strict && k + 1 < size; k++)
			{
				double[] x = meet(lines.get(k), lines.get(k + 1));
				if (x == null || !(x[2] > TIP_SHORT) || !(x[3] > TIP_SHORT))
					continue;
				most[k] = Math.min(most[k], x[2] + NOSE_FOLD);
				most[k + 1] = Math.min(most[k + 1], x[3] + NOSE_FOLD);
			}
			for (int a = 0; a < size; a++)
				for (int b = a + 1; b < size; b++)
				{
					double[] x = meet(lines.get(a), lines.get(b));
					at[a][b] = x != null && x[2] > 0 && x[3] > 0 && x[2] <= most[a] && x[3] <= most[b] ? x : null;
				}
			double[] c = corner(lines.get(0), first);
			at[0][size - 1] = new double[] { c[0], c[1], first, last };
			List<double[]> ring = new ArrayList<double[]>();
			for (ZLine l : lines)
				ring.add(l.base);
			ring.add(c);
			sign = Math.signum(signedArea(ring.toArray(new double[0][])));
		}

		/** Finds the cheapest way, from the lines at the tip out. @return whether there's one */
		private boolean find()
		{
			if (sign == 0)
				return false;
			for (int apart = 1; apart < size; apart++)
				for (int a = 0; a + apart < size; a++)
				{
					int b = a + apart;
					cost[a][b] = Double.POSITIVE_INFINITY;
					double[] x = at[a][b];
					if (x == null)
						continue;
					double own = 0.05 * Math.abs(x[2] - x[3]);
					int[] in = new int[2];
					double c = inside(a, b, lines.get(a), lines.get(b), x, in);
					if (c < Double.POSITIVE_INFINITY)
					{
						cost[a][b] = own + c;
						next[a][b] = in.clone();
					}
					// a fork: a line between them, there or to be cut, out to their corner too
					for (int k = a; k < b; k++)
					{
						ZLine m = null;
						int left = k, right = k + 1;
						if (k > a && Math.abs(off(lines.get(k), x)) <= NOSE_THROUGH)
						{
							m = lines.get(k);
							left = k - 1;
						}
						else if (cuts && lines.get(k + 1).along - lines.get(k).along > 2 * ALIGN_NEAR && off(lines.get(k), x) * off(lines.get(k + 1), x) < 0)
						{
							m = through(lines.subList(k, k + 2), x);
							if (m != null && !(m.along > lines.get(k).along + ALIGN_NEAR && m.along < lines.get(k + 1).along - ALIGN_NEAR))
								m = null;
						}
						if (m == null || left < a || right > b)
							continue;
						double out = (x[0] - m.base[0]) * m.dir[0] + (x[1] - m.base[1]) * m.dir[1];
						if (!(out > 0) || out > (right - left == 1 ? Math.max(most[left], most[right]) : most[k]))
							continue;
						double t = own + (left == k ? NOSE_CUT : NOSE_FORK);
						if (!(t < cost[a][b]))
							continue;
						double c1 = inside(a, left + 1, lines.get(a), m, x, in);
						if (!(t + c1 < cost[a][b]))
							continue;
						double c2 = inside(right - 1, b, m, lines.get(b), x, in);
						if (!(t + c1 + c2 < cost[a][b]))
							continue;
						cost[a][b] = t + c1 + c2;
						next[a][b] = new int[] { FORK, left, right };
						fork[a][b] = m;
					}
				}
			if (Double.isInfinite(cost[0][size - 1]))
				return false;
			take(0, size - 1);
			return true;
		}

		/** @return how far to the side of a line a point is, m */
		private static double off(ZLine l, double[] p)
		{
			return l.dir[0] * (p[1] - l.base[1]) - l.dir[1] * (p[0] - l.base[0]);
		}

		/**
		 * The cheapest way on inside two lines that both end at x: the lines between them
		 * are a + 1 to b - 1.
		 *
		 * @param in set to the next pair, or to LAST where these two are the last
		 * @return what it costs, infinite when there's none
		 */
		private double inside(int a, int b, ZLine la, ZLine lb, double[] x, int[] in)
		{
			double best = Double.POSITIVE_INFINITY;
			if (b - a <= 2 && tip(a, b, la, lb, x) >= 0)
			{
				best = 0;
				in[0] = in[1] = LAST;
			}
			for (int c = a + 1; c <= a + 1 + NOSE_SKIP && c < b - 1; c++)
				for (int d = b - 1; d >= b - 1 - NOSE_SKIP && d > c; d--)
				{
					double[] y = at[c][d];
					if (y == null)
						continue;
					double t = cost[c][d] + (c - a - 1) + (b - d - 1) + 0.02 * dist(x, y);
					if (t < best && between(a, c, la, lines.get(c), x, y, false) && between(d, b, lines.get(d), lb, y, x, false))
					{
						best = t;
						in[0] = c;
						in[1] = d;
					}
				}
			return best;
		}

		/** Sets the widths of two lines that end where they meet, and of those inside them */
		private void take(int a, int b)
		{
			double[] x = at[a][b];
			widths[a] = x[2];
			widths[b] = x[3];
			if (next[a][b][0] != FORK)
			{
				on(a, b, lines.get(a), lines.get(b), x, next[a][b]);
				return;
			}
			ZLine m = fork[a][b];
			int left = next[a][b][1], right = next[a][b][2];
			if (right - left == 1)
				cutsAt.add(m.along);
			else
				widths[left + 1] = (x[0] - m.base[0]) * m.dir[0] + (x[1] - m.base[1]) * m.dir[1];
			int[] in = new int[2];
			inside(a, left + 1, lines.get(a), m, x, in);
			on(a, left + 1, lines.get(a), m, x, in);
			inside(right - 1, b, m, lines.get(b), x, in);
			on(right - 1, b, m, lines.get(b), x, in);
		}

		/** Sets the widths of the lines inside two that end at x, on by the way found (inside) */
		private void on(int a, int b, ZLine la, ZLine lb, double[] x, int[] in)
		{
			if (in[0] == LAST)
			{
				if (b == a + 2)
					widths[a + 1] = tip(a, b, la, lb, x);
				return;
			}
			between(a, in[0], la, lines.get(in[0]), x, at[in[0]][in[1]], true);
			between(in[1], b, lines.get(in[1]), lb, at[in[0]][in[1]], x, true);
			take(in[0], in[1]);
		}

		/** @return how far out the line between two that meet at x goes (0 when there's none), negative when a side there would be folded */
		private double tip(int a, int b, ZLine la, ZLine lb, double[] x)
		{
			if (b == a + 1)
				return signedArea(new double[][] { la.base, lb.base, x }) * sign >= -1e-6 ? 0 : -1;
			ZLine l = lines.get(a + 1);
			double t = (x[0] - l.base[0]) * l.dir[0] + (x[1] - l.base[1]) * l.dir[1];
			for (double f : new double[] { 1, 0.99, 0.97, 0.94, 0.9, 0.8, 0.65, 0.5 })
				if (t > 0 && f * t <= most[a + 1] && whole(la.base, l.base, corner(l, f * t), x) && whole(l.base, lb.base, x, corner(l, f * t)))
					return f * t;
			return -1;
		}

		/** @return whether the sides from line la (before line a + 1) to lb (after line b - 1), ending at x and y, are whole with the lines between ending on the way from x to y */
		private boolean between(int a, int b, ZLine la, ZLine lb, double[] x, double[] y, boolean set)
		{
			double[] last = x, before = la.base;
			for (int k = a + 1; k <= b; k++)
			{
				double[] end = y;
				ZLine l = k < b ? lines.get(k) : lb;
				if (k < b)
				{
					double[] c = dist(x, y) < fold ? null : crossing(l, x, y);
					double t;
					if (c != null)
						t = dist(l.base, c);
					else
					{
						t = (x[0] - l.base[0]) * l.dir[0] + (x[1] - l.base[1]) * l.dir[1];
						if (!(t > 0) || dist(x, y) >= fold || dist(corner(l, t), x) > fold)
							return false;
					}
					if (t > most[k])
						return false;
					end = corner(l, t);
					if (set)
						widths[k] = t;
				}
				if (!whole(before, l.base, end, last))
					return false;
				last = end;
				before = l.base;
			}
			return true;
		}

		/** @return whether a side isn't folded (but for fold at its outer corners) and turns the way the others do */
		private boolean whole(double[] p, double[] q, double[] r, double[] s)
		{
			double[][] quad = { p, q, r, s };
			if (!(signedArea(quad) * sign >= -1e-3))
				return false;
			if (simple(quad))
				return true;
			// (where the two lines cross: no further back than this, as clipRun ends them there)
			if (dist(r, s) > fold || !cross(p, s, q, r))
				return false;
			double ux = s[0] - p[0], uy = s[1] - p[1], vx = r[0] - q[0], vy = r[1] - q[1], den = ux * vy - uy * vx;
			double t = ((q[0] - p[0]) * vy - (q[1] - p[1]) * vx) / den;
			return (1 - t) * Math.hypot(ux, uy) <= fold;
		}
	}

	/**
	 * Round a zipper's nose (lines first to last, the innermost corner's at each end):
	 * the leg whose lines point less at the innermost corner ends its lines on the
	 * other's outer edge, where they first reach it.
	 *
	 * @param tip each line's width out to the nose (NaN: not one of its lines), changed
	 */
	private static void meetNose(List<ZLine> run, double[] tip, Corner inner, int first, int last)
	{
		if (first < 0 || last <= first)
			return;
		// the nose's tip: the line whose base is furthest from the innermost corner
		int point = -1;
		for (int k = first; k <= last; k++)
			if (point < 0 || dist(run.get(k).base, inner.p) > dist(run.get(point).base, inner.p))
				point = k;
		// how much each leg's lines point at the innermost corner
		double[] aim = new double[2];
		int[] count = new int[2];
		for (int k = first; k <= last; k++)
		{
			if (Double.isNaN(tip[k]) || k == point)
				continue;
			ZLine l = run.get(k);
			double d = dist(l.base, inner.p);
			if (d < 1e-6)
				continue;
			int leg = k < point ? 0 : 1;
			aim[leg] += ((inner.p[0] - l.base[0]) * l.dir[0] + (inner.p[1] - l.base[1]) * l.dir[1]) / d;
			count[leg]++;
		}
		if (count[0] == 0 || count[1] == 0)
			return;
		int keep = aim[0] / count[0] >= aim[1] / count[1] ? 0 : 1;
		// the kept leg's outer edge: from the innermost corner, its lines' ends, to the tip
		List<double[]> edge = new ArrayList<double[]>();
		edge.add(inner.p);
		for (int i = 0; i <= last - first; i++)
		{
			int k = keep == 0 ? first + i : last - i;
			if ((keep == 0 ? k >= point : k <= point))
				break;
			if (Double.isNaN(tip[k]))
				continue;
			ZLine l = run.get(k);
			edge.add(new double[] { l.base[0] + l.dir[0] * tip[k], l.base[1] + l.dir[1] * tip[k] });
		}
		edge.add(run.get(point).base);
		for (int k = first; k <= last; k++)
		{
			if (Double.isNaN(tip[k]) || k == point || (k < point ? 0 : 1) == keep)
				continue;
			ZLine l = run.get(k);
			double t = Double.NaN;
			for (int e = 0; e + 1 < edge.size(); e++)
			{
				double[] x = crossing(l, edge.get(e), edge.get(e + 1));
				if (x != null)
				{
					double d = dist(x, l.base);
					if (Double.isNaN(t) || d < t)
						t = d;
				}
			}
			if (!Double.isNaN(t))
				tip[k] = t;
		}
	}

	/** @return where the line crosses the edge from p to q (between them), null if it doesn't */
	private static double[] crossing(ZLine l, double[] p, double[] q)
	{
		double ex = q[0] - p[0], ey = q[1] - p[1];
		double den = l.dir[0] * ey - l.dir[1] * ex;
		if (Math.abs(den) < 1e-12)
			return null;
		double wx = p[0] - l.base[0], wy = p[1] - l.base[1];
		double t = (wx * ey - wy * ex) / den, u = (wx * l.dir[1] - wy * l.dir[0]) / den;
		if (t <= 0 || u < -1e-9 || u > 1 + 1e-9)
			return null;
		return new double[] { l.base[0] + l.dir[0] * t, l.base[1] + l.dir[1] * t };
	}

	/** @return the line nearest along the track to along, within ALIGN_NEAR, a segment end (-1: none) */
	private static int nearestIndex(List<ZLine> run, double along)
	{
		int best = -1;
		for (int k = 0; k < run.size(); k++)
			if (run.get(k).end && Math.abs(run.get(k).along - along) <= ALIGN_NEAR && (best < 0 || Math.abs(run.get(k).along - along) < Math.abs(run.get(best).along - along)))
				best = k;
		return best;
	}

	/** @return where the seam is along a leg at along: between the seam's points of the lines either side; null if one isn't at it */
	private static double[] seamAt(List<ZLine> leg, double along)
	{
		for (int k = 0; k + 1 < leg.size(); k++)
		{
			ZLine a = leg.get(k), b = leg.get(k + 1);
			if (a.along > along || b.along < along)
				continue;
			if (!a.atSeam || !b.atSeam)
				return null;
			double f = b.along > a.along ? (along - a.along) / (b.along - a.along) : 0;
			double[] pa = corner(a, a.seam), pb = corner(b, b.seam);
			return new double[] { pa[0] + (pb[0] - pa[0]) * f, pa[1] + (pb[1] - pa[1]) * f };
		}
		return null;
	}

	/**
	 * After a seam's corners are set: each other line crossing another, short of both
	 * their corners, ends where it crosses it, the seam's corners (locked) kept where
	 * they are
	 */
	private static void capLocked(List<ZLine> run, double[] w, boolean[] locked)
	{
		int n = run.size();
		for (int round = 0; round < 4 * n; round++)
		{
			boolean changed = false;
			for (int a = 0; a < n; a++)
			{
				if (locked[a])
					continue;
				for (int b = 0; b < n; b++)
				{
					if (b == a)
						continue;
					double[] x = meet(run.get(a), run.get(b));
					if (x == null || x[2] >= w[a] - CROSS || x[3] >= w[b] - CROSS)
						continue;
					w[a] = x[2];
					changed = true;
				}
			}
			if (!changed)
				break;
		}
	}

	/** how far a value at a segment end may be from what the segments either side would give it, joined, m */
	private static final double	FREE_TOL	= 0.01;

	/**
	 * @return the steps' length the segments are built in (Segment.getGameSteps):
	 *         less than that, a segment is one step; infinite for no steps
	 */
	private static double stepMax(TrackContext trackContext)
	{
		double length = trackContext.getTrackData().getMainTrack().getProfilStepsLength();
		return length > 0 ? length : Double.POSITIVE_INFINITY;
	}

	/**
	 * @return the segment ends that can be moved, or taken out, without the track
	 *         changing (but for the side of this hand and its barrier, a zipper's):
	 *         between two pieces of the same shape (two straights, or two curves the
	 *         same way round with one radius), with the same road, borders, curbs and
	 *         the other side as each other, each value at the end what joining them
	 *         would give it (FREE_TOL), no steps and no tangents set there, no pit or
	 *         camera naming either, and no barrier as planned starting or ending there
	 *         on the other side; by how far along each is (to a mm)
	 */
	static java.util.Set<Long> freeEnds(TrackContext trackContext, SegmentVector segments, double[] alongStart, BarrierSides.Plan plan, int hand)
	{
		java.util.Set<Long> free = new java.util.HashSet<Long>();
		java.util.Set<String> named = new java.util.HashSet<String>();
		utils.circuit.Pits pits = trackContext.getTrackData().getMainTrack().getPits();
		if (pits != null)
			for (String n : new String[] { pits.getEntry(), pits.getStart(), pits.getStartBuildings(), pits.getStopBuildings(), pits.getEnd(), pits.getExit() })
				if (n != null)
					named.add(n);
		for (Camera c : trackContext.getTrackData().getCameras())
			for (String n : new String[] { c.getSegment(), c.getFovStart(), c.getFovEnd() })
				if (n != null)
					named.add(n);
		Map<Segment, BarrierSides.Change>[] changes = changes(plan);
		for (int s = 0; s + 1 < segments.size(); s++)
		{
			Segment a = segments.get(s), b = segments.get(s + 1);
			if (named.contains(a.getName()) || named.contains(b.getName()) || !sameShape(a, b))
				continue;
			if (!sameSides(a, b, hand))
				continue;
			if (!sameChange(changes[1 - hand].get(a), changes[1 - hand].get(b)))
			{
				continue;
			}
			double f = a.getLength() / (a.getLength() + b.getLength());
			if (!tangent(a.getProfilStartTangent(), a.getProfilEndTangent(), b.getProfilStartTangent(), b.getProfilEndTangent(), f)
				|| !tangent(a.getProfilStartTangentLeft(), a.getProfilEndTangentLeft(), b.getProfilStartTangentLeft(), b.getProfilEndTangentLeft(), f)
				|| !tangent(a.getProfilStartTangentRight(), a.getProfilEndTangentRight(), b.getProfilStartTangentRight(), b.getProfilEndTangentRight(), f))
				continue;
			if (!linear(a, b, hand))
				continue;
			free.add(Math.round(alongStart[s + 1] * 1000));
		}
		return free;
	}

	/** how far a profile's tangent at a segment end may be from what joining the segments either side would give it */
	private static final double	TANGENT_TOL	= 0.25;

	/**
	 * @return whether the profile's tangent at the end between two segments (the
	 *         first's end, the second's start) is one, and what joining them would
	 *         give it there (TANGENT_TOL): the joined segment has the first's start
	 *         and the second's end; none set at all
	 */
	private static boolean tangent(double aStart, double aEnd, double bStart, double bEnd, double f)
	{
		if (Double.isNaN(aEnd) && Double.isNaN(bStart))
			return true;
		if (Double.isNaN(aEnd) || Double.isNaN(bStart) || Math.abs(aEnd - bStart) > 1e-3 || Double.isNaN(aStart) || Double.isNaN(bEnd))
			return false;
		return Math.abs(aEnd - (aStart + (bEnd - aStart) * f)) <= TANGENT_TOL;
	}

	/** @return whether the two are pieces of one shape (as SegmentJoiner.joinable) */
	private static boolean sameShape(Segment a, Segment b)
	{
		if (!java.util.Objects.equals(a.getSurface(), b.getSurface()) || !java.util.Objects.equals(a.getProfil(), b.getProfil()))
			return false;
		if (a instanceof Straight && b instanceof Straight)
			return true;
		if (!(a instanceof Curve) || !(b instanceof Curve) || !a.getType().equals(b.getType()))
			return false;
		Curve ca = (Curve) a, cb = (Curve) b;
		double r = ca.getRadiusStart();
		return r > 0 && ca.getValidRadiusEnd() == r && cb.getRadiusStart() == r && cb.getValidRadiusEnd() == r;
	}

	/** @return whether the two have the same kinds of border, curb, barrier and side (the zipper's hand's side and barrier left out) */
	private static boolean sameSides(Segment a, Segment b, int hand)
	{
		for (int h = 0; h < 2; h++)
		{
			SegmentSide x = h == 0 ? a.getLeft() : a.getRight(), y = h == 0 ? b.getLeft() : b.getRight();
			if (!same(x.getBorderStyle(), y.getBorderStyle()) || !same(x.getBorderSurface(), y.getBorderSurface()) || x.getHasBorder() != y.getHasBorder())
				return false;
			if (x.hasBorderStrips() || y.hasBorderStrips())
				return false;
			if (h == hand)
				continue;
			if (!same(x.getSideSurface(), y.getSideSurface()) || !same(x.getBarrierStyle(), y.getBarrierStyle()) || !same(x.getBarrierSurface(), y.getBarrierSurface())
				|| x.getHasBarrier() != y.getHasBarrier() || x.getHasSide() != y.getHasSide() || !sameValue(x.getBarrierHeight(), y.getBarrierHeight())
				|| !sameValue(x.getBarrierWidth(), y.getBarrierWidth()) || !same(x.getSideBankingType(), y.getSideBankingType())
				|| !same(x.getSideEdgeMode(), y.getSideEdgeMode()) || x.isEdgeSpline() != y.isEdgeSpline())
				return false;
		}
		return true;
	}

	/** @return whether the second, unset, carries the first's on, or both are the same */
	private static boolean same(Object a, Object b)
	{
		return b == null || b.equals(a);
	}

	private static boolean sameValue(double a, double b)
	{
		return Double.isNaN(b) || a == b;
	}

	private static boolean sameChange(BarrierSides.Change a, BarrierSides.Change b)
	{
		if (a == null || b == null)
			return a == b;
		return a.gap == b.gap && java.util.Objects.equals(a.style, b.style) && (a.found > 0) == (b.found > 0) && sameValue(a.height, b.height)
			&& sameValue(a.barrierWidth, b.barrierWidth);
	}

	/**
	 * @return whether, across the end between them, each point of the two segments'
	 *         cross-sections (the zipper's hand's side and barrier left out) is where
	 *         joining them would put it (out from the road's middle, and its height):
	 *         no step there, and in line with their other ends (FREE_TOL)
	 */
	private static boolean linear(Segment a, Segment b, int hand)
	{
		Point3D[] p = a.getPoints(), q = b.getPoints();
		if (p == null || q == null || p.length < 28 || q.length < 28)
			return false;
		int last = p.length - 28;
		double la = a.getLength(), lb = b.getLength(), f = la / (la + lb);
		if (!(la > 0) || !(lb > 0))
			return false;
		for (int quad = 0; quad < 7; quad++)
		{
			// the road, then the left's border, side and barrier, then the right's
			int h = quad == 0 ? -1 : quad <= 3 ? 0 : 1;
			if (h == hand && (quad % 3 == 2 || quad % 3 == 0))
				continue;
			int o = quad * 4;
			// a quad's start corners 0 and 3, its end corners 1 and 2
			int[][] corners = { { 0, 1 }, { 3, 2 } };
			for (int[] c : corners)
			{
				double[] start = offset(p, 0, o + c[0]), mid = offset(p, last, o + c[1]), mid2 = offset(q, 0, o + c[0]), end = offset(q, q.length - 28, o + c[1]);
				for (int v = 0; v < 2; v++)
					if (Math.abs(mid[v] - mid2[v]) > FREE_TOL || Math.abs(mid[v] - (start[v] + (end[v] - start[v]) * f)) > FREE_TOL)
						return false;
			}
		}
		return true;
	}

	/** @return how far out from the road's middle a point of a step's cross-section is, and its height */
	private static double[] offset(Point3D[] p, int step, int i)
	{
		boolean start = (i % 4 == 0) || (i % 4 == 3);
		Point3D l = p[step + (start ? 0 : 1)], r = p[step + (start ? 3 : 2)], x = p[step + i];
		// (the cross-section's points are in a line: how far along it from the road's middle)
		double cx = (l.x + r.x) / 2, cy = (l.y + r.y) / 2, len = Math.max(1e-9, Math.hypot(r.x - l.x, r.y - l.y));
		return new double[] { ((x.x - cx) * (r.x - l.x) + (x.y - cy) * (r.y - l.y)) / len, x.z };
	}

	/** @return whether a mouth's line ends at its own barrier (its middle, within MOUTH_PAST) */
	private static boolean atBarrier(ZLine l)
	{
		return !Double.isNaN(l.rail) && Math.abs(l.seam - l.rail) <= MOUTH_PAST;
	}

	/**
	 * @return the mouth of a clipped stretch that is a hairpin (most of its lines at
	 *         the seam with its other leg, as zipRun has it): a line on each leg out to
	 *         where the seam meets the barrier, both ending at that corner (see mouth),
	 *         so the seam goes on to the barrier and the sides between it and the
	 *         stretch meet there, not leaving a hole (or a line grown through one to
	 *         the other leg); null for none (another kind of stretch: a tight corner)
	 */
	private static ZLine[] clippedMouth(List<ZLine> all, int i, int j, int hand, Result result, Result previous, List<BarrierSides.Line> barriers)
	{
		if (j - i < 4)
			return null;
		int own = 0;
		for (int k = i; k <= j; k++)
		{
			ZLine l = all.get(k);
			if (!Double.isNaN(l.aF) && all.get(i).along - 1 <= l.aF && l.aF <= all.get(j).along + 1)
				own++;
		}
		if (own * 2 < j - i + 1)
			return null;
		ZLine[] mouth = previous == null ? null : keptMouth(all, i, j, hand, previous);
		double[] ext = null;
		if (mouth != null)
			for (double[] m : previous.mouths)
				if (m.length > 4 && m[0] == hand && Math.abs(m[1] - mouth[0].along) < MOUTH_KEPT && Math.abs(m[2] - mouth[1].along) < MOUTH_KEPT)
					ext = new double[] { m[3], m[4] };
		if (mouth == null)
		{
			mouth = mouth(all, i, j, !result.noCuts, barriers);
			// (not at a step between two barriers of one leg: the legs don't meet there)
			if (mouth != null)
				for (ZLine l : all)
					if (l.stepped && (Math.abs(l.along - mouth[0].along) <= ALIGN_NEAR || Math.abs(l.along - mouth[1].along) <= ALIGN_NEAR))
						return null;
			if (mouth != null)
				ext = new double[] { outTo(all, mouth[0], -1), outTo(all, mouth[1], 1) };
		}
		if (mouth != null)
			result.mouths.add(new double[] { hand, mouth[0].along, mouth[1].along, ext == null ? mouth[0].along : ext[0], ext == null ? mouth[1].along : ext[1] });
		return mouth;
	}

	/**
	 * @return how far along the track a mouth's line out to its own barrier, not the
	 *         end of a side that follows it, is to go on that way (-1 or 1): to that
	 *         end, the lines between each out to its barrier (the side following
	 *         the barrier round a bend in it, not straight across); its own along
	 *         else
	 */
	private static double outTo(List<ZLine> all, ZLine m, int way)
	{
		if (!atBarrier(m) || m.onBarrier)
			return m.along;
		int k = 0;
		while (k < all.size() && (way < 0 ? all.get(k).along < m.along - 1e-9 : all.get(k).along <= m.along + 1e-9))
			k++;
		if (way < 0)
			k--;
		for (int n = 0; k >= 0 && k < all.size() && n <= MOUTH_OUT + 4; n++, k += way)
		{
			ZLine l = all.get(k);
			if (Double.isNaN(l.rail))
				return m.along;
			if (l.onBarrier)
				return l.along;
		}
		return m.along;
	}

	/** how much further out than the wider of two barriers the barrier behind them is at least, where a line goes out between the two, m */
	private static final double	STEP_PAST	= 1;
	/** how near a clipped line's corner has to be to the opening it goes through to have stopped there, m */
	private static final double	OPEN_NEAR	= 0.05;
	/** how far from a barrier a clipped line's corner may be for its side to keep its barrier, m */
	private static final double	ON_BARRIER	= 1.5;
	/** what a line crossing a side's outer edge costs over two lines crossing: those come first */
	private static final double	EDGE_LAST	= 1e6;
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

	/**
	 * @return how far out a clipped line may go: out to its barrier's face (limit), else
	 *         as the plan has it, and with no barrier at the seam with another part of
	 *         the track (an infield the track goes round) out to the seam
	 */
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
		cap(run, w, new boolean[run.size()]);
	}

	/** As cap(List, double[]), the locked lines (a seam's corners) kept as a mouth's are: the line crossing one ends there */
	private static void cap(List<ZLine> run, double[] w, boolean[] locked)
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
					// (two of a seam's corners: where they are)
					if (locked[a] && locked[b])
						continue;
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
						if (t > CROSS && t < w[m] - CROSS && EDGE_LAST + t < cost && !l.mouth && !locked[m])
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
			// a hairpin's mouth's line stays out to its corner on the barrier: the line
			// crossing it ends there
			boolean kA = run.get(ca).mouth || locked[ca], kB = cb >= 0 && (run.get(cb).mouth || locked[cb]);
			boolean keepA = kA && (cb < 0 || !kB), keepB = kB && !kA;
			if (keepA && cb < 0)
				break;
			if (!keepA)
				w[ca] = wa;
			if (cb >= 0 && !keepB)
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
		ZLine best = null;
		double far = Double.POSITIVE_INFINITY;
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
			double out = (q[0] - ln.base[0]) * ln.dir[0] + (q[1] - ln.base[1]) * ln.dir[1];
			// (the nearest of those through it: not one across a hairpin, behind the other leg)
			if (Math.abs(side(ln, q)) < 1e-6 && out > 0.05 && out < far)
			{
				far = out;
				best = Math.abs(ln.along - a.along) < 1e-6 ? a : Math.abs(ln.along - b.along) < 1e-6 ? b : ln;
			}
		}
		return best;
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
		// (the zipper asks this millions of times, and hypot is slow: corners SAME or more
		// apart across or along are no nearer than that, and lines whose boxes are more than
		// SAME apart are too, as segmentDistance would find)
		if (Math.abs(ca[0] - cb[0]) < SAME && Math.abs(ca[1] - cb[1]) < SAME && dist(ca, cb) < SAME)
			return true;
		if (boxGap(la.base, ca, lb.base, cb) > SAME + BOX_SLACK)
			return true;
		return segmentDistance(la.base, ca, lb.base, cb) > SAME;
	}

	/** how much further apart than SAME two lines' boxes must be to take them as apart without working out how far, m (rounding) */
	private static final double	BOX_SLACK	= 1e-6;

	/** @return how far apart the boxes round the lines a-b and c-d are, across or along (0 or less: they overlap) */
	private static double boxGap(double[] a, double[] b, double[] c, double[] d)
	{
		double gx = Math.max(Math.min(c[0], d[0]) - Math.max(a[0], b[0]), Math.min(a[0], b[0]) - Math.max(c[0], d[0]));
		double gy = Math.max(Math.min(c[1], d[1]) - Math.max(a[1], b[1]), Math.min(a[1], b[1]) - Math.max(c[1], d[1]));
		return Math.max(gx, gy);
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

	/**
	 * @param lines the track's lines, its steps' (not the zipper's other candidates: one
	 *            through another line's corner may cross the line short of the centre)
	 * @return how far out along the line a zipper's side may go: TIP_SHORT short of its
	 *         step's curve's centre, where the step's two lines meet (of a segment end's
	 *         two steps, the nearer), as zipRun stops it there; infinite where there's
	 *         none out from it (a straight, or a curve the other way)
	 */
	private static double centreReach(List<ZLine> lines, ZLine l)
	{
		ZLine before = null, after = null;
		for (ZLine m : lines)
			if (m.along < l.along - 1e-6 && (before == null || m.along > before.along))
				before = m;
			else if (m.along > l.along + 1e-6 && (after == null || m.along < after.along))
				after = m;
		double r = Double.POSITIVE_INFINITY;
		for (ZLine m : new ZLine[] { before, after })
		{
			double[] x = m == null ? null : meet(l, m);
			if (x != null && x[2] > TIP_SHORT && x[3] > TIP_SHORT)
				r = Math.min(r, x[2] - TIP_SHORT);
		}
		return r;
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
			// (where its seam is past its step's curve's centre, the corner it can have: short
			// of there, the other leg's line through it to share it)
			double t = Math.min(Math.min(h.seam, limit(h)), centreReach(run, h));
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

	/** @return the run of lines there, half of it or more, that a round before found no zipper for (see Result.unfitted); null for none */
	private static double[] clippedBefore(Result previous, int hand, double from, double to)
	{
		for (double[] u : previous.unfitted)
			if (u[0] == hand && 2 * (Math.min(u[2], to) - Math.max(u[1], from)) >= Math.max(u[2] - u[1], to - from))
				return u;
		return null;
	}

	/** The zipper of a run of lines at the seam, if it has one: its cuts, or its widths. With none, it's clipped (clipRun). */
	private static void zipRun(TrackContext trackContext, SegmentVector segments, double[] alongStart, List<ZLine> all, int i, int j, int hand,
		Result result, Result previous, List<BarrierSides.Line> barriers)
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
		note(result, hand, all.get(i).along, all.get(j).along, "the seam runs between the legs' sides as planned: zipped%s", mouth == null ? " (no mouth)"
			: String.format(java.util.Locale.US, " out to its mouth %.2f/%.2f", mouth[0].along, mouth[1].along));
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
			Solver solver = null;
			Sol good = null;
			// (why the zippers it found didn't fit, for the trace: how many of each kind, and
			// the cheapest's)
			Map<String, Integer> turnedDown = new java.util.LinkedHashMap<String, Integer>();
			String cheapest = null;
			List<double[][]> cheapestWhere = null;
			int found = 0;
			// the cheapest zipper the Solver finds; when none of its best fits, again with
			// those whose sides overlap left out as it goes (see Solver.prune)
			for (boolean prune : new boolean[] { false, true })
			{
				solver = new Solver(c, run, prune);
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
				for (Sol s : sols)
				{
					found++;
					String why = solver.invalid(s.pairs);
					if (why == null)
					{
						good = s;
						break;
					}
					String kind = why.substring(0, why.indexOf(':') < 0 ? why.length() : why.indexOf(':'));
					turnedDown.put(kind, turnedDown.containsKey(kind) ? turnedDown.get(kind) + 1 : 1);
					if (cheapest == null)
					{
						cheapest = why;
						cheapestWhere = new ArrayList<double[][]>(solver.where);
					}
				}
				if (good != null)
					break;
			}
			int putIn = 0;
			for (ZLine l : c)
				putIn += l.added || !l.end ? 1 : 0;
			if (good == null)
			{
				List<String> kinds = new ArrayList<String>();
				for (Map.Entry<String, Integer> e : turnedDown.entrySet())
					kinds.add(e.getValue() + " " + e.getKey());
				note(result, hand, all.get(i).along, all.get(j).along, "round %d: no zipper fits: %s (%d of them steps or put in), %s found, none fitting (%s)%s", round + 1,
					count(c.size(), "line"), putIn, count(found, "zipper"), kinds.isEmpty() ? "none found at all" : String.join(", ", kinds), cheapest == null ? "" : "; the cheapest's " + cheapest);
				if (cheapestWhere != null && !cheapestWhere.isEmpty())
					result.sketches.add(new Sketch(hand, "turned", "the cheapest zipper turned down: " + cheapest, cheapestWhere));
				// clipped instead, as one whose sides overlap as planned is, each line out to the seam
				if (mouth != null)
					result.mouths.remove(result.mouths.size() - 1);
				result.unfitted.add(new double[] { hand, all.get(i).along, all.get(j).along });
				clipRun(all, i, j, hand, result, barriers, clippedMouth(all, i, j, hand, result, previous, barriers));
				return;
			}
			List<double[]> bad = badSteps(trackContext, segments, alongStart, all, solver, good.pairs);
			if (bad.isEmpty())
			{
				result.regions.add(new double[] { hand, all.get(i).along, all.get(j).along });
				boolean cut = false;
				List<Double> cutsHere = new ArrayList<Double>();
				for (Object[] lw : solver.chosen(good.pairs))
				{
					// a line that isn't a segment end yet: a step, or one put there
					ZLine l = (ZLine) lw[0];
					if (l.added || !l.end)
					{
						result.cuts.add(l.along);
						cutsHere.add(l.along);
						cut = true;
					}
				}
				note(result, hand, all.get(i).along, all.get(j).along, "round %d: zipped, %s of %s (%d turned down first%s): %s", round + 1, count(good.pairs.size(), "pair"),
					count(c.size(), "line"), found - 1, turnedDown.isEmpty() ? "" : ", " + turnedDown.keySet().iterator().next() + " the first",
					cut ? count(cutsHere.size(), "cut") + " at " + places(cutsHere) : "no cuts, its widths given");
				if (!cut)
				{
					result.ready++;
					result.finished.add(new double[] { hand, all.get(i).along, all.get(j).along });
					List<Object[]> chosen = solver.chosen(good.pairs);
					int n = chosen.size();
					double[] w = new double[n];
					for (int k = 0; k < n; k++)
						w[k] = (Double) chosen.get(k)[1];
					// no side past its step's curve's centre, as clipRun: where a nose is one arc,
					// its lines all meet there
					for (int k = 0; k + 1 < n; k++)
					{
						double[] x = meet((ZLine) chosen.get(k)[0], (ZLine) chosen.get(k + 1)[0]);
						if (x == null || !(x[2] > TIP_SHORT) || !(x[3] > TIP_SHORT))
							continue;
						w[k] = Math.min(w[k], x[2] - TIP_SHORT);
						w[k + 1] = Math.min(w[k + 1], x[3] - TIP_SHORT);
					}
					for (int k = 0; k < n; k++)
					{
						ZLine l = (ZLine) chosen.get(k)[0];
						result.widths.get(hand).put(l.along, w[k]);
						// what the sides are, as clipRun has them: a corner out on its barrier keeps
						// the barrier, one the other leg shares out in the infield has none (so
						// trackgen's terrain doesn't go round the seam); a line grown out past its
						// planned width fills the infield (a gap between barriers too); one out to
						// an opening keeps its step
						result.walled.get(hand).put(l.along, !Double.isNaN(l.rail) && nearest(corner(l, w[k]), barriers) <= ON_BARRIER);
						if (Double.isNaN(l.rail) && w[k] > (Double.isNaN(l.planned) ? 0 : l.planned) + GROWN || l.mouth)
							result.grown.get(hand).add(Math.round(l.along * 1000));
						if (l.opening && w[k] >= limit(l) - OPEN_NEAR)
							result.openings.get(hand).add(Math.round(l.along * 1000));
						chosen.get(k)[1] = w[k];
					}
					List<ZLine> lines = new ArrayList<ZLine>();
					for (Object[] o : chosen)
						lines.add((ZLine) o[0]);
					openEdges(all, lines, w, barriers, result.open.get(hand));
					outside(all, chosen.get(0), false, result.outer.get(hand));
					outside(all, chosen.get(chosen.size() - 1), true, result.outer.get(hand));
				}
				return;
			}
			List<Double> badAt = new ArrayList<Double>();
			for (double[] b : bad)
				badAt.add(b[0]);
			note(result, hand, all.get(i).along, all.get(j).along, "round %d: the zipper found leaves %s the game would build otherwise (badSteps): %s%s", round + 1,
				count(bad.size(), "step"), places(badAt), result.noCuts ? "; left out (the last round: no more lines)" : "; lines put in there");
			if (result.noCuts)
				break;
			for (double[] b : bad)
				extra.add(b[0]);
		}
		if (!result.noCuts)
			note(result, hand, all.get(i).along, all.get(j).along, "no zipper fits after %d rounds of lines put in", ROUNDS);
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
		return mouth(all, i, j, cutting, null);
	}

	/**
	 * @param barriers the barriers, for how far out a line put between two others
	 *        meets one (else its neighbours' nearer, see between: too near where the
	 *        barrier slants across them); null for that
	 */
	private static ZLine[] mouth(List<ZLine> all, int i, int j, boolean cutting, List<BarrierSides.Line> barriers)
	{
		// the one needing no cuts (the lines there already) first: the same each time
		ZLine[] s = mouthFrom(all, i, j, true, barriers), e = mouthFrom(all, i, j, false, barriers);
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

	private static ZLine[] mouthFrom(List<ZLine> all, int i, int j, boolean fromStart, List<BarrierSides.Line> barriers)
	{
		// from the first line outside the run out to a barrier (past those with none, a
		// gap in the barrier, within MOUTH_OUT) inward, the first line there already
		// whose corner on its barrier a line on the other leg reaches before its own:
		// the same lines each time the zipper is worked out, as the segments are split
		int way = fromStart ? 1 : -1;
		int outside = fromStart ? i - 1 : j + 1;
		// (and past those at the seam with the other leg: it goes on out to a barrier)
		while (outside >= 0 && outside < all.size() && !mouthLine(all.get(outside)) && seamOn(all, outside, i, j))
			outside -= way;
		for (int n = 0; n < MOUTH_OUT && outside >= 0 && outside < all.size() && !mouthLine(all.get(outside)); n++)
			outside -= way;
		if (outside < 0 || outside >= all.size() || !mouthLine(all.get(outside)))
			return null;
		int other0 = fromStart ? j : i;
		ZLine[] found = null;
		for (int k = outside; k >= 0 && k < all.size() && (fromStart ? k <= i + MOUTH_LEFT : k >= j - MOUTH_LEFT); k += way)
		{
			ZLine a = all.get(k);
			if (Double.isNaN(a.rail))
				continue;
			double[] q = corner(a, limit(a));
			// the run's lines at its other end, and those past it
			List<ZLine> other = new ArrayList<ZLine>();
			int wide = 12 + Math.abs(k - (fromStart ? i : j));
			for (int o = Math.max(0, other0 - wide); o < Math.min(all.size(), other0 + wide); o++)
				if (Math.abs(all.get(o).along - a.along) > 4 && (fromStart ? all.get(o).along > a.along : all.get(o).along < a.along))
					other.add(all.get(o));
			ZLine b = through(other, q);
			if (b == null)
				continue;
			// a line put between two: how far out it meets a barrier itself
			if (barriers != null && b.added && !other.contains(b))
			{
				double rail = crossing(b, barriers);
				b.rail = Double.isNaN(rail) || rail > REACH ? Double.NaN : rail;
			}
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
			// (the one nearest the run: where the seam meets the barrier, not one further
			// out, whose corner the seam would have to come back out to)
			found = a.along < b.along ? new ZLine[] { a, b } : new ZLine[] { b, a };
		}
		return found;
	}

	/**
	 * @return whether the line just outside the run is at the seam with the run's
	 *         other leg (past it): the seam going on there, to its barrier further out
	 */
	private static boolean seamOn(List<ZLine> all, int k, int i, int j)
	{
		ZLine l = all.get(k);
		if (Double.isNaN(l.aF))
			return false;
		return k < i ? l.aF > all.get(j).along - 1 : l.aF < all.get(i).along + 1;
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

	/** @return the box round the points: least x, least y, most x, most y */
	private static double[] box(double[][] q)
	{
		double[] b = { Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY };
		for (double[] p : q)
		{
			b[0] = Math.min(b[0], p[0]);
			b[1] = Math.min(b[1], p[1]);
			b[2] = Math.max(b[2], p[0]);
			b[3] = Math.max(b[3], p[1]);
		}
		return b;
	}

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

	/** @return the holes in the quads' union bigger than min, m^2 */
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

	/** an overlap or a hole in a finished zipper smaller than this is let be (its corners rounded off), m^2 */
	static final double			FLAW	= 0.1;
	/** how much bigger the quads are made for finding the holes between them, m */
	private static final double	HAIRLINE	= 0.01;
	/** a segment ending this near a zipper's end is looked at with it, m */
	private static final double	OUTSIDE	= 1;

	/**
	 * Finds the finished zippers whose sides overlap or leave a hole (Result.flawed), the
	 * sides just outside them too, on the track as it is now: the import does once it has
	 * done everything to the sides. Seen from above, step by step as the game builds them,
	 * whatever their heights. The track's shapes must be up to date.
	 *
	 * @param trackContext the track
	 * @param result what the zippers gave: its flawed ones filled in
	 */
	public static void findFlaws(TrackContext trackContext, Result result)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		// (measured as the plan's, that the zippers' ends are from)
		double[] alongStart = BarrierSides.segmentStarts(segments);
		result.flawed.clear();
		for (double[] zipper : result.finished)
		{
			int hand = (int) zipper[0];
			List<double[][]> sides = new ArrayList<double[][]>(), beside = new ArrayList<double[][]>();
			List<Double> at = new ArrayList<Double>();
			for (int s = 0; s < segments.size(); s++)
			{
				Point3D[] p = segments.get(s).getPoints();
				if (p == null || alongStart[s + 1] < zipper[1] - OUTSIDE || alongStart[s] > zipper[2] + OUTSIDE)
					continue;
				int steps = p.length / STEP_POINTS;
				for (int k = 0; k < steps; k++)
				{
					sides.add(part(p, k, hand == 0 ? 8 : 20));
					at.add(alongStart[s] + (alongStart[s + 1] - alongStart[s]) * (k + 0.5) / steps);
					// the road, and the border between it and the side
					beside.add(part(p, k, 0));
					beside.add(part(p, k, hand == 0 ? 4 : 16));
				}
			}
			double[] flaws = flaws(sides, beside);
			if (flaws[0] + flaws[1] == 0)
				continue;
			double worst = at.get((int) flaws[2]);
			result.flawed.add(new double[] { hand, zipper[1], zipper[2], flaws[0], flaws[1], worst });
		}
	}

	/** how many of its points a segment has for each of its steps: 4 for each part across it (Segment.calcShape) */
	private static final int	STEP_POINTS	= 28;

	/** @return the four corners, from above, of a part of a segment's step: its points from this one on */
	private static double[][] part(Point3D[] p, int step, int from)
	{
		double[][] q = new double[4][];
		for (int c = 0; c < 4; c++)
		{
			Point3D point = p[step * STEP_POINTS + from + c];
			q[c] = new double[] { point.x, point.y };
		}
		return q;
	}

	/** @return a quad with each of its corners moved this far away from its middle */
	private static double[][] grown(double[][] q, double by)
	{
		double x = 0, y = 0;
		for (double[] p : q)
		{
			x += p[0] / q.length;
			y += p[1] / q.length;
		}
		double[][] out = new double[q.length][];
		for (int i = 0; i < q.length; i++)
		{
			double d = Math.hypot(q[i][0] - x, q[i][1] - y), f = d < 1e-9 ? 1 : 1 + by / d;
			out[i] = new double[] { x + (q[i][0] - x) * f, y + (q[i][1] - y) * f };
		}
		return out;
	}

	/**
	 * What's wrong with a finished zipper: its sides may only touch, and leave nothing
	 * between them.
	 *
	 * @param quads its sides one after another, each a quad, its corners in order
	 * @param beside what else covers the ground there: the road and its borders
	 * @return how much of the sides overlaps, leaving out those next to each other, and how big
	 *         the holes they and the road go round are, m^2 (each of FLAW at least), then which
	 *         of the sides is at the biggest
	 */
	static double[] flaws(List<double[][]> quads, List<double[][]> beside)
	{
		double overlap = 0, open = 0, biggest = 0;
		int worst = 0;
		List<Area> areas = new ArrayList<Area>();
		List<java.awt.geom.Rectangle2D> boxes = new ArrayList<java.awt.geom.Rectangle2D>();
		for (double[][] q : quads)
		{
			areas.add(new Area(path(q)));
			boxes.add(areas.get(areas.size() - 1).getBounds2D());
		}
		for (int i = 0; i < quads.size(); i++)
			for (int j = i + 2; j < quads.size(); j++)
			{
				if (!boxes.get(i).intersects(boxes.get(j)))
					continue;
				Area both = new Area(areas.get(i));
				both.intersect(areas.get(j));
				double area = both.isEmpty() ? 0 : area(both);
				if (area < FLAW)
					continue;
				overlap += area;
				if (area > biggest)
				{
					biggest = area;
					worst = i;
				}
			}
		// (each a little bigger, so a hairline between two that touch is no gap: it would
		// open a hole to the outside, or be one)
		List<double[][]> covered = new ArrayList<double[][]>();
		for (double[][] q : quads)
			covered.add(grown(q, HAIRLINE));
		for (double[][] q : beside)
			covered.add(grown(q, HAIRLINE));
		for (double[][] hole : holes(covered, FLAW))
		{
			double area = Math.abs(signedArea(hole));
			open += area;
			if (area <= biggest)
				continue;
			biggest = area;
			double nearest = Double.MAX_VALUE;
			for (int k = 0; k < quads.size(); k++)
			{
				double d = Double.MAX_VALUE;
				for (double[] p : quads.get(k))
					d = Math.min(d, distanceToRing(p, hole));
				if (d < nearest)
				{
					nearest = d;
					worst = k;
				}
			}
		}
		return new double[] { overlap, open, worst };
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

	/** a way of zipping part of the run not checked yet: a block b (null: line k on its own, or with k < 0 no line) and the rest r after it, and what it costs */
	private static final class Way
	{
		final double	cost;
		final Sol		b, r;
		final int		k;

		Way(double cost, Sol b, Sol r, int k)
		{
			this.cost = cost;
			this.b = b;
			this.r = r;
			this.k = k;
		}
	}

	private static final Comparator<Way>	WAY_COST	= new Comparator<Way>()
	{
		@Override
		public int compare(Way a, Way b)
		{
			return Double.compare(a.cost, b.cost);
		}
	};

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

	/**
	 * @return the K cheapest, each zipper once: the same pairs reached two ways (a line
	 *         left out at either of two levels, say) are one, the cheaper kept. Copies of
	 *         one zipper would fill the K kept, and when it doesn't fit, nothing would.
	 */
	private static List<Sol> best(List<Sol> out)
	{
		Collections.sort(out, COST);
		List<Sol> kept = new ArrayList<Sol>();
		java.util.Set<String> seen = new java.util.HashSet<String>();
		for (Sol s : out)
		{
			if (kept.size() >= K)
				break;
			if (seen.add(pairsKey(s.pairs)))
				kept.add(s);
		}
		return kept;
	}

	/** @return the pairs as one text, the same for the same pairs in any order */
	private static String pairsKey(List<int[]> pairs)
	{
		long[] keys = new long[pairs.size()];
		for (int i = 0; i < keys.length; i++)
			keys[i] = (long) pairs.get(i)[0] * 100000 + pairs.get(i)[1];
		java.util.Arrays.sort(keys);
		return java.util.Arrays.toString(keys);
	}

	/** the best zippers of the lines: nested pairs, every segment end in one (or on its own outside them) */
	private static final class Solver
	{
		final List<ZLine>				c;
		final int						n;
		final boolean[]					hard;
		final int[]						pre;
		/** how far out each line may go: short of its step's curve's centre, as the track's lines have it (see centreReach) */
		final double[]					reach;
		/** where the last zipper invalid turned down didn't fit (for a sketch): lines, each a run of points */
		final List<double[][]>			where	= new ArrayList<double[][]>();
		final Map<Long, double[]>		corners	= new HashMap<Long, double[]>();
		final Map<Long, List<Sol>>		memoS	= new HashMap<Long, List<Sol>>(), memoB = new HashMap<Long, List<Sol>>(),
			memoI = new HashMap<Long, List<Sol>>();
		static final double[]			NONE	= new double[0];

		/**
		 * whether ways of zipping part of the run whose sides overlap are left out as it
		 * goes (overlaps): otherwise only valid finds them, on whole zippers, and where the
		 * cheapest ways all overlap in one place (a long side whose straight outer edge
		 * cuts across a curved seam, say), all the best kept do and none fits
		 */
		final boolean					prune;

		/**
		 * @param c the lines it may use
		 * @param run the track's own (its steps' lines), whose curves' centres stop them
		 */
		Solver(List<ZLine> c, List<ZLine> run, boolean prune)
		{
			this.c = c;
			this.prune = prune;
			n = c.size();
			hard = new boolean[n];
			pre = new int[n + 1];
			reach = new double[n];
			for (int i = 0; i < n; i++)
			{
				hard[i] = c.get(i).end;
				pre[i + 1] = pre[i] + (hard[i] ? 1 : 0);
				reach[i] = centreReach(run, c.get(i));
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
				double t = Math.min(Math.min(l.seam, limit(l)), reach[a]);
				return t > 0.05 ? new double[] { l.base[0] + l.dir[0] * t, l.base[1] + l.dir[1] * t, t, t } : null;
			}
			long k = key(a, b);
			double[] r = corners.get(k);
			if (r == null)
			{
				// (none past where zipRun would stop either line: see valid)
				double[] m = meet(c.get(a), c.get(b));
				r = m != null && m[2] <= Math.min(limit(c.get(a)), reach[a] + 2 * TIP_SHORT) + 1e-9
					&& m[3] <= Math.min(limit(c.get(b)), reach[b] + 2 * TIP_SHORT) + 1e-9 ? m : NONE;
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
					List<int[]> pairs = join(Collections.singletonList(new int[] { i, k }), r.pairs);
					// (its sides where it meets what's inside it: none overlapping another of its
					// sides, as valid would find of any zipper with it in it)
					if (prune && overlaps(pairs, r.first < 0 && !r.pairs.isEmpty() ? null : new int[] { 0, -1 }))
						continue;
					out.add(new Sol(base + r.cost, pairs, i, q, k, q));
				}
			}
			memo = best(out);
			memoB.put(key, memo);
			return memo;
		}

		/**
		 * the zippers of the lines from i to j: blocks one after another, and segment ends
		 * on their own. Each way of putting them together is checked (no line of one part
		 * touching the other's) in order of cost only until K pass: the K best that pass,
		 * as checking them all and keeping the K best would give (most of the checks, and
		 * nearly all of the zipper's time, went on ways that were then dropped).
		 */
		List<Sol> S(int i, int j)
		{
			if (i > j)
				return Collections.singletonList(EMPTY);
			long key = key(i, j);
			List<Sol> memo = memoS.get(key);
			if (memo != null)
				return memo;
			List<Way> ways = new ArrayList<Way>();
			if (!hard[i])
				for (Sol r : S(i + 1, j))
					ways.add(new Way(r.cost, null, r, -1));
			else if (cor(i, i) != null)
				for (Sol r : S(i + 1, j))
					ways.add(new Way(FREE + r.cost, null, r, i));
			for (int k = i + 1; k <= j; k++)
				for (Sol b : B(i, k))
					for (Sol r : S(k + 1, j))
						ways.add(new Way(b.cost + r.cost, b, r, k));
			// (sorted keeping the order they were made in where they cost the same, as best does)
			Collections.sort(ways, WAY_COST);
			List<Sol> out = new ArrayList<Sol>();
			// (each zipper once, as best keeps them)
			java.util.Set<String> seen = new java.util.HashSet<String>();
			double[] alone = null;
			List<int[]> me = null;
			for (Way w : ways)
			{
				if (out.size() >= K)
					break;
				Sol r = w.r;
				if (w.b == null && w.k < 0)
				{
					// line i isn't a segment end: the rest as they are
					if (seen.add(pairsKey(r.pairs)))
						out.add(r);
					continue;
				}
				if (w.b == null)
				{
					// segment end i on its own
					if (alone == null)
					{
						alone = q(cor(i, i));
						me = Collections.singletonList(new int[] { i, i });
					}
					List<int[]> pairs = join(me, r.pairs);
					if (seen.contains(pairsKey(pairs)) || r.first >= 0 && (!apart(me, r.pairs) || prune && overlaps(pairs, new int[] { 0 })))
						continue;
					seen.add(pairsKey(pairs));
					out.add(new Sol(w.cost, pairs, i, alone, r.last >= 0 ? r.last : i, r.last >= 0 ? r.lc : alone));
					continue;
				}
				Sol b = w.b;
				int k = w.k;
				List<int[]> pairs = join(b.pairs, r.pairs);
				if (seen.contains(pairsKey(pairs)))
					continue;
				if (r.first >= 0 && !Zipper.apart(c.get(k), b.lc, c.get(r.first), r.fc))
					continue;
				if (r.first >= 0 && !apart(b.pairs, r.pairs))
					continue;
				// (the side between the block's last line and the rest's first: none
				// overlapping another, as valid would find of any zipper with these in it)
				if (prune && r.first >= 0 && overlaps(pairs, new int[] { chosen(b.pairs).size() - 1 }))
					continue;
				seen.add(pairsKey(pairs));
				out.add(new Sol(w.cost, pairs, i, b.fc, r.last >= 0 ? r.last : k, r.last >= 0 ? r.lc : b.lc));
			}
			memoS.put(key, out);
			return out;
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

		/**
		 * @param at which of the sides between the pairs' lines (in order along the track,
		 *            as valid makes them) to look at: their indexes, -1 the last; null all
		 * @return whether one of them isn't simple, or overlaps another of the sides, as
		 *         valid would find: then no zipper with these pairs in it is valid (the sides
		 *         between them are the same in it), so the zipper leaves them out early, and
		 *         its best ones kept aren't all ones that fail there
		 */
		boolean overlaps(List<int[]> pairs, int[] at)
		{
			List<double[][]> quads = quads(pairs);
			int n = quads.size();
			for (int t = 0; t < (at == null ? n : at.length); t++)
			{
				int a = at == null ? t : at[t] < 0 ? n + at[t] : at[t];
				if (a < 0 || a >= n)
					continue;
				double[][] qa = quads.get(a);
				if (!simple(qa))
					return true;
				if (Math.abs(signedArea(qa)) < 1e-9)
					continue;
				double[] box = box(qa);
				for (int b = 0; b < n; b++)
				{
					if (b == a)
						continue;
					double[][] qb = quads.get(b);
					if (Math.abs(signedArea(qb)) < 1e-9)
						continue;
					double[] other = box(qb);
					if (box[0] >= other[2] || other[0] >= box[2] || box[1] >= other[3] || other[1] >= box[3])
						continue;
					Area x = new Area(path(qa));
					x.intersect(new Area(path(qb)));
					if (!x.isEmpty() && area(x) > 1e-6)
						return true;
				}
			}
			return false;
		}

		/** @return the sides between the pairs' lines, in order along the track: as valid makes them */
		List<double[][]> quads(List<int[]> pairs)
		{
			List<Object[]> ls = chosen(pairs);
			List<double[][]> quads = new ArrayList<double[][]>();
			Snap snap = new Snap();
			for (int k = 0; k + 1 < ls.size(); k++)
			{
				ZLine l1 = (ZLine) ls.get(k)[0], l2 = (ZLine) ls.get(k + 1)[0];
				quads.add(new double[][] { l1.base, l2.base, snap.at(corner(l2, (Double) ls.get(k + 1)[1])), snap.at(corner(l1, (Double) ls.get(k)[1])) });
			}
			return quads;
		}

		/** @return whether the pairs make sides that neither cross, overlap nor leave holes, every corner shared */
		boolean valid(List<int[]> pairs)
		{
			return invalid(pairs) == null;
		}

		/**
		 * @return why the pairs don't make sides that neither cross, overlap nor leave
		 *         holes, every corner shared (for the trace: the kind, then where, after a
		 *         colon); null when they do
		 */
		String invalid(List<int[]> pairs)
		{
			where.clear();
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
					{
						where.add(new double[][] { ((ZLine) segs.get(x)[0]).base, (double[]) segs.get(x)[1] });
						where.add(new double[][] { ((ZLine) segs.get(y)[0]).base, (double[]) segs.get(y)[1] });
						return String.format(java.util.Locale.US, "lines crossing on the way to their corners: %.2f and %.2f", ((ZLine) segs.get(x)[0]).along,
							((ZLine) segs.get(y)[0]).along);
					}
			List<Object[]> ls = chosen(pairs);
			// no corner past its step's curve's centre, where the step's two lines meet:
			// zipRun stops the side a little short of there (the game would fold it over),
			// and a corner it shares wouldn't be shared then (one there, as a nose's lines
			// all have theirs, is stopped only TIP_SHORT short of it)
			for (int k = 0; k + 1 < ls.size(); k++)
			{
				double[] x = meet((ZLine) ls.get(k)[0], (ZLine) ls.get(k + 1)[0]);
				if (x != null && x[2] > TIP_SHORT && x[3] > TIP_SHORT
					&& ((Double) ls.get(k)[1] > x[2] + TIP_SHORT || (Double) ls.get(k + 1)[1] > x[3] + TIP_SHORT))
				{
					boolean first = (Double) ls.get(k)[1] > x[2] + TIP_SHORT;
					ZLine l = (ZLine) ls.get(first ? k : k + 1)[0];
					where.add(new double[][] { l.base, corner(l, (Double) ls.get(first ? k : k + 1)[1]) });
					where.add(new double[][] { { x[0], x[1] } });
					return String.format(java.util.Locale.US, "a corner past its step's curve's centre: %.2f, %.2f m out, the centre %.2f m",
						((ZLine) ls.get(first ? k : k + 1)[0]).along, (Double) ls.get(first ? k : k + 1)[1], first ? x[2] : x[3]);
				}
			}
			List<double[][]> quads = new ArrayList<double[][]>();
			Snap snap = new Snap();
			for (int k = 0; k + 1 < ls.size(); k++)
			{
				ZLine l1 = (ZLine) ls.get(k)[0], l2 = (ZLine) ls.get(k + 1)[0];
				quads.add(new double[][] { l1.base, l2.base, snap.at(corner(l2, (Double) ls.get(k + 1)[1])), snap.at(corner(l1, (Double) ls.get(k)[1])) });
			}
			for (int k = 0; k < quads.size(); k++)
				if (!simple(quads.get(k)) && where.add(ring(quads.get(k))))
					return String.format(java.util.Locale.US, "a side folded over: %.2f-%.2f", ((ZLine) ls.get(k)[0]).along, ((ZLine) ls.get(k + 1)[0]).along);
			for (int a = 0; a < quads.size(); a++)
				for (int b = a + 1; b < quads.size(); b++)
				{
					if (Math.abs(signedArea(quads.get(a))) < 1e-9 || Math.abs(signedArea(quads.get(b))) < 1e-9)
						continue;
					Area x = new Area(path(quads.get(a)));
					x.intersect(new Area(path(quads.get(b))));
					if (!x.isEmpty() && area(x) > 1e-6 && where.add(ring(quads.get(a))) && where.add(ring(quads.get(b))))
						return String.format(java.util.Locale.US, "sides overlapping: %.2f-%.2f and %.2f-%.2f", ((ZLine) ls.get(a)[0]).along, ((ZLine) ls.get(a + 1)[0]).along,
							((ZLine) ls.get(b)[0]).along, ((ZLine) ls.get(b + 1)[0]).along);
				}
			List<double[][]> holes = holes(quads, 1e-6);
			if (!holes.isEmpty())
			{
				double[] at = holes.get(0)[0];
				where.add(ring(holes.get(0)));
				return String.format(java.util.Locale.US, "a hole between the sides: at (%.2f, %.2f)", at[0], at[1]);
			}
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
						if (!vertex && distanceToRing(v, quads.get(b)) < 1e-3 && where.add(new double[][] { v }) && where.add(ring(quads.get(b))))
							return String.format(java.util.Locale.US, "a corner not shared (on another side's edge): at (%.2f, %.2f)", v[0], v[1]);
					}
			return null;
		}
	}
}
