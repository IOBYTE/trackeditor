package utils;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import utils.check.LoadedTrack;
import utils.check.TrackLoader;
import utils.circuit.Curve;
import utils.circuit.Point3D;
import utils.circuit.Segment;
import utils.geo.SmoothingSpline;

/**
 * Checks the fitter at hairpins whose center line in OpenStreetMap bulges out at the
 * apex, so that it turns there more sharply than the road does and a curve fitted
 * to it has its inside edge far tighter than the outline's
 * (TrackFitter.roundTightCurves): a lap of two hairpins, each with an inside edge of
 * INSIDE m and a road ROAD m wide, its center line BULGE m out at the apex; the
 * widths are measured to the outline, as an import has them.
 * Fitted with an outlined import's options (spirals too), it fails when:
 * <ul>
 * <li>a hairpin's inside edge (a curve's radius less its inside half width, at its
 * ends) comes out under SHARP_KEEP of the outline's, less 0.1 m (the widths are
 * measured again at the segments' ends): the curbs and run-off inside fan out;</li>
 * <li>the edges, built as the editor builds them, are more than 0.35 m off the
 * outline anywhere, or more than 0.25 m at the 99th percentile;</li>
 * <li>the lap doesn't close (its end more than 1 cm from its start);</li>
 * <li>a segment is shorter than half a metre (a curve made two cut where one of the
 * widths' ends and one of its own cuts were the same data point once made one with
 * no length), or the curve's own cuts (TrackFitter.split) aren't kept a metre from
 * the widths' ends, or once each;</li>
 * <li>with an outline round the first hairpin only, the second is taken for a sharp
 * corner (its outline's radius there infinite, it's tried again and again and left
 * as it is), or the first isn't made two curves, or a warning says one of its
 * pieces couldn't be made wider where a run made them two curves.</li>
 * </ul>
 * Usage: HairpinCheck track.xml (any track: its settings only, to build the fit in)
 */
public class HairpinCheck
{
	/** each hairpin's inside edge's radius, m */
	static final double	INSIDE		= 3.5;
	/** the road's width, m */
	static final double	ROAD		= 12;
	/** from one hairpin's center to the other's, m */
	static final double	STRAIGHT	= 200;
	/** how far out the center line is at each apex, m */
	static final double	BULGE		= 3;
	/** the checks failed so far */
	private static int	failed;

	/** Not made: the checks are static. */
	private HairpinCheck()
	{
	}

	/**
	 * Runs the checks, then exits 0 when they all passed, else 1.
	 *
	 * @param args the track to build the fit in
	 * @throws Exception when the track can't be loaded
	 */
	public static void main(String[] args) throws Exception
	{
		// the outline: the inside and outside edges, OpenStreetMap's nodes 1 m apart
		List<SmoothingSpline.Curve> outline = new ArrayList<SmoothingSpline.Curve>();
		List<double[][]> lines = new ArrayList<double[][]>();
		for (double r : new double[] { INSIDE, INSIDE + ROAD })
		{
			List<double[]> points = loop(r, 0, 1);
			double[] px = new double[points.size()], py = new double[points.size()];
			for (int i = 0; i < px.length; i++)
			{
				px[i] = points.get(i)[0];
				py[i] = points.get(i)[1];
			}
			outline.add(SmoothingSpline.fit(px, py, true, SmoothingSpline.TOLERANCE));
			lines.add(new double[][] { px, py });
		}
		TrackFitter.Edges edges = TrackFitter.edges(outline);
		// the outline round the first hairpin only (x from STRAIGHT / 3 on): open lines
		List<SmoothingSpline.Curve> part = new ArrayList<SmoothingSpline.Curve>();
		for (double[][] line : lines)
		{
			int m = line[0].length, gap = 0;
			while (line[0][gap] >= STRAIGHT / 3)
				gap++;
			List<double[]> run = new ArrayList<double[]>();
			for (int k = 1; k <= m; k++)
			{
				int q = (gap + k) % m;
				if (line[0][q] >= STRAIGHT / 3)
					run.add(new double[] { line[0][q], line[1][q] });
			}
			double[] px = new double[run.size()], py = new double[run.size()];
			for (int i = 0; i < px.length; i++)
			{
				px[i] = run.get(i)[0];
				py[i] = run.get(i)[1];
			}
			part.add(SmoothingSpline.fit(px, py, false, SmoothingSpline.TOLERANCE));
		}
		// the center line, 2 m apart, its widths to the outline
		List<double[]> centre = loop(INSIDE + ROAD / 2, BULGE, 2);
		int n = centre.size();
		double[][] data = new double[6][n];
		for (int i = 0; i < n; i++)
		{
			double[] a = centre.get((i + n - 1) % n), b = centre.get((i + 1) % n), p = centre.get(i);
			double h = Math.atan2(b[1] - a[1], b[0] - a[0]);
			data[0][i] = p[0];
			data[1][i] = p[1];
			data[2][i] = edges.edge(p[0], p[1], Math.sin(h), -Math.cos(h), ROAD);
			data[3][i] = edges.edge(p[0], p[1], -Math.sin(h), Math.cos(h), ROAD);
		}
		TrackFitter.Options options = new TrackFitter.Options();
		options.widthSmoothing = 0;
		options.heightSmoothing = 0;
		options.spirals = true;
		options.edges = edges;
		TrackFitter.Result result = TrackFitter.importData(data, null, options);

		// each hairpin's tightest inside edge, as the segments have it
		double[] tightest = { Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY };
		double wl = Double.NaN, lap = result.startsAlong[result.segments.size()];
		for (int i = 0; i < result.segments.size(); i++)
		{
			Segment s = result.segments.get(i);
			double sl = Double.isNaN(s.getWidthStartLeft()) ? wl : s.getWidthStartLeft();
			double el = Double.isNaN(s.getWidthEndLeft()) ? sl : s.getWidthEndLeft();
			if (s instanceof Curve && "lft".equals(s.getType()))
			{
				Curve c = (Curve) s;
				double edge = Math.min(c.getRadiusStart() - sl, c.getValidRadiusEnd() - el);
				int hairpin = result.startsAlong[i] < lap / 2 ? 0 : 1;
				tightest[hairpin] = Math.min(tightest[hairpin], edge);
			}
			wl = el;
		}
		check(tightest[0] >= TrackFitter.SHARP_KEEP * INSIDE - 0.1 && tightest[1] >= TrackFitter.SHARP_KEEP * INSIDE - 0.1,
			"each hairpin's inside edge " + TrackFitter.SHARP_KEEP + " of the outline's at least",
			String.format(Locale.US, "%.2f and %.2f m (the outline's %.1f m); %d segments, %d tight runs made two curves", tightest[0], tightest[1], INSIDE,
				result.segments.size(), result.tightCurves));

		// no segment with no length, or much shorter than a break may make one (a metre)
		double shortest = Double.POSITIVE_INFINITY;
		String which = "";
		for (Segment seg : result.segments)
			if (seg.getLength() < shortest)
			{
				shortest = seg.getLength();
				which = seg.getName();
			}
		check(shortest >= 0.5, "no segment shorter than half a metre", String.format(Locale.US, "the shortest %.2f m (%s)", shortest, which));
		// a curve's pieces (TrackFitter.split): the widths' ends 10 and 20 (5 and 10 m
		// along), its own cuts 10 again, 21 (half a metre from 20) and 30: each end
		// once, and 21 left out
		double[] spaced = new double[41];
		for (int i = 0; i < spaced.length; i++)
			spaced[i] = i * 0.5;
		List<Integer> starts = new ArrayList<Integer>();
		List<double[]> pieces = new ArrayList<double[]>();
		TrackFitter.split(starts, pieces, 0, 40, 1, 20, new int[] { 10, 20 }, new int[] { 10, 21, 30 }, spaced);
		StringBuilder made = new StringBuilder();
		boolean even = pieces.size() == 4;
		for (int i = 0; i < pieces.size(); i++)
		{
			made.append(i == 0 ? "" : ", ").append(starts.get(i)).append(String.format(Locale.US, " (%.2f m)", pieces.get(i)[0]));
			even &= starts.get(i) == 10 * i && Math.abs(pieces.get(i)[0] - 5) < 1e-9;
		}
		check(even, "a curve cut at each end once, its own a metre from the widths' at least", "pieces from " + made);

		// an outline round the first hairpin only, fitted once (no width rounds, so its
		// warnings are the first fit's): the second hairpin isn't a sharp corner
		TrackFitter.Options once = new TrackFitter.Options();
		once.widthSmoothing = 0;
		once.heightSmoothing = 0;
		once.spirals = true;
		once.edges = TrackFitter.edges(part);
		once.widthTolerance = 1e9;
		TrackFitter.Result half = TrackFitter.importData(data, null, once);
		double halfLap = half.startsAlong[half.segments.size()];
		int second = 0;
		for (String w : half.warnings)
		{
			java.util.regex.Matcher at = java.util.regex.Pattern.compile("^(\\d+) m from the start: .*outline's").matcher(w);
			if (at.find() && Double.parseDouble(at.group(1)) > halfLap / 2)
				second++;
		}
		check(second == 0 && half.tightCurves >= 1, "with no outline near the second hairpin, it isn't a sharp corner",
			String.format(Locale.US, "%d warnings about it as one, %d tight runs made two curves", second, half.tightCurves));
		// a piece tried on its own before a run with it in was made two curves: no
		// warning that it couldn't be
		List<String> wrong = new ArrayList<String>();
		for (String w : half.warnings)
		{
			java.util.regex.Matcher at = java.util.regex.Pattern.compile("^(\\d+) m from the start: .*couldn't be made wider").matcher(w);
			if (at.find())
				for (double[] r : half.roundedAlong)
					if (Double.parseDouble(at.group(1)) >= Math.floor(r[0]) && Double.parseDouble(at.group(1)) <= Math.ceil(r[1]))
						wrong.add(at.group(1) + " m");
		}
		check(wrong.isEmpty(), "no warning that a piece couldn't be made wider where it was",
			wrong.isEmpty() ? "none" : wrong.size() + " (" + String.join(", ", wrong) + ")");

		// the edges as the editor builds them, against the outline (in the fit's frame)
		LoadedTrack settings = new LoadedTrack(GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		LoadedTrack track = TrackLoader.load(new File(args[0]), settings, (title, message, error) -> {});
		SegmentVector segments = new SegmentVector();
		for (Segment s : result.segments)
			segments.add(s);
		segments.get(0).setSurface(track.getTrackData().getSegments().get(0).getSurface());
		track.getTrackData().setSegments(segments);
		TrackFitter.fitSidesToCurves(segments, track);
		track.getTrackData().calculateSegmentValues(track);
		Properties.getInstance().setCurrentA(0);
		Properties.getInstance().setCurrentX(0);
		Properties.getInstance().setCurrentY(0);
		for (int i = 0; i < segments.size(); i++)
		{
			segments.get(i).setCount(i + 1);
			segments.get(i).calcShape(track);
		}
		double c = Math.cos(result.startHeading), s = Math.sin(result.startHeading);
		for (int l = 0; l < lines.size(); l++)
		{
			double[][] line = lines.get(l);
			double[] lx = new double[line[0].length], ly = new double[line[0].length];
			for (int i = 0; i < lx.length; i++)
			{
				double dx = line[0][i] - result.startX, dy = line[1][i] - result.startY;
				lx[i] = dx * c + dy * s;
				ly[i] = -dx * s + dy * c;
			}
			lines.set(l, new double[][] { lx, ly });
		}
		List<Double> distances = new ArrayList<Double>();
		for (Segment seg : segments)
		{
			Point3D[] p = seg.getPoints();
			int steps = seg.nbSteps, stride = p.length / Math.max(1, steps);
			for (int k = 0; k < steps; k++)
				for (int corner : new int[] { 0, 1, 2, 3 })
				{
					Point3D q = p[k * stride + corner];
					double best = Double.POSITIVE_INFINITY;
					for (double[][] line : lines)
						best = Math.min(best, distance(line, q.x, q.y));
					distances.add(best);
				}
		}
		java.util.Collections.sort(distances);
		double most = distances.get(distances.size() - 1), p99 = distances.get((int) (distances.size() * 0.99));
		check(most <= 0.35 && p99 <= 0.25, "the edges on the outline", String.format(Locale.US, "99%% within %.2f m, all within %.2f m", p99, most));
		Segment last = segments.get(segments.size() - 1);
		double gap = Math.hypot(last.endTrackCenter.x - segments.get(0).startTrackCenter.x, last.endTrackCenter.y - segments.get(0).startTrackCenter.y);
		check(gap < 0.01, "the lap closes", String.format(Locale.US, "its end %.4f m from its start", gap));
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * A lap round two hairpins, each round a center STRAIGHT m from the other's.
	 *
	 * @param r how far from those centers, m
	 * @param bulge how much further out at each apex, m
	 * @param spacing about how far apart its points are, m
	 * @return its points: counterclockwise, from the middle of the first straight
	 */
	private static List<double[]> loop(double r, double bulge, double spacing)
	{
		List<double[]> points = new ArrayList<double[]>();
		// the first straight's second half, along y = -r
		for (double x = STRAIGHT / 2; x < STRAIGHT; x += spacing)
			points.add(new double[] { x, -r });
		for (int hairpin = 0; hairpin < 2; hairpin++)
		{
			double cx = hairpin == 0 ? STRAIGHT : 0, start = hairpin == 0 ? -Math.PI / 2 : Math.PI / 2;
			int steps = (int) Math.ceil(Math.PI * (r + bulge) / spacing);
			for (int k = 0; k < steps; k++)
			{
				double t = Math.PI * k / steps, radius = r + bulge * Math.sin(t);
				points.add(new double[] { cx + radius * Math.cos(start + t), radius * Math.sin(start + t) });
			}
			if (hairpin == 0)
				for (double x = STRAIGHT; x > 0; x -= spacing)
					points.add(new double[] { x, r });
		}
		for (double x = 0; x < STRAIGHT / 2 - spacing / 2; x += spacing)
			points.add(new double[] { x, -r });
		return points;
	}

	/**
	 * How far a point is from a closed line.
	 *
	 * @param line its points' x and y
	 * @param x the point's x
	 * @param y its y
	 * @return the distance, m
	 */
	private static double distance(double[][] line, double x, double y)
	{
		double best = Double.POSITIVE_INFINITY;
		int m = line[0].length;
		for (int i = 0; i < m; i++)
		{
			int j = (i + 1) % m;
			best = Math.min(best, java.awt.geom.Line2D.ptSegDist(line[0][i], line[1][i], line[0][j], line[1][j], x, y));
		}
		return best;
	}

	/**
	 * Prints a check's result, counting it when it failed.
	 *
	 * @param ok whether it passed
	 * @param what what it checks
	 * @param detail what was found
	 */
	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + ": " + detail);
		if (!ok)
			failed++;
	}
}
