package utils.circuit;

import java.util.ArrayList;
import java.util.List;

import utils.SegmentVector;
import utils.check.TrackContext;
import utils.undo.UndoGroup;
import utils.undo.UndoInterface;

/**
 * One width all round (variable widths being experimental): blends the barriers a
 * tight turn brings in. A side on the inside of a curve is cut short of the curve's
 * center (TrackFitter.fitSidesToCurves on an import, BarrierSides.shortOfCenters where
 * the barriers are), so its barrier is closer to the track there than beside it, and
 * stepped out again where the curve ends. Here the sides before and after go out from
 * it in a straight ramp instead, over a length the user sets: a side that far away is
 * as it was, and none is made wider. Segments are split where the ramp ends (cuts), as
 * a side's width changes evenly along its segment.
 *
 * How far out a barrier is counts from the road's edge, across the border (a curb) and
 * the side, so a curb that starts or ends at the turn doesn't move it.
 */
public final class TightTurnBlend
{
	/** how far each side of a tight turn its barrier is blended when nothing says, m */
	public static final double	LENGTH	= 30;
	/** the furthest it can be, m */
	public static final double	MOST	= 500;
	/** a barrier that steps out less than this where the turn ends isn't blended, m */
	private static final double	STEP	= 0.1;
	/** how near a side is to the room the curve leaves it to be the one cut short, m */
	private static final double	AT_ROOM	= 0.02;
	/** how many times segments are split for the ramps, at most */
	private static final int	ROUNDS	= 3;

	private final TrackContext	context;
	private final SegmentVector	segments;
	private final int			count;
	private final double		length;
	/** for each hand (0 left, 1 right) and segment: how far out the side ends at its start and its end, from the road's edge, m */
	private final double[][]	start, end;
	/** the borders' widths there, m */
	private final double[][]	borderStart, borderEnd;
	/** whether the side was cut short of its curve's center */
	private final boolean[][]	tight;
	/** the pit lane's side, left as it is */
	private final boolean[][]	pit;

	/**
	 * @param context the track, its segments' shapes worked out
	 * @param plan the barriers' plan, for the widths its sides get, or null for the sides as they are
	 * @param length how far each side of a tight turn the barrier is blended, m
	 */
	private TightTurnBlend(TrackContext context, BarrierSides.Plan plan, double length)
	{
		this.context = context;
		this.length = length;
		segments = context.getTrackData().getSegments();
		count = segments.size();
		start = new double[2][count];
		end = new double[2][count];
		borderStart = new double[2][count];
		borderEnd = new double[2][count];
		tight = new boolean[2][count];
		pit = BarrierSides.pitSide(context, new BarrierSides.Plan());
		BarrierSides.Change[][] changes = new BarrierSides.Change[2][count];
		if (plan != null)
			for (BarrierSides.Change c : plan.changes)
			{
				int s = segments.indexOf(c.segment);
				if (s >= 0)
					changes[c.right ? 1 : 0][s] = c;
			}
		for (int hand = 0; hand < 2; hand++)
			for (int s = 0; s < count; s++)
			{
				Segment segment = segments.get(s);
				GameSides.State state = GameSides.of(segment, hand == 1, context);
				BarrierSides.Change c = changes[hand][s];
				double from = c == null || Double.isNaN(c.startWidth) ? state.sideStartWidth : c.startWidth;
				double to = c == null || Double.isNaN(c.endWidth) ? state.sideEndWidth : c.endWidth;
				borderStart[hand][s] = state.borderStartWidth;
				borderEnd[hand][s] = state.borderEndWidth;
				start[hand][s] = state.borderStartWidth + from;
				end[hand][s] = state.borderEndWidth + to;
				if (segment instanceof Curve && hand == 1 == segment.getType().equals("rgt"))
				{
					double barrier = c != null && !Double.isNaN(c.barrierWidth) ? c.barrierWidth : state.barrierWidth;
					double room = BarrierSides.roomInside(context, segment, state);
					double widest = Math.max(from, to);
					// (or left at no width, where not even its barrier fits: fitSidesToCurves)
					tight[hand][s] = c != null && c.shortOfCenter || widest >= room - Math.max(0, barrier) - AT_ROOM
						|| widest < AT_ROOM && room < mainBarrier(hand);
				}
			}
	}

	/** @return the Main Track's barrier's width on this hand, m (what an import's sides start with) */
	private double mainBarrier(int hand)
	{
		MainTrack main = context.getTrackData().getMainTrack();
		double width = (hand == 1 ? main.getRight() : main.getLeft()).getBarrierWidth();
		return width > 0 ? width : 0;
	}

	/**
	 * Goes out from each side cut short, one way along the track, bringing the sides
	 * there in to the ramp.
	 *
	 * @param way 1 on along the track, -1 back
	 * @param starts where along the track each segment starts and the lap's length last, m
	 * @param cuts gets where the ramps end, m along the track, or null
	 */
	private void ramps(int way, double[] starts, List<Double> cuts)
	{
		for (int hand = 0; hand < 2; hand++)
		{
			// the side's edge where a ramp leaves a segment, and where it meets the next
			double[] leaves = way > 0 ? end[hand] : start[hand], meets = way > 0 ? start[hand] : end[hand];
			// (once round from the lap's start, and on past it: each side as the ones before left it)
			for (int i = 0; i < count; i++)
			{
				int s = way > 0 ? i : count - 1 - i;
				if (!tight[hand][s] || pit[hand][s])
					continue;
				double from = leaves[s], gone = 0;
				int k = (s + way + count) % count;
				if (k == s || pit[hand][k] || meets[k] - from <= STEP)
					continue;
				while (gone < length && k != s && !pit[hand][k])
				{
					// (along the road: a spiral's length by the game's formula isn't how far it goes)
					double on = gone + starts[k + 1] - starts[k];
					meets[k] = ramp(from, meets[k], gone);
					leaves[k] = ramp(from, leaves[k], on);
					if (cuts != null && gone < length && on > length)
						cuts.add(way > 0 ? starts[k] + (length - gone) * (starts[k + 1] - starts[k]) / (on - gone)
							: starts[k + 1] - (length - gone) * (starts[k + 1] - starts[k]) / (on - gone));
					gone = on;
					k = (k + way + count) % count;
				}
			}
		}
	}

	/** @return how far out the side's edge is this far along a ramp from one cut short, m: no further than it was */
	private double ramp(double from, double was, double gone)
	{
		return was <= from ? was : from + (was - from) * Math.min(1, gone / length);
	}

	/**
	 * Where the ramps end, for splitting the segments there.
	 *
	 * @param context the track, its segments' shapes worked out
	 * @param plan the barriers' plan, for the widths its sides get, or null for the sides as they are
	 * @param length how far each side of a tight turn the barrier is blended, m; 0 for not at all
	 * @param starts where along the track each segment starts, and the lap's length last, m
	 * @return m along the track, largest first, none near a segment end there is (SegmentCuts.cuts)
	 */
	public static List<Double> cuts(TrackContext context, BarrierSides.Plan plan, double length, double[] starts)
	{
		List<Double> cuts = new ArrayList<Double>();
		if (!(length > 0) || context.getVariableBorderWidth())
			return cuts;
		TightTurnBlend blend = new TightTurnBlend(context, plan, length);
		blend.ramps(1, starts, cuts);
		blend.ramps(-1, starts, cuts);
		return SegmentCuts.cuts(cuts, starts, SegmentCuts.KEEP_END);
	}

	/**
	 * Gives the sides beside the tight turns the ramps' widths, their segments split
	 * already (cuts).
	 *
	 * @param context the track, its segments' shapes worked out
	 * @param length how far each side of a tight turn the barrier is blended, m; 0 for not at all
	 * @param changed gets how many sides changed (its first)
	 * @return the undo step, or null when none did
	 */
	public static UndoInterface apply(TrackContext context, double length, int[] changed)
	{
		changed[0] = 0;
		if (!(length > 0) || context.getVariableBorderWidth())
			return null;
		TightTurnBlend blend = new TightTurnBlend(context, null, length);
		double[] starts = BarrierSides.segmentStarts(blend.segments);
		blend.ramps(1, starts, null);
		blend.ramps(-1, starts, null);
		int n = blend.count;
		// (all as they are now, before any changes: a side takes what it doesn't set from the one before)
		GameSides.State[][] states = new GameSides.State[2][n];
		double[][] from = new double[2][n], to = new double[2][n];
		boolean[][] moved = new boolean[2][n];
		for (int hand = 0; hand < 2; hand++)
			for (int s = 0; s < n; s++)
			{
				GameSides.State state = states[hand][s] = GameSides.of(blend.segments.get(s), hand == 1, context);
				from[hand][s] = narrowed(blend.start[hand][s] - blend.borderStart[hand][s], state.sideStartWidth);
				to[hand][s] = narrowed(blend.end[hand][s] - blend.borderEnd[hand][s], state.sideEndWidth);
				moved[hand][s] = from[hand][s] != state.sideStartWidth || to[hand][s] != state.sideEndWidth;
				if (moved[hand][s])
					changed[0]++;
			}
		if (changed[0] == 0)
			return null;
		BarrierSides.Values.Step step = new BarrierSides.Values.Step(blend.segments, "blending the barriers beside the tight turns");
		for (int hand = 0; hand < 2; hand++)
			for (int s = 0; s < n; s++)
			{
				// one that changes, or takes its widths from one that does
				if (!moved[hand][s] && (s == 0 || !moved[hand][s - 1]))
					continue;
				Segment segment = blend.segments.get(s);
				SegmentSide side = hand == 1 ? segment.getRight() : segment.getLeft();
				step.before(segment, hand == 1);
				side.setSideStartWidth(from[hand][s]);
				side.setSideEndWidth(to[hand][s]);
				step.after(segment, hand == 1);
			}
		return step;
	}

	/** @return a side's width to a tenth of a millimeter (a curb's width beside it needn't be a whole centimeter), as it was when that's no wider than it */
	private static double narrowed(double width, double was)
	{
		return width >= was - 0.0001 ? was : Math.max(0, Math.round(width * 10000) / 10000.0);
	}

	/**
	 * Splits the segments where the ramps end and gives the sides their widths, on a
	 * track just imported (nothing of it can be undone).
	 *
	 * @param context the track
	 * @param length how far each side of a tight turn the barrier is blended, m; 0 for not at all
	 * @param startsAlong where along the data the segments start, and the lap last (TrackFitter.Result.startsAlong), or null
	 * @param shapes works out the segments' shapes
	 * @param changed gets how many sides changed, and how many segments were split
	 * @return startsAlong with the new pieces' starts
	 */
	public static double[] imported(TrackContext context, double length, double[] startsAlong, Runnable shapes, int[] changed)
	{
		changed[0] = changed[1] = 0;
		if (!(length > 0) || context.getVariableBorderWidth())
			return startsAlong;
		SegmentVector segments = context.getTrackData().getSegments();
		double[] along = startsAlong;
		shapes.run();
		for (int round = 0; round < ROUNDS; round++)
		{
			double[] starts = BarrierSides.segmentStarts(segments);
			List<Double> cuts = cuts(context, null, length, starts);
			if (cuts.isEmpty())
				break;
			int split = SegmentCuts.split(context, cuts, starts, new ArrayList<Double>(), new UndoGroup()).split;
			if (split == 0)
				break;
			changed[1] += split;
			shapes.run();
			if (along != null && along.length == starts.length)
				along = carried(along, starts, BarrierSides.segmentStarts(segments));
		}
		apply(context, length, changed);
		return along;
	}

	/** @return where the segments start along the data, for where they start along the track now, from where they both were */
	private static double[] carried(double[] data, double[] before, double[] now)
	{
		double[] on = new double[now.length];
		int s = 0;
		for (int i = 0; i < now.length; i++)
		{
			while (s + 2 < before.length && now[i] >= before[s + 1] - 0.01)
				s++;
			double span = before[s + 1] - before[s];
			on[i] = Math.abs(now[i] - before[s]) < 0.01 || span <= 0 ? data[s] : data[s] + (data[s + 1] - data[s]) * Math.min(1, (now[i] - before[s]) / span);
		}
		on[on.length - 1] = data[data.length - 1];
		return on;
	}
}
