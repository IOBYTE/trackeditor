/*
 *   RunoffLayer.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package gui.view3d;

import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;

import gui.EditorFrame;
import utils.geo.Barriers;

/**
 * OpenStreetMap's paved run-offs that touch the road or a curb (those the 2D
 * view's Show OpenStreetMap Runoffs draws), laid on the
 * track's sides in the 3D view as a layer of their own. Each side triangle is cut
 * by the run-off's outline and the pieces inside it take the triangle's own
 * heights, so the layer lies on the side with no gaps between its pieces. Only
 * shown: the game builds each side with one surface. Each is drawn in its
 * painted color (OpenStreetMap's surface:colour) where it has one.
 */
public class RunoffLayer
{
	/** the layer's triangles: x, y, z of each corner, 9 floats a triangle */
	public final float[]	triangles;
	/** each triangle's color: r, g, b */
	public final float[]	colors;

	private RunoffLayer(float[] triangles, float[] colors)
	{
		this.triangles = triangles;
		this.colors = colors;
	}

	/** none */
	public static final RunoffLayer	EMPTY	= new RunoffLayer(new float[0], new float[0]);

	/** how far above the side the layer is, m (the view also draws it nearer, so it doesn't flicker) */
	private static final float	LIFT	= 0.02f;

	/**
	 * @return the run-offs from Import barriers' download, laid on the scene's
	 *         sides; EMPTY when there's no download, georeference or run-off
	 */
	public static RunoffLayer build(EditorFrame editorFrame, TrackScene scene)
	{
		if (scene == null || editorFrame.getTrackData() == null)
			return EMPTY;
		utils.circuit.Georeference geo = editorFrame.getTrackData().getGeoreference();
		java.io.File json = utils.SourceFolder.file(utils.Properties.getInstance().getPath(), gui.BarrierDialog.SAVED);
		if (geo == null || json == null || !json.isFile())
			return EMPTY;
		List<Barriers.Runoff> runoffs;
		try
		{
			runoffs = Barriers.parseRunoffs(new String(java.nio.file.Files.readAllBytes(json.toPath()), java.nio.charset.StandardCharsets.UTF_8));
		}
		catch (java.io.IOException e)
		{
			return EMPTY;
		}
		utils.geo.Imagery.Frame frame = new utils.geo.Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());

		// the run-offs that touch the road or a curb, as the 2D view shows them
		List<double[][]> outlines = new ArrayList<double[][]>();
		utils.circuit.RoadTouch road = new utils.circuit.RoadTouch(editorFrame.getTrackData());
		boolean[] used = new boolean[runoffs.size()];
		for (int r = 0; r < runoffs.size(); r++)
		{
			Barriers.Runoff runoff = runoffs.get(r);
			double[][] points = new double[runoff.lat.length][];
			for (int j = 0; j < runoff.lat.length; j++)
				points[j] = frame.xy(runoff.lat[j], runoff.lon[j]);
			outlines.add(points);
			used[r] = road.touches(points, gui.view.CircuitView.RUNOFF_REACH);
		}

		List<TrackScene.Strip> sides = new ArrayList<TrackScene.Strip>();
		for (TrackScene.Strip strip : scene.strips)
			if (strip.part == TrackScene.Part.SIDE)
				sides.add(strip);

		FloatList triangles = new FloatList(), colors = new FloatList();
		for (int r = 0; r < runoffs.size(); r++)
		{
			double[][] points = outlines.get(r);
			// only outlines: a run-off mapped as a line has nothing to lay
			if (!used[r] || !runoffs.get(r).area || points.length < 4)
				continue;
			Path2D.Double outline = new Path2D.Double(Path2D.WIND_EVEN_ODD);
			outline.moveTo(points[0][0], points[0][1]);
			for (int j = 1; j < points.length; j++)
				outline.lineTo(points[j][0], points[j][1]);
			outline.closePath();
			Area runoff = new Area(outline);
			Rectangle2D bounds = runoff.getBounds2D();
			float[] color = color(runoffs.get(r));
			for (TrackScene.Strip strip : sides)
			{
				int[] t = strip.triangles();
				for (int k = 0; k + 2 < t.length; k += 3)
				{
					double ax = strip.x(t[k]), ay = strip.y(t[k]), bx = strip.x(t[k + 1]), by = strip.y(t[k + 1]), cx = strip.x(t[k + 2]),
						cy = strip.y(t[k + 2]);
					double minX = Math.min(ax, Math.min(bx, cx)), maxX = Math.max(ax, Math.max(bx, cx));
					double minY = Math.min(ay, Math.min(by, cy)), maxY = Math.max(ay, Math.max(by, cy));
					if (maxX < bounds.getMinX() || minX > bounds.getMaxX() || maxY < bounds.getMinY() || minY > bounds.getMaxY())
						continue;
					// the plane the triangle is in: the pieces take its heights
					double det = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy);
					if (Math.abs(det) < 1e-9)
						continue;
					double az = strip.z(t[k]), bz = strip.z(t[k + 1]), cz = strip.z(t[k + 2]);
					Path2D.Double triangle = new Path2D.Double();
					triangle.moveTo(ax, ay);
					triangle.lineTo(bx, by);
					triangle.lineTo(cx, cy);
					triangle.closePath();
					Area piece = new Area(triangle);
					piece.intersect(runoff);
					if (piece.isEmpty())
						continue;
					for (List<double[]> polygon : polygons(piece))
						for (double[][] tri : triangulate(polygon))
						{
							for (double[] p : tri)
							{
								double l1 = ((by - cy) * (p[0] - cx) + (cx - bx) * (p[1] - cy)) / det;
								double l2 = ((cy - ay) * (p[0] - cx) + (ax - cx) * (p[1] - cy)) / det;
								double z = l1 * az + l2 * bz + (1 - l1 - l2) * cz;
								triangles.add((float) p[0], (float) p[1], (float) z + LIFT);
							}
							colors.add(color[0], color[1], color[2]);
						}
				}
			}
		}
		return triangles.size() == 0 ? EMPTY : new RunoffLayer(triangles.toArray(), colors.toArray());
	}

	/** @return the color a run-off is drawn in: its painted color (surface:colour), else its surface's */
	private static float[] color(Barriers.Runoff runoff)
	{
		java.awt.Color painted = Barriers.colour(runoff.colour);
		if (painted != null)
			return painted.getRGBColorComponents(null);
		String surface = runoff.surface;
		if ("concrete".equals(surface))
			return new float[] { 0.74f, 0.74f, 0.71f };
		// asphalt, the default
		return new float[] { 0.30f, 0.31f, 0.33f };
	}

	/** @return an area's outlines, each its corners (not closed again) */
	private static List<List<double[]>> polygons(Area area)
	{
		List<List<double[]>> polygons = new ArrayList<List<double[]>>();
		List<double[]> polygon = null;
		double[] c = new double[6];
		for (PathIterator it = area.getPathIterator(null); !it.isDone(); it.next())
		{
			switch (it.currentSegment(c))
			{
			case PathIterator.SEG_MOVETO:
				polygon = new ArrayList<double[]>();
				polygons.add(polygon);
				polygon.add(new double[] { c[0], c[1] });
				break;
			case PathIterator.SEG_LINETO:
				if (polygon != null)
					polygon.add(new double[] { c[0], c[1] });
				break;
			default:
				break;
			}
		}
		return polygons;
	}

	/** @return a polygon's triangles, cut off one corner at a time (ear clipping) */
	static List<double[][]> triangulate(List<double[]> corners)
	{
		List<double[]> p = new ArrayList<double[]>();
		for (double[] q : corners)
			if (p.isEmpty() || !near(p.get(p.size() - 1), q))
				p.add(q);
		while (p.size() > 1 && near(p.get(0), p.get(p.size() - 1)))
			p.remove(p.size() - 1);
		List<double[][]> out = new ArrayList<double[][]>();
		if (p.size() < 3)
			return out;
		// counter-clockwise
		double area = 0;
		for (int i = 0; i < p.size(); i++)
		{
			double[] a = p.get(i), b = p.get((i + 1) % p.size());
			area += a[0] * b[1] - b[0] * a[1];
		}
		if (area < 0)
			java.util.Collections.reverse(p);
		int guard = p.size() * p.size() + 10;
		while (p.size() > 3 && guard-- > 0)
		{
			boolean cut = false;
			for (int i = 0; i < p.size() && !cut; i++)
			{
				double[] a = p.get((i + p.size() - 1) % p.size()), b = p.get(i), c = p.get((i + 1) % p.size());
				double cross = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
				if (cross <= 1e-12)
					continue; // not convex there
				boolean empty = true;
				for (double[] q : p)
					if (q != a && q != b && q != c && inside(q, a, b, c))
					{
						empty = false;
						break;
					}
				if (!empty)
					continue;
				out.add(new double[][] { a, b, c });
				p.remove(i);
				cut = true;
			}
			if (!cut)
				break;
		}
		// what's left (a triangle, or a few points in a line), as a fan
		for (int i = 1; i + 1 < p.size(); i++)
			out.add(new double[][] { p.get(0), p.get(i), p.get(i + 1) });
		return out;
	}

	private static boolean near(double[] a, double[] b)
	{
		return Math.abs(a[0] - b[0]) < 1e-9 && Math.abs(a[1] - b[1]) < 1e-9;
	}

	/** @return whether q is inside triangle a, b, c (counter-clockwise), or on its edges */
	private static boolean inside(double[] q, double[] a, double[] b, double[] c)
	{
		double d1 = (b[0] - a[0]) * (q[1] - a[1]) - (b[1] - a[1]) * (q[0] - a[0]);
		double d2 = (c[0] - b[0]) * (q[1] - b[1]) - (c[1] - b[1]) * (q[0] - b[0]);
		double d3 = (a[0] - c[0]) * (q[1] - c[1]) - (a[1] - c[1]) * (q[0] - c[0]);
		return d1 >= 0 && d2 >= 0 && d3 >= 0;
	}

	/** a growing list of floats */
	private static final class FloatList
	{
		private float[]	values	= new float[256];
		private int		size;

		void add(float... v)
		{
			if (size + v.length > values.length)
				values = java.util.Arrays.copyOf(values, Math.max(values.length * 2, size + v.length));
			System.arraycopy(v, 0, values, size, v.length);
			size += v.length;
		}

		int size()
		{
			return size;
		}

		float[] toArray()
		{
			return java.util.Arrays.copyOf(values, size);
		}
	}
}
