/*
 *   LaneFitCheck.java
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
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;

import utils.GameType;
import utils.check.CheckMessage;
import utils.check.LoadedTrack;
import utils.check.TrackChecker;
import utils.check.TrackLoader;
import utils.circuit.Georeference;

/**
 * Fits a track's pit lane to OpenStreetMap's outline (gui.PitLaneFit, the pits
 * dialog's Fit the Lane) in memory, prints what it did, and checks the track
 * before and after: it fails when the fit leaves the checker anything new but
 * the pit boxes' texture notes (where the last pit and the finish line fall).
 * The track's files aren't changed.
 *
 * Exit codes: 0 fitted with nothing new, 1 something new or it couldn't fit, 2 it
 * couldn't run.
 */
public class LaneFitCheck
{
	/** what the checker may newly say after a fit: where the pits fall for the boxes' texture */
	private static final String[] EXPECTED = { "The last pit ends ", "The finish line is " };

	public static void main(String[] args) throws Exception
	{
		File dir = new File(args[0]);
		LoadedTrack t = load(dir);
		Georeference geo = t.getTrackData().getGeoreference();
		Imagery.Frame frame = new Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
		File raceways = new File(dir, "source/osm_raceways.json"), features = new File(dir, "source/osm_barriers.json");
		if (!raceways.isFile())
		{
			System.out.println("No " + raceways + ": the track wasn't imported from OpenStreetMap, or before the editor kept its download.");
			System.exit(2);
		}
		String barriers = features.isFile() ? new String(Files.readAllBytes(features.toPath()), "UTF-8") : null;
		OsmPits.Proposal p = OsmPits.propose(t, frame, new String(Files.readAllBytes(raceways.toPath()), "UTF-8"), barriers);
		gui.PitLaneFit.Result r = gui.PitLaneFit.fit(t, p, frame, barriers);
		System.out.println(dir.getName() + ":");
		System.out.println(r.report());
		if (r.problem != null)
			System.exit(1);
		// what the checker says now that it didn't before (surfaces aside: the game's data isn't here)
		Set<String> before = new HashSet<String>();
		for (CheckMessage m : new TrackChecker(load(dir)).check())
			before.add(m.toString());
		int unexpected = 0;
		for (CheckMessage m : new TrackChecker(t).check())
		{
			String text = m.toString();
			if (before.contains(text) || text.endsWith(" not found"))
				continue;
			boolean expected = false;
			for (String e : EXPECTED)
				expected |= text.startsWith(e);
			System.out.println((expected ? "note: " : "NEW: ") + text);
			if (!expected)
				unexpected++;
		}
		System.out.println(unexpected == 0 ? "nothing new from the checker" : unexpected + " new from the checker");
		System.exit(unexpected == 0 ? 0 : 1);
	}

	private static LoadedTrack load(File dir) throws Exception
	{
		LoadedTrack settings = new LoadedTrack(GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		LoadedTrack t = TrackLoader.load(new File(dir, dir.getName() + ".xml"), settings, (ti, m, e) -> {});
		gui.PitLaneFit.reshape(t);
		return t;
	}
}
