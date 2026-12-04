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
	/** the barrier values asked for: walls and the like, and fences */
	static final String	VALUES	= "wall|fence|guard_rail|jersey_barrier|retaining_wall|cable_barrier|tyres|tires|crash_barrier|block";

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
		/** m, NaN when OpenStreetMap doesn't say (its width tag) */
		public final double		width;
		public final double[]	lat, lon;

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

	/** @return how the track builds the kind of barrier (kind's words; a wall for one it doesn't know) */
	public static Profile profile(String kind)
	{
		switch (kind == null ? "wall" : kind)
		{
		case "guard rail":
			return new Profile(WALL, "barrier", 0.3, 0.75);
		case "tyre wall":
			return new Profile(WALL, "tire-wall", 1.0, 1.0);
		case "concrete barrier":
			return new Profile(WALL, "wall", 0.6, 0.8);
		case "retaining wall":
			return new Profile(WALL, "wall2", 0.5, 1.0);
		case "cable barrier":
			return new Profile(FENCE, "barrier-grille", 0, 0.8);
		case "fence":
			return new Profile(FENCE, "barrier-grille", 0, 3);
		case "panel fence":
			return new Profile(FENCE, "barrier-grille", 0, 2);
		case "low fence":
			return new Profile(FENCE, "barrier-grille", 0, 1.2);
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
	 *         kept in the download (nothing reads them yet): the motorsport features
	 *         with a colour (a painted raceway area: motorsport=*, colour=*), and the
	 *         raceways mapped as areas (highway=raceway, area=yes) with a motorsport tag,
	 *         and the chequered lines and areas painted on the track (stroke=chequered)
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
		String around = String.format(Locale.US, "(around:%.0f,%.7f,%.7f)", radius, latitude, longitude);
		return "[out:json][timeout:90];way[\"highway\"=\"raceway\"]" + around + "->.rw;(way[\"barrier\"~\"^(" + VALUES + ")$\"]" + around + ";way[\"barrier\"~\"^(kerb|curb)$\"]" + around
			+ ";way[\"raceway\"~\"^(kerb|curb)$\"]" + around + ";way[\"motorsport\"~\"^(kerb|curb)$\"]" + around + ";way[\"area:highway\"=\"raceway\"]" + around
			+ ";way[\"landuse\"~\"^(" + LANDUSE + ")$\"]" + around + ";way[\"natural\"~\"^(" + NATURAL + ")$\"]" + around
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
			// the buildings, when asked for
			+ (buildings ? ";way[\"building\"]" + around + ";way[\"building:part\"]" + around : "")
			+ ";);out meta geom;(relation[\"area:highway\"=\"raceway\"]" + around
			+ ";relation[\"type\"=\"multipolygon\"][\"landuse\"~\"^(" + LANDUSE + ")$\"]" + around
			+ ";relation[\"type\"=\"multipolygon\"][\"natural\"~\"^(" + NATURAL + ")$\"]" + around
			+ ";relation[\"type\"=\"multipolygon\"][\"landcover\"~\"^(" + LANDCOVER + ")$\"]" + around
			+ ";relation[\"motorsport\"=\"run-off\"]" + around + ";relation[\"raceway\"=\"run-off\"]" + around
			+ ";relation[\"raceway\"~\"^(" + PIT_LANE + ")$\"]" + around + ";relation[\"motorsport\"~\"^(" + PIT_LANE + ")$\"]" + around
			+ ";relation[\"motorsport\"][\"colour\"]" + around + ";relation[\"stroke\"=\"chequered\"]" + around
			+ (buildings ? ";relation[\"building\"]" + around + ";relation[\"building:part\"]" + around : "")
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
		return Raceways.overpass(query(latitude, longitude, radius, buildings), received);
	}

	/**
	 * A building, or a part of one, as OpenStreetMap maps it: its outline (or, mapped
	 * as a multipolygon, the lines of its outer and inner outlines), and its height.
	 */
	public static final class Building
	{
		public final long			id;
		/** whether it's a part of a building (building:part=*), not a whole one */
		public final boolean		part;
		/** what it is (building=*, or building:part=*'s value: yes, grandstand, garage...) */
		public final String			kind;
		/** its name, or null */
		public final String			name;
		/**
		 * its height, m (height=*, or building:levels=* at LEVEL each), NaN when
		 * OpenStreetMap says neither; and where its walls start above the ground, m
		 * (min_height=*, or building:min_level=*), 0 when it doesn't say
		 */
		public final double			height, minHeight;
		/** where its height is from: "height" (height=*), "levels" (building:levels=*), or null for neither */
		public final String			heightFrom;
		/** its outlines' lines, latitude and longitude in degrees: [line][point][0 lat, 1 lon] */
		public final List<double[][]>	outlines;
		/** for each of its outlines' lines, whether it's an inner one (a courtyard: role=inner) */
		public final boolean[]		inner;

		Building(long id, boolean part, String kind, String name, double height, double minHeight, String heightFrom, List<double[][]> outlines,
			boolean[] inner)
		{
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

	/** how high a building's level is taken to be, m (building:levels) */
	public static final double	LEVEL	= 3;

	/** @return the buildings and their parts in an Overpass answer (out geom): ways, and relations' members */
	public static List<Building> parseBuildings(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<Building> buildings = new ArrayList<Building>();
		for (Object element : Json.array(root, "elements"))
		{
			String type = Json.string(element, "type");
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !("way".equals(type) || "relation".equals(type)))
				continue;
			String whole = Json.string(tags, "building"), part = Json.string(tags, "building:part");
			if (whole == null && part == null)
				continue;
			List<double[][]> outlines = new ArrayList<double[][]>();
			List<Boolean> inners = new ArrayList<Boolean>();
			if ("way".equals(type))
			{
				if (addLine(outlines, Json.array(element, "geometry")))
					inners.add(false);
			}
			else
				for (Object member : Json.array(element, "members"))
					if (addLine(outlines, Json.array(member, "geometry")))
						inners.add("inner".equals(Json.string(member, "role")));
			if (outlines.isEmpty())
				continue;
			boolean[] inner = new boolean[inners.size()];
			for (int i = 0; i < inner.length; i++)
				inner[i] = inners.get(i);
			String heightFrom = "height";
			double height = buildingMeters(Json.string(tags, "height"));
			if (Double.isNaN(height))
			{
				height = LEVEL * levels(Json.string(tags, "building:levels"));
				heightFrom = Double.isNaN(height) ? null : "levels";
			}
			double minHeight = buildingMeters(Json.string(tags, "min_height"));
			if (Double.isNaN(minHeight))
				minHeight = LEVEL * levels(Json.string(tags, "building:min_level"));
			buildings.add(new Building((long) Json.number(element, "id"), whole == null, whole != null ? whole : part, Json.string(tags, "name"),
				height, Double.isNaN(minHeight) ? 0 : minHeight, heightFrom, outlines, inner));
		}
		return buildings;
	}

	/**
	 * Adds a line of an Overpass answer's geometry (points with lat and lon) to the
	 * outlines, when it has two points or more.
	 *
	 * @return whether it was added
	 */
	private static boolean addLine(List<double[][]> outlines, List<Object> geometry)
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
		Object root = Json.parse(json);
		List<Barrier> barriers = new ArrayList<Barrier>();
		for (Object element : Json.array(root, "elements"))
		{
			if (!"way".equals(Json.string(element, "type")))
				continue;
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null)
				continue;
			String value = Json.string(tags, "barrier");
			if (value == null || !value.matches(VALUES))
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
			String kind = kind(value, Json.string(tags, "wall"), Json.string(tags, "material"), Json.string(tags, "fence_type"));
			barriers.add(new Barrier((long) Json.number(element, "id"), profile(kind).style, kind, height(Json.string(tags, "height")),
				height(Json.string(tags, "width")), lat, lon));
		}
		return barriers;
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
	static final String	NATURAL		= "grassland|sand|beach|scree|bare_rock";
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
		if ("scree".equals(value) || "bare_rock".equals(value))
			return "gravel";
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
			// a road or path (a service road, a footway: downloaded to be shown) is a
			// line, closed or not, unless it's said to be an area
			if (tags.containsKey("highway") && !"yes".equals(Json.string(tags, "area")))
				continue;
			String surface = surface(tags);
			if (surface == null)
				continue;
			SurfaceArea area = new SurfaceArea((long) Json.number(element, "id"), surface);
			String type = Json.string(element, "type");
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

	/** a service road or path: what it is (highway=) and its points; only shown, not part of the track */
	public static final class ServiceWay
	{
		/** OpenStreetMap way id */
		public final long		id;
		/** its highway= value: service, footway, path... */
		public final String		highway;
		public final double[]	lat, lon;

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
			ways.add(new ServiceWay((long) Json.number(element, "id"), highway, lat, lon));
		}
		return ways;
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
				lane.name = Json.string(tags, "name");
				lane.road = road;
				addWay(lane, geometry);
				lanes.add(lane);
			}
			else if ("relation".equals(type))
			{
				PitLane lane = new PitLane(id, true);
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
				String type = Json.string(element, "type");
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
			kerbs.add(new Kerb((long) Json.number(element, "id"), closed && !"no".equals(Json.string(tags, "area")), height(Json.string(tags, "width")),
				lat, lon));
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

	/**
	 * @return what the barrier is, in words, from its barrier, wall, material and
	 *         fence_type tags: a fence of concrete or stone is a solid fence (built as
	 *         a wall), one of railings, wire or rails on posts a railing or a low fence,
	 *         one of panels or bars a panel fence; a wall of stone or brick a stone wall,
	 *         a noise barrier or jersey barrier as one
	 */
	static String kind(String barrier, String wall, String material, String fenceType)
	{
		if (barrier.equals("tyres") || barrier.equals("tires") || "tire_barrier".equals(wall) || "tyre_barrier".equals(wall)
			|| "tyres".equals(material) || "tires".equals(material))
			return "tyre wall";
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
