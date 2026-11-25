/*
 *   SplineSides.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils.circuit;

import java.util.ArrayList;
import java.util.List;

import utils.SegmentVector;
import utils.check.TrackContext;

/**
 * CSR, experimental: sides whose outer edge is a spline (SegmentSide.sideShape). The
 * segments in a row whose side on one hand is a spline make a run, whose spline goes
 * from the side's outer corner at the run's start, through each segment's points, to
 * its outer corner at the run's end, going on from the sides before and after it.
 *
 * Each step's inner corners stay on the border's outer edge; its outer corners are
 * where the track's line across there, carried on out, meets the outline, so the
 * side's steps go on from the road's (inLine), wherever those places come in order.
 * Where they don't (the inside of a curve tighter than the side is wide, where a
 * width measured square to the track would fold the side over) the step ends are
 * paired with places along the outline so the lines across don't cross (pair).
 * The barrier goes along the outline. The side's steps are then four-sided: their
 * corners, not a width from the track, say where they are (GameTrack.Seg.quad).
 */
public class SplineSides
{
	/** the corners' places in a step's points (see Segment), for the left and the right side */
	private static final int[]	SIDE_INNER_START	= { Segment.LEFT_SIDE_START_RIGHT, Segment.RIGHT_SIDE_START_LEFT };
	private static final int[]	SIDE_INNER_END		= { Segment.LEFT_SIDE_END_RIGHT, Segment.RIGHT_SIDE_END_LEFT };
	private static final int[]	SIDE_OUTER_START	= { Segment.LEFT_SIDE_START_LEFT, Segment.RIGHT_SIDE_START_RIGHT };
	private static final int[]	SIDE_OUTER_END		= { Segment.LEFT_SIDE_END_LEFT, Segment.RIGHT_SIDE_END_RIGHT };
	private static final int[]	BARRIER_INNER_START	= { Segment.LEFT_BARRIER_START_RIGHT, Segment.RIGHT_BARRIER_START_LEFT };
	private static final int[]	BARRIER_INNER_END	= { Segment.LEFT_BARRIER_END_RIGHT, Segment.RIGHT_BARRIER_END_LEFT };
	private static final int[]	BARRIER_OUTER_START	= { Segment.LEFT_BARRIER_START_LEFT, Segment.RIGHT_BARRIER_START_RIGHT };
	private static final int[]	BARRIER_OUTER_END	= { Segment.LEFT_BARRIER_END_LEFT, Segment.RIGHT_BARRIER_END_RIGHT };

	/**
	 * Moves the spline sides' outer corners and their barriers to their outlines,
	 * after every segment's calcShape: the 2D view and GameTrack build from those
	 * points. Only with variable widths on (TrackContext.getVariableBorderWidth: CSR,
	 * experimental); otherwise a spline side is built from its widths.
	 */
	public static void apply(TrackContext trackContext)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		boolean on = trackContext.getVariableBorderWidth();
		for (int i = 0; i < segments.size(); i++)
		{
			segments.get(i).getLeft().setSideOutline(null);
			segments.get(i).getRight().setSideOutline(null);
		}
		if (!on)
			return;
		for (int hand = 0; hand < 2; hand++)
			for (List<Integer> order : runs(segments, hand == 1))
				run(trackContext, segments, order, hand);
	}

	/**
	 * @return the runs on one hand: each the segments, in order, whose sides are
	 *         splines one after another. The track is a loop, so a run can go on
	 *         across the start line, from the last segment to the first; when every
	 *         segment's side is a spline, the one run is the whole lap, from the
	 *         first segment
	 */
	static List<List<Integer>> runs(SegmentVector segments, boolean right)
	{
		int count = segments.size();
		boolean[] spline = new boolean[count], step = new boolean[count];
		int notSpline = -1;
		for (int i = 0; i < count; i++)
		{
			spline[i] = side(segments.get(i), right).isSplineSide() && hasPoints(segments.get(i));
			// a run starts again where the side's width steps (SegmentSide.splineStep)
			step[i] = spline[i] && side(segments.get(i), right).isSplineStep();
			if ((!spline[i] || step[i]) && notSpline < 0)
				notSpline = step[i] ? (i - 1 + count) % count : i;
		}
		List<List<Integer>> runs = new ArrayList<List<Integer>>();
		if (count == 0)
			return runs;
		if (notSpline < 0)
		{
			List<Integer> lap = new ArrayList<Integer>();
			for (int i = 0; i < count; i++)
				lap.add(i);
			runs.add(lap);
			return runs;
		}
		// from just after a segment that isn't a spline, once round
		List<Integer> current = null;
		for (int n = 1; n <= count; n++)
		{
			int i = (notSpline + n) % count;
			if (spline[i])
			{
				if (current == null || step[i])
					runs.add(current = new ArrayList<Integer>());
				current.add(i);
			}
			else
				current = null;
		}
		return runs;
	}

	/** what overlaps: a spline side's steps one another, or the road */
	public static final String	OVERLAPS_ITSELF	= "itself", OVERLAPS_ROAD = "the road";

	/**
	 * @return where the track's spline sides overlap, after apply: a step whose lines
	 *         across or outer edge cross another spline side step's (anywhere on the
	 *         track, on either hand), or cross the road's edges. For each segment, hand
	 *         and what: { segment name, "Left" or "Right", OVERLAPS_ITSELF or
	 *         OVERLAPS_ROAD, how many steps, the first one }.
	 */
	public static List<Object[]> overlaps(TrackContext trackContext)
	{
		List<Object[]> found = new ArrayList<Object[]>();
		if (!trackContext.getVariableBorderWidth())
			return found;
		SegmentVector segments = trackContext.getTrackData().getSegments();
		// the spline sides' steps: lines across at the start and end, and the outer edge
		List<double[][]> steps = new ArrayList<double[][]>();
		List<int[]> stepOf = new ArrayList<int[]>();
		// the road's edges, every step's
		List<double[][]> road = new ArrayList<double[][]>();
		for (int s = 0; s < segments.size(); s++)
		{
			Segment segment = segments.get(s);
			if (!hasPoints(segment))
				continue;
			int stride = segment.getPoints().length / segment.nbSteps;
			for (int step = 0; step < segment.nbSteps; step++)
			{
				Point3D[] p = segment.getPoints();
				int o = step * stride;
				road.add(new double[][] { xy(p[o + Segment.TRACK_START_LEFT]), xy(p[o + Segment.TRACK_END_LEFT]) });
				road.add(new double[][] { xy(p[o + Segment.TRACK_START_RIGHT]), xy(p[o + Segment.TRACK_END_RIGHT]) });
				for (int hand = 0; hand < 2; hand++)
				{
					SegmentSide part = side(segment, hand == 1);
					if (!part.isSplineSide() || part.getSideOutline() == null)
						continue;
					steps.add(new double[][] { xy(p[o + SIDE_INNER_START[hand]]), xy(p[o + SIDE_OUTER_START[hand]]),
						xy(p[o + SIDE_INNER_END[hand]]), xy(p[o + SIDE_OUTER_END[hand]]) });
					stepOf.add(new int[] { s, hand, step });
				}
			}
		}
		// per segment and hand: [itself count, itself first, road count, road first]
		java.util.Map<String, int[]> counts = new java.util.LinkedHashMap<String, int[]>();
		for (int a = 0; a < steps.size(); a++)
		{
			double[][] q = steps.get(a);
			boolean itself = false, onRoad = false;
			// its own lines across, and its outer edge across its inner one
			itself = SplineEdge.crosses(q[0], q[1], q[2], q[3]) || SplineEdge.crosses(q[1], q[3], q[0], q[2]);
			for (int b = 0; b < steps.size() && !itself; b++)
				if (b != a)
					itself = stepsCross(q, steps.get(b));
			for (double[][] edge : road)
			{
				if (crossesStep(q, edge[0], edge[1]))
				{
					onRoad = true;
					break;
				}
			}
			if (!itself && !onRoad)
				continue;
			int[] where = stepOf.get(a);
			String key = where[0] + "/" + where[1];
			int[] c = counts.get(key);
			if (c == null)
				counts.put(key, c = new int[] { 0, -1, 0, -1 });
			if (itself && c[0]++ == 0)
				c[1] = where[2];
			if (onRoad && c[2]++ == 0)
				c[3] = where[2];
		}
		for (java.util.Map.Entry<String, int[]> e : counts.entrySet())
		{
			String[] key = e.getKey().split("/");
			String name = segments.get(Integer.parseInt(key[0])).getName(), hand = "1".equals(key[1]) ? "Right" : "Left";
			int[] c = e.getValue();
			if (c[0] > 0)
				found.add(new Object[] { name, hand, OVERLAPS_ITSELF, c[0], c[1] });
			if (c[2] > 0)
				found.add(new Object[] { name, hand, OVERLAPS_ROAD, c[2], c[3] });
		}
		return found;
	}

	/** how far a spline side may be from the ordinary side that takes its place, m (see ordinaryWidths) */
	public static final double	ORDINARY_TOLERANCE	= 0.1;

	/**
	 * @return the widths an ordinary side would need to be where this spline side is
	 *         now, within tolerance: { start width, end width }; or null when none
	 *         would. It would where every step's outer corners are in line with the
	 *         track's line across (inLine), as far out as widths going evenly from
	 *         the start's to the end's put them, and the outline between them is no
	 *         further from the straight lines between those corners (where the
	 *         ordinary side's edge and barrier go) than tolerance.
	 */
	public static double[] ordinaryWidths(Segment segment, boolean right, double tolerance)
	{
		SegmentSide side = side(segment, right);
		if (!side.isSplineSide() || side.getSideOutline() == null || !hasPoints(segment))
			return null;
		int hand = right ? 1 : 0, steps = segment.nbSteps, stride = segment.getPoints().length / steps;
		Point3D[] p = segment.getPoints();
		double[] width = new double[steps + 1];
		double[][] outer = new double[steps + 1][];
		for (int k = 0; k <= steps; k++)
		{
			boolean end = k == steps;
			int o = (end ? steps - 1 : k) * stride;
			double[] in = xy(p[o + (end ? SIDE_INNER_END[hand] : SIDE_INNER_START[hand])]);
			outer[k] = xy(p[o + (end ? SIDE_OUTER_END[hand] : SIDE_OUTER_START[hand])]);
			Point3D l = p[o + (end ? Segment.TRACK_END_LEFT : Segment.TRACK_START_LEFT)], r = p[o + (end ? Segment.TRACK_END_RIGHT
				: Segment.TRACK_START_RIGHT)];
			double dx = right ? r.x - l.x : l.x - r.x, dy = right ? r.y - l.y : l.y - r.y, length = Math.hypot(dx, dy);
			if (length < 1e-9)
				return null;
			dx /= length;
			dy /= length;
			double ox = outer[k][0] - in[0], oy = outer[k][1] - in[1];
			// out along the line across, and how far off it
			width[k] = ox * dx + oy * dy;
			if (width[k] < -tolerance || Math.abs(ox * dy - oy * dx) > tolerance)
				return null;
		}
		for (int k = 1; k < steps; k++)
			if (Math.abs(width[k] - (width[0] + (width[steps] - width[0]) * k / steps)) > tolerance)
				return null;
		for (double[] q : side.getSideOutline())
		{
			double[] g = toGlobal(segment, right, q[0], q[1]);
			double nearest = Double.POSITIVE_INFINITY;
			for (int k = 0; k < steps; k++)
				nearest = Math.min(nearest, distanceToLine(g, outer[k], outer[k + 1]));
			if (nearest > tolerance)
				return null;
		}
		return new double[] { Math.max(0, round(width[0])), Math.max(0, round(width[steps])) };
	}

	private static double round(double v)
	{
		return Math.round(v * 1000) / 1000.0;
	}

	/** @return how far p is from the line from a to b */
	private static double distanceToLine(double[] p, double[] a, double[] b)
	{
		double dx = b[0] - a[0], dy = b[1] - a[1], lg = dx * dx + dy * dy;
		double t = lg > 0 ? Math.max(0, Math.min(1, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / lg)) : 0;
		return Math.hypot(p[0] - a[0] - t * dx, p[1] - a[1] - t * dy);
	}

	/** Makes a spline side an ordinary one with these widths (see ordinaryWidths); its points are kept, for if it's made a spline again. */
	public static void makeOrdinary(Segment segment, boolean right, double[] widths)
	{
		SegmentSide side = side(segment, right);
		side.setSideShape(null);
		side.setSideStartWidth(widths[0]);
		side.setSideEndWidth(widths[1]);
	}

	/**
	 * Makes every spline side an ordinary one that can be (ordinaryWidths), as it is
	 * now, a pass at a time: the runs left are worked out again after each, which
	 * can let more go.
	 *
	 * @param rebuild works out the track's shape again, spline sides too (apply)
	 * @return { how many sides were made ordinary, how many spline sides are left }
	 */
	public static int[] toOrdinary(TrackContext trackContext, Runnable rebuild, double tolerance)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		java.util.Set<String> wasSpline = new java.util.HashSet<String>();
		for (Segment segment : segments)
			for (int hand = 0; hand < 2; hand++)
				if (side(segment, hand == 1).isSplineSide())
					wasSpline.add(key(segment, hand == 1));
		// sides put back after making them ordinary made a spline side next to them overlap
		java.util.Set<String> keep = new java.util.HashSet<String>();
		for (int pass = 0; pass < 3; pass++)
		{
			// not those that overlap: Check would no longer say so
			java.util.Set<String> overlapping = overlapKeys(trackContext);
			List<Object[]> fit = new ArrayList<Object[]>();
			for (Segment segment : segments)
				for (int hand = 0; hand < 2; hand++)
				{
					String key = key(segment, hand == 1);
					if (overlapping.contains(key) || keep.contains(key))
						continue;
					double[] widths = ordinaryWidths(segment, hand == 1, tolerance);
					if (widths != null)
						fit.add(new Object[] { segment, hand == 1, widths });
				}
			if (fit.isEmpty())
				break;
			java.util.Map<String, double[]> before = sideState(segments);
			java.util.Set<String> going = new java.util.HashSet<String>();
			for (Object[] f : fit)
				going.add(key((Segment) f[0], (Boolean) f[1]));
			for (Object[] f : fit)
				prepareNeighbours(trackContext, segments, (Segment) f[0], (Boolean) f[1], (double[]) f[2], going);
			for (Object[] f : fit)
				makeOrdinary((Segment) f[0], (Boolean) f[1], (double[]) f[2]);
			rebuild.run();
			// a spline side that overlaps now and didn't: the sides made ordinary beside it are put back
			for (int round = 0; round < 5; round++)
			{
				java.util.Set<String> back = new java.util.HashSet<String>();
				for (String key : overlapKeys(trackContext))
				{
					if (overlapping.contains(key))
						continue;
					String[] part = key.split("/");
					Segment segment = segments.getSegmentFromName(part[0]);
					if (segment == null)
						continue;
					// the nearest made ordinary each way along what was its run: they split it
					int index = segments.indexOf(segment), count = segments.size();
					boolean right = "R".equals(part[1]);
					for (int way = -1; way <= 1; way += 2)
						for (int step = 1; step < count; step++)
						{
							String other = key(segments.get(((index + way * step) % count + count) % count), right);
							if (before.get(other)[0] == 0)
								break;
							if (going.contains(other) && !keep.contains(other))
							{
								back.add(other);
								break;
							}
						}
				}
				if (back.isEmpty())
					break;
				for (Segment segment : segments)
					for (int hand = 0; hand < 2; hand++)
					{
						String key = key(segment, hand == 1);
						if (!back.contains(key))
							continue;
						keep.add(key);
						// it and its neighbours' widths as they were
						int index = segments.indexOf(segment), count = segments.size();
						for (int near = -1; near <= 1; near++)
						{
							Segment other = segments.get((index + near + count) % count);
							double[] was = before.get(key(other, hand == 1));
							SegmentSide part = side(other, hand == 1);
							if (near == 0 || !going.contains(key(other, hand == 1)) || keep.contains(key(other, hand == 1)))
							{
								part.setSideShape(was[0] != 0 ? "spline" : null);
								part.setSideStartWidth(was[1]);
								part.setSideEndWidth(was[2]);
							}
						}
					}
				rebuild.run();
			}
		}
		int made = 0, left = 0;
		for (Segment segment : segments)
			for (int hand = 0; hand < 2; hand++)
				if (side(segment, hand == 1).isSplineSide())
					left++;
				else if (wasSpline.contains(key(segment, hand == 1)))
					made++;
		return new int[] { made, left };
	}

	/**
	 * Makes one spline side an ordinary one, as it is now, if it can be
	 * (ordinaryWidths), its neighbours' widths kept to it (see toOrdinary).
	 *
	 * @return whether it was
	 */
	public static boolean toOrdinary(TrackContext trackContext, Segment segment, boolean right, double tolerance)
	{
		double[] widths = ordinaryWidths(segment, right, tolerance);
		if (widths == null)
			return false;
		prepareNeighbours(trackContext, trackContext.getTrackData().getSegments(), segment, right, widths, new java.util.HashSet<String>());
		makeOrdinary(segment, right, widths);
		return true;
	}

	/** @return "segment name/L" or "/R": a side, as overlapKeys has them */
	private static String key(Segment segment, boolean right)
	{
		return segment.getName() + (right ? "/R" : "/L");
	}

	/** @return the sides that overlap (see overlaps), as key has them */
	private static java.util.Set<String> overlapKeys(TrackContext trackContext)
	{
		java.util.Set<String> keys = new java.util.HashSet<String>();
		for (Object[] overlap : overlaps(trackContext))
			keys.add(overlap[0] + ("Right".equals(overlap[1]) ? "/R" : "/L"));
		return keys;
	}

	/** @return every side's { spline 1 or 0, start width, end width }, by key */
	private static java.util.Map<String, double[]> sideState(SegmentVector segments)
	{
		java.util.Map<String, double[]> state = new java.util.HashMap<String, double[]>();
		for (Segment segment : segments)
			for (int hand = 0; hand < 2; hand++)
			{
				SegmentSide part = side(segment, hand == 1);
				state.put(key(segment, hand == 1), new double[] { part.isSplineSide() ? 1 : 0, part.getSideStartWidth(), part.getSideEndWidth() });
			}
		return state;
	}

	/**
	 * Before a side is made ordinary with these widths: a spline side left beside
	 * it, which starts or ends its run there now at its corner from its widths, gets
	 * the width there the outline was at; an ordinary side after it whose start width
	 * came from this one's end keeps the width it has now.
	 */
	private static void prepareNeighbours(TrackContext trackContext, SegmentVector segments, Segment segment, boolean right, double[] widths,
		java.util.Set<String> going)
	{
		int index = segments.indexOf(segment), count = segments.size();
		Segment next = segments.get((index + 1) % count), previous = segments.get((index - 1 + count) % count);
		SegmentSide after = side(next, right), before = side(previous, right);
		if (next != segment && after.isSplineSide() && !going.contains(key(next, right)))
			after.setSideStartWidth(widths[1]);
		if (previous != segment && before.isSplineSide() && !going.contains(key(previous, right)))
			before.setSideEndWidth(widths[0]);
		if (next != segment && !after.isSplineSide() && Double.isNaN(after.getSideStartWidth()))
		{
			double start = right ? next.getValidRightSideStartWidth(trackContext) : next.getValidLeftSideStartWidth(trackContext);
			double end = right ? next.getValidRightSideEndWidth(trackContext) : next.getValidLeftSideEndWidth(trackContext);
			if (!Double.isNaN(start))
				after.setSideStartWidth(start);
			if (Double.isNaN(after.getSideEndWidth()) && !Double.isNaN(end))
				after.setSideEndWidth(end);
		}
	}


	/** how much of how far out a spline side is each round of fixOverlaps leaves */
	private static final double	FIX_FACTOR	= 0.65;
	/** the most rounds fixOverlaps takes, and how many it goes on for with no fewer overlaps */
	private static final int	FIX_ROUNDS	= 30, FIX_STALL = 5;

	/**
	 * Fixes the spline sides that overlap (see overlaps). First each is kept to its
	 * own part of the track (EdgeSplines.clampToMidline): where two parts share an
	 * infield, their sides meet along the middle of it. Those still overlapping are
	 * then pulled in towards the track a little at a time (EdgeSplines.pullIn),
	 * rebuilding the track after each round, until none overlaps or it stops
	 * getting better. A side that has nothing left to pull in
	 * has its neighbours in its run pulled in instead, as its outline goes through
	 * theirs. Sides that don't overlap are left as they are.
	 *
	 * @param rebuild works out the track's shape again, spline sides too (apply)
	 * @return { how many segment sides were pulled in, how many overlaps are left }
	 */
	public static int[] fixOverlaps(TrackContext trackContext, Runnable rebuild)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		java.util.Set<String> changed = new java.util.HashSet<String>();
		List<Object[]> left = overlaps(trackContext);
		// first, each side kept to its own part of the track, meeting another along
		// the middle of the infield they share, as far as that goes
		for (int round = 0; round < 3 && !left.isEmpty(); round++)
		{
			List<double[]> pieces = EdgeSplines.roadPieces(trackContext);
			boolean moved = false;
			java.util.Set<String> done = new java.util.HashSet<String>();
			for (Object[] overlap : left)
			{
				if (!done.add(overlap[0] + "\n" + overlap[1]))
					continue;
				Segment segment = segments.getSegmentFromName((String) overlap[0]);
				boolean right = "Right".equals(overlap[1]);
				if (segment != null && EdgeSplines.clampToMidline(trackContext, pieces, segment, right))
				{
					changed.add(segment.getUid() + (right ? "R" : "L"));
					moved = true;
				}
			}
			if (!moved)
				break;
			rebuild.run();
			left = overlaps(trackContext);
		}
		int best = left.size(), stalled = 0;
		for (int round = 0; round < FIX_ROUNDS && !left.isEmpty() && stalled < FIX_STALL; round++)
		{
			// each overlapping side once, by segment and hand
			java.util.Set<String> sides = new java.util.LinkedHashSet<String>();
			for (Object[] overlap : left)
				sides.add(overlap[0] + "\n" + overlap[1]);
			boolean moved = false;
			for (String key : sides)
			{
				String[] parts = key.split("\n");
				Segment segment = segments.getSegmentFromName(parts[0]);
				if (segment == null)
					continue;
				boolean right = "Right".equals(parts[1]);
				if (EdgeSplines.pullIn(trackContext, segment, right, FIX_FACTOR))
				{
					changed.add(segment.getUid() + (right ? "R" : "L"));
					moved = true;
					continue;
				}
				// nothing of its own left to pull in: its neighbours in its run
				int index = segments.indexOf(segment);
				for (List<Integer> run : runs(segments, right))
				{
					int at = run.indexOf(index);
					if (at < 0)
						continue;
					for (int near = Math.max(0, at - 1); near <= Math.min(run.size() - 1, at + 1); near++)
					{
						Segment other = segments.get(run.get(near));
						if (other != segment && EdgeSplines.pullIn(trackContext, other, right, FIX_FACTOR))
						{
							changed.add(other.getUid() + (right ? "R" : "L"));
							moved = true;
						}
					}
				}
			}
			if (!moved)
				break;
			rebuild.run();
			left = overlaps(trackContext);
			if (left.size() < best)
			{
				best = left.size();
				stalled = 0;
			}
			else
				stalled++;
		}
		return new int[] { changed.size(), left.size() };
	}

	/** @return whether two steps' lines across or outer edges cross (sharing a corner doesn't count) */
	private static boolean stepsCross(double[][] q, double[][] r)
	{
		double[][][] qe = { { q[0], q[1] }, { q[2], q[3] }, { q[1], q[3] } };
		double[][][] re = { { r[0], r[1] }, { r[2], r[3] }, { r[1], r[3] } };
		for (double[][] a : qe)
			for (double[][] b : re)
			{
				// lines from the same corner (where a side's width steps, the line across
				// both steps end on) don't overlap
				if (same(a[0], b[0]) || same(a[0], b[1]) || same(a[1], b[0]) || same(a[1], b[1]))
					continue;
				if (SplineEdge.crosses(a[0], a[1], b[0], b[1]))
				{
					// two sides that meet along a line (the middle of an infield they
					// share) touch there: where they cross no further than TOUCH from
					// either one's outer edge, they don't overlap
					double[] x = crossing(a[0], a[1], b[0], b[1]);
					if (distanceToLine(x, q[1], q[3]) > TOUCH && distanceToLine(x, r[1], r[3]) > TOUCH)
						return true;
				}
			}
		return false;
	}

	/** how near two spline sides' edges may come and only touch, m */
	private static final double	TOUCH	= 0.3;

	private static boolean same(double[] p, double[] q)
	{
		return Math.abs(p[0] - q[0]) < 1e-6 && Math.abs(p[1] - q[1]) < 1e-6;
	}

	/** @return where the line from a1 to a2 crosses the one from b1 to b2 (see SplineEdge.crosses) */
	private static double[] crossing(double[] a1, double[] a2, double[] b1, double[] b2)
	{
		double ax = a2[0] - a1[0], ay = a2[1] - a1[1], bx = b2[0] - b1[0], by = b2[1] - b1[1];
		double den = ax * by - ay * bx;
		double t = den == 0 ? 0 : ((b1[0] - a1[0]) * by - (b1[1] - a1[1]) * bx) / den;
		return new double[] { a1[0] + ax * t, a1[1] + ay * t };
	}

	/** @return whether the line from a to b crosses a step's lines across or its outer edge */
	private static boolean crossesStep(double[][] q, double[] a, double[] b)
	{
		return SplineEdge.crosses(q[0], q[1], a, b) || SplineEdge.crosses(q[2], q[3], a, b) || SplineEdge.crosses(q[1], q[3], a, b);
	}

	/** @return whether the run's segments' sides are known: some steps with points */
	private static boolean hasPoints(Segment segment)
	{
		return segment.getPoints() != null && segment.nbSteps > 0
			&& segment.getPoints().length >= segment.nbSteps * (Segment.RIGHT_BARRIER_START_LEFT + 1);
	}

	static SegmentSide side(Segment segment, boolean right)
	{
		return right ? segment.getRight() : segment.getLeft();
	}

	/**
	 * One run, its segments in order (see runs), on the left (hand 0) or right (hand
	 * 1). A run that is the whole lap, with three points or more, is a closed spline
	 * through its points (closedOutline); with fewer it starts and ends at the first
	 * segment's outer corner, going on smoothly there.
	 */
	private static void run(TrackContext trackContext, SegmentVector segments, List<Integer> order, int hand)
	{
		RunOutline made = outline(segments, order, hand);
		boolean right = hand == 1;
		List<double[]> inner = made.inner;
		List<int[]> where = made.where;
		List<double[]> outline = made.outline;
		double[] outlineLengths = SplineEdge.lengths(outline);

		// each step end's place along the outline, and its outer corner there with
		// the outline's direction
		double[] inLine = inLine(segments, where, hand, inner, outline, outlineLengths);
		boolean[] pinned = pinned(segments, where, hand, inner, outline, outlineLengths, inLine);
		double[] along = pair(inner, outline, outlineLengths, inLine);
		// a point on a segment end's line across is the side's corner there (in order
		// with the step ends beside it)
		for (int k = 1; k + 1 < along.length; k++)
			if (pinned[k])
				along[k] = Math.max(along[k - 1], Math.min(along[k + 1], inLine[k]));
		double[][] outer = new double[inner.size()][];
		for (int k = 0; k < inner.size(); k++)
			outer[k] = SplineEdge.at(outline, outlineLengths, along[k]);

		// the corners, and the barrier outside the outline, on the side of it away from
		// the track: the outline runs the track's way, so that's its left on the left
		// and its right on the right (not found from where the side starts: a side
		// that starts with no width gives no way to tell there)
		double outSign = right ? -1 : 1;
		for (int k = 0; k < where.size(); k++)
		{
			Segment segment = segments.get(where.get(k)[0]);
			int stride = segment.getPoints().length / segment.nbSteps;
			int o = where.get(k)[1] * stride;
			double barrier = barrierWidth(segment, right, trackContext);
			set(segment.getPoints()[o + SIDE_OUTER_START[hand]], outer[k], 0);
			set(segment.getPoints()[o + SIDE_OUTER_END[hand]], outer[k + 1], 0);
			set(segment.getPoints()[o + BARRIER_INNER_START[hand]], outer[k], 0);
			set(segment.getPoints()[o + BARRIER_INNER_END[hand]], outer[k + 1], 0);
			set(segment.getPoints()[o + BARRIER_OUTER_START[hand]], outer[k], barrier * outSign);
			set(segment.getPoints()[o + BARRIER_OUTER_END[hand]], outer[k + 1], barrier * outSign);
		}

		// each segment's part of the outline, in its start frame, for saving
		int k = 0;
		for (int s : order)
		{
			Segment segment = segments.get(s);
			double from = along[k];
			k += segment.nbSteps;
			double to = along[k];
			List<double[]> part = new ArrayList<double[]>();
			part.add(toLocal(segment, right, SplineEdge.at(outline, outlineLengths, from)));
			for (int p = 0; p < outline.size(); p++)
				if (outlineLengths[p] > from && outlineLengths[p] < to)
					part.add(toLocal(segment, right, outline.get(p)));
			part.add(toLocal(segment, right, SplineEdge.at(outline, outlineLengths, to)));
			side(segment, right).setSideOutline(part);
		}
	}

	/** a run's spline: the border's outer edge at its step ends, which segment and step each is, and its outline */
	static final class RunOutline
	{
		List<double[]>	inner;
		List<int[]>		where;
		List<double[]>	outline;
	}

	/** @return a run's spline through its points (see run): what's quick to work out, for showing it while it's dragged */
	static RunOutline outline(SegmentVector segments, List<Integer> order, int hand)
	{
		boolean right = hand == 1;

		int first = order.get(0), last = order.get(order.size() - 1);
		int count = segments.size();
		boolean lap = order.size() == count;
		// the border's outer edge at each step end, and which segment and step each is
		List<double[]> inner = new ArrayList<double[]>();
		List<int[]> where = new ArrayList<int[]>();
		for (int s : order)
		{
			Segment segment = segments.get(s);
			int stride = segment.getPoints().length / segment.nbSteps;
			for (int step = 0; step < segment.nbSteps; step++)
			{
				inner.add(xy(segment.getPoints()[step * stride + SIDE_INNER_START[hand]]));
				where.add(new int[] { s, step });
			}
		}
		Segment lastSegment = segments.get(last);
		int lastStride = lastSegment.getPoints().length / lastSegment.nbSteps;
		inner.add(xy(lastSegment.getPoints()[(lastSegment.nbSteps - 1) * lastStride + SIDE_INNER_END[hand]]));

		// the spline: the outer corners where the run starts and ends (from the side
		// widths), and each segment's points between them, from its start frame
		Segment firstSegment = segments.get(first);
		double[] start = xy(firstSegment.getPoints()[SIDE_OUTER_START[hand]]);
		double[] end = xy(lastSegment.getPoints()[(lastSegment.nbSteps - 1) * lastStride + SIDE_OUTER_END[hand]]);
		List<double[]> points = new ArrayList<double[]>();
		List<Boolean> corners = new ArrayList<Boolean>();
		points.add(start);
		corners.add(false);
		for (int s : order)
		{
			Segment segment = segments.get(s);
			for (double[] p : side(segment, right).getSidePoints())
			{
				points.add(toGlobal(segment, right, p[0], p[1]));
				corners.add(p.length > 2 && p[2] != 0);
			}
		}
		points.add(end);
		corners.add(false);
		boolean[] corner = new boolean[corners.size()];
		for (int k = 0; k < corner.length; k++)
			corner[k] = corners.get(k);

		// the directions it goes on from: the outer edges before and after the run (the
		// segments before and after it, round the loop), or the border's edge where
		// there is none. A lap goes on from its end into its start: both ways the
		// same, from its last point to its first, as through any other point.
		double[] startDirection, endDirection;
		if (lap)
		{
			startDirection = points.size() > 2 && SplineEdge.distance(points.get(points.size() - 2), points.get(1)) > 1e-9
				? direction(points.get(points.size() - 2), points.get(1)) : null;
			if (startDirection == null)
				startDirection = direction(inner.get(0), inner.get(1));
			endDirection = startDirection;
		}
		else
		{
			startDirection = edgeDirection(segments, (first - 1 + count) % count, hand, true);
			if (startDirection == null)
				startDirection = direction(inner.get(0), inner.get(1));
			endDirection = edgeDirection(segments, (last + 1) % count, hand, false);
			if (endDirection == null)
				endDirection = direction(inner.get(inner.size() - 2), inner.get(inner.size() - 1));
		}

		List<double[]> outline = lap ? closedOutline(points, corner, inner.get(0)) : null;
		if (outline == null)
			outline = SplineEdge.flatten(points, corner, startDirection, endDirection);
		RunOutline made = new RunOutline();
		made.inner = inner;
		made.where = where;
		made.outline = outline;
		return made;
	}

	/**
	 * @return the spline of the run segment's side on this hand is in, on the map, as
	 *         its points are now, or null when the side isn't a spline: quick, for
	 *         showing while a point is dragged (apply builds the sides from it)
	 */
	public static List<double[]> preview(TrackContext trackContext, Segment segment, boolean right)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int index = segments.indexOf(segment);
		if (index < 0 || !trackContext.getVariableBorderWidth())
			return null;
		for (List<Integer> order : runs(segments, right))
			if (order.contains(index))
				return outline(segments, order, right ? 1 : 0).outline;
		return null;
	}

	/**
	 * A lap's outline: a closed spline through the points only, not the side's
	 * corner from its width at the start line (it would put a dent there), going on
	 * from the last point into the first as through any other. It starts and ends
	 * at its place nearest the border's edge where the lap starts.
	 *
	 * @param points the run's points: the start corner, the segments', the end corner
	 * @return null when there aren't three different points: the lap then starts and
	 *         ends at the first segment's corner
	 */
	static List<double[]> closedOutline(List<double[]> points, boolean[] corner, double[] lapStart)
	{
		// the points without the corners, any given twice in a row left out once, and
		// without a last on the first (the loop closes there anyway)
		List<Boolean> kept = new ArrayList<Boolean>();
		List<double[]> ring = SplineEdge.withoutRepeats(points.subList(1, points.size() - 1),
			java.util.Arrays.copyOfRange(corner, 1, corner.length - 1), kept);
		if (ring.size() > 1 && SplineEdge.distance(ring.get(ring.size() - 1), ring.get(0)) <= SplineEdge.SAME_POINT)
		{
			kept.set(0, kept.get(0) || kept.get(kept.size() - 1));
			ring.remove(ring.size() - 1);
			kept.remove(kept.size() - 1);
		}
		int n = ring.size();
		if (n < 3)
			return null;
		List<double[]> loop = new ArrayList<double[]>(ring);
		loop.add(ring.get(0));
		boolean[] loopCorner = new boolean[n + 1];
		for (int k = 0; k < n; k++)
			loopCorner[k] = kept.get(k);
		loopCorner[n] = kept.get(0);
		// through the first point from the last point towards the second
		double[] through = direction(ring.get(n - 1), ring.get(1));
		List<double[]> closed = SplineEdge.flatten(loop, loopCorner, through, through);
		// the place nearest the lap's start, on the piece it is on
		int best = 0;
		double bestDistance = Double.MAX_VALUE;
		double[] bestPoint = closed.get(0);
		for (int k = 0; k + 1 < closed.size(); k++)
		{
			double[] a = closed.get(k), b = closed.get(k + 1);
			double dx = b[0] - a[0], dy = b[1] - a[1], lg = dx * dx + dy * dy;
			double t = lg > 0 ? Math.max(0, Math.min(1, ((lapStart[0] - a[0]) * dx + (lapStart[1] - a[1]) * dy) / lg)) : 0;
			double[] q = { a[0] + dx * t, a[1] + dy * t };
			double d = squared(q, lapStart);
			if (d < bestDistance)
			{
				bestDistance = d;
				best = k;
				bestPoint = q;
			}
		}
		// round from there, the closing point (the first again) left out once
		List<double[]> outline = new ArrayList<double[]>();
		outline.add(bestPoint);
		int last = closed.size() - 1;
		for (int k = best + 1; k < last; k++)
			outline.add(closed.get(k));
		for (int k = 0; k <= best; k++)
			outline.add(closed.get(k));
		outline.add(bestPoint);
		return outline;
	}

	/** how far apart the places along the outline a step end can be paired with are, m */
	private static final double	PAIR_SPACING	= 0.5;
	/** the most places along the outline pairing looks at (a long run's are spaced further apart) */
	private static final int	MAX_PLACES		= 2000;
	/** the most outline one step can have, m: its wall is straight from corner to corner */
	private static final double	MAX_GAP			= 50;

	/**
	 * Pairs each step end on the border's edge with a place along the outline, the
	 * first with its start and the last with its end, in order (so the lines across
	 * never cross each other where the two lines go the same way), as a zipper does:
	 * of all such pairings, the one with the least sum of the lines across' lengths
	 * squared and of the lengths of outline between neighbouring places squared. The
	 * first keeps the lines across short; the second shares the outline out evenly
	 * between the steps, so where a short stretch of the border's edge faces a long
	 * stretch of outline (the inside of a hairpin, whose edge can be nearly a point),
	 * its steps fan out over all of it rather than all reaching for its nearest point.
	 * Worked out by dynamic programming over places PAIR_SPACING apart.
	 * <p>
	 * A step end with an in-line place (see inLine) is paired with it, where the
	 * pairing can be in order and uncrossed: a large cost (IN_LINE_WEIGHT) for being
	 * away from it outweighs the rest, so the side's steps go on from the track's
	 * wherever they can, and turn away from them only where they have to.
	 *
	 * @param inLine each step end's in-line place along the outline, NaN for none; or null
	 * @return each step end's length along the outline
	 */
	static double[] pair(List<double[]> inner, List<double[]> outline, double[] outlineLengths, double[] inLine)
	{
		double[] shared = inLine == null ? null : between(inner, inLine);
		double[] along = pair(inner, outline, outlineLengths, true, inLine, shared);
		// no way without crossing (the outline doubles back): the least cost
		if (along == null)
			along = pair(inner, outline, outlineLengths, false, inLine, shared);
		// exactly in line where the places it was paired with are as near as they can be
		if (inLine != null)
			for (int k = 1; k + 1 < along.length; k++)
				if (!Double.isNaN(inLine[k]) && Math.abs(along[k] - inLine[k]) <= PAIR_SPACING && inLine[k] >= along[k - 1]
					&& inLine[k] <= along[k + 1])
					along[k] = inLine[k];
		return along;
	}

	/** how much being a meter from its share of the outline (see between) costs a step end with no in-line place */
	private static final double	SHARED_WEIGHT	= 20;

	/** the least outline between in-line step ends, for the border's edge between them */
	private static final double	MIN_SQUEEZE		= 0.5;

	/** how much more being a meter from its in-line place costs a step end than its line across being a meter longer */
	private static final double	IN_LINE_WEIGHT	= 1000;

	/**
	 * @return each step end's in-line place: how far along the outline the track's
	 *         line across there, carried on out past the border's edge, first meets
	 *         it. NaN where it doesn't, or where the places aren't in order along
	 *         the outline (the inside of a bend narrower than the side is wide,
	 *         where the lines across cross before they get there): of those in
	 *         order, the most are kept. The run's first and last step ends are at
	 *         the outline's ends.
	 */
	static double[] inLine(SegmentVector segments, List<int[]> where, int hand, List<double[]> inner, List<double[]> outline,
		double[] outlineLengths)
	{
		int n = inner.size();
		// where each line across meets the outline
		List<double[]> items = new ArrayList<double[]>();
		for (int k = 1; k + 1 < n; k++)
		{
			int[] at = where.get(k);
			Segment segment = segments.get(at[0]);
			Point3D[] p = segment.getPoints();
			int o = at[1] * (p.length / segment.nbSteps);
			Point3D left = p[o + Segment.TRACK_START_LEFT], right = p[o + Segment.TRACK_START_RIGHT];
			// out from the track on this hand
			double dx = hand == 1 ? right.x - left.x : left.x - right.x, dy = hand == 1 ? right.y - left.y : left.y - right.y;
			double length = Math.hypot(dx, dy);
			if (length < 1e-9)
				continue;
			// the first place it meets it: a later one, where the outline comes back
			// alongside (the middle of an infield, along and back), is another step's
			double hit = rayHit(inner.get(k), dx / length, dy / length, outline, outlineLengths);
			if (!Double.isNaN(hit))
				items.add(new double[] { k, hit });
		}
		// the most step ends in order along the outline, one place each (longest
		// increasing subsequence)
		int m = items.size();
		int[] tail = new int[m], previous = new int[m];
		int count = 0;
		for (int i = 0; i < m; i++)
		{
			double value = items.get(i)[1];
			int lo = 0, hi = count;
			while (lo < hi)
			{
				int mid = (lo + hi) / 2;
				if (items.get(tail[mid])[1] < value)
					lo = mid + 1;
				else
					hi = mid;
			}
			previous[i] = lo > 0 ? tail[lo - 1] : -1;
			tail[lo] = i;
			if (lo == count)
				count++;
		}
		double[] ordered = new double[n];
		java.util.Arrays.fill(ordered, Double.NaN);
		for (int i = count > 0 ? tail[count - 1] : -1; i >= 0; i = previous[i])
			ordered[(int) items.get(i)[0]] = items.get(i)[1];
		ordered[0] = 0;
		ordered[n - 1] = outlineLengths[outlineLengths.length - 1];
		// and not squeezed: where lines across close in on one another going into a
		// tight bend, or coming out of it, the steps there are left room to fan out
		// over the outline
		double[] kept = new double[n];
		java.util.Arrays.fill(kept, Double.NaN);
		kept[0] = ordered[0];
		kept[n - 1] = ordered[n - 1];
		int last = 0;
		double edge = 0;
		for (int k = 1; k + 1 < n; k++)
		{
			edge += SplineEdge.distance(inner.get(k - 1), inner.get(k));
			if (!Double.isNaN(ordered[k]) && ordered[k] - kept[last] >= MIN_SQUEEZE * edge)
			{
				kept[k] = ordered[k];
				last = k;
				edge = 0;
			}
		}
		last = n - 1;
		edge = 0;
		for (int k = n - 2; k > 0; k--)
		{
			edge += SplineEdge.distance(inner.get(k), inner.get(k + 1));
			if (Double.isNaN(kept[k]))
				continue;
			if (kept[last] - kept[k] >= MIN_SQUEEZE * edge)
			{
				last = k;
				edge = 0;
			}
			else
				kept[k] = Double.NaN;
		}
		return kept;
	}

	/** how near a step end's line across a spline point is to be on it, m (see pinned) */
	private static final double	ON_LINE	= 0.02;

	/**
	 * Step ends whose line across a spline point is on (a width set where a
	 * segment starts or ends, EdgeSplines.pinWidth, or a corner dragged,
	 * EdgeSplines.setVertex): their in-line place is where
	 * the point is, kept whatever else is in order or squeezed, so the side's
	 * corner there is on it; in-line places out of order with it are dropped.
	 *
	 * @return which step ends have one
	 */
	static boolean[] pinned(SegmentVector segments, List<int[]> where, int hand, List<double[]> inner, List<double[]> outline,
		double[] outlineLengths, double[] inLine)
	{
		int n = inner.size();
		boolean[] pinned = new boolean[n];
		boolean right = hand == 1;
		for (int k = 1; k + 1 < n; k++)
		{
			int[] at = where.get(k);
			Segment segment = segments.get(at[0]);
			Point3D[] p = segment.getPoints();
			int o = at[1] * (p.length / segment.nbSteps);
			Point3D left = p[o + Segment.TRACK_START_LEFT], rightPoint = p[o + Segment.TRACK_START_RIGHT];
			double dx = right ? rightPoint.x - left.x : left.x - rightPoint.x, dy = right ? rightPoint.y - left.y : left.y - rightPoint.y;
			double length = Math.hypot(dx, dy);
			if (length < 1e-9)
				continue;
			dx /= length;
			dy /= length;
			// the points of the segment the step end starts, and where it's a segment's
			// start, of the one before (its end is there)
			List<double[]> near = new ArrayList<double[]>();
			for (double[] q : side(segment, right).getSidePoints())
				near.add(toGlobal(segment, right, q[0], q[1]));
			if (at[1] == 0 && k > 0)
			{
				Segment before = segments.get(where.get(k - 1)[0]);
				if (before != segment)
					for (double[] q : side(before, right).getSidePoints())
						near.add(toGlobal(before, right, q[0], q[1]));
			}
			double[] c = inner.get(k);
			for (double[] g : near)
			{
				double ox = g[0] - c[0], oy = g[1] - c[1];
				if (Math.abs(ox * dy - oy * dx) >= ON_LINE || ox * dx + oy * dy <= 0)
					continue;
				// where the outline, which goes through the point, is nearest it
				double best = Double.POSITIVE_INFINITY, place = Double.NaN;
				for (int i = 0; i + 1 < outline.size(); i++)
				{
					double[] a = outline.get(i), b = outline.get(i + 1);
					double ex = b[0] - a[0], ey = b[1] - a[1], lg = ex * ex + ey * ey;
					double t = lg > 0 ? Math.max(0, Math.min(1, ((g[0] - a[0]) * ex + (g[1] - a[1]) * ey) / lg)) : 0;
					double d = Math.hypot(a[0] + ex * t - g[0], a[1] + ey * t - g[1]);
					if (d < best)
					{
						best = d;
						place = outlineLengths[i] + t * (outlineLengths[i + 1] - outlineLengths[i]);
					}
				}
				if (Double.isNaN(place) || best > ON_LINE)
					continue;
				inLine[k] = place;
				pinned[k] = true;
				break;
			}
		}
		// the others in order with them
		for (int k = 1; k + 1 < n; k++)
		{
			if (!pinned[k])
				continue;
			for (int j = 1; j + 1 < n; j++)
				if (j != k && !Double.isNaN(inLine[j]) && (j < k ? inLine[j] > inLine[k] : inLine[j] < inLine[k]) && !pinned[j])
					inLine[j] = Double.NaN;
		}
		return pinned;
	}

	/**
	 * @return the places step ends between in-line ones (see inLine) are drawn to:
	 *         the outline between those shared out among them by how far along the
	 *         border's edge each is, so they fan out over it evenly; NaN for the in-line
	 *         ones
	 */
	static double[] between(List<double[]> inner, double[] inLine)
	{
		int n = inner.size();
		double[] shared = new double[n];
		java.util.Arrays.fill(shared, Double.NaN);
		int a = 0;
		for (int b = 1; b < n; b++)
		{
			if (Double.isNaN(inLine[b]))
				continue;
			if (b - a > 1)
			{
				double[] edge = new double[b - a + 1];
				for (int k = a + 1; k <= b; k++)
					edge[k - a] = edge[k - a - 1] + SplineEdge.distance(inner.get(k - 1), inner.get(k));
				for (int k = a + 1; k < b; k++)
					shared[k] = inLine[a] + (inLine[b] - inLine[a]) * (edge[b - a] > 0 ? edge[k - a] / edge[b - a] : (double) (k - a) / (b - a));
			}
			a = b;
		}
		return shared;
	}

	/** @return how far along the outline a ray from p going (dx, dy) first meets it, or NaN */
	private static double rayHit(double[] p, double dx, double dy, List<double[]> outline, double[] outlineLengths)
	{
		double bestS = Double.POSITIVE_INFINITY, bestAlong = Double.NaN;
		for (int i = 0; i + 1 < outline.size(); i++)
		{
			double[] a = outline.get(i), b = outline.get(i + 1);
			double ex = b[0] - a[0], ey = b[1] - a[1];
			double denominator = dx * ey - dy * ex;
			if (Math.abs(denominator) < 1e-12)
				continue;
			double wx = a[0] - p[0], wy = a[1] - p[1];
			// p + s (dx, dy) = a + u (b - a)
			double s = (wx * ey - wy * ex) / denominator, u = (wx * dy - wy * dx) / denominator;
			if (s > 1e-6 && s < bestS && u >= 0 && u <= 1)
			{
				bestS = s;
				bestAlong = outlineLengths[i] + u * (outlineLengths[i + 1] - outlineLengths[i]);
			}
		}
		return bestAlong;
	}

	/**
	 * @param uncrossed whether one step's line across may not cross the one before
	 *            it: in order along both lines isn't enough where the border's edge
	 *            turns sharply (the inside of a bend narrower than the side is
	 *            wide), as long lines from it to near the same place tip over each
	 *            other
	 * @return each step end's length along the outline, or null when uncrossed and
	 *         there's no way
	 */
	private static double[] pair(List<double[]> inner, List<double[]> outline, double[] outlineLengths, boolean uncrossed,
		double[] inLine, double[] shared)
	{
		int n = inner.size();
		double total = outlineLengths[outlineLengths.length - 1];
		int m = (int) Math.max(n, Math.min(MAX_PLACES, Math.ceil(total / PAIR_SPACING) + 1));
		double[] place = new double[m];
		double[][] point = new double[m][];
		for (int j = 0; j < m; j++)
		{
			place[j] = total * j / (m - 1);
			point[j] = SplineEdge.at(outline, outlineLengths, place[j]);
		}
		// cost[j]: the least cost of the steps so far with the last at place j; from[k][j]
		// the place the step before it had
		double[] cost = new double[m], next = new double[m];
		int[][] from = new int[n][m];
		java.util.Arrays.fill(cost, Double.POSITIVE_INFINITY);
		cost[0] = squared(inner.get(0), point[0]);
		int window = (int) Math.ceil(MAX_GAP / (total / (m - 1)));
		for (int k = 1; k < n; k++)
		{
			double[] p = inner.get(k), before = inner.get(k - 1);
			// the last step end is at the outline's end
			int lowest = k == n - 1 ? m - 1 : 0;
			java.util.Arrays.fill(next, Double.POSITIVE_INFINITY);
			for (int j = lowest; j < m; j++)
			{
				double best = Double.POSITIVE_INFINITY;
				int bestFrom = -1;
				for (int i = Math.max(0, j - window); i <= j; i++)
				{
					if (cost[i] == Double.POSITIVE_INFINITY)
						continue;
					double gap = place[j] - place[i];
					double c = cost[i] + gap * gap;
					if (c < best)
					{
						best = c;
						bestFrom = i;
					}
				}
				// mostly the best doesn't cross: only then are the others looked at again
				if (uncrossed && bestFrom >= 0 && SplineEdge.crosses(before, point[bestFrom], p, point[j]))
				{
					best = Double.POSITIVE_INFINITY;
					bestFrom = -1;
					for (int i = Math.max(0, j - window); i <= j; i++)
					{
						if (cost[i] == Double.POSITIVE_INFINITY)
							continue;
						double gap = place[j] - place[i];
						double c = cost[i] + gap * gap;
						if (c < best && !SplineEdge.crosses(before, point[i], p, point[j]))
						{
							best = c;
							bestFrom = i;
						}
					}
				}
				if (bestFrom >= 0)
				{
					double away = inLine == null || Double.isNaN(inLine[k]) ? 0 : place[j] - inLine[k];
					double off = shared == null || Double.isNaN(shared[k]) ? 0 : place[j] - shared[k];
					next[j] = best + squared(p, point[j]) + IN_LINE_WEIGHT * away * away + SHARED_WEIGHT * off * off;
					from[k][j] = bestFrom;
				}
			}
			double[] swap = cost;
			cost = next;
			next = swap;
		}
		double[] along = new double[n];
		// steps too few for the outline (more than MAX_GAP each): shared out evenly
		if (cost[m - 1] == Double.POSITIVE_INFINITY)
		{
			if (uncrossed)
				return null;
			for (int k = 0; k < n; k++)
				along[k] = total * k / (n - 1);
			return along;
		}
		int j = m - 1;
		for (int k = n - 1; k >= 0; k--)
		{
			along[k] = place[j];
			if (k > 0)
				j = from[k][j];
		}
		return along;
	}

	private static double squared(double[] a, double[] b)
	{
		double dx = b[0] - a[0], dy = b[1] - a[1];
		return dx * dx + dy * dy;
	}

	/** @return the outer edge's direction where segment s's side ends (atEnd) or starts, or null */
	private static double[] edgeDirection(SegmentVector segments, int s, int hand, boolean atEnd)
	{
		if (s < 0 || s >= segments.size())
			return null;
		Segment segment = segments.get(s);
		if (segment.getPoints() == null || segment.nbSteps <= 0)
			return null;
		int stride = segment.getPoints().length / segment.nbSteps;
		int o = (atEnd ? segment.nbSteps - 1 : 0) * stride;
		double[] a = xy(segment.getPoints()[o + SIDE_OUTER_START[hand]]), b = xy(segment.getPoints()[o + SIDE_OUTER_END[hand]]);
		return SplineEdge.distance(a, b) > 1e-9 ? direction(a, b) : null;
	}

	private static double barrierWidth(Segment segment, boolean right, TrackContext trackContext)
	{
		double width = GameSides.of(segment, right, trackContext).barrierWidth;
		return Double.isNaN(width) ? 0 : width;
	}

	/** Sets point to p (x, y, dx, dy), moved by outward to the left of the outline (to the right when negative). */
	private static void set(Point3D point, double[] p, double outward)
	{
		double nx = -p[3], ny = p[2];
		point.x = p[0] + nx * outward;
		point.y = p[1] + ny * outward;
	}

	/** @return a point from the segment's start frame: x along its start direction, y out from the track on this side */
	static double[] toGlobal(Segment segment, boolean right, double x, double y)
	{
		double a = segment.startTrackAlpha, cos = Math.cos(a), sin = Math.sin(a);
		double out = right ? -y : y;
		return new double[] { segment.startTrackCenter.x + x * cos - out * sin, segment.startTrackCenter.y + x * sin + out * cos };
	}

	/** @return p in the segment's start frame (see toGlobal) */
	static double[] toLocal(Segment segment, boolean right, double[] p)
	{
		double a = segment.startTrackAlpha, cos = Math.cos(a), sin = Math.sin(a);
		double dx = p[0] - segment.startTrackCenter.x, dy = p[1] - segment.startTrackCenter.y;
		double x = dx * cos + dy * sin, out = -dx * sin + dy * cos;
		return new double[] { x, right ? -out : out };
	}

	private static double[] xy(Point3D p)
	{
		return new double[] { p.x, p.y };
	}

	private static double[] direction(double[] a, double[] b)
	{
		double d = SplineEdge.distance(a, b);
		return d > 0 ? new double[] { (b[0] - a[0]) / d, (b[1] - a[1]) / d } : new double[] { 1, 0 };
	}
}
