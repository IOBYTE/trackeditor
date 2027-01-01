package utils.circuit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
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
 * gets its side's widths and its barrier from it: its outer edge goes from where
 * the barrier is at its start to where it is at its end, straight, or (CSR,
 * experimental: TrackContext.getVariableBorderWidth) curving with the barrier
 * where that follows it better, by its width's slopes at its ends (edge mode
 * spline, SegmentSide.sideEdgeMode). The pit lane's side, from its entry to its
 * exit, is left as it is: the pit lane is there.
 */
public class BarrierSides
{
	/** how far apart along the side the barrier is looked for, m */
	public static final double	SAMPLE			= 2;
	/** how much of a segment's side has to find a barrier for the segment to follow it */
	public static final double	MATCHED			= 0.6;
	/**
	 * how far in on the road, past the track's edge, a barrier still counts, as at
	 * the side's inner edge, m (see Sample.back): OpenStreetMap's wall along the
	 * road's edge (a pit wall), a little either side of it, is the side's barrier at
	 * no width, not the next one out
	 */
	public static final double	NEAREST			= 0.3;
	/** a side's barrier width with no barrier beside it, when the side and the Main Track have none, m */
	public static final double	WALL_WIDTH		= 0.25;

	/** a barrier line in the editor's frame (m), as the track builds it */
	public static final class Line
	{
		public final String		style, kind;
		/** what OpenStreetMap says, m: NaN when it doesn't */
		public final double		height, width;
		public final double[][]	points;
		/** for a bridge across a short gap between two barriers' ends (see bridges): the barriers either side; null for a barrier */
		final Line				bridgeFrom, bridgeTo;
		/**
		 * for a bridge: whether it's an invisible barrier of its own (a gap wider than
		 * BRIDGE, or ends that don't go on towards each other, see bridges), not the
		 * barrier at its nearer end
		 */
		final boolean			invisible;
		/**
		 * whether the line is the barrier's face, not its middle (a footprint's outline,
		 * Barriers.Barrier.footprint): the barrier is built out from it, its width all
		 * beyond it
		 */
		public boolean			face;

		public Line(String style, String kind, double height, double[][] points)
		{
			this(style, kind, height, Double.NaN, points);
		}

		public Line(String style, String kind, double height, double width, double[][] points)
		{
			this.style = style;
			this.kind = kind;
			this.height = height;
			this.width = width;
			this.points = points;
			this.bridgeFrom = null;
			this.bridgeTo = null;
			this.invisible = false;
		}

		/** a bridge from a's end to b's: the barrier at its nearer end, or with invisible one of its own (INVISIBLE_KIND) */
		private Line(Line a, double[] from, Line b, double[] to, boolean invisible)
		{
			this.style = b.style;
			this.kind = invisible ? INVISIBLE_KIND : b.kind;
			this.height = invisible ? Double.NaN : b.height;
			this.width = invisible ? 0 : b.width;
			this.points = new double[][] { from, to };
			this.bridgeFrom = a;
			this.bridgeTo = b;
			this.invisible = invisible;
			this.face = !invisible && b.face;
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
		/** the barrier's surface: null to keep the side's (a side with no barrier) */
		public String				surface;
		/** whether its widths are a zipper's (Zipper): kept to a tenth of a millimetre, not a centimetre */
		public boolean				exact;
		/** whether it has no barrier beside it (gaps) */
		public boolean				gap;
		/** how much of Plan.gapLength a gap counts for (its samples' weights), m: taken off again when it's closed */
		double						gapWeight;
		/** out to another part of the track's barrier, with none of its own */
		public boolean				foreign;
		/** a gap's side carried out to another part of the track (see gaps) */
		public boolean				reaches;
		/**
		 * a short hole in a barrier filled (see gaps): no barrier of its own (gap), its
		 * width from the side before's to the side after's, those two sides, and how far
		 * along the hole (0 to 1) its start and end are
		 */
		public boolean				filled;
		Change						fillBefore, fillAfter;
		double						fillFrom, fillTo;
		/**
		 * CSR, experimental: whether its width follows the curve its slopes at its
		 * start and end set (edge mode spline), and those slopes, % (NaN when it's
		 * straight; see tangents)
		 */
		public boolean				spline;
		public double				startTangent	= Double.NaN, endTangent = Double.NaN;
		/** its samples, and where its segment starts and ends along the track, m: for its tangents */
		List<Sample>				samples;
		double						alongFrom, alongTo;
		/** whether the side's width steps at the segment's start: a barrier ends or starts there */
		public boolean				step;
		/**
		 * one width all round (variable widths being experimental): the side is on the
		 * inside of a curve and was cut short of the curve's center, where the game
		 * would fold it over (see shortOfCenters); and whether even its barrier didn't
		 * fit there, so it gets the game's no barrier (or, in TORCS, a fence)
		 */
		public boolean				shortOfCenter, noRoomForBarrier;
		/** how much of the side found a barrier, 0 to 1, and of what kinds, m each */
		public double				found;
		public Map<String, Double>	kinds	= new LinkedHashMap<String, Double>();
		/** the samples at its start and end lines, and the barriers it follows there, for steps */
		Sample						startSample, endSample;
		Line						startLine, endLine;

		/** @return the kind of barrier ("guard rail"...) where the side's start is, null when none is known */
		public String startKind()
		{
			return startLine == null ? null : startLine.kind;
		}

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
		/**
		 * only the barriers' types (style, height, width, surface) go on the sides
		 * (apply): their widths, edges and locks stay as they are, and the barrier
		 * stays where the side ends
		 */
		public boolean				typesOnly;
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
		/**
		 * where a side following its own barrier needs a segment end so its straight
		 * edge doesn't cut across the barrier's curve (see ownBulges): split after the
		 * track is built, not ends the track's middle is fitted to
		 */
		public final List<Double>	bulgeEnds	= new ArrayList<Double>();
		/**
		 * the same for a side planned with a curved edge (which follows its barrier):
		 * { the cut, the side's start and end along the track, its hand (1 the right) }.
		 * Split only where a zipper changes the side (its end the zipper's first or
		 * last line): its curve, fitted to the widths before, is then made straight
		 */
		public final List<double[]>	curvedBulges	= new ArrayList<double[]>();
		/** where each segment starts along the track, m, and the lap's length last */
		public double[]				alongStart;
		/** for each hand: the segments with no barrier beside them (gaps), and how much side, m */
		public final int[]			gaps		= new int[2];
		public final double[]		gapLength	= new double[2];
		/** for each hand: the segments in a short hole in a barrier, filled (see gaps), and how much side, m */
		public final int[]			filled		= new int[2];
		public final double[]		filledLength	= new double[2];
		/** the pit lane's side, left as it is, or null */
		public String				pitSide;
		/** how many side heights sideHeights set (CSR, experimental) */
		public int					heights;
		/**
		 * the access gaps lined up: where one barrier ends and the next starts less
		 * than GAP_LINE along the track apart, both now end and start on one line
		 * across the track, halfway (see barrierEnds)
		 */
		public final List<AccessGap>	accessGaps	= new ArrayList<AccessGap>();
		/** how many access gaps a segment end lines up (at the end of one segment and the start of the next) */
		public int						accessLined;
		/** the furthest a barrier's end moves there, m, along its end piece */
		public double					accessMoved;
		/** how many sides on the inside of a curve were cut short of its center (shortOfCenters) */
		public int						shortOfCenter;
		/** for each hand: the sides whose barrier another part of the track has built (see shared), and how much side, m */
		public final int[]				shared		= new int[2];
		public final double[]			sharedLength	= new double[2];
		/** how many invisible barriers drawn (plan's yours) it matched to */
		public int						yours;
		/** the invisible barriers it added across gaps between barriers' ends that sides meet (see bridges): each its two ends */
		public final List<double[][]>	invisibleBridges	= new ArrayList<double[][]>();
	}

	/**
	 * An opening between two barriers onto the track, lined up: the barrier before
	 * ends and the one after starts on the same line across the track, along its
	 * own end piece, past its end or short of it, so the side steps there with no
	 * gap segment
	 */
	public static final class AccessGap
	{
		/** 0 left, 1 right */
		public final int	hand;
		/** where the line across the track is, m along the track (its middle) */
		public final double	along;
		/** the barrier before, and the one after */
		final Line			before, after;
		/** how far each barrier's end moves along the track to get there, m */
		public final double	movedBefore, movedAfter;

		AccessGap(int hand, double along, Line before, Line after, double movedBefore, double movedAfter)
		{
			this.hand = hand;
			this.along = along;
			this.before = before;
			this.after = after;
			this.movedBefore = movedBefore;
			this.movedAfter = movedAfter;
		}
	}

	private static final int[]	INNER_START	= { Segment.LEFT_SIDE_START_RIGHT, Segment.RIGHT_SIDE_START_LEFT };
	private static final int[]	INNER_END	= { Segment.LEFT_SIDE_END_RIGHT, Segment.RIGHT_SIDE_END_LEFT };
	/** the track's edge, the border's inner edge (the Main Track's points, which a step's border starts from) */
	private static final int[]	EDGE_START	= { Segment.TRACK_START_LEFT, Segment.TRACK_START_RIGHT };
	private static final int[]	EDGE_END	= { Segment.TRACK_END_LEFT, Segment.TRACK_END_RIGHT };

	/** one place along a side where a barrier was looked for */
	private static final class Sample
	{
		double[]	at, normal;
		/** where the barrier is, how far out, its line; null when none was found */
		double[]	hit;
		double		distance;
		Line		line;
		/**
		 * how far back in from here, across the border (a curb, a run-off), a barrier
		 * still counts, m: the border's width and NEAREST more. OpenStreetMap
		 * sometimes has a barrier a little on the curb or the run-off (a wall drawn a
		 * few centimetres in); the side then follows it at no width, rather than the
		 * next barrier out, behind it; one on the road's edge (a pit wall) the same.
		 */
		double		back;
		/** whether the barrier found (cast) is on the track's edge, NEAREST either side of it: no curb in front of it */
		boolean		onEdge;
		/** how much of the side it stands for, m */
		double		weight;
		/** how far along the track it is, m, along the road's middle */
		double		along;
		/** another part of the track's barrier straight out, between here and that part: how far, its line; null for none */
		double		foreignDistance	= Double.NaN;
		Line		foreignLine;
		/**
		 * how far out another part of the track is straight out from here, or the
		 * barrier before it that's that part's, m; NaN for no other part in reach
		 */
		double		ahead	= Double.NaN;
		/** its height: the road's edge's beside it, m (another part of the track LEVELS_APART above or below isn't this side's edge) */
		double		z		= Double.NaN;
	}

	/**
	 * how far apart in height another part of the track can be and still be the edge a side
	 * goes out to, and the part whose barrier it takes, m (the checker's clearance): one
	 * further above or below is another level (a bridge over it, a road under it, or the
	 * track climbing past itself), and isn't. A workaround for barriers OpenStreetMap is
	 * missing there
	 */
	public static final double	LEVELS_APART	= 2.5;

	/**
	 * @return whether the road's edge (roadEdges) is at the sample's level: within LEVELS_APART of its height (a hairpin's
	 *         other leg too: where its legs climb apart, the ground between them isn't the side's)
	 */
	private static boolean level(Sample sample, double[] edge)
	{
		return Double.isNaN(sample.z) || edge.length < 7 || Double.isNaN(edge[6]) || Math.abs(edge[6] - sample.z) <= LEVELS_APART;
	}

	/** @return how far out from the sample another part of the track is, at any level (roadAhead, all of them) */
	private static double roadAheadAny(Sample sample, double[][] road)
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
	 * @param gaps whether the sides with no barrier beside them get none (gapStyle:
	 *        CSR's invisible barrier, else the game's no barrier), their edges going
	 *        on from the sides beside them
	 */
	public static Plan plan(TrackContext trackContext, List<Line> lines, double maxDistance, boolean gaps)
	{
		return plan(trackContext, lines, maxDistance, gaps, null, null);
	}

	/**
	 * @param yours invisible barriers drawn (utils.geo.InvisibleBarriers), in the
	 *        editor's frame: matched as the barriers are, as invisible barriers
	 *        (gapStyle; a game with none: the sides end there, keeping their
	 *        style); null for none
	 * @param removed the ends of the invisible barriers across gaps the plan isn't
	 *        to add (see bridges): each the two ends, in the editor's frame; null for none
	 */
	public static Plan plan(TrackContext trackContext, List<Line> lines, double maxDistance, boolean gaps, List<double[][]> yours,
		List<double[][]> removed)
	{
		Plan plan = new Plan();
		plan.maxDistance = maxDistance;
		SegmentVector segments = trackContext.getTrackData().getSegments();
		boolean[][] pitSide = pitSide(trackContext, plan);
		String none = gapStyle(trackContext);
		gaps &= none != null;
		if (yours != null && !yours.isEmpty())
		{
			lines = new ArrayList<Line>(lines);
			for (double[][] points : yours)
				if (points.length >= 2)
				{
					lines.add(new Line(none, INVISIBLE_KIND, Double.NaN, 0, points));
					plan.yours++;
				}
		}
		// the gaps between two barriers' ends, any way they go: a side carried out to
		// another part of the track stops at one (gapAcross)
		List<double[][]> endGaps = endGaps(lines);
		double[] alongStart = new double[segments.size() + 1];
		double[][] road = roadEdges(segments, alongStart);
		lines = bridges(lines, none != null ? road : null, removed);
		double lapLength = alongStart[segments.size()];
		plan.alongStart = alongStart;
		for (int hand = 0; hand < 2; hand++)
		{
			boolean right = hand == 1;
			List<List<Sample>> all = new ArrayList<List<Sample>>();
			boolean[] matched = new boolean[segments.size()];
			List<Sample> lap = new ArrayList<Sample>();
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
					double reach = ahead;
					boolean found = cast(sample, lines, Math.min(maxDistance, ahead));
					// no further than a barrier straight out, ours or another part's (ours may
					// be dropped later, and the side then have none)
					if (found)
						reach = Math.min(reach, sample.distance - face(sample.line));
					boolean theirs = found && !ours(sample, road, lapLength);
					// another part's at another level (over or under this one): not this side's at all, nor one it goes out
					// to
					// and one past a part of the track at another level, straight out (the barrier beyond a hairpin's other leg
					// that climbs away): that part between
					boolean otherLevel = found && (theirs && !nearestLevel(sample, road, lapLength)
						|| sample.distance > roadAheadAny(sample, road) && roadAheadAny(sample, road) < ahead);
					if (otherLevel)
					{
						found = false;
						reach = ahead;
					}
					// another part's barrier between the track here and that part: kept aside (a
					// side with no barrier of its own goes out to it, see gaps)
					if (theirs && !otherLevel && sample.distance < ahead)
					{
						sample.foreignDistance = sample.distance;
						sample.foreignLine = sample.line;
					}
					if (theirs)
					{
						sample.hit = null;
						sample.line = null;
					}
					// carried out to it only round a bend: the part of the track straight out no
					// further along the track's middle than round a half circle that far out
					// and the track's width more (the middle goes round outside the edge), else
					// a part of the track elsewhere
					double along = roadAheadAlong(sample, road), apart = Math.abs(along - sample.along);
					apart = Math.min(apart, lapLength - apart);
					// or out to another part's barrier, before that part: the ground up to it is
					// between the track and a barrier
					// not through an opening in the barrier near the track (an access gap): the
					// side there stays as it is, the barrier stepping across the opening
					double opening = gapAcross(sample, endGaps);
					if (ahead <= maxDistance && apart <= Math.PI * (ahead + BEND_WIDTH) + 1 && opening >= BRIDGE_FROM)
						sample.ahead = Math.min(reach, opening);
					// none: is there one a little further out, past the limit?
					if (sample.hit == null && maxDistance < ahead && cast(sample, lines, Math.min(maxDistance + BEYOND, ahead)))
					{
						if (ours(sample, road, lapLength))
							plan.beyond[hand] += sample.weight;
						sample.hit = null;
						sample.line = null;
					}
				}
				lap.addAll(samples);
				plan.segments[hand]++;
			}
			List<Double> handEnds = new ArrayList<Double>();
			barrierEnds(lap, handEnds, plan.accessGaps, hand, alongStart, lines);
			plan.ends.addAll(handEnds);
			dropJumps(lap);
			for (List<Sample> samples : all)
				dropEndJumps(samples, lines);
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
				matched[s] = !pitSide[hand][s] && length > 0 && (found / length >= MATCHED || missesAtAnEnd(samples)) && hits(samples) >= 2;
			}
			for (int s = 0; s < segments.size(); s++)
			{
				if (!matched[s])
					continue;
				Segment segment = segments.get(s);
				List<Sample> samples = all.get(s);
				Change change = new Change(segment, right);
				change.samples = samples;
				change.alongFrom = alongStart[s];
				change.alongTo = alongStart[s + 1];
				for (double e : handEnds)
					change.step |= Math.abs(e - alongStart[s]) < STEP_NEAR;
				GameSides.State state = GameSides.of(segment, right, trackContext);
				// its own width, set: one that isn't set is the side before's, and after a
				// side with no barrier that's none (0), which would build nothing
				SegmentSide main = right ? trackContext.getTrackData().getMainTrack().getRight() : trackContext.getTrackData().getMainTrack().getLeft();
				change.barrierWidth = state.barrierWidth > 0 ? state.barrierWidth
					: main.getBarrierWidth() > 0 ? main.getBarrierWidth() : WALL_WIDTH;
				// the kind of barrier most of it is, and the heights and widths OpenStreetMap gives
				Map<String, Double> styles = new LinkedHashMap<String, Double>();
				double length = 0, found = 0;
				for (Sample sample : samples)
				{
					length += sample.weight;
					if (sample.hit == null || sample.weight <= 0)
						continue;
					found += sample.weight;
					add(styles, sample.line.style, sample.weight);
					add(change.kinds, sample.line.kind, sample.weight);
					add(plan.kinds.get(hand), sample.line.kind, sample.weight);
				}
				// the heights and widths of the barriers of the kind it's built as only: not an
				// invisible one across a gap beside it (0 wide), nor another kind
				String kind = change.kinds.isEmpty() ? null : most(change.kinds);
				List<Double> heights = new ArrayList<Double>(), widths = new ArrayList<Double>();
				for (Sample sample : samples)
				{
					if (sample.hit == null || sample.weight <= 0 || kind == null || !kind.equals(sample.line.kind))
						continue;
					if (!Double.isNaN(sample.line.height))
						heights.add(sample.line.height);
					if (!Double.isNaN(sample.line.width))
						widths.add(sample.line.width);
				}
				change.found = found / length;
				if (styles.isEmpty())
					change.style = state.barrierStyle;
				else if (INVISIBLE_KIND.equals(most(change.kinds)))
				{
					// mostly across a gap between two barriers' ends (see bridges), or one
					// drawn: an invisible barrier (a game with none: the side ends there, its
					// style as it is)
					change.style = none != null ? none : state.barrierStyle;
					change.barrierWidth = 0;
				}
				else
				{
					// the barrier as OpenStreetMap's kind of it is built: its style, surface,
					// width and height, the height and width its tags give (the middle one)
					utils.geo.Barriers.Profile profile = utils.geo.Barriers.profile(kind);
					change.style = profile.style;
					change.surface = profile.surface;
					change.height = heights.isEmpty() ? profile.height : middle(heights);
					change.barrierWidth = utils.geo.Barriers.FENCE.equals(profile.style) ? 0 : widths.isEmpty() ? profile.width : middle(widths);
					// a tire wall more than a row of tires deep: a surface of its own (TyreWalls)
					if (utils.geo.Barriers.TYRE_WALL.equals(kind))
						change.surface = TyreWalls.surfaceName(TyreWalls.rows(change.barrierWidth));
				}
				Sample first = steadyHit(samples, false), last = steadyHit(samples, true);
				// (a barrier's line is its middle; a footprint's outline is its face: all of it beyond)
				double half = first.line != null && first.line.face ? 0 : change.barrierWidth / 2;
				change.startWidth = Math.max(0, endDistance(samples.get(0), first, lines) - half);
				change.endWidth = Math.max(0, endDistance(samples.get(samples.size() - 1), last, lines) - half);
				change.startSample = samples.get(0);
				change.endSample = samples.get(samples.size() - 1);
				change.startLine = first.line;
				change.endLine = last.line;
				plan.changes.add(change);
				plan.matched[hand]++;
				plan.following[hand] += length;
			}
			if (gaps)
				gaps(plan, trackContext, all, matched, pitSide[hand], right, none);
		}
		// a step wherever the barrier the side follows changes (barrierEnds leaves out
		// barriers in pieces end to end), and across a gap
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
			c.step = before != null;
			// an access gap here: the barrier before ends and the one after starts on
			// this line, each carried on (or cut short) along its end piece
			// (the nearest one, and only between the barriers the sides either side follow:
			// a segment shorter than STEP_NEAR has a gap near both its ends)
			AccessGap access = null;
			double nearestGap = STEP_NEAR;
			for (AccessGap g : plan.accessGaps)
				if ((g.hand == 1) == c.right && Math.abs(g.along - plan.alongStart[s]) < nearestGap && before != null
					&& g.before == before.endLine && g.after == c.startLine)
				{
					access = g;
					nearestGap = Math.abs(g.along - plan.alongStart[s]);
				}
			if (c.step && access != null)
			{
				double w = meetOrExtend(c.startSample, access.after, null, 0), v = meetOrExtend(before.endSample, access.before, null, 0);
				// not when an end piece runs nearly along the line (its end would move far)
				if (!Double.isNaN(w) && !Double.isNaN(v) && moved(c.startSample, access.after, w) <= GAP_MOVED
					&& moved(before.endSample, access.before, v) <= GAP_MOVED)
				{
					c.startWidth = Math.max(0, w - toFace(c, access.after));
					c.startLine = null;
					before.endWidth = Math.max(0, v - toFace(before, access.before));
					before.endLine = null;
					plan.accessLined++;
					plan.accessMoved = Math.max(plan.accessMoved,
						Math.max(moved(c.startSample, access.after, w), moved(before.endSample, access.before, v)));
				}
			}
			// the step square across where the barriers end and start: each side's corner
			// on the line between the segments where its barrier is, or its end is
			// (where the line across crosses the barrier near where the side's end is: not
			// another part of it far beyond, the line past the end of the part followed)
			if (c.step && !c.gap && c.startLine != null)
			{
				double w = meetOrExtend(c.startSample, c.startLine, null, 0);
				if (!Double.isNaN(w) && Math.abs(w - toFace(c, c.startLine) - c.startWidth) <= END_REACH)
					c.startWidth = Math.max(0, w - toFace(c, c.startLine));
			}
			if (c.step && !before.gap && before.endLine != null)
			{
				double w = meetOrExtend(before.endSample, before.endLine, null, 0);
				if (!Double.isNaN(w) && Math.abs(w - toFace(before, before.endLine) - before.endWidth) <= END_REACH)
					before.endWidth = Math.max(0, w - toFace(before, before.endLine));
			}
		}
		// the invisible barriers added across gaps that sides meet (the others change nothing)
		java.util.Set<Line> met = new java.util.LinkedHashSet<Line>();
		for (Change c : plan.changes)
			if (c.samples != null)
				for (Sample sample : c.samples)
					if (sample.line != null && sample.line.invisible)
						met.add(sample.line);
		for (Line line : lines)
			if (met.contains(line))
				plan.invisibleBridges.add(line.points);
		joinRuns(plan, segments);
		fillHoles(plan);
		// CSR, experimental: the sides that curve with their barriers
		if (trackContext.getVariableBorderWidth())
			tangents(plan, segments);
		bulges(plan);
		// one width all round: no zippers (experimental) to end the sides inside a
		// tight curve, so none reaches past the curve's center
		if (!trackContext.getVariableBorderWidth())
			shortOfCenters(trackContext, plan);
		// a barrier two parts of the track share: built once (shared), the sides' widths as they are now
		if (GameSides.INVISIBLE.equals(none))
			shared(plan);
		return plan;
	}

	/** how near two parts' finds on one barrier are to be the same place on it, m */
	static final double	SHARED_NEAR		= 1;
	/** how far apart along the track two finds are to be on two parts of it, m */
	static final double	SHARED_APART	= 60;
	/** the shortest stretch of shared barrier, or of one not shared, between segment ends there, m */
	static final double	SHARED_RUN		= 10;

	/**
	 * CSR: a barrier two parts of the track both follow (a wall between two parallel
	 * stretches, the pit wall between the pit lane and the straight) is built once:
	 * by the part that comes first along the lap; the other's side ends on it the
	 * same (its widths as matched) with an invisible barrier, which the cars still
	 * hit and trackgen's terrain still meets, and which neither trackgen nor the 3D
	 * view builds. Two parts share it where their finds on the same barrier are
	 * within SHARED_NEAR and SHARED_APART or more apart along the track. A side that
	 * shares it for MATCHED of its finds or more is invisible; segment ends go where
	 * a stretch of it starts and ends (ends), so a side that shares it for some of
	 * its length is split there.
	 */
	private static void shared(Plan plan)
	{
		double lap = plan.alongStart[plan.alongStart.length - 1];
		// every find on a barrier (not an invisible one), by a grid of SHARED_NEAR cells
		java.util.Map<Long, List<Object[]>> grid = new java.util.HashMap<Long, List<Object[]>>();
		for (Change c : plan.changes)
		{
			if (c.gap || c.foreign || c.samples == null)
				continue;
			for (Sample sample : c.samples)
				if (sample.hit != null && sample.line != null && !sample.line.invisible && !INVISIBLE_KIND.equals(sample.line.kind))
				{
					long key = sharedCell(sample.hit[0], sample.hit[1]);
					List<Object[]> list = grid.get(key);
					if (list == null)
						grid.put(key, list = new ArrayList<Object[]>());
					list.add(new Object[] { sample, c });
				}
		}
		// each find another part's find on the same barrier is beside, earlier along the lap: that part builds it
		java.util.Set<Sample> second = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Sample, Boolean>());
		for (List<Object[]> list : grid.values())
			for (Object[] o : list)
			{
				Sample a = (Sample) o[0];
				long cx = (long) Math.floor(a.hit[0] / SHARED_NEAR), cy = (long) Math.floor(a.hit[1] / SHARED_NEAR);
				for (long dx = -1; dx <= 1 && !second.contains(a); dx++)
					for (long dy = -1; dy <= 1 && !second.contains(a); dy++)
					{
						List<Object[]> near = grid.get(((cx + dx) << 32) ^ ((cy + dy) & 0xffffffffL));
						if (near == null)
							continue;
						for (Object[] p : near)
						{
							Sample b = (Sample) p[0];
							if (b == a || b.line != a.line || b.along >= a.along)
								continue;
							double apart = Math.abs(a.along - b.along);
							apart = Math.min(apart, lap - apart);
							if (apart >= SHARED_APART && Math.hypot(a.hit[0] - b.hit[0], a.hit[1] - b.hit[1]) <= SHARED_NEAR)
							{
								second.add(a);
								break;
							}
						}
					}
			}
		if (second.isEmpty())
			return;
		for (Change c : plan.changes)
		{
			if (c.gap || c.foreign || c.samples == null)
				continue;
			double found = 0, theirs = 0;
			for (Sample sample : c.samples)
				if (sample.hit != null)
				{
					found += sample.weight;
					if (second.contains(sample))
						theirs += sample.weight;
				}
			if (found <= 0 || theirs / found < MATCHED)
				continue;
			c.style = GameSides.INVISIBLE;
			c.barrierWidth = 0;
			c.height = Double.NaN;
			c.surface = null;
			int hand = c.right ? 1 : 0;
			plan.shared[hand]++;
			plan.sharedLength[hand] += c.alongTo - c.alongFrom;
		}
		// segment ends where a stretch of shared barrier starts and ends, along each hand's
		// finds in order (runs of SHARED_RUN or more either side)
		for (int hand = 0; hand < 2; hand++)
		{
			List<Sample> lap2 = new ArrayList<Sample>();
			for (Change c : plan.changes)
				if ((c.right ? 1 : 0) == hand && !c.gap && !c.foreign && c.samples != null)
					for (Sample sample : c.samples)
						if (sample.hit != null)
							lap2.add(sample);
			lap2.sort((x, y) -> Double.compare(x.along, y.along));
			int runStart = 0;
			List<double[]> runs = new ArrayList<double[]>();
			for (int i = 1; i <= lap2.size(); i++)
				if (i == lap2.size() || second.contains(lap2.get(i)) != second.contains(lap2.get(runStart))
					|| lap2.get(i).along - lap2.get(i - 1).along > SHARED_RUN)
				{
					runs.add(new double[] { lap2.get(runStart).along, lap2.get(i - 1).along, second.contains(lap2.get(runStart)) ? 1 : 0 });
					runStart = i;
				}
			for (int r = 0; r < runs.size(); r++)
			{
				double[] run = runs.get(r);
				if (run[2] == 0 || run[1] - run[0] < SHARED_RUN)
					continue;
				// where it starts, after a run of its own finds; where it ends, before one
				double[] before = r > 0 ? runs.get(r - 1) : null, after = r + 1 < runs.size() ? runs.get(r + 1) : null;
				if (before != null && before[2] == 0 && before[1] - before[0] >= SHARED_RUN && run[0] - before[1] <= SHARED_RUN)
					plan.ends.add((before[1] + run[0]) / 2);
				if (after != null && after[2] == 0 && after[1] - after[0] >= SHARED_RUN && after[0] - run[1] <= SHARED_RUN)
					plan.ends.add((run[1] + after[0]) / 2);
			}
		}
	}

	private static long sharedCell(double x, double y)
	{
		return ((long) Math.floor(x / SHARED_NEAR) << 32) ^ ((long) Math.floor(y / SHARED_NEAR) & 0xffffffffL);
	}

	/**
	 * One width all round (variable widths being experimental, the hairpins aren't
	 * zipped, see Zipper): a side on the inside of a curve that, out to its barrier,
	 * would reach past the curve's center, where the game folds it and its barrier
	 * over, is cut short of the center, as TrackFitter.fitSidesToCurves does on an
	 * import. Where even its barrier doesn't fit, the side goes as far as it can with
	 * none: the game's no barrier (TORCS: a fence, which has no width).
	 */
	private static void shortOfCenters(TrackContext trackContext, Plan plan)
	{
		for (Change c : plan.changes)
		{
			Segment segment = c.segment;
			if (!(segment instanceof Curve) || c.right != segment.getType().equals("rgt"))
				continue;
			GameSides.State state = GameSides.of(segment, c.right, trackContext);
			// the barrier's width: the one the plan gives it, else the side's; none for a
			// fence, no barrier or an invisible one
			String style = c.style != null ? c.style : state.barrierStyle;
			double barrier = !Double.isNaN(c.barrierWidth) ? c.barrierWidth : state.barrierWidth;
			if (style == null || style.startsWith("fence") || style.equals("no barrier") || style.equals(GameSides.INVISIBLE) || !(barrier > 0))
				barrier = 0;
			double without = roomInside(trackContext, segment, state), withBarrier = without - barrier;
			double start = Double.isNaN(c.startWidth) ? state.sideStartWidth : c.startWidth;
			double end = Double.isNaN(c.endWidth) ? state.sideEndWidth : c.endWidth;
			if (Math.max(start, end) <= withBarrier)
				continue;
			c.shortOfCenter = true;
			plan.shortOfCenter++;
			double room = withBarrier >= 0 ? withBarrier : Math.max(0, without);
			c.noRoomForBarrier = withBarrier < 0 && barrier > 0;
			c.startWidth = Math.max(0, Math.min(start, Math.floor(room * 100) / 100));
			c.endWidth = Math.max(0, Math.min(end, Math.floor(room * 100) / 100));
			// exactly as cut, not rounded up past it
			c.exact = false;
		}
	}

	/**
	 * The room a curve leaves the side on its inside, past which the game folds it over.
	 *
	 * @param trackContext the track
	 * @param segment the curve
	 * @param state its inside side, as the game has it
	 * @return how wide the side can be short of the curve's center, its barrier's width included, m (less than 0 when its border doesn't fit)
	 */
	static double roomInside(TrackContext trackContext, Segment segment, GameSides.State state)
	{
		double radius = Math.min(((Curve) segment).getRadiusStart(), ((Curve) segment).getValidRadiusEnd());
		double[] w = segment.getValidMainWidths(trackContext);
		double inner = segment.getType().equals("rgt") ? Math.max(w[1], w[3]) : Math.max(w[0], w[2]);
		return radius - 0.1 - inner - Math.max(state.borderStartWidth, state.borderEndWidth);
	}

	/** how far a straight side's edge may go past its barrier's face between its ends, m */
	private static final double	BULGE		= 0.2;
	/** the most pieces a segment is split into for that */
	private static final int	BULGE_CUTS	= 8;
	/**
	 * how far a straight side's edge may be off its own barrier between its ends, in
	 * or out, m: the game builds the edge straight from one end's width to the other's,
	 * and where the barrier curves the edge cuts across (BULGE: past another part's,
	 * where it would overlap that part's side)
	 */
	private static final double	OWN_BULGE	= 0.3;

	/**
	 * Where a side out to another part of the track's barrier, straight between its
	 * ends, would go past the barrier's face in between (the barrier curves
	 * towards the track along a long segment, or has a corner there), the
	 * segment is split into pieces short enough that it doesn't: plan.ends gets
	 * the cuts. A side's edge cutting through the barrier overlaps the side behind
	 * it, another part of the track's.
	 */
	private static void bulges(Plan plan)
	{
		for (Change c : plan.changes)
		{
			if (c.gap || c.samples == null || c.samples.size() < 3 || c.found <= 0)
				continue;
			// a side with its own barrier: within OWN_BULGE of it, straight (one planned
			// with a curved edge too, for where a zipper makes it straight)
			if (!c.foreign)
			{
				ownBulges(plan, c);
				continue;
			}
			if (c.spline)
				continue;
			double start = Double.NaN, end = Double.NaN;
			for (Sample s : c.samples)
				if (!Double.isNaN(s.along))
				{
					if (Double.isNaN(start) || s.along < start)
						start = s.along;
					if (Double.isNaN(end) || s.along > end)
						end = s.along;
				}
			double length = end - start;
			if (!(length > 0))
				continue;
			double half = c.barrierWidth / 2, worst = 0;
			for (Sample s : c.samples)
			{
				if (s.foreignLine == null)
					continue;
				double f = (s.along - start) / length;
				double straight = c.startWidth + (c.endWidth - c.startWidth) * f;
				worst = Math.max(worst, straight - (s.foreignDistance - face(s.foreignLine)));
			}
			if (worst > BULGE)
			{
				// the bulge goes as the square of the piece's length
				int pieces = (int) Math.min(BULGE_CUTS, Math.ceil(Math.sqrt(worst / BULGE)));
				for (int k = 1; k < pieces; k++)
					plan.ends.add(start + length * k / pieces);
				continue;
			}
			// a corner of the barrier between two samples, the side's edge past it: cut
			// where the way out goes nearest it
			Sample a = c.samples.get(0), b = c.samples.get(c.samples.size() - 1);
			double[] p = { a.at[0] + a.normal[0] * c.startWidth, a.at[1] + a.normal[1] * c.startWidth };
			double[] q = { b.at[0] + b.normal[0] * c.endWidth, b.at[1] + b.normal[1] * c.endWidth };
			for (Line line : new Line[] { c.startLine, c.endLine })
			{
				if (line == null)
					continue;
				for (double[] v : line.points)
				{
					// beside the edge, and the edge past it (the corner nearer the track)
					double ex = q[0] - p[0], ey = q[1] - p[1], l2 = ex * ex + ey * ey;
					if (l2 < 1e-9)
						continue;
					double t = ((v[0] - p[0]) * ex + (v[1] - p[1]) * ey) / l2;
					if (t <= 0.02 || t >= 0.98)
						continue;
					double[] on = { p[0] + ex * t, p[1] + ey * t };
					Sample near = null;
					double nearest = Double.POSITIVE_INFINITY;
					for (Sample s : c.samples)
					{
						double d = Math.abs((v[0] - s.at[0]) * s.normal[1] - (v[1] - s.at[1]) * s.normal[0]);
						if (d < nearest)
						{
							nearest = d;
							near = s;
						}
					}
					if (near == null)
						continue;
					double out = (v[0] - near.at[0]) * near.normal[0] + (v[1] - near.at[1]) * near.normal[1];
					double edge = (on[0] - near.at[0]) * near.normal[0] + (on[1] - near.at[1]) * near.normal[1];
					if (edge - (out - half) > BULGE && near != a && near != b)
						plan.ends.add(near.along);
				}
			}
		}
	}

	/**
	 * Where a side following its own barrier, straight between its ends, would be more
	 * than OWN_BULGE off it in between (the barrier curving towards the track or away
	 * from it along a long segment), the segment is split into pieces short enough
	 * that it isn't: plan.bulgeEnds gets the cuts. Only the finds on the barriers the side
	 * ends on count (not another one it passes in between).
	 */
	private static void ownBulges(Plan plan, Change c)
	{
		double start = Double.NaN, end = Double.NaN;
		for (Sample s : c.samples)
			if (!Double.isNaN(s.along))
			{
				if (Double.isNaN(start) || s.along < start)
					start = s.along;
				if (Double.isNaN(end) || s.along > end)
					end = s.along;
			}
		double length = end - start;
		if (!(length > 0))
			return;
		double worst = 0;
		for (Sample s : c.samples)
		{
			if (s.hit == null || s.line == null || (s.line != c.startLine && s.line != c.endLine))
				continue;
			double f = (s.along - start) / length;
			double straight = c.startWidth + (c.endWidth - c.startWidth) * f;
			worst = Math.max(worst, Math.abs(straight - (s.distance - toFace(c, s.line))));
		}
		if (worst > OWN_BULGE)
		{
			// the bulge goes as the square of the piece's length (to half the
			// tolerance: a barrier's curve isn't quite a parabola, and the pieces
			// mustn't need splitting again when the track is imported again)
			int pieces = (int) Math.min(BULGE_CUTS, Math.ceil(Math.sqrt(worst / (OWN_BULGE / 2))));
			for (int k = 1; k < pieces; k++)
				if (c.spline)
					plan.curvedBulges.add(new double[] { start + length * k / pieces, start, end, c.right ? 1 : 0 });
				else
					plan.bulgeEnds.add(start + length * k / pieces);
		}
	}

	/** how near two barriers have to be where two sides meet to be joined there, m */
	private static final double	JOIN_NEAR	= 1;

	/**
	 * Where a side follows a barrier on from the side before it with no step (the
	 * same barrier, or pieces of it end to end), both reach out to the same place on
	 * the barrier where they meet: as far out as the barrier is there, straight out
	 * from where they meet between the two sides' ways out. Each side's width at its
	 * ends was where it found the barrier first and last, out its own way, which can
	 * be far apart where the barrier isn't parallel to the track: their outer corners,
	 * and the barrier the game builds on them, would not meet. Not where they follow
	 * different barriers further apart than JOIN_NEAR there: that's a step.
	 */
	private static void joinRuns(Plan plan, SegmentVector segments)
	{
		int n = segments.size();
		for (int hand = 0; hand < 2; hand++)
		{
			boolean right = hand == 1;
			Change[] by = new Change[n];
			for (Change c : plan.changes)
				if (c.right == right)
					by[segments.indexOf(c.segment)] = c;
			for (int s = 0; s < n; s++)
			{
				Change c = by[s], before = by[(s + n - 1) % n];
				if (c == null || before == null || c == before || c.step || c.gap || before.gap)
					continue;
				if (c.startSample == null || before.endSample == null)
					continue;
				// straight out from where they meet, between their two ways out
				Sample there = new Sample();
				there.at = new double[] { (c.startSample.at[0] + before.endSample.at[0]) / 2, (c.startSample.at[1] + before.endSample.at[1]) / 2 };
				double nx = c.startSample.normal[0] + before.endSample.normal[0], ny = c.startSample.normal[1] + before.endSample.normal[1];
				double lg = Math.hypot(nx, ny);
				if (lg < 1e-9)
					continue;
				there.normal = new double[] { nx / lg, ny / lg };
				there.back = Math.min(c.startSample.back, before.endSample.back);
				double at;
				if (c.startLine != null && c.startLine == before.endLine)
					at = meetOrExtend(there, c.startLine, null, 0);
				else
				{
					// pieces of a barrier end to end, or none found at one of the ends
					double w = meetOrExtend(there, c.startLine != null ? c.startLine : before.endLine, null, 0);
					double v = meetOrExtend(there, before.endLine != null ? before.endLine : c.startLine, null, 0);
					if (Double.isNaN(w) || Double.isNaN(v) || Math.abs(w - v) > JOIN_NEAR)
						continue;
					at = (w + v) / 2;
				}
				if (Double.isNaN(at))
					continue;
				double face = (toFace(c, c.startLine) + toFace(before, before.endLine)) / 2;
				// each out to the same place on the barrier, from its own inner edge: where
				// the borders differ there (a run-off's border ending square), they start
				// apart along the line across, and as wide as each other the barrier would
				// step out on one and in on the other
				double bx = there.at[0] + there.normal[0] * at, by2 = there.at[1] + there.normal[1] * at;
				c.startWidth = Math.max(0, (bx - c.startSample.at[0]) * there.normal[0] + (by2 - c.startSample.at[1]) * there.normal[1] - face);
				before.endWidth = Math.max(0, (bx - before.endSample.at[0]) * there.normal[0] + (by2 - before.endSample.at[1]) * there.normal[1] - face);
			}
		}
	}

	/** how far from a segment's end, either way, the barrier's slope there is measured over, m */
	public static final double	SLOPE_REACH		= 15;
	/** how much nearer the barrier, at its furthest, a side's edge has to be curving than straight to curve, m */
	public static final double	SPLINE_GAIN		= 0.05;

	/**
	 * CSR, experimental: each side that follows a barrier gets its width's slopes at
	 * its ends, the tangents of its curve. Sides that go on one into the next with no
	 * step (a run) share the slope where they meet, so their edges meet with no
	 * corner, and the run's slopes are the ones that put its edges nearest the
	 * barrier: least squares over every place it was found (see fitRun), kept near
	 * the barrier's own slopes there (measured over SLOPE_REACH each way) where too
	 * little was found to tell. A side whose edge, curving by its slopes, is nearer
	 * the barrier than straight between its ends by at least SPLINE_GAIN where it's
	 * furthest becomes edge mode spline; the others stay straight. Where a curving
	 * side meets a straight one, its slope there is the straight one's (no corner
	 * either), if it still gains. A zipper's sides (exact) are left straight.
	 */
	private static void tangents(Plan plan, SegmentVector segments)
	{
		int n = segments.size();
		for (int hand = 0; hand < 2; hand++)
		{
			boolean right = hand == 1;
			Change[] by = new Change[n];
			for (Change c : plan.changes)
				if (c.right == right && fits(c))
					by[segments.indexOf(c.segment)] = c;
			// whether the side goes on from the one before with no step: they share a slope
			boolean[] shared = new boolean[n];
			for (int s = 0; s < n; s++)
			{
				Change c = by[s], before = by[(s + n - 1) % n];
				shared[s] = c != null && before != null && before != c && !c.step;
			}
			// the runs, each from a side that doesn't go on from the one before (or the
			// whole lap, when every side does)
			boolean[] done = new boolean[n];
			for (int first = 0; first < n; first++)
			{
				if (by[first] == null || done[first] || shared[first])
					continue;
				List<Change> run = new ArrayList<Change>();
				for (int s = first; by[s] != null && !done[s] && (s == first || shared[s]); s = (s + 1) % n)
				{
					run.add(by[s]);
					done[s] = true;
				}
				fitRun(run, false);
			}
			List<Change> lap = new ArrayList<Change>();
			for (int s = 0; s < n; s++)
				if (by[s] != null && !done[s])
					lap.add(by[s]);
			if (!lap.isEmpty())
				fitRun(lap, lap.size() == n);
			for (Change c : by)
				if (c != null)
					c.spline = gains(c);
			// a curving side beside a straight one, with no step: its slope there the
			// straight one's, so the edge has no corner
			for (int s = 0; s < n; s++)
			{
				Change c = by[s];
				if (c == null || !c.spline)
					continue;
				Change before = by[(s + n - 1) % n], after = by[(s + 1) % n];
				double start = c.startTangent, end = c.endTangent;
				if (shared[s] && !before.spline)
					start = tangent(c, straightSlope(before));
				if (after != null && after != c && shared[(s + 1) % n] && !after.spline)
					end = tangent(c, straightSlope(after));
				if (start != c.startTangent || end != c.endTangent)
				{
					c.startTangent = start;
					c.endTangent = end;
					c.spline = gains(c);
				}
			}
			for (Change c : by)
				if (c != null && !c.spline)
					c.startTangent = c.endTangent = Double.NaN;
		}
	}

	/** how much a run's slopes are kept to the barrier's own, against how near its edges are (m squared per slope squared) */
	private static final double	SLOPE_PRIOR	= 1;

	/**
	 * The slopes of a run of sides that go on one into the next with no step: one at
	 * each place two meet, and at the run's ends (none there for the whole lap,
	 * closed). Each side's width a fraction t along is its Hermite curve, h0(t) start
	 * + h1(t) end + h2(t) L slope at its start + h3(t) L slope at its end (L how far
	 * along it is), which is linear in the slopes, so the slopes that put the curves
	 * nearest the barrier where it was found, kept to its measured slopes by
	 * SLOPE_PRIOR, are a least-squares fit (its normal equations solved).
	 */
	private static void fitRun(List<Change> run, boolean closed)
	{
		int m = run.size(), k = closed ? m : m + 1;
		double[][] a = new double[k][k];
		double[] b = new double[k];
		// kept to the barrier's own slopes
		for (int j = 0; j < k; j++)
		{
			Change after = j < m ? run.get(j) : null, before = j > 0 ? run.get(j - 1) : closed ? run.get(m - 1) : null;
			double prior = after != null && before != null ? slopeAcross(before, after) : after != null ? slopeAt(after, true) : slopeAt(before, false);
			a[j][j] += SLOPE_PRIOR;
			b[j] += SLOPE_PRIOR * prior;
		}
		for (int i = 0; i < m; i++)
		{
			Change c = run.get(i);
			int j0 = i, j1 = (i + 1) % k;
			double span = c.alongTo - c.alongFrom;
			for (Sample sample : c.samples)
			{
				if (sample.hit == null)
					continue;
				double t = Math.max(0, Math.min(1, (sample.along - c.alongFrom) / span));
				double t2 = t * t, t3 = t2 * t;
				double h1 = 3 * t2 - 2 * t3, h0 = 1 - h1, h2 = (t3 - 2 * t2 + t) * span, h3 = (t3 - t2) * span;
				double r = width(c, sample) - h0 * c.startWidth - h1 * c.endWidth;
				a[j0][j0] += h2 * h2;
				a[j0][j1] += h2 * h3;
				a[j1][j0] += h2 * h3;
				a[j1][j1] += h3 * h3;
				b[j0] += h2 * r;
				b[j1] += h3 * r;
			}
		}
		double[] slope = solve(a, b);
		for (int i = 0; i < m; i++)
			setTangents(run.get(i), slope[i], slope[(i + 1) % k]);
	}

	/** @return x where a x = b (Gaussian elimination with partial pivoting; a and b are changed) */
	private static double[] solve(double[][] a, double[] b)
	{
		int n = b.length;
		for (int c = 0; c < n; c++)
		{
			int p = c;
			for (int r = c + 1; r < n; r++)
				if (Math.abs(a[r][c]) > Math.abs(a[p][c]))
					p = r;
			double[] row = a[c];
			a[c] = a[p];
			a[p] = row;
			double v = b[c];
			b[c] = b[p];
			b[p] = v;
			for (int r = c + 1; r < n; r++)
			{
				double f = a[r][c] / a[c][c];
				if (f == 0)
					continue;
				for (int q = c; q < n; q++)
					a[r][q] -= f * a[c][q];
				b[r] -= f * b[c];
			}
		}
		double[] x = new double[n];
		for (int r = n - 1; r >= 0; r--)
		{
			double v = b[r];
			for (int q = r + 1; q < n; q++)
				v -= a[r][q] * x[q];
			x[r] = v / a[r][r];
		}
		return x;
	}

	/** @return whether the side follows a barrier its tangents can be measured from */
	private static boolean fits(Change c)
	{
		return c.samples != null && !c.gap && !c.exact && c.alongTo > c.alongFrom;
	}

	/** @return the side's width at the sample: out to the barrier's middle less half its width */
	private static double width(Change c, Sample sample)
	{
		return sample.distance - c.barrierWidth / 2;
	}

	/** @return the slope of the side's straight line, m per m along */
	private static double straightSlope(Change c)
	{
		return (c.endWidth - c.startWidth) / (c.alongTo - c.alongFrom);
	}

	/** @return the barrier's slope near the side's start (or end), m per m along: its straight line's when too little is found */
	private static double slopeAt(Change c, boolean atStart)
	{
		double from = atStart ? c.alongFrom : c.alongTo - SLOPE_REACH, to = atStart ? c.alongFrom + SLOPE_REACH : c.alongTo;
		List<double[]> points = new ArrayList<double[]>();
		addWidths(points, c, from, to);
		double slope = slope(points);
		return Double.isNaN(slope) ? straightSlope(c) : slope;
	}

	/** @return the barrier's slope across the end where one side goes on into the next, m per m along */
	private static double slopeAcross(Change before, Change after)
	{
		List<double[]> points = new ArrayList<double[]>();
		// the one before's along the lap, carried on past the lap's end to the one after's
		double shift = after.alongFrom < before.alongTo - 1e-6 ? before.alongTo - after.alongFrom : 0;
		addWidths(points, before, before.alongTo - SLOPE_REACH, before.alongTo);
		List<double[]> next = new ArrayList<double[]>();
		addWidths(next, after, after.alongFrom, after.alongFrom + SLOPE_REACH);
		for (double[] p : next)
			points.add(new double[] { p[0] + shift, p[1] });
		double slope = slope(points);
		return Double.isNaN(slope) ? (straightSlope(before) + straightSlope(after)) / 2 : slope;
	}

	/** adds { along, width } for the side's barrier found between from and to along the track */
	private static void addWidths(List<double[]> points, Change c, double from, double to)
	{
		for (Sample sample : c.samples)
			if (sample.hit != null && sample.along >= from - 1e-6 && sample.along <= to + 1e-6)
				points.add(new double[] { sample.along, width(c, sample) });
	}

	/** @return the least-squares slope of the points, or NaN with fewer than 3 or none apart */
	private static double slope(List<double[]> points)
	{
		if (points.size() < 3)
			return Double.NaN;
		double mx = 0, my = 0;
		for (double[] p : points)
		{
			mx += p[0];
			my += p[1];
		}
		mx /= points.size();
		my /= points.size();
		double sxy = 0, sxx = 0;
		for (double[] p : points)
		{
			sxy += (p[0] - mx) * (p[1] - my);
			sxx += (p[0] - mx) * (p[0] - mx);
		}
		return sxx > 1e-9 ? sxy / sxx : Double.NaN;
	}

	/** @return a slope (m per m along) as the side's tangent: %, of the segment's length as the game has it, to a hundredth */
	private static double tangent(Change c, double slope)
	{
		double length = c.segment.getFormulaLength();
		if (!(length > 0))
			return 0;
		return Math.round(100.0 * slope * (c.alongTo - c.alongFrom) / length * 100) / 100.0;
	}

	private static void setTangents(Change c, double start, double end)
	{
		c.startTangent = tangent(c, start);
		c.endTangent = tangent(c, end);
	}

	/** @return the side's width a fraction t along, curving by its tangents (GameSides.State.sideWidthAt) */
	private static double curved(Change c, double t)
	{
		double length = c.segment.getFormulaLength();
		return Segment.trackSpline(c.startWidth, c.endWidth, c.startTangent / 100.0 * length, c.endTangent / 100.0 * length, t);
	}

	/**
	 * @return whether the side's edge curving by its tangents is nearer the barrier
	 *         than straight, by SPLINE_GAIN where each is furthest from it, and never
	 *         narrower than nothing
	 */
	private static boolean gains(Change c)
	{
		if (Double.isNaN(c.startTangent) || Double.isNaN(c.endTangent) || Double.isNaN(c.startWidth) || Double.isNaN(c.endWidth))
			return false;
		double straight = 0, curving = 0, span = c.alongTo - c.alongFrom;
		int found = 0;
		for (Sample sample : c.samples)
		{
			if (sample.hit == null)
				continue;
			double t = Math.max(0, Math.min(1, (sample.along - c.alongFrom) / span)), w = width(c, sample);
			straight = Math.max(straight, Math.abs(c.startWidth + (c.endWidth - c.startWidth) * t - w));
			curving = Math.max(curving, Math.abs(curved(c, t) - w));
			found++;
		}
		if (found < 3 || straight - curving < SPLINE_GAIN)
			return false;
		for (int k = 0; k <= 20; k++)
			if (curved(c, k / 20.0) < 0)
				return false;
		return true;
	}

	/** how far past the limit plan looks for barriers to tell about, m */
	public static final double	BEYOND	= 60;

	/** how close two sides' barriers' distances from the center line are for one barrier going on across segments too short to tell, m */
	private static final double	SAME_BARRIER	= 0.5;

	/**
	 * @return how far from the center line a change puts its barrier, at its segment's
	 *         end (or start), m: the track's half width, the border's width and the
	 *         side's together; NaN when the side's width there isn't known
	 */
	private static double offset(TrackContext trackContext, Change c, boolean atEnd)
	{
		double width = atEnd ? c.endWidth : c.startWidth;
		if (Double.isNaN(width))
			return Double.NaN;
		double[] halves = c.segment.getValidMainWidths(trackContext);
		GameSides.State state = GameSides.of(c.segment, c.right, trackContext);
		return halves[atEnd ? (c.right ? 3 : 2) : (c.right ? 1 : 0)] + (atEnd ? state.borderEndWidth : state.borderStartWidth) + width;
	}

	/**
	 * The sides with no barrier beside them: no barrier, and a side as wide as the
	 * Main Track's side. Where it meets a side that follows a barrier the side's
	 * width steps, so no barrier is built across the gap.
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
			double stretch = 0;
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
			for (int k = (before + 1) % n; k != after; k = (k + 1) % n)
				stretch += SegmentSplitter.drivenLength(trackContext, segments.get(k));
			Change first = byIndex[before], last = byIndex[after];
			// segments too short to tell (shorter than the samples' spacing) between two
			// sides that follow a barrier: the barriers overlap there (closeGaps), and they
			// follow the one after, as it starts; where the sides either side have their
			// barrier about as far from the center line (one barrier going on), it's kept
			// there, as the track or the border can change width (where a run-off starts,
			// all at once); where they don't (one barrier ending, another starting: a guard
			// rail meeting the pit wall, say) the side steps to the one after's, as before
			if (stretch < CLOSE_GAP && before != s && first != null && last != null)
			{
				change.style = last.style;
				change.surface = last.surface;
				change.height = last.height;
				change.barrierWidth = last.barrierWidth;
				change.startWidth = change.endWidth = last.startWidth;
				double from = offset(trackContext, first, true), to = offset(trackContext, last, false);
				if (!Double.isNaN(from) && !Double.isNaN(to) && Math.abs(from - to) <= SAME_BARRIER)
				{
					double at = 0;
					for (int k = (before + 1) % n; k != s; k = (k + 1) % n)
						at += SegmentSplitter.drivenLength(trackContext, segments.get(k));
					double f0 = stretch > 0 ? at / stretch : 0, f1 = stretch > 0 ? (at + SegmentSplitter.drivenLength(trackContext, segment)) / stretch : 1;
					double[] halves = segment.getValidMainWidths(trackContext);
					change.startWidth = Math.max(0, from + (to - from) * f0 - halves[right ? 1 : 0] - state.borderStartWidth);
					change.endWidth = Math.max(0, from + (to - from) * Math.min(1, f1) - halves[right ? 3 : 2] - state.borderEndWidth);
				}
				change.kinds.putAll(last.kinds);
				change.found = 1;
				plan.changes.add(change);
				continue;
			}
			change.style = none;
			change.gap = true;
			// the Main Track's side width (not a width a barrier gave it before), no
			// wider than past the center of a curve it's the inside of: it steps where the
			// barriers beside it are
			SegmentSide main = right ? trackContext.getTrackData().getMainTrack().getRight() : trackContext.getTrackData().getMainTrack().getLeft();
			double width = main.getSideStartWidth() > 0 ? main.getSideStartWidth() : GAP_WIDTH;
			for (Sample sample : all.get(s))
			{
				plan.gapLength[hand] += sample.weight;
				change.gapWeight += sample.weight;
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
			// another part of the track straight out, within reach, all along it: out to
			// it (the zipper ends it where it meets that part's side), so there's no
			// ground left between the track and the barrier beyond
			List<Sample> samples = all.get(s);
			// another part's barrier straight out along most of it: out to that barrier's
			// face, following it, with no barrier of its own
			double foreignWeight = 0, weight = 0;
			Sample from = null, to = null;
			for (Sample sample : samples)
			{
				weight += sample.weight;
				if (sample.foreignLine == null)
					continue;
				foreignWeight += sample.weight;
				if (from == null)
					from = sample;
				to = sample;
			}
			// a short hole in a barrier, between two sides that follow their own: an
			// invisible barrier across it, from the one's width to the other's, rather
			// than out to another part's barrier far beyond (OpenStreetMap's barrier has
			// a hole wider than bridges closes, and that part's side is out to the same
			// barrier: the two would overlap, and trackgen can't build the terrain)
			if (from != null && foreignWeight >= MATCHED * weight && first != null && last != null && before != s && after != s
				&& stretch <= FILL_HOLE)
			{
				double out = Math.max(from.foreignDistance - face(from.foreignLine), to.foreignDistance - face(to.foreignLine));
				if (out > Math.max(first.endWidth, last.startWidth) + FILL_WIDER)
				{
					double at = 0;
					for (int k = (before + 1) % n; k != s; k = (k + 1) % n)
						at += SegmentSplitter.drivenLength(trackContext, segments.get(k));
					change.filled = true;
					change.fillBefore = first;
					change.fillAfter = last;
					change.fillFrom = stretch > 0 ? at / stretch : 0;
					change.fillTo = stretch > 0 ? (at + SegmentSplitter.drivenLength(trackContext, segment)) / stretch : 1;
					fill(change);
					for (Sample sample : samples)
						plan.filledLength[hand] += sample.weight;
					plan.gapLength[hand] -= weight;
					plan.filled[hand]++;
					plan.changes.add(change);
					continue;
				}
			}
			if (from != null && foreignWeight >= MATCHED * weight)
			{
				change.gap = false;
				change.foreign = true;
				change.found = 1;
				change.samples = samples;
				// its own start and end lines' samples, as every side's (joinRuns joins
				// sides there), and how far out that barrier is on them
				Sample startLine = samples.get(0), endLine = samples.get(samples.size() - 1);
				change.startSample = startLine;
				change.endSample = endLine;
				change.startLine = from.foreignLine;
				change.endLine = to.foreignLine;
				change.startWidth = Math.max(0, foreignAt(startLine, from) - face(from.foreignLine));
				change.endWidth = Math.max(0, foreignAt(endLine, to) - face(to.foreignLine));
				plan.changes.add(change);
				continue;
			}
			// (only where the zippers end it: CSR, experimental; with one width all round
			// it would overlap that part's side, where trackgen can't build the terrain)
			boolean reaches = !samples.isEmpty() && trackContext.getVariableBorderWidth();
			for (Sample sample : samples)
				reaches &= !Double.isNaN(sample.ahead);
			if (reaches)
			{
				change.startWidth = Math.max(change.startWidth, samples.get(0).ahead);
				change.endWidth = Math.max(change.endWidth, samples.get(samples.size() - 1).ahead);
				change.reaches = true;
			}
			plan.gaps[hand]++;
			plan.changes.add(change);
		}
		closeShortGaps(plan, trackContext, right);
	}

	/**
	 * A run of sides with no barrier, no longer than FILL_HOLE, between two that have
	 * one (their own, or another part's they go out to: those are decided as the gaps
	 * are, after the run's first is): its width from the one before's outer edge to the
	 * one after's, along it. Shorter than CLOSE_GAP it is closed as a shorter one is
	 * (see gaps), with the barrier the one after has; longer, it is an opening in the
	 * barriers and keeps none. Left as it is it would be a notch in the side as deep as
	 * they are wide, and given the heights of the sides either side (sideHeights) a
	 * steep ramp.
	 */
	private static void closeShortGaps(Plan plan, TrackContext trackContext, boolean right)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int n = segments.size(), hand = right ? 1 : 0;
		Change[] byIndex = new Change[n];
		for (Change c : plan.changes)
			if (c.right == right)
				byIndex[segments.indexOf(c.segment)] = c;
		// round the lap from a segment that isn't such a gap, so a run across the lap's
		// start is one run
		int origin = -1;
		for (int s = 0; s < n && origin < 0; s++)
			if (!openGap(byIndex[s]))
				origin = s;
		if (origin < 0)
			return;
		for (int i = 1; i <= n; i++)
		{
			int s = (origin + i) % n;
			if (!openGap(byIndex[s]))
				continue;
			// the run of gaps from here (count of them), and the sides either side
			int count = 1;
			double stretch = SegmentSplitter.drivenLength(trackContext, segments.get(s));
			while (openGap(byIndex[(s + count) % n]))
				stretch += SegmentSplitter.drivenLength(trackContext, segments.get((s + count++) % n));
			Change first = byIndex[(s - 1 + n) % n], last = byIndex[(s + count) % n];
			i += count - 1;
			if (stretch > FILL_HOLE || first == null || last == null || first.gap || last.gap)
				continue;
			double from = offset(trackContext, first, true), to = offset(trackContext, last, false);
			if (Double.isNaN(from) || Double.isNaN(to))
				continue;
			double at = 0;
			for (int j = 0; j < count; j++)
			{
				int k = (s + j) % n;
				Change g = byIndex[k];
				Segment segment = segments.get(k);
				GameSides.State state = GameSides.of(segment, right, trackContext);
				double[] halves = segment.getValidMainWidths(trackContext);
				double f0 = at / stretch, f1 = (at + SegmentSplitter.drivenLength(trackContext, segment)) / stretch;
				at += SegmentSplitter.drivenLength(trackContext, segment);
				// (shorter than CLOSE_GAP: the barrier after carried on across it; longer, an
				// opening in the barriers, kept open: no barrier, the side as wide as theirs)
				if (stretch < CLOSE_GAP)
				{
					g.style = last.style;
					g.surface = last.surface;
					g.height = last.height;
					g.barrierWidth = last.barrierWidth;
					g.kinds.putAll(last.kinds);
				}
				g.startWidth = Math.max(0, from + (to - from) * f0 - halves[right ? 1 : 0] - state.borderStartWidth);
				g.endWidth = Math.max(0, from + (to - from) * f1 - halves[right ? 3 : 2] - state.borderEndWidth);
				g.gap = false;
				g.found = 1;
				plan.gaps[hand]--;
				plan.gapLength[hand] -= g.gapWeight;
			}
		}
	}

	/** @return whether a side is a gap closeShortGaps may close: no barrier, not filled, not out to another part */
	private static boolean openGap(Change c)
	{
		return c != null && c.gap && !c.filled && !c.reaches;
	}

	/** a side's width where there's no barrier, when the Main Track's side has none, m */
	private static final double	GAP_WIDTH	= 4;

	/** the longest hole in a barrier, along the track, that's filled (see gaps), m */
	static final double			FILL_HOLE	= 30;

	/** how much further out than the sides either side of a hole another part's barrier has to be for the hole to be filled (as far as bridges reach), m */
	static final double			FILL_WIDER	= 8;

	/** Gives the filled side its widths, from the side before's end to the side after's start (see gaps) */
	private static void fill(Change c)
	{
		double a = c.fillBefore.endWidth, b = c.fillAfter.startWidth;
		c.startWidth = Math.max(0, a + (b - a) * c.fillFrom);
		c.endWidth = Math.max(0, a + (b - a) * c.fillTo);
	}

	/** the filled holes' widths again, once the sides either side have their widths at the ends (steps, joinRuns) */
	private static void fillHoles(Plan plan)
	{
		for (Change c : plan.changes)
			if (c.filled)
				fill(c);
	}

	/** @return the "no barrier" style the game has for a segment, or null when it has none (TORCS builds any but a fence as a wall) */
	public static String noBarrierStyle(TrackContext trackContext)
	{
		return trackContext.getGameType().otherBarrierStylesAreWalls() ? null : "no barrier";
	}

	/**
	 * @return the style for a side that has no barrier beside it, where the barriers
	 *         the editor finds or fits leave one out (the barrier import's gaps, a side
	 *         the import fits short of a curve's center): CSR's invisible barrier
	 *         (experimental: with the preference on), which the cars still hit and
	 *         trackgen's terrain still meets, else the game's no barrier
	 *         (noBarrierStyle; null when it has none). Only a zipper's sides that meet
	 *         another side out on the seam get no barrier where there is an invisible
	 *         one: trackgen leaves a side with no barrier out of the terrain's edge.
	 */
	public static String gapStyle(TrackContext trackContext)
	{
		return trackContext.getVariableBorderWidth() ? GameSides.INVISIBLE : noBarrierStyle(trackContext);
	}

	/**
	 * @return how far along the track each segment starts, and (last) the lap's
	 *         length, m along the road's middle, as Plan.alongStart has them
	 */
	public static double[] segmentStarts(SegmentVector segments)
	{
		double[] alongStart = new double[segments.size() + 1];
		roadEdges(segments, alongStart);
		return alongStart;
	}

	/**
	 * @param alongStart filled with how far along the track each segment starts, and
	 *        (last) the lap's length, m along the road's middle
	 * @return the road's edges, each step's left and right: x0, y0, x1, y1, how
	 *         far along the track the step's middle is, which hand it is (0
	 *         left, 1 right), and its middle's height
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
				double lg = Segment.stepLength(p, o), middle = along + lg / 2;
				edges.add(new double[] { p[o + Segment.TRACK_START_LEFT].x, p[o + Segment.TRACK_START_LEFT].y, p[o + Segment.TRACK_END_LEFT].x,
					p[o + Segment.TRACK_END_LEFT].y, middle, 0, (p[o + Segment.TRACK_START_LEFT].z + p[o + Segment.TRACK_END_LEFT].z) / 2 });
				edges.add(new double[] { p[o + Segment.TRACK_START_RIGHT].x, p[o + Segment.TRACK_START_RIGHT].y, p[o + Segment.TRACK_END_RIGHT].x,
					p[o + Segment.TRACK_END_RIGHT].y, middle, 1, (p[o + Segment.TRACK_START_RIGHT].z + p[o + Segment.TRACK_END_RIGHT].z) / 2 });
				along += lg;
			}
		}
		alongStart[segments.size()] = along;
		return edges.toArray(new double[0][]);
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
	 * @return whether the other part of the track nearest the barrier the sample found
	 *         (one not this part, see ours) is at the sample's level (level)
	 */
	private static boolean nearestLevel(Sample sample, double[][] road, double lap)
	{
		double[] h = sample.hit;
		double reach = OWN_REACH + 2 * sample.distance, far = Double.MAX_VALUE;
		double[] nearest = null;
		for (double[] e : road)
		{
			double apart = Math.abs(e[4] - sample.along);
			if (lap > 0)
				apart = Math.min(apart, lap - apart);
			if (apart <= reach)
				continue;
			double ex = e[2] - e[0], ey = e[3] - e[1], lg = ex * ex + ey * ey;
			double t = lg > 0 ? Math.max(0, Math.min(1, ((h[0] - e[0]) * ex + (h[1] - e[1]) * ey) / lg)) : 0;
			double d = Math.hypot(e[0] + ex * t - h[0], e[1] + ey * t - h[1]);
			if (d < far)
			{
				far = d;
				nearest = e;
			}
		}
		return nearest == null || level(sample, nearest);
	}

	/** @return how far in front of a barrier's middle its face is, m: half its width, and a little more */
	private static double face(Line line)
	{
		return line == null || Double.isNaN(line.width) ? FACE_GAP : line.width / 2 + FACE_GAP;
	}

	/**
	 * @return how far short of the barrier line the side's edge stops, m: a side with
	 *         its own barrier, half that barrier's width (its middle on the line); one
	 *         out to another part's barrier (no barrier of its own, its barrier width
	 *         not set), that barrier's face (face)
	 */
	private static double toFace(Change c, Line line)
	{
		return c.foreign || Double.isNaN(c.barrierWidth) ? face(line) : c.barrierWidth / 2;
	}

	/** how far short of a barrier's face a side with no barrier of its own stops, m */
	private static final double	FACE_GAP	= 0.05;

	/** a track's width, at most, for how far round a bend another part of it can be, m */
	static final double			BEND_WIDTH	= 20;

	/** @return how far along the track the road straight out from the sample is (see roadAhead); NaN for none */
	private static double roadAheadAlong(Sample sample, double[][] road)
	{
		double ox = sample.at[0], oy = sample.at[1], nx = sample.normal[0], ny = sample.normal[1];
		double best = Double.MAX_VALUE, along = Double.NaN;
		for (double[] e : road)
		{
			double ex = e[2] - e[0], ey = e[3] - e[1];
			double den = nx * ey - ny * ex;
			if (Math.abs(den) < 1e-12)
				continue;
			double wx = e[0] - ox, wy = e[1] - oy;
			double t = (wx * ey - wy * ex) / den, u = (wx * ny - wy * nx) / den;
			if (u >= 0 && u <= 1 && t > 0.05 && t < best && level(sample, e))
			{
				best = t;
				along = e[4];
			}
		}
		return along;
	}

	/**
	 * @return how far out from the sample the road is, where the look out reaches
	 *         another part of the track at its level (level: one above or below, over or
	 *         under it, isn't its edge)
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
			if (u >= 0 && u <= 1 && t > 0.05 && t < best && level(sample, e))
				best = t;
		}
		return best;
	}

	/** @return which segments' sides are the pit lane's, from its entry to its exit: [hand][segment] */
	static boolean[][] pitSide(TrackContext trackContext, Plan plan)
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
	 *         its start to its end, each with the way out from the track there: at a
	 *         step's ends the way its side's end goes across (the line across the
	 *         track there), between them turning from the one to the other. Out from
	 *         the middle of a curve's step, the way its ends go would be turned half
	 *         its arc, and a barrier found far out that way is far from where the
	 *         side's corner ends up.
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
			double middle = Segment.stepLength(p, step * stride);
			if (lg < 1e-9)
			{
				along += middle;
				continue;
			}
			// out from the track: to the left on the left, to the right on the right
			double[] normal = hand == 0 ? new double[] { -dy / lg, dx / lg } : new double[] { dy / lg, -dx / lg };
			double[] from = segment.stepLine(hand == 1, step), to = segment.stepLine(hand == 1, step + 1);
			int n = (int) Math.max(1, Math.ceil(lg / SAMPLE));
			boolean last = step == segment.nbSteps - 1;
			for (int k = 0; k < n + (last ? 1 : 0); k++)
			{
				Sample sample = new Sample();
				sample.at = new double[] { a[0] + dx * k / n, a[1] + dy * k / n };
				// (the road's edge's height there: the border's and side's points have none)
				Point3D za = p[step * stride + (hand == 0 ? Segment.TRACK_START_LEFT : Segment.TRACK_START_RIGHT)],
					zb = p[step * stride + (hand == 0 ? Segment.TRACK_END_LEFT : Segment.TRACK_END_RIGHT)];
				sample.z = za.z + (zb.z - za.z) * k / n;
				double[] ea = xy(p[step * stride + EDGE_START[hand]]), eb = xy(p[step * stride + EDGE_END[hand]]);
				double edgeX = ea[0] + (eb[0] - ea[0]) * k / n, edgeY = ea[1] + (eb[1] - ea[1]) * k / n;
				sample.back = Math.hypot(sample.at[0] - edgeX, sample.at[1] - edgeY) + NEAREST;
				sample.normal = normal;
				if (from != null && to != null)
				{
					double t = (double) k / n, nx = from[2] + (to[2] - from[2]) * t, ny = from[3] + (to[3] - from[3]) * t, nl = Math.hypot(nx, ny);
					// out along the line across the track, as the game builds the side's
					// corners, even where the edge slants (the road widening fast in a
					// short segment): out square to that edge the barrier is further, and
					// the corner, put that far out along the line across, goes past it.
					// Only not where it points in, the line across turned round
					if (nl > 1e-9 && (nx * normal[0] + ny * normal[1]) / nl > 0)
						sample.normal = new double[] { nx / nl, ny / nl };
				}
				sample.weight = last && k == n ? 0 : lg / n;
				sample.along = along + middle * k / n;
				samples.add(sample);
			}
			along += middle;
		}
		return samples;
	}

	/**
	 * @return how far out the side's end is: its end sample's barrier when it found
	 *         the one the side follows; else where the line across its end meets that
	 *         barrier, or its end piece carried on (meetOrExtend), or a bridge from it;
	 *         else where the side found it last
	 */
	private static double endDistance(Sample end, Sample found, List<Line> lines)
	{
		if (end.hit != null && end.line == found.line && carriesOn(found.line, found.hit, end.hit))
			return end.distance;
		if (end.hit != null && end.line != found.line)
			return found.distance;
		double reach = 3 * Math.hypot(end.at[0] - found.at[0], end.at[1] - found.at[1]) + END_REACH;
		double w = meetOrExtend(end, found.line, found.hit, reach);
		if (Double.isNaN(w))
			for (Line line : lines)
				if (line.bridgeFrom == found.line || line.bridgeTo == found.line)
				{
					double v = meetOrExtend(end, line, found.hit, reach);
					if (!Double.isNaN(v) && (Double.isNaN(w) || v < w))
						w = v;
				}
		return Double.isNaN(w) ? found.distance : w;
	}

	/**
	 * @param sample a sample on a side's start or end line
	 * @param found the sample nearest it that found another part's barrier
	 * @return how far out that barrier is on the sample's line: where the sample
	 *         found it, else where the line meets it (meetOrExtend); else where it was
	 *         found
	 */
	private static double foreignAt(Sample sample, Sample found)
	{
		Line line = found.foreignLine;
		if (sample.foreignLine == line)
			return sample.foreignDistance;
		if (sample.line == line && sample.hit != null)
			return sample.distance;
		double w = meetOrExtend(sample, line, null, 0);
		return Double.isNaN(w) ? found.foreignDistance : w;
	}

	/** how far along the track a barrier's end piece is carried on past its end to meet a line across, at most, m */
	private static final double	EXTEND	= 2 * SAMPLE;

	/**
	 * The one calculation of how far out a barrier is on a line across the track (a
	 * segment's end, a step, an access gap): where the line meets it, near the place
	 * given; else its end piece carried on straight past its end, when that end is
	 * within EXTEND of the line along the track. Never another part of it far away.
	 *
	 * @param near a place on the barrier the side found, or null for any
	 * @param reach how far from near the place on the barrier can be, m
	 * @return how far out the sample's line meets it (0 where that's on the border,
	 *         see Sample.back), NaN for nowhere
	 */
	private static double meetOrExtend(Sample sample, Line line, double[] near, double reach)
	{
		if (sample == null || line == null || line.points.length < 2)
			return Double.NaN;
		double ox = sample.at[0], oy = sample.at[1], nx = sample.normal[0], ny = sample.normal[1];
		double[][] q = line.points;
		int n = q.length;
		double best = Double.POSITIVE_INFINITY;
		for (int i = 0; i + 1 < n; i++)
		{
			double ex = q[i + 1][0] - q[i][0], ey = q[i + 1][1] - q[i][1];
			double den = nx * ey - ny * ex;
			if (Math.abs(den) < 1e-12)
				continue;
			double wx = q[i][0] - ox, wy = q[i][1] - oy;
			double s = (wx * ey - wy * ex) / den, u = (wx * ny - wy * nx) / den;
			if (s > -sample.back && u >= 0 && u <= 1 && s < best
				&& (near == null || Math.hypot(ox + nx * s - near[0], oy + ny * s - near[1]) <= reach
					&& carriesOn(line, near, new double[] { ox + nx * s, oy + ny * s })))
				best = s;
		}
		if (best < Double.POSITIVE_INFINITY)
			return Math.max(0, best);
		// its end piece carried on: the end nearer the line, when it's within EXTEND of it
		double nearest = EXTEND, out = Double.NaN;
		for (int e = 0; e < 2; e++)
		{
			double[] a = e == 0 ? q[0] : q[n - 1], b = e == 0 ? q[1] : q[n - 2];
			double off = Math.abs((a[0] - ox) * ny - (a[1] - oy) * nx);
			if (off > nearest || near != null && (Math.hypot(a[0] - near[0], a[1] - near[1]) > reach || !carriesOn(line, near, a)))
				continue;
			double ex = a[0] - b[0], ey = a[1] - b[1];
			double den = nx * ey - ny * ex;
			if (Math.abs(den) < 1e-12)
				continue;
			double wx = b[0] - ox, wy = b[1] - oy;
			double s = (wx * ey - wy * ex) / den;
			if (s > -sample.back - 0.05)
			{
				nearest = off;
				out = Math.max(0, s);
			}
		}
		return out;
	}

	/**
	 * @return whether two places on a barrier are on one run of it: the barrier between
	 *         them no longer than twice the way straight between them, and END_REACH.
	 *         Not where it goes off and folds back on itself (a guard rail mapped out
	 *         and back as one way, its two rows side by side), however close they are;
	 *         one met nearly edge on is (its places far apart, the barrier straight
	 *         between them). A place off the line (a bridge's) is on it
	 */
	private static boolean carriesOn(Line line, double[] a, double[] b)
	{
		if (a == null || b == null || offLine(line, a) > 0.01 || offLine(line, b) > 0.01)
			return true;
		return Math.abs(alongLine(line, a) - alongLine(line, b)) <= 2 * Math.hypot(a[0] - b[0], a[1] - b[1]) + END_REACH;
	}

	/** @return how far a place is from a line, m */
	private static double offLine(Line line, double[] p)
	{
		double[][] q = line.points;
		double best = Double.POSITIVE_INFINITY;
		for (int i = 0; i + 1 < q.length; i++)
		{
			double ex = q[i + 1][0] - q[i][0], ey = q[i + 1][1] - q[i][1], l2 = ex * ex + ey * ey;
			double u = l2 > 0 ? Math.max(0, Math.min(1, ((p[0] - q[i][0]) * ex + (p[1] - q[i][1]) * ey) / l2)) : 0;
			best = Math.min(best, Math.hypot(q[i][0] + u * ex - p[0], q[i][1] + u * ey - p[1]));
		}
		return best;
	}

	/** @return how far along a line a place on it is, m: from its nearest piece */
	private static double alongLine(Line line, double[] p)
	{
		double[][] q = line.points;
		double best = Double.POSITIVE_INFINITY, at = 0, length = 0;
		for (int i = 0; i + 1 < q.length; i++)
		{
			double ex = q[i + 1][0] - q[i][0], ey = q[i + 1][1] - q[i][1], l2 = ex * ex + ey * ey;
			double u = l2 > 0 ? Math.max(0, Math.min(1, ((p[0] - q[i][0]) * ex + (p[1] - q[i][1]) * ey) / l2)) : 0;
			double d = Math.hypot(q[i][0] + u * ex - p[0], q[i][1] + u * ey - p[1]);
			if (d < best)
			{
				best = d;
				at = length + u * Math.sqrt(l2);
			}
			length += Math.sqrt(l2);
		}
		return at;
	}

	/** how much further than three times the way from the end to the find a side's end may cross its barrier, m (see endDistance) */
	private static final double	END_REACH	= 5;

	/**
	 * @return whether the two finds are on two barriers with a gap bridged between
	 *         them (see bridges), both BRIDGE_FROM or further out, and more than the
	 *         widest bridge apart in how far out they are: one barrier in pieces,
	 *         looked at nearly along it (a step that far could only be along it, as
	 *         the gap is narrower; pieces side by side, one further out, step)
	 */
	private static boolean bridged(Sample a, Sample b, List<Line> lines)
	{
		Line p = followed(a), q = followed(b);
		if (p == null || q == null || p == q || a.distance < BRIDGE_FROM || b.distance < BRIDGE_FROM
			|| Math.abs(a.distance - b.distance) <= WIDE_BRIDGE)
			return false;
		for (Line bridge : lines)
			if (bridge.bridgeFrom == p && bridge.bridgeTo == q || bridge.bridgeFrom == q && bridge.bridgeTo == p)
				return true;
		return false;
	}

	/** the widest gap between two barriers' ends that's bridged with the barrier itself (see bridges), m */
	private static final double	BRIDGE		= 8;

	/**
	 * the widest gap between two barriers' ends that's bridged with an invisible
	 * barrier (see bridges), m: wider than BRIDGE, or ends that don't go on towards
	 * each other
	 */
	static final double			WIDE_BRIDGE	= 15;

	/** the kind (see Line.kind) of an invisible bridge across a gap between two barriers' ends */
	public static final String	INVISIBLE_KIND	= "invisible, across a gap";
	/**
	 * @return the barriers, and a line across each gap of up to BRIDGE between two
	 *         barriers' ends however they go (see endGaps), as the first's: what
	 *         the zipper may grow sides out to, never through a gap to a barrier
	 *         behind it
	 */
	public static List<Line> withEndGaps(List<Line> lines)
	{
		List<Line> all = new ArrayList<Line>(lines);
		for (double[][] gap : endGaps(lines))
		{
			Line of = null;
			for (Line line : lines)
				if (line.points.length > 1 && (line.points[0] == gap[0] || line.points[line.points.length - 1] == gap[0]))
					of = line;
			if (of != null)
				all.add(new Line(of.style, GAP_KIND, of.height, of.width, new double[][] { gap[0], gap[1] }));
		}
		return all;
	}

	/** the kind of a line across a gap between two barriers' ends (withEndGaps): an opening, no barrier there */
	public static final String	GAP_KIND	= "gap between barriers";

	/** @return each gap of up to BRIDGE between two barriers' ends, however they go: its two ends */
	private static List<double[][]> endGaps(List<Line> lines)
	{
		List<double[][]> gaps = new ArrayList<double[][]>();
		for (int i = 0; i < lines.size(); i++)
		{
			double[][] p = lines.get(i).points;
			if (p.length < 2)
				continue;
			for (int j = i + 1; j < lines.size(); j++)
			{
				double[][] q = lines.get(j).points;
				if (q.length < 2)
					continue;
				for (double[] a : new double[][] { p[0], p[p.length - 1] })
					for (double[] b : new double[][] { q[0], q[q.length - 1] })
					{
						double gap = Math.hypot(b[0] - a[0], b[1] - a[1]);
						if (gap > 1e-6 && gap <= BRIDGE)
							gaps.add(new double[][] { a, b });
					}
			}
		}
		return gaps;
	}

	/**
	 * @return how far out the sample's way crosses a gap between two barriers' ends
	 *         (see endGaps), however near the track: the ground behind it is behind
	 *         the barriers; infinite for none
	 */
	private static double gapAcross(Sample sample, List<double[][]> gaps)
	{
		double best = Double.POSITIVE_INFINITY;
		double ox = sample.at[0], oy = sample.at[1], nx = sample.normal[0], ny = sample.normal[1];
		for (double[][] gap : gaps)
		{
			double[] a = gap[0], b = gap[1];
			double ex = b[0] - a[0], ey = b[1] - a[1], den = nx * ey - ny * ex;
			if (Math.abs(den) < 1e-12)
				continue;
			double wx = a[0] - ox, wy = a[1] - oy;
			double t = (wx * ey - wy * ex) / den, u = (wx * ny - wy * nx) / den;
			if (u >= 0 && u <= 1 && t > NEAREST && t < best)
				best = t;
		}
		return best;
	}

	/** how near the way a barrier goes on out of its end has to be to across the gap, a cosine */
	private static final double	END_TO_END	= 0.7;
	/** the nearest to the track a bridge counts, m: nearer, a gap is an opening onto the track */
	static final double			BRIDGE_FROM	= 20;

	/**
	 * @param road the road's edges (see roadEdges), for the invisible bridges; null
	 *        for none (a game with no invisible barrier)
	 * @return the barriers, with a bridge across each gap between two barriers' ends:
	 *         up to BRIDGE, where one goes on towards the other, the barrier itself
	 *         (one barrier in pieces); else, up to WIDE_BRIDGE, an invisible barrier,
	 *         as long as it doesn't cross the road or another barrier (a gap a side
	 *         would otherwise reach through, to another part of the track's barrier).
	 *         Seen from BRIDGE_FROM or further, a bridge is the barrier at its nearer
	 *         end; an invisible one is seen from any distance (it closes the gap the
	 *         side would reach through, near the track or not).
	 */
	private static List<Line> bridges(List<Line> lines, double[][] road, List<double[][]> removed)
	{
		List<Line> all = new ArrayList<Line>(lines);
		for (int i = 0; i < lines.size(); i++)
		{
			double[][] p = lines.get(i).points;
			if (p.length < 2)
				continue;
			for (int j = i + 1; j < lines.size(); j++)
			{
				double[][] q = lines.get(j).points;
				if (q.length < 2)
					continue;
				for (int ea = 0; ea < 2; ea++)
					for (int eb = 0; eb < 2; eb++)
					{
						double[] a = ea == 0 ? p[0] : p[p.length - 1], b = eb == 0 ? q[0] : q[q.length - 1];
						double gx = b[0] - a[0], gy = b[1] - a[1], gap = Math.hypot(gx, gy);
						if (gap <= 1e-6 || gap > (road != null ? WIDE_BRIDGE : BRIDGE))
							continue;
						// the way each goes on out of its end
						double[] pa = ea == 0 ? p[1] : p[p.length - 2], qb = eb == 0 ? q[1] : q[q.length - 2];
						double la = Math.hypot(a[0] - pa[0], a[1] - pa[1]), lb = Math.hypot(b[0] - qb[0], b[1] - qb[1]);
						boolean onA = la > 1e-9 && ((a[0] - pa[0]) * gx + (a[1] - pa[1]) * gy) / (la * gap) > END_TO_END;
						boolean onB = lb > 1e-9 && -((b[0] - qb[0]) * gx + (b[1] - qb[1]) * gy) / (lb * gap) > END_TO_END;
						// a gap an invisible barrier was drawn across: that one (bridged with
						// the barrier, it'd be built a wall there over the invisible one drawn)
						if (drawnAcross(a, b, lines))
							continue;
						if (gap <= BRIDGE && (onA || onB))
							all.add(new Line(lines.get(i), a, lines.get(j), b, false));
						else if (road != null && !crosses(a, b, road, lines) && !removed(a, b, removed))
							all.add(new Line(lines.get(i), a, lines.get(j), b, true));
					}
			}
		}
		return all;
	}

	/** @return whether a line is an invisible barrier drawn (yours: INVISIBLE_KIND, not a bridge across a gap) */
	private static boolean drawn(Line line)
	{
		return line.bridgeFrom == null && INVISIBLE_KIND.equals(line.kind);
	}

	/**
	 * @return whether an invisible barrier drawn (yours: INVISIBLE_KIND, not a
	 *         bridge) goes from a to b, its two ends each within REMOVED_NEAR of one
	 *         of them, either way round
	 */
	private static boolean drawnAcross(double[] a, double[] b, List<Line> lines)
	{
		for (Line line : lines)
		{
			if (!drawn(line) || line.points.length < 2)
				continue;
			double[] s = line.points[0], e = line.points[line.points.length - 1];
			if (Math.hypot(s[0] - a[0], s[1] - a[1]) < REMOVED_NEAR && Math.hypot(e[0] - b[0], e[1] - b[1]) < REMOVED_NEAR
				|| Math.hypot(s[0] - b[0], s[1] - b[1]) < REMOVED_NEAR && Math.hypot(e[0] - a[0], e[1] - a[1]) < REMOVED_NEAR)
				return true;
		}
		return false;
	}

	/** how near an invisible barrier's ends have to be to a removed one's to be it, m */
	private static final double	REMOVED_NEAR	= 1;

	/** @return whether a-b is one of the invisible barriers across gaps removed (either way round) */
	private static boolean removed(double[] a, double[] b, List<double[][]> removed)
	{
		if (removed != null)
			for (double[][] r : removed)
				if (Math.hypot(r[0][0] - a[0], r[0][1] - a[1]) < REMOVED_NEAR && Math.hypot(r[1][0] - b[0], r[1][1] - b[1]) < REMOVED_NEAR
					|| Math.hypot(r[0][0] - b[0], r[0][1] - b[1]) < REMOVED_NEAR && Math.hypot(r[1][0] - a[0], r[1][1] - a[1]) < REMOVED_NEAR)
					return true;
		return false;
	}

	/** @return whether the line a-b crosses the road's edge or a barrier (touching one at its ends doesn't count) */
	private static boolean crosses(double[] a, double[] b, double[][] road, List<Line> lines)
	{
		for (double[] edge : road)
			if (properlyCross(a, b, new double[] { edge[0], edge[1] }, new double[] { edge[2], edge[3] }))
				return true;
		for (Line line : lines)
			for (int i = 0; i + 1 < line.points.length; i++)
				if (properlyCross(a, b, line.points[i], line.points[i + 1]))
					return true;
		return false;
	}

	/** @return whether p-q and r-s cross, inside both (not at or near an end of either: 1 cm) */
	private static boolean properlyCross(double[] p, double[] q, double[] r, double[] s)
	{
		double dx = q[0] - p[0], dy = q[1] - p[1], ex = s[0] - r[0], ey = s[1] - r[1];
		double den = dx * ey - dy * ex;
		if (Math.abs(den) < 1e-12)
			return false;
		double t = ((r[0] - p[0]) * ey - (r[1] - p[1]) * ex) / den, u = ((r[0] - p[0]) * dy - (r[1] - p[1]) * dx) / den;
		double lp = Math.hypot(dx, dy), lr = Math.hypot(ex, ey);
		double et = lp > 0 ? 0.01 / lp : 1, eu = lr > 0 ? 0.01 / lr : 1;
		return t > et && t < 1 - et && u > eu && u < 1 - eu;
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
				// on the border or the road's edge (see Sample.back): as at its edge
				if (u < 0 || u > 1 || t < -sample.back || t > best || line.bridgeFrom != null && !line.invisible && t < BRIDGE_FROM)
					continue;
				best = t;
				// (the border's width is back less NEAREST)
				sample.onEdge = t + sample.back - NEAREST <= NEAREST;
				sample.hit = new double[] { ox + nx * Math.max(0, t), oy + ny * Math.max(0, t) };
				sample.distance = Math.max(0, t);
				sample.line = line.bridgeFrom == null || line.invisible ? line : u < 0.5 ? line.bridgeFrom : line.bridgeTo;
			}
		}
		return sample.hit != null;
	}

	/**
	 * @return whether the samples i to j, which find one barrier for less than
	 *         MIN_RUN along the track, find it for MIN_RUN or more along it, and
	 *         the finds either side aren't both nearer: the outside of a tight
	 *         corner, looking out nearly along a long barrier, not one further out
	 *         seen through a gap between two nearer ones
	 */
	private static boolean seenAlong(List<Sample> lap, int i, int j)
	{
		int n = lap.size();
		Sample a = lap.get(i), b = lap.get(j);
		if (a.hit == null || b.hit == null || Math.hypot(b.hit[0] - a.hit[0], b.hit[1] - a.hit[1]) < MIN_RUN)
			return false;
		Sample before = lap.get((i + n - 1) % n), after = lap.get((j + 1) % n);
		boolean nearerBefore = before.hit != null && before.distance < a.distance - JUMP;
		boolean nearerAfter = after.hit != null && after.distance < b.distance - JUMP;
		return !(nearerBefore && nearerAfter);
	}

	/**
	 * a barrier's end this near a segment's start, m, is a step in its side there: as
	 * near as the barrier import uses a segment end already there rather than
	 * splitting (OsmFeaturesDialog's KEEP_END), or a barrier ending that near one would
	 * get no step, its side running out across the opening to the next barrier
	 */
	public static final double	STEP_NEAR	= 2.5;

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
	private static void barrierEnds(List<Sample> lap, List<Double> ends, List<AccessGap> accessGaps, int hand, double[] starts, List<Line> lines)
	{
		int n = lap.size();
		// a barrier seen for less than MIN_RUN (one further out, through a gap between
		// two nearer ones) is none: the gap has both its ends. Not an invisible barrier
		// drawn: a short one is drawn across a short gap on purpose
		for (int i = 0; i < n;)
		{
			Line line = followed(lap.get(i));
			int j = i;
			while (j + 1 < n && followed(lap.get(j + 1)) == line)
				j++;
			if (line != null && !drawn(line) && lap.get(j).along - lap.get(i).along < MIN_RUN && (i > 0 || j < n - 1) && !seenAlong(lap, i, j))
				for (int k = i; k <= j; k++)
				{
					lap.get(k).hit = null;
					lap.get(k).line = null;
				}
			i = j + 1;
		}
		closeGaps(lap);
		// an access gap closeGaps leaves (where the side sees neither barrier, between
		// the two): the side follows the
		// next barrier across it, as closeGaps does, when the one before ends and the
		// next starts less than GAP_LINE apart
		Map<Integer, AccessGap> bridged = new HashMap<Integer, AccessGap>();
		for (int i = 1; i < n; i++)
		{
			Line a = followed(lap.get(i - 1));
			if (a == null || followed(lap.get(i)) != null)
				continue;
			int j = i;
			while (j < n && followed(lap.get(j)) == null && lap.get(j).along - lap.get(i).along <= CLOSE_GAP)
				j++;
			if (j >= n || followed(lap.get(j)) == null || followed(lap.get(j)) == a)
				continue;
			Line b = followed(lap.get(j));
			double[] pa = lineEnd(a, lap, i), pb = lineEnd(b, lap, j);
			if (!accessGap(pa, pb))
				continue;
			double ea = pa[0], eb = pb[0];
			double middle = gapLine(ea, eb, starts);
			bridged.put(i, new AccessGap(hand, middle, a, b, Math.abs(middle - ea), Math.abs(middle - eb)));
			Sample to = lap.get(j);
			for (int k = i; k < j; k++)
			{
				Sample s = lap.get(k);
				s.distance = to.distance;
				s.hit = new double[] { s.at[0] + s.normal[0] * s.distance, s.at[1] + s.normal[1] * s.distance };
				s.line = b;
			}
			i = j;
		}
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
			if (bridged.containsKey(i))
			{
				ends.add(bridged.get(i).along);
				accessGaps.add(bridged.get(i));
				continue;
			}
			if (followed(before) != null && followed(after) != null && Math.abs(before.distance - after.distance) < JOINED)
				continue;
			// nor one in pieces with a gap bridged between them, far out
			if (bridged(before, after, lines))
				continue;
			// an access gap: the one before ends and the next starts less than GAP_LINE
			// apart (closeGaps has the side follow the next across it): one line across
			// the track halfway, both barriers' ends moved onto it
			if (followed(before) != null && followed(after) != null)
			{
				double[] pa = lineEnd(followed(before), lap, i), pb = lineEnd(followed(after), lap, i);
				if (accessGap(pa, pb))
				{
					double a = pa[0], b = pb[0];
					double middle = gapLine(a, b, starts);
					ends.add(middle);
					accessGaps.add(new AccessGap(hand, middle, followed(before), followed(after), Math.abs(middle - a), Math.abs(middle - b)));
					continue;
				}
			}
			double end = endAlong(before, after);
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

	/**
	 * @return whether the one barrier's end and the next's start (lineEnd) are an
	 *         access gap: the next starts after the one ends, less than GAP_LINE
	 *         along the track, and they don't meet (a barrier in pieces end to end)
	 */
	private static boolean accessGap(double[] end, double[] start)
	{
		return end != null && start != null && start[0] - end[0] > GAP_MIN && start[0] - end[0] < GAP_LINE
			&& Math.hypot(start[1] - end[1], start[2] - end[2]) > GAP_MEET;
	}

	/** how much further along the track the next barrier must start than the one before ends to be an access gap, m (less: they overlap) */
	private static final double	GAP_MIN		= 0.05;

	/** how near the next barrier's start may be to the one before's end and be one barrier in pieces (no gap), m */
	private static final double	GAP_MEET	= 0.3;

	/** how far apart along the track one barrier's end and the next's start may be to be lined up as an access gap, m */
	public static final double	GAP_LINE	= 2;

	/**
	 * @return how far along the track the barrier's end near where the barrier the
	 *         side follows changes (sample i) is, along the track's direction there,
	 *         and the end; null for neither of its ends within GAP_LINE and
	 *         ENDS_NEAR
	 */
	private static double[] lineEnd(Line line, List<Sample> lap, int i)
	{
		// along the track from the sample where the barrier changes: its direction
		// there (between the lines across the track either side, at a segment's end)
		Sample at = lap.get(i), before = lap.get(i - 1);
		double tx = -at.normal[1] - before.normal[1], ty = at.normal[0] + before.normal[0];
		double lg = Math.hypot(tx, ty);
		if (lg < 1e-9)
			return null;
		tx /= lg;
		ty /= lg;
		// the way the samples go along the track
		Sample next = null;
		for (int k = i + 1; k < lap.size() && next == null; k++)
			if (Math.hypot(lap.get(k).at[0] - at.at[0], lap.get(k).at[1] - at.at[1]) > 1e-6)
				next = lap.get(k);
		if (next != null && (next.at[0] - at.at[0]) * tx + (next.at[1] - at.at[1]) * ty < 0)
		{
			tx = -tx;
			ty = -ty;
		}
		double[] best = null;
		double bestScore = Double.POSITIVE_INFINITY;
		for (double[] end : new double[][] { line.points[0], line.points[line.points.length - 1] })
		{
			double ahead = (end[0] - at.at[0]) * tx + (end[1] - at.at[1]) * ty;
			if (Math.abs(ahead) > GAP_LINE + ENDS_NEAR)
				continue;
			if (Math.abs(ahead) < bestScore)
			{
				bestScore = Math.abs(ahead);
				best = new double[] { at.along + ahead, end[0], end[1] };
			}
		}
		return best;
	}

	/** how far from where the barrier the side follows changes its end may be, past GAP_LINE, m */
	private static final double	ENDS_NEAR	= 1;

	/**
	 * @return where along the track the line across an access gap goes, m: halfway
	 *         between the one barrier's end and the next's start, or where a
	 *         segment already ends when that's no more than GAP_MOVE from both (no
	 *         short segment beside it)
	 */
	private static double gapLine(double a, double b, double[] starts)
	{
		double line = (a + b) / 2, best = Double.POSITIVE_INFINITY;
		for (double s : starts)
		{
			double moved = Math.max(Math.abs(s - a), Math.abs(s - b));
			if (moved <= GAP_MOVE && Math.abs(s - (a + b) / 2) < best)
			{
				best = Math.abs(s - (a + b) / 2);
				line = s;
			}
		}
		return line;
	}

	/** how far a barrier's end may move along its end piece to be on the line across an access gap, m */
	private static final double	GAP_MOVED	= 1.5;

	/** how far a barrier's end may move along the track to be on a segment end already there, at an access gap, m */
	private static final double	GAP_MOVE	= 1;

	/**
	 * @return how far the barrier's end nearer the sample's line across the track
	 *         moves to be on it, out where acrossEnd has it, m
	 */
	private static double moved(Sample sample, Line line, double across)
	{
		double x = sample.at[0] + sample.normal[0] * across, y = sample.at[1] + sample.normal[1] * across;
		double[][] q = line.points;
		return Math.min(Math.hypot(q[0][0] - x, q[0][1] - y), Math.hypot(q[q.length - 1][0] - x, q[q.length - 1][1] - y));
	}


	/** how many sample spacings before or after the change a barrier's end may be, for endAlong */
	private static final double	ENDS_REACH	= 2;

	/** @return the barrier the side follows out from the sample, or null for none */
	private static Line followed(Sample sample)
	{
		return sample.hit != null ? sample.line : null;
	}

	/** how far out two barriers may differ where the one the side follows changes and still be one in pieces, m */
	private static final double	JOINED	= 0.5;

	/** the most side, m, with nothing found between two finds on one barrier that followBetween fills along it */
	public static final double	FOLLOW_GAP	= 60;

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
			Sample h = hits.get(i), p = hits.get((i + n - 1) % n), q = hits.get((i + 1) % n);
			// finds along one barrier don't jump, however fast it goes away from the track
			boolean before = p.line != h.line && Math.abs(h.distance - p.distance) > JUMP;
			boolean after = q.line != h.line && Math.abs(h.distance - q.distance) > JUMP;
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
	private static void dropEndJumps(List<Sample> samples, List<Line> lines)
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
			if (edge != null && inner != null && edge.line != inner.line && Math.abs(edge.distance - inner.distance) > JUMP && !bridged(edge, inner, lines))
			{
				edge.hit = null;
				edge.line = null;
			}
		}
	}

	/**
	 * @return whether the side finds its barrier all along but within END_SNAP of one
	 *         of its ends: where the barrier starts or stops that near the segment's
	 *         end, the segment isn't split there (the import's KEEP_END), and the side
	 *         follows the barrier from its end, as though it started there. Split, the
	 *         piece's side would follow it; not split, a short side with the barrier
	 *         starting partway along it would otherwise find it along too little of it
	 *         (MATCHED) and be a gap, an invisible barrier with a hole in the real one.
	 */
	private static boolean missesAtAnEnd(List<Sample> samples)
	{
		double first = Double.NaN, last = Double.NaN;
		for (Sample s : samples)
			if (!Double.isNaN(s.along))
			{
				first = Double.isNaN(first) ? s.along : Math.min(first, s.along);
				last = Double.isNaN(last) ? s.along : Math.max(last, s.along);
			}
		if (Double.isNaN(first))
			return false;
		boolean atStart = false, atEnd = false;
		Line line = null;
		for (Sample s : samples)
		{
			if (s.hit != null)
			{
				// one barrier along it
				if (line != null && s.line != line)
					return false;
				line = s.line;
				continue;
			}
			if (s.along - first <= END_SNAP)
				atStart = true;
			else if (last - s.along <= END_SNAP)
				atEnd = true;
			else
				return false;
		}
		// misses at one end only (at both, the barrier is shorter than the side)
		return line != null && atStart != atEnd;
	}

	/** how near a segment's end a barrier can start or stop for the side to follow it from that end, m (the import's KEEP_END) */
	private static final double	END_SNAP	= 2.5;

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
	 * @return as firstHit, but one whose find is far along the barrier from the next
	 *         find in (further than END_REACH more than three times the way between
	 *         them) left out: its line slips past the end of the part of the barrier
	 *         the side follows, on to another part of it beyond (a drawn barrier round
	 *         an infield: the far side of it)
	 */
	private static Sample steadyHit(List<Sample> samples, boolean fromEnd)
	{
		Sample previous = null;
		for (int k = 0; k < samples.size(); k++)
		{
			Sample s = samples.get(fromEnd ? samples.size() - 1 - k : k);
			if (s.hit == null)
				continue;
			if (previous == null)
			{
				previous = s;
				continue;
			}
			double apart = Math.hypot(s.hit[0] - previous.hit[0], s.hit[1] - previous.hit[1]);
			double way = Math.hypot(s.at[0] - previous.at[0], s.at[1] - previous.at[1]);
			// (or one on the same barrier, but on a part of it that folds back on itself)
			if (s.line == previous.line && !carriesOn(s.line, s.hit, previous.hit))
				return s;
			return apart > 3 * way + END_REACH && Math.abs(s.distance - previous.distance) > END_REACH ? s : previous;
		}
		return previous;
	}

	private static void add(Map<String, Double> map, String key, double v)
	{
		Double old = map.get(key);
		map.put(key, old == null ? v : old + v);
	}

	/** @return the middle one of the values (sorts them) */
	private static double middle(List<Double> values)
	{
		java.util.Collections.sort(values);
		return values.get(values.size() / 2);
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
			// a curving side's slopes that aren't set are the one before's end slope,
			// which changes: kept as they are
			if (state.sideSpline && Double.isNaN(side.getSideStartTangent()))
				side.setSideStartTangent(state.sideStartTangent);
			if (state.sideSpline && Double.isNaN(side.getSideEndTangent()))
				side.setSideEndTangent(state.sideEndTangent);
			step.after(segment, right);
		}
		if (!plan.typesOnly)
			alignOuterCorners(trackContext, plan, segments);
		for (Change c : plan.changes)
		{
			SegmentSide side = c.right ? c.segment.getRight() : c.segment.getLeft();
			// a barrier on the track's edge: no border in front of it (the next side keeping its own, which it may take from this)
			boolean noBorder = !plan.typesOnly && onEdge(c, c.style == null ? "" : c.style);
			if (noBorder)
				keepBorder(trackContext, segments.get((segments.indexOf(c.segment) + 1) % segments.size()), c.right, step);
			step.before(c.segment, c.right);
			if (!plan.typesOnly && !Double.isNaN(c.startWidth))
				side.setSideStartWidth(c.exact ? exact(c.startWidth) : round(c.startWidth));
			if (!plan.typesOnly && !Double.isNaN(c.endWidth))
				side.setSideEndWidth(c.exact ? exact(c.endWidth) : round(c.endWidth));
			side.setBarrierStyle(c.style);
			// cut short of a curve's center with no room for its barrier: the game's no
			// barrier (TORCS: a fence, which has no width)
			if (c.noRoomForBarrier && !plan.typesOnly)
				side.setBarrierStyle(trackContext.getGameType().otherBarrierStylesAreWalls() ? "fence" : noBarrierStyle(trackContext));
			if (!Double.isNaN(c.height))
				side.setBarrierHeight(round(c.height));
			if (!Double.isNaN(c.barrierWidth))
				side.setBarrierWidth(round(c.barrierWidth));
			if (c.surface != null)
			{
				List<Surface> made = new ArrayList<Surface>();
				List<String> written = new ArrayList<String>();
				side.setBarrierSurface(GeneratedSurfaces.ensure(trackContext, c.surface, made, written));
				// a surface made for it, and its texture: part of the step, so undo takes them
				// out and redo puts them back
				if (!made.isEmpty())
					step.made(trackContext, made, written);
			}
			// no barrier (a zipper's side clipped short of its barrier, say), or an
			// invisible one (a gap): its width and height 0, as the game takes them
			// whatever is set. A fence has no width either: none is set (the checker
			// reports one that isn't 0)
			String style = GameSides.of(c.segment, c.right, trackContext).barrierStyle;
			if (style.equals("no barrier") || style.equals(GameSides.INVISIBLE))
			{
				side.setBarrierWidth(0);
				side.setBarrierHeight(0);
			}
			else if (style.startsWith("fence"))
				side.setBarrierWidth(Double.NaN);
			// a barrier on the track's edge: no border (a curb) in front of it, the side from the edge
			if (noBorder)
			{
				side.setBorderStrips(new ArrayList<BorderStrip>());
				if (trackContext.getVariableBorderWidth())
				{
					side.setBorderWidth(Double.NaN);
					side.setBorderStartWidth(0);
					side.setBorderEndWidth(0);
				}
				else
					side.setBorderWidth(0);
			}
			// CSR, experimental: straight, or curving with the barrier by its slopes
			if (trackContext.getVariableBorderWidth() && !plan.typesOnly)
			{
				side.setSideEdgeMode(c.spline ? SegmentSide.EDGE_SPLINE : null);
				side.setSideStartTangent(c.spline ? c.startTangent : Double.NaN);
				side.setSideEndTangent(c.spline ? c.endTangent : Double.NaN);
			}
			// CSR, experimental: a barrier found where it is on the earth stays there
			// when the border or the track is edited (BarrierLock); not a gap's side,
			// which has none
			// (only its type: it isn't where the side ends, so it isn't locked)
			if (!plan.typesOnly)
				side.setBarrierLocked(trackContext.getVariableBorderWidth() && !c.gap);
			step.after(c.segment, c.right);
		}
		if (!plan.typesOnly)
			meetCorners(trackContext, plan, segments, changed, step);
		return step;
	}

	/** the side's border as the game has it now set on the side itself, where it takes it from the side before */
	private static void keepBorder(TrackContext trackContext, Segment segment, boolean right, Values.Step step)
	{
		SegmentSide side = right ? segment.getRight() : segment.getLeft();
		boolean variable = trackContext.getVariableBorderWidth();
		boolean own = !Double.isNaN(side.getBorderWidth()) || variable && !Double.isNaN(side.getBorderStartWidth()) && !Double.isNaN(side.getBorderEndWidth());
		if (own)
			return;
		GameSides.State state = GameSides.of(segment, right, trackContext);
		step.before(segment, right);
		if (variable)
		{
			side.setBorderStartWidth(state.borderStartWidth);
			side.setBorderEndWidth(state.borderEndWidth);
		}
		else
			side.setBorderWidth(state.borderWidth);
		step.after(segment, right);
	}

	/**
	 * @return whether the side's barrier is on the track's edge (NEAREST either side
	 *         of it) where it's found along most of the side (MATCHED), with a border
	 *         in front of it: the border goes, the barrier at the edge
	 */
	private static boolean onEdge(Change c, String style)
	{
		if (c.gap || c.foreign || c.samples == null || c.startWidth > 0.01 || c.endWidth > 0.01 || style.equals(GameSides.INVISIBLE)
			|| style.equals("no barrier"))
			return false;
		double found = 0, edge = 0, border = 0;
		for (Sample s : c.samples)
			if (s.hit != null)
			{
				found += s.weight;
				if (s.onEdge)
					edge += s.weight;
				border = Math.max(border, s.back - NEAREST);
			}
		return found > 0 && edge >= MATCHED * found && border > 0.01;
	}

	/**
	 * Where two sides' outer corners at a segment's end are a few millimeters apart
	 * (a zipper's side, kept to a tenth of a millimeter, beside one rounded to the
	 * centimeter), the terrain's edge has a step there too small to be meant, and
	 * trackgen's easymesh can fail on it ("cannot recover the boundary side"): the
	 * corners are made to meet. The side moved is one this import changed, a rounded
	 * one rather than a zipper's, so the zipper's stays where it was measured. The
	 * lap's start is left alone: whether its ends meet is the track's closure.
	 */
	private static void meetCorners(TrackContext trackContext, Plan plan, SegmentVector segments, boolean[][] changed, Values.Step step)
	{
		Map<String, Change> byKey = new java.util.HashMap<String, Change>();
		for (Change c : plan.changes)
			byKey.put((c.right ? "R" : "L") + System.identityHashCode(c.segment), c);
		int n = segments.size();
		for (int hand = 0; hand < 2; hand++)
		{
			boolean right = hand == 1;
			for (int s = 1; s < n; s++)
			{
				if (!changed[hand][s] && !changed[hand][s - 1])
					continue;
				Segment previous = segments.get(s - 1), segment = segments.get(s);
				GameSides.State before = GameSides.of(previous, right, trackContext);
				GameSides.State here = GameSides.of(segment, right, trackContext);
				double end = before.borderEndWidth + before.sideEndWidth, start = here.borderStartWidth + here.sideStartWidth;
				double apart = start - end;
				if (Double.isNaN(apart) || Math.abs(apart) < MET || Math.abs(apart) > MEET)
					continue;
				Change last = changed[hand][s - 1] ? byKey.get((right ? "R" : "L") + System.identityHashCode(previous)) : null;
				Change next = changed[hand][s] ? byKey.get((right ? "R" : "L") + System.identityHashCode(segment)) : null;
				boolean moveNext = next != null && (!next.exact || last == null || last.exact);
				if (!moveNext && last == null)
					continue;
				Segment moved = moveNext ? segment : previous;
				SegmentSide side = right ? moved.getRight() : moved.getLeft();
				double width = moveNext ? here.sideStartWidth - apart : before.sideEndWidth + apart;
				if (width < 0)
					continue;
				step.before(moved, right);
				if (moveNext)
					side.setSideStartWidth(exact(width));
				else
					side.setSideEndWidth(exact(width));
				step.after(moved, right);
			}
		}
	}

	/** how far apart two sides' outer corners at a segment's end can be and be made to meet (meetCorners), m */
	static final double	MEET	= 0.006;
	/** how near they are to meet already, m */
	private static final double	MET		= 0.00005;

	/**
	 * A side with no barrier beside it (a gap: see gaps) is as wide as the Main
	 * Track's side, stepping where it meets a side that follows a barrier, so no
	 * barrier is built across the gap. Where the side beside it has no barrier either
	 * (none, or an invisible one), there's no barrier to keep from being built and
	 * nothing is gained: the step only leaves the two sides' outer corners apart, and
	 * the ground's heights at them (sideHeights) differ, a crack between the sides
	 * open to the sky in 3D. Its outer corner there is made the other's instead, its
	 * width at that end carrying on from that side's (made up for its own border).
	 * Not a gap side that reaches out to another part of the track, nor a short hole
	 * filled: their widths are where that is; nor an end whose corner the other's is
	 * further from than JOIN_REACH.
	 *
	 * @param count gets how many side ends were joined
	 * @return the undo step, with nothing in it when there's nothing to join
	 */
	public static UndoInterface joinGaps(TrackContext trackContext, Plan plan, int[] count)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		Values.Step step = new Values.Step(segments, "joining the sides with no barrier to the ones beside them with none");
		count[0] = 0;
		int n = segments.size();
		for (Change c : plan.changes)
		{
			if (!c.gap || c.reaches || c.filled || c.foreign)
				continue;
			int s = segments.indexOf(c.segment);
			if (s < 0 || n < 2)
				continue;
			GameSides.State self = GameSides.of(c.segment, c.right, trackContext);
			GameSides.State before = GameSides.of(segments.get((s + n - 1) % n), c.right, trackContext);
			GameSides.State after = GameSides.of(segments.get((s + 1) % n), c.right, trackContext);
			// (each end on its own: where the other side's corner is near, not far out to
			// another part of the track, which a side reaching there is)
			double start = Math.max(0, before.borderEndWidth + before.sideEndWidth - self.borderStartWidth);
			double end = Math.max(0, after.borderStartWidth + after.sideStartWidth - self.borderEndWidth);
			boolean joinStart = noBarrier(before) && Math.abs(start - self.sideStartWidth) >= JOIN_GAP && Math.abs(start - self.sideStartWidth) <= JOIN_REACH;
			boolean joinEnd = noBarrier(after) && Math.abs(end - self.sideEndWidth) >= JOIN_GAP && Math.abs(end - self.sideEndWidth) <= JOIN_REACH;
			if (!joinStart && !joinEnd)
				continue;
			step.before(c.segment, c.right);
			SegmentSide side = c.right ? c.segment.getRight() : c.segment.getLeft();
			// (the end not joined as it is)
			side.setSideStartWidth(joinStart ? round(start) : self.sideStartWidth);
			side.setSideEndWidth(joinEnd ? round(end) : self.sideEndWidth);
			step.after(c.segment, c.right);
			count[0] += (joinStart ? 1 : 0) + (joinEnd ? 1 : 0);
		}
		return step;
	}

	/** how far apart two sides' outer corners can be and be joined already (joinGaps), m */
	private static final double	JOIN_GAP	= 0.005;

	/**
	 * how far apart two sides' outer corners can be for joinGaps to join them, m:
	 * further, the other side reaches out to another part of the track, and the gap
	 * side's own width is kept (a wedge out to there would cross what's between)
	 */
	private static final double	JOIN_REACH	= 3;

	/** @return whether the side has no barrier the game builds: none, or an invisible one */
	private static boolean noBarrier(GameSides.State state)
	{
		return state != null && state.barrierStyle != null && (state.barrierStyle.equals("no barrier") || state.barrierStyle.equals(GameSides.INVISIBLE));
	}

	/**
	 * Where a side's width carries on unchanged from one segment to the next but the
	 * border's width doesn't (a curb wider at one segment's start than at the end of
	 * the one before), the sides' inner edges step by that much, and so would their
	 * outer edges: a crack between them, open to the sky in 3D. Each side's width
	 * there is made up for its own border, the outer corners meeting halfway.
	 */
	private static void alignOuterCorners(TrackContext trackContext, Plan plan, SegmentVector segments)
	{
		Map<String, Change> byKey = new java.util.HashMap<String, Change>();
		for (Change c : plan.changes)
			byKey.put((c.right ? "R" : "L") + System.identityHashCode(c.segment), c);
		for (Change c : plan.changes)
		{
			int s = segments.indexOf(c.segment);
			if (s < 0)
				continue;
			Segment previous = segments.get((s - 1 + segments.size()) % segments.size());
			Change before = byKey.get((c.right ? "R" : "L") + System.identityHashCode(previous));
			if (before == null || before == c || Double.isNaN(c.startWidth) || Double.isNaN(before.endWidth)
				|| Math.abs(c.startWidth - before.endWidth) > SAME_WIDTH)
				continue;
			double borderBefore = GameSides.of(previous, c.right, trackContext).borderEndWidth;
			double borderHere = GameSides.of(c.segment, c.right, trackContext).borderStartWidth;
			if (Double.isNaN(borderBefore) || Double.isNaN(borderHere) || Math.abs(borderHere - borderBefore) < SAME_WIDTH)
				continue;
			double outer = (borderBefore + before.endWidth + borderHere + c.startWidth) / 2;
			before.endWidth = Math.max(0, outer - borderBefore);
			c.startWidth = Math.max(0, outer - borderHere);
		}
	}

	/** how near two sides' widths at a segment's end are to be one width carried on, m */
	private static final double	SAME_WIDTH	= 0.005;

	/**
	 * to the centimeter: a side's width and its barrier's size from OpenStreetMap, whose
	 * barriers are mapped no closer than that (the file itself keeps a float's digits)
	 */
	private static double round(double v)
	{
		return Math.round(v * 100) / 100.0;
	}

	/** @return the width to a tenth of a millimetre: corners shared by sides either side of a hairpin's seam (Zipper) stay shared */
	private static double exact(double v)
	{
		return Math.round(v * 10000) / 10000.0;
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
		// (a hairpin's zipped sides too: their outer edge is the seam, the two legs'
		// corners there one, as high as the ground is there)
		for (Change c : plan.changes)
			sides.add(new SideRef(c.segment, c.right, !c.gap || c.exact, c.exact));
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
		/** whether it is a hairpin's zipped side (Zipper): its corners at the seam shared with the other leg's */
		public final boolean	seam;

		public SideRef(Segment segment, boolean right, boolean barrier)
		{
			this(segment, right, barrier, false);
		}

		public SideRef(Segment segment, boolean right, boolean barrier, boolean seam)
		{
			this.segment = segment;
			this.right = right;
			this.barrier = barrier;
			this.seam = seam;
		}

		SegmentSide side()
		{
			return right ? segment.getRight() : segment.getLeft();
		}
	}

	/**
	 * The side heights of the sides (see the plan's sideHeights): the ground's height
	 * at their outer corners at the segment's ends above where those are without side
	 * heights; none for a side that doesn't follow a barrier. A side next to the end
	 * of a run of them, with none of its own (or a gap in the run), then slopes from
	 * the run's height there to none at its other end (taper), rather than stepping.
	 *
	 * @param count gets how many heights were set
	 * @return the undo step
	 */
	public static UndoInterface sideHeights(TrackContext trackContext, List<SideRef> sides, Ground ground, int[] count)
	{
		return sideHeights(trackContext, sides, java.util.Collections.<SegmentSide> emptySet(), ground, count);
	}

	/**
	 * The side heights of the sides, as sideHeights above, the kept sides left as
	 * they are: not sloped to the runs' heights (taper) even when theirs match the
	 * sides beyond at both ends, as a hairpin's zipped sides' do (every corner shared).
	 * The sides beyond them slope to their heights.
	 *
	 * @param trackContext the track
	 * @param sides the sides to give heights, and whether each follows a barrier
	 * @param kept the sides to leave as they are (not among sides)
	 * @param ground the ground's height at a place
	 * @param count gets how many heights were set
	 * @return the undo step
	 */
	public static UndoInterface sideHeights(TrackContext trackContext, List<SideRef> sides, java.util.Collection<SegmentSide> kept, Ground ground,
		int[] count)
	{
		Values.Step step = new Values.Step(trackContext.getTrackData().getSegments(), "giving the sides the ground's heights at the barriers");
		count[0] = 0;
		// the sides that may slope to the runs' heights (taper), before any changes
		java.util.Set<SegmentSide> loose = loose(trackContext);
		loose.removeAll(kept);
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
		// a seam's corners the ground has no height for: each leg's corner there as high
		// as the legs' are on average (their own heights, without side heights)
		Map<Long, double[]> seamCorners = new HashMap<Long, double[]>();
		for (SideRef r : sides)
		{
			List<GameTrack.Seg> e = steps.get(r.segment.getName());
			if (!r.seam || e == null)
				continue;
			for (int end = 0; end < 2; end++)
			{
				GameTrack.Seg g = side(e.get(end == 0 ? 0 : e.size() - 1), r.right);
				if (g == null)
					continue;
				float[] outer = outer(g, r.right, end == 0);
				double[] sum = seamCorners.get(cornerKey(outer));
				if (sum == null)
					seamCorners.put(cornerKey(outer), sum = new double[2]);
				sum[0] += outer[2];
				sum[1]++;
			}
		}
		// each side's heights at its ends where the ground has them (a seam's corner off
		// the barriers it has none for: NaN for now)
		double[][] found = new double[sides.size()][];
		for (int i = 0; i < sides.size(); i++)
		{
			SideRef r = sides.get(i);
			List<GameTrack.Seg> e = steps.get(r.segment.getName());
			found[i] = new double[] { Double.NaN, Double.NaN };
			if (r.barrier && e != null)
			{
				GameTrack.Seg first = side(e.get(0), r.right), last = side(e.get(e.size() - 1), r.right);
				if (first != null && last != null)
				{
					found[i][0] = above(first, r.right, true, ground);
					found[i][1] = above(last, r.right, false, ground);
				}
			}
		}
		// those corners' heights over the sides' widths there: how far each rises above
		// the side's tilt per metre out from the road, along the lap
		List<double[]>[] rises = rises(sides, steps, found);
		double lap = lapLength(trackContext);
		for (int i = 0; i < sides.size(); i++)
		{
			SideRef r = sides.get(i);
			SegmentSide side = r.side();
			List<GameTrack.Seg> e = steps.get(r.segment.getName());
			double start = found[i][0], end = found[i][1];
			if (r.barrier && e != null)
			{
				GameTrack.Seg first = side(e.get(0), r.right), last = side(e.get(e.size() - 1), r.right);
				if (first != null && last != null)
				{
					// a corner off the barriers (a seam's, or where the side's edge leaves the
					// barrier: a notch in a run-off where two parts of the track's sides meet,
					// or its edge kept apart from another part's): interpolated from the known
					// corners of the sides either way along it, rising above the side's tilt
					// as they do for as far out as it is. Not none: the side would then slope
					// to none (taper), a step of a metre or more where the ground isn't level
					// across the side, and the sides beside it would be levelled to that. A
					// seam's corner with no known corner near enough: as high as the legs'
					// corners there are on average
					if (Double.isNaN(start))
						start = riseAt(rises[r.right ? 1 : 0], e.get(0).lgfromstart, lap, GameTrack.width(first, 0));
					if (Double.isNaN(end))
						end = riseAt(rises[r.right ? 1 : 0], e.get(e.size() - 1).lgfromstart + e.get(e.size() - 1).length, lap,
							GameTrack.width(last, endOf(last)));
					if (r.seam && Double.isNaN(start))
						start = aboveSeam(first, r.right, true, seamCorners);
					if (r.seam && Double.isNaN(end))
						end = aboveSeam(last, r.right, false, seamCorners);
				}
			}
			start = Double.isNaN(start) ? start : Math.round(start * 1000) / 1000.0;
			end = Double.isNaN(end) ? end : Math.round(end * 1000) / 1000.0;
			side.setSideStartHeight(start);
			side.setSideEndHeight(end);
			count[0] += (Double.isNaN(start) ? 0 : 1) + (Double.isNaN(end) ? 0 : 1);
		}
		// the sides that slope to a run's height at its ends, kept as they were before
		java.util.Map<SegmentSide, Values> was = new java.util.LinkedHashMap<SegmentSide, Values>();
		java.util.Map<SegmentSide, SideRef> refs = new java.util.HashMap<SegmentSide, SideRef>();
		for (int i = 0; i < sides.size(); i++)
		{
			was.put(sides.get(i).side(), before.get(i));
			refs.put(sides.get(i).side(), sides.get(i));
		}
		taper(trackContext, refs, loose, was);
		for (java.util.Map.Entry<SegmentSide, Values> e : was.entrySet())
		{
			SegmentSide side = e.getKey();
			Values v = e.getValue();
			if (equal(side.getSideStartHeight(), v.sideStart) && equal(side.getSideEndHeight(), v.sideEnd))
				continue;
			Segment segment = segmentOf(trackContext.getTrackData().getSegments(), side);
			if (segment != null)
				step.add(segment, segment.getRight() == side, v);
		}
		return step;
	}

	/**
	 * @return the sides, outside the pit lane, with no side heights of their own or
	 *         only those a taper gave them: at each end the height the side beyond has
	 *         there, or 0 (none)
	 */
	private static java.util.Set<SegmentSide> loose(TrackContext trackContext)
	{
		java.util.Set<SegmentSide> loose = new java.util.HashSet<SegmentSide>();
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int n = segments.size();
		if (n < 2)
			return loose;
		boolean[][] pit = pitSide(trackContext, new Plan());
		for (int hand = 0; hand < 2; hand++)
			for (int s = 0; s < n; s++)
			{
				Segment segment = segments.get(s), before = segments.get((s + n - 1) % n), after = segments.get((s + 1) % n);
				SegmentSide side = side(segment, hand == 1), p = side(before, hand == 1), q = side(after, hand == 1);
				double a = side.getSideStartHeight(), b = side.getSideEndHeight();
				boolean none = Double.isNaN(a) && Double.isNaN(b);
				// (a taper's heights: the sides beyond's, or theirs where this one's edge is, see joining)
				boolean joined = (a == 0 || equal(a, p.getSideEndHeight()) || equal(a, joining(trackContext, segment, before, hand == 1, true, p.getSideEndHeight())))
					&& (b == 0 || equal(b, q.getSideStartHeight()) || equal(b, joining(trackContext, segment, after, hand == 1, false, q.getSideStartHeight())));
				if (!pit[hand][s] && (none || joined))
					loose.add(side);
			}
		return loose;
	}

	private static SegmentSide side(Segment segment, boolean right)
	{
		return right ? segment.getRight() : segment.getLeft();
	}

	/**
	 * Gives the sides that may slope (free) the side heights that join them to the
	 * sides next to them: at each end, the height the side beyond has there when it
	 * has one and isn't free itself, else none (0 at that end when the other end has
	 * one). A free side is a gap in the runs being set (managed, not following a
	 * barrier, or one that does but where the ground was found at neither end), or a
	 * side they don't set that was loose before (loose). A side that follows a
	 * barrier with no height at one end (the ground there wasn't found) gets the
	 * height the side beyond has there, when that has one.
	 *
	 * @param managed the sides being set, by side
	 * @param was gets the sides changed here that aren't managed, as they were
	 */
	private static void taper(TrackContext trackContext, java.util.Map<SegmentSide, SideRef> managed, java.util.Set<SegmentSide> loose,
		java.util.Map<SegmentSide, Values> was)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int n = segments.size();
		if (n < 2)
			return;
		boolean[][] pit = pitSide(trackContext, new Plan());
		for (int hand = 0; hand < 2; hand++)
		{
			boolean right = hand == 1;
			SegmentSide[] side = new SegmentSide[n];
			boolean[] free = new boolean[n];
			for (int s = 0; s < n; s++)
			{
				side[s] = right ? segments.get(s).getRight() : segments.get(s).getLeft();
				SideRef r = managed.get(side[s]);
				boolean none = Double.isNaN(side[s].getSideStartHeight()) && Double.isNaN(side[s].getSideEndHeight());
				free[s] = !pit[hand][s] && (r != null ? !r.barrier || none : loose.contains(side[s]));
			}
			// what each free side's ends join: the heights of the sides beyond, before
			// any of them changes
			double[] start = new double[n], end = new double[n];
			boolean[] change = new boolean[n];
			for (int s = 0; s < n; s++)
			{
				start[s] = side[s].getSideStartHeight();
				end[s] = side[s].getSideEndHeight();
				int p = (s + n - 1) % n, q = (s + 1) % n;
				SideRef r = managed.get(side[s]);
				if (!free[s] && r != null && r.barrier && Double.isNaN(start[s]) != Double.isNaN(end[s]))
				{
					// a barrier's side with a height at one end only: the other as the side beyond's
					// is where this one's edge is
					if (Double.isNaN(start[s]) && !free[p])
						start[s] = joining(trackContext, segments.get(s), segments.get(p), right, true, side[p].getSideEndHeight());
					if (Double.isNaN(end[s]) && !free[q])
						end[s] = joining(trackContext, segments.get(s), segments.get(q), right, false, side[q].getSideStartHeight());
					change[s] = true;
					continue;
				}
				start[s] = end[s] = Double.NaN;
				if (!free[s])
					continue;
				change[s] = true;
				start[s] = free[p] ? Double.NaN : joining(trackContext, segments.get(s), segments.get(p), right, true, side[p].getSideEndHeight());
				end[s] = free[q] ? Double.NaN : joining(trackContext, segments.get(s), segments.get(q), right, false, side[q].getSideStartHeight());
				// a slope from the run's height down to none
				if (Double.isNaN(start[s]) != Double.isNaN(end[s]))
				{
					if (Double.isNaN(start[s]))
						start[s] = 0;
					else
						end[s] = 0;
				}
			}
			for (int s = 0; s < n; s++)
			{
				if (!change[s] || equal(side[s].getSideStartHeight(), start[s]) && equal(side[s].getSideEndHeight(), end[s]))
					continue;
				if (!was.containsKey(side[s]))
					was.put(side[s], new Values(side[s]));
				side[s].setSideStartHeight(start[s]);
				side[s].setSideEndHeight(end[s]);
			}
		}
	}

	/**
	 * @return the side height a side joining another at one end is to have there: the
	 *         other side's (rise, its outer edge's above its tilt) where this one's outer
	 *         edge is. The two share the line across the track there, and a side rises
	 *         evenly from its inner edge out, so that's the other's rise for as far out
	 *         along its width as this one's edge is (all of it at its edge and past it):
	 *         a gap's side 4 m wide beside a run-off's 40 m wide 5 m up gets 0.5 m, not
	 *         5 m (a crack of 4.5 m between them otherwise). NaN or 0 stays as it is.
	 * @param atStart whether it's this segment's start (the other's end) that joins
	 */
	static double joining(TrackContext trackContext, Segment segment, Segment beyond, boolean right, boolean atStart, double rise)
	{
		if (Double.isNaN(rise) || rise == 0)
			return rise;
		GameSides.State a = GameSides.of(segment, right, trackContext), b = GameSides.of(beyond, right, trackContext);
		double aBorder = atStart ? a.borderStartWidth : a.borderEndWidth, aSide = atStart ? a.sideStartWidth : a.sideEndWidth;
		double bBorder = atStart ? b.borderEndWidth : b.borderStartWidth, bSide = atStart ? b.sideEndWidth : b.sideStartWidth;
		aBorder = Double.isNaN(aBorder) ? 0 : aBorder;
		bBorder = Double.isNaN(bBorder) ? 0 : bBorder;
		if (!(aSide >= 0) || !(bSide > 0))
			return rise;
		double share = (aBorder + aSide - bBorder) / bSide;
		share = Math.max(0, Math.min(1, share));
		return Math.round(rise * share * 1000) / 1000.0;
	}

	/** @return the segment a side is of, or null */
	private static Segment segmentOf(SegmentVector segments, SegmentSide side)
	{
		for (int i = 0; i < segments.size(); i++)
			if (segments.get(i).getLeft() == side || segments.get(i).getRight() == side)
				return segments.get(i);
		return null;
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

	/**
	 * @return whether the outer edges from step p's end to step q's start (steps in a
	 *         row) go about straight from one to the other: no longer than half as much
	 *         again as the way straight across, so the outline doesn't fold back there
	 */
	private static boolean runsOn(List<double[][]> edges, int p, int q)
	{
		double path = 0;
		for (int k = p + 1; k < q; k++)
			path += Math.hypot(edges.get(k)[1][0] - edges.get(k)[0][0], edges.get(k)[1][1] - edges.get(k)[0][1]);
		double straight = Math.hypot(edges.get(q)[0][0] - edges.get(p)[1][0], edges.get(q)[0][1] - edges.get(p)[1][1]);
		return path <= 1.5 * straight + 0.01;
	}

	/**
	 * @return whether edge b starts where edge a ends (a corner they share, within
	 *         SHARED_CORNER), each edge's other end EDGE_GAP or more from the other
	 *         edge: the outline runs on from one to the other there
	 */
	private static boolean runsOnAt(double[][] a, double[][] b)
	{
		if (Math.hypot(a[1][0] - b[0][0], a[1][1] - b[0][1]) > SHARED_CORNER)
			return false;
		return java.awt.geom.Line2D.ptSegDist(b[0][0], b[0][1], b[1][0], b[1][1], a[0][0], a[0][1]) >= EDGE_GAP
			&& java.awt.geom.Line2D.ptSegDist(a[0][0], a[0][1], a[1][0], a[1][1], b[1][0], b[1][1]) >= EDGE_GAP;
	}

	/** how near two corners are to be one, m (a zipper's mouth: Zipper's MOUTH_SHORT short of one corner on each line) */
	private static final double	SHARED_CORNER	= 0.15;

	/** how far apart two parts of the track's sides' outer edges are kept, m: trackgen's terrain goes between them */
	public static final double	EDGE_GAP		= 0.3;
	/** how many times untangle looks again after pulling sides in */
	private static final int	UNTANGLE_ROUNDS	= 6;

	/**
	 * Two parts of the track whose sides' outer edges, as the game builds them, are
	 * nearer than EDGE_GAP or cross (see tangles): trackgen's terrain goes round them
	 * as one outline.
	 */
	public static final class Tangle
	{
		/** which hand: 0 right, 1 left (the game's) */
		public final int		hand;
		/** the steps on the road, the first along the lap and the second */
		public final GameTrack.Seg	first, second;
		/** their outermost sides' edges: outer start, outer end, inner start, inner end ({x, y} each) */
		public final double[][]	firstEdge, secondEdge;

		Tangle(int hand, GameTrack.Seg first, GameTrack.Seg second, double[][] firstEdge, double[][] secondEdge)
		{
			this.hand = hand;
			this.first = first;
			this.second = second;
			this.firstEdge = firstEdge;
			this.secondEdge = secondEdge;
		}

		/** @return whether the two outer edges cross */
		public boolean crossing()
		{
			return java.awt.geom.Line2D.linesIntersect(firstEdge[0][0], firstEdge[0][1], firstEdge[1][0], firstEdge[1][1], secondEdge[0][0], secondEdge[0][1],
				secondEdge[1][0], secondEdge[1][1]);
		}

		/** @return how near the two outer edges come (each one's ends to the other), m: 0 when they cross */
		public double apart()
		{
			if (crossing())
				return 0;
			double[][] a = firstEdge, b = secondEdge;
			return Math.min(Math.min(java.awt.geom.Line2D.ptSegDist(a[0][0], a[0][1], a[1][0], a[1][1], b[0][0], b[0][1]),
				java.awt.geom.Line2D.ptSegDist(a[0][0], a[0][1], a[1][0], a[1][1], b[1][0], b[1][1])),
				Math.min(java.awt.geom.Line2D.ptSegDist(b[0][0], b[0][1], b[1][0], b[1][1], a[0][0], a[0][1]),
					java.awt.geom.Line2D.ptSegDist(b[0][0], b[0][1], b[1][0], b[1][1], a[1][0], a[1][1])));
		}
	}

	/**
	 * The parts of the track whose sides' outer edges, as the game builds them, are
	 * nearer than EDGE_GAP or cross, every side with a barrier (an invisible one too)
	 * but the pit buildings': what untangle pulls apart, and what's left after it.
	 * Steps fewer than 3 apart, steps in a row whose edges run on about straight,
	 * and edges going on from one another at a corner they share (a hairpin's zipper
	 * closed at its mouth) are one part of the outline, not two.
	 *
	 * @param g the game's track, as it builds it
	 * @return the pairs, each hand's in turn (right, then left), along the lap
	 */
	public static List<Tangle> tangles(GameTrack g)
	{
		List<Tangle> found = new ArrayList<Tangle>();
		// each hand's sides' outer edges, step by step: outer start, outer end, inner start, inner end
		for (int hand = 0; hand < 2; hand++)
		{
			int side = hand == 1 ? GameTrack.TR_SIDE_LFT : GameTrack.TR_SIDE_RGT;
			List<double[][]> edges = new ArrayList<double[][]>();
			List<GameTrack.Seg> mains = new ArrayList<GameTrack.Seg>();
			List<Integer> at = new ArrayList<Integer>();
			for (int i = 0; i < g.segs.size(); i++)
			{
				GameTrack.Seg m = g.segs.get(i);
				if (m.barrier[side] == null || m.barrier[side].style == GameTrack.TR_NO_BARRIER || (m.raceInfo & GameTrack.TR_PITBUILD) != 0)
					continue;
				GameTrack.Seg o = m;
				for (int k = 0; k < 4 && o.side(side) != null && o.side(side) != m; k++)
					o = o.side(side);
				if (o == m)
					continue;
				int os = side == GameTrack.TR_SIDE_RGT ? GameTrack.TR_SR : GameTrack.TR_SL, oe = side == GameTrack.TR_SIDE_RGT ? GameTrack.TR_ER : GameTrack.TR_EL;
				int is = side == GameTrack.TR_SIDE_RGT ? GameTrack.TR_SL : GameTrack.TR_SR, ie = side == GameTrack.TR_SIDE_RGT ? GameTrack.TR_EL : GameTrack.TR_ER;
				// (an edge the game can't build, its corners not numbers, is near nothing: none could be pulled for it)
				if (!(Float.isFinite(o.vertex[os][0]) && Float.isFinite(o.vertex[os][1]) && Float.isFinite(o.vertex[oe][0]) && Float.isFinite(o.vertex[oe][1])))
					continue;
				edges.add(new double[][] { { o.vertex[os][0], o.vertex[os][1] }, { o.vertex[oe][0], o.vertex[oe][1] }, { o.vertex[is][0], o.vertex[is][1] },
					{ o.vertex[ie][0], o.vertex[ie][1] } });
				mains.add(m);
				at.add(i);
			}
			// each outer edge's box: min x, min y, max x, max y
			double[][] box = new double[edges.size()][];
			for (int p = 0; p < edges.size(); p++)
			{
				double[][] e = edges.get(p);
				box[p] = new double[] { Math.min(e[0][0], e[1][0]), Math.min(e[0][1], e[1][1]), Math.max(e[0][0], e[1][0]), Math.max(e[0][1], e[1][1]) };
			}
			int n = g.segs.size();
			for (int p = 0; p < edges.size(); p++)
				for (int q = p + 1; q < edges.size(); q++)
				{
					int apart = Math.abs(at.get(p) - at.get(q));
					if (Math.min(apart, n - apart) < 3)
						continue;
					// boxes EDGE_GAP or more apart: the edges are too, and don't cross (quicker than the tests below, which find the same)
					double dx = Math.max(0, Math.max(box[p][0], box[q][0]) - Math.min(box[p][2], box[q][2]));
					double dy = Math.max(0, Math.max(box[p][1], box[q][1]) - Math.min(box[p][3], box[q][3]));
					if (Math.hypot(dx, dy) >= EDGE_GAP)
						continue;
					double[][] a = edges.get(p), b = edges.get(q);
					// steps in a row whose outer edges run on from one to the other about
					// straight (very short ones, where the track widens all at once, say):
					// one part of the outline, not two
					if (at.get(q) - at.get(p) == q - p && runsOn(edges, p, q)
						&& !java.awt.geom.Line2D.linesIntersect(a[0][0], a[0][1], a[1][0], a[1][1], b[0][0], b[0][1], b[1][0], b[1][1]))
						continue;
					// one edge going on from the other's end at a corner they share (a
					// hairpin's zipper closed at its mouth, the sides in between with no
					// barrier, which trackgen leaves out of the outline): one part of the
					// outline too, as long as neither edge comes back near the other
					if (runsOnAt(a, b) || runsOnAt(b, a))
						continue;
					if (java.awt.geom.Line2D.ptSegDist(a[0][0], a[0][1], a[1][0], a[1][1], b[0][0], b[0][1]) >= EDGE_GAP
						&& java.awt.geom.Line2D.ptSegDist(a[0][0], a[0][1], a[1][0], a[1][1], b[1][0], b[1][1]) >= EDGE_GAP
						&& java.awt.geom.Line2D.ptSegDist(b[0][0], b[0][1], b[1][0], b[1][1], a[0][0], a[0][1]) >= EDGE_GAP
						&& java.awt.geom.Line2D.ptSegDist(b[0][0], b[0][1], b[1][0], b[1][1], a[1][0], a[1][1]) >= EDGE_GAP
						&& !java.awt.geom.Line2D.linesIntersect(a[0][0], a[0][1], a[1][0], a[1][1], b[0][0], b[0][1], b[1][0], b[1][1]))
						continue;
					found.add(new Tangle(hand, mains.get(p), mains.get(q), a, b));
				}
		}
		return found;
	}

	/**
	 * CSR (and any game whose trackgen builds terrain): trackgen's terrain goes round
	 * the track along the sides' outer edges, every side with a barrier (an invisible
	 * one too), as one outline that mustn't cross itself. Where two parts of the track
	 * end on one barrier from either side, or on barriers that close, their edges can
	 * cross or touch (each side's width is fitted to the barrier on its own): one of
	 * them is pulled in till they're EDGE_GAP apart: a hairpin zipper's side last (its
	 * corners are the other leg's too: pulled in, it leaves a sliver between them),
	 * then an invisible barrier's side (the other part has the wall there, see shared)
	 * before one with a barrier, else the one later along the lap. The edges are the
	 * game's (GameTrack), as trackgen has them.
	 *
	 * @param count set to how many sides were pulled in, and (count[1]) the most, cm
	 * @param zipped the sides a hairpin's zipper gave their widths (Zipper.Result.zipped):
	 *            segment name, then |L or |R
	 * @return the undo step, or null when none was pulled in
	 */
	public static UndoInterface untangle(TrackContext trackContext, int[] count, java.util.Set<String> zipped)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		Values.Step step = new Values.Step(segments, "keeping two parts of the track's sides apart for trackgen's terrain");
		Map<String, Segment> byName = new java.util.HashMap<String, Segment>();
		for (Segment segment : segments)
			byName.put(segment.getName(), segment);
		java.util.Set<String> pulled = new java.util.HashSet<String>();
		double most = 0;
		for (int round = 0; round < UNTANGLE_ROUNDS; round++)
		{
			// the shapes as the sides are now (the game's edges are built from them)
			reshape(trackContext);
			GameTrack g = GameTrack.build(trackContext);
			// each pair of parts whose outer edges are too near or cross: the one pulled in
			Map<String, double[]> pull = new java.util.LinkedHashMap<String, double[]>();
			for (Tangle t : tangles(g))
			{
				int side = t.hand == 1 ? GameTrack.TR_SIDE_LFT : GameTrack.TR_SIDE_RGT;
				// the one pulled in: one a zipper didn't give its widths, then an invisible
				// barrier's, else the later
				String suffix = t.hand == 1 ? "|L" : "|R";
				boolean pZipped = zipped.contains(t.first.name + suffix), qZipped = zipped.contains(t.second.name + suffix);
				boolean pInvisible = t.first.barrier[side].style == GameTrack.TR_INVISIBLE;
				boolean qInvisible = t.second.barrier[side].style == GameTrack.TR_INVISIBLE;
				boolean pullP = pZipped != qZipped ? qZipped : pInvisible && !qInvisible;
				double[][] v = pullP ? t.firstEdge : t.secondEdge, o = pullP ? t.secondEdge : t.firstEdge;
				String key = (pullP ? t.first : t.second).name + (t.hand == 1 ? "|L" : "|R");
				double need = pullNeeded(v, o);
				double[] was = pull.get(key);
				if (need > 0 && (was == null || was[0] < need))
					pull.put(key, new double[] { need });
			}
			if (pull.isEmpty())
				break;
			for (Map.Entry<String, double[]> e : pull.entrySet())
			{
				String name = e.getKey().substring(0, e.getKey().length() - 2);
				boolean right = e.getKey().endsWith("|R");
				Segment segment = byName.get(name);
				if (segment == null)
					continue;
				GameSides.State state = GameSides.of(segment, right, trackContext);
				SegmentSide side = right ? segment.getRight() : segment.getLeft();
				double by = e.getValue()[0];
				step.before(segment, right);
				side.setSideStartWidth(Math.max(0, round2(state.sideStartWidth - by)));
				side.setSideEndWidth(Math.max(0, round2(state.sideEndWidth - by)));
				step.after(segment, right);
				pulled.add(e.getKey());
				most = Math.max(most, by);
			}
		}
		if (!pulled.isEmpty())
			reshape(trackContext);
		count[0] = pulled.size();
		count[1] = (int) Math.round(most * 100);
		return pulled.isEmpty() ? null : step;
	}

	/** Works the segments' shapes out again (as the 2D view does when it redraws): the game's edges are built from them. */
	private static void reshape(TrackContext trackContext)
	{
		trackContext.getTrackData().calculateSegmentValues(trackContext);
		utils.Properties.getInstance().setCurrentA(0);
		utils.Properties.getInstance().setCurrentY(0);
		utils.Properties.getInstance().setCurrentX(0);
		int i = 0;
		for (Segment segment : trackContext.getTrackData().getSegments())
		{
			segment.setCount(++i);
			try
			{
				segment.calcShape(trackContext);
			}
			catch (Exception e)
			{
				// as the view does: the others still
			}
		}
	}

	/** @return a width to a centimeter, up: pulled in at least as far as needed */
	private static double round2(double w)
	{
		return Math.floor(w * 100) / 100;
	}

	/**
	 * @param v a side's outer edge piece and its inner edge's (outer start, outer end,
	 *            inner start, inner end)
	 * @param o another part's outer edge piece, the same
	 * @return how far v's outer edge comes in (all along: its start and end widths
	 *         both) to be EDGE_GAP from o's, m; 0 when it is
	 */
	private static double pullNeeded(double[][] v, double[][] o)
	{
		double need = 0;
		// v's ends, along v's way out (inner to outer corner), to o's edge
		for (int k = 0; k < 2; k++)
		{
			double[] outer = v[k], inner = v[k + 2];
			double ux = outer[0] - inner[0], uy = outer[1] - inner[1], w = Math.hypot(ux, uy);
			if (w < 1e-6)
				continue;
			ux /= w;
			uy /= w;
			double reach = along(inner, ux, uy, o[0], o[1]);
			if (!Double.isNaN(reach))
				need = Math.max(need, w - (reach - EDGE_GAP));
		}
		// o's ends, onto v's piece: how far out v's edge is there, and o's end
		double ex = v[1][0] - v[0][0], ey = v[1][1] - v[0][1], l2 = ex * ex + ey * ey;
		for (int k = 0; k < 2; k++)
		{
			double[] p = o[k];
			double t = l2 < 1e-12 ? 0 : ((p[0] - v[0][0]) * ex + (p[1] - v[0][1]) * ey) / l2;
			if (t < 0 || t > 1)
				continue;
			double ix = v[2][0] + (v[3][0] - v[2][0]) * t, iy = v[2][1] + (v[3][1] - v[2][1]) * t;
			double ox = v[0][0] + ex * t, oy = v[0][1] + ey * t;
			double ux = ox - ix, uy = oy - iy, w = Math.hypot(ux, uy);
			if (w < 1e-6)
				continue;
			double s = ((p[0] - ix) * ux + (p[1] - iy) * uy) / w;
			// only o's end out in front of v's side, not off to one side of it
			double off = Math.abs((p[0] - ix) * uy - (p[1] - iy) * ux) / w;
			if (s > 0 && off < Math.sqrt(l2))
				need = Math.max(need, w - (s - EDGE_GAP));
		}
		return Math.max(0, Math.min(need, 50));
	}

	/** @return how far from a along the way (ux, uy) the line through p and q is, where it's between them (a little either way); NaN for none */
	private static double along(double[] a, double ux, double uy, double[] p, double[] q)
	{
		double ex = q[0] - p[0], ey = q[1] - p[1];
		double den = ux * ey - uy * ex;
		if (Math.abs(den) < 1e-12)
			return Double.NaN;
		double wx = p[0] - a[0], wy = p[1] - a[1];
		double t = (wx * ey - wy * ex) / den, u = (wx * uy - wy * ux) / den;
		double slack = 0.5 / Math.max(1e-6, Math.hypot(ex, ey));
		return u >= -slack && u <= 1 + slack && t > 0 ? t : Double.NaN;
	}

	/**
	 * Makes the sides meet without vertical holes. Each side builds its corners from
	 * its own segment's edge, and across a corner the track climbs, so where a
	 * zipper's lines meet:
	 * <ul>
	 * <li>the corners three or more segments share get one height, the mean of theirs</li>
	 * <li>a corner partway along another side's edge (a line stopped by it) gets the
	 * edge's height there, as the game draws the edge straight between its own corners</li>
	 * </ul>
	 * by the sides' heights, again until nothing changes (a corner levelled moves the
	 * edges it's on). Only steps of less than SHARED_STEP between corners together, and
	 * of less than TEE_STEP to an edge: more is another part of the track, over or under.
	 *
	 * @param trackContext the track
	 * @param count gets how many corners were levelled
	 * @return the undo step, null for none
	 */
	public static UndoInterface levelSharedCorners(TrackContext trackContext, int[] count)
	{
		return levelSharedCorners(trackContext, count, joinSet());
	}

	/**
	 * As levelSharedCorners(TrackContext, int[]), the joins it gives one slope
	 * (joinSlopes) added to joins and counted only when they weren't in it yet, so
	 * that joinSideSlopes after it doesn't count a join twice.
	 *
	 * @param trackContext the track
	 * @param count gets how many corners were levelled
	 * @param joins the joins given one slope so far (see joinSet)
	 * @return the undo step, null for none
	 */
	public static UndoInterface levelSharedCorners(TrackContext trackContext, int[] count, java.util.Set<SegmentSide> joins)
	{
		count[0] = 0;
		// side heights are experimental (CSR's version 4 file with the preference on):
		// without them a side's corners are where its segment's edge puts them
		if (!trackContext.getVariableBorderWidth())
			return null;
		SegmentVector segments = trackContext.getTrackData().getSegments();
		Values.Step step = new Values.Step(segments, "giving the sides' shared corners one height");
		java.util.Map<SegmentSide, Values> before = new java.util.LinkedHashMap<SegmentSide, Values>();
		java.util.Map<SegmentSide, Segment> owner = new java.util.HashMap<SegmentSide, Segment>();
		java.util.Set<String> levelled = new java.util.HashSet<String>();
		// the sides' heights as they come: corners that never settle (their sides'
		// heights pulling them two ways at once) are left as they are, the others
		// levelled again from these, so importing again finds the same and changes nothing
		Map<SegmentSide, double[]> input = new java.util.IdentityHashMap<SegmentSide, double[]>();
		for (Segment segment : segments)
			for (SegmentSide side : new SegmentSide[] { segment.getLeft(), segment.getRight() })
				input.put(side, new double[] { side.getSideStartHeight(), side.getSideEndHeight() });
		java.util.Set<String> unsettled = new java.util.HashSet<String>();
		Map<String, Integer> lastMoved = new java.util.HashMap<String, Integer>();
		// where the track crosses over or under itself: corners together there from its
		// two parts are a bridge's and the road's under it, not a zipper's seam
		double[] alongStart = segmentStarts(segments);
		List<double[]> crossings = crossings(trackContext, segments, alongStart);
		for (int attempt = 0; attempt < LEVEL_ATTEMPTS; attempt++)
		{
			boolean settled = false;
			levelled.clear();
			lastMoved.clear();
			for (int pass = 0; pass < LEVEL_PASSES; pass++)
			{
				boolean changed = false;
				Map<String, List<GameTrack.Seg>> steps = steps(trackContext);
				for (int hand = 0; hand < 2; hand++)
				{
					boolean right = hand == 1;
					int outer0 = right ? GameTrack.TR_SR : GameTrack.TR_SL, outer1 = right ? GameTrack.TR_ER : GameTrack.TR_EL;
					// each segment's side corners at its ends (segment, at its start, x, y, z),
					// and every side step's edges (to find corners partway along them)
					Map<Long, List<Object[]>> corners = new java.util.HashMap<Long, List<Object[]>>();
					Map<Long, List<float[][]>> edges = new java.util.HashMap<Long, List<float[][]>>();
					List<Object[]> all = new ArrayList<Object[]>();
					for (Segment segment : segments)
					{
						List<GameTrack.Seg> e = steps.get(segment.getName());
						if (e == null || e.isEmpty())
							continue;
						for (GameTrack.Seg m : e)
						{
							GameTrack.Seg sd = side(m, right);
							if (sd == null)
								continue;
							float[][] v = sd.vertex;
							for (float[][] edge : new float[][][] { { v[0], v[2] }, { v[1], v[3] }, { v[0], v[1] }, { v[2], v[3] } })
								for (long cell : cells(edge[0], edge[1]))
								{
									List<float[][]> list = edges.get(cell);
									if (list == null)
										edges.put(cell, list = new ArrayList<float[][]>());
									list.add(edge);
								}
						}
						GameTrack.Seg first = side(e.get(0), right), last = side(e.get(e.size() - 1), right);
						if (first == null || last == null)
							continue;
						for (boolean atStart : new boolean[] { true, false })
							all.add(new Object[] { segment, atStart, (atStart ? first : last).vertex[atStart ? outer0 : outer1] });
					}
					// the corners together: those CLOSE apart (one a side's that stops on the
					// other's barrier, at its face, isn't quite where the other's is)
					int[] root = new int[all.size()];
					for (int i = 0; i < root.length; i++)
						root[i] = i;
					Map<Long, List<Integer>> grid = new java.util.HashMap<Long, List<Integer>>();
					for (int i = 0; i < all.size(); i++)
					{
						float[] p = (float[]) all.get(i)[2];
						long gx = (long) Math.floor(p[0] / CLOSE), gy = (long) Math.floor(p[1] / CLOSE);
						for (long dx = -1; dx <= 1; dx++)
							for (long dy = -1; dy <= 1; dy++)
							{
								List<Integer> near = grid.get(((gx + dx) << 32) ^ ((gy + dy) & 0xffffffffL));
								if (near != null)
									for (int j : near)
									{
										float[] q = (float[]) all.get(j)[2];
										if (Math.hypot(p[0] - q[0], p[1] - q[1]) < CLOSE)
											root[find(root, i)] = find(root, j);
									}
							}
						long key = (gx << 32) ^ (gy & 0xffffffffL);
						List<Integer> list = grid.get(key);
						if (list == null)
							grid.put(key, list = new ArrayList<Integer>());
						list.add(i);
					}
					for (int i = 0; i < all.size(); i++)
					{
						float[] p = (float[]) all.get(find(root, i))[2];
						long key = (Math.round(p[0] / SHARED) << 32) ^ (Math.round(p[1] / SHARED) & 0xffffffffL);
						List<Object[]> list = corners.get(key);
						if (list == null)
							corners.put(key, list = new ArrayList<Object[]>());
						list.add(all.get(i));
					}
					for (Map.Entry<Long, List<Object[]>> group : corners.entrySet())
					{
						if (unsettled.contains(hand + ":" + group.getKey()))
							continue;
						List<Object[]> list = group.getValue();
						java.util.Set<Segment> sharing = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Segment, Boolean>());
						double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY, sum = 0;
						for (Object[] c : list)
						{
							sharing.add((Segment) c[0]);
							double z = ((float[]) c[2])[2];
							low = Math.min(low, z);
							high = Math.max(high, z);
							sum += z;
						}
						double target = Double.NaN;
						// how far towards the target: all the way for corners together (their
						// mean); halfway for a corner on another side's edge, whose own corners
						// can be on this one's (a zipper's nose): all the way, the two swap
						// heights each time round and never settle
						double towards = 1;
						// two or more segments' corners at one place: a zipper's seam, whose two legs
						// can be metres apart in height on a hill (Algarve's hairpins, 9 m); more
						// apart than SHARED_STEP is another part of the track, over or under
						// (where the track crosses itself, the parts over and under: TEE_STEP)
						if (sharing.size() >= 2 && high - low >= LEVEL
							&& high - low < (high - low >= TEE_STEP && atCrossing(sharing, segments, alongStart, crossings) ? TEE_STEP : SHARED_STEP))
							target = sum / list.size();
						else
						{
							// partway along another side's edge: the edge's height there
							float[] p = (float[]) list.get(0)[2];
							double nearest = Double.POSITIVE_INFINITY;
							List<float[][]> near = edges.get(cell(p[0], p[1]));
							if (near != null)
								for (float[][] edge : near)
								{
									float[] a = edge[0], b = edge[1];
									double ex = b[0] - a[0], ey = b[1] - a[1], l = ex * ex + ey * ey;
									if (l < 1e-6)
										continue;
									double u = ((p[0] - a[0]) * ex + (p[1] - a[1]) * ey) / l;
									if (u < TEE_END || u > 1 - TEE_END)
										continue;
									double off = Math.abs((p[0] - a[0]) * ey - (p[1] - a[1]) * ex) / Math.sqrt(l);
									if (off >= SHARED)
										continue;
									double z = a[2] + (b[2] - a[2]) * u, dz = Math.abs(z - (low + high) / 2);
									if (dz >= LEVEL && dz < TEE_STEP && dz < nearest)
									{
										nearest = dz;
										target = z;
										towards = TEE_TOWARDS;
									}
								}
						}
						if (Double.isNaN(target))
							continue;
						for (Object[] c : list)
						{
							Segment segment = (Segment) c[0];
							SegmentSide side = side(segment, right);
							if (!before.containsKey(side))
							{
								before.put(side, new Values(side));
								owner.put(side, segment);
							}
							boolean atStart = (Boolean) c[1];
							double h = atStart ? side.getSideStartHeight() : side.getSideEndHeight();
							double level = Math.round(((Double.isNaN(h) ? 0 : h) + (target - ((float[]) c[2])[2]) * towards) * 1000) / 1000.0;
							if (atStart)
								side.setSideStartHeight(level);
							else
								side.setSideEndHeight(level);
						}
						levelled.add(hand + ":" + group.getKey());
						lastMoved.put(hand + ":" + group.getKey(), pass);
						changed = true;
					}
				}
				if (!changed)
				{
					settled = true;
					break;
				}
			}
			// settled, or the last attempt: kept as they are now (starting again after the
			// last would undo all of it, and report it done)
			if (settled || attempt + 1 >= LEVEL_ATTEMPTS)
				break;
			// the corners still moving at the end left as they come, the rest again from the start
			for (Map.Entry<String, Integer> e : lastMoved.entrySet())
				if (e.getValue() >= LEVEL_PASSES - LEVEL_LAST)
					unsettled.add(e.getKey());
			for (Map.Entry<SegmentSide, double[]> e : input.entrySet())
			{
				e.getKey().setSideStartHeight(e.getValue()[0]);
				e.getKey().setSideEndHeight(e.getValue()[1]);
			}
		}
		count[0] = levelled.size() + joinSlopes(trackContext, segments, before, owner, joins);
		for (java.util.Map.Entry<SegmentSide, Values> e : before.entrySet())
			step.add(owner.get(e.getKey()), owner.get(e.getKey()).getRight() == e.getKey(), e.getValue());
		return before.isEmpty() ? null : step;
	}

	/**
	 * CSR, experimental: makes the sides on each hand meet across every segment join
	 * again (joinSlopes), after the steps that change the sides' widths or heights once
	 * the shared corners were levelled (levelSharedCorners): the curbs' and borders'
	 * ends tapered, a side capped at its curve's center.
	 *
	 * @param trackContext the track
	 * @param count gets how many joins were given one slope that weren't in joins yet
	 * @param joins the joins given one slope so far (see joinSet), this one's added
	 * @return the undo step, or null when none moved
	 */
	public static UndoInterface joinSideSlopes(TrackContext trackContext, int[] count, java.util.Set<SegmentSide> joins)
	{
		count[0] = 0;
		if (!trackContext.getVariableBorderWidth())
			return null;
		SegmentVector segments = trackContext.getTrackData().getSegments();
		Values.Step step = new Values.Step(segments, "giving the sides one slope where they meet");
		java.util.Map<SegmentSide, Values> before = new java.util.LinkedHashMap<SegmentSide, Values>();
		java.util.Map<SegmentSide, Segment> owner = new java.util.HashMap<SegmentSide, Segment>();
		count[0] = joinSlopes(trackContext, segments, before, owner, joins);
		for (java.util.Map.Entry<SegmentSide, Values> e : before.entrySet())
			step.add(owner.get(e.getKey()), owner.get(e.getKey()).getRight() == e.getKey(), e.getValue());
		return before.isEmpty() ? null : step;
	}

	/**
	 * A set for the joins levelSharedCorners and joinSideSlopes give one slope, so the
	 * import counts each once.
	 *
	 * @return an empty set, of each join by the side starting there, as itself
	 */
	public static java.util.Set<SegmentSide> joinSet()
	{
		return java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<SegmentSide, Boolean>());
	}

	/**
	 * Makes the sides on each hand meet across every segment join: each side is one
	 * flat strip from its inner edge to its outer corner, so two sides meeting at a join
	 * only meet if their cross sections there are one line out to the narrower one's
	 * edge. With the inner edges one (the borders as wide and as high), that's one
	 * slope across: the outer corner's rise above the inner edge over the side's width.
	 * Where the outer corners aren't one (the barrier the sides follow steps out or in:
	 * two tire walls end to end, a wall carried on further out) each took the ground's
	 * height at its own place, or was levelled with the other to one height at two
	 * widths, and the two slopes differ: a crack between the sides open to the sky,
	 * deepest at the narrower one's edge. Each such join gets one slope, the two sides'
	 * heights there from it (rise = slope x width): halfway between theirs, or the one
	 * of a corner other sides share too, which keeps its height (a zipper's seam). Not
	 * where both corners are shared, nor where a corner would move more than
	 * JOIN_SLOPE_MOVE: the ground really steps that much there, and the border or the
	 * barrier has to change (the checker says so). Their heights there aren't rounded
	 * to the millimetre, and slopes that differ by JOIN_SLOPE_SAME or more at the
	 * narrower one's edge are made one: a crack of a millimetre or two already shows
	 * as a dotted line along the join. Less is left: the corners are measured in the
	 * floats the track is built in (as the game builds it), whose rounding alone
	 * parts slopes made one by a few hundredths of a millimetre, so making them one
	 * again would move them each time.
	 *
	 * @param trackContext the track
	 * @param segments its segments
	 * @param before gets each side's values before it changed it, for the undo step
	 * @param owner gets the segment of each side it changed
	 * @param joins the joins given one slope so far, each by the side starting there;
	 *        those this one gives one are added
	 * @return how many joins were given one slope that weren't in joins yet
	 */
	private static int joinSlopes(TrackContext trackContext, SegmentVector segments, Map<SegmentSide, Values> before, Map<SegmentSide, Segment> owner,
		java.util.Set<SegmentSide> joins)
	{
		int n = segments.size(), moved = 0;
		if (n < 2)
			return 0;
		Map<String, List<GameTrack.Seg>> steps = steps(trackContext);
		// every side's outer corners at its segment's ends: a corner near another's that
		// isn't its join's other one is shared, and stays
		List<float[]> corners = new ArrayList<float[]>();
		for (Segment segment : segments)
		{
			List<GameTrack.Seg> e = steps.get(segment.getName());
			if (e == null || e.isEmpty())
				continue;
			for (boolean right : new boolean[] { false, true })
			{
				GameTrack.Seg first = side(e.get(0), right), last = side(e.get(e.size() - 1), right);
				if (first != null && last != null)
				{
					corners.add(outer(first, right, true));
					corners.add(outer(last, right, false));
				}
			}
		}
		for (int s = 0; s < n; s++)
			for (boolean right : new boolean[] { false, true })
			{
				Segment a = segments.get((s + n - 1) % n), b = segments.get(s);
				List<GameTrack.Seg> ea = steps.get(a.getName()), eb = steps.get(b.getName());
				if (a == b || ea == null || eb == null || ea.isEmpty() || eb.isEmpty())
					continue;
				GameTrack.Seg ga = side(ea.get(ea.size() - 1), right), gb = side(eb.get(0), right);
				SegmentSide sa = side(a, right), sb = side(b, right);
				double ha = sa.getSideEndHeight(), hb = sb.getSideStartHeight();
				if (ga == null || gb == null || Double.isNaN(ha) || Double.isNaN(hb))
					continue;
				float[] outA = outer(ga, right, false), outB = outer(gb, right, true);
				float[] inA = ga.vertex[right ? GameTrack.TR_EL : GameTrack.TR_ER], inB = gb.vertex[right ? GameTrack.TR_SL : GameTrack.TR_SR];
				// (one inner edge: the borders meet as wide and as high; else the crack is
				// the border's, which has to taper to the one beside it)
				if (Math.hypot(inA[0] - inB[0], inA[1] - inB[1]) > SHARED || Math.abs(inA[2] - inB[2]) > LEVEL)
					continue;
				double wa = Math.hypot(outA[0] - inA[0], outA[1] - inA[1]), wb = Math.hypot(outB[0] - inB[0], outB[1] - inB[1]);
				if (!(wa > 0.1) || !(wb > 0.1) || Math.abs(wa - wb) < SAME_WIDTH && Math.hypot(outA[0] - outB[0], outA[1] - outB[1]) <= SHARED)
					continue;
				double slopeA = (outA[2] - inA[2]) / wa, slopeB = (outB[2] - inB[2]) / wb;
				// (the crack at the narrower one's edge: none, as near as the floats go)
				if (Math.abs(slopeA - slopeB) * Math.min(wa, wb) < JOIN_SLOPE_SAME)
					continue;
				boolean sharedA = false, sharedB = false;
				for (float[] c : corners)
				{
					if (c == outA || c == outB)
						continue;
					sharedA |= Math.hypot(c[0] - outA[0], c[1] - outA[1]) < CLOSE;
					sharedB |= Math.hypot(c[0] - outB[0], c[1] - outB[1]) < CLOSE;
				}
				if (sharedA && sharedB)
					continue;
				double slope = sharedA ? slopeA : sharedB ? slopeB : (slopeA + slopeB) / 2;
				double moveA = (slope - slopeA) * wa, moveB = (slope - slopeB) * wb;
				if (Math.abs(moveA) > JOIN_SLOPE_MOVE || Math.abs(moveB) > JOIN_SLOPE_MOVE)
					continue;
				boolean joined = false;
				for (int k = 0; k < 2; k++)
				{
					double move = k == 0 ? moveA : moveB;
					// (a shared corner's side keeps its slope: it doesn't move)
					if (move == 0)
						continue;
					SegmentSide side = k == 0 ? sa : sb;
					if (!before.containsKey(side))
					{
						before.put(side, new Values(side));
						owner.put(side, k == 0 ? a : b);
					}
					if (k == 0)
						side.setSideEndHeight(ha + move);
					else
						side.setSideStartHeight(hb + move);
					joined = true;
				}
				if (joined && joins.add(sb))
					moved++;
			}
		return moved;
	}

	/** the most a side's corner moves for its join's two sides to slope as one across, m (joinSlopes) */
	private static final double	JOIN_SLOPE_MOVE	= 0.25;
	/**
	 * how far apart two sides at a join may be at the narrower one's edge and be one
	 * slope, m (joinSlopes): well past what the floats' rounding parts them by (a few
	 * hundredths of a millimetre at Algarve), and under what the checker reports (a
	 * millimetre, TrackChecker.SIDE_CRACK_EXPERIMENTAL)
	 */
	private static final double	JOIN_SLOPE_SAME	= 0.0005;

	private static int find(int[] root, int i)
	{
		while (root[i] != i)
			i = root[i] = root[root[i]];
		return i;
	}

	/**
	 * how near two sides' corners are to be one corner and get one height, m: a side
	 * stopping on another's barrier, at its face, and the corners at a hairpin zipper's
	 * nose, where the two legs' lines meet within half a metre of each other (Algarve's
	 * left hairpin: 0.3 to 0.5 m apart, 1.5 m apart in height)
	 */
	private static final double	CLOSE	= 0.6;

	/** how far apart along the lap two overlapping pieces of road have to be to be the track crossing itself, m */
	private static final double	CROSS_APART	= 100;
	/** how far along the lap from where its road crosses a segment can be and be that part of the crossing, m */
	private static final double	CROSS_NEAR	= 60;

	/**
	 * @param alongStart where each segment starts along the lap, and the lap's length (segmentStarts)
	 * @return where the track crosses over or under itself: for each pair of road steps
	 *         that overlap seen from above, more than CROSS_APART apart along the lap,
	 *         how far along the lap each is, m
	 */
	private static List<double[]> crossings(TrackContext trackContext, SegmentVector segments, double[] alongStart)
	{
		List<double[]> found = new ArrayList<double[]>();
		GameTrack track;
		try
		{
			track = GameTrack.build(trackContext);
		}
		catch (RuntimeException e)
		{
			return found;
		}
		if (track == null)
			return found;
		Map<String, Integer> index = new HashMap<String, Integer>();
		for (int i = 0; i < segments.size(); i++)
			index.put(segments.get(i).getName(), i);
		// each road step: its outline seen from above, and how far along the lap it is
		List<double[][]> quads = new ArrayList<double[][]>();
		List<Double> along = new ArrayList<Double>();
		Map<String, int[]> counts = new HashMap<String, int[]>();
		for (GameTrack.Seg m : track.segs)
		{
			int[] c = counts.get(m.name);
			if (c == null)
				counts.put(m.name, c = new int[1]);
			c[0]++;
		}
		Map<String, int[]> seen = new HashMap<String, int[]>();
		for (GameTrack.Seg m : track.segs)
		{
			Integer i = index.get(m.name);
			if (i == null)
				continue;
			int[] k = seen.get(m.name);
			if (k == null)
				seen.put(m.name, k = new int[1]);
			double f = (k[0]++ + 0.5) / counts.get(m.name)[0];
			float[][] v = m.vertex;
			double[][] q = { { v[GameTrack.TR_SL][0], v[GameTrack.TR_SL][1] }, { v[GameTrack.TR_SR][0], v[GameTrack.TR_SR][1] },
				{ v[GameTrack.TR_ER][0], v[GameTrack.TR_ER][1] }, { v[GameTrack.TR_EL][0], v[GameTrack.TR_EL][1] } };
			boolean finite = true;
			for (double[] p : q)
				finite &= Double.isFinite(p[0]) && Double.isFinite(p[1]);
			if (!finite)
				continue;
			quads.add(q);
			along.add(alongStart[i] + f * (alongStart[i + 1] - alongStart[i]));
		}
		double lap = alongStart[alongStart.length - 1];
		final double cell = 10;
		Map<Long, List<Integer>> grid = new HashMap<Long, List<Integer>>();
		for (int a = 0; a < quads.size(); a++)
		{
			double[][] q = quads.get(a);
			double x0 = Double.POSITIVE_INFINITY, x1 = Double.NEGATIVE_INFINITY, y0 = Double.POSITIVE_INFINITY, y1 = Double.NEGATIVE_INFINITY;
			for (double[] p : q)
			{
				x0 = Math.min(x0, p[0]);
				x1 = Math.max(x1, p[0]);
				y0 = Math.min(y0, p[1]);
				y1 = Math.max(y1, p[1]);
			}
			if (x1 - x0 > 500 || y1 - y0 > 500)
				continue;
			java.util.Set<Integer> checked = new java.util.HashSet<Integer>();
			for (long gx = (long) Math.floor(x0 / cell); gx <= (long) Math.floor(x1 / cell); gx++)
				for (long gy = (long) Math.floor(y0 / cell); gy <= (long) Math.floor(y1 / cell); gy++)
				{
					long key = (gx << 32) ^ (gy & 0xffffffffL);
					List<Integer> list = grid.get(key);
					if (list == null)
						grid.put(key, list = new ArrayList<Integer>());
					for (int b : list)
					{
						if (!checked.add(b))
							continue;
						double apart = Math.abs(along.get(a) - along.get(b));
						apart = Math.min(apart, lap - apart);
						if (apart > CROSS_APART && overlap(q, quads.get(b)))
							found.add(new double[] { along.get(a), along.get(b) });
					}
					list.add(a);
				}
		}
		return found;
	}

	/** @return whether two convex outlines overlap seen from above (more than touching) */
	private static boolean overlap(double[][] p, double[][] q)
	{
		for (int i = 0; i < p.length; i++)
			for (int j = 0; j < q.length; j++)
				if (edgesCross(p[i], p[(i + 1) % p.length], q[j], q[(j + 1) % q.length]))
					return true;
		return inside(p[0], q) || inside(q[0], p);
	}

	private static boolean edgesCross(double[] a, double[] b, double[] c, double[] d)
	{
		double d1 = side(c, d, a), d2 = side(c, d, b), d3 = side(a, b, c), d4 = side(a, b, d);
		return (d1 > 0 && d2 < 0 || d1 < 0 && d2 > 0) && (d3 > 0 && d4 < 0 || d3 < 0 && d4 > 0);
	}

	private static double side(double[] a, double[] b, double[] p)
	{
		return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]);
	}

	/** @return whether a point is strictly inside a convex outline (either way round) */
	private static boolean inside(double[] p, double[][] q)
	{
		boolean pos = false, neg = false;
		for (int i = 0; i < q.length; i++)
		{
			double s = side(q[i], q[(i + 1) % q.length], p);
			if (s >= 0)
				pos = true;
			if (s <= 0)
				neg = true;
		}
		return pos != neg;
	}

	/**
	 * @return whether segments sharing corners are the two parts of a crossing (one
	 *         within CROSS_NEAR along the lap of each part's road there)
	 */
	private static boolean atCrossing(java.util.Set<Segment> sharing, SegmentVector segments, double[] alongStart, List<double[]> crossings)
	{
		if (crossings.isEmpty())
			return false;
		double lap = alongStart[alongStart.length - 1];
		for (double[] c : crossings)
		{
			boolean a = false, b = false;
			for (Segment s : sharing)
			{
				int i = segments.indexOf(s);
				if (i < 0)
					continue;
				a |= lapDistance(alongStart[i], alongStart[i + 1], c[0], lap) <= CROSS_NEAR;
				b |= lapDistance(alongStart[i], alongStart[i + 1], c[1], lap) <= CROSS_NEAR;
			}
			if (a && b)
				return true;
		}
		return false;
	}

	/** @return how far along the lap a point is from a stretch of it (0 inside it), m */
	private static double lapDistance(double from, double to, double at, double lap)
	{
		if (at >= from && at <= to)
			return 0;
		double d = Math.min(Math.abs(at - from), Math.abs(at - to));
		return Math.min(d, Math.min(Math.abs(at + lap - to), Math.abs(from + lap - at)));
	}

	/** the grid cells, CELL apart, a line from a to b passes over (by its box) */
	private static List<Long> cells(float[] a, float[] b)
	{
		List<Long> list = new ArrayList<Long>();
		for (long i = (long) Math.floor(Math.min(a[0], b[0]) / CELL) - 1; i <= (long) Math.floor(Math.max(a[0], b[0]) / CELL) + 1; i++)
			for (long j = (long) Math.floor(Math.min(a[1], b[1]) / CELL) - 1; j <= (long) Math.floor(Math.max(a[1], b[1]) / CELL) + 1; j++)
				list.add((i << 32) ^ (j & 0xffffffffL));
		return list;
	}

	private static long cell(double x, double y)
	{
		return ((long) Math.floor(x / CELL) << 32) ^ ((long) Math.floor(y / CELL) & 0xffffffffL);
	}

	/** how near corners are to be one (they're built from the same widths), and to be on an edge, m */
	private static final double	SHARED			= 0.02;
	/** how far apart heights may be and still be level, m */
	private static final double	LEVEL			= 0.005;
	/** how far from an edge's ends a corner has to be to be partway along it (a share of the edge) */
	private static final double	TEE_END			= 0.01;
	/** a step at least this high where a corner is partway along another side's edge is another part of the track, over or under, m */
	private static final double	TEE_STEP		= 3;
	/**
	 * a step at least this high between corners at one place is another part of the
	 * track, over or under, m: a zipper's seam joins legs that climb apart, and two
	 * parts of the track crossing don't put their corners at one place
	 */
	private static final double	SHARED_STEP		= 20;
	/** how many times levelSharedCorners starts again, leaving out the corners that didn't settle */
	private static final int	LEVEL_ATTEMPTS	= 3;
	/** a corner that moved in the last this many times round didn't settle */
	private static final int	LEVEL_LAST		= 4;
	/** how far a corner on another side's edge moves towards its height each time round (see levelSharedCorners) */
	private static final double	TEE_TOWARDS		= 0.5;
	/**
	 * how many times the corners are levelled at most: corners on each other's edges
	 * (a zipper's nose) settle a little more each time, and they're levelled till they
	 * have, so importing again doesn't level them further
	 */
	private static final int	LEVEL_PASSES	= 40;
	/** the grid's cells for finding edges, m */
	private static final double	CELL			= 5;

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
			double length = SegmentSplitter.drivenLength(trackContext, r.segment);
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
		float[] outer = outer(s, right, atStart);
		return ground == null ? Double.NaN : ground.height(outer[0], outer[1]) - outer[2];
	}

	/** @return a side step's outer corner at its start or end: x, y, z */
	private static float[] outer(GameTrack.Seg s, boolean right, boolean atStart)
	{
		return s.vertex[right ? (atStart ? GameTrack.TR_SR : GameTrack.TR_ER) : (atStart ? GameTrack.TR_SL : GameTrack.TR_EL)];
	}

	/** @return a seam's corner, by where it is to a centimetre */
	private static long cornerKey(float[] p)
	{
		return Math.round(p[0] * 100.0) * 1000003L ^ Math.round(p[1] * 100.0);
	}

	/** how far along the side the rise at a seam's corner is taken from, at most, m */
	private static final double	RISE_REACH	= 150;
	/** a side end narrower than this gives no rise (its rise per metre isn't known well), m */
	private static final double	RISE_WIDTH	= 2;

	/**
	 * @return for each hand (0 left, 1 right), at the sides' ends whose heights are
	 *         known (found): how far along the lap the end is, and how far its corner
	 *         rises above the side's tilt there per metre out from the road (its side
	 *         height over its width), in order along the lap
	 */
	@SuppressWarnings("unchecked")
	private static List<double[]>[] rises(List<SideRef> sides, Map<String, List<GameTrack.Seg>> steps, double[][] found)
	{
		List<double[]>[] rises = new List[] { new ArrayList<double[]>(), new ArrayList<double[]>() };
		for (int i = 0; i < sides.size(); i++)
		{
			SideRef r = sides.get(i);
			List<GameTrack.Seg> e = steps.get(r.segment.getName());
			if (e == null)
				continue;
			GameTrack.Seg first = side(e.get(0), r.right), last = side(e.get(e.size() - 1), r.right);
			if (first == null || last == null)
				continue;
			double ws = GameTrack.width(first, 0), we = GameTrack.width(last, endOf(last));
			if (!Double.isNaN(found[i][0]) && ws >= RISE_WIDTH)
				rises[r.right ? 1 : 0].add(new double[] { e.get(0).lgfromstart, found[i][0] / ws });
			if (!Double.isNaN(found[i][1]) && we >= RISE_WIDTH)
				rises[r.right ? 1 : 0].add(new double[] { e.get(e.size() - 1).lgfromstart + e.get(e.size() - 1).length, found[i][1] / we });
		}
		for (List<double[]> list : rises)
			list.sort((x, y) -> Double.compare(x[0], y[0]));
		return rises;
	}

	/**
	 * @return how far above its tilt a side's corner is to be, along away on the lap and
	 *         width out from the road: the rise per metre of the nearest known corners
	 *         either way along the side (within RISE_REACH), in between by how far each
	 *         is, times the width. NaN when there's none near.
	 */
	private static double riseAt(List<double[]> rises, double along, double lap, double width)
	{
		double[] before = null, after = null;
		double db = Double.POSITIVE_INFINITY, da = Double.POSITIVE_INFINITY;
		for (double[] r : rises)
		{
			// how far before and after along the lap (round past its start)
			double back = along - r[0], ahead = r[0] - along;
			if (lap > 0)
			{
				back = ((back % lap) + lap) % lap;
				ahead = ((ahead % lap) + lap) % lap;
			}
			if (back < db)
			{
				db = back;
				before = r;
			}
			if (ahead < da)
			{
				da = ahead;
				after = r;
			}
		}
		boolean b = before != null && db <= RISE_REACH, a = after != null && da <= RISE_REACH;
		double rise;
		if (b && a)
			rise = db + da > 0 ? before[1] + (after[1] - before[1]) * db / (db + da) : before[1];
		else if (b)
			rise = before[1];
		else if (a)
			rise = after[1];
		else
			return Double.NaN;
		return rise * width;
	}

	/** @return toStart at a step's end: its length on a straight, its arc in a turn */
	private static float endOf(GameTrack.Seg s)
	{
		return s.type == GameTrack.TR_STR ? s.length : s.arc;
	}

	/** @return how long the lap is along the track's middle, m */
	private static double lapLength(TrackContext trackContext)
	{
		double[] starts = segmentStarts(trackContext.getTrackData().getSegments());
		return starts[starts.length - 1];
	}

	/** @return how far above it a zipped side's corner is to be as high as the legs' corners there are on average (NaN: none known) */
	private static double aboveSeam(GameTrack.Seg s, boolean right, boolean atStart, Map<Long, double[]> corners)
	{
		float[] outer = outer(s, right, atStart);
		double[] sum = corners.get(cornerKey(outer));
		return sum == null || sum[1] < 2 ? Double.NaN : sum[0] / sum[1] - outer[2];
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
			if (plan.filled[hand] > 0)
				s.append(String.format(Locale.US, "  %d segments, %.0f m, are a short hole in a barrier: an invisible barrier across it, not out to another part of the track's.\n",
					plan.filled[hand], plan.filledLength[hand]));
			if (plan.beyond[hand] >= 20)
				s.append(String.format(Locale.US, "  %.0f m of it has a barrier a little further out than %.0f m: raise \"Barriers up to\" to follow it.\n",
					plan.beyond[hand], plan.maxDistance));
		}
		if (!plan.accessGaps.isEmpty())
		{
			// once the segments end there, those lined up and how far their ends move;
			// till then, those found and how far along the track
			double moved = plan.accessMoved;
			if (plan.accessLined == 0)
				for (AccessGap g : plan.accessGaps)
					moved = Math.max(moved, Math.max(g.movedBefore, g.movedAfter));
			s.append(String.format(Locale.US, "%d access gaps lined up: the barrier before ends and the next starts on one line across the track, each end moved up to %.2f m.\n",
				plan.accessLined > 0 ? plan.accessLined : plan.accessGaps.size(), moved));
		}
		if (plan.shared[0] + plan.shared[1] > 0)
			s.append(String.format(Locale.US, "%d segment sides, %.0f m, follow a barrier another part of the track follows too: it's built once,"
				+ " by the part first along the lap, and these sides have an invisible barrier there.\n", plan.shared[0] + plan.shared[1],
				plan.sharedLength[0] + plan.sharedLength[1]));
		if (plan.yours > 0 || !plan.invisibleBridges.isEmpty())
			s.append(String.format(Locale.US, "Invisible barriers: %d of yours, %d the editor added across gaps between barriers' ends"
				+ " (shown with OpenStreetMap's barriers in the 2D view, where they can be drawn, moved and deleted).\n", plan.yours,
				plan.invisibleBridges.size()));
		if (plan.pitSide != null)
			s.append("The " + plan.pitSide + " side from the pit entry to the pit exit is left as it is: the pit lane is there.\n");
		int curving = 0;
		for (Change c : plan.changes)
			curving += c.spline ? 1 : 0;
		s.append(curving == 0 ? "The sides' widths follow the barriers, straight between segment ends."
			: "The sides' widths follow the barriers: " + curving + " curve with theirs between segment ends (their slopes at the ends set the curve),"
				+ " the others are straight.");
		return s.toString();
	}

	/** A side's values before and after, kept by segment, as undo and redo set them back. */
	static final class Values
	{
		final String		style, surface, edgeMode;
		final double		start, end, height, barrierWidth;
		final double		sideStart, sideEnd, startTangent, endTangent;
		final boolean		locked;
		/** the border (taken away in front of a barrier on the track's edge) */
		final double		borderWidth, borderStart, borderEnd;
		final List<BorderStrip>	strips;

		Values(SegmentSide side)
		{
			borderWidth = side.getBorderWidth();
			borderStart = side.getBorderStartWidth();
			borderEnd = side.getBorderEndWidth();
			strips = new ArrayList<BorderStrip>(side.getBorderStrips());
			locked = side.isBarrierLocked();
			edgeMode = side.getSideEdgeMode();
			startTangent = side.getSideStartTangent();
			endTangent = side.getSideEndTangent();
			sideStart = side.getSideStartHeight();
			sideEnd = side.getSideEndHeight();
			style = side.getBarrierStyle();
			surface = side.getBarrierSurface();
			start = side.getSideStartWidth();
			end = side.getSideEndWidth();
			height = side.getBarrierHeight();
			barrierWidth = side.getBarrierWidth();
		}

		void set(SegmentSide side)
		{
			side.setBorderWidth(borderWidth);
			side.setBorderStartWidth(borderStart);
			side.setBorderEndWidth(borderEnd);
			side.setBorderStrips(strips);
			side.setBarrierStyle(style);
			side.setBarrierSurface(surface);
			side.setSideStartWidth(start);
			side.setSideEndWidth(end);
			side.setBarrierHeight(height);
			side.setBarrierWidth(barrierWidth);
			side.setSideStartHeight(sideStart);
			side.setSideEndHeight(sideEnd);
			side.setBarrierLocked(locked);
			side.setSideEdgeMode(edgeMode);
			side.setSideStartTangent(startTangent);
			side.setSideEndTangent(endTangent);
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
			/** the surfaces made for the sides (GeneratedSurfaces), the textures written for them, and the track they're in */
			private final List<Surface>		made	= new ArrayList<Surface>();
			private final List<String>		written	= new ArrayList<String>();
			private TrackContext			trackContext;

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

			/**
			 * Surfaces made for the sides (GeneratedSurfaces.ensure), and the textures
			 * written for them in the track's folder: undo takes them out of the track (and
			 * the folder) again, once no side of the step uses them, and redo puts them back.
			 */
			void made(TrackContext trackContext, List<Surface> surfaces, List<String> textures)
			{
				this.trackContext = trackContext;
				made.addAll(surfaces);
				written.addAll(textures);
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
				if (made.isEmpty())
					return;
				// the surfaces made for them, which none of them uses now
				java.util.Vector<Surface> surfaces = trackContext.getTrackData().getSurfaces();
				for (int i = made.size() - 1; i >= 0; i--)
					for (int k = surfaces.size() - 1; k >= 0; k--)
						if (surfaces.get(k) == made.get(i))
							surfaces.remove(k);
				// and the textures written for them, where no surface the track has uses one
				String path = utils.Properties.getInstance().getPath();
				for (String texture : written)
				{
					boolean used = false;
					for (Surface s : surfaces)
						used |= texture.equals(s.getTextureName());
					if (!used && path != null)
						new java.io.File(path, texture).delete();
				}
			}

			@Override
			public void redo()
			{
				// the surfaces made for the sides first, as when they were made, and their
				// textures where the track's folder hasn't them
				String path = utils.Properties.getInstance().getPath();
				for (Surface surface : made)
				{
					if (GeneratedSurfaces.find(trackContext.getTrackData().getSurfaces(), surface.getName()) == null)
						trackContext.getTrackData().getSurfaces().add(surface);
					if (path != null)
						GeneratedSurfaces.rewrite(trackContext, path, surface);
				}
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
