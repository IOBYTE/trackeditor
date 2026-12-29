/*
 *   GameSides.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils.circuit;

import java.util.ArrayList;

import utils.GameType;
import utils.check.TrackContext;

/**
 * The side, border and barrier values the game uses for a segment.
 *
 * Follows the track loader (trackv1 track4.cpp, InitSides and AddSides), which
 * works through the segments in order:
 * <ul>
 * <li>The Main Track gives the start values. A value it doesn't set is the game's
 *     default: no side or border (width 0, "grass", "plan"), and a "fence" barrier
 *     0.6 m high on "barrier".</li>
 * <li>A segment value that isn't set is the previous segment's.</li>
 * <li>A side's start width that isn't set is the previous end width, and an end width
 *     that isn't set is the start width. The Main Track only has "width". (A side "width"
 *     sets both widths; in TORCS it is the end width: XmlReader reads it as that.)</li>
 * <li>A "plan" border has height 0, and that 0 carries on to later segments (not in
 *     TORCS: it keeps the height, which a later border without one uses).</li>
 * <li>A border style other than "plan" or "curb" is a wall.</li>
 * <li>CSR's version 4 loader (experimental in the editor, see
 *     TrackContext.getVariableBorderWidth): a segment's border "width" sets both of its
 *     widths; without one, a "start width" that isn't set is the previous end width,
 *     and an "end width" that isn't set is the start width. The Main Track only has
 *     "width". Heights the same way, except that an end with no width and no height
 *     set is 0 high, and a curb whose segment sets "height" and whose widths differ
 *     keeps the slope of its wide end.</li>
 * <li>A fence has width 0 and "no barrier" has width and height 0; both carry on.
 *     A barrier style the game doesn't know is ignored (in TORCS, any style other
 *     than a fence is a wall). On the Main Track, any barrier style other than a
 *     fence is a wall.</li>
 * </ul>
 */
public final class GameSides
{
	public static final class State implements Cloneable
	{
		public double	sideStartWidth;
		public double	sideEndWidth;
		public String	sideSurface;
		/**
		 * CSR, experimental: whether the side's width follows its tangents (its edge
		 * mode is spline, SegmentSide.sideEdgeMode), and its width slopes at the
		 * segment's start and end, %, worked out as the profile's tangents are
		 * (TrackData.calculateSegmentValues): with edge mode spline, a tangent that isn't set
		 * is the side before's end tangent, and a linear side's are the slope of its
		 * straight line. Only with the experimental preference
		 * (TrackContext.getVariableBorderWidth); without it every side is linear.
		 */
		public boolean	sideSpline;
		public double	sideStartTangent;
		public double	sideEndTangent;
		/** the segment's length as the game works it out (Segment.getFormulaLength), m */
		public double	length;

		public double	borderWidth;
		// the border's widths at the segment's start and end: both borderWidth unless
		// borders can vary (TrackContext.getVariableBorderWidth)
		public double	borderStartWidth;
		public double	borderEndWidth;
		public double	borderHeight;
		// the border's heights at the segment's start and end: both borderHeight unless
		// borders can vary (TrackContext.getVariableBorderWidth)
		public double	borderStartHeight;
		public double	borderEndHeight;
		/** a curb whose segment sets "height" and whose widths differ: its heights are worked out from its widths */
		public boolean	borderHeightsFromWidths;
		public String	borderSurface;
		public String	borderStyle;
		/**
		 * CSR, experimental: the border's strips past its own slice out to its edge
		 * (BorderStrip), the segment's own (not carried on); empty without the
		 * experimental preference (TrackContext.getVariableBorderWidth)
		 */
		public java.util.List<BorderStrip>	borderStrips	= java.util.Collections.<BorderStrip> emptyList();

		public double	barrierWidth;
		public double	barrierHeight;
		public String	barrierSurface;
		public String	barrierStyle;

		/**
		 * @return the side's width at a fraction of the way along the segment, 0 at
		 *         its start to 1 at its end: on the straight line between its start
		 *         and end widths, or with edge mode spline on the curve its tangents
		 *         set, as Segment.getHeightAt is for the profile
		 */
		public double sideWidthAt(double t)
		{
			if (!sideSpline || !(length > 0))
				return sideStartWidth + (sideEndWidth - sideStartWidth) * t;
			// the spline's tangents are slopes times the segment's length
			return Segment.trackSpline(sideStartWidth, sideEndWidth, sideStartTangent / 100.0 * length,
				sideEndTangent / 100.0 * length, t);
		}

		/** @return whether the border has strips (CSR, experimental) */
		public boolean hasBorderStrips()
		{
			return !borderStrips.isEmpty();
		}

		/** @return the border's width a fraction t of the way along the segment */
		public double borderWidthAt(double t)
		{
			return borderStartWidth + (borderEndWidth - borderStartWidth) * t;
		}

		/**
		 * @return where each of the border's strips is a fraction t of the way along:
		 *         {inner, outer} in from the border's inner edge (BorderStrip.across)
		 */
		public double[][] borderStripsAcross(double t)
		{
			return BorderStrip.across(borderStrips, t, borderWidthAt(t));
		}

		/** @return how wide the border's own slice is a fraction t of the way along: to where its first strip starts */
		public double borderOwnWidthAt(double t)
		{
			return BorderStrip.ownWidth(borderStrips, t, borderWidthAt(t));
		}

		/** @return whether one of the border's strips is a wall */
		public boolean hasBorderWall()
		{
			for (BorderStrip b : borderStrips)
				if (b.isWall())
					return true;
			return false;
		}

		/** @return whether a fence stands on the border: a wall's or a standalone one */
		public boolean hasBorderFence()
		{
			for (BorderStrip b : borderStrips)
				if (b.hasFence())
					return true;
			return false;
		}

		State copy()
		{
			try
			{
				return (State) super.clone();
			}
			catch (CloneNotSupportedException e)
			{
				throw new AssertionError(e);
			}
		}
	}

	private GameSides()
	{
	}

	/**
	 * @return the values the game uses for this segment's right or left side
	 */
	public static State of(Segment segment, boolean right, TrackContext trackContext)
	{
		GameType game = trackContext.getGameType();
		boolean version3 = trackContext.getTrackData().getHeader().getVersion() == 3;
		boolean variable = trackContext.getVariableBorderWidth();
		MainTrack mainTrack = trackContext.getTrackData().getMainTrack();
		State state = start(right ? mainTrack.getRight() : mainTrack.getLeft(), game, version3);

		// the segments from the first one to this one
		ArrayList<Segment> chain = new ArrayList<Segment>();
		int limit = trackContext.getTrackData().getSegments() == null ? 0 : trackContext.getTrackData().getSegments().size();
		for (Segment s = segment; s != null && chain.size() <= limit; s = s.previousShape)
			chain.add(s);

		for (int i = chain.size() - 1; i >= 0; i--)
		{
			Segment s = chain.get(i);
			apply(state, right ? s.getRight() : s.getLeft(), game, version3, variable);
			edge(state, s, right ? s.getRight() : s.getLeft(), variable);
		}

		return state;
	}

	/**
	 * @return the values the game starts the right or left side with, before the
	 *         first segment: the Main Track's (see next)
	 */
	public static State first(boolean right, TrackContext trackContext)
	{
		MainTrack mainTrack = trackContext.getTrackData().getMainTrack();
		return start(right ? mainTrack.getRight() : mainTrack.getLeft(), trackContext.getGameType(),
			trackContext.getTrackData().getHeader().getVersion() == 3);
	}

	/**
	 * @return the values the game uses for the segment's right or left side, from
	 *         the side before's: as of, for going along the segments in order
	 */
	public static State next(State before, Segment segment, boolean right, TrackContext trackContext)
	{
		State state = before.copy();
		apply(state, right ? segment.getRight() : segment.getLeft(), trackContext.getGameType(),
			trackContext.getTrackData().getHeader().getVersion() == 3, trackContext.getVariableBorderWidth());
		edge(state, segment, right ? segment.getRight() : segment.getLeft(), trackContext.getVariableBorderWidth());
		return state;
	}

	/**
	 * @return the Main Track's side surface for that side, as the games default it
	 *         (grass when it has none): what a side strip that fills the gap to the
	 *         barrier gets when OpenStreetMap doesn't say (SideStrip)
	 */
	public static String mainSideSurface(TrackContext trackContext, boolean right)
	{
		MainTrack main = trackContext.getTrackData() == null ? null : trackContext.getTrackData().getMainTrack();
		return text(main == null ? null : (right ? main.getRight() : main.getLeft()).getSideSurface(), "grass");
	}

	private static State start(SegmentSide main, GameType game, boolean version3)
	{
		State s = new State();

		// the Main Track has only "width": the editor keeps it as equal start and end widths
		s.sideEndWidth = number(main.getMainTrackSideWidth(), 0.0);
		s.sideStartWidth = s.sideEndWidth;
		s.sideSurface = text(main.getSideSurface(), "grass");

		s.borderWidth = number(main.getBorderWidth(), 0.0);
		s.borderStartWidth = s.borderWidth;
		s.borderEndWidth = s.borderWidth;
		s.borderHeight = number(main.getBorderHeight(), 0.0);
		s.borderStartHeight = s.borderHeight;
		s.borderEndHeight = s.borderHeight;
		s.borderSurface = text(main.getBorderSurface(), "grass");
		setBorderStyle(s, text(main.getBorderStyle(), "plan"), game);
		s.barrierSurface = text(main.getBarrierSurface(), "barrier");
		// the version 3 loaders make it 1 m high
		s.barrierHeight = number(main.getBarrierHeight(), version3 ? 1.0 : 0.6);
		String style = text(main.getBarrierStyle(), "fence");
		// the version 3 loaders only know fence and wall
		if (version3 ? style.equals("fence") : isFence(style, game))
		{
			s.barrierStyle = style;
			s.barrierWidth = 0.0;
		}
		else
		{
			s.barrierStyle = "wall";
			s.barrierWidth = number(main.getBarrierWidth(), 0.5);
		}

		return s;
	}

	private static void apply(State s, SegmentSide side, GameType game, boolean version3, boolean variable)
	{
		// side
		double start = side.getSideStartWidth();
		double end = side.getSideEndWidth();
		s.sideStartWidth = number(start, s.sideEndWidth);
		s.sideEndWidth = number(end, s.sideStartWidth);
		s.sideSurface = text(side.getSideSurface(), s.sideSurface);

		// border
		if (variable && Double.isNaN(side.getBorderWidth()))
		{
			s.borderStartWidth = number(side.getBorderStartWidth(), s.borderEndWidth);
			s.borderEndWidth = number(side.getBorderEndWidth(), s.borderStartWidth);
			s.borderWidth = s.borderStartWidth;
		}
		else
		{
			s.borderWidth = number(side.getBorderWidth(), s.borderWidth);
			s.borderStartWidth = s.borderWidth;
			s.borderEndWidth = s.borderWidth;
		}
		// heights the same way as widths: a missing start height is the previous end
		// height, and a missing end height is the start height; but an end that has
		// no width and no height set is 0 high (the end height then isn't that 0, it
		// is the start height the segment would otherwise have)
		if (variable && Double.isNaN(side.getBorderHeight()))
		{
			double inherited = number(side.getBorderStartHeight(), s.borderEndHeight);
			s.borderStartHeight = Double.isNaN(side.getBorderStartHeight()) && s.borderStartWidth == 0 ? 0.0 : inherited;
			s.borderEndHeight = !Double.isNaN(side.getBorderEndHeight()) ? side.getBorderEndHeight()
				: s.borderEndWidth == 0 ? 0.0 : inherited;
			s.borderHeight = s.borderStartHeight;
		}
		else
		{
			// in TORCS version 3, a segment without a border height has a height of 0
			s.borderHeight = number(side.getBorderHeight(), version3 && game == GameType.TORCS ? 0.0 : s.borderHeight);
			s.borderStartHeight = s.borderHeight;
			s.borderEndHeight = s.borderHeight;
		}
		s.borderSurface = text(side.getBorderSurface(), s.borderSurface);
		setBorderStyle(s, text(side.getBorderStyle(), s.borderStyle), game);
		// CSR: a curb whose segment sets "height" and whose widths differ keeps the
		// slope of its wide end, so its height goes with its width: from that height
		// at the wide end down in proportion. These are its heights as it is drawn
		// and saved, and the next segment's border starts as high as this one ends.
		// Start and end heights, and a height carried on from the previous segment,
		// are used as they are: equal ones give a curb of one height whatever its
		// width.
		s.borderHeightsFromWidths = false;
		if (variable && !Double.isNaN(side.getBorderHeight()) && "curb".equals(s.borderStyle)
			&& Math.abs(s.borderStartWidth - s.borderEndWidth) >= TAPER_TOLERANCE)
		{
			double wide = Math.max(s.borderStartWidth, s.borderEndWidth);
			double height = s.borderStartHeight;
			s.borderStartHeight = height * s.borderStartWidth / wide;
			s.borderEndHeight = height * s.borderEndWidth / wide;
			s.borderHeightsFromWidths = true;
		}

		// CSR, experimental: the border's strips, the segment's own; without the
		// preference there are none
		s.borderStrips = variable ? side.getBorderStrips() : java.util.Collections.<BorderStrip> emptyList();

		// the version 3 loaders read the barrier only from the Main Track
		if (version3)
			return;

		// barrier
		s.barrierSurface = text(side.getBarrierSurface(), s.barrierSurface);
		s.barrierHeight = number(side.getBarrierHeight(), s.barrierHeight);
		String style = text(side.getBarrierStyle(), s.barrierStyle);
		if (isFence(style, game))
		{
			s.barrierStyle = style;
			s.barrierWidth = 0.0;
		}
		else if (style.equals("wall") || game.otherBarrierStylesAreWalls())
		{
			s.barrierStyle = "wall";
			s.barrierWidth = number(side.getBarrierWidth(), s.barrierWidth);
		}
		else if (style.equals("no barrier"))
		{
			s.barrierStyle = "no barrier";
			s.barrierWidth = 0.0;
			s.barrierHeight = 0.0;
		}
		// CSR, experimental: a barrier nothing is drawn for, but that the cars still hit
		// (unlike no barrier, which they drive through): no width or height, its
		// surface the hit's friction and rebound
		else if (variable && style.equals(INVISIBLE))
		{
			s.barrierStyle = INVISIBLE;
			s.barrierWidth = 0.0;
			s.barrierHeight = 0.0;
		}
		// any other style is ignored: everything stays as it was
	}

	/**
	 * CSR, experimental: the side's edge mode and its width tangents (see
	 * State.sideSpline), after apply has set its widths
	 */
	private static void edge(State s, Segment segment, SegmentSide side, boolean variable)
	{
		double before = s.sideEndTangent;
		s.length = segment.getFormulaLength();
		s.sideSpline = variable && side.isEdgeSpline();
		if (s.sideSpline)
		{
			s.sideStartTangent = number(side.getSideStartTangent(), before);
			s.sideEndTangent = number(side.getSideEndTangent(), before);
		}
		else
		{
			double slope = s.length > 0 ? (s.sideEndWidth - s.sideStartWidth) / s.length * 100.0 : 0.0;
			s.sideStartTangent = slope;
			s.sideEndTangent = slope;
		}
	}

	private static void setBorderStyle(State s, String style, GameType game)
	{
		if (style.equals("plan"))
		{
			s.borderStyle = "plan";
			if (game.planBorderResetsHeight())
			{
				s.borderHeight = 0.0;
				s.borderStartHeight = 0.0;
				s.borderEndHeight = 0.0;
			}
		}
		else if (style.equals("curb"))
		{
			s.borderStyle = "curb";
		}
		else
		{
			s.borderStyle = "wall";
		}
	}

	private static boolean isFence(String style, GameType game)
	{
		return style.equals("fence") || (game.hasFence1Fence2() && (style.equals("fence1") || style.equals("fence2")));
	}

	private static double number(double value, double inherited)
	{
		return Double.isNaN(value) ? inherited : value;
	}

	private static String text(String value, String inherited)
	{
		return value == null || value.isEmpty() ? inherited : value;
	}

	/** What the game makes differently of a side's own value: the field is the value's name */
	public static final class Problem
	{
		/** side start width, side end width, width, border style, border height, barrier style, barrier width or barrier height */
		public final String	field;
		/** what the game does, starting with the field's name */
		public final String	text;
		/** whether the game folds the side over, past the curve's center */
		public final boolean	folds;
		/** what kind of problem it is, as a short fixed tag (Check's reports sort and count by it) */
		public final String		kind;

		Problem(String kind, String field, String text)
		{
			this(kind, field, text, false);
		}

		Problem(String kind, String field, String text, boolean folds)
		{
			this.kind = kind;
			this.field = field;
			this.text = text;
			this.folds = folds;
		}
	}

	/**
	 * On the inside of a curve, the side, its border and a wall barrier can reach
	 * past the curve's center: the game then builds them with a negative radius,
	 * so they cross over the center and fold over, the barrier inside out.
	 */
	private static void insideCurve(java.util.List<Problem> problems, Segment segment, boolean right, State state, TrackContext trackContext)
	{
		if (!(segment instanceof Curve) || right != segment.getType().equals("rgt"))
			return;
		Curve curve = (Curve) segment;
		// the track's half width on this side at the start and end (variable track width)
		double[] mainWidths = segment.getValidMainWidths(trackContext);
		double[] halfWidths = right ? new double[] { mainWidths[1], mainWidths[3] } : new double[] { mainWidths[0], mainWidths[2] };
		// a border's width can change along the segment (CSR, experimental)
		double[] borders = { state.borderStartWidth, state.borderEndWidth };
		// the games whose segments can have no barrier (version 3 tracks take the barrier from the Main Track)
		boolean noBarrier = !trackContext.getGameType().otherBarrierStylesAreWalls()
			&& trackContext.getTrackData().getHeader().getVersion() != 3;
		String[] ends = { "start", "end" };
		double[] radii = { curve.getRadiusStart(), curve.getValidRadiusEnd() };
		double[] sides = { state.sideStartWidth, state.sideEndWidth };
		for (int i = 0; i < 2; i++)
		{
			// the same radius at both ends is reported once, at the end that is wider
			if (i == 0 && radii[0] == radii[1] && sides[1] + borders[1] + halfWidths[1] >= sides[0] + borders[0] + halfWidths[0])
				continue;
			if (i == 1 && radii[0] == radii[1] && sides[0] + borders[0] + halfWidths[0] > sides[1] + borders[1] + halfWidths[1])
				continue;
			double toBorder = halfWidths[i] + borders[i];
			double side = toBorder + sides[i];
			double reach = side + state.barrierWidth;
			if (!(reach > radii[i]))
				continue;
			boolean sideReaches = side > radii[i];
			String at = radii[0] == radii[1] && borders[0] == borders[1] && halfWidths[0] == halfWidths[1] ? "" : " at its " + ends[i];
			String radius = radii[0] == radii[1] ? "radius" : ends[i] + " radius";
			String widthName = "the side's " + (sides[0] == sides[1] ? "" : ends[i] + " ") + "width";
			String fix;
			// the style for no barrier there: CSR's invisible barrier, which trackgen's
			// terrain still meets, else no barrier (BarrierSides.gapStyle)
			String open = BarrierSides.gapStyle(trackContext);
			if (noBarrier && open != null && !state.barrierStyle.equals("no barrier") && !state.barrierStyle.equals(INVISIBLE))
			{
				// a side that ends at the center leaves its barrier no length: the style for that is the game's no barrier,
				// which trackgen leaves out of the terrain's edge (an invisible one would put a barrier of no length in it)
				String none = BarrierSides.noBarrierStyle(trackContext);
				fix = sideReaches
					? narrower(widthName, sides[i], borders[i], radii[i] - toBorder) + " and its barrier style to " + (none != null ? none : open)
						+ " (a barrier at the center has no length), "
						+ larger(radius, reach)
					: "set its barrier style to " + open + ", or " + narrower(widthName, sides[i], borders[i], radii[i] - toBorder - state.barrierWidth)
						+ ", " + larger(radius, reach);
			}
			else
			{
				fix = narrower(widthName, sides[i], borders[i], radii[i] - toBorder - state.barrierWidth) + ", " + larger(radius, reach);
			}
			String text = String.format(java.util.Locale.US, "%s %.2f m in from the middle of the track%s, past the curve's center "
				+ "(%s %.2f m), so the game folds the side and its barrier over: %s",
				!sideReaches ? "wall barrier reaches" : state.barrierWidth > 0 ? "side and its wall barrier reach" : "side reaches",
				reach, at, radius, radii[i], fix);
			// the same width at both ends shows on the one the segment sets
			SegmentSide own = right ? segment.getRight() : segment.getLeft();
			String field = sides[0] != sides[1] ? ends[i] : !Double.isNaN(own.getSideStartWidth()) || Double.isNaN(own.getSideEndWidth()) ? "start" : "end";
			problems.add(new Problem("side-past-center", sideReaches ? "side " + field + " width" : "barrier width", text, true));
		}
	}

	/** how far inside the curve's center a folded side's edge and barrier are left by fixFolds, m */
	private static final double	FOLD_MARGIN	= 0.1;

	/**
	 * Narrows the sides that reach past a curve's center (insideCurve) so they and
	 * their wall barriers stop just short of it, at the start or end that does. A
	 * side beside one, whose width met it there, is made to meet it again: the one
	 * before's end, or the one after's start. A side that can't be narrowed enough (its border or the track
	 * reaches past the center) is left at no width.
	 *
	 * @return { how many sides were narrowed, how many still reach past a center }
	 */
	public static int[] fixFolds(TrackContext trackContext)
	{
		utils.SegmentVector segments = trackContext.getTrackData().getSegments();
		int count = segments.size(), fixed = 0, left = 0;
		for (int s = 0; s < count; s++)
		{
			Segment segment = segments.get(s);
			for (int hand = 0; hand < 2; hand++)
			{
				boolean right = hand == 1;
				if (!(segment instanceof Curve) || right != segment.getType().equals("rgt"))
					continue;
				SegmentSide part = right ? segment.getRight() : segment.getLeft();
				Curve curve = (Curve) segment;
				State state = of(segment, right, trackContext);
				double[] main = segment.getValidMainWidths(trackContext);
				double[] half = right ? new double[] { main[1], main[3] } : new double[] { main[0], main[2] };
				double[] borders = { state.borderStartWidth, state.borderEndWidth };
				double[] radii = { curve.getRadiusStart(), curve.getValidRadiusEnd() };
				double[] widths = { state.sideStartWidth, state.sideEndWidth };
				double[] now = widths.clone();
				for (int i = 0; i < 2; i++)
					if (half[i] + borders[i] + widths[i] + state.barrierWidth > radii[i])
						now[i] = Math.max(0, Math.floor((radii[i] - half[i] - borders[i] - state.barrierWidth - FOLD_MARGIN) * 100) / 100);
				if (now[0] == widths[0] && now[1] == widths[1])
					continue;
				Segment previous = segments.get((s - 1 + count) % count), next = segments.get((s + 1) % count);
				SegmentSide before = right ? previous.getRight() : previous.getLeft(), after = right ? next.getRight() : next.getLeft();
				double beforeEnd = of(previous, right, trackContext).sideEndWidth;
				State afterState = of(next, right, trackContext);
				part.setSideStartWidth(now[0]);
				part.setSideEndWidth(now[1]);
				if (now[0] != widths[0] && previous != segment && Math.abs(beforeEnd - widths[0]) < 1e-6)
					before.setSideEndWidth(now[0]);
				if (now[1] != widths[1] && next != segment && Math.abs(afterState.sideStartWidth - widths[1]) < 1e-6)
				{
					// its end kept as it is, not following its start
					after.setSideEndWidth(afterState.sideEndWidth);
					after.setSideStartWidth(now[1]);
				}
				fixed++;
			}
		}
		for (int s = 0; s < count; s++)
			for (int hand = 0; hand < 2; hand++)
				for (Problem problem : problems(segments.get(s), s > 0 ? segments.get(s - 1) : null, hand == 1, trackContext))
					if (problem.folds)
					{
						left++;
						break;
					}
		return new int[] { fixed, left };
	}

	/**
	 * @return how to make the side room wide at most, or its border narrower when
	 *         the side alone can't be (room is less than 0)
	 */
	private static String narrower(String widthName, double sideWidth, double borderWidth, double room)
	{
		if (room >= 0)
			return String.format(java.util.Locale.US, "set %s to %.2f m or less (it is %.2f m)", widthName, room, sideWidth);
		double border = borderWidth + room;
		if (border >= 0)
			return String.format(java.util.Locale.US, "set %s to 0 and its border's width to %.2f m or less (it is %.2f m)", widthName, border, borderWidth);
		// the track itself reaches past the center
		return "make the track narrower";
	}

	/**
	 * A side's widths, a wall barrier's width, the track's half widths (CSR's
	 * variable track width), a border's width, its height (a curb or wall
	 * border's) can't be less than 0, but a track file can have them (a border
	 * strip's are the checker's, checkBorderStrips):
	 * reported on the segment that sets them, the first one of each kind. A curb
	 * that sinks below the road (an FIA "negative" kerb) is the exception in CSR's
	 * experimental track (version 4, with the preference on), which builds it whole:
	 * a curb border's height.
	 * TORCS' trackgen leaves a gap behind one; Speed Dreams' isn't checked for it.
	 */
	private static void negatives(java.util.List<Problem> problems, SegmentSide side, State state, TrackContext trackContext)
	{
		boolean negativeCurbs = trackContext.getVariableBorderWidth();
		problems.addAll(negativeWidths(side, state.barrierStyle));
		negative(problems, "border width", new String[] { "border width", "border start width", "border end width" },
			new double[] { side.getBorderWidth(), side.getBorderStartWidth(), side.getBorderEndWidth() },
			"The game builds the border back across the track. Set 0 for no border");
		if (state.borderStyle.equals("wall"))
			negative(problems, "border height", new String[] { "border height", "border start height", "border end height" },
				new double[] { side.getBorderHeight(), side.getBorderStartHeight(), side.getBorderEndHeight() },
				"The wall border is built below the road instead of standing on it");
		else if (state.borderStyle.equals("curb") && !negativeCurbs)
			negative(problems, "border height", new String[] { "border height", "border start height", "border end height" },
				new double[] { side.getBorderHeight(), side.getBorderStartHeight(), side.getBorderEndHeight() },
				"The curb would sink below the road, which only CSR's experimental track (version 4, with \"CSR: variable-width track and borders (experimental)\" on) builds properly");
	}

	/**
	 * @return a side's widths and its barrier's (a wall's) set less than 0, as
	 *         negatives reports them: for a segment's side, or the Main Track's
	 * @param barrierStyle the barrier's style there (a fence has no width)
	 */
	public static java.util.List<Problem> negativeWidths(SegmentSide side, String barrierStyle)
	{
		java.util.List<Problem> problems = new ArrayList<Problem>();
		// each on its own, as the segment's side shows each one's in red
		String why = "The game builds the side back over the border and the track. Set 0 for no side";
		negative(problems, "side start width", new String[] { "side start width" }, new double[] { side.getSideStartWidth() }, why);
		negative(problems, "side end width", new String[] { "side end width" }, new double[] { side.getSideEndWidth() }, why);
		if ("wall".equals(barrierStyle))
			negative(problems, "barrier width", new String[] { "barrier width" }, new double[] { side.getBarrierWidth() },
				"The game builds the wall back over the side, towards the track");
		return problems;
	}

	private static void negative(java.util.List<Problem> problems, String field, String[] names, double[] values, String what)
	{
		for (int i = 0; i < names.length; i++)
		{
			if (values[i] < 0)
			{
				problems.add(new Problem("width-negative", field, names[i] + " is " + number(values[i]) + " m, less than 0. " + what));
				return;
			}
		}
	}

	/** @return the radius that leaves room for what reaches that far in */
	private static String larger(String radius, double reach)
	{
		return String.format(java.util.Locale.US, "or set the %s to %.2f m or more", radius, reach);
	}

	/**
	 * @param previousSegment the segment before, null for the first one
	 * @return the values the side has that the game ignores or reads differently,
	 *         as Check and the segment dialog show them
	 */
	public static java.util.List<Problem> problems(Segment segment, Segment previousSegment, boolean right, TrackContext trackContext)
	{
		java.util.List<Problem> problems = new ArrayList<Problem>();
		SegmentSide side = right ? segment.getRight() : segment.getLeft();
		State state = of(segment, right, trackContext);
		GameType game = trackContext.getGameType();

		// border
		String borderStyle = side.getBorderStyle();
		if (borderStyle != null && !borderStyle.isEmpty() &&
			!borderStyle.equals("plan") && !borderStyle.equals("curb") && !borderStyle.equals("wall"))
		{
			problems.add(new Problem("border-style-invalid", "border style", "border style \"" + borderStyle + "\" isn't valid, so the game treats it as a wall"));
		}
		// (TORCS keeps a plan border's height for the borders after it, so it isn't ignored there)
		if (game.planBorderResetsHeight() && state.borderStyle.equals("plan"))
		{
			// (CSR: a start or end height too)
			String[] names = { "height", "start height", "end height" };
			double[] heights = { side.getBorderHeight(), side.getBorderStartHeight(), side.getBorderEndHeight() };
			for (int i = 0; i < names.length; i++)
			{
				if (!Double.isNaN(heights[i]) && heights[i] != 0)
				{
					problems.add(new Problem("border-plan-height", "border height", "border style is plan, but a " + names[i] + " of " + heights[i] + " is set. The game ignores it and uses 0. Set the border style to curb or wall, or remove the " + names[i]));
					break;
				}
			}
		}

		negatives(problems, side, state, trackContext);
		// and the track's half width on this side (CSR, experimental: "width start left" and the others)
		negative(problems, "width", right ? new String[] { "width start right", "width end right" } : new String[] { "width start left", "width end left" },
			right ? new double[] { segment.getWidthStartRight(), segment.getWidthEndRight() } : new double[] { segment.getWidthStartLeft(), segment.getWidthEndLeft() },
			"The game builds that half of the road back across its center line");

		// barrier
		String barrierStyle = side.getBarrierStyle();
		boolean fence = state.barrierStyle.startsWith("fence");
		boolean walls = game.otherBarrierStylesAreWalls();
		if (barrierStyle != null && !barrierStyle.isEmpty() && !barrierStyle.equals("wall") &&
			!(barrierStyle.equals("no barrier") && !walls) && !(barrierStyle.equals(INVISIBLE) && trackContext.getVariableBorderWidth()) &&
			!barrierStyle.equals("fence") && !(game.hasFence1Fence2() && (barrierStyle.equals("fence1") || barrierStyle.equals("fence2"))))
		{
			if (walls)
				problems.add(new Problem("barrier-style-invalid", "barrier style", "barrier style \"" + barrierStyle + "\" isn't fence or wall, so the game treats it as a wall"));
			else
				problems.add(new Problem("barrier-style-unknown", "barrier style", "barrier style \"" + barrierStyle + "\" isn't recognized by the game, so it keeps the previous style (" + state.barrierStyle + ")"));
		}
		if ((fence || state.barrierStyle.equals("no barrier") || state.barrierStyle.equals(INVISIBLE)) && !Double.isNaN(side.getBarrierWidth())
			&& side.getBarrierWidth() != 0)
		{
			problems.add(new Problem("barrier-fence-width", "barrier width", "barrier style is " + state.barrierStyle + ", but a width of " + side.getBarrierWidth() + " is set. The game ignores it and uses 0. Set the barrier style to wall, or remove the width"));
		}
		if ((state.barrierStyle.equals("no barrier") || state.barrierStyle.equals(INVISIBLE)) && !Double.isNaN(side.getBarrierHeight())
			&& side.getBarrierHeight() != 0)
		{
			problems.add(new Problem("barrier-fence-height", "barrier height", "barrier style is " + state.barrierStyle + ", but a height of " + side.getBarrierHeight() + " is set. The game ignores it and uses 0"));
		}

		insideCurve(problems, segment, right, state, trackContext);

		if (previousSegment == null)
			return problems;

		// a new style takes its size from the previous segment unless it is set
		State previous = of(previousSegment, right, trackContext);
		if (!state.borderStyle.equals(previous.borderStyle) && !state.borderStyle.equals("plan") && Double.isNaN(side.getBorderHeight())
			&& Double.isNaN(side.getBorderStartHeight()) && Double.isNaN(side.getBorderEndHeight()))
		{
			// (CSR: the heights it takes can differ at its start and end)
			String uses = Math.abs(state.borderStartHeight - state.borderEndHeight) < TAPER_TOLERANCE ? String.valueOf(state.borderStartHeight)
				: "a start height of " + number(state.borderStartHeight) + " and an end height of " + number(state.borderEndHeight);
			problems.add(new Problem("border-height-not-reset", "border height", "border style changed from " + previous.borderStyle + " to " + state.borderStyle + ", but no new height is set (the game uses " + uses + ")"));
		}
		if (!state.barrierStyle.equals(previous.barrierStyle) && state.barrierStyle.equals("wall") && Double.isNaN(side.getBarrierWidth()))
		{
			problems.add(new Problem("barrier-width-not-reset", "barrier width", "barrier style changed from " + previous.barrierStyle + " to wall, but no new width is set (the game uses " + state.barrierWidth + ")"));
		}
		// CSR's track loader takes a missing barrier style from a list that has no
		// "no barrier", so after one it reads past the end of the list (once per run
		// of segments: reported where the run starts)
		SegmentSide previousSide = right ? previousSegment.getRight() : previousSegment.getLeft();
		if (trackContext.getCarsSportsRacing() && "no barrier".equals(previousSide.getBarrierStyle()) &&
			(barrierStyle == null || barrierStyle.isEmpty()))
		{
			problems.add(new Problem("barrier-style-after-none", "barrier style", "comes after a side with no barrier but doesn't set its own barrier style. CSR then uses an undefined style for it and the following segments until one sets a style, and it can crash"));
		}
		return problems;
	}

	/**
	 * CSR, experimental: the barrier style for a barrier nothing is drawn for, but
	 * the cars still hit
	 */
	public static final String	INVISIBLE		= "invisible";

	/** the tolerance for a curb's widths and heights, in meters, and for two curbs' slopes */
	private static final double	TAPER_TOLERANCE	= 0.001;

	/**
	 * CSR: where a segment's border meets the next segment's and both have the same
	 * surface, it is one border, and a width or a height that changes there is a step
	 * in it. The widths and heights are the ones the game uses (see apply): a height
	 * matters only where both have a width.
	 *
	 * @return what is wrong, starting with "border ends", when the border's width or
	 *         height steps where it meets the next segment's; null otherwise
	 */
	public static String borderStep(Segment segment, Segment next, boolean right, TrackContext trackContext)
	{
		if (segment == null || next == null || segment == next || !trackContext.getVariableBorderWidth())
			return null;
		State border = of(segment, right, trackContext);
		State after = of(next, right, trackContext);
		if (border.borderSurface == null || !border.borderSurface.equals(after.borderSurface))
			return null;
		double width = border.borderEndWidth, nextWidth = after.borderStartWidth;
		// no border on either side of the joint (or one less than 0 wide, reported as that: see negatives)
		if (width < TAPER_TOLERANCE && nextWidth < TAPER_TOLERANCE || width < 0 || nextWidth < 0)
			return null;
		double height = border.borderEndHeight, nextHeight = after.borderStartHeight;
		boolean widthSteps = Math.abs(width - nextWidth) >= TAPER_TOLERANCE;
		boolean heightSteps = width >= TAPER_TOLERANCE && nextWidth >= TAPER_TOLERANCE && Math.abs(height - nextHeight) >= TAPER_TOLERANCE;
		if (!widthSteps && !heightSteps)
			return null;

		String side = right ? "right" : "left";
		String what = widthSteps && heightSteps ? "its width and height step" : widthSteps ? "its width steps" : "its height steps";
		String fixNext = next.getName() + "'s " + values("start", widthSteps, width, heightSteps, height);
		String fixThis = segment.getName() + "'s " + values("end", widthSteps, nextWidth, heightSteps, nextHeight);
		return "border ends " + number(width) + " m wide and " + number(height) + " m high, but the " + side
			+ " border of the next segment, " + next.getName() + ", which has the same surface (" + border.borderSurface + "), starts "
			+ number(nextWidth) + " m wide and " + number(nextHeight) + " m high, so " + what + " there. Set " + fixNext + ", or " + fixThis;
	}

	/** @return "start width to 1 m and start height to 0.05 m", for the values that step */
	private static String values(String end, boolean width, double widthValue, boolean height, double heightValue)
	{
		String text = width ? end + " width to " + number(widthValue) + " m" : "";
		if (height)
			text += (width ? " and " : "") + end + " height to " + number(heightValue) + " m";
		return text;
	}

	/**
	 * CSR: where one curb meets the next, their tops should have the same slope
	 * (height / width), or they don't meet. A curb's height at an end is its start or
	 * end height when they differ; one whose segment sets "height" and whose start
	 * and end widths differ keeps the slope of its wide end, so its height there
	 * tapers with its width; otherwise it is its height. Checked only where either curb's widths or
	 * heights change along it: two curbs of one width and one height each can be
	 * different heights on purpose.
	 *
	 * @return what is wrong, starting with "curb ends", when the segment's curb and
	 *         the next segment's meet at different slopes; null otherwise
	 */
	public static String curbSlopeMismatch(Segment segment, Segment next, boolean right, TrackContext trackContext)
	{
		if (segment == null || next == null || !trackContext.getVariableBorderWidth())
			return null;
		// borders of one surface that step where they meet: borderStep says so (and
		// one that doesn't step meets at the same slope)
		if (borderStep(segment, next, right, trackContext) != null)
			return null;
		State curb = of(segment, right, trackContext);
		State after = of(next, right, trackContext);
		if (!isCurb(curb) || !isCurb(after) || (!varies(curb) && !varies(after)))
			return null;
		// a curb that narrows to nothing, or starts from nothing, has no top to meet
		double width = curb.borderEndWidth, nextWidth = after.borderStartWidth;
		if (width < TAPER_TOLERANCE || nextWidth < TAPER_TOLERANCE)
			return null;
		double height = curbHeight(curb, true), nextHeight = curbHeight(after, false);
		double slope = height / width, nextSlope = nextHeight / nextWidth;
		if (Math.abs(slope - nextSlope) <= TAPER_TOLERANCE)
			return null;
		String side = right ? "right" : "left";
		boolean wideEnd = curb.borderHeightsFromWidths;
		// the fixes: the next curb starting at this one's slope, or this one ending at
		// the next one's, each keeping its other end as high as it is now
		String fixNext = fix(next.getName(), after, slope * nextWidth, curbHeight(after, true), true);
		String fixThis = fix(segment.getName(), curb, curbHeight(curb, false), nextSlope * width, false);
		String fixes = fixNext != null && fixThis != null ? "Set " + fixNext + ", or " + fixThis
			: fixNext != null || fixThis != null ? "Set " + (fixNext != null ? fixNext : fixThis)
			: "Change their widths or heights so they meet";
		return "curb ends " + number(width) + " m wide and " + number(height) + " m high, a slope of " + number(slope * 100) + "%"
			+ (wideEnd ? " (a curb whose width changes and whose height is set with \"height\" keeps the slope of its wide end)" : "")
			+ ", but the " + side + " curb of the next segment, " + next.getName() + ", starts " + number(nextWidth) + " m wide and "
			+ number(nextHeight) + " m high, " + number(nextSlope * 100) + "%, so their tops don't meet. " + fixes;
	}

	/**
	 * @return how to give a curb these heights at its start and end: the one that
	 *         changes when its heights already differ, both otherwise (one alone
	 *         would leave the other inherited); the same at both ends is its height,
	 *         or its start and end height when its widths differ, as "height" would
	 *         make it taper with its width
	 */
	private static String fix(String name, State curb, double start, double end, boolean startChanges)
	{
		if (Math.abs(start - end) < TAPER_TOLERANCE / 2)
			return Math.abs(curb.borderStartWidth - curb.borderEndWidth) >= TAPER_TOLERANCE
				? name + "'s start height and end height to " + number(start) + " m"
				: name + "'s height to " + number(start) + " m";
		if (Math.abs(curb.borderStartHeight - curb.borderEndHeight) >= TAPER_TOLERANCE && !curb.borderHeightsFromWidths)
			return name + "'s " + (startChanges ? "start height to " + number(start) : "end height to " + number(end)) + " m";
		return name + "'s start height to " + number(start) + " m and end height to " + number(end) + " m";
	}

	private static boolean isCurb(State state)
	{
		return "curb".equals(state.borderStyle) && (state.borderStartHeight > 0 || state.borderEndHeight > 0)
			&& (state.borderStartWidth > 0 || state.borderEndWidth > 0);
	}

	/** @return whether a border's width or height changes along it */
	private static boolean varies(State border)
	{
		return Math.abs(border.borderStartWidth - border.borderEndWidth) >= TAPER_TOLERANCE
			|| Math.abs(border.borderStartHeight - border.borderEndHeight) >= TAPER_TOLERANCE;
	}

	/**
	 * @return how high a curb is at its end or start (borderHeights)
	 */
	public static double curbHeight(State curb, boolean end)
	{
		return borderHeights(curb)[end ? 1 : 0];
	}

	/**
	 * @return how high a border is at its start and its end, as it is drawn and
	 *         saved (a curb whose segment sets "height" and whose widths differ: worked out from its
	 *         widths, see apply)
	 */
	public static double[] borderHeights(State border)
	{
		return new double[] { border.borderStartHeight, border.borderEndHeight };
	}

	/** @return a number to at most 3 significant digits */
	private static String number(double value)
	{
		return new java.math.BigDecimal(value).round(new java.math.MathContext(3)).stripTrailingZeros().toPlainString();
	}
}
