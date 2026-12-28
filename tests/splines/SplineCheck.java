package utils;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import utils.check.LoadedTrack;
import utils.check.TrackLoader;
import utils.circuit.GameTrack;
import utils.circuit.MainTrack;
import utils.circuit.Segment;
import utils.geo.RacewayLoop;
import utils.geo.RacewaySplines;
import utils.geo.Raceways;
import utils.geo.SmoothingSpline;

/**
 * Checks the import's smoothing splines (SmoothingSpline; the import setting
 * "Splines through OpenStreetMap's points"): on made-up lines, then, given a track,
 * on its OpenStreetMap downloads (source/osm_raceways.json), imported as the import
 * dialog does without heights, with splines and without.
 * <ul>
 * <li>a noisy circle: the curve within the tolerance of every point, and round;</li>
 * <li>a square: its corners found, and the curve through each exactly;</li>
 * <li>an open line: its ends exactly where they are;</li>
 * <li>two bends with a long straight between them: the curve near the line all along
 * (the guide points: no swinging off across the gap);</li>
 * <li>a 6 km loop: worked out in a second or two;</li>
 * <li>two areas meeting across a road, each one's line across it through a point a
 * little off the center line: the edges the road's sides only, none going in to the
 * center line (RacewayLoop.edgeSplines leaves the lines across out);</li>
 * <li>the splines kept for Import features (RacewaySplines): written and read again
 * the same curves, the same in a track's frame, and Import features' widths from
 * them nearer the imported track's than from the outline's lines;</li>
 * <li>the track: with splines, the fit follows the center line's spline (its lap the
 * spline's length);</li>
 * <li>a fixed-width track: no outline, the same width each side all round, the fit's
 * width that one, which, with no width tags, is the outline's widths' middle;</li>
 * <li>the track: the lap closes; with splines, more of OpenStreetMap's outline points
 * are within 0.3 m of the road's edges than without, and nine in ten at least
 * (where it has an outline); and the road is nowhere narrower than without splines
 * by more than a metre.</li>
 * </ul>
 * Arguments: the tolerance (m, 0.2 if left out), then a track's folder (optional).
 */
public class SplineCheck
{
	private static int	failed;

	public static void main(String[] args) throws Exception
	{
		double tolerance = args.length > 0 ? Double.parseDouble(args[0]) : SmoothingSpline.TOLERANCE;
		Random random = new Random(1);

		// a noisy circle, 50 m, a point every 7 m
		int n = 45;
		double[] x = new double[n], y = new double[n];
		for (int i = 0; i < n; i++)
		{
			double t = 2 * Math.PI * i / n, r = 50 + (random.nextDouble() - 0.5) * 0.6;
			x[i] = r * Math.cos(t);
			y[i] = r * Math.sin(t);
		}
		SmoothingSpline.Curve c = SmoothingSpline.fit(x, y, true, tolerance);
		double worst = 0, rmin = 1e9, rmax = 0;
		for (int i = 0; i < n; i++)
			worst = Math.max(worst, nearest(c, x[i], y[i]));
		for (int s = 0; s < c.x.length; s++)
		{
			rmin = Math.min(rmin, Math.hypot(c.x[s], c.y[s]));
			rmax = Math.max(rmax, Math.hypot(c.x[s], c.y[s]));
		}
		check(worst <= tolerance + 1e-6, "a circle: within the tolerance of every point", String.format(Locale.US, "%.3f m", worst));
		check(rmin > 49.6 && rmax < 50.4 && c.corners.isEmpty(), "a circle: round, no corners", String.format(Locale.US, "radius %.2f to %.2f m, %d corners", rmin, rmax, c.corners.size()));

		// a square, 40 m, a point every 4 m
		List<double[]> sq = new ArrayList<double[]>();
		double[][] corners = { { 0, 0 }, { 40, 0 }, { 40, 40 }, { 0, 40 } };
		for (int k = 0; k < 4; k++)
			for (int j = 0; j < 10; j++)
				sq.add(new double[] { corners[k][0] + (corners[(k + 1) % 4][0] - corners[k][0]) * j / 10.0,
					corners[k][1] + (corners[(k + 1) % 4][1] - corners[k][1]) * j / 10.0 });
		c = SmoothingSpline.fit(column(sq, 0), column(sq, 1), true, tolerance);
		double miss = 0;
		for (double[] p : corners)
			miss = Math.max(miss, nearest(c, p[0], p[1]));
		check(c.corners.size() == 4 && miss < 1e-6, "a square: its corners found, the curve through each", c.corners.size() + " corners, " + String.format(Locale.US, "%.6f m", miss));

		// an open line: a bend, then a 200 m straight with no points, then a bend
		List<double[]> gap = new ArrayList<double[]>();
		for (int i = 0; i <= 12; i++)
			gap.add(new double[] { 30 * Math.cos(Math.PI * i / 12), 30 * Math.sin(Math.PI * i / 12) });
		for (int i = 0; i <= 12; i++)
			gap.add(new double[] { -30 - 30 * Math.sin(Math.PI * i / 24) + 30, -200 - 30 * (1 - Math.cos(Math.PI * i / 24)) });
		double[] gx = column(gap, 0), gy = column(gap, 1);
		c = SmoothingSpline.fit(gx, gy, false, tolerance);
		check(Math.hypot(c.x[0] - gx[0], c.y[0] - gy[0]) < 1e-6 && Math.hypot(c.x[c.x.length - 1] - gx[gx.length - 1], c.y[c.y.length - 1] - gy[gy.length - 1]) < 1e-6,
			"an open line: its ends where they are", "");
		double off = 0;
		for (int s = 0; s < c.x.length; s++)
			off = Math.max(off, toLine(gx, gy, c.x[s], c.y[s]));
		check(off <= SmoothingSpline.GUIDE_TOLERANCE + 0.5, "a long straight between two bends: the curve near the line all along", String.format(Locale.US, "%.2f m at most", off));

		// a 6 km loop, a point every 10 m
		n = 600;
		x = new double[n];
		y = new double[n];
		for (int i = 0; i < n; i++)
		{
			double t = 2 * Math.PI * i / n, r = 955 + 30 * Math.sin(7 * t) + random.nextDouble() - 0.5;
			x[i] = r * Math.cos(t);
			y[i] = r * Math.sin(t);
		}
		long start = System.nanoTime();
		SmoothingSpline.fit(x, y, true, tolerance);
		double seconds = (System.nanoTime() - start) / 1e9;
		check(seconds < 2, "a 6 km loop: quick", String.format(Locale.US, "%.2f s", seconds));

		// two areas meeting across a road 10 m wide round a 100 m circle, each one's
		// line across it through a point 2 cm off the center line, one each side (as
		// where both share a node with the road's way, which isn't quite on its spline):
		// their edges are the road's sides only, none going in to the center line along
		// a line across
		n = 360;
		double[] cx = new double[n], cy = new double[n];
		for (int i = 0; i < n; i++)
		{
			double[] p = polar(100, i, n);
			cx[i] = p[0];
			cy[i] = p[1];
		}
		List<double[][]> areas = new ArrayList<double[][]>();
		for (int half = 0; half < 2; half++)
		{
			List<double[]> ring = new ArrayList<double[]>();
			int from = half * n / 2, to = from + n / 2;
			for (int i = from; i <= to; i++)
				ring.add(polar(105, i, n));
			ring.add(polar(half == 0 ? 99.98 : 100.02, to, n));
			for (int i = to; i >= from; i--)
				ring.add(polar(95, i, n));
			ring.add(polar(half == 0 ? 100.02 : 99.98, from, n));
			ring.add(polar(105, from, n));
			areas.add(ring.toArray(new double[0][]));
		}
		List<SmoothingSpline.Curve> sides = RacewayLoop.edgeSplines(areas, cx, cy, tolerance);
		double nearCentre = Double.POSITIVE_INFINITY;
		for (SmoothingSpline.Curve side : sides)
			for (double a = 0; a <= side.length(); a += 0.25)
			{
				double[] p = side.at(a);
				nearCentre = Math.min(nearCentre, Math.abs(Math.hypot(p[0], p[1]) - 100));
			}
		check(nearCentre > 4.5, "two areas meeting across the road through a point 2 cm off its center line: no edge in to the center line",
			String.format(Locale.US, "%d edges, the nearest %.2f m from it", sides.size(), nearCentre));

		if (args.length > 1)
			track(new File(args[1]), tolerance);
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** the track's downloads imported without splines and with them */
	private static void track(File dir, double tolerance) throws Exception
	{
		String json = new String(Files.readAllBytes(new File(dir, "source/osm_raceways.json").toPath()), "UTF-8");
		List<Raceways.Way> ways = Raceways.parse(json);
		List<Raceways.Way> main = null;
		for (Raceways.Layout l : Raceways.parseLayouts(json, ways))
			if (main == null && l.name != null && !l.name.toLowerCase(Locale.ROOT).contains("short"))
				main = l.ways;
		if (main == null)
			main = Raceways.mainCircuit(ways, Raceways.DEFAULT_EXCLUDE);
		List<double[]> starts = Raceways.parseStarts(json);
		List<Raceways.Outline> outlines = Raceways.parseOutlines(json);
		// without splines, with them, and with the widths measured from the fitted center line to the outline's splines (as the import has it)
		String[] names = { "without splines", "with splines", "widths measured" };
		double[] near = new double[3], narrowest = new double[3], edgeMax = new double[3], edgeP99 = new double[3];
		for (int k = 0; k < 3; k++)
		{
			double spline = k == 0 ? 0 : tolerance;
			RacewayLoop loop = RacewayLoop.build(main, 12, 0, starts, spline);
			loop.setOutlines(outlines, spline);
			int start = loop.longestStraightMiddle();
			double[][] data = loop.data(start);
			TrackFitter.Options options = new TrackFitter.Options();
			if (spline > 0)
			{
				// as the import has it: the center line the spline, the widths not smoothed again
				options.smoothing = 0;
				options.widthSmoothing = 0;
				options.centre = loop.centreLine(start);
			}
			if (k == 2)
				options.edges = TrackFitter.edges(loop.edgeSplines());
			TrackFitter.Result result = TrackFitter.importData(data, null, options);
			System.out.println(String.format("%-17s", names[k] + ":") + result.summary().split("\\R")[0]);
			if (spline > 0)
			{
				double lap = result.startsAlong[result.startsAlong.length - 1], curve = options.centre.length();
				check(Math.abs(lap - curve) < 1e-6, names[k] + ": the fit's lap the spline's length", String.format(Locale.US, "%.4f m, the spline %.4f m", lap, curve));
			}
			LoadedTrack track = load(new File(dir, dir.getName() + ".xml"));
			install(track, result);
			GameTrack built = GameTrack.build(track);
			List<double[]> left = new ArrayList<double[]>(), right = new ArrayList<double[]>();
			narrowest[k] = Double.POSITIVE_INFINITY;
			for (GameTrack.Seg m : built.segs)
			{
				left.add(new double[] { m.vertex[0][0], m.vertex[0][1] });
				right.add(new double[] { m.vertex[1][0], m.vertex[1][1] });
				narrowest[k] = Math.min(narrowest[k], Math.hypot(m.vertex[0][0] - m.vertex[1][0], m.vertex[0][1] - m.vertex[1][1]));
			}
			GameTrack.Seg first = built.segs.get(0), last = built.segs.get(built.segs.size() - 1);
			left.add(new double[] { last.vertex[2][0], last.vertex[2][1] });
			right.add(new double[] { last.vertex[3][0], last.vertex[3][1] });
			double gap = Math.max(Math.hypot(last.vertex[2][0] - first.vertex[0][0], last.vertex[2][1] - first.vertex[0][1]),
				Math.hypot(last.vertex[3][0] - first.vertex[1][0], last.vertex[3][1] - first.vertex[1][1]));
			check(gap <= 0.01, names[k] + ": the lap closes", String.format(Locale.US, "its end %.4f m from its start", gap));
			// OpenStreetMap's outline points near an edge (within 3 m), in the built track's frame
			double cs = Math.cos(-result.startHeading), sn = Math.sin(-result.startHeading);
			double[] lx = column(left, 0), ly = column(left, 1), rx = column(right, 0), ry = column(right, 1);
			int counted = 0, within = 0;
			for (Raceways.Outline o : outlines)
				for (int i = 0; i < o.lat.length; i++)
				{
					double[] p = loop.xy(o.lat[i], o.lon[i]);
					double px = p[0] - result.startX, py = p[1] - result.startY;
					double qx = px * cs - py * sn, qy = px * sn + py * cs;
					double d = Math.min(toLine(lx, ly, qx, qy), toLine(rx, ry, qx, qy));
					if (d < 3)
					{
						counted++;
						if (d <= 0.3)
							within++;
					}
				}
			near[k] = counted == 0 ? Double.NaN : (double) within / counted;
			// the road's edges at each step's start against the outline's splines (where an edge has one within 3 m)
			edgeMax[k] = edgeP99[k] = Double.NaN;
			List<SmoothingSpline.Curve> edgeCurves = k == 0 ? null : loop.edgeSplines();
			if (edgeCurves != null && !edgeCurves.isEmpty())
			{
				List<Double> off = new ArrayList<Double>();
				double c = Math.cos(result.startHeading), sh = Math.sin(result.startHeading);
				for (double[] q : left.subList(0, left.size() - 1))
					off.add(nearestEdge(edgeCurves, result.startX + q[0] * c - q[1] * sh, result.startY + q[0] * sh + q[1] * c));
				for (double[] q : right.subList(0, right.size() - 1))
					off.add(nearestEdge(edgeCurves, result.startX + q[0] * c - q[1] * sh, result.startY + q[0] * sh + q[1] * c));
				off.removeIf(d -> d >= 3);
				java.util.Collections.sort(off);
				if (!off.isEmpty())
				{
					edgeMax[k] = off.get(off.size() - 1);
					edgeP99[k] = off.get((int) Math.floor(0.99 * (off.size() - 1)));
				}
				System.out.println(String.format(Locale.US, "   the road's edges from the outline's splines: %.3f m at most, 99%% %.3f m", edgeMax[k], edgeP99[k]));
			}
			if (k == 2)
			{
				saved(loop, track, result, outlines);
				refit(loop, start, data, options, track, result);
				fixedWidth(loop, start, outlines);
			}
			System.out.println(String.format(Locale.US, "   outline points within 0.3 m of an edge: %d of %d; narrowest %.1f m", within, counted, narrowest[k]));
		}
		if (!Double.isNaN(near[1]))
			check(near[1] >= 0.9 && near[1] >= near[0], "with splines: the edges on OpenStreetMap's outline",
				String.format(Locale.US, "%.0f%% of its points within 0.3 m (without splines %.0f%%)", near[1] * 100, near[0] * 100));
		check(narrowest[1] >= narrowest[0] - 1, "with splines: nowhere narrower by more than a metre", String.format(Locale.US, "narrowest %.1f m (without %.1f m)", narrowest[1], narrowest[0]));
		if (!Double.isNaN(edgeMax[2]))
		{
			check(edgeMax[2] <= TrackFitter.Options.class.getField("widthTolerance").getDouble(new TrackFitter.Options()) + 0.05,
				"widths measured: the road's edges on the outline's splines, within the width tolerance", String.format(Locale.US,
					"%.3f m at most, 99%% %.3f m (the data's widths: %.3f m, %.3f m)", edgeMax[2], edgeP99[2], edgeMax[1], edgeP99[1]));
			check(near[2] >= near[1], "widths measured: as many outline points on the edges", String.format(Locale.US, "%.0f%% within 0.3 m (the data's widths %.0f%%)",
				near[2] * 100, near[1] * 100));
		}
	}

	/**
	 * Fitting again from what the import kept (utils.ImportRecord and the center
	 * line's spline in the source folder): written and read back, the same fit;
	 * where the track as built starts its segments mapped to the data's; and asked
	 * for segment ends, the fit has them there.
	 */
	private static void refit(RacewayLoop loop, int start, double[][] data, TrackFitter.Options options, LoadedTrack track, TrackFitter.Result result)
		throws Exception
	{
		File dir = Files.createTempDirectory("refit").toFile();
		utils.ImportRecord record = utils.ImportRecord.of(data, null, options, options.centre, loop.alongSpline()[start]);
		double[] built = utils.circuit.BarrierSides.segmentStarts(track.getTrackData().getSegments());
		record.setFit(built, result.startsAlong);
		File recordFile = new File(dir, utils.ImportRecord.SAVED), splinesFile = new File(dir, RacewaySplines.SAVED);
		record.write(recordFile);
		RacewaySplines.of(loop, null).write(splinesFile);
		utils.ImportRecord read = utils.ImportRecord.read(recordFile);
		RacewaySplines splines = RacewaySplines.read(splinesFile);
		TrackFitter.Options again = read.options();
		again.centre = read.centre(splines.centre);
		again.edges = read.edges ? TrackFitter.edges(splines.edges) : null;
		TrackFitter.Result refitted = TrackFitter.importData(read.data, read.start, again);
		double worst = Math.abs(refitted.segments.size() - result.segments.size()) * 1e9;
		for (int i = 0; worst == 0 && i < result.segments.size(); i++)
			worst = Math.max(worst, Math.abs(refitted.startsAlong[i + 1] - result.startsAlong[i + 1]));
		check(worst < 1e-6, "fitted again from what's kept: the same fit", String.format(Locale.US, "%d segments (%d), ends at most %.2g m apart",
			refitted.segments.size(), result.segments.size(), worst));
		double off = 0;
		for (int i = 0; i < built.length; i++)
			off = Math.max(off, Math.abs(read.dataAlong(built[i] - (i == built.length - 1 ? 1e-9 : 0)) - result.startsAlong[i]));
		check(off < 1e-6, "fitted again: the segments' starts along the data", String.format(Locale.US, "at most %.2g m off", off));
		// ends asked for a third and two thirds round: the fit has segments ending there
		double lap = built[built.length - 1];
		again.breaks = new double[] { read.dataAlong(lap / 3), read.dataAlong(2 * lap / 3) };
		TrackFitter.Result ends = TrackFitter.importData(read.data, read.start, again);
		double miss = 0;
		for (double b : again.breaks)
		{
			double nearest = Double.MAX_VALUE;
			for (double a : ends.startsAlong)
				nearest = Math.min(nearest, Math.abs(a - b));
			miss = Math.max(miss, nearest);
		}
		check(miss < 1.0, "fitted again with segment ends asked for: they're there", String.format(Locale.US, "furthest %.3f m off", miss));
		recordFile.delete();
		splinesFile.delete();
		dir.delete();
	}

	/**
	 * A fixed-width track (the experimental preference off): no outline, the same
	 * width each side all round, the edges the center spline's either side, and the
	 * fit's width that one.
	 */
	private static void fixedWidth(RacewayLoop loop, int start, List<Raceways.Outline> outlines) throws Exception
	{
		// the width the outline gives where there are no width tags: the middle of the outline's widths
		double[][] variable = loop.halfWidths();
		List<Double> outlined = new ArrayList<Double>();
		for (int i = 0; i < variable[0].length; i++)
			if (!loop.tagged[i])
				outlined.add(variable[0][i] + variable[1][i]);
		loop.setFixedWidth(outlines, 0.2);
		int[] from = loop.fixedWidthFrom();
		double[][] half = loop.halfWidths();
		double worst = 0;
		for (int i = 0; i < half[0].length; i++)
			worst = Math.max(worst, Math.max(Math.abs(half[0][i] - loop.fixedWidth() / 2), Math.abs(half[1][i] - loop.fixedWidth() / 2)));
		RacewaySplines kept = RacewaySplines.of(loop, "test");
		TrackFitter.Options options = new TrackFitter.Options();
		options.smoothing = 0;
		options.widthSmoothing = 0;
		options.centre = loop.centreLine(start);
		TrackFitter.Result result = TrackFitter.importData(loop.data(start), null, options);
		check(worst == 0 && loop.edgeSplines() == null && kept.edges.isEmpty() && Math.abs(result.typicalWidth - loop.fixedWidth()) < 1e-9,
			"fixed width: no outline, the same width each side all round, the fit's that width",
			String.format(Locale.US, "%s m (half widths off by %.2g m at most), %d edge splines kept, the fit's %s m", number(loop.fixedWidth()), worst,
				kept.edges.size(), number(result.typicalWidth)));
		if (from[1] > 0)
		{
			java.util.Collections.sort(outlined);
			double middle = outlined.get(outlined.size() / 2);
			check(from[0] > 0 || Math.abs(loop.fixedWidth() - middle) <= 0.05 + 1e-9, "fixed width: the outline's width where there are no width tags",
				String.format(Locale.US, "%s m from %d points' widths tagged, %d outlined; the outline's widths' middle %.2f m", number(loop.fixedWidth()), from[0],
					from[1], middle));
		}
	}

	private static String number(double v)
	{
		return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
	}

	/**
	 * The splines kept for Import features (RacewaySplines): written and read again,
	 * the same curves; in another frame, the same curves there; and Import features'
	 * widths from them (RoadSurface.plan) nearer the imported track's widths than from
	 * OpenStreetMap's outline lines, the import having fitted the track to them.
	 */
	private static void saved(RacewayLoop loop, LoadedTrack track, TrackFitter.Result result, List<Raceways.Outline> outlines) throws Exception
	{
		RacewaySplines splines = RacewaySplines.of(loop, "test");
		check(splines != null && splines.centre != null, "the splines kept: the center line's", splines == null ? "none" : splines.edges.size() + " edges");
		if (splines == null)
			return;
		File file = File.createTempFile("splines", ".json");
		file.deleteOnExit();
		splines.write(file);
		RacewaySplines read = RacewaySplines.read(file);
		double worst = 0;
		List<SmoothingSpline.Curve> a = new ArrayList<SmoothingSpline.Curve>(splines.edges), b = new ArrayList<SmoothingSpline.Curve>(read.edges);
		a.add(splines.centre);
		b.add(read.centre);
		for (int i = 0; i < a.size(); i++)
			for (double s = 0; s < a.get(i).length(); s += 0.73)
			{
				double[] p = a.get(i).at(s), q = b.get(i).at(s);
				worst = Math.max(worst, Math.hypot(p[0] - q[0], p[1] - q[1]));
			}
		check(a.size() == b.size() && worst < 1e-5, "the splines written and read again: the same curves",
			String.format(Locale.US, "%d curves, %.1f KB, at most %.2g m apart", a.size(), file.length() / 1024.0, worst));
		// in a frame as Import features has (a track's georeference)
		utils.geo.Imagery.Frame frame = new utils.geo.Imagery.Frame(loop.lat0 + 0.003, loop.lon0 - 0.002, 37);
		RacewaySplines there = read.inFrame(frame);
		double off = 0;
		for (double s = 0; s < read.centre.length(); s += 25)
		{
			double[] p = read.centre.at(s), ll = loop.latLon(p[0], p[1]), q = frame.xy(ll[0], ll[1]);
			off = Math.max(off, there.centre.distance(q[0], q[1]));
		}
		check(off < 1e-4, "the splines in a track's frame: the same curve there", String.format(Locale.US, "%.2g m", off));
		// Import features' widths at each segment end, from the outline's lines and from the splines, in the track's frame
		double c = Math.cos(-result.startHeading), sn = Math.sin(-result.startHeading);
		double ex = -result.startX * c + result.startY * sn, ey = -result.startX * sn - result.startY * c;
		List<double[][]> lines = new ArrayList<double[][]>();
		for (Raceways.Outline o : outlines)
		{
			double[][] line = new double[o.lat.length][];
			for (int i = 0; i < line.length; i++)
			{
				double[] p = loop.xy(o.lat[i], o.lon[i]);
				line[i] = new double[] { p[0] * c - p[1] * sn + ex, p[0] * sn + p[1] * c + ey };
			}
			lines.add(line);
		}
		List<SmoothingSpline.Curve> edges = new ArrayList<SmoothingSpline.Curve>();
		for (SmoothingSpline.Curve e : read.edges)
			edges.add(e.transformed(c, -sn, sn, c, ex, ey));
		if (edges.isEmpty())
			return;
		utils.circuit.RoadSurface.Plan raw = utils.circuit.RoadSurface.plan(track, lines, null, null, null, new ArrayList<utils.circuit.RoadSurface.Wall>());
		utils.circuit.RoadSurface.Plan fit = utils.circuit.RoadSurface.plan(track, lines, new SmoothingSpline.Index(edges), null, null,
			new ArrayList<utils.circuit.RoadSurface.Wall>());
		double[] sum = new double[2];
		int[] count = new int[2];
		SegmentVector segments = track.getTrackData().getSegments();
		for (int s = 0; s < segments.size(); s++)
		{
			double[] now = segments.get(s).getValidMainWidths(track);
			for (int k = 0; k < 2; k++)
			{
				double[] half = (k == 0 ? raw : fit).halves[s];
				for (int side = 0; side < 2; side++)
					if (!Double.isNaN(half[side]))
					{
						sum[k] += Math.abs(half[side] - now[side]);
						count[k]++;
					}
			}
		}
		double mRaw = sum[0] / Math.max(1, count[0]), mFit = sum[1] / Math.max(1, count[1]);
		check(count[1] >= count[0] * 0.95 && mFit <= mRaw, "Import features' widths from the splines: nearer the imported track's",
			String.format(Locale.US, "%d of %d segment ends' half widths, %.3f m off on average (from the outline's lines %d, %.3f m)", count[1],
				2 * segments.size(), mFit, count[0], mRaw));
	}

	/** @return how far (px, py) is from the curve, exactly (on its cubics, not its samples) */
	/** @return the point r from the origin, i of n round */
	private static double[] polar(double r, int i, int n)
	{
		double t = 2 * Math.PI * i / n;
		return new double[] { r * Math.cos(t), r * Math.sin(t) };
	}

	private static double nearest(SmoothingSpline.Curve c, double px, double py)
	{
		return c.distance(px, py);
	}

	/** @return how far (px, py) is from the line through the points */
	private static double toLine(double[] x, double[] y, double px, double py)
	{
		double best = Double.POSITIVE_INFINITY;
		for (int i = 0; i + 1 < x.length; i++)
		{
			double ex = x[i + 1] - x[i], ey = y[i + 1] - y[i], l2 = ex * ex + ey * ey;
			double t = l2 > 0 ? Math.max(0, Math.min(1, ((px - x[i]) * ex + (py - y[i]) * ey) / l2)) : 0;
			best = Math.min(best, Math.hypot(x[i] + ex * t - px, y[i] + ey * t - py));
		}
		return best;
	}

	private static double[] column(List<double[]> points, int k)
	{
		double[] v = new double[points.size()];
		for (int i = 0; i < v.length; i++)
			v[i] = points.get(i)[k];
		return v;
	}

	private static double nearestEdge(List<SmoothingSpline.Curve> curves, double x, double y)
	{
		double best = Double.MAX_VALUE;
		for (SmoothingSpline.Curve c : curves)
			best = Math.min(best, c.distance(x, y));
		return best;
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}

	private static LoadedTrack load(File file) throws Exception
	{
		LoadedTrack settings = new LoadedTrack(GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		LoadedTrack track = TrackLoader.load(file, settings, (title, message, error) -> {});
		refresh(track);
		return track;
	}

	private static void refresh(LoadedTrack track) throws Exception
	{
		track.getTrackData().calculateSegmentValues(track);
		Properties.getInstance().setCurrentA(0);
		Properties.getInstance().setCurrentX(0);
		Properties.getInstance().setCurrentY(0);
		SegmentVector segments = track.getTrackData().getSegments();
		for (int i = 0; i < segments.size(); i++)
		{
			segments.get(i).setCount(i + 1);
			segments.get(i).calcShape(track);
		}
	}

	private static void install(LoadedTrack track, TrackFitter.Result result) throws Exception
	{
		SegmentVector segments = new SegmentVector();
		for (Segment s : result.segments)
			segments.add(s);
		segments.get(0).setSurface(MainTrack.DEFAULT_SURFACE);
		track.getTrackData().setSegments(segments);
		track.getTrackData().getMainTrack().setProfilStepsLength(MainTrack.DEFAULT_PROFIL_STEPS_LENGTH);
		track.getTrackData().getMainTrack().setWidth(result.typicalWidth);
		refresh(track);
	}
}
