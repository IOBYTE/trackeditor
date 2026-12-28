/*
 *   GameKeys.java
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
package utils.check;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import utils.GameType;
import utils.circuit.TerrainGeneration;

/**
 * The names of the sections and keys each game reads from a track file, as its
 * source code has them (main finds them), to tell what in a file the game doesn't
 * read. A name counts wherever the game reads it: a key in a section where the
 * game doesn't read that name, but reads it in another, counts as read. So what
 * isn't read is surely not read; what is may still not be, in that section.
 */
public final class GameKeys
{
	/**
	 * The sections whose sections are items of a list, which the game reads all of
	 * whatever their names (segments, surfaces, cameras, objects, strips...): an
	 * item's name is the track's, not the game's
	 */
	private static final Set<String>	LISTS	= new HashSet<String>(Arrays.asList("Track Segments", "segments", "Surfaces", "List",
		"Cameras", "list", "Environment Mapping", "Object Maps", "Objects", "Track Lights", "Sectors", "Strips"));

	/**
	 * The names of what the editor keeps in the file for itself, whether the game
	 * reads it or not: what accc is run with (Export ACC), the georeference that
	 * imports use (which only TORCS reads), and a side's barrier kept where the
	 * import put it (CSR, experimental: SegmentSide.barrierLocked)
	 */
	private static final Set<String>	EDITORS	= new HashSet<String>();
	static
	{
		EDITORS.addAll(Arrays.asList(TerrainGeneration.ACC_GROUP_DISTANCE_KEYS));
		EDITORS.add(TerrainGeneration.ACC_SPLIT_DISTANCE_KEY);
		EDITORS.add(TerrainGeneration.ACC_EXTENDED_STRIPS_KEY);
		EDITORS.add("Georeference");
		EDITORS.add("barrier locked");
	}

	private GameKeys()
	{
	}

	/**
	 * @return the index of the first of the names the game doesn't read, or -1 when
	 *         it reads all of them
	 * @param names the names of the sections a key or section is in, from the top,
	 *        then its own; the names of a list's items (see isListItem) are skipped
	 * @param section whether the last name is a section's (else a key's)
	 */
	public static int unread(GameType game, List<String> names, boolean section)
	{
		Set<String> read = names(game);
		for (int i = 0; i < names.size(); i++)
		{
			if (!isListItem(names, i, section) && !read.contains(names.get(i)))
				return i;
		}
		return -1;
	}

	/**
	 * @return whether the name at index in names (as unread has them) is an item's of
	 *         a list (see LISTS): the track's name, not the game's
	 */
	public static boolean isListItem(List<String> names, int index, boolean section)
	{
		return index > 0 && (section || index < names.size() - 1) && LISTS.contains(names.get(index - 1));
	}

	/** @return whether the names (as unread has them) are of what the editor keeps for itself */
	public static boolean isEditors(List<String> names)
	{
		for (String name : names)
		{
			if (EDITORS.contains(name))
				return true;
		}
		return false;
	}

	private static final Map<GameType, Set<String>>	NAMES	= new HashMap<GameType, Set<String>>();

	/** @return the names the game reads from a track file */
	public static synchronized Set<String> names(GameType game)
	{
		Set<String> names = NAMES.get(game);
		if (names == null)
		{
			String[] list = game == GameType.CARS_SPORTS_RACING ? CSR : game == GameType.SPEED_DREAMS ? SPEED_DREAMS : TORCS;
			names = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(list)));
			NAMES.put(game, names);
		}
		return names;
	}

	// the handles the games read a track file with, in the files that read one
	private static final Pattern	CALL	= Pattern.compile(
		"GfParm(Get|List|Exists)[A-Za-z]*\\s*\\(\\s*(?:[A-Za-z_][A-Za-z0-9_]*(?:\\.|->))?(TrackHandle|trackHandle|grTrackHandle|hndl|trHdle|handle)\\s*,");
	private static final Pattern	DEFINE	= Pattern.compile("#\\s*define\\s+([A-Za-z_][A-Za-z0-9_]*)\\s+\"([^\"]*)\"");
	private static final Pattern	TRACK	= Pattern.compile("\\b(TRK_[A-Z0-9_]+)\\b");
	private static final Pattern	MACRO	= Pattern.compile("\\b([A-Z][A-Z0-9_]{2,})\\b");
	private static final Pattern	TEXT	= Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");

	/**
	 * Finds the names a game reads from a track file in its source code, and prints
	 * them as this class lists them: the values of the track's macros (TRK_...) used
	 * in a .c or .cpp file that reads a track file (one with a TRK_ macro or the
	 * starting grid's section), and the macros' values and the text in the calls
	 * that read a track file (GfParmGet..., GfParmList..., GfParmExists... on its
	 * handle). Each value's parts between slashes are names; a part with a % (made
	 * by the program) isn't.
	 *
	 * @param args the game's source folder (its "src")
	 */
	public static void main(String[] args) throws IOException
	{
		if (args.length != 1)
		{
			System.err.println("usage: GameKeys <the game's source folder>");
			System.exit(2);
		}
		List<File> files = new ArrayList<File>();
		addSources(new File(args[0]), files);
		Collections.sort(files);
		Map<String, String> defines = new HashMap<String, String>();
		Map<File, String> code = new HashMap<File, String>();
		for (File file : files)
		{
			String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.ISO_8859_1);
			text = text.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\n]*", " ");
			code.put(file, text);
			Matcher define = DEFINE.matcher(text);
			while (define.find())
				defines.put(define.group(1), define.group(2));
		}
		Set<String> names = new TreeSet<String>();
		Set<String> used = new HashSet<String>();
		for (File file : files)
		{
			String text = code.get(file);
			if (file.getName().endsWith(".h") || !(text.contains("TRK_") || text.contains("RM_SECT_STARTINGGRID")))
				continue;
			// the track's macros: every use, as some are read through arrays and helpers
			Matcher track = TRACK.matcher(text);
			while (track.find())
			{
				if (defines.containsKey(track.group(1)))
					used.add(track.group(1));
			}
			Matcher call = CALL.matcher(text);
			while (call.find())
			{
				int depth = 1;
				int end = call.end();
				while (end < text.length() && depth > 0)
				{
					char c = text.charAt(end++);
					depth += c == '(' ? 1 : c == ')' ? -1 : 0;
				}
				String arguments = text.substring(call.end(), end - 1);
				Matcher literal = TEXT.matcher(arguments);
				while (literal.find())
					addNames(literal.group(1), names);
				Matcher macro = MACRO.matcher(arguments);
				while (macro.find())
				{
					if (defines.containsKey(macro.group(1)))
						used.add(macro.group(1));
				}
			}
		}
		for (String macro : used)
			addNames(defines.get(macro), names);
		StringBuilder line = new StringBuilder("\t\t");
		for (String name : names)
		{
			String item = "\"" + name.replace("\\", "\\\\").replace("\"", "\\\"") + "\",";
			if (line.length() > 2 && line.length() + item.length() + 1 > 120)
			{
				System.out.println(line);
				line = new StringBuilder("\t\t");
			}
			line.append(line.length() > 2 ? " " : "").append(item);
		}
		if (line.length() > 2)
			System.out.println(line);
		System.err.println(names.size() + " names");
	}

	private static void addSources(File folder, List<File> files)
	{
		File[] children = folder.listFiles();
		if (children == null)
			return;
		for (File child : children)
		{
			String name = child.getName();
			if (child.isDirectory())
			{
				if (!name.startsWith("."))
					addSources(child, files);
			}
			else if (name.endsWith(".c") || name.endsWith(".cpp") || name.endsWith(".h"))
				files.add(child);
		}
	}

	private static void addNames(String value, Set<String> names)
	{
		for (String part : value.split("/"))
		{
			if (!part.isEmpty() && part.indexOf('%') < 0)
				names.add(part);
		}
	}

	// Cars Sports Racing's names, as main found them in its source (made on 2026-12-28)
	private static final String[]	CSR	= {
		"3d description", "Cameras", "DoV factor", "Environment Mapping", "Graphic", "Header", "LFPG", "Left Barrier",
		"Left Border", "Left Side", "List", "Local Info", "Main Track", "Object Maps", "Objects", "Pits", "Right Barrier",
		"Right Border", "Right Side", "Sectors", "Starting Grid", "Strips", "Surfaces", "Terrain Generation", "Track Lights",
		"Track Segments", "Turn Marks", "altitude", "ambient color B", "ambient color G", "ambient color R", "arc", "asphalt",
		"author", "background color B", "background color G", "background color R", "background image", "background type",
		"background.png", "banking end", "banking start", "banking type", "barrier", "barrier-grille", "best lap", "blue",
		"border distance", "border height", "border margin", "border step", "bottomright", "bump name", "bump size",
		"car category", "category", "climat", "color", "continuous", "copyright", "curb", "dammage", "deg", "delta height",
		"delta vert", "description", "diffuse color B", "diffuse color G", "diffuse color R", "distance between columns",
		"distance from start", "distance to start", "double", "each line", "edge", "edge mode", "elevation map", "email",
		"end", "end distance", "end height", "end radius", "end tangent", "end width", "entry", "env map image",
		"env map index", "exit", "extent X", "extent Y", "extent Z", "fence", "fence height", "fence position", "fence style",
		"fence surface", "fence1", "fence2", "finish segment", "float", "fov end", "fov factor", "fov start", "friction",
		"front", "grade", "grass", "grass.png", "green", "group size", "height", "horizontal space", "id", "index",
		"initial height", "invisible", "latitude", "lbarrier height", "lbarrier style", "lbarrier surface", "lbarrier width",
		"lborder height", "lborder style", "lborder surface", "lborder width", "length", "level", "lft", "lg",
		"light position x", "light position y", "light position z", "linear", "list", "loader precision", "longitude",
		"lside end width", "lside start width", "lside surface", "lside type", "lside width", "marks", "max pits",
		"maximum altitude", "middle", "min step", "minimum X", "minimum Y", "minimum Z", "minimum altitude", "name", "no",
		"no barrier", "no description", "no name", "no pit", "none", "object", "object map", "offset within a column",
		"orientation", "orientation type", "original bearing", "penalty", "pit end", "pit entry", "pit exit", "pit indicator",
		"pit length", "pit side", "pit start", "pit style", "pit type", "pit width", "plan", "pole position side",
		"precipitation", "profil", "profil end tangent", "profil end tangent left", "profil end tangent right",
		"profil start tangent", "profil start tangent left", "profil start tangent right", "profil steps",
		"profil steps length", "raceline ext", "raceline int", "raceline name", "raceline widthscale", "raceline.png",
		"radius", "random seed", "rbarrier height", "rbarrier style", "rbarrier surface", "rbarrier width", "rborder height",
		"rborder style", "rborder surface", "rborder width", "rear", "rebound", "red", "relief border", "relief file", "rgt",
		"right", "road", "road lanes", "role", "rolling resistance", "roughness", "roughness wavelength", "rows",
		"rside end width", "rside start width", "rside surface", "rside type", "rside width", "scale", "scale max",
		"scale min", "scale type", "segment", "segments", "seperate path", "shininess", "short name", "side",
		"specular color B", "specular color G", "specular color R", "speed limit", "spline", "start", "start X", "start Y",
		"start Z", "start buildings", "start distance", "start height", "start tangent", "start width", "station",
		"step spacing", "stop buildings", "str", "style", "subcategory", "sun ascension", "surface", "texture along",
		"texture link with previous", "texture mipmap", "texture name", "texture off", "texture on", "texture randomness",
		"texture size", "texture start on boundary", "texture type", "time of day", "to right", "to start", "topleft",
		"tr-asphalt.png", "track side", "track step", "track.ac", "type", "use object materials", "version", "vertical space",
		"wall", "wall width", "width", "width end left", "width end right", "width start left", "width start right", "x", "y",
		"yes", "z", "z end", "z end left", "z end right", "z start", "z start left", "z start right",
	};

	// Speed Dreams' names, as main found them in its source (made on 2026-12-28)
	private static final String[]	SPEED_DREAMS	= {
		"3d description", "Cameras", "DoV factor", "Environment Mapping", "Graphic", "Header", "LFPG", "Left Barrier",
		"Left Border", "Left Side", "List", "Local Info", "Main Track", "Object Maps", "Objects", "Pits", "Right Barrier",
		"Right Border", "Right Side", "Sectors", "Starting Grid", "Surfaces", "Terrain Generation", "Track Lights",
		"Track Segments", "Turn Marks", "altitude", "ambient color B", "ambient color G", "ambient color R", "arc", "asphalt",
		"author", "background color B", "background color G", "background color R", "background image", "background type",
		"background.png", "banking end", "banking start", "banking type", "barrier", "blue", "border distance",
		"border height", "border margin", "border step", "bottomright", "bump name", "bump size", "category", "climat",
		"color", "continuous", "copyright", "curb", "dammage", "deg", "delta height", "delta vert", "description",
		"diffuse color B", "diffuse color G", "diffuse color R", "disabled penalties", "distance between columns",
		"distance from start", "distance to start", "elevation map", "email", "end", "end radius", "end width", "entry",
		"env map image", "env map index", "env.png", "exit", "extent X", "extent Y", "extent Z", "fence", "fence1", "fence2",
		"finish segment", "fov end", "fov factor", "fov start", "friction", "grade", "grass", "grass.png", "green",
		"group size", "height", "horizontal space", "id", "index", "initial height", "latitude", "lbarrier height",
		"lbarrier style", "lbarrier surface", "lbarrier width", "lborder height", "lborder style", "lborder surface",
		"lborder width", "length", "level", "lft", "lg", "light position x", "light position y", "light position z", "linear",
		"list", "longitude", "lside end width", "lside start width", "lside surface", "lside type", "lside width", "m",
		"marks", "max pits", "maximum altitude", "minimum X", "minimum Y", "minimum Z", "minimum altitude", "name", "no",
		"no barrier", "no description", "no name", "no pit", "none", "object", "object map", "offset within a column",
		"orientation", "orientation type", "original bearing", "pit end", "pit entry", "pit exit", "pit indicator",
		"pit length", "pit side", "pit start", "pit style", "pit type", "pit width", "plan", "pole position side",
		"precipitation", "profil", "profil end tangent", "profil end tangent left", "profil end tangent right",
		"profil start tangent", "profil start tangent left", "profil start tangent right", "profil steps",
		"profil steps length", "raceline ext", "raceline int", "raceline name", "raceline widthscale", "raceline.png",
		"radius", "random seed", "rbarrier height", "rbarrier style", "rbarrier surface", "rbarrier width", "rborder height",
		"rborder style", "rborder surface", "rborder width", "rebound", "red", "relief border", "relief file", "rgt", "right",
		"road", "role", "rolling resistance", "roughness", "roughness wavelength", "rows", "rside end width",
		"rside start width", "rside surface", "rside type", "rside width", "scale", "scale max", "scale min", "scale type",
		"segment", "segments", "seperate path", "shininess", "side", "specular color B", "specular color G",
		"specular color R", "speed limit", "spline", "start", "start X", "start Y", "start Z", "start buildings",
		"start width", "station", "stop buildings", "str", "style", "subcategory", "sun ascension", "surface",
		"texture link with previous", "texture mipmap", "texture name", "texture off", "texture on", "texture randomness",
		"texture size", "texture start on boundary", "texture type", "tiled file", "time of day", "to right", "to start",
		"topleft", "tr-asphalt.png", "track side", "track step", "track.ac", "type", "use material", "use object materials",
		"version", "vertical space", "wall", "width", "x", "y", "yes", "z", "z end", "z end left", "z end right", "z start",
		"z start left", "z start right",
	};

	// TORCS' names, as main found them in its source (made on 2026-12-28)
	private static final String[]	TORCS	= {
		"3d description", "Cameras", "Environment Mapping", "Georeference", "Graphic", "Header", "Left Barrier",
		"Left Border", "Left Side", "List", "Main Track", "Object Maps", "Objects", "Pits", "Right Barrier", "Right Border",
		"Right Side", "Starting Grid", "Surfaces", "Terrain Generation", "Track Segments", "Turn Marks", "altitude",
		"ambient color B", "ambient color G", "ambient color R", "arc", "asphalt", "author", "background color B",
		"background color G", "background color R", "background image", "background type", "background.png", "banking end",
		"banking start", "banking type", "barrier", "border height", "border margin", "border step", "bridge-floor",
		"bridge-side", "bridge-socket", "bridge-underside", "bump name", "bump size", "category", "color", "concrete",
		"continuous", "crossing bridge floor surface", "crossing bridge side surface", "crossing bridge socket gap",
		"crossing bridge socket surface", "crossing bridge thickness", "crossing bridge underside surface", "curb", "dammage",
		"deg", "delta height", "delta vert", "description", "diffuse color B", "diffuse color G", "diffuse color R",
		"distance between columns", "distance to start", "elevation map", "end", "end radius", "end width", "entry",
		"env map image", "env map index", "env.png", "exit", "fence", "fov end", "fov factor", "fov start", "friction",
		"grade", "grass", "grass.rgb", "group size", "heading", "height", "horizontal space", "id", "initial height",
		"latitude", "lbarrier height", "lbarrier style", "lbarrier surface", "lbarrier width", "lborder height",
		"lborder style", "lborder surface", "lborder width", "length", "level", "lft", "lg", "light position x",
		"light position y", "light position z", "list", "longitude", "lside end width", "lside start width", "lside surface",
		"lside type", "lside width", "m", "marks", "maximum altitude", "minimum altitude", "name", "no", "no name", "no pit",
		"none", "object", "object map", "offset within a column", "orientation", "orientation type", "pit end", "pit entry",
		"pit exit", "pit length", "pit side", "pit start", "pit type", "pit width", "plan", "pole position side", "profil",
		"profil end tangent", "profil end tangent left", "profil end tangent right", "profil start tangent",
		"profil start tangent left", "profil start tangent right", "profil steps", "profil steps length", "raceline ext",
		"raceline int", "raceline name", "raceline widthscale", "radius", "random seed", "rbarrier height", "rbarrier style",
		"rbarrier surface", "rbarrier width", "rborder height", "rborder style", "rborder surface", "rborder width",
		"rebound", "relief file", "rgt", "right", "road", "rolling resistance", "roughness", "roughness wavelength", "rows",
		"rside end width", "rside start width", "rside surface", "rside type", "rside width", "segment", "segments",
		"shininess", "side", "specular color B", "specular color G", "specular color R", "speed limit", "spline", "start",
		"start width", "str", "style", "surface", "terrain transition", "texture link with previous", "texture name",
		"texture randomness", "texture size", "texture size v", "texture start on boundary", "texture type", "to right",
		"to start", "tr-asphalt.rgb", "track side", "track step", "track.ac", "type", "version", "vertical space", "wall",
		"width", "yes", "z end", "z end left", "z end right", "z start", "z start left", "z start right",
	};
}
