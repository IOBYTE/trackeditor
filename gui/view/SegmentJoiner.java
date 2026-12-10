package gui.view;

import utils.check.TrackContext;

import utils.SegmentVector;
import utils.circuit.Curve;
import utils.circuit.Segment;
import utils.circuit.SegmentSide;
import utils.circuit.Straight;
import utils.undo.UndoDeleteSegment;

/**
 * Joins a segment to the one after it, where they are two pieces of the same
 * shape (two straights, or two curves the same way round with the same constant
 * radius), so the game builds the same road from the one as from the two: the
 * one after grows back over the first, and the first is gone.
 *
 * The joined segment starts as the first did (its heights, banking, tangents,
 * main widths and its sides' start values, where the first set them) and ends as
 * the one after did. What the two had where they met is gone: in between, the
 * values change along it from its start to its end.
 *
 * This moves a segment end, with a split: split where the end should be, and join
 * the piece between there and the old end to the segment across it.
 */
public class SegmentJoiner
{
	private SegmentJoiner()
	{
	}

	/**
	 * @return whether the two can be joined: one after the other, the same shape, and
	 *         the same road surface and profile
	 */
	public static boolean joinable(Segment first, Segment second)
	{
		if (first == null || second == null || first == second)
			return false;
		if (!same(first.getSurface(), second.getSurface()) || !same(first.getProfil(), second.getProfil()))
			return false;
		if (first instanceof Straight && second instanceof Straight)
			return true;
		if (!(first instanceof Curve) || !(second instanceof Curve) || !first.getType().equals(second.getType()))
			return false;
		Curve a = (Curve) first, b = (Curve) second;
		double r = a.getRadiusStart();
		return r > 0 && a.getValidRadiusEnd() == r && b.getRadiusStart() == r && b.getValidRadiusEnd() == r;
	}

	private static boolean same(String a, String b)
	{
		return a == null ? b == null : a.equals(b);
	}

	/**
	 * Joins the segment to the one after it (see joinable): that one becomes both,
	 * named name, and the first is taken out of the track.
	 *
	 * @return the undo step for it (the caller adds it), or null if they can't be
	 *         joined
	 */
	public static UndoDeleteSegment join(TrackContext editorFrame, Segment first, String name)
	{
		SegmentVector data = editorFrame.getTrackData().getSegments();
		int pos = data.indexOf(first);
		if (pos < 0 || pos + 1 >= data.size())
			return null;
		Segment second = data.get(pos + 1);
		if (!joinable(first, second))
			return null;
		editorFrame.getTrackData().calculateSegmentValues(editorFrame);
		UndoDeleteSegment undo = new UndoDeleteSegment(editorFrame, first, second);
		int steps1 = first.hasProfilSteps() ? first.getProfilSteps() : first.nbSteps;
		int steps2 = second.hasProfilSteps() ? second.getProfilSteps() : second.nbSteps;
		boolean stepsSet = first.hasProfilSteps() || second.hasProfilSteps();
		data.remove(pos);
		// the shape: both lengths, both arcs
		if (second instanceof Curve)
			((Curve) second).setArcRad(((Curve) first).getArcRad() + ((Curve) second).getArcRad());
		else
			second.setLength(first.getLength() + second.getLength());
		if (stepsSet)
			second.setProfilSteps(steps1 + steps2);
		// its start: the first's (unset, it carries on from the segment before, as the first did)
		second.setHeightStart(first.getHeightStart());
		second.setHeightStartLeft(first.getHeightStartLeft());
		second.setHeightStartRight(first.getHeightStartRight());
		second.setBankingStart(first.getBankingStart());
		second.setProfilStartTangent(first.getProfilStartTangent());
		second.setProfilStartTangentLeft(first.getProfilStartTangentLeft());
		second.setProfilStartTangentRight(first.getProfilStartTangentRight());
		second.setWidthStartLeft(first.getWidthStartLeft());
		second.setWidthStartRight(first.getWidthStartRight());
		startOf(first.getLeft(), second.getLeft());
		startOf(first.getRight(), second.getRight());
		second.setName(name);
		editorFrame.getTrackData().calculateSegmentValues(editorFrame);
		undo.nextChanged();
		return undo;
	}

	/** Gives the side the other's start values (where set; unset, it carries on as that one did) */
	private static void startOf(SegmentSide from, SegmentSide to)
	{
		to.setSideStartWidth(from.getSideStartWidth());
		to.setSideStartHeight(from.getSideStartHeight());
		to.setSideStartTangent(from.getSideStartTangent());
		to.setBorderStartWidth(from.getBorderStartWidth());
		to.setBorderStartHeight(from.getBorderStartHeight());
		to.setCurbStartWidth(from.getCurbStartWidth());
		to.setCurbStartHeight(from.getCurbStartHeight());
	}
}
