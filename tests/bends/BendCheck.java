package utils.circuit;

import java.io.File;
import java.util.Locale;

/**
 * Checks how the features import's zipper (CSR, experimental) zips bends of several
 * curves of different radius, most with no seam between their legs, on tracks made up as
 * MouthCheck's are: the sides neither overlap nor leave holes between them.
 *
 * Usage: BendCheck oval.xml (the checker's oval, for its header and surfaces). Exit
 * codes: 0 all ok, 1 a check failed, 2 it couldn't run.
 */
public class BendCheck
{
	private static int	failed;

	public static void main(String[] args) throws Exception
	{
		File oval = new File(args[0]);
		// (each curve's radius, m, and turn, degrees; then each leg's wall: where it starts, m from the curves, and how far inside the center line)
		bend("one curve", oval, new double[][] { { 25, 80 } }, new double[] { 15, 30 }, new double[] { 15, 30 });
		bend("a tight curve, then a wide one", oval, new double[][] { { 10, 40 }, { 45, 20 } }, new double[] { 5, 25 }, new double[] { 30, 40 });
		bend("a wide one, then a tight one", oval, new double[][] { { 35, 35 }, { 25, 40 } }, new double[] { 10, 25 }, new double[] { 5, 30 });
		bend("a tight one between two wide ones", oval, new double[][] { { 45, 40 }, { 10, 30 }, { 35, 30 } }, new double[] { 5, 10 }, new double[] { 25, 35 });
		bend("another", oval, new double[][] { { 35, 35 }, { 15, 20 }, { 40, 30 } }, new double[] { 30, 40 }, new double[] { 15, 20 });
		bend("a wide one between two tighter ones", oval, new double[][] { { 25, 35 }, { 40, 30 }, { 20, 50 } }, new double[] { 5, 40 }, new double[] { 10, 10 });
		bend("opening out", oval, new double[][] { { 10, 45 }, { 20, 20 }, { 15, 25 } }, new double[] { 15, 30 }, new double[] { 15, 30 });
		bend("four curves", oval, new double[][] { { 30, 45 }, { 35, 40 }, { 30, 20 }, { 40, 15 } }, new double[] { 50, 30 }, new double[] { 5, 40 });

		// segments of uneven lengths, some longer than a step: a step inside one has no width of its own
		MouthCheck.uneven = 7;
		bend("two curves, uneven segments", oval, new double[][] { { 20, 90 }, { 28, 60 } }, new double[] { 50, 14 }, new double[] { 65, 20 });
		bend("a hairpin with them", oval, new double[][] { { 20, 90 }, { 20, 70 } }, new double[] { 75, 20 }, new double[] { 50, 17 });
		MouthCheck.uneven = 16;
		bend("a wide one with longer ones", oval, new double[][] { { 36, 90 }, { 36, 90 } }, new double[] { 50, 17 }, new double[] { 45, 20 });
		MouthCheck.uneven = 0;

		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** Zips a bend and checks its inside sides, as the import checks them */
	private static void bend(String what, File oval, double[][] arcs, double[] first, double[] second) throws Exception
	{
		double[] r = MouthCheck.zip(oval, arcs, first, second);
		boolean ok = r[3] == 1 && r[2] >= 1 && r[5] == 0;
		System.out.println((ok ? "ok      " : "FAILED  ") + what + ": "
			+ (r[3] != 1 ? "doesn't settle" : r[2] < 1 ? "not zipped" : String.format(Locale.US, "%.2f m2 overlapping or left as holes", r[5])));
		if (!ok)
			failed++;
	}
}
