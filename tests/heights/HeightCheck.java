package utils;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import utils.check.LoadedTrack;
import utils.check.TrackLoader;
import utils.circuit.GameTrack;
import utils.circuit.MainTrack;
import utils.circuit.Segment;
import utils.geo.SmoothingSpline;

/**
 * Checks the heights' smoothing spline and the fit's heights:
 * <ul>
 * <li>a noisy hill: the spline (SmoothingSpline.smoothRound) keeps within its
 * tolerance of every height, and takes most of the noise out;</li>
 * <li>Algarve (algarve_edge_heights.csv, its edges' heights from 0.5 m lidar, every
 * 2 m round the lap): fitted with the heights a spline within 5 cm of the lidar
 * (TrackFitter.Options.heightSpline), the built track's edges (GameTrack, as the
 * game has them) keep within 10 cm of the lidar everywhere (the spline's 5 cm, the
 * segments' 5 cm of the spline),
 * and its steepest grades within a percent of the lidar's; the old 20 m smoothing
 * loses more than 1.5% of the steepest drop, and is 30 cm off somewhere.</li>
 * </ul>
 * Arguments: a track file (any of the game's: its settings for building the track),
 * then algarve_edge_heights.csv.
 */
public class HeightCheck
{
	private static int	failed;

	public static void main(String[] args) throws Exception
	{
		// a hill round a 2 km lap, every 2 m, with 1 cm of noise
		Random random = new Random(3);
		int n = 1000;
		double total = 2000;
		double[] t = new double[n], v = new double[n], truth = new double[n];
		for (int i = 0; i < n; i++)
		{
			t[i] = total * i / n;
			truth[i] = 100 + 10 * Math.sin(2 * Math.PI * t[i] / total) + 2 * Math.sin(6 * Math.PI * t[i] / total);
			v[i] = truth[i] + random.nextGaussian() * 0.01;
		}
		double[] s = SmoothingSpline.smoothRound(t, v, total, 0.03);
		double off = 0, noisy = 0, left = 0;
		for (int i = 0; i < n; i++)
		{
			off = Math.max(off, Math.abs(s[i] - v[i]));
			noisy += (v[i] - truth[i]) * (v[i] - truth[i]);
			left += (s[i] - truth[i]) * (s[i] - truth[i]);
		}
		check(off <= 0.03 + 1e-9 && left < noisy / 2, "a noisy hill: the spline within 3 cm of every height, most of the noise out",
			String.format(Locale.US, "at most %.3f m off; noise %.1f mm rms, after %.1f mm", off, Math.sqrt(noisy / n) * 1000, Math.sqrt(left / n) * 1000));

		// Algarve
		List<double[]> rows = new ArrayList<double[]>();
		try (BufferedReader in = new BufferedReader(new FileReader(new File(args[1]))))
		{
			String line;
			while ((line = in.readLine()) != null)
			{
				if (line.startsWith("#") || line.startsWith("right"))
					continue;
				String[] f = line.split(",");
				double[] r = new double[6];
				for (int i = 0; i < 6; i++)
					r[i] = Double.parseDouble(f[i]);
				rows.add(r);
			}
		}
		int m = rows.size();
		double[][] data = new double[6][m];
		double[] along = new double[m], left0 = new double[m], right0 = new double[m];
		for (int i = 0; i < m; i++)
		{
			double[] r = rows.get(i);
			data[0][i] = (r[0] + r[3]) / 2;
			data[1][i] = (r[1] + r[4]) / 2;
			data[2][i] = data[3][i] = Math.hypot(r[0] - r[3], r[1] - r[4]) / 2;
			data[4][i] = left0[i] = r[5];
			data[5][i] = right0[i] = r[2];
			if (i > 0)
				along[i] = along[i - 1] + Math.hypot(data[0][i] - data[0][i - 1], data[1][i] - data[1][i - 1]);
		}
		double[] lidar = grades(along, left0, right0);
		LoadedTrack track = load(new File(args[0]));
		double[] spline = fit(track, data, along, left0, right0, 0.05, 0, "the heights a spline within 5 cm of the lidar");
		check(spline[0] <= 0.05 + 0.05 + 1e-3 && Math.abs(spline[2] - lidar[0]) < 1 && Math.abs(spline[3] - lidar[1]) < 1,
			"Algarve, the heights a spline within 5 cm: the track's edges within 10 cm of the lidar (the spline's 5, the segments' 5), its steepest grades within a percent",
			String.format(Locale.US, "edges %.3f m off at most (%.3f m rms); grades %.1f%% to %.1f%% (the lidar's %.1f%% to %.1f%%)", spline[0], spline[1],
				spline[2], spline[3], lidar[0], lidar[1]));
		double[] old = fit(track, data, along, left0, right0, 0, 20, "the old 20 m smoothing");
		check(old[2] - lidar[0] > 1.5 && old[0] > 0.3, "Algarve, the old 20 m smoothing: the steepest drop loses more than 1.5% and the edges are 30 cm off somewhere (what the spline keeps)",
			String.format(Locale.US, "%.1f%% (the lidar's %.1f%%), edges %.3f m off at most", old[2], lidar[0], old[0]));

		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** @return how far the built track's edges are from the lidar at its steps' starts (max, rms), and its steps' steepest grades down and up, % */
	private static double[] fit(LoadedTrack track, double[][] data, double[] along, double[] left, double[] right, double spline, double sigma, String what)
		throws Exception
	{
		TrackFitter.Options o = new TrackFitter.Options();
		o.smoothing = 0;
		o.widthSmoothing = 0;
		o.heightSmoothing = sigma;
		o.heightSpline = spline;
		if (spline > 0)
			o.heightTolerance = Math.min(o.heightTolerance, Math.max(0.05, spline));
		TrackFitter.Result r = TrackFitter.importData(data, null, o);
		SegmentVector sv = new SegmentVector();
		for (Segment s : r.segments)
			sv.add(s);
		sv.get(0).setSurface(MainTrack.DEFAULT_SURFACE);
		track.getTrackData().setSegments(sv);
		track.getTrackData().getMainTrack().setProfilStepsLength(MainTrack.DEFAULT_PROFIL_STEPS_LENGTH);
		track.getTrackData().getMainTrack().setWidth(r.typicalWidth);
		refresh(track);
		int n = along.length;
		double worst = 0, sum = 0, down = 0, up = 0, lastZ = Double.NaN, lastAt = 0;
		int count = 0;
		for (GameTrack.Seg seg : GameTrack.build(track).segs)
		{
			double at = seg.lgfromstart;
			int i = 0;
			while (i < n - 2 && along[i + 1] < at)
				i++;
			double f = Math.max(0, Math.min(1, (at - along[i]) / (along[i + 1] - along[i])));
			// (the step's first corners: 0 its left edge, 1 its right)
			double zr = right[i] + (right[i + 1] - right[i]) * f, zl = left[i] + (left[i + 1] - left[i]) * f;
			for (double e : new double[] { seg.vertex[0][2] - zl, seg.vertex[1][2] - zr })
			{
				worst = Math.max(worst, Math.abs(e));
				sum += e * e;
				count++;
			}
			double z = (seg.vertex[0][2] + seg.vertex[1][2]) / 2;
			if (!Double.isNaN(lastZ) && at > lastAt + 0.5)
			{
				down = Math.min(down, (z - lastZ) / (at - lastAt));
				up = Math.max(up, (z - lastZ) / (at - lastAt));
			}
			lastZ = z;
			lastAt = at;
		}
		System.out.println("   " + what + ": " + r.summary().split("\\R")[0]);
		return new double[] { worst, Math.sqrt(sum / count), 100 * down, 100 * up };
	}

	/** @return the lidar's steepest grades down and up along the middle of the edges, %, over 10 m */
	private static double[] grades(double[] along, double[] left, double[] right)
	{
		double down = 0, up = 0;
		for (int i = 5; i + 5 < along.length; i++)
		{
			double g = ((left[i + 5] + right[i + 5]) - (left[i - 5] + right[i - 5])) / 2 / (along[i + 5] - along[i - 5]);
			down = Math.min(down, g);
			up = Math.max(up, g);
		}
		return new double[] { 100 * down, 100 * up };
	}

	private static LoadedTrack load(File file) throws Exception
	{
		LoadedTrack settings = new LoadedTrack(GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		LoadedTrack track = TrackLoader.load(file, settings, (title, message, error) -> {});
		refresh(track);
		return track;
	}

	private static void refresh(LoadedTrack t) throws Exception
	{
		t.getTrackData().calculateSegmentValues(t);
		Properties.getInstance().setCurrentA(0);
		Properties.getInstance().setCurrentX(0);
		Properties.getInstance().setCurrentY(0);
		SegmentVector sv = t.getTrackData().getSegments();
		for (int i = 0; i < sv.size(); i++)
		{
			sv.get(i).setCount(i + 1);
			sv.get(i).calcShape(t);
		}
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
