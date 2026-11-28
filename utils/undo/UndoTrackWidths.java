package utils.undo;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import utils.SegmentVector;
import utils.circuit.Segment;

/**
 * Undoes changes to segments' track widths (their half widths to the left and
 * right at their start and end): each segment's widths before and after, found
 * again by its uid, so a split or a deleted segment since doesn't lose them.
 */
public class UndoTrackWidths implements UndoInterface
{
	private final SegmentVector				segments;
	private final String					description;
	private final List<Object[]>			changed	= new ArrayList<Object[]>();
	private final Map<Segment, Object[]>	started	= new IdentityHashMap<Segment, Object[]>();

	public UndoTrackWidths(SegmentVector segments, String description)
	{
		this.segments = segments;
		this.description = description;
	}

	@Override
	public String getDescription()
	{
		return description;
	}

	/** Keeps the segment's widths as they are now, before it changes (once). */
	public void before(Segment segment)
	{
		if (started.containsKey(segment))
			return;
		Object[] entry = { segment.getUid(), widths(segment), null };
		started.put(segment, entry);
		changed.add(entry);
	}

	/** @return this, its segments' widths as they are now kept as after; null when none changed */
	public UndoInterface finish()
	{
		for (Map.Entry<Segment, Object[]> e : started.entrySet())
			e.getValue()[2] = widths(e.getKey());
		for (Object[] entry : changed)
			if (!java.util.Arrays.equals((double[]) entry[1], (double[]) entry[2]))
				return this;
		return null;
	}

	private static double[] widths(Segment segment)
	{
		return new double[] { segment.getWidthStartLeft(), segment.getWidthEndLeft(), segment.getWidthStartRight(), segment.getWidthEndRight() };
	}

	private void set(int which)
	{
		for (Object[] entry : changed)
			for (Segment segment : segments)
				if (segment.getUid() == (Long) entry[0])
				{
					double[] w = (double[]) entry[which];
					segment.setWidthStartLeft(w[0]);
					segment.setWidthEndLeft(w[1]);
					segment.setWidthStartRight(w[2]);
					segment.setWidthEndRight(w[3]);
					break;
				}
	}

	@Override
	public void undo()
	{
		set(1);
	}

	@Override
	public void redo()
	{
		set(2);
	}
}
