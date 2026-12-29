package utils;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import utils.check.LoadedTrack;
import utils.check.TrackLoader;
import utils.circuit.Curve;
import utils.circuit.GameTrack;
import utils.circuit.MainTrack;
import utils.circuit.Segment;

/**
 * Checks that the OpenStreetMap import's fitter (TrackFitter.fit) gives the same lap
 * however the same road comes to it, and a sound one from data that isn't clean: a
 * made-up lap (LAP), its center line sampled every SPACING m with its widths, is
 * fitted as the import does, then again
 * <ul>
 * <li>moved (MOVE) and turned (TURNS): the same segments, each the same kind,
 * straights as long within a millimetre, radii within a millimetre a kilometre,
 * arcs within a hundredth of a degree;</li>
 * <li>starting a third of the way round, sampled twice and half as often, with
 * every tenth point twice (a way's shared nodes), and with the points a few
 * centimetres off the line by turns (NOISE): the lap as long within 0.5%, as near
 * the data within NEAR m.</li>
 * </ul>
 * Each fit, built by the game (GameTrack) on the test track, must close (its end
 * within 1 cm of its start), be as long as the data's lap within 0.5%, and have no
 * segment shorter than SHORTEST m and no curve tighter than half the lap's tightest.
 * <p>
 * Usage: FitterCheck path/to/track.xml (any CSR track: its segments are replaced)
 */
public class FitterCheck
{
	/** how far apart the data's points are, m */
	static final double		SPACING		= 2;
	/** how far the lap is moved for the moved fit, m */
	static final double[]	MOVE		= { 5432.25, -3210.5 };
	/** how far the lap is turned for the turned fits, degrees */
	static final double[]	TURNS		= { 30, 200 };
	/** how far the noisy data's points are off the line, by turns, m */
	static final double		NOISE		= 0.04;
	/** how much further from the data a fit of the same road given another way may be, m (where it starts and the points' noise move the segment ends) */
	static final double		NEAR		= 0.15;
	/** the shortest a segment may be from the data that isn't clean, m */
	static final double		SHORTEST	= 1;
	/** the checks failed so far */
	private static int		failed;

	/** Not made: the checks are static. */
	private FitterCheck()
	{
	}

	/**
	 * Runs the checks, then exits 0 when they all passed, else 1.
	 *
	 * @param args the test track's file
	 */
	public static void main(String[] args) throws Exception
	{
		File file = new File(args[0]);
		double[][] data = lap(SPACING, 0);
		double tightest = tightest();
		TrackFitter.Result base = fit(data);
		double lapLength = length(data);
		System.out.println(String.format(Locale.US, "The lap: %.1f m round, its tightest curve %.1f m.", lapLength, tightest));
		System.out.println("as made:       " + base.summary().split("\\R")[0]);
		sound("as made", file, base, lapLength, tightest);

		// moved and turned: the same lap
		same("moved", fit(moved(data, MOVE[0], MOVE[1], 0)), base);
		for (double turn : TURNS)
			same(String.format(Locale.US, "turned %.0f deg", turn), fit(moved(data, 0, 0, turn)), base);

		// the same road, given another way
		List<Object[]> others = new ArrayList<Object[]>();
		others.add(new Object[] { "a third round", shifted(data, data[0].length / 3) });
		others.add(new Object[] { "every 1 m", lap(SPACING / 2, 0) });
		others.add(new Object[] { "every 4 m", lap(SPACING * 2, 0) });
		others.add(new Object[] { "points twice", twice(data, 10) });
		others.add(new Object[] { "noisy", lap(SPACING, NOISE) });
		for (Object[] other : others)
		{
			String name = (String) other[0];
			TrackFitter.Result result = fit((double[][]) other[1]);
			System.out.println(String.format(Locale.US, "%-14s ", name + ":") + result.summary().split("\\R")[0]);
			sound(name, file, result, lapLength, tightest);
			check(Math.abs(result.length - base.length) <= 0.005 * base.length, name + ": the lap as long as made's, within 0.5%",
				String.format(Locale.US, "%.1f m, as made %.1f m", result.length, base.length));
			check(result.maxOffset <= base.maxOffset + NEAR, name + ": as near the data as made's, within " + NEAR + " m",
				String.format(Locale.US, "%.3f m at most, as made %.3f m", result.maxOffset, base.maxOffset));
		}
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** @return the fit, as the import has it (its default options) */
	private static TrackFitter.Result fit(double[][] data)
	{
		return TrackFitter.fit(data[0], data[1], data[2], data[3], null, null, new TrackFitter.Options());
	}

	/**
	 * The made-up lap's center line: a rounded square with a bulge, a dent and a
	 * tighter bend, every spacing m along it, the widths changing slowly (5 to 7 m
	 * each side).
	 *
	 * @param noise how far the points are off the line by turns (left, right, a few
	 *            at a time), m
	 * @return x, y, the widths to the right and left
	 */
	static double[][] lap(double spacing, double noise)
	{
		// the line, finely, and how far along each point is
		int fine = 20000;
		double[] fx = new double[fine + 1], fy = new double[fine + 1], along = new double[fine + 1];
		for (int i = 0; i <= fine; i++)
		{
			double[] p = line(2 * Math.PI * i / fine);
			fx[i] = p[0];
			fy[i] = p[1];
			if (i > 0)
				along[i] = along[i - 1] + Math.hypot(fx[i] - fx[i - 1], fy[i] - fy[i - 1]);
		}
		double total = along[fine];
		int n = (int) Math.round(total / spacing);
		double[][] c = new double[4][n];
		int k = 0;
		for (int i = 0; i < n; i++)
		{
			double s = total * i / n;
			while (k + 1 < fine && along[k + 1] < s)
				k++;
			double f = (s - along[k]) / (along[k + 1] - along[k]);
			double x = fx[k] + (fx[k + 1] - fx[k]) * f, y = fy[k] + (fy[k + 1] - fy[k]) * f;
			// off the line square to it, by turns: three points one way, three the other
			double dx = fx[k + 1] - fx[k], dy = fy[k + 1] - fy[k], d = Math.hypot(dx, dy);
			double off = noise * ((i / 3) % 2 == 0 ? 1 : -1);
			c[0][i] = x - dy / d * off;
			c[1][i] = y + dx / d * off;
			c[2][i] = 6 + Math.sin(2 * Math.PI * s / total * 3);
			c[3][i] = 6 + Math.cos(2 * Math.PI * s / total * 2);
		}
		return c;
	}

	/** @return the made-up lap's center line at t (0 to 2 pi round), m */
	private static double[] line(double t)
	{
		// a squircle 900 m by 600 m, with a bulge, a dent and a tighter bend
		double c = Math.cos(t), s = Math.sin(t);
		double r = 1 / Math.pow(Math.pow(Math.abs(c), 4) + Math.pow(Math.abs(s), 4), 0.25);
		r += 0.12 * Math.exp(-Math.pow((t - 1.2) / 0.15, 2)) - 0.1 * Math.exp(-Math.pow((t - 3.6) / 0.2, 2))
			+ 0.08 * Math.exp(-Math.pow((t - 5.2) / 0.08, 2));
		return new double[] { 450 * r * c, 300 * r * s };
	}

	/** @return the made-up lap's tightest curve's radius, m (from its line, finely) */
	static double tightest()
	{
		int fine = 20000;
		double least = Double.MAX_VALUE;
		for (int i = 0; i < fine; i++)
		{
			double[] a = line(2 * Math.PI * (i - 1) / fine), b = line(2 * Math.PI * i / fine), c = line(2 * Math.PI * (i + 1) / fine);
			double ab = Math.hypot(b[0] - a[0], b[1] - a[1]), bc = Math.hypot(c[0] - b[0], c[1] - b[1]), ca = Math.hypot(a[0] - c[0], a[1] - c[1]);
			double cross = Math.abs((b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]));
			if (cross > 1e-12)
				least = Math.min(least, ab * bc * ca / (2 * cross));
		}
		return least;
	}

	/** @return how long the data's lap is, its points joined straight, m */
	static double length(double[][] data)
	{
		double total = 0;
		int n = data[0].length;
		for (int i = 0; i < n; i++)
			total += Math.hypot(data[0][(i + 1) % n] - data[0][i], data[1][(i + 1) % n] - data[1][i]);
		return total;
	}

	/** @return the data moved by (dx, dy) and turned by turn degrees round (0, 0) */
	static double[][] moved(double[][] data, double dx, double dy, double turn)
	{
		double a = Math.toRadians(turn), c = Math.cos(a), s = Math.sin(a);
		double[][] out = new double[4][data[0].length];
		for (int i = 0; i < data[0].length; i++)
		{
			out[0][i] = c * data[0][i] - s * data[1][i] + dx;
			out[1][i] = s * data[0][i] + c * data[1][i] + dy;
			out[2][i] = data[2][i];
			out[3][i] = data[3][i];
		}
		return out;
	}

	/** @return the data starting at its kth point */
	static double[][] shifted(double[][] data, int k)
	{
		int n = data[0].length;
		double[][] out = new double[4][n];
		for (int j = 0; j < 4; j++)
			for (int i = 0; i < n; i++)
				out[j][i] = data[j][(i + k) % n];
		return out;
	}

	/** @return the data with every every'th point twice */
	static double[][] twice(double[][] data, int every)
	{
		int n = data[0].length, m = n + n / every;
		double[][] out = new double[4][m];
		int at = 0;
		for (int i = 0; i < n; i++)
			for (int r = 0; r < (i % every == every - 1 ? 2 : 1) && at < m; r++, at++)
				for (int j = 0; j < 4; j++)
					out[j][at] = data[j][i];
		return out;
	}

	/** Checks that a fit is the same lap as another: the same segments, each as long and turning as much. */
	private static void same(String name, TrackFitter.Result result, TrackFitter.Result base)
	{
		System.out.println(String.format(Locale.US, "%-14s ", name + ":") + result.summary().split("\\R")[0]);
		boolean count = result.segments.size() == base.segments.size();
		check(count, name + ": as many segments as made's", result.segments.size() + ", as made " + base.segments.size());
		if (!count)
			return;
		double worstLength = 0, worstArc = 0, worstRadius = 0;
		int kinds = 0;
		for (int i = 0; i < base.segments.size(); i++)
		{
			Segment a = result.segments.get(i), b = base.segments.get(i);
			if (a instanceof Curve != b instanceof Curve || (a instanceof Curve && !((Curve) a).getType().equals(((Curve) b).getType())))
			{
				kinds++;
				continue;
			}
			if (a instanceof Curve)
			{
				// (a radius to a millionth of itself: a millimetre in 1 km)
				Curve ca = (Curve) a, cb = (Curve) b;
				worstArc = Math.max(worstArc, Math.abs(ca.getArcDeg() - cb.getArcDeg()));
				worstRadius = Math.max(worstRadius, Math.max(Math.abs(ca.getRadiusStart() - cb.getRadiusStart()) / Math.max(1, cb.getRadiusStart() / 1000),
					Math.abs(ca.getValidRadiusEnd() - cb.getValidRadiusEnd()) / Math.max(1, cb.getValidRadiusEnd() / 1000)));
			}
			else
				worstLength = Math.max(worstLength, Math.abs(a.getLength() - b.getLength()));
		}
		check(kinds == 0, name + ": each segment the same kind (straight, left or right) as made's", kinds + " not");
		check(worstLength <= 0.001 && worstRadius <= 0.001 && worstArc <= 0.01,
			name + ": each as long and turning as much as made's (straights 1 mm, radii 1 mm a km, arcs 0.01 deg)",
			String.format(Locale.US, "straights %.4f m, radii %.4f m a km, arcs %.4f deg apart at most", worstLength, worstRadius, worstArc));
	}

	/** Checks that a fit is a sound lap: it closes, as built by the game, and has no stray segments. */
	private static void sound(String name, File file, TrackFitter.Result result, double lapLength, double tightest) throws Exception
	{
		LoadedTrack track = TrackLoader.load(file, settings(), (title, message, error) -> {});
		SegmentVector segments = new SegmentVector();
		for (Segment s : result.segments)
			segments.add(s);
		segments.get(0).setSurface(MainTrack.DEFAULT_SURFACE);
		track.getTrackData().setSegments(segments);
		track.getTrackData().getMainTrack().setProfilStepsLength(MainTrack.DEFAULT_PROFIL_STEPS_LENGTH);
		track.getTrackData().getMainTrack().setWidth(result.typicalWidth);
		track.getTrackData().calculateSegmentValues(track);
		Properties.getInstance().setCurrentA(0);
		Properties.getInstance().setCurrentX(0);
		Properties.getInstance().setCurrentY(0);
		for (int i = 0; i < segments.size(); i++)
		{
			segments.get(i).setCount(i + 1);
			segments.get(i).calcShape(track);
		}
		GameTrack built = GameTrack.build(track);
		GameTrack.Seg first = built.segs.get(0), last = built.segs.get(built.segs.size() - 1);
		double gap = Math.max(Math.hypot(last.vertex[2][0] - first.vertex[0][0], last.vertex[2][1] - first.vertex[0][1]),
			Math.hypot(last.vertex[3][0] - first.vertex[1][0], last.vertex[3][1] - first.vertex[1][1]));
		check(gap <= 0.01, name + ": the lap closes", String.format(Locale.US, "its end %.4f m from its start", gap));
		check(Math.abs(result.length - lapLength) <= 0.005 * lapLength, name + ": the lap as long as the data's, within 0.5%",
			String.format(Locale.US, "%.1f m, the data's %.1f m", result.length, lapLength));
		double shortest = Double.MAX_VALUE, tightestFit = Double.MAX_VALUE;
		String which = "", tightWhich = "";
		for (Segment s : result.segments)
		{
			if (s.getLength() < shortest)
			{
				shortest = s.getLength();
				which = s.getName();
			}
			if (s instanceof Curve)
			{
				double r = Math.min(((Curve) s).getRadiusStart(), ((Curve) s).getValidRadiusEnd());
				if (r < tightestFit)
				{
					tightestFit = r;
					tightWhich = s.getName();
				}
			}
		}
		check(shortest >= SHORTEST, name + ": no segment shorter than " + SHORTEST + " m", String.format(Locale.US, "the shortest %.2f m (%s)", shortest, which));
		check(tightestFit >= tightest / 2, name + ": no curve tighter than half the lap's tightest",
			String.format(Locale.US, "the tightest %.1f m (%s), the lap's %.1f m", tightestFit, tightWhich, tightest));
	}

	/** @return the test track's settings: CSR, experimental */
	private static LoadedTrack settings()
	{
		LoadedTrack settings = new LoadedTrack(GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		return settings;
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + ": " + detail);
		if (!ok)
			failed++;
	}
}
