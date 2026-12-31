/*
 *   TrackChecker.java
 *
 *    This file is part of the track editor.
 *
 *    The track editor is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    The track editor is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 */
package utils.check;

import java.awt.Point;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Vector;
import javax.imageio.ImageIO;

import utils.GameType;
import utils.Properties;
import utils.SegmentVector;
import utils.TrackData;
import utils.ac3d.Ac3d;
import utils.ac3d.Ac3dException;
import utils.ac3d.Ac3dMaterial;
import utils.ac3d.Ac3dObject;
import utils.ac3d.Ac3dSurface;
import utils.circuit.Curve;
import utils.circuit.EnvironmentMapping;
import utils.circuit.GameSides;
import utils.circuit.Graphic;
import utils.circuit.GraphicObject;
import utils.circuit.ObjShapeObject;
import utils.circuit.ObjShapeTerrain;
import utils.circuit.ObjectMap;
import utils.circuit.Pits;
import utils.circuit.Segment;
import utils.circuit.SegmentSide;
import utils.circuit.Surface;
import utils.circuit.TerrainGeneration;
import utils.circuit.TrackLight;
import utils.circuit.TrackObject;

/**
 * Checks a track for what the game won't read as meant, and says what each
 * message is about. It needs no window: Check shows its messages, and the
 * messages say what to show when double-clicked (see Subject).
 */
public class TrackChecker
{
	private final String 		sep 			= System.getProperty("file.separator");
	private final java.util.List<CheckMessage>	messages	= new java.util.ArrayList<CheckMessage>();
	private final Report		report			= new Report();
	private final TrackContext	trackContext;
	private Vector<Surface>		defaultSurfaces	= null;
	private Vector<TrackObject>	defaultObjects	= null;
	private Boolean				doubleSided		= false;
	private Boolean				flatShaded		= false;
	private Set<String> 		textures 		= new HashSet<String>();
	private String				dataDirectory	= null;
	// the segments whose own message says the road or its sides fold over or pass
	// through themselves: an overlap of one, or of the two next to it, is the same
	// problem (see checkCrossings)
	private final Set<String>	foldedSegments	= new HashSet<String>();
	// the segments whose heights Check reports as not agreeing: a steep grade or
	// a crest at one, or next to one, is the same problem (see checkProfile)
	private final Set<String>	heightProblems	= new HashSet<String>();
	private TrackData			trackData		= null;
	private Map<String,Boolean>	imageHasAlpha	= new HashMap<String, Boolean>();

	public TrackChecker(TrackContext trackContext)
	{
		this.trackContext = trackContext;
	}

	/**
	 * Checks the track as it is now.
	 *
	 * @return the messages, in order, ending with "Checking complete!"; none
	 *         when there is no track
	 */
	public java.util.List<CheckMessage> check()
	{
		messages.clear();
		report.reset();
		// (the game's track, built again for this check)
		trackBuilt = false;
		builtTrack = null;
		keptGroundRead = false;
		keptGround = null;
		trackData = trackContext.getTrackData();
		if (trackData == null)
			return new java.util.ArrayList<CheckMessage>();
		dataDirectory = trackContext.getDataDirectory();
		defaultSurfaces = trackData.getHasSurfacesReference() ? trackContext.getDefaultSurfaces() : new Vector<Surface>();
		defaultObjects = trackData.getHasObjectsReference() ? trackContext.getDefaultObjects() : new Vector<TrackObject>();

		// what the messages of each check are about, unless they say
		check(null, "files", this::checkSharedFiles);
		check(null, "sections", this::checkSectionNames);
		check(null, "heights", () ->
		{
			int before = messages.size();
			checkTrackHeight();
			// the segments whose heights it reports, for checkProfile
			for (int i = before; i < messages.size(); i++)
			{
				Segment segment = messages.get(i).getSubject() == null ? null : messages.get(i).getSubject().getSegment();
				if (segment != null)
					heightProblems.add(segment.getName());
			}
		});
		check(null, "surfaces", this::checkSurfaces);
		check(properties("Objects"), "objects", this::checkObjects);
		check(properties("Terrain"), "terrain", this::checkTerrainGeneration);
		check(properties("Env Map"), "env-map", this::checkEnvironmentMapping);
		if (trackContext.getGameType().hasSpeedDreamsExtensions())
			check(properties("Lights"), "lights", this::checkTrackLights);
		check(properties("Graphic"), "graphic", this::checkGraphic);
		check(properties("Graphic 3D"), "graphic-3d", this::checkGraphic3D);
		check(null, "menu-images", this::checkMenuImages);
		check(properties("Pit"), "pits", this::checkPits);
		check(properties("Cameras"), "cameras", this::checkCameras);
		check(null, "segments", this::checkTrack);
		check(null, "borders", this::checkVariableBorders);
		check(null, "track-width", this::checkVariableTrackWidth);
		check(null, "width-jumps", this::checkWidthJumps);
		check(null, "curb-tapers", this::checkTaperedCurbs);
		check(null, "strips", this::checkBorderStrips);
		check(null, "crossings", this::checkCrossings);
		check(null, "terrain-edges", this::checkTerrainEdges);
		check(null, "cracks", this::checkSideCracks);
		check(null, "seam-steps", this::checkSeamSteps);
		check(null, "overlaps", this::checkSideOverlaps);
		check(null, "short-segments", this::checkShortSegments);
		check(null, "side-slopes", this::checkSideSlopes);
		check(null, "side-widths", this::checkSideWidths);
		check(null, "sides-too-near", this::checkSidesTooNear);
		check(null, "border-widths", this::checkBorderWidths);
		check(null, "sides-off-ground", this::checkSidesOffGround);
		check(null, "flattened-sides", this::checkFlattenedSides);
		check(null, "missing-barriers", this::checkMissingBarriers);
		check(null, "profile", this::checkProfile);
		check(properties("General"), "header", this::checkHeader);
		check(properties("Georeference"), "georeference", this::checkGeoreference);
		// lines of the file: what saving drops isn't in the editor to show
		check(null, "unused-keys", this::checkUnusedKeys);
		// last: the values no other check has reported
		check(null, "numbers", this::checkNumbers);

		report.append("Checking complete!\n");
		return new java.util.ArrayList<CheckMessage>(messages);
	}

	/**
	 * @return the file as the games find one: the name, with any folder in it,
	 *         in the first of the folders that has it, or null. A full path isn't
	 *         found: the games put it after their folders too (see isFullPath).
	 */
	public static File findFile(String name, String... folders)
	{
		if (isFullPath(name))
			return null;
		for (String folder : folders)
		{
			if (folder == null)
				continue;
			File file = new File(folder, name);
			if (file.isFile())
				return file;
		}
		return null;
	}

	/**
	 * The radius above which TORCS's track tools (torcs-audit-track-radii) flag a
	 * curve for review: its shape depends on the track loader's floating-point
	 * rounding. It isn't wrong, so the message says what to look at.
	 */
	private static final double	LARGE_RADIUS			= 4000;
	private static final String	LARGE_RADIUS_MESSAGE	= " m is more than " + (int) LARGE_RADIUS + " m: the shape of a curve this large "
		+ "depends on the track loader's floating-point rounding, so check it closes as expected (a straight may suit better)\n";

	/** How the messages suggesting converting a texture to png end */
	private static final String	PNG_MESSAGE	= CheckMessage.PNG_MESSAGE;

	/** For a message about nothing the editor can show */
	private static final Subject	NONE	= Subject.NONE;

	/**
	 * Collects the messages: text up to a new line is one message, about the
	 * target given with it or else the one set with about().
	 */
	private class Report
	{
		private final StringBuilder	line	= new StringBuilder();
		private Subject				lineTarget;
		private boolean				lineStarted;
		private Subject				context;
		// whether the messages are about an object's model: its AC3D file or textures
		boolean						objectFile;
		private boolean				lineObjectFile;
		// the check running: its messages' group (check), and their kind where the line doesn't say (kind)
		String						tag;
		// the kind of message the next append starts (kind), and the kind of the line being built
		private String				nextKind, lineKind;

		/**
		 * The target of the messages that don't give one, until it is set again.
		 *
		 * @return the one it replaces
		 */
		Subject about(Subject target)
		{
			Subject previous = context;
			context = target;
			return previous;
		}

		void append(String text)
		{
			append(text, null);
		}

		/**
		 * The kind of message the next append starts (or the line it carries on, if that
		 * has none yet): a short fixed tag for each kind of message, as a report sorts
		 * and counts them (CheckMessage.getTag). A message without one has its check's.
		 *
		 * @param kind the kind, like crack or radius-missing
		 * @return this, to append with
		 */
		Report kind(String kind)
		{
			nextKind = kind;
			if (lineStarted && lineKind == null)
				lineKind = kind;
			return this;
		}

		void append(String text, Subject target)
		{
			for (int i = 0; i < text.length(); i++)
			{
				if (!lineStarted)
				{
					lineTarget = target != null ? target : context;
					lineObjectFile = objectFile;
					lineStarted = true;
					lineKind = nextKind;
				}
				char c = text.charAt(i);
				if (c != '\n')
				{
					line.append(c);
					continue;
				}
				messages.add(new CheckMessage(line.toString(), lineTarget == NONE ? null : lineTarget, lineObjectFile, lineKind != null ? lineKind : tag,
					tag));
				line.setLength(0);
				lineStarted = false;
				lineKind = null;
			}
			nextKind = null;
		}

		void reset()
		{
			line.setLength(0);
			lineStarted = false;
			context = null;
			objectFile = false;
			tag = null;
			nextKind = null;
			lineKind = null;
		}
	}

	/**
	 * Runs a check whose messages are about the target unless they say otherwise.
	 *
	 * @param tag its messages' tag (CheckMessage.getTag): short, fixed, one for each
	 *            check, for a report to sort and count them by
	 */
	private void check(Subject about, String tag, Runnable check)
	{
		report.about(about);
		report.tag = tag;
		try
		{
			check.run();
		}
		finally
		{
			report.about(null);
			report.tag = null;
		}
	}

	/** @return the segment, to select in the track view and open in the segment dialog */
	private Subject segment(final Segment segment)
	{
		return segment(segment, null);
	}

	/**
	 * @return the segment, to select in the track view and open in the segment dialog
	 *         on the tab: Left or Right for a side, null for as it is (see show)
	 */
	private Subject segment(final Segment segment, final String tab)
	{
		return Subject.segment(segment, tab);
	}

	/** @return a target for the segment with the name, null if there is none */
	private Subject segment(String name)
	{
		return name == null ? null : segment(trackData.getSegments().getSegmentFromName(name.trim()));
	}

	/**
	 * @return a tab of the Properties dialog, and in it the tab with the next title
	 *         and so on (see PropertiesDialog.showTabs)
	 */
	private Subject properties(final String... tabs)
	{
		return Subject.properties(tabs);
	}

	private void checkTrack()
	{
		SegmentVector segments = trackData.getSegments();

		if (segments.isEmpty())
		{
			report.kind("no-segments").append("The track has no segments\n");
		}

		checkTrackCloses(segments);

		for (Segment segment : segments)
		{
			report.about(segment(segment));
			checkSegmentSize(segment);
			checkSegmentLimits(segment);
		}
		double trackSteps = Segment.getTrackSteps(trackContext);
		if (trackSteps > Segment.MAX_TRACK_STEPS)
			report.kind("too-many-steps").append(String.format(java.util.Locale.US, "The track needs %,.0f steps, more than the editor's limit of %,d. "
				+ "The editor draws each segment with fewer steps, and the game may be slow to load it.\n", trackSteps, Segment.MAX_TRACK_STEPS), NONE);
		report.about(properties("Track"));
		double mainWidth = trackData.getMainTrack().getWidth();
		if (!Double.isNaN(mainWidth) && mainWidth <= 0)
			report.kind("main-width").append("Main Track: width is " + format(mainWidth) + " m. It must be greater than 0.\n");
		double mainStepsLength = trackData.getMainTrack().getProfilStepsLength();
		if (mainStepsLength > 0 && mainStepsLength < Segment.MIN_PROFIL_STEPS_LENGTH)
			report.kind("profil-steps-short").append("Main Track: profil steps length " + format(mainStepsLength) + " m is shorter than the editor allows ("
				+ format(Segment.MIN_PROFIL_STEPS_LENGTH) + " m), so segments that use it need a very large number of steps\n");
		else if (mainStepsLength < 0)
			report.kind("profil-steps-negative").append("Main Track: profil steps length " + format(mainStepsLength) + " m is negative. It must be 0 (none) or at least "
				+ format(Segment.MIN_PROFIL_STEPS_LENGTH) + " m. Segments that use it are built in one step.\n");
		report.about(null);

		// a side reaching past a curve's center: GameSides.problems, in checkSide

		report.about(properties("Track", "Left"));
		checkMainTrackSide(trackData.getMainTrack().getLeft(), "Left");
		report.about(properties("Track", "Right"));
		checkMainTrackSide(trackData.getMainTrack().getRight(), "Right");
		report.about(null);

		// the editor shows what the game uses (see GameSides); these point out values in the
		// file that the game ignores or that it takes from an earlier segment
		for (int i = 0; i < segments.size(); i++)
		{
			Segment segment = segments.get(i);
			Segment previousSegment = i > 0 ? segments.get(i - 1) : null;

			report.about(segment(segment, "Left"));
			checkSide(segment, previousSegment, segment.getLeft(), "Left", false);
			report.about(segment(segment, "Right"));
			checkSide(segment, previousSegment, segment.getRight(), "Right", true);
		}
		report.about(null);
	}

	/**
	 * Values the segment dialog doesn't accept (see the limits in Segment): a
	 * track read from a file can have them, and the editor builds such a segment
	 * in at most Segment.MAX_STEPS steps.
	 */
	private void checkSegmentLimits(Segment segment)
	{
		String name = "Segment " + segment.getName() + ": ";
		double length;
		if (segment.getType().equals("str"))
		{
			length = segment.getLength();
			if (length > Segment.MAX_LENGTH)
				report.kind("length-too-long").append(name + "length " + format(length) + " m is longer than the editor allows (" + format(Segment.MAX_LENGTH) + " m)\n");
		}
		else
		{
			Curve curve = (Curve) segment;
			if (curve.getRadiusStart() > Segment.MAX_RADIUS)
				report.kind("radius-too-large").append(name + "radius " + format(curve.getRadiusStart()) + " m is larger than the editor allows (" + format(Segment.MAX_RADIUS) + " m)\n");
			else if (curve.getRadiusStart() > LARGE_RADIUS)
				report.kind("radius-large").append(name + "radius " + format(curve.getRadiusStart()) + LARGE_RADIUS_MESSAGE);
			if (curve.getValidRadiusEnd() > Segment.MAX_RADIUS && curve.getValidRadiusEnd() != curve.getRadiusStart())
				report.kind("radius-too-large").append(name + "end radius " + format(curve.getValidRadiusEnd()) + " m is larger than the editor allows (" + format(Segment.MAX_RADIUS) + " m)\n");
			else if (curve.getValidRadiusEnd() > LARGE_RADIUS && curve.getValidRadiusEnd() != curve.getRadiusStart())
				report.kind("radius-large").append(name + "end radius " + format(curve.getValidRadiusEnd()) + LARGE_RADIUS_MESSAGE);
			if (curve.getArcDeg() > Segment.MAX_ARC)
				report.kind("arc-too-large").append(name + "arc " + format(curve.getArcDeg()) + " deg is more than the editor allows (" + format(Segment.MAX_ARC) + " deg, five turns)\n");
			length = curve.getArcRad() * (curve.getRadiusStart() + curve.getValidRadiusEnd()) / 2;
		}
		if (segment.hasProfilSteps() && segment.getProfilSteps() > Segment.MAX_PROFIL_STEPS)
			report.kind("steps-too-many").append(name + "steps " + segment.getProfilSteps() + " is more than the editor allows (" + Segment.MAX_PROFIL_STEPS + ")\n");
		if (segment.hasProfilStepsLength() && segment.getProfilStepsLength() > 0 && segment.getProfilStepsLength() < Segment.MIN_PROFIL_STEPS_LENGTH)
			report.kind("steps-length-short").append(name + "steps length " + format(segment.getProfilStepsLength()) + " m is shorter than the editor allows ("
				+ format(Segment.MIN_PROFIL_STEPS_LENGTH) + " m)\n");
		else if (segment.hasProfilStepsLength() && segment.getProfilStepsLength() < 0)
			report.kind("steps-length-negative").append(name + "steps length " + format(segment.getProfilStepsLength()) + " m is negative. It must be 0 (none) or at least "
				+ format(Segment.MIN_PROFIL_STEPS_LENGTH) + " m. The segment is built in one step.\n");
		double steps = segment.getGameSteps(trackContext, length);
		if (steps > Segment.MAX_STEPS)
			report.kind("segment-too-many-steps").append(name + String.format(java.util.Locale.US, "the game builds it in %,.0f steps, more than the editor's limit of %,d. "
				+ "The editor draws it in %,d, and the game may be slow to load it.\n", steps, Segment.MAX_STEPS, Segment.MAX_STEPS));
	}

	/**
	 * A straight needs a length, and a curve a radius and an arc, greater than 0.
	 * The games read a missing one as 0, and build each segment in steps of the
	 * profile step length: with 0 a straight or an arc has no length (a curve with
	 * no radius turns on the spot), and with less than 0 the steps go backwards, or
	 * there are none and the segment isn't built.
	 */
	private void checkSegmentSize(Segment segment)
	{
		String name = "Segment " + segment.getName() + ": ";
		if (segment.getType().equals("str"))
		{
			double length = segment.getLength();
			if (Double.isNaN(length))
				report.kind("length-missing").append(name + "length is missing. The game reads it as 0, so the straight has no length.\n");
			else if (length == 0)
				report.kind("length-zero").append(name + "length 0: the straight has no length\n");
			else if (length < 0)
				report.kind("length-negative").append(name + "length " + format(length) + " m: a straight needs a length greater than 0. "
					+ "The game builds this one backward or not at all.\n");
			return;
		}

		Curve curve = (Curve) segment;
		double radius = curve.getRadiusStart();
		if (Double.isNaN(radius))
			report.kind("radius-missing").append(name + "radius is missing. The game reads it as 0, so the curve turns in place.\n");
		else if (radius == 0)
			report.kind("radius-zero").append(name + "radius is 0, so the curve turns in place\n");
		else if (radius < 0)
			report.kind("radius-negative").append(name + "radius " + format(radius) + " m: a curve needs a radius greater than 0\n");

		// an end radius that isn't set is the start radius
		double end = curve.getValidRadiusEnd();
		if (!Double.isNaN(end) && end <= 0 && end != radius)
			report.kind("radius-negative").append(name + "end radius " + format(end) + " m: a curve needs a radius greater than 0\n");

		// less than half the width: the road's inside edge crosses the curve's centre
		// (the segment dialog doesn't allow it)
		// (variable track width: the half width on the inside, at each end)
		double[] mainWidths = curve.getValidMainWidths(trackContext);
		boolean rightTurn = "rgt".equals(curve.getType());
		double half = rightTurn ? mainWidths[1] : mainWidths[0];
		double halfEnd = rightTurn ? mainWidths[3] : mainWidths[2];
		String halfName = trackContext.getVariableTrackWidth() && trackData.hasVariableWidth() ? "the track's inside half width" : "half the track's width";
		if (radius > 0 && radius < half)
		{
			report.kind("radius-inside-center").append(name + "radius " + format(radius) + " m is less than " + halfName + " (" + format(half)
				+ " m): the inside edge of the road crosses the curve's center\n");
			foldedSegments.add(curve.getName());
		}
		if (end > 0 && end < halfEnd && (end != radius || halfEnd != half))
		{
			report.kind("radius-inside-center").append(name + "end radius " + format(end) + " m is less than " + halfName + " (" + format(halfEnd)
				+ " m): the inside edge of the road crosses the curve's center\n");
			foldedSegments.add(curve.getName());
		}

		double arc = curve.getArcDeg();
		if (Double.isNaN(arc))
			report.kind("arc-missing").append(name + "arc is missing. The game reads it as 0, so the curve has no length and doesn't turn.\n");
		else if (arc == 0)
			report.kind("arc-zero").append(name + "arc 0: the curve has no length and doesn't turn\n");
		else if (arc < 0)
			report.kind("arc-negative").append(name + "arc " + format(arc) + " deg: a curve needs an arc greater than 0. "
				+ "The game builds this one backward or not at all.\n");
		else if (arc > 360)
			checkFullTurns(curve, name);
	}

	/**
	 * the least two parts of the road that overlap in plan have to be apart in
	 * height, like a curve of more than a full turn each turn (m): a car's height
	 * with room to spare, less than a parking garage's floors
	 */
	private static final double	MIN_CLEARANCE	= 2.5;

	/**
	 * More than a full turn is fine when the curve climbs or drops enough each turn
	 * (a parking garage ramp winds over itself several times), or when its radius
	 * changes by more than the road's whole width each turn (a spiral that doesn't
	 * reach itself). Otherwise it passes through itself, almost always from a
	 * mistyped arc.
	 */
	private void checkFullTurns(Curve curve, String name)
	{
		double turns = curve.getArcDeg() / 360;

		// the road, sides, borders and barriers from one edge to the other
		double across = trackData.getMainTrack().getValidWidth();
		for (boolean right : new boolean[] { false, true })
		{
			GameSides.State side = GameSides.of(curve, right, trackContext);
			across += Math.max(side.sideStartWidth, side.sideEndWidth) + side.borderWidth + side.barrierWidth;
		}
		if (Math.abs(curve.getValidRadiusEnd() - curve.getRadiusStart()) / turns >= across)
			return;

		double rise = (curve.getCalculatedHeightEndLeft() + curve.getCalculatedHeightEndRight()
			- curve.getCalculatedHeightStartLeft() - curve.getCalculatedHeightStartRight()) / 2;
		double perTurn = Math.abs(rise) / turns;
		if (!(perTurn >= MIN_CLEARANCE))
		{
			report.kind("full-turn").append(name + "arc is " + format(curve.getArcDeg()) + " deg, more than a full turn (360 deg), and the curve's height changes only "
				+ (Double.isNaN(perTurn) ? "0" : format(perTurn)) + " m per turn (less than " + format(MIN_CLEARANCE)
				+ " m), so the road passes through itself\n");
			foldedSegments.add(curve.getName());
		}
	}

	/** the parts of each segment that overlap: "curve 3's right side overlaps curve 9's right side", for each pair */
	private static String overlappingParts(utils.circuit.TrackCrossing.Overlap overlap)
	{
		String[] names = { "right side", "road", "left side" };
		java.util.List<String> pairs = new java.util.ArrayList<String>();
		for (int firstPart = 0; firstPart < 3; firstPart++)
		{
			for (int secondPart = 0; secondPart < 3; secondPart++)
			{
				if (overlap.parts[firstPart][secondPart])
					pairs.add(overlap.firstSegment + "'s " + names[firstPart] + " overlaps " + overlap.secondSegment + "'s "
						+ names[secondPart]);
			}
		}
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < pairs.size(); i++)
			text.append(i == 0 ? "" : i == pairs.size() - 1 ? " and " : ", ").append(pairs.get(i));
		return text.toString();
	}

	/**
	 * Where the track passes over or through itself, in different segments: two
	 * parts that overlap in plan, from one side's barrier to the other's, with
	 * their roads less than MIN_CLEARANCE apart in height (a figure eight without
	 * a climb, or a track that runs back over itself), as the game builds them
	 * (see TrackCrossing.findOverlaps). A curve of more than a full turn over
	 * itself is checkFullTurns'. TORCS's trackgen builds a bridge where the
	 * centerlines cross at different heights; where it can't, the upper road has
	 * nothing under it.
	 */
	private void checkCrossings()
	{
		utils.circuit.GameTrack track;
		java.util.List<utils.circuit.TrackCrossing.Overlap> overlaps;
		try
		{
			track = utils.circuit.GameTrack.build(trackContext);
			overlaps = utils.circuit.TrackCrossing.findOverlaps(track, MIN_CLEARANCE);
		}
		catch (RuntimeException e)
		{
			// a track the game can't build either: the segments' own messages say why
			return;
		}
		if (track == null)
			return;
		// the segments next to each folded one: the two either side of a curve that
		// folds over overlap through it
		java.util.Set<String> besideFolded = new java.util.HashSet<String>();
		SegmentVector segments = trackData.getSegments();
		for (int i = 0; i < segments.size(); i++)
		{
			if (!foldedSegments.contains(segments.get(i).getName()))
				continue;
			besideFolded.add(pair(segments.get((i + segments.size() - 1) % segments.size()).getName(),
				segments.get((i + 1) % segments.size()).getName()));
		}
		java.util.Set<String> reported = crossingPairs;
		for (utils.circuit.TrackCrossing.Overlap overlap : overlaps)
		{
			String first = overlap.firstSegment, second = overlap.secondSegment;
			reported.add(pair(first, second));
			// already reported as folding over or passing through itself
			if (foldedSegments.contains(first) || foldedSegments.contains(second) || besideFolded.contains(pair(first, second)))
				continue;
			if (overlap.roadsOverlap())
			{
				report.kind("roads-overlap").append("Segments " + first + " and " + second + " overlap around (" + format(overlap.x) + ", " + format(overlap.y)
					+ ") with their roads only " + format(overlap.heightDifference) + " m apart in height (less than " + format(MIN_CLEARANCE)
					+ " m), so the road passes through itself\n", segment(second));
				continue;
			}
			// only their sides (with their borders and barriers) overlap, or a side and a road
			report.kind("edges-overlap").append("Segments " + first + " and " + second + " overlap around (" + format(overlap.x) + ", " + format(overlap.y)
				+ "): " + overlappingParts(overlap) + ", only " + format(overlap.heightDifference) + " m apart in height (less than "
				+ format(MIN_CLEARANCE) + " m), though their roads don't overlap. Trackgen can't build the terrain where the track's edges cross:"
				+ " narrow those sides or their borders, or move the segments apart\n", segment(second));
		}
		if (trackContext.getGameType() != GameType.TORCS)
			return;
		utils.circuit.TrackCrossing crossing;
		try
		{
			crossing = new utils.circuit.TrackCrossing(track, trackContext);
		}
		catch (RuntimeException e)
		{
			return;
		}
		for (utils.circuit.TrackCrossing.Geometry geometry : crossing.unbuilt)
		{
			String upper = segmentName(track, geometry.upperSegmentId), lower = segmentName(track, geometry.lowerSegmentId);
			// one already reported: too close in height for any bridge
			if (!reported.add(pair(upper, lower)))
				continue;
			String where = "TORCS's trackgen builds no bridge where segment " + upper + " crosses over segment " + lower + " around ("
				+ format(geometry.crossingX) + ", " + format(geometry.crossingY) + "), so the upper road has nothing under it";
			if (geometry.tooLow)
				report.kind("bridge-too-low").append(where + ". The upper road is only " + format(geometry.minimumUpperZ - geometry.lowerBarrierTopZ)
					+ " m above the lower one's barriers, and the bridge is " + format(crossing.thickness)
					+ " m thick (Terrain Generation): raise the upper road or make the bridge thinner.\n", segment(upper));
			else
				report.kind("no-bridge").append(where + ": the roads cross too close to parallel, or too near another part of the track, for trackgen to fit one\n", segment(upper));
		}
	}

	// what real tracks stay within (measured on about 220 of the games' tracks:
	// the steepest road climbs 24%, the steepest dirt track 29%, the most banked
	// 30 degrees, against 37 on the most banked real ones; no road, circuit, oval
	// or speedway has a crest or dip tighter than 67 m, and none changes its banking
	// by more than 10 degrees in 10 m)
	private static final double	MAX_GRADE			= 0.30;
	private static final double	MAX_DIRT_GRADE		= 0.40;
	private static final double	MAX_BANKING_DEG		= 37;
	private static final double	MIN_VERTICAL_RADIUS	= 50;
	// degrees per meter: 15 degrees in 10 m
	private static final double	MAX_BANKING_CHANGE	= 1.5;
	// the length the grade is measured over: about a car's
	private static final double	PROFILE_STEP		= 5;
	private static final double	GRAVITY				= 9.81;

	/**
	 * Whether the track can be driven, not only whether its heights agree: a
	 * grade or banking steeper than real tracks have, banking that changes faster
	 * than on real tracks (it rolls cars over sharply), and on tracks other than
	 * dirt tracks (which jump on purpose) a crest that throws cars into the air
	 * or a dip that bottoms them out, as tight as real tracks never are. The
	 * road's middle and edges are sampled every meter as the game's physics has
	 * them (see GameTrack.heightL); each segment gets one message of each kind,
	 * at its worst. Not a segment whose heights don't agree, or next to one:
	 * those messages come first.
	 */
	private void checkProfile()
	{
		utils.circuit.GameTrack track;
		try
		{
			track = utils.circuit.GameTrack.build(trackContext);
		}
		catch (RuntimeException e)
		{
			return;
		}
		if (track == null)
			return;
		boolean dirt = "dirt".equals(trackData.getHeader().getCategory());
		double maxGrade = dirt ? MAX_DIRT_GRADE : MAX_GRADE;

		// along the lap: where, the road's height in its middle, and its segment
		java.util.List<Double> distances = new java.util.ArrayList<Double>(), heights = new java.util.ArrayList<Double>();
		// the banking, in degrees: positive when the left edge is higher
		java.util.List<Double> banks = new java.util.ArrayList<Double>();
		java.util.List<String> names = new java.util.ArrayList<String>();
		java.util.Map<String, Double> banking = new java.util.LinkedHashMap<String, Double>();
		double lap = 0;
		for (utils.circuit.GameTrack.Seg seg : track.segs)
		{
			if (!(seg.length > 0) || Double.isInfinite(seg.length))
				continue;
			int steps = (int) Math.ceil(seg.length);
			for (int i = 0; i < steps; i++)
			{
				double along = seg.length * i / steps;
				float toStart = (float) (seg.type == utils.circuit.GameTrack.TR_STR ? along : along / seg.radius);
				float width = utils.circuit.GameTrack.width(seg, toStart);
				double right = track.heightL(seg, toStart, 0), left = track.heightL(seg, toStart, width);
				double middle = track.heightL(seg, toStart, width / 2);
				if (!Double.isFinite(right) || !Double.isFinite(left) || !Double.isFinite(middle) || !(width > 0))
					continue;
				double bank = Math.toDegrees(Math.atan2(Math.abs(left - right), width));
				banking.merge(seg.name, bank, Math::max);
				distances.add(lap + along);
				heights.add(middle);
				banks.add(Math.toDegrees(Math.atan2(left - right, width)));
				names.add(seg.name);
			}
			lap += seg.length;
		}
		int count = distances.size();
		int window = (int) PROFILE_STEP;
		if (count < 2 * window + 1)
			return;

		java.util.Map<String, Double> grades = new java.util.LinkedHashMap<String, Double>();
		java.util.Map<String, Double> crests = new java.util.LinkedHashMap<String, Double>();
		java.util.Map<String, Double> dips = new java.util.LinkedHashMap<String, Double>();
		java.util.Map<String, Double> bankingChanges = new java.util.LinkedHashMap<String, Double>();
		// a crest or dip tighter than MIN_VERTICAL_RADIUS, while the road goes over or
		// through it: it goes to the segment where it is tightest, once
		int bend = 0;
		double tightest = Double.NaN;
		String tightestAt = null;
		for (int i = 0; i <= count; i++)
		{
			if (i == count)
			{
				endBend(bend, tightest, tightestAt, crests, dips);
				break;
			}
			// the lap goes on past the start line
			int before = (i - window + count) % count, after = (i + window) % count;
			double back = distance(distances, before, i, lap), ahead = distance(distances, i, after, lap);
			double gradeBefore = (heights.get(i) - heights.get(before)) / back;
			double gradeAfter = (heights.get(after) - heights.get(i)) / ahead;
			grades.merge(names.get(i), Math.abs(gradeAfter), Math::max);
			bankingChanges.merge(names.get(i), Math.abs(banks.get(after) - banks.get(before)) / (back + ahead), Math::max);
			double change = gradeAfter - gradeBefore;
			// the radius of the curve the road goes over (a crest) or through (a dip)
			double radius = Math.abs(change) < 1e-9 ? Double.POSITIVE_INFINITY : (back + ahead) / 2 / Math.abs(change);
			int kind = dirt || !(radius < MIN_VERTICAL_RADIUS) ? 0 : change < 0 ? -1 : 1;
			if (kind != bend)
			{
				endBend(bend, tightest, tightestAt, crests, dips);
				bend = kind;
				tightest = Double.NaN;
			}
			if (kind != 0 && !(radius >= tightest))
			{
				tightest = radius;
				tightestAt = names.get(i);
			}
		}

		SegmentVector segments = trackData.getSegments();
		for (int i = 0; i < segments.size(); i++)
		{
			Segment segment = segments.get(i);
			String name = segment.getName();
			// one whose heights don't agree with its own or its neighbors' has a step there
			if (heightProblems.contains(name) || heightProblems.contains(segments.get((i + 1) % segments.size()).getName())
				|| heightProblems.contains(segments.get((i + segments.size() - 1) % segments.size()).getName()))
				continue;
			Subject where = segment(segment);
			Double grade = grades.get(name);
			if (grade != null && grade > maxGrade)
				report.kind("too-steep").append("Segment " + name + ": the road is as steep as " + Math.round(grade * 100) + "% (more than "
					+ Math.round(maxGrade * 100) + "%" + (dirt ? " on a dirt track" : "") + "), steeper than real tracks get\n", where);
			Double bank = banking.get(name);
			if (bank != null && bank > MAX_BANKING_DEG)
				report.kind("banking").append("Segment " + name + ": the road is banked as much as " + Math.round(bank) + " deg (more than "
					+ Math.round(MAX_BANKING_DEG) + " deg), more than real tracks are\n", where);
			Double bankingChange = bankingChanges.get(name);
			if (bankingChange != null && bankingChange > MAX_BANKING_CHANGE)
				report.kind("banking-change").append("Segment " + name + ": the banking changes by as much as " + Math.round(bankingChange * 10) + " deg in 10 m (more than "
					+ Math.round(MAX_BANKING_CHANGE * 10) + " deg), so it rolls cars over more sharply than real tracks do\n", where);
			Double crest = crests.get(name);
			if (crest != null && crest < MIN_VERTICAL_RADIUS)
				report.kind("crest").append("Segment " + name + ": a crest with a radius of only " + Math.round(crest) + " m (less than "
					+ Math.round(MIN_VERTICAL_RADIUS) + " m) throws cars into the air above " + kmh(crest) + " km/h\n", where);
			Double dip = dips.get(name);
			if (dip != null && dip < MIN_VERTICAL_RADIUS)
				report.kind("dip").append("Segment " + name + ": a dip with a radius of only " + Math.round(dip) + " m (less than "
					+ Math.round(MIN_VERTICAL_RADIUS) + " m) doubles the load on cars' suspension above " + kmh(dip)
					+ " km/h, so they bottom out\n", where);
		}
	}

	/** Keeps a crest (-1) or dip (1) that has ended at the segment where it is tightest, the tightest of the segment's */
	private static void endBend(int kind, double radius, String at, java.util.Map<String, Double> crests, java.util.Map<String, Double> dips)
	{
		if (kind != 0 && at != null)
			(kind < 0 ? crests : dips).merge(at, radius, Math::min);
	}

	/** @return how far it is along the lap from one sample to another, ahead of it */
	private static double distance(java.util.List<Double> distances, int from, int to, double lap)
	{
		double d = distances.get(to) - distances.get(from);
		return d > 0 ? d : d + lap;
	}

	/** @return the speed at which a crest or dip of the radius pulls a car with the force of gravity (km/h) */
	private static long kmh(double radius)
	{
		return Math.round(Math.sqrt(GRAVITY * radius) * 3.6);
	}

	/** @return the name of the game's segment with the id */
	private static String segmentName(utils.circuit.GameTrack track, int id)
	{
		for (utils.circuit.GameTrack.Seg segment : track.segs)
		{
			if (segment.id == id)
				return segment.name;
		}
		return String.valueOf(id);
	}

	/** the pairs of segments checkCrossings reported (see pair), so checkTerrainEdges doesn't again */
	private final java.util.Set<String>	crossingPairs	= new java.util.HashSet<String>();
	/** the pairs of segments whose sides checkTerrainEdges reported reaching past each other (see pair), so checkSidesTooNear doesn't again */
	private final java.util.Set<String>	terrainEdgePairs	= new java.util.HashSet<String>();

	/**
	 * Where a side of the terrain's edge crosses itself, as trackgen makes it (CSR's
	 * and Speed Dreams' easymesh): the outer edges of the track's right sides, step by
	 * step around the lap, are one edge, the left sides' the other, leaving out a side
	 * with "no barrier" (trackgen joins its neighbours across it). Two stretches whose
	 * sides reach each other, such as borders widened from both sides to the same
	 * barrier, cross there whatever their heights, and trackgen stops ("EasyMesh
	 * cannot recover the boundary side"). Pairs checkCrossings reported are left out,
	 * and so are crossings of a side folded over past a curve's center (checkSide
	 * reports it, and the crossing is the fold's), and those of two parts of the
	 * track whose roads cross (a crossing: checkCrossings says whether it's a bridge
	 * or the road passing through itself). A track the game can't build (points
	 * that can't be worked out) isn't checked: its segments' messages say why.
	 */
	private void checkTerrainEdges()
	{
		if (trackContext.getGameType() == GameType.TORCS)
			return;
		utils.circuit.GameTrack track;
		java.util.List<utils.circuit.TrackCrossing.Overlap> overlaps;
		try
		{
			track = utils.circuit.GameTrack.build(trackContext);
			// every overlap, whatever the heights: where the roads cross, it's a crossing
			overlaps = track == null ? null : utils.circuit.TrackCrossing.findOverlaps(track, Double.POSITIVE_INFINITY);
		}
		catch (RuntimeException e)
		{
			return;
		}
		if (track == null || track.segs.size() < 3)
			return;
		for (utils.circuit.GameTrack.Seg main : track.segs)
			for (float[] v : main.vertex)
				if (v != null && !(Float.isFinite(v[0]) && Float.isFinite(v[1])))
					return;
		float[] origin = track.gameOrigin();
		java.util.Set<String> reported = new java.util.HashSet<String>(crossingPairs);
		for (utils.circuit.TrackCrossing.Overlap overlap : overlaps)
			if (overlap.roadsOverlap())
				reported.add(pair(overlap.firstSegment, overlap.secondSegment));
		for (int side = 0; side < 2; side++)
		{
			// the segments whose side folds over past the curve's center (side 0 is the right)
			java.util.Set<String> folded = new java.util.HashSet<String>();
			Segment previous = null;
			for (Segment segment : trackContext.getTrackData().getSegments())
			{
				for (GameSides.Problem problem : GameSides.problems(segment, previous, side == 0, trackContext))
					if (problem.folds)
						folded.add(segment.getName());
				previous = segment;
			}
			// the edge's points, in order round the lap, and the segment each line of it is from
			java.util.List<double[]> points = new java.util.ArrayList<double[]>();
			java.util.List<String> owners = new java.util.ArrayList<String>();
			// the step of the track each point is from
			java.util.List<Integer> steps = new java.util.ArrayList<Integer>();
			terrainEdge(track, side, points, owners, steps);
			int n = points.size();
			if (n < 4)
				continue;
			// two sides' outer corners at a segment's end a few millimeters apart: a step
			// in the terrain's edge too small to be meant, which easymesh can fail on
			for (int k = 1; k + 1 < n; k += 2)
			{
				double[] end = points.get(k), start = points.get(k + 1);
				double apart = Math.hypot(start[0] - end[0], start[1] - end[1]);
				String first = owners.get(k), second = owners.get(k + 1);
				// where one segment meets the next, not across a side left out (no barrier)
				if (apart < SIDE_STEP_MIN || apart > SIDE_STEP_MAX || steps.get(k + 1) != steps.get(k) + 1 || first.equals(second))
					continue;
				String which = side == 0 ? "right" : "left";
				report.kind("terrain-edge-step").append("The " + which + " side's outer edge steps " + String.format(java.util.Locale.US, "%.1f mm", apart * 1000)
					+ " where " + first + " ends and " + second + " starts, at trackgen's (" + format(end[0] - origin[0]) + ", " + format(end[1] - origin[1])
					+ "): trackgen can fail to build the terrain there (\"EasyMesh cannot recover the boundary side\"). Make the sides'"
					+ " widths (with their borders) the same there\n", segment(second));
			}
			// line k runs from point k to the next; sorted across x to compare only those whose boxes meet
			Integer[] lines = new Integer[n];
			for (int k = 0; k < n; k++)
				lines[k] = k;
			java.util.Arrays.sort(lines, (a, c) -> Double.compare(Math.min(points.get(a)[0], points.get((a + 1) % n)[0]),
				Math.min(points.get(c)[0], points.get((c + 1) % n)[0])));
			for (int i = 0; i < n; i++)
			{
				int a = lines[i];
				double[] p = points.get(a), q = points.get((a + 1) % n);
				double maxX = Math.max(p[0], q[0]);
				for (int j = i + 1; j < n; j++)
				{
					int c = lines[j];
					double[] r = points.get(c), s = points.get((c + 1) % n);
					if (Math.min(r[0], s[0]) > maxX)
						break;
					// lines next to each other share a point
					if (Math.abs(a - c) <= 1 || Math.abs(a - c) >= n - 1)
						continue;
					if (Math.max(r[1], s[1]) < Math.min(p[1], q[1]) || Math.min(r[1], s[1]) > Math.max(p[1], q[1]))
						continue;
					double[] at = crossing(p, q, r, s);
					if (at == null)
						continue;
					String first = owners.get(a), second = owners.get(c);
					if (first.equals(second) || folded.contains(first) || folded.contains(second) || !reported.add(pair(first, second)))
						continue;
					terrainEdgePairs.add(pair(first, second));
					String which = side == 0 ? "right" : "left";
					report.kind("terrain-edge-crosses").append("The terrain's " + which + " edge crosses itself around (" + format(at[0]) + ", " + format(at[1])
						+ "), trackgen's (" + format(at[0] - origin[0]) + ", " + format(at[1] - origin[1]) + "): " + first + "'s and " + second
						+ "'s " + which + " sides reach past each other, so trackgen can't build the terrain (\"EasyMesh cannot recover the"
						+ " boundary side\"). Narrow one of those sides or its border so they don't meet\n", segment(second));
				}
			}
		}
	}

	/**
	 * The terrain's edge along one hand of the track, as trackgen makes it: the outer
	 * edges of the track's sides, step by step round the lap, leaving out a side with
	 * "no barrier" (trackgen joins its neighbours across it).
	 *
	 * @param side 0 the right, 1 the left
	 * @param points filled with the edge's points, two a step, in the editor's frame
	 * @param owners filled with the segment each point is from
	 * @param steps filled with the step of the track each point is from
	 */
	private static void terrainEdge(utils.circuit.GameTrack track, int side, java.util.List<double[]> points, java.util.List<String> owners,
		java.util.List<Integer> steps)
	{
		for (int index = 0; index < track.segs.size(); index++)
		{
			utils.circuit.GameTrack.Seg main = track.segs.get(index);
			if (main.barrier[side] != null && main.barrier[side].style == utils.circuit.GameTrack.TR_NO_BARRIER)
				continue;
			utils.circuit.GameTrack.Seg outer = main;
			while (outer.side(side) != null)
				outer = outer.side(side);
			float[] start = outer.vertex[side == 0 ? utils.circuit.GameTrack.TR_SR : utils.circuit.GameTrack.TR_SL];
			float[] end = outer.vertex[side == 0 ? utils.circuit.GameTrack.TR_ER : utils.circuit.GameTrack.TR_EL];
			points.add(new double[] { start[0], start[1] });
			owners.add(String.valueOf(main.name));
			points.add(new double[] { end[0], end[1] });
			owners.add(String.valueOf(main.name));
			steps.add(index);
			steps.add(index);
		}
	}

	/** a relief file's line, in trackgen's frame (x and y: AC3D's x and -z) */
	private static final class ReliefLine
	{
		final String		name;
		final int			linenum;
		final double[][]	points;
		final boolean		closed;

		ReliefLine(String name, int linenum, double[][] points, boolean closed)
		{
			this.name = name;
			this.linenum = linenum;
			this.points = points;
			this.closed = closed;
		}

		int sides()
		{
			return closed ? points.length : points.length - 1;
		}

		double[] point(int k)
		{
			return points[k % points.length];
		}
	}

	/**
	 * Where a relief file's line crosses the terrain's edge (the outer edges of the
	 * track's sides, see checkTerrainEdges) or another line, or itself: trackgen keeps
	 * both as sides of its triangles, and two that cross stop it ("EasyMesh cannot
	 * recover the boundary side"). A building's line made before the track changed
	 * (its sides widened by Import features, say) can end up across a side. One
	 * message a line. A track the game can't build isn't checked.
	 *
	 * @param objects the relief file's lines (top-level poly objects with interior or exterior data)
	 */
	private void checkReliefCrossings(String reliefFile, java.util.List<Ac3dObject> objects)
	{
		java.util.List<ReliefLine> reliefs = new java.util.ArrayList<ReliefLine>();
		for (Ac3dObject object : objects)
		{
			java.util.List<double[]> vertices = object.getVertices();
			for (Ac3dSurface surface : object.getSurfaces())
			{
				if (!surface.isOpenLine() && !surface.isClosedLine())
					continue;
				java.util.List<double[]> points = new java.util.ArrayList<double[]>();
				for (Ac3dSurface.Ref ref : surface.getRefs())
					if (ref.index >= 0 && ref.index < vertices.size())
						points.add(new double[] { vertices.get(ref.index)[0], -vertices.get(ref.index)[2] });
				if (points.size() >= 2)
					reliefs.add(new ReliefLine(object.getName(), object.getLinenum(), points.toArray(new double[0][]), surface.isClosedLine()));
			}
		}
		if (reliefs.isEmpty())
			return;
		utils.circuit.GameTrack track;
		try
		{
			track = utils.circuit.GameTrack.build(trackContext);
		}
		catch (RuntimeException e)
		{
			return;
		}
		if (track == null || track.segs.size() < 3)
			return;
		for (utils.circuit.GameTrack.Seg main : track.segs)
			for (float[] v : main.vertex)
				if (v != null && !(Float.isFinite(v[0]) && Float.isFinite(v[1])))
					return;
		float[] origin = track.gameOrigin();
		// every line as sides: the terrain's two edges (in trackgen's frame) and the relief lines
		java.util.List<double[]> from = new java.util.ArrayList<double[]>(), to = new java.util.ArrayList<double[]>();
		// what each side is: -1 - hand for the terrain's edges, else the relief line's index; and where along it
		java.util.List<int[]> whose = new java.util.ArrayList<int[]>();
		java.util.List<String> owner = new java.util.ArrayList<String>();
		for (int side = 0; side < 2; side++)
		{
			java.util.List<double[]> points = new java.util.ArrayList<double[]>();
			java.util.List<String> owners = new java.util.ArrayList<String>();
			terrainEdge(track, side, points, owners, new java.util.ArrayList<Integer>());
			int n = points.size();
			for (int k = 0; n >= 4 && k < n; k++)
			{
				double[] p = points.get(k), q = points.get((k + 1) % n);
				from.add(new double[] { p[0] - origin[0], p[1] - origin[1] });
				to.add(new double[] { q[0] - origin[0], q[1] - origin[1] });
				whose.add(new int[] { -1 - side, k, n });
				owner.add(owners.get(k));
			}
		}
		for (int r = 0; r < reliefs.size(); r++)
		{
			ReliefLine line = reliefs.get(r);
			for (int k = 0; k < line.sides(); k++)
			{
				from.add(line.point(k));
				to.add(line.point(k + 1));
				whose.add(new int[] { r, k, line.points.length });
				owner.add(null);
			}
		}
		int count = from.size();
		Integer[] order = new Integer[count];
		for (int k = 0; k < count; k++)
			order[k] = k;
		java.util.Arrays.sort(order, (a, c) -> Double.compare(Math.min(from.get(a)[0], to.get(a)[0]), Math.min(from.get(c)[0], to.get(c)[0])));
		java.util.Set<Integer> reported = new java.util.HashSet<Integer>();
		for (int i = 0; i < count; i++)
		{
			int a = order[i];
			double[] p = from.get(a), q = to.get(a);
			double maxX = Math.max(p[0], q[0]);
			for (int j = i + 1; j < count; j++)
			{
				int c = order[j];
				double[] u = from.get(c), v = to.get(c);
				if (Math.min(u[0], v[0]) > maxX)
					break;
				int[] wa = whose.get(a), wc = whose.get(c);
				// the terrain's edges are checkTerrainEdges'
				if (wa[0] < 0 && wc[0] < 0)
					continue;
				// a line's sides next to each other share a point
				if (wa[0] == wc[0] && (Math.abs(wa[1] - wc[1]) <= 1 || Math.abs(wa[1] - wc[1]) >= wa[2] - 1))
					continue;
				if (Math.max(u[1], v[1]) < Math.min(p[1], q[1]) || Math.min(u[1], v[1]) > Math.max(p[1], q[1]))
					continue;
				double[] at = crossing(p, q, u, v);
				if (at == null)
					continue;
				// the relief line reported (the first of two lines)
				int[] line = wa[0] >= 0 ? wa : wc, other = line == wa ? wc : wa;
				String edgeOwner = owner.get(line == wa ? c : a);
				if (!reported.add(line[0]))
					continue;
				ReliefLine relief = reliefs.get(line[0]);
				String what = relief.name != null ? "\"" + relief.name + "\"" : "a line";
				String place = "at trackgen's (" + format(at[0]) + ", " + format(at[1]) + ")";
				if (other[0] < 0)
				{
					String which = other[0] == -1 ? "right" : "left";
					report.kind("relief-crosses-edge").append("Terrain Generation relief file " + reliefFile + " line " + relief.linenum + ": " + what + " crosses the terrain's " + which
						+ " edge " + place + ", the outer edge of " + edgeOwner + "'s " + which + " side, so trackgen can't build the terrain (\"EasyMesh cannot recover"
						+ " the boundary side\"). Move the line off the track's side"
						+ (relief.name != null && relief.name.startsWith(utils.circuit.Reliefs.BUILDING_PREFIX)
							? ", or make the elevation map again (Properties > Terrain > Generate), which leaves out the lines of buildings this near the track,"
							: "")
						+ " or narrow the side\n", segment(edgeOwner));
				}
				else
				{
					ReliefLine second = reliefs.get(other[0]);
					reported.add(other[0]);
					report.kind("relief-crosses-itself").append("Terrain Generation relief file " + reliefFile + " line " + relief.linenum + ": " + what
						+ (other[0] == line[0] ? " crosses itself " : " and " + (second.name != null ? "\"" + second.name + "\"" : "the line") + " (line " + second.linenum + ") cross ")
						+ place + ", so trackgen can't build the terrain (\"EasyMesh cannot recover the boundary side\"). Move or remove one of them\n",
						properties("Terrain"));
				}
			}
		}
	}

	/** the smallest and the largest step between two sides' outer corners checkTerrainEdges reports, m */
	private static final double	SIDE_STEP_MIN	= 0.0005;
	private static final double	SIDE_STEP_MAX	= 0.01;

	/** @return where line p-q crosses line r-s (not just touching at an end), or null */
	private static double[] crossing(double[] p, double[] q, double[] r, double[] s)
	{
		double dx = q[0] - p[0], dy = q[1] - p[1], ex = s[0] - r[0], ey = s[1] - r[1];
		double den = dx * ey - dy * ex;
		if (Math.abs(den) < 1e-12)
			return null;
		double t = ((r[0] - p[0]) * ey - (r[1] - p[1]) * ex) / den, u = ((r[0] - p[0]) * dy - (r[1] - p[1]) * dx) / den;
		final double inside = 1e-9;
		if (t <= inside || t >= 1 - inside || u <= inside || u >= 1 - inside)
			return null;
		return new double[] { p[0] + t * dx, p[1] + t * dy };
	}

	/** @return the two segments' names, the same either way round */
	private static String pair(String first, String second)
	{
		return first.compareTo(second) <= 0 ? first + "\n" + second : second + "\n" + first;
	}

	/**
	 * The games build each segment on from the end of the one before and don't
	 * join the last one to the first, so a track whose end isn't where it starts,
	 * in the same direction, overlaps itself or leaves a gap at the start line.
	 * A gap or turn under 1 cm or 0.01 degrees is reported when trackgen's deltas,
	 * from the Delta's dialog when the track hasn't changed since, are over the closure
	 * targets that its Auto closes a track to, or on a big track trackgen's rounding:
	 * the editor's shape can be a few millimeters out from trackgen's, which adds up
	 * the segments in floats.
	 * Without trackgen's deltas it says so, so they can be calculated.
	 */
	private void checkTrackCloses(SegmentVector segments)
	{
		if (segments == null || segments.size() < 2)
			return;
		Segment first = segments.get(0);
		Segment last = segments.get(segments.size() - 1);
		if (last.endTrackCenter == null || first.startTrackCenter == null)
			return;
		double dx = last.endTrackCenter.x - first.startTrackCenter.x;
		double dy = last.endTrackCenter.y - first.startTrackCenter.y;
		double gap = Math.hypot(dx, dy);
		double turn = Math.toDegrees(Math.IEEEremainder(last.endTrackAlpha - first.startTrackAlpha, 2 * Math.PI));
		// a segment with no shape, like a curve with radius 0, leaves no end to measure from
		if (!Double.isFinite(gap) || !Double.isFinite(turn))
		{
			report.kind("closure-unknown").append("Can't tell whether the track closes: where segment " + last.getName()
				+ " ends can't be calculated. Fix the segments reported first.\n", segment(last));
			return;
		}
		if (gap < 0.01 && Math.abs(turn) < 0.01)
		{
			Closure closure = Closure.last(trackContext);
			if (closure == null)
			{
				report.kind("closure-not-checked").append("Closure hasn't been checked against trackgen's targets. Double-click to run Calc in the Delta dialog.\n",
					Subject.calculateClosure());
				return;
			}
			java.util.List<String> off = new java.util.ArrayList<String>();
			// within trackgen's rounding on a big track is as close as it gets
			if (Math.abs(closure.dX) > Closure.allowed(Closure.TARGET_DX, closure.size))
				off.add("Delta X " + Closure.plain(closure.dX) + " (target \u00b1" + Closure.plain(Closure.TARGET_DX) + " m)");
			if (Math.abs(closure.dY) > Closure.allowed(Closure.TARGET_DY, closure.size))
				off.add("Delta Y " + Closure.plain(closure.dY) + " (target \u00b1" + Closure.plain(Closure.TARGET_DY) + " m)");
			if (Math.abs(closure.dZ) > Closure.TARGET_DZ)
				off.add("Delta Z " + Closure.plain(closure.dZ) + " (target \u00b1" + Closure.plain(Closure.TARGET_DZ) + " m)");
			if (Math.abs(closure.angle) > Closure.TARGET_ANGLE)
				off.add("Delta Ang " + Closure.plain(closure.angle) + " (target \u00b1" + Closure.plain(Closure.TARGET_ANGLE) + " degrees)");
			if (off.isEmpty())
				return;
			report.kind("closure-not-exact").append("The track doesn't close exactly (trackgen's " + String.join(", ", off)
				+ "). Auto in the Delta dialog will close it.\n", Subject.lastClosure());
			return;
		}

		// how far the end is ahead of the start, along the start's direction, and to its left
		double along = dx * Math.cos(first.startTrackAlpha) + dy * Math.sin(first.startTrackAlpha);
		double across = -dx * Math.sin(first.startTrackAlpha) + dy * Math.cos(first.startTrackAlpha);
		String message = "Track doesn't close: segment " + last.getName() + " ends " + String.format("%.2f", gap)
			+ " m from the start of segment " + first.getName();
		if (gap >= 0.01)
		{
			String ahead = Math.abs(along) >= 0.005 ? String.format("%.2f m %s", Math.abs(along), along >= 0 ? "ahead" : "behind") : null;
			String side = Math.abs(across) >= 0.005 ? String.format("%.2f m to the %s", Math.abs(across), across >= 0 ? "left" : "right") : null;
			message += " (" + (ahead == null ? side : side == null ? ahead : ahead + ", " + side) + ")";
		}
		if (Math.abs(turn) >= 0.01)
			message += String.format(", heading %.2f degrees to the %s of it", Math.abs(turn), turn >= 0 ? "left" : "right");
		report.kind("closure-gap").append(message + "\n", segment(last));
	}

	/**
	 * The Main Track's border and barrier, which the segments start from. Every game and
	 * track version makes a border style other than plan and curb a wall, and a barrier
	 * style other than fence a wall (Speed Dreams' version 4 and 5 loaders also have
	 * fence1 and fence2), "no barrier" too: only a segment can have no barrier.
	 */
	private void checkMainTrackSide(SegmentSide main, String name)
	{
		String prefix = "Main Track " + name;
		boolean version3 = trackData.getHeader().getVersion() == 3;

		// border (plan when it isn't set)
		String borderStyle = main.getBorderStyle();
		if (hasText(borderStyle) && !borderStyle.equals("plan") && !borderStyle.equals("curb") && !borderStyle.equals("wall"))
		{
			report.kind("border-style-invalid").append(prefix + " border style \"" + borderStyle + "\" isn't valid, so the game treats it as a wall\n");
		}
		if (trackContext.getGameType().planBorderResetsHeight() && (!hasText(borderStyle) || borderStyle.equals("plan")) &&
			!Double.isNaN(main.getBorderHeight()) && main.getBorderHeight() != 0)
		{
			report.kind("border-plan-height").append(prefix + " border style is plan, but a height of " + main.getBorderHeight() + " is set. The game ignores it and uses 0. Set the border style to curb or wall, or remove the height.\n");
		}

		// barrier (fence when it isn't set)
		String barrierStyle = main.getBarrierStyle();
		boolean fence1Fence2 = !version3 && trackContext.getGameType().hasFence1Fence2();
		boolean fence = !hasText(barrierStyle) || barrierStyle.equals("fence") ||
			(fence1Fence2 && (barrierStyle.equals("fence1") || barrierStyle.equals("fence2")));
		if (!fence && !barrierStyle.equals("wall"))
		{
			report.kind("barrier-style-invalid").append(prefix + " barrier style \"" + barrierStyle + "\" isn't " + (fence1Fence2 ? "fence, fence1, fence2" : "fence") +
				" or wall" + (version3 ? " in a version 3 track" : "") + ", so the game treats it as a wall" +
				(barrierStyle.equals("no barrier") ? " (only a segment can have no barrier)" : "") + "\n");
		}
		// widths less than 0
		for (GameSides.Problem problem : GameSides.negativeWidths(main, fence ? "fence" : "wall"))
			report.kind("width-negative").append(prefix + " " + problem.text + ".\n");
		if (fence && !Double.isNaN(main.getBarrierWidth()) && main.getBarrierWidth() != 0)
		{
			report.kind("barrier-fence-width").append(prefix + " barrier style is " + (hasText(barrierStyle) ? barrierStyle : "fence") + ", but a width of " + main.getBarrierWidth() + " is set. The game ignores it and uses 0. Set the barrier style to wall, or remove the width.\n");
		}
	}

	/** The side's values the game ignores or reads differently (GameSides.problems: the segment dialog shows them too) */
	private void checkSide(Segment segment, Segment previousSegment, SegmentSide side, String name, boolean right)
	{
		String prefix = "Segment " + segment.getName() + " " + name;
		for (GameSides.Problem problem : GameSides.problems(segment, previousSegment, right, trackContext))
		{
			report.kind(problem.kind).append(prefix + " " + sentences(problem.text) + "\n");
			if (problem.folds)
				foldedSegments.add(segment.getName());
		}
		if (trackContext.getVariableBorderWidth())
			checkStrips(segment, side, prefix, right);
	}

	/**
	 * CSR, experimental: a side's strips (SideStrip), laid out from its inner edge:
	 * each needs a surface, and widths unless it's the last (which then reaches the
	 * outer edge); distances and widths can't be negative; a strip with distances
	 * can't start inside the strip before it; and they have to fit in the side, as the
	 * editor cuts them off at its outer edge. With the side's barrier locked, the last
	 * strip should reach the barrier (the fitters and the segment editor end them with
	 * one without widths), or the side's own surface shows between it and the barrier.
	 */
	private void checkStrips(Segment segment, SegmentSide side, String prefix, boolean right)
	{
		java.util.List<utils.circuit.SideStrip> strips = side.getStrips();
		if (strips.isEmpty())
			return;
		Subject where = segment(segment, right ? "Right" : "Left");
		for (int k = 0; k < strips.size(); k++)
		{
			utils.circuit.SideStrip strip = strips.get(k);
			String which = prefix + " strip " + (k + 1);
			if (!strip.hasWidth() && k < strips.size() - 1)
				report.kind("strip-no-width").append(which + " has no width. Only the last strip can go without one (it then reaches the side's outer edge),"
					+ " so the strips after it are squeezed out. Give it a start width, an end width or both.\n", where);
			else if (strip.hasWidth() && (strip.getStartWidth() < 0 || strip.getEndWidth() < 0))
				report.kind("strip-width-negative").append(which + " has a negative width (" + number(strip.getStartWidth()) + " m to " + number(strip.getEndWidth())
					+ " m). A strip is a slice across the side, so a width can't be less than 0.\n", where);
			if (strip.hasDistance() && (strip.getStartDistance() < 0 || strip.getEndDistance() < 0))
				report.kind("strip-distance-negative").append(which + " has a negative distance (" + number(strip.getStartDistance()) + " m to " + number(strip.getEndDistance())
					+ " m). Distances are measured out from the side's inner edge, so they can't be less than 0.\n", where);
			if (strip.getSurface() == null)
				report.kind("strip-no-surface").append(which + " has no surface. Give it one, or remove the strip.\n", where);
		}
		// where they'd be at the segment's ends, not cut off
		double[] widths = segment.sideWidthsAtEnds(right);
		final double slack = 0.01;
		for (int end = 0; end < 2; end++)
		{
			double t = end, w = widths == null ? Double.POSITIVE_INFINITY : widths[end], after = 0;
			String at = end == 0 ? "start" : "end";
			for (int k = 0; k < strips.size(); k++)
			{
				utils.circuit.SideStrip strip = strips.get(k);
				String which = prefix + " strip " + (k + 1);
				double in = strip.hasDistance() ? strip.distanceAt(t) : after;
				if (k > 0 && strip.hasDistance() && in < after - slack)
					report.kind("strip-overlaps").append(which + " starts " + number(in) + " m out at the segment's " + at + ", inside strip " + k + ", which ends "
						+ number(after) + " m out. It's cut off where strip " + k + " ends. Move it out or narrow strip " + k + ".\n", where);
				in = Math.max(in, after);
				double out = strip.hasWidth() ? in + Math.max(0, strip.widthAt(t)) : Math.max(in, w);
				if (in > w + slack)
					report.kind("strip-past-edge").append(which + " starts " + number(in) + " m out at the segment's " + at + ", past the side's outer edge ("
						+ number(w) + " m), so it isn't there. Move it in or make the side wider.\n", where);
				else if (out > w + slack)
					report.kind("strip-cut-off").append(which + " reaches " + number(out) + " m out at the segment's " + at + ", past the side's outer edge ("
						+ number(w) + " m), and is cut off there. Make it narrower or the side wider.\n", where);
				after = out;
			}
			if (widths != null && side.isBarrierLocked() && after < w - slack && strips.get(strips.size() - 1).hasWidth())
				report.kind("strips-short").append(prefix + "'s strips end " + number(after) + " m out at the segment's " + at + ", short of the side's outer edge ("
					+ number(w) + " m), so its own surface shows between them and the barrier. End them with a strip without widths, which reaches the outer edge.\n", where);
		}
	}

	/** @return v to 2 decimals, without trailing zeros */
	private static String number(double v)
	{
		return new java.math.BigDecimal(v).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
	}

	/**
	 * Every segment, surface, object, camera, track light, sector, environment map,
	 * object map and graphic object is a section named after it. The games' parameter
	 * parser stops at a second section with the same name, so the whole track file
	 * fails to load, and it reads a / in a name as a section inside another one, so
	 * that item is lost. The editor's panels allow neither, but a track read from a
	 * file can have them, and saving writes them out again. Checked on the document
	 * saving makes, so only what is saved for this game counts.
	 */
	private void checkSectionNames()
	{
		org.jdom2.Document document;
		try
		{
			document = new plugin.torcs.XmlWriter(trackContext).getDocument("");
		}
		catch (Exception e)
		{
			e.printStackTrace();
			return;
		}
		Map<String, Integer> counts = new java.util.LinkedHashMap<String, Integer>();
		java.util.List<String[]> slashes = new java.util.ArrayList<String[]>();
		countSections(document.getRootElement(), "", counts, slashes);

		// a section inside a duplicated one is reported with it
		Set<String> duplicated = new HashSet<String>();
		for (Map.Entry<String, Integer> entry : counts.entrySet())
		{
			String path = entry.getKey();
			if (entry.getValue() < 2 || insideAny(path, duplicated))
				continue;
			duplicated.add(path);
			int slash = path.lastIndexOf('/');
			String parent = slash < 0 ? "" : path.substring(0, slash);
			String name = path.substring(slash + 1);
			// a name with a / is in one of the lists all the same: "Cameras/a/b" is camera a/b
			for (String list : LISTS)
			{
				if (parent.startsWith(list + "/"))
				{
					name = path.substring(list.length() + 1);
					parent = list;
					break;
				}
			}
			String[] kind = sectionKind(parent);
			report.kind("section-twice").append(kind[0] + " name \"" + name + "\" is used " + entry.getValue()
				+ " times. The game can't load a track file that has two sections with the same name (" + path
				+ "). Rename all but one.\n", sectionTarget(parent, name));
		}
		for (String[] slash : slashes)
		{
			String[] kind = sectionKind(slash[0]);
			report.kind("section-slash").append(kind[0] + " name \"" + slash[1] + "\" contains a slash (/). The game reads it as a section nested inside "
				+ "another, so the " + kind[1] + " is lost.\n", sectionTarget(slash[0], slash[1]));
		}
	}

	/**
	 * CSR, experimental: a track read with sides' strips (SideStrip) and the
	 * experimental preference off keeps them, but the editor neither draws, checks
	 * nor saves them.
	 */
	private void reportHiddenStrips()
	{
		Segment first = null;
		int count = 0;
		for (Segment segment : trackData.getSegments())
			if (segment.getLeft().hasStrips() || segment.getRight().hasStrips())
			{
				if (first == null)
					first = segment;
				count++;
			}
		if (first == null)
			return;
		report.kind("strips-hidden").append((count == 1 ? "Segment " + first.getName() + "'s side has" : count + " segments' sides have, from " + first.getName() + ",")
			+ " strips with surfaces of their own, which the editor draws, checks and saves only with "
			+ "\"CSR: variable-width track and borders (experimental)\" on in Preferences. Saving without it drops them.\n", segment(first));
	}

	/**
	 * CSR's version 4 loader reads a segment's border "start width" and "end width"
	 * (when it has no "width"), and "start height" and "end height" (when it has no
	 * "height"). The editor uses them only with its experimental preference on;
	 * without it, it draws and checks the track with one width and one height.
	 */
	private void checkVariableBorders()
	{
		if (!trackContext.getCarsSportsRacing() || trackData.getHeader().getVersion() != 4 || trackContext.getVariableBorderWidth())
			return;
		Segment first = null;
		int count = 0;
		for (int i = 0; i < trackData.getSegments().size(); i++)
		{
			Segment segment = trackData.getSegments().get(i);
			for (SegmentSide side : new SegmentSide[] { segment.getLeft(), segment.getRight() })
			{
				if ((Double.isNaN(side.getBorderWidth()) && (!Double.isNaN(side.getBorderStartWidth()) || !Double.isNaN(side.getBorderEndWidth())))
					|| (Double.isNaN(side.getBorderHeight()) && (!Double.isNaN(side.getBorderStartHeight()) || !Double.isNaN(side.getBorderEndHeight()))))
				{
					if (first == null)
						first = segment;
					count++;
					break;
				}
			}
		}
		reportHiddenStrips();
		if (first == null)
			return;
		report.kind("borders-hidden").append((count == 1 ? "Segment " + first.getName() + "'s border has" : count + " segments' borders have, from " + first.getName() + ",")
			+ " a start or end width or height, which CSR uses, but the editor draws and checks the track with one width and one height for each border. "
			+ "Turn on \"CSR: variable-width track and borders (experimental)\" in Preferences to edit and see them.\n", segment(first));
	}

	/**
	 * A segment's "width start left", "width start right", "width end left" and
	 * "width end right" (the main track's half widths, from an import) are for
	 * CSR's version 4 track, with the editor's experimental preference on
	 * (TrackContext.getVariableTrackWidth); without it the track is built with the
	 * Main Track width all round.
	 */
	private void checkVariableTrackWidth()
	{
		if (trackContext.getVariableTrackWidth() || !trackData.hasVariableWidth())
			return;
		Segment first = null;
		int count = 0;
		for (int i = 0; i < trackData.getSegments().size(); i++)
		{
			Segment segment = trackData.getSegments().get(i);
			if (segment.hasMainWidths())
			{
				if (first == null)
					first = segment;
				count++;
			}
		}
		String what = (count == 1 ? "Segment " + first.getName() + " sets" : count + " segments, from " + first.getName() + ", set")
			+ " the track's half widths (width start left, width start right, width end left, width end right), but the editor "
			+ "draws and checks the track with the Main Track width all round. ";
		if (trackContext.getCarsSportsRacing() && trackData.getHeader().getVersion() == 4)
			what += "Turn on \"CSR: variable-width track and borders (experimental)\" in Preferences to see the track with them.";
		else
			what += "Only CSR's version 4 track, with the experimental preference on, is built with them"
				+ (trackContext.getCarsSportsRacing() ? " (this track is version " + trackData.getHeader().getVersion() + ")." : ".");
		report.kind("track-width-hidden").append(what + "\n", segment(first));
	}

	/**
	 * Variable track width: where one segment meets the next, each half of the road
	 * should be as wide at the next one's start as at this one's end. A "width start
	 * left" or "width start right" that isn't the previous segment's end leaves a step
	 * in the road's edge; so does the last segment's end against the first segment's
	 * start, at the start line (the track is a loop, as for the borders). Reported
	 * only when the track is built with the half widths (TrackContext.getVariableTrackWidth):
	 * otherwise the road has the Main Track width all round, so there's no step, and
	 * checkVariableTrackWidth reports that the half widths aren't used.
	 */
	private void checkWidthJumps()
	{
		if (!trackContext.getVariableTrackWidth() || !trackData.hasVariableWidth())
			return;
		SegmentVector segments = trackData.getSegments();
		int count = segments.size();
		if (count < 2)
			return;
		double[][] halves = new double[count][];
		for (int i = 0; i < count; i++)
			halves[i] = segments.get(i).getValidMainWidths(trackData);
		for (int i = 0; i < count; i++)
		{
			Segment segment = segments.get(i);
			int p = (i + count - 1) % count;
			Segment previous = segments.get(p);
			List<String> jumps = new ArrayList<String>();
			List<String> keys = new ArrayList<String>();
			// whether the segment sets the start it jumps to: else it is the first one's,
			// half the Main Track width
			boolean set = false;
			for (int j = 0; j < 2; j++)
			{
				double end = halves[p][2 + j], start = halves[i][j];
				if (Math.abs(start - end) > WIDTH_JUMP_TOLERANCE)
				{
					String side = j == 0 ? "left" : "right";
					jumps.add(side + " half width jumps from " + metres(end) + " to " + metres(start));
					keys.add("\"width start " + side + "\"");
					set |= !Double.isNaN(j == 0 ? segment.getWidthStartLeft() : segment.getWidthStartRight());
				}
			}
			if (jumps.isEmpty())
				continue;
			String key = String.join(" and ", keys), them = keys.size() == 2 ? "them" : "it";
			// (the first segment's start doesn't carry on from the last's end: unset, it is
			// half the Main Track width)
			String advice = i > 0 ? "Leave its " + key + " unset to carry on from " + previous.getName() + "'s end, or set " + them + " to match."
				: (set ? "Set " : "Its start is half the Main Track width, as " + key + (keys.size() == 2 ? " aren't" : " isn't") + " set: set ")
					+ them + " to " + previous.getName() + "'s end, or end " + previous.getName() + " as wide.";
			report.kind("width-jump").append("Segment " + segment.getName() + ": the track's " + String.join(" and ", jumps)
				+ (i == 0 ? " at the start line, from the last segment " + previous.getName() + "'s end"
					: " where it starts, from " + previous.getName() + "'s end")
				+ ", so the road's edge has a step. " + advice + "\n", segment(segment));
		}
	}

	/**
	 * Where two steps of the track meet, the borders and sides on each hand of the one
	 * ending and of the one starting should have the same heights across: each is a
	 * flat strip from its inner edge to its outer one, and where one's inner edge is
	 * further out than the other's (a run-off ending square beside a curb, say) or
	 * their heights differ, the two don't meet but at their ends, and the sky shows
	 * through the crack between them, as wide as they are apart in height. A side
	 * wider on one side of the joint than on the other meets the narrower one only
	 * where both tilt the same. Reported for each segment where the widest is more
	 * than SIDE_CRACK, once per hand; with the experimental preference (CSR), more
	 * than SIDE_CRACK_EXPERIMENTAL, as its sides' heights are set to meet (the
	 * features import gives the two sides on each hand one slope where they meet).
	 */
	private void checkSideCracks()
	{
		utils.circuit.GameTrack track;
		try
		{
			track = utils.circuit.GameTrack.build(trackContext);
		}
		catch (RuntimeException e)
		{
			return;
		}
		if (track == null || track.segs.size() < 2)
			return;
		int n = track.segs.size();
		double limit = trackContext.getVariableBorderWidth() ? SIDE_CRACK_EXPERIMENTAL : SIDE_CRACK;
		for (int side = 0; side < 2; side++)
		{
			// the widest crack where each segment starts (from the step before), how far out
			// it is, and whether the side is wider on one side of the joint (1) or not (0)
			java.util.Map<String, double[]> worst = new java.util.LinkedHashMap<String, double[]>();
			java.util.Map<String, String> before = new java.util.HashMap<String, String>();
			for (int i = 0; i < n; i++)
			{
				utils.circuit.GameTrack.Seg a = track.segs.get((i + n - 1) % n), b = track.segs.get(i);
				if (i == 0 && !trackClosesForCracks(a, b, side))
					continue;
				double[][] ending = crossSection(a, side, true), starting = crossSection(b, side, false);
				if (ending == null || starting == null)
					continue;
				// (the road's edge where they meet: a step there, across or up, is another
				// check's, the road's own; the borders and sides then step with it)
				if (Math.hypot(ending[0][0] - starting[0][0], ending[0][1] - starting[0][1]) > 0.01
					|| Math.abs(ending[0][2] - starting[0][2]) > SIDE_CRACK)
					continue;
				double[] crack = crack(ending, starting);
				if (crack == null || crack[0] <= limit)
					continue;
				boolean wider = Math.abs(ending[ending.length - 1][0] - starting[starting.length - 1][0]) > 0.01;
				crack = new double[] { crack[0], crack[1], wider ? 1 : 0 };
				double[] was = worst.get(b.name);
				if (was == null || crack[0] > was[0])
				{
					worst.put(b.name, crack);
					before.put(b.name, a.name);
				}
			}
			String hand = side == 0 ? "right" : "left";
			for (java.util.Map.Entry<String, double[]> e : worst.entrySet())
			{
				Segment segment = trackData.getSegments().getSegmentFromName(e.getKey());
				String from = before.get(e.getKey());
				boolean within = from != null && from.equals(e.getKey());
				double apart = e.getValue()[0];
				report.kind("crack").append("Segment " + e.getKey() + ": on the " + hand + ", the border and side " + (within ? "of one step and the next" : "where it starts and where " + from + " ends")
					+ " don't meet: they're " + (apart < 0.01 ? String.format(java.util.Locale.US, "%.0f mm", apart * 1000) : String.format(java.util.Locale.US, "%.0f cm", apart * 100))
					+ " apart in height " + metres(e.getValue()[1]) + " out from the road's edge, and the sky shows through the crack between them. "
					+ "Their inner edges should be as far out and as high where they meet (a border tapering to the one beside it, as the import's grass taper does), or their heights the same across"
					+ (e.getValue()[2] > 0 ? ": the side is wider on one side of the joint, so the two should tilt as one there, the narrower one's outer corner as high as the wider one's edge across from it (the features import gives them one slope where they meet)" : "")
					+ ".\n", segment(segment, side == 0 ? "Right" : "Left"));
			}
		}
	}

	/**
	 * Where a hairpin's zipper has the sides of its two legs meet (Import features,
	 * CSR, experimental), segments far apart along the track share their sides' outer
	 * corners, and each builds its corners from its own road edge: on a hill the two
	 * legs' are metres apart in height, and the game builds a wall between them (the
	 * sky showing through from the other side). The side heights give them one height
	 * (BarrierSides.levelSharedCorners). Reported for each segment where a corner of
	 * its side's is at another segment's (not the one before or after) more than
	 * SEAM_STEP apart in height, or where the corners at its ends are within SEAM_NEAR
	 * of another's (a zipper's nose, its lines meeting not quite at one place) and
	 * further apart in height than across (steeper than 45 degrees, and more than
	 * SEAM_NEAR_STEP): the worst once per hand.
	 */
	private void checkSeamSteps()
	{
		utils.circuit.GameTrack track;
		try
		{
			track = utils.circuit.GameTrack.build(trackContext);
		}
		catch (RuntimeException e)
		{
			return;
		}
		if (track == null || track.segs.size() < 3)
			return;
		int n = track.segs.size();
		for (int side = 0; side < 2; side++)
		{
			// the outermost side's outer corners of each step: x, y, z, step, at a segment's end
			List<double[]> corners = new ArrayList<double[]>();
			java.util.Map<Long, List<Integer>> grid = new java.util.HashMap<Long, List<Integer>>();
			for (int i = 0; i < n; i++)
			{
				utils.circuit.GameTrack.Seg m = track.segs.get(i), o = m;
				while (o.side(side) != null)
					o = o.side(side);
				if (o == m)
					continue;
				String name = String.valueOf(m.name);
				boolean first = !name.equals(String.valueOf(track.segs.get((i + n - 1) % n).name)),
					last = !name.equals(String.valueOf(track.segs.get((i + 1) % n).name));
				float[][] ends = { o.vertex[side == 0 ? utils.circuit.GameTrack.TR_SR : utils.circuit.GameTrack.TR_SL],
					o.vertex[side == 0 ? utils.circuit.GameTrack.TR_ER : utils.circuit.GameTrack.TR_EL] };
				for (int e = 0; e < 2; e++)
				{
					float[] v = ends[e];
					if (!Float.isFinite(v[0]) || !Float.isFinite(v[1]) || !Float.isFinite(v[2]))
						continue;
					int index = corners.size();
					corners.add(new double[] { v[0], v[1], v[2], i, (e == 0 ? first : last) ? 1 : 0 });
					long key = (((long) Math.floor(v[0] / SEAM_NEAR)) << 32) ^ (((long) Math.floor(v[1] / SEAM_NEAR)) & 0xffffffffL);
					List<Integer> list = grid.get(key);
					if (list == null)
						grid.put(key, list = new ArrayList<Integer>());
					list.add(index);
				}
			}
			// the worst step for each segment: its height, how far apart, where, and the other segment
			java.util.Map<String, Object[]> worst = new java.util.LinkedHashMap<String, Object[]>();
			for (int a = 0; a < corners.size(); a++)
			{
				double[] p = corners.get(a);
				long gx = (long) Math.floor(p[0] / SEAM_NEAR), gy = (long) Math.floor(p[1] / SEAM_NEAR);
				for (long dx = -1; dx <= 1; dx++)
					for (long dy = -1; dy <= 1; dy++)
					{
						List<Integer> near = grid.get(((gx + dx) << 32) ^ ((gy + dy) & 0xffffffffL));
						if (near == null)
							continue;
						for (int b : near)
						{
							if (b <= a)
								continue;
							double[] q = corners.get(b);
							String na = String.valueOf(track.segs.get((int) p[3]).name), nb = String.valueOf(track.segs.get((int) q[3]).name);
							int apart = (int) Math.abs(p[3] - q[3]);
							apart = Math.min(apart, n - apart);
							if (apart <= 1 || na.equals(nb))
								continue;
							double d = Math.hypot(p[0] - q[0], p[1] - q[1]), dz = Math.abs(p[2] - q[2]);
							boolean shared = d <= 0.01 && dz > SEAM_STEP;
							boolean nose = d > 0.01 && d <= SEAM_NEAR && p[4] == 1 && q[4] == 1 && dz > Math.max(SEAM_NEAR_STEP, d);
							if (!shared && !nose)
								continue;
							// (reported for the segment first round the lap)
							String at = p[3] <= q[3] ? na : nb, other = p[3] <= q[3] ? nb : na;
							Object[] was = worst.get(at);
							if (was == null || dz > (Double) was[0])
								worst.put(at, new Object[] { dz, d, p[0], p[1], other });
						}
					}
			}
			String hand = side == 0 ? "right" : "left";
			for (java.util.Map.Entry<String, Object[]> e : worst.entrySet())
			{
				Object[] w = e.getValue();
				double dz = (Double) w[0], d = (Double) w[1];
				Segment segment = trackData.getSegments().getSegmentFromName(e.getKey());
				report.kind(d <= 0.01 ? "seam-step" : "nose-step").append("Segment " + e.getKey() + ": on the " + hand + ", its side's outer corner " + (d <= 0.01 ? "is " + w[4] + "'s too" : "is " + metres(d) + " from " + w[4] + "'s")
					+ String.format(java.util.Locale.US, " (at %.1f, %.1f)", Math.round((Double) w[2] * 10) / 10.0 + 0.0, Math.round((Double) w[3] * 10) / 10.0 + 0.0) + ", but " + String.format(java.util.Locale.US, "%.2f m", dz)
					+ " apart in height: where a hairpin's zipper has its two legs' sides meet, each builds its corners from its own road's edge, so the game builds "
					+ (d <= 0.01 ? "a wall between them, and the sky shows through it from the other side" : "a step between them")
					+ ". Applying Import features again gives such corners one height (CSR's side heights, experimental).\n", segment(segment, side == 0 ? "Right" : "Left"));
			}
		}
	}

	/**
	 * Where two segments' sides overlap (a hairpin's zipper whose two legs' sides cross
	 * at its nose), one's outer edge runs over or under the other's surface, and the
	 * game shows it as a step when their heights differ there. Reported for each
	 * segment whose outermost side's outer edge is more than OVERLAP_STEP above or
	 * below another segment's side (not the one before or after) it's over, and less
	 * than OVERLAP_APART (more is another part of the track, over or under, as checkCrossings has it): the worst
	 * once per hand.
	 */
	private void checkSideOverlaps()
	{
		utils.circuit.GameTrack track;
		try
		{
			track = utils.circuit.GameTrack.build(trackContext);
		}
		catch (RuntimeException e)
		{
			return;
		}
		if (track == null || track.segs.size() < 3)
			return;
		int n = track.segs.size();
		// every side's two triangles, as the game builds them, by grid cell
		List<double[][]> triangles = new ArrayList<double[][]>();
		List<Integer> owners = new ArrayList<Integer>();
		java.util.Map<Long, List<Integer>> grid = new java.util.HashMap<Long, List<Integer>>();
		// the outermost sides' outer edges: from, to, step, hand
		List<Object[]> edges = new ArrayList<Object[]>();
		for (int i = 0; i < n; i++)
		{
			utils.circuit.GameTrack.Seg m = track.segs.get(i);
			for (int hand = 0; hand < 2; hand++)
				for (utils.circuit.GameTrack.Seg x = m.side(hand); x != null; x = x.side(hand))
				{
					double[][] q = new double[4][];
					boolean finite = true;
					for (int k = 0; k < 4; k++)
					{
						float[] v = x.vertex[k];
						finite &= Float.isFinite(v[0]) && Float.isFinite(v[1]) && Float.isFinite(v[2]);
						q[k] = new double[] { v[0], v[1], v[2] };
					}
					if (!finite)
						continue;
					for (double[][] t : new double[][][] { { q[0], q[1], q[2] }, { q[1], q[3], q[2] } })
					{
						double x0 = Math.min(t[0][0], Math.min(t[1][0], t[2][0])), x1 = Math.max(t[0][0], Math.max(t[1][0], t[2][0]));
						double y0 = Math.min(t[0][1], Math.min(t[1][1], t[2][1])), y1 = Math.max(t[0][1], Math.max(t[1][1], t[2][1]));
						if (x1 - x0 > 200 || y1 - y0 > 200)
							continue;
						int id = triangles.size();
						triangles.add(t);
						owners.add(i);
						for (long gx = (long) Math.floor(x0 / OVERLAP_CELL); gx <= (long) Math.floor(x1 / OVERLAP_CELL); gx++)
							for (long gy = (long) Math.floor(y0 / OVERLAP_CELL); gy <= (long) Math.floor(y1 / OVERLAP_CELL); gy++)
							{
								long key = (gx << 32) ^ (gy & 0xffffffffL);
								List<Integer> list = grid.get(key);
								if (list == null)
									grid.put(key, list = new ArrayList<Integer>());
								list.add(id);
							}
					}
					if (x.side(hand) == null)
						edges.add(new Object[] { q[hand == 0 ? utils.circuit.GameTrack.TR_SR : utils.circuit.GameTrack.TR_SL],
							q[hand == 0 ? utils.circuit.GameTrack.TR_ER : utils.circuit.GameTrack.TR_EL], i, hand });
				}
		}
		// the worst for each segment and hand: how far apart, where, the other segment
		java.util.Map<String, Object[]> worst = new java.util.LinkedHashMap<String, Object[]>();
		for (Object[] e : edges)
		{
			double[] a = (double[]) e[0], b = (double[]) e[1];
			int i = (Integer) e[2], hand = (Integer) e[3];
			double length = Math.hypot(b[0] - a[0], b[1] - a[1]);
			int samples = Math.max(1, (int) Math.ceil(length / OVERLAP_SPACING));
			for (int j = 0; j <= samples; j++)
			{
				double f = (double) j / samples;
				double x = a[0] + (b[0] - a[0]) * f, y = a[1] + (b[1] - a[1]) * f, z = a[2] + (b[2] - a[2]) * f;
				List<Integer> near = grid.get((((long) Math.floor(x / OVERLAP_CELL)) << 32) ^ (((long) Math.floor(y / OVERLAP_CELL)) & 0xffffffffL));
				if (near == null)
					continue;
				for (int id : near)
				{
					int o = owners.get(id), apart = Math.abs(o - i);
					apart = Math.min(apart, n - apart);
					if (apart <= 1)
						continue;
					double h = heightInside(triangles.get(id), x, y);
					if (Double.isNaN(h))
						continue;
					double dz = z - h;
					if (Math.abs(dz) <= OVERLAP_STEP || Math.abs(dz) >= OVERLAP_APART)
						continue;
					String key = track.segs.get(i).name + "\t" + hand;
					Object[] was = worst.get(key);
					if (was == null || Math.abs(dz) > Math.abs((Double) was[0]))
						worst.put(key, new Object[] { dz, x, y, track.segs.get(o).name });
				}
			}
		}
		for (java.util.Map.Entry<String, Object[]> e : worst.entrySet())
		{
			String[] key = e.getKey().split("\t");
			Object[] w = e.getValue();
			double dz = (Double) w[0];
			boolean right = key[1].equals("0");
			Segment segment = trackData.getSegments().getSegmentFromName(key[0]);
			report.kind("side-overlap").append("Segment " + key[0] + ": on the " + (right ? "right" : "left") + ", its side's outer edge runs " + String.format(java.util.Locale.US, "%.2f m", Math.abs(dz))
				+ (dz > 0 ? " above " : " below ") + w[3] + "'s side, which it overlaps"
				+ String.format(java.util.Locale.US, " (at %.1f, %.1f)", Math.round((Double) w[1] * 10) / 10.0 + 0.0, Math.round((Double) w[2] * 10) / 10.0 + 0.0)
				+ ", so the game shows a step across that side: a hairpin's zipper overlapping its two legs' sides at its nose. The two sides shouldn't overlap.\n",
				segment(segment, right ? "Right" : "Left"));
		}
	}

	// ========= checks for geometry that an import or an edit gets wrong: regressions

	/** the game's track as it builds it, for the checks below that measure it (gameTrack): built once a check */
	private utils.circuit.GameTrack	builtTrack;
	/** whether builtTrack has been built this check */
	private boolean					trackBuilt;
	/** the ground's heights at the barriers as the last Import features with side heights had them, for the checks below (keptGround) */
	private utils.circuit.BarrierSides.Ground	keptGround;
	/** whether keptGround has been read this check */
	private boolean					keptGroundRead;

	/** @return the game's track as it builds it (GameTrack.build), once a check; null when it can't be built */
	private utils.circuit.GameTrack gameTrack()
	{
		if (!trackBuilt)
		{
			trackBuilt = true;
			try
			{
				builtTrack = utils.circuit.GameTrack.build(trackContext);
			}
			catch (RuntimeException e)
			{
				builtTrack = null;
			}
		}
		return builtTrack;
	}

	/**
	 * The ground's heights at the barriers as the last Import features with side
	 * heights had them (FeaturesImport.keptGround), read once a check.
	 *
	 * @return the ground's height at a place; null when there are none
	 */
	private utils.circuit.BarrierSides.Ground keptGround()
	{
		if (!keptGroundRead)
		{
			keptGroundRead = true;
			try
			{
				keptGround = utils.geo.FeaturesImport.keptGround(trackContext);
			}
			catch (RuntimeException e)
			{
				keptGround = null;
			}
		}
		return keptGround;
	}

	/** a segment shorter than this is a split or a join gone wrong (a cut a few centimetres from a segment end), m */
	static final double	SHORT_SEGMENT	= 0.05;

	/**
	 * Segments so short they're left by a split or a join gone wrong (an import's cut
	 * a hair from a segment end, say): the game builds each as one step whose ends
	 * are nearly on top of each other.
	 */
	private void checkShortSegments()
	{
		for (Segment s : trackData.getSegments())
		{
			double length = utils.circuit.SegmentSplitter.drivenLength(trackContext, s);
			if (length > 0 && length < SHORT_SEGMENT)
				report.kind("segment-too-short").append("Segment " + s.getName() + ": only " + metres(length) + " long. A segment that short is left by"
					+ " a split or a join gone wrong: the game builds it as one step with its ends nearly on top of each other, its widths and heights"
					+ " changing across almost nothing. Join it to the segment before or after it.\n", segment(s));
		}
	}

	/** how steep a side may be across, its height change over its width (1: 45 degrees) */
	static final double	SIDE_SLOPE		= 1;
	/** how narrow a side's end may be and its slope not be measured, m */
	static final double	SIDE_SLOPE_MIN	= 0.25;

	/**
	 * Sides steeper than 45 degrees across, from the road's side to their outer edge,
	 * as the game builds them: ground that steep is a wall or a cliff, which cars climb
	 * or flip on, and no import's heights make it but by mistake (the ground's height
	 * at a barrier far below or above the road, a side height from the wrong place).
	 * The steepest end once for each segment and hand.
	 */
	private void checkSideSlopes()
	{
		utils.circuit.GameTrack track = gameTrack();
		if (track == null)
			return;
		// the steepest for each segment and hand: slope, rise, width, how far along the segment
		java.util.Map<String, double[]> worst = new java.util.LinkedHashMap<String, double[]>();
		// where each segment starts along the lap (its first step's start), m
		java.util.Map<String, Double> starts = new java.util.HashMap<String, Double>();
		for (utils.circuit.GameTrack.Seg m : track.segs)
			starts.putIfAbsent(m.name, (double) m.lgfromstart);
		for (utils.circuit.GameTrack.Seg m : track.segs)
			for (int hand = 0; hand < 2; hand++)
				for (utils.circuit.GameTrack.Seg x = m.side(hand); x != null; x = x.side(hand))
				{
					if (x.type2 != (hand == 0 ? utils.circuit.GameTrack.TR_RSIDE : utils.circuit.GameTrack.TR_LSIDE))
						continue;
					for (int end = 0; end < 2; end++)
					{
						// (the right side's inner edge is its left; the left side's its right)
						float[] in = x.vertex[hand == 0 ? (end == 0 ? utils.circuit.GameTrack.TR_SL : utils.circuit.GameTrack.TR_EL)
							: (end == 0 ? utils.circuit.GameTrack.TR_SR : utils.circuit.GameTrack.TR_ER)];
						float[] out = x.vertex[hand == 0 ? (end == 0 ? utils.circuit.GameTrack.TR_SR : utils.circuit.GameTrack.TR_ER)
							: (end == 0 ? utils.circuit.GameTrack.TR_SL : utils.circuit.GameTrack.TR_EL)];
						double width = Math.hypot(out[0] - in[0], out[1] - in[1]), rise = out[2] - in[2];
						if (!(width >= SIDE_SLOPE_MIN) || !(Math.abs(rise) > SIDE_SLOPE * width))
							continue;
						String key = m.name + "\t" + hand;
						double[] was = worst.get(key);
						// (the first of those as steep, to a thousandth: the game's corners are floats)
						if (was == null || Math.abs(rise) / width > was[0] * 1.001)
							worst.put(key, new double[] { Math.abs(rise) / width, rise, width, m.lgfromstart + end * m.length - starts.get(m.name) });
					}
				}
		for (java.util.Map.Entry<String, double[]> e : worst.entrySet())
		{
			String[] key = e.getKey().split("\t");
			double[] w = e.getValue();
			boolean right = key[1].equals("0");
			report.kind("side-too-steep").append(String.format(java.util.Locale.US, "Segment %s: on the %s, its side %s %.2f m over %.2f m across, %.0f m along"
				+ " it (%.0f degrees): steeper than 45 degrees. Ground that steep is a wall or a cliff, which cars climb or flip on: its height at the outer edge"
				+ " is likely wrong (the ground's at a barrier far %s the road), or the side is too narrow for it.\n", key[0], right ? "right" : "left",
				w[1] > 0 ? "rises" : "drops", Math.abs(w[1]), w[2], Math.abs(w[3]) + 0.0, Math.toDegrees(Math.atan(w[0])), w[1] > 0 ? "above" : "below"),
				segment(trackData.getSegments().getSegmentFromName(key[0]), right ? "Right" : "Left"));
		}
	}

	/** a side wider than this is wider than any barrier an import looks for, m */
	static final double	SIDE_WIDE	= 100;

	/** Sides wider than any barrier an import looks for: a width measured to the wrong barrier, or none. */
	private void checkSideWidths()
	{
		for (Segment segment : trackData.getSegments())
			for (int hand = 0; hand < 2; hand++)
			{
				boolean right = hand == 1;
				GameSides.State s = GameSides.of(segment, right, trackContext);
				double widest = Math.max(Double.isNaN(s.sideStartWidth) ? 0 : s.sideStartWidth, Double.isNaN(s.sideEndWidth) ? 0 : s.sideEndWidth);
				if (widest > SIDE_WIDE)
					report.kind("side-too-wide").append("Segment " + segment.getName() + ": on the " + (right ? "right" : "left") + ", its side is "
						+ metres(widest) + " wide, wider than any barrier an import looks for (" + metres(SIDE_WIDE) + "): its width is likely measured to the"
						+ " wrong barrier, or none.\n", segment(segment, right ? "Right" : "Left"));
			}
	}

	/** how much nearer than BarrierSides.EDGE_GAP two outer edges may be: the saved widths' rounding, and the game's steps against the import's, m */
	static final double	NEAR_SLACK	= 0.04;
	/** how far apart along the lap two steps must be to be different parts of the track, m */
	static final double	NEAR_ALONG	= 1;

	/** @return how far apart along the lap two steps are, between their nearer ends, m (0 when they meet) */
	private static double alongApart(utils.circuit.GameTrack.Seg a, utils.circuit.GameTrack.Seg b, double lap)
	{
		double best = Double.MAX_VALUE;
		for (double shift : new double[] { -lap, 0, lap })
		{
			double from = b.lgfromstart + shift, to = from + b.length;
			best = Math.min(best, Math.max(0, Math.max(a.lgfromstart, from) - Math.min(a.lgfromstart + a.length, to)));
		}
		return best;
	}

	/**
	 * Where two parts of the track's sides' outer edges, as the game builds them, come
	 * nearer than BarrierSides.EDGE_GAP without meeting, every side with a barrier (an
	 * invisible one too): trackgen's terrain goes round the track along those edges as
	 * one outline, and between two that near it has a sliver it can't fill. Import
	 * features keeps them that far apart (BarrierSides.untangle); where they cross is
	 * an overlap (checkCrossings, checkSideOverlaps), and where the track folds over or
	 * passes through itself (checkFullTurns, checkCrossings) is reported as that. The
	 * nearest once for each pair of segments and hand.
	 */
	private void checkSidesTooNear()
	{
		utils.circuit.GameTrack track = gameTrack();
		if (track == null || track.segs.size() < 3)
			return;
		utils.circuit.GameTrack.Seg last = track.segs.get(track.segs.size() - 1);
		double lap = last.lgfromstart + last.length;
		// the nearest for each pair of segments and hand: how near, where
		java.util.Map<String, double[]> nearest = new java.util.LinkedHashMap<String, double[]>();
		java.util.Map<String, utils.circuit.BarrierSides.Tangle> pairs = new java.util.HashMap<String, utils.circuit.BarrierSides.Tangle>();
		for (utils.circuit.BarrierSides.Tangle t : utils.circuit.BarrierSides.tangles(track))
		{
			// (where the track folds over or passes through itself, two parts overlap or their
			// sides reach past each other: already reported)
			String both = pair(t.first.name, t.second.name);
			if (t.crossing() || foldedSegments.contains(t.first.name) || foldedSegments.contains(t.second.name) || crossingPairs.contains(both)
				|| terrainEdgePairs.contains(both))
				continue;
			// steps close together along the lap are one part of the track (very short
			// steps are more than BarrierSides' 3 apart there)
			if (alongApart(t.first, t.second, lap) < NEAR_ALONG)
				continue;
			double apart = t.apart();
			if (!(apart > 0) || apart >= utils.circuit.BarrierSides.EDGE_GAP - NEAR_SLACK)
				continue;
			// the corner that comes nearest the other edge
			double[][] a = t.firstEdge, b = t.secondEdge;
			double[] where = a[0];
			double best = Double.MAX_VALUE;
			for (double[][] pair : new double[][][] { { a[0], b[0], b[1] }, { a[1], b[0], b[1] }, { b[0], a[0], a[1] }, { b[1], a[0], a[1] } })
			{
				double d = java.awt.geom.Line2D.ptSegDist(pair[1][0], pair[1][1], pair[2][0], pair[2][1], pair[0][0], pair[0][1]);
				if (d < best)
				{
					best = d;
					where = pair[0];
				}
			}
			String key = t.first.name + "\t" + t.second.name + "\t" + t.hand;
			double[] was = nearest.get(key);
			if (was == null || apart < was[0])
			{
				nearest.put(key, new double[] { apart, where[0], where[1] });
				pairs.put(key, t);
			}
		}
		for (java.util.Map.Entry<String, double[]> e : nearest.entrySet())
		{
			utils.circuit.BarrierSides.Tangle t = pairs.get(e.getKey());
			double[] w = e.getValue();
			boolean right = t.hand == 0;
			report.kind("sides-too-near").append(String.format(java.util.Locale.US, "Segment %s: on the %s, its side's outer edge comes %.2f m from %s's"
				+ " (at %.1f, %.1f), without meeting it: nearer than %.1f m. Trackgen's terrain goes round the track along the sides' outer edges as one"
				+ " outline, and between two that near it has a sliver it can't fill. Import features keeps them %.1f m apart: pull one side in.\n",
				t.first.name, right ? "right" : "left", w[0], t.second.name, Math.round(w[1] * 10) / 10.0 + 0.0, Math.round(w[2] * 10) / 10.0 + 0.0,
				utils.circuit.BarrierSides.EDGE_GAP, utils.circuit.BarrierSides.EDGE_GAP),
				segment(trackData.getSegments().getSegmentFromName(t.first.name), right ? "Right" : "Left"));
		}
	}

	/** CSR, experimental: how wide a border may be, but along the pits, m; and how wide a run-off border may be that isn't paved (a car's width), m */
	static final double	BORDER_WIDE	= 5, RUNOFF_WIDE = 2;

	/**
	 * CSR, experimental: borders are level with the road, so they're only a few metres
	 * wide (but the pit side from the pit entry to the exit); ground wider than that is
	 * a side, where the heights can follow the ground. And a plan border (a run-off)
	 * wider than a car that isn't asphalt or concrete should be a side.
	 */
	private void checkBorderWidths()
	{
		if (!trackContext.getCsrExperimental())
			return;
		SegmentVector segments = trackData.getSegments();
		java.util.Set<String> pitSide = pitSideSegments(segments);
		utils.circuit.Pits pits = trackData.getMainTrack().getPits();
		boolean pitRight = pits != null && !"left".equals(pits.getSide());
		for (Segment segment : segments)
			for (int hand = 0; hand < 2; hand++)
			{
				boolean right = hand == 1;
				if (right == pitRight && pitSide.contains(segment.getName()))
					continue;
				GameSides.State s = GameSides.of(segment, right, trackContext);
				double wide = Math.max(Double.isNaN(s.borderStartWidth) ? s.borderWidth : s.borderStartWidth,
					Double.isNaN(s.borderEndWidth) ? s.borderWidth : s.borderEndWidth);
				if (!(wide > 0) || !("plan".equals(s.borderStyle) || "curb".equals(s.borderStyle)))
					continue;
				String surface = s.borderSurface == null ? "" : s.borderSurface.toLowerCase(java.util.Locale.ROOT);
				// (asphalt or concrete, and their variants: asphalt-lines, concrete2...; tarmac is asphalt)
				boolean paved = surface.startsWith("asphalt") || surface.startsWith("tarmac") || surface.startsWith("concrete");
				String where = "Segment " + segment.getName() + ": on the " + (right ? "right" : "left") + ", its border is " + metres(wide) + " wide";
				if (wide > BORDER_WIDE)
					report.kind("border-too-wide").append(where + ": a border is level with the road, so it's only a few metres wide (the pit side from"
						+ " the pit entry to the exit aside). Ground wider than " + metres(BORDER_WIDE) + " is a side, where its heights can follow the"
						+ " ground.\n", segment(segment, right ? "Right" : "Left"));
				else if ("plan".equals(s.borderStyle) && !paved && wide > RUNOFF_WIDE)
					report.kind("runoff-border-not-paved").append(where + " of " + (surface.isEmpty() ? "no surface" : s.borderSurface)
						+ ": a run-off wider than a car (" + metres(RUNOFF_WIDE) + ") that isn't asphalt or concrete should be a side.\n",
						segment(segment, right ? "Right" : "Left"));
			}
	}

	/** @return the names of the segments from the pit entry to the pit exit, the pit side's exception; none without pits */
	private java.util.Set<String> pitSideSegments(SegmentVector segments)
	{
		java.util.Set<String> names = new java.util.HashSet<String>();
		utils.circuit.Pits pits = trackData.getMainTrack().getPits();
		if (pits == null || !hasText(pits.getEntry()) || !hasText(pits.getExit()))
			return names;
		Segment entry = segments.getSegmentFromName(pits.getEntry()), exit = segments.getSegmentFromName(pits.getExit());
		if (entry == null || exit == null)
			return names;
		int i = segments.indexOf(entry), end = segments.indexOf(exit);
		for (int k = 0; k <= segments.size(); k++)
		{
			names.add(segments.get(i).getName());
			if (i == end)
				break;
			i = (i + 1) % segments.size();
		}
		return names;
	}

	/** how far a side's outer edge may be above or below the ground at its barrier, m (checkSidesOffGround) */
	private static final double	SIDE_OFF_GROUND	= 1;

	/**
	 * CSR, experimental: the sides' outer edges where they meet a barrier one can see,
	 * against the ground's heights there as the last Import features with side heights
	 * had them (FeaturesImport.keptGround: the heights it kept in the track's source
	 * folder, made as high as the track's road is now). The import gives each side the
	 * ground's heights at its ends, and splits a segment where its side's edge leaves
	 * the ground between them, so the barrier stands on the ground; a side's edge far
	 * off it leaves the barrier above the ground or sunk into it. Reported for each
	 * segment whose outermost side has a step's outer corner more than SIDE_OFF_GROUND
	 * off the ground: the furthest off once per hand.
	 */
	private void checkSidesOffGround()
	{
		if (!trackContext.getVariableBorderWidth())
			return;
		utils.circuit.BarrierSides.Ground ground = keptGround();
		utils.circuit.GameTrack track = ground == null ? null : gameTrack();
		if (track == null || track.segs.isEmpty())
			return;
		int n = track.segs.size();
		// where each segment starts along the track: its first step's start
		java.util.Map<String, Double> starts = new java.util.HashMap<String, Double>();
		for (int i = 0; i < n; i++)
		{
			String name = String.valueOf(track.segs.get(i).name);
			if (!starts.containsKey(name) || !name.equals(String.valueOf(track.segs.get((i + n - 1) % n).name)))
				starts.put(name, (double) track.segs.get(i).lgfromstart);
		}
		for (int side = 0; side < 2; side++)
		{
			// the furthest off corner of each segment's: how far above the ground, where, how far along the segment
			java.util.Map<String, double[]> worst = new java.util.LinkedHashMap<String, double[]>();
			for (utils.circuit.GameTrack.Seg m : track.segs)
			{
				utils.circuit.GameTrack.Barrier barrier = m.barrier[side];
				if (barrier == null || barrier.style == utils.circuit.GameTrack.TR_NO_BARRIER || barrier.style == utils.circuit.GameTrack.TR_INVISIBLE
					|| !(barrier.height > 0))
					continue;
				utils.circuit.GameTrack.Seg o = m;
				while (o.side(side) != null)
					o = o.side(side);
				if (o == m || o.type2 != utils.circuit.GameTrack.TR_RSIDE && o.type2 != utils.circuit.GameTrack.TR_LSIDE)
					continue;
				String name = String.valueOf(m.name);
				for (int e = 0; e < 2; e++)
				{
					float[] v = o.vertex[side == 0 ? (e == 0 ? utils.circuit.GameTrack.TR_SR : utils.circuit.GameTrack.TR_ER)
						: (e == 0 ? utils.circuit.GameTrack.TR_SL : utils.circuit.GameTrack.TR_EL)];
					if (!Float.isFinite(v[0]) || !Float.isFinite(v[1]) || !Float.isFinite(v[2]))
						continue;
					double z = ground.height(v[0], v[1]);
					if (Double.isNaN(z) || Math.abs(v[2] - z) <= SIDE_OFF_GROUND)
						continue;
					double[] was = worst.get(name);
					if (was == null || Math.abs(v[2] - z) > Math.abs(was[0]))
						worst.put(name, new double[] { v[2] - z, v[0], v[1], m.lgfromstart + (e == 0 ? 0 : m.length) - starts.get(name) });
				}
			}
			String hand = side == 0 ? "right" : "left";
			for (java.util.Map.Entry<String, double[]> e : worst.entrySet())
			{
				double[] w = e.getValue();
				Segment segment = trackData.getSegments().getSegmentFromName(e.getKey());
				report.kind("side-off-ground").append("Segment " + e.getKey() + ": on the " + hand + ", its side's outer edge is " + metres(Math.abs(w[0])) + (w[0] > 0 ? " above" : " below")
					+ " the ground at its barrier" + String.format(java.util.Locale.US, " (at %.1f, %.1f)", Math.round(w[1] * 10) / 10.0 + 0.0, Math.round(w[2] * 10) / 10.0 + 0.0)
					+ ", " + metres(Math.max(0, w[3])) + " from the segment's start: the ground as the last Import features with side heights had it ("
					+ utils.SourceFolder.NAME + "/" + utils.geo.BarrierHeights.SAVED + ", as high as the track's road). The import gives a side the ground's heights where it meets its barrier,"
					+ " so the barrier stands on the ground; importing features again with side heights gives this one them where it can (CSR's side heights, experimental).\n",
					segment(segment, side == 0 ? "Right" : "Left"));
			}
		}
	}

	/**
	 * how far a run of flat sides may be off the line between the sides' heights either
	 * end of it, and off the ground where they're flat, m (checkFlattenedSides)
	 */
	private static final double	FLAT_SIDES	= 0.5;

	/**
	 * CSR, experimental: a run of segments' sides along a barrier one can see that are
	 * flat where they meet (their side heights 0 there), the sides either end of it
	 * raised or lowered: the shape the import's side heights give sides they slope to
	 * the heights of the sides either way along (BarrierSides.sideHeights' taper), flat
	 * where they meet and none in the ones between. Raised or lowered at both ends, the
	 * barrier humps up or dips down to the road's level in between, where the ground
	 * doesn't. The import gives it sides where it found the ground's heights at neither
	 * end, and older versions gave it a hairpin's zipped sides when they split segments
	 * off the ground: told from the file alone by the sides between with none, or by
	 * the sides' widths where they're flat being a zipper's (zipperWidth). Two sides
	 * flat where they meet and no more can be the ground's height there (a wall or a
	 * retaining wall at the road's level), and aren't reported but at a zipper; nor is
	 * a run whose flat corners are all within FLAT_SIDES of the ground the last Import
	 * features with side heights had there (keptGround), where there's one. Reported
	 * for each run whose flat corners are more than FLAT_SIDES off the line between its
	 * ends' heights (along the track), where its side is wider than nothing.
	 */
	private void checkFlattenedSides()
	{
		if (!trackContext.getVariableBorderWidth())
			return;
		utils.SegmentVector segments = trackData.getSegments();
		int n = segments.size();
		if (n < 3)
			return;
		// the ground's heights an import kept, and the track as the game builds it for its sides' corners there
		utils.circuit.BarrierSides.Ground ground = keptGround();
		utils.circuit.GameTrack track = ground == null ? null : gameTrack();
		for (int side = 0; side < 2; side++)
		{
			boolean right = side == 0;
			// each segment's outermost side's outer corner where it ends
			java.util.Map<String, float[]> ends = new java.util.HashMap<String, float[]>();
			if (track != null)
				for (utils.circuit.GameTrack.Seg m : track.segs)
				{
					utils.circuit.GameTrack.Seg o = m;
					while (o.side(side) != null)
						o = o.side(side);
					if (o != m)
						ends.put(String.valueOf(m.name), o.vertex[right ? utils.circuit.GameTrack.TR_ER : utils.circuit.GameTrack.TR_EL]);
				}
			utils.circuit.GameSides.State[] states = new utils.circuit.GameSides.State[n];
			utils.circuit.SegmentSide[] sides = new utils.circuit.SegmentSide[n];
			boolean[] visible = new boolean[n];
			for (int s = 0; s < n; s++)
			{
				Segment segment = segments.get(s);
				sides[s] = right ? segment.getRight() : segment.getLeft();
				try
				{
					states[s] = utils.circuit.GameSides.of(segment, right, trackContext);
				}
				catch (RuntimeException e)
				{
					return;
				}
				String style = states[s].barrierStyle;
				visible[s] = style != null && !style.equals("no barrier") && !style.equals(utils.circuit.GameSides.INVISIBLE) && states[s].barrierHeight > 0;
			}
			for (int s = 0; s < n; s++)
			{
				double a = sides[s].getSideStartHeight();
				if (!visible[s] || Double.isNaN(a) || a == 0 || sides[s].getSideEndHeight() != 0)
					continue;
				// the sides after it flat at their start: none at all, till one that's raised or lowered at its end
				int last = -1;
				for (int k = 1; k < n; k++)
				{
					int q = (s + k) % n;
					double start = sides[q].getSideStartHeight(), end = sides[q].getSideEndHeight();
					if (!visible[q] || !(Double.isNaN(start) || start == 0))
						break;
					if (!Double.isNaN(end) && end != 0)
					{
						last = q;
						break;
					}
					if (start == 0 || !Double.isNaN(end))
						break;
				}
				if (last < 0)
					continue;
				double b = sides[last].getSideEndHeight();
				int count = (last - s + n) % n + 1;
				// how far along the run each corner is, the flat ones' height off the line between its
				// ends, whether its side is wider than nothing at one, its width a zipper's, and the
				// furthest one's height off the ground (NaN where it isn't known at one)
				double[] along = new double[count + 1];
				double off = 0, offGround = 0;
				boolean wide = false, zipped = false;
				for (int k = 0; k < count; k++)
					along[k + 1] = along[k] + Math.max(0, utils.circuit.SegmentSplitter.drivenLength(trackContext, segments.get((s + k) % n)));
				for (int k = 1; k < count; k++)
				{
					off = Math.max(off, Math.abs(a + (b - a) * along[k] / Math.max(along[count], 1e-9)));
					utils.circuit.GameSides.State before = states[(s + k - 1) % n], after = states[(s + k) % n];
					wide |= before.sideEndWidth > 0.01 || after.sideStartWidth > 0.01;
					zipped |= zipperWidth(before.sideEndWidth) || zipperWidth(after.sideStartWidth);
					float[] corner = ends.get(segments.get((s + k - 1) % n).getName());
					double z = corner == null ? Double.NaN : ground.height(corner[0], corner[1]) - corner[2];
					offGround = Double.isNaN(z) || Double.isNaN(offGround) ? Double.NaN : Math.abs(z) > Math.abs(offGround) ? z : offGround;
				}
				if (off <= FLAT_SIDES || !wide || count < 3 && !zipped || track != null && Math.abs(offGround) <= FLAT_SIDES)
					continue;
				String first = segments.get(s).getName(), end = segments.get(last).getName();
				String flat = count == 2 ? "where " + first + " meets " + end : "from where " + first + " ends to where " + end + " starts";
				String shape = a < 0 && b < 0 ? ": a hump in the barrier" : a > 0 && b > 0 ? ": a dip in the barrier" : "";
				report.kind(zipped ? "zipped-sides-flattened" : "sides-flattened").append((count == 2 ? "Segments " + first + " and " + end : "Segments " + first + " to " + end) + ": on the " + (right ? "right" : "left")
					+ ", the sides along the barrier are flat (side height 0" + (count > 2 ? ", or none" : "") + ") " + flat + ", though " + first + "'s side height at its start is "
					+ metres(a) + " and " + end + "'s at its end " + metres(b) + ": " + metres(off) + " off the line between them there" + shape
					+ (track != null && !Double.isNaN(offGround) ? ", " + metres(Math.abs(offGround)) + (offGround > 0 ? " below" : " above") + " the ground as the last Import features with side heights had it ("
						+ utils.SourceFolder.NAME + "/" + utils.geo.BarrierHeights.SAVED + ")" : "") + ". "
					+ (zipped ? "They're a hairpin's zipped sides (their widths there a zipper's, to a tenth of a millimetre), as older versions of Import features left them when they split segments off the ground"
						: "Import features gives sides this shape where it finds none of the ground's heights at the barrier (and older versions did a hairpin's zipped sides when they split segments off the ground)")
					+ "; importing features again with side heights gives them the ground's heights" + (zipped ? "" : " where it has them") + " (CSR's side heights, experimental).\n",
					segment(segments.get(s), right ? "Right" : "Left"));
			}
		}
	}

	/**
	 * CSR, experimental: where barriers need to be added for Import features to fit the
	 * sides: the whole track when no side has a barrier; else two parts of the track beside each other for a long way (more than
	 * Zipper.TOO_LONG, out and back) with no barrier between them, which the import would
	 * take for a hairpin and gives up on. Only on a track whose barriers were imported
	 * (FeaturesImport.drawnBarriers). A side with an invisible barrier has none here, as
	 * the import gives that to each side it finds no barrier for, unless it's along one
	 * drawn in the 2D view.
	 */
	private void checkMissingBarriers()
	{
		if (!trackContext.getVariableBorderWidth() || trackData.getSegments().size() < 3)
			return;
		java.util.List<double[]> found;
		try
		{
			java.util.List<utils.circuit.BarrierSides.Line> drawn = utils.geo.FeaturesImport.drawnBarriers(trackContext);
			if (drawn == null)
				return;
			if (drawn.isEmpty() && noBarriers())
			{
				report.kind("no-barriers").append("Barriers need to be added: the import found none beside the track, so every side has an invisible barrier or none, and"
					+ " Import features doesn't fit the hairpins' sides to each other without any. Draw barriers in the 2D view, with OpenStreetMap's barriers shown (Set barrier"
					+ " type makes one a wall or a fence, otherwise it's invisible), then import the features again.\n", NONE);
				return;
			}
			found = utils.circuit.Zipper.withoutBarriers(trackContext, drawn);
		}
		catch (RuntimeException e)
		{
			// (a track whose shape can't be worked out: the other checks say what's wrong with it)
			return;
		}
		for (double[] f : found)
		{
			boolean right = f[0] == 1;
			Segment first = trackData.getSegments().get((int) f[3]), last = trackData.getSegments().get((int) f[4]);
			report.kind("barriers-missing").append("Segments " + first.getName() + " to " + last.getName() + ": barriers need to be added on the " + (right ? "right" : "left")
				+ String.format(java.util.Locale.US, ". From %.2f to %.2f km along the lap two parts of the track run beside each other with no barrier between them"
					+ " (the import found none there), and over more than %.0f m Import features can't fit their sides to each other, so it leaves them as they are but at any hairpins there.",
					f[1] / 1000, f[2] / 1000, utils.circuit.Zipper.TOO_LONG)
				+ " Draw barriers between them in the 2D view, with OpenStreetMap's barriers shown (Set barrier type makes one a wall or a fence, otherwise it's invisible),"
				+ " then import the features again.\n", segment(first, right ? "Right" : "Left"));
		}
	}

	/** @return whether no side of the track has a barrier you can see */
	private boolean noBarriers()
	{
		for (Segment segment : trackData.getSegments())
			for (boolean right : new boolean[] { false, true })
			{
				utils.circuit.GameSides.State state = utils.circuit.GameSides.of(segment, right, trackContext);
				if (state.barrierStyle != null && !state.barrierStyle.equals("no barrier") && !state.barrierStyle.equals(utils.circuit.GameSides.INVISIBLE)
					&& state.barrierHeight > 0)
					return false;
			}
		return true;
	}

	/**
	 * Whether a side's width is a hairpin's zipper's: kept to a tenth of a millimetre,
	 * where the features import keeps every other side's to a centimetre
	 * (BarrierSides.Change.exact).
	 *
	 * @param width the width, m
	 * @return whether it's a zipper's
	 */
	private static boolean zipperWidth(double width)
	{
		double cm = width * 100;
		return !Double.isNaN(cm) && !Double.isInfinite(cm) && Math.abs(cm - Math.rint(cm)) > 1e-6;
	}

	/** @return the triangle's height at (x, y) when it's inside it, away from its edges; NaN otherwise */
	private static double heightInside(double[][] t, double x, double y)
	{
		double den = (t[1][1] - t[2][1]) * (t[0][0] - t[2][0]) + (t[2][0] - t[1][0]) * (t[0][1] - t[2][1]);
		if (Math.abs(den) < 1e-9)
			return Double.NaN;
		double l1 = ((t[1][1] - t[2][1]) * (x - t[2][0]) + (t[2][0] - t[1][0]) * (y - t[2][1])) / den;
		double l2 = ((t[2][1] - t[0][1]) * (x - t[2][0]) + (t[0][0] - t[2][0]) * (y - t[2][1])) / den;
		double l3 = 1 - l1 - l2;
		// away from its edges: at least OVERLAP_IN across each, as a share of the triangle's height there
		double[][] p = t;
		double[] l = { l1, l2, l3 };
		for (int k = 0; k < 3; k++)
		{
			double[] u = p[(k + 1) % 3], v = p[(k + 2) % 3];
			double len = Math.hypot(v[0] - u[0], v[1] - u[1]);
			if (len < 1e-9)
				return Double.NaN;
			// the distance from the edge opposite corner k is l[k] times the triangle's height over it
			double heightOver = Math.abs(den) / len;
			if (l[k] * heightOver < OVERLAP_IN)
				return Double.NaN;
		}
		return l1 * t[0][2] + l2 * t[1][2] + l3 * t[2][2];
	}

	/** how far one side's outer edge may be above or below another's surface it overlaps, m; and from how far it is another part of the track */
	private static final double	OVERLAP_STEP	= 0.1, OVERLAP_APART = 2.5;
	/** how far inside another side's surface a point of an edge has to be to overlap it, m; how far apart the edge is sampled; the grid's cells */
	private static final double	OVERLAP_IN		= 0.02, OVERLAP_SPACING = 0.25, OVERLAP_CELL = 5;

	/** how far apart in height two sides' shared corners may be before it is a wall, m */
	private static final double	SEAM_STEP		= 0.02;
	/** how near two segments' corners at their ends are to be a zipper's nose, m (BarrierSides.CLOSE), and the step between them it reports */
	private static final double	SEAM_NEAR		= 0.6, SEAM_NEAR_STEP = 0.1;

	/**
	 * how far apart in height the strips where two steps meet may be before it is a
	 * crack, m; with the experimental preference (CSR), whose sides' heights are set
	 * to meet: a crack of a millimetre or two already shows as a dotted line
	 */
	private static final double	SIDE_CRACK	= 0.02, SIDE_CRACK_EXPERIMENTAL = 0.001;

	/** @return whether the lap's last step's end is its first's start there (a closed track) */
	private static boolean trackClosesForCracks(utils.circuit.GameTrack.Seg last, utils.circuit.GameTrack.Seg first, int side)
	{
		float[] e = last.vertex[side == 0 ? utils.circuit.GameTrack.TR_ER : utils.circuit.GameTrack.TR_EL];
		float[] s = first.vertex[side == 0 ? utils.circuit.GameTrack.TR_SR : utils.circuit.GameTrack.TR_SL];
		return Math.hypot(e[0] - s[0], e[1] - s[1]) < 0.01;
	}

	/**
	 * @return a step's cross-section on a hand at its end or start: the road's edge
	 *         (x, y, z), then for each border and side out from it how far out its outer
	 *         edge is from the road's edge (the way out from the road's other edge) and
	 *         its height, {out, z}; null where it has neither
	 */
	private static double[][] crossSection(utils.circuit.GameTrack.Seg main, int side, boolean atEnd)
	{
		int edge = side == 0 ? (atEnd ? utils.circuit.GameTrack.TR_ER : utils.circuit.GameTrack.TR_SR)
			: (atEnd ? utils.circuit.GameTrack.TR_EL : utils.circuit.GameTrack.TR_SL);
		int other = side == 0 ? (atEnd ? utils.circuit.GameTrack.TR_EL : utils.circuit.GameTrack.TR_SL)
			: (atEnd ? utils.circuit.GameTrack.TR_ER : utils.circuit.GameTrack.TR_SR);
		float[] o = main.vertex[edge], q = main.vertex[other];
		double dx = o[0] - q[0], dy = o[1] - q[1], lg = Math.hypot(dx, dy);
		if (lg < 1e-6 || main.side(side) == null)
			return null;
		List<double[]> points = new ArrayList<double[]>();
		points.add(new double[] { o[0], o[1], o[2] });
		points.add(new double[] { 0, o[2] });
		for (utils.circuit.GameTrack.Seg piece = main.side(side); piece != null; piece = piece.side(side))
		{
			float[] v = piece.vertex[edge];
			double out = ((v[0] - o[0]) * dx + (v[1] - o[1]) * dy) / lg;
			if (out > points.get(points.size() - 1)[0] + 0.005)
				points.add(new double[] { out, v[2] });
		}
		return points.size() > 2 ? points.toArray(new double[0][]) : null;
	}

	/**
	 * @return the widest height difference between two cross-sections (see
	 *         crossSection) where both are, at either's corners, and how far out it
	 *         is: {difference, out}; null where they have nothing in common
	 */
	private static double[] crack(double[][] a, double[][] b)
	{
		double reach = Math.min(a[a.length - 1][0], b[b.length - 1][0]);
		double[] worst = null;
		for (double[][] at : new double[][][] { a, b })
			for (int k = 1; k < at.length; k++)
			{
				double out = at[k][0];
				if (out > reach + 1e-6)
					continue;
				double d = Math.abs(heightAt(a, out) - heightAt(b, out));
				if (worst == null || d > worst[0])
					worst = new double[] { d, out };
			}
		return worst;
	}

	/** @return a cross-section's height that far out, along the line between its corners either side */
	private static double heightAt(double[][] section, double out)
	{
		for (int k = 2; k < section.length; k++)
			if (out <= section[k][0] + 1e-9)
			{
				double[] p = section[k - 1], q = section[k];
				double t = q[0] - p[0] < 1e-9 ? 1 : (out - p[0]) / (q[0] - p[0]);
				return p[1] + (q[1] - p[1]) * Math.max(0, Math.min(1, t));
			}
		return section[section.length - 1][1];
	}

	/** how far a half width may move where segments meet before it is a step, m */
	private static final double	WIDTH_JUMP_TOLERANCE	= 0.001;

	private static String metres(double value)
	{
		return String.format(java.util.Locale.US, "%.2f m", value);
	}

	/**
	 * CSR: where a border meets the next segment's of the same surface, its width and
	 * height shouldn't step (GameSides.borderStep); and a tapered curb whose segment
	 * sets "height" keeps the slope of its wide end, and the curb after it should
	 * have the same slope (GameSides.curbSlopeMismatch). The segment dialog shows
	 * both too.
	 */
	private void checkTaperedCurbs()
	{
		SegmentVector segments = trackData.getSegments();
		int count = segments.size();
		for (int i = 0; i < count; i++)
		{
			Segment segment = segments.get(i);
			// the track is a loop: the last segment is followed by the first
			Segment next = segments.get((i + 1) % count);
			for (int j = 0; j < 2; j++)
			{
				boolean right = j == 1;
				String name = right ? "Right" : "Left";
				String text = GameSides.borderStep(segment, next, right, trackContext), kind = "border-step";
				if (text == null)
				{
					text = GameSides.curbSlopeMismatch(segment, next, right, trackContext);
					kind = "curb-slope";
				}
				if (text != null)
					report.kind(kind).append("Segment " + segment.getName() + " " + name + " " + sentences(text) + "\n", segment(segment, name));
			}
		}
	}

	/**
	 * CSR, experimental: a border's strips (BorderStrip). With the experimental
	 * preference on: a style, fence style or fence position the game doesn't know;
	 * distances on a strip other than the first (only it takes them); a strip without
	 * widths that isn't the last, and a last one with widths (the strips end with one
	 * that reaches the border's outer edge); negative values; keys its style doesn't
	 * use; strips past the border's outer edge; and a wall or fence with no side
	 * beyond (the game builds the barrier there instead). Without it, a CSR version 4
	 * track's border strips are reported once, as its border start and end values
	 * are: saving drops them.
	 */
	private void checkBorderStrips()
	{
		SegmentVector segments = trackData.getSegments();
		if (!trackContext.getVariableBorderWidth())
		{
			if (!trackContext.getCarsSportsRacing() || trackData.getHeader().getVersion() != 4)
				return;
			Segment first = null;
			int count = 0;
			for (Segment segment : segments)
				if (segment.getLeft().hasBorderStrips() || segment.getRight().hasBorderStrips())
				{
					if (first == null)
						first = segment;
					count++;
				}
			if (first != null)
				report.kind("border-strips-hidden").append((count == 1 ? "Segment " + first.getName() + "'s border has" : count + " segments' borders have, from " + first.getName() + ",")
					+ " strips (curbs, walls, fences, plans), which the editor doesn't show, and saving drops. "
					+ "Turn on \"CSR: variable-width track and borders (experimental)\" in Preferences to edit and see them.\n", segment(first));
			return;
		}
		final double slack = 0.01;
		for (boolean right : new boolean[] { false, true })
		{
			String name = right ? "Right" : "Left";
			GameSides.State state = GameSides.first(right, trackContext);
			for (Segment segment : segments)
			{
				state = GameSides.next(state, segment, right, trackContext);
				java.util.List<utils.circuit.BorderStrip> strips = state.borderStrips;
				if (strips.isEmpty())
					continue;
				Subject where = segment(segment, name);
				String prefix = "Segment " + segment.getName() + " " + name + " Border";
				boolean wallOrFence = false;
				for (int k = 0; k < strips.size(); k++)
				{
					utils.circuit.BorderStrip s = strips.get(k);
					String which = prefix + " strip " + (k + 1);
					wallOrFence |= s.isWall() || s.hasFence();
					if (!s.knownStyle())
						report.kind("border-strip-style").append(which + "'s style \"" + s.getStyle() + "\" isn't plan, curb, wall or fence: it's built as a plan.\n", where);
					if (s.hasDistance() && k > 0)
						report.kind("border-strip-distances").append(which + " has distances, but only the first strip takes them: it starts where strip " + k
							+ " ends. Remove its distances.\n", where);
					if (!s.isFence() && !s.hasWidth() && k < strips.size() - 1)
						report.kind("border-strip-no-width").append(which + " has no width. Only the last strip goes without one (it reaches the border's outer edge),"
							+ " so the strips after it are squeezed out. Give it a start width, an end width or both.\n", where);
					if (k == strips.size() - 1 && s.hasWidth())
						report.kind("border-strip-last").append(which + " is the last and " + (s.isFence() ? "is a fence" : "has widths")
							+ ", so the strips don't reach the border's outer edge. End them with a strip without widths.\n", where);
					if (s.hasDistance() && (s.getStartDistance() < 0 || s.getEndDistance() < 0))
						report.kind("border-strip-distance-negative").append(which + " has a negative distance (" + format(s.getStartDistance()) + " m to " + format(s.getEndDistance())
							+ " m). Distances are measured out from the road's edge, so they can't be less than 0.\n", where);
					if (!s.isFence() && s.hasWidth() && (s.getStartWidth() < 0 || s.getEndWidth() < 0))
						report.kind("border-strip-width-negative").append(which + " has a negative width (" + format(s.getStartWidth()) + " m to " + format(s.getEndWidth()) + " m).\n", where);
					if (s.hasHeight() && (s.getStartHeight() < 0 || s.getEndHeight() < 0))
						report.kind("border-strip-height-negative").append(which + " has a negative height (" + format(s.getStartHeight()) + " m to " + format(s.getEndHeight()) + " m).\n", where);
					// keys its style doesn't use
					List<String> unused = new ArrayList<String>();
					if (!s.hasHeight() && !Double.isNaN(s.getStartHeight()))
						unused.add("heights");
					if (s.isFence() && !Double.isNaN(s.getStartWidth()))
						unused.add("widths");
					if (s.isFence() && s.getSurface() != null)
						unused.add("surface (a fence's is its fence surface)");
					boolean fenceKeys = !Double.isNaN(s.getFenceHeight()) || s.getFenceStyle() != null || s.getFenceSurface() != null;
					if (!s.isWall() && !s.isFence() && fenceKeys)
						unused.add("fence keys");
					if (!s.isWall() && s.getFencePosition() != null)
						unused.add("fence position");
					if (!unused.isEmpty())
						report.kind("border-strip-keys-unused").append(which + " is a " + s.style() + ", which doesn't use its " + String.join(", ", unused) + ": they do nothing.\n", where);
					if (s.isWall() && !s.hasFence() && (s.getFenceStyle() != null || s.getFenceSurface() != null || s.getFencePosition() != null))
						report.kind("border-strip-fence-no-height").append(which + " sets fence keys, but its fence height is " + (Double.isNaN(s.getFenceHeight()) ? "not set" : format(s.getFenceHeight()) + " m")
							+ ": the wall has no fence.\n", where);
					if (s.hasFence() && s.fenceHeight() < 0)
						report.kind("border-strip-fence-low").append(which + "'s fence is " + format(s.fenceHeight()) + " m high: the game builds none.\n", where);
					String style = s.getFenceStyle();
					if (style != null && !java.util.Arrays.asList(utils.circuit.BorderStrip.FENCE_STYLES).contains(style))
						report.kind("border-strip-fence-style").append(which + "'s fence style \"" + style + "\" isn't fence, fence1 or fence2: the game draws it as a fence.\n", where);
					String position = s.getFencePosition();
					if (position != null && !java.util.Arrays.asList(utils.circuit.BorderStrip.FENCE_POSITIONS).contains(position))
						report.kind("border-strip-fence-position").append(which + "'s fence position \"" + position + "\" isn't front, middle or rear: it stands in the middle.\n", where);
				}
				// past the border's outer edge, where they'd be at the segment's ends
				for (int end = 0; end < 2; end++)
				{
					double t = end, w = end == 0 ? state.borderStartWidth : state.borderEndWidth, after = 0;
					String at = end == 0 ? "start" : "end";
					for (int k = 0; k < strips.size(); k++)
					{
						utils.circuit.BorderStrip s = strips.get(k);
						double in = s.hasDistance() ? Math.max(after, s.distanceAt(t)) : after;
						double out = s.isFence() ? in : s.hasWidth() ? in + s.widthAt(t) : Math.max(in, w);
						if (in > w + slack)
						{
							report.kind("border-strip-past-edge").append(prefix + " strip " + (k + 1) + " starts " + format(in) + " m out at the segment's " + at
								+ ", past the border's outer edge (" + format(w) + " m), so it isn't there. Make the strips before it narrower or the border wider.\n", where);
							break;
						}
						if (out > w + slack)
						{
							report.kind("border-strip-cut-off").append(prefix + " strip " + (k + 1) + " reaches " + format(out) + " m out at the segment's " + at
								+ ", past the border's outer edge (" + format(w) + " m), and is cut off there. Make it narrower or the border wider.\n", where);
							break;
						}
						after = out;
					}
				}
				if (wallOrFence && state.sideStartWidth <= 0 && state.sideEndWidth <= 0)
					report.kind("border-strip-no-side").append(prefix + " has a wall or fence strip, but no side beyond it: the game builds the barrier there instead.\n", where);
			}
		}
	}

	/**
	 * The values too large for the game, as saving would write them: it keeps numbers
	 * as floats, so one beyond about 3.4e38 (Float.MAX_VALUE) is infinite to it, like
	 * 1e999 is to both. A value that another check has reported already, for the same
	 * item, isn't reported again.
	 */
	private void checkNumbers()
	{
		org.jdom2.Document document;
		try
		{
			document = new plugin.torcs.XmlWriter(trackContext).getDocument("");
		}
		catch (Exception e)
		{
			return;
		}
		java.util.List<String[]> found = new java.util.ArrayList<String[]>();
		findHugeNumbers(document.getRootElement(), "", found);

		int reported = messages.size();
		for (String[] value : found)
		{
			String	section	= value[0];
			String	key		= value[1];
			double	number	= Double.parseDouble(value[2]);
			Subject	target	= keyTarget(section + "/" + key, null);
			String	shown	= CheckMessage.readableNumbers(number + (Double.isInfinite(number) ? " m" : ""));

			boolean known = false;
			for (int i = 0; i < reported && !known; i++)
			{
				CheckMessage message = messages.get(i);
				known = sameItem(message.getSubject(), target) && message.getText().contains(shown);
			}
			if (known)
				continue;

			report.kind("value-too-large").append(placeOf(section) + ": " + key + " is " + shown
				+ (Double.isInfinite(number) ? ", too large to be a number, so the game can't use it"
					: ", more than the largest number the game keeps (about 3.4e38), so it reads it as infinite")
				+ ". Set a real value.\n", target == null ? NONE : target);
		}
	}

	/** @return whether both are about one item: a segment on any of its dialog's tabs */
	private static boolean sameItem(Subject one, Subject other)
	{
		if (one != null && other != null && one.getKind() == Subject.Kind.SEGMENT && other.getKind() == Subject.Kind.SEGMENT)
			return one.getSegment() == other.getSegment();
		return java.util.Objects.equals(one, other);
	}

	/** Adds the attnums in element, with their section's path, whose values the game can't keep */
	private static void findHugeNumbers(org.jdom2.Element element, String path, java.util.List<String[]> found)
	{
		for (org.jdom2.Element child : element.getChildren())
		{
			String name = child.getAttributeValue("name", "");
			if (child.getName().equals("section"))
			{
				findHugeNumbers(child, path.isEmpty() ? name : path + "/" + name, found);
			}
			else if (child.getName().equals("attnum"))
			{
				double value = plugin.torcs.GfParmNumbers.parse(child.getAttributeValue("val"), new boolean[1]);
				if (Double.isInfinite(value) || Math.abs(value) > Float.MAX_VALUE)
					found.add(new String[] { path, name, Double.toString(value) });
			}
		}
	}

	/** @return how the messages name a section: "Segment front Left Side", "Surface road", "Main Track Pits" */
	private static String placeOf(String section)
	{
		for (String list : LISTS)
		{
			if (!section.startsWith(list + "/"))
				continue;
			String rest = section.substring(list.length() + 1);
			return sectionKind(list)[0] + " " + rest.replace("/", " ");
		}
		return section.replace("/", " ");
	}

	/** Counts the full names of the sections in element, and notes the names with a / */
	private static void countSections(org.jdom2.Element element, String path, Map<String, Integer> counts,
		java.util.List<String[]> slashes)
	{
		for (org.jdom2.Element child : element.getChildren("section"))
		{
			String name = child.getAttributeValue("name", "");
			String childPath = path.isEmpty() ? name : path + "/" + name;
			if (name.contains("/"))
				slashes.add(new String[] { path, name });
			counts.merge(childPath, 1, Integer::sum);
			countSections(child, childPath, counts, slashes);
		}
	}

	/** @return whether path is inside one of the sections */
	private static boolean insideAny(String path, Set<String> sections)
	{
		for (String section : sections)
		{
			if (path.startsWith(section + "/"))
				return true;
		}
		return false;
	}

	// the sections that are lists of the editor's named items (sectionTarget, sectionKind)
	private static final String[] LISTS = { "Main Track/Track Segments", "Main Track/segments", "Surfaces/List", "Surfaces", "Objects",
		"Cameras/list", "Cameras", "Track Lights", "Sectors", "Graphic/Environment Mapping", "Graphic/Terrain Generation/Object Maps",
		"Graphic/Terrain Generation/Objects" };

	/**
	 * @return where a section in the parent section is edited: the first segment with
	 *         the name, or the Properties tab of the item; null when it isn't one of
	 *         the editor's lists
	 */
	private Subject sectionTarget(String parent, String name)
	{
		switch (parent)
		{
		case "Main Track/Track Segments":
		case "Main Track/segments":
			return segment(name);
		case "Surfaces":
		case "Surfaces/List":
			return properties("Surfaces", name);
		case "Objects":
			return properties("Objects", name);
		case "Cameras":
		case "Cameras/list":
			return properties("Cameras", name);
		case "Track Lights":
			return properties("Lights", name);
		case "Sectors":
			return properties("Sectors", name);
		case "Graphic/Environment Mapping":
			return properties("Env Map", name);
		case "Graphic/Terrain Generation/Object Maps":
			return properties("Terrain", "Object Maps", name);
		case "Graphic/Terrain Generation/Objects":
			return properties("Terrain", "Objects");
		default:
			return null;
		}
	}

	/** @return what the sections in the parent section are: capitalized, and not */
	private static String[] sectionKind(String parent)
	{
		switch (parent)
		{
		case "Main Track/Track Segments":
		case "Main Track/segments":
			return new String[] { "Segment", "segment" };
		case "Surfaces":
		case "Surfaces/List":
			return new String[] { "Surface", "surface" };
		case "Objects":
			return new String[] { "Object", "object" };
		case "Cameras":
		case "Cameras/list":
			return new String[] { "Camera", "camera" };
		case "Track Lights":
			return new String[] { "Track light", "track light" };
		case "Sectors":
			return new String[] { "Sector", "sector" };
		case "Graphic/Environment Mapping":
			return new String[] { "Environment map", "environment map" };
		case "Graphic/Terrain Generation/Object Maps":
			return new String[] { "Object map", "object map" };
		case "Graphic/Terrain Generation/Objects":
			return new String[] { "Graphic object", "graphic object" };
		default:
			return new String[] { parent.isEmpty() ? "Section" : "Section in " + parent, "section" };
		}
	}

	/**
	 * What's in the track file that saving won't keep: keys and sections the editor
	 * doesn't read or skips, and keys the game in use doesn't; and the values saving
	 * changes (found when the track was read).
	 */
	private void checkUnusedKeys()
	{
		for (String message : trackData.getUnusedKeys())
			report.kind(unusedKeyKind(message)).append(message + "\n", keyTarget(trackData.getUnusedKeyPath(message), trackData.getUnusedKeyItem(message)));
	}

	/**
	 * The kind of an unused key's message (TrackLoader), as a short fixed tag: what
	 * saving does with the key or section, and whether the game reads it.
	 *
	 * @param message the message
	 * @return its kind
	 */
	private static String unusedKeyKind(String message)
	{
		if (message.contains("saving keeps"))
			return "key-not-read";
		if (message.contains("reads that name"))
			return "key-removed-game-reads";
		if (message.contains("saving removes"))
			return "key-removed";
		if (message.contains("more than once"))
			return "key-twice";
		if (message.contains("which the game reads as"))
			return "value-as-text";
		if (message.contains("isn't a number"))
			return "value-not-a-number";
		if (message.contains("uses the unit"))
			return "unit-unknown";
		if (message.contains("too large to be a number"))
			return "value-too-large";
		if (message.contains("should be a whole number"))
			return "value-not-whole";
		return "saving-changes";
	}

	// how the paths of the keys outside the editor's lists start, and the Properties
	// tabs with them, the deepest first
	private static final String[][] SECTION_TABS = { { "Main Track/Pits/", "Pit" }, { "Main Track/Left ", "Track", "Left" },
		{ "Main Track/Right ", "Track", "Right" }, { "Main Track/", "Track" }, { "Graphic/Terrain Generation/", "Terrain" },
		{ "Graphic/Turn Marks/", "Turn Marks" }, { "Graphic/3d ", "Graphic 3D" }, { "Graphic/", "Graphic" }, { "Header/", "General" }, { "Local Info/", "Local Info" },
		{ "Starting Grid/", "Grid" }, { "Georeference/", "Georeference" } };

	/**
	 * @return where a key in the file is edited: a key in a segment the segment, on the
	 *         dialog's tab with it; a key in an item of the editor's lists (a light,
	 *         camera, surface...) the item's Properties tab; else the Properties tab
	 *         with the section; null when it's none of those
	 * @param item the segment or item the key was in when the track was read (see
	 *        TrackData.getUnusedKeyItem), found by the name it has now; null to find
	 *        it by the name in the path
	 */
	private Subject keyTarget(String path, Object item)
	{
		if (path == null)
			return null;
		String[] place = TrackData.segmentPlace(path);
		if (place != null)
		{
			if (!(item instanceof Segment))
				return segment(trackData.getSegments().getSegmentFromName(place[0]), place[1]);
			// not one deleted since
			return trackData.getSegments().contains(item) ? segment((Segment) item, place[1]) : null;
		}
		for (String list : LISTS)
		{
			if (!path.startsWith(list + "/"))
				continue;
			String rest = path.substring(list.length() + 1);
			int slash = rest.indexOf('/');
			// a key of the list itself isn't in an item
			if (slash <= 0)
				return null;
			if (item == null)
				return sectionTarget(list, rest.substring(0, slash));
			// renamed: by its name now; deleted: nowhere
			for (Object listItem : TrackLoader.listItems(trackData, list))
			{
				if (listItem == item)
					return sectionTarget(list, TrackLoader.itemName(item));
			}
			return null;
		}
		for (String[] section : SECTION_TABS)
		{
			if (path.startsWith(section[0]))
				return properties(java.util.Arrays.copyOfRange(section, 1, section.length));
		}
		return null;
	}

	/**
	 * The Georeference the track's file has, where the file keeps one (TORCS reads one;
	 * CSR's experimental files carry it for tools; for the other games and modes it's
	 * kept in the project file, and the track file's isn't saved): the Properties
	 * dialog checks the values typed there, but not those read.
	 */
	private void checkGeoreference()
	{
		if (!trackContext.keepsGeoreference())
			return;
		boolean torcs = trackContext.getGameType() == utils.GameType.TORCS;
		String problem = trackData.getGeoreference().problem(torcs);
		if (problem != null)
			report.kind("georeference-ignored").append("Georeference: " + problem + ": " + (torcs ? "TORCS ignores" : "the tools that read it ignore")
				+ " the latitude and longitude\n");
	}

	public void checkHeader()
	{
		// where the track is: the games list <tracks folder>/<category>/<name>
		String placement = trackContext.getTrackPlacementProblem();
		if (placement != null)
			report.kind("track-placement").append(placement + "\n");

		// TORCS reads no subcategory
		if (trackContext.getGameType().hasSpeedDreamsExtensions() && trackData.getHeader().getSubcategory() != null)
		{
			if (!"speedway".equals(trackData.getHeader().getCategory()))
			{
				report.kind("subcategory").append("Subcategory " + trackData.getHeader().getSubcategory() + " should only be used with the speedway category\n");
			}
		}
	}

	private void checkCameras()
	{
		Vector<utils.circuit.Camera> cameras = trackData.getCameras();
		for (utils.circuit.Camera camera : cameras)
			for (String problem : CameraProblems.segmentProblems(trackData.getSegments(), camera.getName(),
				camera.getSegment(), camera.getFovStart(), camera.getFovEnd()))
				report.kind("camera-segment").append(sentences(problem) + "\n", properties("Cameras", camera.getName()));

		SegmentVector segments = trackData.getSegments();
		int count = segments.size();
		if (count == 0)
			return;
		Subject cameraTab = report.about(null);
		for (utils.circuit.Camera camera : cameras)
		{
			report.about(properties("Cameras", camera.getName()));
			checkCameraPlace(camera, segments);
			double height = camera.getHeight();
			if (Double.isNaN(height) || height == 0)
				report.kind("camera-no-height").append("Camera " + camera.getName() + ": height is missing, so the game places it on the ground\n");
			else if (height < 0)
				report.kind("camera-below-ground").append("Camera " + camera.getName() + ": a height of " + format(height) + " m places it below the ground\n");
		}
		report.about(cameraTab);

		// which camera the game uses on each segment: the last one whose stretch has it,
		// a name no segment has being the first segment (a missing one stops the game)
		String[] owners = new String[count];
		for (utils.circuit.Camera camera : cameras)
		{
			if (!hasText(camera.getSegment()) || !hasText(camera.getFovStart()) || !hasText(camera.getFovEnd()))
				continue;
			int start = Math.max(0, segments.indexOf(segments.getSegmentFromName(camera.getFovStart().trim())));
			int end = Math.max(0, segments.indexOf(segments.getSegmentFromName(camera.getFovEnd().trim())));
			int i = start;
			do
			{
				owners[i] = camera.getName();
				i = (i + 1) % count;
			}
			while (i != end);
		}
		Set<String> filming = new HashSet<String>(java.util.Arrays.asList(owners));
		for (utils.circuit.Camera camera : cameras)
			if (hasText(camera.getSegment()) && hasText(camera.getFovStart()) && hasText(camera.getFovEnd())
				&& !filming.contains(camera.getName()))
				report.kind("camera-never-used").append("Camera " + camera.getName() + " is never used, because cameras later in the list cover its entire range ("
					+ camera.getFovStart() + " to " + camera.getFovEnd() + ")\n", properties("Cameras", camera.getName()));

		// the stretches no camera films, from the first segment of each
		if (cameras.isEmpty())
		{
			report.kind("no-cameras").append("No cameras. The game's TV views will show the cars from 120 m above the track.\n");
			return;
		}
		if (!filming.contains(null))
			return;
		if (filming.size() == 1)
		{
			report.kind("no-camera-covers").append("No camera covers any segment. The game's TV views will show the cars from 120 m above the track.\n");
			return;
		}
		for (int i = 0; i < count; i++)
		{
			if (owners[i] != null || owners[(i - 1 + count) % count] == null)
				continue;
			int last = i;
			while (owners[(last + 1) % count] == null)
				last = (last + 1) % count;
			String from = segments.get(i).getName(), to = segments.get(last).getName();
			report.kind("camera-gap").append("No camera covers " + (i == last ? "segment " + from : "segments " + from + " to " + to)
				+ ". The game's TV views will show the cars from 120 m above the track there.\n", segment(segments.get(i)));
		}
	}

	/**
	 * Checks where To Start puts a camera, as the game reads it: the camera's
	 * tab shows the same (CameraProperties.toStartProblem).
	 */
	private void checkCameraPlace(utils.circuit.Camera camera, SegmentVector segments)
	{
		Segment segment = hasText(camera.getSegment()) ? segments.getSegmentFromName(camera.getSegment().trim()) : null;
		double value = camera.getToStart();
		if (segment == null || Double.isNaN(value))
			return;
		boolean curve = !segment.getType().equals("str");
		// a camera made here is saved in degrees on a curve and without a unit on a straight
		String units = camera.isToStartUnitsKnown() ? camera.getToStartUnits() : curve ? "deg" : null;
		String problem = CameraProblems.toStartProblem(segment, value, units, trackContext.getGameType());
		if (problem != null)
			report.kind("camera-to-start").append("Camera " + camera.getName() + ": " + sentences(problem) + "\n");
	}

	/**
	 * A material name with a space, in an AC3D file: TORCS's loader reads the
	 * name with sscanf("%s rgb ..."), which stops at the space, so the material
	 * isn't set up but still counts, and a surface using it reads a material
	 * that was never made (grloadac.cpp, do_material and do_mat). CSR's and
	 * Speed Dreams' loaders and accc read the name up to its closing quote.
	 */
	private static final String	SPACE_PROBLEM	= "with a space in its name. TORCS can't read the name, and it may crash when it loads the track.";

	/**
	 * A default file the track includes (&amp;default-surfaces; or
	 * &amp;default-objects;) that isn't where the game reads it: the game, and
	 * trackgen, can't read the track at all (see TrackFolders.missingSharedFiles)
	 */
	private void checkSharedFiles()
	{
		String trackPath = Properties.getInstance().getPath();
		java.util.List<String> missing = TrackFolders.missingSharedFiles(trackContext.getLocalDirectory(), dataDirectory, trackPath, trackData);
		if (missing.isEmpty())
			return;
		String where = TrackFolders.isLocalTrack(trackContext.getLocalDirectory(), trackPath) ? "the data folder's data" + sep + "tracks"
			: "the data" + sep + "tracks folder three folders up from the track";
		report.kind("default-files-missing").append("The track includes the game's default " + (missing.size() == 2 ? "surfaces and objects" : missing.get(0).replace(".xml", ""))
			+ ", but there's no " + String.join(" or ", missing) + " in " + where
			+ ", so the game can't read the track. Restore " + (missing.size() == 2 ? "them" : "it") + " from the game's files.\n");
	}

	/** @return a message of more than one sentence with the last one's period, any other as it is */
	private static String sentences(String text)
	{
		return text.contains(". ") ? text + "." : text;
	}

	/** @return a number with at most 2 decimals, and none when it is whole */
	private static String format(double value)
	{
		String text = String.format(java.util.Locale.US, "%.2f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
		return "-0".equals(text) ? "0" : text;
	}

	private void checkPits()
	{
		Pits pits = trackData.getMainTrack().getPits();

		if (pits == null)
			return;

		boolean noSegments = !hasText(pits.getEntry()) && !hasText(pits.getStart()) && !hasText(pits.getEnd())
				&& !hasText(pits.getExit());

		// version 3 tracks only have pits with the pit type "track side"
		if (!noSegments && trackData.getHeader().getVersion() == 3 && pits.getStyle() != 1)
		{
			report.kind("pits-ignored").append("Pit segments are set, but a version 3 track only has pits when the pit type is \"track side\", so the game ignores them\n");
			return;
		}

		if (!noSegments)
		{
			SegmentVector segments = trackData.getSegments();

			if (!hasText(pits.getEntry()))
				report.kind("pit-missing").append("Pit entry is missing. Without it, the game has no pits.\n");
			else if (segments.getSegmentFromName(pits.getEntry()) == null)
				report.kind("pit-invalid").append("Invalid pit entry: " + pits.getEntry() + " isn't a segment, so the game has no pits\n");

			if (!hasText(pits.getStart()))
				report.kind("pit-missing").append("Pit start is missing. Without it, the game has no pits.\n");
			else if (segments.getSegmentFromName(pits.getStart()) == null)
				report.kind("pit-invalid").append("Invalid pit start: " + pits.getStart() + " isn't a segment, so the game has no pits\n");

			if (!hasText(pits.getEnd()))
				report.kind("pit-missing").append("Pit end is missing. Without it, the game has no pits.\n");
			else if (segments.getSegmentFromName(pits.getEnd()) == null)
				report.kind("pit-invalid").append("Invalid pit end: " + pits.getEnd() + " isn't a segment, so the game has no pits\n");

			if (!hasText(pits.getExit()))
				report.kind("pit-missing").append("Pit exit is missing. Without it, the game has no pits.\n");
			else if (segments.getSegmentFromName(pits.getExit()) == null)
				report.kind("pit-invalid").append("Invalid pit exit: " + pits.getExit() + " isn't a segment, so the game has no pits\n");

			String order = Pits.orderProblem(segments, pits.getEntry(), pits.getStart(), pits.getStartBuildings(),
				pits.getStopBuildings(), pits.getEnd(), pits.getExit(), trackContext.getGameType().hasPitOptions());
			if (order != null)
				report.kind("pit-order").append(order + "\n");

			// Speed Dreams and CSR: a buildings segment that isn't found is the pit start or end
			if (trackContext.getGameType().hasPitOptions())
			{
				if (hasText(pits.getStartBuildings()) && segments.getSegmentFromName(pits.getStartBuildings()) == null)
					report.kind("pit-buildings-invalid").append("Invalid pit start buildings: " + pits.getStartBuildings() + " isn't a segment, so the game uses the pit start\n");
				if (hasText(pits.getStopBuildings()) && segments.getSegmentFromName(pits.getStopBuildings()) == null)
					report.kind("pit-buildings-invalid").append("Invalid pit stop buildings: " + pits.getStopBuildings() + " isn't a segment, so the game uses the pit end\n");
			}

			// the games read any side but "right" as left
			if (!hasText(pits.getSide()))
				report.kind("pit-side-missing").append("Pit side is missing. The game uses the right side.\n");
			else if (!(pits.getSide().equals("left") || pits.getSide().equals("right")))
				report.kind("pit-side-invalid").append("Pit side \"" + pits.getSide() + "\" isn't valid (the game uses the left side)\n");
		}

		// the games only show a pit indicator with the pit type "no building"
		int indicator = pits.getIndicator();
		if (trackContext.getGameType().hasPitOptions() && trackData.getHeader().getVersion() != 3
			&& indicator != Integer.MAX_VALUE)
		{
			int style = pits.getStyle() == Integer.MAX_VALUE ? 1 : pits.getStyle();
			if (indicator < 1)
				report.kind("pit-indicator-invalid").append("Pit indicator " + indicator + " isn't valid. The game shows an indicator only for 1 (pit_indicator.ac) or higher (normal_pit_indicator.ac).\n");
			else if (style != 3)
				report.kind("pit-indicator-ignored").append("Pit indicator is set, but the game only shows it when the pit type is \"no building\"\n");
		}

		if (!noSegments)
		{
			checkPitCount();
			checkPitsOnCurves();
			checkPitsParallel();
			checkNoBuildingPitLane(pits);
			checkPitsEnd();
			checkPitsAtFinishLine();
		}
	}

	/**
	 * Trackgen starts the side textures anew at the finish line, so when the pits
	 * go across it the pit boxes' markings after the line only line up with the
	 * pits when the line is a whole number of pits from where they start. Not with
	 * CSR's experimental features (TrackContext.getPitsLineUpAtStart).
	 */
	private void checkPitsAtFinishLine()
	{
		String problem;
		try
		{
			utils.circuit.GameTrack track = utils.circuit.GameTrack.build(trackContext);
			utils.circuit.GameTrack.PitLayout layout = track == null ? null : track.pitPlaces();
			problem = layout == null ? null : layout.lineProblem();
		}
		catch (RuntimeException e)
		{
			return;
		}
		if (problem != null)
			report.kind("pits-not-fitted").append(problem + ": Fit Segments in the Pit properties moves the start of the pits (Apply and Ok also offer this)\n");
	}

	/**
	 * More pits than the editor shows (GameTrack.MAX_PITS): the pit length is far
	 * too short for the pit lane, or the pit lane far too long.
	 */
	private void checkPitCount()
	{
		utils.circuit.GameTrack.PitLayout layout;
		try
		{
			utils.circuit.GameTrack track = utils.circuit.GameTrack.build(trackContext);
			layout = track == null ? null : track.pitPlaces();
		}
		catch (RuntimeException e)
		{
			return;
		}
		if (layout == null || layout.fits <= utils.circuit.GameTrack.MAX_PITS)
			return;
		report.kind("pit-count").append(String.format(java.util.Locale.US, "The game places %,d pits, each %s m long. That's more than the editor shows (%,d). "
			+ "The pit length is too short for the pit lane, or the pit lane is too long.\n",
			layout.fits, Float.toString(layout.len), utils.circuit.GameTrack.MAX_PITS));
	}

	/** The last pit should end at the end of the stop buildings segment (the pit end in TORCS). */
	private void checkPitsEnd()
	{
		String problem;
		try
		{
			utils.circuit.GameTrack track = utils.circuit.GameTrack.build(trackContext);
			utils.circuit.GameTrack.PitLayout layout = track == null ? null : track.pitPlaces();
			problem = layout == null ? null : layout.endProblem();
		}
		catch (RuntimeException e)
		{
			return;
		}
		if (problem != null)
			report.kind("pits-not-fitted").append(problem + ": Fit Segments in the Pit properties fits the segments to the pits (Apply and Ok also offer this)\n");
	}

	/**
	 * The games measure a pit's place along its segment in meters, but read it as
	 * an angle in a curve, so what they draw for a pit in a curve (its building,
	 * door, low wall or indicator) is in the wrong place. Pit stops still work.
	 */
	private void checkPitsOnCurves()
	{
		utils.circuit.GameTrack.PitLayout layout;
		try
		{
			utils.circuit.GameTrack track = utils.circuit.GameTrack.build(trackContext);
			layout = track == null ? null : track.pitPlaces();
		}
		catch (RuntimeException e)
		{
			return;
		}
		// (CSR reads it as the angle it is: track4.cpp and trackgen since its fix)
		if (layout == null || layout.angles)
			return;
		// the pits in each curve, in order
		Map<String, java.util.List<Integer>> curves = new java.util.LinkedHashMap<String, java.util.List<Integer>>();
		for (int i = 0; i < layout.pits.size(); i++)
		{
			utils.circuit.GameTrack.Seg seg = layout.pits.get(i).seg;
			if (seg.type != utils.circuit.GameTrack.TR_STR)
				curves.computeIfAbsent(seg.name, k -> new java.util.ArrayList<Integer>()).add(i + 1);
		}
		if (curves.isEmpty())
			return;
		StringBuilder list = new StringBuilder();
		for (Map.Entry<String, java.util.List<Integer>> curve : curves.entrySet())
		{
			if (list.length() > 0)
				list.append("; ");
			java.util.List<Integer> numbers = curve.getValue();
			int first = numbers.get(0), last = numbers.get(numbers.size() - 1);
			list.append(curve.getKey()).append(first == last ? ": pit " + first : ": pits " + first + "-" + last);
		}
		report.kind("pits-on-curve").append("Pits on a curve (" + list + "): the game reads a pit's position along a curve as an angle, so it draws "
			+ "the buildings, doors, low walls, or indicators in the wrong place (pit stops still work)\n", segment(curves.keySet().iterator().next()));
	}

	/** how far the pit side's width may differ from the first pit's along the pits, in meters */
	private static final double	PIT_PARALLEL_TOLERANCE	= 0.01;

	/**
	 * The games assume the pits are parallel to the track: each pit is placed at
	 * the outer edge of the pit side (its border and side) where the pit starts,
	 * and laid along the track from there. So from the start of the first pit to
	 * the end of the last, the pit side should be the same width throughout: one
	 * that tapers, or changes width from one segment to the next, leaves pits off
	 * the pit lane's edge.
	 */
	private void checkPitsParallel()
	{
		utils.circuit.GameTrack.PitLayout layout;
		try
		{
			utils.circuit.GameTrack track = utils.circuit.GameTrack.build(trackContext);
			layout = track == null ? null : track.pitPlaces();
		}
		catch (RuntimeException e)
		{
			return;
		}
		if (layout == null || layout.pits.isEmpty())
			return;

		// the pit side's width at the start of the first pit
		utils.circuit.GameTrack.LocalPos firstPit = layout.pits.get(0);
		double reference = pitSideWidth(firstPit.seg, layout.side, firstPit.toStart);
		if (Double.isNaN(reference))
			return;

		// each pit's narrowest and widest pit side: the widths change linearly
		// along a step, so its ends and the steps' ends in between are enough
		double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
		Map<String, java.util.List<Integer>> segmentsWithPits = new java.util.LinkedHashMap<String, java.util.List<Integer>>();
		for (int i = 0; i < layout.pits.size(); i++)
		{
			utils.circuit.GameTrack.LocalPos pit = layout.pits.get(i);
			utils.circuit.GameTrack.Seg seg = pit.seg;
			double toStart = pit.toStart;
			double left = layout.len;
			double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
			boolean offEdge = false;
			for (int guard = 0; guard < 100000; guard++)
			{
				double end = Math.min(seg.length, toStart + left);
				for (double at : new double[] { toStart, end })
				{
					double width = pitSideWidth(seg, layout.side, at);
					if (Double.isNaN(width))
						continue;
					low = Math.min(low, width);
					high = Math.max(high, width);
				}
				left -= end - toStart;
				if (left <= 0.001)
					break;
				seg = seg.next;
				toStart = 0;
			}
			if (low > high)
				continue;
			if (Math.abs(low - reference) > PIT_PARALLEL_TOLERANCE || Math.abs(high - reference) > PIT_PARALLEL_TOLERANCE)
				offEdge = true;
			if (!offEdge)
				continue;
			min = Math.min(min, low);
			max = Math.max(max, high);
			segmentsWithPits.computeIfAbsent(pit.seg.name, k -> new java.util.ArrayList<Integer>()).add(i + 1);
		}
		if (segmentsWithPits.isEmpty())
			return;

		StringBuilder list = new StringBuilder();
		for (Map.Entry<String, java.util.List<Integer>> segment : segmentsWithPits.entrySet())
		{
			if (list.length() > 0)
				list.append("; ");
			java.util.List<Integer> numbers = segment.getValue();
			int first = numbers.get(0), last = numbers.get(numbers.size() - 1);
			list.append(segment.getKey()).append(first == last ? ": pit " + first : ": pits " + first + "-" + last);
		}
		String range = Math.abs(max - min) <= PIT_PARALLEL_TOLERANCE ? format(min) : format(min) + "-" + format(max);
		report.kind("pits-not-parallel").append("Pits not parallel to the track (" + list + "): the pit side (border and side) is " + format(reference)
			+ " m wide at the first pit but " + range + " m at these pits. The games assume the pits are parallel to the track, "
			+ "so these pits don't line up with the pit lane's edge.\n",
			segment(trackData.getSegments().getSegmentFromName(segmentsWithPits.keySet().iterator().next()),
				layout.side == utils.circuit.GameTrack.TR_RGT ? "Right" : "Left"));
	}

	/**
	 * @return how far the outer edge of the pit side (its border and side) is from
	 *         the edge of the road, toStart meters into the main segment (a length
	 *         also in a curve); NaN when the segment has no border or side there
	 */
	private static double pitSideWidth(utils.circuit.GameTrack.Seg main, int side, double toStart)
	{
		boolean right = side == utils.circuit.GameTrack.TR_RGT;
		double along = main.length > 0 ? Math.max(0, Math.min(1, toStart / main.length)) : 0;
		double width = 0;
		boolean any = false;
		utils.circuit.GameTrack.Seg e = right ? main.rside : main.lside;
		for (int guard = 0; e != null && guard < 2; guard++)
		{
			boolean ours = right ? e.type2 == utils.circuit.GameTrack.TR_RBORDER || e.type2 == utils.circuit.GameTrack.TR_RSIDE
				: e.type2 == utils.circuit.GameTrack.TR_LBORDER || e.type2 == utils.circuit.GameTrack.TR_LSIDE;
			if (!ours)
				break;
			width += e.startWidth + (e.endWidth - e.startWidth) * along;
			any = true;
			e = right ? e.rside : e.lside;
		}
		return any ? width : Double.NaN;
	}

	/**
	 * Speed Dreams and CSR don't count driving inside a curve's edge as cutting
	 * in the pit lane, from the pit entry to the pit exit, but only with track
	 * side pits: with "no building", a pit lane on the inside of a curve gets
	 * cutting penalties (from the Amateur skill level).
	 */
	private void checkNoBuildingPitLane(Pits pits)
	{
		if (!trackContext.getGameType().hasPitOptions() || trackData.getHeader().getVersion() == 3 || pits.getStyle() != 3)
			return;
		SegmentVector segments = trackData.getSegments();
		Segment entry = segments.getSegmentFromName(pits.getEntry());
		Segment exit = segments.getSegmentFromName(pits.getExit());
		if (entry == null || exit == null)
			return;
		// the side the pits are on: any side but "right" is left
		String inside = pits.getSide() == null || "right".equals(pits.getSide()) ? "rgt" : "lft";
		int from = segments.indexOf(entry), to = segments.indexOf(exit);
		StringBuilder list = new StringBuilder();
		Segment first = null;
		for (int i = from; ; i = (i + 1) % segments.size())
		{
			Segment segment = segments.get(i);
			if (inside.equals(segment.getType()))
			{
				if (first == null)
					first = segment;
				if (list.length() > 0)
					list.append(", ");
				list.append(segment.getName());
			}
			if (i == to)
				break;
		}
		if (list.length() > 0)
			report.kind("pit-lane-cutting").append("Pit lane on the inside of curves (" + list + "): with the pit type \"no building\" the game doesn't "
				+ "exempt the pit lane from the cutting rule, so cars using the pits there can be penalized for cutting\n", segment(first));
	}

	private void checkTrackHeight()
	{
		SegmentVector segments = trackData.getSegments();

		double width = trackData.getMainTrack().getValidWidth();

		double firstHeightStart = Double.NaN;
		double previousHeightEnd = Double.NaN;

		double firstHeightStartLeft = Double.NaN;
		double firstHeightStartRight = Double.NaN;
		double previousHeightEndLeft = Double.NaN;
		double previousHeightEndRight = Double.NaN;

		for (int i = 0; i < segments.size(); i++)
		{
			Segment segment = segments.get(i);
			report.about(segment(segment));

			String	segmentInfo = "Segment " + segment.getName() + " : ";

			double heightStart = segment.getHeightStart();
			boolean hasHeightStart = !Double.isNaN(heightStart);

			double heightStartLeft = segment.getHeightStartLeft();
			boolean hasHeightStartLeft = !Double.isNaN(heightStartLeft);

			double heightStartRight = segment.getHeightStartRight();
			boolean hasHeightStartRight = !Double.isNaN(heightStartRight);

			boolean hasHeightStartLeftRight = hasHeightStartLeft && hasHeightStartRight;
			boolean hasBankingStartFromHeights = hasHeightStartLeftRight && heightStartLeft != heightStartRight;

			double bankingStart = segment.getBankingStart();
			boolean hasBankingStart = !Double.isNaN(bankingStart);

			if (hasHeightStart && (hasHeightStartLeft || hasHeightStartRight))
			{
				report.kind("height-twice").append(segmentInfo + "sets Height Start together with Height Start Left or Right. Use one or the other.\n");
			}

			// Track should start at an elevation of 0.0.
			if (i == 0)
			{
				firstHeightStart = heightStart;
				firstHeightStartLeft = heightStartLeft;
				firstHeightStartRight = heightStartRight;

				if (hasHeightStartLeft && hasHeightStartRight)
				{
					double centerHeight = (heightStartLeft + heightStartRight) / 2.0;

					if (centerHeight != 0.0)
					{
						// disabled because many tracks don't start at 0 because of banking
						// or because they use the actual elevation
						//report.kind("height-start").append(segmentInfo + "Track height at start should be 0. Actual height: " + centerHeight +"\n");
					}
				}
			}

			if (hasBankingStart && hasBankingStartFromHeights)
			{
				report.kind("banking-twice").append(segmentInfo + "sets a banking start angle, and its left and right start heights also define a banking\n");

				double bankingFromHeights = Math.toDegrees(Math.atan2(heightStartLeft - heightStartRight, width));

				if (bankingStart != bankingFromHeights)
				{
					report.kind("banking-mismatch").append(segmentInfo + "Banking start (" + bankingStart + ") doesn't match the banking from the heights (" + bankingFromHeights + ")\n");
				}
			}

			double heightEnd = segment.getHeightEnd();
			boolean hasHeightEnd = !Double.isNaN(heightEnd);

			double heightEndLeft = segment.getHeightEndLeft();
			boolean hasHeightEndLeft = !Double.isNaN(heightEndLeft);

			double heightEndRight = segment.getHeightEndRight();
			boolean hasHeightEndRight = !Double.isNaN(heightEndRight);

			boolean hasHeightEndLeftRight = hasHeightEndLeft && hasHeightEndRight;
			boolean hasBankingEndFromHeights = hasHeightEndLeftRight && heightEndLeft != heightEndRight;

			double bankingEnd = segment.getBankingEnd();
			boolean hasBankingEnd = !Double.isNaN(bankingEnd);

			if (hasHeightEnd && (hasHeightEndLeft || hasHeightEndRight))
			{
				report.kind("height-twice").append(segmentInfo + "sets Height End together with Height End Left or Right. Use one or the other.\n");
			}

			if (hasBankingEnd && hasBankingEndFromHeights)
			{
				report.kind("banking-twice").append(segmentInfo + "sets a banking end angle, and its left and right end heights also define a banking\n");

				double bankingFromHeights = Math.toDegrees(Math.atan2(heightEndLeft - heightEndRight, width));

				if (bankingEnd != bankingFromHeights)
				{
					report.kind("banking-mismatch").append(segmentInfo + "Banking end (" + bankingEnd + ") doesn't match the banking from the heights (" + bankingFromHeights + ")\n");
				}
			}

			double grade = segment.getGrade();
			boolean hasGrade = !Double.isNaN(grade);

			if (hasGrade && hasHeightEndLeftRight)
			{
				if (hasBankingEndFromHeights)
				{
					report.kind("grade-and-heights").append(segmentInfo + "sets a grade, and its left and right end heights also define the end height and banking\n");
				}
				else
				{
					report.kind("grade-and-heights").append(segmentInfo + "sets both a grade and left and right end heights\n");
				}
			}

			Segment previous = segment.previousShape;
			Segment next = segment.nextShape;

			if (previous != null && hasHeightStartLeftRight)
			{
				if (!Double.isNaN(previousHeightEndLeft) && previousHeightEndLeft != heightStartLeft)
				{
					report.kind("height-mismatch").append(segmentInfo + "Previous segment's left end height (" + previousHeightEndLeft + ") doesn't match this segment's left start height (" + heightStartLeft + ")\n");
				}

				if (!Double.isNaN(previousHeightEnd) && previousHeightEnd != heightStartLeft)
				{
					report.kind("height-mismatch").append(segmentInfo + "Previous segment's end height (" + previousHeightEnd + ") doesn't match this segment's left start height (" + heightStartLeft + ")\n");
				}

				if (!Double.isNaN(previousHeightEndRight) && previousHeightEndRight != heightStartRight)
				{
					report.kind("height-mismatch").append(segmentInfo + "Previous segment's right end height (" + previousHeightEndRight + ") doesn't match this segment's right start height (" + heightStartRight + ")\n");
				}

				if (!Double.isNaN(previousHeightEnd) && previousHeightEnd != heightStartRight)
				{
					report.kind("height-mismatch").append(segmentInfo + "Previous segment's end height (" + previousHeightEnd + ") doesn't match this segment's right start height (" + heightStartRight + ")\n");
				}
			}
			else if (previous != null && hasHeightStart)
			{
				if (!Double.isNaN(previousHeightEndLeft) && previousHeightEndLeft != heightStart)
				{
					report.kind("height-mismatch").append(segmentInfo + "Previous segment's left end height (" + previousHeightEndLeft + ") doesn't match this segment's start height (" + heightStart + ")\n");
				}

				if (!Double.isNaN(previousHeightEndRight) && previousHeightEndRight != heightStart)
				{
					report.kind("height-mismatch").append(segmentInfo + "Previous segment's right end height (" + previousHeightEndRight + ") doesn't match this segment's start height (" + heightStart + ")\n");
				}

				if (!Double.isNaN(previousHeightEnd) && previousHeightEnd != heightStart)
				{
					report.kind("height-mismatch").append(segmentInfo + "Previous segment's end height (" + previousHeightEnd + ") doesn't match this segment's start height (" + heightStart + ")\n");
				}
			}
			else if (next == null && hasHeightEndLeftRight)
			{
				if (!Double.isNaN(firstHeightStartLeft) && firstHeightStartLeft != heightEndLeft)
				{
					report.kind("height-lap-mismatch").append(segmentInfo + "Left end height (" + heightEndLeft + ") doesn't match the first segment's left start height (" + firstHeightStartLeft + ")\n");
				}

				if (!Double.isNaN(firstHeightStart) && firstHeightStart != heightEndLeft)
				{
					report.kind("height-lap-mismatch").append(segmentInfo + "Left end height (" + heightEndLeft + ") doesn't match the first segment's start height (" + firstHeightStart + ")\n");
				}

				if (!Double.isNaN(firstHeightStartRight) && firstHeightStartRight != heightEndRight)
				{
					report.kind("height-lap-mismatch").append(segmentInfo + "Right end height (" + heightEndRight + ") doesn't match the first segment's right start height (" + firstHeightStartRight + ")\n");
				}

				if (!Double.isNaN(firstHeightStart) && firstHeightStart != heightEndRight)
				{
					report.kind("height-lap-mismatch").append(segmentInfo + "Right end height (" + heightEndRight + ") doesn't match the first segment's start height (" + firstHeightStart + ")\n");
				}
			}
			else if (next == null && hasHeightEnd)
			{
				if (!Double.isNaN(firstHeightStartLeft) && firstHeightStartLeft != heightEnd)
				{
					report.kind("height-lap-mismatch").append(segmentInfo + "End height (" + heightEnd + ") doesn't match the first segment's left start height (" + firstHeightStartLeft + ")\n");
				}

				if (!Double.isNaN(firstHeightStartRight) && firstHeightStartRight != heightEnd)
				{
					report.kind("height-lap-mismatch").append(segmentInfo + "End height (" + heightEnd + ") doesn't match the first segment's right start height (" + firstHeightStartRight + ")\n");
				}

				if (!Double.isNaN(firstHeightStart) && firstHeightStart != heightEnd)
				{
					report.kind("height-lap-mismatch").append(segmentInfo + "End height (" + heightEnd + ") doesn't match the first segment's start height (" + firstHeightStart + ")\n");
				}
			}

			previousHeightEnd = heightEnd;
			previousHeightEndLeft = heightEndLeft;
			previousHeightEndRight = heightEndRight;
		}
		checkTrackEndHeight(segments);
	}

	/**
	 * The end of the last segment meets the start of the first. When the file
	 * gives both heights, checkTrackHeight compares them; otherwise the missing
	 * one is worked out as the game does: from the last grade, or kept from the
	 * segment before, and the track starts at 0.
	 */
	private void checkTrackEndHeight(SegmentVector segments)
	{
		if (segments.isEmpty())
			return;
		Segment first = segments.get(0);
		Segment last = segments.get(segments.size() - 1);
		boolean lastGiven = last.hasHeightEnd() || (last.hasHeightEndLeft() && last.hasHeightEndRight());
		boolean firstGiven = first.hasHeightStart() || first.hasHeightStartLeft() || first.hasHeightStartRight();
		if (lastGiven && firstGiven)
			return;

		trackData.calculateSegmentValues(trackContext);
		double endLeft = last.getCalculatedHeightEndLeft();
		double endRight = last.getCalculatedHeightEndRight();
		double startLeft = first.getCalculatedHeightStartLeft();
		double startRight = first.getCalculatedHeightStartRight();
		// a millimetre: the heights worked out add up lengths and grades
		double tolerance = 0.001;
		if (Double.isNaN(endLeft) || Double.isNaN(endRight) || Double.isNaN(startLeft) || Double.isNaN(startRight)
			|| (Math.abs(endLeft - startLeft) <= tolerance && Math.abs(endRight - startRight) <= tolerance))
			return;

		report.kind("height-end-mismatch").append("Segment " + last.getName() + " : end height " + heights(endLeft, endRight)
			+ (lastGiven ? "" : " (calculated, because none is set)") + " doesn't match the start of the first segment "
			+ first.getName() + " " + heights(startLeft, startRight)
			+ (firstGiven ? "" : " (no start height is set, so it starts at 0)") + "\n", segment(last));
	}

	/** @return one height when both sides have it, else left and right */
	private static String heights(double left, double right)
	{
		if (Math.abs(left - right) <= 0.001)
			return format((left + right) / 2);
		return "left " + format(left) + " right " + format(right);
	}

	private void checkGraphic()
	{
		String image = trackData.getGraphic().getBackgroundImage();
		if (hasText(image))
			checkTrackTexture("Graphic Background Image ", image);
	}

	/**
	 * The pictures the game's track menu shows, from the track's folder, named
	 * after the folder. TORCS shows the map &lt;name&gt;.png (a PNG), and nothing
	 * without it. Speed Dreams and CSR show outline.png, and a preview,
	 * &lt;name&gt;.jpg or else &lt;name&gt;.png; without them they show their own
	 * placeholders. None is needed to race on the track.
	 */
	private void checkMenuImages()
	{
		String path = Properties.getInstance().getPath();
		if (path == null || path.isEmpty() || !new File(path).isDirectory())
			return;
		File folder = new File(path);
		String name = folder.getAbsoluteFile().getName();
		// the game's name as a possessive: Speed Dreams', TORCS's
		String gameName = trackContext.getGameType().getName();
		String game = gameName + (gameName.endsWith("s") ? "'" : "'s");
		if (trackContext.getGameType() == GameType.TORCS)
		{
			checkMenuImage(new File(folder, name + ".png"), "Menu map", game + " track menu shows no map of the track");
			return;
		}
		checkMenuImage(new File(folder, "outline.png"), "Menu outline", game + " track menu shows a placeholder instead of the track's outline");
		File jpg = new File(folder, name + ".jpg");
		File png = new File(folder, name + ".png");
		if (jpg.exists())
			checkMenuImage(jpg, "Menu preview", game + " track menu shows a placeholder picture");
		else if (png.exists())
			checkMenuImage(png, "Menu preview", game + " track menu shows a placeholder picture");
		else
			report.kind("menu-image-missing").append("Menu preview " + jpg.getName() + " or " + png.getName() + " isn't in the track's folder, so " + game
				+ " track menu shows a placeholder picture\n");
	}

	/** Reports a picture of the track menu that isn't in the track's folder or can't be read */
	private void checkMenuImage(File file, String what, String without)
	{
		if (!file.isFile())
		{
			report.kind("menu-image-missing").append(what + " " + file.getName() + " isn't in the track's folder, so " + without + "\n");
			return;
		}
		BufferedImage image = null;
		try
		{
			image = ImageIO.read(file);
		}
		catch (Exception e)
		{
		}
		if (image == null)
		{
			String type = file.getName().endsWith(".jpg") ? "jpg" : "png";
			report.kind("menu-image-invalid").append(what + " " + file.getName() + " can't be read: it isn't a valid " + type + " image, so " + without + "\n");
		}
	}

	/** The AC3D files the game shows the track with: the track's own, and CSR's for each kind of object */
	private void checkGraphic3D()
	{
		Graphic graphic = trackData.getGraphic();
		checkGraphic3DFile("Description", graphic.getDescription());
		if (trackContext.getGameType().hasTypeObjectFiles())
		{
			checkGraphic3DFile("Terrain", graphic.getTerrainObjects());
			checkGraphic3DFile("Road", graphic.getRoadObjects());
			checkGraphic3DFile("Road2", graphic.getRoad2Objects());
			checkGraphic3DFile("Trees", graphic.getTreesObjects());
			checkGraphic3DFile("Building", graphic.getBuildingObjects());
			checkGraphic3DFile("House", graphic.getHouseObjects());
			checkGraphic3DFile("Cars", graphic.getCarsObjects());
			checkGraphic3DFile("Truck", graphic.getTruckObjects());
			checkGraphic3DFile("Tribunes", graphic.getTribunesObjects());
			checkGraphic3DFile("Pub", graphic.getPubObjects());
			checkGraphic3DFile("Decors", graphic.getDecorsObjects());
			checkGraphic3DFile("Water", graphic.getWaterObjects());
			checkGraphic3DFile("Grass", graphic.getGrassObjects());
			checkGraphic3DFile("Sand", graphic.getSandObjects());
			checkGraphic3DFile("Rock", graphic.getRockObjects());
			checkGraphic3DFile("Curb", graphic.getCurbObjects());
			checkGraphic3DFile("Fence", graphic.getFenceObjects());
			checkGraphic3DFile("Barrier", graphic.getBarrierObjects());
			checkGraphic3DFile("Wall", graphic.getWallObjects());
			checkGraphic3DFile("Environment", graphic.getEnvironmentObjects());
		}
	}

	private void checkGraphic3DFile(String what, String file)
	{
		if (hasText(file) && !reportFullPath("Graphic 3D " + what + " file", file, "the track's folder", false, trackContext.getTrackFolders())
			&& findFile(file, trackContext.getTrackFolders()) == null)
			report.kind("graphic-3d-missing").append("Graphic 3D " + what + " file " + file + " not found\n");
	}

	private void checkTrackLights()
	{
		Vector<TrackLight> lightData = trackData.getTrackLights();

		for (int i = 0; i < lightData.size(); i++)
		{
			TrackLight light = lightData.get(i);
			report.about(properties("Lights", light.getName()));

			checkLightTexture("Track Lights " + light.getName() + " Texture On", light.getTextureOn());
			checkLightTexture("Track Lights " + light.getName() + " Texture Off", light.getTextureOff());
		}
	}

	/**
	 * A texture of the track's own, like an environment map or the background
	 * image, is usually in the track's folder: one that isn't is reported even
	 * when the game's data folder isn't set, so data/textures can't be searched.
	 */
	private void checkTrackTexture(String description, String texture)
	{
		checkTexture(description, texture, true);
		if (hasText(texture) && !isFullPath(texture) && (dataDirectory == null || dataDirectory.isEmpty())
			&& findFile(texture, Properties.getInstance().getPath()) == null)
		{
			report.kind("texture-not-in-folder").append(description + " texture " + texture
				+ " isn't in the track's folder (set the game's data folder in Preferences to look in data/textures too)\n");
		}
	}

	/**
	 * @return whether .rgb textures should be converted to png: only for Speed
	 *         Dreams and CSR, TORCS tracks use .rgb
	 */
	private boolean wantsPng()
	{
		return trackContext.getGameType() != GameType.TORCS;
	}

	/**
	 * A light needs no texture: it has no image then. The game's tracks name
	 * light textures from the game's data folder, like
	 * data/textures/start-light-red.png, so a path isn't a problem here.
	 */
	private void checkLightTexture(String description, String texture)
	{
		if (!hasText(texture))
			return;

		if (isFullPath(texture))
		{
			// the game loads it from where it is: on this computer only
			String use = nameIn(texture, dataDirectory);
			report.kind("texture-full-path").append(description + " texture " + texture + " is a full path, so the track only works on this computer. "
				+ "The game loads light textures from the data folder. " + (use != null ? "Use " + use + " instead."
					: "Put the file in its data" + sep + "textures folder and use data/textures/" + new File(texture).getName() + ".") + "\n");
		}
		// the game loads it from its data folder; without it, it can't be found
		else if (hasText(dataDirectory) && TrackFolders.findLightTexture(trackContext, texture) == null)
		{
			report.kind("texture-missing").append(description + " texture " + texture + " not found\n");
		}

		if (texture.endsWith(".rgb") && wantsPng())
		{
			report.kind("texture-to-png").append(description + " texture " + texture + PNG_MESSAGE + "\n");
		}

		String format = trackContext.getGameType().textureFormatProblem(texture);
		if (format != null)
		{
			report.kind("texture-format").append(description + " texture " + texture + ": " + format + "\n");
		}
	}
	private void checkEnvironmentMapping()
	{
		Vector<EnvironmentMapping>	envMaps = trackData.getGraphic().getEnvironmentMapping();

		for (int i = 0; i < envMaps.size(); i++)
		{
			String texture = envMaps.get(i).getEnvMapImage();
			report.about(properties("Env Map", envMaps.get(i).getName()));
			checkTrackTexture("Environment Map " + envMaps.get(i).getName(), texture);
		}
	}

	/**
	 * Trackgen compares the first 8 characters, so interior2 is interior.
	 *
	 * @param data an AC3D object's data
	 * @return whether trackgen uses the object as an interior or exterior relief
	 */
	private static boolean isReliefData(String data)
	{
		return data.startsWith("interior") || data.startsWith("exterior");
	}

	/**
	 * Counts the lines trackgen uses as reliefs: lines in an object with
	 * interior or exterior data, or anywhere under one.
	 *
	 * @param object the object to count from
	 * @param inRelief whether a parent has interior or exterior data
	 * @param torcs whether any data counts (TORCS treats it as exterior)
	 * @return the number of objects with relief lines
	 */
	private static int countReliefLines(Ac3dObject object, boolean inRelief, boolean torcs)
	{
		String data = object.getData();

		if (data != null && (torcs || isReliefData(data)))
		{
			inRelief = true;
		}

		int count = 0;

		if (inRelief)
		{
			for (Ac3dSurface surface : object.getSurfaces())
			{
				if (surface.isOpenLine() || surface.isClosedLine())
				{
					count++;
					break;
				}
			}
		}

		for (Ac3dObject kid : object.getKids())
		{
			count += countReliefLines(kid, inRelief, torcs);
		}

		return count;
	}

	/**
	 * CSR's experimental road surface settings (Terrain Generation's road lanes, step
	 * spacing, min step and texture along): values the editor's 3D view (and CSR's trackgen
	 * when it reads them) can't use or won't use as meant.
	 */
	private void checkRoadSurface()
	{
		if (!trackContext.getCarsSportsRacing())
			return;
		utils.circuit.TerrainGeneration terrain = trackData.getGraphic().getTerrainGeneration();
		Subject where = properties("Terrain", "Road Surface");
		String spacing = terrain.getStepSpacing();
		if (spacing != null && !spacing.equals(utils.circuit.TerrainGeneration.STEP_SPACING_OUTSIDE)
			&& !spacing.equals(utils.circuit.TerrainGeneration.STEP_SPACING_EACH_LINE))
			report.kind("road-step-spacing").append("Terrain Generation step spacing \"" + spacing + "\" isn't \"outside\" or \"each line\": the 3D view uses outside.\n", where);
		String along = terrain.getTextureAlong();
		if (along != null && !along.equals(utils.circuit.TerrainGeneration.TEXTURE_ALONG_CENTER_LINE)
			&& !along.equals(utils.circuit.TerrainGeneration.TEXTURE_ALONG_EACH_LINE))
			report.kind("road-texture-along").append("Terrain Generation texture along \"" + along + "\" isn't \"center line\" or \"each line\": the 3D view uses center line.\n", where);
		double minStep = terrain.getMinStep();
		if (!Double.isNaN(minStep) && !(minStep > 0))
			report.kind("road-min-step").append("Terrain Generation min step " + minStep + " must be greater than 0: the 3D view uses no minimum.\n", where);
		int lanes = terrain.getRoadLanes();
		if (lanes == Integer.MAX_VALUE)
			return;
		if (lanes < 1)
		{
			report.kind("road-lanes").append("Terrain Generation road lanes " + lanes + " must be 1 or more: the 3D view builds the road between its edges.\n", where);
			return;
		}
		int most = utils.circuit.TerrainGeneration.MAX_ROAD_LANES;
		if (lanes > most)
			report.kind("road-lanes").append("Terrain Generation road lanes " + lanes + " is more than " + most + ": the 3D view builds " + most + ".\n", where);
		if (lanes > 1 && lanes % 2 != 0)
			report.kind("road-lanes").append("Terrain Generation road lanes " + lanes + " is odd: the middle of the road isn't on a line between two lanes, "
				+ "so a line painted down the middle bends where the road's width changes. Make it even.\n", where);
		if (lanes > 1)
		{
			// the narrowest the road is, for the narrowest lane
			utils.circuit.GameTrack track;
			try
			{
				track = utils.circuit.GameTrack.build(trackContext);
			}
			catch (RuntimeException e)
			{
				return;
			}
			if (track == null)
				return;
			float narrowest = Float.MAX_VALUE;
			for (utils.circuit.GameTrack.Seg seg : track.segs)
				narrowest = Math.min(narrowest, Math.min(seg.startWidth, seg.endWidth));
			float lane = narrowest / Math.min(lanes, most);
			if (lane < 1.0f)
				report.kind("road-lanes").append(String.format(java.util.Locale.ROOT, "Terrain Generation road lanes %d makes lanes %.2f m wide where the road is "
					+ "narrowest (%.1f m): that many lanes add triangles for no gain. A lane of 1 to 3 m is plenty.\n", lanes, lane, narrowest), where);
		}
	}

	private void checkTerrainGeneration()
	{
		checkRoadSurface();

		// accc's -d1, -d2 and -d3 (Export ACC)
		String groups = trackData.getGraphic().getTerrainGeneration().getAccGroupDistanceProblem();
		if (groups != null)
			report.kind("acc-groups").append("Terrain Generation ACC " + groups + ". Export ACC won't run accc until they rise from group 1 to group 3.\n",
				properties("Terrain", "ACC"));

		// TORCS trackgen stops with an error for these
		if (trackContext.getGameType().hasTorcsTrackgenKeys())
		{
			double gap = trackData.getGraphic().getTerrainGeneration().getCrossingBridgeSocketGap();
			double thickness = trackData.getGraphic().getTerrainGeneration().getCrossingBridgeThickness();
			if (!Double.isNaN(gap) && (Double.isInfinite(gap) || gap < 0))
				report.kind("bridge-socket-gap").append("Terrain Generation crossing bridge socket gap " + gap + " can't be negative. Trackgen will stop.\n", properties("Terrain", "Bridges"));
			if (!Double.isNaN(thickness) && (Double.isInfinite(thickness) || thickness <= 0))
				report.kind("bridge-thickness").append("Terrain Generation crossing bridge thickness " + thickness + " must be greater than 0. Trackgen will stop.\n", properties("Terrain", "Bridges"));
		}

		String reliefFile = trackData.getGraphic().getTerrainGeneration().getReliefFile();

		if (reliefFile != null && !reliefFile.isEmpty())
		{
			// like trackgen, in the track's folder only
			File file;
			try
			{
				file = trackFolderFile(reliefFile);
			}
			catch (java.nio.file.InvalidPathException e)
			{
				file = null;
			}

			if (file == null || !file.exists())
			{
				report.kind("relief-missing").append("Terrain Generation relief file " + reliefFile + " not found" + notFoundReason(reliefFile, false) + "\n");
			}
			else
			{
				Ac3d ac3dFile = new Ac3d();

				try
				{
					ac3dFile.read(file);

					for (Ac3dMaterial material : ac3dFile.getMaterials())
					{
						String name = material.getName();

						// only TORCS's AC3D loader can't read a quoted name with a space (see SPACE_PROBLEM)
						if (name != null && name.contains(" ") && trackContext.getGameType() == GameType.TORCS)
						{
							report.kind("relief-material").append("Terrain Generation relief file " + reliefFile + " has a material, \"" + name + "\", " + SPACE_PROBLEM + "\n");
						}
					}

					Ac3dObject root = ac3dFile.getRoot();
					boolean torcs = trackContext.getGameType() == GameType.TORCS;

					if (root == null || countReliefLines(root, false, torcs) == 0)
					{
						report.kind("relief-no-lines").append("Terrain Generation relief file " + reliefFile + " : no interior or exterior lines\n");
					}

					// the lines trackgen uses, for where they cross the terrain's edge or each other
					java.util.List<Ac3dObject> lines = new java.util.ArrayList<Ac3dObject>();

					if (root != null && "world".equals(root.getType()))
					{
						for (int i = 0; i < root.getKids().size(); i++)
						{
							Ac3dObject object = root.getKids().get(i);

							if ("poly".equals(object.getType()))
							{
								String data = object.getData();

								if (data != null && (isReliefData(data) || torcs))
									lines.add(object);

								if (data == null)
								{
									report.kind("relief-line").append("Terrain Generation relief file " + reliefFile + " line " + object.getLinenum() + " : missing interior or exterior data\n");
								}
								else if (!isReliefData(data))
								{
									// TORCS trackgen puts everything that isn't interior in the exterior list
									String result = torcs ? "treated as exterior by" : "ignored by";

									report.kind("relief-line").append("Terrain Generation relief file " + reliefFile + " line " + object.getLinenum() + " : expected interior or exterior data but found " + data + ", " + result + " " + trackContext.getGameType().getShortName() + " trackgen\n");
								}

								// sd2-trackgen expects borders and holes to be closed line and generates bad terrain when using line and duplicate vertices
								for (int j = 0; j < object.getSurfaces().size(); j++)
								{
									Ac3dSurface	surface = object.getSurfaces().get(j);

									if (surface.isOpenLine())
									{
										double[] firstVertex = object.getVertices().get(0);
										double[] lastVertex = object.getVertices().get(object.getVertices().size() - 1);

										if (firstVertex[0] == lastVertex[0] && firstVertex[1] == lastVertex[1] && firstVertex[2] == lastVertex[2])
										{
											report.kind("relief-line").append("Terrain Generation relief file " + reliefFile + " line " + object.getLinenum() + " : a line whose first and last vertices are the same\n");
										}
									}
								}
							}
						}

						checkReliefCrossings(reliefFile, lines);
					}
				}
				catch (Ac3dException e)
				{
					report.kind("relief-line").append("Terrain Generation relief file " + reliefFile + " line " + e.getLineNumber() + " : " + e.getLocalizedMessage() + "\n");
				}
				catch (Exception e)
				{
					report.kind("relief-unreadable").append("Terrain Generation relief file " + utils.circuit.Reliefs.problem(reliefFile, e) + "\n");
				}
			}
		}

		String elevationFile = trackData.getGraphic().getTerrainGeneration().getElevationMap();

		if (elevationFile != null && !elevationFile.isEmpty())
		{
			if (findFile(elevationFile, Properties.getInstance().getPath()) == null)
			{
				report.kind("elevation-map-missing").append("Terrain Generation elevation file " + elevationFile + " not found" + notFoundReason(elevationFile, false) + "\n");
			}
		}

		// only Speed Dreams trackgen reads the tiled file
		String tiledFile = trackData.getGraphic().getTerrainGeneration().getTiledFile();

		if (trackContext.getGameType().hasTiledFile() && tiledFile != null && !tiledFile.isEmpty())
		{
			if (findFile(tiledFile, Properties.getInstance().getPath()) == null)
			{
				report.kind("tiled-map-missing").append("Terrain Generation tiled file " + tiledFile + " not found" + notFoundReason(tiledFile, false) + "\n");
			}
		}

		// get colors from image files
		Vector<ObjectMap>	objectMaps = trackData.getObjectMaps();
		Set<Integer>		colors = new HashSet<Integer>();

		for (int i = 0; i < objectMaps.size(); i++)
		{
			ObjectMap objectMap = objectMaps.get(i);
			report.about(properties("Terrain", "Object Maps", objectMap.getName()));
			String objectMapName = objectMap.getName();
			String objectMapFile = objectMap.getObjectMap();

			if (!hasText(objectMapName))
			{
				report.kind("object-map-no-name").append("Terrain Generation object map " + (i + 1) + " is missing a name\n");
				objectMapName = (i + 1) + "";
			}

			if (!hasText(objectMapFile))
			{
				report.kind("object-map-no-file").append("Terrain Generation object map " + objectMapName + " is missing a file name\n");
			}
			else
			{
				File file;
				try
				{
					// like trackgen, in the track's folder, with any folder in the name from there
					Paths.get(objectMapFile);
					file = trackFolderFile(objectMapFile);
				}
				catch (java.nio.file.InvalidPathException e)
				{
					// a name with characters the file system doesn't allow
					report.kind("object-map-file-name").append("Terrain Generation object map " + objectMapName + " file " + objectMapFile + " isn't a valid file name\n");
					continue;
				}

				if (file == null || !file.exists())
				{
					report.kind("object-map-missing").append("Terrain Generation object map file " + objectMapFile + " not found" + notFoundReason(objectMapFile, false) + "\n");
				}
				else
				{
					colors.addAll(objectMap.getColors());

					// trackgen spreads an image of any size over the terrain, but only reads PNG
					if (!isPng(file))
					{
						report.kind("object-map-not-png").append("Terrain Generation object map " + objectMapName + " file " + objectMapFile
							+ " isn't a PNG image: trackgen only reads PNG object maps, so it places none of its objects\n");
					}
					else if (objectMap.getImageWidth() <= 0 || objectMap.getImageHeight() <= 0)
					{
						report.kind("object-map-unreadable").append("Terrain Generation object map " + objectMapName + " file " + objectMapFile
							+ " couldn't be read when the track was opened, so the map has no objects and saving won't overwrite the file\n");
					}
				}
			}
		}

		Set<Integer> definedColors = new HashSet<Integer>();
		// the object each color places: the track's own, else the default one
		Map<Integer, String> colorNames = new HashMap<Integer, String>();

		report.about(properties("Terrain"));

		// get defined colors from track objects
		for (int i = 0; i < trackData.getObjects().size(); i++)
		{
			int color = trackData.getObjects().get(i).getColor();

			if (color == Integer.MAX_VALUE)
			{
				report.kind("object-no-color").append("Track object " + (i + 1) + " is missing a color\n", properties("Objects", trackData.getObjects().get(i).getName()));
			}
			else
			{
				definedColors.add(color);
				colorNames.putIfAbsent(color, trackData.getObjects().get(i).getName());
			}
		}

		// get defined colors from default objects
		for (int i = 0; i < defaultObjects.size(); i++)
		{
			int color = defaultObjects.get(i).getColor();

			if (color == Integer.MAX_VALUE)
			{
				report.kind("object-no-color").append("Default object " + (i + 1) + " is missing a color\n", NONE);
			}
			else
			{
				definedColors.add(color);
				colorNames.putIfAbsent(color, defaultObjects.get(i).getName());
			}
		}

		// check for undefined image colors
		Iterator<Integer> colorsIterator = colors.iterator();

		while (colorsIterator.hasNext())
		{
			int color = colorsIterator.next();

			if (!definedColors.contains(color))
			{
				report.kind("object-color-undefined").append("No object is defined for color " + String.format("0x%06X", color) + "\n", properties("Objects"));
			}
		}

		// check for big pixels: only for the objects' colors, as trackgen places
		// nothing for the others (a map's background or fill, said once above)
		colorsIterator = colors.iterator();

		while (colorsIterator.hasNext())
		{
			int color = colorsIterator.next();
			if (!definedColors.contains(color))
				continue;
			Set<Point> pixels = new HashSet<Point>();

			for (int i = 0; i < objectMaps.size(); i++)
			{
				Vector<ObjShapeObject>	objects = objectMaps.get(i).getObjects();

				for (int j = 0; j < objects.size(); j++)
				{
					ObjShapeObject object = objects.get(j);

					if (object.getRGB() == color)
					{
						Point pixel = new Point(object.getImageX(), object.getImageY());

						if (pixels.contains(pixel))
						{
							report.kind("object-color-twice").append("Duplicate objects for color " + String.format("0x%06X", color) +
									" at " + object.getImageX() + ", " + object.getImageY() + "\n", properties("Terrain", "Object Maps"));
						}
						else
						{
							pixels.add(pixel);
						}
					}
				}
			}

			// one message a color: a blob of pixels is many objects in a clump, however big
			int adjacent = 0;
			Point first = null;
			Iterator<Point> pixelsIterator = pixels.iterator();

			while (pixelsIterator.hasNext())
			{
				Point pixel = pixelsIterator.next();

				if (pixels.contains(new Point(pixel.x + 1, pixel.y)) || pixels.contains(new Point(pixel.x, pixel.y + 1)))
				{
					adjacent++;
					// the top left one, so the message is the same each time
					if (first == null || pixel.y < first.y || (pixel.y == first.y && pixel.x < first.x))
						first = pixel;
				}
			}
			if (adjacent > 0)
			{
				String name = colorNames.get(color);
				report.kind("object-pixels-adjacent").append("Adjacent pixels for object color " + String.format("0x%06X", color) + (name == null ? "" : " (" + name + ")")
					+ ": " + adjacent + (adjacent == 1 ? " pixel touches" : " pixels touch") + " another pixel of the same color (the first at "
					+ first.x + ", " + first.y + "). Trackgen places an object on every pixel, so these form a cluster of objects.\n",
					properties("Terrain", "Object Maps"));
			}
		}

		//check for objects outside terrain boundary
		SegmentVector track = trackContext.getTrackData().getSegments();
		int size = track.size();
		Rectangle2D.Double boundingRectangle = null;

		for(int i = 0; i < size; i++)
		{
			Rectangle2D.Double r = track.get(i).getBounds();

			if (boundingRectangle == null)
				boundingRectangle = new Rectangle2D.Double(r.x, r.y, r.width, r.height);	// a copy, add() changes it
			else
				boundingRectangle.add(r);
		}
		// without segments there is no terrain to place anything on (checkTrack says so)
		if (boundingRectangle == null)
			return;
		double border = trackContext.getTrackData().getGraphic().getTerrainGeneration().getBorderMargin();
		if (Double.isNaN(border))
		{
			// trackgen uses this when the track doesn't set one
			border = TerrainGeneration.DEFAULT_BORDER_MARGIN;
		}
		Rectangle2D.Double terrainRectangle = new Rectangle2D.Double(boundingRectangle.getMinX() - border,
																	 boundingRectangle.getMinY() - border,
																	 boundingRectangle.getWidth() + (border * 2),
																	 boundingRectangle.getHeight() + (border * 2));

		// where trackgen makes terrain: the border or relief border, less the holes
		ObjShapeTerrain terrainShape = new ObjShapeTerrain();
		terrainShape.calcShape(trackContext, boundingRectangle);

		for (int i = 0; i < objectMaps.size(); i++)
		{
			ObjectMap objectMap = objectMaps.get(i);
			Vector<ObjShapeObject> objects = objectMap.getObjects();
			double widthScale = terrainRectangle.getWidth() / objectMap.getImageWidth();
			double heightScale = terrainRectangle.getHeight() / objectMap.getImageHeight();

			for (int j = 0; j < objects.size(); j++)
			{
				ObjShapeObject object = objects.get(j);
				Point2D.Double location = object.getTrackLocation();

				if (location == null)
				{
					double worldX = terrainRectangle.getMinX() + (object.getImageX() * widthScale);
					double worldY = terrainRectangle.getMinY() + ((objectMap.getImageHeight() - object.getImageY()) * heightScale);

					location = new Point2D.Double(worldX, worldY);
				}

				if (!terrainRectangle.contains(location))
				{
					report.kind("object-outside-terrain").append("Object map " + objectMaps.get(i).getName() + " object " + object.getName() + " is outside the terrain boundary\n", properties("Terrain", "Object Maps", objectMaps.get(i).getName()));
				}
				else
				{
					String place = placeText(terrainShape, location.x, location.y);
					if (place != null)
						report.kind("object-place").append("Object map " + objectMaps.get(i).getName() + " object " + object.getName() + " " + place + "\n", properties("Terrain", "Object Maps", objectMaps.get(i).getName()));
				}
			}
		}

		//check for graphic objects outside the terrain (beyond the border or relief border)
		//or inside a hole: trackgen finds no height there (no terrain or track), so it leaves them out
		Vector<GraphicObject> graphicObjects = trackData.getGraphic().getTerrainGeneration().getGraphicObjects();
		if (trackContext.hasGraphicObjects())
		{
			for (GraphicObject graphicObject : graphicObjects)
			{
				String place = placeText(terrainShape, graphicObject.getX(), graphicObject.getY());
				if (place != null)
					report.kind("object-place").append("Graphic Object " + graphicObject.getName() + " " + place + "\n", properties("Terrain", "Objects"));
			}
		}

		// (graphic objects with the same name: see checkSectionNames)
	}

	/** @return whether the file starts like a PNG image */
	private static boolean isPng(File file)
	{
		byte[] signature = { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n' };
		byte[] start = new byte[signature.length];
		try (java.io.FileInputStream in = new java.io.FileInputStream(file))
		{
			return in.read(start) == start.length && java.util.Arrays.equals(start, signature);
		}
		catch (java.io.IOException e)
		{
			return false;
		}
	}

	/**
	 * Finds a model as the games' trackgen does: the name, with any folder in it,
	 * in the track's folder, then in the data folder's data/objects. A full path
	 * isn't found: they put it after those folders too (see isFullPath).
	 *
	 * @return the file, or null when the game doesn't find it
	 */
	private File findObjectFile(String object)
	{
		if (isFullPath(object))
			return null;

		File file = new File(Properties.getInstance().getPath(), object);
		if (file.isFile())
			return file;

		if (dataDirectory != null)
		{
			file = new File(dataDirectory + sep + "data" + sep + "objects", object);
			if (file.isFile())
				return file;
		}
		return null;
	}

	/** @return whether the name is a full path: C:\..., \\server\... or /... */
	public static boolean isFullPath(String name)
	{
		return name.startsWith("/") || name.startsWith("\\") || (name.length() > 1 && name.charAt(1) == ':')
			|| new File(name).isAbsolute();
	}

	/**
	 * @param model true for an object's model, which the game also looks for in
	 *        the data folder's data/objects; false for a relief file or object map
	 * @return why a file isn't found, after "... not found": a full path that is
	 *         there isn't where the game looks; TORCS goes on without a model
	 */
	private String notFoundReason(String name, boolean model)
	{
		String where = model ? "the track's folder and the data folder's data" + sep + "objects" : "the track's folder";
		if (isFullPath(name) && new File(name).isFile())
			return ". The game looks for it in " + where + ", so it doesn't find a file given by its full path.";
		if (model && trackContext.getGameType() == GameType.TORCS)
			return " in " + where + ". TORCS's trackgen doesn't skip it but tries to load it anyway, which can stop trackgen.";
		return "";
	}

	/**
	 * @return the relief file or object map name names as trackgen finds it: in
	 *         the track's folder, with any folder in the name from there; null
	 *         for a full path, which it puts after the track's folder too
	 */
	private File trackFolderFile(String name)
	{
		return isFullPath(name) ? null : new File(Properties.getInstance().getPath(), name);
	}

	/**
	 * Reports a file the track names by its full path. Another computer doesn't
	 * have it there, and the games look for a track's files in their folders,
	 * so the track only works on this computer, if it works at all.
	 *
	 * @param description what names it, as "Surface asphalt texture"
	 * @param where where the game looks for it, for the message
	 * @param nameOnly true when the game uses only the file's name, so a file in
	 *        a folder below those isn't found either
	 * @param folders where the game looks for it, for the name to use when the
	 *        file is in one of them
	 * @return whether the name is a full path
	 */
	private boolean reportFullPath(String description, String name, String where, boolean nameOnly, String... folders)
	{
		if (!isFullPath(name))
			return false;
		String use = nameIn(name, folders);
		if (nameOnly && use != null && use.contains("/"))
			use = null;
		report.kind("full-path").append(description + " " + name + " is a full path, so the track only works on this computer, if it works at all. "
			+ "The game looks for it in " + where + ". " + (use != null ? "Use " + use + " instead." : "Put the file there and use its name.") + "\n");
		return true;
	}

	/**
	 * @return the file's name from the first of the folders it is in, with /, or
	 *         null when it is in none of them
	 */
	private static String nameIn(String fullPath, String... folders)
	{
		try
		{
			java.nio.file.Path path = Paths.get(fullPath).toAbsolutePath().normalize();
			for (String folder : folders)
			{
				if (folder == null || folder.isEmpty())
					continue;
				java.nio.file.Path base = Paths.get(folder).toAbsolutePath().normalize();
				if (path.startsWith(base) && !path.equals(base))
					return base.relativize(path).toString().replace('\\', '/');
			}
		}
		catch (java.nio.file.InvalidPathException e)
		{
			// not a path here: no name to give
		}
		return null;
	}

	/** @return where the game looks for textures (and the background image), with the data folder's folders when it is set */
	private String[] textureFolders()
	{
		return TrackFolders.textureFolders(trackContext);
	}

	/** @return the folders textureFolders gives, for a message */
	private String textureWhere(boolean image)
	{
		String data = "data" + sep + "textures, data" + sep + "img";
		if (image)
			data = "data" + sep + "img, data" + sep + "textures";
		return "the track's folder, " + data + " and the data folder" + (image ? ", using only its file name" : "");
	}

	/**
	 * @return the object file as messages name it: from the track's folder
	 *         ("pits.ac", "objects\tree.ac"), from the data folder's data/objects
	 *         ("tree3.ac in the data folder's data\objects"), else its path
	 */
	private String objectFileName(File file)
	{
		java.nio.file.Path path = file.toPath().toAbsolutePath().normalize();
		java.nio.file.Path track = Paths.get(Properties.getInstance().getPath()).toAbsolutePath().normalize();
		if (path.startsWith(track))
			return track.relativize(path).toString();
		if (dataDirectory != null)
		{
			java.nio.file.Path objects = Paths.get(dataDirectory, "data", "objects").toAbsolutePath().normalize();
			if (path.startsWith(objects))
				return objects.relativize(path) + " in the data folder's data" + sep + "objects";
		}
		return file.getPath();
	}
	private Boolean hasText(String text)
	{
		return !(text == null || text.trim().isEmpty());
	}
	/**
	 * @return null when trackgen finds a height there for an object: on the terrain, or
	 *         on the track (trackgen uses the track's height when there's no terrain);
	 *         otherwise where it is
	 */
	private String placeText(ObjShapeTerrain terrainShape, double x, double y)
	{
		ObjShapeTerrain.Place place = terrainShape.place(x, y);
		if (place == ObjShapeTerrain.Place.ON)
			return null;
		Point2D.Double point = new Point2D.Double(x, y);
		for (Segment segment : trackContext.getTrackData().getSegments())
		{
			if (segment.contains(point))
				return null;
		}
		return (place == ObjShapeTerrain.Place.IN_HOLE ? "inside a terrain hole" : "outside terrain boundary") +
			": trackgen leaves it out";
	}

	/** Checks an object's model: its AC3D file and textures (hidden unless asked for) */
	private void checkTrackObject(TrackObject trackObject, String type)
	{
		// a model that isn't there isn't a problem in the model: always shown
		if (!checkModelFound(trackObject, type))
			return;
		report.objectFile = true;
		try
		{
			checkTrackObjectModel(trackObject, type);
		}
		finally
		{
			report.objectFile = false;
		}
	}

	/**
	 * Reports an object without a model, or whose model isn't found.
	 * @return whether its model is found
	 */
	private boolean checkModelFound(TrackObject trackObject, String type)
	{
		String object = trackObject.getObject();
		if (!hasText(object))
		{
			report.kind("object-no-model").append(type + " object " + trackObject.getName() + " has no model\n");
			return false;
		}
		if (findObjectFile(object) == null)
		{
			report.kind("object-model-missing").append(type + " object " + trackObject.getName() + " model " + object + " not found" + notFoundReason(object, true) + "\n");
			return false;
		}
		return true;
	}

	private void checkTrackObjectModel(TrackObject trackObject, String type)
	{
		doubleSided = false;
		flatShaded = false;
		textures.clear();

		String	object = trackObject.getObject();
		File	file = findObjectFile(object);

		try (BufferedReader br = new BufferedReader(new FileReader(file)))
		{
			String line;

			while ((line = br.readLine()) != null)
			{
				// a multi-texture (.acc) model has a line for each layer, with the
				// layer after the texture: an empty layer is accc's placeholder
				// (unquoted), and the games draw neither normal nor specular layers
				String[] texture = utils.ac3d.Ac3d.textureLine(line);
				if (texture == null || utils.ac3d.Ac3d.NO_TEXTURE.equals(texture[0])
					|| "normal".equals(texture[1]) || "specular".equals(texture[1]))
					continue;
				checkTexture(type + " object " + trackObject.getName() + " model " + object, texture[0]);
			}
		}
		catch (Exception e)
		{
			e.printStackTrace();
		}

		Ac3d ac3dFile = new Ac3d();

		try
		{
			ac3dFile.read(file);

			for (Ac3dMaterial material : ac3dFile.getMaterials())
			{
				String name = material.getName();

				// only TORCS's AC3D loader can't read a quoted name with a space (see SPACE_PROBLEM)
				if (name != null && name.contains(" ") && trackContext.getGameType() == GameType.TORCS)
				{
					report.kind("model-material").append("Object file " + objectFileName(file) + " has a material, \"" + name + "\", " + SPACE_PROBLEM + "\n");
				}
			}

			Ac3dObject root = ac3dFile.getRoot();

			if (root != null && "world".equals(root.getType()))
			{
				for (int i = 0; i < root.getKids().size(); i++)
				{
					checkKid(file, root.getKids().get(i));
				}
			}

			if (doubleSided)
			{
				report.kind("model-double-sided").append("Object file " + objectFileName(file) + " has a double-sided surface\n");
			}

			if (flatShaded)
			{
				report.kind("model-flat-shaded").append("Object file " + objectFileName(file) + " has a flat-shaded surface\n");
			}

			if (textures.size() > 1)
			{
				int hasAlpha = 0;
				boolean unreadable = false;
				for (String filename : textures)
				{
					File textureFile = findTextureFile(filename);
					if (filename.endsWith(".rgba"))
					{
						hasAlpha++;
					}
					else if (textureFile != null && filename.endsWith(".png"))
					{
						Boolean alpha = pngHasAlpha(textureFile, file);

						if (alpha == null)
						{
							unreadable = true;
						}
						else if (alpha)
						{
							hasAlpha++;
						}
					}
				}

				// check for more than one of either alpha or non-alpha textures
				// (not known with a texture that can't be read)
				if (unreadable)
				{
				}
				else if (hasAlpha == 0 || hasAlpha == textures.size() || (textures.size() - hasAlpha > 1) || hasAlpha > 1)
				{
					report.kind("model-textures").append("Object file " + objectFileName(file) + " : has multiple textures\n");
				}
			}
		}
		catch (Exception e)
		{
			report.kind("model-unreadable").append("Object file " + utils.FileProblem.describe(objectFileName(file), e, file.toPath()) + "\n");
		}
	}

	public void checkKid(File file, Ac3dObject object)
	{
		if ("poly".equals(object.getType()))
		{
			if (object.getTexture() == null || object.getTexture().isEmpty())
			{
				report.kind("model-no-texture").append("Object file " + objectFileName(file) + " line " + object.getLinenum() + " : an object has no texture\n");
			}

			if (object.getSurfaces().isEmpty())
			{
				report.kind("model-no-surfaces").append("Object file " + objectFileName(file) + " line " + object.getLinenum() + " : an object has no surfaces\n");
				return;
			}

			Set<Integer> types = new HashSet<Integer>();
			Set<Integer> mats = new HashSet<Integer>();
			String objectTexture = object.getTexture();

			if (objectTexture != null)
			{
				textures.add(objectTexture);
			}

			for (int i = 0; i < object.getSurfaces().size(); i++)
			{
				Ac3dSurface	surface = object.getSurfaces().get(i);

				if (surface.getRefs().size() != 3)
				{
					report.kind("model-surface-vertices").append("Object file " + objectFileName(file) + " line " + surface.getLinenum() + " : surface with " +  surface.getRefs().size() + " vertices\n");
				}

				types.add(surface.getSurf());
				mats.add(surface.getMat());

				// a double sided surface is only needed where the texture is see-through:
				// an opaque one (.rgb, or a .png without alpha) is reported
				if (surface.isDoubleSided() && objectTexture != null)
				{
					File textureFile = findTextureFile(objectTexture);
					if (objectTexture.endsWith(".rgba"))
					{
					}
					else if (objectTexture.endsWith(".rgb"))
					{
						doubleSided = true;
					}
					else if (textureFile != null && objectTexture.endsWith(".png"))
					{
						// not known with a texture that can't be read
						if (Boolean.FALSE.equals(pngHasAlpha(textureFile, file)))
						{
							doubleSided = true;
						}
					}
				}

				if (surface.isFlatShaded())
				{
					flatShaded = true;
				}
			}

			if (types.size() > 1)
			{
				report.kind("model-surface-types").append("Object file " + objectFileName(file) + " line " + object.getLinenum() + " : object with " + types.size() + " surface types\n");
			}

			if (mats.size() > 1)
			{
				report.kind("model-materials").append("Object file " + objectFileName(file) + " line " + object.getLinenum() + " : object with " + mats.size() + " materials\n");
			}
		}
		else
		{
			for (int i = 0; i < object.getKids().size(); i++)
			{
				checkKid(file, object.getKids().get(i));
			}
		}
	}

	private void checkTexture(String description, String texture)
	{
		checkTexture(description, texture, false);
	}

	/**
	 * @param image true for a texture the game uses by its name only, like the
	 *        background image or an environment map
	 */
	private void checkTexture(String description, String texture, boolean image)
	{
		Vector<String> messages = new Vector<String>();
		if (!hasText(texture))
		{
			messages.add(" missing texture\n");
		}
		else
		{
			// a full path is reported once, as that, not as not found or a path
			boolean fullPath = reportFullPath(description.trim() + " texture", texture, textureWhere(image), image, textureFolders());
			File textureFile = fullPath ? null : findTextureFile(texture);
			// without the game's data folder, one that isn't the track's can't be found
			if (textureFile == null && !fullPath && hasText(dataDirectory))
			{
				messages.add(" texture " + texture + " not found\n");
			}

			if (texture.endsWith(".rgb") && wantsPng())
			{
				messages.add(" texture " + texture + PNG_MESSAGE + "\n");
			}

			// a format the game can't load
			String format = trackContext.getGameType().textureFormatProblem(texture);
			if (format != null)
			{
				messages.add(" texture " + texture + ": " + format + "\n");
			}

			if (!fullPath && (texture.contains("/") || texture.contains("\\")))
			{
				messages.add(" texture " + texture + " should remove path\n");
			}
		}
		for (int i = 0; i < messages.size(); i++)
		{
			String m = messages.get(i);
			report.kind(m.endsWith(PNG_MESSAGE + "\n") ? "texture-to-png" : m.contains(" not found") ? "texture-missing"
				: m.startsWith(" missing texture") ? "texture-not-set" : "texture-format").append(description + m);
		}
	}
	private void checkObjects()
	{
		// check for duplicate object names
		for (int i = 0; i < trackData.getObjects().size(); i++)
		{
			String name = trackData.getObjects().get(i).getName();

			if (name == null || name.isEmpty())
			{
				report.kind("object-no-name").append("Track object " + (i + 1) + " is missing a name\n", properties("Objects"));
			}
			else
			{
				// (two track objects with one name: see checkSectionNames)
				// the default objects are in the same section when the track includes them
				for (int j = 0; trackData.getHasObjectsReference() && j < defaultObjects.size(); j++)
				{
					if (name.equals(defaultObjects.get(j).getName()))
					{
						report.kind("object-name-default").append("Track object " + (i + 1) + " " + name + " has the same name as default object " + (j + 1)
							+ ": the track includes the default objects, and the game can't load a track file with two sections of the same name\n", properties("Objects", name));
					}
				}
			}
		}

		// check for duplicate colors
		for (int i = 0; i < trackData.getObjects().size(); i++)
		{
			String name = trackData.getObjects().get(i).getName();
			int color = trackData.getObjects().get(i).getColor();

			if (color == Integer.MAX_VALUE)
			{
				report.kind("object-no-color").append("Track object " + (i + 1) + " is missing a color\n", properties("Objects", trackData.getObjects().get(i).getName()));
			}
			else
			{
				for (int j = i + 1; j < trackData.getObjects().size(); j++)
				{
					if (color == trackData.getObjects().get(j).getColor())
					{
						report.kind("object-color-twice").append("Track object " + (i + 1) + " " + name + " has the same color as track object " + (j + 1) + " " + trackData.getObjects().get(j).getName() + "\n", properties("Objects", name));
					}
				}

				for (int j = 0; j < defaultObjects.size(); j++)
				{
					if (color == defaultObjects.get(j).getColor())
					{
						report.kind("object-color-default").append("Track object " + (i + 1) + " " + name + " has the same color as default object " + (j + 1) + " " + defaultObjects.get(j).getName() + "\n", properties("Objects", name));
					}
				}
			}
		}

		// the models of the objects the track places: trackgen only loads those
		Set<Integer> used = usedObjectColors();
		for (int i = 0; i < trackData.getObjects().size(); i++)
		{
			TrackObject trackObject = trackData.getObjects().get(i);
			report.about(properties("Objects", trackObject.getName()));
			if (isUsed(trackObject, used))
			{
				checkTrackObject(trackObject, "Track");
			}
			// one the track doesn't place, as when its object map is missing,
			// still needs its model when it is placed
			else
			{
				checkModelFound(trackObject, "Track");
			}
		}

		if (trackContext.getCheckDefaultObjects())
		{
			for (int i = 0; i < defaultObjects.size(); i++)
			{
				if (isUsed(defaultObjects.get(i), used))
				{
					// a default object isn't edited in the track
					report.about(NONE);
					checkTrackObject(defaultObjects.get(i), "Default");
				}
			}
		}
	}

	/** @return the colors of the objects the track places: in its object maps, and the ones placed in the editor */
	private Set<Integer> usedObjectColors()
	{
		Set<Integer> used = new HashSet<Integer>();
		for (ObjectMap objectMap : trackData.getObjectMaps())
		{
			for (int color : objectMap.getColors())
				used.add(color & 0xFFFFFF);
		}
		for (utils.circuit.GraphicObject object : trackData.getGraphicObjects())
			used.add(object.getColor() & 0xFFFFFF);
		return used;
	}

	private static boolean isUsed(TrackObject object, Set<Integer> used)
	{
		int color = object.getColor();
		return color != Integer.MAX_VALUE && used.contains(color & 0xFFFFFF);
	}
	/**
	 * Reads a png texture once, and reports one that can't be read (ImageIO gives
	 * no image for a file that isn't one it knows).
	 *
	 * @param objectFile the object's file that uses it, for the message
	 * @return whether it has an alpha channel, or null when it can't be read
	 */
	private Boolean pngHasAlpha(File textureFile, File objectFile)
	{
		String path = textureFile.getAbsolutePath();
		if (!imageHasAlpha.containsKey(path))
		{
			Boolean alpha = null;
			try
			{
				BufferedImage image = ImageIO.read(textureFile);
				if (image != null)
					alpha = image.getColorModel().hasAlpha();
			}
			catch (Exception e)
			{
			}
			if (alpha == null)
				report.kind("model-texture-invalid").append("Object file " + objectFileName(objectFile) + " : texture " + textureFile.getName()
					+ " can't be read: it isn't a valid png image\n");
			imageHasAlpha.put(path, alpha);
		}
		return imageHasAlpha.get(path);
	}

	/** @return the texture where the game finds it (see TrackFolders.textureFolders), or null */
	private File findTextureFile(String texture)
	{
		return TrackFolders.findTexture(trackContext, texture);
	}
	/**
	 * @param where what uses the surface: a missing surface, or a default surface's
	 *        textures, are about it; a track surface's textures are about the surface
	 */
	private void checkSurface(String surface, String description, Subject where)
	{
		if (surface == null || surface.isEmpty())
			return;

		String message = description + " surface " + surface;
		Subject outer = report.about(where);
		try
		{
			checkSurface(surface, message);
		}
		finally
		{
			report.about(outer);
		}
	}

	/** @return whether the surface was found */
	private boolean checkSurface(String surface, String message)
	{
		for (int i = 0; i < trackData.getSurfaces().size(); i++)
		{
			if (trackData.getSurfaces().get(i).getName().equals(surface))
			{
				Subject outer = report.about(properties("Surfaces", surface));
				String texture = trackData.getSurfaces().get(i).getTextureName();
				checkTexture(message, texture);

				texture = trackData.getSurfaces().get(i).getBumpName();
				if (hasText(texture))
					checkTexture(message + " Bump ", texture);

				texture = trackData.getSurfaces().get(i).getRacelineName();
				if (hasText(texture))
					checkTexture(message + " Raceline ", texture);

				report.about(outer);
				return true;
			}
		}
		for (int i = 0; i < defaultSurfaces.size(); i++)
		{
			if (defaultSurfaces.get(i).getName().equals(surface))
			{
				String texture = defaultSurfaces.get(i).getTextureName();
				checkTexture(message, texture);

				texture = defaultSurfaces.get(i).getBumpName();
				if (hasText(texture))
					checkTexture(message + " Bump ", texture);

				texture = defaultSurfaces.get(i).getRacelineName();
				if (hasText(texture))
					checkTexture(message + " Raceline ", texture);

				return true;
			}
		}

		report.kind("surface-not-found").append(message + " not found\n");
		return false;
	}
	private void checkSurfaces()
	{
		// check for duplicate surface names
		for (int i = 0; i < trackData.getSurfaces().size(); i++)
		{
			String name = trackData.getSurfaces().get(i).getName();

			if (!hasText(name))
			{
				report.kind("surface-no-name").append("Track surface " + (i + 1) + " is missing a name\n", properties("Surfaces"));
			}
			else
			{
				// (two track surfaces with one name: see checkSectionNames)
				// the default surfaces are in the same section when the track includes them
				for (int j = 0; trackData.getHasSurfacesReference() && j < defaultSurfaces.size(); j++)
				{
					if (name.equals(defaultSurfaces.get(j).getName()))
					{
						report.kind("surface-name-default").append("Track surface " + (i + 1) + " " + name + " has the same name as default surface " + (j + 1)
							+ ": the track includes the default surfaces, and the game can't load a track file with two sections of the same name\n", properties("Surfaces", name));
					}
				}
			}

			// TORCS: the texture's height on crossing bridges; an invalid one is the texture size
			double sizeV = trackData.getSurfaces().get(i).getTextureSizeV();
			if (trackContext.getGameType().hasTorcsTrackgenKeys() && !Double.isNaN(sizeV) && !(sizeV > 0))
			{
				String what = hasText(name) ? " " + name : "";
				report.kind("surface-texture-size").append("Track surface " + (i + 1) + what + ": Texture Size V (" + format(sizeV)
					+ " m) must be greater than 0. Crossing bridges will use the texture size instead.\n",
					hasText(name) ? properties("Surfaces", name) : properties("Surfaces"));
			}
		}

		checkSurface(trackData.getMainTrack().getSurface(), "Main Track", properties("Track"));
		checkSurface(trackData.getMainTrack().getLeft().getBorderSurface(), "Main Track Left Border", properties("Track", "Left"));
		checkSurface(trackData.getMainTrack().getLeft().getSideSurface(), "Main Track Left Side", properties("Track", "Left"));
		checkSurface(trackData.getMainTrack().getLeft().getBarrierSurface(), "Main Track Left Barrier", properties("Track", "Left"));
		checkSurface(trackData.getMainTrack().getRight().getBorderSurface(), "Main Track Right Border", properties("Track", "Right"));
		checkSurface(trackData.getMainTrack().getRight().getSideSurface(), "Main Track Right Side", properties("Track", "Right"));
		checkSurface(trackData.getMainTrack().getRight().getBarrierSurface(), "Main Track Right Barrier", properties("Track", "Right"));
		for (int i = 0; i < trackData.getSegments().size(); i++)
		{
			Segment segment = trackData.getSegments().get(i);

			checkSurface(segment.getSurface(), "Segment " + segment.getName() + " Track", segment(segment));
			checkSurface(segment.getLeft().getBorderSurface(), "Segment " + segment.getName() + " Left Border", segment(segment, "Left"));
			checkSurface(segment.getLeft().getSideSurface(), "Segment " + segment.getName() + " Left Side", segment(segment, "Left"));
			checkSurface(segment.getLeft().getBarrierSurface(), "Segment " + segment.getName() + " Left Barrier", segment(segment, "Left"));
			checkSurface(segment.getRight().getBorderSurface(), "Segment " + segment.getName() + " Right Border", segment(segment, "Right"));
			checkSurface(segment.getRight().getSideSurface(), "Segment " + segment.getName() + " Right Side", segment(segment, "Right"));
			checkSurface(segment.getRight().getBarrierSurface(), "Segment " + segment.getName() + " Right Barrier", segment(segment, "Right"));
			// CSR, experimental: the borders' strips
			if (trackContext.getVariableBorderWidth())
			{
				for (boolean right : new boolean[] { false, true })
				{
					java.util.List<utils.circuit.BorderStrip> strips = (right ? segment.getRight() : segment.getLeft()).getBorderStrips();
					for (int k = 0; k < strips.size(); k++)
					{
						String label = "Segment " + segment.getName() + (right ? " Right" : " Left") + " Border strip " + (k + 1);
						if (!strips.get(k).isFence())
							checkSurface(strips.get(k).getSurface(), label, segment(segment, right ? "Right" : "Left"));
						if (strips.get(k).hasFence())
							checkSurface(strips.get(k).getFenceSurface(), label + " fence", segment(segment, right ? "Right" : "Left"));
					}
				}
				// and the sides' strips
				for (boolean right : new boolean[] { false, true })
				{
					java.util.List<utils.circuit.SideStrip> strips = (right ? segment.getRight() : segment.getLeft()).getStrips();
					for (int k = 0; k < strips.size(); k++)
						checkSurface(strips.get(k).getSurface(), "Segment " + segment.getName() + (right ? " Right" : " Left") + " Side strip " + (k + 1),
							segment(segment, right ? "Right" : "Left"));
				}
			}
		}
		checkSurface(trackData.getGraphic().getTerrainGeneration().getSurface(), "Terrain", properties("Terrain"));
		// the surfaces of the bridges where the track crosses itself: unset is the default
		if (trackContext.getGameType().hasTorcsTrackgenKeys())
		{
			for (int i = 0; i < TerrainGeneration.CROSSING_BRIDGE_SURFACE_KEYS.length; i++)
				checkSurface(trackData.getGraphic().getTerrainGeneration().getCrossingBridgeSurface(i),
					"Terrain Bridges " + TerrainGeneration.CROSSING_BRIDGE_SURFACE_NAMES[i], properties("Terrain", "Bridges"));
		}
		checkGrip();
	}

	// what every game's track loader uses for a value that a surface doesn't have
	private static final double	DEFAULT_FRICTION			= 0.8;
	private static final double	DEFAULT_ROLLING_RESISTANCE	= 0.001;
	// less than any surface that the games' default surfaces have for driving on: sand
	// and gravel are 0.6, and only barriers and walls are less. Ice is about 0.1.
	private static final double	LOW_FRICTION				= 0.3;
	private static final double	LEAST_DEFAULT_FRICTION		= 0.6;
	// the most that the games' default surfaces have: gravel
	private static final double	MOST_ROLLING_RESISTANCE		= 0.15;
	private static final double	ABSURD_ROLLING_RESISTANCE	= 0.5;

	/**
	 * Checks the grip of the surfaces that cars drive on: the track, and the borders
	 * and sides that the game gives a width (GameSides). A barrier, or a border that
	 * is a wall, has no grip on purpose, so those aren't checked.
	 */
	private void checkGrip()
	{
		Map<String, List<String>>	uses		= new LinkedHashMap<String, List<String>>();
		Map<String, Subject>		firstUse	= new HashMap<String, Subject>();

		addUse(uses, firstUse, trackData.getMainTrack().getSurface(), "Main Track", properties("Track"));
		for (int i = 0; i < trackData.getSegments().size(); i++)
		{
			Segment	segment	= trackData.getSegments().get(i);
			String	name	= "Segment " + segment.getName();

			addUse(uses, firstUse, segment.getSurface(), name + " Track", segment(segment));
			for (int j = 0; j < 2; j++)
			{
				boolean			right	= j == 1;
				String			side	= right ? "Right" : "Left";
				GameSides.State	state	= GameSides.of(segment, right, trackContext);

				if (state.borderWidth > 0 && !"wall".equals(state.borderStyle))
					addUse(uses, firstUse, state.borderSurface, name + " " + side + " Border", segment(segment, side));
				if (state.sideStartWidth > 0 || state.sideEndWidth > 0)
					addUse(uses, firstUse, state.sideSurface, name + " " + side + " Side", segment(segment, side));
			}
		}

		for (Map.Entry<String, List<String>> use : uses.entrySet())
		{
			String	name	= use.getKey();
			Surface	surface	= findSurface(trackData.getSurfaces(), name);
			Subject	target	= properties("Surfaces", name);
			boolean	isDefault	= surface == null;

			if (isDefault)
			{
				// a default surface can't be changed here, so the message is about what uses it
				surface = findSurface(defaultSurfaces, name);
				target = firstUse.get(name);
			}
			// (a surface that isn't found is reported by checkSurface)
			if (surface == null)
				continue;

			List<String>	where	= use.getValue();
			String			usedBy	= " It is used by " + where.get(0)
				+ (where.size() == 1 ? "" : " and " + (where.size() - 1) + (where.size() == 2 ? " other part" : " other parts") + " of the track")
				+ "."
				// a default surface is fixed by choosing another one where it is used
				+ (isDefault ? " Choose another surface there, rather than changing the game's default surfaces.\n" : "\n");
			String			what	= (isDefault ? "Default surface " : "Surface ") + name;

			double	friction			= surface.getFriction();
			double	rollingResistance	= surface.getRollingResistance();

			if (Double.isNaN(friction) && Double.isNaN(rollingResistance))
				report.kind("no-friction").append(what + " has no friction and no rolling resistance, so the game uses " + format(DEFAULT_FRICTION)
					+ " and " + formatSmall(DEFAULT_ROLLING_RESISTANCE) + ", whatever the surface is." + usedBy, target);
			else if (Double.isNaN(friction))
				report.kind("no-friction").append(what + " has no friction, so the game uses " + format(DEFAULT_FRICTION) + ", whatever the surface is." + usedBy, target);
			else if (Double.isNaN(rollingResistance))
				report.kind("no-rolling-resistance").append(what + " has no rolling resistance, so the game uses " + formatSmall(DEFAULT_ROLLING_RESISTANCE)
					+ ", whatever the surface is." + usedBy, target);

			if (!Double.isNaN(friction) && !(friction > 0 && !Double.isInfinite(friction)))
				report.kind("no-grip").append(what + " has no grip: its friction is " + formatSmall(friction)
					+ ", so cars on it can't steer, brake or accelerate." + (isDefault ? "" : " Friction must be greater than 0.") + usedBy, target);
			else if (friction < LOW_FRICTION)
				report.kind("low-friction").append(what + ": friction " + formatSmall(friction) + " is less than " + format(LOW_FRICTION)
					+ ", so cars on it slide as if on ice (about 0.1). The least that the default surfaces cars drive on have is "
					+ format(LEAST_DEFAULT_FRICTION) + " (sand and gravel)." + usedBy, target);

			if (rollingResistance < 0)
				report.kind("rolling-resistance-negative").append(what + ": rolling resistance " + formatSmall(rollingResistance)
					+ " is less than 0, so it would push cars forward." + usedBy, target);
			else if (rollingResistance > ABSURD_ROLLING_RESISTANCE)
				report.kind("rolling-resistance-high").append(what + ": rolling resistance " + formatSmall(rollingResistance) + " would hold back a car rolling on it by more than "
					+ "half its weight. The most that the default surfaces have is " + format(MOST_ROLLING_RESISTANCE) + " (gravel)." + usedBy, target);

			double	roughness	= surface.getRoughness();
			double	wavelength	= surface.getRoughnessWavelength();

			if (roughness < 0 || Double.isInfinite(roughness))
				report.kind("roughness-negative").append(what + ": roughness " + formatSmall(roughness) + " m must be 0 or more." + usedBy, target);
			if (!Double.isNaN(wavelength) && !(wavelength > 0 && !Double.isInfinite(wavelength)))
				report.kind("roughness-wavelength").append(what + ": roughness wavelength " + formatSmall(wavelength)
					+ " m must be greater than 0, because the game divides by it." + usedBy, target);
		}
	}

	private static void addUse(Map<String, List<String>> uses, Map<String, Subject> firstUse, String surface, String description, Subject where)
	{
		if (surface == null || surface.isEmpty())
			return;

		List<String> list = uses.get(surface);
		if (list == null)
		{
			list = new ArrayList<String>();
			uses.put(surface, list);
			firstUse.put(surface, where);
		}
		list.add(description);
	}

	private static Surface findSurface(List<Surface> surfaces, String name)
	{
		for (int i = 0; i < surfaces.size(); i++)
		{
			if (name.equals(surfaces.get(i).getName()))
				return surfaces.get(i);
		}
		return null;
	}

	/** @return a number with at most 3 significant digits, as 0.001 or 1.5 */
	private static String formatSmall(double value)
	{
		if (Double.isInfinite(value))
			return value > 0 ? "too big to be a number" : "too small to be a number";
		if (Double.isNaN(value))
			return "not a number";
		return new java.math.BigDecimal(value).round(new java.math.MathContext(3)).stripTrailingZeros().toPlainString();
	}
}
