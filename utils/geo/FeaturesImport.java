package utils.geo;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import utils.CommandFile;
import utils.Properties;
import utils.TrackFitter;
import utils.check.TrackContext;
import utils.circuit.BarrierSides;
import utils.circuit.Georeference;
import utils.circuit.Point3D;
import utils.circuit.RoadSurface;
import utils.circuit.Segment;

/**
 * Sides from OpenStreetMap's barriers, without a window: what Track &gt; Features
 * from OpenStreetMap does (gui.OsmFeaturesDialog shows it), and what the import
 * command does after the track's import (then barriers). It reads the walls, guard
 * rails, tyre walls and fences around the track (where its Georeference puts it), and
 * the kerbs, the outline of the track's surface, the ground's surfaces, the run-offs,
 * the marshal posts, the buildings and trees in the same download; finds which
 * segments' sides have one beside them (match), fitting the track again first just
 * after its import so its segments end where they end; and gives those sides their
 * widths, barriers, heights, curbs and surfaces (apply, see BarrierSides). The
 * download is kept in the track's source folder (SAVED), to find again without it.
 */
public final class FeaturesImport
{
	/** the download kept in the track's source folder */
	public static final String	SAVED	= "osm_barriers.json";
	/** the section of a command file with the import's values (section) */
	public static final String	SECTION	= "osm features import";
	/** the names the section's values may have (section), in its order */
	public static final List<String>	NAMES	= Collections.unmodifiableList(Arrays.asList(
		"game", "csr experimental", "barriers", "barriers within", "walls", "guard rail fences", "in front of another", "in front within",
		"walls at the road's level", "road's level within", "road's level off", "fences", "gaps", "side widths", "tight turn blend", "segment ends at barriers",
		"side heights", "side heights source", "ground heights", "split off the ground", "off the ground", "track widths", "curbs", "side surfaces",
		"run-offs", "clear stale run-off borders", "marshal posts", "buildings", "trees", "tree spacing", "zipped corners", "zipped tolerance",
		"fit again", "delete pits"));

	/**
	 * The import's options, as the dialog has them (its controls) or a command file
	 * says (Settings).
	 */
	public interface Options
	{
		/**
		 * How far out from the border's edge a barrier may be, m; NaN for the project's (Properties.getBarrierDistance).
		 *
		 * @return how far out from the border's edge a barrier may be, m; NaN for the project's (Properties.getBarrierDistance)
		 */
		double distance();

		/**
		 * Whether walls, guard rails and tyre walls are used.
		 *
		 * @return whether walls, guard rails and tyre walls are used
		 */
		boolean walls();

		/**
		 * Whether guard rails have a fence on them.
		 *
		 * @return whether guard rails have a fence on them
		 */
		boolean guardRailFence();

		/**
		 * Whether fences are used.
		 *
		 * @return whether fences are used
		 */
		boolean fences();

		/**
		 * Whether a side with no barrier beside it gets none (an invisible one in CSR).
		 *
		 * @return whether a side with no barrier beside it gets none (an invisible one in CSR)
		 */
		boolean gaps();

		/**
		 * Whether segments end where barriers end.
		 *
		 * @return whether segments end where barriers end
		 */
		boolean ends();

		/**
		 * Whether the sides' widths are from where the barriers are (else only their types).
		 *
		 * @return whether the sides' widths are from where the barriers are (else only their types)
		 */
		boolean positions();

		/**
		 * Whether the sides' heights are the ground's at the barriers (CSR, experimental).
		 *
		 * @return whether the sides' heights are the ground's at the barriers (CSR, experimental)
		 */
		boolean heights();

		/**
		 * Whether segments are split where a side's edge is more than off() off the ground.
		 *
		 * @return whether segments are split where a side's edge is more than off() off the ground
		 */
		boolean fit();

		/**
		 * How far off the ground a side's edge may be, m.
		 *
		 * @return how far off the ground a side's edge may be, m
		 */
		double off();

		/**
		 * Whether walls near the road stand at its level.
		 *
		 * @return whether walls near the road stand at its level
		 */
		boolean wallLevel();

		/**
		 * How near the road such a wall is, m.
		 *
		 * @return how near the road such a wall is, m
		 */
		double wallNear();

		/**
		 * How far off the road's level the ground at it may be, m.
		 *
		 * @return how far off the road's level the ground at it may be, m
		 */
		double wallOff();

		/**
		 * Whether barriers in front of another are built in the border.
		 *
		 * @return whether barriers in front of another are built in the border
		 */
		boolean combine();

		/**
		 * How far behind another the barrier behind may be, m.
		 *
		 * @return how far behind another the barrier behind may be, m
		 */
		double innerGap();

		/**
		 * How far each side of a tight turn the barrier it brings in is blended, m; 0 for a step (one width all round only).
		 *
		 * @return how far each side of a tight turn the barrier it brings in is blended, m; 0 for a step
		 */
		double tightTurnBlend();

		/**
		 * Whether the track's widths are from the outline of its surface (CSR, experimental).
		 *
		 * @return whether the track's widths are from the outline of its surface (CSR, experimental)
		 */
		boolean widths();

		/**
		 * Whether there are curbs where OpenStreetMap has kerbs.
		 *
		 * @return whether there are curbs where OpenStreetMap has kerbs
		 */
		boolean curbs();

		/**
		 * Whether the sides get the surfaces of the ground beside the track.
		 *
		 * @return whether the sides get the surfaces of the ground beside the track
		 */
		boolean surfaces();

		/**
		 * Whether run-offs split segments, the narrow ones borders (CSR, experimental).
		 *
		 * @return whether run-offs split segments, the narrow ones borders (CSR, experimental)
		 */
		boolean runoffs();

		/**
		 * Whether marshal posts are objects.
		 *
		 * @return whether marshal posts are objects
		 */
		boolean marshal();

		/**
		 * Whether the download has buildings, towers, poles and advertising.
		 *
		 * @return whether the download has buildings, towers, poles and advertising
		 */
		boolean buildings();

		/**
		 * Whether the download has trees.
		 *
		 * @return whether the download has trees
		 */
		boolean trees();

		/**
		 * How far apart the trees in woods are, m.
		 *
		 * @return how far apart the trees in woods are, m
		 */
		double forestSpacing();

		/**
		 * Whether the track's pits are deleted first.
		 *
		 * @return whether the track's pits are deleted first
		 */
		boolean deletePits();

		/**
		 * How the corners whose sides are zipped are fitted when the track is fitted again.
		 *
		 * @return how the corners whose sides are zipped are fitted when the track is fitted again
		 */
		TrackFitter.Zipped zippedCorners();

		/**
		 * How far a zipped corner's edges may be from the data's, m.
		 *
		 * @return how far a zipped corner's edges may be from the data's, m
		 */
		double zippedTolerance();
	}

	/** What the import needs from where it runs: the editor's window (the dialog), or none (the import command). */
	public interface Host
	{
		/** Works out the track's shapes again after a change (the editor draws it again too). */
		void refresh();

		/**
		 * Says what the import is doing now (the dialog's status line).
		 *
		 * @param text what it's doing
		 */
		void progress(String text);

		/**
		 * Says what's being done while it's done, then what was said before (the dialog's status line).
		 *
		 * @param <T> what it gives
		 * @param text what's being done
		 * @param work it
		 * @return what it gave
		 */
		<T> T during(String text, java.util.function.Supplier<T> work);

		/** The project's changed (the editor's document is modified). */
		void modified();

		/** The editor's own invisible barriers across gaps changed (the 2D view draws them again). */
		void invisibleMatched();

		/**
		 * The import is busy fitting the track again, or done (the editor's wait cursor).
		 *
		 * @param busy whether it's busy now
		 */
		void busy(boolean busy);

		/**
		 * Whether to clear the plan borders with no run-off beside them now (askStaleRunoffs).
		 *
		 * @param names the segment sides with one
		 * @return yes or no; null to call the import off
		 */
		Boolean clearStaleRunoffs(List<String> names);

		/**
		 * Deletes the track's pits (PitLaneFit.deletePits).
		 *
		 * @return the undo step; null when it has none
		 */
		utils.undo.UndoInterface deletePits();

		/**
		 * Apply is done: says what it did (report).
		 *
		 * @param message what it did
		 * @param withHeights whether the sides' heights are the ground's at the barriers
		 */
		void report(String message, boolean withHeights);

		/**
		 * Apply failed (apply).
		 *
		 * @param message what failed, and what became of the track
		 */
		void failed(String message);
	}

	/**
	 * How the dialog shows the options, for the report and the section: which it
	 * shows for the track, which are greyed out, and their names. The controls are
	 * named as the dialog's fields are (wallsCheck, distanceField).
	 */
	public interface View
	{
		/**
		 * Whether the dialog shows an option.
		 *
		 * @param control an option's control
		 * @return whether it shows it for this track
		 */
		boolean shown(String control);

		/**
		 * Whether an option can be changed.
		 *
		 * @param control an option's control
		 * @return whether it can (not greyed out)
		 */
		boolean enabled(String control);

		/**
		 * An option's name in the dialog.
		 *
		 * @param control a check box
		 * @return its text
		 */
		String label(String control);
	}

	/** the options' check boxes' texts in the dialog, by the controls' names */
	private static final Map<String, String>	LABELS	= new HashMap<String, String>();
	static
	{
		LABELS.put("wallsCheck", "Walls, guard rails and tyre walls");
		LABELS.put("guardRailFenceCheck", "Guard rails have a fence on them");
		LABELS.put("fencesCheck", "Fences");
		LABELS.put("gapsCheck", "No barrier where OpenStreetMap has none");
		LABELS.put("endsCheck", "Segment ends where barriers end");
		LABELS.put("positionsCheck", "Side widths from where the barriers are");
		LABELS.put("heightsCheck", "Side heights from the ground at the barriers");
		LABELS.put("fitCheck", "Split segments where a side's edge is more than");
		LABELS.put("wallLevelCheck", "Walls within");
		LABELS.put("widthsCheck", "Track widths from the outline of its surface");
		LABELS.put("curbsCheck", "Curbs where OpenStreetMap has kerbs");
		LABELS.put("surfacesCheck", "Side surfaces from the ground beside the track");
		LABELS.put("runoffsCheck", "Run-offs: split segments, narrow ones become borders");
		LABELS.put("marshalCheck", "Marshal posts as objects");
		LABELS.put("buildingsCheck", "Buildings, towers, poles and advertising");
		LABELS.put("treesCheck", "Trees");
		LABELS.put("deletePitsCheck", "Delete the pits first");
		LABELS.put("combineCheck", "Barriers in front of another barrier no more than");
	}
	/** gapsCheck's text where the game's sides with no barrier get an invisible one (CSR) */
	public static final String	INVISIBLE_GAPS	= "Invisible barrier where OpenStreetMap has none";

	/**
	 * An option's name in the dialog.
	 *
	 * @param control an option's check box in the dialog (wallsCheck)
	 * @return its text
	 */
	public static String label(String control)
	{
		String label = LABELS.get(control);
		if (label == null)
			throw new IllegalArgumentException("not an option's check box: " + control);
		return label;
	}

	/**
	 * The options as a command file has them, the ones it doesn't have as the dialog
	 * has them at first for a new track's project (one that keeps none).
	 */
	public static final class Settings implements Options
	{
		/** how far out from the border's edge a barrier may be, m; NaN for the project's (distance) */
		public double				distance		= Double.NaN;
		/** whether walls, guard rails and tyre walls are used (walls) */
		public boolean				walls			= true;
		/** whether guard rails have a fence on them (guardRailFence) */
		public boolean				guardRailFence;
		/** whether fences are used (fences) */
		public boolean				fences			= true;
		/** whether a side with no barrier beside it gets none (gaps) */
		public boolean				gaps;
		/** whether segments end where barriers end (ends) */
		public boolean				ends			= true;
		/** whether the sides' widths are from where the barriers are (positions) */
		public boolean				positions;
		/** whether the sides' heights are the ground's at the barriers (heights) */
		public boolean				heights;
		/** whether segments are split where a side's edge is off the ground (fit) */
		public boolean				fit				= true;
		/** how far off the ground a side's edge may be, m (off) */
		public double				off				= OFF;
		/** whether walls near the road stand at its level (wallLevel) */
		public boolean				wallLevel		= true;
		/** how near the road such a wall is, m (wallNear) */
		public double				wallNear		= WALL_NEAR;
		/** how far off the road's level the ground at it may be, m (wallOff) */
		public double				wallOff			= WALL_OFF;
		/** whether barriers in front of another are built in the border (combine) */
		public boolean				combine			= true;
		/** how far behind another the barrier behind may be, m (innerGap) */
		public double				innerGap		= INNER_GAP;
		/** how far each side of a tight turn the barrier it brings in is blended, m; 0 for a step; NaN for the project's (tightTurnBlend) */
		public double				tightTurnBlend	= Double.NaN;
		/** whether the track's widths are from the outline of its surface (widths) */
		public boolean				widths;
		/** whether there are curbs where OpenStreetMap has kerbs (curbs) */
		public boolean				curbs			= true;
		/** whether the sides get the surfaces of the ground beside the track (surfaces) */
		public boolean				surfaces		= true;
		/** whether run-offs split segments, the narrow ones borders (runoffs) */
		public boolean				runoffs;
		/** whether marshal posts are objects (marshal) */
		public boolean				marshal;
		/** whether the download has buildings, towers, poles and advertising (buildings) */
		public boolean				buildings		= true;
		/** whether the download has trees (trees) */
		public boolean				trees			= true;
		/** how far apart the trees in woods are, m (forestSpacing) */
		public double				forestSpacing	= Properties.DEFAULT_FOREST_SPACING;
		/** whether the track's pits are deleted first (deletePits) */
		public boolean				deletePits;
		/** how the corners whose sides are zipped are fitted when the track is fitted again (zippedCorners) */
		public TrackFitter.Zipped	zippedCorners	= new TrackFitter.Options().zippedCorners;
		/** how far a zipped corner's edges may be from the data's, m (zippedTolerance) */
		public double				zippedTolerance	= new TrackFitter.Options().zippedTolerance;

		/**
		 * The dialog's options at first, for a new track's project: off where the
		 * track can't have them (available: CSR's experimental ones, no barrier where
		 * the game has no style for it, marshal posts where it has no objects), and
		 * outside CSR's experimental mode the side widths from where the barriers are
		 * and no barrier where OpenStreetMap has none (defaultOn).
		 *
		 * @param context the track
		 */
		public Settings(TrackContext context)
		{
			boolean variable = context.getVariableBorderWidth();
			combine = context.getCsrExperimental();
			ends = context.getCsrExperimental();
			gaps = BarrierSides.gapStyle(context) != null && context.getCsrExperimental();
			positions = context.getCsrExperimental();
			heights = variable;
			widths = variable;
			runoffs = context.getCsrExperimental();
			marshal = context.hasGraphicObjects();
		}

		@Override
		public double distance()
		{
			return distance;
		}

		@Override
		public boolean walls()
		{
			return walls;
		}

		@Override
		public boolean guardRailFence()
		{
			return guardRailFence;
		}

		@Override
		public boolean fences()
		{
			return fences;
		}

		@Override
		public boolean gaps()
		{
			return gaps;
		}

		@Override
		public boolean ends()
		{
			return ends;
		}

		@Override
		public boolean positions()
		{
			return positions;
		}

		@Override
		public boolean heights()
		{
			return heights;
		}

		@Override
		public boolean fit()
		{
			return fit;
		}

		@Override
		public double off()
		{
			return off;
		}

		@Override
		public boolean wallLevel()
		{
			return wallLevel;
		}

		@Override
		public double wallNear()
		{
			return wallNear;
		}

		@Override
		public double wallOff()
		{
			return wallOff;
		}

		@Override
		public boolean combine()
		{
			return combine;
		}

		@Override
		public double innerGap()
		{
			return innerGap;
		}

		@Override
		public double tightTurnBlend()
		{
			double length = Double.isNaN(tightTurnBlend) ? Properties.getInstance().getTightTurnBlend() : tightTurnBlend;
			return Double.isNaN(length) ? utils.circuit.TightTurnBlend.LENGTH : length;
		}

		@Override
		public boolean widths()
		{
			return widths;
		}

		@Override
		public boolean curbs()
		{
			return curbs;
		}

		@Override
		public boolean surfaces()
		{
			return surfaces;
		}

		@Override
		public boolean runoffs()
		{
			return runoffs;
		}

		@Override
		public boolean marshal()
		{
			return marshal;
		}

		@Override
		public boolean buildings()
		{
			return buildings;
		}

		@Override
		public boolean trees()
		{
			return trees;
		}

		@Override
		public double forestSpacing()
		{
			return forestSpacing;
		}

		@Override
		public boolean deletePits()
		{
			return deletePits;
		}

		@Override
		public TrackFitter.Zipped zippedCorners()
		{
			return zippedCorners;
		}

		@Override
		public double zippedTolerance()
		{
			return zippedTolerance;
		}
	}

	/**
	 * The options as the dialog would show them for the track, without the dialog:
	 * CSR's experimental ones for a track that has its variable widths (the guard
	 * rails' fences, the barriers in front of another, the segment ends where
	 * barriers end and the run-offs with the experimental preference alone), no
	 * barrier where there's none where the game has a style for it, marshal posts
	 * where it has objects, the pits' option where it has pits; greyed out as the
	 * options they go with have them.
	 */
	public final class Shown implements View
	{
		/** whether the track had pits with a side when the import started (the dialog's Delete the pits first) */
		private final boolean	pits;

		/** The options as shown for the track as it is now (its pits, for Delete the pits first). */
		public Shown()
		{
			utils.circuit.Pits p = context.getTrackData().getMainTrack().getPits();
			pits = p != null && p.getSide() != null;
		}

		@Override
		public boolean shown(String control)
		{
			switch (control)
			{
			case "wallLevelCheck":
			case "wallNearField":
			case "wallOffField":
			case "heightsCheck":
			case "fitCheck":
			case "offField":
			case "widthsCheck":
			case "zippedCombo":
			case "zippedTolField":
			case "refitButton":
				return context.getVariableBorderWidth();
			case "tightBlendField":
				return !context.getVariableBorderWidth();
			case "guardRailFenceCheck":
			case "combineCheck":
			case "innerGapField":
			case "endsCheck":
			case "runoffsCheck":
				return context.getCsrExperimental();
			case "gapsCheck":
				return BarrierSides.gapStyle(context) != null;
			case "marshalCheck":
				return context.hasGraphicObjects();
			case "deletePitsCheck":
				return pits;
			default:
				return true;
			}
		}

		@Override
		public boolean enabled(String control)
		{
			boolean variable = context.getVariableBorderWidth();
			switch (control)
			{
			case "gapsCheck":
				return BarrierSides.gapStyle(context) != null;
			case "guardRailFenceCheck":
				return options.walls();
			case "endsCheck":
				return options.positions();
			case "heightsCheck":
			case "widthsCheck":
				return variable;
			case "fitCheck":
				return variable && options.heights();
			case "offField":
				return variable && options.heights() && options.fit();
			case "wallLevelCheck":
				return options.walls() && variable && options.heights();
			case "wallNearField":
			case "wallOffField":
				return options.walls() && variable && options.heights() && options.wallLevel();
			case "runoffsCheck":
				return context.getCsrExperimental();
			case "marshalCheck":
				return context.hasGraphicObjects();
			case "forestField":
				return options.trees();
			case "innerGapField":
				return options.combine();
			case "zippedCombo":
				return refit != null;
			case "zippedTolField":
				return refit != null && options.zippedCorners().refits();
			default:
				return true;
			}
		}

		@Override
		public String label(String control)
		{
			if (control.equals("gapsCheck") && utils.circuit.GameSides.INVISIBLE.equals(BarrierSides.gapStyle(context)))
				return INVISIBLE_GAPS;
			return FeaturesImport.label(control);
		}
	}

	/** the track */
	private final TrackContext	context;
	/** where it runs */
	private final Host			host;
	/** the options, as they are now */
	private final Options		options;
	/** the side heights' source asked for (a command file's side heights source), else null: as elevationSource chooses */
	public ElevationSource		sourceAsked;

	/**
	 * The import of the track's features, before anything's read.
	 *
	 * @param context the track
	 * @param host where it runs
	 * @param options the options: read each time they're used
	 */
	public FeaturesImport(TrackContext context, Host host, Options options)
	{
		this.context = context;
		this.host = host;
		this.options = options;
		Georeference geo = context.getTrackData().getGeoreference();
		frame = new Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
	}

	/**
	 * An option as a command file has it.
	 *
	 * @param on whether it's on
	 * @return yes or no
	 */
	private static String yes(boolean on)
	{
		return on ? "yes" : "no";
	}

	/**
	 * An option as the report has it.
	 *
	 * @param view the options as the dialog shows them
	 * @param control the option's check box
	 * @param on whether it's on
	 * @return yes or no, and whether it's greyed out (the option it goes with is off,
	 *         or the track can't have it); null when it isn't shown
	 */
	private static String setting(View view, String control, boolean on)
	{
		if (!view.shown(control))
			return null;
		return (on ? "yes" : "no") + (view.enabled(control) ? "" : " (greyed out)");
	}
	/** the track's frame on the earth, as its georeference is (imported again, the track's start can move) */
	private Imagery.Frame			frame;
	/**
	 * the outline's edges as smoothing splines in the track's frame, for the track's
	 * widths: the import's (utils.geo.RacewaySplines.SAVED in the source folder), else
	 * made from the download's outline (edgeSplines); null until asked for
	 */
	private utils.geo.SmoothingSpline.Index	splineEdges;
	/** where splineEdges are from, for the summary; null when the outline's lines are used */
	public String					splinesFrom;
	/** whether splineEdges has been worked out for the frame and outline as they are */
	private boolean					splinesDone;
	/** whether splineEdges are the import's splines, read from the track's source folder (utils.geo.RacewaySplines.SAVED), for the report */
	private boolean					splinesRead;
	/** whether this import deleted the pits (deletePitsCheck), for its summary */
	private boolean					pitsDeleted;
	/** the areas of ground with a surface in the download (grass, sand, gravel) */
	public List<Barriers.SurfaceArea>	grounds			= new ArrayList<Barriers.SurfaceArea>();
	/** the run-offs in the download */
	public List<Barriers.Runoff>		runoffs			= new ArrayList<Barriers.Runoff>();
	/** the kerbs and the outline of the track's surface in the download (CSR, experimental) */
	public List<Barriers.Kerb>		kerbs				= new ArrayList<Barriers.Kerb>();
	/** the marshal posts OpenStreetMap has (motorsport=marshal_post) */
	public List<Barriers.MarshalPost>	marshalPosts		= new ArrayList<Barriers.MarshalPost>();
	/** the features' download as read (readRoad), for the pits' buildings and wall */
	private String					featuresJson;
	/** the outline of the track's surface in the download (CSR, experimental) */
	public List<Raceways.Outline>	outlines			= new ArrayList<Raceways.Outline>();
	/** what the outline and the kerbs give the track, null when they can't (not CSR, experimental) */
	public RoadSurface.Plan		road;
	/**
	 * whether the import clears the plan borders with no run-off beside them now
	 * (RoadSurface.staleRunoffBorders): asked when Import is clicked, as the file
	 * doesn't say whether they're run-offs' from an import before or the user's own
	 */
	private boolean					clearStaleRunoffs	= true;
	/** how many sides' plan borders this import cleared (clearStaleRunoffs) */
	private int						runoffsCleared;
	/**
	 * how many sides had a plan border with no run-off beside them when Apply was
	 * clicked (askStaleRunoffs), for the report: -1 when they weren't looked for
	 */
	private int						staleRunoffs		= -1;
	/** how far off the ground a side's edge may be when the field has no number, m */
	public static final double		OFF					= 0.25;
	/**
	 * walls at the road's level: no further from the road's edge than this, m, where
	 * the ground at them is no further off the road's edge's height than this, m (the
	 * fields' defaults). The elevation source's points (1 m apart at the best) fall
	 * either side of a wall a few tenths of a meter thick, so the ground on its line can
	 * be what's behind it (a pit lane, a car park) rather than the strip beside the road
	 */
	public static final double		WALL_NEAR			= 3, WALL_OFF = 1;
	/** the barriers that stand at the road's level (Barriers.kind): walls, not a retaining wall (it holds up a difference) */
	private static final java.util.Set<String>	LEVEL_KINDS	= new java.util.HashSet<String>(
		java.util.Arrays.asList("wall", "concrete barrier", "stone wall", "noise barrier"));
	/**
	 * a retaining wall (Barriers.kind): it holds up the ground on one side of it, its
	 * high side; OpenStreetMap draws one with its low side on its right. The elevation
	 * source's points on its line fall either side of it, so the ground's height there
	 * can be its other side's: the bottom of a cutting where the track is on top (a
	 * sunken road to a tunnel's mouth), the top of the bank where the track is below.
	 * On the track's side it's taken no further from the road's edge's height, toward
	 * the other side's, than that (see ground)
	 */
	private static final String					RETAINING	= "retaining wall";
	/** how long each piece of a segment split for the ground has to be, m */
	public static final double		MIN_PIECE			= 2;
	/** how many times the sides are compared with the ground and split at most */
	private static final int		FIT_ROUNDS			= 12;
	/** the barriers chosen, in the editor's frame, as the plan was made with them */
	public List<BarrierSides.Line>	lines				= null;
	/** the same barriers, as OpenStreetMap has them */
	private List<Barriers.Barrier>	chosen				= null;
	/** the ground's heights along the barriers, kept in the track's source folder (null until there are some) */
	private BarrierHeights			heights;
	/** a barrier further from the track than the distance and this is left out of the heights, m */
	private static final double		HEIGHTS_MARGIN		= 20;
	/** the most a side's outer corner may be from a barrier and take the ground's height there, m */
	private static final double		ON_BARRIER			= 2;
	/** a segment end nearer a barrier's end than this is left where it is, m */
	private static final double		NEAR_END			= utils.circuit.SegmentCuts.NEAR_END;
	/**
	 * a segment end already this near an end asked for is used rather than splitting
	 * again, m: importing again, the kerbs' and run-offs' ends come out a sample or two
	 * (RoadSurface.SAMPLE) from where they did, as the segments and the track's widths
	 * the last import made move the samples and the borders' tapers, and each import
	 * would add a sliver of a segment beside the last one's end
	 */
	private static final double		KEEP_END			= utils.circuit.SegmentCuts.KEEP_END;
	/** how many times at most an imported track is built again for the barriers' ends */
	private static final int		REBUILDS			= 4;

	/** the barriers in the download, null until there is one */
	public List<Barriers.Barrier>	barriers;
	/** the tunnels and bridges in the download: the barriers over them get the structure's heights (see ground) */
	private List<Barriers.Structure>	structures	= new ArrayList<Barriers.Structure>();
	/** the download's buildings in the track's frame (none when it was downloaded without them) */
	public List<PlacedBuilding>						buildings	= new ArrayList<PlacedBuilding>();

	/** a building of OpenStreetMap's, or a part of one: what OpenStreetMap has on it, and its outlines' lines in the track's frame, m */
	public static final class PlacedBuilding
	{
		/** what OpenStreetMap has on it */
		public final Barriers.Building	source;
		/** its outlines' lines in the track's frame, m */
		public final List<double[][]>	lines;

		/**
		 * A building where it is.
		 *
		 * @param source what OpenStreetMap has on it
		 * @param lines its outlines' lines in the track's frame, m
		 */
		PlacedBuilding(Barriers.Building source, List<double[][]> lines)
		{
			this.source = source;
			this.lines = lines;
		}
	}
	/** the download's trees, where they stand in the track's frame (see readBuildings) */
	public List<utils.geo.Trees.Placed>			trees		= new ArrayList<utils.geo.Trees.Placed>();
	/** the download's towers, poles and power lines (see readBuildings) */
	public utils.geo.Poles.Found					poles		= new utils.geo.Poles.Found();
	/** the download's woods (see readBuildings) */
	public List<utils.geo.Trees.Wood>				woods		= new ArrayList<utils.geo.Trees.Wood>();
	/** the sides that follow the barriers (planSides), null before the first match */
	public BarrierSides.Plan		plan;
	/**
	 * what this import downloaded or read from the track's source folder, an entry each
	 * in the order they ended, for its report (downloadsReport): what, how (when it
	 * started, how long it took, how much came, how many tries; or the file it was
	 * read from), and what came of it
	 */
	private final List<String>		downloadLog	= new ArrayList<String>();
	/**
	 * builds the track again with segments that end where barriers end (m along
	 * it, then where the segments start), once, when it's just been imported: true when it did
	 */
	public Rebuild									rebuild;
	/** fits the track again (from the import just made, or what a saved one's import kept), whenever asked (Fit again); null when it can't be */
	public Rebuild									refit;
	/** how the track was fitted again last: the zipped corners' setting, for the summary */
	public utils.TrackFitter.Zipped				refittedAs;
	/** whether the track is being fitted again because Fit again was clicked (match), not just after its import */
	public boolean									fitAgainClicked;
	/** each time the track was to be fitted again in this import (match), for the report: when, and what came of it */
	public final List<String>						fits		= new ArrayList<String>();
	/** whether the track was fitted again in this import (match), for the report's command file section */
	private boolean									fittedAgain;
	/** what Check found on the track before this import first changed it (checkBefore), for the report; null until then */
	private utils.Reports.Found						checkedBefore;
	/** what Check found after each stage of this import (done, count), from checkBefore on, for the report; null until then */
	private utils.Reports.Stages					stages;
	/** what the last Apply couldn't do or left unfinished, with where it is, a line each, for the report */
	private final List<String>						unfinished	= new ArrayList<String>();
	/** what the last Apply did, in figures, for the report (Reports.Figures); null until it's done */
	private utils.Reports.Figures					applied;
	/** why the track can't be fitted again (OsmFeaturesDialog.setRebuild), for the report; null when it can */
	public String									noRefit;

	/**
	 * The track fitted again from its OpenStreetMap import (EditorFrame.rebuildImported
	 * just after it, EditorFrame.savedRefit from what the import kept).
	 */
	public interface Rebuild
	{
		/**
		 * @param breaks where segments are to end, m along the track as it is
		 * @param starts where its segments start along it, and the lap's length last, m
		 * @param zipped where the sides are zipped (TrackFitter.Options.zipped), from
		 *            and to, m along the track as it is
		 * @param corners how the corners whose sides are zipped are fitted
		 * @param tolerance how far their edges may be from the data's, m
		 * @return whether it was built again
		 */
		boolean test(double[] breaks, double[] starts, double[] zipped, utils.TrackFitter.Zipped corners, double tolerance);
	}

	/** @return your barrier types (the 2D view's Set barrier type), from the track's source folder: none when there are none */
	private utils.geo.BarrierTypes barrierTypes()
	{
		return utils.geo.BarrierTypes.read(utils.SourceFolder.file(Properties.getInstance().getPath(), utils.geo.BarrierTypes.SAVED));
	}

	/** @return the barriers' download, in the track's source folder (utils.SourceFolder), or null with no track folder */
	private File savedFile()
	{
		return utils.SourceFolder.file(Properties.getInstance().getPath(), SAVED);
	}

	/** @return the heights along the barriers, in the track's source folder, or null with no track folder */
	private File heightsFile()
	{
		return utils.SourceFolder.file(Properties.getInstance().getPath(), BarrierHeights.SAVED);
	}

	/** @return the track's middle (latitude, longitude) and how far out to look, m */
	private double[] searchArea(double distance)
	{
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
		for (Segment s : context.getTrackData().getSegments())
			if (s.getPoints() != null)
				for (Point3D p : s.getPoints())
				{
					minX = Math.min(minX, p.x);
					maxX = Math.max(maxX, p.x);
					minY = Math.min(minY, p.y);
					maxY = Math.max(maxY, p.y);
				}
		double[] middle = frame.latLon((minX + maxX) / 2, (minY + maxY) / 2);
		double radius = Math.hypot(maxX - minX, maxY - minY) / 2 + distance + 50;
		return new double[] { middle[0], middle[1], radius };
	}

	/**
	 * The distance asked for (Options.distance; the project's when it's NaN), kept in
	 * the project when it changes (the project is then modified).
	 *
	 * @return it, m
	 */
	public double distance()
	{
		double d = options.distance();
		if (Double.isNaN(d))
			d = Properties.getInstance().getBarrierDistance();
		if (d != Properties.getInstance().getBarrierDistance())
		{
			Properties.getInstance().setBarrierDistance(d);
			host.modified();
		}
		return d;
	}

	/** Reads the buildings and trees in a download, in the track's frame (none when it has none, or can't be read). */
	private void readBuildings(String json)
	{
		buildings = new ArrayList<PlacedBuilding>();
		trees = new ArrayList<utils.geo.Trees.Placed>();
		poles = new utils.geo.Poles.Found();
		try
		{
			poles = utils.geo.Poles.read(json, frame);
		}
		catch (IOException e)
		{
			// none
		}
		woods = new ArrayList<utils.geo.Trees.Wood>();
		try
		{
			trees = utils.geo.Trees.place(utils.geo.Trees.parseTrees(json), utils.geo.Trees.parseRows(json), frame);
			woods = utils.geo.Trees.parseWoods(json);
		}
		catch (IOException e)
		{
			// none
		}
		try
		{
			for (Barriers.Building b : Barriers.parseBuildings(json))
			{
				List<double[][]> lines = new ArrayList<double[][]>();
				for (double[][] outline : b.outlines)
				{
					double[][] points = new double[outline.length][];
					for (int i = 0; i < points.length; i++)
						points[i] = frame.xy(outline[i][0], outline[i][1]);
					lines.add(points);
				}
				buildings.add(new PlacedBuilding(b, lines));
			}
		}
		catch (IOException e)
		{
			// none
		}
	}

	/**
	 * Keeps what else the download has for the track: its kerbs, the outline of the
	 * track's surface (CSR, experimental), the areas of ground with a surface, the
	 * run-offs and the marshal posts (none of them when it can't be read).
	 */
	private void readRoad(String json)
	{
		try
		{
			featuresJson = json;
			kerbs = Barriers.parseKerbs(json);
			outlines = Raceways.parseOutlines(json);
			splinesDone = false;
			grounds = Barriers.parseSurfaces(json);
			runoffs = Barriers.parseRunoffs(json);
			marshalPosts = Barriers.parseMarshalPosts(json);
		}
		catch (IOException e)
		{
			marshalPosts = new ArrayList<Barriers.MarshalPost>();
			kerbs = new ArrayList<Barriers.Kerb>();
			outlines = new ArrayList<Raceways.Outline>();
			grounds = new ArrayList<Barriers.SurfaceArea>();
			runoffs = new ArrayList<Barriers.Runoff>();
		}
	}

	/**
	 * @return what the outline and the kerbs asked for give the track as it is now,
	 *         null when they can't (not CSR, experimental) or neither is asked for
	 */
	private RoadSurface.Plan roadPlan(boolean widths, boolean curbs, boolean withRunoffs)
	{
		if (!context.getVariableBorderWidth() && !withRunoffs && !curbs || !widths && !curbs && !withRunoffs)
			return null;
		List<double[][]> lines = new ArrayList<double[][]>();
		utils.geo.SmoothingSpline.Index edges = null;
		if (widths && context.getVariableBorderWidth())
		{
			for (Raceways.Outline o : outlines)
				lines.add(xy(o.lat, o.lon));
			edges = edgeSplines(lines);
		}
		List<RoadSurface.Kerb> nearKerbs = new ArrayList<RoadSurface.Kerb>();
		// curbs of the kerbs' widths: at each segment's start and end, or (variable
		// widths being experimental) one width along it, see RoadSurface.applyCurbs
		if (curbs)
		{
			for (Barriers.Kerb k : kerbs)
				nearKerbs.add(new RoadSurface.Kerb(xy(k.lat, k.lon), k.area, k.width));
		}
		List<RoadSurface.Runoff> nearRunoffs = new ArrayList<RoadSurface.Runoff>();
		if (withRunoffs)
		{
			for (Barriers.Runoff r : runoffs)
			{
				List<double[][]> ways = new ArrayList<double[][]>();
				ways.add(xy(r.lat, r.lon));
				// painted: asphalt painted its colour, when the game has it (a border of it isn't the track's asphalt)
				String surface = r.gameSurface(this::hasSurface);
				RoadSurface.Runoff near = new RoadSurface.Runoff(surface, ways, r.area, r.width);
				near.paved = r.isPaved();
				near.likeTrack = r.isLikeTrack() && surface.equals(r.surface);
				nearRunoffs.add(near);
			}
		}
		// the barriers the run-off borders stop at, out to their faces: a wall's half
		// its width in from its line (OpenStreetMap's, or as it's built), a fence's on it
		List<RoadSurface.Wall> walls = new ArrayList<RoadSurface.Wall>();
		if (withRunoffs && this.lines != null)
			for (BarrierSides.Line l : this.lines)
			{
				double width = Barriers.FENCE.equals(l.style) ? 0 : !Double.isNaN(l.width) ? l.width : Barriers.profile(l.kind).width;
				walls.add(new RoadSurface.Wall(l.points, Math.max(0, width) / 2));
			}
		return RoadSurface.plan(context, lines, edges, nearKerbs, nearRunoffs, walls);
	}

	/**
	 * @param lines the outline's lines in the track's frame
	 * @return the outline's edges as smoothing splines in the track's frame, for the
	 *         track's widths: the import's (utils.geo.RacewaySplines.SAVED in the track's
	 *         source folder, made from OpenStreetMap's points as the track was), else
	 *         ones through the outline's lines within the tolerance the import used
	 *         (Properties.getOsmImport; SmoothingSpline.TOLERANCE when it doesn't say);
	 *         null for the lines themselves (the import used none)
	 */
	private utils.geo.SmoothingSpline.Index edgeSplines(List<double[][]> lines)
	{
		if (splinesDone)
			return splineEdges;
		splinesDone = true;
		splineEdges = null;
		splinesFrom = null;
		splinesRead = false;
		java.io.File file = utils.SourceFolder.file(Properties.getInstance().getPath(), utils.geo.RacewaySplines.SAVED);
		try
		{
			utils.geo.RacewaySplines saved = utils.geo.RacewaySplines.read(file);
			if (saved != null && !saved.edges.isEmpty())
			{
				splineEdges = new utils.geo.SmoothingSpline.Index(saved.inFrame(frame).edges);
				splinesFrom = String.format(Locale.US, "the import's splines (%s/%s, within %s m of OpenStreetMap's points)", utils.SourceFolder.NAME,
					utils.geo.RacewaySplines.SAVED, format(saved.tolerance).replaceFirst("\\.0$", ""));
				splinesRead = true;
				return splineEdges;
			}
		}
		catch (IOException e)
		{
			// made again below
		}
		double tolerance = importedSplines();
		if (tolerance <= 0 || lines.isEmpty())
			return null;
		double[][] centre = trackCentre();
		if (centre[0].length < 3)
			return null;
		splineEdges = new utils.geo.SmoothingSpline.Index(utils.geo.RacewayLoop.edgeSplines(lines, centre[0], centre[1], tolerance));
		splinesFrom = String.format(Locale.US, "splines through the outline's points (within %s m)", format(tolerance).replaceFirst("\\.0$", ""));
		return splineEdges;
	}

	/**
	 * @return how far the import's splines were from OpenStreetMap's points, m, as the
	 *         project's record of the import says (Properties.getOsmImport): 0 for none,
	 *         SmoothingSpline.TOLERANCE when it doesn't say (no record)
	 */
	private static double importedSplines()
	{
		String record = Properties.getInstance().getOsmImport();
		if (record == null)
			return utils.geo.SmoothingSpline.TOLERANCE;
		for (String line : record.split("\n"))
		{
			String key = "Splines through OpenStreetMap's points: ";
			if (!line.startsWith(key))
				continue;
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("within ([0-9.]+) m").matcher(line);
			return m.find() ? Double.parseDouble(m.group(1)) : 0;
		}
		return utils.geo.SmoothingSpline.TOLERANCE;
	}

	/** @return the track's center line as it is now, x and y (m, the track's frame), each segment's (Segment.centerLine) */
	private double[][] trackCentre()
	{
		List<double[]> points = new ArrayList<double[]>();
		for (Segment segment : context.getTrackData().getSegments())
		{
			java.awt.geom.Path2D.Double line = segment.centerLine();
			if (line == null)
				continue;
			double[] q = new double[6];
			for (java.awt.geom.PathIterator it = line.getPathIterator(null, 0.05); !it.isDone(); it.next())
			{
				it.currentSegment(q);
				if (points.isEmpty() || Math.hypot(q[0] - points.get(points.size() - 1)[0], q[1] - points.get(points.size() - 1)[1]) > 0.01)
					points.add(new double[] { q[0], q[1] });
			}
		}
		double[][] c = new double[2][points.size()];
		for (int i = 0; i < points.size(); i++)
		{
			c[0][i] = points.get(i)[0];
			c[1][i] = points.get(i)[1];
		}
		return c;
	}

	/**
	 * What the run-off borders found along the road's edges, for the summary.
	 *
	 * @param road what the outline and the kerbs give the track
	 * @return as a sentence: how much of the edges has a narrow run-off touching it,
	 *         and how much has one that's too short, too wide or too far out
	 */
	public static String runoffBorderStats(RoadSurface.Plan road)
	{
		if (road.runoffEdge <= 0)
			return "";
		double kept = road.runoffTouching - road.runoffTooShort;
		StringBuilder s = new StringBuilder(String.format(Locale.US, " Of the road's edges (%.0f m, both sides): %.0f m has a narrow run-off along it",
			road.runoffEdge, Math.max(0, kept)));
		if (road.runoffTooShort > 0)
			s.append(String.format(Locale.US, ", %.0f m in stretches shorter than %s m", road.runoffTooShort, format(RoadSurface.LONG_RUNOFF)));
		if (road.runoffTooWide > 0)
			s.append(String.format(Locale.US, ", %.0f m has one wider than %s m", road.runoffTooWide, format(RoadSurface.NARROW_RUNOFF)));
		if (road.runoffTooFar > 0)
			s.append(String.format(Locale.US, ", %.0f m has one starting more than %s m out (%.1f m on average)", road.runoffTooFar,
				format(RoadSurface.RUNOFF_TOUCH), road.runoffFarGap / road.runoffTooFar));
		s.append('.');
		if (road.runoffsAtWalls > 0)
			s.append(String.format(Locale.US, " %d run-off border end%s stop%s at a barrier's face, where OpenStreetMap's run-off goes out to its line.",
				road.runoffsAtWalls, road.runoffsAtWalls == 1 ? "" : "s", road.runoffsAtWalls == 1 ? "s" : ""));
		if (road.grassTapers > 0)
			s.append(String.format(Locale.US, " %d run-off%s ending square get%s a grass taper beside the end, narrowing to the border there, so the side's ground doesn't step.",
				road.grassTapers, road.grassTapers == 1 ? "" : "s", road.grassTapers == 1 ? "s" : ""));
		return s.toString();
	}

	/** @return the areas of ground with a surface in the editor's frame */
	private List<RoadSurface.Ground> grounds()
	{
		List<RoadSurface.Ground> list = new ArrayList<RoadSurface.Ground>();
		if (options.surfaces())
		{
			for (Barriers.SurfaceArea a : grounds)
			{
				List<double[][]> ways = new ArrayList<double[][]>();
				for (int i = 0; i < a.lat.size(); i++)
					ways.add(xy(a.lat.get(i), a.lon.get(i)));
				list.add(new RoadSurface.Ground(a.gameSurface(this::hasSurface), ways));
			}
			// and the run-offs' areas, with their surfaces (asphalt when they have no
			// surface tag): beside a run-off border its side starts where it ends, so
			// only what's past the border counts
			for (Barriers.Runoff r : runoffs)
				if (r.area)
				{
					List<double[][]> ways = new ArrayList<double[][]>();
					ways.add(xy(r.lat, r.lon));
					list.add(new RoadSurface.Ground(r.gameSurface(this::hasSurface), ways));
				}
		}
		return list;
	}

	/** @return whether the game's surfaces have this one (painted asphalt for the painted run-offs: Barriers.paintedAsphalt) */
	private boolean hasSurface(String name)
	{
		for (utils.circuit.Surface surface : context.getDefaultSurfaces())
			if (name.equals(surface.getName()))
				return true;
		return false;
	}

	/** @return the points in the editor's frame */
	private double[][] xy(double[] lat, double[] lon)
	{
		double[][] points = new double[lat.length][];
		for (int i = 0; i < points.length; i++)
			points[i] = frame.xy(lat[i], lon[i]);
		return points;
	}

	/** @return whether the road's plan changes the track: widths from the outline, or curbs */
	public boolean roadChanges()
	{
		return road != null && (options.widths() && road.outlined + road.refused > 0
			|| options.curbs() && !road.curbs.isEmpty()
			|| options.runoffs() && road.hasRunoffs && !road.ends.isEmpty());
	}

	/** the invisible barriers drawn in the 2D view, and those the import added that were removed there (read as the sides are matched) */
	private utils.geo.InvisibleBarriers	invisible	= new utils.geo.InvisibleBarriers();

	/** @return the sides matched to the barriers chosen, and the invisible ones drawn (InvisibleBarriers) */
	private BarrierSides.Plan planSides()
	{
		List<double[][]> yours = new ArrayList<double[][]>(), removed = new ArrayList<double[][]>();
		List<BarrierSides.Line> drawn = new ArrayList<BarrierSides.Line>();
		for (utils.geo.InvisibleBarriers.Line line : invisible.yours())
		{
			double[][] points = new double[line.lat.length][];
			for (int i = 0; i < points.length; i++)
				points[i] = frame.xy(line.lat[i], line.lon[i]);
			// one you've given a kind (Set barrier type): that barrier, as OpenStreetMap's are built
			if (line.kind != null)
				drawn.add(new BarrierSides.Line(Barriers.profile(line.kind).style, line.kind, Double.NaN, Double.NaN, points));
			else
				yours.add(points);
		}
		for (double[] r : invisible.removed)
			removed.add(new double[][] { frame.xy(r[0], r[1]), frame.xy(r[2], r[3]) });
		yoursXY = yours;
		drawnLines = drawn;
		List<BarrierSides.Line> all = new ArrayList<BarrierSides.Line>(lines);
		all.addAll(drawn);
		BarrierSides.Plan planned = BarrierSides.plan(context, all, distance(), options.gaps(), yours, removed);
		// where the barriers in front of another start and end, and where how many there are changes: segments
		// end there too, as where a barrier ends (the side's barriers there aren't the lines matched)
		planned.ends.addAll(innerEnds());
		return planned;
	}

	/**
	 * @return where the barriers in front of another (combinedBins) start and end on
	 *         either side, m along the lap, and (CSR, experimental: each one's a strip)
	 *         where how many there are changes for COMBINE_LENGTH / 2 at least
	 */
	private List<Double> innerEnds()
	{
		List<Double> ends = new ArrayList<Double>();
		boolean variable = context.getVariableBorderWidth();
		for (java.util.TreeMap<Integer, List<Inner>> bins : combinedBins)
		{
			// the stretches with as many, the short ones taken into the one before
			List<int[]> runs = new ArrayList<int[]>();
			for (java.util.Map.Entry<Integer, List<Inner>> e : bins.entrySet())
			{
				int metre = e.getKey(), many = variable ? e.getValue().size() : 1;
				int[] last = runs.isEmpty() ? null : runs.get(runs.size() - 1);
				if (last != null && metre - last[1] <= 3 && last[2] == many)
					last[1] = metre + 1;
				else
					runs.add(new int[] { metre, metre + 1, many, last != null && metre - last[1] <= 3 ? 1 : 0 });
			}
			for (int k = 1; k < runs.size(); k++)
			{
				int[] run = runs.get(k), before = runs.get(k - 1);
				if (run[3] == 1 && run[1] - run[0] < COMBINE_LENGTH / 2)
				{
					before[1] = run[1];
					runs.remove(k--);
				}
				else if (run[3] == 1 && before[2] == run[2])
				{
					before[1] = run[1];
					runs.remove(k--);
				}
			}
			for (int k = 0; k < runs.size(); k++)
			{
				int[] run = runs.get(k);
				// (where one stretch carries on into the next, one end: where how many there are changes)
				ends.add((double) run[0]);
				if (k + 1 == runs.size() || runs.get(k + 1)[3] == 0)
					ends.add((double) run[1]);
			}
		}
		return ends;
	}

	/** the invisible barriers drawn, in the editor's frame, as planSides last used them */
	private List<double[][]>	yoursXY	= new ArrayList<double[][]>();
	/** the barriers you drew and gave a kind (Set barrier type), as planSides last used them */
	private List<BarrierSides.Line>	drawnLines	= new ArrayList<BarrierSides.Line>();

	/**
	 * @param first the first round after the import: every zipped stretch, when the
	 *            zipped corners are fitted again (TrackFitter.Zipped.refits); after it,
	 *            and for Zipped.ARCS, only where a spiral would be split
	 * @return where the zippers (CSR, experimental) zip the sides, from and to, m along
	 *         the track, for the import again (TrackFitter.Options.zipped). None when
	 *         there are no zippers, or the zipped corners are as fitted, or for
	 *         Zipped.ARCS no spirals
	 */
	private double[] zippedStretches(boolean first)
	{
		utils.TrackFitter.Zipped zippedCorners = options.zippedCorners();
		if (zippedCorners == utils.TrackFitter.Zipped.AS_FITTED || !context.getVariableBorderWidth() || !options.positions())
			return new double[0];
		boolean any = false;
		for (utils.circuit.Segment s : context.getTrackData().getSegments())
			any |= s instanceof utils.circuit.Curve
				&& ((utils.circuit.Curve) s).getValidRadiusEnd() != ((utils.circuit.Curve) s).getRadiusStart();
		boolean all = first && zippedCorners.refits();
		if (!any && !all)
			return new double[0];
		utils.circuit.Zipper.Result zip = utils.circuit.Zipper.zip(context, plan, zipperLines());
		List<double[]> found = new ArrayList<double[]>(zip.spirals);
		if (all)
		{
			found.addAll(zip.regions);
			found.addAll(zip.failed);
		}
		double[] pairs = new double[2 * found.size()];
		for (int i = 0; i < found.size(); i++)
		{
			pairs[2 * i] = found.get(i)[1];
			pairs[2 * i + 1] = found.get(i)[2];
		}
		return pairs;
	}

	/**
	 * @return the barriers the hairpins' zippers grow the sides out to: the ones
	 *         chosen, the ones you drew and gave a kind, and the invisible ones, drawn
	 *         and added across gaps (as the sides are matched to them, see planSides)
	 */
	private List<BarrierSides.Line> zipperLines()
	{
		List<BarrierSides.Line> all = new ArrayList<BarrierSides.Line>(lines);
		all.addAll(drawnLines);
		String none = BarrierSides.gapStyle(context);
		List<double[][]> invisibleLines = new ArrayList<double[][]>(yoursXY);
		invisibleLines.addAll(plan.invisibleBridges);
		for (double[][] points : invisibleLines)
			if (points.length >= 2)
				all.add(new BarrierSides.Line(none, BarrierSides.INVISIBLE_KIND, Double.NaN, 0, points));
		return all;
	}

	/** @return the file the invisible barriers are kept in */
	private File invisibleFile()
	{
		return utils.SourceFolder.file(Properties.getInstance().getPath(), utils.geo.InvisibleBarriers.SAVED);
	}

	/**
	 * Keeps the invisible barriers the plan added across gaps (the editor's), so the
	 * 2D view shows them with OpenStreetMap's barriers, where they can be moved or
	 * deleted (then they're yours, or removed)
	 */
	private void keepEditorsInvisible()
	{
		List<utils.geo.InvisibleBarriers.Line> editors = new ArrayList<utils.geo.InvisibleBarriers.Line>();
		for (double[][] points : plan.invisibleBridges)
		{
			double[] lat = new double[points.length], lon = new double[points.length];
			for (int i = 0; i < points.length; i++)
			{
				double[] ll = frame.latLon(points[i][0], points[i][1]);
				lat[i] = ll[0];
				lon[i] = ll[1];
			}
			editors.add(new utils.geo.InvisibleBarriers.Line(false, lat, lon));
		}
		if (same(editors, invisible.editors()))
			return;
		invisible.lines.removeAll(invisible.editors());
		invisible.lines.addAll(editors);
		File file = invisibleFile();
		if (file == null)
			return;
		try
		{
			invisible.write(file);
			host.invisibleMatched();
		}
		catch (IOException e)
		{
			// not shown: matched again next time
		}
	}

	/** @return whether two lists of the editor's invisible barriers are the same, to a centimeter or so */
	private static boolean same(List<utils.geo.InvisibleBarriers.Line> a, List<utils.geo.InvisibleBarriers.Line> b)
	{
		if (a.size() != b.size())
			return false;
		for (int k = 0; k < a.size(); k++)
		{
			utils.geo.InvisibleBarriers.Line p = a.get(k), q = b.get(k);
			if (p.lat.length != q.lat.length)
				return false;
			for (int i = 0; i < p.lat.length; i++)
				if (Math.abs(p.lat[i] - q.lat[i]) > 1e-7 || Math.abs(p.lon[i] - q.lon[i]) > 1e-7)
					return false;
		}
		return true;
	}

	/**
	 * The barrier lines chosen (walls, fences), in the track's frame as it is now.
	 *
	 * @return how many walls and the like, and how many fences
	 */
	private int[] buildLines()
	{
		lines = new ArrayList<BarrierSides.Line>();
		chosen = new ArrayList<Barriers.Barrier>();
		int[] counts = new int[2];
		List<Barriers.Barrier> owners = new ArrayList<Barriers.Barrier>();
		List<double[][]> pieces = new ArrayList<double[][]>();
		for (Barriers.Barrier b : barriers)
		{
			boolean fence = Barriers.FENCE.equals(b.style);
			if (fence ? !options.fences() : !options.walls())
				continue;
			double[][] points = new double[b.lat.length][];
			for (int i = 0; i < points.length; i++)
				points[i] = frame.xy(b.lat[i], b.lon[i]);
			owners.add(b);
			pieces.add(points);
			chosen.add(b);
			counts[fence ? 1 : 0]++;
		}
		// barriers in front of another: in the border (combinedWalls), the side on to the
		// barrier beyond
		combinedBins[0].clear();
		combinedBins[1].clear();
		if (options.combine() && options.positions())
			pieces = combine(owners, pieces);
		for (int k = 0; k < pieces.size(); k++)
		{
			Barriers.Barrier b = owners.get(k);
			double[][] piece = pieces.get(k);
			if (piece == null || piece.length < 2)
				continue;
			// a guard rail with a fence on it: built as the fence (its own height is the rail's)
			if (options.guardRailFence() && "guard rail".equals(b.kind))
				lines.add(new BarrierSides.Line(Barriers.FENCE, Barriers.GUARD_RAIL_FENCE, Double.NaN, Double.NaN, piece));
			else
			{
				BarrierSides.Line line = new BarrierSides.Line(b.style, b.kind, b.height, b.width, piece);
				// (a footprint's outline: the barrier's face, built out from it)
				line.face = b.footprint;
				lines.add(line);
			}
		}
		return counts;
	}
	/** the gap's default: a run-off's width between a barrier and the one behind it, not a spectators' area's, m */
	public static final double	INNER_GAP		= 15;

	/** an OpenStreetMap barrier with another barrier beyond it, at a metre along the lap (combine) */
	private static final class Inner
	{
		/** how far its face toward the road is out from the road's edge, m */
		final double	face;
		/** how wide it is (0 for a fence) and how high, and its fence's height (a wall's touching fence; 0 for none) */
		final double	width, height, fenceHeight;
		final boolean	fence;
		/** its surface, and its fence's */
		final String	surface, fenceSurface;

		Inner(double face, double width, double height, double fenceHeight, boolean fence, String surface, String fenceSurface)
		{
			this.face = face;
			this.width = width;
			this.height = height;
			this.fenceHeight = fenceHeight;
			this.fence = fence;
			this.surface = surface;
			this.fenceSurface = fenceSurface;
		}
	}

	/**
	 * what combine found, by side (0 left, 1 right) and by metre along the lap: the
	 * barriers in front of another there, nearest the road first
	 */
	@SuppressWarnings("unchecked")
	private final java.util.TreeMap<Integer, List<Inner>>[]	combinedBins	= new java.util.TreeMap[] { new java.util.TreeMap<Integer, List<Inner>>(),
		new java.util.TreeMap<Integer, List<Inner>>() };

	/**
	 * The metres along the lap with barriers in front of another on a side (combine).
	 *
	 * @param side 0 for the left, 1 for the right
	 * @return how many there are
	 */
	public int combined(int side)
	{
		return combinedBins[side].size();
	}
	/** how many segment sides combinedWalls gave barriers in the border, the last time, and how many beside them their border carried on */
	private int												combinedMade, combinedCarried;
	/**
	 * how far a fence can be from a wall's face and still be one with it, m: touching
	 * it, as OpenStreetMap maps them (its lines are their middles, a few tenths of a
	 * meter out either way)
	 */
	public static final double								COMBINE_TOUCH	= 0.2;
	/** how much further out than a barrier the barrier behind it has to be, m: nearer, they're touching (one group) */
	public static final double								COMBINE_BEYOND	= 1;
	/** how far along the lap a barrier's points are looked for either side of a metre, m (inside a curve they're further apart) */
	private static final int								COMBINE_ALONG	= 2;
	/** the widest a barrier in the border is taken to be, m (a footprint's outline across the track) */
	private static final double								COMBINE_WIDEST	= 3;
	/** how far apart the points of the barriers are put to find where they are, m */
	private static final double								COMBINE_STEP	= 1;
	/** the shortest stretch of barriers in front of another that's put in the border, m */
	public static final double								COMBINE_LENGTH	= 10;
	/** how far inside the side's outer edge (its barrier) a barrier in the border has to be, m */
	private static final double								COMBINE_FIT		= 0.1;
	/** how far out from the road's edge a standard track's wall can be and still be its border (a wall border starts there), m */
	private static final double								EDGE_WALL		= 0.5;
	/** the track's center line for where barriers are beside it, and what it's for */
	private utils.geo.OsmPits.Centre						centre;
	private Object[]										centreFor;

	/** @return the track's center line as it is now (worked out again when it's changed) */
	private utils.geo.OsmPits.Centre centre()
	{
		double[] starts = BarrierSides.segmentStarts(context.getTrackData().getSegments());
		Object[] key = { context.getTrackData().getSegments().size(), starts[starts.length - 1], frame };
		if (centre == null || !java.util.Arrays.equals(centreFor, key))
		{
			centre = new utils.geo.OsmPits.Centre(context);
			centreFor = key;
		}
		return centre;
	}

	/**
	 * @return the pieces of barriers, without where a barrier is in front of another on
	 *         its side of the track: out from the road (within the distance looked at),
	 *         barriers less than COMBINE_BEYOND apart together, each group reaching no
	 *         further out than a narrow run-off (RoadSurface.NARROW_RUNOFF: a border is a
	 *         curb's or a narrow run-off's) with another no more than the gap (innerGap)
	 *         behind it, up to the first that isn't, the side's barrier. Those stretches (COMBINE_LENGTH long at least) kept
	 *         in combinedBins for combinedWalls, so the sides match the barrier behind them.
	 *         CSR, experimental: every barrier in those groups (a wall touching a fence,
	 *         the fence no more than COMBINE_TOUCH from its face, one with it); a standard
	 *         track: only a wall at the road's edge (EDGE_WALL), the nearest barrier there,
	 *         its border's one (the barriers touching it left out with it). A piece cut
	 *         into two is null, its parts added at the end with the same owner.
	 */
	private List<double[][]> combine(List<Barriers.Barrier> owners, List<double[][]> pieces)
	{
		utils.geo.OsmPits.Centre track = centre();
		double reach = distance();
		double gap = options.innerGap();
		boolean variable = context.getVariableBorderWidth();
		int n = pieces.size();
		// every piece's points a metre apart, where they are beside the track
		List<List<double[]>> fine = new ArrayList<List<double[]>>();
		List<List<double[]>> at = new ArrayList<List<double[]>>();
		for (double[][] piece : pieces)
		{
			List<double[]> f = new ArrayList<double[]>(), a = new ArrayList<double[]>();
			for (int i = 0; i < piece.length; i++)
			{
				if (i == 0)
					f.add(piece[0]);
				else
				{
					double[] p = piece[i - 1], q = piece[i];
					int steps = Math.max(1, (int) Math.ceil(Math.hypot(q[0] - p[0], q[1] - p[1]) / COMBINE_STEP));
					for (int k = 1; k <= steps; k++)
						f.add(k == steps ? q : new double[] { p[0] + (q[0] - p[0]) * k / steps, p[1] + (q[1] - p[1]) * k / steps });
				}
			}
			for (double[] p : f)
				a.add(track.locate(p[0], p[1]));
			fine.add(f);
			at.add(a);
		}
		// each piece's barrier: a fence (no width) or a wall, how wide and high, its surface
		boolean[] fence = new boolean[n];
		double[] width = new double[n], height = new double[n];
		String[] surface = new String[n];
		for (int k = 0; k < n; k++)
		{
			Barriers.Barrier b = owners.get(k);
			// (a guard rail with a fence on it: the fence, as buildLines has it)
			boolean railFence = options.guardRailFence() && "guard rail".equals(b.kind);
			Barriers.Profile profile = Barriers.profile(railFence ? Barriers.GUARD_RAIL_FENCE : b.kind);
			fence[k] = railFence || Barriers.FENCE.equals(b.style);
			width[k] = fence[k] ? 0 : Double.isNaN(b.width) ? profile.width : b.width;
			height[k] = railFence || Double.isNaN(b.height) ? profile.height : b.height;
			surface[k] = knownSurface(profile.surface);
		}
		// each barrier by side and metre along: how near the road and how far out it is there (a wall's line is its
		// middle; a footprint's outline its face and its back)
		@SuppressWarnings("unchecked")
		java.util.TreeMap<Integer, java.util.Map<Integer, double[]>>[] spans = new java.util.TreeMap[] { new java.util.TreeMap<Integer, java.util.Map<Integer, double[]>>(),
			new java.util.TreeMap<Integer, java.util.Map<Integer, double[]>>() };
		for (int k = 0; k < n; k++)
			for (double[] l : at.get(k))
			{
				if (l == null || !(l[2] > -0.5) || l[2] > reach)
					continue;
				boolean wide = !fence[k] && !owners.get(k).footprint;
				double near = wide ? l[2] - width[k] / 2 : l[2], far = wide ? l[2] + width[k] / 2 : l[2];
				double[] span = spans[l[1] > 0 ? 1 : 0].computeIfAbsent((int) Math.floor(l[0]), x -> new java.util.HashMap<Integer, double[]>())
					.computeIfAbsent(k, x -> new double[] { Double.MAX_VALUE, -Double.MAX_VALUE });
				span[0] = Math.min(span[0], near);
				span[1] = Math.max(span[1], far);
			}
		int lap = (int) Math.ceil(track.lap);
		// where each barrier is inner, by side and metre, and what's found there
		@SuppressWarnings("unchecked")
		java.util.Set<Integer>[][] inner = new java.util.Set[2][n];
		@SuppressWarnings("unchecked")
		java.util.TreeMap<Integer, List<Inner>>[] found = new java.util.TreeMap[] { new java.util.TreeMap<Integer, List<Inner>>(), new java.util.TreeMap<Integer, List<Inner>>() };
		for (int side = 0; side < 2; side++)
			for (Integer metre : spans[side].keySet())
			{
				// the barriers here: each one's span in this metre, else in the nearest within COMBINE_ALONG (a barrier
				// inside a curve has its points further apart along the lap)
				java.util.Map<Integer, double[]> here = new java.util.HashMap<Integer, double[]>();
				for (int m = 0; m <= COMBINE_ALONG; m++)
					for (int sign : m == 0 ? new int[] { 1 } : new int[] { -1, 1 })
					{
						java.util.Map<Integer, double[]> by = spans[side].get(((metre + sign * m) % lap + lap) % lap);
						if (by != null)
							for (java.util.Map.Entry<Integer, double[]> e : by.entrySet())
								here.putIfAbsent(e.getKey(), e.getValue());
					}
				List<Integer> order = new ArrayList<Integer>(here.keySet());
				order.sort((a, b) -> Double.compare(here.get(a)[0], here.get(b)[0]));
				// a fence touching a wall's face (COMBINE_TOUCH; CSR, experimental): one with it, on its back
				int[] partner = new int[n];
				java.util.Arrays.fill(partner, -1);
				java.util.Set<Integer> partnered = new java.util.HashSet<Integer>();
				if (variable)
					for (int k : order)
					{
						if (fence[k])
							continue;
						double[] w = here.get(k);
						for (int f : order)
							if (fence[f] && !partnered.contains(f) && here.get(f)[0] >= w[0] - COMBINE_TOUCH && here.get(f)[0] <= w[1] + COMBINE_TOUCH)
							{
								partner[k] = f;
								partnered.add(f);
								break;
							}
					}
				// out from the road, barriers touching (less than COMBINE_BEYOND apart) together: each group in front
				// of another no more than the gap behind it is inner, up to the first with none that near behind it,
				// the side's barrier (the ones further out left as they are)
				List<List<Integer>> groups = new ArrayList<List<Integer>>();
				List<double[]> extents = new ArrayList<double[]>();
				for (int k : order)
				{
					if (partnered.contains(k))
						continue;
					double[] s = here.get(k).clone();
					if (partner[k] >= 0)
						s[1] = Math.max(s[1], here.get(partner[k])[1]);
					double[] last = extents.isEmpty() ? null : extents.get(extents.size() - 1);
					if (last != null && s[0] <= last[1] + COMBINE_BEYOND)
					{
						groups.get(groups.size() - 1).add(k);
						last[1] = Math.max(last[1], s[1]);
					}
					else
					{
						groups.add(new ArrayList<Integer>(java.util.Collections.singletonList(k)));
						extents.add(s);
					}
				}
				// (a border is a curb's or a narrow run-off's: none reaching further out than a narrow run-off is inner)
				int inners = 0;
				while (inners + 1 < groups.size() && extents.get(inners)[1] <= RoadSurface.NARROW_RUNOFF
					&& extents.get(inners + 1)[0] - extents.get(inners)[1] <= gap)
					inners++;
				// a standard track: only a wall at the road's edge, the nearest barrier, its border
				if (!variable && inners > 0)
				{
					int k = groups.get(0).get(0);
					inners = !fence[k] && here.get(k)[0] <= EDGE_WALL ? 1 : 0;
				}
				List<Inner> list = new ArrayList<Inner>();
				for (int g = 0; g < inners; g++)
					for (int k : groups.get(g))
					{
						double[] s = here.get(k);
						int f = partner[k];
						// (a standard track's border is the wall alone: the barriers touching it left out with it)
						if (variable || list.isEmpty())
							list.add(new Inner(Math.max(0, s[0]), fence[k] ? 0 : Math.min(Math.max(0.1, s[1] - s[0]), COMBINE_WIDEST), height[k],
								f >= 0 ? height[f] : 0, fence[k], surface[k], f >= 0 ? surface[f] : null));
						for (int x : f >= 0 ? new int[] { k, f } : new int[] { k })
						{
							if (inner[side][x] == null)
								inner[side][x] = new java.util.HashSet<Integer>();
							inner[side][x].add(metre);
						}
					}
				if (!list.isEmpty())
					found[side].put(metre, list);
			}
		// only stretches COMBINE_LENGTH long at least: the shorter ones as they are
		combinedBins[0].clear();
		combinedBins[1].clear();
		for (int side = 0; side < 2; side++)
		{
			List<Integer> run = new ArrayList<Integer>();
			Integer previous = null;
			for (Integer key : new ArrayList<Integer>(found[side].keySet()))
			{
				if (previous != null && key - previous > 3)
				{
					keepIfLong(run, found[side], side);
					run.clear();
				}
				run.add(key);
				previous = key;
			}
			keepIfLong(run, found[side], side);
		}
		// the barriers cut where they're inner, along the stretches kept
		List<double[][]> result = new ArrayList<double[][]>(pieces);
		for (int k = 0; k < n; k++)
		{
			boolean[] cut = new boolean[fine.get(k).size()];
			boolean any = false;
			for (int i = 0; i < cut.length; i++)
			{
				double[] l = at.get(k).get(i);
				if (l == null || !(l[2] > -0.5) || l[2] > reach)
					continue;
				int side = l[1] > 0 ? 1 : 0, metre = (int) Math.floor(l[0]);
				cut[i] = inner[side][k] != null && inner[side][k].contains(metre) && combinedBins[side].containsKey(metre);
				any |= cut[i];
			}
			if (!any)
				continue;
			result.set(k, null);
			List<double[]> part = new ArrayList<double[]>();
			for (int i = 0; i <= cut.length; i++)
			{
				if (i == cut.length || cut[i])
				{
					if (part.size() >= 2)
					{
						owners.add(owners.get(k));
						result.add(part.toArray(new double[0][]));
					}
					part = new ArrayList<double[]>();
				}
				else
					part.add(fine.get(k).get(i));
			}
		}
		return result;
	}

	/** Keeps a stretch of barriers in front of another in combinedBins when it's COMBINE_LENGTH long at least, nearest the road first */
	private void keepIfLong(List<Integer> run, java.util.TreeMap<Integer, List<Inner>> found, int side)
	{
		if (run.size() < 2 || run.get(run.size() - 1) - run.get(0) < COMBINE_LENGTH)
			return;
		for (Integer key : run)
			combinedBins[side].put(key, found.get(key));
	}

	/** @return a surface's name when the track or the game has it, else null (a strip's default) */
	private String knownSurface(String name)
	{
		if (name == null)
			return null;
		for (java.util.Vector<utils.circuit.Surface> surfaces : java.util.Arrays.asList(context.getTrackData().getSurfaces(), context.getDefaultSurfaces()))
			if (surfaces != null)
				for (utils.circuit.Surface surface : surfaces)
					if (surface != null && name.equals(surface.getName()))
						return name;
		return null;
	}

	/** one barrier in a segment side's border: where it is at the segment's ends, and what it is (combinedWalls) */
	private static final class Slot
	{
		double			start, end;
		final double	width, height, fenceHeight;
		final boolean	fence;
		final String	surface, fenceSurface;

		Slot(double start, double end, double width, double height, double fenceHeight, boolean fence, String surface, String fenceSurface)
		{
			this.start = start;
			this.end = end;
			this.width = width;
			this.height = height;
			this.fenceHeight = fenceHeight;
			this.fence = fence;
			this.surface = surface;
			this.fenceSurface = fenceSurface;
		}
	}

	/**
	 * Where combine found barriers in front of another (most of a segment side whose
	 * side was matched to the barrier beyond):
	 * <ul>
	 * <li>CSR, experimental: the border out to past the last of them, its strips
	 * (BorderStrip) a plan up to the first (a curb border keeps its curb as its own slice
	 * before it), each barrier where it is (a wall, with a touching fence on its back; a
	 * fence), a plan between them, and a plan beyond out to the border's edge (the
	 * run-off: what the border had, or the side's surface); the side on to the barrier
	 * beyond as it was matched;</li>
	 * <li>a standard track: the wall at the road's edge is the border (style wall, its
	 * width, height and surface), the side on to the barrier beyond.</li>
	 * </ul>
	 * Where each barrier is at a segment's ends: a straight line through where it is
	 * along the segment, halfway between the two segments' at a join where both have as
	 * many. The side after one has its own border again, and no strips.
	 *
	 * @return how many segment sides got barriers in the border
	 */
	private int combinedWalls(utils.undo.UndoGroup undo, BarrierSides.Plan plan)
	{
		utils.SegmentVector segments = context.getTrackData().getSegments();
		double[] starts = BarrierSides.segmentStarts(segments);
		int n = segments.size();
		int lap = (int) Math.ceil(starts[n]);
		boolean variable = context.getVariableBorderWidth();
		int made = 0, carried = 0;
		boolean[] pitSide = pitsProper();
		utils.circuit.Pits pits = context.getTrackData().getMainTrack().getPits();
		boolean pitRight = pits != null && "right".equals(pits.getSide());
		// the sides matched to a barrier: the side goes on to the one beyond
		java.util.Set<utils.circuit.SegmentSide> matched = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<utils.circuit.SegmentSide, Boolean>());
		for (BarrierSides.Change c : plan.changes)
			if (!c.gap)
				matched.add(c.right ? c.segment.getRight() : c.segment.getLeft());
		for (int sideIndex = 0; sideIndex < 2; sideIndex++)
		{
			boolean right = sideIndex == 1;
			java.util.TreeMap<Integer, List<Inner>> bins = combinedBins[sideIndex];
			if (bins.isEmpty())
				continue;
			List<utils.circuit.GameSides.State> was = new ArrayList<utils.circuit.GameSides.State>();
			List<List<Slot>> layouts = new ArrayList<List<Slot>>();
			for (int i = 0; i < n; i++)
			{
				utils.circuit.Segment segment = segments.get(i);
				was.add(utils.circuit.GameSides.of(segment, right, context));
				double length = starts[i + 1] - starts[i];
				if (!matched.contains(right ? segment.getRight() : segment.getLeft()) || !(length > 0))
				{
					layouts.add(null);
					continue;
				}
				// the metres along it with barriers in front of another, and how many each has
				int from = (int) Math.floor(starts[i]), to = (int) Math.ceil(starts[i + 1]);
				List<Integer> metres = new ArrayList<Integer>();
				java.util.Map<Integer, Integer> counts = new java.util.HashMap<Integer, Integer>();
				for (int m = from; m < to; m++)
				{
					List<Inner> bin = bins.get(((m % lap) + lap) % lap);
					if (bin == null || bin.isEmpty())
						continue;
					metres.add(m);
					counts.merge(variable ? bin.size() : 1, 1, Integer::sum);
				}
				if (metres.size() < 0.5 * length)
				{
					layouts.add(null);
					continue;
				}
				// as many as most of its metres have (a standard track: the one at the road's edge)
				int many = 1;
				for (java.util.Map.Entry<Integer, Integer> e : counts.entrySet())
					if (e.getValue() > counts.getOrDefault(many, 0))
						many = e.getKey();
				List<Slot> slots = new ArrayList<Slot>();
				for (int j = 0; j < many; j++)
				{
					// where it is along the segment: a straight line through its faces
					double st = 0, sd = 0, stt = 0, std = 0, w = 0, h = 0, fh = 0;
					int count = 0, fences = 0;
					Inner first = null;
					for (int m : metres)
					{
						List<Inner> bin = bins.get(((m % lap) + lap) % lap);
						if (variable ? bin.size() != many : bin.isEmpty())
							continue;
						Inner b = bin.get(j);
						double t = Math.min(1, Math.max(0, (m + 0.5 - starts[i]) / length));
						st += t;
						sd += b.face;
						stt += t * t;
						std += t * b.face;
						w += b.width;
						h += b.height;
						fh += b.fenceHeight;
						fences += b.fence ? 1 : 0;
						count++;
						if (first == null)
							first = b;
					}
					if (count == 0)
						break;
					double denominator = count * stt - st * st;
					double slope = count > 1 && denominator > 1e-9 ? (count * std - st * sd) / denominator : 0;
					double intercept = (sd - slope * st) / count;
					boolean isFence = 2 * fences > count;
					slots.add(new Slot(Math.max(0, intercept), Math.max(0, intercept + slope), isFence ? 0 : w / count, h / count, fh / count, isFence,
						first.surface, first.fenceSurface));
				}
				layouts.add(slots.isEmpty() ? null : slots);
			}
			// where two meet with as many, each barrier halfway between theirs, so it has no step
			List<double[][]> ends = new ArrayList<double[][]>();
			for (int i = 0; i < n; i++)
			{
				List<Slot> slots = layouts.get(i), before = layouts.get((i + n - 1) % n), after = layouts.get((i + 1) % n);
				if (slots == null)
				{
					ends.add(null);
					continue;
				}
				double[][] e = new double[slots.size()][2];
				for (int j = 0; j < slots.size(); j++)
				{
					Slot s = slots.get(j);
					e[j][0] = before != null && before.size() == slots.size() ? (before.get(j).end + s.start) / 2 : s.start;
					e[j][1] = after != null && after.size() == slots.size() ? (s.end + after.get(j).start) / 2 : s.end;
				}
				ends.add(e);
			}
			// each where it ends up, and only the ones inside the side's barrier (COMBINE_FIT short of it), the ones
			// further out left out: a barrier the side doesn't go past (it was matched to another nearer than the one
			// beyond it), and the pit lane's side along the pits made (its pit wall), left as it is
			for (int i = 0; i < n; i++)
			{
				List<Slot> slots = layouts.get(i);
				if (slots == null)
					continue;
				utils.circuit.GameSides.State state = was.get(i);
				double total0 = state.borderStartWidth + state.sideStartWidth, total1 = state.borderEndWidth + state.sideEndWidth;
				List<Slot> fit = new ArrayList<Slot>();
				for (int j = 0; j < slots.size(); j++)
				{
					Slot s = slots.get(j);
					s.start = ends.get(i)[j][0];
					s.end = ends.get(i)[j][1];
					if (s.start + s.width > total0 - COMBINE_FIT || s.end + s.width > total1 - COMBINE_FIT)
						break;
					fit.add(s);
				}
				layouts.set(i, fit.isEmpty() || pitSide[i] && right == pitRight ? null : fit);
			}
			if (variable)
			{
				boolean[] skip = new boolean[n];
				for (int i = 0; i < n; i++)
					skip[i] = pitSide[i] && right == pitRight;
				int[] counts = new int[2];
				innerStrips(undo, segments, right, was, layouts, skip, matched, counts);
				made += counts[0];
				carried += counts[1];
				continue;
			}
			for (int i = 0; i < n; i++)
			{
				utils.circuit.Segment segment = segments.get(i);
				utils.circuit.SegmentSide side = right ? segment.getRight() : segment.getLeft();
				utils.circuit.GameSides.State state = was.get(i);
				List<Slot> slots = layouts.get(i), before = layouts.get((i + n - 1) % n);
				double total0 = state.borderStartWidth + state.sideStartWidth, total1 = state.borderEndWidth + state.sideEndWidth;
				if (pitSide[i] && right == pitRight)
					continue;
				if (slots != null)
				{
					// a standard track: the wall is the border, from the road's edge
					undo.add(new utils.undo.UndoSegmentChange(context, segment));
					Slot s = slots.get(0);
					double w = Math.max(0.1, cm(s.width));
					side.setBorderStyle("wall");
					side.setBorderSurface(s.surface);
					side.setBorderHeight(cm(s.height));
					side.setBorderStartHeight(Double.NaN);
					side.setBorderEndHeight(Double.NaN);
					// (one width: start and end widths are CSR's experimental ones)
					side.setBorderWidth(w);
					side.setBorderStartWidth(Double.NaN);
					side.setBorderEndWidth(Double.NaN);
					side.setSideStartWidth(Math.max(0, cm(total0 - w)));
					side.setSideEndWidth(Math.max(0, cm(total1 - w)));
					made++;
				}
				else if (before != null)
				{
					// after one: its own border again, no barriers carried on
					undo.add(new utils.undo.UndoSegmentChange(context, segment));
					side.setBorderStyle(state.borderStyle);
					side.setBorderSurface(state.borderSurface);
					side.setBorderWidth(state.borderWidth);
					if (state.borderStartWidth != state.borderEndWidth)
					{
						side.setBorderStartWidth(state.borderStartWidth);
						side.setBorderEndWidth(state.borderEndWidth);
					}
					side.setBorderHeight(state.borderHeight);
					side.setBorderStrips(null);
				}
			}
		}
		combinedCarried = carried;
		return made;
	}

	/**
	 * CSR, experimental (combinedWalls): each segment side with barriers in its border
	 * (layouts), its strips: a curb border keeps its curb as its own slice (no wider than
	 * the first barrier's distance), a plan strip on to the first barrier; any other is a
	 * plan up to it; each barrier where it is (a wall with its touching fence on its back,
	 * a fence), a plan between them, and a plan out to the border's edge (the run-off's
	 * surface, the border's, or the side's). The border goes out past the last barrier
	 * (no less wide than a run-off's border), the same width where two such sides meet,
	 * and the side takes the rest of the width. A side beside them with none has its own
	 * border again, carried on from theirs where it meets them (a plan out from its curb)
	 * and narrowing to its own along it, so the border's edge doesn't step (the side's
	 * ground beside a plan of the border's width would stand above or below it).
	 *
	 * @param skip the segments whose side is left as it is (the pit lane's side along the pits made)
	 * @param counts gets how many sides got barriers in the border, and how many beside them their border carried on
	 */
	private void innerStrips(utils.undo.UndoGroup undo, utils.SegmentVector segments, boolean right, List<utils.circuit.GameSides.State> was,
		List<List<Slot>> layouts, boolean[] skip, java.util.Set<utils.circuit.SegmentSide> matched, int[] counts)
	{
		int n = segments.size();
		List<List<utils.circuit.BorderStrip>> stripsOf = new ArrayList<List<utils.circuit.BorderStrip>>();
		double[][] border = new double[n][];
		for (int i = 0; i < n; i++)
		{
			List<Slot> slots = layouts.get(i);
			utils.circuit.GameSides.State state = was.get(i);
			if (slots == null || skip[i])
			{
				stripsOf.add(null);
				continue;
			}
			// (a run-off: a plan border, or a curb border whose own slice is the kerb before the run-off's plan strip)
			boolean kerbRunoff = "curb".equals(state.borderStyle) && utils.circuit.BorderStrip.isRunoff(state.borderStrips);
			boolean plan0 = "plan".equals(state.borderStyle) || kerbRunoff;
			boolean curb = "curb".equals(state.borderStyle);
			// (a run-off's kerb: only its own slice)
			double own0 = kerbRunoff ? utils.circuit.BorderStrip.ownWidth(state.borderStrips, 0, state.borderStartWidth) : state.borderStartWidth;
			double own1 = kerbRunoff ? utils.circuit.BorderStrip.ownWidth(state.borderStrips, 1, state.borderEndWidth) : state.borderEndWidth;
			Slot first = slots.get(0);
			double dStart = cm(first.start), dEnd = cm(first.end);
			double c0 = curb ? cm(Math.min(own0, dStart)) : 0, c1 = curb ? cm(Math.min(own1, dEnd)) : 0;
			String around = kerbRunoff ? state.borderStrips.get(0).getSurface() : plan0 ? null : state.sideSurface;
			List<utils.circuit.BorderStrip> strips = new ArrayList<utils.circuit.BorderStrip>();
			if (curb && (c0 > 0 || c1 > 0))
				strips.add(new utils.circuit.BorderStrip(null, c0, c1, cm(dStart - c0), cm(dEnd - c1), Double.NaN, Double.NaN, around, null, Double.NaN,
					null, null));
			// (to the centimetre: the strips' ends as the file has them)
			double back0 = Math.max(c0, dStart), back1 = Math.max(c1, dEnd);
			for (int j = 0; j < slots.size(); j++)
			{
				Slot s = slots.get(j);
				// (not inside the one before it)
				double d0 = Math.max(cm(s.start), back0), d1 = Math.max(cm(s.end), back1);
				if (j > 0 && (d0 > back0 || d1 > back1))
					strips.add(new utils.circuit.BorderStrip(null, cm(d0 - back0), cm(d1 - back1), around));
				// (only the first strip has distances: the others start where the one before ends)
				double at0 = strips.isEmpty() ? d0 : Double.NaN, at1 = strips.isEmpty() ? d1 : Double.NaN;
				double width = s.fence ? 0 : cm(s.width);
				if (s.fence)
					strips.add(new utils.circuit.BorderStrip(utils.circuit.BorderStrip.FENCE, at0, at1, Double.NaN, Double.NaN, Double.NaN, Double.NaN, null,
						null, cm(s.height), s.surface, null));
				else
					strips.add(new utils.circuit.BorderStrip(utils.circuit.BorderStrip.WALL, at0, at1, width, width, cm(s.height), Double.NaN, s.surface,
						null, s.fenceHeight > 0 ? cm(s.fenceHeight) : Double.NaN, s.fenceHeight > 0 ? s.fenceSurface : null,
						s.fenceHeight > 0 ? utils.circuit.BorderStrip.REAR : null));
				back0 = cm(d0 + width);
				back1 = cm(d1 + width);
			}
			strips.add(new utils.circuit.BorderStrip(null, Double.NaN, Double.NaN, around));
			stripsOf.add(strips);
			// out past the last barrier, no less wide than a run-off's border, no further than the side's outer edge
			double total0 = state.borderStartWidth + state.sideStartWidth, total1 = state.borderEndWidth + state.sideEndWidth;
			border[i] = new double[] { cm(Math.min(total0, Math.max(plan0 ? state.borderStartWidth : 0, back0))),
				cm(Math.min(total1, Math.max(plan0 ? state.borderEndWidth : 0, back1))) };
		}
		// where two meet, the same width: the wider (as far as each side reaches)
		for (int i = 0; i < n; i++)
		{
			int j = (i + 1) % n;
			if (border[i] == null || border[j] == null)
				continue;
			utils.circuit.GameSides.State a = was.get(i), b = was.get(j);
			double wider = Math.max(border[i][1], border[j][0]);
			border[i][1] = cm(Math.min(wider, a.borderEndWidth + a.sideEndWidth));
			border[j][0] = cm(Math.min(wider, b.borderStartWidth + b.sideStartWidth));
		}
		for (int i = 0; i < n; i++)
		{
			utils.circuit.Segment segment = segments.get(i);
			utils.circuit.SegmentSide side = right ? segment.getRight() : segment.getLeft();
			utils.circuit.GameSides.State state = was.get(i);
			double total0 = state.borderStartWidth + state.sideStartWidth, total1 = state.borderEndWidth + state.sideEndWidth;
			int p = (i + n - 1) % n, q = (i + 1) % n;
			if (stripsOf.get(i) != null)
			{
				undo.add(new utils.undo.UndoSegmentChange(context, segment));
				boolean kerbRunoff = "curb".equals(state.borderStyle) && utils.circuit.BorderStrip.isRunoff(state.borderStrips);
				if (!"plan".equals(state.borderStyle) && !"curb".equals(state.borderStyle))
				{
					side.setBorderStyle("plan");
					side.setBorderSurface(state.sideSurface);
					side.setBorderHeight(0);
					side.setBorderStartHeight(Double.NaN);
					side.setBorderEndHeight(Double.NaN);
				}
				setBorderWidths(side, border[i][0], border[i][1], total0, total1);
				side.setBorderStrips(stripsOf.get(i));
				counts[0]++;
				continue;
			}
			if (skip[i] || stripsOf.get(p) == null && stripsOf.get(q) == null)
				continue;
			// beside them: its own border again (it may have taken the one before's), carried on from theirs where it meets them
			undo.add(new utils.undo.UndoSegmentChange(context, segment));
			side.setBorderStyle(state.borderStyle);
			side.setBorderSurface(state.borderSurface);
			side.setBorderHeight(state.borderHeight);
			side.setBorderStartHeight(Double.NaN);
			side.setBorderEndHeight(Double.NaN);
			double own0 = Double.isNaN(state.borderStartWidth) ? 0 : state.borderStartWidth, own1 = Double.isNaN(state.borderEndWidth) ? 0 : state.borderEndWidth;
			List<utils.circuit.BorderStrip> strips = state.borderStrips == null ? null : new ArrayList<utils.circuit.BorderStrip>(state.borderStrips);
			double w0 = Math.min(total0, Math.max(own0, stripsOf.get(p) != null ? border[p][1] : own0));
			double w1 = Math.min(total1, Math.max(own1, stripsOf.get(q) != null ? border[q][0] : own1));
			boolean wider = matched.contains(side) && (w0 > own0 + 0.005 || w1 > own1 + 0.005);
			boolean kerbRunoff = "curb".equals(state.borderStyle) && utils.circuit.BorderStrip.isRunoff(state.borderStrips);
			boolean hasBarrier = false;
			if (strips != null)
				for (utils.circuit.BorderStrip s : strips)
					hasBarrier |= s.isWall() || s.isFence();
			if (wider && !hasBarrier && !"plan".equals(state.borderStyle) && !kerbRunoff)
			{
				if ("curb".equals(state.borderStyle) && (own0 > 0 || own1 > 0))
				{
					// a curb: its own slice, a plan on from it
					strips = new ArrayList<utils.circuit.BorderStrip>();
					strips.add(new utils.circuit.BorderStrip(null, cm(own0), cm(own1), Double.NaN, Double.NaN, Double.NaN, Double.NaN, state.sideSurface, null,
						Double.NaN, null, null));
				}
				else
				{
					side.setBorderStyle("plan");
					side.setBorderSurface(state.sideSurface);
					side.setBorderHeight(0);
					strips = null;
				}
			}
			else if (!wider || hasBarrier)
			{
				w0 = own0;
				w1 = own1;
			}
			setBorderWidths(side, w0, w1, total0, total1);
			side.setBorderStrips(strips);
			if (wider && !hasBarrier)
				counts[1]++;
		}
	}

	/** a side's border's widths at its ends, and its side the rest of its width to its outer edge as it is */
	private static void setBorderWidths(utils.circuit.SegmentSide side, double start, double end, double total0, double total1)
	{
		side.setBorderWidth(cm(Math.min(start, end)));
		side.setBorderStartWidth(cm(start));
		side.setBorderEndWidth(cm(end));
		side.setSideStartWidth(Math.max(0, cm(total0 - start)));
		side.setSideEndWidth(Math.max(0, cm(total1 - end)));
	}

	/** @return a length to a centimetre */
	private static double cm(double v)
	{
		return Math.round(v * 100) / 100.0;
	}

	/**
	 * @return whether the track has its pits (Properties > Pits: a side, and a pit start
	 *         and end it has), whose border stands for the pit wall
	 */
	private boolean pitsMade()
	{
		utils.circuit.Pits pits = context.getTrackData().getMainTrack().getPits();
		if (pits == null || pits.getSide() == null || pits.getStart() == null || pits.getEnd() == null)
			return false;
		boolean start = false, end = false;
		for (utils.circuit.Segment segment : context.getTrackData().getSegments())
		{
			start |= pits.getStart().equals(segment.getName());
			end |= pits.getEnd().equals(segment.getName());
		}
		return start && end;
	}

	/** @return the segments along the pits, from their start to their end, when the pits are made (else none) */
	private boolean[] pitsProper()
	{
		utils.SegmentVector segments = context.getTrackData().getSegments();
		utils.circuit.Pits pits = context.getTrackData().getMainTrack().getPits();
		int n = segments.size();
		boolean[] pitsProper = new boolean[n];
		if (!pitsMade())
			return pitsProper;
		int from = -1, to = -1;
		for (int i = 0; i < n; i++)
		{
			if (pits.getStart().equals(segments.get(i).getName()))
				from = i;
			if (pits.getEnd().equals(segments.get(i).getName()))
				to = i;
		}
		for (int i = from; from >= 0 && to >= 0; i = (i + 1) % n)
		{
			pitsProper[i] = true;
			if (i == to)
				break;
		}
		return pitsProper;
	}

	/**
	 * A standard track (one border, at most a wall): a wall border an import before
	 * made on a side matched to a barrier again, back to the track's default border,
	 * the side as much wider as the border is narrower (the barrier stays where it
	 * is): made again (combinedWalls) where the wall is still there. Not the pit lane's
	 * side along the pits made.
	 */
	private void clearWallBorders(utils.undo.UndoGroup undo, BarrierSides.Plan plan)
	{
		utils.circuit.Pits pits = context.getTrackData().getMainTrack().getPits();
		boolean pitRight = pits != null && "right".equals(pits.getSide());
		boolean[] pitsProper = pitsProper();
		utils.SegmentVector segments = context.getTrackData().getSegments();
		for (BarrierSides.Change c : plan.changes)
		{
			int i = segments.indexOf(c.segment);
			if (c.gap || i < 0 || c.right == pitRight && pitsProper[i])
				continue;
			utils.circuit.SegmentSide side = c.right ? c.segment.getRight() : c.segment.getLeft();
			if (!"wall".equals(side.getBorderStyle()))
				continue;
			utils.circuit.GameSides.State state = utils.circuit.GameSides.of(c.segment, c.right, context);
			utils.circuit.GameSides.State track = utils.circuit.GameSides.first(c.right, context);
			undo.add(new utils.undo.UndoSegmentChange(context, c.segment));
			side.setBorderStyle(track.borderStyle);
			side.setBorderSurface(track.borderSurface);
			side.setBorderHeight(track.borderHeight);
			side.setBorderStartHeight(Double.NaN);
			side.setBorderEndHeight(Double.NaN);
			side.setBorderWidth(track.borderWidth);
			side.setSideStartWidth(Math.max(0, cm(state.borderWidth + state.sideStartWidth - track.borderWidth)));
			side.setSideEndWidth(Math.max(0, cm(state.borderWidth + state.sideEndWidth - track.borderWidth)));
		}
	}

	/**
	 * Takes out the walls in the borders that Import features put there before (a wall
	 * and a fence touching, or, before, a barrier along the pit entry or exit: wall and
	 * fence strips, BorderStrip), so one that isn't found again isn't left behind. Not along the pits once they're made: the pit wall is theirs.
	 */
	private void clearImportedWalls(utils.undo.UndoGroup undo)
	{
		utils.SegmentVector segments = context.getTrackData().getSegments();
		utils.circuit.Pits pits = context.getTrackData().getMainTrack().getPits();
		boolean[] pitsProper = pitsProper();
		boolean pitRight = pits != null && "right".equals(pits.getSide());
		for (int i = 0; i < segments.size(); i++)
		{
			utils.circuit.Segment segment = segments.get(i);
			for (boolean right : new boolean[] { false, true })
			{
				if (pitsProper[i] && right == pitRight)
					continue;
				utils.circuit.SegmentSide side = right ? segment.getRight() : segment.getLeft();
				List<utils.circuit.BorderStrip> strips = side.getBorderStrips(), kept = new ArrayList<utils.circuit.BorderStrip>();
				for (utils.circuit.BorderStrip s : strips)
					if (!s.isWall() && !s.isFence())
						kept.add(s);
				if (kept.size() == strips.size())
					continue;
				undo.add(new utils.undo.UndoSegmentChange(context, segment));
				// what's left of the strips without the walls and fences: plans (and curbs) one after another; a run-off's
				// plan from its kerb out to the border's edge where they're plans only, else as they are
				boolean plans = true;
				for (utils.circuit.BorderStrip s : kept)
					plans &= s.isPlan();
				utils.circuit.BorderStrip first = kept.isEmpty() ? null : kept.get(0);
				if (plans && first != null && first.hasDistance() && (first.getStartDistance() > 0 || first.getEndDistance() > 0))
				{
					List<utils.circuit.BorderStrip> runoff = new ArrayList<utils.circuit.BorderStrip>();
					runoff.add(first.withWidths(Double.NaN, Double.NaN));
					side.setBorderStrips(runoff);
				}
				else if (plans)
					side.setBorderStrips(null);
				else
				{
					// (the last one out to the border's edge)
					utils.circuit.BorderStrip last = kept.get(kept.size() - 1);
					kept.set(kept.size() - 1, last.withWidths(Double.NaN, Double.NaN));
					side.setBorderStrips(kept);
				}
			}
		}
	}


	/**
	 * The track's frame from its georeference as it is now, and what the download
	 * placed by the old one (buildings, trees, poles) placed again.
	 */
	private void reframe()
	{
		Georeference geo = context.getTrackData().getGeoreference();
		frame = new Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
		splinesDone = false;
		File saved = savedFile();
		if (saved != null && saved.isFile())
		{
			try
			{
				readBuildings(new String(Files.readAllBytes(saved.toPath()), StandardCharsets.UTF_8));
			}
			catch (IOException e)
			{
				// as they were
			}
		}
	}

	/**
	 * Finds the sides that follow the barriers chosen: fitted again first when it's
	 * asked for (rebuild: just after the track's import, or Fit again), once the
	 * sides are found, so the segments end where the barriers, kerbs and run-offs
	 * end.
	 *
	 * @return what was found, for the summary; null with no barriers
	 */
	public Matched match()
	{
		if (barriers == null)
			return null;
		try
		{
			invisible = utils.geo.InvisibleBarriers.read(invisibleFile());
		}
		catch (IOException e)
		{
			// none: the file can't be read
			invisible = new utils.geo.InvisibleBarriers();
		}
		int[] counts = buildLines();
		plan = planSides();
		// just imported: built again with segments ending where the barriers end and
		// where kerbs and paved run-offs start and end, all in one fit, so none of them
		// splits a segment afterwards
		boolean rebuilt = false, refitted = false;
		Rebuild once = rebuild;
		rebuild = null;
		String asked = fitAgainClicked ? "by Fit again" : "just after the track's import";
		fitAgainClicked = false;
		int rounds = 0;
		double[] zipped = new double[0];
		if (once != null)
		{
			road = roadPlan(false, options.curbs(), options.runoffs());
			zipped = zippedStretches(true);
		}
		boolean needed = once != null && (!rebuildCuts().isEmpty() || zipped.length > 0);
		if (needed)
		{
			checkBefore();
			if (stages != null)
				stages.clock();
			host.busy(true);
			try
			{
				// again while ends are off: where a barrier or a kerb ends moves a little
				// as the segments do, and from one round to the next ends are only off by
				// that; and while a corner whose sides are zipped still has a spiral
				for (int round = 0; round < REBUILDS && (!rebuildCuts().isEmpty() || zipped.length > 0); round++)
				{
					if (!once.test(merged(endsAsked()), plan.alongStart, zipped, options.zippedCorners(), options.zippedTolerance()))
						break;
					refittedAs = options.zippedCorners();
					rebuilt = true;
					rounds++;
					refitted |= zipped.length > 0;
					// fitted again, the track starts a little elsewhere on the earth (its
					// georeference): OpenStreetMap's barriers, kerbs, outline and the rest
					// placed by it, as importing again after it's saved would
					reframe();
					counts = buildLines();
					plan = planSides();
					road = roadPlan(false, options.curbs(), options.runoffs());
					zipped = zippedStretches(false);
				}
			}
			finally
			{
				host.busy(false);
			}
		}
		if (rounds > 0)
		{
			// (its shapes are worked out: the sides were matched to it again)
			done("the track fitted again " + (rounds == 1 ? "once" : rounds == 2 ? "twice" : rounds + " times") + " from its import");
			count();
		}
		if (once != null)
		{
			fittedAgain |= rounds > 0;
			String ends = "the barriers" + (road != null && road.hasKerbs && options.curbs() ? ", kerbs" : "")
				+ (road != null && road.hasRunoffs && options.runoffs() ? ", run-offs" : "") + " end";
			fits.add(asked + ", " + (!needed ? "not needed: the segments already end where " + ends
				: rounds == 0 ? "not done: the track was changed since it was imported, or it couldn't be fitted"
				: (rounds == 1 ? "once" : rounds == 2 ? "twice" : rounds + " times") + ", with its segments ending where " + ends
					+ (refitted ? ", and the corners whose sides are zipped fitted as " + refittedAs.toString().toLowerCase(java.util.Locale.ROOT)
						+ (refittedAs.refits() ? " (edges within " + number(options.zippedTolerance()) + " m)" : "") : "")));
		}
		road = roadPlan(options.widths(), options.curbs(), options.runoffs());
		keepEditorsInvisible();
		return new Matched(counts, rebuilt, refitted);
	}

	/** what match found, for the summary */
	public static final class Matched
	{
		/** how many walls and the like, and how many fences, OpenStreetMap has here */
		public final int[]		counts;
		/** whether the track was fitted again, and with the corners whose sides are zipped fitted as asked */
		public final boolean	rebuilt, refitted;

		/**
		 * What match found.
		 *
		 * @param counts how many walls and the like, and how many fences
		 * @param rebuilt whether the track was fitted again
		 * @param refitted whether the corners whose sides are zipped were fitted as asked
		 */
		Matched(int[] counts, boolean rebuilt, boolean refitted)
		{
			this.counts = counts;
			this.rebuilt = rebuilt;
			this.refitted = refitted;
		}
	}

	/**
	 * @return where along the track segments get split, m, largest first: where
	 *         barriers end (asked for) and kerbs start and end (curbs asked for)
	 */
	public List<Double> cuts()
	{
		List<Double> ends = new ArrayList<Double>();
		if (options.ends() && options.positions())
		{
			ends.addAll(plan.ends);
			ends.addAll(plan.bulgeEnds);
		}
		if (road != null && (options.curbs() || options.runoffs()))
			return cuts(ends, road, plan.alongStart);
		return cuts(ends, plan.alongStart, KEEP_END);
	}

	/** @return as SegmentCuts.cuts(List, RoadSurface.Plan, double[]) */
	private static List<Double> cuts(List<Double> barrierEnds, RoadSurface.Plan road, double[] starts)
	{
		return utils.circuit.SegmentCuts.cuts(barrierEnds, road, starts);
	}

	/**
	 * @return as cuts(), for building a just-imported track again with its segments
	 *         ending there: the ends asked for as near as NEAR_END (the track is
	 *         fitted to them anew, so they don't move from one import to the next)
	 */
	private List<Double> rebuildCuts()
	{
		return cuts(endsAsked(), plan.alongStart, NEAR_END);
	}

	/**
	 * @return where segments are asked to end, m along the track: where barriers end
	 *         (asked for), and where kerbs and paved run-offs start and end (curbs or
	 *         run-offs asked for: the road's plan has the ones asked for)
	 */
	private List<Double> endsAsked()
	{
		List<Double> ends = new ArrayList<Double>();
		if (options.ends() && options.positions())
			ends.addAll(plan.ends);
		if (road != null && (options.curbs() || options.runoffs()))
			ends.addAll(road.ends);
		return ends;
	}

	/**
	 * @return the ends, those within MERGE_ENDS of each other made one in their
	 *         middle, so each is within NEAR_END of it (and isn't split again)
	 */
	private static double[] merged(List<Double> ends)
	{
		List<Double> sorted = new ArrayList<Double>(ends);
		java.util.Collections.sort(sorted);
		List<Double> out = new ArrayList<Double>();
		for (int i = 0; i < sorted.size();)
		{
			int j = i + 1;
			while (j < sorted.size() && sorted.get(j) - sorted.get(i) <= MERGE_ENDS)
				j++;
			out.add((sorted.get(i) + sorted.get(j - 1)) / 2);
			i = j;
		}
		double[] a = new double[out.size()];
		for (int i = 0; i < a.length; i++)
			a[i] = out.get(i);
		return a;
	}

	/** how near ends asked for the track imported again are made one, m (twice NEAR_END) */
	private static final double		MERGE_ENDS			= 2 * NEAR_END;

	/** how many times segments are split where the sides need ends and the sides matched again, at most */
	private static final int		SPLIT_ROUNDS		= 4;

	/** how many times the zippers' segments are split and the sides matched again, at most */
	private static final int		ZIP_ROUNDS			= 6;

	/**
	 * @return where along the track segments get split for the zippers, largest
	 *         first: exactly where they are, none at a segment end already
	 */
	private static List<Double> exactCuts(List<Double> ends, double[] starts)
	{
		List<Double> sorted = new ArrayList<Double>(ends);
		java.util.Collections.sort(sorted);
		List<Double> cuts = new ArrayList<Double>();
		for (double a : sorted)
		{
			if (!cuts.isEmpty() && a - cuts.get(cuts.size() - 1) < SAME_CUT)
				continue;
			int s = java.util.Arrays.binarySearch(starts, a);
			if (s < 0)
				s = -s - 2;
			if (s < 0 || s >= starts.length - 1)
				continue;
			if (a - starts[s] < SAME_CUT || starts[s + 1] - a < SAME_CUT)
				continue;
			cuts.add(a);
		}
		java.util.Collections.reverse(cuts);
		return cuts;
	}

	/** @return both lists of cuts as one, largest first, those within SAME_CUT of another one */
	private static List<Double> mergedCuts(List<Double> a, List<Double> b)
	{
		List<Double> all = new ArrayList<Double>(a);
		all.addAll(b);
		java.util.Collections.sort(all, java.util.Collections.reverseOrder());
		List<Double> cuts = new ArrayList<Double>();
		for (double x : all)
			if (cuts.isEmpty() || cuts.get(cuts.size() - 1) - x >= SAME_CUT)
				cuts.add(x);
		return cuts;
	}

	/** how near a zipper's join is to a segment end for it to be that end, m */
	private static final double		JOIN_NEAR			= 0.02;

	/**
	 * @param starts where along the track each segment starts, as the joins were
	 *        measured (the plan they're from)
	 * @return for each of the joins (a segment end, m along the track), the segment
	 *         after it
	 */
	private List<utils.circuit.Segment> segmentsAfter(List<Double> joins, double[] starts)
	{
		utils.SegmentVector segments = context.getTrackData().getSegments();
		List<utils.circuit.Segment> after = new ArrayList<utils.circuit.Segment>();
		for (double a : joins)
			for (int s = 1; s < segments.size() && s < starts.length; s++)
				if (Math.abs(starts[s] - a) <= JOIN_NEAR)
				{
					after.add(segments.get(s));
					break;
				}
		return after;
	}

	/**
	 * Joins the segment before each of these to it (SegmentJoiner: only two pieces of
	 * one shape), with an undo step for each.
	 *
	 * @return how many were joined
	 */
	private int joinAt(List<utils.circuit.Segment> after, utils.undo.UndoGroup undo)
	{
		if (after.isEmpty())
			return 0;
		context.getTrackData().calculateSegmentValues(context);
		utils.SegmentVector segments = context.getTrackData().getSegments();
		int joined = 0;
		for (utils.circuit.Segment next : after)
		{
			int at = segments.indexOf(next);
			if (at < 1)
				continue;
			utils.undo.UndoInterface join = utils.circuit.SegmentJoiner.join(context, segments.get(at - 1), next.getName());
			if (join != null)
			{
				undo.add(join);
				joined++;
			}
		}
		return joined;
	}

	/** @return what the zippers did to the segments, for the summary: " (n segments split, m joined)", or nothing */
	private static String zipEdits(int split, int joined)
	{
		if (split == 0 && joined == 0)
			return "";
		List<String> parts = new ArrayList<String>();
		if (split > 0)
			parts.add(split + " segment" + (split == 1 ? "" : "s") + " split");
		if (joined > 0)
			parts.add(joined + " joined to the next");
		return " (" + String.join(", ", parts) + " for them)";
	}

	/** how near a zipper's cut may be to a segment end and be it, m */
	private static final double		SAME_CUT			= 0.01;

	/**
	 * @return where along the track barriers end, and where sides need ends to
	 *         follow their barriers' curves, as cuts(List, double[], double)
	 */
	private static List<Double> cuts(BarrierSides.Plan plan)
	{
		return cuts(plan, null);
	}

	/**
	 * @return as cuts(Plan), and where a side planned with a curved edge needs ends
	 *         to follow its barrier straight, if it touches one of the zippers (a
	 *         zipper changes its end's width, and makes it straight)
	 */
	private static List<Double> cuts(BarrierSides.Plan plan, utils.circuit.Zipper.Result zip)
	{
		List<Double> ends = new ArrayList<Double>(plan.ends);
		ends.addAll(plan.bulgeEnds);
		if (zip != null)
			for (double[] bulge : plan.curvedBulges)
				for (double[] region : zip.regions)
					if ((int) region[0] == (int) bulge[3] && bulge[1] <= region[2] + ZIP_TOUCH && bulge[2] >= region[1] - ZIP_TOUCH)
					{
						ends.add(bulge[0]);
						break;
					}
		return cuts(ends, plan.alongStart, KEEP_END);
	}

	/** how near a side's end a zipper's region can be to change it, m */
	private static final double	ZIP_TOUCH	= 0.5;

	/** @return as SegmentCuts.cuts(List, double[], double) */
	private static List<Double> cuts(List<Double> ends, double[] starts, double keep)
	{
		return utils.circuit.SegmentCuts.cuts(ends, starts, keep);
	}

	/** how many segment ends the last split moved to a feature's change, rather than splitting near them */
	private int moved;

	/** Splits the segments at the cuts, as the sides' plan measures the track (see SegmentCuts.split) */
	private int split(List<Double> cuts, utils.undo.UndoGroup undo)
	{
		return split(cuts, plan.alongStart, undo);
	}

	/**
	 * Splits the segments at the cuts, moving segment ends near a feature's change
	 * to it (see SegmentCuts.split), with an undo step for each split and join.
	 *
	 * @param starts where along the track each segment starts, as the cuts were
	 *        measured (the plan they're from)
	 * @return how many were split
	 */
	private int split(List<Double> cuts, double[] starts, utils.undo.UndoGroup undo)
	{
		utils.circuit.SegmentCuts.Result result = utils.circuit.SegmentCuts.split(context, cuts, starts,
			road == null ? java.util.Collections.<Double> emptyList() : road.featureEnds, undo);
		moved = result.moved;
		return result.split;
	}

	/** @return how many of each kind the download has, in words */
	public String kinds()
	{
		java.util.Map<String, Integer> count = new java.util.TreeMap<String, Integer>();
		for (Barriers.Barrier b : barriers)
			count.put(b.kind, count.containsKey(b.kind) ? count.get(b.kind) + 1 : 1);
		if (count.isEmpty())
			return "none";
		StringBuilder s = new StringBuilder();
		for (java.util.Map.Entry<String, Integer> e : count.entrySet())
			s.append(s.length() == 0 ? "" : ", ").append(e.getValue()).append(' ').append(e.getKey());
		return s.toString();
	}

	/**
	 * @param ch a side's change
	 * @return the kinds of barrier along it, for the summary: "wall and fence"
	 */
	public static String kindsOf(BarrierSides.Change ch)
	{
		StringBuilder s = new StringBuilder();
		for (String k : ch.kinds.keySet())
			s.append(s.length() == 0 ? "" : " and ").append(k);
		return s.toString();
	}

	/**
	 * A number as the summary has it.
	 *
	 * @param v the number
	 * @return it to a tenth
	 */
	public static String format(double v)
	{
		return String.format(Locale.US, "%.1f", v);
	}

	/**
	 * A number as the report has it.
	 *
	 * @param v the number
	 * @return it to 4 places at most, no zeros at the end
	 */
	private static String number(double v)
	{
		String s = String.format(Locale.US, "%.4f", v).replaceFirst("0+$", "");
		return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
	}

	/**
	 * With run-off borders on: asks whether to clear the plan borders that have no
	 * run-off beside them now (clearStaleRunoffs, Host.clearStaleRunoffs). None found:
	 * nothing to ask, they're cleared (any plan border the import comes across then is
	 * a run-off's it set).
	 *
	 * @return false when the import is called off
	 */
	public boolean askStaleRunoffs()
	{
		clearStaleRunoffs = true;
		runoffsCleared = 0;
		wallEnds = 0;
		retainingEnds = 0;
		staleRunoffs = -1;
		if (!options.runoffs() || road == null)
			return true;
		List<String> names = new ArrayList<String>();
		RoadSurface.staleRunoffBorders(context, road, names);
		staleRunoffs = names.size();
		if (names.isEmpty())
			return true;
		Boolean clear = host.clearStaleRunoffs(names);
		if (clear == null)
			return false;
		clearStaleRunoffs = clear;
		return true;
	}

	/**
	 * @return where the heights come from: the one the track's heights were imported
	 *         from (Properties.elevationSource, else as the import's heights file in the
	 *         source folder says), else the kept ones' source, when it covers the track;
	 *         else the best that does
	 */
	private ElevationSource elevationSource()
	{
		Georeference geo = context.getTrackData().getGeoreference();
		String[] names = { Properties.getInstance().getElevationSource(), importedSource(), heights == null ? null : heights.source };
		String[] why = { "the one the track's heights were imported from (the project's elevation source)",
			"the one the import's heights in the track's source folder are from (" + RacewayImport.HEIGHTS_SAVED + ")",
			"the one the ground's heights along the barriers kept in the track's source folder are from (" + BarrierHeights.SAVED + ")" };
		for (int i = 0; i < names.length; i++)
			if (names[i] != null)
				for (ElevationSource s : ElevationSource.ALL)
					if (s.name.equals(names[i]) && s.covers(geo.getLatitude(), geo.getLongitude()))
					{
						heightsWhy = why[i];
						return s;
					}
		heightsWhy = "the finest that covers the track: none of the track's own sources does, or it has none (the project's: "
			+ (names[0] != null ? names[0] : "none") + ")";
		return ElevationSource.best(geo.getLatitude(), geo.getLongitude());
	}

	/**
	 * @return the source the import's heights file in the track's source folder
	 *         (RacewayImport.HEIGHTS_SAVED, or name_bounds_3d.csv as it was called
	 *         before) says the track's heights are from: the source whose credit, or
	 *         name, its first comment lines give; null for none
	 */
	private static String importedSource()
	{
		java.io.File folder = utils.SourceFolder.of(Properties.getInstance().getPath());
		if (folder == null || !folder.isDirectory())
			return null;
		List<java.io.File> files = new ArrayList<java.io.File>();
		files.add(new java.io.File(folder, RacewayImport.HEIGHTS_SAVED));
		java.io.File[] older = folder.listFiles((dir, name) -> name.endsWith("_bounds_3d.csv"));
		if (older != null)
			files.addAll(java.util.Arrays.asList(older));
		for (java.io.File file : files)
		{
			if (!file.isFile())
				continue;
			try (java.io.BufferedReader in = java.nio.file.Files.newBufferedReader(file.toPath(), java.nio.charset.StandardCharsets.UTF_8))
			{
				for (int i = 0; i < 3; i++)
				{
					String line = in.readLine();
					if (line == null || !line.startsWith("#"))
						break;
					for (ElevationSource s : ElevationSource.ALL)
						if (line.contains(s.credit) || line.contains(s.name.split(",")[0]))
							return s.name;
				}
			}
			catch (java.io.IOException | RuntimeException e)
			{
				// not known from it
			}
		}
		return null;
	}

	/** how many points around the lap the ground under the road is compared with the track's heights at */
	private static final int	ROAD_POINTS	= 60;
	/** the points: where they are on the earth, and in the editor's frame with the road's height there */
	private double[]			roadLat, roadLon, roadX, roadY, roadZ;

	/**
	 * Works out the road points: ROAD_POINTS of the track's steps, evenly around the
	 * lap, at the middle of the road at the step's start, as the game builds it.
	 */
	private void roadPoints()
	{
		utils.circuit.GameTrack track = utils.circuit.GameTrack.build(context);
		List<utils.circuit.GameTrack.Seg> steps = track == null ? new ArrayList<utils.circuit.GameTrack.Seg>() : track.segs;
		int n = Math.min(ROAD_POINTS, steps.size());
		roadLat = new double[n];
		roadLon = new double[n];
		roadX = new double[n];
		roadY = new double[n];
		roadZ = new double[n];
		for (int i = 0; i < n; i++)
		{
			utils.circuit.GameTrack.Seg m = steps.get((int) ((long) i * steps.size() / n));
			float[] l = m.vertex[utils.circuit.GameTrack.TR_SL], r = m.vertex[utils.circuit.GameTrack.TR_SR];
			roadX[i] = (l[0] + r[0]) / 2.0;
			roadY[i] = (l[1] + r[1]) / 2.0;
			roadZ[i] = (l[2] + r[2]) / 2.0;
			double[] ll = frame.latLon(roadX[i], roadY[i]);
			// as the file keeps them, so the next time's points are the same
			roadLat[i] = Math.round(ll[0] * 1e7) / 1e7;
			roadLon[i] = Math.round(ll[1] * 1e7) / 1e7;
		}
	}

	/** how far a kept point under the road may be from the middle of the road as the track has it now, m (keptRoad) */
	private static final double	KEPT_ROAD_NEAR	= 5;

	/**
	 * The road's height at each of the kept heights' points under the road (the ones
	 * roadPoints chose at the import that kept them), as the track has it now: at the
	 * middle of the road nearest the point, along the step there as the game builds it
	 * (from the middle of its start to the middle of its end); NaN for a point further
	 * than KEPT_ROAD_NEAR from it, which ground leaves out.
	 */
	private void keptRoad()
	{
		int n = heights.road.size();
		roadZ = new double[n];
		java.util.Arrays.fill(roadZ, Double.NaN);
		utils.circuit.GameTrack track = utils.circuit.GameTrack.build(context);
		if (track == null)
			return;
		for (int i = 0; i < n; i++)
		{
			double[] xy = frame.xy(heights.road.get(i)[0], heights.road.get(i)[1]);
			double best = KEPT_ROAD_NEAR * KEPT_ROAD_NEAR;
			for (utils.circuit.GameTrack.Seg m : track.segs)
			{
				float[] sl = m.vertex[utils.circuit.GameTrack.TR_SL], sr = m.vertex[utils.circuit.GameTrack.TR_SR];
				float[] el = m.vertex[utils.circuit.GameTrack.TR_EL], er = m.vertex[utils.circuit.GameTrack.TR_ER];
				double ax = (sl[0] + sr[0]) / 2.0, ay = (sl[1] + sr[1]) / 2.0, az = (sl[2] + sr[2]) / 2.0;
				double dx = (el[0] + er[0]) / 2.0 - ax, dy = (el[1] + er[1]) / 2.0 - ay, dz = (el[2] + er[2]) / 2.0 - az, lg = dx * dx + dy * dy;
				double t = lg > 0 ? Math.max(0, Math.min(1, ((xy[0] - ax) * dx + (xy[1] - ay) * dy) / lg)) : 0;
				double ex = ax + dx * t - xy[0], ey = ay + dy * t - xy[1], d = ex * ex + ey * ey;
				if (d < best)
				{
					best = d;
					roadZ[i] = az + dz * t;
				}
			}
		}
	}

	/**
	 * The ground's heights at the barriers as the last import with side heights had
	 * them, for the track checker (the sides' outer edges against them): the heights
	 * it kept in the track's source folder (BarrierHeights.SAVED) along the barriers
	 * it kept there (SAVED; read again only when they've changed: Kept), the walls
	 * near the road at its level as the project's options have them (Properties, as
	 * the dialog loads them; where the project keeps none, the dialog's first ones),
	 * made as high as the track is now (ground, with the road's height at the kept
	 * points under it as the track has it now: keptRoad).
	 *
	 * @param context the track
	 * @return the ground's height at a place in the editor's frame, NaN where no
	 *         barrier with heights is near; null when the track can't have side
	 *         heights (CSR, experimental), isn't placed on the earth (its
	 *         Georeference), or the heights or the barriers aren't kept
	 */
	public static BarrierSides.Ground keptGround(TrackContext context)
	{
		Georeference geo = context.getTrackData().getGeoreference();
		if (!context.getVariableBorderWidth() || Double.isNaN(geo.getLatitude()) || Double.isNaN(geo.getLongitude()) || Double.isNaN(geo.getHeading()))
			return null;
		Settings settings = new Settings(context);
		// (the sides have the ground's heights: the import that kept them had side heights on)
		settings.heights = true;
		Properties p = Properties.getInstance();
		if (p.getBarrierWalls() != null)
			settings.walls = p.getBarrierWalls();
		if (p.getBarrierWallLevel() != null)
			settings.wallLevel = p.getBarrierWallLevel();
		if (!Double.isNaN(p.getBarrierWallLevelNear()))
			settings.wallNear = p.getBarrierWallLevelNear();
		if (!Double.isNaN(p.getBarrierWallLevelOff()))
			settings.wallOff = p.getBarrierWallLevelOff();
		// (no host: reading the kept files and working out the ground tell it nothing)
		FeaturesImport features = new FeaturesImport(context, null, settings);
		Kept files = Kept.read(features.heightsFile(), features.savedFile(), features);
		if (files == null)
			return null;
		features.heights = files.heights;
		features.barriers = files.barriers;
		features.structures = files.structures;
		features.keptRoad();
		return features.ground();
	}

	/**
	 * Whether an import of the barriers kept them with the track (SAVED in its source
	 * folder), and the invisible barriers drawn with them since, for the track checker
	 * (where barriers need to be added: Zipper.withoutBarriers).
	 *
	 * @param context the track
	 * @return the ones drawn in the 2D view (InvisibleBarriers' yours), in the
	 *         editor's frame; null when no barriers were imported, or the track isn't
	 *         placed on the earth (its Georeference)
	 */
	public static List<BarrierSides.Line> drawnBarriers(TrackContext context)
	{
		Georeference geo = context.getTrackData().getGeoreference();
		if (Double.isNaN(geo.getLatitude()) || Double.isNaN(geo.getLongitude()) || Double.isNaN(geo.getHeading()))
			return null;
		FeaturesImport features = new FeaturesImport(context, null, new Settings(context));
		if (features.savedFile() == null || !features.savedFile().isFile())
			return null;
		InvisibleBarriers kept;
		try
		{
			kept = InvisibleBarriers.read(features.invisibleFile());
		}
		catch (IOException e)
		{
			kept = new InvisibleBarriers();
		}
		List<BarrierSides.Line> lines = new ArrayList<BarrierSides.Line>();
		for (InvisibleBarriers.Line line : kept.yours())
		{
			double[][] points = new double[line.lat.length][];
			for (int i = 0; i < points.length; i++)
				points[i] = features.frame.xy(line.lat[i], line.lon[i]);
			lines.add(new BarrierSides.Line(BarrierSides.gapStyle(context), BarrierSides.INVISIBLE_KIND, Double.NaN, points));
		}
		return lines;
	}

	/**
	 * The kept files keptGround read last: the ground's heights along the barriers,
	 * and the barriers' download's barriers and structures (what ground works the
	 * ground out from), and which files they were. Check reads them after each stage
	 * of an import, the same files each time but when the import writes them again.
	 */
	private static final class Kept
	{
		/** the last read (read) */
		private static Kept					last;
		/** the lock for last */
		private static final Object			LOCK	= new Object();

		/** the files: each one's path, length and when it was written */
		private final String				files;
		/** the ground's heights along the barriers */
		private final BarrierHeights		heights;
		/** the download's barriers */
		private final List<Barriers.Barrier>	barriers;
		/** the download's tunnels and bridges */
		private final List<Barriers.Structure>	structures;

		/**
		 * What the kept files have.
		 *
		 * @param files the files: each one's path, length and when it was written
		 * @param heights the ground's heights along the barriers
		 * @param barriers the download's barriers
		 * @param structures the download's tunnels and bridges
		 */
		private Kept(String files, BarrierHeights heights, List<Barriers.Barrier> barriers, List<Barriers.Structure> structures)
		{
			this.files = files;
			this.heights = heights;
			this.barriers = barriers;
			this.structures = structures;
		}

		/**
		 * Reads the kept files, or gives the last read when they're the same.
		 *
		 * @param heightsFile the ground's heights along the barriers (BarrierHeights.SAVED)
		 * @param barriersFile the barriers' download (SAVED)
		 * @param features the import, for your barrier types (barrierTypes)
		 * @return what they have, read again only when one of them (or your barrier
		 *         types' file) has changed since the last; null when one isn't there or
		 *         can't be read
		 */
		static Kept read(File heightsFile, File barriersFile, FeaturesImport features)
		{
			if (heightsFile == null || !heightsFile.isFile() || barriersFile == null || !barriersFile.isFile())
				return null;
			File types = utils.SourceFolder.file(Properties.getInstance().getPath(), utils.geo.BarrierTypes.SAVED);
			StringBuilder key = new StringBuilder();
			for (File f : new File[] { heightsFile, barriersFile, types })
				key.append(f == null ? "-" : f.getAbsolutePath() + "\t" + f.length() + "\t" + f.lastModified()).append('\n');
			synchronized (LOCK)
			{
				if (last != null && last.files.equals(key.toString()))
					return last;
			}
			BarrierHeights heights = BarrierHeights.read(heightsFile);
			if (heights == null)
				return null;
			try
			{
				String json = new String(Files.readAllBytes(barriersFile.toPath()), StandardCharsets.UTF_8);
				Kept read = new Kept(key.toString(), heights, Barriers.parse(json, features.barrierTypes()), Barriers.parseStructures(json));
				synchronized (LOCK)
				{
					last = read;
				}
				return read;
			}
			catch (IOException | RuntimeException e)
			{
				return null;
			}
		}
	}

	/** how far the ground's heights were moved to be the track's, m, and from how many road points (see ground) */
	private double	groundOffset	= Double.NaN;
	private int		groundPoints;
	/** with no road points: whether the offset is from the Georeference's altitude at the start (else none, 0) */
	private boolean	groundByAltitude;
	/** how many dips in the barriers' ground heights over tunnels and along bridges ground filled (OverStructures) */
	private int		groundStructures;
	/** the source the ground's heights were asked of at the last Apply (elevationSource), null before one with side heights */
	private ElevationSource	heightsFrom;
	/** why elevationSource chose the source it did, for the report */
	private String			heightsWhy;

	/** @return the barriers with a point no further from the track's points than the distance (and a margin) */
	private List<Barriers.Barrier> nearTrack(List<Barriers.Barrier> all)
	{
		double reach = distance() + HEIGHTS_MARGIN;
		java.util.Set<Long> cells = new java.util.HashSet<Long>();
		for (Segment s : context.getTrackData().getSegments())
			if (s.getPoints() != null)
				for (Point3D p : s.getPoints())
					cells.add(cell(Math.floor(p.x / reach), Math.floor(p.y / reach)));
		List<Barriers.Barrier> near = new ArrayList<Barriers.Barrier>();
		for (Barriers.Barrier b : all)
		{
			boolean in = false;
			double[][] line = new double[b.lat.length][];
			for (int i = 0; i < line.length; i++)
				line[i] = frame.xy(b.lat[i], b.lon[i]);
			// along the barrier at less than a cell apart, so a long straight piece counts too
			for (int i = 0; i < line.length && !in; i++)
			{
				int pieces = i == 0 ? 1 : (int) Math.ceil(Math.hypot(line[i][0] - line[i - 1][0], line[i][1] - line[i - 1][1]) / reach) + 1;
				for (int j = 1; j <= pieces && !in; j++)
				{
					double t = (double) j / pieces;
					double x = i == 0 ? line[0][0] : line[i - 1][0] + (line[i][0] - line[i - 1][0]) * t;
					double y = i == 0 ? line[0][1] : line[i - 1][1] + (line[i][1] - line[i - 1][1]) * t;
					double cx = Math.floor(x / reach), cy = Math.floor(y / reach);
					for (int dx = -1; dx <= 1 && !in; dx++)
						for (int dy = -1; dy <= 1 && !in; dy++)
							in = cells.contains(cell(cx + dx, cy + dy));
				}
			}
			if (in)
				near.add(b);
		}
		return near;
	}

	private static long cell(double x, double y)
	{
		return ((long) x << 32) ^ ((long) y & 0xffffffffL);
	}

	/**
	 * @return the ground's height at a place in the editor's frame, from the heights
	 *         along the barrier nearest it (no further than ON_BARRIER), made as high as
	 *         the track is: the track's start is the Georeference's altitude, or the
	 *         ground's height there when it has none
	 */
	private BarrierSides.Ground ground()
	{
		// the typical difference between the track's road and the ground under it
		// (the median, so a bridge or a cutting doesn't count): it takes out the
		// difference between the source the track's heights are from and this one
		// (their sea levels, their accuracy), and the track raised or lowered since
		List<Double> differences = new ArrayList<Double>();
		if (roadZ != null && heights.road.size() == roadZ.length)
			for (int i = 0; i < roadZ.length; i++)
				if (!Double.isNaN(heights.road.get(i)[2]) && !Double.isNaN(roadZ[i]))
					differences.add(roadZ[i] - heights.road.get(i)[2]);
		double offset;
		if (!differences.isEmpty())
		{
			java.util.Collections.sort(differences);
			int n = differences.size();
			offset = n % 2 == 1 ? differences.get(n / 2) : (differences.get(n / 2 - 1) + differences.get(n / 2)) / 2;
		}
		else
		{
			// none: the Georeference's altitude is the track's start's
			Georeference geo = context.getTrackData().getGeoreference();
			utils.SegmentVector segments = context.getTrackData().getSegments();
			groundByAltitude = !segments.isEmpty() && !Double.isNaN(geo.getAltitude());
			offset = groundByAltitude ? segments.get(0).getCalculatedHeightStart() - geo.getAltitude() : 0;
		}
		groundOffset = offset;
		groundPoints = differences.size();
		final List<double[][]> ways = new ArrayList<double[][]>();
		// each way's kind (Barriers.kind), for the walls at the road's level
		final List<String> kinds = new ArrayList<String>();
		java.util.Map<Long, String> kindOf = new java.util.HashMap<Long, String>();
		if (barriers != null)
			for (Barriers.Barrier b : barriers)
				kindOf.put(b.id, b.kind);
		double sigma = heightSmoothing();
		// the tunnels and bridges, in the editor's frame: the dips over them are filled
		List<double[][]> tunnels = new ArrayList<double[][]>(), bridges = new ArrayList<double[][]>(), areas = new ArrayList<double[][]>();
		for (Barriers.Structure st : structures)
		{
			double[][] line = new double[st.points.length][];
			for (int i = 0; i < line.length; i++)
				line[i] = frame.xy(st.points[i][0], st.points[i][1]);
			(st.area ? areas : st.tunnel ? tunnels : bridges).add(line);
		}
		groundStructures = 0;
		for (BarrierHeights.Way w : heights.ways.values())
		{
			double[][] points = new double[w.lat.length][];
			for (int i = 0; i < points.length; i++)
			{
				double[] xy = frame.xy(w.lat[i], w.lon[i]);
				points[i] = new double[] { xy[0], xy[1], w.z[i] };
			}
			// over a tunnel or along a bridge: the structure's heights, not the ground's under it
			groundStructures += utils.geo.OverStructures.level(points, tunnels, bridges, areas);
			smoothAlong(points, sigma);
			ways.add(points);
			kinds.add(kindOf.get(w.id));
		}
		// the road's edges, both sides, with their heights: each step's edge from its
		// start to its end (x, y, z there), for the walls at the road's level and the
		// retaining walls
		final List<float[]> edges = new ArrayList<float[]>();
		// (the dialog greys walls at the road's level out without walls or side heights)
		final boolean level = options.walls() && context.getVariableBorderWidth() && options.heights() && options.wallLevel();
		final double near = options.wallNear(), most = options.wallOff();
		// (side heights are CSR's, experimental)
		final boolean retaining = context.getVariableBorderWidth() && options.heights() && kinds.contains(RETAINING);
		wallsLevelled.clear();
		wallsLevelledBy = 0;
		retainingLevelled.clear();
		retainingLevelledBy = 0;
		if (level || retaining)
		{
			utils.circuit.GameTrack track = utils.circuit.GameTrack.build(context);
			if (track != null)
				for (utils.circuit.GameTrack.Seg m : track.segs)
				{
					float[] sl = m.vertex[utils.circuit.GameTrack.TR_SL], el = m.vertex[utils.circuit.GameTrack.TR_EL];
					float[] sr = m.vertex[utils.circuit.GameTrack.TR_SR], er = m.vertex[utils.circuit.GameTrack.TR_ER];
					edges.add(new float[] { sl[0], sl[1], sl[2], el[0], el[1], el[2] });
					edges.add(new float[] { sr[0], sr[1], sr[2], er[0], er[1], er[2] });
				}
		}
		return (x, y) -> {
			double best = ON_BARRIER * ON_BARRIER, z = Double.NaN;
			String kind = null;
			// (the piece of the barrier the height is from, for which side of it the track is on)
			double[] from = null, to = null;
			for (int k = 0; k < ways.size(); k++)
			{
				double[][] w = ways.get(k);
				for (int i = 1; i < w.length; i++)
				{
					double[] a = w[i - 1], b = w[i];
					double dx = b[0] - a[0], dy = b[1] - a[1], lg = dx * dx + dy * dy;
					double t = lg > 0 ? Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / lg)) : 0;
					double ex = a[0] + dx * t - x, ey = a[1] + dy * t - y, d = ex * ex + ey * ey;
					if (d < best && !Double.isNaN(a[2]) && !Double.isNaN(b[2]))
					{
						best = d;
						z = a[2] + (b[2] - a[2]) * t + offset;
						kind = kinds.get(k);
						from = a;
						to = b;
					}
				}
			}
			// a retaining wall: the ground on its line can be its other side's (see RETAINING); on the track's side, no
			// further from the road's edge's height (the nearest edge's) toward it than that. With the track on its high
			// side (its left, as OpenStreetMap draws it) no lower than the road, on its low side no higher
			if (retaining && !Double.isNaN(z) && RETAINING.equals(kind) && !(from[0] == to[0] && from[1] == to[1]))
			{
				double nearest = Double.MAX_VALUE, road = Double.NaN, rx = Double.NaN, ry = Double.NaN;
				for (float[] e : edges)
				{
					double dx = e[3] - e[0], dy = e[4] - e[1], lg = dx * dx + dy * dy;
					double t = lg > 0 ? Math.max(0, Math.min(1, ((x - e[0]) * dx + (y - e[1]) * dy) / lg)) : 0;
					double px = e[0] + dx * t, py = e[1] + dy * t, d = (px - x) * (px - x) + (py - y) * (py - y);
					if (d < nearest)
					{
						nearest = d;
						road = e[2] + (e[5] - e[2]) * t;
						rx = px;
						ry = py;
					}
				}
				if (!Double.isNaN(road))
				{
					boolean high = (to[0] - from[0]) * (ry - from[1]) - (to[1] - from[1]) * (rx - from[0]) > 0;
					if (high ? z < road : z > road)
					{
						retainingLevelled.add(Math.round(x * 10) * 1_000_003L + Math.round(y * 10));
						retainingLevelledBy = Math.max(retainingLevelledBy, Math.abs(z - road));
						z = road;
					}
				}
			}
			// a wall near the road: at the height of the road's edge nearest it, where
			// the ground at it is near that (see WALL_NEAR)
			if (level && !Double.isNaN(z) && kind != null && LEVEL_KINDS.contains(kind))
			{
				double nearest = near * near, road = Double.NaN;
				for (float[] e : edges)
				{
					double dx = e[3] - e[0], dy = e[4] - e[1], lg = dx * dx + dy * dy;
					double t = lg > 0 ? Math.max(0, Math.min(1, ((x - e[0]) * dx + (y - e[1]) * dy) / lg)) : 0;
					double ex = e[0] + dx * t - x, ey = e[1] + dy * t - y, d = ex * ex + ey * ey;
					if (d <= nearest)
					{
						nearest = d;
						road = e[2] + (e[5] - e[2]) * t;
					}
				}
				if (!Double.isNaN(road) && Math.abs(z - road) <= most)
				{
					wallsLevelled.add(Math.round(x * 10) * 1_000_003L + Math.round(y * 10));
					wallsLevelledBy = Math.max(wallsLevelledBy, Math.abs(z - road));
					z = road;
				}
			}
			return z;
		};
	}

	/** the places (x, y to a decimeter) ground put at the road's level, and the most the ground there was off it, m (see WALL_NEAR) */
	private final java.util.Set<Long>	wallsLevelled	= new java.util.HashSet<Long>();
	private double						wallsLevelledBy;
	/** the places (x, y to a decimeter) at retaining walls ground put at the road's level, and the most the ground there was off it, m (see RETAINING) */
	private final java.util.Set<Long>	retainingLevelled	= new java.util.HashSet<Long>();
	private double						retainingLevelledBy;
	/** how many side corners this import put at the road's level at retaining walls, and the most the ground there was off it, m */
	private int							retainingEnds;
	private double						retainingEndsBy;
	/** how many side corners (one shared by two sides counted once) this import put at the road's level at walls, and the most the ground there was off it, m */
	private int							wallEnds;
	private double						wallEndsBy;

	/** the least and most smoothing of the ground's heights along a barrier (Gaussian sigma), m */
	private static final double	LEAST_SMOOTHING	= 3, MOST_SMOOTHING = 15;
	/** at least a cell of the source, up to this, m */
	private static final double	CELL_SMOOTHING	= 5;

	/**
	 * @return how much the ground's heights along the barriers are smoothed (a
	 *         Gaussian's sigma along each barrier), m: half the resolution of the
	 *         source they're from, and at least one of its cells up to
	 *         CELL_SMOOTHING, within LEAST_SMOOTHING and MOST_SMOOTHING. Coarse
	 *         elevation data (SRTM, 30 m) has bumps from its own noise a barrier's
	 *         ground doesn't; lidar's (1 m) are mostly real (a berm, a ditch), so
	 *         it's smoothed least. A 5 m model's steps from cell to cell (MDT05 has
	 *         stretches in whole metres) are smoothed over a cell.
	 */
	private double heightSmoothing()
	{
		double resolution = Double.NaN;
		for (ElevationSource s : ElevationSource.ALL)
			if (heights != null && s.name.equals(heights.source))
				resolution = s.resolution;
		if (Double.isNaN(resolution))
			return LEAST_SMOOTHING;
		return Math.max(LEAST_SMOOTHING, Math.min(MOST_SMOOTHING, Math.max(resolution / 2, Math.min(resolution, CELL_SMOOTHING))));
	}

	/**
	 * Smooths the heights (z, the third of each point) along one barrier, by how far
	 * along it each point is: a Gaussian of sigma m, as the track's heights are
	 * smoothed along the lap. Only along the barrier, to its ends (another barrier's
	 * heights are another's); a point with no height keeps none, and the others are
	 * from those that have one.
	 */
	static void smoothAlong(double[][] points, double sigma)
	{
		int n = points.length;
		if (n < 3 || !(sigma > 0))
			return;
		double[] along = new double[n];
		for (int i = 1; i < n; i++)
			along[i] = along[i - 1] + Math.hypot(points[i][0] - points[i - 1][0], points[i][1] - points[i - 1][1]);
		double[] z = new double[n];
		double reach = 3 * sigma;
		for (int i = 0; i < n; i++)
		{
			z[i] = points[i][2];
			if (Double.isNaN(points[i][2]))
				continue;
			double sum = 0, weights = 0;
			for (int j = i; j >= 0 && along[i] - along[j] <= reach; j--)
				if (!Double.isNaN(points[j][2]))
				{
					double d = (along[i] - along[j]) / sigma, w = Math.exp(-d * d / 2);
					sum += w * points[j][2];
					weights += w;
				}
			for (int j = i + 1; j < n && along[j] - along[i] <= reach; j++)
				if (!Double.isNaN(points[j][2]))
				{
					double d = (along[j] - along[i]) / sigma, w = Math.exp(-d * d / 2);
					sum += w * points[j][2];
					weights += w;
				}
			z[i] = sum / weights;
		}
		for (int i = 0; i < n; i++)
			points[i][2] = z[i];
	}

	/**
	 * Splits the segments whose sides' outer edge leaves the ground at the barriers
	 * between the segment's ends by more than off(): at the step where it's furthest
	 * off, giving the pieces the ground's heights at their ends, until none is (or it
	 * has tried FIT_ROUNDS times), with an undo step for each split and the heights.
	 *
	 * @return how many segments were split
	 */
	private int fit(BarrierSides.Ground ground, utils.undo.UndoGroup undo)
	{
		List<BarrierSides.SideRef> sides = new ArrayList<BarrierSides.SideRef>();
		// (not a hairpin's zipped sides: split on one leg only, the seam's corners
		// wouldn't be the other's; their heights, the ground's at the seam, are set,
		// and kept as they are when the others' are set again)
		List<utils.circuit.SegmentSide> zipped = new ArrayList<utils.circuit.SegmentSide>();
		for (BarrierSides.Change c : plan.changes)
			if (!c.gap && !c.exact)
				sides.add(new BarrierSides.SideRef(c.segment, c.right, true));
			else if (c.exact)
				zipped.add(c.right ? c.segment.getRight() : c.segment.getLeft());
		utils.circuit.SegmentSplitter splitter = new utils.circuit.SegmentSplitter(context);
		double off = options.off();
		int split = 0;
		for (int round = 0; round < FIT_ROUNDS; round++)
		{
			host.refresh();
			if (round > 0)
			{
				// every side's heights again: the pieces' at their ends
				int[] count = new int[1];
				undo.add(BarrierSides.sideHeights(context, sides, zipped, ground, count));
				plan.heights = count[0];
				host.refresh();
			}
			host.progress(String.format(Locale.US, "Comparing the sides' edges with the ground%s...",
				round == 0 ? "" : " again (" + split + " segment" + (split == 1 ? "" : "s") + " split so far)"));
			List<BarrierSides.Misfit> misfits = BarrierSides.misfits(context, sides, ground, off, MIN_PIECE);
			if (misfits.isEmpty())
				break;
			host.progress("Splitting " + misfits.size() + " segment" + (misfits.size() == 1 ? "" : "s") + " where a side's edge leaves the ground...");
			int before = split;
			for (BarrierSides.Misfit m : misfits)
			{
				Segment shape = m.segment;
				double t = (m.step + 1.0) / shape.nbSteps;
				Segment original = (Segment) shape.clone();
				utils.undo.NameCounters counters = new utils.undo.NameCounters();
				Segment piece = splitter.splitAtFraction(shape, t);
				if (piece == null)
					continue;
				undo.add(new utils.undo.UndoSplitSegment(context, shape, original, piece, counters));
				split++;
				// the piece's sides that follow a barrier, as the segment's do
				for (BarrierSides.SideRef r : new ArrayList<BarrierSides.SideRef>(sides))
					if (r.segment == shape)
						sides.add(new BarrierSides.SideRef(piece, r.right, true));
			}
			if (split == before)
				break;
			// the pieces as the file will have them (see split), undone with them
			undo.add(plugin.torcs.RoundTrip.normalizeStep(context));
			if (round == FIT_ROUNDS - 1)
			{
				host.refresh();
				int[] count = new int[1];
				undo.add(BarrierSides.sideHeights(context, sides, zipped, ground, count));
				plan.heights = count[0];
			}
		}
		return split;
	}

	/**
	 * CSR, experimental: the track's widths from the outline, the curbs of the kerbs,
	 * and the narrow run-offs as the sides' borders, for the segments as they are now
	 * (as asked for). Where the track's new widths move where a run-off or a kerb
	 * starts or ends (the edge further out, at a run-off's step), the segments are
	 * split there first, and those ends get their widths, so importing again finds
	 * nothing more to split.
	 *
	 * @param note gets what the run-off borders found, or why there are none
	 * @param splitEnds split where kerbs and run-offs end, the widths given
	 * @return how many segment ends got the outline's widths, sides curbs, and sides run-off borders
	 */
	private int[] surfaces(utils.undo.UndoGroup undo, String[] note, boolean splitEnds)
	{
		int widened = 0, curbed = 0, runoffBordered = 0;
		if (options.widths() && context.getVariableBorderWidth() && !outlines.isEmpty())
		{
			host.refresh();
			host.progress("Giving the track the widths of its surface's outline...");
			widened = outlineWidths(undo);
			if (splitEnds && (options.curbs() || options.runoffs()))
			{
				road = roadPlan(false, options.curbs(), options.runoffs());
				// (where along the track as the road's plan measures it, the widths just
				// given: the sides' plan was made before them)
				List<Double> cuts = road == null ? new ArrayList<Double>() : cuts(new ArrayList<Double>(), road, road.alongStart);
				if (!cuts.isEmpty() && split(cuts, road.alongStart, undo) > 0)
				{
					host.refresh();
					plan = planSides();
					int again = outlineWidths(undo);
					if (again > 0)
						widened = again;
				}
			}
		}
		if (options.curbs() && !kerbs.isEmpty())
		{
			host.refresh();
			host.progress("Giving the sides the curbs of the kerbs...");
			road = roadPlan(false, true, false);
			// one width all round (variable widths being experimental): every barrier stays
			// where it is as the curbs go in, as if locked, the sides narrower by the curbs
			utils.circuit.BarrierLock.Held all = context.getVariableBorderWidth() ? null : utils.circuit.BarrierLock.holdAll(context);
			utils.undo.UndoInterface step = road == null ? null : RoadSurface.applyCurbs(context, road);
			if (step != null)
			{
				undo.add(step);
				curbed = road.curbs.size();
				if (all != null)
				{
					utils.circuit.BarrierLock.Result kept = utils.circuit.BarrierLock.restore(context, all, null);
					undo.add(kept.step);
				}
			}
		}
		// CSR, experimental: the narrow run-offs along the road, where there's no kerb, as the sides' borders
		// (with no run-offs at all, still: a plan border left from an import before is cleared, if the user said so)
		if (options.runoffs() && (!runoffs.isEmpty() || clearStaleRunoffs) && RoadSurface.runoffBordersAllowed(context))
		{
			host.refresh();
			host.progress("Giving the sides the borders of the narrow run-offs...");
			road = roadPlan(false, options.curbs(), true);
			utils.undo.UndoInterface step = road == null ? null : RoadSurface.applyRunoffBorders(context, road, clearStaleRunoffs);
			if (step != null)
			{
				undo.add(step);
				runoffBordered = road.runoffBorders.size();
				runoffsCleared += road.runoffBordersCleared;
			}
			if (road != null && !runoffs.isEmpty())
				note[0] = (runoffBordered == 0 ? "No run-off became a border." : "") + runoffBorderStats(road);
		}
		else if (options.runoffs() && !runoffs.isEmpty())
		{
			note[0] = !context.getVariableTrackWidth()
				? "No run-off became a border: that needs CSR with the experimental variable widths preference on, and a version 4 track."
				: "No run-off became a border: the road is one width all round (no widths of its own from OpenStreetMap's outline).";
		}
		// the track drawn as it is now: what's measured next (the sides out to the
		// barriers, the zippers) goes out from the borders just given
		host.refresh();
		// CSR, experimental: the short pieces the curbs' and borders' ends taper into
		// split off now (tapered at the end of the import), every time the borders
		// are given (after a split, a border can start somewhere new), and their ends
		// given the outline's widths and borders like every other end
		if (taperDepth < TAPER_ROUNDS && context.getVariableBorderWidth() && (options.curbs() || options.runoffs()))
		{
			int split = utils.circuit.BorderTapering.split(context, host::refresh, undo);
			if (split > 0)
			{
				taperSplits += split;
				taperDepth++;
				try
				{
					int[] again = surfaces(undo, note, false);
					widened = Math.max(widened, again[0]);
					curbed = Math.max(curbed, again[1]);
					runoffBordered = Math.max(runoffBordered, again[2]);
				}
				finally
				{
					taperDepth--;
				}
			}
		}
		return new int[] { widened, curbed, runoffBordered };
	}

	/** the taper pieces split off in this import so far (surfaces) */
	private int					taperSplits;
	/** how many times surfaces is splitting taper pieces inside itself */
	private int					taperDepth;
	/** how many times the borders are given again for new taper pieces, at most */
	private static final int	TAPER_ROUNDS	= 3;

	/**
	 * Gives the track the widths of its surface's outline where the outline gives
	 * them (Track widths from the outline asked for, CSR's variable widths), at every
	 * segment end as the segments are now.
	 *
	 * @return how many segment ends the outline gave widths, 0 when it gave none or
	 *         isn't asked for
	 */
	private int outlineWidths(utils.undo.UndoGroup undo)
	{
		if (!options.widths() || !context.getVariableBorderWidth() || outlines.isEmpty())
			return 0;
		RoadSurface.Plan widths = roadPlan(true, false, false);
		utils.undo.UndoInterface step = widths == null ? null : RoadSurface.applyWidths(context, widths);
		if (step == null)
			return 0;
		undo.add(step);
		host.refresh();
		return widths.outlined;
	}

	/** whether applying's undo step is in the undo list: once it is, Undo takes it back */
	private boolean	stepAdded;

	/**
	 * Applies the plan as one undo step, then says what it did (Host.report). When it
	 * fails partway (an exception), what it did so far is undone and it says so
	 * (Host.failed): the steps it made, then the segments, pits and cameras as they
	 * were before it (also what the step it was making when it failed had changed),
	 * so the track is as it was, and the plan is the one it had, to apply again.
	 * Failing after its step was added, its changes stay: Undo takes them back.
	 *
	 * @param withHeights with side heights from the ground's heights along the
	 *            barriers (heights: downloaded first, HeightsJob)
	 * @return whether it's done (and the dialog can close)
	 */
	public boolean apply(boolean withHeights)
	{
		utils.undo.UndoGroup undo = new utils.undo.UndoGroup();
		BarrierSides.Plan planBefore = plan;
		RoadSurface.Plan roadBefore = road;
		// every segment's values (the same segments), the pits and the cameras
		utils.undo.UndoPitGeneration before = new utils.undo.UndoPitGeneration(context, host::refresh);
		stepAdded = false;
		// (what Check found after each stage: back to here when what it does is undone)
		int stagesMark = stages != null ? stages.mark() : 0;
		utils.Reports.Found stagesFound = stages != null ? stages.last() : null;
		try
		{
			return applying(withHeights, undo);
		}
		catch (RuntimeException e)
		{
			e.printStackTrace();
			String after;
			if (stepAdded)
				after = "Its changes are made: Undo takes them back.";
			else
			{
				RuntimeException failed = null;
				try
				{
					undo.undo();
				}
				catch (RuntimeException again)
				{
					again.printStackTrace();
					failed = again;
				}
				try
				{
					before.undo();
				}
				catch (RuntimeException again)
				{
					again.printStackTrace();
					failed = again;
				}
				after = failed == null ? "What it had done is undone: the track is as it was."
					: "Undoing what it had done failed too (" + failed + "): the track may be partly changed, check it before saving.";
				plan = planBefore;
				road = roadBefore;
				if (stages != null)
					stages.back(stagesMark, stagesFound);
			}
			host.refresh();
			host.progress("Failed: " + e);
			host.failed("Applying the barriers failed: " + e + "\n" + after);
			return stepAdded;
		}
	}

	/**
	 * Applies the plan, with side heights from the ground's heights along the barriers
	 * when withHeights, its undo steps added to undo.
	 *
	 * @return whether it's done (and the dialog can close)
	 */
	private boolean applying(boolean withHeights, utils.undo.UndoGroup undo)
	{
		unfinished.clear();
		applied = null;
		// (the stages' time from Apply: not the wait for it)
		if (stages != null)
			stages.clock();
		// the pits deleted first, when asked: the sides matched again then, the pit side's too
		pitsDeleted = false;
		if (options.deletePits())
		{
			utils.undo.UndoInterface step = host.deletePits();
			if (step != null)
			{
				undo.add(step);
				pitsDeleted = true;
				done("the pits deleted");
				host.refresh();
				host.progress("Matching the sides to the barriers again, the pits deleted...");
				plan = planSides();
			}
		}
		// the track as the file has it (just built from OpenStreetMap, its arcs and
		// radii aren't yet the floats saving keeps): measured as importing again after
		// it's saved would measure it, so that import finds what this one did. Part of
		// the step, undone last; when nothing else changes it stays, as saving would do
		utils.undo.UndoInterface rounded = plugin.torcs.RoundTrip.normalizeStep(context);
		undo.add(rounded);
		if (rounded != null)
			done("the track's values rounded as saving rounds them");
		host.refresh();
		count();
		// the locked barriers stay where they are as the road and its curbs change
		utils.circuit.BarrierLock.Held held = utils.circuit.BarrierLock.hold(context);
		List<Double> cuts = cuts();
		if (!cuts.isEmpty())
			host.progress("Splitting " + cuts.size() + " segment" + (cuts.size() == 1 ? "" : "s") + " where barriers or kerbs end...");
		int splits = cuts.isEmpty() ? 0 : split(cuts, undo);
		if (splits > 0)
		{
			done(count(splits, "segment", "segments") + " split where barriers or kerbs end");
			// the sides again, for the segments as they are now
			host.refresh();
			count();
			host.progress("Matching the sides to the barriers again, for the segments as they are now...");
			plan = planSides();
			// once more where the sides matched again still need segment ends (a long
			// side's barrier curving in towards the track: BarrierSides.bulges)
			List<Double> again = options.ends() && options.positions() ? cuts(plan) : new ArrayList<Double>();
			int more = again.isEmpty() ? 0 : split(again, undo);
			if (more > 0)
			{
				splits += more;
				done(count(more, "more segment", "more segments") + " split where the sides matched again need ends");
				host.refresh();
				plan = planSides();
			}
		}
		// CSR, experimental: the track's widths from the outline, then the curbs from
		// the kerbs on the road as it is then, then the barriers beyond them
		String[] runoffNoteOut = { null };
		taperSplits = 0;
		int[] roadDone = surfaces(undo, runoffNoteOut, true);
		int widened = roadDone[0], curbed = roadDone[1], runoffBordered = roadDone[2];
		// what the run-off borders found, or why there are none (for the summary)
		String runoffNote = runoffNoteOut[0];
		if (widened + curbed + runoffBordered + taperSplits > 0)
		{
			done("the road's widths (" + count(widened, "segment", "segments") + "), curbs (" + curbed + ") and run-off borders (" + runoffBordered
				+ ")" + (taperSplits > 0 ? ", " + count(taperSplits, "segment", "segments") + " split for their tapers" : ""));
			utils.circuit.BarrierLock.Result kept = utils.circuit.BarrierLock.restore(context, held, null);
			undo.add(kept.step);
			// the barriers again, out from the road and curbs as they are now
			host.refresh();
			count();
			host.progress("Matching the sides to the barriers again, for the road as it is now...");
			plan = planSides();
			// the ends that plan asks for (out from the borders the road has now, a
			// barrier can need one the plan before them didn't: a long side's barrier
			// curving in), split now, their ends given their widths and curbs too, till
			// the sides on the pieces need no more (how many pieces a curving barrier
			// needs is worked out from the side before it's split)
			boolean allRounds = true;
			for (int round = 0; round < SPLIT_ROUNDS; round++)
			{
				List<Double> again = options.ends() && options.positions() ? cuts(plan) : new ArrayList<Double>();
				int more = again.isEmpty() ? 0 : split(again, undo);
				if (more == 0)
				{
					allRounds = false;
					break;
				}
				splits += more;
				done(count(more, "more segment", "more segments") + " split where the sides matched again need ends, their road given its widths and curbs");
				host.refresh();
				int[] road = surfaces(undo, runoffNoteOut, false);
				widened = Math.max(widened, road[0]);
				curbed = Math.max(curbed, road[1]);
				runoffBordered = Math.max(runoffBordered, road[2]);
				runoffNote = runoffNoteOut[0];
				plan = planSides();
			}
			// (the sides matched again after the last round may ask for more)
			List<Double> left = allRounds && options.ends() && options.positions() ? cuts(plan) : new ArrayList<Double>();
			if (!left.isEmpty())
				unfinished.add(count(left.size(), "segment end", "segment ends") + " the sides matched to the barriers ask for weren't made after "
					+ SPLIT_ROUNDS + " rounds of splitting: at " + places(left));
		}
		// CSR, experimental: the hairpins' zippers: segments split where they need
		// segment ends, the sides matched again, until they need none, then their sides
		// given the zippers' widths
		int zipped = 0, zips = 0, zipSplits = 0, zipJoins = 0;
		utils.circuit.Zipper.Result finished = null;
		// the sides the zippers gave their widths (for untangle: pulled in last)
		java.util.Set<String> zippedSides = new java.util.HashSet<String>();
		if (context.getVariableBorderWidth() && options.positions())
		{
			utils.circuit.Zipper.Result zip = null;
			for (int round = 0; round < ZIP_ROUNDS; round++)
			{
				host.progress("Working out the sides inside the hairpins...");
				zip = utils.circuit.Zipper.zip(context, plan, zipperLines(), zip, round == ZIP_ROUNDS - 1);
				// (what they did, for finding out why a hairpin zips as it does: run with
				// -Dtrackeditor.zipperTrace=file, each round's added to the file)
				utils.circuit.Zipper.traceTo(System.getProperty("trackeditor.zipperTrace"), "Round " + (round + 1), zip);
				// the ends the sides matched again ask for too (as the track's sides are
				// now, split for the zippers: a long side's barrier curving away), so the
				// plan the sides get has every end it asks for, as importing again would
				List<Double> planCuts = options.ends() ? cuts(plan, zip) : new ArrayList<Double>();
				// (the last time round: as they are, the zippers that need more cuts left out)
				if (zip.cuts.isEmpty() && zip.joins.isEmpty() && planCuts.isEmpty() || round == ZIP_ROUNDS - 1)
				{
					if (!planCuts.isEmpty())
						unfinished.add(count(planCuts.size(), "segment end", "segment ends") + " the sides matched to the barriers ask for weren't made after "
							+ ZIP_ROUNDS + " rounds of splitting for the zippers: at " + places(planCuts));
					if (!zip.joins.isEmpty())
						unfinished.add(count(zip.joins.size(), "segment end", "segment ends") + " the zippers needed taken out weren't, after " + ZIP_ROUNDS
							+ " rounds: at " + places(zip.joins));
					break;
				}
				host.progress("Splitting segments inside " + zip.regions.size() + " hairpin" + (zip.regions.size() == 1 ? "" : "s") + "...");
				// the ends the seams don't have, by the segment after each (the splits move
				// where along the track the plan has them a little)
				List<utils.circuit.Segment> joinBefore = segmentsAfter(zip.joins, plan.alongStart);
				int split = split(mergedCuts(exactCuts(zip.cuts, plan.alongStart), planCuts), undo);
				zipSplits += split;
				// each joined to the one after (an end moved: a cut where it goes, and this
				// where it was)
				int joined = joinAt(joinBefore, undo);
				zipJoins += joined;
				if (split + joined == 0)
					break;
				host.refresh();
				// the new segment ends their widths, curbs and run-off borders too (split,
				// they're between their neighbours'), as importing again would give them
				int[] again = surfaces(undo, runoffNoteOut, false);
				if (again[0] > 0)
					widened = again[0];
				curbed = Math.max(curbed, again[1]);
				runoffBordered = Math.max(runoffBordered, again[2]);
				runoffNote = runoffNoteOut[0];
				plan = planSides();
			}
			if (zip != null)
			{
				// the zippers that need no more cuts (the others' sides as matched)
				zipped = utils.circuit.Zipper.apply(context, plan, zip);
				zippedSides.addAll(zip.zipped);
				zips = zip.ready;
				finished = zip;
				for (double[] f : zip.failed)
					unfinished.add("the hairpin " + hand(f[0]) + " " + stretch(f[1], f[2])
						+ " isn't zipped: no zipper fits it, or it still needed segments split after " + ZIP_ROUNDS
						+ " rounds; its sides are as matched to the barriers, and may overlap");
				if (zip.noBarriers)
					unfinished.add("no side of the track follows a barrier, so no hairpin's sides are zipped; barriers need to be added (draw them in the 2D view"
						+ " with OpenStreetMap's barriers, then import the features again)");
				for (double[] f : zip.tooLong)
					unfinished.add("the sides " + hand(f[0]) + " " + stretch(f[1], f[2]) + " aren't zipped: two parts of the track run beside each other there for "
						+ String.format(Locale.US, "%.0f m", f[2] - f[1]) + " with no barrier between them, too long to be a hairpin (more than "
						+ String.format(Locale.US, "%.0f m", utils.circuit.Zipper.TOO_LONG) + "); barriers need to be added between them (draw them in the 2D view with OpenStreetMap's"
						+ " barriers, then import the features again); its sides are as matched to the barriers, and may overlap");
				for (double[] r : zip.needingCuts())
					unfinished.add("the zipper " + hand(r[0]) + " " + stretch(r[1], r[2]) + " is left out: it still needed segments split after "
						+ ZIP_ROUNDS + " rounds; its sides are as matched to the barriers, and may overlap");
			}
			if (zipSplits + zipJoins + zipped > 0)
			{
				done("the hairpins zipped (" + count(zips, "zipper", "zippers") + ", " + count(zipSplits, "segment", "segments") + " split and "
					+ zipJoins + " joined for them)");
				// counted apart from the barriers: the track's shapes worked out for Check, which
				// adding the barriers doesn't read (it sets the sides' values from the plan)
				if (stages != null)
				{
					host.refresh();
					count();
				}
			}
		}
		// one width all round: the segments split where the barriers brought in by tight
		// turns are blended back out to (TightTurnBlend), the sides matched again
		int blendSplits = 0;
		for (int round = 0; round < SPLIT_ROUNDS; round++)
		{
			List<Double> ends = utils.circuit.TightTurnBlend.cuts(context, options.positions() ? plan : null, options.tightTurnBlend(), plan.alongStart);
			int more = ends.isEmpty() ? 0 : split(ends, undo);
			if (more == 0)
				break;
			blendSplits += more;
			host.refresh();
			// (the pieces' curbs too)
			int[] again = surfaces(undo, runoffNoteOut, false);
			curbed = Math.max(curbed, again[1]);
			host.refresh();
			plan = planSides();
		}
		if (blendSplits > 0)
			done(count(blendSplits, "segment", "segments") + " split where barriers brought in by tight turns are blended out");
		if (!plan.changes.isEmpty())
		{
			host.progress("Adding the barriers to " + plan.changes.size() + " segment side" + (plan.changes.size() == 1 ? "" : "s") + "...");
			// only the barriers' types: the sides keep their widths
			plan.typesOnly = !options.positions();
			undo.add(BarrierSides.apply(context, plan));
			done("the barriers added to " + count(plan.changes.size(), "segment side", "segment sides"));
		}
		// the walls an import before put in the borders (at a distance out), gone: made again below where they still are
		int stepsBefore = undo.size();
		if (!plan.changes.isEmpty() && options.positions() && context.getVariableBorderWidth())
			clearImportedWalls(undo);
		else if (!plan.changes.isEmpty() && options.positions())
			clearWallBorders(undo, plan);
		if (undo.size() > stepsBefore)
			done("the walls an import before put in the borders taken out");
		// barriers in front of another: in the border, the side on to the barrier beyond
		combinedMade = 0;
		combinedCarried = 0;
		if (!plan.changes.isEmpty() && options.positions() && (!combinedBins[0].isEmpty() || !combinedBins[1].isEmpty()))
		{
			host.refresh();
			count();
			combinedMade = combinedWalls(undo, plan);
			if (combinedMade > 0)
				done(count(combinedMade, "barrier", "barriers") + " in front of another built in the border");
		}
		// two parts of the track's sides that end on one barrier, or on barriers close
		// together, kept apart: trackgen's terrain goes round their edges as one outline
		int[] untangled = new int[2];
		if (!plan.changes.isEmpty() && options.positions())
		{
			host.refresh();
			count();
			host.progress("Keeping the sides of two parts of the track apart for trackgen's terrain...");
			utils.undo.UndoInterface step = BarrierSides.untangle(context, untangled, zippedSides);
			if (step != null)
				undo.add(step);
			if (step != null && untangled[0] > 0)
				done(count(untangled[0], "side", "sides") + String.format(Locale.US, " pulled in up to %.2f m, kept apart from another part of the track",
					untangled[1] / 100.0));
		}
		// one width all round: the barriers brought in by tight turns blended back out
		int[] blended = new int[1];
		if (!context.getVariableBorderWidth() && options.tightTurnBlend() > 0)
		{
			host.refresh();
			count();
			utils.undo.UndoInterface step = utils.circuit.TightTurnBlend.apply(context, options.tightTurnBlend(), blended);
			if (step != null)
			{
				undo.add(step);
				done(count(blended[0], "side", "sides") + " blended out from the barriers brought in by tight turns");
			}
		}
		// the sides with no barrier meeting a side with none at one corner, not
		// stepping to their own width there (a crack once they have the ground's heights)
		int[] gapsJoined = new int[1];
		if (!plan.changes.isEmpty() && options.positions() && context.getVariableBorderWidth())
		{
			host.refresh();
			count();
			undo.add(BarrierSides.joinGaps(context, plan, gapsJoined));
			if (gapsJoined[0] > 0)
				done(count(gapsJoined[0], "corner", "corners") + " of sides with no barrier joined");
		}
		int fitted = 0;
		if (withHeights && options.positions() && heights != null && !plan.changes.isEmpty())
		{
			// the sides built first: their outer corners are on the barriers then
			host.refresh();
			count();
			host.progress("Giving the sides the ground's heights at the barriers...");
			BarrierSides.Ground ground = ground();
			undo.add(BarrierSides.sideHeights(context, plan, ground));
			done("the sides given the ground's heights at the barriers");
			// (the side ends at walls put at the road's level: what the side heights
			// asked for; the splits after also ask along the sides between their ends)
			wallEnds = wallsLevelled.size();
			wallEndsBy = wallsLevelledBy;
			retainingEnds = retainingLevelled.size();
			retainingEndsBy = retainingLevelledBy;
			if (options.fit())
				fitted = fit(ground, undo);
			if (fitted > 0)
				done(count(fitted, "segment", "segments") + " split where a side's edge was off the ground");
		}
		// the sides' corners where they meet at one height (no vertical holes): each side
		// builds its corners from its own segment's edge, and the track climbs across a
		// corner (a zipper's shared corners, and corners partway along another's edge)
		int levelled = 0;
		// (the joins whose sides were given one slope, so the last step doesn't count them again)
		java.util.Set<utils.circuit.SegmentSide> joins = BarrierSides.joinSet();
		if (!plan.changes.isEmpty() && context.getVariableBorderWidth())
		{
			host.refresh();
			count();
			int[] count = new int[1];
			undo.add(BarrierSides.levelSharedCorners(context, count, joins));
			levelled = count[0];
			if (levelled > 0)
				done(count(levelled, "shared corner", "shared corners") + " given one height");
		}
		// the sides' surfaces, from the ground they're on with their widths as they are now
		int surfaced = 0, stripped = 0;
		if (options.surfaces() && (!grounds.isEmpty() || !runoffs.isEmpty()))
		{
			host.refresh();
			count();
			host.progress("Giving the sides the surfaces of the ground beside the track...");
			// CSR, experimental: the surfaces across each side, as strips (SideStrip)
			List<RoadSurface.SideSurface> sides = context.getVariableBorderWidth() ? RoadSurface.sideStrips(context, grounds())
				: RoadSurface.sideSurfaces(context, grounds());
			utils.undo.UndoInterface step = RoadSurface.applySideSurfaces(context, sides);
			if (step != null)
			{
				undo.add(step);
				surfaced = sides.size();
				for (RoadSurface.SideSurface side : sides)
					if (side.strips != null && !side.strips.isEmpty())
						stripped++;
				if (surfaced > 0)
					done(count(surfaced, "side", "sides") + " given the ground's surfaces");
			}
		}
		// CSR, experimental: a curb's or a plan border's end next to a side with none
		// tapers into it, so the side's edge doesn't drop there (a vertical gap)
		int[] tapered = { 0, 0 };
		if (context.getVariableBorderWidth() && (options.curbs() || options.runoffs()))
		{
			host.refresh();
			count();
			host.progress("Tapering the curbs' and borders' ends...");
			tapered = utils.circuit.BorderTapering.apply(context, host::refresh, undo);
			if (tapered[0] + tapered[1] > 0)
				done("the curbs' and borders' ends tapered (" + count(tapered[0], "segment", "segments") + " split for them)");
			tapered[0] += taperSplits;
			taperSplits = 0;
		}
		// CSR, experimental: no side past its curve's centre (the game would fold it over)
		int[] capped = { 0 };
		if (context.getVariableBorderWidth())
			undo.add(RoadSurface.capSidesAtCentres(context, capped));
		if (capped[0] > 0)
			done(count(capped[0], "side", "sides") + " stopped at their curves' centers");
		// CSR, experimental: one height along each kerb's curbs, so they meet
		int[] curbsLevelled = { 0 };
		if (context.getVariableBorderWidth())
			undo.add(RoadSurface.levelCurbHeights(context, curbsLevelled));
		if (curbsLevelled[0] > 0)
			done(count(curbsLevelled[0], "kerb's curbs", "kerbs' curbs") + " given one height");
		// no start width or height where a border or its curb carries on from the segment before
		int[] tidied = { 0 };
		undo.add(RoadSurface.tidyStarts(context, tidied));
		if (tidied[0] > 0)
			done(count(tidied[0], "start width or height", "start widths and heights") + " left out");
		// CSR, experimental: the sides meet across every join as one slope again, after the
		// curbs' and borders' ends were tapered and the sides capped at their curves' centers
		if (!plan.changes.isEmpty() && context.getVariableBorderWidth())
		{
			host.refresh();
			count();
			int[] joined = new int[1];
			undo.add(BarrierSides.joinSideSlopes(context, joined, joins));
			levelled += joined[0];
			if (joined[0] > 0)
				done(count(joined[0], "join", "joins") + " of sides given one slope");
		}
		// the paved run-offs don't give the sides a surface (they only split segments)
		// the marshal posts, as objects
		int marshals = 0;
		if (options.marshal() && context.hasGraphicObjects() && !marshalPosts.isEmpty())
		{
			List<double[]> xy = new ArrayList<double[]>();
			List<String> labels = new ArrayList<String>();
			for (Barriers.MarshalPost p : marshalPosts)
			{
				xy.add(frame.xy(p.lat, p.lon));
				labels.add(p.label);
			}
			utils.undo.UndoInterface step = utils.circuit.MarshalPosts.place(context, xy, labels);
			if (step != null)
			{
				undo.add(step);
				marshals = xy.size();
				done(count(marshals, "marshal post", "marshal posts") + " placed");
			}
		}
		if (undo.size() == (rounded == null ? 0 : 1))
		{
			flawedZippers(finished);
			host.progress("Done: nothing to change.");
			host.report("Done: nothing to change. The sides already follow the barriers as planned.", withHeights);
			return false;
		}
		int allSplits = splits + blendSplits + fitted + tapered[0];
		// (made again from the download and the dialog's settings, kept in the project)
		utils.undo.Undo.addReproducible(undo, "adding the barriers from OpenStreetMap" + (allSplits > 0 ? " and splitting " + allSplits + " segment" + (allSplits == 1 ? "" : "s") : ""));
		stepAdded = true;
		host.modified();
		host.progress("Drawing the track...");
		host.refresh();
		int zipsFlawed = flawedZippers(finished);
		host.progress("Done: the barriers are added.");
		int follow = plan.matched[0] + plan.matched[1], gaps = plan.gaps[0] + plan.gaps[1];
		// what it did, in figures (the report's, with the track's and Check's)
		applied = new utils.Reports.Figures().add("fitted again", fittedAgain ? "yes" : "no").add("pits deleted", pitsDeleted ? "yes" : "no")
			.add("segments split", splits).add("segments split off the ground", fitted).add("segments split for tapers", tapered[0])
			.add("segment ends with the outline's widths", widened).add("sides with curbs", curbed).add("sides with run-off borders", runoffBordered)
			.add("zippers", zips).add("zippers with sides overlapping or holes", zipsFlawed).add("zipped sides", zipped).add("segments split for zippers", zipSplits).add("segments joined for zippers", zipJoins)
			.add("sides following a barrier", follow).add("sides with no barrier", gaps).add("sides short of their curve's center", plan.shortOfCenter)
			.add("sides blended beside tight turns", blended[0]).add("segments split for blending", blendSplits)
			.add("sides with barriers in front of another", combinedMade).add("sides kept apart", untangled[0]).add("corners of sides joined", gapsJoined[0])
			.add("side heights from the ground", withHeights && heights != null ? plan.heights : 0).add("corners given one height", levelled)
			.add("sides with surfaces", surfaced).add("sides with strips", stripped).add("sides tapered", tapered[1])
			.add("sides stopped at their curve's center", capped[0]).add("kerbs' curbs given one height", curbsLevelled[0])
			.add("start widths and heights left out", tidied[0]).add("marshal posts", marshals);
		// one result a line
		List<String> results = new ArrayList<String>();
		results.add(follow + " segment side" + (follow == 1 ? " follows" : "s follow") + " a barrier now.");
		if (gaps > 0)
			results.add(gaps + " segment side" + (gaps == 1 ? " has" : "s have") + " no barrier.");
		if (plan.shortOfCenter > 0 && !plan.typesOnly)
			results.add(plan.shortOfCenter + " segment side" + (plan.shortOfCenter == 1 ? " stops" : "s stop")
				+ " short of the center of the curve it's the inside of: out to its barrier the game would fold it over"
				+ " (with one width all round the hairpins aren't zipped).");
		if (blended[0] > 0)
			results.add(blended[0] + " segment side" + (blended[0] == 1 ? "" : "s") + " beside tight turns blended out from the barrier brought in there, over "
				+ number(options.tightTurnBlend()) + " m each side" + (blendSplits > 0 ? " (" + count(blendSplits, "segment", "segments") + " split for it)." : "."));
		if (splits > 0)
			results.add(splits + " segment" + (splits == 1 ? " was" : "s were") + " split where barriers or kerbs end.");
		if (widened > 0)
			results.add(widened + " segment end" + (widened == 1 ? " has" : "s have") + " the track widths of its surface's outline.");
		if (zips > 0)
			results.add(zipped + " segment side" + (zipped == 1 ? " is" : "s are") + " zipped in " + zips + " corner" + (zips == 1 ? "" : "s")
				+ " where the sides would overlap: they end where they meet, every corner shared" + zipEdits(zipSplits, zipJoins)
				+ "." + (zipsFlawed == 0 ? "" : " In " + zipsFlawed + " of them some sides still overlap or leave a hole (listed under what was left unfinished)."));
		if (combinedMade > 0)
			results.add(context.getVariableBorderWidth()
				? combinedMade + " segment side" + (combinedMade == 1 ? " has" : "s have") + " the barriers in front of another in the border, the side on to the one behind"
					+ (combinedCarried > 0 ? "; " + combinedCarried + " beside them " + (combinedCarried == 1 ? "has its" : "have their") + " border carried on from theirs, narrowing to " + (combinedCarried == 1 ? "its" : "their") + " own" : "") + "."
				: combinedMade + " segment side" + (combinedMade == 1 ? "'s border is the wall" : "s' borders are the walls") + " at the road's edge, the side on to the barrier behind.");
		if (untangled[0] > 0)
			results.add(String.format(Locale.US, "%d side%s pulled in up to %.2f m: %s outer edge came within %.1f m of another part of the track's,"
				+ " which trackgen's terrain can't go between.", untangled[0], untangled[0] == 1 ? " was" : "s were", untangled[1] / 100.0,
				untangled[0] == 1 ? "its" : "their", BarrierSides.EDGE_GAP));
		if (wallEnds > 0)
			results.add(String.format(Locale.US, "%d side corner%s at walls near the road %s at its level (the ground there was up to %.2f m off it).",
				wallEnds, wallEnds == 1 ? "" : "s", wallEnds == 1 ? "is" : "are", wallEndsBy));
		if (retainingEnds > 0)
			results.add(String.format(Locale.US, "%d side corner%s at retaining walls %s at the road's level: the ground on a wall's line was up to %.2f m off it, "
				+ "toward its other side's (OpenStreetMap draws a retaining wall with its low side on its right).", retainingEnds, retainingEnds == 1 ? "" : "s",
				retainingEnds == 1 ? "is" : "are", retainingEndsBy));
		if (levelled > 0)
			results.add(levelled + " corner" + (levelled == 1 ? " where sides meet was" : "s where sides meet were") + " given one height, so there's no vertical hole there.");
		if (marshals > 0)
			results.add(marshals + " marshal post" + (marshals == 1 ? " is an object" : "s are objects") + " of the type \"" + utils.circuit.MarshalPosts.TYPE + "\".");
		if (surfaced > 0)
			results.add(surfaced + " segment side" + (surfaced == 1 ? " has the surface of the ground it's on" : "s have the surfaces of the ground they're on")
				+ (stripped > 0 ? ", " + stripped + " with strips of other surfaces across " + (stripped == 1 ? "it." : "them.") : "."));
		if (curbed > 0)
			results.add(curbed + " segment side" + (curbed == 1 ? " has a curb" : "s have curbs") + " from the kerbs.");
		if (tapered[1] > 0)
			results.add(tapered[1] + " segment side" + (tapered[1] == 1 ? " tapers" : "s taper") + " a curb's or a border's end into a side with none"
				+ (tapered[0] > 0 ? " (" + tapered[0] + " split off for it)" : "") + ".");
		if (runoffBordered > 0)
			results.add(runoffBordered + " segment side" + (runoffBordered == 1 ? "'s border is" : "s' borders are") + " a narrow run-off.");
		if (runoffsCleared > 0)
			results.add(runoffsCleared + " segment side" + (runoffsCleared == 1 ? "'s plan border was" : "s' plan borders were")
				+ " cleared, with no run-off beside " + (runoffsCleared == 1 ? "it" : "them") + " (a curb inside one kept as its border).");
		if (runoffNote != null && !runoffNote.trim().isEmpty())
			results.add(runoffNote.trim());
		if (withHeights && heights != null)
		{
			results.add(plan.heights + " side height" + (plan.heights == 1 ? " is" : "s are") + " the ground's at the barriers (" + heights.source + ").");
			if (groundPoints > 0)
				results.add(String.format(Locale.US, "The ground's heights were moved %+.2f m to the road's (the middle difference at %d points around the lap).",
					groundOffset, groundPoints));
			if (groundStructures > 0)
				results.add(groundStructures + " dip" + (groundStructures == 1 ? "" : "s") + " in the ground's heights along the barriers over tunnels and on bridges "
					+ (groundStructures == 1 ? "was" : "were") + " filled.");
		}
		if (fitted > 0)
			results.add(fitted + " segment" + (fitted == 1 ? " was" : "s were") + " split where a side's edge was more than "
				+ String.format(Locale.US, "%.2f", options.off()).replaceFirst("0$", "") + " m off the ground.");
		if (pitsDeleted)
			results.add(0, "The pits were deleted first: the pit side was imported as any other. Make them again with Pits from OpenStreetMap.");
		StringBuilder message = new StringBuilder("Done: the barriers are added.\n");
		for (String r : results)
			message.append("\n\u2022 ").append(r);
		host.report(message.toString(), withHeights);
		return true;
	}

	/**
	 * Every value the last Apply used, as a command file's section ("[osm features
	 * import]", SECTION): what a command-line import needs to run it again, the same
	 * way. The game, the data it read (the download kept in the track's source folder,
	 * the ground's heights kept there), every option the dialog shows for the track
	 * (the numbers as they were used; CSR's experimental ones only when it's
	 * experimental), the source the side heights were asked of by its id
	 * (ElevationSource.find), the answer about the plan borders with no run-off beside
	 * them (asked at Apply), and whether the track was fitted again.
	 *
	 * @param section gets the section's values and comments, after its name
	 * @param view the options as the dialog shows them (an option it doesn't show for
	 *            the track has no line)
	 * @param withHeights whether the sides' heights are the ground's at the barriers
	 */
	public void section(CommandFile.Section section, View view, boolean withHeights)
	{
		section.comment("the values this import used: a command-line import runs it again with them");
		// (as the command line's check names it: torcs, sd or csr)
		section.line("game", context.getGameType() == utils.GameType.SPEED_DREAMS ? "sd"
			: context.getGameType().getShortName().toLowerCase(Locale.ROOT));
		section.line("csr experimental", context.getCsrExperimental() ? "yes" : "no");
		section.line("barriers", utils.SourceFolder.NAME + "/" + SAVED);
		String osm = featuresJson != null ? utils.geo.Raceways.osmTimestamp(featuresJson) : null;
		if (osm != null)
			section.comment("OpenStreetMap's data as of " + osm);
		section.control("barriers within", "distanceField", number(Properties.getInstance().getBarrierDistance()));
		section.comment("m out from the border's edge");
		section.control("walls", "wallsCheck", yes(options.walls()));
		// the options the dialog doesn't show for the track (CSR's experimental ones
		// when it isn't experimental, no barrier where there's none in TORCS, the
		// marshal posts with no objects, the pits' with none): no line, as the import
		// doesn't use them
		if (view.shown("guardRailFenceCheck"))
			section.control("guard rail fences", "guardRailFenceCheck", yes(options.guardRailFence()));
		else
			section.hidden("guardRailFenceCheck");
		if (view.shown("combineCheck"))
		{
			section.control("in front of another", "combineCheck", yes(options.combine()));
			section.control("in front within", "innerGapField", number(options.innerGap()));
			section.comment("m: a barrier with another no more than that far behind it is built in the border, the side on to the one behind");
		}
		else
			section.hidden("combineCheck", "innerGapField");
		if (view.shown("wallLevelCheck"))
		{
			section.control("walls at the road's level", "wallLevelCheck", yes(options.wallLevel()));
			section.control("road's level within", "wallNearField", number(options.wallNear()));
			section.control("road's level off", "wallOffField", number(options.wallOff()));
			section.comment("walls within that many m of the road stand at its level, unless the ground there is more than that many m above or below it");
		}
		else
			section.hidden("wallLevelCheck", "wallNearField", "wallOffField");
		section.control("fences", "fencesCheck", yes(options.fences()));
		if (view.shown("gapsCheck"))
		{
			section.control("gaps", "gapsCheck", yes(options.gaps()));
			section.comment("yes: " + view.label("gapsCheck"));
		}
		else
			section.hidden("gapsCheck");
		section.control("side widths", "positionsCheck", yes(options.positions()));
		if (view.shown("tightBlendField"))
		{
			section.control("tight turn blend", "tightBlendField", number(options.tightTurnBlend()));
			section.comment(utils.OsmTrackImport.TIGHT_TURN_BLEND_COMMENT);
		}
		else
			section.hidden("tightBlendField");
		if (view.shown("endsCheck"))
			section.control("segment ends at barriers", "endsCheck", yes(options.ends()));
		else
			section.hidden("endsCheck");
		if (view.shown("heightsCheck"))
		{
			section.control("side heights", "heightsCheck", yes(options.heights()));
			boolean ground = withHeights && heights != null && heightsFrom != null;
			section.line("side heights source", ground ? heightsFrom.id : "none");
			if (ground)
				section.comment(heightsFrom.name + ", chosen as " + (heightsWhy != null ? heightsWhy : "not known"));
			File heightsAt = heightsFile();
			section.line("ground heights", ground && heightsAt != null && heightsAt.isFile() ? utils.SourceFolder.NAME + "/" + BarrierHeights.SAVED : "none");
			section.comment("the ground's heights along the barriers and under the road, kept: the ones a command-line import has before it asks for more");
			section.control("split off the ground", "fitCheck", yes(options.fit()));
			section.control("off the ground", "offField", number(options.off()));
			section.comment("m: a segment is split where a side's edge is more than that off the ground");
		}
		else
			section.hidden("heightsCheck", "fitCheck", "offField");
		if (view.shown("widthsCheck"))
			section.control("track widths", "widthsCheck", yes(options.widths()));
		else
			section.hidden("widthsCheck");
		section.control("curbs", "curbsCheck", yes(options.curbs()));
		section.control("side surfaces", "surfacesCheck", yes(options.surfaces()));
		if (view.shown("runoffsCheck"))
		{
			section.control("run-offs", "runoffsCheck", yes(options.runoffs()));
			section.line("clear stale run-off borders", clearStaleRunoffs ? "yes" : "no");
			section.comment("the plan borders with no run-off beside them: " + (staleRunoffs < 0 ? "not looked for, so none cleared"
				: staleRunoffs == 0 ? "none at Apply" : staleRunoffs + " at Apply, and this the answer when asked"));
		}
		else
			section.hidden("runoffsCheck");
		if (view.shown("marshalCheck"))
			section.control("marshal posts", "marshalCheck", yes(options.marshal()));
		else
			section.hidden("marshalCheck");
		section.control("buildings", "buildingsCheck", yes(options.buildings()));
		section.control("trees", "treesCheck", yes(options.trees()));
		section.control("tree spacing", "forestField", number(options.forestSpacing()));
		section.comment("m between the trees in woods");
		if (view.shown("zippedCombo"))
		{
			section.control("zipped corners", "zippedCombo", options.zippedCorners().name().toLowerCase(Locale.ROOT).replace('_', ' '));
			section.control("zipped tolerance", "zippedTolField", number(options.zippedTolerance()));
			section.comment("how the corners whose sides are zipped are fitted when the track is fitted again, their edges within that many m of the data's");
		}
		else
			section.hidden("zippedCombo", "zippedTolField");
		section.line("fit again", fittedAgain ? "yes" : "no");
		section.comment("yes: the track was fitted again from its import, its segments ending where the barriers end (just after the import"
			+ (view.shown("refitButton") ? ", or Fit again)" : ")"));
		if (view.shown("deletePitsCheck"))
			section.control("delete pits", "deletePitsCheck", yes(options.deletePits()));
		else
			section.hidden("deletePitsCheck");
	}

	/** Notes what Check finds on the track before the import first changes it (fitted again, or Apply), for the report. */
	public void checkBefore()
	{
		if (checkedBefore == null)
		{
			checkedBefore = host.during("Checking the track as it is before the import...", () -> utils.Reports.found(context));
			stages = new utils.Reports.Stages(checkedBefore);
		}
	}

	/**
	 * Notes a stage of the import that changed the track, for the report's counts after
	 * each stage (Reports.Stages): counted at the next count.
	 *
	 * @param what what it did
	 */
	private void done(String what)
	{
		if (stages != null)
			stages.done(what);
	}

	/**
	 * Has Check count the stages done since the last count, if any, for the report
	 * (Reports.Stages). Only where the track's shapes have just been worked out
	 * (host.refresh), as the import works them out anyway: counting changes nothing.
	 */
	private void count()
	{
		if (stages != null)
			stages.count(() -> host.during("Checking the track after the last stage...", () -> utils.Reports.found(context)));
	}

	/**
	 * Says which zipped hairpins' sides, with everything done to them, still overlap or
	 * leave a hole (left unfinished, for the report).
	 *
	 * @param zip what the zippers gave, null for none
	 * @return how many
	 */
	private int flawedZippers(utils.circuit.Zipper.Result zip)
	{
		if (zip == null)
			return 0;
		utils.circuit.Zipper.findFlaws(context, zip);
		for (double[] f : zip.flawed)
		{
			String what = f[3] == 0 ? "" : String.format(Locale.US, "its sides overlap by %.1f m\u00b2", f[3]);
			if (f[4] > 0)
				what += String.format(Locale.US, (what.isEmpty() ? "it leaves" : ", and it leaves") + " %.1f m\u00b2 of holes between its sides", f[4]);
			unfinished.add("the zipper " + hand(f[0]) + " " + stretch(f[1], f[2]) + " isn't right: " + what
				+ String.format(Locale.US, ", the worst at %.3f km along the lap; check it, and its barriers", f[5] / 1000));
		}
		return zip.flawed.size();
	}

	/** @return n and the thing, plural when n isn't 1: like 12 segments */
	private static String count(int n, String one, String more)
	{
		return n + " " + (n == 1 ? one : more);
	}

	/**
	 * A place along the lap in words, on the track as it is now (the plan's
	 * segments), for what was left unfinished.
	 *
	 * @param along m along the lap, as the plan measures it (BarrierSides.Plan.alongStart)
	 * @return like curve 112 (2.413 km along the lap)
	 */
	private String where(double along)
	{
		utils.SegmentVector segments = context.getTrackData().getSegments();
		double[] starts = plan != null ? plan.alongStart : null;
		if (starts == null || starts.length != segments.size() + 1 || segments.isEmpty())
			return String.format(Locale.US, "%.3f km along the lap", along / 1000);
		double lap = starts[segments.size()], a = ((along % lap) + lap) % lap;
		int i = 0;
		while (i + 1 < segments.size() && starts[i + 1] <= a)
			i++;
		return String.format(Locale.US, "%s (%.3f km along the lap)", segments.get(i).getName(), a / 1000);
	}

	/** @return a stretch along the lap in words (where), like from curve 112 (2.413 km along the lap) to curve 118 (2.580 km along the lap) */
	private String stretch(double from, double to)
	{
		return "from " + where(from) + " to " + where(to);
	}

	/** @return a zipper's or hairpin's side in words: on the left, on the right */
	private static String hand(double hand)
	{
		return (int) hand == 0 ? "on the left" : "on the right";
	}

	/** @return a few places along the lap in words (where), the rest counted */
	private String places(List<Double> along)
	{
		List<String> words = new ArrayList<String>();
		for (int i = 0; i < along.size() && i < 8; i++)
			words.add(where(along.get(i)));
		return String.join(", ", words) + (along.size() > 8 ? " and " + (along.size() - 8) + " more" : "");
	}

	/**
	 * How the features were imported, a line each, for the report: when, the
	 * editor's jar and OpenStreetMap's data, each option shown as it was at Apply (a
	 * greyed out one says so), each time the track was to be fitted again (fits),
	 * whether the pits were deleted first, the answer about the plan borders with no
	 * run-off beside them (askStaleRunoffs), and what was read from the track's
	 * source folder besides the downloads kept there (downloadsReport): the barrier
	 * types and invisible barriers from the 2D view, and the outline's splines.
	 *
	 * @param view the options as the dialog shows them (an option it doesn't show for
	 *            the track has no line)
	 * @return the lines, each ending with a line break
	 */
	public String settings(View view)
	{
		StringBuilder b = new StringBuilder();
		// (no value: the option isn't shown, so there's no line)
		java.util.function.BiConsumer<String, String> line = (k, v) -> {
			if (v != null)
				b.append(k).append(": ").append(v).append('\n');
		};
		line.accept("Applied", java.time.format.DateTimeFormatter.ISO_INSTANT.format(java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)));
		line.accept("Editor", utils.EditorJar.editor());
		String osm = featuresJson != null ? utils.geo.Raceways.osmTimestamp(featuresJson) : null;
		line.accept("OpenStreetMap's data as of", osm != null ? osm : "not known");
		line.accept("Barriers up to", number(Properties.getInstance().getBarrierDistance()) + " m out from the border's edge");
		line.accept(view.label("wallsCheck"), setting(view, "wallsCheck", options.walls()));
		line.accept(view.label("guardRailFenceCheck"), setting(view, "guardRailFenceCheck", options.guardRailFence()));
		line.accept(view.label("combineCheck") + " " + number(options.innerGap()) + " m behind them", setting(view, "combineCheck", options.combine()));
		line.accept(view.label("wallLevelCheck") + " " + number(options.wallNear()) + " m of the road stand at its level, unless the ground there is more than "
			+ number(options.wallOff()) + " m above or below it", setting(view, "wallLevelCheck", options.wallLevel()));
		line.accept(view.label("fencesCheck"), setting(view, "fencesCheck", options.fences()));
		line.accept(view.label("gapsCheck"), setting(view, "gapsCheck", options.gaps()));
		line.accept(view.label("positionsCheck"), setting(view, "positionsCheck", options.positions()));
		line.accept("Barriers brought in by tight turns", !view.shown("tightBlendField") ? null
			: options.tightTurnBlend() > 0 ? "blended over " + number(options.tightTurnBlend()) + " m each side" : "steps");
		line.accept(view.label("endsCheck"), setting(view, "endsCheck", options.ends()));
		line.accept(view.label("heightsCheck"), setting(view, "heightsCheck", options.heights()));
		line.accept(view.label("fitCheck") + " " + number(options.off()) + " m off the ground", setting(view, "fitCheck", options.fit()));
		line.accept(view.label("widthsCheck"), setting(view, "widthsCheck", options.widths()));
		line.accept(view.label("curbsCheck"), setting(view, "curbsCheck", options.curbs()));
		line.accept(view.label("surfacesCheck"), setting(view, "surfacesCheck", options.surfaces()));
		line.accept(view.label("runoffsCheck"), setting(view, "runoffsCheck", options.runoffs()));
		line.accept(view.label("marshalCheck"), setting(view, "marshalCheck", options.marshal()));
		line.accept(view.label("buildingsCheck"), setting(view, "buildingsCheck", options.buildings()));
		String trees = setting(view, "treesCheck", options.trees());
		line.accept(view.label("treesCheck"), trees != null && options.trees() ? trees + ", woods: a tree every " + number(options.forestSpacing()) + " m" : trees);
		if (view.shown("zippedCombo"))
			line.accept("Zipped corners, when the track is fitted again", options.zippedCorners() + (options.zippedCorners().refits() ? ", edges within " + number(options.zippedTolerance()) + " m" : "")
				+ (view.enabled("zippedCombo") ? "" : " (greyed out)"));
		if (fits.isEmpty())
			line.accept("Fitted again", refit != null ? "no" : "no. " + (noRefit != null ? noRefit : "It can't be here."));
		for (String fit : fits)
			line.accept("Fitted again", fit);
		if (view.shown("deletePitsCheck"))
			line.accept("Pits", pitsDeleted ? "deleted first (Delete the pits first): the pit side imported as any other"
				: options.deletePits() ? "none deleted (Delete the pits first, but there were none to delete)" : "kept (not Delete the pits first)");
		else
			line.accept("Pits", "none on a side of the track (nothing to delete first)");
		if (view.shown("runoffsCheck"))
			line.accept("Plan borders with no run-off beside them", staleRunoffs < 0
				? "not looked for (" + (options.runoffs() ? "nothing planned for the road" : "run-offs off") + ")"
				: staleRunoffs == 0 ? "none"
				: String.format(Locale.US, "%d segment side%s; asked, the answer was %s", staleRunoffs, staleRunoffs == 1 ? "" : "s",
					clearStaleRunoffs ? "to clear them (Yes)" : "to leave them as they were (No)"));
		b.append("Read from the track's source folder, besides the downloads kept there:\n");
		String path = Properties.getInstance().getPath();
		File typesFile = utils.SourceFolder.file(path, utils.geo.BarrierTypes.SAVED);
		java.util.Map<Long, String> types = barrierTypes().all();
		line.accept("  " + utils.geo.BarrierTypes.SAVED, typesFile == null || !typesFile.isFile() ? "not there (no barrier types set in the 2D view)"
			: String.format(Locale.US, "%d of OpenStreetMap's ways given a kind in the 2D view (Set barrier type), %d of them not a barrier", types.size(),
				java.util.Collections.frequency(types.values(), utils.geo.BarrierTypes.NONE)));
		File invisibleAt = invisibleFile();
		int yours = invisible.yours().size();
		line.accept("  " + utils.geo.InvisibleBarriers.SAVED, yours == 0 && invisible.removed.isEmpty() && (invisibleAt == null || !invisibleAt.isFile())
			? "not there (no invisible barriers drawn in the 2D view)"
			: String.format(Locale.US, "%d invisible barrier%s of yours, %d of the editor's removed by you; the editor's own across gaps: %d", yours,
				yours == 1 ? "" : "s", invisible.removed.size(), invisible.editors().size()));
		line.accept("  " + utils.geo.RacewaySplines.SAVED, !view.shown("widthsCheck") ? null
			: !splinesDone ? "not read (no track widths from the outline of its surface)"
			: splinesRead ? "the outline's edges, for the track's widths: " + splinesFrom
			: outlines.isEmpty() ? "not there (and OpenStreetMap has no outline of the track's surface here)"
			: "not there: the track's widths measured to " + (splinesFrom != null ? splinesFrom : "the outline's own lines"));
		return b.toString();
	}

	/**
	 * Where the sides' heights came from at the last Apply, a line each, for the
	 * report: the source and why it was chosen (elevationSource), its credit and
	 * spacing, the smoothing along the barriers, how far the ground's heights were
	 * moved to the road's (ground), and the dips filled over tunnels and bridges.
	 *
	 * @param withHeights whether the sides' heights are the ground's at the barriers
	 * @return the lines, each ending with a line break
	 */
	private String heightsReport(boolean withHeights)
	{
		StringBuilder b = new StringBuilder();
		if (!withHeights || heights == null || heightsFrom == null)
		{
			b.append("Side heights: not the ground's at the barriers (").append(options.heights() ? "none to be had" : "off").append(")\n");
			return b.toString();
		}
		b.append("Side heights: the ground's at the barriers (").append(plan.heights).append(plan.heights == 1 ? " side height)\n" : " side heights)\n");
		b.append("Source: ").append(heightsFrom.name).append(" (").append(heightsFrom.id).append(")\n");
		b.append("  chosen as ").append(heightsWhy != null ? heightsWhy : "not known").append('\n');
		b.append("  credit: ").append(heights.credit != null ? heights.credit : heightsFrom.credit).append('\n');
		// the surveys the heights along the barriers are from: what was built since isn't in them
		for (Map.Entry<String, Integer> e : heights.surveys.entrySet())
			b.append("  survey: ").append(e.getKey()).append(String.format(Locale.US, " (%,d points)", e.getValue())).append('\n');
		if (heights.surveys.isEmpty())
			b.append("  survey: not noted when these heights were downloaded\n");
		b.append("  resolution: ").append(format(heightsFrom.resolution).replaceFirst("\\.0$", "")).append(" m; points every ")
			.append(format(Double.isNaN(heights.spacing) ? BarrierHeights.spacing(heightsFrom) : heights.spacing).replaceFirst("\\.0$", ""))
			.append(" m along the barriers at most\n");
		b.append("  smoothed along each barrier over ").append(format(heightSmoothing()).replaceFirst("\\.0$", "")).append(" m\n");
		if (groundPoints > 0)
			b.append(String.format(Locale.US, "Moved to the road's: %+.2f m (the middle difference at %d points under the road around the lap)%n", groundOffset,
				groundPoints));
		else if (groundByAltitude)
			b.append(String.format(Locale.US, "Moved to the road's: %+.2f m (no heights under the road: from the Georeference's altitude at the start)%n",
				groundOffset));
		else if (!Double.isNaN(groundOffset))
			b.append("Moved to the road's: not moved (no heights under the road, and no altitude in the Georeference to go by)\n");
		b.append("Dips over tunnels and along bridges filled: ").append(groundStructures).append(" (")
			.append(structures == null ? 0 : structures.size()).append(" tunnels, bridges and areas in the download)\n");
		b.append(String.format(Locale.US, "Side corners at retaining walls at the road's level, on the track's side of them: %d%s%n", retainingEnds,
			retainingEnds > 0 ? String.format(Locale.US, " (the ground on a wall's line up to %.2f m off it)", retainingEndsBy) : ""));
		return b.toString();
	}

	/**
	 * Notes a download that ended, for the report.
	 *
	 * @param what what was downloaded, and from where
	 * @param started when it started (System.currentTimeMillis)
	 * @param bytes how much came (-1 when not known)
	 * @param tries how many tries it took (0 when not known)
	 * @param result what came of it
	 */
	private void logDownload(String what, long started, long bytes, int tries, String result)
	{
		StringBuilder b = new StringBuilder(what).append(": started ");
		b.append(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(started), java.time.ZoneId.systemDefault()).withNano(0)
			.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME).replace('T', ' '));
		b.append(", ").append((System.currentTimeMillis() - started + 500) / 1000).append(" s");
		if (bytes >= 0)
			b.append(String.format(Locale.US, ", %,d KB", (bytes + 1023) / 1024));
		if (tries > 1)
			b.append(", ").append(tries).append(" tries");
		b.append("\n    ").append(result.replace("\n", "\n    "));
		downloadLog.add(b.toString());
	}

	/**
	 * Notes what was read from the track's source folder instead of downloaded, for the report.
	 *
	 * @param what what it is
	 * @param file the file it was read from
	 * @param result what it holds
	 */
	private void logKept(String what, File file, String result)
	{
		String when = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(file.lastModified()), java.time.ZoneId.systemDefault()).withNano(0)
			.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME).replace('T', ' ');
		downloadLog.add(what + ": read from the track's source folder (" + file.getName() + ", saved " + when + ")\n    " + result.replace("\n", "\n    "));
	}

	/**
	 * What this import downloaded or read, for the report.
	 *
	 * @return the entries (logDownload, logKept), each what came of it under it
	 */
	private String downloadsReport()
	{
		return downloadLog.isEmpty() ? "none in this import" : String.join("\n", downloadLog);
	}

	/**
	 * Whether the track can have an option.
	 *
	 * @param context the track
	 * @param control an option's check box in the dialog (wallsCheck)
	 * @return whether it can: the experimental ones only with
	 *         CSR's experimental preference (and its version 4 file, for the ones the
	 *         variable widths need), and so the guard rails' fences, the barriers in
	 *         front of another and the segment ends where barriers end; no barrier
	 *         where there's none only where the game has a style for it (not TORCS),
	 *         marshal posts only where the track has objects
	 */
	public static boolean available(TrackContext context, String control)
	{
		switch (control)
		{
		case "gapsCheck":
			return BarrierSides.gapStyle(context) != null;
		case "guardRailFenceCheck":
		case "combineCheck":
		case "endsCheck":
			return context.getCsrExperimental();
		case "heightsCheck":
		case "fitCheck":
		case "wallLevelCheck":
		case "widthsCheck":
			return context.getVariableBorderWidth();
		case "runoffsCheck":
			return context.getCsrExperimental();
		case "marshalCheck":
			return context.hasGraphicObjects();
		default:
			return true;
		}
	}

	/**
	 * Whether an option is on at first.
	 *
	 * @param context the track
	 * @param control an option's check box in the dialog (wallsCheck)
	 * @return whether the option is on when the project keeps nothing for it: all
	 *         are, but outside CSR's experimental mode the side widths from where the
	 *         barriers are, and no barrier where OpenStreetMap has none, which are off
	 *         there (the sides keep their widths and barriers unless asked), and the
	 *         guard rails' fences
	 */
	public static boolean defaultOn(TrackContext context, String control)
	{
		if (control.equals("positionsCheck") || control.equals("gapsCheck"))
			return context.getCsrExperimental();
		if (control.equals("guardRailFenceCheck"))
			return false;
		return true;
	}

	/**
	 * Keeps the options in the project (Properties), as the dialog does when it
	 * closes: each one the track can have that isn't as the project keeps it (or, when
	 * it keeps nothing, its default: defaultOn), the zipped corners' fit when the
	 * track can be fitted again, and the distance (distance).
	 *
	 * @return whether one changed (the project is modified then)
	 */
	public boolean keepOptions()
	{
		Properties p = Properties.getInstance();
		boolean changed = false;
		changed |= keep("wallsCheck", options.walls(), p.getBarrierWalls(), p::setBarrierWalls);
		changed |= keep("guardRailFenceCheck", options.guardRailFence(), p.getBarrierGuardRailFence(), p::setBarrierGuardRailFence);
		changed |= keep("fencesCheck", options.fences(), p.getBarrierFences(), p::setBarrierFences);
		changed |= keep("gapsCheck", options.gaps(), p.getBarrierGaps(), p::setBarrierGaps);
		changed |= keep("endsCheck", options.ends(), p.getBarrierEnds(), p::setBarrierEnds);
		changed |= keep("positionsCheck", options.positions(), p.getBarrierSideWidths(), p::setBarrierSideWidths);
		changed |= keep("heightsCheck", options.heights(), p.getBarrierSideHeights(), p::setBarrierSideHeights);
		changed |= keep("fitCheck", options.fit(), p.getBarrierSplitHeights(), p::setBarrierSplitHeights);
		if (available(context, "fitCheck") && options.off() != (Double.isNaN(p.getBarrierSplitOff()) ? OFF : p.getBarrierSplitOff()))
		{
			p.setBarrierSplitOff(options.off());
			changed = true;
		}
		changed |= keep("combineCheck", options.combine(), p.getBarrierInner(), p::setBarrierInner);
		if (available(context, "combineCheck") && options.innerGap() != (Double.isNaN(p.getBarrierInnerGap()) ? INNER_GAP : p.getBarrierInnerGap()))
		{
			p.setBarrierInnerGap(options.innerGap() == INNER_GAP ? Double.NaN : options.innerGap());
			changed = true;
		}
		double blend = options.tightTurnBlend();
		if (!context.getVariableBorderWidth() && blend != (Double.isNaN(p.getTightTurnBlend()) ? utils.circuit.TightTurnBlend.LENGTH : p.getTightTurnBlend()))
		{
			p.setTightTurnBlend(blend == utils.circuit.TightTurnBlend.LENGTH ? Double.NaN : blend);
			changed = true;
		}
		changed |= keep("wallLevelCheck", options.wallLevel(), p.getBarrierWallLevel(), p::setBarrierWallLevel);
		if (available(context, "wallLevelCheck") && options.wallNear() != (Double.isNaN(p.getBarrierWallLevelNear()) ? WALL_NEAR : p.getBarrierWallLevelNear()))
		{
			p.setBarrierWallLevelNear(options.wallNear() == WALL_NEAR ? Double.NaN : options.wallNear());
			changed = true;
		}
		if (available(context, "wallLevelCheck") && options.wallOff() != (Double.isNaN(p.getBarrierWallLevelOff()) ? WALL_OFF : p.getBarrierWallLevelOff()))
		{
			p.setBarrierWallLevelOff(options.wallOff() == WALL_OFF ? Double.NaN : options.wallOff());
			changed = true;
		}
		changed |= keep("widthsCheck", options.widths(), p.getBarrierTrackWidths(), p::setBarrierTrackWidths);
		if (refit != null && (!options.zippedCorners().name().equals(p.getZippedCorners()) || p.getZippedTolerance() == null
			|| options.zippedTolerance() != p.getZippedTolerance()))
		{
			p.setZippedCorners(options.zippedCorners().name());
			p.setZippedTolerance(options.zippedTolerance());
			changed = true;
		}
		changed |= keep("curbsCheck", options.curbs(), p.getBarrierCurbs(), p::setBarrierCurbs);
		changed |= keep("surfacesCheck", options.surfaces(), p.getBarrierSideSurfaces(), p::setBarrierSideSurfaces);
		changed |= keep("runoffsCheck", options.runoffs(), p.getBarrierRunoffs(), p::setBarrierRunoffs);
		changed |= keep("marshalCheck", options.marshal(), p.getBarrierMarshalPosts(), p::setBarrierMarshalPosts);
		changed |= keep("buildingsCheck", options.buildings(), p.getBarrierBuildings(), p::setBarrierBuildings);
		changed |= keep("treesCheck", options.trees(), p.getBarrierTrees(), p::setBarrierTrees);
		double spacing = options.forestSpacing();
		if (spacing != p.forestSpacingOrDefault())
		{
			p.setForestSpacing(spacing == Properties.DEFAULT_FOREST_SPACING ? Double.NaN : spacing);
			changed = true;
		}
		distance();
		return changed;
	}

	/**
	 * Keeps an option in the project, when the track can have it.
	 *
	 * @param control its check box in the dialog
	 * @param now whether it's on
	 * @param saved what the project keeps, or null for nothing
	 * @param set keeps it
	 * @return whether it changed what's kept
	 */
	private boolean keep(String control, boolean now, Boolean saved, java.util.function.Consumer<Boolean> set)
	{
		if (!available(context, control))
			return false;
		// the same as kept, or nothing kept and the default: nothing to keep
		if (saved != null ? saved == now : now == defaultOn(context, control))
			return false;
		set.accept(now);
		return true;
	}

	/**
	 * Whether Apply has something to do (the dialog's Apply is greyed out otherwise):
	 * sides to change, the road's widths, curbs or run-offs, segments to split, or the
	 * sides' surfaces.
	 *
	 * @return whether it has
	 */
	public boolean canApply()
	{
		return plan != null && (!plan.changes.isEmpty() || roadChanges() || !cuts().isEmpty()
			|| options.surfaces() && (!grounds.isEmpty() || !runoffs.isEmpty())
			|| options.runoffs() && !runoffs.isEmpty());
	}

	/**
	 * Reads the ground's heights along the barriers kept in the track's source folder
	 * (BarrierHeights.SAVED), or another file, when it's there.
	 *
	 * @param file the file
	 * @param available whether the track can have side heights (CSR, experimental):
	 *            for the report only when it can
	 */
	public void readKeptHeights(File file, boolean available)
	{
		heights = BarrierHeights.read(file);
		// (side heights are CSR's, experimental: not a download for a track that can't have them)
		if (heights != null && available)
			logKept("The ground's heights along the barriers", file, String.format(Locale.US, "%d barrier%s, from %s%s", heights.ways.size(),
				heights.ways.size() == 1 ? "" : "s", heights.source, heights.road.isEmpty() ? "" : String.format(Locale.US, ", and %d under the road",
					heights.road.size())));
	}

	/**
	 * The ground's heights along the barriers kept in the track's source folder.
	 *
	 * @return the file, or null with no track folder
	 */
	public File keptHeightsFile()
	{
		return heightsFile();
	}

	/**
	 * The barriers' download kept in the track's source folder.
	 *
	 * @return the file, or null with no track folder
	 */
	public File keptFile()
	{
		return savedFile();
	}

	/**
	 * Reads a download from before: the one kept in the track's source folder (SAVED),
	 * or another file.
	 *
	 * @param saved the file
	 * @return what it has, for the status line; null when it isn't there or can't be read (no barriers then)
	 */
	public String readKept(File saved)
	{
		if (saved == null || !saved.isFile())
			return null;
		try
		{
			String json = new String(Files.readAllBytes(saved.toPath()), StandardCharsets.UTF_8);
			barriers = Barriers.parse(json, barrierTypes());
			structures = Barriers.parseStructures(json);
			readRoad(json);
			readBuildings(json);
			String osmTime = utils.geo.Raceways.osmTimestamp(json);
			String said = String.format(Locale.US, "%d barrier lines from the download of %tF in the track's source folder%s.", barriers.size(),
				saved.lastModified(), osmTime != null ? " (OpenStreetMap as of " + osmTime + ")" : "");
			logKept("Barriers and the features around the track (OpenStreetMap's Overpass, downloaded before)", saved,
				String.format(Locale.US, "%d barrier line%s%s", barriers.size(), barriers.size() == 1 ? "" : "s",
					osmTime != null ? "; OpenStreetMap's data as of " + osmTime : ""));
			return said;
		}
		catch (IOException e)
		{
			barriers = null;
			return null;
		}
	}

	/**
	 * Where to download the barriers and the features around the track, and what
	 * the download is, for the report.
	 *
	 * @param withBuildings with buildings, towers, poles and advertising
	 * @param withTrees with trees
	 * @return the area (latitude, longitude, radius in m) and what it is
	 */
	public Download download(boolean withBuildings, boolean withTrees)
	{
		double[] area = searchArea(Math.max(distance(), 100));
		String what = String.format(Locale.US, "Barriers and the features around the track%s (OpenStreetMap's Overpass), within %.0f m of %.5f, %.5f",
			withBuildings && withTrees ? ", with buildings and trees" : withBuildings ? ", with buildings" : withTrees ? ", with trees" : "", area[2], area[0],
			area[1]);
		return new Download(area, withBuildings, withTrees, what);
	}

	/** a download of the barriers and the features around the track (download) */
	public static final class Download
	{
		/** where: the track's middle's latitude and longitude, and how far out, m */
		public final double[]	area;
		/** with buildings (and towers, poles and advertising), with trees */
		public final boolean	withBuildings, withTrees;
		/** what it is, for the report */
		public final String		what;
		/** when it started (System.currentTimeMillis) */
		public final long		started	= System.currentTimeMillis();

		/**
		 * A download, starting now.
		 *
		 * @param area the track's middle's latitude and longitude, and how far out, m
		 * @param withBuildings with buildings, towers, poles and advertising
		 * @param withTrees with trees
		 * @param what what it is, for the report
		 */
		Download(double[] area, boolean withBuildings, boolean withTrees, String what)
		{
			this.area = area;
			this.withBuildings = withBuildings;
			this.withTrees = withTrees;
			this.what = what;
		}

		/**
		 * Downloads it.
		 *
		 * @param progress how much has come, and how many tries
		 * @return the download (Overpass's JSON)
		 * @throws IOException it can't be downloaded
		 */
		public String get(Web.Received progress) throws IOException
		{
			return Barriers.download(area[0], area[1], area[2], withBuildings, withTrees, progress);
		}
	}

	/**
	 * Reads a download, keeps it in the track's source folder (SAVED) and notes it for
	 * the report.
	 *
	 * @param download what was downloaded
	 * @param json the download
	 * @param tries how many tries it took
	 * @return what it has, for the status line
	 * @throws IOException it can't be read
	 */
	public String downloaded(Download download, String json, int tries) throws IOException
	{
		barriers = Barriers.parse(json, barrierTypes());
		structures = Barriers.parseStructures(json);
		readRoad(json);
		readBuildings(json);
		File saved = savedFile();
		// whether it was kept, or why not, for the report
		String kept = "; not kept (the track has no folder)";
		if (saved != null)
		{
			try
			{
				utils.SourceFolder.makeFolderOf(saved);
				Files.write(saved.toPath(), json.getBytes(StandardCharsets.UTF_8));
				kept = "; kept in the track's source folder (" + SAVED + ")";
			}
			catch (IOException e)
			{
				// not kept: it's downloaded again next time
				kept = "; not kept: " + (e.getMessage() != null ? e.getMessage() : e.toString());
			}
		}
		String osmTime = utils.geo.Raceways.osmTimestamp(json);
		String withThem = (download.withBuildings ? String.format(Locale.US, ", %d building%s, %d tower%s and pole%s", buildings.size(),
			buildings.size() == 1 ? "" : "s", poles.poles.size(), poles.poles.size() == 1 ? "" : "s", poles.poles.size() == 1 ? "" : "s") : "")
			+ (download.withTrees ? String.format(Locale.US, ", %d tree%s", trees.size(), trees.size() == 1 ? "" : "s") : "");
		String said = String.format(Locale.US, "%d barrier lines%s within %.0f m of the track's middle%s.", barriers.size(), withThem, download.area[2],
			osmTime != null ? " (OpenStreetMap as of " + osmTime + ")" : "");
		logDownload(download.what, download.started, json.getBytes(StandardCharsets.UTF_8).length, tries, String.format(Locale.US, "%d barrier line%s%s%s%s",
			barriers.size(), barriers.size() == 1 ? "" : "s", withThem, osmTime != null ? "; OpenStreetMap's data as of " + osmTime : "", kept));
		return said;
	}

	/**
	 * Notes a download that didn't come, for the report.
	 *
	 * @param download the download
	 * @param tries how many tries it took
	 * @param why stopped, or failed and why
	 */
	public void notDownloaded(Download download, int tries, String why)
	{
		logDownload(download.what, download.started, -1, tries, why);
	}

	/** the ground's heights Apply needs along the barriers near the track and under the road (heightsJob) */
	public static final class HeightsJob
	{
		/** the barriers near the track */
		public final List<Barriers.Barrier>	near;
		/** where the heights come from */
		public final ElevationSource		source;
		/** where the road points are (roadPoints) */
		public final double[]				lat, lon;
		/** what's downloaded, for the report */
		public final String					what;
		/** whether the heights here cover them, so none are downloaded (noted for the report) */
		public final boolean				covered;
		/** the heights the download adds to: the ones here, or new ones */
		public final BarrierHeights			got;
		/** when it started (System.currentTimeMillis) */
		public final long					started	= System.currentTimeMillis();

		/**
		 * A job, starting now.
		 *
		 * @param near the barriers near the track
		 * @param source where the heights come from
		 * @param lat the road points' latitudes
		 * @param lon their longitudes
		 * @param what what's downloaded, for the report
		 * @param covered whether the heights here cover them
		 * @param got the heights the download adds to
		 */
		HeightsJob(List<Barriers.Barrier> near, ElevationSource source, double[] lat, double[] lon, String what, boolean covered, BarrierHeights got)
		{
			this.near = near;
			this.source = source;
			this.lat = lat;
			this.lon = lon;
			this.what = what;
			this.covered = covered;
			this.got = got;
		}

		/**
		 * Downloads the ground's heights the heights here don't have.
		 *
		 * @param progress how many of how many points have come, and whether to go on
		 * @return how many points were asked for
		 * @throws IOException they can't be downloaded
		 */
		public int download(EdgeHeights.Progress progress) throws IOException
		{
			return got.download(near, source, lat, lon, progress);
		}
	}

	/**
	 * What Apply with side heights needs first: the ground's heights along the
	 * barriers near the track and under the road, from the source elevationSource
	 * chooses; noted for the report when the heights here cover them.
	 *
	 * @return the job
	 */
	public HeightsJob heightsJob()
	{
		final List<Barriers.Barrier> near = nearTrack(chosen);
		final ElevationSource source = elevationSource();
		heightsFrom = source;
		// the ground under the road ties the heights to the track's (see ground)
		roadPoints();
		final double[] lat = roadLat, lon = roadLon;
		final String what = String.format(Locale.US, "The ground's heights along %d barrier%s near the track and under the road (%s), every %s m along them", near.size(),
			near.size() == 1 ? "" : "s", source.name, format(BarrierHeights.spacing(source)).replaceFirst("\\.0$", ""));
		if (heights != null && heights.covers(near, source, lat, lon))
		{
			downloadLog.add(what + ": not downloaded\n    the ones already here cover them (" + heights.source + ")");
			return new HeightsJob(near, source, lat, lon, what, true, heights);
		}
		return new HeightsJob(near, source, lat, lon, what, false, heights != null ? heights : new BarrierHeights());
	}

	/**
	 * The heights came: they're the heights now, kept in the track's source folder
	 * (BarrierHeights.SAVED) and noted for the report.
	 *
	 * @param job the job
	 * @param asked how many points were asked for
	 * @return what came, for the status line
	 */
	public String heightsDownloaded(HeightsJob job, int asked)
	{
		heights = job.got;
		// how many of the barriers' points near the track the data has no height for
		int missing = 0;
		for (Barriers.Barrier b : job.near)
		{
			BarrierHeights.Way way = heights.ways.get(b.id);
			if (way != null)
				for (double z : way.z)
					if (Double.isNaN(z))
						missing++;
		}
		String came = String.format(Locale.US, "%,d points asked for, %,d of the barriers' points with no height; credit: %s", asked, missing,
			heights.credit);
		File file = heightsFile();
		if (file != null)
		{
			try
			{
				utils.SourceFolder.makeFolderOf(file);
				heights.write(file);
				came += "; kept in the track's source folder (" + BarrierHeights.SAVED + ")";
			}
			catch (IOException e)
			{
				// not kept: they're downloaded again next time
				came += "; not kept: " + e.getMessage();
			}
		}
		logDownload(job.what, job.started, -1, 0, came);
		// what failed on the way: the heights came, but not the best there are
		for (String problem : heights.problems)
			logDownload("The ground's heights along the barriers, a part of them", job.started, -1, 0, "failed: " + problem);
		return String.format(Locale.US, "The ground's heights along %d barriers, from %s.%s", heights.ways.size(), job.source.name,
			heights.problems.isEmpty() ? "" : " Not all of it: " + String.join("; ", heights.problems) + ".");
	}

	/**
	 * Notes heights that didn't come, for the report.
	 *
	 * @param job the job
	 * @param why stopped, or failed and why
	 */
	public void heightsNotDownloaded(HeightsJob job, String why)
	{
		logDownload(job.what, job.started, -1, 0, why);
	}

	/** what Apply did, for its report (report) */
	public static final class Report
	{
		/** what's shown: what it did, and what Check finds now */
		public final String	shown;
		/** the report kept (Save report): that, the downloads, the heights, Check's messages, how it was imported and its section */
		public final String	text;

		/**
		 * A report.
		 *
		 * @param shown what's shown
		 * @param text the report kept
		 */
		Report(String shown, String text)
		{
			this.shown = shown;
			this.text = text;
		}
	}

	/**
	 * The track's name, for its report.
	 *
	 * @return the header's, else its folder's
	 */
	public String reportName()
	{
		String name = context.getTrackData().getHeader().getName();
		String path = Properties.getInstance().getPath();
		if (name == null || name.trim().isEmpty())
			name = path != null ? new java.io.File(path).getName() : "track";
		return name;
	}

	/**
	 * What Apply did, for its report: the message, what Check finds on the track now
	 * and what the import changed in it (before it first changed the track:
	 * checkBefore; its count shown too), and in the report kept in the track's
	 * reports folder (utils.Reports) what was downloaded or read (downloadsReport),
	 * where the sides' heights came from (heightsReport, for a track that can have
	 * them), how it was imported (settings), then every value it used as a command
	 * file's section (section).
	 *
	 * @param message what Apply did
	 * @param withHeights whether the sides' heights are the ground's at the barriers
	 * @param settings how it was imported (settings)
	 * @param parameters the section (section)
	 * @param view the options as the dialog shows them
	 * @return the report
	 */
	public Report report(String message, boolean withHeights, String settings, String parameters, View view)
	{
		String downloads = downloadsReport();
		// what Check finds now, and what the import changed in it: the count shown too
		long checking = System.nanoTime();
		utils.Reports.Found checked = host.during("Checking the track as it is now...", () -> utils.Reports.found(context));
		utils.Reports.Changes changed = checkedBefore != null ? utils.Reports.changes(checkedBefore, checked) : null;
		// (the stages since the last count, counted with it)
		if (stages != null)
			stages.counted(checked, checking);
		utils.Reports.stepChecked("OSM features import", checked.messages);
		String changes = (changed != null ? changed.lines("the import") : "") + (stages != null ? stages.lines() : "");
		// what failed or was left unfinished: Apply's, the fits that weren't done, the downloads that failed
		List<String> notDone = new ArrayList<String>(unfinished);
		for (String fit : fits)
			if (fit.contains("not done"))
				notDone.add("the track wasn't fitted again (" + fit + ")");
		for (String download : downloadLog)
			if (download.contains("\n    failed"))
				notDone.add("download: " + download.replaceAll("\\s*\\n\\s*", ": "));
		String shown = message + "\n\nCheck: " + checked.messages.size() + (checked.messages.size() == 1 ? " message" : " messages")
			+ (changed != null ? String.format(Locale.US, ", %s new since the import, %s gone", changed.brought.isEmpty() ? "none" : changed.brought.size() + "",
				changed.gone.isEmpty() ? "none" : changed.gone.size() + "") : "")
			+ " (Save report lists them)." + (notDone.isEmpty() ? "" : "\nFailed or left unfinished: " + notDone.size() + " (Save report lists them, with where).");
		utils.Reports.Figures figures = new utils.Reports.Figures().track(context);
		if (applied != null)
			figures.addAll(applied);
		figures.add("failed or unfinished", notDone.size()).check(checked.messages, changed);
		// (side heights are CSR's, experimental: no section for a track that can't have them)
		String ground = view.shown("heightsCheck") ? "\n\nHeights\n" + heightsReport(withHeights).replaceAll("(?m)^", "  ") : "\n";
		return new Report(shown, shown + "\n\n" + utils.Reports.unfinished(notDone) + "\n" + figures.lines() + "\nDownloads\n"
			+ downloads.replaceAll("(?m)^(?! )", "  ") + ground
			+ "\nCheck: " + utils.Reports.check(checked.messages) + changes + "\nHow it was imported\n" + settings.replaceAll("(?m)^", "  ")
			+ "\nTo run it again (a command file's section)\n\n" + parameters);
	}
}
