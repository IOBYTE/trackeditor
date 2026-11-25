/*
 *   SplineEdge.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils.circuit;

import java.util.ArrayList;
import java.util.List;

/**
 * A spline side's outer edge (CSR, experimental): a centripetal Catmull-Rom spline
 * through its points, flattened to a polyline within TOLERANCE. Centripetal, so
 * points spaced unevenly don't make loops or cusps; a corner point's spans meet at
 * an angle, as walls do. The ends' directions are given, so the edge goes on
 * smoothly from the sides before and after it.
 */
public class SplineEdge
{
	/** how far the polyline may be from the spline, m */
	public static final double	TOLERANCE	= 0.01;
	/** the most halvings of one span: 2^16 pieces */
	private static final int	MAX_DEPTH	= 16;

	/**
	 * @param points the spline's points, x and y, from its start to its end
	 * @param corner whether each point is a corner (the ends' are ignored)
	 * @param startDirection the direction at the start, a unit vector
	 * @param endDirection the direction at the end, a unit vector
	 * @return the polyline, from the start to the end
	 */
	public static List<double[]> flatten(List<double[]> points, boolean[] corner, double[] startDirection, double[] endDirection)
	{
		// a point on the one before (a point at the side's corner, or given twice) would
		// give a span no length, and the next span would take it as the point before:
		// the start's direction, or the spline's through a point, would be lost
		List<Boolean> kept = new ArrayList<Boolean>();
		points = withoutRepeats(points, corner, kept);
		corner = new boolean[kept.size()];
		for (int k = 0; k < corner.length; k++)
			corner[k] = kept.get(k);
		List<double[]> out = new ArrayList<double[]>();
		out.add(points.get(0));
		int n = points.size();
		for (int i = 0; i + 1 < n; i++)
		{
			double[] p1 = points.get(i), p2 = points.get(i + 1);
			double chord = distance(p1, p2);
			if (chord == 0)
				continue;
			// the points before and after the span: at an end one along its direction,
			// at a corner the span's own end, so it leaves straight towards the next
			double[] p0 = i == 0 ? along(p1, startDirection, -chord) : corner[i] ? p1 : points.get(i - 1);
			double[] p3 = i + 2 == n ? along(p2, endDirection, chord) : corner[i + 1] ? p2 : points.get(i + 2);
			subdivide(bezier(p0, p1, p2, p3), out, 0);
		}
		return out;
	}

	/** how near a point may be to the one before before it is the same point, m */
	static final double	SAME_POINT	= 1e-6;

	/**
	 * @param kept filled with whether each point kept is a corner: a corner when it or
	 *        a point dropped on it is
	 * @return the points without any on the one before, the first and last kept
	 */
	static List<double[]> withoutRepeats(List<double[]> points, boolean[] corner, List<Boolean> kept)
	{
		List<double[]> out = new ArrayList<double[]>();
		kept.clear();
		for (int i = 0; i < points.size(); i++)
		{
			double[] p = points.get(i);
			boolean c = corner != null && i < corner.length && corner[i];
			if (!out.isEmpty() && distance(out.get(out.size() - 1), p) <= SAME_POINT)
			{
				// the last point is the end: it stays where it is
				if (i == points.size() - 1)
					out.set(out.size() - 1, p);
				kept.set(kept.size() - 1, kept.get(kept.size() - 1) || c);
				continue;
			}
			out.add(p);
			kept.add(c);
		}
		return out;
	}

	/** @return the centripetal Catmull-Rom span from p1 to p2 as a cubic Bezier's four points */
	static double[][] bezier(double[] p0, double[] p1, double[] p2, double[] p3)
	{
		double d01 = Math.sqrt(distance(p0, p1)), d12 = Math.sqrt(distance(p1, p2)), d23 = Math.sqrt(distance(p2, p3));
		double[] m1 = new double[2], m2 = new double[2];
		for (int k = 0; k < 2; k++)
		{
			m1[k] = d12 * ((p1[k] - p0[k]) / nonZero(d01) - (p2[k] - p0[k]) / nonZero(d01 + d12) + (p2[k] - p1[k]) / nonZero(d12));
			m2[k] = d12 * ((p2[k] - p1[k]) / nonZero(d12) - (p3[k] - p1[k]) / nonZero(d12 + d23) + (p3[k] - p2[k]) / nonZero(d23));
		}
		return new double[][] { p1, along(p1, m1, 1 / 3.0), along(p2, m2, -1 / 3.0), p2 };
	}

	/** Adds the Bezier's polyline after its start, halving it until its inner points are within TOLERANCE of the chord. */
	private static void subdivide(double[][] b, List<double[]> out, int depth)
	{
		if (depth >= MAX_DEPTH || (lineDistance(b[1], b[0], b[3]) <= TOLERANCE && lineDistance(b[2], b[0], b[3]) <= TOLERANCE))
		{
			out.add(b[3]);
			return;
		}
		double[] ab = mid(b[0], b[1]), bc = mid(b[1], b[2]), cd = mid(b[2], b[3]);
		double[] abc = mid(ab, bc), bcd = mid(bc, cd), m = mid(abc, bcd);
		subdivide(new double[][] { b[0], ab, abc, m }, out, depth + 1);
		subdivide(new double[][] { m, bcd, cd, b[3] }, out, depth + 1);
	}

	/** @return the length along the polyline to each of its points, from 0 */
	public static double[] lengths(List<double[]> line)
	{
		double[] lengths = new double[line.size()];
		for (int i = 1; i < line.size(); i++)
			lengths[i] = lengths[i - 1] + distance(line.get(i - 1), line.get(i));
		return lengths;
	}

	/**
	 * @return the point at length s along the polyline (lengths from lengths()), and
	 *         its direction there: x, y, dx, dy
	 */
	public static double[] at(List<double[]> line, double[] lengths, double s)
	{
		int n = line.size();
		if (n == 1)
			return new double[] { line.get(0)[0], line.get(0)[1], 1, 0 };
		int i = 1;
		while (i < n - 1 && lengths[i] < s)
			i++;
		double[] a = line.get(i - 1), b = line.get(i);
		double piece = lengths[i] - lengths[i - 1];
		double f = piece > 0 ? Math.max(0, Math.min(1, (s - lengths[i - 1]) / piece)) : 0;
		double dx = b[0] - a[0], dy = b[1] - a[1], d = Math.hypot(dx, dy);
		return new double[] { a[0] + f * dx, a[1] + f * dy, d > 0 ? dx / d : 1, d > 0 ? dy / d : 0 };
	}

	/** @return whether the segments a1-a2 and b1-b2 cross (touching at an end doesn't count) */
	public static boolean crosses(double[] a1, double[] a2, double[] b1, double[] b2)
	{
		double d1 = cross(b1, b2, a1), d2 = cross(b1, b2, a2), d3 = cross(a1, a2, b1), d4 = cross(a1, a2, b2);
		return d1 * d2 < 0 && d3 * d4 < 0;
	}

	private static double cross(double[] o, double[] a, double[] b)
	{
		return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]);
	}

	static double distance(double[] a, double[] b)
	{
		return Math.hypot(b[0] - a[0], b[1] - a[1]);
	}

	private static double[] along(double[] p, double[] direction, double f)
	{
		return new double[] { p[0] + direction[0] * f, p[1] + direction[1] * f };
	}

	private static double[] mid(double[] a, double[] b)
	{
		return new double[] { (a[0] + b[0]) / 2, (a[1] + b[1]) / 2 };
	}

	private static double nonZero(double d)
	{
		return d > 1e-12 ? d : 1e-12;
	}

	/** @return how far p is from the line through a and b (from a when they are the same point) */
	private static double lineDistance(double[] p, double[] a, double[] b)
	{
		double dx = b[0] - a[0], dy = b[1] - a[1], d = Math.hypot(dx, dy);
		if (d == 0)
			return distance(p, a);
		return Math.abs((p[0] - a[0]) * dy - (p[1] - a[1]) * dx) / d;
	}
}
