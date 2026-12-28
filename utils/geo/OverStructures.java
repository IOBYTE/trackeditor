/*
 *   OverStructures.java
 *
 *    This file is part of the track editor.
 *
 *    The track editor is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    The track editor is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 */
package utils.geo;

import java.util.ArrayList;
import java.util.List;

/**
 * The ground's heights along a barrier where it passes over a tunnel or along a
 * bridge. A terrain model has the ground, not the structure: over a tunnel its
 * cells average the cutting the tunnel's road runs in into the ground either side,
 * and under a bridge it has the valley or road below, so a barrier on top dips.
 * The track's own heights are straightened across its bridges and tunnels
 * (EdgeHeights.bridgeSpan); this does the same for the barriers: where one crosses
 * a mapped tunnel, or runs along a mapped bridge, the dip in its heights there is
 * filled with a straight line across it. Only a dip with sides steeper than a road
 * could be, as for the track: a barrier that passes under a bridge, or that really
 * goes down a ramp or a valley beside a tunnel's road, is left as it is.
 */
public final class OverStructures
{
	/** how near a bridge's line a barrier's point can be and be on it, m */
	public static final double	BRIDGE_NEAR	= 8;
	/** how far either side of the structure the steep steps of its dip can be, m: the terrain model's cells reach no further */
	public static final double	SEARCH		= 20;
	/** how deep a dip has to be to be filled, m: less is the ground's own */
	public static final double	MIN_DEPTH	= 0.5;

	private OverStructures()
	{
	}

	/**
	 * Fills the dips along one barrier where it crosses a tunnel or runs along a
	 * bridge (see the class).
	 *
	 * @param points the barrier's points: [point][x, y, z], m; z NaN where there's no height
	 * @param tunnels the tunnels' lines: [line][point][x, y], m, in the same frame
	 * @param bridges the bridges' lines, as tunnels
	 * @return how many dips were filled
	 */
	public static int level(double[][] points, List<double[][]> tunnels, List<double[][]> bridges)
	{
		return level(points, tunnels, bridges, new ArrayList<double[][]>());
	}

	/**
	 * @param areas the outlines of tunnels and bridges mapped as areas (area=yes, a
	 *            closed way): a barrier's points inside one are over it
	 * @see #level(double[][], List, List)
	 */
	public static int level(double[][] points, List<double[][]> tunnels, List<double[][]> bridges, List<double[][]> areas)
	{
		int n = points.length;
		if (n < 3)
			return 0;
		double[] s = new double[n];
		for (int i = 1; i < n; i++)
			s[i] = s[i - 1] + Math.hypot(points[i][0] - points[i - 1][0], points[i][1] - points[i - 1][1]);
		// where the barrier meets a structure: [first point, last point]
		List<int[]> spans = new ArrayList<int[]>();
		for (double[][] t : tunnels)
			for (int k = 0; k + 1 < n; k++)
				for (int j = 0; j + 1 < t.length; j++)
					if (crosses(points[k], points[k + 1], t[j], t[j + 1]))
						spans.add(new int[] { k, k + 1 });
		List<double[][]> along = new ArrayList<double[][]>(bridges);
		along.addAll(areas);
		for (int which = 0; which < along.size(); which++)
		{
			double[][] b = along.get(which);
			boolean area = which >= bridges.size();
			int start = -1;
			for (int i = 0; i <= n; i++)
			{
				boolean on = i < n && (area ? inside(points[i], b) : onBridge(points[i], b));
				if (on && start < 0)
					start = i;
				else if (!on && start >= 0)
				{
					spans.add(new int[] { start, i - 1 });
					start = -1;
				}
			}
		}
		if (spans.isEmpty())
			return 0;
		// one span where they overlap or touch
		spans.sort((a, b) -> Integer.compare(a[0], b[0]));
		List<int[]> merged = new ArrayList<int[]>();
		for (int[] span : spans)
		{
			int[] last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
			if (last != null && span[0] <= last[1] + 1)
				last[1] = Math.max(last[1], span[1]);
			else
				merged.add(new int[] { span[0], span[1] });
		}
		int filled = 0;
		for (int[] span : merged)
			if (fill(points, s, span[0], span[1]))
				filled++;
		return filled;
	}

	/**
	 * @return whether the dip about points first to last was filled: as the track's
	 *         heights at a bridge or tunnel (EdgeHeights.bridgeSpan), only where the
	 *         ground there is steeper than a road could be (EdgeHeights.BRIDGE_GRADE),
	 *         the terrain model's cells averaging the structure's edge, from the
	 *         outermost such step within SEARCH either side to the other, BRIDGE_MARGIN
	 *         more. A gentle valley the barrier really goes down and up isn't the model's
	 */
	private static boolean fill(double[][] points, double[] s, int first, int last)
	{
		int n = points.length;
		int a = -1, b = -1;
		for (int i = 0; i + 1 < n; i++)
		{
			// a step within SEARCH of the structure, or on it
			if (s[i + 1] < s[first] - SEARCH || s[i] > s[last] + SEARCH)
				continue;
			double run = s[i + 1] - s[i];
			if (!(run > 0) || Double.isNaN(points[i][2]) || Double.isNaN(points[i + 1][2])
				|| Math.abs(points[i + 1][2] - points[i][2]) / run <= EdgeHeights.BRIDGE_GRADE)
				continue;
			if (a < 0)
				a = i;
			b = i + 1;
		}
		if (a < 0)
			return false;
		// out BRIDGE_MARGIN more, and a point past that, the ends the line goes between
		double from = s[Math.min(a, first)] - EdgeHeights.BRIDGE_MARGIN, to = s[Math.max(b, last)] + EdgeHeights.BRIDGE_MARGIN;
		a = Math.min(a, first);
		while (a > 0 && s[a] > from)
			a--;
		b = Math.max(b, last);
		while (b < n - 1 && s[b] < to)
			b++;
		if (b - a < 2 || Double.isNaN(points[a][2]) || Double.isNaN(points[b][2]) || !(s[b] > s[a]))
			return false;
		double za = points[a][2], zb = points[b][2], depth = 0;
		for (int i = a + 1; i < b; i++)
			if (!Double.isNaN(points[i][2]))
				depth = Math.max(depth, za + (zb - za) * (s[i] - s[a]) / (s[b] - s[a]) - points[i][2]);
		if (depth < MIN_DEPTH)
			return false;
		for (int i = a + 1; i < b; i++)
		{
			double line = za + (zb - za) * (s[i] - s[a]) / (s[b] - s[a]);
			if (Double.isNaN(points[i][2]) || points[i][2] < line)
				points[i][2] = line;
		}
		return true;
	}

	/** @return whether the segments p0-p1 and q0-q1 cross or touch (x and y only) */
	static boolean crosses(double[] p0, double[] p1, double[] q0, double[] q1)
	{
		double d1 = side(q0, q1, p0), d2 = side(q0, q1, p1), d3 = side(p0, p1, q0), d4 = side(p0, p1, q1);
		// touching counts (a point on the other's line), lying along it doesn't
		return d1 * d2 <= 0 && d3 * d4 <= 0 && !(d1 == 0 && d2 == 0);
	}

	private static double side(double[] a, double[] b, double[] p)
	{
		return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]);
	}

	/** @return whether a point is inside an outline (x and y only; even-odd) */
	static boolean inside(double[] p, double[][] outline)
	{
		boolean in = false;
		for (int i = 0, j = outline.length - 1; i < outline.length; j = i++)
		{
			double[] a = outline[i], b = outline[j];
			if ((a[1] > p[1]) != (b[1] > p[1]) && p[0] < a[0] + (b[0] - a[0]) * (p[1] - a[1]) / (b[1] - a[1]))
				in = !in;
		}
		return in;
	}

	/**
	 * @return whether a point is on a bridge: within BRIDGE_NEAR of its line, beside
	 *         it, not off either end
	 */
	static boolean onBridge(double[] p, double[][] line)
	{
		for (int j = 0; j + 1 < line.length; j++)
		{
			double[] a = line[j], b = line[j + 1];
			double dx = b[0] - a[0], dy = b[1] - a[1], len2 = dx * dx + dy * dy;
			if (len2 <= 0)
				continue;
			double t = ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / len2;
			// off the bridge's ends: its first point's start, its last point's end
			if ((j == 0 && t < 0) || (j == line.length - 2 && t > 1))
				continue;
			t = Math.max(0, Math.min(1, t));
			if (Math.hypot(a[0] + t * dx - p[0], a[1] + t * dy - p[1]) <= BRIDGE_NEAR)
				return true;
		}
		return false;
	}
}
