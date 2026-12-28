/*
 *   GroundStripsCheck.java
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import utils.GameType;
import utils.check.CheckMessage;
import utils.check.LoadedTrack;
import utils.check.TrackChecker;
import utils.check.TrackLoader;
import utils.circuit.Georeference;
import utils.circuit.RoadSurface;
import utils.circuit.Segment;
import utils.circuit.SegmentSide;
import utils.circuit.SideStrip;

/**
 * Gives a track's sides the surfaces of the ground across them from its
 * OpenStreetMap download (source/osm_barriers.json: surface areas and run-offs),
 * as Import features does with CSR's experimental preference on
 * (RoadSurface.sideStrips), in memory, and prints what each side gets. It fails
 * when a strip is narrower than RoadSurface.NARROWEST_STRIP at both ends, when the
 * strips don't fit in their side, or when the checker says anything new. The
 * track's files aren't changed.
 *
 * Usage: GroundStripsCheck track-directory [segment names to print...]. Exit codes:
 * 0 ok, 1 a check failed, 2 it couldn't run.
 */
public class GroundStripsCheck
{
	public static void main(String[] args) throws Exception
	{
		File dir = new File(args[0]);
		File features = new File(dir, "source/osm_barriers.json");
		if (!features.isFile())
		{
			System.out.println("No " + features);
			System.exit(2);
		}
		LoadedTrack t = load(dir);
		Georeference geo = t.getTrackData().getGeoreference();
		Imagery.Frame frame = new Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
		String json = new String(Files.readAllBytes(features.toPath()), "UTF-8");
		List<RoadSurface.Ground> grounds = new ArrayList<RoadSurface.Ground>();
		for (Barriers.SurfaceArea a : Barriers.parseSurfaces(json))
		{
			List<double[][]> ways = new ArrayList<double[][]>();
			for (int i = 0; i < a.lat.size(); i++)
				ways.add(xy(frame, a.lat.get(i), a.lon.get(i)));
			grounds.add(new RoadSurface.Ground(a.gameSurface(name -> true), ways));
		}
		int runoffs = 0, red = 0;
		for (Barriers.Runoff r : Barriers.parseRunoffs(json))
			if (r.area)
			{
				List<double[][]> ways = new ArrayList<double[][]>();
				ways.add(xy(frame, r.lat, r.lon));
				grounds.add(new RoadSurface.Ground(r.gameSurface(name -> true), ways));
				runoffs++;
				if (Barriers.paint(r.colour) != null)
					red++;
			}
		System.out.println(dir.getName() + ": " + grounds.size() + " areas of ground, " + runoffs + " of them run-offs, " + red + " painted (painted asphalt)");

		Set<String> before = new HashSet<String>();
		for (CheckMessage m : new TrackChecker(t).check())
			before.add(m.toString());
		List<RoadSurface.SideSurface> sides = RoadSurface.sideStrips(t, grounds);
		RoadSurface.applySideSurfaces(t, sides);
		utils.geo.PitLaneFit.reshape(t);

		Set<String> print = new HashSet<String>();
		for (int i = 1; i < args.length; i++)
			print.add(args[i]);
		int stripped = 0, bad = 0;
		java.util.Map<String, Integer> bySurface = new java.util.TreeMap<String, Integer>();
		for (RoadSurface.SideSurface s : sides)
		{
			SegmentSide side = s.right ? s.segment.getRight() : s.segment.getLeft();
			bySurface.merge(s.surface, 1, Integer::sum);
			if (!s.strips.isEmpty())
				stripped++;
			// how wide each is at the segment's ends, laid out from the side's inner edge (the last reaches the barrier)
			double[] w = s.segment.sideWidthsAtEnds(s.right);
			for (int k = 0; k < s.strips.size(); k++)
			{
				SideStrip strip = s.strips.get(k);
				bySurface.merge(strip.getSurface() + " (strip)", 1, Integer::sum);
				double[] a = w == null ? new double[] { 0, 1 } : SideStrip.across(s.strips, k, 0, w[0]);
				double[] b = w == null ? new double[] { 0, 1 } : SideStrip.across(s.strips, k, 1, w[1]);
				if (Math.max(a[1] - a[0], b[1] - b[0]) < RoadSurface.NARROWEST_STRIP - 0.011)
				{
					System.out.println("NARROW: " + s.segment.getName() + (s.right ? " right " : " left ") + strip);
					bad++;
				}
			}
			if (print.contains(s.segment.getName()))
				System.out.println("  " + s.segment.getName() + (s.right ? " right" : " left") + ": side " + s.surface + ", strips " + side.getStrips()
					+ " (found " + Math.round(s.found * 100) + "%)");
		}
		System.out.println(sides.size() + " sides changed, " + stripped + " with strips; surfaces: " + bySurface);
		for (Segment segment : t.getTrackData().getSegments())
			for (String name : print)
				if (segment.getName().equals(name))
					for (boolean right : new boolean[] { false, true })
					{
						double[] w = segment.sideWidthsAtEnds(right);
						System.out.println("  " + name + (right ? " right" : " left") + " now: side " + (right ? segment.getRight() : segment.getLeft()).getSideSurface()
							+ " " + (w == null ? "" : String.format(java.util.Locale.US, "%.2f-%.2f m", w[0], w[1])) + " strips "
							+ (right ? segment.getRight() : segment.getLeft()).getStrips());
					}
		int unexpected = 0;
		for (CheckMessage m : new TrackChecker(t).check())
		{
			String text = m.toString();
			if (before.contains(text) || text.endsWith(" not found"))
				continue;
			System.out.println("NEW: " + text);
			unexpected++;
		}
		System.out.println(unexpected == 0 && bad == 0 ? "ok" : (bad + " narrow strips, " + unexpected + " new from the checker"));
		System.exit(unexpected == 0 && bad == 0 ? 0 : 1);
	}

	private static double[][] xy(Imagery.Frame frame, double[] lat, double[] lon)
	{
		double[][] points = new double[lat.length][];
		for (int i = 0; i < points.length; i++)
			points[i] = frame.xy(lat[i], lon[i]);
		return points;
	}

	private static LoadedTrack load(File dir) throws Exception
	{
		LoadedTrack settings = new LoadedTrack(GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		return TrackLoader.load(new File(dir, dir.getName() + ".xml"), settings, (ti, m, e) -> {});
	}
}
