/*
 *   PitDrive.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package gui.view3d;

import java.util.Locale;

import utils.circuit.BorderStrip;
import utils.circuit.GameTrack;
import utils.circuit.GameTrack.Seg;
import utils.circuit.Pits;

/**
 * The way through the pits for the 3D view's drive (CameraPlayer): off the road's
 * edge into the pit entry's lane as soon as that's wide enough, along it, down the pit
 * lane's fast lane (between the pit wall and where the cars stop) and back on at the
 * exit's lane's end, not across the grass between the road and the lane; and the pit lane's speed limit,
 * which the games have from the pit start to the pit end.
 */
final class PitDrive
{
	/** how hard the car brakes for the limit, m/s2 */
	static final double			BRAKING		= 10;
	/** how far before the entry and after the exit the car goes over to the road's edge and back, m */
	static final double			MERGE		= 100;
	/** half a car and a little room, m: how near the lane's edges, a wall or the road's edge the path goes */
	private static final double	HALF_CAR	= 1.3;
	/** about how far apart the path's places are, m */
	private static final double	STEP		= 2;
	/** how long the way over into the lane and back is, m: from where the lane is wide enough for a car, on into the pits where the entry or the exit is shorter */
	private static final double	RAMP		= 60;
	/** how long the way over from the road's edge at its ends is, where a wall is there already, m */
	private static final double	OPENING		= 30;
	/** how wide a strip of grass beside the road's edge is where the path has to be past it, m: a narrower one is where the lane leaves the road */
	private static final double	STRIP		= 0.5;
	/** how fast the path goes across at most to get past a wall's or a grass strip's end, m per m */
	private static final double	SWERVE		= 0.15;
	/** how far either way the path is smoothed, in its places */
	private static final int	SMOOTH		= 5;
	/** the games' limit when the track has none, m/s */
	private static final double	DEFAULT_LIMIT	= 25;

	private final GameTrack		track;
	private final boolean		right;
	private final double		total;
	/** where the entry starts, m from the start line, and how far after that the pits start and end and the exit ends */
	final double				entry, start, end, exit;
	/** the speed limit, m/s */
	final double				limit;
	/** how far apart the path's places are, m: evenly along the way */
	private final double		step;
	/** how far outside the road's edge the path is, a step apart from the entry's start to the exit's end */
	final double[]				out;
	/** its places there, x and y */
	private final double[]		px, py;

	/**
	 * The way through a track's pits.
	 *
	 * @param track the track as the game builds it, or null
	 * @param pits its pits
	 * @return it, or null when the track has no pit lane to drive through: its entry,
	 *         start, end or exit isn't there, they aren't in that order, or the pits
	 *         have no side
	 */
	static PitDrive of(GameTrack track, Pits pits)
	{
		if (track == null || track.segs.isEmpty() || pits == null)
			return null;
		Seg entry = track.firstStep(pits.getEntry()), start = track.firstStep(pits.getStart()), end = track.firstStep(pits.getEnd()),
			exit = track.firstStep(pits.getExit());
		if (entry == null || start == null || end == null || exit == null)
			return null;
		double total = track.length();
		double toStart = from(entry.lgfromstart, start.lgfromstart, total), toEnd = from(entry.lgfromstart, after(end), total),
			toExit = from(entry.lgfromstart, after(exit), total);
		// (the pits can start in the entry's segment and end in the exit's)
		if (!(toEnd > toStart && toExit >= toEnd))
			return null;
		return new PitDrive(track, pits, entry.lgfromstart, toStart, toEnd, toExit);
	}

	/** Made by of. */
	private PitDrive(GameTrack track, Pits pits, double entry, double start, double end, double exit)
	{
		this.track = track;
		this.total = track.length();
		this.right = !"left".equals(pits.getSide());
		this.entry = entry;
		this.start = start;
		this.end = end;
		this.exit = exit;
		this.limit = limit(pits);
		double pitWidth = pits.getValidWidth();
		int n = (int) Math.ceil(exit / STEP) + 1;
		step = exit / (n - 1);
		double fast = Double.POSITIVE_INFINITY;
		double[] least = new double[n], most = new double[n], wanted = new double[n];
		// the ways in and out: from where the lane is first wide enough for a car, and to where it last is
		double ramp = Math.min(RAMP, exit / 4), in = start, off = end;
		for (int i = 0; i < n && i * step < start; i++)
			if (fits(i * step))
			{
				in = i * step;
				break;
			}
		for (int i = n - 1; i >= 0 && i * step > end; i--)
			if (fits(i * step))
			{
				off = i * step;
				break;
			}
		in = Math.min(in, Math.max(0, start - ramp));
		off = Math.max(off, Math.min(exit, end + ramp));
		for (int i = 0; i < n; i++)
		{
			double[] lane = lane(i * step);
			least[i] = lane[0];
			most[i] = lane[1];
			// the fast lane: beside where cars stop, when that leaves enough of the lane to drive in
			double at = i * step, inner = Math.max(0, lane[2]);
			double outer = Math.max(Math.min(lane[1], inner + 2), at >= start && at <= end ? lane[1] - pitWidth : Math.min(lane[1], fast));
			if (at >= start && at <= end)
				fast = outer;
			double middle = (inner + outer) / 2;
			// over from the road's edge to the lane and back, evenly but for its ends
			double part = Math.min((at - in) / ramp, (off - at) / ramp);
			part = Math.max(0, Math.min(1, part));
			part = part * part * (3 - 2 * part);
			wanted[i] = -HALF_CAR + (middle + HALF_CAR) * part;
		}
		// over before a wall or a strip of grass starts and until it ends, not round its ends in a step
		for (int i = 1; i < n; i++)
		{
			least[i] = Math.max(least[i], Math.min(most[i], least[i - 1] - SWERVE * step));
			least[n - 1 - i] = Math.max(least[n - 1 - i], Math.min(most[n - 1 - i], least[n - i] - SWERVE * step));
		}
		// and in from the lane's outer edge before the lane narrows
		for (int i = 1; i < n; i++)
		{
			most[i] = Math.min(most[i], Math.max(least[i], most[i - 1] + SWERVE * step));
			most[n - 1 - i] = Math.min(most[n - 1 - i], Math.max(least[n - 1 - i], most[n - i] + SWERVE * step));
		}
		// inside the lane, smoothed, and inside it again
		clamp(wanted, least, most);
		for (int k = 0; k < 3; k++)
		{
			wanted = smooth(wanted);
			clamp(wanted, least, most);
		}
		// off the road and on again at its ends, even where a wall between it and the lane starts or ends right there
		for (int i = 0; i < n; i++)
		{
			double part = Math.min(1, Math.min(i, n - 1 - i) * step / OPENING);
			wanted[i] = -HALF_CAR + (wanted[i] + HALF_CAR) * part * part * (3 - 2 * part);
		}
		out = wanted;
		// its places, smoothed too: the road's edge itself can jump where its width changes
		double[] xs = new double[n], ys = new double[n];
		for (int i = 0; i < n; i++)
		{
			float[] at = point((entry + Math.min(i * step, exit)) % total, out[i]);
			xs[i] = at[0];
			ys[i] = at[1];
		}
		px = smooth(smooth(xs));
		py = smooth(smooth(ys));
	}

	/** @return values, each the mean of those within SMOOTH of it, as many either side (fewer toward the ends) */
	private static double[] smooth(double[] values)
	{
		int n = values.length;
		double[] smooth = new double[n];
		for (int i = 0; i < n; i++)
		{
			int reach = Math.min(SMOOTH, Math.min(i, n - 1 - i));
			double sum = 0;
			for (int k = i - reach; k <= i + reach; k++)
				sum += values[k];
			smooth[i] = sum / (2 * reach + 1);
		}
		return smooth;
	}

	/**
	 * How far outside the road's edge a car can be somewhere along the pits.
	 *
	 * @param at how far after the entry's start, m
	 * @return the least (less than 0: on the road; past the pit wall or the grass between
	 *         the road and the lane where there's one) and the most, m, and the least in
	 *         the lane itself (past the border)
	 */
	private double[] lane(double at)
	{
		Seg seg = track.segAt((entry + at) % total);
		float along = along(seg, at);
		Seg inner = right ? seg.rside : seg.lside, outer = inner == null ? null : right ? inner.rside : inner.lside;
		if (inner == null || inner == seg)
			return new double[] { -HALF_CAR, -HALF_CAR, -HALF_CAR };
		double border = outer != null ? GameTrack.width(inner, along) : 0, side = GameTrack.width(outer != null ? outer : inner, along);
		double least = -HALF_CAR, most = border + side - HALF_CAR, lane = Math.min(border + HALF_CAR, most);
		if (outer != null && walled(inner))
			// a wall between the road and the lane
			least = border + HALF_CAR;
		else if (outer != null && paved(outer) && !paved(inner))
		{
			// the lane past a strip of grass
			if (border > STRIP)
				least = border + HALF_CAR;
		}
		else if (outer != null && paved(inner) && !paved(outer))
		{
			// all the lane there is is the border: not out on the grass past it
			most = Math.max(least, border - HALF_CAR);
			lane = Math.min(HALF_CAR, most);
		}
		if (most < least)
			least = most = (least + most) / 2;
		return new double[] { least, most, Math.max(least, Math.min(most, lane)) };
	}

	/**
	 * @param at how far after the entry's start, m
	 * @return whether the lane beside the road there, past the border, is wide enough for a car
	 */
	private boolean fits(double at)
	{
		Seg seg = track.segAt((entry + at) % total);
		Seg inner = right ? seg.rside : seg.lside, outer = inner == null ? null : right ? inner.rside : inner.lside;
		Seg lane = outer != null && (paved(outer) || !paved(inner)) ? outer : inner;
		return lane != null && lane != seg && GameTrack.width(lane, along(seg, at)) >= 2 * HALF_CAR;
	}

	/** @return whether a border's or a side's surface is one to drive on: a road's (its lines and curbs too), not grass, sand or gravel */
	private static boolean paved(Seg seg)
	{
		String name = seg.surface == null ? "" : seg.surface.toLowerCase(Locale.ROOT);
		for (String kind : new String[] { "asphalt", "tarmac", "concrete", "road", "curb" })
			if (name.contains(kind))
				return true;
		return false;
	}

	/** @return whether a border is a wall or a fence, or has one of those across it (CSR's strips) */
	private static boolean walled(Seg border)
	{
		if (border.style == GameTrack.TR_WALL || border.style == GameTrack.TR_FENCE)
			return true;
		if (border.strips != null)
			for (BorderStrip strip : border.strips)
				if ("wall".equals(strip.getStyle()) || "fence".equals(strip.getStyle()))
					return true;
		return false;
	}

	private static void clamp(double[] values, double[] least, double[] most)
	{
		for (int i = 0; i < values.length; i++)
			values[i] = Math.max(least[i], Math.min(most[i], values[i]));
	}

	/** @return a place in a step as the game counts it: a length on a straight, an angle in a curve */
	private float along(Seg seg, double at)
	{
		double length = Math.max(0, Math.min(((entry + at) % total) - seg.lgfromstart, seg.length));
		return (float) (seg.type == GameTrack.TR_STR ? length : length / seg.radius);
	}

	/**
	 * Where the way through the pits goes at a place along the track.
	 *
	 * @param where m from the start line
	 * @return x and y from the entry's start to the exit's end, null elsewhere
	 */
	double[] at(double where)
	{
		double d = from(entry, where, total);
		if (d <= exit)
		{
			double i = Math.min(d / step, out.length - 1);
			int a = (int) i, b = Math.min(a + 1, out.length - 1);
			return new double[] { px[a] + (px[b] - px[a]) * (i - a), py[a] + (py[b] - py[a]) * (i - a) };
		}
		return null;
	}

	/**
	 * How far over to the way through the pits the car is before the entry and after the
	 * exit, where it goes across from the track's own path and back.
	 *
	 * @param where m from the start line
	 * @return a place on the road, x and y, as far from the center line as the way
	 *         through the pits is at the end it's going to or from (or at the road's
	 *         edge, where that's nearer; not out with the edge where another road joins),
	 *         and how much of the way across to it the car is; null further than MERGE
	 *         from both ends, and between them
	 */
	double[] merging(double where)
	{
		double d = from(entry, where, total);
		if (d <= exit)
			return null;
		// (no further either way than halfway round the rest of the lap)
		double merge = Math.min(MERGE, (total - exit) / 2), after = d - exit, before = total - d;
		if (after < merge || before < merge)
		{
			double t = 1 - Math.min(after, before) / merge;
			double end = half(after < before ? (entry + exit) % total : entry) + out[after < before ? out.length - 1 : 0];
			float[] at = point(where, Math.min(end - half(where), -HALF_CAR));
			return new double[] { at[0], at[1], t * t * (3 - 2 * t) };
		}
		return null;
	}

	/** @return how far the road's edge on the pit side is from the center line at a place (m from the start line), m */
	private double half(double where)
	{
		Seg seg = track.segAt(where);
		double length = Math.max(0, Math.min(where - seg.lgfromstart, seg.length));
		float along = (float) (seg.type == GameTrack.TR_STR ? length : length / seg.radius), toRight = GameTrack.centerToRight(seg, along);
		return right ? toRight : GameTrack.width(seg, along) - toRight;
	}

	/**
	 * Where a place outside the road's edge on the pit side is.
	 *
	 * @param where m from the start line
	 * @param outside how far outside the road's edge, m: less than 0 on the road
	 * @return x and y
	 */
	private float[] point(double where, double outside)
	{
		Seg seg = track.segAt(where);
		double length = Math.max(0, Math.min(where - seg.lgfromstart, seg.length));
		float along = (float) (seg.type == GameTrack.TR_STR ? length : length / seg.radius);
		return GameTrack.local2Global(seg, along, (float) (right ? -outside : GameTrack.width(seg, along) + outside));
	}

	/**
	 * How fast the car may go: the limit from the pit start to the pit end, and before
	 * it no faster than it can brake from.
	 *
	 * @param where m from the start line
	 * @return m/s
	 */
	double allowed(double where)
	{
		double d = from(entry, where, total);
		if (limited(where))
			return limit;
		double left = d < start ? start - d : total - d + start;
		return Math.sqrt(limit * limit + 2 * BRAKING * left);
	}

	/** @return whether the speed limit counts at a place (m from the start line): from the pit start to the pit end */
	boolean limited(double where)
	{
		double d = from(entry, where, total);
		return d >= start && d <= end;
	}

	/** @return the limit in words: "80 km/h" */
	String limitText()
	{
		return String.format(Locale.US, "%.0f km/h", limit * 3.6);
	}

	/**
	 * The pits' speed limit as the games read it.
	 *
	 * @param pits the pits
	 * @return m/s: without units it's in m/s, without a value 25
	 */
	static double limit(Pits pits)
	{
		double value = pits.getSpeedLimitValue();
		String units = pits.getSpeedLimitUnits();
		if (Double.isNaN(value) || value <= 0)
			return DEFAULT_LIMIT;
		if ("kph".equalsIgnoreCase(units) || "km/h".equalsIgnoreCase(units))
			return value / 3.6;
		return "mph".equalsIgnoreCase(units) ? value * 0.44704 : value;
	}

	/** @return where a segment ends: its first step given, where the next segment starts, m from the start line */
	private static double after(Seg first)
	{
		Seg s = first;
		double length = 0;
		do
		{
			length += s.length;
			s = s.next;
		}
		while (s != first && s.name != null && s.name.equals(first.name));
		return first.lgfromstart + length;
	}

	/** @return how far b is after a, round the lap, m */
	private static double from(double a, double b, double total)
	{
		return ((b - a) % total + total) % total;
	}
}
