package utils;

import java.util.List;
import java.util.Locale;
import utils.geo.RacewayLoop;
import utils.geo.Raceways;

/**
 * Checks the lap where a one-way loop that isn't the circuit's joins it at both ends
 * (Croft's rallycross, from its chicane back to its main straight): the lap through the
 * start-finish line goes round the circuit, not up the loop against its one-way tag,
 * though that's longer (RacewayLoop.build). See README.md.
 */
public class OneWayCheck
{
	/** where the lap is on the earth */
	static final double			LAT0	= 54.45, LON0 = -1.55;
	/**
	 * the main straight, on from it to the chicane, on from there round to the straight, and the loop
	 * (straight on at the chicane, the circuit turning off, as at Croft): x east, y north, m
	 */
	static final double[][][]	WAYS	= {
		{ { -400, 0 }, { -200, 0 }, { 0, 0 } },
		{ { 0, 0 }, { 300, 0 }, { 400, 60 }, { 400, 200 }, { 300, 200 } },
		{ { 300, 200 }, { 270, 260 }, { 250, 500 }, { -600, 500 }, { -700, 200 }, { -400, 0 } },
		{ { 300, 200 }, { 220, 200 }, { 150, 195 }, { 80, 190 }, { 0, 190 }, { -160, 185 }, { -220, 150 }, { -220, 100 }, { -160, 60 }, { -50, 40 },
			{ -20, 20 }, { 0, 0 } } };

	private OneWayCheck()
	{
	}

	public static void main(String[] args) throws Exception
	{
		double ky = 6371008.8 * Math.PI / 180, kx = ky * Math.cos(Math.toRadians(LAT0));
		StringBuilder json = new StringBuilder("{\"elements\":[");
		double[] length = new double[WAYS.length];
		for (int w = 0; w < WAYS.length; w++)
		{
			json.append(w > 0 ? "," : "").append("{\"type\":\"way\",\"id\":").append(w + 1)
				.append(",\"tags\":{\"highway\":\"raceway\",\"oneway\":\"yes\"},\"geometry\":[");
			for (int i = 0; i < WAYS[w].length; i++)
			{
				double[] p = WAYS[w][i];
				json.append(i > 0 ? "," : "").append(String.format(Locale.US, "{\"lat\":%.9f,\"lon\":%.9f}", LAT0 + p[1] / ky, LON0 + p[0] / kx));
				if (i > 0)
					length[w] += Math.hypot(p[0] - WAYS[w][i - 1][0], p[1] - WAYS[w][i - 1][1]);
			}
			json.append("]}");
		}
		List<Raceways.Way> ways = Raceways.parse(json.append("]}").toString());
		List<double[]> start = java.util.Collections.singletonList(new double[] { LAT0, LON0 - 200 / kx });
		double circuit = length[0] + length[1] + length[2], wrong = length[0] + length[3] + length[2];
		RacewayLoop loop = RacewayLoop.build(ways, 12, 0, start, 0);
		int failed = 0;
		failed += check(wrong > 1.02 * circuit, String.format(Locale.US, "up the loop backwards is longer than the circuit: %.0f m, %.0f m", wrong, circuit));
		// (the lap's line is a curve through the points: a little longer than straight between them)
		double lap = loop == null ? 0 : loop.length();
		boolean along = false;
		double away = Double.POSITIVE_INFINITY;
		if (loop != null)
		{
			double[] a = loop.xy(LAT0, LON0 - 300 / kx), b = loop.xy(LAT0, LON0 - 280 / kx), k = loop.xy(LAT0, LON0 + 300 / kx);
			int from = loop.nearest(a[0], a[1]), to = loop.nearest(b[0], b[1]), n = loop.x.length;
			along = (to - from + n) % n < n / 2;
			int near = loop.nearest(k[0], k[1]);
			away = Math.hypot(loop.x[near] - k[0], loop.y[near] - k[1]);
		}
		failed += check(away < 5, String.format(Locale.US, "the lap goes round the circuit: %.0f m, %.1f m from its corner before the chicane", lap, away));
		failed += check(along, "it goes the way its ways' one-way tags say");
		System.out.println(failed == 0 ? "ok" : failed + " failed");
		System.exit(failed == 0 ? 0 : 1);
	}

	private static int check(boolean ok, String what)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what);
		return ok ? 0 : 1;
	}
}
