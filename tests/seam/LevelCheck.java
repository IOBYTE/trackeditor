package utils.circuit;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import utils.GameType;
import utils.check.LoadedTrack;
import utils.check.TrackLoader;

/**
 * Checks that the sides' corners a hairpin's zipper shares between its two legs end
 * up at one height (BarrierSides.levelSharedCorners, as Import features runs it), so
 * the game builds no vertical step there, even where the legs are metres apart in
 * height (Algarve's hairpins climb up to 9 m between them), and that segments'
 * corners at their ends within NEAR of each other at a zipper's nose (its lines
 * meeting not quite at one place) do too. (A step's corner between a segment's ends
 * follows from its side heights at the ends, so it can't be levelled on its own.) Given tracks as they are (side heights or none), it counts the steps,
 * levels them, and fails if a step of more than STEP at a shared corner, or of more
 * than NEAR_STEP between near ones, is left.
 *
 * Run it with the editor's classes: LevelCheck path/to/track.xml...
 */
public class LevelCheck
{
	/** the largest step left at a shared corner, m */
	static final double	STEP	= 0.02;
	/** how near corners at a zipper's nose can be without sharing a place, m (BarrierSides.CLOSE), and the largest step left between them */
	static final double	NEAR	= 0.6, NEAR_STEP = 0.1;

	public static void main(String[] args) throws Exception
	{
		int failed = 0;
		for (String arg : args)
		{
			LoadedTrack settings = new LoadedTrack(GameType.CARS_SPORTS_RACING, "", "");
			settings.setVariableBorderWidthPreference(true);
			LoadedTrack track = TrackLoader.load(new File(arg), settings, (title, message, error) -> {});
			List<String> before = steps(track);
			int[] count = new int[1];
			BarrierSides.levelSharedCorners(track, count);
			List<String> after = steps(track);
			boolean ok = after.isEmpty();
			System.out.println((ok ? "ok      " : "FAILED  ") + new File(arg).getName() + ": " + before.size() + " shared or near corners at two heights, " + count[0]
				+ " corners levelled, " + after.size() + " left" + (ok ? "" : ": " + String.join("; ", after.subList(0, Math.min(5, after.size())))));
			if (!ok)
				failed++;
		}
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** @return the steps where two sides not next to each other share an outer corner (more than STEP), or have them within NEAR (more than NEAR_STEP) */
	static List<String> steps(LoadedTrack track)
	{
		GameTrack game = GameTrack.build(track);
		int n = game.segs.size();
		List<double[]> corners = new ArrayList<double[]>();
		// the segment each step is of: one segment's steps are a side climbing, not two meeting
		List<String> names = new ArrayList<String>();
		for (int i = 0; i < n; i++)
			for (int side = 0; side < 2; side++)
			{
				GameTrack.Seg m = game.segs.get(i), o = m;
				while (o.side(side) != null)
					o = o.side(side);
				if (o == m)
					continue;
				// a segment's corners at its ends (its first step's start, its last's end):
				// those its side heights set; the steps' between follow from them
				String name = String.valueOf(m.name);
				boolean first = !name.equals(String.valueOf(game.segs.get((i + n - 1) % n).name)), last = !name.equals(String.valueOf(game.segs.get((i + 1) % n).name));
				float[][] ends = { o.vertex[side == 0 ? GameTrack.TR_SR : GameTrack.TR_SL], o.vertex[side == 0 ? GameTrack.TR_ER : GameTrack.TR_EL] };
				for (int e = 0; e < 2; e++)
				{
					float[] v = ends[e];
					corners.add(new double[] { v[0], v[1], v[2], i, side, (e == 0 ? first : last) ? 1 : 0 });
					names.add(name);
				}
			}
		List<String> steps = new ArrayList<String>();
		for (int a = 0; a < corners.size(); a++)
			for (int b = a + 1; b < corners.size(); b++)
			{
				double[] p = corners.get(a), q = corners.get(b);
				int apart = (int) Math.abs(p[3] - q[3]);
				apart = Math.min(apart, n - apart);
				double d = Math.hypot(p[0] - q[0], p[1] - q[1]);
				// near ones: segment ends only (a step's corner between can't be levelled)
				if (p[4] != q[4] || apart <= 1 || d > NEAR || names.get(a).equals(names.get(b)) || d > 0.01 && (p[5] == 0 || q[5] == 0))
					continue;
				if (Math.abs(p[2] - q[2]) > (d <= 0.01 ? STEP : NEAR_STEP))
					steps.add(String.format(Locale.US, "(%.2f, %.2f) %.3f m%s", p[0], p[1], Math.abs(p[2] - q[2]), d <= 0.01 ? "" : String.format(Locale.US, ", %.2f m apart", d)));
			}
		return steps;
	}
}
