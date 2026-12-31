/*
 *   PitLaneFit.java
 *
 *    This file is part of the track editor.
 *
 *    The track editor is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    The track editor is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 */
package utils.geo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import utils.check.TrackContext;
import utils.circuit.Curve;
import utils.circuit.Pits;
import utils.circuit.Point3D;
import utils.circuit.RoadTexture;
import utils.circuit.Segment;
import utils.circuit.SegmentSide;

/**
 * Fits the pit lane to OpenStreetMap's outline of it ("from the outline"): the
 * lane is the pit side's side the whole way, since the games put the pit stalls
 * against the side's outer edge, so the lane never changes from border to side
 * and back. Segment by segment, measured across the track from the road's edge:
 * <ul>
 * <li>the border is the gap between the road and the lane (grass), with OSM's
 * pit wall in it as a run-off wall; where the track has a run-off there (a plan
 * border), the border stays the run-off (out to the pit wall), its surface kept,
 * and the side runs from its edge to the lane, its surface kept too outside the
 * stalls;</li>
 * <li>the side is the lane and, away from the stalls, the grass out to a guard
 * rail just past it, so the barrier stands where the rail does; the barrier a
 * side had that the fit moves more than BARRIER_MOVED from where it stood, with
 * no rail at the lane's edge, isn't the lane's: the side gets none
 * (BarrierSides.gapStyle);</li>
 * <li>the lane is level across: the side's outer edge at its inner edge's height
 * between the lane's ends (the pits, their entry and exit are level), whatever
 * the ground's heights the side had; at the ends it keeps the heights of the
 * track beside them, so there's no crack there;</li>
 * <li>where the lane leaves the track and where it joins it, the road narrows or
 * widens over it (OSM's track surface takes it in), so the side grows or shrinks
 * with the road and the lane's edge runs straight into the track's; the track
 * before and after the lane stays as it is (a run-off there starts at its own
 * width);</li>
 * <li>along the stalls the pit side is one width, so they're parallel to the
 * track: out to the front of the pit buildings OSM has beside them (the game
 * builds its pit buildings at the side's outer edge), stepping out to them where
 * they start and back where they end, else the lane's outer edge; the pits reach
 * from the box line (a line OSM has painted along the lane, else where the lane
 * widens for the boxes) out to that edge, since the game stops a car in its pit
 * within the pits' width of it;</li>
 * <li>where the lane runs past the center of a curve on its side (inside a hairpin
 * it cuts across), the sides stop short of the center and of each other, since
 * sides that cross are ones trackgen can't build.</li>
 * </ul>
 * The segments the pit buildings start and end in are split there, the one they
 * end at a single step (its profil steps length), so the game's buildings start
 * and end where OSM has them. Only keys the track format already has are set.
 * It needs CSR's variable-width borders (TrackContext.getVariableBorderWidth).
 */
public final class PitLaneFit
{
	/** how far across the track the lane is looked for, m */
	public static final double	REACH		= 80;
	/** a guard rail further than this past the lane isn't the lane's, m */
	public static final double	MAX_RAIL	= 8;
	/**
	 * a barrier the fit moves further than this from where it stood (the side's
	 * outer edge, which the barriers' import put on it) isn't where OpenStreetMap
	 * has it, m: as far as a side's corner can be from a barrier and be on it
	 * (utils.geo.FeaturesImport's ON_BARRIER)
	 */
	public static final double	BARRIER_MOVED	= 2;
	/** the most of the lane OSM's outline can't be measured for (inside a hairpin), m */
	public static final double	MAX_UNSEEN	= 150;
	/** below this sine the ray grazes the outline: its crossing isn't the lane's width */
	private static final double	GRAZING		= 0.35;
	/**
	 * with an outline that's the track's surface too (OsmPits.Proposal.outlineShared):
	 * how far past the lane's line its edge may be and still be the lane's, m
	 */
	public static final double	SHARED_REACH	= 15;
	/**
	 * the outline crossing this near the road's edge, in or out, m, is the road's
	 * edge: the outline drawn along it (a surface that's the track's too, a pit wall
	 * on the edge), whether the lane starts there is from just past it; a barrier
	 * this near it is a pit wall on the edge, the lane starting past it
	 */
	private static final double	ON_EDGE		= 0.5;
	/**
	 * how far into the lane's outline the pit wall can be and still be the lane's edge,
	 * m: an outline made from the lane's line and its width, or drawn roughly, can
	 * reach over the wall that really bounds the lane (Suzuka's pit entry)
	 */
	private static final double	WALL_INTO	= 1.5;
	/** the narrowest the lane is left past a wall inside its outline, m */
	private static final double	LANE_MIN	= 3;
	/** how far before the pit buildings the lane's width without the boxes is looked for, m */
	private static final double	BOXES_BEFORE	= 150;
	/** how far the pit side (with its barrier) stops short of the pit buildings' front, m */
	private static final double	BUILDING_CLEAR	= 0.2;
	/** how far apart corners of sides apart along the track are kept, m */
	private static final double	CORNERS_APART	= 0.7;
	/** how far sides stop short of a curve's center and of each other, m */
	private static final double	MARGIN		= 0.5;

	/** what the fit did, or why it couldn't */
	public static final class Result
	{
		/** why it couldn't (nothing changed), else null */
		public String				problem;
		public String				entry, startBuildings, stopBuildings, exit;
		public int					pits;
		public double				pitLength, pitWidth, stallSideWidth;
		/** the box line, from the road's edge (m), whether a painted line gave it, and whether the stalls reach the buildings */
		public double				boxLine	= Double.NaN;
		public boolean				boxLineMapped, fromBuildings;
		/** what the outline was made from, OpenStreetMap having none (OsmPits.Proposal.outlineMadeFrom); null for OpenStreetMap's */
		public String				outlineMadeFrom;
		/** how far along the pits a pit wall was put in, OpenStreetMap having none there, m */
		public double				wallAdded;
		/** how many of the pits' segments had their curb on the pit side taken away, OpenStreetMap mapping no kerb there */
		public int					curbsRemoved;
		/** how many of the pits' segments had their run-off on the pit side (a plan border) taken away, its surface not drivable */
		public int					runoffsRemoved;
		/** the lane's length the outline couldn't be measured for, m */
		public double				unseen;
		/** how many times sides were cut back */
		public int					cuts;
		/** how many of the sides fitted have strips of other surfaces across them */
		public int					stripped;
		/** how many places between the lane's ends had a side height levelled, and the most one was off level, m */
		public int					levelled;
		public double				levelledBy;
		/** how many segments' barriers were taken away, left further from the lane's edge than a rail can be */
		public int					barriersCleared;
		public final List<String>	notes	= new ArrayList<String>();

		public String report()
		{
			if (problem != null)
				return problem;
			StringBuilder b = new StringBuilder();
			b.append(outlineMadeFrom == null ? String.format(Locale.US, "The pit lane was fitted to OpenStreetMap's outline from %s (entry) to %s (exit).%n", entry, exit)
				: String.format(Locale.US, "The pit lane was fitted to an outline made from %s, OpenStreetMap having none, from %s (entry) to %s (exit).%n", outlineMadeFrom,
					entry, exit));
			b.append(String.format(Locale.US, "The pits: %d, %.2f m long, %.2f m wide, from %s (start and start buildings) to %s (stop buildings and end); "
				+ "the pit side is %.2f m wide along them.%n", pits, pitLength, pitWidth, startBuildings, stopBuildings, stallSideWidth));
			if (fromBuildings)
				b.append(String.format(Locale.US, "Along the stalls the pit side reaches the front of the pit buildings, %.2f m from the road's edge, where the game builds them; "
					+ "a car is in its pit from the box line (%.2f m, %s) out to them.%n", stallSideWidth, boxLine,
					boxLineMapped ? "the line OpenStreetMap has painted along the lane" : "where the lane widens for the boxes"));
			for (String note : notes)
				b.append(note).append(String.format("%n"));
			return b.toString();
		}
	}

	/** across the track at one segment's start: what the outline and barriers are, from the road's edge on the pit side */
	private static final class Across
	{
		double		along, gap = Double.NaN, outer = Double.NaN, wall = Double.NaN, rail = Double.NaN, extra = Double.NaN;
		/** the front of the building beside the lane (the garages), and a line painted along the lane (the box line), NaN for none */
		double		building = Double.NaN, line = Double.NaN;
		/** where the buildings start or end: the side of the segment that ends here, when it isn't this one's (NaN for the same) */
		double		sideEnd = Double.NaN;
		boolean		measured;
		double		border, side, barrier;
		double		wallAt	= Double.NaN;
		/** the pit wall's back, its far face, where OpenStreetMap maps it as an area or two lines (NaN for none) */
		double		wallBack	= Double.NaN;
		/** whether the pit wall here was put in, OpenStreetMap having none */
		boolean		wallAdded;
		double[]	edge, out;
	}

	private PitLaneFit()
	{
	}

	/**
	 * Fits the pit lane, the pit segments and the pits' settings. The caller keeps
	 * an undo step: on a problem nothing has been changed.
	 *
	 * @param barriersJson the features' download (FeaturesImport.SAVED), for the
	 *            pit wall and guard rails; null for none
	 */
	public static Result fit(TrackContext context, OsmPits.Proposal p, Imagery.Frame frame, String barriersJson) throws java.io.IOException
	{
		return fit(context, p, frame, barriersJson, null);
	}

	/**
	 * As fit, with what Check finds after each stage counted for the report: where the
	 * fit works out the track's shapes anyway (reshape), so counting changes nothing.
	 *
	 * @param stages gets the stages and Check's counts (utils.Reports.Stages), or null
	 */
	public static Result fit(TrackContext context, OsmPits.Proposal p, Imagery.Frame frame, String barriersJson, utils.Reports.Stages stages)
		throws java.io.IOException
	{
		// a stage done, counted (the track's shapes just worked out)
		java.util.function.Consumer<String> stage = what -> {
			if (stages != null)
			{
				stages.done(what);
				stages.count(() -> utils.Reports.found(context));
			}
		};
		if (stages != null)
			stages.clock();
		Result r = new Result();
		if (!context.getVariableBorderWidth())
			return problem(r, "Fitting the lane needs borders whose width changes along a segment: CSR, with the experimental preference on.");
		if (p == null || p.side == null)
			return problem(r, "OpenStreetMap has no pit lane beside the track.");
		if (p.outline == null)
			return problem(r, "OpenStreetMap has no outline for the pit lane.");
		double bs = p.pitsStart(), be = p.pitsEnd();
		if (Double.isNaN(bs) || Double.isNaN(be))
			return problem(r, "Where the pits start and end isn't known.");
		boolean left = "left".equals(p.side);
		List<double[][]> barriers = barriers(barriersJson, frame);
		List<double[][]> buildings = tagged(barriersJson, frame, "building"), markings = tagged(barriersJson, frame, "marking");

		reshape(context);
		List<Segment> segs = context.getTrackData().getSegments();
		double lap = starts(segs)[segs.size()];
		bs = mod(bs, lap);
		be = mod(be, lap);
		// the pieces the buildings start and end at
		Segment startPiece = pieceAt(context, bs), endPiece = pieceAt(context, be);
		if (startPiece == null || endPiece == null)
			return problem(r, "The segments couldn't be split where the pit buildings start and end.");
		endPiece.setProfilStepsLength(Math.ceil(formulaLength(endPiece)) + 1);
		reshape(context);
		stage.accept("the segments split where the pit buildings start and end");
		segs = context.getTrackData().getSegments();
		double[] st = starts(segs);
		int n = segs.size();

		// across the track at every segment's start (with an outline that's the track's surface too, only
		// where the lane's line is beside the track: its edge is the lane's there, elsewhere the track's)
		double[][] laneLine = p.outlineShared ? p.lane : null;
		Across[] a = new Across[n];
		for (int k = 0; k < n; k++)
			a[k] = measure(segs.get(k), st[k], left, p.outline, laneLine, barriers, buildings, markings);

		// the lane: back from the buildings' start and on from their end, while the outline is beside the track
		int s0 = segs.indexOf(startPiece), e0 = segs.indexOf(endPiece);
		if (!a[s0].measured || !a[e0].measured)
			return problem(r, "OpenStreetMap's outline isn't beside the track where the pit buildings start and end.");
		int first = walk(a, st, s0, -1, n), last = walk(a, st, e0, +1, n);
		// the entry: the segment that ends where the outline is first beside the track; the exit: the one that starts where it last is
		int entry = (first - 1 + n) % n, exit = last;
		List<Integer> ks = new ArrayList<Integer>();
		for (int k = entry;; k = (k + 1) % n)
		{
			ks.add(k);
			if (k == exit)
				break;
			if (ks.size() > n)
				return problem(r, "The pit lane's entry and exit couldn't be found.");
		}
		ks.add((exit + 1) % n);
		int m = ks.size();
		Across[] b = new Across[m];
		double offset = 0;
		for (int i = 0; i < m; i++)
		{
			int k = ks.get(i);
			if (i > 0 && k < ks.get(i - 1))
				offset = lap;
			b[i] = copy(a[k]);
			b[i].along = st[k] + offset;
		}

		// where the outline can't be measured (inside a hairpin), along the lap between where it can
		double unseen = 0;
		for (int i = 1; i < m - 1; i++)
			if (!b[i].measured)
				unseen += b[i + 1].along - b[i].along;
		r.unseen = unseen;
		fill(b, 1, m - 1, x -> x.gap, (x, v) -> x.gap = v);
		fill(b, 1, m - 1, x -> x.outer, (x, v) -> x.outer = v);
		// grass to a guard rail just past the lane, none along the stalls (where the side steps out to the pit buildings, the
		// rail runs on to the step instead of narrowing to the lane there)
		boolean buildingsBeside = false;
		for (Across x : b)
			buildingsBeside |= stalls(x.along, bs, be, lap) && !Double.isNaN(x.building);
		for (Across x : b)
		{
			double past = x.rail - x.outer;
			x.extra = stalls(x.along, bs, be, lap) ? (buildingsBeside ? Double.NaN : 0)
				: x.measured && past > 0.3 && past < MAX_RAIL ? past : Double.NaN;
		}
		fill(b, 0, m, x -> x.extra, (x, v) -> x.extra = v);
		// the track's curbs on the pit side, kept in the border before the wall and the lane: a run-off's kerb (a curb border's
		// own slice before its run-off's plan strip), or a plain curb border (its width); and the ground past it, the run-off's
		// surface for a run-off, the grass for a plain curb
		String grass = surface(context, "grass");
		// the curbs OpenStreetMap maps on the pit side's road edge: only those stay (none is made against the pit wall, along
		// the garages or in the lane)
		boolean[] osmKerb = osmKerbs(segs, ks, left, barriersJson, frame);
		// and the run-offs: only those cars can drive on (asphalt, tarmac, concrete: drivable) stay, a grass verge or a
		// gravel trap doesn't; a kerb's run-off not drivable grass
		boolean[] drivableRunoff = new boolean[Math.max(0, m - 1)];
		for (int i = 0; i + 1 < m; i++)
		{
			utils.circuit.GameSides.State g = utils.circuit.GameSides.of(segs.get(ks.get(i)), !left, context);
			java.util.List<utils.circuit.BorderStrip> strips = g.borderStrips;
			String surface = "curb".equals(g.borderStyle) && utils.circuit.BorderStrip.isRunoff(strips) && strips.get(0).getSurface() != null
				? strips.get(0).getSurface() : g.borderSurface;
			drivableRunoff[i] = drivable(surface);
		}
		int curbsRemoved = 0;
		double[][] curbs = new double[m - 1][], curbHeights = new double[m - 1][];
		String[] runoffSurfaces = new String[m - 1], curbStyles = new String[m - 1], borderSurfaces = new String[m - 1];
		for (int i = 0; i + 1 < m; i++)
		{
			Segment seg = segs.get(ks.get(i));
			java.util.List<utils.circuit.BorderStrip> strips = (left ? seg.getLeft() : seg.getRight()).getBorderStrips();
			utils.circuit.GameSides.State g = utils.circuit.GameSides.of(seg, !left, context);
			boolean kerb = utils.circuit.BorderStrip.isRunoff(strips);
			boolean plainCurb = !kerb && "curb".equals(g.borderStyle) && (g.borderStrips == null || g.borderStrips.isEmpty())
				&& (g.borderStartWidth > 0.01 || g.borderEndWidth > 0.01);
			// (or the curb a fit before left: a curb's border with strips past its own slice, the grass, the wall, the lane:
			// fitting again keeps it, as along the pits without the wall)
			boolean fittedCurb = !kerb && !plainCurb && "curb".equals(g.borderStyle) && strips != null && !strips.isEmpty()
				&& strips.get(0).hasDistance() && (strips.get(0).getStartDistance() > 0.01 || strips.get(0).getEndDistance() > 0.01);
			if (!osmKerb[i] && (kerb || fittedCurb || plainCurb))
				curbsRemoved++;
			curbs[i] = !osmKerb[i] ? new double[2]
				: (kerb || fittedCurb) && strips.get(0).hasDistance() ? new double[] { strips.get(0).getStartDistance(), strips.get(0).getEndDistance() }
				: plainCurb ? new double[] { Math.max(0, g.borderStartWidth), Math.max(0, g.borderEndWidth) } : new double[2];
			runoffSurfaces[i] = kerb ? (drivableRunoff[i] ? strips.get(0).getSurface() : grass)
				: fittedCurb ? (strips.get(0).isPlan() && strips.get(0).getSurface() != null ? strips.get(0).getSurface() : grass) : plainCurb ? grass : null;
			// (its heights as they are now: set on it, as the segment before it may not be a curb after the fit)
			curbHeights[i] = new double[] { g.borderStartHeight, g.borderEndHeight };
			// (and its style, set on it too: the segment before it, the style carrying on from it, may become a plan)
			curbStyles[i] = g.borderStyle;
			borderSurfaces[i] = g.borderSurface;
		}
		// the pit wall: in the gap, or on the road's edge with the lane starting there (OpenStreetMap's outline drawn along
		// the wall: the lane then starts past it), and not a lone other barrier the ray happens to cross
		double wallWidth = utils.circuit.BorderStrip.DEFAULT_WALL_WIDTH;
		for (int i = 0; i < m; i++)
		{
			Across x = b[i];
			if (Double.isNaN(x.wall))
				continue;
			boolean onEdge = x.wall <= ON_EDGE && x.gap < Math.max(0, x.wall) + wallWidth + 0.3;
			// (at the lane's edge or a little into its outline: the wall bounds the lane, which starts past it, past its back
			// where OpenStreetMap maps it as an area)
			boolean atLane = x.wall > x.gap - 0.3 && !onEdge;
			double before = i > 0 ? b[i - 1].wall : Double.NaN, after = i + 1 < m ? b[i + 1].wall : Double.NaN;
			x.wallAt = Math.max(0, !Double.isNaN(before) && !Double.isNaN(after) && Math.abs(x.wall - before) > 0.8 && Math.abs(x.wall - after) > 0.8
				? (before + after) / 2 : x.wall);
			if (onEdge || atLane)
				x.gap = Math.max(x.gap, x.wallAt + wallWidth + 0.05);
			// a wall OpenStreetMap maps as an area (or two lines) is as thick as it is there, the lane past its back
			if (!Double.isNaN(x.wallBack))
				x.gap = Math.max(x.gap, x.wallAt + wallThickness(x) + 0.05);
		}
		// the pits have to have a pit wall: where OpenStreetMap has none along them, one against the lane (past OpenStreetMap's curb
		// there), the lane starting past it when there's no room
		double added = 0;
		for (int i = 1; i + 1 < m; i++)
		{
			Across x = b[i];
			if (!Double.isNaN(x.wallAt) || !stalls(x.along, bs, be, lap) || Double.isNaN(x.gap))
				continue;
			double curb = Math.max(curbs[i - 1][1], curbs[i][0]);
			x.wallAt = Math.max(curb, x.gap - wallWidth - 0.05);
			x.gap = Math.max(x.gap, x.wallAt + wallWidth + 0.05);
			x.wallAdded = true;
			added += b[i + 1].along - x.along;
		}
		r.wallAdded = added;
		r.curbsRemoved = curbsRemoved;
		for (int i = 0; i < m; i++)
		{
			Across x = b[i];
			x.border = Math.max(0, x.gap);
			x.side = Math.max(0, x.outer - x.gap) + (Double.isNaN(x.extra) ? 0 : x.extra);
			x.barrier = barrierWidth(segs.get(ks.get(Math.min(i, m - 2))), left, context);
		}
		// the entry's start and the exit's end: the side the track has there, no border (the tapers below)
		Segment before = segs.get((entry - 1 + n) % n), after = segs.get((exit + 1) % n);
		b[0].border = 0;
		b[0].side = endBorder(before, left, context) + endSide(before, left, context);
		b[m - 1].border = 0;
		b[m - 1].side = startBorder(after, left, context) + startSide(after, left, context);
		for (Across x : b)
			if (Double.isNaN(x.border) || Double.isNaN(x.side))
				return problem(r, String.format(Locale.US, "The lane's width couldn't be worked out %.1f m along the lap.", mod(x.along, lap)));
		// the track's run-offs on the pit side (a plan border, as imported) stay: the border is the run-off where the lane is
		// further out (and reaches the pit wall), the side from its edge to the lane
		boolean[] runoff = new boolean[m - 1];
		int runoffsRemoved = 0;
		double[] runoffAt = new double[m];
		for (int i = 0; i + 1 < m; i++)
		{
			utils.circuit.GameSides.State g = utils.circuit.GameSides.of(segs.get(ks.get(i)), !left, context);
			// (a plan border, or a run-off with a kerb: a curb border, the kerb its own slice, then the run-off's plan strip)
			boolean isRunoff = "plan".equals(g.borderStyle) || "curb".equals(g.borderStyle) && utils.circuit.BorderStrip.isRunoff(g.borderStrips);
			if (isRunoff && !drivableRunoff[i] && (g.borderStartWidth > 0.01 || g.borderEndWidth > 0.01))
				runoffsRemoved++;
			double w0 = isRunoff && drivableRunoff[i] ? g.borderStartWidth : 0, w1 = isRunoff && drivableRunoff[i] ? g.borderEndWidth : 0;
			runoff[i] = w0 > 0.01 || w1 > 0.01;
			if (i > 0)
				runoffAt[i] = Math.max(runoffAt[i], w0);
			if (i + 1 < m - 1)
				runoffAt[i + 1] = w1;
		}
		r.runoffsRemoved = runoffsRemoved;
		for (int i = 1; i < m - 1; i++)
		{
			Across x = b[i];
			if (runoffAt[i] <= 0.01 || runoffAt[i] >= x.border)
				continue;
			double keep = runoffAt[i];
			if (!Double.isNaN(x.wallAt))
				keep = Math.max(keep, x.wallAt + wallThickness(x) + 0.05);
			keep = Math.min(keep, x.border);
			x.side += x.border - keep;
			x.border = keep;
		}
		// along the stalls one width, so they're parallel to the track: out to the front of the pit buildings (the game builds
		// them at the side's outer edge), else the lane's outer edge; and where the buildings start and end the side steps
		// out to them and back (the segment before the start, and the stop buildings piece, keep the lane's)
		List<Double> widths = new ArrayList<Double>(), fronts = new ArrayList<Double>();
		for (Across x : b)
			if (stalls(x.along, bs, be, lap))
			{
				widths.add(x.border + x.side);
				if (!Double.isNaN(x.building))
					fronts.add(x.building);
			}
		Collections.sort(widths);
		Collections.sort(fronts);
		// (short of the front by the barrier the game puts there and a little, so it doesn't cross the building's outline: the terrain's)
		double front = fronts.isEmpty() ? Double.NaN : fronts.get(fronts.size() / 2) - b[0].barrier - BUILDING_CLEAR;
		boolean fromBuildings = front > widths.get(widths.size() / 2);
		double stallWidth = fromBuildings ? front : widths.get(widths.size() / 2);
		double lastLane = Double.NaN;
		for (int i = 0; i < m; i++)
		{
			Across x = b[i];
			if (!stalls(x.along, bs, be, lap))
			{
				lastLane = x.border + x.side;
				continue;
			}
			double lane = x.border + x.side;
			x.side = Math.max(0, stallWidth - x.border);
			if (Math.abs(mod(x.along - bs, lap)) < 0.01 && i > 0)
				x.sideEnd = Math.max(0, (Double.isNaN(lastLane) ? lane : lastLane) - x.border);
			else if (Math.abs(mod(x.along - be, lap)) < 0.01 && i + 1 < m)
			{
				// the stop buildings piece: the lane's side from its start, the stalls' up to it
				x.sideEnd = x.side;
				x.side = Math.max(0, b[i + 1].border + b[i + 1].side - x.border);
			}
		}
		r.stallSideWidth = stallWidth;
		// inside a curve on the pit side: short of its center
		for (int i = 0; i + 1 < m; i++)
		{
			Segment s = segs.get(ks.get(i));
			if (!(s instanceof Curve) || !s.getType().equals(left ? "lft" : "rgt"))
				continue;
			Curve c = (Curve) s;
			double[] half = s.getValidMainWidths(context);
			shorten(b[i], c.getRadiusStart() - (left ? half[0] : half[1]) - MARGIN);
			shorten(b[i + 1], c.getValidRadiusEnd() - (left ? half[2] : half[3]) - MARGIN);
		}
		// sides that would cross each other (rays from the road's edge, and the barrier between their ends) cut back
		r.cuts = uncross(b);

		// the segments, checked as built: sides whose outer edges (the terrain's edge) cross, step by step, are cut back till none do
		String lane = surface(context, "asphalt"), boxes = surface(context, "asphalt-pits");
		double[][] heights = new double[m][];
		for (int i = 0; i < m; i++)
		{
			// the side's height at each boundary, from the segment that starts there, else the one that ends there
			Segment s = segs.get(ks.get(Math.min(i, m - 2))), prev = segs.get(i == 0 ? (entry - 1 + n) % n : ks.get(i - 1));
			SegmentSide here = left ? s.getLeft() : s.getRight(), there = left ? prev.getLeft() : prev.getRight();
			double h = i == m - 1 ? Double.NaN : here.getSideStartHeight();
			if (Double.isNaN(h))
				h = i == m - 1 ? (left ? after.getLeft() : after.getRight()).getSideStartHeight() : there.getSideEndHeight();
			if (i == 0)
				h = there.getSideEndHeight();
			heights[i] = new double[] { h };
		}
		// where the track beside the lane's end has a run-off, the side there steps out from under it: the corner they share flat
		// (height 0, as the run-off's plan border is), else they'd meet at two heights with a crack between
		for (int end = 0; end < 2; end++)
		{
			Segment beside = end == 0 ? before : after;
			SegmentSide side = left ? beside.getLeft() : beside.getRight();
			double border = end == 0 ? endBorder(beside, left, context) : startBorder(beside, left, context);
			double h = end == 0 ? side.getSideEndHeight() : side.getSideStartHeight();
			if (border <= 0.01 || Double.isNaN(h))
				continue;
			if (end == 0)
				side.setSideEndHeight(0);
			else
				side.setSideStartHeight(0);
			heights[end == 0 ? 0 : m - 1][0] = 0;
		}
		// where the side steps out to the pit buildings and back, the corners there flat too: the narrower side's corner is
		// on the wider one's surface
		for (int i = 0; i < m; i++)
			if (!Double.isNaN(b[i].sideEnd) && Math.abs(b[i].sideEnd - b[i].side) > 0.01)
				heights[i][0] = 0;
		// the lane level across between its ends (the pits, their entry and exit are level): the side's heights were the
		// ground's at the barrier it reached before (a slope down to a wall 20 m out, say), which the lane, narrower, would
		// tilt by; the ends keep the track's beside them, so they meet it with no crack
		for (int i = 1; i < m - 1; i++)
		{
			double h = heights[i][0];
			if (!Double.isNaN(h) && Math.abs(h) > 0.001)
			{
				r.levelled++;
				r.levelledBy = Math.max(r.levelledBy, Math.abs(h));
			}
			heights[i][0] = 0;
		}
		// where each segment's barrier stood before the fit (its side's outer edge from the road's edge at its ends), and its
		// style: one the fit leaves far from the side's new edge isn't the lane's (below)
		double[][] outerBefore = new double[Math.max(0, m - 1)][];
		String[] barrierBefore = new String[Math.max(0, m - 1)];
		for (int i = 0; i + 1 < m; i++)
		{
			utils.circuit.GameSides.State g = utils.circuit.GameSides.of(segs.get(ks.get(i)), !left, context);
			double b0 = Double.isNaN(g.borderStartWidth) ? g.borderWidth : g.borderStartWidth;
			double b1 = Double.isNaN(g.borderEndWidth) ? g.borderWidth : g.borderEndWidth;
			outerBefore[i] = new double[] { b0 + g.sideStartWidth, b1 + g.sideEndWidth };
			barrierBefore[i] = g.barrierStyle;
		}
		// the segment past the fit takes its border from the one before it, the fit's last: what the game has there now set
		// on it, so its curb carries on past the pits
		keepBorder(after, left, context);
		for (int round = 0;; round++)
		{
			for (int i = 0; i + 1 < m; i++)
			{
				Segment s = segs.get(ks.get(i));
				boolean stall = stalls(b[i].along, bs, be, lap) && stalls(b[i + 1].along, bs, be, lap);
				// a run-off keeps its surface, and outside the stalls so does the side beyond it; unless the lane starts at the
				// side's inner edge at both ends, the run-off gone under it: the side is the lane
				boolean laneFills = b[i].gap - b[i].border <= 0.05 && b[i + 1].gap - b[i + 1].border <= 0.05;
				apply(s, left, b[i], b[i + 1], heights[i][0], heights[i + 1][0], runoff[i], grass,
					stall && boxes != null ? boxes : runoff[i] && !laneFills ? null : lane, curbs[i], runoffSurfaces[i], curbHeights[i], curbStyles[i],
					borderSurfaces[i]);
			}
			reshape(context);
			if (round == 40)
				break;
			java.util.Set<Integer> crossing = edgeCrossings(segs, ks, left);
			if (crossing.isEmpty())
				break;
			for (int i : crossing)
			{
				shorten(b[i], reach(b[i]) - Math.max(0.5, 0.1 * reach(b[i])));
				shorten(b[i + 1], reach(b[i + 1]) - Math.max(0.5, 0.1 * reach(b[i + 1])));
				r.cuts++;
			}
		}
		stage.accept("the lane, its entry and exit, the pit wall and the rails fitted" + (r.cuts > 0 ? " (sides cut back " + r.cuts + " times so their edges don't cross)" : ""));
		// away from the stalls, a barrier the side had that the fit moved off where it stood (a wall 20 m out at the foot of a
		// slope, now at the lane's edge), with no rail at the lane's edge, isn't the lane's: none there (the barriers' import's
		// own for a side with no barrier beside it), so it isn't built where nothing is
		// (a side with none already, invisible or the game's no barrier, as one cut short of a curve's center gets, left so)
		String gap = utils.circuit.BarrierSides.gapStyle(context), noBarrier = utils.circuit.BarrierSides.noBarrierStyle(context);
		for (int i = 0; gap != null && i + 1 < m; i++)
		{
			if (stalls(b[i].along, bs, be, lap) && stalls(b[i + 1].along, bs, be, lap) || gap.equals(barrierBefore[i])
				|| barrierBefore[i] != null && barrierBefore[i].equals(noBarrier))
				continue;
			if (railBeside(b[i]) || railBeside(b[i + 1]))
				continue;
			double end = Double.isNaN(b[i + 1].sideEnd) ? b[i + 1].side : b[i + 1].sideEnd;
			double moved = Math.max(Math.abs(b[i].border + b[i].side - outerBefore[i][0]), Math.abs(b[i + 1].border + end - outerBefore[i][1]));
			if (!(moved > BARRIER_MOVED))
				continue;
			SegmentSide side = left ? segs.get(ks.get(i)).getLeft() : segs.get(ks.get(i)).getRight();
			side.setBarrierStyle(gap);
			side.setBarrierWidth(0);
			side.setBarrierHeight(0);
			side.setBarrierSurface(null);
			side.setBarrierLocked(false);
			r.barriersCleared++;
		}
		if (r.barriersCleared > 0)
		{
			reshape(context);
			stage.accept(r.barriersCleared + (r.barriersCleared == 1 ? " barrier" : " barriers") + " the fit moved off where they stood taken out");
		}

		// the surfaces across the sides fitted, from the ground they're on (OpenStreetMap's surface areas and run-offs, as Import
		// features gives them): along the stalls the lane's asphalt is the pits', and ground no area covers keeps the side's surface
		if (barriersJson != null)
		{
			List<utils.circuit.RoadSurface.Ground> grounds = grounds(barriersJson, frame, name -> hasSurface(context, name));
			// the lane itself, from where it starts to its outer edge, is the lane's asphalt over any ground OpenStreetMap maps
			// across it (an outline made from the lane's line and width reaches over the grass beside it)
			if (lane != null)
				for (int i = 0; i + 1 < m; i++)
				{
					Across x0 = b[i], x1 = b[i + 1];
					if (!x0.measured || !x1.measured || x0.edge == null || x1.edge == null || !(x0.outer > x0.gap) || !(x1.outer > x1.gap))
						continue;
					double[][] quad = { at(x0, x0.gap), at(x1, x1.gap), at(x1, x1.outer), at(x0, x0.outer), at(x0, x0.gap) };
					List<double[][]> ways = new ArrayList<double[][]>();
					ways.add(quad);
					grounds.add(new utils.circuit.RoadSurface.Ground(lane, ways, true));
				}
			java.util.Map<Segment, Boolean> fitted = new java.util.IdentityHashMap<Segment, Boolean>();
			for (int i = 0; i + 1 < m; i++)
				fitted.put(segs.get(ks.get(i)), stalls(b[i].along, bs, be, lap) && stalls(b[i + 1].along, bs, be, lap));
			final String pitsSurface = boxes;
			List<utils.circuit.RoadSurface.SideSurface> sides = utils.circuit.RoadSurface.sideStrips(context, grounds,
				(s, right) -> right != left && fitted.containsKey(s),
				(s, g) -> pitsSurface != null && Boolean.TRUE.equals(fitted.get(s)) && "asphalt".equals(g) ? pitsSurface : g, true);
			utils.circuit.RoadSurface.applySideSurfaces(context, sides);
			for (utils.circuit.RoadSurface.SideSurface side : sides)
				if (!side.strips.isEmpty())
					r.stripped++;
			reshape(context);
			stage.accept("the sides fitted given the ground's surfaces");
		}

		// the pits
		Pits pits = context.getTrackData().getMainTrack().getPits();
		if (pits == null)
		{
			pits = new Pits();
			context.getTrackData().getMainTrack().setPits(pits);
		}
		int count = p.pits > 0 ? p.pits : Math.max(1, (int) Math.round(mod(be - bs, lap) / OsmPits.PIT_LENGTH));
		// a hair short, so the last pit ends at the end of the segment before the stop buildings one (GameTrack's 5 mm), not just past it
		double length = (mod(be - bs, lap) - 0.002) / count;
		// the pits' width: the boxes' part of the lane (wider along the stalls than before them), else half the lane
		// (the narrowest the lane is in the last stretch before them: it can widen for the boxes before the buildings start)
		double laneAlong = Double.NaN, laneBefore = Double.NaN;
		List<double[]> lanes = new ArrayList<double[]>();
		for (Across x : b)
		{
			if (stalls(x.along, bs, be, lap))
			{
				if (x.measured)
				{
					laneAlong = x.outer - x.gap;
					for (double[] l : lanes)
						if (l[0] >= x.along - BOXES_BEFORE && !(l[1] >= laneBefore))
							laneBefore = l[1];
					break;
				}
			}
			else if (x.measured)
				lanes.add(new double[] { x.along, x.outer - x.gap });
		}
		double boxWidth = laneAlong - laneBefore > 1.5 ? laneAlong - laneBefore : (Double.isNaN(laneAlong) ? p.laneWidth : laneAlong) / 2;
		// the box line: a line OSM has painted along the lane, else where the lane widens for the boxes; the game stops a car in
		// its pit within the pits' width of the side's outer edge, so the pits reach from the box line out to it (the garages)
		List<Double> lines = new ArrayList<Double>(), outers = new ArrayList<Double>();
		for (Across x : b)
			if (stalls(x.along, bs, be, lap) && x.measured)
			{
				outers.add(x.outer);
				if (!Double.isNaN(x.line))
					lines.add(x.line);
			}
		Collections.sort(lines);
		Collections.sort(outers);
		boolean lineMapped = lines.size() * 2 >= outers.size() && !lines.isEmpty();
		double boxLine = lineMapped ? lines.get(lines.size() / 2) : outers.isEmpty() ? Double.NaN : outers.get(outers.size() / 2) - boxWidth;
		double width = Double.isNaN(boxLine) ? boxWidth : Math.max(boxWidth, stallWidth - boxLine);
		r.boxLine = boxLine;
		r.boxLineMapped = lineMapped;
		r.fromBuildings = fromBuildings;
		r.outlineMadeFrom = p.outlineMade ? p.outlineMadeFrom : null;
		pits.setSide(p.side);
		pits.setEntry(segs.get(entry).getName());
		pits.setStart(startPiece.getName());
		pits.setStartBuildings(startPiece.getName());
		pits.setStopBuildings(endPiece.getName());
		pits.setEnd(endPiece.getName());
		pits.setExit(segs.get(exit).getName());
		pits.setMaxPits(count);
		pits.setLength(length);
		pits.setWidth(width);
		if (!Double.isNaN(p.speedLimit))
		{
			pits.setSpeedLimitValue(p.speedLimit);
			// OpenStreetMap's is in km/h: without units the game takes it as meters per second
			pits.setSpeedLimitUnits("kph");
		}
		reshape(context);
		stage.accept("the pits set (" + count + (count == 1 ? " pit)" : " pits)"));

		r.entry = segs.get(entry).getName();
		r.exit = segs.get(exit).getName();
		r.startBuildings = startPiece.getName();
		r.stopBuildings = endPiece.getName();
		r.pits = count;
		r.pitLength = length;
		r.pitWidth = width;
		if (unseen > 0)
			r.notes.add(String.format(Locale.US, "For %.0f m the lane runs where the track's sides can't follow it (past the center of a curve it cuts across): "
				+ "the sides there stop short of the curve's center and of each other (cut back %d times), so the lane isn't all on the track there.", unseen, r.cuts));
		else if (r.cuts > 0)
			r.notes.add(String.format(Locale.US, "Sides that would have crossed each other were cut back %d times.", r.cuts));
		if (r.runoffsRemoved > 0)
			r.notes.add(String.format(Locale.US, "The track's run-off on the pit side was taken away along %d segment%s of the pits, its surface not drivable (only asphalt, tarmac and concrete stay).",
				r.runoffsRemoved, r.runoffsRemoved == 1 ? "" : "s"));
		if (r.curbsRemoved > 0)
			r.notes.add(String.format(Locale.US, "The track's curb on the pit side was taken away along %d segment%s of the pits, OpenStreetMap mapping no kerb there.",
				r.curbsRemoved, r.curbsRemoved == 1 ? "" : "s"));
		if (r.wallAdded > 0)
			r.notes.add(String.format(Locale.US, "OpenStreetMap has no pit wall along %.0f m of the pits: one was put in there, against the lane "
				+ "(past the track's curb where OpenStreetMap maps one there), the lane starting past it where there was no room.", r.wallAdded));
		r.notes.add(String.format(Locale.US, "%s was split where the pit buildings start, and %s where they end (made one step, so the game's buildings stop there).",
			startPiece.getName(), endPiece.getName()));
		if (r.levelled > 0)
			r.notes.add(String.format(Locale.US, "The lane is level across between its ends: %d of its side heights were the ground's at the barrier the side reached "
				+ "before (up to %.2f m off level), and are level now.", r.levelled, r.levelledBy));
		if (r.barriersCleared == 1)
			r.notes.add(String.format(Locale.US, "1 segment on the pit side has no barrier now: its side became the lane's width, which left its barrier more than %.0f m "
				+ "from where it stood, with no rail at the lane's edge.", BARRIER_MOVED));
		else if (r.barriersCleared > 1)
			r.notes.add(String.format(Locale.US, "%d segments on the pit side have no barrier now: their sides became the lane's width, which left their barriers more "
				+ "than %.0f m from where they stood, with no rail at the lane's edge.", r.barriersCleared, BARRIER_MOVED));
		if (r.stripped > 0)
			r.notes.add(String.format(Locale.US, "%d of the sides fitted have strips across them with the surfaces of the ground OpenStreetMap maps there "
				+ "(its run-offs and surface areas, painted ones painted asphalt; along the stalls the lane's asphalt is the pits').", r.stripped));
		return r;
	}

	private static Result problem(Result r, String why)
	{
		r.problem = why;
		return r;
	}

	// ---- measuring

	/**
	 * @param lane the lane's line when the outline is the track's surface too
	 *            (OsmPits.Proposal.outlineShared): the outline is measured only
	 *            where the ray crosses it, between the outline's crossings (the lane's
	 *            edges), its outer one no more than SHARED_REACH past it; null for
	 *            an outline of the lane's own
	 */
	private static Across measure(Segment s, double along, boolean left, double[][] outline, double[][] lane, List<double[][]> barriers,
		List<double[][]> buildings, List<double[][]> markings)
	{
		Across x = new Across();
		x.along = along;
		Point3D[] q = s.getPoints();
		if (q == null || q.length < 4)
			return x;
		double[] e = left ? new double[] { q[0].x, q[0].y } : new double[] { q[3].x, q[3].y };
		double[] o = left ? new double[] { q[3].x, q[3].y } : new double[] { q[0].x, q[0].y };
		double ux = e[0] - o[0], uy = e[1] - o[1], un = Math.hypot(ux, uy);
		ux /= un;
		uy /= un;
		x.edge = e;
		x.out = new double[] { ux, uy };
		double[] from = { e[0] - 0.5 * ux, e[1] - 0.5 * uy }, to = { e[0] + REACH * ux, e[1] + REACH * uy };
		List<double[]> hits = crossings(from, to, outline, true);
		// past the crossings on the road's edge (ON_EDGE): inside the outline there, the lane starts at the edge
		double past = 0;
		for (double[] h : hits)
			if (Math.abs(h[0]) <= ON_EDGE)
				past = Math.max(past, h[0]);
		double probe = past + 0.3;
		for (double[] h : hits)
			if (h[0] > past + 0.01)
			{
				probe = Math.min(probe, (past + h[0]) / 2);
				break;
			}
		boolean inside = contains(outline, e[0] + probe * ux, e[1] + probe * uy);
		double[] gap = null, outer = null;
		if (inside)
		{
			gap = new double[] { 0, 1 };
			for (double[] h : hits)
				if (h[0] > past + 0.01 && h[0] > 0.3)
				{
					outer = h;
					break;
				}
		}
		else
			for (int k = 0; k < hits.size(); k++)
				if (hits.get(k)[0] > past + 0.01 && hits.get(k)[0] > 0.3)
				{
					gap = hits.get(k);
					outer = k + 1 < hits.size() ? hits.get(k + 1) : null;
					break;
				}
		if (gap != null && outer != null && gap[1] >= GRAZING && outer[1] >= GRAZING)
		{
			x.gap = gap[0];
			x.outer = outer[0];
			x.measured = true;
		}
		if (lane != null && x.measured)
		{
			// the lane's line between the edges found, the outer one near it: else they're the track's (another part of it)
			List<double[]> on = crossings(from, to, lane, false);
			double at = on.isEmpty() ? Double.NaN : on.get(0)[0];
			if (Double.isNaN(at) || at < x.gap - 0.5 || at > x.outer || x.outer - at > SHARED_REACH)
			{
				x.gap = Double.NaN;
				x.outer = Double.NaN;
				x.measured = false;
			}
		}
		for (double[][] line : barriers)
			for (double[] h : crossings(from, to, line, false))
			{
				double d = h[0];
				// (in the gap, or on the road's edge: ON_EDGE either side of it; or a little into the lane's outline, the lane
				// left wide enough past it, an outline reaching over the wall that bounds the lane)
				if (d > -ON_EDGE && !Double.isNaN(x.gap) && d < Math.max(x.gap, ON_EDGE) + WALL_INTO
					&& (Double.isNaN(x.outer) || d < x.outer - LANE_MIN) && (Double.isNaN(x.wall) || d < x.wall))
					x.wall = d;
				if (!Double.isNaN(x.outer) && d > x.outer + 0.3 && (Double.isNaN(x.rail) || d < x.rail))
					x.rail = d;
			}
		// the wall's back: the next line crossed within WALL_INTO past its face (an area's other side)
		if (!Double.isNaN(x.wall))
			for (double[][] line : barriers)
				for (double[] h : crossings(from, to, line, false))
					if (h[0] > x.wall + 0.05 && h[0] <= x.wall + WALL_INTO && (Double.isNaN(x.wallBack) || h[0] < x.wallBack))
						x.wallBack = h[0];
		if (!x.measured)
			return x;
		// the nearest building past the lane, and a line painted inside the lane (clear of its edges), the nearest its outer edge
		for (double[][] building : buildings)
			for (double[] h : crossings(from, to, building, true))
				if (h[0] > x.outer - 0.3 && (Double.isNaN(x.building) || h[0] < x.building))
					x.building = h[0];
		// a guard rail behind the building isn't the lane's
		if (!Double.isNaN(x.rail) && !Double.isNaN(x.building) && x.rail > x.building)
			x.rail = Double.NaN;
		for (double[][] marking : markings)
			for (double[] h : crossings(from, to, marking, false))
				if (h[0] > x.gap + 0.5 && h[0] < x.outer - 0.5 && h[1] >= GRAZING && (Double.isNaN(x.line) || h[0] > x.line))
					x.line = h[0];
		return x;
	}

	/**
	 * @return the outlines of the buildings ("building": building=*, building:part=*,
	 *         closed) or the lines painted on the ground ("marking": motorsport=marking)
	 *         in the download
	 */
	private static List<double[][]> tagged(String json, Imagery.Frame frame, String kind) throws java.io.IOException
	{
		List<double[][]> lines = new ArrayList<double[][]>();
		if (json == null)
			return lines;
		for (Object e : Json.array(Json.parse(json), "elements"))
		{
			Map<String, Object> tags = Json.object(e, "tags");
			if (tags == null || !"way".equals(Json.string(e, "type")))
				continue;
			boolean building = tags.get("building") != null || tags.get("building:part") != null;
			if ("building".equals(kind) ? !building : !"marking".equals(tags.get("motorsport")))
				continue;
			List<Object> geo = Json.array(e, "geometry");
			if (geo == null || geo.size() < ("building".equals(kind) ? 4 : 2))
				continue;
			double[][] xy = new double[geo.size()][];
			for (int i = 0; i < xy.length; i++)
				xy[i] = frame.xy(Json.number(geo.get(i), "lat"), Json.number(geo.get(i), "lon"));
			lines.add(xy);
		}
		return lines;
	}

	/** where the ray from a to b crosses the line (closed: a polygon), sorted: distance from the road's edge, and the sine of the angle */
	private static List<double[]> crossings(double[] a, double[] b, double[][] line, boolean closed)
	{
		List<double[]> d = new ArrayList<double[]>();
		double len = Math.hypot(b[0] - a[0], b[1] - a[1]);
		int count = closed ? line.length : line.length - 1;
		for (int i = 0; i < count; i++)
		{
			double[] q = line[i], e = line[(i + 1) % line.length];
			double den = (b[0] - a[0]) * (e[1] - q[1]) - (b[1] - a[1]) * (e[0] - q[0]);
			if (Math.abs(den) < 1e-12)
				continue;
			double t = ((q[0] - a[0]) * (e[1] - q[1]) - (q[1] - a[1]) * (e[0] - q[0])) / den;
			double u = ((q[0] - a[0]) * (b[1] - a[1]) - (q[1] - a[1]) * (b[0] - a[0])) / den;
			if (t >= 0 && t <= 1 && u >= 0 && u <= 1)
			{
				double el = Math.hypot(e[0] - q[0], e[1] - q[1]);
				d.add(new double[] { t * len - 0.5, Math.abs(den) / (len * Math.max(el, 1e-12)) });
			}
		}
		Collections.sort(d, (u, v) -> Double.compare(u[0], v[0]));
		return d;
	}

	private static boolean contains(double[][] poly, double x, double y)
	{
		boolean in = false;
		for (int i = 0, j = poly.length - 1; i < poly.length; j = i++)
			if ((poly[i][1] > y) != (poly[j][1] > y) && x < (poly[j][0] - poly[i][0]) * (y - poly[i][1]) / (poly[j][1] - poly[i][1]) + poly[i][0])
				in = !in;
		return in;
	}

	/**
	 * @return OpenStreetMap's areas of ground with a surface in the download (its
	 *         surface areas and run-offs, painted ones painted asphalt when the game
	 *         has it: Barriers.paintedAsphalt), in the editor's frame, as Import
	 *         features gives the sides their surfaces
	 */
	public static List<utils.circuit.RoadSurface.Ground> grounds(String json, Imagery.Frame frame, java.util.function.Predicate<String> has)
		throws java.io.IOException
	{
		List<utils.circuit.RoadSurface.Ground> grounds = new ArrayList<utils.circuit.RoadSurface.Ground>();
		for (Barriers.SurfaceArea a : Barriers.parseSurfaces(json))
		{
			List<double[][]> ways = new ArrayList<double[][]>();
			for (int i = 0; i < a.lat.size(); i++)
				ways.add(xy(frame, a.lat.get(i), a.lon.get(i)));
			grounds.add(new utils.circuit.RoadSurface.Ground(a.gameSurface(has), ways));
		}
		for (Barriers.Runoff r : Barriers.parseRunoffs(json))
			if (r.area)
			{
				List<double[][]> ways = new ArrayList<double[][]>();
				ways.add(xy(frame, r.lat, r.lon));
				grounds.add(new utils.circuit.RoadSurface.Ground(r.gameSurface(has), ways));
			}
		return grounds;
	}

	private static double[][] xy(Imagery.Frame frame, double[] lat, double[] lon)
	{
		double[][] points = new double[lat.length][];
		for (int i = 0; i < points.length; i++)
			points[i] = frame.xy(lat[i], lon[i]);
		return points;
	}

	/** @return whether the game's surfaces have this one */
	private static boolean hasSurface(TrackContext context, String name)
	{
		for (utils.circuit.Surface surface : context.getDefaultSurfaces())
			if (name.equals(surface.getName()))
				return true;
		return false;
	}

	/** OSM's barriers that stand: walls and guard rails, not kerbs or a fence of no material */
	private static List<double[][]> barriers(String json, Imagery.Frame frame) throws java.io.IOException
	{
		List<double[][]> lines = new ArrayList<double[][]>();
		if (json == null)
			return lines;
		for (Object e : Json.array(Json.parse(json), "elements"))
		{
			Map<String, Object> tags = Json.object(e, "tags");
			if (tags == null || !"way".equals(Json.string(e, "type")))
				continue;
			Object bar = tags.get("barrier");
			if (bar == null || "kerb".equals(bar) || "fence".equals(bar) && tags.get("material") == null)
				continue;
			List<Object> geo = Json.array(e, "geometry");
			if (geo == null || geo.size() < 2)
				continue;
			double[][] xy = new double[geo.size()][];
			for (int i = 0; i < xy.length; i++)
				xy[i] = frame.xy(Json.number(geo.get(i), "lat"), Json.number(geo.get(i), "lon"));
			lines.add(xy);
		}
		return lines;
	}

	/** @return the last segment start the outline is beside the track at, going one way from k, over up to MAX_UNSEEN where it isn't */
	private static int walk(Across[] a, double[] st, int k, int step, int n)
	{
		int last = k;
		double unseen = 0, walked = 0;
		for (int i = 1; i < n; i++)
		{
			int j = ((k + step * i) % n + n) % n;
			int s = step > 0 ? (j - 1 + n) % n : j;
			double len = st[s + 1] - st[s];
			walked += len;
			if (a[j].measured)
			{
				last = j;
				unseen = 0;
			}
			else if ((unseen += len) > MAX_UNSEEN)
				break;
			if (walked > 2000)
				break;
		}
		return last;
	}

	// ---- widths

	private interface Get
	{
		double get(Across x);
	}

	private interface Put
	{
		void put(Across x, double v);
	}

	/** the values that are NaN in [from, to), along the lap between their neighbours that aren't */
	private static void fill(Across[] b, int from, int to, Get get, Put put)
	{
		double[] v = new double[b.length];
		for (int i = 0; i < b.length; i++)
			v[i] = get.get(b[i]);
		for (int i = from; i < to; i++)
		{
			if (!Double.isNaN(v[i]))
				continue;
			int lo = i - 1, hi = i + 1;
			while (lo >= 0 && Double.isNaN(v[lo]))
				lo--;
			while (hi < b.length && Double.isNaN(v[hi]))
				hi++;
			double value = lo < 0 && hi >= b.length ? Double.NaN : lo < 0 ? v[hi] : hi >= b.length ? v[lo]
				: v[lo] + (v[hi] - v[lo]) * (b[i].along - b[lo].along) / (b[hi].along - b[lo].along);
			put.put(b[i], value);
		}
	}

	/** @return whether OpenStreetMap has a rail just past the lane's edge here, near enough to be the lane's (MAX_RAIL) */
	private static boolean railBeside(Across x)
	{
		double past = x.rail - x.outer;
		return x.measured && past > 0.3 && past < MAX_RAIL;
	}

	private static boolean stalls(double along, double bs, double be, double lap)
	{
		return mod(along - bs, lap) <= mod(be - bs, lap) + 0.01 || mod(along - bs, lap) >= lap - 0.01;
	}

	/** stops the side, its border and barrier at total from the road's edge */
	private static void shorten(Across x, double total)
	{
		total = Math.max(0, total - x.barrier);
		if (x.border + x.side <= total)
			return;
		if (total < x.border)
		{
			x.border = total;
			x.side = 0;
		}
		else
			x.side = total - x.border;
	}

	/** cuts back sides whose rays (road's edge to barrier) cross, or cross the barrier between two others; @return how many cuts */
	private static int uncross(Across[] b)
	{
		int cuts = 0;
		for (int round = 0; round < 500; round++)
		{
			boolean any = false;
			for (int i = 0; i < b.length; i++)
				for (int j = i + 1; j < b.length; j++)
				{
					Across u = b[i], v = b[j];
					if (v.along - u.along > 300)
						continue;
					double[] x = cross(u.edge, u.out, reach(u), v.edge, v.out, reach(v));
					if (x == null)
						continue;
					// the one that crosses further out gives way: the other keeps its run-off and lane
					if (x[0] >= x[1])
						shorten(u, x[0] - MARGIN);
					else
						shorten(v, x[1] - MARGIN);
					any = true;
					cuts++;
				}
			for (int i = 0; i + 1 < b.length; i++)
			{
				double[] p0 = end(b[i]), p1 = end(b[i + 1]);
				double[] d = { p1[0] - p0[0], p1[1] - p0[1] };
				for (int j = 0; j < b.length; j++)
				{
					if (j == i || j == i + 1 || Math.abs(b[j].along - b[i].along) > 300)
						continue;
					double[] x = cross(p0, d, 1, b[j].edge, b[j].out, reach(b[j]));
					if (x == null)
						continue;
					shorten(b[j], x[1] - MARGIN);
					any = true;
					cuts++;
				}
			}
			// corners of sides apart along the track that end up together (cut back to near one center): apart, since each
			// gets its height from its own road's edge and the game builds a step between them (TrackChecker's SEAM_NEAR)
			for (int i = 0; i < b.length; i++)
				for (int j = i + 2; j < b.length; j++)
				{
					double[] p = corner(b[i]), q = corner(b[j]);
					if (Math.hypot(p[0] - q[0], p[1] - q[1]) >= CORNERS_APART)
						continue;
					Across far = b[i].border + b[i].side >= b[j].border + b[j].side ? b[i] : b[j];
					shorten(far, reach(far) - CORNERS_APART);
					any = true;
					cuts++;
				}
			if (!any)
				break;
		}
		return cuts;
	}

	/** the side's outer corner */
	private static double[] corner(Across x)
	{
		double l = x.border + x.side;
		return new double[] { x.edge[0] + x.out[0] * l, x.edge[1] + x.out[1] * l };
	}

	private static double reach(Across x)
	{
		return x.border + x.side + x.barrier;
	}

	private static double[] end(Across x)
	{
		double l = reach(x);
		return new double[] { x.edge[0] + x.out[0] * l, x.edge[1] + x.out[1] * l };
	}

	/** where p + s d (0 < s < l) meets q + u e (0 < u < m, e a unit vector): {s |d|, u}, or null */
	private static double[] cross(double[] p, double[] d, double l, double[] q, double[] e, double m)
	{
		double den = d[0] * e[1] - d[1] * e[0];
		if (Math.abs(den) < 1e-9)
			return null;
		double wx = q[0] - p[0], wy = q[1] - p[1];
		double s = (wx * e[1] - wy * e[0]) / den, u = (wx * d[1] - wy * d[0]) / den;
		if (s <= 1e-6 || u <= 1e-6 || s >= l - 1e-6 || u >= m - 1e-6)
			return null;
		return new double[] { s * Math.hypot(d[0], d[1]), u };
	}

	/**
	 * one segment's pit side: the border from x0 to x1, the side, the side's heights at its ends, and the border's strips
	 * (BorderStrip): a run-off's kerb (its own curb, no wider than the border) and its plan out to the border's edge, the pit
	 * wall where OSM has it in between, the lane's plan beyond it
	 *
	 * @param curb the run-off's kerb widths at the segment's ends (0 for none)
	 * @param runoffSurface the run-off's surface, beyond its kerb (null: the border's)
	 * @param curbHeight the curb's heights at the segment's ends as they were (its own slice keeps them)
	 * @param curbStyle the border's style as it was (a curb keeps it)
	 * @param borderSurface the border's surface as it was (a curb's, left on a run-off whose curb goes, becomes the grass)
	 */
	private static void apply(Segment s, boolean left, Across x0, Across x1, double h0, double h1, boolean runoff, String border, String surface,
		double[] curb, String runoffSurface, double[] curbHeight, String curbStyle, String borderSurface)
	{
		SegmentSide side = left ? s.getLeft() : s.getRight();
		// (a run-off's kerb, or the track's plain curb: the border stays a curb, its own slice the curb,
		// unless the fit leaves the border no room for it at either end)
		boolean kerb = Math.min(curb[0], x0.border) > 0.01 || Math.min(curb[1], x1.border) > 0.01;
		if (!kerb)
			side.setBorderStyle("plan");
		else if (curbStyle != null)
			side.setBorderStyle(curbStyle);
		// (a run-off keeps its surface, a curb its surface and height: the curb's heights set on it, as they were; a plan's
		// height 0 at both ends, as a height not set on it would carry on from a curb before it, and a curb's surface left
		// on it, the curb gone, the grass's)
		if (!kerb)
		{
			side.setBorderHeight(Double.NaN);
			side.setBorderStartHeight(0);
			side.setBorderEndHeight(0);
			if (border != null && (!runoff || borderSurface != null && borderSurface.startsWith("curb")))
				side.setBorderSurface(border);
		}
		else if (kerb && curbHeight != null && !Double.isNaN(curbHeight[0]) && !Double.isNaN(curbHeight[1]))
		{
			side.setBorderHeight(Double.NaN);
			side.setBorderStartHeight(curbHeight[0]);
			side.setBorderEndHeight(curbHeight[1]);
		}
		side.setBorderWidth(Double.NaN);
		side.setBorderStartWidth(x0.border);
		side.setBorderEndWidth(x1.border);
		side.setSideStartWidth(x0.side);
		side.setSideEndWidth(Double.isNaN(x1.sideEnd) ? x1.side : x1.sideEnd);
		side.setSideStartHeight(h0);
		side.setSideEndHeight(h1);
		if (surface != null)
			side.setSideSurface(surface);
		// the kerb no wider than the border, then the wall where OSM has it, inside the border at both ends and past the kerb,
		// then the plan out to the border's edge
		double c0 = kerb ? Math.min(curb[0], x0.border) : 0, c1 = kerb ? Math.min(curb[1], x1.border) : 0;
		double w0 = Double.isNaN(x0.wallAt) ? x1.wallAt : x0.wallAt, w1 = Double.isNaN(x1.wallAt) ? x0.wallAt : x1.wallAt;
		// (as thick as it is at each end: OpenStreetMap's area, or the default)
		double t0 = wallThickness(Double.isNaN(x0.wallAt) ? x1 : x0), t1 = wallThickness(Double.isNaN(x1.wallAt) ? x0 : x1);
		boolean wall = !Double.isNaN(w0) && Math.min(x0.border - t0 - w0, x1.border - t1 - w1) >= 0 && Math.min(w0 - c0, w1 - c1) >= 0;
		java.util.List<utils.circuit.BorderStrip> strips = new java.util.ArrayList<utils.circuit.BorderStrip>();
		String plan = kerb ? runoffSurface : null;
		if (wall && kerb)
			strips.add(new utils.circuit.BorderStrip(null, round(c0), round(c1), round(w0 - c0), round(w1 - c1), Double.NaN, Double.NaN, plan, null,
				Double.NaN, null, null));
		if (wall)
		{
			utils.circuit.BorderStrip w = new utils.circuit.BorderStrip(utils.circuit.BorderStrip.WALL, t0, t1, null);
			strips.add(kerb ? w : w.withDistances(round(w0), round(w1)));
		}
		if (wall || kerb)
		{
			utils.circuit.BorderStrip fill = new utils.circuit.BorderStrip(null, Double.NaN, Double.NaN, plan);
			strips.add(kerb && !wall ? fill.withDistances(round(c0), round(c1)) : fill);
		}
		side.setBorderStrips(strips);
	}

	/**
	 * the side's border as the game has it now set on the side itself, where it takes it from the side before: its style,
	 * surface and end (its start goes on from the side before)
	 */
	private static void keepBorder(Segment segment, boolean left, TrackContext context)
	{
		SegmentSide side = left ? segment.getLeft() : segment.getRight();
		utils.circuit.GameSides.State g = utils.circuit.GameSides.of(segment, !left, context);
		if (side.getBorderStyle() == null || side.getBorderStyle().isEmpty())
			side.setBorderStyle(g.borderStyle);
		if (side.getBorderSurface() == null || side.getBorderSurface().isEmpty())
			side.setBorderSurface(g.borderSurface);
		if (!context.getVariableBorderWidth())
		{
			if (Double.isNaN(side.getBorderWidth()))
				side.setBorderWidth(g.borderWidth);
		}
		// (the end only: its start carries on from the fit's end, the border widening back to what it was along it)
		else if (Double.isNaN(side.getBorderWidth()) && Double.isNaN(side.getBorderEndWidth()))
			side.setBorderEndWidth(g.borderEndWidth);
		if (Double.isNaN(side.getBorderHeight()) && Double.isNaN(side.getBorderEndHeight()))
			side.setBorderEndHeight(g.borderEndHeight);
	}

	/** to a millimetre */
	private static double round(double v)
	{
		return Math.round(v * 1000) / 1000.0;
	}

	/** the side's outer corner of each step: left 8 and 9, right 20 and 21 (Segment's LEFT_SIDE_START_LEFT and on) */
	private static final int	LEFT_CORNER	= 8, RIGHT_CORNER = 20;

	/**
	 * Deletes the pits: the pit side from the pit entry to the exit gets the border, side and barrier the track has just
	 * before the entry (no strips: no pit wall, lane or boxes; the barrier not locked), the segment after the exit keeps
	 * what it has, and the track has no pits (Properties > Pits: no side, segments, number or size; the pits' style,
	 * indicator and speed limit kept). Import features can then match that side too.
	 *
	 * @param context the track
	 * @param redraw redraws the track's view after an undo or redo
	 * @return the undo step, null when the track has no pits to delete
	 */
	public static utils.undo.UndoInterface deletePits(TrackContext context, Runnable redraw)
	{
		Pits pits = context.getTrackData().getMainTrack().getPits();
		if (pits == null || pits.getSide() == null || context.getTrackData().getSegments().isEmpty())
			return null;
		utils.undo.UndoPitGeneration undo = new utils.undo.UndoPitGeneration(context, redraw);
		clearPits(context);
		undo.captureAfter();
		return undo;
	}

	/** deletePits' work, without the undo step: the track with no pits after */
	static void clearPits(TrackContext editorFrame)
	{
		List<Segment> segs = editorFrame.getTrackData().getSegments();
		Pits pits = editorFrame.getTrackData().getMainTrack().getPits();
		if (pits == null || pits.getSide() == null || segs.isEmpty())
			return;
		String from = pits.getEntry() != null ? pits.getEntry() : pits.getStart(), to = pits.getExit() != null ? pits.getExit() : pits.getEnd();
		int first = -1, last = -1, n = segs.size();
		for (int i = 0; i < n; i++)
		{
			if (segs.get(i).getName().equals(from))
				first = i;
			if (segs.get(i).getName().equals(to))
				last = i;
		}
		if (first >= 0 && last >= 0)
		{
			boolean right = "right".equals(pits.getSide());
			Segment before = segs.get((first - 1 + n) % n), after = segs.get((last + 1) % n);
			utils.circuit.GameSides.State was = utils.circuit.GameSides.of(before, right, editorFrame);
			utils.circuit.GameSides.State next = utils.circuit.GameSides.of(after, right, editorFrame);
			boolean variable = editorFrame.getVariableBorderWidth();
			// the side's heights from the one before the entry's end to the one after the exit's start, along the way (one
			// where only one is set, none where neither is): no crack at either end
			SegmentSide b0 = right ? before.getRight() : before.getLeft(), a0 = right ? after.getRight() : after.getLeft();
			double h0 = b0.getSideEndHeight(), h1 = a0.getSideStartHeight();
			if (Double.isNaN(h0))
				h0 = h1;
			if (Double.isNaN(h1))
				h1 = h0;
			// and the border's and side's widths the same way, from the one before's to the one after's own start (else
			// the one before's: what the segment after takes from the exit)
			double bw0 = variable ? was.borderEndWidth : was.borderWidth, bw1 = variable ? a0.getBorderStartWidth() : a0.getBorderWidth();
			if (Double.isNaN(bw1) && variable)
				bw1 = a0.getBorderWidth();
			if (Double.isNaN(bw1))
				bw1 = bw0;
			double sw0 = was.sideEndWidth, sw1 = a0.getSideStartWidth();
			if (Double.isNaN(sw1))
				sw1 = sw0;
			double[] starts = starts(segs);
			double total = 0;
			for (int i = first; ; i = (i + 1) % n)
			{
				total += starts[i + 1] - starts[i];
				if (i == last)
					break;
			}
			double along = 0;
			for (int i = first; ; i = (i + 1) % n)
			{
				SegmentSide side = right ? segs.get(i).getRight() : segs.get(i).getLeft();
				side.setBorderStrips(null);
				side.setBorderStyle(was.borderStyle);
				side.setBorderSurface(was.borderSurface);
				side.setBorderHeight(Double.NaN);
				side.setBorderStartHeight(was.borderEndHeight);
				side.setBorderEndHeight(was.borderEndHeight);
				double t0 = total > 0 ? along / total : 0;
				along += starts[i + 1] - starts[i];
				double t1 = total > 0 ? along / total : 1;
				if (variable)
				{
					side.setBorderWidth(Double.NaN);
					side.setBorderStartWidth(cm(bw0 + (bw1 - bw0) * t0));
					side.setBorderEndWidth(cm(bw0 + (bw1 - bw0) * t1));
				}
				else
					side.setBorderWidth(was.borderWidth);
				side.setSideStartWidth(cm(sw0 + (sw1 - sw0) * t0));
				side.setSideEndWidth(cm(sw0 + (sw1 - sw0) * t1));
				side.setSideStartHeight(Double.isNaN(h0) ? Double.NaN : Math.round((h0 + (h1 - h0) * t0) * 1000) / 1000.0);
				side.setSideEndHeight(Double.isNaN(h0) ? Double.NaN : Math.round((h0 + (h1 - h0) * t1) * 1000) / 1000.0);
				side.setSideSurface(was.sideSurface);
				side.setStrips(null);
				side.setBarrierStyle(was.barrierStyle);
				side.setBarrierWidth(was.barrierWidth);
				side.setBarrierHeight(was.barrierHeight);
				side.setBarrierSurface(was.barrierSurface);
				side.setBarrierLocked(false);
				if (i == last)
					break;
			}
			// the segment after the exit as it was: what it took from the exit set on it (its widths' and heights' ends: their
			// starts go on from the exit's end, as the track has it before the pits now)
			SegmentSide side = right ? after.getRight() : after.getLeft();
			if (side.getBorderStyle() == null || side.getBorderStyle().isEmpty())
				side.setBorderStyle(next.borderStyle);
			if (side.getBorderSurface() == null || side.getBorderSurface().isEmpty())
				side.setBorderSurface(next.borderSurface);
			if (variable && Double.isNaN(side.getBorderWidth()))
			{
				if (Double.isNaN(side.getBorderEndWidth()))
					side.setBorderEndWidth(next.borderEndWidth);
				if (Double.isNaN(side.getBorderHeight()) && Double.isNaN(side.getBorderEndHeight()))
					side.setBorderEndHeight(next.borderEndHeight);
			}
			else if (!variable && Double.isNaN(side.getBorderWidth()))
				side.setBorderWidth(next.borderWidth);
			if (Double.isNaN(side.getSideEndWidth()))
				side.setSideEndWidth(next.sideEndWidth);
			if (side.getSideSurface() == null || side.getSideSurface().isEmpty())
				side.setSideSurface(next.sideSurface);
			if (side.getBarrierStyle() == null || side.getBarrierStyle().isEmpty())
				side.setBarrierStyle(next.barrierStyle);
		}
		clearPitsProperties(pits);
	}

	/**
	 * Properties > Pits with no pits: no side, no segments for them, nor their number and size (their style, indicator and
	 * speed limit kept, for pits made again)
	 */
	public static void clearPitsProperties(Pits pits)
	{
		pits.setSide(null);
		pits.setEntry(null);
		pits.setStart(null);
		pits.setStartBuildings(null);
		pits.setStopBuildings(null);
		pits.setEnd(null);
		pits.setExit(null);
		pits.setMaxPits(Integer.MAX_VALUE);
		pits.setWidth(Double.NaN);
		pits.setLength(Double.NaN);
	}

	/** to a centimetre */
	private static double cm(double v)
	{
		return Math.round(v * 100) / 100.0;
	}

	/** how much of a segment's road edge needs an OpenStreetMap kerb beside it for its curb to stay (osmKerbs) */
	private static final double	KERB_FOUND	= 0.5;

	/**
	 * @return for each segment of the fit (ks' but the last), whether OpenStreetMap maps a kerb (Barriers.parseKerbs) along
	 *         the pit side's road edge there: beside at least KERB_FOUND of it, within RoadSurface.KERB_REACH out from the
	 *         edge (RoadSurface.INSIDE in); none without the features' download
	 */
	private static boolean[] osmKerbs(List<Segment> segs, List<Integer> ks, boolean left, String barriersJson, Imagery.Frame frame)
		throws java.io.IOException
	{
		List<double[][]> kerbs = new ArrayList<double[][]>();
		List<Boolean> areas = new ArrayList<Boolean>();
		if (barriersJson != null)
			for (Barriers.Kerb k : Barriers.parseKerbs(barriersJson))
			{
				kerbs.add(xy(k.lat, k.lon, frame));
				areas.add(k.area);
			}
		return besideEdge(segs, ks, left, kerbs, areas, utils.circuit.RoadSurface.KERB_REACH);
	}

	/** @return whether cars can drive on the game's surface: asphalt, tarmac or concrete (their variants: asphalt-lines...) */
	static boolean drivable(String surface)
	{
		if (surface == null)
			return false;
		String s = surface.toLowerCase(Locale.ROOT);
		return s.startsWith("asphalt") || s.startsWith("tarmac") || s.startsWith("concrete");
	}

	/** @return the points in the editor's frame */
	private static double[][] xy(double[] lat, double[] lon, Imagery.Frame frame)
	{
		double[][] xy = new double[lat.length][];
		for (int i = 0; i < xy.length; i++)
			xy[i] = frame.xy(lat[i], lon[i]);
		return xy;
	}

	/**
	 * @return for each segment of the fit (ks' but the last), whether one of the shapes (lines, or areas' outlines) is
	 *         beside at least KERB_FOUND of the pit side's road edge there: an area over the edge, or a line or an outline
	 *         crossed from RoadSurface.INSIDE inside the edge out to reach past it
	 */
	private static boolean[] besideEdge(List<Segment> segs, List<Integer> ks, boolean left, List<double[][]> kerbs, List<Boolean> areas, double reach)
	{
		boolean[] found = new boolean[Math.max(0, ks.size() - 1)];
		if (kerbs.isEmpty())
			return found;
		final int edge = left ? 0 : 3, edgeEnd = left ? 1 : 2, other = left ? 3 : 0;
		double in = utils.circuit.RoadSurface.INSIDE;
		for (int i = 0; i < found.length; i++)
		{
			Segment s = segs.get(ks.get(i));
			Point3D[] q = s.getPoints();
			if (q == null || s.nbSteps <= 0 || q.length % s.nbSteps != 0)
				continue;
			int stride = q.length / s.nbSteps, looked = 0, beside = 0;
			for (int step = 0; step < s.nbSteps; step++)
			{
				Point3D a = q[step * stride + edge], b = q[step * stride + edgeEnd], o = q[step * stride + other];
				double ex = (a.x + b.x) / 2, ey = (a.y + b.y) / 2;
				// out: away from the road, across from the other edge's start
				double ux = a.x - o.x, uy = a.y - o.y, ul = Math.hypot(ux, uy);
				if (ul < 1e-6)
					continue;
				ux /= ul;
				uy /= ul;
				looked++;
				double ox = ex - ux * in, oy = ey - uy * in, px = ex + ux * reach, py = ey + uy * reach;
				for (int k = 0; k < kerbs.size(); k++)
				{
					double[][] line = kerbs.get(k);
					boolean hit = areas.get(k) && (inside(line, ex + ux * 0.25, ey + uy * 0.25) || inside(line, ox, oy));
					for (int j = 0; !hit && j + 1 < line.length; j++)
						hit = crosses(ox, oy, px, py, line[j], line[j + 1]);
					if (hit)
					{
						beside++;
						break;
					}
				}
			}
			found[i] = looked > 0 && beside >= KERB_FOUND * looked;
		}
		return found;
	}

	/** @return whether (x, y) is inside the closed ring */
	private static boolean inside(double[][] ring, double x, double y)
	{
		boolean in = false;
		for (int i = 0, j = ring.length - 1; i < ring.length; j = i++)
			if ((ring[i][1] > y) != (ring[j][1] > y) && x < ring[j][0] + (y - ring[j][1]) * (ring[i][0] - ring[j][0]) / (ring[i][1] - ring[j][1]))
				in = !in;
		return in;
	}

	/** @return whether the segment (ax, ay)-(bx, by) crosses the segment p-q */
	private static boolean crosses(double ax, double ay, double bx, double by, double[] p, double[] q)
	{
		double dx = bx - ax, dy = by - ay, ex = q[0] - p[0], ey = q[1] - p[1], den = dx * ey - dy * ex;
		if (Math.abs(den) < 1e-12)
			return false;
		double t = ((p[0] - ax) * ey - (p[1] - ay) * ex) / den, u = ((p[0] - ax) * dy - (p[1] - ay) * dx) / den;
		return t >= 0 && t <= 1 && u >= 0 && u <= 1;
	}

	/**
	 * @return the lane's boundaries (indexes into ks) at the start of each segment
	 *         whose side's outer edge, step by step (the terrain's edge, as trackgen
	 *         has it), crosses another segment's there
	 */
	private static java.util.Set<Integer> edgeCrossings(List<Segment> segs, List<Integer> ks, boolean left)
	{
		List<double[]> points = new ArrayList<double[]>();
		List<Integer> owners = new ArrayList<Integer>();
		int corner = left ? LEFT_CORNER : RIGHT_CORNER;
		for (int i = 0; i + 1 < ks.size(); i++)
		{
			Segment s = segs.get(ks.get(i));
			Point3D[] q = s.getPoints();
			if (q == null || s.nbSteps <= 0 || q.length % s.nbSteps != 0)
				continue;
			// a side with no barrier is left out of the terrain's edge: trackgen joins its neighbours across it
			if ("no barrier".equals((left ? s.getLeft() : s.getRight()).getBarrierStyle()))
				continue;
			int stride = q.length / s.nbSteps;
			for (int step = 0; step < s.nbSteps; step++)
			{
				Point3D a = q[step * stride + corner], b = q[step * stride + corner + 1];
				points.add(new double[] { a.x, a.y });
				owners.add(i);
				points.add(new double[] { b.x, b.y });
				owners.add(i);
			}
		}
		java.util.Set<Integer> crossing = new java.util.TreeSet<Integer>();
		// corners of segments apart along the track that are together: each gets its height from its own road's edge
		List<double[]> corners = new ArrayList<double[]>();
		for (int i = 0; i + 1 < ks.size(); i++)
		{
			Segment s = segs.get(ks.get(i));
			Point3D[] q = s.getPoints();
			if (q == null || s.nbSteps <= 0 || q.length % s.nbSteps != 0)
				continue;
			int stride = q.length / s.nbSteps;
			Point3D a = q[corner], b = q[(s.nbSteps - 1) * stride + corner + 1];
			corners.add(new double[] { i, a.x, a.y, i });
			corners.add(new double[] { i, b.x, b.y, i + 1 });
		}
		for (int u = 0; u < corners.size(); u++)
			for (int v = u + 1; v < corners.size(); v++)
			{
				double[] c = corners.get(u), d = corners.get(v);
				if (Math.abs(c[0] - d[0]) < 2 || Math.hypot(c[1] - d[1], c[2] - d[2]) >= CORNERS_APART)
					continue;
				crossing.add((int) c[0]);
				crossing.add((int) d[0]);
			}
		int n = points.size();
		for (int a = 0; a + 1 < n; a++)
			for (int c = a + 2; c + 1 < n; c++)
			{
				if (owners.get(a).equals(owners.get(c)))
					continue;
				if (segmentsCross(points.get(a), points.get(a + 1), points.get(c), points.get(c + 1)))
				{
					crossing.add(owners.get(a));
					crossing.add(owners.get(c));
				}
			}
		return crossing;
	}

	private static boolean segmentsCross(double[] p, double[] q, double[] r, double[] t)
	{
		double d1 = side(r, t, p), d2 = side(r, t, q), d3 = side(p, q, r), d4 = side(p, q, t);
		return (d1 > 1e-9 && d2 < -1e-9 || d1 < -1e-9 && d2 > 1e-9) && (d3 > 1e-9 && d4 < -1e-9 || d3 < -1e-9 && d4 > 1e-9);
	}

	private static double side(double[] a, double[] b, double[] c)
	{
		return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
	}

	private static double startBorder(Segment s, boolean left, TrackContext c)
	{
		return left ? s.getValidLeftBorderWidth(c) : s.getValidRightBorderWidth(c);
	}

	private static double endBorder(Segment s, boolean left, TrackContext c)
	{
		return left ? s.getValidLeftBorderEndWidth(c) : s.getValidRightBorderEndWidth(c);
	}

	private static double startSide(Segment s, boolean left, TrackContext c)
	{
		return left ? s.getValidLeftSideStartWidth(c) : s.getValidRightSideStartWidth(c);
	}

	private static double endSide(Segment s, boolean left, TrackContext c)
	{
		return left ? s.getValidLeftSideEndWidth(c) : s.getValidRightSideEndWidth(c);
	}

	private static double barrierWidth(Segment s, boolean left, TrackContext c)
	{
		double w = left ? s.getValidLeftBarrierWidth(c) : s.getValidRightBarrierWidth(c);
		return Double.isNaN(w) ? 0 : w;
	}

	private static String surface(TrackContext context, String name)
	{
		return RoadTexture.findSurface(context, name) != null ? name : null;
	}

	// ---- the segments

	/** @return the segment that starts at along: the piece split off there, or the one already starting there */
	private static Segment pieceAt(TrackContext context, double along)
	{
		List<Segment> segs = context.getTrackData().getSegments();
		double[] st = starts(segs);
		for (int i = 0; i < segs.size(); i++)
		{
			if (Math.abs(st[i] - along) < 0.05)
				return segs.get(i);
			if (st[i] < along && st[i + 1] > along)
			{
				if (st[i + 1] - along < 0.05)
					return segs.get((i + 1) % segs.size());
				Segment s = segs.get(i);
				Segment piece = new utils.circuit.SegmentSplitter(context).splitAtFraction(s, (along - st[i]) / (st[i + 1] - st[i]));
				reshape(context);
				return piece;
			}
		}
		return null;
	}

	private static double formulaLength(Segment s)
	{
		return utils.circuit.SegmentSplitter.formulaLength(s);
	}

	private static double[] starts(List<Segment> segs)
	{
		return utils.circuit.BarrierSides.segmentStarts((utils.SegmentVector) segs);
	}

	private static double mod(double v, double lap)
	{
		return ((v % lap) + lap) % lap;
	}

	/**
	 * @return how thick the pit wall is at a boundary: from its face to its back where
	 *         OpenStreetMap maps both (an area, or two lines), at least the default
	 */
	private static double wallThickness(Across x)
	{
		double width = utils.circuit.BorderStrip.DEFAULT_WALL_WIDTH;
		if (Double.isNaN(x.wallAt) || Double.isNaN(x.wallBack))
			return width;
		return Math.max(width, Math.min(WALL_INTO, Math.round((x.wallBack - x.wallAt) * 100) / 100.0));
	}

	/** @return the point this far out from the road's edge at a boundary, along its ray */
	private static double[] at(Across x, double d)
	{
		return new double[] { x.edge[0] + d * x.out[0], x.edge[1] + d * x.out[1] };
	}

	private static Across copy(Across a)
	{
		Across x = new Across();
		x.along = a.along;
		x.gap = a.gap;
		x.outer = a.outer;
		x.wall = a.wall;
		x.wallBack = a.wallBack;
		x.rail = a.rail;
		x.measured = a.measured;
		x.edge = a.edge;
		x.out = a.out;
		x.building = a.building;
		x.line = a.line;
		return x;
	}

	/** the segments' values and shapes, as the 2D view works them out */
	public static void reshape(TrackContext context)
	{
		context.getTrackData().calculateSegmentValues(context);
		utils.Properties.getInstance().setCurrentA(0);
		utils.Properties.getInstance().setCurrentY(0);
		utils.Properties.getInstance().setCurrentX(0);
		int i = 0;
		for (Segment segment : context.getTrackData().getSegments())
		{
			segment.setCount(++i);
			try
			{
				segment.calcShape(context);
			}
			catch (Exception e)
			{
				// a segment that can't be shaped is left as it is: the checker says why
			}
		}
	}
}
