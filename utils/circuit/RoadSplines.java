/*
 *   RoadSplines.java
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
 * CSR, experimental: road edges that are splines (Segment.roadShapeLeft). The
 * segments in a row whose road edge on one hand is a spline make a run; its spline
 * goes from the road's edge where the run starts (its half width there), through
 * each segment's points, to the road's edge where it ends, going the center line's
 * way at both. Where two of the run's segments meet, the half width is where the
 * spline crosses the line across the track there: the track is built from half
 * widths, as ever, changing evenly along each segment, so the shorter the
 * segments the closer the road's edge follows the spline. The run's ends keep the
 * half widths they have, which the segments before and after it share.
 */
public final class RoadSplines
{
	/** the narrowest a half width may be made, m */
	public static final double	MIN_HALF	= 1;
	/** how far out from the center line a spline is looked for, m */
	private static final double	REACH		= 200;

	private RoadSplines()
	{
	}

	/**
	 * Sets the half widths where each run's segments meet from its spline, after
	 * every segment's calcShape (it needs their start frames, which the widths
	 * don't change), and keeps the spline for the 2D view. Only with variable track
	 * width on (TrackContext.getVariableTrackWidth).
	 *
	 * @return whether a half width changed: the segments then need calcShape again
	 */
	public static boolean apply(TrackContext trackContext)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		for (Segment s : segments)
		{
			s.setRoadOutline(false, null);
			s.setRoadOutline(true, null);
		}
		if (!trackContext.getVariableTrackWidth())
			return false;
		boolean changed = false;
		for (int hand = 0; hand < 2; hand++)
			for (List<Integer> order : runs(segments, hand == 1))
				changed |= run(trackContext, segments, order, hand == 1);
		return changed;
	}

	/**
	 * @return the spline of the run segment's road edge on this hand is in, on the
	 *         map, as its points are now, or null: quick, for showing while a point
	 *         is dragged
	 */
	public static List<double[]> preview(TrackContext trackContext, Segment segment, boolean right)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int index = segments.indexOf(segment);
		if (index < 0 || !trackContext.getVariableTrackWidth())
			return null;
		for (List<Integer> order : runs(segments, right))
			if (order.contains(index))
				return outline(trackContext, segments, order, right);
		return null;
	}

	/** @return the runs of road edge splines on a hand, each its segments in order, round the loop */
	static List<List<Integer>> runs(SegmentVector segments, boolean right)
	{
		int count = segments.size();
		List<List<Integer>> runs = new ArrayList<List<Integer>>();
		int notSpline = -1;
		for (int i = 0; i < count && notSpline < 0; i++)
			if (!segments.get(i).isRoadSpline(right))
				notSpline = i;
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
		List<Integer> current = null;
		for (int n = 1; n <= count; n++)
		{
			int i = (notSpline + n) % count;
			if (segments.get(i).isRoadSpline(right))
			{
				if (current == null)
					runs.add(current = new ArrayList<Integer>());
				current.add(i);
			}
			else
				current = null;
		}
		return runs;
	}

	/** one run: its spline, and the half widths where its segments meet */
	private static boolean run(TrackContext trackContext, SegmentVector segments, List<Integer> order, boolean right)
	{
		List<double[]> outline = outline(trackContext, segments, order, right);
		if (outline == null)
			return false;
		Segment first = segments.get(order.get(0)), last = segments.get(order.get(order.size() - 1));
		first.setRoadOutline(right, outline);
		// the ends keep the widths they have: set, so a change inside the run doesn't
		// go on past it (an end width not set is the start width)
		boolean changed = false;
		double[] firstWidths = first.getValidMainWidths(trackContext), lastWidths = last.getValidMainWidths(trackContext);
		changed |= setStart(first, right, firstWidths[right ? 1 : 0]);
		changed |= setEnd(last, right, lastWidths[right ? 3 : 2]);
		for (int k = 0; k + 1 < order.size(); k++)
		{
			Segment before = segments.get(order.get(k)), after = segments.get(order.get(k + 1));
			double w = crossing(outline, after, right);
			if (Double.isNaN(w))
				continue;
			w = Math.max(MIN_HALF, Math.round(w * 100) / 100.0);
			changed |= setEnd(before, right, w);
			changed |= setStart(after, right, w);
		}
		return changed;
	}

	/** @return a run's spline on the map: from the road's edge at its start, through its points, to its edge at its end */
	private static List<double[]> outline(TrackContext trackContext, SegmentVector segments, List<Integer> order, boolean right)
	{
		int count = segments.size();
		Segment first = segments.get(order.get(0)), last = segments.get(order.get(order.size() - 1));
		Segment after = segments.get((order.get(order.size() - 1) + 1) % count);
		if (first.startTrackCenter == null || after.startTrackCenter == null)
			return null;
		double startWidth = first.getValidMainWidths(trackContext)[right ? 1 : 0];
		double endWidth = last.getValidMainWidths(trackContext)[right ? 3 : 2];
		List<double[]> points = new ArrayList<double[]>();
		List<Boolean> corners = new ArrayList<Boolean>();
		points.add(across(first, right, startWidth));
		corners.add(false);
		for (int s : order)
		{
			Segment segment = segments.get(s);
			for (double[] p : segment.getRoadPoints(right))
			{
				points.add(SplineSides.toGlobal(segment, right, p[0], p[1]));
				corners.add(p.length > 2 && p[2] != 0);
			}
		}
		points.add(across(after, right, endWidth));
		corners.add(false);
		boolean[] corner = new boolean[corners.size()];
		for (int k = 0; k < corner.length; k++)
			corner[k] = corners.get(k);
		double[] startDirection = { Math.cos(first.startTrackAlpha), Math.sin(first.startTrackAlpha) };
		double[] endDirection = { Math.cos(after.startTrackAlpha), Math.sin(after.startTrackAlpha) };
		return SplineEdge.flatten(points, corner, startDirection, endDirection);
	}

	/** @return the place width out from the center line where segment starts, on a hand */
	static double[] across(Segment segment, boolean right, double width)
	{
		return SplineSides.toGlobal(segment, right, 0, width);
	}

	/** @return how far out from where segment starts, square to the track, the spline crosses, or NaN */
	private static double crossing(List<double[]> outline, Segment segment, boolean right)
	{
		double[] c = { segment.startTrackCenter.x, segment.startTrackCenter.y };
		double[] out = SplineSides.toGlobal(segment, right, 0, 1);
		double nx = out[0] - c[0], ny = out[1] - c[1];
		double best = Double.NaN;
		for (int k = 0; k + 1 < outline.size(); k++)
		{
			double[] a = outline.get(k), b = outline.get(k + 1);
			// c + t n = a + u (b - a)
			double ex = b[0] - a[0], ey = b[1] - a[1];
			double det = nx * -ey - ny * -ex;
			if (Math.abs(det) < 1e-12)
				continue;
			double dx = a[0] - c[0], dy = a[1] - c[1];
			double t = (dx * -ey - dy * -ex) / det, u = (nx * dy - ny * dx) / det;
			if (u < -1e-9 || u > 1 + 1e-9 || t <= 0 || t > REACH)
				continue;
			if (Double.isNaN(best) || t < best)
				best = t;
		}
		return best;
	}

	private static boolean setStart(Segment segment, boolean right, double w)
	{
		double now = right ? segment.getWidthStartRight() : segment.getWidthStartLeft();
		if (!Double.isNaN(now) && Math.abs(now - w) < 1e-6)
			return false;
		if (right)
			segment.setWidthStartRight(w);
		else
			segment.setWidthStartLeft(w);
		return true;
	}

	private static boolean setEnd(Segment segment, boolean right, double w)
	{
		double now = right ? segment.getWidthEndRight() : segment.getWidthEndLeft();
		if (!Double.isNaN(now) && Math.abs(now - w) < 1e-6)
			return false;
		if (right)
			segment.setWidthEndRight(w);
		else
			segment.setWidthEndLeft(w);
		return true;
	}
}
