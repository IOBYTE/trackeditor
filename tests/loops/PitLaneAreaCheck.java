package utils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import utils.geo.RacewayImport;

/**
 * Checks the road's width where its surface is mapped as one area with the pit lane
 * beside it, as Bahrain's and Goodwood's are (RacewayLoop.setPitLanes): there the
 * area's edge is the lane's, not the road's. The ways are made up here, a circuit of
 * two straights STRAIGHT m long and two half circles RADIUS m round with a road ROAD
 * m wide mapped as an area (its two edges), which goes out OUT m from the center line
 * on the outside of one straight, round a pit lane LANE m from it. It fails when:
 * <ul>
 * <li>beside the lane the road isn't as wide as it is elsewhere, on that side or the
 * other, or the edge has a step where that starts and ends;</li>
 * <li>away from the lane its widths aren't the area's;</li>
 * <li>without the pit lane's way the area's edge isn't the road's, or with a pit lane
 * outside the area anything changes;</li>
 * <li>a fixed-width track (without variable widths) changes.</li>
 * </ul>
 * Usage: PitLaneAreaCheck (no arguments)
 */
public class PitLaneAreaCheck
{
	/** each straight's length, m */
	static final double	STRAIGHT	= 900;
	/** the half circles' radius, m */
	static final double	RADIUS		= 150;
	/** the road's width, m */
	static final double	ROAD		= 14;
	/** how far from the center line the pit lane is, and the area's edge beside it, m */
	static final double	LANE		= 14, OUT = 17;
	/** where along the bottom straight the area starts to widen, is all out, starts back and is back, m */
	static final double	FROM		= 250, WIDE = 310, BACK = 590, TO = 650;

	private static int	failures;

	private PitLaneAreaCheck()
	{
	}

	/**
	 * Builds the lap with and without the pit lane, and checks its half widths.
	 *
	 * @param args none
	 * @throws Exception when the ways can't be read back
	 */
	public static void main(String[] args) throws Exception
	{
		List<double[]> outer = ring(ROAD / 2), inner = ring(-ROAD / 2);
		// the outside of the bottom straight goes out round the pit lane
		List<double[]> wide = new ArrayList<double[]>();
		for (double[] p : outer)
		{
			wide.add(p);
			if (wide.size() == 1)
				// (a point every 10 m, as OpenStreetMap has them on such an edge at its closest)
				for (double x = 10; x < STRAIGHT; x += 10)
					wide.add(new double[] { x, -ROAD / 2 - (OUT - ROAD / 2) * Math.max(0, Math.min(1, Math.min((x - FROM) / (WIDE - FROM), (TO - x) / (TO - BACK)))) });
		}
		String road = LoopCheck.way(1, "Circuit", ring(0));
		String area = area(2, wide), hole = area(3, inner);
		String lane = LoopCheck.way(4, "Pit Lane", LayoutGapCheck.line(new double[] { FROM, 0 }, new double[] { WIDE, -LANE }, new double[] { BACK, -LANE }, new double[] { TO, 0 }));
		String away = LoopCheck.way(4, "Pit Lane", LayoutGapCheck.line(new double[] { FROM, 0 }, new double[] { WIDE, -40 }, new double[] { BACK, -40 }, new double[] { TO, 0 }));

		double[][] with = halves(true, road, area, hole, lane), without = halves(true, road, area, hole), beyond = halves(true, road, area, hole, away);
		double[][] fixed = halves(false, road, area, hole, lane), fixedWithout = halves(false, road, area, hole);
		double half = ROAD / 2;
		double[] beside = range(with, WIDE + 5, BACK - 5), before = range(without, WIDE + 5, BACK - 5);
		check(near(before[0], OUT) && near(before[1], OUT), "without the pit lane's way the area's edge is the road's", before);
		check(near(beside[0], half) && near(beside[1], half), "beside the pit lane the road is as wide as elsewhere, not out to the lane's edge", beside);
		check(near(beside[2], half) && near(beside[3], half), "its other side as it was", beside);
		boolean same = with.length == without.length;
		for (int i = 0; same && i < with.length; i++)
			if (!(with[i][0] > FROM - 5 && with[i][0] < TO + 5))
				same = Math.abs(with[i][1] - without[i][1]) < 1e-9 && Math.abs(with[i][2] - without[i][2]) < 1e-9;
		check(same, "and away from it the area's, as they were", null);
		double[] ends = range(with, FROM - 60, TO + 60);
		check(ends[1] < half + 0.6 && ends[4] < 1, "with no step where the lane starts and ends", ends);
		check(same(beyond, without), "a pit lane outside the area changes nothing", null);
		check(same(fixed, fixedWithout), "a fixed-width track doesn't change", null);

		System.out.println(failures == 0 ? "ok" : failures + " failed");
		System.exit(failures == 0 ? 0 : 1);
	}

	/** @return the circuit anticlockwise from the bottom straight's start, this far outside its center line, closed */
	private static List<double[]> ring(double out)
	{
		List<double[]> ring = new ArrayList<double[]>();
		for (int side = 0; side < 2; side++)
			for (int i = 0; i <= 60; i++)
			{
				double a = (side == 0 ? -Math.PI / 2 : Math.PI / 2) + Math.PI * i / 60;
				ring.add(new double[] { (side == 0 ? STRAIGHT : 0) + (RADIUS + out) * Math.cos(a), RADIUS + (RADIUS + out) * Math.sin(a) });
			}
		// from the bottom straight's start
		ring.add(0, ring.get(ring.size() - 1));
		return ring;
	}

	/** @return a way that's the road's surface (area:highway=raceway) */
	private static String area(long id, List<double[]> points)
	{
		return LoopCheck.way(id, null, points).replace("\"highway\":\"raceway\"", "\"area:highway\":\"raceway\"");
	}

	/**
	 * The lap's half widths, as the import has them.
	 *
	 * @param variable whether the widths can vary
	 * @param ways the ways
	 * @return for each point: how far along the bottom straight it is (NaN off it), its half width outside, and inside
	 */
	private static double[][] halves(boolean variable, String... ways) throws Exception
	{
		RacewayImport imp = new RacewayImport(variable);
		imp.setRaceways("{\"elements\":[" + String.join(",", ways) + "]}", 0);
		imp.chooseMainCircuit(null, LayoutGapCheck.LEAVE_OUT);
		imp.buildLoop(null, 12, 0, 20, 0.2, false);
		double[][] h = imp.loop.halfWidths();
		int n = imp.loop.size();
		// (which way round the loop goes, and where the bottom straight is in its own frame)
		double[] a = imp.loop.xy(LoopCheck.LAT0, LoopCheck.LON0);
		double[][] out = new double[n][];
		for (int i = 0; i < n; i++)
		{
			double x = imp.loop.x[i] - a[0], y = imp.loop.y[i] - a[1], next = imp.loop.x[(i + 1) % n] - a[0];
			boolean on = Math.abs(y) < 3 && x > 0 && x < STRAIGHT;
			// anticlockwise the outside is on the right
			boolean forward = next > x;
			out[i] = new double[] { on ? x : Double.NaN, h[forward ? 0 : 1][i], h[forward ? 1 : 0][i] };
		}
		return out;
	}

	/** @return along the bottom straight from one place to another: the outside's least and most half width, the inside's, and the most the outside's changes in a point */
	private static double[] range(double[][] halves, double from, double to)
	{
		double[] r = { 1e9, 0, 1e9, 0, 0 };
		double last = Double.NaN;
		for (double[] h : halves)
			if (h[0] >= from && h[0] <= to)
			{
				r[0] = Math.min(r[0], h[1]);
				r[1] = Math.max(r[1], h[1]);
				r[2] = Math.min(r[2], h[2]);
				r[3] = Math.max(r[3], h[2]);
				if (!Double.isNaN(last))
					r[4] = Math.max(r[4], Math.abs(h[1] - last));
				last = h[1];
			}
		return r;
	}

	private static boolean near(double a, double b)
	{
		return Math.abs(a - b) < 0.3;
	}

	private static boolean same(double[][] a, double[][] b)
	{
		if (a.length != b.length)
			return false;
		for (int i = 0; i < a.length; i++)
			if (Math.abs(a[i][1] - b[i][1]) > 1e-9 || Math.abs(a[i][2] - b[i][2]) > 1e-9)
				return false;
		return true;
	}

	private static void check(boolean ok, String what, double[] r)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (r == null ? ""
			: String.format(Locale.US, ": outside %.2f to %.2f m, inside %.2f to %.2f m", r[0], r[1], r[2], r[3])));
		if (!ok)
			failures++;
	}
}
