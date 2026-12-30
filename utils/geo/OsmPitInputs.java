/*
 *   OsmPitInputs.java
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
package utils.geo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import utils.SegmentVector;
import utils.check.TrackContext;
import utils.circuit.BarrierSides;
import utils.circuit.Curve;
import utils.circuit.PitGenerator;
import utils.circuit.PitLengths;
import utils.circuit.Pits;
import utils.circuit.RoadTexture;

/**
 * What the pit generator (PitGenerator: Properties > Pits, Add Pits using lengths)
 * adds pits with from what OpenStreetMap has beside the track (OsmPits): the side,
 * the lengths of the entry, the pits and the exit and where they are, how many pits
 * and the speed limit are OpenStreetMap's; the pit width, the pit length and the
 * parts' surfaces and borders are the pits dialog's defaults. For pits without the
 * experimental borders Fit the Lane (PitLaneFit) needs. The track isn't changed
 * until set, and the pits aren't added here.
 */
public final class OsmPitInputs
{
	/** the least left of the pits after the last one, for the stop buildings segment, m (Speed Dreams and CSR) */
	private static final double		AFTER_PITS	= 1;
	/** how near a segment's end a place is put at it, not the segment split there, m */
	private static final double		NEAR_END	= 0.5;

	/** why pits can't be added with what OpenStreetMap has, or null when they can: the rest is only there then */
	public String					problem;
	/** "right" or "left" */
	public String					side;
	/** where the pits go, as the game drives the track, m from the start line: OpenStreetMap's places */
	public PitLengths				driven;
	/**
	 * the same as the pits dialog's fields measure it: by the segments' formula lengths,
	 * which are longer than the game drives where the track has spirals; to a centimeter
	 */
	public PitLengths				lengths;
	/** where the pits' parts go along the track as the generator measures it (PitGenerator.placePitSegments) */
	public PitLengths.Positions		positions;
	/** where the start line is in the pits when the pit boxes wouldn't line up across it (the dialog asks what to do); null when they do */
	public PitLengths.LineUp		lineUp;
	/** how long a pit is, m: 15, or less when the pits asked for don't fit */
	public double					pitLength;
	/** the speed limit, km/h, NaN for none known (the game's own) */
	public double					speedLimit	= Double.NaN;
	/** the settings of the generator's entry, pits and exit */
	public Pits.Generator			parts;
	/** what's worth saying about them, a line each */
	public final List<String>		notes		= new ArrayList<String>();

	/** Made by of. */
	private OsmPitInputs()
	{
	}

	/**
	 * The inputs for a track, as it is.
	 *
	 * @param context the track, its segments' shapes worked out
	 * @param p what OpenStreetMap has for its pits (PitsJob.find)
	 * @param pits how many pits, 0 for as many as OpenStreetMap's pit buildings hold (with none, as the pit lane beside the track does)
	 * @param speed the speed limit, km/h, NaN for OpenStreetMap's
	 * @return them, with a problem when pits can't be added
	 */
	public static OsmPitInputs of(TrackContext context, OsmPits.Proposal p, int pits, double speed)
	{
		OsmPitInputs in = new OsmPitInputs();
		in.problem = unusable(p);
		if (in.problem != null)
			return in;
		in.side = p.side;
		in.speedLimit = !Double.isNaN(speed) ? speed : p.speedLimit;
		boolean torcs = !context.getGameType().hasPitOptions();
		SegmentVector data = context.getTrackData().getSegments();
		// along the lap as the game drives it (and places the pits), and as the generator adds up its segments
		double[] driven = BarrierSides.segmentStarts(data), pos = PitGenerator.positions(data);
		double lap = driven[data.size()];
		// the buildings, when they hold a pit; else where the lane runs beside the track
		boolean buildings = !Double.isNaN(p.buildingsStart) && from(p.buildingsStart, p.buildingsEnd, lap) >= OsmPits.PIT_LENGTH;
		double pitsFrom = buildings ? p.buildingsStart : p.start, pitsTo = buildings ? p.buildingsEnd : p.end;
		// a spiral can't be split just anywhere, so at its nearer end; the entry and exit stay clear of the pits
		double start = in.outsideSpiral(data, driven, pitsFrom, "pits' start", 0, from(pitsFrom, pitsTo, lap));
		double end = in.outsideSpiral(data, driven, pitsTo, "pits' end", from(start, pitsTo, lap), 0);
		double entry = in.outsideSpiral(data, driven, p.entry, "entry", 0, from(p.entry, start, lap)),
			exit = in.outsideSpiral(data, driven, p.exit, "exit", from(end, p.exit, lap), 0);
		double room = from(start, end, lap), entryLength = from(entry, start, lap), exitLength = from(end, exit, lap);

		// how many pits, and how long: after the last one the stop buildings segment has to fit (TORCS has none)
		double usable = torcs ? room : room - AFTER_PITS;
		int count = pits > 0 ? pits : (int) Math.floor(usable / OsmPits.PIT_LENGTH);
		if (pits <= 0 && buildings)
			count = Math.max(1, Math.min(p.pits, (int) Math.floor(room / OsmPits.PIT_LENGTH)));
		if (count < 1)
		{
			in.problem = String.format(Locale.US, "There's no room for a pit: the pit lane runs beside the track for only %.0f m, and a pit is %.0f m.", room,
				OsmPits.PIT_LENGTH);
			return in;
		}
		in.pitLength = OsmPits.PIT_LENGTH;
		if (count * in.pitLength > usable)
		{
			in.pitLength = Math.floor(usable / count * 100 + 1e-6) / 100;
			if (!(in.pitLength > 0))
			{
				in.problem = String.format(Locale.US, "%d pits don't fit in the %.0f m OpenStreetMap has for them.", count, room);
				return in;
			}
			in.notes.add(String.format(Locale.US, "%d pits of %.0f m don't fit in the %.2f m OpenStreetMap has for them%s: they're %.2f m long.", count,
				OsmPits.PIT_LENGTH, room, torcs ? "" : " (with 1 m after them, where the pit buildings stop)", in.pitLength));
		}
		if (!buildings)
			in.notes.add((Double.isNaN(p.buildingsStart) ? "OpenStreetMap has no pit buildings"
				: "The pit building OpenStreetMap has is too short for a pit") + ": the pits are where the pit lane runs beside the track"
				+ (pits > 0 ? "." : ", as many as fit."));
		double pitsLength = room;
		if (torcs)
		{
			// TORCS fills the pits with pits: they end with the last one, and the exit starts there
			pitsLength = count * in.pitLength;
			exitLength += room - pitsLength;
		}
		double from = PitLengths.wrap(start, lap);
		PitLengths lengths = new PitLengths(entryLength, false, from > lap / 2 ? from - lap : from, pitsLength, 0, count, exitLength);
		String wrong = lengths.problem(torcs, in.pitLength, lap);
		if (wrong != null)
		{
			in.problem = "What OpenStreetMap has for the pits doesn't fit the track: " + wrong + ".";
			return in;
		}
		PitLengths.Positions at = lengths.positions(torcs, in.pitLength, lap);
		in.driven = lengths;
		in.lineUp = lengths.lineUp(at, torcs, in.pitLength, lap);
		in.positions = at.converted(a -> along(a, driven, pos));
		// the same as the dialog's fields would have them
		double total = pos[data.size()], pitStart = in.positions.pitStart;
		in.lengths = new PitLengths(cm(from(in.positions.entryStart, pitStart, total)), false, cm(pitStart > total / 2 ? pitStart - total : pitStart),
			cm(from(pitStart, in.positions.pitEnd, total)), 0, count, cm(from(in.positions.pitEnd, in.positions.exitEnd, total)));
		in.parts = new PitGenerator(context, null).defaultParts(in.lengths, "right".equals(p.side));
		String missing = missingSurface(context, in.parts);
		if (missing != null)
			in.problem = "The track has no surface \"" + missing + "\", which the pits need: is the game's data directory set?";
		return in;
	}

	/**
	 * Why the generator can't use what OpenStreetMap has. Unlike Fit the Lane
	 * (PitsJob.unusable) it needs no outline, as it makes a pit lane of its own width,
	 * but it needs both an entry and an exit: the games have no pits without them.
	 *
	 * @param p what OpenStreetMap has
	 * @return why, or null when it can
	 */
	public static String unusable(OsmPits.Proposal p)
	{
		if (p == null || p.side == null)
			return "OpenStreetMap has no pit lane beside the track.";
		if (!p.pitsAttached)
			return "The pit lane beside the pits is detached from the track as OpenStreetMap has it: the games have pits only on the track's side.";
		boolean entry = p.entryAttached && !p.entryMadeUp, exit = p.exitAttached && !p.exitMadeUp;
		if (!entry || !exit)
			return "The pit lane's " + (!entry && !exit ? "entry and exit are" : !entry ? "entry is" : "exit is")
				+ " detached from the track as OpenStreetMap has it: the pits need both an entry and an exit on the track's side.";
		if (Double.isNaN(p.entry) || Double.isNaN(p.pitsStart()) || Double.isNaN(p.pitsEnd()) || Double.isNaN(p.exit))
			return "Where the pit lane's entry, pits and exit are isn't known.";
		return null;
	}

	/**
	 * Gives the track's pits what the generator takes from them: the side, the pit
	 * length and the speed limit (the pit width, the dialog's default, is left as it is).
	 *
	 * @param context the track
	 */
	public void set(TrackContext context)
	{
		Pits pits = context.getPits();
		pits.setSide(side);
		pits.setLength(pitLength == OsmPits.PIT_LENGTH ? Double.NaN : pitLength);
		if (!Double.isNaN(speedLimit))
		{
			pits.setSpeedLimitValue(speedLimit);
			// without units the games take it as meters per second
			pits.setSpeedLimitUnits(context.getGameType().hasPitOptions() ? "kph" : "km/h");
		}
	}

	/**
	 * The inputs in words.
	 *
	 * @return a line each; the problem when there is one
	 */
	public List<String> lines()
	{
		List<String> lines = new ArrayList<String>();
		if (problem != null)
		{
			lines.add(problem);
			return lines;
		}
		lines.add(String.format(Locale.US, "%s side: entry length %.2f m, pits offset %.2f m, pits length %.2f m, exit length %.2f m, %d pits of %s m",
			side, driven.entryLength, driven.pitsOffset, driven.pitsLength, driven.exitLength, driven.pitCount, trim(pitLength)));
		if (Math.abs(lengths.entryLength - driven.entryLength) > 0.05 || Math.abs(lengths.pitsOffset - driven.pitsOffset) > 0.05
			|| Math.abs(lengths.pitsLength - driven.pitsLength) > 0.05 || Math.abs(lengths.exitLength - driven.exitLength) > 0.05)
			lines.add(String.format(Locale.US, "as Properties > Pits measures them (spirals by their formula length): entry length %.2f m, pits offset %.2f m, "
				+ "pits length %.2f m, exit length %.2f m", lengths.entryLength, lengths.pitsOffset, lengths.pitsLength, lengths.exitLength));
		lines.add(Double.isNaN(speedLimit) ? "speed limit: OpenStreetMap doesn't say" : "speed limit: " + trim(speedLimit) + " km/h");
		if (lineUp != null)
			lines.add(String.format(Locale.US, "the start line is %.2f m into the pits, %.2f m past a whole number of them: the pit boxes after it won't line up",
				lineUp.toLine, lineUp.rest));
		lines.addAll(notes);
		return lines;
	}

	/**
	 * A place a segment can be made to start or end at: itself, but in a spiral, which
	 * can only be split where one of the game's steps ends (and is then measured
	 * differently), the spiral's nearer end, or the other when that's past a limit; at
	 * a segment's end when it's too near one to split the segment.
	 *
	 * @param data the segments
	 * @param driven where they start, m
	 * @param at the place, m
	 * @param what what's there, in words
	 * @param back how far back it can go, m, 0 for no limit
	 * @param on how far on it can go, m, 0 for no limit
	 * @return the place, m
	 */
	private double outsideSpiral(SegmentVector data, double[] driven, double at, String what, double back, double on)
	{
		int n = data.size();
		double a = PitLengths.wrap(at, driven[n]);
		int i = 0;
		while (i < n - 1 && driven[i + 1] <= a)
			i++;
		double before = a - driven[i], after = driven[i + 1] - a;
		if (Math.min(before, after) < NEAR_END)
			return before <= after ? driven[i] : PitLengths.wrap(driven[i + 1], driven[n]);
		if (!(data.get(i) instanceof Curve))
			return a;
		Curve curve = (Curve) data.get(i);
		if (curve.getValidRadiusEnd() == curve.getRadiusStart())
			return a;
		boolean earlier = before <= after;
		if (earlier && back > 0 && before > back - AFTER_PITS)
			earlier = false;
		else if (!earlier && on > 0 && after > on - AFTER_PITS)
			earlier = true;
		notes.add(String.format(Locale.US, "The %s is %.1f m %s than OpenStreetMap has it, at the %s of %s: a spiral can't be split just anywhere.", what,
			earlier ? before : after, earlier ? "earlier" : "later", earlier ? "start" : "end", curve.getName()));
		return earlier ? driven[i] : PitLengths.wrap(driven[i + 1], driven[n]);
	}

	/**
	 * A place along the lap as the pit generator measures it: by the segments' lengths
	 * from their formula, not as the game drives them (which a spiral's steps change).
	 *
	 * @param at the place as OsmPits has it, m
	 * @param driven where the segments start as OsmPits measures (BarrierSides.segmentStarts), and the lap's length
	 * @param pos where they start as the generator does (PitGenerator.positions), and the lap's length
	 * @return the place as the generator measures it, from the start line to less than the lap's length
	 */
	static double along(double at, double[] driven, double[] pos)
	{
		int n = driven.length - 1;
		double a = PitLengths.wrap(at, driven[n]);
		int i = 0;
		while (i < n - 1 && driven[i + 1] <= a)
			i++;
		double length = driven[i + 1] - driven[i];
		return pos[i] + (length > 0 ? (a - driven[i]) / length * (pos[i + 1] - pos[i]) : 0);
	}

	/**
	 * How far one place is after another, round the lap.
	 *
	 * @param a the first, m
	 * @param b the other, m
	 * @param lap the lap's length, m
	 * @return how far, from 0 to less than the lap's length
	 */
	private static double from(double a, double b, double lap)
	{
		return ((b - a) % lap + lap) % lap;
	}

	/**
	 * A length as the dialog's fields have it.
	 *
	 * @param v the length, m
	 * @return it to a centimeter
	 */
	private static double cm(double v)
	{
		return Math.round(v * 100) / 100.0;
	}

	/**
	 * A number in words.
	 *
	 * @param v the number
	 * @return it to 0.01, a whole one without decimals
	 */
	private static String trim(double v)
	{
		return v == Math.rint(v) ? Long.toString((long) v) : String.format(Locale.US, "%.2f", v);
	}

	/**
	 * A surface the parts use that the track can't: not its own, nor the game's.
	 *
	 * @param context the track
	 * @param parts the parts
	 * @return its name, or null for none
	 */
	private static String missingSurface(TrackContext context, Pits.Generator parts)
	{
		Pits.GeneratorPart[] all = { parts.getEntry(), parts.getPits(), parts.getExit() };
		for (Pits.GeneratorPart part : all)
			for (String name : new String[] { part.getSurface(), "none".equals(part.getBorderType()) ? null : part.getBorderSurface() })
				if (name != null && RoadTexture.findSurface(context, name) == null)
					return name;
		return null;
	}
}
