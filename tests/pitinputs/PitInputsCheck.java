/*
 *   PitInputsCheck.java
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

import java.io.File;

import utils.GameType;
import utils.SegmentVector;
import utils.check.LoadedTrack;
import utils.check.TrackLoader;
import utils.circuit.BarrierSides;
import utils.circuit.Curve;
import utils.circuit.PitGenerator;
import utils.circuit.Pits;
import utils.circuit.Segment;
import utils.circuit.SegmentSide;
import utils.circuit.Surface;

/**
 * Checks what the pit generator adds pits with from what OpenStreetMap has beside
 * a track (OsmPitInputs), and adds them, on the checker's oval with made-up pits
 * (OsmPits.Proposal): no download is read. See README.md.
 */
public class PitInputsCheck
{
	/** the track's file */
	private static File	file;
	/** the checks failed so far */
	private static int	failed;

	/** Not made: the checks are static. */
	private PitInputsCheck()
	{
	}

	/**
	 * Runs the checks, then exits 0 when they all passed, else 1.
	 *
	 * @param args the oval's file
	 * @throws Exception the track can't be read
	 */
	public static void main(String[] args) throws Exception
	{
		file = new File(args[0]);
		GameType csr = GameType.CARS_SPORTS_RACING, sd = GameType.SPEED_DREAMS, torcs = GameType.TORCS;

		// the buildings' places, across the start line; the speed limit with its units
		OsmPits.Proposal p = pits(450, 480, 60, 90);
		p.speedLimit = 80;
		for (GameType game : new GameType[] { csr, sd, torcs })
		{
			LoadedTrack t = track(game, false);
			OsmPitInputs in = OsmPitInputs.of(t, p, 0, Double.NaN);
			check(in.problem == null && in.driven.pitCount == 6 && in.pitLength == 15, game + ": 94 m of buildings, 6 pits of 15 m", in);
			// the start line 34.16 m into the pits: 4.16 m later, it's two pits in
			double later = (lap(t) - 480) % 15;
			added(game + ": OpenStreetMap's places, the pits lined up at the start line", t, in, 450, 480 + later, game == torcs ? 60 : 60 + later, 90, 6);
			Pits pits = t.getPits();
			check("right".equals(pits.getSide()) && pits.getSpeedLimitValue() == 80 && (game == torcs ? "km/h" : "kph").equals(pits.getSpeedLimitUnits())
				&& Double.isNaN(pits.getLength()), game + ": the side, the speed limit with units, the default pit length", in);
			check("asphalt".equals(in.parts.getEntry().getSurface()) && "b-asphalt-l1p".equals(in.parts.getExit().getBorderSurface())
				&& "asphalt-pits".equals(in.parts.getPits().getSurface()) && "wall".equals(in.parts.getPits().getBorderType()),
				game + ": the dialog's defaults: paved, a dotted border, a pit wall", in);
			check(in.lineUp == null && in.notes.size() == 1 && in.notes.get(0).startsWith("The pits are 4.16 m later"),
				game + ": the pits moved so the start line is a whole number of them in: said", in);
		}
		// with variable-width borders the sides go on from the track's
		LoadedTrack variable = track(csr, true);
		OsmPitInputs in = OsmPitInputs.of(variable, p, 0, Double.NaN);
		check(in.problem == null && "grass".equals(in.parts.getEntry().getSurface()) && "asphalt".equals(in.parts.getEntry().getBorderSurface()),
			"variable-width borders: the track's side, a plain border", in);
		check(in.lineUp == null && in.notes.isEmpty(), "variable-width borders: the pits not moved for the start line", in);
		added("variable-width borders", variable, in, 450, 480, 60, 90, 6);

		// the start line nearer a whole number of pits the other way: earlier; with no room before them for that, later
		double lap = lap(track(csr, false));
		p = pits(450, lap - 40, 60, 90);
		LoadedTrack earlier = track(csr, false);
		in = OsmPitInputs.of(earlier, p, 6, Double.NaN);
		added("the pits lined up 5 m earlier", earlier, in, 450, lap - 45, 55, 90, 6);
		p = pits(lap - 44, lap - 40, 60, 90);
		earlier = track(csr, false);
		in = OsmPitInputs.of(earlier, p, 6, Double.NaN);
		added("an entry 4 m before the pits: lined up 10 m later", earlier, in, lap - 44, lap - 30, 70, 90, 6);
		// a start 3 m before a spiral that would line up 5 m later, in it: 10 m earlier, though that's further
		// (the spiral's radius one that puts the start line there)
		double before = Double.NaN, round = Double.NaN;
		for (double radius = 60; radius < 400 && Double.isNaN(before); radius += 0.25)
		{
			earlier = track(csr, false);
			((Curve) earlier.getTrackData().getSegments().get(3)).setRadiusEnd(radius);
			PitLaneFit.reshape(earlier);
			round = lap(earlier);
			before = BarrierSides.segmentStarts(earlier.getTrackData().getSegments())[3] - 3;
			if (Math.abs((round - before) % 15 - 5) > 0.5)
				before = Double.NaN;
		}
		double rest = (round - before) % 15;
		int holds = (int) Math.ceil((round - before) / 15) + 2;
		double after = before + holds * 15 + 2 - round;
		p = pits(before - 40, before, after, 95);
		in = OsmPitInputs.of(earlier, p, holds, Double.NaN);
		added("a spiral where the pits would start later: earlier", earlier, in, before - 40, before + rest - 15, after + rest - 15, 95, holds);
		p = pits(450, 0, 62, 90);
		in = OsmPitInputs.of(track(csr, false), p, 0, Double.NaN);
		check(in.problem == null && in.lineUp == null && in.notes.isEmpty() && in.driven.pitsOffset == 0, "pits from the start line on: not moved", in);

		// on the left, after the line; how many and the speed limit as asked
		p = pits(5, 15, 90, 99);
		p.side = "left";
		LoadedTrack t = track(csr, false);
		in = OsmPitInputs.of(t, p, 3, 60);
		check(in.problem == null && in.driven.pitCount == 3 && in.speedLimit == 60 && in.lineUp == null, "3 pits and 60 km/h asked for", in);
		added("3 pits asked for, on the left", t, in, 5, 15, 90, 99, 3);
		// more than fit: shorter ones, with room after them for the stop buildings segment
		t = track(csr, false);
		in = OsmPitInputs.of(t, p, 10, Double.NaN);
		check(in.problem == null && in.pitLength == 7.4 && in.notes.size() == 1, "10 pits in 75 m: 7.4 m long, said", in);
		added("10 pits in 75 m", t, in, 5, 15, 90, 99, 10);
		check(t.getPits().getLength() == 7.4, "the track's pits get the shorter length", in);
		// 5 pits fill 75 m: a hair shorter, to leave that room
		p.pits = 5;
		in = OsmPitInputs.of(track(csr, false), p, 0, Double.NaN);
		check(in.problem == null && in.driven.pitCount == 5 && in.pitLength == 14.8, "5 pits in 75 m: 14.8 m long", in);
		in = OsmPitInputs.of(track(torcs, false), p, 0, Double.NaN);
		check(in.problem == null && in.driven.pitCount == 5 && in.pitLength == 15, "TORCS: 5 pits in 75 m, 15 m long", in);

		// no buildings, or one too short: where the lane runs beside the track
		p = pits(5, 15, 90, 99);
		p.buildingsStart = p.buildingsEnd = Double.NaN;
		p.pits = 0;
		in = OsmPitInputs.of(track(csr, false), p, 0, Double.NaN);
		check(in.problem == null && in.driven.pitCount == 4 && in.notes.size() == 1, "no buildings: 4 pits along the lane, said", in);
		p.buildingsStart = 30;
		p.buildingsEnd = 43;
		in = OsmPitInputs.of(track(csr, false), p, 0, Double.NaN);
		check(in.problem == null && in.driven.pitCount == 4 && Math.abs(in.driven.pitsOffset - 15) < 1e-6, "a building of 13 m: along the lane too", in);
		p.start = 80;
		in = OsmPitInputs.of(track(csr, false), p, 0, Double.NaN);
		check(in.problem != null && in.problem.startsWith("There's no room for a pit"), "10 m of lane: no room", in);

		// an entry in a spiral: at its nearer end; and measured both ways past it
		t = track(csr, false);
		Curve spiral = (Curve) t.getTrackData().getSegments().get(3);
		spiral.setRadiusEnd(150);
		PitLaneFit.reshape(t);
		double[] starts = BarrierSides.segmentStarts(t.getTrackData().getSegments());
		double[] pos = PitGenerator.positions(t);
		check(spiral.getFormulaLength() - (starts[4] - starts[3]) > 1, "the spiral is longer by its formula than driven", null);
		check(Math.abs(pos[4] - starts[4]) < 0.01 && Math.abs(pos[pos.length - 1] - lap(t)) < 0.02, "the pit generator measures it as driven", null);
		LoadedTrack split = track(csr, false);
		((Curve) split.getTrackData().getSegments().get(3)).setRadiusEnd(150);
		PitLaneFit.reshape(split);
		java.lang.reflect.Method pieceAt = PitLaneFit.class.getDeclaredMethod("pieceAt", utils.check.TrackContext.class, double.class);
		pieceAt.setAccessible(true);
		double at = starts[3] + 0.6 * (starts[4] - starts[3]), stepLength = (starts[4] - starts[3]) / split.getTrackData().getSegments().get(3).nbSteps;
		Object piece = pieceAt.invoke(null, split, at);
		int index = split.getTrackData().getSegments().indexOf(piece);
		check(index == 4 && Math.abs(BarrierSides.segmentStarts(split.getTrackData().getSegments())[4] - at) <= stepLength / 2 + 0.01,
			"Fit the Lane splits it at the step nearest where it's asked to", null);
		p = pits(starts[3] + 5, 10, 90, 99);
		in = OsmPitInputs.of(t, p, 0, Double.NaN);
		check(in.problem == null && in.notes.size() == 1 && in.notes.get(0).startsWith("The entry is 5.0 m earlier"), "an entry 5 m into a spiral: at its start, said", in);
		added("an entry in a spiral", t, in, starts[3], 10, 90, 99, 5);

		// what can't be used
		p = pits(450, 480, 60, 90);
		p.entryMadeUp = true;
		problem("The pit lane's entry is detached", p);
		p = pits(450, 480, 60, 90);
		p.exitAttached = false;
		problem("The pit lane's exit is detached", p);
		p.entryAttached = false;
		problem("The pit lane's entry and exit are detached", p);
		p.pitsAttached = false;
		problem("The pit lane beside the pits is detached", p);
		p.side = null;
		problem("OpenStreetMap has no pit lane beside the track", p);
		p = pits(100, 90, 60, 40);
		problem("What OpenStreetMap has for the pits doesn't fit the track: The entry, pits and exit are", p);
		t = track(csr, false);
		t.getTrackData().getSurfaces().removeIf(s -> "asphalt-pits".equals(s.getName()));
		in = OsmPitInputs.of(t, pits(450, 480, 60, 90), 0, Double.NaN);
		check(in.problem != null && in.problem.startsWith("The track has no surface \"asphalt-pits\""), "a surface the track can't use", in);

		System.out.println(failed == 0 ? "Pit inputs: all as expected" : failed + " FAILED");
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * What OpenStreetMap might have for pits: on the right, all attached, the lane
	 * beside the track as far as the buildings.
	 *
	 * @param entry where the entry is, m along the lap
	 * @param start where the buildings start, m
	 * @param end where they end, m
	 * @param exit where the exit is, m
	 * @return it
	 */
	private static OsmPits.Proposal pits(double entry, double start, double end, double exit)
	{
		OsmPits.Proposal p = new OsmPits.Proposal();
		p.side = "right";
		p.entry = entry;
		p.start = p.buildingsStart = start;
		p.end = p.buildingsEnd = end;
		p.exit = exit;
		p.pits = 6;
		p.entryAttached = p.pitsAttached = p.exitAttached = true;
		return p;
	}

	/**
	 * The oval, with the surfaces a game's data has for pits.
	 *
	 * @param game the game
	 * @param experimental whether CSR's experimental preference is on
	 * @return it, its shapes worked out
	 * @throws Exception it can't be read
	 */
	private static LoadedTrack track(GameType game, boolean experimental) throws Exception
	{
		LoadedTrack settings = new LoadedTrack(game, "", "");
		settings.setVariableBorderWidthPreference(experimental);
		LoadedTrack t = TrackLoader.load(file, settings, (title, message, error) -> {
		});
		for (String name : new String[] { "asphalt", "asphalt-pits", "b-asphalt-l1p" })
		{
			Surface surface = new Surface();
			surface.setName(name);
			t.getTrackData().getSurfaces().add(surface);
		}
		PitLaneFit.reshape(t);
		return t;
	}

	/**
	 * The lap's length as the game drives it.
	 *
	 * @param t the track
	 * @return it, m
	 */
	private static double lap(LoadedTrack t)
	{
		SegmentVector data = t.getTrackData().getSegments();
		return BarrierSides.segmentStarts(data)[data.size()];
	}

	/**
	 * Adds the pits, and checks where they are and how many the game places.
	 *
	 * @param what what's checked
	 * @param t the track
	 * @param in the inputs
	 * @param entry where the entry should start, m along the lap
	 * @param start where the pits should start, m
	 * @param end where they should end, m
	 * @param exit where the exit should end, m
	 * @param count how many pits there should be
	 */
	private static void added(String what, LoadedTrack t, OsmPitInputs in, double entry, double start, double end, double exit, int count)
	{
		if (in.problem != null)
		{
			check(false, what + ": added", in);
			return;
		}
		// (a wall of its own where the entry is: its width and height stay with it)
		SegmentSide wall = "left".equals(in.side) ? t.getTrackData().getSegments().get(3).getLeft() : t.getTrackData().getSegments().get(3).getRight();
		wall.setBarrierStyle("wall");
		wall.setBarrierSurface("wall");
		wall.setBarrierWidth(0.4);
		wall.setBarrierHeight(1.5);
		String problem = in.add(t);
		if (problem != null)
		{
			check(false, what + ": added (" + problem + ")", in);
			return;
		}
		boolean kept = true;
		for (Segment segment : t.getTrackData().getSegments())
		{
			SegmentSide side = "left".equals(in.side) ? segment.getLeft() : segment.getRight();
			kept &= side.getBarrierStyle() == null || side.getBarrierStyle().isEmpty() || side.getBarrierWidth() > 0 && side.getBarrierHeight() > 0;
		}
		check(kept, what + ": every barrier with a style of its own has its width and height", in);
		PitGenerator generator = new PitGenerator(t, null);
		check(t.getPits().getGenerator() != null && t.getPits().getGenerator().getSegmentsKey() == generator.pitSegmentsKey() && !in.done.isEmpty(),
			what + ": the generator's settings kept with the pits, what was done said", in);
		SegmentVector data = t.getTrackData().getSegments();
		double[] starts = BarrierSides.segmentStarts(data);
		Pits pits = t.getPits();
		double[] at = { starts[index(data, pits.getEntry())], starts[index(data, pits.getStart())], starts[index(data, pits.getEnd()) + 1],
			starts[index(data, pits.getExit()) + 1] }, expected = { entry, start, end, exit };
		int placed = generator.pitLayout().pits.size();
		boolean ok = placed == count && generator.pitLayout().lineProblem() == null;
		for (int i = 0; i < at.length; i++)
			ok &= Math.abs(at[i] - expected[i]) < 0.02;
		check(ok, what + ": where they should be, " + count + " pits (they're at " + java.util.Arrays.toString(at) + ", " + placed + " pits)", in);
	}

	/**
	 * Where a segment is.
	 *
	 * @param data the segments
	 * @param name its name
	 * @return its index
	 */
	private static int index(SegmentVector data, String name)
	{
		return data.indexOf(data.getSegmentFromName(name));
	}

	/**
	 * Checks what's said when what OpenStreetMap has can't be used.
	 *
	 * @param expected how it should start
	 * @param p what it has
	 * @throws Exception the track can't be read
	 */
	private static void problem(String expected, OsmPits.Proposal p) throws Exception
	{
		OsmPitInputs in = OsmPitInputs.of(track(GameType.CARS_SPORTS_RACING, false), p, 0, Double.NaN);
		check(in.problem != null && in.problem.startsWith(expected), "said: " + expected, in);
	}

	/**
	 * Says whether a check passed.
	 *
	 * @param ok whether it did
	 * @param what what's checked
	 * @param in the inputs, said when it didn't, or null
	 */
	private static void check(boolean ok, String what, OsmPitInputs in)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (ok || in == null ? "" : ": " + in.lines()));
		if (!ok)
			failed++;
	}
}
