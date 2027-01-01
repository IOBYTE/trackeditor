/*
 *   EditorFrame.java
 *   Created on 9 ??? 2005
 *
 *    The EditorFrame.java is part of TrackEditor-0.6.0.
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
package gui;

import gui.properties.GraphicObjectProperties;
import gui.properties.PropertiesDialog;
import gui.splash.SplashScreen;
import gui.view.CircuitView;

import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridBagLayout;
import java.awt.Image;
import java.awt.Point;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.beans.ExceptionListener;
import java.beans.XMLEncoder;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.Vector;
import java.util.function.Supplier;
import java.util.prefs.Preferences;

import javax.swing.AbstractAction;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;

import plugin.torcs.XmlWriter;
import utils.CustomFileFilter;
import utils.EditorPoint;
import utils.GameType;
import utils.Project;
import utils.ProjectFile;
import utils.Properties;
import utils.SegmentVector;
import utils.TrackData;
import utils.TrackEditor;
import utils.ac3d.Ac3d;
import utils.ac3d.Ac3dMaterial;
import utils.ac3d.Ac3dObject;
import utils.ac3d.Ac3dSurface;
import utils.circuit.Curve;
import utils.check.ReadNotices;
import utils.check.TrackContext;
import utils.check.Trackgen;
import utils.check.TrackFolders;
import utils.check.TrackLoader;
import utils.circuit.GraphicObject;
import utils.circuit.MainTrack;
import utils.circuit.ObjectMap;
import utils.circuit.Pits;
import utils.circuit.Reliefs;
import utils.circuit.RoadTexture;
import utils.circuit.Segment;
import utils.circuit.Straight;
import utils.circuit.Surface;
import utils.circuit.TerrainGeneration;
import utils.circuit.TrackObject;
import utils.undo.Undo;
import utils.undo.UndoDeleteRelief;
import utils.undo.UndoEditRelief;
import utils.undo.UndoInterface;
import utils.undo.UndoProperties;

/**
 * @author Patrice Espie , Charalampos Alexopoulos
 *
 * TODO To change the template for this generated type comment go to Window -
 * Preferences - Java - Code Style - Code Templates
 */
public final class EditorFrame extends JFrame implements TrackContext
{
	private static final long serialVersionUID = 1L;

	UndoAction					undoAction							= null;
	RedoAction					redoAction							= null;
	DeleteAction				deleteAction						= null;
	ZoomPlusAction				zoomPlusAction						= null;
	ZoomOneAction				zoomOneAction						= null;
	ZoomMinusAction				zoomMinusAction						= null;
	StraightAction				straightAction						= null;
	RightAction					rightAction							= null;
	LeftAction					leftAction							= null;
	NewAction					newAction							= null;
	OpenAction					openAction							= null;
	RecentAction				recentAction						= null;
	SaveAction					saveAction							= null;
	ShowArrowsAction			showArrowsAction					= null;
	ShowBackgroundAction		showBackgroundAction				= null;
	ShowObjectsAction			showObjectsAction					= null;
	private JToggleButton		drawInvisibleButton					= null;
	ShowReliefsAction			showReliefsAction					= null;
	ShowCamerasAction			showCamerasAction					= null;
	MoveAction					moveAction							= null;
	SubdivideAction 			subdivideAction						= null;
	DumpTextAction 				dumpTextAction						= null;
	DumpAC3DAction 				dumpAC3DAction						= null;
	HelpAction					helpAction							= null;
	ImportAction				importAction						= null;
	ExportAction				exportAction						= null;
	ExportACCAction				accAction							= null;
	ExportACCWithRacelineAction	accWithRacelineAction				= null;
	ExportAllAction				allAction							= null;
	ExportAllACCAction			allAccAction						= null;
	ExportAllACCWithRacelineAction	allAccWithRacelineAction		= null;
	ExportAC3Action				ac3Action							= null;
	ExportAC3E0Action			ac3E0Action							= null;
	ExportAC3E1Action			ac3E1Action							= null;
	ExportAC3E2Action			ac3E2Action							= null;
	ExportAC3E3Action			ac3E3Action							= null;
	ExportAC3E4Action			ac3E4Action							= null;
	ExportAC3RacelineAction		ac3RacelineAction					= null;
	PropertiesAction			propertiesAction					= null;
	CalcDeltaAction				calcDeltaAction						= null;
	View3DAction				view3DAction						= null;
	// the 3D view's camera and raceline layer for the open track, after its window
	// closed: null when they are still the ones in the track's project
	private String				view3D								= null;
	// gives the open 3D window's camera and raceline layer
	private Supplier<String>	view3DSource						= null;
	CheckAction					checkAction							= null;
	FinishLineAction			finishLineAction					= null;

	private JPanel				jContentPane						= null;

	public boolean				documentIsModified;

	CircuitView					view;

	// UI
	JMenuBar					mainMenuBar							= new JMenuBar();
	JMenu						menuFile							= new JMenu();
	JMenuItem					itemSaveCircuit						= null;
	private JMenuItem			closeTrackMenuItem					= null;
	JMenuItem					itemCloseCircuit					= new JMenuItem();
	JScrollPane					mainScrollPane						= new JScrollPane();
	GridBagLayout				gridBagLayout1						= new GridBagLayout();
	public JToggleButton		toggleButtonCreateStraightSegment	= null;
	public JToggleButton		toggleButtonCreateLeftSegment		= null;
	public JToggleButton		toggleButtonCreateRightSegment		= null;
	public JToggleButton		toggleButtonDelete					= null;
	public JToggleButton 		toggleButtonSubdivide				= null;
	/** shows OpenStreetMap's barriers as red lines on the 2D view */
	private JToggleButton		toggleButtonOsmBarriers				= null;
	/** the barriers file shown and when it was changed, so another track's (or a new download) is read again */
	private String				osmBarriersShown					= null;
	/** shows OpenStreetMap's buildings (downloaded with the barriers) on the 2D view */
	private JToggleButton		toggleButtonOsmBuildings			= null;
	private JToggleButton		toggleButtonOsmTrees				= null;
	/** what the 2D view's trees are from (the download, its date and the georeference), or null when it shows none */
	private String				osmTreesShown						= null;
	/** the barriers file whose buildings are shown, and when it was changed */
	private String				osmBuildingsShown					= null;
	JButton						undoButton							= null;
	JButton						redoButton							= null;
	JMenu						viewMenu							= new JMenu();
	JMenuItem					menuItemAddBackground				= new JMenuItem();
	JMenuItem					menuItemShoStartPoint				= new JMenuItem();

	private JToolBar			jToolBar							= null;
	private JMenuItem			newMenuItem							= null;
	/** File > Import's Track from OpenStreetMap: for every game (variable widths only with CSR's experimental preference) */
	private JMenuItem			osmTrackMenuItem					= null;
	/** File > Import's Features from OpenStreetMap: for every game, placed by the track's Georeference (see barriersShown) */
	private JMenuItem			featuresMenuItem					= null;
	/** File > Import's Pits from OpenStreetMap: shown and usable as Features from OpenStreetMap is */
	private JMenuItem			pitsMenuItem						= null;
	/** the Pits from OpenStreetMap dialog while it's open (it doesn't block the editor), else null */
	private OsmPitsDialog		osmPitsDialog						= null;
	/** View > Get background image: for every game, placed by the track's Georeference */
	private JMenuItem			getBackgroundMenuItem				= null;
	private JMenuItem			openMenuItem						= null;
	private JMenu				recentFilesMenu						= null;
	private JButton				saveButton							= null;
	private JButton				openButton							= null;
	private JButton				helpButton							= null;
	private JButton				checkButton							= null;
	public JToggleButton		finishLineToggleButton				= null;
	private JButton				propertiesButton					= null;
	private JMenuItem			zoomPlusMenuItem					= null;
	private JMenuItem			zoomMinusMenuItem					= null;
	private JMenuItem			zoomOneMenuItem						= null;
	private JMenu				segmentMenu							= null;
	private JMenu				helpMenu							= null;
	private JMenuItem			aboutMenuItem						= null;
	private JMenuItem			addStraightMenuItem					= null;
	private JMenuItem			addRightMenuItem					= null;
	private JMenuItem			addLeftMenuItem						= null;
	private JMenuItem			moveMenuItem						= null;
	private JMenuItem			deleteMenuItem						= null;
	private JMenuItem 			subdivideMenuItem					= null;
	private JMenuItem 			dumpTextMenuItem					= null;
	private JMenuItem 			dumpAC3DMenuItem					= null;
	private JMenuItem			showArrowsMenuItem					= null;
	private JMenuItem			showBackgroundMenuItem				= null;
	private JMenuItem			showObjectsMenuItem					= null;
	private JMenuItem			showReliefsMenuItem					= null;
	private JMenuItem			view3DMenuItem						= null;
	private JMenuItem			defaultSurfacesItem					= null;
	private JMenuItem			defaultObjectsItem					= null;
	private JToggleButton		moveButton							= null;
	private JToggleButton		showArrowsButton					= null;
	private JToggleButton		showBackgroundButton				= null;
	private JToggleButton		showObjectsButton					= null;
	private JToggleButton		showReliefsButton					= null;
	private JToggleButton		showCamerasButton					= null;
	private JButton				newButton							= null;
	//private DeltaPanel			deltaPanel							= null;

	/**
	 * The splash screen shown at startup
	 */
	private SplashScreen		_splash;
	// the splash stays up at least this long, without holding up the editor
	private static final int	SPLASH_MIN_MS		= 1500;
	private long				splashShownAt;

	private JMenu				editMenu							= null;
	private JMenuItem			undoMenuItem						= null;
	private JMenuItem			redoMenuItem						= null;
	private JMenu				importMenu							= null;
	private JMenuItem			importMenuItem						= null;
	private JMenu				exportMenu							= null;
	private JMenuItem			exportMenuItem						= null;
	private JMenuItem			exportAllMenuItem					= null;
	private JMenuItem			exportAllACCMenuItem				= null;
	private JMenuItem			exportAllACCWithRacelineMenuItem	= null;
	private JMenuItem			exportAC3MenuItem					= null;
	private JMenuItem			exportACCMenuItem					= null;
	private JMenuItem			exportACCWithRacelineMenuItem		= null;
	private JPopupMenu.Separator	accSeparator					= new JPopupMenu.Separator();
	private JMenuItem			exportAC3E0MenuItem					= null;
	private JMenuItem			exportAC3E1MenuItem					= null;
	private JMenuItem			exportAC3E2MenuItem					= null;
	private JMenuItem			exportAC3E3MenuItem					= null;
	private JMenuItem			exportAC3E4MenuItem					= null;
	private JMenuItem			exportAC3RacelineMenuItem			= null;
	// TORCS's map or Speed Dreams' and CSR's outline for the game's track menu
	private final TrackMapAction	trackMapAction						= new TrackMapAction();
	private JMenuItem			propertiesMenuItem					= null;

	private Project				prj;

	private String 				sep									= System.getProperty("file.separator");

	private JButton 			calculateDeltaButton				= null;
	private JButton				view3DButton						= null;

	private Preferences			preferences							= Preferences.userNodeForPackage(EditorFrame.class);
	private List<String>		recentFiles							= new ArrayList<String>();
	private final static String	RECENT_FILES_STRING					= "recent.files.";
	private int					recentFilesMax						= 10;
	private final static String	RECENT_FILES_MAX					= "RecentFilesMax";
	public final static int		RECENT_FILES_LIMIT					= 100;
	private boolean				interactiveFixes					= false;
	private final static String	INTERACTIVE_FIXES					= "InteractiveFixes";
	private boolean				cursorCoordinates					= false;
	private final static String	CURSOR_COORDINATES					= "CursorCoordinates";
	private boolean				cursorNames							= false;
	private final static String	CURSOR_NAMES						= "CursorNames";
	private boolean				colorLegend							= false;
	private final static String	COLOR_LEGEND						= "ColorLegend";
	private boolean				showCenterLine						= false;
	private final static String	SHOW_CENTER_LINE					= "ShowCenterLine";
	private boolean				showRoadEdges						= false;
	/** the View menu's ticks for them, kept in step with them (the menu is made before the preferences are read) */
	private JCheckBoxMenuItem	showCenterLineItem;
	private JCheckBoxMenuItem	showRoadEdgesItem;
	private boolean				colorSegments						= false;
	private JCheckBoxMenuItem	colorSegmentsItem;
	private final static String	COLOR_SEGMENTS						= "ColorSegments";
	private boolean				showMarshalPosts					= false;
	private JCheckBoxMenuItem	showMarshalPostsItem;
	private final static String	SHOW_MARSHAL_POSTS					= "ShowMarshalPosts";
	private boolean				showOsmKerbs						= false;
	private JCheckBoxMenuItem	showOsmKerbsItem;
	private final static String	SHOW_OSM_KERBS						= "ShowOsmKerbs";
	private boolean				showOsmRunoffs						= false;
	private JCheckBoxMenuItem	showOsmRunoffsItem;
	private final static String	SHOW_OSM_RUNOFFS					= "ShowOsmRunoffs";
	private boolean				showOsmSurfaces						= false;
	private JCheckBoxMenuItem	showOsmSurfacesItem;
	private final static String	SHOW_OSM_SURFACES					= "ShowOsmSurfaces";
	private boolean				showOsmPitLanes						= false;
	private JCheckBoxMenuItem	showOsmPitLanesItem;
	private final static String	SHOW_OSM_PIT_LANES					= "ShowOsmPitLanes";
	private boolean				showOsmServiceWays					= false;
	private JCheckBoxMenuItem	showOsmServiceWaysItem;
	private final static String	SHOW_OSM_SERVICE_WAYS				= "ShowOsmServiceWays";
	private boolean				showOsmMarkings						= false;
	private JCheckBoxMenuItem	showOsmMarkingsItem;
	private final static String	SHOW_OSM_MARKINGS					= "ShowOsmMarkings";
	// CSR, experimental: the sides' strips in the 2D view
	/** View > Show OpenStreetMap buildings: the same as the tool bar's button */
	private JCheckBoxMenuItem	showOsmBuildingsItem;
	private JCheckBoxMenuItem	showOsmTreesItem;
	/** View > Show OpenStreetMap barriers: the same as the tool bar's button */
	private JCheckBoxMenuItem	showOsmBarriersItem;
	private JCheckBoxMenuItem	editTrackEdgesItem;
	/** whether the 2D view has handles on the track's edges at the segment ends, to drag (not kept: a mode) */
	private boolean				editTrackEdges						= false;
	private final static String	SHOW_ROAD_EDGES						= "ShowRoadEdges";
	private boolean				showOsmCenterLine					= false;
	private JCheckBoxMenuItem	showOsmCenterLineItem;
	private final static String	SHOW_OSM_CENTER_LINE				= "ShowOsmCenterLine";
	private boolean				showOsmRoadEdges					= false;
	private JCheckBoxMenuItem	showOsmRoadEdgesItem;
	private final static String	SHOW_OSM_ROAD_EDGES					= "ShowOsmRoadEdges";
	private boolean				showOsmVenue						= false;
	private JCheckBoxMenuItem	showOsmVenueItem;
	private final static String	SHOW_OSM_VENUE						= "ShowOsmVenue";
	private boolean				showOsmSlopes						= false;
	private JCheckBoxMenuItem	showOsmSlopesItem;
	private final static String	SHOW_OSM_SLOPES						= "ShowOsmSlopes";
	/** View > Show OpenStreetMap unknown areas: the areas tagged only area=yes (Barriers.UnknownArea) */
	private boolean				showOsmUnknownAreas					= false;
	private JCheckBoxMenuItem	showOsmUnknownAreasItem;
	private final static String	SHOW_OSM_UNKNOWN_AREAS				= "ShowOsmUnknownAreas";
	private boolean				checkDefaultObjects					= false;
	private final static String	CHECK_DEFAULT_OBJECTS				= "CheckDefaultObjects";
	// Speed Dreams: make acc files with accc like TORCS and CSR, not with trackgen -A
	private boolean				speedDreamsAccWithAccc				= false;
	private final static String	SPEED_DREAMS_ACC_WITH_ACCC			= "SpeedDreamsAccWithAccc";
	// experimental, CSR only: a segment's border can have a start and an end width
	private boolean				variableBorderWidth					= false;
	private final static String	VARIABLE_BORDER_WIDTH				= "VariableBorderWidth";

	private GameType			gameType							= GameType.SPEED_DREAMS;
	private final static String	GAME_TYPE							= "GameType";
	// the preference before there were more than two games: true for CSR
	private final static String	CARS_SPORTS_RACING					= "CarsSportsRacing";

	private TrackData			trackData							= null;
	private Vector<Surface>		defaultSurfaces						= new Vector<Surface>();
	private Vector<TrackObject>	defaultObjects						= new Vector<TrackObject>();
	// each game's data, bin, lib and local directories (null when not set)
	private final java.util.EnumMap<GameType, String[]>	directories	= new java.util.EnumMap<GameType, String[]>(GameType.class);
	public final static int		DATA_DIRECTORY						= 0;
	public final static int		BIN_DIRECTORY						= 1;
	public final static int		LIB_DIRECTORY						= 2;
	// Speed Dreams' local directory, its user settings folder (see GameType.hasLocalTracks)
	public final static int		LOCAL_DIRECTORY						= 3;
	// the preferences, saved for each game as "<game>.DataDirectory" and so on; without
	// the game they are the directories from before each game had its own, still
	// written for the game in use so older editors keep working (all but the local
	// directory, which they didn't have)
	private final static String[]	DIRECTORY_KEYS					= { "DataDirectory", "BinDirectory", "LibDirectory", "LocalDirectory" };

	private DefaultSurfacesDialog	defaultSurfacesDialog			= null;
	private DefaultObjectsDialog	defaultObjectsDialog			= null;

	private String				originalTitle						= null;
	// the project file the title bar shows, or null
	private String				titleProject						= null;

	private boolean				pasteObject							= false;
	private int 				currentObjectMap					= -1;
	private int					currentObjectColor					= 0;
	private boolean				currentObjectGraphic				= false;

	private GraphicObjectProperties	graphicObjectProperties			= null;

	public GraphicObjectProperties getGraphicObjectProperties() {
		return graphicObjectProperties;
	}

	public void setGraphicObjectProperties(GraphicObjectProperties graphicObjectProperties) {
		this.graphicObjectProperties = graphicObjectProperties;
	}

	public boolean isPasteObject() {
		return pasteObject;
	}

	public void setPasteObject(boolean pasteObject) {
		this.pasteObject = pasteObject;
	}

	public boolean isCurrentObjectGraphic() {
		return currentObjectGraphic;
	}

	public void setCurrentObjectGraphic(boolean currentObjectGraphic) {
		this.currentObjectGraphic = currentObjectGraphic;
	}

	public int getCurrentObjectMap() {
		return currentObjectMap;
	}

	public void setCurrentObjectMap(int currentObjectMap) {
		this.currentObjectMap = currentObjectMap;
	}

	public int getCurrentObjectColor() {
		return currentObjectColor;
	}

	public void setCurrentObjectColor(int currentObjectColor) {
		this.currentObjectColor = currentObjectColor;
	}

	public CircuitView getCircuitView() {
		return view;
	}

	/**
	 * Draws the track again in the 2D view as its data is now, its shapes worked out
	 * again: once an undo step has put its segments back (utils.undo.UndoPitGeneration).
	 */
	public void redrawCircuit()
	{
		view.redrawCircuit();
		view.invalidate();
		view.repaint();
	}

	/** a new project's settings, as the New Project dialog sets them (utils.NewProject) */
	public class NewProjectInfo extends utils.NewProject
	{
	}

	public Rectangle2D.Double getBoundingRectangle()
	{
		return view.getBoundingRectangle();
	}

	public TrackData getTrackData()
	{
		return trackData;
	}

	public void setTrackData(TrackData trackData)
	{
		this.trackData = trackData;
	}

	public EditorFrame()
	{
		boolean doSplash = true;
		SplashScreen.setDoSplash(doSplash);
		if (doSplash)
		{
			_splash = SplashScreen.getInstance();
			_splash.setStatus("Initializing gui ...");
			_splash.incProgress(20);
			_splash.setVisible(true);
			splashShownAt = System.currentTimeMillis();
		}

		boolean started = false;
		try
		{
			enableEvents(AWTEvent.WINDOW_EVENT_MASK);
			createActions();
			try
			{
				view = new CircuitView(this);
				splashProgress(20);
				Properties.getInstance().addPropertiesListener(new ActionListener()
				{
					public void actionPerformed(ActionEvent e)
					{
						//view.setBackgroundImage(properties.getImage());
						//documentIsModified = true;

					}
				});
				initialize();
			} catch (Exception e)
			{
				e.printStackTrace();
			}
			started = true;
		}
		finally
		{
			// also when something goes wrong, so the splash doesn't stay up
			closeSplash(started);
		}

		recentFilesMax = readRecentFilesMax();
		utils.geo.Dgt.login = new utils.geo.Dgt.Login()
		{
			public String[] ask(String problem)
			{
				return askDgtAccount(problem);
			}

			public void accepted(String email, String password)
			{
				dgtAccepted(email, password);
			}

			public boolean hasSaved()
			{
				return dgtSaved.saved();
			}
		};
		utils.geo.Imagery.Key.asker = new utils.geo.Imagery.Key.Asker()
		{
			public String ask(utils.geo.Imagery.Key key, String problem)
			{
				return askImageryKey(key, problem);
			}

			public void accepted(utils.geo.Imagery.Key key, String value)
			{
				imageryKeyAccepted(key, value);
			}
		};
		// (an e-mail an earlier version saved in the preferences as it was, not with its password: taken out)
		preferences.remove(DGT_EMAIL);
		interactiveFixes = preferences.getBoolean(INTERACTIVE_FIXES, false);
		cursorCoordinates = preferences.getBoolean(CURSOR_COORDINATES, false);
		cursorNames = preferences.getBoolean(CURSOR_NAMES, false);
		colorLegend = preferences.getBoolean(COLOR_LEGEND, false);
		showCenterLine = preferences.getBoolean(SHOW_CENTER_LINE, false);
		showRoadEdges = preferences.getBoolean(SHOW_ROAD_EDGES, false);
		showOsmCenterLine = preferences.getBoolean(SHOW_OSM_CENTER_LINE, false);
		showOsmRoadEdges = preferences.getBoolean(SHOW_OSM_ROAD_EDGES, false);
		showOsmVenue = preferences.getBoolean(SHOW_OSM_VENUE, false);
		showOsmSlopes = preferences.getBoolean(SHOW_OSM_SLOPES, false);
		showOsmUnknownAreas = preferences.getBoolean(SHOW_OSM_UNKNOWN_AREAS, false);
		colorSegments = preferences.getBoolean(COLOR_SEGMENTS, false);
		showMarshalPosts = preferences.getBoolean(SHOW_MARSHAL_POSTS, false);
		showOsmKerbs = preferences.getBoolean(SHOW_OSM_KERBS, false);
		showOsmRunoffs = preferences.getBoolean(SHOW_OSM_RUNOFFS, false);
		showOsmSurfaces = preferences.getBoolean(SHOW_OSM_SURFACES, false);
		showOsmPitLanes = preferences.getBoolean(SHOW_OSM_PIT_LANES, false);
		showOsmServiceWays = preferences.getBoolean(SHOW_OSM_SERVICE_WAYS, false);
		showOsmMarkings = preferences.getBoolean(SHOW_OSM_MARKINGS, false);
		// the View menu was made before they were read: its ticks as they are
		tick(showCenterLineItem, showCenterLine);
		tick(showRoadEdgesItem, showRoadEdges);
		tick(showOsmCenterLineItem, showOsmCenterLine);
		tick(showOsmRoadEdgesItem, showOsmRoadEdges);
		tick(showOsmVenueItem, showOsmVenue);
		tick(showOsmSlopesItem, showOsmSlopes);
		tick(showOsmUnknownAreasItem, showOsmUnknownAreas);
		tick(colorSegmentsItem, colorSegments);
		tick(showMarshalPostsItem, showMarshalPosts);
		tick(showOsmKerbsItem, showOsmKerbs);
		tick(showOsmRunoffsItem, showOsmRunoffs);
		tick(showOsmSurfacesItem, showOsmSurfaces);
		tick(showOsmPitLanesItem, showOsmPitLanes);
		tick(showOsmServiceWaysItem, showOsmServiceWays);
		tick(showOsmMarkingsItem, showOsmMarkings);
		checkDefaultObjects = preferences.getBoolean(CHECK_DEFAULT_OBJECTS, false);
		speedDreamsAccWithAccc = preferences.getBoolean(SPEED_DREAMS_ACC_WITH_ACCC, false);
		variableBorderWidth = preferences.getBoolean(VARIABLE_BORDER_WIDTH, false);
		// the game type is one preference shared by every way the editor is run
		// (its jar, Eclipse): Speed Dreams until a game type has been chosen
		gameType = readGameType();
		// the menu was made before the preferences were read
		updateExperimentalTools();
		if (originalTitle != null)
			showTitle(titleProject);
		readDirectories();
		if (exportMenu != null)
			updateExportMenu();

		if (getDataDirectory() == null)
		{
			JOptionPane.showMessageDialog(this,
					"A track in the " + gameType.getName() + " data directory's tracks folder finds the\n" +
					"default surfaces, textures and objects there by itself, as the game does.\n" +
					"For tracks anywhere else, you need to specify the data directory.\n" +
					"Make sure you have write permission if you intend to edit or add\n" +
					"tracks in this directory.\n\n" +
					"You may need to specify the bin directory where " +
					gameType.getTrackgen() + " is\n" +
					"located if it is not in your executable path.",
					"First Time Setup",
					JOptionPane.INFORMATION_MESSAGE);
			newPreferencesDialog();
		}

		readDefaultSurfaces();
		readDefaultObjects();

		originalTitle = getTitle();
		showTitle(null);
	}

	/**
	 * Shows the editor's name and version, the game the track is edited for and
	 * the project file in the title bar.
	 *
	 * @param project the project file, or null for none
	 */
	private void showTitle(String project)
	{
		titleProject = project;
		setTitle(originalTitle + " - " + gameType.getName() + (project == null ? "" : " - Project: " + project));
	}

	private void readDefaultSurfaces()
	{
		// read again when the directory or game changes: don't keep the old ones
		defaultSurfaces.clear();
		TrackLoader.readDefaultSurfaces(this, getDataDirectory(), defaultSurfaces, readNotices());
	}

	/** @return where reading a track reports what the user has to know at once: a message box */
	private ReadNotices readNotices()
	{
		return (title, message, error) -> JOptionPane.showMessageDialog(this, message, title,
			error ? JOptionPane.ERROR_MESSAGE : JOptionPane.WARNING_MESSAGE);
	}

	public Vector<Surface> getDefaultSurfaces()
	{
		return defaultSurfaces;
	}

	/**
	 * The surfaces the open track can use: the games look a surface up only in
	 * the track's Surfaces section, so the default ones only when it includes
	 * them (&default-surfaces;), then its own.
	 *
	 * @param fallback the default surfaces' names, for when the game's surfaces
	 *        file wasn't found
	 * @return their names
	 */
	public Vector<String> getUsableSurfaceNames(String[] fallback)
	{
		Vector<String> names = new Vector<String>();
		if (trackData == null)
			return names;
		if (trackData.getHasSurfacesReference())
		{
			if (defaultSurfaces.isEmpty())
			{
				if (fallback != null)
					names.addAll(java.util.Arrays.asList(fallback));
			}
			else
			{
				for (Surface surface : defaultSurfaces)
					names.add(surface.getName());
			}
		}
		for (Surface surface : trackData.getSurfaces())
		{
			String name = surface.getName();
			if (name != null && !names.contains(name))
				names.add(name);
		}
		return names;
	}

	private void readDefaultObjects()
	{
		defaultObjects.clear();
		TrackLoader.readDefaultObjects(this, getDataDirectory(), defaultObjects, readNotices());
	}

	public Vector<TrackObject> getDefaultObjects()
	{
		return defaultObjects;
	}

	/**
	 * Reads each game's directories. When no game has its own yet (the preferences
	 * from before each game had its own), the game in use takes the shared ones;
	 * not otherwise: they're kept up to date for whichever game was in use last,
	 * which can be another game.
	 */
	private void readDirectories()
	{
		boolean perGame = false;
		for (GameType game : GameType.values())
			for (String key : DIRECTORY_KEYS)
				perGame |= preferences.get(game.name() + "." + key, null) != null;
		for (GameType game : GameType.values())
		{
			String[] values = new String[DIRECTORY_KEYS.length];
			boolean any = false;
			for (int i = 0; i < DIRECTORY_KEYS.length; i++)
			{
				values[i] = preferences.get(game.name() + "." + DIRECTORY_KEYS[i], null);
				any |= values[i] != null;
			}
			if (!any && !perGame && game == gameType)
			{
				for (int i = 0; i < DIRECTORY_KEYS.length; i++)
					values[i] = preferences.get(DIRECTORY_KEYS[i], null);
			}
			directories.put(game, values);
		}
	}

	/**
	 * @param kind DATA_DIRECTORY, BIN_DIRECTORY, LIB_DIRECTORY or LOCAL_DIRECTORY
	 * @return the game's directory, or null when not set
	 */
	public String getDirectory(GameType game, int kind)
	{
		return directories.get(game)[kind];
	}

	public void setDirectory(GameType game, int kind, String directory)
	{
		directories.get(game)[kind] = directory;
		putOrRemove(game.name() + "." + DIRECTORY_KEYS[kind], directory);
		if (game == gameType && kind != LOCAL_DIRECTORY)
			putOrRemove(DIRECTORY_KEYS[kind], directory);
	}

	/**
	 * @return the game's local directory, where it keeps the user's settings and
	 *         tracks: the one set in Preferences, or the game's standard one when that
	 *         exists; null for a game without one (see GameType.hasLocalTracks)
	 */
	public String getLocalDirectory()
	{
		return getLocalDirectory(gameType);
	}

	public String getLocalDirectory(GameType game)
	{
		return TrackFolders.localDirectory(game, getDirectory(game, LOCAL_DIRECTORY));
	}

	/**
	 * @return the folders the game in use lists tracks from, as
	 *         <folder>/<category>/<name>/<name>.xml: Speed Dreams' local tracks
	 *         first, then the data directory's (only that for TORCS and CSR). Empty
	 *         when no directory is set.
	 */
	public List<File> getTracksDirectories()
	{
		return TrackFolders.tracksDirectories(getLocalDirectory(gameType), getDataDirectory());
	}

	/** @return the folder file choosers for tracks start in: the first tracks folder there is */
	private File tracksChooserDirectory()
	{
		for (File folder : getTracksDirectories())
		{
			if (folder.isDirectory())
				return folder;
		}
		String data = getDataDirectory();
		return new File((data == null ? System.getProperty("user.dir") : data) + sep + "tracks");
	}

	/**
	 * @return why the game in use won't list the open track where it is, or null:
	 *         games list <tracks folder>/<category>/<name>, taking the category from
	 *         the folder (see getTracksDirectories). Null when no directory is set.
	 */
	public String getTrackPlacementProblem()
	{
		return TrackFolders.placementProblem(gameType, getTracksDirectories(), Properties.getInstance().getPath(), trackData);
	}

	// the installed track folder found for a track path, local and data directory
	private String	installedKey	= null;
	private String	installedFolder	= null;

	/**
	 * @return the installed track of the same category and name as the open track,
	 *         when it is a Speed Dreams track in the local tracks folder and there is
	 *         one, or null. Speed Dreams' graphics look for a track's textures and 3D
	 *         model in its local folder, then in the installed track's.
	 */
	public String getInstalledTrackFolder()
	{
		String local = getLocalDirectory(gameType);
		String data = getDataDirectory();
		String path = Properties.getInstance().getPath();
		if (local == null || data == null || data.isEmpty() || path == null || path.isEmpty())
			return null;
		// asked for each texture: only look again when something changed
		String key = path + "|" + local + "|" + data;
		if (key.equals(installedKey))
			return installedFolder;
		installedKey = key;
		installedFolder = TrackFolders.installedTrackFolder(local, data, path);
		return installedFolder;
	}

	/**
	 * @return the folders the game finds the open track's own textures and 3D model
	 *         in, in the order it looks: the track's folder, then the installed track's
	 *         (see getInstalledTrackFolder), then the other folders given that aren't null
	 */
	public String[] getTrackFolders(String... more)
	{
		return TrackFolders.trackFolders(Properties.getInstance().getPath(), getInstalledTrackFolder(), more);
	}

	/** @return where the track's own files are looked for, for a tool tip: "the track's folder" and so on */
	public String getTrackFoldersWords()
	{
		return getInstalledTrackFolder() == null ? "the track's folder" : "the track's folder, the installed track's folder";
	}

	private void putOrRemove(String key, String value)
	{
		if (value == null)
			preferences.remove(key);
		else
			preferences.put(key, value);
	}

	// the data folder of the open track when it is in a data folder's tracks folder,
	// else null (see TrackFolders.dataDirectoryOf)
	private String	trackDataDirectory	= null;

	/**
	 * @return the data directory the open track uses: like the game, a track in a
	 *         data folder's tracks folder uses that data folder; any other the one
	 *         set in Preferences
	 */
	public String getDataDirectory()
	{
		return trackDataDirectory != null && !otherGamesDataDirectory(trackDataDirectory) ? trackDataDirectory : getDataDirectorySetting();
	}

	/**
	 * @return whether a data folder is another game's, as set in Preferences, and not
	 *         the game in use's: a track opened from there in another game's mode (or
	 *         open when the game changed) leaves the game in use with its own
	 */
	private boolean otherGamesDataDirectory(String folder)
	{
		File f = new File(folder);
		String own = getDataDirectorySetting();
		if (own != null && !own.isEmpty() && TrackFolders.sameFile(f, new File(own)))
			return false;
		for (GameType game : GameType.values())
		{
			String other = game == gameType ? null : getDirectory(game, DATA_DIRECTORY);
			if (other != null && !other.isEmpty() && TrackFolders.sameFile(f, new File(other)))
				return true;
		}
		return false;
	}

	/**
	 * @return the folders a new track (New, or an import) is put in for the game in
	 *         use: its local tracks folder, then its data directory's tracks folder, as
	 *         set in Preferences; not the open track's data folder, which can be another
	 *         game's or another copy of the game's
	 */
	public List<File> getNewTrackDirectories()
	{
		return TrackFolders.tracksDirectories(getLocalDirectory(gameType), getDataDirectorySetting());
	}

	/** @return the data directory set in Preferences for the game in use */
	public String getDataDirectorySetting()
	{
		return getDirectory(gameType, DATA_DIRECTORY);
	}

	/**
	 * Uses the data folder of a track in a data folder's tracks folder (see
	 * getDataDirectory), and reads the default surfaces and objects again when
	 * that changes the data directory.
	 *
	 * @param dataDirectory the track's data folder, null for none
	 */
	private void useTrackDataDirectory(String dataDirectory)
	{
		String old = getDataDirectory();
		trackDataDirectory = dataDirectory;
		if (Objects.equals(old, getDataDirectory()))
			return;
		readDefaultSurfaces();
		readDefaultObjects();
		// an open Default Surfaces or Default Objects window shows the new ones
		if (defaultSurfacesDialog != null)
			defaultSurfacesDialog.refresh();
		if (defaultObjectsDialog != null)
			defaultObjectsDialog.refresh();
	}

	/**
	 * @return the game's trackgen, in the bin directory when one is set. TORCS is
	 * installed with trackgen in its data directory, so it is used from there too.
	 */
	public String getTrackgenPath()
	{
		return Trackgen.path(gameType, getBinDirectory(), getDataDirectory());
	}

	/**
	 * @return trackgen's arguments for where the track is: CSR's and Speed Dreams'
	 *         trackgen read the track from, and write their files into, the game's
	 *         installed data unless given the track's folder (-i and -o), so they're given
	 *         the folder the track is in. They find the relief, object maps and objects
	 *         next to the track file. TORCS trackgen has -i and -o too, but still looks
	 *         for those under its tracks/<category>/<name>, so it isn't given them.
	 */
	public List<String> getTrackgenFolderArgs()
	{
		return Trackgen.folderArgs(gameType, Properties.getInstance().getPath());
	}

	/**
	 * @return the game's accc, found like trackgen (see getTrackgenPath)
	 */
	public String getAcccPath()
	{
		String accc = gameType.getAccc();
		String bin = getBinDirectory();
		if (bin != null && !bin.isEmpty())
			return bin + sep + accc;
		String data = getDataDirectory();
		if (gameType == GameType.TORCS && data != null && !data.isEmpty() &&
			(new File(data, accc).isFile() || new File(data, accc + ".exe").isFile()))
			return data + sep + accc;
		return accc;
	}

	/**
	 * @return the directory trackgen runs in: TORCS trackgen reads the track (and its
	 * other files) from tracks/<category>/<name> and data/ in the directory it runs
	 * in, its data directory; null for the others (they find their data themselves)
	 */
	public File getTrackgenDirectory()
	{
		return Trackgen.directory(gameType, getDataDirectory());
	}

	/**
	 * @return why trackgen can't read this track, or null: TORCS trackgen only reads
	 * tracks/<category>/<name>/<name>.xml in its data directory, and CSR's and Speed
	 * Dreams' only find the default surfaces and objects from their tracks folders
	 * (see Trackgen.problem)
	 */
	public String getTrackgenProblem()
	{
		return Trackgen.problem(gameType, getDataDirectory(), getLocalDirectory(gameType), Properties.getInstance().getPath(), trackData);
	}

	public void setDataDirectory(String dataDirectory)
	{
		setDirectory(gameType, DATA_DIRECTORY, dataDirectory);
	}

	/** @return the bin directory of the game in use */
	public String getBinDirectory()
	{
		return getDirectory(gameType, BIN_DIRECTORY);
	}

	public void setBinDirectory(String binDirectory)
	{
		setDirectory(gameType, BIN_DIRECTORY, binDirectory);
	}

	/** @return the lib directory of the game in use */
	public String getLibDirectory()
	{
		return getDirectory(gameType, LIB_DIRECTORY);
	}

	public void setLibDirectory(String libDirectory)
	{
		setDirectory(gameType, LIB_DIRECTORY, libDirectory);
	}

	public int getRecentFilesMax()
	{
		return recentFilesMax;
	}

	/**
	 * The saved maximum, or 10 if it isn't a number from 0 to RECENT_FILES_LIMIT
	 * (a bad value must not stop the editor from starting).
	 */
	private int readRecentFilesMax()
	{
		try
		{
			int max = Integer.parseInt(preferences.get(RECENT_FILES_MAX, "10").trim());
			if (max >= 0 && max <= RECENT_FILES_LIMIT)
				return max;
		}
		catch (NumberFormatException e)
		{
		}
		return 10;
	}

	public void setRecentFilesMax(int recentFilesMax)
	{
		this.recentFilesMax = Math.max(0, Math.min(RECENT_FILES_LIMIT, recentFilesMax));

		// the menu is made from the list each time it opens
		while (recentFiles.size() > this.recentFilesMax)
		{
			int index = recentFiles.size() - 1;
			recentFiles.remove(index);
			preferences.remove(RECENT_FILES_STRING+index);
		}

		preferences.put(RECENT_FILES_MAX, this.recentFilesMax+"");
	}

	public boolean getInteractiveFixes()
	{
		return interactiveFixes;
	}

	public void setInteractiveFixes(boolean value)
	{
		interactiveFixes = value;

		preferences.putBoolean(INTERACTIVE_FIXES, interactiveFixes);
	}

	public boolean getCursorCoordinates()
	{
		return cursorCoordinates;
	}

	public void setCursorCoordinates(boolean value)
	{
		cursorCoordinates = value;

		preferences.putBoolean(CURSOR_COORDINATES, cursorCoordinates);
	}

	public boolean getCursorNames()
	{
		return cursorNames;
	}

	public void setCursorNames(boolean value)
	{
		cursorNames = value;

		preferences.putBoolean(CURSOR_NAMES, cursorNames);
	}

	/** @return whether the 2D view shows a legend of the colors of what it shows, in its top right corner */
	public boolean getColorLegend()
	{
		return colorLegend;
	}

	public void setColorLegend(boolean value)
	{
		colorLegend = value;

		preferences.putBoolean(COLOR_LEGEND, colorLegend);
	}

	/** @return whether the 2D view draws the track's center line */
	public boolean getShowCenterLine()
	{
		return showCenterLine;
	}

	/** Ticks the menu item as the value is (not firing it), when there's one. */
	private static void tick(JCheckBoxMenuItem item, boolean value)
	{
		if (item != null && item.isSelected() != value)
			item.setSelected(value);
	}

	public void setShowCenterLine(boolean value)
	{
		showCenterLine = value;
		tick(showCenterLineItem, value);

		preferences.putBoolean(SHOW_CENTER_LINE, showCenterLine);
		if (view != null)
			view.repaint();
	}

	/** @return whether the 2D view has handles on the track's edges to drag */
	public boolean getEditTrackEdges()
	{
		return editTrackEdges;
	}

	public void setEditTrackEdges(boolean value)
	{
		editTrackEdges = value;
		tick(editTrackEdgesItem, value);
		if (view != null)
		{
			if (!value)
				view.setCursor(java.awt.Cursor.getDefaultCursor());
			view.repaint();
		}
	}

	/** @return whether the 2D view draws the road's edges the OpenStreetMap import worked out (its edge_heights.csv) */
	public boolean getShowRoadEdges()
	{
		return showRoadEdges;
	}

	public void setShowRoadEdges(boolean value)
	{
		showRoadEdges = value;
		tick(showRoadEdgesItem, value);

		preferences.putBoolean(SHOW_ROAD_EDGES, showRoadEdges);
		if (view != null)
			view.repaint();
	}

	/** @return whether the 2D view draws OpenStreetMap's raceways' center lines as mapped (the import's osm_raceways.json) */
	public boolean getShowOsmCenterLine()
	{
		return showOsmCenterLine;
	}

	public void setShowOsmCenterLine(boolean value)
	{
		showOsmCenterLine = value;
		tick(showOsmCenterLineItem, value);
		preferences.putBoolean(SHOW_OSM_CENTER_LINE, showOsmCenterLine);
		if (view != null)
			view.repaint();
	}

	/** @return whether the 2D view draws OpenStreetMap's outlines of the track's surface as mapped (the import's osm_raceways.json) */
	public boolean getShowOsmRoadEdges()
	{
		return showOsmRoadEdges;
	}

	public void setShowOsmRoadEdges(boolean value)
	{
		showOsmRoadEdges = value;
		tick(showOsmRoadEdgesItem, value);
		preferences.putBoolean(SHOW_OSM_ROAD_EDGES, showOsmRoadEdges);
		if (view != null)
			view.repaint();
	}

	/** @return whether the 2D view draws the outline of OpenStreetMap's venue, the circuit's grounds (Import features' download) */
	public boolean getShowOsmVenue()
	{
		return showOsmVenue;
	}

	public void setShowOsmVenue(boolean value)
	{
		showOsmVenue = value;
		tick(showOsmVenueItem, value);
		preferences.putBoolean(SHOW_OSM_VENUE, showOsmVenue);
		if (view != null)
			view.repaint();
	}

	/** @return whether the 2D view draws OpenStreetMap's embankments and cliffs (Import features' download) */
	public boolean getShowOsmSlopes()
	{
		return showOsmSlopes;
	}

	public void setShowOsmSlopes(boolean value)
	{
		showOsmSlopes = value;
		tick(showOsmSlopesItem, value);
		preferences.putBoolean(SHOW_OSM_SLOPES, showOsmSlopes);
		if (view != null)
			view.repaint();
	}

	/** @return whether the 2D view draws the areas OpenStreetMap tags only area=yes (Import features' download) */
	public boolean getShowOsmUnknownAreas()
	{
		return showOsmUnknownAreas;
	}

	public void setShowOsmUnknownAreas(boolean value)
	{
		showOsmUnknownAreas = value;
		tick(showOsmUnknownAreasItem, value);
		preferences.putBoolean(SHOW_OSM_UNKNOWN_AREAS, showOsmUnknownAreas);
		if (view != null)
			view.repaint();
	}

	/** @return whether the 2D view fills each segment's road with a color of its own */
	public boolean getColorSegments()
	{
		return colorSegments;
	}

	public void setColorSegments(boolean value)
	{
		colorSegments = value;
		tick(colorSegmentsItem, value);
		preferences.putBoolean(COLOR_SEGMENTS, colorSegments);
		if (view != null)
			view.repaint();
	}

	/** @return whether the 2D view draws OpenStreetMap's kerbs' outlines */
	public boolean getShowOsmKerbs()
	{
		return showOsmKerbs;
	}

	public void setShowOsmKerbs(boolean value)
	{
		showOsmKerbs = value;
		tick(showOsmKerbsItem, value);
		preferences.putBoolean(SHOW_OSM_KERBS, showOsmKerbs);
		if (view != null)
			view.repaint();
	}

	/** @return whether the 2D view draws OpenStreetMap's service roads and paths */
	public boolean getShowOsmServiceWays()
	{
		// experimental: drawn only with CSR's experimental preference on
		return showOsmServiceWays && getCsrExperimental();
	}

	public void setShowOsmServiceWays(boolean value)
	{
		showOsmServiceWays = value;
		tick(showOsmServiceWaysItem, value);
		preferences.putBoolean(SHOW_OSM_SERVICE_WAYS, showOsmServiceWays);
		if (view != null)
			view.repaint();
	}

	/** @return whether the 2D view draws OpenStreetMap's markings, the lines painted on the ground */
	public boolean getShowOsmMarkings()
	{
		return showOsmMarkings;
	}


	public void setShowOsmMarkings(boolean value)
	{
		showOsmMarkings = value;
		tick(showOsmMarkingsItem, value);
		preferences.putBoolean(SHOW_OSM_MARKINGS, showOsmMarkings);
		if (view != null)
			view.repaint();
	}

	/** @return whether the 2D view draws OpenStreetMap's pit lanes */
	public boolean getShowOsmPitLanes()
	{
		// experimental: drawn only with CSR's experimental preference on
		return showOsmPitLanes && getCsrExperimental();
	}

	public void setShowOsmPitLanes(boolean value)
	{
		showOsmPitLanes = value;
		tick(showOsmPitLanesItem, value);
		preferences.putBoolean(SHOW_OSM_PIT_LANES, showOsmPitLanes);
		if (view != null)
			view.repaint();
	}

	/** @return whether the 2D view draws OpenStreetMap's areas of ground with a surface */
	public boolean getShowOsmSurfaces()
	{
		// experimental: drawn only with CSR's experimental preference on
		return showOsmSurfaces && getCsrExperimental();
	}

	public void setShowOsmSurfaces(boolean value)
	{
		showOsmSurfaces = value;
		tick(showOsmSurfacesItem, value);
		preferences.putBoolean(SHOW_OSM_SURFACES, showOsmSurfaces);
		if (view != null)
			view.repaint();
	}

	/** @return whether the 2D view draws OpenStreetMap's runoffs' outlines */
	public boolean getShowOsmRunoffs()
	{
		// experimental: drawn only with CSR's experimental preference on
		return showOsmRunoffs && getCsrExperimental();
	}

	public void setShowOsmRunoffs(boolean value)
	{
		showOsmRunoffs = value;
		tick(showOsmRunoffsItem, value);
		preferences.putBoolean(SHOW_OSM_RUNOFFS, showOsmRunoffs);
		if (view != null)
			view.repaint();
	}

	/** @return whether the 2D view draws OpenStreetMap's marshal posts */
	public boolean getShowMarshalPosts()
	{
		return showMarshalPosts;
	}

	public void setShowMarshalPosts(boolean value)
	{
		showMarshalPosts = value;
		tick(showMarshalPostsItem, value);
		preferences.putBoolean(SHOW_MARSHAL_POSTS, showMarshalPosts);
		if (view != null)
			view.repaint();
	}

	public boolean getCheckDefaultObjects()
	{
		return checkDefaultObjects;
	}

	public void setCheckDefaultObjects(boolean value)
	{
		checkDefaultObjects = value;

		preferences.putBoolean(CHECK_DEFAULT_OBJECTS, checkDefaultObjects);
	}

	/** @return whether Speed Dreams acc files are made with accc instead of trackgen -A */
	public boolean getSpeedDreamsAccWithAccc()
	{
		return speedDreamsAccWithAccc;
	}

	public void setSpeedDreamsAccWithAccc(boolean value)
	{
		speedDreamsAccWithAccc = value;

		preferences.putBoolean(SPEED_DREAMS_ACC_WITH_ACCC, speedDreamsAccWithAccc);
	}

	/** @return whether the experimental CSR preference for variable-width borders is on */
	public boolean getVariableBorderWidthPreference()
	{
		return variableBorderWidth;
	}

	public void setVariableBorderWidthPreference(boolean value)
	{
		variableBorderWidth = value;

		preferences.putBoolean(VARIABLE_BORDER_WIDTH, variableBorderWidth);
		updateExperimentalTools();
	}

	/**
	 * Shows the OpenStreetMap tools, for every game (their experimental parts, such
	 * as variable widths and side heights, only for CSR with the experimental
	 * preference on), and the experimental tools only with it: Edit > Edit track
	 * edges, and View's OpenStreetMap run-offs, surface areas, pit lanes and roads,
	 * and service roads and paths. The OpenStreetMap tools are usable where the
	 * track has a Georeference to place things by.
	 */
	private void updateExperimentalTools()
	{
		// Track from OpenStreetMap is there for every game: its tracks have one width
		// all round unless CSR's experimental preference is on
		if (osmTrackMenuItem != null)
		{
			osmTrackMenuItem.setVisible(true);
			osmTrackMenuItem.setToolTipText("<html>A circuit's center line from OpenStreetMap's raceway, with no file: the start where you click it, "
				+ "and the heights and barriers too if you like.<br>"
				+ (getCsrExperimental() ? "Its widths where OpenStreetMap has them (a version 4 track); else one width all round.</html>"
					: "One width all round: the width most of it has.</html>"));
		}
		// experimental: the track's widths change along it only with variable widths
		boolean variable = getVariableTrackWidth();
		if (editTrackEdgesItem != null)
			editTrackEdgesItem.setVisible(variable);
		// experimental: OpenStreetMap's run-offs, surface areas, pit lanes and roads,
		// and service roads and paths (their settings are kept, for when it's on again)
		boolean experimental = getCsrExperimental();
		for (javax.swing.JMenuItem item : new javax.swing.JMenuItem[] { showOsmRunoffsItem, showOsmSurfacesItem, showOsmPitLanesItem,
			showOsmServiceWaysItem })
			if (item != null)
				item.setVisible(experimental);
		if (!variable && editTrackEdges)
			setEditTrackEdges(false);
		// shown where the track's file keeps a Georeference, and usable when the open
		// track has one they can place things by
		boolean placed = placed();
		if (featuresMenuItem != null)
		{
			featuresMenuItem.setVisible(barriersShown());
			placedOnly(featuresMenuItem, placed);
		}
		if (pitsMenuItem != null)
		{
			pitsMenuItem.setVisible(barriersShown());
			placedOnly(pitsMenuItem, placed);
		}
		// placed by the Georeference too
		if (getBackgroundMenuItem != null)
		{
			getBackgroundMenuItem.setVisible(hasGeoreference());
			placedOnly(getBackgroundMenuItem, placed);
		}
		if (toggleButtonOsmBarriers != null)
		{
			placedOnly(toggleButtonOsmBarriers, placed);
			if ((!barriersShown() || !placed) && toggleButtonOsmBarriers.isSelected())
			{
				// the 2D view stops drawing them, as clicking it off does
				toggleButtonOsmBarriers.setSelected(false);
				osmBarriersShown = null;
				if (view != null)
					view.setOsmBarriers(null);
			}
			show(toggleButtonOsmBarriers, barriersShown());
		}
		if (showOsmBarriersItem != null)
		{
			showOsmBarriersItem.setVisible(barriersShown());
			showOsmBarriersItem.setEnabled(placed);
			tick(showOsmBarriersItem, toggleButtonOsmBarriers != null && toggleButtonOsmBarriers.isSelected());
		}
		if (toggleButtonOsmBuildings != null)
		{
			placedOnly(toggleButtonOsmBuildings, placed);
			if ((!barriersShown() || !placed) && toggleButtonOsmBuildings.isSelected())
			{
				toggleButtonOsmBuildings.setSelected(false);
				osmBuildingsShown = null;
				if (view != null)
					view.setOsmBuildings(null);
			}
			show(toggleButtonOsmBuildings, barriersShown());
		}
		if (showOsmBuildingsItem != null)
		{
			showOsmBuildingsItem.setVisible(barriersShown());
			showOsmBuildingsItem.setEnabled(placed);
			tick(showOsmBuildingsItem, toggleButtonOsmBuildings != null && toggleButtonOsmBuildings.isSelected());
		}
		if (toggleButtonOsmTrees != null)
		{
			placedOnly(toggleButtonOsmTrees, placed);
			if ((!barriersShown() || !placed) && toggleButtonOsmTrees.isSelected())
			{
				toggleButtonOsmTrees.setSelected(false);
				osmTreesShown = null;
				if (view != null)
					view.setOsmTrees(null);
			}
			show(toggleButtonOsmTrees, barriersShown());
		}
		if (showOsmTreesItem != null)
		{
			showOsmTreesItem.setVisible(barriersShown());
			showOsmTreesItem.setEnabled(placed);
			tick(showOsmTreesItem, toggleButtonOsmTrees != null && toggleButtonOsmTrees.isSelected());
		}

	}

	/**
	 * Shows or hides a tool bar button, the tool bar closing up without it; laid out
	 * again only when it changes, as this is done on each redraw.
	 */
	private static void show(javax.swing.JComponent button, boolean shown)
	{
		if (button.isVisible() == shown)
			return;
		button.setVisible(shown);
		if (button.getParent() != null)
			button.getParent().revalidate();
	}

	/**
	 * @return whether File > Import's Features from OpenStreetMap and the Show
	 *         OpenStreetMap barriers button are shown: for every game, as every
	 *         track keeps the Georeference it places the barriers by (in its file, or
	 *         else in its project file)
	 */
	boolean barriersShown()
	{
		return hasGeoreference();
	}

	/** @return whether the open track has a Georeference to place things by: its latitude, longitude and heading */
	private boolean placed()
	{
		return trackData != null && BackgroundImageDialog.problem(this) == null;
	}

	/** the tooltip a Georeference item has when it can be used */
	private static final String	PLACED_TIP	= "placedTip";

	/**
	 * Greys out an item that places things by the track's Georeference when the track
	 * has none (or one without its latitude, longitude or heading), its tooltip saying
	 * where to set it.
	 */
	private void placedOnly(javax.swing.JComponent item, boolean placed)
	{
		String tip = (String) item.getClientProperty(PLACED_TIP);
		if (tip == null)
		{
			tip = item.getToolTipText() == null ? "" : item.getToolTipText();
			item.putClientProperty(PLACED_TIP, tip);
		}
		item.setEnabled(placed);
		String body = tip.replaceFirst("^<html>", "").replaceFirst("</html>$", "");
		String now = placed ? tip
			: "<html>" + body + (body.isEmpty() ? "" : "<br>") + "<i>" + (trackData == null || trackData.getSegments().isEmpty() ? "There's no track."
				: "The track has no place on the earth: set its latitude, longitude and heading in Properties &gt; Georeference.") + "</i></html>";
		// only when it changes: this is done on each redraw
		if (!now.equals(item.getToolTipText()))
			item.setToolTipText(now);
	}

	/**
	 * @return whether acc files are made with accc from trackgen's ac files: always for
	 *         TORCS and CSR, whose trackgen can't make them, and for Speed Dreams when
	 *         the preference says so
	 */
	public boolean makesAccWithAccc()
	{
		return !gameType.canExportAcc() || speedDreamsAccWithAccc;
	}

	/** @return true when editing for Cars Sports Racing */
	public boolean getCarsSportsRacing()
	{
		return gameType == GameType.CARS_SPORTS_RACING;
	}

	public GameType getGameType()
	{
		return gameType;
	}

	public void setGameType(GameType value)
	{
		gameType = value;
		if (originalTitle != null)
			showTitle(titleProject);
		updateExperimentalTools();

		// always saved, so a choice that matches this app's default still applies
		// when the editor is run another way
		preferences.put(GAME_TYPE, gameType.name());
		// for editors from before TORCS was added, or before each game had its own directories
		preferences.putBoolean(CARS_SPORTS_RACING, gameType == GameType.CARS_SPORTS_RACING);
		if (!directories.isEmpty())
		{
			for (int i = 0; i < DIRECTORY_KEYS.length; i++)
				putOrRemove(DIRECTORY_KEYS[i], getDirectory(gameType, i));
		}

		if (exportMenu != null)
			updateExportMenu();
	}

	/**
	 * @return the game type preference, or the old CSR one from before TORCS was
	 * added, or this app's default
	 */
	private GameType readGameType()
	{
		String name = preferences.get(GAME_TYPE, null);
		if (name != null)
		{
			try
			{
				return GameType.valueOf(name);
			}
			catch (IllegalArgumentException e)
			{
				// from a newer editor: use the old preference
			}
		}

		return preferences.getBoolean(CARS_SPORTS_RACING, false) ? GameType.CARS_SPORTS_RACING : GameType.SPEED_DREAMS;
	}


	/**
	 * Puts a project file, or a track file that was imported, first in the recent files.
	 * A saved project replaces its imported track file there.
	 */
	private void updateRecentFiles(String filename)
	{
		recentFiles.remove(filename);
		if (filename.endsWith(".prj.xml"))
			recentFiles.remove(filename.substring(0, filename.length() - ".prj.xml".length()) + ".xml");
		recentFiles.add(0, filename);

		if (recentFiles.size() > recentFilesMax)
		{
			recentFiles.remove(recentFiles.size() - 1);
		}
		storeRecentFiles();
	}

	/** Takes a file that's no longer there off the recent files. */
	private void removeRecentFile(String filename)
	{
		if (recentFiles.remove(filename))
			storeRecentFiles();
	}

	/** Keeps the recent files in the preferences */
	private void storeRecentFiles()
	{
		for (int i = 0; i < recentFilesMax; i++)
		{
			if (i < recentFiles.size())
			{
				preferences.put(RECENT_FILES_STRING+i, recentFiles.get(i));
			}
			else
			{
				preferences.remove(RECENT_FILES_STRING+i);
			}
		}
		// the menu is made from the list each time it opens
	}

	/** @return the recent files menu's items, newest first */
	private List<JMenuItem> recentFilesMenuItems()
	{
		List<JMenuItem> items = new ArrayList<JMenuItem>();
		for (String filename : recentFiles)
			items.add(recentFilesMenuItem(filename));
		return items;
	}

	private JMenuItem recentFilesMenuItem(String filename)
	{
		JMenuItem recentFileMenuItem = new JMenuItem(filename);
		recentFileMenuItem.addActionListener(new ActionListener()
		{
			public void actionPerformed(ActionEvent e)
			{
				String name = ((JMenuItem) e.getSource()).getText();
				if (!canClose())
					return;
				// a track that was imported and not saved as a project is imported again
				if (name.endsWith(".prj.xml"))
					openProject(name);
				else
					importTrackFile(name);
			}
		});
		return recentFileMenuItem;
	}

	/**
	 *
	 */
	protected void openProject()
	{
		if (!canClose())
			return;

		Boolean old = UIManager.getBoolean("FileChooser.readOnly");
		UIManager.put("FileChooser.readOnly", Boolean.TRUE);
		JFileChooser fc = new JFileChooser();
		fc.setSelectedFiles(null);
		fc.setSelectedFile(null);
		fc.rescanCurrentDirectory();
		fc.setApproveButtonMnemonic(0);
		fc.setDialogTitle("Project path selection");
		fc.setFileHidingEnabled(false);
		fc.setVisible(true);
		fc.setCurrentDirectory(tracksChooserDirectory());
		CustomFileFilter filter = new CustomFileFilter();
		filter.addValid(".prj.xml");
		filter.setDescription("*.prj.xml");
		fc.setFileFilter(filter);
		int result = fc.showOpenDialog(this);
		UIManager.put("FileChooser.readOnly", old);
		if (result == JFileChooser.APPROVE_OPTION)
		{
			openProject(fc.getSelectedFile().toString());
		}
	}

	private void openProject(String projectFileName)
	{
		// moved or deleted since (a recent file): say so, rather than the reader's bare path
		if (!new File(projectFileName).isFile())
		{
			removeRecentFile(projectFileName);
			JOptionPane.showMessageDialog(this, "The project file doesn't exist:\n" + projectFileName
				+ "\n\nIt has been moved or deleted, so it's taken off the recent files.", "Project Open", JOptionPane.ERROR_MESSAGE);
			return;
		}
		//System.out.println("openProject reading : " + projectFileName);

		// read the project into a local first, so a failed open leaves the
		// current track and its project settings untouched
		Properties properties;
		try
		{
			// checked before it is decoded: a project file could run any code
			properties = ProjectFile.read(new File(projectFileName));

			// update path from project file location
			properties.setPath(projectFileName.substring(0, projectFileName.lastIndexOf(sep)));
		}
		catch (Exception ex)
		{
			JOptionPane.showMessageDialog(this, "Opening project file : " + projectFileName + "\n\n" + ex.getLocalizedMessage(), "Project Open", JOptionPane.ERROR_MESSAGE);
			return;
		}

		// not replaceAll: its pattern is a regular expression
		String trackFileName = projectFileName.endsWith(".prj.xml")
			? projectFileName.substring(0, projectFileName.length() - ".prj.xml".length()) + ".xml"
			: projectFileName;
		File file = new File(trackFileName);
		if (!file.exists())
		{
			JOptionPane.showMessageDialog(this, "File not found : " + trackFileName, "Project Open", JOptionPane.ERROR_MESSAGE);
			return;
		}
		// last saved with another game, or CSR's experimental preference the other
		// way: said before its track is read, as the game reads it, with an offer to
		// change the preferences to the project's (put back if it can't be opened)
		GameType oldGame = gameType;
		boolean oldExperimental = variableBorderWidth;
		String difference = projectSettingsDifference(gameType, variableBorderWidth, properties.getGameType(), properties.getVariableBorderWidth());
		if (difference != null)
		{
			GameType projectGame = GameType.valueOf(properties.getGameType());
			boolean projectExperimental = projectGame == GameType.CARS_SPORTS_RACING && properties.getVariableBorderWidth() != null
				? properties.getVariableBorderWidth() : variableBorderWidth;
			String[] options = { "Change Preferences", "Open As It Is", "Cancel" };
			int choice = JOptionPane.showOptionDialog(this, difference + "\n\nChange the preferences to the project's ("
				+ settingsName(projectGame, projectExperimental) + ")?", "Project Open", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null,
				options, options[0]);
			if (choice != 0 && choice != 1)
				return;
			if (choice == 0)
				useSettings(projectGame, projectExperimental);
		}
		Properties oldProperties = Properties.getInstance();
		Properties.setInstance(properties);
		if (!readFile(file))
		{
			// the current track is still open, so keep its project settings, and the
			// preferences it was open with
			Properties.setInstance(oldProperties);
			if (gameType != oldGame || variableBorderWidth != oldExperimental)
				useSettings(oldGame, oldExperimental);
			return;
		}
		updateRecentFiles(projectFileName);
		showBackgroundImage();
		restoreView();

		showTitle(projectFileName);
	}

	/**
	 * How a project's game and CSR's experimental preference, as it was last saved
	 * with them (storeGame), differ from the editor's, for openProject to say before
	 * its track is read and offer to change the preferences to the project's. The
	 * preference counts only for CSR, so for another game only the game is
	 * compared. A project from before they were kept in it, or with a game this
	 * editor doesn't know, differs in nothing.
	 *
	 * @param game the editor's game
	 * @param experimental the editor's experimental CSR preference
	 * @param projectGame the project's game (as GameType names it), null when it doesn't say
	 * @param projectExperimental the project's experimental CSR preference, null when it doesn't say
	 * @return what differs and what opening it as it is does, or null when nothing differs
	 */
	static String projectSettingsDifference(GameType game, boolean experimental, String projectGame, Boolean projectExperimental)
	{
		GameType saved;
		try
		{
			saved = projectGame == null ? null : GameType.valueOf(projectGame);
		}
		catch (IllegalArgumentException e)
		{
			saved = null;
		}
		if (saved == null)
			return null;
		boolean csr = saved == GameType.CARS_SPORTS_RACING;
		boolean savedExperimental = csr && projectExperimental != null ? projectExperimental : experimental;
		boolean otherGame = saved != game, otherExperimental = csr && savedExperimental != experimental;
		if (!otherGame && !otherExperimental)
			return null;
		StringBuilder b = new StringBuilder("This project was last saved for ").append(settingsName(saved, savedExperimental))
			.append(", and the editor is set for ").append(settingsName(game, experimental)).append('.');
		if (otherGame)
			b.append("\nOpened as it is, its track is read the way ").append(game.getName()).append(" reads it, and saved for it.");
		else if (savedExperimental)
			b.append("\nOpened as it is, CSR's experimental parts aren't used while it's open: the track is built with the Main Track's width all round")
				.append("\n(its file keeps its own widths), the experimental tools are hidden, and saving it keeps its Georeference in the project file.");
		else
			b.append("\nOpened as it is, CSR's experimental options and tools are on for a track made without them, and saving it keeps its")
				.append("\nGeoreference in the track's file.");
		return b.toString();
	}

	/**
	 * A game and CSR's experimental preference as the editor says them, for the
	 * warning when a project was saved with others (projectSettingsDifference).
	 *
	 * @param game a game
	 * @param experimental CSR's experimental preference
	 * @return the game's name, and for CSR whether the experimental preference is on
	 */
	private static String settingsName(GameType game, boolean experimental)
	{
		return game.getName() + (game == GameType.CARS_SPORTS_RACING ? (experimental ? " with the experimental preference on" : " with the experimental preference off")
			: "");
	}

	/**
	 * Sets the game and CSR's experimental preference, as Preferences does when they
	 * change: the game's own directories, then its default surfaces and objects
	 * (an open Default Surfaces or Default Objects window shows them). The open
	 * track isn't read again: openProject reads its track next.
	 *
	 * @param game the game
	 * @param experimental CSR's experimental preference
	 */
	private void useSettings(GameType game, boolean experimental)
	{
		String oldDataDirectory = getDataDirectory();
		setGameType(game);
		setVariableBorderWidthPreference(experimental);
		readDefaultSurfaces();
		readDefaultObjects();
		String dataDirectory = getDataDirectory();
		if (oldDataDirectory == null ? dataDirectory != null : !oldDataDirectory.equals(dataDirectory))
		{
			if (defaultSurfacesDialog != null)
				defaultSurfacesDialog.refresh();
			if (defaultObjectsDialog != null)
				defaultObjectsDialog.refresh();
		}
	}

	/**
	 * Keeps the track view's zoom and center in the project, to show the track the
	 * same way when the project is opened again.
	 */
	private void storeView()
	{
		Properties.getInstance().setView3D(current3DView());
		view3D = null;
		Point2D.Double center = view.getVisibleCenter();
		if (center == null)
			return;
		Properties.getInstance().setViewZoom(view.getZoomFactor());
		Properties.getInstance().setViewCenterX(center.getX());
		Properties.getInstance().setViewCenterY(center.getY());
	}

	/**
	 * Keeps in the project the edits made after an OpenStreetMap import that can't be
	 * made again from what's kept (Properties.getEditedAfterImport): each step added
	 * or redone counts one more of its kind, each undone one fewer. Import features
	 * and the invisible barriers can be made again, so they don't count.
	 */
	private void recordEdit(utils.undo.UndoInterface step, String description, boolean reproducible, int by)
	{
		Properties project = Properties.getInstance();
		if (reproducible || project.getOsmImport() == null)
			return;
		String what = description != null && !description.trim().isEmpty() ? description.trim().replace('\n', ' ')
			: "an edit (" + step.getClass().getSimpleName() + ")";
		project.countEditAfterImport(what, by);
	}

	/**
	 * Keeps the game, CSR's experimental preference, the track file's version and the
	 * editor's build (its jar's creation date) in the project, as the track is saved
	 * with them, so it's known how it was made (opening it doesn't change the
	 * preferences).
	 */
	private void storeGame()
	{
		ProjectFile.storeGame(Properties.getInstance(), gameType, variableBorderWidth, trackData);
	}

	/**
	 * Keeps the track's Georeference in the project where the track's file doesn't
	 * keep it (Speed Dreams, CSR without the experimental preference), and none there
	 * where the file does, so the two can't differ.
	 */
	private void storeGeoreference()
	{
		ProjectFile.storeGeoreference(Properties.getInstance(), this);
	}

	/**
	 * Takes the track's Georeference from its project when its file has none (a game
	 * whose file doesn't keep it, or CSR's experimental preference off when it was
	 * saved).
	 */
	private void takeProjectGeoreference()
	{
		if (trackData == null)
			return;
		utils.circuit.Georeference g = trackData.getGeoreference();
		utils.circuit.Georeference kept = Properties.getInstance().getGeoreference();
		if ((g == null || g.isEmpty()) && kept != null)
			trackData.setGeoreference(kept);
	}

	/**
	 * Keeps the pit generator's settings in the project. Pits without them (not
	 * generated since the project was opened, or undone) leave the project's as
	 * they are.
	 */
	private void storePitGenerator()
	{
		if (trackData == null)
			return;
		Pits.Generator generator = getPits().getGenerator();
		if (generator != null)
			Properties.getInstance().setPitGenerator(generator.copy());
	}

	/**
	 * Shows the track with the zoom and center saved in its project, if it has them.
	 * Once more after the view has its new size, as scrolling is limited to its size.
	 */
	private void restoreView()
	{
		final double zoom = Properties.getInstance().getViewZoom();
		if (!(zoom > 0) || Double.isInfinite(zoom))
		{
			fitView();
			return;
		}
		final Point2D.Double center = new Point2D.Double(Properties.getInstance().getViewCenterX(),
			Properties.getInstance().getViewCenterY());
		view.showAt(zoom, center);
		SwingUtilities.invokeLater(() ->
		{
			mainScrollPane.validate();
			view.showAt(zoom, center);
		});
	}

	/**
	 * Shows all of the track, its terrain border and its reliefs, once the view has
	 * its size for the track.
	 */
	private void fitView()
	{
		SwingUtilities.invokeLater(() ->
		{
			mainScrollPane.validate();
			view.fitToWindow();
			SwingUtilities.invokeLater(() ->
			{
				mainScrollPane.validate();
				view.fitToWindow();
			});
		});
	}

	/**
	 * Writes the track view's zoom and center into the track's project file when they
	 * changed, without saving the track: only the view is changed in the file, so
	 * nothing else that wasn't saved is written. Nothing is written for a track
	 * without a project file.
	 */
	private void saveViewIfChanged()
	{
		if (trackData == null || view == null)
			return;
		Point2D.Double center = view.getVisibleCenter();
		if (center == null)
			return;
		double zoom = view.getZoomFactor();
		Properties properties = Properties.getInstance();
		String view3DNow = current3DView();
		if (Math.abs(zoom - properties.getViewZoom()) < 1e-9 &&
			Math.abs(center.getX() - properties.getViewCenterX()) < 0.01 &&
			Math.abs(center.getY() - properties.getViewCenterY()) < 0.01 &&
			Objects.equals(view3DNow, properties.getView3D()))
			return;

		String path = properties.getPath();
		if (path == null)
			return;
		String trackname = path.substring(path.lastIndexOf(sep) + 1);
		Path target = Paths.get(path, trackname + ".prj.xml").toAbsolutePath();
		if (!Files.isRegularFile(target))
			return;

		Path temp = target.resolveSibling(target.getFileName() + ".tmp");
		try
		{
			Properties project = ProjectFile.read(target.toFile());
			project.setViewZoom(zoom);
			project.setViewCenterX(center.getX());
			project.setViewCenterY(center.getY());
			project.setView3D(view3DNow);

			final Exception[] encoderError = { null };
			try (FileOutputStream out = new FileOutputStream(temp.toFile()))
			{
				XMLEncoder encoder = new XMLEncoder(out);
				encoder.setExceptionListener(e -> { if (encoderError[0] == null) encoderError[0] = e; });
				encoder.writeObject(project);
				encoder.close();
			}
			if (encoderError[0] != null)
				throw encoderError[0];
			try
			{
				Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			}
			catch (IOException e)
			{
				// not every file system can replace atomically
				Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
			}

			properties.setViewZoom(zoom);
			properties.setViewCenterX(center.getX());
			properties.setViewCenterY(center.getY());
			properties.setView3D(view3DNow);
			view3D = null;
		}
		catch (Exception e)
		{
			// only the view is lost: not worth stopping the close for
			try
			{
				Files.deleteIfExists(temp);
			}
			catch (IOException e2)
			{
			}
		}
	}

	/**
	 * Shows the project's background image, if the background is shown (turning
	 * it on loads the image).
	 */
	private void showBackgroundImage()
	{
		// as the project was saved: shown unless it was hidden
		boolean show = Properties.getInstance().isShowBackground();
		view.setShowBackground(show);
		// which loads the image, when there is one and it is shown
		if (!show || Properties.getInstance().getImage() == null)
			view.setBackgroundImage(null);
	}

	/**
	 * The show background button is pressed while the track's background image
	 * is shown: not without a track or an image.
	 */
	public void backgroundImageChanged()
	{
		if (showBackgroundButton != null)
			showBackgroundButton.setSelected(view.isShowBackground() && view.hasBackgroundImage());
	}

	/**
	 * A closed track's background image isn't shown any more: its settings
	 * belong to that track.
	 */
	private void clearBackgroundImage()
	{
		Properties.getInstance().setImage("");
		Properties.getInstance().setImageScale(1);
		Properties.getInstance().setImgOffset(new EditorPoint());
		Properties.getInstance().setImageLocked(false);
	}

	/**
	 * Saves the project file and the track xml.
	 *
	 * @return true only if both were written; on failure the user has been
	 *         shown the error and the document stays marked as modified
	 */
	protected boolean saveProject()
	{
		if (getTrackData() == null)
		{
			message("No track", "Nothing to save");
			return false;
		}

		// ask before anything is written, so aborting leaves both files alone
		if (!confirmWriteVersion() || !confirmDropExperimental())
			return false;

		String filename = Properties.getInstance().getPath();
		String trackname = filename.substring(filename.lastIndexOf(sep) + 1);
		filename = filename + sep + trackname + ".prj.xml";

		//System.out.println("saveProject writing : " + filename);

		// write a temporary file next to the project and only replace the
		// project once it is complete, so a failure can't leave a broken one
		Path target = Paths.get(filename).toAbsolutePath();
		boolean projectSaved = true;
		try
		{
			ProjectFile.write(Properties.getInstance(), target, () -> {
				storeView();
				storePitGenerator();
				storeGeoreference();
				storeGame();
			});
		}
		catch (Exception e)
		{
			projectSaved = false;
			JOptionPane.showMessageDialog(this,
				"Couldn't write : " + filename + "\n\n" + e.getLocalizedMessage(),
				"Save Project", JOptionPane.ERROR_MESSAGE);
		}

		// a JPEG background keeps its scale and place in itself, for when it's chosen again
		if (projectSaved)
			storeBackgroundInImage();

		// write the track even if the project file failed, so as much as possible is
		// saved (the version was already settled above, so don't ask again)
		boolean trackSaved = exportTrack(false);

		if (!projectSaved || !trackSaved)
			return false;

		documentIsModified = false;
		updateRecentFiles(filename);
		return true;
	}

	void itemCloseCircuit_actionPerformed(ActionEvent e)
	{
		if (canClose())
		{
			// like closing the window: keep the window places and tabs
			exit();
		}
	}

	/**
	 * Imports a track from OpenStreetMap's raceway: the main circuit's center line
	 * (its widths where OpenStreetMap has them), with the start where it's clicked,
	 * fitted with straights and curves with the track's width at each segment's ends
	 * (variable track width), as a new project.
	 */
	protected void importOsmTrack()
	{
		if (trackData != null && !canClose())
			return;
		OsmImportDialog dialog = new OsmImportDialog(this);
		dialog.setTracksFolders(getTracksDirectories());
		dialog.setVisible(true);
		utils.TrackFitter.Result imported = dialog.getResult();
		if (imported == null)
			return;
		createImported(dialog, imported, ", from OpenStreetMap", "Import Track from OpenStreetMap");
	}

	/**
	 * The imported track as a new project, named after the track, with the steps after
	 * it when asked (importedProject): one run of the chain, which every report of it
	 * says (utils.Reports.Run). It ends with the steps, or when the pits' dialog, which
	 * doesn't block the editor, closes.
	 */
	private void createImported(OsmImportDialog dialog, utils.TrackFitter.Result imported, String from, String title)
	{
		utils.Reports.Run run = utils.Reports.beginChain("OSM track import");
		boolean[] waits = { false };
		try
		{
			importedProject(dialog, imported, from, title, run, waits);
		}
		finally
		{
			if (!waits[0])
				utils.Reports.endChain(run);
		}
	}

	/**
	 * The imported track as a new project, named after the track (with barriers when
	 * asked): createImported.
	 *
	 * @param run the run of the chain it is (createImported)
	 * @param waits set when the run goes on after this returns: the steps after the
	 *            pits wait until their dialog is closed, and end the run then
	 */
	private void importedProject(OsmImportDialog dialog, utils.TrackFitter.Result imported, String from, String title, utils.Reports.Run run,
		boolean[] waits)
	{
		NewProjectInfo newProjectInfo = new NewProjectInfo();
		String name = dialog.getTrackName();
		newProjectInfo.name = utils.NewTrack.projectName(name);
		newProjectInfo.description = name + from;
		newProjectInfo.tightTurnBlend = dialog.tightTurnBlend();
		// with the experimental CSR preference on, it starts in CSR's development category
		if (getCsrExperimental() && java.util.Arrays.asList(getGameType().getTrackCategories()).contains(utils.NewTrack.IMPORT_EXPERIMENTAL_CATEGORY))
			newProjectInfo.category = utils.NewTrack.IMPORT_EXPERIMENTAL_CATEGORY;
		NewProjectDialog newProject = new NewProjectDialog(this, newProjectInfo);
		newProject.setVisible(true);
		if (!NewProjectDialog.APPROVE)
			return;
		// the project made, for the report's command file's section
		dialog.setNewProject(newProjectInfo);

		showTitle(null);
		String kept = "";
		try
		{
			createNewCircuit(newProjectInfo, imported);
			// where its heights are from, for the barriers' side heights (CSR, experimental)
			Properties.getInstance().setElevationSource(dialog.elevationSource());
			// how it was imported, kept in its project
			Properties.getInstance().setOsmImport(dialog.importSettings());
			String filename = Properties.getInstance().getPath();
			String trackname = filename.substring(filename.lastIndexOf(sep) + 1);
			showTitle(filename + sep + trackname + ".prj.xml");
			// what was downloaded or read for it, kept in its source folder
			try
			{
				List<String> written = new ArrayList<String>(dialog.saveDownloads(utils.SourceFolder.of(filename), newProjectInfo.name));
				// what the track was fitted to, to fit it again later (Import features)
				refresh();
				if (keepImportRecord(dialog.importRecord(), imported))
					written.add(utils.ImportRecord.SAVED);
				if (!written.isEmpty())
					kept = "\n\nKept in the track's " + utils.SourceFolder.NAME + " folder: " + String.join(", ", written) + ".";
			}
			catch (IOException e)
			{
				kept = "\n\nWhat was downloaded couldn't be kept in the track's " + utils.SourceFolder.NAME + " folder: " + e.getMessage();
			}
		}
		catch (Exception e1)
		{
			e1.printStackTrace();
		}
		refresh();
		fitView();
		String osmTime = dialog.osmTimestamp();
		String message = "Imported " + name + ":\n" + imported.summary() + (osmTime != null ? "\nOpenStreetMap's data as of " + osmTime + "." : "") + kept;
		// with Save report: the message, the downloads and what came of them, the elevation source, what Check finds now, how it was imported, and every
		// value the import used as a command file's section (a command-line import can run it again), in the track's reports folder
		String settings = dialog.importSettings(), parameters = dialog.importParameters(), downloads = dialog.downloadsReport();
		String elevations = dialog.elevationReport();
		// what failed or was left unfinished (the fit's warnings, the downloads that failed), and the figures to compare runs, as the import command's
		List<String> notDone = new ArrayList<String>(imported.warnings);
		notDone.addAll(utils.Reports.failedDownloads(downloads));
		// what Check finds as the import ends (for its report, and the run's count after each step)
		List<utils.check.CheckMessage> checked = utils.Reports.messages(this);
		utils.Reports.stepChecked("OSM track import", checked);
		ReportDialog.show(this, title, message, JOptionPane.INFORMATION_MESSAGE, Properties.getInstance().getPath(), "OSM track import", name,
			() -> {
				return message + "\n\n" + utils.Reports.unfinished(notDone) + "\n"
					+ new utils.Reports.Figures().track(this).fit(imported).add("failed or unfinished", notDone.size()).check(checked, null).lines()
					+ "\nDownloads\n" + downloads.replaceAll("(?m)^(?! )", "  ") + "\n\nElevations\n" + elevations.replaceAll("(?m)^", "  ")
				+ "\nCheck: " + utils.Reports.check(checked)
				+ (settings != null ? "\nHow it was imported\n" + settings.replaceAll("(?m)^", "  ") + "\n" : "")
				+ (parameters != null ? "\nTo run it again (a command file's section)\n\n" + parameters : "");
			});
		if (dialog.wantsBarriers())
		{
			// once the barriers are here, the track is imported again with segments
			// ending where they end (rather than split afterwards), unless it's been
			// changed since. The dialog waits for Download rather than starting it
			final utils.NewTrack.Imported built = new utils.NewTrack.Imported(trackData, imported);
			built.settings = Properties.getInstance().getOsmImport();
			importFeatures(false, (breaks, starts, zipped, corners, tolerance) -> rebuildImported(
				(b, z) -> dialog.reimport(b, z, corners, tolerance), newProjectInfo, built, breaks, starts, zipped, corners, tolerance), null, true);
		}
		// after the barriers (their dialog waits until it's closed): adding them builds
		// the track again, with a new project's settings (no background image) and new
		// terrain settings (no elevation map), and only while nothing can be undone
		Runnable rest = () -> {
			if (dialog.wantsBackgroundImage())
				getBackgroundImage();
			if (dialog.wantsElevationMap())
				generateElevationMap();
		};
		// the pits after the barriers too: they fit the track again, which would leave the
		// pit lane behind. Their dialog doesn't block the editor (the map can be looked at
		// while it's open), so the background image and the elevation map wait until it's
		// closed; when it can't open (it says why), they come straight away
		if (dialog.wantsPits() && importPits(() -> {
			try
			{
				rest.run();
			}
			finally
			{
				utils.Reports.endChain(run);
			}
		}, () -> utils.Reports.endChain(run)))
		{
			waits[0] = true;
			return;
		}
		rest.run();
	}

	/** View > Get background image: an aerial image where the track is (BackgroundImageDialog), or why there can't be one */
	private void getBackgroundImage()
	{
		String problem = BackgroundImageDialog.problem(this);
		if (problem != null)
		{
			JOptionPane.showMessageDialog(this, problem, "Get Background Image", JOptionPane.INFORMATION_MESSAGE);
			return;
		}
		new BackgroundImageDialog(this).setVisible(true);
	}

	/**
	 * The terrain's elevation map, as Properties > Terrain > Generate makes it, over the
	 * track and its border margin (trackgen's default when it has none): the map's file,
	 * minimum and maximum altitude are set on the track straight away.
	 */
	private void generateElevationMap()
	{
		TerrainGeneration terrain = getTerrainGeneration();
		double margin = terrain.getBorderMargin();
		if (Double.isNaN(margin) || margin < 0)
			margin = TerrainGeneration.DEFAULT_BORDER_MARGIN;
		new ElevationMapDialog(this, this, margin, (fileName, minimum, maximum, buildingLines) -> {
			terrain.setElevationMap(fileName);
			terrain.setMinimumAltitude(minimum);
			terrain.setMaximumAltitude(maximum);
			// the lines along the buildings go with the map that's flat under them
			if (!buildingLines.isEmpty() || !getReliefs().getBuildingReliefs().isEmpty())
				getReliefs().setBuildingReliefs(buildingLines);
			documentIsModified = true;
		}).setVisible(true);
	}

	/**
	 * Imports the track again, with segments that end at breaks, as the track
	 * imported (built) was built, unless it's been changed since
	 * (utils.NewTrack.again), as a new project's (createNewCircuit).
	 *
	 * @param reimport the import again, with breaks and where the sides are zipped,
	 *            m along the data's center line
	 * @param newProjectInfo the new project
	 * @param built the track as imported, then as imported again
	 * @param breaks where segments are to end, m along the track as it is
	 * @param starts where its segments start along it, and the lap's length last, m
	 * @param zipped where the sides are zipped (TrackFitter.Options.zipped), from and
	 *            to, m along the track as it is: kept for the imports after
	 * @param corners how the corners whose sides are zipped are fitted
	 * @param tolerance how far their edges may be from the data's, m
	 * @return whether it was imported again
	 */
	boolean rebuildImported(java.util.function.BiFunction<double[], double[], utils.TrackFitter.Result> reimport, NewProjectInfo newProjectInfo,
		utils.NewTrack.Imported built, double[] breaks, double[] starts, double[] zipped, utils.TrackFitter.Zipped corners, double tolerance)
	{
		return utils.NewTrack.again(this, reimport, again -> createNewCircuit(newProjectInfo, again), this::refresh, built, breaks, starts, zipped, corners,
			tolerance);
	}

	/** @return the import's record in the track's source folder (utils.ImportRecord), or null when there's none or it can't be read */
	private utils.ImportRecord readImportRecord()
	{
		try
		{
			return utils.ImportRecord.read(utils.SourceFolder.file(Properties.getInstance().getPath(), utils.ImportRecord.SAVED));
		}
		catch (IOException e)
		{
			return null;
		}
	}

	/**
	 * Keeps what the track was fitted to in its source folder, with where the track
	 * as built (its shapes worked out: refresh) starts its segments along it and along
	 * the data.
	 *
	 * @return whether it was kept
	 */
	private boolean keepImportRecord(utils.ImportRecord record, utils.TrackFitter.Result result)
	{
		return utils.NewTrack.keepImportRecord(trackData, Properties.getInstance().getPath(), record, result);
	}

	/** how far the track as it is may be from the one the import record says was fitted (its lap, its segments' starts) and still be it, m */
	private static final double	FITTED_MOVES	= 0.05;

	/**
	 * @param why given why it can't be fitted again, when it can't
	 * @return Import features on a saved track imported from OpenStreetMap: fitted
	 *         again from what its import kept (utils.ImportRecord and the
	 *         center line's spline, utils.geo.RacewaySplines), in place, as one undo
	 *         step; null when it can't be
	 */
	private utils.geo.FeaturesImport.Rebuild savedRefit(String[] why)
	{
		why[0] = null;
		Properties p = Properties.getInstance();
		if (p.getOsmImport() == null)
			why[0] = "The track wasn't imported from OpenStreetMap.";
		else if (p.getEditedAfterImport() != null)
			why[0] = "The track's been edited since it was imported in ways that can't be done again (" + p.getEditedAfterImport().split("\\R")[0].trim()
				+ (p.getEditedAfterImport().trim().contains("\n") ? ", ..." : "") + "), so it isn't fitted again.";
		if (why[0] != null)
			return null;
		utils.ImportRecord record = readImportRecord();
		utils.geo.RacewaySplines splines = null;
		try
		{
			splines = utils.geo.RacewaySplines.read(utils.SourceFolder.file(p.getPath(), utils.geo.RacewaySplines.SAVED));
		}
		catch (IOException | RuntimeException e)
		{
			// none
		}
		if (record == null || record.trackStarts == null)
			why[0] = "The track was imported before the editor kept what it was fitted to (" + utils.SourceFolder.NAME + "/" + utils.ImportRecord.SAVED
				+ "): import it again to fit it again.";
		else if (record.along != null && (splines == null || splines.centre == null))
			why[0] = "The center line's spline (" + utils.SourceFolder.NAME + "/" + utils.geo.RacewaySplines.SAVED + ") is missing.";
		else if (record.edges && splines.edges.isEmpty())
			why[0] = "The outline's splines (" + utils.SourceFolder.NAME + "/" + utils.geo.RacewaySplines.SAVED + ") the widths were measured to are missing.";
		else if (!fitted(record))
			why[0] = "The track's segments aren't where they were fitted any more (" + utils.SourceFolder.NAME + "/" + utils.ImportRecord.SAVED
				+ " says otherwise), so it isn't fitted again.";
		if (why[0] != null)
			return null;
		final utils.ImportRecord saved = record;
		final utils.TrackFitter.CentreLine centre = saved.centre(splines != null ? splines.centre : null);
		final utils.TrackFitter.Edges edges = saved.edges ? utils.TrackFitter.edges(splines.edges) : null;
		return (breaks, starts, zipped, corners, tolerance) -> {
			if (!fitted(saved))
				return false;
			// where the ends are along the data: near the ones fitted to before, they move them
			List<Double> asked = new ArrayList<Double>(saved.breaks);
			boolean[] moved = new boolean[asked.size()];
			for (double at : breaks)
			{
				double d = saved.dataAlong(at);
				int near = -1;
				for (int i = 0; i < saved.breaks.size(); i++)
					if (!moved[i] && Math.abs(saved.breaks.get(i) - d) < utils.NewTrack.BREAK_MOVES
						&& (near < 0 || Math.abs(saved.breaks.get(i) - d) < Math.abs(saved.breaks.get(near) - d)))
						near = i;
				if (near >= 0)
				{
					asked.set(near, d);
					moved[near] = true;
				}
				else
					asked.add(d);
			}
			List<double[]> stretches = new ArrayList<double[]>(saved.zipped);
			for (int k = 0; zipped != null && k + 1 < zipped.length; k += 2)
				stretches.add(new double[] { saved.dataAlong(zipped[k]), saved.dataAlong(zipped[k + 1]) });
			utils.TrackFitter.Options options = saved.options();
			options.centre = centre;
			options.edges = edges;
			options.breaks = new double[asked.size()];
			for (int i = 0; i < asked.size(); i++)
				options.breaks[i] = asked.get(i);
			if (!stretches.isEmpty())
			{
				options.zipped = new double[2 * stretches.size()];
				for (int i = 0; i < stretches.size(); i++)
				{
					options.zipped[2 * i] = stretches.get(i)[0];
					options.zipped[2 * i + 1] = stretches.get(i)[1];
				}
			}
			options.zippedCorners = corners;
			options.zippedTolerance = tolerance;
			utils.TrackFitter.Result again;
			try
			{
				again = utils.TrackFitter.importData(saved.data, saved.start, options);
			}
			catch (RuntimeException e)
			{
				return false;
			}
			if (again == null || again.segments.isEmpty() || again.startsAlong == null)
				return false;
			String before = saved.toJson();
			saved.breaks.clear();
			saved.breaks.addAll(asked);
			saved.zipped.clear();
			saved.zipped.addAll(stretches);
			saved.options.put("zippedCorners", corners.name());
			saved.options.put("zippedTolerance", tolerance);
			applyRefit(again, before, saved, asked.size(), stretches.size(), corners);
			return true;
		};
	}

	/** @return whether the track is still as the record says it was fitted: its lap, and a segment starting at each start the fit made (later splits allowed) */
	private boolean fitted(utils.ImportRecord record)
	{
		double[] now = utils.circuit.BarrierSides.segmentStarts(trackData.getSegments());
		double[] then = record.trackStarts;
		if (then == null || Math.abs(now[now.length - 1] - then[then.length - 1]) > FITTED_MOVES)
			return false;
		int j = 0;
		for (int i = 0; i < then.length - 1; i++)
		{
			while (j < now.length - 1 && now[j] < then[i] - FITTED_MOVES)
				j++;
			if (j >= now.length - 1 || Math.abs(now[j] - then[i]) > FITTED_MOVES)
				return false;
		}
		return true;
	}

	/**
	 * Puts the track fitted again in place of the one there (the rest of the track
	 * and its project as they are), as createNewCircuit puts an import's: its
	 * segments, typical width, place on the earth and lanes, as one undo step that
	 * puts the import's record back too.
	 *
	 * @param before the import record's JSON before
	 * @param record the record of this fit (written once the track's built)
	 */
	private void applyRefit(utils.TrackFitter.Result again, String before, utils.ImportRecord record, int ends, int zippedCount,
		utils.TrackFitter.Zipped corners)
	{
		final File file = utils.SourceFolder.file(Properties.getInstance().getPath(), utils.ImportRecord.SAVED);
		final RefitState was = new RefitState(this, before);
		// the segments are all new: the pits named old ones (Properties > Pits), so the track has none now (a copy, the
		// undo putting the old ones back)
		utils.circuit.Pits pits = trackData.getMainTrack().getPits();
		boolean pitsDeleted = pits != null && pits.getSide() != null;
		if (pitsDeleted)
		{
			utils.circuit.Pits none = utils.undo.UndoPitGeneration.clonePits(pits);
			utils.geo.PitLaneFit.clearPitsProperties(none);
			trackData.getMainTrack().setPits(none);
		}
		SegmentVector track = new SegmentVector();
		for (Segment segment : again.segments)
			track.add(segment);
		Segment first = track.get(0), last = track.get(track.size() - 1);
		String surface = was.segments.isEmpty() ? null : was.segments.get(0).getSurface();
		first.setSurface(surface != null ? surface : MainTrack.DEFAULT_SURFACE);
		if (!again.hasHeights)
		{
			first.setHeightStart(0);
			last.setHeightEnd(0);
		}
		trackData.getMainTrack().setWidth(again.typicalWidth);
		// into the track's own list, not a new one in its place: the undo steps from
		// before keep that list, and undoing this puts the old segments back in it
		trackData.getSegments().replaceAll(track);
		if (again.georeference != null)
		{
			trackData.setGeoreference(again.georeference);
			if (getGameType().hasSpeedDreamsExtensions())
			{
				trackData.getLocalInfo().setLatitude(again.georeference.getLatitude());
				trackData.getLocalInfo().setLongitude(again.georeference.getLongitude());
				if (!Double.isNaN(again.georeference.getAltitude()))
					trackData.getLocalInfo().setAltitude(Math.round(again.georeference.getAltitude()));
			}
		}
		boolean varies = again.maxWidth > again.minWidth;
		if (again.hasWidths && (!getVariableTrackWidth() || !varies))
		{
			for (Segment s : track)
			{
				s.setWidthStartLeft(Double.NaN);
				s.setWidthStartRight(Double.NaN);
				s.setWidthEndLeft(Double.NaN);
				s.setWidthEndRight(Double.NaN);
			}
			again.fitHeightsToWidth(trackData.getMainTrack().getWidth());
		}
		if (again.hasWidths && getCarsSportsRacing() && varies && getVariableTrackWidth())
			trackData.getGraphic().getTerrainGeneration().setRoadLanes(utils.circuit.TerrainGeneration.suggestedRoadLanes(again.maxWidth));
		utils.TrackFitter.fitSidesToCurves(track, this);
		double blend = Properties.getInstance().getTightTurnBlend();
		utils.NewTrack.blendTightTurns(this, again, Double.isNaN(blend) ? utils.circuit.TightTurnBlend.LENGTH : blend);
		String note = "\nFitted again from what the import kept, for Import features: segments ending at " + ends + " barrier and kerb ends"
			+ (zippedCount == 0 ? "" : ", " + zippedCount + " zipped stretches fitted as " + corners.toString().toLowerCase(java.util.Locale.ROOT))
			+ " (" + java.time.format.DateTimeFormatter.ISO_INSTANT.format(java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)) + ")"
			+ (pitsDeleted ? "; the pits deleted, their segments gone (make them again with " + OsmPitsDialog.TITLE + ")" : "");
		Properties.getInstance().setOsmImport(was.osmImport + note);
		refresh();
		keepImportRecord(record, again);
		final RefitState now = new RefitState(this, record.toJson());
		documentIsModified = true;
		utils.undo.Undo.addReproducible(new utils.undo.UndoInterface()
		{
			public void undo()
			{
				was.restore(EditorFrame.this, file);
			}

			public void redo()
			{
				now.restore(EditorFrame.this, file);
			}
		}, "fitting the track again from its OpenStreetMap import");
	}

	/** what fitting the track again changes: put back by its undo step */
	private static final class RefitState
	{
		final SegmentVector					segments	= new SegmentVector();
		final double						width;
		final utils.circuit.Georeference	georeference;
		final double						latitude, longitude, altitude;
		final int							lanes;
		final String						osmImport, record;
		/** Properties > Pits as they were (the same object: fitting again sets a copy) */
		final utils.circuit.Pits			pits;

		RefitState(EditorFrame frame, String record)
		{
			TrackData data = frame.getTrackData();
			pits = data.getMainTrack().getPits();
			for (Segment s : data.getSegments())
				segments.add(s);
			width = data.getMainTrack().getWidth();
			georeference = data.getGeoreference();
			latitude = data.getLocalInfo().getLatitude();
			longitude = data.getLocalInfo().getLongitude();
			altitude = data.getLocalInfo().getAltitude();
			lanes = data.getGraphic().getTerrainGeneration().getRoadLanes();
			osmImport = Properties.getInstance().getOsmImport();
			this.record = record;
		}

		void restore(EditorFrame frame, File file)
		{
			TrackData data = frame.getTrackData();
			// the same segments in the track's own list (the undo steps before and after
			// fitting again keep it), linked one after another again
			data.getSegments().replaceAll(segments);
			data.getMainTrack().setWidth(width);
			data.setGeoreference(georeference);
			data.getLocalInfo().setLatitude(latitude);
			data.getLocalInfo().setLongitude(longitude);
			data.getLocalInfo().setAltitude(altitude);
			data.getGraphic().getTerrainGeneration().setRoadLanes(lanes);
			data.getMainTrack().setPits(pits);
			Properties.getInstance().setOsmImport(osmImport);
			if (file != null)
				try
				{
					java.nio.file.Files.write(file.toPath(), record.getBytes(java.nio.charset.StandardCharsets.UTF_8));
				}
				catch (IOException e)
				{
					// the record stays as it is: fitting again then finds the track changed
				}
			frame.documentIsModified = true;
			frame.refresh();
		}
	}

	/**
	 * The sides from OpenStreetMap's barriers (OsmFeaturesDialog).
	 *
	 * @param now download straight away (after an import)
	 */
	protected void importFeatures(boolean now)
	{
		if (!barriersShown())
			return;
		String[] why = new String[1];
		utils.geo.FeaturesImport.Rebuild refit = trackData == null || trackData.getSegments().isEmpty() ? null : savedRefit(why);
		importFeatures(now, refit, why[0], false);
	}

	/**
	 * @param rebuild after an import: builds the track again with segments that end
	 *            where barriers end (OsmFeaturesDialog.setRebuild), or null
	 * @param noRebuild why the track can't be fitted again, or null
	 * @param afterImport just imported: fitted again once the barriers are in, without asking
	 */
	private void importFeatures(boolean now, utils.geo.FeaturesImport.Rebuild rebuild, String noRebuild, boolean afterImport)
	{
		String problem = trackData == null || trackData.getSegments().isEmpty() ? "There's no track." : OsmFeaturesDialog.problem(this);
		if (problem != null)
		{
			JOptionPane.showMessageDialog(this, problem, "Features from OpenStreetMap", JOptionPane.INFORMATION_MESSAGE);
			return;
		}
		OsmFeaturesDialog dialog = new OsmFeaturesDialog(this);
		dialog.setRebuild(rebuild, noRebuild, afterImport);
		if (now)
			dialog.downloadNow();
		dialog.setVisible(true);
	}

	/** File > Import > Pits from OpenStreetMap: the dialog, or the open one brought to the front */
	private void importPits()
	{
		importPits(null, null);
	}

	/**
	 * File > Import > Pits from OpenStreetMap, or after an import (OsmImportDialog's
	 * Then add the pits): the dialog, or the open one brought to the front, or why the
	 * track can't have it.
	 *
	 * @param then run once the dialog is closed (after an import: the steps asked for
	 *            after the pits), or null
	 * @param otherwise run instead of then when it's closed because another track was
	 *            opened (after an import: the run of the chain ends), or null
	 * @return whether the dialog is open: then (or otherwise) runs when it's closed
	 *         (else neither does)
	 */
	private boolean importPits(Runnable then, Runnable otherwise)
	{
		if (osmPitsDialog == null || !osmPitsDialog.isDisplayable())
		{
			String problem = OsmPitsDialog.problem(this);
			if (problem != null)
			{
				JOptionPane.showMessageDialog(this, problem, OsmPitsDialog.TITLE, JOptionPane.INFORMATION_MESSAGE);
				return false;
			}
			osmPitsDialog = new OsmPitsDialog(this);
			osmPitsDialog.setVisible(true);
		}
		else
			osmPitsDialog.toFront();
		if (then != null)
		{
			// once it's closed (its X or Close), and only for the same track: another
			// opened meanwhile closes it too (closeTrackWindows), and isn't the one the
			// steps after it were asked for
			final TrackData track = trackData;
			osmPitsDialog.addWindowListener(new java.awt.event.WindowAdapter()
			{
				@Override
				public void windowClosed(java.awt.event.WindowEvent e)
				{
					e.getWindow().removeWindowListener(this);
					if (trackData == track)
						then.run();
					else if (otherwise != null)
						otherwise.run();
				}
			});
		}
		return true;
	}

	/** @return a width for a message: to 0.1 m, without a needless ".0" */
	private static String number(double v)
	{
		double r = Math.round(v * 10) / 10.0;
		return r == Math.rint(r) ? Long.toString((long) r) : Double.toString(r);
	}

	protected void newProjectDialog()
	{
		if (!canClose())
			return;

		NewProjectInfo	newProjectInfo = new NewProjectInfo();

		NewProjectDialog newProject = new NewProjectDialog(this, newProjectInfo);
		newProject.setVisible(true);
		if (NewProjectDialog.APPROVE)
		{
			showTitle(null);
			try
			{
				createNewCircuit(newProjectInfo, null);
				String filename = Properties.getInstance().getPath();
				String trackname = filename.substring(filename.lastIndexOf(sep) + 1);
				filename = filename + sep + trackname + ".prj.xml";
				showTitle(filename);
			} catch (Exception e1)
			{
				e1.printStackTrace();
			}
			refresh();
		}
	}

	/**
	 *
	 */
	private void createNewCircuit(NewProjectInfo newProjectInfo, utils.TrackFitter.Result imported)
	{
		Segment shape;
		// a new track has none of the open track's project settings: no background
		// image, saved view or pit generator settings, and its segment names start
		// again at "straight 1" and "curve 1"
		Properties.setInstance(new Properties());
		SegmentVector track;

		if (imported != null)
			// an imported track: its segments, with the surface and the sides the Main Track has
			track = utils.NewTrack.importedSegments(imported);
		else
		{
		track = new SegmentVector();

		shape = new Straight();
		shape.setLength(100);
		shape.setHeightStart(0);
		shape.setSurface(MainTrack.DEFAULT_SURFACE);
		shape.getLeft().setNewTrackDefaults();
		shape.getRight().setNewTrackDefaults();
		track.add(shape);

		shape = new Curve();
		((Curve)shape).setRadiusStart(100);
		((Curve)shape).setRadiusEnd(100);
		((Curve)shape).setArcDeg(180);
		shape.setSurface(MainTrack.DEFAULT_SURFACE);
		shape.getLeft().setNewTrackDefaults();
		shape.getRight().setNewTrackDefaults();
		track.add(shape);

		shape = new Straight();
		shape.setLength(100);
		shape.setSurface(MainTrack.DEFAULT_SURFACE);
		shape.getLeft().setNewTrackDefaults();
		shape.getRight().setNewTrackDefaults();
		track.add(shape);

		shape = new Curve();
		((Curve)shape).setRadiusStart(100);
		((Curve)shape).setRadiusEnd(100);
		((Curve)shape).setArcDeg(180);
		shape.setHeightEnd(0);
		shape.setSurface(MainTrack.DEFAULT_SURFACE);
		shape.getLeft().setNewTrackDefaults();
		shape.getRight().setNewTrackDefaults();
		track.add(shape);
		}

		trackData = null;
		trackData = new TrackData();
		// a new track: the 3D view shows all of it
		view3D = null;
		Undo.clear();
		closeTrackWindows();

		Properties.getInstance().setPath(newProjectInfo.path);
		useTrackDataDirectory(TrackFolders.dataDirectoryOf(new File(newProjectInfo.path)));
		// its header and Main Track, the segments, and for an import its place on the
		// earth, its widths where they're used and its sides fitted to its curves
		utils.NewTrack.make(this, newProjectInfo, track, imported);

		documentIsModified = true;
   }

	/**
	 * @return Returns the prj.
	 */
	public Project getProject()
	{
		if(prj == null)
		{
			prj = new Project();
		}
		return prj;
	}

	/**
	 * Closes the splash: at once after an error, otherwise once it has been up
	 * SPLASH_MIN_MS, staying in front of the editor until then.
	 */
	private void closeSplash(boolean started)
	{
		if (_splash == null)
			return;

		final SplashScreen splash = _splash;
		_splash = null;

		long left = SPLASH_MIN_MS - (System.currentTimeMillis() - splashShownAt);
		if (!started || left <= 0)
		{
			splash.dispose();
			return;
		}

		// the splash stays on top, so close it as soon as a dialog opens (first time
		// setup, an error reading the default surfaces...) so it doesn't cover it
		final java.awt.event.AWTEventListener[] dialogOpened = new java.awt.event.AWTEventListener[1];
		final javax.swing.Timer timer = new javax.swing.Timer((int) left, null);
		final Runnable close = new Runnable()
		{
			public void run()
			{
				timer.stop();
				java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(dialogOpened[0]);
				splash.dispose();
			}
		};
		dialogOpened[0] = new java.awt.event.AWTEventListener()
		{
			public void eventDispatched(AWTEvent event)
			{
				if (event.getID() == WindowEvent.WINDOW_OPENED && event.getSource() instanceof java.awt.Dialog)
					close.run();
			}
		};
		java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(dialogOpened[0], AWTEvent.WINDOW_EVENT_MASK);
		timer.addActionListener(new ActionListener()
		{
			public void actionPerformed(ActionEvent e)
			{
				close.run();
			}
		});
		timer.setRepeats(false);
		timer.start();
	}

	private void splashProgress(int progress)
	{
		if (_splash != null)
			_splash.incProgress(progress);
	}

	private void initialize() throws Exception
	{
		String title = TrackEditor.getAppName() + " " + Properties.getInstance().version;
		this.setTitle(title);
		Image image = new ImageIcon(getClass().getResource("/icon.png")).getImage();
		this.setIconImage(image);
		setSize(new Dimension(preferences.getInt("Width", 800), preferences.getInt("Height", 600)));
		Point point = new Point(preferences.getInt("X", 0), preferences.getInt("Y", 0));
		if (point.x == 0 && point.y == 0)
		{
			setLocationRelativeTo(null);
		}
		else
		{
			setLocation(point);
		}
		menuFile.setText("File");
		itemCloseCircuit.setText("Exit");
		itemCloseCircuit.addActionListener(new ActionListener()
		{
			public void actionPerformed(ActionEvent e)
			{
				itemCloseCircuit_actionPerformed(e);
			}
		});
		this.setJMenuBar(mainMenuBar);
		this.setContentPane(getJContentPane());
		mainScrollPane.setMaximumSize(new Dimension(100, 100));
		mainScrollPane.setMinimumSize(new Dimension(10, 10));
		mainScrollPane.setPreferredSize(new Dimension(10, 10));
		view.setMaximumSize(new Dimension(100, 100));
		view.setMinimumSize(new Dimension(10, 10));
		view.setPreferredSize(new Dimension(10, 10));
		view.setSize(new Dimension(32767, 32767));
		viewMenu.setText("View");
		splashProgress(20);
		menuItemAddBackground.setText("Add background image");
		menuItemAddBackground.addActionListener(new ActionListener()
		{
			public void actionPerformed(ActionEvent e)
			{
				menuItemAddBackground_actionPerformed(e);
			}
		});
		menuItemShoStartPoint.setText("Show start point");
		menuItemShoStartPoint.addActionListener(new ActionListener()
		{
			public void actionPerformed(ActionEvent e)
			{
				menuItemShoStartPoint_actionPerformed(e);
			}
		});

		mainScrollPane.getViewport().add(view, null);
		// moved and zoomed with the mouse, as a map (OpenStreetMap): no scroll bars
		mainScrollPane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_NEVER);
		mainScrollPane.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		mainScrollPane.setBorder(null);
		mainMenuBar.add(menuFile);
		mainMenuBar.add(getEditMenu());
		mainMenuBar.add(viewMenu);
		mainMenuBar.add(getSegmentMenu());
		mainMenuBar.add(getHelpMenu());
		menuFile.add(getNewMenuItem());
		menuFile.add(getOpenMenuItem());
		menuFile.add(getRecentMenu());
		menuFile.add(getItemSaveCircuit());
		menuFile.add(getCloseTrackMenuItem());
		menuFile.addSeparator();
		menuFile.add(getImportMenu());
		menuFile.add(getExportMenu());
		menuFile.addSeparator();
		menuFile.add(getPropertiesMenuItem());
		menuFile.addSeparator();
		menuFile.add(itemCloseCircuit);

		viewMenu.add(getZoomPlusMenuItem());
		viewMenu.add(getZoomMinusMenuItem());
		viewMenu.add(getZoomOneMenuItem());
		viewMenu.addSeparator();
		viewMenu.add(getShowArrowsMenuItem());
		viewMenu.add(getShowBackgroundMenuItem());
		viewMenu.add(getShowObjectsMenuItem());
		viewMenu.add(getShowReliefsMenuItem());
		colorSegmentsItem = new JCheckBoxMenuItem("Color segments", colorSegments);
		colorSegmentsItem.setToolTipText("Fills each segment (its road, kerbs, sides and barriers) with a color of its own, see-through, so neighbors never match");
		colorSegmentsItem.addActionListener(e -> setColorSegments(colorSegmentsItem.isSelected()));
		viewMenu.add(colorSegmentsItem);
		showCenterLineItem = new JCheckBoxMenuItem("Show center line", showCenterLine);
		showCenterLineItem.setToolTipText("The track's center line, dashed: the line segment lengths and curve radii are measured along, "
			+ "and the half widths are from (with variable track width it needn't be halfway between the edges)");
		showCenterLineItem.addActionListener(e -> setShowCenterLine(showCenterLineItem.isSelected()));
		viewMenu.add(showCenterLineItem);
		showRoadEdgesItem = new JCheckBoxMenuItem("Show road edges", showRoadEdges);
		showRoadEdgesItem.setToolTipText("<html>The road's edges the OpenStreetMap import worked out and fitted the track to, dashed: its center line's spline,<br>"
			+ "each side's half width out (from OpenStreetMap's outline where it gives one, else the width), from "
			+ utils.SourceFolder.NAME + "/" + OsmImportDialog.HEIGHTS_SAVED
			+ " in the track's folder.<br>Where the track's edges leave them, the segments don't follow the road.</html>");
		showRoadEdgesItem.addActionListener(e -> setShowRoadEdges(showRoadEdgesItem.isSelected()));
		viewMenu.add(showRoadEdgesItem);
		showOsmCenterLineItem = new JCheckBoxMenuItem("Show OpenStreetMap center line", showOsmCenterLine);
		showOsmCenterLineItem.setToolTipText("<html>OpenStreetMap's raceways as mapped (highway=raceway lines), with a dot at each of their points; pit lanes lighter:<br>"
			+ "from the OpenStreetMap import's " + utils.SourceFolder.NAME + "/" + OsmImportDialog.RACEWAYS_SAVED + " in the track's folder.</html>");
		showOsmCenterLineItem.addActionListener(e -> setShowOsmCenterLine(showOsmCenterLineItem.isSelected()));
		viewMenu.add(showOsmCenterLineItem);
		showOsmRoadEdgesItem = new JCheckBoxMenuItem("Show OpenStreetMap road edges", showOsmRoadEdges);
		showOsmRoadEdgesItem.setToolTipText("<html>OpenStreetMap's outlines of the track's surface as mapped, with a dot at each of their points:<br>"
			+ "area:highway=raceway solid, and areas mapped the older way (highway=raceway, area=yes) dashed,<br>"
			+ "from the OpenStreetMap import's " + utils.SourceFolder.NAME + "/" + OsmImportDialog.RACEWAYS_SAVED + " in the track's folder.</html>");
		showOsmRoadEdgesItem.addActionListener(e -> setShowOsmRoadEdges(showOsmRoadEdgesItem.isSelected()));
		viewMenu.add(showOsmRoadEdgesItem);
		showOsmVenueItem = new JCheckBoxMenuItem("Show OpenStreetMap venue outline", showOsmVenue);
		showOsmVenueItem.setToolTipText("<html>The outline of the circuit's grounds as OpenStreetMap maps them (leisure=sports_centre or leisure=stadium), a line:<br>"
			+ "the one the track is inside, from Import features' download, " + utils.SourceFolder.NAME + "/" + OsmFeaturesDialog.SAVED
			+ " in the track's folder (a download from before has none: Download again).<br>Not every circuit has one mapped.</html>");
		showOsmVenueItem.addActionListener(e -> setShowOsmVenue(showOsmVenueItem.isSelected()));
		viewMenu.add(showOsmVenueItem);
		showOsmSlopesItem = new JCheckBoxMenuItem("Show OpenStreetMap embankments and cliffs", showOsmSlopes);
		showOsmSlopesItem.setToolTipText("<html>The steep slopes OpenStreetMap maps as lines (man_made=embankment, natural=cliff), brown, with ticks on the lower side<br>"
			+ "(a cliff mapped as an area, its outline): from Import features' download, " + utils.SourceFolder.NAME + "/" + OsmFeaturesDialog.SAVED
			+ " in the track's folder (a download from before has none: Download again).</html>");
		showOsmSlopesItem.addActionListener(e -> setShowOsmSlopes(showOsmSlopesItem.isSelected()));
		viewMenu.add(showOsmSlopesItem);
		showOsmUnknownAreasItem = new JCheckBoxMenuItem("Show OpenStreetMap unknown areas", showOsmUnknownAreas);
		showOsmUnknownAreasItem.setToolTipText("<html>The areas OpenStreetMap tags with nothing saying what they are (area=yes, at most a name or notes), dashed blue:<br>"
			+ "barriers missing their barrier tag (Suzuka's tire walls), grass, gravel, pads... Nothing is built from them. Right-click one for its size and tags.<br>"
			+ "From Import features' download, " + utils.SourceFolder.NAME + "/" + OsmFeaturesDialog.SAVED + " in the track's folder (a download from before has none: Download again).</html>");
		showOsmUnknownAreasItem.addActionListener(e -> setShowOsmUnknownAreas(showOsmUnknownAreasItem.isSelected()));
		viewMenu.add(showOsmUnknownAreasItem);
		showMarshalPostsItem = new JCheckBoxMenuItem("Show OpenStreetMap marshal posts", showMarshalPosts);
		showMarshalPostsItem.setToolTipText("<html>The marshal posts OpenStreetMap has (motorsport=marshal_post), with their number or name:<br>"
			+ "from Import features' download, " + utils.SourceFolder.NAME + "/" + OsmFeaturesDialog.SAVED
			+ " in the track's folder (a download from before has none: Download again).<br>Few circuits have them mapped.</html>");
		showMarshalPostsItem.addActionListener(e -> {
			setShowMarshalPosts(showMarshalPostsItem.isSelected());
			if (showMarshalPosts && view != null && view.marshalPostCount() == 0)
				JOptionPane.showMessageDialog(this, "The track's OpenStreetMap download has no marshal posts (motorsport=marshal_post).\n\n"
					+ "A download from before they were asked for has none: File > Import > Features from OpenStreetMap, Download again.\n"
					+ "Few circuits have them mapped.", "Marshal posts", JOptionPane.INFORMATION_MESSAGE);
		});
		viewMenu.add(showMarshalPostsItem);
		showOsmKerbsItem = new JCheckBoxMenuItem("Show OpenStreetMap kerbs", showOsmKerbs);
		showOsmKerbsItem.setToolTipText("<html>The outlines of the kerbs OpenStreetMap has (motorsport=kerb, raceway=kerb or barrier=kerb)<br>"
			+ "that Import features makes curbs of: the ones beside the road's edge, not one beyond another:<br>"
			+ "from Import features' download, " + utils.SourceFolder.NAME + "/" + OsmFeaturesDialog.SAVED
			+ " in the track's folder.<br>Few circuits have them mapped.</html>");
		showOsmKerbsItem.addActionListener(e -> {
			setShowOsmKerbs(showOsmKerbsItem.isSelected());
			if (showOsmKerbs && view != null && view.osmKerbCount() == 0)
				JOptionPane.showMessageDialog(this, "The track's OpenStreetMap download has no kerbs (motorsport=kerb, raceway=kerb or barrier=kerb).\n\n"
					+ "File > Import > Features from OpenStreetMap downloads them where they're mapped; few circuits have them.", "Kerbs", JOptionPane.INFORMATION_MESSAGE);
		});


		showOsmRunoffsItem = new JCheckBoxMenuItem("Show OpenStreetMap Runoffs", showOsmRunoffs);
		showOsmRunoffsItem.setToolTipText("<html>The outlines of the Runoffs OpenStreetMap has (motorsport=Runoff, raceway=runoff or barrier=runoff)<br>"
			+ "that Import features makes runoffs of: the ones beside the road's edge, not one beyond another:<br>"
			+ "from Import features' download, " + utils.SourceFolder.NAME + "/" + OsmFeaturesDialog.SAVED
			+ " in the track's folder.<br>Few circuits have them mapped.</html>");
		showOsmRunoffsItem.addActionListener(e -> {
			setShowOsmRunoffs(showOsmRunoffsItem.isSelected());
			if (showOsmRunoffs && view != null && view.osmRunoffCount() == 0)
				JOptionPane.showMessageDialog(this, "The track's OpenStreetMap download has no runoffs (motorsport=runoff, raceway=runoff or barrier=runoff).\n\n"
					+ "File > Import > Features from OpenStreetMap downloads them where they're mapped; few circuits have them.", "runoffs", JOptionPane.INFORMATION_MESSAGE);
		});


		showOsmSurfacesItem = new JCheckBoxMenuItem("Show OpenStreetMap surface areas", showOsmSurfaces);
		showOsmSurfacesItem.setToolTipText("<html>The areas of ground with a surface OpenStreetMap has, filled in their surface's color: strong between the road and the barriers<br>"
			+ "(on the curbs and sides, where they give the sides their surfaces), faint elsewhere:<br>"
			+ "grass green, sand yellow, gravel gray-brown, asphalt dark gray, concrete light gray, dirt brown<br>"
			+ "(an area's surface tag, else landuse=grass, natural=sand and the like), as Import features gives the sides their surfaces from:<br>"
			+ "from Import features' download, " + utils.SourceFolder.NAME + "/" + OsmFeaturesDialog.SAVED + " in the track's folder.</html>");
		showOsmSurfacesItem.addActionListener(e -> {
			setShowOsmSurfaces(showOsmSurfacesItem.isSelected());
			if (showOsmSurfaces && view != null && view.osmSurfaceCount() == 0)
				JOptionPane.showMessageDialog(this, "The track has no OpenStreetMap download with areas of ground with a surface (grass, sand, gravel...).\n\n"
					+ "File > Import > Features from OpenStreetMap downloads them where they're mapped.", "Surface areas", JOptionPane.INFORMATION_MESSAGE);
		});

		viewMenu.add(showOsmKerbsItem);
		viewMenu.add(showOsmRunoffsItem);
		viewMenu.add(showOsmSurfacesItem);
		showOsmPitLanesItem = new JCheckBoxMenuItem("Show OpenStreetMap pit lanes and roads", showOsmPitLanes);
		showOsmPitLanesItem.setToolTipText("<html>The outlines of the pit lanes OpenStreetMap has, in blue over the track, filled see-through:<br>"
			+ "those mapped as areas (raceway=pitlane or pit_lane, or motorsport=), and the raceway area round each pit road,<br>"
			+ "a raceway way named as the pit lane, its entry or exit (Pit Lane, Pit Entry, Pit Exit, Pit In, Pit Out...). No centre lines.<br>"
			+ "They're only shown: they aren't part of the track.<br>"
			+ "From Import features' download, " + utils.SourceFolder.NAME + "/" + OsmFeaturesDialog.SAVED + " in the track's folder (downloads from before need downloading again).</html>");
		showOsmPitLanesItem.addActionListener(e -> {
			setShowOsmPitLanes(showOsmPitLanesItem.isSelected());
			if (showOsmPitLanes && view != null && view.osmPitLaneCount() == 0)
				JOptionPane.showMessageDialog(this, "The track has no OpenStreetMap download with pit lanes or pit roads (raceway=pitlane, or raceway ways named Pit Lane, Pit Entry, Pit Exit...).\n\n"
					+ "File > Import > Features from OpenStreetMap downloads them where they're mapped; a download from before needs downloading again.",
					"Pit lanes and roads", JOptionPane.INFORMATION_MESSAGE);
		});
		viewMenu.add(showOsmPitLanesItem);
		showOsmServiceWaysItem = new JCheckBoxMenuItem("Show OpenStreetMap service roads and paths", showOsmServiceWays);
		showOsmServiceWaysItem.setToolTipText("<html>The service roads (highway=service, track) in orange, and the paths (footway, path, cycleway...) dashed in brown,<br>"
			+ "that OpenStreetMap has: access roads, marshals' paths, sidewalks; strong between the road and the barriers (on the curbs and sides), faint elsewhere.<br>"
			+ "They're only shown: they aren't part of the track.<br>"
			+ "From Import features' download, " + utils.SourceFolder.NAME + "/" + OsmFeaturesDialog.SAVED + " in the track's folder (downloads from before need downloading again).</html>");
		showOsmServiceWaysItem.addActionListener(e -> {
			setShowOsmServiceWays(showOsmServiceWaysItem.isSelected());
			if (showOsmServiceWays && view != null && view.osmServiceWayCount() == 0)
				JOptionPane.showMessageDialog(this, "The track has no OpenStreetMap download with service roads or paths.\n\n"
					+ "File > Import > Features from OpenStreetMap downloads them where they're mapped; a download from before needs downloading again.",
					"Service roads and paths", JOptionPane.INFORMATION_MESSAGE);
		});
		viewMenu.add(showOsmServiceWaysItem);
		showOsmMarkingsItem = new JCheckBoxMenuItem("Show OpenStreetMap markings", showOsmMarkings);
		showOsmMarkingsItem.setToolTipText("<html>The lines OpenStreetMap has painted on the ground (motorsport=marking), in their colour (white when none is mapped)<br>"
			+ "with a dark edge: the pit lane's lines and where the boxes start, grid boxes, the start line (chequered in black and white).<br>"
			+ "They're only shown: they aren't part of the track. Right-click one for its colour, length and tags.<br>"
			+ "From Import features' download, " + utils.SourceFolder.NAME + "/" + OsmFeaturesDialog.SAVED
			+ " in the track's folder (a download from before has only those with a colour: Download again).</html>");
		showOsmMarkingsItem.addActionListener(e -> {
			setShowOsmMarkings(showOsmMarkingsItem.isSelected());
			if (showOsmMarkings && view != null && view.osmMarkingCount() == 0)
				JOptionPane.showMessageDialog(this, "The track's OpenStreetMap download has no markings (motorsport=marking).\n\n"
					+ "File > Import > Features from OpenStreetMap downloads them where they're mapped; a download from before has only those with a colour.\n"
					+ "Few circuits have them mapped.", "Markings", JOptionPane.INFORMATION_MESSAGE);
		});
		viewMenu.add(showOsmMarkingsItem);
		showOsmBarriersItem = new JCheckBoxMenuItem("Show OpenStreetMap barriers", false);
		showOsmBarriersItem.setToolTipText("<html>OpenStreetMap's barriers as red lines, those drawn as areas (their footprints, a tire wall's say) filled; the same as the tool bar's barrier button.<br>"
			+ "From Import features' download, " + utils.SourceFolder.NAME + "/" + OsmFeaturesDialog.SAVED + " in the track's folder.</html>");
		showOsmBarriersItem.addActionListener(e -> setOsmBarriersShown(showOsmBarriersItem.isSelected()));
		viewMenu.add(showOsmBarriersItem);
		showOsmBuildingsItem = new JCheckBoxMenuItem("Show OpenStreetMap buildings", false);
		showOsmBuildingsItem.setToolTipText("<html>The buildings and building parts OpenStreetMap has, as brown outlines (the parts dashed); the same as the tool bar's house button.<br>"
			+ "From Import features' download with its Buildings option, " + utils.SourceFolder.NAME + "/" + OsmFeaturesDialog.SAVED
			+ " in the track's folder.</html>");
		showOsmBuildingsItem.addActionListener(e -> setOsmBuildingsShown(showOsmBuildingsItem.isSelected()));
		viewMenu.add(showOsmBuildingsItem);
		showOsmTreesItem = new JCheckBoxMenuItem("Show OpenStreetMap trees", false);
		showOsmTreesItem.setToolTipText("<html>The trees OpenStreetMap has, as green circles their crowns' width (single trees, and a tree every "
			+ (int) utils.geo.Trees.ROW_SPACING + " m along a row;<br>conifers darker); the same as the tool bar's tree button. From Import features' download "
			+ "with its Trees option, " + utils.SourceFolder.NAME + "/" + OsmFeaturesDialog.SAVED + " in the track's folder.</html>");
		showOsmTreesItem.addActionListener(e -> setOsmTreesShown(showOsmTreesItem.isSelected()));
		viewMenu.add(showOsmTreesItem);
		viewMenu.add(menuItemShoStartPoint);
		viewMenu.add(menuItemAddBackground);
		JMenuItem getBackground = new JMenuItem("Get background image...");
		getBackgroundMenuItem = getBackground;
		getBackground.setToolTipText("An aerial image where the track is (its Georeference), turned and scaled to the track: "
			+ "USGS in the United States, PDOK in the Netherlands, Sentinel-2 elsewhere, or your own with its world file");
		getBackground.addActionListener(e -> getBackgroundImage());
		viewMenu.add(getBackground);
		JMenuItem alignBackground = new JMenuItem("Align background image...");
		alignBackground.setToolTipText("A picture of the circuit without a world file (a screenshot, a scanned map): placed under the track "
			+ "by matching points on it and on the track");
		alignBackground.addActionListener(e -> {
			if (trackData == null || trackData.getSegments().isEmpty())
			{
				JOptionPane.showMessageDialog(this, "There's no track.", "Align Background Image", JOptionPane.INFORMATION_MESSAGE);
				return;
			}
			new AlignImageDialog(this).setVisible(true);
		});
		viewMenu.add(alignBackground);
		viewMenu.addSeparator();
		viewMenu.add(getView3DMenuItem());
		viewMenu.addSeparator();
		viewMenu.add(getDefaultSurfacesMenuItem());
		viewMenu.add(getDefaultObjectsMenuItem());
		splashProgress(20);
		this.setVisible(true);

		getProject().setSegmentEditorX(preferences.getInt("SegmentEditorX", 0));
		getProject().setSegmentEditorY(preferences.getInt("SegmentEditorY", 0));
		getProject().setSegmentEditorWidth(preferences.getInt("SegmentEditorWidth", 0));
		getProject().setSegmentEditorHeight(preferences.getInt("SegmentEditorHeight", 0));
		getProject().setPropertiesEditorX(preferences.getInt("PropertiesEditorX", 0));
		getProject().setPropertiesEditorY(preferences.getInt("PropertiesEditorY", 0));
		getProject().setPropertiesEditorTab(preferences.getInt("PropertiesEditorTab", 0));
		getProject().setPropertiesEditorSurfaceTab(preferences.getInt("PropertiesEditorSurfaceTab", 0));
		getProject().setPropertiesEditorObjectTab(preferences.getInt("PropertiesEditorObjectTab", 0));
		getProject().setPropertiesEditorCameraTab(preferences.getInt("PropertiesEditorCameraTab", 0));
		getProject().setPropertiesEditorLightTab(preferences.getInt("PropertiesEditorLightTab", 0));
		getProject().setPropertiesEditorTerrainTab(preferences.get("PropertiesEditorTerrainTabName", ""));
		getProject().setDefaultSurfacesDialogX(preferences.getInt("DefaultSurfacesDialogX", 0));
		getProject().setDefaultSurfacesDialogY(preferences.getInt("DefaultSurfacesDialogY", 0));
		getProject().setDefaultObjectsDialogX(preferences.getInt("DefaultObjectsDialogX", 0));
		getProject().setDefaultObjectsDialogY(preferences.getInt("DefaultObjectsDialogY", 0));
		getProject().setTrackgenDialogX(preferences.getInt("TrackgenDialogX", 0));
		getProject().setTrackgenDialogY(preferences.getInt("TrackgenDialogY", 0));
		getProject().setPreferencesDialogX(preferences.getInt("PreferencesDialogX", 0));
		getProject().setPreferencesDialogY(preferences.getInt("PreferencesDialogY", 0));
		getProject().setNewProjectDialogX(preferences.getInt("NewProjectDialogX", 0));
		getProject().setNewProjectDialogY(preferences.getInt("NewProjectDialogY", 0));
		getProject().setCheckDialogX(preferences.getInt("CheckDialogX", 0));
		getProject().setCheckDialogY(preferences.getInt("CheckDialogY", 0));
		getProject().setCheckDialogWidth(preferences.getInt("CheckDialogWidth", 500));
		getProject().setCheckDialogHeight(preferences.getInt("CheckDialogHeight", 500));
		getProject().setBarrierDialogX(preferences.getInt("BarrierDialogX", 0));
		getProject().setBarrierDialogY(preferences.getInt("BarrierDialogY", 0));
		getProject().setBarrierDialogWidth(preferences.getInt("BarrierDialogWidth", 0));
		getProject().setBarrierDialogHeight(preferences.getInt("BarrierDialogHeight", 0));
		getProject().setOsmImportDialogX(preferences.getInt("OsmImportDialogX", 0));
		getProject().setOsmImportDialogY(preferences.getInt("OsmImportDialogY", 0));
		getProject().setOsmImportDialogWidth(preferences.getInt("OsmImportDialogWidth", 0));
		getProject().setOsmImportDialogHeight(preferences.getInt("OsmImportDialogHeight", 0));
		getProject().setBackgroundImageDialogX(preferences.getInt("BackgroundImageDialogX", 0));
		getProject().setBackgroundImageDialogY(preferences.getInt("BackgroundImageDialogY", 0));
		getProject().setBackgroundImageDialogWidth(preferences.getInt("BackgroundImageDialogWidth", 0));
		getProject().setBackgroundImageDialogHeight(preferences.getInt("BackgroundImageDialogHeight", 0));
		getProject().setAlignImageDialogX(preferences.getInt("AlignImageDialogX", 0));
		getProject().setAlignImageDialogY(preferences.getInt("AlignImageDialogY", 0));
		getProject().setAlignImageDialogWidth(preferences.getInt("AlignImageDialogWidth", 0));
		getProject().setAlignImageDialogHeight(preferences.getInt("AlignImageDialogHeight", 0));
		getProject().setAlignImageDialogFilled(preferences.getBoolean("AlignImageDialogFilled", false));
		getProject().setDeltaDialogX(preferences.getInt("DeltaDialogX", 0));
		getProject().setDeltaDialogY(preferences.getInt("DeltaDialogY", 0));
	}

	/**
	 * This method initializes newMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getNewMenuItem()
	{
		if (newMenuItem == null)
		{
			newMenuItem = new JMenuItem();
			newMenuItem.setAction(newAction);
			newMenuItem.setIcon(null);
			newMenuItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_N, KeyEvent.CTRL_DOWN_MASK));
		}
		return newMenuItem;
	}
	/**
	 * This method initializes openMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getOpenMenuItem()
	{
		if (openMenuItem == null)
		{
			openMenuItem = new JMenuItem();
			openMenuItem.setAction(openAction);
			openMenuItem.setIcon(null);
			openMenuItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_O, KeyEvent.CTRL_DOWN_MASK));
		}
		return openMenuItem;
	}
	/**
	 * This method initializes recentFilesMenu
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getRecentMenu()
	{
		if (recentFilesMenu == null)
		{
			recentFilesMenu = new JMenu();
			recentFilesMenu.setAction(recentAction);
			recentFilesMenu.setIcon(null);
			JMenuItem clearHistory = new JMenuItem("Clear History");
			clearHistory.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					for (int i = 0; i < recentFiles.size(); i++)
						preferences.remove(RECENT_FILES_STRING + i);
					recentFiles.clear();
				}
			});

			int recentFilesMax = readRecentFilesMax();

			for (int i = 0; i < recentFilesMax; i++)
			{
				String file = preferences.get(RECENT_FILES_STRING + i, "");

				if (!file.equals(""))
				{
					recentFiles.add(file);
				}
				else
				{
					break;
				}
			}
			// made from the list each time it opens, and scrolls when it is taller than the screen
			new MenuScroller(recentFilesMenu, this::recentFilesMenuItems, new javax.swing.JPopupMenu.Separator(), clearHistory);
		}
		return recentFilesMenu;
	}

	/**
	 * This method initializes itemSaveCircuit
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getCloseTrackMenuItem()
	{
		if (closeTrackMenuItem == null)
		{
			closeTrackMenuItem = new JMenuItem("Close");
			closeTrackMenuItem.setToolTipText("Closes the track without opening another one, so you can switch games without reloading it.");
			closeTrackMenuItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_W, KeyEvent.CTRL_DOWN_MASK));
			closeTrackMenuItem.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					closeTrack();
				}
			});
		}
		return closeTrackMenuItem;
	}

	private JMenuItem getItemSaveCircuit()
	{
		if (itemSaveCircuit == null)
		{
			itemSaveCircuit = new JMenuItem();
			itemSaveCircuit.setAction(saveAction);
			itemSaveCircuit.setIcon(null);
			itemSaveCircuit.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_S, KeyEvent.CTRL_DOWN_MASK));
		}
		return itemSaveCircuit;
	}

	/**
	 * This method initializes zoomPlusMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getZoomPlusMenuItem()
	{
		if (zoomPlusMenuItem == null)
		{
			zoomPlusMenuItem = new JMenuItem();
			zoomPlusMenuItem.setAction(zoomPlusAction);
			zoomPlusMenuItem.setIcon(null);
		}
		return zoomPlusMenuItem;
	}
	/**
	 * This method initializes zoomMinusMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getZoomMinusMenuItem()
	{
		if (zoomMinusMenuItem == null)
		{
			zoomMinusMenuItem = new JMenuItem();
			zoomMinusMenuItem.setAction(zoomMinusAction);
			zoomMinusMenuItem.setIcon(null);
		}
		return zoomMinusMenuItem;
	}
	/**
	 * This method initializes zoomOneMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getZoomOneMenuItem()
	{
		if (zoomOneMenuItem == null)
		{
			zoomOneMenuItem = new JMenuItem();
			zoomOneMenuItem.setAction(zoomOneAction);
			zoomOneMenuItem.setIcon(null);
		}
		return zoomOneMenuItem;
	}
	/**
	 * This method initializes segmentMenu
	 *
	 * @return javax.swing.JMenu
	 */
	private JMenu getSegmentMenu()
	{
		if (segmentMenu == null)
		{
			segmentMenu = new JMenu();
			segmentMenu.setText("Segment");
			segmentMenu.add(getAddStraightMenuItem());
			segmentMenu.add(getAddRightMenuItem());
			segmentMenu.add(getAddLeftMenuItem());
			segmentMenu.addSeparator();
			segmentMenu.add(getMoveMenuItem());
			segmentMenu.add(getDeleteMenuItem());
			segmentMenu.add(getSubdivideMenuItem());
			segmentMenu.add(getTaperBorderEndsMenuItem());
			segmentMenu.addSeparator();
			segmentMenu.add(getDumpTextMenuItem());
			segmentMenu.add(getDumpAC3DMenuItem());
		}
		return segmentMenu;
	}
	/**
	 * This method initializes helpMenu
	 *
	 * @return javax.swing.JMenu
	 */
	private JMenu getHelpMenu()
	{
		if (helpMenu == null)
		{
			helpMenu = new JMenu();
			helpMenu.setText("Help");
			helpMenu.add(getAboutMenuItem());
		}
		return helpMenu;
	}
	/**
	 * This method initializes aboutMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getAboutMenuItem()
	{
		if (aboutMenuItem == null)
		{
			aboutMenuItem = new JMenuItem();
			aboutMenuItem.setText("About");
			aboutMenuItem.setAction(helpAction);
		}
		return aboutMenuItem;
	}
	/**
	 * This method initializes addStraightMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getAddStraightMenuItem()
	{
		if (addStraightMenuItem == null)
		{
			addStraightMenuItem = new JMenuItem();
			addStraightMenuItem.setAction(straightAction);
			addStraightMenuItem.setIcon(null);
		}
		return addStraightMenuItem;
	}
	/**
	 * This method initializes addRightMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getAddRightMenuItem()
	{
		if (addRightMenuItem == null)
		{
			addRightMenuItem = new JMenuItem();
			addRightMenuItem.setAction(rightAction);
			addRightMenuItem.setIcon(null);
		}
		return addRightMenuItem;
	}
	/**
	 * This method initializes addLeftMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getAddLeftMenuItem()
	{
		if (addLeftMenuItem == null)
		{
			addLeftMenuItem = new JMenuItem();
			addLeftMenuItem.setAction(leftAction);
			addLeftMenuItem.setIcon(null);
		}
		return addLeftMenuItem;
	}
	/**
	 * This method initializes moveMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getMoveMenuItem()
	{
		if (moveMenuItem == null)
		{
			moveMenuItem = new JMenuItem();
			moveMenuItem.setAction(moveAction);
			moveMenuItem.setIcon(null);
		}
		return moveMenuItem;
	}
	/**
	 * This method initializes subdivideMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getSubdivideMenuItem()
	{
		if (subdivideMenuItem == null)
		{
			subdivideMenuItem = new JMenuItem();
			subdivideMenuItem.setAction(subdivideAction);
			subdivideMenuItem.setIcon(null);
		}
		return subdivideMenuItem;
	}

	private JMenuItem	taperBorderEndsMenuItem;

	/**
	 * Segment &gt; Taper border ends (CSR, experimental): where a curb or a plan border
	 * ends next to a side with no border, a short piece of that side tapers the border
	 * to nothing, so there's no vertical gap where it ends (see utils.circuit.BorderTapering).
	 */
	private JMenuItem getTaperBorderEndsMenuItem()
	{
		if (taperBorderEndsMenuItem == null)
		{
			taperBorderEndsMenuItem = new JMenuItem("Taper border ends");
			taperBorderEndsMenuItem.setToolTipText("<html>CSR, experimental (variable widths): where a curb, a plan border or a wall ends with a width next to a side with no border,<br>"
				+ "split a short piece off that side (twice the border's width long, " + utils.circuit.RoadSurface.TAPER_SHORTEST + " to "
				+ (int) utils.circuit.RoadSurface.TAPER_LONGEST + " m) and taper the border to nothing along it,<br>"
				+ "so the side's edge comes down smoothly instead of leaving a vertical gap (a wall keeps its height and narrows to an edge).<br>A short bare side between two of the same kind is filled.</html>");
			taperBorderEndsMenuItem.addActionListener(e -> taperBorderEnds());
		}
		return taperBorderEndsMenuItem;
	}

	private void taperBorderEnds()
	{
		String title = "Taper border ends";
		if (trackData == null)
		{
			message(title, "There's no track.");
			return;
		}
		if (!getVariableBorderWidth())
		{
			message(title, "Tapered border ends need CSR's version 4 track with the experimental variable widths preference on (borders with start and end widths).");
			return;
		}
		utils.undo.UndoGroup undo = new utils.undo.UndoGroup();
		int[] done = utils.circuit.BorderTapering.apply(this, this::refresh, undo);
		if (undo.isEmpty())
		{
			message(title, "Nothing to taper: no curb, plan border or wall ends with a width next to a side with no border.");
			return;
		}
		utils.undo.Undo.add(undo, "tapering the borders' ends" + (done[0] > 0 ? " and splitting " + done[0] + " segment" + (done[0] == 1 ? "" : "s") : ""));
		documentIsModified = true;
		refresh();
		message(title, done[1] + " side" + (done[1] == 1 ? " tapers" : "s taper") + " a border's end into a side with none"
			+ (done[0] > 0 ? ", " + done[0] + " piece" + (done[0] == 1 ? "" : "s") + " split off for it" : "") + ".");
	}

	/**
	 * This method initializes dumpTextMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getDumpTextMenuItem()
	{
		if (dumpTextMenuItem == null)
		{
			dumpTextMenuItem = new JMenuItem();
			dumpTextMenuItem.setAction(dumpTextAction);
			dumpTextMenuItem.setIcon(null);
		}
		return dumpTextMenuItem;
	}
	/**
	 * This method initializes dumpAC3DMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getDumpAC3DMenuItem()
	{
		if (dumpAC3DMenuItem == null)
		{
			dumpAC3DMenuItem = new JMenuItem();
			dumpAC3DMenuItem.setAction(dumpAC3DAction);
			dumpAC3DMenuItem.setIcon(null);
		}
		return dumpAC3DMenuItem;
	}

	/**
	 * This method initializes deleteMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getDeleteMenuItem()
	{
		if (deleteMenuItem == null)
		{
			deleteMenuItem = new JMenuItem();
			deleteMenuItem.setAction(deleteAction);
			deleteMenuItem.setIcon(null);
		}
		return deleteMenuItem;
	}
	/**
	 * This method initializes showArrowsMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getShowArrowsMenuItem()
	{
		if (showArrowsMenuItem == null)
		{
			showArrowsMenuItem = new JMenuItem();
			showArrowsMenuItem.setAction(showArrowsAction);
			showArrowsMenuItem.setIcon(null);
		}
		return showArrowsMenuItem;
	}

	/**
	 * This method initializes showBackgroundMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getShowBackgroundMenuItem()
	{
		if (showBackgroundMenuItem == null)
		{
			showBackgroundMenuItem = new JMenuItem();
			showBackgroundMenuItem.setAction(showBackgroundAction);
			showBackgroundMenuItem.setIcon(null);
		}
		return showBackgroundMenuItem;
	}

	/**
	 * This method initializes showObjectsMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getShowObjectsMenuItem()
	{
		if (showObjectsMenuItem == null)
		{
			showObjectsMenuItem = new JMenuItem();
			showObjectsMenuItem.setAction(showObjectsAction);
			showObjectsMenuItem.setIcon(null);
		}
		return showObjectsMenuItem;
	}

	/**
	 * This method initializes showReliefsMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getShowReliefsMenuItem()
	{
		if (showReliefsMenuItem == null)
		{
			showReliefsMenuItem = new JMenuItem();
			showReliefsMenuItem.setAction(showReliefsAction);
			showReliefsMenuItem.setIcon(null);
		}
		return showReliefsMenuItem;
	}

	private JMenuItem getView3DMenuItem()
	{
		if (view3DMenuItem == null)
		{
			view3DMenuItem = new JMenuItem();
			view3DMenuItem.setAction(view3DAction);
			view3DMenuItem.setIcon(null);
			view3DMenuItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_3, ActionEvent.CTRL_MASK));
		}
		return view3DMenuItem;
	}

	/** The toolbar button that opens the 3D view, like View > 3D View. */
	private JButton getView3DButton()
	{
		if (view3DButton == null)
		{
			view3DButton = new JButton();
			view3DButton.setAction(view3DAction);
			if (view3DButton.getIcon() != null)
			{
				view3DButton.setText("");
			}
		}
		return view3DButton;
	}

	public final class View3DAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public View3DAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			open3DView();
		}
	}

	/**
	 * Opens the 3D view. It needs the JOGL jars beside the editor's, and OpenGL: when
	 * either is missing the editor carries on without it.
	 */
	private void open3DView()
	{
		// not again until this one is up: a second click would start another window
		view3DAction.setEnabled(false);
		try
		{
			gui.view3d.Track3DWindow.open(this, error -> {
				view3DAction.setEnabled(true);
				if (error != null)
					show3DViewError(error);
			});
		}
		catch (Throwable t)
		{
			view3DAction.setEnabled(true);
			show3DViewError(t);
		}
	}

	/**
	 * Opens the 3D view looking from a place, or moves it there when it's open: the
	 * eye above the track's surface at (x, y), looking level that way.
	 *
	 * @param yaw the way to look, radians from the x axis (the track's frame)
	 */
	public void open3DViewAt(double x, double y, double yaw)
	{
		view3DAction.setEnabled(false);
		try
		{
			gui.view3d.Track3DWindow.open(this, error -> {
				view3DAction.setEnabled(true);
				if (error != null)
					show3DViewError(error);
				else
					gui.view3d.Track3DWindow.lookFromPlace(x, y, yaw);
			});
		}
		catch (Throwable t)
		{
			view3DAction.setEnabled(true);
			show3DViewError(t);
		}
	}

	private void show3DViewError(Throwable t)
	{
		t.printStackTrace();
		// LinkageError: a JOGL jar or its native libraries are missing; GLException: no OpenGL
		String cause = t instanceof LinkageError
			? "It needs gluegen-rt.jar, jogl-all.jar and their natives jars\nin the editor's folder."
			: "The full error is in the console.";
		JOptionPane.showMessageDialog(this,
			"The 3D view can't start.\n\n" + t + "\n\n" + cause,
			"3D View", JOptionPane.ERROR_MESSAGE);
	}

	/**
	 * @return the camera and raceline layer the 3D view last showed the open track
	 *         with, or null to show all of it
	 */
	public String get3DView()
	{
		return view3D != null ? view3D : Properties.getInstance().getView3D();
	}

	/** Keeps the camera and raceline layer of the 3D window that closes, for the next one. */
	public void set3DView(String view3D)
	{
		this.view3D = view3D;
	}

	/** Sets what gives the open 3D window's camera and raceline layer. */
	public void set3DViewSource(Supplier<String> source)
	{
		view3DSource = source;
	}

	public void remove3DViewSource(Supplier<String> source)
	{
		if (view3DSource == source)
			view3DSource = null;
	}

	/** @return the 3D view's camera and raceline layer for the open track now */
	private String current3DView()
	{
		String shown = view3DSource != null ? view3DSource.get() : null;
		return shown != null ? shown : get3DView();
	}

	private JMenuItem getDefaultSurfacesMenuItem()
	{
		if (defaultSurfacesItem == null)
		{
			defaultSurfacesItem = new JMenuItem("Default Surfaces");
			defaultSurfacesItem.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					defaultSurfacesDialog();
				}
			});
		}
		return defaultSurfacesItem;
	}

	private void defaultSurfacesDialog()
	{
		if (defaultSurfacesDialog == null)
		{
			defaultSurfacesDialog = new DefaultSurfacesDialog(this);
			defaultSurfacesDialog.setVisible(true);
		}
	}

	private JMenuItem getDefaultObjectsMenuItem()
	{
		if (defaultObjectsItem == null)
		{
			defaultObjectsItem = new JMenuItem("Default Objects");
			defaultObjectsItem.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					defaultObjectsDialog();
				}
			});
		}
		return defaultObjectsItem;
	}

	private void defaultObjectsDialog()
	{
		if (defaultObjectsDialog == null)
		{
			defaultObjectsDialog = new DefaultObjectsDialog(this);
			defaultObjectsDialog.setVisible(true);
		}
	}

	/**
	 * This method initializes editMenu
	 *
	 * @return javax.swing.JMenu
	 */
	private JMenu getEditMenu()
	{
		if (editMenu == null)
		{
			editMenu = new JMenu();
			editMenu.setText("Edit");
			editMenu.add(getUndoMenuItem());
			editMenu.add(getRedoMenuItem());
			editMenu.addSeparator();
			editTrackEdgesItem = new JCheckBoxMenuItem("Edit track edges", editTrackEdges);
			editTrackEdgesItem.setToolTipText("<html>Handles on the track's edges where each segment starts: drag one along its line across the track to change<br>"
				+ "the half width there (the end of the segment before and the start of the one after). Right-click one to snap it to<br>"
				+ "the OpenStreetMap road edge. Needs variable track widths (CSR's version 4 file).</html>");
			editTrackEdgesItem.addActionListener(e -> {
				if (editTrackEdgesItem.isSelected() && !getVariableTrackWidth())
				{
					editTrackEdgesItem.setSelected(false);
					JOptionPane.showMessageDialog(this, "The track's widths can change along it only with variable track widths (CSR's version 4 file).",
						"Edit track edges", JOptionPane.INFORMATION_MESSAGE);
					return;
				}
				setEditTrackEdges(editTrackEdgesItem.isSelected());
			});
			editMenu.insert(editTrackEdgesItem, 3);
			editMenu.insertSeparator(4);
			JMenuItem preferenceItem = new JMenuItem("Preferences");
			preferenceItem.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					newPreferencesDialog();
				}
			});
			editMenu.add(preferenceItem);
		}
		return editMenu;
	}

	/** where an earlier version saved the e-mail given for Portugal's DGT data centre: taken out at start */
	private static final String	DGT_EMAIL	= "DgtEmail";
	/** the DGT account saved on this computer when the user asks (utils.SavedLogin: the password in the system's protected storage) */
	private final utils.SavedLogin	dgtSaved	= new utils.SavedLogin(preferences, utils.geo.Dgt.SAVED_AS);
	/** whether to save the account being signed in with once the DGT accepts it (asked on OK); null: nothing to do */
	private volatile Boolean		dgtSave;

	/** The DGT accepted the account: saved on this computer when the user asked for it. */
	private void dgtAccepted(String email, String password)
	{
		Boolean save = dgtSave;
		dgtSave = null;
		if (!Boolean.TRUE.equals(save) || dgtSaved.save(email, password))
			return;
		SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this, "The DGT account couldn't be saved on this computer: you'll be asked for it again next time.",
			"Sign in to the DGT data centre", JOptionPane.WARNING_MESSAGE));
	}

	/**
	 * Asks for the free DGT account Portugal's LIDAR terrain needs (Dgt.login): the one
	 * saved on this computer if there is one (and it wasn't just refused), else asked
	 * for, with the choice on OK to save it (once the DGT accepts it). Dgt keeps it in
	 * memory for the rest of the run. Called from the elevation download's thread, or
	 * this one.
	 * @return { e-mail, password }, or null if the user won't sign in
	 */
	private String[] askDgtAccount(String problem)
	{
		dgtSave = null;
		if (problem == null && dgtSaved.saved())
		{
			String[] saved = dgtSaved.load();
			if (saved != null)
				return saved;
		}
		final String[][] answer = { null };
		Runnable ask = () -> {
			String known = utils.geo.Dgt.email() != null ? utils.geo.Dgt.email() : dgtSaved.email();
			javax.swing.JTextField email = new javax.swing.JTextField(known != null ? known : "", 28);
			javax.swing.JPasswordField password = new javax.swing.JPasswordField(28);
			JPanel panel = new JPanel(new java.awt.GridBagLayout());
			java.awt.GridBagConstraints g = new java.awt.GridBagConstraints();
			g.gridx = 0;
			g.gridy = 0;
			g.gridwidth = 2;
			g.anchor = java.awt.GridBagConstraints.WEST;
			g.insets = new java.awt.Insets(0, 0, 8, 0);
			panel.add(new javax.swing.JLabel("<html>Portugal's 0.5 m LIDAR terrain comes from the DGT data centre, which needs a free account.<br>"
				+ "Make one at " + utils.geo.Dgt.REGISTER + " and confirm its e-mail, then sign in here.<br>"
				+ "The password is sent only to the DGT's sign-in page. Once the DGT accepts them, the e-mail and password<br>"
				+ "are kept while the editor runs, so you aren't asked again, and saved on this computer if you choose to."
				+ (problem == null ? "" : "<br><br><b>" + problem.replace("&", "&amp;").replace("<", "&lt;") + "</b>") + "</html>"), g);
			g.gridwidth = 1;
			g.insets = new java.awt.Insets(2, 0, 2, 6);
			g.gridy = 1;
			panel.add(new javax.swing.JLabel("E-mail:"), g);
			g.gridx = 1;
			panel.add(email, g);
			g.gridx = 0;
			g.gridy = 2;
			panel.add(new javax.swing.JLabel("Password:"), g);
			g.gridx = 1;
			panel.add(password, g);
			// the password shown while ticked, as typed
			final char hidden = password.getEchoChar();
			javax.swing.JCheckBox show = new javax.swing.JCheckBox("Show password");
			show.addActionListener(e -> password.setEchoChar(show.isSelected() ? (char) 0 : hidden));
			g.gridy = 3;
			panel.add(show, g);
			if (!email.getText().isEmpty())
				password.addAncestorListener(new javax.swing.event.AncestorListener()
				{
					public void ancestorAdded(javax.swing.event.AncestorEvent e)
					{
						password.requestFocusInWindow();
					}

					public void ancestorRemoved(javax.swing.event.AncestorEvent e)
					{
					}

					public void ancestorMoved(javax.swing.event.AncestorEvent e)
					{
					}
				});
			int choice = JOptionPane.showConfirmDialog(this, panel, "Sign in to the DGT data centre", JOptionPane.OK_CANCEL_OPTION,
				JOptionPane.PLAIN_MESSAGE);
			char[] typed = password.getPassword();
			if (choice == JOptionPane.OK_OPTION && !email.getText().trim().isEmpty() && typed.length > 0)
			{
				answer[0] = new String[] { email.getText().trim(), new String(typed) };
				// saved once the DGT accepts it, if wanted; not: one saved before taken out
				if (utils.SavedLogin.available())
				{
					int save = JOptionPane.showConfirmDialog(this, "Save the e-mail and password on this computer, so you aren't asked for them again?\n"
						+ "The password is saved " + utils.SavedLogin.where() + ",\nonce the DGT accepts it.",
						"Save password", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
					dgtSave = save == JOptionPane.YES_OPTION;
					if (save == JOptionPane.NO_OPTION && dgtSaved.saved())
						dgtSaved.forget();
				}
			}
			java.util.Arrays.fill(typed, ' ');
		};
		if (SwingUtilities.isEventDispatchThread())
			ask.run();
		else
			try
			{
				SwingUtilities.invokeAndWait(ask);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
				return null;
			}
			catch (java.lang.reflect.InvocationTargetException e)
			{
				return null;
			}
		return answer[0];
	}

	/**
	 * the image sources' keys (by what they're saved as, Imagery.Key.savedAs) to save
	 * once their service accepts them (asked on OK)
	 */
	private final transient Set<String>	keysToSave	= java.util.concurrent.ConcurrentHashMap.newKeySet();

	/**
	 * An image source's service accepted its key: saved on this computer when the user
	 * asked for it.
	 *
	 * @param key the service's key
	 * @param value the key itself
	 */
	private void imageryKeyAccepted(utils.geo.Imagery.Key key, String value)
	{
		if (!keysToSave.remove(key.savedAs) || new utils.SavedLogin(preferences, key.savedAs).save(utils.geo.Imagery.Key.SAVED_ACCOUNT, value))
			return;
		SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this,
			"The key couldn't be saved on this computer: you'll be asked for it again next time.", key.service + " key", JOptionPane.WARNING_MESSAGE));
	}

	/**
	 * Asks for the free key an image source needs (Imagery.Key.asker: Finland's NLS's):
	 * the one saved on this computer if there is one (and it wasn't just refused),
	 * else asked for, with the choice on OK to save it (once its service accepts it).
	 * Imagery keeps it in memory for the rest of the run. Called from the image
	 * download's thread, or this one.
	 *
	 * @param key the service's key
	 * @param problem why it's asked again (the last was refused), or null
	 * @return the key, or null if the user won't give one
	 */
	private String askImageryKey(utils.geo.Imagery.Key key, String problem)
	{
		keysToSave.remove(key.savedAs);
		utils.SavedLogin saved = new utils.SavedLogin(preferences, key.savedAs);
		if (problem == null && saved.saved())
		{
			String[] account = saved.load();
			if (account != null)
				return account[1];
		}
		final String[] answer = { null };
		Runnable ask = () -> {
			javax.swing.JPasswordField field = new javax.swing.JPasswordField(36);
			JPanel panel = new JPanel(new java.awt.GridBagLayout());
			java.awt.GridBagConstraints g = new java.awt.GridBagConstraints();
			g.gridx = 0;
			g.gridy = 0;
			g.gridwidth = 2;
			g.anchor = java.awt.GridBagConstraints.WEST;
			g.insets = new java.awt.Insets(0, 0, 8, 0);
			panel.add(new javax.swing.JLabel("<html>" + key.service + "'s images need a free key: make one as " + key.register
				+ " says,<br>then paste it here. The key is sent only to the service's own address. Once the service accepts it,<br>"
				+ "the key is kept while the editor runs, so you aren't asked again, and saved on this computer if you choose to."
				+ (problem == null ? "" : "<br><br><b>" + problem.replace("&", "&amp;").replace("<", "&lt;") + "</b>") + "</html>"), g);
			g.gridwidth = 1;
			g.insets = new java.awt.Insets(2, 0, 2, 6);
			g.gridy = 1;
			panel.add(new javax.swing.JLabel("Key:"), g);
			g.gridx = 1;
			panel.add(field, g);
			// the key shown while ticked, as typed
			final char hidden = field.getEchoChar();
			javax.swing.JCheckBox show = new javax.swing.JCheckBox("Show key");
			show.addActionListener(e -> field.setEchoChar(show.isSelected() ? (char) 0 : hidden));
			g.gridy = 2;
			panel.add(show, g);
			int choice = JOptionPane.showConfirmDialog(this, panel, key.service + " key", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
			char[] typed = field.getPassword();
			String value = new String(typed).trim();
			java.util.Arrays.fill(typed, ' ');
			if (choice == JOptionPane.OK_OPTION && !value.isEmpty())
			{
				answer[0] = value;
				// saved once its service accepts it, if wanted; not: one saved before taken out
				if (utils.SavedLogin.available())
				{
					int save = JOptionPane.showConfirmDialog(this, "Save the key on this computer, so you aren't asked for it again?\n"
						+ "It's saved " + utils.SavedLogin.where() + ",\nonce the service accepts it.", "Save key", JOptionPane.YES_NO_OPTION,
						JOptionPane.QUESTION_MESSAGE);
					if (save == JOptionPane.YES_OPTION)
						keysToSave.add(key.savedAs);
					else if (save == JOptionPane.NO_OPTION && saved.saved())
						saved.forget();
				}
			}
		};
		if (SwingUtilities.isEventDispatchThread())
			ask.run();
		else
			try
			{
				SwingUtilities.invokeAndWait(ask);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
				return null;
			}
			catch (java.lang.reflect.InvocationTargetException e)
			{
				return null;
			}
		return answer[0];
	}

	private void newPreferencesDialog()
	{
		PreferencesDialog preferencesDialog = new PreferencesDialog(this);
		preferencesDialog.setVisible(true);
		if (PreferencesDialog.APPROVE)
		{
			String oldDataDirectory = getDataDirectory();
			// the open track is read again the way the new game reads it (sides, units,
			// graphic objects, the version), after saving or discarding its changes
			GameType newGame = preferencesDialog.getGameType();
			File trackFile = null;
			if (newGame != gameType && trackData != null)
			{
				trackFile = currentTrackFile();
				if (!confirmGameChange(newGame, trackFile))
				{
					newGame = gameType;
					trackFile = null;
				}
			}
			// the game first, so the directories the old preferences keep are its own
			setGameType(newGame);
			for (GameType game : GameType.values())
			{
				String[] values = preferencesDialog.getDirectories(game);
				for (int i = 0; i < values.length; i++)
					setDirectory(game, i, values[i]);
			}
			setRecentFilesMax(preferencesDialog.getRecentFilesMax());
			setInteractiveFixes(preferencesDialog.getInteractiveFixes());
			setCursorCoordinates(preferencesDialog.getCursorCoordinates());
			setCursorNames(preferencesDialog.getCursorNames());
			setColorLegend(preferencesDialog.getColorLegend());
			setCheckDefaultObjects(preferencesDialog.getCheckDefaultObjects());
			setSpeedDreamsAccWithAccc(preferencesDialog.getSpeedDreamsAccWithAccc());
			// (redrawn below: the track's widths, the borders, and the segment dialog's
			// fields for them)
			boolean oldVariableWidth = getVariableTrackWidth();
			setVariableBorderWidthPreference(preferencesDialog.getVariableBorderWidth());
			readDefaultSurfaces();
			readDefaultObjects();
			// an open Default Surfaces or Default Objects window shows the new ones
			String dataDirectory = getDataDirectory();
			if (oldDataDirectory == null ? dataDirectory != null : !oldDataDirectory.equals(dataDirectory))
			{
				if (defaultSurfacesDialog != null)
					defaultSurfacesDialog.refresh();
				if (defaultObjectsDialog != null)
					defaultObjectsDialog.refresh();
			}
			if (trackFile != null)
				readFile(trackFile);
			else if (trackData != null && oldVariableWidth != getVariableTrackWidth())
				// a track not saved yet (an import): its heights with the widths it's built with now
				trackData.calculateSegmentValues(this);
			view.redrawCircuit();
			if (view.segmentParamDialog != null)
				view.segmentParamDialog.refresh();
		}
	}

	/** @return the open track's xml file */
	private File currentTrackFile()
	{
		String path = Properties.getInstance().getPath();
		String trackName = path.substring(path.lastIndexOf(sep) + 1);
		return new File(path + sep + trackName + ".xml");
	}

	/**
	 * Asks what to do with the open track's unsaved changes before it is read again
	 * for another game. The changes are saved for the game they were made for.
	 *
	 * @return true to change the game and read the track again, false to keep the game
	 */
	private boolean confirmGameChange(GameType newGame, File trackFile)
	{
		if (!documentIsModified && trackFile.exists())
			return true;

		String message = "Changing the game to " + newGame.getName() + " reads the track again, the way " +
			newGame.getName() + " reads it.\nThe track has unsaved changes.";
		String[] options = trackFile.exists()
			? new String[] {"Save and Change", "Discard Changes and Change", "Cancel"}
			: new String[] {"Save and Change", "Cancel"};
		int choice = JOptionPane.showOptionDialog(this, message, "Change Game",
			JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
		if (choice == 0)
			return saveProject();
		return choice == 1 && options.length == 3;
	}

	/**
	 * This method initializes undoMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getUndoMenuItem()
	{
		if (undoMenuItem == null)
		{
			undoMenuItem = new JMenuItem();
			undoMenuItem.setAction(undoAction);
			undoMenuItem.setIcon(null);
			undoMenuItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Z, KeyEvent.CTRL_DOWN_MASK));
		}
		return undoMenuItem;
	}
	/**
	 * This method initializes redoMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getRedoMenuItem()
	{
		if (redoMenuItem == null)
		{
			redoMenuItem = new JMenuItem();
			redoMenuItem.setAction(redoAction);
			redoMenuItem.setIcon(null);
			redoMenuItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Y, KeyEvent.CTRL_DOWN_MASK));
		}
		return redoMenuItem;
	}
	/**
	 * This method initializes importMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenu getImportMenu()
	{
		if (importMenu == null)
		{
			importMenu = new JMenu();
			importMenu.setText("Import");
			importMenu.add(getImportMenuItem());
			JMenuItem osmTrack = new JMenuItem("Track from OpenStreetMap...");
			// (its tooltip is set for the mode in updateExperimentalTools)
			osmTrack.addActionListener(e -> importOsmTrack());
			importMenu.add(osmTrack);
			osmTrackMenuItem = osmTrack;
			JMenuItem barriers = new JMenuItem("Features from OpenStreetMap...");
			barriers.setToolTipText("<html>What OpenStreetMap has on and beside the track (where its Georeference puts it): its walls, guard rails, "
				+ "tyre walls and fences<br>(the sides they're beside get their widths and barrier from them), the outline of its surface, its kerbs, "
				+ "run-offs<br>and the ground beside it, marshal posts, buildings and trees</html>");
			barriers.addActionListener(e -> importFeatures(false));
			importMenu.add(barriers);
			featuresMenuItem = barriers;
			JMenuItem pits = new JMenuItem(OsmPitsDialog.TITLE + "...");
			pits.setToolTipText("<html>What OpenStreetMap has for the pits beside the track (from the raceways the track was imported from):<br>"
				+ "where the pit lane leaves and joins the track, where the pits are, the lane's width, how many pits, the speed limit.<br>"
				+ "Shown in words and on the map; it doesn't change the track.</html>");
			pits.addActionListener(e -> importPits());
			importMenu.add(pits);
			pitsMenuItem = pits;
			updateExperimentalTools();
		}
		return importMenu;
	}
	/**
	 * This method initializes importMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	public JMenuItem getImportMenuItem()
	{
		if (importMenuItem == null)
		{
			importMenuItem = new JMenuItem();
			importMenuItem.setAction(importAction);
			importMenuItem.setIcon(null);
		}
		return importMenuItem;
	}
	/**
	 * This method initializes exportMenu
	 *
	 * @return javax.swing.JMenu
	 */
	private JMenu getExportMenu()
	{
		if (exportMenu == null)
		{
			exportMenu = new JMenu();
			exportMenu.setText("Export");
			exportMenu.add(getExportAllMenuItem());
			exportMenu.add(getExportAllACCMenuItem());
			exportMenu.add(getExportAllACCWithRacelineMenuItem());
			exportMenu.add(accSeparator);
			exportMenu.add(getExportACCMenuItem());
			exportMenu.add(getExportACCWithRacelineMenuItem());
			exportMenu.addSeparator();
			exportMenu.add(getExportMenuItem());
			exportMenu.addSeparator();
			exportMenu.add(getExportAC3MenuItem());
			exportMenu.add(getExportAC3E0MenuItem());
			exportMenu.add(getExportAC3E1MenuItem());
			exportMenu.add(getExportAC3E2MenuItem());
			exportMenu.add(getExportAC3E3MenuItem());
			exportMenu.add(getExportAC3E4MenuItem());
			exportMenu.add(getExportAC3RacelineMenuItem());
			exportMenu.addSeparator();
			exportMenu.add(new JMenuItem(trackMapAction));
			updateExportMenu();
		}
		return exportMenu;
	}
	/**
	 * This method initializes exportMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	public JMenuItem getExportMenuItem()
	{
		if (exportMenuItem == null)
		{
			exportMenuItem = new JMenuItem();
			exportMenuItem.setAction(exportAction);
			exportMenuItem.setIcon(null);
		}
		return exportMenuItem;
	}
	/**
	 * This method initializes exportAllMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getExportAllMenuItem()
	{
		if (exportAllMenuItem == null)
		{
			exportAllMenuItem = new JMenuItem();
			exportAllMenuItem.setAction(allAction);
			exportAllMenuItem.setIcon(null);
		}
		return exportAllMenuItem;
	}
	/**
	 * The acc exports are for every game: Speed Dreams trackgen makes acc files itself,
	 * the others' accc makes them from trackgen's ac files.
	 */
	private void updateExportMenu()
	{
		boolean acc = true;

		getExportAllACCMenuItem().setVisible(acc);
		getExportAllACCWithRacelineMenuItem().setVisible(acc);
		accSeparator.setVisible(acc);
		getExportACCMenuItem().setVisible(acc);
		getExportACCWithRacelineMenuItem().setVisible(acc);
		trackMapAction.update();
	}
	/**
	 * This method initializes exportAllACCMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getExportAllACCMenuItem()
	{
		if (exportAllACCMenuItem == null)
		{
			exportAllACCMenuItem = new JMenuItem();
			exportAllACCMenuItem.setAction(allAccAction);
			exportAllACCMenuItem.setIcon(null);
		}
		return exportAllACCMenuItem;
	}
	/**
	 * This method initializes exportAllACCWithRacelineMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getExportAllACCWithRacelineMenuItem()
	{
		if (exportAllACCWithRacelineMenuItem == null)
		{
			exportAllACCWithRacelineMenuItem = new JMenuItem();
			exportAllACCWithRacelineMenuItem.setAction(allAccWithRacelineAction);
			exportAllACCWithRacelineMenuItem.setIcon(null);
		}
		return exportAllACCWithRacelineMenuItem;
	}
	/**
	 * This method initializes exportAC3MenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getExportACCMenuItem()
	{
		if (exportACCMenuItem == null)
		{
			exportACCMenuItem = new JMenuItem();
			exportACCMenuItem.setAction(accAction);
			exportACCMenuItem.setIcon(null);
		}
		return exportACCMenuItem;
	}
	/**
	 * This method initializes exportACCWithRacelineMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getExportACCWithRacelineMenuItem()
	{
		if (exportACCWithRacelineMenuItem == null)
		{
			exportACCWithRacelineMenuItem = new JMenuItem();
			exportACCWithRacelineMenuItem.setAction(accWithRacelineAction);
			exportACCWithRacelineMenuItem.setIcon(null);
		}
		return exportACCWithRacelineMenuItem;
	}
	/**
	 * This method initializes exportAC3MenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getExportAC3MenuItem()
	{
		if (exportAC3MenuItem == null)
		{
			exportAC3MenuItem = new JMenuItem();
			exportAC3MenuItem.setAction(ac3Action);
			exportAC3MenuItem.setIcon(null);
		}
		return exportAC3MenuItem;
	}
	/**
	 * This method initializes exportAC3E0MenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getExportAC3E0MenuItem()
	{
		if (exportAC3E0MenuItem == null)
		{
			exportAC3E0MenuItem = new JMenuItem();
			exportAC3E0MenuItem.setAction(ac3E0Action);
			exportAC3E0MenuItem.setIcon(null);
		}
		return exportAC3E0MenuItem;
	}

	/**
	 * This method initializes exportAC3E1MenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getExportAC3E1MenuItem()
	{
		if (exportAC3E1MenuItem == null)
		{
			exportAC3E1MenuItem = new JMenuItem();
			exportAC3E1MenuItem.setAction(ac3E1Action);
			exportAC3E1MenuItem.setIcon(null);
		}
		return exportAC3E1MenuItem;
	}

	/**
	 * This method initializes exportAC3E2MenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getExportAC3E2MenuItem()
	{
		if (exportAC3E2MenuItem == null)
		{
			exportAC3E2MenuItem = new JMenuItem();
			exportAC3E2MenuItem.setAction(ac3E2Action);
			exportAC3E2MenuItem.setIcon(null);
		}
		return exportAC3E2MenuItem;
	}

	/**
	 * This method initializes exportAC3E3MenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getExportAC3E3MenuItem()
	{
		if (exportAC3E3MenuItem == null)
		{
			exportAC3E3MenuItem = new JMenuItem();
			exportAC3E3MenuItem.setAction(ac3E3Action);
			exportAC3E3MenuItem.setIcon(null);
		}
		return exportAC3E3MenuItem;
	}

	/**
	 * This method initializes exportAC3E4MenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getExportAC3E4MenuItem()
	{
		if (exportAC3E4MenuItem == null)
		{
			exportAC3E4MenuItem = new JMenuItem();
			exportAC3E4MenuItem.setAction(ac3E4Action);
			exportAC3E4MenuItem.setIcon(null);
		}
		return exportAC3E4MenuItem;
	}

	/**
	 * This method initializes exportAC3RacelineMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getExportAC3RacelineMenuItem()
	{
		if (exportAC3RacelineMenuItem == null)
		{
			exportAC3RacelineMenuItem = new JMenuItem();
			exportAC3RacelineMenuItem.setAction(ac3RacelineAction);
			exportAC3RacelineMenuItem.setIcon(null);
		}
		return exportAC3RacelineMenuItem;
	}

	/**
	 * This method initializes propertiesMenuItem
	 *
	 * @return javax.swing.JMenuItem
	 */
	private JMenuItem getPropertiesMenuItem()
	{
		if (propertiesMenuItem == null)
		{
			propertiesMenuItem = new JMenuItem();
			propertiesMenuItem.setAction(propertiesAction);
			propertiesMenuItem.setIcon(null);
		}
		return propertiesMenuItem;
	}

	/**
	 * This method initializes undoButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getUndoButton()
	{
		if (undoButton == null)
		{
			undoButton = new JButton();
			undoButton.setAction(undoAction);
			if (undoButton.getIcon() != null)
			{
				undoButton.setText("");
			}
		}
		return undoButton;
	}

	/**
	 * This method initializes redoButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getRedoButton()
	{
		if (redoButton == null)
		{
			redoButton = new JButton();
			redoButton.setAction(redoAction);
			if (redoButton.getIcon() != null)
			{
				redoButton.setText("");
			}
		}
		return redoButton;
	}

	/**
	 * This method initializes deleteButton
	 *
	 * @return javax.swing.JToggleButton
	 */
	private JToggleButton getToggleButtonDelete()
	{
		if (toggleButtonDelete == null)
		{
			toggleButtonDelete = new JToggleButton();
			toggleButtonDelete.setAction(deleteAction);
			if (toggleButtonDelete.getIcon() != null)
			{
				toggleButtonDelete.setText("");
			}
		}
		return toggleButtonDelete;
	}

	/**
	 * This method initializes toggleButtonSubdivide
	 *
	 * @return javax.swing.JToggleButton
	 */
	private JToggleButton getToggleButtonSubdivide()
	{
		if (toggleButtonSubdivide == null)
		{
			toggleButtonSubdivide = new JToggleButton();
			toggleButtonSubdivide.setAction(subdivideAction);
			if (toggleButtonSubdivide.getIcon() != null)
			{
				toggleButtonSubdivide.setText("");
			}
		}
		return toggleButtonSubdivide;
	}

	private JToggleButton getToggleButtonCreateStraightSegment()
	{
		if (toggleButtonCreateStraightSegment == null)
		{
			toggleButtonCreateStraightSegment = new JToggleButton();
			toggleButtonCreateStraightSegment.setAction(straightAction);
			if (toggleButtonCreateStraightSegment.getIcon() != null)
			{
				toggleButtonCreateStraightSegment.setText("");
			}
		}
		return toggleButtonCreateStraightSegment;
	}

	private JToggleButton getToggleButtonCreateRightSegment()
	{
		if (toggleButtonCreateRightSegment == null)
		{
			toggleButtonCreateRightSegment = new JToggleButton();
			toggleButtonCreateRightSegment.setAction(rightAction);
			if (toggleButtonCreateRightSegment.getIcon() != null)
			{
				toggleButtonCreateRightSegment.setText("");
			}
		}
		return toggleButtonCreateRightSegment;
	}

	private JToggleButton getToggleButtonCreateLeftSegment()
	{
		if (toggleButtonCreateLeftSegment == null)
		{
			toggleButtonCreateLeftSegment = new JToggleButton();
			toggleButtonCreateLeftSegment.setAction(leftAction);
			if (toggleButtonCreateLeftSegment.getIcon() != null)
			{
				toggleButtonCreateLeftSegment.setText("");
			}
		}
		return toggleButtonCreateLeftSegment;
	}
	/**
	 * This method initializes moveButton
	 *
	 * @return javax.swing.JButton
	 */
	private JToggleButton getMoveButton()
	{
		if (moveButton == null)
		{
			moveButton = new JToggleButton();
			moveButton.setAction(moveAction);
			if (moveButton.getIcon() != null)
			{
				moveButton.setText("");
			}
		}
		return moveButton;
	}
	/**
	 * This method initializes showArrowsButton
	 *
	 * @return javax.swing.JButton
	 */
	private JToggleButton getShowArrowsButton()
	{
		if (showArrowsButton == null)
		{
			showArrowsButton = new JToggleButton();
			showArrowsButton.setAction(showArrowsAction);
			if (showArrowsButton.getIcon() != null)
			{
				showArrowsButton.setText("");
			}
		}
		return showArrowsButton;
	}
	/**
	 * This method initializes showBackgroundButton
	 *
	 * @return javax.swing.JButton
	 */
	private JToggleButton getShowBackgroundButton()
	{
		if (showBackgroundButton == null)
		{
			showBackgroundButton = new JToggleButton();
			showBackgroundButton.setAction(showBackgroundAction);
			// pressed while an image is shown: there is none at startup
			showBackgroundButton.setSelected(view != null && view.isShowBackground() && view.hasBackgroundImage());
			if (showBackgroundButton.getIcon() != null)
			{
				showBackgroundButton.setText("");
			}
		}
		return showBackgroundButton;
	}
	/**
	 * This method initializes showObjectsButton
	 *
	 * @return javax.swing.JButton
	 */
	private JToggleButton getShowObjectsButton()
	{
		if (showObjectsButton == null)
		{
			showObjectsButton = new JToggleButton();
			showObjectsButton.setAction(showObjectsAction);
			if (showObjectsButton.getIcon() != null)
			{
				showObjectsButton.setText("");
			}
		}
		return showObjectsButton;
	}
	/**
	 * This method initializes showReliefsButton
	 *
	 * @return javax.swing.JButton
	 */
	private JToggleButton getShowCamerasButton()
	{
		if (showCamerasButton == null)
		{
			showCamerasButton = new JToggleButton();
			showCamerasButton.setAction(showCamerasAction);
			if (showCamerasButton.getIcon() != null)
			{
				showCamerasButton.setText("");
			}
		}
		return showCamerasButton;
	}

	private JToggleButton getShowReliefsButton()
	{
		if (showReliefsButton == null)
		{
			showReliefsButton = new JToggleButton();
			showReliefsButton.setAction(showReliefsAction);
			if (showReliefsButton.getIcon() != null)
			{
				showReliefsButton.setText("");
			}
		}
		return showReliefsButton;
	}
	/**
	 * This method initializes newButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getNewButton()
	{
		if (newButton == null)
		{
			newButton = new JButton();
			newButton.setAction(newAction);
			if (newButton.getIcon() != null)
			{
				newButton.setText("");
			}
		}
		return newButton;
	}
	/**
	 * This method initializes saveButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getSaveButton()
	{
		if (saveButton == null)
		{
			saveButton = new JButton();
			saveButton.setAction(saveAction);
			if (saveButton.getIcon() != null)
			{
				saveButton.setText("");
			}
		}
		return saveButton;
	}
	/**
	 * This method initializes openButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getOpenButton()
	{
		if (openButton == null)
		{
			openButton = new JButton();
			openButton.setAction(openAction);
			if (openButton.getIcon() != null)
			{
				openButton.setText("");
			}
		}
		return openButton;
	}
	/**
	 * This method initializes helpButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getHelpButton()
	{
		if (helpButton == null)
		{
			helpButton = new JButton();
			helpButton.setAction(helpAction);
			if (helpButton.getIcon() != null)
			{
				helpButton.setText("");
			}
		}
		return helpButton;
	}
	/**
	 * This method initializes checkButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getCheckButton()
	{
		if (checkButton == null)
		{
			checkButton = new JButton();
			checkButton.setAction(checkAction);
			if (checkButton.getIcon() != null)
			{
				checkButton.setText("");
			}
		}
		return checkButton;
	}
	/**
	 * This method initializes finishLineToggleButton
	 *
	 * @return javax.swing.JButton
	 */
	private JToggleButton getFinishLineToggleButton()
	{
		if (finishLineToggleButton == null)
		{
			finishLineToggleButton = new JToggleButton();
			finishLineToggleButton.setAction(finishLineAction);
			if (finishLineToggleButton.getIcon() != null)
			{
				finishLineToggleButton.setText("");
			}
		}
		return finishLineToggleButton;
	}
	/**
	 * This method initializes propertiesButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getPropertiesButton()
	{
		if (propertiesButton == null)
		{
			propertiesButton = new JButton();
			propertiesButton.setAction(propertiesAction);
			if (propertiesButton.getIcon() != null)
			{
				propertiesButton.setText("");
			}
		}
		return propertiesButton;
	}
	/**
	 * This method initializes jContentPane
	 *
	 * @return javax.swing.JPanel
	 */
	private JPanel getJContentPane()
	{
		if (jContentPane == null)
		{
			jContentPane = new JPanel();
			jContentPane.setLayout(new BorderLayout());
			jContentPane.add(mainScrollPane, BorderLayout.CENTER);
			jContentPane.add(getJToolBar(), BorderLayout.NORTH);
			//jContentPane.add(getDeltaPanel(), BorderLayout.SOUTH);
		}
		return jContentPane;
	}

//	private DeltaPanel getDeltaPanel()
//	{
//	    if (deltaPanel == null)
//		{
//	        deltaPanel = new DeltaPanel();
//	        //deltaPanel.setBorder(javax.swing.BorderFactory.createBevelBorder(BevelBorder.LOWERED));
//	        //deltaPanel.setBackground(new Color(0,204,204));
//	        deltaPanel.setPreferredSize(new Dimension(140,24));
//		}
//		return deltaPanel;
//	}

	protected boolean canClose()
	{
		boolean close = canCloseTrack();
		// a save writes the view with the project; otherwise keep a changed view
		if (close && !documentIsModified)
			saveViewIfChanged();
		return close;
	}

	private boolean canCloseTrack()
	{
		if (documentIsModified)
		{
			// ask whether to save or not
			int Res = JOptionPane.showConfirmDialog(this, "The circuit was modified. Do you want to save it ?",
					"Closing circuit", JOptionPane.YES_NO_CANCEL_OPTION);
			// closing the dialog (Esc or the window's X) also means cancel
			if (Res == JOptionPane.CANCEL_OPTION || Res == JOptionPane.CLOSED_OPTION)
			{
				// can't close
				return false;
			} else if (Res == JOptionPane.YES_OPTION)
			{
				// save, and only close if the save worked
				return saveProject();
			} else
			{
				// don't save, but can close (and keep the view)
				saveViewIfChanged();
				return true;
			}
		} else
		{
			// can close
			return true;
		}
	}

	void buttonZoomPlus_actionPerformed(ActionEvent e)
	{
		view.incZoomFactor();
		view.redrawCircuit();
	}

	void buttonZoomMinus_actionPerformed(ActionEvent e)
	{
		view.decZoomFactor();
		view.redrawCircuit();
	}

	void buttonZoomOne_actionPerformed(ActionEvent e)
	{
		view.fitToWindow();
		view.redrawCircuit();
	}

	void checkButtons(JToggleButton button, int state)
	{
		if (button == null)
			return;

		if (button.isSelected())
		{
			view.setState(state);

			if (toggleButtonCreateStraightSegment != button)
				toggleButtonCreateStraightSegment.setSelected(false);
			if (toggleButtonCreateLeftSegment != button)
				toggleButtonCreateLeftSegment.setSelected(false);
			if (toggleButtonCreateRightSegment != button)
				toggleButtonCreateRightSegment.setSelected(false);
			if (getMoveButton() != button)
				getMoveButton().setSelected(false);
			if (toggleButtonDelete != button)
				toggleButtonDelete.setSelected(false);
			if (toggleButtonSubdivide != button)
				toggleButtonSubdivide.setSelected(false);
		} else
		{
			view.setState(CircuitView.STATE_NONE);
		}
	}

	void toggleButtonCreateStraightSegment_actionPerformed(ActionEvent e)
	{
		checkButtons(toggleButtonCreateStraightSegment, CircuitView.STATE_CREATE_STRAIGHT);
	}

	void toggleButtonCreateLeftSegment_actionPerformed(ActionEvent e)
	{
		checkButtons(toggleButtonCreateLeftSegment, CircuitView.STATE_CREATE_LEFT_SEGMENT);
	}

	void toggleButtonCreateRightSegment_actionPerformed(ActionEvent e)
	{
		checkButtons(toggleButtonCreateRightSegment, CircuitView.STATE_CREATE_RIGHT_SEGMENT);
	}

	void toggleButtonMoveSegments_actionPerformed(ActionEvent e)
	{
		checkButtons(getMoveButton(), CircuitView.STATE_MOVE_SEGMENTS);
	}

	void toggleButtonDelete_actionPerformed(ActionEvent e)
	{
		checkButtons(toggleButtonDelete, CircuitView.STATE_DELETE);
	}

	void toggleButtonShowArrow_actionPerformed(ActionEvent e)
	{
		//view.showArrows(getShowArrowsButton().isSelected());
	}

	void buttonUndo_actionPerformed(ActionEvent e)
	{
		String what = Undo.undoDescription();
		try
		{
			undoneOrRedone(Undo.undo());
		}
		catch (RuntimeException ex)
		{
			ex.printStackTrace();
			message("Undo", "Couldn't undo " + (what == null ? "the last change" : what) + ": " + ex
				+ "\nIt's still the change to undo. The track may be partly changed: check it before saving.");
		}
		view.redrawCircuit();
	}

	void buttonRedo_actionPerformed(ActionEvent e)
	{
		String what = Undo.redoDescription();
		try
		{
			undoneOrRedone(Undo.redo());
		}
		catch (RuntimeException ex)
		{
			ex.printStackTrace();
			message("Redo", "Couldn't redo " + (what == null ? "the last change undone" : what) + ": " + ex
				+ "\nIt's still the change to redo. The track may be partly changed: check it before saving.");
		}
		view.redrawCircuit();
	}

	/** Undoes the last change, as the Undo button does: for the 3D view's camera editing */
	public void undo()
	{
		buttonUndo_actionPerformed(null);
	}

	/** Redoes the last change undone, as the Redo button does */
	public void redo()
	{
		buttonRedo_actionPerformed(null);
	}

	/**
	 * An undo or redo changes the track like any other edit, so it has to be
	 * saved, and a relief change also has to rewrite the relief file.
	 * (Object map changes mark their map themselves.)
	 */
	private void undoneOrRedone(UndoInterface step)
	{
		if (step == null || trackData == null)
			return;

		// the invisible barriers and your barrier types are kept beside the track, not in it
		if (!(step instanceof utils.undo.UndoInvisibleBarriers) && !(step instanceof utils.undo.UndoSourceFile))
			documentIsModified = true;
		// the surfaces the segment dialog offers can have changed
		if (step instanceof UndoProperties && view.segmentParamDialog != null)
			view.segmentParamDialog.refresh();
		view.undoneOrRedone();

		if (step instanceof UndoEditRelief || step instanceof UndoDeleteRelief)
			getReliefs().setChanged(true);
	}

	void toggleButtonSubdivide_actionPerformed(ActionEvent e)
	{
		checkButtons(toggleButtonSubdivide, CircuitView.STATE_SUBDIVIDE);
	}

	/**
	 * The Show OpenStreetMap barriers button: the 2D view draws the barriers
	 * downloaded for the track (File &gt; Import &gt; Features from OpenStreetMap,
	 * kept in its source folder as osm_barriers.json) as red lines, where they are on the
	 * earth by the track's georeference.
	 */
	private JToggleButton getToggleButtonOsmBarriers()
	{
		if (toggleButtonOsmBarriers == null)
		{
			toggleButtonOsmBarriers = new JToggleButton(osmBarriersIcon());
			toggleButtonOsmBarriers.setToolTipText("<html>Show OpenStreetMap's barriers as red lines (those drawn as areas filled): the ones Features from OpenStreetMap<br>"
				+ "downloaded for the track (File &gt; Import), where they are by its georeference</html>");
			toggleButtonOsmBarriers.addActionListener(e -> setOsmBarriersShown(toggleButtonOsmBarriers.isSelected()));
			updateExperimentalTools();
		}
		return toggleButtonOsmBarriers;
	}

	/**
	 * Shows OpenStreetMap's barriers, or stops: the tool bar's button and the View
	 * menu's item, kept the same.
	 */
	private void setOsmBarriersShown(boolean on)
	{
		boolean shown = on && showOsmBarriers(false);
		if (!shown)
		{
			osmBarriersShown = null;
			if (view != null)
				view.setOsmBarriers(null);
		}
		if (toggleButtonOsmBarriers != null)
			toggleButtonOsmBarriers.setSelected(shown);
		tick(showOsmBarriersItem, shown);
	}

	/**
	 * Reads the track's OpenStreetMap barriers and has the 2D view draw them, unless
	 * they're the ones it already shows.
	 *
	 * @param quiet whether to say nothing when there are none (on a refresh)
	 * @return whether there are some to show
	 */
	private boolean showOsmBarriers(boolean quiet)
	{
		String title = "Show OpenStreetMap barriers";
		String path = Properties.getInstance().getPath();
		File file = utils.SourceFolder.file(path, OsmFeaturesDialog.SAVED);
		utils.circuit.Georeference geo = trackData == null ? null : trackData.getGeoreference();
		if (trackData == null || geo == null || file == null || !file.isFile())
		{
			osmBarriersShown = null;
			view.setOsmBarriers(null);
			if (!quiet)
				message(title, trackData == null ? "There's no track."
					: geo == null ? "The track isn't placed on the earth (it has no georeference), so its barriers can't be found."
						: "There are no barriers downloaded for this track: File > Import > Features from OpenStreetMap downloads them.");
			return false;
		}
		File invisibleFile = utils.SourceFolder.file(path, utils.geo.InvisibleBarriers.SAVED);
		File typesFile = utils.SourceFolder.file(path, utils.geo.BarrierTypes.SAVED);
		// (the invisible barriers' time last: saveInvisibleBarriers puts the new one there)
		String key = file.getAbsolutePath() + "|" + file.lastModified() + "|" + geo.getLatitude() + "," + geo.getLongitude() + "," + geo.getHeading()
			+ "|" + (typesFile == null ? 0 : typesFile.lastModified()) + "|" + (invisibleFile == null ? 0 : invisibleFile.lastModified());
		if (key.equals(osmBarriersShown))
			return true;
		try
		{
			// (with your barrier types: Set barrier type)
			List<utils.geo.Barriers.Barrier> barriers = utils.geo.Barriers.parse(new String(Files.readAllBytes(file.toPath()),
				java.nio.charset.StandardCharsets.UTF_8), utils.geo.BarrierTypes.read(typesFile));
			utils.geo.Imagery.Frame frame = new utils.geo.Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
			List<double[][]> lines = new ArrayList<double[][]>();
			for (utils.geo.Barriers.Barrier b : barriers)
			{
				double[][] points = new double[b.lat.length][];
				for (int i = 0; i < points.length; i++)
					points[i] = frame.xy(b.lat[i], b.lon[i]);
				lines.add(points);
			}
			// what's known about each, for a right-click on it
			view.setOsmBarrierInfo(barriers);
			// the invisible barriers with them, yours and the editor's (InvisibleBarriers)
			List<gui.view.CircuitView.Invisible> invisible = new ArrayList<gui.view.CircuitView.Invisible>();
			try
			{
				for (utils.geo.InvisibleBarriers.Line line : utils.geo.InvisibleBarriers.read(invisibleFile).lines)
				{
					List<double[]> points = new ArrayList<double[]>();
					for (int i = 0; i < line.lat.length; i++)
						points.add(frame.xy(line.lat[i], line.lon[i]));
					gui.view.CircuitView.Invisible shown = new gui.view.CircuitView.Invisible(line.yours, points);
					shown.kind = line.kind;
					invisible.add(shown);
				}
			}
			catch (Exception ex)
			{
				if (!quiet)
					message(title, "Couldn't read " + invisibleFile.getName() + ": " + ex.getMessage());
			}
			osmBarriersShown = key;
			view.setOsmBarriers(lines);
			view.setInvisibleBarriers(invisible);
			return true;
		}
		catch (Exception ex)
		{
			osmBarriersShown = null;
			view.setOsmBarriers(null);
			if (!quiet)
				message(title, "Couldn't read " + file.getName() + ": " + ex.getMessage());
			return false;
		}
	}

	/**
	 * Keeps the invisible barriers as the 2D view has them now (drawn, moved or
	 * deleted there): in the track's source folder, InvisibleBarriers.SAVED. The edit
	 * goes on Edit > Undo (UndoInvisibleBarriers).
	 *
	 * @param lines all of them, yours and the editor's, in the track's frame
	 * @param removed the ends of the editor's ones just deleted or changed (made
	 *            yours): the barrier import doesn't add them again
	 * @param what what undoing it undoes ("drawing an invisible barrier")
	 * @return whether they were kept
	 */
	public boolean saveInvisibleBarriers(List<gui.view.CircuitView.Invisible> lines, List<double[][]> removed, String what)
	{
		String title = "Invisible barriers";
		String path = Properties.getInstance().getPath();
		File file = utils.SourceFolder.file(path, utils.geo.InvisibleBarriers.SAVED);
		utils.circuit.Georeference geo = trackData == null ? null : trackData.getGeoreference();
		if (file == null || geo == null)
		{
			message(title, "The invisible barriers can't be kept: the track has no folder, or isn't placed on the earth (no georeference).");
			return false;
		}
		utils.geo.Imagery.Frame frame = new utils.geo.Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
		try
		{
			utils.geo.InvisibleBarriers before = utils.geo.InvisibleBarriers.read(file);
			utils.geo.InvisibleBarriers kept = utils.geo.InvisibleBarriers.read(file);
			kept.lines.clear();
			for (gui.view.CircuitView.Invisible line : lines)
			{
				double[] lat = new double[line.points.size()], lon = new double[lat.length];
				for (int i = 0; i < lat.length; i++)
				{
					double[] ll = frame.latLon(line.points.get(i)[0], line.points.get(i)[1]);
					lat[i] = ll[0];
					lon[i] = ll[1];
				}
				if (lat.length >= 2)
				{
					utils.geo.InvisibleBarriers.Line l = new utils.geo.InvisibleBarriers.Line(line.yours, lat, lon);
					l.kind = line.kind;
					kept.lines.add(l);
				}
			}
			for (double[][] ends : removed)
			{
				double[] a = frame.latLon(ends[0][0], ends[0][1]), b = frame.latLon(ends[1][0], ends[1][1]);
				kept.removed.add(new double[] { a[0], a[1], b[0], b[1] });
			}
			kept.write(file);
			// shown as kept (not read again: the view has them)
			if (osmBarriersShown != null)
				osmBarriersShown = osmBarriersShown.substring(0, osmBarriersShown.lastIndexOf('|') + 1) + file.lastModified();
			// as written (the file's rounding), for undo
			utils.geo.InvisibleBarriers after = utils.geo.InvisibleBarriers.read(file);
			// (kept in the source folder: made again from it)
			utils.undo.Undo.addReproducible(new utils.undo.UndoInvisibleBarriers(file, before, after, what, this::invisibleBarriersUndone), null);
			return true;
		}
		catch (IOException ex)
		{
			message(title, "Couldn't keep the invisible barriers in " + file.getName() + ": " + ex.getMessage());
			return false;
		}
	}

	/** An invisible barriers edit undone or redone: the 2D view reads them again, where it's showing barriers. */
	private void invisibleBarriersUndone()
	{
		osmBarriersShown = null;
		if (toggleButtonOsmBarriers != null && toggleButtonOsmBarriers.isSelected())
			showOsmBarriers(true);
		view.repaint();
	}

	/** Your barrier types changed (Set barrier type): the 2D view reads the barriers again, where it's showing them. */
	public void barrierTypesChanged()
	{
		osmBarriersShown = null;
		if (toggleButtonOsmBarriers != null && toggleButtonOsmBarriers.isSelected())
			showOsmBarriers(true);
		view.repaint();
	}

	/** The barrier import matched the sides again: the 2D view shows the invisible barriers it added, where it's showing barriers. */
	public void invisibleBarriersMatched()
	{
		if (toggleButtonOsmBarriers != null && toggleButtonOsmBarriers.isSelected())
			showOsmBarriers(true);
	}

	/**
	 * The barrier import downloaded OpenStreetMap again: the 2D view draws the new
	 * barriers and buildings, where it's showing them.
	 */
	public void osmDownloaded()
	{
		if (toggleButtonOsmBarriers != null && toggleButtonOsmBarriers.isSelected())
			showOsmBarriers(true);
		if (toggleButtonOsmBuildings != null && toggleButtonOsmBuildings.isSelected())
			showOsmBuildings(true);
		if (toggleButtonOsmTrees != null && toggleButtonOsmTrees.isSelected())
			showOsmTrees(true);
	}

	/**
	 * The Show OpenStreetMap buildings button: the 2D view draws the buildings the
	 * barrier import downloaded with the barriers (its Buildings option, kept in
	 * osm_barriers.json), where they are on the earth by the track's georeference.
	 */
	private JToggleButton getToggleButtonOsmBuildings()
	{
		if (toggleButtonOsmBuildings == null)
		{
			toggleButtonOsmBuildings = new JToggleButton(osmBuildingsIcon());
			toggleButtonOsmBuildings.setToolTipText("<html>Show OpenStreetMap's buildings: the ones Features from OpenStreetMap downloaded<br>"
				+ "for the track with its Buildings option (File &gt; Import), where they are by its georeference</html>");
			toggleButtonOsmBuildings.addActionListener(e -> setOsmBuildingsShown(toggleButtonOsmBuildings.isSelected()));
			updateExperimentalTools();
		}
		return toggleButtonOsmBuildings;
	}

	/**
	 * Shows OpenStreetMap's buildings, or stops: the tool bar's button and the View
	 * menu's item, kept the same.
	 */
	private void setOsmBuildingsShown(boolean on)
	{
		boolean shown = on && showOsmBuildings(false);
		if (!shown)
		{
			osmBuildingsShown = null;
			if (view != null)
				view.setOsmBuildings(null);
		}
		if (toggleButtonOsmBuildings != null)
			toggleButtonOsmBuildings.setSelected(shown);
		tick(showOsmBuildingsItem, shown);
	}

	/**
	 * Reads the buildings in the track's OpenStreetMap barriers download and has the
	 * 2D view draw them, unless they're the ones it already shows.
	 *
	 * @param quiet whether to say nothing when there are none (on a refresh)
	 * @return whether there are some to show
	 */
	private boolean showOsmBuildings(boolean quiet)
	{
		String title = "Show OpenStreetMap buildings";
		String path = Properties.getInstance().getPath();
		File file = utils.SourceFolder.file(path, OsmFeaturesDialog.SAVED);
		utils.circuit.Georeference geo = trackData == null ? null : trackData.getGeoreference();
		if (trackData == null || geo == null || file == null || !file.isFile())
		{
			osmBuildingsShown = null;
			view.setOsmBuildings(null);
			if (!quiet)
				message(title, trackData == null ? "There's no track."
					: geo == null ? "The track isn't placed on the earth (it has no georeference), so its buildings can't be found."
						: "There's nothing downloaded for this track: File > Import > Features from OpenStreetMap, with its Buildings option, downloads them.");
			return false;
		}
		String key = file.getAbsolutePath() + "|" + file.lastModified() + "|" + geo.getLatitude() + "," + geo.getLongitude() + "," + geo.getHeading();
		if (key.equals(osmBuildingsShown))
			return true;
		try
		{
			String json = new String(Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
			List<utils.geo.Barriers.Building> buildings = utils.geo.Barriers.parseBuildings(json);
			utils.geo.Imagery.Frame frame = new utils.geo.Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
			// and the towers and poles, which come with them
			utils.geo.Poles.Found poles = utils.geo.Poles.read(json, frame);
			if (buildings.isEmpty() && poles.isEmpty())
			{
				osmBuildingsShown = null;
				view.setOsmBuildings(null);
				if (!quiet)
					message(title, "The download for this track has no buildings, towers or poles: File > Import > Features from OpenStreetMap, "
						+ "turn its Buildings option on, and Download again.");
				return false;
			}
			List<gui.view.CircuitView.OsmBuilding> shown = new ArrayList<gui.view.CircuitView.OsmBuilding>();
			for (utils.geo.Barriers.Building b : buildings)
			{
				List<double[][]> lines = new ArrayList<double[][]>();
				for (double[][] outline : b.outlines)
				{
					double[][] points = new double[outline.length][];
					for (int i = 0; i < points.length; i++)
						points[i] = frame.xy(outline[i][0], outline[i][1]);
					lines.add(points);
				}
				shown.add(new gui.view.CircuitView.OsmBuilding(b, lines));
			}
			osmBuildingsShown = key;
			view.setOsmBuildings(shown);
			view.setOsmPoles(poles);
			return true;
		}
		catch (Exception ex)
		{
			osmBuildingsShown = null;
			view.setOsmBuildings(null);
			if (!quiet)
				message(title, "Couldn't read " + file.getName() + ": " + ex.getMessage());
			return false;
		}
	}

	/**
	 * The Show OpenStreetMap trees button: the 2D view draws the trees the barrier
	 * import downloaded with the barriers (its Trees option, kept in
	 * osm_barriers.json), where they are on the earth by the track's georeference.
	 */
	private JToggleButton getToggleButtonOsmTrees()
	{
		if (toggleButtonOsmTrees == null)
		{
			toggleButtonOsmTrees = new JToggleButton(osmTreesIcon());
			toggleButtonOsmTrees.setToolTipText("<html>Show OpenStreetMap's trees: the ones Features from OpenStreetMap downloaded<br>"
				+ "for the track with its Trees option (File &gt; Import), where they are by its georeference</html>");
			toggleButtonOsmTrees.addActionListener(e -> setOsmTreesShown(toggleButtonOsmTrees.isSelected()));
			updateExperimentalTools();
		}
		return toggleButtonOsmTrees;
	}

	/** Shows OpenStreetMap's trees, or stops: the tool bar's button and the View menu's item, kept the same. */
	private void setOsmTreesShown(boolean on)
	{
		boolean shown = on && showOsmTrees(false);
		if (!shown)
		{
			osmTreesShown = null;
			if (view != null)
				view.setOsmTrees(null);
		}
		if (toggleButtonOsmTrees != null)
			toggleButtonOsmTrees.setSelected(shown);
		tick(showOsmTreesItem, shown);
	}

	/**
	 * Reads the trees in the track's OpenStreetMap barriers download and has the 2D
	 * view draw them, unless they're the ones it already shows.
	 *
	 * @param quiet whether to say nothing when there are none (on a refresh)
	 * @return whether there are some to show
	 */
	private boolean showOsmTrees(boolean quiet)
	{
		String title = "Show OpenStreetMap trees";
		String path = Properties.getInstance().getPath();
		File file = utils.SourceFolder.file(path, OsmFeaturesDialog.SAVED);
		utils.circuit.Georeference geo = trackData == null ? null : trackData.getGeoreference();
		if (trackData == null || geo == null || file == null || !file.isFile())
		{
			osmTreesShown = null;
			view.setOsmTrees(null);
			if (!quiet)
				message(title, trackData == null ? "There's no track."
					: geo == null ? "The track isn't placed on the earth (it has no georeference), so its trees can't be found."
						: "There's nothing downloaded for this track: File > Import > Features from OpenStreetMap, with its Trees option, downloads them.");
			return false;
		}
		java.awt.geom.Rectangle2D.Double border = view.terrainBorder();
		double spacing = Properties.getInstance().forestSpacingOrDefault();
		String key = file.getAbsolutePath() + "|" + file.lastModified() + "|" + geo.getLatitude() + "," + geo.getLongitude() + "," + geo.getHeading()
			+ "|" + border + "|" + spacing + "|" + trackData.getSegments().size();
		if (key.equals(osmTreesShown))
			return true;
		try
		{
			String json = new String(Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
			utils.geo.Imagery.Frame frame = new utils.geo.Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
			List<utils.geo.Trees.Placed> trees = utils.geo.Trees.place(utils.geo.Trees.parseTrees(json), utils.geo.Trees.parseRows(json), frame);
			// and the woods, filled with trees within the terrain border, off the track and buildings
			List<utils.geo.Trees.Area> woods = utils.geo.Trees.areas(utils.geo.Trees.parseWoods(json), frame);
			double[] within = border == null ? null : new double[] { border.x, border.y, border.x + border.width, border.y + border.height };
			trees.addAll(utils.circuit.Forests.fill(this, json, woods, frame, within, spacing, OSM_FOREST_TREES_2D));
			view.setOsmWoods(woods.isEmpty() ? null : woods);
			if (trees.isEmpty() && woods.isEmpty())
			{
				osmTreesShown = null;
				view.setOsmTrees(null);
				if (!quiet)
					message(title, "The download for this track has no trees: File > Import > Features from OpenStreetMap, turn its Trees option on, "
						+ "and Download again.");
				return false;
			}
			osmTreesShown = key;
			view.setOsmTrees(trees);
			return true;
		}
		catch (Exception ex)
		{
			osmTreesShown = null;
			view.setOsmTrees(null);
			if (!quiet)
				message(title, "Couldn't read " + file.getName() + ": " + ex.getMessage());
			return false;
		}
	}

	/** the most trees in woods the 2D view draws (see showOsmTrees) */
	private static final int	OSM_FOREST_TREES_2D	= 200000;

	/** @return the Show OpenStreetMap trees button's picture: a round green crown on a trunk */
	private static javax.swing.Icon osmTreesIcon()
	{
		java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(24, 24, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = image.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new java.awt.Color(0x6B, 0x4A, 0x2E));
		g.fillRect(11, 13, 3, 9);
		java.awt.geom.Ellipse2D.Double crown = new java.awt.geom.Ellipse2D.Double(4, 2, 16, 15);
		g.setColor(new java.awt.Color(0x5C, 0xA0, 0x48));
		g.fill(crown);
		g.setColor(new java.awt.Color(0x3A, 0x6E, 0x2C));
		g.setStroke(new java.awt.BasicStroke(1.5f));
		g.draw(crown);
		g.dispose();
		return new ImageIcon(image);
	}

	/** @return the Show OpenStreetMap buildings button's picture: a house's outline */
	private static javax.swing.Icon osmBuildingsIcon()
	{
		java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(24, 24, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = image.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		java.awt.geom.Path2D.Double house = new java.awt.geom.Path2D.Double();
		house.moveTo(4, 21);
		house.lineTo(4, 11);
		house.lineTo(12, 4);
		house.lineTo(20, 11);
		house.lineTo(20, 21);
		house.closePath();
		g.setColor(new java.awt.Color(0xC8, 0xA0, 0x78));
		g.fill(house);
		g.setColor(new java.awt.Color(0x6E, 0x4A, 0x2A));
		g.setStroke(new java.awt.BasicStroke(1.5f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
		g.draw(house);
		g.dispose();
		return new ImageIcon(image);
	}

	/** @return the Show OpenStreetMap barriers button's picture: a red barrier line beside a road
	 *
	 * This method initializes drawInvisibleButton: draws an invisible barrier (the
	 * tool bar's button after Move)
	 */
	private JToggleButton getDrawInvisibleButton()
	{
		if (drawInvisibleButton == null)
		{
			drawInvisibleButton = new JToggleButton(invisibleBarrierIcon());
			drawInvisibleButton.setToolTipText("<html>Draw an invisible barrier: shows OpenStreetMap's barriers, then click the invisible barrier's points in the 2D view:<br>"
				+ "on a barrier's end it snaps there (and ends, once it has two points); right-click, double-click, Enter or this button again<br>"
				+ "ends it, Escape stops. The button stays down while you draw.<br>"
				+ "The barrier import matches the sides to it as to OpenStreetMap's barriers (CSR: an invisible barrier).<br>"
				+ "Kept in " + utils.SourceFolder.NAME + "/" + utils.geo.InvisibleBarriers.SAVED + " in the track's folder, not in the track.</html>");
			drawInvisibleButton.addActionListener(e -> {
				if (!drawInvisibleButton.isSelected())
				{
					// clicked again: ends it, as Enter does
					if (view != null)
						view.endInvisibleBarrier();
					return;
				}
				setOsmBarriersShown(true);
				if (view != null && (toggleButtonOsmBarriers != null && toggleButtonOsmBarriers.isSelected() || showOsmBarriersItem.isSelected()))
					view.startInvisibleBarrier(null);
				// down only while one is being drawn (none without OpenStreetMap's barriers)
				drawInvisibleButton.setSelected(view != null && view.isDrawingInvisibleBarrier());
			});
		}
		return drawInvisibleButton;
	}

	/** The 2D view started (true) or ended drawing an invisible barrier: the tool bar's button down while it's drawn. */
	public void invisibleBarrierDrawing(boolean drawing)
	{
		if (drawInvisibleButton != null)
			drawInvisibleButton.setSelected(drawing);
	}

	/** @return the draw-an-invisible-barrier button's icon: a road, and a dashed blue barrier with a point at each end */
	private static javax.swing.Icon invisibleBarrierIcon()
	{
		java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(24, 24, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = image.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new java.awt.Color(0x60, 0x60, 0x60));
		g.setStroke(new java.awt.BasicStroke(5f, java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_ROUND));
		g.draw(new java.awt.geom.Line2D.Double(2, 22, 22, 9));
		java.awt.Color blue = new java.awt.Color(0x00, 0x66, 0xcc);
		g.setColor(blue);
		g.setStroke(new java.awt.BasicStroke(2f, java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_ROUND, 1f, new float[] { 3f, 2f }, 0f));
		g.draw(new java.awt.geom.Line2D.Double(4, 13, 19, 3));
		g.fill(new java.awt.geom.Ellipse2D.Double(1.5, 11, 4.5, 4.5));
		g.fill(new java.awt.geom.Ellipse2D.Double(17, 1, 4.5, 4.5));
		g.dispose();
		return new ImageIcon(image);
	}

	private static javax.swing.Icon osmBarriersIcon()
	{
		java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(24, 24, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = image.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new java.awt.Color(0x60, 0x60, 0x60));
		g.setStroke(new java.awt.BasicStroke(5f, java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_ROUND));
		java.awt.geom.Path2D.Double road = new java.awt.geom.Path2D.Double();
		road.moveTo(2, 21);
		road.curveTo(8, 10, 14, 16, 22, 6);
		g.draw(road);
		g.setColor(java.awt.Color.RED);
		g.setStroke(new java.awt.BasicStroke(2f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
		java.awt.geom.Path2D.Double barrier = new java.awt.geom.Path2D.Double();
		barrier.moveTo(2, 13);
		barrier.curveTo(7, 3, 13, 9, 19, 1);
		g.draw(barrier);
		g.dispose();
		return new ImageIcon(image);
	}

	void dumpText_actionPerformed(ActionEvent e)
	{
		if (trackData == null)
		{
			message("No track", "Nothing to dump.");
			return;
		}

		String fileName = Properties.getInstance().getPath();
		String trackName = fileName.substring(fileName.lastIndexOf(sep) + 1);
		fileName = fileName + sep + trackName + "-track.txt";
		try
		{
			// written through a temporary file, and closed so Windows doesn't keep it locked
			utils.AtomicFile.write(Paths.get(fileName), file -> {
				try (PrintStream printStream = new PrintStream(new FileOutputStream(file)))
				{
					trackData.getSegments().dump(printStream);
					if (printStream.checkError())
						throw new IOException("write error");
				}
			});
		}
		catch (Exception ex)
		{
			JOptionPane.showMessageDialog(this,
					"Couldn't write : " + fileName + "\n\n" + ex.getLocalizedMessage(),
					"Dump Segment Text", JOptionPane.ERROR_MESSAGE);
		}
	}

	void dumpAC3D_actionPerformed(ActionEvent e)
	{
		writeTrack();
	}

	void menuItemAddBackground_actionPerformed(ActionEvent e)
	{
		if (trackData == null)
		{
			message("No track", "Nothing to add to.");
			return;
		}

		Boolean old = UIManager.getBoolean("FileChooser.readOnly");
		UIManager.put("FileChooser.readOnly", Boolean.TRUE);
		JFileChooser fc = new JFileChooser();
		fc.setSelectedFiles(null);
		fc.setSelectedFile(null);
		fc.rescanCurrentDirectory();
		fc.setApproveButtonMnemonic(0);
		fc.setDialogTitle("Background image file selection");
		fc.setFileHidingEnabled(false);
		fc.setVisible(true);
		fc.setAcceptAllFileFilterUsed(false);
		FileNameExtensionFilter filter = new FileNameExtensionFilter("PNG and JPG images", "png", "jpg", "jpeg");
		fc.addChoosableFileFilter(filter);
		fc.setCurrentDirectory(new File(Properties.getInstance().getPath()));
		int result = fc.showOpenDialog(this);
		UIManager.put("FileChooser.readOnly", old);
		if (result == JFileChooser.APPROVE_OPTION)
		{
			Path selectedFile = Paths.get(fc.getSelectedFile().toString());
			Path trackPath = Paths.get(Properties.getInstance().getPath());

			// remove directory if same as track directory
			if (selectedFile.getParent().toString().equals(trackPath.toString()))
			{
				selectedFile = selectedFile.getFileName();
			}
			// saved with the project, like the image in Properties > Image
			String image = selectedFile.toString();
			if (!image.equals(Properties.getInstance().getImage()))
			{
				Properties.getInstance().setImage(image);
				documentIsModified = true;
			}
			// a JPEG that keeps where it goes (saved from here before): its scale and place
			double[] placed = backgroundFromImage(fc.getSelectedFile());
			if (placed != null)
			{
				Properties.getInstance().setImageScale(placed[0]);
				if (!Double.isNaN(placed[1]))
					Properties.getInstance().setImgOffset(new EditorPoint(placed[1], placed[2]));
				documentIsModified = true;
			}
			view.setBackgroundImage(image);
		}
	}

	/** @return the background image's file: as Properties names it, in the track's folder when the name has no folder; null for none */
	public static File backgroundImageFile(String name)
	{
		if (name == null || name.trim().isEmpty())
			return null;
		try
		{
			Path path = Paths.get(name);
			if (path.getParent() == null)
				path = Paths.get(Properties.getInstance().getPath()).resolve(path);
			return path.toFile();
		}
		catch (java.nio.file.InvalidPathException e)
		{
			return null;
		}
	}

	/** @return the track's first point and georeference (NaN for none): what a background image's place is kept against */
	private double[] backgroundFrame()
	{
		if (trackData == null || trackData.getSegments().isEmpty())
			return null;
		utils.circuit.Point3D[] points = trackData.getSegments().get(0).getPoints();
		if (points == null || points.length == 0)
			return null;
		utils.circuit.Georeference geo = trackData.getGeoreference();
		boolean placed = geo != null && geo.problem() == null;
		return new double[] { points[0].x, points[0].y, placed ? geo.getLatitude() : Double.NaN, placed ? geo.getLongitude() : Double.NaN,
			placed ? geo.getHeading() : Double.NaN };
	}

	/**
	 * Keeps the background image's scale and where its top left corner is in the
	 * image itself, when it's a JPEG (utils.BackgroundImageInfo: a comment, the
	 * picture untouched), so choosing it again, in this project or another, puts it
	 * back where it was. A JPEG that can't be written to is left as it is.
	 */
	private void storeBackgroundInImage()
	{
		Properties properties = Properties.getInstance();
		File image = backgroundImageFile(properties.getImage());
		double[] frame = backgroundFrame();
		if (image == null || frame == null || !utils.BackgroundImageInfo.isJpeg(image) || !image.isFile() || !(properties.getImageScale() > 0))
			return;
		try
		{
			utils.BackgroundImageInfo.write(image, new utils.BackgroundImageInfo(properties.getImageScale(), frame[0] + properties.getImgOffset().getX(),
				frame[1] + properties.getImgOffset().getY(), frame[2], frame[3], frame[4]));
		}
		catch (IOException e)
		{
			System.err.println("The background image's scale and place couldn't be kept in " + image + ": " + e);
		}
	}

	/**
	 * @return the scale and the offset from the first segment a JPEG background
	 *         keeps for this track (utils.BackgroundImageInfo): {scale, x, y}, the
	 *         offset NaN when it was placed in a frame turned another way; null when
	 *         it keeps none
	 */
	public double[] backgroundFromImage(File image)
	{
		utils.BackgroundImageInfo info = image == null ? null : utils.BackgroundImageInfo.read(image);
		double[] frame = backgroundFrame();
		if (info == null || frame == null)
			return null;
		double[] corner = info.topLeftIn(frame[2], frame[3], frame[4]);
		return corner == null ? new double[] { info.scale, Double.NaN, Double.NaN }
			: new double[] { info.scale, corner[0] - frame[0], corner[1] - frame[1] };
	}

	void menuItemShoStartPoint_actionPerformed(ActionEvent e)
	{
		checkButtons(null, CircuitView.STATE_SHOW_BGRD_START_POSITION);
	}

	void toggleButtonShowBackground_actionPerformed(ActionEvent e)
	{
		boolean show = getShowBackgroundButton().isSelected();
		view.setShowBackground(show);
		backgroundImageChanged();
		String image = Properties.getInstance().getImage();
		// saved with the project, when there is an image to show or hide
		if (image != null && !image.isEmpty() && show != Properties.getInstance().isShowBackground())
		{
			Properties.getInstance().setShowBackground(show);
			documentIsModified = true;
		}
		// an image that can't be opened has said so already
		if (show && (image == null || image.isEmpty()))
			message("No background image", "This track has no background image: choose one in Properties > Image.");
		view.invalidate();
		view.repaint();
	}

	void toggleButtonShowObjects_actionPerformed(ActionEvent e)
	{
		view.setShowObjects(getShowObjectsButton().isSelected());
		view.invalidate();
		view.repaint();
	}

	void toggleButtonShowReliefs_actionPerformed(ActionEvent e)
	{
		view.setShowReliefs(getShowReliefsButton().isSelected());
		view.invalidate();
		view.repaint();
	}
	/**
	 * This method initializes jToolBar
	 *
	 * @return javax.swing.JToolBar
	 */
	private JToolBar getJToolBar()
	{
		if (jToolBar == null)
		{
			jToolBar = new JToolBar();

			jToolBar.add(getNewButton());
			jToolBar.add(getOpenButton());
			jToolBar.add(getSaveButton());
			jToolBar.add(getPropertiesButton());
			jToolBar.add(getUndoButton());
			jToolBar.add(getRedoButton());
			jToolBar.add(getToggleButtonDelete());
			jToolBar.add(getToggleButtonSubdivide());
			jToolBar.add(getToggleButtonCreateStraightSegment());
			jToolBar.add(getToggleButtonCreateRightSegment());
			jToolBar.add(getToggleButtonCreateLeftSegment());
			jToolBar.add(getMoveButton());
			jToolBar.add(getDrawInvisibleButton());
			jToolBar.add(getShowArrowsButton());
			jToolBar.add(getShowBackgroundButton());
			jToolBar.add(getShowObjectsButton());
			jToolBar.add(getShowReliefsButton());
			jToolBar.add(getToggleButtonOsmBarriers());
			jToolBar.add(getToggleButtonOsmBuildings());
			jToolBar.add(getToggleButtonOsmTrees());
			jToolBar.add(getShowCamerasButton());
			jToolBar.add(getView3DButton());
			jToolBar.add(getCalculateDeltaButton());
			jToolBar.add(getCheckButton());
			jToolBar.add(getFinishLineToggleButton());
			jToolBar.add(getHelpButton());
		}
		return jToolBar;
	}

	private void exportAc3d(String additionalArgs, boolean acc)
	{
		exportAc3d(additionalArgs, acc, true);
	}

	/**
	 * @param askFileType whether to offer to make the graphic description name
	 *        the type of file made (false: it is left as it is)
	 */
	private void exportAc3d(String additionalArgs, boolean acc, boolean askFileType)
	{
		//check for graphic objects with same name
		Vector<GraphicObject> graphicObjects = trackData.getGraphicObjects();
		for (int i = 0; i < graphicObjects.size() - 1; i++)
		{
			for (int j = i + 1; j < graphicObjects.size(); j++)
			{
				if (graphicObjects.get(i).getName().equals(graphicObjects.get(j).getName()))
				{
					JOptionPane.showMessageDialog(this, "Graphic Objects has duplicate name: " + graphicObjects.get(i).getName(), "Exporting AC" + (acc ? "C" : ""), JOptionPane.ERROR_MESSAGE);
					return;
				}
			}
		}

		// TORCS and CSR (and Speed Dreams when chosen) make acc files with accc, which
		// needs its settings
		List<List<String>> acccSteps = null;
		// accc's settings not set in Properties > Terrain > ACC have defaults (see
		// TerrainGeneration.DEFAULT_ACC_GROUP_DISTANCES); its group distances must rise
		if (acc && makesAccWithAccc())
		{
			String groups = getTerrainGeneration().getAccGroupDistanceProblem();
			if (groups != null)
			{
				JOptionPane.showMessageDialog(this, "In Properties > Terrain > ACC, the " + groups + ".\n"
					+ "accc needs group 1 < group 2 < group 3 to make the acc file.", "Exporting ACC", JOptionPane.ERROR_MESSAGE);
				return;
			}
		}

		// the game loads the file named by the graphic description, so offer to
		// make it match the file type being created (CSR too: its build doesn't make
		// the .acc, it installs the one in the track's folder)
		String description = getTrackData().getGraphic().getDescription();
		if (description == null)
		{
			// the writer uses <track name>.ac when there is no description
			String path = Properties.getInstance().getPath();
			description = path.substring(path.lastIndexOf(sep) + 1) + ".ac";
		}
		String newDescription = null;
		if (!askFileType)
		{
			// left as it is
		}
		else if (acc && description.endsWith(".ac"))
		{
			if (JOptionPane.showConfirmDialog(this, "Change graphics file type to acc?", "Exporting ACC", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION)
			{
				newDescription = description + "c";
			}
		}
		else if (!acc && description.endsWith(".acc"))
		{
			String question = "Change graphics file type to ac?";
			// CSR's build (CSR_INSTALL_TRACK) installs the .acc files in the track's folder,
			// but not an .ac that has an .acc of the same name
			if (gameType == GameType.CARS_SPORTS_RACING)
				question += "\n\nCSR's build doesn't install " + description.substring(0, description.length() - 1) +
					" while " + description + " is in the track's folder,\nso delete " + description + " if you change it.";
			if (JOptionPane.showConfirmDialog(this, question, "Exporting AC", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION)
			{
				newDescription = description.substring(0, description.length() - 1);
			}
		}
		if (newDescription != null)
		{
			getTrackData().getGraphic().setDescription(newDescription);
			documentIsModified = true;

			// the track xml has to name the new file
			if (!exportTrack())
				return;
		}

		String reliefBorder = getTrackData().getGraphic().getTerrainGeneration().getReliefBorder();
		String newArgs = additionalArgs;
		if (reliefBorder !=  null && reliefBorder.equals("yes"))
		{
			if (newArgs == null)
				newArgs = new String(" -B");
			else
				newArgs += " -B";
		}
		// the project's choice (Properties > Terrain)
		if (!Properties.getInstance().isStartBridge() && gameType.hasNoBridgeTrackgen())
			newArgs = (newArgs == null ? "" : newArgs) + " -nb";
		// the stepped elevation map's height bands, for the exports that write it (Properties > Terrain)
		int heightSteps = Properties.getInstance().getElevationHeightSteps();
		if (heightSteps > 0 && additionalArgs != null && (additionalArgs.contains("-E 4") || additionalArgs.contains("-E 0")))
			newArgs = (newArgs == null ? "" : newArgs) + " -H " + heightSteps;
		String problem = getTrackgenProblem();
		if (problem != null)
		{
			JOptionPane.showMessageDialog(this, problem, "Exporting AC" + (acc ? "C" : ""), JOptionPane.ERROR_MESSAGE);
			return;
		}
		if (acc && makesAccWithAccc())
			acccSteps = getAcccSteps(newArgs);
		TrackgenPanel tg = acccSteps != null ? new TrackgenPanel(this, acccSteps, acc) : new TrackgenPanel(this, newArgs, acc);
		tg.setModal(true);
		tg.setVisible(true);
	}

	/**
	 * Makes the files the 3D view shows from trackgen again (the terrain,
	 * &lt;track&gt;-msh.ac, and the objects, &lt;track&gt;-obj-N.ac): writes the
	 * track xml, then runs trackgen -a, which writes them.
	 * <ul>
	 * <li>An acc track made with accc (TORCS, CSR, Speed Dreams when chosen) is
	 * exported as Export All ACC does, as accc starts from trackgen -a: with the
	 * raceline layer when the last export made one (&lt;track&gt;-trk-raceline.ac
	 * is there), so its acc file comes out as before.</li>
	 * <li>Otherwise the ac export, trackgen -a: Speed Dreams' own acc export
	 * (--acc) doesn't write the terrain's and objects' files. The graphic
	 * description isn't changed, so an acc track's 3D file stays its acc.</li>
	 * </ul>
	 */
	public void regenerateTrackgenFiles()
	{
		if (trackData == null)
		{
			message("No track", "Nothing to export");
			return;
		}
		String description = getTrackData().getGraphic().getDescription();
		boolean acc = description != null && description.endsWith(".acc") && makesAccWithAccc();
		String path = Properties.getInstance().getPath();
		String name = path.substring(path.lastIndexOf(sep) + 1);
		boolean raceline = acc && new File(path, name + "-trk-raceline.ac").isFile();
		if (exportTrack())
			exportAc3d(raceline ? " -r" : null, acc, false);
	}

	/**
	 * @return how TORCS and CSR (and Speed Dreams when chosen) make an acc track, one
	 *         program after the other, like
	 *         TORCS's tracks are made: trackgen checks the track (-z), makes the track,
	 *         terrain and objects (-a), then the raceline layer (-r) for a raceline export,
	 *         and accc groups them into the acc file with the track's accc settings
	 * @param args trackgen's other arguments: -r for the raceline, -B and so on
	 */
	private List<List<String>> getAcccSteps(String args)
	{
		String path = Properties.getInstance().getPath();
		String trackName = path.substring(path.lastIndexOf(sep) + 1);
		String category = getTrackData().getHeader().getCategory();

		List<String> trackgen = new ArrayList<String>();
		trackgen.add(getTrackgenPath());
		trackgen.add("-c");
		trackgen.add(category);
		trackgen.add("-n");
		trackgen.add(trackName);
		// where the track is (CSR and Speed Dreams): accc reads the files trackgen makes there
		trackgen.addAll(getTrackgenFolderArgs());

		boolean raceline = false;
		List<String> other = new ArrayList<String>();
		if (args != null)
		{
			for (String arg : args.trim().split("\\s+"))
			{
				if (arg.equals("-r"))
					raceline = true;
				else if (!arg.isEmpty())
					other.add(arg);
			}
		}

		List<List<String>> steps = new ArrayList<List<String>>();

		List<String> check = new ArrayList<String>(trackgen);
		check.add("-z");
		steps.add(check);

		List<String> all = new ArrayList<String>(trackgen);
		all.addAll(other);
		all.add("-a");
		if (gameType.hasQuietTrackgen())
			all.add("-q");
		steps.add(all);

		// trackgen writes the files next to the track (see getTrackgenProblem for TORCS,
		// and -i and -o above for the others)
		String base = path + sep + trackName;
		if (raceline)
		{
			List<String> racelineLayer = new ArrayList<String>(trackgen);
			racelineLayer.add("-r");
			steps.add(racelineLayer);
		}

		TerrainGeneration terrain = getTerrainGeneration();
		List<String> accc = new ArrayList<String>();
		accc.add(getAcccPath());
		accc.add("-g");
		accc.add(base + ".acc");
		accc.add("-l0");
		accc.add(base + ".ac");
		if (raceline)
		{
			accc.add("-l1");
			accc.add(base + "-trk-raceline.ac");
		}
		accc.add("-d3");
		accc.add(acccNumber(terrain.getAccGroupDistanceOrDefault(2)));
		accc.add("-d2");
		accc.add(acccNumber(terrain.getAccGroupDistanceOrDefault(1)));
		accc.add("-d1");
		accc.add(acccNumber(terrain.getAccGroupDistanceOrDefault(0)));
		accc.add("-S");
		accc.add(acccNumber(terrain.getAccSplitDistanceOrDefault()));
		if (terrain.getAccExtendedStripsOrDefault())
			accc.add("-es");
		steps.add(accc);

		return steps;
	}

	/** @return the number as accc reads it: TORCS's accc reads whole numbers */
	private static String acccNumber(double value)
	{
		if (value == Math.rint(value) && Math.abs(value) < 1e15)
			return Long.toString((long) value);
		return Double.toString(value);
	}

	protected void propertiesDialog()
	{
		showProperties();
	}

	/**
	 * Opens the Properties dialog, on the tab with the first title and in it the tab
	 * with the next one and so on, or on the tab last shown when there are none.
	 */
	public void showProperties(String... tabs)
	{
		// already open (the Check dialog isn't blocked by it): show the tabs there
		if (propertiesDialog != null && propertiesDialog.isVisible())
		{
			if (tabs.length > 0)
				propertiesDialog.showTabs(tabs);
			propertiesDialog.toFront();
			return;
		}
		if (trackData != null)
		{
			PropertiesDialog properties = new PropertiesDialog(this);
			if (tabs.length > 0)
				properties.showTabs(tabs);
			propertiesDialog = properties;
			try
			{
				properties.setVisible(true);
			}
			finally
			{
				propertiesDialog = null;
			}
			if (view.segmentParamDialog != null)
				view.segmentParamDialog.refresh();

			refresh();
		} else
		{
			message("No track", "Properties are not available");
		}
	}

	/** The Properties dialog's Apply: its changes shown, the dialog still open. */
	public void propertiesApplied()
	{
		if (view.segmentParamDialog != null)
			view.segmentParamDialog.refresh();
		refresh();
	}

	/** Returns an ImageIcon, or null if the path was invalid. */
	protected static ImageIcon createNavigationIcon(String imageName)
	{
		String imgLocation = "icons/" + imageName + ".gif";
		java.net.URL imageURL = EditorFrame.class.getResource(imgLocation);

		if (imageURL == null)
		{
			System.err.println("Resource not found: " + imgLocation);
			return null;
		} else
		{
			return new ImageIcon(imageURL);
		}
	}

	/**
	 *
	 */
	private void createActions()
	{
		propertiesAction = new PropertiesAction("Properties", createNavigationIcon("Properties24"), "Properties dialog.", KeyEvent.VK_S);
		undoAction = new UndoAction("Undo", createNavigationIcon("Undo24"), "Undo.", KeyEvent.VK_Z);
		redoAction = new RedoAction("Redo", createNavigationIcon("Redo24"), "Redo.", KeyEvent.VK_R);
		deleteAction = new DeleteAction("Delete", createNavigationIcon("Cut24"), "Delete.", KeyEvent.VK_L);
		subdivideAction = new SubdivideAction("Subdivide", createNavigationIcon("Subdivide24"), "Subdivide.", KeyEvent.VK_Q);
		dumpTextAction = new DumpTextAction("Dump Text", null, "Dump segments to file.", null);
		dumpAC3DAction = new DumpAC3DAction("Dump Ac3d", null, "Dumpsegements to AC3d file.", null);
		zoomPlusAction = new ZoomPlusAction("Zoom in", createNavigationIcon("ZoomIn24"), "Zoom in.", KeyEvent.VK_M);
		zoomOneAction = new ZoomOneAction("Show the whole track", createNavigationIcon("Zoom24"), "Zooms out (or in) to show the whole track.", KeyEvent.VK_W);
		zoomMinusAction = new ZoomMinusAction("Zoom out", createNavigationIcon("ZoomOut24"), "Zoom out.", KeyEvent.VK_O);
		straightAction = new StraightAction("Add straight", createNavigationIcon("Straight24"), "Add a straight segment.", KeyEvent.VK_P);
		rightAction = new RightAction("Add right", createNavigationIcon("TurnRight24"), "Add a right turn segment.", KeyEvent.VK_Q);
		leftAction = new LeftAction("Add left", createNavigationIcon("TurnLeft24"), "Add a left turn segment.",	KeyEvent.VK_S);
		newAction = new NewAction("New", createNavigationIcon("New24"), "New circuit.", KeyEvent.VK_S);
		openAction = new OpenAction("Open", createNavigationIcon("Open24"), "Open existing circuit.", KeyEvent.VK_S);
		recentAction = new RecentAction("Recent", null, "Recently opened circuits.", KeyEvent.VK_S);
		saveAction = new SaveAction("Save", createNavigationIcon("Save24"), "Save the circuit.", KeyEvent.VK_S);
		moveAction = new MoveAction("Move", createNavigationIcon("Export24"), "Move.", KeyEvent.VK_S);
		showArrowsAction = new ShowArrowsAction("Show arrows", createNavigationIcon("FindAgain24"), "Show arrows.", KeyEvent.VK_S);
		showBackgroundAction = new ShowBackgroundAction("Show background", createNavigationIcon("Search24"), "Show background image.", KeyEvent.VK_S);
		showObjectsAction = new ShowObjectsAction("Show objects", createNavigationIcon("Object24"), "Show objects.", KeyEvent.VK_S);
		showReliefsAction = new ShowReliefsAction("Show reliefs", createNavigationIcon("Relief24"), "Show reliefs.", KeyEvent.VK_S);
		showCamerasAction = new ShowCamerasAction("Show cameras", createNavigationIcon("Camera24"),
			"Show the cameras, and color the road by the camera that covers it.", KeyEvent.VK_S);
		checkAction = new CheckAction("Check", createNavigationIcon("Check24"), "Check.", KeyEvent.VK_S);
		finishLineAction = new FinishLineAction("Finish Line", createNavigationIcon("Finish24"), "Finish Line.", KeyEvent.VK_S);
		helpAction = new HelpAction("Help", createNavigationIcon("Help24"), "Help.", KeyEvent.VK_S);
		/** ******************************************************************* */
		allAction = new ExportAllAction("All", null, "Export both XML file and AC file.", null);
		allAccAction = new ExportAllACCAction("All ACC", null, "Export both XML file and ACC file.", null);
		allAccWithRacelineAction = new ExportAllACCWithRacelineAction("All ACC raceline", null, "Export both XML file and ACC file with raceline.", null);
		ac3Action = new ExportAC3Action("AC", null, "Create AC file.", null);
		accAction = new ExportACCAction("ACC", null, "Create ACC file.", null);
		accWithRacelineAction = new ExportACCWithRacelineAction("ACC with raceline", null, "Create ACC file with raceline.", null);
		ac3E0Action = new ExportAC3E0Action("AC with all elevation maps", null, "Create AC file and all elevation maps.", null);
		ac3E1Action = new ExportAC3E1Action("AC with terrain and track elevation map", null, "Create AC file and terrain and track elevation map.", null);
		ac3E2Action = new ExportAC3E2Action("AC with terrain and white track elevation map", null, "Create AC file and terrain and white track elevation map.", null);
		ac3E3Action = new ExportAC3E3Action("AC with track elevation map", null, "Create AC file and track elevation map.", null);
		ac3E4Action = new ExportAC3E4Action("AC with track with height steps elevation map", null, "Create AC file and track with height steps elevation map.", null);
		ac3RacelineAction = new ExportAC3RacelineAction("AC race line", null, "Create AC race line file.", null);
		view3DAction = new View3DAction("3D View", createNavigationIcon("View3D24"), "Show the track in 3D (Ctrl+3).", KeyEvent.VK_3);
		calcDeltaAction = new CalcDeltaAction("Deltas", createNavigationIcon("Calc24"), "Calculate the deltas for x, y, z and angle.", KeyEvent.VK_S);
		importAction = new ImportAction("Track XML", null, "Track xml file", null);
		exportAction = new ExportAction("Track XML", null, "Track xml file", null);

		// undo and redo are greyed out when there is nothing to undo or redo (on the
		// event dispatch thread, wherever the step was added)
		Undo.addListener(() -> {
			if (SwingUtilities.isEventDispatchThread())
				updateUndoActions();
			else
				SwingUtilities.invokeLater(this::updateUndoActions);
		});
		// the open segment dialog's step starts again after any other step
		Undo.addStepListener(step -> {
			if (view != null)
				view.undoStepped(step);
		});
		Undo.setRecorder(this::recordEdit);
		updateUndoActions();
	}

	private void updateUndoActions()
	{
		undoAction.setEnabled(Undo.canUndo());
		redoAction.setEnabled(Undo.canRedo());
		// the tooltips say what's undone or redone
		String undo = Undo.undoDescription(), redo = Undo.redoDescription();
		undoAction.putValue(javax.swing.Action.SHORT_DESCRIPTION, !Undo.canUndo() ? "Nothing to undo." : undo == null ? "Undo." : "Undo " + undo + ".");
		redoAction.putValue(javax.swing.Action.SHORT_DESCRIPTION, !Undo.canRedo() ? "Nothing to redo." : redo == null ? "Redo." : "Redo " + redo + ".");
	}

	public final class UndoAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public UndoAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			buttonUndo_actionPerformed(e);
		}
	}
	public final class RedoAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public RedoAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			buttonRedo_actionPerformed(e);
		}
	}
	public final class DeleteAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public DeleteAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			toggleButtonDelete_actionPerformed(e);
		}
	}
	public final class SubdivideAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public SubdivideAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}

		public void actionPerformed(final ActionEvent e) {
			toggleButtonSubdivide_actionPerformed(e);
		}
	}

	public final class DumpTextAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public DumpTextAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}

		public void actionPerformed(final ActionEvent e) {
			dumpText_actionPerformed(e);
		}
	}
	public final class DumpAC3DAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public DumpAC3DAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}

		public void actionPerformed(final ActionEvent e) {
			dumpAC3D_actionPerformed(e);
		}
	}

	public final class ZoomPlusAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ZoomPlusAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			buttonZoomPlus_actionPerformed(e);
		}
	}
	public final class ZoomOneAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ZoomOneAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			buttonZoomOne_actionPerformed(e);
		}
	}
	public final class ZoomMinusAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ZoomMinusAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			buttonZoomMinus_actionPerformed(e);
		}
	}
	public final class StraightAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public StraightAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			toggleButtonCreateStraightSegment_actionPerformed(e);
		}
	}
	public final class RightAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public RightAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			toggleButtonCreateRightSegment_actionPerformed(e);
		}
	}
	public final class LeftAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public LeftAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			toggleButtonCreateLeftSegment_actionPerformed(e);
		}
	}
	public final class NewAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public NewAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			newProjectDialog();
		}
	}
	public final class OpenAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public OpenAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			openProject();
		}
	}
	public final class RecentAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public RecentAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
		}
	}

	public final class SaveAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public SaveAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			saveProject();
		}
	}
	public final class MoveAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public MoveAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			toggleButtonMoveSegments_actionPerformed(e);
		}
	}
	public final class ShowArrowsAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ShowArrowsAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			toggleButtonShowArrow_actionPerformed(e);
		}
	}
	public final class ShowBackgroundAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ShowBackgroundAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				if (showBackgroundButton.isSelected())
				{
					showBackgroundButton.setSelected(false);
				}

				message("No track", "Nothing to show.");
				return;
			}
			toggleButtonShowBackground_actionPerformed(e);
		}
	}
	public final class ShowObjectsAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ShowObjectsAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				if (showObjectsButton.isSelected())
					showObjectsButton.setSelected(false);

				message("No track", "Nothing to show.");
				return;
			}
			toggleButtonShowObjects_actionPerformed(e);
		}
	}
	public final class ShowCamerasAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ShowCamerasAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				if (showCamerasButton.isSelected())
					showCamerasButton.setSelected(false);

				message("No track", "Nothing to show.");
				return;
			}
			view.setShowCameras(getShowCamerasButton().isSelected());
			view.invalidate();
			view.repaint();
		}
	}
	public final class ShowReliefsAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ShowReliefsAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				if (showReliefsButton.isSelected())
					showReliefsButton.setSelected(false);

				message("No track", "Nothing to show.");
				return;
			}
			toggleButtonShowReliefs_actionPerformed(e);
		}
	}
	public final class HelpAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public HelpAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			int type = JOptionPane.PLAIN_MESSAGE;
			String msg = TrackEditor.getAppName() + " " + Properties.getInstance().version + "\n\n"
				+ "Copyright Charalampos Alexopoulos\n"
				+ "Copyright (2022-2026) Robert Reif\n";
			JOptionPane.showMessageDialog(null,msg,"About",type);
		}
	}
	public final class CheckAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public CheckAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			checkTrack();
		}
	}
	private void checkTrack()
	{
		if (trackData == null)
		{
			message("No track", "Nothing to check");
			return;
		}

		// not modal: it stays open while the problems it lists are fixed
		if (checkDialog != null && checkDialog.isDisplayable())
		{
			checkDialog.recheck();
			checkDialog.toFront();
			return;
		}
		checkDialog = new CheckDialog(this);
		checkDialog.setVisible(true);
	}

	// the open Check dialog, if there is one
	private CheckDialog			checkDialog;
	// the open Properties dialog, if there is one
	private PropertiesDialog	propertiesDialog;

	/** @return whether the Properties dialog is open: it blocks the other windows */
	public boolean isPropertiesOpen()
	{
		return propertiesDialog != null && propertiesDialog.isVisible();
	}

	public final class FinishLineAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public FinishLineAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			finishLine();
		}
	}
	private void finishLine()
	{
		if (trackData == null)
		{
			message("No track", "No track");
			return;
		}
		checkButtons(finishLineToggleButton, CircuitView.STATE_FINISH_LINE);
	}

	private class ExportAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ExportAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			exportTrack();
		}
	}
	/**
	 * For a version 3 or 5 track, asks whether to write it in its own version,
	 * convert it to version 4 and write it, or not write it. In TORCS a version 5
	 * track can only be converted or not written, since TORCS can't load it.
	 *
	 * @return true to go on writing (in the version the track now has), false to abort
	 */
	private boolean confirmDropExperimental()
	{
		if (trackData == null || getVariableBorderWidth())
			return true;
		List<String> dropped = experimentalValues();
		if (dropped.isEmpty())
			return true;
		String message = "This track has values that are experimental:\n\n  " + String.join("\n  ", dropped)
			+ "\n\nThey're saved only with CSR's version 4 file and \"CSR: variable-width track and borders (experimental)\"\n"
			+ "on in Preferences. Saving now drops them from the track's file for good.";
		String[] options = { "Save anyway", "Cancel" };
		// cancelling loses nothing, so it's the default
		int choice = JOptionPane.showOptionDialog(this, message, "Experimental Values", JOptionPane.DEFAULT_OPTION,
			JOptionPane.WARNING_MESSAGE, null, options, options[1]);
		return choice == 0;
	}

	/**
	 * Tells the user that the track just opened has experimental values it won't
	 * show, use or save, with the preference off (or not CSR's version 4 file).
	 */
	private void showExperimentalValues()
	{
		if (trackData == null || getVariableBorderWidth())
			return;
		List<String> found = experimentalValues();
		if (found.isEmpty())
			return;
		JOptionPane.showMessageDialog(this, "This track has values that are experimental:\n\n  " + String.join("\n  ", found)
			+ "\n\nThey aren't shown, used or saved unless the track is CSR's version 4 file and\n"
			+ "\"CSR: variable-width track and borders (experimental)\" is on in Preferences.\n"
			+ "Saving the track as it is drops them for good.", "Experimental Values", JOptionPane.WARNING_MESSAGE);
	}

	/**
	 * @return the track's experimental values, each kind with how many: variable
	 *         track widths, border start and end widths and heights, side heights,
	 *         locked barriers, side edge modes and tangents; empty for none
	 */
	private List<String> experimentalValues()
	{
		List<String> dropped = new ArrayList<String>();
		if (trackData == null || trackData.getSegments() == null)
			return dropped;
		int widths = 0, borders = 0, heights = 0, locks = 0, edges = 0, curbs = 0, invisible = 0;
		for (Segment segment : trackData.getSegments())
		{
			if (!Double.isNaN(segment.getWidthStartLeft()) || !Double.isNaN(segment.getWidthStartRight())
				|| !Double.isNaN(segment.getWidthEndLeft()) || !Double.isNaN(segment.getWidthEndRight()))
				widths++;
			for (utils.circuit.SegmentSide side : new utils.circuit.SegmentSide[] { segment.getLeft(), segment.getRight() })
			{
				if (!Double.isNaN(side.getBorderStartWidth()) || !Double.isNaN(side.getBorderEndWidth())
					|| !Double.isNaN(side.getBorderStartHeight()) || !Double.isNaN(side.getBorderEndHeight()))
					borders++;
				if (!Double.isNaN(side.getSideStartHeight()) || !Double.isNaN(side.getSideEndHeight()))
					heights++;
				if (side.isBarrierLocked())
					locks++;
				if (side.isEdgeSpline() || !Double.isNaN(side.getSideStartTangent()) || !Double.isNaN(side.getSideEndTangent()))
					edges++;
				// the border's strips
				if (side.hasBorderStrips())
					curbs++;
				if (utils.circuit.GameSides.INVISIBLE.equals(side.getBarrierStyle()))
					invisible++;
			}
		}
		if (widths > 0)
			dropped.add(widths + " segment" + (widths == 1 ? "'s" : "s'") + " variable track widths");
		if (borders > 0)
			dropped.add(borders + " border" + (borders == 1 ? "'s" : "s'") + " start and end widths or heights (curb tapers)");
		if (heights > 0)
			dropped.add(heights + " side" + (heights == 1 ? "'s" : "s'") + " start and end heights");
		if (locks > 0)
			dropped.add(locks + " locked barrier" + (locks == 1 ? "" : "s"));
		if (edges > 0)
			dropped.add(edges + " side" + (edges == 1 ? "'s" : "s'") + " edge mode or tangents");
		if (curbs > 0)
			dropped.add(curbs + " border" + (curbs == 1 ? "'s" : "s'") + " strips (curbs, walls and fences past its own slice)");
		if (invisible > 0)
			dropped.add(invisible + " invisible barrier" + (invisible == 1 ? "" : "s"));
		return dropped;
	}

	private boolean confirmWriteVersion()
	{
		int version = trackData.getHeader().getVersion();
		if (version != 3 && version != 5)
			return true;

		boolean canKeep = !(version == 5 && getGameType() == GameType.TORCS);
		String message;
		String[] options;
		if (canKeep)
		{
			message = "This is a version " + version + " track.\n" +
				"Keep version " + version + ", or convert the track to version 4?";
			options = new String[] {"Keep version " + version, "Convert to version 4", "Abort"};
			// what converting can't keep
			for (String warning : utils.circuit.Version3.getReboundWarnings(this))
				message += "\n\nConverting: " + warning;
		}
		else
		{
			message = "This is a version 5 track.\n" +
				"TORCS can't load version 5 tracks. Convert it to version 4?";
			options = new String[] {"Convert to version 4", "Abort"};
		}
		message += "\n\n" + CONVERTING_CANT_BE_UNDONE;

		// keeping the version doesn't change the track, so it is the default
		// where it is offered
		int choice = JOptionPane.showOptionDialog(this, message,
			"Track Version", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
			null, options, options[0]);
		if (canKeep && choice == 0)
			return true;
		if (choice != (canKeep ? 1 : 0))
			return false;

		convertToVersion4();
		return true;
	}

	public static final String CONVERTING_CANT_BE_UNDONE = "Converting to version 4 can't be undone, and clears the undo history.";

	/**
	 * Converts a version 3 or 5 track to version 4. It can't be undone, and the undo
	 * history is cleared: undoing an edit from before would bring back what the
	 * conversion changed (a segment as it was in the version 3 track).
	 */
	public void convertToVersion4()
	{
		if (trackData.getHeader().getVersion() == 3)
			utils.circuit.Version3.convertToVersion4(this);
		trackData.getHeader().setVersion(4);
		documentIsModified = true;
		Undo.clear();
	}

	/**
	 * Writes the track xml.
	 *
	 * @return true if it was written; on failure the user has been shown the error
	 */
	public boolean exportTrack()
	{
		return exportTrack(true);
	}

	/** @return the building a building line is round: its name less the ring's number, for a building with several rings */
	private static String building(utils.circuit.ObjShapeRelief line)
	{
		// osm-building-way-123, or osm-building-relation-456-2 for its second ring
		return String.valueOf(line.getReliefName()).replaceFirst("^(" + java.util.regex.Pattern.quote(utils.circuit.Reliefs.BUILDING_PREFIX)
			+ "[a-z]+-\\d+)-\\d+$", "$1");
	}

	/**
	 * Drops the building lines (Reliefs.getBuildingReliefs) the track has come too
	 * near since they were made (BuildingReliefs.tooNear): a line across a side stops
	 * trackgen. The relief file is written again without them.
	 *
	 * @return how many were dropped
	 */
	private int dropBuildingLinesNearTrack()
	{
		List<utils.circuit.ObjShapeRelief> lines = getReliefs().getBuildingReliefs();
		if (lines.isEmpty())
			return 0;
		utils.circuit.GameTrack track;
		try
		{
			track = utils.circuit.GameTrack.build(this);
		}
		catch (RuntimeException e)
		{
			return 0;
		}
		List<utils.circuit.ObjShapeRelief> near = utils.circuit.BuildingReliefs.tooNear(lines, track);
		if (near.isEmpty())
			return 0;
		// a building with several rings has a line for each: all of them go
		java.util.Set<String> buildings = new java.util.HashSet<String>();
		for (utils.circuit.ObjShapeRelief line : near)
			buildings.add(building(line));
		List<utils.circuit.ObjShapeRelief> kept = new ArrayList<utils.circuit.ObjShapeRelief>();
		for (utils.circuit.ObjShapeRelief line : lines)
			if (!near.contains(line) && !buildings.contains(building(line)))
				kept.add(line);
		getReliefs().setBuildingReliefs(kept);
		return buildings.size();
	}

	/**
	 * Offers to make the terrain's elevation map (generateElevationMap) before Export
	 * All, when the track has none and one can be made (ElevationMapJob.missing):
	 * without it trackgen builds the terrain down (or up) to one height at its border.
	 * Asked again when none was made.
	 *
	 * @return whether to export; false for Cancel
	 */
	private boolean offerElevationMap()
	{
		String missing;
		while ((missing = utils.geo.ElevationMapJob.missing(this)) != null)
		{
			Object[] options = { "Create One...", "Export Without", "Cancel" };
			int answer = JOptionPane.showOptionDialog(this, missing + "\n\nCreate an elevation map from the ground's real heights first? The export goes on once its window is closed.",
				"No Elevation Map", JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
			if (answer == JOptionPane.NO_OPTION)
				return true;
			if (answer != JOptionPane.YES_OPTION)
				return false;
			generateElevationMap();
		}
		return true;
	}

	/**
	 * Writes the track xml.
	 *
	 * @param askVersion whether to ask about writing a version 3 or 5 track (false
	 *        when the caller has already asked)
	 * @return true if it was written; false if it wasn't (the user has been shown
	 *         the error, or aborted)
	 */
	private boolean exportTrack(boolean askVersion)
	{
		if (trackData == null)
		{
			message("No track", "Nothing to export");
			return false;
		}
		if (askVersion && (!confirmWriteVersion() || !confirmDropExperimental()))
			return false;

		String fileName = Properties.getInstance().getPath();
		String trackName = fileName.substring(fileName.lastIndexOf(sep) + 1);
		fileName = fileName + sep + trackName + ".xml";

		//System.out.println("exportTrack writing : " + fileName);

		// building lines the track has come too near since they were made: left out
		int dropped = dropBuildingLinesNearTrack();

		XmlWriter xmlWriter = new XmlWriter(this);

		try
		{
			xmlWriter.writeXml(fileName, trackName);
			// the file has the numbers now, not the text the game read differently
			trackData.clearFileTexts();
			if (view.segmentParamDialog != null)
				view.segmentParamDialog.showFileTexts();
			if (dropped > 0)
				JOptionPane.showMessageDialog(this, dropped + (dropped == 1 ? " building's relief line was" : " buildings' relief lines were")
					+ " too near the track as it is now (within " + number(utils.circuit.BuildingReliefs.CLEAR) + " m of its road, sides or barriers),\n"
					+ "which have moved since the elevation map was made, so " + (dropped == 1 ? "it was" : "they were")
					+ " left out of the relief file: trackgen can't build the terrain\nwhere a line crosses a side (\"EasyMesh cannot recover the boundary side\")."
					+ " The ground under " + (dropped == 1 ? "it" : "them") + " is still flat in the elevation map.\n\n"
					+ "Making the elevation map again (Properties > Terrain > Generate) brings it and the building lines up to date with the track.",
					"Building Lines", JOptionPane.INFORMATION_MESSAGE);
			return true;
		}
		catch (XmlWriter.ReferencedFileException e)
		{
			JOptionPane.showMessageDialog(this,
				"Wrote " + fileName + " but couldn't write:\n\n" + e.getLocalizedMessage(),
				"Export track", JOptionPane.ERROR_MESSAGE);
			return false;
		}
		catch (Exception e)
		{
			JOptionPane.showMessageDialog(this,
				"Couldn't write : " + fileName + "\n\n" + e.getLocalizedMessage(),
				"Export track", JOptionPane.ERROR_MESSAGE);
			return false;
		}
	}
	public final class ExportAllAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ExportAllAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				message("No track", "Nothing to export");
				return;
			}
			if (offerElevationMap() && exportTrack())
				exportAc3d(null, false);
		}
	}
	public final class ExportAllACCAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ExportAllACCAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				message("No track", "Nothing to export");
				return;
			}
			if (offerElevationMap() && exportTrack())
				exportAc3d(null, true);
		}
	}
	public final class ExportAllACCWithRacelineAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ExportAllACCWithRacelineAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				message("No track", "Nothing to export");
				return;
			}
			if (offerElevationMap() && exportTrack())
				exportAc3d(" -r", true);
		}
	}
	public final class ExportAC3Action extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ExportAC3Action(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				message("No track", "Nothing to export");
				return;
			}
			exportAc3d(null, false);
		}
	}
	public final class ExportACCAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ExportACCAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				message("No track", "Nothing to export");
				return;
			}
			exportAc3d(null, true);
		}
	}
	public final class ExportACCWithRacelineAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ExportACCWithRacelineAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				message("No track", "Nothing to export");
				return;
			}
			exportAc3d(" -r", true);
		}
	}

	public final class ExportAC3E0Action extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ExportAC3E0Action(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				message("No track", "Nothing to export");
				return;
			}
			exportAc3d(" -E 0", false);
		}
	}
	public final class ExportAC3E1Action extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ExportAC3E1Action(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				message("No track", "Nothing to export");
				return;
			}
			exportAc3d(" -E 1", false);
		}
	}
	public final class ExportAC3E2Action extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ExportAC3E2Action(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				message("No track", "Nothing to export");
				return;
			}
			exportAc3d(" -E 2", false);
		}
	}
	public final class ExportAC3E3Action extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ExportAC3E3Action(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				message("No track", "Nothing to export");
				return;
			}
			exportAc3d(" -E 3", false);
		}
	}
	public final class ExportAC3E4Action extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ExportAC3E4Action(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				message("No track", "Nothing to export");
				return;
			}
			exportAc3d(" -E 4", false);
		}
	}
	public final class ExportAC3RacelineAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ExportAC3RacelineAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			if (trackData == null)
			{
				message("No track", "Nothing to export");
				return;
			}
			exportAc3d(" -r", false);
		}
	}
	/**
	 * Saves the picture of the track the game's track menu shows in the track's
	 * folder: TORCS's map, &lt;name&gt;.png, or Speed Dreams' and CSR's outline,
	 * outline.png (see TrackMapImage).
	 */
	private class TrackMapAction extends AbstractAction
	{
		private static final long	serialVersionUID	= 1L;

		TrackMapAction()
		{
			update();
		}

		/** @return true for TORCS's map, false for Speed Dreams' and CSR's outline */
		private boolean map()
		{
			return gameType == GameType.TORCS;
		}

		/** Names it for the game */
		void update()
		{
			// before the editor's game is set
			if (gameType == null)
				return;
			putValue(NAME, map() ? "Track Map" : "Track Outline");
			putValue(SHORT_DESCRIPTION, map() ? "Save the map TORCS's track menu shows, <name>.png, in the track's folder"
				: "Save the outline " + gameType.getName() + (gameType.getName().endsWith("s") ? "'" : "'s") + " track menu shows, outline.png, in the track's folder");
		}

		public void actionPerformed(ActionEvent e)
		{
			String title = map() ? "Track Map" : "Track Outline";
			if (trackData == null)
			{
				message(title, "Nothing to export");
				return;
			}
			String path = Properties.getInstance().getPath();
			if (path == null || path.isEmpty() || !new File(path).isDirectory())
			{
				message(title, "Save the track first: the picture goes in the track's folder.");
				return;
			}
			File folder = new File(path).getAbsoluteFile();
			File file = new File(folder, map() ? folder.getName() + ".png" : "outline.png");
			utils.circuit.GameTrack track = utils.circuit.GameTrack.build(EditorFrame.this);
			if (track == null)
			{
				message(title, "The track has no segments to draw.");
				return;
			}
			java.awt.image.BufferedImage image;
			try
			{
				image = TrackMapImage.render(track, map());
			}
			catch (TrackMapImage.NotDrawableException ex)
			{
				message(title, ex.getMessage());
				return;
			}
			if (file.exists() && JOptionPane.showConfirmDialog(EditorFrame.this, file.getName() + " is already in the track's folder. Replace it?",
				title, JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
				return;
			try
			{
				utils.AtomicFile.write(file.toPath(), temp ->
				{
					if (!javax.imageio.ImageIO.write(image, "png", temp))
						throw new IOException("no PNG writer");
				});
			}
			catch (IOException ex)
			{
				message(title, "Couldn't save " + file.getName() + ": " + utils.FileProblem.reason(ex, file.toPath(), true));
				return;
			}
			message(title, "Saved " + file.getPath());
		}
	}

	public final class PropertiesAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public PropertiesAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			propertiesDialog();
		}
	}
	public final class CalcDeltaAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public CalcDeltaAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			calculateDeltas();
		}
	}

	public final class ImportAction extends AbstractAction
	{
		private static final long serialVersionUID = 1L;

		public ImportAction(String text, ImageIcon icon, String desc, Integer mnemonic)
		{
			super(text, icon);
			putValue(SHORT_DESCRIPTION, desc);
			putValue(MNEMONIC_KEY, mnemonic);
		}
		public void actionPerformed(ActionEvent e)
		{
			importTrack();
		}
	}

	/**
	 * Closes the open or imported track without opening another, asking to save it
	 * first if it was changed. With no track open, changing the game in the
	 * preferences doesn't read (and maybe convert) a track again.
	 */
	public void closeTrack()
	{
		if (trackData == null || !canClose())
			return;

		closeTrackWindows();
		trackData = null;
		view3D = null;
		Undo.clear();
		documentIsModified = false;
		// the background image belongs to the closed track
		clearBackgroundImage();
		showTitle(null);
		refresh();
		if (view != null)
			view.fireTrackChanged();
	}

	public void importTrack()
	{
		// cancel keeps the current track
		if (trackData != null && !canClose())
			return;

		Boolean old = UIManager.getBoolean("FileChooser.readOnly");
		UIManager.put("FileChooser.readOnly", Boolean.TRUE);
		JFileChooser fc = new JFileChooser();
		fc.setSelectedFiles(null);
		fc.setSelectedFile(null);
		fc.rescanCurrentDirectory();
		fc.setApproveButtonMnemonic(0);
		fc.setDialogTitle("Import track from Xml");
		fc.setFileHidingEnabled(false);
		fc.setVisible(true);
		fc.setCurrentDirectory(tracksChooserDirectory());
		CustomFileFilter filter = new CustomFileFilter();

		filter.addValid(".xml");
		filter.addInvalid(".prj.xml");
		filter.setDescription("*.xml");
		fc.setFileFilter(filter);
		int result = fc.showOpenDialog(this);
		UIManager.put("FileChooser.readOnly", old);
		if (result ==JFileChooser.APPROVE_OPTION)
		{
			importTrackFile(fc.getSelectedFile().toString());
		}
	}

	/**
	 * Imports a track file without its project, and puts it in the recent files.
	 */
	private void importTrackFile(String xmlFileName)
	{
		// moved or deleted since (a recent file)
		if (!new File(xmlFileName).isFile())
		{
			removeRecentFile(xmlFileName);
			JOptionPane.showMessageDialog(this, "The track file doesn't exist:\n" + xmlFileName
				+ "\n\nIt has been moved or deleted, so it's taken off the recent files.", "Open Track", JOptionPane.ERROR_MESSAGE);
			return;
		}
		// no project, so none of the open track's project settings apply: no
		// background image, saved view or pit generator settings, and the segment
		// name counters start from the names the file has
		Properties oldProperties = Properties.getInstance();
		Properties properties = new Properties();
		properties.setPath(xmlFileName.substring(0, xmlFileName.lastIndexOf(sep)));
		Properties.setInstance(properties);
		File file = new File(xmlFileName);
		if (!readFile(file))
		{
			// the current track is still open, so keep its project settings
			Properties.setInstance(oldProperties);
		}
		else
		{
			// no saved view: show all of it
			fitView();
			updateRecentFiles(xmlFileName);
		}
	}

	/**
	 * Closes the windows that show or edit the track that was open, when another
	 * track replaces it. Left open they would show the old track, and editing in
	 * them would change a track that is no longer open.
	 */
	private void closeTrackWindows()
	{
		if (view != null)
			view.trackReplaced();

		// a copied object belongs to the track that was open
		setPasteObject(false);

		for (Window window : Window.getWindows())
		{
			if (window.isDisplayable() &&
				(window instanceof TrackObjectDialog || window instanceof DeltaPanel || window instanceof CheckDialog
					|| window instanceof OsmPitsDialog))
			{
				window.dispose();
			}
		}
		// (its pits were found for the track that was open)
		osmPitsDialog = null;
	}

	/**
	 * Reads a track into a new TrackData. If anything goes wrong the track that
	 * was open before stays open, so a half-read track can't be saved over the file.
	 *
	 * @return true if the track was read
	 */
	public boolean readFile(File file)
	{
		//System.out.println("readFile : " + file.getAbsolutePath());

		TrackData previous = trackData;
		// the track's own data folder, if it has one, before it is read: it reads the
		// default surfaces
		String previousDataDirectory = trackDataDirectory;
		useTrackDataDirectory(TrackFolders.dataDirectoryOf(file.getAbsoluteFile().getParentFile()));
		trackData = new TrackData();
		List<String> numberWarnings = null;

		try
		{
			TrackLoader loader = new TrackLoader(this, readNotices());
			numberWarnings = loader.read(file);

			// TORCS has no version 5 loader, so a version 5 track has to become version 4
			boolean convertToVersion4 = false;
			if (getGameType() == GameType.TORCS && trackData.getHeader().getVersion() == 5)
			{
				String[] options = {"Convert to version 4", "Abort"};
				int choice = JOptionPane.showOptionDialog(this,
					file.getName() + " is a version 5 track.\n" +
					"TORCS can't load version 5 tracks. Convert it to version 4?",
					"Track Version", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
					null, options, options[1]);
				if (choice != 0)
				{
					trackData = previous;
					useTrackDataDirectory(previousDataDirectory);
					refresh();
					return false;
				}
				convertToVersion4 = true;
			}

			// a freshly loaded track has nothing to save, and nothing to undo
			documentIsModified = false;
			// the 3D view's camera is the one in its project, if it has one
			view3D = null;
			Undo.clear();
			// the previous track's object map selection doesn't apply
			currentObjectMap = -1;
			closeTrackWindows();

			if (convertToVersion4)
			{
				// converted, but not yet saved
				trackData.getHeader().setVersion(4);
				documentIsModified = true;
			}

			// what saving won't keep from the file, and the values it changes, for the
			// Check dialog, as saving would write the track now
			loader.findSavingChanges();
		}
		catch (Exception e)
		{
			e.printStackTrace();
			trackData = previous;
			useTrackDataDirectory(previousDataDirectory);
			String reason = e.getLocalizedMessage();
			if (reason == null || reason.isEmpty())
				reason = e.toString();
			if (e instanceof RuntimeException)
				reason = "The editor ran into something in the file it couldn't handle:\n" + e.toString();
			JOptionPane.showMessageDialog(this,
				"Couldn't read : " + file.getAbsolutePath() + "\n\n" + reason +
				(previous != null ? "\n\nThe track that was open is still open." : ""),
				"Read Track", JOptionPane.ERROR_MESSAGE);
			refresh();
			return false;
		}
		// the Georeference from the project, where the track's file has none
		takeProjectGeoreference();
		refresh();

		showTitle(file.getAbsolutePath());

		showNumberWarnings(file, numberWarnings);
		// what it has that isn't shown, used or saved outside experimental mode
		showExperimentalValues();
		return true;
	}

	/**
	 * Tells the user about values the game reads differently than they are written,
	 * since saving the track writes them the way the game reads them.
	 */
	private void showNumberWarnings(File file, List<String> warnings)
	{
		if (warnings == null || warnings.isEmpty())
			return;

		final int maxShown = 20;
		StringBuilder text = new StringBuilder(file.getName() + ":\n\n");
		for (int i = 0; i < warnings.size() && i < maxShown; i++)
			text.append(warnings.get(i)).append("\n");
		if (warnings.size() > maxShown)
			text.append("... and ").append(warnings.size() - maxShown).append(" more\n");

		JOptionPane.showMessageDialog(this, text.toString(), "Read Track", JOptionPane.WARNING_MESSAGE);
	}

	/**
	 *
	 */
	private void calculateDeltas()
	{
		if (trackData == null)
		{
			message("No track", "Can't calculate deltas.");
			return;
		}
		DeltaPanel tg = new DeltaPanel(this, "", false);
		//tg.setModal(false);
		tg.setVisible(true);
	}


	public void refresh()
	{
		// a track opened, made or imported, or its Georeference changed (Properties,
		// undo, redo)
		updateExperimentalTools();
		if (toggleButtonOsmBarriers != null && toggleButtonOsmBarriers.isSelected())
			showOsmBarriers(true);
		if (toggleButtonOsmBuildings != null && toggleButtonOsmBuildings.isSelected())
			showOsmBuildings(true);
		if (toggleButtonOsmTrees != null && toggleButtonOsmTrees.isSelected())
			showOsmTrees(true);
		view.redrawCircuit();
		this.validate();
		this.repaint();
	}

	public void writeTrack()
	{
		if (trackData == null)
		{
			message("No track", "Can't write track.");
			return;
		}
		String filePath = Properties.getInstance().getPath();
		String trackName = filePath.substring(filePath.lastIndexOf(sep) + 1);
		String filename = Properties.getInstance().getPath() + sep + trackName + "-track.ac";

		Ac3d track = new Ac3d();
		Ac3dMaterial material = new Ac3dMaterial("");

		material.setRgb(new double[] { 0.4, 0.4, 0.4} );
		material.setAmb(new double[] { 0.8, 0.8, 0.8 } );
		material.setEmis(new double[] { 0.4, 0.4, 0.4 } );
		material.setSpec(new double[] { 0.5, 0.5, 0.5 } );
		material.setShi(50);
		material.setTrans(0);

		Ac3dObject world = new Ac3dObject("world", 3);

		track.getMaterials().add(material);
		track.setRoot(world);

		Ac3dObject group = new Ac3dObject("group", 5);
		group.setName("track");
		world.addKid(group);

		// the road's texture and texture coordinates, as trackgen makes them
		java.util.List<RoadTexture> mappings = RoadTexture.of(this);
		int segmentIndex = 0;

		for (Segment segment : trackData.getSegments())
		{
			Ac3dObject object = new Ac3dObject("poly", 0);

			object.setName(segment.getName());

			RoadTexture mapping = mappings.get(segmentIndex++);
			object.setTexture(mapping.texture);

			// the steps the segment was drawn with
			int steps = segment.nbSteps;
			if (segment.points == null || steps <= 0)
				continue;

			int stride = segment.points.length / steps;

			// texture coordinates: u along the road, v across it from 0 on the right
			double across = mapping.vLeft;
			java.util.Vector<double[]> uv = new java.util.Vector<double[]>();

			for (int i = 0; i < steps; i++)
			{
				int offset = i * stride;

				if (i == 0)
				{
					uv.add(new double[] { mapping.u(0, steps), across });
					uv.add(new double[] { mapping.u(0, steps), 0 });
				}

				uv.add(new double[] { mapping.u(i + 1, steps), across });
				uv.add(new double[] { mapping.u(i + 1, steps), 0 });

				if (i == 0)
				{
					object.getVertices().add(new double[] { segment.getPoints()[0].x, segment.getPoints()[0].z, -segment.getPoints()[0].y } );
					object.getVertices().add(new double[] { segment.getPoints()[3].x, segment.getPoints()[3].z, -segment.getPoints()[3].y } );
				}

				object.getVertices().add(new double[] { segment.getPoints()[offset + 1].x, segment.getPoints()[offset + 1].z, -segment.getPoints()[offset + 1].y } );
				object.getVertices().add(new double[] { segment.getPoints()[offset + 2].x, segment.getPoints()[offset + 2].z, -segment.getPoints()[offset + 2].y } );
			}

			for (int i = 0; i < steps; i++)
			{
				for (int j = 0; j < 2; j++)
				{
					Ac3dSurface surface = new Ac3dSurface();

					surface.setPolygon();
					surface.setSingleSided();
					surface.setSmoothShaded();
					surface.setMat(0);

					int[] refs = j == 0 ? new int[] { (i * 2) + 0, (i * 2) + 1, (i * 2) + 2 }
										: new int[] { (i * 2) + 2, (i * 2) + 1, (i * 2) + 3 };
					for (int ref : refs)
					{
						surface.addRef(ref, uv.get(ref)[0], uv.get(ref)[1]);
					}
					object.addSurface(surface);
				}
			}

			group.addKid(object);
		}

		try
		{
			track.write(filename);
		}
		catch (IOException e)
		{
			JOptionPane.showMessageDialog(this,
				"Couldn't write : " + filename + "\n\n" + e.getLocalizedMessage(),
				"Dump AC3D", JOptionPane.ERROR_MESSAGE);
		}
	}

	//	 Exit when window close

	protected void processWindowEvent(WindowEvent e)
	{
		if (e.getID() == WindowEvent.WINDOW_CLOSING && documentIsModified)
		{
			// close request
			if (!canClose())
			{
				// cancel close request
				return;
			}
		}
		else if (e.getID() == WindowEvent.WINDOW_CLOSING)
		{
			saveViewIfChanged();
		}
		super.processWindowEvent(e);
		if (e.getID() == WindowEvent.WINDOW_CLOSING)
		{
			exit();
		}
	}

	public void message(String title, String msg)
	{
		if (title == null)
		{
			title = "Message";
		}
		JOptionPane.showMessageDialog(this, msg, title, JOptionPane.PLAIN_MESSAGE);
	}

	public void exit()
	{
		if (defaultSurfacesDialog != null)
		{
			getProject().setDefaultSurfacesDialogX(defaultSurfacesDialog.getX());
			getProject().setDefaultSurfacesDialogY(defaultSurfacesDialog.getY());
			defaultSurfacesDialog.setVisible(false);
		}

		if (defaultObjectsDialog != null)
		{
			getProject().setDefaultObjectsDialogX(defaultObjectsDialog.getX());
			getProject().setDefaultObjectsDialogY(defaultObjectsDialog.getY());
			defaultObjectsDialog.setVisible(false);
		}

		getProject().setFrameX(this.getX());
		getProject().setFrameY(this.getY());

		preferences.putInt("X", this.getX());
		preferences.putInt("Y", this.getY());
		preferences.putInt("Width", this.getWidth());
		preferences.putInt("Height", this.getHeight());
		preferences.putInt("SegmentEditorX", getProject().getSegmentEditorX());
		preferences.putInt("SegmentEditorY", getProject().getSegmentEditorY());
		preferences.putInt("SegmentEditorWidth", getProject().getSegmentEditorWidth());
		preferences.putInt("SegmentEditorHeight", getProject().getSegmentEditorHeight());
		preferences.putInt("PropertiesEditorX", getProject().getPropertiesEditorX());
		preferences.putInt("PropertiesEditorY", getProject().getPropertiesEditorY());
		preferences.putInt("PropertiesEditorTab", getProject().getPropertiesEditorTab());
		preferences.putInt("PropertiesEditorSurfaceTab", getProject().getPropertiesEditorSurfaceTab());
		preferences.putInt("PropertiesEditorObjectTab", getProject().getPropertiesEditorObjectTab());
		preferences.putInt("PropertiesEditorCameraTab", getProject().getPropertiesEditorCameraTab());
		preferences.putInt("PropertiesEditorLightTab", getProject().getPropertiesEditorLightTab());
		preferences.put("PropertiesEditorTerrainTabName", getProject().getPropertiesEditorTerrainTab());
		// was the tab's number, which changes with the game
		preferences.remove("PropertiesEditorTerrainTab");
		preferences.putInt("DefaultSurfacesDialogX", getProject().getDefaultSurfacesDialogX());
		preferences.putInt("DefaultSurfacesDialogY", getProject().getDefaultSurfacesDialogY());
		preferences.putInt("DefaultObjectsDialogX", getProject().getDefaultObjectsDialogX());
		preferences.putInt("DefaultObjectsDialogY", getProject().getDefaultObjectsDialogY());
		preferences.putInt("TrackgenDialogX", getProject().getTrackgenDialogX());
		preferences.putInt("TrackgenDialogY", getProject().getTrackgenDialogY());
		preferences.putInt("PreferencesDialogX", getProject().getPreferencesDialogX());
		preferences.putInt("PreferencesDialogY", getProject().getPreferencesDialogY());
		preferences.putInt("NewProjectDialogX", getProject().getNewProjectDialogX());
		preferences.putInt("NewProjectDialogY", getProject().getNewProjectDialogY());
		preferences.putInt("CheckDialogX", getProject().getCheckDialogX());
		preferences.putInt("CheckDialogY", getProject().getCheckDialogY());
		preferences.putInt("CheckDialogWidth", getProject().getCheckDialogWidth());
		preferences.putInt("CheckDialogHeight", getProject().getCheckDialogHeight());
		preferences.putInt("BarrierDialogX", getProject().getBarrierDialogX());
		preferences.putInt("BarrierDialogY", getProject().getBarrierDialogY());
		preferences.putInt("BarrierDialogWidth", getProject().getBarrierDialogWidth());
		preferences.putInt("BarrierDialogHeight", getProject().getBarrierDialogHeight());
		preferences.putInt("OsmImportDialogX", getProject().getOsmImportDialogX());
		preferences.putInt("OsmImportDialogY", getProject().getOsmImportDialogY());
		preferences.putInt("OsmImportDialogWidth", getProject().getOsmImportDialogWidth());
		preferences.putInt("OsmImportDialogHeight", getProject().getOsmImportDialogHeight());
		preferences.putInt("BackgroundImageDialogX", getProject().getBackgroundImageDialogX());
		preferences.putInt("BackgroundImageDialogY", getProject().getBackgroundImageDialogY());
		preferences.putInt("BackgroundImageDialogWidth", getProject().getBackgroundImageDialogWidth());
		preferences.putInt("BackgroundImageDialogHeight", getProject().getBackgroundImageDialogHeight());
		preferences.putInt("AlignImageDialogX", getProject().getAlignImageDialogX());
		preferences.putInt("AlignImageDialogY", getProject().getAlignImageDialogY());
		preferences.putInt("AlignImageDialogWidth", getProject().getAlignImageDialogWidth());
		preferences.putInt("AlignImageDialogHeight", getProject().getAlignImageDialogHeight());
		preferences.putBoolean("AlignImageDialogFilled", getProject().isAlignImageDialogFilled());
		preferences.putInt("DeltaDialogX", getProject().getDeltaDialogX());
		preferences.putInt("DeltaDialogY", getProject().getDeltaDialogY());

		System.exit(0);
	}

	/* (non-Javadoc)
	 * @see java.awt.event.MouseListener#mouseClicked(java.awt.event.MouseEvent)
	 */
	public void mouseClicked(MouseEvent e)
	{
		// TODO Auto-generated method stub

	}

	/* (non-Javadoc)
	 * @see java.awt.event.MouseListener#mouseEntered(java.awt.event.MouseEvent)
	 */
	public void mouseEntered(MouseEvent e)
	{
		// TODO Auto-generated method stub

	}

	/* (non-Javadoc)
	 * @see java.awt.event.MouseListener#mouseExited(java.awt.event.MouseEvent)
	 */
	public void mouseExited(MouseEvent e)
	{
		// TODO Auto-generated method stub

	}

	/* (non-Javadoc)
	 * @see java.awt.event.MouseListener#mousePressed(java.awt.event.MouseEvent)
	 */
	public void mousePressed(MouseEvent e)
	{
		// TODO Auto-generated method stub

	}

	/* (non-Javadoc)
	 * @see java.awt.event.MouseListener#mouseReleased(java.awt.event.MouseEvent)
	 */
	public void mouseReleased(MouseEvent e)
	{
		System.out.println("Mouse released");
		getProject().setFrameX(this.getX());
		getProject().setFrameY(this.getY());
	}

	/* (non-Javadoc)
	 * @see java.awt.event.WindowStateListener#windowStateChanged(java.awt.event.WindowEvent)
	 */
	public void windowStateChanged(WindowEvent e)
	{
		// TODO Auto-generated method stub
		System.out.println("windowStateChanged");
	}


	/**
	 * This method initializes calculateDeltaButton
	 *
	 * @return javax.swing.JButton
	 */
	private JButton getCalculateDeltaButton() {
		if (calculateDeltaButton == null) {
			calculateDeltaButton = new JButton();
			calculateDeltaButton.setAction(calcDeltaAction);
			if (calculateDeltaButton.getIcon() != null)
			{
				calculateDeltaButton.setText("");
			}
		}
		return calculateDeltaButton;
	}

	public void clearDefaultSurfacesDialog()
	{
		defaultSurfacesDialog = null;
	}

	public void clearDefaultObjectsDialog()
	{
		defaultObjectsDialog = null;
	}

	public String getObjectColorName(int rgb)
	{
		return TrackLoader.objectColorName(this, rgb);
	}

	public Set<String> getObjectColorNames()
	{
		Vector<TrackObject>	trackObjects = trackData.getTrackObjects();
		Set<String> set = new HashSet<String>();

		for (int i = 0; i < trackObjects.size(); i++)
		{
			set.add(trackObjects.get(i).getName());
		}

		for (int i = 0; i < defaultObjects.size(); i++)
		{
			set.add(defaultObjects.get(i).getName());
		}

		return set;
	}

	/**
	 * @return the color of the track's or the default object with the name, the
	 *         track's first; 0 when there is none
	 */
	public int getObjectColor(String name)
	{
		Vector<TrackObject>	trackObjects = trackData.getTrackObjects();

		// compared by text: a name typed or read from a file is another string
		for (int i = 0; i < trackObjects.size(); i++)
		{
			if (java.util.Objects.equals(trackObjects.get(i).getName(), name))
			{
				return trackObjects.get(i).getColor();
			}
		}

		for (int i = 0; i < defaultObjects.size(); i++)
		{
			if (java.util.Objects.equals(defaultObjects.get(i).getName(), name))
			{
				return defaultObjects.get(i).getColor();
			}
		}

		return 0;
	}

	public Segment getSegment(String name)
	{
		return trackData.getSegments().getSegment(name);
	}

	public TerrainGeneration getTerrainGeneration()
	{
		return trackData.getTerrainGeneration();
	}

	public Vector<ObjectMap> getObjectMaps()
	{
		return trackData.getObjectMaps();
	}

	public Vector<GraphicObject> getGraphicObjects()
	{
		return trackData.getGraphicObjects();
	}

	public Reliefs getReliefs()
	{
		return trackData.getReliefs();
	}

	public Pits getPits()
	{
		return trackData.getMainTrack().getPits();
	}
}
