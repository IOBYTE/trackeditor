package utils.geo;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * OpenStreetMap's raceways (ways tagged highway=raceway) around a place, from the
 * Overpass API, and the main circuit among them.
 */
public final class Raceways
{
	public static final String	OVERPASS		= "https://overpass-api.de/api/interpreter";

	/** the service used: OVERPASS (a test can point it elsewhere) */
	public static String		service			= OVERPASS;

	/**
	 * the Overpass servers tried in turn when OVERPASS can't be reached (a
	 * network that can't get to one, or one that's down): public instances with
	 * the same data, run by others (wiki.openstreetmap.org/wiki/Overpass_API):
	 * Private.coffee (once overpass.kumi.systems) and Japan's (a test)
	 */
	public static final String[]	MIRRORS		= { OVERPASS, "https://overpass.private.coffee/api/interpreter",
		"https://overpass.osm.jp/api/interpreter" };

	/** how many times each server is tried before the next one */
	private static final int		TRIES		= 2;

	/** the server that answered last: tried first next time */
	private static volatile String	answered	= null;

	/**
	 * @param query an Overpass query
	 * @param received told how much has arrived (the attempt counting on from one
	 *        server to the next), or null
	 * @return the answer from service, or when it's OVERPASS and can't be reached,
	 *         from the first of MIRRORS that can (the one that answered last first)
	 */
	public static String overpass(String query, Web.Received received) throws IOException
	{
		String form = "data=" + URLEncoder.encode(query, "UTF-8");
		if (!OVERPASS.equals(service))
			return Web.text(Web.post(service, form, received));
		List<String> servers = new ArrayList<String>(java.util.Arrays.asList(MIRRORS));
		if (answered != null && servers.remove(answered))
			servers.add(0, answered);
		StringBuilder failed = new StringBuilder();
		for (int i = 0; i < servers.size(); i++)
		{
			String server = servers.get(i);
			final int offset = i * TRIES;
			try
			{
				String text = Web.text(Web.post(server, form, TRIES, received == null ? null
					: (bytes, attempt) -> received.received(bytes, offset + attempt)));
				answered = server;
				return text;
			}
			catch (IOException e)
			{
				if ("cancelled".equals(e.getMessage()))
					throw e;
				failed.append(failed.length() == 0 ? "" : "; ").append(new java.net.URL(server).getHost()).append(": ")
					.append(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
			}
		}
		throw new IOException("no Overpass server answered (" + failed + ")");
	}

	/** names of raceway ways that usually aren't the main circuit */
	/**
	 * names of raceway ways that usually aren't the main circuit: whole words, as
	 * corners are named after places (Paddock Hill) and other layouts
	 * (International Pits Straight)
	 */
	public static final String	DEFAULT_EXCLUDE	= "\\bpits? ?(lane|road|exit|entry|in|out|straat)\\b|boxengasse|voie des stands|corsia (dei )?box|calle de boxes|\\bshort (course|track|circuit)\\b|\\blong lap\\b|\\bnascar\\b|\\bkart|\\bdrag\\b|\\boval\\b"
		+ "|\\b(national|club|indy|infield) (circuit|course|layout|loop)\\b";

	/** one way: its name (or null) and its points, latitude and longitude in degrees */
	public static final class Way
	{
		public final String		name;
		public final String		sport;
		public final double[]	lat, lon;
		/** its one-way tag: 1 when cars go the way its points run, -1 the other way, 0 when it doesn't say */
		public final int		oneway;
		/** its width tag, m, or NaN when it has none */
		public final double		width;
		/**
		 * its width:start and width:end tags, m, NaN for none: a width that changes
		 * linearly from its first point to its last (a taper), where they're the
		 * width there
		 */
		public final double		widthStart, widthEnd;

		Way(String name, String sport, double[] lat, double[] lon)
		{
			this(name, sport, lat, lon, 0, Double.NaN);
		}

		Way(String name, String sport, double[] lat, double[] lon, int oneway, double width)
		{
			this(name, sport, lat, lon, oneway, width, Double.NaN, Double.NaN);
		}

		Way(String name, String sport, double[] lat, double[] lon, int oneway, double width, double widthStart, double widthEnd)
		{
			this.name = name;
			this.sport = sport;
			this.lat = lat;
			this.lon = lon;
			this.oneway = oneway;
			this.width = width;
			this.widthStart = widthStart;
			this.widthEnd = widthEnd;
		}

		/**
		 * @param along how far along the way from its first point, 0 to 1
		 * @return its width there: its width:start and width:end tags' taper (one of
		 *         them alone with its width tag), else its width tag; NaN when it has none
		 */
		public double widthAt(double along)
		{
			double start = Double.isNaN(widthStart) ? width : widthStart;
			double end = Double.isNaN(widthEnd) ? width : widthEnd;
			if (Double.isNaN(start))
				return end;
			if (Double.isNaN(end))
				return start;
			return start + (end - start) * Math.max(0, Math.min(1, along));
		}

		/** @return whether it has a width tag of any kind */
		public boolean hasWidth()
		{
			return !Double.isNaN(width) || !Double.isNaN(widthStart) || !Double.isNaN(widthEnd);
		}
	}

	/**
	 * CSR, experimental: the outline of the track's surface, from the areas tagged
	 * area:highway=raceway (OpenStreetMap maps them besides the raceway's center line,
	 * where it maps the surface's shape): its ways' and its multipolygons' members'
	 * lines, latitude and longitude in degrees. Only the lines are kept, which is
	 * all the edges need: their closed rings, outer and inner, are the outline.
	 */
	public static final class Outline
	{
		public final double[]	lat, lon;

		Outline(double[] lat, double[] lon)
		{
			this.lat = lat;
			this.lon = lon;
		}
	}

	/** @return a one-way tag as Way.oneway has it */
	static int oneway(String tag)
	{
		if (tag == null)
			return 0;
		switch (tag.trim().toLowerCase(Locale.ROOT))
		{
		case "yes":
		case "true":
		case "1":
			return 1;
		case "-1":
		case "reverse":
			return -1;
		default:
			return 0;
		}
	}

	/** @return a width tag in meters ("12", "12 m", "40'", "40 ft"), or NaN */
	static double width(String tag)
	{
		if (tag == null)
			return Double.NaN;
		java.util.regex.Matcher m = Pattern.compile("^\\s*([0-9]+(?:[.,][0-9]+)?)\\s*(m|ft|'|feet)?\\s*$").matcher(tag.toLowerCase(Locale.ROOT));
		if (!m.find())
			return Double.NaN;
		double v = Double.parseDouble(m.group(1).replace(',', '.'));
		if ("ft".equals(m.group(2)) || "'".equals(m.group(2)) || "feet".equals(m.group(2)))
			v *= 0.3048;
		return v >= 3 && v <= 60 ? v : Double.NaN;
	}

	private Raceways()
	{
	}

	/** @return the Overpass query for the raceways within radius meters */
	public static String query(double latitude, double longitude, double radius)
	{
		// and the outlines of the track's surface where they're mapped (area:highway)
		String around = String.format(Locale.US, "(around:%.0f,%.7f,%.7f)", radius, latitude, longitude);
		return "[out:json][timeout:90];(way[\"highway\"=\"raceway\"]" + around + ";way[\"area:highway\"=\"raceway\"]" + around
			+ ";relation[\"area:highway\"=\"raceway\"]" + around + ";);out tags geom;";
	}

	/** @return the Overpass answer (JSON) for the raceways within radius meters */
	public static String download(double latitude, double longitude, double radius) throws IOException
	{
		return download(latitude, longitude, radius, null);
	}

	/** @param received told how much has arrived, or null */
	public static String download(double latitude, double longitude, double radius, Web.Received received) throws IOException
	{
		return overpass(query(latitude, longitude, radius), received);
	}

	/** @return the raceway ways in an Overpass answer (out geom) */
	public static List<Way> parse(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<Way> ways = new ArrayList<Way>();
		for (Object element : Json.array(root, "elements"))
		{
			if (!"way".equals(Json.string(element, "type")))
				continue;
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !"raceway".equals(Json.string(tags, "highway")))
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
			ways.add(new Way(Json.string(tags, "name"), Json.string(tags, "sport"), lat, lon, oneway(Json.string(tags, "oneway")),
				width(Json.string(tags, "width")), width(Json.string(tags, "width:start")), width(Json.string(tags, "width:end"))));
		}
		return ways;
	}

	/** @return the lines of the track surface's outlines in an Overpass answer (out geom): see Outline */
	public static List<Outline> parseOutlines(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<Outline> lines = new ArrayList<Outline>();
		for (Object element : Json.array(root, "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !"raceway".equals(Json.string(tags, "area:highway")))
				continue;
			String type = Json.string(element, "type");
			if ("way".equals(type))
				addOutline(lines, Json.array(element, "geometry"));
			else if ("relation".equals(type))
			{
				for (Object member : Json.array(element, "members"))
					if ("way".equals(Json.string(member, "type")))
						addOutline(lines, Json.array(member, "geometry"));
			}
		}
		return lines;
	}

	private static void addOutline(List<Outline> lines, List<Object> geometry)
	{
		if (geometry == null || geometry.size() < 2)
			return;
		double[] lat = new double[geometry.size()], lon = new double[geometry.size()];
		for (int i = 0; i < lat.length; i++)
		{
			lat[i] = Json.number(geometry.get(i), "lat");
			lon[i] = Json.number(geometry.get(i), "lon");
		}
		lines.add(new Outline(lat, lon));
	}

	/**
	 * @return the ways of the main circuit: not karting, not named like exclude (a
	 *         regular expression, case ignored; null or empty for none), and joined
	 *         to other ways at both ends
	 */
	public static List<Way> mainCircuit(List<Way> all, String exclude)
	{
		Pattern rx = exclude == null || exclude.trim().isEmpty() ? null : Pattern.compile(exclude, Pattern.CASE_INSENSITIVE);
		List<Way> ways = new ArrayList<Way>();
		for (Way w : all)
			if (motorRacing(w.sport) && !(rx != null && w.name != null && rx.matcher(w.name).find()))
				ways.add(w);
		// a circuit is closed: leave out ways with an end that joins no other way
		// (anywhere along it), like a pit lane's spur. Once: again and again, a
		// piece of the circuit missing from OpenStreetMap would undo the circuit
		// back to its junctions (a longer spur is left to the fit, which leaves out
		// what's far from the track)
		{
			Map<String, Integer> nodes = new HashMap<String, Integer>();
			for (Way w : ways)
			{
				java.util.Set<String> own = new java.util.HashSet<String>();
				for (int i = 0; i < w.lat.length; i++)
					if (own.add(key(w, i)))
						count(nodes, key(w, i));
			}
			List<Way> joined = new ArrayList<Way>();
			for (Way w : ways)
			{
				// a way that's a loop on its own is closed
				boolean loop = key(w, 0).equals(key(w, w.lat.length - 1));
				if (loop || nodes.get(key(w, 0)) >= 2 && nodes.get(key(w, w.lat.length - 1)) >= 2)
					joined.add(w);
			}
			return joined;
		}
	}

	/**
	 * @return whether a raceway's sport tag (none, or several separated by ;) is motor
	 *         racing on the road: not karting, rallycross, off road, motocross, cycling
	 *         and the like
	 */
	static boolean motorRacing(String sport)
	{
		if (sport == null || sport.trim().isEmpty())
			return true;
		for (String s : sport.toLowerCase(Locale.ROOT).split(";"))
		{
			s = s.trim();
			if (s.equals("motor") || s.equals("motorsport") || s.equals("motor_racing") || s.equals("racing") || s.equals("auto_racing"))
				return true;
		}
		return false;
	}

	private static String key(Way w, int i)
	{
		return String.format(Locale.US, "%.7f,%.7f", w.lat[i], w.lon[i]);
	}

	private static void count(Map<String, Integer> map, String key)
	{
		Integer n = map.get(key);
		map.put(key, n == null ? 1 : n + 1);
	}
}
