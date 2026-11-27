package utils.undo;

import java.util.HashMap;
import java.util.Map;

import gui.EditorFrame;
import utils.circuit.Segment;

/**
 * An edit of many segments' widths at once (Fix Folded Sides, fitting the sides
 * to the barriers): undo puts back every segment's half widths and side widths as
 * they were before it, finding the segments by their identity; redo puts back what
 * the edit made.
 */
public class UndoSideWidths implements UndoInterface
{
	/** @return what undoing it undoes, for the Undo and Redo buttons' tooltips */
	@Override
	public String getDescription()
	{
		return "changes to the side widths";
	}

	private final EditorFrame			editorFrame;
	/** per segment: the half widths and the side widths */
	private Map<Long, double[][]>		other;

	/** @param editorFrame the track as it is before the edit */
	public UndoSideWidths(EditorFrame editorFrame)
	{
		this.editorFrame = editorFrame;
		this.other = capture();
	}

	private Map<Long, double[][]> capture()
	{
		Map<Long, double[][]> state = new HashMap<Long, double[][]>();
		for (Segment s : editorFrame.getTrackData().getSegments())
			state.put(s.getUid(), new double[][] {
				{ s.getWidthStartLeft(), s.getWidthStartRight(), s.getWidthEndLeft(), s.getWidthEndRight() },
				{ s.getLeft().getSideStartWidth(), s.getLeft().getSideEndWidth(), s.getRight().getSideStartWidth(),
					s.getRight().getSideEndWidth() } });
		return state;
	}

	/** puts the other state back, keeping this one as the other */
	private void swap()
	{
		Map<Long, double[][]> now = capture();
		for (Segment s : editorFrame.getTrackData().getSegments())
		{
			double[][] was = other.get(s.getUid());
			if (was == null)
				continue;
			double[] w = was[0];
			s.setWidthStartLeft(w[0]);
			s.setWidthStartRight(w[1]);
			s.setWidthEndLeft(w[2]);
			s.setWidthEndRight(w[3]);
			double[] sides = was[1];
			s.getLeft().setSideStartWidth(sides[0]);
			s.getLeft().setSideEndWidth(sides[1]);
			s.getRight().setSideStartWidth(sides[2]);
			s.getRight().setSideEndWidth(sides[3]);
		}
		other = now;
	}

	public void undo()
	{
		swap();
	}

	public void redo()
	{
		swap();
	}
}
