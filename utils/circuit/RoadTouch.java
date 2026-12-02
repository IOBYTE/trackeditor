/*
 *   RoadTouch.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils.circuit;

import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import utils.TrackData;

/**
 * The track's road and curbs (each step's quads, x, y in the editor's frame),
 * for finding what touches them: an OpenStreetMap run-off whose outline comes
 * within reach of them, or overlaps them. The segments' points must be worked
 * out.
 */
public class RoadTouch
{
	/** the quads, each its four corners */
	private final List<double[][]>			quads	= new ArrayList<double[][]>();
	/** which quads are in each cell of a grid, for looking up those near a point */
	private final Map<Long, List<Integer>>	grid	= new HashMap<Long, List<Integer>>();
	private static final double				CELL	= 10;

	public RoadTouch(TrackData trackData)
	{
		if (trackData == null || trackData.getSegments() == null)
			return;
		Path2D.Double path = new Path2D.Double();
		for (Segment segment : trackData.getSegments())
			segment.addQuads(path, Segment.DRAW_ROAD | Segment.DRAW_CURBS);
		double[] c = new double[6];
		List<double[]> corners = new ArrayList<double[]>();
		for (PathIterator it = path.getPathIterator(null); !it.isDone(); it.next())
		{
			int type = it.currentSegment(c);
			if (type == PathIterator.SEG_MOVETO)
				corners.clear();
			if (type == PathIterator.SEG_MOVETO || type == PathIterator.SEG_LINETO)
				corners.add(new double[] { c[0], c[1] });
			else if (type == PathIterator.SEG_CLOSE && corners.size() == 4)
				add(corners.toArray(new double[4][]));
		}
	}

	private void add(double[][] quad)
	{
		int index = quads.size();
		quads.add(quad);
		double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
		for (double[] p : quad)
		{
			minX = Math.min(minX, p[0]);
			maxX = Math.max(maxX, p[0]);
			minY = Math.min(minY, p[1]);
			maxY = Math.max(maxY, p[1]);
		}
		for (long i = cell(minX); i <= cell(maxX); i++)
			for (long j = cell(minY); j <= cell(maxY); j++)
				grid.computeIfAbsent(key(i, j), k -> new ArrayList<Integer>()).add(index);
	}

	private static long cell(double v)
	{
		return (long) Math.floor(v / CELL);
	}

	private static long key(long i, long j)
	{
		return (i << 32) ^ (j & 0xffffffffL);
	}

	/** @return whether there's no road to touch */
	public boolean isEmpty()
	{
		return quads.isEmpty();
	}

	/**
	 * @param outline an area's outline (x, y in the editor's frame), closed or not
	 * @param reach how near the road or a curb its outline must come, m
	 * @return whether the area touches the road or a curb: its outline comes within
	 *         reach of them, or it overlaps them
	 */
	public boolean touches(double[][] outline, double reach)
	{
		if (outline == null || outline.length < 2 || quads.isEmpty())
			return false;
		// along its outline, every half meter
		double step = Math.min(0.5, reach);
		for (int k = 0; k < outline.length; k++)
		{
			double[] a = outline[k], b = outline[(k + 1) % outline.length];
			double length = Math.hypot(b[0] - a[0], b[1] - a[1]);
			int n = Math.max(1, (int) Math.ceil(length / step));
			for (int s = 0; s < n; s++)
			{
				double x = a[0] + (b[0] - a[0]) * s / n, y = a[1] + (b[1] - a[1]) * s / n;
				for (long i = cell(x - reach); i <= cell(x + reach); i++)
					for (long j = cell(y - reach); j <= cell(y + reach); j++)
					{
						List<Integer> near = grid.get(key(i, j));
						if (near != null)
							for (int q : near)
								if (within(quads.get(q), x, y, reach))
									return true;
					}
			}
		}
		// or the road is inside it (a run-off round a stretch of road)
		Path2D.Double area = new Path2D.Double(Path2D.WIND_EVEN_ODD);
		area.moveTo(outline[0][0], outline[0][1]);
		for (int k = 1; k < outline.length; k++)
			area.lineTo(outline[k][0], outline[k][1]);
		area.closePath();
		java.awt.geom.Rectangle2D bounds = area.getBounds2D();
		for (long i = cell(bounds.getMinX()); i <= cell(bounds.getMaxX()); i++)
			for (long j = cell(bounds.getMinY()); j <= cell(bounds.getMaxY()); j++)
			{
				List<Integer> near = grid.get(key(i, j));
				if (near != null)
					for (int q : near)
						for (double[] p : quads.get(q))
							if (area.contains(p[0], p[1]))
								return true;
			}
		return false;
	}

	/** @return whether a point is in a quad, or within reach of its edges */
	private static boolean within(double[][] quad, double x, double y, double reach)
	{
		boolean in = false;
		for (int k = 0; k < 4; k++)
		{
			double[] a = quad[k], b = quad[(k + 1) % 4];
			if ((a[1] > y) != (b[1] > y) && x < a[0] + (y - a[1]) * (b[0] - a[0]) / (b[1] - a[1]))
				in = !in;
			double dx = b[0] - a[0], dy = b[1] - a[1], l2 = dx * dx + dy * dy;
			double t = l2 > 0 ? Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / l2)) : 0;
			if (Math.hypot(a[0] + t * dx - x, a[1] + t * dy - y) <= reach)
				return true;
		}
		return in;
	}
}
