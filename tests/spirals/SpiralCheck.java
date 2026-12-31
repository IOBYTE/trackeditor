package utils;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Map;

import utils.check.LoadedTrack;
import utils.check.TrackLoader;
import utils.circuit.Curve;
import utils.circuit.GameTrack;
import utils.circuit.MainTrack;
import utils.circuit.Segment;
import utils.circuit.SegmentSplitter;

/**
 * Checks the import's spirals (TrackFitter.Options.spirals) on a track: its road,
 * sampled, is the data, fitted with arcs and with spirals. Then:
 * <ul>
 * <li>some corners become spirals;</li>
 * <li>the lap closes: it ends where and as it starts;</li>
 * <li>the road's edges are as near the data's as the arcs' are, but for the
 * tolerance; their heights too, but for the height tolerance;</li>
 * <li>a spiral split where each of its steps ends (as the hairpin zippers have it)
 * becomes arcs, and the road doesn't move; split anywhere, it doesn't move
 * either;</li>
 * <li>no spiral is built in one step, and a fitted piece written as a curve
 * (TrackFitter.curve) and built as the game builds it turns and ends as the fitter
 * walked it: a spiral too short for two steps too (the game turns a one-step
 * spiral by its length over its start radius, not by its arc).</li>
 * </ul>
 * Arguments: the track's file, and the tolerance (m, 0.5 if left out).
 */
public class SpiralCheck
{
	private static int	failed;

	public static void main(String[] args) throws Exception
	{
		File file = new File(args[0]);
		double tolerance = args.length > 1 ? Double.parseDouble(args[1]) : 0.5;
		LoadedTrack track = load(file);
		writtenAsWalked(track);
		double[][] data = data(track);

		TrackFitter.Options options = new TrackFitter.Options();
		TrackFitter.Result arcs = TrackFitter.fit(data[0], data[1], data[2], data[3], data[4], data[5], options);
		double[] arcsOff = offsets(track, arcs, data);
		options.spirals = true;
		options.spiralTolerance = tolerance;
		long start = System.currentTimeMillis();
		TrackFitter.Result spirals = TrackFitter.fit(data[0], data[1], data[2], data[3], data[4], data[5], options);
		long took = System.currentTimeMillis() - start;
		System.out.println("arcs:    " + arcs.summary().split("\\R")[0]);
		System.out.println("spirals: " + spirals.summary().split("\\R")[0] + String.format(Locale.US, " (%.1f s)", took / 1000.0));
		check(spirals.spiralCorners > 0, "some corners become spirals", spirals.spiralCorners + " corners");

		track = load(file);
		double[] spiralsOff = offsets(track, spirals, data);
		int oneStep = 0;
		for (Segment segment : track.getTrackData().getSegments())
			if (segment instanceof Curve && ((Curve) segment).getValidRadiusEnd() != ((Curve) segment).getRadiusStart() && segment.nbSteps < 2)
				oneStep++;
		check(oneStep == 0, "no spiral built in one step", oneStep + " of " + spirals.spirals);
		System.out.println(String.format(Locale.US, "edges from the data: arcs %.3f m at most (99%% %.3f), spirals %.3f m (99%% %.3f);"
			+ " heights: arcs %.3f m, spirals %.3f m", arcsOff[0], arcsOff[1], spiralsOff[0], spiralsOff[1], arcsOff[2], spiralsOff[2]));
		GameTrack built = GameTrack.build(track);
		GameTrack.Seg first = built.segs.get(0), last = built.segs.get(built.segs.size() - 1);
		double gap = Math.max(Math.hypot(last.vertex[2][0] - first.vertex[0][0], last.vertex[2][1] - first.vertex[0][1]),
			Math.hypot(last.vertex[3][0] - first.vertex[1][0], last.vertex[3][1] - first.vertex[1][1]));
		check(gap <= 0.01, "the lap closes", String.format(Locale.US, "its end %.4f m from its start", gap));
		check(spiralsOff[1] <= arcsOff[1] + tolerance && spiralsOff[0] <= arcsOff[0] + tolerance, "the edges as near the data's as the arcs', but for the tolerance",
			String.format(Locale.US, "%.3f m at most, 99%% %.3f m", spiralsOff[0], spiralsOff[1]));
		check(spiralsOff[2] <= arcsOff[2] + options.heightTolerance, "the edges' heights as near the data's as the arcs', but for the height tolerance",
			String.format(Locale.US, "%.3f m at most", spiralsOff[2]));

		lapsClosed(track.getTrackData().getSegments());

		// the spirals split where their steps end, and in the middle of one
		List<double[]> before = road(track);
		int spiralCount = 0, pieces = 0, notArcs = 0;
		SegmentSplitter splitter = new SegmentSplitter(track);
		for (int i = track.getTrackData().getSegments().size() - 1; i >= 0; i--)
		{
			Segment segment = track.getTrackData().getSegments().get(i);
			if (!(segment instanceof Curve) || ((Curve) segment).getValidRadiusEnd() == ((Curve) segment).getRadiusStart())
				continue;
			spiralCount++;
			int steps = segment.nbSteps;
			// the last first: each piece split is the segment's first part
			for (int k = steps - 1; k >= 1; k--)
			{
				if (splitter.splitAtFraction(segment, (double) k / (k + 1)) != null)
					pieces++;
				refresh(track);
			}
		}
		for (Segment segment : track.getTrackData().getSegments())
			if (segment instanceof Curve && ((Curve) segment).getValidRadiusEnd() != ((Curve) segment).getRadiusStart())
				notArcs++;
		double[] moved = moved(before, road(track));
		check(notArcs == 0 && pieces > spiralCount, "the spirals split where each step ends are arcs",
			String.format(Locale.US, "%d spirals into %d pieces, %d not arcs", spiralCount, pieces + spiralCount, notArcs));
		check(moved[0] <= 0.001 && moved[1] <= 0.002, "and the road doesn't move", String.format(Locale.US, "%.4f m, heights %.4f m", moved[0], moved[1]));

		track = load(file);
		TrackFitter.Result again = TrackFitter.fit(data[0], data[1], data[2], data[3], data[4], data[5], options);
		install(track, again);
		before = road(track);
		int split = 0;
		splitter = new SegmentSplitter(track);
		for (int i = track.getTrackData().getSegments().size() - 1; i >= 0; i--)
		{
			Segment segment = track.getTrackData().getSegments().get(i);
			if (segment instanceof Curve && ((Curve) segment).getValidRadiusEnd() != ((Curve) segment).getRadiusStart() && segment.nbSteps >= 3
				&& splitter.splitAtFraction(segment, 0.43) != null)
				split++;
		}
		refresh(track);
		moved = moved(before, road(track));
		check(split > 0 && moved[0] <= 0.001 && moved[1] <= 0.002, "a spiral split anywhere: the road doesn't move",
			String.format(Locale.US, "%d split, %.4f m, heights %.4f m", split, moved[0], moved[1]));

		lengthsMet();

		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * Fitted pieces written as curves (TrackFitter.curve), each built alone as the
	 * game builds it (Curve.calcShape, GameTrack.build): each turns by its turn and
	 * ends where the fitter walked it (TrackFitter.Spiral.walk). Among them spirals
	 * too short for two steps, written as arcs: Interlagos's that, as a spiral, the
	 * game turned 0.44 degrees less than fitted, and one that widens. Leaves the
	 * track's segments as they were.
	 *
	 * @param track the track the pieces are built in (its settings), one at a time
	 * @throws Exception when a piece can't be built
	 */
	private static void writtenAsWalked(LoadedTrack track) throws Exception
	{
		// start radius, end radius (m), turn (degrees, to the left positive)
		double[][] pieces = { { 32.124, 24.190, -3.5667 }, { 32.497, 37.582, 3.5202 }, { 60, 30, 25 }, { 25, 70, -40 }, { 40, 40, -10 } };
		SegmentVector kept = track.getTrackData().getSegments();
		double turnOff = 0, endOff = 0, gameOff = 0;
		int spirals = 0, arcs = 0, oneStep = 0;
		for (double[] p : pieces)
		{
			double rs = p[0], re = p[1], arc = Math.toRadians(p[2]);
			double length = TrackFitter.Spiral.length(rs, re, arc, TrackFitter.STEP_LENGTH);
			if (TrackFitter.Spiral.steps(rs, re, arc, TrackFitter.STEP_LENGTH) == 1 && re != rs)
				oneStep++;
			Curve curve = TrackFitter.curve(length, arc, re == rs ? Double.NaN : re / rs, null);
			if (curve.getRadiusEnd() == curve.getRadiusStart())
				arcs++;
			else
				spirals++;
			curve.setSurface(MainTrack.DEFAULT_SURFACE);
			SegmentVector one = new SegmentVector();
			one.add(curve);
			track.getTrackData().setSegments(one);
			refresh(track);
			double[] end = TrackFitter.Spiral.walk(rs, re, arc, TrackFitter.STEP_LENGTH, 0, 0, 0, new double[0])[0];
			double turned = curve.endTrackAlpha - curve.startTrackAlpha;
			turned = Math.atan2(Math.sin(turned), Math.cos(turned));
			turnOff = Math.max(turnOff, Math.abs(turned - arc));
			endOff = Math.max(endOff, Math.hypot(curve.endTrackCenter.x - end[0], curve.endTrackCenter.y - end[1]));
			// the game's road: its last step's end, halfway across
			List<GameTrack.Seg> built = GameTrack.build(track).segs;
			float[][] v = built.get(built.size() - 1).vertex;
			gameOff = Math.max(gameOff, Math.hypot((v[2][0] + v[3][0]) / 2 - end[0], (v[2][1] + v[3][1]) / 2 - end[1]));
		}
		track.getTrackData().setSegments(kept);
		refresh(track);
		check(oneStep == 2 && arcs == 3 && spirals == 2, "spirals too short for two steps written as arcs", String.format(Locale.US,
			"%d pieces: %d one-step spirals; written as %d spirals and %d arcs", pieces.length, oneStep, spirals, arcs));
		check(turnOff < 1e-6 && endOff < 0.001 && gameOff < 0.001, "each built as the game builds it turns and ends as the fitter walked it",
			String.format(Locale.US, "turn off by %.5f degrees, end by %.4f m (the game's road %.4f m)", Math.toDegrees(turnOff), endOff, gameOff));
	}

	/**
	 * The radii found for spirals of many lengths, turns and shapes (Spiral.radii): each
	 * as long as asked for as the game builds it, also where one more of the game's steps
	 * makes its length jump, and still once written to a track file (floats).
	 */
	private static void lengthsMet()
	{
		Random random = new Random(1);
		double off = 0, written = 0, reshaped = 0;
		int count = 200000, changed = 0;
		for (int i = 0; i < count; i++)
		{
			double length = 9 + random.nextDouble() * 80, arc = 0.1 + random.nextDouble() * 1.5;
			double shape = Math.exp((random.nextDouble() * 2 - 1) * 2.5);
			double[] radii = TrackFitter.Spiral.radii(length, arc, shape, TrackFitter.STEP_LENGTH);
			off = Math.max(off, Math.abs(TrackFitter.Spiral.length(radii[0], radii[1], arc, TrackFitter.STEP_LENGTH) - length));
			written = Math.max(written, Math.abs(TrackFitter.Spiral.length((float) radii[0], (float) radii[1],
				Math.toRadians((float) Math.toDegrees(arc)), TrackFitter.STEP_LENGTH) - length));
			double power = Math.log(radii[1] / radii[0]) / Math.log(shape);
			if (Math.abs(power - 1) > 1e-6)
				changed++;
			reshaped = Math.max(reshaped, Math.abs(radii[1] / radii[0] / shape - 1));
		}
		check(off < 1e-6 && written < 1e-3, "spirals as long as asked for as the game builds them", String.format(Locale.US,
			"%d: %.1e m off at most, %.1e m once written; %d of another shape, by %.1f%% at most", count, off, written, changed, reshaped * 100));
	}

	/**
	 * Fitted pieces' lengths nudged so that the lap closes (TrackFitter.close), as the
	 * game builds them: the lap's own, each up to 1% longer or shorter, many times over.
	 */
	private static void lapsClosed(List<Segment> segments)
	{
		int n = segments.size(), laps = 200, open = 0, spirals = 0;
		double[] length = new double[n], arc = new double[n], shape = new double[n];
		boolean[] straight = new boolean[n];
		for (int i = 0; i < n; i++)
		{
			length[i] = segments.get(i).getLength();
			shape[i] = Double.NaN;
			straight[i] = !(segments.get(i) instanceof Curve);
			if (straight[i])
				continue;
			Curve curve = (Curve) segments.get(i);
			arc[i] = "lft".equals(curve.getType()) ? curve.getArcRad() : -curve.getArcRad();
			length[i] = TrackFitter.Spiral.length(curve.getRadiusStart(), curve.getValidRadiusEnd(), arc[i], TrackFitter.STEP_LENGTH);
			if (curve.getValidRadiusEnd() != curve.getRadiusStart())
			{
				shape[i] = curve.getValidRadiusEnd() / curve.getRadiusStart();
				spirals++;
			}
		}
		Random random = new Random(1);
		double worst = 0;
		for (int lap = 0; lap < laps; lap++)
		{
			double[] nudged = length.clone();
			for (int i = 0; i < n; i++)
				nudged[i] *= 1 + 0.02 * (random.nextDouble() - 0.5);
			double gap = TrackFitter.close(nudged, arc, straight, shape, 0);
			worst = Math.max(worst, gap);
			if (gap > 0.001)
				open++;
		}
		check(open == 0 && spirals > 0, "laps with spirals close", String.format(Locale.US, "%d with %d spirals each: %d open, %.1e m at most", laps, spirals, open, worst));
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + ": " + detail);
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

	/** the track's segments made the fit's, as a new track gets them */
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

	/** The road's edges every so often: left x, y, right x, y, left z, right z. */
	private static List<double[]> edges(LoadedTrack track, int perStep)
	{
		List<double[]> out = new ArrayList<double[]>();
		for (GameTrack.Seg m : GameTrack.build(track).segs)
			for (int k = 0; k < perStep; k++)
			{
				double f = (double) k / perStep;
				double[] l = at(m, 0, f), r = at(m, 1, f);
				out.add(new double[] { l[0], l[1], r[0], r[1], m.vertex[0][2] + (m.vertex[2][2] - m.vertex[0][2]) * f,
					m.vertex[1][2] + (m.vertex[3][2] - m.vertex[1][2]) * f });
			}
		return out;
	}

	private static double[] at(GameTrack.Seg m, int side, double f)
	{
		float[][] v = m.vertex;
		double ax = v[side][0], ay = v[side][1], bx = v[2 + side][0], by = v[2 + side][1];
		if (m.type == GameTrack.TR_STR)
			return new double[] { ax + (bx - ax) * f, ay + (by - ay) * f };
		double a0 = Math.atan2(ay - m.centerY, ax - m.centerX), a1 = Math.atan2(by - m.centerY, bx - m.centerX), da = a1 - a0;
		while (da > Math.PI)
			da -= 2 * Math.PI;
		while (da < -Math.PI)
			da += 2 * Math.PI;
		double r0 = Math.hypot(ax - m.centerX, ay - m.centerY), r1 = Math.hypot(bx - m.centerX, by - m.centerY);
		return new double[] { m.centerX + (r0 + (r1 - r0) * f) * Math.cos(a0 + da * f), m.centerY + (r0 + (r1 - r0) * f) * Math.sin(a0 + da * f) };
	}

	/** the road as data: its middle, half widths and edges' heights */
	private static double[][] data(LoadedTrack track)
	{
		List<double[]> e = edges(track, 4);
		int n = e.size();
		double[][] d = new double[6][n];
		for (int i = 0; i < n; i++)
		{
			double[] p = e.get(i);
			d[0][i] = (p[0] + p[2]) / 2;
			d[1][i] = (p[1] + p[3]) / 2;
			d[2][i] = d[3][i] = Math.hypot(p[0] - p[2], p[1] - p[3]) / 2;
			d[4][i] = p[4];
			d[5][i] = p[5];
		}
		return d;
	}

	/**
	 * @return how far the fit's edges are from the data's at most, at the 99th
	 *         percentile, and how far their heights are at most, m (the fit installed
	 *         in the track)
	 */
	private static double[] offsets(LoadedTrack track, TrackFitter.Result result, double[][] data) throws Exception
	{
		install(track, result);
		List<double[]> fitted = edges(track, 8);
		Grid grid = new Grid(fitted);
		double c = Math.cos(-result.startHeading), s = Math.sin(-result.startHeading);
		int n = data[0].length;
		double[] off = new double[n];
		double heights = 0;
		for (int i = 0; i < n; i++)
			for (int side = 0; side < 2; side++)
			{
				// the data's edge, in the fit's frame (its start at 0, 0 heading along x)
				double nx = -(data[1][(i + 1) % n] - data[1][(i + n - 1) % n]), ny = data[0][(i + 1) % n] - data[0][(i + n - 1) % n];
				double l = Math.hypot(nx, ny);
				double w = side == 0 ? data[3][i] : -data[2][i];
				double ex = data[0][i] + nx / l * w - result.startX, ey = data[1][i] + ny / l * w - result.startY;
				double x = ex * c - ey * s, y = ex * s + ey * c;
				double[] near = grid.nearest(x, y, side);
				off[i] = Math.max(off[i], near[0]);
				heights = Math.max(heights, Math.abs(near[1] - data[4 + side][i]));
			}
		double[] sorted = off.clone();
		Arrays.sort(sorted);
		return new double[] { sorted[n - 1], sorted[(int) (n * 0.99)], heights };
	}

	/** The fitted edges' pieces, found by where they are. */
	private static final class Grid
	{
		private static final double			CELL	= 5;
		private final List<double[]>		edges;
		private final Map<Long, List<Integer>>	cells	= new HashMap<Long, List<Integer>>();

		Grid(List<double[]> edges)
		{
			this.edges = edges;
			for (int i = 0; i < edges.size(); i++)
				for (int side = 0; side < 2; side++)
				{
					double[] p = edges.get(i);
					cells.computeIfAbsent(key(p[2 * side], p[2 * side + 1]), k -> new ArrayList<Integer>()).add(i);
				}
		}

		private static long key(double x, double y)
		{
			return (long) Math.floor(x / CELL) * 1000003L + (long) Math.floor(y / CELL);
		}

		/** @return the distance to the nearest piece of that edge, and its height there */
		double[] nearest(double x, double y, int side)
		{
			double best = Double.POSITIVE_INFINITY, z = Double.NaN;
			for (int dx = -2; dx <= 2; dx++)
				for (int dy = -2; dy <= 2; dy++)
				{
					List<Integer> in = cells.get(key(x + dx * CELL, y + dy * CELL));
					if (in == null)
						continue;
					for (int i : in)
					{
						double[] p = edges.get(i), q = edges.get((i + 1) % edges.size());
						double ax = p[2 * side], ay = p[2 * side + 1], bx = q[2 * side], by = q[2 * side + 1];
						double vx = bx - ax, vy = by - ay, len = vx * vx + vy * vy;
						double t = len > 0 ? Math.max(0, Math.min(1, ((x - ax) * vx + (y - ay) * vy) / len)) : 0;
						double d = Math.hypot(x - ax - t * vx, y - ay - t * vy);
						if (d < best)
						{
							best = d;
							z = p[4 + side] + (q[4 + side] - p[4 + side]) * t;
						}
					}
				}
			return new double[] { best, z };
		}
	}

	/** the road's step corners: x, y, z of each */
	private static List<double[]> road(LoadedTrack track)
	{
		List<double[]> out = new ArrayList<double[]>();
		for (GameTrack.Seg m : GameTrack.build(track).segs)
			for (int k = 0; k < 4; k++)
				out.add(new double[] { m.vertex[k][0], m.vertex[k][1], m.vertex[k][2], k });
		return out;
	}

	/** @return how far the corners after are from the edges before at most, and their heights */
	private static double[] moved(List<double[]> before, List<double[]> after)
	{
		List<double[]> edges = new ArrayList<double[]>();
		for (int i = 0; i + 3 < before.size(); i += 4)
			edges.add(new double[] { before.get(i)[0], before.get(i)[1], before.get(i + 1)[0], before.get(i + 1)[1], before.get(i)[2], before.get(i + 1)[2] });
		// the last step's end too
		double[] e = before.get(before.size() - 2), f = before.get(before.size() - 1);
		edges.add(new double[] { e[0], e[1], f[0], f[1], e[2], f[2] });
		Grid grid = new Grid(edges);
		double most = 0, heights = 0;
		for (double[] p : after)
		{
			int side = (int) p[3] % 2;
			double[] near = grid.nearest(p[0], p[1], side);
			most = Math.max(most, near[0]);
			heights = Math.max(heights, Math.abs(near[1] - p[2]));
		}
		return new double[] { most, heights };
	}
}
