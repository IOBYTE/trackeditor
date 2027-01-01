package utils.geo;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Checks where the heights are taken straight across a known bridge or tunnel when the
 * ground's sides there aren't steep (EdgeHeights.bridgeSpan, KINK): the ground sagging
 * over a tunnel under the track, or humped under a bridge over it, is; a road's own
 * crests and dips, and a real lap with a crossing put at any of its points, aren't.
 *
 * Usage: BridgeKinkCheck algarve_edge_heights.csv (tests/heights')
 */
public class BridgeKinkCheck
{
	private static int	failed;

	/** a made-up lap's height at a distance along it, m */
	private interface Profile
	{
		double at(double s);
	}

	private static final int	N	= 1500;

	/** @return where a crossing 1500 m along a 3 km lap with points so far apart is straightened from and to, m from it; "as it is" for not */
	private static String span(Profile profile, double apart)
	{
		int n = (int) (2 * N / apart);
		double[] z = new double[n], at = new double[n + 1];
		for (int i = 0; i <= n; i++)
			at[i] = i * apart;
		for (int i = 0; i < n; i++)
			z[i] = profile.at(at[i] - N);
		int mid = (int) Math.round(N / apart);
		int[] s = EdgeHeights.bridgeSpan(z, at, mid, mid, false);
		return s == null ? "as it is" : String.format(Locale.US, "%.0f to %.0f", at[s[0]] - N, at[s[1]] - N);
	}

	/** a sag or hump: its height, level over half a width and sloping evenly to nothing over the sides */
	private static double bump(double s, double height, double half, double sides)
	{
		double out = Math.abs(s) - half;
		return out <= 0 ? height : out >= sides ? 0 : height * (1 - out / sides);
	}

	public static void main(String[] args) throws Exception
	{
		// a road rolling as they do: grades to 6%, and 15% up a hill
		Profile rolling = s -> 12 * Math.sin(2 * Math.PI * s / 1500) + 0.15 * 40 * Math.sin(s / 40 / Math.PI) / 2;
		check("as it is", span(rolling, 2), "a rolling road: left");
		// Hockenheim's tunnel: 1 m down and up again in 28 m, its sides 15%
		check("-18 to 18", span(s -> rolling.at(s) + bump(s, -1, 5, 7), 2), "a sag 1 m deep over a tunnel, its sides 14%: straight across");
		// Mont-Tremblant's bridge: a hump 0.4 m high
		check("-14 to 14", span(s -> rolling.at(s) + bump(s, 0.4, 4, 4), 2), "a hump 0.4 m high under a bridge, its sides 10%: straight across");
		check("as it is", span(s -> rolling.at(s) + bump(s - 200, -1, 5, 7), 2), "a sag 200 m from the crossing: not its, left");
		// a crest as tight as real tracks have (110 m radius), at the crossing
		check("as it is", span(s -> Math.abs(s) < 11 ? -s * s / 220 : -11 * 11 / 220.0 - 0.1 * (Math.abs(s) - 11), 2), "a real crest, 110 m radius: left");
		// heights far apart change grade at each
		check("as it is", span(s -> 2 * Math.sin(s / 15), 10), "heights 10 m apart on a wavy road: left");
		// 2 cm of noise
		final java.util.Random random = new java.util.Random(5);
		check("as it is", span(s -> rolling.at(s) + 0.02 * random.nextGaussian(), 2), "2 cm of noise: left");
		// steep sides, as before
		check("-16 to 16", span(s -> bump(s, -5, 6, 4), 2), "a cutting 5 m deep: straight across, as before");

		// Algarve's lap (0.5 m lidar): a crossing put at any of its points
		List<double[]> rows = new ArrayList<double[]>();
		for (String line : Files.readAllLines(Paths.get(args[0])))
			if (!line.startsWith("#") && !line.startsWith("right"))
			{
				String[] v = line.split(",");
				double[] r = new double[6];
				for (int i = 0; i < 6; i++)
					r[i] = Double.parseDouble(v[i]);
				rows.add(r);
			}
		int n = rows.size(), changed = 0;
		double[] z = new double[n], at = new double[n + 1];
		for (int i = 0; i < n; i++)
		{
			double[] a = rows.get(i), b = rows.get((i + 1) % n);
			z[i] = (a[2] + a[5]) / 2;
			at[i + 1] = at[i] + Math.hypot((a[0] + a[3] - b[0] - b[3]) / 2, (a[1] + a[4] - b[1] - b[4]) / 2);
		}
		for (int i = 0; i < n; i++)
			if (EdgeHeights.bridgeSpan(z, at, i, i, false) != null)
				changed++;
		check("0 of " + n, changed + " of " + n, "Algarve, with a crossing put at each of its points: none straightened");

		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	private static void check(String wanted, String got, String what)
	{
		boolean ok = wanted.equals(got);
		System.out.println((ok ? "ok      " : "FAILED  ") + what + ": " + got + (ok ? "" : " (not " + wanted + ")"));
		if (!ok)
			failed++;
	}
}
