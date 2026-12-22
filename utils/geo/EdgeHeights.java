package utils.geo;

import java.io.File;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Downloads and interpolates track edge elevations (left and right boundaries, plus
 * center line when terrain data is coarse) from a terrain service (such as the USGS
 * 3D Elevation Program in the United States) mapped onto earth coordinates via
 * {@link RacewayFit}. Samples slightly inside each road edge so roadside walls or
 * embankments do not artificially elevate the road surface.
 */
public final class EdgeHeights
{
	/** Default USGS 3DEP ImageServer multipoint sampling endpoint. */
	public static final String	USGS		= "https://elevation.nationalmap.gov/arcgis/rest/services/3DEPElevation/ImageServer/getSamples";
	/** Fallback USGS single-point elevation endpoint (EPQS) used when {@code getSamples} rejects a query. */
	public static final String	EPQS		= "https://epqs.nationalmap.gov/v1/json";
	/** Active USGS batch and single-point service URLs (configurable for testing). */
	public static String		service		= USGS, pointService = EPQS;
	/** Maximum number of points queried per batch request. */
	private static final int	BATCH		= 50;

	/** Callback interface for reporting download progress and supporting user cancellation. */
	public interface Progress
	{
		/**
		 * Called after each batch completes.
		 *
		 * @param count number of points processed so far
		 * @param of    total number of points to query
		 * @return {@code false} to cancel the download immediately
		 */
		boolean done(int count, int of);
	}

	/** Interpolated elevations (in meters) along the left and right track edges. */
	public double[]	left, right;
	/** Count of missing elevation samples (interpolated from neighbors) and total points sampled. */
	public int		missing, sampled;
	/** Coarsest data spacing (in meters) among all elevation samples used ({@link ElevationSource.Sampled#coarsest()}). */
	public double	resolution	= Double.NaN;
	/** Comma-separated names of elevation sources used (finest first) and their combined attribution credits. */
	public String	sources, credit;

	/**
	 * Maximum terrain data spacing (in meters) suitable for preserving cross-track banking.
	 * At this spacing or coarser, left-to-right height differences reflect broad terrain slope
	 * rather than actual road banking.
	 */
	public static final double	BANKING_SPACING	= 5;

	/**
	 * Center-line elevations (in meters) sampled at the same stations as the edges when
	 * terrain data is too coarse for banking ({@code resolution >= BANKING_SPACING});
	 * {@code null} when fine-grained terrain data is available.
	 */
	public double[]	centre;

	/**
	 * Effective data spacing (in meters) at each track point, computed as the coarsest
	 * resolution among the bounding left and right samples around that point ({@code NaN} if unavailable).
	 */
	public double[]	resolutions;

	/** Track point indices where edge elevations were sampled, along with per-sample spacing and source metadata. */
	private int[]					sampleIndex;
	private double[]				sampleResolution;
	private ElevationSource[]		sampleFrom;
	/** Elevation sources ordered from finest to coarsest as originally credited. */
	private List<ElevationSource>	order;

	/**
	 * Computes the effective data spacing (in meters) at each of the {@code n} track points
	 * by taking the coarsest resolution among the left and right samples bracketing each segment.
	 */
	static double[] resolutions(double[] sampled, int[] index, int n)
	{
		int m = index.length;
		double[] r = new double[n];
		Arrays.fill(r, Double.NaN);
		for (int k = 0; k < m; k++)
		{
			int a = index[k], b = k + 1 < m ? index[k + 1] : index[0] + n;
			double worst = Double.NaN;
			for (double v : new double[] { sampled[k], sampled[m + k], sampled[(k + 1) % m], sampled[m + (k + 1) % m] })
				if (!Double.isNaN(v) && !(v <= worst))
					worst = v;
			for (int i = a; i <= b && i < a + n; i++)
			{
				double had = r[i % n];
				r[i % n] = Double.isNaN(had) || worst > had ? worst : had;
			}
		}
		return r;
	}

	/**
	 * Recomputes {@link #resolution}, {@link #sources}, and {@link #credit} after excluding
	 * points whose elevations were replaced (for example, straightened across a bridge or tunnel).
	 * Leaves metadata unchanged if every sample point was replaced.
	 *
	 * @param replaced per-point flags indicating which track points had their heights replaced
	 */
	public void recount(boolean[] replaced)
	{
		if (sampleIndex == null)
			return;
		int m = sampleIndex.length;
		double worst = Double.NaN;
		Set<ElevationSource> used = new HashSet<>();
		boolean any = false;
		for (int k = 0; k < m; k++)
		{
			if (replaced[sampleIndex[k]])
				continue;
			for (int side = 0; side < 2; side++)
			{
				int j = side * m + k;
				if (sampleFrom[j] == null)
					continue;
				any = true;
				used.add(sampleFrom[j]);
				if (!(sampleResolution[j] <= worst))
					worst = sampleResolution[j];
			}
		}
		if (!any)
			return;
		resolution = worst;
		StringBuilder names = new StringBuilder(), credits = new StringBuilder();
		for (ElevationSource s : order)
			if (used.contains(s))
			{
				names.append(names.length() == 0 ? "" : ", ").append(s.name);
				credits.append(credits.length() == 0 ? "" : "; ").append(s.credit);
			}
		sources = names.toString();
		credit = credits.toString();
	}

	/**
	 * Levels the track cross-section (removing banking) by setting both left and right
	 * edges to their midpoint elevation while preserving longitudinal climbs and dips.
	 */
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
	 * Samples and interpolates left and right track edge elevations from the given terrain source.
	 *
	 * @param x        center-line X coordinates (in meters) in the fit frame
	 * @param y        center-line Y coordinates (in meters) in the fit frame
	 * @param wr       track half-widths to the right (in meters)
	 * @param wl       track half-widths to the left (in meters)
	 * @param centre   center-line spline curve (used for smooth tangents and arc-length spacing),
	 *                 or {@code null} to use straight chord segments between points
	 * @param fit      coordinate transform mapping local track coordinates to latitude/longitude
	 * @param inset    distance (in meters) to step inward from each track edge before sampling
	 * @param spacing  approximate distance (in meters) between elevation samples along the track,
	 *                 or {@code 0} to sample every track point
	 * @param source   terrain elevation provider
	 * @param progress optional progress and cancellation listener (may be {@code null})
	 */
	public static EdgeHeights edges(double[] x, double[] y, double[] wr, double[] wl, utils.TrackFitter.CentreLine centre, RacewayFit fit,
									double inset, double spacing, ElevationSource source, Progress progress) throws IOException
	{
		int n = x.length;
		double[] at = along(x, y, centre);
		// Compute left, right, and center sample positions in map coordinates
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
		{
			if (p)
				count++;
		}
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
		// Query the finest available resolution at each sample location
		ElevationSource.Sampled got = source.finest(lat, lon, progress);
		double[] z = got.heights;
		h.resolution = got.coarsest();
		h.sources = got.names();
		h.credit = got.credit();
		h.sampled = 2 * count;
		// Retain per-sample metadata so recount() can update credits after bridge/tunnel edits
		h.sampleIndex = index;
		h.sampleResolution = got.resolution.clone();
		h.sampleFrom = got.from.clone();
		h.order = new ArrayList<>(got.sources);
		h.resolutions = resolutions(got.resolution, index, n);
		double[] zl = new double[count], zr = new double[count];
		System.arraycopy(z, 0, zl, 0, count);
		System.arraycopy(z, count, zr, 0, count);
		for (double v : z)
		{
			if (Double.isNaN(v))
				h.missing++;
		}
		if (h.missing == z.length)
			throw new IOException("no heights: " + source.name + " has no terrain here");
		h.left = spread(fill(zl), index, at);
		h.right = spread(fill(zr), index, at);
		// When terrain resolution is too coarse for cross-track banking, sample the center line as well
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

	/**
	 * Computes cumulative distances (in meters) along the center line for each point,
	 * with the total closed-lap length stored at {@code at[x.length]}.
	 */
	public static double[] along(double[] x, double[] y, utils.TrackFitter.CentreLine centre)
	{
		int n = x.length;
		double[] at = new double[n + 1];
		double[] curve = centre == null ? null : centre.dataAlong();
		for (int i = 1; i <= n; i++)
			at[i] = curve != null ? (i < n ? curve[i] : centre.length()) : at[i - 1] + Math.hypot(x[i % n] - x[i - 1], y[i % n] - y[i - 1]);
		return at;
	}

	/**
	 * Computes the unit left-hand normal vector of the center line at point {@code i},
	 * perpendicular to the spline tangent if available or to the neighboring chord otherwise.
	 */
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
	 * Checks whether the given latitude/longitude falls within rough bounding boxes
	 * covering the United States and its territories (excluding Canada, where USGS
	 * 3DEP returns errors instead of empty data).
	 */
	public static boolean covers(double lat, double lon)
	{
		if (ElevationSource.inCanada(lat, lon))
			return false;
		double[][] boxes = {
			{ 24, 50, -125, -66 },		// Contiguous 48 states
			{ 51, 72, -180, -129 },		// Alaska
			{ 51, 54, 172, 180 },		// Western Aleutian Islands
			{ 18, 23, -161, -154 },		// Hawaii
			{ 17.5, 18.8, -68, -64 },	// Puerto Rico and US Virgin Islands
			{ 13, 21, 144, 146.5 },		// Guam and Northern Mariana Islands
			{ -15, -14, -171.5, -168 } };	// American Samoa
		for (double[] b : boxes)
			if (lat >= b[0] && lat <= b[1] && lon >= b[2] && lon <= b[3])
				return true;
		return false;
	}

	/**
	 * Queries USGS elevation services for an array of latitude/longitude coordinates
	 * (in degrees), returning elevations in meters ({@code Double.NaN} where unavailable).
	 */
	public static double[] usgs(double[] lat, double[] lon, Progress progress) throws IOException
	{
		double[] z = new double[lat.length];
		Arrays.fill(z, Double.NaN);
		boolean[] onePoint = { false };
		for (int s = 0; s < lat.length; s += BATCH)
		{
			int e = Math.min(lat.length, s + BATCH);
			if (onePoint[0])
			{
				for (int i = s; i < e; i++)
				{
					z[i] = point(lat[i], lon[i]);
					Web.check(progress == null || progress.done(i + 1, lat.length));
				}
			}
			else
			{
				sample(lat, lon, s, e, z, onePoint);
				Web.check(progress == null || progress.done(e, lat.length));
			}
		}
		return z;
	}

	/**
	 * Queries USGS {@code getSamples} for slice {@code [s, e)} and populates {@code z}.
	 * Automatically bisects the batch if the server rejects or times out on a large payload,
	 * falling back to single-point EPQS queries if even a single-point batch fails.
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
			// Skip invalid or NaN coordinates
			if (!(Math.abs(lat[i]) <= 90) || !(Math.abs(lon[i]) <= 180))
				continue;
			points.append(count > 0 ? "," : "").append(String.format(Locale.US, "[%.7f,%.7f]", lon[i], lat[i]));
			ids[count++] = i;
		}
		if (count == 0)
			return;
		points.append("],\"spatialReference\":{\"wkid\":4326}}");
		// Request bilinear interpolation across the 4 surrounding raster pixels
		String url = service + "?geometryType=esriGeometryMultipoint&returnFirstValueOnly=true"
			+ "&interpolation=RSP_BilinearInterpolation&f=json&geometry="
			+ URLEncoder.encode(points.toString(), "UTF-8");
		Object answer;
		String refused = null;
		try
		{
			// one try (a batch too big or slow for the service is asked for in halves instead), but waiting out HTTP 429
			answer = Json.parse(Web.text(Web.getOnceWaitBusy(url)));
			Object error = Json.object(answer, "error");
			if (error != null)
				refused = message(error);
		}
		catch (IOException ex)
		{
			if (Web.isCancelled(ex))
				throw ex;

			// Treat 4xx/5xx HTTP errors and timeouts as potential oversized-batch rejections so we can bisect
			if (!Web.isHttpErrorOrTimeout(ex))
				throw ex;
			String m = ex.getMessage() == null ? ex.toString() : ex.getMessage();
			if (e - s <= 1)
			{
				// Even a single-point batch failed on getSamples; switch remaining points to EPQS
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
			// If the very first point fails on a single-point query, abort early with a clear message
			if (s == 0)
			{
				if (refused.contains("Failed cloud operation"))
					throw new IOException(String.format(Locale.US, "USGS has no terrain at %.5f, %.5f: it covers the United States only", lat[s], lon[s]));
				throw new IOException("USGS: " + refused + String.format(Locale.US, " (asked for %.7f, %.7f)", lat[s], lon[s]));
			}
			return;
		}
		for (Object sample : Json.array(answer, "samples"))
		{
			double id = Json.number(sample, "locationId"), value = Json.number(sample, "value");
			// Filter out NoData sentinel values (reported as large negative numbers)
			if (!Double.isNaN(id) && id >= 0 && id < count && value > -1000)
				z[ids[(int) id]] = value;
		}
	}

	private static double point(double lat, double lon) throws IOException
	{
		return point(lat, lon, null);
	}

	/**
	 * Queries USGS's single-point EPQS service for one coordinate, returning elevation in meters
	 * or {@code Double.NaN} if no data exists at that location.
	 *
	 * @param why optional upstream error reason from {@code getSamples} to include if EPQS also fails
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
			if (Web.isCancelled(ex))
				throw ex;
			String m = Web.describeError(ex, "USGS Elevation Service");
			throw new IOException("USGS's elevation services aren't answering (" + (why == null || why.equals(m) ? m : why + "; " + m)
				+ "). Try again later.", ex);
		}
		double value = Json.number(answer, "value");
		// Filter out NoData sentinel values (reported as large negative numbers)
		return value > -1000 ? value : Double.NaN;
	}

	/** Formats an ArcGIS JSON error object into a readable message with error code and details. */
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

	/** Fills {@code Double.NaN} gaps in a closed loop by linear interpolation between nearest valid neighbors. */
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
	 * Interpolates sampled elevations onto every track point along the closed lap using
	 * cumulative arc-length distances {@code at}.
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
	 * Writes track boundary coordinates and elevations to a CSV file
	 * ({@code right_bound_x,right_bound_y,right_bound_z,left_bound_x,left_bound_y,left_bound_z}),
	 * including georeferencing metadata in comment header lines.
	 */
	public static void writeBounds(File file, String name, double[] x, double[] y, double[] wr, double[] wl, double[] zl, double[] zr,
									RacewayFit fit, double inset, String source, String osmTimestamp) throws IOException
	{
		writeBounds(file, name, x, y, wr, wl, zl, zr, null, fit, inset, source, osmTimestamp);
	}

	/**
	 * Writes track boundary coordinates and elevations to a CSV file, using {@code centre}
	 * spline tangents when provided.
	 */
	public static void writeBounds(File file, String name, double[] x, double[] y, double[] wr, double[] wl, double[] zl, double[] zr,
									utils.TrackFitter.CentreLine centre, RacewayFit fit, double inset, String source, String osmTimestamp) throws IOException
	{
		int n = x.length;
		double[] at = along(x, y, centre);
		double[] s = fit.start(x, y);
		double[] next = fit.toLatLon(x[1], y[1]);
		double heading = Math.toDegrees(Math.atan2((next[1] - s[1]) * fit.kx, (next[0] - s[0]) * fit.ky));
		heading = (heading + 360) % 360;
		try (PrintWriter out = new PrintWriter(new OutputStreamWriter(new java.io.FileOutputStream(file), StandardCharsets.UTF_8)))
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
			if (out.checkError())
				throw new IOException("can't write " + file);
		}
	}

	/**
	 * Maximum realistic track grade threshold used to detect terrain anomalies at bridges
	 * or tunnels (such as a terrain model dropping into a gorge under a bridge or a surface
	 * model jumping onto an overpass deck).
	 */
	public static final double	BRIDGE_GRADE	= 0.25;
	/** Maximum search distance (in meters) outward from a crossing or bridge end to locate anomaly edges. */
	public static final double	BRIDGE_SEARCH	= 60;
	/** Extra margin (in meters) added outside detected bridge/tunnel anomaly edges before straightening. */
	public static final double	BRIDGE_MARGIN	= 4;

	/**
	 * Identifies the track index span {@code [a, b]} to linearly interpolate across a bridge
	 * or tunnel anomaly, returning {@code null} if no grade anomaly is detected and
	 * {@code known} is {@code false}.
	 */
	public static int[] bridgeSpan(double[] z, double[] at, int from, int to, boolean known)
	{
		return bridgeSpan(z, at, from, to, known, null);
	}

	/** Maximum gap (in meters) between adjacent coarse-data points treated as part of the same bridge void. */
	public static final double	BRIDGE_JOIN		= 8;

	/**
	 * Identifies the track index span {@code [a, b]} to linearly interpolate across a bridge
	 * or tunnel anomaly, accounting for both steep grade steps ({@link #BRIDGE_GRADE}) and
	 * stretches filled from coarser terrain data ({@code resolutions}).
	 */
	public static int[] bridgeSpan(double[] z, double[] at, int from, int to, boolean known, double[] resolutions)
	{
		int n = z.length;
		double total = at[n];
		int first = from, last = to;
		boolean steep = false;
		// Find the finest data spacing and expand across contiguous coarser-resolution points
		double fine = Double.NaN;
		if (resolutions != null)
			for (double r : resolutions)
				if (!Double.isNaN(r) && !(r >= fine))
					fine = r;
		if (!Double.isNaN(fine))
		{
			for (int i = from; ; i = (i + 1) % n)
			{
				steep |= coarser(resolutions, i, fine);
				if (i == to)
					break;
			}
			int reach = from;
			for (int k = 1; k < n / 2; k++)
			{
				int p = (from - k + n) % n;
				if (forward(at, total, p, from) > BRIDGE_SEARCH || forward(at, total, p, reach) > BRIDGE_JOIN)
					break;
				if (coarser(resolutions, p, fine))
				{
					reach = p;
					first = p;
					steep = true;
				}
			}
			reach = to;
			for (int k = 1; k < n / 2; k++)
			{
				int q = (to + k) % n;
				if (forward(at, total, to, q) > BRIDGE_SEARCH || forward(at, total, reach, q) > BRIDGE_JOIN)
					break;
				if (coarser(resolutions, q, fine))
				{
					reach = q;
					last = q;
					steep = true;
				}
			}
		}
		// Search backward from the bridge start for the outermost steep grade step
		for (int k = 1; k < n / 2; k++)
		{
			int p = (from - k + n) % n, q = (p + 1) % n;
			if (forward(at, total, p, from) > BRIDGE_SEARCH)
				break;
			double run = forward(at, total, p, q);
			if (run > 0 && Math.abs(z[q] - z[p]) / run > BRIDGE_GRADE)
			{
				if (forward(at, total, p, from) > forward(at, total, first, from))
					first = p;
				steep = true;
			}
		}
		// Search forward from the bridge end for the outermost steep grade step
		for (int k = 1; k < n / 2; k++)
		{
			int q = (to + k) % n, p = (q - 1 + n) % n;
			if (forward(at, total, to, q) > BRIDGE_SEARCH)
				break;
			double run = forward(at, total, p, q);
			if (run > 0 && Math.abs(z[q] - z[p]) / run > BRIDGE_GRADE)
			{
				if (forward(at, total, to, q) > forward(at, total, to, last))
					last = q;
				steep = true;
			}
		}
		// Check interior segments of a mapped bridge or tunnel as well
		for (int i = from; i != to && !steep; i = (i + 1) % n)
		{
			int q = (i + 1) % n;
			double run = forward(at, total, i, q);
			steep = run > 0 && Math.abs(z[q] - z[i]) / run > BRIDGE_GRADE;
		}
		if (!steep && !known)
			return null;
		// Expand by BRIDGE_MARGIN and step one point outward to anchor endpoints
		int a = first, b = last;
		for (int k = 0; k < n / 2 && forward(at, total, a, first) < BRIDGE_MARGIN; k++)
			a = (a - 1 + n) % n;
		for (int k = 0; k < n / 2 && forward(at, total, last, b) < BRIDGE_MARGIN; k++)
			b = (b + 1) % n;
		a = (a - 1 + n) % n;
		b = (b + 1) % n;
		return new int[] { a, b };
	}

	/**
	 * Linearly interpolates elevations in {@code v} strictly between indices {@code a} and {@code b}
	 * along the track arc length {@code at}.
	 */
	public static void bridge(double[] v, double[] at, int a, int b)
	{
		if (v == null)
			return;
		int n = v.length;
		double total = at[n], span = forward(at, total, a, b);
		if (span <= 0)
			return;
		for (int i = (a + 1) % n; i != b; i = (i + 1) % n)
			v[i] = v[a] + (v[b] - v[a]) * forward(at, total, a, i) / span;
	}

	/** Returns {@code true} if point {@code i} used data coarser than {@code fine}. */
	private static boolean coarser(double[] resolutions, int i, double fine)
	{
		return !Double.isNaN(resolutions[i]) && resolutions[i] > fine + 1e-9;
	}

	/** Returns the forward arc-length distance (in meters) around the closed lap from index {@code p} to {@code q}. */
	static double forward(double[] at, double total, int p, int q)
	{
		double d = at[q] - at[p];
		return d < 0 ? d + total : d;
	}
}
