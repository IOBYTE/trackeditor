/*
 *   GameTrack.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils.circuit;

import java.util.ArrayList;
import java.util.List;

import plugin.torcs.GfParmNumbers;
import utils.GameType;
import utils.check.TrackContext;

/**
 * The track as the game's track loader builds it (trackv1 track4.cpp), for
 * trackgen's scene generation: one main segment for each step of each editor
 * segment, with its borders, sides and barriers. The corners come from the
 * editor's segment points; the heights of the borders and sides, and the
 * values between the corners, are worked out as the game does (AddSides, and
 * RtTrackLocal2Global and RtTrackHeightL in robottools).
 */
public class GameTrack
{
	// segment types and kinds, as in the game's track.h
	public static final int	TR_RGT			= 1;
	public static final int	TR_LFT			= 2;
	public static final int	TR_STR			= 3;

	public static final int	TR_MAIN			= 1;
	public static final int	TR_LSIDE		= 2;
	public static final int	TR_RSIDE		= 3;
	public static final int	TR_LBORDER		= 4;
	public static final int	TR_RBORDER		= 5;

	public static final int	TR_PLAN			= 0;
	public static final int	TR_CURB			= 1;
	public static final int	TR_WALL			= 2;
	public static final int	TR_FENCE		= 3;
	public static final int	TR_PITBUILDING	= 4;
	public static final int	TR_NO_BARRIER	= 5;
	public static final int	TR_FENCE1		= 6;
	public static final int	TR_FENCE2		= 7;

	public static final int	TR_SL			= 0;
	public static final int	TR_SR			= 1;
	public static final int	TR_EL			= 2;
	public static final int	TR_ER			= 3;

	public static final int	TR_SIDE_RGT		= 0;
	public static final int	TR_SIDE_LFT		= 1;

	public static final int	TR_PIT			= 0x10;
	public static final int	TR_PITBUILD		= 0x200;

	// the editor's segment points of each step (see Segment)
	private static final int	TRACK_START_LEFT			= 0;
	private static final int	TRACK_END_LEFT				= 1;
	private static final int	TRACK_END_RIGHT				= 2;
	private static final int	TRACK_START_RIGHT			= 3;
	private static final int	LEFT_BORDER_START_LEFT		= 4;
	private static final int	LEFT_BORDER_END_LEFT		= 5;
	private static final int	LEFT_SIDE_START_LEFT		= 8;
	private static final int	LEFT_SIDE_END_LEFT			= 9;
	private static final int	RIGHT_BORDER_START_RIGHT	= 16;
	private static final int	RIGHT_BORDER_END_RIGHT		= 17;
	private static final int	RIGHT_SIDE_START_RIGHT		= 20;
	private static final int	RIGHT_SIDE_END_RIGHT		= 21;

	/** A barrier, as tTrackBarrier. */
	public static final class Barrier
	{
		public int		style;
		public float	width;
		public float	height;
		public String	surface;
	}

	/** A main, border or side segment, as tTrackSeg. */
	public static final class Seg
	{
		public String		name;
		public int			id;
		public int			type;
		public int			type2;
		public int			style;
		public float		length;
		public float		lgfromstart;
		public float		width, startWidth, endWidth;
		public float		height;
		/**
		 * CSR: a border's heights at its start and end, which can differ like its
		 * widths (both height otherwise), and how much its height changes per
		 * toStart (a length on a straight and an angle in a curve)
		 */
		public float		startHeight, endHeight, Kyh;
		public float		radius, radiusr, radiusl, arc;
		public float		centerX, centerY;
		public float		angleZS, angleZE, angleXS, angleXE;
		/**
		 * The heading at the start as TORCS' track loader has it (track4.cpp's alf):
		 * added up step by step in floats from 0 and never wrapped. angleZS is the
		 * same heading worked out from the corners; the two differ only by whole
		 * turns and rounding, but trackgen's crossings test that rounding (see
		 * TrackCrossing.getTrackTangent).
		 */
		public float		headingZS;
		public float		Kzl, Kzw, Kyl;
		/**
		 * CSR: how much the inner edge drifts along the segment, for a side outside a
		 * border whose width changes (the border's Kyl); 0 otherwise
		 */
		public float		Kyi;
		/**
		 * CSR, experimental: a spline side's step (SplineSides), four-sided: its
		 * corners say where it is, not radii or a drift. A point toStart along and
		 * toRight across it is that fraction of the way along both its edges and
		 * across between them.
		 */
		public boolean		quad;
		/** a quad step's bank type: 1 when it tilts with the road, 0 when level (see quadHeights) */
		public int			quadBank;
		/** a main step's: the track's quad steps, when it has any (see global2Local) */
		public List<Seg>	quadSides;
		/**
		 * CSR, experimental: a side step's segment's side heights at its start and end
		 * (SegmentSide.sideStartHeight: its outer edge raised above its tilt, NaN for
		 * none), and how far along the segment the step starts and ends, as fractions:
		 * its outer corners' heights (see sideHeights)
		 */
		public double		sideStart	= Double.NaN, sideEnd = Double.NaN;
		public float		sideFrom, sideTo;
		/** corners: TR_SL, TR_SR, TR_EL, TR_ER; x, y, z */
		public final float[][]	vertex	= new float[4][3];
		public String		surface;
		public float		kRoughness, kRoughWaveLen;
		public int			raceInfo;
		/** the next segment out to the right and left; CSR also links borders back to the main segment */
		public Seg			rside, lside;
		public Seg			prev, next;
		/** the turn marks the game gives the first step of a segment: distances before it, in meters */
		public int[]		marks;
		public final Barrier[]	barrier	= new Barrier[2];

		public Seg side(int side)
		{
			return side == TR_SIDE_RGT ? rside : lside;
		}
	}

	public final GameType				game;
	public final List<Seg>				segs	= new ArrayList<Seg>();
	public final float					width;
	public final float					trackStep;
	private final TrackContext			trackContext;

	private GameTrack(TrackContext trackContext)
	{
		this.trackContext = trackContext;
		game = trackContext.getGameType();
		MainTrack mainTrack = trackContext.getTrackData().getMainTrack();
		width = (float) mainTrack.getValidWidth();
		double step = trackContext.getTrackData().getTerrainGeneration().getTrackStep();
		trackStep = (float) (Double.isNaN(step) || step <= 0 ? (game == GameType.TORCS ? 5.0 : 10.0) : step);
	}

	/** @return the open track as the game builds it, or null when there is none */
	public static GameTrack build(TrackContext trackContext)
	{
		if (trackContext.getTrackData() == null || trackContext.getTrackData().getSegments() == null)
			return null;
		GameTrack track = new GameTrack(trackContext);
		track.buildSegments();
		if (track.segs.isEmpty())
			return null;
		track.markPits();
		return track;
	}

	private void buildSegments()
	{
		MainTrack mainTrack = trackContext.getTrackData().getMainTrack();
		// a side follows the track's banking unless its banking type is "level" (the default)
		int[] bankType = { bankType(mainTrack.getRight().getSideBankingType()), bankType(mainTrack.getLeft().getSideBankingType()) };
		float fromStart = 0;
		// the loader's heading (see Seg.headingZS)
		float alf = 0;

		for (Segment segment : trackContext.getTrackData().getSegments())
		{
			Point3D[] points = segment.getPoints();
			int steps = segment.nbSteps;
			if (points == null || steps <= 0)
				continue;
			// a curve's turn each step, in floats as the loader works it out: its arc
			// read in degrees and made radians with a float factor, and a spiral's from
			// its step length and a radius that changes each step
			float loaderRadius = 0, loaderDradius = 0, loaderCurArc = 0, loaderCurLength = 0;
			if (segment instanceof Curve)
			{
				Curve curve = (Curve) segment;
				float arc = (float) curve.getArcDeg() * (float) (Math.PI / 180.0);
				loaderRadius = (float) curve.getRadiusStart();
				float radiusEnd = (float) curve.getValidRadiusEnd();
				float length = (float) ((double) (loaderRadius + radiusEnd) / 2.0 * arc);
				loaderCurArc = arc / (float) steps;
				loaderCurLength = length / (float) steps;
				loaderDradius = (radiusEnd - loaderRadius) / (float) steps;
				if (radiusEnd != loaderRadius && steps != 1)
				{
					loaderDradius = (radiusEnd - loaderRadius) / (float) (steps - 1);
					float tmpAngle = 0;
					float tmpRadius = loaderRadius;
					for (int curStep = 0; curStep < steps; curStep++)
					{
						tmpAngle += loaderCurLength / tmpRadius;
						tmpRadius += loaderDradius;
					}
					loaderCurLength *= arc / tmpAngle;
				}
			}
			int stride = points.length / steps;
			int type = segment instanceof Curve ? ("lft".equals(segment.getType()) ? TR_LFT : TR_RGT) : TR_STR;
			GameSides.State[] sides = { GameSides.of(segment, true, trackContext), GameSides.of(segment, false, trackContext) };
			String surfaceName = segment.getValidSurface(trackContext);
			float stepLength = (float) Math.abs(segment.stepLength);
			// variable track width: the half widths, as Segment.calcShape steps them
			double[] mainWidths = segment.getValidMainWidths(trackContext);
			double leftWidthDeltaStep = (mainWidths[2] - mainWidths[0]) / steps;
			double rightWidthDeltaStep = (mainWidths[3] - mainWidths[1]) / steps;

			for (int step = 0; step < steps; step++)
			{
				int o = step * stride;
				Seg m = new Seg();
				m.headingZS = alf;
				if (type != TR_STR)
				{
					if (loaderDradius != 0)
						loaderCurArc = loaderCurLength / loaderRadius;
					alf = type == TR_LFT ? alf + loaderCurArc : alf - loaderCurArc;
					loaderRadius += loaderDradius;
				}
				m.name = segment.getName();
				m.id = segs.size();
				m.type = type;
				m.type2 = TR_MAIN;
				m.style = TR_PLAN;
				set(m.vertex[TR_SL], points[o + TRACK_START_LEFT]);
				set(m.vertex[TR_SR], points[o + TRACK_START_RIGHT]);
				set(m.vertex[TR_EL], points[o + TRACK_END_LEFT]);
				set(m.vertex[TR_ER], points[o + TRACK_END_RIGHT]);
				m.length = stepLength;
				m.lgfromstart = fromStart;
				fromStart += stepLength;
				// the half widths at the step's start and end
				double leftHalf = mainWidths[0] + leftWidthDeltaStep * step;
				double rightHalf = mainWidths[1] + rightWidthDeltaStep * step;
				double leftHalfEnd = leftHalf + leftWidthDeltaStep;
				double rightHalfEnd = rightHalf + rightWidthDeltaStep;
				m.startWidth = (float) (leftHalf + rightHalf);
				m.endWidth = (float) (leftHalfEnd + rightHalfEnd);
				m.width = Math.min(m.startWidth, m.endWidth);
				setSurface(m, surfaceName);

				// the heading: the start edge turned right
				float zs = (float) (Math.atan2(m.vertex[TR_SL][1] - m.vertex[TR_SR][1], m.vertex[TR_SL][0] - m.vertex[TR_SR][0]) - Math.PI / 2);
				m.angleZS = zs;
				if (type == TR_STR)
				{
					m.angleZE = zs;
				}
				else
				{
					// the step's radius and turn, as the game and Curve.calcShape work them out
					Curve curve = (Curve) segment;
					double rs = curve.getRadiusStart();
					double re = curve.getValidRadiusEnd();
					double dradius = re == rs ? 0 : steps != 1 ? (re - rs) / (steps - 1) : re - rs;
					double radius = rs + step * dradius;
					double arc = stepLength / radius;
					// a radius of 0 or less (an end radius of 0 reaches it on the last
					// step, whose length then rounds to a few 1e-15 m) turns without
					// limit: such a step doesn't turn, or the 3D build never ends (Check
					// reports the radius)
					if (!(radius > 0) || Double.isNaN(arc) || Double.isInfinite(arc))
						arc = 0;
					m.arc = (float) arc;
					m.angleZE = (float) (type == TR_LFT ? zs + arc : zs - arc);
					m.radius = (float) radius;
					// the edges at the step's start: radius is the center line's
					float wl = (float) leftHalf, wr = (float) rightHalf;
					m.radiusr = type == TR_LFT ? m.radius + wr : m.radius - wr;
					m.radiusl = type == TR_LFT ? m.radius - wl : m.radius + wl;
					// the right corner is radiusr from the center
					double sx = Math.sin(zs), cy = Math.cos(zs);
					if (type == TR_LFT)
					{
						m.centerX = (float) (m.vertex[TR_SR][0] - m.radiusr * sx);
						m.centerY = (float) (m.vertex[TR_SR][1] + m.radiusr * cy);
					}
					else
					{
						m.centerX = (float) (m.vertex[TR_SR][0] + m.radiusr * sx);
						m.centerY = (float) (m.vertex[TR_SR][1] - m.radiusr * cy);
					}
				}
				m.angleXS = (float) Math.atan2(m.vertex[TR_SL][2] - m.vertex[TR_SR][2], m.startWidth);
				m.angleXE = (float) Math.atan2(m.vertex[TR_EL][2] - m.vertex[TR_ER][2], m.endWidth);
				// variable track width: how much the width changes along the step (Kyl),
				// and how far the right edge moves left (Kyi, as a left side's inner edge
				// moves), per meter on a straight and per radian in a curve
				float along = type == TR_STR ? m.length : m.arc;
				if (along != 0)
				{
					m.Kyl = (m.endWidth - m.startWidth) / along;
					m.Kyi = (float) -(rightHalfEnd - rightHalf) / along;
				}
				slopes(m);

				for (int side = 0; side < 2; side++)
				{
					addSides(m, side, sides[side], bankType[side], points, o, step, steps, splineSide(segment, side));
					// CSR, experimental: how high the side's outer edge is raised
					Seg outer = sideOf(m, side == TR_SIDE_RGT);
					SegmentSide part = side == TR_SIDE_RGT ? segment.getRight() : segment.getLeft();
					if (outer != null && trackContext.getVariableBorderWidth()
						&& (!Double.isNaN(part.getSideStartHeight()) || !Double.isNaN(part.getSideEndHeight())))
					{
						outer.sideStart = part.getSideStartHeight();
						outer.sideEnd = part.getSideEndHeight();
						outer.sideFrom = (float) step / steps;
						outer.sideTo = (float) (step + 1) / steps;
						if (!outer.quad)
							sideHeights(outer, side == TR_SIDE_RGT);
					}
				}

				if (!segs.isEmpty())
				{
					Seg last = segs.get(segs.size() - 1);
					last.next = m;
					m.prev = last;
				}
				if (step == 0 && segment instanceof Curve)
					m.marks = marks(((Curve) segment).getMarks());
				segs.add(m);
			}
		}
		if (!segs.isEmpty())
		{
			Seg first = segs.get(0), last = segs.get(segs.size() - 1);
			last.next = first;
			first.prev = last;
		}
		// the spline sides' quad steps, which global2Local looks through
		List<Seg> quads = new ArrayList<Seg>();
		for (Seg m : segs)
			for (Seg s = m; s != null; s = s.lside == m ? null : s.lside)
				if (s.quad)
					quads.add(s);
		for (Seg m : segs)
			for (Seg s = m; s != null; s = s.rside == m ? null : s.rside)
				if (s.quad)
					quads.add(s);
		if (!quads.isEmpty())
		{
			for (Seg m : segs)
				m.quadSides = quads;
			quadHeights();
		}
		weldOuterCorners();
	}

	/** @return whether the side step has side heights of its own (CSR, experimental) */
	private static boolean outside(Seg s)
	{
		return !Double.isNaN(s.sideStart) || !Double.isNaN(s.sideEnd);
	}

	/**
	 * Raises a side step's outer corners by its segment's side start and end heights
	 * (CSR, experimental), changing linearly along the segment, on top of the height
	 * its inner edge and its tilt (its banking type) give them, as a curb's height is
	 * on top of the road's edge and the banking. One the segment hasn't got is 0, so
	 * heights of 0 build the side as no heights do. A side built from its width then
	 * tilts from its inner edge to them.
	 */
	private static void sideHeights(Seg s, boolean right)
	{
		float a = Double.isNaN(s.sideStart) ? 0 : (float) s.sideStart, b = Double.isNaN(s.sideEnd) ? 0 : (float) s.sideEnd;
		s.vertex[right ? TR_SR : TR_SL][2] += a + (b - a) * s.sideFrom;
		s.vertex[right ? TR_ER : TR_EL][2] += a + (b - a) * s.sideTo;
		if (!s.quad)
			tilt(s);
		slopes(s);
	}

	/** A side built from its width: its tilt from its corners' heights, as RtTrackHeightL uses it. */
	private static void tilt(Seg s)
	{
		if (s.startWidth > 0)
			s.angleXS = (float) Math.atan2(s.vertex[TR_SL][2] - s.vertex[TR_SR][2], s.startWidth);
		if (s.endWidth > 0)
			s.angleXE = (float) Math.atan2(s.vertex[TR_EL][2] - s.vertex[TR_ER][2], s.endWidth);
	}

	/**
	 * Where one side step's outer corner is where the next one's starts but their
	 * heights differ, makes them one height, so the side has no crack across it there.
	 * The heights differ where a spline side's step (quadHeights) meets a step built
	 * from its width or another spline side's, or where only one of them has side
	 * heights (CSR, experimental): those are kept, then a side built from its width,
	 * as the game builds it.
	 */
	private void weldOuterCorners()
	{
		int n = segs.size();
		for (int side = 0; side < 2; side++)
		{
			boolean right = side == TR_SIDE_RGT;
			int start = right ? TR_SR : TR_SL, end = right ? TR_ER : TR_EL;
			for (int i = 0; i < n; i++)
			{
				Seg a = sideOf(segs.get(i), right), b = sideOf(segs.get((i + 1) % n), right);
				if (a == null || b == null || a == b)
					continue;
				float[] pa = a.vertex[end], pb = b.vertex[start];
				if (Math.abs(pa[0] - pb[0]) > 0.001f || Math.abs(pa[1] - pb[1]) > 0.001f || pa[2] == pb[2])
					continue;
				// the one that keeps its height: side heights, then one built from its
				// width, then the one before
				boolean keepA;
				if (outside(a) != outside(b))
					keepA = outside(a);
				else if (a.quad != b.quad)
					keepA = !a.quad;
				else if (!a.quad)
					continue;
				else
					keepA = true;
				Seg moved = keepA ? b : a;
				(keepA ? pb : pa)[2] = (keepA ? pa : pb)[2];
				if (!moved.quad)
					tilt(moved);
				slopes(moved);
			}
		}
	}

	/** how far along the track either way quadHeights looks for a corner's nearest inner edge, m */
	private static final float	QUAD_REACH	= 100;

	/**
	 * The heights of the spline sides' outer corners (CSR, experimental). A side is
	 * level from its inner edge (the border's outer edge, or the road's), or tilts
	 * with the road (its bank type); a corner made from the side's width is straight
	 * across from its step's inner corner, so that corner's height and the width give
	 * its own. A spline side's corners can be ahead or behind (its steps fan out round
	 * a hairpin, or the spline runs on ahead): there a corner's height is the inner
	 * edge's where it is nearest, and the tilt over how far it is straight out from
	 * there. Each corner is the end of one step and the start of the next, both from
	 * where it is, so the side has no steps.
	 */
	private void quadHeights()
	{
		int n = segs.size();
		for (int side = 0; side < 2; side++)
		{
			boolean right = side == TR_SIDE_RGT;
			// each main step's inner edge for its side: where it starts and ends (x, y, z)
			// and the road's tilt there
			float[][] from = new float[n][], to = new float[n][];
			float[][] tilt = new float[n][];
			float[] length = new float[n];
			for (int i = 0; i < n; i++)
			{
				Seg inner = innerEdge(segs.get(i), right);
				from[i] = inner.vertex[right ? TR_SR : TR_SL];
				to[i] = inner.vertex[right ? TR_ER : TR_EL];
				tilt[i] = new float[] { (float) Math.tan(inner.angleXS), (float) Math.tan(inner.angleXE) };
				length[i] = (float) Math.hypot(to[i][0] - from[i][0], to[i][1] - from[i][1]);
			}
			for (int i = 0; i < n; i++)
			{
				Seg q = sideOf(segs.get(i), right);
				if (q == null || !q.quad)
					continue;
				float sign = right ? -1 : 1;
				for (int corner : right ? new int[] { TR_SR, TR_ER } : new int[] { TR_SL, TR_EL })
				{
					float[] p = q.vertex[corner];
					// the nearest inner edge, from this step outward both ways
					float best = Float.MAX_VALUE, z = p[2], tan = 0;
					for (int way = -1; way <= 1; way += 2)
					{
						float reach = 0;
						for (int k = way < 0 ? 0 : 1; k < n && reach <= QUAD_REACH; k++)
						{
							int j = ((i + way * k) % n + n) % n;
							float[] a = from[j], b = to[j];
							float dx = b[0] - a[0], dy = b[1] - a[1], lg = dx * dx + dy * dy;
							float t = lg > 0 ? Math.max(0, Math.min(1, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / lg)) : 0;
							float ex = a[0] + dx * t - p[0], ey = a[1] + dy * t - p[1];
							float d = ex * ex + ey * ey;
							if (d < best)
							{
								best = d;
								z = a[2] + (b[2] - a[2]) * t;
								tan = tilt[j][0] + (tilt[j][1] - tilt[j][0]) * t;
							}
							reach += length[j];
						}
					}
					if (best < Float.MAX_VALUE)
						p[2] = z + sign * (float) q.quadBank * (float) Math.sqrt(best) * tan;
				}
				// its segment's side heights, where it has them (CSR, experimental)
				if (outside(q))
					sideHeights(q, right);
				else
					slopes(q);
			}
		}
	}

	/** @return the main step's border on that side, or the step itself when it has none: what the side is outside of */
	private static Seg innerEdge(Seg m, boolean right)
	{
		Seg e = right ? m.rside : m.lside;
		return e != null && (e.type2 == TR_RBORDER || e.type2 == TR_LBORDER) ? e : m;
	}

	/** @return the main step's side on that side, outside its border if it has one; null when there is none */
	private static Seg sideOf(Seg m, boolean right)
	{
		Seg e = right ? m.rside : m.lside;
		if (e != null && (e.type2 == TR_RBORDER || e.type2 == TR_LBORDER))
			e = right ? e.rside : e.lside;
		return e != null && (e.type2 == TR_RSIDE || e.type2 == TR_LSIDE) ? e : null;
	}

	/** @return whether the segment's side is a spline side SplineSides has moved (CSR, experimental) */
	private boolean splineSide(Segment segment, int side)
	{
		SegmentSide part = side == TR_SIDE_RGT ? segment.getRight() : segment.getLeft();
		return trackContext.getVariableBorderWidth() && part.isSplineSide() && part.getSideOutline() != null;
	}

	/**
	 * Adds a main segment's border, side and barrier on one side, as AddSides does. A
	 * spline side (quad) has its corners from the points, and its widths are how far
	 * apart its inner and outer corners are.
	 */
	private void addSides(Seg m, int side, GameSides.State state, int type, Point3D[] points, int o, int step, int steps, boolean quad)
	{
		boolean right = side == TR_SIDE_RGT;
		Seg inner = m;

		// a border's width can change along the segment (CSR, experimental), like a side's
		float bsw0 = (float) state.borderStartWidth, bew0 = (float) state.borderEndWidth;
		float kbw = (bew0 - bsw0) / (float) steps;
		float bsw = bsw0 + (float) step * kbw;
		float bew = bsw0 + (float) (step + 1) * kbw;
		if (bsw != 0 || bew != 0)
		{
			Seg b = element(m, inner, right ? TR_RBORDER : TR_LBORDER, type, bsw, bew,
				points[o + (right ? RIGHT_BORDER_START_RIGHT : LEFT_BORDER_START_LEFT)],
				points[o + (right ? RIGHT_BORDER_END_RIGHT : LEFT_BORDER_END_LEFT)]);
			// and its height, the same way (CSR, experimental): a curb whose segment sets
			// "height" and whose widths differ has heights in proportion to its widths, worked out
			// for the whole segment (GameSides), so each step keeps the segment's slope
			float bsh0 = (float) state.borderStartHeight, beh0 = (float) state.borderEndHeight;
			float kbh = (beh0 - bsh0) / (float) steps;
			b.startHeight = bsh0 + (float) step * kbh;
			b.endHeight = bsh0 + (float) (step + 1) * kbh;
			b.height = b.startHeight;
			b.style = "plan".equals(state.borderStyle) ? TR_PLAN : "curb".equals(state.borderStyle) ? TR_CURB : TR_WALL;
			if (b.style == TR_PLAN)
				b.height = b.startHeight = b.endHeight = 0;
			b.Kyh = (b.endHeight - b.startHeight) / (m.type == TR_STR ? b.length : b.arc);
			setSurface(b, state.borderSurface);
			// the CSR loader links a border back to its main segment
			if (game == GameType.CARS_SPORTS_RACING)
			{
				if (right)
					b.lside = m;
				else
					b.rside = m;
			}
			inner = b;
		}

		float sw0 = (float) state.sideStartWidth, ew0 = (float) state.sideEndWidth;
		float kew = (ew0 - sw0) / (float) steps;
		float sw = sw0 + (float) step * kew;
		float ew = sw0 + (float) (step + 1) * kew;
		Point3D outerStart = points[o + (right ? RIGHT_SIDE_START_RIGHT : LEFT_SIDE_START_LEFT)];
		Point3D outerEnd = points[o + (right ? RIGHT_SIDE_END_RIGHT : LEFT_SIDE_END_LEFT)];
		if (quad)
		{
			sw = (float) outerStart.distance(points[o + (right ? Segment.RIGHT_SIDE_START_LEFT : Segment.LEFT_SIDE_START_RIGHT)]);
			ew = (float) outerEnd.distance(points[o + (right ? Segment.RIGHT_SIDE_END_LEFT : Segment.LEFT_SIDE_END_RIGHT)]);
		}
		if (sw != 0 || ew != 0)
		{
			Seg s = element(m, inner, right ? TR_RSIDE : TR_LSIDE, type, sw, ew, outerStart, outerEnd);
			if (quad)
			{
				s.quad = true;
				s.quadBank = type;
				s.Kyi = 0;
			}
			s.style = TR_PLAN;
			setSurface(s, state.sideSurface);
			// its inner edge drifts if the border tapers (CSR) or the track's width
			// changes: element worked out its Kyi
		}

		Barrier barrier = new Barrier();
		barrier.style = barrierStyle(state.barrierStyle);
		barrier.width = (float) state.barrierWidth;
		barrier.height = (float) state.barrierHeight;
		barrier.surface = state.barrierSurface;
		m.barrier[side] = barrier;
	}

	/** @return a border or side outside inner: its outer corners from the editor's points, its heights as AddSides makes them */
	private Seg element(Seg m, Seg inner, int type2, int bankType, float startWidth, float endWidth, Point3D outerStart, Point3D outerEnd)
	{
		boolean right = type2 == TR_RBORDER || type2 == TR_RSIDE;
		Seg e = new Seg();
		e.name = m.name;
		e.id = m.id;
		e.type = m.type;
		e.type2 = type2;
		e.startWidth = startWidth;
		e.endWidth = endWidth;
		e.width = Math.min(startWidth, endWidth);
		e.angleXS = inner.angleXS * (float) bankType;
		e.angleXE = inner.angleXE * (float) bankType;
		e.angleZS = m.angleZS;
		e.angleZE = m.angleZE;
		e.arc = m.arc;
		e.centerX = m.centerX;
		e.centerY = m.centerY;
		float tanS = (float) Math.tan(inner.angleXS), tanE = (float) Math.tan(inner.angleXE);
		if (right)
		{
			copy(e.vertex[TR_SL], inner.vertex[TR_SR]);
			copy(e.vertex[TR_EL], inner.vertex[TR_ER]);
			setXY(e.vertex[TR_SR], outerStart);
			setXY(e.vertex[TR_ER], outerEnd);
			e.vertex[TR_SR][2] = e.vertex[TR_SL][2] - (float) bankType * startWidth * tanS;
			e.vertex[TR_ER][2] = e.vertex[TR_EL][2] - (float) bankType * endWidth * tanE;
			if (m.type != TR_STR)
			{
				e.radiusl = inner.radiusr;
				e.radiusr = m.type == TR_LFT ? e.radiusl + startWidth : e.radiusl - startWidth;
			}
			inner.rside = e;
		}
		else
		{
			copy(e.vertex[TR_SR], inner.vertex[TR_SL]);
			copy(e.vertex[TR_ER], inner.vertex[TR_EL]);
			setXY(e.vertex[TR_SL], outerStart);
			setXY(e.vertex[TR_EL], outerEnd);
			e.vertex[TR_SL][2] = e.vertex[TR_SR][2] + (float) bankType * startWidth * tanS;
			e.vertex[TR_EL][2] = e.vertex[TR_ER][2] + (float) bankType * endWidth * tanE;
			if (m.type != TR_STR)
			{
				e.radiusr = inner.radiusl;
				e.radiusl = m.type == TR_LFT ? e.radiusr - startWidth : e.radiusr + startWidth;
			}
			inner.lside = e;
		}
		if (m.type == TR_STR)
		{
			e.length = m.length;
		}
		else
		{
			e.radius = (e.radiusl + e.radiusr) / 2;
			e.length = e.radius * e.arc;
		}
		slopes(e);
		e.Kyl = (endWidth - startWidth) / (m.type == TR_STR ? e.length : e.arc);
		// its inner edge is inner's outer one, which drifts when inner's width changes:
		// the main track's right edge by -Kyi, its left edge and a border's outer edge
		// by Kyl + Kyi (all 0 when no width changes)
		float drift = inner == m && right ? -m.Kyi : inner.Kyl + inner.Kyi;
		// a step that doesn't turn has no Kyl (0 / 0): no drift then
		e.Kyi = Float.isNaN(drift) || Float.isInfinite(drift) ? 0 : drift;
		return e;
	}

	/** Sets the slopes RtTrackHeightL uses: along the right edge and of the banking. */
	private static void slopes(Seg s)
	{
		float along = s.type == TR_STR ? s.length : s.arc;
		if (along == 0)
			return;
		s.Kzl = (s.vertex[TR_ER][2] - s.vertex[TR_SR][2]) / along;
		s.Kzw = (s.angleXE - s.angleXS) / along;
	}

	private void setSurface(Seg s, String name)
	{
		s.surface = name;
		Surface surface = name == null ? null : RoadTexture.findSurface(trackContext, name);
		double roughness = surface == null || Double.isNaN(surface.getRoughness()) ? 0 : surface.getRoughness();
		double wavelength = surface == null || Double.isNaN(surface.getRoughnessWavelength()) ? 1 : surface.getRoughnessWavelength();
		s.kRoughness = (float) (roughness / 2);
		s.kRoughWaveLen = (float) (2 * Math.PI / wavelength);
	}

	private int barrierStyle(String style)
	{
		if ("fence".equals(style))
			return TR_FENCE;
		if ("fence1".equals(style))
			return TR_FENCE1;
		if ("fence2".equals(style))
			return TR_FENCE2;
		if ("no barrier".equals(style))
			return TR_NO_BARRIER;
		return TR_WALL;
	}

	private static int bankType(String type)
	{
		return type == null || type.equals("level") ? 0 : 1;
	}

	/** Marks the barriers at the pit buildings, and the pit lane sides, as the game's InitPits does. */
	private void markPits()
	{
		Pits pits = trackContext.getTrackData().getMainTrack().getPits();
		if (pits == null)
			return;
		// the games take any side but "right" as left, and right when there's none
		boolean right = pits.getSide() == null || "right".equals(pits.getSide());
		int side = right ? TR_SIDE_RGT : TR_SIDE_LFT;
		Seg entry = first(pits.getEntry()), exit = last(pits.getExit());
		Seg start = first(pits.getStart()), end = last(pits.getEnd());

		if (game == GameType.TORCS)
		{
			if (entry == null || exit == null || start == null || end == null)
				return;
			// the pit lane: its side has TR_PIT, and its barrier is the pit buildings
			for (Seg m = start; ; m = m.next)
			{
				m.barrier[side] = copyWithStyle(m.barrier[side], TR_PITBUILDING);
				Seg s = m.side(side);
				if (s != null)
				{
					s.raceInfo |= TR_PIT;
					if (s.side(side) != null)
						s.side(side).raceInfo |= TR_PIT;
				}
				if (m == end)
					break;
			}
			return;
		}

		// Speed Dreams and CSR: from the pit buildings start up to (not including) their end
		Seg buildingsStart = null, buildingsEnd = null;
		if (start != null)
		{
			buildingsStart = pits.getStartBuildings() == null ? start : first(pits.getStartBuildings());
			if (buildingsStart == null)
				buildingsStart = start;
		}
		if (end != null)
		{
			buildingsEnd = pits.getStopBuildings() == null ? end : last(pits.getStopBuildings());
			if (buildingsEnd == null)
				buildingsEnd = end;
		}
		if (buildingsStart == null || buildingsEnd == null)
			return;
		for (Seg m = buildingsStart; m != buildingsEnd; m = m.next)
		{
			m.barrier[side] = copyWithStyle(m.barrier[side], TR_PITBUILDING);
			Seg s = m.side(side);
			if (s != null && s.side(side) != null)
				s.side(side).raceInfo |= TR_PITBUILD;
			if (m.next == buildingsStart)
				break;
		}
	}

	/** The segment's "marks" as the track loader reads them: numbers separated by ';', as strtol reads them. */
	private static int[] marks(String text)
	{
		if (text == null)
			return null;
		List<Integer> marks = new ArrayList<Integer>();
		for (String token : text.split(";"))
			if (!token.isEmpty())
				marks.add(strtol(token));
		if (marks.isEmpty())
			return null;
		int[] result = new int[marks.size()];
		for (int i = 0; i < result.length; i++)
			result[i] = marks.get(i);
		return result;
	}

	/** strtol(s, NULL, 0): decimal, 0x hexadecimal or 0 octal, up to the first character that doesn't fit; 0 when none does */
	private static int strtol(String s)
	{
		int i = 0, n = s.length();
		while (i < n && Character.isWhitespace(s.charAt(i)))
			i++;
		boolean negative = false;
		if (i < n && (s.charAt(i) == '+' || s.charAt(i) == '-'))
			negative = s.charAt(i++) == '-';
		int radix = 10;
		if (i + 1 < n && s.charAt(i) == '0' && (s.charAt(i + 1) == 'x' || s.charAt(i + 1) == 'X') && i + 2 < n && Character.digit(s.charAt(i + 2), 16) >= 0)
		{
			radix = 16;
			i += 2;
		}
		else if (i < n && s.charAt(i) == '0')
			radix = 8;
		long value = 0;
		for (; i < n; i++)
		{
			int d = Character.digit(s.charAt(i), radix);
			if (d < 0)
				break;
			value = value * radix + d;
			if (value > Integer.MAX_VALUE)
				value = Integer.MAX_VALUE;
		}
		return (int) (negative ? -value : value);
	}

	/** @return the track's length: its main segments' */
	/**
	 * Where the game's origin is here: the loader moves the track so its
	 * smallest x, y and z are 0, so a point the game reads in its own
	 * coordinates (a start light's corners) is that much further here. As the
	 * loader finds them: from 0, the corners of the road, the borders and the
	 * sides, and 36 points along each edge of a curve.
	 */
	public float[] gameOrigin()
	{
		float[] min = { 0, 0, 0 };
		for (Seg main : segs)
		{
			Seg[] chain = { main, main.rside, main.rside == null ? null : main.rside.rside,
				main.lside, main.lside == null ? null : main.lside.lside };
			for (Seg seg : chain)
			{
				if (seg == null)
					continue;
				for (float[] v : seg.vertex)
					for (int i = 0; i < 3; i++)
						min[i] = Math.min(min[i], v[i]);
				if (seg.type == TR_LFT || seg.type == TR_RGT)
				{
					float sign = seg.type == TR_LFT ? 1 : -1;
					for (int edge : new int[] { TR_SL, TR_SR })
					{
						float[] v = seg.vertex[edge];
						double r = Math.hypot(v[0] - seg.centerX, v[1] - seg.centerY);
						double a0 = Math.atan2(v[1] - seg.centerY, v[0] - seg.centerX);
						for (int j = 1; j <= 36; j++)
						{
							double a = a0 + sign * seg.arc * j / 36;
							min[0] = (float) Math.min(min[0], seg.centerX + r * Math.cos(a));
							min[1] = (float) Math.min(min[1], seg.centerY + r * Math.sin(a));
						}
					}
				}
			}
		}
		return min;
	}

	public float length()
	{
		float length = 0;
		for (Seg seg : segs)
			length += seg.length;
		return length;
	}

	/** RtTrackSideNormalG: the horizontal normal into the track at a side (TR_RGT or TR_LFT) of the segment, near (x, y). */
	public static float[] sideNormal(Seg seg, float x, float y, int side)
	{
		float nx, ny;
		if (seg.type == TR_STR)
		{
			// rgtSideNormal: across the segment from its right side
			nx = (float) -Math.sin(seg.angleZS);
			ny = (float) Math.cos(seg.angleZS);
			if (side != TR_RGT)
			{
				nx = -nx;
				ny = -ny;
			}
		}
		else
		{
			// away from the center at the outer side, toward it at the inner one
			boolean outer = side == seg.type;
			nx = outer ? x - seg.centerX : seg.centerX - x;
			ny = outer ? y - seg.centerY : seg.centerY - y;
			float lg = 1.0f / (float) Math.sqrt(nx * nx + ny * ny);
			nx *= lg;
			ny *= lg;
		}
		return new float[] { nx, ny };
	}

	/** A local position: toStart along the segment (a length on a straight, an angle in a curve), toRight across it. */
	public static final class LocalPos
	{
		public Seg		seg;
		public float	toStart, toRight;
	}

	/**
	 * RtTrackGlobal2Local with TR_LPOS_SEGMENT: the main segment, searched for from
	 * start, that (x, y) is along, then the border or side it is on with toRight
	 * from that one's right side.
	 */
	public static LocalPos global2Local(Seg start, float x, float y)
	{
		LocalPos p = new LocalPos();
		Seg seg = start;
		int depl = 0;
		// the search only goes one way once it has moved: it ends
		for (int guard = 0; ; guard++)
		{
			boolean found;
			if (seg.type == TR_STR)
			{
				float dx = x - seg.vertex[TR_SR][0], dy = y - seg.vertex[TR_SR][1];
				float cos = (float) Math.cos(seg.angleZS), sin = (float) Math.sin(seg.angleZS);
				float ts = dx * cos + dy * sin;
				p.seg = seg;
				p.toStart = ts;
				p.toRight = dy * cos - dx * sin;
				found = !(ts < 0 && depl < 1) && !(ts > seg.length && depl > -1);
				if (ts < 0 && depl < 1)
				{
					seg = seg.prev;
					depl = -1;
				}
				else if (ts > seg.length && depl > -1)
				{
					seg = seg.next;
					depl = 1;
				}
			}
			else
			{
				boolean left = seg.type == TR_LFT;
				float dx = x - seg.centerX, dy = y - seg.centerY;
				float a2 = seg.arc / 2.0f;
				// angle[TR_CS]: the start's direction from the center
				float cs = (float) (left ? seg.angleZS - Math.PI / 2 : seg.angleZS + Math.PI / 2);
				float theta = (float) (left ? Math.atan2(dy, dx) - (cs + a2) : cs - a2 - Math.atan2(dy, dx));
				while (theta > Math.PI)
					theta -= (float) (2 * Math.PI);
				while (theta < -Math.PI)
					theta += (float) (2 * Math.PI);
				float r = (float) Math.sqrt(dx * dx + dy * dy);
				p.seg = seg;
				p.toStart = theta + a2;
				p.toRight = left ? seg.radiusr - r : r - seg.radiusr;
				found = !(theta < -a2 && depl < 1) && !(theta > a2 && depl > -1);
				if (theta < -a2 && depl < 1)
				{
					seg = seg.prev;
					depl = -1;
				}
				else if (theta > a2 && depl > -1)
				{
					seg = seg.next;
					depl = 1;
				}
			}
			if (found || guard > 2 * 100000)
				break;
		}
		seg = p.seg;
		// variable track width: the right edge drifts along the segment
		p.toRight -= seg.Kyi * p.toStart;
		float mainWidth = width(seg, p.toStart);

		// the border or side it is on
		float toLeft = mainWidth - p.toRight;
		if (p.toRight < 0 && seg.rside != null)
		{
			Seg side = seg.rside;
			p.seg = side;
			p.toRight += width(side, p.toStart);
			if (p.toRight < 0 && side.rside != null)
			{
				p.seg = side.rside;
				p.toRight += width(side.rside, p.toStart);
			}
		}
		else if (toLeft < 0 && seg.lside != null)
		{
			Seg side = seg.lside;
			p.seg = side;
			float curWidth = width(side, p.toStart);
			p.toRight -= mainWidth;
			toLeft += curWidth;
			if (toLeft < 0 && side.lside != null)
			{
				p.toRight -= curWidth;
				p.seg = side.lside;
			}
		}
		// spline sides (CSR, experimental): off the road and its borders, the point
		// can be in a quad step of another main step than the one it is across from,
		// as a side's steps fan out past a tight curve's center
		if (seg.quadSides != null && p.seg.type2 != TR_MAIN && p.seg.type2 != TR_LBORDER && p.seg.type2 != TR_RBORDER)
		{
			boolean in = false;
			for (Seg q : seg.quadSides)
			{
				float[] uv = quadInverse(q, x, y);
				if (uv != null && uv[0] >= -1e-4f && uv[0] <= 1 + 1e-4f && uv[1] >= -1e-4f && uv[1] <= 1 + 1e-4f)
				{
					quadPlace(p, q, uv);
					in = true;
					break;
				}
			}
			// beyond the spline side, on its hand: past its outline. Its main step's side
			// isn't where the point is (the side was built from where the spline is, not
			// from its width), so the side it goes on from is the quad step whose outer
			// edge is nearest, carried on outward
			if (!in && p.seg.quad)
			{
				boolean right = p.seg.type2 == TR_RSIDE;
				Seg nearest = null;
				float[] nearestUV = null;
				float best = Float.MAX_VALUE;
				for (Seg q : seg.quadSides)
				{
					if ((q.type2 == TR_RSIDE) != right)
						continue;
					float d = outerEdgeDistance(q, right, x, y);
					if (d < best)
					{
						float[] uv = quadInverse(q, x, y);
						if (uv == null)
							continue;
						best = d;
						nearest = q;
						nearestUV = uv;
					}
				}
				if (nearest != null)
				{
					// along its outer edge where it is nearest, and across as far out as it is
					nearestUV[0] = Math.max(0, Math.min(1, nearestUV[0]));
					quadPlace(p, nearest, nearestUV);
				}
			}
		}
		return p;
	}

	/** Puts p in the quad step q, uv along and across it as fractions (see quadFractions). */
	private static void quadPlace(LocalPos p, Seg q, float[] uv)
	{
		float along = q.type == TR_STR ? q.length : q.arc;
		p.seg = q;
		p.toStart = uv[0] * along;
		p.toRight = uv[1] * width(q, p.toStart);
	}

	/** @return how far (x, y) is from the quad step's outer edge, m */
	private static float outerEdgeDistance(Seg q, boolean right, float x, float y)
	{
		float[] a = q.vertex[right ? TR_SR : TR_SL], b = q.vertex[right ? TR_ER : TR_EL];
		float dx = b[0] - a[0], dy = b[1] - a[1], lg = dx * dx + dy * dy;
		float t = lg > 0 ? Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / lg)) : 0;
		return (float) Math.hypot(a[0] + dx * t - x, a[1] + dy * t - y);
	}

	/** RtTrackHeightG: the height of the road or side at (x, y), from the main segment seg. */
	public float heightG(Seg seg, float x, float y)
	{
		LocalPos p = global2Local(seg, x, y);
		return heightL(p.seg, p.toStart, p.toRight);
	}

	/** Where trackgen puts the pit buildings: the pits' side and length, and each pit's place. */
	/** the most pits the editor places and shows (see PitLayout.fits): far more than any track has */
	public static final int	MAX_PITS	= 500;

	public static final class PitLayout
	{
		/** TR_RGT or TR_LFT */
		public int					side;
		public float				len;
		/**
		 * how many pits the game places: more than the pits here when it is more
		 * than MAX_PITS (a pit length far too short for the pit lane, or a pit lane
		 * far too long, from a broken value in the file)
		 */
		public int					fits;
		/** Speed Dreams' "no building" pits, with a low wall instead of buildings */
		public boolean				noBuilding;
		/** each pit's start, on its main segment: toStart is a length, also in a curve, as trackgen has it */
		public final List<LocalPos>	pits	= new ArrayList<LocalPos>();
		/**
		 * where the last pit ends: the segment (its name, as all its steps have),
		 * how far into it and how long it is, as the game measures them; null
		 * when not all the pits were placed
		 */
		public String				endName;
		public float				endInto, endLength;
		/** the segment after the one the last pit ends in */
		public String				nextName;
		/** "stop buildings" (or the pit end); the pit end in TORCS */
		public String				stopName;
		/** Speed Dreams and CSR: whether stopName is a stop buildings segment the track sets, not the pit end used for one */
		public boolean				stopSet	= true;
		public boolean				torcs;
		/** Speed Dreams and CSR: the pits go on past the end of the pit end segment, where there's no pit lane */
		public boolean				pastPitEnd;
		public String				pitEndName;
		/**
		 * Speed Dreams and CSR: how many steps the stop buildings segment has, and
		 * how long its first is; the game leaves out the barrier along all but the
		 * last
		 */
		public int					stopSteps	= 1;
		public float				stopStepLength;
		/** the segment the first pit starts in, at its start */
		public String				firstName;
		/** how far the finish line is from the start of the first pit, when the pits go across it; NaN when they don't */
		public float				toLine	= Float.NaN;

		/**
		 * @return what's wrong with where the pits start, or null: trackgen starts the
		 *         pit side's texture again at the finish line, so when the pits go
		 *         across it, the pit boxes after it only line up with the pits when
		 *         the line is a whole number of pits from where they start
		 */
		public String lineProblem()
		{
			if (Float.isNaN(toLine))
				return null;
			double rest = toLine % len;
			if (rest < 0.01 || len - rest < 0.01)
				return null;
			return String.format("The finish line is %.2f m from the start of the pits in %s, which isn't a multiple of the pit length (%.2f m). "
				+ "Trackgen restarts the pit side's texture at the line, so the pit boxes after it don't line up with the pits "
				+ "(start the pits %.2f m earlier or %.2f m later)", toLine, firstName, len, len - rest, rest);
		}

		/** @return what's wrong with where the pits start and end, or null */
		public String problem()
		{
			String line = lineProblem(), end = endProblem();
			return line == null ? end : end == null ? line : line + ".<br>" + end;
		}

		/**
		 * @return whether the pits fill whole segments: the last pit ends at a
		 *         segment's end, and that segment is the pit end in TORCS, which
		 *         is part of the pits' stretch; in Speed Dreams and CSR the stop
		 *         buildings segment isn't, so it is the next one
		 */
		public boolean endsOnStop()
		{
			return endsOnStopSegment() && (torcs || stopSteps <= 1);
		}

		/** @return whether the last pit ends at the end of the segment before the stop buildings one (the pit end in TORCS) */
		public boolean endsOnStopSegment()
		{
			if (endName == null)
				return true;
			if (Math.abs(endInto - endLength) >= 0.005f || pastPitEnd)
				return false;
			return torcs ? endName.equals(stopName) : nextName != null && nextName.equals(stopName);
		}

		/**
		 * @return the segment the pit buildings end in, as a message names it: the stop
		 *         buildings segment, or the pit end when the track sets none
		 */
		private String stopText()
		{
			return stopSet ? "the stop buildings segment " + stopName
				: "the pit end " + stopName + " (no stop buildings segment is set, so the pit buildings end there)";
		}

		/** @return what to set the stop buildings segment to: the segment after the pits */
		private String stopFix()
		{
			return (stopSet ? "the stop buildings segment should be " : "the stop buildings segment should be set to ") + nextName
				+ ", the next one, cut to one step";
		}

		/** @return what's wrong with where the last pit ends, or null */
		public String endProblem()
		{
			if (endsOnStop())
				return null;
			String past = pastPitEnd ? String.format(", past the end of the pit end %s, so the pit lane doesn't reach the last pits", pitEndName) : "";
			if (Math.abs(endInto - endLength) >= 0.005f)
				return String.format("The last pit ends %.2f m into %s (%.2f m long), not at the end of a segment", endInto, endName, endLength) + past;
			if (pastPitEnd)
				return String.format("The last pit ends at the end of %s", endName) + past;
			String stop = stopText();
			if (endsOnStopSegment())
				return String.format("%s has %d steps. The game omits the barrier along all but the last step, "
					+ "so the barrier is missing for %.2f m after the pits", Character.toUpperCase(stop.charAt(0)) + stop.substring(1), stopSteps,
					(stopSteps - 1) * stopStepLength);
			if (torcs)
				return String.format("The last pit ends at the end of %s, not of the pit end %s", endName, stopName);
			// the game draws the barrier along the last step of the stop buildings segment
			if (endName.equals(stopName))
				return String.format("The last pit ends at the end of %s, so the game draws %s's barrier %s, inside the last pit building: %s",
					stop, stopName, stopSteps > 1 ? String.format("along its last step (%.2f m)", stopStepLength) : "all along it, through its pits",
					stopFix());
			return String.format("The last pit ends at the end of %s, so %s, not %s: the game leaves out the barrier up to the last step "
				+ "of the stop buildings segment, after the pits", endName, stopFix(), stopSet ? stopName : "the pit end " + stopName);
		}
	}

	/**
	 * The pits trackgen draws buildings for, as its initPits places them, with the
	 * count the game's track loader works out; null when there are none.
	 */
	public PitLayout pitBuildings()
	{
		return pitLayout(false);
	}

	/**
	 * The pits the game draws doors or low walls for, as its track loader places
	 * them: those with buildings, and Speed Dreams' "no building" pits; null when
	 * there are none.
	 */
	public PitLayout pitPlaces()
	{
		return pitLayout(true);
	}

	private PitLayout pitLayout(boolean noBuilding)
	{
		Pits pits = trackContext.getTrackData().getMainTrack().getPits();
		if (pits == null)
			return null;
		Seg entry = first(pits.getEntry()), exit = last(pits.getExit());
		Seg start = first(pits.getStart()), end = last(pits.getEnd());
		// the loader only sets the pits up with all four
		if (entry == null || exit == null || start == null || end == null)
			return null;
		PitLayout layout = new PitLayout();
		layout.torcs = game == GameType.TORCS;
		layout.side = pits.getSide() == null || "right".equals(pits.getSide()) ? TR_RGT : TR_LFT;
		layout.len = (float) (Double.isNaN(pits.getLength()) ? 15.0 : pits.getLength());
		if (!(layout.len > 0))
			return null;
		float trackLength = length();

		Seg first;
		int count;
		if (game == GameType.TORCS)
		{
			// as many as fit from the pit start to the pit end
			first = start;
			count = pitCount(start, end, layout.len, trackLength);
			layout.stopName = end.name;
		}
		else
		{
			// only the pit style with buildings; as many as fit along the buildings, at most "max pits"
			int style = pits.getStyle() == Integer.MAX_VALUE ? 1 : pits.getStyle();
			// TR_PIT_ON_TRACK_SIDE, or TR_PIT_NO_BUILDING, which places them the same way
			layout.noBuilding = style == 3;
			if (style != 1 && !(noBuilding && layout.noBuilding))
				return null;
			Seg buildingsStart = pits.getStartBuildings() == null ? null : first(pits.getStartBuildings());
			if (buildingsStart == null)
				buildingsStart = start;
			Seg buildingsEnd = pits.getStopBuildings() == null ? null : last(pits.getStopBuildings());
			// without one (or one the game doesn't find) the pit buildings end at the pit end
			layout.stopSet = buildingsEnd != null;
			if (buildingsEnd == null)
				buildingsEnd = end;
			int nPitSeg = pitCount(buildingsStart, buildingsEnd, layout.len, trackLength);
			int nMaxPits = Math.min(nPitSeg, pits.getMaxPits() == Integer.MAX_VALUE ? nPitSeg : pits.getMaxPits());
			first = buildingsStart;
			count = Math.min(nPitSeg, nMaxPits);
			layout.stopName = buildingsEnd.name;
			// its steps: the game's buildingsEnd is the last
			Seg firstStep = buildingsEnd;
			for (int guard = 0; firstStep.prev != buildingsEnd && buildingsEnd.name != null
				&& buildingsEnd.name.equals(firstStep.prev.name) && guard < 100000; guard++)
			{
				firstStep = firstStep.prev;
				layout.stopSteps++;
			}
			layout.stopStepLength = firstStep.length;
			// whether the last pit ends past the pit lane, measured from the pit start
			// by adding up the segments' lengths, as the pits are placed
			double offset = distance(start, buildingsStart);
			double lane = distance(start, end) + end.length;
			layout.pastPitEnd = offset + (double) count * layout.len > lane + 0.01;
			layout.pitEndName = end.name;
		}

		// only MAX_PITS of them are placed, and so shown: a building, door and number
		// for each of millions would use all the memory (Check reports the count)
		layout.fits = count;
		count = Math.min(count, MAX_PITS);

		// initPits: one after the other from the start, "to start" a length even in a curve
		Seg curMainSeg = first.prev;
		boolean changeSeg = true;
		float toStart = 0, offset = 0;
		Seg curPitSeg = null;
		int i = 0;
		for (int guard = 0; i < count && guard < 1000000; guard++)
		{
			if (changeSeg)
			{
				changeSeg = false;
				offset = 0;
				curMainSeg = curMainSeg.next;
				curPitSeg = layout.side == TR_RGT ? curMainSeg.rside : curMainSeg.lside;
				if (curPitSeg == null)
					return layout.pits.isEmpty() ? null : layout;
				Seg outer = layout.side == TR_RGT ? curPitSeg.rside : curPitSeg.lside;
				if (outer != null)
				{
					offset = curPitSeg.width;
					curPitSeg = outer;
				}
				if (toStart >= curMainSeg.length)
				{
					toStart -= curMainSeg.length;
					changeSeg = true;
					continue;
				}
			}
			LocalPos pos = new LocalPos();
			pos.seg = curMainSeg;
			pos.toStart = toStart;
			float out = -offset - width(curPitSeg, toStart);
			// to the right of the right side, or as far left of the left one
			pos.toRight = layout.side == TR_RGT ? out : curMainSeg.width - out;
			layout.pits.add(pos);
			toStart += layout.len;
			if (toStart >= curMainSeg.length)
			{
				toStart -= curMainSeg.length;
				changeSeg = true;
			}
			i++;
		}
		if (i == count && count > 0)
			pitsEnd(layout, curMainSeg, toStart, changeSeg);
		if (!layout.pits.isEmpty())
		{
			LocalPos firstPit = layout.pits.get(0);
			layout.firstName = firstPit.seg.name;
			float toLine = trackLength - (firstPit.seg.lgfromstart + firstPit.toStart);
			// only when the pits start before the line and end after it
			if (toLine >= 0.01f && toLine <= trackLength - 0.01f && toLine <= layout.pits.size() * layout.len - 0.01f)
				layout.toLine = toLine;
		}
		return layout.pits.isEmpty() ? null : layout;
	}

	/** @return the length of the segments from one up to (not including) another, going on */
	private static double distance(Seg from, Seg to)
	{
		double length = 0;
		Seg s = from;
		for (int guard = 0; s != to && guard < 1000000; guard++, s = s.next)
			length += s.length;
		return length;
	}

	/** Where the last pit ends, from where the next one would start */
	private static void pitsEnd(PitLayout layout, Seg seg, float toStart, boolean changeSeg)
	{
		if (changeSeg)
			seg = seg.next;
		for (int guard = 0; toStart > seg.length && guard < 100000; guard++)
		{
			toStart -= seg.length;
			seg = seg.next;
		}
		// at the start of a segment is at the end of the one before
		if (toStart < 0.001f)
		{
			seg = seg.prev;
			toStart = seg.length;
		}
		// in the segment, whose steps all have its name
		float before = 0, after = 0;
		Seg s = seg.prev;
		for (int guard = 0; s != seg && seg.name != null && seg.name.equals(s.name) && guard < 100000; guard++, s = s.prev)
			before += s.length;
		s = seg.next;
		for (int guard = 0; s != seg && seg.name != null && seg.name.equals(s.name) && guard < 100000; guard++, s = s.next)
			after += s.length;
		layout.endName = seg.name;
		layout.endInto = before + toStart;
		layout.endLength = before + seg.length + after;
		// the segment after its last step
		s = seg;
		for (int guard = 0; s.next != seg && seg.name != null && seg.name.equals(s.next.name) && guard < 100000; guard++)
			s = s.next;
		layout.nextName = s.next.name;
	}

	/** @return how many pits of length len fit from the start of one segment to the end of another */
	private static int pitCount(Seg from, Seg to, float len, float trackLength)
	{
		double length = from.lgfromstart > to.lgfromstart
			? trackLength - from.lgfromstart + to.lgfromstart + to.length
			: to.lgfromstart + to.length - from.lgfromstart;
		return (int) ((length + len / 2.0) / len);
	}

	private static Barrier copyWithStyle(Barrier barrier, int style)
	{
		Barrier b = new Barrier();
		b.style = style;
		b.width = barrier.width;
		b.height = barrier.height;
		b.surface = barrier.surface;
		return b;
	}

	/** @return the first step of the last run of segments with this name, as the game's search finds it */
	private Seg first(String name)
	{
		if (name == null)
			return null;
		Seg s = segs.get(segs.size() - 1);
		boolean found = false;
		for (int i = 0; i <= segs.size(); i++)
		{
			if (name.equals(s.name))
				found = true;
			else if (found)
				return s.next;
			s = s.prev;
		}
		return found ? s.next : null;
	}

	/** @return the last step of the last segment with this name */
	private Seg last(String name)
	{
		if (name == null)
			return null;
		Seg s = segs.get(segs.size() - 1);
		for (int i = 0; i <= segs.size(); i++)
		{
			if (name.equals(s.name))
				return s;
			s = s.prev;
		}
		return null;
	}

	/** CSR: a border's height toStart along it (its height elsewhere: start and end are the same) */
	public static float height(Seg seg, float toStart)
	{
		return seg.startHeight + toStart * seg.Kyh;
	}

	/** @return how far along (u) and across from its right edge (v) a point is in a quad step, as fractions */
	private static float[] quadFractions(Seg seg, float toStart, float toRight)
	{
		float along = seg.type == TR_STR ? seg.length : seg.arc;
		float w = width(seg, toStart);
		return new float[] { along != 0 ? toStart / along : 0, w > 0 ? toRight / w : 0 };
	}

	/**
	 * @return the height of the point u along and v across a quad step: on it, from
	 *         its corners; beyond its outer edge, the outer edge's there carried on
	 *         outward at the side's tilt (level, or the road's: angleXS and angleXE
	 *         have its bank type), as a side built from its width goes on
	 */
	private static float quadHeight(Seg seg, float[] uv)
	{
		boolean right = seg.type2 == TR_RSIDE;
		float u = uv[0], v = uv[1];
		float beyond = right ? -v : v - 1;
		if (!(beyond > 0))
			return quadCoordinate(seg, uv, 2);
		float[] edge = { u, right ? 0 : 1 };
		float out = beyond * width(seg, u * (seg.type == TR_STR ? seg.length : seg.arc));
		float tan = (float) Math.tan(seg.angleXS + (seg.angleXE - seg.angleXS) * u);
		// a right side goes down where the road tilts up to the left, as element builds it
		return quadCoordinate(seg, edge, 2) + (right ? -out : out) * tan;
	}

	/** @return coordinate k (x, y or z) of the point u along and v across a quad step */
	private static float quadCoordinate(Seg seg, float[] uv, int k)
	{
		float u = uv[0], v = uv[1];
		float right = seg.vertex[TR_SR][k] + (seg.vertex[TR_ER][k] - seg.vertex[TR_SR][k]) * u;
		float left = seg.vertex[TR_SL][k] + (seg.vertex[TR_EL][k] - seg.vertex[TR_SL][k]) * u;
		return right + (left - right) * v;
	}

	/**
	 * @return the fractions along (u) and across (v) a quad step that (x, y) is at:
	 *         the four-sided shape's equations solved exactly (a quadratic in v), the
	 *         root inside it, or else the nearer one; null when there is none
	 */
	static float[] quadInverse(Seg seg, float x, float y)
	{
		double ax = seg.vertex[TR_SR][0], ay = seg.vertex[TR_SR][1];
		double ex = seg.vertex[TR_ER][0] - ax, ey = seg.vertex[TR_ER][1] - ay;
		double fx = seg.vertex[TR_SL][0] - ax, fy = seg.vertex[TR_SL][1] - ay;
		double gx = ax - seg.vertex[TR_ER][0] + seg.vertex[TR_EL][0] - seg.vertex[TR_SL][0];
		double gy = ay - seg.vertex[TR_ER][1] + seg.vertex[TR_EL][1] - seg.vertex[TR_SL][1];
		double hx = x - ax, hy = y - ay;
		double k2 = gx * fy - gy * fx, k1 = ex * fy - ey * fx + hx * gy - hy * gx, k0 = hx * ey - hy * ex;
		double[] roots;
		if (Math.abs(k2) < 1e-9 * (Math.abs(k1) + 1e-12))
			roots = Math.abs(k1) < 1e-15 ? new double[0] : new double[] { -k0 / k1 };
		else
		{
			double w = k1 * k1 - 4 * k0 * k2;
			// a double root (the point on a line where the shape's sides would meet)
			// can come out a little below 0 from the corners' float rounding
			if (w < -1e-4 * (k1 * k1 + Math.abs(4 * k0 * k2)))
				return null;
			w = Math.sqrt(Math.max(0, w));
			roots = new double[] { (-k1 - w) / (2 * k2), (-k1 + w) / (2 * k2) };
		}
		float[] best = null;
		double bestOut = Double.MAX_VALUE;
		for (double v : roots)
		{
			double dx = ex + gx * v, dy = ey + gy * v;
			double u = Math.abs(dx) > Math.abs(dy) ? (hx - fx * v) / dx : (hy - fy * v) / dy;
			if (Double.isNaN(u) || Double.isInfinite(u))
				continue;
			// how far outside the shape the root is
			double out = Math.max(0, Math.max(-u, u - 1)) + Math.max(0, Math.max(-v, v - 1));
			if (out < bestOut)
			{
				bestOut = out;
				best = new float[] { (float) u, (float) v };
			}
		}
		return best;
	}

	// RtTrackGetWidth
	public static float width(Seg seg, float toStart)
	{
		return Math.abs(seg.startWidth + toStart * seg.Kyl);
	}

	/**
	 * RtTrackLocal2Global with TR_TORIGHT: toStart is a length on a straight and an angle
	 * in a curve. Kyi is CSR's: the inner edge of a side outside a tapered border drifts.
	 */
	public static float[] local2Global(Seg seg, float toStart, float toRight)
	{
		if (seg.quad)
		{
			float[] uv = quadFractions(seg, toStart, toRight);
			return new float[] { quadCoordinate(seg, uv, 0), quadCoordinate(seg, uv, 1) };
		}
		boolean leftKind = seg.type2 == TR_MAIN || seg.type2 == TR_LSIDE || seg.type2 == TR_LBORDER;
		boolean rightKind = seg.type2 == TR_RSIDE || seg.type2 == TR_RBORDER;
		float x, y;
		switch (seg.type)
		{
		case TR_STR:
		{
			float tr = leftKind ? toRight + seg.Kyi * toStart : rightKind ? toRight - (seg.Kyl + seg.Kyi) * toStart : 0;
			float cos = (float) Math.cos(seg.angleZS), sin = (float) Math.sin(seg.angleZS);
			x = seg.vertex[TR_SR][0] + toStart * cos - tr * sin;
			y = seg.vertex[TR_SR][1] + toStart * sin + tr * cos;
			break;
		}
		case TR_LFT:
		{
			float a = seg.angleZS + toStart;
			float r = leftKind ? seg.radiusr - seg.Kyi * toStart - toRight
				: rightKind ? seg.radiusl + seg.Kyi * toStart + seg.startWidth + seg.Kyl * toStart - toRight : 0;
			x = seg.centerX + r * (float) Math.sin(a);
			y = seg.centerY - r * (float) Math.cos(a);
			break;
		}
		default:
		{
			float a = seg.angleZS - toStart;
			float r = leftKind ? seg.radiusr + seg.Kyi * toStart + toRight
				: rightKind ? seg.radiusl - seg.Kyi * toStart - seg.startWidth - seg.Kyl * toStart + toRight : 0;
			x = seg.centerX - r * (float) Math.sin(a);
			y = seg.centerY + r * (float) Math.cos(a);
			break;
		}
		}
		return new float[] { x, y };
	}

	/**
	 * RtTrackHeightL: the height of the road or side, with the surface's roughness and a
	 * curb's height. CSR's uses a border's width where the point is (it can taper).
	 */
	public float heightL(Seg seg, float toStart, float toRight)
	{
		boolean csr = game == GameType.CARS_SPORTS_RACING;
		float tr = toRight;
		if (tr < 0 && seg.rside != null)
		{
			seg = seg.rside;
			tr += csr ? width(seg, toStart) : seg.width;
			if (tr < 0 && seg.rside != null)
			{
				seg = seg.rside;
				tr += width(seg, toStart);
			}
		}
		else if (tr > (seg.type2 == TR_MAIN ? width(seg, toStart) : seg.width) && seg.lside != null)
		{
			// the main track's width where the point is (variable track width)
			tr -= seg.type2 == TR_MAIN ? width(seg, toStart) : seg.width;
			seg = seg.lside;
			if (tr > (csr ? width(seg, toStart) : seg.width) && seg.lside != null)
			{
				tr -= width(seg, toStart);
				seg = seg.lside;
			}
		}
		if (seg.quad)
			return quadHeight(seg, quadFractions(seg, toStart, tr));
		float lg = seg.type == TR_STR ? toStart : toStart * seg.radius;
		float base = seg.vertex[TR_SR][2] + toStart * seg.Kzl;
		float angle = seg.angleXS + toStart * seg.Kzw;
		if (game == GameType.TORCS)
		{
			float height = base + tr * (float) Math.tan(angle);
			if (seg.style == TR_CURB)
			{
				float alpha = seg.type2 == TR_RBORDER ? seg.width - tr : tr;
				float roughness = seg.kRoughness * (float) Math.sin(seg.kRoughWaveLen * lg);
				return height + alpha * (seg.height + roughness) / seg.width;
			}
			return height + seg.kRoughness * (float) Math.sin(seg.kRoughWaveLen * tr) * (float) Math.sin(seg.kRoughWaveLen * lg);
		}
		if (seg.style == TR_CURB)
		{
			// CSR: a curb can taper, so its width where the point is
			float w = csr ? width(seg, toStart) : seg.width;
			if (csr && w < 0.001f)
				return base + tr * (float) Math.tan(angle);
			// CSR: a curb is as high as it is where the point is, over its width there:
			// its heights can differ, and one whose segment sets "height" and whose
			// widths differ has heights in proportion to them (addSides), so it keeps
			// the slope of its wide end
			float slope = (float) Math.atan2(csr ? height(seg, toStart) : seg.height, w);
			if (seg.type2 == TR_RBORDER)
			{
				float alpha = w - tr;
				float noise = seg.kRoughness * (float) Math.sin(seg.kRoughWaveLen * lg) * alpha / w;
				return base + tr * (float) Math.tan(angle) + alpha * slope + noise;
			}
			return base + tr * ((float) Math.tan(angle) + slope) + seg.kRoughness * (float) Math.sin(seg.kRoughWaveLen * lg) * tr / w;
		}
		return base + tr * (float) Math.tan(angle) + seg.kRoughness * (float) Math.sin(seg.kRoughWaveLen * tr) * (float) Math.sin(seg.kRoughWaveLen * lg);
	}

	private static void set(float[] v, Point3D p)
	{
		v[0] = (float) p.x;
		v[1] = (float) p.y;
		v[2] = (float) p.z;
	}

	private static void setXY(float[] v, Point3D p)
	{
		v[0] = (float) p.x;
		v[1] = (float) p.y;
	}

	private static void copy(float[] to, float[] from)
	{
		to[0] = from[0];
		to[1] = from[1];
		to[2] = from[2];
	}

	/**
	 * A track camera: where the game puts it, how high it is above the ground there,
	 * and the middle of the road it films, all along it and halfway.
	 */
	public static final class CameraView
	{
		public final String		name;
		public final float[]	eye;
		public final float		height;
		public final float[][]	filmed;
		public final float[]	target;

		CameraView(String name, float[] eye, float height, float[][] filmed, float[] target)
		{
			this.name = name;
			this.eye = eye;
			this.height = height;
			this.filmed = filmed;
			this.target = target;
		}
	}

	/**
	 * The track's cameras where the game's track loader puts them (ReadTrack4): "to
	 * start" along and "to right" across the first part of their segment ("to start"
	 * is an angle in a curve), "height" above the ground there. Each looks at the
	 * middle of the road it films, from its "fov start" segment up to its "fov end"
	 * one. A camera whose segment isn't in the track is left out.
	 */
	public List<CameraView> cameras(List<Camera> cameras)
	{
		List<CameraView> views = new ArrayList<CameraView>();
		if (cameras == null)
			return views;
		for (Camera camera : cameras)
		{
			Seg seg = firstStep(camera.getSegment());
			if (seg == null)
				continue;
			float toStart = cameraToStart(camera, seg);
			float toRight = (float) orZero(camera.getToRight());
			float[] xy = local2Global(seg, toStart, toRight);
			float height = (float) orZero(camera.getHeight());
			float[] eye = { xy[0], xy[1], heightL(seg, toStart, toRight) + height };

			// the segments it films, as the loader gives them the camera
			Seg start = firstStep(camera.getFovStart()), end = firstStep(camera.getFovEnd());
			if (start == null)
				start = seg;
			List<Seg> filmed = new ArrayList<Seg>();
			float length = 0;
			Seg s = start;
			do
			{
				filmed.add(s);
				length += s.length;
				s = s.next;
			}
			while (s != end && s != start);
			// the middle of the road along it, and halfway
			int n = (int) Math.min(400, Math.max(2, Math.ceil(length / 2)));
			float[][] points = new float[n + 1][];
			for (int i = 0; i <= n; i++)
				points[i] = middle(filmed, length * i / n);
			views.add(new CameraView(camera.getName(), eye, height, points, middle(filmed, length / 2)));
		}
		return views;
	}

	/**
	 * @return a camera's "to start" as the game reads it once the editor saves it
	 *         (GfParmGetCurNum): in SI units, an angle in radians in a curve, 0
	 *         when missing. One without a known unit is saved in degrees in a
	 *         curve.
	 */
	public float cameraToStart(Camera camera, Seg seg)
	{
		double value = camera.getToStart();
		if (Double.isNaN(value))
			return 0;
		String units = camera.isToStartUnitsKnown() ? camera.getToStartUnits() : seg.type == TR_STR ? null : "deg";
		return (float) (units == null ? value : GfParmNumbers.toSI(units, value, game, null));
	}

	/**
	 * @return where the game puts a camera: x, y, the height of the ground there,
	 *         and its height above it. On the first segment when its segment isn't
	 *         in the track, as the game does.
	 */
	public float[] cameraEye(Camera camera)
	{
		Seg seg = firstStep(camera.getSegment());
		if (seg == null)
			seg = segs.get(0);
		float toStart = cameraToStart(camera, seg);
		float toRight = (float) orZero(camera.getToRight());
		float[] xy = local2Global(seg, toStart, toRight);
		return new float[] { xy[0], xy[1], heightL(seg, toStart, toRight), (float) orZero(camera.getHeight()) };
	}

	/**
	 * @return the camera that films each main segment, as the game's loader gives
	 *         them: from its "fov start" segment up to its "fov end" one (all of
	 *         the track when they're the same), a later camera taking over from an
	 *         earlier one, the first segment for a name that isn't in the track.
	 *         Null where no camera films.
	 */
	public Camera[] cameraOwners(List<Camera> cameras)
	{
		Camera[] owners = new Camera[segs.size()];
		if (cameras == null)
			return owners;
		for (Camera camera : cameras)
		{
			Seg start = firstStep(camera.getFovStart()), end = firstStep(camera.getFovEnd());
			if (start == null)
				start = segs.get(0);
			if (end == null)
				end = segs.get(0);
			Seg s = start;
			do
			{
				owners[s.id] = camera;
				s = s.next;
			}
			while (s != end && s != start);
		}
		return owners;
	}

	/** @return the main segment (step) this far from the start line */
	public Seg segAt(double distance)
	{
		int low = 0, high = segs.size() - 1;
		while (low < high)
		{
			int middle = (low + high + 1) / 2;
			if (segs.get(middle).lgfromstart <= distance)
				low = middle;
			else
				high = middle - 1;
		}
		return segs.get(low);
	}

	/** @return the point in the middle of the road this far along the segments */
	private float[] middle(List<Seg> segments, float distance)
	{
		Seg s = segments.get(segments.size() - 1);
		for (Seg f : segments)
		{
			if (distance <= f.length)
			{
				s = f;
				break;
			}
			distance -= f.length;
		}
		distance = Math.max(0, Math.min(distance, s.length));
		float along = s.type == TR_STR ? distance : distance / s.radius;
		float across = width(s, along) / 2;
		float[] xy = local2Global(s, along, across);
		return new float[] { xy[0], xy[1], heightL(s, along, across) };
	}

	/** @return the first step of the named segment: the one its id names */
	public Seg firstStep(String name)
	{
		if (name != null)
			for (Seg seg : segs)
				if (name.equals(seg.name))
					return seg;
		return null;
	}

	private static double orZero(double value)
	{
		return Double.isNaN(value) ? 0 : value;
	}
}
