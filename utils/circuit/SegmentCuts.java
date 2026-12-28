package utils.circuit;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import utils.SegmentVector;
import utils.check.TrackContext;
import utils.undo.NameCounters;
import utils.undo.UndoGroup;
import utils.undo.UndoInterface;
import utils.undo.UndoSegmentChange;
import utils.undo.UndoSplitSegment;

/**
 * Where the import of OpenStreetMap's features splits the track's segments, and the
 * splitting: where barriers end, kerbs start and end and run-offs do. It needs no
 * window (a track context is enough), so it can be run without one, as tests do.
 */
public class SegmentCuts
{
	private SegmentCuts()
	{
	}

	/** how near two ends can be and be split once, m: and how near a segment end one can be when building a just-imported track again */
	public static final double	NEAR_END		= 0.5;

	/** how near a segment end already is to where a barrier ends for that end not to be split, m (BarrierSides.STEP_NEAR) */
	public static final double	KEEP_END		= BarrierSides.STEP_NEAR;

	/**
	 * how near a segment end already is to where an OpenStreetMap feature on the
	 * road changes (RoadSurface.Plan.featureEnds: a kerb starts or ends) to be at
	 * it, m. A segment end further from it than that, within KEEP_END, is moved to
	 * it (see split), else the segment is split there: an import puts the end
	 * exactly where the feature changes. Then each import fits the road's edges to
	 * the segment ends again, moving them a little across, and a feature's outline
	 * meeting the edge at a shallow angle meets it up to a few tenths of a metre
	 * further on or back: an end that near is left where it is, so the next import
	 * leaves the segments as they are. (The ends worked out from the features, a
	 * taper's, are kept KEEP_END from a segment end.)
	 */
	public static final double	FEATURE_KEEP	= NEAR_END;

	/**
	 * @param starts where along the track each segment starts, m, and (last) the lap's length
	 * @param keep how near a segment end already is to an end for that end not to be
	 *        split, m (KEEP_END, or NEAR_END building a just-imported track again)
	 * @return where along the track segments get split, m, largest first: the
	 *         ends, one for those close together, none within keep of a segment end
	 *         already
	 */
	public static List<Double> cuts(List<Double> ends, double[] starts, double keep)
	{
		List<Double> sorted = new ArrayList<Double>(ends);
		java.util.Collections.sort(sorted);
		List<Double> cuts = new ArrayList<Double>();
		for (double a : sorted)
		{
			if (!cuts.isEmpty() && a - cuts.get(cuts.size() - 1) < Math.min(NEAR_END, keep))
				continue;
			int s = java.util.Arrays.binarySearch(starts, a);
			if (s < 0)
				s = -s - 2;
			if (s < 0 || s >= starts.length - 1)
				continue;
			if (a - starts[s] < keep || starts[s + 1] - a < keep)
				continue;
			cuts.add(a);
		}
		java.util.Collections.reverse(cuts);
		return cuts;
	}

	/**
	 * @return as cuts(List, double[], double), for where barriers end and the road's
	 *         plan's ends (kept KEEP_END from a segment end) and where its
	 *         features change (FEATURE_KEEP)
	 */
	public static List<Double> cuts(List<Double> barrierEnds, RoadSurface.Plan road, double[] starts)
	{
		List<Double> others = new ArrayList<Double>(barrierEnds);
		List<Double> features = new ArrayList<Double>();
		for (double e : road.ends)
			(road.featureEnds.contains(e) ? features : others).add(e);
		List<Double> barrier = cuts(others, starts, KEEP_END), all = new ArrayList<Double>(barrier);
		// (none too near another cut: one for both)
		for (double a : cuts(features, starts, FEATURE_KEEP))
		{
			boolean near = false;
			for (double b : barrier)
				near |= Math.abs(a - b) < FEATURE_KEEP;
			if (!near)
				all.add(a);
		}
		java.util.Collections.sort(all, java.util.Collections.reverseOrder());
		return all;
	}

	/** What split did: how many segments it split, and of those how many ends it moved (see split) */
	public static final class Result
	{
		public int	split;
		public int	moved;
	}

	/**
	 * Splits the segments at the cuts, with an undo step for each split and join.
	 * Where a cut is a feature's change near a segment end (within KEEP_END), and
	 * the segments either side are pieces of the same shape, that end is moved to
	 * it: split there, and the piece between it and the old end joined to the
	 * segment across that (SegmentJoiner), so no short segment is left; the lap's
	 * start stays, and an end this split made.
	 *
	 * @param cuts where, m along the track, largest first (see cuts)
	 * @param starts where along the track each segment starts, as the cuts were
	 *        measured (the plan they're from)
	 * @param featureEnds of the cuts, those that are a feature's change (see
	 *        FEATURE_KEEP); empty for none
	 */
	public static Result split(TrackContext trackContext, List<Double> cuts, double[] starts, Collection<Double> featureEnds, UndoGroup undo)
	{
		Result result = new Result();
		SegmentVector segments = trackContext.getTrackData().getSegments();
		SegmentSplitter splitter = new SegmentSplitter(trackContext);
		Set<Double> features = new HashSet<Double>(featureEnds);
		// from the end back, so the segments before each are still where the plan has
		// them; a segment split already ends at that cut now
		int lastSegment = -1;
		double lastCut = 0;
		for (int c = 0; c < cuts.size(); c++)
		{
			double a = cuts.get(c);
			int s = java.util.Arrays.binarySearch(starts, a);
			if (s < 0)
				s = -s - 2;
			Segment shape = segments.get(s);
			double end = s == lastSegment ? lastCut : starts[s + 1];
			double t = (a - starts[s]) / (end - starts[s]);
			int moveEnd = 0;
			if (features.contains(a))
			{
				double toStart = a - starts[s], toEnd = end - a;
				if (toEnd < KEEP_END && toEnd <= toStart && s != lastSegment && s + 1 < segments.size()
					&& SegmentJoiner.joinable(shape, segments.get(s + 1)))
					moveEnd = 1;
				else if (toStart < KEEP_END && s > 0 && SegmentJoiner.joinable(segments.get(s - 1), shape)
					&& (c + 1 >= cuts.size() || cuts.get(c + 1) < starts[s]))
					moveEnd = -1;
			}
			Segment original = (Segment) shape.clone();
			String name = shape.getName();
			NameCounters counters = new NameCounters();
			Segment piece = splitter.splitAtFraction(shape, t);
			if (piece == null)
				continue;
			undo.add(new UndoSplitSegment(trackContext, shape, original, piece, counters));
			result.split++;
			lastSegment = s;
			lastCut = a;
			if (moveEnd > 0)
			{
				// the piece from the feature to the old end joins the segment after
				Segment next = segments.get(s + 2);
				UndoInterface join = SegmentJoiner.join(trackContext, piece, next.getName());
				if (join != null)
				{
					undo.add(join);
					result.moved++;
				}
			}
			else if (moveEnd < 0)
			{
				// the piece from the old end to the feature joins the segment before, which
				// keeps its name; the piece after takes this one's
				Segment previous = segments.get(s - 1);
				UndoInterface join = SegmentJoiner.join(trackContext, previous, previous.getName());
				if (join != null)
				{
					undo.add(join);
					UndoSegmentChange rename = new UndoSegmentChange(trackContext, piece);
					// undoing gives the name back to the segment it was taken from, so the pit
					// and camera references to it stay as they are: only those to the piece's
					// own name follow the rename back (there are none)
					rename.startRename(piece.getName()).to(name);
					piece.setName(name);
					undo.add(rename);
					result.moved++;
					// the joined segment is where the one before was, and ends at the feature
					lastSegment = s - 1;
				}
			}
		}
		if (result.split > 0)
			// the pieces as the file will have them (their arcs and lengths floats), so
			// what's measured on them is what importing again measures; undone with them
			undo.add(plugin.torcs.RoundTrip.normalizeStep(trackContext));
		return result;
	}
}
