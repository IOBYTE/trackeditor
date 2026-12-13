package utils.geo;

import java.io.File;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Heights for the edges of a track (center line and widths) from a terrain
 * service (ElevationSource: the USGS 3D Elevation Program's in the United States),
 * placed on the earth by a RacewayFit. Sampled a little inside each edge, so a wall
 * or a bank beside the road doesn't lift it.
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
	/** how far apart the coarsest data the heights came from has its samples, m (ElevationSource.Sampled.coarsest) */
	public double	resolution	= Double.NaN;
	/** the sources the heights came from, the finest first, and their credits */
	public String	sources, credit;
	/**
	 * the finest data spacing, m, that's good enough for a track's banking: coarser
	 * (BANKING_SPACING up), the heights' left and right differ by the terrain's slope
	 * across tens of metres, not the road's
	 */
	public static final double	BANKING_SPACING	= 5;

	/** the center line's heights, m, sampled where the edges' are, when the data is too coarse for banking (BANKING_SPACING); else null */
	public double[]	centre;

	/** @return the heights level across the track (no banking), each the middle of its edges', the climbs and dips along it kept */
	public static double[][] level(double[] left, double[] right)
	{
		double[] l = new double[left.length], r = new double[right.length];
		for (int i = 0; i < l.length; i++)
			l[i] = r[i] = (left[i] + right[i]) / 2;
		return new double[][] { l, r };
	}

	private EdgeHeights()
	{
	}

	/**
	 * @param x, y the center line, m, in the fit's frame
	 * @param wr, wl the widths to the right and left, m
	 * @param inset sample this far inside each edge, m
	 * @param spacing sample about this far apart along each edge, m (the points
	 *            between get heights interpolated); 0 for every point
	 * @param source where the heights come from
	 */
	public static EdgeHeights edges(double[] x, double[] y, double[] wr, double[] wl, RacewayFit fit, double inset, double spacing,
									ElevationSource source, Progress progress) throws IOException
	{
		return edges(x, y, wr, wl, null, fit, inset, spacing, source, progress);
	}

	/**
	 * @param centre the center line as a curve (the import's spline: x and y its points
	 *            from the first), or null for the points: the edges are square to it
	 *            and the samples spaced along it
	 */
	public static EdgeHeights edges(double[] x, double[] y, double[] wr, double[] wl, utils.TrackFitter.CentreLine centre, RacewayFit fit,
									double inset, double spacing, ElevationSource source, Progress progress) throws IOException
	{
		int n = x.length;
		double[] at = along(x, y, centre);
		// the edges' places in the map frame: across the track from its center line
		double[][] l = new double[n][], r = new double[n][], mid = new double[n][];
		EdgeHeights h = new EdgeHeights();
		for (int i = 0; i < n; i++)
		{
			double[] nrm = normal(x, y, centre, at, i);
			double nx = nrm[0], ny = nrm[1];
			double il = Math.max(0, wl[i] - inset), ir = Math.max(0, wr[i] - inset);
			double[] c = fit.toMap(x[i], y[i]);
			mid[i] = c;
			l[i] = new double[] { c[0] + nx * il, c[1] + ny * il };
			r[i] = new double[] { c[0] - nx * ir, c[1] - ny * ir };
		}
		boolean[] pick = new boolean[n];
		double along = 0;
		for (int i = 0; i < n; i++)
		{
			if (i > 0)
				along += at[i] - at[i - 1];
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
		// the finest data there is: the source's, or a finer one's where it has only coarser
		ElevationSource.Sampled got = source.finest(lat, lon, progress);
		double[] z = got.heights;
		h.resolution = got.coarsest();
		h.sources = got.names();
		h.credit = got.credit();
		h.sampled = 2 * count;
		double[] zl = new double[count], zr = new double[count];
		System.arraycopy(z, 0, zl, 0, count);
		System.arraycopy(z, count, zr, 0, count);
		for (double v : z)
			if (Double.isNaN(v))
				h.missing++;
		if (h.missing == z.length)
			throw new IOException("no heights: " + source.name + " has no terrain here");
		h.left = spread(fill(zl), index, at);
		h.right = spread(fill(zr), index, at);
		// data too coarse for banking (BANKING_SPACING or coarser): the center line's
		// heights too, the track's at both its edges (level across)
		if (h.resolution >= BANKING_SPACING - 1e-9)
		{
			double[] cl = new double[count], co = new double[count];
			for (int k = 0; k < count; k++)
			{
				double[] ll = fit.mapToLatLon(mid[index[k]][0], mid[index[k]][1]);
				cl[k] = ll[0];
				co[k] = ll[1];
			}
			double[] zc = source.finest(cl, co, progress).heights;
			boolean any = false;
			for (double v : zc)
				any |= !Double.isNaN(v);
			if (any)
				h.centre = spread(fill(zc), index, at);
		}
		return h;
	}

	/** @return how far along the center line each point is, and (last) the lap's length: along its curve, else straight between them */
	static double[] along(double[] x, double[] y, utils.TrackFitter.CentreLine centre)
	{
		int n = x.length;
		double[] at = new double[n + 1];
		double[] curve = centre == null ? null : centre.dataAlong();
		for (int i = 1; i <= n; i++)
			at[i] = curve != null ? (i < n ? curve[i] : centre.length()) : at[i - 1] + Math.hypot(x[i % n] - x[i - 1], y[i % n] - y[i - 1]);
		return at;
	}

	/** @return the left of the center line at point i: square to its curve, else to its neighbours' chord */
	static double[] normal(double[] x, double[] y, utils.TrackFitter.CentreLine centre, double[] at, int i)
	{
		if (centre != null)
		{
			double[] t = centre.tangent(at[i]);
			return new double[] { -t[1], t[0] };
		}
		int n = x.length, a = (i + n - 1) % n, b = (i + 1) % n;
		double hx = x[b] - x[a], hy = y[b] - y[a], len = Math.hypot(hx, hy);
		return new double[] { len > 0 ? -hy / len : 0, len > 0 ? hx / len : 0 };
	}

	/**
	 * @return whether USGS's 3DEP terrain may be there: the United States and its
	 *         territories, as rough boxes, Canada left out (the service fails on a point
	 *         outside, rather than answering that it has no data)
	 */
	public static boolean covers(double lat, double lon)
	{
		if (ElevationSource.inCanada(lat, lon))
			return false;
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
		// blended between the four pixels around each point, as the raster is (the service's
		// default is the nearest pixel's height)
		String url = service + "?geometryType=esriGeometryMultipoint&returnFirstValueOnly=true"
			+ "&interpolation=RSP_BilinearInterpolation&f=json&geometry="
			+ URLEncoder.encode(points.toString(), "UTF-8");
		Object answer;
		String refused = null;
		try
		{
			// waiting while the service is busy (HTTP 429): it's no reason to ask for fewer points
			answer = Json.parse(Web.text(Web.getOnce(url, null)));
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

	/**
	 * @param at how far along the center line each point is, and (last) the lap's length
	 * @return the sampled heights at every point, interpolated along the center line between samples
	 */
	static double[] spread(double[] sampled, int[] index, double[] at)
	{
		int n = at.length - 1, m = index.length;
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
	 * Writes the track's edges with their heights, as a CSV (right_bound_x/y/z,
	 * left_bound_x/y/z, m), with where it starts on the earth in its header: a record
	 * of the heights downloaded.
	 */
	public static void writeBounds(File file, String name, double[] x, double[] y, double[] wr, double[] wl, double[] zl, double[] zr,
									RacewayFit fit, double inset, String source, String osmTimestamp) throws IOException
	{
		writeBounds(file, name, x, y, wr, wl, zl, zr, null, fit, inset, source, osmTimestamp);
	}

	/** @param centre the center line as a curve (see edges), or null: the edges square to it */
	public static void writeBounds(File file, String name, double[] x, double[] y, double[] wr, double[] wl, double[] zl, double[] zr,
									utils.TrackFitter.CentreLine centre, RacewayFit fit, double inset, String source, String osmTimestamp) throws IOException
	{
		int n = x.length;
		double[] at = along(x, y, centre);
		double[] s = fit.start(x, y);
		double[] next = fit.toLatLon(x[1], y[1]);
		double heading = Math.toDegrees(Math.atan2((next[1] - s[1]) * fit.kx, (next[0] - s[0]) * fit.ky));
		heading = (heading + 360) % 360;
		PrintWriter out = new PrintWriter(new OutputStreamWriter(new java.io.FileOutputStream(file), StandardCharsets.UTF_8));
		try
		{
			out.printf(Locale.US, "# %s: center line and widths from OpenStreetMap%s; edge heights from %s, sampled %.1f m inside each edge\n", name,
				osmTimestamp != null ? " (its data as of " + osmTimestamp + ")" : "", source, inset);
			out.printf(Locale.US, "# Start: %.7f, %.7f at x %.4f, y %.4f; heading %.2f deg from north; x axis %.3f deg from north\n",
				s[0], s[1], s[2], s[3], heading, s[5]);
			out.print("right_bound_x,right_bound_y,right_bound_z,left_bound_x,left_bound_y,left_bound_z\n");
			for (int i = 0; i < n; i++)
			{
				double[] nrm = normal(x, y, centre, at, i);
				double nx = nrm[0], ny = nrm[1];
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
