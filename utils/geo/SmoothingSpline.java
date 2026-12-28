package utils.geo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * A smoothing spline through a line's points (OpenStreetMap's): a cubic spline,
 * the curve with the least bending (the integral of its second derivative
 * squared) that keeps within a tolerance of each point, and goes exactly through
 * its corners. A corner is a point the line turns at sharply (more than
 * CORNER_ANGLE) between two pieces at least CORNER_ARM long, such as where a pit
 * exit merges with the track: the line is smoothed between corners, not across
 * them, a piece of the curve between each two.
 * <p>
 * Each piece is a parametric cubic spline, x and y each a cubic between each two
 * of its knots, with the same first and second derivatives either side of each
 * knot (round a closed line with no corners, its end too). The knots are the
 * line's points, and guide points along its long straight pieces and wherever the
 * curve would stray from a piece of the line further than the line's bend there
 * explains (as before a tight bend at the end of a short straight), the parameter
 * the distance along the line through them. It's Reinsch's smoothing spline: the
 * least of the bending times a weight plus each point's distance from its knot
 * squared (in tolerances), the weight the most that keeps every point within its
 * tolerance. The spline is its knots' positions and second derivatives
 * (Piece): the curve is worked out exactly from them anywhere along it (at,
 * tangent, curvature), nothing in between interpolated; saved and read again
 * (write, read) it's the same curve.
 */
public final class SmoothingSpline
{
	/** how far the curve may be from the line's points, m, by default */
	public static final double	TOLERANCE		= 0.2;
	/** how sharply the line must turn at a point for it to be a corner, degrees */
	public static final double	CORNER_ANGLE	= 40;
	/** how long the pieces either side of a corner must be, m: a sharp turn between shorter ones is a bend drawn coarsely */
	public static final double	CORNER_ARM		= 3;
	/** how far apart the curve's samples (Curve.x, y) are, m: for drawing and checking, the curve itself being exact */
	public static final double	SPACING			= 0.5;
	/**
	 * a piece of the line longer than this, m, is a straight the curve follows: it
	 * gets a guide point every GUIDE_SPACING along it, which the curve keeps within
	 * GUIDE_TOLERANCE of (else across a long gap between two bends the smoothest
	 * curve would swing far off the line)
	 */
	public static final double	GUIDE_GAP		= 30, GUIDE_SPACING = 15, GUIDE_TOLERANCE = 1;
	/**
	 * how many times at most a piece is smoothed again with guide points where its
	 * curve strays from the line: between two points, a curve may be off the
	 * straight line between them by the sagitta of an arc that turns as the line
	 * does at the two points (half each), and the tolerance. Further than that, a
	 * guide point goes on the line where the curve is furthest off it (no nearer
	 * either point than STRAY_GUIDE_GAP), held that near, and the piece is
	 * smoothed again.
	 */
	static final int			STRAY_ROUNDS	= 8;
	/** how close to a point or another guide point a guide point for a stray curve may be, m (one nearer is held closer instead) */
	static final double			STRAY_GUIDE_GAP	= 1;
	/** how many places along each span between knots the curve's stray is measured at */
	private static final int	STRAY_SAMPLES	= 12;

	/**
	 * A piece of a curve: a cubic spline through its knots, from its first knot to
	 * its last. A closed curve's one piece (no corners) has its first knot again at
	 * its end.
	 */
	public static final class Piece
	{
		/** each knot's parameter: how far along the line it is, m (the distance along the line's straight pieces) */
		public final double[]	t;
		/** each knot's position, m */
		public final double[]	x, y;
		/** the curve's second derivatives at each knot (d2x/dt2, d2y/dt2) */
		public final double[]	ddx, ddy;
		/** for each knot, the line's point it's at or after (the index of the point given) */
		public final int[]		point;
		/** how far along the curve each knot is from the piece's start, m */
		final double[]			s;

		public Piece(double[] t, double[] x, double[] y, double[] ddx, double[] ddy, int[] point)
		{
			this.t = t;
			this.x = x;
			this.y = y;
			this.ddx = ddx;
			this.ddy = ddy;
			this.point = point;
			s = new double[t.length];
			for (int i = 0; i + 1 < t.length; i++)
				s[i + 1] = s[i] + arc(i, t[i + 1] - t[i]);
		}

		/** @return how long the piece is, m */
		public double length()
		{
			return s[s.length - 1];
		}

		/** @return x, y, dx/dt, dy/dt, d2x/dt2, d2y/dt2 at u along the span from knot i (0 to its length) */
		double[] eval(int i, double u)
		{
			double h = t[i + 1] - t[i], a = (h - u) / h, b = u / h;
			double[] r = new double[6];
			r[0] = a * x[i] + b * x[i + 1] + ((a * a * a - a) * ddx[i] + (b * b * b - b) * ddx[i + 1]) * h * h / 6;
			r[1] = a * y[i] + b * y[i + 1] + ((a * a * a - a) * ddy[i] + (b * b * b - b) * ddy[i + 1]) * h * h / 6;
			r[2] = (x[i + 1] - x[i]) / h + (-(3 * a * a - 1) * ddx[i] + (3 * b * b - 1) * ddx[i + 1]) * h / 6;
			r[3] = (y[i + 1] - y[i]) / h + (-(3 * a * a - 1) * ddy[i] + (3 * b * b - 1) * ddy[i + 1]) * h / 6;
			r[4] = a * ddx[i] + b * ddx[i + 1];
			r[5] = a * ddy[i] + b * ddy[i + 1];
			return r;
		}

		/** @return the span from knot i's cubics, x(u) = c[0] + c[1] u + c[2] u^2 + c[3] u^3 and y(u) the same with c[4] to c[7] */
		double[] cubics(int i)
		{
			double h = t[i + 1] - t[i];
			double[] c = new double[8];
			c[0] = x[i];
			c[1] = (x[i + 1] - x[i]) / h - h * (2 * ddx[i] + ddx[i + 1]) / 6;
			c[2] = ddx[i] / 2;
			c[3] = (ddx[i + 1] - ddx[i]) / (6 * h);
			c[4] = y[i];
			c[5] = (y[i + 1] - y[i]) / h - h * (2 * ddy[i] + ddy[i + 1]) / 6;
			c[6] = ddy[i] / 2;
			c[7] = (ddy[i + 1] - ddy[i]) / (6 * h);
			return c;
		}

		private static final double[]	GAUSS_X	= { -0.9061798459386640, -0.5384693101056831, 0, 0.5384693101056831, 0.9061798459386640 };
		private static final double[]	GAUSS_W	= { 0.2369268850561891, 0.4786286704993665, 0.5688888888888889, 0.4786286704993665, 0.2369268850561891 };

		/** @return how long the curve is from knot i to u along its span, m (Gauss-Legendre, two halves of five points) */
		double arc(int i, double u)
		{
			double sum = 0;
			for (int half = 0; half < 2; half++)
			{
				double a = u * half / 2, b = u * (half + 1) / 2, m = (a + b) / 2, r = (b - a) / 2;
				for (int k = 0; k < 5; k++)
				{
					double[] e = eval(i, m + r * GAUSS_X[k]);
					sum += GAUSS_W[k] * r * Math.hypot(e[2], e[3]);
				}
			}
			return sum;
		}

		/** @return the span and the parameter along it (from its knot) that's along the piece's curve, m */
		double[] locate(double along)
		{
			int n = t.length;
			along = Math.max(0, Math.min(s[n - 1], along));
			int lo = 0, hi = n - 1;
			while (hi - lo > 1)
			{
				int mid = (lo + hi) >>> 1;
				if (s[mid] <= along)
					lo = mid;
				else
					hi = mid;
			}
			double h = t[lo + 1] - t[lo], want = along - s[lo], span = s[lo + 1] - s[lo];
			double u = span > 0 ? want / span * h : 0;
			for (int it = 0; it < 8; it++)
			{
				double[] e = eval(lo, u);
				double speed = Math.hypot(e[2], e[3]);
				if (speed < 1e-12)
					break;
				double next = Math.max(0, Math.min(h, u - (arc(lo, u) - want) / speed));
				boolean done = Math.abs(next - u) < 1e-10;
				u = next;
				if (done)
					break;
			}
			return new double[] { lo, u };
		}
	}

	/** the curve: its pieces, and samples SPACING apart along it */
	public static final class Curve
	{
		/** the curve's samples, about SPACING apart (a closed curve's first not again at its end), for drawing and checking */
		public final double[]		x, y;
		/** for each sample, the line's point it's at or after (the index of the point given) */
		public final int[]			piece;
		/** the line's points that are corners */
		public final List<Integer>	corners;
		/** the curve's pieces, one after the other (round a closed curve, the last's end the first's start) */
		public final List<Piece>	pieces;
		/** whether the curve goes round */
		public final boolean		closed;
		/** how far along the curve each piece starts, m, and (last) how long it is */
		private final double[]		start;

		public Curve(List<Piece> pieces, boolean closed, List<Integer> corners)
		{
			this.pieces = pieces;
			this.closed = closed;
			this.corners = corners;
			start = new double[pieces.size() + 1];
			for (int k = 0; k < pieces.size(); k++)
				start[k + 1] = start[k] + pieces.get(k).length();
			// the samples
			List<double[]> out = new ArrayList<double[]>();
			List<Integer> on = new ArrayList<Integer>();
			for (int k = 0; k < pieces.size(); k++)
			{
				Piece p = pieces.get(k);
				int n = Math.max(1, (int) Math.round(p.length() / SPACING));
				boolean last = !closed && k == pieces.size() - 1;
				for (int j = 0; j < (last ? n + 1 : n); j++)
				{
					double[] where = p.locate(p.length() * j / n);
					int i = (int) where[0];
					double[] e = p.eval(i, where[1]);
					out.add(new double[] { e[0], e[1] });
					on.add(p.point[i]);
				}
			}
			x = new double[out.size()];
			y = new double[out.size()];
			piece = new int[out.size()];
			for (int i = 0; i < x.length; i++)
			{
				x[i] = out.get(i)[0];
				y[i] = out.get(i)[1];
				piece[i] = on.get(i);
			}
		}

		/** @return how long the curve is, m */
		public double length()
		{
			return start[start.length - 1];
		}

		/** @return the piece, its span and the parameter along it that's along the curve (round again past a closed one's end) */
		private double[] locate(double along)
		{
			double total = length();
			if (closed && total > 0)
				along = ((along % total) + total) % total;
			else
				along = Math.max(0, Math.min(total, along));
			int k = 0;
			while (k < pieces.size() - 1 && start[k + 1] <= along)
				k++;
			double[] where = pieces.get(k).locate(along - start[k]);
			return new double[] { k, where[0], where[1] };
		}

		private double[] eval(double along)
		{
			double[] w = locate(along);
			return pieces.get((int) w[0]).eval((int) w[1], w[2]);
		}

		/** @return x and y of the curve along it, m */
		public double[] at(double along)
		{
			double[] e = eval(along);
			return new double[] { e[0], e[1] };
		}

		/** @return the way the curve goes along it: x and y of a unit vector */
		public double[] tangent(double along)
		{
			double[] e = eval(along);
			double l = Math.hypot(e[2], e[3]);
			return l > 0 ? new double[] { e[2] / l, e[3] / l } : new double[] { 1, 0 };
		}

		/** @return how much the curve turns along it, 1/m, to the left positive */
		public double curvature(double along)
		{
			double[] e = eval(along);
			double v = Math.hypot(e[2], e[3]);
			return v > 0 ? (e[2] * e[5] - e[3] * e[4]) / (v * v * v) : 0;
		}

		/**
		 * @return how far along the curve its nearest point to (px, py) is, m: near
		 *         the nearest sample, then exactly on the curve (where the way to the
		 *         point is square to it)
		 */
		public double nearest(double px, double py)
		{
			int best = 0;
			double d = Double.POSITIVE_INFINITY;
			for (int i = 0; i < x.length; i++)
			{
				double e = (x[i] - px) * (x[i] - px) + (y[i] - py) * (y[i] - py);
				if (e < d)
				{
					d = e;
					best = i;
				}
			}
			double total = length(), step = x.length > 0 ? total / (closed ? x.length : Math.max(1, x.length - 1)) : total;
			// the samples are evenly along each piece: the nearest one's place, near enough to start from
			double along = sampleAlong(best);
			double lo = along - 2 * step, hi = along + 2 * step;
			if (!closed)
			{
				lo = Math.max(0, lo);
				hi = Math.min(total, hi);
			}
			// golden section on the distance squared (it has one least between neighbouring samples)
			double g = (Math.sqrt(5) - 1) / 2;
			double a = hi - g * (hi - lo), b = lo + g * (hi - lo), fa = squared(a, px, py), fb = squared(b, px, py);
			for (int it = 0; it < 80 && hi - lo > 1e-9; it++)
			{
				if (fa < fb)
				{
					hi = b;
					b = a;
					fb = fa;
					a = hi - g * (hi - lo);
					fa = squared(a, px, py);
				}
				else
				{
					lo = a;
					a = b;
					fa = fb;
					b = lo + g * (hi - lo);
					fb = squared(b, px, py);
				}
			}
			double at = (lo + hi) / 2;
			return closed && total > 0 ? ((at % total) + total) % total : at;
		}

		/** @return how far (px, py) is from the curve, m */
		public double distance(double px, double py)
		{
			return Math.sqrt(squared(nearest(px, py), px, py));
		}

		private double squared(double along, double px, double py)
		{
			double[] p = at(along);
			return (p[0] - px) * (p[0] - px) + (p[1] - py) * (p[1] - py);
		}

		/** @return how far along the curve sample i is */
		private double sampleAlong(int i)
		{
			int k = 0, first = 0;
			for (; k < pieces.size(); k++)
			{
				Piece p = pieces.get(k);
				int n = Math.max(1, (int) Math.round(p.length() / SPACING));
				boolean last = !closed && k == pieces.size() - 1;
				int count = last ? n + 1 : n;
				if (i < first + count)
					return start[k] + p.length() * (i - first) / n;
				first += count;
			}
			return length();
		}

		/** @return the line's point the curve is at or after along it (the index of the point given) */
		public int pointAt(double along)
		{
			double[] w = locate(along);
			return pieces.get((int) w[0]).point[(int) w[1]];
		}

		/**
		 * @return the curve moved: x' = a x + b y + e, y' = c x + d y + f (a turn, a
		 *         move and slight scaling, such as from one map frame to another), the
		 *         same curve exactly in the new frame
		 */
		public Curve transformed(double a, double b, double c, double d, double e, double f)
		{
			List<Piece> moved = new ArrayList<Piece>();
			for (Piece p : pieces)
			{
				int n = p.t.length;
				double[] x = new double[n], y = new double[n], ddx = new double[n], ddy = new double[n];
				for (int i = 0; i < n; i++)
				{
					x[i] = a * p.x[i] + b * p.y[i] + e;
					y[i] = c * p.x[i] + d * p.y[i] + f;
					ddx[i] = a * p.ddx[i] + b * p.ddy[i];
					ddy[i] = c * p.ddx[i] + d * p.ddy[i];
				}
				moved.add(new Piece(p.t.clone(), x, y, ddx, ddy, p.point.clone()));
			}
			return new Curve(moved, closed, new ArrayList<Integer>(corners));
		}

		/** @return the curve as JSON (read reads it): its knots' parameters, positions and second derivatives, piece by piece */
		public String toJson()
		{
			StringBuilder b = new StringBuilder();
			b.append("{\"closed\":").append(closed).append(",\"corners\":").append(corners.toString().replace(" ", "")).append(",\"pieces\":[");
			for (int k = 0; k < pieces.size(); k++)
			{
				Piece p = pieces.get(k);
				b.append(k == 0 ? "" : ",").append("\n{");
				numbers(b, "t", p.t, false);
				numbers(b.append(','), "x", p.x, false);
				numbers(b.append(','), "y", p.y, false);
				numbers(b.append(','), "ddx", p.ddx, true);
				numbers(b.append(','), "ddy", p.ddy, true);
				b.append(",\"point\":[");
				for (int i = 0; i < p.point.length; i++)
					b.append(i == 0 ? "" : ",").append(p.point[i]);
				b.append("]}");
			}
			return b.append("]}").toString();
		}

		private static void numbers(StringBuilder b, String name, double[] v, boolean small)
		{
			b.append('"').append(name).append("\":[");
			for (int i = 0; i < v.length; i++)
				b.append(i == 0 ? "" : ",").append(small ? String.format(Locale.US, "%.15g", v[i]) : String.format(Locale.US, "%.9f", v[i]));
			b.append(']');
		}

		/** @return the curve toJson wrote, parsed (Json) */
		public static Curve read(Object json)
		{
			List<Piece> pieces = new ArrayList<Piece>();
			for (Object o : Json.array(json, "pieces"))
				pieces.add(new Piece(doubles(o, "t"), doubles(o, "x"), doubles(o, "y"), doubles(o, "ddx"), doubles(o, "ddy"), ints(o, "point")));
			List<Integer> corners = new ArrayList<Integer>();
			for (Object c : Json.array(json, "corners"))
				corners.add(((Double) c).intValue());
			Object closed = json instanceof java.util.Map ? ((java.util.Map<?, ?>) json).get("closed") : null;
			return new Curve(pieces, Boolean.TRUE.equals(closed), corners);
		}

		private static double[] doubles(Object o, String name)
		{
			List<Object> a = Json.array(o, name);
			double[] v = new double[a.size()];
			for (int i = 0; i < v.length; i++)
				v[i] = (Double) a.get(i);
			return v;
		}

		private static int[] ints(Object o, String name)
		{
			List<Object> a = Json.array(o, name);
			int[] v = new int[a.size()];
			for (int i = 0; i < v.length; i++)
				v[i] = ((Double) a.get(i)).intValue();
			return v;
		}
	}

	/**
	 * Where rays from points meet curves (a road's edges): the nearest along each,
	 * worked out on the curves' cubics exactly.
	 */
	public static final class Index
	{
		private static final double					CELL	= 25;
		private final List<Piece>					pieceOf	= new ArrayList<Piece>();
		private final List<Integer>					spanOf	= new ArrayList<Integer>();
		private final java.util.Map<Long, List<Integer>>	grid	= new java.util.HashMap<Long, List<Integer>>();
		private int[]								seen;
		private int									stamp;

		public Index(List<Curve> curves)
		{
			for (Curve c : curves)
				for (Piece p : c.pieces)
					for (int i = 0; i + 1 < p.t.length; i++)
					{
						// the span's Bezier control points: the curve is inside their box
						double h = p.t[i + 1] - p.t[i];
						double[] e0 = p.eval(i, 0), e1 = p.eval(i, h);
						double[] bx = { e0[0], e0[0] + e0[2] * h / 3, e1[0] - e1[2] * h / 3, e1[0] };
						double[] by = { e0[1], e0[1] + e0[3] * h / 3, e1[1] - e1[3] * h / 3, e1[1] };
						int id = pieceOf.size();
						pieceOf.add(p);
						spanOf.add(i);
						for (long cx = cell(min(bx)); cx <= cell(max(bx)); cx++)
							for (long cy = cell(min(by)); cy <= cell(max(by)); cy++)
								grid.computeIfAbsent(key(cx, cy), k -> new ArrayList<Integer>()).add(id);
					}
			seen = new int[pieceOf.size()];
		}

		/** @return whether there are no curves */
		public boolean isEmpty()
		{
			return pieceOf.isEmpty();
		}

		/**
		 * @param dx the way the ray goes: a unit vector's x
		 * @param dy and its y
		 * @return how far along the ray from (ox, oy) the nearest curve is, between
		 *         from and to (m), or NaN for none
		 */
		public synchronized double ray(double ox, double oy, double dx, double dy, double from, double to)
		{
			double qx = ox + dx * to, qy = oy + dy * to;
			double best = Double.NaN;
			stamp++;
			for (long cx = cell(Math.min(ox, qx)); cx <= cell(Math.max(ox, qx)); cx++)
				for (long cy = cell(Math.min(oy, qy)); cy <= cell(Math.max(oy, qy)); cy++)
				{
					List<Integer> ids = grid.get(key(cx, cy));
					if (ids == null)
						continue;
					for (int id : ids)
					{
						if (seen[id] == stamp)
							continue;
						seen[id] = stamp;
						Piece p = pieceOf.get(id);
						int i = spanOf.get(id);
						for (double u : crossings(p, i, ox, oy, dx, dy))
						{
							double[] e = p.eval(i, u);
							double along = (e[0] - ox) * dx + (e[1] - oy) * dy;
							if (along >= from && along <= to && (Double.isNaN(best) || along < best))
								best = along;
						}
					}
				}
			return best;
		}

		/** @return where along the span from knot i the curve crosses the ray's line (its parameters from the knot) */
		private static List<Double> crossings(Piece p, int i, double ox, double oy, double dx, double dy)
		{
			double h = p.t[i + 1] - p.t[i];
			double[] c = p.cubics(i);
			// how far the curve is to the side of the line: a cubic in u
			double f0 = (c[0] - ox) * dy - (c[4] - oy) * dx, f1 = c[1] * dy - c[5] * dx, f2 = c[2] * dy - c[6] * dx, f3 = c[3] * dy - c[7] * dx;
			// between where it turns back (its derivative's roots) it crosses once at most
			List<Double> cuts = new ArrayList<Double>();
			cuts.add(0.0);
			double qa = 3 * f3, qb = 2 * f2, qc = f1;
			if (Math.abs(qa) > 1e-15)
			{
				double disc = qb * qb - 4 * qa * qc;
				if (disc >= 0)
				{
					double r = Math.sqrt(disc);
					double u1 = (-qb - r) / (2 * qa), u2 = (-qb + r) / (2 * qa);
					for (double u : new double[] { Math.min(u1, u2), Math.max(u1, u2) })
						if (u > 0 && u < h)
							cuts.add(u);
				}
			}
			else if (Math.abs(qb) > 1e-15)
			{
				double u = -qc / qb;
				if (u > 0 && u < h)
					cuts.add(u);
			}
			cuts.add(h);
			List<Double> roots = new ArrayList<Double>();
			for (int k = 0; k + 1 < cuts.size(); k++)
			{
				double a = cuts.get(k), b = cuts.get(k + 1);
				double fa = f0 + a * (f1 + a * (f2 + a * f3)), fb = f0 + b * (f1 + b * (f2 + b * f3));
				if (fa == 0)
				{
					roots.add(a);
					continue;
				}
				if (fa * fb > 0)
					continue;
				for (int it = 0; it < 60 && b - a > 1e-12; it++)
				{
					double m = (a + b) / 2, fm = f0 + m * (f1 + m * (f2 + m * f3));
					if (fa * fm <= 0)
						b = m;
					else
					{
						a = m;
						fa = fm;
					}
				}
				roots.add((a + b) / 2);
			}
			return roots;
		}

		private static double min(double[] v)
		{
			double m = v[0];
			for (double d : v)
				m = Math.min(m, d);
			return m;
		}

		private static double max(double[] v)
		{
			double m = v[0];
			for (double d : v)
				m = Math.max(m, d);
			return m;
		}

		private static long cell(double v)
		{
			return (long) Math.floor(v / CELL);
		}

		private static long key(long cx, long cy)
		{
			return (cx << 32) ^ (cy & 0xffffffffL);
		}
	}

	private SmoothingSpline()
	{
	}

	/**
	 * @param px the line's points, east, m
	 * @param py and north, m
	 * @param closed whether the line goes round (its last point then joins its first)
	 * @param tolerance how far the curve may be from each point, m
	 * @return the curve
	 */
	public static Curve fit(double[] px, double[] py, boolean closed, double tolerance)
	{
		return fit(px, py, closed, tolerance, CORNER_ANGLE, CORNER_ARM);
	}

	public static Curve fit(double[] px, double[] py, boolean closed, double tolerance, double cornerAngle, double cornerArm)
	{
		// without repeated points, and for a closed line without its first one again at the end
		List<Integer> keep = new ArrayList<Integer>();
		for (int i = 0; i < px.length; i++)
			if (keep.isEmpty() || Math.hypot(px[i] - px[keep.get(keep.size() - 1)], py[i] - py[keep.get(keep.size() - 1)]) > 1e-3)
				keep.add(i);
		if (closed && keep.size() > 1 && Math.hypot(px[keep.get(0)] - px[keep.get(keep.size() - 1)], py[keep.get(0)] - py[keep.get(keep.size() - 1)]) <= 1e-3)
			keep.remove(keep.size() - 1);
		int m = keep.size();
		double[] vx = new double[m], vy = new double[m];
		for (int i = 0; i < m; i++)
		{
			vx[i] = px[keep.get(i)];
			vy[i] = py[keep.get(i)];
		}
		if (m < (closed ? 3 : 2))
			return straight(vx, vy, keep, closed);

		// the corners
		List<Integer> corners = new ArrayList<Integer>();
		double cos = Math.cos(Math.toRadians(cornerAngle));
		for (int i = closed ? 0 : 1; i < (closed ? m : m - 1); i++)
		{
			int a = (i - 1 + m) % m, b = (i + 1) % m;
			double ax = vx[i] - vx[a], ay = vy[i] - vy[a], bx = vx[b] - vx[i], by = vy[b] - vy[i];
			double la = Math.hypot(ax, ay), lb = Math.hypot(bx, by);
			if (la >= cornerArm && lb >= cornerArm && (ax * bx + ay * by) / (la * lb) < cos)
				corners.add(i);
		}

		// the pieces between corners (an open line's ends are corners too), each as point indices
		List<int[]> pieces = new ArrayList<int[]>();
		boolean periodic = closed && corners.isEmpty();
		if (periodic)
		{
			int[] all = new int[m];
			for (int i = 0; i < m; i++)
				all[i] = i;
			pieces.add(all);
		}
		else
		{
			List<Integer> ends = new ArrayList<Integer>(corners);
			if (!closed)
			{
				if (ends.isEmpty() || ends.get(0) != 0)
					ends.add(0, 0);
				if (ends.get(ends.size() - 1) != m - 1)
					ends.add(m - 1);
			}
			int count = closed ? ends.size() : ends.size() - 1;
			for (int k = 0; k < count; k++)
			{
				int from = ends.get(k), to = ends.get((k + 1) % ends.size());
				int len = ((to - from) % m + m) % m;
				if (len == 0)
					len = m;
				int[] idx = new int[len + 1];
				for (int j = 0; j <= len; j++)
					idx[j] = (from + j) % m;
				pieces.add(idx);
			}
		}
		List<Piece> out = new ArrayList<Piece>();
		for (int[] idx : pieces)
			out.add(piece(vx, vy, idx, keep, periodic, tolerance));
		List<Integer> cornerPoints = new ArrayList<Integer>();
		for (int c : corners)
			cornerPoints.add(keep.get(c));
		return new Curve(out, closed, cornerPoints);
	}

	/** too few points to smooth: the line itself, straight between them */
	private static Curve straight(double[] vx, double[] vy, List<Integer> keep, boolean closed)
	{
		int m = vx.length;
		List<Piece> pieces = new ArrayList<Piece>();
		if (m == 0)
			return new Curve(pieces, closed, new ArrayList<Integer>());
		int n = closed && m > 1 ? m + 1 : m;
		double[] t = new double[Math.max(2, n)], x = new double[t.length], y = new double[t.length];
		int[] point = new int[t.length];
		for (int i = 0; i < t.length; i++)
		{
			int j = Math.min(i, m - 1) % m;
			if (closed && i == m)
				j = 0;
			x[i] = vx[j];
			y[i] = vy[j];
			point[i] = keep.get(j);
			t[i] = i == 0 ? 0 : t[i - 1] + Math.max(1e-6, Math.hypot(x[i] - x[i - 1], y[i] - y[i - 1]));
		}
		pieces.add(new Piece(t, x, y, new double[t.length], new double[t.length], point));
		return new Curve(pieces, closed, new ArrayList<Integer>());
	}

	/**
	 * @param idx the piece's points (first and last its corners, unless periodic)
	 * @return the piece: knots at its points and at guide points along its long
	 *         straight pieces, smoothed as much as the tolerance lets it be; then,
	 *         where the curve strays further from a piece of the line than the line's
	 *         bend there explains (stray), a guide point there too, and smoothed
	 *         again (STRAY_ROUNDS times at most)
	 */
	private static Piece piece(double[] vx, double[] vy, int[] idx, List<Integer> keep, boolean periodic, double tolerance)
	{
		int k = idx.length, segs = periodic ? k : k - 1;
		double[] at = new double[segs + 1];
		for (int j = 0; j < segs; j++)
		{
			int a = idx[j], b = idx[(j + 1) % k];
			at[j + 1] = at[j] + Math.hypot(vx[b] - vx[a], vy[b] - vy[a]);
		}
		double total = at[segs];
		// how much the line turns at each point, rad: none at the piece's ends (its corners,
		// whose turn is between it and the next piece)
		double[] turn = new double[k];
		for (int j = periodic ? 0 : 1; j < (periodic ? k : k - 1); j++)
		{
			int a = idx[(j - 1 + k) % k], c = idx[j], b = idx[(j + 1) % k];
			double ax = vx[c] - vx[a], ay = vy[c] - vy[a], bx = vx[b] - vx[c], by = vy[b] - vy[c];
			turn[j] = Math.abs(Math.atan2(ax * by - ay * bx, ax * bx + ay * by));
		}
		// the guide points along each piece of the line: how far along it (0 to 1) and
		// how far the curve may be from each, m. Along long pieces (and round a closed
		// line with few points, enough for its spline) to start with.
		List<List<double[]>> guides = new ArrayList<List<double[]>>();
		boolean few = periodic && k < 6;
		for (int j = 0; j < segs; j++)
		{
			List<double[]> g = new ArrayList<double[]>();
			if (at[j + 1] - at[j] > GUIDE_GAP || few)
			{
				int count = Math.max(few ? 2 : 0, (int) Math.floor((at[j + 1] - at[j]) / GUIDE_SPACING));
				for (int i = 1; i < count; i++)
					g.add(new double[] { (double) i / count, Math.max(tolerance, GUIDE_TOLERANCE) });
			}
			guides.add(g);
		}
		Piece fitted = null;
		for (int round = 0;; round++)
		{
			// the knots: each point, and the guide points; x, y, t, tolerance, point. Each
			// point's knot, the end's last (round a closed line, the first again)
			List<double[]> knots = new ArrayList<double[]>();
			int[] pointKnot = new int[segs + 1];
			for (int j = 0; j < k; j++)
			{
				pointKnot[Math.min(j, segs)] = knots.size();
				knots.add(new double[] { vx[idx[j]], vy[idx[j]], at[Math.min(j, segs)], tolerance, keep.get(idx[j]) });
				if (j < segs)
				{
					int a = idx[j], b = idx[(j + 1) % k];
					for (double[] g : guides.get(j))
						knots.add(new double[] { vx[a] + (vx[b] - vx[a]) * g[0], vy[a] + (vy[b] - vy[a]) * g[0], at[j] + (at[j + 1] - at[j]) * g[0], g[1],
							keep.get(a) });
				}
			}
			if (periodic)
				pointKnot[segs] = knots.size();
			fitted = smooth(knots, periodic, total, tolerance);
			if (round == STRAY_ROUNDS)
				return fitted;
			boolean added = false;
			for (int j = 0; j < segs; j++)
			{
				int a = idx[j], b = idx[(j + 1) % k];
				double length = at[j + 1] - at[j];
				// the most the curve may be off the line here: the sagitta of an arc that
				// turns as the line does at this piece's two ends, and the tolerance
				double allowed = length * (turn[j] + turn[(j + 1) % k]) / 16 + tolerance;
				double[] worst = stray(fitted, pointKnot[j], pointKnot[j + 1], vx[a], vy[a], vx[b], vy[b]);
				if (worst[0] <= allowed * (1 + 1e-6) || length < 2 * STRAY_GUIDE_GAP)
					continue;
				double f = Math.max(STRAY_GUIDE_GAP / length, Math.min(1 - STRAY_GUIDE_GAP / length, worst[1]));
				// a guide near there already is held closer, else a new one
				double[] near = null;
				for (double[] g : guides.get(j))
					if (Math.abs(g[0] - f) * length < STRAY_GUIDE_GAP && (near == null || Math.abs(g[0] - f) < Math.abs(near[0] - f)))
						near = g;
				if (near == null)
				{
					List<double[]> g = guides.get(j);
					int i = 0;
					while (i < g.size() && g.get(i)[0] < f)
						i++;
					g.add(i, new double[] { f, allowed });
					added = true;
				}
				else if (near[1] > allowed * (1 + 1e-6))
				{
					near[1] = allowed;
					added = true;
				}
			}
			if (!added)
				return fitted;
		}
	}

	/**
	 * How far a curve strays from a piece of the line: measured STRAY_SAMPLES times
	 * across each span between knots from one of the line's points to the next.
	 *
	 * @param p the curve
	 * @param from the knot at the piece's first point
	 * @param to the knot at its second
	 * @param ax the first point's x, m
	 * @param ay its y, m
	 * @param bx the second point's x, m
	 * @param by its y, m
	 * @return how far the curve is from the straight line between the points at
	 *         most, m, and where along the line (0 to 1) that is
	 */
	private static double[] stray(Piece p, int from, int to, double ax, double ay, double bx, double by)
	{
		double dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy, l = Math.sqrt(l2);
		double[] worst = { 0, 0.5 };
		if (l < 1e-9)
			return worst;
		for (int i = from; i < to; i++)
		{
			double h = p.t[i + 1] - p.t[i];
			for (int s = 1; s < STRAY_SAMPLES; s++)
			{
				double[] q = p.eval(i, h * s / STRAY_SAMPLES);
				double off = Math.abs((q[0] - ax) * dy - (q[1] - ay) * dx) / l;
				if (off > worst[0])
				{
					worst[0] = off;
					worst[1] = ((q[0] - ax) * dx + (q[1] - ay) * dy) / l2;
				}
			}
		}
		return worst;
	}

	/**
	 * The smoothest spline through knots that keeps within each one's tolerance: the
	 * smoothing found by bisection.
	 *
	 * @param knots each knot's x, y, t, how far the curve may be from it and the line's
	 *            point it's at or after
	 * @param periodic whether the curve goes round (else held at its ends exactly)
	 * @param total the line's length round, m (periodic)
	 * @param tolerance the points' tolerance, m: each knot is held as loosely as its
	 *            own tolerance is in these
	 * @return the curve through the knots, smoothed as much as their tolerances let it
	 *         be (round, its first knot again at its end)
	 */
	private static Piece smooth(List<double[]> knots, boolean periodic, double total, double tolerance)
	{
		int n = knots.size();
		double[] t = new double[n], kx = new double[n], ky = new double[n], tol = new double[n], d = new double[n];
		int[] point = new int[n];
		for (int j = 0; j < n; j++)
		{
			double[] q = knots.get(j);
			kx[j] = q[0];
			ky[j] = q[1];
			t[j] = q[2];
			tol[j] = q[3];
			point[j] = (int) q[4];
			// how loosely each is held: the square of its tolerance in tolerances
			d[j] = (tol[j] / tolerance) * (tol[j] / tolerance);
		}
		if (!periodic)
		{
			// held at its corners exactly
			d[0] = 0;
			d[n - 1] = 0;
		}
		double[][] best;
		if (!periodic && n == 2)
			best = new double[][] { kx, ky, new double[n], new double[n] };
		else
		{
			// the most smoothing that keeps every point within its tolerance
			double lo = Math.log(1e-14), hi = Math.log(1e18);
			best = null;
			for (int it = 0; it < 64; it++)
			{
				double alpha = Math.exp((lo + hi) / 2);
				double[][] q = solve(t, kx, ky, d, periodic, total, alpha);
				boolean within = true;
				for (int j = 0; j < n && within; j++)
					within = Math.hypot(q[0][j] - kx[j], q[1][j] - ky[j]) <= tol[j] * (1 + 1e-9);
				if (within)
				{
					lo = Math.log(alpha);
					best = q;
				}
				else
					hi = Math.log(alpha);
			}
			if (best == null)
				best = solve(t, kx, ky, d, periodic, total, Math.exp(lo));
		}
		if (!periodic)
			return new Piece(t, best[0], best[1], best[2], best[3], point);
		// round: the first knot again at the end
		return new Piece(append(t, total), append(best[0], best[0][0]), append(best[1], best[1][0]), append(best[2], best[2][0]),
			append(best[3], best[3][0]), java.util.Arrays.copyOf(point, n + 1));
	}

	/**
	 * A 1-D smoothing spline round a lap (heights along a track, say): the smoothest
	 * cubic spline of the values against how far along they are that keeps within
	 * tolerance of every one, the same way round as its end (periodic).
	 *
	 * @param t how far along each value is (increasing, from 0)
	 * @param v the values
	 * @param total the lap's length (the first value again there)
	 * @param tolerance how far the spline may be from each value
	 * @return the spline's values at each t
	 */
	public static double[] smoothRound(double[] t, double[] v, double total, double tolerance)
	{
		int n = t.length;
		if (n < 6 || tolerance <= 0)
			return v.clone();
		double[] zero = new double[n], d = new double[n];
		Arrays.fill(d, 1);
		double lo = Math.log(1e-14), hi = Math.log(1e18);
		double[] best = v.clone();
		for (int it = 0; it < 64; it++)
		{
			double alpha = Math.exp((lo + hi) / 2);
			double[] g = solve(t, v, zero, d, true, total, alpha)[0];
			boolean within = true;
			for (int j = 0; j < n && within; j++)
				within = Math.abs(g[j] - v[j]) <= tolerance * (1 + 1e-9);
			if (within)
			{
				lo = Math.log(alpha);
				best = g;
			}
			else
				hi = Math.log(alpha);
		}
		return best;
	}

	private static double[] append(double[] v, double last)
	{
		double[] w = java.util.Arrays.copyOf(v, v.length + 1);
		w[v.length] = last;
		return w;
	}

	/**
	 * Reinsch's smoothing spline: the knots' second derivatives g'' from
	 * (R + alpha Q' D Q) g'' = Q' p, then their positions p - alpha D Q g''; R and Q
	 * the natural (or, periodic, round) cubic spline's band matrices, D how loosely
	 * each knot is held. The matrix has two bands either side of its diagonal (and,
	 * periodic, its corners), solved directly.
	 *
	 * @param total a periodic spline's length, its last knot to its first included
	 * @return the knots' x, y, and second derivatives d2x/dt2, d2y/dt2
	 */
	private static double[][] solve(double[] t, double[] px, double[] py, double[] d, boolean periodic, double total, double alpha)
	{
		int n = t.length;
		double[] h = new double[n];
		for (int i = 0; i + 1 < n; i++)
			h[i] = t[i + 1] - t[i];
		if (periodic)
			h[n - 1] = total - t[n - 1];
		// the unknowns: every knot's second derivative round a periodic spline, else the inner knots'
		int first = periodic ? 0 : 1, count = periodic ? n : n - 2;
		Band band = new Band(count, periodic);
		double[] bx = new double[count], by = new double[count];
		for (int c = first; c < first + count; c++)
		{
			int before = (c - 1 + n) % n;
			band.add(c - first, c - first, (h[before] + h[c]) / 3);
			int next = c + 1;
			if (periodic || next < first + count)
				band.add(c - first, (next % n) - first, h[c] / 6);
		}
		// Q's rows: knot i's entries in the unknowns' columns
		int[] col = new int[3];
		double[] q = new double[3];
		for (int i = 0; i < n; i++)
		{
			int k = row(i, n, h, periodic, first, count, col, q);
			for (int a = 0; a < k; a++)
			{
				bx[col[a]] += q[a] * px[i];
				by[col[a]] += q[a] * py[i];
				if (d[i] == 0)
					continue;
				for (int b = a; b < k; b++)
					band.add(col[a], col[b], alpha * d[i] * q[a] * q[b]);
			}
		}
		double[] gx = band.solve(bx), gy = band.solve(by);
		double[] x = new double[n], y = new double[n], ddx = new double[n], ddy = new double[n];
		for (int c = 0; c < count; c++)
		{
			ddx[c + first] = gx[c];
			ddy[c + first] = gy[c];
		}
		for (int i = 0; i < n; i++)
		{
			int k = row(i, n, h, periodic, first, count, col, q);
			double sx = 0, sy = 0;
			for (int a = 0; a < k; a++)
			{
				sx += q[a] * gx[col[a]];
				sy += q[a] * gy[col[a]];
			}
			x[i] = px[i] - alpha * d[i] * sx;
			y[i] = py[i] - alpha * d[i] * sy;
		}
		return new double[][] { x, y, ddx, ddy };
	}

	/** @return how many entries Q's row for knot i has, their unknowns' columns in col and values in q */
	private static int row(int i, int n, double[] h, boolean periodic, int first, int count, int[] col, double[] q)
	{
		int k = 0;
		for (int off = -1; off <= 1; off++)
		{
			int c = i + off;
			if (periodic)
				c = (c + n) % n;
			else if (c < first || c >= first + count)
				continue;
			double v;
			if (off == -1)
				v = 1 / h[(i - 1 + n) % n];
			else if (off == 0)
				v = -1 / h[(i - 1 + n) % n] - 1 / h[i];
			else
				v = 1 / h[i];
			col[k] = c - first;
			q[k] = v;
			k++;
		}
		return k;
	}

	/**
	 * A symmetric matrix with two bands either side of its diagonal, and, round
	 * (periodic), those bands carried on round its corners; solved directly: its
	 * banded part by Cholesky, the corners by its last two unknowns' Schur
	 * complement.
	 */
	private static final class Band
	{
		final int		n;
		final boolean	round;
		/** the diagonal, and the entries one and two to its right (round: wrapping past the end) */
		final double[]	d0, d1, d2;
		private double[]	l0, l1, l2;
		private double[][]	x;
		private double		s00, s01, s11;

		Band(int n, boolean round)
		{
			this.n = n;
			this.round = round && n >= 5;
			d0 = new double[n];
			d1 = new double[n];
			d2 = new double[n];
		}

		void add(int a, int b, double v)
		{
			if (a == b)
			{
				d0[a] += v;
				return;
			}
			if (!round)
			{
				int lo = Math.min(a, b), k = Math.abs(b - a);
				if (k == 1)
					d1[lo] += v;
				else if (k == 2)
					d2[lo] += v;
				else
					throw new IllegalArgumentException("not in the bands");
				return;
			}
			int k = ((b - a) % n + n) % n;
			if (k == 1)
				d1[a] += v;
			else if (k == n - 1)
				d1[b] += v;
			else if (k == 2)
				d2[a] += v;
			else if (k == n - 2)
				d2[b] += v;
			else
				throw new IllegalArgumentException("not in the bands");
		}

		double[] solve(double[] b)
		{
			if (!round)
			{
				if (l0 == null)
					factor(n);
				return back(b, n);
			}
			int m = n - 2;
			if (l0 == null)
			{
				factor(m);
				// the last two unknowns' columns above them
				double[] c0 = new double[m], c1 = new double[m];
				c0[m - 2] += d2[m - 2];
				c0[m - 1] += d1[m - 1];
				c0[0] += d2[n - 2];
				c1[m - 1] += d2[m - 1];
				c1[0] += d1[n - 1];
				c1[1] += d2[n - 1];
				x = new double[][] { back(c0, m), back(c1, m), c0, c1 };
				s00 = d0[n - 2] - dot(c0, x[0]);
				s01 = d1[n - 2] - dot(c0, x[1]);
				s11 = d0[n - 1] - dot(c1, x[1]);
			}
			double[] y = back(java.util.Arrays.copyOf(b, m), m);
			double r0 = b[n - 2] - dot(x[2], y), r1 = b[n - 1] - dot(x[3], y);
			double det = s00 * s11 - s01 * s01;
			double z0 = (s11 * r0 - s01 * r1) / det, z1 = (s00 * r1 - s01 * r0) / det;
			double[] out = new double[n];
			for (int i = 0; i < m; i++)
				out[i] = y[i] - x[0][i] * z0 - x[1][i] * z1;
			out[n - 2] = z0;
			out[n - 1] = z1;
			return out;
		}

		private static double dot(double[] a, double[] b)
		{
			double s = 0;
			for (int i = 0; i < a.length; i++)
				s += a[i] * b[i];
			return s;
		}

		/** Cholesky of the first m rows' bands (round, without their corners) */
		private void factor(int m)
		{
			l0 = new double[m];
			l1 = new double[m];
			l2 = new double[m];
			for (int i = 0; i < m; i++)
			{
				l2[i] = i >= 2 ? d2[i - 2] / l0[i - 2] : 0;
				l1[i] = i >= 1 ? (d1[i - 1] - (i >= 2 ? l2[i] * l1[i - 1] : 0)) / l0[i - 1] : 0;
				l0[i] = Math.sqrt(Math.max(1e-300, d0[i] - l1[i] * l1[i] - l2[i] * l2[i]));
			}
		}

		/** @return x with L L' x = b, the first m rows */
		private double[] back(double[] b, int m)
		{
			double[] z = new double[m], x = new double[m];
			for (int i = 0; i < m; i++)
				z[i] = (b[i] - (i >= 1 ? l1[i] * z[i - 1] : 0) - (i >= 2 ? l2[i] * z[i - 2] : 0)) / l0[i];
			for (int i = m - 1; i >= 0; i--)
				x[i] = (z[i] - (i + 1 < m ? l1[i + 1] * x[i + 1] : 0) - (i + 2 < m ? l2[i + 2] * x[i + 2] : 0)) / l0[i];
			return x;
		}
	}
}
