package utils.undo;

import gui.EditorFrame;
import utils.SegmentVector;
import utils.circuit.Segment;

public class UndoSplitSegment implements UndoInterface
{
	/** @return what undoing it undoes, for the Undo and Redo buttons' tooltips */
	@Override
	public String getDescription()
	{
		return "splitting " + original.getName();
	}

	private EditorFrame	editorFrame		= null;

	private Segment		original;	// cloned
	private Segment		changed;
	private Segment		changedState;	// cloned: undo copies the original back into changed
	private int			changedPos;

	private Segment		added;		// undo
	private Segment		redo;
	private int			addedPos;

	// the name counters before the new piece was named, and when it was undone
	private NameCounters	countersBefore;
	private NameCounters	countersAfter;

	/**
	 *
	 */
	/**
	 * @param countersBefore the name counters before the new piece was given its name
	 */
	public UndoSplitSegment(EditorFrame editorFrame, Segment changed, Segment original, Segment added, NameCounters countersBefore)
	{
		this.countersBefore = countersBefore;
		SegmentVector data = editorFrame.getTrackData().getSegments();

		this.editorFrame = editorFrame;
		this.original = original;
		this.changed = changed;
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

	/* (non-Javadoc)
	 * @see undo.UndoInterface#undo()
	 */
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

	/* (non-Javadoc)
	 * @see undo.UndoInterface#redo()
	 */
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
