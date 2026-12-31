package utils.circuit;

import utils.check.TrackContext;

import java.awt.geom.Point2D;

import utils.SegmentVector;
import utils.undo.NameCounters;
import utils.undo.Undo;
import utils.undo.UndoSplitSegment;

/**
 * Splits a segment in two at the point clicked, so that the game builds the
 * same track from the two pieces as it did from the original.
 *
 * Straights and constant radius curves are split exactly where clicked. A
 * spiral (start radius != end radius) is built by the game as a series of
 * steps, each a circular arc with its own radius, so it is split at the step
 * boundary nearest the click and each piece is given the steps it covered;
 * the pieces then have exactly the original's radii and angles.
 *
 * Heights, slopes, banking and side widths at the split point are taken from
 * the original segment, before anything is changed, using the same spline the
 * game uses for the profile.
 *
 * split() splits where the user clicked and adds an undo step for it.
 * splitAtFraction() splits at a given fraction of the length and adds no undo
 * step, so a caller that makes several splits (the pit generator) can undo
 * them all as one step.
 */
public class SegmentSplitter
{
	/** pieces shorter than this (m) aren't made by splitAtFraction() */
	private static final double	MINIMUM_PIECE	= 0.001;

	private final TrackContext	editorFrame;

	/** why the last splitAtFraction() returned null */
	private String				problem			= null;

	public SegmentSplitter(TrackContext editorFrame)
	{
		this.editorFrame = editorFrame;
	}

	/**
	 * Splits a segment at the point on it nearest the click, and adds an undo
	 * step for the split.
	 *
	 * @return null if the segment was split, otherwise why it wasn't
	 */
	public String split(Segment shape, Point2D.Double point)
	{
		return split(shape, point, false);
	}

	/**
	 * As split, but exact: true splits where asked even close to the segment's
	 * ends. A spiral is always split on a step boundary.
	 */
	public String split(Segment shape, Point2D.Double point, boolean exact)
	{
		SegmentVector data = editorFrame.getTrackData().getSegments();
		int pos = data.indexOf(shape);
		if (pos < 0)
			return "Segment not found";

		double length = formulaLength(shape);
		if (!(length > 0))
			return "The segment has no length";

		int steps = steps(shape, length);

		// where the segment starts: the end of the previous one
		double x0 = 0, y0 = 0, a0 = 0;
		if (pos > 0)
		{
			Segment previous = data.get(pos - 1);
			x0 = previous.endTrackCenter.x;
			y0 = previous.endTrackCenter.y;
			a0 = previous.endTrackAlpha;
		}

		// fraction (0..1) of the length nearest the click
		double t;
		boolean spiral = false;

		if (!(shape instanceof Curve))
		{
			double dx = Math.cos(a0), dy = Math.sin(a0);
			t = ((point.x - x0) * dx + (point.y - y0) * dy) / length;
		}
		else
		{
			Curve curve = (Curve) shape;
			double rs = curve.getRadiusStart();
			double re = curve.getValidRadiusEnd();
			double arc = curve.getArcRad();
			double sign = curve.getType().equals("rgt") ? -1 : 1;
			spiral = re != rs;

			if (spiral && steps < 2)
				return SINGLE_STEP_SPIRAL;

			double dr = spiral ? (re - rs) / (steps - 1) : 0;
			double stepLength = stepLength(rs, dr, arc, length, steps, spiral);

			// find the distance along the center line closest to the click
			double best = Double.MAX_VALUE, bestDist = 0;
			double x = x0, y = y0, a = a0, dist = 0;
			int samples = 64;
			for (int i = 0; i < steps; i++)
			{
				double k = sign / (rs + i * dr);
				for (int j = 1; j <= samples; j++)
				{
					double s = stepLength * j / samples;
					double px = x + (Math.sin(a + k * s) - Math.sin(a)) / k;
					double py = y - (Math.cos(a + k * s) - Math.cos(a)) / k;
					double d2 = (px - point.x) * (px - point.x) + (py - point.y) * (py - point.y);
					if (d2 < best)
					{
						best = d2;
						bestDist = dist + s;
					}
				}
				x += (Math.sin(a + k * stepLength) - Math.sin(a)) / k;
				y -= (Math.cos(a + k * stepLength) - Math.cos(a)) / k;
				a += k * stepLength;
				dist += stepLength;
			}

			// the steps are equal in length, so this is also the fraction of the steps
			t = bestDist / dist;
			if (spiral)
			{
				// the step boundary nearest the click, but not either end
				int steps1 = Math.max(1, Math.min(steps - 1, (int) Math.round(t * steps)));
				t = (double) steps1 / steps;
			}
		}

		// don't make pieces shorter than a step (or a quarter of the segment);
		// a spiral is split on the step boundary nearest the click
		double minimum = Math.min(length / Math.max(steps, 1), length / 4);
		if (!spiral && !exact && (t * length < minimum || (1 - t) * length < minimum))
			return "Too close to the end of the segment to split it";

		Segment original = (Segment) shape.clone();
		NameCounters counters = new NameCounters();
		Segment piece2 = splitAtFraction(shape, t);
		if (piece2 == null)
			return problem;

		Undo.add(new UndoSplitSegment(editorFrame, shape, original, piece2, counters));

		return null;
	}

	private static final String	SINGLE_STEP_SPIRAL	=
		"The game builds this spiral as a single step, so it can't be split.\n" +
		"A linear profile is always one step; for a spline give it a profil steps length or profil steps.";

	/**
	 * Splits a segment at a fraction t (0 < t < 1) of its length, as given by
	 * formulaLength(). The first piece stays in the segment list where the
	 * segment was; the second piece is inserted after it with a new name.
	 *
	 * A spiral is split on the step boundary nearest t; formulaLength() of the
	 * first piece then gives where the split actually is.
	 *
	 * No undo step is added: the caller does that.
	 *
	 * @return the new second piece, already inserted into the segment list,
	 *         or null if the split couldn't be done (getProblem() says why)
	 */
	public Segment splitAtFraction(Segment shape, double t)
	{
		problem = null;
		SegmentVector data = editorFrame.getTrackData().getSegments();
		int pos = data.indexOf(shape);
		if (pos < 0)
			return fail("Segment not found");

		boolean isCurve = shape instanceof Curve;
		double length = formulaLength(shape);
		if (!(length > 0))
			return fail("The segment has no length");

		if (!(t > 0 && t < 1) || t * length < MINIMUM_PIECE || (1 - t) * length < MINIMUM_PIECE)
			return fail("Too close to the end of the segment to split it");

		int steps = steps(shape, length);

		// the curve geometry of the pieces
		double arc1 = 0, arc2 = 0, radiusEnd1 = 0, radiusStart2 = 0;
		int steps1 = 0, steps2 = 0;
		boolean spiral = false;
		// on a step boundary: each piece keeps the steps it covered, so nothing built moves
		int onStep = (int) Math.round(t * steps);
		if (steps > 1 && onStep > 0 && onStep < steps && Math.abs(t * steps - onStep) < 1e-6)
		{
			steps1 = onStep;
			steps2 = steps - onStep;
		}

		if (isCurve)
		{
			Curve curve = (Curve) shape;
			double rs = curve.getRadiusStart();
			double re = curve.getValidRadiusEnd();
			double arc = curve.getArcRad();
			spiral = re != rs;

			if (spiral && steps < 2)
				return fail(SINGLE_STEP_SPIRAL);

			if (spiral)
			{
				// the game's steps: equal length, radius changing by a fixed amount each step
				double dr = (re - rs) / (steps - 1);
				double stepLength = stepLength(rs, dr, arc, length, steps, true);

				// split on a step boundary
				steps1 = (int) Math.round(t * steps);
				steps1 = Math.max(1, Math.min(steps - 1, steps1));
				steps2 = steps - steps1;
				t = (double) steps1 / steps;
				for (int i = 0; i < steps1; i++)
					arc1 += stepLength / (rs + i * dr);
				arc2 = arc - arc1;
				radiusEnd1 = rs + (steps1 - 1) * dr;
				radiusStart2 = rs + steps1 * dr;
			}
			else
			{
				arc1 = arc * t;
				arc2 = arc - arc1;
				radiusEnd1 = radiusStart2 = rs;
			}
		}

		Segment original = (Segment) shape.clone();
		Segment piece2;

		if (isCurve)
		{
			Curve curve = (Curve) shape;
			Curve newCurve = new Curve(curve.getType(), curve);
			double re = curve.getValidRadiusEnd();

			curve.setArcDeg(Math.toDegrees(arc1));
			newCurve.setArcDeg(Math.toDegrees(arc2));
			newCurve.setRadiusStart(radiusStart2);
			if (spiral)
			{
				curve.setRadiusEnd(radiusEnd1);
				// a piece of one step is an arc: its radii the same (re is only about
				// radiusStart2 then, rounded)
				newCurve.setRadiusEnd(steps2 == 1 ? radiusStart2 : re);
			}
			else
			{
				newCurve.setRadiusEnd(curve.hasRadiusEnd() ? re : Double.NaN);
			}
			piece2 = newCurve;
		}
		else
		{
			Straight newStraight = new Straight();
			shape.setLength(length * t);
			newStraight.setLength(length * (1 - t));
			piece2 = newStraight;
		}

		Segment previous = pos > 0 ? data.get(pos - 1) : null;
		splitAttributes(original, previous, shape, piece2, t, length, steps, spiral, steps1, steps2);

		// a name no segment has
		piece2.setName(data.newSegmentName(isCurve));

		data.insertElementAt(piece2, pos + 1);

		// make sure the pieces end at the original's heights: a piece without an
		// explicit end height gets one from the grade, which needn't follow the spline
		editorFrame.getTrackData().calculateSegmentValues(editorFrame);
		fixEndHeights(shape, splitHeights[0], splitHeights[1], splitHeights[2]);
		// the second piece starts where the first ends now
		editorFrame.getTrackData().calculateSegmentValues(editorFrame);
		fixEndHeights(piece2, original.getCalculatedHeightEnd(), original.getCalculatedHeightEndLeft(), original.getCalculatedHeightEndRight());
		editorFrame.getTrackData().calculateSegmentValues(editorFrame);

		return piece2;
	}

	/**
	 * @return why the last splitAtFraction() returned null, or null if it split
	 */
	public String getProblem()
	{
		return problem;
	}

	private Segment fail(String problem)
	{
		this.problem = problem;
		return null;
	}

	/**
	 * Length of each of the game's steps along the center line. A spiral's
	 * steps are scaled so that their angles add up to the arc.
	 */
	private static double stepLength(double rs, double dr, double arc, double length, int steps, boolean spiral)
	{
		double stepLength = length / steps;
		if (spiral)
		{
			double angle = 0;
			for (int i = 0; i < steps; i++)
				angle += stepLength / (rs + i * dr);
			stepLength *= arc / angle;
		}
		return stepLength;
	}

	/**
	 * Length the game uses for the profile (for a spiral this is not the
	 * length actually driven).
	 */
	public static double formulaLength(Segment segment)
	{
		if (segment instanceof Curve)
		{
			Curve curve = (Curve) segment;
			return (curve.getRadiusStart() + curve.getValidRadiusEnd()) / 2 * curve.getArcRad();
		}
		return segment.getLength();
	}

	/**
	 * How long a segment is along its center line as the game builds it: how far a car
	 * drives. A straight's and an arc's is formulaLength(); a spiral's isn't: the game
	 * works its steps out from that, then scales them so they turn through the arc.
	 * Its steps are all as long, so a fraction of this is the same fraction of
	 * formulaLength() (splitAtFraction).
	 *
	 * @param context the track, for how many steps the game builds the segment in
	 * @param segment the segment
	 * @return the length, m
	 */
	public static double drivenLength(TrackContext context, Segment segment)
	{
		double length = formulaLength(segment);
		if (!(segment instanceof Curve) || !(length > 0))
			return length;
		Curve curve = (Curve) segment;
		double rs = curve.getRadiusStart(), re = curve.getValidRadiusEnd();
		int steps = segment.getValidSteps(context, length);
		// (one step is an arc of the start's radius)
		if (re == rs || steps < 1)
			return length;
		if (steps == 1)
			return rs * curve.getArcRad();
		double driven = stepLength(rs, (re - rs) / (steps - 1), curve.getArcRad(), length, steps, true) * steps;
		return driven > 0 ? driven : length;
	}

	private int steps(Segment segment, double length)
	{
		return segment.getValidSteps(editorFrame, length);
	}

	private boolean hasSpline(Segment segment)
	{
		return segment.isSpline();
	}

	/** The game's profile spline: tangents are slopes in % of the segment length. */
	private static double height(double z0, double z1, double tan0, double tan1, double length, double t)
	{
		double t2 = t * t, t3 = t2 * t;
		return (2 * t3 - 3 * t2 + 1) * z0 + (3 * t2 - 2 * t3) * z1 +
			   (t3 - 2 * t2 + t) * tan0 / 100 * length + (t3 - t2) * tan1 / 100 * length;
	}

	/** d(height)/dt of the spline above. */
	private static double heightRate(double z0, double z1, double tan0, double tan1, double length, double t)
	{
		double t2 = t * t;
		return (6 * t2 - 6 * t) * z0 + (6 * t - 6 * t2) * z1 +
			   (3 * t2 - 4 * t + 1) * tan0 / 100 * length + (3 * t2 - 2 * t) * tan1 / 100 * length;
	}

	/** heights at the split: center, left, right */
	private final double[]	splitHeights	= new double[3];

	private void fixHeight(double actual, double wanted, Runnable set)
	{
		if (!Double.isNaN(wanted) && Math.abs(actual - wanted) > 0.0005)
			set.run();
	}

	/**
	 * Gives a piece the end heights wanted (center, left and right) where it doesn't
	 * end at them: the center's when the edges are level with it, else the left's and
	 * the right's, as an end height ("z end") makes both edges that high and so would
	 * flatten a banked or tilted end (and the next segment then starts lower or higher
	 * on one side: a step across the road and its sides).
	 */
	private void fixEndHeights(Segment piece, double center, double left, double right)
	{
		boolean level = !Double.isNaN(left) && !Double.isNaN(right) && Math.abs(left - right) <= 0.0005 && Math.abs(center - left) <= 0.0005;
		if (Double.isNaN(left) || Double.isNaN(right) || level && !piece.hasHeightEndLeft() && !piece.hasHeightEndRight())
		{
			fixHeight(piece.getCalculatedHeightEnd(), center, () -> piece.setHeightEnd(center));
			return;
		}
		if (Math.abs(piece.getCalculatedHeightEndLeft() - left) <= 0.0005 && Math.abs(piece.getCalculatedHeightEndRight() - right) <= 0.0005)
			return;
		piece.setHeightEnd(Double.NaN);
		piece.setHeightEndLeft(left);
		piece.setHeightEndRight(right);
	}

	private static boolean differ(double a, double b)
	{
		return Math.abs(a - b) > 1e-9;
	}

	private void splitAttributes(Segment original, Segment previous, Segment piece1, Segment piece2, double t, double length,
								 int steps, boolean spiral, int steps1, int steps2)
	{
		double length1 = formulaLength(piece1);
		double length2 = formulaLength(piece2);

		// settings the second piece shares with the original
		piece2.setSurface(original.getSurface());
		piece2.setProfil(original.getProfil());
		piece2.setProfilStepsLength(original.getProfilStepsLength());
		piece2.setGrade(original.getGrade());
		piece2.setPenalty(original.getPenalty());
		piece2.setEnvMapIndex(original.getEnvMapIndex());
		piece2.setDovFactor(original.getDovFactor());

		// steps: a spiral, or a split on a step boundary, keeps the steps each piece
		// covered; otherwise keep an explicit count roughly in proportion
		if (spiral || steps1 > 0)
		{
			if (original.hasProfilSteps() || steps(piece1, length1) != steps1)
				piece1.setProfilSteps(steps1);
			if (original.hasProfilSteps() || steps(piece2, length2) != steps2)
				piece2.setProfilSteps(steps2);
		}
		else if (original.hasProfilSteps())
		{
			int count1 = Math.max(1, Math.min(steps - 1, (int) Math.round(steps * t)));
			piece1.setProfilSteps(count1);
			piece2.setProfilSteps(Math.max(1, steps - count1));
		}

		splitSide(original, original.getLeft(), piece1.getLeft(), piece2.getLeft(),
				original.getValidLeftSideStartWidth(editorFrame), original.getValidLeftSideEndWidth(editorFrame), t, false, length1, length2);
		splitSide(original, original.getRight(), piece1.getRight(), piece2.getRight(),
				original.getValidRightSideStartWidth(editorFrame), original.getValidRightSideEndWidth(editorFrame), t, true, length1, length2);
		splitBorder(original, original.getLeft(), piece1.getLeft(), piece2.getLeft(), false, t);
		splitBorder(original, original.getRight(), piece1.getRight(), piece2.getRight(), true, t);

		// variable track width: the half widths change linearly along the segment, so the
		// first piece ends at the width where it is split, and the second ends at the
		// original's end (its start is the first piece's end)
		if (original.hasMainWidths())
		{
			// the values, kept whether or not the track is built with them
			double[] w = original.getValidMainWidths(editorFrame.getTrackData());
			if (!Double.isNaN(original.getWidthEndLeft()))
			{
				piece1.setWidthEndLeft(w[0] + (w[2] - w[0]) * t);
				piece2.setWidthEndLeft(original.getWidthEndLeft());
			}
			if (!Double.isNaN(original.getWidthEndRight()))
			{
				piece1.setWidthEndRight(w[1] + (w[3] - w[1]) * t);
				piece2.setWidthEndRight(original.getWidthEndRight());
			}
		}

		// banking changes linearly over the steps
		double bankingStart = original.getValidBankingStart(editorFrame);
		if (!Double.isNaN(bankingStart) && original.hasBankingEnd())
		{
			double banking = bankingStart + (original.getBankingEnd() - bankingStart) * t;
			piece1.setBankingEnd(banking);
			piece2.setBankingStart(banking);
			piece2.setBankingEnd(original.getBankingEnd());
		}

		// heights
		double zc = height(original.getCalculatedHeightStart(), original.getCalculatedHeightEnd(),
				original.getCalculatedStartTangent(), original.getCalculatedEndTangent(), length, t);
		double zl = height(original.getCalculatedHeightStartLeft(), original.getCalculatedHeightEndLeft(),
				original.getCalculatedStartTangentLeft(), original.getCalculatedEndTangentLeft(), length, t);
		double zr = height(original.getCalculatedHeightStartRight(), original.getCalculatedHeightEndRight(),
				original.getCalculatedStartTangentRight(), original.getCalculatedEndTangentRight(), length, t);

		boolean spline = hasSpline(original);
		if (!spline)
		{
			// linear profile
			zc = original.getCalculatedHeightStart() + (original.getCalculatedHeightEnd() - original.getCalculatedHeightStart()) * t;
			zl = original.getCalculatedHeightStartLeft() + (original.getCalculatedHeightEndLeft() - original.getCalculatedHeightStartLeft()) * t;
			zr = original.getCalculatedHeightStartRight() + (original.getCalculatedHeightEndRight() - original.getCalculatedHeightStartRight()) * t;
		}

		splitHeights[0] = zc;
		splitHeights[1] = zl;
		splitHeights[2] = zr;

		// the original's end heights are the second piece's, and the first ends where
		// it's split; the second starts where the first ends, as a segment without
		// start heights does: given its own, the two could differ (where the center's
		// end height overrides the edges', the center's spline isn't halfway between
		// theirs), a step across the road and its sides
		if (original.hasHeightEnd())
		{
			piece1.setHeightEnd(zc);
			piece2.setHeightEnd(original.getHeightEnd());
		}
		if (original.hasHeightEndLeft())
		{
			piece1.setHeightEndLeft(zl);
			piece2.setHeightEndLeft(original.getHeightEndLeft());
		}
		if (original.hasHeightEndRight())
		{
			piece1.setHeightEndRight(zr);
			piece2.setHeightEndRight(original.getHeightEndRight());
		}

		if (!spline)
			return;

		// the split point gets new tangents; anything explicit at the original's
		// end now belongs to the second piece
		piece1.setProfilEndTangent(Double.NaN);
		piece1.setProfilEndTangentLeft(Double.NaN);
		piece1.setProfilEndTangentRight(Double.NaN);

		// slopes at the split, and at the original's ends, as tangents of each piece
		// (equal to the slope for straights and arcs; scaled for a spiral, whose
		// profile length isn't the sum of its pieces')
		boolean separate = differ(original.getCalculatedStartTangentLeft(), original.getCalculatedStartTangentRight()) ||
						   differ(original.getCalculatedEndTangentLeft(), original.getCalculatedEndTangentRight()) ||
						   original.hasProfilStartTangentLeft() || original.hasProfilStartTangentRight() ||
						   original.hasProfilEndTangentLeft() || original.hasProfilEndTangentRight();

		if (!separate)
		{
			double rate = heightRate(original.getCalculatedHeightStart(), original.getCalculatedHeightEnd(),
					original.getCalculatedStartTangent(), original.getCalculatedEndTangent(), length, t);
			double end1 = 100 * t * rate / length1;
			double start2 = 100 * (1 - t) * rate / length2;
			// the original's slopes at its ends, as the pieces' (scaled too)
			double end2 = original.getCalculatedEndTangent() * (1 - t) * length / length2;
			double start1 = original.getCalculatedStartTangent() * t * length / length1;
			if (differ(start1, original.getCalculatedStartTangent()))
				piece1.setProfilStartTangent(start1);

			// a segment's start and end tangents both default to the previous
			// segment's end tangent, so only write what differs from that
			double inherited = previous != null ? previous.getCalculatedEndTangent() : 0;
			if (differ(end1, inherited))
				piece1.setProfilEndTangent(end1);
			else
				end1 = inherited;
			if (differ(start2, end1))
				piece2.setProfilStartTangent(start2);
			if (original.hasProfilEndTangent() || differ(end2, end1))
				piece2.setProfilEndTangent(end2);
		}
		else
		{
			splitTangents(original, piece1, piece2, t, length, length1, length2, true);
			splitTangents(original, piece1, piece2, t, length, length1, length2, false);
		}
	}

	private void splitTangents(Segment original, Segment piece1, Segment piece2, double t,
							   double length, double length1, double length2, boolean left)
	{
		double z0 = left ? original.getCalculatedHeightStartLeft() : original.getCalculatedHeightStartRight();
		double z1 = left ? original.getCalculatedHeightEndLeft() : original.getCalculatedHeightEndRight();
		double start1 = left ? original.getCalculatedStartTangentLeft() : original.getCalculatedStartTangentRight();
		double end2 = left ? original.getCalculatedEndTangentLeft() : original.getCalculatedEndTangentRight();
		double rate = heightRate(z0, z1, start1, end2, length, t);
		double end1 = 100 * t * rate / length1;
		double start2 = 100 * (1 - t) * rate / length2;
		// the original's slopes at its ends, as the pieces' (scaled too)
		double first = start1 * t * length / length1;
		end2 *= (1 - t) * length / length2;

		if (left)
		{
			if (differ(first, start1))
				piece1.setProfilStartTangentLeft(first);
			piece1.setProfilEndTangentLeft(end1);
			piece2.setProfilStartTangentLeft(start2);
			piece2.setProfilEndTangentLeft(end2);
		}
		else
		{
			if (differ(first, start1))
				piece1.setProfilStartTangentRight(first);
			piece1.setProfilEndTangentRight(end1);
			piece2.setProfilStartTangentRight(start2);
			piece2.setProfilEndTangentRight(end2);
		}

	}

	private void splitSide(Segment original, SegmentSide side, SegmentSide side1, SegmentSide side2,
						   double startWidth, double endWidth, double t, boolean right, double length1, double length2)
	{
		// CSR, experimental: a side whose width follows its tangents (edge mode spline)
		utils.circuit.GameSides.State state = editorFrame.getVariableBorderWidth() ? utils.circuit.GameSides.of(original, right, editorFrame) : null;
		if (state != null && state.sideSpline && state.length > 0)
			splitSpline(side, side1, side2, state, t, length1, length2);
		else if (!Double.isNaN(startWidth) && !Double.isNaN(endWidth) && differ(startWidth, endWidth))
		{
			double width = startWidth + (endWidth - startWidth) * t;
			side1.setSideEndWidth(width);
			side2.setSideStartWidth(width);
			side2.setSideEndWidth(endWidth);
		}

		// CSR, experimental: its strips' distances and widths change linearly along the segment
		// too, so each strip in the first piece ends where it's split and starts there in the second
		if (side.hasStrips())
		{
			java.util.List<utils.circuit.SideStrip> first = new java.util.ArrayList<utils.circuit.SideStrip>(), second = new java.util.ArrayList<utils.circuit.SideStrip>();
			for (utils.circuit.SideStrip strip : side.getStrips())
			{
				first.add(strip.between(0, t));
				second.add(strip.between(t, 1));
			}
			side1.setStrips(first);
			side2.setStrips(second);
		}

		// CSR, experimental: the outer edge's heights change linearly along the segment,
		// so the first piece ends where it is split and the second ends at the original's end
		double outsideStart = side.getSideStartHeight(), outsideEnd = side.getSideEndHeight();
		if (!Double.isNaN(outsideStart) || !Double.isNaN(outsideEnd))
		{
			double split = Double.isNaN(outsideStart) || Double.isNaN(outsideEnd) ? Double.NaN : outsideStart + (outsideEnd - outsideStart) * t;
			side1.setSideEndHeight(split);
			side2.setSideStartHeight(split);
			side2.setSideEndHeight(outsideEnd);
		}

		side2.setSideSurface(side.getSideSurface());
		// CSR, experimental: its barrier kept where it is on the earth, as the original's
		side2.setBarrierLocked(side.isBarrierLocked());

		side2.setBorderWidth(side.getBorderWidth());
		side2.setBorderStyle(side.getBorderStyle());
		side2.setBorderSurface(side.getBorderSurface());
		side2.setBorderHeight(side.getBorderHeight());

		side2.setBarrierStyle(side.getBarrierStyle());
		side2.setBarrierSurface(side.getBarrierSurface());
		side2.setBarrierHeight(side.getBarrierHeight());
		side2.setBarrierWidth(side.getBarrierWidth());
	}

	/**
	 * CSR, experimental: a side whose width follows its curve, set by its slopes at its
	 * ends (edge mode spline, GameSides.State.sideWidthAt). Each piece's part of the
	 * curve is the same curve, so each gets its width and slope where it's split, and
	 * the original's ends: both pieces are spline, the edge where it was. A slope is %
	 * of the length it's along, so the ends' are made each piece's (a spiral's pieces
	 * aren't the same fractions of its length as of its steps). A slope the original
	 * doesn't set at its start is the side before's, still the first piece's; at its
	 * end it would be the first piece's, so the second piece gets it set.
	 */
	private static void splitSpline(SegmentSide side, SegmentSide side1, SegmentSide side2, utils.circuit.GameSides.State state, double t,
									double length1, double length2)
	{
		double length = state.length;
		double p0 = state.sideStartWidth, p1 = state.sideEndWidth;
		double m0 = state.sideStartTangent / 100.0 * length, m1 = state.sideEndTangent / 100.0 * length;
		double width = state.sideWidthAt(t);
		// the curve's slope where it's split: d width / d t
		double t2 = t * t;
		double d1 = 6 * t - 6 * t2, d2 = 3 * t2 - 4 * t + 1, d3 = 3 * t2 - 2 * t;
		double slope = -d1 * p0 + d1 * p1 + d2 * m0 + d3 * m1;
		double fraction1 = length1 > 0 ? t * length / length1 : 1, fraction2 = length2 > 0 ? (1 - t) * length / length2 : 1;
		side1.setSideEndWidth(round(width));
		side1.setSideEndTangent(round(100.0 * slope / length * fraction1));
		if (!Double.isNaN(side.getSideStartTangent()))
			side1.setSideStartTangent(round(side.getSideStartTangent() * fraction1));
		side2.setSideEdgeMode(side.getSideEdgeMode());
		side2.setSideStartWidth(round(width));
		side2.setSideEndWidth(p1);
		side2.setSideStartTangent(round(100.0 * slope / length * fraction2));
		side2.setSideEndTangent(round(state.sideEndTangent * fraction2));
	}

	/** to a hundred-thousandth: what's saved is the value, not its float noise */
	private static double round(double v)
	{
		return Math.round(v * 100000.0) / 100000.0;
	}

	/**
	 * A border whose width or height changes along the segment (CSR, experimental):
	 * each piece has the part of the change along it, so the border keeps its shape
	 */
	private void splitBorder(Segment original, SegmentSide side, SegmentSide side1, SegmentSide side2, boolean right, double t)
	{
		side2.setBorderStartWidth(side.getBorderStartWidth());
		side2.setBorderEndWidth(side.getBorderEndWidth());
		side2.setBorderStartHeight(side.getBorderStartHeight());
		side2.setBorderEndHeight(side.getBorderEndHeight());
		// its strips (CSR, experimental): their distances, widths and heights change
		// linearly along the segment, so each strip in the first piece ends where it's
		// split and starts there in the second
		if (side.hasBorderStrips())
		{
			java.util.List<utils.circuit.BorderStrip> first = new java.util.ArrayList<utils.circuit.BorderStrip>(),
				second = new java.util.ArrayList<utils.circuit.BorderStrip>();
			for (utils.circuit.BorderStrip strip : side.getBorderStrips())
			{
				first.add(strip.between(0, t));
				second.add(strip.between(t, 1));
			}
			side1.setBorderStrips(first);
			side2.setBorderStrips(second);
		}
		if (!editorFrame.getVariableBorderWidth())
			return;

		utils.circuit.GameSides.State state = utils.circuit.GameSides.of(original, right, editorFrame);
		if (differ(state.borderStartWidth, state.borderEndWidth))
		{
			double width = state.borderStartWidth + (state.borderEndWidth - state.borderStartWidth) * t;
			side1.setBorderWidth(Double.NaN);
			side1.setBorderStartWidth(state.borderStartWidth);
			side1.setBorderEndWidth(width);
			side2.setBorderWidth(Double.NaN);
			side2.setBorderStartWidth(width);
			side2.setBorderEndWidth(state.borderEndWidth);
		}
		if (differ(state.borderStartHeight, state.borderEndHeight))
		{
			double height = state.borderStartHeight + (state.borderEndHeight - state.borderStartHeight) * t;
			side1.setBorderHeight(Double.NaN);
			side1.setBorderStartHeight(state.borderStartHeight);
			side1.setBorderEndHeight(height);
			side2.setBorderHeight(Double.NaN);
			side2.setBorderStartHeight(height);
			side2.setBorderEndHeight(state.borderEndHeight);
		}
	}
}
