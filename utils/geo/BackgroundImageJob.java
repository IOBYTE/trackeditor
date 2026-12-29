/*
 *   BackgroundImageJob.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils.geo;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import javax.imageio.ImageIO;

import utils.CommandFile;
import utils.EditorPoint;
import utils.Properties;
import utils.Reports;
import utils.check.CheckMessage;
import utils.check.TrackContext;
import utils.circuit.Georeference;
import utils.circuit.Point3D;
import utils.circuit.Segment;
import utils.circuit.TerrainGeneration;

/**
 * What the background image's Get image does (gui.BackgroundImageDialog), without
 * a window, so the import command gets the image the same way (then background
 * image): the image's area round the track and its pixels; getting it (Run.make:
 * from a source, the sources after it filling in where it has no image, or the
 * user's own image with its world file), turned to the editor's frame and saved in
 * the track's folder; making it the background (apply) with its record
 * (DataCredits); what came of it, and its report and command file section
 * ("[background image]").
 */
public final class BackgroundImageJob
{
	/** the command file's section the image's values are in (section) */
	public static final String			SECTION		= "background image";
	/** the names the section's values may have, in its order */
	public static final List<String>	NAMES		= Collections.unmodifiableList(Arrays.asList("source", "own image", "own image coordinates", "margin",
		"pixels", "save as"));
	/** the section's source for the user's own image */
	public static final String			OWN			= "own image";
	/** the user's own image's coordinates, as the dialog lists them (projection: by their place in it) */
	public static final List<String>	PROJECTIONS	= Collections.unmodifiableList(Arrays.asList("From its .prj file", "Latitude and longitude",
		"Web Mercator (EPSG:3857)", "UTM, the track's zone", "RD New (the Netherlands)"));
	/** the image's size limit, pixels, so the 2D view can hold it */
	public static final int				MAX_PIXELS	= 8192;
	/** the dialog's controls the section's values are from (its fields' names) */
	public static final String			SOURCE		= "sourceCombo", OWN_FILE = "ownField", COORDINATES = "projectionCombo", MARGIN = "marginField",
		PIXELS = "resolutionField", SAVE_AS = "fileField";

	/** the track */
	private final TrackContext			context;
	/** where the track is on the earth (its Georeference): degrees; heading clockwise from north */
	public final double					lat0, lon0, heading;
	/** where the editor's frame is on the earth */
	public final Imagery.Frame			frame;
	/** the track's extent in the editor's frame, m: left, bottom, right, top */
	public final double[]				extent;

	/**
	 * The image's job for the track as it is now, its place on the earth set
	 * (problem is null).
	 *
	 * @param context the track
	 */
	public BackgroundImageJob(TrackContext context)
	{
		this.context = context;
		Georeference geo = context.getTrackData().getGeoreference();
		lat0 = geo.getLatitude();
		lon0 = geo.getLongitude();
		heading = Double.isNaN(geo.getHeading()) ? 90 : geo.getHeading();
		frame = new Imagery.Frame(lat0, lon0, heading);
		extent = extent(context);
	}

	/**
	 * Why a track can't have one.
	 *
	 * @param context the track
	 * @return why, or null when it can
	 */
	public static String problem(TrackContext context)
	{
		if (context.getTrackData() == null || context.getTrackData().getSegments().isEmpty())
			return "There's no track.";
		Georeference geo = context.getTrackData().getGeoreference();
		if (geo == null || Double.isNaN(geo.getLatitude()) || Double.isNaN(geo.getLongitude()))
			return "The track has no place on the earth: set its latitude, longitude and heading in Properties > Georeference\n"
				+ "(File > Import > Track from OpenStreetMap sets them).";
		if (Double.isNaN(geo.getHeading()))
			return "The track's Georeference has no heading: set it in Properties > Georeference\n"
				+ "(the direction the track starts in, degrees clockwise from north).";
		return null;
	}

	/**
	 * The margin the image goes round the track by at first, so it covers the
	 * terrain.
	 *
	 * @param context the track
	 * @return the track's terrain border margin, m: Terrain Generation's border
	 *         margin, or trackgen's 100 m when it has none
	 */
	public static double terrainMargin(TrackContext context)
	{
		double margin = context.getTrackData().getGraphic().getTerrainGeneration().getBorderMargin();
		return Double.isNaN(margin) || margin < 0 ? TerrainGeneration.DEFAULT_BORDER_MARGIN : margin;
	}

	/**
	 * The track's extent.
	 *
	 * @param context the track
	 * @return its segments' points' extent in the editor's frame, m: left, bottom, right, top
	 */
	private static double[] extent(TrackContext context)
	{
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
		for (Segment s : context.getTrackData().getSegments())
		{
			Point3D[] points = s.getPoints();
			if (points == null)
				continue;
			for (Point3D q : points)
				if (q != null && !Double.isNaN(q.x) && !Double.isNaN(q.y))
				{
					minX = Math.min(minX, q.x);
					maxX = Math.max(maxX, q.x);
					minY = Math.min(minY, q.y);
					maxY = Math.max(maxY, q.y);
				}
		}
		return new double[] { minX, minY, maxX, maxY };
	}

	/**
	 * A source by its name, as the section names it.
	 *
	 * @param name its name, as the dialog lists it, or one it went by before
	 * @return the source (one of Imagery.sources()), or null for none of them
	 */
	public static Imagery.Source source(String name)
	{
		for (Imagery.Source s : Imagery.sources())
			if (s.named(name))
				return s;
		return null;
	}

	/**
	 * The file the image is saved as at first.
	 *
	 * @param s the source, null for the user's own image
	 * @return background-sentinel2.jpg for the world's sources (Sentinel-2's years),
	 *         else background.jpg
	 */
	public static String fileName(Imagery.Source s)
	{
		boolean world = s != null && s.name.startsWith("Sentinel-2 ");
		return world ? "background-sentinel2.jpg" : "background.jpg";
	}

	/**
	 * The file the image is saved as, from what's asked.
	 *
	 * @param asked the name asked for
	 * @return it trimmed (background.jpg when empty), .jpg added unless it ends in .jpg or .jpeg
	 */
	public static String saveAs(String asked)
	{
		String name = asked.trim();
		if (name.isEmpty())
			name = "background.jpg";
		if (!name.toLowerCase(Locale.ROOT).endsWith(".jpg") && !name.toLowerCase(Locale.ROOT).endsWith(".jpeg"))
			name += ".jpg";
		return name;
	}

	/**
	 * The pixels asked for at first: the finest the source has, unless the image
	 * would be larger than MAX_PIXELS.
	 *
	 * @param s the source, null for the user's own image
	 * @param margin how far round the track the image goes, m
	 * @return the pixels, m, rounded up to the centimetre
	 */
	public double resolution(Imagery.Source s, double margin)
	{
		double finest = s == null ? 0.25 : s.resolution;
		double width = extent[2] - extent[0] + 2 * margin, height = extent[3] - extent[1] + 2 * margin;
		double res = Math.max(finest, Math.max(width, height) / MAX_PIXELS);
		return Math.ceil(res * 100) / 100;
	}

	/**
	 * The user's own image's coordinates.
	 *
	 * @param index their place in PROJECTIONS
	 * @param image the image (its .prj, for the first)
	 * @return the projection; null for its .prj when there's none the editor knows
	 */
	public Imagery.Projection projection(int index, File image)
	{
		switch (index)
		{
			case 0:
				return Imagery.projectionFor(image, new StringBuilder());
			case 1:
				return Imagery.LAT_LON;
			case 2:
				return Imagery.WEB_MERCATOR;
			case 3:
				int zone = (int) Math.floor((lon0 + 180) / 6) + 1;
				return Imagery.utm(Math.max(1, Math.min(60, zone)), lat0 < 0);
			default:
				return Imagery.RD_NEW;
		}
	}

	/**
	 * How the image is asked for, in words, for its report.
	 *
	 * @param s the source, null for the user's own image
	 * @param ownFile the user's image, when it's that
	 * @param coordinates its coordinates, as PROJECTIONS has them
	 * @param margin how far round the track it goes, m
	 * @param res its pixels, m
	 * @param width its width, pixels
	 * @param height its height, pixels
	 * @param fileName the file it's saved as in the track's folder
	 * @return a line each
	 */
	public String settings(Imagery.Source s, File ownFile, String coordinates, double margin, double res, int width, int height, String fileName)
	{
		StringBuilder b = new StringBuilder();
		if (s != null)
			b.append("Source: ").append(s.name).append(" (its finest pixels ").append(number(s.resolution)).append(" m)\n");
		else
			b.append("Source: your own image ").append(ownFile.getPath()).append(", its world file ")
				.append(Imagery.worldFileFor(ownFile) != null ? Imagery.worldFileFor(ownFile).getName() : "none").append(", its coordinates ")
				.append(coordinates).append('\n');
		b.append("Margin: ").append(number(margin)).append(" m around the track (the terrain's border margin: ").append(format(terrainMargin(context)))
			.append(" m)\n");
		b.append(String.format(Locale.US, "Pixels: %s m each, %,d by %,d%n", number(res), width, height));
		b.append("Save as: ").append(fileName).append(" in the track's folder\n");
		b.append(String.format(Locale.US, "The track's place (Properties > Georeference): latitude %.6f, longitude %.6f, heading %s degrees%n", lat0, lon0,
			number(heading)));
		return b.toString();
	}

	/**
	 * Every value Get image uses, as a command file's section ("[background image]"):
	 * what a command line needs to get the same image again. The source by its name
	 * (or the user's own image, its file and its coordinates), the margin and the
	 * pixels as they were used, and the file's name; the track's place in a comment.
	 *
	 * @param section where the lines go (its [name] line is the caller's)
	 * @param s the source, null for the user's own image
	 * @param ownFile the user's image's file as given, when it's that
	 * @param coordinates its coordinates, as PROJECTIONS has them
	 * @param margin how far round the track it goes, m, as used
	 * @param res its pixels, m, as used
	 * @param fileName the file it's saved as, as used
	 */
	public void section(CommandFile.Section section, Imagery.Source s, String ownFile, String coordinates, double margin, double res, String fileName)
	{
		section.comment("the values this image was got with: a command line gets it again with them");
		section.comment(String.format(Locale.US, "the track's place (Properties > Georeference): latitude %.6f, longitude %.6f, heading %s", lat0, lon0,
			number(heading)));
		section.control("source", SOURCE, s != null ? s.name : OWN);
		if (s == null)
		{
			section.control("own image", OWN_FILE, oneLine(ownFile));
			section.control("own image coordinates", COORDINATES, coordinates);
		}
		else
			section.hidden(OWN_FILE, COORDINATES);
		section.control("margin", MARGIN, number(margin));
		section.comment("m around the track");
		section.control("pixels", PIXELS, number(res));
		section.comment("m each");
		section.control("save as", SAVE_AS, oneLine(fileName));
		section.comment("in the track's folder");
	}

	/**
	 * Makes an image saved in the track's folder the background, as the image
	 * settings (Properties > Image) have it: its file, its pixels and where its top
	 * left is, locked there. (The editor also shows it: gui.BackgroundImageDialog.apply.)
	 *
	 * @param context the track
	 * @param fileName the image, in the track's folder
	 * @param left its left edge in the editor's frame, m
	 * @param top its top edge
	 * @param res its pixels, m
	 */
	public static void apply(TrackContext context, String fileName, double left, double top, double res)
	{
		Properties properties = Properties.getInstance();
		// the view places the image's top left at the first segment's first point plus the offset
		Point3D first = context.getTrackData().getSegments().get(0).getPoints()[0];
		properties.setImage(fileName);
		properties.setImageScale(res);
		properties.setImgOffset(new EditorPoint(left - first.x, top - first.y));
		// placed where it is on the earth: locked, so a drag can't move it off
		properties.setImageLocked(true);
	}

	/**
	 * Keeps the background image's scale and where its top left corner is in the
	 * image itself, when it's a JPEG (utils.BackgroundImageInfo), as the editor does
	 * when it saves the project (gui.EditorFrame.storeBackgroundInImage), so
	 * choosing it again puts it back where it was. A JPEG that can't be written to is
	 * left as it is.
	 *
	 * @param context the track
	 * @return why it couldn't be kept, null when it was or there's none to keep
	 */
	public static String storeInImage(TrackContext context)
	{
		Properties properties = Properties.getInstance();
		String name = properties.getImage();
		if (name == null || name.trim().isEmpty() || context.getTrackData().getSegments().isEmpty())
			return null;
		File image;
		try
		{
			java.nio.file.Path path = java.nio.file.Paths.get(name);
			if (path.getParent() == null)
				path = java.nio.file.Paths.get(properties.getPath()).resolve(path);
			image = path.toFile();
		}
		catch (java.nio.file.InvalidPathException e)
		{
			return null;
		}
		Point3D[] points = context.getTrackData().getSegments().get(0).getPoints();
		if (points == null || points.length == 0 || !utils.BackgroundImageInfo.isJpeg(image) || !image.isFile() || !(properties.getImageScale() > 0))
			return null;
		Georeference geo = context.getTrackData().getGeoreference();
		boolean placed = geo != null && geo.problem() == null;
		try
		{
			utils.BackgroundImageInfo.write(image, new utils.BackgroundImageInfo(properties.getImageScale(), points[0].x + properties.getImgOffset().getX(),
				points[0].y + properties.getImgOffset().getY(), placed ? geo.getLatitude() : Double.NaN, placed ? geo.getLongitude() : Double.NaN,
				placed ? geo.getHeading() : Double.NaN));
			return null;
		}
		catch (IOException e)
		{
			return "the background image's scale and place couldn't be kept in " + image + ": " + e;
		}
	}

	/** Told how Get image is going, by the thread it runs on (Run.make). */
	public interface Watch
	{
		/**
		 * What it's doing now.
		 *
		 * @param stage what, as it's shown
		 */
		void stage(String stage);

		/**
		 * A source is asked for where the one before has no image.
		 *
		 * @param from the source, and where it's asked
		 */
		void source(String from);

		/**
		 * Some of the pieces are in.
		 *
		 * @param count how many
		 * @param of of how many
		 */
		void done(int count, int of);

		/**
		 * How much of the piece coming in has come.
		 *
		 * @param bytes how much
		 * @param attempt which try, 0 for the first
		 * @param from the source it's from, and where it's asked
		 */
		void received(long bytes, int attempt, String from);

		/**
		 * Whether it's to stop.
		 *
		 * @return true to stop at the next piece
		 */
		boolean stopped();
	}

	/**
	 * One Get image: what it's asked for (as it was when it started), the downloads
	 * made or tried (each noted when it ends, or when Get image is stopped), the
	 * image made and what came of it. Made by the thread that asks; make runs on
	 * another (the dialog's worker), stop on the first.
	 */
	public final class Run
	{
		/** the source, null for the user's own image */
		public final Imagery.Source			source;
		/** the user's image, when it's that */
		public final File					ownFile;
		/** its coordinates */
		private final Imagery.Projection	ownProjection;
		/** how far round the track it goes, m */
		public final double					margin;
		/** its pixels, m */
		public final double					res;
		/** its edges in the editor's frame, m */
		public final double					left, right, bottom, top;
		/** its size, pixels */
		public final int					width, height;
		/** the file it's saved as, in the track's folder, and its name */
		public final File					out;
		/** its file's name */
		public final String					fileName;
		/** how it was asked for, in words (settings) */
		public final String					settings;
		/** every value it used, as a command file's section (the caller's: the dialog's names its controls) */
		public volatile String				parameters	= "";
		/** the downloads that ended, each what came of it under it (Download.line) */
		private final List<String>			downloads	= new ArrayList<String>();
		/** the download going on, null for none */
		private Download					open;
		/** whether it was stopped: nothing more is noted */
		private boolean						stopped;
		/** the image made (image), null for none */
		public volatile String				image;
		/** what came of it, as it's shown */
		public volatile String				result		= "Not finished.";
		/** whether it failed or was stopped */
		public volatile boolean				failed;
		/** the download's source pixels, m (Imagery.Picture.sourcePixels): NaN when not known */
		public volatile double				sourcePixels	= Double.NaN;
		/**
		 * the download's sources (the one chosen, then those its holes came from) and
		 * their credits, for its record (DataCredits)
		 */
		public volatile String				sourcesUsed, creditsUsed;
		/** what the download says of where its source had no image, and what filled it; empty for nothing */
		public volatile String				holesNote	= "";
		/** where the image is gray, none of the sources having it there, for what was left unfinished; null where it isn't */
		public volatile String				grayWhere;

		/**
		 * A Get image, as asked for.
		 *
		 * @param source the source, null for the user's own image
		 * @param ownFile the user's image, when it's that
		 * @param ownProjection its coordinates, when it's that
		 * @param coordinates their name, as PROJECTIONS has it, for the report
		 * @param margin how far round the track it goes, m
		 * @param res its pixels, m
		 * @param fileName the file it's saved as in the track's folder (saveAs)
		 */
		public Run(Imagery.Source source, File ownFile, Imagery.Projection ownProjection, String coordinates, double margin, double res, String fileName)
		{
			this.source = source;
			this.ownFile = ownFile;
			this.ownProjection = ownProjection;
			this.margin = margin;
			this.res = res;
			left = extent[0] - margin;
			right = extent[2] + margin;
			bottom = extent[1] - margin;
			top = extent[3] + margin;
			width = (int) Math.ceil((right - left) / res);
			height = (int) Math.ceil((top - bottom) / res);
			this.fileName = fileName;
			out = new File(Properties.getInstance().getPath(), fileName);
			settings = BackgroundImageJob.this.settings(source, ownFile, coordinates, margin, res, width, height, fileName);
		}

		/**
		 * Gets the image and saves it in the track's folder: the user's own, turned to
		 * the track; or the source's, each piece turned to the track as it comes in,
		 * then the sources after it (the next best) asked in turn where it has no image
		 * (or all of it, from a source that falls back when its server doesn't answer:
		 * Imagery.fetch).
		 *
		 * @param watch told how it's going, and asked whether to stop
		 * @return the image saved; null when it was stopped before it was saved
		 * @throws IOException when it can't be had or saved
		 */
		public BufferedImage make(Watch watch) throws IOException
		{
			BufferedImage made;
			if (source == null)
			{
				BufferedImage own = ImageIO.read(ownFile);
				if (own == null)
					throw new IOException("can't read " + ownFile.getName());
				Imagery.Picture picture = new Imagery.Picture(own, ownProjection, Imagery.readWorldFile(Imagery.worldFileFor(ownFile)));
				sourcePixels = picture.sourcePixels;
				watch.stage("Turning it to the track");
				made = Imagery.warp(picture, frame, left, top, res, width, height, null);
			}
			else
			{
				// each piece turned to the track as it comes in (an image server is asked
				// only for the pieces the editor's rectangle needs, and the box round
				// it isn't kept whole)
				Imagery.Warp warp = new Imagery.Warp(frame, left, top, res, width, height);
				// (the source's pixels: the coarsest of the pieces')
				double[] coarsest = { Double.NaN };
				// the source being downloaded from, as the stage says it
				String[] from = { source.name };
				// the download going on, for the report: its pieces, bytes and tries
				Download[] now = { new Download(source.name) };
				Imagery.Progress progress = new Imagery.Progress()
				{
					@Override
					public boolean done(int count, int of)
					{
						// stopped: another download may be showing its progress now
						if (watch.stopped())
							return false;
						watch.done(count, of);
						now[0].done(count, of);
						return !watch.stopped();
					}

					@Override
					public void received(long b, int a)
					{
						if (watch.stopped())
							return;
						watch.received(b, a, from[0]);
						now[0].received(b, a);
					}
				};
				start(now[0]);
				// (when the source falls back and its server doesn't answer: why, and what it
				// hasn't given left as holes)
				IOException fellBack;
				try
				{
					fellBack = Imagery.fetch(source, warp, res, piece -> {
						if (!Double.isNaN(piece.sourcePixels) && !(piece.sourcePixels <= coarsest[0]))
							coarsest[0] = piece.sourcePixels;
						warp.piece(piece);
					}, progress);
				}
				catch (IOException | RuntimeException e)
				{
					end(now[0], failure(e, watch.stopped()));
					throw e;
				}
				sourcePixels = coarsest[0];
				// where the source has only its placeholder for having no image, or didn't
				// answer: from the sources after it (the next best) that cover the place, in turn
				int holes = warp.holes(), all = width * height;
				if (fellBack != null)
					end(now[0], failure(fellBack, false) + (holes == all ? "" : ", after " + percent(all - holes, all) + " of the image came")
						+ ": the rest is to come from the sources after it");
				else
					end(now[0], "came in" + (Double.isNaN(coarsest[0]) ? "" : String.format(Locale.US, ", its pixels %.2f m", coarsest[0]))
						+ (holes == 0 ? "" : ", with no image for " + percent(holes, all) + " of it"));
				// (each source asked where it has none: what it filled is noted when the next is
				// asked, or at the end; a source whose server didn't answer, when it's passed over)
				int[] before = { holes };
				boolean[] asking = { false };
				String where = fellBack != null ? " where " + source.name + " didn't answer" : " where " + source.name + " has no image";
				List<Imagery.Source> filled;
				try
				{
					filled = Imagery.fillHoles(warp, source, Imagery.sources(), res, next -> {
						if (asking[0])
							end(now[0], filledBy(before[0], warp.holes(), all));
						from[0] = next.name + where;
						watch.source(from[0]);
						now[0] = new Download(from[0]);
						start(now[0]);
						asking[0] = true;
						before[0] = warp.holes();
					}, (next, e) -> {
						end(now[0], failure(e, false) + ": the sources after it are asked");
						asking[0] = false;
					}, progress);
				}
				catch (IOException | RuntimeException e)
				{
					if (asking[0])
						end(now[0], failure(e, watch.stopped()));
					throw e;
				}
				if (asking[0])
					end(now[0], filledBy(before[0], warp.holes(), all));
				// none of the image came (the source didn't answer, nor did any after it that has the place)
				if (fellBack != null && warp.holes() == all)
					throw fellBack;
				// (a source whose server didn't answer, and gave none of the image, isn't one it's from)
				boolean gave = fellBack == null || holes < all;
				String names = gave ? source.name : "", credits = gave ? source.credit : "", fillers = "";
				for (Imagery.Source next : filled)
				{
					names += names.isEmpty() ? next.name : ", and " + next.name + " where it has none";
					credits += (credits.isEmpty() ? "" : "; ") + next.credit;
					fillers += (fillers.isEmpty() ? "" : " and then ") + next.name;
				}
				sourcesUsed = names;
				creditsUsed = credits;
				String gray = warp.holes() == 0 ? "." : ", but for " + percent(warp.holes(), all) + ", which none has: it's gray.";
				// where it's gray, in the track's frame (the image's top row is its top)
				int[] box = warp.holesBox();
				if (box != null)
					grayWhere = String.format(Locale.US, "%s of the image is gray, no source having an image there: within x %.0f to %.0f m, y %.0f to %.0f m in the track's frame",
						percent(warp.holes(), all), left + box[0] * (right - left) / width, left + (box[2] + 1) * (right - left) / width,
						top - (box[3] + 1) * (top - bottom) / height, top - box[1] * (top - bottom) / height);
				if (fellBack != null)
					holesNote = " " + source.name + " didn't answer (" + said(fellBack) + ")"
						+ (gave ? " after " + percent(all - holes, all) + " of the image came" : "")
						+ (fillers.isEmpty() ? ", and none of the other sources has the rest: it's gray." : ": the rest is from " + fillers + gray);
				else
					holesNote = holes == 0 ? ""
						: " " + source.name + " has no image for " + percent(holes, all) + " of it"
							+ (fillers.isEmpty() ? ", and none of the other sources has it: it's gray." : ": that's from " + fillers + gray);
				made = warp.image(credits);
			}
			if (watch.stopped())
				return null;
			watch.stage("Saving " + out.getName());
			Imagery.writeJpeg(made, out);
			return made;
		}

		/**
		 * The image saved: its record (DataCredits), where it came from and when, for
		 * the track's file's data sources. (Making it the background is apply's.)
		 */
		public void keepRecord()
		{
			DataCredits.keepBackgroundImage(Properties.getInstance().getPath(), fileName, source == null ? "your image " + ownFile.getName() : sourcesUsed,
				source == null ? null : creditsUsed);
		}

		/**
		 * The image saved, as it's shown.
		 *
		 * @return its file, size and pixels, that it's the background, and where its
		 *         source had no image
		 */
		public String saved()
		{
			// (the source's pixels coarser than asked: its finer tiles would have been too many)
			String coarser = sourcePixels > res * 1.001 ? String.format(Locale.US,
				" The source's pixels are %.2f m: its finer ones would have been too many tiles to download.", sourcePixels) : "";
			return String.format(Locale.US, "Saved %s, %d by %d pixels of %.2f m: it's the 2D view's background (Properties > Image).%s%s", fileName, width,
				height, res, coarser, source == null ? "" : holesNote);
		}

		/**
		 * The image Get image made, for its report: its file, size and pixels, the
		 * area it covers in the track's frame, where it came from and its credits, the
		 * source's pixels, where the source had no image, and how the 2D view places it.
		 *
		 * @return a line each
		 */
		public String imageReport()
		{
			StringBuilder b = new StringBuilder();
			b.append(String.format(Locale.US, "file: %s in the track's folder, %,d by %,d pixels of %s m, %,d KB%n", out.getName(), width, height, number(res),
				(out.length() + 1023) / 1024));
			b.append(String.format(Locale.US, "area: x %.1f to %.1f m, y %.1f to %.1f m in the track's frame (the track and %s m around it)%n", left,
				left + width * res, top - height * res, top, number(margin)));
			if (source == null)
				b.append("from: your image ").append(ownFile.getPath()).append('\n');
			else
			{
				b.append("from: ").append(sourcesUsed).append('\n');
				b.append("credits: ").append(creditsUsed).append('\n');
			}
			if (!Double.isNaN(sourcePixels))
				b.append(String.format(Locale.US, "source's pixels: %.2f m%s%n", sourcePixels,
					source != null && sourcePixels > res * 1.001 ? " (its finer ones would have been too many tiles to download)" : ""));
			if (source != null)
				b.append("no image: ").append(holesNote.isEmpty() ? "none: the source has all of it" : holesNote.trim()).append('\n');
			Point3D first = context.getTrackData().getSegments().get(0).getPoints()[0];
			b.append(String.format(Locale.US, "the 2D view's background (Properties > Image): %s m a pixel, its top left %.1f, %.1f m from the first segment's start, locked%n",
				number(res), left - first.x, top - first.y));
			return b.toString();
		}

		/**
		 * A download starts.
		 *
		 * @param d the download
		 */
		synchronized void start(Download d)
		{
			if (!stopped)
				open = d;
		}

		/**
		 * A download ended.
		 *
		 * @param d the download
		 * @param what what came of it
		 */
		synchronized void end(Download d, String what)
		{
			if (open == d)
			{
				downloads.add(d.line(what));
				open = null;
			}
		}

		/**
		 * Get image stopped: the download going on noted as stopped, and nothing more
		 * after it.
		 *
		 * @param why what's shown
		 */
		public synchronized void stop(String why)
		{
			if (open != null)
				downloads.add(open.line("stopped"));
			open = null;
			stopped = true;
			result = why;
			failed = true;
		}

		/**
		 * The downloads, for the report.
		 *
		 * @return a line each and what came of it under it; "none" for none
		 */
		public synchronized String downloads()
		{
			return downloads.isEmpty() ? source == null ? "none: it's your own image" : "none" : String.join("\n", downloads);
		}

		/**
		 * The report: what came of it and what Check finds now (its count) as it's
		 * shown; the report kept adds what was downloaded and what came of each
		 * (Download), the image made (imageReport), Check's messages, how it was asked
		 * for (settings) and every value it used as a command file's section
		 * (parameters).
		 *
		 * @param checked what Check finds on the track now (Reports.messages)
		 * @return the report
		 */
		public Report report(List<CheckMessage> checked)
		{
			Reports.stepChecked(SECTION, checked);
			String shown = result + "\n\nCheck: " + checked.size() + (checked.size() == 1 ? " message" : " messages") + " (Save report lists them).";
			String downloads = downloads();
			String made = image != null ? image : "none saved\n";
			List<String> failed = new ArrayList<String>();
			if (this.failed)
				failed.add("the image wasn't made: " + result);
			if (grayWhere != null)
				failed.add(grayWhere);
			failed.addAll(Reports.failedDownloads(downloads));
			String text = shown + "\n\n" + Reports.unfinished(failed) + "\n" + new Reports.Figures().add("failed or unfinished", failed.size()).check(checked, null).lines()
				+ "\nDownloads\n" + downloads.replaceAll("(?m)^(?! )", "  ") + "\n\nImage\n" + made.replaceAll("(?m)^", "  ") + "\nCheck: "
				+ Reports.check(checked) + "\nHow it was got\n" + settings.replaceAll("(?m)^", "  ") + "\nTo run it again (a command file's section)\n\n"
				+ parameters;
			return new Report(shown, text);
		}
	}

	/** A Get image's report (Run.report). */
	public static final class Report
	{
		/** what's shown: what came of it, and what Check finds now */
		public final String	shown;
		/** the report kept (Save report): that, the downloads, the image, Check's messages, how it was got and its section */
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
		String path = Properties.getInstance().getPath();
		String name = context.getTrackData().getHeader().getName();
		if (name == null || name.trim().isEmpty())
			name = path != null ? new File(path).getName() : "track";
		return name;
	}

	/**
	 * A download made or tried for the image, for its report: what it was, when it
	 * started, how much came, how many tries it took and how many pieces came in.
	 * Told as the download goes on (received, done), by the download's thread.
	 */
	static final class Download
	{
		/** what it is: the source, and where it was asked */
		private final String	what;
		/** when it started (System.currentTimeMillis) */
		private final long		started	= System.currentTimeMillis();
		/** the bytes of the pieces done, -1 while there's been none; the bytes of the piece coming in, -1 for none */
		private long			bytes	= -1, piece = -1;
		/** the most tries a piece has taken; the pieces in, of how many */
		private int				tries, pieces, of;

		/**
		 * A download, starting now.
		 *
		 * @param what what it is: the source, and where it was asked
		 */
		Download(String what)
		{
			this.what = what;
		}

		/**
		 * How much of the piece coming in has come.
		 *
		 * @param b how much
		 * @param attempt which try, 0 for the first
		 */
		synchronized void received(long b, int attempt)
		{
			piece = b;
			tries = Math.max(tries, attempt + 1);
		}

		/**
		 * Some of the pieces are in.
		 *
		 * @param count how many
		 * @param of of how many
		 */
		synchronized void done(int count, int of)
		{
			add();
			pieces = count;
			this.of = of;
		}

		/** The piece that came in counted. */
		private void add()
		{
			if (piece >= 0)
			{
				bytes = Math.max(bytes, 0) + piece;
				piece = -1;
			}
		}

		/**
		 * The download, for the report, as the other steps' reports have theirs: what,
		 * when it started, how long it took, how much came and how many tries it took,
		 * then what came of it under it.
		 *
		 * @param result what came of it
		 * @return its lines
		 */
		synchronized String line(String result)
		{
			add();
			StringBuilder b = new StringBuilder(what).append(": started ");
			b.append(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(started), java.time.ZoneId.systemDefault()).withNano(0)
				.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME).replace('T', ' '));
			b.append(", ").append((System.currentTimeMillis() - started + 500) / 1000).append(" s");
			if (bytes >= 0)
				b.append(String.format(Locale.US, ", %,d KB", (bytes + 1023) / 1024));
			if (tries > 1)
				b.append(", ").append(tries).append(" tries");
			b.append("\n    ");
			if (of > 0)
				b.append(String.format(Locale.US, "%,d of %,d %s; ", pieces, of, of == 1 ? "piece" : "pieces"));
			b.append(result.replace("\n", "\n    "));
			return b.toString();
		}
	}

	/**
	 * What came of a download that failed, for the report.
	 *
	 * @param e why it stopped
	 * @param cancelled whether Get image was stopped
	 * @return "stopped", or "failed: " and why
	 */
	private static String failure(Exception e, boolean cancelled)
	{
		if (cancelled || Web.isCancelled(e))
			return "stopped";
		return "failed: " + said(e);
	}

	/**
	 * What went wrong, for the report.
	 *
	 * @param e what went wrong
	 * @return its message, or itself when it has none
	 */
	private static String said(Exception e)
	{
		return e.getMessage() == null ? e.toString() : e.getMessage();
	}

	/**
	 * What a source asked where the one before had no image filled, for the report.
	 *
	 * @param before the image's pixels with no image before it was asked
	 * @param after those after
	 * @param all the image's pixels
	 * @return what it filled
	 */
	private static String filledBy(int before, int after, int all)
	{
		return before > after ? "came in, and filled " + percent(before - after, all) + " of the image" : "came in, but had none of what was missing";
	}

	/**
	 * A part of a whole as a percentage.
	 *
	 * @param part the part
	 * @param of the whole
	 * @return the percentage, to a tenth when less than 1%
	 */
	private static String percent(int part, int of)
	{
		double p = 100.0 * part / of;
		return String.format(Locale.US, p < 1 ? "%.1f%%" : "%.0f%%", p);
	}

	/**
	 * A length for the dialog's labels.
	 *
	 * @param meters the length, m
	 * @return it without a needless .0
	 */
	public static String format(double meters)
	{
		return meters == Math.rint(meters) ? String.format(Locale.US, "%.0f", meters) : String.format(Locale.US, "%.1f", meters);
	}

	/**
	 * A number for the report and the section.
	 *
	 * @param v the number
	 * @return it to 6 decimals without needless zeros at the end: 0.3, 100, 12.5
	 */
	public static String number(double v)
	{
		return Double.isNaN(v) || Double.isInfinite(v) ? Double.toString(v)
			: java.math.BigDecimal.valueOf(v).setScale(6, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
	}

	/**
	 * Some text on one line, as a command file's value has it.
	 *
	 * @param text the text, maybe null
	 * @return it with its line breaks made spaces and its ends trimmed; empty for null
	 */
	private static String oneLine(String text)
	{
		return text == null ? "" : text.replaceAll("\\R+", " ").trim();
	}
}
