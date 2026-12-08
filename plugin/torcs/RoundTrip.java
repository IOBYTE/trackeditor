package plugin.torcs;

import java.util.ArrayList;
import java.util.List;

import org.jdom2.Element;

import utils.SegmentVector;
import utils.check.TrackContext;
import utils.circuit.Curve;
import utils.circuit.Segment;
import utils.circuit.Straight;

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

	/** the segment's own numbers, words and flags (not its links, its sides or its id) */
	private static void copy(Segment from, Segment to)
	{
		for (Class<?> c = to.getClass(); c != null && Segment.class.isAssignableFrom(c); c = c.getSuperclass())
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
				try
				{
					f.setAccessible(true);
					f.set(to, f.get(from));
				}
				catch (Exception e)
				{
					// left as it is
				}
			}
	}
}
