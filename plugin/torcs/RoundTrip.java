package plugin.torcs;

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;

import utils.SegmentVector;
import utils.check.TrackContext;
import utils.circuit.Curve;
import utils.circuit.Segment;
import utils.circuit.SegmentSide;
import utils.circuit.Straight;
import utils.undo.UndoInterface;

/**
 * The track's segments as saving and reading them back leaves them: each written
 * as the track file has it (its numbers as floats, angles in degrees, a value the
 * segment before has left out) and read back, the values copied into the segment.
 * Worked out on a track as it is in the editor, a value can differ a little from the
 * same one read from the file; importing again after the track is saved then starts
 * from the file's, and comes out a little differently.
 */
public final class RoundTrip
{
	private RoundTrip()
	{
	}

	/** Gives every segment, and its sides, the values reading it back from the file would. */
	public static void normalize(TrackContext trackContext)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		XmlWriter writer = new XmlWriter(trackContext);
		XmlReader reader = new XmlReader(trackContext, (title, message, error) -> {
		});
		List<Segment> read = new ArrayList<Segment>();
		Segment before = null, readBefore = null;
		for (Segment segment : segments)
		{
			// as saving does: each segment written after the one before it
			segment.previousShape = before;
			Element element = writer.getSegment(segment);
			// in its section, as in the file (reading takes its name from there)
			Element section = new Element("section");
			section.setAttribute("name", trackContext.getTrackData().getHeader().getVersion() == 3 ? "segments" : "Track Segments");
			section.addContent(element);
			Segment fresh = segment.getType().equals("str") ? new Straight() : new Curve(segment.getType(), null);
			fresh = reader.setSegment(element, fresh, readBefore);
			read.add(fresh);
			before = segment;
			readBefore = fresh;
		}
		for (int i = 0; i < segments.size(); i++)
		{
			Segment segment = segments.get(i), fresh = read.get(i);
			copy(fresh, segment);
			segment.getLeft().set(fresh.getLeft());
			segment.getRight().set(fresh.getRight());
		}
	}

	/**
	 * As normalize, as an undo step: the values of each segment it changes, and of its
	 * sides, before and after (a segment is found by its uid). Undoing a step that
	 * splits segments and then rounds them so puts back exactly what was there.
	 *
	 * @return the step, or null when nothing changed
	 */
	public static UndoInterface normalizeStep(TrackContext trackContext)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		List<Object[]> before = new ArrayList<Object[]>();
		for (Segment segment : segments)
			before.add(state(segment));
		normalize(trackContext);
		Step step = new Step(trackContext);
		for (int i = 0; i < segments.size(); i++)
		{
			Object[] after = state(segments.get(i));
			if (!java.util.Arrays.deepEquals((Object[]) before.get(i)[0], (Object[]) after[0])
				|| !java.util.Arrays.deepEquals((Object[]) before.get(i)[1], (Object[]) after[1]))
				step.changed.add(new Object[] { segments.get(i).getUid(), before.get(i), after });
		}
		return step.changed.isEmpty() ? null : step;
	}

	/** The undo step of normalize: each segment it changed, before and after. */
	private static final class Step implements UndoInterface
	{
		private final TrackContext		trackContext;
		/** uid, then before and after: state's */
		private final List<Object[]>	changed	= new ArrayList<Object[]>();

		Step(TrackContext trackContext)
		{
			this.trackContext = trackContext;
		}

		@Override
		public String getDescription()
		{
			return "rounding the segments as the file has them";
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

		private void set(int which)
		{
			SegmentVector segments = trackContext.getTrackData().getSegments();
			for (Object[] entry : changed)
				for (Segment segment : segments)
					if (segment.getUid() == (Long) entry[0])
					{
						Object[] state = (Object[]) entry[which];
						put(segment, (Object[]) state[0]);
						segment.getLeft().set((SegmentSide) state[2]);
						segment.getRight().set((SegmentSide) state[3]);
						break;
					}
		}
	}

	/**
	 * @return what normalize changes on a segment: its own values (copy's), its sides'
	 *         (to compare), and copies of its sides (to put back)
	 */
	private static Object[] state(Segment segment)
	{
		List<Object> values = new ArrayList<Object>();
		for (java.lang.reflect.Field f : fields(segment.getClass()))
			values.add(get(f, segment));
		List<Object> sides = new ArrayList<Object>();
		for (SegmentSide side : new SegmentSide[] { segment.getLeft(), segment.getRight() })
		{
			for (java.lang.reflect.Field f : sideFields())
				sides.add(get(f, side));
			// its border's and its own strips (read back, their numbers rounded too)
			for (List<?> strips : new List<?>[] { side.getBorderStrips(), side.getStrips() })
			{
				sides.add(strips == null ? -1 : strips.size());
				if (strips != null)
					for (Object strip : strips)
						for (java.lang.reflect.Field f : strip.getClass().getDeclaredFields())
						{
							Class<?> t = f.getType();
							if (java.lang.reflect.Modifier.isStatic(f.getModifiers())
								|| !(t.isPrimitive() || t == String.class || t == Double.class || t == Integer.class || t == Boolean.class))
								continue;
							f.setAccessible(true);
							sides.add(get(f, strip));
						}
			}
		}
		return new Object[] { values.toArray(), sides.toArray(), copyOf(segment.getLeft()), copyOf(segment.getRight()) };
	}

	/** @return a side with the side's values (set copies them all) */
	private static SegmentSide copyOf(SegmentSide side)
	{
		SegmentSide copy = new SegmentSide(false);
		copy.set(side);
		return copy;
	}

	private static Object get(java.lang.reflect.Field f, Object o)
	{
		try
		{
			return f.get(o);
		}
		catch (IllegalAccessException e)
		{
			return null;
		}
	}

	/** puts a segment's own values back, as state has them */
	private static void put(Segment segment, Object[] values)
	{
		List<java.lang.reflect.Field> fields = fields(segment.getClass());
		for (int i = 0; i < fields.size() && i < values.length; i++)
			try
			{
				fields.get(i).set(segment, values[i]);
			}
			catch (Exception e)
			{
				// left as it is
			}
	}

	/** the fields copy copies: a segment's own numbers, words and flags (not its links, its sides or its id) */
	private static List<java.lang.reflect.Field> fields(Class<?> of)
	{
		List<java.lang.reflect.Field> fields = new ArrayList<java.lang.reflect.Field>();
		for (Class<?> c = of; c != null && Segment.class.isAssignableFrom(c); c = c.getSuperclass())
			for (java.lang.reflect.Field f : c.getDeclaredFields())
			{
				int m = f.getModifiers();
				if (java.lang.reflect.Modifier.isStatic(m) || java.lang.reflect.Modifier.isFinal(m))
					continue;
				Class<?> t = f.getType();
				if (!(t.isPrimitive() || t == String.class || t == Double.class || t == Integer.class || t == Boolean.class))
					continue;
				if (f.getName().equals("uid"))
					continue;
				f.setAccessible(true);
				fields.add(f);
			}
		return fields;
	}

	/** a side's values that SegmentSide.set copies and can be compared: its numbers, words and flags */
	private static List<java.lang.reflect.Field> sideFields()
	{
		List<java.lang.reflect.Field> fields = new ArrayList<java.lang.reflect.Field>();
		for (java.lang.reflect.Field f : SegmentSide.class.getDeclaredFields())
		{
			int m = f.getModifiers();
			Class<?> t = f.getType();
			if (java.lang.reflect.Modifier.isStatic(m)
				|| !(t.isPrimitive() || t == String.class || t == Double.class || t == Integer.class || t == Boolean.class))
				continue;
			f.setAccessible(true);
			fields.add(f);
		}
		return fields;
	}

	/** the segment's own numbers, words and flags (not its links, its sides or its id) */
	private static void copy(Segment from, Segment to)
	{
		for (java.lang.reflect.Field f : fields(to.getClass()))
			try
			{
				f.set(to, f.get(from));
			}
			catch (Exception e)
			{
				// left as it is
			}
	}
}
