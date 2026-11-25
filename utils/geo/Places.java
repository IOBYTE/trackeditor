package utils.geo;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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

	/** @return the places named like name: race tracks first, then as OpenStreetMap ranks them */
	public static List<Place> search(String name) throws IOException
	{
		String url = service + "?format=jsonv2&limit=10&q=" + URLEncoder.encode(name.trim(), "UTF-8");
		return parse(Web.text(Web.get(url)));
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
