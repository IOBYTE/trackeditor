/*
 *   TumftmImporter.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

import utils.circuit.Curve;
import utils.circuit.Segment;
import utils.circuit.Straight;

/**
 * Imports a race track from the TUM racetrack database
 * (https://github.com/TUMFTM/racetrack-database): a CSV of the center line's
 * points, closed, with the track's width to the right and left of each one:
 *
 * <pre>
 * # x_m,y_m,w_tr_right_m,w_tr_left_m
 * 0.960975,4.022273,7.565,7.361
 * </pre>
 *
 * A file of only x and y (the database's racelines) gives a track of one width.
 *
 * Heights come from the formats of TUMRT's online_3D_racing_line_planning
 * (https://github.com/TUMRT/online_3D_racing_line_planning): its 2D track with
 * banking (banking_rad, the center line at height 0), its 3D track bounds
 * (right_bound_x/y/z, left_bound_x/y/z) and the 3D track its track_processing
 * writes (x_m, y_m, z_m, theta_rad, mu_rad, phi_rad and the widths). Each segment
 * then ends with the heights the data has at its edges ("z end left", "z end
 * right"), so the road climbs, falls and banks as the data does.
 *
 * The editor's track is straights and arcs, so the center line is fitted with
 * them: it is resampled evenly and smoothed, its heading is split into pieces
 * where it (and each half width) changes linearly within a tolerance, and each
 * piece becomes a straight or an arc that turns as much as the data does. The
 * lengths are then nudged, each in proportion to its size, so that the track
 * closes exactly. Each segment ends with the "width end left" and "width end
 * right" the data has there, smoothed (variable track width). The edges follow
 * the fitted center line with them, a few tenths of a meter off the data's where
 * the center line is; Options.foldOffset instead puts that difference into the
 * half widths, so the edges are where the data has them at each segment's ends.
 */
public final class TumftmImporter
{
	/** How closely the track follows the data. */
	public static final class Options
	{
		/** spacing the center line is resampled at, m */
		public double	sampleSpacing		= 2.0;
		/** smoothing of the center line (Gaussian sigma), m; 0 for none */
		public double	smoothing			= 4.0;
		/**
		 * smoothing of the widths (Gaussian sigma), m; 0 for none: a real track's width
		 * changes slowly, and the data's wobbles would bend the road's edges and the
		 * lines painted along it
		 */
		public double	widthSmoothing		= 15.0;
		/**
		 * smoothing of the edges' heights (Gaussian sigma), m; 0 for the line
		 * smoothing's: elevation data sampled from the terrain has bumps a road
		 * doesn't (its kerbs, cars, plants, and the gaps between samples) and a
		 * road's grade changes slowly
		 */
		public double	heightSmoothing		= 20.0;
		/**
		 * whether the fitted center line's offset from the data's goes into the half
		 * widths, so the edges are where the data has them at each segment's ends. Off,
		 * the edges follow the fitted center line smoothly, as far off the data's as it
		 * is (a few tenths of a meter): the road's middle doesn't kink where segments meet
		 */
		public boolean	foldOffset			= false;
		/**
		 * the track's Terrain Generation "track step" and Main Track "profil steps
		 * length", m: short, so the road's triangles follow its changing width
		 * closely (the game's default, 10 m, bends the lines painted along a road
		 * that widens in a tight corner)
		 */
		public double	trackStep			= 2.0;
		/** the heading may differ from the data's by this much within a segment, rad */
		public double	headingTolerance	= 0.01;
		/** each half width may differ from the data's by this much within a segment, m */
		public double	widthTolerance		= 0.2;
		/**
		 * a piece that would be an arc of a larger radius is a straight, m (the track
		 * checker warns of larger ones: their shape depends on the loader's rounding)
		 */
		public double	straightRadius		= 4000;
		/** each edge's height may differ from the data's by this much within a segment, m */
		public double	heightTolerance		= 0.1;
		/** the half width used when the file has no widths, m */
		public double	defaultHalfWidth	= 6.0;
		/**
		 * how freely the curves' angles may move from the data's turns so that the
		 * center line stays on the data's (a position error of 1 m weighs as much as
		 * an angle this much off), rad; 0 to keep the data's turns
		 */
		public double	turnFreedom			= 0.02;
		/**
		 * where segments must end, m along the data's center line from its first
		 * point (where barriers end, say); null for none
		 */
		public double[]	breaks				= null;
	}

	/** breaks closer than this to another or to the start are left out, m */
	private static final double	MIN_BREAK	= 1.0;

	/** What was imported. */
	public static final class Result
	{
		public final List<Segment>	segments	= new ArrayList<Segment>();
		/** whether the file has widths: when not, the segments set none */
		public boolean				hasWidths;
		/** whether the file has heights (or banking): the segments then set their edges' heights */
		public boolean				hasHeights;
		/** the lowest and highest the edges are, m */
		public double				minHeight	= Double.MAX_VALUE, maxHeight = -Double.MAX_VALUE;
		/** the track's typical width (the median), for the Main Track */
		public double				typicalWidth;
		public double				length;
		public int					straights, curves;
		/** how far the fitted center line is from the data's, at the segments' ends, m */
		public double				maxOffset, meanOffset;
		/** how far from the start the center line is furthest from the data's, m */
		public double				maxOffsetAt;
		/** the narrowest and widest the track is, m */
		public double				minWidth, maxWidth;
		public final List<String>	warnings	= new ArrayList<String>();
		/**
		 * where the track starts in the file's coordinates, and its heading there (rad):
		 * the editor puts the start at 0, 0 heading along x
		 */
		public double				startX, startY, startHeading;
		/** the Terrain Generation track step and the profil steps length the track should have, m (Options.trackStep) */
		public double				trackStep;
		/** whether the edges are where the data has them at the segments' ends (Options.foldOffset) */
		public boolean				edgesAtData;
		/**
		 * where each segment starts along the data's center line from its first point,
		 * and the lap's length last, m (where the segments are on the data, for
		 * Options.breaks)
		 */
		public double[]				startsAlong;
		/**
		 * where the first segment starts on the earth, and its heading, when the file
		 * says where the track is (a "Start:" comment, see readStart); else null
		 */
		public utils.circuit.Georeference	georeference;

		public String summary()
		{
			StringBuilder s = new StringBuilder();
			s.append(String.format(Locale.US, "%d segments (%d straights, %d curves), %.0f m long", segments.size(), straights, curves, length));
			if (hasWidths)
				s.append(String.format(Locale.US, ", %.1f to %.1f m wide", minWidth, maxWidth));
			if (hasHeights)
				s.append(String.format(Locale.US, ", edges %.1f to %.1f m high", minHeight, maxHeight));
			s.append(String.format(Locale.US, ".%nThe fitted center line is within %.2f m of the data's (%.2f m on average, furthest %.0f m from the start)"
				+ " where segments meet;%n%s", maxOffset, meanOffset, maxOffsetAt, edgesAtData
					? "the widths keep the edges where the data has them."
					: "the edges follow it with the data's widths, smoothed."));
			if (georeference != null)
				s.append(String.format(Locale.US, "%nThe start is at %.7f, %.7f%s, heading %.1f deg from north (the Georeference).",
					georeference.getLatitude(), georeference.getLongitude(),
					Double.isNaN(georeference.getAltitude()) ? "" : String.format(Locale.US, ", %.1f m high", georeference.getAltitude()),
					georeference.getHeading()));
			for (String warning : warnings)
				s.append(System.lineSeparator()).append(warning);
			return s.toString();
		}
	}

	private TumftmImporter()
	{
	}

	public static Result importFile(File file, Options options) throws IOException
	{
		double[][] c = read(file);
		return importData(c, readStart(file), options);
	}

	/**
	 * @param c as read has it: x, y, the widths to the right and left and the left
	 *            and right edges' heights (the last four may be null)
	 * @param start where the track is on the earth, as readStart has it, or null
	 */
	public static Result importData(double[][] c, double[] start, Options options)
	{
		Result result = fit(c[0], c[1], c[2], c[3], c[4], c[5], options);
		if (start != null)
			result.georeference = georeference(result, start, c[0], c[1]);
		return result;
	}

	/** a "Start:" comment: latitude and longitude (N, S, E, W or signed), then optionally where */
	private static final java.util.regex.Pattern	START	= java.util.regex.Pattern.compile(
		"Start:\\s*(-?[0-9.]+)\\s*([NSns])?\\s*,\\s*(-?[0-9.]+)\\s*([EWew])?(.*)");
	private static final java.util.regex.Pattern	AT		= java.util.regex.Pattern.compile("at x (-?[0-9.]+),\\s*y (-?[0-9.]+)");
	private static final java.util.regex.Pattern	HEADING	= java.util.regex.Pattern.compile("heading (-?[0-9.]+) deg");
	private static final java.util.regex.Pattern	X_AXIS	= java.util.regex.Pattern.compile("x axis (-?[0-9.]+) deg");

	/**
	 * @return where the file says the track is, from a comment like the one
	 *         TUMFTM's tools/tum_add_elevation.py writes:
	 *         <pre># ... Start: 30.1335687 N, 97.6423095 W at x 0.9610, y 4.0223; heading 128.0 deg from north; x axis 90.620 deg from north.</pre>
	 *         latitude, longitude (degrees north and east), x, y (the place in the
	 *         file's coordinates), heading there and the bearing of the file's x
	 *         axis (degrees clockwise from true north); NaN for each not given. null
	 *         when the file has no such comment.
	 */
	public static double[] readStart(File file) throws IOException
	{
		BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8));
		try
		{
			String line;
			while ((line = reader.readLine()) != null)
			{
				line = line.trim();
				if (line.isEmpty())
					continue;
				if (startsNumber(line))
					break;
				if (!line.startsWith("#"))
					continue;
				java.util.regex.Matcher m = START.matcher(line);
				if (!m.find())
					continue;
				double[] start = new double[6];
				Arrays.fill(start, Double.NaN);
				start[0] = Double.parseDouble(m.group(1)) * ("Ss".contains(m.group(2) == null ? "-" : m.group(2)) ? -1 : 1);
				start[1] = Double.parseDouble(m.group(3)) * ("Ww".contains(m.group(4) == null ? "-" : m.group(4)) ? -1 : 1);
				String rest = m.group(5);
				java.util.regex.Matcher at = AT.matcher(rest);
				if (at.find())
				{
					start[2] = Double.parseDouble(at.group(1));
					start[3] = Double.parseDouble(at.group(2));
				}
				java.util.regex.Matcher heading = HEADING.matcher(rest);
				if (heading.find())
					start[4] = Double.parseDouble(heading.group(1));
				java.util.regex.Matcher axis = X_AXIS.matcher(rest);
				if (axis.find())
					start[5] = Double.parseDouble(axis.group(1));
				if (!(Math.abs(start[0]) <= 90) || !(Math.abs(start[1]) <= 180))
					return null;
				return start;
			}
		}
		finally
		{
			reader.close();
		}
		return null;
	}

	/**
	 * @return the Georeference of the fitted track: where its first segment starts
	 *         (the editor's 0, 0) and its heading. The file's place is moved to the
	 *         fitted start and turned to its heading with the file's x axis bearing:
	 *         given, or else from the heading given and the file's first two points.
	 *         The altitude is the start's center height, when the file has heights.
	 * @param start see readStart
	 */
	static utils.circuit.Georeference georeference(Result result, double[] start, double[] x, double[] y)
	{
		double xAxis = start[5];
		if (Double.isNaN(xAxis) && !Double.isNaN(start[4]) && x.length > 1)
			xAxis = start[4] + Math.toDegrees(Math.atan2(y[1] - y[0], x[1] - x[0]));
		double latitude = start[0], longitude = start[1];
		if (!Double.isNaN(xAxis))
		{
			// from the file's place to the fitted start, east and north
			double fromX = Double.isNaN(start[2]) ? x[0] : start[2], fromY = Double.isNaN(start[3]) ? y[0] : start[3];
			double dx = result.startX - fromX, dy = result.startY - fromY;
			double r = Math.hypot(dx, dy);
			double bearing = Math.toRadians(xAxis - Math.toDegrees(Math.atan2(dy, dx)));
			double east = r * Math.sin(bearing), north = r * Math.cos(bearing);
			// the WGS84 equator radius, as the elevation tool's local frame
			double perDegree = 6378137 * Math.PI / 180;
			latitude += north / perDegree;
			longitude += east / (perDegree * Math.cos(Math.toRadians(start[0])));
		}
		utils.circuit.Georeference georeference = new utils.circuit.Georeference();
		georeference.setLatitude(Math.round(latitude * 1e7) / 1e7);
		georeference.setLongitude(Math.round(longitude * 1e7) / 1e7);
		if (!Double.isNaN(xAxis))
		{
			double heading = (xAxis - Math.toDegrees(result.startHeading)) % 360;
			if (heading < 0)
				heading += 360;
			georeference.setHeading(Math.round(heading * 100) / 100.0);
		}
		if (result.hasHeights && !result.segments.isEmpty())
		{
			Segment first = result.segments.get(0);
			double left = first.getHeightStartLeft(), right = first.getHeightStartRight();
			// the road is flat across: the center is as far up from the right edge as it
			// is across from it
			double wl = first.getWidthStartLeft(), wr = first.getWidthStartRight();
			double across = Double.isNaN(wl) || Double.isNaN(wr) || wl + wr <= 0 ? 0.5 : wr / (wl + wr);
			if (!Double.isNaN(left) && !Double.isNaN(right))
				georeference.setAltitude(Math.round((right + (left - right) * across) * 1000) / 1000.0);
		}
		return georeference;
	}

	/**
	 * @return x, y, the width to the right and the width to the left (null when
	 *         the file has none), and the heights of the left and right edges (null
	 *         when it has none), read from one of:
	 *         <ul>
	 *         <li>the TUM racetrack database: x_m, y_m, w_tr_right_m, w_tr_left_m
	 *         (or only x and y)</li>
	 *         <li>TUMRT online_3D_racing_line_planning's 2D track with banking:
	 *         the same with banking_rad, the center line at height 0</li>
	 *         <li>its 3D track bounds: right_bound_x/y/z, left_bound_x/y/z</li>
	 *         <li>its 3D track (track_processing's output): x_m, y_m, z_m, theta_rad,
	 *         mu_rad, phi_rad, w_tr_right_m, w_tr_left_m</li>
	 *         </ul>
	 *         The widths are across, in plan.
	 */
	public static double[][] read(File file) throws IOException
	{
		List<double[]> rows = new ArrayList<double[]>();
		java.util.Map<String, Integer> columns = new java.util.HashMap<String, Integer>();
		int lineNumber = 0;
		BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8));
		try
		{
			String line;
			while ((line = reader.readLine()) != null)
			{
				lineNumber++;
				line = line.trim();
				if (line.isEmpty())
					continue;
				if (line.startsWith("#") || !startsNumber(line))
				{
					// a header: the columns by name
					String[] names = line.replaceFirst("^#\\s*", "").split("\\s*[,;\\t ]\\s*");
					java.util.Map<String, Integer> found = new java.util.HashMap<String, Integer>();
					for (int i = 0; i < names.length; i++)
						found.put(names[i].toLowerCase(Locale.ROOT), i);
					if ((found.containsKey("x_m") || found.containsKey("x")) && (found.containsKey("y_m") || found.containsKey("y"))
						|| found.containsKey("right_bound_x"))
						columns = found;
					continue;
				}
				String[] fields = line.split("\\s*[,;\\t ]\\s*");
				double[] row = new double[fields.length];
				try
				{
					for (int i = 0; i < fields.length; i++)
						row[i] = Double.parseDouble(fields[i]);
				}
				catch (NumberFormatException e)
				{
					throw new IOException("line " + lineNumber + ": not a number: " + line);
				}
				rows.add(row);
			}
		}
		finally
		{
			reader.close();
		}
		if (rows.size() < 10)
			throw new IOException("the file has " + rows.size() + " points: a track needs more");

		int n = rows.size();
		double[] x = new double[n], y = new double[n];
		double[] right = new double[n], left = new double[n];
		double[] zl = new double[n], zr = new double[n];
		boolean widths = true, heights = true;

		if (columns.containsKey("right_bound_x"))
		{
			// the edges in 3D: the center line between them
			int[] c = { col(columns, "right_bound_x"), col(columns, "right_bound_y"), col(columns, "right_bound_z"),
						col(columns, "left_bound_x"), col(columns, "left_bound_y"), col(columns, "left_bound_z") };
			for (int i = 0; i < n; i++)
			{
				double[] r = rows.get(i);
				need(r, c, i);
				edges(i, r[c[0]], r[c[1]], r[c[2]], r[c[3]], r[c[4]], r[c[5]], x, y, right, left, zr, zl);
			}
		}
		else
		{
			int ix = columns.containsKey("x_m") ? columns.get("x_m") : columns.containsKey("x") ? columns.get("x") : 0;
			int iy = columns.containsKey("y_m") ? columns.get("y_m") : columns.containsKey("y") ? columns.get("y") : 1;
			int ir = columns.containsKey("w_tr_right_m") ? columns.get("w_tr_right_m") : columns.isEmpty() ? 2 : -1;
			int il = columns.containsKey("w_tr_left_m") ? columns.get("w_tr_left_m") : columns.isEmpty() ? 3 : -1;
			int ibank = columns.containsKey("banking_rad") ? columns.get("banking_rad") : -1;
			int iz = columns.containsKey("z_m") ? columns.get("z_m") : -1;
			int itheta = columns.containsKey("theta_rad") ? columns.get("theta_rad") : -1;
			int imu = columns.containsKey("mu_rad") ? columns.get("mu_rad") : -1;
			int iphi = columns.containsKey("phi_rad") ? columns.get("phi_rad") : -1;
			widths = ir >= 0 && il >= 0 && rows.get(0).length > Math.max(ir, il);
			boolean track3d = widths && iz >= 0 && itheta >= 0 && imu >= 0 && iphi >= 0;
			heights = track3d || widths && ibank >= 0;
			for (int i = 0; i < n; i++)
			{
				double[] r = rows.get(i);
				need(r, new int[] { ix, iy }, i);
				x[i] = r[ix];
				y[i] = r[iy];
				if (!widths)
					continue;
				need(r, new int[] { ir, il }, i);
				// a 3D track has the right width negative
				double wr = Math.abs(r[ir]), wl = Math.abs(r[il]);
				if (track3d)
				{
					need(r, new int[] { iz, itheta, imu, iphi }, i);
					// the edges are across the road, along the track frame's y axis:
					// R = Rz(theta) Ry(mu) Rx(phi) applied to (0, 1, 0)
					double th = r[itheta], mu = r[imu], ph = r[iphi];
					double nx = Math.cos(th) * Math.sin(mu) * Math.sin(ph) - Math.sin(th) * Math.cos(ph);
					double ny = Math.sin(th) * Math.sin(mu) * Math.sin(ph) + Math.cos(th) * Math.cos(ph);
					double nz = Math.cos(mu) * Math.sin(ph);
					edges(i, r[ix] - wr * nx, r[iy] - wr * ny, r[iz] - wr * nz, r[ix] + wl * nx, r[iy] + wl * ny, r[iz] + wl * nz,
						x, y, right, left, zr, zl);
				}
				else
				{
					right[i] = wr;
					left[i] = wl;
					if (heights)
					{
						// banked about the center line at height 0, the widths in plan:
						// a positive banking raises the left edge
						need(r, new int[] { ibank }, i);
						double tan = Math.tan(r[ibank]);
						zl[i] = wl * tan;
						zr[i] = -wr * tan;
					}
				}
			}
		}
		return new double[][] { x, y, widths ? right : null, widths ? left : null, heights ? zl : null, heights ? zr : null };
	}

	/** The center line and its widths in plan between the right and left edges, with the edges' heights. */
	private static void edges(int i, double rx, double ry, double rz, double lx, double ly, double lz,
								double[] x, double[] y, double[] right, double[] left, double[] zr, double[] zl)
	{
		x[i] = (rx + lx) / 2;
		y[i] = (ry + ly) / 2;
		double half = Math.hypot(lx - rx, ly - ry) / 2;
		right[i] = half;
		left[i] = half;
		zr[i] = rz;
		zl[i] = lz;
	}

	private static int col(java.util.Map<String, Integer> columns, String name) throws IOException
	{
		Integer c = columns.get(name);
		if (c == null)
			throw new IOException("the file has no " + name + " column");
		return c;
	}

	private static void need(double[] row, int[] columns, int i) throws IOException
	{
		for (int c : columns)
			if (c < 0 || c >= row.length)
				throw new IOException("point " + (i + 1) + " has " + row.length + " numbers, " + (c + 1) + " needed");
	}

	private static boolean startsNumber(String line)
	{
		char c = line.charAt(0);
		return Character.isDigit(c) || c == '-' || c == '+' || c == '.';
	}

	/** Fits straights and arcs to a closed center line with its widths (null for none). */
	public static Result fit(double[] xIn, double[] yIn, double[] rightIn, double[] leftIn, Options options)
	{
		return fit(xIn, yIn, rightIn, leftIn, null, null, options);
	}

	/** Fits straights and arcs to a closed center line with its widths and the heights of its edges (null for none). */
	public static Result fit(double[] xIn, double[] yIn, double[] rightIn, double[] leftIn, double[] zlIn, double[] zrIn, Options options)
	{
		Result result = new Result();
		result.hasWidths = rightIn != null && leftIn != null;
		result.hasHeights = zlIn != null && zrIn != null;

		// without repeated points (and the last one, when it is the first again)
		List<double[]> pts = new ArrayList<double[]>();
		for (int i = 0; i < xIn.length; i++)
		{
			double r = result.hasWidths ? rightIn[i] : options.defaultHalfWidth;
			double l = result.hasWidths ? leftIn[i] : options.defaultHalfWidth;
			double[] p = { xIn[i], yIn[i], r, l, result.hasHeights ? zlIn[i] : 0, result.hasHeights ? zrIn[i] : 0 };
			if (!pts.isEmpty())
			{
				double[] q = pts.get(pts.size() - 1);
				if (Math.hypot(p[0] - q[0], p[1] - q[1]) < 1e-6)
					continue;
			}
			pts.add(p);
		}
		while (pts.size() > 2 && Math.hypot(pts.get(0)[0] - pts.get(pts.size() - 1)[0], pts.get(0)[1] - pts.get(pts.size() - 1)[1]) < 1e-6)
			pts.remove(pts.size() - 1);
		int m = pts.size();

		// the spacing, and whether the end is near the start (a closed track)
		double[] spacing = new double[m];
		double total = 0;
		for (int i = 0; i < m; i++)
		{
			double[] p = pts.get(i), q = pts.get((i + 1) % m);
			spacing[i] = Math.hypot(q[0] - p[0], q[1] - p[1]);
			total += spacing[i];
		}
		double[] sorted = spacing.clone();
		Arrays.sort(sorted);
		double median = sorted[m / 2];
		if (spacing[m - 1] > 5 * median + 1)
			result.warnings.add(String.format(Locale.US, "The last point is %.0f m from the first: the track was closed with a straight line.", spacing[m - 1]));

		// resampled evenly; with breaks, evenly between them, with a sample at each
		double[] knots = breaks(options.breaks, total);
		int n;
		double ds;
		double[] along;
		int[] fixed;
		if (knots.length == 0)
		{
			n = Math.max(16, (int) Math.round(total / options.sampleSpacing));
			ds = total / n;
			along = new double[n + 1];
			for (int k = 0; k <= n; k++)
				along[k] = k * ds;
			fixed = new int[0];
		}
		else
		{
			int[] count = new int[knots.length + 1];
			n = 0;
			for (int i = 0; i <= knots.length; i++)
			{
				double from = i == 0 ? 0 : knots[i - 1], to = i == knots.length ? total : knots[i];
				count[i] = Math.max(1, (int) Math.round((to - from) / options.sampleSpacing));
				n += count[i];
			}
			ds = total / n;
			along = new double[n + 1];
			fixed = new int[knots.length];
			int k = 0;
			for (int i = 0; i <= knots.length; i++)
			{
				double from = i == 0 ? 0 : knots[i - 1], to = i == knots.length ? total : knots[i];
				for (int j = 0; j < count[i]; j++)
					along[k++] = from + (to - from) * j / count[i];
				if (i < knots.length)
					fixed[i] = k;
			}
			along[n] = total;
		}
		double[] x = new double[n], y = new double[n], wr = new double[n], wl = new double[n], zl = new double[n], zr = new double[n];
		int seg = 0;
		double segStart = 0;
		for (int k = 0; k < n; k++)
		{
			double s = along[k];
			while (seg < m - 1 && segStart + spacing[seg] < s)
			{
				segStart += spacing[seg];
				seg++;
			}
			double t = spacing[seg] > 0 ? (s - segStart) / spacing[seg] : 0;
			t = Math.max(0, Math.min(1, t));
			double[] p = pts.get(seg), q = pts.get((seg + 1) % m);
			x[k] = p[0] + (q[0] - p[0]) * t;
			y[k] = p[1] + (q[1] - p[1]) * t;
			wr[k] = p[2] + (q[2] - p[2]) * t;
			wl[k] = p[3] + (q[3] - p[3]) * t;
			zl[k] = p[4] + (q[4] - p[4]) * t;
			zr[k] = p[5] + (q[5] - p[5]) * t;
		}

		if (options.smoothing > 0 || options.widthSmoothing > 0 || options.heightSmoothing > 0)
		{
			double sigma = options.smoothing / ds;
			if (sigma > 0)
			{
				x = smooth(x, sigma);
				y = smooth(y, sigma);
			}
			double heightSigma = (options.heightSmoothing > 0 ? options.heightSmoothing : options.smoothing) / ds;
			if (heightSigma > 0)
			{
				zl = smooth(zl, heightSigma);
				zr = smooth(zr, heightSigma);
			}
			if (options.widthSmoothing > 0)
			{
				wr = smooth(wr, options.widthSmoothing / ds);
				wl = smooth(wl, options.widthSmoothing / ds);
			}
		}
		result.edgesAtData = options.foldOffset;
		result.trackStep = options.trackStep;

		// the heading at each point, unwrapped, with the start's again at the end
		double[] heading = new double[n + 1];
		double[] raw = new double[n];
		for (int k = 0; k < n; k++)
		{
			int a = (k + n - 1) % n, b = (k + 1) % n;
			raw[k] = Math.atan2(y[b] - y[a], x[b] - x[a]);
		}
		heading[0] = raw[0];
		for (int k = 1; k <= n; k++)
			heading[k] = heading[k - 1] + wrap(raw[k % n] - raw[k - 1]);
		long turns = Math.round((heading[n] - heading[0]) / (2 * Math.PI));
		if (turns == 0)
			result.warnings.add("The track doesn't turn round once: it crosses itself.");
		heading[n] = heading[0] + 2 * Math.PI * turns;

		// the pieces: their ends, as sample indexes (n is the start again)
		List<Integer> ends = split(heading, new double[][] { wr, wl, zl, zr },
			new double[] { options.widthTolerance, options.widthTolerance, options.heightTolerance, options.heightTolerance }, n, fixed, options);
		result.startsAlong = new double[ends.size()];
		for (int i = 0; i < ends.size(); i++)
			result.startsAlong[i] = along[ends.get(i)];

		// each piece a straight or an arc turning as the data does
		int pieces = ends.size() - 1;
		double[] length = new double[pieces], arc = new double[pieces];
		boolean[] straight = new boolean[pieces];
		double h = heading[0];
		for (int i = 0; i < pieces; i++)
		{
			int a = ends.get(i), b = ends.get(i + 1);
			length[i] = fixed.length == 0 ? (b - a) * ds : along[b] - along[a];
			double turn = heading[b] - h;
			double radius = Math.abs(turn) > 1e-9 ? length[i] / Math.abs(turn) : Double.POSITIVE_INFINITY;
			// a straight when it hardly turns (its heading stays within the tolerance)
			straight[i] = Math.abs(turn) < options.headingTolerance / 2 || radius > options.straightRadius;
			if (!straight[i])
			{
				arc[i] = turn;
				h += turn;
			}
		}
		// the heading at the end must be the start's: what the straights left over goes into the last curve
		double left = heading[n] - h;
		if (Math.abs(left) > 1e-12)
		{
			int last = -1;
			for (int i = pieces - 1; i >= 0 && last < 0; i--)
				if (!straight[i])
					last = i;
			if (last < 0)
				result.warnings.add("The track has no curves.");
			else
				arc[last] += left;
		}

		// the curves' angles, and the heading it starts with, adjusted so that the
		// center line follows the data's
		double startHeading = heading[0];
		for (int pass = 0; pass < 8 && options.turnFreedom > 0; pass++)
		{
			startHeading = refineTurns(arc, length, straight, ends, x, y, heading, n, options.turnFreedom);
			// a curve the refinement made too large becomes a straight, and the others try
			// again (the last pass only fits)
			if (pass == 7)
				break;
			boolean changed = false;
			for (int i = 0; i < pieces; i++)
				// (with room for closing the track, which nudges the lengths, and so the radii, a little)
				if (!straight[i] && length[i] / Math.abs(arc[i]) > options.straightRadius * 0.95)
				{
					straight[i] = true;
					arc[i] = 0;
					changed = true;
				}
			if (!changed)
				break;
		}
		// the turns must add up to whole turns exactly, or the track doesn't close: what
		// the fit leaves over goes into the curve that turns most
		double turned = 0;
		int sharpest = -1;
		for (int i = 0; i < pieces; i++)
		{
			turned += arc[i];
			if (!straight[i] && (sharpest < 0 || Math.abs(arc[i]) > Math.abs(arc[sharpest])))
				sharpest = i;
		}
		if (sharpest >= 0)
			arc[sharpest] += (heading[n] - heading[0]) - turned;

		// the lengths nudged so that it closes: the end is linear in them
		double[] ux = new double[pieces], uy = new double[pieces];
		h = startHeading;
		for (int i = 0; i < pieces; i++)
		{
			if (straight[i] || Math.abs(arc[i]) < 1e-12)
			{
				ux[i] = Math.cos(h);
				uy[i] = Math.sin(h);
			}
			else
			{
				ux[i] = (Math.sin(h + arc[i]) - Math.sin(h)) / arc[i];
				uy[i] = (Math.cos(h) - Math.cos(h + arc[i])) / arc[i];
			}
			h += arc[i];
		}
		double ex = 0, ey = 0;
		for (int i = 0; i < pieces; i++)
		{
			ex += length[i] * ux[i];
			ey += length[i] * uy[i];
		}
		// min sum (d_i / L_i)^2 with sum d_i u_i = -e
		double a11 = 0, a12 = 0, a22 = 0;
		for (int i = 0; i < pieces; i++)
		{
			double w = length[i] * length[i];
			a11 += w * ux[i] * ux[i];
			a12 += w * ux[i] * uy[i];
			a22 += w * uy[i] * uy[i];
		}
		double det = a11 * a22 - a12 * a12;
		if (Math.abs(det) > 1e-12)
		{
			double lx = (-a22 * ex + a12 * ey) / det;
			double ly = (a12 * ex - a11 * ey) / det;
			double most = 0;
			for (int i = 0; i < pieces; i++)
			{
				double d = length[i] * length[i] * (ux[i] * lx + uy[i] * ly);
				most = Math.max(most, Math.abs(d) / length[i]);
				length[i] += d;
			}
			if (most > 0.1)
				result.warnings.add(String.format(Locale.US, "Closing the track changed a segment's length by %.0f%%.", most * 100));
		}

		// the segments, with the half widths where each ends (the fitted center line
		// can be off the data's: the difference goes into the widths)
		double px = x[0], py = y[0];
		h = startHeading;
		result.startX = px;
		result.startY = py;
		result.startHeading = startHeading;
		double sumOffset = 0;
		result.minWidth = Double.MAX_VALUE;
		result.maxWidth = 0;
		int straights = 0, curves = 0;
		double[] widths = new double[pieces + 1];
		Segment previous = null;
		for (int i = 0; i <= pieces; i++)
		{
			int k = ends.get(i) % n;
			double nx = -Math.sin(h), ny = Math.cos(h);
			double offset = options.foldOffset ? (x[k] - px) * nx + (y[k] - py) * ny : 0;
			double off = Math.hypot(x[k] - px, y[k] - py);
			if (off > result.maxOffset)
			{
				result.maxOffset = off;
				result.maxOffsetAt = along[ends.get(i)];
			}
			if (i < pieces)
				sumOffset += off;
			double halfLeft = Math.max(0.5, wl[k] + offset);
			double halfRight = Math.max(0.5, wr[k] - offset);
			widths[i] = halfLeft + halfRight;
			result.minWidth = Math.min(result.minWidth, wl[k] + wr[k]);
			result.maxWidth = Math.max(result.maxWidth, wl[k] + wr[k]);

			if (i > 0 && result.hasWidths)
			{
				Segment s = result.segments.get(i - 1);
				s.setWidthEndLeft(round(halfLeft, 100));
				s.setWidthEndRight(round(halfRight, 100));
			}
			// the slope of each edge here, in % of the length along the center line, as
			// the profile's spline tangents take it: the profile then follows the data's
			// slopes from one segment to the next instead of overshooting between them
			double across = fixed.length == 0 ? 2 * ds : along[k + 1] - along[k] + (k > 0 ? along[k] - along[k - 1] : along[n] - along[n - 1]);
			double slopeLeft = round((zl[(k + 1) % n] - zl[(k + n - 1) % n]) / across * 100, 1000);
			double slopeRight = round((zr[(k + 1) % n] - zr[(k + n - 1) % n]) / across * 100, 1000);
			if (i > 0 && result.hasHeights)
			{
				Segment s = result.segments.get(i - 1);
				s.setHeightEndLeft(round(zl[k], 1000));
				s.setHeightEndRight(round(zr[k], 1000));
				s.setProfilEndTangentLeft(slopeLeft);
				s.setProfilEndTangentRight(slopeRight);
			}
			if (result.hasHeights)
			{
				result.minHeight = Math.min(result.minHeight, Math.min(zl[k], zr[k]));
				result.maxHeight = Math.max(result.maxHeight, Math.max(zl[k], zr[k]));
			}
			if (i == pieces)
				break;

			Segment s;
			if (straight[i] || Math.abs(arc[i]) < 1e-12)
			{
				Straight str = new Straight(previous);
				str.setLength(length[i]);
				s = str;
				straights++;
				s.setName("straight " + straights);
				px += length[i] * Math.cos(h);
				py += length[i] * Math.sin(h);
			}
			else
			{
				double radius = length[i] / Math.abs(arc[i]);
				Curve curve = new Curve(arc[i] > 0 ? "lft" : "rgt", previous);
				curve.setRadiusStart(radius);
				curve.setRadiusEnd(radius);
				curve.setArcDeg(Math.toDegrees(Math.abs(arc[i])));
				s = curve;
				curves++;
				s.setName("curve " + curves);
				px += length[i] * ux[i];
				py += length[i] * uy[i];
				h += arc[i];
				double inner = arc[i] > 0 ? halfLeft : halfRight;
				if (radius < inner + 1)
					result.warnings.add(String.format(Locale.US, "%s's radius, %.1f m, is about its inner half width, %.1f m.", s.getName(), radius, inner));
			}
			if (i == 0 && result.hasWidths)
			{
				s.setWidthStartLeft(round(halfLeft, 100));
				s.setWidthStartRight(round(halfRight, 100));
			}
			if (result.hasHeights)
			{
				if (i == 0)
				{
					s.setHeightStartLeft(round(zl[k], 1000));
					s.setHeightStartRight(round(zr[k], 1000));
				}
				s.setProfilStartTangentLeft(slopeLeft);
				s.setProfilStartTangentRight(slopeRight);
			}
			result.segments.add(s);
			result.length += length[i];
			previous = s;
		}
		clampInsideWidths(result);
		result.straights = straights;
		result.curves = curves;
		result.meanOffset = pieces > 0 ? sumOffset / pieces : 0;
		Arrays.sort(widths);
		result.typicalWidth = round(widths[widths.length / 2], 10);
		if (!result.hasWidths)
		{
			result.minWidth = result.maxWidth = result.typicalWidth = 2 * options.defaultHalfWidth;
			result.warnings.add("The file has no widths: the track is " + result.typicalWidth + " m wide all round.");
		}
		return result;
	}

	/**
	 * In the tightest hairpins the data can have the inside edge past the fitted
	 * curve's center: the inside half width is then made a little less than the
	 * radius, at the curve's start and end (shared with the segments next to it).
	 */
	private static void clampInsideWidths(Result result)
	{
		if (!result.hasWidths)
			return;
		List<Segment> segments = result.segments;
		for (int i = 0; i < segments.size(); i++)
		{
			if (!(segments.get(i) instanceof Curve))
				continue;
			Curve curve = (Curve) segments.get(i);
			boolean right = curve.getType().equals("rgt");
			// room for a curb inside it
			double most = Math.max(0.5, curve.getRadiusStart() - 1.0);
			// the start is the previous segment's end (the first segment has its own)
			Segment before = i == 0 ? null : segments.get(i - 1);
			double start = i == 0 ? (right ? curve.getWidthStartRight() : curve.getWidthStartLeft())
				: (right ? before.getWidthEndRight() : before.getWidthEndLeft());
			if (start > most)
			{
				result.warnings.add(String.format(Locale.US, "%s: its inside half width, %.2f m at its start, was made %.2f m to stay inside its radius.",
					curve.getName(), start, most));
				if (i == 0)
				{
					if (right) curve.setWidthStartRight(most); else curve.setWidthStartLeft(most);
					// the last segment ends where the first starts
					Segment last = segments.get(segments.size() - 1);
					if (right) last.setWidthEndRight(most); else last.setWidthEndLeft(most);
				}
				else if (right)
					before.setWidthEndRight(most);
				else
					before.setWidthEndLeft(most);
			}
			double end = right ? curve.getWidthEndRight() : curve.getWidthEndLeft();
			if (end > most)
			{
				result.warnings.add(String.format(Locale.US, "%s: its inside half width, %.2f m at its end, was made %.2f m to stay inside its radius.",
					curve.getName(), end, most));
				if (right) curve.setWidthEndRight(most); else curve.setWidthEndLeft(most);
				if (i == segments.size() - 1)
				{
					if (right) segments.get(0).setWidthStartRight(most); else segments.get(0).setWidthStartLeft(most);
				}
			}
		}
	}

	/**
	 * Narrows the side (run-off) on the inside of the curves where, with its border and
	 * barrier, it would reach past the curve's center: the game would fold it over.
	 * Call it once the track's Main Track sides are set; the sides elsewhere keep the
	 * Main Track's widths.
	 *
	 * @return the curves whose inside side was narrowed
	 */
	public static int fitSidesToCurves(List<Segment> segments, utils.check.TrackContext trackContext)
	{
		int n = segments.size();
		double[][] want = new double[2][n];
		// where even no side leaves the barrier past the center: no barrier there
		boolean[][] noBarrier = new boolean[2][n];
		utils.circuit.GameSides.State[][] states = new utils.circuit.GameSides.State[2][n];
		int narrowed = 0;
		for (int side = 0; side < 2; side++)
		{
			boolean right = side == 0;
			for (int i = 0; i < n; i++)
			{
				Segment s = segments.get(i);
				utils.circuit.GameSides.State state = utils.circuit.GameSides.of(s, right, trackContext);
				states[side][i] = state;
				want[side][i] = state.sideEndWidth;
				if (!(s instanceof Curve) || right != s.getType().equals("rgt"))
					continue;
				double radius = Math.min(((Curve) s).getRadiusStart(), ((Curve) s).getValidRadiusEnd());
				double[] w = s.getValidMainWidths(trackContext);
				double inner = right ? Math.max(w[1], w[3]) : Math.max(w[0], w[2]);
				double border = Math.max(state.borderStartWidth, state.borderEndWidth);
				double room = radius - 0.1 - inner - border - state.barrierWidth;
				if (state.sideEndWidth > room)
				{
					want[side][i] = Math.max(0, Math.floor(room * 100) / 100);
					noBarrier[side][i] = room < 0 && state.barrierWidth > 0;
					narrowed++;
				}
			}
		}
		// set where the width changes; the segments after keep it (start and end both)
		for (int side = 0; side < 2; side++)
			for (int i = 0; i < n; i++)
			{
				double previous = i == 0 ? Double.NaN : want[side][i - 1];
				if (i > 0 && want[side][i] == previous)
					continue;
				if (i == 0 && !(want[side][0] != utils.circuit.GameSides.of(segments.get(0), side == 0, trackContext).sideEndWidth))
					continue;
				utils.circuit.SegmentSide s = side == 0 ? segments.get(i).getRight() : segments.get(i).getLeft();
				s.setSideStartWidth(want[side][i]);
				s.setSideEndWidth(want[side][i]);
			}
		// TORCS makes any barrier but a fence a wall: a fence has no width
		String none = trackContext.getGameType().otherBarrierStylesAreWalls() ? "fence" : "no barrier";
		for (int side = 0; side < 2; side++)
			for (int i = 0; i < n; i++)
			{
				boolean was = noBarrier[side][(i + n - 1) % n] && i > 0;
				if (noBarrier[side][i] == was)
					continue;
				utils.circuit.SegmentSide s = side == 0 ? segments.get(i).getRight() : segments.get(i).getLeft();
				if (noBarrier[side][i])
					s.setBarrierStyle(none);
				else
				{
					// back to the barrier it had
					utils.circuit.GameSides.State state = states[side][i];
					s.setBarrierStyle(state.barrierStyle);
					s.setBarrierWidth(state.barrierWidth);
					s.setBarrierHeight(state.barrierHeight);
				}
			}
		return narrowed;
	}

	/**
	 * Gauss-Newton on the curves' angles and the heading the track starts with: least
	 * squares on how far each segment's end is from the data's point there, on the
	 * heading at the end (which must be the start's), and on how far each angle moves
	 * from the data's turn (weighted by 1 / freedom, so the curvature doesn't zig-zag).
	 *
	 * @return the heading the track starts with
	 */
	private static double refineTurns(double[] arc, double[] length, boolean[] straight, List<Integer> ends,
									double[] x, double[] y, double[] heading, int n, double freedom)
	{
		int pieces = arc.length;
		int[] param = new int[pieces];
		int count = 0;
		for (int i = 0; i < pieces; i++)
			param[i] = straight[i] ? -1 : count++;
		// the last parameter is the start's heading
		int h0 = count++;
		double startHeading = heading[0];
		double[] turn0 = arc.clone();
		double reg = 1 / freedom, headingWeight = 1000;
		double[] ex = new double[pieces + 1], ey = new double[pieces + 1], eh = new double[pieces + 1];
		for (int iteration = 0; iteration < 8; iteration++)
		{
			ends(arc, length, x[0], y[0], startHeading, ex, ey, eh);
			double[][] normal = new double[count][count];
			double[] rhs = new double[count];
			// each piece's chord's change with its angle, and its column for each later end
			double[] cx = new double[pieces], cy = new double[pieces];
			for (int i = 0; i < pieces; i++)
			{
				if (param[i] < 0)
					continue;
				double d = 1e-7;
				double[] a = chord(length[i], eh[i], arc[i] + d), b = chord(length[i], eh[i], arc[i] - d);
				cx[i] = (a[0] - b[0]) / (2 * d);
				cy[i] = (a[1] - b[1]) / (2 * d);
			}
			double[] jx = new double[count], jy = new double[count];
			for (int j = 1; j <= pieces; j++)
			{
				int k = ends.get(j) % n;
				// the end must meet the start: weighed far more
				double w = j == pieces ? 100 : 1;
				double rx = (ex[j] - x[k]) * w, ry = (ey[j] - y[k]) * w;
				// the turns of pieces after this end don't move it
				Arrays.fill(jx, 0);
				Arrays.fill(jy, 0);
				int used = 0;
				for (int i = 0; i < j; i++)
				{
					int p = param[i];
					if (p < 0)
						continue;
					// turning piece i turns everything after it round its end
					jx[p] = (cx[i] - (ey[j] - ey[i + 1])) * w;
					jy[p] = (cy[i] + (ex[j] - ex[i + 1])) * w;
					used = p + 1;
				}
				// turning the start turns everything round it
				jx[h0] = -(ey[j] - ey[0]) * w;
				jy[h0] = (ex[j] - ex[0]) * w;
				used = count;
				for (int p = 0; p < used; p++)
				{
					rhs[p] -= jx[p] * rx + jy[p] * ry;
					for (int q = 0; q <= p; q++)
						normal[p][q] += jx[p] * jx[q] + jy[p] * jy[q];
				}
			}
			// the heading at the end (the turns add up to whole turns), and each angle near the data's turn
			double rh = (eh[pieces] - startHeading - (heading[n] - heading[0])) * headingWeight;
			for (int i = 0; i < pieces; i++)
			{
				int p = param[i];
				if (p < 0)
					continue;
				rhs[p] -= headingWeight * rh;
				for (int i2 = 0; i2 <= i; i2++)
					if (param[i2] >= 0)
						normal[p][param[i2]] += headingWeight * headingWeight;
				normal[p][p] += reg * reg;
				rhs[p] -= reg * reg * (arc[i] - turn0[i]);
			}
			for (int p = 0; p < count; p++)
				for (int q = p + 1; q < count; q++)
					normal[p][q] = normal[q][p];
			// the start's heading has no turn to stay near: a little keeps the system solvable
			normal[h0][h0] += 1e-6;
			double[] step = solve(normal, rhs);
			if (step == null)
				return startHeading;
			startHeading += step[h0];
			double most = 0;
			for (int i = 0; i < pieces; i++)
				if (param[i] >= 0)
				{
					arc[i] += step[param[i]];
					most = Math.max(most, Math.abs(step[param[i]]));
				}
			most = Math.max(most, Math.abs(step[h0]));
			if (most < 1e-9)
				break;
		}
		return startHeading;
	}

	/** The ends of the pieces, and the heading at each, from the start. */
	private static void ends(double[] arc, double[] length, double x0, double y0, double h0, double[] ex, double[] ey, double[] eh)
	{
		ex[0] = x0;
		ey[0] = y0;
		eh[0] = h0;
		for (int i = 0; i < arc.length; i++)
		{
			double[] c = chord(length[i], eh[i], arc[i]);
			ex[i + 1] = ex[i] + c[0];
			ey[i + 1] = ey[i] + c[1];
			eh[i + 1] = eh[i] + arc[i];
		}
	}

	/** From a piece's start to its end: a length turning by arc from heading h. */
	private static double[] chord(double length, double h, double arc)
	{
		if (Math.abs(arc) < 1e-9)
			return new double[] { length * Math.cos(h + arc / 2), length * Math.sin(h + arc / 2) };
		return new double[] { length * (Math.sin(h + arc) - Math.sin(h)) / arc, length * (Math.cos(h) - Math.cos(h + arc)) / arc };
	}

	/** Solves a symmetric positive definite system (Cholesky); null when it can't. */
	private static double[] solve(double[][] a, double[] b)
	{
		int n = b.length;
		double[][] l = new double[n][n];
		for (int i = 0; i < n; i++)
		{
			for (int j = 0; j <= i; j++)
			{
				double sum = a[i][j];
				for (int k = 0; k < j; k++)
					sum -= l[i][k] * l[j][k];
				if (i == j)
				{
					if (!(sum > 0))
						return null;
					l[i][i] = Math.sqrt(sum);
				}
				else
					l[i][j] = sum / l[j][j];
			}
		}
		double[] z = new double[n];
		for (int i = 0; i < n; i++)
		{
			double sum = b[i];
			for (int k = 0; k < i; k++)
				sum -= l[i][k] * z[k];
			z[i] = sum / l[i][i];
		}
		double[] out = new double[n];
		for (int i = n - 1; i >= 0; i--)
		{
			double sum = z[i];
			for (int k = i + 1; k < n; k++)
				sum -= l[k][i] * out[k];
			out[i] = sum / l[i][i];
		}
		return out;
	}

	/**
	 * Splits the samples into pieces in which the heading, each half width and each
	 * edge's height change linearly to within the tolerances (Douglas-Peucker on all
	 * of them at once).
	 */
	private static List<Integer> split(double[] heading, double[][] values, double[] tolerances, int n, int[] fixed, Options options)
	{
		boolean[] end = new boolean[n + 1];
		end[0] = end[n] = true;
		// a closed track: start with the start and the point halfway, and the ends asked for
		end[n / 2] = true;
		for (int k : fixed)
			end[k] = true;
		Deque<int[]> todo = new ArrayDeque<int[]>();
		for (int a = 0, b = 1; b <= n; b++)
			if (end[b])
			{
				todo.push(new int[] { a, b });
				a = b;
			}
		while (!todo.isEmpty())
		{
			int[] piece = todo.pop();
			int a = piece[0], b = piece[1];
			if (b - a < 2)
				continue;
			double worst = 1;
			int at = -1;
			for (int k = a + 1; k < b; k++)
			{
				double t = (double) (k - a) / (b - a);
				double e = Math.abs(heading[k] - (heading[a] + (heading[b] - heading[a]) * t)) / options.headingTolerance;
				for (int v = 0; v < values.length; v++)
				{
					double[] w = values[v];
					e = Math.max(e, Math.abs(w[k % n] - (w[a % n] + (w[b % n] - w[a % n]) * t)) / tolerances[v]);
				}
				if (e > worst)
				{
					worst = e;
					at = k;
				}
			}
			if (at >= 0)
			{
				end[at] = true;
				todo.push(new int[] { a, at });
				todo.push(new int[] { at, b });
			}
		}
		List<Integer> ends = new ArrayList<Integer>();
		for (int k = 0; k <= n; k++)
			if (end[k])
				ends.add(k);
		return ends;
	}

	/**
	 * @return the breaks asked for that can be, sorted: on the lap, none within
	 *         MIN_BREAK of another or of the start
	 */
	private static double[] breaks(double[] asked, double total)
	{
		if (asked == null)
			return new double[0];
		double[] sorted = asked.clone();
		Arrays.sort(sorted);
		List<Double> kept = new ArrayList<Double>();
		double last = 0;
		for (double b : sorted)
			if (b - last >= MIN_BREAK && total - b >= MIN_BREAK)
			{
				kept.add(b);
				last = b;
			}
		double[] out = new double[kept.size()];
		for (int i = 0; i < out.length; i++)
			out[i] = kept.get(i);
		return out;
	}

	/** A Gaussian smoothing of a closed sequence. */
	private static double[] smooth(double[] v, double sigma)
	{
		int n = v.length;
		int r = (int) Math.ceil(3 * sigma);
		if (r < 1)
			return v.clone();
		double[] kernel = new double[2 * r + 1];
		double sum = 0;
		for (int i = -r; i <= r; i++)
		{
			kernel[i + r] = Math.exp(-0.5 * i * i / (sigma * sigma));
			sum += kernel[i + r];
		}
		double[] out = new double[n];
		for (int k = 0; k < n; k++)
		{
			double acc = 0;
			for (int i = -r; i <= r; i++)
				acc += kernel[i + r] * v[((k + i) % n + n) % n];
			out[k] = acc / sum;
		}
		return out;
	}

	private static double wrap(double a)
	{
		while (a > Math.PI)
			a -= 2 * Math.PI;
		while (a <= -Math.PI)
			a += 2 * Math.PI;
		return a;
	}

	private static double round(double value, double scale)
	{
		return Math.round(value * scale) / scale;
	}
}
