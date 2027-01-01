package utils.geo;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The ground's height along OpenStreetMap's barriers (utils.geo.Barriers), from
 * an elevation source: points along each barrier line, a few meters apart, with
 * the terrain's height there. Kept in the track's folder (SAVED) beside the
 * barriers' download, to use again without downloading, and for the sides'
 * side heights (CSR, experimental: see utils.circuit.BarrierSides.sideHeights).
 */
public final class BarrierHeights
{
	/** the file in the track's folder */
	public static final String	SAVED	= "osm_elevations.json";
	/**
	 * the most apart the points along a barrier are, m, from a source asked point by
	 * point (more with a coarser source); one that sends areas is read every
	 * AREA_SPACING m or at its resolution, as its heights cost nothing more
	 */
	public static final double	SPACING	= 5, AREA_SPACING = 1;
	/** the WGS84 equator radius, m, for the distances along a barrier */
	private static final double	RADIUS	= 6378137;

	/** a barrier line's points, degrees, and the ground's height at each, m above sea level (NaN where there's none) */
	public static final class Way
	{
		public final long		id;
		public final double[]	lat, lon, z;

		Way(long id, double[] lat, double[] lon, double[] z)
		{
			this.id = id;
			this.lat = lat;
			this.lon = lon;
			this.z = z;
		}
	}

	/** where the heights come from (ElevationSource.name), and how to credit it */
	public String				source, credit;
	/** how far apart the points along the barriers are at most, m (see spacing); NaN when the file doesn't say */
	public double				spacing			= Double.NaN;
	/**
	 * the ground's height under the road at points around the lap (latitude,
	 * longitude, m; NaN where there's none): it ties these heights to the track's,
	 * whatever source or sea level the track's heights are from (see the barrier
	 * dialog's ground)
	 */
	public final List<double[]>	road			= new ArrayList<double[]>();
	/** the barriers by their OpenStreetMap way id */
	public final Map<Long, Way>	ways			= new LinkedHashMap<Long, Way>();

	/**
	 * the surveys the heights along the barriers are from and when they were
	 * (ElevationSource.surveyed), with how many points each; kept in the file, none when
	 * it was made before they were
	 */
	public final Map<String, Integer>	surveys	= new LinkedHashMap<String, Integer>();

	/** what failed in the last download and was done without, a sentence each (ElevationSource.Sampled.problems); not kept in the file */
	public final List<String>	problems	= new ArrayList<String>();

	/** @return the heights kept in the file, or null when there's none or it can't be read */
	public static BarrierHeights read(File file)
	{
		if (file == null || !file.isFile())
			return null;
		try
		{
			Object root = Json.parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
			BarrierHeights h = new BarrierHeights();
			h.source = Json.string(root, "source");
			h.credit = Json.string(root, "credit");
			h.spacing = Json.number(root, "spacing");
			List<Object> road = Json.array(root, "road");
			if (road != null)
				for (Object point : road)
				{
					@SuppressWarnings("unchecked")
					List<Object> p = (List<Object>) point;
					h.road.add(new double[] { ((Number) p.get(0)).doubleValue(), ((Number) p.get(1)).doubleValue(),
						p.size() > 2 && p.get(2) instanceof Number ? ((Number) p.get(2)).doubleValue() : Double.NaN });
				}
			for (Object survey : Json.array(root, "surveys"))
				h.surveys.put(Json.string(survey, "survey"), (int) Json.number(survey, "points"));
			for (Object way : Json.array(root, "ways"))
			{
				List<Object> points = Json.array(way, "points");
				double[] lat = new double[points.size()], lon = new double[points.size()], z = new double[points.size()];
				for (int i = 0; i < lat.length; i++)
				{
					@SuppressWarnings("unchecked")
					List<Object> p = (List<Object>) points.get(i);
					lat[i] = ((Number) p.get(0)).doubleValue();
					lon[i] = ((Number) p.get(1)).doubleValue();
					z[i] = p.size() > 2 && p.get(2) instanceof Number ? ((Number) p.get(2)).doubleValue() : Double.NaN;
				}
				long id = (long) Json.number(way, "id");
				h.ways.put(id, new Way(id, lat, lon, z));
			}
			return h;
		}
		catch (IOException | RuntimeException e)
		{
			return null;
		}
	}

	/** Writes the heights to the file, as read reads them (the height null where there's none). */
	public void write(File file) throws IOException
	{
		StringBuilder s = new StringBuilder("{\n");
		s.append("\"source\": ").append(quote(source)).append(",\n");
		s.append("\"credit\": ").append(quote(credit)).append(",\n");
		if (!Double.isNaN(spacing))
			s.append("\"spacing\": ").append(String.format(Locale.US, "%.3f", spacing)).append(",\n");
		if (!road.isEmpty())
		{
			s.append("\"road\": [");
			for (int i = 0; i < road.size(); i++)
			{
				double[] p = road.get(i);
				s.append(i == 0 ? "" : ", ").append(String.format(Locale.US, "[%.7f, %.7f, %s]", p[0], p[1],
					Double.isNaN(p[2]) ? "null" : String.format(Locale.US, "%.3f", p[2])));
			}
			s.append("],\n");
		}
		if (!surveys.isEmpty())
		{
			s.append("\"surveys\": [");
			boolean first = true;
			for (Map.Entry<String, Integer> e : surveys.entrySet())
			{
				s.append(first ? "" : ", ").append("{\"survey\": ").append(quote(e.getKey())).append(", \"points\": ").append(e.getValue()).append("}");
				first = false;
			}
			s.append("],\n");
		}
		s.append("\"ways\": [");
		boolean firstWay = true;
		for (Way w : ways.values())
		{
			s.append(firstWay ? "\n" : ",\n").append("{\"id\": ").append(w.id).append(", \"points\": [");
			firstWay = false;
			for (int i = 0; i < w.lat.length; i++)
				s.append(i == 0 ? "" : ", ").append(String.format(Locale.US, "[%.7f, %.7f, %s]", w.lat[i], w.lon[i],
					Double.isNaN(w.z[i]) ? "null" : String.format(Locale.US, "%.3f", w.z[i])));
			s.append("]}");
		}
		s.append("\n]\n}\n");
		Files.write(file.toPath(), s.toString().getBytes(StandardCharsets.UTF_8));
	}

	private static String quote(String text)
	{
		if (text == null)
			return "null";
		return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
	}

	/**
	 * @return whether it has heights for every one of the barriers, and for the road
	 *         at those points (latitudes, longitudes; null for none), from the source
	 */
	public boolean covers(List<Barriers.Barrier> barriers, ElevationSource from, double[] roadLat, double[] roadLon)
	{
		if (from != null && (!from.name.equals(source) || !denseEnough(from)))
			return false;
		for (Barriers.Barrier b : barriers)
			if (!ways.containsKey(b.id))
				return false;
		return roadLat == null || sameRoad(roadLat, roadLon);
	}

	/** @return the most apart the points along a barrier are from the source, m */
	public static double spacing(ElevationSource from)
	{
		return from.sendsAreas() ? Math.max(AREA_SPACING, from.resolution) : Math.max(SPACING, from.spacing);
	}

	/**
	 * @return whether the barriers' points are as close as the source's spacing
	 *         asks (a file that doesn't say has the spacing points were asked for at
	 *         before areas were read)
	 */
	private boolean denseEnough(ElevationSource from)
	{
		double had = Double.isNaN(spacing) ? Math.max(SPACING, from.spacing) : spacing;
		return had <= spacing(from) + 1e-6;
	}

	/** @return whether the road's heights are at these points (to about 10 cm) */
	private boolean sameRoad(double[] lat, double[] lon)
	{
		if (road.size() != lat.length)
			return false;
		for (int i = 0; i < lat.length; i++)
			if (Math.abs(road.get(i)[0] - lat[i]) > 1e-6 || Math.abs(road.get(i)[1] - lon[i]) > 1e-6)
				return false;
		return true;
	}

	/**
	 * Downloads the ground's heights along the barriers that it hasn't got yet
	 * (all of them when they're from another source), and under the road at the
	 * points (latitudes, longitudes; null for none) when it hasn't got them there,
	 * adding them to these.
	 *
	 * @return how many points were asked for
	 */
	public int download(List<Barriers.Barrier> barriers, ElevationSource from, double[] roadLat, double[] roadLon, EdgeHeights.Progress progress)
		throws IOException
	{
		if (!from.name.equals(source))
		{
			ways.clear();
			road.clear();
			surveys.clear();
		}
		// the barriers again, closer together: the road's heights are the same
		else if (!denseEnough(from))
		{
			ways.clear();
			surveys.clear();
		}
		source = from.name;
		credit = from.credit;
		double spacing = spacing(from);
		this.spacing = spacing;
		List<double[][]> lines = new ArrayList<double[][]>();
		List<Long> ids = new ArrayList<Long>();
		int count = 0;
		for (Barriers.Barrier b : barriers)
		{
			if (ways.containsKey(b.id) || ids.contains(b.id))
				continue;
			double[][] line = along(b.lat, b.lon, spacing);
			lines.add(line);
			ids.add(b.id);
			count += line[0].length;
		}
		int roadCount = roadLat == null || sameRoad(roadLat, roadLon) ? 0 : roadLat.length;
		if (count == 0 && roadCount == 0)
			return 0;
		double[] lat = new double[count + roadCount], lon = new double[lat.length];
		int k = 0;
		for (double[][] line : lines)
			for (int i = 0; i < line[0].length; i++, k++)
			{
				lat[k] = line[0][i];
				lon[k] = line[1][i];
			}
		for (int i = 0; i < roadCount; i++, k++)
		{
			lat[k] = roadLat[i];
			lon[k] = roadLon[i];
		}
		// the finest data there is: the source's, or a finer one's where it has only coarser
		ElevationSource.Sampled got = from.finest(lat, lon, progress);
		problems.clear();
		problems.addAll(got.problems);
		double[] z = got.heights;
		for (int i = 0; i < count; i++)
			if (got.surveys[i] != null)
				surveys.merge(got.surveys[i], 1, Integer::sum);
		Map<String, Integer> most = ElevationSource.mostFirst(surveys);
		surveys.clear();
		surveys.putAll(most);
		// (the source stays the one chosen, which kept heights are checked against; the credit is every one used)
		credit = got.credit();
		k = 0;
		for (int l = 0; l < lines.size(); l++)
		{
			double[][] line = lines.get(l);
			double[] wz = new double[line[0].length];
			System.arraycopy(z, k, wz, 0, wz.length);
			k += wz.length;
			ways.put(ids.get(l), new Way(ids.get(l), line[0], line[1], wz));
		}
		if (roadCount > 0)
		{
			road.clear();
			for (int i = 0; i < roadCount; i++)
				road.add(new double[] { roadLat[i], roadLon[i], z[count + i] });
		}
		return lat.length;
	}

	/** @return the barrier's points with more between them, no more than spacing (m) apart: latitudes, longitudes */
	static double[][] along(double[] lat, double[] lon, double spacing)
	{
		List<double[]> points = new ArrayList<double[]>();
		for (int i = 0; i < lat.length; i++)
		{
			if (i > 0)
			{
				double k = Math.cos(Math.toRadians((lat[i] + lat[i - 1]) / 2));
				double dn = Math.toRadians(lat[i] - lat[i - 1]) * RADIUS, de = Math.toRadians(lon[i] - lon[i - 1]) * RADIUS * k;
				int pieces = (int) Math.ceil(Math.hypot(dn, de) / spacing);
				for (int j = 1; j < pieces; j++)
				{
					double t = (double) j / pieces;
					points.add(new double[] { lat[i - 1] + (lat[i] - lat[i - 1]) * t, lon[i - 1] + (lon[i] - lon[i - 1]) * t });
				}
			}
			points.add(new double[] { lat[i], lon[i] });
		}
		double[][] out = new double[2][points.size()];
		for (int i = 0; i < points.size(); i++)
		{
			out[0][i] = points.get(i)[0];
			out[1][i] = points.get(i)[1];
		}
		return out;
	}
}
