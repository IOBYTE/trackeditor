package utils.circuit;

import java.io.IOException;
import java.util.Vector;

public class TerrainGeneration
{
	public static final double 		DEFAULT_TRACK_STEP				= 10;
	public static final double		DEFAULT_BORDER_MARGIN			= 100;
	public static final double		DEFAULT_BORDER_STEP				= 10;
	public static final double		DEFAULT_BORDER_HEIGHT			= 0;
	public static final String		DEFAULT_ORIENTATION				= "clockwise";
	public static final double		DEFAULT_MAXIMUM_ALTITUDE		= Double.NaN;
	public static final double		DEFAULT_MINIMUM_ALTITUDE		= Double.NaN;
	public static final double		DEFAULT_GROUP_SIZE				= 100;
	public static final String		DEFAULT_ELEVATION_MAP			= null;
	public static final String		DEFAULT_RELIEF_FILE				= null;
	public static final String		DEFAULT_RELIEF_BORDER			= "no";
	public static final String		DEFAULT_SURFACE					= "grass";
	public static final int			DEFAULT_RANDOM_SEED				= 1;
	public static final String		DEFAULT_USE_OBJECT_MATERIALS	= "no";
	public static final String		DEFAULT_TILED_FILE				= null;	
	// TORCS trackgen: the defaults it uses for a missing value
	public static final double		DEFAULT_CROSSING_BRIDGE_SOCKET_GAP	= 0.5;
	public static final double		DEFAULT_CROSSING_BRIDGE_THICKNESS	= 1.0;
	// the crossing bridge surfaces: underside, side, socket and floor
	public static final String[]	CROSSING_BRIDGE_SURFACE_KEYS	=
		{"crossing bridge underside surface", "crossing bridge side surface",
		 "crossing bridge socket surface", "crossing bridge floor surface"};
	public static final String[]	CROSSING_BRIDGE_SURFACE_NAMES	= {"Underside", "Side", "Socket", "Floor"};
	public static final String[]	DEFAULT_CROSSING_BRIDGE_SURFACES	=
		{"bridge-underside", "bridge-side", "bridge-socket", "bridge-floor"};
	// what accc needs to make a .acc track from trackgen's .ac files: no game or
	// trackgen reads them (yet), they are kept with the track. The group distances
	// are accc's -d1, -d2 and -d3, the split distance its -S, extended strips its -es.
	public static final String[]	ACC_GROUP_DISTANCE_KEYS			=
		{"acc group 1 distance", "acc group 2 distance", "acc group 3 distance"};
	public static final String		ACC_SPLIT_DISTANCE_KEY			= "acc terrain split distance";
	public static final String		ACC_EXTENDED_STRIPS_KEY			= "acc extended strips";
	// what accc is given when the track doesn't say (nothing is written to the track
	// for them): groups at 300, 500 and 1000 m (accc's -d3 must be the largest, as an
	// object no group's distance reaches is left out of the groups), TERRAIN objects
	// split at 300 m, and strips in the extended format
	public static final double[]	DEFAULT_ACC_GROUP_DISTANCES		= {300, 500, 1000};
	public static final double		DEFAULT_ACC_SPLIT_DISTANCE		= 300;
	public static final String		DEFAULT_ACC_EXTENDED_STRIPS		= "yes";
	// CSR, experimental: how trackgen builds the road's surface (the editor's 3D view
	// builds it so; the track loader and the physics never read them)
	public static final String		ROAD_LANES_KEY					= "road lanes";
	public static final String		STEP_SPACING_KEY				= "step spacing";
	public static final String		MIN_STEP_KEY					= "min step";
	public static final String		TEXTURE_ALONG_KEY				= "texture along";
	/** the road in one lane, between its two edges, as trackgen has always built it */
	public static final int			DEFAULT_ROAD_LANES				= 1;
	/** the most lanes the road is built in (the editor's choices go up to it) */
	public static final int			MAX_ROAD_LANES					= 16;
	/** a curve's points at the same angles on every line, a track step apart on its outside edge */
	public static final String		STEP_SPACING_OUTSIDE			= "outside";
	/** each line between the lanes its own points, a track step apart along it */
	public static final String		STEP_SPACING_EACH_LINE			= "each line";
	public static final String		DEFAULT_STEP_SPACING			= STEP_SPACING_OUTSIDE;
	/** the texture's position along the road from the center line's length */
	public static final String		TEXTURE_ALONG_CENTER_LINE		= "center line";
	/** the texture's position along the road from each line's own length */
	public static final String		TEXTURE_ALONG_EACH_LINE			= "each line";
	public static final String		DEFAULT_TEXTURE_ALONG			= TEXTURE_ALONG_CENTER_LINE;

	private double					trackStep						= Double.NaN;
	private double					borderMargin					= Double.NaN;
	private double					borderStep						= Double.NaN;
	private double					borderHeight					= Double.NaN;
	private String					orientation						= null;
	private double					maximumAltitude					= Double.NaN;
	private double					minimumAltitude					= Double.NaN;
	private double					groupSize						= Double.NaN;
	private String					elevationMap					= null;
	private Reliefs					reliefs							= new Reliefs();
	private String					reliefBorder					= null;
	private String					surface							= null;
	private int						randomSeed						= Integer.MAX_VALUE;
	private String					useObjectMaterials				= null;
	private String					tiledFile						= null;
	private double					terrainTransition				= Double.NaN;
	private String					crossingMode					= null;
	private double					crossingBridgeSocketGap			= Double.NaN;
	private double					crossingBridgeThickness			= Double.NaN;
	private String[]				crossingBridgeSurfaces			= new String[CROSSING_BRIDGE_SURFACE_KEYS.length];
	private double[]				accGroupDistances				= {Double.NaN, Double.NaN, Double.NaN};
	private double					accSplitDistance				= Double.NaN;
	private String					accExtendedStrips				= null;
	private int						roadLanes						= Integer.MAX_VALUE;
	private String					stepSpacing						= null;
	private double					minStep							= Double.NaN;
	private String					textureAlong					= null;
	private Vector<ObjectMap>		objectMaps						= new Vector<ObjectMap>();
	private Vector<GraphicObject>	graphicObjects					= new Vector<GraphicObject>();

	/**
	 * @return Returns the terrainTrackStep.
	 */
	public double getTrackStep()
	{
		return trackStep;
	}
	/**
	 * @param trackStep
	 *            The trackStep to set.
	 */
	public void setTrackStep(double trackStep)
	{
		this.trackStep = trackStep;
	}
	/**
	 * @return Returns the borderMargin.
	 */
	public double getBorderMargin()
	{
		return borderMargin;
	}
	/**
	 * @param borderMargin
	 *            The borderMargin to set.
	 */
	public void setBorderMargin(double borderMargin)
	{
		this.borderMargin = borderMargin;
	}
	/**
	 * @return Returns the borderStep.
	 */
	public double getBorderStep()
	{
		return borderStep;
	}
	/**
	 * @param borderStep
	 *            The pitMaxPits to set.
	 */
	public void setBorderStep(double borderStep)
	{
		this.borderStep = borderStep;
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
	}
	/**
	 * @return Returns the orientation.
	 */
	public String getOrientation()
	{
		return orientation;
	}
	/**
	 * @param orientation
	 *            The orientation to set.
	 */
	public void setOrientation(String orientation)
	{
		this.orientation = orientation;
	}
	/**
	 * @return Returns the maximumAltitude.
	 */
	public double getMaximumAltitude()
	{
		return maximumAltitude;
	}
	/**
	 * @param maximumAltitude
	 *            The maximumAltitude to set.
	 */
	public void setMaximumAltitude(double maximumAltitude)
	{
		this.maximumAltitude = maximumAltitude;
	}
	/**
	 * @return Returns the minimumAltitude.
	 */
	public double getMinimumAltitude()
	{
		return minimumAltitude;
	}
	/**
	 * @param minimumAltitude
	 *            The minimumAltitude to set.
	 */
	public void setMinimumAltitude(double minimumAltitude)
	{
		this.minimumAltitude = minimumAltitude;
	}
	/**
	 * @return Returns the groupSize.
	 */
	public double getGroupSize()
	{
		return groupSize;
	}
	/**
	 * @param groupSize
	 *            The groupSize to set.
	 */
	public void setGroupSize(double groupSize)
	{
		this.groupSize = groupSize;
	}
	/**
	 * @return Returns the elevationMap.
	 */
	public String getElevationMap()
	{
		return elevationMap;
	}
	/**
	 * @param elevationMap
	 *            The elevationMap to set.
	 */
	public void setElevationMap(String elevationMap)
	{
		this.elevationMap = elevationMap;
	}
	/**
	 * @return Returns the reliefFile.
	 */
	public String getReliefFile()
	{
		return reliefs.getFileName();
	}
	/**
	 * @param reliefFile
	 *            The reliefFile to set.
	 * @return true if an existing file was read, replacing the reliefs
	 */
	public boolean setReliefFile(String reliefFile) throws Exception, IOException
	{
		return this.reliefs.useFile(reliefFile);
	}
	public Reliefs getReliefs()
	{
		return reliefs;
	}
	public void setReliefs(Reliefs reliefs)
	{
		this.reliefs = reliefs;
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

	public Vector<ObjectMap> getObjectMaps()
	{
		return objectMaps;
	}
	public void setObjectMaps(Vector<ObjectMap> objectMaps)
	{
		this.objectMaps = objectMaps;
	}
	public String getReliefBorder()
	{
		return reliefBorder;
	}
	public void setReliefBorder(String reliefBorder)
	{
		this.reliefBorder = reliefBorder;
	}
	
	public int getRandomSeed()
	{
		return randomSeed;
	}
	public void setRandomSeed(int randomSeed)
	{
		this.randomSeed = randomSeed;
	}

	public String getUseObjectMaterials()
	{
		return useObjectMaterials;
	}
	public void setUseObjectMaterials(String useObjectMaterials)
	{
		this.useObjectMaterials = useObjectMaterials;
	}

	public String getTiledFile()
	{
		return tiledFile;
	}
	public void setTiledFile(String tiledFile)
	{
		this.tiledFile = tiledFile;
	}

	public double getTerrainTransition()
	{
		return terrainTransition;
	}
	public void setTerrainTransition(double terrainTransition)
	{
		this.terrainTransition = terrainTransition;
	}

	public String getCrossingMode()
	{
		return crossingMode;
	}
	public void setCrossingMode(String mode)
	{
		crossingMode = mode;
	}

	public double getCrossingBridgeSocketGap()
	{
		return crossingBridgeSocketGap;
	}
	public void setCrossingBridgeSocketGap(double crossingBridgeSocketGap)
	{
		this.crossingBridgeSocketGap = crossingBridgeSocketGap;
	}

	public double getCrossingBridgeThickness()
	{
		return crossingBridgeThickness;
	}
	public void setCrossingBridgeThickness(double crossingBridgeThickness)
	{
		this.crossingBridgeThickness = crossingBridgeThickness;
	}

	/**
	 * @param index the surface's index in CROSSING_BRIDGE_SURFACE_KEYS
	 */
	public String getCrossingBridgeSurface(int index)
	{
		return crossingBridgeSurfaces[index];
	}
	public void setCrossingBridgeSurface(int index, String surface)
	{
		crossingBridgeSurfaces[index] = surface;
	}

	/**
	 * @param index 0, 1 or 2 for accc's -d1, -d2 and -d3
	 */
	public double getAccGroupDistance(int index)
	{
		return accGroupDistances[index];
	}
	public void setAccGroupDistance(int index, double distance)
	{
		accGroupDistances[index] = distance;
	}
	/** @return accc's -d1, -d2 or -d3 (index 0, 1 or 2): the track's, or the default when it has none */
	public double getAccGroupDistanceOrDefault(int index)
	{
		return Double.isNaN(accGroupDistances[index]) ? DEFAULT_ACC_GROUP_DISTANCES[index] : accGroupDistances[index];
	}

	/** @return accc's -S: the distance TERRAIN objects are split at */
	public double getAccSplitDistance()
	{
		return accSplitDistance;
	}
	public void setAccSplitDistance(double accSplitDistance)
	{
		this.accSplitDistance = accSplitDistance;
	}
	/**
	 * @return what's wrong with accc's group distances as it gets them (the track's, or
	 *         the defaults), or null: each must be greater than 0, and each greater than
	 *         the one before (-d1 &lt; -d2 &lt; -d3), as accc puts an object in the first
	 *         group whose distance it's closer than, and leaves out one that's no closer
	 *         than -d3
	 */
	public String getAccGroupDistanceProblem()
	{
		java.util.List<String> problems = new java.util.ArrayList<String>();
		double before = 0;
		for (int i = 0; i < accGroupDistances.length; i++)
		{
			double distance = getAccGroupDistanceOrDefault(i);
			String which = "group " + (i + 1) + " distance " + accNumber(distance) + " m"
				+ (Double.isNaN(accGroupDistances[i]) ? " (the default)" : "");
			if (Double.isInfinite(distance) || !(distance > 0))
			{
				problems.add(which + " must be greater than 0");
				continue;
			}
			if (i > 0 && !(distance > before))
				problems.add(which + " must be greater than group " + i + "'s " + accNumber(before) + " m"
					+ (i == 1 ? ", or group 2 gets nothing" : ": objects " + accNumber(before) + " m or more away are left out of the groups"));
			before = Math.max(before, distance);
		}
		return problems.isEmpty() ? null : String.join("; ", problems);
	}

	/** @return a distance without a needless .0 */
	private static String accNumber(double meters)
	{
		return meters == Math.rint(meters) && Math.abs(meters) < 1e15 ? Long.toString((long) meters) : Double.toString(meters);
	}

	/** @return accc's -S: the track's, or the default when it has none */
	public double getAccSplitDistanceOrDefault()
	{
		return Double.isNaN(accSplitDistance) ? DEFAULT_ACC_SPLIT_DISTANCE : accSplitDistance;
	}

	/** @return "yes" for accc's -es (the extended file format for strips), "no" or null */
	public String getAccExtendedStrips()
	{
		return accExtendedStrips;
	}
	public void setAccExtendedStrips(String accExtendedStrips)
	{
		this.accExtendedStrips = accExtendedStrips;
	}
	/** @return whether accc gets -es: the track's "yes" or "no", or the default when it has neither */
	public boolean getAccExtendedStripsOrDefault()
	{
		return "yes".equals(accExtendedStrips == null ? DEFAULT_ACC_EXTENDED_STRIPS : accExtendedStrips);
	}

	/**
	 * @return the road lanes to suggest for a road at most widest m wide: an even number,
	 *         so the middle is a line between two, of lanes no wider than 3 m
	 */
	public static int suggestedRoadLanes(double widest)
	{
		int lanes = (int) Math.ceil(widest / 3.0);
		return Math.max(2, lanes + lanes % 2);
	}

	/** @return CSR's "road lanes": how many lanes trackgen builds the road in; Integer.MAX_VALUE when not set */
	public int getRoadLanes()
	{
		return roadLanes;
	}

	public void setRoadLanes(int roadLanes)
	{
		this.roadLanes = roadLanes;
	}

	/** @return CSR's "step spacing": STEP_SPACING_OUTSIDE or STEP_SPACING_EACH_LINE; null when not set */
	public String getStepSpacing()
	{
		return stepSpacing;
	}

	public void setStepSpacing(String stepSpacing)
	{
		this.stepSpacing = stepSpacing;
	}

	/** @return CSR's "min step": the closest two points on a line can be, m; NaN when not set */
	public double getMinStep()
	{
		return minStep;
	}

	public void setMinStep(double minStep)
	{
		this.minStep = minStep;
	}

	/** @return CSR's "texture along": TEXTURE_ALONG_CENTER_LINE or TEXTURE_ALONG_EACH_LINE; null when not set */
	public String getTextureAlong()
	{
		return textureAlong;
	}

	public void setTextureAlong(String textureAlong)
	{
		this.textureAlong = textureAlong;
	}

	public Vector<GraphicObject> getGraphicObjects()
	{
		return graphicObjects;
	}
	public void setGraphicObjects(Vector<GraphicObject> graphicObjects)
	{
		this.graphicObjects = graphicObjects;
	}

	public void dump(String indent)
    {
		System.out.println(indent + "TerrainGeneration");
		System.out.println(indent + "  trackStep            : " + trackStep);
		System.out.println(indent + "  borderMargin         : " + borderMargin);
		System.out.println(indent + "  borderStep           : " + borderStep);
		System.out.println(indent + "  borderHeight         : " + borderHeight);
		System.out.println(indent + "  orientation          : " + orientation);
		System.out.println(indent + "  maximumAltitude      : " + maximumAltitude);
		System.out.println(indent + "  minimumAltitude      : " + minimumAltitude);
		System.out.println(indent + "  groupSize            : " + groupSize);
		System.out.println(indent + "  elevationMap         : " + elevationMap);
		reliefs.dump(indent + "  ");
		System.out.println(indent + "  reliefBorder         : " + reliefBorder);
		System.out.println(indent + "  surface              : " + surface);
		System.out.println(indent + "  random seed          : " + randomSeed);
		System.out.println(indent + "  use object materials : " + useObjectMaterials);
		System.out.println(indent + "  tiled file           : " + tiledFile);		
		System.out.println(indent + "  terrain transition   : " + terrainTransition);
		System.out.println(indent + "  bridge socket gap    : " + crossingBridgeSocketGap);
		System.out.println(indent + "  bridge thickness     : " + crossingBridgeThickness);
		for (int i = 0; i < crossingBridgeSurfaces.length; i++)
			System.out.println(indent + "  " + CROSSING_BRIDGE_SURFACE_KEYS[i] + " : " + crossingBridgeSurfaces[i]);
		for (int i = 0; i < accGroupDistances.length; i++)
			System.out.println(indent + "  " + ACC_GROUP_DISTANCE_KEYS[i] + " : " + accGroupDistances[i]);
		System.out.println(indent + "  " + ACC_SPLIT_DISTANCE_KEY + " : " + accSplitDistance);
		System.out.println(indent + "  " + ACC_EXTENDED_STRIPS_KEY + " : " + accExtendedStrips);
		System.out.println(indent + "  " + ROAD_LANES_KEY + " : " + roadLanes);
		System.out.println(indent + "  " + STEP_SPACING_KEY + " : " + stepSpacing);
		System.out.println(indent + "  " + MIN_STEP_KEY + " : " + minStep);
		System.out.println(indent + "  " + TEXTURE_ALONG_KEY + " : " + textureAlong);
		System.out.println(indent + "  objectMaps           : " + objectMaps.size());
		for (int i = 0; i < objectMaps.size(); i++)
		{
			System.out.println(indent + "  objectMaps[" + i + "]");
			objectMaps.get(i).dump(indent + "    ");
		}
		System.out.println(indent + "  graphicObjects       : " + graphicObjects.size());
		for (int i = 0; i < graphicObjects.size(); i++)
		{
			System.out.println(indent + "  graphicObjects[" + i + "]");
			graphicObjects.get(i).dump(indent + "    ");
		}
    }
}
