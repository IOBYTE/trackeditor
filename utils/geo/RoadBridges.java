package utils.geo;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The public roads a circuit's lap uses, where OpenStreetMap has no raceway: a
 * circuit like Le Mans (Circuit de la Sarthe) runs on roads that are open the rest
 * of the year, mapped as roads, so its raceway ways stop where they meet them and
 * don't join up into a lap. Each raceway end that joins no other raceway is joined
 * to another by the shortest way along the roads between them, a way of its own,
 * so the raceways and these make the lap.
 */
public final class RoadBridges
{
	/**
	 * the roads a circuit can use: not footways, tracks or the like, nor a town's
	 * streets (residential), which would make the download many times larger
	 */
	static final String			ROADS		= "motorway|trunk|primary|secondary|tertiary|unclassified|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link|road";
	/** how far around the raceways the roads are looked for, m */
	public static final double	MARGIN		= 500;
	/** the longest a stretch of road joining two raceway ends can be, m */
	public static final double	MAX_LENGTH	= 12000;
	/** how far a raceway's end can be from a road and be on it, m: a mapper may not have joined them */
	public static final double	SNAP		= 25;

	private RoadBridges()
	{
	}

	/** @return the Overpass query for the roads in the box around the ways, MARGIN out */
	public static String query(List<Raceways.Way> ways)
	{
		double s = 90, w = 180, n = -90, e = -180;
		for (Raceways.Way way : ways)
			for (int i = 0; i < way.lat.length; i++)
			{
				s = Math.min(s, way.lat[i]);
				n = Math.max(n, way.lat[i]);
				w = Math.min(w, way.lon[i]);
				e = Math.max(e, way.lon[i]);
			}
		double dLat = MARGIN / (RacewayFit.EARTH_RADIUS * Math.PI / 180);
		double dLon = dLat / Math.max(0.1, Math.cos(Math.toRadians((s + n) / 2)));
		return String.format(Locale.US, "[out:json][timeout:120];way[\"highway\"~\"^(%s)$\"](%.6f,%.6f,%.6f,%.6f);out meta geom;", ROADS, s - dLat,
			w - dLon, n + dLat, e + dLon);
	}

	/** the roads as a graph: their points, joined where the ways share them */
	public static final class Roads
	{
		final Map<String, double[]>			points	= new HashMap<String, double[]>();
		final Map<String, List<Object[]>>	next	= new HashMap<String, List<Object[]>>();

		public boolean isEmpty()
		{
			return points.isEmpty();
		}
	}

	/** @return the roads in an Overpass answer (out geom) */
	public static Roads parse(String json) throws IOException
	{
		Roads roads = new Roads();
		Pattern kinds = Pattern.compile("^(" + ROADS + ")$");
		for (Object element : Json.array(Json.parse(json), "elements"))
		{
			if (!"way".equals(Json.string(element, "type")))
				continue;
			Map<String, Object> tags = Json.object(element, "tags");
			String highway = tags == null ? null : Json.string(tags, "highway");
			if (highway == null || !kinds.matcher(highway).matches())
				continue;
			String name = Json.string(tags, "name");
			if (name == null)
				name = Json.string(tags, "ref");
			List<Object> geometry = Json.array(element, "geometry");
			if (geometry == null)
				continue;
			String before = null;
			for (Object g : geometry)
			{
				double lat = Json.number(g, "lat"), lon = Json.number(g, "lon");
				if (Double.isNaN(lat) || Double.isNaN(lon))
				{
					before = null;
					continue;
				}
				String key = key(lat, lon);
				roads.points.put(key, new double[] { lat, lon });
				if (before != null && !before.equals(key))
				{
					double length = distance(roads.points.get(before), roads.points.get(key));
					link(roads, before, key, length, name);
					link(roads, key, before, length, name);
				}
				before = key;
			}
		}
		return roads;
	}

	private static void link(Roads roads, String from, String to, double length, String name)
	{
		roads.next.computeIfAbsent(from, k -> new ArrayList<Object[]>()).add(new Object[] { to, length, name });
	}

	static String key(double lat, double lon)
	{
		return String.format(Locale.US, "%.7f,%.7f", lat, lon);
	}

	private static double distance(double[] a, double[] b)
	{
		double ky = RacewayFit.EARTH_RADIUS * Math.PI / 180, kx = ky * Math.cos(Math.toRadians((a[0] + b[0]) / 2));
		return Math.hypot((a[0] - b[0]) * ky, (a[1] - b[1]) * kx);
	}

	/** what joining the raceways along the roads found */
	public static final class Result
	{
		/** the roads joining raceway ends, as raceway ways with their roads' name */
		public final List<Raceways.Way>	bridges	= new ArrayList<Raceways.Way>();
		/** how long they are in all, m */
		public double					length;
		/** how many raceway ends joined no other raceway, and how many are joined now */
		public int						ends, joined;
		/** the roads' names, the longest first */
		public final List<String>		names	= new ArrayList<String>();
	}

	/**
	 * @param raceways the raceways that can be the lap's (motor racing, not left out)
	 * @return the roads joining their ends that join no other raceway, each to the
	 *         nearest other along the roads (the nearest pairs first)
	 */
	public static Result bridges(List<Raceways.Way> raceways, Roads roads)
	{
		Result result = new Result();
		// the raceways' points, and their ends that no other raceway shares
		Map<String, Integer> count = new HashMap<String, Integer>();
		for (Raceways.Way w : raceways)
		{
			Set<String> own = new HashSet<String>();
			for (int i = 0; i < w.lat.length; i++)
				if (own.add(key(w.lat[i], w.lon[i])))
					count.merge(key(w.lat[i], w.lon[i]), 1, Integer::sum);
		}
		List<String> ends = new ArrayList<String>();
		Map<String, double[]> endPoint = new HashMap<String, double[]>();
		for (Raceways.Way w : raceways)
		{
			int last = w.lat.length - 1;
			if (key(w.lat[0], w.lon[0]).equals(key(w.lat[last], w.lon[last])))
				continue;
			for (int i : new int[] { 0, last })
			{
				String k = key(w.lat[i], w.lon[i]);
				if (count.get(k) == 1 && !endPoint.containsKey(k))
				{
					ends.add(k);
					endPoint.put(k, new double[] { w.lat[i], w.lon[i] });
				}
			}
		}
		result.ends = ends.size();
		if (ends.size() < 2 || roads.isEmpty())
			return result;
		// each end on the roads: its own point, or the nearest road point near it
		Map<String, String> onRoad = new HashMap<String, String>();
		for (String end : ends)
		{
			if (roads.next.containsKey(end))
			{
				onRoad.put(end, end);
				continue;
			}
			String best = null;
			double bestDistance = SNAP;
			for (Map.Entry<String, double[]> p : roads.points.entrySet())
			{
				double d = distance(endPoint.get(end), p.getValue());
				if (d <= bestDistance && roads.next.containsKey(p.getKey()))
				{
					bestDistance = d;
					best = p.getKey();
				}
			}
			if (best != null)
				onRoad.put(end, best);
		}
		// the shortest way along the roads from each end to the others
		List<Object[]> pairs = new ArrayList<Object[]>();
		Map<String, Map<String, String>> trees = new HashMap<String, Map<String, String>>();
		for (String from : onRoad.keySet())
		{
			Map<String, Double> dist = new HashMap<String, Double>();
			Map<String, String> came = new HashMap<String, String>();
			shortest(roads, onRoad.get(from), dist, came);
			trees.put(from, came);
			for (String to : onRoad.keySet())
			{
				if (to.compareTo(from) <= 0)
					continue;
				Double d = dist.get(onRoad.get(to));
				if (d != null && d > 0)
					pairs.add(new Object[] { from, to, d });
			}
		}
		pairs.sort((a, b) -> Double.compare((Double) a[2], (Double) b[2]));
		Set<String> used = new HashSet<String>();
		Map<String, Double> named = new HashMap<String, Double>();
		for (Object[] pair : pairs)
		{
			String from = (String) pair[0], to = (String) pair[1];
			if (used.contains(from) || used.contains(to))
				continue;
			used.add(from);
			used.add(to);
			// the path back from to's road point to from's, then from's end to to's
			List<String> path = new ArrayList<String>();
			Map<String, String> came = trees.get(from);
			for (String k = onRoad.get(to); k != null; k = came.get(k))
				path.add(0, k);
			List<double[]> points = new ArrayList<double[]>();
			points.add(endPoint.get(from));
			for (String k : path)
				if (!k.equals(from) && !k.equals(to))
					points.add(roads.points.get(k));
			points.add(endPoint.get(to));
			double[] lat = new double[points.size()], lon = new double[points.size()];
			for (int i = 0; i < lat.length; i++)
			{
				lat[i] = points.get(i)[0];
				lon[i] = points.get(i)[1];
			}
			String name = mostNamed(roads, path, named);
			result.bridges.add(new Raceways.Way(name, null, lat, lon));
			result.length += (Double) pair[2];
			result.joined += 2;
		}
		List<Map.Entry<String, Double>> byLength = new ArrayList<Map.Entry<String, Double>>(named.entrySet());
		byLength.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
		for (Map.Entry<String, Double> e : byLength)
			result.names.add(e.getKey());
		return result;
	}

	/** Dijkstra along the roads from start, as far as MAX_LENGTH */
	private static void shortest(Roads roads, String start, Map<String, Double> dist, Map<String, String> came)
	{
		PriorityQueue<Object[]> queue = new PriorityQueue<Object[]>((a, b) -> Double.compare((Double) a[1], (Double) b[1]));
		dist.put(start, 0.0);
		queue.add(new Object[] { start, 0.0 });
		while (!queue.isEmpty())
		{
			Object[] top = queue.poll();
			String k = (String) top[0];
			double d = (Double) top[1];
			if (d > dist.get(k))
				continue;
			List<Object[]> out = roads.next.get(k);
			if (out == null)
				continue;
			for (Object[] edge : out)
			{
				String to = (String) edge[0];
				double nd = d + (Double) edge[1];
				if (nd > MAX_LENGTH)
					continue;
				Double was = dist.get(to);
				if (was == null || nd < was)
				{
					dist.put(to, nd);
					came.put(to, k);
					queue.add(new Object[] { to, nd });
				}
			}
		}
	}

	/** @return the name of the road most of the path is on (and adds how far along each road it goes to named), or null */
	private static String mostNamed(Roads roads, List<String> path, Map<String, Double> named)
	{
		Map<String, Double> own = new HashMap<String, Double>();
		for (int i = 0; i + 1 < path.size(); i++)
			for (Object[] edge : roads.next.get(path.get(i)))
				if (edge[0].equals(path.get(i + 1)))
				{
					if (edge[2] != null)
						own.merge((String) edge[2], (Double) edge[1], Double::sum);
					break;
				}
		String best = null;
		for (Map.Entry<String, Double> e : own.entrySet())
		{
			named.merge(e.getKey(), e.getValue(), Double::sum);
			if (best == null || e.getValue() > own.get(best))
				best = e.getKey();
		}
		return best;
	}
}
