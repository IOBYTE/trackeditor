package utils.circuit;

/**
 * Makes a segment another kind: a large radius curve a straight, or a straight a
 * curve. The new segment has everything both kinds have (the sides, heights,
 * banking, profile, surface, widths and name) and the old one's identity; a
 * curve's marks go, as a straight has none.
 */
public final class SegmentKind
{
	/** a straight made a curve turns this much at most, degrees ... */
	public static final double	MAX_ARC		= 5;
	/** ... with a radius of at least this, m */
	public static final double	MIN_RADIUS	= 1000;

	private SegmentKind()
	{
	}

	/**
	 * @param type "str", "lft" or "rgt"
	 * @return the segment as that kind, as long as it was: a new segment, to put
	 *         in its place (SegmentVector.replace)
	 */
	public static Segment to(Segment segment, String type)
	{
		double length = length(segment);
		if ("str".equals(type))
		{
			Straight straight = new Straight();
			straight.setShared(segment);
			straight.setType("str");
			straight.setLength(length);
			straight.takeUid(segment);
			return straight;
		}
		Curve curve = new Curve(type, null);
		curve.setShared(segment);
		curve.setType(type);
		double radius = Math.max(MIN_RADIUS, length / Math.toRadians(MAX_ARC));
		curve.setRadiusStart(radius);
		curve.setRadiusEnd(radius);
		curve.setArcDeg(Math.toDegrees(length / radius));
		curve.takeUid(segment);
		return curve;
	}

	/** @return how long the segment is along its center line, m */
	public static double length(Segment segment)
	{
		if (segment instanceof Curve)
		{
			Curve curve = (Curve) segment;
			return curve.getArcRad() * (curve.getRadiusStart() + curve.getValidRadiusEnd()) / 2;
		}
		return segment.getLength();
	}
}
