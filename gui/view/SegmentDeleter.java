package gui.view;

import utils.SegmentVector;
import utils.TrackData;
import utils.check.TrackContext;
import utils.circuit.Segment;
import utils.undo.UndoDeleteSegment;
import utils.undo.UndoGroup;
import utils.undo.UndoInterface;

/**
 * Deletes a segment, as the 2D view's Delete does. The segment after it keeps its
 * look and where it ends (Segment.keep), so only the deleted segment's part of the
 * track changes. The pit and camera references to the deleted segment then name the
 * segment after it on the lap, which takes its place (the first, when it was the
 * last), so none names a segment that's gone.
 */
public class SegmentDeleter
{
	/** Not made: everything in it is static */
	private SegmentDeleter()
	{
	}

	/**
	 * Deletes the segment. When the segment after it can't be made to keep its look
	 * (an exception), the segment is put back, the one after as it was, and the
	 * exception passed on.
	 *
	 * @param context the track
	 * @param segment the segment to delete
	 * @return the undo step for it (the caller adds it), or null when the segment
	 *         isn't in the track
	 */
	public static UndoInterface delete(TrackContext context, Segment segment)
	{
		SegmentVector data = context.getTrackData().getSegments();
		int pos = data.indexOf(segment);
		if (pos < 0)
			return null;
		Segment next = pos + 1 < data.size() ? data.get(pos + 1) : null;
		Segment.Carried carried = null;
		if (next != null)
		{
			context.getTrackData().calculateSegmentValues(context);
			carried = next.getCarried(context);
		}
		UndoDeleteSegment undo = new UndoDeleteSegment(context, segment, next);
		data.remove(pos);
		try
		{
			if (next != null)
			{
				context.getTrackData().calculateSegmentValues(context);
				next.keep(context, carried);
				undo.nextChanged();
			}
		}
		catch (RuntimeException e)
		{
			undo.undo();
			throw e;
		}

		// the references to it: they'd name a segment that's gone
		Segment after = next != null ? next : data.isEmpty() ? null : data.get(0);
		final String name = segment.getName();
		if (after == null || name == null || name.equals(after.getName()))
			return undo;
		final String to = after.getName();
		final TrackData.SegmentReferences references = context.getTrackData().findSegmentReferences(name);
		if (references.isEmpty())
			return undo;
		references.rename(to);
		UndoGroup group = new UndoGroup();
		group.add(undo);
		group.add(new UndoInterface()
		{
			public void undo()
			{
				references.rename(name);
			}

			public void redo()
			{
				references.rename(to);
			}
		});
		return group;
	}
}
