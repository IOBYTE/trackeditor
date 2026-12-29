/*
 *   ZippedFitCheck.java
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
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import utils.NewTrack;
import utils.check.CheckMessage;
import utils.check.LoadedTrack;
import utils.check.TrackChecker;
import utils.check.TrackLoader;
import utils.geo.FeaturesImport;
import utils.undo.UndoGroup;
import utils.undo.UndoInterface;

/**
 * Checks that the features import's split off the ground (FeaturesImport.fit) leaves
 * a hairpin's zipped sides as the side heights gave them when it gives the other
 * sides their heights again after splitting (CSR, experimental). On a copy of the
 * track in memory, its second segment split in three, those three's left sides taken
 * for zipped ones (a plan's exact sides, as the zipper has them) and every other side
 * following a barrier, the ground 1.5 m below the road with a bump of a metre under
 * the first segment's right side:
 * <ul>
 * <li>the import's side heights (BarrierSides.sideHeights with the plan) give the
 * zipped sides the ground's heights, each as high as the one beside it where they
 * meet;</li>
 * <li>given the other sides' heights again as the split did before it kept them
 * (BarrierSides.sideHeights without the zipped sides kept), the zipped sides slope to
 * the heights of the sides either side (taper): flat where they meet, none in the
 * middle one, a hump of 1.5 m in the barrier. This shows the check below can tell;
 * Check reports the hump (TrackChecker's flattened sides);</li>
 * <li>split off the ground as the import splits it (FeaturesImport.fit, called as
 * it is: it's private), the bump splitting the first segment, the zipped sides keep
 * their heights, and Check reports no hump.</li>
 * </ul>
 * Before the split kept them, an import of COTA flattened the inside of Turn 1 so
 * (its barrier 1.4 m above the ground there). The track's files aren't changed.
 *
 * Usage: ZippedFitCheck track.xml (version 4). Exit codes: 0 all ok, 1 a check
 * failed, 2 it couldn't run.
 */
public class ZippedFitCheck
{
	/** how far below the road the ground is, and how high its bump is, m */
	private static final double	BELOW	= 1.5, BUMP = 1;
	/** how wide the bump is (a Gaussian's sigma), m */
	private static final double	BUMP_WIDTH	= 5;

	private static int			failed;

	public static void main(String[] args) throws Exception
	{
		File file = new File(args[0]);

		// the old split: the other sides given their heights again, the zipped ones not kept
		Setup old = setUp(file);
		double[][] given = heights(old.zipped);
		boolean ground = true;
		for (double[] h : given)
			ground &= Math.abs(h[0] + BELOW) < 0.1 && Math.abs(h[1] + BELOW) < 0.1;
		check(ground, "the import's side heights give the zipped sides the ground's heights", text(given));
		boolean meet = given[0][1] == given[1][0] && given[1][1] == given[2][0];
		check(meet, "each zipped side as high as the next where they meet", text(given));
		List<BarrierSides.SideRef> others = new ArrayList<BarrierSides.SideRef>();
		for (BarrierSides.Change c : old.plan.changes)
			if (!c.exact)
				others.add(new BarrierSides.SideRef(c.segment, c.right, true));
		BarrierSides.sideHeights(old.track, others, old.ground, new int[1]);
		refresh(old.track);
		double[][] flattened = heights(old.zipped);
		boolean flat = flattened[0][0] == given[0][0] && flattened[0][1] == 0 && Double.isNaN(flattened[1][0]) && Double.isNaN(flattened[1][1])
			&& flattened[2][0] == 0 && flattened[2][1] == given[2][1];
		check(flat, "given the other sides' heights again without them kept, the zipped sides slope to the sides either side (the check can tell)", text(flattened));
		List<String> humps = humps(old.track);
		check(humps.size() == 1 && humps.get(0).contains(old.names.get(0)) && humps.get(0).contains(old.names.get(2)) && humps.get(0).contains("a hump"),
			"Check reports the hump", humps.toString());

		// the import's split off the ground
		Setup now = setUp(file);
		FeaturesImport features = new FeaturesImport(now.track, new NoHost(now.track), new FeaturesImport.Settings(now.track));
		int split;
		try
		{
			Field plan = FeaturesImport.class.getDeclaredField("plan");
			plan.setAccessible(true);
			plan.set(features, now.plan);
			Method fit = FeaturesImport.class.getDeclaredMethod("fit", BarrierSides.Ground.class, UndoGroup.class);
			fit.setAccessible(true);
			split = (Integer) fit.invoke(features, now.ground, new UndoGroup());
		}
		catch (ReflectiveOperationException e)
		{
			System.out.println("can't split off the ground (FeaturesImport.fit): " + e);
			System.exit(2);
			return;
		}
		refresh(now.track);
		check(split > 0, "the bump splits a segment, so the other sides get their heights again", split + " split");
		double[][] kept = heights(now.zipped);
		boolean same = true;
		for (int i = 0; i < kept.length; i++)
			same &= equal(kept[i][0], given[i][0]) && equal(kept[i][1], given[i][1]);
		check(same, "the zipped sides keep their heights", text(kept) + " (were " + text(given) + ")");
		humps = humps(now.track);
		check(humps.isEmpty(), "Check reports no hump", humps.toString());

		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** a track, its plan, its zipped sides (and their segments' names), and the ground under it */
	private static final class Setup
	{
		LoadedTrack					track;
		BarrierSides.Plan			plan	= new BarrierSides.Plan();
		final List<SegmentSide>		zipped	= new ArrayList<SegmentSide>();
		final List<String>			names	= new ArrayList<String>();
		BarrierSides.Ground			ground;
	}

	/**
	 * @return the track as the import leaves it before the split off the ground: its
	 *         second segment split in three, their left sides zipped, every other side
	 *         following a barrier, all given the ground's heights (sideHeights with the
	 *         plan)
	 */
	private static Setup setUp(File file) throws Exception
	{
		Setup s = new Setup();
		LoadedTrack settings = new LoadedTrack(utils.GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		s.track = TrackLoader.load(file, settings, (title, message, error) -> {
		});
		if (s.track.getTrackData() == null || s.track.getTrackData().getSegments().size() < 4)
		{
			System.out.println("can't read " + file);
			System.exit(2);
		}
		refresh(s.track);
		utils.SegmentVector segments = s.track.getTrackData().getSegments();
		SegmentSplitter splitter = new SegmentSplitter(s.track);
		Segment first = segments.get(1), second = splitter.splitAtFraction(first, 1 / 3.0);
		refresh(s.track);
		Segment third = second == null ? null : splitter.splitAtFraction(second, 0.5);
		if (third == null)
		{
			System.out.println("can't split " + first.getName() + ": " + splitter.getProblem());
			System.exit(2);
		}
		refresh(s.track);
		for (Segment z : new Segment[] { first, second, third })
		{
			s.zipped.add(z.getLeft());
			s.names.add(z.getName());
		}
		for (Segment segment : segments)
			for (boolean right : new boolean[] { false, true })
			{
				BarrierSides.Change c = new BarrierSides.Change(segment, right);
				c.exact = !right && s.zipped.contains(segment.getLeft());
				s.plan.changes.add(c);
			}
		// the bump: under the middle of the first segment's right side's outer edge
		GameTrack g = GameTrack.build(s.track);
		List<GameTrack.Seg> steps = new ArrayList<GameTrack.Seg>();
		for (GameTrack.Seg m : g.segs)
			if (segments.get(0).getName().equals(m.name))
				steps.add(m);
		GameTrack.Seg middle = steps.get(steps.size() / 2), outer = middle;
		while (outer.side(GameTrack.TR_SIDE_RGT) != null)
			outer = outer.side(GameTrack.TR_SIDE_RGT);
		final float[] at = outer.vertex[GameTrack.TR_SR];
		s.ground = (x, y) -> -BELOW + BUMP * Math.exp(-((x - at[0]) * (x - at[0]) + (y - at[1]) * (y - at[1])) / (2 * BUMP_WIDTH * BUMP_WIDTH));
		BarrierSides.sideHeights(s.track, s.plan, s.ground);
		refresh(s.track);
		return s;
	}

	/** Works out the track's shapes again, as the editor does after a change. */
	private static void refresh(LoadedTrack track)
	{
		try
		{
			NewTrack.shapes(track);
		}
		catch (Exception e)
		{
			throw new IllegalStateException(e);
		}
	}

	/** @return each side's heights at its start and end */
	private static double[][] heights(List<SegmentSide> sides)
	{
		double[][] h = new double[sides.size()][];
		for (int i = 0; i < h.length; i++)
			h[i] = new double[] { sides.get(i).getSideStartHeight(), sides.get(i).getSideEndHeight() };
		return h;
	}

	private static String text(double[][] heights)
	{
		StringBuilder s = new StringBuilder();
		for (double[] h : heights)
			s.append(s.length() == 0 ? "" : " | ").append(String.format(Locale.US, "%.3f to %.3f", h[0], h[1]));
		return s.toString();
	}

	private static boolean equal(double a, double b)
	{
		return Double.isNaN(a) ? Double.isNaN(b) : a == b;
	}

	/** @return Check's messages about flattened sides (its flattened-sides check's) */
	private static List<String> humps(LoadedTrack track)
	{
		List<String> found = new ArrayList<String>();
		for (CheckMessage m : new TrackChecker(track).check())
			if ("flattened-sides".equals(m.getGroup()))
				found.add(m.getText());
		return found;
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (ok || detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}

	/** where the import runs: no window, the track's shapes worked out again after each change */
	private static final class NoHost implements FeaturesImport.Host
	{
		private final LoadedTrack	track;

		NoHost(LoadedTrack track)
		{
			this.track = track;
		}

		@Override
		public void refresh()
		{
			ZippedFitCheck.refresh(track);
		}

		@Override
		public void progress(String text)
		{
		}

		@Override
		public <T> T during(String text, java.util.function.Supplier<T> work)
		{
			return work.get();
		}

		@Override
		public void modified()
		{
		}

		@Override
		public void invisibleMatched()
		{
		}

		@Override
		public void busy(boolean busy)
		{
		}

		@Override
		public Boolean clearStaleRunoffs(List<String> names)
		{
			return Boolean.FALSE;
		}

		@Override
		public UndoInterface deletePits()
		{
			return null;
		}

		@Override
		public void report(String message, boolean withHeights)
		{
		}

		@Override
		public void failed(String message)
		{
		}
	}
}
