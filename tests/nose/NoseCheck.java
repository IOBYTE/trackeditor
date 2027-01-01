package utils.circuit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Checks that the features import's zipper zips a hairpin's nose (Zipper.Nose), on
 * noses made up of arcs: the sides fill it, with no overlap and no hole.
 */
public class NoseCheck
{
	/** how much of a nose may be left or be covered twice, m2 (its corners' rounding, NOSE_FOLD) */
	private static final double	AREA	= 0.05;
	private static int			failed;

	public static void main(String[] args) throws Exception
	{
		// (the forks between two nearly straight legs; each arc's radius along the sides' inner edge, m, and turn, degrees)
		zipped("one arc", 0, new double[][] { { 12, 200 } });
		zipped("a tight arc between two wide ones", 0, new double[][] { { 40, 50 }, { 8, 100 }, { 40, 50 } });
		zipped("two legs that differ", 0, new double[][] { { 40, 40 }, { 8, 100 }, { 30, 50 } });
		zipped("tightening to the tip and opening out", 0, new double[][] { { 40, 20 }, { 25, 30 }, { 12, 30 }, { 7, 60 }, { 12, 30 }, { 40, 30 } });
		zipped("two tight arcs with a wide one between, where the seam forks and a line is cut", 1, new double[][] { { 600, 7 }, { 6, 70 }, { 40, 50 }, { 7, 58 }, { 600, 7 } });
		zipped("two others", 1, new double[][] { { 600, 7 }, { 11, 70 }, { 25, 60 }, { 10, 48 }, { 600, 7 } });
		// arcs that differ a little: their centers near each other, not at one place
		zipped("a tip of slightly different arcs", 1, new double[][] { { 600, 7 }, { 13.4, 10 }, { 13.6, 25 }, { 15.7, 15 }, { 18.8, 30 }, { 17.4, 35 }, { 600, 7 } });
		zipped("one of more of them", 1, new double[][] { { 600, 7 }, { 10.8, 10 }, { 11.2, 15 }, { 13.1, 10 }, { 12.2, 20 }, { 9.4, 20 }, { 12.3, 10 }, { 13.2, 20 }, { 9, 10 }, { 11.7, 20 }, { 600, 7 } });
		// no lines may be cut in the last round: zipped without, or not at all
		List<Zipper.ZLine> lines = lines(new double[][] { { 600, 7 }, { 6, 70 }, { 40, 50 }, { 7, 58 }, { 600, 7 } });
		double[] x = Zipper.meet(lines.get(0), lines.get(lines.size() - 1));
		Zipper.Nose nose = Zipper.Nose.zip(lines, x[2], x[3], false);
		check(nose == null || nose.cutsAt.isEmpty(), "a fork with no splits allowed asks for none", nose == null ? "not zipped" : "zipped");

		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** Zips a nose, its lines cut where it asks for them, and checks its sides: how many times it should ask */
	private static void zipped(String what, int rounds, double[][] arcs)
	{
		List<Zipper.ZLine> lines = lines(arcs);
		int first = lines.size(), asked = 0;
		Zipper.Nose nose = null;
		for (int round = 0; round <= rounds; round++)
		{
			double[] x = Zipper.meet(lines.get(0), lines.get(lines.size() - 1));
			nose = Zipper.Nose.zip(lines, x[2], x[3], true);
			if (nose == null || nose.cutsAt.isEmpty())
				break;
			asked++;
			for (double along : nose.cutsAt)
			{
				int at = 0;
				while (lines.get(at).along < along)
					at++;
				lines.add(at, line(arcs, along));
			}
		}
		if (nose == null || !nose.cutsAt.isEmpty())
		{
			check(false, what, nose == null ? "no way found" : "still asks for splits");
			return;
		}
		// the sides, against the whole nose: from the lines' inner ends to the corner the outermost two share
		List<double[][]> sides = new ArrayList<double[][]>();
		double sum = 0, all = 0;
		double[] corner = out(lines.get(0), nose.widths[0]);
		for (int k = 0; k + 1 < lines.size(); k++)
		{
			Zipper.ZLine a = lines.get(k), b = lines.get(k + 1);
			double[][] side = { a.base, b.base, out(b, nose.widths[k + 1]), out(a, nose.widths[k]) };
			sides.add(side);
			sum += area(side);
			all += area(new double[][] { corner, a.base, b.base });
		}
		double[] flaws = Zipper.flaws(sides, new ArrayList<double[][]>());
		check(Math.abs(sum - all) < AREA && flaws[0] == 0 && flaws[1] == 0 && asked == rounds, what, String.format(Locale.US,
			"%d lines, %d split; the sides %.3f m2 of the nose's %.3f, %.2f overlapping, %.2f of holes", first, asked == 0 ? 0 : lines.size() - first, sum, all, flaws[0], flaws[1]));
	}

	/** @return the lines across a nose's sides at the ends of its segments, about 2 m apart along the inner edge, at each arc's ends too, from the seam's innermost corner on */
	private static List<Zipper.ZLine> lines(double[][] arcs)
	{
		List<Zipper.ZLine> lines = new ArrayList<Zipper.ZLine>();
		double along = 0;
		lines.add(line(arcs, 0));
		for (double[] arc : arcs)
		{
			double length = arc[0] * Math.toRadians(arc[1]);
			int steps = (int) Math.ceil(length / 2);
			for (int k = 1; k <= steps; k++)
				lines.add(line(arcs, along + length * k / steps));
			along += length;
		}
		// the two furthest apart that meet about as far out on each, as at a seam's corner
		int from = 0, to = 0;
		for (int a = 0; a < lines.size(); a++)
			for (int b = lines.size() - 1; b - a > to - from; b--)
			{
				double[] x = Zipper.meet(lines.get(a), lines.get(b));
				if (x != null && x[2] > 0 && x[3] > 0 && Math.abs(x[2] - x[3]) < 0.01 * x[2])
				{
					from = a;
					to = b;
				}
			}
		return new ArrayList<Zipper.ZLine>(lines.subList(from, to + 1));
	}

	/** @return the line across the sides this far along the inner edge, which turns left */
	private static Zipper.ZLine line(double[][] arcs, double along)
	{
		double x = 0, y = 0, heading = 0, left = along;
		for (int i = 0; i < arcs.length; i++)
		{
			double r = arcs[i][0], turn = Math.min(Math.toRadians(arcs[i][1]), left / r);
			x += r * (Math.sin(heading + turn) - Math.sin(heading));
			y += r * (Math.cos(heading) - Math.cos(heading + turn));
			heading += turn;
			left -= r * turn;
			if (left <= 1e-9)
				break;
		}
		Zipper.ZLine line = new Zipper.ZLine();
		line.along = along;
		line.base = new double[] { x, y };
		line.dir = new double[] { -Math.sin(heading), Math.cos(heading) };
		line.end = true;
		return line;
	}

	private static double[] out(Zipper.ZLine line, double width)
	{
		return new double[] { line.base[0] + width * line.dir[0], line.base[1] + width * line.dir[1] };
	}

	private static double area(double[][] p)
	{
		double a = 0;
		for (int i = 0; i < p.length; i++)
		{
			double[] q = p[(i + 1) % p.length];
			a += p[i][0] * q[1] - q[0] * p[i][1];
		}
		return a / 2;
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + ": " + detail);
		if (!ok)
			failed++;
	}
}
