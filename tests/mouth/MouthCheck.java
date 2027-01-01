package utils.circuit;

import java.awt.BasicStroke;
import java.awt.geom.Area;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import utils.check.LoadedTrack;
import utils.check.TrackLoader;

/**
 * Checks how the features import's zipper (CSR, experimental) ends at a hairpin's mouth,
 * on hairpins made up here with barriers along their legs: the sides neither overlap nor
 * leave ground uncovered there.
 *
 * Usage: MouthCheck oval.xml (the checker's oval, for its header and surfaces). Exit
 * codes: 0 all ok, 1 a check failed, 2 it couldn't run.
 */
public class MouthCheck
{
	/** the legs' length, and a segment's, m */
	private static double		legs	= 90, spacing = 3;
	/** not 0: the segments are of uneven lengths, up to about this, m, some with a steps length of their own, the same each time */
	static int					uneven;
	/** the road's half width with its border, m */
	private static final double	EDGE	= 5.5;
	/** how many times the zippers may split segments, as many as the import */
	private static final int	ROUNDS	= 6;
	/** a crack this wide doesn't open a gap up to the outside, m */
	private static final float	CRACK	= 1;
	/** how much may overlap or be left uncovered, m^2 */
	private static final double	AREA	= 0.5;
	/** a wall this far or further inside the sides is run over, m, and how much of one may be (its end, between two segment ends), m */
	private static final double	INSIDE	= 1, OVER = 3;
	/** how much of the sides' outer edges may have a barrier on the seam, or none out in the open, m (a side partly both) */
	private static final double	EDGE_OPEN	= 2;
	private static int			failed;

	public static void main(String[] args) throws Exception
	{
		File oval = new File(args[0]);
		// (each leg's wall: where it starts, m from the curve, and how far inside the center line)
		mouth("a wall along each leg", oval, 155, 16, new double[] { 40, 14 }, new double[] { 40, 14 });
		mouth("walls that start further out on the first leg", oval, 130, 20, new double[] { 55, 12 }, new double[] { 30, 8 });
		mouth("and on the second", oval, 135, 14, new double[] { 30, 16 }, new double[] { 65, 16 });
		mouth("hardly any wall on the first leg", oval, 135, 14, new double[] { 85, 8 }, new double[] { 30, 8 });
		mouth("the second leg's wall starting just past the seam's corner, the first leg's sides out to it", oval, 135, 14, new double[] { 50, 14 }, new double[] { 25, 18 });
		mouth("another, closer", oval, 140, 14, new double[] { 35, 8 }, new double[] { 30, 16 });
		mouth("the first leg's wall starting so", oval, 130, 20, new double[] { 20, 18 }, new double[] { 65, 16 });
		mouth("a wall starting halfway between the legs", oval, 165, 14, new double[] { 85, 12 }, new double[] { 30, 18 });
		mouth("the first leg's starting there", oval, 145, 16, new double[] { 15, 18 }, new double[] { 35, 8 });

		// one wall ending and the next starting further out, on about one line across the track, the second leg's wall behind
		step("between two walls of a leg, one further out", oval, 1);
		step("the same on the second leg", oval, 2);

		// the sides' outer edges out in the open: a barrier there, on the seam none
		open("a wall along each leg, the mouth between them", oval, 145, 16, new double[] { 15, 14 }, new double[] { 15, 14 });
		open("no wall near the curve on the first leg", oval, 130, 20, new double[] { 55, 12 }, new double[] { 30, 8 });
		open("nor on the second", oval, 130, 20, new double[] { 30, 8 }, new double[] { 55, 12 });

		// two legs far apart, their walls far out: no zipper found with the sides as planned, they're clipped
		filled("legs far apart, a tighter curve first", oval, 120, 5, new double[][] { { 39, 30 }, { 57, 140 } }, new double[] { 95, 8 }, new double[] { 105, 14 });
		filled("two wide curves", oval, 180, 5, new double[][] { { 57, 70 }, { 51, 80 } }, new double[] { 180, 20 }, new double[] { 165, 17 });

		// which segment ends a seam's corners are at
		ends("a corner at an end that can move", 100.03, 100, true, true);
		ends("one 6 cm from an end that can't", 544.32, 544.38, false, true);
		ends("6 cm from one that can: a cut", 544.32, 544.38, true, false);
		ends("half a meter from one that can't: a cut", 544.32, 544.82, false, false);
		Zipper.ZLine own = end(544.38);
		Zipper.ZLine[] both = Zipper.endsAt(new double[] { 544.32, 544.37 }, java.util.Arrays.asList(own), new java.util.HashSet<Long>());
		check(both[0] == null && both[1] == own, "an end that can't move goes to the corner at it, not to one beside it", both[0] == null ? "the other cut" : "taken");

		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * Zips a hairpin with two walls along one leg (1 the first, 2 the second), the one
	 * nearer the curve ending 3 m inside the border and the next starting 12.5 m inside it,
	 * 9.5 m apart: each on to the line between them, no side out past both to the other
	 * leg's wall.
	 */
	private static void step(String what, File oval, int leg) throws Exception
	{
		double[][] arcs = { { 10, 135 } };
		boolean second = leg == 2;
		BarrierSides.Line near = wall(arcs, 10, 29.75, EDGE + 3, second), next = wall(arcs, 30.25, legs + 5, EDGE + 12.5, second);
		double[] r = zip(oval, arcs, near, next, wall(arcs, new double[] { 35, EDGE + 7 }, !second));
		check(r[3] == 1 && r[2] >= 1 && r[5] == 0 && r[5 + leg] > 11.5 && r[5 + leg] < 12.5, what, String.format(Locale.US, "%s, the widest side there %.2f m, %.2f m2 overlapping or left as holes",
			r[3] == 1 ? count((int) r[2]) : "doesn't settle", r[5 + leg], r[5]));
	}

	/** Zips a large hairpin and checks it's zipped, its inside filled from leg to leg */
	private static void filled(String what, File oval, double leg, double step, double[][] arcs, double[] first, double[] second) throws Exception
	{
		double wasLeg = legs, wasStep = spacing;
		legs = leg;
		spacing = step;
		double[] r = zip(oval, arcs, first, second);
		legs = wasLeg;
		spacing = wasStep;
		check(r[3] == 1 && r[2] >= 1 && r[5] < AREA && r[1] < AREA, what,
			String.format(Locale.US, "%s, %.2f m2 overlapping or left as holes, %.2f m2 left uncovered", r[3] == 1 ? count((int) r[2]) : "doesn't settle", r[5], r[1]));
	}

	/** Checks whether a seam's corner is at a segment end near it */
	private static void ends(String what, double corner, double along, boolean free, boolean at)
	{
		java.util.Set<Long> moves = new java.util.HashSet<Long>();
		if (free)
			moves.add(Math.round(along * 1000));
		boolean is = Zipper.endsAt(new double[] { corner }, java.util.Arrays.asList(end(along)), moves)[0] != null;
		check(is == at, what, is ? "at it" : "cut");
	}

	private static Zipper.ZLine end(double along)
	{
		Zipper.ZLine line = new Zipper.ZLine();
		line.along = along;
		line.end = true;
		return line;
	}

	/** Zips a hairpin and checks which of its inside sides have a barrier: those with no other side beyond, not the seam's */
	private static void open(String what, File oval, double turn, double radius, double[] first, double[] second) throws Exception
	{
		double[] r = zip(oval, new double[][] { { radius, turn } }, first, second);
		check(r[3] == 1 && r[2] >= 1 && r[8] <= EDGE_OPEN && r[9] <= EDGE_OPEN && r[10] > 10, what, String.format(Locale.US,
			"%s, %.1f m of sides open with no barrier, %.1f m of %.1f on the seam with one", r[3] == 1 ? count((int) r[2]) : "doesn't settle", r[8], r[9], r[10]));
	}

	/** Zips a hairpin and checks its inside sides */
	private static void mouth(String what, File oval, double turn, double radius, double[] first, double[] second) throws Exception
	{
		double[] r = zip(oval, new double[][] { { radius, turn } }, first, second);
		check(r[3] == 1 && r[2] >= 1 && r[0] < AREA && r[1] < AREA && r[4] <= OVER, what,
			String.format(Locale.US, "%s, %.2f m2 overlapping, %.2f m2 left uncovered, %.1f m of wall run over", r[3] == 1 ? count((int) r[2]) : "doesn't settle", r[0], r[1], r[4]));
	}

	private static String count(int zippers)
	{
		return zippers + (zippers == 1 ? " zipper" : " zippers");
	}

	/**
	 * Zips a hairpin as the import does.
	 *
	 * @param arcs its curves, one after another: each one's center line's radius, m, and how
	 *        far it turns, degrees, to the right
	 * @param first where the wall along the inside of the first leg starts, m from the
	 *        curve, and how far it is from the center line
	 * @param second and the second leg's
	 * @return how much of the sides overlaps, how much ground they leave uncovered, m^2, how many
	 *         zippers there are, whether they settled (1), how much wall the sides
	 *         run over, m, and how much the import's own check finds overlapping or left as holes, m^2
	 */
	static double[] zip(File oval, double[][] arcs, double[] first, double[] second) throws Exception
	{
		return zip(oval, arcs, wall(arcs, first, false), wall(arcs, second, true));
	}

	/** As zip with each leg's wall, with these walls; then how wide the widest of each leg's inside sides 25 to 35 m out is,
	 * and how much of the outer edges is open with no barrier, on the seam with one, and on the seam, m, too */
	private static double[] zip(File oval, double[][] arcs, BarrierSides.Line... walls) throws Exception
	{
		LoadedTrack settings = new LoadedTrack(utils.GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		File file = File.createTempFile("mouth", ".xml");
		LoadedTrack track;
		try
		{
			Files.write(file.toPath(), xml(oval, arcs).getBytes(StandardCharsets.UTF_8));
			track = TrackLoader.load(file, settings, (title, message, error) -> {
			});
		}
		finally
		{
			file.delete();
		}
		if (track.getTrackData() == null)
			throw new IllegalStateException("the made up track can't be read");
		SeamCheck.lines.clear();
		SeamCheck.lines.addAll(java.util.Arrays.asList(walls));
		SeamCheck.refresh(track);
		BarrierSides.Plan plan = SeamCheck.plan(track);
		Zipper.Result result = null;
		boolean settled = false;
		for (int round = 0; round < ROUNDS && !settled; round++)
		{
			List<BarrierSides.Line> barriers = new ArrayList<BarrierSides.Line>(SeamCheck.lines);
			for (double[][] p : plan.invisibleBridges)
				if (p.length >= 2)
					barriers.add(new BarrierSides.Line(BarrierSides.gapStyle(track), BarrierSides.INVISIBLE_KIND, Double.NaN, 0, p));
			result = Zipper.zip(track, plan, barriers, result, round == ROUNDS - 1);
			settled = result.cuts.isEmpty() && result.joins.isEmpty();
			if (settled || round == ROUNDS - 1)
				break;
			SeamCheck.splitAndJoin(track, plan, result);
			SeamCheck.refresh(track);
			plan = SeamCheck.plan(track);
		}
		Zipper.apply(track, plan, result);
		BarrierSides.apply(track, plan);
		SeamCheck.refresh(track);
		RoadSurface.capSidesAtCentres(track, new int[1]);
		SeamCheck.refresh(track);

		Zipper.findFlaws(track, result);
		double flaws = 0;
		for (double[] f : result.flawed)
			flaws += f[3] + f[4];

		// the inside sides, and what's between them once cracks are closed
		double[] along = SeamCheck.alongs(track);
		List<double[][]> sides = new ArrayList<double[][]>(), covered = new ArrayList<double[][]>();
		SeamCheck.quads(track, along, 1, 0, along[along.length - 1], sides, new ArrayList<Double>(), covered, new ArrayList<String>());
		Area all = new Area();
		for (double[][] q : covered)
		{
			all.add(new Area(SeamCheck.path(q)));
			all.add(new Area(new BasicStroke(CRACK, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(SeamCheck.path(q))));
		}
		double biggest = 0, gaps = 0;
		for (List<double[]> ring : SeamCheck.rings(all))
			if (Math.abs(SeamCheck.signed(ring)) > Math.abs(biggest))
				biggest = SeamCheck.signed(ring);
		for (List<double[]> ring : SeamCheck.rings(all))
			if (SeamCheck.signed(ring) * biggest < 0)
				gaps += Math.abs(SeamCheck.signed(ring));
		// the walls inside one leg's sides (both legs' may end at one, on either side of it)
		double over = 0;
		for (int leg = 0; leg < 2; leg++)
		{
			Area inside = new Area();
			for (double[][] q : sides.subList(leg == 0 ? 0 : sides.size() / 2, leg == 0 ? sides.size() / 2 : sides.size()))
			{
				inside.add(new Area(SeamCheck.path(q)));
				// (the hairlines between them)
				inside.add(new Area(new BasicStroke(0.05f).createStrokedShape(SeamCheck.path(q))));
			}
			for (BarrierSides.Line wall : SeamCheck.lines)
			{
				double[] p = wall.points[0], q = wall.points[1];
				double length = Math.hypot(q[0] - p[0], q[1] - p[1]);
				for (double d = 0.25; d < length; d += 0.5)
					if (deep(inside, p[0] + (q[0] - p[0]) * d / length, p[1] + (q[1] - p[1]) * d / length))
						over += 0.5;
			}
		}
		double[] edges = edges(track, along);
		return new double[] { Zipper.flaws(sides, new ArrayList<double[][]>())[0], gaps, result.ready, settled ? 1 : 0, over, flaws, widest(along, track, legs - 35, legs - 25),
			widest(along, track, along[along.length - 1] - legs + 25, along[along.length - 1] - legs + 35), edges[0], edges[1], edges[2] };
	}

	/** @return whether a point and everything INSIDE of it is in the area */
	private static boolean deep(Area area, double x, double y)
	{
		boolean in = area.contains(x, y);
		for (int k = 0; k < 8 && in; k++)
			in = area.contains(x + INSIDE * Math.cos(k * Math.PI / 4), y + INSIDE * Math.sin(k * Math.PI / 4));
		return in;
	}

	/** @return how much of the inside sides' outer edges has no barrier and no other side beyond, has one with another side beyond, and has another side beyond, m */
	private static double[] edges(LoadedTrack track, double[] along)
	{
		double[] lengths = new double[3];
		List<double[][]> sides = new ArrayList<double[][]>();
		List<String> styles = new ArrayList<String>();
		for (int s = 0; s + 1 < along.length; s++)
		{
			Segment segment = track.getTrackData().getSegments().get(s);
			Point3D[] p = segment.getPoints();
			for (int k = 0; k + 28 <= p.length; k += 28)
			{
				// inner start, inner end, outer end, outer start
				sides.add(new double[][] { SeamCheck.xy(p[k + 23]), SeamCheck.xy(p[k + 22]), SeamCheck.xy(p[k + 21]), SeamCheck.xy(p[k + 20]) });
				styles.add(GameSides.of(segment, true, track).barrierStyle);
			}
		}
		String none = BarrierSides.noBarrierStyle(track);
		for (int k = 0; k < sides.size(); k++)
		{
			double[] a = sides.get(k)[3], b = sides.get(k)[2], in = sides.get(k)[0];
			double length = Math.hypot(b[0] - a[0], b[1] - a[1]);
			if (length < 0.5)
				continue;
			double x = -(b[1] - a[1]) / length * 0.1, y = (b[0] - a[0]) / length * 0.1;
			if ((a[0] - in[0]) * x + (a[1] - in[1]) * y < 0)
			{
				x = -x;
				y = -y;
			}
			int beyond = 0;
			for (int i = 0; i < 10; i++)
			{
				double f = (i + 0.5) / 10;
				boolean other = false;
				for (int m = 0; m < sides.size() && !other; m++)
					other = m != k && SeamCheck.path(sides.get(m)).contains(a[0] + (b[0] - a[0]) * f + x, a[1] + (b[1] - a[1]) * f + y);
				if (other)
					beyond++;
			}
			boolean barrier = !none.equals(styles.get(k));
			if (beyond <= 5 && !barrier)
				lengths[0] += length * (10 - beyond) / 10;
			// (at a wall both legs' sides end at, each has it)
			if (beyond > 5 && !"wall".equals(styles.get(k)))
				lengths[2] += length;
			if (beyond > 5 && barrier && !"wall".equals(styles.get(k)))
				lengths[1] += length;
		}
		return lengths;
	}

	/** @return how wide the widest side inside the turn is between two places along the track, m */
	private static double widest(double[] along, LoadedTrack track, double from, double to)
	{
		double most = 0;
		for (int k = 0; k + 1 < along.length; k++)
			if (along[k] >= from && along[k + 1] <= to)
			{
				GameSides.State side = GameSides.of(track.getTrackData().getSegments().get(k), true, track);
				most = Math.max(most, Math.max(side.sideStartWidth, side.sideEndWidth));
			}
		return most;
	}

	/** @return a wall along the inside of a leg, this far inside its center line, between two places out from the curve */
	private static BarrierSides.Line wall(double[][] arcs, double from, double to, double in, boolean second)
	{
		return new BarrierSides.Line("wall", "wall", Double.NaN, new double[][] { point(arcs, from, in, second), point(arcs, to, in, second) });
	}

	/** @return a wall along the inside of a leg, from where it starts out to the leg's end */
	private static BarrierSides.Line wall(double[][] arcs, double[] at, boolean second)
	{
		return new BarrierSides.Line("wall", "wall", Double.NaN, new double[][] { point(arcs, at[0], at[1], second), point(arcs, legs + 5, at[1], second) });
	}

	/** @return the point this far out along a leg from the curve and this far inside its center line; the first leg runs along the x axis to the curve */
	private static double[] point(double[][] arcs, double out, double in, boolean second)
	{
		if (!second)
			return new double[] { legs - out, -in };
		double h = 0, x = legs, y = 0;
		for (double[] arc : arcs)
		{
			double to = h - Math.toRadians(arc[1]);
			x += arc[0] * (Math.sin(h) - Math.sin(to));
			y += arc[0] * (Math.cos(to) - Math.cos(h));
			h = to;
		}
		return new double[] { x + out * Math.cos(h) + in * Math.sin(h), y + out * Math.sin(h) - in * Math.cos(h) };
	}

	/** @return the track: the oval's file with the hairpin's segments for its own */
	private static String xml(File oval, double[][] arcs) throws Exception
	{
		String text = new String(Files.readAllBytes(oval.toPath()), StandardCharsets.UTF_8);
		String segments = "<section name=\"Track Segments\">";
		int from = text.indexOf(segments) + segments.length(), to = text.indexOf("<section name=\"Cameras\"");
		StringBuilder b = new StringBuilder(text.substring(0, from));
		java.util.Random random = new java.util.Random(uneven);
		for (double at : ends(legs, random))
			b.append(segment("first " + b.length(), straight(at) + steps(random)));
		for (double[] arc : arcs)
			for (double at : ends(Math.toRadians(arc[1]) * arc[0], random))
				b.append(segment("curve " + b.length(), String.format(Locale.US,
					"<attstr name=\"type\" val=\"rgt\"/><attnum name=\"arc\" unit=\"deg\" val=\"%.9f\"/><attnum name=\"radius\" unit=\"m\" val=\"%s\"/>", Math.toDegrees(at / arc[0]), arc[0]) + steps(random)));
		for (double at : ends(legs, random))
			b.append(segment("second " + b.length(), straight(at) + steps(random)));
		return b.append("</section></section>\n").append(text.substring(to)).toString();
	}

	/** @return the lengths of the segments a stretch this long is made of, m: each about spacing, or uneven */
	private static double[] ends(double stretch, java.util.Random random)
	{
		if (uneven == 0)
		{
			double[] even = new double[(int) Math.max(1, Math.round(stretch / spacing))];
			java.util.Arrays.fill(even, stretch / even.length);
			return even;
		}
		List<Double> lengths = new ArrayList<Double>();
		for (double left = stretch; left > 1e-6;)
		{
			double next = 1 + random.nextDouble() * uneven;
			next = left - next < 1 ? left : next;
			lengths.add(next);
			left -= next;
		}
		double[] all = new double[lengths.size()];
		for (int k = 0; k < all.length; k++)
			all[k] = lengths.get(k);
		return all;
	}

	/** @return a steps length of its own for a segment, one in three when they're uneven */
	private static String steps(java.util.Random random)
	{
		return uneven == 0 || random.nextInt(3) != 0 ? "" : "<attnum name=\"profil steps length\" unit=\"m\" val=\"" + (3 + random.nextInt(3)) + "\"/>";
	}

	private static String straight(double length)
	{
		return "<attstr name=\"type\" val=\"str\"/><attnum name=\"lg\" unit=\"m\" val=\"" + length + "\"/>";
	}

	private static String segment(String name, String shape)
	{
		StringBuilder b = new StringBuilder("<section name=\"" + name + "\">" + shape + "<attstr name=\"surface\" val=\"road\"/>");
		for (String hand : new String[] { "Left", "Right" })
			b.append("<section name=\"" + hand + " Side\"><attnum name=\"start width\" unit=\"m\" val=\"4\"/><attnum name=\"end width\" unit=\"m\" val=\"4\"/><attstr name=\"surface\" val=\"grass\"/></section>"
				+ "<section name=\"" + hand + " Border\"><attnum name=\"width\" unit=\"m\" val=\"0.5\"/><attnum name=\"height\" unit=\"m\" val=\"0.05\"/><attstr name=\"surface\" val=\"curb\"/><attstr name=\"style\" val=\"curb\"/></section>"
				+ "<section name=\"" + hand + " Barrier\"><attnum name=\"width\" unit=\"m\" val=\"0.25\"/><attnum name=\"height\" unit=\"m\" val=\"1\"/><attstr name=\"surface\" val=\"wall\"/><attstr name=\"style\" val=\"wall\"/></section>");
		return b.append("</section>\n").toString();
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + ": " + detail);
		if (!ok)
			failed++;
	}
}
