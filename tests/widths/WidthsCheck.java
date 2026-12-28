package utils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import utils.circuit.Segment;
import utils.geo.SmoothingSpline;

/**
 * Checks the segment ends the fitter adds for the widths measured to an outline
 * (TrackFitter.measureWidths, Options.edges) where the road widens fast, as where a
 * road joins or the asphalt goes out to a wall: a lap of two straights STRAIGHT m
 * long and two half circles RADIUS m round, the road HALF m each side of its center
 * line, with a bay on the inside of the first straight, its half width going from
 * HALF to BAY m between BAY_CORNERS[0] and [1] m along, and back between [2] and [3].
 * The outline has a node at each of those, and the data's widths are the outline's at
 * points SPARSE m apart, straight between them (as OpenStreetMap's points give them),
 * so at the bay they're more than TrackFitter.WIDTH_REACH from the outline's.
 * Fitted with the edges as an import does, it fails when:
 * <ul>
 * <li>a segment is shorter than 1.5 m (the ends were put at the 2 m samples nearest
 * where the edge bends, and then between those, a metre apart);</li>
 * <li>one of the bay's corners has no segment end within 0.3 m;</li>
 * <li>the left edge, straight between the ends' widths, is further than the width
 * tolerance (and 5 cm) from the outline anywhere from 10 m before the bay to 10 m
 * after it, but within 0.3 m of a corner (the ends' widths taken from the data where
 * it's too far from the outline, and from the outline next to them: a zigzag).</li>
 * </ul>
 * Usage: WidthsCheck (no arguments)
 */
public class WidthsCheck
{
	/** each straight's length, m */
	static final double		STRAIGHT	= 300;
	/** the half circles' radius, m */
	static final double		RADIUS		= 60;
	/** the road's half width each side, m */
	static final double		HALF		= 5;
	/** the bay's half width, m */
	static final double		BAY			= 10;
	/** where the bay starts to widen, is all its width, starts to narrow, and is gone, m along the first straight */
	static final double[]	BAY_CORNERS	= { 100, 102, 130, 133 };
	/** how far apart the data's widths are taken from the outline, m */
	static final double		SPARSE		= 20;
	/** the checks failed so far */
	private static int		failed;

	/** Not made: the checks are static. */
	private WidthsCheck()
	{
	}

	/**
	 * Runs the checks, then exits 0 when they all passed, else 1.
	 *
	 * @param args none
	 */
	public static void main(String[] args)
	{
		double lap = 2 * STRAIGHT + 2 * Math.PI * RADIUS;
		// the outline: its nodes every 10 m on the straights, at the bay's corners, every 3 degrees round
		List<Double> nodes = new ArrayList<Double>();
		for (double s = 0; s < STRAIGHT - 1e-9; s += 10)
			nodes.add(s);
		for (double c : BAY_CORNERS)
			if (!nodes.contains(c))
				nodes.add(c);
		for (double s = STRAIGHT; s < STRAIGHT + Math.PI * RADIUS - 1e-9; s += Math.PI * RADIUS / 60)
			nodes.add(s);
		for (double s = STRAIGHT + Math.PI * RADIUS; s < 2 * STRAIGHT + Math.PI * RADIUS - 1e-9; s += 10)
			nodes.add(s);
		for (double s = 2 * STRAIGHT + Math.PI * RADIUS; s < lap - 1e-9; s += Math.PI * RADIUS / 60)
			nodes.add(s);
		java.util.Collections.sort(nodes);
		List<SmoothingSpline.Curve> outline = new ArrayList<SmoothingSpline.Curve>();
		for (int side = 0; side < 2; side++)
		{
			double[] px = new double[nodes.size()], py = new double[nodes.size()];
			for (int i = 0; i < px.length; i++)
			{
				double s = nodes.get(i);
				double[] p = at(s, side == 0 ? left(s) : -HALF);
				px[i] = p[0];
				py[i] = p[1];
			}
			outline.add(SmoothingSpline.fit(px, py, true, SmoothingSpline.TOLERANCE));
		}
		TrackFitter.Edges edges = TrackFitter.edges(outline);
		// the center line, 2 m apart; the widths the outline's every SPARSE m, straight between
		int n = (int) Math.round(lap / 2);
		double[][] data = new double[6][n];
		for (int i = 0; i < n; i++)
		{
			double s = lap * i / n;
			double[] p = at(s, 0);
			data[0][i] = p[0];
			data[1][i] = p[1];
			data[2][i] = HALF;
			double a = Math.floor(s / SPARSE) * SPARSE, b = Math.min(a + SPARSE, lap);
			data[3][i] = left(a) + (left(b % lap) - left(a)) * (s - a) / (b - a);
		}
		TrackFitter.Options options = new TrackFitter.Options();
		options.widthSmoothing = 0;
		options.heightSmoothing = 0;
		options.edges = edges;
		TrackFitter.Result result = TrackFitter.importData(data, null, options);
		int m = result.segments.size();
		System.out.println(result.summary().split("\\R")[0] + " " + result.widthEnds + " segment ends added for the widths.");

		// no short pieces
		double shortest = Double.POSITIVE_INFINITY;
		String which = "";
		for (Segment seg : result.segments)
			if (seg.getLength() < shortest)
			{
				shortest = seg.getLength();
				which = seg.getName();
			}
		check(shortest >= 1.5, "no segment shorter than 1.5 m", String.format(Locale.US, "the shortest %.2f m (%s)", shortest, which));

		// an end at each of the bay's corners
		StringBuilder found = new StringBuilder();
		boolean all = true;
		for (double c : BAY_CORNERS)
		{
			double nearest = Double.POSITIVE_INFINITY;
			for (int i = 0; i <= m; i++)
				nearest = Math.min(nearest, Math.abs(result.startsAlong[i] - c));
			all &= nearest <= 0.3;
			found.append(found.length() == 0 ? "" : ", ").append(String.format(Locale.US, "%.0f m: %.2f", c, nearest));
		}
		check(all, "a segment end at each of the bay's corners, within 0.3 m", "the nearest to each " + found);

		// the left edge along the bay, straight between the ends' widths, on the outline
		double[] widths = new double[m + 1];
		widths[0] = result.segments.get(0).getWidthStartLeft();
		for (int i = 0; i < m; i++)
			widths[i + 1] = result.segments.get(i).getWidthEndLeft();
		double worst = 0, worstAt = 0;
		for (double s = BAY_CORNERS[0] - 10; s <= BAY_CORNERS[3] + 10; s += 0.05)
		{
			boolean near = false;
			for (double c : BAY_CORNERS)
				near |= Math.abs(s - c) < 0.3;
			if (near)
				continue;
			int i = 0;
			while (i + 1 < m && result.startsAlong[i + 1] <= s)
				i++;
			double f = (s - result.startsAlong[i]) / (result.startsAlong[i + 1] - result.startsAlong[i]);
			double off = Math.abs(widths[i] + (widths[i + 1] - widths[i]) * f - left(s));
			if (off > worst)
			{
				worst = off;
				worstAt = s;
			}
		}
		check(worst <= options.widthTolerance + 0.05, "the left edge on the outline along the bay, but at its corners",
			String.format(Locale.US, "%.2f m off at most (%.1f m along), the width tolerance %.2f m", worst, worstAt, options.widthTolerance));

		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** @return the outline's left half width s m along the lap */
	private static double left(double s)
	{
		double[] c = BAY_CORNERS;
		if (s <= c[0] || s >= c[3])
			return HALF;
		if (s < c[1])
			return HALF + (BAY - HALF) * (s - c[0]) / (c[1] - c[0]);
		if (s <= c[2])
			return BAY;
		return BAY + (HALF - BAY) * (s - c[2]) / (c[3] - c[2]);
	}

	/**
	 * @param s how far along the lap, m: the first straight along x from the origin,
	 *            round to the left
	 * @param offset how far to the left of the center line (to the right: less than 0)
	 * @return x and y
	 */
	private static double[] at(double s, double offset)
	{
		double half = Math.PI * RADIUS;
		double x, y, h;
		if (s < STRAIGHT)
		{
			x = s;
			y = 0;
			h = 0;
		}
		else if (s < STRAIGHT + half)
		{
			double a = (s - STRAIGHT) / RADIUS;
			x = STRAIGHT + RADIUS * Math.sin(a);
			y = RADIUS - RADIUS * Math.cos(a);
			h = a;
		}
		else if (s < 2 * STRAIGHT + half)
		{
			x = STRAIGHT - (s - STRAIGHT - half);
			y = 2 * RADIUS;
			h = Math.PI;
		}
		else
		{
			double a = (s - 2 * STRAIGHT - half) / RADIUS;
			x = -RADIUS * Math.sin(a);
			y = RADIUS + RADIUS * Math.cos(a);
			h = Math.PI + a;
		}
		return new double[] { x - offset * Math.sin(h), y + offset * Math.cos(h) };
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
