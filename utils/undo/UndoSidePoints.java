package utils.undo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import gui.EditorFrame;
import utils.circuit.Segment;
import utils.circuit.SegmentSide;

/**
 * An edit of spline edges (Edit edges): undo puts back every side's and road
 * edge's shape and points, the segments' half widths (which road edge splines
 * set) and side widths (which Fix Spline Sides pulls in), as they were before it, finding the segments by their identity; redo puts
 * back what the edit made.
 */
public class UndoSidePoints implements UndoInterface
{
	/** @return what undoing it undoes, for the Undo and Redo buttons' tooltips */
	@Override
	public String getDescription()
	{
		return "changes to the spline sides";
	}

	private final EditorFrame			editorFrame;
	/** per segment: left side shape and points, right side shape and points, road edges' the same, the half widths and the side widths */
	private Map<Long, Object[]>			other;

	/** @param editorFrame the track as it is before the edit */
	public UndoSidePoints(EditorFrame editorFrame)
	{
		this.editorFrame = editorFrame;
		this.other = capture();
	}

	private Map<Long, Object[]> capture()
	{
		Map<Long, Object[]> state = new HashMap<Long, Object[]>();
		for (Segment s : editorFrame.getTrackData().getSegments())
			state.put(s.getUid(), new Object[] { s.getLeft().getSideShape(), copy(s.getLeft().getSidePoints()), s.getRight().getSideShape(),
				copy(s.getRight().getSidePoints()), s.getRoadShape(false), copy(s.getRoadPoints(false)), s.getRoadShape(true), copy(s.getRoadPoints(true)),
				new double[] { s.getWidthStartLeft(), s.getWidthStartRight(), s.getWidthEndLeft(), s.getWidthEndRight() },
				new double[] { s.getLeft().getSideStartWidth(), s.getLeft().getSideEndWidth(), s.getRight().getSideStartWidth(),
					s.getRight().getSideEndWidth() },
				new boolean[] { s.getLeft().isSplineStep(), s.getRight().isSplineStep() } });
		return state;
	}

	/** puts the other state back, keeping this one as the other */
	private void swap()
	{
		Map<Long, Object[]> now = capture();
		for (Segment s : editorFrame.getTrackData().getSegments())
		{
			Object[] was = other.get(s.getUid());
			if (was == null)
				continue;
			put(s.getLeft(), was[0], was[1]);
			put(s.getRight(), was[2], was[3]);
			putRoad(s, false, was[4], was[5]);
			putRoad(s, true, was[6], was[7]);
			double[] w = (double[]) was[8];
			s.setWidthStartLeft(w[0]);
			s.setWidthStartRight(w[1]);
			s.setWidthEndLeft(w[2]);
			s.setWidthEndRight(w[3]);
			double[] sides = (double[]) was[9];
			s.getLeft().setSideStartWidth(sides[0]);
			s.getLeft().setSideEndWidth(sides[1]);
			s.getRight().setSideStartWidth(sides[2]);
			s.getRight().setSideEndWidth(sides[3]);
			boolean[] steps = (boolean[]) was[10];
			s.getLeft().setSplineStep(steps[0]);
			s.getRight().setSplineStep(steps[1]);
		}
		other = now;
	}

	@SuppressWarnings("unchecked")
	private static void put(SegmentSide side, Object shape, Object points)
	{
		side.setSideShape((String) shape);
		side.setSidePoints(copy((List<double[]>) points));
	}

	@SuppressWarnings("unchecked")
	private static void putRoad(Segment segment, boolean right, Object shape, Object points)
	{
		segment.setRoadShape(right, (String) shape);
		segment.setRoadPoints(right, copy((List<double[]>) points));
	}

	private static List<double[]> copy(List<double[]> points)
	{
		List<double[]> copy = new ArrayList<double[]>();
		for (double[] p : points)
			copy.add(p.clone());
		return copy;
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
