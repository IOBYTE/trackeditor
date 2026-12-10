/*
 *   Grandstands3D.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package gui.view3d;

import java.util.ArrayList;
import java.util.List;

import utils.geo.Barriers;

/**
 * OpenStreetMap's grandstands (building=grandstand or building:part=grandstand), for
 * the 3D view: stepped seating rather than a box,
 * made here from the outline alone (no model or texture files). The smallest
 * rectangle around the outline, whatever its shape, gives its length and depth; the long side
 * nearest the track is its front. From a front wall about FRONT_WALL high, rows about
 * ROW deep step up to the back, as high as OpenStreetMap says the stand is (its
 * kind's height when it doesn't): each a concrete tread and, rising to it, a riser
 * in the seats' colour (building:colour when OpenStreetMap has one). Side walls
 * close the steps, a back wall the back, and a steel railing runs along the back
 * and down both sides.
 */
final class Grandstands3D
{
	/** a row's depth, about, m */
	static final double		ROW			= 0.85;
	/** the front wall's height (at most a third of the stand's), m */
	static final double		FRONT_WALL	= 1.0;
	/** the lowest a row's step may be, m: a lower stand has fewer, deeper rows */
	static final double		MIN_RISE	= 0.25;
	/** the railing's height above what it's on, and how far apart its posts are, m */
	static final double		RAIL_HEIGHT	= 1.0, POST_EVERY = 2.0;
	/** the railing's bars' thickness, m */
	static final double		BAR			= 0.05;

	static final float[]	CONCRETE	= { 0.70f, 0.69f, 0.66f };
	static final float[]	SEATS		= { 0.18f, 0.33f, 0.62f };
	static final float[]	STEEL		= { 0.50f, 0.51f, 0.53f };

	private Grandstands3D()
	{
	}

	/** A stand's place: its front's middle, the way along it and the way back from it (unit), its length and depth, m. */
	static final class Place
	{
		final double[]	front, along, back;
		final double	length, depth;

		Place(double[] front, double[] along, double[] back, double length, double depth)
		{
			this.front = front;
			this.along = along;
			this.back = back;
			this.length = length;
			this.depth = depth;
		}

		/** @return the point a along the stand from its middle, s back from its front, at height h: x, y, z (m) */
		double[] at(double a, double s, double h)
		{
			return new double[] { front[0] + along[0] * a + back[0] * s, front[1] + along[1] * a + back[1] * s, h };
		}
	}

	/**
	 * @param ring the outline (x, y, m), counterclockwise
	 * @param track the track's middle points (x, y, m), to face
	 * @return where the stand is and which way it faces, on the smallest rectangle
	 *         around its outline (whatever its shape), or null when it's too small to be one
	 */
	static Place place(double[][] ring, List<double[]> track)
	{
		// the smallest rectangle around it, square to one of its sides
		double best = Double.POSITIVE_INFINITY;
		double[] bu = null;
		double[] lo = null, hi = null;
		for (int k = 0; k < ring.length; k++)
		{
			double[] p = ring[k], q = ring[(k + 1) % ring.length];
			double l = Math.hypot(q[0] - p[0], q[1] - p[1]);
			if (l < 1e-6)
				continue;
			double[] u = { (q[0] - p[0]) / l, (q[1] - p[1]) / l };
			double a0 = Double.POSITIVE_INFINITY, a1 = Double.NEGATIVE_INFINITY, b0 = a0, b1 = a1;
			for (double[] r : ring)
			{
				double a = r[0] * u[0] + r[1] * u[1], b = -r[0] * u[1] + r[1] * u[0];
				a0 = Math.min(a0, a);
				a1 = Math.max(a1, a);
				b0 = Math.min(b0, b);
				b1 = Math.max(b1, b);
			}
			double area = (a1 - a0) * (b1 - b0);
			if (area < best)
			{
				best = area;
				bu = u;
				lo = new double[] { a0, b0 };
				hi = new double[] { a1, b1 };
			}
		}
		if (bu == null)
			return null;
		double la = hi[0] - lo[0], lb = hi[1] - lo[1];
		// its length along its longer side
		double[] along, across;
		double length, depth, ca = (lo[0] + hi[0]) / 2, cb = (lo[1] + hi[1]) / 2;
		double[] perp = { -bu[1], bu[0] };
		double[] center = { bu[0] * ca + perp[0] * cb, bu[1] * ca + perp[1] * cb };
		if (la >= lb)
		{
			along = bu;
			across = perp;
			length = la;
			depth = lb;
		}
		else
		{
			along = perp;
			across = bu;
			length = lb;
			depth = la;
		}
		if (length < 2 || depth < 1)
			return null;
		// its front: the long side nearer the track
		double[] near = null;
		double nearest = Double.POSITIVE_INFINITY;
		for (double[] t : track)
		{
			double d = (t[0] - center[0]) * (t[0] - center[0]) + (t[1] - center[1]) * (t[1] - center[1]);
			if (d < nearest)
			{
				nearest = d;
				near = t;
			}
		}
		double[] toFront = across;
		if (near != null && (near[0] - center[0]) * across[0] + (near[1] - center[1]) * across[1] < 0)
			toFront = new double[] { -across[0], -across[1] };
		double[] front = { center[0] + toFront[0] * depth / 2, center[1] + toFront[1] * depth / 2 };
		double[] back = { -toFront[0], -toFront[1] };
		// back a quarter turn counterclockwise from along (seen from above): the faces
		// (add's corners) are counterclockwise seen from outside only that way round
		if (along[0] * back[1] - along[1] * back[0] < 0)
			along = new double[] { -along[0], -along[1] };
		return new Place(front, along, back, length, depth);
	}

	/**
	 * Adds a stand's faces to the strips.
	 *
	 * @param ground its bottom's height, m
	 * @param height how high it is to its top row (the back wall's top), m
	 * @param concrete, seats, steel the strips its parts go in, with their triangles
	 */
	static void add(Place s, double ground, double height, Mesh concrete, Mesh seats, Mesh steel)
	{
		double front = Math.min(FRONT_WALL, height / 3);
		int rows = Math.max(1, (int) Math.round(s.depth / ROW));
		if ((height - front) / rows < MIN_RISE)
			rows = Math.max(1, (int) Math.floor((height - front) / MIN_RISE));
		double tread = s.depth / rows, rise = (height - front) / rows;
		double half = s.length / 2;

		// the front wall, facing the track
		concrete.quad(s.at(-half, 0, ground), s.at(half, 0, ground), s.at(half, 0, ground + front), s.at(-half, 0, ground + front));
		double below = ground + front;
		for (int k = 0; k < rows; k++)
		{
			double h = ground + front + (k + 1) * rise, s0 = k * tread, s1 = (k + 1) * tread;
			// the riser up to the row, in the seats' colour, facing the track
			seats.quad(s.at(-half, s0, below), s.at(half, s0, below), s.at(half, s0, h), s.at(-half, s0, h));
			// the row's tread, facing up
			concrete.quad(s.at(-half, s0, h), s.at(half, s0, h), s.at(half, s1, h), s.at(-half, s1, h));
			// the sides under it, facing out
			concrete.quad(s.at(half, s0, ground), s.at(half, s1, ground), s.at(half, s1, h), s.at(half, s0, h));
			concrete.quad(s.at(-half, s1, ground), s.at(-half, s0, ground), s.at(-half, s0, h), s.at(-half, s1, h));
			below = h;
		}
		double top = ground + height;
		// the back wall, facing away from the track
		concrete.quad(s.at(half, s.depth, ground), s.at(-half, s.depth, ground), s.at(-half, s.depth, top), s.at(half, s.depth, top));

		// the railing: along the back, and down each side from the back to the front row
		double first = ground + front + rise;
		railing(steel, s, new double[] { -half, s.depth, top }, new double[] { half, s.depth, top });
		railing(steel, s, new double[] { half, s.depth, top }, new double[] { half, tread / 2, first });
		railing(steel, s, new double[] { -half, tread / 2, first }, new double[] { -half, s.depth, top });
	}

	/** a railing along a stand's edge from p to q (along, back from the front, height: m): posts and two rails */
	private static void railing(Mesh steel, Place s, double[] p, double[] q)
	{
		double length = Math.hypot(Math.hypot(q[0] - p[0], q[1] - p[1]), q[2] - p[2]);
		int bays = Math.max(1, (int) Math.round(length / POST_EVERY));
		for (int i = 0; i <= bays; i++)
		{
			double t = (double) i / bays;
			double[] at = { p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t, p[2] + (q[2] - p[2]) * t };
			steel.bar(s, at, new double[] { at[0], at[1], at[2] + RAIL_HEIGHT });
		}
		for (double h : new double[] { RAIL_HEIGHT / 2, RAIL_HEIGHT })
			steel.bar(s, new double[] { p[0], p[1], p[2] + h }, new double[] { q[0], q[1], q[2] + h });
	}

	/** A strip and its triangles, added to a face at a time. */
	static final class Mesh
	{
		final TrackScene.Strip	strip;
		final List<Integer>		triangles	= new ArrayList<Integer>();

		Mesh(TrackScene.Strip strip)
		{
			this.strip = strip;
		}

		/** a four-cornered face, its corners counterclockwise seen from the side it faces */
		void quad(double[] a, double[] b, double[] c, double[] d)
		{
			int at = strip.size();
			strip.add(0, 0, (float) a[0], (float) a[1], (float) a[2]);
			strip.add(1, 0, (float) b[0], (float) b[1], (float) b[2]);
			strip.add(1, 1, (float) c[0], (float) c[1], (float) c[2]);
			strip.add(0, 1, (float) d[0], (float) d[1], (float) d[2]);
			triangles.add(at);
			triangles.add(at + 1);
			triangles.add(at + 2);
			triangles.add(at);
			triangles.add(at + 2);
			triangles.add(at + 3);
		}

		/** a square bar BAR thick from p to q (along, back from the front, height: m), its four sides */
		void bar(Place s, double[] p, double[] q)
		{
			double[] a = s.at(p[0], p[1], p[2]), b = s.at(q[0], q[1], q[2]);
			double[] d = { b[0] - a[0], b[1] - a[1], b[2] - a[2] };
			double n = Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
			if (n < 1e-9)
				return;
			d = new double[] { d[0] / n, d[1] / n, d[2] / n };
			double[] up = Math.abs(d[2]) < 0.9 ? new double[] { 0, 0, 1 } : new double[] { 1, 0, 0 };
			double[] side = unit(cross(d, up));
			up = unit(cross(side, d));
			double r = BAR / 2;
			double[][] o = new double[4][];
			int[][] sign = { { 1, 1 }, { -1, 1 }, { -1, -1 }, { 1, -1 } };
			for (int i = 0; i < 4; i++)
				o[i] = new double[] { (side[0] * sign[i][0] + up[0] * sign[i][1]) * r, (side[1] * sign[i][0] + up[1] * sign[i][1]) * r,
					(side[2] * sign[i][0] + up[2] * sign[i][1]) * r };
			for (int i = 0; i < 4; i++)
			{
				double[] o0 = o[i], o1 = o[(i + 1) % 4];
				// each side facing out from the bar's middle
				double[] c0 = add(a, o0), c1 = add(a, o1), c2 = add(b, o1), c3 = add(b, o0);
				double[] out = { (o0[0] + o1[0]) / 2, (o0[1] + o1[1]) / 2, (o0[2] + o1[2]) / 2 };
				double[] nrm = cross(sub(c1, c0), sub(c2, c0));
				if (nrm[0] * out[0] + nrm[1] * out[1] + nrm[2] * out[2] >= 0)
					quad(c0, c1, c2, c3);
				else
					quad(c1, c0, c3, c2);
			}
		}

		void finish()
		{
			int[] t = new int[triangles.size()];
			for (int i = 0; i < t.length; i++)
				t[i] = triangles.get(i);
			strip.setTriangles(t);
		}
	}

	private static double[] cross(double[] a, double[] b)
	{
		return new double[] { a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0] };
	}

	private static double[] unit(double[] a)
	{
		double n = Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]);
		return new double[] { a[0] / n, a[1] / n, a[2] / n };
	}

	private static double[] add(double[] a, double[] b)
	{
		return new double[] { a[0] + b[0], a[1] + b[1], a[2] + b[2] };
	}

	private static double[] sub(double[] a, double[] b)
	{
		return new double[] { a[0] - b[0], a[1] - b[1], a[2] - b[2] };
	}

	/**
	 * @return whether a building is a grandstand (building=grandstand, or a part of one),
	 *         drawn as one; bleachers (leisure=bleachers) stay boxes for now: at the tracks
	 *         looked at so far they're the sports fields', not the circuit's
	 */
	static boolean is(Barriers.Building b)
	{
		return b.kind != null && "grandstand".equalsIgnoreCase(b.kind);
	}
}
