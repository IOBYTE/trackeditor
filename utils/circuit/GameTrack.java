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
	/** CSR, experimental: a barrier nothing is drawn for, but that the cars still hit */
	public static final int	TR_INVISIBLE	= 8;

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
		/**
		 * CSR, experimental: a border step's strips past its own slice out to its edge
		 * (BorderStrip), each as wide and high as it is at the step's start and end, as
		 * CSR's loader is to have them; null for none
		 */
		public java.util.List<BorderStrip>	strips;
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
		 * The main track: its right half at the step's start, from the center line to the
		 * right edge (with variable track width it needn't be half the width; see
		 * centerToRight)
		 */
		public float		rightHalf;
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
	/**
	 * CSR, experimental: its trackgen builds the barrier walls square to the sides'
	 * edges, mitred where they bend, their ends square (the header's "wall width"
	 * "edge"; see wallOuter)
	 */
	public final boolean				wallsSquare;
	private final TrackContext			trackContext;

	private GameTrack(TrackContext trackContext)
	{
		this.trackContext = trackContext;
		game = trackContext.getGameType();
		MainTrack mainTrack = trackContext.getTrackData().getMainTrack();
		width = (float) mainTrack.getValidWidth();
		double step = trackContext.getTrackData().getTerrainGeneration().getTrackStep();
		trackStep = (float) (Double.isNaN(step) || step <= 0 ? (game == GameType.TORCS ? 5.0 : 10.0) : step);
		wallsSquare = game == GameType.CARS_SPORTS_RACING && Header.WALL_WIDTH_EDGE.equals(trackContext.getTrackData().getHeader().getWallWidth());
	}

	/** @return the outermost side of a main segment on a side (TR_SIDE_RGT or TR_SIDE_LFT) */
	public static Seg outerSide(Seg mseg, int side)
	{
		Seg seg = mseg;
		while (seg.side(side) != null)
			seg = seg.side(side);
		return seg;
	}

	/** @return how far along a segment its end is: its length, or a curve's arc */
	private static double segEnd(Seg seg)
	{
		return seg.type == TR_STR ? seg.length : seg.arc;
	}

	/** @return the outer edge of an outermost side, where a barrier wall stands, at toStart */
	private static double[] wallEdge(Seg seg, int side, double toStart)
	{
		float[] p = local2Global(seg, (float) toStart, side == TR_SIDE_RGT ? 0 : width(seg, (float) toStart));
		return new double[] { p[0], p[1] };
	}

	/** @return the outer edge's normal at toStart, away from the road: square to the edge */
	private static double[] wallNormal(Seg seg, int side, double toStart)
	{
		double tx, ty;
		if (seg.type == TR_STR)
		{
			// a straight side's edge is straight: from its start to its end
			int s = side == TR_SIDE_RGT ? TR_SR : TR_SL, e = side == TR_SIDE_RGT ? TR_ER : TR_EL;
			tx = seg.vertex[e][0] - seg.vertex[s][0];
			ty = seg.vertex[e][1] - seg.vertex[s][1];
		}
		else
		{
			// a curve's: its tangent, from points either side (within the segment)
			double end = segEnd(seg), d = Math.min(0.01, end / 4);
			double[] a = wallEdge(seg, side, Math.max(0, toStart - d)), b = wallEdge(seg, side, Math.min(end, toStart + d));
			tx = b[0] - a[0];
			ty = b[1] - a[1];
		}
		double l = Math.hypot(tx, ty);
		if (l <= 0)
			return new double[] { 0, 0 };
		// right of the direction of travel for the right side, left of it for the left
		return side == TR_SIDE_RGT ? new double[] { ty / l, -tx / l } : new double[] { -ty / l, tx / l };
	}

	/**
	 * @return whether the barrier wall on a side goes on from main segment a into b
	 *         without an end: both walls the same width and height, neither by the pit
	 *         building, and the sides' edges meeting
	 */
	private static boolean wallJoins(Seg a, Seg b, int side)
	{
		Barrier ba = a.barrier[side], bb = b.barrier[side];
		if (ba.style != TR_WALL || bb.style != TR_WALL || ba.width != bb.width || ba.height != bb.height)
			return false;
		Seg sa = outerSide(a, side), sb = outerSide(b, side);
		if ((sa.raceInfo & TR_PITBUILD) != 0 || (sb.raceInfo & TR_PITBUILD) != 0)
			return false;
		double[] ea = wallEdge(sa, side, segEnd(sa)), eb = wallEdge(sb, side, 0);
		return Math.abs(ea[0] - eb[0]) <= 0.001 && Math.abs(ea[1] - eb[1]) <= 0.001;
	}

	/**
	 * CSR trackgen's barrier wall's outer face (wallOuter): square to the road, as the
	 * games build it, or with wallsSquare square to the side's edge, mitred where the
	 * wall goes on into the next segment or from the one before, so both put the same
	 * point there.
	 *
	 * @param mseg the main segment
	 * @param seg its outermost side on the side
	 * @param toStart a length on a straight, an angle in a curve
	 * @return the outer face's x and y there
	 */
	public float[] wallOuter(Seg mseg, Seg seg, int side, float toStart, Barrier barrier)
	{
		float w = barrier.width;
		if (!wallsSquare)
			return local2Global(seg, toStart, side == TR_SIDE_RGT ? -w : width(seg, toStart) + w);
		double end = segEnd(seg);
		double[] e = wallEdge(seg, side, toStart), n = wallNormal(seg, side, toStart), m = n;
		Seg before = null, after = null;
		if (toStart <= 0 && wallJoins(mseg.prev, mseg, side))
		{
			before = outerSide(mseg.prev, side);
			after = seg;
		}
		else if (toStart >= end && wallJoins(mseg, mseg.next, side))
		{
			before = seg;
			after = outerSide(mseg.next, side);
		}
		if (before != null)
		{
			// a join: the bisector of the two edges' normals, the same point from either segment
			double[] nb = wallNormal(before, side, segEnd(before)), na = wallNormal(after, side, 0);
			double[] eb = wallEdge(before, side, segEnd(before)), ea = wallEdge(after, side, 0);
			e = new double[] { (eb[0] + ea[0]) / 2, (eb[1] + ea[1]) / 2 };
			double mx = nb[0] + na[0], my = nb[1] + na[1], l = Math.hypot(mx, my);
			if (l > 1e-9)
			{
				mx /= l;
				my /= l;
				// as far out as keeps each face the width from the other (no further than
				// twice it, at a join turning 120 degrees or more)
				double c = Math.max(0.5, mx * na[0] + my * na[1]);
				m = new double[] { mx / c, my / c };
			}
			else
				m = na;
		}
		return new float[] { (float) (e[0] + w * m[0]), (float) (e[1] + w * m[1]) };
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
				m.rightHalf = (float) rightHalf;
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
					addSides(m, side, sides[side], bankType[side], points, o, step, steps);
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
	 * heights differ because only one of them has side heights (CSR, experimental),
	 * makes the other one that height, so the side has no crack across it there.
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
				// the one with side heights keeps its height
				if (outside(a) == outside(b))
					continue;
				boolean keepA = outside(a);
				Seg moved = keepA ? b : a;
				(keepA ? pb : pa)[2] = (keepA ? pa : pb)[2];
				tilt(moved);
				slopes(moved);
			}
		}
	}

	/** @return the main step's side on that side, outside its border if it has one; null when there is none */
	private static Seg sideOf(Seg m, boolean right)
	{
		Seg e = right ? m.rside : m.lside;
		if (e != null && (e.type2 == TR_RBORDER || e.type2 == TR_LBORDER))
			e = right ? e.rside : e.lside;
		return e != null && (e.type2 == TR_RSIDE || e.type2 == TR_LSIDE) ? e : null;
	}

	/** Adds a main segment's border, side and barrier on one side, as AddSides does. */
	private void addSides(Seg m, int side, GameSides.State state, int type, Point3D[] points, int o, int step, int steps)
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
			// CSR, experimental: its strips, their widths and heights at the step's ends
			// along the segment as the border's are
			if (state.hasBorderStrips())
			{
				b.strips = new java.util.ArrayList<BorderStrip>();
				for (BorderStrip strip : state.borderStrips)
					b.strips.add(strip.between((double) step / steps, (double) (step + 1) / steps));
			}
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
		// CSR, experimental: with edge mode spline, the side's width follows its tangents at the step's
		// ends, as the editor draws it (GameSides.State.sideWidthAt)
		if (state.sideSpline)
		{
			sw = (float) state.sideWidthAt((double) step / steps);
			ew = (float) state.sideWidthAt((double) (step + 1) / steps);
		}
		Point3D outerStart = points[o + (right ? RIGHT_SIDE_START_RIGHT : LEFT_SIDE_START_LEFT)];
		Point3D outerEnd = points[o + (right ? RIGHT_SIDE_END_RIGHT : LEFT_SIDE_END_LEFT)];
		if (sw != 0 || ew != 0)
		{
			Seg s = element(m, inner, right ? TR_RSIDE : TR_LSIDE, type, sw, ew, outerStart, outerEnd);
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
		if (GameSides.INVISIBLE.equals(style))
			return TR_INVISIBLE;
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

	/**
	 * Where the game's origin is here: the loader moves the track so its
	 * smallest x, y and z are 0, so a point the game reads in its own
	 * coordinates (a start light's corners) is that much further here. As the
	 * loader finds them: from 0, the corners of the road, the borders and the
	 * sides, and 36 points along each edge of a curve.
	 */
	public float[] gameOrigin()
	{
		float[] bounds = gameBounds();
		return new float[] { bounds[0], bounds[1], bounds[2] };
	}

	/**
	 * @return the game's bounds in the editor's frame, as the track loader finds
	 *         them (see gameOrigin): the lowest x, y and z, then the highest, each
	 *         from 0. The game moves the track by the lowest (its origin), so its
	 *         track min is 0 and its max the highest less the lowest.
	 */
	public float[] gameBounds()
	{
		float[] min = { 0, 0, 0 };
		float[] max = { 0, 0, 0 };
		for (Seg main : segs)
		{
			Seg[] chain = { main, main.rside, main.rside == null ? null : main.rside.rside,
				main.lside, main.lside == null ? null : main.lside.lside };
			for (int c = 0; c < chain.length; c++)
			{
				Seg seg = chain[c];
				if (seg == null)
					continue;
				for (int k = 0; k < seg.vertex.length; k++)
				{
					float[] v = seg.vertex[k];
					// x and y as the loader finds them: only at the end, the road's two
					// corners and a border's or side's outer one (its start is where the
					// piece before ended, unless its width jumps there, and the loader
					// doesn't look at it then either); its heights at every corner
					boolean xy = c == 0 ? k == TR_EL || k == TR_ER : k == (c <= 2 ? TR_ER : TR_EL);
					for (int i = xy ? 0 : 2; i < 3; i++)
					{
						min[i] = Math.min(min[i], v[i]);
						max[i] = Math.max(max[i], v[i]);
					}
				}
			}
			if (main.type == TR_LFT || main.type == TR_RGT)
				arcBounds(main, min, max);
		}
		return new float[] { min[0], min[1], min[2], max[0], max[1], max[2] };
	}

	/**
	 * Adds a curve's points along its arcs to the bounds, as the loader (track4.cpp)
	 * finds them, 36 along each from its start: the road's edges at radii going from
	 * their start's to their end's; a border's or side's outer edge at its widest all
	 * along (the loader's innerR plus or minus maxWidth or bmax), the further out of
	 * its start's and end's radius. A radius is signed, as the loader's: an edge
	 * past the curve's center has a negative one, and its points are across the center.
	 */
	private static void arcBounds(Seg main, float[] min, float[] max)
	{
		double cx = main.centerX, cy = main.centerY;
		float sign = main.type == TR_LFT ? 1 : -1;
		// the road's middle's way from the center, at the start and the end: a radius is along it
		double[] us = unit((main.vertex[TR_SL][0] + main.vertex[TR_SR][0]) / 2 - cx, (main.vertex[TR_SL][1] + main.vertex[TR_SR][1]) / 2 - cy);
		double[] ue = unit((main.vertex[TR_EL][0] + main.vertex[TR_ER][0]) / 2 - cx, (main.vertex[TR_EL][1] + main.vertex[TR_ER][1]) / 2 - cy);
		if (us == null || ue == null)
			return;
		double a0 = Math.atan2(us[1], us[0]);
		// the road's edges
		for (int[] edge : new int[][] { { TR_SL, TR_EL }, { TR_SR, TR_ER } })
		{
			double rs = radius(main.vertex[edge[0]], cx, cy, us), re = radius(main.vertex[edge[1]], cx, cy, ue);
			for (int j = 1; j <= 36; j++)
				arcPoint(cx, cy, rs + (re - rs) * j / 36.0, a0 + sign * main.arc * j / 36.0, min, max);
		}
		// each side's borders and sides: their outer edge at its widest
		for (int side = 0; side < 2; side++)
		{
			int outerStart = side == 0 ? TR_SR : TR_SL, outerEnd = side == 0 ? TR_ER : TR_EL, innerStart = side == 0 ? TR_SL : TR_SR;
			for (Seg piece = main.side(side); piece != null; piece = piece.side(side))
			{
				double rs = radius(piece.vertex[outerStart], cx, cy, us), re = radius(piece.vertex[outerEnd], cx, cy, ue);
				double in = radius(piece.vertex[innerStart], cx, cy, us);
				double r = rs >= in ? Math.max(rs, re) : Math.min(rs, re);
				for (int j = 1; j <= 36; j++)
					arcPoint(cx, cy, r, a0 + sign * main.arc * j / 36.0, min, max);
			}
		}
	}

	/** @return a corner's signed radius: how far it is from the center along way (the road's middle's way from it) */
	private static double radius(float[] v, double cx, double cy, double[] way)
	{
		return (v[0] - cx) * way[0] + (v[1] - cy) * way[1];
	}

	private static double[] unit(double x, double y)
	{
		double l = Math.hypot(x, y);
		return l > 1e-9 ? new double[] { x / l, y / l } : null;
	}

	private static void arcPoint(double cx, double cy, double r, double a, float[] min, float[] max)
	{
		double x = cx + r * Math.cos(a), y = cy + r * Math.sin(a);
		min[0] = (float) Math.min(min[0], x);
		min[1] = (float) Math.min(min[1], y);
		max[0] = (float) Math.max(max[0], x);
		max[1] = (float) Math.max(max[1], y);
	}

	/** @return the track's length: its main segments' */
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
		return p;
	}

	/** RtTrackHeightG: the height of the road or side at (x, y), from the main segment seg. */
	public float heightG(Seg seg, float x, float y)
	{
		LocalPos p = global2Local(seg, x, y);
		return heightL(p.seg, p.toStart, p.toRight);
	}

	/** the most pits the editor places and shows (see PitLayout.fits): far more than any track has */
	public static final int	MAX_PITS	= 500;

	/** Where trackgen puts the pit buildings: the pits' side and length, and each pit's place. */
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
		/** each pit's start, on its main segment: toStart is a length, also in a curve (see global) */
		public final List<LocalPos>	pits	= new ArrayList<LocalPos>();
		/**
		 * CSR: a pit in a curve is placed by an angle, its length along the curve
		 * over the radius; TORCS and Speed Dreams use the length as an angle there,
		 * which puts the pit far from where it is
		 */
		public boolean				angles;

		/** @return where a point of a pit is: along its main segment from the pit's start, m, and to its right, as the game places it */
		public float[] global(LocalPos pit, float along, float toRight)
		{
			float toStart = angles && pit.seg.type != TR_STR && pit.seg.radius > 0 ? along / pit.seg.radius : along;
			return local2Global(pit.seg, toStart, toRight);
		}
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
		/**
		 * how far the finish line is from the start of the first pit, when the pits go
		 * across it; NaN when they don't, or when it doesn't matter where the line is
		 * (TrackContext.getPitsLineUpAtStart)
		 */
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
			// (the game adds up the lap in single precision: a centimeter or so off over a long one)
			if (rest < 0.02 || len - rest < 0.02)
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
		layout.angles = game == GameType.CARS_SPORTS_RACING;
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
		Seg curPitSeg = null, borderSeg = null;
		int i = 0;
		for (int guard = 0; i < count && guard < 1000000; guard++)
		{
			if (changeSeg)
			{
				changeSeg = false;
				offset = 0;
				borderSeg = null;
				curMainSeg = curMainSeg.next;
				curPitSeg = layout.side == TR_RGT ? curMainSeg.rside : curMainSeg.lside;
				if (curPitSeg == null)
					return layout.pits.isEmpty() ? null : layout;
				Seg outer = layout.side == TR_RGT ? curPitSeg.rside : curPitSeg.lside;
				if (outer != null)
				{
					offset = curPitSeg.width;
					borderSeg = curPitSeg;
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
			// CSR: the pit side's and border's widths where the pit starts, by an angle in a curve (their widths change
			// per radian there); TORCS and Speed Dreams: the side's at the length as an angle, the border's narrowest
			float along = layout.angles && curMainSeg.type != TR_STR && curMainSeg.radius > 0 ? toStart / curMainSeg.radius : toStart;
			if (layout.angles && borderSeg != null)
				offset = width(borderSeg, along);
			float out = -offset - width(curPitSeg, along);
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
			// only when the pits start before the line and end after it, and trackgen starts their texture again there
			if (trackContext.getPitsLineUpAtStart() && toLine >= 0.01f && toLine <= trackLength - 0.01f && toLine <= layout.pits.size() * layout.len - 0.01f)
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

	// RtTrackGetWidth
	public static float width(Seg seg, float toStart)
	{
		return Math.abs(seg.startWidth + toStart * seg.Kyl);
	}

	/**
	 * @return how far the main track's center line is from its right edge, toStart along
	 *         the step (a length on a straight, an angle in a curve): its right half, which
	 *         changes along the step as the right edge drifts (Kyi). Halfway across only
	 *         when the halves are the same.
	 */
	public static float centerToRight(Seg seg, float toStart)
	{
		return seg.rightHalf - seg.Kyi * toStart;
	}

	/**
	 * RtTrackLocal2Global with TR_TORIGHT: toStart is a length on a straight and an angle
	 * in a curve. Kyi is CSR's: the inner edge of a side outside a tapered border drifts.
	 */
	public static float[] local2Global(Seg seg, float toStart, float toRight)
	{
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
	 * RtTrackHeightL: the height of the road or side as the physics has it, with the
	 * surface's roughness and a curb's height. CSR's uses a border's width where the
	 * point is (it can taper).
	 */
	public float heightL(Seg seg, float toStart, float toRight)
	{
		return heightL(seg, toStart, toRight, true);
	}

	/**
	 * The height of the road or side as trackgen builds it: heightL with a curb's
	 * height but without the surface's roughness. The roughness is a ripple the
	 * physics adds for the cars, not part of the shape: an edge between two points is
	 * straight, so it could only move the points, and by different amounts where two
	 * steps meet, as each step starts the ripple again.
	 *
	 * @param seg the segment the point is on, or the main segment it's next to
	 * @param toStart how far along the segment: m on a straight, rad in a turn
	 * @param toRight how far from the segment's right edge, m
	 * @return the height, m
	 */
	public float shapeL(Seg seg, float toStart, float toRight)
	{
		return heightL(seg, toStart, toRight, false);
	}

	/**
	 * The height of the road or side at (x, y) as trackgen builds it (see shapeL).
	 *
	 * @param seg the main segment to look for the point from
	 * @param x where the point is
	 * @param y where the point is
	 * @return the height, m
	 */
	public float shapeG(Seg seg, float x, float y)
	{
		LocalPos p = global2Local(seg, x, y);
		return shapeL(p.seg, p.toStart, p.toRight);
	}

	/**
	 * The height of the road or side, with the surface's roughness or without.
	 *
	 * @param seg the segment the point is on, or the main segment it's next to
	 * @param toStart how far along the segment: m on a straight, rad in a turn
	 * @param toRight how far from the segment's right edge, m
	 * @param rough with the surface's roughness (heightL) or without (shapeL)
	 * @return the height, m
	 */
	private float heightL(Seg seg, float toStart, float toRight, boolean rough)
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
		float lg = seg.type == TR_STR ? toStart : toStart * seg.radius;
		float base = seg.vertex[TR_SR][2] + toStart * seg.Kzl;
		float angle = seg.angleXS + toStart * seg.Kzw;
		// how high the roughness ripples: not at all in the shape
		float ripple = rough ? seg.kRoughness : 0;
		if (game == GameType.TORCS)
		{
			float height = base + tr * (float) Math.tan(angle);
			if (seg.style == TR_CURB)
			{
				float alpha = seg.type2 == TR_RBORDER ? seg.width - tr : tr;
				float roughness = ripple * (float) Math.sin(seg.kRoughWaveLen * lg);
				return height + alpha * (seg.height + roughness) / seg.width;
			}
			return height + ripple * (float) Math.sin(seg.kRoughWaveLen * tr) * (float) Math.sin(seg.kRoughWaveLen * lg);
		}
		// CSR, experimental: a border with strips, its own slice next to the road and
		// its strips out to its edge: on a curb strip the curb's top, rising from the
		// ground at its inner edge to its height at its outer edge; on a plan, a wall's
		// or a fence's foot the ground (a wall is something cars hit, not ground)
		if (csr && seg.strips != null && (seg.type2 == TR_RBORDER || seg.type2 == TR_LBORDER))
		{
			float w = width(seg, toStart);
			float ground = base + tr * (float) Math.tan(angle);
			double in = seg.type2 == TR_RBORDER ? w - tr : tr;
			double[][] at = stripsAcross(seg, toStart);
			double own = at.length == 0 ? w : at[0][0];
			if (in <= own)
			{
				if (seg.style != TR_CURB || own < 0.001)
					return ground;
				// a curb border's profile over its own slice, and for the physics its ripple
				float h = height(seg, toStart);
				return ground + (float) (in * Math.atan2(h, own)) + ripple * (float) Math.sin(seg.kRoughWaveLen * lg) * (float) (in / own);
			}
			for (int k = 0; k < at.length; k++)
			{
				BorderStrip strip = seg.strips.get(k);
				if (in >= at[k][0] && in <= at[k][1] && strip.isCurb() && at[k][1] - at[k][0] > 0.001)
					return ground + (float) ((in - at[k][0]) / (at[k][1] - at[k][0]) * strip.heightAt(fraction(seg, toStart)));
			}
			return ground;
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
				float noise = ripple * (float) Math.sin(seg.kRoughWaveLen * lg) * alpha / w;
				return base + tr * (float) Math.tan(angle) + alpha * slope + noise;
			}
			return base + tr * ((float) Math.tan(angle) + slope) + ripple * (float) Math.sin(seg.kRoughWaveLen * lg) * tr / w;
		}
		return base + tr * (float) Math.tan(angle) + ripple * (float) Math.sin(seg.kRoughWaveLen * tr) * (float) Math.sin(seg.kRoughWaveLen * lg);
	}

	/** @return how far along its step a point is, toStart of its end, 0 to 1 */
	public static double fraction(Seg seg, float toStart)
	{
		float end = seg.type == TR_STR ? seg.length : seg.arc;
		return end > 0 ? Math.max(0, Math.min(1, toStart / end)) : 0;
	}

	/**
	 * CSR, experimental: where each of a border step's strips is toStart along it:
	 * {inner, outer} in from the border's inner edge, the road's (BorderStrip.across);
	 * none without strips
	 */
	public static double[][] stripsAcross(Seg seg, float toStart)
	{
		if (seg.strips == null)
			return new double[0][];
		return BorderStrip.across(seg.strips, fraction(seg, toStart), width(seg, toStart));
	}

	/** @return a border step's own slice's width toStart along it: its width less its strips' */
	public static float ownWidth(Seg seg, float toStart)
	{
		double[][] at = stripsAcross(seg, toStart);
		return at.length == 0 ? width(seg, toStart) : (float) at[0][0];
	}

	/** @return a point in from a border's inner edge (the road's) as its toRight */
	public static float toRight(Seg border, float toStart, double in)
	{
		return (float) (border.type2 == TR_RBORDER ? width(border, toStart) - in : in);
	}

	/** @return the ground's height under a point of a segment: its plane, without a curb's or the surface's roughness */
	public float groundL(Seg seg, float toStart, float toRight)
	{
		float base = seg.vertex[TR_SR][2] + toStart * seg.Kzl;
		float angle = seg.angleXS + toStart * seg.Kzw;
		return base + toRight * (float) Math.tan(angle);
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
