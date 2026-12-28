/*
 *   ShapeCheck.java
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
package utils;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import gui.view3d.TrackScene;
import utils.check.LoadedTrack;
import utils.check.TrackLoader;
import utils.circuit.GameTrack;
import utils.circuit.Segment;
import utils.circuit.SideStrip;
import utils.circuit.Surface;

/**
 * Checks that the 3D view builds the track's shape without the surfaces'
 * roughness, which is a ripple only the physics has (GameTrack.heightL), while
 * keeping a curb's height (GameTrack.shapeL). For each game, on a copy of the track
 * in memory (trackgen's step 1 m, so that the scene has points between a step's
 * ends; CSR's with strips on every side, the experimental preference on), every
 * surface given 10 cm of roughness with a 0.7 m wavelength:
 * <ul>
 * <li>the physics' height ripples (heightL changes with the roughness);</li>
 * <li>the shape is the height without the roughness, curbs included (shapeL with
 * the roughness is heightL without it);</li>
 * <li>the scene is the same with the roughness and without;</li>
 * <li>no two points of the scene's sides at the same place are at different
 * heights: where one step's side ends and the next one's starts, they meet.</li>
 * </ul>
 * The track's files aren't changed.
 *
 * Usage: ShapeCheck track.xml (version 4). Exit codes: 0 all ok, 1 a check failed,
 * 2 it couldn't run.
 */
public class ShapeCheck
{
	private static int			failed;

	private static final double	ROUGHNESS	= 0.1;
	private static final double	WAVELENGTH	= 0.7;

	public static void main(String[] args) throws Exception
	{
		File file = new File(args[0]);
		for (GameType game : GameType.values())
		{
			System.out.println(game.getName() + ":");
			LoadedTrack track = load(file, game);
			if (track.getTrackData() == null || track.getTrackData().getSegments().isEmpty())
			{
				System.out.println("can't read " + file);
				System.exit(2);
			}
			// points every meter between a step's ends, where the ripple wouldn't be 0
			track.getTrackData().getTerrainGeneration().setTrackStep(1.0);
			if (game == GameType.CARS_SPORTS_RACING)
			{
				// strips on every side: a step's strip ends at its end, the next one's
				// starts at its start (TrackScene's sideStrips)
				for (Segment s : track.getTrackData().getSegments())
				{
					s.getLeft().setStrips(Arrays.asList(new SideStrip(1.0, 1.0, "road"), new SideStrip(Double.NaN, Double.NaN, "grass")));
					s.getRight().setStrips(Arrays.asList(new SideStrip(0.5, 1.5, "curb"), new SideStrip(Double.NaN, Double.NaN, "road")));
				}
			}
			roughness(track, 0, 1);
			GameTrack smooth = GameTrack.build(track);
			TrackScene smoothScene = TrackScene.build(track, false);
			roughness(track, ROUGHNESS, WAVELENGTH);
			GameTrack rough = GameTrack.build(track);
			TrackScene roughScene = TrackScene.build(track, false);

			// the height across every side and border, along every step
			int points = 0, rippled = 0, shaped = 0;
			double worstShape = 0;
			for (int i = 0; i < smooth.segs.size(); i++)
			{
				for (int side = 0; side < 2; side++)
				{
					GameTrack.Seg a = smooth.segs.get(i).side(side), b = rough.segs.get(i).side(side);
					for (; a != null && b != null; a = a.side(side), b = b.side(side))
					{
						float end = a.type == GameTrack.TR_STR ? a.length : a.arc;
						for (int p = 0; p <= 6; p++)
						{
							float toStart = end * p / 6;
							float width = GameTrack.width(a, toStart);
							for (int q = 0; q <= 8; q++)
							{
								float toRight = width * q / 8;
								float physics = smooth.heightL(a, toStart, toRight);
								points++;
								if (Math.abs(rough.heightL(b, toStart, toRight) - physics) > 0.001)
									rippled++;
								double off = Math.abs(rough.shapeL(b, toStart, toRight) - physics);
								if (off < 1e-4)
									shaped++;
								worstShape = Math.max(worstShape, off);
							}
						}
					}
				}
			}
			check(rippled > points / 4, "the physics' height ripples", String.format(Locale.US, "%d of %d points", rippled, points));
			check(shaped == points, "the shape is the height without the roughness, curbs included",
				String.format(Locale.US, "%d of %d points, worst %.5f m off", shaped, points, worstShape));

			// the scene with the roughness and without
			String differ = differ(smoothScene, roughScene);
			check(differ == null, "the scene is the same with the roughness and without", differ == null ? "" : differ);
			if (game == GameType.CARS_SPORTS_RACING)
			{
				int strips = 0;
				for (TrackScene.Strip s : roughScene.strips)
					if (s.name.startsWith("tkLSs") || s.name.startsWith("tkRSs"))
						strips++;
				check(strips > 0, "the sides' strips are drawn", strips + " pieces");
			}
			String apart = apart(roughScene);
			check(apart == null, "the sides meet: none apart in height", apart == null ? "" : apart);
		}
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** Gives every surface of the track, its own and the game's, this roughness. */
	private static void roughness(LoadedTrack track, double roughness, double wavelength)
	{
		List<Surface> all = new ArrayList<Surface>(track.getTrackData().getSurfaces());
		if (track.getDefaultSurfaces() != null)
			all.addAll(track.getDefaultSurfaces());
		for (Surface s : all)
		{
			s.setRoughness(roughness);
			s.setRoughnessWavelength(wavelength);
		}
	}

	/** @return the first difference between two scenes, or null when they're the same */
	private static String differ(TrackScene a, TrackScene b)
	{
		if (a.strips.size() != b.strips.size())
			return a.strips.size() + " pieces, " + b.strips.size() + " with the roughness";
		for (int i = 0; i < a.strips.size(); i++)
		{
			TrackScene.Strip s = a.strips.get(i), t = b.strips.get(i);
			if (!s.name.equals(t.name) || s.size() != t.size())
				return s.name + ": " + s.size() + " points, " + t.name + ": " + t.size() + " with the roughness";
			for (int k = 0; k < s.size(); k++)
				if (Math.abs(s.x(k) - t.x(k)) > 1e-4 || Math.abs(s.y(k) - t.y(k)) > 1e-4 || Math.abs(s.z(k) - t.z(k)) > 1e-4)
					return String.format(Locale.US, "%s point %d: %.4f, %.4f, %.4f, with the roughness %.4f, %.4f, %.4f", s.name, k, s.x(k), s.y(k), s.z(k), t.x(k),
						t.y(k), t.z(k));
		}
		return null;
	}

	/**
	 * @return where points of the scene's sides at the same place in plan (to the
	 *         millimetre) are more than half a millimetre apart in height; null
	 *         when none are
	 */
	private static String apart(TrackScene scene)
	{
		Map<String, float[]> at = new HashMap<String, float[]>();
		for (TrackScene.Strip s : scene.strips)
		{
			if (s.part != TrackScene.Part.SIDE)
				continue;
			for (int i = 0; i < s.size(); i++)
			{
				String key = Math.round(s.x(i) * 1000) + "," + Math.round(s.y(i) * 1000);
				float[] r = at.get(key);
				if (r == null)
					at.put(key, new float[] { s.z(i), s.z(i) });
				else
				{
					r[0] = Math.min(r[0], s.z(i));
					r[1] = Math.max(r[1], s.z(i));
				}
			}
		}
		int count = 0;
		String first = null;
		for (Map.Entry<String, float[]> e : at.entrySet())
		{
			double d = e.getValue()[1] - e.getValue()[0];
			if (d > 0.0005)
			{
				count++;
				if (first == null)
					first = String.format(Locale.US, "%.4f m at %s mm", d, e.getKey());
			}
		}
		return count == 0 ? null : count + " places, " + first;
	}

	private static LoadedTrack load(File file, GameType game) throws Exception
	{
		LoadedTrack settings = new LoadedTrack(game, "", "");
		settings.setVariableBorderWidthPreference(true);
		return TrackLoader.load(file, settings, (title, message, error) -> {
		});
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "  ok: " : "  FAILED: ") + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
		if (!ok)
			failed++;
	}
}
