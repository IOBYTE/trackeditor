package utils.undo;

import gui.EditorFrame;
import utils.SegmentVector;
import utils.circuit.Segment;

/** A segment made another kind (SegmentKind): undo puts the old one back. */
public class UndoReplaceSegment implements UndoInterface
{
	/** @return what undoing it undoes, for the Undo and Redo buttons' tooltips */
	@Override
	public String getDescription()
	{
		return "changing " + before.getName() + " to " + (after.getType().equals("str") ? "a straight" : "a curve");
	}

	private final SegmentVector	data;
	private final Segment		before, after;

	/** @param before the segment that was there; after, the one in its place now */
	public UndoReplaceSegment(EditorFrame editorFrame, Segment before, Segment after)
	{
		this.data = editorFrame.getTrackData().getSegments();
		this.before = before;
		this.after = after;
	}

	public void undo()
	{
		int pos = data.indexOf(after);
		if (pos >= 0)
			data.replace(pos, before);
	}

	public void redo()
	{
		int pos = data.indexOf(before);
		if (pos >= 0)
			data.replace(pos, after);
	}
}
