/*
 *   BorderStrip.java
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

/**
 * CSR, experimental: a strip of a border. A border with strips is cut across into
 * slices, measured out from its inner edge (the road's edge, which doesn't move when
 * a refit moves its outer edge):
 * <ul>
 * <li>first the border's own slice, in its own style, heights and surface (a curb
 * with style curb), from the road's edge to where the first strip starts;</li>
 * <li>the first strip starts at its distances ("start distance" and "end distance"
 * at the segment's start and end, linearly in between); each strip after it starts
 * where the one before ends (only the first strip takes distances);</li>
 * <li>each is as wide as its widths say ("start width", "end width"); the last has
 * none, and reaches the border's outer edge (the fitters and the segment editor end
 * the strips with one); a strip is cut off at that edge.</li>
 * </ul>
 * Each strip has a "style":
 * <ul>
 * <li>plan: flat on the border's plane, in its "surface";</li>
 * <li>curb: its top rises from its inner edge to its height ("start height", "end
 * height") at its outer edge, then a face drops back to the plane: the run-off curb
 * the game builds;</li>
 * <li>wall: a block of its height ("start height", "end height") on the plane, capped
 * at its ends, the cars colliding with it; with a "fence height" it carries a fence on
 * its top: "fence surface", "fence style" (fence, fence1 or fence2) and "fence
 * position" (front, the road's side, middle or rear of its top);</li>
 * <li>fence: a fence with no width standing on the plane: "fence height", "fence
 * surface", "fence style"; the strip after it starts where it stands.</li>
 * </ul>
 * One of a pair (distances, widths, heights) given holds all along. Values left out
 * are as written; the effective ones (heightAt, surface, fenceHeight...) have the
 * defaults: a curb's as a border curb's, a wall's and a fence's as the old run-off
 * wall's and catch fence's. They're a "Strips" section in the border's section, each
 * a numbered section. A segment's strips are its own: they don't carry on to the next
 * segment.
 */
public final class BorderStrip
{
	public static final String		PLAN					= "plan";
	public static final String		CURB					= "curb";
	public static final String		WALL					= "wall";
	public static final String		FENCE					= "fence";
	/** the styles, in the order the segment editor lists them */
	public static final String[]	STYLES					= { PLAN, CURB, WALL, FENCE };

	public static final String		FENCE_STYLE_FENCE		= "fence";
	public static final String		FENCE_STYLE_FENCE1		= "fence1";
	public static final String		FENCE_STYLE_FENCE2		= "fence2";
	public static final String[]	FENCE_STYLES			= { FENCE_STYLE_FENCE, FENCE_STYLE_FENCE1, FENCE_STYLE_FENCE2 };

	public static final String		FRONT					= "front";
	public static final String		MIDDLE					= "middle";
	public static final String		REAR					= "rear";
	public static final String[]	FENCE_POSITIONS			= { FRONT, MIDDLE, REAR };

	public static final double		DEFAULT_PLAN_WIDTH		= SegmentSide.DEFAULT_BORDER_PLAN_WIDTH;
	public static final double		DEFAULT_CURB_WIDTH		= SegmentSide.DEFAULT_BORDER_CURB_WIDTH;
	public static final double		DEFAULT_CURB_HEIGHT		= SegmentSide.DEFAULT_BORDER_CURB_HEIGHT;
	public static final double		DEFAULT_WALL_WIDTH		= 0.25;
	public static final double		DEFAULT_WALL_HEIGHT		= 1.0;
	public static final String		DEFAULT_WALL_SURFACE	= "wall";
	public static final String		DEFAULT_FENCE_STYLE		= FENCE_STYLE_FENCE;
	public static final double		DEFAULT_FENCE_HEIGHT	= SegmentSide.DEFAULT_BARRIER_FENCE_HEIGHT;
	public static final String		DEFAULT_FENCE_SURFACE	= "barrier-grille";
	public static final String		DEFAULT_FENCE_POSITION	= MIDDLE;

	private final String			style;
	private final double			startDistance, endDistance, startWidth, endWidth, startHeight, endHeight;
	private final String			surface;
	private final String			fenceStyle;
	private final double			fenceHeight;
	private final String			fenceSurface;
	private final String			fencePosition;

	public BorderStrip(String style, double startDistance, double endDistance, double startWidth, double endWidth, double startHeight,
		double endHeight, String surface, String fenceStyle, double fenceHeight, String fenceSurface, String fencePosition)
	{
		this.style = blank(style);
		// one of a pair given: the same all along
		this.startDistance = Double.isNaN(startDistance) ? endDistance : startDistance;
		this.endDistance = Double.isNaN(endDistance) ? startDistance : endDistance;
		this.startWidth = Double.isNaN(startWidth) ? endWidth : startWidth;
		this.endWidth = Double.isNaN(endWidth) ? startWidth : endWidth;
		this.startHeight = Double.isNaN(startHeight) ? endHeight : startHeight;
		this.endHeight = Double.isNaN(endHeight) ? startHeight : endHeight;
		this.surface = blank(surface);
		this.fenceStyle = blank(fenceStyle);
		this.fenceHeight = fenceHeight;
		this.fenceSurface = blank(fenceSurface);
		this.fencePosition = blank(fencePosition);
	}

	/** a strip of a style with its widths and surface (NaN widths: to the border's outer edge), the rest left out */
	public BorderStrip(String style, double startWidth, double endWidth, String surface)
	{
		this(style, Double.NaN, Double.NaN, startWidth, endWidth, Double.NaN, Double.NaN, surface, null, Double.NaN, null, null);
	}

	private static String blank(String s)
	{
		return s == null || s.trim().isEmpty() ? null : s.trim();
	}

	/** @return its style as written, null when left out (a plan) */
	public String getStyle()
	{
		return style;
	}

	/** @return its style, a plan when left out */
	public String style()
	{
		return style == null ? PLAN : style;
	}

	/** @return whether its style is one of STYLES */
	public boolean knownStyle()
	{
		return java.util.Arrays.asList(STYLES).contains(style());
	}

	public boolean isPlan()
	{
		return PLAN.equals(style());
	}

	public boolean isCurb()
	{
		return CURB.equals(style());
	}

	public boolean isWall()
	{
		return WALL.equals(style());
	}

	public boolean isFence()
	{
		return FENCE.equals(style());
	}

	/** @return whether it has a fence: a fence, or a wall with a fence height over 0 */
	public boolean hasFence()
	{
		return isFence() || isWall() && fenceHeight > 0;
	}

	/** @return whether it has heights of its own shape: a curb or a wall */
	public boolean hasHeight()
	{
		return isCurb() || isWall();
	}

	public double getStartDistance()
	{
		return startDistance;
	}

	public double getEndDistance()
	{
		return endDistance;
	}

	public double getStartWidth()
	{
		return startWidth;
	}

	public double getEndWidth()
	{
		return endWidth;
	}

	public double getStartHeight()
	{
		return startHeight;
	}

	public double getEndHeight()
	{
		return endHeight;
	}

	/** @return its surface as written, null when left out */
	public String getSurface()
	{
		return surface;
	}

	public String getFenceStyle()
	{
		return fenceStyle;
	}

	public double getFenceHeight()
	{
		return fenceHeight;
	}

	public String getFenceSurface()
	{
		return fenceSurface;
	}

	public String getFencePosition()
	{
		return fencePosition;
	}

	/** @return whether it has distances (only the first strip takes them) */
	public boolean hasDistance()
	{
		return !Double.isNaN(startDistance);
	}

	/** @return whether it has widths (else it reaches the border's outer edge; a fence never has any) */
	public boolean hasWidth()
	{
		return isFence() || !Double.isNaN(startWidth);
	}

	/** @return how wide it is a fraction t of the way along the segment: 0 for a fence and without widths (see slices) */
	public double widthAt(double t)
	{
		if (isFence() || Double.isNaN(startWidth))
			return 0;
		return Math.max(0, startWidth + (endWidth - startWidth) * t);
	}

	/** @return how far out from the road's edge it starts a fraction t of the way along (NaN without distances) */
	public double distanceAt(double t)
	{
		return hasDistance() ? startDistance + (endDistance - startDistance) * t : Double.NaN;
	}

	/** @return its height a fraction t of the way along: a curb's or a wall's, the default when left out; 0 for the others */
	public double heightAt(double t)
	{
		if (!hasHeight())
			return 0;
		double s = startHeight, e = endHeight;
		if (Double.isNaN(s))
			s = e = isCurb() ? DEFAULT_CURB_HEIGHT : DEFAULT_WALL_HEIGHT;
		return s + (e - s) * t;
	}

	/** @return its surface: as written, else a curb's, a wall's or a fence's default, else the border's (a plan's) */
	public String surface(boolean right, String borderSurface)
	{
		if (surface != null && !isFence())
			return surface;
		if (isCurb())
			return right ? SegmentSide.DEFAULT_BORDER_CURB_RIGHT_SURFACE : SegmentSide.DEFAULT_BORDER_CURB_LEFT_SURFACE;
		if (isWall())
			return DEFAULT_WALL_SURFACE;
		if (isFence())
			return fenceSurface();
		return borderSurface;
	}

	/** @return its fence's style, the default when left out */
	public String fenceStyle()
	{
		return fenceStyle == null ? DEFAULT_FENCE_STYLE : fenceStyle;
	}

	/** @return its fence's height: a fence's, the default when left out; a wall's (0 for none) */
	public double fenceHeight()
	{
		if (isFence())
			return Double.isNaN(fenceHeight) ? DEFAULT_FENCE_HEIGHT : fenceHeight;
		return isWall() && fenceHeight > 0 ? fenceHeight : 0;
	}

	/** @return its fence's surface, the default when left out */
	public String fenceSurface()
	{
		return fenceSurface == null ? DEFAULT_FENCE_SURFACE : fenceSurface;
	}

	/** @return where a wall's fence stands on its top, the default (middle) when left out */
	public String fencePosition()
	{
		return fencePosition == null ? DEFAULT_FENCE_POSITION : fencePosition;
	}

	/** @return how far across a wall's top its fence stands, from its road side: 0 front, 0.5 middle, 1 rear */
	public double fenceAcross()
	{
		String p = fencePosition();
		return FRONT.equals(p) ? 0 : REAR.equals(p) ? 1 : 0.5;
	}

	/** @return a copy of another style */
	public BorderStrip withStyle(String style)
	{
		return new BorderStrip(style, startDistance, endDistance, startWidth, endWidth, startHeight, endHeight, surface, fenceStyle, fenceHeight,
			fenceSurface, fencePosition);
	}

	public BorderStrip withDistances(double start, double end)
	{
		return new BorderStrip(style, start, end, startWidth, endWidth, startHeight, endHeight, surface, fenceStyle, fenceHeight, fenceSurface,
			fencePosition);
	}

	public BorderStrip withWidths(double start, double end)
	{
		return new BorderStrip(style, startDistance, endDistance, start, end, startHeight, endHeight, surface, fenceStyle, fenceHeight, fenceSurface,
			fencePosition);
	}

	public BorderStrip withHeights(double start, double end)
	{
		return new BorderStrip(style, startDistance, endDistance, startWidth, endWidth, start, end, surface, fenceStyle, fenceHeight, fenceSurface,
			fencePosition);
	}

	public BorderStrip withSurface(String surface)
	{
		return new BorderStrip(style, startDistance, endDistance, startWidth, endWidth, startHeight, endHeight, surface, fenceStyle, fenceHeight,
			fenceSurface, fencePosition);
	}

	/** @return a copy with these fence values (as written: null or NaN left out) */
	public BorderStrip withFence(String fenceStyle, double fenceHeight, String fenceSurface, String fencePosition)
	{
		return new BorderStrip(style, startDistance, endDistance, startWidth, endWidth, startHeight, endHeight, surface, fenceStyle, fenceHeight,
			fenceSurface, fencePosition);
	}

	/** @return its part from a fraction t to u of the way along the segment, its values there to a millimetre (what isn't set stays unset) */
	public BorderStrip between(double t, double u)
	{
		boolean d = hasDistance(), w = !Double.isNaN(startWidth), h = !Double.isNaN(startHeight);
		return new BorderStrip(style, d ? mm(distanceAt(t)) : Double.NaN, d ? mm(distanceAt(u)) : Double.NaN,
			w ? mm(startWidth + (endWidth - startWidth) * t) : Double.NaN, w ? mm(startWidth + (endWidth - startWidth) * u) : Double.NaN,
			h ? mm(startHeight + (endHeight - startHeight) * t) : Double.NaN, h ? mm(startHeight + (endHeight - startHeight) * u) : Double.NaN,
			surface, fenceStyle, fenceHeight, fenceSurface, fencePosition);
	}

	private static double mm(double v)
	{
		return Math.round(v * 1000) / 1000.0;
	}

	/**
	 * The slices across a border with these strips a fraction t of the way along its
	 * segment, out from the road's edge: the border's own first, then each strip (a
	 * fence's 0 wide where it stands). A strip with distances starts there (not inside
	 * the one before it), one without where the one before ends; the last without
	 * widths reaches the outer edge; all inside [0, width].
	 *
	 * @param width how wide the border is there
	 * @return {inner, outer} for the border's own slice (0) and each strip (k + 1), m from the road's edge
	 */
	public static double[][] slices(java.util.List<BorderStrip> strips, double t, double width)
	{
		int n = strips == null ? 0 : strips.size();
		double[][] r = new double[n + 1][];
		double w = Math.max(0, width), end = 0;
		for (int k = 0; k < n; k++)
		{
			BorderStrip s = strips.get(k);
			double in = s.hasDistance() ? Math.max(end, s.distanceAt(t)) : end;
			double out = s.isFence() ? in : !Double.isNaN(s.startWidth) ? in + s.widthAt(t) : w;
			in = Math.min(Math.max(0, in), w);
			out = Math.min(Math.max(in, out), w);
			if (k == 0)
				r[0] = new double[] { 0, in };
			r[k + 1] = new double[] { in, out };
			end = out;
		}
		if (n == 0)
			r[0] = new double[] { 0, w };
		return r;
	}

	/** @return {inner, outer} of each strip across the border there, as slices() has them */
	public static double[][] across(java.util.List<BorderStrip> strips, double t, double width)
	{
		double[][] s = slices(strips, t, width);
		return java.util.Arrays.copyOfRange(s, 1, s.length);
	}

	/**
	 * @return whether a border's strips are a run-off's with a kerb, as the import makes
	 *         them (RoadSurface.applyRunoffBorders): the border's own curb (the kerb), then
	 *         one plan strip, the run-off, out to the border's outer edge. With a curb
	 *         border, the whole border is the run-off, kerb and all, as a plan border is
	 *         without a kerb.
	 */
	public static boolean isRunoff(java.util.List<BorderStrip> strips)
	{
		return strips != null && strips.size() == 1 && strips.get(0).isPlan() && !strips.get(0).hasWidth();
	}

	/** @return how wide the border's own slice is there: to where the first strip starts (all of it without strips) */
	public static double ownWidth(java.util.List<BorderStrip> strips, double t, double width)
	{
		return slices(strips, t, width)[0][1];
	}

	/**
	 * @return whether the strips fit a border that is w0 m wide at its segment's start
	 *         and w1 m at its end, not cut off: at both ends none starts inside the strip
	 *         before it or past the outer edge, none reaches past it, and the last reaches
	 *         it. No strips fit any border.
	 */
	public static boolean fits(java.util.List<BorderStrip> strips, double w0, double w1)
	{
		final double slack = 0.01;
		if (strips == null || strips.isEmpty())
			return true;
		for (int end = 0; end < 2; end++)
		{
			double t = end, w = end == 0 ? w0 : w1, after = 0;
			for (int k = 0; k < strips.size(); k++)
			{
				BorderStrip s = strips.get(k);
				if (!s.hasWidth() && k < strips.size() - 1)
					return false;
				double in = s.hasDistance() ? s.distanceAt(t) : after;
				if (in < after - slack || in > w + slack)
					return false;
				double out = s.isFence() ? in : s.hasWidth() ? in + s.widthAt(t) : Math.max(in, w);
				if (out > w + slack)
					return false;
				after = out;
			}
			if (after < w - slack)
				return false;
		}
		return true;
	}

	@Override
	public boolean equals(Object o)
	{
		if (!(o instanceof BorderStrip))
			return false;
		BorderStrip s = (BorderStrip) o;
		return java.util.Objects.equals(style, s.style) && same(startDistance, s.startDistance) && same(endDistance, s.endDistance)
			&& same(startWidth, s.startWidth) && same(endWidth, s.endWidth) && same(startHeight, s.startHeight) && same(endHeight, s.endHeight)
			&& java.util.Objects.equals(surface, s.surface) && java.util.Objects.equals(fenceStyle, s.fenceStyle) && same(fenceHeight, s.fenceHeight)
			&& java.util.Objects.equals(fenceSurface, s.fenceSurface) && java.util.Objects.equals(fencePosition, s.fencePosition);
	}

	@Override
	public int hashCode()
	{
		return java.util.Objects.hash(style, startDistance, endDistance, startWidth, endWidth, startHeight, endHeight, surface, fenceStyle,
			fenceHeight, fenceSurface, fencePosition);
	}

	private static boolean same(double a, double b)
	{
		return Double.isNaN(a) ? Double.isNaN(b) : a == b;
	}

	@Override
	public String toString()
	{
		return style() + (hasDistance() ? " @" + startDistance + "-" + endDistance : "") + " w " + startWidth + "-" + endWidth + " h " + startHeight
			+ "-" + endHeight + " " + surface + (hasFence() ? " fence " + fenceStyle + " " + fenceHeight + " " + fenceSurface + " " + fencePosition : "");
	}
}
