/*
 *   LongRunCheck.java
 *
 *    This file is part of the track editor.
 *
 *    The track editor is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    The track editor is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 */
package utils.circuit;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import utils.NewTrack;
import utils.check.LoadedTrack;
import utils.check.TrackLoader;

/**
 * Checks that the zipper (Zipper.zip, CSR, experimental) gives up on two parts of a
 * track beside each other for more than Zipper.TOO_LONG with no barrier between them,
 * before it cuts anything or looks for a zipper, whose Solver ran out of stack or
 * memory on one that long (Jeddah's import, 4.5 km out and back), and that it still
 * works on a shorter one. A track with no barriers at all isn't zipped anywhere.
 *
 * Usage: LongRunCheck long.xml short.xml (the checker's cases barriers-missing-csr and
 * barriers-missing-short-csr: ovals 726 m and 366 m round). Exit codes: 0 all ok, 1 a
 * check failed, 2 it couldn't run.
 */
public class LongRunCheck
{
	private static int	failed;

	public static void main(String[] args) throws Exception
	{
		Zipper.Result result = zip(new File(args[0]), outside());
		check(result.tooLong.size() == 1 && result.tooLong.get(0)[0] == 1 && result.tooLong.get(0)[2] - result.tooLong.get(0)[1] > Zipper.TOO_LONG,
			"two straights with no barrier between them, too long to be a hairpin, are given up on", describe(result));
		check(result.cuts.isEmpty() && result.joins.isEmpty() && result.regions.isEmpty(), "nothing is cut, joined or zipped for them", describe(result));
		check(result.failed.isEmpty(), "they aren't among the hairpins that failed (which are fitted again)", describe(result));

		// a barrier halfway between them, as one drawn in the 2D view (the front straight runs along y = 0, the back one 40 m to its right)
		List<BarrierSides.Line> between = outside();
		between.add(new BarrierSides.Line(GameSides.INVISIBLE, BarrierSides.INVISIBLE_KIND, Double.NaN, new double[][] { { -15, -20 }, { 315, -20 } }));
		result = zip(new File(args[0]), between);
		check(result.tooLong.isEmpty(), "with a barrier between them they aren't", describe(result));

		result = zip(new File(args[1]), outside());
		check(result.tooLong.isEmpty() && !result.noBarriers && !result.trace.isEmpty(), "a shorter one is still worked on", describe(result));

		// no barriers at all
		result = zip(new File(args[1]), new ArrayList<BarrierSides.Line>());
		check(result.noBarriers && result.cuts.isEmpty() && result.joins.isEmpty() && result.regions.isEmpty() && result.ready == 0,
			"with no barriers beside the track nothing is zipped", describe(result));

		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** @return a wall along the front straight's other side, away from the back one: the track has a barrier, not between its two parts */
	private static List<BarrierSides.Line> outside()
	{
		List<BarrierSides.Line> lines = new ArrayList<BarrierSides.Line>();
		lines.add(new BarrierSides.Line("wall", "wall", Double.NaN, new double[][] { { -5, 12 }, { 305, 12 } }));
		return lines;
	}

	/** @return what the zipper makes of the track with the barriers, the sides matched to them as the import matches them */
	private static Zipper.Result zip(File file, List<BarrierSides.Line> barriers) throws Exception
	{
		LoadedTrack settings = new LoadedTrack(utils.GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		LoadedTrack track = TrackLoader.load(file, settings, (title, message, error) -> {
		});
		if (track.getTrackData() == null)
		{
			System.out.println("can't read " + file);
			System.exit(2);
		}
		NewTrack.shapes(track);
		return Zipper.zip(track, BarrierSides.plan(track, barriers, 80), barriers);
	}

	private static String describe(Zipper.Result result)
	{
		return result.tooLong.size() + " too long, " + result.cuts.size() + " cuts, " + result.joins.size() + " joins, " + result.regions.size() + " zippers, "
			+ result.failed.size() + " failed: " + result.trace;
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (ok || detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
