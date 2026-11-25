/*
 *   SegmentSide.java
 *   Created on 24 ??? 2005
 *
 *    The SegmentSide.java is part of TrackEditor-0.6.0.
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

/**
 * @author Charalampos Alexopoulos
 * 
 * TODO To change the template for this generated type comment go to Window -
 * Preferences - Java - Code Style - Code Templates
 */
public class SegmentSide implements Cloneable
{
	public static final double	DEFAULT_SIDE_START_WIDTH			= 4.0;
	public static final double	DEFAULT_SIDE_END_WIDTH				= 4.0;
	public static final String	DEFAULT_SIDE_SURFACE				= "grass";
	public static final String	DEFAULT_SIDE_BANKING_TYPE			= null;

	public static final double	DEFAULT_BARRIER_FENCE_HEIGHT		= 2.0;
	public static final double	DEFAULT_BARRIER_WALL_HEIGHT			= 1.0;
	public static final double	DEFAULT_BARRIER_FENCE_WIDTH			= 0.0;
	public static final double	DEFAULT_BARRIER_WALL_WIDTH			= 0.25;
	public static final String	DEFAULT_BARRIER_FENCE_SURFACE		= "barrier-grille";
	public static final String	DEFAULT_BARRIER_WALL_SURFACE		= "barrier";
	public static final String	DEFAULT_BARRIER_STYLE				= "wall";

	public static final double	DEFAULT_BORDER_PLAN_WIDTH			= 0.5;
	public static final double	DEFAULT_BORDER_CURB_WIDTH			= 0.5;
	public static final double	DEFAULT_BORDER_WALL_WIDTH			= 0.25;
	public static final double	DEFAULT_BORDER_PLAN_HEIGHT			= 0.0;
	public static final double	DEFAULT_BORDER_CURB_HEIGHT			= 0.05;
	public static final double	DEFAULT_BORDER_WALL_HEIGHT			= 1.0;
	public static final String	DEFAULT_BORDER_PLAN_LEFT_SURFACE	= "curb-l";
	public static final String	DEFAULT_BORDER_PLAN_RIGHT_SURFACE	= "curb-r";
	public static final String	DEFAULT_BORDER_CURB_LEFT_SURFACE	= "curb-5cm-l";
	public static final String	DEFAULT_BORDER_CURB_RIGHT_SURFACE	= "curb-5cm-r";
	public static final String	DEFAULT_BORDER_WALL_SURFACE			= "concrete";
	public static final String	DEFAULT_BORDER_STYLE				= "curb";
	
	public static final String	DEFAULT_PIT_ENTRY_SURFACE			= "asphalt";
	public static final String	DEFAULT_PIT_ENTRY_BORDER_STYLE		= "plan";
	public static final String	DEFAULT_PIT_ENTRY_BORDER_SURFACE	= "asphalt";
	public static final double	DEFAULT_PIT_ENTRY_BORDER_HEIGHT		= 0.0;
	public static final double	DEFAULT_PIT_ENTRY_BORDER_WIDTH		= 1.0;
	
	public static final String	DEFAULT_PIT_PITS_SURFACE			= "asphalt-pits";
	public static final double	DEFAULT_PIT_PITS_BORDER_WIDTH		= 0.5;
	public static final double	DEFAULT_PIT_PITS_BORDER_HEIGHT		= 1.0;
	public static final String	DEFAULT_PIT_PITS_BORDER_SURFACE		= "wall";
	public static final String	DEFAULT_PIT_PITS_BORDER_STYLE		= "wall";
	
	public static final String	DEFAULT_PIT_EXIT_SURFACE			= "asphalt";
	public static final String	DEFAULT_PIT_EXIT_BORDER_STYLE		= "plan";
	public static final String	DEFAULT_PIT_EXIT_BORDER_SURFACE		= "asphalt";
	public static final double	DEFAULT_PIT_EXIT_BORDER_HEIGHT		= 0.0;
	public static final double	DEFAULT_PIT_EXIT_BORDER_WIDTH		= 1.0;

	//	Side
	private boolean				hasSide						= false;
	protected double			sideStartWidth				= Double.NaN;
	protected double			sideEndWidth				= Double.NaN;
	// TORCS: the end width was read from "width" (which TORCS reads as the end width), so
	// it is written as "width" again
	protected boolean			endWidthAsWidth				= false;
	protected String			sideSurface					= null;
	protected String			sideBankingType				= null;
	/**
	 * CSR, experimental: the side's outer edge, "offset" (null: the default, the
	 * width from the border's edge) or "spline": a spline through sidePoints, in the
	 * segment's start frame (x along its start direction, y out from the track on
	 * this side), from the side's outer corner at the segment's start to its corner
	 * at the end ("start width", "end width"). See SplineSides.
	 */
	protected String			sideShape					= null;
	/**
	 * CSR, experimental: whether a spline side's width steps at the segment's start,
	 * across the track, from the side before's end width to this one's start width:
	 * its spline starts again there, so the two don't join (where one barrier ends
	 * and another starts further out or nearer, an opening). See SplineSides.runs.
	 */
	protected boolean			splineStep					= false;
	/** the spline's points between its ends: x, y (m) and 1 for a corner, else 0 */
	protected java.util.List<double[]>	sidePoints			= new java.util.ArrayList<double[]>();
	/**
	 * the outline SplineSides worked out for this segment's part of the spline, in
	 * the segment's start frame, for saving: not read from the file (null when none)
	 */
	protected java.util.List<double[]>	sideOutline			= null;
	/**
	 * CSR, experimental: how high the side's outer edge is raised above its inner edge (the
	 * border's outer edge, or the road's) at the segment's start and end, m, as a
	 * border's "start height" and "end height" are above the road's edge: the Side's
	 * "start height" and "end height", or "height" when they're the same. NaN for
	 * none, which is 0: the outer edge is then as high as the inner edge and the
	 * side's tilt (its banking type) make it, and a height raises it above that, as
	 * a curb's is above the road's edge and the banking. Between them the height
	 * changes linearly along the segment's steps. See GameTrack.sideHeights.
	 */
	protected double			sideStartHeight			= Double.NaN;
	protected double			sideEndHeight			= Double.NaN;
	/**
	 * CSR, experimental: the barrier is where the georeferenced data (OpenStreetMap)
	 * put it, so the side's widths follow the border's and the track's to keep it
	 * there (BarrierLock), and aren't edited themselves: the Side's "barrier locked"
	 */
	protected boolean			barrierLocked			= false;

	//	Barrier
	private boolean				hasBarrier					= false;
	protected double			barrierHeight				= Double.NaN;
	protected double			barrierWidth				= Double.NaN;
	protected String			barrierSurface				= null;
	protected String			barrierStyle				= null;

	// Border
	private boolean				hasBorder					= false;
	protected double			borderWidth					= Double.NaN;
	// CSR's version 4 loader (experimental in the editor): a segment's "start width" and
	// "end width", used when it has no "width" (see TrackContext.getVariableBorderWidth).
	// A border has a width or these, never both: setting one clears the other.
	protected double			borderStartWidth			= Double.NaN;
	protected double			borderEndWidth				= Double.NaN;
	protected double			borderHeight				= Double.NaN;
	// the same for its height: "start height" and "end height", used when it has no
	// "height". A border has a height or these, never both: setting one clears the other.
	protected double			borderStartHeight			= Double.NaN;
	protected double			borderEndHeight				= Double.NaN;
	protected String			borderSurface				= null;
	protected String			borderStyle					= null;

	private boolean				isRight;
	/**
	 *  
	 */
	public SegmentSide(boolean isRight)
	{
		this.isRight = isRight;
	}

	public void set(SegmentSide side)
	{
		barrierHeight = side.barrierHeight;
		barrierStyle = side.barrierStyle;
		barrierSurface = side.barrierSurface;
		barrierWidth = side.barrierWidth;
		borderHeight = side.borderHeight;
		borderStyle = side.borderStyle;
		borderSurface = side.borderSurface;
		borderWidth = side.borderWidth;
		borderStartWidth = side.borderStartWidth;
		borderEndWidth = side.borderEndWidth;
		borderStartHeight = side.borderStartHeight;
		borderEndHeight = side.borderEndHeight;
		sideBankingType = side.sideBankingType;
		sideEndWidth = side.sideEndWidth;
		sideStartWidth = side.sideStartWidth;
		endWidthAsWidth = side.endWidthAsWidth;
		sideSurface = side.sideSurface;
		sideShape = side.sideShape;
		splineStep = side.splineStep;
		sidePoints = copyPoints(side.sidePoints);
		sideOutline = side.sideOutline == null ? null : copyPoints(side.sideOutline);
		sideStartHeight = side.sideStartHeight;
		sideEndHeight = side.sideEndHeight;
		barrierLocked = side.barrierLocked;
		hasSide = side.hasSide;
		hasBorder = side.hasBorder;
		hasBarrier = side.hasBarrier;
	}

	/**
	 */
	public void setNewTrackDefaults()
	{
		setSideStartWidth(DEFAULT_SIDE_START_WIDTH);
		setSideEndWidth(DEFAULT_SIDE_END_WIDTH);
		setSideSurface(DEFAULT_SIDE_SURFACE);

		setBarrierHeight(DEFAULT_BARRIER_WALL_HEIGHT);
		setBarrierWidth(DEFAULT_BARRIER_WALL_WIDTH);
		setBarrierSurface(DEFAULT_BARRIER_WALL_SURFACE);
		setBarrierStyle(DEFAULT_BARRIER_STYLE);

		setBorderWidth(DEFAULT_BORDER_CURB_WIDTH);
		setBorderHeight(DEFAULT_BORDER_CURB_HEIGHT);
		if (isRight)
		{
			setBorderSurface(DEFAULT_BORDER_CURB_RIGHT_SURFACE);
		}
		else
		{
			setBorderSurface(DEFAULT_BORDER_CURB_LEFT_SURFACE);
		}
		setBorderStyle(DEFAULT_BORDER_STYLE);
	}

	public boolean isRight()
	{
		return isRight;
	}

	public String getName()
	{
		if (isRight)
		{
			return new String("right");
		}

		return new String("left");
	}

	/**
	 * @return Returns the hasBarrier.
	 */
	public boolean getHasBarrier()
	{
		return hasBarrier;
	}

	private void checkHasBarrier()
	{
		hasBarrier = !Double.isNaN(barrierHeight) ||
				     !Double.isNaN(barrierWidth) ||
				     (barrierSurface != null && !barrierSurface.isEmpty()) ||
				     (barrierStyle != null && !barrierStyle.isEmpty());
	}

	/**
	 * @return Returns the barrierHeight.
	 */
	public double getBarrierHeight()
	{
		return barrierHeight;
	}
	/**
	 * @param barrierHeight
	 *            The barrierHeight to set.
	 */
	public void setBarrierHeight(double barrierHeight)
	{
		this.barrierHeight = barrierHeight;
		checkHasBarrier();
	}

	/**
	 * @return Returns the barrierStyle.
	 */
	public String getBarrierStyle()
	{
		return barrierStyle;
	}
	/**
	 * @param barrierStyle
	 *            The barrierStyle to set.
	 */
	public void setBarrierStyle(String barrierStyle)
	{
		this.barrierStyle = barrierStyle;
		checkHasBarrier();
	}

	/**
	 * @return Returns the barrierSurface.
	 */
	public String getBarrierSurface()
	{
		return barrierSurface;
	}
	/**
	 * @param barrierSurface
	 *            The barrierSurface to set.
	 */
	public void setBarrierSurface(String barrierSurface)
	{
		this.barrierSurface = barrierSurface;
		checkHasBarrier();
	}

	/**
	 * @return Returns the barrierWidth.
	 */
	public double getBarrierWidth()
	{
		return barrierWidth;
	}
	/**
	 * @param barrierWidth
	 *            The barrierWidth to set.
	 */
	public void setBarrierWidth(double barrierWidth)
	{
		this.barrierWidth = barrierWidth;
		checkHasBarrier();
	}

	/**
	 * @return Returns the hasBorder.
	 */
	public boolean getHasBorder()
	{
		return hasBorder;
	}

	private void checkHasBorder()
	{
		hasBorder = !Double.isNaN(borderHeight) ||
				    !Double.isNaN(borderStartHeight) ||
				    !Double.isNaN(borderEndHeight) ||
				    !Double.isNaN(borderWidth) ||
				    !Double.isNaN(borderStartWidth) ||
				    !Double.isNaN(borderEndWidth) ||
				    (borderSurface != null && !borderSurface.isEmpty()) ||
				    (borderStyle != null && !borderStyle.isEmpty());
	}

	/**
	 * @return Returns the borderHeight.
	 */
	public double getBorderHeight()
	{
		return borderHeight;
	}
	/**
	 * @param borderHeight
	 *            The borderHeight to set.
	 */
	public void setBorderHeight(double borderHeight)
	{
		this.borderHeight = borderHeight;
		// the height is both of the border's heights
		if (!Double.isNaN(borderHeight))
		{
			borderStartHeight = Double.NaN;
			borderEndHeight = Double.NaN;
		}
		checkHasBorder();
	}

	/** @return the border's "start height" (CSR), or NaN when not set */
	public double getBorderStartHeight()
	{
		return borderStartHeight;
	}

	public void setBorderStartHeight(double borderStartHeight)
	{
		this.borderStartHeight = borderStartHeight;
		if (!Double.isNaN(borderStartHeight))
			borderHeight = Double.NaN;
		checkHasBorder();
	}

	/** @return the border's "end height" (CSR), or NaN when not set */
	public double getBorderEndHeight()
	{
		return borderEndHeight;
	}

	public void setBorderEndHeight(double borderEndHeight)
	{
		this.borderEndHeight = borderEndHeight;
		if (!Double.isNaN(borderEndHeight))
			borderHeight = Double.NaN;
		checkHasBorder();
	}

	/**
	 * @return Returns the borderStyle.
	 */
	public String getBorderStyle()
	{
		return borderStyle;
	}
	/**
	 * @param borderStyle
	 *            The borderStyle to set.
	 */
	public void setBorderStyle(String borderStyle)
	{
		this.borderStyle = borderStyle;
		checkHasBorder();
	}

	/**
	 * @return Returns the borderSurface.
	 */
	public String getBorderSurface()
	{
		return borderSurface;
	}
	/**
	 * @param borderSurface
	 *            The borderSurface to set.
	 */
	public void setBorderSurface(String borderSurface)
	{
		this.borderSurface = borderSurface;
		checkHasBorder();
	}

	/**
	 * @return Returns the borderWidth.
	 */
	public double getBorderWidth()
	{
		return borderWidth;
	}
	/**
	 * @param borderWidth
	 *            The borderWidth to set.
	 */
	public void setBorderWidth(double borderWidth)
	{
		this.borderWidth = borderWidth;
		// the width is both of the border's widths
		if (!Double.isNaN(borderWidth))
		{
			borderStartWidth = Double.NaN;
			borderEndWidth = Double.NaN;
		}
		checkHasBorder();
	}

	/** @return the border's "start width" (CSR), or NaN when not set */
	public double getBorderStartWidth()
	{
		return borderStartWidth;
	}

	public void setBorderStartWidth(double borderStartWidth)
	{
		this.borderStartWidth = borderStartWidth;
		if (!Double.isNaN(borderStartWidth))
			borderWidth = Double.NaN;
		checkHasBorder();
	}

	/** @return the border's "end width" (CSR), or NaN when not set */
	public double getBorderEndWidth()
	{
		return borderEndWidth;
	}

	public void setBorderEndWidth(double borderEndWidth)
	{
		this.borderEndWidth = borderEndWidth;
		if (!Double.isNaN(borderEndWidth))
			borderWidth = Double.NaN;
		checkHasBorder();
	}

	/**
	 * @return Returns the hasSide.
	 */
	public boolean getHasSide()
	{
		return hasSide;
	}

	private void checkHasSide()
	{
		hasSide = !Double.isNaN(sideStartWidth) ||
				  !Double.isNaN(sideEndWidth) ||
				  (sideSurface != null && !sideSurface.isEmpty()) ||
					(sideBankingType != null && !sideBankingType.isEmpty()) ||
					sideShape != null ||
					!Double.isNaN(sideStartHeight) ||
					!Double.isNaN(sideEndHeight);
	}

	/** @return whether the barrier is kept where it is, the side's widths following the border's and the track's (CSR, experimental) */
	public boolean isBarrierLocked()
	{
		return barrierLocked;
	}

	public void setBarrierLocked(boolean barrierLocked)
	{
		this.barrierLocked = barrierLocked;
	}

	/** @return how high the side's outer edge is raised at the segment's start, m (CSR, experimental), NaN for none (0) */
	public double getSideStartHeight()
	{
		return sideStartHeight;
	}

	public void setSideStartHeight(double sideStartHeight)
	{
		this.sideStartHeight = sideStartHeight;
		checkHasSide();
	}

	/** @return how high the side's outer edge is raised at the segment's end, m (CSR, experimental), NaN for none (0) */
	public double getSideEndHeight()
	{
		return sideEndHeight;
	}

	public void setSideEndHeight(double sideEndHeight)
	{
		this.sideEndHeight = sideEndHeight;
		checkHasSide();
	}

	/**
	 * @return Returns the sideEndWidth.
	 */
	public double getSideEndWidth()
	{
		return sideEndWidth;
	}
	/**
	 * @param sideEndWidth
	 *            The sideEndWidth to set.
	 */
	public void setSideEndWidth(double sideEndWidth)
	{
		this.sideEndWidth = sideEndWidth;
		checkHasSide();
	}

	/**
	 * @return whether TORCS's end width is written as "width", as the track file had it
	 */
	public boolean getEndWidthAsWidth()
	{
		return endWidthAsWidth;
	}

	public void setEndWidthAsWidth(boolean endWidthAsWidth)
	{
		this.endWidthAsWidth = endWidthAsWidth;
	}

	/**
	 * @return the width of a Main Track side, which has only one ("width"): the editor
	 *         keeps it as equal start and end widths (the end width, or else the start
	 *         width, if they differ)
	 */
	public double getMainTrackSideWidth()
	{
		return Double.isNaN(sideEndWidth) ? sideStartWidth : sideEndWidth;
	}

	/**
	 * @return Returns the sideStartWidth.
	 */
	public double getSideStartWidth()
	{
		return sideStartWidth;
	}
	/**
	 * @param sideStartWidth
	 *            The sideStartWidth to set.
	 */
	public void setSideStartWidth(double sideStartWidth)
	{
		this.sideStartWidth = sideStartWidth;
		checkHasSide();
	}

	/**
	 * @return Returns the sideSurface.
	 */
	public String getSideSurface()
	{
		return sideSurface;
	}
	/**
	 * @param sideSurface
	 *            The sideSurface to set.
	 */
	public void setSideSurface(String sideSurface)
	{
		this.sideSurface = sideSurface;
		checkHasSide();
	}

	/**
	 * @return Returns the sideBankingType.
	 */
	public String getSideBankingType()
	{
		return sideBankingType;
	}
	/**
	 * @param sideBankingType
	 *            The sideBankingType to set.
	 */
	public void setSideBankingType(String sideBankingType)
	{
		this.sideBankingType = sideBankingType;
		checkHasSide();
	}
	
	/** CSR, experimental: "spline", or null for the default ("offset") */
	public String getSideShape()
	{
		return sideShape;
	}

	public void setSideShape(String sideShape)
	{
		this.sideShape = sideShape;
		checkHasSide();
	}

	/** @return whether a spline side's width steps at the segment's start (see splineStep) */
	public boolean isSplineStep()
	{
		return splineStep;
	}

	public void setSplineStep(boolean splineStep)
	{
		this.splineStep = splineStep;
	}

	/** @return whether the side's outer edge is a spline (see sideShape) */
	public boolean isSplineSide()
	{
		return "spline".equals(sideShape);
	}

	public java.util.List<double[]> getSidePoints()
	{
		return sidePoints;
	}

	public void setSidePoints(java.util.List<double[]> sidePoints)
	{
		this.sidePoints = sidePoints == null ? new java.util.ArrayList<double[]>() : sidePoints;
	}

	public java.util.List<double[]> getSideOutline()
	{
		return sideOutline;
	}

	public void setSideOutline(java.util.List<double[]> sideOutline)
	{
		this.sideOutline = sideOutline;
	}

	private static java.util.List<double[]> copyPoints(java.util.List<double[]> points)
	{
		java.util.List<double[]> copy = new java.util.ArrayList<double[]>();
		for (double[] p : points)
			copy.add(p.clone());
		return copy;
	}

	protected Object clone()
	{
		SegmentSide s = null;
		try
		{
			s = (SegmentSide) super.clone();
			s.barrierHeight = this.barrierHeight;
			s.barrierStyle = this.barrierStyle;
			s.barrierSurface = this.barrierSurface;
			s.barrierWidth = this.barrierWidth;
			s.borderHeight = this.borderHeight;
			s.borderStyle = this.borderStyle;
			s.borderSurface = this.borderSurface;
			s.borderWidth = this.borderWidth;
			s.borderStartWidth = this.borderStartWidth;
			s.borderEndWidth = this.borderEndWidth;
			s.borderStartHeight = this.borderStartHeight;
			s.borderEndHeight = this.borderEndHeight;
			s.sideBankingType = this.sideBankingType;
			s.sideEndWidth = this.sideEndWidth;
			s.sideStartWidth = this.sideStartWidth;
			s.endWidthAsWidth = this.endWidthAsWidth;
			s.sideSurface = this.sideSurface;
			s.sideShape = this.sideShape;
			s.splineStep = this.splineStep;
			s.sidePoints = copyPoints(this.sidePoints);
			s.sideOutline = this.sideOutline == null ? null : copyPoints(this.sideOutline);
			s.sideStartHeight = this.sideStartHeight;
			s.sideEndHeight = this.sideEndHeight;
			s.barrierLocked = this.barrierLocked;
			s.hasSide = this.hasSide;
			s.hasBorder = this.hasBorder;
			s.hasBarrier = this.hasBarrier;
			s.isRight = this.isRight;
			
		} catch (CloneNotSupportedException e)
		{
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
		return s; // return the clone
	}
}
