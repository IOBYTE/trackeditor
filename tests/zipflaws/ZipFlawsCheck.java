package utils.circuit;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import utils.NewTrack;
import utils.check.LoadedTrack;
import utils.check.TrackLoader;

/**
 * Checks that the features import's zipper finds what's wrong with the hairpins it
 * finished (Zipper.Result.flawed): sides that overlap, or leave a hole between them.
 */
public class ZipFlawsCheck
{
	private static int	failed;

	public static void main(String[] args) throws Exception
	{
		List<double[][]> none = new ArrayList<double[][]>();
		// two legs 20 m apart, 40 m long in 5 m steps, joined by one side at the tip
		flaws("two legs meeting halfway", legs(10, 10, 0), none, 0, 0);
		flaws("one leg's sides half a meter into the other's", legs(10.5, 10, 0), none, 40 * 0.5, 0);
		flaws("half a meter short of it, open at the mouth", legs(9.5, 10, 0), none, 0, 0);
		flaws("half a meter short of it but for the mouth's: a hole", legs(9.5, 10, 0.5), none, 0, 35 * 0.5);
		flaws("a hairline short of it", legs(9.99, 10, 0.01), none, 0, 0);
		flaws("the same hole, closed by the road", legs(9.5, 10, 0), Arrays.asList(new double[][][] { { { -1, 0 }, { 0, 0 }, { 0, 20 }, { -1, 20 } } }), 0, 40 * 0.5);

		// and on a track: its two straights' sides, as built
		File file = new File(args[0]);
		applied(file, 0.4, false);
		applied(file, 0.6, true);

		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** @return two legs' sides, each step's this wide; the first step's (at the mouth) of the lower leg wider by mouth */
	private static List<double[][]> legs(double lower, double upper, double mouth)
	{
		List<double[][]> quads = new ArrayList<double[][]>();
		for (int k = 0; k < 8; k++)
		{
			double w = lower + (k == 0 ? mouth : 0);
			quads.add(new double[][] { { k * 5, 0 }, { k * 5 + 5, 0 }, { k * 5 + 5, w }, { k * 5, w } });
		}
		quads.add(new double[][] { { 41, 0 }, { 41, 20 }, { 40, 20 }, { 40, 0 } });
		for (int k = 7; k >= 0; k--)
			quads.add(new double[][] { { k * 5 + 5, 20 }, { k * 5, 20 }, { k * 5, 20 - upper }, { k * 5 + 5, 20 - upper } });
		return quads;
	}

	private static void flaws(String what, List<double[][]> quads, List<double[][]> beside, double overlap, double holes)
	{
		double[] f = Zipper.flaws(quads, beside);
		check(Math.abs(f[0] - overlap) < 0.1 && Math.abs(f[1] - holes) < 1.2 && f[1] == 0 == (holes == 0), what,
			String.format(Locale.US, "%.2f m2 overlapping (%.2f), %.2f m2 of holes (%.2f)", f[0], overlap, f[1], holes));
	}

	/**
	 * The oval's inside sides made this much of the way across the infield wide, the two
	 * straights and the curve between them taken for a finished zipper: flawed when they reach past the middle.
	 */
	private static void applied(File file, double across, boolean flawed) throws Exception
	{
		LoadedTrack settings = new LoadedTrack(utils.GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		LoadedTrack track = TrackLoader.load(file, settings, (title, message, error) -> {
		});
		NewTrack.shapes(track);
		utils.SegmentVector segments = track.getTrackData().getSegments();
		// which hand is inside, and how far apart the straights' inside edges are
		int hand = -1;
		double radius = Double.POSITIVE_INFINITY;
		BarrierSides.Plan plan = BarrierSides.plan(track, new ArrayList<BarrierSides.Line>(), 80);
		for (Segment segment : segments)
			if (segment instanceof Curve)
			{
				hand = "rgt".equals(segment.getType()) ? 1 : 0;
				radius = Math.min(radius, ((Curve) segment).getRadiusStart());
			}
		double lap = plan.alongStart[segments.size()];
		double width = across * 2 * (radius - 5.5);
		plan.changes.clear();
		for (Segment segment : segments)
		{
			BarrierSides.Change c = new BarrierSides.Change(segment, hand == 1);
			// (a curve's no further than its middle: it would fold over)
			c.startWidth = c.endWidth = segment instanceof Curve ? 1 : width;
			plan.changes.add(c);
		}
		Zipper.Result result = new Zipper.Result();
		result.finished.add(new double[] { hand, 2, plan.alongStart[3] - 2 });
		BarrierSides.apply(track, plan);
		NewTrack.shapes(track);
		Zipper.findFlaws(track, result);
		check(result.flawed.size() == (flawed ? 1 : 0), "an oval's straights' sides " + (flawed ? "past" : "short of") + " the middle", result.flawed.isEmpty() ? "no flaws"
			: String.format(Locale.US, "%.1f m2 overlapping, the worst at %.1f m of %.1f", result.flawed.get(0)[3], result.flawed.get(0)[5], lap));
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + ": " + detail);
		if (!ok)
			failed++;
	}
}
