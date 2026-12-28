/*
 *   SceneCsrSd.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package gui.view3d;

import static utils.circuit.GameTrack.*;

import utils.check.TrackContext;
import utils.circuit.GameTrack.Barrier;
import utils.circuit.GameTrack.Seg;
import utils.GameType;
import utils.circuit.GameTrack;

/**
 * The scene as Speed Dreams' and CSR's trackgen make it (tools/trackgen
 * track.cpp, InitScene): the main track, the right border and side, the left
 * border and side, then the right and left barriers. The two differ in a few
 * places, all kept: Speed Dreams turns the texture of right border walls and
 * of right barriers around, and has the fence1 and fence2 barriers. Both start
 * a new barrier strip, and cap a wall, only where the barriers don't meet.
 */
public class SceneCsrSd extends TrackScene
{
	private final boolean		sd;
	// where the barrier's distance was last measured from; trackgen keeps it from one barrier to the next
	private float				xprev, yprev;

	SceneCsrSd(GameTrack track, TrackContext trackContext)
	{
		super(track, trackContext);
		sd = track.game == GameType.SPEED_DREAMS;
	}

	@Override
	protected void generate()
	{
		runs.clear();
		// CSR: the pit box textures start at pit 1, one tile a pit (TrackScene.pitBox)
		pitTexStart = pitTexLen = 0;
		GameTrack.PitLayout pits = sd ? null : track.pitPlaces();
		if (pits != null && pits.len > 0)
		{
			GameTrack.LocalPos first = pits.pits.get(0);
			pitTexStart = first.seg.lgfromstart + first.toStart;
			pitTexLen = pits.len;
		}
		mainTrack();
		border(TR_SIDE_RGT);
		borderStrips(TR_SIDE_RGT);
		side(TR_SIDE_RGT);
		sideStrips(TR_SIDE_RGT);
		border(TR_SIDE_LFT);
		borderStrips(TR_SIDE_LFT);
		side(TR_SIDE_LFT);
		sideStrips(TR_SIDE_LFT);
		// CSR, experimental: the sides' pieces share their points where they meet, as trackgen's do
		if (!sd && trackContext.getVariableBorderWidth())
			transitions(Part.SIDE);
		rightBarrier();
		leftBarrier();
		furniture();
	}

	/** A border: plan in one strip, curbs in two (top, then the face), walls in three. */
	private void border(int side)
	{
		part = Part.BORDER;
		boolean right = side == TR_SIDE_RGT;
		int borderType = right ? TR_RBORDER : TR_LBORDER;
		Seg lastSeg = null;
		for (int j = 0; j < 3; j++)
		{
			prevTexId = 0;
			startNeeded = true;
			float running = 0;
			String sname = "t" + j + (right ? "RB" : "LB");
			for (int i = 0; i < track.segs.size(); i++)
			{
				Seg mseg = track.segs.get(i);
				Seg seg = mseg.side(side);
				// (CSR, experimental: a border with strips is borderStrips')
				if (seg == null || seg.type2 != borderType || !sd && seg.strips != null)
				{
					startNeeded = true;
					lastSeg = null;
					continue;
				}
				Seg prev = mseg.prev.side(side);
				// CSR compares the widths and heights where the border segments meet (a border can taper)
				if ((lastSeg != null && lastSeg.style != seg.style) || prev == null || !widthsMeet(prev, seg) || !heightsMeet(prev, seg))
					startNeeded = true;
				checkDispList(seg.surface, sname, i, mseg.lgfromstart);
				float curTexSeg = (curTexLink ? mseg.lgfromstart : 0) + curTexOffset;
				float texLen = curTexSeg / curTexSize;
				if (startNeeded || running > LG_STEP_MAX)
				{
					newDispList(false, sname, i);
					running = 0;
					float texMaxT = texMaxT(GameTrack.width(seg, 0));
					// CSR: no start cap where the curb starts with zero width (it starts as a triangle)
					boolean startsCurb = (sd || seg.startWidth > 0) && (prev == null || prev.type2 != borderType ||
						prev.style != TR_CURB || !widthsMeet(prev, seg) || !heightsMeet(prev, seg));
					boolean startsWall = prev == null || prev.type2 != borderType || prev.style != TR_WALL ||
						prev.endHeight < seg.startHeight || prev.width < seg.width;
					float cap = seg.width / curTexSize;
					if (right)
					{
						if (seg.style == TR_CURB && j == 0 && startsCurb)
						{
							setPoint(texLen, 0, seg.vertex[TR_SL], 0);
							setPoint(texLen, texMaxT, seg.vertex[TR_SR], 0);
						}
						if (seg.style == TR_WALL && j == 2 && startsWall)
						{
							float u = sd ? -texLen - cap : texLen - cap;
							setPoint(u, 0.66f, seg.vertex[TR_SL], seg.startHeight);
							setPoint(u, 1.0f, seg.vertex[TR_SL], 0);
						}
					}
					else
					{
						if (seg.style == TR_CURB && j == 1 && startsCurb)
						{
							setPoint(texLen, texMaxT, seg.vertex[TR_SL], 0);
							setPoint(texLen, 0, seg.vertex[TR_SR], 0);
						}
						if (seg.style == TR_WALL && j == 0 && startsWall)
						{
							setPoint(texLen - cap, 1.0f, seg.vertex[TR_SR], 0);
							setPoint(texLen - cap, 0.66f, seg.vertex[TR_SR], seg.startHeight);
						}
					}
					borderSection(seg, right, j, texLen, texMaxT, seg.vertex[TR_SL], seg.vertex[TR_SR], borderHeight(seg, 0, seg.startWidth), 0);
				}
				texLen += texStep(seg, mseg);
				float texStep = texStep(seg, mseg);
				for (float ts : steps(seg, mseg))
				{
					float w = GameTrack.width(seg, ts);
					if (seg.style == TR_CURB && !sd)
						// CSR builds a curb on the ground under it, not on RtTrackHeightL (which has the curb in it)
						borderSection(seg, right, j, texLen, texMaxT(w), ground(seg, ts, w), ground(seg, ts, 0), borderHeight(seg, ts, w), ts);
					else
						borderSection(seg, right, j, texLen, texMaxT(w), point(seg, ts, w), point(seg, ts, 0), borderHeight(seg, ts, w), ts);
					texLen += texStep;
				}
				texLen = (curTexSeg + mseg.length) / curTexSize;
				float texMaxT = texMaxT(GameTrack.width(seg, endToStart(seg)));
				borderSection(seg, right, j, texLen, texMaxT, seg.vertex[TR_EL], seg.vertex[TR_ER], borderHeight(seg, endToStart(seg), seg.endWidth), endToStart(seg));
				Seg next = mseg.next.side(side);
				// CSR: no end cap where the curb ends with zero width (it ends as a triangle)
				boolean endsCurb = (sd || seg.endWidth > 0) && next != null && (next.type2 != borderType ||
					next.style != TR_CURB || !widthsMeet(seg, next) || !heightsMeet(seg, next));
				boolean endsWall = next != null && (next.type2 != borderType || next.style != TR_WALL ||
					next.startHeight < seg.endHeight || next.width < seg.width);
				float cap = seg.width / curTexSize;
				if (right)
				{
					if (seg.style == TR_CURB && j == 0 && endsCurb)
					{
						setPoint(texLen, 0, seg.vertex[TR_EL], 0);
						setPoint(texLen, texMaxT, seg.vertex[TR_ER], 0);
					}
					if (seg.style == TR_WALL && j == 2 && endsWall)
					{
						float u = sd ? -texLen + cap : texLen + cap;
						setPoint(u, 0.66f, seg.vertex[TR_EL], seg.endHeight);
						setPoint(u, 1.0f, seg.vertex[TR_EL], 0);
					}
				}
				else
				{
					if (seg.style == TR_CURB && j == 1 && endsCurb)
					{
						setPoint(texLen, texMaxT, seg.vertex[TR_EL], 0);
						setPoint(texLen, 0, seg.vertex[TR_ER], 0);
					}
					if (seg.style == TR_WALL && j == 0 && endsWall)
					{
						setPoint(texLen + cap, 1.0f, seg.vertex[TR_ER], 0);
						setPoint(texLen + cap, 0.66f, seg.vertex[TR_ER], seg.endHeight);
					}
				}
				startNeeded = false;
				running += seg.length;
				lastSeg = seg;
			}
		}
	}

	/**
	 * CSR, experimental: the borders with strips (BorderStrip), as trackgen builds them:
	 * each slice across the border where BorderStrip.slices puts it, the border's own
	 * first (in its style, height and surface) then each strip, on the border's plane
	 * (ground: a curb's profile is the slice's own, not RtTrackHeightL's), one display
	 * list per slice and part a step:
	 * <ul>
	 * <li>a plan: flat in its surface;</li>
	 * <li>a curb: its top, rising from its inner edge to its height at its outer edge,
	 * then its face down to the plane, capped where it starts and ends;</li>
	 * <li>a wall: its face to the road, its top and its face away from it, capped at its
	 * ends; with a fence, the fence on its top where its position puts it;</li>
	 * <li>a fence: standing on the plane where it is.</li>
	 * </ul>
	 * border() leaves these borders out.
	 */
	private void borderStrips(int side)
	{
		if (sd)
			return;
		part = Part.BORDER;
		boolean right = side == TR_SIDE_RGT;
		int borderType = right ? TR_RBORDER : TR_LBORDER;
		String hand = right ? "R" : "L";
		for (int i = 0; i < track.segs.size(); i++)
		{
			Seg mseg = track.segs.get(i);
			Seg seg = mseg.side(side);
			if (seg == null || seg.type2 != borderType || seg.strips == null)
				continue;
			// the positions along it: its ends and trackgen's steps between
			float end = endToStart(seg);
			float[] between = steps(seg, mseg);
			float[] ts = new float[between.length + 2];
			System.arraycopy(between, 0, ts, 1, between.length);
			ts[ts.length - 1] = end;
			double[][][] at = new double[ts.length][][];
			for (int p = 0; p < ts.length; p++)
				at[p] = utils.circuit.BorderStrip.slices(seg.strips, GameTrack.fraction(seg, ts[p]), GameTrack.width(seg, ts[p]));
			for (int q = 0; q <= seg.strips.size(); q++)
			{
				utils.circuit.BorderStrip strip = q == 0 ? null : seg.strips.get(q - 1);
				String style = q > 0 ? strip.style() : seg.style == TR_CURB ? utils.circuit.BorderStrip.CURB
					: seg.style == TR_WALL ? utils.circuit.BorderStrip.WALL : utils.circuit.BorderStrip.PLAN;
				String surface = q > 0 ? strip.surface(right, seg.surface) : seg.surface;
				float[] heights = new float[ts.length];
				boolean any = false;
				for (int p = 0; p < ts.length; p++)
				{
					heights[p] = q == 0 ? GameTrack.height(seg, ts[p]) : (float) strip.heightAt(GameTrack.fraction(seg, ts[p]));
					any |= at[p][q][1] - at[p][q][0] > 0.001;
				}
				String name = "t" + hand + "BS" + q + "_";
				if (utils.circuit.BorderStrip.FENCE.equals(style))
				{
					fence(seg, right, i, mseg, ts, at, q, 0, 0, strip, name);
					continue;
				}
				if (!any)
					continue;
				if (utils.circuit.BorderStrip.PLAN.equals(style))
					sliceParts(seg, right, i, mseg, ts, at, q, heights, surface, name, 1);
				else if (utils.circuit.BorderStrip.CURB.equals(style))
				{
					sliceParts(seg, right, i, mseg, ts, at, q, heights, surface, name, 2);
					curDoubleSided = true;
					for (int e = 0; e < 2; e++)
					{
						int p = e == 0 ? 0 : ts.length - 1;
						float[] in = groundAt(seg, ts[p], right, at[p][q][0]), out = groundAt(seg, ts[p], right, at[p][q][1]);
						checkDispList(surface, name + "c" + e, i, mseg.lgfromstart);
						startNeeded = true;
						newDispList(false, name + "c" + e, i);
						float u = along(seg, mseg, ts[p]), v = texMaxT((float) (at[p][q][1] - at[p][q][0]));
						setPoint(u, 0, in, 0);
						setPoint(u, 0, in, 0);
						setPoint(u, v, out, 0);
						setPoint(u, v, out, heights[p]);
					}
					curDoubleSided = false;
				}
				else
				{
					sliceParts(seg, right, i, mseg, ts, at, q, heights, surface, name, 3);
					curDoubleSided = true;
					for (int e = 0; e < 2; e++)
					{
						int p = e == 0 ? 0 : ts.length - 1;
						float[] in = groundAt(seg, ts[p], right, at[p][q][0]), out = groundAt(seg, ts[p], right, at[p][q][1]);
						checkDispList(surface, name + "c" + e, i, mseg.lgfromstart);
						startNeeded = true;
						newDispList(false, name + "c" + e, i);
						float u = along(seg, mseg, ts[p]);
						setPoint(u, 0, in, 0);
						setPoint(u, 0.33f, in, heights[p]);
						setPoint(u + 0.1f, 0, out, 0);
						setPoint(u + 0.1f, 0.33f, out, heights[p]);
					}
					curDoubleSided = false;
					if (q > 0 && strip.hasFence())
						fence(seg, right, i, mseg, ts, at, q, (float) strip.fenceAcross(), 1, strip, name);
				}
			}
			// the next part starts a strip of its own
			prevTexId = 0;
			startNeeded = true;
		}
	}

	/**
	 * @return how far along its texture a point toStart along a border step is, by the
	 *         texture of the display list just started (its size, link and offset), as
	 *         trackgen has it
	 */
	private float along(Seg seg, Seg mseg, float toStart)
	{
		float curTexSeg = (curTexLink ? mseg.lgfromstart : 0) + curTexOffset;
		return (curTexSeg + (seg.type == GameTrack.TR_STR ? toStart : toStart * mseg.radius)) / curTexSize;
	}

	/** @return a point of a border step on its plane, toStart along it and in from its inner edge (the road's) */
	private float[] groundAt(Seg seg, float toStart, boolean right, double in)
	{
		float w = GameTrack.width(seg, toStart);
		return ground(seg, toStart, (float) (right ? w - in : in));
	}

	/**
	 * The parts of slice q of a border step along it (see borderStrips), one display
	 * list each: parts 1, a plan; 2, a curb's top and face; 3, a wall's face to the
	 * road, top and face away from it; its points left to right as the border's are
	 */
	private void sliceParts(Seg seg, boolean right, int i, Seg mseg, float[] ts, double[][][] at, int q, float[] heights, String surface,
		String name, int parts)
	{
		for (int j = 0; j < parts; j++)
		{
			startNeeded = true;
			checkDispList(surface, name + j, i, mseg.lgfromstart);
			carryOn(name + j, surface, i, at[0][q], at[ts.length - 1][q], 0.001);
			startNeeded = true;
			newDispList(false, name + j, i);
			for (int p = 0; p < ts.length; p++)
			{
				double a = at[p][q][0], b = at[p][q][1];
				float[] in = groundAt(seg, ts[p], right, a), out = groundAt(seg, ts[p], right, b);
				// across: a plan as the border's plan is, its texture laid across the whole
				// border; a curb from 0 at its inner edge to its texture's width at its outer
				// edge, as a curb border is (trackgen's texMaxT)
				float w = GameTrack.width(seg, ts[p]), tm = texMaxT(w), h = heights[p], u = along(seg, mseg, ts[p]);
				float v0 = parts == 1 ? (w > 0 ? (float) (tm * a / w) : 0) : 0;
				float v1 = parts == 1 ? (w > 0 ? (float) (tm * b / w) : tm) : texMaxT((float) (b - a));
				if (parts == 1)
				{
					setPoint(u, right ? v0 : v1, right ? in : out, 0);
					setPoint(u, right ? v1 : v0, right ? out : in, 0);
				}
				else if (parts == 2 && j == 0)
				{
					// the curb's top, rising to its outer edge
					if (right)
					{
						setPoint(u, v0, in, 0);
						setPoint(u, v1, out, h);
					}
					else
					{
						setPoint(u, v1, out, h);
						setPoint(u, v0, in, 0);
					}
				}
				else if (parts == 2)
				{
					// its face down to the plane
					if (right)
					{
						setPoint(u, v1, out, h);
						setPoint(u, v1, out, 0);
					}
					else
					{
						setPoint(u, v1, out, 0);
						setPoint(u, v1, out, h);
					}
				}
				else if (j == 0)
				{
					// a wall's face to the road
					if (right)
					{
						setPoint(u, 0, in, 0);
						setPoint(u, 0.33f, in, h);
					}
					else
					{
						setPoint(u, 0.33f, in, h);
						setPoint(u, 0, in, 0);
					}
				}
				else if (j == 1)
				{
					// its top
					if (right)
					{
						setPoint(u, 0.33f, in, h);
						setPoint(u, 0.66f, out, h);
					}
					else
					{
						setPoint(u, 0.66f, out, h);
						setPoint(u, 0.33f, in, h);
					}
				}
				else
				{
					// its face away from the road
					if (right)
					{
						setPoint(u, 0.66f, out, h);
						setPoint(u, 1, out, 0);
					}
					else
					{
						setPoint(u, 1, out, 0);
						setPoint(u, 0.66f, out, h);
					}
				}
			}
		}
	}

	/**
	 * A fence along a border step (see borderStrips): a fence strip's, standing on the
	 * plane where it is (onWall 0), or a wall strip's on its top, across a fraction of
	 * it from its road side (onWall 1); drawn as trackgen draws a barrier of its style:
	 * fence one face shown from both sides, fence1 a face to the road and one away from
	 * it with the whole texture, fence2 the same with its top half on the face to the
	 * road and its bottom half on the other
	 */
	private void fence(Seg seg, boolean right, int i, Seg mseg, float[] ts, double[][][] at, int q, float across, int onWall,
		utils.circuit.BorderStrip strip, String name)
	{
		float fh = (float) strip.fenceHeight();
		if (!(fh > 0))
			return;
		String style = strip.fenceStyle();
		int st = "fence1".equals(style) ? 1 : "fence2".equals(style) ? 2 : 0;
		for (int k = 0; k < (st == 0 ? 1 : 2); k++)
		{
			curDoubleSided = st == 0;
			curBackToBack = st > 0;
			checkDispList(strip.fenceSurface(), name + "f" + k, i, mseg.lgfromstart);
			startNeeded = true;
			newDispList(false, name + "f" + k, i);
			for (int p = 0; p < ts.length; p++)
			{
				double a = at[p][q][0], b = at[p][q][1];
				float[] foot = groundAt(seg, ts[p], right, a + (b - a) * across);
				float base = onWall == 1 ? (float) strip.heightAt(GameTrack.fraction(seg, ts[p])) : 0;
				float v0 = st == 2 ? (k == 0 ? 0.5f : 0) : 0, v1 = st == 2 ? (k == 0 ? 1 : 0.5f) : 1;
				float u = st == 1 && k == 1 ? -along(seg, mseg, ts[p]) : along(seg, mseg, ts[p]);
				if (right == (k == 0))
				{
					setPoint(u, v0, foot, base);
					setPoint(u, v1, foot, base + fh);
				}
				else
				{
					setPoint(u, v1, foot, base + fh);
					setPoint(u, v0, foot, base);
				}
			}
		}
		curDoubleSided = false;
		curBackToBack = false;
	}

	/**
	 * Whether two border segments, one after the other, meet at the same width:
	 * CSR compares the first's end width with the second's start width, Speed
	 * Dreams their widths.
	 */
	private boolean widthsMeet(Seg first, Seg second)
	{
		return sd ? first.width == second.width : first.endWidth == second.startWidth;
	}

	/**
	 * Whether two border segments, one after the other, meet at the same height:
	 * CSR compares the first's end height with the second's start height, Speed
	 * Dreams their heights.
	 */
	private boolean heightsMeet(Seg first, Seg second)
	{
		return sd ? first.height == second.height : first.endHeight == second.startHeight;
	}

	/**
	 * The height of a border toStart along it, where it is that wide: for a curb,
	 * of its outer edge (trackgen's curbHeightAt). CSR: a border's height changes
	 * along it from its start height to its end height. A curb whose segment sets
	 * "height" and whose start and end widths differ keeps the slope of its wide end,
	 * height / width there: GameTrack gives each of its steps heights in proportion
	 * to its widths, so its height, and its back side, taper with its width, from
	 * its full height at the wide end down to nothing where it narrows to zero. A
	 * border of one width keeps its height, as it always does in Speed Dreams.
	 */
	private float borderHeight(Seg seg, float toStart, float width)
	{
		if (sd)
			return seg.height;
		if (seg.style == TR_CURB && width < 0.001f)
			return 0;
		return GameTrack.height(seg, toStart);
	}

	/**
	 * CSR trackgen's groundHeightAt: a point of a border segment on the plane under
	 * its curb, without the curb, and without stepping off to the next segment out
	 * where the point is wider than the segment's (smallest) width.
	 */
	private float[] ground(Seg seg, float toStart, float toRight)
	{
		float[] xy = GameTrack.local2Global(seg, toStart, toRight);
		float z = seg.vertex[TR_SR][2] + toStart * seg.Kzl + toRight * (float) Math.tan(seg.angleXS + toStart * seg.Kzw);
		return new float[] { xy[0], xy[1], z };
	}

	/**
	 * One cross-section of a border strip, from its left point l (toRight is the
	 * width) to its right point r (toRight 0); the heights are each point's own,
	 * and h is how far the border rises above them (borderHeight).
	 */
	private void borderSection(Seg seg, boolean right, int j, float texLen, float texMaxT, float[] l, float[] r, float h, float toStart)
	{
		switch (seg.style)
		{
		case TR_PLAN:
			if (j == 0)
			{
				setPoint(texLen, right ? 0 : texMaxT, l, 0);
				setPoint(texLen, right ? texMaxT : 0, r, 0);
			}
			break;
		case TR_CURB:
			if (right)
			{
				if (j == 0)
				{
					setPoint(texLen, 0, l, 0);
					setPoint(texLen, texMaxT, r, h);
				}
				else if (j == 1)
				{
					setPoint(texLen, texMaxT, r, h);
					setPoint(texLen, texMaxT, r, 0);
				}
			}
			else
			{
				if (j == 0)
				{
					setPoint(texLen, texMaxT, l, 0);
					setPoint(texLen, texMaxT, l, h);
				}
				else if (j == 1)
				{
					setPoint(texLen, texMaxT, l, h);
					setPoint(texLen, 0, r, 0);
				}
			}
			break;
		case TR_WALL:
			if (right)
			{
				float u = sd ? -texLen : texLen;
				if (j == 0)
				{
					setPoint(u, 0, l, 0);
					setPoint(u, 0.33f, l, h);
				}
				else if (j == 1)
				{
					setPoint(u, 0.33f, l, h);
					setPoint(u, 0.66f, r, h);
				}
				else
				{
					setPoint(u, 0.66f, r, h);
					setPoint(u, 1.0f, r, 0);
				}
			}
			else
			{
				if (j == 0)
				{
					setPoint(texLen, 1.0f, l, 0);
					setPoint(texLen, 0.66f, l, h);
				}
				else if (j == 1)
				{
					setPoint(texLen, 0.66f, l, h);
					setPoint(texLen, 0.33f, r, h);
				}
				else
				{
					setPoint(texLen, 0.33f, r, h);
					setPoint(texLen, 0.0f, r, 0);
				}
			}
			break;
		}
	}

	/** A side: outside the border, or the road when there's no border. */
	private void side(int side)
	{
		part = Part.SIDE;
		boolean right = side == TR_SIDE_RGT;
		int sideType = right ? TR_RSIDE : TR_LSIDE;
		String name = right ? "tkRS" : "tkLS";
		prevTexId = 0;
		startNeeded = true;
		float running = 0;
		boolean hasBorder = false;
		Seg lastSeg = null;
		lastStripsAtEnd = 0;
		for (int i = 0; i < track.segs.size(); i++)
		{
			Seg mseg = track.segs.get(i);
			Seg first = mseg.side(side);
			if (first == null || (first.type2 != sideType && first.side(side) == null))
			{
				startNeeded = true;
				continue;
			}
			Seg seg = first;
			if (seg.side(side) != null)
			{
				seg = seg.side(side);
				if (!hasBorder)
				{
					startNeeded = true;
					hasBorder = true;
				}
			}
			else if (hasBorder)
			{
				startNeeded = true;
				hasBorder = false;
			}
			if (!startNeeded && lastSeg != null)
			{
				if (distance(lastSeg.vertex[TR_EL], seg.vertex[TR_SL]) > 0.01f || distance(lastSeg.vertex[TR_ER], seg.vertex[TR_SR]) > 0.01f)
					startNeeded = true;
			}
			// CSR, experimental: with the editor's strips this draws the side's own surface only from its inner edge to
			// the first strip (sideStrips draws the strips and the rest of the own surface)
			java.util.List<utils.circuit.SideStrip> strips = seg != first || first.type2 == sideType ? strips(mseg, side) : null;
			float stripsAtStart = strips == null ? 0 : stripsWidth(strips, mseg, seg, 0);
			if (Math.abs(stripsAtStart - lastStripsAtEnd) > 0.001f)
				startNeeded = true;
			checkDispList(seg.surface, name, i, mseg.lgfromstart);
			float curTexSeg = (curTexLink ? mseg.lgfromstart : 0) + curTexOffset;
			float texLen = curTexSeg / curTexSize;
			if (startNeeded || running > LG_STEP_MAX)
			{
				newDispList(false, name, i);
				running = 0;
				float texMaxT = texMaxT(GameTrack.width(seg, 0));
				if (strips == null)
				{
					setPoint(texLen, right ? 0 : texMaxT, seg.vertex[TR_SL], 0);
					setPoint(texLen, right ? texMaxT : 0, seg.vertex[TR_SR], 0);
				}
				else
					sidePoints(seg, 0, texLen, texMaxT, stripsAtStart, right);
			}
			float texStep = texStep(seg, mseg);
			texLen += texStep;
			for (float ts : steps(seg, mseg))
			{
				float w = GameTrack.width(seg, ts);
				float texMaxT = texMaxT(w);
				if (strips == null)
				{
					setPoint(texLen, right ? 0 : texMaxT, point(seg, ts, w), 0);
					setPoint(texLen, right ? texMaxT : 0, point(seg, ts, 0), 0);
				}
				else
					sidePoints(seg, ts, texLen, texMaxT, stripsWidth(strips, mseg, seg, ts), right);
				texLen += texStep;
			}
			texLen = (curTexSeg + mseg.length) / curTexSize;
			float end = endToStart(seg);
			float texMaxT = texMaxT(GameTrack.width(seg, end));
			if (strips == null)
			{
				setPoint(texLen, right ? 0 : texMaxT, seg.vertex[TR_EL], 0);
				setPoint(texLen, right ? texMaxT : 0, seg.vertex[TR_ER], 0);
			}
			else
				sidePoints(seg, end, texLen, texMaxT, stripsWidth(strips, mseg, seg, end), right);
			lastStripsAtEnd = strips == null ? 0 : stripsWidth(strips, mseg, seg, end);
			startNeeded = false;
			running += seg.length;
			lastSeg = seg;
		}
	}

	/** how much of the side the editor's strips and the own surface past the first one covered where the last side segment ended, m */
	private float								lastStripsAtEnd;
	/** the editor's sides with strips, by segment name: [0] right, [1] left (null till worked out) */
	private java.util.Map<String, utils.circuit.SegmentSide>[]	stripSides;
	/** for each game segment, where along its editor segment it starts, and that one's length (its steps') */
	private java.util.Map<GameTrack.Seg, float[]>			stripSpans;

	/**
	 * @return the editor's strips across the side of the game segment's editor
	 *         segment (CSR, experimental: utils.circuit.SideStrip), or null for none
	 */
	@SuppressWarnings("unchecked")
	private java.util.List<utils.circuit.SideStrip> strips(Seg mseg, int side)
	{
		if (stripSides == null)
		{
			stripSides = new java.util.Map[] { new java.util.HashMap<String, utils.circuit.SegmentSide>(),
				new java.util.HashMap<String, utils.circuit.SegmentSide>() };
			stripSpans = new java.util.IdentityHashMap<GameTrack.Seg, float[]>();
			if (trackContext.getTrackData() != null)
				for (utils.circuit.Segment segment : trackContext.getTrackData().getSegments())
				{
					if (segment.getRight().hasStrips())
						stripSides[0].put(segment.getName(), segment.getRight());
					if (segment.getLeft().hasStrips())
						stripSides[1].put(segment.getName(), segment.getLeft());
				}
			// the game's segments of an editor segment's name in a row are its steps
			for (int i = 0; i < track.segs.size();)
			{
				Seg first = track.segs.get(i);
				int j = i;
				float total = 0;
				while (j < track.segs.size() && java.util.Objects.equals(track.segs.get(j).name, first.name))
					total += track.segs.get(j++).length;
				float at = 0;
				for (int k = i; k < j; k++)
				{
					stripSpans.put(track.segs.get(k), new float[] { at, total });
					at += track.segs.get(k).length;
				}
				i = j;
			}
		}
		utils.circuit.SegmentSide s = mseg.name == null ? null : stripSides[side == TR_SIDE_RGT ? 0 : 1].get(mseg.name);
		return s == null || stripSpans.get(mseg) == null ? null : s.getStrips();
	}

	/** @return how far along its editor segment a point of a game segment is, as a fraction */
	private double stripFraction(Seg mseg, Seg seg, float toStart)
	{
		float[] where = stripSpans.get(mseg);
		float along = where[0] + (seg.type == GameTrack.TR_STR ? toStart : toStart * mseg.radius);
		return where[1] > 0 ? Math.max(0, Math.min(1, along / where[1])) : 0;
	}

	/**
	 * @return how much of the side is past the start of its first strip there, in from its
	 *         outer edge (sideStrips draws it: the strips and the own surface between and past them)
	 */
	private float stripsWidth(java.util.List<utils.circuit.SideStrip> strips, Seg mseg, Seg seg, float toStart)
	{
		float w = GameTrack.width(seg, toStart);
		return (float) (w - utils.circuit.SideStrip.slices(strips, stripFraction(mseg, seg, toStart), w)[0][1]);
	}

	/**
	 * the side's two points across it there: its own surface's first slice, from its inner
	 * edge to where the first strip starts
	 */
	private void sidePoints(Seg seg, float toStart, float u, float texMaxT, float covered, boolean right)
	{
		float w = GameTrack.width(seg, toStart), own = w - covered;
		// toRight: a right side's inner edge is its left one (w), a left side's its right one (0)
		float edge = right ? covered : own;
		float vEdge = own / curTexSize;
		setPoint(u, right ? 0 : vEdge, point(seg, toStart, right ? w : edge), 0);
		setPoint(u, right ? vEdge : 0, point(seg, toStart, right ? edge : 0), 0);
	}

	/**
	 * CSR, experimental: the editor's side strips (utils.circuit.SideStrip): each a
	 * strip of its surface's texture where SideStrip.slices puts it along the editor's
	 * segment (whose steps the game's segments are), out from the side's inner edge,
	 * as the 2D view draws them; and the side's own surface in the gaps between them
	 * and past the last one. side() draws the own surface's first slice, inside them.
	 */
	private void sideStrips(int side)
	{
		if (trackContext.getTrackData() == null)
			return;
		boolean right = side == TR_SIDE_RGT;
		part = Part.SIDE;
		String name = right ? "tkRSs" : "tkLSs";
		boolean any = false;
		for (int i = 0; i < track.segs.size(); i++)
		{
			Seg mseg = track.segs.get(i);
			java.util.List<utils.circuit.SideStrip> strips = strips(mseg, side);
			Seg seg = outermost(mseg, side);
			Seg first = mseg.side(side);
			if (strips == null || seg == mseg || first == null || first.type2 != (right ? TR_RSIDE : TR_LSIDE) && first.side(side) == null)
				continue;
			any = true;
			float[] where = stripSpans.get(mseg);
			// the positions along it: its ends and trackgen's steps between
			float end = endToStart(seg);
			float[] between = steps(seg, mseg);
			float[] ts = new float[between.length + 2];
			ts[0] = 0;
			System.arraycopy(between, 0, ts, 1, between.length);
			ts[ts.length - 1] = end;
			// the slices across it at each position: 0 is side()'s
			double[][][] at = new double[ts.length][][];
			for (int p = 0; p < ts.length; p++)
				at[p] = utils.circuit.SideStrip.slices(strips, stripFraction(mseg, seg, ts[p]), GameTrack.width(seg, ts[p]));
			for (int k = 1; k < at[0].length; k++)
			{
				// a gap of the own surface that's nowhere wider than a millimetre: none
				boolean strip = k % 2 == 1, empty = true;
				for (double[][] a : at)
					empty &= a[k][1] - a[k][0] < 0.001;
				if (!strip && empty)
					continue;
				String surface = strip ? strips.get(k / 2).getSurface() : seg.surface;
				String list = name + (strip ? (k / 2) + "_" : "o" + (k / 2) + "_");
				startNeeded = true;
				checkDispList(surface, list, i, mseg.lgfromstart);
				carryOn(list, surface, i, at[0][k], at[ts.length - 1][k], 0.01);
				startNeeded = true;
				newDispList(false, list, i);
				for (int p = 0; p < ts.length; p++)
				{
					float t = ts[p], w = GameTrack.width(seg, t);
					float a = (float) at[p][k][0], b = (float) at[p][k][1];
					float inner = right ? w - a : a, outer = right ? w - b : b;
					float along = (seg.type == GameTrack.TR_STR ? t : t * mseg.radius);
					float u = ((curTexLink ? mseg.lgfromstart : 0) + curTexOffset + along) / curTexSize;
					setPoint(u, a / curTexSize, point(seg, t, inner), 0);
					setPoint(u, b / curTexSize, point(seg, t, outer), 0);
				}
			}
		}
		if (any)
		{
			// the next part starts a strip of its own
			prevTexId = 0;
			startNeeded = true;
		}
	}

	/**
	 * Per strip display list name (one per slice of a side's or border's strips): the
	 * surface its last step had, that step's segment, its texture offset and where its
	 * end was across. Trackgen draws a slice along all the segments it carries on
	 * through as one strip, its texture going on across them (as a curb's does); the
	 * editor draws them a segment at a time, slice after slice, so every step would
	 * start its texture again where its surface starts it on a boundary.
	 */
	private final java.util.Map<String, Object[]>	runs	= new java.util.HashMap<>();

	/**
	 * Carries the texture of the strip display list just started on from the step
	 * before, where that step was in the segment before with the same surface and
	 * ended where this one starts across (within within, m, as trackgen tells it);
	 * else it starts where checkDispList started it
	 *
	 * @param start the slice's inner and outer edge at the step's start, m
	 * @param end   at its end
	 */
	private void carryOn(String list, String surface, int i, double[] start, double[] end, double within)
	{
		Object[] run = runs.get(list);
		if (run != null && !pitRestart && (Integer) run[0] == i - 1 && java.util.Objects.equals(run[1], surface)
			&& Math.abs((Double) run[3] - start[0]) <= within && Math.abs((Double) run[4] - start[1]) <= within)
			curTexOffset = (Float) run[2];
		runs.put(list, new Object[] { i, surface, curTexOffset, end[0], end[1] });
	}

	private static float distance(float[] a, float[] b)
	{
		float dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
		return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	private static boolean differ(Barrier a, Barrier b)
	{
		return a.style != b.style || a.width != b.width || a.height != b.height;
	}

	private static boolean apart(float[] a, float[] b)
	{
		return Math.abs(a[0] - b[0]) > 0.001f || Math.abs(a[1] - b[1]) > 0.001f;
	}

	private static Seg outermost(Seg seg, int side)
	{
		while (seg.side(side) != null)
			seg = seg.side(side);
		return seg;
	}

	/** The right barrier: along the outer edge of the right side; its u is the distance along that edge. */
	private void rightBarrier()
	{
		part = Part.BARRIER;
		Barrier lastBarrier = track.segs.get(0).prev.barrier[TR_SIDE_RGT];
		curDoubleSided = false;
		for (int j = 0; j < 3; j++)
		{
			prevTexId = 0;
			float texLen = 0;
			startNeeded = true;
			float running = 0;
			String sname = "B" + j + "Rt";
			for (int i = 0; i < track.segs.size(); i++)
			{
				Seg mseg = track.segs.get(i);
				Seg seg = outermost(mseg, TR_SIDE_RGT);
				Barrier bar = mseg.barrier[TR_SIDE_RGT];
				if ((seg.raceInfo & TR_PITBUILD) != 0 || bar.style == TR_NO_BARRIER || bar.style == GameTrack.TR_INVISIBLE)
				{
					startNeeded = true;
					running = 0;
					lastBarrier = bar;
					xprev = 0;
					yprev = 0;
					continue;
				}
				boolean startPolygonNeeded = false;
				if (lastBarrier != null)
				{
					if (differ(lastBarrier, bar))
					{
						startNeeded = true;
					}
					else if (sd)
					{
						Seg prevSide = outermost(mseg.prev, TR_SIDE_RGT);
						startPolygonNeeded = apart(seg.vertex[TR_SR], prevSide.vertex[TR_ER]);
						if (startPolygonNeeded)
							startNeeded = true;
					}
					else if (Math.abs(xprev - seg.vertex[TR_SR][0]) > 0.001f || Math.abs(yprev - seg.vertex[TR_SR][1]) > 0.001f)
					{
						startNeeded = true;
						startPolygonNeeded = true;
					}
				}
				curDoubleSided = bar.style == TR_FENCE;
				curBackToBack = bar.style == TR_FENCE1 || bar.style == TR_FENCE2;
				checkDispList(bar.surface, sname, i, 0);
				if (!curTexLink)
					texLen = 0;
				if (bar.style == TR_FENCE && j != 0)
				{
					xprev = seg.vertex[TR_SR][0];
					yprev = seg.vertex[TR_SR][1];
					lastBarrier = bar;
					continue;
				}
				float h = bar.height, w = bar.width;
				if (startNeeded || running > LG_STEP_MAX)
				{
					newDispList(false, sname, i);
					if (curTexType == 0)
						texLen = 0;
					running = 0;
					xprev = seg.vertex[TR_SR][0];
					yprev = seg.vertex[TR_SR][1];
					float[] edge = seg.vertex[TR_SR];
					float[] out = withZ(track.wallOuter(mseg, seg, TR_SIDE_RGT, 0, bar), edge[2]);
					Barrier prevBar = mseg.prev.barrier[TR_SIDE_RGT];
					boolean cap = prevBar.style != TR_WALL || prevBar.height != h || prevBar.width != w || startPolygonNeeded;
					rightBarrierSection(bar, j, texLen, edge, out, cap ? -1 : 0);
				}
				float texStep;
				for (float ts : steps(seg, mseg))
				{
					float[] xy = GameTrack.local2Global(seg, ts, 0);
					float curHeight = track.shapeL(seg, ts, 0);
					texStep = (float) Math.sqrt((xy[1] - yprev) * (xy[1] - yprev) + (xy[0] - xprev) * (xy[0] - xprev)) / curTexSize;
					texLen += texStep;
					xprev = xy[0];
					yprev = xy[1];
					float[] edge = { xy[0], xy[1], curHeight };
					float[] out = withZ(track.wallOuter(mseg, seg, TR_SIDE_RGT, ts, bar), curHeight);
					rightBarrierSection(bar, j, texLen, edge, out, 0);
				}
				float[] er = seg.vertex[TR_ER];
				texStep = (float) Math.sqrt((er[1] - yprev) * (er[1] - yprev) + (er[0] - xprev) * (er[0] - xprev)) / curTexSize;
				texLen += texStep;
				xprev = er[0];
				yprev = er[1];
				float[] out = withZ(track.wallOuter(mseg, seg, TR_SIDE_RGT, endToStart(seg), bar), er[2]);
				Seg nextSide = outermost(mseg.next, TR_SIDE_RGT);
				boolean endPolygonNeeded = Math.abs(xprev - nextSide.vertex[TR_SR][0]) > 0.001f || Math.abs(yprev - nextSide.vertex[TR_SR][1]) > 0.001f;
				Barrier nextBar = mseg.next.barrier[TR_SIDE_RGT];
				boolean cap = nextBar.style != TR_WALL || nextBar.height != h || nextBar.width != w || endPolygonNeeded;
				rightBarrierSection(bar, j, texLen, er, out, cap ? 1 : 0);
				startNeeded = false;
				running += seg.length;
				lastBarrier = bar;
			}
		}
	}

	/**
	 * A cross-section of the right barrier at the side's edge e, with the wall's
	 * outer edge o; cap -1 or 1 adds a wall's start or end cap.
	 */
	private void rightBarrierSection(Barrier bar, int j, float texLen, float[] e, float[] o, int cap)
	{
		float h = bar.height;
		float t = sd ? -texLen : texLen;
		switch (bar.style)
		{
		case TR_FENCE:
			if (j == 0)
			{
				setPoint(t, 0, e, 0);
				setPoint(t, 1, e, h);
			}
			break;
		case TR_FENCE1:
			if (j == 0)
			{
				setPoint(-texLen, 0, e, 0);
				setPoint(-texLen, 1, e, h);
			}
			else if (j == 2)
			{
				setPoint(texLen, 1, e, h);
				setPoint(texLen, 0, e, 0);
			}
			break;
		case TR_FENCE2:
			if (j == 0)
			{
				setPoint(-texLen, 0, e, 0);
				setPoint(-texLen, 0.5f, e, h);
			}
			else if (j == 2)
			{
				setPoint(-texLen, 0.5f, e, h);
				setPoint(-texLen, 1, e, 0);
			}
			break;
		case TR_WALL:
			if (j == 0)
			{
				setPoint(t, 0, e, 0);
				setPoint(t, 0.33f, e, h);
			}
			else if (j == 1)
			{
				setPoint(t, 0.33f, e, h);
				setPoint(t, 0.66f, o, h);
			}
			else
			{
				float u = t - bar.width / curTexSize;
				if (cap < 0)
				{
					setPoint(u, 0.66f, e, h);
					setPoint(u, 1.0f, e, 0);
				}
				setPoint(t, 0.66f, o, h);
				setPoint(t, 1.0f, o, 0);
				if (cap > 0)
				{
					u = t + bar.width / curTexSize;
					setPoint(u, 0.66f, e, h);
					setPoint(u, 1.0f, e, 0);
				}
			}
			break;
		}
	}

	/** The left barrier: along the outer edge of the left side. */
	private void leftBarrier()
	{
		part = Part.BARRIER;
		Barrier lastBarrier = track.segs.get(0).prev.barrier[TR_SIDE_LFT];
		curDoubleSided = false;
		for (int j = 0; j < 3; j++)
		{
			prevTexId = 0;
			float texLen = 0;
			startNeeded = true;
			float running = 0;
			String sname = "B" + j + "Lt";
			for (int i = 0; i < track.segs.size(); i++)
			{
				Seg mseg = track.segs.get(i);
				Seg seg = outermost(mseg, TR_SIDE_LFT);
				Barrier bar = mseg.barrier[TR_SIDE_LFT];
				if ((seg.raceInfo & TR_PITBUILD) != 0 || bar.style == TR_NO_BARRIER || bar.style == GameTrack.TR_INVISIBLE)
				{
					running = 0;
					startNeeded = true;
					xprev = 0;
					yprev = 0;
					continue;
				}
				boolean startPolygonNeeded = false;
				if (lastBarrier != null)
				{
					if (differ(lastBarrier, bar))
					{
						startNeeded = true;
					}
					else
					{
						// a new strip, and a cap, only where the barrier doesn't carry on from the step before's
						Seg prevSide = outermost(mseg.prev, TR_SIDE_LFT);
						startPolygonNeeded = apart(seg.vertex[TR_SL], prevSide.vertex[TR_EL]);
						if (startPolygonNeeded)
							startNeeded = true;
					}
				}
				curDoubleSided = bar.style == TR_FENCE;
				curBackToBack = bar.style == TR_FENCE1 || bar.style == TR_FENCE2;
				checkDispList(bar.surface, sname, i, 0);
				if (!curTexLink)
					texLen = 0;
				if (bar.style == TR_FENCE && j != 0)
				{
					xprev = seg.vertex[TR_SR][0];
					yprev = seg.vertex[TR_SR][1];
					continue;
				}
				float h = bar.height, w = bar.width;
				if (startNeeded || running > LG_STEP_MAX)
				{
					newDispList(false, sname, i);
					if (curTexType == 0)
						texLen = 0;
					running = 0;
					// trackgen starts the distance at the side's right corner
					xprev = seg.vertex[TR_SR][0];
					yprev = seg.vertex[TR_SR][1];
					float[] edge = seg.vertex[TR_SL];
					float[] out = withZ(track.wallOuter(mseg, seg, TR_SIDE_LFT, 0, bar), edge[2]);
					Barrier prevBar = mseg.prev.barrier[TR_SIDE_LFT];
					boolean cap = prevBar.style != TR_WALL || prevBar.height != h || prevBar.width != w || startPolygonNeeded;
					leftBarrierSection(bar, j, texLen, edge, out, cap ? -1 : 0);
				}
				float texStep;
				for (float ts : steps(seg, mseg))
				{
					float tr = GameTrack.width(seg, ts);
					float[] xy = GameTrack.local2Global(seg, ts, tr);
					float curHeight = track.shapeL(seg, ts, tr);
					texStep = (float) Math.sqrt((xy[1] - yprev) * (xy[1] - yprev) + (xy[0] - xprev) * (xy[0] - xprev)) / curTexSize;
					texLen += texStep;
					xprev = xy[0];
					yprev = xy[1];
					float[] edge = { xy[0], xy[1], curHeight };
					float[] out = withZ(track.wallOuter(mseg, seg, TR_SIDE_LFT, ts, bar), curHeight);
					leftBarrierSection(bar, j, texLen, edge, out, 0);
				}
				// and measures the last piece to the right corner too
				float[] er = seg.vertex[TR_ER];
				texStep = (float) Math.sqrt((er[1] - yprev) * (er[1] - yprev) + (er[0] - xprev) * (er[0] - xprev)) / curTexSize;
				texLen += texStep;
				xprev = er[0];
				yprev = er[1];
				float[] el = seg.vertex[TR_EL];
				float endTs = endToStart(seg);
				float[] out = withZ(track.wallOuter(mseg, seg, TR_SIDE_LFT, endTs, bar), el[2]);
				Seg nextSide = outermost(mseg.next, TR_SIDE_LFT);
				boolean endPolygonNeeded = apart(el, nextSide.vertex[TR_SL]);
				Barrier nextBar = mseg.next.barrier[TR_SIDE_LFT];
				boolean cap = nextBar.style != TR_WALL || nextBar.height != h || nextBar.width != w || endPolygonNeeded;
				leftBarrierSection(bar, j, texLen, el, out, cap ? 1 : 0);
				startNeeded = false;
				running += seg.length;
				lastBarrier = bar;
			}
		}
	}

	/** A cross-section of the left barrier at the side's edge e, with the wall's outer edge o. */
	private void leftBarrierSection(Barrier bar, int j, float texLen, float[] e, float[] o, int cap)
	{
		float h = bar.height;
		switch (bar.style)
		{
		case TR_FENCE:
			if (j == 0)
			{
				setPoint(texLen, 1, e, h);
				setPoint(texLen, 0, e, 0);
			}
			break;
		case TR_FENCE1:
			if (j == 0)
			{
				setPoint(texLen, 1, e, h);
				setPoint(texLen, 0, e, 0);
			}
			else if (j == 2)
			{
				setPoint(-texLen, 0, e, 0);
				setPoint(-texLen, 1, e, h);
			}
			break;
		case TR_FENCE2:
			if (j == 0)
			{
				setPoint(texLen, 0.5f, e, h);
				setPoint(texLen, 0, e, 0);
			}
			else if (j == 2)
			{
				setPoint(texLen, 1, e, 0);
				setPoint(texLen, 0.5f, e, h);
			}
			break;
		case TR_WALL:
			if (j == 0)
			{
				if (cap < 0)
				{
					float u = texLen - bar.width / curTexSize;
					setPoint(u, 1.0f, e, 0);
					setPoint(u, 0.66f, e, h);
				}
				setPoint(texLen, 1.0f, o, 0);
				setPoint(texLen, 0.66f, o, h);
				if (cap > 0)
				{
					float u = texLen + bar.width / curTexSize;
					setPoint(u, 1.0f, e, 0);
					setPoint(u, 0.66f, e, h);
				}
			}
			else if (j == 1)
			{
				setPoint(texLen, 0.66f, o, h);
				setPoint(texLen, 0.33f, e, h);
			}
			else
			{
				setPoint(texLen, 0.33f, e, h);
				setPoint(texLen, 0, e, 0);
			}
			break;
		}
	}

	private static float[] withZ(float[] xy, float z)
	{
		return new float[] { xy[0], xy[1], z };
	}
}
