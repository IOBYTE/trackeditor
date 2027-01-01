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
 * embankments do not artificially elevate the road surface, and the center line too,
 * to put right an edge sample off where the other edge and the middle aren't (on a
 * kerb or a wall all the same, or a bad spot in the data: putRight), and to take each
 * edge's heights from the middle's with its crossfall smoothed (smoothCrossfall).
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
	/** how many edge samples were off where the other edge and the middle weren't, and were put right from them (putRight) */
	public int		putRight;
	/** Coarsest data spacing (in meters) among all elevation samples used ({@link ElevationSource.Sampled#coarsest()}). */
	public double	resolution	= Double.NaN;
	/** what failed while they were downloaded and was done without, a sentence each (ElevationSource.Sampled.problems) */
	public final List<String>	problems	= new ArrayList<>();
	/** The surveys the edges' heights came from and when they were, as far as the sources say, with how many points each: the most first. */
	public java.util.Map<String, Integer>	surveys	= new java.util.LinkedHashMap<>();

	/** Comma-separated names of elevation sources used (finest first) and their combined attribution credits. */
	public String	sources, credit;

	/**
	 * Maximum terrain data spacing (in meters) suitable for preserving cross-track banking.
	 * At this spacing or coarser, left-to-right height differences reflect broad terrain slope
	 * rather than actual road banking.
	 */
	public static final double	BANKING_SPACING	= 5;

	/** how far along the track (m, each way) an edge's usual height from the middle is taken over (putRight) */
	static final double	USUAL_ALONG		= 25;
	/**
	 * how far (m) an edge's height from the middle is off its usual to be put right,
	 * the other edge's no more than half this off its own (putRight)
	 */
	static final double	OFF_USUAL		= 0.15;
	/**
	 * how far along the track (m, each way) an edge's height from the middle is
	 * smoothed over: its median over this, then the mean of those over half of it
	 * (smoothCrossfall)
	 */
	static final double	CROSSFALL_ALONG	= 20;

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
	private String[]				sampleSurveys;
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
		countSurveys(replaced);
	}

	/** Counts the edges' points by the survey they're from into {@link #surveys}, leaving out replaced ones (null for none). */
	private void countSurveys(boolean[] replaced)
	{
		List<String> each = new ArrayList<>();
		int m = sampleIndex.length;
		for (int j = 0; j < 2 * m; j++)
			if (replaced == null || !replaced[sampleIndex[j % m]])
				each.add(sampleSurveys[j]);
		surveys = ElevationSource.mostFirst(each);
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
		// the left edge's samples, the right's, then the center line's: asked for together, so all three are from the same sources
		double[] lat = new double[3 * count], lon = new double[3 * count];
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
			ll = fit.mapToLatLon(mid[i][0], mid[i][1]);
			lat[2 * count + k] = ll[0];
			lon[2 * count + k] = ll[1];
			k++;
		}
		// Query the finest available resolution at each sample location
		ElevationSource.Sampled got = source.finest(lat, lon, progress);
		h.problems.addAll(got.problems);
		// the center line's where its data is no coarser than the edges': an edge follows it (smoothCrossfall)
		double[] zc = Arrays.copyOfRange(got.heights, 2 * count, 3 * count);
		for (int k = 0; k < count; k++)
			if (!Double.isNaN(got.heights[k]) && !Double.isNaN(got.heights[count + k])
				&& got.resolution[2 * count + k] > Math.max(got.resolution[k], got.resolution[count + k]) + 1e-9)
				zc[k] = Double.NaN;
		double[] z = Arrays.copyOf(got.heights, 2 * count);
		for (int j = 0; j < z.length; j++)
			if (!Double.isNaN(z[j]) && !(got.resolution[j] <= h.resolution))
				h.resolution = got.resolution[j];
		h.sources = got.names();
		h.credit = got.credit();
		h.sampled = 2 * count;
		// Retain per-sample metadata so recount() can update credits after bridge/tunnel edits
		h.sampleIndex = index;
		h.sampleResolution = got.resolution.clone();
		h.sampleFrom = got.from.clone();
		h.sampleSurveys = got.surveys.clone();
		h.countSurveys(null);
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
		// the center line too: an edge off where the other edge and the middle aren't is put right from them
		double[] sampledAt = new double[count];
		for (int k = 0; k < count; k++)
			sampledAt[k] = at[index[k]];
		double[] rl = putRight(zl, zr, zc, sampledAt, at[n]), rr = putRight(zr, zl, zc, sampledAt, at[n]);
		for (int k = 0; k < count; k++)
		{
			if (rl[k] != zl[k] && !Double.isNaN(zl[k]))
				h.putRight++;
			if (rr[k] != zr[k] && !Double.isNaN(zr[k]))
				h.putRight++;
		}
		// then each edge the middle's height plus its own from it, smoothed along the track: as smooth as the middle, and as each other
		h.left = spread(fill(smoothCrossfall(rl, zc, sampledAt, at[n])), index, at);
		h.right = spread(fill(smoothCrossfall(rr, zc, sampledAt, at[n])), index, at);
		// When terrain resolution is too coarse for cross-track banking, the center line's heights are kept
		if (h.resolution >= BANKING_SPACING - 1e-9)
		{
			boolean any = false;
			for (double v : zc)
				any |= !Double.isNaN(v);
			if (any)
				h.centre = spread(fill(zc), index, at);
		}
		return h;
	}

	/**
	 * Puts right an edge's heights where only it is off: where its height from the
	 * middle is more than OFF_USUAL off its usual (the median over USUAL_ALONG each
	 * way along the track) while the other edge's is within half that of its own, the
	 * edge's height is the middle's plus its usual, taken again without those off, as
	 * a line along the track (usualLine).
	 * Those are the samples that land on something beside the road (a kerb, a wall, a
	 * building's edge) or on a bad spot in the data, the other edge and the middle on
	 * the road. Where both edges are off together (the road banks, or the middle is the
	 * one off), they're left as they are; so is an edge off for longer than USUAL_ALONG
	 * (its usual is then off too).
	 *
	 * @param edge   the edge's heights at the samples (m; NaN for none)
	 * @param other  the other edge's
	 * @param middle the center line's
	 * @param along  how far along the track each sample is (m, increasing)
	 * @param lap    the lap's length (m): the samples go round
	 * @return the edge's heights, those off put right (a new array)
	 */
	static double[] putRight(double[] edge, double[] other, double[] middle, double[] along, double lap)
	{
		int m = edge.length;
		double[] out = edge.clone(), offEdge = new double[m], offOther = new double[m], near = new double[m];
		for (int k = 0; k < m; k++)
		{
			offEdge[k] = edge[k] - middle[k];
			offOther[k] = other[k] - middle[k];
		}
		// those off, then their usual again without them (with them, it leans their way)
		boolean[] off = new boolean[m];
		double[] kept = offEdge.clone();
		for (int k = 0; k < m; k++)
		{
			if (Double.isNaN(offEdge[k]) || Double.isNaN(offOther[k]))
				continue;
			double usualEdge = usual(offEdge, along, lap, k, near), usualOther = usual(offOther, along, lap, k, near);
			off[k] = Math.abs(offEdge[k] - usualEdge) > OFF_USUAL && Math.abs(offOther[k] - usualOther) <= OFF_USUAL / 2;
			if (off[k])
				kept[k] = Double.NaN;
		}
		double[] at = new double[m];
		for (int k = 0; k < m; k++)
			if (off[k])
			{
				double usualEdge = usualLine(kept, along, lap, k, near, at);
				if (!Double.isNaN(usualEdge))
					out[k] = middle[k] + usualEdge;
			}
		return out;
	}

	/**
	 * The usual value at a sample from those near it, as a line along the track (where
	 * the road starts to bank, say, its edges' height from the middle changes along
	 * it): the line through the values of the samples within USUAL_ALONG of it, round
	 * the lap (NaN left out), whose slope is the median of the slopes between each two
	 * of them and whose height at the sample the median of theirs less the slope's
	 * (Theil and Sen's: a few values off don't tilt it).
	 *
	 * @param values the samples' values
	 * @param along  how far along the track each sample is (m, increasing)
	 * @param lap    the lap's length (m)
	 * @param k      the sample
	 * @param near   room for the values near it (as many as there are samples)
	 * @param at     and for how far along the track each is from sample k (m)
	 * @return the line's height at sample k; NaN when there are fewer than 5 values
	 */
	private static double usualLine(double[] values, double[] along, double lap, int k, double[] near, double[] at)
	{
		int m = values.length, count = 0;
		for (int j = 0; j < m; j++)
		{
			int i = (k + j) % m;
			double d = along[i] - along[k];
			if (d < 0)
				d += lap;
			if (d > USUAL_ALONG)
				break;
			if (!Double.isNaN(values[i]))
			{
				near[count] = values[i];
				at[count++] = d;
			}
		}
		for (int j = 1; j < m; j++)
		{
			int i = (k - j + m) % m;
			double d = along[k] - along[i];
			if (d < 0)
				d += lap;
			if (d > USUAL_ALONG || lap - d <= USUAL_ALONG)
				break;
			if (!Double.isNaN(values[i]))
			{
				near[count] = values[i];
				at[count++] = -d;
			}
		}
		if (count < 5)
			return Double.NaN;
		double[] slopes = new double[count * (count - 1) / 2];
		int n = 0;
		for (int a = 0; a < count; a++)
			for (int b = a + 1; b < count; b++)
				if (Math.abs(at[b] - at[a]) > 1e-6)
					slopes[n++] = (near[b] - near[a]) / (at[b] - at[a]);
		double slope = n == 0 ? 0 : median(slopes, n);
		double[] heights = new double[count];
		for (int a = 0; a < count; a++)
			heights[a] = near[a] - slope * at[a];
		return median(heights, count);
	}

	/**
	 * The median of the first values.
	 *
	 * @param values values (sorted here)
	 * @param count  how many of them
	 * @return their median
	 */
	private static double median(double[] values, int count)
	{
		Arrays.sort(values, 0, count);
		return count % 2 == 1 ? values[count / 2] : (values[count / 2 - 1] + values[count / 2]) / 2;
	}

	/**
	 * An edge's heights as the middle's plus the edge's own height from it smoothed
	 * along the track: its median over CROSSFALL_ALONG each way, then the mean of those
	 * over half that. An edge's samples reach off the road (the kerb, the gutter, the
	 * grass or a wall beside it) where the middle's don't, so each edge on its own is
	 * rougher along the track than the middle, and one side can be rough where the
	 * other is smooth; from the middle, both edges are as smooth as it, and as each
	 * other. The road's banking and crown (its crossfall, changing over tens of meters)
	 * are kept. Where the middle has no height, or the edge's height from it has none
	 * near, the edge's own height is kept (NaN where it has none).
	 *
	 * @param edge   the edge's heights at the samples (m; NaN for none)
	 * @param middle the center line's
	 * @param along  how far along the track each sample is (m, increasing)
	 * @param lap    the lap's length (m): the samples go round
	 * @return the edge's heights from the middle (a new array)
	 */
	static double[] smoothCrossfall(double[] edge, double[] middle, double[] along, double lap)
	{
		int m = edge.length;
		double[] off = new double[m], median = new double[m], out = edge.clone(), near = new double[m];
		for (int k = 0; k < m; k++)
			off[k] = edge[k] - middle[k];
		for (int k = 0; k < m; k++)
		{
			int count = near(off, along, lap, k, CROSSFALL_ALONG, near);
			median[k] = count == 0 ? Double.NaN : median(near, count);
		}
		for (int k = 0; k < m; k++)
		{
			if (Double.isNaN(edge[k]) || Double.isNaN(middle[k]))
				continue;
			int count = near(median, along, lap, k, CROSSFALL_ALONG / 2, near);
			if (count == 0)
				continue;
			double sum = 0;
			for (int i = 0; i < count; i++)
				sum += near[i];
			out[k] = middle[k] + sum / count;
		}
		return out;
	}

	/**
	 * The usual value near a sample: the median of those of the samples within
	 * USUAL_ALONG of it along the track, round the lap (NaN left out).
	 *
	 * @param values the samples' values
	 * @param along  how far along the track each sample is (m, increasing)
	 * @param lap    the lap's length (m)
	 * @param k      the sample
	 * @param near   room for the values near it (as many as there are samples)
	 * @return the median; NaN when there are fewer than 5 values
	 */
	private static double usual(double[] values, double[] along, double lap, int k, double[] near)
	{
		int count = near(values, along, lap, k, USUAL_ALONG, near);
		if (count < 5)
			return Double.NaN;
		return median(near, count);
	}

	/**
	 * The values of the samples near one, round the lap: those within a distance of it
	 * along the track, each once (NaN left out).
	 *
	 * @param values the samples' values
	 * @param along  how far along the track each sample is (m, increasing)
	 * @param lap    the lap's length (m)
	 * @param k      the sample
	 * @param reach  how far along the track each way (m)
	 * @param near   where the values go (room for as many as there are samples)
	 * @return how many there are
	 */
	private static int near(double[] values, double[] along, double lap, int k, double reach, double[] near)
	{
		int m = values.length, count = 0;
		// k and those after it, then those before it, as far as reach (each once)
		for (int j = 0; j < m; j++)
		{
			int i = (k + j) % m;
			double d = along[i] - along[k];
			if (d < 0)
				d += lap;
			if (d > reach)
				break;
			if (!Double.isNaN(values[i]))
				near[count++] = values[i];
		}
		for (int j = 1; j < m; j++)
		{
			int i = (k - j + m) % m;
			double d = along[k] - along[i];
			if (d < 0)
				d += lap;
			// (not one counted after k already, round a short lap)
			if (d > reach || lap - d <= reach)
				break;
			if (!Double.isNaN(values[i]))
				near[count++] = values[i];
		}
		return count;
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
					z[i] = point(lat[i], lon[i], i, null);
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
				z[i] = point(lat[i], lon[i], i, null);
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
				z[s] = point(lat[s], lon[s], s, m);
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
			{
				z[ids[(int) id]] = value;
				double apart = usgsResolution(Json.number(sample, "resolution"));
				if (apart > 0)
					ElevationSource.fellBack(ids[(int) id], apart);
			}
		}
	}

	/**
	 * How far apart USGS's data has its heights (in meters), from a raster's pixel size as
	 * its services give it: in Web Mercator's meters, longer than the ground's the
	 * farther from the equator, so taken as the nearest of 3DEP's kinds: 1 m lidar,
	 * 1/9 arc second (3 m), 5 m (Alaska), 1/3 (10 m), 1 (30 m) and 2 (60 m).
	 *
	 * @param pixel the pixel size, or {@code Double.NaN}
	 * @return the spacing; 0 when it isn't known
	 */
	static double usgsResolution(double pixel)
	{
		if (!(pixel > 0))
			return 0;
		return pixel <= 3.2 ? 1 : pixel <= 4 ? 3 : pixel <= 7 ? 5 : pixel <= 20 ? 10 : pixel <= 45 ? 30 : 60;
	}

	/**
	 * Queries USGS's single-point EPQS service for one coordinate, returning elevation in meters
	 * or {@code Double.NaN} if no data exists at that location.
	 *
	 * @param i   which of the heights asked for it is, to say how fine its data is ({@link ElevationSource#fellBack})
	 * @param why optional upstream error reason from {@code getSamples} to include if EPQS also fails
	 */
	private static double point(double lat, double lon, int i, String why) throws IOException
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
		double apart = usgsResolution(Json.number(answer, "resolution"));
		if (apart > 0)
			ElevationSource.fellBack(i, apart);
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

	/**
	 * Smallest change of grade over {@link #KINK_OVER} meters that a road's own profile doesn't
	 * have: about 0.04 at most on laps with good data, real crests included, where the ground
	 * sagging over a tunnel (Hockenheim's) or humped under a bridge (Mont-Tremblant's) has 0.1 or
	 * more without a step as steep as {@link #BRIDGE_GRADE}.
	 */
	static final double			KINK			= 0.06;
	/** Distance (in meters) the change of grade is measured over. */
	static final double			KINK_OVER		= 4;
	/** Maximum distance (in meters) from a crossing or bridge end to look for kinks. */
	static final double			KINK_SEARCH		= 40;
	/**
	 * How many times the change of grade 98 in 100 of the lap's points stay under a kink has to
	 * be: with rough or widely spaced heights, changes as large as {@link #KINK} are everywhere.
	 */
	static final double			KINK_TIMES		= 3;

	/** @return the change of grade at a point, from that over the half of {@link #KINK_OVER} before it to that over the half after */
	private static double kink(double[] z, double[] at, int i)
	{
		int n = z.length, p = i, q = i;
		for (int k = 0; k < n / 2 && forward(at, at[n], p, i) < KINK_OVER / 2 - 1e-6; k++)
			p = (p - 1 + n) % n;
		for (int k = 0; k < n / 2 && forward(at, at[n], i, q) < KINK_OVER / 2 - 1e-6; k++)
			q = (q + 1) % n;
		double before = forward(at, at[n], p, i), after = forward(at, at[n], i, q);
		return before > 0 && after > 0 ? Math.abs((z[q] - z[i]) / after - (z[i] - z[p]) / before) : 0;
	}

	/**
	 * Finds where the ground beside a known crossing is kinked as a road isn't: the first and last
	 * of two or more kinks within {@link #KINK_SEARCH} of it.
	 *
	 * @return the track indices, or {@code null} when there aren't two
	 */
	private static int[] kinks(double[] z, double[] at, int from, int to)
	{
		int n = z.length;
		double[] all = new double[n];
		for (int i = 0; i < n; i++)
			all[i] = kink(z, at, i);
		double[] sorted = all.clone();
		Arrays.sort(sorted);
		double least = Math.max(KINK, KINK_TIMES * sorted[(int) (0.98 * (n - 1))]);
		int first = -1, last = -1, count = 0, start = from, end = to;
		for (int k = 0; k < n / 2 && forward(at, at[n], start, from) < KINK_SEARCH; k++)
			start = (start - 1 + n) % n;
		for (int k = 0; k < n / 2 && forward(at, at[n], to, end) < KINK_SEARCH; k++)
			end = (end + 1) % n;
		for (int i = start;; i = (i + 1) % n)
		{
			if (all[i] >= least)
			{
				if (first < 0)
					first = i;
				last = i;
				count++;
			}
			if (i == end)
				break;
		}
		return count < 2 ? null : new int[] { first, last };
	}

	/** Maximum gap (in meters) between adjacent coarse-data points treated as part of the same bridge void. */
	public static final double	BRIDGE_JOIN		= 8;

	/**
	 * Identifies the track index span {@code [a, b]} to linearly interpolate across a bridge
	 * or tunnel anomaly, accounting for steep grade steps ({@link #BRIDGE_GRADE}), stretches
	 * filled from coarser terrain data ({@code resolutions}), and, where there's neither, kinks
	 * a road's own profile doesn't have ({@link #KINK}).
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
		// A sag or hump with gentler sides: from its first kink to its last, the crossing included
		if (!steep)
		{
			int[] kinks = kinks(z, at, from, to);
			if (kinks != null)
			{
				if (forward(at, total, kinks[0], from) <= KINK_SEARCH + KINK_OVER)
					first = kinks[0];
				if (forward(at, total, to, kinks[1]) <= KINK_SEARCH + KINK_OVER)
					last = kinks[1];
				steep = true;
			}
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
