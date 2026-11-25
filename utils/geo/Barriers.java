package utils.geo;

import java.io.IOException;
import java.net.URLEncoder;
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
		/** what it is, in words: "guard rail", "tyre wall", "fence" */
		public final String		kind;
		/** m, NaN when OpenStreetMap doesn't say */
		public final double		height;
		public final double[]	lat, lon;

		Barrier(long id, String style, String kind, double height, double[] lat, double[] lon)
		{
			this.id = id;
			this.style = style;
			this.kind = kind;
			this.height = height;
			this.lat = lat;
			this.lon = lon;
		}
	}

	/**
	 * CSR, experimental: a kerb beside the track (raceway=kerb, or barrier=kerb): an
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

	private Barriers()
	{
	}

	/**
	 * @return the Overpass query for the barriers within radius meters, and (CSR,
	 *         experimental) the kerbs and the outline of the track's surface
	 */
	public static String query(double latitude, double longitude, double radius)
	{
		String around = String.format(Locale.US, "(around:%.0f,%.7f,%.7f)", radius, latitude, longitude);
		return "[out:json][timeout:90];(way[\"barrier\"~\"^(" + VALUES + ")$\"]" + around + ";way[\"barrier\"=\"kerb\"]" + around
			+ ";way[\"raceway\"=\"kerb\"]" + around + ";way[\"area:highway\"=\"raceway\"]" + around + ";relation[\"area:highway\"=\"raceway\"]"
			+ around + ";);out tags geom;";
	}

	/**
	 * @param received told how much has arrived, or null
	 * @return the Overpass answer (JSON) for the barriers within radius meters
	 */
	public static String download(double latitude, double longitude, double radius, Web.Received received) throws IOException
	{
		return Raceways.overpass(query(latitude, longitude, radius), received);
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
			String kind = kind(value, Json.string(tags, "wall"), Json.string(tags, "material"));
			barriers.add(new Barrier((long) Json.number(element, "id"), FENCE.equals(value) ? FENCE : WALL, kind,
				height(Json.string(tags, "height")), lat, lon));
		}
		return barriers;
	}

	/** @return the kerbs in an Overpass answer (out geom): raceway=kerb and barrier=kerb */
	public static List<Kerb> parseKerbs(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<Kerb> kerbs = new ArrayList<Kerb>();
		for (Object element : Json.array(root, "elements"))
		{
			if (!"way".equals(Json.string(element, "type")))
				continue;
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !"kerb".equals(Json.string(tags, "raceway")) && !"kerb".equals(Json.string(tags, "barrier")))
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

	/** @return what the barrier is, in words, from its barrier, wall and material tags */
	static String kind(String barrier, String wall, String material)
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
			return "fence";
		default:
			return "wall";
		}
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
