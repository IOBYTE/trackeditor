/*
 *   ElevationMapJob.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils.geo;

import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import utils.CommandFile;
import utils.GameType;
import utils.Properties;
import utils.Reports;
import utils.SourceFolder;
import utils.check.CheckMessage;
import utils.check.TrackContext;
import utils.circuit.BuildingReliefs;
import utils.circuit.GameTrack;
import utils.circuit.Georeference;
import utils.circuit.ObjShapeRelief;
import utils.circuit.Segment;
import utils.circuit.TerrainGeneration;

/**
 * What the elevation map's Generate does (gui.ElevationMapDialog), without a
 * window, so the import command makes the map the same way (then elevation map):
 * the map's area, the sources there, the one chosen at first; making the map
 * (Run.make: flat ground under the buildings, the ground's heights, the map's file
 * in the track's folder); what came of it, and its report and command file
 * section ("[elevation map]").
 */
public final class ElevationMapJob
{
	/** the command file's section the map's values are in (section) */
	public static final String		SECTION		= "elevation map";
	/** the names the section's values may have, in its order */
	public static final List<String>	NAMES	= Collections.unmodifiableList(Arrays.asList("source", "buildings"));
	/** the dialog's controls the section's values are from (its fields' names) */
	public static final String		SOURCE		= "sourceCombo", BUILDINGS = "buildingsBox";

	/** the track */
	private final TrackContext		context;
	/** how far round the track the map goes, m */
	public final double				margin;
	/** why there can't be a map (no Georeference, no segments, no folder), null when there can */
	public final String				problem;
	/** where the editor's frame is on the earth, null with a problem */
	public final Imagery.Frame		frame;
	/** the track as the game builds it, null with a problem */
	public final GameTrack			track;
	/** where the map is, null with a problem */
	public final ElevationMap.Area	area;
	/** the barrier import's buildings (osm_barriers.json), or null when there are none */
	public final File				buildingsFile;
	/** the track's place (the Georeference), degrees */
	private final double			latitude, longitude, heading;

	/**
	 * The map's job for the track as it is now.
	 *
	 * @param context the track
	 * @param margin the border margin trackgen puts around the track, m (Terrain Generation's, margin)
	 */
	public ElevationMapJob(TrackContext context, double margin)
	{
		this.context = context;
		this.margin = margin;
		Georeference geo = context.getTrackData().getGeoreference();
		String why = geo == null || Double.isNaN(geo.getLatitude()) || Double.isNaN(geo.getLongitude())
			? "The track has no Georeference (Properties, Georeference tab): the editor needs it to know where the ground is."
			: null;
		latitude = geo == null ? Double.NaN : geo.getLatitude();
		longitude = geo == null ? Double.NaN : geo.getLongitude();
		heading = geo == null || Double.isNaN(geo.getHeading()) ? 0 : geo.getHeading();
		frame = why == null ? new Imagery.Frame(latitude, longitude, heading) : null;
		track = why == null ? GameTrack.build(context) : null;
		if (why == null && track == null)
			why = "The track has no segments.";
		String path = Properties.getInstance().getPath();
		if (why == null && (path == null || !new File(path).isDirectory()))
			why = "The track has no folder yet: save it first.";
		problem = why;
		area = track == null ? null : ElevationMap.area(track, margin);
		File saved = path == null ? null : SourceFolder.file(path, FeaturesImport.SAVED);
		buildingsFile = saved != null && saved.isFile() ? saved : null;
	}

	/**
	 * The border margin the map goes round the track by, as the editor makes it.
	 *
	 * @param terrain the track's Terrain Generation
	 * @return its border margin, m; trackgen's default when it has none (or less than none)
	 */
	public static double margin(TerrainGeneration terrain)
	{
		double margin = terrain.getBorderMargin();
		return Double.isNaN(margin) || margin < 0 ? TerrainGeneration.DEFAULT_BORDER_MARGIN : margin;
	}

	/**
	 * Whether the track has no elevation map (none set, or its file isn't in the
	 * track's folder) and one can be made: what the editor's Export All asks.
	 *
	 * @param context the track
	 * @return what's missing and what trackgen does without it, as the question says it;
	 *         null when the track has a map, or none can be made for it (no
	 *         Georeference, no segments, no folder: problem)
	 */
	public static String missing(TrackContext context)
	{
		TerrainGeneration terrain = context.getTerrainGeneration();
		String map = terrain.getElevationMap(), path = Properties.getInstance().getPath();
		boolean named = map != null && !map.trim().isEmpty();
		if (named && path != null && new File(path, map.trim()).isFile())
			return null;
		if (new ElevationMapJob(context, margin(terrain)).problem != null)
			return null;
		double height = terrain.getBorderHeight();
		return (named ? "The track's elevation map, " + map.trim() + ", isn't in its folder." : "The track has no elevation map.")
			+ "\nWithout one, trackgen puts the terrain's border at " + rounded(Double.isNaN(height) ? TerrainGeneration.DEFAULT_BORDER_HEIGHT : height)
			+ " m (Border Height in Properties > Terrain), whatever the ground's height is.";
	}

	/**
	 * The terrain's border, the area trackgen builds terrain on, as the 2D view
	 * works it out (gui.view.CircuitView.terrainBorder): the game's bounds (else the
	 * segments' shapes') and the border margin around them (100 m when the track
	 * has none, as in trackgen).
	 *
	 * @param context the track, its segments' shapes worked out
	 * @return the border, track m; null when the track has no bounds yet
	 */
	public static Rectangle2D.Double terrainBorder(TrackContext context)
	{
		Rectangle2D.Double bounds = null;
		try
		{
			GameTrack game = GameTrack.build(context);
			if (game != null && !game.segs.isEmpty())
			{
				float[] b = game.gameBounds();
				if (b[3] > b[0] && b[4] > b[1])
					bounds = new Rectangle2D.Double(b[0], b[1], b[3] - b[0], b[4] - b[1]);
			}
		}
		catch (RuntimeException e)
		{
			// (the segments' shapes then)
		}
		if (bounds == null)
			for (Segment segment : context.getTrackData().getSegments())
			{
				Rectangle2D.Double r = segment.getBounds();
				if (r == null)
					continue;
				if (bounds == null)
					bounds = new Rectangle2D.Double(r.x, r.y, r.width, r.height);
				else
					bounds.add(r);
			}
		if (bounds == null || bounds.getWidth() <= 0 || bounds.getHeight() <= 0)
			return null;
		double border = context.getTerrainGeneration().getBorderMargin();
		if (Double.isNaN(border))
			border = TerrainGeneration.DEFAULT_BORDER_MARGIN;
		return new Rectangle2D.Double(bounds.getMinX() - border, bounds.getMinY() - border, bounds.getWidth() + border * 2, bounds.getHeight() + border * 2);
	}

	/**
	 * The sources there are for the track's place, as the dialog lists them.
	 *
	 * @return those that cover it, in ElevationSource.ALL's order; the best there
	 *         (ElevationSource.best) when none does; none with a problem
	 */
	public List<ElevationSource> sources()
	{
		List<ElevationSource> sources = new ArrayList<ElevationSource>();
		if (problem != null)
			return sources;
		for (ElevationSource s : ElevationSource.ALL)
			if (s.covers(latitude, longitude))
				sources.add(s);
		if (sources.isEmpty())
			sources.add(ElevationSource.best(latitude, longitude));
		return sources;
	}

	/**
	 * The source chosen at first.
	 *
	 * @return the project's elevation source (Properties.getElevationSource) when
	 *         it covers the track's place, else the best there; null with a problem
	 */
	public ElevationSource chosen()
	{
		if (problem != null)
			return null;
		for (ElevationSource s : ElevationSource.ALL)
			if (s.covers(latitude, longitude) && s.name.equals(Properties.getInstance().getElevationSource()))
				return s;
		return ElevationSource.best(latitude, longitude);
	}

	/**
	 * Whether a source has heights at the track's place.
	 *
	 * @param source a source
	 * @return whether it covers it (false with a problem)
	 */
	public boolean covers(ElevationSource source)
	{
		return problem == null && source.covers(latitude, longitude);
	}

	/**
	 * The map's size, and how many heights a source is asked for, as the dialog shows them.
	 *
	 * @param source the source
	 * @return a line
	 */
	public String areaText(ElevationSource source)
	{
		if (source.sendsAreas())
			return String.format(Locale.US, "%.0f by %.0f m (the track and %.0f m around it): from a GeoTIFF, into a map of %.2g m pixels",
				area.width(), area.height(), margin, ElevationMap.pixelSize(area, source));
		double spacing = ElevationMap.spacing(area, source);
		return String.format(Locale.US, "%.0f by %.0f m (the track and %.0f m around it): about %d heights, %.0f m apart", area.width(), area.height(), margin,
			Math.min(ElevationMap.MAX_SAMPLES, (long) Math.ceil(area.width() / spacing + 1) * (long) Math.ceil(area.height() / spacing + 1)), spacing);
	}

	/**
	 * The map's file.
	 *
	 * @return the track's name and -elevation.png, in its folder
	 */
	public static File mapFile()
	{
		File folder = new File(Properties.getInstance().getPath());
		return new File(folder, folder.getName() + "-elevation.png");
	}

	/**
	 * How the map is asked for, in words, for its report.
	 *
	 * @param source the source
	 * @param flatten whether the ground is flat under the buildings
	 * @return a line each
	 */
	public String settings(ElevationSource source, boolean flatten)
	{
		StringBuilder b = new StringBuilder();
		b.append("Source: ").append(source.name).append(" (").append(source.id).append("), its heights ").append(number(source.resolution))
			.append(" m apart").append(source.sendsAreas() ? ", the area whole as a GeoTIFF when it can" : ", a point at a time").append('\n');
		String project = Properties.getInstance().getElevationSource();
		b.append("Chosen at first: ").append(project == null ? "the best there (the project has no elevation source)"
			: "the project's elevation source (" + project + ") when it covers the track, else the best there").append('\n');
		b.append("Buildings: ").append(buildingsFile == null ? "none downloaded (" + FeaturesImport.SAVED + " in the track's " + SourceFolder.NAME + " folder)"
			: flatten ? "flat ground under them, sloped around them, and relief lines along them (" + FeaturesImport.SAVED + ")"
				: "the ground as it is under them (" + FeaturesImport.SAVED + " left out)")
			.append('\n');
		double own = context.getTerrainGeneration().getBorderMargin();
		b.append("Margin: ").append(number(margin)).append(" m around the track (the terrain's border margin: ")
			.append(Double.isNaN(own) ? "none, trackgen's default" : number(own) + " m").append(")\n");
		b.append("Save as: ").append(mapFile().getName()).append(" in the track's folder, ")
			.append(context.getGameType() == GameType.TORCS ? "8 bit RGB (as TORCS's trackgen reads it)" : "16 bit gray").append('\n');
		b.append(String.format(Locale.US, "The track's place (Properties > Georeference): latitude %.6f, longitude %.6f, heading %s degrees%n", latitude,
			longitude, number(heading)));
		return b.toString();
	}

	/**
	 * Every value Generate uses, as a command file's section ("[elevation map]"):
	 * what a command line needs to make the same map again. The source by its id and
	 * whether the ground is flat under the buildings; the track's place, the margin
	 * and the file in comments (they're the track's).
	 *
	 * @param section where the lines go (its [name] line is the caller's)
	 * @param source the source
	 * @param flatten whether the ground is flat under the buildings
	 */
	public void section(CommandFile.Section section, ElevationSource source, boolean flatten)
	{
		section.comment("the values this map was made with: a command line makes it again with them");
		section.comment(String.format(Locale.US, "the track's place (Properties > Georeference): latitude %.6f, longitude %.6f, heading %s", latitude,
			longitude, number(heading)));
		section.control("source", SOURCE, source.id);
		section.comment(source.name);
		section.control("buildings", BUILDINGS, flatten ? "yes" : "no");
		section.comment(buildingsFile == null ? "no buildings downloaded (" + FeaturesImport.SAVED + ")"
			: "whether the ground is flat under the buildings (" + FeaturesImport.SAVED + "), sloped around them, with relief lines along them");
		section.comment(String.format(Locale.US, "over the track and %s m around it (the terrain's border margin), saved as %s in the track's folder",
			number(margin), mapFile().getName()));
	}

	/**
	 * One Generate: what it's asked for, what it downloaded and read, the map it
	 * made and what came of it, for what's shown and the report. Made by the thread
	 * that asks; make runs on another (the dialog's worker), stop on the first.
	 */
	public final class Run
	{
		/** where the heights come from */
		public final ElevationSource		source;
		/** whether the ground is flat under the buildings */
		public final boolean				flatten;
		/** when it started (System.currentTimeMillis) */
		public final long					started	= System.currentTimeMillis();
		/** how it was asked for, in words (ElevationMapJob.settings) */
		public final String					settings;
		/** every value it used, as a command file's section (the caller's: the dialog's names its controls) */
		public volatile String				parameters	= "";
		/** the map's file */
		public final File					file;
		/** the road's points the ground is moved to */
		private final ElevationMap.Road		road;
		/** the downloads and the files read, each what came of it under it */
		private final List<String>			downloads	= new ArrayList<String>();
		/** what the download going on is, null for none */
		private String						open;
		/** when it started */
		private long						openStarted;
		/** whether it was stopped: nothing more is noted */
		private boolean						stopped;
		/** the map made, null until it's saved */
		public volatile ElevationMap.Result	result;
		/** the lines along the buildings, null when the ground isn't flat under them */
		public volatile BuildingReliefs.Result	lines;
		/** how long it took, s */
		private volatile long				took;
		/** what came of it, as it's shown */
		public volatile String				outcome	= "Not finished.";
		/** whether it failed or was stopped */
		public volatile boolean				failed;

		/**
		 * A Generate, starting now.
		 *
		 * @param source where the heights come from
		 * @param flatten whether the ground is flat under the buildings (only when there are some)
		 */
		public Run(ElevationSource source, boolean flatten)
		{
			this.source = source;
			this.flatten = flatten && buildingsFile != null;
			settings = ElevationMapJob.this.settings(source, this.flatten);
			file = mapFile();
			road = ElevationMap.road(track);
		}

		/**
		 * Makes the map and saves it: flat ground under the buildings (when asked), the
		 * ground's heights over the area, moved to the track's, in the game's format
		 * (ElevationMap.forGame), with the heights' credit; the lines along the
		 * buildings (BuildingReliefs).
		 *
		 * @param border the terrain's border: only buildings wholly within it are flat (null for all)
		 * @param progress told how many heights are in, and asked whether to go on
		 * @return the map
		 * @throws IOException when the heights can't be had (or progress stops it), or the map can't be written
		 */
		public ElevationMap.Result make(Rectangle2D border, EdgeHeights.Progress progress) throws IOException
		{
			List<BuildingPads.Pad> pads = null;
			if (flatten)
			{
				List<Barriers.Building> buildings = Barriers.parseBuildings(new String(Files.readAllBytes(buildingsFile.toPath()), StandardCharsets.UTF_8));
				pads = BuildingPads.pads(buildings, frame, border);
				kept("The buildings", buildingsFile, String.format(Locale.US, "%,d buildings and parts, %,d of them on the ground and wholly within the terrain's border",
					buildings.size(), pads.size()));
			}
			start(String.format(Locale.US, "The ground's heights over the map's area, %.0f by %.0f m, and under the road (%s)", area.width(), area.height(),
				source.name));
			ElevationMap.Result made;
			try
			{
				made = ElevationMap.make(area, road, frame, source, progress, pads);
			}
			catch (IOException | RuntimeException e)
			{
				end(Web.isCancelled(e) ? "stopped" : "failed: " + (e.getMessage() == null ? e.toString() : e.getMessage()));
				throw e;
			}
			end(came(made));
			BuildingReliefs.Result along = pads != null ? BuildingReliefs.make(pads, track, area) : null;
			// for TORCS, a format its trackgen reads (it turns gray down)
			made.image = ElevationMap.forGame(made.image, context.getGameType());
			ElevationMap.write(made.image, file, ElevationMap.creditOf(source));
			lines = along;
			took = (System.currentTimeMillis() - started + 500) / 1000;
			result = made;
			return made;
		}

		/**
		 * What the heights' download brought, for the report.
		 *
		 * @param made the map made from them
		 * @return its lines
		 */
		private String came(ElevationMap.Result made)
		{
			String missing = made.missing == 0 ? "" : String.format(Locale.US, "; %,d of them with no height, filled from around them", made.missing);
			String what = made.fromArea ? String.format(Locale.US, "a GeoTIFF of the area, its heights at %s m pixels%s", rounded(made.pixel), missing)
				: String.format(Locale.US, "%,d heights %s m apart and %,d under the road%s", made.samples, rounded(made.spacing), road.x.length, missing)
					+ (made.fallback == null ? "" : "\nasked a point at a time: " + source.name + " couldn't send it as a GeoTIFF: " + made.fallback);
			return what + "\ncredit: " + ElevationMap.creditOf(source);
		}

		/**
		 * A download starts.
		 *
		 * @param what what it is, and where from
		 */
		private synchronized void start(String what)
		{
			if (stopped)
				return;
			open = what;
			openStarted = System.currentTimeMillis();
		}

		/**
		 * The download going on ended.
		 *
		 * @param what what came of it
		 */
		private synchronized void end(String what)
		{
			if (open != null)
				downloads.add(line(open, openStarted, what));
			open = null;
		}

		/**
		 * Notes a file read from the track's source folder, for the report.
		 *
		 * @param what what it is
		 * @param from the file
		 * @param result what it holds
		 */
		private synchronized void kept(String what, File from, String result)
		{
			if (!stopped)
				downloads.add(what + ": read from the track's " + SourceFolder.NAME + " folder (" + from.getName() + ", saved " + time(from.lastModified())
					+ ")\n    " + result.replace("\n", "\n    "));
		}

		/**
		 * Generate stopped or failed: the download going on noted as stopped, and
		 * nothing more noted after it.
		 *
		 * @param why what's shown
		 * @param stop whether it was stopped (else it failed)
		 */
		public synchronized void stop(String why, boolean stop)
		{
			if (open != null && stop)
				downloads.add(line(open, openStarted, "stopped"));
			if (stop)
			{
				open = null;
				stopped = true;
			}
			outcome = why;
			failed = true;
		}

		/**
		 * The map saved, as it's shown.
		 *
		 * @return what it is, from where, how it's moved, and its buildings, as a sentence; null until it's saved
		 */
		public String saved()
		{
			ElevationMap.Result r = result;
			if (r == null)
				return null;
			BuildingReliefs.Result b = lines;
			String pads = b == null ? "" : String.format(Locale.US, "; flat ground under %d building%s, relief lines along %d", r.pads,
				r.pads == 1 ? "" : "s", b.buildings)
				+ (b.nearTrack + b.nearEdge + b.crowded + b.small == 0 ? "" : String.format(Locale.US,
					" (none along %d too near the track, %d near the terrain's edge, %d near another building, %d too small)", b.nearTrack, b.nearEdge,
					b.crowded, b.small));
			String moved = r.roadPoints == 0 ? "not moved to the track's heights (no heights where the road is)"
				: String.format(Locale.US, "moved %+.2f m to the track's heights (%d road points)", r.offset, r.roadPoints);
			String missing = r.missing == 0 ? "" : String.format(Locale.US, "; %d of %d heights missing, filled from around them", r.missing, r.samples);
			String from = r.fromArea ? "from a GeoTIFF of the area"
				: String.format(Locale.US, "from %d heights %.0f m apart", r.samples, r.spacing)
					+ (r.fallback == null ? "" : " (" + source.name + " couldn't send it as a GeoTIFF: " + r.fallback + ")");
			return String.format(Locale.US, "Saved %s in %d s, %d by %d pixels of %.2g m, %.1f to %.1f m, %s, %s%s%s.", file.getName(), took, r.image.getWidth(),
				r.image.getHeight(), r.pixel, r.minimum, r.maximum, from, moved, missing, pads);
		}

		/**
		 * The lines along the buildings, which go with the map that's flat under them.
		 *
		 * @return those with flat ground under them (BuildingReliefs), none without
		 */
		public List<ObjShapeRelief> buildingLines()
		{
			BuildingReliefs.Result b = lines;
			return b == null ? new ArrayList<ObjShapeRelief>() : b.lines;
		}

		/**
		 * The map made, for the report: its file, size and pixels, the area it
		 * covers in the track's frame, where its heights came from, how they were
		 * moved, its altitudes and the buildings.
		 *
		 * @return a line each; "none saved" when it isn't
		 */
		public String map()
		{
			ElevationMap.Result r = result;
			if (r == null)
				return "none saved\n";
			BufferedImage image = r.image;
			StringBuilder b = new StringBuilder();
			b.append(String.format(Locale.US, "file: %s in the track's folder, %,d by %,d pixels of %s m, %s, %,d KB%n", file.getName(), image.getWidth(),
				image.getHeight(), rounded(r.pixel), image.getType() == BufferedImage.TYPE_USHORT_GRAY ? "16 bit gray" : "8 bit RGB",
				(file.length() + 1023) / 1024));
			b.append(String.format(Locale.US, "area: x %.1f to %.1f m, y %.1f to %.1f m in the track's frame (the track and %s m around it)%n", area.left,
				area.right, area.bottom, area.top, number(margin)));
			b.append("heights: ").append(r.fromArea ? "from a GeoTIFF of the area" : String.format(Locale.US, "from %,d heights %s m apart, spread over the pixels",
				r.samples, rounded(r.spacing))).append(r.fallback == null ? "" : " (" + source.name + " couldn't send it as a GeoTIFF: " + r.fallback + ")")
				.append('\n');
			b.append("no height: ").append(r.missing == 0 ? "none" : String.format(Locale.US, "%,d of %,d, filled from around them", r.missing, r.samples))
				.append('\n');
			b.append("moved: ").append(r.roadPoints == 0 ? "not moved to the track's heights (no heights where the road is)"
				: String.format(Locale.US, "%+.2f m to the track's heights (the middle difference at %d road points)", r.offset, r.roadPoints)).append('\n');
			b.append(String.format(Locale.US, "altitudes: %s to %s m, the map's black and white (Terrain Generation's Minimum and Maximum Altitude); the game's origin %s m%n",
				number(r.minimum), number(r.maximum), number(area.originZ)));
			BuildingReliefs.Result lb = lines;
			b.append("buildings: ").append(lb == null ? buildingsFile == null ? "none downloaded" : "the ground as it is under them"
				: String.format(Locale.US, "flat ground under %d, relief lines along %d", r.pads, lb.buildings) + (lb.nearTrack + lb.nearEdge + lb.crowded
					+ lb.small == 0 ? "" : String.format(Locale.US, " (none along %d too near the track, %d near the terrain's edge, %d near another building, "
						+ "%d too small)", lb.nearTrack, lb.nearEdge, lb.crowded, lb.small)))
				.append('\n');
			b.append(surveys(r)).append("credit: ").append(ElevationMap.creditOf(source)).append('\n');
			return b.toString();
		}

		/**
		 * The surveys the ground's heights are from and when they were: what was built
		 * since isn't in them.
		 *
		 * @param r the map made
		 * @return a line each, with how much of the map's heights are from it, when from more than one
		 */
		private String surveys(ElevationMap.Result r)
		{
			int all = 0;
			for (int n : r.surveys.values())
				all += n;
			StringBuilder b = new StringBuilder();
			for (java.util.Map.Entry<String, Integer> e : r.surveys.entrySet())
				b.append("survey: ").append(e.getKey()).append(r.surveys.size() == 1 ? ""
					: String.format(Locale.US, " (%s%% of the map)", e.getValue() * 200 < all ? "less than 1" : Math.round(100.0 * e.getValue() / all) + "")).append('\n');
			return b.toString();
		}

		/**
		 * What it downloaded and read, for the report.
		 *
		 * @return the downloads and the files read, each what came of it under it; "none" for none
		 */
		public synchronized String downloads()
		{
			return downloads.isEmpty() ? "none" : String.join("\n", downloads);
		}

		/**
		 * The report: what came of it and what Check finds now (its count) as it's
		 * shown; the report kept adds the downloads, the map made, Check's messages,
		 * how it was asked for and the section to run it again.
		 *
		 * @param checked what Check finds on the track now (Reports.messages)
		 * @return the report
		 */
		public Report report(List<CheckMessage> checked)
		{
			Reports.stepChecked(SECTION, checked);
			String shown = outcome + "\n\nCheck: " + checked.size() + (checked.size() == 1 ? " message" : " messages") + " (Save report lists them).";
			String downloads = downloads();
			List<String> failed = new ArrayList<String>();
			ElevationMap.Result r = result;
			if (this.failed)
				failed.add("the map wasn't made: " + outcome);
			if (r != null)
				failed.addAll(r.problems);
			if (r != null && r.missing > 0)
				failed.add(String.format(Locale.US, "%,d of %,d heights had none from %s, filled from around them, within the map's area: x %.1f to %.1f m, y %.1f to %.1f m"
					+ " in the track's frame", r.missing, r.samples, source.name, area.left, area.right, area.bottom, area.top));
			if (r != null && r.roadPoints == 0)
				failed.add("the map isn't moved to the track's heights: it has no height where the road is");
			failed.addAll(Reports.failedDownloads(downloads));
			String text = shown + "\n\n" + Reports.unfinished(failed) + "\n" + new Reports.Figures().add("failed or unfinished", failed.size()).check(checked, null).lines()
				+ "\nDownloads\n" + downloads.replaceAll("(?m)^(?! )", "  ") + "\n\nElevation map\n" + map().replaceAll("(?m)^", "  ")
				+ "\nCheck: " + Reports.check(checked) + "\nHow it was made\n" + settings.replaceAll("(?m)^", "  ")
				+ "\nTo run it again (a command file's section)\n\n" + parameters;
			return new Report(shown, text);
		}
	}

	/** A Generate's report (Run.report). */
	public static final class Report
	{
		/** what's shown: what came of it, and what Check finds now */
		public final String	shown;
		/** the report kept (Save report): that, the downloads, the map, Check's messages, how it was made and its section */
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
			name = path != null ? new File(path).getName() : "track";
		return name;
	}

	/**
	 * A download that ended, for the report: what, when it started, how long it
	 * took, then what came of it under it.
	 *
	 * @param what what it was, and where from
	 * @param started when it started (System.currentTimeMillis)
	 * @param result what came of it
	 * @return its lines
	 */
	private static String line(String what, long started, String result)
	{
		return what + ": started " + time(started) + ", " + (System.currentTimeMillis() - started + 500) / 1000 + " s\n    " + result.replace("\n", "\n    ");
	}

	/**
	 * A time, as the reports have it.
	 *
	 * @param ms the time (System.currentTimeMillis)
	 * @return it in the computer's time zone, to the second: 2026-12-27 14:05:09
	 */
	private static String time(long ms)
	{
		return java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(ms), java.time.ZoneId.systemDefault()).withNano(0)
			.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME).replace('T', ' ');
	}

	/**
	 * A length worked out (a pixel's, the heights' spacing), for the report.
	 *
	 * @param v the length, m
	 * @return it to the millimetre, without needless zeros at the end: 1, 2.25
	 */
	private static String rounded(double v)
	{
		return number(Math.round(v * 1000) / 1000.0);
	}

	/**
	 * A number for the report.
	 *
	 * @param v the number
	 * @return it to 6 decimals without needless zeros at the end: 0.3, 100, 12.5
	 */
	public static String number(double v)
	{
		return Double.isNaN(v) || Double.isInfinite(v) ? Double.toString(v)
			: java.math.BigDecimal.valueOf(v).setScale(6, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
	}
}
