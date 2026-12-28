package utils.geo;

import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;
import java.util.Random;

/**
 * Checks the height a point cloud's terrain gives a place (CloudTerrain.heightAt) on
 * made-up ground: a sloping plane, its points at random places as dense as the
 * surveys' ground points are (PNOA-LiDAR's half a point a square meter to São
 * Paulo's few), their heights with the noise a survey's have (3 cm), and a band 6 m
 * wide with no points (a wall or a building's edge beside a track):
 * <ul>
 * <li>how widely points are spread across their narrowest direction: none for points
 * in a line, the side's half for a square's corners;</li>
 * <li>with no noise, the heights are the plane's;</li>
 * <li>with the noise, no height is far off the plane, on open ground, or beside the
 * band and up to 1.5 m into it: a plane fitted to a few points nearly in a line, or
 * all to one side of the place, isn't used (it tilts with their noise, meters off
 * where it reaches out).</li>
 * </ul>
 * Usage: CloudFitCheck (no arguments)
 */
public class CloudFitCheck
{
	/** how many checks failed */
	private static int		failed;
	/** the made-up ground's side (m), and the band with no points: its west and east (m) */
	private static final double	SIDE	= 300, GAP_WEST = 150, GAP_EAST = 156;
	/** the places asked about in each part of the ground */
	private static final int	PLACES	= 50000;
	/** the farthest a height may be off the plane with the noise (m): a few times the noise */
	private static final double	WORST	= 0.25;

	/** only main is run */
	private CloudFitCheck()
	{
	}

	/**
	 * The made-up ground: a sloping plane.
	 *
	 * @param x m east
	 * @param y m north
	 * @return its height there (m)
	 */
	static double plane(double x, double y)
	{
		return 700 + 0.03 * x - 0.02 * y;
	}

	/**
	 * Runs the checks, printing a line for each, and exits 0 when they all pass.
	 *
	 * @param args none
	 */
	public static void main(String[] args)
	{
		// how widely points are spread: in a line, none; a 2 m square's corners, 1 m
		check(spread(new double[][] { { -1, -1 }, { 0, 0 }, { 1, 1 }, { 2, 2 } }) < 1e-9 && Math.abs(spread(new double[][] { { -1, -1 }, { 1, -1 }, { -1, 1 }, { 1, 1 } }) - 1) < 1e-9,
			"how widely points are spread across their narrowest direction: none in a line, 1 m for a 2 m square's corners",
			String.format(Locale.US, "%.6f, %.6f m", spread(new double[][] { { -1, -1 }, { 0, 0 }, { 1, 1 }, { 2, 2 } }),
				spread(new double[][] { { -1, -1 }, { 1, -1 }, { -1, 1 }, { 1, 1 } })));
		// no noise: the plane's heights
		{
			CloudTerrain t = ground(4, 0, 1);
			double[] open = off(t, 20, GAP_WEST - 20, 2), beside = off(t, GAP_WEST - 1.5, GAP_WEST, 3);
			check(open[2] < 0.002 && beside[2] < 0.002, "no noise, 4 points a square meter: the plane's heights, on open ground and beside the band with none",
				String.format(Locale.US, "%.4f, %.4f m off at worst", open[2], beside[2]));
		}
		// the noise, as dense as the surveys' ground points
		for (double density : new double[] { 0.5, 2, 4 })
		{
			CloudTerrain t = ground(density, 0.03, 4);
			double[] open = off(t, 20, GAP_WEST - 20, 5), beside = off(t, GAP_WEST - 0.5, GAP_WEST + 1.5, 6);
			check(open[2] < WORST && beside[2] < WORST,
				String.format(Locale.US, "%.1f points a square meter, 3 cm of noise: no height more than %.2f m off, on open ground, beside the band with none and up to 1.5 m into it", density, WORST),
				String.format(Locale.US, "open 99.9%% %.3f, worst %.3f m; beside it 99.9%% %.3f, worst %.3f m", open[1], open[2], beside[1], beside[2]));
		}
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * How widely points are spread, as heightAt measures it.
	 *
	 * @param points x and y from a place (m), each weighed 1
	 * @return their spread across their narrowest direction (m)
	 */
	static double spread(double[][] points)
	{
		double sw = 0, sx = 0, sy = 0, sxx = 0, sxy = 0, syy = 0;
		for (double[] p : points)
		{
			sw++;
			sx += p[0];
			sy += p[1];
			sxx += p[0] * p[0];
			sxy += p[0] * p[1];
			syy += p[1] * p[1];
		}
		return CloudTerrain.spread(sw, sx, sy, sxx, sxy, syy);
	}

	/**
	 * The made-up ground's terrain: points at random places, none in the band.
	 *
	 * @param density points a square meter
	 * @param noise the standard deviation of their heights' noise (m)
	 * @param seed where the random places and noise start from
	 * @return the terrain of the points
	 */
	static CloudTerrain ground(double density, double noise, long seed)
	{
		Random random = new Random(seed);
		int n = (int) (density * SIDE * SIDE), k = 0;
		float[] xyz = new float[3 * n];
		for (int i = 0; i < n; i++)
		{
			double x = random.nextDouble() * SIDE, y = random.nextDouble() * SIDE, z = plane(x, y) + noise * random.nextGaussian();
			if (x > GAP_WEST && x < GAP_EAST)
				continue;
			xyz[k++] = (float) x;
			xyz[k++] = (float) y;
			xyz[k++] = (float) z;
		}
		return new CloudTerrain(Collections.singletonList(new CloudTerrain.Piece(0, 0, Arrays.copyOf(xyz, k))));
	}

	/**
	 * How far the heights at random places are off the plane (none counts as off by
	 * an infinite amount).
	 *
	 * @param t the terrain
	 * @param west the places' west (m east)
	 * @param east and east
	 * @param seed where the random places start from
	 * @return the median, 99.9% of them, and the worst (m)
	 */
	static double[] off(CloudTerrain t, double west, double east, long seed)
	{
		Random random = new Random(seed);
		double[] off = new double[PLACES];
		for (int i = 0; i < PLACES; i++)
		{
			double x = west + random.nextDouble() * (east - west), y = 20 + random.nextDouble() * (SIDE - 40);
			double h = t.heightAt(x, y);
			off[i] = Double.isNaN(h) ? Double.POSITIVE_INFINITY : Math.abs(h - plane(x, y));
		}
		Arrays.sort(off);
		return new double[] { off[PLACES / 2], off[(int) (PLACES * 0.999)], off[PLACES - 1] };
	}

	/**
	 * Prints a check's line, and counts it when it failed.
	 *
	 * @param ok whether it passed
	 * @param what what it checks
	 * @param detail what was found, or nothing
	 */
	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
