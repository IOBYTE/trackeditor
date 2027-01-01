/*
 *   RacewayImport.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils.geo;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import utils.TrackFitter;

/**
 * A track imported from OpenStreetMap's raceways, step by step, without a window:
 * what the Import Track from OpenStreetMap dialog (gui.OsmImportDialog) and the
 * import command (utils.OsmTrackImport) both do. Each step keeps what it found here
 * for the next:
 * <ol>
 * <li>the raceways: Overpass's answer read (setRaceways), and the public roads when
 * they don't join up into a lap on their own (roadsQuery, setRoads);</li>
 * <li>the main circuit: a layout's ways, else the raceways' main circuit
 * (chooseMainCircuit), and the bridges and tunnels it crosses (crossingsQuery,
 * findCrossings, setCrossings);</li>
 * <li>the loop: the ways chained into a center line, with its widths, the straights
 * marked and its start (buildLoop, setStart);</li>
 * <li>the heights along its edges (heightsJob, setHeights), and whether it's banked
 * (banking, bankingLevel);</li>
 * <li>the fit (fit, reimport), and what's kept in the track's source folder
 * (saveDownloads, importRecord).</li>
 * </ol>
 * The downloads are left to the caller: each step's query is here, and what came
 * back is given to the next step, so the dialog can download in the background and
 * show how far it's got, and the command can just wait.
 */
public final class RacewayImport
{
	/** how far inside the track's edges its heights are sampled, m */
	public static final double				INSET				= 0.5;
	/** how near the loop a start given (a click, the command's file) must be to be on it, m */
	public static final double				START_REACH			= 150;
	/** the raceways' download in a track's source folder */
	public static final String				RACEWAYS_SAVED		= "osm_raceways.json";
	/** the edges' heights downloaded, in a track's source folder (EdgeHeights.writeBounds) */
	public static final String				HEIGHTS_SAVED		= "edge_heights.csv";
	/** the public roads' download (for a circuit on public roads) in a track's source folder */
	public static final String				ROADS_SAVED			= "osm_roads.json";
	/** the bridges' and tunnels' download in a track's source folder */
	public static final String				CROSSINGS_SAVED		= "osm_crossings.json";

	/** how far from the lap a marked start or finish line can be and be its, m */
	private static final double				START_NEAR			= 20;
	/** how far beyond the track's edge a kerb can be and be beside it, m */
	private static final double				KERB_NEAR			= 3;
	/** a kerb shorter than this along the track has no ends of its own, m */
	private static final double				KERB_MIN			= 2;
	/** an area kerb's taper ends where it's this much of its full width across */
	private static final double				KERB_FULL			= 0.8;
	/** an area kerb narrower than this has no tapers to find, m */
	private static final double				KERB_TAPER_WIDTH	= 0.3;

	/**
	 * whether the track is imported with its widths as they change along it (CSR's
	 * experimental preference): else it's one width all round
	 */
	public final boolean					variableWidths;

	/** Overpass's answer the raceways are from (kept in the track's source folder), or null */
	public String							racewaysJson;
	/** the raceways there */
	public List<Raceways.Way>				allWays				= new ArrayList<Raceways.Way>();
	/** the circuit's layouts OpenStreetMap maps (route=raceway relations): the one asked for first, then the longest */
	public List<Raceways.Layout>			layouts				= new ArrayList<Raceways.Layout>();
	/** the start and finish lines OpenStreetMap marks on the raceways (Raceways.parseStarts) */
	public List<double[]>					starts				= new ArrayList<double[]>();
	/**
	 * the outline of the track's surface where OpenStreetMap maps it, for the edges:
	 * with variable widths the track's, else the one width it gets all round (the
	 * width most of it has)
	 */
	public List<Raceways.Outline>			outlines			= new ArrayList<Raceways.Outline>();
	/** the kerbs OpenStreetMap maps beside the raceways (Barriers.parseKerbs) */
	public List<Barriers.Kerb>				kerbs				= new ArrayList<Barriers.Kerb>();

	/** the public roads around the raceways, when they don't join up into a lap on their own (a circuit like Le Mans); null for none */
	public RoadBridges.Roads				roads;
	/** Overpass's answer the roads are from, or null */
	public String							roadsJson;
	/** whether the roads were asked for (roadsQuery), for these raceways */
	public boolean							roadsAsked;
	/** the stretches of the roads joining the raceways into a lap, or null */
	public RoadBridges.Result				bridged;

	/** the ways the lap is made of: the layout's, or the raceways' main circuit */
	public List<Raceways.Way>				mainWays			= new ArrayList<Raceways.Way>();
	/**
	 * the raceways a layout leaves out that join up its ways into a lap, when they
	 * don't on their own (Raceways.joining): in mainWays too; empty for none
	 */
	public List<Raceways.Way>				layoutJoined		= new ArrayList<Raceways.Way>();

	/** the crossings the track's ways have with others, as OpenStreetMap orders them */
	public List<RacewayCrossings.Crossing>	crossings			= new ArrayList<RacewayCrossings.Crossing>();
	/** the ways the crossings are with */
	public List<RacewayCrossings.Feature>	crossingFeatures	= new ArrayList<RacewayCrossings.Feature>();
	/** whether the crossings were asked for (crossingsQuery), for this circuit */
	public boolean							crossingsAsked;
	/** Overpass's answer the crossings are from (kept in the track's source folder), or null */
	public String							crossingsJson;
	/** why the crossings' download failed, in short, or null */
	public String							crossingsFailed;
	/** why the crossings' download failed, in full (each server's answer); null when it didn't */
	public String							crossingsFailedDetail;
	/** which kept crossings are used as the download failed (the track they're from, their data's time), a phrase; null for downloaded ones */
	public String							crossingsKept;
	/** called as the crossings are forgotten (a new circuit), before they are: the dialog stops their download */
	public Runnable							crossingsForgotten;

	/** the raceway's loop: data is it from its first point, as drawn; null for none */
	public RacewayLoop						loop;
	/** the loop's point the track starts at */
	public int								loopStart;
	/** whether the start was given (setStart), not found */
	public boolean							startClicked;
	/** the width, straightening, width blending and splines' tolerance the loop was built with */
	public double							loopWidth, loopStraighten, loopWidthBlend, loopSpline;
	/** where OpenStreetMap's line turned tighter than the road is wide (RacewayLoop.tightPlaces), before it was rounded; null for no loop */
	public List<int[]>						tightFound;
	/** how far rounding them moved the line at most, m (0 when it wasn't) */
	public double							tightMoved;
	/** how many places are still tight */
	public int								tightLeft;
	/** the straights marked: each its two ends' latitude and longitude, on OpenStreetMap's line */
	public final List<double[]>				marks				= new ArrayList<double[]>();
	/** the marked straights as they are on the loop: each its ends' latitude and longitude */
	public List<double[]>					marksShown			= new ArrayList<double[]>();
	/** how long the marked straights are in all, m */
	public double							marked;
	/** whether the start is the layout's start-finish line */
	public boolean							startFromLayout;
	/** whether the start is a line OpenStreetMap marks on the raceway */
	public boolean							startFromTag;
	/** which line the start is at, from the layout or the raceway's tags: its place in Raceways.START_KINDS; -1 for none */
	public int								startKind			= -1;
	/** the loop's center line and widths from its first point, as RacewayLoop.data has them (no heights); null for no loop */
	public double[][]						data;
	/** where the loop is on the earth */
	public RacewayFit						fit;

	/** the heights downloaded along the edges, or null */
	public EdgeHeights						heights;
	/** the source the heights were downloaded from (ElevationSource.name), or the sources (EdgeHeights.sources) */
	public String							heightsSource;
	/** the source the heights were asked of, null for none */
	public ElevationSource					heightsAsked;
	/**
	 * whether the track is level across (no banking), its climbs and dips kept: the
	 * heights' data too coarse for banking (EdgeHeights.BANKING_SPACING), or at that
	 * spacing and not wanted for it
	 */
	public boolean							bankingLevel;
	/** writes the edges' heights downloaded (EdgeHeights.writeBounds), or null when none were downloaded */
	private BoundsWriter					boundsWriter;

	/** what the track was imported from and how, to import it again (reimport) */
	public double[][]						importedData;
	/** where the fit started it, or null */
	public double[]							importedStart;
	/** the fit's options */
	public TrackFitter.Options				importedOptions;

	/** writes the edges' heights in the track's source folder */
	private interface BoundsWriter
	{
		/**
		 * Writes them.
		 *
		 * @param file the file
		 * @param name the track's name
		 * @throws IOException when it can't
		 */
		void write(File file, String name) throws IOException;
	}

	/**
	 * An import, with nothing read yet.
	 *
	 * @param variableWidths whether the track gets its widths as they change along it
	 *            (CSR's experimental preference)
	 */
	public RacewayImport(boolean variableWidths)
	{
		this.variableWidths = variableWidths;
	}

	/**
	 * Reads Overpass's answer: the raceways, their layouts, the start lines, the
	 * outlines and the kerbs. The roads and crossings found before are forgotten.
	 *
	 * @param json Overpass's answer
	 * @param first the layout to put first (the one a place search found), 0 for none
	 * @throws IOException when it can't be read: there are no raceways then
	 */
	public void setRaceways(String json, long first) throws IOException
	{
		racewaysJson = json;
		try
		{
			allWays = Raceways.parse(json);
			// new raceways: the roads are looked for again if they're needed
			roads = null;
			roadsAsked = false;
			// and the layouts there, the one asked for first, then the longest
			layouts = Raceways.parseLayouts(json, allWays);
			starts = Raceways.parseStarts(json);
			layouts.sort((a, b) -> a.id == first ? -1 : b.id == first ? 1 : Double.compare(b.length, a.length));
			startClicked = false;
			outlines = Raceways.parseOutlines(json);
			// the areas mapped the older way, for where those give no edge
			outlines.addAll(Raceways.parseAreaOutlines(json));
			kerbs = Barriers.parseKerbs(json);
			forgetCrossings();
		}
		catch (IOException e)
		{
			allWays = new ArrayList<Raceways.Way>();
			outlines = new ArrayList<Raceways.Outline>();
			kerbs = new ArrayList<Barriers.Kerb>();
			throw e;
		}
	}

	/** Forgets the raceways, the circuit made of them and the heights downloaded for it (somewhere else). */
	public void clearLocation()
	{
		allWays = new ArrayList<Raceways.Way>();
		outlines = new ArrayList<Raceways.Outline>();
		starts = new ArrayList<double[]>();
		mainWays = new ArrayList<Raceways.Way>();
		roads = null;
		roadsAsked = false;
		bridged = null;
		fit = null;
		heights = null;
		heightsAsked = null;
		bankingLevel = false;
		marks.clear();
		loop = null;
		data = null;
		forgetCrossings();
	}

	/**
	 * The ways the lap is made of: the layout's, else the raceways' main circuit (with
	 * the public roads joining them, when they're here). The crossings found before are
	 * forgotten.
	 *
	 * @param layout the layout, null for the raceways' main circuit
	 * @param leaveOut the raceways that aren't the main circuit: a regular expression
	 *            their names match (Raceways.mainCircuit)
	 * @throws java.util.regex.PatternSyntaxException when leaveOut isn't a regular
	 *             expression: nothing's changed then but the roads joining them
	 */
	public void chooseMainCircuit(Raceways.Layout layout, String leaveOut)
	{
		List<Raceways.Way> ways = allWays;
		bridged = null;
		if (layout != null)
		{
			// the layout's ways are the lap's
			ways = layout.ways;
		}
		else if (roads != null)
		{
			bridged = RoadBridges.bridges(Raceways.racing(allWays, leaveOut), roads);
			ways = new ArrayList<Raceways.Way>(allWays);
			ways.addAll(bridged.bridges);
		}
		forgetCrossings();
		mainWays = layout != null ? layout.ways : Raceways.mainCircuit(ways, leaveOut);
		// a layout whose ways don't make a lap on their own (its relation leaves a piece
		// out): the raceways that join its loose ends, when they make one with them
		layoutJoined = new ArrayList<Raceways.Way>();
		if (layout != null && RacewayLoop.build(layout.ways, TRY_WIDTH) == null)
		{
			List<Raceways.Way> joining = Raceways.joining(layout.ways, Raceways.racing(allWays, leaveOut));
			List<Raceways.Way> with = new ArrayList<Raceways.Way>(layout.ways);
			with.addAll(joining);
			if (!joining.isEmpty() && RacewayLoop.build(with, TRY_WIDTH) != null)
			{
				mainWays = with;
				layoutJoined = joining;
			}
		}
	}

	/** the width a lap's tried with to see whether ways make one, m: any does */
	private static final double	TRY_WIDTH	= 12;

	/**
	 * @return what joins up the layout's ways (layoutJoined), as the import says it:
	 *         how many ways, their ids and how long they are; null when nothing does
	 */
	public String layoutJoinedReport()
	{
		if (layoutJoined.isEmpty())
			return null;
		double length = 0;
		List<String> ids = new ArrayList<String>();
		for (Raceways.Way w : layoutJoined)
		{
			double ky = RacewayFit.EARTH_RADIUS * Math.PI / 180, kx = ky * Math.cos(Math.toRadians(w.lat[0]));
			for (int i = 1; i < w.lat.length; i++)
				length += Math.hypot((w.lat[i] - w.lat[i - 1]) * ky, (w.lon[i] - w.lon[i - 1]) * kx);
			ids.add(w.id != 0 ? Long.toString(w.id) : "?");
		}
		return String.format(Locale.US, "its ways don't join up on their own: joined by %d raceway way%s it leaves out (way %s, %.1f m)", layoutJoined.size(),
			layoutJoined.size() == 1 ? "" : "s", String.join(", ", ids), length);
	}

	/**
	 * Overpass's query for the public roads around the raceways, for a circuit whose
	 * lap is partly on roads open the rest of the year (Le Mans): OpenStreetMap maps
	 * those stretches as roads, not raceways, so the raceways stop at them. They're
	 * asked for once for these raceways (roadsAsked).
	 *
	 * @param leaveOut the raceways that aren't the circuit's, as chooseMainCircuit has it
	 * @return the query, or null when there are no raceways to join
	 */
	public String roadsQuery(String leaveOut)
	{
		roadsAsked = true;
		List<Raceways.Way> near = Raceways.racing(allWays, leaveOut);
		return near.isEmpty() ? null : RoadBridges.query(near);
	}

	/**
	 * Reads Overpass's answer to roadsQuery: chooseMainCircuit then joins the raceways
	 * along them.
	 *
	 * @param json the answer
	 * @throws IOException when it can't be read
	 */
	public void setRoads(String json) throws IOException
	{
		roads = RoadBridges.parse(json);
		roadsJson = json;
	}

	/**
	 * Overpass's query for the ways the track crosses, for its bridges and tunnels:
	 * asked once for this circuit (crossingsAsked).
	 *
	 * @return the query, or null when there's no circuit
	 */
	public String crossingsQuery()
	{
		crossingsAsked = true;
		List<Raceways.Way> ways = new ArrayList<Raceways.Way>(mainWays);
		return ways.isEmpty() ? null : RacewayCrossings.query(ways);
	}

	/** The crossings Overpass's answer to crossingsQuery has: what setCrossings takes. */
	public static final class Crossings
	{
		/** the answer */
		final String							json;
		/** the ways in it */
		final List<RacewayCrossings.Feature>	features;
		/** the crossings between them */
		public final List<RacewayCrossings.Crossing>	found;
		/** the track's folder they were kept in, used as the download failed; null for downloaded ones */
		public File								keptWith;
		/** why the download failed, when keptWith is set */
		public String							failed;

		/**
		 * The crossings found.
		 *
		 * @param json the answer
		 * @param features the ways in it
		 * @param found the crossings between them
		 */
		Crossings(String json, List<RacewayCrossings.Feature> features, List<RacewayCrossings.Crossing> found)
		{
			this.json = json;
			this.features = features;
			this.found = found;
		}

		/**
		 * How many ways the crossings were found among.
		 *
		 * @return the ways
		 */
		public int ways()
		{
			return features != null ? features.size() : 0;
		}

		/**
		 * How long the answer was.
		 *
		 * @return its length, characters; -1 for none
		 */
		public int length()
		{
			return json != null ? json.length() : -1;
		}
	}

	/**
	 * Downloads the ways crossingsQuery asks for and finds the crossings (it can take a
	 * while: the dialog does it in the background).
	 *
	 * @param query crossingsQuery's
	 * @return the crossings
	 * @throws IOException when they can't be downloaded or read
	 */
	public static Crossings findCrossings(String query) throws IOException
	{
		String json = Raceways.overpass(query, null);
		List<RacewayCrossings.Feature> features = RacewayCrossings.parse(json);
		return new Crossings(json, features, RacewayCrossings.find(features));
	}

	/**
	 * The crossings as an import before kept them in the track's source folder
	 * (CROSSINGS_SAVED), for when they can't be downloaded: without them the road drops
	 * into the ground model's gaps under its bridges.
	 *
	 * @param folder the track's source folder
	 * @return the crossings, or null when there are none kept, they can't be read, or
	 *         they aren't this circuit's (a way of its isn't among them)
	 */
	public Crossings keptCrossings(File folder)
	{
		return folder == null ? null : keptCrossings(new File(folder, CROSSINGS_SAVED), circuitWays());
	}

	/** @return the ids of the circuit's ways */
	public Set<Long> circuitWays()
	{
		Set<Long> ids = new HashSet<Long>();
		for (Raceways.Way w : mainWays)
			if (w.id != 0)
				ids.add(w.id);
		return ids;
	}

	/**
	 * The circuit's crossings as an import of it before kept them with any of the
	 * tracks there are, for when they can't be downloaded and the new track has no
	 * folder yet (the dialog): the ones of the newest OpenStreetMap data.
	 *
	 * @param tracks the folders the tracks' (or their categories') folders are in
	 * @param ways the circuit's ways (circuitWays)
	 * @return the crossings, with the track's folder they're from (keptWith), or null when no track has them
	 */
	public static Crossings keptCrossings(List<File> tracks, Set<Long> ways)
	{
		Crossings best = null;
		String bestTime = "";
		List<File> folders = new ArrayList<File>();
		for (File top : tracks)
			for (File a : foldersIn(top))
			{
				folders.add(a);
				folders.addAll(java.util.Arrays.asList(foldersIn(a)));
			}
		for (File track : folders)
		{
			Crossings c = keptCrossings(new File(new File(track, utils.SourceFolder.NAME), CROSSINGS_SAVED), ways);
			if (c == null)
				continue;
			String time = Raceways.osmTimestamp(c.json);
			if (time == null)
				time = "";
			if (best == null || time.compareTo(bestTime) > 0)
			{
				best = c;
				best.keptWith = track;
				bestTime = time;
			}
		}
		return best;
	}

	private static File[] foldersIn(File folder)
	{
		File[] in = folder == null ? null : folder.listFiles(File::isDirectory);
		return in == null ? new File[0] : in;
	}

	/** @return a file's crossings, null when it isn't there, can't be read, or hasn't all of the ways */
	private static Crossings keptCrossings(File file, Set<Long> ways)
	{
		if (!file.isFile() || ways.isEmpty())
			return null;
		try
		{
			String json = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
			// (another circuit's, mostly: not read further)
			if (!json.contains(Long.toString(ways.iterator().next())))
				return null;
			List<RacewayCrossings.Feature> features = RacewayCrossings.parse(json);
			Set<Long> there = new HashSet<Long>();
			for (RacewayCrossings.Feature f : features)
				there.add(f.id);
			return !there.containsAll(ways) ? null : new Crossings(json, features, RacewayCrossings.find(features));
		}
		catch (IOException | RuntimeException e)
		{
			return null;
		}
	}

	/**
	 * Keeps the crossings found, for the heights across the track's bridges and tunnels.
	 *
	 * @param found findCrossings's
	 */
	public void setCrossings(Crossings found)
	{
		crossings = found.found;
		crossingsJson = found.json;
		crossingFeatures = found.features;
		String time = found.keptWith == null ? null : Raceways.osmTimestamp(found.json);
		crossingsKept = found.keptWith == null ? null : "the ones kept with the track " + found.keptWith.getName() + " are used"
			+ (time == null ? "" : " (OpenStreetMap's data as of " + time + ")");
	}

	/**
	 * The crossings' download failed: the heights aren't straightened across the bridges.
	 *
	 * @param detail why, in full (each server's answer)
	 * @param brief why, in short
	 */
	public void crossingsFailed(String detail, String brief)
	{
		crossingsFailedDetail = detail;
		crossingsFailed = brief;
	}

	/** The crossings before (another place's, or another layout's) forgotten (crossingsForgotten told first). */
	public void forgetCrossings()
	{
		if (crossingsForgotten != null)
			crossingsForgotten.run();
		crossings = new ArrayList<RacewayCrossings.Crossing>();
		crossingFeatures = new ArrayList<RacewayCrossings.Feature>();
		crossingsAsked = false;
		crossingsJson = null;
		crossingsKept = null;
		crossingsFailed = null;
		crossingsFailedDetail = null;
	}

	/**
	 * The center line: the main circuit's ways (or the layout's) chained into a loop,
	 * with its widths, the straights marked made straight, and its start: where it was
	 * given (setStart) before, else the layout's start-finish line, else the one
	 * OpenStreetMap marks on the raceway, else the middle of the longest straight. The
	 * heights downloaded before are forgotten.
	 *
	 * @param layout the layout, null for the raceways' main circuit
	 * @param width the width where OpenStreetMap has none, m
	 * @param straighten how near a line the raceway must keep to be made straight, m;
	 *            0 for not
	 * @param widthBlend how far each side of a change in OpenStreetMap's width it
	 *            blends, m (variable widths only)
	 * @param spline how far the splines may be from OpenStreetMap's points, m
	 * @param round whether to round the line where it turns tighter than the road is wide
	 * @return whether there's a loop: false when the ways don't join up into one
	 */
	public boolean buildLoop(Raceways.Layout layout, double width, double straighten, double widthBlend, double spline, boolean round)
	{
		double[] keep = loop != null ? new double[] { loop.x[loopStart], loop.y[loopStart] } : null;
		loopWidth = width;
		loopStraighten = straighten;
		loopWidthBlend = widthBlend;
		loopSpline = spline;
		// the start-finish lines OpenStreetMap marks: the lap goes through one (at a fork, not into a pit lane)
		List<double[]> lines = new ArrayList<double[]>();
		if (layout != null && !Double.isNaN(layout.startLat))
			lines.add(new double[] { layout.startLat, layout.startLon });
		if (starts != null)
			for (double[] s : starts)
				lines.add(new double[] { s[0], s[1] });
		loop = mainWays.isEmpty() ? null : RacewayLoop.build(mainWays, loopWidth, loopStraighten, lines, loopSpline);
		// a variable-width track's edges are its surface's outline; a fixed-width track has
		// none: the same width each side all round, the edge heights sampled there
		if (loop != null && variableWidths)
		{
			loop.setWidthBlend(loopWidthBlend);
			// (a pit lane in one area with the road isn't the road)
			List<Raceways.Way> pitLanes = new ArrayList<Raceways.Way>();
			for (Raceways.Way w : allWays)
				if (w.pitLane && !w.area)
					pitLanes.add(w);
			loop.setPitLanes(pitLanes);
			loop.setOutlines(outlines, loopSpline);
		}
		else if (loop != null)
			// (the width from the outline where OpenStreetMap has no width tags)
			loop.setFixedWidth(outlines, loopSpline);
		// where OpenStreetMap's line turns tighter than the road is wide: rounded when asked
		tightFound = loop == null ? null : loop.tightPlaces();
		tightMoved = loop != null && round && !tightFound.isEmpty() ? loop.roundTight() : 0;
		tightLeft = loop == null || tightMoved == 0 ? (tightFound == null ? 0 : tightFound.size()) : loop.tightPlaces().size();
		heights = null;
		heightsAsked = null;
		bankingLevel = false;
		fit = null;
		if (loop == null)
		{
			data = null;
			return false;
		}
		// the straights marked, exactly straight
		double length = 0;
		List<double[]> shown = new ArrayList<double[]>();
		for (double[] m : marks)
		{
			double[] a = loop.xy(m[0], m[1]), b = loop.xy(m[2], m[3]);
			int ia = loop.nearest(a[0], a[1]), ib = loop.nearest(b[0], b[1]);
			double straight = loop.straightBetween(ia, ib);
			length += straight;
			if (straight > 0)
			{
				double[] la = loop.latLon(loop.x[ia], loop.y[ia]), lb = loop.latLon(loop.x[ib], loop.y[ib]);
				shown.add(new double[] { la[0], la[1], lb[0], lb[1] });
			}
		}
		marksShown = shown;
		marked = length;
		// the start where it was (a new width), else the guess
		startFromLayout = false;
		startFromTag = false;
		int tagged = keep != null && startClicked ? -1 : taggedStart();
		int taggedKind = startKind;
		if (keep != null && startClicked)
			loopStart = loop.nearest(keep[0], keep[1]);
		else if (layout != null && !Double.isNaN(layout.startLat))
		{
			// the layout's start-finish line
			double[] s = loop.xy(layout.startLat, layout.startLon);
			loopStart = loop.nearest(s[0], s[1]);
			startFromLayout = true;
			startKind = layout.startKind;
		}
		else if (tagged >= 0)
		{
			// the start-finish line marked on the raceway
			loopStart = tagged;
			startFromTag = true;
			startKind = taggedKind;
		}
		else
		{
			loopStart = loop.longestStraightMiddle();
			startClicked = false;
		}
		data = loop.data(0);
		data[4] = data[5] = null;
		// the loop is OpenStreetMap's own line, already in place: fitting it to the
		// raceways could put it on another layout's ways, or nowhere near
		fit = RacewayFit.exact(loop.lat0, loop.lon0);
		return true;
	}

	/**
	 * Starts the track at the loop's point nearest a place (a click, the command's
	 * file), when it's within START_REACH of the loop: it stays there as the loop is
	 * built again (buildLoop).
	 *
	 * @param lat the place's latitude
	 * @param lon its longitude
	 * @return whether it's that near the loop (false: the start is as it was)
	 */
	public boolean setStart(double lat, double lon)
	{
		double[] p = loop.xy(lat, lon);
		int i = loop.nearest(p[0], p[1]);
		if (Math.hypot(loop.x[i] - p[0], loop.y[i] - p[1]) > START_REACH)
			return false;
		loopStart = i;
		startClicked = true;
		return true;
	}

	/**
	 * The circuit's name: its layout's (in English when it has one), else the one most
	 * of its ways have.
	 *
	 * @param layout the layout the lap is made of, null for the main circuit
	 * @return the name, or null for none
	 */
	public String circuitName(Raceways.Layout layout)
	{
		if (layout != null && (layout.english != null || layout.name != null))
			return layout.english != null ? layout.english : layout.name;
		return loop != null ? loop.name : null;
	}

	/**
	 * The center line from the start, the way round it goes, with the heights when
	 * they're downloaded (level across when bankingLevel).
	 *
	 * @return it, as RacewayLoop.data has it
	 */
	public double[][] oriented()
	{
		double[][] c = loop.data(loopStart);
		if (heights != null)
		{
			int n = loop.size();
			c[4] = new double[n];
			c[5] = new double[n];
			for (int k = 0; k < n; k++)
			{
				int i = (loopStart + k) % n;
				double l = heights.left[i], r = heights.right[i];
				if (bankingLevel)
					// level across (no banking): the center line's height (else the middle of the edges')
					l = r = heights.centre != null ? heights.centre[i] : (l + r) / 2;
				c[4][k] = l;
				c[5][k] = r;
			}
		}
		return c;
	}

	/** how many of the loop's points are tried at most, spread along it, to see whether a source covers it */
	private static final int	COVER_TRIES	= 64;

	/**
	 * Whether a source may have terrain at any of the loop's points: a track on the
	 * edge of a region still gets the region's.
	 *
	 * @param s an elevation source
	 * @return whether it may
	 */
	public boolean coversLoop(ElevationSource s)
	{
		int n = loop.size(), step = Math.max(1, n / COVER_TRIES);
		for (int i = 0; i < n; i += step)
		{
			double[] at = loop.latLon(loop.x[i], loop.y[i]);
			if (s.covers(at[0], at[1]))
				return true;
		}
		return false;
	}

	/**
	 * Whether a source covers the track's first point.
	 *
	 * @param s an elevation source, or null
	 * @return whether it does (false before there's a loop)
	 */
	public boolean coversStart(ElevationSource s)
	{
		if (s == null || fit == null || data == null)
			return false;
		double[] at = fit.toLatLon(data[0][0], data[1][0]);
		return s.covers(at[0], at[1]);
	}

	/** The heights' download along the loop's edges, as it was when asked for (heightsJob). */
	public static final class HeightsJob
	{
		/** the loop's center line and widths from its first point */
		final double[][]				d;
		/** where it is on the earth */
		final RacewayFit				f;
		/** the center line's spline, as d has it: the edges square to it, the samples along it */
		final TrackFitter.CentreLine	centre;
		/** how far along the center line each point is, and (last) the lap's length */
		final double[]					at;
		/** the source asked */
		public final ElevationSource	source;
		/** how far apart the heights are sampled along each edge, m */
		public final double				spacing;

		/**
		 * The download as it's asked for.
		 *
		 * @param d the loop's center line and widths from its first point
		 * @param f where it is on the earth
		 * @param centre the center line's spline, as d has it
		 * @param source the source asked
		 * @param spacing how far apart along each edge, m
		 */
		HeightsJob(double[][] d, RacewayFit f, TrackFitter.CentreLine centre, ElevationSource source, double spacing)
		{
			this.d = d;
			this.f = f;
			this.centre = centre;
			this.at = EdgeHeights.along(d[0], d[1], centre);
			this.source = source;
			this.spacing = spacing;
		}

		/**
		 * Downloads the heights (it can take a while: the dialog does it in the background).
		 *
		 * @param progress told how far it's got, and asked whether to go on
		 * @return the heights
		 * @throws IOException when they can't be downloaded
		 */
		public EdgeHeights download(EdgeHeights.Progress progress) throws IOException
		{
			return EdgeHeights.edges(d[0], d[1], d[2], d[3], centre, f, INSET, spacing, source, progress);
		}
	}

	/**
	 * The heights' download along the loop's edges.
	 *
	 * @param source the elevation source
	 * @param spacing how far apart along each edge, m
	 * @return the download, or null when there's no loop with widths
	 */
	public HeightsJob heightsJob(ElevationSource source, double spacing)
	{
		if (fit == null || data == null || data[2] == null || source == null)
			return null;
		// the center line's spline, as data has it (from the loop's first point): the edges square to it, the samples along it
		return new HeightsJob(data, fit, loop == null ? null : loop.centreLine(0), source, spacing);
	}

	/** What setHeights did across the track's bridges and tunnels. */
	public static final class Bridged
	{
		/** what was done, for the heights' report: null for nothing */
		public final String	text;
		/** the crossings with the track OSM gives no order for */
		public final int	unknown;

		/**
		 * What was done.
		 *
		 * @param text what was done, for the heights' report: null for nothing
		 * @param unknown the crossings with the track OSM gives no order for
		 */
		Bridged(String text, int unknown)
		{
			this.text = text;
			this.unknown = unknown;
		}
	}

	/**
	 * Keeps the heights downloaded, straightened across the track's bridges and
	 * tunnels where the elevation data has the terrain under (or a deck over) the
	 * track (the crossings found by then). Whether they bank the track is set apart
	 * (bankingLevel, banking).
	 *
	 * @param job the download
	 * @param got what it downloaded
	 * @return what was done across the bridges and tunnels
	 */
	public Bridged setHeights(HeightsJob job, EdgeHeights got)
	{
		heights = got;
		// before the heights are written or shown: across the bridges and tunnels
		TrackCrossings bridges = trackCrossings(job.d, job.at);
		String done = bridgeHeights(heights, job.at, bridges);
		heightsSource = heights.sources != null ? heights.sources : job.source.name;
		heightsAsked = job.source;
		// what failed on the way: the heights came, but not the best there are
		for (String problem : got.problems)
			logDownload("Elevations along the edges, a part of them", System.currentTimeMillis(), -1, 0, "failed: " + problem);
		final String credit = heights.credit != null ? heights.credit : job.source.credit;
		boundsWriter = (out, name) -> EdgeHeights.writeBounds(out, name, job.d[0], job.d[1], job.d[2], job.d[3], got.left, got.right, job.centre, job.f,
			INSET, credit, Raceways.osmTimestamp(racewaysJson));
		return new Bridged(done, bridges.unknown);
	}

	/**
	 * What the project keeps as its elevation source (Properties.setElevationSource):
	 * the sources the heights came from, and the one chosen when none came from it, so
	 * a source that only gives a height at a time isn't taken for the track's own where
	 * a whole area is wanted (an elevation map's).
	 *
	 * @return their names; null without heights
	 */
	public String projectSource()
	{
		if (heights == null)
			return null;
		return heightsAsked == null || heightsSource.contains(heightsAsked.name) ? heightsSource : heightsSource + ", " + heightsAsked.name;
	}

	/** Whether heights bank the track (banking). */
	public enum Banking
	{
		/** they do: the data is fine enough */
		BANK,
		/** they don't: the data is too coarse, the track level across */
		LEVEL,
		/** the data is at the limit (EdgeHeights.BANKING_SPACING): it's the user's choice */
		ASK
	}

	/**
	 * Whether the elevation data is fine enough for the track's banking: coarser than
	 * EdgeHeights.BANKING_SPACING, the track level across; at it, the user's choice;
	 * finer (or not known), used.
	 *
	 * @param spacing how far apart the coarsest data the heights came from has its samples, m
	 * @return whether they bank it
	 */
	public static Banking banking(double spacing)
	{
		double limit = EdgeHeights.BANKING_SPACING;
		if (Double.isNaN(spacing) || spacing < limit - 1e-9)
			return Banking.BANK;
		return spacing > limit + 1e-9 ? Banking.LEVEL : Banking.ASK;
	}

	/**
	 * How close the heights' spline keeps to the data: about its noise, a few
	 * centimeters for lidar, more for coarser data.
	 *
	 * @param resolution how far apart the elevation data has its samples, m
	 * @return the tolerance, m
	 */
	public static double heightSpline(double resolution)
	{
		return resolution <= 1 ? 0.05 : resolution <= 5 ? 0.1 : resolution <= 10 ? 0.25 : 1;
	}

	/**
	 * Fits the track to the loop from its start, with its heights when they're
	 * downloaded: its center line's spline, its outline's edges (variable widths), its
	 * kerbs' ends when asked and the heights' inset are set in the options. What it was
	 * fitted to and how is kept, to fit it again (reimport, importRecord).
	 *
	 * @param options the fit's options, the rest of them set
	 * @param kerbEnds whether segments end where kerbs end
	 * @return the track fitted
	 * @throws RuntimeException when it can't be fitted: nothing's kept then
	 */
	public TrackFitter.Result fit(TrackFitter.Options options, boolean kerbEnds)
	{
		double[][] c = oriented();
		// the center line: the spline, from the start the way the track goes (none when
		// it's made straight: its points are then off the spline)
		options.centre = loop.centreLine(loopStart);
		// the outline's edges (a variable-width track): the widths measured from the fitted
		// center line out to them (none for a fixed-width track or without an outline)
		options.edges = options.centre != null && variableWidths ? TrackFitter.edges(loop.edgeSplines()) : null;
		if (kerbEnds)
			options.preferredEnds = kerbEnds(c, options.centre);
		// the heights downloaded are sampled this far inside the edges
		if (heights != null)
			options.heightInset = INSET;
		double[] start = fit != null ? fit.start(c[0], c[1]) : null;
		TrackFitter.Result result = TrackFitter.importData(c, start, options);
		importedData = c;
		importedStart = start;
		importedOptions = options;
		return result;
	}

	/**
	 * The track imported again as it was (fit), with segments that end at breaks: for
	 * the barriers' ends.
	 *
	 * @param breaks where segments are to end, m along the data's center line
	 * @param zipped where the barriers' sides are zipped, m along the data's center
	 *            line (TrackFitter.Options.zipped)
	 * @param corners how the zipped corners are fitted, or null as they were
	 * @param cornersTolerance their tolerance, m
	 * @return the track, or null when it can't be fitted (or wasn't before)
	 */
	public TrackFitter.Result reimport(double[] breaks, double[] zipped, TrackFitter.Zipped corners, double cornersTolerance)
	{
		if (importedData == null)
			return null;
		TrackFitter.Options options = importedOptions;
		TrackFitter.Zipped was = options.zippedCorners;
		double wasTolerance = options.zippedTolerance;
		options.breaks = breaks;
		options.zipped = zipped;
		if (corners != null)
		{
			options.zippedCorners = corners;
			options.zippedTolerance = cornersTolerance;
		}
		try
		{
			return TrackFitter.importData(importedData, importedStart, options);
		}
		catch (RuntimeException e)
		{
			return null;
		}
		finally
		{
			options.breaks = null;
			options.zipped = null;
			options.zippedCorners = was;
			options.zippedTolerance = wasTolerance;
		}
	}

	/**
	 * Where the tight places are (tightFound), for what the dialog and the report say.
	 *
	 * @return how far each is from the start, m, round the track
	 */
	public String tightWhere()
	{
		int n = loop.size();
		double step = loop.length() / n;
		List<Long> at = new ArrayList<Long>();
		for (int[] place : tightFound)
		{
			int len = ((place[1] - place[0]) % n + n) % n;
			at.add(Math.round(((place[0] + len / 2 - loopStart) % n + n) % n * step));
		}
		java.util.Collections.sort(at);
		StringBuilder s = new StringBuilder();
		for (int i = 0; i < at.size(); i++)
			s.append(i == 0 ? "" : i == at.size() - 1 ? " and " : ", ").append(at.get(i));
		return s.append(" m from the start").toString();
	}

	/**
	 * The import report's line on the tight places.
	 *
	 * @return it
	 */
	public String tightReport()
	{
		if (tightFound == null || tightFound.isEmpty())
			return "none";
		String found = tightFound.size() + " where OpenStreetMap's line turns tighter than the road is wide (" + tightWhere() + ")";
		return tightMoved == 0 ? found + ", left as they are"
			: found + String.format(Locale.US, ", rounded: moved %s m at most%s", number(Math.round(tightMoved * 100) / 100.0),
				tightLeft == 0 ? "" : ", " + tightLeft + " still tight");
	}

	/**
	 * How the track was imported, a line each: when, from which of OpenStreetMap's
	 * data, the circuit and its start, and every setting the import used (for the
	 * project: Properties.getOsmImport).
	 *
	 * @param options the fit's options (fit)
	 * @param layout the layout the lap is made of, null for the main circuit
	 * @param leaveOut the raceways that aren't the main circuit (chooseMainCircuit)
	 * @param kerbEnds whether segments end where kerbs end
	 * @param then what's done after the import, as the report says it (like "barriers,
	 *            no background image, an elevation map")
	 * @param editor the editor and its build (utils.EditorJar.editor)
	 * @param result the track fitted, or null
	 * @return the lines
	 */
	public String describe(TrackFitter.Options options, Raceways.Layout layout, String leaveOut, boolean kerbEnds, String then, String editor,
		TrackFitter.Result result)
	{
		StringBuilder b = new StringBuilder();
		java.util.function.BiConsumer<String, String> line = (k, v) -> b.append(b.length() == 0 ? "" : "\n").append(k).append(": ").append(v);
		line.accept("Imported from OpenStreetMap", java.time.format.DateTimeFormatter.ISO_INSTANT.format(java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)));
		line.accept("Editor", editor);
		String osm = osmTimestamp();
		line.accept("OpenStreetMap's data as of", osm != null ? osm : "not known");
		line.accept("Circuit", layout != null ? layout.toString() + " (relation " + layout.id + ")"
			: "the main circuit of the raceways, leaving out " + leaveOut);
		if (layout != null && layoutJoinedReport() != null)
			line.accept("Layout", layoutJoinedReport());
		if (loop != null)
		{
			double[] at = loop.latLon(loop.x[loopStart], loop.y[loopStart]);
			line.accept("Loop", String.format(Locale.US, "%.3f km, %d of its %d points with both edges from the outline", loop.length() / 1000, loop.outlined(), loop.size()));
			line.accept("Start", String.format(Locale.US, "%.7f, %.7f", at[0], at[1]));
		}
		line.accept("Width where OpenStreetMap has none", number(loopWidth) + " m");
		line.accept("Straighten", loopStraighten > 0 ? number(loopStraighten) + " m" : "none");
		if (variableWidths)
			line.accept("Width changes", loopWidthBlend > 0 ? "blended over " + number(loopWidthBlend) + " m each side" : "steps");
		line.accept("Tight corners", tightReport());
		line.accept("Splines through OpenStreetMap's points", loopSpline > 0 ? "within " + number(loopSpline) + " m, sharp corners kept" : "none");
		line.accept("Sample spacing", number(options.sampleSpacing) + " m");
		line.accept("Track step", number(options.trackStep) + " m");
		line.accept("Line smoothing", options.centre != null ? "none (the center line is the spline)" : number(options.smoothing) + " m (made straight, off the spline)");
		// (with variable widths only: CSR, experimental)
		if (variableWidths)
			line.accept("Width smoothing", number(options.widthSmoothing) + " m");
		line.accept("Height profile", options.heightSpline > 0 ? "a spline within " + number(options.heightSpline) + " m of the elevation data, segments within "
			+ number(options.heightTolerance) + " m" : options.heightSmoothing > 0 ? "smoothed " + number(options.heightSmoothing) + " m" : "as the data has them");
		line.accept("Heading tolerance", number(options.headingTolerance) + " rad");
		if (variableWidths)
			line.accept("Width tolerance", options.widthTolerance >= 1e9 ? "none (one width all round)" : number(options.widthTolerance) + " m");
		line.accept("Spirals", options.spirals ? "within " + number(options.spiralTolerance) + " m" : "none");
		line.accept("Segments ending at kerbs", kerbEnds ? "yes" : "no");
		line.accept("Heights", heights != null ? heightsSource + (Double.isNaN(heights.resolution) ? ""
			: String.format(Locale.US, ", data %s m apart at the coarsest", number(heights.resolution))) : "none (flat)");
		if (heights != null)
			line.accept("Banking", bankingLevel ? "none (level across at the center line's heights: the elevation data too coarse, or not wanted, for banking)"
				: "from the heights");
		line.accept("Then", then);
		if (result != null)
			line.accept("Result", result.summary().split("\\R")[0]);
		return b.toString();
	}

	/**
	 * A number as the report has it.
	 *
	 * @param v the number
	 * @return it with at most four decimals, none after its last digit
	 */
	private static String number(double v)
	{
		String s = String.format(Locale.US, "%.4f", v).replaceFirst("0+$", "");
		return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
	}

	/**
	 * the downloads made or tried for the import, a line each in the order they ended,
	 * for the import's report (downloadsReport): what, when it started, how long it
	 * took, how much came, how many tries, and what came of it
	 */
	private final List<String>	downloadLog	= new ArrayList<String>();

	/**
	 * Notes a download that ended, for the import's report.
	 *
	 * @param what what was downloaded, and from where
	 * @param started when it started (System.currentTimeMillis)
	 * @param bytes how much came (-1 when not known)
	 * @param tries how many tries it took (0 when not known)
	 * @param result what came of it: the dialog's own words (HTML or text), or the command's
	 */
	public void logDownload(String what, long started, long bytes, int tries, String result)
	{
		StringBuilder b = new StringBuilder(what).append(": started ");
		b.append(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(started), java.time.ZoneId.systemDefault()).withNano(0)
			.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME).replace('T', ' '));
		b.append(", ").append((System.currentTimeMillis() - started + 500) / 1000).append(" s");
		if (bytes >= 0)
			b.append(String.format(Locale.US, ", %,d KB", (bytes + 1023) / 1024));
		if (tries > 1)
			b.append(", ").append(tries).append(" tries");
		b.append("\n    ").append(plainText(result).replace("\n", "\n    "));
		downloadLog.add(b.toString());
	}

	/**
	 * The downloads made or tried (logDownload), for the import's report.
	 *
	 * @return a line each and its result under it; null for none
	 */
	public String downloadsReport()
	{
		return downloadLog.isEmpty() ? null : String.join("\n", downloadLog);
	}

	/**
	 * The elevation source and what the heights came from, a line each, for the
	 * import's report: the source chosen (its credit, resolution, the spacing asked
	 * for, whether it sends areas whole), and with heights the sources they came from
	 * (finest first), the surveys and when they were, how many points at each data spacing, the coarsest, missing
	 * points, banking and the edges' range.
	 *
	 * @param chosen the source chosen, null for none (flat)
	 * @param spacing how far apart along each edge the heights were asked for, m, as
	 *            it was given
	 * @return the lines
	 */
	public String elevationReport(ElevationSource chosen, String spacing)
	{
		StringBuilder b = new StringBuilder();
		if (chosen == null)
			b.append("Source chosen: none (the track is flat)\n");
		else
		{
			b.append("Source chosen: ").append(chosen.name).append('\n');
			b.append("  credit: ").append(chosen.credit).append('\n');
			b.append("  resolution: ").append(number(chosen.resolution)).append(" m; its usual spacing along an edge ").append(number(chosen.spacing)).append(" m\n");
			b.append("  sends: ").append(chosen.sendsAreas() ? "areas whole (the same pixels for the edges, the barriers and the terrain map)" : "heights point by point")
				.append('\n');
			b.append("  sampled every: ").append(spacing).append(" m along each edge\n");
		}
		if (heights == null)
		{
			b.append("Heights: none downloaded\n");
			return b.toString();
		}
		b.append("Heights from: ").append(heightsSource).append('\n');
		if (heights.credit != null)
			b.append("  credit: ").append(heights.credit).append('\n');
		// which surveys they're from and when those were: a road built since isn't in them
		for (java.util.Map.Entry<String, Integer> e : heights.surveys.entrySet())
			b.append("  survey: ").append(e.getKey()).append(String.format(Locale.US, " (%,d points)", e.getValue())).append('\n');
		for (String problem : heights.problems)
			b.append("  not all of it: ").append(problem).append('\n');
		b.append(String.format(Locale.US, "  %,d points sampled, %,d missing (filled from their neighbors)%n", heights.sampled, heights.missing));
		if (heights.putRight > 0)
			b.append(String.format(Locale.US, "  %,d edge heights put right from the other edge and the middle (off where they weren't)%n", heights.putRight));
		b.append(String.format(Locale.US, "  edges: the middle's heights plus each edge's height from it, smoothed over %.0f m each way%n", EdgeHeights.CROSSFALL_ALONG));
		b.append("  coarsest data spacing: ").append(Double.isNaN(heights.resolution) ? "not known" : number(heights.resolution) + " m").append('\n');
		if (heights.resolutions != null)
		{
			// how many of the track's points have data that fine
			java.util.TreeMap<Double, Integer> by = new java.util.TreeMap<Double, Integer>();
			int unknown = 0;
			for (double r : heights.resolutions)
				if (Double.isNaN(r))
					unknown++;
				else
					by.merge(Math.round(r * 100) / 100.0, 1, Integer::sum);
			StringBuilder spread = new StringBuilder();
			for (java.util.Map.Entry<Double, Integer> e : by.entrySet())
				spread.append(spread.length() == 0 ? "" : ", ").append(number(e.getKey())).append(" m: ").append(e.getValue());
			if (unknown > 0)
				spread.append(spread.length() == 0 ? "" : ", ").append("not known: ").append(unknown);
			b.append("  the track's points by data spacing: ").append(spread).append('\n');
		}
		b.append("  banking: ").append(bankingLevel ? "none (level across at the center line's heights)" : "from the heights").append('\n');
		b.append("  ").append(heightRange(heights.left, heights.right)).append('\n');
		return b.toString();
	}

	/**
	 * Words without their HTML (the dialog's), for the report.
	 *
	 * @param html the words, maybe HTML; null for none
	 * @return them with a line break each, the entities as characters; empty for none
	 */
	private static String plainText(String html)
	{
		if (html == null)
			return "";
		return html.replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("<[^>]*>", "").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
			.replace("&quot;", "\"").replace("&amp;", "&").replaceAll("[ \\t]+", " ").replaceAll(" *\n *", "\n").trim();
	}

	/**
	 * The edges' heights' range, as the dialog and the report say it.
	 *
	 * @param zl the left edge's heights
	 * @param zr the right edge's
	 * @return "Edges ... to ... m high, ... m range."
	 */
	public static String heightRange(double[] zl, double[] zr)
	{
		double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
		for (double[] z : new double[][] { zl, zr })
			for (double v : z)
			{
				min = Math.min(min, v);
				max = Math.max(max, v);
			}
		return String.format(Locale.US, "Edges %.1f to %.1f m high, %.1f m range.", min, max, max - min);
	}

	/**
	 * When OpenStreetMap's data the raceways are from was.
	 *
	 * @return the time (UTC), or null when not known
	 */
	public String osmTimestamp()
	{
		return Raceways.osmTimestamp(racewaysJson);
	}

	/**
	 * Keeps what was downloaded for the imported track in its source folder
	 * (utils.SourceFolder): OpenStreetMap's raceways (RACEWAYS_SAVED), the edges'
	 * heights (HEIGHTS_SAVED), the public roads (ROADS_SAVED) and the bridges and
	 * tunnels (CROSSINGS_SAVED), each when it was downloaded, and the splines the
	 * track was made from (RacewaySplines.SAVED) when it was made with them.
	 *
	 * @param folder the track's source folder
	 * @param name the track's name, for the heights' file
	 * @return the files written
	 * @throws IOException when one can't be written
	 */
	public List<String> saveDownloads(File folder, String name) throws IOException
	{
		List<String> written = new ArrayList<String>();
		RacewaySplines splines = RacewaySplines.of(loop, osmTimestamp());
		boolean any = racewaysJson != null || roadsJson != null || crossingsJson != null || boundsWriter != null || splines != null;
		if (!any)
			return written;
		if (!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory())
			throw new IOException("can't make the folder " + folder);
		if (racewaysJson != null)
		{
			Files.write(new File(folder, RACEWAYS_SAVED).toPath(), racewaysJson.getBytes(StandardCharsets.UTF_8));
			written.add(RACEWAYS_SAVED);
		}
		if (boundsWriter != null)
		{
			boundsWriter.write(new File(folder, HEIGHTS_SAVED), name);
			written.add(HEIGHTS_SAVED);
		}
		if (roadsJson != null)
		{
			Files.write(new File(folder, ROADS_SAVED).toPath(), roadsJson.getBytes(StandardCharsets.UTF_8));
			written.add(ROADS_SAVED);
		}
		if (crossingsJson != null)
		{
			Files.write(new File(folder, CROSSINGS_SAVED).toPath(), crossingsJson.getBytes(StandardCharsets.UTF_8));
			written.add(CROSSINGS_SAVED);
		}
		// the splines the track was made from, for Import features; none left from an
		// import before when this one has none
		File splinesFile = new File(folder, RacewaySplines.SAVED);
		if (splines != null)
		{
			splines.write(splinesFile);
			written.add(RacewaySplines.SAVED);
		}
		else if (splinesFile.isFile())
			splinesFile.delete();
		return written;
	}

	/**
	 * What the import fitted the track to, to fit it again later (utils.ImportRecord:
	 * kept in the track's source folder).
	 *
	 * @return it, or null before a fit
	 */
	public utils.ImportRecord importRecord()
	{
		if (importedData == null || importedOptions == null)
			return null;
		double from = loop != null && importedOptions.centre != null ? loop.alongSpline()[loopStart] : 0;
		return utils.ImportRecord.of(importedData, importedStart, importedOptions, importedOptions.centre, from);
	}

	/** The track's bridges and tunnels, as OSM has them, where the heights are to be checked for the terrain under or over them. */
	private static final class TrackCrossings
	{
		/** None yet. */
		TrackCrossings()
		{
		}

		/** each: the first and last point known to be on it (the crossing's point twice, for a crossing), forward around the lap */
		final List<int[]> spans = new ArrayList<int[]>();
		/** each: whether its span is a mapped bridge or tunnel (rather than a crossing's point) */
		final List<Boolean> mapped = new ArrayList<Boolean>();
		/** each: whether the track is the upper way (a bridge), else the lower (a tunnel) */
		final List<Boolean> above = new ArrayList<Boolean>();
		/** the crossings with the track OSM gives no order for */
		int unknown;

		/**
		 * Adds one.
		 *
		 * @param from the first point known to be on it, forward around the lap
		 * @param to the last
		 * @param isMapped whether it's a mapped bridge or tunnel (rather than a crossing's point)
		 * @param isAbove whether the track is the upper way (a bridge), else the lower (a tunnel)
		 */
		void add(int from, int to, boolean isMapped, boolean isAbove)
		{
			spans.add(new int[] { from, to });
			mapped.add(isMapped);
			above.add(isAbove);
		}
	}

	/** crossings closer than this along the track are one bridge (the pit lane beside the track over the same road), m */
	private static final double SAME_BRIDGE = EdgeHeights.BRIDGE_SEARCH / 2;

	/**
	 * The track's bridges and tunnels as OSM tags them: the track's own ways tagged as a
	 * bridge or tunnel (or a layer other than 0), over their length, and the other ways
	 * the track crosses whose order OSM gives, at the crossing.
	 *
	 * @param d the track's points (x, y, widths), from the loop's first
	 * @param at how far along the center line each point is, and (last) the lap's length
	 * @return them, as far as the loop's points along it
	 */
	private TrackCrossings trackCrossings(double[][] d, double[] at)
	{
		int n = d[0].length;
		TrackCrossings result = new TrackCrossings();
		if (loop == null || (crossings.isEmpty() && crossingFeatures.isEmpty()))
			return result;
		double total = at[n];

		Set<Long> trackIds = new HashSet<Long>();
		for (Raceways.Way w : mainWays)
			if (w.id != 0)
				trackIds.add(w.id);

		// 1. the track's own ways tagged as a bridge or tunnel: from end to end
		Set<Long> mappedWayIds = new HashSet<Long>();
		for (RacewayCrossings.Feature f : crossingFeatures)
		{
			if (!trackIds.contains(f.id) || f.lat.length < 2)
				continue;
			Integer level = f.level();
			if (level == null || level.intValue() == 0)
				continue;
			double[] pStart = loop.xy(f.lat[0], f.lon[0]);
			double[] pEnd = loop.xy(f.lat[f.lat.length - 1], f.lon[f.lon.length - 1]);
			int iStart = loop.nearest(pStart[0], pStart[1]);
			int iEnd = loop.nearest(pEnd[0], pEnd[1]);
			int forwardSteps = (iEnd - iStart + n) % n;
			int backwardSteps = (iStart - iEnd + n) % n;
			if (forwardSteps <= backwardSteps && forwardSteps < n / 2)
				result.add(iStart, iEnd, true, level.intValue() > 0);
			else if (backwardSteps < n / 2)
				result.add(iEnd, iStart, true, level.intValue() > 0);
			else
				continue;
			mappedWayIds.add(f.id);
		}

		// 2. the other crossings with the track whose order OSM gives: at the crossing
		for (RacewayCrossings.Crossing c : crossings)
		{
			boolean firstIsTrack = trackIds.contains(c.firstWayId);
			boolean secondIsTrack = trackIds.contains(c.secondWayId);
			if (!firstIsTrack && !secondIsTrack)
				continue;
			if (c.firstWay == RacewayCrossings.Crossing.Relation.UNKNOWN)
			{
				result.unknown++;
				continue;
			}
			// the track's way at the crossing; both the track's (a figure 8): the upper one
			long trackWay = firstIsTrack && secondIsTrack ? c.aboveWayId() : firstIsTrack ? c.firstWayId : c.secondWayId;
			if (mappedWayIds.contains(trackWay))
				continue;
			double[] xy = loop.xy(c.latitude, c.longitude);
			int mid = loop.nearest(xy[0], xy[1]);
			boolean same = false;
			for (int[] span : result.spans)
			{
				double before = at[span[0]] - at[mid], after = at[mid] - at[span[1]];
				before = before < -total / 2 ? before + total : before > total / 2 ? before - total : before;
				after = after < -total / 2 ? after + total : after > total / 2 ? after - total : after;
				same |= before <= SAME_BRIDGE && after <= SAME_BRIDGE;
			}
			if (!same)
				result.add(mid, mid, false, trackWay == c.aboveWayId());
		}
		return result;
	}

	/**
	 * The heights straight across each of the track's bridges and tunnels where the
	 * elevation data has the terrain under (or a deck over) the track there.
	 *
	 * @param h the heights, straightened in place
	 * @param at how far along the center line each point is, and (last) the lap's length
	 * @param found the bridges and tunnels (trackCrossings)
	 * @return what was done, for the heights' report: null for nothing
	 */
	private static String bridgeHeights(EdgeHeights h, double[] at, TrackCrossings found)
	{
		int n = h.left.length;
		// the profile the gaps are looked for in: the center line's, else the edges' middle
		double[] z = new double[n];
		for (int i = 0; i < n; i++)
			z[i] = h.centre != null ? h.centre[i] : (h.left[i] + h.right[i]) / 2;
		List<String> done = new ArrayList<String>();
		int without = 0;
		// the points whose heights are straightened: their data isn't the track's (see recount)
		boolean[] replaced = new boolean[n];
		for (int k = 0; k < found.spans.size(); k++)
		{
			int[] span = found.spans.get(k);
			int[] ab = EdgeHeights.bridgeSpan(z, at, span[0], span[1], found.mapped.get(k), h.resolutions);
			if (ab == null)
			{
				without++;
				continue;
			}
			EdgeHeights.bridge(h.left, at, ab[0], ab[1]);
			EdgeHeights.bridge(h.right, at, ab[0], ab[1]);
			EdgeHeights.bridge(h.centre, at, ab[0], ab[1]);
			EdgeHeights.bridge(z, at, ab[0], ab[1]);
			for (int i = (ab[0] + 1) % n; i != ab[1]; i = (i + 1) % n)
				replaced[i] = true;
			double length = at[ab[1]] - at[ab[0]];
			if (length < 0)
				length += at[n];
			done.add(String.format(Locale.US, "%s (%.0f m)", found.above.get(k) ? "a bridge" : "a tunnel", length));
		}
		// what the heights came from now, without the data straightened over
		h.recount(replaced);
		String text = done.isEmpty() ? "" : "Heights straight across the elevation data's gap at " + String.join(", ", done) + ".";
		if (without > 0)
			text += String.format(Locale.US, "%s%d bridge%s or tunnel%s with no gap in the elevation data (left as it is).", text.isEmpty() ? "" : " ",
				without, without == 1 ? "" : "s", without == 1 ? "" : "s");
		return text.isEmpty() ? null : text;
	}

	/**
	 * The start OpenStreetMap marks on the raceway.
	 *
	 * @return the lap's point at the line OpenStreetMap marks on the raceway
	 *         (raceway=start-finish, else finish, else start: Raceways.START_KINDS)
	 *         within START_NEAR of the lap, the nearest of the best kind; -1 for
	 *         none. Which kind it is goes in startKind.
	 */
	private int taggedStart()
	{
		startKind = -1;
		int best = -1;
		double bestKind = Double.MAX_VALUE, bestDistance = Double.MAX_VALUE;
		for (double[] s : starts)
		{
			double[] p = loop.xy(s[0], s[1]);
			int i = loop.nearest(p[0], p[1]);
			double d = Math.hypot(loop.x[i] - p[0], loop.y[i] - p[1]);
			if (d > START_NEAR)
				continue;
			if (s[2] < bestKind || s[2] == bestKind && d < bestDistance)
			{
				best = i;
				bestKind = s[2];
				bestDistance = d;
			}
		}
		if (best >= 0)
			startKind = (int) bestKind;
		return best;
	}

	/**
	 * The kerbs' ends, for segments to end at.
	 *
	 * @param c the center line, from the start (oriented)
	 * @param centre its spline, or null when it's made straight
	 * @return where the kerbs beside the lap start and end, and where those mapped
	 *         as areas finish tapering (reach their full width), m along the center
	 *         line c from its first point, as TrackFitter.Options.preferredEnds has
	 *         them; null for none
	 */
	private double[] kerbEnds(double[][] c, TrackFitter.CentreLine centre)
	{
		if (loop == null || kerbs.isEmpty())
			return null;
		int n = c[0].length;
		// along the center line: its spline's, or straight between its points
		double[] along = new double[n + 1];
		double[] onCurve = centre == null ? null : centre.dataAlong();
		for (int i = 0; i < n; i++)
			along[i + 1] = onCurve != null ? (i + 1 < n ? onCurve[i + 1] : centre.length())
				: along[i] + Math.hypot(c[0][(i + 1) % n] - c[0][i], c[1][(i + 1) % n] - c[1][i]);
		double total = along[n];
		List<Double> ends = new ArrayList<Double>();
		for (Barriers.Kerb kerb : kerbs)
		{
			// where its points are along the lap and how far from the center line
			// (left positive), those beside the track
			List<double[]> at = new ArrayList<double[]>();
			for (int j = 0; j < kerb.lat.length; j++)
			{
				if (kerb.area && j == kerb.lat.length - 1)
					break; // the first point again
				double[] p = loop.xy(kerb.lat[j], kerb.lon[j]);
				double nearest = Double.MAX_VALUE, where = 0, side = 0, reach = 0;
				for (int i = 0; i < n; i++)
				{
					int k = (i + 1) % n;
					double dx = c[0][k] - c[0][i], dy = c[1][k] - c[1][i], length2 = dx * dx + dy * dy;
					double t = length2 > 0 ? Math.max(0, Math.min(1, ((p[0] - c[0][i]) * dx + (p[1] - c[1][i]) * dy) / length2)) : 0;
					double d = Math.hypot(c[0][i] + t * dx - p[0], c[1][i] + t * dy - p[1]);
					if (d < nearest)
					{
						nearest = d;
						where = along[i] + t * (along[i + 1] - along[i]);
						side = dx * (p[1] - c[1][i]) - dy * (p[0] - c[0][i]) >= 0 ? 1 : -1;
						reach = c[2] == null || c[3] == null ? 6 : Math.max(Math.max(c[2][i], c[3][i]), Math.max(c[2][k], c[3][k]));
					}
				}
				if (centre != null)
					// exactly where on the spline it's square to it
					for (int it = 0; it < 4; it++)
					{
						double[] q = centre.at(where), t = centre.tangent(where);
						where += (p[0] - q[0]) * t[0] + (p[1] - q[1]) * t[1];
					}
				if (nearest <= reach + KERB_NEAR)
					at.add(new double[] { ((where % total) + total) % total, side * nearest });
			}
			if (at.size() < 2)
				continue;
			// the stretch of lap it's beside: round the lap from its points, less the widest gap between them
			at.sort((u, v) -> Double.compare(u[0], v[0]));
			int m = at.size(), after = 0;
			double gap = -1;
			for (int j = 0; j < m; j++)
			{
				double g = j + 1 < m ? at.get(j + 1)[0] - at.get(j)[0] : at.get(0)[0] + total - at.get(m - 1)[0];
				if (g > gap)
				{
					gap = g;
					after = (j + 1) % m;
				}
			}
			double from = at.get(after)[0], length = total - gap;
			if (length < KERB_MIN || length > total / 2)
				continue;
			ends.add(from);
			ends.add(at.get((after + m - 1) % m)[0]);
			if (kerb.area && m >= 4)
			{
				// its tapers: from each end to the first point at (nearly) its full width
				// across, measured out from its edge nearest the center line
				double sum = 0;
				for (double[] q : at)
					sum += q[1];
				double side = Math.signum(sum), inner = Double.MAX_VALUE, outer = 0;
				for (double[] q : at)
				{
					inner = Math.min(inner, side * q[1]);
					outer = Math.max(outer, side * q[1]);
				}
				double full = outer - inner;
				if (full < KERB_TAPER_WIDTH)
					continue;
				double first = Double.MAX_VALUE, last = -1;
				for (double[] q : at)
					if (side * q[1] - inner >= KERB_FULL * full)
					{
						double r = ((q[0] - from) % total + total) % total;
						first = Math.min(first, r);
						last = Math.max(last, r);
					}
				if (first >= KERB_MIN && first <= length - KERB_MIN)
					ends.add((from + first) % total);
				if (last > first && last >= KERB_MIN && last <= length - KERB_MIN)
					ends.add((from + last) % total);
			}
		}
		if (ends.isEmpty())
			return null;
		double[] out = new double[ends.size()];
		for (int i = 0; i < out.length; i++)
			out[i] = ends.get(i);
		return out;
	}
}
