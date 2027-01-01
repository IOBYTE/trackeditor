package utils.geo;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.github.mreutegg.laszip4j.LASHeader;
import com.github.mreutegg.laszip4j.LASPoint;
import com.github.mreutegg.laszip4j.LASReader;

/**
 * The terrain of a LiDAR point cloud near some places: the points of the classes
 * that are the ground, from the parts of the cloud read (an octree's nodes: EPT's,
 * EptCloud, or a COPC file's, CopcFile), and the height at a place as the plane that
 * fits the nearest of them, when they're spread out (heightAt). The parts are read
 * from LAS or LAZ (laszip4j, LGPL 2.1), down an octree till the points are as dense
 * as wanted (nodes).
 */
final class CloudTerrain
{
	/** the points wanted a pixel, at the resolution asked for, to stop going down an octree */
	static final double	POINTS	= 8;
	/** the nearest terrain points a height is fitted to: within these distances (m), the nearest first */
	static final double[]	RADII	= { 1, 2, 4 };
	/**
	 * a plane is fitted only to points spread out at least this part of the radius
	 * across their narrowest direction (spread): in a strip, and the plane tilts with
	 * their noise, meters off where it reaches out to the place (three points nearly in
	 * a line, or all to one side of it). Points all round a place on one side of a line
	 * through it (beside a wall) are spread 0.23 of the radius: a plane still, not
	 * their mean, which is off by the slope times how far they're off the place.
	 */
	static final double	PLANE_SPREAD	= 0.2;
	/** a file kept this long is read again (days): a survey's points don't change */
	static final long	KEEP_DAYS	= 365;

	/** a part of a cloud's terrain: x, y (m from its origin) and height, three floats a point */
	static final class Piece
	{
		final double	ox, oy;
		final float[]	xyz;

		Piece(double ox, double oy, float[] xyz)
		{
			this.ox = ox;
			this.oy = oy;
			this.xyz = xyz;
		}
	}

	/** places asked about, in the cloud's coordinates (m): a node is wanted when its square is within reach of one */
	interface Wanted
	{
		boolean near(double west, double south, double east, double north);
	}

	/**
	 * @return places (the cloud's coordinates, m; NaN for none) as wanted: a node's
	 *         square within reach of one of them (found by 64 m square)
	 */
	static Wanted near(final double[] x, final double[] y, final double reach)
	{
		final Map<Long, List<Integer>> squares = new HashMap<Long, List<Integer>>();
		for (int i = 0; i < x.length; i++)
			if (!Double.isNaN(x[i]) && !Double.isNaN(y[i]))
				squares.computeIfAbsent(key((long) Math.floor(x[i] / 64), (long) Math.floor(y[i] / 64)), k -> new ArrayList<Integer>()).add(i);
		return (west, south, east, north) -> {
			for (long sx = (long) Math.floor((west - reach) / 64); sx <= (long) Math.floor((east + reach) / 64); sx++)
				for (long sy = (long) Math.floor((south - reach) / 64); sy <= (long) Math.floor((north + reach) / 64); sy++)
				{
					List<Integer> in = squares.get(key(sx, sy));
					if (in != null)
						for (int i : in)
							if (x[i] >= west - reach && x[i] <= east + reach && y[i] >= south - reach && y[i] <= north + reach)
								return true;
				}
			return false;
		};
	}

	/** an octree's nodes: those over a square of a depth (its nodes at each height), with their point counts */
	interface Octree
	{
		/** @return the nodes over square nx, ny of depth d (keys "D-X-Y-Z") and their point counts, as many as there are */
		Map<String, Long> column(int d, long nx, long ny) throws IOException;
	}

	/**
	 * @return the nodes of an octree over places wanted, from the root down till the
	 *         points over a square (its nodes', all their heights, and those above)
	 *         are density a square meter or more
	 * @param west, south, width the root's square (m)
	 */
	static List<String> nodes(Octree tree, double west, double south, double width, Wanted wanted, double density) throws IOException
	{
		List<String> out = new ArrayList<String>();
		visit(tree, west, south, width, 0, 0, 0, 0, wanted, density, out);
		return out;
	}

	private static void visit(Octree tree, double west0, double south0, double width, int d, long nx, long ny, double above, Wanted wanted, double density,
		List<String> out) throws IOException
	{
		double w = width / (1L << d);
		double west = west0 + nx * w, south = south0 + ny * w;
		if (!wanted.near(west, south, west + w, south + w))
			return;
		long n = 0;
		for (Map.Entry<String, Long> e : tree.column(d, nx, ny).entrySet())
			if (e.getValue() > 0)
			{
				out.add(e.getKey());
				n += e.getValue();
			}
		if (n == 0)
			return;
		double dense = above + n / (w * w);
		if (dense >= density || d >= 30)
			return;
		for (int k = 0; k < 4; k++)
			visit(tree, west0, south0, width, d + 1, 2 * nx + (k & 1), 2 * ny + (k >> 1), dense, wanted, density, out);
	}

	/**
	 * @return the terrain's points in LAS or LAZ bytes: those of the classes wanted,
	 *         from an origin (m)
	 */
	static Piece read(byte[] las, boolean[] classes, double ox, double oy) throws IOException
	{
		try
		{
			LASHeader h = LASReader.getHeader(new ByteArrayInputStream(las));
			double sx = h.getXScaleFactor(), sy = h.getYScaleFactor(), sz = h.getZScaleFactor();
			double dx = h.getXOffset() - ox, dy = h.getYOffset() - oy, dz = h.getZOffset();
			float[] out = new float[3 * 1024];
			int n = 0;
			long points = 0, said = h.getNumberOfPointRecords() > 0 ? h.getNumberOfPointRecords() : h.getLegacyNumberOfPointRecords() & 0xffffffffL;
			for (LASPoint p : LASReader.getPoints(new ByteArrayInputStream(las)))
			{
				points++;
				if (!classes[p.getClassification() & 255])
					continue;
				if (3 * n + 3 > out.length)
					out = Arrays.copyOf(out, 2 * out.length);
				out[3 * n] = (float) (p.getX() * sx + dx);
				out[3 * n + 1] = (float) (p.getY() * sy + dy);
				out[3 * n + 2] = (float) (p.getZ() * sz + dz);
				n++;
			}
			if (points < said)
				throw new IOException("LAZ: cut short: " + points + " of " + said + " points");
			return new Piece(ox, oy, Arrays.copyOf(out, 3 * n));
		}
		catch (RuntimeException e)
		{
			throw new IOException("LAZ: points that can't be read: " + e, e);
		}
	}

	/** @return a table of the classes wanted (0 to 255) */
	static boolean[] classes(int... wanted)
	{
		boolean[] c = new boolean[256];
		for (int k : wanted)
			c[k & 255] = true;
		return c;
	}

	/** gets a file's bytes from the server (see read) */
	interface Download
	{
		byte[] get() throws IOException;
	}

	/** makes what's wanted of a file's bytes; fails when they're cut short or damaged (see read) */
	interface Parse<T>
	{
		T parse(byte[] bytes) throws IOException;
	}

	/**
	 * What's in a file: as kept between sessions, else downloaded, and kept once it's
	 * been read. A kept one that can't be read (damaged, or cut short) is deleted and
	 * downloaded again, rather than failing till it's KEEP_DAYS old.
	 *
	 * @param f where it's kept
	 * @param download gets it
	 * @param parse reads it (from its bytes alone: its failing says they're bad)
	 * @return what parse made of it
	 * @throws IOException when it can't be had, or what was downloaded can't be read
	 */
	static <T> T read(File f, Download download, Parse<T> parse) throws IOException
	{
		byte[] had = kept(f);
		if (had != null)
			try
			{
				return parse.parse(had);
			}
			catch (IOException | RuntimeException damaged)
			{
				f.delete();
			}
		byte[] bytes = download.get();
		T made;
		try
		{
			made = parse.parse(bytes);
		}
		catch (RuntimeException e)
		{
			throw new IOException("a download that can't be read (" + f.getName() + "): " + e, e);
		}
		keep(f, bytes);
		return made;
	}

	/** @return a file kept between sessions, null when there's none or it's KEEP_DAYS old */
	static byte[] kept(File f)
	{
		if (f.isFile() && System.currentTimeMillis() - f.lastModified() < KEEP_DAYS * 24 * 3600 * 1000L)
			try
			{
				return java.nio.file.Files.readAllBytes(f.toPath());
			}
			catch (IOException e)
			{
				// downloaded again
			}
		return null;
	}

	/** Keeps what's downloaded; not kept when it can't be written: downloaded again next time. */
	static void keep(File f, byte[] bytes)
	{
		try
		{
			f.getParentFile().mkdirs();
			File part = new File(f.getParentFile(), f.getName() + "." + Thread.currentThread().getId() + ".part");
			java.nio.file.Files.write(part.toPath(), bytes);
			java.nio.file.Files.move(part.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		}
		catch (IOException | RuntimeException e)
		{
			// downloaded again next time
		}
	}

	/** the points from the first piece's origin, sorted by cell, and where each cell's are */
	private final double			ox, oy;
	private final float[]			x, y, z;
	private final Map<Long, int[]>	cells	= new HashMap<Long, int[]>();
	/** the cells' size, m */
	private static final double		CELL	= 2;

	CloudTerrain(List<Piece> pieces)
	{
		ox = pieces.isEmpty() ? 0 : pieces.get(0).ox;
		oy = pieces.isEmpty() ? 0 : pieces.get(0).oy;
		// the points by cell: how many in each, where each cell's start, then each point in its place
		Map<Long, int[]> count = new HashMap<Long, int[]>();
		int n = 0;
		for (Piece p : pieces)
		{
			float sx = (float) (p.ox - ox), sy = (float) (p.oy - oy);
			for (int i = 0; i + 2 < p.xyz.length; i += 3, n++)
			{
				long k = key(p.xyz[i] + sx, p.xyz[i + 1] + sy);
				int[] c = count.get(k);
				if (c == null)
					count.put(k, c = new int[1]);
				c[0]++;
			}
		}
		int start = 0;
		for (Map.Entry<Long, int[]> e : count.entrySet())
		{
			cells.put(e.getKey(), new int[] { start, start });
			start += e.getValue()[0];
		}
		x = new float[n];
		y = new float[n];
		z = new float[n];
		for (Piece p : pieces)
		{
			float sx = (float) (p.ox - ox), sy = (float) (p.oy - oy);
			for (int i = 0; i + 2 < p.xyz.length; i += 3)
			{
				float px = p.xyz[i] + sx, py = p.xyz[i + 1] + sy;
				int at = cells.get(key(px, py))[1]++;
				x[at] = px;
				y[at] = py;
				z[at] = p.xyz[i + 2];
			}
		}
	}

	private static long key(double px, double py)
	{
		return key((long) Math.floor(px / CELL), (long) Math.floor(py / CELL));
	}

	private static long key(long cx, long cy)
	{
		return (cx << 32) ^ (cy & 0xffffffffL);
	}

	/** @return how many terrain points there are */
	int size()
	{
		return x.length;
	}

	/**
	 * @return the height at a place (the cloud's coordinates, m): the plane fitted to
	 *         the terrain's points within the nearest of RADII that has three or more
	 *         spread out (PLANE_SPREAD; each weighed by how near); else the weighed
	 *         mean of those within the farthest; NaN when there are none within it
	 */
	double heightAt(double px, double py)
	{
		double qx = px - ox, qy = py - oy;
		for (double r : RADII)
		{
			double sw = 0, sx = 0, sy = 0, sz = 0, sxx = 0, sxy = 0, syy = 0, sxz = 0, syz = 0;
			int count = 0;
			long c0 = (long) Math.floor((qx - r) / CELL), c1 = (long) Math.floor((qx + r) / CELL);
			long r0 = (long) Math.floor((qy - r) / CELL), r1 = (long) Math.floor((qy + r) / CELL);
			for (long cy = r0; cy <= r1; cy++)
				for (long cx = c0; cx <= c1; cx++)
				{
					int[] span = cells.get(key(cx, cy));
					if (span == null)
						continue;
					for (int i = span[0]; i < span[1]; i++)
					{
						double dx = x[i] - qx, dy = y[i] - qy, d2 = dx * dx + dy * dy;
						if (d2 > r * r)
							continue;
						double w = 1 - d2 / (r * r) + 1e-3;
						sw += w;
						sx += w * dx;
						sy += w * dy;
						sz += w * z[i];
						sxx += w * dx * dx;
						sxy += w * dx * dy;
						syy += w * dy * dy;
						sxz += w * dx * z[i];
						syz += w * dy * z[i];
						count++;
					}
				}
			// a plane only from points spread out: in a strip, they tilt it with their noise
			if (count >= 3 && spread(sw, sx, sy, sxx, sxy, syy) >= PLANE_SPREAD * r)
			{
				// z = a + b dx + c dy, least squares: the 3x3 normal equations by Cramer's rule
				double[][] m = { { sw, sx, sy }, { sx, sxx, sxy }, { sy, sxy, syy } };
				double det = det3(m);
				// (a guard: spread out, they aren't in a line)
				if (Math.abs(det) > 1e-6 * sw * sw * sw * r * r * r * r)
					return det3(new double[][] { { sz, m[0][1], m[0][2] }, { sxz, m[1][1], m[1][2] }, { syz, m[2][1], m[2][2] } }) / det;
			}
			if (r == RADII[RADII.length - 1])
				return count > 0 ? sz / sw : Double.NaN;
		}
		return Double.NaN;
	}

	/**
	 * How widely points are spread across their narrowest direction, from their
	 * weighed sums as heightAt has them (x and y from the place).
	 *
	 * @param sw the weights' sum
	 * @param sx the weighed sum of x
	 * @param sy of y
	 * @param sxx of x squared
	 * @param sxy of x times y
	 * @param syy of y squared
	 * @return the square root of the smaller eigenvalue of their weighed covariance (m)
	 */
	static double spread(double sw, double sx, double sy, double sxx, double sxy, double syy)
	{
		double mx = sx / sw, my = sy / sw;
		double cxx = sxx / sw - mx * mx, cyy = syy / sw - my * my, cxy = sxy / sw - mx * my;
		return Math.sqrt(Math.max(0, (cxx + cyy) / 2 - Math.hypot((cxx - cyy) / 2, cxy)));
	}

	private static double det3(double[][] m)
	{
		return m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1]) - m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0])
			+ m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0]);
	}
}
