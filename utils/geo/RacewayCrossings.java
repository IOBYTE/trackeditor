package utils.geo;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Finds places where raceway center lines cross roads or other raceways. Unlike
 * RoadBridges, this class detects geometric crossings; it does not join track ends.
 * OSM bridge, tunnel and layer tags are used to tell which way is above the other;
 * an untagged way is at layer 0, as in OSM. Intersections where neither way is
 * tagged are retained as UNKNOWN, not guessed to be grade-separated.
 */
public final class RacewayCrossings
{
	/** Nearby road and track classes included in the crossing download. */
	private static final String HIGHWAYS = "motorway|trunk|primary|secondary|tertiary|unclassified|residential|service|road|"
		+ "motorway_link|trunk_link|primary_link|secondary_link|tertiary_link|living_street|track|raceway";

	/** How far beyond the raceways to download other ways, in metres. */
	public static final double MARGIN = 500;

	private RacewayCrossings()
	{
	}

	/** @return an Overpass query for roads and tracks around the supplied raceways. */
	public static String query(List<Raceways.Way> raceways)
	{
		if (raceways == null || raceways.isEmpty())
			throw new IllegalArgumentException("No raceways supplied");
		double south = 90, west = 180, north = -90, east = -180;
		for (Raceways.Way way : raceways)
			for (int i = 0; i < way.lat.length; i++)
			{
				south = Math.min(south, way.lat[i]);
				north = Math.max(north, way.lat[i]);
				west = Math.min(west, way.lon[i]);
				east = Math.max(east, way.lon[i]);
			}
		double dLat = MARGIN / (RacewayFit.EARTH_RADIUS * Math.PI / 180);
		double dLon = dLat / Math.max(0.1, Math.cos(Math.toRadians((south + north) / 2)));
		String box = String.format(Locale.US, "(%.6f,%.6f,%.6f,%.6f)", south - dLat, west - dLon, north + dLat, east + dLon);
		return "[out:json][timeout:120];way[\"highway\"~\"^(" + HIGHWAYS + ")$\"]" + box + ";out geom;";
	}

	/** One OSM way and the tags needed to classify its vertical position. */
	public static final class Feature
	{
		public final long id;
		public final String name, highway, bridge, tunnel;
		public final int layer;
		public final boolean hasLayer;
		public final double[] lat, lon;

		Feature(long id, String name, String highway, String bridge, String tunnel, int layer, boolean hasLayer, double[] lat, double[] lon)
		{
			this.id = id;
			this.name = name;
			this.highway = highway;
			this.bridge = bridge;
			this.tunnel = tunnel;
			this.layer = layer;
			this.hasLayer = hasLayer;
			this.lat = lat;
			this.lon = lon;
		}

		/** @return an estimated relative level, or null when OSM gives no clue. */
		public Integer level()
		{
			// bridge/tunnel is more informative than the common layer=0 tag.
			if (hasLayer && layer != 0)
				return layer;
			if (yes(bridge))
				return 1;
			if (yes(tunnel))
				return -1;
			return hasLayer ? Integer.valueOf(layer) : null;
		}
	}

	/** A crossing between two OSM ways. */
	public static final class Crossing
	{
		/** ABOVE, BELOW, or UNKNOWN when tags do not establish vertical order. */
		public enum Relation { ABOVE, BELOW, UNKNOWN }
		public final long firstWayId, secondWayId;
		public final String firstName, secondName, firstHighway, secondHighway;
		public final double latitude, longitude;
		/** The relation of the first way to the second. */
		public final Relation firstWay;

		/** @return the OSM way above, or 0 when the crossing's vertical order is unknown. */
		public long aboveWayId()
		{
			return firstWay == Relation.ABOVE ? firstWayId : firstWay == Relation.BELOW ? secondWayId : 0;
		}

		/** @return the OSM way below, or 0 when the crossing's vertical order is unknown. */
		public long belowWayId()
		{
			return firstWay == Relation.ABOVE ? secondWayId : firstWay == Relation.BELOW ? firstWayId : 0;
		}

		Crossing(Feature a, Feature b, double lat, double lon)
		{
			firstWayId = a.id;
			secondWayId = b.id;
			firstName = a.name;
			secondName = b.name;
			firstHighway = a.highway;
			secondHighway = b.highway;
			latitude = lat;
			longitude = lon;
			Integer al = a.level(), bl = b.level();
			// OSM's ways are at layer 0 unless tagged: a road tagged as a tunnel under an
			// untagged track is below it (one of the two tagged is enough)
			if (al == null && bl != null)
				al = Integer.valueOf(0);
			else if (bl == null && al != null)
				bl = Integer.valueOf(0);
			firstWay = al == null || bl == null || al.intValue() == bl.intValue() ? Relation.UNKNOWN
				: al.intValue() > bl.intValue() ? Relation.ABOVE : Relation.BELOW;
		}
	}

	/** @return the highway ways, including their bridge/tunnel/layer tags, in an Overpass answer. */
	public static List<Feature> parse(String json) throws IOException
	{
		List<Feature> features = new ArrayList<Feature>();
		for (Object element : Json.array(Json.parse(json), "elements"))
		{
			if (!"way".equals(Json.string(element, "type")))
				continue;
			Map<String, Object> tags = Json.object(element, "tags");
			String highway = tags == null ? null : Json.string(tags, "highway");
			if (highway == null || !("|" + HIGHWAYS + "|").contains("|" + highway + "|"))
				continue;
			List<Object> geometry = Json.array(element, "geometry");
			if (geometry == null || geometry.size() < 2)
				continue;
			double[] lat = new double[geometry.size()], lon = new double[geometry.size()];
			boolean valid = true;
			for (int i = 0; i < geometry.size(); i++)
			{
				lat[i] = Json.number(geometry.get(i), "lat");
				lon[i] = Json.number(geometry.get(i), "lon");
				valid &= !Double.isNaN(lat[i]) && !Double.isNaN(lon[i]);
			}
			if (!valid)
				continue;
			String layerTag = Json.string(tags, "layer");
			int layer = 0;
			boolean hasLayer = false;
			if (layerTag != null)
				try
				{
					layer = Integer.parseInt(layerTag.trim());
					hasLayer = true;
				}
				catch (NumberFormatException ignored)
				{
				}
			features.add(new Feature((long) Json.number(element, "id"), Json.string(tags, "name"), highway,
				Json.string(tags, "bridge"), Json.string(tags, "tunnel"), layer, hasLayer, lat, lon));
		}
		return features;
	}

	/**
	 * Finds every segment intersection involving at least one raceway. Intersections
	 * at shared OSM endpoints are ignored. A pair of ways is reported once per
	 * distinct crossing coordinate.
	 */
	public static List<Crossing> find(List<Feature> features)
	{
		List<Crossing> found = new ArrayList<Crossing>();
		Set<String> seen = new HashSet<String>();
		for (int i = 0; i < features.size(); i++)
		{
			Feature a = features.get(i);
			for (int j = i + 1; j < features.size(); j++)
			{
				Feature b = features.get(j);
				if (a.id == b.id || (!"raceway".equals(a.highway) && !"raceway".equals(b.highway)))
					continue;
				for (int ai = 0; ai + 1 < a.lat.length; ai++)
					for (int bi = 0; bi + 1 < b.lat.length; bi++)
					{
						double[] p = intersection(a, ai, b, bi);
						if (p == null || endpoint(p[0], p[1], a, ai) && endpoint(p[0], p[1], b, bi))
							continue;
						String key = Math.min(a.id, b.id) + ":" + Math.max(a.id, b.id) + ":" + String.format(Locale.US, "%.6f,%.6f", p[0], p[1]);
						if (seen.add(key))
							found.add(new Crossing(a, b, p[0], p[1]));
					}
			}
		}
		return found;
	}

	private static boolean endpoint(double lat, double lon, Feature w, int segment)
	{
		return same(lat, lon, w.lat[segment], w.lon[segment]) || same(lat, lon, w.lat[segment + 1], w.lon[segment + 1]);
	}

	private static boolean same(double a, double b, double c, double d)
	{
		return Math.abs(a - c) < 1e-7 && Math.abs(b - d) < 1e-7;
	}

	/** Segment intersection in a local equirectangular plane; returns lat/lon. */
	private static double[] intersection(Feature a, int ai, Feature b, int bi)
	{
		double lat0 = (a.lat[ai] + a.lat[ai + 1] + b.lat[bi] + b.lat[bi + 1]) / 4;
		double ky = Math.PI * RacewayFit.EARTH_RADIUS / 180, kx = ky * Math.cos(Math.toRadians(lat0));
		double ax = a.lon[ai] * kx, ay = a.lat[ai] * ky;
		double rx = (a.lon[ai + 1] - a.lon[ai]) * kx, ry = (a.lat[ai + 1] - a.lat[ai]) * ky;
		double cx = b.lon[bi] * kx, cy = b.lat[bi] * ky;
		double sx = (b.lon[bi + 1] - b.lon[bi]) * kx, sy = (b.lat[bi + 1] - b.lat[bi]) * ky;
		double cross = rx * sy - ry * sx;
		if (Math.abs(cross) < 1e-8)
			return null;
		double qx = cx - ax, qy = cy - ay;
		double t = (qx * sy - qy * sx) / cross, u = (qx * ry - qy * rx) / cross;
		if (t <= 1e-7 || t >= 1 - 1e-7 || u <= 1e-7 || u >= 1 - 1e-7)
			return null;
		return new double[] { (ay + t * ry) / ky, (ax + t * rx) / kx };
	}

	private static boolean yes(String value)
	{
		return value != null && !value.equalsIgnoreCase("no") && !value.equalsIgnoreCase("false") && !value.equals("0");
	}
}
