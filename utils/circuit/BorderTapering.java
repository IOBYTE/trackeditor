package utils.circuit;

import java.util.List;
import java.util.Map;

import utils.check.TrackContext;
import utils.undo.UndoGroup;

/**
 * CSR, experimental: tapered border ends (see RoadSurface.borderTaperCuts). Splits a
 * short piece off each side with no border next to a curb's, a plan border's or a wall's end,
 * and gives it the border tapering to nothing, so there's no vertical gap where the
 * border ends. Used by Segment &gt; Taper border ends and by the barrier import.
 */
public final class BorderTapering
{
	private BorderTapering()
	{
	}

	/**
	 * @param editorFrame the track
	 * @param refresh works out the track's shapes again once it's split (the editor
	 *            draws it again too)
	 * @param undo gets an undo step for each split and one for the tapers
	 * @return how many sides were split, and how many tapered: { splits, tapers }
	 */
	public static int[] apply(TrackContext editorFrame, Runnable refresh, UndoGroup undo)
	{
		int splits = split(editorFrame, refresh, undo);
		int[] count = new int[1];
		undo.add(RoadSurface.applyBorderTapers(editorFrame, count));
		return new int[] { splits, count[0] };
	}

	/**
	 * Only the splits for the tapers (the barrier import splits them off before it
	 * measures the track's widths and sides, so the new ends get theirs too).
	 *
	 * @param editorFrame the track
	 * @param refresh works out the track's shapes again once it's split (the editor
	 *            draws it again too)
	 * @param undo gets an undo step for each split
	 * @return how many sides were split
	 */
	public static int split(TrackContext editorFrame, Runnable refresh, UndoGroup undo)
	{
		int splits = 0;
		Map<Segment, List<Double>> cuts = RoadSurface.borderTaperCuts(editorFrame);
		if (!cuts.isEmpty())
		{
			SegmentSplitter splitter = new SegmentSplitter(editorFrame);
			for (Map.Entry<Segment, List<Double>> e : cuts.entrySet())
			{
				Segment shape = e.getKey();
				// the furthest along first: the segment then ends at that cut, and the
				// nearer ones are still the same distance from its start
				for (double at : e.getValue())
				{
					double length = SegmentSplitter.drivenLength(editorFrame, shape);
					if (!(length > 0) || at <= 0 || at >= length)
						continue;
					Segment original = (Segment) shape.clone();
					utils.undo.NameCounters counters = new utils.undo.NameCounters();
					Segment piece = splitter.splitAtFraction(shape, at / length);
					if (piece == null)
						continue;
					undo.add(new utils.undo.UndoSplitSegment(editorFrame, shape, original, piece, counters));
					splits++;
				}
			}
			// the pieces as the file will have them (their arcs and lengths floats), so
			// what's measured on them is what importing again measures; undone with them
			if (splits > 0)
				undo.add(plugin.torcs.RoundTrip.normalizeStep(editorFrame));
			refresh.run();
		}
		return splits;
	}
}
