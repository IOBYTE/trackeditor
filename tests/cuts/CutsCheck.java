/*
 *   CutsCheck.java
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
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import utils.GameType;
import utils.Properties;
import utils.SegmentVector;
import utils.check.LoadedTrack;
import utils.check.TrackLoader;
import utils.undo.UndoGroup;

/**
 * Checks that a segment is split where the cut asks (SegmentCuts.split): the import
 * measures the track along the middle of the road, step by step, and a hairpin's
 * zipper puts its cuts on lines part way through a step; the split must make a
 * segment end on that line, or the corners the zipper shares between the hairpin's
 * legs come apart. On a copy of the track in memory:
 * <ul>
 * <li>every arc's left half widening by 4 m along it, its right one as it is (the
 * road's middle off the centre line by a changing amount, where a cut measured as a
 * fraction of the whole segment lands up to a quarter of a metre off);</li>
 * <li>the arcs as they are;</li>
 * <li>every arc 15 m round (its steps' straight lines that much shorter than their
 * arcs);</li>
 * <li>the straights;</li>
 * </ul>
 * each cut on a line 0.37 of the way through each segment's middle step (as the
 * zipper's lines between two steps' are), both hands, must make a segment end within
 * a millimetre of where that line meets the side. And the splits mustn't move the track
 * along: every segment's start, and the lap's end, within a millimetre of where the
 * along measure had them before (Segment.stepLength: measured straight between the
 * steps' ends, a segment split into more steps measured longer, and the track after
 * it moved along by up to a few mm each time, so a round of the zippers' distances
 * didn't match the next's).
 *
 * Usage: CutsCheck track.xml (version 4, with arcs and straights of 2 steps or
 * more). Exit codes: 0 all ok, 1 a check failed, 2 it couldn't run.
 */
public class CutsCheck
{
	/** how far a segment end may be from the line the cut was on, and a segment's start may move along the track, m */
	private static final double	NEAR	= 0.001;
	/** the arcs' radius made tight, m */
	private static final double	TIGHT	= 15;

	private static int			failed;

	public static void main(String[] args) throws Exception
	{
		check(args[0], "arc", true, false, "arcs whose left half widens 4 m along them");
		check(args[0], "arc", false, false, "arcs");
		check(args[0], "arc", false, true, "arcs 15 m round");
		check(args[0], "straight", false, false, "straights");
		System.out.println(failed == 0 ? "all ok" : failed + " failed");
		System.exit(failed == 0 ? 0 : 1);
	}

	private static void check(String file, String kind, boolean widen, boolean tight, String what) throws Exception
	{
		LoadedTrack settings = new LoadedTrack(GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		LoadedTrack t = TrackLoader.load(new File(file), settings, (title, message, error) -> {
		});
		if (t.getTrackData() == null || t.getTrackData().getSegments().size() < 4)
		{
			System.out.println("can't read " + file);
			System.exit(2);
		}
		SegmentVector segments = t.getTrackData().getSegments();
		refresh(t);
		if (tight)
			for (Segment s : segments)
				if (arc(s))
				{
					((Curve) s).setRadiusStart(TIGHT);
					((Curve) s).setRadiusEnd(TIGHT);
				}
		if (widen)
			for (Segment s : segments)
				if (arc(s))
				{
					double[] w = s.getValidMainWidths(t);
					s.setWidthStartLeft(w[0]);
					s.setWidthStartRight(w[1]);
					s.setWidthEndLeft(w[0] + 4);
					s.setWidthEndRight(w[1]);
				}
		refresh(t);
		double[] starts = starts(segments);
		List<List<Zipper.ZLine>> lines = new ArrayList<List<Zipper.ZLine>>();
		for (int hand = 0; hand < 2; hand++)
			lines.add(Zipper.lines(segments, starts, hand));
		// each kind's middle step, a line 0.37 of the way through it, on each hand
		List<Double> cuts = new ArrayList<Double>();
		List<Zipper.ZLine[]> wanted = new ArrayList<Zipper.ZLine[]>();
		for (int s = 0; s < segments.size(); s++)
		{
			Segment segment = segments.get(s);
			if (segment.nbSteps < 2 || !(kind.equals("arc") ? arc(segment) : !(segment instanceof Curve)))
				continue;
			int k = segment.nbSteps / 2;
			Zipper.ZLine[] pair = new Zipper.ZLine[2];
			for (int hand = 0; hand < 2; hand++)
			{
				List<Zipper.ZLine> ls = lines.get(hand);
				for (int i = 0; i + k + 1 < ls.size(); i++)
					if (ls.get(i).seg == s && ls.get(i).end)
					{
						pair[hand] = Zipper.between(ls.get(i + k), ls.get(i + k + 1), 0.37);
						break;
					}
			}
			if (pair[0] == null || pair[1] == null)
				continue;
			cuts.add(pair[0].along);
			wanted.add(pair);
		}
		if (wanted.isEmpty())
		{
			System.out.println("no " + what + " of 2 steps or more in " + file);
			System.exit(2);
		}
		// largest first, as the import has them
		Collections.reverse(cuts);
		List<Segment> before = new ArrayList<Segment>(segments);
		SegmentCuts.split(t, cuts, starts, new ArrayList<Double>(), new UndoGroup());
		refresh(t);
		double[] after = starts(segments);
		// (each segment there before, split or not, starts where it did: a split's first
		// piece is the segment it split)
		double moved = Math.abs(after[segments.size()] - starts[before.size()]);
		for (int s = 0; s < before.size(); s++)
			moved = Math.max(moved, Math.abs(after[segments.indexOf(before.get(s))] - starts[s]));
		boolean still = moved <= NEAR;
		System.out.println(String.format(Locale.US, "%s %d splits in %s move no segment's start, nor the lap's end, along the track more than %.1f mm (the most %.4f m)",
			still ? "ok    " : "FAILED", segments.size() - before.size(), what, NEAR * 1000, moved));
		if (!still)
			failed++;
		double most = 0;
		for (int hand = 0; hand < 2; hand++)
		{
			List<Zipper.ZLine> now = Zipper.lines(segments, after, hand);
			for (Zipper.ZLine[] pair : wanted)
			{
				Zipper.ZLine w = pair[hand];
				double best = Double.MAX_VALUE;
				for (Zipper.ZLine l : now)
					if (l.end)
						best = Math.min(best, Math.hypot(l.base[0] - w.base[0], l.base[1] - w.base[1]));
				most = Math.max(most, best);
			}
		}
		boolean ok = most <= NEAR;
		System.out.println(String.format(Locale.US, "%s %d cuts in %s, both hands: each a segment end within %.1f mm of its line (the furthest %.4f m off)", ok ? "ok    " : "FAILED",
			wanted.size(), what, NEAR * 1000, most));
		if (!ok)
			failed++;
	}

	private static boolean arc(Segment s)
	{
		return s instanceof Curve && ((Curve) s).getRadiusStart() == ((Curve) s).getValidRadiusEnd();
	}

	private static void refresh(LoadedTrack t) throws Exception
	{
		t.getTrackData().calculateSegmentValues(t);
		Properties.getInstance().setCurrentA(0);
		Properties.getInstance().setCurrentX(0);
		Properties.getInstance().setCurrentY(0);
		SegmentVector segments = t.getTrackData().getSegments();
		for (int i = 0; i < segments.size(); i++)
		{
			segments.get(i).setCount(i + 1);
			segments.get(i).calcShape(t);
		}
	}

	/** @return where each segment starts, m along the road's middle step by step (as the import measures it: Segment.stepLength), and the lap's length */
	private static double[] starts(SegmentVector segments)
	{
		double[] starts = new double[segments.size() + 1];
		double along = 0;
		for (int s = 0; s < segments.size(); s++)
		{
			starts[s] = along;
			Segment segment = segments.get(s);
			Point3D[] p = segment.getPoints();
			int stride = p.length / segment.nbSteps;
			for (int k = 0; k < segment.nbSteps; k++)
				along += Segment.stepLength(p, k * stride);
		}
		starts[segments.size()] = along;
		return starts;
	}
}
