/*
 *   TrackFitter.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

import utils.circuit.Curve;
import utils.circuit.Segment;
import utils.circuit.Straight;

/**
 * Makes a race track of a closed center line's points (the OpenStreetMap import's,
 * RacewayLoop), with the track's width to the right and left of each one, and the
 * heights of its edges when it has them. Each segment then ends with the heights
 * the data has at its edges ("z end left", "z end right"), so the road climbs,
 * falls and banks as the data does.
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
public final class TrackFitter
{
	/**
	 * How a corner whose sides are zipped is fitted (Options.zipped). The zipper
	 * (Zipper) can't zip a spiral, and splits one there into a segment for each of its
	 * steps; and its lines across a curve all meet at the curve's center, so where the
	 * sides reach in past a hairpin's centers the fewer of them the better.
	 */
	public enum Zipped
	{
		/** as any other corner: arcs, or spirals (Options.spirals) */
		AS_FITTED("As fitted"),
		/** arcs, no spirals */
		ARCS("Arcs, no spirals"),
		/** an arc in, an arc and an arc out: one center in the middle */
		THREE_ARCS("Three arcs, one center"),
		/** two arcs in, an arc and two arcs out, the radii closing in on the middle's */
		FIVE_ARCS("Five arcs, one center"),
		/** a spiral in, an arc and a spiral out, the spirals an arc for each of their steps */
		SPIRAL_STEPS("Spiral steps, one center");

		private final String label;

		Zipped(String label)
		{
			this.label = label;
		}

		@Override
		public String toString()
		{
			return label;
		}

		/** whether the corners are fitted again (else only kept from spirals) */
		public boolean refits()
		{
			return this == THREE_ARCS || this == FIVE_ARCS || this == SPIRAL_STEPS;
		}
	}

	/**
	 * The data's center line as a curve (an OpenStreetMap import's smoothing spline,
	 * utils.geo.SmoothingSpline): exact anywhere along it, from the data's first point
	 * the way the data goes. With one (Options.centre) the fitter takes the center
	 * line's points and headings from it, at their exact distances along it, rather
	 * than from the data's points.
	 */
	public interface CentreLine
	{
		/** @return how long the lap is along the curve, m */
		double length();

		/** @return x and y of the curve along it (from the data's first point), in the data's frame */
		double[] at(double along);

		/** @return the way the curve goes along it: x and y of a unit vector */
		double[] tangent(double along);

		/** @return how far along the curve each of the data's points is (the first 0), m */
		double[] dataAlong();
	}

	/** The road's edges, for measuring the half widths from the fitted center line (Options.edges). */
	public interface Edges
	{
		/**
		 * @return how far from (x, y) the way (dx, dy) goes (a unit vector) the nearest
		 *         edge is, m; NaN when there's none within most
		 */
		double edge(double x, double y, double dx, double dy, double most);

		/**
		 * How tightly the edge nearest a point turns there (roundTightCurves).
		 *
		 * @param x the point's x
		 * @param y its y
		 * @param most how far from it the edge may be, m
		 * @return the edge's radius there, m (infinite where it's straight); NaN when
		 *         none is within most of it, or it isn't known
		 */
		default double radius(double x, double y, double most)
		{
			return Double.NaN;
		}

		/**
		 * The outline's corners, for segment ends where the edges stray from them
		 * (measureWidths).
		 *
		 * @return where the edges turn sharply (SmoothingSpline's corners: where a road
		 *         joins, where the road starts to widen and where it stops; and where an
		 *         edge ends), x and y; none when they aren't known
		 */
		default List<double[]> corners()
		{
			return Collections.emptyList();
		}
	}

	/** @return the edges as these curves (SmoothingSpline's outline splines, in the data's frame), measured exactly on their cubics */
	public static Edges edges(List<utils.geo.SmoothingSpline.Curve> curves)
	{
		if (curves == null || curves.isEmpty())
			return null;
		final utils.geo.SmoothingSpline.Index index = new utils.geo.SmoothingSpline.Index(curves);
		// each piece of a curve starts at a corner (a closed one with none has one piece,
		// and no corner); an open one's ends are corners too (where it was cut from a
		// line across the track, RacewayLoop.edgeSplines, the outline turns there)
		final List<double[]> corners = new ArrayList<double[]>();
		for (utils.geo.SmoothingSpline.Curve c : curves)
		{
			if (!c.closed || !c.corners.isEmpty())
				for (utils.geo.SmoothingSpline.Piece piece : c.pieces)
					corners.add(new double[] { piece.x[0], piece.y[0] });
			if (!c.closed)
			{
				utils.geo.SmoothingSpline.Piece last = c.pieces.get(c.pieces.size() - 1);
				corners.add(new double[] { last.x[last.x.length - 1], last.y[last.y.length - 1] });
			}
		}
		return new Edges()
		{
			@Override
			public List<double[]> corners()
			{
				return corners;
			}

			@Override
			public double edge(double x, double y, double dx, double dy, double most)
			{
				return index.ray(x, y, dx, dy, 1e-9, most);
			}

			@Override
			public double radius(double x, double y, double most)
			{
				double nearest = most, curvature = Double.NaN;
				for (utils.geo.SmoothingSpline.Curve c : curves)
				{
					double along = c.nearest(x, y);
					double[] at = c.at(along);
					double d = Math.hypot(at[0] - x, at[1] - y);
					if (d <= nearest)
					{
						nearest = d;
						curvature = c.curvature(along);
					}
				}
				return Double.isNaN(curvature) ? Double.NaN : 1 / Math.abs(curvature);
			}
		};
	}

	/** How closely the track follows the data. */
	public static final class Options
	{
		/**
		 * the data's center line as a curve, or null for the data's points (straight
		 * between them): see CentreLine. Its points, distances and headings are the
		 * curve's; the widths and heights are the data's, along it.
		 */
		public CentreLine	centre			= null;
		/**
		 * the road's edges as curves (an import's outline splines), or null: the half
		 * widths are then measured from the fitted center line, square to it, out to
		 * them, so the fit's offset from the data's center line doesn't move the edges
		 * (see measureWidths)
		 */
		public Edges		edges			= null;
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
		 * how far the edges' heights may be from the data's, m, smoothed as the smoothest
		 * spline along the center line within that (the elevation
		 * data's noise, the source's: a few centimeters for lidar), in place of
		 * heightSmoothing's Gaussian; 0 for heightSmoothing
		 */
		public double	heightSpline		= 0;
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
		/** how many of breaks were asked for, the rest added for the widths (fitWidths); -1 for all */
		int				askedBreaks			= -1;
		/**
		 * the sharp corners made two curves in the width rounds' first fit (fitWidths,
		 * roundTightCurves): from, to (m along the data, where segments end in the
		 * later rounds), the margin their curves kept inside and the outline's tightest
		 * inside edge's radius along them (0 for one that grew into a curve tighter
		 * than the road is wide too); made two curves again just there in the later
		 * rounds, and no other sharp one found then; null to find them
		 */
		List<double[]>	sharp				= null;
		/**
		 * where segments should end when they end nearby, m along the data's center
		 * line from its first point (where kerbs end, say): an end the fit needs within
		 * snapDistance of one is moved onto it, and none is added for it; null for none
		 */
		public double[]	preferredEnds		= null;
		/** how far an end the fit needs may move onto a preferred end, m */
		public double	snapDistance		= 10.0;
		/**
		 * whether a corner's arcs may become a spiral in, an arc and a spiral out
		 * (curves with an end radius), when that keeps the road's edges within
		 * spiralTolerance of the data's: fewer segments whose radius changes smoothly,
		 * instead of many short arcs whose radii jump about
		 */
		public boolean	spirals				= false;
		/** how far the road's edges may be from the data's where a corner becomes spirals, m */
		public double	spiralTolerance		= 0.5;
		/**
		 * where the barriers' import zips a corner's sides (Zipper: the hairpins', and
		 * where the sides would overlap), m along the data's center line from its first
		 * point: pairs, from and to (from past to: across the first point); null for
		 * none. How the corners there are fitted: zippedCorners
		 */
		public double[]	zipped				= null;
		/** how the corners where the sides are zipped are fitted: as any other corner by default */
		public Zipped	zippedCorners		= Zipped.AS_FITTED;
		/** how far the road's edges may be from the data's where a zipped corner is fitted again, m */
		public double	zippedTolerance		= 1.0;
		/**
		 * how far inside each edge the heights were sampled, m (EdgeHeights' inset):
		 * Result.fitHeightsToWidth reads the heights off at the track's edges from there
		 */
		public double	heightInset			= 0;
	}

	/**
	 * the profil steps length an imported track has (EditorFrame's new track): the
	 * game builds a spiral in steps this long, so its shape depends on it, m
	 */
	static final double			STEP_LENGTH	= utils.circuit.MainTrack.DEFAULT_PROFIL_STEPS_LENGTH;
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
		/**
		 * of the curves, how many are spirals (Options.spirals), and how many corners
		 * became them (a spiral of one step is written as an arc: TrackFitter.curve)
		 */
		public int					spirals, spiralCorners;
		/** how far the fitted center line is from the data's, at the segments' ends, m */
		public double				maxOffset, meanOffset;
		/** how far from the start the center line is furthest from the data's, m */
		public double				maxOffsetAt;
		/** how far the fitted center line is from the data's at each segment's start (and, last, the lap's end), m */
		public double[]				endOffsets;
		/** the stretches fitted again with a tighter heading tolerance, the center line having drifted off the data's there (DRIFT_LIMIT) */
		public int					driftStretches;
		/** the curves tighter than the road is wide made two wider curves with the pieces round them (roundTightCurves) */
		public int					tightCurves;
		/** of them, the ones with a sharp corner in them: as Options.sharp has them */
		final List<double[]>		sharpRuns	= new ArrayList<double[]>();
		/** where the curves made wider are: from, to, m along the data */
		final List<double[]>		roundedAlong	= new ArrayList<double[]>();
		/** which segment ends are inside them: their center line is off the data's as made, not drifting (fit, drifting) */
		boolean[]					rounded;
		/** how far the center line is from the data's at the segment ends outside them at most, m */
		double						driftOffset;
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
		/**
		 * at each segment end (one more than the segments): how far left and right of
		 * the data's center line the heights were sampled, m, and how far left of the
		 * fitted center line the data's is, m; null when there are no widths or heights
		 */
		double[]					sampledLeft, sampledRight, centerOffset;
		/** how fast sampledLeft and sampledRight change along the track, m/m */
		double[]					sampledLeftSlope, sampledRightSlope;

		/**
		 * Gives the track one width all round, keeping its banking: the heights were
		 * sampled at the data's edges, which aren't the track's when it gets one width
		 * (a road 12 m wide in the data, banked 0.6 m, is banked 0.8 m at 16 m wide).
		 * Each end's heights and slopes are read off the straight line across the
		 * road through the two sampled, at the edges of a track this wide.
		 *
		 * @param width the track's width, m
		 */
		public void fitHeightsToWidth(double width)
		{
			if (!hasHeights || sampledLeft == null || segments.isEmpty())
				return;
			minHeight = Double.MAX_VALUE;
			maxHeight = -Double.MAX_VALUE;
			double half = width / 2;
			for (int i = 0; i <= segments.size(); i++)
			{
				double across = sampledLeft[i] + sampledRight[i];
				if (across < 1)
					continue;
				// where the edges are along the line from the right sample (0) to the left
				// (1), and how fast that changes as the data's width does
				double acrossSlope = sampledLeftSlope[i] + sampledRightSlope[i];
				double atLeft = (half - centerOffset[i] + sampledRight[i]) / across;
				double atRight = (-half - centerOffset[i] + sampledRight[i]) / across;
				double atLeftSlope = (sampledRightSlope[i] - atLeft * acrossSlope) / across;
				double atRightSlope = (sampledRightSlope[i] - atRight * acrossSlope) / across;
				Segment before = i > 0 ? segments.get(i - 1) : null;
				Segment after = i < segments.size() ? segments.get(i) : null;
				double l = before != null ? before.getHeightEndLeft() : after.getHeightStartLeft();
				double r = before != null ? before.getHeightEndRight() : after.getHeightStartRight();
				double left = round(r + atLeft * (l - r), 1000), right = round(r + atRight * (l - r), 1000);
				heightRange(left, right);
				// the slopes, in %: the line's slope where the edges are, and its edges moving
				// (the slopes: a spiral's tangents are scaled, tangentScale)
				double lt = after != null ? after.getProfilStartTangentLeft() / tangentScale(after) : before.getProfilEndTangentLeft() / tangentScale(before);
				double rt = after != null ? after.getProfilStartTangentRight() / tangentScale(after) : before.getProfilEndTangentRight() / tangentScale(before);
				double leftSlope = round(rt + atLeft * (lt - rt) + atLeftSlope * (l - r) * 100, 1000);
				double rightSlope = round(rt + atRight * (lt - rt) + atRightSlope * (l - r) * 100, 1000);
				if (before != null)
				{
					before.setHeightEndLeft(left);
					before.setHeightEndRight(right);
					before.setProfilEndTangentLeft(round(leftSlope * tangentScale(before), 1000));
					before.setProfilEndTangentRight(round(rightSlope * tangentScale(before), 1000));
				}
				if (after != null)
				{
					if (i == 0)
					{
						after.setHeightStartLeft(left);
						after.setHeightStartRight(right);
					}
					after.setProfilStartTangentLeft(round(leftSlope * tangentScale(after), 1000));
					after.setProfilStartTangentRight(round(rightSlope * tangentScale(after), 1000));
				}
			}
		}

		private void heightRange(double left, double right)
		{
			minHeight = Math.min(minHeight, Math.min(left, right));
			maxHeight = Math.max(maxHeight, Math.max(left, right));
		}
		/** whether the edges are where the data has them at the segments' ends (Options.foldOffset) */
		public boolean				edgesAtData;
		/** whether the half widths were measured from the fitted center line to the edges (Options.edges) */
		public boolean				edgesMeasured;
		/** how many segment ends were added for the measured widths (Options.edges) */
		public int					widthEnds;
		/**
		 * where each segment starts along the data's center line from its first point,
		 * and the lap's length last, m (where the segments are on the data, for
		 * Options.breaks)
		 */
		public double[]				startsAlong;
		/**
		 * each zipped corner fitted again (Options.zippedCorners): m along the data
		 * where it starts and ends, its edges' worst distance from the data's, m, how
		 * many arcs it had, and its radii (a spiral's at its ends)
		 */
		public final List<double[]>	zippedFits			= new ArrayList<double[]>();
		/**
		 * where the first segment starts on the earth, and its heading, when it's
		 * known where the track is (importData's start); else null
		 */
		public utils.circuit.Georeference	georeference;

		/**
		 * @param starts where the track's segments start along it as it's built, and
		 *            the lap's length last, m (one more than its segments, as startsAlong)
		 * @param along how far along the track as it's built, m
		 * @return how far along the data's center line that is, m: the segments' lengths
		 *         were nudged to close the track, so in between their ends in proportion
		 */
		public double dataAlong(double[] starts, double along)
		{
			int s = Arrays.binarySearch(starts, along);
			if (s < 0)
				s = -s - 2;
			s = Math.max(0, Math.min(starts.length - 2, s));
			double t = (along - starts[s]) / (starts[s + 1] - starts[s]);
			return startsAlong[s] + t * (startsAlong[s + 1] - startsAlong[s]);
		}

		public String summary()
		{
			StringBuilder s = new StringBuilder();
			s.append(String.format(Locale.US, "%d segments (%d straights, %d curves%s), %.0f m long", segments.size(), straights, curves,
				spiralCorners > 0 ? String.format(Locale.US, ", %d of them spirals in %d corners", spirals, spiralCorners) : "", length));
			if (hasWidths)
				s.append(String.format(Locale.US, ", %.1f to %.1f m wide", minWidth, maxWidth));
			if (hasHeights)
				s.append(String.format(Locale.US, ", edges %.1f to %.1f m high", minHeight, maxHeight));
			s.append(String.format(Locale.US, ".%nThe fitted center line is within %.2f m of the data's (%.2f m on average, furthest %.0f m from the start)"
				+ " where segments meet%s;%n%s", maxOffset, meanOffset, maxOffsetAt,
				driftStretches > 0 ? String.format(Locale.US, " (%d stretch%s where it drifted off the data's fitted again with a tighter heading tolerance)",
					driftStretches, driftStretches == 1 ? "" : "es") : "", edgesMeasured
					? "the widths are measured from it to the outline's edges, so the edges are on them" + (widthEnds > 0
						? String.format(Locale.US, " (%d segment end%s added where they needed one)", widthEnds, widthEnds == 1 ? "" : "s") : "") + "."
					: edgesAtData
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

	private TrackFitter()
	{
	}

	/**
	 * @param c x, y, the widths to the right and left and the left and right edges'
	 *            heights (the last four may be null)
	 * @param start where the track is on the earth, or null: latitude, longitude
	 *            (degrees north and east), x, y (the place in c's coordinates), the
	 *            heading there and the bearing of c's x axis (degrees clockwise from
	 *            true north), NaN for each not known (RacewayFit.start)
	 */
	public static Result importData(double[][] c, double[] start, Options options)
	{
		Result result = fit(c[0], c[1], c[2], c[3], c[4], c[5], options);
		if (start != null)
			result.georeference = georeference(result, start, c[0], c[1]);
		return result;
	}

	/**
	 * @return the Georeference of the fitted track: where its first segment starts
	 *         (the editor's 0, 0) and its heading. The data's place is moved to the
	 *         fitted start and turned to its heading with the data's x axis bearing:
	 *         given, or else from the heading given and the data's first two points.
	 *         The altitude is the start's center height, when the data has heights.
	 * @param start see importData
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
			// as fitted, not rounded: the track was fitted in this frame, and OpenStreetMap's
			// barriers, kerbs and outline are placed on it by it (a hundredth of a degree
			// off turns them round the start, 9 cm off a kilometre away)
			georeference.setHeading(heading);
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

	/** Fits straights and arcs to a closed center line with its widths (null for none). */
	public static Result fit(double[] xIn, double[] yIn, double[] rightIn, double[] leftIn, Options options)
	{
		return fit(xIn, yIn, rightIn, leftIn, null, null, options);
	}

	/** how many times the track is fitted again for segment ends where its measured widths need them (Options.edges) */
	static final int	WIDTH_ROUNDS	= 3;
	/** how far apart the widths are measured along a fitted segment, m (Options.edges) */
	static final double	WIDTH_SPACING	= 2.0;
	/** how far a measured width may be from the data's and still be the same edge, m (else the data's, moved by the fit's offset) */
	static final double	WIDTH_REACH		= 3.0;
	/** how far out an edge is looked for (measureSide, cornersOff), m */
	static final double	WIDTH_FAR		= 30.0;
	/** how much nearer than an outline's corner, square to the center line, another edge may be for the corner still to be on the one the widths are measured to (cornersOff), m */
	static final double	CORNER_ON		= 0.3;

	/**
	 * Fits straights and arcs to a closed center line with its widths and the heights
	 * of its edges (null for none). With the edges (Options.edges) the half widths are
	 * measured from the fitted center line (measureWidths), and where a segment's
	 * edges, straight from one end's widths to the other's as the game makes them,
	 * stray from the measured ones by more than the width tolerance, it's fitted again
	 * with segment ends there: at the outline's corners it strays from (cornersOff),
	 * else at its worst place, WIDTH_ROUNDS times at most.
	 */
	public static Result fit(double[] xIn, double[] yIn, double[] rightIn, double[] leftIn, double[] zlIn, double[] zrIn, Options options)
	{
		Result result = fitWidths(xIn, yIn, rightIn, leftIn, zlIn, zrIn, options, null);
		// where the center line drifts off the data's (along straights that each turn too
		// little to be curves, the heading they all keep a little off the data's), those
		// stretches fitted again with a tighter heading tolerance, so they bend as the data does
		List<double[]> tight = new ArrayList<double[]>();
		for (int round = 0; round < DRIFT_ROUNDS && result.driftOffset > DRIFT_LIMIT && result.endOffsets != null; round++)
		{
			List<double[]> drifting = drifting(result);
			if (drifting.isEmpty())
				break;
			for (double[] stretch : drifting)
			{
				// tighter than any stretch fitted before that it overlaps
				double factor = 1;
				for (double[] t : tight)
					if (t[0] < stretch[1] && stretch[0] < t[1])
						factor = Math.min(factor, t[2]);
				tight.add(new double[] { stretch[0], stretch[1], factor / 2 });
			}
			Result again = fitWidths(xIn, yIn, rightIn, leftIn, zlIn, zrIn, options, tight);
			if (!(again.driftOffset < result.driftOffset))
				break;
			again.driftStretches = tight.size();
			result = again;
		}
		return result;
	}

	/** how far the fitted center line may be from the data's where segments meet before its drifting stretches are fitted again, m */
	static final double	DRIFT_LIMIT		= 0.5;
	/** how many times the drifting stretches are fitted again, the heading tolerance halved there each time */
	static final int	DRIFT_ROUNDS	= 4;

	/**
	 * @return the stretches where the fitted center line is more than DRIFT_LIMIT off the
	 *         data's, from and to, m along the data: each such segment end with the
	 *         straights before and after it (the drift builds up along them), and the
	 *         segments either side
	 */
	static List<double[]> drifting(Result result)
	{
		List<double[]> stretches = new ArrayList<double[]>();
		int m = result.segments.size();
		if (m == 0 || result.endOffsets.length != m + 1 || result.startsAlong.length != m + 1)
			return stretches;
		boolean[] in = new boolean[m];
		for (int i = 0; i <= m; i++)
		{
			if (!(result.endOffsets[i] > DRIFT_LIMIT) || result.rounded != null && result.rounded[i])
				continue;
			// the segments meeting there, and the straights either side of them
			int lo = (i - 1 + m) % m, hi = i % m;
			for (int k = 0; k < m && !(result.segments.get((lo - 1 + m) % m) instanceof Curve) && (lo - 1 + m) % m != hi; k++)
				lo = (lo - 1 + m) % m;
			for (int k = 0; k < m && !(result.segments.get((hi + 1) % m) instanceof Curve) && (hi + 1) % m != lo; k++)
				hi = (hi + 1) % m;
			// and one more either side, the curve the drift starts or ends at
			lo = (lo - 1 + m) % m;
			hi = (hi + 1) % m;
			for (int k = lo;; k = (k + 1) % m)
			{
				in[k] = true;
				if (k == hi)
					break;
			}
		}
		// the marked segments as stretches along the data (one over the lap's start as two)
		for (int k = 0; k < m; k++)
		{
			if (!in[k] || in[(k - 1 + m) % m] && k != 0)
				continue;
			int end = k;
			while (end + 1 < m && in[end + 1])
				end++;
			stretches.add(new double[] { result.startsAlong[k], result.startsAlong[end + 1] });
		}
		return stretches;
	}

	/**
	 * The fit, with its segment ends where its measured widths need them (Options.edges).
	 *
	 * @param tight stretches fitted with a tighter heading tolerance: from, to, m along
	 *            the data, and the tolerance's factor; null for none
	 */
	private static Result fitWidths(double[] xIn, double[] yIn, double[] rightIn, double[] leftIn, double[] zlIn, double[] zrIn, Options options,
		List<double[]> tight)
	{
		Result result = fitOnce(xIn, yIn, rightIn, leftIn, zlIn, zrIn, options, tight);
		if (options.edges == null || !result.hasWidths || result.segments.isEmpty())
			return result;
		double[] asked = options.breaks;
		List<Double> added = new ArrayList<Double>();
		// the sharp corners made two curves kept as they are (ends there) in the later rounds
		List<double[]> sharp = new ArrayList<double[]>(result.sharpRuns);
		try
		{
			for (int round = 0;; round++)
			{
				double[] split = measureWidths(result, options);
				if (split.length == 0 || round == WIDTH_ROUNDS - 1)
					break;
				for (double d : split)
					added.add(d);
				double[] breaks = new double[(asked == null ? 0 : asked.length) + 2 * sharp.size() + added.size()];
				int k = 0;
				if (asked != null)
					for (double d : asked)
						breaks[k++] = d;
				for (double[] s : sharp)
				{
					breaks[k++] = s[0];
					breaks[k++] = s[1];
				}
				int kept = k;
				for (double d : added)
					breaks[k++] = d;
				options.breaks = breaks;
				options.askedBreaks = kept;
				options.sharp = sharp;
				result = fitOnce(xIn, yIn, rightIn, leftIn, zlIn, zrIn, options, tight);
			}
		}
		finally
		{
			options.breaks = asked;
			options.askedBreaks = -1;
			options.sharp = null;
		}
		result.widthEnds = added.size();
		return result;
	}

	/**
	 * Measures the half widths from the fitted center line, square to it, out to the
	 * edges (Options.edges), at each segment's start (shared with the segment before)
	 * and every WIDTH_SPACING along it, and gives the segments those at their ends.
	 * Where a measure at an end finds no edge, or one neither within WIDTH_REACH of the
	 * data's width there nor of the width so measured at a sample next to it
	 * (measureSide), the segment's width from the data is kept there.
	 *
	 * @return where segments need ends for their edges to stay within the width
	 *         tolerance of the measured ones, m along the data (Options.breaks): each
	 *         segment's at the outline's corners its edges stray from (cornersOff), or,
	 *         where they stray from none, at its worst WIDTH_SPACING sample
	 */
	static double[] measureWidths(Result result, Options options)
	{
		List<Segment> segments = result.segments;
		int m = segments.size();
		// the data's widths at the segments' starts; each segment's start, length and samples
		double[] dataLeft = new double[m], dataRight = new double[m], lengths = new double[m];
		List<double[]> starts = new ArrayList<double[]>();
		List<double[][]> samples = new ArrayList<double[][]>();
		double x = result.startX, y = result.startY, h = result.startHeading;
		for (int i = 0; i < m; i++)
		{
			Segment s = segments.get(i);
			Segment before = segments.get((i + m - 1) % m);
			dataLeft[i] = i == 0 ? s.getWidthStartLeft() : before.getWidthEndLeft();
			dataRight[i] = i == 0 ? s.getWidthStartRight() : before.getWidthEndRight();
			lengths[i] = segmentLength(s);
			starts.add(new double[] { x, y, h });
			double[][] at = walkSegment(s, x, y, h, Math.max(1, (int) Math.ceil(lengths[i] / WIDTH_SPACING)));
			samples.add(at);
			double[] end = at[at.length - 1];
			x = end[0];
			y = end[1];
			h = end[2];
		}
		// and the measured ones
		List<double[]> measuredLeft = measureSide(options.edges, samples, dataLeft, true);
		List<double[]> measuredRight = measureSide(options.edges, samples, dataRight, false);
		double[] left = new double[m], right = new double[m];
		for (int i = 0; i < m; i++)
		{
			left[i] = measuredLeft.get(i)[0];
			right[i] = measuredRight.get(i)[0];
		}
		List<Double> split = new ArrayList<Double>();
		double[] widths = new double[m];
		result.minWidth = Double.MAX_VALUE;
		result.maxWidth = 0;
		for (int i = 0; i < m; i++)
		{
			Segment s = segments.get(i);
			int next = (i + 1) % m;
			double l0 = Double.isNaN(left[i]) ? dataLeft[i] : left[i], r0 = Double.isNaN(right[i]) ? dataRight[i] : right[i];
			double l1 = Double.isNaN(left[next]) ? dataLeft[next] : left[next], r1 = Double.isNaN(right[next]) ? dataRight[next] : right[next];
			l0 = Math.max(0.5, l0);
			r0 = Math.max(0.5, r0);
			l1 = Math.max(0.5, l1);
			r1 = Math.max(0.5, r1);
			if (i == 0)
			{
				s.setWidthStartLeft(round(l0, 100));
				s.setWidthStartRight(round(r0, 100));
			}
			s.setWidthEndLeft(round(l1, 100));
			s.setWidthEndRight(round(r1, 100));
			widths[i] = l0 + r0;
			result.minWidth = Math.min(result.minWidth, widths[i]);
			result.maxWidth = Math.max(result.maxWidth, widths[i]);
			// the edges as the game makes them, straight from one end's widths to the
			// other's, against the measured ones (those taken, else those near them)
			double[][] at = samples.get(i);
			int count = at.length - 1;
			double worst = options.widthTolerance;
			int worstAt = -1;
			for (int j = 1; j < count; j++)
			{
				double f = (double) j / count;
				double l = measuredLeft.get(i)[j], r = measuredRight.get(i)[j];
				if (Double.isNaN(l))
					l = measure(options.edges, at[j], true, l0 + (l1 - l0) * f);
				if (Double.isNaN(r))
					r = measure(options.edges, at[j], false, r0 + (r1 - r0) * f);
				double off = Math.max(Double.isNaN(l) ? 0 : Math.abs(l - (l0 + (l1 - l0) * f)), Double.isNaN(r) ? 0 : Math.abs(r - (r0 + (r1 - r0) * f)));
				if (off > worst)
				{
					worst = off;
					worstAt = j;
				}
			}
			if (result.startsAlong == null || i + 1 >= result.startsAlong.length)
				continue;
			double from = result.startsAlong[i], span = result.startsAlong[i + 1] - from;
			List<Double> corners = cornersOff(options.edges, at, lengths[i], new double[] { l0, l1 }, new double[] { r0, r1 }, options.widthTolerance);
			for (double f : corners)
				split.add(from + span * f);
			if (corners.isEmpty() && worstAt > 0)
				split.add(from + span * worstAt / count);
		}
		Arrays.sort(widths);
		result.typicalWidth = round(widths[widths.length / 2], 10);
		result.edgesMeasured = true;
		// the inside of the tightest hairpins again, with these widths
		result.warnings.removeIf(w -> w.contains("its inside half width"));
		clampInsideWidths(result);
		// (a corner a metre from the end two segments share found by both: once)
		Collections.sort(split);
		List<Double> once = new ArrayList<Double>();
		for (double d : split)
			if (once.isEmpty() || d - once.get(once.size() - 1) > 0.05)
				once.add(d);
		double[] out = new double[once.size()];
		for (int i = 0; i < out.length; i++)
			out[i] = once.get(i);
		return out;
	}

	/**
	 * @param at x, y and the heading of a point on the fitted center line
	 * @param left the left edge, else the right
	 * @param data the width the data has there
	 * @return how far the edge is, square to the center line; NaN when there's none
	 *         within WIDTH_REACH of data
	 */
	private static double measure(Edges edges, double[] at, boolean left, double data)
	{
		double t = edgeFrom(edges, at, left, data + WIDTH_REACH);
		return Double.isNaN(t) || Math.abs(t - data) > WIDTH_REACH ? Double.NaN : t;
	}

	/**
	 * Measures from a point on the fitted center line, square to it, out to the
	 * nearest edge.
	 *
	 * @param edges the road's edges
	 * @param at x, y and the heading of a point on the fitted center line
	 * @param left the left edge, else the right
	 * @param most how far out to look, m
	 * @return how far the nearest edge is; NaN when there's none within most
	 */
	private static double edgeFrom(Edges edges, double[] at, boolean left, double most)
	{
		double dx = left ? -Math.sin(at[2]) : Math.sin(at[2]), dy = left ? Math.cos(at[2]) : -Math.cos(at[2]);
		return edges.edge(at[0], at[1], dx, dy, most);
	}

	/**
	 * Measures one side's half widths at all the segments' samples, square to the
	 * fitted center line. A measure is taken where it's within WIDTH_REACH of the
	 * data's width there (straight between the segments' ends), or of the measure taken
	 * at a sample next to it (again and again, round the lap, until no more are): the
	 * data's widths are straight between OpenStreetMap's points, which can be tens of
	 * metres apart, so where the edge widens or narrows fast (where a road joins, or the
	 * asphalt goes out to a wall) they lag it by more than the reach, and samples a few
	 * metres apart would have the measured edge at some and the data's width at the
	 * others. A step wider than the reach is reached from the side of it the data's
	 * widths agree with.
	 *
	 * @param edges the road's edges
	 * @param samples each segment's samples, its start first and its end last (the next one's start)
	 * @param data the data's widths at the segments' starts
	 * @param left the left side, else the right
	 * @return for each segment, the widths taken at its samples, NaN where none is
	 */
	private static List<double[]> measureSide(Edges edges, List<double[][]> samples, double[] data, boolean left)
	{
		int m = data.length, n = 0;
		for (double[][] at : samples)
			n += at.length - 1;
		// the samples round the lap, each once
		double[] raw = new double[n];
		boolean[] taken = new boolean[n];
		for (int i = 0, k = 0; i < m; i++)
		{
			double[][] at = samples.get(i);
			int count = at.length - 1;
			for (int j = 0; j < count; j++, k++)
			{
				double d = data[i] + (data[(i + 1) % m] - data[i]) * j / count;
				raw[k] = edgeFrom(edges, at[j], left, Math.max(WIDTH_FAR, d + WIDTH_REACH));
				taken[k] = !Double.isNaN(raw[k]) && Math.abs(raw[k] - d) <= WIDTH_REACH;
			}
		}
		for (boolean more = true; more;)
		{
			more = false;
			for (int k = 0; k < n; k++)
			{
				int before = (k + n - 1) % n, after = (k + 1) % n;
				if (!taken[k] && !Double.isNaN(raw[k])
					&& (taken[before] && Math.abs(raw[k] - raw[before]) <= WIDTH_REACH || taken[after] && Math.abs(raw[k] - raw[after]) <= WIDTH_REACH))
				{
					taken[k] = true;
					more = true;
				}
			}
		}
		List<double[]> out = new ArrayList<double[]>();
		for (int i = 0, k = 0; i < m; i++)
		{
			int count = samples.get(i).length - 1;
			double[] w = new double[count + 1];
			for (int j = 0; j <= count; j++)
			{
				int at = (k + j) % n;
				w[j] = taken[at] ? raw[at] : Double.NaN;
			}
			out.add(w);
			k += count;
		}
		return out;
	}

	/**
	 * The outline's corners at a segment (Edges.corners: where a road joins, where the
	 * road starts to widen and where it stops) that its edges, straight from one end's
	 * widths to the other's, are further from than the width tolerance: ends go there
	 * rather than at the nearest WIDTH_SPACING sample, which can be a metre off, so
	 * that it takes another end, and then another between them, a metre apart, for
	 * what one at each corner does. A corner counts where its foot on the center line
	 * is on the segment, or within MIN_BREAK of it (a free end the fitter put that near
	 * a corner moves to it), and it's on the edge the widths are measured to there:
	 * no other more than CORNER_ON nearer (a ray at the corner itself, where two of the
	 * curve's pieces meet, can be rounded off both).
	 *
	 * @param edges the road's edges
	 * @param at the segment's samples, its start first and its end last
	 * @param length its length, m
	 * @param wl its left half widths at its start and end
	 * @param wr and its right ones
	 * @param tolerance the width tolerance, m
	 * @return where the corners are, as fractions of the segment's length (a little
	 *         before 0 or after 1 for those just past its ends), sorted
	 */
	private static List<Double> cornersOff(Edges edges, double[][] at, double length, double[] wl, double[] wr, double tolerance)
	{
		List<Double> out = new ArrayList<Double>();
		int count = at.length - 1;
		if (length <= 0)
			return out;
		double step = length / count;
		double[] middle = at[count / 2];
		for (double[] c : edges.corners())
		{
			if (Math.hypot(c[0] - middle[0], c[1] - middle[1]) > length / 2 + MIN_BREAK + WIDTH_FAR)
				continue;
			// its foot, from the sample nearest it
			int near = 0;
			double best = Double.POSITIVE_INFINITY;
			for (int j = 0; j <= count; j++)
			{
				double d = Math.hypot(c[0] - at[j][0], c[1] - at[j][1]);
				if (d < best)
				{
					best = d;
					near = j;
				}
			}
			double[] p = at[near];
			double tx = Math.cos(p[2]), ty = Math.sin(p[2]), dx = c[0] - p[0], dy = c[1] - p[1];
			double ahead = dx * tx + dy * ty, side = -dx * ty + dy * tx, along = near * step + ahead;
			if (along <= -MIN_BREAK || along >= length + MIN_BREAK)
				continue;
			boolean left = side > 0;
			double width = Math.abs(side);
			if (width > CORNER_ON && !Double.isNaN(edgeFrom(edges, new double[] { p[0] + ahead * tx, p[1] + ahead * ty, p[2] }, left, width - CORNER_ON)))
				continue;
			double f = along / length;
			double[] w = left ? wl : wr;
			if (Math.abs(width - (w[0] + (w[1] - w[0]) * f)) > tolerance)
				out.add(f);
		}
		Collections.sort(out);
		return out;
	}

	/**
	 * A segment's length as the game makes it.
	 *
	 * @param s the segment
	 * @return how long it is, m: a curve along the steps the game makes it of
	 */
	private static double segmentLength(Segment s)
	{
		if (!(s instanceof Curve))
			return s.getLength();
		Curve c = (Curve) s;
		double arc = Math.toRadians(c.getArcDeg()) * ("lft".equals(c.getType()) ? 1 : -1);
		return Spiral.length(c.getRadiusStart(), c.getValidRadiusEnd(), arc, STEP_LENGTH);
	}

	/**
	 * Walks a segment as the game makes it.
	 *
	 * @param s the segment
	 * @param x where it starts, x
	 * @param y and y
	 * @param h its heading there
	 * @param count how many pieces to walk it in
	 * @return count + 1 points evenly along it, x, y and the heading, its start first
	 *         and its end last (a curve along the steps the game makes it of)
	 */
	private static double[][] walkSegment(Segment s, double x, double y, double h, int count)
	{
		if (s instanceof Curve)
		{
			Curve c = (Curve) s;
			double arc = Math.toRadians(c.getArcDeg()) * ("lft".equals(c.getType()) ? 1 : -1);
			double[] fractions = new double[count];
			for (int j = 0; j < count; j++)
				fractions[j] = (double) j / count;
			return Spiral.walk(c.getRadiusStart(), c.getValidRadiusEnd(), arc, STEP_LENGTH, x, y, h, fractions);
		}
		double length = s.getLength();
		double[][] at = new double[count + 1][];
		for (int j = 0; j <= count; j++)
		{
			double d = length * j / count;
			at[j] = new double[] { x + d * Math.cos(h), y + d * Math.sin(h), h };
		}
		return at;
	}

	private static Result fitOnce(double[] xIn, double[] yIn, double[] rightIn, double[] leftIn, double[] zlIn, double[] zrIn, Options options,
		List<double[]> tight)
	{
		Result result = new Result();
		result.hasWidths = rightIn != null && leftIn != null;
		result.hasHeights = zlIn != null && zrIn != null;

		// the center line as a curve (an import's spline), each point's distance along it
		CentreLine centre = options.centre;
		double[] centreAlong = centre == null ? null : centre.dataAlong();
		if (centreAlong != null && centreAlong.length != xIn.length)
			throw new IllegalArgumentException("the center line's curve has " + centreAlong.length + " points, the data " + xIn.length);
		// without repeated points (and the last one, when it is the first again)
		List<double[]> pts = new ArrayList<double[]>();
		for (int i = 0; i < xIn.length; i++)
		{
			double r = result.hasWidths ? rightIn[i] : options.defaultHalfWidth;
			double l = result.hasWidths ? leftIn[i] : options.defaultHalfWidth;
			double[] p = { xIn[i], yIn[i], r, l, result.hasHeights ? zlIn[i] : 0, result.hasHeights ? zrIn[i] : 0, centre == null ? 0 : centreAlong[i] };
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

		// the spacing, and whether the end is near the start (a closed track): along the
		// center line's curve when there's one (the lap its length), else straight between
		// the points
		double[] spacing = new double[m];
		double total = 0;
		for (int i = 0; i < m; i++)
		{
			double[] p = pts.get(i), q = pts.get((i + 1) % m);
			spacing[i] = centre == null ? Math.hypot(q[0] - p[0], q[1] - p[1]) : (i + 1 < m ? q[6] : centre.length()) - p[6];
			total += spacing[i];
		}
		double[] sorted = spacing.clone();
		Arrays.sort(sorted);
		double median = sorted[m / 2];
		if (spacing[m - 1] > 5 * median + 1)
			result.warnings.add(String.format(Locale.US, "The last point is %.0f m from the first: the track was closed with a straight line.", spacing[m - 1]));

		// resampled evenly; with breaks, evenly between them, with a sample at each
		double[] hard = breaks(options.breaks, total);
		// and the preferred ends too, unless they're at a break
		double[] knots = breaks(concat(hard, awayFrom(options.preferredEnds, hard)), total);
		int n;
		double ds;
		double[] along;
		int[] fixed;
		int[] preferred = new int[0];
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
			int[] at = new int[knots.length];
			int k = 0;
			for (int i = 0; i <= knots.length; i++)
			{
				double from = i == 0 ? 0 : knots[i - 1], to = i == knots.length ? total : knots[i];
				for (int j = 0; j < count[i]; j++)
					along[k++] = from + (to - from) * j / count[i];
				if (i < knots.length)
					at[i] = k;
			}
			along[n] = total;
			// the breaks must be ends; the other knots are preferred ends
			List<Integer> must = new ArrayList<Integer>(), may = new ArrayList<Integer>();
			for (int i = 0; i < knots.length; i++)
				(Arrays.binarySearch(hard, knots[i]) >= 0 ? must : may).add(at[i]);
			fixed = new int[must.size()];
			for (int i = 0; i < fixed.length; i++)
				fixed[i] = must.get(i);
			preferred = new int[may.size()];
			for (int i = 0; i < preferred.length; i++)
				preferred[i] = may.get(i);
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
			if (centre != null)
			{
				// on the curve, exactly where it is along it
				double[] on = centre.at(s);
				x[k] = on[0];
				y[k] = on[1];
			}
			else
			{
				x[k] = p[0] + (q[0] - p[0]) * t;
				y[k] = p[1] + (q[1] - p[1]) * t;
			}
			// (the widths and heights the data's, along it between its points)
			wr[k] = p[2] + (q[2] - p[2]) * t;
			wl[k] = p[3] + (q[3] - p[3]) * t;
			zl[k] = p[4] + (q[4] - p[4]) * t;
			zr[k] = p[5] + (q[5] - p[5]) * t;
		}

		if (options.smoothing > 0 && centre == null || options.widthSmoothing > 0 || options.heightSmoothing > 0 || options.heightSpline > 0)
		{
			// (a center line's curve is smooth already: it isn't smoothed again)
			double sigma = centre != null ? 0 : options.smoothing / ds;
			if (sigma > 0)
			{
				x = smooth(x, sigma);
				y = smooth(y, sigma);
			}
			if (options.heightSpline > 0)
			{
				// the smoothest splines along the center line within the tolerance of the
				// data's heights: real crests and drops kept, the data's noise not
				zl = utils.geo.SmoothingSpline.smoothRound(Arrays.copyOf(along, n), zl, along[n], options.heightSpline);
				zr = utils.geo.SmoothingSpline.smoothRound(Arrays.copyOf(along, n), zr, along[n], options.heightSpline);
				if (options.widthSmoothing > 0)
				{
					wr = smoothAlong(wr, along, options.widthSmoothing);
					wl = smoothAlong(wl, along, options.widthSmoothing);
				}
			}
			else if (centre != null)
			{
				// along the center line's curve, by how far along it each point is
				if (options.heightSmoothing > 0)
				{
					zl = smoothAlong(zl, along, options.heightSmoothing);
					zr = smoothAlong(zr, along, options.heightSmoothing);
				}
				if (options.widthSmoothing > 0)
				{
					wr = smoothAlong(wr, along, options.widthSmoothing);
					wl = smoothAlong(wl, along, options.widthSmoothing);
				}
			}
			else
			{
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
		}
		result.edgesAtData = options.foldOffset;
		result.trackStep = options.trackStep;

		// the heading at each point, unwrapped, with the start's again at the end
		double[] heading = new double[n + 1];
		double[] raw = new double[n];
		for (int k = 0; k < n; k++)
		{
			if (centre != null)
			{
				// the curve's, exactly
				double[] t = centre.tangent(along[k]);
				raw[k] = Math.atan2(t[1], t[0]);
				continue;
			}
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
		// the heading tolerance at each point: the option's, tighter in the stretches fitted again for drifting
		double[] headingTol = new double[n + 1];
		Arrays.fill(headingTol, options.headingTolerance);
		if (tight != null)
			for (double[] t : tight)
				for (int k = 0; k <= n; k++)
					if (along[k] >= t[0] && along[k] <= t[1])
						headingTol[k] = Math.min(headingTol[k], options.headingTolerance * t[2]);
		List<Integer> ends = split(heading, headingTol, new double[][] { wr, wl, zl, zr },
			new double[] { options.widthTolerance, options.widthTolerance, options.heightTolerance, options.heightTolerance }, 2, n, fixed, preferred, along, options);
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
			length[i] = knots.length == 0 ? (b - a) * ds : along[b] - along[a];
			double turn = heading[b] - h;
			double radius = Math.abs(turn) > 1e-9 ? length[i] / Math.abs(turn) : Double.POSITIVE_INFINITY;
			// a straight when it hardly turns (its heading stays within the tolerance)
			double tolerance = options.headingTolerance;
			for (int k = a; k <= b; k++)
				tolerance = Math.min(tolerance, headingTol[k]);
			straight[i] = Math.abs(turn) < tolerance / 2 || radius > options.straightRadius;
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

		// a corner's arcs as a spiral in, an arc and a spiral out (Options.spirals);
		// shape: a spiral's end radius over its start radius, NaN for a straight or an arc
		double[] shape = new double[pieces];
		Arrays.fill(shape, Double.NaN);
		// first, the corners whose sides are zipped, fitted again (Options.zippedCorners)
		if (options.zipped != null && options.zippedCorners.refits())
		{
			Spirals centres = new Spirals(x, y, heading, wl, wr, zl, zr, along, n, fixed, preferred, options, result.hasHeights);
			centres.plainOnly = options.zippedCorners == Zipped.SPIRAL_STEPS;
			centres.runCentres(ends, length, arc, straight, startHeading);
			if (centres.corners > 0)
			{
				ends = centres.ends;
				length = centres.length;
				arc = centres.arc;
				straight = centres.straight;
				shape = centres.shape;
				pieces = length.length;
				result.zippedFits.addAll(centres.fits);
				result.startsAlong = new double[ends.size()];
				for (int i = 0; i < ends.size(); i++)
					result.startsAlong[i] = along[ends.get(i)];
				turned = 0;
				sharpest = -1;
				for (int i = 0; i < pieces; i++)
				{
					turned += arc[i];
					if (!straight[i] && (sharpest < 0 || Math.abs(arc[i]) > Math.abs(arc[sharpest])))
						sharpest = i;
				}
				if (sharpest >= 0)
					arc[sharpest] += (heading[n] - heading[0]) - turned;
			}
		}
		if (options.spirals)
		{
			Spirals spirals = new Spirals(x, y, heading, wl, wr, zl, zr, along, n, fixed, preferred, options, result.hasHeights);
			spirals.run(ends, length, arc, straight, startHeading);
			if (spirals.corners > 0)
			{
				ends = spirals.ends;
				length = spirals.length;
				arc = spirals.arc;
				straight = spirals.straight;
				shape = spirals.shape;
				pieces = length.length;
				result.spiralCorners = spirals.corners;
				result.startsAlong = new double[ends.size()];
				for (int i = 0; i < ends.size(); i++)
					result.startsAlong[i] = along[ends.get(i)];
				// what the spirals' turns leave over goes into the arc that turns most
				turned = 0;
				sharpest = -1;
				for (int i = 0; i < pieces; i++)
				{
					turned += arc[i];
					if (!straight[i] && Double.isNaN(shape[i]) && (sharpest < 0 || Math.abs(arc[i]) > Math.abs(arc[sharpest])))
						sharpest = i;
				}
				if (sharpest >= 0)
					arc[sharpest] += (heading[n] - heading[0]) - turned;
			}
		}

		// curves tighter than the road is wide (the inside edge would fold over) made two
		// wider curves with the pieces round them (roundTightCurves)
		// (not past the ends asked for: those added for the widths, fitWidths, may go)
		int[] asked = fixed;
		if (options.askedBreaks >= 0 && options.breaks != null)
		{
			double[] user = Arrays.copyOf(options.breaks, Math.min(options.askedBreaks, options.breaks.length));
			Arrays.sort(user);
			List<Integer> kept = new ArrayList<Integer>();
			for (int f : fixed)
				if (Arrays.binarySearch(user, along[f]) >= 0)
					kept.add(f);
			asked = new int[kept.size()];
			for (int i = 0; i < asked.length; i++)
				asked[i] = kept.get(i);
		}
		Pieces rounded = roundTightCurves(new Pieces(ends, length, arc, straight, shape), startHeading, x, y, wl, wr, along, n, asked, fixed, options.edges,
			options.widthTolerance * SHARP_CUTS, options.sharp, result);
		if (rounded != null)
		{
			ends = rounded.ends;
			length = rounded.length;
			arc = rounded.arc;
			straight = rounded.straight;
			shape = rounded.shape;
			pieces = length.length;
			result.startsAlong = new double[ends.size()];
			for (int i = 0; i < ends.size(); i++)
				result.startsAlong[i] = along[ends.get(i)];
		}

		// the lengths nudged so that it closes
		double[] fitted = length.clone();
		double open = close(length, arc, straight, shape, startHeading);
		double most = 0;
		for (int i = 0; i < pieces; i++)
			most = Math.max(most, Math.abs(length[i] - fitted[i]) / fitted[i]);
		if (most > 0.1)
			result.warnings.add(String.format(Locale.US, "Closing the track changed a segment's length by %.0f%%.", most * 100));
		if (open > OPEN)
			result.warnings.add(String.format(Locale.US, "The track doesn't close: its end is %.2f m from its start.", open));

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
		if (result.hasWidths && result.hasHeights)
		{
			result.sampledLeft = new double[pieces + 1];
			result.sampledRight = new double[pieces + 1];
			result.centerOffset = new double[pieces + 1];
			result.sampledLeftSlope = new double[pieces + 1];
			result.sampledRightSlope = new double[pieces + 1];
		}
		Segment previous = null;
		for (int i = 0; i <= pieces; i++)
		{
			int k = ends.get(i) % n;
			double nx = -Math.sin(h), ny = Math.cos(h);
			if (i == 0)
				result.rounded = new boolean[pieces + 1];
			for (double[] r : result.roundedAlong)
				result.rounded[i] |= along[ends.get(i)] > r[0] + 1e-6 && along[ends.get(i)] < r[1] - 1e-6;
			// inside a curve made wider, with an outline, the edges kept where the data
			// has them too: the widths measured to it from there (measureWidths) are
			// looked for near those, the center line moved off the data's on purpose
			double offset = options.foldOffset || options.edges != null && result.rounded[i] ? (x[k] - px) * nx + (y[k] - py) * ny : 0;
			double off = Math.hypot(x[k] - px, y[k] - py);
			if (i == 0)
				result.endOffsets = new double[pieces + 1];
			result.endOffsets[i] = off;
			if (!result.rounded[i])
				result.driftOffset = Math.max(result.driftOffset, off);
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
			if (result.sampledLeft != null)
			{
				result.sampledLeft[i] = Math.max(0, wl[k] - options.heightInset);
				result.sampledRight[i] = Math.max(0, wr[k] - options.heightInset);
				result.centerOffset[i] = offset;
			}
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
			double across = knots.length == 0 ? 2 * ds : along[k + 1] - along[k] + (k > 0 ? along[k] - along[k - 1] : along[n] - along[n - 1]);
			double slopeLeft = round((zl[(k + 1) % n] - zl[(k + n - 1) % n]) / across * 100, 1000);
			double slopeRight = round((zr[(k + 1) % n] - zr[(k + n - 1) % n]) / across * 100, 1000);
			if (result.sampledLeft != null)
			{
				result.sampledLeftSlope[i] = (wl[(k + 1) % n] - wl[(k + n - 1) % n]) / across;
				result.sampledRightSlope[i] = (wr[(k + 1) % n] - wr[(k + n - 1) % n]) / across;
			}
			if (i > 0 && result.hasHeights)
			{
				Segment s = result.segments.get(i - 1);
				s.setHeightEndLeft(round(zl[k], 1000));
				s.setHeightEndRight(round(zr[k], 1000));
				s.setProfilEndTangentLeft(round(slopeLeft * tangentScale(s), 1000));
				s.setProfilEndTangentRight(round(slopeRight * tangentScale(s), 1000));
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
				Curve curve = curve(length[i], arc[i], shape[i], previous);
				double radius = Math.min(curve.getRadiusStart(), curve.getRadiusEnd());
				if (curve.getRadiusEnd() != curve.getRadiusStart())
					result.spirals++;
				s = curve;
				curves++;
				s.setName("curve " + curves);
				double[] end = move(length[i], arc[i], straight[i], shape[i], h);
				px += end[0];
				py += end[1];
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
				s.setProfilStartTangentLeft(round(slopeLeft * tangentScale(s), 1000));
				s.setProfilStartTangentRight(round(slopeRight * tangentScale(s), 1000));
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
	 * The curve a fitted piece is written as: an arc of its length over its turn, or
	 * a spiral whose radii walk its length in the game's steps (Spiral). A spiral the
	 * game builds in one step is written as the arc of its start radius that it then
	 * is: the game turns such a step by its length over that radius, not by its arc
	 * (track4.cpp), so it would turn more or less than fitted and the rest of the lap
	 * swing off; the arc turns as the fitter walked the piece (Spiral.walk).
	 *
	 * @param length the piece's length, m
	 * @param arc its turn, rad: positive to the left
	 * @param shape its end radius over its start radius, NaN for an arc
	 * @param previous the segment before it
	 * @return the curve
	 */
	static Curve curve(double length, double arc, double shape, Segment previous)
	{
		double radius = length / Math.abs(arc), radiusEnd = radius;
		if (!Double.isNaN(shape))
		{
			double[] radii = Spiral.radii(length, arc, shape, STEP_LENGTH);
			radius = radii[0];
			radiusEnd = Spiral.steps(radii[0], radii[1], arc, STEP_LENGTH) > 1 ? radii[1] : radius;
		}
		Curve curve = new Curve(arc > 0 ? "lft" : "rgt", previous);
		curve.setRadiusStart(radius);
		curve.setRadiusEnd(radiusEnd);
		curve.setArcDeg(Math.toDegrees(Math.abs(arc)));
		return curve;
	}

	/** how much more than its inside half width roundTightCurves makes a tight curve's radius, m */
	static final double	TIGHT_MARGIN	= 2;
	/** how far roundTightCurves may move the center line off the data's, m */
	static final double	TIGHT_MOVE		= 2;
	/** how long a stretch roundTightCurves may make two curves of, m */
	static final double	TIGHT_REACH		= 120;
	/**
	 * a curve whose inside edge (its radius less its inside half width) is less than
	 * this much of the outline's inside edge's radius there (Options.edges) is made two
	 * wider curves too (roundTightCurves): at it the curbs and run-off inside it fan
	 * out, where the outline's edge turns more slowly
	 */
	static final double	SHARPER			= 0.6;
	/** but only an inside edge tighter than this, m: a wider one doesn't fan them out */
	static final double	SHARP_BELOW		= 10;
	/**
	 * such a curve's two curves keep their inside edges this much of the outline's
	 * tightest inside edge's radius along them at least (and no tighter than the
	 * pieces' tightest)
	 */
	static final double	SHARP_KEEP		= 0.8;
	/** and their center line no more than this off the data's, m (the widths are measured to the outline from wherever it is) */
	static final double	SHARP_MOVE		= 3;
	/**
	 * the two curves are cut where their edges, straight from one end's widths to
	 * the next's, stray from the measured widths by more than this much of the width
	 * tolerance: the cuts are at the data's points, and the widths measured again at
	 * the segments' ends
	 */
	static final double	SHARP_CUTS		= 0.5;

	/** a fit's pieces: the data point each starts at (and, last, where the lap ends), and each one's length, turn (rad), whether it's straight and its spiral shape (NaN for none) */
	private static final class Pieces
	{
		final List<Integer>	ends;
		final double[]		length, arc, shape;
		final boolean[]		straight;

		Pieces(List<Integer> ends, double[] length, double[] arc, boolean[] straight, double[] shape)
		{
			this.ends = ends;
			this.length = length;
			this.arc = arc;
			this.straight = straight;
			this.shape = shape;
		}
	}

	/**
	 * Where a curve is tighter than the road is wide (its radius less than its inside
	 * half width: its inside edge would fold over, as at a sharp corner in
	 * OpenStreetMap's line), makes it and the pieces round it two curves with the same
	 * ends (the place and heading where the first starts and the last ends: a biarc),
	 * each one's radius TIGHT_MARGIN more than its inside half width at least, the
	 * center line no more than TIGHT_MOVE off the data's: the pieces either side
	 * added one at a time until they are, as far as TIGHT_REACH, not past a segment
	 * end asked for (fixed) or the lap's start. Runs that meet are made one. Each is
	 * reported (a warning); one that can't be is too, and its inside width is cut to
	 * its radius later (clampInsideWidths). So too, with an outline, where a curve's
	 * inside edge is far tighter than the outline's there (SHARPER, below SHARP_BELOW:
	 * at a hairpin whose center line in OpenStreetMap turns sharply near its inside),
	 * the two curves' inside edges SHARP_KEEP of the outline's tightest inside edge's
	 * radius along them at least and no tighter than the pieces', the center line no
	 * more than SHARP_MOVE off the data's; one that can't be is left as it is. Those
	 * are found only in the width rounds' first fit (keep null) and made again just
	 * where they were in the later ones (keep), so the widths' segment ends found
	 * from one round fit the next; each made's curves are cut where segments must end
	 * (widthEnds) and where their edges need ends for the widths (widthCuts).
	 *
	 * @param p the pieces
	 * @param startHeading the heading the first starts at, rad
	 * @param x the data's points' x
	 * @param y their y
	 * @param wl their left half widths
	 * @param wr their right ones
	 * @param along their distances
	 * @param n the points in the lap
	 * @param fixed the segment ends asked for, as data points
	 * @param widthEnds all the data points where segments must end
	 * @param edges the outline, null for none
	 * @param widthTolerance how far the edges may stray from the widths measured along a curve made, m
	 * @param keep the sharp corners to make again (Options.sharp), null to find them
	 * @param result told what was made, and warned
	 * @return the pieces with the tight curves made wider, or null when none were
	 */
	private static Pieces roundTightCurves(Pieces p, double startHeading, double[] x, double[] y, double[] wl, double[] wr, double[] along, int n,
		int[] fixed, int[] widthEnds, Edges edges, double widthTolerance, List<double[]> keep, Result result)
	{
		int pieces = p.length.length;
		if (pieces < 2)
			return null;
		// where each piece starts: x, y, heading
		double[][] pose = new double[pieces + 1][];
		double px = x[p.ends.get(0) % n], py = y[p.ends.get(0) % n], h = startHeading;
		for (int i = 0; i < pieces; i++)
		{
			pose[i] = new double[] { px, py, h };
			double[] d = move(p.length[i], p.arc[i], p.straight[i], p.shape[i], h);
			px += d[0];
			py += d[1];
			h += p.arc[i];
		}
		pose[pieces] = new double[] { px, py, h };
		// the runs made two curves: first piece, last piece, the data point the second
		// starts at, then each curve's turn and length, the radius it had, how far the
		// center line moved, the margin its curves keep inside (more than TIGHT_MARGIN
		// for a sharp one), the data's inside edge's radius there (sharp ones; 0 for one
		// with a curve tighter than the road is wide in it) and 1 for one with a sharp
		// corner in it (kept as it is in the later width rounds, Options.sharp)
		List<double[]> runs = new ArrayList<double[]>();
		// the data's inside edges' radii at its points, left then right, as they're needed (dataInsideRadius)
		double[][] dataRadii = new double[2][n];
		Arrays.fill(dataRadii[0], Double.NaN);
		Arrays.fill(dataRadii[1], Double.NaN);
		// the sharp corners made two curves before (the width rounds' first fit): just there again
		if (keep != null)
			for (double[] k : keep)
			{
				int a = -1, b = -1;
				for (int i = 0; i < pieces; i++)
				{
					if (Math.abs(along[p.ends.get(i)] - k[0]) < 1e-6)
						a = i;
					if (Math.abs(along[p.ends.get(i + 1)] - k[1]) < 1e-6)
						b = i;
				}
				// (the curves needn't keep the margin again: the widths they're measured
				// against are a little off the first fit's; only not fold)
				double[] found = a >= 0 && b >= a && !inRun(runs, a) && !inRun(runs, b)
					? twoCurves(p, a, b, pose, x, y, wl, wr, along, n, edges, TIGHT_MARGIN, SHARP_MOVE) : null;
				if (found == null)
				{
					result.warnings.add(String.format(Locale.US,
						"%.0f m from the start: a corner whose inside edge was much tighter than the outline's couldn't be made two curves again: it's left as it is.", k[0]));
					continue;
				}
				double tightest = Double.POSITIVE_INFINITY;
				for (int i = a; i <= b; i++)
					if (!Double.isNaN(radius(p, i)))
						tightest = Math.min(tightest, radius(p, i));
				runs.add(new double[] { a, b, found[0], found[1], found[2], found[3], found[4], tightest, found[5], k[2], k[3], 1 });
			}
		// the pieces whose run couldn't be made two curves, with what to warn: only
		// when no run found after it, with it in, was (each piece is tried on its own
		// first, and one further along may grow back over it)
		List<Integer> unmade = new ArrayList<Integer>();
		List<String> unmadeWarnings = new ArrayList<String>();
		for (int i = 0; i < pieces; i++)
		{
			double radius = radius(p, i);
			if (Double.isNaN(radius) || inRun(runs, i))
				continue;
			boolean toLeft = p.arc[i] > 0;
			double inside = inside(toLeft ? wl : wr, p.ends.get(i), p.ends.get(i + 1), n);
			boolean folds = radius < inside;
			// (only in the width rounds' first fit: kept as they are in the later ones)
			double dataRadius = folds || edges == null || keep != null || radius - inside >= SHARP_BELOW ? Double.NaN
				: dataInsideRadius(x, y, toLeft ? wl : wr, toLeft, p.ends.get(i), p.ends.get(i + 1), n, edges, dataRadii[toLeft ? 0 : 1]);
			// (none where the outline isn't near the curve's inside edge, its radius there
			// infinite: nothing says the corner is tighter than the road there)
			boolean sharp = !folds && dataRadius < Double.POSITIVE_INFINITY && radius - inside < Math.min(SHARPER * dataRadius, SHARP_BELOW);
			if (!folds && !sharp)
				continue;
			double margin = folds ? TIGHT_MARGIN : Math.max(TIGHT_MARGIN, SHARP_KEEP * dataRadius);
			int a = i, b = i;
			boolean left = true;
			double[] found = null;
			// the runs this one grows into, put back if it can't be made two curves
			List<double[]> absorbed = new ArrayList<double[]>();
			// whether it has a sharp corner in it, grown into one or not
			boolean holdsSharp = sharp;
			double tightest = radius, insideThere = inside;
			while (true)
			{
				// the runs it has grown into made one with it
				for (int r = runs.size() - 1; r >= 0; r--)
				{
					double[] run = runs.get(r);
					if (run[0] <= b && a <= run[1])
					{
						a = Math.min(a, (int) run[0]);
						b = Math.max(b, (int) run[1]);
						tightest = Math.min(tightest, run[7]);
						margin = Math.max(margin, run[9]);
						if (run[10] > 0)
							dataRadius = Math.min(dataRadius, run[10]);
						folds |= run[10] == 0;
						holdsSharp |= run[11] > 0;
						absorbed.add(runs.remove(r));
					}
				}
				// a sharp one's curves keep their inside edges SHARP_KEEP of the data's
				// tightest inside edge's radius along the run at least, and no tighter
				// than the pieces' tightest
				if (!folds)
				{
					dataRadius = dataInsideRadius(x, y, toLeft ? wl : wr, toLeft, p.ends.get(a), p.ends.get(b + 1), n, edges, dataRadii[toLeft ? 0 : 1]);
					double pieceEdge = Double.POSITIVE_INFINITY;
					for (int k = a; k <= b; k++)
						if (!Double.isNaN(radius(p, k)) && p.arc[k] > 0 == toLeft)
							pieceEdge = Math.min(pieceEdge, radius(p, k) - inside(toLeft ? wl : wr, p.ends.get(k), p.ends.get(k + 1), n));
					margin = Math.max(TIGHT_MARGIN, Math.max(SHARP_KEEP * dataRadius, pieceEdge));
				}
				found = twoCurves(p, a, b, pose, x, y, wl, wr, along, n, edges, margin, folds ? TIGHT_MOVE : SHARP_MOVE);
				if (found != null)
					break;
				if (along[p.ends.get(b + 1)] - along[p.ends.get(a)] >= TIGHT_REACH)
					break;
				boolean canLeft = a > 0 && !contains(fixed, p.ends.get(a)), canRight = b + 1 < pieces && !contains(fixed, p.ends.get(b + 1));
				if (!canLeft && !canRight)
					break;
				if (left && canLeft || !canRight)
					a--;
				else
					b++;
				left = !left;
			}
			if (found == null)
			{
				runs.addAll(absorbed);
				unmade.add(i);
				if (folds)
					unmadeWarnings.add(String.format(Locale.US,
						"%.0f m from the start: a curve tighter than the road is wide (radius %.1f m, the inside half width %.1f m) couldn't be made wider"
							+ " without moving the center line more than %s m: its inside width is cut to its radius instead.",
						along[p.ends.get(i)], radius, insideThere, TIGHT_MOVE));
				else
					unmadeWarnings.add(String.format(Locale.US,
						"%.0f m from the start: a curve whose inside edge is much tighter than the outline's (radius %.1f m, the outline's %.1f m)"
							+ " couldn't be made wider without moving the center line more than %s m: it's left as it is.",
						along[p.ends.get(i)], radius - insideThere, dataRadius, SHARP_MOVE));
				continue;
			}
			runs.add(new double[] { a, b, found[0], found[1], found[2], found[3], found[4], tightest, found[5], margin, folds ? 0 : dataRadius, holdsSharp ? 1 : 0 });
		}
		for (int k = 0; k < unmade.size(); k++)
			if (!inRun(runs, unmade.get(k)))
				result.warnings.add(unmadeWarnings.get(k));
		if (runs.isEmpty())
			return null;
		runs.sort((r1, r2) -> Double.compare(r1[0], r2[0]));
		List<Integer> ends = new ArrayList<Integer>();
		List<double[]> made = new ArrayList<double[]>();
		int next = 0;
		for (double[] run : runs)
		{
			int a = (int) run[0], b = (int) run[1];
			for (; next < a; next++)
			{
				ends.add(p.ends.get(next));
				made.add(new double[] { p.length[next], p.arc[next], p.straight[next] ? 1 : 0, p.shape[next] });
			}
			// each curve cut where its edges need ends too, so they follow the edges' widths
			double[] joint = pose[a].clone();
			double[] d = move(run[4], run[3], Math.abs(run[3]) < 1e-12, Double.NaN, joint[2]);
			joint[0] += d[0];
			joint[1] += d[1];
			joint[2] += run[3];
			split(ends, made, p.ends.get(a), (int) run[2], run[3], run[4], widthEnds,
				widthCuts(pose[a], run[3], run[4], p.ends.get(a), (int) run[2], x, y, wl, wr, along, n, edges, widthTolerance), along);
			split(ends, made, (int) run[2], p.ends.get(b + 1), run[5], run[6], widthEnds,
				widthCuts(joint, run[5], run[6], (int) run[2], p.ends.get(b + 1), x, y, wl, wr, along, n, edges, widthTolerance), along);
			next = b + 1;
			double r1 = Math.abs(run[3]) < 1e-12 ? Double.POSITIVE_INFINITY : run[4] / Math.abs(run[3]),
				r2 = Math.abs(run[5]) < 1e-12 ? Double.POSITIVE_INFINITY : run[6] / Math.abs(run[5]);
			if (run[10] == 0)
				result.warnings.add(String.format(Locale.US,
					"%.0f m from the start: curves tighter than the road is wide (radius %.1f m): %d segment%s made two curves (radius %.1f and %.1f m),"
						+ " the center line moved up to %.2f m.",
					along[p.ends.get(a)], run[7], b - a + 1, b > a ? "s" : "", r1, r2, run[8]));
			else
				result.warnings.add(String.format(Locale.US,
					"%.0f m from the start: curves whose inside edge was much tighter than the outline's (the outline's %.1f m): %d segment%s made two curves"
						+ " (radius %.1f and %.1f m), the center line moved up to %.2f m.",
					along[p.ends.get(a)], run[10], b - a + 1, b > a ? "s" : "", r1, r2, run[8]));
			result.tightCurves++;
			result.roundedAlong.add(new double[] { along[p.ends.get(a)], along[p.ends.get(b + 1)] });
			// (one with a sharp corner in it kept, whether or not it grew into a curve
			// tighter than the road too: the later rounds find only those)
			if (run[11] > 0)
				result.sharpRuns.add(new double[] { along[p.ends.get(a)], along[p.ends.get(b + 1)], run[9], run[10] });
		}
		for (; next < pieces; next++)
		{
			ends.add(p.ends.get(next));
			made.add(new double[] { p.length[next], p.arc[next], p.straight[next] ? 1 : 0, p.shape[next] });
		}
		ends.add(p.ends.get(pieces));
		int count = made.size();
		double[] length = new double[count], arc = new double[count], shape = new double[count];
		boolean[] straight = new boolean[count];
		for (int i = 0; i < count; i++)
		{
			double[] piece = made.get(i);
			length[i] = piece[0];
			arc[i] = piece[1];
			straight[i] = piece[2] != 0;
			shape[i] = piece[3];
		}
		return new Pieces(ends, length, arc, straight, shape);
	}

	/**
	 * Where a curve made (roundTightCurves) needs segment ends for its edges,
	 * straight from one end's widths to the next's, to stay within a tolerance of
	 * the widths measured to the edges along it (every half metre, as measureWidths
	 * measures them): each at the data point as far along the data's as it is along
	 * the curve, a metre (MIN_BREAK) from the others and the curve's ends at least.
	 *
	 * @param start where the curve starts: x, y, heading (rad)
	 * @param turn its turn, rad
	 * @param length its length, m
	 * @param from the data point it starts at
	 * @param to the one the next piece starts at
	 * @param x the data's points' x
	 * @param y their y
	 * @param wl their left half widths
	 * @param wr their right ones
	 * @param along their distances
	 * @param n the points in the lap
	 * @param edges the outline, null for none
	 * @param tolerance the tolerance, m
	 * @return the data points, in order; none without an outline
	 */
	private static int[] widthCuts(double[] start, double turn, double length, int from, int to, double[] x, double[] y, double[] wl, double[] wr,
		double[] along, int n, Edges edges, double tolerance)
	{
		if (edges == null || !(tolerance < 1e6) || to - from < 2)
			return new int[0];
		int steps = Math.max(1, (int) Math.ceil(length / 0.5));
		boolean bends = Math.abs(turn) > 1e-12;
		double[][] w = new double[steps + 1][2];
		double[] at = start.clone();
		for (int k = 0; k <= steps; k++)
		{
			if (k > 0)
			{
				double[] d = move(length / steps, turn / steps, !bends, Double.NaN, at[2]);
				at[0] += d[0];
				at[1] += d[1];
				at[2] += turn / steps;
			}
			double off = Double.MAX_VALUE;
			int nearest = from;
			for (int q = from - 1; q <= to; q++)
			{
				int q0 = ((q % n) + n) % n, q1 = (q0 + 1) % n;
				double dist = java.awt.geom.Line2D.ptSegDist(x[q0], y[q0], x[q1], y[q1], at[0], at[1]);
				if (dist < off)
				{
					off = dist;
					nearest = q0;
				}
			}
			w[k][0] = measure(edges, at, true, wl[nearest]);
			w[k][1] = measure(edges, at, false, wr[nearest]);
		}
		List<Integer> cuts = new ArrayList<Integer>();
		int j0 = 0, last = from;
		for (int j1 = 2; j1 <= steps; j1++)
		{
			boolean fits = true;
			for (int side = 0; side < 2 && fits; side++)
			{
				double a = w[j0][side], b = w[j1][side];
				if (Double.isNaN(a) || Double.isNaN(b))
					continue;
				for (int k = j0 + 1; k < j1 && fits; k++)
					fits = Double.isNaN(w[k][side]) || Math.abs(a + (b - a) * (k - j0) / (j1 - j0) - w[k][side]) <= tolerance;
			}
			if (fits)
				continue;
			// the data point as far along the data's as the sample is along the curve
			double target = along[from] + (along[to] - along[from]) * (j1 - 1) / steps;
			int best = -1;
			for (int q = last + 1; q < to; q++)
				if (best < 0 || Math.abs(along[q] - target) < Math.abs(along[best] - target))
					best = q;
			if (best > last && along[best] - along[last] >= MIN_BREAK && along[to] - along[best] >= MIN_BREAK)
			{
				cuts.add(best);
				last = best;
			}
			j0 = j1 - 1;
		}
		int[] out = new int[cuts.size()];
		for (int i = 0; i < out.length; i++)
			out[i] = cuts.get(i);
		return out;
	}

	/**
	 * Adds a curve made (roundTightCurves), in pieces where segments must end inside
	 * it, so the edges follow the measured widths there: each its share of the
	 * curve's turn and length, as far along the data's as it is. The ends the widths
	 * ask for (fitWidths) are all kept; the curve's own (widthCuts) only a metre
	 * (MIN_BREAK) from them at least, as any break is, so none makes a piece shorter
	 * than that, or one with no length where it's one of the widths' ends too.
	 *
	 * @param ends the pieces' first data points, added to
	 * @param made the pieces (length, turn, 1 for a straight, shape), added to
	 * @param from the data point the curve starts at
	 * @param to the one the next piece starts at
	 * @param turn the curve's turn, rad
	 * @param length its length, m
	 * @param must the data points segments must end at (the widths' ends)
	 * @param more the ones the curve's edges need too (widthCuts)
	 * @param along the data's points' distances
	 */
	static void split(List<Integer> ends, List<double[]> made, int from, int to, double turn, double length, int[] must, int[] more, double[] along)
	{
		java.util.TreeSet<Integer> cuts = new java.util.TreeSet<Integer>();
		for (int k : must)
			if (k > from && k < to)
				cuts.add(k);
		for (int k : more)
		{
			Integer before = cuts.floor(k), after = cuts.ceiling(k);
			if (k > from && k < to && (before == null || along[k] - along[before] >= MIN_BREAK) && (after == null || along[after] - along[k] >= MIN_BREAK))
				cuts.add(k);
		}
		cuts.add(to);
		double total = along[to] - along[from];
		int start = from;
		for (int k : cuts)
		{
			double share = total > 0 ? (along[k] - along[start]) / total : 1;
			ends.add(start);
			made.add(new double[] { length * share, turn * share, Math.abs(turn) < 1e-12 ? 1 : 0, Double.NaN });
			start = k;
		}
	}

	/** @return whether a piece is in one of the runs (roundTightCurves) */
	private static boolean inRun(List<double[]> runs, int i)
	{
		for (double[] run : runs)
			if (run[0] <= i && i <= run[1])
				return true;
		return false;
	}

	private static boolean contains(int[] values, int value)
	{
		for (int v : values)
			if (v == value)
				return true;
		return false;
	}

	/** @return a piece's smallest radius, NaN for a straight */
	private static double radius(Pieces p, int i)
	{
		if (p.straight[i] || Math.abs(p.arc[i]) < 1e-12)
			return Double.NaN;
		if (Double.isNaN(p.shape[i]))
			return p.length[i] / Math.abs(p.arc[i]);
		double[] radii = Spiral.radii(p.length[i], p.arc[i], p.shape[i], STEP_LENGTH);
		return Math.min(radii[0], radii[1]);
	}

	/**
	 * How tightly the outline's inside edge turns from one of the data's points to
	 * another (roundTightCurves): its radius at each point's edge (the half width out
	 * square to the data's center line; with an outline the data's half widths are
	 * to it), the tightest.
	 *
	 * @param x the data's points' x
	 * @param y their y
	 * @param w their half widths on that side
	 * @param left whether it's the left side
	 * @param from the first point
	 * @param to the last (past n, round the lap)
	 * @param n the points in the lap
	 * @param edges the outline
	 * @param known the radii found at the points so far (NaN where not yet), added to
	 * @return the radius, m: infinite for none
	 */
	private static double dataInsideRadius(double[] x, double[] y, double[] w, boolean left, int from, int to, int n, Edges edges, double[] known)
	{
		double least = Double.POSITIVE_INFINITY;
		for (int k = from; k <= to; k++)
		{
			int q = k % n;
			if (!Double.isNaN(known[q]))
			{
				least = Math.min(least, known[q]);
				continue;
			}
			double heading = Math.atan2(y[(q + 1) % n] - y[(q + n - 1) % n], x[(q + 1) % n] - x[(q + n - 1) % n]);
			double nx = left ? -Math.sin(heading) : Math.sin(heading), ny = left ? Math.cos(heading) : -Math.cos(heading);
			double r = edges.radius(x[q] + w[q] * nx, y[q] + w[q] * ny, WIDTH_REACH);
			known[q] = Double.isNaN(r) ? Double.POSITIVE_INFINITY : r;
			if (r < least)
				least = r;
		}
		return least;
	}

	/** @return the widest the data's half width (on the inside) is from one point to another */
	private static double inside(double[] half, int from, int to, int n)
	{
		double most = 0;
		for (int k = from; k <= to; k++)
			most = Math.max(most, half[k % n]);
		return most;
	}

	/** how many times the lengths are nudged at most so that the track closes */
	private static final int	CLOSE_PASSES	= 8;
	/** a track whose end is this near its start is closed, m */
	private static final double	CLOSED			= 1e-6;
	/** and one whose end is further from it than this is said not to be, m */
	private static final double	OPEN			= 0.01;
	/** the straights and arcs alone close it when none changes more than this much of its length */
	private static final double	CLOSE_CHANGE	= 0.01;

	/**
	 * The pieces' lengths nudged so that the track closes. Its end is linear in a
	 * straight's length and an arc's, and nearly in a spiral's (the game's steps in it
	 * change with its length): what the spirals leave open goes into the straights and arcs.
	 *
	 * @param length the pieces' lengths, m, changed
	 * @param arc their turns, rad: positive to the left
	 * @param straight whether each is a straight
	 * @param shape their end radii over their start radii, NaN for a straight or an arc
	 * @param startHeading the heading the first starts with, rad
	 * @return how far the track's end still is from its start, m
	 */
	static double close(double[] length, double[] arc, boolean[] straight, double[] shape, double startHeading)
	{
		int pieces = length.length;
		double[] ux = new double[pieces], uy = new double[pieces];
		for (int pass = 0;; pass++)
		{
			double ex = 0, ey = 0, h = startHeading;
			for (int i = 0; i < pieces; i++)
			{
				double[] end = move(length[i], arc[i], straight[i], shape[i], h);
				ex += end[0];
				ey += end[1];
				ux[i] = end[0] / length[i];
				uy[i] = end[1] / length[i];
				h += arc[i];
			}
			double open = Math.hypot(ex, ey);
			if (open < CLOSED || pass == CLOSE_PASSES)
				return open;
			// (all of them when the straights and arcs can't: hardly any, or all one way)
			if ((pass == 0 || !nudge(length, ux, uy, shape, ex, ey, false)) && !nudge(length, ux, uy, shape, ex, ey, true))
				return open;
		}
	}

	/**
	 * The pieces' lengths changed so that the track closes, each as little (of its
	 * length) as can be: the least sum of (d / length)^2 with the ends moved by d (ux, uy).
	 *
	 * @param length the pieces' lengths, m, changed
	 * @param ux how far along x each one's end moves for each m of its length
	 * @param uy and along y
	 * @param shape their shapes, NaN for a straight or an arc
	 * @param ex how far the track's end is from its start along x, m
	 * @param ey and along y
	 * @param spirals whether the spirals' lengths are changed too
	 * @return whether they were changed (without the spirals: not if it takes much)
	 */
	private static boolean nudge(double[] length, double[] ux, double[] uy, double[] shape, double ex, double ey, boolean spirals)
	{
		double a11 = 0, a12 = 0, a22 = 0;
		for (int i = 0; i < length.length; i++)
		{
			if (!spirals && !Double.isNaN(shape[i]))
				continue;
			double w = length[i] * length[i];
			a11 += w * ux[i] * ux[i];
			a12 += w * ux[i] * uy[i];
			a22 += w * uy[i] * uy[i];
		}
		double det = a11 * a22 - a12 * a12;
		if (!(Math.abs(det) > 1e-12))
			return false;
		double lx = (-a22 * ex + a12 * ey) / det;
		double ly = (a12 * ex - a11 * ey) / det;
		double[] changed = length.clone();
		for (int i = 0; i < length.length; i++)
		{
			if (!spirals && !Double.isNaN(shape[i]))
				continue;
			double d = length[i] * length[i] * (ux[i] * lx + uy[i] * ly);
			if (!spirals && Math.abs(d) > CLOSE_CHANGE * length[i])
				return false;
			changed[i] += d;
		}
		System.arraycopy(changed, 0, length, 0, length.length);
		return true;
	}

	/** @return where a piece starting with heading h ends, from where it starts */
	private static double[] move(double length, double arc, boolean straight, double shape, double h)
	{
		if (straight || Math.abs(arc) < 1e-12)
			return new double[] { length * Math.cos(h), length * Math.sin(h) };
		if (!Double.isNaN(shape))
		{
			double[] radii = Spiral.radii(length, arc, shape, STEP_LENGTH);
			double[][] e = Spiral.walk(radii[0], radii[1], arc, STEP_LENGTH, 0, 0, h, new double[0]);
			return new double[] { e[0][0], e[0][1] };
		}
		return new double[] { length * (Math.sin(h + arc) - Math.sin(h)) / arc, length * (Math.cos(h) - Math.cos(h + arc)) / arc };
	}

	/**
	 * The two curves (a biarc, its tangents equally long) from where piece a starts
	 * to where piece b ends, the same place and heading at both, when each one's
	 * radius is margin more than its inside half width at least (measured square to
	 * it, to the edges when there are, else the data's at the nearest point) and the
	 * center line is no more than most off the data's.
	 *
	 * @param margin how much more than its inside half width each curve's radius is at least, m
	 * @param most how far the center line may be off the data's, m
	 * @return the data point the second starts at, the first's turn and length, the
	 *         second's, and how far the center line is off the data's at most, m;
	 *         null when there's no such pair
	 */
	private static double[] twoCurves(Pieces p, int a, int b, double[][] pose, double[] x, double[] y, double[] wl, double[] wr, double[] along, int n,
		Edges edges, double margin, double most)
	{
		double[] s = pose[a], e = pose[b + 1];
		double turn = 0;
		for (int i = a; i <= b; i++)
			turn += p.arc[i];
		double tax = Math.cos(s[2]), tay = Math.sin(s[2]), tbx = Math.cos(e[2]), tby = Math.sin(e[2]);
		double vx = e[0] - s[0], vy = e[1] - s[1], tx = tax + tbx, ty = tay + tby, vt = vx * tx + vy * ty, vv = vx * vx + vy * vy;
		double tt = 2 * (1 - (tax * tbx + tay * tby));
		double d = tt < 1e-9 ? vv / (4 * (vx * tbx + vy * tby)) : (-vt + Math.sqrt(vt * vt + tt * vv)) / tt;
		if (!(d > 0) || Double.isInfinite(d))
			return null;
		double jx = (s[0] + d * tax + e[0] - d * tbx) / 2, jy = (s[1] + d * tay + e[1] - d * tby) / 2;
		double[] first = arcThrough(s[0], s[1], s[2], jx, jy);
		double turn1 = first[0], turn2 = turn - turn1;
		double[] second = arcThrough(jx, jy, s[2] + turn1, e[0], e[1]);
		// the second's turn as the turns add up must be the one that gets there
		if (Math.abs(second[0] - turn2) > 1e-4)
			return null;
		// the data point the second starts at: as far along the data's as the joint is along the pair
		int from = p.ends.get(a), to = p.ends.get(b + 1);
		double target = along[from] + (along[to] - along[from]) * first[1] / (first[1] + second[1]);
		int joint = -1;
		for (int k = from + 1; k < to; k++)
			if (joint < 0 || Math.abs(along[k] - target) < Math.abs(along[joint] - target))
				joint = k;
		if (joint < 0)
			return null;
		// each curve no tighter than its inside half width and the margin, and no
		// further off the data's than TIGHT_MOVE
		double[][] curves = { { turn1, first[1] }, { turn2, second[1] } };
		double moved = 0, cx = s[0], cy = s[1], ch = s[2];
		for (double[] c : curves)
		{
			boolean bends = Math.abs(c[0]) > 1e-12, left = c[0] > 0;
			double widest = 0;
			int steps = Math.max(1, (int) Math.ceil(c[1] / 0.5));
			for (int k = 0; k <= steps; k++)
			{
				if (k > 0)
				{
					double[] m = move(c[1] / steps, c[0] / steps, !bends, Double.NaN, ch);
					cx += m[0];
					cy += m[1];
					ch += c[0] / steps;
				}
				double off = Double.MAX_VALUE;
				int nearest = from;
				for (int q = from - 1; q <= to; q++)
				{
					int q0 = ((q % n) + n) % n, q1 = (q0 + 1) % n;
					double dist = java.awt.geom.Line2D.ptSegDist(x[q0], y[q0], x[q1], y[q1], cx, cy);
					if (dist < off)
					{
						off = dist;
						nearest = q0;
					}
				}
				moved = Math.max(moved, off);
				if (moved > most)
					return null;
				if (bends)
				{
					double data = (left ? wl : wr)[nearest];
					double half = edges == null ? Double.NaN
						: edges.edge(cx, cy, left ? -Math.sin(ch) : Math.sin(ch), left ? Math.cos(ch) : -Math.cos(ch), data + WIDTH_REACH);
					widest = Math.max(widest, Double.isNaN(half) ? data : half);
				}
			}
			if (bends && c[1] / Math.abs(c[0]) < widest + margin)
				return null;
		}
		return new double[] { joint, turn1, first[1], turn2, second[1], moved };
	}

	/** @return the turn (rad, left +) and length of the arc from (x, y) heading h through (qx, qy) */
	private static double[] arcThrough(double x, double y, double h, double qx, double qy)
	{
		double tx = Math.cos(h), ty = Math.sin(h), dx = qx - x, dy = qy - y;
		double across = -ty * dx + tx * dy, chord = Math.hypot(dx, dy);
		if (Math.abs(across) < 1e-9 * Math.max(1, chord))
			return new double[] { 0, chord };
		double r = chord * chord / (2 * across);
		double angle = 2 * Math.asin(Math.min(1, chord / (2 * Math.abs(r))));
		if (dx * tx + dy * ty < 0)
			angle = 2 * Math.PI - angle;
		return new double[] { Math.signum(r) * angle, Math.abs(r) * angle };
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
			// room for a curb inside it (a spiral's at its start and at its end)
			double most = Math.max(0.5, curve.getRadiusStart() - 1.0);
			double mostEnd = Math.max(0.5, curve.getValidRadiusEnd() - 1.0);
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
			if (end > mostEnd)
			{
				result.warnings.add(String.format(Locale.US, "%s: its inside half width, %.2f m at its end, was made %.2f m to stay inside its radius.",
					curve.getName(), end, mostEnd));
				if (right) curve.setWidthEndRight(mostEnd); else curve.setWidthEndLeft(mostEnd);
				if (i == segments.size() - 1)
				{
					if (right) segments.get(0).setWidthStartRight(mostEnd); else segments.get(0).setWidthStartLeft(mostEnd);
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
		// TORCS makes any barrier but a fence a wall: a fence has no width; CSR, an
		// invisible barrier, which trackgen's terrain still meets (BarrierSides.gapStyle)
		String none = trackContext.getGameType().otherBarrierStylesAreWalls() ? "fence" : utils.circuit.BarrierSides.gapStyle(trackContext);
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
	 *
	 * @param profiles values from this index on are heights: within their tolerance of
	 *            the profile a segment gives them (the spline through its ends with the
	 *            data's slopes there, as the segments' profile tangents have them), not
	 *            the straight line between its ends
	 */
	private static List<Integer> split(double[] heading, double[] headingTol, double[][] values, double[] tolerances, int profiles, int n, int[] fixed, int[] preferred,
		double[] along, Options options)
	{
		boolean[] end = new boolean[n + 1];
		end[0] = end[n] = true;
		// a closed track: start with the start and the point halfway (on a preferred
		// end when one is near), and the ends asked for
		end[snap(n / 2, 0, n, preferred, along, options.snapDistance)] = true;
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
				double e = Math.abs(heading[k] - (heading[a] + (heading[b] - heading[a]) * t)) / headingTol[k];
				for (int v = 0; v < values.length; v++)
				{
					double[] w = values[v];
					double expected = v >= profiles ? profile(w, a, b, k, along, n) : w[a % n] + (w[b % n] - w[a % n]) * t;
					e = Math.max(e, Math.abs(w[k % n] - expected) / tolerances[v]);
				}
				if (e > worst)
				{
					worst = e;
					at = k;
				}
			}
			if (at >= 0)
			{
				// on a preferred end (where a kerb ends, say) when one is near
				at = snap(at, a, b, preferred, along, options.snapDistance);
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
	 * @return the height at sample k a segment from sample a to b gives an edge: the
	 *         cubic through its ends' heights with the data's slopes there (as the
	 *         fit sets its profile tangents)
	 */
	private static double profile(double[] z, int a, int b, int k, double[] along, int n)
	{
		double l = along[b] - along[a];
		if (l <= 0)
			return z[a % n];
		double t = (along[k] - along[a]) / l, t2 = t * t, t3 = t2 * t;
		double m0 = dataSlope(z, a, along, n), m1 = dataSlope(z, b, along, n);
		return (2 * t3 - 3 * t2 + 1) * z[a % n] + (t3 - 2 * t2 + t) * l * m0 + (-2 * t3 + 3 * t2) * z[b % n] + (t3 - t2) * l * m1;
	}

	/** @return an edge's slope at sample k, m/m: its neighbours' difference, as the fit's profile tangents */
	private static double dataSlope(double[] z, int k, double[] along, int n)
	{
		k %= n;
		double across = along[k + 1] - along[k] + (k > 0 ? along[k] - along[k - 1] : along[n] - along[n - 1]);
		return (z[(k + 1) % n] - z[(k + n - 1) % n]) / across;
	}

	/**
	 * @return the preferred end inside a to b (exclusive) nearest k, when one is
	 *         within reach of it along the line, else k
	 */
	private static int snap(int k, int a, int b, int[] preferred, double[] along, double reach)
	{
		int best = k;
		double nearest = reach;
		for (int p : preferred)
			if (p > a && p < b && Math.abs(along[p] - along[k]) <= nearest)
			{
				nearest = Math.abs(along[p] - along[k]);
				best = p;
			}
		return best;
	}

	/** @return the values more than MIN_BREAK from all of others (sorted), or null for none */
	private static double[] awayFrom(double[] values, double[] others)
	{
		if (values == null)
			return null;
		List<Double> kept = new ArrayList<Double>();
		for (double v : values)
		{
			int i = Arrays.binarySearch(others, v);
			if (i < 0)
				i = -i - 1;
			if ((i == others.length || others[i] - v >= MIN_BREAK) && (i == 0 || v - others[i - 1] >= MIN_BREAK))
				kept.add(v);
		}
		double[] out = new double[kept.size()];
		for (int i = 0; i < out.length; i++)
			out[i] = kept.get(i);
		return out;
	}

	/** @return both, either of which may be null */
	private static double[] concat(double[] a, double[] b)
	{
		if (a == null)
			return b;
		if (b == null)
			return a;
		double[] out = Arrays.copyOf(a, a.length + b.length);
		System.arraycopy(b, 0, out, a.length, b.length);
		return out;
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

	/**
	 * A Gaussian smoothing of a closed sequence.
	 *
	 * @param along how far along the lap each value is (and, last, the lap's length), m
	 * @param sigma the Gaussian's sigma, m
	 * @return the values smoothed round the lap by how far apart they are (they needn't
	 *         be evenly apart)
	 */
	private static double[] smoothAlong(double[] v, double[] along, double sigma)
	{
		int n = v.length;
		double total = along[n], reach = 3 * sigma;
		double[] out = new double[n];
		for (int k = 0; k < n; k++)
		{
			double acc = 0, sum = 0;
			for (int dir = -1; dir <= 1; dir += 2)
				for (int i = dir == -1 ? 0 : 1; i < n; i++)
				{
					int j = ((k + dir * i) % n + n) % n;
					double d = dir * (along[j] - along[k]);
					if (d < 0)
						d += total;
					if (d > reach)
						break;
					double w = Math.exp(-0.5 * d * d / (sigma * sigma));
					acc += w * v[j];
					sum += w;
				}
			out[k] = acc / sum;
		}
		return out;
	}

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

	/**
	 * @return what a segment's profile tangents are times its slopes: the game takes
	 *         them as % of its length worked out from its arc and radii
	 *         (Segment.getFormulaLength), which a spiral isn't built as long as
	 *         (Spiral.length); 1 for a straight or an arc
	 */
	static double tangentScale(Segment segment)
	{
		if (!(segment instanceof Curve))
			return 1;
		Curve curve = (Curve) segment;
		double rs = curve.getRadiusStart(), re = curve.getValidRadiusEnd(), arc = curve.getArcRad();
		if (rs == re || !(arc > 0))
			return 1;
		return Spiral.length(rs, re, arc, STEP_LENGTH) / (arc * (rs + re) / 2);
	}

	/**
	 * A curve as the game builds it (track4.cpp; Curve.calcShape): in steps as long
	 * as each other, each an arc, the radius changing by as much from one to the next
	 * between the start radius and the end radius. A spiral's steps turn by
	 * different amounts; an arc's (the radii the same) by the same. A spiral of one
	 * step is taken here as the arc of its start radius turning its arc; the game
	 * builds it as that radius's arc as long as the radii's mean times its arc,
	 * which turns more or less, so the fit writes it as an arc (curve).
	 */
	static final class Spiral
	{
		private Spiral()
		{
		}

		/** the steps the game builds a curve of these radii turning this much (rad) in */
		static int steps(double rs, double re, double arc, double stepLength)
		{
			double formula = Math.abs(arc) * (rs + re) / 2;
			return stepLength > 0 ? (int) Math.max(1, Math.floor(formula / stepLength) + 1) : 1;
		}

		static double radius(double rs, double re, int steps, int step)
		{
			return steps == 1 ? rs : rs + step * (re - rs) / (steps - 1);
		}

		private static double inverseSum(double rs, double re, int steps)
		{
			double sum = 0;
			for (int i = 0; i < steps; i++)
				sum += 1 / radius(rs, re, steps, i);
			return sum;
		}

		/** how long a curve of these radii turning this much is as the game builds it, m */
		static double length(double rs, double re, double arc, double stepLength)
		{
			int steps = steps(rs, re, arc, stepLength);
			return steps * Math.abs(arc) / inverseSum(rs, re, steps);
		}

		/** how much (rad, positive) a curve of these radii this long turns */
		static double arc(double length, double rs, double re, double stepLength)
		{
			double arc = 2 * length / (rs + re);
			for (int k = 0; k < 8; k++)
			{
				int steps = steps(rs, re, arc, stepLength);
				double next = length * inverseSum(rs, re, steps) / steps;
				boolean same = Math.abs(next - arc) < 1e-13;
				arc = next;
				if (same)
					break;
			}
			return arc;
		}

		/**
		 * how close (of its length) a spiral's radii may come to where the game builds it
		 * in a step more or less: closer, what a track file rounds off could tip it over
		 */
		private static final double	STEP_EDGE	= 1e-5;

		/**
		 * The radii of a curve this long, as the game builds it, turning this much whose
		 * end radius is shape times its start radius. The curve's length is in proportion
		 * to its radii for a number of steps, but jumps where the radii make one more of
		 * them: some lengths no radii of that shape have. For those the shape that comes
		 * nearest to it, its radii as near that jump as they may be.
		 *
		 * @return the start and the end radius, m
		 */
		static double[] radii(double length, double arc, double shape, double stepLength)
		{
			double mean = length / Math.abs(arc);
			if (Math.abs(shape - 1) < 1e-9 || !(stepLength > 0))
				return new double[] { mean, mean * shape };
			// (the length by the radii's mean, that the steps are counted from, is this long
			// or a little longer: this many steps at least)
			int least = 1;
			while (least * stepLength * (1 - STEP_EDGE) <= length * formulaRatio(shape, least))
				least++;
			// that many steps, when the radii that make it this long do make that many
			if (least == 1 || length * formulaRatio(shape, least) >= (least - 1) * stepLength * (1 + STEP_EDGE))
			{
				double rs = mean * inverseSum(1, shape, least) / least;
				return new double[] { rs, rs * shape };
			}
			// else between two numbers of steps: just short of the jump with the radii nearer
			// each other, or just past it with them further apart, whichever changes less
			double[] best = { mean, mean };
			double change = Double.POSITIVE_INFINITY;
			for (int steps = least - 1; steps <= least; steps++)
			{
				double formula = (least - 1) * stepLength * (steps < least ? 1 - STEP_EDGE : 1 + STEP_EDGE), ratio = formula / length;
				if (ratio < 1)
					continue;
				// the shape, as a power of the one asked for (0: an arc), whose radii do it
				double from = 0, to = 1;
				while (formulaRatio(Math.pow(shape, to), steps) < ratio && to < 1e6)
					to *= 2;
				for (int k = 0; k < 60; k++)
				{
					double power = (from + to) / 2;
					if (formulaRatio(Math.pow(shape, power), steps) < ratio)
						from = power;
					else
						to = power;
				}
				double power = (from + to) / 2;
				if (Math.abs(power - 1) >= change)
					continue;
				change = Math.abs(power - 1);
				double end = Math.pow(shape, power), rs = 2 * formula / (Math.abs(arc) * (1 + end));
				best = new double[] { rs, rs * end };
			}
			return best;
		}

		/** the length by its radii's mean (what the game counts its steps from) of a curve in this many steps, over its length */
		private static double formulaRatio(double shape, int steps)
		{
			return (1 + shape) / 2 * inverseSum(1, shape, steps) / steps;
		}

		/**
		 * @param arc how much it turns, rad: positive to the left
		 * @param fractions how far along it, as fractions of its length (in order)
		 * @return x, y and the heading at each fraction, and at the end last
		 */
		static double[][] walk(double rs, double re, double arc, double stepLength, double x, double y, double h, double[] fractions)
		{
			int steps = steps(rs, re, arc, stepLength);
			double sign = Math.signum(arc);
			double step = Math.abs(arc) / inverseSum(rs, re, steps), total = steps * step, done = 0;
			double[][] out = new double[fractions.length + 1][];
			int f = 0;
			for (int i = 0; i < steps; i++)
			{
				double r = radius(rs, re, steps, i);
				double cx = x - sign * r * Math.sin(h), cy = y + sign * r * Math.cos(h);
				for (; f < fractions.length && (fractions[f] * total <= done + step || i == steps - 1); f++)
				{
					double a = h + sign * (fractions[f] * total - done) / r;
					out[f] = new double[] { cx + sign * r * Math.sin(a), cy - sign * r * Math.cos(a), a };
				}
				h += sign * step / r;
				x = cx + sign * r * Math.sin(h);
				y = cy - sign * r * Math.cos(h);
				done += step;
			}
			out[fractions.length] = new double[] { x, y, h };
			return out;
		}
	}

	/**
	 * Makes corners spirals (Options.spirals): each run of three or more arcs turning
	 * the same way (no straight, nor an end that must or should be, between them)
	 * becomes a spiral in, an arc and a spiral out, ending on samples, where with
	 * the data's widths at their ends the road's edges stay within spiralTolerance
	 * of the data's, the edges' heights within heightTolerance of it, and the corner
	 * starts and ends where and as the arcs do. A plain arc in the middle comes
	 * first (a hairpin's sides then all point at its center); else its radius may
	 * change too. Least squares on the four radii, at each pair of places the arc
	 * could start and end.
	 */
	private static final class Spirals
	{
		/** the weight of where and how the corner ends, against the edges' places */
		private static final double	END_WEIGHT	= 100;
		/** how near where and how the arcs end the spirals must end, m and rad */
		private static final double	END_REACH	= 0.001, END_TURN = 1e-6;
		/** how many times the tolerance a corner's edges are off on the coarse grid for it not to be tried closer */
		private static final double	HOPELESS	= 3;
		/** how far a corner must overlap a zipped stretch to count as zipped, m */
		private static final double	OVERLAP		= 2;
		/** of a corner that can't be one, the places it may be split into two at, at most */
		private static final int	SPLITS		= 3;
		/** the fewest of the steps the game builds them in that a spiral has */
		private static final int	MIN_STEPS	= 2;

		private final double[]		x, y, heading, wl, wr, zl, zr, along;
		private final int			n;
		private final Options		options;
		private final boolean		heights;
		/** the samples a segment must or should end at */
		private final boolean[]		keep;
		int							corners;
		/** only a spiral in, an arc and a spiral out, within zippedTolerance (Zipped.SPIRAL_STEPS) */
		boolean						plainOnly;

		private double tolerance()
		{
			return plainOnly ? options.zippedTolerance : options.spiralTolerance;
		}

		/** as Result.zippedFits */
		final List<double[]>		fits	= new ArrayList<double[]>();
		List<Integer>				ends;
		double[]					length, arc, shape;
		boolean[]					straight;

		Spirals(double[] x, double[] y, double[] heading, double[] wl, double[] wr, double[] zl, double[] zr, double[] along, int n,
				int[] fixed, int[] preferred, Options options, boolean heights)
		{
			this.x = x;
			this.y = y;
			this.heading = heading;
			this.wl = wl;
			this.wr = wr;
			this.zl = zl;
			this.zr = zr;
			this.along = along;
			this.n = n;
			this.options = options;
			this.heights = heights;
			keep = new boolean[n + 1];
			for (int k : fixed)
				keep[k] = true;
			for (int k : preferred)
				keep[k] = true;
		}

		/** A corner's spirals: where the arc starts and ends (samples) and the four radii. */
		private static final class Fit
		{
			int		a, e1, e2, b;
			double[]	radii;
			/** a zipped corner fitted again as arcs (Options.zippedCorners): their radii, and where they end, samples */
			double[]	arcs;
			int[]		at;
			double	worst	= Double.POSITIVE_INFINITY;
			boolean	ok;
		}

		/** @return whether a corner from a to b, m along the data, is in any of Options.noSpirals */
		private boolean barred(double a, double b)
		{
			return options.zippedCorners != Zipped.AS_FITTED && zipped(a, b);
		}

		/**
		 * @return whether a corner from a to b, m along the data, is zipped: overlaps one
		 *         of Options.zipped by more than OVERLAP (not only touching its end)
		 */
		private boolean zipped(double a, double b)
		{
			double[] pairs = options.zipped;
			if (pairs == null)
				return false;
			double lap = along[n];
			for (int k = 0; k + 1 < pairs.length; k += 2)
			{
				double from = pairs[k], to = pairs[k + 1];
				if (from <= to ? Math.min(b, to) - Math.max(a, from) > OVERLAP
					: Math.min(b, to) - a > OVERLAP || b - Math.max(a, from) > OVERLAP || Math.min(b, to + lap) - Math.max(a, from) > OVERLAP)
					return true;
			}
			return false;
		}

		void run(List<Integer> oldEnds, double[] oldLength, double[] oldArc, boolean[] oldStraight, double startHeading)
		{
			int pieces = oldLength.length;
			double[] ex = new double[pieces + 1], ey = new double[pieces + 1], eh = new double[pieces + 1];
			TrackFitter.ends(oldArc, oldLength, x[0], y[0], startHeading, ex, ey, eh);
			// the runs of arcs, each fitted on its own (at once, on the processors there are)
			List<int[]> runs = new ArrayList<int[]>();
			for (int i = 0; i < pieces;)
			{
				int j = i;
				if (!oldStraight[i])
					while (j + 1 < pieces && !oldStraight[j + 1] && Math.signum(oldArc[j + 1]) == Math.signum(oldArc[i]) && !keep[oldEnds.get(j + 1)])
						j++;
				runs.add(new int[] { i, j });
				i = j + 1;
			}
			@SuppressWarnings("unchecked")
			List<Fit>[] fitted = new List[runs.size()];
			java.util.stream.IntStream.range(0, runs.size()).parallel().forEach(r -> {
				int i = runs.get(r)[0], j = runs.get(r)[1];
				fitted[r] = j - i >= 2 && !barred(along[oldEnds.get(i)], along[oldEnds.get(j + 1)])
					? corners(i, j, oldEnds, oldLength, oldArc, ex, ey, eh) : null;
			});
			List<Integer> e = new ArrayList<Integer>();
			List<double[]> p = new ArrayList<double[]>();
			e.add(oldEnds.get(0));
			for (int r = 0; r < runs.size(); r++)
			{
				int i = runs.get(r)[0], j = runs.get(r)[1];
				List<Fit> fits = fitted[r];
				if (fits != null)
				{
					double sign = Math.signum(oldArc[i]);
					for (Fit fit : fits)
					{
						int[] at = { fit.a, fit.e1, fit.e2, fit.b };
						for (int k = 0; k < 3; k++)
						{
							double l = along[at[k + 1]] - along[at[k]], rs = fit.radii[k], re = fit.radii[k + 1];
							double turn = sign * Spiral.arc(l, rs, re, STEP_LENGTH);
							double q = Math.abs(re / rs - 1) < 1e-6 ? Double.NaN : re / rs;
							p.add(new double[] { l, turn, 0, q });
							e.add(at[k + 1]);
						}
						corners++;
					}
				}
				else
					for (int k = i; k <= j; k++)
					{
						p.add(new double[] { oldLength[k], oldArc[k], oldStraight[k] ? 1 : 0, Double.NaN });
						e.add(oldEnds.get(k + 1));
					}
			}
			ends = e;
			length = new double[p.size()];
			arc = new double[p.size()];
			shape = new double[p.size()];
			straight = new boolean[p.size()];
			for (int k = 0; k < p.size(); k++)
			{
				length[k] = p.get(k)[0];
				arc[k] = p.get(k)[1];
				straight[k] = p.get(k)[2] != 0;
				shape[k] = p.get(k)[3];
			}
		}

		/**
		 * Options.oneCentre: each corner (a run of arcs turning one way) that overlaps a
		 * stretch there fitted again as three arcs, the middle one covering the stretch
		 * where it can (else anywhere), when the edges stay within centreTolerance; the
		 * arcs split, keeping their radii, where segments must or should end and where
		 * the heights need it. ends, length, arc, straight and shape as run's.
		 */
		void runCentres(List<Integer> oldEnds, double[] oldLength, double[] oldArc, boolean[] oldStraight, double startHeading)
		{
			int pieces = oldLength.length;
			double[] ex = new double[pieces + 1], ey = new double[pieces + 1], eh = new double[pieces + 1];
			TrackFitter.ends(oldArc, oldLength, x[0], y[0], startHeading, ex, ey, eh);
			List<int[]> runs = new ArrayList<int[]>();
			for (int i = 0; i < pieces;)
			{
				int j = i;
				if (!oldStraight[i])
					while (j + 1 < pieces && !oldStraight[j + 1] && Math.signum(oldArc[j + 1]) == Math.signum(oldArc[i]))
						j++;
				runs.add(new int[] { i, j });
				i = j + 1;
			}
			Fit[] fitted = new Fit[runs.size()];
			java.util.stream.IntStream.range(0, runs.size()).parallel().forEach(r -> {
				int i = runs.get(r)[0], j = runs.get(r)[1];
				int a = oldEnds.get(i), b = oldEnds.get(j + 1);
				if (j > i && !oldStraight[i] && zipped(along[a], along[b]))
				{
					double[] from = { ex[i], ey[i], eh[i] }, to = { ex[j + 1], ey[j + 1], eh[j + 1] };
					Fit fit = options.zippedCorners == Zipped.SPIRAL_STEPS ? corner(a, b, Math.signum(oldArc[i]), from, to)
						: centreCorner(a, b, Math.signum(oldArc[i]), from, to, options.zippedCorners == Zipped.FIVE_ARCS);
					fitted[r] = fit != null && fit.ok ? fit : null;
				}
			});
			List<Integer> e = new ArrayList<Integer>();
			List<double[]> p = new ArrayList<double[]>();
			e.add(oldEnds.get(0));
			for (int r = 0; r < runs.size(); r++)
			{
				int i = runs.get(r)[0], j = runs.get(r)[1];
				Fit fit = fitted[r];
				if (fit != null)
				{
					double sign = Math.signum(oldArc[i]);
					if (fit.arcs != null)
					{
						// arcs: each split where segments must end, and for the heights
						double[] record = { along[fit.a], along[fit.b], fit.worst, j - i + 1 };
						fits.add(concat(record, fit.arcs));
						for (int k = 0; k < fit.arcs.length; k++)
							for (int[] piece : pieces(fit.at[k], fit.at[k + 1]))
							{
								double l = along[piece[1]] - along[piece[0]];
								p.add(new double[] { l, sign * l / fit.arcs[k], 0, Double.NaN });
								e.add(piece[1]);
							}
					}
					else
					{
						// a spiral in, an arc, a spiral out: the spirals an arc for each step
						int[] at = { fit.a, fit.e1, fit.e2, fit.b };
						fits.add(new double[] { along[fit.a], along[fit.b], fit.worst, j - i + 1, fit.radii[0], fit.radii[1], fit.radii[3] });
						for (int k = 0; k < 3; k++)
						{
							if (k == 1)
							{
								for (int[] piece : pieces(at[1], at[2]))
								{
									double l = along[piece[1]] - along[piece[0]];
									p.add(new double[] { l, sign * l / fit.radii[1], 0, Double.NaN });
									e.add(piece[1]);
								}
								continue;
							}
							double rs = fit.radii[k], re = fit.radii[k + 1], l = along[at[k + 1]] - along[at[k]];
							double turn = Spiral.arc(l, rs, re, STEP_LENGTH);
							int steps = Spiral.steps(rs, re, turn, STEP_LENGTH);
							double step = turn / Spiral.inverseSum(rs, re, steps), built = steps * step;
							// each step ends at the sample as far along the data as it is along
							// the spiral, in proportion; steps too short to reach the next sample
							// (more steps than samples) go into the next as one arc
							int last = at[k];
							double length = 0, bend = 0;
							for (int q = 0; q < steps; q++)
							{
								double radius = Spiral.radius(rs, re, steps, q);
								length += step;
								bend += step / radius;
								int end = at[k + 1];
								if (q < steps - 1)
								{
									double d = along[at[k]] + (q + 1) * step / built * l;
									end = last;
									while (end < at[k + 1] - 1 && along[end + 1] <= d)
										end++;
									if (end < at[k + 1] - 1 && along[end + 1] - d < d - along[end])
										end++;
									if (end <= last)
										continue;
								}
								// split, its radius kept, where segments must end and for the heights
								double span = along[end] - along[last];
								for (int[] piece : pieces(last, end))
								{
									double part = (along[piece[1]] - along[piece[0]]) / span;
									p.add(new double[] { length * part, sign * bend * part, 0, Double.NaN });
									e.add(piece[1]);
								}
								last = end;
								length = 0;
								bend = 0;
							}
						}
					}
					corners++;
				}
				else
					for (int k = i; k <= j; k++)
					{
						p.add(new double[] { oldLength[k], oldArc[k], oldStraight[k] ? 1 : 0, Double.NaN });
						e.add(oldEnds.get(k + 1));
					}
			}
			ends = e;
			length = new double[p.size()];
			arc = new double[p.size()];
			shape = new double[p.size()];
			straight = new boolean[p.size()];
			for (int k = 0; k < p.size(); k++)
			{
				length[k] = p.get(k)[0];
				arc[k] = p.get(k)[1];
				straight[k] = p.get(k)[2] != 0;
				shape[k] = p.get(k)[3];
			}
		}

		/**
		 * @return an arc from sample a to b as segments: split where segments must or
		 *         should end, then in halves where the edges' heights need it
		 */
		private List<int[]> pieces(int a, int b)
		{
			List<int[]> out = new ArrayList<int[]>();
			int from = a;
			for (int k = a + 1; k <= b; k++)
				if (k == b || keep[k])
				{
					heightPieces(from, k, out);
					from = k;
				}
			return out;
		}

		private void heightPieces(int a, int b, List<int[]> out)
		{
			if (heights && b - a >= 4 && !(profileFits(zl, a, b) && profileFits(zr, a, b)))
			{
				int m = (a + b) / 2;
				heightPieces(a, m, out);
				heightPieces(m, b, out);
			}
			else
				out.add(new int[] { a, b });
		}

		/**
		 * The arcs for the corner from sample a to b turning sign's way: three, or five
		 * (two in, the middle, two out), the middle one covering the zipped stretch there
		 * when one does, else wherever fits best; null when none can be.
		 */
		private Fit centreCorner(int a, int b, double sign, double[] from, double[] to, boolean five)
		{
			int span = b - a, flank = five ? 4 : 2;
			if (span < 4 * flank)
				return null;
			// the stretch in the corner, as samples
			int za = b, zb = a;
			double[] pairs = options.zipped;
			for (int k = 0; k + 1 < pairs.length; k += 2)
				for (int s = a; s <= b; s++)
				{
					double d = along[s], f = pairs[k], t = pairs[k + 1];
					if (f <= t ? f <= d && d <= t : d <= t || f <= d)
					{
						za = Math.min(za, s);
						zb = Math.max(zb, s);
					}
				}
			Fit best = null;
			for (int pass = 0; pass < 2 && (best == null || !best.ok); pass++)
			{
				// first the middle arc over the stretch, then anywhere
				int lo1 = a + flank, hi1 = pass == 0 ? Math.min(za, b - flank - 2) : b - flank - 2;
				int lo2 = pass == 0 ? Math.max(zb, a + flank + 2) : a + flank + 2, hi2 = b - flank;
				if (lo1 > hi1 || lo2 > hi2)
					continue;
				int grid = Math.max(1, span / 12);
				Fit coarse = null;
				for (int e1 = lo1; e1 <= hi1; e1 += grid)
					for (int e2 = Math.max(lo2, e1 + 2); e2 <= hi2; e2 += grid)
						coarse = better(coarse, solveArcs(a, e1, e2, b, sign, from, to, five));
				if (coarse == null || coarse.worst > HOPELESS * options.zippedTolerance)
				{
					best = better(best, coarse);
					continue;
				}
				Fit fine = coarse;
				for (int step = grid / 2; step >= 1; step /= 2)
				{
					Fit centre = fine;
					for (int d1 = -step; d1 <= step; d1 += step)
						for (int d2 = -step; d2 <= step; d2 += step)
						{
							int e1 = centre.e1 + d1, e2 = centre.e2 + d2;
							if ((d1 != 0 || d2 != 0) && e1 >= lo1 && e1 <= hi1 && e2 >= Math.max(lo2, e1 + 2) && e2 <= hi2)
								fine = better(fine, solveArcs(a, e1, e2, b, sign, from, to, five));
						}
					if (fine != centre && step == 1)
						step = 2;
				}
				best = better(best, fine);
			}
			return best;
		}

		/**
		 * Arcs from a to e1, e1 to e2 and e2 to b (ARCS), or with the first and last
		 * each two of half its length, their radii closing in on the middle's
		 * (FIVE), fitted; null when they can't be.
		 */
		private Fit solveArcs(int a, int e1, int e2, int b, double sign, double[] from, double[] to, boolean five)
		{
			int[] at = five ? new int[] { a, (a + e1) / 2, e1, e2, (e2 + b) / 2, b } : new int[] { a, e1, e2, b };
			double most = options.straightRadius * 0.9;
			// a start: each arc's radius from the data's turn along it
			double[] r = new double[at.length - 1];
			for (int k = 0; k < r.length; k++)
			{
				double turn = Math.abs(heading[at[k + 1]] - heading[at[k]]);
				r[k] = Math.max(1, Math.min(most, turn > 1e-9 ? (along[at[k + 1]] - along[at[k]]) / turn : most));
			}
			double[] param;
			if (five)
			{
				double m = r[2];
				double r1 = Math.max(r[1], m + 2), r0 = Math.max(r[0], r1 + 2), r3 = Math.max(r[3], m + 2), r4 = Math.max(r[4], r3 + 2);
				param = new double[] { Math.log(r0 - r1), Math.log(r1 - m), Math.log(m), Math.log(r3 - m), Math.log(r4 - r3) };
			}
			else
				param = new double[] { Math.log(r[0]), Math.log(r[1]), Math.log(r[2]) };
			Model model = five ? FIVE : ARCS;
			param = least(at, sign, from, to, param, model);
			if (param == null)
				return null;
			double[] res = residuals(at, sign, from, to, param, model, 1);
			if (res == null)
				return null;
			Fit fit = new Fit();
			fit.a = a;
			fit.b = b;
			fit.e1 = e1;
			fit.e2 = e2;
			fit.at = at;
			fit.arcs = model.radii(param)[0];
			int samples = (res.length - 3) / 4;
			double worst = 0;
			for (int k = 0; k < samples; k++)
				worst = Math.max(worst, Math.max(Math.hypot(res[4 * k], res[4 * k + 1]), Math.hypot(res[4 * k + 2], res[4 * k + 3])));
			fit.worst = worst;
			double runLength = along[b] - along[a];
			double endReach = Math.hypot(res[res.length - 3], res[res.length - 2]) / END_WEIGHT;
			double endTurn = Math.abs(res[res.length - 1]) / (END_WEIGHT * runLength);
			fit.ok = worst <= options.zippedTolerance && endReach <= END_REACH && endTurn <= END_TURN;
			for (int k = 0; k < fit.arcs.length && fit.ok; k++)
			{
				double inside = Math.max(sign > 0 ? wl[at[k] % n] : wr[at[k] % n], sign > 0 ? wl[at[k + 1] % n] : wr[at[k + 1] % n]);
				fit.ok = fit.arcs[k] < most && fit.arcs[k] > inside + 1;
			}
			return fit;
		}

		/**
		 * The spirals for the arcs i to j: one corner, or else two, split where the arcs
		 * turn least (between a corner's two apexes, say); null when neither will do.
		 */
		private List<Fit> corners(int i, int j, List<Integer> oldEnds, double[] oldLength, double[] oldArc, double[] ex, double[] ey, double[] eh)
		{
			double sign = Math.signum(oldArc[i]);
			Fit whole = corner(oldEnds.get(i), oldEnds.get(j + 1), sign, new double[] { ex[i], ey[i], eh[i] }, new double[] { ex[j + 1], ey[j + 1], eh[j + 1] });
			if (whole != null && whole.ok)
				return Collections.singletonList(whole);
			// the ends between the arcs, the gentlest first (each half three arcs or more)
			List<Integer> at = new ArrayList<Integer>();
			for (int k = i + 3; k <= j - 2; k++)
				at.add(k);
			at.sort((u, v) -> Double.compare(Math.abs(oldArc[u - 1]) / oldLength[u - 1] + Math.abs(oldArc[u]) / oldLength[u],
				Math.abs(oldArc[v - 1]) / oldLength[v - 1] + Math.abs(oldArc[v]) / oldLength[v]));
			List<Fit> best = null;
			double bestWorst = Double.POSITIVE_INFINITY;
			for (int c = 0; c < Math.min(SPLITS, at.size()); c++)
			{
				int k = at.get(c);
				double[] middle = { ex[k], ey[k], eh[k] };
				Fit first = corner(oldEnds.get(i), oldEnds.get(k), sign, new double[] { ex[i], ey[i], eh[i] }, middle);
				if (first == null || !first.ok)
					continue;
				Fit second = corner(oldEnds.get(k), oldEnds.get(j + 1), sign, middle, new double[] { ex[j + 1], ey[j + 1], eh[j + 1] });
				if (second == null || !second.ok)
					continue;
				double worst = Math.max(first.worst, second.worst);
				if (worst < bestWorst)
				{
					bestWorst = worst;
					best = Arrays.asList(first, second);
				}
			}
			return best;
		}

		/** The best spirals for the corner from sample a to b turning sign's way, or null for none. */
		private Fit corner(int a, int b, double sign, double[] from, double[] to)
		{
			// the arc's ends: on a coarse grid of samples, then round the best
			int span = b - a;
			if (span < 6)
				return null;
			Fit best = null;
			for (int variant = 0; variant < (plainOnly ? 1 : 2) && (best == null || !best.ok); variant++)
			{
				boolean plain = variant == 0;
				int grid = Math.max(1, span / 12);
				Fit coarse = null;
				for (int e1 = a + 2; e1 < b - 3; e1 += grid)
					for (int e2 = e1 + 1; e2 < b - 1; e2 += grid)
						coarse = better(coarse, solve(a, e1, e2, b, sign, from, to, plain));
				// far off on the coarse grid: the fine one won't bring it in
				if (coarse == null || coarse.worst > HOPELESS * tolerance())
				{
					best = better(best, coarse);
					continue;
				}
				// then closer round the best, halving the step
				Fit fine = coarse;
				for (int step = grid / 2; step >= 1; step /= 2)
				{
					Fit centre = fine;
					for (int d1 = -step; d1 <= step; d1 += step)
						for (int d2 = -step; d2 <= step; d2 += step)
						{
							int e1 = centre.e1 + d1, e2 = centre.e2 + d2;
							if ((d1 != 0 || d2 != 0) && e1 >= a + 2 && e1 <= b - 4 && e2 > e1 && e2 <= b - 2)
								fine = better(fine, solve(a, e1, e2, b, sign, from, to, plain));
						}
					// the same step again round a new best
					if (fine != centre && step == 1)
						step = 2;
				}
				best = better(best, fine);
			}
			return best;
		}

		/** the radii the three pieces start and end with (two rows), from the parameters: their logs */
		private interface Model
		{
			double[][] radii(double[] param);
		}

		/** a spiral in, an arc, a spiral out */
		private static final Model	PLAIN	= p -> new double[][] { { Math.exp(p[0]), Math.exp(p[1]), Math.exp(p[1]) },
			{ Math.exp(p[1]), Math.exp(p[1]), Math.exp(p[2]) } };
		/** a spiral in, a spiral and a spiral out */
		private static final Model	FREE	= p -> new double[][] { { Math.exp(p[0]), Math.exp(p[1]), Math.exp(p[2]) },
			{ Math.exp(p[1]), Math.exp(p[2]), Math.exp(p[3]) } };
		/** three arcs (Zipped.THREE_ARCS) */
		private static final Model	ARCS	= p -> new double[][] { { Math.exp(p[0]), Math.exp(p[1]), Math.exp(p[2]) },
			{ Math.exp(p[0]), Math.exp(p[1]), Math.exp(p[2]) } };
		/**
		 * five arcs (Zipped.FIVE_ARCS): the middle's radius, and how much larger each
		 * radius is than the next one in toward it, so that they close in on it
		 */
		private static final Model	FIVE	= p -> {
			double m = Math.exp(p[2]), r1 = m + Math.exp(p[1]), r0 = r1 + Math.exp(p[0]), r3 = m + Math.exp(p[3]), r4 = r3 + Math.exp(p[4]);
			double[] r = { r0, r1, m, r3, r4 };
			return new double[][] { r, r };
		};

		private static double[] concat(double[] a, double[] b)
		{
			double[] c = Arrays.copyOf(a, a.length + b.length);
			System.arraycopy(b, 0, c, a.length, b.length);
			return c;
		}

		/** @return the one that fits, or the closer */
		private static Fit better(Fit a, Fit b)
		{
			if (a == null)
				return b;
			if (b == null)
				return a;
			if (a.ok != b.ok)
				return a.ok ? a : b;
			return b.worst < a.worst ? b : a;
		}

		/**
		 * Least squares (Levenberg-Marquardt) on the radii of spirals from a to e1, e1
		 * to e2 (an arc when plain) and e2 to b; null when they can't be.
		 */
		private Fit solve(int a, int e1, int e2, int b, double sign, double[] from, double[] to, boolean plain)
		{
			int[] at = { a, e1, e2, b };
			double stepLength = STEP_LENGTH;
			// the spirals must be built in steps
			for (int k = 0; k < 3; k += 2)
				if (along[at[k + 1]] - along[at[k]] < MIN_STEPS * stepLength)
					return null;
			// a start: the arc's radius from the data's turn, and the spirals' from their mean curvature
			double r1 = (along[e2] - along[e1]) / Math.max(1e-6, Math.abs(heading[e2] - heading[e1]));
			double k0 = 2 * Math.abs(heading[e1] - heading[a]) / (along[e1] - along[a]) - 1 / r1;
			double k3 = 2 * Math.abs(heading[b] - heading[e2]) / (along[b] - along[e2]) - 1 / r1;
			double most = options.straightRadius * 0.9;
			double r0 = k0 > 1 / most ? 1 / k0 : most, r3 = k3 > 1 / most ? 1 / k3 : most;
			double[] param = plain ? new double[] { Math.log(r0), Math.log(r1), Math.log(r3) }
				: new double[] { Math.log(r0), Math.log(r1), Math.log(r1), Math.log(r3) };
			Model model = plain ? PLAIN : FREE;
			param = least(at, sign, from, to, param, model);
			if (param == null)
				return null;
			double[] r = residuals(at, sign, from, to, param, model, 1);
			if (r == null)
				return null;
			Fit fit = new Fit();
			fit.a = a;
			fit.b = b;
			fit.e1 = e1;
			fit.e2 = e2;
			double[][] radii = model.radii(param);
			fit.radii = new double[] { radii[0][0], radii[0][1], radii[0][2], radii[1][2] };
			check(fit, at, sign, from, to, r);
			return fit;
		}

		/**
		 * Least squares (Levenberg-Marquardt) on the parameters (the radii's logs) of a
		 * model of the three pieces from at[0] to at[3], then where and how they end made
		 * exact (Newton, the least change to them).
		 *
		 * @return the parameters, or null when the radii can't be
		 */
		private double[] least(int[] at, double sign, double[] from, double[] to, double[] param, Model model)
		{
			int a = at[0], b = at[at.length - 1];
			double most = options.straightRadius * 0.9;
			// a long corner's edges at every few samples, for speed (all of them at the end)
			int stride = Math.max(1, (b - a) / 40);
			double[] r = residuals(at, sign, from, to, param, model, stride);
			if (r == null)
				return null;
			double cost = dot(r, r), lambda = 1e-3;
			int count = param.length;
			for (int iteration = 0; iteration < 25; iteration++)
			{
				double[][] jacobian = new double[count][];
				boolean bad = false;
				for (int c = 0; c < count && !bad; c++)
				{
					double[] moved = param.clone();
					moved[c] += 1e-6;
					double[] rc = residuals(at, sign, from, to, moved, model, stride);
					if (rc == null)
						bad = true;
					else
					{
						jacobian[c] = rc;
						for (int m = 0; m < rc.length; m++)
							rc[m] = (rc[m] - r[m]) / 1e-6;
					}
				}
				if (bad)
					break;
				double[][] normal = new double[count][count];
				double[] rhs = new double[count];
				for (int c = 0; c < count; c++)
				{
					rhs[c] = -dot(jacobian[c], r);
					for (int d = 0; d <= c; d++)
						normal[c][d] = normal[d][c] = dot(jacobian[c], jacobian[d]);
				}
				boolean improved = false;
				for (int tries = 0; tries < 8 && !improved; tries++)
				{
					double[][] damped = new double[count][];
					for (int c = 0; c < count; c++)
					{
						damped[c] = normal[c].clone();
						damped[c][c] += lambda * (normal[c][c] + 1e-9);
					}
					double[] step = TrackFitter.solve(damped, rhs);
					if (step == null)
						break;
					double[] next = param.clone();
					for (int c = 0; c < count; c++)
						next[c] = Math.max(0, Math.min(Math.log(most), next[c] + step[c]));
					double[] rn = residuals(at, sign, from, to, next, model, stride);
					if (rn != null && dot(rn, rn) < cost)
					{
						improved = cost - dot(rn, rn) > 1e-12 * cost;
						param = next;
						r = rn;
						cost = dot(rn, rn);
						lambda = Math.max(1e-9, lambda / 3);
						if (!improved)
							break;
					}
					else
						lambda *= 4;
				}
				if (!improved)
					break;
			}
			// then where and how it ends made exact (Newton, the least change to the radii)
			r = residuals(at, sign, from, to, param, model, b - a);
			for (int iteration = 0; iteration < 12 && r != null; iteration++)
			{
				int last = r.length - 3;
				double[] error = { r[last], r[last + 1], r[last + 2] };
				if (Math.abs(error[0]) < 1e-7 && Math.abs(error[1]) < 1e-7 && Math.abs(error[2]) < 1e-7)
					break;
				double[][] jacobian = new double[count][];
				for (int c = 0; c < count && jacobian != null; c++)
				{
					double[] moved = param.clone();
					moved[c] += 1e-7;
					double[] rc = residuals(at, sign, from, to, moved, model, b - a);
					if (rc == null)
						jacobian = null;
					else
						jacobian[c] = new double[] { (rc[last] - error[0]) / 1e-7, (rc[last + 1] - error[1]) / 1e-7, (rc[last + 2] - error[2]) / 1e-7 };
				}
				if (jacobian == null)
					break;
				// step = J^T (J J^T)^-1 (-error)
				double[][] jj = new double[3][3];
				for (int u = 0; u < 3; u++)
					for (int v = 0; v < 3; v++)
						for (int c = 0; c < count; c++)
							jj[u][v] += jacobian[c][u] * jacobian[c][v];
				for (int u = 0; u < 3; u++)
					jj[u][u] += 1e-12;
				double[] w = TrackFitter.solve(jj, new double[] { -error[0], -error[1], -error[2] });
				if (w == null)
					break;
				double[] next = param.clone();
				for (int c = 0; c < count; c++)
					next[c] = Math.max(0, Math.min(Math.log(most), next[c] + jacobian[c][0] * w[0] + jacobian[c][1] * w[1] + jacobian[c][2] * w[2]));
				double[] rn = residuals(at, sign, from, to, next, model, b - a);
				if (rn == null)
					break;
				param = next;
				r = rn;
			}
			return r == null ? null : param;
		}


		/** Whether the fit will do: its worst edge, how it ends, its radii, the inside widths and the heights. */
		private void check(Fit fit, int[] at, double sign, double[] from, double[] to, double[] r)
		{
			int samples = (r.length - 3) / 4;
			double worst = 0;
			for (int k = 0; k < samples; k++)
				worst = Math.max(worst, Math.max(Math.hypot(r[4 * k], r[4 * k + 1]), Math.hypot(r[4 * k + 2], r[4 * k + 3])));
			fit.worst = worst;
			double runLength = along[at[3]] - along[at[0]];
			double endReach = Math.hypot(r[r.length - 3], r[r.length - 2]) / END_WEIGHT;
			double endTurn = Math.abs(r[r.length - 1]) / (END_WEIGHT * runLength);
			fit.ok = worst <= tolerance() && endReach <= END_REACH && endTurn <= END_TURN;
			for (int k = 0; k < 4 && fit.ok; k++)
			{
				double radius = fit.radii[k];
				// the inside half width a little less than the radius (clampInsideWidths would narrow it)
				double inside = sign > 0 ? wl[at[k] % n] : wr[at[k] % n];
				fit.ok = radius < options.straightRadius * 0.9 && radius > inside + 1;
			}
			for (int k = 0; k < 3 && fit.ok; k += 2)
				fit.ok = Spiral.steps(fit.radii[k], fit.radii[k + 1], Spiral.arc(along[at[k + 1]] - along[at[k]], fit.radii[k], fit.radii[k + 1],
					STEP_LENGTH), STEP_LENGTH) >= MIN_STEPS;
			if (fit.ok && heights)
				for (int k = 0; k < 3 && fit.ok; k++)
					fit.ok = profileFits(zl, at[k], at[k + 1]) && profileFits(zr, at[k], at[k + 1]);
		}

		/** whether the edge's heights from sample a to b are within heightTolerance of the profile's spline through its ends */
		private boolean profileFits(double[] z, int a, int b)
		{
			double l = along[b] - along[a];
			double m0 = slope(z, a), m1 = slope(z, b);
			double z0 = z[a % n], z1 = z[b % n];
			for (int k = a + 1; k < b; k++)
			{
				double t = (along[k] - along[a]) / l, t2 = t * t, t3 = t2 * t;
				double spline = (2 * t3 - 3 * t2 + 1) * z0 + (t3 - 2 * t2 + t) * l * m0 + (-2 * t3 + 3 * t2) * z1 + (t3 - t2) * l * m1;
				if (Math.abs(spline - z[k % n]) > options.heightTolerance)
					return false;
			}
			return true;
		}

		/** the edge's slope at sample k, m/m (as the segments' profile tangents have it) */
		private double slope(double[] z, int k)
		{
			k %= n;
			double across = along[k + 1] - along[k] + (k > 0 ? along[k] - along[k - 1] : along[n] - along[n - 1]);
			return (z[(k + 1) % n] - z[(k + n - 1) % n]) / across;
		}

		/**
		 * @return how far each edge is from the data's at each sample a to b (x and y,
		 *         left then right), then how far the end is from where the arcs end and
		 *         how much its heading is off, weighted; null when the radii can't be
		 * @param stride every how many samples (and the last)
		 */
		private double[] residuals(int[] at, double sign, double[] from, double[] to, double[] param, Model model, int stride)
		{
			double[][] radii = model.radii(param);
			int a = at[0], b = at[at.length - 1], pieces = at.length - 1;
			double[] r = new double[4 * ((b - a) / stride + ((b - a) % stride == 0 ? 1 : 2)) + 3];
			double px = from[0], py = from[1], ph = from[2];
			int m = 0;
			for (int k = 0; k < pieces; k++)
			{
				int s0 = at[k], s1 = at[k + 1];
				double l = along[s1] - along[s0];
				double turn = sign * Spiral.arc(l, radii[0][k], radii[1][k], STEP_LENGTH);
				if (!(Math.abs(turn) > 0) || Double.isInfinite(turn))
					return null;
				// the samples from this piece's start to before its end (the last piece's to its end)
				int first = s0, last = k == pieces - 1 ? s1 : s1 - 1;
				List<Integer> used = new ArrayList<Integer>();
				for (int s = first; s <= last; s++)
					if ((s - a) % stride == 0 || s == b)
						used.add(s);
				double[] fractions = new double[used.size()];
				for (int u = 0; u < fractions.length; u++)
					fractions[u] = (along[used.get(u)] - along[s0]) / l;
				double[][] pts = Spiral.walk(radii[0][k], radii[1][k], turn, STEP_LENGTH, px, py, ph, fractions);
				for (int u = 0; u < fractions.length; u++)
				{
					int s = used.get(u);
					double[] q = pts[u];
					double t = fractions[u];
					// the widths change evenly along the segment from its ends' (the data's there)
					double left = wl[s0 % n] + (wl[s1 % n] - wl[s0 % n]) * t, right = wr[s0 % n] + (wr[s1 % n] - wr[s0 % n]) * t;
					double nx = -Math.sin(q[2]), ny = Math.cos(q[2]);
					double dx = -Math.sin(heading[s]), dy = Math.cos(heading[s]);
					int d = s % n;
					r[m++] = q[0] + nx * left - (x[d] + dx * wl[d]);
					r[m++] = q[1] + ny * left - (y[d] + dy * wl[d]);
					r[m++] = q[0] - nx * right - (x[d] - dx * wr[d]);
					r[m++] = q[1] - ny * right - (y[d] - dy * wr[d]);
				}
				double[] end = pts[fractions.length];
				px = end[0];
				py = end[1];
				ph = end[2];
			}
			double runLength = along[b] - along[a];
			r[r.length - 3] = (px - to[0]) * END_WEIGHT;
			r[r.length - 2] = (py - to[1]) * END_WEIGHT;
			r[r.length - 1] = (ph - to[2]) * END_WEIGHT * runLength;
			return r;
		}

		private static double dot(double[] a, double[] b)
		{
			double sum = 0;
			for (int i = 0; i < a.length; i++)
				sum += a[i] * b[i];
			return sum;
		}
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
