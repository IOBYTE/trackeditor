package utils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import utils.geo.RacewayImport;
import utils.geo.Raceways;

/**
 * Checks the lap of a layout whose relation leaves a piece of it out, as Palmer
 * Motorsports Park's does (relation 5224101: its lap way's two ends 9 m apart, the 9
 * m way between them not in it): the raceways it leaves out that join its loose
 * ends join it up (RacewayImport.layoutJoined), on made-up ways round a circuit of
 * two straights STRAIGHT m long and two half circles RADIUS m round. It fails when:
 * <ul>
 * <li>the lap isn't the circuit, within 1% of its length, with the 9 m way it leaves
 * out joining it up, and the import doesn't say which way that is;</li>
 * <li>of two ways end to end (9 m) and one round about (120 m), the round about one is
 * taken;</li>
 * <li>a way named like Leave out joins it up, or anything does when the layout's
 * ways make a lap on their own (a way between two spurs off it isn't taken).</li>
 * </ul>
 * Usage: LayoutGapCheck (no arguments)
 */
public class LayoutGapCheck
{
	/** each straight's length, m */
	static final double	STRAIGHT	= 900;
	/** the half circles' radius, m */
	static final double	RADIUS		= 150;
	/** points along each half circle */
	static final int	BEND_POINTS	= 9;
	/** the piece the relation leaves out, along the bottom straight from its start, m */
	static final double	GAP			= 9;
	/** Leave out, as the import's settings have it */
	static final String	LEAVE_OUT	= "\\bpits? ?(lane|road|exit|entry|in|out)\\b|\\bkart";

	private static int	failures;

	private LayoutGapCheck()
	{
	}

	/**
	 * Builds the ways and the layouts, then each lap, and checks them.
	 *
	 * @param args none
	 * @throws Exception when the ways can't be read back
	 */
	public static void main(String[] args) throws Exception
	{
		// the lap as one way, anticlockwise from GAP along the bottom straight round to its start
		List<double[]> lap = new ArrayList<double[]>();
		double[] start = { 0, 0 }, gapEnd = { GAP, 0 };
		lap.add(gapEnd);
		lap.add(new double[] { 300, 0 });
		lap.add(new double[] { 600, 0 });
		for (int i = 0; i < BEND_POINTS; i++)
		{
			double a = -Math.PI / 2 + Math.PI * i / (BEND_POINTS - 1);
			lap.add(new double[] { STRAIGHT + RADIUS * Math.cos(a), RADIUS + RADIUS * Math.sin(a) });
		}
		for (int i = 0; i < BEND_POINTS; i++)
		{
			double a = Math.PI / 2 + Math.PI * i / (BEND_POINTS - 1);
			lap.add(new double[] { RADIUS * Math.cos(a), RADIUS + RADIUS * Math.sin(a) });
		}
		lap.set(lap.size() - 1, start);
		List<double[]> gap = line(start, gapEnd);
		double circuit = LoopCheck.length(lap) + LoopCheck.length(gap);
		// a pit lane in the relation (left out of the lap by its name), between two of the lap's points
		List<double[]> pit = line(lap.get(1), new double[] { 450, 20 }, lap.get(2));
		System.out.printf(Locale.US, "circuit %.0f m: its lap way %.0f m, the piece left out %.0f m%n", circuit, LoopCheck.length(lap), GAP);

		// Palmer's: the relation has the lap way and the pit lane, not the 9 m way
		String a = json(new String[] { LoopCheck.way(1, "Whiskey Hill Raceway", lap), LoopCheck.way(2, null, gap), LoopCheck.way(3, "Pit Lane", pit) },
			relation(10, 1, 3));
		RacewayImport imp = lap(a);
		double length = imp.loop == null ? 0 : imp.loop.length();
		check(Math.abs(length - circuit) < 0.01 * circuit && ids(imp.layoutJoined).equals("2") && imp.layoutJoinedReport() != null
			&& imp.layoutJoinedReport().contains("way 2,"), "a relation that leaves a 9 m piece of its lap out (Palmer's): the way it leaves out joins it up, and the import says so",
			String.format(Locale.US, "lap %.0f m; joined by %s: %s", length, ids(imp.layoutJoined), imp.layoutJoinedReport()));

		// two ways end to end, and one round about
		double[] half = { GAP / 2, 0 };
		String b = json(new String[] { LoopCheck.way(1, null, lap), LoopCheck.way(4, null, line(start, half)), LoopCheck.way(5, null, line(half, gapEnd)),
			LoopCheck.way(6, null, line(start, new double[] { GAP / 2, -60 }, gapEnd)) }, relation(11, 1));
		imp = lap(b);
		length = imp.loop == null ? 0 : imp.loop.length();
		check(Math.abs(length - circuit) < 0.01 * circuit && ids(imp.layoutJoined).equals("4 5"), "of two ways end to end (9 m) and one round about (120 m), the two",
			String.format(Locale.US, "lap %.0f m; joined by %s", length, ids(imp.layoutJoined)));

		// the way that would join it up named like Leave out: not taken
		String c = json(new String[] { LoopCheck.way(1, null, lap), LoopCheck.way(7, "Kart link", gap) }, relation(12, 1));
		imp = lap(c);
		check(imp.loop == null && imp.layoutJoined.isEmpty(), "a way named like Leave out (Kart link) doesn't join it up: no lap, as before",
			imp.loop == null ? "no lap" : String.format(Locale.US, "lap %.0f m, joined by %s", imp.loop.length(), ids(imp.layoutJoined)));

		// a layout that makes a lap on its own, two spurs off it, a raceway between their ends: nothing added
		double[] s1 = { 300, -40 }, s2 = { 600, -40 };
		String d = json(new String[] { LoopCheck.way(1, null, lap), LoopCheck.way(2, null, gap), LoopCheck.way(8, null, line(lap.get(1), s1)),
			LoopCheck.way(9, null, line(lap.get(2), s2)), LoopCheck.way(13, null, line(s1, s2)) }, relation(14, 1, 2, 8, 9));
		imp = lap(d);
		length = imp.loop == null ? 0 : imp.loop.length();
		check(Math.abs(length - circuit) < 0.01 * circuit && imp.layoutJoined.isEmpty() && imp.layoutJoinedReport() == null,
			"a layout whose ways make a lap on their own: nothing joins it (not the way between two spurs off it)",
			String.format(Locale.US, "lap %.0f m; joined by %s", length, imp.layoutJoined.isEmpty() ? "nothing" : ids(imp.layoutJoined)));

		System.out.println(failures == 0 ? "ok" : failures + " failed");
		System.exit(failures == 0 ? 0 : 1);
	}

	/** @return the lap of the download's first layout, as the import builds it */
	static RacewayImport lap(String json) throws Exception
	{
		RacewayImport imp = new RacewayImport(false);
		imp.setRaceways(json, 0);
		Raceways.Layout layout = imp.layouts.get(0);
		imp.chooseMainCircuit(layout, LEAVE_OUT);
		imp.buildLoop(layout, 12, 0, 20, 0, false);
		return imp;
	}

	/** @return a line through points, m */
	static List<double[]> line(double[]... points)
	{
		List<double[]> l = new ArrayList<double[]>();
		for (double[] p : points)
			l.add(p);
		return l;
	}

	/** @return a circuit relation (type=circuit) of ways */
	static String relation(long id, long... ways)
	{
		StringBuilder s = new StringBuilder("{\"type\":\"relation\",\"id\":" + id + ",\"tags\":{\"type\":\"circuit\",\"name\":\"Layout " + id + "\"},\"members\":[");
		for (int i = 0; i < ways.length; i++)
			s.append(i > 0 ? "," : "").append("{\"type\":\"way\",\"ref\":").append(ways[i]).append(",\"role\":\"\"}");
		return s.append("]}").toString();
	}

	/** @return Overpass's answer: the ways, then the relation */
	static String json(String[] ways, String relation)
	{
		return "{\"elements\":[" + String.join(",", ways) + "," + relation + "]}";
	}

	/** @return the ways' ids, smallest first, a space between */
	static String ids(List<Raceways.Way> ways)
	{
		List<Long> sorted = new ArrayList<Long>();
		for (Raceways.Way w : ways)
			sorted.add(w.id);
		java.util.Collections.sort(sorted);
		StringBuilder s = new StringBuilder();
		for (long id : sorted)
			s.append(s.length() == 0 ? "" : " ").append(id);
		return s.toString();
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failures++;
	}
}
