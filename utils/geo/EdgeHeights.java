package utils.geo;

import java.io.File;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * Heights for the edges of a 2D TUM track (center line and widths) from the USGS
 * 3D Elevation Program's terrain (the United States only; public domain), placed
 * on the earth by a RacewayFit. Sampled a little inside each edge, as TUMFTM's
 * tools/tum_add_elevation.py does, so a wall or a bank beside the road doesn't
 * lift it.
 */
public final class EdgeHeights
{
	public static final String	USGS		= "https://elevation.nationalmap.gov/arcgis/rest/services/3DEPElevation/ImageServer/getSamples";
	/** USGS's point service: one point a request, for when getSamples won't answer */
	public static final String	EPQS		= "https://epqs.nationalmap.gov/v1/json";
	/** the services used: USGS and EPQS (a test can point them elsewhere) */
	public static String		service		= USGS, pointService = EPQS;
	/** points per request */
	private static final int	BATCH		= 50;

	/** reports how far the download is, and whether to go on */
	public interface Progress
	{
		/** @return false to stop */
		boolean done(int count, int of);
	}

	/** the left and right edges' heights, m, and how many were missing (filled from their neighbors) */
	public double[]	left, right;
	public int		missing, sampled;
	/** the points sampled across the raceway, as the track's center line is far from it */
	public int		onRaceway;
	/** the points sampled where the track is, as there's no raceway near them */
	public int		farFromRaceway;

	private EdgeHeights()
	{
	}

	/**
	 * @param x, y the center line, m, in the file's frame
	 * @param wr, wl the widths to the right and left, m
	 * @param inset sample this far inside each edge, m
	 * @param spacing sample about this far apart along each edge, m (the points
	 *            between get heights interpolated); 0 for every point
	 * @param source where the heights come from
	 */
	public static EdgeHeights edges(double[] x, double[] y, double[] wr, double[] wl, RacewayFit fit, double inset, double spacing,
									ElevationSource source, Progress progress) throws IOException
	{
		int n = x.length;
		// the edges' places in the map frame: across the track from its center line,
		// or where that's far from the raceway (the file has another layout there),
		// across the raceway, so the heights are the road's and not what's beside it
		double[][] l = new double[n][], r = new double[n][];
		double cos = Math.cos(fit.theta), sin = Math.sin(fit.theta);
		EdgeHeights h = new EdgeHeights();
		for (int i = 0; i < n; i++)
		{
			int a = (i + n - 1) % n, b = (i + 1) % n;
			double hx = x[b] - x[a], hy = y[b] - y[a], len = Math.hypot(hx, hy);
			double nx = len > 0 ? -hy / len : 0, ny = len > 0 ? hx / len : 0;
			double mx = cos * nx - sin * ny, my = sin * nx + cos * ny;
			double il = Math.max(0, wl[i] - inset) * fit.scale, ir = Math.max(0, wr[i] - inset) * fit.scale;
			double[] c = fit.toMap(x[i], y[i]);
			// a raceway farther than FAR isn't this road: keep the track's own place
			if (fit.distance != null && fit.distance[i] > RacewayFit.OFF && fit.distance[i] <= RacewayFit.FAR && fit.nearest[i] >= 0)
			{
				c = fit.raceway[fit.nearest[i]];
				h.onRaceway++;
			}
			else if (fit.distance != null && fit.distance[i] > RacewayFit.FAR)
				h.farFromRaceway++;
			l[i] = new double[] { c[0] + mx * il, c[1] + my * il };
			r[i] = new double[] { c[0] - mx * ir, c[1] - my * ir };
		}
		boolean[] pick = new boolean[n];
		double along = 0;
		for (int i = 0; i < n; i++)
		{
			if (i > 0)
				along += Math.hypot(x[i] - x[i - 1], y[i] - y[i - 1]);
			if (i == 0 || spacing <= 0 || along >= spacing)
			{
				pick[i] = true;
				along = 0;
			}
		}
		int count = 0;
		for (boolean p : pick)
			if (p)
				count++;
		int[] index = new int[count];
		double[] lat = new double[2 * count], lon = new double[2 * count];
		for (int i = 0, k = 0; i < n; i++)
		{
			if (!pick[i])
				continue;
			index[k] = i;
			double[] ll = fit.mapToLatLon(l[i][0], l[i][1]);
			lat[k] = ll[0];
			lon[k] = ll[1];
			ll = fit.mapToLatLon(r[i][0], r[i][1]);
			lat[count + k] = ll[0];
			lon[count + k] = ll[1];
			k++;
		}
		double[] z = source.heights(lat, lon, progress);
		h.sampled = 2 * count;
		double[] zl = new double[count], zr = new double[count];
		System.arraycopy(z, 0, zl, 0, count);
		System.arraycopy(z, count, zr, 0, count);
		for (double v : z)
			if (Double.isNaN(v))
				h.missing++;
		if (h.missing == z.length)
			throw new IOException("no heights: " + source.name + " has no terrain here");
		h.left = spread(fill(zl), index, x, y);
		h.right = spread(fill(zr), index, x, y);
		return h;
	}

	/**
	 * @return whether USGS's 3DEP terrain may be there: the United States and its
	 *         territories, as rough boxes (the service fails on a point outside, rather
	 *         than answering that it has no data)
	 */
	public static boolean covers(double lat, double lon)
	{
		double[][] boxes = {
			{ 24, 50, -125, -66 },		// the 48 states
			{ 51, 72, -180, -129 },		// Alaska
			{ 51, 54, 172, 180 },		// the far Aleutians
			{ 18, 23, -161, -154 },		// Hawaii
			{ 17.5, 18.8, -68, -64 },	// Puerto Rico and the Virgin Islands
			{ 13, 21, 144, 146.5 },		// Guam and the Northern Marianas
			{ -15, -14, -171.5, -168 } };	// American Samoa
		for (double[] b : boxes)
			if (lat >= b[0] && lat <= b[1] && lon >= b[2] && lon <= b[3])
				return true;
		return false;
	}

	/** @return the heights (NaN where there's none) at points given as latitude and longitude, degrees */
	public static double[] usgs(double[] lat, double[] lon, Progress progress) throws IOException
	{
		double[] z = new double[lat.length];
		java.util.Arrays.fill(z, Double.NaN);
		boolean[] onePoint = { false };
		for (int s = 0; s < lat.length; s += BATCH)
		{
			int e = Math.min(lat.length, s + BATCH);
			if (onePoint[0])
				for (int i = s; i < e; i++)
					z[i] = point(lat[i], lon[i]);
			else
				sample(lat, lon, s, e, z, onePoint);
			if (progress != null && !progress.done(e, lat.length))
				throw new IOException("cancelled");
		}
		return z;
	}

	/**
	 * The heights of points s to e (not included) into z. A request the service
	 * refuses is split in two and asked again, as one too long for it (or with a
	 * point it can't take) is refused whole; a single point it refuses has none.
	 */
	private static void sample(double[] lat, double[] lon, int s, int e, double[] z, boolean[] onePoint) throws IOException
	{
		if (onePoint[0])
		{
			for (int i = s; i < e; i++)
				z[i] = point(lat[i], lon[i]);
			return;
		}
		StringBuilder points = new StringBuilder("{\"points\":[");
		int[] ids = new int[e - s];
		int count = 0;
		for (int i = s; i < e; i++)
		{
			// a point that isn't one has no height
			if (!(Math.abs(lat[i]) <= 90) || !(Math.abs(lon[i]) <= 180))
				continue;
			points.append(count > 0 ? "," : "").append(String.format(Locale.US, "[%.7f,%.7f]", lon[i], lat[i]));
			ids[count++] = i;
		}
		if (count == 0)
			return;
		points.append("],\"spatialReference\":{\"wkid\":4326}}");
		String url = service + "?geometryType=esriGeometryMultipoint&returnFirstValueOnly=true&f=json&geometry="
			+ URLEncoder.encode(points.toString(), "UTF-8");
		Object answer;
		String refused = null;
		try
		{
			answer = Json.parse(Web.text(Web.getOnce(url)));
			Object error = Json.object(answer, "error");
			if (error != null)
				refused = message(error);
		}
		catch (IOException ex)
		{
			if ("cancelled".equals(ex.getMessage()))
				throw ex;
			String m = ex.getMessage() == null ? ex.toString() : ex.getMessage();
			// a request too long can be refused before it reaches the service (HTTP 4xx),
			// or be too much for it (its gateway gives up: HTTP 5xx, or no answer in time)
			boolean tooMuch = m.startsWith("HTTP 4") || m.startsWith("HTTP 5") || ex instanceof java.net.SocketTimeoutException;
			if (!tooMuch)
				throw ex;
			if (e - s <= 1)
			{
				// getSamples won't answer even for one point: ask the point service, for this
				// point and the rest
				onePoint[0] = true;
				z[s] = point(lat[s], lon[s], m);
				return;
			}
			refused = m;
			answer = null;
		}
		if (refused != null)
		{
			if (e - s > 1)
			{
				int m = (s + e) / 2;
				sample(lat, lon, s, m, z, onePoint);
				sample(lat, lon, m, e, z, onePoint);
				return;
			}
			// one point refused: when it's the first of all, nothing will do better
			if (s == 0)
			{
				// the service fails on a place outside its terrain
				if (refused.contains("Failed cloud operation"))
					throw new IOException(String.format(Locale.US, "USGS has no terrain at %.5f, %.5f: it covers the United States only", lat[s], lon[s]));
				throw new IOException("USGS: " + refused + String.format(Locale.US, " (asked for %.7f, %.7f)", lat[s], lon[s]));
			}
			return;
		}
		for (Object sample : Json.array(answer, "samples"))
		{
			double id = Json.number(sample, "locationId"), value = Json.number(sample, "value");
			// no data comes back as NoData, or as a huge negative number
			if (!Double.isNaN(id) && id >= 0 && id < count && value > -1000)
				z[ids[(int) id]] = value;
		}
	}

	private static double point(double lat, double lon) throws IOException
	{
		return point(lat, lon, null);
	}

	/**
	 * @return the height at one point from USGS's point service (EPQS), or NaN
	 * @param why getSamples's problem, for the message when this fails too
	 */
	private static double point(double lat, double lon, String why) throws IOException
	{
		if (!(Math.abs(lat) <= 90) || !(Math.abs(lon) <= 180))
			return Double.NaN;
		String url = String.format(Locale.US, "%s?x=%.7f&y=%.7f&wkid=4326&units=Meters&includeDate=false", pointService, lon, lat);
		Object answer;
		try
		{
			answer = Json.parse(Web.text(Web.get(url)));
		}
		catch (IOException ex)
		{
			if ("cancelled".equals(ex.getMessage()))
				throw ex;
			String m = ex.getMessage();
			throw new IOException("USGS's elevation services aren't answering (" + (why == null || why.equals(m) ? m : why + "; " + m)
				+ "). Try again later.");
		}
		double value = Json.number(answer, "value");
		// no data comes back as a huge negative number
		return value > -1000 ? value : Double.NaN;
	}

	/** @return the service's error message, with its details */
	private static String message(Object error)
	{
		String text = Json.string(error, "message");
		StringBuilder s = new StringBuilder(text == null ? "an error" : text);
		double code = Json.number(error, "code");
		if (!Double.isNaN(code))
			s.append(" (").append((int) code).append(")");
		for (Object detail : Json.array(error, "details"))
			if (detail != null && !detail.toString().isEmpty())
				s.append("; ").append(detail);
		return s.toString();
	}

	/** missing values from their neighbors, around the lap */
	static double[] fill(double[] v)
	{
		int n = v.length;
		double[] out = v.clone();
		for (int i = 0; i < n; i++)
		{
			if (!Double.isNaN(v[i]))
				continue;
			int a = 1, b = 1;
			while (a < n && Double.isNaN(v[(i - a + n) % n]))
				a++;
			while (b < n && Double.isNaN(v[(i + b) % n]))
				b++;
			if (a >= n)
				continue;
			double va = v[(i - a + n) % n], vb = v[(i + b) % n];
			out[i] = va + (vb - va) * a / (a + b);
		}
		return out;
	}

	/** the sampled heights at every point, interpolated along the center line between samples */
	static double[] spread(double[] sampled, int[] index, double[] x, double[] y)
	{
		int n = x.length, m = index.length;
		double[] at = new double[n + 1];
		for (int i = 1; i <= n; i++)
			at[i] = at[i - 1] + Math.hypot(x[i % n] - x[i - 1], y[i % n] - y[i - 1]);
		double[] z = new double[n];
		for (int k = 0; k < m; k++)
		{
			int a = index[k], b = k + 1 < m ? index[k + 1] : index[0] + n;
			double sa = at[a], sb = b < n ? at[b] : at[n] + at[b - n];
			double za = sampled[k], zb = sampled[(k + 1) % m];
			for (int i = a; i < b; i++)
			{
				double si = i < n ? at[i] : at[n] + at[i - n];
				z[i % n] = sb > sa ? za + (zb - za) * (si - sa) / (sb - sa) : za;
			}
		}
		return z;
	}

	/**
	 * Writes the track as a TUM 3D track bounds file, as tum_add_elevation.py does,
	 * with its Start comment, so it imports again without downloading.
	 */
	public static void writeBounds(File file, String name, double[] x, double[] y, double[] wr, double[] wl, double[] zl, double[] zr,
									RacewayFit fit, double inset, String source) throws IOException
	{
		int n = x.length;
		double[] s = fit.start(x, y);
		double[] next = fit.toLatLon(x[1], y[1]);
		double heading = Math.toDegrees(Math.atan2((next[1] - s[1]) * fit.kx, (next[0] - s[0]) * fit.ky));
		heading = (heading + 360) % 360;
		PrintWriter out = new PrintWriter(new OutputStreamWriter(new java.io.FileOutputStream(file), StandardCharsets.UTF_8));
		try
		{
			out.printf(Locale.US, "# %s: TUMFTM racetrack-database centerline and widths; edge heights from %s, sampled %.1f m inside each edge\n", name,
				source, inset);
			out.printf(Locale.US, "# aligned to the OpenStreetMap raceway: mean offset %.2f m. Start: %.7f, %.7f at x %.4f, y %.4f; "
				+ "heading %.2f deg from north; x axis %.3f deg from north\n", fit.mean, s[0], s[1], s[2], s[3], heading, s[5]);
			out.print("right_bound_x,right_bound_y,right_bound_z,left_bound_x,left_bound_y,left_bound_z\n");
			for (int i = 0; i < n; i++)
			{
				int a = (i + n - 1) % n, b = (i + 1) % n;
				double hx = x[b] - x[a], hy = y[b] - y[a], len = Math.hypot(hx, hy);
				double nx = len > 0 ? -hy / len : 0, ny = len > 0 ? hx / len : 0;
				out.printf(Locale.US, "%.4f,%.4f,%.3f,%.4f,%.4f,%.3f\n", x[i] - nx * wr[i], y[i] - ny * wr[i], zr[i], x[i] + nx * wl[i],
					y[i] + ny * wl[i], zl[i]);
			}
		}
		finally
		{
			out.close();
		}
		if (out.checkError())
			throw new IOException("can't write " + file);
	}
}
