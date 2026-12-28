package utils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import utils.geo.RacewayLoop;
import utils.geo.Raceways;

/**
 * Checks which ways the OpenStreetMap import's lap is built from when nothing says
 * which (no layout, no start-finish line): a circuit of four sparse ways, two
 * straights STRAIGHT m long and two half circles RADIUS m round, each with only a few
 * points, and beside it, joining none of its ways, a twisty closed ring of RING_POINTS
 * points round a circle RING_RADIUS m round, more points than any of the circuit's
 * ways but shorter than the circuit (as Portland's motocross loop beside its circuit:
 * 163 points and 1 km, the circuit's ways 37 and 52 points and 3.3 km between them).
 * It fails when:
 * <ul>
 * <li>the main circuit rule (Raceways.mainCircuit) leaves the ring out, so the check
 * no longer tries what it's for;</li>
 * <li>the lap isn't the circuit, within 1% of its length (the ring was taken: the lap
 * was started from the way with the most points).</li>
 * </ul>
 * Usage: LoopCheck (no arguments)
 */
public class LoopCheck
{
	/** each straight's length, m */
	static final double	STRAIGHT	= 900;
	/** the half circles' radius, m */
	static final double	RADIUS		= 150;
	/** points along each half circle */
	static final int	BEND_POINTS	= 9;
	/** the ring's points */
	static final int	RING_POINTS	= 160;
	/** the ring's radius, m */
	static final double	RING_RADIUS	= 130;
	/** how far the ring's points wiggle in and out, m */
	static final double	RING_WIGGLE	= 12;
	/** where the lap is on the earth: its latitude */
	static final double	LAT0		= 45.6;
	/** where the lap is on the earth: its longitude */
	static final double	LON0		= -122.7;

	/** nothing to make: main does it all */
	private LoopCheck()
	{
	}

	/**
	 * Builds the ways, then the lap from them, and checks it.
	 *
	 * @param args none
	 * @throws Exception when the ways can't be read back
	 */
	public static void main(String[] args) throws Exception
	{
		List<String> ways = new ArrayList<String>();
		// the circuit, anticlockwise: the straights along y = 0 and y = 2 RADIUS, the
		// bends round (STRAIGHT, RADIUS) and (0, RADIUS)
		List<double[]> bottom = new ArrayList<double[]>(), right = new ArrayList<double[]>(), top = new ArrayList<double[]>(),
			left = new ArrayList<double[]>();
		bottom.add(new double[] { 0, 0 });
		bottom.add(new double[] { STRAIGHT, 0 });
		for (int i = 0; i < BEND_POINTS; i++)
		{
			double a = -Math.PI / 2 + Math.PI * i / (BEND_POINTS - 1);
			right.add(new double[] { STRAIGHT + RADIUS * Math.cos(a), RADIUS + RADIUS * Math.sin(a) });
			double b = Math.PI / 2 + Math.PI * i / (BEND_POINTS - 1);
			left.add(new double[] { RADIUS * Math.cos(b), RADIUS + RADIUS * Math.sin(b) });
		}
		top.add(new double[] { STRAIGHT, 2 * RADIUS });
		top.add(new double[] { 0, 2 * RADIUS });
		// exactly the straights' ends, so the ways join
		right.set(0, bottom.get(1));
		right.set(BEND_POINTS - 1, top.get(0));
		left.set(0, top.get(1));
		left.set(BEND_POINTS - 1, bottom.get(0));
		double circuit = length(bottom) + length(right) + length(top) + length(left);
		ways.add(way(1, "Circuit", bottom));
		ways.add(way(2, "Circuit", right));
		ways.add(way(3, "Circuit", top));
		ways.add(way(4, "Circuit", left));
		// the ring, south of the circuit, closed
		List<double[]> ring = new ArrayList<double[]>();
		for (int i = 0; i < RING_POINTS; i++)
		{
			double a = 2 * Math.PI * i / RING_POINTS, r = RING_RADIUS + RING_WIGGLE * Math.sin(9 * a);
			ring.add(new double[] { STRAIGHT / 2 + r * Math.cos(a), -RING_RADIUS - 100 + r * Math.sin(a) });
		}
		ring.add(ring.get(0));
		double ringLength = length(ring);
		ways.add(way(5, null, ring));
		String json = "{\"elements\":[" + String.join(",", ways) + "]}";

		List<Raceways.Way> all = Raceways.parse(json);
		List<Raceways.Way> main = Raceways.mainCircuit(all, "");
		boolean ringKept = false;
		for (Raceways.Way w : main)
			ringKept |= w.id == 5;
		int failures = 0;
		System.out.printf(Locale.US, "circuit %.0f m (ways of %d and %d points), ring %.0f m (%d points)%n", circuit, bottom.size(), right.size(),
			ringLength, ring.size());
		if (!ringKept)
		{
			System.out.println("FAILED: the main circuit rule leaves the ring out, so this doesn't check which ways the lap starts from");
			failures++;
		}
		RacewayLoop loop = RacewayLoop.build(main, 12, 0, null, 0);
		double lap = loop == null ? 0 : loop.length();
		System.out.printf(Locale.US, "lap %.0f m%n", lap);
		if (Math.abs(lap - circuit) > 0.01 * circuit)
		{
			System.out.printf(Locale.US, "FAILED: the lap is %.0f m, not the circuit's %.0f m%s%n", lap, circuit,
				Math.abs(lap - ringLength) < 0.01 * ringLength ? " (it's the ring, the way with the most points)" : "");
			failures++;
		}
		System.out.println(failures == 0 ? "ok" : failures + " failed");
		System.exit(failures == 0 ? 0 : 1);
	}

	/**
	 * A raceway as Overpass gives it.
	 *
	 * @param id its id
	 * @param name its name, or null for none
	 * @param points its points, x east and y north of LAT0, LON0, m
	 * @return the way's JSON
	 */
	static String way(long id, String name, List<double[]> points)
	{
		double ky = 6371008.8 * Math.PI / 180, kx = ky * Math.cos(Math.toRadians(LAT0));
		StringBuilder s = new StringBuilder();
		s.append("{\"type\":\"way\",\"id\":").append(id).append(",\"tags\":{\"highway\":\"raceway\"");
		if (name != null)
			s.append(",\"name\":\"").append(name).append('"');
		s.append("},\"geometry\":[");
		for (int i = 0; i < points.size(); i++)
			s.append(i > 0 ? "," : "").append(String.format(Locale.US, "{\"lat\":%.9f,\"lon\":%.9f}", LAT0 + points.get(i)[1] / ky,
				LON0 + points.get(i)[0] / kx));
		return s.append("]}").toString();
	}

	/**
	 * How long a line is.
	 *
	 * @param points its points, m
	 * @return how long the line through them is, m
	 */
	static double length(List<double[]> points)
	{
		double l = 0;
		for (int i = 1; i < points.size(); i++)
			l += Math.hypot(points.get(i)[0] - points.get(i - 1)[0], points.get(i)[1] - points.get(i - 1)[1]);
		return l;
	}
}
