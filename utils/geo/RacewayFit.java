package utils.geo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Fits a TUM center line (x, y in meters, in the file's own frame) onto
 * OpenStreetMap's raceway: turn, shift and (optionally) scale, a coarse search of
 * the turn followed by ICP, as TUMFTM's tools/tum_add_elevation.py does. The map's
 * frame is meters east and north of a point (equirectangular, fine over a few km).
 */
public final class RacewayFit
{
	/** the WGS84 equator radius: meters per degree of latitude is this times pi / 180 */
	public static final double	EARTH_RADIUS	= 6378137;

	/** the local map frame's origin, degrees */
	public final double			lat0, lon0;
	/** meters per degree east and north */
	public final double			kx, ky;
	/** file to map: rotation (rad, counterclockwise), scale, then shift (m) */
	public double				theta, scale = 1, tx, ty;
	/** each center line point's distance to the raceway after the fit, m */
	public double[]				distance;
	/** each center line point's nearest raceway point (an index into raceway) */
	public int[]				nearest;
	/** the name of the way each raceway point is on, or null */
	public String[]				racewayName;
	/** farther than this from the raceway, m, the track isn't where the raceway is */
	public static final double	OFF			= 2.5;
	/**
	 * farther than this, m, the raceway there isn't this road at all (that part of the
	 * circuit isn't in the raceways found, or was left out): such points count in no
	 * average and keep their own place
	 */
	public static final double	FAR			= 30;
	/** the points farther than FAR from the raceway */
	public int					far;
	public double				mean, median, p95, max;
	/** the main circuit's length and the center line's, m */
	public double				racewayLength, lineLength;
	/** the raceway's points, densified, in the map frame (m) */
	public double[][]			raceway;

	private RacewayFit(double lat0, double lon0)
	{
		this.lat0 = lat0;
		this.lon0 = lon0;
		this.kx = EARTH_RADIUS * Math.cos(Math.toRadians(lat0)) * Math.PI / 180;
		this.ky = EARTH_RADIUS * Math.PI / 180;
	}

	/**
	 * @return the placing of a line that's already where it is on the earth, in
	 *         meters east and north of (lat0, lon0): the raceway's own line
	 *         (RacewayLoop), which needs no fitting
	 */
	public static RacewayFit exact(double lat0, double lon0)
	{
		return new RacewayFit(lat0, lon0);
	}

	/** @return x, y in the map frame (m east and north) of a point in the file's frame */
	public double[] toMap(double x, double y)
	{
		double c = Math.cos(theta) * scale, s = Math.sin(theta) * scale;
		return new double[] { c * x - s * y + tx, s * x + c * y + ty };
	}

	/** @return latitude and longitude (degrees) of a point in the file's frame */
	public double[] toLatLon(double x, double y)
	{
		double[] m = toMap(x, y);
		return new double[] { lat0 + m[1] / ky, lon0 + m[0] / kx };
	}

	/** @return latitude and longitude (degrees) of a point in the map frame (m east and north) */
	public double[] mapToLatLon(double mx, double my)
	{
		return new double[] { lat0 + my / ky, lon0 + mx / kx };
	}

	/**
	 * @return the stretches of the center line farther than OFF from the raceway:
	 *         first and last point, and the farthest it is (m)
	 */
	public List<double[]> offStretches()
	{
		List<double[]> stretches = new ArrayList<double[]>();
		int n = distance.length, start = -1;
		double most = 0;
		for (int i = 0; i <= n; i++)
		{
			boolean off = i < n && distance[i] > OFF;
			if (off && start < 0)
			{
				start = i;
				most = 0;
			}
			if (off)
				most = Math.max(most, distance[i]);
			if (!off && start >= 0)
			{
				stretches.add(new double[] { start, i - 1, most });
				start = -1;
			}
		}
		return stretches;
	}

	/** @return the name of the raceway nearest most of the points first to last, or null */
	public String nameNear(int first, int last)
	{
		java.util.Map<String, Integer> votes = new java.util.HashMap<String, Integer>();
		String best = null;
		for (int i = first; i <= last; i++)
		{
			String name = nearest[i] >= 0 ? racewayName[nearest[i]] : null;
			if (name == null)
				continue;
			Integer v = votes.get(name);
			votes.put(name, v = v == null ? 1 : v + 1);
			if (best == null || v > votes.get(best))
				best = name;
		}
		return best;
	}

	/** @return the bearing (degrees clockwise from north) of the file's x axis */
	public double xAxisBearing()
	{
		double b = 90 - Math.toDegrees(theta);
		b %= 360;
		return b < 0 ? b + 360 : b;
	}

	/**
	 * @return where the file's first point is on the earth, as TumftmImporter's
	 *         readStart has it: latitude, longitude, x, y, heading (NaN) and the x
	 *         axis's bearing
	 */
	public double[] start(double[] x, double[] y)
	{
		double[] ll = toLatLon(x[0], y[0]);
		return new double[] { ll[0], ll[1], x[0], y[0], Double.NaN, xAxisBearing() };
	}

	/**
	 * Fits the center line to the raceway's ways.
	 *
	 * @param withScale false for turn and shift only
	 * @return the fit, or null when there are no ways
	 */
	public static RacewayFit fit(double[] x, double[] y, List<Raceways.Way> ways, boolean withScale)
	{
		if (ways.isEmpty() || x.length < 3)
			return null;
		double sumLat = 0, sumLon = 0;
		int count = 0;
		for (Raceways.Way w : ways)
			for (int i = 0; i < w.lat.length; i++)
			{
				sumLat += w.lat[i];
				sumLon += w.lon[i];
				count++;
			}
		RacewayFit f = new RacewayFit(sumLat / count, sumLon / count);
		f.densify(ways, 1.0);
		Grid grid = new Grid(f.raceway, 10);

		int n = x.length;
		for (int i = 0; i < n; i++)
			f.lineLength += Math.hypot(x[(i + 1) % n] - x[i], y[(i + 1) % n] - y[i]);

		double ctx = 0, cty = 0, cox = 0, coy = 0;
		for (int i = 0; i < n; i++)
		{
			ctx += x[i];
			cty += y[i];
		}
		ctx /= n;
		cty /= n;
		for (double[] p : f.raceway)
		{
			cox += p[0];
			coy += p[1];
		}
		cox /= f.raceway.length;
		coy /= f.raceway.length;

		// the turn and a shift, searched coarsely: every 2 degrees, the centers
		// together and up to 50 m from that (a raceway with a piece of the circuit
		// missing, or with more than the circuit, has its center elsewhere)
		double best = Double.MAX_VALUE;
		double bestAngle = 0, bestDx = 0, bestDy = 0;
		int every = Math.max(1, n / 150);
		for (int angle = 0; angle < 360; angle += 2)
		{
			double c = Math.cos(Math.toRadians(angle)), s = Math.sin(Math.toRadians(angle));
			for (int dx = -50; dx <= 50; dx += 10)
				for (int dy = -50; dy <= 50; dy += 10)
				{
					double d = 0;
					for (int i = 0; i < n && d < best; i += every)
					{
						double px = x[i] - ctx, py = y[i] - cty;
						d += Math.min(grid.nearest(cox + dx + c * px - s * py, coy + dy + s * px + c * py, 30)[1], 30);
					}
					if (d < best)
					{
						best = d;
						bestAngle = angle;
						bestDx = dx;
						bestDy = dy;
					}
				}
		}
		f.theta = Math.toRadians(bestAngle);
		f.scale = 1;
		f.tx = cox + bestDx - (Math.cos(f.theta) * ctx - Math.sin(f.theta) * cty);
		f.ty = coy + bestDy - (Math.sin(f.theta) * ctx + Math.cos(f.theta) * cty);

		// ICP: pair each point with the raceway's nearest, then the best similarity;
		// robust to a raceway that isn't all the track's (a piece missing, another
		// layout): pairs farther than a limit that tightens as the fit settles are left
		// out, and of the rest only the closest 80 % until the last rounds
		double limit = 25;
		for (int iteration = 0; iteration < 60; iteration++)
		{
			List<double[]> candidates = new ArrayList<double[]>();
			for (int i = 0; i < n; i++)
			{
				double[] q = f.toMap(x[i], y[i]);
				double[] near = grid.nearest(q[0], q[1], 30);
				if (near[0] >= 0 && near[1] < limit)
					candidates.add(new double[] { i, near[0], near[1] });
			}
			if (candidates.size() < 3)
				break;
			java.util.Collections.sort(candidates, (p, q) -> Double.compare(p[2], q[2]));
			// the closest 80 % while it settles, then all within the limit
			int keep = iteration < 40 ? Math.max(3, (int) Math.ceil(candidates.size() * 0.8)) : candidates.size();
			List<int[]> pairs = new ArrayList<int[]>();
			for (int k = 0; k < keep; k++)
				pairs.add(new int[] { (int) candidates.get(k)[0], (int) candidates.get(k)[1] });
			if (iteration >= 10)
				limit = Math.min(25, Math.max(OFF * 2, 3 * candidates.get(candidates.size() / 2)[2]));
			double max = 0, may = 0, mbx = 0, mby = 0;
			for (int[] p : pairs)
			{
				max += x[p[0]];
				may += y[p[0]];
				mbx += f.raceway[p[1]][0];
				mby += f.raceway[p[1]][1];
			}
			max /= pairs.size();
			may /= pairs.size();
			mbx /= pairs.size();
			mby /= pairs.size();
			double sxx = 0, sxy = 0, saa = 0;
			for (int[] p : pairs)
			{
				double ax = x[p[0]] - max, ay = y[p[0]] - may;
				double bx = f.raceway[p[1]][0] - mbx, by = f.raceway[p[1]][1] - mby;
				sxx += ax * bx + ay * by;
				sxy += ax * by - ay * bx;
				saa += ax * ax + ay * ay;
			}
			f.theta = Math.atan2(sxy, sxx);
			if (withScale && saa > 0)
				f.scale = Math.hypot(sxx, sxy) / saa;
			double c = Math.cos(f.theta) * f.scale, s = Math.sin(f.theta) * f.scale;
			f.tx = mbx - (c * max - s * may);
			f.ty = mby - (s * max + c * may);
		}

		f.distance = new double[n];
		f.nearest = new int[n];
		for (int i = 0; i < n; i++)
		{
			double[] q = f.toMap(x[i], y[i]);
			double[] near = grid.nearest(q[0], q[1], 40);
			if (near[0] < 0)
				near = grid.nearest(q[0], q[1], 400);
			f.distance[i] = near[1];
			f.nearest[i] = (int) near[0];
		}
		// the averages of the points the raceway is near
		double[] close = new double[n];
		int closeCount = 0;
		for (double d : f.distance)
		{
			if (d <= FAR)
				close[closeCount++] = d;
			else
				f.far++;
		}
		if (closeCount == 0)
		{
			f.mean = f.median = f.p95 = f.max = Double.POSITIVE_INFINITY;
			return f;
		}
		double[] sorted = Arrays.copyOf(close, closeCount);
		Arrays.sort(sorted);
		double sum = 0;
		for (double d : sorted)
			sum += d;
		f.mean = sum / closeCount;
		f.median = sorted[closeCount / 2];
		f.p95 = sorted[Math.min(closeCount - 1, (int) Math.round(0.95 * (closeCount - 1)))];
		f.max = sorted[closeCount - 1];
		return f;
	}

	/** the ways' points every step meters, in the map frame */
	private void densify(List<Raceways.Way> ways, double step)
	{
		List<double[]> points = new ArrayList<double[]>();
		List<String> names = new ArrayList<String>();
		for (Raceways.Way w : ways)
		{
			for (int i = 1; i < w.lat.length; i++)
			{
				double x0 = (w.lon[i - 1] - lon0) * kx, y0 = (w.lat[i - 1] - lat0) * ky;
				double x1 = (w.lon[i] - lon0) * kx, y1 = (w.lat[i] - lat0) * ky;
				double length = Math.hypot(x1 - x0, y1 - y0);
				racewayLength += length;
				int k = Math.max(1, (int) Math.ceil(length / step));
				for (int j = 0; j < k; j++)
				{
					points.add(new double[] { x0 + (x1 - x0) * j / k, y0 + (y1 - y0) * j / k });
					names.add(w.name);
				}
			}
		}
		raceway = points.toArray(new double[points.size()][]);
		racewayName = names.toArray(new String[names.size()]);
	}

	/** nearest point lookups in square cells */
	static final class Grid
	{
		private final double[][]			points;
		private final double				cell;
		private final Map<Long, int[]>		cells	= new HashMap<Long, int[]>();

		Grid(double[][] points, double cell)
		{
			this.points = points;
			this.cell = cell;
			Map<Long, List<Integer>> lists = new HashMap<Long, List<Integer>>();
			for (int i = 0; i < points.length; i++)
			{
				long key = key((int) Math.floor(points[i][0] / cell), (int) Math.floor(points[i][1] / cell));
				List<Integer> list = lists.get(key);
				if (list == null)
					lists.put(key, list = new ArrayList<Integer>());
				list.add(i);
			}
			for (Map.Entry<Long, List<Integer>> e : lists.entrySet())
			{
				int[] a = new int[e.getValue().size()];
				for (int i = 0; i < a.length; i++)
					a[i] = e.getValue().get(i);
				cells.put(e.getKey(), a);
			}
		}

		private static long key(int i, int j)
		{
			return ((long) i << 32) ^ (j & 0xffffffffL);
		}

		/** @return the nearest point's index (-1 for none within radius, about) and its distance */
		double[] nearest(double x, double y, double radius)
		{
			int cx = (int) Math.floor(x / cell), cy = (int) Math.floor(y / cell), r = (int) Math.ceil(radius / cell);
			int best = -1;
			double bd = Double.MAX_VALUE;
			for (int i = cx - r; i <= cx + r; i++)
				for (int j = cy - r; j <= cy + r; j++)
				{
					int[] list = cells.get(key(i, j));
					if (list == null)
						continue;
					for (int k : list)
					{
						double dx = points[k][0] - x, dy = points[k][1] - y, d = dx * dx + dy * dy;
						if (d < bd)
						{
							bd = d;
							best = k;
						}
					}
				}
			return new double[] { best, best < 0 ? Double.POSITIVE_INFINITY : Math.sqrt(bd) };
		}
	}
}
