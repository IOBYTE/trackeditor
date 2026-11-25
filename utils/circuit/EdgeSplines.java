/*
 *   EdgeSplines.java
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
 * CSR, experimental: editing spline edges in the 2D view's Edit edges mode, where
 * points are where they are on the map: spline sides' outer edges (SplineSides)
 * and road edges (RoadSplines). An edge's points are in its segment's start frame
 * and in order along the track; a point moved past its segment's end goes to the
 * segment it's alongside now. A side's point isn't let inside the border's outer
 * edge, and a road edge's isn't let nearer the center line than
 * RoadSplines.MIN_HALF.
 */
public final class EdgeSplines
{
	/** how far apart points are put when an edge is made a spline, m */
	public static final double	SEED_SPACING	= 15;
	/** how near the border's outer edge a side's point may be, m */
	public static final double	MIN_OUT			= 0.3;

	private EdgeSplines()
	{
	}

	/** a spline point, where it is on the map */
	public static final class Handle
	{
		public final Segment	segment;
		public final boolean	right;
		/** a road edge's point, not a side's */
		public final boolean	road;
		/** its place in the edge's points */
		public final int		index;
		public final double		x, y;
		public final boolean	corner;

		Handle(Segment segment, boolean right, boolean road, int index, double x, double y, boolean corner)
		{
			this.segment = segment;
			this.right = right;
			this.road = road;
			this.index = index;
			this.x = x;
			this.y = y;
			this.corner = corner;
		}
	}

	/** an edge on the map: a side's outer edge or the road's; its spline when it is one, its corners when not */
	public static final class Edge
	{
		/** the segment (for a road edge spline, the first of its run) */
		public final Segment	segment;
		public final boolean	right;
		public final boolean	road;
		public final boolean	spline;
		public final double[][]	points;

		Edge(Segment segment, boolean right, boolean road, boolean spline, double[][] points)
		{
			this.segment = segment;
			this.right = right;
			this.road = road;
			this.spline = spline;
			this.points = points;
		}
	}

	/** @return an edge's points: the side's or the road's */
	static List<double[]> points(Segment segment, boolean right, boolean road)
	{
		return road ? segment.getRoadPoints(right) : SplineSides.side(segment, right).getSidePoints();
	}

	/** @return whether an edge is a spline */
	public static boolean isSpline(Segment segment, boolean right, boolean road)
	{
		return road ? segment.isRoadSpline(right) : SplineSides.side(segment, right).isSplineSide();
	}

	/** @return every spline edge's points, where they are on the map */
	public static List<Handle> handles(TrackContext trackContext)
	{
		List<Handle> handles = new ArrayList<Handle>();
		for (Segment segment : trackContext.getTrackData().getSegments())
			for (int kind = 0; kind < 2; kind++)
				for (int hand = 0; hand < 2; hand++)
				{
					boolean right = hand == 1, road = kind == 1;
					if (!isSpline(segment, right, road))
						continue;
					List<double[]> points = points(segment, right, road);
					for (int k = 0; k < points.size(); k++)
					{
						double[] p = points.get(k);
						double[] g = SplineSides.toGlobal(segment, right, p[0], p[1]);
						handles.add(new Handle(segment, right, road, k, g[0], g[1], p.length > 2 && p[2] != 0));
					}
				}
		return handles;
	}

	/** @return every edge on the map: each segment's sides' outer edges and road edges, and the road edge splines */
	public static List<Edge> edges(TrackContext trackContext)
	{
		List<Edge> edges = new ArrayList<Edge>();
		for (Segment segment : trackContext.getTrackData().getSegments())
		{
			if (!hasSteps(segment))
				continue;
			int stride = segment.getPoints().length / segment.nbSteps;
			for (int hand = 0; hand < 2; hand++)
			{
				boolean right = hand == 1;
				// the side's outer edge
				SegmentSide side = SplineSides.side(segment, right);
				List<double[]> outline = side.isSplineSide() ? side.getSideOutline() : null;
				double[][] points;
				if (outline != null && outline.size() >= 2)
				{
					points = new double[outline.size()][];
					for (int k = 0; k < points.length; k++)
						points[k] = SplineSides.toGlobal(segment, right, outline.get(k)[0], outline.get(k)[1]);
				}
				else
					points = corners(segment, stride, outerStart(right), outerEnd(right));
				edges.add(new Edge(segment, right, false, side.isSplineSide(), points));
				// the road's edge: its run's spline, kept with the run's first segment, or its corners
				List<double[]> road = segment.getRoadOutline(right);
				if (road != null && road.size() >= 2)
					edges.add(new Edge(segment, right, true, true, road.toArray(new double[road.size()][])));
				if (!segment.isRoadSpline(right))
					edges.add(new Edge(segment, right, true, false, corners(segment, stride, roadStart(right), roadEnd(right))));
			}
		}
		return edges;
	}

	/** @return a segment's corners at each step's start and the last one's end */
	private static double[][] corners(Segment segment, int stride, int start, int end)
	{
		double[][] points = new double[segment.nbSteps + 1][];
		for (int step = 0; step < segment.nbSteps; step++)
			points[step] = xy(segment.getPoints()[step * stride + start]);
		points[segment.nbSteps] = xy(segment.getPoints()[(segment.nbSteps - 1) * stride + end]);
		return points;
	}

	/**
	 * Makes an edge a spline where it is now: points along it, about SEED_SPACING
	 * apart (one at least), from its corners as the segment has them, so it hardly
	 * moves. Points it already has (from before it was made an offset again) are
	 * kept.
	 */
	public static void makeSpline(Segment segment, boolean right, boolean road)
	{
		if (isSpline(segment, right, road))
			return;
		if (points(segment, right, road).isEmpty() && hasSteps(segment))
		{
			int steps = segment.nbSteps, stride = segment.getPoints().length / steps;
			int start = road ? roadStart(right) : outerStart(right), end = road ? roadEnd(right) : outerEnd(right);
			double length = segment instanceof Curve ? SegmentKind.length(segment) : segment.getLength();
			int count = (int) Math.max(1, Math.round(length / SEED_SPACING) - 1);
			List<double[]> points = new ArrayList<double[]>();
			int last = -1;
			for (int k = 1; k <= count; k++)
			{
				// the step end nearest k / (count + 1) of the way along, not the ends
				int step = (int) Math.round((double) k * steps / (count + 1));
				if (step <= 0 || step >= steps || step == last)
					continue;
				last = step;
				double[] local = SplineSides.toLocal(segment, right, xy(segment.getPoints()[step * stride + start]));
				points.add(new double[] { local[0], local[1], 0 });
			}
			if (points.isEmpty())
			{
				// a segment of one step: its middle, from its corners
				double[] a = xy(segment.getPoints()[start]), b = xy(segment.getPoints()[end]);
				double[] local = SplineSides.toLocal(segment, right, new double[] { (a[0] + b[0]) / 2, (a[1] + b[1]) / 2 });
				points.add(new double[] { local[0], local[1], 0 });
			}
			if (road)
				segment.setRoadPoints(right, points);
			else
				SplineSides.side(segment, right).setSidePoints(points);
		}
		if (road)
			segment.setRoadShape(right, "spline");
		else
			SplineSides.side(segment, right).setSideShape("spline");
	}

	/** Makes a spline edge an offset again (its widths); its points are kept, for if it's made a spline again. */
	public static void makeOffset(Segment segment, boolean right, boolean road)
	{
		if (road)
			segment.setRoadShape(right, null);
		else
			SplineSides.side(segment, right).setSideShape(null);
	}

	/**
	 * Moves a point to (x, y) on the map: not inside what it mustn't be, and to the
	 * segment it's alongside, in order along it.
	 *
	 * @return where it is now, to go on dragging it
	 */
	public static Handle move(TrackContext trackContext, Handle handle, double x, double y)
	{
		List<double[]> points = points(handle.segment, handle.right, handle.road);
		if (handle.index < 0 || handle.index >= points.size())
			return handle;
		points.remove(handle.index);
		// limited where it was, before it's found a segment: past a tight curve's center
		// it's past every segment's line across
		Place was = placeIn(trackContext, handle.segment, handle.right, handle.road, x, y);
		if (was != null)
		{
			double[] at = limit(was, handle.segment, handle.right, handle.road, x, y);
			x = at[0];
			y = at[1];
		}
		Segment home = rehome(trackContext, handle.segment, handle.right, handle.road, x, y);
		Handle moved = addTo(trackContext, home, handle.right, handle.road, x, y, handle.corner);
		return moved == null ? handle : moved;
	}

	/** @return the point added at (x, y) on the map, to the spline edge of this kind and hand it's alongside (near segment's run, if it can) */
	public static Handle add(TrackContext trackContext, Segment near, boolean right, boolean road, double x, double y, boolean corner)
	{
		Place nearest = place(trackContext, near, right, road, x, y);
		if (nearest == null)
			return null;
		double[] at = limit(nearest, nearest.segment, right, road, x, y);
		x = at[0];
		y = at[1];
		return addTo(trackContext, rehome(trackContext, nearest.segment, right, road, x, y), right, road, x, y, corner);
	}

	/**
	 * @return the segment of the run a point at (x, y) is alongside, from segment
	 *         on: while it's behind the line across the track where the segment
	 *         starts, the one before; while it's past where it ends, the one after.
	 *         Going a segment at a time, from where it was, so in a tight curve,
	 *         whose short segments' center lines all come near, it doesn't jump to a
	 *         segment it's merely nearer.
	 */
	static Segment rehome(TrackContext trackContext, Segment segment, boolean right, boolean road, double x, double y)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		List<Integer> run = runOf(segments, segment, right, road);
		int pos = run.indexOf(segments.indexOf(segment));
		if (pos < 0)
			return segment;
		int count = segments.size();
		for (int guard = 0; guard < run.size(); guard++)
		{
			int s = run.get(pos);
			if (pos > 0 && behind(segments.get(s), x, y))
				pos--;
			else if (pos + 1 < run.size() && !behind(segments.get((s + 1) % count), x, y))
				pos++;
			else
				break;
		}
		return segments.get(run.get(pos));
	}

	/** @return whether (x, y) is behind the line across the track where segment starts */
	private static boolean behind(Segment segment, double x, double y)
	{
		double a = segment.startTrackAlpha;
		return (x - segment.startTrackCenter.x) * Math.cos(a) + (y - segment.startTrackCenter.y) * Math.sin(a) < 0;
	}

	/**
	 * @return (x, y) out from the track far enough, and a road edge on the inside of
	 *         a curve no further out than the curve's center, measured from place
	 */
	private static double[] limit(Place place, Segment segment, boolean right, boolean road, double x, double y)
	{
		// out from the track far enough
		double least = road ? RoadSplines.MIN_HALF : MIN_OUT;
		double out = (x - place.qx) * place.nx + (y - place.qy) * place.ny;
		if (out < least)
		{
			x += (least - out) * place.nx;
			y += (least - out) * place.ny;
		}
		// a road edge on the inside of a curve no further out than its center: past
		// it the lines across the track cross, and where the edge is means nothing
		if (road && segment instanceof Curve && "lft".equals(segment.getType()) != right)
		{
			Curve curve = (Curve) segment;
			double most = Math.min(curve.getRadiusStart(), curve.getValidRadiusEnd()) - 1;
			out = (x - place.qx) * place.nx + (y - place.qy) * place.ny;
			if (most > least && out > most)
			{
				x -= (out - most) * place.nx;
				y -= (out - most) * place.ny;
			}
		}
		return new double[] { x, y };
	}

	/** @return the point added at (x, y) to segment's edge, in order along it, out from the track far enough */
	private static Handle addTo(TrackContext trackContext, Segment segment, boolean right, boolean road, double x, double y, boolean corner)
	{
		Place place = placeIn(trackContext, segment, right, road, x, y);
		if (place == null)
			return null;
		double[] limited = limit(place, segment, right, road, x, y);
		x = limited[0];
		y = limited[1];
		double[] local = SplineSides.toLocal(place.segment, right, new double[] { x, y });
		double[] point = { local[0], local[1], corner ? 1 : 0 };
		// in order along the segment
		List<double[]> points = points(place.segment, right, road);
		int at = 0;
		while (at < points.size())
		{
			double[] g = SplineSides.toGlobal(place.segment, right, points.get(at)[0], points.get(at)[1]);
			Place other = placeIn(trackContext, place.segment, right, road, g[0], g[1]);
			if (other != null && other.along > place.along)
				break;
			at++;
		}
		points.add(at, point);
		return new Handle(place.segment, right, road, at, x, y, corner);
	}

	/**
	 * Pulls a side's spline in towards the border's outer edge: each of its points
	 * to factor of how far out it is, and its widths (which place the outline's ends
	 * where a run starts or ends) the same, none nearer than MIN_OUT. Points keep
	 * how far along they are.
	 *
	 * @return whether anything moved
	 */
	public static boolean pullIn(TrackContext trackContext, Segment segment, boolean right, double factor)
	{
		boolean moved = false;
		if (isSpline(segment, right, false) && hasSteps(segment))
		{
			List<double[]> points = points(segment, right, false);
			for (int k = 0; k < points.size(); k++)
			{
				double[] p = points.get(k);
				double[] g = SplineSides.toGlobal(segment, right, p[0], p[1]);
				Place place = placeIn(trackContext, segment, right, false, g[0], g[1]);
				if (place == null)
					continue;
				double out = (g[0] - place.qx) * place.nx + (g[1] - place.qy) * place.ny;
				double want = Math.max(MIN_OUT, out * factor);
				if (out > want + 1e-3 || out < MIN_OUT - 1e-3)
				{
					// straight in towards the edge, or out to it from the track's side
					double nx = place.nx, ny = place.ny;
					if (out < MIN_OUT)
						want = MIN_OUT;
					double[] local = SplineSides.toLocal(segment, right, new double[] { g[0] + (want - out) * nx, g[1] + (want - out) * ny });
					points.set(k, p.length > 2 ? new double[] { local[0], local[1], p[2] } : new double[] { local[0], local[1] });
					moved = true;
				}
			}
		}
		SegmentSide side = SplineSides.side(segment, right);
		double start = right ? segment.getValidRightSideStartWidth(trackContext) : segment.getValidLeftSideStartWidth(trackContext);
		double end = right ? segment.getValidRightSideEndWidth(trackContext) : segment.getValidLeftSideEndWidth(trackContext);
		if (!Double.isNaN(start) && start > MIN_OUT + 1e-3)
		{
			side.setSideStartWidth(Math.max(MIN_OUT, start * factor));
			moved = true;
		}
		if (!Double.isNaN(end) && end > MIN_OUT + 1e-3)
		{
			side.setSideEndWidth(Math.max(MIN_OUT, end * factor));
			moved = true;
		}
		return moved;
	}

	/** how far short of halfway to another part of the track clampToMidline leaves a side, m */
	public static final double	MIDLINE_MARGIN	= 0.5;

	/**
	 * @return every segment's road edges, both hands, a piece per step: { x1, y1,
	 *         x2, y2, segment index }, for clampToMidline
	 */
	public static List<double[]> roadPieces(TrackContext trackContext)
	{
		List<double[]> pieces = new ArrayList<double[]>();
		SegmentVector segments = trackContext.getTrackData().getSegments();
		for (int s = 0; s < segments.size(); s++)
		{
			Segment segment = segments.get(s);
			if (!hasSteps(segment))
				continue;
			Point3D[] p = segment.getPoints();
			int stride = p.length / segment.nbSteps;
			for (int step = 0; step < segment.nbSteps; step++)
			{
				int o = step * stride;
				pieces.add(new double[] { p[o + TRACK_START_LEFT_].x, p[o + TRACK_START_LEFT_].y, p[o + TRACK_END_LEFT_].x, p[o + TRACK_END_LEFT_].y, s });
				pieces.add(new double[] { p[o + TRACK_START_RIGHT_].x, p[o + TRACK_START_RIGHT_].y, p[o + TRACK_END_RIGHT_].x, p[o + TRACK_END_RIGHT_].y, s });
			}
		}
		return pieces;
	}

	/** @return how far (x, y) is from the nearest road edge of a segment other than index and the ones beside it */
	private static double otherRoad(List<double[]> pieces, int index, int count, double x, double y)
	{
		double best = Double.POSITIVE_INFINITY;
		for (double[] q : pieces)
		{
			int s = (int) q[4], apart = Math.abs(s - index);
			if (Math.min(apart, count - apart) <= 1)
				continue;
			double dx = q[2] - q[0], dy = q[3] - q[1], lg = dx * dx + dy * dy;
			double t = lg > 0 ? Math.max(0, Math.min(1, ((x - q[0]) * dx + (y - q[1]) * dy) / lg)) : 0;
			best = Math.min(best, Math.hypot(q[0] + dx * t - x, q[1] + dy * t - y));
		}
		return best;
	}

	/**
	 * Keeps a side to its own part of the track: each of its spline points, and its
	 * outer corners from its widths (where a run starts or ends), that is nearer
	 * another part of the track's road than halfway is moved straight in, towards
	 * the border's edge it's out from, to just short of halfway. Where two parts of
	 * the track share an infield, their sides then meet along the middle of it
	 * rather than overlap.
	 *
	 * @param pieces the road edges (roadPieces)
	 * @return whether anything moved
	 */
	public static boolean clampToMidline(TrackContext trackContext, List<double[]> pieces, Segment segment, boolean right)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int index = segments.indexOf(segment), count = segments.size();
		if (index < 0 || !hasSteps(segment))
			return false;
		boolean moved = false;
		if (isSpline(segment, right, false))
		{
			List<double[]> points = points(segment, right, false);
			for (int k = 0; k < points.size(); k++)
			{
				double[] p = points.get(k);
				double[] g = SplineSides.toGlobal(segment, right, p[0], p[1]);
				Place place = placeIn(trackContext, segment, right, false, g[0], g[1]);
				if (place == null)
					continue;
				double out = (g[0] - place.qx) * place.nx + (g[1] - place.qy) * place.ny;
				double keep = keepOut(pieces, index, count, place.qx, place.qy, place.nx, place.ny, out);
				if (keep < out - 1e-3)
				{
					double[] local = SplineSides.toLocal(segment, right, new double[] { place.qx + place.nx * keep, place.qy + place.ny * keep });
					points.set(k, p.length > 2 ? new double[] { local[0], local[1], p[2] } : new double[] { local[0], local[1] });
					moved = true;
				}
			}
		}
		// the corners its widths put at its start and end
		SegmentSide side = SplineSides.side(segment, right);
		Point3D[] p = segment.getPoints();
		int stride = p.length / segment.nbSteps;
		for (int end = 0; end < 2; end++)
		{
			int o = end == 0 ? 0 : (segment.nbSteps - 1) * stride;
			Point3D in = p[o + (end == 0 ? innerStart(right) : innerEnd(right))];
			Point3D l = p[o + (end == 0 ? TRACK_START_LEFT_ : TRACK_END_LEFT_)], r = p[o + (end == 0 ? TRACK_START_RIGHT_ : TRACK_END_RIGHT_)];
			double dx = right ? r.x - l.x : l.x - r.x, dy = right ? r.y - l.y : l.y - r.y, length = Math.hypot(dx, dy);
			if (length < 1e-9)
				continue;
			double width = end == 0 ? (right ? segment.getValidRightSideStartWidth(trackContext) : segment.getValidLeftSideStartWidth(trackContext))
				: (right ? segment.getValidRightSideEndWidth(trackContext) : segment.getValidLeftSideEndWidth(trackContext));
			if (Double.isNaN(width) || width <= 0)
				continue;
			double keep = keepOut(pieces, index, count, in.x, in.y, dx / length, dy / length, width);
			if (keep < width - 1e-3)
			{
				keep = Math.round(keep * 100) / 100.0;
				if (end == 0)
					side.setSideStartWidth(keep);
				else
				{
					if (Double.isNaN(side.getSideStartWidth()))
						side.setSideStartWidth(right ? segment.getValidRightSideStartWidth(trackContext) : segment.getValidLeftSideStartWidth(trackContext));
					side.setSideEndWidth(keep);
				}
				moved = true;
			}
		}
		return moved;
	}

	/**
	 * @return how far out from (x, y) going (nx, ny), up to out, a point stays at
	 *         least MIDLINE_MARGIN nearer its own place there than another part of
	 *         the road (found by halving)
	 */
	private static double keepOut(List<double[]> pieces, int index, int count, double x, double y, double nx, double ny, double out)
	{
		if (out <= 0 || otherRoad(pieces, index, count, x + nx * out, y + ny * out) >= out + MIDLINE_MARGIN)
			return out;
		double lo = 0, hi = out;
		for (int i = 0; i < 20; i++)
		{
			double mid = (lo + hi) / 2;
			if (otherRoad(pieces, index, count, x + nx * mid, y + ny * mid) >= mid + MIDLINE_MARGIN)
				lo = mid;
			else
				hi = mid;
		}
		return Math.max(Math.min(MIN_OUT, out), lo);
	}

	/** Deletes a point. */
	/** how near the line across the track a spline point is to be the one a width put there (pinWidth), m */
	private static final double	PIN_NEAR	= 0.02;

	/**
	 * A spline side's width where it starts or ends inside a run, which the run's
	 * spline doesn't use: a point the spline goes through there instead, at that
	 * width out on the line across the track (replacing one a width put there
	 * before); at a run's end the width is used as it is. Either way the other end
	 * stays where it is: a point there, where it is now, when it's inside the run
	 * and has none (the spline would change shape up to it otherwise, moving the
	 * segment's other end and the end of the one beside it).
	 *
	 * @return whether there's a point for it
	 */
	public static boolean pinWidth(TrackContext trackContext, Segment segment, boolean right, boolean atStart, double width)
	{
		if (Double.isNaN(width) || width < 0)
			return false;
		double[] line = segment.sideLine(right, atStart), otherLine = segment.sideLine(right, !atStart);
		if (line == null || otherLine == null)
			return false;
		boolean here = inRun(trackContext, segment, right, atStart);
		boolean keepOther = inRun(trackContext, segment, right, !atStart) && !pinned(segment, right, otherLine);
		if (here)
			pin(segment, right, atStart, line, width);
		if (keepOther)
			pin(segment, right, !atStart, otherLine, otherLine[4]);
		return here;
	}

	/** a spline side's outer corner where a step starts (or the last ends): where the side is built to */
	public static final class Vertex
	{
		public final Segment	segment;
		public final boolean	right;
		/** the step it's at the start of; nbSteps for the end of the last */
		public final int		step;
		public final double		x, y;

		public Vertex(Segment segment, boolean right, int step, double x, double y)
		{
			this.segment = segment;
			this.right = right;
			this.step = step;
			this.x = x;
			this.y = y;
		}
	}

	/** @return the spline sides' outer corners, each once (where a segment ends, the next one's start) */
	public static List<Vertex> vertices(TrackContext trackContext)
	{
		List<Vertex> vertices = new ArrayList<Vertex>();
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int n = segments.size();
		for (int s = 0; s < n; s++)
		{
			Segment segment = segments.get(s);
			if (!hasSteps(segment))
				continue;
			for (int hand = 0; hand < 2; hand++)
			{
				boolean right = hand == 1;
				if (!SplineSides.side(segment, right).isSplineSide())
					continue;
				// the end too where the next side isn't a spline (the run's end)
				boolean last = !SplineSides.side(segments.get((s + 1) % n), right).isSplineSide();
				for (int k = 0; k <= segment.nbSteps; k++)
				{
					if (k == segment.nbSteps && !last)
						continue;
					double[] line = segment.stepLine(right, k);
					if (line != null)
						vertices.add(new Vertex(segment, right, k, line[0] + line[2] * line[4], line[1] + line[3] * line[4]));
				}
			}
		}
		return vertices;
	}

	/** how near the widths either side of a break in a spline are for its two runs to meet there, m */
	private static final double	JOINED_WIDTHS	= 0.05;

	/**
	 * Breaks a run of spline sides where the segment starts: two runs from there,
	 * which meet at the corner where it is now (the widths either side of it set
	 * there, any point on its line taken away).
	 *
	 * @return whether it was broken
	 */
	public static boolean breakSpline(TrackContext trackContext, Segment segment, boolean right)
	{
		if (!inRun(trackContext, segment, right, true))
			return false;
		double[] line = segment.stepLine(right, 0);
		if (line == null)
			return false;
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int index = segments.indexOf(segment), n = segments.size();
		Segment before = segments.get((index + n - 1) % n);
		for (Segment holder : new Segment[] { segment, before })
		{
			List<double[]> points = points(holder, right, false);
			for (int j = points.size() - 1; j >= 0; j--)
				if (onLine(holder, right, points.get(j), line))
					points.remove(j);
		}
		double width = line[4];
		SplineSides.side(before, right).setSideEndWidth(width);
		SegmentSide side = SplineSides.side(segment, right);
		side.setSideStartWidth(width);
		side.setSplineStep(true);
		return true;
	}

	/**
	 * Joins two runs of spline sides where the segment starts (where breakSpline
	 * broke them): one spline from the first run's start to the second's end.
	 *
	 * @return whether they were joined
	 */
	public static boolean joinSpline(TrackContext trackContext, Segment segment, boolean right)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int index = segments.indexOf(segment), n = segments.size();
		SegmentSide side = SplineSides.side(segment, right);
		if (!side.isSplineSide() || !side.isSplineStep() || !SplineSides.side(segments.get((index + n - 1) % n), right).isSplineSide())
			return false;
		side.setSplineStep(false);
		return true;
	}

	/** @return whether a run of spline sides goes on through where the segment starts, so it can be broken there */
	public static boolean canBreak(TrackContext trackContext, Segment segment, boolean right)
	{
		return inRun(trackContext, segment, right, true);
	}

	/** @return whether a run of spline sides is broken where the segment starts (breakSpline), so it can be joined */
	public static boolean isBroken(TrackContext trackContext, Segment segment, boolean right)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int index = segments.indexOf(segment), n = segments.size();
		SegmentSide side = SplineSides.side(segment, right);
		return side.isSplineSide() && side.isSplineStep() && SplineSides.side(segments.get((index + n - 1) % n), right).isSplineSide();
	}

	/**
	 * @return the corner as the next segment's start where it's a segment's end
	 *         (the same corner: breaking or joining the spline there is the next
	 *         segment's)
	 */
	public static Vertex atStart(TrackContext trackContext, Vertex vertex)
	{
		if (vertex.step < vertex.segment.nbSteps)
			return vertex;
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int index = segments.indexOf(vertex.segment);
		if (index < 0)
			return vertex;
		return new Vertex(segments.get((index + 1) % segments.size()), vertex.right, 0, vertex.x, vertex.y);
	}

	/** @return the step whose line across the track a side's point is on (where it is the corner), or -1 */
	public static int stepOf(Handle handle)
	{
		if (handle.road || !hasSteps(handle.segment))
			return -1;
		List<double[]> points = points(handle.segment, handle.right, false);
		if (handle.index < 0 || handle.index >= points.size())
			return -1;
		for (int k = 0; k <= handle.segment.nbSteps; k++)
		{
			double[] line = handle.segment.stepLine(handle.right, k);
			if (line != null && onLine(handle.segment, handle.right, points.get(handle.index), line))
				return k;
		}
		return -1;
	}

	/**
	 * Puts a spline side's outer corner where step k starts (k == nbSteps: where
	 * the last ends) out on its line across the track: a point there, which the
	 * corner is (in place of any on the line already); where the run starts or
	 * ends, the side's width there.
	 *
	 * @return the point, or null where it's a width
	 */
	public static Handle setVertex(TrackContext trackContext, Segment segment, boolean right, int k, double out)
	{
		if (!hasSteps(segment) || k < 0 || k > segment.nbSteps)
			return null;
		out = Math.max(0, out);
		SegmentSide side = SplineSides.side(segment, right);
		SegmentVector all = trackContext.getTrackData().getSegments();
		int at0 = all.indexOf(segment), count = all.size();
		if (k == 0 && !inRun(trackContext, segment, right, true))
		{
			// where the spline is broken (two runs meeting at a corner) both move
			SegmentSide before = SplineSides.side(all.get((at0 + count - 1) % count), right);
			if (before.isSplineSide() && Math.abs(before.getSideEndWidth() - side.getSideStartWidth()) < JOINED_WIDTHS)
				before.setSideEndWidth(out);
			side.setSideStartWidth(out);
			return null;
		}
		if (k == segment.nbSteps && !inRun(trackContext, segment, right, false))
		{
			SegmentSide after = SplineSides.side(all.get((at0 + 1) % count), right);
			if (after.isSplineSide() && Math.abs(after.getSideStartWidth() - side.getSideEndWidth()) < JOINED_WIDTHS)
				after.setSideStartWidth(out);
			side.setSideEndWidth(out);
			return null;
		}
		double[] line = segment.stepLine(right, k);
		if (line == null)
			return null;
		// the one on the line already, and where the line is a segment's end, the one
		// beside's on it
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int index = segments.indexOf(segment), n = segments.size();
		List<Segment> holders = new ArrayList<Segment>();
		holders.add(segment);
		if (k == 0)
			holders.add(segments.get((index + n - 1) % n));
		if (k == segment.nbSteps)
			holders.add(segments.get((index + 1) % n));
		for (Segment holder : holders)
		{
			List<double[]> points = points(holder, right, false);
			for (int j = points.size() - 1; j >= 0; j--)
			{
				double[] g = SplineSides.toGlobal(holder, right, points.get(j)[0], points.get(j)[1]);
				double ox = g[0] - line[0], oy = g[1] - line[1];
				if (Math.abs(ox * line[3] - oy * line[2]) < PIN_NEAR && ox * line[2] + oy * line[3] > 0)
					points.remove(j);
			}
		}
		double x = line[0] + line[2] * out, y = line[1] + line[3] * out;
		double[] local = SplineSides.toLocal(segment, right, new double[] { x, y });
		List<double[]> points = points(segment, right, false);
		int at;
		if (k == 0)
			at = 0;
		else if (k == segment.nbSteps)
			at = points.size();
		else
		{
			// in order along the segment: after the points before this step's line
			at = 0;
			double[] mid = segment.stepLine(right, k);
			while (at < points.size())
			{
				double[] g = SplineSides.toGlobal(segment, right, points.get(at)[0], points.get(at)[1]);
				// ahead of the line: the track's way is across it, to the line's right on
				// the left side (the way out turned a quarter clockwise), its left on the right
				double ahead = right ? -((g[0] - mid[0]) * mid[3] - (g[1] - mid[1]) * mid[2]) : (g[0] - mid[0]) * mid[3] - (g[1] - mid[1]) * mid[2];
				if (ahead > 0)
					break;
				at++;
			}
		}
		points.add(at, new double[] { local[0], local[1], 0 });
		return new Handle(segment, right, false, at, x, y, false);
	}

	/**
	 * @return a segment's spline points where they are on the map, { x, y,
	 *         corner }, by [road ? 1 : 0][right ? 1 : 0]: null for an edge that
	 *         isn't a spline (for sharePoints)
	 */
	@SuppressWarnings("unchecked")
	public static List<double[]>[][] globalPoints(Segment segment)
	{
		List<double[]>[][] all = new List[2][2];
		for (int kind = 0; kind < 2; kind++)
			for (int hand = 0; hand < 2; hand++)
			{
				boolean right = hand == 1, road = kind == 1;
				if (!isSpline(segment, right, road))
					continue;
				List<double[]> list = new ArrayList<double[]>();
				for (double[] p : points(segment, right, road))
				{
					double[] g = SplineSides.toGlobal(segment, right, p[0], p[1]);
					list.add(new double[] { g[0], g[1], p.length > 2 ? p[2] : 0 });
				}
				all[kind][hand] = list;
			}
		return all;
	}

	/**
	 * After a segment (original) was split into first and second: each of its
	 * spline edges is a spline on both pieces, and its points (globalPoints, taken
	 * before) go to the piece they're along, where they were on the map.
	 */
	public static void sharePoints(TrackContext trackContext, Segment original, Segment first, Segment second, List<double[]>[][] all)
	{
		for (int kind = 0; kind < 2; kind++)
			for (int hand = 0; hand < 2; hand++)
			{
				if (all[kind][hand] == null)
					continue;
				boolean right = hand == 1, road = kind == 1;
				if (road)
					second.setRoadShape(right, original.getRoadShape(right));
				else
				{
					SplineSides.side(second, right).setSideShape(SplineSides.side(original, right).getSideShape());
					SplineSides.side(second, right).setSplineStep(false);
				}
				double[] line = second.stepLine(right, 0);
				List<double[]> one = points(first, right, road), two = points(second, right, road);
				one.clear();
				two.clear();
				for (double[] g : all[kind][hand])
				{
					// past the line where the second piece starts: the track's way across it
					double cross = line == null ? -1 : (g[0] - line[0]) * line[3] - (g[1] - line[1]) * line[2];
					boolean ahead = line != null && (right ? -cross : cross) > 0;
					Segment home = ahead ? second : first;
					double[] local = SplineSides.toLocal(home, right, new double[] { g[0], g[1] });
					(ahead ? two : one).add(new double[] { local[0], local[1], g[2] });
				}
			}
	}

	/** @return whether the side's start (or end) is inside a run of spline sides, not where one starts or ends */
	static boolean inRun(TrackContext trackContext, Segment segment, boolean right, boolean atStart)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		int index = segments.indexOf(segment), n = segments.size();
		if (index < 0)
			return false;
		SegmentSide side = SplineSides.side(segment, right);
		SegmentSide other = SplineSides.side(segments.get(atStart ? (index + n - 1) % n : (index + 1) % n), right);
		return side.isSplineSide() && other.isSplineSide() && !(atStart ? side : other).isSplineStep();
	}

	/** @return whether one of the side's points is on the line across the track (pinWidth) */
	private static boolean pinned(Segment segment, boolean right, double[] line)
	{
		for (double[] p : points(segment, right, false))
			if (onLine(segment, right, p, line))
				return true;
		return false;
	}

	private static boolean onLine(Segment segment, boolean right, double[] p, double[] line)
	{
		double[] g = SplineSides.toGlobal(segment, right, p[0], p[1]);
		double ox = g[0] - line[0], oy = g[1] - line[1];
		return Math.abs(ox * line[3] - oy * line[2]) < PIN_NEAR && ox * line[2] + oy * line[3] > 0;
	}

	/** The point at width out on the line, first or last of the side's points, in place of any on the line already. */
	private static void pin(Segment segment, boolean right, boolean atStart, double[] line, double width)
	{
		List<double[]> points = points(segment, right, false);
		for (int k = points.size() - 1; k >= 0; k--)
			if (onLine(segment, right, points.get(k), line))
				points.remove(k);
		double[] local = SplineSides.toLocal(segment, right, new double[] { line[0] + line[2] * width, line[1] + line[3] * width });
		points.add(atStart ? 0 : points.size(), new double[] { local[0], local[1], 0 });
	}

	public static void delete(Handle handle)
	{
		List<double[]> points = points(handle.segment, handle.right, handle.road);
		if (handle.index >= 0 && handle.index < points.size())
			points.remove(handle.index);
	}

	/** Makes a point a corner (the edge turns there) or not (it goes on smoothly). */
	public static void setCorner(Handle handle, boolean corner)
	{
		List<double[]> points = points(handle.segment, handle.right, handle.road);
		if (handle.index < 0 || handle.index >= points.size())
			return;
		double[] p = points.get(handle.index);
		points.set(handle.index, new double[] { p[0], p[1], corner ? 1 : 0 });
	}

	/** @return the spline the point's edge has now, on the map, for showing while it's dragged; or null */
	public static List<double[]> preview(TrackContext trackContext, Handle handle)
	{
		return handle.road ? RoadSplines.preview(trackContext, handle.segment, handle.right)
			: SplineSides.preview(trackContext, handle.segment, handle.right);
	}

	/** where a point is alongside the track: the segment, how far along, and the line it's measured out from there */
	static final class Place
	{
		Segment	segment;
		/** how far along the segment, m */
		double	along;
		/** the nearest place on the line it's measured from (the border's outer edge, or the center line), and the way out */
		double	qx, qy, nx, ny;
		double	distance	= Double.MAX_VALUE;
	}

	/**
	 * @return where (x, y) is alongside the spline edges of this kind on this hand:
	 *         the nearest place on a side spline's border edge, or a road spline's
	 *         center line, preferring near's run; or null when there's none
	 */
	static Place place(TrackContext trackContext, Segment near, boolean right, boolean road, double x, double y)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		List<Integer> run = runOf(segments, near, right, road);
		Place best = place(trackContext, run, right, road, x, y);
		return best != null ? best : place(trackContext, all(segments), right, road, x, y);
	}

	/** @return where (x, y) is alongside one segment's edge (see place), or null */
	private static Place placeIn(TrackContext trackContext, Segment segment, boolean right, boolean road, double x, double y)
	{
		List<Integer> one = new ArrayList<Integer>();
		one.add(trackContext.getTrackData().getSegments().indexOf(segment));
		return one.get(0) < 0 ? null : place(trackContext, one, right, road, x, y);
	}

	/** @return where (x, y) is alongside the spline edges of these segments, or null */
	private static Place place(TrackContext trackContext, List<Integer> look, boolean right, boolean road, double x, double y)
	{
		SegmentVector segments = trackContext.getTrackData().getSegments();
		Place best = null;
		{
			for (int s : look)
			{
				Segment segment = segments.get(s);
				if (!isSpline(segment, right, road) || !hasSteps(segment))
					continue;
				double[][] line = road ? centerLine(trackContext, segment) : corners(segment, segment.getPoints().length / segment.nbSteps,
					innerStart(right), innerEnd(right));
				double along = 0;
				for (int step = 0; step + 1 < line.length; step++)
				{
					double[] a = line[step], b = line[step + 1];
					double dx = b[0] - a[0], dy = b[1] - a[1], lg = Math.hypot(dx, dy);
					double t = lg > 0 ? Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / (lg * lg))) : 0;
					double qx = a[0] + dx * t, qy = a[1] + dy * t, d = Math.hypot(x - qx, y - qy);
					if (best == null || d < best.distance)
					{
						if (best == null)
							best = new Place();
						best.segment = segment;
						best.along = along + t * lg;
						best.qx = qx;
						best.qy = qy;
						best.distance = d;
						// out from the track: left of the way it goes on the left, right on the right
						double ux = lg > 0 ? dx / lg : 1, uy = lg > 0 ? dy / lg : 0;
						best.nx = right ? uy : -uy;
						best.ny = right ? -ux : ux;
					}
					along += lg;
				}
			}
		}
		return best;
	}

	/** @return a segment's center line at its step ends: between its road corners, as far from each as its half widths there */
	private static double[][] centerLine(TrackContext trackContext, Segment segment)
	{
		int steps = segment.nbSteps, stride = segment.getPoints().length / steps;
		double[] w = segment.getValidMainWidths(trackContext);
		double[][] line = new double[steps + 1][];
		for (int step = 0; step <= steps; step++)
		{
			int o = Math.min(step, steps - 1) * stride;
			Point3D l = segment.getPoints()[o + (step < steps ? TRACK_START_LEFT_ : TRACK_END_LEFT_)];
			Point3D r = segment.getPoints()[o + (step < steps ? TRACK_START_RIGHT_ : TRACK_END_RIGHT_)];
			double f = (double) step / steps, wl = w[0] + (w[2] - w[0]) * f, wr = w[1] + (w[3] - w[1]) * f;
			double share = wl + wr > 0 ? wl / (wl + wr) : 0.5;
			line[step] = new double[] { l.x + (r.x - l.x) * share, l.y + (r.y - l.y) * share };
		}
		return line;
	}

	/** @return the run of spline edges of this kind on this hand that segment is in, or none */
	private static List<Integer> runOf(SegmentVector segments, Segment segment, boolean right, boolean road)
	{
		int index = segment == null ? -1 : segments.indexOf(segment);
		if (index >= 0)
			for (List<Integer> run : road ? RoadSplines.runs(segments, right) : SplineSides.runs(segments, right))
				if (run.contains(index))
					return run;
		return new ArrayList<Integer>();
	}

	private static List<Integer> all(SegmentVector segments)
	{
		List<Integer> all = new ArrayList<Integer>();
		for (int i = 0; i < segments.size(); i++)
			all.add(i);
		return all;
	}

	/** @return whether the segment has its steps' points (after calcShape) */
	static boolean hasSteps(Segment segment)
	{
		return segment.getPoints() != null && segment.nbSteps > 0
			&& segment.getPoints().length >= segment.nbSteps * (Segment.RIGHT_BARRIER_START_LEFT + 1);
	}

	private static final int	TRACK_START_LEFT_	= Segment.TRACK_START_LEFT, TRACK_END_LEFT_ = Segment.TRACK_END_LEFT,
		TRACK_START_RIGHT_ = Segment.TRACK_START_RIGHT, TRACK_END_RIGHT_ = Segment.TRACK_END_RIGHT;

	private static int roadStart(boolean right)
	{
		return right ? Segment.TRACK_START_RIGHT : Segment.TRACK_START_LEFT;
	}

	private static int roadEnd(boolean right)
	{
		return right ? Segment.TRACK_END_RIGHT : Segment.TRACK_END_LEFT;
	}

	private static int innerStart(boolean right)
	{
		return right ? Segment.RIGHT_SIDE_START_LEFT : Segment.LEFT_SIDE_START_RIGHT;
	}

	private static int innerEnd(boolean right)
	{
		return right ? Segment.RIGHT_SIDE_END_LEFT : Segment.LEFT_SIDE_END_RIGHT;
	}

	private static int outerStart(boolean right)
	{
		return right ? Segment.RIGHT_SIDE_START_RIGHT : Segment.LEFT_SIDE_START_LEFT;
	}

	private static int outerEnd(boolean right)
	{
		return right ? Segment.RIGHT_SIDE_END_RIGHT : Segment.LEFT_SIDE_END_LEFT;
	}

	private static double[] xy(Point3D p)
	{
		return new double[] { p.x, p.y };
	}
}
