package utils.geo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Flat ground under OpenStreetMap's buildings in the terrain's elevation map, so
 * a building neither sinks into the terrain nor floats over it.
 *
 * Each building stands on the lowest ground along its outline (as the 3D view
 * places it, see gui.view3d.Buildings3D). The map is flat at that height over the
 * outline and FLAT_PIXELS more all round, so a point on the outline, which reads
 * the four pixels around it (CSR's trackgen blends a 16 bit map's), reads only
 * flat ones; and slopes from there back to the ground over a ramp as long as the
 * ground around it needs, at MAX_SLOPE at the most (more where LONGEST_RAMP isn't
 * long enough), SHORTEST_RAMP to LONGEST_RAMP. Where two buildings' flat ground
 * nearly meets at different heights, it steps between them.
 * A relief line along the outline (see utils.circuit.BuildingReliefs) puts the
 * terrain's points on it, so trackgen's terrain meets the building's walls.
 */
public final class BuildingPads
{
	/** how far past the outline the ground is flat, in the map's pixels: a point on the outline blends pixels up to 1.42 away */
	public static final double			FLAT_PIXELS		= 1.5;
	/** and this much more, m */
	public static final double			APRON			= 0.5;
	/** the steepest the ground around a building slopes to it: rise over run */
	public static final double			MAX_SLOPE		= 0.35;
	/** the slope's shortest and longest run, m */
	public static final double			SHORTEST_RAMP	= 3, LONGEST_RAMP = 30;
	/** how far out the ground is looked at for how far the slope has to climb, m */
	static final double					LOOK			= 10;

	/** kinds of building that don't stand on the ground: a roof on posts, a bridge */
	static final Set<String>			NO_PAD			= new HashSet<String>(Arrays.asList("roof", "carport", "bridge", "canopy"));

	/** A building's footprint and the ground it's given. */
	public static final class Pad
	{
		/** the OpenStreetMap way or relation */
		public final String				id;
		public final String				name;
		/** its outer outlines, editor x and y (m), counterclockwise, without the closing point */
		public final List<double[][]>	rings;
		/** the ground it stands on, in the elevation source's heights (set by flatten), and in the game's */
		public double					base		= Double.NaN, gameBase = Double.NaN;
		/** how far the slope around it runs, m (set by flatten) */
		public double					ramp		= Double.NaN;
		final double					minX, minY, maxX, maxY;

		Pad(String id, String name, List<double[][]> rings)
		{
			this.id = id;
			this.name = name;
			this.rings = rings;
			double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
			for (double[][] ring : rings)
				for (double[] p : ring)
				{
					x0 = Math.min(x0, p[0]);
					y0 = Math.min(y0, p[1]);
					x1 = Math.max(x1, p[0]);
					y1 = Math.max(y1, p[1]);
				}
			minX = x0;
			minY = y0;
			maxX = x1;
			maxY = y1;
		}

		/** @return its area, square m */
		public double area()
		{
			double a = 0;
			for (double[][] ring : rings)
				a += Math.abs(signedArea(ring));
			return a;
		}

		/** @return how far a point is from it, m: 0 inside */
		public double distance(double x, double y)
		{
			if (x >= minX && x <= maxX && y >= minY && y <= maxY)
				for (double[][] ring : rings)
					if (inside(ring, x, y))
						return 0;
			double best = Double.MAX_VALUE;
			for (double[][] ring : rings)
				for (int i = 0; i < ring.length; i++)
					best = Math.min(best, segmentDistance(ring[i], ring[(i + 1) % ring.length], x, y));
			return best;
		}
	}

	private BuildingPads()
	{
	}

	/**
	 * @param buildings the barrier import's buildings
	 * @param frame where the editor's frame is on the earth
	 * @param border only buildings wholly within it (the terrain's border, editor m), as the 3D view draws them; null for all
	 * @return the whole buildings' footprints (a building's parts stand on its ground),
	 *         but not the ones that don't stand on the ground (NO_PAD, or a min_height)
	 */
	public static List<Pad> pads(List<Barriers.Building> buildings, Imagery.Frame frame, java.awt.geom.Rectangle2D border)
	{
		List<Pad> pads = new ArrayList<Pad>();
		for (Barriers.Building b : buildings)
		{
			if (b.part || b.building != null || b.minHeight > 0)
				continue;
			String kind = b.kind == null ? "yes" : b.kind.toLowerCase(Locale.ROOT);
			if (NO_PAD.contains(kind))
				continue;
			List<double[][]> rings = new ArrayList<double[][]>();
			boolean inBorder = true;
			for (int i = 0; i < b.outlines.size() && inBorder; i++)
			{
				double[][] line = b.outlines.get(i);
				if (b.inner[i] || line.length < 4 || line[0][0] != line[line.length - 1][0] || line[0][1] != line[line.length - 1][1])
					continue;
				List<double[]> points = new ArrayList<double[]>();
				for (int k = 0; k < line.length - 1; k++)
				{
					double[] p = frame.xy(line[k][0], line[k][1]);
					if (border != null && !border.contains(p[0], p[1]))
						inBorder = false;
					if (points.isEmpty() || Math.hypot(p[0] - points.get(points.size() - 1)[0], p[1] - points.get(points.size() - 1)[1]) > 0.01)
						points.add(p);
				}
				if (points.size() > 1 && Math.hypot(points.get(0)[0] - points.get(points.size() - 1)[0], points.get(0)[1] - points.get(points.size() - 1)[1]) <= 0.01)
					points.remove(points.size() - 1);
				if (points.size() < 3)
					continue;
				double[][] ring = points.toArray(new double[0][]);
				double area = signedArea(ring);
				if (Math.abs(area) < 1)
					continue;
				if (area < 0)
					java.util.Collections.reverse(Arrays.asList(ring));
				rings.add(ring);
			}
			if (inBorder && !rings.isEmpty())
				pads.add(new Pad(b.type + "-" + b.id, b.name, rings));
		}
		return pads;
	}

	/**
	 * Flattens the ground under the pads and slopes it around them: each pad's
	 * base (the lowest ground along its outline) and ramp first, from the ground
	 * as it is, then each pixel from the pads in reach: flat over the outline and the margin,
	 * then each pixel of the slope moved towards the base by how near it is
	 * (smoothly, nothing at the slope's end). A pixel already flat for another pad
	 * keeps that pad's height.
	 *
	 * @param ground the map's heights, rows from the top (as ElevationMap.make has them)
	 */
	public static void flatten(double[] ground, int columns, int rows, ElevationMap.Area area, List<Pad> pads)
	{
		if (pads == null || pads.isEmpty() || columns < 2 || rows < 2)
			return;
		Grid grid = new Grid(ground, columns, rows, area);
		double flat = FLAT_PIXELS * Math.max(grid.sx, grid.sy) + APRON;
		double step = Math.min(grid.sx, grid.sy) / 2;

		// each pad's base and ramp, from the ground as it is
		for (Pad pad : pads)
		{
			double low = Double.POSITIVE_INFINITY;
			for (double[][] ring : pad.rings)
				for (int i = 0; i < ring.length; i++)
				{
					double[] a = ring[i], b = ring[(i + 1) % ring.length];
					int n = Math.max(1, (int) Math.ceil(Math.hypot(b[0] - a[0], b[1] - a[1]) / step));
					for (int k = 0; k < n; k++)
						low = Math.min(low, grid.blended(a[0] + (b[0] - a[0]) * k / n, a[1] + (b[1] - a[1]) * k / n));
				}
			pad.base = low;
			// how far the ground around it climbs from (or drops to) the base
			double rise = 0;
			int[] box = grid.box(pad, flat + LOOK);
			for (int row = box[2]; row <= box[3]; row++)
				for (int col = box[0]; col <= box[1]; col++)
				{
					double d = pad.distance(grid.x(col), grid.y(row));
					if (d > flat && d <= flat + LOOK)
						rise = Math.max(rise, Math.abs(ground[row * columns + col] - low));
				}
			// the slope's curve is steepest halfway, at 1.5 times its average
			pad.ramp = Math.max(SHORTEST_RAMP, Math.min(LONGEST_RAMP, 1.5 * rise / MAX_SLOPE));
		}

		// then each pixel from the pads within reach of it, all at once, so where two
		// slopes overlap neither cuts the other off: a pad's flat ground takes its
		// base (the nearest pad's, when two meet); a slope moves the ground towards a
		// blend of the bases around, by as much as the nearest is near (smoothly,
		// nothing at the slope's end), each base weighted to take over wholly at its
		// own flat ground, so the ground runs into each pad's without a step
		final double cell = 32;
		java.util.Map<Long, List<Pad>> near = new java.util.HashMap<Long, List<Pad>>();
		for (Pad pad : pads)
		{
			if (Double.isNaN(pad.base))
				continue;
			double reach = flat + pad.ramp;
			for (long a = (long) Math.floor((pad.minX - reach) / cell); a <= (long) Math.floor((pad.maxX + reach) / cell); a++)
				for (long b = (long) Math.floor((pad.minY - reach) / cell); b <= (long) Math.floor((pad.maxY + reach) / cell); b++)
					near.computeIfAbsent(a * 0x1000003L + b, k -> new ArrayList<Pad>()).add(pad);
		}
		for (int row = 0; row < rows; row++)
		{
			double y = grid.y(row);
			long b = (long) Math.floor(y / cell);
			for (int col = 0; col < columns; col++)
			{
				double x = grid.x(col);
				List<Pad> list = near.get((long) Math.floor(x / cell) * 0x1000003L + b);
				if (list == null)
					continue;
				int i = row * columns + col;
				double flatD = Double.MAX_VALUE, flatBase = Double.NaN, most = 0, sum = 0, sumBase = 0;
				for (Pad pad : list)
				{
					double d = pad.distance(x, y);
					if (d <= flat)
					{
						if (d < flatD)
						{
							flatD = d;
							flatBase = pad.base;
						}
					}
					else if (d < flat + pad.ramp)
					{
						double t = (d - flat) / pad.ramp;
						double w = 1 - t * t * (3 - 2 * t);
						double weight = w * w / Math.max(1e-9, 1 - w);
						most = Math.max(most, w);
						sum += weight;
						sumBase += weight * pad.base;
					}
				}
				if (!Double.isNaN(flatBase))
					ground[i] = flatBase;
				else if (sum > 0)
					ground[i] += most * (sumBase / sum - ground[i]);
			}
		}
	}

	/** The map's pixels where they stand on the ground, as trackgen reads them. */
	static final class Grid
	{
		final double[]	ground;
		final int		columns, rows;
		final ElevationMap.Area	area;
		/** a pixel's size, m */
		final double	sx, sy;

		Grid(double[] ground, int columns, int rows, ElevationMap.Area area)
		{
			this.ground = ground;
			this.columns = columns;
			this.rows = rows;
			this.area = area;
			sx = area.width() / (columns - 1);
			sy = area.height() / (rows - 1);
		}

		/** @return a column's x (see ElevationMap.sampleX) */
		double x(int col)
		{
			return ElevationMap.sampleX(area, col, columns);
		}

		/** @return a row's y, rows from the top (see ElevationMap.sampleY) */
		double y(int row)
		{
			return ElevationMap.sampleY(area, row, rows);
		}

		/** @return the columns and rows (from the top) within reach of a pad: first and last column, first and last row */
		int[] box(Pad pad, double reach)
		{
			int c0 = (int) Math.floor((pad.minX - reach - area.left) / sx - 0.5), c1 = (int) Math.ceil((pad.maxX + reach - area.left) / sx + 0.5);
			int b0 = (int) Math.floor((pad.minY - reach - area.bottom) / sy - 0.5), b1 = (int) Math.ceil((pad.maxY + reach - area.bottom) / sy + 0.5);
			c0 = Math.max(0, c0);
			c1 = Math.min(columns - 1, c1);
			b0 = Math.max(0, b0);
			b1 = Math.min(rows - 1, b1);
			return new int[] { c0, c1, rows - 1 - b1, rows - 1 - b0 };
		}

		/** @return the ground at a point, blended from the four pixels around it as CSR's trackgen does */
		double blended(double x, double y)
		{
			double[] cx = between((x - area.left) / sx, columns), cy = between((y - area.bottom) / sy, rows);
			double v00 = at((int) cx[0], (int) cy[0]), v10 = at((int) cx[1], (int) cy[0]);
			double v01 = at((int) cx[0], (int) cy[1]), v11 = at((int) cx[1], (int) cy[1]);
			return (v00 * (1 - cx[2]) + v10 * cx[2]) * (1 - cy[2]) + (v01 * (1 - cx[2]) + v11 * cx[2]) * cy[2];
		}

		private double at(int col, int fromBottom)
		{
			return ground[(rows - 1 - fromBottom) * columns + col];
		}
	}

	/**
	 * @return where f (pixels across) falls between a row's or column's n pixels:
	 *         the one before, the one after and how far from the first (0 to 1), a
	 *         pixel the ground at its middle but the last at the far edge (as
	 *         trackgen's elevation.cpp Between)
	 */
	static double[] between(double f, int n)
	{
		if (f <= 0.5)
			return new double[] { 0, 0, 0 };
		if (f >= n - 1)
			return new double[] { n - 1, n - 1, 0 };
		if (f >= n - 1.5)
			return new double[] { n - 2, n - 1, (f - (n - 1.5)) / 0.5 };
		int i = (int) (f - 0.5);
		return new double[] { i, i + 1, f - 0.5 - i };
	}

	static double signedArea(double[][] ring)
	{
		double a = 0;
		for (int k = 0; k < ring.length; k++)
		{
			double[] p = ring[k], q = ring[(k + 1) % ring.length];
			a += p[0] * q[1] - q[0] * p[1];
		}
		return a / 2;
	}

	/** @return whether a point is inside a ring */
	public static boolean inside(double[][] ring, double x, double y)
	{
		boolean in = false;
		for (int i = 0, j = ring.length - 1; i < ring.length; j = i++)
			if ((ring[i][1] > y) != (ring[j][1] > y) && x < (ring[j][0] - ring[i][0]) * (y - ring[i][1]) / (ring[j][1] - ring[i][1]) + ring[i][0])
				in = !in;
		return in;
	}

	/** @return how far a point is from the segment a to b */
	public static double segmentDistance(double[] a, double[] b, double x, double y)
	{
		double dx = b[0] - a[0], dy = b[1] - a[1], l = dx * dx + dy * dy;
		double s = l > 0 ? Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / l)) : 0;
		return Math.hypot(a[0] + s * dx - x, a[1] + s * dy - y);
	}
}
