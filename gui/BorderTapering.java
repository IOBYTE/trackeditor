package gui;

import java.util.List;
import java.util.Map;

import gui.view.SegmentSplitter;
import utils.circuit.RoadSurface;
import utils.circuit.Segment;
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
	 * @param undo gets an undo step for each split and one for the tapers
	 * @return how many sides were split, and how many tapered: { splits, tapers }
	 */
	public static int[] apply(EditorFrame editorFrame, UndoGroup undo)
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
					double length = SegmentSplitter.formulaLength(shape);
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
			editorFrame.refresh();
		}
		int[] count = new int[1];
		undo.add(RoadSurface.applyBorderTapers(editorFrame, count));
		return new int[] { splits, count[0] };
	}
}
