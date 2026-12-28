package utils.geo;

import java.util.Locale;
import java.util.Random;

/**
 * Checks how an edge's heights are put right where only it is off
 * (EdgeHeights.putRight) and taken from the middle's with their crossfall smoothed
 * (EdgeHeights.smoothCrossfall), on a made-up lap: 4 km, sampled every 2 m, over a hill,
 * the middle 0.1 m above the edges (a crown), banked in one corner (one edge up, the
 * other down, over 100 m), with a centimeter of noise:
 * <ul>
 * <li>nothing changes where nothing's off: the crown, the banking and the hill
 * kept;</li>
 * <li>an edge off where the other edge and the middle aren't (a spike, 10 m on a kerb,
 * 20 m low, across the lap's start) is put right: within 3 cm of the road, 6 cm
 * where the road starts or stops banking;</li>
 * <li>left as they are: an edge off for longer than the stretch its usual height is
 * taken over (80 m), both edges off together, the middle off, and the samples with no
 * height;</li>
 * <li>each edge from the middle, its crossfall smoothed (EdgeHeights.smoothCrossfall):
 * as smooth as the middle where one side is rough (5 cm, and 200 m on a kerb wobbling
 * 8 cm), off the road by at most 3 cm more than the middle (the crown, banking and
 * hill kept); where the middle has no height the edge's own is kept.</li>
 * </ul>
 * Usage: EdgeRepairCheck (no arguments)
 */
public class EdgeRepairCheck
{
	/** how many checks failed */
	private static int			failed;
	/** the lap's length and the samples' spacing (m) */
	private static final double	LAP	= 4000, STEP = 2;
	/** how many samples */
	private static final int	N	= (int) (LAP / STEP);

	/** only main is run */
	private EdgeRepairCheck()
	{
	}

	/**
	 * The made-up road's height across the track.
	 *
	 * @param s     how far along the lap (m)
	 * @param side  -1 the left edge, 0 the middle, 1 the right edge
	 * @return the height (m)
	 */
	static double road(double s, int side)
	{
		// a hill, a crown 0.1 m high, and banking from 600 to 900 m: the right edge 0.5 m up, the left down
		double hill = 200 + 8 * Math.sin(2 * Math.PI * s / LAP) + 2 * Math.sin(6 * Math.PI * s / LAP);
		double bank = s < 600 || s > 900 ? 0 : s < 700 ? (s - 600) / 100 : s > 800 ? (900 - s) / 100 : 1;
		return hill + (side == 0 ? 0 : -0.1 + side * 0.5 * bank);
	}

	/**
	 * Runs the checks, printing a line for each, and exits 0 when they all pass.
	 *
	 * @param args none
	 */
	public static void main(String[] args)
	{
		double[] along = new double[N], left = new double[N], right = new double[N], middle = new double[N];
		double[][] road = new double[3][N];
		Random random = new Random(7);
		for (int k = 0; k < N; k++)
		{
			along[k] = k * STEP;
			for (int side = -1; side <= 1; side++)
				road[side + 1][k] = road(along[k], side);
			left[k] = road[0][k] + 0.01 * random.nextGaussian();
			middle[k] = road[1][k] + 0.01 * random.nextGaussian();
			right[k] = road[2][k] + 0.01 * random.nextGaussian();
		}
		// nothing off
		{
			double[] l = EdgeHeights.putRight(left, right, middle, along, LAP), r = EdgeHeights.putRight(right, left, middle, along, LAP);
			int changed = changed(l, left) + changed(r, right);
			check(changed == 0, "nothing off: nothing changes (the crown, the banking and the hill kept)", changed + " changed");
		}
		// the right edge off where the left and the middle aren't: a spike of 2 m, 10 m on a kerb 0.6 m up, 20 m 0.4 m low and
		// across the lap's start on plain road; 10 m on a kerb and 20 m low where the road starts and stops banking
		{
			double[] r = right.clone();
			int[][] plain = { { 75, 76, 200 }, { 1000, 1005, 60 }, { 1300, 1310, -40 }, { 0, 3, 50 }, { N - 2, N, 50 } }, banking = { { 300, 305, 60 }, { 450, 460, -40 } };
			for (int[][] group : new int[][][] { plain, banking })
				for (int[] o : group)
					for (int k = o[0]; k < o[1]; k++)
						r[k] += o[2] / 100.0;
			double[] fixed = EdgeHeights.putRight(r, left, middle, along, LAP), l = EdgeHeights.putRight(left, r, middle, along, LAP);
			double plainWorst = worst(fixed, road[2], plain), bankingWorst = worst(fixed, road[2], banking);
			int others = 0;
			for (int k = 0; k < N; k++)
				if (fixed[k] != r[k] && !in(plain, k) && !in(banking, k))
					others++;
			check(plainWorst < 0.03 && bankingWorst < 0.06 && others == 0 && changed(l, left) == 0,
				"an edge off where the other edge and the middle aren't (a spike, 10 m on a kerb, 20 m low, across the lap's start) is put right: within 3 cm of the road,"
					+ " 6 cm where the road starts or stops banking; nothing else changed",
				String.format(Locale.US, "%.3f, %.3f m off the road at worst, %d others changed, %d of the other edge", plainWorst, bankingWorst, others, changed(l, left)));
		}
		// left as they are: off for 80 m, both edges off together, the middle off, no heights
		{
			double[] r = right.clone(), l = left.clone(), m = middle.clone();
			for (int k = 1200; k < 1240; k++)
				r[k] += 0.5;
			for (int k = 1400; k < 1405; k++)
			{
				r[k] += 0.4;
				l[k] += 0.4;
			}
			for (int k = 1600; k < 1605; k++)
				m[k] += 0.5;
			for (int k = 1800; k < 1803; k++)
				r[k] = Double.NaN;
			for (int k = 1850; k < 1853; k++)
				m[k] = Double.NaN;
			double[] fr = EdgeHeights.putRight(r, l, m, along, LAP), fl = EdgeHeights.putRight(l, r, m, along, LAP);
			int long80 = 0, both = 0, middleOff = 0, none = 0;
			for (int k = 1210; k < 1230; k++)
				long80 += fr[k] != r[k] ? 1 : 0;
			for (int k = 1400; k < 1405; k++)
				both += (fr[k] != r[k] ? 1 : 0) + (fl[k] != l[k] ? 1 : 0);
			for (int k = 1600; k < 1605; k++)
				middleOff += (fr[k] != r[k] ? 1 : 0) + (fl[k] != l[k] ? 1 : 0);
			for (int k = 1800; k < 1803; k++)
				none += Double.isNaN(fr[k]) ? 0 : 1;
			for (int k = 1850; k < 1853; k++)
				none += (fr[k] != r[k] ? 1 : 0) + (fl[k] != l[k] ? 1 : 0);
			check(long80 == 0 && both == 0 && middleOff == 0 && none == 0,
				"left as they are: an edge off for 80 m (its usual is off too), both edges off together, the middle off, the samples with no height",
				String.format(Locale.US, "%d, %d, %d, %d changed", long80, both, middleOff, none));
		}
		// each edge from the middle, its crossfall smoothed: as smooth as the middle where one side is rough, the crown, banking and hill kept
		{
			double[] r = right.clone();
			Random rough = new Random(11);
			// the right edge 5 cm rough, and 1.4 to 1.6 km on a kerb wobbling 8 cm every 6 m
			for (int k = 0; k < N; k++)
				r[k] += 0.05 * rough.nextGaussian() + (along[k] >= 1400 && along[k] < 1600 ? 0.08 * Math.sin(2 * Math.PI * along[k] / 6) : 0);
			double[] sr = EdgeHeights.smoothCrossfall(r, middle, along, LAP), sl = EdgeHeights.smoothCrossfall(left, middle, along, LAP);
			double roughRight = roughness(sr), roughLeft = roughness(sl), roughMiddle = roughness(middle);
			double worstRight = 0, worstLeft = 0, worstMiddle = 0;
			for (int k = 0; k < N; k++)
			{
				worstRight = Math.max(worstRight, Math.abs(sr[k] - road[2][k]));
				worstLeft = Math.max(worstLeft, Math.abs(sl[k] - road[0][k]));
				worstMiddle = Math.max(worstMiddle, Math.abs(middle[k] - road[1][k]));
			}
			check(roughRight < 1.5 * roughMiddle && roughLeft < 1.5 * roughMiddle && worstRight < worstMiddle + 0.03 && worstLeft < worstMiddle + 0.03,
				"each edge from the middle, its crossfall smoothed: as smooth as the middle where one side is rough (5 cm, and 200 m on a kerb),"
					+ " within 3 cm more of the road than the middle (the crown, banking and hill kept)",
				String.format(Locale.US, "roughness right %.4f, left %.4f, middle %.4f m (the rough right edge %.4f); %.3f, %.3f m off the road at worst, the middle %.3f",
					roughRight, roughLeft, roughMiddle, roughness(r), worstRight, worstLeft, worstMiddle));
		}
		// where the middle has no height the edge's own is kept, and an edge with none has none
		{
			double[] r = right.clone(), m = middle.clone();
			for (int k = 1850; k < 1853; k++)
				m[k] = Double.NaN;
			for (int k = 1800; k < 1803; k++)
				r[k] = Double.NaN;
			double[] sr = EdgeHeights.smoothCrossfall(r, m, along, LAP);
			int wrong = 0;
			for (int k = 1850; k < 1853; k++)
				wrong += sr[k] != r[k] ? 1 : 0;
			for (int k = 1800; k < 1803; k++)
				wrong += Double.isNaN(sr[k]) ? 0 : 1;
			check(wrong == 0, "where the middle has no height the edge's own is kept, and an edge with none has none", wrong + " wrong");
		}
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * How far heights put right are off the road.
	 *
	 * @param fixed the heights put right
	 * @param road  the road's
	 * @param off   stretches: first sample, the one after the last, how far off (cm)
	 * @return how far the heights put right in the stretches are off the road at worst (m)
	 */
	static double worst(double[] fixed, double[] road, int[][] off)
	{
		double worst = 0;
		for (int[] o : off)
			for (int k = o[0]; k < o[1]; k++)
				worst = Math.max(worst, Math.abs(fixed[k] - road[k]));
		return worst;
	}

	/**
	 * How rough heights are along the track.
	 *
	 * @param h heights at the samples (round the lap)
	 * @return the root mean square of each one's height from the middle of its neighbors' (m)
	 */
	static double roughness(double[] h)
	{
		double sum = 0;
		for (int k = 0; k < h.length; k++)
		{
			double d = h[k] - (h[(k + h.length - 1) % h.length] + h[(k + 1) % h.length]) / 2;
			sum += d * d;
		}
		return Math.sqrt(sum / h.length);
	}

	/**
	 * How many heights changed.
	 *
	 * @param a the heights after
	 * @param b and before
	 * @return how many differ
	 */
	static int changed(double[] a, double[] b)
	{
		int n = 0;
		for (int k = 0; k < a.length; k++)
			if (a[k] != b[k] && !(Double.isNaN(a[k]) && Double.isNaN(b[k])))
				n++;
		return n;
	}

	/**
	 * Whether a sample is in one of the stretches.
	 *
	 * @param off stretches: first sample, the one after the last, how far off (cm)
	 * @param k   a sample
	 * @return whether it's in one
	 */
	static boolean in(int[][] off, int k)
	{
		for (int[] o : off)
			if (k >= o[0] && k < o[1])
				return true;
		return false;
	}

	/**
	 * Prints a check's line, and counts it when it failed.
	 *
	 * @param ok     whether it passed
	 * @param what   what it checks
	 * @param detail what was found, or nothing
	 */
	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
