/*
 *   Segment.java
 *   Created on 9 ??? 2005
 *
 *    The Segment.java is part of TrackEditor-0.6.0.
 *
 *    TrackEditor-0.6.0 is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    TrackEditor-0.6.0 is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 *
 *    You should have received a copy of the GNU General Public License
 *    along with TrackEditor-0.6.0; if not, write to the Free Software
 *    Foundation, Inc., 59 Temple Place, Suite 330, Boston, MA  02111-1307  USA
 */
package utils.circuit;

import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.event.ActionListener;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.io.PrintStream;
import java.util.Vector;

import utils.Properties;
import utils.MutableDouble;
import utils.check.TrackContext;

/**
 * @author Patrice Espie , Charalampos Alexopoulos
 *
 * TODO To change the template for this generated type comment go to Window -
 * Preferences - Java - Code Style - Code Templates
 */

public class Segment implements Cloneable
{
	// what the segment dialog accepts, many times what real tracks use (their
	// steps are 1 m or longer, at most 50 of them, and their segments at most
	// about 1 km long): more steps than this make the editor slow or run out of
	// memory, as it builds every step
	/** the shortest steps length, other than 0 (none) */
	public static final double	MIN_PROFIL_STEPS_LENGTH	= 0.1;
	/** the most steps the Steps value can ask for */
	public static final int		MAX_PROFIL_STEPS		= 1000;
	/** the most steps the editor builds a segment in, whatever asks for them */
	public static final int		MAX_STEPS				= 10000;
	/** the longest straight, in m */
	public static final double	MAX_LENGTH				= 10000;
	/** the largest radius, in m */
	public static final double	MAX_RADIUS				= 10000;
	/** the largest arc, in degrees: five full turns */
	public static final double	MAX_ARC					= 1800;
	/**
	 * the most steps the editor builds the whole track in: each takes about 2 KB,
	 * so this is about 230 MB, and many times the steps of a real track
	 */
	public static final int		MAX_TRACK_STEPS			= 100000;

	public enum Where { LEFT, CENTER, RIGHT }

	private Vector<SegmentSideListener>	segmentListeners	= new Vector<SegmentSideListener>();

	// neighbours
	public Segment			previousShape;
	public Segment			nextShape;

	protected String		name					= "";
	protected String		comment					= null;

	protected SegmentSide	left					= new SegmentSide(false);
	protected SegmentSide	right					= new SegmentSide(true);
	//	 type
	protected String		type;
	protected int			count;
	public double			startTrackAlpha;
	public double			endTrackAlpha;
	public Point2D.Double	startTrackCenter		= new Point2D.Double();
	public Point2D.Double	endTrackCenter			= new Point2D.Double();
	public double			distFromCircuitStart;
	public int				nbSteps					= 1;
	public double			stepLength;

	// All datas
	protected double		length					= Double.NaN;
	protected String		surface					= null;

	protected double		heightStart				= Double.NaN;
	protected double		heightStartLeft			= Double.NaN;
	protected double		heightStartRight		= Double.NaN;

	protected double		heightEnd				= Double.NaN;
	protected double		heightEndLeft			= Double.NaN;
	protected double		heightEndRight			= Double.NaN;

	protected double		grade					= Double.NaN;
	protected double		bankingStart			= Double.NaN;
	protected double		bankingEnd				= Double.NaN;

	protected String		profil					= null;
	protected int			profilSteps				= Integer.MAX_VALUE;
	protected double		profilStepsLength		= Double.NaN;
	protected double		profilStartTangent		= Double.NaN;
	protected double		profilEndTangent		= Double.NaN;
	protected double		profilStartTangentLeft	= Double.NaN;
	protected double		profilEndTangentLeft	= Double.NaN;
	protected double		profilStartTangentRight	= Double.NaN;
	protected double		profilEndTangentRight	= Double.NaN;

	// Speed Dreams attributes the editor doesn't edit but must preserve
	protected int			penalty					= Integer.MAX_VALUE;
	protected int			envMapIndex				= Integer.MAX_VALUE;
	protected double		dovFactor				= Double.NaN;

	/*
	 * Variable track width: the main track's half widths, from the center line to
	 * its left and right edges, at the segment's start and end ("width start left",
	 * "width start right", "width end left", "width end right"). NaN when not set:
	 * a start that isn't set is the previous segment's end, an end that isn't set
	 * is the start, and the first segment starts at half the Main Track width.
	 * They change linearly along the segment. See getValidMainWidths.
	 */
	protected double		widthStartLeft			= Double.NaN;
	protected double		widthStartRight			= Double.NaN;
	protected double		widthEndLeft			= Double.NaN;
	protected double		widthEndRight			= Double.NaN;

	// calculated values
	protected double		calculatedHeightStart 		= Double.NaN;
	protected double		calculatedHeightStartLeft 	= Double.NaN;
	protected double		calculatedHeightStartRight 	= Double.NaN;
	protected double		calculatedHeightEnd			= Double.NaN;
	protected double		calculatedHeightEndLeft		= Double.NaN;
	protected double		calculatedHeightEndRight 	= Double.NaN;
	protected double		calculatedGrade 			= Double.NaN;
	protected double		calculatedBankingStart 		= Double.NaN;
	protected double		calculatedBankingEnd 		= Double.NaN;
	protected double		calculatedStartTangent		= Double.NaN;
	protected double		calculatedEndTangent		= Double.NaN;
	protected double		calculatedStartTangentLeft	= Double.NaN;
	protected double		calculatedEndTangentLeft	= Double.NaN;
	protected double		calculatedStartTangentRight	= Double.NaN;
	protected double		calculatedEndTangentRight	= Double.NaN;

	// shape to be drawn
	public Point3D			points[];
	public Point2D.Double	trPoints[];

	// datas for fast 'draw' process
	int						xToDraw[]			= new int[4];
	int						yToDraw[]			= new int[4];

	double dx;
	double dy;

	protected Rectangle2D.Double	boundingRectangle	= new Rectangle2D.Double(0, 0, 0, 0);
	// everything drawn, barriers included, for finding the segment under the mouse
	protected Rectangle2D.Double	selectionRectangle	= new Rectangle2D.Double(0, 0, 0, 0);

	protected static final int	TRACK_START_LEFT			= 0;
	protected static final int	TRACK_END_LEFT				= 1;
	protected static final int	TRACK_END_RIGHT				= 2;
	protected static final int	TRACK_START_RIGHT			= 3;
	protected static final int	LEFT_BORDER_START_LEFT		= 4;
	protected static final int	LEFT_BORDER_END_LEFT		= 5;
	protected static final int	LEFT_BORDER_END_RIGHT		= 6;
	protected static final int	LEFT_BORDER_START_RIGHT		= 7;
	protected static final int	LEFT_SIDE_START_LEFT		= 8;
	protected static final int	LEFT_SIDE_END_LEFT			= 9;
	protected static final int	LEFT_SIDE_END_RIGHT			= 10;
	protected static final int	LEFT_SIDE_START_RIGHT		= 11;
	protected static final int	LEFT_BARRIER_START_LEFT		= 12;
	protected static final int	LEFT_BARRIER_END_LEFT		= 13;
	protected static final int	LEFT_BARRIER_END_RIGHT		= 14;
	protected static final int	LEFT_BARRIER_START_RIGHT	= 15;
	protected static final int	RIGHT_BORDER_START_RIGHT	= 16;
	protected static final int	RIGHT_BORDER_END_RIGHT		= 17;
	protected static final int	RIGHT_BORDER_END_LEFT		= 18;
	protected static final int	RIGHT_BORDER_START_LEFT		= 19;
	protected static final int	RIGHT_SIDE_START_RIGHT		= 20;
	protected static final int	RIGHT_SIDE_END_RIGHT		= 21;
	protected static final int	RIGHT_SIDE_END_LEFT			= 22;
	protected static final int	RIGHT_SIDE_START_LEFT		= 23;
	protected static final int	RIGHT_BARRIER_START_RIGHT	= 24;
	protected static final int	RIGHT_BARRIER_END_RIGHT		= 25;
	protected static final int	RIGHT_BARRIER_END_LEFT		= 26;
	protected static final int	RIGHT_BARRIER_START_LEFT	= 27;
	protected static final int	ARROW_START_LEFT			= 28;
	protected static final int	ARROW_END_LEFT				= 29;
	protected static final int	ARROW_END_RIGHT				= 30;
	protected static final int	ARROW_START_RIGHT			= 31;

	/** the parts of a segment draw(Graphics, AffineTransform, int) draws: its road */
	public static final int		DRAW_ROAD					= 1;
	/** its borders (curbs) */
	public static final int		DRAW_CURBS					= 2;
	/** its sides */
	public static final int		DRAW_SIDES					= 4;
	/** its barriers */
	public static final int		DRAW_BARRIERS				= 8;
	/** all of it */
	public static final int		DRAW_ALL					= DRAW_ROAD | DRAW_CURBS | DRAW_SIDES | DRAW_BARRIERS;

	/**
	 * Which segment this is, kept by its copies (clone()), so an undo step can find
	 * it after segments were inserted or removed before it, or the list was
	 * replaced by copies (pit generation); a new segment, also a split's second
	 * piece, gets its own
	 */
	private static long	nextUid	= 1;
	private long		uid		= nextUid++;

	/**
	 * Takes another segment's identity: a segment made another kind (a curve a
	 * straight) is still the same segment, for undo steps that look for it.
	 */
	public void takeUid(Segment other)
	{
		uid = other.uid;
	}

	public long getUid()
	{
		return uid;
	}

	public Segment()
	{
		this(null);
	}

	public Segment(String type)
	{
		this.type = type;
		setProperties();
	}

	public Segment(String name, String type)
	{
		this.name = name;
		this.type = type;
		setProperties();
	}

	public void set(Segment segment)
	{
		setShared(segment);
	}

	/**
	 * Takes the values every kind of segment has (the sides, heights, banking,
	 * profile, surface, name, widths...) from another, which may be another kind:
	 * a curve made a straight, or a straight a curve. The type comes too: set it
	 * after.
	 */
	public void setShared(Segment segment)
	{
		left.set(segment.left);
		right.set(segment.right);
		name = segment.name;
		type = segment.type;
		comment = segment.comment;
		length = segment.length;
		nbSteps = segment.nbSteps;
		stepLength = segment.stepLength;
		surface = segment.surface;
		heightStart = segment.heightStart;
		heightStartLeft = segment.heightStartLeft;
		heightStartRight = segment.heightStartRight;
		heightEnd = segment.heightEnd;
		heightEndLeft = segment.heightEndLeft;
		heightEndRight = segment.heightEndRight;
		grade = segment.grade;
		bankingStart = segment.bankingStart;
		bankingEnd = segment.bankingEnd;
		profil = segment.profil;
		profilSteps = segment.profilSteps;
		profilStepsLength = segment.profilStepsLength;
		profilStartTangent = segment.profilStartTangent;
		profilEndTangent = segment.profilEndTangent;
		profilStartTangentLeft = segment.profilStartTangentLeft;
		profilEndTangentLeft = segment.profilEndTangentLeft;
		profilStartTangentRight = segment.profilStartTangentRight;
		profilEndTangentRight = segment.profilEndTangentRight;
		penalty = segment.penalty;
		envMapIndex = segment.envMapIndex;
		dovFactor = segment.dovFactor;
		widthStartLeft = segment.widthStartLeft;
		widthStartRight = segment.widthStartRight;
		widthEndLeft = segment.widthEndLeft;
		widthEndRight = segment.widthEndRight;
		calculatedHeightStart = segment.calculatedHeightStart;
		calculatedHeightStartLeft = segment.calculatedHeightStartLeft;
		calculatedHeightStartRight = segment.calculatedHeightStartRight;
		calculatedHeightEnd = segment.calculatedHeightEnd;
		calculatedHeightEndLeft = segment.calculatedHeightEndLeft;
		calculatedHeightEndRight = segment.calculatedHeightEndRight;
		calculatedGrade = segment.calculatedGrade;
		calculatedBankingStart = segment.calculatedBankingStart;
		calculatedBankingEnd = segment.calculatedBankingEnd;
		calculatedStartTangent = segment.calculatedStartTangent;
		calculatedEndTangent = segment.calculatedEndTangent;
		calculatedStartTangentLeft = segment.calculatedStartTangentLeft;
		calculatedEndTangentLeft = segment.calculatedEndTangentLeft;
		calculatedStartTangentRight = segment.calculatedStartTangentRight;
		calculatedEndTangentRight = segment.calculatedEndTangentRight;
		points = copyPoints(segment.points);
		trPoints = copyPoints(segment.trPoints);
		// the bounds too, or the restored shape is still clicked where it was
		boundingRectangle = (Rectangle2D.Double) segment.boundingRectangle.clone();
		selectionRectangle = (Rectangle2D.Double) segment.selectionRectangle.clone();
		xToDraw = segment.xToDraw == null ? null : segment.xToDraw.clone();
		yToDraw = segment.yToDraw == null ? null : segment.yToDraw.clone();
		dx = segment.dx;
		dy = segment.dy;
	}

	/**
	 * @return Returns the left.
	 */
	public SegmentSide getLeft()
	{
		return left;
	}
	/**
	 * @param left
	 *            The left to set.
	 */
	public void setLeft(SegmentSide left)
	{
		this.left = left;
	}
	/**
	 * @return Returns the right.
	 */
	public SegmentSide getRight()
	{
		return right;
	}
	/**
	 * @param right
	 *            The right to set.
	 */
	public void setRight(SegmentSide right)
	{
		this.right = right;
	}
	/**
	 * @return Returns the name.
	 */
	public String getName()
	{
		if (name == null || name.equals(""))
		{
			name = String.valueOf(count);
		}
		return name;
	}
	/**
	 * @param name
	 *            The name to set.
	 */
	public void setName(String name)
	{
		this.name = name;
	}
	
	public String getComment()
	{
		return comment;
	}

	public void setComment(String comment)
	{
		this.comment = comment;
	}

	/**
	 * @return Returns the surface.
	 */
	public String getSurface()
	{
		return surface;
	}
	/**
	 * @param surface
	 *            The surface to set.
	 */
	public void setSurface(String surface)
	{
		this.surface = surface;
	}
	/**
	 * @return the segment's center line in track coordinates: the line its length and
	 *         a curve's radius are measured along, and the main track's half widths
	 *         from (with variable track width it needn't be halfway between the
	 *         edges); null before the segment's shape is worked out
	 */
	public java.awt.geom.Path2D.Double centerLine()
	{
		if (points == null || points.length == 0)
			return null;
		java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
		path.moveTo(startTrackCenter.x, startTrackCenter.y);
		path.lineTo(endTrackCenter.x, endTrackCenter.y);
		return path;
	}

	public Segment copyTo(Segment shape)
	{
		shape.points = points.clone();
		shape.trPoints = trPoints.clone();
		shape.type = new String(type);
		shape.xToDraw = xToDraw.clone();
		shape.yToDraw = yToDraw.clone();

		return shape;
	}

	// adapted from: https://web.archive.org/web/20130126163405/http://geomalgorithms.com/a03-_inclusion.html
	// Copyright 2000 softSurfer, 2012 Dan Sunday
	protected double isLeft(Point2D.Double P0, Point2D.Double P1, Point2D.Double P2)
	{
		return ((P1.x - P0.x) * (P2.y - P0.y) - (P2.x -  P0.x) * (P1.y - P0.y));
	}
	
	public boolean contains(Point2D.Double point)
	{
		if (points == null)
			return false;
		
		for (int i = 0; i < points.length; i += 4)
		{
			int count = 0;

			for (int j = 0; j < 4; j++)
			{
				int start = i + j;
				int next = i + ((j + 1) % 4);

				if (points[start].y <= point.y)
				{
					if (points[next].y > point.y)
					{
						if (isLeft(points[start], points[next], point) > 0)
							++count;
					}
				}
				else
				{
					if (points[next].y <= point.y)
					{
						if (isLeft(points[start], points[next], point) < 0)
							--count;
					}
				}
			}

			if (count != 0)
				return true;
		}

		return false;
	}

	/**
	 * @return how long the step from point o is along the road's middle, m: the measure
	 *         along the track the barrier plan, the road's surfaces, the zippers and the
	 *         cuts share. From its two ends' middles round the arc the road turns through
	 *         there (the angle between its two ends' lines across), not straight between
	 *         them: a straight line is shorter, by more the longer the step, so a segment
	 *         split into more steps measured longer than it did whole, and the track after
	 *         each split moved along by up to a few mm (2 cm past an Algarve import's
	 *         zippers), one round's distances not the next's. On an arc the road's middle
	 *         is (its half widths the same along it), the pieces' steps now add up to the
	 *         whole's exactly.
	 */
	public static double stepLength(Point3D[] p, int o)
	{
		double sx = (p[o + TRACK_START_LEFT].x + p[o + TRACK_START_RIGHT].x) / 2;
		double sy = (p[o + TRACK_START_LEFT].y + p[o + TRACK_START_RIGHT].y) / 2;
		double ex = (p[o + TRACK_END_LEFT].x + p[o + TRACK_END_RIGHT].x) / 2;
		double ey = (p[o + TRACK_END_LEFT].y + p[o + TRACK_END_RIGHT].y) / 2;
		double chord = Math.hypot(ex - sx, ey - sy);
		// the turn: between the lines across at the step's two ends
		double ax = p[o + TRACK_START_LEFT].x - p[o + TRACK_START_RIGHT].x, ay = p[o + TRACK_START_LEFT].y - p[o + TRACK_START_RIGHT].y;
		double bx = p[o + TRACK_END_LEFT].x - p[o + TRACK_END_RIGHT].x, by = p[o + TRACK_END_LEFT].y - p[o + TRACK_END_RIGHT].y;
		double half = Math.abs(Math.atan2(ax * by - ay * bx, ax * bx + ay * by)) / 2;
		return half > 1e-9 && half < Math.PI / 2 ? chord * half / Math.sin(half) : chord;
	}

	public static double trackSpline(double p0, double p1, double t0, double t1, double t)
	{
	    double t2, t3;
	    double h0, h1, h2, h3;

	    t2 = t * t;
	    t3 = t * t2;
	    h1 = 3 * t2 - 2 * t3;
	    h0 = 1 - h1;
	    h2 = t3 - 2 * t2 + t;
	    h3 = t3 - t2;

	    return h0 * p0 + h1 * p1 + h2 * t0 + h3 * t1;
	}

	public Rectangle2D.Double getBounds()
	{
		return boundingRectangle;
	}

	protected void setBounds()
	{
		if (points == null || points.length == 0)
			return;

		double minX = Double.MAX_VALUE;
		double maxX = -Double.MAX_VALUE;
		double minY = Double.MAX_VALUE;
		double maxY = -Double.MAX_VALUE;

		for (int i = 0; i < points.length; i++)
		{
			if (minX > points[i].x)
				minX = points[i].x;
			if (maxX < points[i].x)
				maxX = points[i].x;
			if (minY > points[i].y)
				minY = points[i].y;
			if (maxY < points[i].y)
				maxY = points[i].y;
		}

		boundingRectangle.setRect(minX, minY, maxX - minX, maxY - minY);
		selectionRectangle.setRect(boundingRectangle);
	}

	/**
	 * Sets selectionRectangle to the extent of all the points, barriers included.
	 */
	protected void setSelectionBounds()
	{
		if (points == null || points.length == 0)
			return;

		double minX = Double.MAX_VALUE;
		double maxX = -Double.MAX_VALUE;
		double minY = Double.MAX_VALUE;
		double maxY = -Double.MAX_VALUE;

		for (int i = 0; i < points.length; i++)
		{
			minX = Math.min(minX, points[i].x);
			maxX = Math.max(maxX, points[i].x);
			minY = Math.min(minY, points[i].y);
			maxY = Math.max(maxY, points[i].y);
		}

		// include the game's bounds, which follow the curves between steps
		selectionRectangle.setRect(minX, minY, maxX - minX, maxY - minY);
		selectionRectangle.add(boundingRectangle);
	}

	public void calcShape(TrackContext trackContext) throws Exception
	{
		System.out.println("Segment.calcShape : Start ...");
	}

	public void draw(Graphics g, AffineTransform affineTransform)
	{
		draw(g, affineTransform, false);
	}

	/**
	 * Draws the segment, or with roadOnly only its road (and its arrow), not its
	 * borders, sides and barriers.
	 */
	public void draw(Graphics g, AffineTransform affineTransform, boolean roadOnly)
	{
		draw(g, affineTransform, roadOnly ? DRAW_ROAD : DRAW_ALL);
	}

	/**
	 * Draws those parts of the segment (DRAW_ROAD, DRAW_CURBS, DRAW_SIDES and
	 * DRAW_BARRIERS together), and its arrow.
	 */
	public void draw(Graphics g, AffineTransform affineTransform, int parts)
	{
		if (points == null || points.length < 4)
			return;
		affineTransform.transform(points, 0, trPoints, 0, points.length);

		Rectangle clipBound = g.getClipBounds();
		int minX, maxX, minY, maxY;

		for (int i = 0; i < points.length; i += 4)
		{
			if (!drawsQuad(i, parts))
				continue;
			// clip calcul
			minX = Integer.MAX_VALUE;
			maxX = Integer.MIN_VALUE;
			minY = Integer.MAX_VALUE;
			maxY = Integer.MIN_VALUE;

			for (int j = 0; j < 4; j++)
			{
				if (minX > trPoints[i + j].x)
					minX = (int) (trPoints[i + j].x);

				if (maxX < trPoints[i + j].x)
					maxX = (int) (trPoints[i + j].x);

				if (minY > trPoints[i + j].y)
					minY = (int) (trPoints[i + j].y);

				if (maxY < trPoints[i + j].y)
					maxY = (int) (trPoints[i + j].y);
			}

			if (clipBound.intersects(minX, minY, maxX - minX, maxY - minY))
			{
				for (int j = 0; j < 4; j++)
				{
					xToDraw[j] = (int) (trPoints[i + j].x);
					yToDraw[j] = (int) (trPoints[i + j].y);
				}
				g.drawPolygon(xToDraw, yToDraw, 4);
			}
		}
		// CSR, experimental: the borders' strips
		if ((parts & DRAW_CURBS) != 0)
			drawBorderStrips(g);
	}

	/**
	 * CSR, experimental: each border's strips (BorderStrip) as the segment's shape was
	 * last worked out, left then right, and its widths at the segment's start and end;
	 * null where neither side has any
	 */
	private java.util.List<BorderStrip>[]	borderStrips;
	private double[]						borderStripWidths;

	/** Keeps the borders' strips (GameSides.State.borderStrips), for drawing them */
	@SuppressWarnings("unchecked")
	protected void setBorderStrips(GameSides.State left, GameSides.State right)
	{
		if (!left.hasBorderStrips() && !right.hasBorderStrips())
		{
			borderStrips = null;
			return;
		}
		borderStrips = new java.util.List[] { left.borderStrips, right.borderStrips };
		borderStripWidths = new double[] { left.borderStartWidth, left.borderEndWidth, right.borderStartWidth, right.borderEndWidth };
	}

	/**
	 * Draws the borders' strips (CSR, experimental): each step's slice of its border
	 * quad, across from where the strip starts to where it ends at the step's ends:
	 * each outlined in the segment's lines, a fence a line where it stands (a fenced
	 * wall's on its top, at its front, center or back)
	 */
	private void drawBorderStrips(Graphics g)
	{
		if (borderStrips == null || nbSteps <= 0 || points.length % nbSteps != 0)
			return;
		int stride = points.length / nbSteps;
		Rectangle clipBound = g.getClipBounds();
		for (int hand = 0; hand < 2; hand++)
		{
			java.util.List<BorderStrip> strips = borderStrips[hand];
			if (strips.isEmpty())
				continue;
			double bs = borderStripWidths[hand * 2], be = borderStripWidths[hand * 2 + 1];
			// the border quad's corners: inner (the road's edge) and outer, at the step's start and end
			int innerStart = hand == 0 ? LEFT_BORDER_START_RIGHT : RIGHT_BORDER_START_LEFT;
			int innerEnd = hand == 0 ? LEFT_BORDER_END_RIGHT : RIGHT_BORDER_END_LEFT;
			int outerStart = hand == 0 ? LEFT_BORDER_START_LEFT : RIGHT_BORDER_START_RIGHT;
			int outerEnd = hand == 0 ? LEFT_BORDER_END_LEFT : RIGHT_BORDER_END_RIGHT;
			for (int k = 0; k < nbSteps; k++)
			{
				int o = k * stride;
				double t0 = k / (double) nbSteps, t1 = (k + 1) / (double) nbSteps;
				double b0 = bs + (be - bs) * t0, b1 = bs + (be - bs) * t1;
				double[][] a0 = BorderStrip.across(strips, t0, b0), a1 = BorderStrip.across(strips, t1, b1);
				Point2D.Double is = trPoints[o + innerStart], ie = trPoints[o + innerEnd], os = trPoints[o + outerStart], oe = trPoints[o + outerEnd];
				for (int q = 0; q < strips.size(); q++)
				{
					BorderStrip strip = strips.get(q);
					double i0 = fraction(a0[q][0], b0), i1 = fraction(a1[q][0], b1), u0 = fraction(a0[q][1], b0), u1 = fraction(a1[q][1], b1);
					if (strip.hasFence())
					{
						// the fence, a line where it stands at the step's ends
						double f = strip.fenceAcross(), f0 = i0 + (u0 - i0) * f, f1 = i1 + (u1 - i1) * f;
						g.drawLine((int) (is.x + (os.x - is.x) * f0), (int) (is.y + (os.y - is.y) * f0), (int) (ie.x + (oe.x - ie.x) * f1),
							(int) (ie.y + (oe.y - ie.y) * f1));
					}
					if (strip.isFence() || i0 >= u0 && i1 >= u1)
						continue;
					xToDraw[0] = (int) (is.x + (os.x - is.x) * u0);
					yToDraw[0] = (int) (is.y + (os.y - is.y) * u0);
					xToDraw[1] = (int) (is.x + (os.x - is.x) * i0);
					yToDraw[1] = (int) (is.y + (os.y - is.y) * i0);
					xToDraw[2] = (int) (ie.x + (oe.x - ie.x) * i1);
					yToDraw[2] = (int) (ie.y + (oe.y - ie.y) * i1);
					xToDraw[3] = (int) (ie.x + (oe.x - ie.x) * u1);
					yToDraw[3] = (int) (ie.y + (oe.y - ie.y) * u1);
					int minX = Math.min(Math.min(xToDraw[0], xToDraw[1]), Math.min(xToDraw[2], xToDraw[3]));
					int maxX = Math.max(Math.max(xToDraw[0], xToDraw[1]), Math.max(xToDraw[2], xToDraw[3]));
					int minY = Math.min(Math.min(yToDraw[0], yToDraw[1]), Math.min(yToDraw[2], yToDraw[3]));
					int maxY = Math.max(Math.max(yToDraw[0], yToDraw[1]), Math.max(yToDraw[2], yToDraw[3]));
					if (clipBound != null && !clipBound.intersects(minX, minY, maxX - minX + 1, maxY - minY + 1))
						continue;
					g.drawPolygon(xToDraw, yToDraw, 4);
				}
			}
		}
	}

	/** @return how far across the border a point in from its inner edge is, 0 to 1 */
	private static double fraction(double curb, double border)
	{
		return border > 0 ? Math.max(0, Math.min(1, curb / border)) : 0;
	}

	/**
	 * @return the line across the track where the side starts or ends, carried on
	 *         out: { x, y } of the side's inner corner there (the border's outer
	 *         edge), { dx, dy } the way out, a unit vector, and how far from the inner
	 *         corner the side's outer corner is now; null when the segment has no
	 *         shape yet
	 */
	public double[] sideLine(boolean right, boolean atStart)
	{
		return stepLine(right, atStart ? 0 : nbSteps);
	}

	/**
	 * @return as sideLine, the line across the track where step k starts (k ==
	 *         nbSteps: where the last one ends)
	 */
	public double[] stepLine(boolean right, int k)
	{
		if (points == null || nbSteps <= 0 || points.length % nbSteps != 0 || k < 0 || k > nbSteps)
			return null;
		int stride = points.length / nbSteps;
		boolean atStart = k < nbSteps;
		int o = Math.min(k, nbSteps - 1) * stride;
		Point3D inner = points[o + (right ? (atStart ? RIGHT_SIDE_START_LEFT : RIGHT_SIDE_END_LEFT) : (atStart ? LEFT_SIDE_START_RIGHT : LEFT_SIDE_END_RIGHT))];
		Point3D from = points[o + (right ? (atStart ? TRACK_START_LEFT : TRACK_END_LEFT) : (atStart ? TRACK_START_RIGHT : TRACK_END_RIGHT))];
		Point3D to = points[o + (right ? (atStart ? TRACK_START_RIGHT : TRACK_END_RIGHT) : (atStart ? TRACK_START_LEFT : TRACK_END_LEFT))];
		Point3D outer = points[o + (right ? (atStart ? RIGHT_SIDE_START_RIGHT : RIGHT_SIDE_END_RIGHT) : (atStart ? LEFT_SIDE_START_LEFT : LEFT_SIDE_END_LEFT))];
		double dx = to.x - from.x, dy = to.y - from.y, lg = Math.hypot(dx, dy);
		if (lg < 1e-9)
			return null;
		dx /= lg;
		dy /= lg;
		return new double[] { inner.x, inner.y, dx, dy, Math.hypot(outer.x - inner.x, outer.y - inner.y) };
	}

	/**
	 * @return which of the segment's sides the place is on, its border, side or
	 *         barrier: "Left" or "Right" (as the segment dialog's tabs are named),
	 *         or null when it's on neither (the road)
	 */
	public String sideAt(Point2D.Double place)
	{
		if (points == null || nbSteps <= 0 || points.length % nbSteps != 0)
			return null;
		int stride = points.length / nbSteps;
		if (stride < RIGHT_BARRIER_START_LEFT + 1)
			return null;
		for (int step = 0; step < nbSteps; step++)
			for (int quad = LEFT_BORDER_START_LEFT; quad <= RIGHT_BARRIER_START_RIGHT; quad += 4)
			{
				int first = step * stride + quad;
				java.awt.geom.Path2D.Double q = new java.awt.geom.Path2D.Double();
				q.moveTo(points[first].x, points[first].y);
				for (int j = 1; j < 4; j++)
					q.lineTo(points[first + j].x, points[first + j].y);
				q.closePath();
				if (q.contains(place))
					return quad < RIGHT_BORDER_START_RIGHT ? "Left" : "Right";
			}
		return null;
	}

	/**
	 * Fills the segment's road, borders (kerbs), sides and barriers, each step's,
	 * in the color set on g
	 */
	public void fill(Graphics g, AffineTransform affineTransform)
	{
		fill(g, affineTransform, DRAW_ALL);
	}

	/** Fills those parts of the segment (as draw), each step's, in the color set on g */
	public void fill(Graphics g, AffineTransform affineTransform, int parts)
	{
		java.util.List<Integer> quads = new java.util.ArrayList<Integer>();
		for (int q : new int[] { TRACK_START_LEFT, LEFT_BORDER_START_LEFT, RIGHT_BORDER_START_RIGHT, LEFT_SIDE_START_LEFT,
			RIGHT_SIDE_START_RIGHT, LEFT_BARRIER_START_LEFT, RIGHT_BARRIER_START_RIGHT })
			if ((partOf(q) & parts) != 0)
				quads.add(q);
		int[] chosen = new int[quads.size()];
		for (int i = 0; i < chosen.length; i++)
			chosen[i] = quads.get(i);
		fillQuads(g, affineTransform, chosen);
	}

	/**
	 * CSR, experimental: the outlines of a side's strips (SideStrip), each step's
	 * piece of each strip, where SideStrip.slices puts it out from the side's inner
	 * edge where the step starts and ends (the side's own surface is the rest). Its
	 * points must be worked out.
	 *
	 * @return one path per strip, in the side's order; empty when it has none
	 */
	public java.util.List<java.awt.geom.Path2D.Double> stripOutlines(boolean right)
	{
		java.util.List<SideStrip> strips = (right ? getRight() : getLeft()).getStrips();
		java.util.List<java.awt.geom.Path2D.Double> outlines = new java.util.ArrayList<java.awt.geom.Path2D.Double>();
		if (strips.isEmpty() || points == null || nbSteps <= 0 || points.length % nbSteps != 0)
			return outlines;
		for (int k = 0; k < strips.size(); k++)
			outlines.add(new java.awt.geom.Path2D.Double());
		int stride = points.length / nbSteps;
		// the side's corners: its inner edge (the border's outer edge) and outer edge, at the step's start and end
		int outerStart = right ? RIGHT_SIDE_START_RIGHT : LEFT_SIDE_START_LEFT, outerEnd = right ? RIGHT_SIDE_END_RIGHT : LEFT_SIDE_END_LEFT;
		int innerStart = right ? RIGHT_SIDE_START_LEFT : LEFT_SIDE_START_RIGHT, innerEnd = right ? RIGHT_SIDE_END_LEFT : LEFT_SIDE_END_RIGHT;
		for (int step = 0; step < nbSteps; step++)
		{
			int base = step * stride;
			if (base + Math.max(outerStart, Math.max(outerEnd, Math.max(innerStart, innerEnd))) >= points.length)
				break;
			double t0 = (double) step / nbSteps, t1 = (double) (step + 1) / nbSteps;
			Point3D i0 = points[base + innerStart], o0 = points[base + outerStart], i1 = points[base + innerEnd], o1 = points[base + outerEnd];
			double w0 = Math.hypot(o0.x - i0.x, o0.y - i0.y), w1 = Math.hypot(o1.x - i1.x, o1.y - i1.y);
			double[][] at0 = SideStrip.slices(strips, t0, w0), at1 = SideStrip.slices(strips, t1, w1);
			for (int k = 0; k < strips.size(); k++)
			{
				double a0 = at0[2 * k + 1][0], b0 = at0[2 * k + 1][1], a1 = at1[2 * k + 1][0], b1 = at1[2 * k + 1][1];
				if (b0 > a0 || b1 > a1)
				{
					java.awt.geom.Path2D.Double path = outlines.get(k);
					path.moveTo(along(i0, o0, w0, a0)[0], along(i0, o0, w0, a0)[1]);
					path.lineTo(along(i1, o1, w1, a1)[0], along(i1, o1, w1, a1)[1]);
					path.lineTo(along(i1, o1, w1, b1)[0], along(i1, o1, w1, b1)[1]);
					path.lineTo(along(i0, o0, w0, b0)[0], along(i0, o0, w0, b0)[1]);
					path.closePath();
				}
			}
		}
		return outlines;
	}

	/**
	 * @return how wide a side is at the segment's start and end, from its points
	 *         (which must be worked out), or null when they aren't
	 */
	public double[] sideWidthsAtEnds(boolean right)
	{
		if (points == null || nbSteps <= 0 || points.length % nbSteps != 0)
			return null;
		int stride = points.length / nbSteps, last = (nbSteps - 1) * stride;
		int outerStart = right ? RIGHT_SIDE_START_RIGHT : LEFT_SIDE_START_LEFT, outerEnd = right ? RIGHT_SIDE_END_RIGHT : LEFT_SIDE_END_LEFT;
		int innerStart = right ? RIGHT_SIDE_START_LEFT : LEFT_SIDE_START_RIGHT, innerEnd = right ? RIGHT_SIDE_END_LEFT : LEFT_SIDE_END_RIGHT;
		if (last + Math.max(Math.max(outerStart, outerEnd), Math.max(innerStart, innerEnd)) >= points.length)
			return null;
		Point3D i0 = points[innerStart], o0 = points[outerStart], i1 = points[last + innerEnd], o1 = points[last + outerEnd];
		if (i0 == null || o0 == null || i1 == null || o1 == null)
			return null;
		return new double[] { Math.hypot(o0.x - i0.x, o0.y - i0.y), Math.hypot(o1.x - i1.x, o1.y - i1.y) };
	}

	/** @return the point d out from inner towards outer, w apart */
	private static double[] along(Point3D inner, Point3D outer, double w, double d)
	{
		if (w <= 0)
			return new double[] { inner.x, inner.y };
		return new double[] { inner.x + (outer.x - inner.x) * d / w, inner.y + (outer.y - inner.y) * d / w };
	}

	/**
	 * Adds those parts' quads (DRAW_CURBS and DRAW_SIDES, say), each step's, to
	 * path as closed polygons all wound the same way, so that with the non-zero
	 * rule the path is all of them together. Its points must be worked out.
	 */
	public void addQuads(java.awt.geom.Path2D path, int parts)
	{
		if (points == null || nbSteps <= 0 || points.length % nbSteps != 0)
			return;
		int stride = points.length / nbSteps;
		for (int i = 0; i + 3 < points.length; i += 4)
		{
			int part = partOf(i % stride);
			if (part == 0 || (part & parts) == 0 || pitBuildingBarrier(i / stride, i % stride))
				continue;
			double area = 0;
			for (int j = 0; j < 4; j++)
			{
				Point3D p = points[i + j], q = points[i + (j + 1) % 4];
				area += p.x * q.y - q.x * p.y;
			}
			if (Math.abs(area) < 1e-9)
				continue;
			for (int j = 0; j < 4; j++)
			{
				Point3D p = points[i + (area > 0 ? j : 3 - j)];
				if (j == 0)
					path.moveTo(p.x, p.y);
				else
					path.lineTo(p.x, p.y);
			}
			path.closePath();
		}
	}

	/** @return which part a step's quad is (its first point's place in the step): DRAW_ROAD and the rest, 0 for the arrow */
	private static int partOf(int quad)
	{
		switch (quad)
		{
			case TRACK_START_LEFT:
				return DRAW_ROAD;
			case LEFT_BORDER_START_LEFT:
			case RIGHT_BORDER_START_RIGHT:
				return DRAW_CURBS;
			case LEFT_SIDE_START_LEFT:
			case RIGHT_SIDE_START_RIGHT:
				return DRAW_SIDES;
			case LEFT_BARRIER_START_LEFT:
			case RIGHT_BARRIER_START_RIGHT:
				return DRAW_BARRIERS;
			default:
				return 0;
		}
	}

	/** Fills those quads of each step (their first points' places in a step's points) */
	private void fillQuads(Graphics g, AffineTransform affineTransform, int... quads)
	{
		if (points == null || points.length < 4 || nbSteps <= 0 || points.length % nbSteps != 0)
			return;
		affineTransform.transform(points, 0, trPoints, 0, points.length);
		Rectangle clipBound = g.getClipBounds();
		int stride = points.length / nbSteps;
		for (int step = 0; step < points.length; step += stride)
			for (int q : quads)
		{
			int first = step + q;
			if (q + 4 > stride || pitBuildingBarrier(step / stride, q))
				continue;
			for (int j = 0; j < 4; j++)
			{
				xToDraw[j] = (int) Math.round(trPoints[first + j].x);
				yToDraw[j] = (int) Math.round(trPoints[first + j].y);
			}
			java.awt.Polygon quad = new java.awt.Polygon(xToDraw, yToDraw, 4);
			if (clipBound == null || quad.intersects(clipBound))
				g.fillPolygon(quad);
		}
	}

	/**
	 * @return whether the quad of points from first is drawn: with roadOnly only
	 *         a step's road and its arrow are
	 */
	protected boolean drawsQuad(int first, boolean roadOnly)
	{
		return drawsQuad(first, roadOnly ? DRAW_ROAD : DRAW_ALL);
	}

	/** @return whether the quad of points from first is drawn with those parts: the arrow always is */
	protected boolean drawsQuad(int first, int parts)
	{
		if (nbSteps <= 0 || points.length % nbSteps != 0)
			return true;
		int stride = points.length / nbSteps;
		if (pitBuildingBarrier(first / stride, first % stride))
			return false;
		if (parts == DRAW_ALL)
			return true;
		int part = partOf(first % stride);
		return part == 0 || (part & parts) != 0;
	}

	/**
	 * the steps whose barrier is the pit buildings, as the game has it (GameTrack's
	 * TR_PITBUILDING), which trackgen doesn't build: bit step * 2 for the left, + 1
	 * for the right; null for none
	 */
	private java.util.BitSet	pitBuildingBarriers;

	/** Keeps which steps' barriers are the pit buildings (see pitBuildingBarriers), for drawing them as the game builds them: not at all */
	public void setPitBuildingBarriers(java.util.BitSet steps)
	{
		pitBuildingBarriers = steps == null || steps.isEmpty() ? null : steps;
	}

	/** @return whether a step's quad (its first point's place in the step) is a barrier that's the pit buildings */
	private boolean pitBuildingBarrier(int step, int quad)
	{
		if (pitBuildingBarriers == null)
			return false;
		if (quad == LEFT_BARRIER_START_LEFT)
			return pitBuildingBarriers.get(step * 2);
		if (quad == RIGHT_BARRIER_START_RIGHT)
			return pitBuildingBarriers.get(step * 2 + 1);
		return false;
	}

	public void drag(Point2D.Double dragDelta)
	{
	}

	public double getHeightStart()
	{
		return heightStart;
	}
	public void setHeightStart(double heightStart)
	{
		this.heightStart = heightStart;
	}
	public boolean hasHeightStart()
	{
		return !Double.isNaN(heightStart);
	}

	/**
	 * @return Returns the heightStartLeft.
	 */
	public double getHeightStartLeft()
	{
		return heightStartLeft;
	}
	/**
	 * @param heightStartLeft
	 *            The heightStartLeft to set.
	 */
	public void setHeightStartLeft(double heightStartLeft)
	{
		this.heightStartLeft = heightStartLeft;
	}
	public boolean hasHeightStartLeft()
	{
		return !Double.isNaN(heightStartLeft);
	}
	
	/**
	 * @return Returns the heightStartRight.
	 */
	public double getHeightStartRight()
	{
		return heightStartRight;
	}
	/**
	 * @param heightStart
	 *            The heightStartRight to set.
	 */
	public void setHeightStartRight(double heightStartRight)
	{
		this.heightStartRight = heightStartRight;
	}
	public boolean hasHeightStartRight()
	{
		return !Double.isNaN(heightStartRight);
	}

	public double getHeightEnd()
	{
		return heightEnd;
	}
	public void setHeightEnd(double heightEnd)
	{
		this.heightEnd = heightEnd;
	}
	public boolean hasHeightEnd()
	{
		return !Double.isNaN(heightEnd);
	}

	/**
	 * @return Returns the heightEndLeft.
	 */
	public double getHeightEndLeft()
	{
		return heightEndLeft;
	}
	/**
	 * @param heightEndLeft
	 *            The heightEndLeft to set.
	 */
	public void setHeightEndLeft(double heightEndLeft)
	{
		this.heightEndLeft = heightEndLeft;
	}
	public boolean hasHeightEndLeft()
	{
		return !Double.isNaN(heightEndLeft);
	}
	
	/**
	 * @return Returns the heightEndRight.
	 */
	public double getHeightEndRight()
	{
		return heightEndRight;
	}
	/**
	 * @param heightEndRight
	 *            The heightEndRight to set.
	 */
	public void setHeightEndRight(double heightEndRight)
	{
		this.heightEndRight = heightEndRight;
	}
	public boolean hasHeightEndRight()
	{
		return !Double.isNaN(heightEndRight);
	}

	/**
	 * @return Returns the grade.
	 */
	public double getGrade()
	{
		return grade;
	}
	/**
	 * @param grade
	 *            The grade to set.
	 */
	public void setGrade(double grade)
	{
		this.grade = grade;
	}
	public boolean hasGrade()
	{
		return !Double.isNaN(grade);
	}

	/**
	 * @return Returns the bankingStart.
	 */
	public double getBankingStart()
	{
		return bankingStart;
	}
	/**
	 * @param bankingStart
	 *            The bankingStart to set.
	 */
	public void setBankingStart(double bankingStart)
	{
		this.bankingStart = bankingStart;
	}
	public boolean hasBankingStart()
	{
		return !Double.isNaN(bankingStart);
	}
	
	/**
	 * @return Returns the bankingEnd.
	 */
	public double getBankingEnd()
	{
		return bankingEnd;
	}
	/**
	 * @param bankingEnd
	 *            The bankingEnd to set.
	 */
	public void setBankingEnd(double bankingEnd)
	{
		this.bankingEnd = bankingEnd;
	}
	public boolean hasBankingEnd()
	{
		return !Double.isNaN(bankingEnd);
	}
	
	/**
	 * @return Returns the profil.
	 */
	public String getProfil()
	{
		return profil;
	}
	/**
	 * @param profil
	 *            The profil to set.
	 */
	public void setProfil(String profil)
	{
		this.profil = profil;
	}
	public boolean hasProfil()
	{
		return profil != null;
	}

	/**
	 * @return Returns the profilSteps.
	 */
	public int getProfilSteps()
	{
		return profilSteps;
	}
	/**
	 * @param profilSteps
	 *            The profilSteps to set.
	 */
	public void setProfilSteps(int profilSteps)
	{
		this.profilSteps = profilSteps;
	}
	public boolean hasProfilSteps()
	{
		return profilSteps != Integer.MAX_VALUE;
	}
	
	/**
	 * @return Returns the profilStepsLength.
	 */
	public double getProfilStepsLength()
	{
		return profilStepsLength;
	}
	/**
	 * @param profilStepsLength
	 *            The profilStepsLength to set.
	 */
	public void setProfilStepsLength(double profilStepsLength)
	{
		this.profilStepsLength = profilStepsLength;
	}
	public boolean hasProfilStepsLength()
	{
		return !Double.isNaN(profilStepsLength);
	}
	
	/**
	 * @return Returns the profilStartTangent.
	 */
	public double getProfilStartTangent()
	{
		return profilStartTangent;
	}
	/**
	 * @param profilStartTangent
	 *            The profilStartTangent to set.
	 */
	public void setProfilStartTangent(double profilStartTangent)
	{
		this.profilStartTangent = profilStartTangent;
	}
	public boolean hasProfilStartTangent()
	{
		return !Double.isNaN(profilStartTangent);
	}
	
	/**
	 * @return Returns the profilEndTangent.
	 */
	public double getProfilEndTangent()
	{
		return profilEndTangent;
	}
	/**
	 * @param profilEndTangent
	 *            The profilEndTangent to set.
	 */
	public void setProfilEndTangent(double profilEndTangent)
	{
		this.profilEndTangent = profilEndTangent;
	}
	public boolean hasProfilEndTangent()
	{
		return !Double.isNaN(profilEndTangent);
	}

	/**
	 * @return Returns the profilStartTangentLeft.
	 */
	public double getProfilStartTangentLeft()
	{
		return profilStartTangentLeft;
	}
	/**
	 * @param profilStartTangentLeft
	 *            The profilStartTangentLeft to set.
	 */
	public void setProfilStartTangentLeft(double profilStartTangentLeft)
	{
		this.profilStartTangentLeft = profilStartTangentLeft;
	}
	public boolean hasProfilStartTangentLeft()
	{
		return !Double.isNaN(profilStartTangentLeft);
	}

	/**
	 * @return Returns the profilEndTangentLeft.
	 */
	public double getProfilEndTangentLeft()
	{
		return profilEndTangentLeft;
	}
	/**
	 * @param profilEndTangentLeft
	 *            The profilEndTangentLeft to set.
	 */
	public void setProfilEndTangentLeft(double profilEndTangentLeft)
	{
		this.profilEndTangentLeft = profilEndTangentLeft;
	}
	public boolean hasProfilEndTangentLeft()
	{
		return !Double.isNaN(profilEndTangentLeft);
	}

	/**
	 * @return Returns the profilStartTangentRight.
	 */
	public double getProfilStartTangentRight()
	{
		return profilStartTangentRight;
	}
	/**
	 * @param profilStartTangentRight
	 *            The profilStartTangentRight to set.
	 */
	public void setProfilStartTangentRight(double profilStartTangentRight)
	{
		this.profilStartTangentRight = profilStartTangentRight;
	}
	public boolean hasProfilStartTangentRight()
	{
		return !Double.isNaN(profilStartTangentRight);
	}

	/**
	 * @return Returns the profilEndTangentRight.
	 */
	public double getProfilEndTangentRight()
	{
		return profilEndTangentRight;
	}
	/**
	 * @param profilEndTangentRight
	 *            The profilEndTangentRight to set.
	 */
	public void setProfilEndTangentRight(double profilEndTangentRight)
	{
		this.profilEndTangentRight = profilEndTangentRight;
	}
	public boolean hasProfilEndTangentRight()
	{
		return !Double.isNaN(profilEndTangentRight);
	}

	public int getPenalty()
	{
		return penalty;
	}
	public void setPenalty(int penalty)
	{
		this.penalty = penalty;
	}

	public int getEnvMapIndex()
	{
		return envMapIndex;
	}
	public void setEnvMapIndex(int envMapIndex)
	{
		this.envMapIndex = envMapIndex;
	}

	public double getWidthStartLeft()
	{
		return widthStartLeft;
	}

	public void setWidthStartLeft(double widthStartLeft)
	{
		this.widthStartLeft = widthStartLeft;
	}

	public double getWidthStartRight()
	{
		return widthStartRight;
	}

	public void setWidthStartRight(double widthStartRight)
	{
		this.widthStartRight = widthStartRight;
	}

	public double getWidthEndLeft()
	{
		return widthEndLeft;
	}

	public void setWidthEndLeft(double widthEndLeft)
	{
		this.widthEndLeft = widthEndLeft;
	}

	public double getWidthEndRight()
	{
		return widthEndRight;
	}

	public void setWidthEndRight(double widthEndRight)
	{
		this.widthEndRight = widthEndRight;
	}

	/** @return whether the segment sets any of the main track's half widths */
	public boolean hasMainWidths()
	{
		return !Double.isNaN(widthStartLeft) || !Double.isNaN(widthStartRight)
			|| !Double.isNaN(widthEndLeft) || !Double.isNaN(widthEndRight);
	}

	/**
	 * @return the main track's half widths, from the center line to the left and
	 *         right edges, that this segment is built with: start left, start
	 *         right, end left, end right. A start that isn't set is the previous
	 *         segment's end, an end that isn't set is the start, and before the
	 *         first value set they are half the Main Track width. Without variable
	 *         track width (TrackContext.getVariableTrackWidth: CSR, experimental)
	 *         they are all half the Main Track width.
	 */
	public double[] getValidMainWidths(TrackContext trackContext)
	{
		if (!trackContext.getVariableTrackWidth())
		{
			double half = trackContext.getTrackData().getMainTrack().getValidWidth() / 2;
			return new double[] { half, half, half, half };
		}
		return getValidMainWidths(trackContext.getTrackData());
	}

	/**
	 * @return the half widths the segment's values give, as getValidMainWidths(TrackContext)
	 *         with variable track width on: for keeping the values (splitting a
	 *         segment), whether or not the track is built with them
	 */
	public double[] getValidMainWidths(utils.TrackData trackData)
	{
		double half = trackData.getMainTrack().getValidWidth() / 2;
		int limit = trackData.getSegments() == null ? 0 : trackData.getSegments().size();
		double startLeft = startHalfWidth(true, half, limit);
		double startRight = startHalfWidth(false, half, limit);
		double endLeft = Double.isNaN(widthEndLeft) ? startLeft : widthEndLeft;
		double endRight = Double.isNaN(widthEndRight) ? startRight : widthEndRight;
		return new double[] { startLeft, startRight, endLeft, endRight };
	}

	/** @return the half width at the segment's start: its own, else the nearest earlier one set */
	private double startHalfWidth(boolean left, double half, int limit)
	{
		double own = left ? widthStartLeft : widthStartRight;
		if (!Double.isNaN(own))
			return own;
		int guard = 0;
		for (Segment p = previousShape; p != null && p != this && guard <= limit; p = p.previousShape, guard++)
		{
			double end = left ? p.widthEndLeft : p.widthEndRight;
			if (!Double.isNaN(end))
				return end;
			double start = left ? p.widthStartLeft : p.widthStartRight;
			if (!Double.isNaN(start))
				return start;
		}
		return half;
	}

	public double getDovFactor()
	{
		return dovFactor;
	}
	public void setDovFactor(double dovFactor)
	{
		this.dovFactor = dovFactor;
	}

	/**
	 * @return Returns the length.
	 */
	public double getLength()
	{
		return length;
	}
	/**
	 * @param length
	 *            The length to set.
	 */
	public void setLength(double length)
	{
		this.length = length;
	}

	/**
	 * @return Returns the type.
	 */
	public String getType()
	{
		return type;
	}
	/**
	 * @param type
	 *            The type to set.
	 */
	public void setType(String type)
	{
		this.type = type;
	}
	/**
	 * @return Returns the count.
	 */
	public int getCount()
	{
		return count;
	}
	/**
	 * @param count
	 *            The count to set.
	 */
	public void setCount(int count)
	{
		this.count = count;
	}
	/**
	 * @return Returns the previousShape.
	 */
	public Segment getPreviousShape()
	{
		return previousShape;
	}
	/**
	 * @param previousShape
	 *            The previousShape to set.
	 */
	public void setPreviousShape(Segment prev)
	{
		this.previousShape = prev;
	}
	/**
	 * @return Returns the nextShape.
	 */
	public Segment getNextShape()
	{
		return nextShape;
	}
	/**
	 * @param previousShape
	 *            The nextShape to set.
	 */
	public void setNextShape(Segment next)
	{
		this.nextShape = next;
	}

	/**
	 *
	 */
	private void setProperties()
	{

	}

	public synchronized void removeSideListener(ActionListener l)
	{

	}

	public synchronized void addSideListener(SegmentSideListener l)
	{
		Vector<SegmentSideListener> v = segmentListeners == null ? new Vector<SegmentSideListener>(2) : (Vector<SegmentSideListener>) segmentListeners.clone();
		if (!v.contains(l))
		{
			v.addElement(l);
			segmentListeners = v;
		}
	}

	private static Point3D[] copyPoints(Point3D[] points)
	{
		if (points == null)
			return null;
		Point3D[] copy = new Point3D[points.length];
		for (int i = 0; i < points.length; i++)
			copy[i] = points[i] == null ? null : new Point3D(points[i].x, points[i].y, points[i].z);
		return copy;
	}

	private static Point2D.Double[] copyPoints(Point2D.Double[] points)
	{
		if (points == null)
			return null;
		Point2D.Double[] copy = new Point2D.Double[points.length];
		for (int i = 0; i < points.length; i++)
			copy[i] = points[i] == null ? null : new Point2D.Double(points[i].x, points[i].y);
		return copy;
	}

	public Object clone()
	{
		Segment s = null;
		try
		{
			s = (Segment) super.clone();
			// own copies, so recalculating one doesn't move the other
			s.boundingRectangle = (Rectangle2D.Double) this.boundingRectangle.clone();
			s.selectionRectangle = (Rectangle2D.Double) this.selectionRectangle.clone();
			s.left = (SegmentSide) this.left.clone();
			s.right = (SegmentSide) this.right.clone();
			s.name = this.name;
			s.type = this.type;
			s.comment = this.comment;
			s.length = this.length;
			s.nbSteps = this.nbSteps;
			s.stepLength = this.stepLength;
			s.surface = this.surface;
			s.heightStart = this.heightStart;
			s.heightStartLeft = this.heightStartLeft;
			s.heightStartRight = this.heightStartRight;
			s.heightEnd = this.heightEnd;
			s.heightEndLeft = this.heightEndLeft;
			s.heightEndRight = this.heightEndRight;
			s.grade = this.grade;
			s.bankingStart = this.bankingStart;
			s.bankingEnd = this.bankingEnd;
			s.profil = this.profil;
			s.profilSteps = this.profilSteps;
			s.profilStepsLength = this.profilStepsLength;
			s.profilStartTangent = this.profilStartTangent;
			s.profilEndTangent = this.profilEndTangent;
			s.profilStartTangentLeft = this.profilStartTangentLeft;
			s.profilEndTangentLeft = this.profilEndTangentLeft;
			s.profilStartTangentRight = this.profilStartTangentRight;
			s.profilEndTangentRight = this.profilEndTangentRight;
			s.penalty = this.penalty;
			s.envMapIndex = this.envMapIndex;
			s.dovFactor = this.dovFactor;
			s.widthStartLeft = this.widthStartLeft;
			s.widthStartRight = this.widthStartRight;
			s.widthEndLeft = this.widthEndLeft;
			s.widthEndRight = this.widthEndRight;
			s.calculatedHeightStart = this.calculatedHeightStart;
			s.calculatedHeightStartLeft = this.calculatedHeightStartLeft;
			s.calculatedHeightStartRight = this.calculatedHeightStartRight;
			s.calculatedHeightEnd = this.calculatedHeightEnd;
			s.calculatedHeightEndLeft = this.calculatedHeightEndLeft;
			s.calculatedHeightEndRight = this.calculatedHeightEndRight;
			s.calculatedGrade = this.calculatedGrade;
			s.calculatedBankingStart = this.calculatedBankingStart;
			s.calculatedBankingEnd = this.calculatedBankingEnd;
			s.calculatedStartTangent = this.calculatedStartTangent;
			s.calculatedEndTangent = this.calculatedEndTangent;
			s.calculatedStartTangentLeft = this.calculatedStartTangentLeft;
			s.calculatedEndTangentLeft = this.calculatedEndTangentLeft;
			s.calculatedStartTangentRight = this.calculatedStartTangentRight;
			s.calculatedEndTangentRight = this.calculatedEndTangentRight;
			// own points, so recalculating one doesn't move the other's drawing
			s.points = copyPoints(points);
			s.trPoints = copyPoints(trPoints);
			s.xToDraw = xToDraw == null ? null : xToDraw.clone();
			s.yToDraw = yToDraw == null ? null : yToDraw.clone();
			s.startTrackCenter = (Point2D.Double) startTrackCenter.clone();
			s.endTrackCenter = (Point2D.Double) endTrackCenter.clone();
			s.dx = dx;
			s.dy = dy;
		} catch (CloneNotSupportedException e)
		{
			throw new AssertionError("Segment implements Cloneable", e);
		}
		return s;
	}
    /**
     * @return Returns the points.
     */
    public Point3D[] getPoints()
    {
        return points;
    }
    /**
     * @param points The points to set.
     */
    public void setPoints(Point3D[] points)
    {
        this.points = points;
    }
    /**
     * @return Returns the dx.
     */
    public double getDx()
    {
        return dx;
    }
    /**
     * @return Returns the dy.
     */
    public double getDy()
    {
        return dy;
    }

	public double getCalculatedHeightStart()
	{
		return calculatedHeightStart;
	}
	public void setCalculatedHeightStart(double calculatedHeightStart)
	{
		this.calculatedHeightStart = calculatedHeightStart;
	}

	public double getCalculatedHeightStartLeft()
	{
		return calculatedHeightStartLeft;
	}
	public void setCalculatedHeightStartLeft(double calculatedHeightStartLeft)
	{
		this.calculatedHeightStartLeft = calculatedHeightStartLeft;
	}

	public double getCalculatedHeightStartRight()
	{
		return calculatedHeightStartRight;
	}
	public void setCalculatedHeightStartRight(double calculatedHeightStartRight)
	{
		this.calculatedHeightStartRight = calculatedHeightStartRight;
	}

	public double getCalculatedHeightEnd()
	{
		return calculatedHeightEnd;
	}
	public void setCalculatedHeightEnd(double calculatedHeightEnd)
	{
		this.calculatedHeightEnd = calculatedHeightEnd;
	}

	public double getCalculatedHeightEndLeft()
	{
		return calculatedHeightEndLeft;
	}
	public void setCalculatedHeightEndLeft(double calculatedHeightEndLeft)
	{
		this.calculatedHeightEndLeft = calculatedHeightEndLeft;
	}

	public double getCalculatedHeightEndRight()
	{
		return calculatedHeightEndRight;
	}
	public void setCalculatedHeightEndRight(double calculatedHeightEndRight)
	{
		this.calculatedHeightEndRight = calculatedHeightEndRight;
	}

	public double getCalculatedGrade()
	{
		return calculatedGrade;
	}
	public void setCalculatedGrade(double calculatedGrade)
	{
		this.calculatedGrade = calculatedGrade;
	}

	public double getCalculatedBankingStart()
	{
		return calculatedBankingStart;
	}
	public void setCalculatedBankingStart(double calculatedBankingStart)
	{
		this.calculatedBankingStart = calculatedBankingStart;
	}

	public double getCalculatedBankingEnd()
	{
		return calculatedBankingEnd;
	}
	public void setCalculatedBankingEnd(double calculatedBankingEnd)
	{
		this.calculatedBankingEnd = calculatedBankingEnd;
	}

	public double getCalculatedStartTangent()
	{
		return calculatedStartTangent;
	}
	public void setCalculatedStartTangent(double calculatedStartTangent)
	{
		this.calculatedStartTangent = calculatedStartTangent;
	}

	public double getCalculatedEndTangent()
	{
		return calculatedEndTangent;
	}
	public void setCalculatedEndTangent(double calculatedEndTangent)
	{
		this.calculatedEndTangent = calculatedEndTangent;
	}

	public double getCalculatedStartTangentLeft()
	{
		return calculatedStartTangentLeft;
	}
	public void setCalculatedStartTangentLeft(double calculatedStartTangentLeft)
	{
		this.calculatedStartTangentLeft = calculatedStartTangentLeft;
	}

	public double getCalculatedEndTangentLeft()
	{
		return calculatedEndTangentLeft;
	}
	public void setCalculatedEndTangentLeft(double calculatedEndTangentLeft)
	{
		this.calculatedEndTangentLeft = calculatedEndTangentLeft;
	}

	public double getCalculatedStartTangentRight()
	{
		return calculatedStartTangentRight;
	}
	public void setCalculatedStartTangentRight(double calculatedStartTangentRight)
	{
		this.calculatedStartTangentRight = calculatedStartTangentRight;
	}

	public double getCalculatedEndTangentRight()
	{
		return calculatedEndTangentRight;
	}
	public void setCalculatedEndTangentRight(double calculatedEndTangentRight)
	{
		this.calculatedEndTangentRight = calculatedEndTangentRight;
	}

	public String getValidSurface(TrackContext trackContext)
	{
		Segment previous = this;
		String surf;
		while (previous != null)
		{
			// like the game, a segment without a surface uses the previous segment's
			surf = previous.surface;
			if (surf != null)
			{
				return surf;
			}
			previous = previous.previousShape;
		}

		surf = trackContext.getTrackData().getMainTrack().getSurface();
		if (surf == null)
		{
			surf = MainTrack.GAME_DEFAULT_SURFACE;
		}
		return surf;
	}

	// this is not inherited, and like the game's track loader the Main Track
	// "profil" isn't used: a segment without its own profil is a spline
	public String getValidProfil(TrackContext trackContext)
	{
		if (hasProfil())
		{
			return getProfil();
		}

		return "spline";
	}

	/**
	 * @return true if the game builds this segment's profile as a spline
	 */
	public boolean isSpline()
	{
		return !hasProfil() || getProfil().equals("spline");
	}

	/**
	 * Number of steps the game's track loader builds this segment with: one for
	 * a linear profile; otherwise "profil steps" (unless it is 1), else from the
	 * segment's or Main Track's "profil steps length", else one.
	 *
	 * @param length the segment's length ((start + end radius) / 2 * arc for a curve)
	 */
	public int getValidSteps(TrackContext trackContext, double length)
	{
		// the editor builds at most MAX_STEPS (a value read from a file can ask
		// for many more: Check reports it), and always at least one
		double steps = getGameSteps(trackContext, length);
		return (int) Math.max(1, Math.min(MAX_STEPS, steps));
	}

	/**
	 * @return the steps the editor builds the segment in: getValidSteps, and
	 *         fewer when the whole track would need more than MAX_TRACK_STEPS
	 *         (each segment then gets its share)
	 */
	public int getBuiltSteps(TrackContext trackContext, double length)
	{
		int steps = getValidSteps(trackContext, length);
		double total = getTrackSteps(trackContext);
		if (total <= MAX_TRACK_STEPS)
			return steps;
		return (int) Math.max(1, Math.floor(steps * MAX_TRACK_STEPS / total));
	}

	/**
	 * @return the steps the whole track is built in, each segment at most
	 *         MAX_STEPS (getValidSteps)
	 */
	public static double getTrackSteps(TrackContext trackContext)
	{
		double total = 0;
		if (trackContext == null || trackContext.getTrackData() == null || trackContext.getTrackData().getSegments() == null)
			return total;
		for (Segment segment : trackContext.getTrackData().getSegments())
			total += segment.getValidSteps(trackContext, segment.getFormulaLength());
		return total;
	}

	/** @return the segment's length as the game works it out: a curve's from its arc and radii */
	public double getFormulaLength()
	{
		if (getType().equals("str"))
			return getLength();
		Curve curve = (Curve) this;
		return curve.getArcRad() * (curve.getRadiusStart() + curve.getValidRadiusEnd()) / 2;
	}

	/**
	 * @return the steps the game builds the segment in, without the editor's
	 *         limit; a double, so a huge count doesn't overflow
	 */
	public double getGameSteps(TrackContext trackContext, double length)
	{
		if (!isSpline())
			return 1;

		if (hasProfilSteps() && getProfilSteps() != 1)
			return getProfilSteps();

		double profilStepsLength = getValidProfilStepsLength(trackContext);
		if (profilStepsLength > 0)
			return Math.floor(length / profilStepsLength) + 1;

		return 1;
	}

	// this is not inherited
	public double getValidProfilStepsLength(TrackContext trackContext)
	{
		double	length = profilStepsLength;
		if (hasProfilStepsLength())
		{
			return length;
		}

		// NaN when neither the segment nor the Main Track has one: the game
		// then builds the segment as a single step
		return trackContext.getTrackData().getMainTrack().getProfilStepsLength();
	}

    public double getValidLeftBarrierWidth(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, false, trackContext).barrierWidth;
    }

    public double getValidRightBarrierWidth(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, true, trackContext).barrierWidth;
    }

    public double getValidLeftBarrierHeight(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, false, trackContext).barrierHeight;
    }

    public double getValidRightBarrierHeight(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, true, trackContext).barrierHeight;
    }

    public String getValidLeftBarrierSurface(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, false, trackContext).barrierSurface;
    }

    public String getValidRightBarrierSurface(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, true, trackContext).barrierSurface;
    }

    public String getValidLeftBarrierStyle(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, false, trackContext).barrierStyle;
    }

    public String getValidRightBarrierStyle(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, true, trackContext).barrierStyle;
    }

    public double getValidLeftBorderWidth(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, false, trackContext).borderWidth;
    }

    /** @return the left border's width at the segment's end: its width unless it can vary (CSR, experimental) */
    public double getValidLeftBorderEndWidth(TrackContext trackContext)
    {
		return GameSides.of(this, false, trackContext).borderEndWidth;
    }

    /** @return the right border's width at the segment's end: its width unless it can vary (CSR, experimental) */
    public double getValidRightBorderEndWidth(TrackContext trackContext)
    {
		return GameSides.of(this, true, trackContext).borderEndWidth;
    }

    public double getValidRightBorderWidth(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, true, trackContext).borderWidth;
    }

    public double getValidLeftBorderHeight(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, false, trackContext).borderHeight;
    }

    public double getValidRightBorderHeight(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, true, trackContext).borderHeight;
    }

    public String getValidLeftBorderSurface(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, false, trackContext).borderSurface;
    }

    public String getValidRightBorderSurface(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, true, trackContext).borderSurface;
    }

    public String getValidLeftBorderStyle(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, false, trackContext).borderStyle;
    }

    public String getValidRightBorderStyle(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, true, trackContext).borderStyle;
    }

    public double getValidLeftSideStartWidth(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, false, trackContext).sideStartWidth;
    }

    public double getValidLeftSideEndWidth(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, false, trackContext).sideEndWidth;
    }

    public double getValidRightSideStartWidth(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, true, trackContext).sideStartWidth;
    }

    public double getValidRightSideEndWidth(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, true, trackContext).sideEndWidth;
    }
    
    public String getValidLeftSideSurface(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, false, trackContext).sideSurface;
    }

    public String getValidRightSideSurface(TrackContext trackContext)
    {
		// what the game uses, see GameSides
		return GameSides.of(this, true, trackContext).sideSurface;
    }

    public double getValidHeightStart()
    {
    	Segment previous = this;

    	// try to get missing attribute from previous segments
        while (previous != null)
    	{
            if (previous.hasHeightStart())
    		{
                return previous.heightStart;
    		}
            else if (previous.hasHeightStartLeft() && 
            		 previous.hasHeightStartRight() && 
            		 previous.heightStartLeft == previous.heightStartRight)
            {
            	return previous.heightStartLeft;
            }
            previous = previous.previousShape;
            if (previous == null)
        	{
                break;
            }
            if (previous.hasHeightEnd())
    		{
                return previous.heightEnd;
    		}
            else if (previous.hasHeightEndLeft() && 
            		 previous.hasHeightEndRight() && 
            		 previous.heightEndLeft == previous.heightEndRight)
            {
            	return previous.heightEnd;
            }
    	}

        return Double.NaN;
    }

    public double getValidHeightStartLeft()
    {
    	Segment previous = this;

    	// try to get missing attribute from previous segments
        while (previous != null)
    	{
            if (previous.hasHeightStartLeft())
    		{
                return previous.heightStartLeft;
    		}
            else if (previous.hasHeightStart())
            {
            	return previous.heightStart;
            }
            previous = previous.previousShape;
            if (previous == null)
        	{
                break;
            }
            if (previous.hasHeightEndLeft())
    		{
                return previous.heightEndLeft;
    		}
            else if (previous.hasHeightEnd())
            {
            	return previous.heightEnd;
            }
    	}

        return Double.NaN;
    }

    public double getValidHeightStartRight()
    {
    	Segment previous = this;

    	// try to get missing attribute from previous segments
        while (previous != null)
    	{
            if (previous.hasHeightStartRight())
    		{
                return previous.heightStartRight;
    		}
            else if (previous.hasHeightStart())
            {
            	return previous.heightStart;
            }
            previous = previous.previousShape;
            if (previous == null)
        	{
                break;
            }
            if (previous.hasHeightEndRight())
    		{
                return previous.heightEndRight;
    		}
            else if (previous.hasHeightEnd())
            {
            	return previous.heightEnd;
            }
    	}

        return Double.NaN;
    }

    public double getValidBankingStart(TrackContext trackContext)
    {
    	Segment previous = this;

    	// try to get missing attribute from previous segments
        while (previous != null)
    	{
            if (previous.hasBankingStart())
    		{
                return previous.bankingStart;
    		}
            else if (previous.hasHeightStart())
    		{
                return 0; // flat
    		}
            else if (previous.hasHeightStartLeft() && previous.hasHeightStartRight())
            {
            	if (previous.heightStartLeft == previous.heightStartRight)
            	{
            		return 0; // flat
            	}
            	else
            	{
					return Math.toDegrees(Math.atan2(previous.heightStartLeft - previous.heightStartRight, trackContext.getTrackData().getMainTrack().getValidWidth()));
            	}
            }
            previous = previous.previousShape;
            if (previous == null)
        	{
                break;
            }
            if (previous.hasBankingEnd())
    		{
                return previous.bankingEnd;
    		}
            else if (previous.hasHeightEnd())
    		{
                return 0; // flat
    		}
            else if (previous.hasHeightEndLeft() && previous.hasHeightEndRight())
            {
            	if (previous.heightEndLeft == previous.heightEndRight)
            	{
            		return 0; // flat
            	}
            	else
            	{
					return Math.toDegrees(Math.atan2(previous.heightEndLeft - previous.heightEndRight, trackContext.getTrackData().getMainTrack().getValidWidth()));
            	}
            }
    	}

        return Double.NaN;
    }

    public void inheritProperties(Segment previousShape)
    {
		setSurface(previousShape.getSurface());
		
		if (!Double.isNaN(previousShape.getHeightEnd()))
		{
			setHeightStart(previousShape.getHeightEnd());
			setHeightEnd(previousShape.getHeightEnd());
		}

		if (!Double.isNaN(previousShape.getHeightEndLeft()))
		{
			setHeightStartLeft(previousShape.getHeightEndLeft());
			setHeightEndLeft(previousShape.getHeightEndLeft());
		}

		if (!Double.isNaN(previousShape.getHeightEndRight()))
		{
			setHeightStartRight(previousShape.getHeightEndRight());
			setHeightEndRight(previousShape.getHeightEndRight());
		}

		setGrade(previousShape.getGrade());
		if (!Double.isNaN(previousShape.getBankingEnd()))
		{
			setBankingStart(previousShape.getBankingEnd());
			setBankingEnd(previousShape.getBankingEnd());
		}

		setProfil(previousShape.getProfil());

		getLeft().setSideStartWidth(previousShape.getLeft().getSideEndWidth());
		getLeft().setSideEndWidth(previousShape.getLeft().getSideEndWidth());
		getLeft().setSideSurface(previousShape.getLeft().getSideSurface());

		getLeft().setBarrierWidth(previousShape.getLeft().getBarrierWidth());
		getLeft().setBarrierHeight(previousShape.getLeft().getBarrierHeight());
		getLeft().setBarrierSurface(previousShape.getLeft().getBarrierSurface());
		getLeft().setBarrierStyle(previousShape.getLeft().getBarrierStyle());

		getLeft().setBorderWidth(previousShape.getLeft().getBorderWidth());
		getLeft().setBorderHeight(previousShape.getLeft().getBorderHeight());
		getLeft().setBorderSurface(previousShape.getLeft().getBorderSurface());
		getLeft().setBorderStyle(previousShape.getLeft().getBorderStyle());

		getRight().setSideStartWidth(previousShape.getRight().getSideEndWidth());
		getRight().setSideEndWidth(previousShape.getRight().getSideEndWidth());
		getRight().setSideSurface(previousShape.getRight().getSideSurface());

		getRight().setBarrierWidth(previousShape.getRight().getBarrierWidth());
		getRight().setBarrierHeight(previousShape.getRight().getBarrierHeight());
		getRight().setBarrierSurface(previousShape.getRight().getBarrierSurface());
		getRight().setBarrierStyle(previousShape.getRight().getBarrierStyle());

		getRight().setBorderWidth(previousShape.getRight().getBorderWidth());
		getRight().setBorderHeight(previousShape.getRight().getBorderHeight());
		getRight().setBorderSurface(previousShape.getRight().getBorderSurface());
		getRight().setBorderStyle(previousShape.getRight().getBorderStyle());
    }

	/**
	 * What carries on from a segment to the ones after it, as the game uses it: the
	 * surface, the side, border and barrier values (see GameSides), how it ends
	 * (height, banking and spline tangents), and the last grade, which a later
	 * segment without an end height uses. See keep.
	 */
	public static final class Carried
	{
		private String			surface;
		private GameSides.State	left;
		private GameSides.State	right;
		private double			heightEnd;
		private double			bankingEnd;
		private double			endTangentLeft;
		private double			endTangentRight;
		// NaN when no segment up to this one has a grade
		private double			grade;
	}

	/**
	 * @return what this segment carries on (see Carried); TrackData.calculateSegmentValues
	 *         must be up to date
	 */
	public Carried getCarried(TrackContext trackContext)
	{
		Carried carried = new Carried();
		carried.surface = getValidSurface(trackContext);
		carried.left = GameSides.of(this, false, trackContext);
		carried.right = GameSides.of(this, true, trackContext);
		carried.heightEnd = calculatedHeightEnd;
		carried.bankingEnd = calculatedBankingEnd;
		carried.endTangentLeft = calculatedEndTangentLeft;
		carried.endTangentRight = calculatedEndTangentRight;
		carried.grade = Double.NaN;
		int limit = trackContext.getTrackData().getSegments().size();
		Segment segment = this;
		for (int i = 0; segment != null && i <= limit; i++, segment = segment.previousShape)
		{
			if (segment.hasGrade())
			{
				carried.grade = segment.grade;
				break;
			}
		}
		return carried;
	}

	/**
	 * Makes this segment keep what it carried before a change to the segments before
	 * it, by giving it the values that changed: its surface, side, border and barrier
	 * values, its banking and spline tangents at its end, and the grade it and the
	 * segments after use. Its start (height, banking, tangents and side widths) still
	 * joins the end of the segment before it, as the game does, so the track has no
	 * step there. Its end height isn't kept: like the game, it follows its start when
	 * it comes from the grade or the segment before, so it and the segments after
	 * move up or down with the change (a deleted segment's rise is gone).
	 * TrackData.calculateSegmentValues must be up to date after the change.
	 *
	 * @param before what it carried before the change (getCarried)
	 */
	public void keep(TrackContext trackContext, Carried before)
	{
		set(trackContext, getCarried(trackContext), before, false);
	}

	/**
	 * Gives this segment everything it otherwise takes from the segments before it, so
	 * it doesn't depend on them: what keep sets, and its start too. Only the values the
	 * game reads are set (not the barrier in a version 3 track, which the game takes
	 * from the Main Track). TrackData.calculateSegmentValues must be up to date.
	 */
	public void unoptimize(TrackContext trackContext)
	{
		Carried now = getCarried(trackContext);
		set(trackContext, now, now, true);

		heightStart = calculatedHeightStart;
		heightStartLeft = Double.NaN;
		heightStartRight = Double.NaN;
		bankingStart = calculatedBankingStart;
		if (isSpline())
		{
			setStartTangents(calculatedStartTangentLeft, calculatedStartTangentRight);
		}
	}

	/**
	 * Sets the carried values that differ (all of them with all), to want.
	 */
	private void set(TrackContext trackContext, Carried now, Carried want, boolean all)
	{
		boolean version3 = trackContext.getTrackData().getHeader().getVersion() == 3;

		if (all || !same(now.surface, want.surface))
			surface = want.surface;

		set(left, now.left, want.left, all, version3);
		set(right, now.right, want.right, all, version3);

		// the end height and banking give both end heights; only unoptimize sets the
		// height, which otherwise follows the start (see keep)
		if (all)
		{
			heightEnd = want.heightEnd;
			heightEndLeft = Double.NaN;
			heightEndRight = Double.NaN;
			bankingEnd = want.bankingEnd;
		}
		else if (differ(now.bankingEnd, want.bankingEnd))
		{
			bankingEnd = want.bankingEnd;
		}

		// a spline's end tangents carry on to the spline segments after it
		if (isSpline() && (all || differ(now.endTangentLeft, want.endTangentLeft) || differ(now.endTangentRight, want.endTangentRight)))
		{
			setEndTangents(want.endTangentLeft, want.endTangentRight);
		}

		// the grade a later segment without an end height uses
		if (!Double.isNaN(want.grade) && (all ? !hasGrade() : differ(now.grade, want.grade)))
			grade = want.grade;
	}

	private static void set(SegmentSide side, GameSides.State now, GameSides.State want, boolean all, boolean version3)
	{
		if (all)
			side.setSideStartWidth(want.sideStartWidth);
		if (all || differ(now.sideEndWidth, want.sideEndWidth))
			side.setSideEndWidth(want.sideEndWidth);
		if (all || !same(now.sideSurface, want.sideSurface))
			side.setSideSurface(want.sideSurface);

		if (differ(want.borderStartWidth, want.borderEndWidth) || differ(now.borderStartWidth, now.borderEndWidth))
		{
			// a border whose width changes along the segment (CSR, experimental)
			if (all || differ(now.borderStartWidth, want.borderStartWidth) || differ(now.borderEndWidth, want.borderEndWidth))
			{
				boolean varies = differ(want.borderStartWidth, want.borderEndWidth);
				side.setBorderWidth(varies ? Double.NaN : want.borderStartWidth);
				side.setBorderStartWidth(varies ? want.borderStartWidth : Double.NaN);
				side.setBorderEndWidth(varies ? want.borderEndWidth : Double.NaN);
			}
		}
		else if (all || differ(now.borderWidth, want.borderWidth))
		{
			side.setBorderWidth(want.borderWidth);
		}
		if (differ(want.borderStartHeight, want.borderEndHeight) || differ(now.borderStartHeight, now.borderEndHeight))
		{
			// a border whose height changes along the segment (CSR, experimental)
			if (all || differ(now.borderStartHeight, want.borderStartHeight) || differ(now.borderEndHeight, want.borderEndHeight))
			{
				boolean varies = differ(want.borderStartHeight, want.borderEndHeight);
				side.setBorderHeight(varies ? Double.NaN : want.borderStartHeight);
				side.setBorderStartHeight(varies ? want.borderStartHeight : Double.NaN);
				side.setBorderEndHeight(varies ? want.borderEndHeight : Double.NaN);
			}
		}
		else if (all || differ(now.borderHeight, want.borderHeight))
		{
			side.setBorderHeight(want.borderHeight);
		}
		if (all || !same(now.borderSurface, want.borderSurface))
			side.setBorderSurface(want.borderSurface);
		if (all || !same(now.borderStyle, want.borderStyle))
			side.setBorderStyle(want.borderStyle);

		// the version 3 loaders read the barrier only from the Main Track
		if (version3)
			return;
		if (all || differ(now.barrierWidth, want.barrierWidth))
		{
			side.setBarrierWidth(want.barrierWidth);
			// a barrier style the game doesn't know makes it ignore the width too
			side.setBarrierStyle(want.barrierStyle);
		}
		if (all || differ(now.barrierHeight, want.barrierHeight))
			side.setBarrierHeight(want.barrierHeight);
		if (all || !same(now.barrierSurface, want.barrierSurface))
			side.setBarrierSurface(want.barrierSurface);
		if (all || !same(now.barrierStyle, want.barrierStyle))
			side.setBarrierStyle(want.barrierStyle);
	}

	private void setStartTangents(double left, double right)
	{
		if (left == right)
		{
			profilStartTangent = left;
			profilStartTangentLeft = Double.NaN;
			profilStartTangentRight = Double.NaN;
		}
		else
		{
			profilStartTangent = Double.NaN;
			profilStartTangentLeft = left;
			profilStartTangentRight = right;
		}
	}

	private void setEndTangents(double left, double right)
	{
		if (left == right)
		{
			profilEndTangent = left;
			profilEndTangentLeft = Double.NaN;
			profilEndTangentRight = Double.NaN;
		}
		else
		{
			profilEndTangent = Double.NaN;
			profilEndTangentLeft = left;
			profilEndTangentRight = right;
		}
	}

	/** @return whether two numbers differ by more than rounding */
	private static boolean differ(double a, double b)
	{
		if (Double.isNaN(a) || Double.isNaN(b))
			return Double.isNaN(a) != Double.isNaN(b);
		return Math.abs(a - b) > 1e-9 * Math.max(1, Math.max(Math.abs(a), Math.abs(b)));
	}

	private static boolean same(String a, String b)
	{
		return a == null ? b == null : a.equals(b);
	}

	// from https://en.wikipedia.org/wiki/M%C3%B6ller%E2%80%93Trumbore_intersection_algorithm
	private static final double EPSILON = 0.0000001;

	public static boolean rayIntersectsTriangle(Point3D rayOrigin,
												Point3D rayVector,
												Point3D vertex0,
												Point3D vertex1,
												Point3D vertex2,
												Point3D outIntersectionPoint)
	{
		Point3D edge1 = new Point3D();
		Point3D edge2 = new Point3D();
		Point3D h = new Point3D();
		Point3D s = new Point3D();
		Point3D q = new Point3D();
		double a, f, u, v;
		edge1.sub(vertex1, vertex0);
		edge2.sub(vertex2, vertex0);
		h.cross(rayVector, edge2);
		a = edge1.dot(h);

		if (a > -EPSILON && a < EPSILON)
		{
			return false;    // This ray is parallel to this triangle.
		}

		f = 1.0 / a;
		s.sub(rayOrigin, vertex0);
		u = f * (s.dot(h));

		if (u < 0.0 || u > 1.0)
		{
			return false;
		}

		q.cross(s, edge1);
		v = f * rayVector.dot(q);

		if (v < 0.0 || u + v > 1.0)
		{
			return false;
		}

		// At this stage we can compute t to find out where the intersection point is on the line.
		double t = f * edge2.dot(q);
		if (t > EPSILON) // ray intersection
		{
			outIntersectionPoint.set(0.0, 0.0, 0.0);
			outIntersectionPoint.scaleAdd(t, rayVector, rayOrigin);
			return true;
		}
		else // This means that there is a line intersection but not a ray intersection.
		{
			return false;
		}
	}

	public boolean getHeightAndSlopeAt(double x, double y, MutableDouble height, MutableDouble slopeLeft, MutableDouble slopeRight)
	{
		if (points == null)
			return false;

		Point3D rayOrigin = new Point3D(x, y, -1000.0);
		Point3D rayVector = new Point3D(0.0, 0.0, 1.0);
		Point3D intersectionPoint = new Point3D();

		int stride = 4 * (7 + (Properties.getInstance().getShowArrows() > 0.0 ? 1 : 0));

		for (int i = 0; i < points.length; i += stride)
		{
			if (rayIntersectsTriangle(rayOrigin, rayVector, points[i + 0], points[i + 1], points[i + 2], intersectionPoint))
			{
				height.setValue(intersectionPoint.z);
				double at = (((i / stride) * stepLength) + (stepLength / 2)) / length;
				slopeLeft.setValue(getTangentAt(at, Segment.Where.LEFT));
				slopeRight.setValue(getTangentAt(at, Segment.Where.RIGHT));
				return true;
			}
			if (rayIntersectsTriangle(rayOrigin, rayVector, points[i + 0], points[i + 2], points[i + 3], intersectionPoint))
			{
				height.setValue(intersectionPoint.z);
				double at = (((i / stride) * stepLength) + (stepLength / 2)) / length;
				slopeLeft.setValue(getTangentAt(at, Segment.Where.LEFT));
				slopeRight.setValue(getTangentAt(at, Segment.Where.RIGHT));
				return true;
			}
		}

		return false;
	}

	public double getHeightAt(double splitPoint, Where where)
	{
		double zStart = 0.0;
		double zEnd = 0.0;
		double tanStart = 0.0;
		double tanEnd = 0.0;

		switch (where)
		{
		case LEFT:
			zStart = getCalculatedHeightStartLeft();
			zEnd = getCalculatedHeightEndLeft();
			tanStart = getCalculatedStartTangentLeft() / 100.0;
			tanEnd = getCalculatedEndTangentLeft() / 100.0;
			break;
		case CENTER:
			zStart = getCalculatedHeightStart();
			zEnd = getCalculatedHeightEnd();
			tanStart = getCalculatedStartTangent() / 100.0;
			tanEnd = getCalculatedEndTangent() / 100.0;
			break;
		case RIGHT:
			zStart = getCalculatedHeightStartRight();
			zEnd = getCalculatedHeightEndRight();
			tanStart = getCalculatedStartTangentRight() / 100.0;
			tanEnd = getCalculatedEndTangentRight() / 100.0;
			break;
		}

		// the spline's tangents are slopes times the segment length
		return trackSpline(zStart, zEnd, tanStart * length, tanEnd * length, splitPoint);
	}

	public double getTangentAt(double splitPoint, Where where)
	{
		double t2 = splitPoint * splitPoint;
		double zStart = 0.0;
		double zEnd = 0.0;
		double tanStart = 0.0;
		double tanEnd = 0.0;

		switch (where)
		{
		case LEFT:
			zStart = getCalculatedHeightStartLeft();
			zEnd = getCalculatedHeightEndLeft();
			tanStart = getCalculatedStartTangentLeft() / 100.0;
			tanEnd = getCalculatedEndTangentLeft() / 100.0;
			break;
		case CENTER:
			zStart = getCalculatedHeightStart();
			zEnd = getCalculatedHeightEnd();
			tanStart = getCalculatedStartTangent() / 100.0;
			tanEnd = getCalculatedEndTangent() / 100.0;
			break;
		case RIGHT:
			zStart = getCalculatedHeightStartRight();
			zEnd = getCalculatedHeightEndRight();
			tanStart = getCalculatedStartTangentRight() / 100.0;
			tanEnd = getCalculatedEndTangentRight() / 100.0;
			break;
		}

		return 100 * (3 * t2 * (2 * zStart - 2 * zEnd + tanStart * length + tanEnd * length) + 2 * splitPoint * (-3 * zStart + 3 * zEnd - 2 * tanStart * length - tanEnd * length) + (tanStart * length)) / length;
	}

	public void dump(String indent)
	{
		dump(indent, true, true, true, true);
	}

	public void dump(String indent, boolean dumpCalculated, boolean dumpPoints, boolean dumpTrPoints, boolean dumpToDraw)
	{
		dump(System.out, indent, dumpCalculated, dumpPoints, dumpTrPoints, dumpToDraw);
	}

	public void dump(PrintStream printStream, String indent, boolean dumpCalculated, boolean dumpPoints, boolean dumpTrPoints, boolean dumpToDraw)
	{
		printStream.println(indent + "  previousShape               : " + (previousShape != null ? previousShape.name : "null"));
		printStream.println(indent + "  nextShape                   : " + (nextShape != null ? nextShape.name : "null"));
		printStream.println(indent + "  name                        : " + name);
		printStream.println(indent + "  type                        : " + type);
		printStream.println(indent + "  comment                     : " + comment);
		printStream.println(indent + "  count                       : " + count);
		printStream.println(indent + "  length                      : " + length);
		printStream.println(indent + "  startTrackAlpha             : " + startTrackAlpha);
		printStream.println(indent + "  endTrackAlpha               : " + endTrackAlpha);
		printStream.println(indent + "  startTrackCenter            : " + startTrackCenter.x + " " + startTrackCenter.y);
		printStream.println(indent + "  endTrackCenter              : " + endTrackCenter.x + " " + endTrackCenter.y);
		printStream.println(indent + "  distFromCircuitStart        : " + distFromCircuitStart);
		printStream.println(indent + "  nbSteps                     : " + nbSteps);
		printStream.println(indent + "  stepLength                  : " + stepLength);
		printStream.println(indent + "  surface                     : " + surface);
		printStream.println(indent + "  heightStart                 : " + heightStart);
		printStream.println(indent + "  heightStartLeft             : " + heightStartLeft);
		printStream.println(indent + "  heightStartRight            : " + heightStartRight);
		printStream.println(indent + "  heightEnd                   : " + heightEnd);
		printStream.println(indent + "  heightEndLeft               : " + heightEndLeft);
		printStream.println(indent + "  heightEndRight              : " + heightEndRight);
		printStream.println(indent + "  grade                       : " + grade);
		printStream.println(indent + "  bankingStart                : " + bankingStart);
		printStream.println(indent + "  bankingEnd                  : " + bankingEnd);
		printStream.println(indent + "  profil                      : " + profil);
		printStream.println(indent + "  profilSteps                 : " + profilSteps);
		printStream.println(indent + "  profilStepsLength           : " + profilStepsLength);
		printStream.println(indent + "  profilStartTangent          : " + profilStartTangent);
		printStream.println(indent + "  profilEndTangent            : " + profilEndTangent);
		printStream.println(indent + "  profilStartTangentLeft      : " + profilStartTangentLeft);
		printStream.println(indent + "  profilEndTangentLeft        : " + profilEndTangentLeft);
		printStream.println(indent + "  profilStartTangentRight     : " + profilStartTangentRight);
		printStream.println(indent + "  profilEndTangentRight       : " + profilEndTangentRight);
		printStream.println(indent + "  widthStartLeft              : " + widthStartLeft);
		printStream.println(indent + "  widthStartRight             : " + widthStartRight);
		printStream.println(indent + "  widthEndLeft                : " + widthEndLeft);
		printStream.println(indent + "  widthEndRight               : " + widthEndRight);
		if (dumpCalculated)
		{
			printStream.println(indent + "  calculatedHeightStart       : " + calculatedHeightStart);
			printStream.println(indent + "  calculatedHeightStartLeft   : " + calculatedHeightStartLeft);
			printStream.println(indent + "  calculatedHeightStartRight  : " + calculatedHeightStartRight);
			printStream.println(indent + "  calculatedHeightEnd         : " + calculatedHeightEndLeft);
			printStream.println(indent + "  calculatedHeightEndLeft     : " + calculatedHeightEndLeft);
			printStream.println(indent + "  calculatedHeightEndRight    : " + calculatedHeightEndRight);
			printStream.println(indent + "  calculatedGrade             : " + calculatedGrade);
			printStream.println(indent + "  calculatedBankingStart      : " + calculatedBankingStart);
			printStream.println(indent + "  calculatedBankingEnd        : " + calculatedBankingEnd);
			printStream.println(indent + "  calculatedStartTangent      : " + calculatedStartTangent);
			printStream.println(indent + "  calculatedStartTangentLeft  : " + calculatedStartTangentLeft);
			printStream.println(indent + "  calculatedStartTangentRight : " + calculatedStartTangentRight);
			printStream.println(indent + "  calculatedEndTangent        : " + calculatedEndTangent);
			printStream.println(indent + "  calculatedEndTangentLeft    : " + calculatedEndTangentLeft);
			printStream.println(indent + "  calculatedEndTangentRight   : " + calculatedEndTangentRight);
		}

		if (points != null)
		{
			printStream.println(indent + "  points                      : " + points.length);
			if (dumpPoints)
			{
				for (int i = 0; i < points.length; i++)
				{
					printStream.println(indent + "    points[" + i + "] " +
										String.format("%12.7f", points[i].x) + ", " +
										String.format("%12.7f", points[i].y) + ", " +
										String.format("%12.7f", points[i].z));
				}
			}
		}
		else
		{
			printStream.println(indent + "  points                      : null");
		}
		if (trPoints != null)
		{
			printStream.println(indent + "  trPoints                    : " + trPoints.length);
			if (dumpTrPoints)
			{
				for (int i = 0; i < trPoints.length; i++)
				{
					printStream.println(indent + "    trPoints[" + i + "] " + trPoints[i].x + ", " + trPoints[i].y);
				}
			}
		}
		else
		{
			printStream.println(indent + "  trPoints                    : null");
		}
		if (dumpToDraw)
		{
			if (xToDraw != null)
			{
				printStream.println(indent + "  xToDraw                     : " + xToDraw.length);
				for (int i = 0; i < xToDraw.length; i++)
				{
					printStream.println(indent + "    xToDraw[" + i + "] " + xToDraw[i]);
				}
			}
			else
			{
				printStream.println(indent + "  xToDraw                     : null");
			}
			if (yToDraw != null)
			{
				printStream.println(indent + "  yToDraw                     : " + yToDraw.length);
				for (int i = 0; i < yToDraw.length; i++)
				{
					printStream.println(indent + "    yToDraw[" + i + "] " + yToDraw[i]);
				}
			}
			else
			{
				printStream.println(indent + "  yToDraw                     : null");
			}
		}
		printStream.println(indent + "  dx                          : " + dx);
		printStream.println(indent + "  dy                          : " + dy);
	}
}
