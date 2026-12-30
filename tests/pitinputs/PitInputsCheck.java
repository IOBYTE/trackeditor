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
			added(game + ": OpenStreetMap's places", t, in, 450, 480, game == torcs ? 480 + 90 - lap(t) : 60, 90, 6);
			Pits pits = t.getPits();
			check("right".equals(pits.getSide()) && pits.getSpeedLimitValue() == 80 && (game == torcs ? "km/h" : "kph").equals(pits.getSpeedLimitUnits())
				&& Double.isNaN(pits.getLength()), game + ": the side, the speed limit with units, the default pit length", in);
			check("asphalt".equals(in.parts.getEntry().getSurface()) && "b-asphalt-l1p".equals(in.parts.getExit().getBorderSurface())
				&& "asphalt-pits".equals(in.parts.getPits().getSurface()) && "wall".equals(in.parts.getPits().getBorderType()),
				game + ": the dialog's defaults: paved, a dotted border, a pit wall", in);
			check(in.lineUp != null, game + ": the start line isn't a whole number of pits in: said", in);
		}
		// with variable-width borders the sides go on from the track's
		LoadedTrack variable = track(csr, true);
		OsmPitInputs in = OsmPitInputs.of(variable, p, 0, Double.NaN);
		check(in.problem == null && "grass".equals(in.parts.getEntry().getSurface()) && "asphalt".equals(in.parts.getEntry().getBorderSurface()),
			"variable-width borders: the track's side, a plain border", in);
		added("variable-width borders", variable, in, 450, 480, 60, 90, 6);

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
		check(Math.abs(starts[4] - PitGenerator.positions(t.getTrackData().getSegments())[4]) > 1, "the spiral is longer by its formula than driven", null);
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
		boolean torcs = !t.getGameType().hasPitOptions();
		in.set(t);
		PitGenerator generator = new PitGenerator(t, null);
		String problem = generator.placePitSegments(in.positions, torcs, in.pitLength, !torcs)[1];
		PitGenerator.Problem added = problem == null ? generator.addPits(in.parts) : null;
		if (problem == null && added != null)
			problem = added.text;
		if (problem != null)
		{
			check(false, what + ": added (" + problem + ")", in);
			return;
		}
		PitLaneFit.reshape(t);
		SegmentVector data = t.getTrackData().getSegments();
		double[] starts = BarrierSides.segmentStarts(data);
		Pits pits = t.getPits();
		double[] at = { starts[index(data, pits.getEntry())], starts[index(data, pits.getStart())], starts[index(data, pits.getEnd()) + 1],
			starts[index(data, pits.getExit()) + 1] }, expected = { entry, start, end, exit };
		int placed = generator.pitLayout().pits.size();
		boolean ok = placed == count;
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
