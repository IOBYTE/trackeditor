/*
 *   JointsCheck.java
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
package utils;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import gui.view3d.TrackScene;
import utils.check.CheckMessage;
import utils.check.LoadedTrack;
import utils.check.TrackChecker;
import utils.check.TrackLoader;
import utils.circuit.BarrierSides;
import utils.circuit.GameTrack;
import utils.circuit.Segment;
import utils.circuit.SideStrip;

/**
 * Checks the sides where their width jumps from one segment to the next (CSR,
 * experimental), on a copy of the track in memory whose sides are wider and
 * narrower by turns (every third segment's left side with strips too), the ground
 * under them uneven, the track ALTITUDE high:
 * <ul>
 * <li>the barriers' import's side heights and its levelling of the corners where
 * sides meet (BarrierSides.sideHeights, then levelSharedCorners, as the features
 * import has them) give the two one slope there: the narrower one's outer corner
 * on the wider one's edge across, as high;</li>
 * <li>levelling them again moves no corner: the floats the track is built in part
 * slopes made one by their rounding, which it doesn't chase (the track is as high
 * as Algarve, where that rounding is a few hundredths of a millimetre);</li>
 * <li>Check finds no crack there, and finds one of 5 mm where a narrower side's
 * end is raised 5 mm;</li>
 * <li>the 3D view's sides have no T joint: no piece's edge with another's end on
 * it, more than a millimetre in from its own (TrackScene.transitions).</li>
 * </ul>
 * The track's files aren't changed.
 *
 * Usage: JointsCheck track.xml (version 4). Exit codes: 0 all ok, 1 a check failed,
 * 2 it couldn't run.
 */
public class JointsCheck
{
	/** how high the track is, m: as high as Algarve's */
	private static final double	ALTITUDE	= 200;

	private static int			failed;

	public static void main(String[] args) throws Exception
	{
		LoadedTrack t = TrackLoader.load(new File(args[0]), settings(), (title, message, error) -> {
		});
		if (t.getTrackData() == null || t.getTrackData().getSegments().size() < 4)
		{
			System.out.println("can't read " + args[0]);
			System.exit(2);
		}
		List<Segment> segments = new ArrayList<Segment>(t.getTrackData().getSegments());
		List<BarrierSides.SideRef> sides = new ArrayList<BarrierSides.SideRef>();
		for (int k = 0; k < segments.size(); k++)
		{
			Segment s = segments.get(k);
			double left = k % 2 == 0 ? 4 : 7, right = k % 2 == 0 ? 3 : 5.5;
			s.getLeft().setSideStartWidth(left);
			s.getLeft().setSideEndWidth(left);
			s.getRight().setSideStartWidth(right);
			s.getRight().setSideEndWidth(right);
			if (k % 3 == 0)
				s.getLeft().setStrips(Arrays.asList(new SideStrip(1.0, 1.5, "road"), new SideStrip(Double.NaN, Double.NaN, "grass")));
			sides.add(new BarrierSides.SideRef(s, false, true));
			sides.add(new BarrierSides.SideRef(s, true, true));
		}
		// the track ALTITUDE high, and the segments' points with their sides' new widths
		for (Segment s : segments)
		{
			s.setHeightStart(ALTITUDE);
			s.setHeightEnd(ALTITUDE);
		}
		t.getTrackData().calculateSegmentValues(t);
		for (Segment s : segments)
			s.calcShape(t);
		// uneven ground: no two sides of different widths reach it at one tilt
		BarrierSides.Ground ground = (x, y) -> ALTITUDE + 0.02 * x + 0.3 * Math.sin(x / 7) * Math.cos(y / 9);
		int[] count = new int[1];
		BarrierSides.sideHeights(t, sides, ground, count);
		check(count[0] > 0, "the sides got heights", count[0] + "");
		int[] levelled = new int[1];
		BarrierSides.levelSharedCorners(t, levelled);
		// and again, as importing again does: nothing to do
		List<Double> heights = sideHeights(segments);
		int[] again = new int[1];
		BarrierSides.levelSharedCorners(t, again);
		check(again[0] == 0 && heights.equals(sideHeights(segments)), "levelling them again moves no corner", again[0] + " corners levelled");

		// the joints: the narrower side's outer corner on the wider one's edge across
		GameTrack g = GameTrack.build(t);
		int jumps = 0, offGround = 0;
		double worst = 0;
		int n = g.segs.size();
		for (int i = 0; i < n; i++)
		{
			GameTrack.Seg m = g.segs.get(i), next = g.segs.get((i + 1) % n);
			if (m.name.equals(next.name))
				continue;
			for (int hand = 0; hand < 2; hand++)
			{
				boolean right = hand == 0;
				GameTrack.Seg a = sideOf(m, hand), b = sideOf(next, hand);
				if (a == null || b == null)
					continue;
				float wa = GameTrack.width(a, a.type == GameTrack.TR_STR ? a.length : a.arc), wb = GameTrack.width(b, 0);
				if (Math.abs(wa - wb) < 0.01)
					continue;
				jumps++;
				boolean aNarrow = wa < wb;
				float[] corner = aNarrow ? outer(a, right, false) : outer(b, right, true);
				float[] wideOuter = aNarrow ? outer(b, right, true) : outer(a, right, false);
				float[] wideInner = aNarrow ? inner(b, right, true) : inner(a, right, false);
				double ex = wideOuter[0] - wideInner[0], ey = wideOuter[1] - wideInner[1];
				double u = ((corner[0] - wideInner[0]) * ex + (corner[1] - wideInner[1]) * ey) / (ex * ex + ey * ey);
				worst = Math.max(worst, Math.abs(wideInner[2] + u * (wideOuter[2] - wideInner[2]) - corner[2]));
				if (Math.abs(ground.height(corner[0], corner[1]) - corner[2]) > 0.001)
					offGround++;
			}
		}
		check(jumps > 0, "the sides' widths jump", jumps + " joints");
		check(worst < 0.0005, "the two sides have one slope where they meet", String.format(Locale.US, "worst %.5f m apart, %d corners levelled", worst, levelled[0]));
		check(offGround > 0, "so a narrower side's corner isn't on the ground everywhere", offGround + " of " + jumps);

		check(cracks(t).isEmpty(), "Check finds no crack where they meet", cracks(t).isEmpty() ? "" : cracks(t).get(0));
		// a narrower side's end 5 mm higher
		Segment raised = null;
		for (int k = 0; k + 1 < segments.size() && raised == null; k++)
			if (k % 2 == 0 && k % 3 != 0)
				raised = segments.get(k);
		double was = raised.getRight().getSideEndHeight();
		raised.getRight().setSideEndHeight((Double.isNaN(was) ? 0 : was) + 0.005);
		List<String> found = cracks(t);
		Segment after = segments.get(segments.indexOf(raised) + 1);
		boolean named = false;
		for (String f : found)
			named |= f.contains("Segment " + after.getName() + ": on the right") && f.contains("5 mm apart") && f.contains("wider on one side of the joint");
		check(named, "Check finds the crack where a narrower side's end is 5 mm higher", found.isEmpty() ? "none" : found.get(0));
		raised.getRight().setSideEndHeight(was);

		// the 3D view's sides
		TrackScene scene = TrackScene.build(t, false);
		int[] joints = tJoints(scene);
		check(joints[0] > 0, "the view has the sides' pieces", joints[0] + "");
		check(joints[1] == 0, "the view's sides have no T joint", joints[1] + " edges with another's end on them");

		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** @return every side's start and end heights, in order */
	private static List<Double> sideHeights(List<Segment> segments)
	{
		List<Double> heights = new ArrayList<Double>();
		for (Segment s : segments)
		{
			heights.add(s.getLeft().getSideStartHeight());
			heights.add(s.getLeft().getSideEndHeight());
			heights.add(s.getRight().getSideStartHeight());
			heights.add(s.getRight().getSideEndHeight());
		}
		return heights;
	}

	private static LoadedTrack settings()
	{
		LoadedTrack settings = new LoadedTrack(GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		return settings;
	}

	/** @return Check's messages about the sides not meeting */
	private static List<String> cracks(LoadedTrack t)
	{
		List<String> found = new ArrayList<String>();
		for (CheckMessage m : new TrackChecker(t).check())
			if (m.toString().contains("don't meet"))
				found.add(m.toString());
		return found;
	}

	/**
	 * @return how many side pieces the scene has, and how many edges of theirs only
	 *         one triangle has (to 0.1 mm) with another such edge's end on them, more
	 *         than 1 mm in from their own ends (T joints)
	 */
	private static int[] tJoints(TrackScene scene)
	{
		Map<String, Integer> uses = new HashMap<String, Integer>();
		Map<String, double[]> edges = new HashMap<String, double[]>();
		int pieces = 0;
		for (TrackScene.Strip s : scene.strips)
		{
			if (s.part != TrackScene.Part.SIDE)
				continue;
			pieces++;
			int[] t = s.triangles();
			for (int i = 0; i + 2 < t.length; i += 3)
				for (int k = 0; k < 3; k++)
				{
					int p = t[i + k], q = t[i + (k + 1) % 3];
					String kp = Math.round(s.x(p) * 10000) + "," + Math.round(s.y(p) * 10000), kq = Math.round(s.x(q) * 10000) + "," + Math.round(s.y(q) * 10000);
					if (kp.equals(kq))
						continue;
					String key = kp.compareTo(kq) < 0 ? kp + "|" + kq : kq + "|" + kp;
					uses.merge(key, 1, Integer::sum);
					edges.putIfAbsent(key, new double[] { s.x(p), s.y(p), s.x(q), s.y(q) });
				}
		}
		List<double[]> open = new ArrayList<double[]>();
		Map<Long, List<double[]>> ends = new HashMap<Long, List<double[]>>();
		for (Map.Entry<String, Integer> u : uses.entrySet())
			if (u.getValue() == 1)
			{
				double[] e = edges.get(u.getKey());
				open.add(e);
				for (int k = 0; k < 4; k += 2)
					ends.computeIfAbsent(cell(e[k], e[k + 1]), c -> new ArrayList<double[]>()).add(new double[] { e[k], e[k + 1] });
			}
		int joints = 0;
		for (double[] e : open)
		{
			double ex = e[2] - e[0], ey = e[3] - e[1], length = Math.hypot(ex, ey);
			if (length < 0.003)
				continue;
			boolean found = false;
			for (long x = (long) Math.floor(Math.min(e[0], e[2])) - 1; x <= (long) Math.floor(Math.max(e[0], e[2])) + 1 && !found; x++)
				for (long y = (long) Math.floor(Math.min(e[1], e[3])) - 1; y <= (long) Math.floor(Math.max(e[1], e[3])) + 1 && !found; y++)
					for (double[] v : ends.getOrDefault(x * 1000003L + y, Collections.<double[]> emptyList()))
					{
						double px = v[0] - e[0], py = v[1] - e[1], along = (px * ex + py * ey) / length;
						if (Math.abs(px * ey - py * ex) / length < 0.002 && along > 0.001 && length - along > 0.001)
						{
							found = true;
							break;
						}
					}
			if (found)
				joints++;
		}
		return new int[] { pieces, joints };
	}

	private static long cell(double x, double y)
	{
		return (long) Math.floor(x) * 1000003L + (long) Math.floor(y);
	}

	/** @return the main segment's side step on a hand (0 right, 1 left), past its border */
	private static GameTrack.Seg sideOf(GameTrack.Seg m, int hand)
	{
		for (GameTrack.Seg s = m.side(hand); s != null; s = s.side(hand))
			if (s.type2 == GameTrack.TR_RSIDE || s.type2 == GameTrack.TR_LSIDE)
				return s;
		return null;
	}

	private static float[] outer(GameTrack.Seg s, boolean right, boolean atStart)
	{
		return s.vertex[right ? (atStart ? GameTrack.TR_SR : GameTrack.TR_ER) : (atStart ? GameTrack.TR_SL : GameTrack.TR_EL)];
	}

	private static float[] inner(GameTrack.Seg s, boolean right, boolean atStart)
	{
		return s.vertex[right ? (atStart ? GameTrack.TR_SL : GameTrack.TR_EL) : (atStart ? GameTrack.TR_SR : GameTrack.TR_ER)];
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "  ok: " : "  FAILED: ") + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
		if (!ok)
			failed++;
	}
}
