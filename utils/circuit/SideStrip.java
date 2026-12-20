/*
 *   SideStrip.java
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
 * CSR, experimental: a strip of a side with a surface of its own. A side is cut
 * across into slices, measured out from its inner edge (the border's outer edge,
 * which doesn't move when a refit moves the side's outer edge):
 * <ul>
 * <li>a strip with distances starts that far out from the inner edge ("start
 * distance" and "end distance" at the segment's start and end, linearly in
 * between); one without starts where the strip before it ends (the first at the
 * inner edge);</li>
 * <li>it is as wide as its widths say ("start width", "end width"); the last strip
 * may have none, and then reaches the side's outer edge;</li>
 * <li>the side's own surface fills whatever no strip covers: from the inner edge to
 * the first strip, the gaps between strips and past the last one;</li>
 * <li>a strip is cut off at the outer edge, and where it would start inside the
 * strip before it, at that strip's end.</li>
 * </ul>
 * One of a pair (distances or widths) given holds all along. They're a "Strips"
 * section in the side's section, each a numbered section with those keys and
 * "surface". The fitters and the segment editor end the strips with one without
 * widths, so they reach the barrier however the side's outer edge moves. A
 * segment's strips are its own: they don't carry on to the next segment.
 */
public final class SideStrip
{
	private final double	startDistance, endDistance, startWidth, endWidth;
	private final String	surface;

	public SideStrip(double startDistance, double endDistance, double startWidth, double endWidth, String surface)
	{
		// one of a pair given: the same all along
		this.startDistance = Double.isNaN(startDistance) ? endDistance : startDistance;
		this.endDistance = Double.isNaN(endDistance) ? startDistance : endDistance;
		this.startWidth = Double.isNaN(startWidth) ? endWidth : startWidth;
		this.endWidth = Double.isNaN(endWidth) ? startWidth : endWidth;
		this.surface = surface == null || surface.trim().isEmpty() ? null : surface.trim();
	}

	/** a strip with no distances: it starts where the one before it ends */
	public SideStrip(double startWidth, double endWidth, String surface)
	{
		this(Double.NaN, Double.NaN, startWidth, endWidth, surface);
	}

	/** m from the side's inner edge, NaN when neither distance is set */
	public double getStartDistance()
	{
		return startDistance;
	}

	/** m from the side's inner edge, NaN when neither distance is set */
	public double getEndDistance()
	{
		return endDistance;
	}

	/** m, NaN when neither width is set */
	public double getStartWidth()
	{
		return startWidth;
	}

	/** m, NaN when neither width is set */
	public double getEndWidth()
	{
		return endWidth;
	}

	/** @return its surface's name, null for none */
	public String getSurface()
	{
		return surface;
	}

	/** @return whether it has distances (else it starts where the strip before it ends) */
	public boolean hasDistance()
	{
		return !Double.isNaN(startDistance);
	}

	/** @return whether it has widths (else it reaches the side's outer edge) */
	public boolean hasWidth()
	{
		return !Double.isNaN(startWidth);
	}

	/** @return how wide it is a fraction t of the way along the segment (0 without widths) */
	public double widthAt(double t)
	{
		return hasWidth() ? startWidth + (endWidth - startWidth) * t : 0;
	}

	/** @return how far out from the side's inner edge it starts a fraction t of the way along (NaN without distances) */
	public double distanceAt(double t)
	{
		return hasDistance() ? startDistance + (endDistance - startDistance) * t : Double.NaN;
	}

	/** @return a copy with these distances */
	public SideStrip withDistances(double start, double end)
	{
		return new SideStrip(start, end, startWidth, endWidth, surface);
	}

	/** @return a copy with these widths */
	public SideStrip withWidths(double start, double end)
	{
		return new SideStrip(startDistance, endDistance, start, end, surface);
	}

	/** @return a copy with this surface */
	public SideStrip withSurface(String surface)
	{
		return new SideStrip(startDistance, endDistance, startWidth, endWidth, surface);
	}

	/**
	 * @return its part from a fraction t to u of the way along the segment, its values
	 *         there rounded to a millimetre (what isn't set stays unset)
	 */
	public SideStrip between(double t, double u)
	{
		return new SideStrip(hasDistance() ? mm(distanceAt(t)) : Double.NaN, hasDistance() ? mm(distanceAt(u)) : Double.NaN,
			hasWidth() ? mm(widthAt(t)) : Double.NaN, hasWidth() ? mm(widthAt(u)) : Double.NaN, surface);
	}

	private static double mm(double v)
	{
		return Math.round(v * 1000) / 1000.0;
	}

	/**
	 * The slices across a side with these strips a fraction t of the way along its
	 * segment, out from its inner edge: for each strip the gap of the side's own
	 * surface before it, then the strip; last the own surface past the last strip.
	 * Always 2n + 1 of them (some may be 0 wide), so they line up along the segment.
	 *
	 * @param width how wide the side is there
	 * @return {inner, outer} for each, m from the inner edge, inside [0, width]
	 */
	public static double[][] slices(java.util.List<SideStrip> strips, double t, double width)
	{
		int n = strips == null ? 0 : strips.size();
		double[][] r = new double[2 * n + 1][];
		double w = Math.max(0, width), end = 0;
		for (int k = 0; k < n; k++)
		{
			SideStrip s = strips.get(k);
			double in = s.hasDistance() ? Math.max(end, s.distanceAt(t)) : end;
			double out = s.hasWidth() ? in + Math.max(0, s.widthAt(t)) : w;
			in = Math.min(Math.max(0, in), w);
			out = Math.min(Math.max(in, out), w);
			r[2 * k] = new double[] { end, in };
			r[2 * k + 1] = new double[] { in, out };
			end = out;
		}
		r[2 * n] = new double[] { end, w };
		return r;
	}

	/**
	 * @return whether the strips fit a side that is w0 m wide at its segment's start and
	 *         w1 m at its end, as they are, not cut off: at both ends none starts inside
	 *         the strip before it, none starts or reaches past the side's outer edge, and
	 *         when reach (the side's barrier is locked) the last reaches that edge (it has
	 *         no widths, or ends there to a centimetre). No strips fit any side.
	 */
	public static boolean fits(java.util.List<SideStrip> strips, double w0, double w1, boolean reach)
	{
		final double slack = 0.01;
		if (strips == null || strips.isEmpty())
			return true;
		for (int end = 0; end < 2; end++)
		{
			double t = end, w = end == 0 ? w0 : w1, after = 0;
			for (int k = 0; k < strips.size(); k++)
			{
				SideStrip s = strips.get(k);
				if (!s.hasWidth() && k < strips.size() - 1)
					return false;
				double in = s.hasDistance() ? s.distanceAt(t) : after;
				if (in < after - slack || in > w + slack)
					return false;
				double out = s.hasWidth() ? in + Math.max(0, s.widthAt(t)) : Math.max(in, w);
				if (out > w + slack)
					return false;
				after = out;
			}
			if (reach && after < w - slack)
				return false;
		}
		return true;
	}

	/** @return {inner, outer} of strip k across the side there, as slices() has it */
	public static double[] across(java.util.List<SideStrip> strips, int k, double t, double width)
	{
		return slices(strips, t, width)[2 * k + 1];
	}

	@Override
	public boolean equals(Object o)
	{
		if (!(o instanceof SideStrip))
			return false;
		SideStrip s = (SideStrip) o;
		return same(startDistance, s.startDistance) && same(endDistance, s.endDistance) && same(startWidth, s.startWidth)
			&& same(endWidth, s.endWidth) && (surface == null ? s.surface == null : surface.equals(s.surface));
	}

	@Override
	public int hashCode()
	{
		return java.util.Objects.hash(startDistance, endDistance, startWidth, endWidth, surface);
	}

	private static boolean same(double a, double b)
	{
		return Double.isNaN(a) ? Double.isNaN(b) : a == b;
	}

	@Override
	public String toString()
	{
		return (hasDistance() ? "@" + startDistance + "-" + endDistance + " " : "") + startWidth + "-" + endWidth + " " + surface;
	}
}
