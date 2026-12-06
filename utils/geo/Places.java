package utils.geo;

import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Finds places by name with OpenStreetMap's place search (Nominatim): a circuit's
 * name, to search for its raceways there. Nominatim asks for no more than one
 * search a second and a user agent that says who's asking (Web does), so it's
 * only asked when the user asks.
 */
public final class Places
{
	/** OpenStreetMap's place search */
	public static final String	NOMINATIM	= "https://nominatim.openstreetmap.org/search";
	public static String		service		= NOMINATIM;

	public static final class Place
	{
		/** its full name: the place, then the places it's in */
		public final String	name;
		public final double	lat, lon;
		/** what OpenStreetMap says it is, like "leisure track" or "highway raceway" */
		public final String	kind;
		/** a circuit layout's relation id (route=raceway), 0 when it's another kind of place */
		public long			layout;

		Place(String name, double lat, double lon, String kind)
		{
			this.name = name;
			this.lat = lat;
			this.lon = lon;
			this.kind = kind;
		}

		/** @return whether it's a race track: a raceway, a track or a motorsport venue */
		public boolean isTrack()
		{
			String first = name.split(",")[0];
			if (kind != null && kind.matches("(?i).*\\b(raceway|track|motor|motorsport|racing|circuit)\\b.*"))
				return true;
			// named like a track, and a kind of thing a track could be (not a bus stop or a road named after it)
			return !(kind != null && kind.matches("(?i)^(highway|railway|public_transport|place|amenity|shop|boundary|office)\\b.*"))
				&& first.matches("(?i).*\\b(raceway|speedway|circuit|circuito|circuit de|autodromo|aut\u00f3dromo|ring|motorsport|motor ?park|race ?track)\\b.*");
		}

		@Override
		public String toString()
		{
			return name;
		}
	}

	private Places()
	{
	}

	/**
	 * @return the places named like name: race tracks first, then as OpenStreetMap
	 *         ranks them; their names in English where OpenStreetMap has them
	 *         (name:en), else as they're named there
	 */
	public static List<Place> search(String name) throws IOException
	{
		String url = service + "?format=jsonv2&limit=10&accept-language=en&q=" + URLEncoder.encode(name.trim(), "UTF-8");
		return parse(Web.text(Web.get(url)));
	}

	/** the name keys a layout is looked for by: its name, in any language, and its other names */
	private static final String				NAME_KEYS	= "(name|alt_name|official_name|short_name|loc_name|old_name|int_name|nat_name|reg_name)(:.*)?";

	/**
	 * the circuit layouts (route=raceway and type=circuit relations), downloaded
	 * once and kept: their names as looked for, the name shown, their relation's
	 * id and their center
	 */
	private static List<Object[]>			layouts		= null;

	/** how long the layouts kept on disk are used before they're downloaded again, ms: a week */
	private static final long				KEEP		= 7L * 24 * 60 * 60 * 1000;

	/** how long each try at downloading the layouts waits, s: the user is waiting on Find */
	private static final int				READ		= 30;

	/**
	 * @return the circuit layouts (route=raceway and type=circuit relations) with all of name's
	 *         words in one of their names (name, alt_name and the like, in any
	 *         language), case and accents ignored: OpenStreetMap's place search
	 *         leaves these out, so a circuit known by its layout's name (Circuit des
	 *         24 Heures du Mans) isn't found there
	 */
	public static List<Place> searchLayouts(String name) throws IOException
	{
		return searchLayouts(name, null);
	}

	/**
	 * All of OpenStreetMap's layouts (a few hundred) are downloaded with their
	 * centers the first time, kept on disk for a week, and looked through here: a
	 * search of their names on the Overpass server takes it through all its
	 * relations, and can run out of time.
	 *
	 * @param received told how much has arrived (Raceways.overpass), or null
	 */
	public static List<Place> searchLayouts(String name, Web.Received received) throws IOException
	{
		return match(name, layouts(received));
	}

	/**
	 * @return the layouts named like name when they're known (downloaded before,
	 *         in this run or in the last week), without asking the server; null
	 *         when they aren't
	 */
	public static List<Place> knownLayouts(String name)
	{
		List<Object[]> known = kept(false);
		return known == null ? null : match(name, known);
	}

	/** downloads the layouts, when they aren't known, for the next search */
	public static void fetchLayouts()
	{
		try
		{
			layouts(null);
		}
		catch (IOException e)
		{
			// not now: the next search asks again
		}
	}

	private static List<Place> match(String name, List<Object[]> all)
	{
		List<String> words = new ArrayList<String>();
		for (String w : plain(name).split("[^\\p{L}\\p{N}]+"))
			if (!w.isEmpty())
				words.add(w);
		List<Place> places = new ArrayList<Place>();
		if (words.isEmpty())
			return places;
		for (Object[] layout : all)
		{
			boolean found = false;
			for (String n : (List<String>) layout[0])
			{
				boolean every = true;
				for (String w : words)
					every &= n.contains(w);
				found |= every;
			}
			if (!found)
				continue;
			double[] at = (double[]) layout[3];
			Place place = new Place((String) layout[1] + ", circuit layout", at[0], at[1], "route raceway");
			place.layout = (Long) layout[2];
			places.add(place);
			if (places.size() == MAX_LAYOUTS)
				break;
		}
		return places;
	}

	/** @return the layouts: kept (in this run, or on disk from the last week) or downloaded */
	private static synchronized List<Object[]> layouts(Web.Received received) throws IOException
	{
		List<Object[]> known = kept(false);
		if (known != null)
			return known;
		String json;
		try
		{
			json = Raceways.overpass("[out:json][timeout:60];(relation[\"route\"=\"raceway\"];relation[\"type\"=\"circuit\"];);out tags center;",
				READ, received);
		}
		catch (IOException e)
		{
			// none now: older ones, if there are, will do for the rest of this run
			known = kept(true);
			if (known != null)
				return layouts = known;
			throw e;
		}
		layouts = parseLayouts(json);
		try
		{
			File file = keptFile();
			file.getParentFile().mkdirs();
			Files.write(file.toPath(), json.getBytes(StandardCharsets.UTF_8));
		}
		catch (IOException | RuntimeException e)
		{
			// not kept: downloaded again next run
		}
		return layouts;
	}

	/**
	 * @param old whether layouts kept on disk longer than a week will do
	 * @return the layouts known without asking the server, or null
	 */
	private static synchronized List<Object[]> kept(boolean old)
	{
		if (layouts != null)
			return layouts;
		try
		{
			File file = keptFile();
			if (!file.isFile() || !old && System.currentTimeMillis() - file.lastModified() > KEEP)
				return null;
			List<Object[]> read = parseLayouts(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
			if (read.isEmpty())
				return null;
			if (!old)
				layouts = read;
			return read;
		}
		catch (IOException | RuntimeException e)
		{
			return null;
		}
	}

	/** @return where the layouts are kept: with the editor's other downloads */
	private static File keptFile()
	{
		return new File(new File(System.getProperty("user.home"), ".trackeditor"), "circuit-layouts.json");
	}

	/** the most layouts a search shows */
	private static final int	MAX_LAYOUTS	= 20;

	/** @return the layouts in an Overpass answer (out tags center): their names as looked for, the name shown, their id and center */
	private static List<Object[]> parseLayouts(String json) throws IOException
	{
		List<Object[]> found = new ArrayList<Object[]>();
		for (Object element : Json.array(Json.parse(json), "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			Object center = Json.object(element, "center");
			if (tags == null || center == null)
				continue;
			double lat = Json.number(center, "lat"), lon = Json.number(center, "lon");
			if (Double.isNaN(lat) || Double.isNaN(lon))
				continue;
			List<String> names = new ArrayList<String>();
			for (Map.Entry<String, Object> tag : tags.entrySet())
				if (tag.getKey().matches(NAME_KEYS) && tag.getValue() instanceof String)
					for (String value : ((String) tag.getValue()).split(";"))
						names.add(plain(value));
			if (names.isEmpty())
				continue;
			// in English where it has a name in English (or an international one), else its name
			String shown = Json.string(tags, "name:en");
			if (shown == null)
				shown = Json.string(tags, "int_name");
			if (shown == null)
				shown = Json.string(tags, "name");
			found.add(new Object[] { names, shown == null ? "Circuit layout" : shown, (long) Json.number(element, "id"), new double[] { lat, lon } });
		}
		return found;
	}

	/** @return the text in lower case, without its accents: as names are compared */
	private static String plain(String text)
	{
		return java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
	}

	public static List<Place> parse(String json) throws IOException
	{
		Object root = Json.parse(json);
		List<Place> tracks = new ArrayList<Place>(), others = new ArrayList<Place>();
		if (!(root instanceof List))
			return tracks;
		for (Object o : (List<?>) root)
		{
			double lat = Json.number(o, "lat"), lon = Json.number(o, "lon");
			if (Double.isNaN(lat) || Double.isNaN(lon))
				continue;
			String name = Json.string(o, "display_name");
			String category = Json.string(o, "category"), type = Json.string(o, "type");
			if (category == null)
				category = Json.string(o, "class");
			String kind = ((category == null ? "" : category) + " " + (type == null ? "" : type)).trim().toLowerCase(Locale.ROOT);
			Place place = new Place(name == null ? String.format(Locale.US, "%.5f, %.5f", lat, lon) : name, lat, lon, kind);
			(place.isTrack() ? tracks : others).add(place);
		}
		tracks.addAll(others);
		return tracks;
	}
}
