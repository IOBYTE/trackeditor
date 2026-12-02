package utils.circuit;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import utils.SegmentVector;
import utils.check.TrackContext;
import utils.undo.UndoInterface;

/**
 * CSR, experimental: keeps barriers placed from georeferenced data (OpenStreetMap)
 * where they are. Seen from above, a barrier is as far from the center line as the
 * track's half width, the border's width and the side's width together, at each
 * end of a segment, and the game changes each of them linearly along the segment;
 * so a side whose barrier is locked (SegmentSide.barrierLocked) gets the widths
 * that keep those sums at its ends when the border or the track is made wider or
 * narrower, and its barrier stays where it is all along.
 *
 * An edit is kept to by holding the barriers before it (hold), then putting them
 * back after it (restore).
 */
public final class BarrierLock
{
	/** how far a side's width can be from the one that keeps its barrier and be left as it is, m */
	private static final double	NEAR	= 0.000005;

	private BarrierLock()
	{
	}

	/** @return whether barriers can be locked: CSR, with the experimental preference on */
	public static boolean available(TrackContext trackContext)
	{
		return trackContext.getVariableBorderWidth();
	}

	/** where the locked barriers are: each side's distances from the center line at its start and end */
	public static final class Held
	{
		private final Map<SegmentSide, double[]>	offsets	= new IdentityHashMap<SegmentSide, double[]>();
		/** every side held, whether locked or not, in any game (holdAll) */
		private boolean								all;

		/** @return the side's barrier's distances from the center line, start and end ; null when it isn't locked */
		public double[] offsets(SegmentSide side)
		{
			return offsets.get(side);
		}
	}

	/** @return where the locked barriers are now */
	public static Held hold(TrackContext trackContext)
	{
		Held held = new Held();
		SegmentVector segments = trackContext.getTrackData() == null ? null : trackContext.getTrackData().getSegments();
		if (segments == null || !available(trackContext))
			return held;
		for (boolean right : new boolean[] { false, true })
		{
			// along the segments in order: a value that isn't set is the side before's
			GameSides.State state = GameSides.first(right, trackContext);
			for (Segment segment : segments)
			{
				state = GameSides.next(state, segment, right, trackContext);
				SegmentSide side = right ? segment.getRight() : segment.getLeft();
				if (side.isBarrierLocked())
					held.offsets.put(side, offsets(trackContext, segment, right, state));
			}
		}
		return held;
	}

	/**
	 * @return where every side's barrier is now, locked or not, in any game: an edit
	 *         that changes only the borders (OpenStreetMap's curbs on a track of one
	 *         width all round) then leaves every barrier where it is, as if locked
	 */
	public static Held holdAll(TrackContext trackContext)
	{
		Held held = new Held();
		held.all = true;
		SegmentVector segments = trackContext.getTrackData() == null ? null : trackContext.getTrackData().getSegments();
		if (segments == null)
			return held;
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State state = GameSides.first(right, trackContext);
			for (Segment segment : segments)
			{
				state = GameSides.next(state, segment, right, trackContext);
				held.offsets.put(right ? segment.getRight() : segment.getLeft(), offsets(trackContext, segment, right, state));
			}
		}
		return held;
	}

	/** @return the barrier's distances from the center line at the side's start and end */
	private static double[] offsets(TrackContext trackContext, Segment segment, boolean right, GameSides.State state)
	{
		double[] halves = segment.getValidMainWidths(trackContext);
		return new double[] {
			halves[right ? 1 : 0] + state.borderStartWidth + state.sideStartWidth,
			halves[right ? 3 : 2] + state.borderEndWidth + state.sideEndWidth };
	}

	/**
	 * @return how wide the border can be at the side's start and end and keep its
	 *         barrier where it is (the side is then 0 wide there), and the track's
	 *         half width the same way: border start, border end, half width start,
	 *         half width end; null when the side isn't locked
	 */
	public static double[] limits(TrackContext trackContext, Segment segment, boolean right)
	{
		SegmentSide side = right ? segment.getRight() : segment.getLeft();
		if (!available(trackContext) || !side.isBarrierLocked())
			return null;
		GameSides.State state = GameSides.of(segment, right, trackContext);
		double[] offsets = offsets(trackContext, segment, right, state);
		double[] halves = segment.getValidMainWidths(trackContext);
		double halfStart = halves[right ? 1 : 0], halfEnd = halves[right ? 3 : 2];
		return new double[] { offsets[0] - halfStart, offsets[1] - halfEnd,
			offsets[0] - state.borderStartWidth, offsets[1] - state.borderEndWidth };
	}

	/** what restore did */
	public static final class Result
	{
		/** the undo step for the sides it changed of segments other than the one left out; null for none */
		public UndoInterface		step;
		/** the sides whose border or track now reach past their barrier: they are 0 wide there */
		public final List<String>	problems	= new ArrayList<String>();
		/** whether it changed any side */
		public boolean				changed;
	}

	/**
	 * Gives the locked sides the widths that put their barriers back where they
	 * were held, and keeps the other sides' widths as they are now: a width that
	 * isn't set is the side before's, so setting one changes the next side's
	 * unless that one gets its own.
	 *
	 * @param shown a segment whose changes have their own undo step (the segment
	 *        dialog's), left out of the one returned; null for none
	 */
	public static Result restore(TrackContext trackContext, Held held, Segment shown)
	{
		Result result = new Result();
		SegmentVector segments = trackContext.getTrackData() == null ? null : trackContext.getTrackData().getSegments();
		if (segments == null || held.offsets.isEmpty() || !held.all && !available(trackContext))
			return result;

		Step step = new Step(segments);
		for (boolean right : new boolean[] { false, true })
		{
			// the other sides' widths as the edit left them
			Map<SegmentSide, double[]> others = new IdentityHashMap<SegmentSide, double[]>();
			GameSides.State state = GameSides.first(right, trackContext);
			for (Segment segment : segments)
			{
				state = GameSides.next(state, segment, right, trackContext);
				SegmentSide side = right ? segment.getRight() : segment.getLeft();
				if (held.offsets.get(side) == null)
					others.put(side, new double[] { state.sideStartWidth, state.sideEndWidth });
			}

			// in order: a side's start width that isn't set is the one before's end
			GameSides.State before = GameSides.first(right, trackContext);
			for (Segment segment : segments)
			{
				SegmentSide side = right ? segment.getRight() : segment.getLeft();
				double[] offsets = held.offsets.get(side);
				double[] widths = others.get(side);
				state = GameSides.next(before, segment, right, trackContext);
				for (int end = 0; end < 2; end++)
				{
					double now = end == 0 ? state.sideStartWidth : state.sideEndWidth;
					double want;
					if (offsets != null)
					{
						double[] halves = segment.getValidMainWidths(trackContext);
						double half = halves[(right ? 1 : 0) + 2 * end];
						want = offsets[end] - half - (end == 0 ? state.borderStartWidth : state.borderEndWidth);
						if (want < -NEAR)
						{
							result.problems.add(segment.getName() + "'s " + (right ? "right" : "left") + " side at its "
								+ (end == 0 ? "start" : "end"));
							want = 0;
						}
					}
					else
					{
						want = widths[end];
					}
					if (Math.abs(want - now) <= NEAR)
						continue;
					if (segment != shown)
						step.before(segment, right);
					want = Math.max(0, Math.round(want * 1000000.0) / 1000000.0);
					if (end == 0)
					{
						// an end width that isn't set would follow the start: it keeps its own
						if (Double.isNaN(side.getSideEndWidth()))
							side.setSideEndWidth(state.sideEndWidth);
						side.setSideStartWidth(want);
					}
					else
					{
						side.setSideEndWidth(want);
					}
					state = GameSides.next(before, segment, right, trackContext);
					result.changed = true;
				}
				before = state;
			}
		}
		result.step = step.finish();
		return result;
	}

	/**
	 * The undo step for the sides restore changed: their values before and after.
	 * Segments are found by their uid, as other undo steps put copies in their place.
	 */
	private static final class Step implements UndoInterface
	{
		private final SegmentVector			segments;
		private final List<Object[]>		sides	= new ArrayList<Object[]>();
		private final Map<SegmentSide, Object[]>	started	= new IdentityHashMap<SegmentSide, Object[]>();

		Step(SegmentVector segments)
		{
			this.segments = segments;
		}

		@Override
		public String getDescription()
		{
			return "keeping the locked barriers where they are";
		}

		void before(Segment segment, boolean right)
		{
			SegmentSide side = right ? segment.getRight() : segment.getLeft();
			if (started.containsKey(side))
				return;
			Object[] entry = { segment.getUid(), right, side.clone(), null };
			started.put(side, entry);
			sides.add(entry);
		}

		/** @return the step, with each side as it is now after; null when there are none */
		UndoInterface finish()
		{
			if (sides.isEmpty())
				return null;
			for (Map.Entry<SegmentSide, Object[]> e : started.entrySet())
				e.getValue()[3] = e.getKey().clone();
			return this;
		}

		private void set(int which)
		{
			for (Object[] entry : sides)
			{
				long uid = (Long) entry[0];
				boolean right = (Boolean) entry[1];
				for (Segment segment : segments)
					if (segment.getUid() == uid)
					{
						(right ? segment.getRight() : segment.getLeft()).set((SegmentSide) entry[which]);
						break;
					}
			}
		}

		@Override
		public void undo()
		{
			set(2);
		}

		@Override
		public void redo()
		{
			set(3);
		}
	}
}
