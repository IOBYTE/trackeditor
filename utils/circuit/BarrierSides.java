package utils.circuit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import utils.SegmentVector;
import utils.check.TrackContext;
import utils.undo.UndoInterface;

/**
 * Sides that follow real barriers (from OpenStreetMap, see utils.geo.Barriers):
 * every SAMPLE meters along each side, the nearest barrier straight out from the
 * border's edge, within a distance. A segment where most of the side finds one
 * gets its side's widths and its barrier from it, and with spline sides (CSR,
 * experimental: TrackContext.getVariableBorderWidth) a spline through where the
 * barrier is, so its outer edge follows it between the segment's ends too. The
 * pit lane's side, from its entry to its exit, is left as it is: the pit lane is
 * there.
 */
public class BarrierSides
{
	/** how far apart along the side the barrier is looked for, m */
	public static final double	SAMPLE			= 2;
	/** how much of a segment's side has to find a barrier for the segment to follow it */
	public static final double	MATCHED			= 0.6;
	/** the nearest a barrier can be to the border's edge and count, m */
	public static final double	NEAREST			= 0.3;
	/** how far the spline's points may be from where the barrier was found, m */
	public static final double	SIMPLIFY		= 0.03;
	/** barrier heights when OpenStreetMap has none and the side has none of its own of that style, m */
	public static final double	WALL_HEIGHT		= 1, FENCE_HEIGHT = 3;
	/** a barrier's width when the side and the Main Track have none, m */
	public static final double	WALL_WIDTH		= 0.25;

	/** a barrier line in the editor's frame (m), as the track builds it */
	public static final class Line
	{
		public final String		style, kind;
		public final double		height;
		public final double[][]	points;

		public Line(String style, String kind, double height, double[][] points)
		{
			this.style = style;
			this.kind = kind;
			this.height = height;
			this.points = points;
		}
	}

	/** what a segment's side gets */
	public static final class Change
	{
		public final Segment		segment;
		public final boolean		right;
		public double				startWidth, endWidth;
		public String				style;
		/** the barrier's height, m: NaN to keep the side's (a side with no barrier) */
		public double				height	= Double.NaN;
		/** the barrier's width, m: NaN to keep the side's (a side with no barrier) */
		public double				barrierWidth	= Double.NaN;
		/** in the segment's start frame, x along, y out (see SplineSides.toLocal); null without spline sides */
		public List<double[]>		points;
		/**
		 * whether it has no barrier beside it (gaps): an ordinary side, or (bridge)
		 * part of the spline of the sides beside it when they meet another part's side
		 */
		public boolean				gap, bridge;
		/** whether the side's width steps at the segment's start: a barrier ends or starts there (SegmentSide.splineStep) */
		public boolean				step;
		/** whether it mostly meets another part of the track's side, not a barrier (it gets no barrier) */
		public boolean				midline;
		/** how much of the side found a barrier, 0 to 1, and of what kinds, m each */
		public double				found;
		public Map<String, Double>	kinds	= new LinkedHashMap<String, Double>();
		/** the samples at its start and end lines, and the barriers it follows there (null at another part's side), for steps */
		Sample						startSample, endSample;
		Line						startLine, endLine;

		Change(Segment segment, boolean right)
		{
			this.segment = segment;
			this.right = right;
		}
	}

	/** the matches for a track: the changes, and what was found, for showing before applying */
	public static final class Plan
	{
		public final List<Change>	changes		= new ArrayList<Change>();
		/** for each hand (0 left, 1 right): its length, and how much of it follows a barrier, m */
		public final double[]		sideLength	= new double[2], following = new double[2];
		/** for each hand: the segments, and how many follow a barrier */
		public final int[]			segments	= new int[2], matched = new int[2];
		/** m of each kind each hand follows */
		public final List<Map<String, Double>>	kinds	= Arrays.asList(new LinkedHashMap<String, Double>(), new LinkedHashMap<String, Double>());
		/** for each hand: how much side has a barrier no further than BEYOND past the limit, m */
		public final double[]		beyond		= new double[2];
		/** the limit the plan was made with, m */
		public double				maxDistance;
		/**
		 * where along the track (its middle, m from its start) a barrier ends, or one
		 * starts that no other overlaps: segment ends go there (see BarrierSplits),
		 * so the side's width steps where the barrier does
		 */
		public final List<Double>	ends		= new ArrayList<Double>();
		/** where each segment starts along the track, m, and the lap's length last */
		public double[]				alongStart;
		/** for each hand: the segments with no barrier beside them (gaps), and how much side, m */
		public final int[]			gaps		= new int[2];
		public final double[]		gapLength	= new double[2];
		/** whether the changes include spline sides */
		public boolean				splines;
		/** for each hand: how much side ends halfway to another part of the track, not at a barrier, m */
		public final double[]		midline		= new double[2];
		/** the pit lane's side, left as it is, or null */
		public String				pitSide;
		/** how many side heights sideHeights set (CSR, experimental) */
		public int					heights;
	}

	private static final int[]	INNER_START	= { Segment.LEFT_SIDE_START_RIGHT, Segment.RIGHT_SIDE_START_LEFT };
	private static final int[]	INNER_END	= { Segment.LEFT_SIDE_END_RIGHT, Segment.RIGHT_SIDE_END_LEFT };

	/** one place along a side where a barrier was looked for */
	private static final class Sample
	{
		double[]	at, normal;
		/** where the barrier is, how far out, its line; null when none was found */
		double[]	hit;
		double		distance;
		Line		line;
		/** whether hit isn't a barrier but where another part of the track's road is as near (territory) */
		boolean		midline;
		/** whether another part of the track's road is as near as its own right at the border's edge: no room for a side */
		boolean		pinched;
		/** how much of the side it stands for, m */
		double		weight;
		/** how far along the track it is, m, along the road's middle */
		double		along;
	}

	/**
	 * @param lines the barriers, in the editor's frame
	 * @param maxDistance the farthest out from the border's edge a barrier can be, m
	 * @return what each segment's sides would get: the segments must have their
	 *         points (calcShape)
	 */
	public static Plan plan(TrackContext trackContext, List<Line> lines, double maxDistance)
	{
		return plan(trackContext, lines, maxDistance, false);
	}

	/**
	 * @param gaps whether the sides with no barrier beside them get no barrier (see
	 *        noBarrierStyle), their edges going on from the sides beside them
	 */
	public static Plan plan(TrackContext trackContext, List<Line> lines, double maxDistance, boolean gaps)
	{
		Plan plan = new Plan();
		plan.maxDistance = maxDistance;
		plan.splines = trackContext.getVariableBorderWidth();
		SegmentVector segments = trackContext.getTrackData().getSegments();
		boolean[][] pitSide = pitSide(trackContext, plan);
		String none = noBarrierStyle(trackContext);
		gaps &= none != null;
		double[] alongStart = new double[segments.size() + 1];
		double[][] road = roadEdges(segments, alongStart);
		double lapLength = alongStart[segments.size()];
		plan.alongStart = alongStart;
		for (int hand = 0; hand < 2; hand++)
		{
			boolean right = hand == 1;
			List<List<Sample>> all = new ArrayList<List<Sample>>();
			boolean[] matched = new boolean[segments.size()];
			List<Sample> lap = new ArrayList<Sample>();
			RoadGrid grid = plan.splines ? new RoadGrid(road) : null;
			for (int s = 0; s < segments.size(); s++)
			{
				List<Sample> samples = samples(segments.get(s), hand, alongStart[s]);
				all.add(samples);
				for (Sample sample : samples)
				{
					plan.sideLength[hand] += sample.weight;
					if (pitSide[hand][s])
						continue;
					double ahead = roadAhead(sample, road);
					if (cast(sample, lines, Math.min(maxDistance, ahead)) && !ours(sample, road, lapLength))
					{
						sample.hit = null;
						sample.line = null;
					}
					// none: is there one a little further out, past the limit?
					if (sample.hit == null && maxDistance < ahead && cast(sample, lines, Math.min(maxDistance + BEYOND, ahead)))
					{
						if (ours(sample, road, lapLength))
							plan.beyond[hand] += sample.weight;
						sample.hit = null;
						sample.line = null;
					}
					// a barrier further out than another part of the track is halfway to, or
					// none before that part's road: the side ends halfway
					if (grid != null && (sample.hit != null || ahead <= maxDistance))
						territory(sample, grid, sample.hit != null ? sample.distance : Math.min(maxDistance, ahead));
				}
				lap.addAll(samples);
				plan.segments[hand]++;
			}
			List<Double> handEnds = new ArrayList<Double>();
			barrierEnds(lap, handEnds);
			plan.ends.addAll(handEnds);
			dropJumps(lap);
			if (plan.splines)
				followBetween(lap);
			for (List<Sample> samples : all)
				dropEndJumps(samples);
			for (int s = 0; s < segments.size(); s++)
			{
				List<Sample> samples = all.get(s);
				double length = 0, found = 0;
				for (Sample sample : samples)
				{
					length += sample.weight;
					if (sample.hit != null)
						found += sample.weight;
				}
				matched[s] = !pitSide[hand][s] && length > 0 && found / length >= MATCHED && hits(samples) >= 2;
			}
			for (int s = 0; s < segments.size(); s++)
			{
				if (!matched[s])
					continue;
				Segment segment = segments.get(s);
				List<Sample> samples = all.get(s);
				Change change = new Change(segment, right);
				for (double e : handEnds)
					change.step |= Math.abs(e - alongStart[s]) < STEP_NEAR;
				GameSides.State state = GameSides.of(segment, right, trackContext);
				// its own width, set: one that isn't set is the side before's, and after a
				// side with no barrier that's none (0), which would build nothing
				SegmentSide main = right ? trackContext.getTrackData().getMainTrack().getRight() : trackContext.getTrackData().getMainTrack().getLeft();
				change.barrierWidth = state.barrierWidth > 0 ? state.barrierWidth
					: main.getBarrierWidth() > 0 ? main.getBarrierWidth() : WALL_WIDTH;
				double half = change.barrierWidth / 2;
				Sample first = firstHit(samples, false), last = firstHit(samples, true);
				change.startWidth = Math.max(0, first.distance - (first.midline ? 0 : half));
				change.endWidth = Math.max(0, last.distance - (last.midline ? 0 : half));
				change.startSample = samples.get(0);
				change.endSample = samples.get(samples.size() - 1);
				change.startLine = first.midline ? null : first.line;
				change.endLine = last.midline ? null : last.line;
				// the style most of it is, and the height OpenStreetMap gives it (the middle one)
				Map<String, Double> styles = new LinkedHashMap<String, Double>();
				List<Double> heights = new ArrayList<Double>();
				double length = 0, found = 0, midline = 0;
				for (Sample sample : samples)
				{
					length += sample.weight;
					if (sample.hit == null || sample.weight <= 0)
						continue;
					found += sample.weight;
					if (sample.midline)
					{
						midline += sample.weight;
						continue;
					}
					add(styles, sample.line.style, sample.weight);
					add(change.kinds, sample.line.kind, sample.weight);
					add(plan.kinds.get(hand), sample.line.kind, sample.weight);
					if (!Double.isNaN(sample.line.height))
						heights.add(sample.line.height);
				}
				change.found = found / length;
				plan.midline[hand] += midline;
				change.style = styles.isEmpty() ? null : most(styles);
				if (change.style == null || (midline > found - midline && none != null))
				{
					// mostly where it meets another part of the track's side: no barrier
					// (or the side's own, in a game that has none)
					change.style = none != null ? none : state.barrierStyle;
					change.midline = true;
				}
				else if (!heights.isEmpty())
				{
					java.util.Collections.sort(heights);
					change.height = heights.get(heights.size() / 2);
				}
				else if (change.style.equals(state.barrierStyle) && state.barrierHeight > 0)
					change.height = state.barrierHeight;
				else if (change.style.equals(main.getBarrierStyle()) && main.getBarrierHeight() > 0)
					change.height = main.getBarrierHeight();
				else
					change.height = change.style.equals(utils.geo.Barriers.FENCE) ? FENCE_HEIGHT : WALL_HEIGHT;
				if (plan.splines)
					change.points = points(segment, right, samples, half);
				plan.changes.add(change);
				plan.matched[hand]++;
				plan.following[hand] += length;
			}
			if (gaps)
				gaps(plan, trackContext, all, matched, pitSide[hand], right, none);
		}
		// a step wherever the barrier the side follows changes (barrierEnds leaves out
		// barriers in pieces end to end): no spline goes on from one barrier to the
		// next, nor across a gap; not where it meets another part's side, which it
		// goes on along
		for (Change c : plan.changes)
		{
			if (!c.step)
				continue;
			int s = segments.indexOf(c.segment);
			Segment previous = segments.get((s - 1 + segments.size()) % segments.size());
			Change before = null;
			for (Change o : plan.changes)
				if (o.segment == previous && o.right == c.right)
					before = o;
			c.step = before != null && !before.midline && !c.midline;
			// the step square across where the barriers end and start: each side's corner
			// on the line between the segments where its barrier is, or its end is
			if (c.step && !c.gap && c.startLine != null)
			{
				double w = across(c.startSample, c.startLine);
				if (!Double.isNaN(w))
					c.startWidth = Math.max(0, w - c.barrierWidth / 2);
			}
			if (c.step && !before.gap && before.endLine != null)
			{
				double w = across(before.endSample, before.endLine);
				if (!Double.isNaN(w))
					before.endWidth = Math.max(0, w - before.barrierWidth / 2);
			}
		}
		return plan;
	}

	/** how far past the limit plan looks for barriers to tell about, m */
	public static final double	BEYOND	= 60;

	/** the most side, m, with no barrier between two that meet another part's side, that their spline goes on along */
	public static final double	BRIDGE	= 60;

	/**
	 * The sides with no barrier beside them: no barrier, and an ordinary side (no
	 * spline goes on across a gap in a barrier: it's where the barrier stops), as
	 * wide as the Main Track's side. Where it meets a side that follows a barrier
	 * the side's width steps, so no barrier is built across the gap. Beside a side
	 * that meets another part's side (no barrier there either) it goes on from it,
	 * and a stretch of at most BRIDGE between two such is part of their spline.
	 */
	private static void gaps(Plan plan, TrackContext trackContext, List<List<Sample>> all, boolean[] matched, boolean[] pit, boolean right, String none)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int n = segments.size();
		int hand = right ? 1 : 0;
		Change[] byIndex = new Change[n];
		for (Change c : plan.changes)
			if (c.right == right)
				byIndex[segments.indexOf(c.segment)] = c;
		for (int s = 0; s < n; s++)
		{
			if (matched[s] || pit[s])
				continue;
			Segment segment = segments.get(s);
			GameSides.State state = GameSides.of(segment, right, trackContext);
			Change change = new Change(segment, right);
			// the sides beside it that follow a barrier, round the lap (not past the pits),
			// and how much side with no barrier there is between them
			int before = s, after = s;
			double gap = 0, stretch = 0;
			for (int k = 0; k < n; k++)
			{
				before = (before + n - 1) % n;
				if (matched[before] || pit[before])
					break;
			}
			for (int k = 0; k < n; k++)
			{
				after = (after + 1) % n;
				if (matched[after] || pit[after])
					break;
			}
			boolean pinched = false;
			for (int k = (before + 1) % n; k != after; k = (k + 1) % n)
			{
				stretch += segments.get(k).getLength();
				for (Sample sample : all.get(k))
				{
					gap += sample.weight;
					pinched |= sample.pinched;
				}
			}
			// segments too short to tell (shorter than the samples' spacing) between two
			// sides that follow a barrier: the barriers overlap there (closeGaps), and they
			// follow the one after, as it starts
			Change first = byIndex[before], last = byIndex[after];
			if (stretch < CLOSE_GAP && before != s && first != null && last != null && !first.midline && !last.midline)
			{
				change.style = last.style;
				change.height = last.height;
				change.barrierWidth = last.barrierWidth;
				change.startWidth = change.endWidth = last.startWidth;
				change.kinds.putAll(last.kinds);
				change.found = 1;
				plan.changes.add(change);
				continue;
			}
			change.style = none;
			change.gap = true;
			// the Main Track's side width (not a width a barrier gave it before), no
			// wider than where another part of the track's side is, nor past the center of
			// a curve it's the inside of: it steps where the barriers beside it are
			SegmentSide main = right ? trackContext.getTrackData().getMainTrack().getRight() : trackContext.getTrackData().getMainTrack().getLeft();
			double width = main.getSideStartWidth() > 0 ? main.getSideStartWidth() : GAP_WIDTH;
			for (Sample sample : all.get(s))
			{
				plan.gapLength[hand] += sample.weight;
				if (sample.hit != null && sample.midline)
					width = Math.min(width, sample.distance);
			}
			if (segment instanceof Curve && right == segment.getType().equals("rgt"))
			{
				double radius = Math.min(((Curve) segment).getRadiusStart(), ((Curve) segment).getValidRadiusEnd());
				double[] w = segment.getValidMainWidths(trackContext);
				double inner = right ? Math.max(w[1], w[3]) : Math.max(w[0], w[2]);
				double border = Math.max(state.borderStartWidth, state.borderEndWidth);
				width = Math.min(width, radius - 0.1 - inner - border);
			}
			change.startWidth = change.endWidth = Math.max(0, width);
			// beside a side that meets another part's side (no barrier either), it goes on
			// from it with no step; across a short stretch between two such, the spline
			// goes on
			Change previous = byIndex[(s + n - 1) % n], next = byIndex[(s + 1) % n];
			if (previous != null && previous.midline)
				change.startWidth = previous.endWidth;
			if (next != null && next.midline)
				change.endWidth = next.startWidth;
			if (plan.splines && byIndex[before] != null && byIndex[before].midline && byIndex[after] != null && byIndex[after].midline
				&& before != s && gap <= BRIDGE && !pinched)
			{
				// along the spline: its widths only matter at the stretch's ends
				change.points = new ArrayList<double[]>();
				change.bridge = true;
			}
			plan.gaps[hand]++;
			plan.changes.add(change);
		}
	}

	/** a side's width where there's no barrier, when the Main Track's side has none, m */
	private static final double	GAP_WIDTH	= 4;

	/** @return the "no barrier" style the game has for a segment, or null when it has none (TORCS builds any but a fence as a wall) */
	public static String noBarrierStyle(TrackContext trackContext)
	{
		return trackContext.getGameType().otherBarrierStylesAreWalls() ? null : "no barrier";
	}

	/**
	 * @param alongStart filled with how far along the track each segment starts, and
	 *        (last) the lap's length, m along the road's middle
	 * @return the road's edges, each step's left and right: x0, y0, x1, y1, and how
	 *         far along the track the step's middle is
	 */
	private static double[][] roadEdges(SegmentVector segments, double[] alongStart)
	{
		List<double[]> edges = new ArrayList<double[]>();
		double along = 0;
		for (int s = 0; s < segments.size(); s++)
		{
			alongStart[s] = along;
			Segment segment = segments.get(s);
			Point3D[] p = segment.getPoints();
			if (p == null || segment.nbSteps <= 0)
				continue;
			int stride = p.length / segment.nbSteps;
			for (int step = 0; step < segment.nbSteps; step++)
			{
				int o = step * stride;
				double lg = stepLength(p, o), middle = along + lg / 2;
				edges.add(new double[] { p[o + Segment.TRACK_START_LEFT].x, p[o + Segment.TRACK_START_LEFT].y, p[o + Segment.TRACK_END_LEFT].x,
					p[o + Segment.TRACK_END_LEFT].y, middle });
				edges.add(new double[] { p[o + Segment.TRACK_START_RIGHT].x, p[o + Segment.TRACK_START_RIGHT].y, p[o + Segment.TRACK_END_RIGHT].x,
					p[o + Segment.TRACK_END_RIGHT].y, middle });
				along += lg;
			}
		}
		alongStart[segments.size()] = along;
		return edges.toArray(new double[0][]);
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

	/** how far along the track a barrier may be from the side looking for it and still be its, besides its distance out, m */
	public static final double	OWN_REACH	= 30;

	/**
	 * @return whether the barrier found is this side's: the road nearest it is this
	 *         part of the track's (within OWN_REACH and twice as far as the barrier is
	 *         out, along the track), not another's further along. A barrier nearer
	 *         another part of the track is that part's: inside a hairpin with none of
	 *         its own, the look out reaches the barriers along the other leg, on its
	 *         near side.
	 */
	private static boolean ours(Sample sample, double[][] road, double lap)
	{
		double[] h = sample.hit;
		double reach = OWN_REACH + 2 * sample.distance;
		double near = Double.MAX_VALUE, far = Double.MAX_VALUE;
		for (double[] e : road)
		{
			double apart = Math.abs(e[4] - sample.along);
			if (lap > 0)
				apart = Math.min(apart, lap - apart);
			double ex = e[2] - e[0], ey = e[3] - e[1], lg = ex * ex + ey * ey;
			double t = lg > 0 ? Math.max(0, Math.min(1, ((h[0] - e[0]) * ex + (h[1] - e[1]) * ey) / lg)) : 0;
			double d = Math.hypot(e[0] + ex * t - h[0], e[1] + ey * t - h[1]);
			if (apart <= reach)
				near = Math.min(near, d);
			else
				far = Math.min(far, d);
		}
		return near <= far;
	}

	/**
	 * @return how far out from the sample the road is, where the look out reaches
	 *         another part of the track: a barrier past it is beside that part, not
	 *         this one (inside a hairpin with no barrier, the look out goes on across
	 *         the infield to the other leg's)
	 */
	private static double roadAhead(Sample sample, double[][] road)
	{
		double ox = sample.at[0], oy = sample.at[1], nx = sample.normal[0], ny = sample.normal[1];
		double best = Double.MAX_VALUE;
		for (double[] e : road)
		{
			double ex = e[2] - e[0], ey = e[3] - e[1];
			double den = nx * ey - ny * ex;
			if (Math.abs(den) < 1e-12)
				continue;
			double wx = e[0] - ox, wy = e[1] - oy;
			double t = (wx * ey - wy * ex) / den, u = (wx * ny - wy * nx) / den;
			if (u >= 0 && u <= 1 && t > 0.05 && t < best)
				best = t;
		}
		return best;
	}

	/** @return which segments' sides are the pit lane's, from its entry to its exit: [hand][segment] */
	private static boolean[][] pitSide(TrackContext trackContext, Plan plan)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		boolean[][] pit = new boolean[2][segments.size()];
		Pits pits = trackContext.getTrackData().getMainTrack().getPits();
		if (pits == null || pits.getSide() == null)
			return pit;
		String from = pits.getEntry() != null ? pits.getEntry() : pits.getStart();
		String to = pits.getExit() != null ? pits.getExit() : pits.getEnd();
		int first = index(segments, from), last = index(segments, to);
		if (first < 0 || last < 0)
			return pit;
		int hand = "right".equals(pits.getSide()) ? 1 : 0;
		plan.pitSide = hand == 1 ? "right" : "left";
		for (int s = first; ; s = (s + 1) % segments.size())
		{
			pit[hand][s] = true;
			if (s == last)
				break;
		}
		return pit;
	}

	private static int index(SegmentVector segments, String name)
	{
		if (name == null)
			return -1;
		for (int i = 0; i < segments.size(); i++)
			if (name.equals(segments.get(i).getName()))
				return i;
		return -1;
	}

	/**
	 * @return the places along the segment's side where the barrier is looked for:
	 *         on the border's edge (the side's inner edge), at most SAMPLE apart, from
	 *         its start to its end, each with the way out from the track there
	 */
	private static List<Sample> samples(Segment segment, int hand, double along)
	{
		List<Sample> samples = new ArrayList<Sample>();
		Point3D[] p = segment.getPoints();
		if (p == null || segment.nbSteps <= 0)
			return samples;
		int stride = p.length / segment.nbSteps;
		for (int step = 0; step < segment.nbSteps; step++)
		{
			double[] a = xy(p[step * stride + INNER_START[hand]]), b = xy(p[step * stride + INNER_END[hand]]);
			double dx = b[0] - a[0], dy = b[1] - a[1], lg = Math.hypot(dx, dy);
			double middle = stepLength(p, step * stride);
			if (lg < 1e-9)
			{
				along += middle;
				continue;
			}
			// out from the track: to the left on the left, to the right on the right
			double[] normal = hand == 0 ? new double[] { -dy / lg, dx / lg } : new double[] { dy / lg, -dx / lg };
			int n = (int) Math.max(1, Math.ceil(lg / SAMPLE));
			boolean last = step == segment.nbSteps - 1;
			for (int k = 0; k < n + (last ? 1 : 0); k++)
			{
				Sample sample = new Sample();
				sample.at = new double[] { a[0] + dx * k / n, a[1] + dy * k / n };
				sample.normal = normal;
				sample.weight = last && k == n ? 0 : lg / n;
				sample.along = along + middle * k / n;
				samples.add(sample);
			}
			along += middle;
		}
		return samples;
	}

	/** @return whether a barrier is straight out from the sample, within maxDistance: the nearest is kept */
	private static boolean cast(Sample sample, List<Line> lines, double maxDistance)
	{
		double ox = sample.at[0], oy = sample.at[1], nx = sample.normal[0], ny = sample.normal[1];
		double best = maxDistance;
		for (Line line : lines)
		{
			double[][] q = line.points;
			for (int i = 0; i + 1 < q.length; i++)
			{
				// the ray o + t n against the piece q[i] + u (q[i+1] - q[i])
				double ex = q[i + 1][0] - q[i][0], ey = q[i + 1][1] - q[i][1];
				double den = nx * ey - ny * ex;
				if (Math.abs(den) < 1e-12)
					continue;
				double wx = q[i][0] - ox, wy = q[i][1] - oy;
				double t = (wx * ey - wy * ex) / den, u = (wx * ny - wy * nx) / den;
				if (u < 0 || u > 1 || t < NEAREST || t > best)
					continue;
				best = t;
				sample.hit = new double[] { ox + nx * t, oy + ny * t };
				sample.distance = t;
				sample.line = line;
			}
		}
		return sample.hit != null;
	}

	/** a barrier's end this near a segment's start, m, is a step in its side there */
	private static final double	STEP_NEAR	= 1;

	/** a barrier's stretch shorter than this, m, doesn't put segment ends at its ends */
	private static final double	MIN_RUN	= 4;

	/**
	 * Where the barrier the side follows (the nearest, out from each sample) changes,
	 * a segment end, so the side's width steps there, across the track, with no
	 * barrier along the step: where one ends (where two overlap, one further out,
	 * an opening to get on and off the track, where the nearer one ends or starts),
	 * and where one starts after none; not where a barrier in pieces end to end goes
	 * on about as far out.
	 *
	 * @param ends where along the track the segment ends go, m, added to
	 */
	private static void barrierEnds(List<Sample> lap, List<Double> ends)
	{
		int n = lap.size();
		// a barrier seen for less than MIN_RUN (one further out, through a gap between
		// two nearer ones) is none: the gap has both its ends
		for (int i = 0; i < n;)
		{
			Line line = followed(lap.get(i));
			int j = i;
			while (j + 1 < n && followed(lap.get(j + 1)) == line)
				j++;
			if (line != null && lap.get(j).along - lap.get(i).along < MIN_RUN && (i > 0 || j < n - 1))
				for (int k = i; k <= j; k++)
				{
					lap.get(k).hit = null;
					lap.get(k).line = null;
				}
			i = j + 1;
		}
		closeGaps(lap);
		// a segment end wherever the barrier the side follows changes: one ends, one
		// starts after none, or the next is further out or nearer (not one barrier in
		// pieces end to end)
		List<Integer> changes = new ArrayList<Integer>();
		for (int i = 1; i < n; i++)
			if (followed(lap.get(i)) != followed(lap.get(i - 1)))
				changes.add(i);
		for (int i : changes)
		{
			Sample before = lap.get(i - 1), after = lap.get(i);
			if (followed(before) != null && followed(after) != null && Math.abs(before.distance - after.distance) < JOINED)
				continue;
			// none where no barrier ends near (the side stops finding one that goes on),
			// but where it meets another part's side instead (the barrier turns away):
			// between the samples
			double end = endAlong(before, after);
			if (Double.isNaN(end) && (before.midline || after.midline))
				end = (before.along + after.along) / 2;
			if (!Double.isNaN(end))
				ends.add(end);
		}
	}

	/**
	 * Takes a short stretch with no barrier between two (OpenStreetMap's barriers
	 * don't always meet or overlap) as none: the barriers overlap there, so there's
	 * no small side with no barrier. The side follows the barrier after it from
	 * where the one before ends, as far out as the one after starts (the same
	 * barrier: from the one end to the other).
	 */
	private static void closeGaps(List<Sample> lap)
	{
		int n = lap.size();
		for (int i = 1; i < n;)
		{
			if (lap.get(i).hit != null || followed(lap.get(i - 1)) == null)
			{
				i++;
				continue;
			}
			int j = i;
			double gap = 0;
			while (j < n && lap.get(j).hit == null)
				gap += lap.get(j++).weight;
			if (j < n && followed(lap.get(j)) != null && gap <= CLOSE_GAP)
			{
				Sample a = lap.get(i - 1), b = lap.get(j);
				for (int k = i; k < j; k++)
				{
					Sample s = lap.get(k);
					double t = a.line == b.line ? (s.along - a.along) / (b.along - a.along) : 1;
					s.distance = a.distance + (b.distance - a.distance) * t;
					s.hit = new double[] { s.at[0] + s.normal[0] * s.distance, s.at[1] + s.normal[1] * s.distance };
					s.line = b.line;
				}
			}
			i = j + 1;
		}
	}

	/**
	 * @return how far out along the sample's line across the barrier is: where the
	 *         line meets it, or where its nearer end is beside the line (the line
	 *         goes through a gap); NaN when neither is out from it
	 */
	private static double across(Sample sample, Line line)
	{
		if (sample == null || line == null)
			return Double.NaN;
		double ox = sample.at[0], oy = sample.at[1], nx = sample.normal[0], ny = sample.normal[1];
		double best = Double.POSITIVE_INFINITY;
		double[][] q = line.points;
		for (int i = 0; i + 1 < q.length; i++)
		{
			double ex = q[i + 1][0] - q[i][0], ey = q[i + 1][1] - q[i][1];
			double den = nx * ey - ny * ex;
			if (Math.abs(den) < 1e-12)
				continue;
			double wx = q[i][0] - ox, wy = q[i][1] - oy;
			double s = (wx * ey - wy * ex) / den, u = (wx * ny - wy * nx) / den;
			if (s > 0 && u >= 0 && u <= 1)
				best = Math.min(best, s);
		}
		if (best < Double.POSITIVE_INFINITY)
			return best;
		// its end nearer the line, how far out beside it
		double nearest = Double.POSITIVE_INFINITY, out = Double.NaN;
		for (double[] end : new double[][] { q[0], q[q.length - 1] })
		{
			double along = (end[0] - ox) * nx + (end[1] - oy) * ny;
			double off = Math.abs((end[0] - ox) * ny - (end[1] - oy) * nx);
			if (along > 0 && off < nearest)
			{
				nearest = off;
				out = along;
			}
		}
		return out;
	}

	/** how long a stretch with no barrier between two may be and still be none (closeGaps), m */
	private static final double	CLOSE_GAP	= 5;

	/**
	 * @return how far along the track the barrier that ends (or starts) between two
	 *         samples does: where the line across the track through its end is,
	 *         between them (or, its end a little before or after, there); NaN when
	 *         neither's barrier ends near them
	 */
	private static double endAlong(Sample before, Sample after)
	{
		double ex = after.at[0] - before.at[0], ey = after.at[1] - before.at[1], lg = ex * ex + ey * ey;
		// the one at a segment's end, the other at the next's start: it changes there
		if (lg < 1e-12)
			return before.along;
		double best = Double.NaN, bestScore = Double.POSITIVE_INFINITY;
		// the end of the barrier before when it's there, else the start of the one after
		// (the segment ends where a barrier ends): not whichever is nearer the middle,
		// which changes as the samples move with the segments
		for (Line line : new Line[] { followed(before), followed(after) })
		{
			if (line == null || lg <= 0 || !Double.isNaN(best))
				continue;
			for (double[] end : new double[][] { line.points[0], line.points[line.points.length - 1] })
			{
				// how far from the one sample to the other the end is, along the track
				double f = ((end[0] - before.at[0]) * ex + (end[1] - before.at[1]) * ey) / lg;
				if (f < -ENDS_REACH || f > 1 + ENDS_REACH)
					continue;
				double score = Math.abs(f - 0.5);
				if (score < bestScore)
				{
					bestScore = score;
					best = before.along + f * (after.along - before.along);
				}
			}
		}
		return best;
	}

	/** how many sample spacings before or after the change a barrier's end may be, for endAlong */
	private static final double	ENDS_REACH	= 2;

	/** @return the barrier the side follows out from the sample, or null for none (or where it meets another part's side) */
	private static Line followed(Sample sample)
	{
		return sample.hit != null && !sample.midline ? sample.line : null;
	}

	/** how far out two barriers may differ where the one the side follows changes and still be one in pieces, m */
	private static final double	JOINED	= 0.5;

	/** how much nearer its own road than another part's a side's edge is kept, m */
	private static final double	TERRITORY_MARGIN	= 0.05;

	/**
	 * Keeps a sample to its own part of the track: the side out from it ends where
	 * another part of the track's road, facing it from across (RoadGrid.nearest),
	 * is as near as its own is (the middle of an infield two parts share, or of a
	 * hairpin's inside), when that comes before the barrier found, or before the
	 * other part's road when no barrier was found before it. The inside of a
	 * gentler bend, tighter than the side is wide, still fans out past its center
	 * to its barrier. There the sample's hit is that place, a midline, with no
	 * barrier. The sides of two parts then meet there: no overlap, and no gap
	 * between them. Where no barrier is found and no other road is ahead within
	 * the limit (open ground), nothing changes.
	 *
	 * @param out how far out the side goes: to the barrier, or the other part's road
	 */
	private static void territory(Sample sample, RoadGrid grid, double out)
	{
		double ox = sample.at[0], oy = sample.at[1], nx = sample.normal[0], ny = sample.normal[1];
		// from the border's edge to its own road
		double own = grid.nearest(ox, oy, Double.POSITIVE_INFINITY, 0, 0);
		if (grid.nearest(ox + nx * out, oy + ny * out, out + own, nx, ny) >= out + own - TERRITORY_MARGIN)
			return;
		double lo = 0, hi = out;
		for (int i = 0; i < 24; i++)
		{
			double mid = (lo + hi) / 2;
			if (grid.nearest(ox + nx * mid, oy + ny * mid, mid + own, nx, ny) >= mid + own - TERRITORY_MARGIN)
				lo = mid;
			else
				hi = mid;
		}
		if (lo < NEAREST)
		{
			sample.hit = null;
			sample.line = null;
			sample.pinched = true;
			return;
		}
		sample.hit = new double[] { ox + nx * lo, oy + ny * lo };
		sample.distance = lo;
		sample.line = null;
		sample.midline = true;
	}

	/** the road's edges in square cells, for finding the nearest quickly */
	private static final class RoadGrid
	{
		private static final double							CELL	= 10;
		/** the cosine of 120 degrees: facing from across */
		private static final double							FACING	= -0.5;
		private final java.util.Map<Long, List<double[]>>	cells	= new java.util.HashMap<Long, List<double[]>>();

		RoadGrid(double[][] road)
		{
			for (double[] e : road)
			{
				int x0 = cell(Math.min(e[0], e[2])), x1 = cell(Math.max(e[0], e[2]));
				int y0 = cell(Math.min(e[1], e[3])), y1 = cell(Math.max(e[1], e[3]));
				for (int x = x0; x <= x1; x++)
					for (int y = y0; y <= y1; y++)
					{
						List<double[]> in = cells.get(key(x, y));
						if (in == null)
							cells.put(key(x, y), in = new ArrayList<double[]>());
						in.add(e);
					}
			}
		}

		private static int cell(double v)
		{
			return (int) Math.floor(v / CELL);
		}

		private static long key(int x, int y)
		{
			return ((long) x << 32) ^ (y & 0xffffffffL);
		}

		/**
		 * @param nx, ny the way out from the track where it's looked from, or 0, 0
		 *            for every road edge: otherwise only those facing (x, y) from
		 *            across count, from which the way to it is more than 120
		 *            degrees from (nx, ny) (another part of the track, or the
		 *            other side of a hairpin, whose inside two parts share; not
		 *            the rest of a gentler bend, whose inside fans out past its
		 *            center to its own barrier)
		 * @return how far (x, y) is from the nearest road edge, looking no further
		 *         than reach (beyond it, reach)
		 */
		double nearest(double x, double y, double reach, double nx, double ny)
		{
			int cx = cell(x), cy = cell(y);
			double best = reach;
			int most = cells.isEmpty() ? 0 : (int) Math.min(100000, Math.ceil(Math.min(reach, 1e6) / CELL) + 1);
			for (int r = 0; r <= most; r++)
			{
				if ((r - 1) * CELL > best)
					break;
				for (int ix = cx - r; ix <= cx + r; ix++)
					for (int iy = cy - r; iy <= cy + r; iy++)
					{
						if (Math.max(Math.abs(ix - cx), Math.abs(iy - cy)) != r)
							continue;
						List<double[]> in = cells.get(key(ix, iy));
						if (in == null)
							continue;
						for (double[] e : in)
						{
							double dx = e[2] - e[0], dy = e[3] - e[1], lg = dx * dx + dy * dy;
							double t = lg > 0 ? Math.max(0, Math.min(1, ((x - e[0]) * dx + (y - e[1]) * dy) / lg)) : 0;
							double px = e[0] + dx * t, py = e[1] + dy * t, d = Math.hypot(px - x, py - y);
							if (d >= best)
								continue;
							// not facing it: its own part of the track
							if ((nx != 0 || ny != 0) && (d < 1e-9 || ((x - px) * nx + (y - py) * ny) / d > FACING))
								continue;
							best = d;
						}
					}
			}
			return best;
		}
	}

	/** the most side, m, with nothing found between two finds on one barrier that followBetween fills along it */
	public static final double	FOLLOW_GAP	= 60;

	/**
	 * Where the look out finds nothing between two finds on the same barrier, round
	 * the lap, the barrier itself goes on between them: around the end of an infield
	 * between two parts of the track, say, where it runs nearly the way the looks out
	 * do, so they pass it, or they reach the other part's road first. The samples
	 * between get places along the barrier from the one find to the other, shared out
	 * by how far along the track each is, so the spline follows the barrier there
	 * rather than going straight across. Not where the barrier between them is
	 * much longer than the way straight across (it goes off somewhere else first).
	 */
	private static void followBetween(List<Sample> lap)
	{
		int n = lap.size();
		List<Integer> hits = new ArrayList<Integer>();
		for (int i = 0; i < n; i++)
			if (lap.get(i).hit != null)
				hits.add(i);
		if (hits.size() < 2)
			return;
		for (int h = 0; h < hits.size(); h++)
		{
			int ia = hits.get(h), ib = hits.get((h + 1) % hits.size());
			int missed = (ib - ia - 1 + n) % n;
			if (missed == 0 || ia == ib)
				continue;
			Sample a = lap.get(ia), b = lap.get(ib);
			if (a.line == null || a.line != b.line)
				continue;
			double weight = 0;
			for (int k = 1; k <= missed; k++)
				weight += lap.get((ia + k) % n).weight;
			if (weight > FOLLOW_GAP)
				continue;
			List<double[]> path = along(a.line.points, a.hit, b.hit);
			if (path == null)
				continue;
			double[] lengths = SplineEdge.lengths(path);
			double total = lengths[lengths.length - 1];
			if (total > 3 * SplineEdge.distance(a.hit, b.hit) + 2 * FOLLOW_GAP)
				continue;
			// each sample between at its share of the way, by how far along the track it is
			double so = a.weight / 2;
			double all = a.weight / 2 + weight + b.weight / 2;
			for (int k = 1; k <= missed; k++)
			{
				Sample s = lap.get((ia + k) % n);
				so += s.weight / 2;
				double[] p = SplineEdge.at(path, lengths, total * so / all);
				so += s.weight / 2;
				double out = (p[0] - s.at[0]) * s.normal[0] + (p[1] - s.at[1]) * s.normal[1];
				if (out < NEAREST)
					continue;
				s.hit = new double[] { p[0], p[1] };
				s.distance = out;
				s.line = a.line;
			}
		}
	}

	/**
	 * @return the barrier line from a to b (both on it), the shorter way round when
	 *         it closes on itself; null when either isn't on it
	 */
	private static List<double[]> along(double[][] q, double[] a, double[] b)
	{
		double pa = param(q, a), pb = param(q, b);
		if (Double.isNaN(pa) || Double.isNaN(pb))
			return null;
		List<double[]> forward = walk(q, pa, pb);
		boolean closed = q.length > 2 && SplineEdge.distance(q[0], q[q.length - 1]) < 1e-6;
		if (!closed)
			return forward;
		// the other way round, through its first and last point
		double end = q.length - 1;
		List<double[]> other = pa < pb ? walk(q, pa, 0) : walk(q, pa, end);
		List<double[]> rest = pa < pb ? walk(q, end, pb) : walk(q, 0, pb);
		other.addAll(rest.subList(1, rest.size()));
		double[] lf = SplineEdge.lengths(forward), lo = SplineEdge.lengths(other);
		return lo[lo.length - 1] < lf[lf.length - 1] ? other : forward;
	}

	/** @return the line from parameter from to parameter to (piece index plus how far along it), either way */
	private static List<double[]> walk(double[][] q, double from, double to)
	{
		List<double[]> path = new ArrayList<double[]>();
		path.add(at(q, from));
		if (from < to)
			for (int i = (int) Math.floor(from) + 1; i < to; i++)
				path.add(q[i]);
		else
			for (int i = (int) Math.ceil(from) - 1; i > to; i--)
				path.add(q[i]);
		path.add(at(q, to));
		return path;
	}

	private static double[] at(double[][] q, double t)
	{
		int i = Math.min((int) Math.floor(t), q.length - 2);
		double u = t - i;
		return new double[] { q[i][0] + (q[i + 1][0] - q[i][0]) * u, q[i][1] + (q[i + 1][1] - q[i][1]) * u };
	}

	/** @return where p is on the line: piece index plus how far along it, or NaN when it isn't within a few cm */
	private static double param(double[][] q, double[] p)
	{
		double best = 0.05, found = Double.NaN;
		for (int i = 0; i + 1 < q.length; i++)
		{
			double dx = q[i + 1][0] - q[i][0], dy = q[i + 1][1] - q[i][1], lg = dx * dx + dy * dy;
			double u = lg > 0 ? Math.max(0, Math.min(1, ((p[0] - q[i][0]) * dx + (p[1] - q[i][1]) * dy) / lg)) : 0;
			double d = Math.hypot(q[i][0] + dx * u - p[0], q[i][1] + dy * u - p[1]);
			if (d < best)
			{
				best = d;
				found = i + u;
			}
		}
		return found;
	}

	/** how far a find may be from the finds before and after it, m: a barrier doesn't jump further and back */
	public static final double	JUMP	= 3;

	/**
	 * Drops the finds that jump further than JUMP from both the find before and the
	 * one after them, round the lap: where one barrier ends a little short and the
	 * look out finds another far behind it, or a post or a building's wall. A barrier
	 * that steps out and goes on there keeps the finds on either side of the step.
	 */
	private static void dropJumps(List<Sample> lap)
	{
		List<Sample> hits = new ArrayList<Sample>();
		for (Sample s : lap)
			if (s.hit != null)
				hits.add(s);
		int n = hits.size();
		if (n < 3)
			return;
		boolean[] drop = new boolean[n];
		for (int i = 0; i < n; i++)
		{
			double d = hits.get(i).distance;
			boolean before = Math.abs(d - hits.get((i + n - 1) % n).distance) > JUMP;
			boolean after = Math.abs(d - hits.get((i + 1) % n).distance) > JUMP;
			drop[i] = before && after;
		}
		for (int i = 0; i < n; i++)
			if (drop[i])
			{
				hits.get(i).hit = null;
				hits.get(i).line = null;
			}
	}

	/**
	 * Drops a segment's first or last find when it jumps further than JUMP from the
	 * next find in the segment: a segment's end is the next one's start, where one
	 * barrier can stop and another, further out, go on along the next segment.
	 */
	private static void dropEndJumps(List<Sample> samples)
	{
		for (int end = 0; end < 2; end++)
		{
			Sample edge = null, inner = null;
			for (int k = 0; k < samples.size(); k++)
			{
				Sample s = samples.get(end == 0 ? k : samples.size() - 1 - k);
				if (s.hit == null)
					continue;
				if (edge == null)
					edge = s;
				else
				{
					inner = s;
					break;
				}
			}
			if (edge != null && inner != null && Math.abs(edge.distance - inner.distance) > JUMP)
			{
				edge.hit = null;
				edge.line = null;
			}
		}
	}

	private static int hits(List<Sample> samples)
	{
		int n = 0;
		for (Sample s : samples)
			if (s.hit != null)
				n++;
		return n;
	}

	/** @return the first sample that found a barrier, from the start or the end */
	private static Sample firstHit(List<Sample> samples, boolean fromEnd)
	{
		for (int k = 0; k < samples.size(); k++)
		{
			Sample s = samples.get(fromEnd ? samples.size() - 1 - k : k);
			if (s.hit != null)
				return s;
		}
		return null;
	}

	/**
	 * @param half half the barrier's width, m
	 * @return the spline's points for the segment: where the barrier was found, in
	 *         its start frame, but not at its ends, which its widths give (the
	 *         spline goes through the run's ends from them, and a segment's end is
	 *         the next one's start); fewer, where they line up within SIMPLIFY
	 */
	private static List<double[]> points(Segment segment, boolean right, List<Sample> samples, double half)
	{
		// the barrier's face, half its width in from its middle, as the widths have it
		// (where another part of the track's side is met, that place itself)
		List<double[]> hits = new ArrayList<double[]>();
		for (Sample sample : samples)
			if (sample.hit != null)
			{
				double h = sample.midline ? 0 : half;
				double[] q = { sample.hit[0] - sample.normal[0] * h, sample.hit[1] - sample.normal[1] * h, sample.midline ? 1 : 0 };
				hits.add(q);
			}
		// the ends: the first and last found are where the widths put the side's corners
		if (hits.size() <= 2)
			return new ArrayList<double[]>();
		// the finds next to the ends stay: the spline turns there to go on from the
		// sides before and after it, so it keeps to the barrier from a find on
		List<double[]> inner = simplify(new ArrayList<double[]>(hits.subList(1, hits.size() - 1)), SIMPLIFY);
		inner.add(0, hits.get(0));
		inner.add(hits.get(hits.size() - 1));
		List<double[]> points = new ArrayList<double[]>();
		for (int k = 1; k + 1 < inner.size(); k++)
		{
			double[] local = SplineSides.toLocal(segment, right, inner.get(k));
			// where it meets another part of the track's side, a corner: straight
			// between them, not overshooting into it
			points.add(new double[] { local[0], local[1], inner.get(k)[2] });
		}
		return points;
	}

	/** the most a spline's points may be apart, m: further apart, its curve has room to bow between them */
	public static final double	POINT_GAP	= 10;

	/**
	 * Douglas-Peucker: the points that keep the line within tolerance, its ends kept,
	 * and no two more than POINT_GAP apart
	 */
	static List<double[]> simplify(List<double[]> line, double tolerance)
	{
		boolean[] keep = new boolean[line.size()];
		keep[0] = keep[line.size() - 1] = true;
		simplify(line, 0, line.size() - 1, tolerance, keep);
		int last = 0;
		for (int i = 1; i < line.size(); i++)
		{
			if (!keep[i] && SplineEdge.distance(line.get(last), line.get(i + 1 < line.size() ? i + 1 : i)) > POINT_GAP)
				keep[i] = true;
			if (keep[i])
				last = i;
		}
		List<double[]> out = new ArrayList<double[]>();
		for (int i = 0; i < line.size(); i++)
			if (keep[i])
				out.add(line.get(i));
		return out;
	}

	private static void simplify(List<double[]> line, int from, int to, double tolerance, boolean[] keep)
	{
		if (to - from < 2)
			return;
		double[] a = line.get(from), b = line.get(to);
		int worst = -1;
		double most = tolerance;
		for (int i = from + 1; i < to; i++)
		{
			double d = segmentDistance(line.get(i), a, b);
			if (d > most)
			{
				most = d;
				worst = i;
			}
		}
		if (worst < 0)
			return;
		keep[worst] = true;
		simplify(line, from, worst, tolerance, keep);
		simplify(line, worst, to, tolerance, keep);
	}

	/** @return how far p is from the piece a to b */
	private static double segmentDistance(double[] p, double[] a, double[] b)
	{
		double dx = b[0] - a[0], dy = b[1] - a[1], lg = dx * dx + dy * dy;
		double t = lg > 0 ? Math.max(0, Math.min(1, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / lg)) : 0;
		return Math.hypot(a[0] + dx * t - p[0], a[1] + dy * t - p[1]);
	}

	private static void add(Map<String, Double> map, String key, double v)
	{
		Double old = map.get(key);
		map.put(key, old == null ? v : old + v);
	}

	private static String most(Map<String, Double> map)
	{
		String best = null;
		for (Map.Entry<String, Double> e : map.entrySet())
			if (best == null || e.getValue() > map.get(best))
				best = e.getKey();
		return best;
	}

	private static double[] xy(Point3D p)
	{
		return new double[] { p.x, p.y };
	}

	/**
	 * Gives the sides their changes, and keeps the next segment after each as it was:
	 * a side's widths and barrier that aren't set are the side before's, so the
	 * segment after one that changes gets its own, as they were.
	 *
	 * @return the undo step for all of it
	 */
	public static UndoInterface apply(TrackContext trackContext, Plan plan)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		Values.Step step = new Values.Step(segments);
		boolean[][] changed = new boolean[2][segments.size()];
		for (Change c : plan.changes)
			changed[c.right ? 1 : 0][segments.indexOf(c.segment)] = true;
		// the next sides' values as they are now, before any changes
		List<Object[]> keep = new ArrayList<Object[]>();
		for (int hand = 0; hand < 2; hand++)
			for (int s = 0; s < segments.size(); s++)
			{
				int previous = (s + segments.size() - 1) % segments.size();
				if (changed[hand][s] || !changed[hand][previous] || s == 0)
					continue;
				keep.add(new Object[] { segments.get(s), hand == 1, GameSides.of(segments.get(s), hand == 1, trackContext) });
			}
		for (Object[] k : keep)
		{
			Segment segment = (Segment) k[0];
			boolean right = (Boolean) k[1];
			GameSides.State state = (GameSides.State) k[2];
			SegmentSide side = right ? segment.getRight() : segment.getLeft();
			step.before(segment, right);
			if (Double.isNaN(side.getSideStartWidth()))
				side.setSideStartWidth(state.sideStartWidth);
			if (Double.isNaN(side.getSideEndWidth()))
				side.setSideEndWidth(state.sideEndWidth);
			if (side.getBarrierStyle() == null || side.getBarrierStyle().isEmpty())
				side.setBarrierStyle(state.barrierStyle);
			if (Double.isNaN(side.getBarrierHeight()))
				side.setBarrierHeight(state.barrierHeight);
			step.after(segment, right);
		}
		for (Change c : plan.changes)
		{
			SegmentSide side = c.right ? c.segment.getRight() : c.segment.getLeft();
			step.before(c.segment, c.right);
			if (!Double.isNaN(c.startWidth))
				side.setSideStartWidth(round(c.startWidth));
			if (!Double.isNaN(c.endWidth))
				side.setSideEndWidth(round(c.endWidth));
			side.setBarrierStyle(c.style);
			if (!Double.isNaN(c.height))
				side.setBarrierHeight(round(c.height));
			if (!Double.isNaN(c.barrierWidth))
				side.setBarrierWidth(round(c.barrierWidth));
			side.setSplineStep(c.points != null && c.step);
			if (c.points == null && side.isSplineSide())
			{
				// a gap is never part of a spline, nor a side too short to have one
				side.setSideShape(null);
				side.setSidePoints(new ArrayList<double[]>());
			}
			if (c.points != null)
			{
				side.setSideShape("spline");
				List<double[]> points = new ArrayList<double[]>();
				for (double[] p : c.points)
					points.add(new double[] { round(p[0]), round(p[1]), p[2] });
				side.setSidePoints(points);
			}
			// CSR, experimental: a barrier found where it is on the earth stays there
			// when the border or the track is edited (BarrierLock); not a gap's side,
			// which has none, nor one at another part of the track's side
			side.setBarrierLocked(trackContext.getVariableBorderWidth() && !c.gap && !c.midline);
			step.after(c.segment, c.right);
		}
		return step;
	}

	/** to the centimeter, as the file keeps them */
	private static double round(double v)
	{
		return Math.round(v * 100) / 100.0;
	}

	/** the ground's height at a place in the editor's frame, m, as high as the track is (NaN where there's none) */
	public interface Ground
	{
		double height(double x, double y);
	}

	/**
	 * CSR, experimental: the side start and end heights (SegmentSide.sideStartHeight)
	 * of the sides that follow a barrier: how high the ground is where their outer
	 * edge is at the segment's ends, on the barrier, above where it is without side
	 * heights (its inner edge and its tilt), as a curb's height is above the road's
	 * edge. The track has to be built with the plan's sides first (their outer corners
	 * are where the barriers are then). A side with no barrier beside it, or one whose
	 * end the ground has no height for, has none there.
	 *
	 * @return the undo step; plan.heights says how many heights were set
	 */
	public static UndoInterface sideHeights(TrackContext trackContext, Plan plan, Ground ground)
	{
		List<SideRef> sides = new ArrayList<SideRef>();
		for (Change c : plan.changes)
			sides.add(new SideRef(c.segment, c.right, !c.gap && !c.midline));
		int[] count = new int[1];
		UndoInterface step = sideHeights(trackContext, sides, ground, count);
		plan.heights = count[0];
		return step;
	}

	/** a segment's side, and whether it follows a barrier (else it gets no side heights) */
	public static final class SideRef
	{
		public final Segment	segment;
		public final boolean	right, barrier;

		public SideRef(Segment segment, boolean right, boolean barrier)
		{
			this.segment = segment;
			this.right = right;
			this.barrier = barrier;
		}

		SegmentSide side()
		{
			return right ? segment.getRight() : segment.getLeft();
		}
	}

	/**
	 * The side heights of the sides (see the plan's sideHeights): the ground's height
	 * at their outer corners at the segment's ends above where those are without side
	 * heights; none for a side that doesn't follow a barrier.
	 *
	 * @param count gets how many heights were set
	 * @return the undo step
	 */
	public static UndoInterface sideHeights(TrackContext trackContext, List<SideRef> sides, Ground ground, int[] count)
	{
		Values.Step step = new Values.Step(trackContext.getTrackData().getSegments(), "giving the sides the ground's heights at the barriers");
		count[0] = 0;
		// the sides as they are without side heights
		List<Values> before = new ArrayList<Values>();
		for (SideRef r : sides)
		{
			SegmentSide side = r.side();
			before.add(new Values(side));
			side.setSideStartHeight(Double.NaN);
			side.setSideEndHeight(Double.NaN);
		}
		// the sides' corners as the game builds them without side heights: each
		// segment's first and last steps. Every other side's are left out for this too,
		// as a corner it shares with one that has them would be as high as that one's
		List<double[]> others = new ArrayList<double[]>();
		for (Segment segment : trackContext.getTrackData().getSegments())
			for (SegmentSide side : new SegmentSide[] { segment.getLeft(), segment.getRight() })
			{
				others.add(new double[] { side.getSideStartHeight(), side.getSideEndHeight() });
				side.setSideStartHeight(Double.NaN);
				side.setSideEndHeight(Double.NaN);
			}
		Map<String, List<GameTrack.Seg>> steps = steps(trackContext);
		int o = 0;
		for (Segment segment : trackContext.getTrackData().getSegments())
			for (SegmentSide side : new SegmentSide[] { segment.getLeft(), segment.getRight() })
			{
				double[] h = others.get(o++);
				side.setSideStartHeight(h[0]);
				side.setSideEndHeight(h[1]);
			}
		for (int i = 0; i < sides.size(); i++)
		{
			SideRef r = sides.get(i);
			SegmentSide side = r.side();
			List<GameTrack.Seg> e = steps.get(r.segment.getName());
			double start = Double.NaN, end = Double.NaN;
			if (r.barrier && e != null)
			{
				GameTrack.Seg first = side(e.get(0), r.right), last = side(e.get(e.size() - 1), r.right);
				if (first != null && last != null)
				{
					start = above(first, r.right, true, ground);
					end = above(last, r.right, false, ground);
				}
			}
			start = Double.isNaN(start) ? start : Math.round(start * 1000) / 1000.0;
			end = Double.isNaN(end) ? end : Math.round(end * 1000) / 1000.0;
			Values was = before.get(i);
			side.setSideStartHeight(start);
			side.setSideEndHeight(end);
			if (!equal(start, was.sideStart) || !equal(end, was.sideEnd))
				step.add(r.segment, r.right, was);
			count[0] += (Double.isNaN(start) ? 0 : 1) + (Double.isNaN(end) ? 0 : 1);
		}
		return step;
	}

	/** @return each segment's steps as the game builds them, by the segment's name */
	private static Map<String, List<GameTrack.Seg>> steps(TrackContext trackContext)
	{
		GameTrack track = GameTrack.build(trackContext);
		Map<String, List<GameTrack.Seg>> steps = new java.util.HashMap<String, List<GameTrack.Seg>>();
		if (track != null)
			for (GameTrack.Seg m : track.segs)
			{
				List<GameTrack.Seg> list = steps.get(m.name);
				if (list == null)
					steps.put(m.name, list = new ArrayList<GameTrack.Seg>());
				list.add(m);
			}
		return steps;
	}

	/** where a side's outer edge is furthest from the ground between its segment's ends */
	public static final class Misfit
	{
		public final Segment	segment;
		/** the corner's step: the segment splits there at (step + 1) / nbSteps */
		public final int		step;
		/** how far the edge is from the ground there, m */
		public final double		off;

		Misfit(Segment segment, int step, double off)
		{
			this.segment = segment;
			this.step = step;
			this.off = off;
		}
	}

	/**
	 * Compares the outer edge of the sides that follow a barrier with the ground
	 * between their segment's ends: at each step's corner, the edge as the game builds
	 * it against the ground's height there.
	 *
	 * @param threshold how far off a corner may be, m
	 * @param minPiece how long each piece of a segment split at the corner has to be, m
	 * @return for each segment with a corner further off than threshold where it can be
	 *         split, the furthest off (of both its sides)
	 */
	public static List<Misfit> misfits(TrackContext trackContext, List<SideRef> sides, Ground ground, double threshold, double minPiece)
	{
		Map<String, List<GameTrack.Seg>> steps = steps(trackContext);
		Map<Segment, Misfit> worst = new java.util.LinkedHashMap<Segment, Misfit>();
		for (SideRef r : sides)
		{
			List<GameTrack.Seg> e = steps.get(r.segment.getName());
			int n = r.segment.nbSteps;
			if (!r.barrier || e == null || e.size() != n || n < 2)
				continue;
			double length = r.segment.getLength();
			int corner = r.right ? GameTrack.TR_ER : GameTrack.TR_EL;
			for (int k = 0; k < n - 1; k++)
			{
				double along = length * (k + 1) / n;
				if (along < minPiece || length - along < minPiece)
					continue;
				GameTrack.Seg s = side(e.get(k), r.right);
				if (s == null)
					continue;
				float[] p = s.vertex[corner];
				double off = Math.abs(ground.height(p[0], p[1]) - p[2]);
				Misfit m = worst.get(r.segment);
				if (off > threshold && (m == null || off > m.off))
					worst.put(r.segment, new Misfit(r.segment, k, off));
			}
		}
		return new ArrayList<Misfit>(worst.values());
	}

	private static boolean equal(double a, double b)
	{
		return Double.isNaN(a) ? Double.isNaN(b) : a == b;
	}

	/** @return the main step's side on that hand, outside its border if it has one, or null */
	private static GameTrack.Seg side(GameTrack.Seg m, boolean right)
	{
		int hand = right ? GameTrack.TR_SIDE_RGT : GameTrack.TR_SIDE_LFT;
		for (GameTrack.Seg s = m.side(hand); s != null; s = s.side(hand))
			if (s.type2 == GameTrack.TR_RSIDE || s.type2 == GameTrack.TR_LSIDE)
				return s;
		return null;
	}

	/** @return how high the ground is at the side step's outer corner (at its start or end) above the corner, or NaN */
	private static double above(GameTrack.Seg s, boolean right, boolean atStart, Ground ground)
	{
		float[] outer = s.vertex[right ? (atStart ? GameTrack.TR_SR : GameTrack.TR_ER) : (atStart ? GameTrack.TR_SL : GameTrack.TR_EL)];
		return ground.height(outer[0], outer[1]) - outer[2];
	}

	/** @return the plan in words: what each side follows, for showing before applying */
	public static String summary(Plan plan, int barriers)
	{
		StringBuilder s = new StringBuilder();
		String[] names = { "Left", "Right" };
		for (int hand = 0; hand < 2; hand++)
		{
			s.append(String.format(Locale.US, "%s side: %d of %d segments follow a barrier, %.0f of %.0f m", names[hand], plan.matched[hand],
				plan.segments[hand], plan.following[hand], plan.sideLength[hand]));
			Map<String, Double> kinds = plan.kinds.get(hand);
			if (!kinds.isEmpty())
			{
				s.append(" (");
				boolean first = true;
				for (Map.Entry<String, Double> e : kinds.entrySet())
				{
					s.append(first ? "" : ", ").append(String.format(Locale.US, "%s %.0f m", e.getKey(), e.getValue()));
					first = false;
				}
				s.append(")");
			}
			s.append(".\n");
			if (plan.gaps[hand] > 0)
				s.append(String.format(Locale.US, "  %d segments, %.0f m, have none beside them: no barrier there.\n", plan.gaps[hand], plan.gapLength[hand]));
			if (plan.midline[hand] >= 1)
				s.append(String.format(Locale.US, "  %.0f m of it meets another part of the track's side halfway to it, before any barrier.\n", plan.midline[hand]));
			if (plan.beyond[hand] >= 20)
				s.append(String.format(Locale.US, "  %.0f m of it has a barrier a little further out than %.0f m: raise \"Barriers up to\" to follow it.\n",
					plan.beyond[hand], plan.maxDistance));
		}
		if (plan.pitSide != null)
			s.append("The " + plan.pitSide + " side from the pit entry to the pit exit is left as it is: the pit lane is there.\n");
		s.append(plan.splines ? "The sides that follow a barrier become spline sides through where it is."
			: "Without spline sides (CSR version 4 with the experimental preference on), the sides' widths follow the barriers, straight between segment ends.");
		return s.toString();
	}

	/** A side's values before and after, kept by segment, as undo and redo set them back. */
	static final class Values
	{
		final String		shape, style;
		final double		start, end, height, barrierWidth;
		final boolean		step;
		final List<double[]>	points;
		final double		sideStart, sideEnd;
		final boolean		locked;

		Values(SegmentSide side)
		{
			locked = side.isBarrierLocked();
			sideStart = side.getSideStartHeight();
			sideEnd = side.getSideEndHeight();
			shape = side.getSideShape();
			step = side.isSplineStep();
			style = side.getBarrierStyle();
			start = side.getSideStartWidth();
			end = side.getSideEndWidth();
			height = side.getBarrierHeight();
			barrierWidth = side.getBarrierWidth();
			points = new ArrayList<double[]>();
			for (double[] p : side.getSidePoints())
				points.add(p.clone());
		}

		void set(SegmentSide side)
		{
			side.setSideShape(shape);
			side.setSplineStep(step);
			side.setBarrierStyle(style);
			side.setSideStartWidth(start);
			side.setSideEndWidth(end);
			side.setBarrierHeight(height);
			side.setBarrierWidth(barrierWidth);
			side.setSideStartHeight(sideStart);
			side.setSideEndHeight(sideEnd);
			side.setBarrierLocked(locked);
			List<double[]> copy = new ArrayList<double[]>();
			for (double[] p : points)
				copy.add(p.clone());
			side.setSidePoints(copy);
		}

		/**
		 * The undo step: each side's values before and after. Segments are found by
		 * their uid each time, as other undo steps put copies in their place.
		 */
		static final class Step implements UndoInterface
		{
			/** @return what undoing it undoes, for the Undo and Redo buttons' tooltips */
			@Override
			public String getDescription()
			{
				return description;
			}

			private final SegmentVector		segments;
			private final String			description;
			private final List<Object[]>	sides	= new ArrayList<Object[]>();
			private Values					pending;

			Step(SegmentVector segments)
			{
				this(segments, "adding the barriers from OpenStreetMap");
			}

			Step(SegmentVector segments, String description)
			{
				this.segments = segments;
				this.description = description;
			}

			void before(Segment segment, boolean right)
			{
				pending = new Values(right ? segment.getRight() : segment.getLeft());
			}

			void after(Segment segment, boolean right)
			{
				add(segment, right, pending);
			}

			/** adds a side's values before, and as they are now after */
			void add(Segment segment, boolean right, Values before)
			{
				sides.add(new Object[] { segment.getUid(), right, before, new Values(right ? segment.getRight() : segment.getLeft()) });
			}

			private SegmentSide side(Object[] s)
			{
				long uid = (Long) s[0];
				for (int i = 0; i < segments.size(); i++)
					if (segments.get(i).getUid() == uid)
						return (Boolean) s[1] ? segments.get(i).getRight() : segments.get(i).getLeft();
				return null;
			}

			@Override
			public void undo()
			{
				for (int i = sides.size() - 1; i >= 0; i--)
				{
					SegmentSide side = side(sides.get(i));
					if (side != null)
						((Values) sides.get(i)[2]).set(side);
				}
			}

			@Override
			public void redo()
			{
				for (Object[] s : sides)
				{
					SegmentSide side = side(s);
					if (side != null)
						((Values) s[3]).set(side);
				}
			}
		}
	}
}
