package utils;

import java.util.List;
import java.util.Locale;
import utils.geo.RacewayLoop;
import utils.geo.Raceways;

/**
 * Checks the lap where one way goes all the way round and meets itself part of the way
 * along, its last points a piece of another layout (Brasilia's): it's the circuit's, not a
 * loose end, and the lap stays on it where another way leaves it straighter on
 * (Raceways.mainCircuit, RacewayLoop.pieces, chain). The same for a closed way with a
 * short cut across it (Calabogie's), but not for one of two loops as long (Atlanta
 * Motorsports Park's). See README.md.
 */
public class RoundWayCheck
{
	/** where the lap is on the earth */
	static final double			LAT0	= -15.77, LON0 = -47.9;
	/**
	 * the way round, from a point on its lap past it again to another layout's way; that
	 * way, across the lap; a way that leaves the lap straighter on than the lap goes, and
	 * comes back; and a small loop beside them, with more points a metre: x east, y
	 * north, m
	 */
	static final double[][][]	WAYS	= {
		{ { 0, 0 }, { 300, 0 }, { 600, 0 }, { 700, 100 }, { 700, 300 }, { 660, 400 }, { 640, 500 }, { 700, 600 }, { 600, 700 }, { 300, 700 }, { 0, 700 },
			{ -200, 500 }, { -200, 200 }, { 0, 0 }, { 30, -30 } },
		{ { 30, -30 }, { 200, -100 }, { 400, -100 }, { 600, 0 } }, { { 700, 300 }, { 715, 420 }, { 720, 500 }, { 700, 600 } },
		{ { 900, 0 }, { 940, 0 }, { 960, 20 }, { 960, 60 }, { 940, 80 }, { 900, 80 }, { 880, 60 }, { 880, 20 }, { 900, 0 } } };

	/** a closed way, and a short cut across it, straighter on than it goes (the lap is begun on the piece with the most points: not the one cut off) */
	static final double[][][]	CUT		= {
		{ { 0, 0 }, { 300, 0 }, { 600, 0 }, { 700, -100 }, { 1000, -100 }, { 1100, 0 }, { 1100, 300 }, { 1000, 400 }, { 700, 400 }, { 600, 300 },
			{ 500, 300 }, { 400, 300 }, { 300, 300 }, { 200, 300 }, { 100, 300 }, { 0, 300 }, { -70, 240 }, { -100, 150 }, { -70, 60 }, { 0, 0 } },
		{ { 600, 0 }, { 650, 30 }, { 670, 150 }, { 650, 270 }, { 600, 300 } } };
	/** a closed way, and as long a loop off it and back to it straighter on: the two are the circuit */
	static final double[][][]	LOOPS	= {
		{ { 0, 0 }, { 300, 0 }, { 600, 0 }, { 620, 150 }, { 600, 300 }, { 300, 300 }, { 0, 300 }, { -100, 150 }, { 0, 0 } },
		{ { 600, 0 }, { 900, 0 }, { 1200, 0 }, { 1300, 150 }, { 1200, 300 }, { 900, 300 }, { 600, 300 } } };

	private RoundWayCheck()
	{
	}

	public static void main(String[] args) throws Exception
	{
		double[] length = new double[WAYS.length];
		List<Raceways.Way> ways = ways(WAYS, length);
		double ky = 6371008.8 * Math.PI / 180, kx = ky * Math.cos(Math.toRadians(LAT0));
		double lap = length[0] - Math.hypot(30, 30);
		List<Raceways.Way> main = Raceways.mainCircuit(ways, null);
		int failed = check(main.contains(ways.get(0)), "the way that goes round and meets itself is the circuit's");
		RacewayLoop loop = RacewayLoop.build(main, 12);
		double got = loop == null ? 0 : loop.length(), away = Double.POSITIVE_INFINITY;
		if (loop != null)
		{
			double[] k = loop.xy(LAT0 + 500 / ky, LON0 + 640 / kx);
			int near = loop.nearest(k[0], k[1]);
			away = Math.hypot(loop.x[near] - k[0], loop.y[near] - k[1]);
		}
		// (the lap's line is a curve through the points: a little longer than straight between them)
		failed += check(got > lap && got < 1.06 * lap, String.format(Locale.US, "the lap is that way's: %.0f m, the way %.0f m round", got, lap));
		failed += check(away < 5, String.format(Locale.US, "it stays on it where another way leaves it straighter on: %.1f m from its corner there", away));
		length = new double[CUT.length];
		loop = RacewayLoop.build(Raceways.mainCircuit(ways(CUT, length), null), 12);
		got = loop == null ? 0 : loop.length();
		failed += check(got > length[0] && got < 1.06 * length[0],
			String.format(Locale.US, "a closed way with a short cut across it is the lap: %.0f m, the way %.0f m round", got, length[0]));
		length = new double[LOOPS.length];
		loop = RacewayLoop.build(Raceways.mainCircuit(ways(LOOPS, length), null), 12);
		got = loop == null ? 0 : loop.length();
		failed += check(got > 1.3 * length[0],
			String.format(Locale.US, "one of two loops as long isn't the lap on its own: %.0f m, the closed one %.0f m round", got, length[0]));
		System.out.println(failed == 0 ? "ok" : failed + " failed");
		System.exit(failed == 0 ? 0 : 1);
	}

	/** @return the ways, one-way the way their points run, how long each is, m, in length */
	private static List<Raceways.Way> ways(double[][][] from, double[] length) throws Exception
	{
		double ky = 6371008.8 * Math.PI / 180, kx = ky * Math.cos(Math.toRadians(LAT0));
		StringBuilder json = new StringBuilder("{\"elements\":[");
		for (int w = 0; w < from.length; w++)
		{
			json.append(w > 0 ? "," : "").append("{\"type\":\"way\",\"id\":").append(w + 1)
				.append(",\"tags\":{\"highway\":\"raceway\",\"oneway\":\"yes\"},\"geometry\":[");
			for (int i = 0; i < from[w].length; i++)
			{
				double[] p = from[w][i];
				json.append(i > 0 ? "," : "").append(String.format(Locale.US, "{\"lat\":%.9f,\"lon\":%.9f}", LAT0 + p[1] / ky, LON0 + p[0] / kx));
				if (i > 0)
					length[w] += Math.hypot(p[0] - from[w][i - 1][0], p[1] - from[w][i - 1][1]);
			}
			json.append("]}");
		}
		return Raceways.parse(json.append("]}").toString());
	}

	private static int check(boolean ok, String what)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what);
		return ok ? 0 : 1;
	}
}
