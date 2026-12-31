package utils.geo;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * OpenStreetMap's barriers around a circuit (ways tagged barrier=*), from the
 * Overpass API: the walls, guard rails, tyre walls and fences that can stand
 * beside a track, as the track's barrier styles (wall or fence).
 */
public final class Barriers
{
	/**
	 * the barrier values asked for: walls and the like, and fences; barrier=yes (a barrier not
	 * saying what kind: a wall), and gates drawn as ways (in fences, mostly: a fence's piece)
	 */
	static final String	VALUES	= "wall|fence|guard_rail|jersey_barrier|retaining_wall|cable_barrier|tyres|tires|crash_barrier|block|yes|gate";

	public static final String	WALL	= "wall";
	public static final String	FENCE	= "fence";

	/** one barrier line: what the track builds it as, what OpenStreetMap calls it, its height and its points */
	public static final class Barrier
	{
		/** OpenStreetMap's way id */
		public final long		id;
		/** WALL or FENCE */
		public final String		style;
		/** what it is, in words: "guard rail", "tyre wall", "fence", "railing"... (see kind) */
		public final String		kind;
		/** m, NaN when OpenStreetMap doesn't say */
		public final double		height;
		/** m, NaN when OpenStreetMap doesn't say (its width tag; a tire wall drawn as an area: its footprint's average width) */
		public final double		width;
		public final double[]	lat, lon;
		/**
		 * whether its way is its footprint's outline (a closed way drawn as an area,
		 * area=yes, or a tire wall drawn as a ring): its line is the barrier's face, not
		 * its middle, so the barrier is built out from it, not centered on it
		 */
		public boolean			footprint;
		/** whether its kind is yours (BarrierTypes), not what OpenStreetMap's tags say */
		public boolean			yours;
		/** OpenStreetMap's tags on it, by name; empty when not known */
		public final Map<String, String>	tags	= new java.util.TreeMap<String, String>();

		Barrier(long id, String style, String kind, double height, double width, double[] lat, double[] lon)
		{
			this.id = id;
			this.style = style;
			this.kind = kind;
			this.height = height;
			this.width = width;
			this.lat = lat;
			this.lon = lon;
		}
	}

	/**
	 * What the track builds a kind of barrier (kind) as when OpenStreetMap doesn't
	 * say how high or wide it is: its barrier style, surface, width and height.
	 */
	public static final class Profile
	{
		/** WALL or FENCE */
		public final String	style;
		public final String	surface;
		/** m: a fence's is 0, as the games build fences */
		public final double	width, height;

		Profile(String style, String surface, double width, double height)
		{
			this.style = style;
			this.surface = surface;
			this.width = width;
			this.height = height;
		}
	}

	/** a guard rail with a catch fence on it (the barrier import's option: OpenStreetMap maps the rail), built as the fence */
	public static final String	GUARD_RAIL_FENCE	= "guard rail with fence";

	/** @return how the track builds the kind of barrier (kind's words; a wall for one it doesn't know) */
	public static Profile profile(String kind)
	{
		switch (kind == null ? "wall" : kind)
		{
		case "guard rail":
			return new Profile(WALL, "barrier", 0.3, 0.75);
		case "tyre wall":
			return new Profile(WALL, "tire-wall", 1.0, 1.0);
		// (the soft barriers: their surfaces made by the editor, see utils.circuit.GeneratedSurfaces)
		case TECPRO:
			return new Profile(WALL, "tecpro-barrier", 1.2, 1.0);
		case SAFER:
			return new Profile(WALL, "safer-barrier", 0.6, 1.2);
		case PLASTIC:
			return new Profile(WALL, "plastic-barrier", 0.6, 0.8);
		case "concrete barrier":
			return new Profile(WALL, "wall", 0.6, 0.8);
		case "retaining wall":
			return new Profile(WALL, "wall2", 0.5, 1.0);
		case "cable barrier":
			return new Profile(FENCE, "barrier-grille", 0, 0.8);
		case "fence":
		case GUARD_RAIL_FENCE:
			return new Profile(FENCE, "barrier-grille", 0, 3);
		case "panel fence":
			return new Profile(FENCE, "barrier-grille", 0, 2);
		case "low fence":
			return new Profile(FENCE, "barrier-grille", 0, 1.2);
		case "gate":
			return new Profile(FENCE, "barrier-grille", 0, 2);
		case "railing":
			return new Profile(FENCE, "barrier-grille", 0, 1.1);
		case "solid fence":
			return new Profile(WALL, "wall", 0.2, 2);
		case "noise barrier":
			return new Profile(WALL, "wall", 0.3, 3);
		case "stone wall":
			return new Profile(WALL, "wall2", 0.5, 1.0);
		default:
			return new Profile(WALL, "wall", 0.3, 1.0);
		}
	}

	/**
	 * CSR, experimental: a kerb beside the track (raceway=kerb, motorsport=kerb or barrier=kerb, or curb,
	 * the American spelling some mappers use): an
	 * area when its way is closed, else a line along the track's edge
	 */
	public static final class Kerb
	{
		/** OpenStreetMap's way id */
		public final long		id;
		/** whether it's an area (its way is closed): its outline is the kerb's */
		public final boolean	area;
		/** its width tag, m, NaN when it has none */
		public final double		width;
		public final double[]	lat, lon;
		/** its tags, as OpenStreetMap has them */
		public final Map<String, String>	tags	= new java.util.TreeMap<String, String>();

		Kerb(long id, boolean area, double width, double[] lat, double[] lon)
		{
			this.id = id;
			this.area = area;
			this.width = width;
			this.lat = lat;
			this.lon = lon;
		}
	}

	/** A paved raceway run-off area, kept separate from kerbs and ordinary ground surfaces. */
	public static final class Runoff
	{
		/** OpenStreetMap way or relation id */
		public final long id;
		/** asphalt (including tarmac) or concrete */
		public final String surface;
		/** true when the outline comes from a closed way or multipolygon */
		public final boolean area;
		public final double width = 0; // ????
		/** polygon rings; relation member ways are retained separately */
		public final double[] lat, lon;
		/**
		 * the color its surface is painted (surface:colour, else colour: a name such
		 * as red, or #rrggbb), as OpenStreetMap has it; null when it has none
		 */
		public String colour;
		/**
		 * the surface tag as OpenStreetMap has it (asphalt, tarmac, concrete, gravel...),
		 * null when it has none (surface is then asphalt)
		 */
		public String surfaceTag;
		/** whether it's an OpenStreetMap relation (a multipolygon), else a way */
		public boolean relation;
		/** its tags, as OpenStreetMap has them */
		public final Map<String, String> tags = new java.util.TreeMap<String, String>();

		/** the games' surface for asphalt painted red (the red run-offs) */
		public static final String	RED_ASPHALT	= "asphalt-red";

		/** @return whether it's painted red (paint(colour) is red) */
		public boolean isRed()
		{
			return "red".equals(paint(colour));
		}

		/**
		 * @param has whether the game has a surface
		 * @return the games' surface for it: asphalt painted its colour (paintedAsphalt)
		 *         when it's an asphalt run-off painted (and the game has that), else its surface
		 */
		public String gameSurface(java.util.function.Predicate<String> has)
		{
			return paintedAsphalt(surface, colour, has);
		}

		/** @return whether OpenStreetMap tags it asphalt, tarmac or concrete: a run-off that can be a border */
		public boolean isPaved()
		{
			return "asphalt".equals(surfaceTag) || "tarmac".equals(surfaceTag) || "concrete".equals(surfaceTag);
		}

		/**
		 * @return whether it's taken to be the same as the track it touches: no surface
		 *         tag (most aren't tagged), or painted or artificial turf, laid on the
		 *         track's surface: as a border (where it starts at the road's edge) it's
		 *         paved, asphalt. Others are their own (asphalt, concrete, gravel...).
		 */
		public boolean isLikeTrack()
		{
			return surfaceTag == null || surfaceTag.isEmpty() || "paved".equals(surfaceTag) || "artificial_turf".equals(surfaceTag)
				|| "astroturf".equals(surfaceTag) || "paint".equals(surfaceTag) || "painted".equals(surfaceTag)
				|| "acrylic".equals(surfaceTag) || "rubber".equals(surfaceTag);
		}

		Runoff(long id, String surface, boolean area, double[] lat, double[] lon)
		{
			this.id = id;
			this.surface = surface;
			this.area = area;
			this.lat = lat;
			this.lon = lon;
		}
	}

	private Barriers()
	{
	}

	/** @return an area's painted color as OpenStreetMap tags it: surface:colour, else colour; null for none */
	static String colourTag(Map<String, Object> tags)
	{
		String colour = Json.string(tags, "surface:colour");
		if (colour == null)
			colour = Json.string(tags, "colour");
		return colour == null || colour.trim().isEmpty() ? null : colour.trim();
	}

	/**
	 * @return the color an OpenStreetMap colour value names: #rrggbb or #rgb, or a
	 *         name (white, red, blue, green...); null when it isn't one
	 */
	public static java.awt.Color colour(String value)
	{
		if (value == null)
			return null;
		String v = value.trim().toLowerCase(Locale.ROOT);
		try
		{
			if (v.matches("#[0-9a-f]{6}"))
				return new java.awt.Color(Integer.parseInt(v.substring(1), 16));
			if (v.matches("#[0-9a-f]{3}"))
				return new java.awt.Color(Integer.parseInt("" + v.charAt(1) + v.charAt(1) + v.charAt(2) + v.charAt(2) + v.charAt(3) + v.charAt(3), 16));
		}
		catch (NumberFormatException e)
		{
			return null;
		}
		switch (v.replace(' ', '_'))
		{
		case "white":
			return new java.awt.Color(0xF2, 0xF2, 0xEE);
		case "red":
			return new java.awt.Color(0xC8, 0x2A, 0x2A);
		case "blue":
			return new java.awt.Color(0x2A, 0x5C, 0xC8);
		case "green":
			return new java.awt.Color(0x3C, 0x9A, 0x4A);
		case "yellow":
			return new java.awt.Color(0xE8, 0xC8, 0x30);
		case "orange":
			return new java.awt.Color(0xE8, 0x80, 0x28);
		case "black":
			return new java.awt.Color(0x22, 0x22, 0x22);
		case "grey":
		case "gray":
			return new java.awt.Color(0x90, 0x90, 0x90);
		case "dark_grey":
		case "dark_gray":
			return new java.awt.Color(0x55, 0x55, 0x55);
		case "light_grey":
		case "light_gray":
			return new java.awt.Color(0xC8, 0xC8, 0xC8);
		case "brown":
			return new java.awt.Color(0x8B, 0x5E, 0x34);
		case "beige":
			return new java.awt.Color(0xD8, 0xCC, 0xA8);
		case "purple":
			return new java.awt.Color(0x80, 0x40, 0xA0);
		default:
			return null;
		}
	}

	/**
	 * @return the Overpass query for the barriers within radius meters, the areas
	 *         of ground with a surface (grass, sand, gravel: the sides' surfaces),
	 *         (CSR, experimental) the kerbs and the outline of the track's
	 *         surface (relations with their members: out tags leaves them out), and
	 *         the marshal posts (motorsport=marshal_post, a point or an outline). Also,
	 *         the lines painted on the ground (motorsport=marking: the 2D view shows
	 *         them), and kept in the download (nothing reads them yet): the motorsport features
	 *         with a colour (a painted raceway area: motorsport=*, colour=*), and the
	 *         raceways mapped as areas (highway=raceway, area=yes) with a motorsport tag,
	 *         the chequered lines and areas painted on the track (stroke=chequered), and
	 *         near the raceways the areas round the pits: the ground mapped as areas
	 *         (area:highway=*, with a surface or not), car parks (amenity=parking), and
	 *         every way with a motorsport or raceway tag
	 */
	public static String query(double latitude, double longitude, double radius)
	{
		return query(latitude, longitude, radius, false);
	}

	/**
	 * @param buildings whether the buildings come too, and their parts (building=*,
	 *        building:part=*: their outlines, with height, building:levels, roof:shape
	 *        and the like; see parseBuildings)
	 * @return the Overpass query: see query(double, double, double)
	 */
	public static String query(double latitude, double longitude, double radius, boolean buildings)
	{
		return query(latitude, longitude, radius, buildings, false);
	}

	/**
	 * @param trees whether the trees come too: single ones and rows (natural=tree,
	 *        natural=tree_row; see Trees), and the woods (natural=wood, landuse=forest: see Trees.parseWoods)
	 * @return the Overpass query: see query(double, double, double, boolean)
	 */
	public static String query(double latitude, double longitude, double radius, boolean buildings, boolean trees)
	{
		String around = String.format(Locale.US, "(around:%.0f,%.7f,%.7f)", radius, latitude, longitude);
		return "[out:json][timeout:90];way[\"highway\"=\"raceway\"]" + around + "->.rw;(way[\"barrier\"~\"^(" + VALUES + ")$\"]" + around + ";way[\"barrier\"~\"^(kerb|curb)$\"]" + around
			+ ";way[\"raceway\"~\"^(kerb|curb)$\"]" + around + ";way[\"motorsport\"~\"^(kerb|curb)$\"]" + around + ";way[\"area:highway\"=\"raceway\"]" + around
			// the areas tagged only area=yes beside the raceways: the track surface's outline where mapped so (Monza's edges, see
			// Raceways.parseOutlines)
			+ ";" + Raceways.untaggedAreasQuery()
			+ "way[\"landuse\"~\"^(" + LANDUSE + ")$\"]" + around + ";way[\"natural\"~\"^(" + NATURAL + ")$\"]" + around
			+ ";way[\"landcover\"~\"^(" + LANDCOVER + ")$\"]" + around + ";way[\"area:highway\"][\"surface\"]" + around
			+ ";way[\"area\"=\"yes\"][\"surface\"]" + around
			+ ";way[\"motorsport\"=\"run-off\"]" + around + ";way[\"raceway\"=\"run-off\"]" + around
			+ ";way[\"raceway\"~\"^(" + PIT_LANE + ")$\"]" + around + ";way[\"motorsport\"~\"^(" + PIT_LANE + ")$\"]" + around
			+ ";way[\"highway\"=\"raceway\"][\"name\"~\"" + PIT_ROAD_NAME + "\",i]" + around
			// service roads and paths near the raceways (shown, not part of the track)
			+ ";way[\"highway\"~\"^(" + SERVICE_WAYS + ")$\"](around.rw:" + SERVICE_REACH + ")"
			+ ";node[\"motorsport\"=\"marshal_post\"]" + around
			+ ";way[\"motorsport\"=\"marshal_post\"]" + around
			// painted motorsport areas and raceway areas, with their colour (kept, not used yet)
			+ ";way[\"motorsport\"][\"colour\"]" + around + ";way[\"highway\"=\"raceway\"][\"area\"=\"yes\"][\"motorsport\"]" + around
			+ ";way[\"stroke\"=\"chequered\"]" + around
			// the lines painted on the ground, with a colour or not (the 2D view shows them)
			+ ";way[\"motorsport\"=\"marking\"]" + around
			// the venue's outline, the circuit's grounds (see parseVenues)
			+ ";way[\"leisure\"~\"^(" + VENUE + ")$\"]" + around
			// the steep slopes: embankments and cliffs (see parseSlopes; the 2D view shows them)
			+ ";way[\"man_made\"=\"embankment\"]" + around + ";way[\"natural\"=\"cliff\"]" + around
			// the areas round the pits near the raceways, kept (nothing reads them yet): the ground between the pit lane
			// and the garages (area:highway=*, with a surface or not: service, footway...), car parks, and everything with
			// a motorsport or raceway tag (pit boxes, garages, the paddock, as mappers tag them)
			+ ";way[\"area:highway\"](around.rw:" + SERVICE_REACH + ");way[\"amenity\"=\"parking\"](around.rw:" + SERVICE_REACH + ")"
			+ ";way[\"motorsport\"](around.rw:" + SERVICE_REACH + ");way[\"raceway\"](around.rw:" + SERVICE_REACH + ")"
			// the tunnels and bridges near the raceways: the barriers over them get the structure's heights, not the
			// ground's under it (see parseStructures, OverStructures)
			+ ";way[\"tunnel\"][\"tunnel\"!=\"no\"](around.rw:" + STRUCTURE_REACH + ");way[\"bridge\"][\"bridge\"!=\"no\"](around.rw:" + STRUCTURE_REACH + ")"
			// the buildings, when asked for
			+ (buildings ? ";way[\"building\"]" + around + ";way[\"building:part\"]" + around
				// open grandstands, and bridges near the raceways: made as buildings (see parseBuildings)
				+ ";way[\"leisure\"=\"bleachers\"]" + around + ";way[\"man_made\"=\"bridge\"](around.rw:" + SERVICE_REACH + ")"
				// advertising (billboards, boards along the track, columns) and gantries over the track (see Poles)
				+ ";node[\"advertising\"~\"^(" + ADVERTISING + ")$\"]" + around + ";way[\"advertising\"~\"^(" + ADVERTISING + ")$\"]" + around
				+ ";way[\"man_made\"=\"gantry\"]" + around
				// and the towers and poles: floodlights, flagpoles, lamps near the raceways, pylons and their lines (see Poles)
				// (written out here: the track checker uses Barriers, and Poles uses the map's frame)
				+ ";node[\"man_made\"~\"^(tower|mast|flagpole)$\"]" + around + ";way[\"man_made\"~\"^(tower|mast)$\"][!\"building\"]" + around
				+ ";node[\"highway\"=\"street_lamp\"](around.rw:" + SERVICE_REACH + ")"
				+ ";node[\"power\"~\"^(tower|pole)$\"]" + around + ";way[\"power\"~\"^(line|minor_line)$\"]" + around : "")
			// the trees, when asked for: single ones and rows (see Trees)
			+ (trees ? ";node[\"natural\"=\"tree\"]" + around + ";way[\"natural\"=\"tree_row\"]" + around
				// and the woods (see Trees.parseWoods)
				+ ";way[\"natural\"=\"wood\"]" + around + ";way[\"landuse\"=\"forest\"]" + around : "")
			+ ";);out meta geom;(relation[\"area:highway\"=\"raceway\"]" + around
			+ ";relation[\"type\"=\"multipolygon\"][\"landuse\"~\"^(" + LANDUSE + ")$\"]" + around
			+ ";relation[\"type\"=\"multipolygon\"][\"natural\"~\"^(" + NATURAL + ")$\"]" + around
			+ ";relation[\"type\"=\"multipolygon\"][\"landcover\"~\"^(" + LANDCOVER + ")$\"]" + around
			+ ";relation[\"motorsport\"=\"run-off\"]" + around + ";relation[\"raceway\"=\"run-off\"]" + around
			+ ";relation[\"raceway\"~\"^(" + PIT_LANE + ")$\"]" + around + ";relation[\"motorsport\"~\"^(" + PIT_LANE + ")$\"]" + around
			+ ";relation[\"motorsport\"][\"colour\"]" + around + ";relation[\"stroke\"=\"chequered\"]" + around
			+ ";relation[\"type\"=\"multipolygon\"][\"leisure\"~\"^(" + VENUE + ")$\"]" + around
			+ (buildings ? ";relation[\"building\"]" + around + ";relation[\"building:part\"]" + around
				+ ";relation[\"leisure\"=\"bleachers\"]" + around
				// which parts make up which building (Simple 3D Buildings): its outline and parts as members
				+ ";relation[\"type\"=\"building\"]" + around : "")
			+ (trees ? ";relation[\"natural\"=\"wood\"]" + around + ";relation[\"landuse\"=\"forest\"]" + around : "")
			+ ";);out meta geom;";
	}

	/**
	 * @param received told how much has arrived, or null
	 * @return the Overpass answer (JSON) for the barriers within radius meters
	 */
	public static String download(double latitude, double longitude, double radius, Web.Received received) throws IOException
	{
		return download(latitude, longitude, radius, false, received);
	}

	/** @param buildings whether the buildings come too (see query) */
	public static String download(double latitude, double longitude, double radius, boolean buildings, Web.Received received)
		throws IOException
	{
		return download(latitude, longitude, radius, buildings, false, received);
	}

	/** @param trees whether the trees come too (see query) */
	public static String download(double latitude, double longitude, double radius, boolean buildings, boolean trees, Web.Received received)
		throws IOException
	{
		return Raceways.overpass(query(latitude, longitude, radius, buildings, trees), received);
	}

	/**
	 * A building, or a part of one, as OpenStreetMap maps it: its outline (or, mapped
	 * as a multipolygon, the lines of its outer and inner outlines), and its height.
	 */
	public static final class Building
	{
		public final long			id;
		/** what it is in OpenStreetMap: "way" or "relation" (a multipolygon) */
		public final String			type;
		/**
		 * for a part, the building it's part of: its type=building relation's outline, or
		 * else the smallest building whose outline holds it; null when there's none
		 */
		public Building				building;
		/** for a whole building, its parts (as building is for them), none when it has none */
		public final List<Building>	parts	= new ArrayList<Building>();
		/**
		 * whether its parts stand in for it, as Simple 3D Buildings has it: they cover
		 * 90% or more of its outline (and it isn't tagged building:part too), so in 3D
		 * only they would be built, its outline only being its footprint
		 */
		public boolean				replacedByParts;
		/** whether it's a part of a building (building:part=*), not a whole one */
		public final boolean		part;
		/** what it is (building=*, or building:part=*'s value: yes, grandstand, garage...) */
		public final String			kind;
		/** its name, or null */
		public final String			name;
		/**
		 * its height to the top of its roof, m: height=*, or else its levels (building:levels=*,
		 * or its kind's default number) at its kind's level height, and its roof's height
		 * on top, as OSM2World works them out (see Heights); and where its walls start
		 * above the ground, m (min_height=*, or building:min_level=*), 0 when it doesn't say
		 */
		public final double			height, minHeight;
		/** where its walls end and its roof starts, m above the ground (height less its roof's height) */
		public final double			wallHeight;
		/**
		 * where its height is from: "height" (height=*), "levels" (building:levels=*), or
		 * "default" (neither: its kind's default levels)
		 */
		public final String			heightFrom;
		/**
		 * its outlines' lines, latitude and longitude in degrees: [line][point][0 lat, 1 lon].
		 * A multipolygon's ways are joined into closed rings (first point repeated at the
		 * end); a ring that couldn't be closed (a way missing) stays an open line.
		 */
		public final List<double[][]>	outlines;
		/** for each of its outlines' lines, whether it's an inner one (a courtyard: role=inner) */
		public final boolean[]		inner;

		/*
		 * Its roof and look, as Simple 3D Buildings tags them, null or NaN when it doesn't
		 * say; a part's from its own tags, and its building's where it has none (tags).
		 */
		/** its number of levels above the ground (building:levels=*), not counting the roof's; NaN when it doesn't say */
		public final double			levels;
		/** its roof's shape (roof:shape=*, or building:roof:shape=*): flat, gabled, hipped, skillion, dome... */
		public final String			roofShape;
		/** its roof's height, m (roof:height=*), NaN when it doesn't say */
		public final double			roofHeight;
		/** its roof's levels (roof:levels=*), NaN when it doesn't say */
		public final double			roofLevels;
		/** its roof's slope, degrees (roof:angle=*), NaN when it doesn't say */
		public final double			roofAngle;
		/**
		 * the way its roof slopes down, degrees clockwise from north (roof:direction=*, in
		 * degrees or as N, NNE, NE...: for a skillion roof, the way it falls), NaN when it doesn't say
		 */
		public final double			roofDirection;
		/** whether its roof's ridge runs along the building's longest side or across it (roof:orientation=along or across) */
		public final String			roofOrientation;
		/** its walls' and roof's colours (building:colour=*, roof:colour=*), as OpenStreetMap has them: #rrggbb or a name */
		public final String			colour, roofColour;
		/** its walls' and roof's materials (building:material=*, roof:material=*): brick, concrete, glass, metal, tiles... */
		public final String			material, roofMaterial;
		/**
		 * its tags as OpenStreetMap has them (ownTags), and for a part, its building's
		 * where it has none of its own, as OSM2World takes them (tags)
		 */
		public final Map<String, String>	tags, ownTags;

		Building(String type, long id, boolean part, String kind, String name, Heights heights, List<double[][]> outlines, boolean[] inner,
			Map<String, String> tags, Map<String, String> ownTags)
		{
			this.type = type;
			this.ownTags = java.util.Collections.unmodifiableMap(ownTags);
			double height = heights.height, minHeight = heights.minHeight;
			String heightFrom = heights.from;
			this.wallHeight = heights.wallHeight;
			this.tags = java.util.Collections.unmodifiableMap(tags);
			this.levels = Barriers.levels(tags.get("building:levels"));
			String shape = tags.get("roof:shape");
			this.roofShape = shape != null ? shape.trim() : tags.get("building:roof:shape") != null ? tags.get("building:roof:shape").trim() : null;
			this.roofHeight = buildingMeters(tags.get("roof:height"));
			this.roofLevels = Barriers.levels(tags.get("roof:levels"));
			this.roofAngle = degrees(tags.get("roof:angle"), 90);
			this.roofDirection = direction(tags.get("roof:direction"));
			String orientation = tags.get("roof:orientation");
			this.roofOrientation = "along".equals(orientation) || "across".equals(orientation) ? orientation : null;
			this.colour = trimmed(tags.get("building:colour"));
			this.roofColour = trimmed(tags.get("roof:colour"));
			this.material = trimmed(tags.get("building:material"));
			this.roofMaterial = trimmed(tags.get("roof:material"));
			this.heightFrom = heightFrom;
			this.inner = inner;
			this.id = id;
			this.part = part;
			this.kind = kind;
			this.name = name;
			this.height = height;
			this.minHeight = minHeight;
			this.outlines = outlines;
		}
	}

	/** how high a building's level is taken to be, m (building:levels), unless its kind has its own (OSM2World's) */
	public static final double	LEVEL	= 2.5;

	/** an open grandstand's height (leisure=bleachers) when OpenStreetMap doesn't say it, m */
	public static final double	BLEACHERS_HEIGHT	= 4;
	/** a bridge's (man_made=bridge) clearance under it and its deck's thickness when OpenStreetMap doesn't say them, m */
	public static final double	BRIDGE_CLEARANCE	= 5.5, BRIDGE_DECK = 1.2;

	/** a pitched roof's height when OpenStreetMap doesn't say it, m (OSM2World's) */
	public static final double	ROOF_HEIGHT	= 5;

	/**
	 * A building's heights as OSM2World works them out from Simple 3D Buildings tags
	 * (its LevelAndHeightData and BuildingDefaults): a building without height=* or
	 * building:levels=* gets its kind's default levels, 3 at 2.5 m each for most,
	 * 1 for a garage, shed, hut, cabin, greenhouse, carport or roof, 5 for a multi-storey car park
	 * (parking=multi-storey) and 1 of 10 m for a chimney; its roof adds its height on
	 * top of its levels: none for a flat roof (the default) or a chimney, roof:height=*, or else
	 * roof:levels=* levels, half its width for a dome, 1 m on a one-level building,
	 * and 5 m otherwise.
	 */
	static final class Heights
	{
		final double	height, minHeight, wallHeight;
		final String	from;

		Heights(String kind, Map<String, String> tags, List<double[][]> outlines)
		{
			/* the kind's defaults */
			int defaultLevels = 3;
			double levelHeight = LEVEL;
			boolean walls = true, bridge = false;
			String defaultShape = "flat";
			switch (kind == null ? "" : kind)
			{
			case "bleachers":
				defaultLevels = 1;
				levelHeight = BLEACHERS_HEIGHT;
				break;
			case "bridge":
				// only its deck, over the road
				defaultLevels = 1;
				levelHeight = BRIDGE_CLEARANCE + BRIDGE_DECK;
				bridge = true;
				break;
			case "greenhouse":
			case "garage":
			case "garages":
			case "hut":
			case "shed":
			case "cabin":
				defaultLevels = 1;
				break;
			case "carport":
			case "roof":
				defaultLevels = 1;
				walls = false;
				break;
			default:
				break;
			}
			if ("multi-storey".equals(tags.get("parking")))
				defaultLevels = 5;
			if ("chimney".equals(tags.get("man_made")) || "chimney".equals(kind))
			{
				defaultLevels = 1;
				levelHeight = 10;
				defaultShape = "chimney";
			}

			/* its levels: building:levels=*, or worked out from height=* and roof:height=*, or the default */
			double taggedHeight = buildingMeters(tags.get("height"));
			double taggedRoof = buildingMeters(tags.get("roof:height"));
			double minLevel = Barriers.levels(tags.get("building:min_level"));
			double taggedLevels = Barriers.levels(tags.get("building:levels"));
			int levels;
			if (!Double.isNaN(taggedLevels))
				levels = (int) Math.ceil(taggedLevels);
			else if (!Double.isNaN(taggedHeight) && !Double.isNaN(taggedRoof) && taggedHeight <= taggedRoof)
				levels = 0;
			else if (!Double.isNaN(taggedRoof) && !Double.isNaN(taggedHeight) && taggedHeight - taggedRoof > 0)
				levels = Math.max(Double.isNaN(minLevel) ? 1 : (int) minLevel + 1, Math.max(1, (int) ((taggedHeight - taggedRoof) / levelHeight)));
			else if (!Double.isNaN(minLevel) && minLevel > 0)
				levels = (int) minLevel + 1;
			else
				levels = defaultLevels;

			/* its roof's height */
			String shape = tags.get("roof:shape") != null ? tags.get("roof:shape").trim()
				: tags.get("building:roof:shape") != null ? tags.get("building:roof:shape").trim() : defaultShape;
			double roof;
			if ("flat".equals(shape) || "chimney".equals(shape))
				roof = 0; // a chimney's "roof" is its open top
			else if (!Double.isNaN(taggedRoof))
				roof = taggedRoof;
			else if (levels == 0 && !Double.isNaN(taggedHeight) && taggedHeight > 0)
				roof = taggedHeight; // a building that's all roof
			else if (!Double.isNaN(Barriers.levels(tags.get("roof:levels"))))
				roof = levelHeight * Barriers.levels(tags.get("roof:levels"));
			else if ("dome".equals(shape))
				roof = width(outlines) / 2;
			else if (levels == 1)
				roof = 1;
			else
				roof = ROOF_HEIGHT;

			/* its height, and where its walls end and start */
			from = !Double.isNaN(taggedHeight) ? "height" : !Double.isNaN(taggedLevels) ? "levels" : "default";
			height = Math.max(0.01, !Double.isNaN(taggedHeight) ? taggedHeight : levels * levelHeight + roof);
			wallHeight = Math.max(0, Math.round((height - roof) * 1e4) / 1e4);
			double min = buildingMeters(tags.get("min_height"));
			if (Double.isNaN(min))
			{
				if (!Double.isNaN(minLevel) && minLevel > 0 && levels > 0)
					min = wallHeight / levels * minLevel;
				else if (bridge)
					min = Math.max(0, wallHeight - BRIDGE_DECK);
				else if (!walls)
					min = Math.max(0, wallHeight - 0.3); // a roof on posts: only its roof is drawn
				else
					min = 0;
			}
			minHeight = Math.min(min, wallHeight);
		}

		/** @return the outer outlines' width, m: their largest extent north to south or east to west */
		private static double width(List<double[][]> outlines)
		{
			double minLat = Double.POSITIVE_INFINITY, maxLat = Double.NEGATIVE_INFINITY, minLon = Double.POSITIVE_INFINITY, maxLon = Double.NEGATIVE_INFINITY;
			for (double[][] line : outlines)
				for (double[] p : line)
				{
					minLat = Math.min(minLat, p[0]);
					maxLat = Math.max(maxLat, p[0]);
					minLon = Math.min(minLon, p[1]);
					maxLon = Math.max(maxLon, p[1]);
				}
			if (minLat > maxLat)
				return 0;
			double metersPerDegree = 111320;
			return Math.max((maxLat - minLat) * metersPerDegree, (maxLon - minLon) * metersPerDegree * Math.cos(Math.toRadians((minLat + maxLat) / 2)));
		}
	}

	/** a building or part as an Overpass answer has it, before its parts and building are matched up */
	private static final class Mapped
	{
		final String				type;
		final long					id;
		final Map<String, String>	tags;
		final List<double[][]>		outlines;
		final boolean[]				inner;
		final boolean				whole;
		/** the whole building it's part of, or null */
		Mapped						of;
		/** whether a type=building relation names it as a part (so it's never matched by its place) */
		boolean						named;

		Mapped(String type, long id, Map<String, String> tags, List<double[][]> outlines, boolean[] inner)
		{
			this.type = type;
			this.id = id;
			this.tags = tags;
			this.outlines = outlines;
			this.inner = inner;
			this.whole = tags.get("building") != null;
		}

		String key()
		{
			return type + "/" + id;
		}
	}

	/**
	 * @return the buildings and their parts in an Overpass answer (out geom): ways, and
	 *         relations' members; each part matched to the building it's part of, as
	 *         OSM2World does: by the type=building relation naming them (its outline and
	 *         parts), or else to the smallest building whose outline holds it; a part
	 *         takes its building's tags where it has none of its own
	 */
	public static List<Building> parseBuildings(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<Mapped> mapped = new ArrayList<Mapped>();
		Map<String, Mapped> byKey = new java.util.HashMap<String, Mapped>();
		List<Object> relations = new ArrayList<Object>();
		for (Object element : Json.array(root, "elements"))
		{
			String type = Json.string(element, "type");
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !("way".equals(type) || "relation".equals(type)))
				continue;
			if ("relation".equals(type) && "building".equals(Json.string(tags, "type")))
			{
				relations.add(element);
				continue;
			}
			String whole = Json.string(tags, "building"), part = Json.string(tags, "building:part");
			if (whole == null && part == null)
			{
				// open grandstands and bridges: made as buildings of their own kinds (see Heights)
				String kind = "bleachers".equals(Json.string(tags, "leisure")) ? "bleachers" : "bridge".equals(Json.string(tags, "man_made")) ? "bridge" : null;
				if (kind == null)
					continue;
				tags = new java.util.LinkedHashMap<String, Object>(tags);
				tags.put("building", kind);
			}
			List<double[][]> outlines = new ArrayList<double[][]>();
			List<Boolean> inners = new ArrayList<Boolean>();
			if ("way".equals(type))
			{
				if (addLine(outlines, Json.array(element, "geometry")))
					inners.add(false);
			}
			else
			{
				// a multipolygon's outer and inner outlines are often drawn as several ways
				// each: join each role's ways into closed rings where their ends meet
				List<double[][]> outer = new ArrayList<double[][]>(), inside = new ArrayList<double[][]>();
				for (Object member : Json.array(element, "members"))
					addLine("inner".equals(Json.string(member, "role")) ? inside : outer, Json.array(member, "geometry"));
				for (double[][] ring : joinRings(outer))
				{
					outlines.add(ring);
					inners.add(false);
				}
				for (double[][] ring : joinRings(inside))
				{
					outlines.add(ring);
					inners.add(true);
				}
			}
			if (outlines.isEmpty())
				continue;
			boolean[] inner = new boolean[inners.size()];
			for (int i = 0; i < inner.length; i++)
				inner[i] = inners.get(i);
			Map<String, String> tagText = new java.util.LinkedHashMap<String, String>();
			for (Map.Entry<String, Object> tag : tags.entrySet())
				if (tag.getValue() != null)
					tagText.put(tag.getKey(), String.valueOf(tag.getValue()));
			Mapped m = new Mapped(type, (long) Json.number(element, "id"), tagText, outlines, inner);
			mapped.add(m);
			byKey.put(m.key(), m);
		}

		/* the parts each type=building relation names, for its outline */
		for (Object relation : relations)
		{
			Mapped outline = null;
			List<Mapped> parts = new ArrayList<Mapped>();
			for (Object member : Json.array(relation, "members"))
			{
				Mapped m = byKey.get(Json.string(member, "type") + "/" + (long) Json.number(member, "ref"));
				if (m == null)
					continue;
				String role = Json.string(member, "role");
				if ("outline".equals(role) && m.whole)
					outline = m;
				else if ("part".equals(role))
					parts.add(m);
			}
			for (Mapped part : parts)
			{
				part.named = true;
				if (outline != null && part != outline)
					part.of = outline;
			}
		}

		/* the other parts: the smallest building whose outline holds them */
		for (Mapped part : mapped)
		{
			if (part.whole || part.named)
				continue;
			double smallest = Double.POSITIVE_INFINITY;
			for (Mapped whole : mapped)
				if (whole.whole && whole != part && holds(whole, part))
				{
					double area = area(whole);
					if (area < smallest)
					{
						smallest = area;
						part.of = whole;
					}
				}
		}

		/* the buildings, then the parts, with their building's tags where they have none */
		List<Building> buildings = new ArrayList<Building>();
		Map<Mapped, Building> made = new java.util.HashMap<Mapped, Building>();
		for (boolean wholes : new boolean[] { true, false })
			for (Mapped m : mapped)
			{
				if (m.whole != wholes)
					continue;
				Map<String, String> tags = new java.util.LinkedHashMap<String, String>(m.tags);
				if (m.of != null)
					for (Map.Entry<String, String> tag : m.of.tags.entrySet())
						if (!tags.containsKey(tag.getKey()))
							tags.put(tag.getKey(), tag.getValue());
				String whole = m.tags.get("building"), part = m.tags.get("building:part");
				// its kind for its defaults: its building:part=* value, or its building's kind when it's just "yes"
				String defaultsKind = part != null && !"yes".equals(part) ? part : tags.get("building") != null ? tags.get("building") : part;
				Building b = new Building(m.type, m.id, whole == null, whole != null ? whole : part, m.tags.get("name"), new Heights(defaultsKind, tags,
					m.outlines), m.outlines, m.inner, tags, m.tags);
				made.put(m, b);
				buildings.add(b);
			}
		for (Mapped m : mapped)
			if (m.of != null)
			{
				Building b = made.get(m), of = made.get(m.of);
				b.building = of;
				of.parts.add(b);
			}

		/* the buildings their parts stand in for: covering 90% of their outlines or more */
		for (Mapped m : mapped)
		{
			Building b = made.get(m);
			if (!b.parts.isEmpty() && m.tags.get("building:part") == null)
				b.replacedByParts = covered(m, b.parts) >= 0.9;
		}
		return buildings;
	}

	/** @return the area inside an outline's closed outer rings, less its inner ones, m² */
	private static double area(Mapped m)
	{
		double area = 0;
		for (int i = 0; i < m.outlines.size(); i++)
		{
			double[][] ring = m.outlines.get(i);
			if (!closed(ring))
				continue;
			double sum = 0, mid = Math.toRadians(ring[0][0]), east = METERS_PER_DEGREE * Math.cos(mid);
			for (int k = 0; k + 1 < ring.length; k++)
				sum += (ring[k][1] * east) * (ring[k + 1][0] * METERS_PER_DEGREE) - (ring[k + 1][1] * east) * (ring[k][0] * METERS_PER_DEGREE);
			area += (m.inner[i] ? -1 : 1) * Math.abs(sum) / 2;
		}
		return Math.max(0, area);
	}

	/** about how many meters a degree of latitude is */
	private static final double	METERS_PER_DEGREE	= 111320;

	/** @return whether a ring is closed (its first point repeated at its end) */
	private static boolean closed(double[][] ring)
	{
		return ring.length >= 4 && samePoint(ring[0], ring[ring.length - 1]);
	}

	/** @return whether a point (lat, lon) is inside an outline: in a closed outer ring and no inner one */
	private static boolean inside(Mapped m, double[] point)
	{
		boolean in = false;
		for (int i = 0; i < m.outlines.size(); i++)
		{
			double[][] ring = m.outlines.get(i);
			if (!closed(ring) || !inRing(ring, point))
				continue;
			if (m.inner[i])
				return false;
			in = true;
		}
		return in;
	}

	/** @return whether a point (lat, lon) is inside a closed ring (even-odd) */
	private static boolean inRing(double[][] ring, double[] point)
	{
		boolean in = false;
		for (int k = 0, j = ring.length - 2; k + 1 < ring.length; j = k++)
			if ((ring[k][0] > point[0]) != (ring[j][0] > point[0])
				&& point[1] < (ring[j][1] - ring[k][1]) * (point[0] - ring[k][0]) / (ring[j][0] - ring[k][0]) + ring[k][1])
				in = !in;
		return in;
	}

	/** how far outside a building's outline a part's point may be and still be held by it, m (as drawn by hand) */
	private static final double	HOLD_SLACK	= 1;

	/**
	 * @return whether a building's outline holds a part (roughly, as OSM2World has it):
	 *         90% or more of the part's outer points inside it, or within HOLD_SLACK of its edge
	 */
	private static boolean holds(Mapped whole, Mapped part)
	{
		int points = 0, in = 0;
		for (int i = 0; i < part.outlines.size(); i++)
		{
			if (part.inner[i])
				continue;
			double[][] ring = part.outlines.get(i);
			for (int k = 0; k < ring.length - (closed(ring) ? 1 : 0); k++)
			{
				points++;
				if (inside(whole, ring[k]) || nearEdge(whole, ring[k], HOLD_SLACK))
					in++;
			}
		}
		return points > 0 && in >= 0.9 * points;
	}

	/** @return whether a point (lat, lon) is within a distance of an outline's lines, m */
	private static boolean nearEdge(Mapped m, double[] point, double meters)
	{
		double east = METERS_PER_DEGREE * Math.cos(Math.toRadians(point[0]));
		for (double[][] ring : m.outlines)
			for (int k = 0; k + 1 < ring.length; k++)
			{
				double ax = (ring[k][1] - point[1]) * east, ay = (ring[k][0] - point[0]) * METERS_PER_DEGREE;
				double bx = (ring[k + 1][1] - point[1]) * east, by = (ring[k + 1][0] - point[0]) * METERS_PER_DEGREE;
				double dx = bx - ax, dy = by - ay, length2 = dx * dx + dy * dy;
				double s = length2 > 0 ? Math.max(0, Math.min(1, -(ax * dx + ay * dy) / length2)) : 0;
				double x = ax + s * dx, y = ay + s * dy;
				if (x * x + y * y <= meters * meters)
					return true;
			}
		return false;
	}

	/** how many points across a building its parts' cover is sampled at, each way */
	private static final int	COVER_SAMPLES	= 24;

	/**
	 * @return how much of a building's outline its parts cover, 0..1: the share of points
	 *         on a grid over it, inside it, that are inside one of its parts or more
	 *         (parts stacked over each other count once)
	 */
	private static double covered(Mapped whole, List<Building> parts)
	{
		double minLat = Double.POSITIVE_INFINITY, maxLat = Double.NEGATIVE_INFINITY, minLon = Double.POSITIVE_INFINITY, maxLon = Double.NEGATIVE_INFINITY;
		for (double[][] ring : whole.outlines)
			for (double[] p : ring)
			{
				minLat = Math.min(minLat, p[0]);
				maxLat = Math.max(maxLat, p[0]);
				minLon = Math.min(minLon, p[1]);
				maxLon = Math.max(maxLon, p[1]);
			}
		List<Mapped> partShapes = new ArrayList<Mapped>();
		for (Building part : parts)
			partShapes.add(new Mapped(part.type, part.id, part.ownTags, part.outlines, part.inner));
		int in = 0, covered = 0;
		for (int i = 0; i < COVER_SAMPLES; i++)
			for (int j = 0; j < COVER_SAMPLES; j++)
			{
				double[] p = { minLat + (maxLat - minLat) * (i + 0.5) / COVER_SAMPLES, minLon + (maxLon - minLon) * (j + 0.5) / COVER_SAMPLES };
				if (!inside(whole, p))
					continue;
				in++;
				for (Mapped part : partShapes)
					if (inside(part, p) || nearEdge(part, p, HOLD_SLACK))
					{
						covered++;
						break;
					}
			}
		return in == 0 ? 0 : (double) covered / in;
	}

	/** how close two lines' ends must be to be the same point, degrees (about 1 cm) */
	private static final double	SAME_POINT	= 1e-7;

	/**
	 * Joins lines whose ends meet into rings, as a multipolygon's ways make its
	 * outlines: each line is added to a chain at whichever of the chain's ends it meets,
	 * turned round when it has to be, until the chain closes or nothing more meets it.
	 *
	 * @param lines [line][point][0 lat, 1 lon], in any order and direction
	 * @return the rings, closed (first point repeated at the end), and any chains that
	 *         couldn't be closed, as lines, in the order they were started
	 */
	static List<double[][]> joinRings(List<double[][]> lines)
	{
		List<double[][]> left = new ArrayList<double[][]>(lines);
		List<double[][]> rings = new ArrayList<double[][]>();
		while (!left.isEmpty())
		{
			List<double[]> chain = new ArrayList<double[]>(java.util.Arrays.asList(left.remove(0)));
			boolean grew = true;
			while (grew && !samePoint(chain.get(0), chain.get(chain.size() - 1)))
			{
				grew = false;
				for (int i = 0; i < left.size() && !grew; i++)
				{
					double[][] line = left.get(i);
					double[] first = line[0], last = line[line.length - 1];
					double[] start = chain.get(0), end = chain.get(chain.size() - 1);
					List<double[]> points = java.util.Arrays.asList(line);
					if (samePoint(end, first))
						chain.addAll(points.subList(1, points.size()));
					else if (samePoint(end, last))
					{
						List<double[]> turned = new ArrayList<double[]>(points);
						java.util.Collections.reverse(turned);
						chain.addAll(turned.subList(1, turned.size()));
					}
					else if (samePoint(start, last))
						chain.addAll(0, points.subList(0, points.size() - 1));
					else if (samePoint(start, first))
					{
						List<double[]> turned = new ArrayList<double[]>(points);
						java.util.Collections.reverse(turned);
						chain.addAll(0, turned.subList(0, turned.size() - 1));
					}
					else
						continue;
					left.remove(i);
					grew = true;
				}
			}
			rings.add(chain.toArray(new double[0][]));
		}
		return rings;
	}

	/** @return whether two points (lat, lon) are the same, within SAME_POINT */
	private static boolean samePoint(double[] a, double[] b)
	{
		return Math.abs(a[0] - b[0]) <= SAME_POINT && Math.abs(a[1] - b[1]) <= SAME_POINT;
	}

	/**
	 * Adds a line of an Overpass answer's geometry (points with lat and lon) to the
	 * outlines, when it has two points or more.
	 *
	 * @return whether it was added
	 */
	static boolean addLine(List<double[][]> outlines, List<Object> geometry)
	{
		List<double[]> points = new ArrayList<double[]>();
		for (Object point : geometry)
		{
			double lat = Json.number(point, "lat"), lon = Json.number(point, "lon");
			if (!Double.isNaN(lat) && !Double.isNaN(lon))
				points.add(new double[] { lat, lon });
		}
		if (points.size() < 2)
			return false;
		outlines.add(points.toArray(new double[0][]));
		return true;
	}

	/** @return a building's height tag (meters, or feet), m; NaN when there's none, or it isn't one */
	static double buildingMeters(String tag)
	{
		if (tag == null)
			return Double.NaN;
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*([0-9]+(?:[.,][0-9]+)?)\\s*(m|ft|'|feet)?\\s*$").matcher(tag.toLowerCase(Locale.ROOT));
		if (!m.find())
			return Double.NaN;
		double v = Double.parseDouble(m.group(1).replace(',', '.'));
		if ("ft".equals(m.group(2)) || "'".equals(m.group(2)) || "feet".equals(m.group(2)))
			v *= 0.3048;
		return v >= 0 && v < 1000 ? v : Double.NaN;
	}

	/** @return a tag's text without spaces around it, null when there's none or it's empty */
	private static String trimmed(String tag)
	{
		return tag == null || tag.trim().isEmpty() ? null : tag.trim();
	}

	/** @return an angle tag in degrees (a number, maybe with a degree sign or "deg"), NaN when there's none or it's beyond 0..most */
	static double degrees(String tag, double most)
	{
		if (tag == null)
			return Double.NaN;
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*(-?[0-9]+(?:[.,][0-9]+)?)\\s*(\u00b0|deg)?\\s*$").matcher(tag.toLowerCase(Locale.ROOT));
		if (!m.find())
			return Double.NaN;
		double v = Double.parseDouble(m.group(1).replace(',', '.'));
		return v >= 0 && v <= most ? v : Double.NaN;
	}

	/** the compass points, from north clockwise, each 22.5 degrees on from the one before */
	private static final String[]	COMPASS	= { "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW" };

	/** @return a direction tag (degrees, or a compass point: N, NNE...) in degrees clockwise from north, 0..360; NaN when there's none or it isn't one */
	static double direction(String tag)
	{
		if (tag == null)
			return Double.NaN;
		String text = tag.trim().toUpperCase(Locale.ROOT);
		for (int i = 0; i < COMPASS.length; i++)
			if (COMPASS[i].equals(text))
				return i * 22.5;
		double v = degrees(tag, Double.MAX_VALUE);
		if (Double.isNaN(v) && tag.trim().startsWith("-"))
			v = -degrees(tag.trim().substring(1), Double.MAX_VALUE);
		if (Double.isNaN(v) || Double.isInfinite(v))
			return Double.NaN;
		v %= 360;
		return v < 0 ? v + 360 : v;
	}

	/** @return a number of levels, NaN when there's none, or it isn't one */
	static double levels(String tag)
	{
		if (tag == null)
			return Double.NaN;
		try
		{
			double v = Double.parseDouble(tag.trim().replace(',', '.'));
			return v >= 0 && v < 300 ? v : Double.NaN;
		}
		catch (NumberFormatException e)
		{
			return Double.NaN;
		}
	}

	/** @return the barriers in an Overpass answer (out geom) */
	public static List<Barrier> parse(String json) throws IOException
	{
		return parse(json, null);
	}

	/**
	 * @param types your barrier types (BarrierTypes): a way you've given a kind is that
	 *        kind, an area tagged with nothing saying what it is (UnknownArea) you've
	 *        given one a barrier drawn as an area, and one you've said isn't a barrier
	 *        left out; null for none
	 * @return the barriers in an Overpass answer (out geom)
	 */
	public static List<Barrier> parse(String json, BarrierTypes types) throws IOException
	{
		Object root = Json.parse(json);
		List<Barrier> barriers = new ArrayList<Barrier>();
		for (Object element : Json.array(root, "elements"))
		{
			if (!"way".equals(Json.string(element, "type")))
				continue;
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null)
				continue;
			long id = (long) Json.number(element, "id");
			String yours = types == null ? null : types.kind(id);
			if (BarrierTypes.NONE.equals(yours))
				continue;
			String value = Json.string(tags, "barrier");
			// (an unknown area you've given a kind: that barrier, drawn as an area)
			boolean unknown = yours != null && value == null && Raceways.untaggedArea(tags);
			if (!unknown && (value == null || !value.matches(VALUES)))
				continue;
			List<Object> geometry = Json.array(element, "geometry");
			if (geometry.size() < 2)
				continue;
			double[] lat = new double[geometry.size()], lon = new double[geometry.size()];
			for (int i = 0; i < lat.length; i++)
			{
				lat[i] = Json.number(geometry.get(i), "lat");
				lon[i] = Json.number(geometry.get(i), "lon");
			}
			String kind = unknown ? yours : kind(value, Json.string(tags, "wall"), Json.string(tags, "material"), Json.string(tags, "fence_type"));
			if (!unknown && tyreNamed(value, kind, tags))
				kind = TYRE_WALL;
			String soft = unknown ? null : softKind(value, kind, tags);
			if (soft != null)
				kind = soft;
			if (yours != null)
				kind = yours;
			double width = height(Json.string(tags, "width"));
			// a tire wall drawn as an area with no width given: as wide as its footprint is on average
			if (TYRE_WALL.equals(kind) && Double.isNaN(width) && lat.length >= 4 && lat[0] == lat[lat.length - 1] && lon[0] == lon[lon.length - 1])
				width = meanWidth(lat, lon);
			Barrier barrier = new Barrier(id, profile(kind).style, kind, height(Json.string(tags, "height")), width, lat, lon);
			barrier.footprint = lat.length >= 4 && lat[0] == lat[lat.length - 1] && lon[0] == lon[lon.length - 1]
				&& ("yes".equals(Json.string(tags, "area")) || TYRE_WALL.equals(kind));
			barrier.yours = yours != null;
			for (Map.Entry<String, Object> tag : tags.entrySet())
				if (tag.getValue() != null)
					barrier.tags.put(tag.getKey(), String.valueOf(tag.getValue()));
			barriers.add(barrier);
		}
		return barriers;
	}

	/** the leisure values of a venue's outline: the circuit's grounds */
	static final String	VENUE	= "sports_centre|stadium";

	/** a venue's outline (leisure=sports_centre, leisure=stadium): its rings, and what OpenStreetMap has on it */
	public static final class Venue
	{
		public final String				type;
		public final long				id;
		/** [ring][point][0 lat, 1 lon], closed: a way's one ring, a multipolygon's outer rings and then its inner ones */
		public final List<double[][]>	rings	= new ArrayList<double[][]>();
		/** whether each ring is a multipolygon's inner one (a hole) */
		public final List<Boolean>		inner	= new ArrayList<Boolean>();
		public final Map<String, String>	tags	= new java.util.LinkedHashMap<String, String>();

		Venue(String type, long id)
		{
			this.type = type;
			this.id = id;
		}

		/** @return its name, else null */
		public String name()
		{
			return tags.get("name");
		}

		/** @return whether it's tagged a motor sport's (sport=motor, or one of several with motor) */
		public boolean motor()
		{
			String sport = tags.get("sport");
			return sport != null && java.util.Arrays.asList(sport.split("\\s*;\\s*")).contains("motor");
		}
	}

	/**
	 * @return the venues' outlines in an Overpass answer (out geom): leisure=sports_centre
	 *         and leisure=stadium, ways and multipolygons (their ways joined into rings);
	 *         every one the download has (the circuit's, and any others nearby)
	 */
	public static List<Venue> parseVenues(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<Venue> venues = new ArrayList<Venue>();
		for (Object element : Json.array(root, "elements"))
		{
			String type = Json.string(element, "type");
			Map<String, Object> tags = Json.object(element, "tags");
			String leisure = tags == null ? null : Json.string(tags, "leisure");
			if (leisure == null || !leisure.matches(VENUE) || !("way".equals(type) || "relation".equals(type)))
				continue;
			Venue venue = new Venue(type, (long) Json.number(element, "id"));
			copyTags(venue.tags, tags);
			if ("way".equals(type))
			{
				List<double[][]> line = new ArrayList<double[][]>();
				if (addLine(line, Json.array(element, "geometry")) && closed(line.get(0)))
				{
					venue.rings.add(line.get(0));
					venue.inner.add(false);
				}
			}
			else
			{
				List<double[][]> outer = new ArrayList<double[][]>(), inside = new ArrayList<double[][]>();
				for (Object member : Json.array(element, "members"))
					if ("way".equals(Json.string(member, "type")))
						addLine("inner".equals(Json.string(member, "role")) ? inside : outer, Json.array(member, "geometry"));
				for (int k = 0; k < 2; k++)
					for (double[][] ring : joinRings(k == 0 ? outer : inside))
						if (closed(ring))
						{
							venue.rings.add(ring);
							venue.inner.add(k == 1);
						}
			}
			if (!venue.rings.isEmpty())
				venues.add(venue);
		}
		return venues;
	}

	/**
	 * A steep slope OpenStreetMap maps as a line: an embankment (man_made=embankment, an
	 * artificial one) or a cliff (natural=cliff), its lower side on the right of the way's
	 * direction; or a cliff mapped as an area (its rock face: a closed way with area=yes)
	 */
	public static final class Slope
	{
		/** OpenStreetMap's way id */
		public final long			id;
		/** "embankment" or "cliff" */
		public final String			kind;
		/** whether it's a cliff's area (area=yes, closed), with no lower side */
		public final boolean		area;
		/** its points, latitude and longitude in degrees: [point][0 lat, 1 lon] */
		public final double[][]		points;
		/** m, NaN when OpenStreetMap doesn't say (its height tag) */
		public final double			height;
		/** what OpenStreetMap has on it */
		public final Map<String, String>	tags	= new java.util.TreeMap<String, String>();

		Slope(long id, String kind, boolean area, double[][] points, double height)
		{
			this.id = id;
			this.kind = kind;
			this.area = area;
			this.points = points;
			this.height = height;
		}
	}

	/**
	 * a tunnel or a bridge near the raceways: any way with tunnel=* or bridge=* (not
	 * "no"), a road, a path, a railway or a stream. The barriers over a tunnel or along
	 * a bridge get the structure's heights, not the ground's under it (OverStructures)
	 */
	public static final class Structure
	{
		/** OpenStreetMap's way id */
		public final long			id;
		/** whether it's a tunnel; else a bridge */
		public final boolean		tunnel;
		/** whether it's mapped as an area (area=yes, a closed way): its outline, not its line */
		public final boolean		area;
		/** its points, latitude and longitude in degrees: [point][0 lat, 1 lon] */
		public final double[][]		points;
		/** what OpenStreetMap has on it */
		public final Map<String, String>	tags	= new java.util.TreeMap<String, String>();

		Structure(long id, boolean tunnel, boolean area, double[][] points)
		{
			this.id = id;
			this.tunnel = tunnel;
			this.area = area;
			this.points = points;
		}
	}

	/** @return the tunnels and bridges in an Overpass answer (out geom): see Structure */
	public static List<Structure> parseStructures(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<Structure> structures = new ArrayList<Structure>();
		for (Object element : Json.array(root, "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !"way".equals(Json.string(element, "type")))
				continue;
			String tunnel = Json.string(tags, "tunnel"), bridge = Json.string(tags, "bridge");
			boolean isTunnel = tunnel != null && !"no".equals(tunnel), isBridge = bridge != null && !"no".equals(bridge);
			if (!isTunnel && !isBridge)
				continue;
			List<double[][]> line = new ArrayList<double[][]>();
			List<Object> geometry = Json.array(element, "geometry");
			if (geometry == null || !addLine(line, geometry))
				continue;
			boolean area = "yes".equals(Json.string(tags, "area")) && closed(line.get(0));
			Structure structure = new Structure((long) Json.number(element, "id"), isTunnel, area, line.get(0));
			copyTags(structure.tags, tags);
			structures.add(structure);
		}
		return structures;
	}

	/**
	 * An area tagged with nothing saying what it is (area=yes and at most a name or
	 * notes, Raceways.untaggedArea), downloaded near the raceways: a barrier missing its
	 * barrier tag (Suzuka's tire walls), or grass, gravel, a pad... Shown only (the
	 * 2D view's Show unknown areas).
	 */
	public static final class UnknownArea
	{
		public final long					id;
		/** its outline, closed: [point][0 lat, 1 lon] */
		public final double[][]				points;
		public final Map<String, String>	tags	= new java.util.TreeMap<String, String>();
		/** whether you've said it isn't a barrier (BarrierTypes.NONE): shown faint */
		public boolean						notBarrier;

		UnknownArea(long id, double[][] points)
		{
			this.id = id;
			this.points = points;
		}
	}

	/** @return the areas in an Overpass answer (out geom) tagged with nothing saying what they are: see UnknownArea */
	public static List<UnknownArea> parseUnknownAreas(String json) throws IOException
	{
		return parseUnknownAreas(json, null);
	}

	/**
	 * @param types your barrier types: an area you've given a barrier's kind is that
	 *        barrier (parse), not one of these; one you've said isn't a barrier is, noted
	 *        so (notBarrier); null for none
	 * @return the areas in an Overpass answer (out geom) tagged with nothing saying what they are: see UnknownArea
	 */
	public static List<UnknownArea> parseUnknownAreas(String json, BarrierTypes types) throws IOException
	{
		Object root = Json.parse(json);
		List<UnknownArea> areas = new ArrayList<UnknownArea>();
		for (Object element : Json.array(root, "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			if (!"way".equals(Json.string(element, "type")) || !Raceways.untaggedArea(tags))
				continue;
			List<Object> geometry = Json.array(element, "geometry");
			if (geometry == null || geometry.size() < 4)
				continue;
			double[][] points = new double[geometry.size()][];
			for (int i = 0; i < points.length; i++)
				points[i] = new double[] { Json.number(geometry.get(i), "lat"), Json.number(geometry.get(i), "lon") };
			if (!closed(points))
				continue;
			long id = (long) Json.number(element, "id");
			String yours = types == null ? null : types.kind(id);
			if (yours != null && !BarrierTypes.NONE.equals(yours))
				continue;
			UnknownArea area = new UnknownArea(id, points);
			area.notBarrier = yours != null;
			for (Map.Entry<String, Object> tag : tags.entrySet())
				if (tag.getValue() != null)
					area.tags.put(tag.getKey(), String.valueOf(tag.getValue()));
			areas.add(area);
		}
		return areas;
	}

	/** @return the embankments and cliffs in an Overpass answer (out geom): see Slope */
	public static List<Slope> parseSlopes(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<Slope> slopes = new ArrayList<Slope>();
		for (Object element : Json.array(root, "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !"way".equals(Json.string(element, "type")))
				continue;
			String kind = "embankment".equals(Json.string(tags, "man_made")) ? "embankment" : "cliff".equals(Json.string(tags, "natural")) ? "cliff" : null;
			if (kind == null)
				continue;
			List<double[][]> line = new ArrayList<double[][]>();
			List<Object> geometry = Json.array(element, "geometry");
			if (geometry == null || !addLine(line, geometry))
				continue;
			boolean area = "cliff".equals(kind) && "yes".equals(Json.string(tags, "area")) && closed(line.get(0));
			Slope slope = new Slope((long) Json.number(element, "id"), kind, area, line.get(0), height(Json.string(tags, "height")));
			copyTags(slope.tags, tags);
			slopes.add(slope);
		}
		return slopes;
	}

	/** a marshal post: where it is (an outline's middle), and its number or name, null for neither */
	public static final class MarshalPost
	{
		public final double	lat, lon;
		public final String	label;

		public MarshalPost(double lat, double lon, String label)
		{
			this.lat = lat;
			this.lon = lon;
			this.label = label;
		}
	}

	/** @return the marshal posts in an Overpass answer (out geom): motorsport=marshal_post, a point or an outline */
	public static List<MarshalPost> parseMarshalPosts(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<MarshalPost> posts = new ArrayList<MarshalPost>();
		for (Object element : Json.array(root, "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !"marshal_post".equals(Json.string(tags, "motorsport")))
				continue;
			double lat = Double.NaN, lon = Double.NaN;
			String type = Json.string(element, "type");
			if ("node".equals(type))
			{
				lat = Json.number(element, "lat");
				lon = Json.number(element, "lon");
			}
			else if ("way".equals(type))
			{
				List<Object> geometry = Json.array(element, "geometry");
				// a closed outline's first point is its last: once
				int n = geometry.size() > 2 && Json.number(geometry.get(0), "lat") == Json.number(geometry.get(geometry.size() - 1), "lat")
					&& Json.number(geometry.get(0), "lon") == Json.number(geometry.get(geometry.size() - 1), "lon") ? geometry.size() - 1 : geometry.size();
				double sumLat = 0, sumLon = 0;
				for (int i = 0; i < n; i++)
				{
					sumLat += Json.number(geometry.get(i), "lat");
					sumLon += Json.number(geometry.get(i), "lon");
				}
				if (n > 0)
				{
					lat = sumLat / n;
					lon = sumLon / n;
				}
			}
			if (Double.isNaN(lat) || Double.isNaN(lon))
				continue;
			String label = Json.string(tags, "ref");
			if (label == null)
				label = Json.string(tags, "name");
			posts.add(new MarshalPost(lat, lon, label));
		}
		return posts;
	}

	/** the landuse, natural and landcover values whose areas give the ground's surface (surface) */
	static final String	LANDUSE		= "grass|meadow|village_green|recreation_ground";
	static final String	NATURAL		= "grassland|sand|beach|scree|bare_rock|shingle|scrub";
	static final String	LANDCOVER	= "grass|gravel|sand";

	/**
	 * An area of ground with a surface the games have (grass, sand, gravel,
	 * asphalt, concrete or dirt): a closed way, or a multipolygon's member ways
	 * (its outer and inner rings, in pieces as OpenStreetMap has them)
	 */
	public static final class SurfaceArea
	{
		/** OpenStreetMap's way or relation id */
		public final long			id;
		/** the game's surface for it */
		public final String			surface;
		/** its ways: their latitudes and longitudes */
		public final List<double[]>	lat	= new ArrayList<double[]>(), lon = new ArrayList<double[]>();
		/** whether it's an OpenStreetMap relation (a multipolygon), else a way */
		public boolean				relation;
		/** its tags, as OpenStreetMap has them */
		public final Map<String, String>	tags	= new java.util.TreeMap<String, String>();
		/** the color its surface is painted (surface:colour, else colour), as OpenStreetMap has it; null for none */
		public String				colour;

		/**
		 * @param has whether the game has a surface
		 * @return the games' surface for it: asphalt painted its colour (paintedAsphalt)
		 *         when it's asphalt painted (a raceway's red strip, area:highway=raceway,
		 *         surface:colour=red, say) and the game has that, else its surface
		 */
		public String gameSurface(java.util.function.Predicate<String> has)
		{
			return paintedAsphalt(surface, colour, has);
		}

		SurfaceArea(long id, String surface)
		{
			this.id = id;
			this.surface = surface;
		}
	}

	/**
	 * @return the game's surface for an area with OpenStreetMap's tags: its surface
	 *         tag first, then what the area is (grass, sand, a raceway's road);
	 *         null for none the games have
	 */
	public static String surface(Map<String, Object> tags)
	{
		String surface = Json.string(tags, "surface");
		if (surface != null)
			switch (surface)
			{
			case "asphalt":
			case "tarmac":
			case "paved":
			case "chipseal":
				return "asphalt";
			case "concrete":
			case "concrete:plates":
			case "concrete:lanes":
				return "concrete";
			case "gravel":
			case "fine_gravel":
			case "pebblestone":
			case "rock":
				return "gravel";
			case "sand":
				return "sand";
			case "grass":
			case "artificial_turf":
			case "grass_paver":
				return "grass";
			case "dirt":
			case "ground":
			case "earth":
			case "compacted":
			case "mud":
				return "dirt";
			default:
				break;
			}
		String value = Json.string(tags, "landuse");
		if (value != null && value.matches(LANDUSE))
			return "grass";
		value = Json.string(tags, "natural");
		if ("grassland".equals(value))
			return "grass";
		if ("sand".equals(value) || "beach".equals(value))
			return "sand";
		if ("scree".equals(value) || "bare_rock".equals(value) || "shingle".equals(value))
			return "gravel";
		// (bushes: the game has no surface for them, grass the nearest)
		if ("scrub".equals(value))
			return "grass";
		value = Json.string(tags, "landcover");
		if (value != null && value.matches(LANDCOVER))
			return value;
		if ("raceway".equals(Json.string(tags, "area:highway")))
			return "asphalt";
		return null;
	}

	/** @return the areas with a surface the games have in an Overpass answer (out geom) */
	public static List<SurfaceArea> parseSurfaces(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<SurfaceArea> areas = new ArrayList<SurfaceArea>();
		for (Object element : Json.array(root, "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || tags.containsKey("barrier") || tags.containsKey("raceway") || tags.containsKey("motorsport"))
				continue;
			// a venue's outline (parseVenues) is the grounds, not a surface
			String leisure = Json.string(tags, "leisure");
			if (leisure != null && leisure.matches(VENUE))
				continue;
			// a road or path (a service road, a footway: downloaded to be shown) is a
			// line, closed or not, unless it's said to be an area
			if (tags.containsKey("highway") && !"yes".equals(Json.string(tags, "area")))
				continue;
			// a car park (downloaded with the areas round the pits) gives no side its
			// surface, unless it's an area with a surface the download had before
			if ("parking".equals(Json.string(tags, "amenity")) && !"yes".equals(Json.string(tags, "area")) && !tags.containsKey("area:highway"))
				continue;
			String surface = surface(tags);
			if (surface == null)
				continue;
			SurfaceArea area = new SurfaceArea((long) Json.number(element, "id"), surface);
			copyTags(area.tags, tags);
			area.colour = colourTag(tags);
			String type = Json.string(element, "type");
			area.relation = "relation".equals(type);
			if ("way".equals(type))
			{
				// an area: its way closed
				List<Object> geometry = Json.array(element, "geometry");
				if (geometry == null || geometry.size() < 4 || "no".equals(Json.string(tags, "area")))
					continue;
				addWay(area, geometry);
				double[] la = area.lat.get(0), lo = area.lon.get(0);
				if (la[0] != la[la.length - 1] || lo[0] != lo[lo.length - 1])
					continue;
			}
			else if ("relation".equals(type) && ("multipolygon".equals(Json.string(tags, "type"))
				|| tags.containsKey("area:highway")))
			{
				List<Object> members = Json.array(element, "members");
				if (members != null)
					for (Object member : members)
						if ("way".equals(Json.string(member, "type")))
							addWay(area, Json.array(member, "geometry"));
			}
			if (!area.lat.isEmpty())
				areas.add(area);
		}
		return areas;
	}






	/** the highway= values of the service roads and paths downloaded (shown between the road and the barriers) */
	static final String	SERVICE_WAYS	= "service|track|footway|path|cycleway|bridleway|pedestrian|steps";
	/** how far from the raceways' center lines they're downloaded, m */
	static final int	SERVICE_REACH	= 200;
	/** how far from the raceways the tunnels and bridges are downloaded, m (see parseStructures) */
	static final int	STRUCTURE_REACH	= 60;
	/** the kinds of advertising downloaded with the buildings (see Poles) */
	static final String	ADVERTISING		= "billboard|board|column|poster_box|screen";

	/** a service road or path: what it is (highway=) and its points; only shown, not part of the track */
	public static final class ServiceWay
	{
		/** OpenStreetMap way id */
		public final long		id;
		/** its highway= value: service, footway, path... */
		public final String		highway;
		public final double[]	lat, lon;
		/** what OpenStreetMap has on it */
		public final Map<String, String>	tags	= new java.util.LinkedHashMap<String, String>();

		ServiceWay(long id, String highway, double[] lat, double[] lon)
		{
			this.id = id;
			this.highway = highway;
			this.lat = lat;
			this.lon = lon;
		}

		/** @return whether it's a road (service, track) rather than a path */
		public boolean isRoad()
		{
			return "service".equals(highway) || "track".equals(highway);
		}
	}

	/** @return the service roads and paths in an Overpass answer */
	public static List<ServiceWay> parseServiceWays(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<ServiceWay> ways = new ArrayList<ServiceWay>();
		for (Object element : Json.array(root, "elements"))
		{
			if (!"way".equals(Json.string(element, "type")))
				continue;
			Map<String, Object> tags = Json.object(element, "tags");
			String highway = tags == null ? null : Json.string(tags, "highway");
			if (highway == null || !highway.matches(SERVICE_WAYS))
				continue;
			List<Object> geometry = Json.array(element, "geometry");
			if (geometry == null || geometry.size() < 2)
				continue;
			double[] lat = new double[geometry.size()], lon = new double[geometry.size()];
			for (int i = 0; i < lat.length; i++)
			{
				lat[i] = Json.number(geometry.get(i), "lat");
				lon[i] = Json.number(geometry.get(i), "lon");
			}
			ServiceWay way = new ServiceWay((long) Json.number(element, "id"), highway, lat, lon);
			copyTags(way.tags, tags);
			ways.add(way);
		}
		return ways;
	}

	/** a line painted on the ground (motorsport=marking): a pit lane's lines, a grid box, the start line */
	public static final class Marking
	{
		/** OpenStreetMap way id */
		public final long		id;
		/** its colour= value as mapped (a name or #rrggbb), null for none */
		public final String		colour;
		/** whether it's chequered (stroke=chequered) */
		public final boolean	chequered;
		public final double[]	lat, lon;
		/** its tags, as OpenStreetMap has them */
		public final Map<String, String>	tags	= new java.util.TreeMap<String, String>();

		Marking(long id, String colour, boolean chequered, double[] lat, double[] lon)
		{
			this.id = id;
			this.colour = colour;
			this.chequered = chequered;
			this.lat = lat;
			this.lon = lon;
		}

		/** @return whether it's a ring (its first and last points the same): drawn as an outline */
		public boolean isClosed()
		{
			int n = lat.length;
			return n > 3 && lat[0] == lat[n - 1] && lon[0] == lon[n - 1];
		}
	}

	/** @return the markings (motorsport=marking ways) in an Overpass answer */
	public static List<Marking> parseMarkings(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<Marking> markings = new ArrayList<Marking>();
		for (Object element : Json.array(root, "elements"))
		{
			if (!"way".equals(Json.string(element, "type")))
				continue;
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !"marking".equals(Json.string(tags, "motorsport")))
				continue;
			List<Object> geometry = Json.array(element, "geometry");
			if (geometry == null || geometry.size() < 2)
				continue;
			double[] lat = new double[geometry.size()], lon = new double[geometry.size()];
			for (int i = 0; i < lat.length; i++)
			{
				lat[i] = Json.number(geometry.get(i), "lat");
				lon[i] = Json.number(geometry.get(i), "lon");
			}
			Marking marking = new Marking((long) Json.number(element, "id"), Json.string(tags, "colour"), "chequered".equals(Json.string(tags, "stroke")), lat, lon);
			copyTags(marking.tags, tags);
			markings.add(marking);
		}
		return markings;
	}

	/** the raceway= and motorsport= values a pit lane is mapped with */
	static final String	PIT_LANE	= "pitlane|pit_lane";

	/**
	 * the names of the raceway ways (highway=raceway) that are pit roads: the pit
	 * lane, its entry and exit (as Raceways.DEFAULT_EXCLUDE leaves them out of the
	 * circuit), case ignored. Overpass's regular expressions have no \b, so a word
	 * is a run of letters.
	 */
	static final String	PIT_ROAD_NAME	= "(^|[^a-z])pits?[ -]?(lane|road|exit|entry|in|out|straat)([^a-z]|$)|boxengasse|voie des stands|corsia (dei )?box|calle de boxes";

	/**
	 * a pit lane as OpenStreetMap maps it: its outline (an area) or its line, each
	 * way's points; or a pit road (a raceway way named as the pit lane, its entry or
	 * its exit), its line. They're shown, not part of the track.
	 */
	public static final class PitLane
	{
		/** OpenStreetMap way or relation id */
		public final long			id;
		/** its name, or null */
		public String				name;
		/** whether it's a raceway way named as a pit road, not tagged as a pit lane */
		public boolean				road;
		/** its ways' points (a multipolygon's members come in pieces) */
		public final List<double[]>	lat	= new ArrayList<double[]>(), lon = new ArrayList<double[]>();
		/** whether it's an area (a closed way, or a multipolygon), not a line */
		public final boolean		area;
		/** whether it's an OpenStreetMap relation (a multipolygon), else a way */
		public boolean				relation;
		/** its tags, as OpenStreetMap has them */
		public final Map<String, String>	tags	= new java.util.TreeMap<String, String>();

		PitLane(long id, boolean area)
		{
			this.id = id;
			this.area = area;
		}
	}

	/** @return whether a raceway way's name is a pit road's (the pit lane, its entry or exit) */
	public static boolean isPitRoadName(String name)
	{
		return name != null && java.util.regex.Pattern.compile(PIT_ROAD_NAME, java.util.regex.Pattern.CASE_INSENSITIVE).matcher(name).find();
	}

	/**
	 * @return the pit lanes (raceway=pitlane and the like: outlines and lines) and
	 *         the pit roads (raceway ways named as the pit lane, its entry or exit:
	 *         lines) in an Overpass answer
	 */
	public static List<PitLane> parsePitLanes(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<PitLane> lanes = new ArrayList<PitLane>();
		for (Object element : Json.array(root, "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null)
				continue;
			String raceway = Json.string(tags, "raceway"), motorsport = Json.string(tags, "motorsport");
			boolean tagged = raceway != null && raceway.matches(PIT_LANE) || motorsport != null && motorsport.matches(PIT_LANE);
			boolean road = !tagged && "raceway".equals(Json.string(tags, "highway")) && isPitRoadName(Json.string(tags, "name"));
			if (!tagged && !road)
				continue;
			String type = Json.string(element, "type");
			long id = (long) Json.number(element, "id");
			if ("way".equals(type))
			{
				List<Object> geometry = Json.array(element, "geometry");
				if (geometry == null || geometry.size() < 2)
					continue;
				Object first = geometry.get(0), last = geometry.get(geometry.size() - 1);
				// a raceway way is a line, even closed (a loop)
				boolean closed = !road && !"raceway".equals(Json.string(tags, "highway")) && geometry.size() >= 4
					&& Json.number(first, "lat") == Json.number(last, "lat") && Json.number(first, "lon") == Json.number(last, "lon")
					&& !"no".equals(Json.string(tags, "area"));
				PitLane lane = new PitLane(id, closed);
				copyTags(lane.tags, tags);
				lane.name = Json.string(tags, "name");
				lane.road = road;
				addWay(lane, geometry);
				lanes.add(lane);
			}
			else if ("relation".equals(type))
			{
				PitLane lane = new PitLane(id, true);
				copyTags(lane.tags, tags);
				lane.relation = true;
				lane.name = Json.string(tags, "name");
				List<Object> members = Json.array(element, "members");
				if (members != null)
					for (Object member : members)
						if ("way".equals(Json.string(member, "type")))
							addWay(lane, Json.array(member, "geometry"));
				if (!lane.lat.isEmpty())
					lanes.add(lane);
			}
		}
		// a pit road's outline: a raceway area (area:highway=raceway) round at least
		// half of a pit road's points, as OpenStreetMap often maps the pit lane's area
		// without saying it's the pit lane's (Circuit of the Americas)
		List<PitLane> roads = new ArrayList<PitLane>();
		for (PitLane lane : lanes)
			if (lane.road)
				roads.add(lane);
		if (!roads.isEmpty())
			for (Object element : Json.array(root, "elements"))
			{
				Map<String, Object> tags = Json.object(element, "tags");
				if (tags == null || !"raceway".equals(Json.string(tags, "area:highway")))
					continue;
				String raceway = Json.string(tags, "raceway"), motorsport = Json.string(tags, "motorsport");
				if (raceway != null && raceway.matches(PIT_LANE) || motorsport != null && motorsport.matches(PIT_LANE))
					continue; // already a pit lane
				PitLane outline = new PitLane((long) Json.number(element, "id"), true);
				copyTags(outline.tags, tags);
				String type = Json.string(element, "type");
				outline.relation = "relation".equals(type);
				if ("way".equals(type))
				{
					List<Object> geometry = Json.array(element, "geometry");
					if (geometry == null || geometry.size() < 4)
						continue;
					addWay(outline, geometry);
				}
				else if ("relation".equals(type))
				{
					List<Object> members = Json.array(element, "members");
					if (members != null)
						for (Object member : members)
							if ("way".equals(Json.string(member, "type")))
								addWay(outline, Json.array(member, "geometry"));
				}
				if (outline.lat.isEmpty())
					continue;
				for (PitLane road : roads)
				{
					int in = 0, all = 0;
					for (int w = 0; w < road.lat.size(); w++)
						for (int j = 0; j < road.lat.get(w).length; j++, all++)
							if (inside(outline, road.lat.get(w)[j], road.lon.get(w)[j]))
								in++;
					if (all > 0 && 2 * in >= all)
					{
						outline.name = road.name;
						outline.road = true;
						lanes.add(outline);
						break;
					}
				}
			}
		return lanes;
	}

	/** @return whether a point is inside an area: inside an odd number of its ways' edges (its outer rings, not its inner ones) */
	private static boolean inside(PitLane area, double lat, double lon)
	{
		boolean in = false;
		for (int w = 0; w < area.lat.size(); w++)
		{
			double[] la = area.lat.get(w), lo = area.lon.get(w);
			for (int i = 0; i + 1 < la.length; i++)
				if ((la[i] > lat) != (la[i + 1] > lat) && lon < lo[i] + (lat - la[i]) * (lo[i + 1] - lo[i]) / (la[i + 1] - la[i]))
					in = !in;
		}
		return in;
	}

	private static void addWay(PitLane lane, List<Object> geometry)
	{
		if (geometry == null || geometry.size() < 2)
			return;
		double[] lat = new double[geometry.size()], lon = new double[geometry.size()];
		for (int i = 0; i < lat.length; i++)
		{
			lat[i] = Json.number(geometry.get(i), "lat");
			lon[i] = Json.number(geometry.get(i), "lon");
		}
		lane.lat.add(lat);
		lane.lon.add(lon);
	}

	/**
	 * the paints the games' painted asphalt comes in: asphalt-red, asphalt-white
	 * and so on (data/tracks/surfaces.xml)
	 */
	public static final String[]	PAINTS	= { "red", "white", "blue", "green", "yellow", "orange", "grey" };

	/**
	 * @return the paint (PAINTS) an OpenStreetMap colour is nearest: a name the
	 *         paints have (gray and silver are grey), else by its hue, or by how
	 *         light it is when it has little colour (white, grey); null when it's
	 *         about as dark as asphalt (black, a dark grey), or isn't a colour
	 */
	public static String paint(String colour)
	{
		if (colour == null)
			return null;
		String name = colour.trim().toLowerCase(Locale.ROOT);
		for (String p : PAINTS)
			if (p.equals(name))
				return p;
		if ("gray".equals(name) || "silver".equals(name) || "light_grey".equals(name) || "lightgrey".equals(name))
			return "grey";
		java.awt.Color c = colour(colour);
		if (c == null)
			return null;
		float[] hsb = java.awt.Color.RGBtoHSB(c.getRed(), c.getGreen(), c.getBlue(), null);
		if (hsb[2] < 0.45f)
			return null;
		if (hsb[1] < 0.2f)
			return hsb[2] > 0.88f ? "white" : "grey";
		float hue = hsb[0] * 360;
		if (hue < 15 || hue >= 330)
			return "red";
		if (hue < 40)
			return "orange";
		if (hue < 70)
			return "yellow";
		if (hue < 170)
			return "green";
		return hue < 265 ? "blue" : "red";
	}

	/**
	 * @param has whether the game has a surface
	 * @return asphalt painted the colour (asphalt-red and the like: its paint) when
	 *         the surface is asphalt, it's painted, and the game has that surface;
	 *         else the surface as it is
	 */
	public static String paintedAsphalt(String surface, String colour, java.util.function.Predicate<String> has)
	{
		if (!"asphalt".equals(surface) || has == null)
			return surface;
		String paint = paint(colour);
		return paint != null && has.test("asphalt-" + paint) ? "asphalt-" + paint : surface;
	}

	/** Copies an element's tags as OpenStreetMap has them. */
	private static void copyTags(Map<String, String> to, Map<String, Object> tags)
	{
		for (Map.Entry<String, Object> tag : tags.entrySet())
			if (tag.getValue() != null)
				to.put(tag.getKey(), String.valueOf(tag.getValue()));
	}

	/** Keeps a run-off's tags as OpenStreetMap has them. */
	private static void runoffTags(Runoff runoff, Map<String, Object> tags)
	{
		for (Map.Entry<String, Object> tag : tags.entrySet())
			if (tag.getValue() != null)
				runoff.tags.put(tag.getKey(), String.valueOf(tag.getValue()));
	}

	/** @return paved run-off outlines in an Overpass answer; never returns kerbs */
	public static List<Runoff> parseRunoffs(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<Runoff> runoffs = new ArrayList<Runoff>();
		for (Object element : Json.array(root, "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !("run-off".equals(Json.string(tags, "motorsport"))
				|| "run-off".equals(Json.string(tags, "raceway"))))
				continue;
			String surface = surface(tags);
			if (surface == null)
				surface = "asphalt";
			if (!"asphalt".equals(surface) && !"concrete".equals(surface))
				;//continue;

			String type = Json.string(element, "type");
			if ("way".equals(type))
			{
				List<Object> geometry = Json.array(element, "geometry");
				if (geometry == null || geometry.size() < 4 || "no".equals(Json.string(tags, "area")))
					continue;
				double[] lat = new double[geometry.size()], lon = new double[geometry.size()];
				for (int i = 0; i < lat.length; i++)
				{
					lat[i] = Json.number(geometry.get(i), "lat");
					lon[i] = Json.number(geometry.get(i), "lon");
				}
				boolean closed = lat[0] == lat[lat.length - 1] && lon[0] == lon[lon.length - 1];
				if (closed)
				{
					Runoff runoff = new Runoff((long) Json.number(element, "id"), surface, true, lat, lon); runoff.surfaceTag = Json.string(tags, "surface");
					runoff.colour = colourTag(tags);
					runoffTags(runoff, tags);
					runoffs.add(runoff);
				}
			}
			else if ("relation".equals(type))
			{
				List<Object> members = Json.array(element, "members");
				if (members != null)
				{
					for (Object member : members)
					{
						if ("way".equals(Json.string(member, "type")))
						{
							List<Object> geometry = Json.array(member, "geometry");
							if (geometry == null || geometry.size() < 2)
								continue;
							double[] lat = new double[geometry.size()], lon = new double[geometry.size()];
							for (int i = 0; i < lat.length; i++)
							{
								lat[i] = Json.number(geometry.get(i), "lat");
								lon[i] = Json.number(geometry.get(i), "lon");
							}
							boolean closed = lat.length >= 4 && lat[0] == lat[lat.length - 1] && lon[0] == lon[lon.length - 1];
							Runoff runoff = new Runoff((long) Json.number(element, "id"), surface, closed, lat, lon); runoff.surfaceTag = Json.string(tags, "surface");
							runoff.colour = colourTag(tags);
							runoff.relation = true;
							runoffTags(runoff, tags);
							runoffs.add(runoff);
						}
					}
				}
			}
		}
		return runoffs;
	}

	private static void addWay(SurfaceArea area, List<Object> geometry)
	{
		if (geometry == null || geometry.size() < 2)
			return;
		double[] lat = new double[geometry.size()], lon = new double[geometry.size()];
		for (int i = 0; i < lat.length; i++)
		{
			lat[i] = Json.number(geometry.get(i), "lat");
			lon[i] = Json.number(geometry.get(i), "lon");
		}
		area.lat.add(lat);
		area.lon.add(lon);
	}

	/** @return the kerbs in an Overpass answer (out geom): raceway=kerb, motorsport=kerb and barrier=kerb, or curb */
	public static List<Kerb> parseKerbs(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<Kerb> kerbs = new ArrayList<Kerb>();
		for (Object element : Json.array(root, "elements"))
		{
			if (!"way".equals(Json.string(element, "type")))
				continue;
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !kerb(Json.string(tags, "raceway")) && !kerb(Json.string(tags, "motorsport")) && !kerb(Json.string(tags, "barrier")))
				continue;
			List<Object> geometry = Json.array(element, "geometry");
			if (geometry == null || geometry.size() < 2)
				continue;
			double[] lat = new double[geometry.size()], lon = new double[geometry.size()];
			for (int i = 0; i < lat.length; i++)
			{
				lat[i] = Json.number(geometry.get(i), "lat");
				lon[i] = Json.number(geometry.get(i), "lon");
			}
			boolean closed = lat.length >= 4 && lat[0] == lat[lat.length - 1] && lon[0] == lon[lon.length - 1];
			Kerb kerb = new Kerb((long) Json.number(element, "id"), closed && !"no".equals(Json.string(tags, "area")), height(Json.string(tags, "width")),
				lat, lon);
			for (Map.Entry<String, Object> tag : tags.entrySet())
				if (tag.getValue() != null)
					kerb.tags.put(tag.getKey(), String.valueOf(tag.getValue()));
			kerbs.add(kerb);
		}
		return kerbs;
	}

	/** @return whether a tag's value says kerb, in either spelling */
	private static boolean kerb(String value)
	{
		return "kerb".equals(value) || "curb".equals(value);
	}

	/** materials that make a fence solid, a wall rather than a fence */
	private static final String	SOLID	= "concrete|stone|brick|masonry|reinforced_concrete";
	/** fence types of bars or posts and rails about waist high */
	private static final String	RAILING	= "railing|handrail|pipe|bars";
	/** fence types of wire or rails on posts, lower than a mesh fence */
	private static final String	LOW		= "wire|barbed_wire|electric|split_rail|post_and_rail|pole|rope";
	/** fence types of panels or bars, about 2 m */
	private static final String	PANEL	= "panel|palisade|metal_bars";
	/** wall types of stone or brick */
	private static final String	STONE	= "dry_stone|stone|brick|flint|gabion|castle_wall";

	/** @return a closed ring's average width (2 x its area / its perimeter), m, to 0.1 m: a footprint's, say */
	static double meanWidth(double[] lat, double[] lon)
	{
		double ky = 6371000 * Math.PI / 180, kx = ky * Math.cos(Math.toRadians(lat[0]));
		double area = 0, perimeter = 0;
		for (int i = 1; i < lat.length; i++)
		{
			double x0 = (lon[i - 1] - lon[0]) * kx, y0 = (lat[i - 1] - lat[0]) * ky, x1 = (lon[i] - lon[0]) * kx, y1 = (lat[i] - lat[0]) * ky;
			area += x0 * y1 - x1 * y0;
			perimeter += Math.hypot(x1 - x0, y1 - y0);
		}
		return perimeter > 0 ? Math.round(Math.abs(area) / perimeter * 10) / 10.0 : Double.NaN;
	}

	/** a name that says it's a tire wall (English, Japanese, German, French, Portuguese, Italian, Spanish) */
	static final String	TYRE_NAME	= "(?i).*(tire|tyre|\u30bf\u30a4\u30e4|reifen|pneu|gomme|neum[a\u00e1]tico).*";

	/** a tire wall's kind (see kind) */
	public static final String	TYRE_WALL	= "tyre wall";

	/**
	 * the soft barriers' kinds (softKind): Tecpro (interlocking polyethylene blocks
	 * filled with foam, as in Formula 1 and karting), SAFER (steel tubes backed by foam
	 * on a concrete wall, the ovals' "soft walls"), and plastic barriers (hollow plastic
	 * segments filled with water, pinned together: temporary circuits')
	 */
	public static final String	TECPRO		= "tecpro barrier", SAFER = "safer barrier", PLASTIC = "plastic barrier";

	/** what a name, description, note or wall=* says a Tecpro, SAFER or plastic barrier is */
	static final java.util.regex.Pattern	TECPRO_TEXT		= java.util.regex.Pattern.compile("(?i).*tec[ -]?pro.*"),
		SAFER_TEXT = java.util.regex.Pattern.compile("(?i).*(\\bsafer\\b|soft[ _-]?wall|steel and foam).*"),
		PLASTIC_TEXT = java.util.regex.Pattern.compile("(?i).*(water[ _-]?filled|water[ _-]?barrier|wasser|plastic[ _-]?barrier|prolink|yodock).*");

	/**
	 * @return the soft barrier a barrier is (TECPRO, SAFER, PLASTIC), or null: what its
	 *         name, description, note or wall=* says (OpenStreetMap has no tags of their
	 *         own); or a Jersey barrier, wall or block of plastic (material=plastic): a
	 *         plastic barrier. Not a fence, a gate or a guard rail (NOT_BY_NAME), nor one
	 *         its tags make a tire wall.
	 */
	static String softKind(String barrier, String kind, Map<String, Object> tags)
	{
		if (barrier == null || barrier.matches(NOT_BY_NAME) || TYRE_WALL.equals(kind))
			return null;
		StringBuilder text = new StringBuilder();
		for (Map.Entry<String, Object> tag : tags.entrySet())
		{
			String key = tag.getKey();
			if (tag.getValue() != null && (key.equals("name") || key.startsWith("name:") || key.startsWith("description") || key.startsWith("note")
				|| key.equals("wall") || key.equals("barrier:type") || key.equals("crash_barrier")))
				text.append(tag.getValue()).append(' ');
		}
		String t = text.toString();
		if (TECPRO_TEXT.matcher(t).matches())
			return TECPRO;
		if (SAFER_TEXT.matcher(t).matches())
			return SAFER;
		if (PLASTIC_TEXT.matcher(t).matches())
			return PLASTIC;
		if ("plastic".equals(Json.string(tags, "material")) && barrier.matches("jersey_barrier|wall|block|yes"))
			return PLASTIC;
		return null;
	}

	/**
	 * the barriers a name can't make a tire wall: fences and gates, and guard rails
	 * (tires in a ring of guard rail are built as its guard rails, see kind)
	 */
	static final String	NOT_BY_NAME	= "fence|gate|guard_rail|crash_barrier|cable_barrier";

	/**
	 * @return whether a barrier whose tags don't make it a tire wall has a name saying
	 *         it is one (Suzuka's walls drawn as areas are named
	 *         \u30bf\u30a4\u30e4\u30d0\u30ea\u30a2, tire barrier, with no material): a tire
	 *         wall then, drawn as a line or an area. Not a fence, a gate or a guard rail
	 *         (NOT_BY_NAME). Any name tag counts (name, name:en, ...).
	 */
	static boolean tyreNamed(String barrier, String kind, Map<String, Object> tags)
	{
		if (barrier == null || barrier.matches(NOT_BY_NAME) || TYRE_WALL.equals(kind))
			return false;
		for (Map.Entry<String, Object> tag : tags.entrySet())
			if ((tag.getKey().equals("name") || tag.getKey().startsWith("name:")) && tag.getValue() != null
				&& String.valueOf(tag.getValue()).matches(TYRE_NAME))
				return true;
		return false;
	}

	/**
	 * @return the kind of barrier it is, in words, from its barrier, wall, material and
	 *         fence_type tags: tires a tire wall (TYRE_WALL); a fence of concrete or stone a solid
	 *         fence (built as a wall), one of railings or bars a railing, one of wire or
	 *         rails on posts a low fence, one of panels or metal bars a panel fence; a
	 *         jersey barrier or blocks a concrete barrier; a wall of stone or brick a
	 *         stone wall, a noise barrier or retaining wall as one; a gate drawn as a way
	 *         a gate (built as a fence); barrier=yes, saying no kind, a wall. A guard
	 *         rail with tires (material=tyres: tires in a ring of guard rail, Zandvoort's)
	 *         is its guard rail: drawn as a closed ring, its faces are both guard rails
	 *         (what's between them and the ring's ends aren't modeled yet).
	 */
	static String kind(String barrier, String wall, String material, String fenceType)
	{
		boolean guardRail = barrier.equals("guard_rail") || barrier.equals("crash_barrier");
		if (!guardRail && (barrier.equals("tyres") || barrier.equals("tires") || "tire_barrier".equals(wall) || "tyre_barrier".equals(wall)
			|| "tyres".equals(material) || "tires".equals(material)))
			return TYRE_WALL;
		switch (barrier)
		{
		case "guard_rail":
		case "crash_barrier":
			return "guard rail";
		case "cable_barrier":
			return "cable barrier";
		case "jersey_barrier":
		case "block":
			return "concrete barrier";
		case "retaining_wall":
			return "retaining wall";
		case "gate":
			return "gate";
		case "fence":
			if (is(material, SOLID) || is(fenceType, SOLID))
				return "solid fence";
			if (is(fenceType, RAILING))
				return "railing";
			if (is(fenceType, LOW))
				return "low fence";
			if (is(fenceType, PANEL))
				return "panel fence";
			return "fence";
		default:
			if ("jersey_barrier".equals(wall))
				return "concrete barrier";
			if ("retaining_wall".equals(wall))
				return "retaining wall";
			if ("noise_barrier".equals(wall))
				return "noise barrier";
			if (is(wall, STONE) || is(material, "stone|brick|masonry"))
				return "stone wall";
			return "wall";
		}
	}

	/** @return whether a tag is one of the values (a regular expression of them) */
	private static boolean is(String tag, String values)
	{
		return tag != null && tag.matches(values);
	}

	/**
	 * @return a height tag in meters ("1.2", "1.2 m", "120 cm", "4'", "4 ft"), or
	 *         NaN when there's none or it isn't a height
	 */
	static double height(String tag)
	{
		if (tag == null)
			return Double.NaN;
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*([0-9]+(?:[.,][0-9]+)?)\\s*(m|cm|ft|'|feet)?\\s*$").matcher(tag.toLowerCase(Locale.ROOT));
		if (!m.find())
			return Double.NaN;
		double v = Double.parseDouble(m.group(1).replace(',', '.'));
		String unit = m.group(2);
		if ("cm".equals(unit))
			v /= 100;
		else if ("ft".equals(unit) || "'".equals(unit) || "feet".equals(unit))
			v *= 0.3048;
		return v > 0 && v < 30 ? v : Double.NaN;
	}
}
