/*
 *   Properties.java
 *   Created on 27 ??? 2005
 *
 *    The Properties.java is part of TrackEditor-0.3.1.
 *
 *    TrackEditor-0.3.1 is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    TrackEditor-0.3.1 is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 *
 *    You should have received a copy of the GNU General Public License
 *    along with TrackEditor-0.3.1; if not, write to the Free Software
 *    Foundation, Inc., 59 Temple Place, Suite 330, Boston, MA  02111-1307  USA
 */
package utils;

import java.awt.event.ActionListener;
import java.util.Vector;

import utils.circuit.Pits;

/**
 * @author babis
 * 
 * TODO To change the template for this generated type comment go to Window -
 * Preferences - Java - Code Style - Code Templates
 */
public  class Properties
{
	private static Properties	instance				= new Properties();
	// shared by every instance: opening a project or importing a track puts a
	// new instance in place, and the views have to hear about its changes too
	private static volatile Vector<ActionListener>	propertiesListeners	= new Vector<ActionListener>();
	public final String			title					= "trackeditor";
	public final String			version					= "1.8.2";
	private String				path;

	private double				imageScale				= 1;
	private String				image					= "";
	private EditorPoint			imgOffset				= new EditorPoint();
	// whether trackgen makes the start bridge (Speed Dreams and CSR can leave it out, -nb)
	private boolean				startBridge				= true;
	// whether the track is drawn as its road only while the background image is shown
	private boolean				roadOnly				= false;
	/** the picture the background was aligned from, and its matching points */
	private String				alignImage				= "";
	private String				alignPoints				= "";
	/** how far out from the border's edge barriers from OpenStreetMap are looked for, m (BarrierDialog) */
	private double				barrierDistance			= 80;
	/** the elevation source the track's heights were imported from (ElevationSource.name), or null when not known */
	private String				elevationSource			= null;
	// whether the background image is shown (the Show background button)
	private boolean				showBackground			= true;
	// trackgen -H: height bands in the stepped elevation map (-E 4, -E 0); 0 is trackgen's default
	private int					elevationHeightSteps	= 0;
	private double				initx;
	// the track view: its zoom (0 when not saved) and the point at its center
	private double				viewZoom				= 0;
	private double				viewCenterX				= 0;
	private double				viewCenterY				= 0;
	// the 3D view's camera and raceline layer (see Track3DWindow), null when not saved
	private String				view3D					= null;
	// the pit generator's last settings, null when not saved
	private Pits.Generator		pitGenerator			= null;
	private double				inity;

	private double				currentX				= 0;
	private double				currentY				= 0;
	private double				currentZ				= 0;
	private double				currentA				= 0;
	private double				currentBanking			= 0;

	private double				showArrows				= 0;
	private double				trackStartDist			= 0;
	private int					curveNameCount			= 0;
	private int					straightNameCount		= 0;

	/**
	 *  
	 */
	public Properties()
	{
//		System.out.println("Properties constructor");
	}

	public static Properties getInstance()
	{
		return instance;
	}

	/**
	 * @param instance The instance to set.
	 */
	public static void setInstance(Properties instance)
	{
		Properties.instance = instance;
	}
	/**
	 * @return Returns the path.
	 */
	public String getPath()
	{
		return path;
	}
	/**
	 * @param path
	 *            The path to set.
	 */
	public void setPath(String path)
	{
		this.path = path;
	}

	/**
	 * @return Returns the image.
	 */
	public String getImage()
	{
		return image;
	}
	/**
	 * @param image
	 *            The image to set.
	 */
	public void setImage(String image)
	{
		this.image = image;
	}

	/**
	 * @return Returns the imageScale.
	 */
	public double getImageScale()
	{
		return imageScale;
	}
	/**
	 * @param imageScale
	 *            The imageScale to set.
	 */
	public void setImageScale(double imageScale)
	{
		this.imageScale = imageScale;
	}

	/**
	 * @return Returns the initx.
	 */
	public double getInitx()
	{
		return initx;
	}
	/**
	 * @param initx
	 *            The initx to set.
	 */
	public void setInitx(double initx)
	{
		this.initx = initx;
	}

	/**
	 * @return Returns the inity.
	 */
	public double getInity()
	{
		return inity;
	}
	/**
	 * @param inity
	 *            The inity to set.
	 */
	public void setInity(double inity)
	{
		this.inity = inity;
	}

	/**
	 * @return the track view's zoom when the project was saved, 0 when it wasn't
	 */
	public double getViewZoom()
	{
		return viewZoom;
	}
	public void setViewZoom(double viewZoom)
	{
		this.viewZoom = viewZoom;
	}

	/**
	 * @return the point at the center of the track view when the project was saved
	 *         (in the view's own coordinates)
	 */
	public double getViewCenterX()
	{
		return viewCenterX;
	}
	public void setViewCenterX(double viewCenterX)
	{
		this.viewCenterX = viewCenterX;
	}
	public double getViewCenterY()
	{
		return viewCenterY;
	}
	public void setViewCenterY(double viewCenterY)
	{
		this.viewCenterY = viewCenterY;
	}

	/**
	 * @return the 3D view's camera and raceline layer when the project was saved, null
	 *         when they weren't
	 */
	public String getView3D()
	{
		return view3D;
	}
	public void setView3D(String view3D)
	{
		this.view3D = view3D;
	}

	/**
	 * @return the pit generator's settings when the project was saved, null
	 *         when they weren't
	 */
	public Pits.Generator getPitGenerator()
	{
		return pitGenerator;
	}
	public void setPitGenerator(Pits.Generator pitGenerator)
	{
		this.pitGenerator = pitGenerator;
	}

	public synchronized void removePropertiesListener(ActionListener l)
	{

	}

	public void addPropertiesListener(ActionListener l)
	{
		synchronized (Properties.class)
		{
			Vector<ActionListener> v = propertiesListeners == null ? new Vector<ActionListener>(2) : (Vector<ActionListener>) propertiesListeners.clone();
			if (!v.contains(l))
			{
				v.addElement(l);
				propertiesListeners = v;
			}
		}
	}

	public void valueChanged()
	{
		if (propertiesListeners != null)
		{
			Vector<ActionListener> listeners = propertiesListeners;
			int count = listeners.size();
			for (int i = 0; i < count; i++)
			{
				listeners.elementAt(i).actionPerformed(null);
			}
		}
	}
	/**
	 * @return Returns the currentA.
	 */
	public double getCurrentA()
	{
		return currentA;
	}
	/**
	 * @param currentA The currentA to set.
	 */
	public void setCurrentA(double currentA)
	{
		this.currentA = currentA;
	}
	/**
	 * @return Returns the currentBanking.
	 */
	public double getCurrentBanking()
	{
		return currentBanking;
	}
	/**
	 * @param currentBanking The currentBanking to set.
	 */
	public void setCurrentBanking(double currentBanking)
	{
		this.currentBanking = currentBanking;
	}
	/**
	 * @return Returns the currentX.
	 */
	public double getCurrentX()
	{
		return currentX;
	}
	/**
	 * @param currentX The currentX to set.
	 */
	public void setCurrentX(double currentX)
	{
		this.currentX = currentX;
	}
	/**
	 * @return Returns the currentY.
	 */
	public double getCurrentY()
	{
		return currentY;
	}
	/**
	 * @param currentY The currentY to set.
	 */
	public void setCurrentY(double currentY)
	{
		this.currentY = currentY;
	}
	/**
	 * @return Returns the currentZ.
	 */
	public double getCurrentZ()
	{
		return currentZ;
	}
	/**
	 * @param currentZ The currentZ to set.
	 */
	public void setCurrentZ(double currentZ)
	{
		this.currentZ = currentZ;
	}
	/**
	 * @return Returns the showArrows.
	 */
	public double getShowArrows()
	{
		return showArrows;
	}
	/**
	 * @param showArrows The showArrows to set.
	 */
	public void setShowArrows(double showArrows)
	{
		this.showArrows = showArrows;
	}
	/**
	 * @return Returns the trackStartDist.
	 */
	public double getTrackStartDist()
	{
		return trackStartDist;
	}
	/**
	 * @param trackStartDist The trackStartDist to set.
	 */
	public void setTrackStartDist(double trackStartDist)
	{
		this.trackStartDist = trackStartDist;
	}
 
    /**
     * @return Returns the imgOffset.
     */
	/** @return the height bands in the stepped elevation map (trackgen -H), 0 for trackgen's default */
	public int getElevationHeightSteps()
	{
		return elevationHeightSteps;
	}

	/** @param elevationHeightSteps the height bands in the stepped elevation map, 0 for trackgen's default */
	public void setElevationHeightSteps(int elevationHeightSteps)
	{
		this.elevationHeightSteps = elevationHeightSteps;
	}

	/** @return whether the background image is shown */
	public boolean isShowBackground()
	{
		return showBackground;
	}

	/** @param showBackground whether the background image is shown */
	public void setShowBackground(boolean showBackground)
	{
		this.showBackground = showBackground;
	}

	/** @return whether the track is drawn as its road only while the background image is shown */
	public boolean isRoadOnly()
	{
		return roadOnly;
	}

	/** @param roadOnly whether the track is drawn as its road only while the background image is shown */
	public void setRoadOnly(boolean roadOnly)
	{
		this.roadOnly = roadOnly;
	}

	/** @return the picture the background image was aligned from: its name in the track's folder, or its whole path */
	public String getAlignImage()
	{
		return alignImage;
	}

	/** @param alignImage the picture the background image was aligned from */
	public void setAlignImage(String alignImage)
	{
		this.alignImage = alignImage == null ? "" : alignImage;
	}

	/**
	 * @return the matching points of the alignment, "ix iy tx ty" a pair, the pairs
	 *         split by ';': the picture's pixels (y down), then the track's m ("- -"
	 *         for an end not yet picked)
	 */
	public String getAlignPoints()
	{
		return alignPoints;
	}

	/** @param alignPoints the matching points of the alignment */
	public void setAlignPoints(String alignPoints)
	{
		this.alignPoints = alignPoints == null ? "" : alignPoints;
	}

	/** @return how far out from the border's edge barriers from OpenStreetMap are looked for, m */
	public double getBarrierDistance()
	{
		return barrierDistance;
	}

	/** @param barrierDistance how far out from the border's edge barriers from OpenStreetMap are looked for, m */
	public void setBarrierDistance(double barrierDistance)
	{
		this.barrierDistance = barrierDistance > 0 ? barrierDistance : 80;
	}

	/**
	 * @return the elevation source the track's heights were imported from
	 *         (ElevationSource.name), or null when not known: the barrier dialog's
	 *         side heights come from it too (CSR, experimental)
	 */
	public String getElevationSource()
	{
		return elevationSource;
	}

	public void setElevationSource(String elevationSource)
	{
		this.elevationSource = elevationSource;
	}

	/** @return whether trackgen makes the start bridge */
	public boolean isStartBridge()
	{
		return startBridge;
	}

	/** @param startBridge whether trackgen makes the start bridge */
	public void setStartBridge(boolean startBridge)
	{
		this.startBridge = startBridge;
	}

    public EditorPoint getImgOffset()
    {
        return imgOffset;
    }
    /**
     * @param imgOffset The imgOffset to set.
     */
    public void setImgOffset(EditorPoint imgOffset)
    {
        this.imgOffset = imgOffset;
    }
    /**
     * @return Returns the curveNameCount.
     */
    public int getCurveNameCount()
    {
        return curveNameCount;
    }
    /**
     * @param curveNameCount The curveNameCount to set.
     */
    public void setCurveNameCount(int curveNameCount)
    {
        this.curveNameCount = curveNameCount;
    }
    /**
     * @return Returns the straightNameCount.
     */
    public int getStraightNameCount()
    {
        return straightNameCount;
    }
    /**
     * @param straightNameCount The straightNameCount to set.
     */
    public void setStraightNameCount(int straightNameCount)
    {
        this.straightNameCount = straightNameCount;
    }
}
