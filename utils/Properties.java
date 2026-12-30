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
 * The open project's settings: the background image, the views, the import
 * options and how the track was made. EditorFrame saves them in the project
 * file (.prj.xml) with XMLEncoder, which writes every property with a getter
 * and a setter that isn't at its default, and ProjectFile reads them back. The
 * one in use is getInstance: opening a project or importing a track puts a new
 * instance in place.
 * <p>
 * A few properties are the editor's working values, not settings, but are
 * saved all the same: where the next segment starts while the segments' shapes
 * are worked out (getCurrentX, getCurrentY, getCurrentA).
 *
 * @author babis
 */
public  class Properties
{
	private static Properties	instance				= new Properties();
	// shared by every instance: opening a project or importing a track puts a
	// new instance in place, and the views have to hear about its changes too
	private static volatile Vector<ActionListener>	propertiesListeners	= new Vector<ActionListener>();
	public final String			title					= "trackeditor";
	public final String			version					= "1.9.5";
	private String				path;

	private double				imageScale				= 1;
	private String				image					= "";
	private EditorPoint			imgOffset				= new EditorPoint();
	// whether trackgen makes the start bridge (Speed Dreams and CSR can leave it out, -nb)
	private boolean				startBridge				= true;
	// which parts of the track are drawn while the background image is shown
	// (Properties > Image): the road, the borders (curbs), the sides and the barriers
	private boolean				showRoad				= true;
	private boolean				showCurbs				= true;
	private boolean				showSides				= true;
	private boolean				showBarriers			= true;
	/** the picture the background was aligned from, and its matching points */
	private String				alignImage				= "";
	private String				alignPoints				= "";
	/** how far out from the border's edge barriers from OpenStreetMap are looked for, m (OsmFeaturesDialog) */
	private double				barrierDistance			= 80;
	// the barrier import's options (OsmFeaturesDialog), each null when not set: the dialog's default
	private Boolean			barrierWalls	= null;
	private Boolean			barrierFences	= null;
	private Boolean			barrierGuardRailFence	= null;
	private Boolean			barrierGaps	= null;
	private Boolean			barrierEnds	= null;
	private Boolean			barrierSideWidths	= null;
	private Boolean			barrierSideHeights	= null;
	private Boolean			barrierSplitHeights	= null;
	private Boolean			barrierTrackWidths	= null;
	private Boolean			barrierCurbs	= null;
	private Boolean			barrierSideSurfaces	= null;
	private Boolean			barrierRunoffs	= null;
	private Boolean			barrierMarshalPosts	= null;
	private Boolean			barrierBuildings	= null;
	private Boolean			barrierTrees		= null;
	private double			forestSpacing		= Double.NaN;
	/** how far apart a wood's trees are, by default, m (see utils.geo.Trees.fillWoods): about a hundred a hectare.
	 *  Kept here, not in Trees, so the track checker, which reads Properties, needs none of Trees' imagery code */
	public static final double	DEFAULT_FOREST_SPACING	= 10;
	/** the closest a wood's trees can be, m: closer, there'd be too many */
	public static final double	CLOSEST_FOREST_SPACING	= 4;
	/** the background image's position and scale can't be changed (see isImageLocked) */
	private boolean			imageLocked			= false;
	/** the barrier import's "m off the ground" the sides' edges may be before a segment is split, m; NaN when not set */
	private double				barrierSplitOff	= Double.NaN;
	/**
	 * the barrier import's walls at the road's level: whether (null when not set), how
	 * near the road a wall is, m, and how far the ground there may be off the road's
	 * level, m (NaN when not set)
	 */
	private Boolean				barrierWallLevel		= null;
	private double				barrierWallLevelNear	= Double.NaN;
	private double				barrierWallLevelOff		= Double.NaN;
	private Boolean				barrierInner			= null;
	private double				barrierInnerGap			= Double.NaN;
	private double				tightTurnBlend			= Double.NaN;
	/** the elevation source the track's heights were imported from (ElevationSource.name), or null when not known */
	private String				elevationSource			= null;
	/** how the track was imported from OpenStreetMap: the import's settings, a line each (OsmImportDialog.importSettings); null when it wasn't */
	private String				osmImport				= null;
	/** the game the track was last saved for (utils.GameType's name), or null when not known (a project from before) */
	private String				gameType				= null;
	/** whether CSR's experimental preference (variable-width borders) was on when the track was last saved, or null when not known */
	private Boolean				variableBorderWidth		= null;
	/** the edits made after an OpenStreetMap import that can't be made again from what's kept, a line each; null for none */
	private String				editedAfterImport		= null;
	/** the track file's version when it was last saved (Header.getVersion), or null when not known */
	private Integer				trackVersion			= null;
	/** the editor the track was last saved with and its build (EditorJar.editor), or null when not known */
	private String				editorJarCreated		= null;
	private String				zippedCorners			= null;
	private Double				zippedTolerance			= null;
	// whether the background image is shown (the Show background button)
	private boolean				showBackground			= true;
	// trackgen -H: height bands in the stepped elevation map (-E 4, -E 0); 0 is trackgen's default
	private int					elevationHeightSteps	= 0;
	private double				initx;
	// the track view: its zoom (0 when not saved) and the point at its center
	private double				viewZoom				= 0;
	private double				viewCenterX				= 0;
	private double				viewCenterY				= 0;
	// the track's Georeference, where its file doesn't keep one (see
	// TrackContext.keepsGeoreference): NaN when not set
	private double				geoLatitude				= Double.NaN;
	private double				geoLongitude			= Double.NaN;
	private double				geoAltitude				= Double.NaN;
	private double				geoHeading				= Double.NaN;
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

	/** A project with every setting at its default */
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
	 * @return whether the background image's position and scale are locked: it can't
	 *         be dragged in the 2D view, nor its scale and offset changed in Properties
	 *         &gt; Image (Get Background Image locks the image it places)
	 */
	public boolean isImageLocked()
	{
		return imageLocked;
	}

	public void setImageLocked(boolean imageLocked)
	{
		this.imageLocked = imageLocked;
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

	/** @return the track's Georeference latitude, kept here where its file doesn't keep one; NaN for none */
	public double getGeoLatitude()
	{
		return geoLatitude;
	}

	public void setGeoLatitude(double geoLatitude)
	{
		this.geoLatitude = geoLatitude;
	}

	/** @return the track's Georeference longitude, kept here where its file doesn't keep one; NaN for none */
	public double getGeoLongitude()
	{
		return geoLongitude;
	}

	public void setGeoLongitude(double geoLongitude)
	{
		this.geoLongitude = geoLongitude;
	}

	/** @return the track's Georeference altitude, kept here where its file doesn't keep one; NaN for none */
	public double getGeoAltitude()
	{
		return geoAltitude;
	}

	public void setGeoAltitude(double geoAltitude)
	{
		this.geoAltitude = geoAltitude;
	}

	/** @return the track's Georeference heading, kept here where its file doesn't keep one; NaN for none */
	public double getGeoHeading()
	{
		return geoHeading;
	}

	public void setGeoHeading(double geoHeading)
	{
		this.geoHeading = geoHeading;
	}

	/** @return the track's Georeference as kept here, or null when none is */
	public utils.circuit.Georeference getGeoreference()
	{
		utils.circuit.Georeference g = new utils.circuit.Georeference();
		g.setLatitude(geoLatitude);
		g.setLongitude(geoLongitude);
		g.setAltitude(geoAltitude);
		g.setHeading(geoHeading);
		return g.isEmpty() ? null : g;
	}

	/**
	 * Keeps the track's Georeference here.
	 *
	 * @param g the Georeference, or null for none
	 */
	public void storeGeoreference(utils.circuit.Georeference g)
	{
		geoLatitude = g == null ? Double.NaN : g.getLatitude();
		geoLongitude = g == null ? Double.NaN : g.getLongitude();
		geoAltitude = g == null ? Double.NaN : g.getAltitude();
		geoHeading = g == null ? Double.NaN : g.getHeading();
	}

	/** @return the track view's zoom when the project was saved, 0 when it wasn't */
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

	/**
	 * @return whether only the road is drawn while the background image is shown:
	 *         the road shown and the curbs, sides and barriers not. Kept for the
	 *         projects saved with the Road Only setting (and the Align dialog's)
	 */
	public boolean isRoadOnly()
	{
		return showRoad && !showCurbs && !showSides && !showBarriers;
	}

	/** @param roadOnly true to draw only the road while the background image is shown, false to draw all of the track */
	public void setRoadOnly(boolean roadOnly)
	{
		showRoad = true;
		showCurbs = showSides = showBarriers = !roadOnly;
	}

	/** @return whether the road is drawn while the background image is shown */
	public boolean isShowRoad()
	{
		return showRoad;
	}

	public void setShowRoad(boolean showRoad)
	{
		this.showRoad = showRoad;
	}

	/** @return whether the borders (curbs) are drawn while the background image is shown */
	public boolean isShowCurbs()
	{
		return showCurbs;
	}

	public void setShowCurbs(boolean showCurbs)
	{
		this.showCurbs = showCurbs;
	}

	/** @return whether the sides are drawn while the background image is shown */
	public boolean isShowSides()
	{
		return showSides;
	}

	public void setShowSides(boolean showSides)
	{
		this.showSides = showSides;
	}

	/** @return whether the barriers are drawn while the background image is shown */
	public boolean isShowBarriers()
	{
		return showBarriers;
	}

	public void setShowBarriers(boolean showBarriers)
	{
		this.showBarriers = showBarriers;
	}

	/** @return the parts of a segment drawn while the background image is shown, Segment.DRAW_ROAD and the rest */
	public int getShownParts()
	{
		return (showRoad ? utils.circuit.Segment.DRAW_ROAD : 0) | (showCurbs ? utils.circuit.Segment.DRAW_CURBS : 0)
			| (showSides ? utils.circuit.Segment.DRAW_SIDES : 0) | (showBarriers ? utils.circuit.Segment.DRAW_BARRIERS : 0);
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

	/** @return the barrier import's option: walls, guard rails and tyre walls; null when not set */
	public Boolean getBarrierWalls()
	{
		return barrierWalls;
	}

	/** @param barrierWalls the barrier import's option: walls, guard rails and tyre walls; null for the dialog's default */
	public void setBarrierWalls(Boolean barrierWalls)
	{
		this.barrierWalls = barrierWalls;
	}

	/** @return the barrier import's option: guard rails have a fence on them; null when not set */
	public Boolean getBarrierGuardRailFence()
	{
		return barrierGuardRailFence;
	}

	/** @param barrierGuardRailFence the barrier import's option: guard rails have a fence on them, built as it; null for the dialog's default */
	public void setBarrierGuardRailFence(Boolean barrierGuardRailFence)
	{
		this.barrierGuardRailFence = barrierGuardRailFence;
	}

	/** @return the barrier import's option: fences; null when not set */
	public Boolean getBarrierFences()
	{
		return barrierFences;
	}

	/** @param barrierFences the barrier import's option: fences; null for the dialog's default */
	public void setBarrierFences(Boolean barrierFences)
	{
		this.barrierFences = barrierFences;
	}

	/** @return the barrier import's option: no barrier where OpenStreetMap has none; null when not set */
	public Boolean getBarrierGaps()
	{
		return barrierGaps;
	}

	/** @param barrierGaps the barrier import's option: no barrier where OpenStreetMap has none; null for the dialog's default */
	public void setBarrierGaps(Boolean barrierGaps)
	{
		this.barrierGaps = barrierGaps;
	}

	/** @return the barrier import's option: side widths from where the barriers are (off: only their types); null when not set */
	public Boolean getBarrierSideWidths()
	{
		return barrierSideWidths;
	}

	/** @param barrierSideWidths the barrier import's option: side widths from where the barriers are; null for the dialog's default */
	public void setBarrierSideWidths(Boolean barrierSideWidths)
	{
		this.barrierSideWidths = barrierSideWidths;
	}

	/** @return the barrier import's option: segment ends where barriers end; null when not set */
	public Boolean getBarrierEnds()
	{
		return barrierEnds;
	}

	/** @param barrierEnds the barrier import's option: segment ends where barriers end; null for the dialog's default */
	public void setBarrierEnds(Boolean barrierEnds)
	{
		this.barrierEnds = barrierEnds;
	}

	/** @return the barrier import's option: side heights from the ground at the barriers (CSR, experimental); null when not set */
	public Boolean getBarrierSideHeights()
	{
		return barrierSideHeights;
	}

	/** @param barrierSideHeights the barrier import's option: side heights from the ground at the barriers (CSR, experimental); null for the dialog's default */
	public void setBarrierSideHeights(Boolean barrierSideHeights)
	{
		this.barrierSideHeights = barrierSideHeights;
	}

	/** @return the barrier import's option: split segments where a side's edge is off the ground (CSR, experimental); null when not set */
	public Boolean getBarrierSplitHeights()
	{
		return barrierSplitHeights;
	}

	/** @param barrierSplitHeights the barrier import's option: split segments where a side's edge is off the ground (CSR, experimental); null for the dialog's default */
	public void setBarrierSplitHeights(Boolean barrierSplitHeights)
	{
		this.barrierSplitHeights = barrierSplitHeights;
	}

	/** @return the barrier import's option: track widths from the outline of its surface (CSR, experimental): off once the track's edges are edited by hand; null when not set */
	public Boolean getBarrierTrackWidths()
	{
		return barrierTrackWidths;
	}

	/** @param barrierTrackWidths the barrier import's option: track widths from the outline of its surface (CSR, experimental): off once the track's edges are edited by hand; null for the dialog's default */
	public void setBarrierTrackWidths(Boolean barrierTrackWidths)
	{
		this.barrierTrackWidths = barrierTrackWidths;
	}

	/** @return the barrier import's option: curbs where OpenStreetMap has kerbs; null when not set */
	public Boolean getBarrierCurbs()
	{
		return barrierCurbs;
	}

	/** @param barrierCurbs the barrier import's option: curbs where OpenStreetMap has kerbs; null for the dialog's default */
	public void setBarrierCurbs(Boolean barrierCurbs)
	{
		this.barrierCurbs = barrierCurbs;
	}

	/** @return the barrier import's option: side surfaces from the ground beside the track; null when not set */
	public Boolean getBarrierSideSurfaces()
	{
		return barrierSideSurfaces;
	}

	/** @param barrierSideSurfaces the barrier import's option: side surfaces from the ground beside the track; null for the dialog's default */
	public void setBarrierSideSurfaces(Boolean barrierSideSurfaces)
	{
		this.barrierSideSurfaces = barrierSideSurfaces;
	}

	/** @return the barrier import's option: split segments where paved run-offs start and end (CSR, experimental); null when not set */
	public Boolean getBarrierRunoffs()
	{
		return barrierRunoffs;
	}

	/** @param barrierRunoffs the barrier import's option: split segments where paved run-offs start and end (CSR, experimental); null for the dialog's default */
	public void setBarrierRunoffs(Boolean barrierRunoffs)
	{
		this.barrierRunoffs = barrierRunoffs;
	}

	/** @return the barrier import's option: marshal posts as objects; null when not set */
	public Boolean getBarrierMarshalPosts()
	{
		return barrierMarshalPosts;
	}

	/** @param barrierMarshalPosts the barrier import's option: marshal posts as objects; null for the dialog's default */
	public void setBarrierMarshalPosts(Boolean barrierMarshalPosts)
	{
		this.barrierMarshalPosts = barrierMarshalPosts;
	}

	/** @return the barrier import's option: download OpenStreetMap's buildings too; null when not set */
	public Boolean getBarrierBuildings()
	{
		return barrierBuildings;
	}

	/** @param barrierBuildings the barrier import's option: download OpenStreetMap's buildings too; null for the dialog's default (on) */
	public void setBarrierBuildings(Boolean barrierBuildings)
	{
		this.barrierBuildings = barrierBuildings;
	}

	/** @return the barrier import's option: download OpenStreetMap's trees too; null when not set */
	public Boolean getBarrierTrees()
	{
		return barrierTrees;
	}

	/** @param barrierTrees the barrier import's option: download OpenStreetMap's trees too; null for the dialog's default (on) */
	public void setBarrierTrees(Boolean barrierTrees)
	{
		this.barrierTrees = barrierTrees;
	}

	/** @return how far apart the trees in OpenStreetMap's woods are (see utils.geo.Trees.fillWoods), m; NaN when not set */
	public double getForestSpacing()
	{
		return forestSpacing;
	}

	/** @param forestSpacing how far apart the trees in OpenStreetMap's woods are, m; NaN (or 0) for the default */
	public void setForestSpacing(double forestSpacing)
	{
		this.forestSpacing = forestSpacing > 0 ? forestSpacing : Double.NaN;
	}

	/** @return how far apart the woods' trees are: the project's, else the default, m */
	public double forestSpacingOrDefault()
	{
		return Double.isNaN(forestSpacing) ? DEFAULT_FOREST_SPACING : Math.max(CLOSEST_FOREST_SPACING, forestSpacing);
	}

	/** @return how far off the ground a side's edge may be before the barrier import splits its segment, m; NaN when not set */
	public double getBarrierSplitOff()
	{
		return barrierSplitOff;
	}

	/** @param barrierSplitOff how far off the ground a side's edge may be before the barrier import splits its segment, m; NaN for the default */
	public void setBarrierSplitOff(double barrierSplitOff)
	{
		this.barrierSplitOff = barrierSplitOff > 0 ? barrierSplitOff : Double.NaN;
	}

	/** @return the barrier import's option: walls near the road stand at its level (CSR, experimental); null for the dialog's default */
	public Boolean getBarrierWallLevel()
	{
		return barrierWallLevel;
	}

	/** @param barrierWallLevel the barrier import's option: walls near the road stand at its level (CSR, experimental); null for the dialog's default */
	public void setBarrierWallLevel(Boolean barrierWallLevel)
	{
		this.barrierWallLevel = barrierWallLevel;
	}

	/** @return how near the road a wall stands at its level, m; NaN when not set */
	public double getBarrierWallLevelNear()
	{
		return barrierWallLevelNear;
	}

	/** @param barrierWallLevelNear how near the road a wall stands at its level, m; NaN for the default */
	public void setBarrierWallLevelNear(double barrierWallLevelNear)
	{
		this.barrierWallLevelNear = barrierWallLevelNear > 0 ? barrierWallLevelNear : Double.NaN;
	}

	/** @return the barrier import's option: barriers in front of another in the border, the side on to the one behind; null when not set */
	public Boolean getBarrierInner()
	{
		return barrierInner;
	}

	/** @param barrierInner the barrier import's option: barriers in front of another in the border; null for the dialog's default */
	public void setBarrierInner(Boolean barrierInner)
	{
		this.barrierInner = barrierInner;
	}

	/** @return how far behind a barrier the next one out can be for it to be in front of that one, m; NaN when not set */
	public double getBarrierInnerGap()
	{
		return barrierInnerGap;
	}

	/** @param barrierInnerGap how far behind a barrier the next one out can be for it to be in front of that one, m; NaN for the default */
	public void setBarrierInnerGap(double barrierInnerGap)
	{
		this.barrierInnerGap = barrierInnerGap > 0 ? barrierInnerGap : Double.NaN;
	}

	/** @return how far each side of a tight turn the barrier it brings in is blended, m, 0 for a step; NaN when not set */
	public double getTightTurnBlend()
	{
		return tightTurnBlend;
	}

	/** @param tightTurnBlend how far each side of a tight turn the barrier it brings in is blended, m, 0 for a step; NaN for the default */
	public void setTightTurnBlend(double tightTurnBlend)
	{
		this.tightTurnBlend = tightTurnBlend >= 0 ? tightTurnBlend : Double.NaN;
	}

	/** @return how far the ground at a wall near the road may be off its level and still be put at it, m; NaN when not set */
	public double getBarrierWallLevelOff()
	{
		return barrierWallLevelOff;
	}

	/** @param barrierWallLevelOff how far the ground at a wall near the road may be off its level and still be put at it, m; NaN for the default */
	public void setBarrierWallLevelOff(double barrierWallLevelOff)
	{
		this.barrierWallLevelOff = barrierWallLevelOff > 0 ? barrierWallLevelOff : Double.NaN;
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

	/**
	 * @return how the track was imported from OpenStreetMap, so that it's known how
	 *         it was made: when, from which data, and every setting the import used,
	 *         a line each (OsmImportDialog.importSettings); null when it wasn't
	 */
	public String getOsmImport()
	{
		return osmImport;
	}

	public void setOsmImport(String osmImport)
	{
		this.osmImport = osmImport;
	}

	/**
	 * @return the game the track was last saved for (utils.GameType's name), so it's
	 *         known how it was made; null when not known
	 */
	public String getGameType()
	{
		return gameType;
	}

	public void setGameType(String gameType)
	{
		this.gameType = gameType;
	}

	/**
	 * @return whether CSR's experimental preference (variable-width borders) was on
	 *         when the track was last saved, so it's known how it was made; null
	 *         when not known
	 */
	public Boolean getVariableBorderWidth()
	{
		return variableBorderWidth;
	}

	public void setVariableBorderWidth(Boolean variableBorderWidth)
	{
		this.variableBorderWidth = variableBorderWidth;
	}

	/** @return the track file's version when it was last saved (Header.getVersion), so it's known how it was made; null when not known */
	public Integer getTrackVersion()
	{
		return trackVersion;
	}

	public void setTrackVersion(Integer trackVersion)
	{
		this.trackVersion = trackVersion;
	}

	/**
	 * @return the editor the track was last saved with and its build stamp
	 *         (EditorJar.editor: its version, sources, when it was built...), which
	 *         build made it; null when not known (a project from before it was kept, or
	 *         before the stamp: then when its jar was made)
	 */
	public String getEditorJarCreated()
	{
		return editorJarCreated;
	}

	public void setEditorJarCreated(String editorJarCreated)
	{
		this.editorJarCreated = editorJarCreated;
	}

	/**
	 * @return Import features' option: how the corners whose sides are zipped are
	 *         fitted when the track is fitted again (TrackFitter.Zipped's name); null
	 *         for the default
	 */
	public String getZippedCorners()
	{
		return zippedCorners;
	}

	public void setZippedCorners(String zippedCorners)
	{
		this.zippedCorners = zippedCorners;
	}

	/** @return Import features' option: how far a zipped corner's edges may be from the data's, m; null for the default */
	public Double getZippedTolerance()
	{
		return zippedTolerance;
	}

	public void setZippedTolerance(Double zippedTolerance)
	{
		this.zippedTolerance = zippedTolerance;
	}

	/**
	 * @return the edits made after the track was imported from OpenStreetMap
	 *         (getOsmImport) that can't be made again from what's kept: edits by hand,
	 *         not Import features (its settings are in the project) or the invisible
	 *         barriers (kept in the source folder); a line each, how many times and
	 *         what (the undo step's description); null for none, or not imported
	 */
	public String getEditedAfterImport()
	{
		return editedAfterImport;
	}

	public void setEditedAfterImport(String editedAfterImport)
	{
		this.editedAfterImport = editedAfterImport;
	}

	/**
	 * Counts an edit made after the import in getEditedAfterImport: a line each kind,
	 * "3 x what", in the order they were first made.
	 *
	 * @param what the edit (its undo step's description)
	 * @param by +1 for one more (made or redone), -1 for one fewer (undone)
	 */
	public void countEditAfterImport(String what, int by)
	{
		java.util.LinkedHashMap<String, Integer> counts = new java.util.LinkedHashMap<String, Integer>();
		if (editedAfterImport != null)
			for (String line : editedAfterImport.split("\n"))
			{
				int x = line.indexOf(" x ");
				try
				{
					if (x > 0)
					{
						counts.put(line.substring(x + 3), Integer.parseInt(line.substring(0, x).trim()));
						continue;
					}
				}
				catch (NumberFormatException e)
				{
					// not counted: kept as it is
				}
				if (!line.trim().isEmpty())
					counts.put(line, 1);
			}
		Integer had = counts.get(what);
		int n = (had == null ? 0 : had) + by;
		if (n > 0)
			counts.put(what, n);
		else
			counts.remove(what);
		StringBuilder b = new StringBuilder();
		for (java.util.Map.Entry<String, Integer> e : counts.entrySet())
			b.append(b.length() == 0 ? "" : "\n").append(e.getValue()).append(" x ").append(e.getKey());
		editedAfterImport = b.length() == 0 ? null : b.toString();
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

    /**
     * @return where the background image's top left corner is, m from the start
     *         of the first segment (Properties &gt; Image: Image Offset X and Y)
     */
    public EditorPoint getImgOffset()
    {
        return imgOffset;
    }
    /**
     * @param imgOffset where the background image's top left corner is, m from
     *        the start of the first segment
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
