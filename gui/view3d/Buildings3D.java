/*
 *   Buildings3D.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package gui.view3d;

import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.jogamp.opengl.glu.GLU;
import com.jogamp.opengl.glu.GLUtessellator;
import com.jogamp.opengl.glu.GLUtessellatorCallbackAdapter;

import gui.OsmFeaturesDialog;
import gui.EditorFrame;
import utils.Properties;
import utils.SourceFolder;
import utils.circuit.GameTrack;
import utils.circuit.Georeference;
import utils.circuit.TerrainGeneration;
import utils.geo.Barriers;
import utils.geo.ElevationMap;
import utils.geo.Imagery;

/**
 * The buildings OpenStreetMap has around the track, for the 3D view: boxes with
 * flat roofs, in their colors. They come from the barrier import's download (its
 * Buildings option, osm_barriers.json in the track's source folder), placed with
 * the track's georeference. Each stands on the lowest ground along its building's
 * outline, as OSM2World places them: from the terrain's elevation map, as
 * trackgen reads it, or else at the height of the road nearest to it. Its walls
 * go from its min_height up to where its roof starts (Barriers.Building.wallHeight),
 * and its roof is flat there, whatever roof:shape says (an open grandstand,
 * building=grandstand, is stepped seating facing the track instead: see
 * Grandstands3D). A building whose parts
 * stand in for it isn't drawn, its parts are. As in the 2D view, only those wholly
 * within the terrain's border are drawn: the area trackgen builds terrain on, where
 * they could stand in the game.
 *
 * They're only shown in the editor: trackgen doesn't build them, so the game
 * doesn't have them.
 */
final class Buildings3D
{
	/** the buildings' strips, and what they were made from */
	static final class Result
	{
		final List<TrackScene.Strip>	strips;
		/** how many buildings and parts are drawn */
		final int						count;
		/** where their ground is from, for the 3D view's note, or why there are none */
		final String					note;

		Result(List<TrackScene.Strip> strips, int count, String note)
		{
			this.strips = java.util.Collections.unmodifiableList(strips);
			this.count = count;
			this.note = note;
		}
	}

	// the last ones made, kept while nothing they're made from changes, so the
	// renderer sees the same strips and doesn't build their arrays again
	private static String	cachedKey;
	private static Result	cached;

	private Buildings3D()
	{
	}

	/** @return the open track's buildings, or none and why */
	static synchronized Result build(EditorFrame editorFrame, GameTrack track)
	{
		String path = Properties.getInstance().getPath();
		File file = SourceFolder.file(path, OsmFeaturesDialog.SAVED);
		Georeference geo = editorFrame.getTrackData() == null ? null : editorFrame.getTrackData().getGeoreference();
		if (geo == null)
			return none("no georeference, so no buildings");
		if (file == null || !file.isFile())
			return none("no buildings downloaded (File > Import > Features from OpenStreetMap, with Buildings)");

		TerrainGeneration terrain = editorFrame.getTerrainGeneration();
		String mapName = terrain.getElevationMap();
		File map = mapName == null || mapName.trim().isEmpty() ? null : new File(mapName).isAbsolute() ? new File(mapName) : new File(path, mapName);
		if (map != null && !map.isFile())
			map = null;
		double margin = terrain.getBorderMargin();
		if (Double.isNaN(margin))
			margin = TerrainGeneration.DEFAULT_BORDER_MARGIN;
		float[] bounds = track.gameBounds();
		java.awt.geom.Rectangle2D.Double border = editorFrame.getCircuitView() == null ? null : editorFrame.getCircuitView().terrainBorder();
		String key = String.valueOf(border) + "|" + file.getAbsolutePath() + "|" + file.lastModified() + "|" + geo.getLatitude() + "," + geo.getLongitude() + "," + geo.getHeading()
			+ "|" + (map == null ? "" : map.getAbsolutePath() + "|" + map.lastModified()) + "|" + terrain.getMinimumAltitude() + ","
			+ terrain.getMaximumAltitude() + "," + margin + "|" + java.util.Arrays.toString(bounds) + "|" + track.segs.size();
		if (key.equals(cachedKey))
			return cached;

		Result result = build(file, new Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading()), map, margin,
			terrain.getMinimumAltitude(), terrain.getMaximumAltitude(), track, border);
		cachedKey = key;
		cached = result;
		return result;
	}

	/**
	 * @param from set to where the ground is from (for a note)
	 * @return the ground under the open track's scenery: the elevation map's, else the nearest road's
	 */
	static Ground ground(EditorFrame editorFrame, GameTrack track, String[] from)
	{
		String path = Properties.getInstance().getPath();
		TerrainGeneration terrain = editorFrame.getTerrainGeneration();
		String mapName = terrain.getElevationMap();
		File map = mapName == null || mapName.trim().isEmpty() ? null : new File(mapName).isAbsolute() ? new File(mapName) : new File(path, mapName);
		double margin = terrain.getBorderMargin();
		if (Double.isNaN(margin))
			margin = TerrainGeneration.DEFAULT_BORDER_MARGIN;
		Ground ground = map != null && map.isFile() ? Ground.fromMap(map, track, margin, terrain.getMinimumAltitude(), terrain.getMaximumAltitude()) : null;
		from[0] = ground != null ? "ground from " + map.getName() : "no elevation map: on the nearest road's height";
		return ground != null ? ground : Ground.fromRoad(track);
	}

	/** @return what the ground under the scenery depends on, for a cache's key */
	static String groundKey(EditorFrame editorFrame, GameTrack track)
	{
		String path = Properties.getInstance().getPath();
		TerrainGeneration terrain = editorFrame.getTerrainGeneration();
		String mapName = terrain.getElevationMap();
		File map = mapName == null || mapName.trim().isEmpty() ? null : new File(mapName).isAbsolute() ? new File(mapName) : new File(path, mapName);
		return (map == null ? "" : map.getAbsolutePath() + "|" + map.lastModified()) + "|" + terrain.getMinimumAltitude() + ","
			+ terrain.getMaximumAltitude() + "," + terrain.getBorderMargin() + "|" + java.util.Arrays.toString(track.gameBounds()) + "|" + track.segs.size();
	}

	/**
	 * @param file the barrier import's download (osm_barriers.json)
	 * @param frame where the editor's frame is on the earth (the georeference)
	 * @param map the elevation map, or null for none
	 * @param margin, minimum, maximum Terrain Generation's border margin and altitudes (NaN for none)
	 * @param border the terrain's border (track m): only buildings wholly within it are made; null for all
	 * @return the buildings in a download, standing on the elevation map's ground or the road's
	 */
	static Result build(File file, Imagery.Frame frame, File map, double margin, double minimum, double maximum, GameTrack track,
		java.awt.geom.Rectangle2D border)
	{
		try
		{
			String json = new String(Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
			List<Barriers.Building> buildings = Barriers.parseBuildings(json);
			Ground ground = map != null ? Ground.fromMap(map, track, margin, minimum, maximum) : null;
			String groundFrom = ground != null ? "ground from " + map.getName() : "no elevation map: on the nearest road's height";
			if (ground == null)
				ground = Ground.fromRoad(track);
			if (border != null)
				buildings.removeIf(b -> !within(b, frame, border));
			Result made = make(buildings, frame, ground, groundFrom + (border != null ? ", within the terrain border" : ""), track);
			// and the towers, poles, power lines, advertising and gantries, which come with them (within the border too)
			utils.geo.Poles.Found poles = utils.geo.Poles.read(json, frame);
			poles = poles.within(border);
			return Poles3D.add(made, poles, ground);
		}
		catch (Exception e)
		{
			return none("the buildings couldn't be read: " + e.getMessage());
		}
	}

	private static Result none(String why)
	{
		return new Result(new ArrayList<TrackScene.Strip>(), 0, why);
	}

	/** @return the buildings' strips: each building's walls, roof and (raised off the ground) underside */
	private static Result make(List<Barriers.Building> buildings, Imagery.Frame frame, Ground ground, String groundFrom, GameTrack track)
	{
		// the track's middle, for the grandstands to face
		List<double[]> middles = new ArrayList<double[]>();
		for (GameTrack.Seg m : track.segs)
		{
			float[] l = m.vertex[GameTrack.TR_SL], r = m.vertex[GameTrack.TR_SR];
			middles.add(new double[] { (l[0] + r[0]) / 2, (l[1] + r[1]) / 2 });
		}
		// the grandstands' steps, seats and railings, in a strip each for them all
		Grandstands3D.Mesh standConcrete = new Grandstands3D.Mesh(strip("grandstand-concrete", Grandstands3D.CONCRETE));
		Grandstands3D.Mesh standSteel = new Grandstands3D.Mesh(strip("grandstand-railing", Grandstands3D.STEEL));
		Map<String, Grandstands3D.Mesh> standSeats = new java.util.LinkedHashMap<String, Grandstands3D.Mesh>();
		int stands = 0;
		List<TrackScene.Strip> strips = new ArrayList<TrackScene.Strip>();
		// all the buildings' windows and doors, in a strip each (there are many)
		Openings openings = new Openings();
		Map<Barriers.Building, Double> groundOf = new HashMap<Barriers.Building, Double>();
		Map<Barriers.Building, List<double[][]>> ringsOf = new HashMap<Barriers.Building, List<double[][]>>();
		int count = 0;
		for (Barriers.Building b : buildings)
		{
			if (b.replacedByParts)
				continue;
			List<double[][]> rings = rings(b, frame, ringsOf);
			if (rings.isEmpty())
				continue;
			// a part stands on its building's ground, so the parts of one building line up
			Barriers.Building base = b.building != null ? b.building : b;
			Double z = groundOf.get(base);
			if (z == null)
			{
				double low = Double.POSITIVE_INFINITY;
				for (double[][] ring : rings(base, frame, ringsOf))
					for (double[] p : ring)
						low = Math.min(low, ground.at(p[0], p[1]));
				if (Double.isInfinite(low))
					for (double[][] ring : rings)
						for (double[] p : ring)
							low = Math.min(low, ground.at(p[0], p[1]));
				z = low;
				groundOf.put(base, z);
			}
			double bottom = z + b.minHeight, top = z + b.wallHeight;
			if (top - bottom < MIN_THICKNESS)
				top = bottom + MIN_THICKNESS;
			// a grandstand: stepped seating, facing the track, on the rectangle around its outline
			if (Grandstands3D.is(b) && b.minHeight == 0 && rings.size() == 1)
			{
				Grandstands3D.Place place = Grandstands3D.place(rings.get(0), middles);
				if (place != null)
				{
					float[] seat = color(b.colour, null, null);
					String key = seat == null ? "" : java.util.Arrays.toString(seat);
					Grandstands3D.Mesh seats = standSeats.get(key);
					if (seats == null)
						standSeats.put(key, seats = new Grandstands3D.Mesh(strip("grandstand-seats" + (key.isEmpty() ? "" : "-" + standSeats.size()),
							seat != null ? seat : Grandstands3D.SEATS)));
					Grandstands3D.add(place, bottom, top - bottom, standConcrete, seats, standSteel);
					stands++;
					count++;
					continue;
				}
			}
			float[] wall = color(b.colour, b.material, WALL);
			float[] roof = color(b.roofColour, b.roofMaterial, "flat".equals(b.roofShape) || b.roofShape == null ? FLAT_ROOF : ROOF);

			String name = "building-" + b.type + "-" + b.id;
			TrackScene.Strip walls = strip(name + "-walls", wall);
			TrackScene.Strip roofStrip = strip(name + "-roof", roof);
			Triangles triangles = triangulate(rings);
			Pitched pitched = Pitched.of(b, rings, b.height - b.wallHeight, downhill(b, frame));
			if (pitched == null)
			{
				for (double[][] ring : rings)
					addWalls(walls, ring, bottom, top, null);
				addFlat(roofStrip, rings, triangles, top, true);
			}
			else
			{
				// the walls up to the roof's edge (higher under a skillion's high side), the gables' triangles, the roof's faces
				addWalls(walls, rings.get(0), bottom, top, pitched.eaves);
				for (double[][] gable : pitched.gables)
					addFace(walls, gable, top, false, pitched.center);
				for (double[][] face : pitched.faces)
					addFace(roofStrip, face, top, true, pitched.center);
			}
			strips.add(walls);
			openings.add(b, rings, bottom, top);
			strips.add(roofStrip);
			if (b.minHeight > 0)
			{
				TrackScene.Strip under = strip(name + "-under", wall);
				addFlat(under, rings, triangles, bottom, false);
				strips.add(under);
			}
			count++;
		}
		strips.addAll(openings.strips());
		if (stands > 0)
		{
			for (Grandstands3D.Mesh m : standSeats.values())
			{
				m.finish();
				strips.add(m.strip);
			}
			standConcrete.finish();
			standSteel.finish();
			strips.add(standConcrete.strip);
			strips.add(standSteel.strip);
		}
		return new Result(strips, count, String.format(Locale.US, "%,d building%s (%s)", count, count == 1 ? "" : "s", groundFrom));
	}

	/** @return whether all of a building's outlines' points are within the terrain's border, as the 2D view has it */
	private static boolean within(Barriers.Building b, Imagery.Frame frame, java.awt.geom.Rectangle2D border)
	{
		for (double[][] line : b.outlines)
			for (double[] point : line)
			{
				double[] xy = frame.xy(point[0], point[1]);
				if (!border.contains(xy[0], xy[1]))
					return false;
			}
		return true;
	}

	/**
	 * Windows and doors on the buildings' walls, as OpenStreetMap doesn't say where
	 * they are: a row of windows on each level (its height from the wall's and its
	 * levels), about one every WINDOW_EVERY along each wall, and a door in the middle
	 * of the longest wall on the ground; a garage's doors instead, a wide one every
	 * GARAGE_EVERY along its longest wall. Kinds that have none (a grandstand, a roof
	 * on posts, a greenhouse, a silo...) get none. Each is a flat rectangle just
	 * out from its wall, facing the same way.
	 */
	private static final class Openings
	{
		final TrackScene.Strip	windows	= strip("building-windows", WINDOW), doors = strip("building-doors", DOOR);
		final List<Integer>		windowTriangles	= new ArrayList<Integer>(), doorTriangles = new ArrayList<Integer>();

		/** the walls of a building or part, from bottom to top, m */
		Openings()
		{
			windows.decal = true;
			doors.decal = true;
		}

		void add(Barriers.Building b, List<double[][]> rings, double bottom, double top)
		{
			String kind = b.kind == null ? "yes" : b.kind.toLowerCase(Locale.ROOT);
			if (NO_OPENINGS.contains(kind) || top - bottom < MIN_STOREY)
				return;
			boolean garage = "garage".equals(kind) || "garages".equals(kind);
			// its levels: building:levels when it says (less the ones under a part's bottom), else as many as fit
			int levels = !Double.isNaN(b.levels) && b.levels >= 1 && b.minHeight == 0 ? (int) Math.round(b.levels)
				: Math.max(1, (int) Math.floor((top - bottom) / Barriers.LEVEL + 0.25));
			double storey = (top - bottom) / levels;
			if (storey < MIN_STOREY)
			{
				levels = Math.max(1, (int) ((top - bottom) / MIN_STOREY));
				storey = (top - bottom) / levels;
			}
			// the longest wall on the ground, for the door
			double[][] doorRing = null;
			int doorEdge = -1;
			double longest = 0;
			if (b.minHeight == 0)
				for (double[][] ring : rings)
					for (int k = 0; k < ring.length; k++)
					{
						double[] p = ring[k], q = ring[(k + 1) % ring.length];
						double l = Math.hypot(q[0] - p[0], q[1] - p[1]);
						if (l > longest)
						{
							longest = l;
							doorRing = ring;
							doorEdge = k;
						}
					}
			for (double[][] ring : rings)
				for (int k = 0; k < ring.length; k++)
				{
					double[] p = ring[k], q = ring[(k + 1) % ring.length];
					double length = Math.hypot(q[0] - p[0], q[1] - p[1]);
					boolean doorWall = ring == doorRing && k == doorEdge;
					if (garage)
					{
						// a garage's doors, along its longest wall; no windows
						if (doorWall)
						{
							int n = Math.max(1, (int) Math.floor(length / GARAGE_EVERY));
							double w = Math.min(GARAGE_DOOR_WIDTH, length / n - 0.4), h = Math.min(GARAGE_DOOR_HEIGHT, storey - 0.3);
							for (int i = 0; i < n; i++)
								rectangle(doors, doorTriangles, p, q, length, (i + 0.5) * length / n, w, bottom, bottom + h);
						}
						continue;
					}
					int n = (int) Math.floor((length - 0.6) / WINDOW_EVERY);
					if (n < 1 && length >= 2 * WINDOW_WIDTH)
						n = 1;
					// the door's place on the ground: the middle of its wall, the window there left out
					double door = doorWall && length >= DOOR_WIDTH + 0.6 ? length / 2 : Double.NaN;
					if (!Double.isNaN(door))
						rectangle(doors, doorTriangles, p, q, length, door, DOOR_WIDTH, bottom, bottom + Math.min(DOOR_HEIGHT, storey - 0.3));
					double w = Math.min(WINDOW_WIDTH, length / Math.max(1, n) - 0.5), h = Math.min(WINDOW_HEIGHT, storey * 0.55);
					if (n < 1 || w < 0.4)
						continue;
					for (int level = 0; level < levels; level++)
					{
						double floor = bottom + level * storey, sill = floor + Math.min(SILL, storey - h - 0.2);
						for (int i = 0; i < n; i++)
						{
							double at = (i + 0.5) * length / n;
							if (level == 0 && !Double.isNaN(door) && Math.abs(at - door) < (DOOR_WIDTH + w) / 2 + 0.3)
								continue;
							rectangle(windows, windowTriangles, p, q, length, at, w, sill, sill + h);
						}
					}
				}
		}

		/**
		 * a rectangle on the wall from p to q (facing the way the wall does: to its
		 * right, out of the building), at along its middle, w wide, from bottom to top
		 */
		private static void rectangle(TrackScene.Strip strip, List<Integer> triangles, double[] p, double[] q, double length, double along, double w,
			double bottom, double top)
		{
			double ux = (q[0] - p[0]) / length, uy = (q[1] - p[1]) / length;
			// just out from the wall (to its right), so it isn't hidden in it
			double ox = uy * OUT, oy = -ux * OUT;
			double ax = p[0] + ux * (along - w / 2) + ox, ay = p[1] + uy * (along - w / 2) + oy;
			double bx = p[0] + ux * (along + w / 2) + ox, by = p[1] + uy * (along + w / 2) + oy;
			int at = strip.size();
			strip.add(0, 0, (float) ax, (float) ay, (float) bottom);
			strip.add(1, 0, (float) bx, (float) by, (float) bottom);
			strip.add(1, 1, (float) bx, (float) by, (float) top);
			strip.add(0, 1, (float) ax, (float) ay, (float) top);
			triangles.add(at);
			triangles.add(at + 1);
			triangles.add(at + 2);
			triangles.add(at);
			triangles.add(at + 2);
			triangles.add(at + 3);
		}

		List<TrackScene.Strip> strips()
		{
			List<TrackScene.Strip> strips = new ArrayList<TrackScene.Strip>();
			windows.setTriangles(toArray(windowTriangles));
			doors.setTriangles(toArray(doorTriangles));
			if (windows.size() > 0)
				strips.add(windows);
			if (doors.size() > 0)
				strips.add(doors);
			return strips;
		}
	}

	/** the kinds of building (building=*) that get no windows or doors */
	private static final java.util.Set<String>	NO_OPENINGS			= new java.util.HashSet<String>(java.util.Arrays.asList("roof", "carport",
		"grandstand", "stadium", "chimney", "greenhouse", "ruins", "bunker", "storage_tank", "silo", "tank", "transformer_tower", "water_tower", "tower",
		"bridge", "construction", "shed", "hut", "cabin", "cowshed", "barn", "stable", "sty", "toilets", "kiosk", "tent", "container", "digester",
		"service", "bleachers"));
	/** how far apart windows are along a wall, their size and how high off the floor, m */
	private static final double					WINDOW_EVERY		= 3, WINDOW_WIDTH = 1.2, WINDOW_HEIGHT = 1.4, SILL = 0.9;
	/** a door's size, m */
	private static final double					DOOR_WIDTH			= 1.1, DOOR_HEIGHT = 2.1;
	/** how far apart a garage's doors are, and their size, m */
	private static final double					GARAGE_EVERY		= 3.2, GARAGE_DOOR_WIDTH = 2.6, GARAGE_DOOR_HEIGHT = 2.2;
	/** the lowest a level can be to get windows, m */
	private static final double					MIN_STOREY			= 2.2;
	/** how far out from its wall a window or door is, m */
	private static final double					OUT					= 0.04;
	/** a window's colour (dark glass) and a door's */
	private static final float[]				WINDOW				= { 0.24f, 0.3f, 0.36f }, DOOR = { 0.36f, 0.27f, 0.2f };

	/** how thin a building or part may be, m: a thinner one (a roof on posts) is drawn this thick */
	private static final double	MIN_THICKNESS	= 0.1;

	/**
	 * @return a building's closed outlines in the editor's x, y (m), outer ones turned
	 *         counterclockwise and inner ones clockwise, without the repeated last point
	 *         or points on top of each other; open ones left out
	 */
	private static List<double[][]> rings(Barriers.Building b, Imagery.Frame frame, Map<Barriers.Building, List<double[][]>> ringsOf)
	{
		List<double[][]> known = ringsOf.get(b);
		if (known != null)
			return known;
		List<double[][]> rings = new ArrayList<double[][]>();
		boolean anyOuter = false;
		for (int i = 0; i < b.outlines.size(); i++)
		{
			double[][] line = b.outlines.get(i);
			if (line.length < 4 || line[0][0] != line[line.length - 1][0] || line[0][1] != line[line.length - 1][1])
				continue;
			List<double[]> points = new ArrayList<double[]>();
			for (int k = 0; k < line.length - 1; k++)
			{
				double[] p = frame.xy(line[k][0], line[k][1]);
				if (points.isEmpty() || Math.hypot(p[0] - points.get(points.size() - 1)[0], p[1] - points.get(points.size() - 1)[1]) > 0.01)
					points.add(p);
			}
			if (points.size() > 1 && Math.hypot(points.get(0)[0] - points.get(points.size() - 1)[0], points.get(0)[1] - points.get(points.size() - 1)[1]) <= 0.01)
				points.remove(points.size() - 1);
			if (points.size() < 3)
				continue;
			double area = 0;
			for (int k = 0; k < points.size(); k++)
			{
				double[] p = points.get(k), q = points.get((k + 1) % points.size());
				area += p[0] * q[1] - q[0] * p[1];
			}
			if (Math.abs(area) < 1e-6)
				continue;
			// outer counterclockwise (walls face out), inner clockwise (walls face the courtyard)
			if ((area > 0) == b.inner[i])
				java.util.Collections.reverse(points);
			rings.add(points.toArray(new double[0][]));
			anyOuter |= !b.inner[i];
		}
		if (!anyOuter)
			rings.clear();
		ringsOf.put(b, rings);
		return rings;
	}

	private static TrackScene.Strip strip(String name, float[] color)
	{
		TrackScene.Strip strip = new TrackScene.Strip();
		strip.name = name;
		strip.part = TrackScene.Part.BUILDING;
		strip.texture = "";
		strip.color = color;
		return strip;
	}

	/**
	 * Adds a ring's walls to a strip: a quad along each side, facing out of the
	 * building, from bottom to top, and higher at each point by eaves (m) when given.
	 */
	private static void addWalls(TrackScene.Strip strip, double[][] ring, double bottom, double top, double[] eaves)
	{
		List<Integer> triangles = new ArrayList<Integer>();
		int[] old = strip.triangles();
		for (int t : strip.size() == 0 ? new int[0] : old)
			triangles.add(t);
		for (int k = 0; k < ring.length; k++)
		{
			double[] p = ring[k], q = ring[(k + 1) % ring.length];
			int at = strip.size();
			strip.add(0, 0, (float) p[0], (float) p[1], (float) bottom);
			strip.add(1, 0, (float) q[0], (float) q[1], (float) bottom);
			int next = (k + 1) % ring.length;
			strip.add(1, 1, (float) q[0], (float) q[1], (float) (top + (eaves == null ? 0 : eaves[next])));
			strip.add(0, 1, (float) p[0], (float) p[1], (float) (top + (eaves == null ? 0 : eaves[k])));
			triangles.add(at);
			triangles.add(at + 1);
			triangles.add(at + 2);
			triangles.add(at);
			triangles.add(at + 2);
			triangles.add(at + 3);
		}
		strip.setTriangles(toArray(triangles));
	}

	/**
	 * Adds a flat face (x, y and height above top, m: a roof's slope or a gable's
	 * triangle) to a strip as a fan of triangles, each turned to face up (a roof) or
	 * out from the building's middle (a gable).
	 */
	private static void addFace(TrackScene.Strip strip, double[][] face, double top, boolean roof, double[] center)
	{
		List<Integer> triangles = new ArrayList<Integer>();
		if (strip.size() > 0)
			for (int t : strip.triangles())
				triangles.add(t);
		int at = strip.size();
		double cx = 0, cy = 0;
		for (double[] p : face)
		{
			strip.add(0, 0, (float) p[0], (float) p[1], (float) (top + p[2]));
			cx += p[0] / face.length;
			cy += p[1] / face.length;
		}
		for (int k = 1; k + 1 < face.length; k++)
		{
			double[] a = face[0], b = face[k], c = face[k + 1];
			double ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2], vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
			double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
			boolean facing = roof ? nz > 0 : nx * (cx - center[0]) + ny * (cy - center[1]) > 0;
			triangles.add(at);
			triangles.add(at + (facing ? k : k + 1));
			triangles.add(at + (facing ? k + 1 : k));
		}
		strip.setTriangles(toArray(triangles));
	}

	/**
	 * @return the way a building's roof faces (roof:direction: the way it slopes down),
	 *         as a unit vector in the editor's x, y; null when it doesn't say
	 */
	private static double[] downhill(Barriers.Building b, Imagery.Frame frame)
	{
		if (Double.isNaN(b.roofDirection) || b.outlines.isEmpty() || b.outlines.get(0).length == 0)
			return null;
		double[] at = b.outlines.get(0)[0];
		double a = Math.toRadians(b.roofDirection), step = 1e-5;
		double[] p = frame.xy(at[0], at[1]);
		double[] q = frame.xy(at[0] + Math.cos(a) * step, at[1] + Math.sin(a) * step / Math.cos(Math.toRadians(at[0])));
		double dx = q[0] - p[0], dy = q[1] - p[1], length = Math.hypot(dx, dy);
		return length > 0 ? new double[] { dx / length, dy / length } : null;
	}

	/**
	 * A simple pitched roof on a four-sided building (without courtyards), as Simple 3D
	 * Buildings has them: gabled, hipped, skillion or pyramidal. Its faces and gables
	 * are x, y and the height above the walls' tops (m).
	 */
	static final class Pitched
	{
		/** the roof's faces, and the gables' triangles (the walls up to a gabled roof's ridge) */
		final List<double[][]>	faces	= new ArrayList<double[][]>(), gables = new ArrayList<double[][]>();
		/** how far above the walls' tops the roof's edge is at each of the outline's corners (a skillion's high side), m */
		final double[]			eaves;
		/** the outline's middle, x, y */
		final double[]			center;

		private Pitched(double[] center)
		{
			this.eaves = new double[4];
			this.center = center;
		}

		/**
		 * @param rise how high the roof is, from its edge to its ridge or apex, m
		 * @param downhill the way the roof faces (roof:direction), or null
		 * @return its roof, or null for a flat one: not gabled, hipped, skillion or
		 *         pyramidal, no rise, or not four corners and convex
		 */
		static Pitched of(Barriers.Building b, List<double[][]> rings, double rise, double[] downhill)
		{
			String shape = b.roofShape;
			if (shape == null || rise < 0.05 || rings.size() != 1)
				return null;
			if (!shape.equals("gabled") && !shape.equals("hipped") && !shape.equals("skillion") && !shape.equals("pyramidal"))
				return null;
			double[][] c = corners(rings.get(0));
			if (c == null)
				return null;
			Pitched roof = new Pitched(new double[] { (c[0][0] + c[1][0] + c[2][0] + c[3][0]) / 4, (c[0][1] + c[1][1] + c[2][1] + c[3][1]) / 4 });
			if (c != rings.get(0))
				rings.set(0, c);

			if (shape.equals("pyramidal"))
			{
				double[] apex = { roof.center[0], roof.center[1], rise };
				for (int k = 0; k < 4; k++)
					roof.faces.add(new double[][] { at(c[k], 0), at(c[(k + 1) % 4], 0), apex });
				return roof;
			}

			// its ends: the sides the ridge runs between (0-1 and 2-3, or 1-2 and 3-0): its
			// shorter pair for a ridge along the building (roof:orientation=along, the
			// default) or the longer one across it; or with roof:direction, the pair its ridge
			// is most square to the way the roof faces
			double side0 = length(c[0], c[1]) + length(c[2], c[3]), side1 = length(c[1], c[2]) + length(c[3], c[0]);
			boolean ends01;
			if (downhill != null)
			{
				// the ridge from the middle of one end to the other's
				double[] r01 = { (c[2][0] + c[3][0] - c[0][0] - c[1][0]) / 2, (c[2][1] + c[3][1] - c[0][1] - c[1][1]) / 2 };
				double[] r12 = { (c[3][0] + c[0][0] - c[1][0] - c[2][0]) / 2, (c[3][1] + c[0][1] - c[1][1] - c[2][1]) / 2 };
				ends01 = Math.abs(dot(r01, downhill)) / Math.max(1e-9, Math.hypot(r01[0], r01[1])) <= Math.abs(dot(r12, downhill))
					/ Math.max(1e-9, Math.hypot(r12[0], r12[1]));
			}
			else
				ends01 = "across".equals(b.roofOrientation) ? side0 > side1 : side0 <= side1;
			// renumbered so its ends are a-b and cc-d, its long sides b-cc and d-a
			double[] a = ends01 ? c[0] : c[1], bb = ends01 ? c[1] : c[2], cc = ends01 ? c[2] : c[3], d = ends01 ? c[3] : c[0];
			int ia = ends01 ? 0 : 1;

			if (shape.equals("skillion"))
			{
				// one slope, from a high long side down to the other: down the way it faces, or else down to b-cc
				double[] mid1 = { (bb[0] + cc[0]) / 2 - roof.center[0], (bb[1] + cc[1]) / 2 - roof.center[1] };
				boolean lowSide1 = downhill == null || dot(mid1, downhill) >= 0;
				double ha = lowSide1 ? rise : 0, hb = lowSide1 ? 0 : rise;
				// a, d on one long side, b, cc on the other
				roof.eaves[ia] = ha;
				roof.eaves[(ia + 3) % 4] = ha;
				roof.eaves[(ia + 1) % 4] = hb;
				roof.eaves[(ia + 2) % 4] = hb;
				roof.faces.add(new double[][] { at(a, ha), at(bb, hb), at(cc, hb), at(d, ha) });
				return roof;
			}

			// the ridge, over the middles of the ends: a gabled roof's runs to them, a
			// hipped roof's stops short by half its end's width each way (its hips at the
			// slopes' angle), a point when the ends meet (a pyramid)
			double[] m1 = { (a[0] + bb[0]) / 2, (a[1] + bb[1]) / 2 }, m2 = { (cc[0] + d[0]) / 2, (cc[1] + d[1]) / 2 };
			double ridge = length(m1, m2);
			double[] r1 = m1, r2 = m2;
			if (shape.equals("hipped"))
			{
				double in = Math.min((length(a, bb) + length(cc, d)) / 4, ridge / 2);
				double ux = (m2[0] - m1[0]) / Math.max(ridge, 1e-9), uy = (m2[1] - m1[1]) / Math.max(ridge, 1e-9);
				r1 = new double[] { m1[0] + ux * in, m1[1] + uy * in };
				r2 = new double[] { m2[0] - ux * in, m2[1] - uy * in };
			}
			double[] t1 = at(r1, rise), t2 = at(r2, rise);
			roof.faces.add(new double[][] { at(bb, 0), at(cc, 0), t2, t1 });
			roof.faces.add(new double[][] { at(d, 0), at(a, 0), t1, t2 });
			if (shape.equals("hipped"))
			{
				roof.faces.add(new double[][] { at(a, 0), at(bb, 0), t1 });
				roof.faces.add(new double[][] { at(cc, 0), at(d, 0), t2 });
			}
			else
			{
				roof.gables.add(new double[][] { at(a, 0), at(bb, 0), t1 });
				roof.gables.add(new double[][] { at(cc, 0), at(d, 0), t2 });
			}
			return roof;
		}

		/**
		 * @return a ring's four corners, counterclockwise, leaving out points along
		 *         straight sides (turning less than CORNER); null unless there are four
		 *         and they make a convex shape
		 */
		private static double[][] corners(double[][] ring)
		{
			List<double[]> corners = new ArrayList<double[]>();
			int n = ring.length;
			for (int k = 0; k < n; k++)
			{
				double[] p = ring[(k + n - 1) % n], q = ring[k], r = ring[(k + 1) % n];
				double a1 = Math.atan2(q[1] - p[1], q[0] - p[0]), a2 = Math.atan2(r[1] - q[1], r[0] - q[0]);
				double turn = Math.abs(Math.IEEEremainder(a2 - a1, 2 * Math.PI));
				if (turn > CORNER)
					corners.add(q);
			}
			if (corners.size() != 4)
				return null;
			for (int k = 0; k < 4; k++)
			{
				double[] p = corners.get(k), q = corners.get((k + 1) % 4), r = corners.get((k + 2) % 4);
				if ((q[0] - p[0]) * (r[1] - q[1]) - (q[1] - p[1]) * (r[0] - q[0]) <= 0)
					return null;
			}
			return corners.toArray(new double[0][]);
		}

		/** how much a ring must turn at a point for it to be a corner, radians (about 10 degrees) */
		private static final double	CORNER	= Math.toRadians(10);

		private static double[] at(double[] p, double z)
		{
			return new double[] { p[0], p[1], z };
		}

		private static double length(double[] p, double[] q)
		{
			return Math.hypot(q[0] - p[0], q[1] - p[1]);
		}

		private static double dot(double[] u, double[] v)
		{
			return u[0] * v[0] + u[1] * v[1];
		}
	}

	/** Adds the rings' area, as triangles, to a strip at a height: facing up (a roof) or down (an underside). */
	private static void addFlat(TrackScene.Strip strip, List<double[][]> rings, Triangles triangles, double z, boolean up)
	{
		// the rings' points in turn, then those the triangulation added where outlines cross
		List<double[]> points = new ArrayList<double[]>();
		for (double[][] ring : rings)
			for (double[] p : ring)
				points.add(p);
		points.addAll(triangles.added);
		List<Integer> list = new ArrayList<Integer>();
		int at = strip.size();
		for (double[] p : points)
			strip.add(0, 0, (float) p[0], (float) p[1], (float) z);
		for (int[] t : triangles.list)
		{
			double[] a = points.get(t[0]), b = points.get(t[1]), c = points.get(t[2]);
			boolean counterclockwise = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]) > 0;
			list.add(at + t[0]);
			if (counterclockwise == up)
			{
				list.add(at + t[1]);
				list.add(at + t[2]);
			}
			else
			{
				list.add(at + t[2]);
				list.add(at + t[1]);
			}
		}
		strip.setTriangles(toArray(list));
	}

	/** a triangulation: its triangles' points (the rings' points in turn, then the added ones) and the points it added */
	private static final class Triangles
	{
		final List<int[]>		list	= new ArrayList<int[]>();
		/** where outlines cross (an outline drawn crossing itself), x, y */
		final List<double[]>	added	= new ArrayList<double[]>();
	}

	/**
	 * @return the rings' area as triangles of their points' indices (all the rings'
	 *         points in turn), by GLU's tessellator: inner rings are holes
	 */
	private static Triangles triangulate(List<double[][]> rings)
	{
		final Triangles result = new Triangles();
		final List<int[]> triangles = result.list;
		final List<double[]> extraPoints = result.added;
		final List<Integer> current = new ArrayList<Integer>();
		int total = 0;
		for (double[][] ring : rings)
			total += ring.length;
		final int points = total;
		GLUtessellator tess = GLU.gluNewTess();
		GLUtessellatorCallbackAdapter callback = new GLUtessellatorCallbackAdapter()
		{
			@Override
			public void vertex(Object data)
			{
				current.add((Integer) data);
				if (current.size() == 3)
				{
					triangles.add(new int[] { current.get(0), current.get(1), current.get(2) });
					current.clear();
				}
			}

			@Override
			public void begin(int type)
			{
				current.clear();
			}

			@Override
			public void edgeFlag(boolean boundaryEdge)
			{
				// asked for so the tessellator gives separate triangles only
			}

			@Override
			public void combine(double[] coords, Object[] data, float[] weight, Object[] outData)
			{
				extraPoints.add(new double[] { coords[0], coords[1] });
				outData[0] = points + extraPoints.size() - 1;
			}
		};
		GLU.gluTessCallback(tess, GLU.GLU_TESS_VERTEX, callback);
		GLU.gluTessCallback(tess, GLU.GLU_TESS_BEGIN, callback);
		GLU.gluTessCallback(tess, GLU.GLU_TESS_END, callback);
		GLU.gluTessCallback(tess, GLU.GLU_TESS_ERROR, callback);
		GLU.gluTessCallback(tess, GLU.GLU_TESS_EDGE_FLAG, callback);
		GLU.gluTessCallback(tess, GLU.GLU_TESS_COMBINE, callback);
		GLU.gluTessProperty(tess, GLU.GLU_TESS_WINDING_RULE, GLU.GLU_TESS_WINDING_ODD);
		GLU.gluTessNormal(tess, 0, 0, 1);
		GLU.gluTessBeginPolygon(tess, null);
		int index = 0;
		for (double[][] ring : rings)
		{
			GLU.gluTessBeginContour(tess);
			for (double[] p : ring)
			{
				GLU.gluTessVertex(tess, new double[] { p[0], p[1], 0 }, 0, index);
				index++;
			}
			GLU.gluTessEndContour(tess);
		}
		GLU.gluTessEndPolygon(tess);
		GLU.gluDeleteTess(tess);
		return result;
	}

	private static int[] toArray(List<Integer> list)
	{
		int[] a = new int[list.size()];
		for (int i = 0; i < a.length; i++)
			a[i] = list.get(i);
		return a;
	}

	/** The ground's height under a point: from the elevation map, or from the nearest road. */
	abstract static class Ground
	{
		/** @return the ground's height at editor x, y (m), in the 3D view's (the track's) heights */
		abstract double at(double x, double y);

		/**
		 * @return the elevation map's ground as trackgen reads it (see elevation.cpp's
		 *         GetElevation): the pixel a point falls in, over the track's bounds and
		 *         the border margin, the nearest edge pixel outside them; null when it can't be read
		 */
		static Ground fromMap(File file, GameTrack track, double margin, double minimum, double maximum)
		{
			BufferedImage image;
			try
			{
				image = javax.imageio.ImageIO.read(file);
			}
			catch (Exception e)
			{
				return null;
			}
			if (image == null || image.getWidth() < 2 || image.getHeight() < 2)
				return null;
			float[] b = track.gameBounds();
			final double left = b[0] - margin, bottom = b[1] - margin, right = b[3] + margin, top = b[4] + margin, originZ = b[2];
			// without the altitudes, trackgen takes the track's lowest and highest (from its origin)
			final double low = Double.isNaN(minimum) ? 0 : minimum, high = Double.isNaN(maximum) ? b[5] - b[2] : maximum;
			final int width = image.getWidth(), height = image.getHeight();
			final Raster raster = image.getRaster();
			final int[] pixel = new int[raster.getNumBands()];
			final int bits = raster.getSampleModel().getSampleSize(0);
			final boolean gray16 = bits == 16 && raster.getNumBands() == 1;
			return new Ground()
			{
				/** @return a pixel's gray, its column, and its row from the bottom */
				double gray(double col, double fromBottom)
				{
					raster.getPixel((int) col, height - 1 - (int) fromBottom, pixel);
					return pixel[0];
				}

				/**
				 * @return where f (pixels across) falls between a row's or column's n pixels:
				 *         the one before, the one after and how far from the first (0 to 1);
				 *         a pixel the ground at its middle but the last at the far edge, as
				 *         ElevationMap.sampleX makes them
				 */
				double[] between(double f, int n)
				{
					if (f <= 0.5)
						return new double[] { 0, 0, 0 };
					if (f >= n - 1)
						return new double[] { n - 1, n - 1, 0 };
					if (f >= n - 1.5)
						return new double[] { n - 2, n - 1, (f - (n - 1.5)) / 0.5 };
					int i = (int) (f - 0.5);
					return new double[] { i, i + 1, f - 0.5 - i };
				}

				/** @return an 8 bit value: a deeper one's top 8 bits, as trackgen's PNG loader keeps them */
				int eightBits(int value)
				{
					return bits > 8 ? value >> (bits - 8) : value;
				}

				@Override
				double at(double x, double y)
				{
					if (gray16)
					{
						// a 16 bit map blended from the four pixels around the point, as
						// CSR's trackgen does (elevation.cpp's GetElevation and Between)
						double[] cx = between((x - left) * (width - 1) / (right - left), width);
						double[] cy = between((y - bottom) * (height - 1) / (top - bottom), height);
						double v00 = gray(cx[0], cy[0]), v10 = gray(cx[1], cy[0]), v01 = gray(cx[0], cy[1]), v11 = gray(cx[1], cy[1]);
						double v = (v00 * (1 - cx[2]) + v10 * cx[2]) * (1 - cy[2]) + (v01 * (1 - cx[2]) + v11 * cx[2]) * cy[2];
						return originZ + low + v * (high - low) / ElevationMap.MAX_GRAY;
					}
					int col = (int) ((x - left) * (width - 1) / (right - left));
					int fromBottom = (int) ((y - bottom) * (height - 1) / (top - bottom));
					col = Math.max(0, Math.min(width - 1, col));
					fromBottom = Math.max(0, Math.min(height - 1, fromBottom));
					raster.getPixel(col, height - 1 - fromBottom, pixel);
					// trackgen reads the first (red, or gray) channel: a 16 bit gray map's
					// all 16 bits (elevation.cpp's ReadGray16), anything else's 8
					return originZ + (gray16 ? ElevationMap.heightOf16(pixel[0], low, high) : ElevationMap.heightOf(eightBits(pixel[0]), low, high));
				}
			};
		}

		/** @return the height of the road's middle nearest to a point */
		static Ground fromRoad(GameTrack track)
		{
			final List<float[]> middles = new ArrayList<float[]>();
			for (GameTrack.Seg m : track.segs)
			{
				float[] l = m.vertex[GameTrack.TR_SL], r = m.vertex[GameTrack.TR_SR];
				middles.add(new float[] { (l[0] + r[0]) / 2, (l[1] + r[1]) / 2, (l[2] + r[2]) / 2 });
			}
			final float fallback = track.gameBounds()[2];
			return new Ground()
			{
				@Override
				double at(double x, double y)
				{
					double best = Double.POSITIVE_INFINITY, z = fallback;
					for (float[] m : middles)
					{
						double d = (m[0] - x) * (m[0] - x) + (m[1] - y) * (m[1] - y);
						if (d < best)
						{
							best = d;
							z = m[2];
						}
					}
					return z;
				}
			};
		}
	}

	/*
	 * Colors: building:colour=* and roof:colour=* (#rgb, #rrggbb or a CSS name), else
	 * the material's, else these.
	 */
	private static final String	WALL		= "#d9d2c3";
	private static final String	ROOF		= "#8b5a4a";
	private static final String	FLAT_ROOF	= "#a9a9a4";

	/** materials' colors (building:material=*, roof:material=*) */
	private static final Map<String, String>	MATERIALS	= new HashMap<String, String>();

	/** the CSS color names (as OpenStreetMap's colour tags use them) */
	private static final Map<String, String>	NAMES		= new HashMap<String, String>();

	static
	{
		String[] materials = { "brick", "#a0522d", "bricks", "#a0522d", "concrete", "#bdbdb6", "glass", "#9fc4d6", "metal", "#a9aeb3",
			"steel", "#9ca2a8", "aluminium", "#c4c8cc", "wood", "#a5774a", "timber_framing", "#d8cdb5", "stone", "#a29d90", "sandstone", "#d3b98c",
			"plaster", "#e9e3d3", "cement_block", "#b5b3ab", "plastic", "#e6e6e6", "tiles", "#a3523d", "roof_tiles", "#a3523d", "slate", "#5a6066",
			"copper", "#5f9e8f", "asphalt", "#4e4e4e", "tar_paper", "#3f3f3f", "gravel", "#9d968b", "grass", "#6c8f43", "thatch", "#b59d5c",
			"eternit", "#8f9493", "zinc", "#a3a8ad", "panel", "#cfcfc8", "mirror", "#a8c8d8", "reinforced_concrete", "#bdbdb6" };
		for (int i = 0; i < materials.length; i += 2)
			MATERIALS.put(materials[i], materials[i + 1]);
		String names = "aliceblue f0f8ff antiquewhite faebd7 aqua 00ffff aquamarine 7fffd4 azure f0ffff beige f5f5dc bisque ffe4c4 black 000000 "
			+ "blanchedalmond ffebcd blue 0000ff blueviolet 8a2be2 brown a52a2a burlywood deb887 cadetblue 5f9ea0 chartreuse 7fff00 "
			+ "chocolate d2691e coral ff7f50 cornflowerblue 6495ed cornsilk fff8dc crimson dc143c cyan 00ffff darkblue 00008b darkcyan 008b8b "
			+ "darkgoldenrod b8860b darkgray a9a9a9 darkgreen 006400 darkgrey a9a9a9 darkkhaki bdb76b darkmagenta 8b008b darkolivegreen 556b2f "
			+ "darkorange ff8c00 darkorchid 9932cc darkred 8b0000 darksalmon e9967a darkseagreen 8fbc8f darkslateblue 483d8b darkslategray 2f4f4f "
			+ "darkslategrey 2f4f4f darkturquoise 00ced1 darkviolet 9400d3 deeppink ff1493 deepskyblue 00bfff dimgray 696969 dimgrey 696969 "
			+ "dodgerblue 1e90ff firebrick b22222 floralwhite fffaf0 forestgreen 228b22 fuchsia ff00ff gainsboro dcdcdc ghostwhite f8f8ff "
			+ "gold ffd700 goldenrod daa520 gray 808080 green 008000 greenyellow adff2f grey 808080 honeydew f0fff0 hotpink ff69b4 "
			+ "indianred cd5c5c indigo 4b0082 ivory fffff0 khaki f0e68c lavender e6e6fa lavenderblush fff0f5 lawngreen 7cfc00 "
			+ "lemonchiffon fffacd lightblue add8e6 lightcoral f08080 lightcyan e0ffff lightgoldenrodyellow fafad2 lightgray d3d3d3 "
			+ "lightgreen 90ee90 lightgrey d3d3d3 lightpink ffb6c1 lightsalmon ffa07a lightseagreen 20b2aa lightskyblue 87cefa "
			+ "lightslategray 778899 lightslategrey 778899 lightsteelblue b0c4de lightyellow ffffe0 lime 00ff00 limegreen 32cd32 linen faf0e6 "
			+ "magenta ff00ff maroon 800000 mediumaquamarine 66cdaa mediumblue 0000cd mediumorchid ba55d3 mediumpurple 9370db "
			+ "mediumseagreen 3cb371 mediumslateblue 7b68ee mediumspringgreen 00fa9a mediumturquoise 48d1cc mediumvioletred c71585 "
			+ "midnightblue 191970 mintcream f5fffa mistyrose ffe4e1 moccasin ffe4b5 navajowhite ffdead navy 000080 oldlace fdf5e6 "
			+ "olive 808000 olivedrab 6b8e23 orange ffa500 orangered ff4500 orchid da70d6 palegoldenrod eee8aa palegreen 98fb98 "
			+ "paleturquoise afeeee palevioletred db7093 papayawhip ffefd5 peachpuff ffdab9 peru cd853f pink ffc0cb plum dda0dd "
			+ "powderblue b0e0e6 purple 800080 rebeccapurple 663399 red ff0000 rosybrown bc8f8f royalblue 4169e1 saddlebrown 8b4513 "
			+ "salmon fa8072 sandybrown f4a460 seagreen 2e8b57 seashell fff5ee sienna a0522d silver c0c0c0 skyblue 87ceeb slateblue 6a5acd "
			+ "slategray 708090 slategrey 708090 snow fffafa springgreen 00ff7f steelblue 4682b4 tan d2b48c teal 008080 thistle d8bfd8 "
			+ "tomato ff6347 turquoise 40e0d0 violet ee82ee wheat f5deb3 white ffffff whitesmoke f5f5f5 yellow ffff00 yellowgreen 9acd32";
		String[] parts = names.split(" ");
		for (int i = 0; i + 1 < parts.length; i += 2)
			NAMES.put(parts[i], "#" + parts[i + 1]);
	}

	/** @return a colour tag's color, else its material's, else the default one: red, green, blue 0..1 */
	static float[] color(String colour, String material, String fallback)
	{
		float[] c = parseColor(colour);
		if (c == null && material != null)
			c = parseColor(MATERIALS.get(material.trim().toLowerCase(Locale.ROOT)));
		return c != null ? c : parseColor(fallback);
	}

	/** @return a color written #rgb, #rrggbb or as a CSS name (spaces, underscores and case ignored); null when it isn't one */
	static float[] parseColor(String text)
	{
		if (text == null)
			return null;
		String t = text.trim().toLowerCase(Locale.ROOT).replace(" ", "").replace("_", "").replace("-", "");
		if (NAMES.containsKey(t))
			t = NAMES.get(t);
		if (!t.startsWith("#") && t.matches("[0-9a-f]{6}|[0-9a-f]{3}"))
			t = "#" + t;
		if (t.matches("#[0-9a-f]{3}"))
			t = "#" + t.charAt(1) + t.charAt(1) + t.charAt(2) + t.charAt(2) + t.charAt(3) + t.charAt(3);
		if (!t.matches("#[0-9a-f]{6}"))
			return null;
		int rgb = Integer.parseInt(t.substring(1), 16);
		return new float[] { ((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f };
	}
}
