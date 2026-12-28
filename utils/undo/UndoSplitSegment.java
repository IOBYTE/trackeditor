package utils.undo;

import utils.check.TrackContext;

import utils.SegmentVector;
import utils.circuit.Segment;

/**
 * The undo step for splitting a segment in two (SegmentSplitter.splitAtFraction):
 * the segment, shortened to the first piece, stays where it was, and the second
 * piece is inserted after it with a new name.
 */
public class UndoSplitSegment implements UndoInterface
{
	/** @return what undoing it undoes, for the Undo and Redo buttons' tooltips */
	@Override
	public String getDescription()
	{
		return "splitting " + original.getName();
	}

	/** the track the segment is in */
	private TrackContext	editorFrame		= null;

	/** a clone of the segment before the split: what undo puts back */
	private Segment		original;
	/** a clone of the first piece: what redo puts back */
	private Segment		changedState;
	/** where the segment is in the track's segments */
	private int			changedPos;

	/** the second piece while it's in the track: what undo takes out; null once undone */
	private Segment		added;
	/** the second piece once undone: what redo inserts again; null while it's in the track */
	private Segment		redo;
	/** where the second piece is in the track's segments */
	private int			addedPos;

	/** the name counters before the second piece was named: what undo puts back */
	private NameCounters	countersBefore;
	/** the name counters as they were when it was undone: what redo puts back */
	private NameCounters	countersAfter;

	/**
	 * Called after the split.
	 *
	 * @param editorFrame the track the segment is in
	 * @param changed the segment, now the first piece
	 * @param original a clone of the segment as it was before the split
	 * @param added the second piece, already inserted after it
	 * @param countersBefore the name counters before the second piece was given its name
	 */
	public UndoSplitSegment(TrackContext editorFrame, Segment changed, Segment original, Segment added, NameCounters countersBefore)
	{
		this.countersBefore = countersBefore;
		SegmentVector data = editorFrame.getTrackData().getSegments();

		this.editorFrame = editorFrame;
		this.original = original;
		this.changedState = (Segment) changed.clone();
		this.added = added;
		this.changedPos = data.indexOf(changed);
		this.addedPos = data.indexOf(added);

		if (!data.validateLinks())
		{
			System.out.println("UndoSplitSegment");
			data.dumpLinks();
		}
	}

	/**
	 * Takes the second piece out, puts the segment back as it was before the split,
	 * and sets the name counters back to what they were before the split.
	 */
	@Override
	public void undo()
	{
		SegmentVector data = editorFrame.getTrackData().getSegments();

		countersAfter = new NameCounters();
		countersBefore.restore();
		data.remove(addedPos);
		redo = added;
		added = null;

		data.set(changedPos, original);

		if (!data.validateLinks())
		{
			System.out.println("UndoSplitSegment.undo");
			data.dumpLinks();
		}
	}

	/**
	 * Splits it again: puts back the first piece and inserts the second piece after
	 * it again, and sets the name counters back to what they were when it was undone.
	 */
	@Override
	public void redo()
	{
		SegmentVector data = editorFrame.getTrackData().getSegments();

		data.set(changedPos, (Segment) changedState.clone());

		countersAfter.restore();
		data.insertElementAt(redo, addedPos);
		added = redo;
		redo = null;

		if (!data.validateLinks())
		{
			System.out.println("UndoSplitSegment.redo");
			data.dumpLinks();
		}
	}
}
