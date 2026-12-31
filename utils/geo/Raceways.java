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

	/**
	 * how many times round all the servers before giving up, waiting ROUND_WAIT s,
	 * then twice that, between: Overpass often fails a first request (busy, or slow
	 * to start) and answers the same one a little later
	 */
	static final int				ROUNDS		= 3;
	static int						ROUND_WAIT	= 10;

	/** the servers tried (MIRRORS; a test can point them elsewhere) */
	static String[]					servers		= MIRRORS;

	/** the server that answered last: tried first next time */
	private static volatile String	answered	= null;

	/**
	 * @return the answer, unless Overpass says it ran into an error (out of time or
	 *         memory): it still answers then, with what it found so far, which can
	 *         be nothing, and a remark saying so. Or unless it isn't JSON at all (every
	 *         query asks for [out:json]): a broken server can answer "200 OK" with an
	 *         HTML page saying what went wrong, which is then the error, so the next
	 *         server is tried
	 */
	static String answer(String text) throws IOException
	{
		String start = text.trim();
		if (!start.startsWith("{"))
		{
			java.util.regex.Matcher e = java.util.regex.Pattern.compile("(?is)Error\\s*</strong>\\s*:?\\s*(.*?)\\s*</p>").matcher(start);
			String why = e.find() ? e.group(1) : start.replaceAll("(?s)<[^>]*>", " ");
			why = why.replaceAll("(?s)<[^>]*>", " ").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
				.replaceAll("\\s+", " ").trim();
			if (why.length() > 200)
				why = why.substring(0, 200) + "…";
			throw new IOException(why.isEmpty() ? "not an Overpass answer" : "not an Overpass answer: " + why);
		}
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"remark\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(text);
		if (m.find() && m.group(1).matches("(?is).*\\b(error|timed out|timeout|out of memory)\\b.*"))
			throw new IOException("Overpass couldn't finish: " + m.group(1).replace("\\\"", "\""));
		return text;
	}

	/**
	 * @param query an Overpass query
	 * @param received told how much has arrived (the attempt counting on from one
	 *        server to the next), or null
	 * @return the answer from service, or when it's OVERPASS and can't be reached,
	 *         from the first of MIRRORS that can (the one that answered last first),
	 *         round them all up to ROUNDS times
	 */
	public static String overpass(String query, Web.Received received) throws IOException
	{
		return overpass(query, 120, received);
	}

	/**
	 * @param readSeconds how long each try waits for the answer: short where the
	 *        user is waiting on something small, so a busy server is passed by
	 *        sooner
	 */
	public static String overpass(String query, int readSeconds, Web.Received received) throws IOException
	{
		String form = "data=" + URLEncoder.encode(query, "UTF-8");
		if (!OVERPASS.equals(service))
			return answer(Web.text(Web.post(service, form, received)));
		List<String> order = new ArrayList<String>(java.util.Arrays.asList(servers));
		if (answered != null && order.remove(answered))
			order.add(0, answered);
		StringBuilder failed = new StringBuilder();
		for (int round = 0; round < ROUNDS; round++)
		{
			// a little while before round them all again
			if (round > 0)
				Web.sleep(1000L * ROUND_WAIT << (round - 1));
			failed.setLength(0);
			boolean refused = true;
			for (int i = 0; i < order.size(); i++)
			{
				String server = order.get(i);
				final int offset = (round * order.size() + i) * TRIES;
				try
				{
					String text = answer(Web.text(Web.post(server, form, TRIES, readSeconds, received == null ? null
						: (bytes, attempt) -> received.received(bytes, offset + attempt))));
					answered = server;
					return text;
				}
				catch (IOException e)
				{
					if (Web.isCancelled(e))
						throw e;
					// (a query every server refuses, HTTP 4xx but not busy, won't do better later)
					refused &= Web.isClientError(e);
					failed.append(failed.length() == 0 ? "" : "; ").append(new java.net.URL(server).getHost()).append(": ")
						.append(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
				}
			}
			if (refused)
				break;
		}
		throw new IOException("no Overpass server answered (" + failed + ")");
	}

	/**
	 * names of raceway ways that usually aren't the main circuit: whole words, as
	 * corners are named after places (Paddock Hill) and other layouts
	 * (International Pits Straight); a corner called NASCAR (NASCAR Bend at Virginia) is
	 * the circuit's: without it the full course doesn't join up
	 */
	public static final String	DEFAULT_EXCLUDE	= "\\bpits? ?(lane|road|exit|entry|in|out|straat)\\b|boxengasse|voie des stands|corsia (dei )?box|calle de boxes|\\bshort (course|track|circuit)\\b|\\blong lap\\b|\\bnascar\\b(?! (bend|corner|curve|turn)\\b)|\\bkart|\\bdrag\\b|\\boval\\b"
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
		/** OpenStreetMap's way id, 0 when it isn't known */
		public long				id;
		/** of a piece of a way that's a whole lap (it meets itself, or is closed and the longest by far): that way (see RacewayLoop.pieces), else null */
		Way						round;
		/** whether its tags or name make it a pit lane (see pitLane): it isn't part of the lap */
		public boolean			pitLane;
		/** whether it's an area (area=yes, the older way to map a surface: see parseAreaOutlines), not a center line */
		public boolean			area;
		/** its tags, sorted by key */
		public Map<String, String>	tags	= java.util.Collections.emptyMap();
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
	 * Or (fallback) an area tagged highway=raceway and area=yes, the older way to
	 * map a surface (parseAreaOutlines), only used where the area:highway=raceway
	 * outline gives no edge.
	 */
	public static final class Outline
	{
		public final double[]	lat, lon;
		/** whether it's an area tagged highway=raceway and area=yes (parseAreaOutlines): only for where the area:highway=raceway outline gives no edge */
		public final boolean	fallback;
		/** OpenStreetMap's id of the way, or of the relation it's a member of (relation), and then the member way's id (member); 0 when not known */
		public long				id, member;
		public boolean			relation;
		/** the way's or relation's tags, sorted by key */
		public Map<String, String>	tags	= java.util.Collections.emptyMap();

		Outline(double[] lat, double[] lon)
		{
			this(lat, lon, false);
		}

		Outline(double[] lat, double[] lon, boolean fallback)
		{
			this.lat = lat;
			this.lon = lon;
			this.fallback = fallback;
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

	/** how far from the raceways' center lines the kerbs downloaded with them can be, m */
	private static final int KERB_REACH = 30;

	/**
	 * @return the query's part (a member of a union, after the raceways are set in .rw)
	 *         for the areas tagged only area=yes near the raceways: with no highway,
	 *         building, landuse, natural, amenity or leisure tag (untaggedArea keeps those
	 *         with only a name or notes, see parseOutlines)
	 */
	static String untaggedAreasQuery()
	{
		return "way[\"area\"=\"yes\"][!\"highway\"][!\"building\"][!\"landuse\"][!\"natural\"][!\"amenity\"][!\"leisure\"](around.rw:" + KERB_REACH + ");";
	}

	/** the keys an area tagged only area=yes may have besides (untaggedArea): its name, in any language or as mistyped, and notes */
	private static final Pattern	UNTAGGED_KEYS	= Pattern.compile(
		"area|((alt_|old_|official_|short_|loc_)?name|nombre|nome|nom|naam)(:.*)?|note(:.*)?|description(:.*)?|comment|fixme|source(:.*)?", Pattern.CASE_INSENSITIVE);

	/**
	 * @return whether the tags are area=yes and nothing else but a name or notes: an
	 *         area mapped with nothing saying what it is, as Monza's track edges are
	 *         (two rings, "Circuito di Monza F1 inner side" and "aro di fuora"), which
	 *         near the raceways (untaggedAreasQuery) is taken as the track surface's
	 *         outline
	 */
	static boolean untaggedArea(Map<String, Object> tags)
	{
		if (tags == null || !"yes".equals(Json.string(tags, "area")))
			return false;
		for (String key : tags.keySet())
			if (!UNTAGGED_KEYS.matcher(key).matches())
				return false;
		return true;
	}

	/** @return the Overpass query for the raceways within radius meters */
	public static String query(double latitude, double longitude, double radius)
	{
		// and the layouts they're part of (route=raceway and type=circuit relations,
		// whose ways can be public roads too), the start lines marked on them, and
		// the outlines of the track's surface where they're mapped (area:highway).
		// Each is out meta geom: its tags and points (a relation's members with theirs),
		// and its version, last edit and changeset, kept in the source folder's
		// download so two downloads can be told apart element by element
		String around = String.format(Locale.US, "(around:%.0f,%.7f,%.7f)", radius, latitude, longitude);
		// and the kerbs beside them (Barriers.parseKerbs), for where segments end
		String kerbs = "^(kerb|curb)$\"](around.rw:" + KERB_REACH + ");";
		// and the areas tagged only area=yes beside them (untaggedArea: Monza's edges)
		return "[out:json][timeout:90];way[\"highway\"=\"raceway\"]" + around + "->.rw;(.rw;way[\"area:highway\"=\"raceway\"]" + around
			+ ";" + untaggedAreasQuery() + "way[\"raceway\"~\"" + kerbs + "way[\"motorsport\"~\"" + kerbs + "way[\"barrier\"~\"" + kerbs + ");out meta geom;(node[\"raceway\"~\"^(start|finish|start[-_]finish)$\"]" + around + ";rel(bw.rw)[\"route\"=\"raceway\"];"
			+ "rel(bw.rw)[\"type\"=\"circuit\"];relation[\"area:highway\"=\"raceway\"]" + around + ";);out meta geom;";
	}

	/**
	 * A circuit's layout as OpenStreetMap maps it: a route=raceway relation with the
	 * lap's ways in it, public roads too (Le Mans), its pit lane's, and where the
	 * start-finish line is.
	 */
	public static final class Layout
	{
		/** OpenStreetMap's relation id */
		public final long		id;
		/** its name, and in English when it has one there (null for none) */
		public final String		name, english;
		/** the lap's ways: the raceway ones as the download has them (with their tags), the others as the relation has them */
		public final List<Way>	ways;
		/** where its lap starts, NaN when it doesn't say: see START_KINDS */
		public final double		startLat, startLon;
		/** which line that is: its place in START_KINDS, -1 for none */
		public int				startKind	= -1;
		/** how long its ways are in all, m */
		public final double		length;

		Layout(long id, String name, String english, List<Way> ways, double startLat, double startLon)
		{
			this.id = id;
			this.name = name;
			this.english = english;
			this.ways = ways;
			this.startLat = startLat;
			this.startLon = startLon;
			double sum = 0;
			for (Way w : ways)
			{
				double ky = RacewayFit.EARTH_RADIUS * Math.PI / 180, kx = ky * Math.cos(Math.toRadians(w.lat[0]));
				for (int i = 1; i < w.lat.length; i++)
					sum += Math.hypot((w.lat[i] - w.lat[i - 1]) * ky, (w.lon[i] - w.lon[i - 1]) * kx);
			}
			length = sum;
		}

		@Override
		public String toString()
		{
			String shown = name == null ? "Layout " + id : english != null && !english.equals(name) ? english + " (" + name + ")" : name;
			return String.format(Locale.US, "%s, %.2f km", shown, length / 1000);
		}
	}

	/**
	 * the lines a lap can start at, best first: the game has one line, the
	 * start-finish line, where a lap ends and the next starts; that's the finish line
	 * where a circuit has the two apart (the Circuit of the Americas), its start line
	 * only where it has nothing else
	 */
	public static final String[]	START_KINDS	= { "start-finish line", "finish line", "start line" };

	/** @return a start or finish line's place in START_KINDS (raceway=start-finish, finish, start; or a layout's role), -1 for another */
	static int startKind(String value)
	{
		String v = value == null ? "" : value.toLowerCase(Locale.ROOT).trim();
		return v.matches("start[-_ ]?finish") ? 0 : "finish".equals(v) ? 1 : "start".equals(v) ? 2 : -1;
	}

	/**
	 * @return the start and finish lines OpenStreetMap marks on the raceways (nodes
	 *         tagged raceway=start-finish, finish or start), in an Overpass answer:
	 *         latitude, longitude, and which line it is (its place in START_KINDS)
	 */
	public static List<double[]> parseStarts(String json) throws IOException
	{
		List<double[]> starts = new ArrayList<double[]>();
		for (Object element : Json.array(Json.parse(json), "elements"))
		{
			if (!"node".equals(Json.string(element, "type")))
				continue;
			Map<String, Object> tags = Json.object(element, "tags");
			String raceway = tags == null ? null : Json.string(tags, "raceway");
			double lat = Json.number(element, "lat"), lon = Json.number(element, "lon");
			if (raceway == null || Double.isNaN(lat) || Double.isNaN(lon))
				continue;
			int kind = startKind(raceway);
			if (kind >= 0)
				starts.add(new double[] { lat, lon, kind });
		}
		return starts;
	}

	/**
	 * @return whether a relation's tags make it a circuit's layout: a raceway route
	 *         (route=raceway), or a circuit (type=circuit, the older way, as at the
	 *         Circuit of the Americas)
	 */
	public static boolean isLayout(Map<String, Object> tags)
	{
		return "raceway".equals(Json.string(tags, "route")) || "circuit".equals(Json.string(tags, "type"));
	}

	/**
	 * @param raceways the download's raceway ways (parse): a layout's way that's one
	 *        of them is used as it is, with its tags (its width)
	 * @return the layouts in an Overpass answer (out geom): its route=raceway relations
	 */
	public static List<Layout> parseLayouts(String json, List<Way> raceways) throws IOException
	{
		Map<Long, Way> byId = new HashMap<Long, Way>();
		for (Way w : raceways)
			if (w.id != 0)
				byId.put(w.id, w);
		List<Layout> layouts = new ArrayList<Layout>();
		for (Object element : Json.array(Json.parse(json), "elements"))
		{
			if (!"relation".equals(Json.string(element, "type")))
				continue;
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !isLayout(tags))
				continue;
			List<Way> ways = new ArrayList<Way>();
			// a way listed twice (Silverstone's relation goes round most of its lap twice) is the lap's once
			java.util.Set<Long> seen = new java.util.HashSet<Long>();
			double startLat = Double.NaN, startLon = Double.NaN;
			int startKind = -1;
			for (Object member : Json.array(element, "members"))
			{
				String type = Json.string(member, "type"), role = Json.string(member, "role");
				role = role == null ? "" : role.toLowerCase(Locale.ROOT);
				int kind = "node".equals(type) ? startKind(role) : -1;
				if (kind >= 0 && (startKind < 0 || kind < startKind))
				{
					startLat = Json.number(member, "lat");
					startLon = Json.number(member, "lon");
					startKind = kind;
				}
				// the lap's ways: not the pit lane's (by its role, or its own tags: see pitLane)
				if (!"way".equals(type) || role.contains("pit"))
					continue;
				long ref = (long) Json.number(member, "ref");
				if (!seen.add(ref))
					continue;
				Way known = byId.get(ref);
				if (known != null && known.pitLane)
					continue;
				if (known != null)
				{
					ways.add(known);
					continue;
				}
				List<Object> geometry = Json.array(member, "geometry");
				if (geometry == null || geometry.size() < 2)
					continue;
				double[] lat = new double[geometry.size()], lon = new double[geometry.size()];
				boolean whole = true;
				for (int i = 0; i < lat.length; i++)
				{
					lat[i] = Json.number(geometry.get(i), "lat");
					lon[i] = Json.number(geometry.get(i), "lon");
					whole &= !Double.isNaN(lat[i]) && !Double.isNaN(lon[i]);
				}
				if (!whole)
					continue;
				Way way = new Way(null, null, lat, lon);
				way.id = ref;
				ways.add(way);
			}
			if (ways.isEmpty())
				continue;
			Layout layout = new Layout((long) Json.number(element, "id"), Json.string(tags, "name"), Json.string(tags, "name:en"), ways, startLat, startLon);
			layout.startKind = Double.isNaN(startLat) ? -1 : startKind;
			layouts.add(layout);
		}
		return layouts;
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
			Way way = new Way(Json.string(tags, "name"), Json.string(tags, "sport"), lat, lon, oneway(Json.string(tags, "oneway")),
				width(Json.string(tags, "width")), width(Json.string(tags, "width:start")), width(Json.string(tags, "width:end")));
			way.id = (long) Json.number(element, "id");
			way.pitLane = pitLane(tags);
			way.area = "yes".equals(Json.string(tags, "area"));
			way.tags = tagMap(tags);
			ways.add(way);
		}
		return ways;
	}

	/** names a pit lane goes by, in a few languages (a regular expression, case ignored) */
	private static final Pattern	PIT_LANE_NAME	= Pattern.compile("pit[ _-]?lane|pit[ _-]?road|pit[ _-]?straße|boxen(straße|strasse|gasse)|"
		+ "voie des stands|corsia (dei )?box|carril de boxes|calle de boxes|pitstraat|boxgata|pitkaista|varikkotie", Pattern.CASE_INSENSITIVE);

	/**
	 * @return whether a raceway's tags make it a pit lane: service=pit_lane,
	 *         pit=yes, pitlane=yes, raceway=pit_lane, or a pit lane's name (see
	 *         PIT_LANE_NAME)
	 */
	static boolean pitLane(Map<String, Object> tags)
	{
		String service = Json.string(tags, "service"), raceway = Json.string(tags, "raceway"), name = Json.string(tags, "name");
		return service != null && service.toLowerCase(Locale.ROOT).replace(' ', '_').matches("pit_?lane")
			|| "yes".equals(Json.string(tags, "pit")) || "yes".equals(Json.string(tags, "pitlane")) || "yes".equals(Json.string(tags, "pit_lane"))
			|| raceway != null && raceway.toLowerCase(Locale.ROOT).replace(' ', '_').matches("pit_?lane")
			|| name != null && PIT_LANE_NAME.matcher(name).find()
			|| Json.string(tags, "name:en") != null && PIT_LANE_NAME.matcher(Json.string(tags, "name:en")).find();
	}

	/**
	 * the shortest an untagged area's ring (untaggedArea) is to be taken as the track's
	 * outline, m: Monza's two run the whole lap (5.8 km round); Suzuka's are small
	 * pieces (tire barriers mapped without the barrier tag, 451 m round at most) that
	 * would put an edge far off the road
	 */
	static final double	UNTAGGED_RING_LENGTH	= 1000;

	/**
	 * @return the lines of the track surface's outlines in an Overpass answer (out geom):
	 *         see Outline; and the closed ways tagged only area=yes (untaggedArea), downloaded
	 *         only near the raceways, as Monza's edges are mapped, when they're
	 *         UNTAGGED_RING_LENGTH round or more. An area:highway=raceway that's also a
	 *         sports centre or stadium (leisure, Barriers.VENUE) is the venue mistagged
	 *         (Suzuka's, about a square kilometre): not the track's surface.
	 */
	public static List<Outline> parseOutlines(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<Outline> lines = new ArrayList<Outline>();
		for (Object element : Json.array(root, "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			String type = Json.string(element, "type");
			if ("way".equals(type) && untaggedArea(tags))
			{
				// a closed ring only
				List<Object> geometry = Json.array(element, "geometry");
				if (geometry == null || geometry.size() < 4 || Json.number(geometry.get(0), "lat") != Json.number(geometry.get(geometry.size() - 1), "lat")
					|| Json.number(geometry.get(0), "lon") != Json.number(geometry.get(geometry.size() - 1), "lon"))
					continue;
				if (length(geometry) < UNTAGGED_RING_LENGTH)
					continue;
				int from = lines.size();
				addOutline(lines, geometry);
				source(lines, from, element, tags, null);
				continue;
			}
			if (tags == null || !"raceway".equals(Json.string(tags, "area:highway")) || venue(tags))
				continue;
			if ("way".equals(type))
			{
				int from = lines.size();
				addOutline(lines, Json.array(element, "geometry"));
				source(lines, from, element, tags, null);
			}
			else if ("relation".equals(type))
			{
				for (Object member : Json.array(element, "members"))
					if ("way".equals(Json.string(member, "type")))
					{
						int from = lines.size();
						addOutline(lines, Json.array(member, "geometry"));
						source(lines, from, element, tags, member);
					}
			}
		}
		return lines;
	}

	/**
	 * CSR, experimental: the areas mapped the older way, tagged highway=raceway and
	 * area=yes (Salzburgring's chicane, for one), and the multipolygons tagged
	 * highway=raceway: their closed rings (a multipolygon's outer members that are
	 * closed on their own), as fallback outlines, for where the area:highway=raceway
	 * outline gives no edge (RacewayLoop.setOutlines).
	 */
	public static List<Outline> parseAreaOutlines(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<Outline> lines = new ArrayList<Outline>();
		for (Object element : Json.array(root, "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !"raceway".equals(Json.string(tags, "highway")))
				continue;
			String type = Json.string(element, "type");
			if ("way".equals(type) && "yes".equals(Json.string(tags, "area")))
			{
				int from = lines.size();
				addRing(lines, Json.array(element, "geometry"));
				source(lines, from, element, tags, null);
			}
			else if ("relation".equals(type) && "multipolygon".equals(Json.string(tags, "type")))
			{
				for (Object member : Json.array(element, "members"))
					if ("way".equals(Json.string(member, "type")) && "outer".equals(Json.string(member, "role")))
					{
						int from = lines.size();
						addRing(lines, Json.array(member, "geometry"));
						source(lines, from, element, tags, member);
					}
			}
		}
		return lines;
	}

	/** @return whether the tags say it's a venue (leisure=sports_centre or stadium, as Barriers.VENUE has it) */
	static boolean venue(Map<String, Object> tags)
	{
		String leisure = Json.string(tags, "leisure");
		return leisure != null && leisure.matches(Barriers.VENUE);
	}

	/** @return how long a line given as an Overpass geometry (latitude and longitude points) is, m */
	static double length(List<Object> geometry)
	{
		double d = 0;
		for (int i = 1; i < geometry.size(); i++)
		{
			double lat0 = Json.number(geometry.get(i - 1), "lat"), lon0 = Json.number(geometry.get(i - 1), "lon");
			double lat1 = Json.number(geometry.get(i), "lat"), lon1 = Json.number(geometry.get(i), "lon");
			double ky = RacewayFit.EARTH_RADIUS * Math.PI / 180, kx = ky * Math.cos(Math.toRadians((lat0 + lat1) / 2));
			d += Math.hypot((lon1 - lon0) * kx, (lat1 - lat0) * ky);
		}
		return d;
	}

	/** notes where the outlines from the from'th on come from: the element (a way or a relation), its tags, and the relation's member way (or null) */
	private static void source(List<Outline> lines, int from, Object element, Map<String, Object> tags, Object member)
	{
		for (int i = from; i < lines.size(); i++)
		{
			Outline o = lines.get(i);
			o.relation = "relation".equals(Json.string(element, "type"));
			o.id = (long) Json.number(element, "id");
			o.member = member == null ? 0 : (long) Json.number(member, "ref");
			o.tags = tagMap(tags);
		}
	}

	/** @return the tags as text, sorted by key */
	private static Map<String, String> tagMap(Map<String, Object> tags)
	{
		Map<String, String> map = new java.util.TreeMap<String, String>();
		if (tags != null)
			for (Map.Entry<String, Object> t : tags.entrySet())
				map.put(t.getKey(), String.valueOf(t.getValue()));
		return map;
	}

	/** adds the line as a fallback outline when it's a closed ring */
	private static void addRing(List<Outline> lines, List<Object> geometry)
	{
		if (geometry == null || geometry.size() < 4)
			return;
		Object first = geometry.get(0), last = geometry.get(geometry.size() - 1);
		if (Json.number(first, "lat") != Json.number(last, "lat") || Json.number(first, "lon") != Json.number(last, "lon"))
			return;
		addOutline(lines, geometry, true);
	}

	private static void addOutline(List<Outline> lines, List<Object> geometry)
	{
		addOutline(lines, geometry, false);
	}

	private static void addOutline(List<Outline> lines, List<Object> geometry, boolean fallback)
	{
		if (geometry == null || geometry.size() < 2)
			return;
		double[] lat = new double[geometry.size()], lon = new double[geometry.size()];
		for (int i = 0; i < lat.length; i++)
		{
			lat[i] = Json.number(geometry.get(i), "lat");
			lon[i] = Json.number(geometry.get(i), "lon");
		}
		lines.add(new Outline(lat, lon, fallback));
	}

	/**
	 * @return the ways of the main circuit: not karting, not named like exclude (a
	 *         regular expression, case ignored; null or empty for none), and joined
	 *         to other ways at both ends
	 */
	public static List<Way> mainCircuit(List<Way> all, String exclude)
	{
		List<Way> ways = racing(all, exclude);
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
				// an end that meets its own way part of the way along is joined: a whole lap
				// in one way (Brasilia's), its last points a piece of another layout
				for (int e : new int[] { 0, w.lat.length - 1 })
					if (meetsItself(w, e))
						count(nodes, key(w, e));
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

	/** @return whether a way's end (its first point's index or its last's) is a point of its own part of the way along */
	static boolean meetsItself(Way w, int end)
	{
		String k = key(w, end);
		for (int i = 1; i < w.lat.length - 1; i++)
			if (key(w, i).equals(k))
				return true;
		return false;
	}

	/**
	 * @return the ways of others that join a layout's loose ends, for a relation that
	 *         leaves a piece of its lap out (Palmer's: the 9 m way that closes its lap
	 *         isn't in it): between two of its ends that join none of its ways, the
	 *         shortest chain of others joined end to end, the shortest first, then
	 *         the next two ends; empty when there's none. Its own ways, and areas, aren't
	 *         others.
	 * @param layout the layout's ways
	 * @param others the ways that may join them (racing's: not pit lanes, not left out)
	 */
	public static List<Way> joining(List<Way> layout, List<Way> others)
	{
		// the layout's points, each way's own once: an end that's no other point is loose
		Map<String, Integer> nodes = new HashMap<String, Integer>();
		java.util.Set<Long> ids = new java.util.HashSet<Long>();
		java.util.Set<Way> own = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Way, Boolean>());
		for (Way w : layout)
		{
			own.add(w);
			if (w.id != 0)
				ids.add(w.id);
			java.util.Set<String> seen = new java.util.HashSet<String>();
			for (int i = 0; i < w.lat.length; i++)
				if (seen.add(key(w, i)))
					count(nodes, key(w, i));
		}
		java.util.Set<String> open = new java.util.LinkedHashSet<String>();
		for (Way w : layout)
			if (w.lat.length >= 2 && !key(w, 0).equals(key(w, w.lat.length - 1)))
				for (int i : new int[] { 0, w.lat.length - 1 })
					if (nodes.get(key(w, i)) == 1)
						open.add(key(w, i));
		List<Way> found = new ArrayList<Way>();
		if (open.size() < 2)
			return found;
		// the others, by their ends
		List<Way> candidates = new ArrayList<Way>();
		Map<String, List<Integer>> at = new HashMap<String, List<Integer>>();
		List<Double> lengths = new ArrayList<Double>();
		for (Way w : others)
		{
			if (own.contains(w) || w.id != 0 && ids.contains(w.id) || w.area || w.lat.length < 2)
				continue;
			int k = candidates.size();
			candidates.add(w);
			double ky = RacewayFit.EARTH_RADIUS * Math.PI / 180, kx = ky * Math.cos(Math.toRadians(w.lat[0])), sum = 0;
			for (int i = 1; i < w.lat.length; i++)
				sum += Math.hypot((w.lat[i] - w.lat[i - 1]) * ky, (w.lon[i] - w.lon[i - 1]) * kx);
			lengths.add(sum);
			for (String end : new String[] { key(w, 0), key(w, w.lat.length - 1) })
			{
				List<Integer> list = at.get(end);
				if (list == null)
					at.put(end, list = new ArrayList<Integer>());
				if (!list.contains(k))
					list.add(k);
			}
		}
		boolean[] used = new boolean[candidates.size()];
		while (open.size() >= 2)
		{
			// the shortest chain from one loose end to another (Dijkstra from each)
			double best = Double.POSITIVE_INFINITY;
			String bestFrom = null, bestTo = null;
			Map<String, Integer> bestVia = null;
			for (String from : open)
			{
				Map<String, Double> dist = new HashMap<String, Double>();
				Map<String, Integer> via = new HashMap<String, Integer>();
				java.util.PriorityQueue<Object[]> queue = new java.util.PriorityQueue<Object[]>((a, b) -> Double.compare((Double) a[1], (Double) b[1]));
				dist.put(from, 0.0);
				queue.add(new Object[] { from, 0.0 });
				while (!queue.isEmpty())
				{
					Object[] q = queue.poll();
					String node = (String) q[0];
					double d = (Double) q[1];
					if (d > dist.get(node) || d >= best)
						continue;
					if (!node.equals(from) && open.contains(node))
					{
						best = d;
						bestFrom = from;
						bestTo = node;
						bestVia = new HashMap<String, Integer>(via);
						continue;
					}
					List<Integer> next = at.get(node);
					if (next == null)
						continue;
					for (int k : next)
					{
						if (used[k])
							continue;
						Way w = candidates.get(k);
						String a = key(w, 0), b = key(w, w.lat.length - 1), other = a.equals(node) ? b : a;
						double nd = d + lengths.get(k);
						Double old = dist.get(other);
						if (old == null || nd < old)
						{
							dist.put(other, nd);
							via.put(other, k);
							queue.add(new Object[] { other, nd });
						}
					}
				}
			}
			if (bestFrom == null)
				break;
			// the chain, back from where it got to
			for (String node = bestTo; !node.equals(bestFrom);)
			{
				int k = bestVia.get(node);
				used[k] = true;
				found.add(candidates.get(k));
				Way w = candidates.get(k);
				String a = key(w, 0), b = key(w, w.lat.length - 1);
				node = a.equals(node) ? b : a;
			}
			open.remove(bestFrom);
			open.remove(bestTo);
		}
		return found;
	}

	/**
	 * @return the ways that can be the main circuit's: not karting and the like,
	 *         not named like exclude (a regular expression, case ignored; null or
	 *         empty for none)
	 */
	public static List<Way> racing(List<Way> all, String exclude)
	{
		Pattern rx = exclude == null || exclude.trim().isEmpty() ? null : Pattern.compile(exclude, Pattern.CASE_INSENSITIVE);
		List<Way> ways = new ArrayList<Way>();
		for (Way w : all)
			if (motorRacing(w.sport) && !w.pitLane && !(rx != null && w.name != null && rx.matcher(w.name).find()))
				ways.add(w);
		return ways;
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

	static String key(Way w, int i)
	{
		return String.format(Locale.US, "%.7f,%.7f", w.lat[i], w.lon[i]);
	}

	private static void count(Map<String, Integer> map, String key)
	{
		Integer n = map.get(key);
		map.put(key, n == null ? 1 : n + 1);
	}

	/**
	 * @param json an Overpass answer
	 * @return when OpenStreetMap's data it's from was (its osm3s timestamp_osm_base,
	 *         UTC, like 2026-12-01T22:25:57Z), or null when it doesn't say
	 */
	public static String osmTimestamp(String json)
	{
		if (json == null)
			return null;
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"timestamp_osm_base\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
		return m.find() ? m.group(1) : null;
	}
}
