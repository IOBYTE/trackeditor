/*
 *   NewTrack.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import utils.check.TrackContext;
import utils.circuit.Header;
import utils.circuit.MainTrack;
import utils.circuit.Segment;
import utils.circuit.TerrainGeneration;
import utils.circuit.TightTurnBlend;

/**
 * A new track, as a new project makes it: from nothing (the editor's New Project), or
 * from an import's fit (from OpenStreetMap: the editor's dialog and the import
 * command). Without a window: the editor (gui.EditorFrame.createNewCircuit) and the
 * import command (OsmTrackImport) both make it this way.
 */
public final class NewTrack
{
	/** the track category an OpenStreetMap import starts in with the experimental CSR preference on */
	public static final String	IMPORT_EXPERIMENTAL_CATEGORY	= "development";

	/** None are made: the steps are all there is. */
	private NewTrack()
	{
	}

	/**
	 * A project's name for an imported track: its folder's and the track file's.
	 *
	 * @param trackName the track's name (the circuit's)
	 * @return it in lower case, each run of anything but a-z, 0-9, _ and - a -, none at
	 *         its ends; "track" when nothing's left
	 */
	public static String projectName(String trackName)
	{
		String name = trackName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]+", "-").replaceAll("^-+|-+$", "");
		return name.isEmpty() ? "track" : name;
	}

	/**
	 * An import's segments, as the new track's.
	 *
	 * @param imported the import's fit
	 * @return its segments, the first with the Main Track's surface
	 */
	public static SegmentVector importedSegments(TrackFitter.Result imported)
	{
		SegmentVector track = new SegmentVector();
		// an imported track: its segments, with the surface and the sides the Main
		// Track has (the later segments keep them)
		for (Segment segment : imported.segments)
			track.add(segment);
		Segment first = track.get(0), last = track.get(track.size() - 1);
		first.setSurface(MainTrack.DEFAULT_SURFACE);
		// flat, unless the file has heights: then the segments set their edges' heights
		if (!imported.hasHeights)
		{
			first.setHeightStart(0);
			last.setHeightEnd(0);
		}
		return track;
	}

	/**
	 * Makes the context's track (a new TrackData there) the new project's: its header,
	 * its Main Track, and the segments. An import's track also gets its place on the
	 * earth, its widths where they're used, and its sides fitted to its curves; what
	 * comes of that is added to the import's warnings. The project's own settings (its
	 * folder, the data folder the track uses) are the caller's.
	 *
	 * @param context where the track is: its game and preferences, and the new track
	 *            (getTrackData)
	 * @param info the new project
	 * @param track the segments (importedSegments, or a new track's own)
	 * @param imported the import's fit, or null for a new track of its own
	 */
	public static void make(TrackContext context, NewProject info, SegmentVector track, TrackFitter.Result imported)
	{
		TrackData trackData = context.getTrackData();
		trackData.getHeader().setName(info.name);
		trackData.getHeader().setCategory(info.category);
		trackData.getHeader().setSubcategory(info.subcategory);
		trackData.getHeader().setVersion(info.version);
		trackData.getHeader().setAuthor(info.author);
		trackData.getHeader().setEmail(info.email);
		trackData.getHeader().setCopyright(info.copyright);
		trackData.getHeader().setDescription(info.description);
		// CSR, experimental: a track imported from OpenStreetMap is built in doubles, so
		// the game's track ends where it starts as the import closed it (another track is
		// left in floats, as an older one's 3D model was made from them)
		// and its barrier walls are as thick as their widths where the sides taper (their
		// widths square to the sides' edges, the walls mitred where they bend)
		if (imported != null && context.getCsrExperimental())
		{
			trackData.getHeader().setLoaderPrecision(Header.LOADER_PRECISION_DOUBLE);
			trackData.getHeader().setWallWidth(Header.WALL_WIDTH_EDGE);
		}

		trackData.getMainTrack().setProfilStepsLength(MainTrack.DEFAULT_PROFIL_STEPS_LENGTH);
		// an imported track's segments set its width where it changes: this is its typical width
		trackData.getMainTrack().setWidth(imported != null ? imported.typicalWidth : MainTrack.DEFAULT_WIDTH);
		trackData.getMainTrack().setSurface(MainTrack.DEFAULT_SURFACE);
		trackData.getMainTrack().getLeft().setNewTrackDefaults();
		trackData.getMainTrack().getRight().setNewTrackDefaults();

		// the game's surfaces and objects: the new track's surfaces are among them
		trackData.setHasSurfacesEntity(true);
		trackData.setHasSurfacesReference(true);
		trackData.setHasObjectsEntity(true);
		trackData.setHasObjectsReference(true);

		trackData.setSegments(track);

		// an imported track: no run-off folded over the center of a tight curve
		if (imported != null)
		{
			// where it is on the earth, when the file says: the Georeference (TORCS
			// reads it, CSR's file carries it), and Local Info's latitude and longitude
			// for the sun (Speed Dreams and CSR)
			if (imported.georeference != null)
			{
				trackData.setGeoreference(imported.georeference);
				if (context.getGameType().hasSpeedDreamsExtensions())
				{
					trackData.getLocalInfo().setLatitude(imported.georeference.getLatitude());
					trackData.getLocalInfo().setLongitude(imported.georeference.getLongitude());
					if (!Double.isNaN(imported.georeference.getAltitude()))
						trackData.getLocalInfo().setAltitude(Math.round(imported.georeference.getAltitude()));
				}
				// only TORCS's track file and CSR's experimental one have a Georeference
				if (!context.keepsGeoreference())
					imported.warnings.add(context.getGameType().getName() + "'s track file has no Georeference: the track's place on the earth is kept in the project file"
						+ (context.getGameType().hasSpeedDreamsExtensions() ? ", and the start's latitude, longitude and altitude are set in Local Info." : "."));
			}
			// the half widths, only where they're used: with the experimental preference
			// on, and a width that changes (else the Main Track's width is the track's)
			boolean varies = imported.maxWidth > imported.minWidth;
			if (imported.hasWidths && (!context.getVariableTrackWidth() || !varies))
			{
				for (Segment s : track)
				{
					s.setWidthStartLeft(Double.NaN);
					s.setWidthStartRight(Double.NaN);
					s.setWidthEndLeft(Double.NaN);
					s.setWidthEndRight(Double.NaN);
				}
				// what the import said about them no longer applies
				imported.warnings.removeIf(w -> w.contains("half width"));
				// the heights were sampled at (or just inside) the data's edges: the banking
				// is kept at the track's
				imported.fitHeightsToWidth(trackData.getMainTrack().getWidth());
				// (the experimental preference isn't advertised: only a version 4 track with it on
				// already gets the widths it lacks)
				if (varies)
					imported.warnings.add(String.format(Locale.US, "The file's width varies from %s to %s m: the track is %s m wide all round "
						+ "(the width most of it has)%s.", number(imported.minWidth), number(imported.maxWidth), number(trackData.getMainTrack().getWidth()),
						context.getCsrExperimental() ? ", as variable widths need a version 4 track" : ""));
			}
			// CSR, experimental: a road whose width changes is built in lanes, so a line painted
			// down its middle doesn't zigzag (Terrain Generation's road lanes)
			if (imported.hasWidths && context.getCarsSportsRacing() && varies && context.getVariableTrackWidth())
				trackData.getGraphic().getTerrainGeneration().setRoadLanes(TerrainGeneration.suggestedRoadLanes(imported.maxWidth));
			int narrowed = TrackFitter.fitSidesToCurves(track, context);
			if (narrowed > 0)
				imported.warnings.add(narrowed + " curves have their inside side narrowed so it doesn't reach past the curve's center.");
			Properties.getInstance().setTightTurnBlend(info.tightTurnBlend == TightTurnBlend.LENGTH ? Double.NaN : info.tightTurnBlend);
			blendTightTurns(context, imported, info.tightTurnBlend);
		}
	}

	/**
	 * Blends the sides beside the tight turns an imported track's sides were narrowed
	 * in (TrackFitter.fitSidesToCurves), segments split where that ends
	 * (TightTurnBlend). Not with variable widths (CSR, experimental: the zippers end
	 * those sides).
	 *
	 * @param context where the track is
	 * @param imported the import's fit: where its segments start along the data gets the pieces'
	 * @param length how far each side of a turn, m; 0 for not at all
	 */
	public static void blendTightTurns(TrackContext context, TrackFitter.Result imported, double length)
	{
		int[] blended = new int[2];
		imported.startsAlong = TightTurnBlend.imported(context, length, imported.startsAlong, () -> {
			try
			{
				shapes(context);
			}
			catch (Exception e)
			{
				throw new IllegalStateException("a segment's shape can't be worked out: " + e, e);
			}
		}, blended);
		if (blended[0] > 0)
			imported.warnings.add(String.format(Locale.US, "%d side%s beside those curves blended out from them over %s m%s.", blended[0], blended[0] == 1 ? "" : "s", number(length),
				blended[1] > 0 ? " (" + blended[1] + (blended[1] == 1 ? " segment" : " segments") + " split for it)" : ""));
	}

	/**
	 * Works out the track's segments' shapes, as the editor's view does once a track
	 * changes: where each starts and ends, as saving the track and the import record
	 * need them.
	 *
	 * @param context where the track is
	 * @throws Exception when a segment's shape can't be worked out
	 */
	public static void shapes(TrackContext context) throws Exception
	{
		TrackData trackData = context.getTrackData();
		trackData.calculateSegmentValues(context);
		Properties.getInstance().setCurrentA(0);
		Properties.getInstance().setCurrentY(0);
		Properties.getInstance().setCurrentX(0);
		SegmentVector segments = trackData.getSegments();
		for (int i = 0; i < segments.size(); i++)
		{
			Segment segment = segments.get(i);
			segment.setCount(i + 1);
			segment.calcShape(context);
		}
	}

	/**
	 * Keeps what the track was fitted to in its source folder, with where the track
	 * as built (its shapes worked out: shapes) starts its segments along it and along
	 * the data.
	 *
	 * @param trackData the track
	 * @param path the track's folder
	 * @param record what it was fitted to (RacewayImport.importRecord), or null
	 * @param result the fit, or null
	 * @return whether it was kept
	 */
	public static boolean keepImportRecord(TrackData trackData, String path, ImportRecord record, TrackFitter.Result result)
	{
		if (record == null || result == null || result.startsAlong == null || result.startsAlong.length != trackData.getSegments().size() + 1)
			return false;
		File file = SourceFolder.file(path, ImportRecord.SAVED);
		if (file == null)
			return false;
		record.setFit(utils.circuit.BarrierSides.segmentStarts(trackData.getSegments()), result.startsAlong);
		try
		{
			File folder = file.getParentFile();
			if (folder != null && !folder.isDirectory())
				folder.mkdirs();
			record.write(file);
			return true;
		}
		catch (IOException e)
		{
			return false;
		}
	}

	/** how far a barrier's end may move as the track is imported again and still be the same end, m */
	public static final double	BREAK_MOVES	= 3;

	/** an imported track, as it was built, and what the import made: to build it again (again) */
	public static final class Imported
	{
		/** the track as it was built */
		public TrackData				track;
		/** what the import made it from */
		public TrackFitter.Result		result;
		/** where it was asked to end segments, m along the data's center line */
		public final List<Double>		breaks	= new ArrayList<Double>();
		/** where it was told the sides are zipped, from and to, m along the data's center line (TrackFitter.Options.zipped) */
		public final List<double[]>		zipped	= new ArrayList<double[]>();
		/** how it was imported (Properties.getOsmImport), as first imported */
		public String					settings;

		/**
		 * An imported track, as first built.
		 *
		 * @param track the track as it was built
		 * @param result what the import made it from
		 */
		public Imported(TrackData track, TrackFitter.Result result)
		{
			this.track = track;
			this.result = result;
		}
	}

	/**
	 * Imports the track again, with segments that end at breaks, as the track
	 * imported (built) was built, unless it's been changed since (it's another track,
	 * or something can be undone): what the barriers' import asks just after a
	 * track's import (the editor's, gui.EditorFrame.rebuildImported, and the import
	 * command's). The new track is a new project's, its heights still the import's
	 * (Properties.getElevationSource) and it's still imported as it was, then again
	 * for the barriers (Properties.getOsmImport); what it was fitted to is kept for
	 * fitting it again later (ImportRecord).
	 *
	 * @param context the track
	 * @param reimport the import again, with breaks and where the sides are zipped,
	 *            m along the data's center line
	 * @param make makes the track imported again a new project's (new Properties, with
	 *            the project's path), in context
	 * @param refresh works out the new track's shapes (the editor draws it too)
	 * @param built the track as imported, then as imported again
	 * @param breaks where segments are to end, m along the track as it is
	 * @param starts where its segments start along it, and the lap's length last, m
	 * @param zipped where the sides are zipped (TrackFitter.Options.zipped), from and
	 *            to, m along the track as it is: kept for the imports after
	 * @param corners how the corners whose sides are zipped are fitted
	 * @param tolerance how far their edges may be from the data's, m
	 * @return whether it was imported again
	 */
	public static boolean again(TrackContext context, java.util.function.BiFunction<double[], double[], TrackFitter.Result> reimport,
		java.util.function.Consumer<TrackFitter.Result> make, Runnable refresh, Imported built, double[] breaks, double[] starts, double[] zipped,
		TrackFitter.Zipped corners, double tolerance)
	{
		TrackFitter.Result first = built.result;
		TrackData trackData = context.getTrackData();
		if (trackData != built.track || utils.undo.Undo.canUndo() || first.startsAlong == null
			|| first.startsAlong.length != trackData.getSegments().size() + 1 || starts.length != first.startsAlong.length)
			return false;
		// where the ends are along the data's center line, segment by segment: the
		// segments' lengths were nudged to close the track
		// each moves the one asked for before it is near (the barrier's end moves a
		// little with the segments), and the ones not found again stay
		List<Double> asked = new ArrayList<Double>(built.breaks);
		boolean[] moved = new boolean[asked.size()];
		for (int b = 0; b < breaks.length; b++)
		{
			double d = first.dataAlong(starts, breaks[b]);
			int near = -1;
			for (int i = 0; i < built.breaks.size(); i++)
				if (!moved[i] && Math.abs(built.breaks.get(i) - d) < BREAK_MOVES
					&& (near < 0 || Math.abs(built.breaks.get(i) - d) < Math.abs(built.breaks.get(near) - d)))
					near = i;
			if (near >= 0)
			{
				asked.set(near, d);
				moved[near] = true;
			}
			else
				asked.add(d);
		}
		double[] onData = new double[asked.size()];
		for (int i = 0; i < onData.length; i++)
			onData[i] = asked.get(i);
		// where the sides are zipped: where it was told before, and here
		List<double[]> stretches = new ArrayList<double[]>(built.zipped);
		for (int k = 0; zipped != null && k + 1 < zipped.length; k += 2)
			stretches.add(new double[] { first.dataAlong(starts, zipped[k]), first.dataAlong(starts, zipped[k + 1]) });
		double[] zippedOnData = new double[2 * stretches.size()];
		for (int i = 0; i < stretches.size(); i++)
		{
			zippedOnData[2 * i] = stretches.get(i)[0];
			zippedOnData[2 * i + 1] = stretches.get(i)[1];
		}
		TrackFitter.Result again = reimport.apply(onData, zippedOnData.length == 0 ? null : zippedOnData);
		if (again == null || again.segments.isEmpty())
			return false;
		// a new track's project settings, but its heights are still the import's, and
		// it's still imported as it was, then again for the barriers
		String elevationSource = Properties.getInstance().getElevationSource();
		make.accept(again);
		Properties.getInstance().setElevationSource(elevationSource);
		if (built.settings != null)
			Properties.getInstance().setOsmImport(built.settings + "\nImported again for the barriers: segments ending at " + asked.size()
				+ " barrier and kerb ends" + (stretches.isEmpty() ? "" : ", " + stretches.size() + " zipped stretches fitted as the zipped corners setting says")
				+ " (" + java.time.format.DateTimeFormatter.ISO_INSTANT.format(java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)) + ")");
		refresh.run();
		built.track = context.getTrackData();
		built.result = again;
		built.breaks.clear();
		built.breaks.addAll(asked);
		built.zipped.clear();
		built.zipped.addAll(stretches);
		// what it was fitted to this time, for fitting it again later
		String path = Properties.getInstance().getPath();
		ImportRecord record;
		try
		{
			record = ImportRecord.read(SourceFolder.file(path, ImportRecord.SAVED));
		}
		catch (IOException e)
		{
			record = null;
		}
		if (record != null)
		{
			record.breaks.clear();
			record.breaks.addAll(asked);
			record.zipped.clear();
			record.zipped.addAll(stretches);
			record.options.put("zippedCorners", corners.name());
			record.options.put("zippedTolerance", tolerance);
			keepImportRecord(context.getTrackData(), path, record, again);
		}
		return true;
	}

	/**
	 * A width as the import's warnings have it.
	 *
	 * @param v the width, m
	 * @return it to a tenth, without a decimal when it's whole
	 */
	private static String number(double v)
	{
		double r = Math.round(v * 10) / 10.0;
		return r == Math.rint(r) ? Long.toString((long) r) : Double.toString(r);
	}
}
