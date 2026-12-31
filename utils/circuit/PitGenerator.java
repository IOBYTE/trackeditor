package utils.circuit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import utils.SegmentVector;
import utils.check.TrackContext;

/**
 * Add Pits (Properties > Pits) without the window: makes the pit segments from
 * lengths along the track (PitLengths), and gives the pit side of the segments
 * from the pit entry to the pit exit a pit lane, from the settings of the
 * generator's three parts (Pits.Generator: the entry, the pits and the exit).
 * Also what Add Pits starts from: the parts' settings and the lengths a track's
 * pits have, and the widths and surfaces the entry and exit go on from.
 *
 * It changes the track's segments and pits as they are, so a caller that wants to
 * take it back keeps an undo step (UndoPitGeneration) from before.
 */
public class PitGenerator
{
	/** The pit entry's and exit's border with a dotted line along the track */
	public static final String	DOTTED_BORDER_SURFACE	= "b-asphalt-l1p";

	/** The names the pit segments get: the entry, start, start buildings, stop buildings, end and exit */
	private static final String[]	PIT_SEGMENT_NAMES	= { "pit entry", "pit start", "start buildings", "stop buildings", "pit end",
		"pit exit" };

	/** the track */
	private final TrackContext	context;
	/** works the segments' shapes out again */
	private final Runnable		reshape;

	/**
	 * A generator for a track.
	 *
	 * @param context the track
	 * @param reshape works the segments' shapes out again after they change, as the
	 *        editor's view does when it redraws (where the game places the pits is
	 *        found from them); null to work them out here
	 */
	public PitGenerator(TrackContext context, Runnable reshape)
	{
		this.context = context;
		this.reshape = reshape != null ? reshape : () -> reshape(context);
	}

	/**
	 * What stopped the pits being added, as the pits dialog shows it.
	 */
	public static class Problem
	{
		/** what it's about, the title the dialog shows it under */
		public final String		title;
		/** what's wrong; null when the dialog shows nothing */
		public final String		text;
		/** whether the dialog shows it as a warning, not an error */
		public final boolean	warning;
		/** whether it's a paragraph, which the dialog shows wrapped */
		public final boolean	wrapped;

		/**
		 * A problem.
		 *
		 * @param title what it's about
		 * @param text what's wrong, or null
		 * @param warning whether it's shown as a warning
		 * @param wrapped whether it's shown wrapped
		 */
		Problem(String title, String text, boolean warning, boolean wrapped)
		{
			this.title = title;
			this.text = text;
			this.warning = warning;
			this.wrapped = wrapped;
		}
	}

	/**
	 * Whether pits are on the left.
	 *
	 * @param pits the pits
	 * @return whether they're on the left: the games take any side but "right" as
	 *         left, and right when there's none
	 */
	public static boolean onLeft(Pits pits)
	{
		return pits.getSide() != null && !pits.getSide().equals("right");
	}

	/**
	 * Where the game places the track's pits.
	 *
	 * @return the layout, or null
	 */
	public GameTrack.PitLayout pitLayout()
	{
		try
		{
			GameTrack track = GameTrack.build(context);
			return track == null ? null : track.pitPlaces();
		}
		catch (RuntimeException e)
		{
			return null;
		}
	}

	/**
	 * Where each segment starts, as a car drives it (SegmentSplitter.drivenLength).
	 *
	 * @param context the track
	 * @return where each segment starts along the track from the start line, and at
	 *         the end the track's length
	 */
	public static double[] positions(TrackContext context)
	{
		SegmentVector data = context.getTrackData().getSegments();
		double[] pos = new double[data.size() + 1];
		for (int i = 0; i < data.size(); i++)
			pos[i + 1] = pos[i] + SegmentSplitter.drivenLength(context, data.get(i));
		return pos;
	}

	/**
	 * The index of a segment.
	 *
	 * @param data the segments
	 * @param name its name, or null
	 * @return where it is in the segments, -1 when it isn't one
	 */
	private static int indexOf(SegmentVector data, String name)
	{
		if (name == null || name.trim().isEmpty())
			return -1;
		Segment segment = data.getSegmentFromName(name.trim());
		return segment == null ? -1 : data.indexOf(segment);
	}

	/**
	 * The lengths the track's pits have, for Add Pits using lengths to start from;
	 * defaults when it has none: the pits centered on the start line.
	 *
	 * @param pitLength how long a pit is, m
	 * @return the lengths
	 */
	public PitLengths lengthsOfPits(double pitLength)
	{
		Pits pits = context.getPits();
		SegmentVector data = context.getTrackData().getSegments();
		double entryLength = 120, offset = Double.NaN, pitsLength = 300, buildingsOffset = 15, exitLength = 120;
		int count = 10;
		double[] pos = positions(context);
		double trackLength = pos[data.size()];
		int start = indexOf(data, pits.getStart()), end = indexOf(data, pits.getEnd());
		if (trackLength > 0 && start >= 0 && end >= 0)
		{
			double from = pos[start], to = pos[end + 1];
			pitsLength = PitLengths.wrap(to - from, trackLength);
			offset = from > trackLength / 2 ? from - trackLength : from;
			int entry = indexOf(data, pits.getEntry()), exit = indexOf(data, pits.getExit());
			if (entry >= 0)
				entryLength = PitLengths.wrap(from - pos[entry], trackLength);
			if (exit >= 0)
				exitLength = PitLengths.wrap(pos[exit + 1] - to, trackLength);
			// without a start buildings segment the game starts the buildings at the pit start
			int startBuildings = indexOf(data, pits.getStartBuildings());
			buildingsOffset = startBuildings >= 0 ? PitLengths.wrap(pos[startBuildings] - from, trackLength) : 0;
			if (buildingsOffset >= pitsLength)
				buildingsOffset = 0;
			// as many pits as the game places; when it places none, a number the
			// pits can be generated with
			int placed = placedPits();
			int stopBuildings = indexOf(data, pits.getStopBuildings());
			if (placed > 0)
				count = placed;
			else if (pits.getMaxPits() != Integer.MAX_VALUE && pits.getMaxPits() > 0)
				count = pits.getMaxPits();
			else if (stopBuildings >= 0)
			{
				int between = (int) Math.floor(PitLengths.wrap(pos[stopBuildings] - from - buildingsOffset, trackLength) / pitLength + 1e-6);
				if (between > 0)
					count = between;
			}
		}
		boolean center = Double.isNaN(offset) || Math.abs(offset + pitsLength / 2) < 0.01;
		return new PitLengths(entryLength, center, offset, pitsLength, buildingsOffset, count, exitLength);
	}

	/**
	 * How many pits the game places.
	 *
	 * @return how many pits the game places with the track's pits, 0 when it can't tell
	 */
	private int placedPits()
	{
		try
		{
			GameTrack.PitLayout layout = pitLayout();
			return layout == null ? 0 : layout.pits.size();
		}
		catch (RuntimeException e)
		{
			return 0;
		}
	}

	/**
	 * Makes a segment start where given: uses a segment boundary that's already
	 * there, or moves one between two straights when it's near (so the track still
	 * closes), or splits the segment there.
	 *
	 * @param at where along the track from the start line, m
	 * @param keep where boundaries are wanted: these aren't moved
	 * @param pitLength how long a pit is, m: a boundary is moved when it's within half
	 *        a pit
	 * @return what was done, or null when nothing, and a problem or null
	 */
	private String[] placeBoundary(double at, List<Double> keep, double pitLength)
	{
		SegmentVector data = context.getTrackData().getSegments();
		int n = data.size();
		double[] pos = positions(context);
		for (int i = 0; i <= n; i++)
			if (Math.abs(pos[i] - at) < 0.01)
				return new String[] { null, null };

		int i = 0;
		while (i < n - 1 && pos[i + 1] <= at)
			i++;
		// the nearer end of the segment first; not the start line
		int[] ends = at - pos[i] <= pos[i + 1] - at ? new int[] { i, i + 1 } : new int[] { i + 1, i };
		for (int b : ends)
		{
			if (b == 0 || b == n || Math.abs(pos[b] - at) > pitLength / 2)
				continue;
			boolean kept = false;
			for (double k : keep)
				kept |= Math.abs(pos[b] - k) < 0.01;
			Segment before = data.get(b - 1), after = data.get(b);
			if (kept || before instanceof Curve || after instanceof Curve)
				continue;
			double shift = at - pos[b];
			double lengthBefore = pos[b] - pos[b - 1] + shift, lengthAfter = pos[b + 1] - pos[b] - shift;
			if (lengthBefore < 1 || lengthAfter < 1)
				continue;
			before.setLength(lengthBefore);
			after.setLength(lengthAfter);
			context.getTrackData().calculateSegmentValues(context);
			return new String[] { String.format("The end of %s was moved %s m %s, so it's %s m long and %s %s m.", before.getName(),
				meters(Math.abs(shift)), shift < 0 ? "earlier" : "later", meters(lengthBefore), after.getName(), meters(lengthAfter)), null };
		}

		Segment segment = data.get(i);
		String name = segment.getName();
		SegmentSplitter splitter = new SegmentSplitter(context);
		Segment piece2 = splitter.splitAtFraction(segment, (at - pos[i]) / (pos[i + 1] - pos[i]));
		if (piece2 == null)
			return new String[] { null, String.format("%s couldn't be split %s m from its start: %s", name, meters(at - pos[i]),
				splitter.getProblem()) };
		double actual = pos[i] + SegmentSplitter.drivenLength(context, segment);
		if (Math.abs(actual - at) >= 0.01)
			return new String[] { null, String.format("%s is a spiral, which the game builds in steps, so it can only be split "
				+ "where a step ends: %s m from where it's needed. Change the lengths so the pits' segments start elsewhere", name,
				meters(Math.abs(actual - at))) };
		return new String[] { String.format("%s was split %s m from its start, and %s is its second piece.", name,
			meters(at - pos[i]), piece2.getName()), null };
	}

	/**
	 * The segment that starts or ends somewhere.
	 *
	 * @param at where along the track from the start line, m
	 * @param starts whether the segment starts there, not ends
	 * @return the name of the segment that starts there, or ends there, or null
	 */
	private String segmentAt(double at, boolean starts)
	{
		SegmentVector data = context.getTrackData().getSegments();
		int n = data.size();
		double[] pos = positions(context);
		for (int i = 0; i < n; i++)
		{
			double boundary = starts ? pos[i] : pos[i + 1];
			if (Math.abs(boundary - at) < 0.01 || Math.abs(boundary - at - pos[n]) < 0.01 || Math.abs(boundary + pos[n] - at) < 0.01)
				return data.get(i).getName();
		}
		return null;
	}

	/**
	 * Makes the pit segments from lengths: makes segments start where the pits'
	 * parts do, sets the track's pits' entry, start, start buildings, stop buildings,
	 * end and exit to them (and its max pits to how many pits there are, with
	 * maxPits), and names them after what they are.
	 *
	 * @param lengths where the parts start and end
	 * @param torcs whether the game is TORCS: no buildings
	 * @param pitLength how long a pit is, m
	 * @param maxPits whether the track's pits get max pits (Speed Dreams and CSR,
	 *        not version 3 tracks)
	 * @return what was done, and a problem or null
	 */
	public String[] placePitSegments(PitLengths.Positions lengths, boolean torcs, double pitLength, boolean maxPits)
	{
		StringBuilder done = new StringBuilder();
		List<Double> keep = new ArrayList<Double>(Arrays.asList(lengths.entryStart, lengths.pitStart,
			lengths.pitEnd, lengths.exitEnd));
		if (!torcs)
		{
			keep.add(lengths.buildingsStart);
			keep.add(lengths.buildingsEnd);
		}
		for (double at : keep)
		{
			String[] result = placeBoundary(at, keep, pitLength);
			if (result[1] != null)
				return new String[] { done.toString(), result[1] };
			if (result[0] != null)
				done.append(result[0]).append("\n");
		}

		String[] names = { segmentAt(lengths.entryStart, true), segmentAt(lengths.pitStart, true),
			torcs ? "" : segmentAt(lengths.buildingsStart, true), torcs ? "" : segmentAt(lengths.buildingsEnd, true),
			segmentAt(lengths.pitEnd, false), segmentAt(lengths.exitEnd, false) };
		SegmentVector data = context.getTrackData().getSegments();
		for (String name : names)
		{
			if (name == null)
				return new String[] { done.toString(), "A pit segment wasn't where it should be" };
			int uses = 0;
			for (int i = 0; i < data.size(); i++)
				if (name.equals(data.get(i).getName()))
					uses++;
			if (uses > 1)
				return new String[] { done.toString(), "More than one segment is called " + name
					+ ", so the game can't tell which is a pit segment: rename one of them" };
		}
		Pits pits = context.getPits();
		pits.setEntry(names[0]);
		pits.setStart(names[1]);
		if (!torcs)
		{
			pits.setStartBuildings(names[2]);
			pits.setStopBuildings(names[3]);
			if (maxPits)
				pits.setMaxPits(lengths.count);
		}
		pits.setEnd(names[4]);
		pits.setExit(names[5]);

		// Speed Dreams and CSR leave out the barrier along all but the last step of
		// the stop buildings segment: make it one step long, where the pits end
		if (!torcs)
		{
			reshape.run();
			GameTrack.PitLayout now = pitLayout();
			if (now != null && now.endsOnStopSegment() && now.stopSteps > 1)
			{
				Segment stop = data.getSegmentFromName(now.stopName);
				double length = stop == null ? 0 : SegmentSplitter.drivenLength(context, stop);
				SegmentSplitter splitter = new SegmentSplitter(context);
				Segment piece2 = stop == null || !(length > 0) ? null : splitter.splitAtFraction(stop, now.stopStepLength / length);
				if (piece2 == null)
					return new String[] { done.toString(), now.stopName + " couldn't be split to make the stop buildings segment one step long: "
						+ (stop == null ? "it wasn't found" : splitter.getProblem()) };
				// the pit lane keeps its end
				if (now.stopName.equals(pits.getEnd().trim()))
					pits.setEnd(piece2.getName());
				done.append(String.format("%s was split %s m from its start, and %s is its second piece: the stop buildings segment "
					+ "is one step long, as the game leaves out the barrier along all but its last step.%n", now.stopName,
					meters(now.stopStepLength), piece2.getName()));
			}
		}
		renamePitSegments(torcs, done);

		reshape.run();
		GameTrack.PitLayout layout = pitLayout();
		if (layout == null || layout.pits.isEmpty())
			return new String[] { done.toString(), "The game wouldn't place any pits: check the Type and Side" };
		if (layout.endProblem() != null)
			return new String[] { done.toString(), layout.endProblem() };
		if (!torcs && layout.pits.size() != lengths.count)
			return new String[] { done.toString(), String.format("The game would place %d pits, not %d", layout.pits.size(), lengths.count) };
		return new String[] { done.toString(), null };
	}

	/**
	 * Names the track's pit segments after what they are (pit entry, pit start...); a
	 * segment that is two of them keeps the first name. Another segment with one of
	 * these names gets a new one, and the pits and cameras that use a renamed segment
	 * follow it.
	 *
	 * @param torcs whether the game is TORCS: no buildings
	 * @param done what was done, to which what this does is added
	 */
	private void renamePitSegments(boolean torcs, StringBuilder done)
	{
		Pits pits = context.getPits();
		String[] pitNames = { pits.getEntry(), pits.getStart(), pits.getStartBuildings(), pits.getStopBuildings(), pits.getEnd(),
			pits.getExit() };
		SegmentVector data = context.getTrackData().getSegments();
		Segment[] segments = new Segment[pitNames.length];
		List<Segment> renamed = new ArrayList<Segment>();
		List<String> wanted = new ArrayList<String>();
		for (int i = 0; i < pitNames.length; i++)
		{
			if (torcs && (i == 2 || i == 3))
				continue;
			segments[i] = pitNames[i] == null ? null : data.getSegmentFromName(pitNames[i].trim());
			if (segments[i] != null && !renamed.contains(segments[i]))
			{
				renamed.add(segments[i]);
				wanted.add(PIT_SEGMENT_NAMES[i]);
			}
		}

		// the other segments with these names make way
		for (int i = 0; i < data.size(); i++)
		{
			Segment other = data.get(i);
			if (renamed.contains(other) || !wanted.contains(other.getName()))
				continue;
			String old = other.getName();
			renameSegment(other, data.newSegmentName(other instanceof Curve));
			done.append(String.format("%s is now called %s, so a pit segment can have its name.%n", old, other.getName()));
		}

		// through names no segment has, so two pit segments can swap theirs
		String[] old = new String[renamed.size()];
		for (int i = 0; i < renamed.size(); i++)
		{
			old[i] = renamed.get(i).getName();
			if (!old[i].equals(wanted.get(i)))
				renameSegment(renamed.get(i), unusedName("pit segment " + (i + 1)));
		}
		for (int i = 0; i < renamed.size(); i++)
		{
			if (old[i].equals(wanted.get(i)))
				continue;
			renameSegment(renamed.get(i), wanted.get(i));
			done.append(String.format("%s is now called %s.%n", old[i], wanted.get(i)));
		}

		// the pits name them as they're called now
		if (segments[0] != null)
			pits.setEntry(segments[0].getName());
		if (segments[1] != null)
			pits.setStart(segments[1].getName());
		if (segments[2] != null)
			pits.setStartBuildings(segments[2].getName());
		if (segments[3] != null)
			pits.setStopBuildings(segments[3].getName());
		if (segments[4] != null)
			pits.setEnd(segments[4].getName());
		if (segments[5] != null)
			pits.setExit(segments[5].getName());
	}

	/**
	 * Renames a segment, and the pits and cameras that use it follow.
	 *
	 * @param segment the segment
	 * @param name its new name
	 */
	private void renameSegment(Segment segment, String name)
	{
		context.getTrackData().renameSegmentReferences(segment.getName(), name);
		segment.setName(name);
	}

	/**
	 * A name no segment has.
	 *
	 * @param name the name wanted
	 * @return the name, or it with a number after it, that no segment has
	 */
	private String unusedName(String name)
	{
		SegmentVector data = context.getTrackData().getSegments();
		String unused = name;
		for (int n = 2; data.getSegmentFromName(unused) != null; n++)
			unused = name + " " + n;
		return unused;
	}

	/**
	 * Tapers the pit side of segments evenly along their length: the outer edge
	 * (border and side) goes from one width at the start of the first segment to
	 * another at the end of the last, so the side is that less the border.
	 *
	 * @param segments the segments, in order
	 * @param left whether the pit side is the left
	 * @param from the outer edge's width at the start, m
	 * @param to the outer edge's width at the end, m
	 * @param border the border's width, m: NaN for none
	 */
	private void taper(List<Segment> segments, boolean left, double from, double to, double border)
	{
		if (Double.isNaN(border))
			border = 0;
		double total = 0;
		for (Segment segment : segments)
			total += SegmentSplitter.drivenLength(context, segment);
		if (!(total > 0))
			return;
		double along = 0;
		for (Segment segment : segments)
		{
			SegmentSide side = left ? segment.getLeft() : segment.getRight();
			double startWidth = from + (to - from) * along / total - border;
			along += SegmentSplitter.drivenLength(context, segment);
			double endWidth = from + (to - from) * along / total - border;
			side.setSideStartWidth(Math.max(0, startWidth));
			side.setSideEndWidth(Math.max(0, endWidth));
		}
	}

	/**
	 * With variable-width borders (CSR, see TrackContext.getVariableBorderWidth):
	 * tapers the pit side's border and side evenly along the segments, each from
	 * one width at the start of the first segment to another at the end of the
	 * last, so the pit entry's drivable border opens out into the pits, and the
	 * exit's closes back to the track's border.
	 *
	 * @param segments the segments, in order
	 * @param left whether the pit side is the left
	 * @param borderFrom the border's width at the start, m: NaN for 0
	 * @param borderTo the border's width at the end, m
	 * @param sideFrom the side's width at the start, m: NaN for 0
	 * @param sideTo the side's width at the end, m
	 */
	private void taperBorder(List<Segment> segments, boolean left, double borderFrom, double borderTo,
		double sideFrom, double sideTo)
	{
		borderFrom = Double.isNaN(borderFrom) ? 0 : borderFrom;
		sideFrom = Double.isNaN(sideFrom) ? 0 : sideFrom;
		double total = 0;
		for (Segment segment : segments)
			total += SegmentSplitter.drivenLength(context, segment);
		if (!(total > 0))
			return;
		double along = 0;
		for (Segment segment : segments)
		{
			SegmentSide side = left ? segment.getLeft() : segment.getRight();
			double start = along / total;
			along += SegmentSplitter.drivenLength(context, segment);
			double end = along / total;
			side.setBorderStartWidth(Math.max(0, borderFrom + (borderTo - borderFrom) * start));
			side.setBorderEndWidth(Math.max(0, borderFrom + (borderTo - borderFrom) * end));
			side.setSideStartWidth(Math.max(0, sideFrom + (sideTo - sideFrom) * start));
			side.setSideEndWidth(Math.max(0, sideFrom + (sideTo - sideFrom) * end));
		}
	}

	/**
	 * With variable-width borders (CSR, experimental): the pits aren't generated
	 * where the pit side's border, from the entry to the exit, has a strip that's a
	 * wall or fence (BorderStrip): it would stand in the pit lane.
	 *
	 * @param data the segments
	 * @param entry where the pit entry is in them
	 * @param exit where the pit exit is in them
	 * @param right whether the pit side is the right
	 * @return which segments have one, and what to do, or null
	 */
	private String runoffWallProblem(SegmentVector data, int entry, int exit, boolean right)
	{
		if (!context.getVariableBorderWidth() || entry < 0 || exit < 0 || data.isEmpty())
			return null;
		List<String> found = new ArrayList<String>();
		int count = Math.floorMod(exit - entry, data.size()) + 1;
		for (int i = 0; i < count; i++)
		{
			Segment segment = data.get((entry + i) % data.size());
			GameSides.State state = GameSides.of(segment, right, context);
			boolean wall = state.hasBorderWall();
			boolean fence = state.hasBorderFence();
			if (wall || fence)
				found.add(segment.getName() + " (" + (wall && fence ? "a wall and a fence" : wall ? "a wall" : "a fence") + ")");
		}
		if (found.isEmpty())
			return null;
		int shown = Math.min(found.size(), 5);
		String list = String.join(", ", found.subList(0, shown)) + (found.size() > shown ? " and " + (found.size() - shown) + " more" : "");
		return String.format("The pits can't be generated: on the %s, %s a border strip that's a wall or fence, "
			+ "which would stand in the pit lane: %s. Remove those strips in the segments' Border tabs, then generate again.",
			right ? "right" : "left", found.size() == 1 ? "a segment from the entry to the exit has" : found.size() + " segments from the entry to the exit have",
			list);
	}

	/**
	 * Sets the border height the game uses on the segment's pit side, before the
	 * generator changes the segments next to it: with variable-width borders (CSR)
	 * its start and end heights when they differ, as a start height not set is the
	 * previous segment's end height, or when its widths differ, as CSR makes a curb
	 * with a "height" taper with its width. A curb whose "height" tapers with its
	 * width keeps that height: its widths, kept too, give its heights again.
	 *
	 * @param segment the segment
	 * @param right whether the pit side is the right
	 */
	private void keepBorderHeight(Segment segment, boolean right)
	{
		SegmentSide side = right ? segment.getRight() : segment.getLeft();
		GameSides.State state = GameSides.of(segment, right, context);
		if (context.getVariableBorderWidth() && !state.borderHeightsFromWidths
			&& (state.borderStartHeight != state.borderEndHeight || state.borderStartWidth != state.borderEndWidth))
		{
			side.setBorderHeight(Double.NaN);
			side.setBorderStartHeight(state.borderStartHeight);
			side.setBorderEndHeight(state.borderEndHeight);
			return;
		}
		side.setBorderHeight(state.borderHeight);
	}

	/**
	 * Sets the border width the game uses on the segment's pit side, and its height
	 * (keepBorderHeight), before the generator changes the segments next to it; with
	 * variable-width borders (CSR) its start and end widths when they differ, so it
	 * keeps its taper
	 *
	 * @param segment the segment
	 * @param right whether the pit side is the right
	 */
	private void keepBorderWidth(Segment segment, boolean right)
	{
		SegmentSide side = right ? segment.getRight() : segment.getLeft();
		keepBorderHeight(segment, right);
		if (context.getVariableBorderWidth())
		{
			GameSides.State state = GameSides.of(segment, right, context);
			if (state.borderStartWidth != state.borderEndWidth)
			{
				side.setBorderStartWidth(state.borderStartWidth);
				side.setBorderEndWidth(state.borderEndWidth);
				return;
			}
		}
		side.setBorderWidth(right ? segment.getValidRightBorderWidth(context) : segment.getValidLeftBorderWidth(context));
	}

	/**
	 * The generator's settings to start from: its last settings when the track's
	 * pits or its project have them, otherwise what the pit segments have, or
	 * defaults. The pit lane is paved, and the entry's and exit's sides go on from
	 * the track's (their surfaces are null).
	 *
	 * @return the settings of the entry, the pits and the exit
	 */
	public Pits.Generator defaultParts()
	{
		Pits pits = context.getPits();
		Pits.Generator generator = pits.getGenerator();
		if (generator == null)
			generator = utils.Properties.getInstance().getPitGenerator();
		// not when the pit segments were changed after it made them
		if (generator != null && generator.isComplete()
			&& (generator.getSegmentsKey() == null || generator.getSegmentsKey() == pitSegmentsKey()))
		{
			Pits.Generator parts = generator.copy();
			pave(parts);
			// the entry's and exit's sides go on from the track's, not the one the
			// generator had last
			parts.getEntry().setSurface(null);
			parts.getExit().setSurface(null);
			return parts;
		}
		Pits.GeneratorPart entryPart = new Pits.GeneratorPart();
		Pits.GeneratorPart pitsPart = new Pits.GeneratorPart();
		Pits.GeneratorPart exitPart = new Pits.GeneratorPart();
		SegmentVector data = context.getTrackData().getSegments();
		Segment pitEntry = null;
		Segment pitStart = null;
		Segment pitEnd = null;
		Segment pitExit = null;

		Iterator<Segment> it = data.iterator();
		while (it.hasNext())
		{
			Segment obj = it.next();
			String name = obj.getName();
			if (name.equals(pits.getEntry()))
				pitEntry = obj;
			if (name.equals(pits.getStart()))
				pitStart = obj;
			if (name.equals(pits.getEnd()))
				pitEnd = obj;
			if (name.equals(pits.getExit()))
				pitExit = obj;
		}

		if (pitEntry != null)
		{
			// pits already exists so use it
			Segment next = pitEntry.getNextShape();
			if (next == null)
				next = data.elementAt(0);
			SegmentSide nextSide = onLeft(pits) ? next.getLeft() : next.getRight();
			if (next != pitStart && nextSide.getHasBorder())
				readBorderValues(nextSide, entryPart);
			else
			{
				entryPart.setBorderType(SegmentSide.DEFAULT_PIT_ENTRY_BORDER_STYLE);
				entryPart.setBorderSurface(SegmentSide.DEFAULT_PIT_ENTRY_BORDER_SURFACE);
				entryPart.setBorderHeight(SegmentSide.DEFAULT_PIT_ENTRY_BORDER_HEIGHT);
				entryPart.setBorderWidth(SegmentSide.DEFAULT_PIT_ENTRY_BORDER_WIDTH);
			}
			// the surface the game uses there: often it is inherited, not set on the segment
			entryPart.setSurface(onLeft(pits) ? pitEntry.getValidLeftSideSurface(context) : pitEntry.getValidRightSideSurface(context));
		}
		else
		{
			entryPart.setSurface(SegmentSide.DEFAULT_PIT_ENTRY_SURFACE);
			entryPart.setBorderType(SegmentSide.DEFAULT_PIT_ENTRY_BORDER_STYLE);
			entryPart.setBorderSurface(SegmentSide.DEFAULT_PIT_ENTRY_BORDER_SURFACE);
			entryPart.setBorderHeight(SegmentSide.DEFAULT_PIT_ENTRY_BORDER_HEIGHT);
			entryPart.setBorderWidth(SegmentSide.DEFAULT_PIT_ENTRY_BORDER_WIDTH);
		}

		if (pitStart != null)
		{
			SegmentSide side = onLeft(pits) ? pitStart.getLeft() : pitStart.getRight();
			if (side.getHasBorder())
			{
				readBorderValues(side, pitsPart);
				// a border without a width is none
				if (pitsPart.getBorderWidth() == 0)
					pitsPart.setBorderType("none");
			}
			else
			{
				pitsPart.setBorderType(SegmentSide.DEFAULT_PIT_PITS_BORDER_STYLE);
				pitsPart.setBorderSurface(SegmentSide.DEFAULT_PIT_PITS_BORDER_SURFACE);
				pitsPart.setBorderHeight(SegmentSide.DEFAULT_PIT_PITS_BORDER_HEIGHT);
				pitsPart.setBorderWidth(SegmentSide.DEFAULT_PIT_PITS_BORDER_WIDTH);
			}
			// the surface the game uses there: often it is inherited, not set on the segment
			pitsPart.setSurface(onLeft(pits) ? pitStart.getValidLeftSideSurface(context) : pitStart.getValidRightSideSurface(context));
		}
		else
		{
			pitsPart.setSurface(SegmentSide.DEFAULT_PIT_PITS_SURFACE);
			pitsPart.setBorderType(SegmentSide.DEFAULT_PIT_PITS_BORDER_STYLE);
			pitsPart.setBorderSurface(SegmentSide.DEFAULT_PIT_PITS_BORDER_SURFACE);
			pitsPart.setBorderHeight(SegmentSide.DEFAULT_PIT_PITS_BORDER_HEIGHT);
			pitsPart.setBorderWidth(SegmentSide.DEFAULT_PIT_PITS_BORDER_WIDTH);
		}

		if (pitExit != null)
		{
			// exit already exists so use it
			Segment previous = pitExit.getPreviousShape();
			if (previous == null)
				previous = data.elementAt(data.size() - 1);
			SegmentSide previousSide = onLeft(pits) ? previous.getLeft() : previous.getRight();
			if (previous != pitEnd && previousSide.getHasBorder())
				readBorderValues(previousSide, exitPart);
			else
			{
				exitPart.setBorderType(SegmentSide.DEFAULT_PIT_EXIT_BORDER_STYLE);
				exitPart.setBorderSurface(SegmentSide.DEFAULT_PIT_EXIT_BORDER_SURFACE);
				exitPart.setBorderHeight(SegmentSide.DEFAULT_PIT_EXIT_BORDER_HEIGHT);
				exitPart.setBorderWidth(SegmentSide.DEFAULT_PIT_EXIT_BORDER_WIDTH);
			}
			// the surface the game uses there: often it is inherited, not set on the segment
			exitPart.setSurface(onLeft(pits) ? pitExit.getValidLeftSideSurface(context) : pitExit.getValidRightSideSurface(context));
		}
		else
		{
			exitPart.setSurface(SegmentSide.DEFAULT_PIT_EXIT_SURFACE);
			exitPart.setBorderType(SegmentSide.DEFAULT_PIT_EXIT_BORDER_STYLE);
			exitPart.setBorderSurface(SegmentSide.DEFAULT_PIT_EXIT_BORDER_SURFACE);
			exitPart.setBorderHeight(SegmentSide.DEFAULT_PIT_EXIT_BORDER_HEIGHT);
			exitPart.setBorderWidth(SegmentSide.DEFAULT_PIT_EXIT_BORDER_WIDTH);
		}

		Pits.Generator parts = new Pits.Generator(entryPart, pitsPart, exitPart);
		// the pit segments often only have the sides of the track around them,
		// which aren't a pit lane's
		pave(parts);
		// the entry's and exit's sides go on from the track's
		entryPart.setSurface(null);
		exitPart.setSurface(null);
		if (pitEntry != null)
		{
			Segment outside = pitEntry.getPreviousShape();
			if (outside == null)
				outside = data.elementAt(data.size() - 1);
			notTrackBorders(outside, onLeft(pits), parts);
		}
		return parts;
	}

	/**
	 * The generator's settings to start from when the pits are added using lengths,
	 * as the pits dialog's tabs show them then: those of defaultParts, the entry's and
	 * exit's sides going on from the track's beside them, or, without variable-width
	 * borders, paved and their border with a dotted line. With variable-width borders
	 * their widths are left NaN: from the track to the pit lane.
	 *
	 * @param lengths where the pits are to go
	 * @param right whether the pit side is the right
	 * @return the settings of the entry, the pits and the exit
	 */
	public Pits.Generator defaultParts(PitLengths lengths, boolean right)
	{
		Pits.Generator parts = defaultParts();
		boolean paved = !context.getVariableBorderWidth();
		String[] sides = neighborSideSurfaces(paved, right, neighbors(lengths, null, null));
		Pits.GeneratorPart[] ends = { parts.getEntry(), parts.getExit() };
		for (int i = 0; i < ends.length; i++)
		{
			ends[i].setSurface(sides[i]);
			// one the track's pits or the generator's last settings have is kept
			if (ends[i].getBorderSurface() == null || SegmentSide.DEFAULT_PIT_ENTRY_BORDER_SURFACE.equals(ends[i].getBorderSurface()))
				ends[i].setBorderSurface(defaultEntryBorderSurface(paved));
		}
		return parts;
	}

	/**
	 * A pit lane is paved: the default surfaces in place of grass, sand, gravel or
	 * dirt.
	 *
	 * @param parts the settings of the entry, the pits and the exit
	 */
	private void pave(Pits.Generator parts)
	{
		if (!roadSurface(parts.getEntry().getSurface()))
			parts.getEntry().setSurface(SegmentSide.DEFAULT_PIT_ENTRY_SURFACE);
		if (!roadSurface(parts.getPits().getSurface()))
			parts.getPits().setSurface(SegmentSide.DEFAULT_PIT_PITS_SURFACE);
		if (!roadSurface(parts.getExit().getSurface()))
			parts.getExit().setSurface(SegmentSide.DEFAULT_PIT_EXIT_SURFACE);
	}

	/**
	 * Whether cars can drive on a surface: it grips and rolls like asphalt, concrete
	 * or a curb, not like grass (little grip), or sand, gravel or dirt (much rolling
	 * resistance); the games' own surfaces differ (TORCS' grass rolls as easily as
	 * Speed Dreams' asphalt), so both count; a surface that isn't known is kept.
	 *
	 * @param name the surface's name, or null
	 * @return whether it's one cars drive on
	 */
	private boolean roadSurface(String name)
	{
		if (name == null || name.isEmpty())
			return false;
		Surface surface = RoadTexture.findSurface(context, name);
		if (surface == null)
			return true;
		// the games' defaults for a surface without them
		double friction = Double.isNaN(surface.getFriction()) ? 0.8 : surface.getFriction();
		double rollingResistance = Double.isNaN(surface.getRollingResistance()) ? 0.001 : surface.getRollingResistance();
		return friction >= 0.7 && rollingResistance <= 0.06;
	}

	/**
	 * The default pit borders in place of the track's own, which the pit segments
	 * only inherit: the curbs or walls along the track aren't the pit lane's
	 * driveable entry and exit edge, or the pit wall between the track and the pits.
	 * The entry and exit get the default pit lane edge, a flat border with a line,
	 * as do ones that have no width: the side is narrowed by the border's width,
	 * so the barrier goes on where it was.
	 *
	 * @param outside the segment before the pit entry
	 * @param left whether the pit side is the left
	 * @param parts the settings of the entry, the pits and the exit
	 */
	private void notTrackBorders(Segment outside, boolean left, Pits.Generator parts)
	{
		String style = left ? outside.getValidLeftBorderStyle(context) : outside.getValidRightBorderStyle(context);
		String surface = left ? outside.getValidLeftBorderSurface(context) : outside.getValidRightBorderSurface(context);
		double width = left ? outside.getValidLeftBorderWidth(context) : outside.getValidRightBorderWidth(context);
		Pits.GeneratorPart entry = parts.getEntry(), pits = parts.getPits(), exit = parts.getExit();
		if (sameBorder(entry.getBorderSurface(), entry.getBorderWidth(), surface, width) || !(entry.getBorderWidth() > 0))
		{
			entry.setBorderSurface(SegmentSide.DEFAULT_PIT_ENTRY_BORDER_SURFACE);
			entry.setBorderWidth(SegmentSide.DEFAULT_PIT_ENTRY_BORDER_WIDTH);
		}
		if (sameBorder(exit.getBorderSurface(), exit.getBorderWidth(), surface, width) || !(exit.getBorderWidth() > 0))
		{
			exit.setBorderSurface(SegmentSide.DEFAULT_PIT_EXIT_BORDER_SURFACE);
			exit.setBorderWidth(SegmentSide.DEFAULT_PIT_EXIT_BORDER_WIDTH);
		}
		if (style != null && style.equals(pits.getBorderType()) && sameBorder(pits.getBorderSurface(), pits.getBorderWidth(), surface, width))
		{
			pits.setBorderType(SegmentSide.DEFAULT_PIT_PITS_BORDER_STYLE);
			pits.setBorderSurface(SegmentSide.DEFAULT_PIT_PITS_BORDER_SURFACE);
			pits.setBorderHeight(SegmentSide.DEFAULT_PIT_PITS_BORDER_HEIGHT);
			pits.setBorderWidth(SegmentSide.DEFAULT_PIT_PITS_BORDER_WIDTH);
		}
	}

	/**
	 * Whether a border is the track's.
	 *
	 * @param surface the border's surface
	 * @param width its width, m
	 * @param trackSurface the track's border's surface
	 * @param trackWidth the track's border's width, m
	 * @return whether they're the same, to a millimetre
	 */
	private static boolean sameBorder(String surface, double width, String trackSurface, double trackWidth)
	{
		return surface != null && surface.equals(trackSurface) && !Double.isNaN(width) && Math.abs(width - trackWidth) < 0.001;
	}

	/**
	 * Returns pit-appropriate border values from a segment side. Uses the segment's
	 * own values when explicitly set, otherwise the pits defaults (height 1.0, width
	 * 0.5, wall surface) which are more appropriate for a pit border than the
	 * entry/exit defaults of 0.
	 *
	 * @param side the segment's side
	 * @param part the part they're given to
	 */
	private static void readBorderValues(SegmentSide side, Pits.GeneratorPart part)
	{
		part.setBorderType(side.getBorderStyle());
		part.setBorderSurface(valueOrDefault(side.getBorderSurface(), SegmentSide.DEFAULT_PIT_PITS_BORDER_SURFACE));
		// (CSR: a border with start and end heights in place of its height: its start height)
		part.setBorderHeight(valueOrDefault(side.getBorderHeight(), valueOrDefault(side.getBorderStartHeight(), SegmentSide.DEFAULT_PIT_PITS_BORDER_HEIGHT)));
		part.setBorderWidth(valueOrDefault(side.getBorderWidth(), SegmentSide.DEFAULT_PIT_PITS_BORDER_WIDTH));
	}

	/**
	 * A value, or its default.
	 *
	 * @param value the value, NaN when not set
	 * @param defaultValue the default
	 * @return the value if explicitly set (not NaN), otherwise the default
	 */
	private static double valueOrDefault(double value, double defaultValue)
	{
		return Double.isNaN(value) ? defaultValue : value;
	}

	/**
	 * A value, or its default.
	 *
	 * @param value the value, null or empty when not set
	 * @param defaultValue the default
	 * @return the value if explicitly set (not null/empty), otherwise the default
	 */
	private static String valueOrDefault(String value, String defaultValue)
	{
		return value != null && !value.isEmpty() ? value : defaultValue;
	}

	/**
	 * A key of the pit side of the segments the generator changes, from the one
	 * before the pit entry to the one after the pit exit, so a change to them since
	 * the generator made them can be told.
	 *
	 * @return the key, 0 when the track's pits have no entry or exit
	 */
	public int pitSegmentsKey()
	{
		Pits pits = context.getPits();
		SegmentVector data = context.getTrackData().getSegments();
		Segment entry = data.getSegmentFromName(pits.getEntry());
		Segment exit = data.getSegmentFromName(pits.getExit());
		if (entry == null || exit == null || data.isEmpty())
			return 0;
		boolean left = onLeft(pits);
		int n = data.size();
		int from = (data.indexOf(entry) - 1 + n) % n, to = (data.indexOf(exit) + 1) % n;
		StringBuilder key = new StringBuilder();
		for (int i = from, count = 0; count < n; i = (i + 1) % n, count++)
		{
			Segment segment = data.get(i);
			SegmentSide side = left ? segment.getLeft() : segment.getRight();
			key.append(segment.getName()).append('|').append(side.getSideSurface()).append('|')
				.append(side.getSideStartWidth()).append('|').append(side.getSideEndWidth()).append('|')
				.append(side.getBorderStyle()).append('|').append(side.getBorderSurface()).append('|')
				.append(side.getBorderWidth()).append('|').append(side.getBorderHeight()).append('|')
				.append(side.getBarrierHeight()).append('|').append(side.getBarrierWidth());
			// only when set, so the keys of tracks without them stay as they were
			if (!Double.isNaN(side.getBorderStartWidth()) || !Double.isNaN(side.getBorderEndWidth()))
				key.append('|').append(side.getBorderStartWidth()).append('|').append(side.getBorderEndWidth());
			if (!Double.isNaN(side.getBorderStartHeight()) || !Double.isNaN(side.getBorderEndHeight()))
				key.append("|h").append(side.getBorderStartHeight()).append('|').append(side.getBorderEndHeight());
			key.append('\n');
			if (i == to)
				break;
		}
		return key.toString().hashCode();
	}

	/**
	 * The segments the entry goes on from and the exit goes back to.
	 *
	 * @param lengths when the pits are added using lengths, where the parts are
	 *        to go; null when the pit segments are named
	 * @param entryName the pit entry's name, when they're named
	 * @param exitName the pit exit's name, when they're named
	 * @return the segment before the pit entry and the one after the pit exit:
	 *         using lengths, the segments where the entry will start and the exit
	 *         will end, as the pit segments are only made when the pits are added;
	 *         null for one that isn't found
	 */
	public Segment[] neighbors(PitLengths lengths, String entryName, String exitName)
	{
		Segment[] neighbors = new Segment[2];
		SegmentVector data = context.getTrackData().getSegments();
		int n = data.size();
		if (n == 0)
			return neighbors;
		if (lengths != null)
		{
			double[] pos = positions(context);
			double trackLength = pos[n];
			double entry = lengths.entryLength;
			double pitsLength = lengths.pitsLength;
			double offset = lengths.offset();
			double exit = lengths.exitLength;
			if (!(trackLength > 0) || !(entry > 0) || !(pitsLength > 0) || !(exit > 0) || Double.isNaN(offset))
				return neighbors;
			// just before the entry and just after the exit
			neighbors[0] = segmentOver(PitLengths.wrap(offset - entry - 0.02, trackLength), pos);
			neighbors[1] = segmentOver(PitLengths.wrap(offset + pitsLength + exit + 0.02, trackLength), pos);
			return neighbors;
		}
		Segment pitEntry = data.getSegmentFromName(entryName == null ? null : entryName.trim());
		if (pitEntry != null)
		{
			neighbors[0] = pitEntry.getPreviousShape();
			if (neighbors[0] == null)
				neighbors[0] = data.get(n - 1);
		}
		Segment pitExit = data.getSegmentFromName(exitName == null ? null : exitName.trim());
		if (pitExit != null)
		{
			neighbors[1] = pitExit.getNextShape();
			if (neighbors[1] == null)
				neighbors[1] = data.get(0);
		}
		return neighbors;
	}

	/**
	 * The segment over a distance along the track.
	 *
	 * @param at the distance, m
	 * @param pos where the segments start (positions)
	 * @return the segment, or null when there are none
	 */
	private Segment segmentOver(double at, double[] pos)
	{
		SegmentVector data = context.getTrackData().getSegments();
		for (int i = 0; i < data.size(); i++)
			if (at >= pos[i] && at < pos[i + 1])
				return data.get(i);
		return data.isEmpty() ? null : data.get(data.size() - 1);
	}

	/**
	 * The side surfaces the entry and the exit go on from, as the game reads them.
	 *
	 * @param paved whether the entry and exit are paved by default (using lengths,
	 *        without variable-width borders)
	 * @param right whether the pit side is the right
	 * @param neighbors the segment before the entry and the one after the exit
	 *        (neighbors)
	 * @return the side surfaces of the segment before the entry and the one after
	 *         the exit; null for one that isn't found
	 */
	public String[] neighborSideSurfaces(boolean paved, boolean right, Segment[] neighbors)
	{
		String[] surfaces = new String[2];
		if (context.getTrackData().getSegments().isEmpty())
			return surfaces;
		// using lengths without variable-width borders, the entry and exit are paved
		if (paved)
			return new String[] {SegmentSide.DEFAULT_PIT_ENTRY_SURFACE, SegmentSide.DEFAULT_PIT_EXIT_SURFACE};
		if (neighbors[0] != null)
			surfaces[0] = right ? neighbors[0].getValidRightSideSurface(context) : neighbors[0].getValidLeftSideSurface(context);
		if (neighbors[1] != null)
			surfaces[1] = right ? neighbors[1].getValidRightSideSurface(context) : neighbors[1].getValidLeftSideSurface(context);
		return surfaces;
	}

	/**
	 * The entry's and exit's default border surface.
	 *
	 * @param paved whether the entry and exit are paved by default (using lengths,
	 *        without variable-width borders)
	 * @return the border with the dotted line when they're paved by default,
	 *         otherwise the default pit entry border
	 */
	public static String defaultEntryBorderSurface(boolean paved)
	{
		return paved ? DOTTED_BORDER_SURFACE : SegmentSide.DEFAULT_PIT_ENTRY_BORDER_SURFACE;
	}

	/**
	 * With variable-width borders: the widths the generator uses for the entry and
	 * the exit: the entry's go from the end of the segment before it to the pit lane
	 * (the border 3 times the pit width, no side), and the exit's from the pit lane
	 * to the start of the segment after it.
	 *
	 * @param pitWidth the width of a pit, m: NaN for the track's pits'
	 * @param right whether the pit side is the right
	 * @param neighbors the segment before the entry and the one after the exit
	 *        (neighbors)
	 * @return the entry's border start and end widths and side start and end
	 *         widths, then the exit's, to a millimetre; NaN for those of a segment
	 *         that isn't found
	 */
	public double[] taperWidths(double pitWidth, boolean right, Segment[] neighbors)
	{
		double[] widths = new double[8];
		Arrays.fill(widths, Double.NaN);
		Pits pits = context.getPits();
		double lane = width((Double.isNaN(pitWidth) ? pits.getValidWidth() : pitWidth) * 3);
		widths[1] = lane;
		widths[3] = 0;
		widths[4] = lane;
		widths[6] = 0;
		if (context.getTrackData().getSegments().isEmpty())
			return widths;
		if (neighbors[0] != null)
		{
			GameSides.State state = GameSides.of(neighbors[0], right, context);
			widths[0] = width(state.borderEndWidth);
			widths[2] = width(state.sideEndWidth);
		}
		if (neighbors[1] != null)
		{
			GameSides.State state = GameSides.of(neighbors[1], right, context);
			widths[5] = width(state.borderStartWidth);
			widths[7] = width(state.sideStartWidth);
		}
		return widths;
	}

	/**
	 * A width to show.
	 *
	 * @param value the width, m
	 * @return it to the millimetre
	 */
	private static double width(double value)
	{
		return Math.round(value * 1000) / 1000.0;
	}

	/**
	 * The segments the pits are in.
	 *
	 * @return the names of the segments the pits are in, as the game places them,
	 *         or null when it places none (a separate pit path, or no pits)
	 */
	private Set<String> pitBoxSegments()
	{
		GameTrack.PitLayout layout = pitLayout();
		if (layout == null)
			return null;
		Set<String> names = new HashSet<String>();
		for (GameTrack.LocalPos pit : layout.pits)
			names.add(pit.seg.name);
		if (layout.endName != null)
			names.add(layout.endName);
		return names;
	}

	/**
	 * The pit lane's surface where there are no pits.
	 *
	 * @param boxSurface the pits' surface
	 * @param entrySurface the entry's surface
	 * @return the pit surface without its pit box markings ("asphalt" for
	 *         "asphalt-pits"), or else the entry's surface
	 */
	private String laneSurface(String boxSurface, String entrySurface)
	{
		if (boxSurface != null && boxSurface.endsWith("-pits"))
		{
			String plain = boxSurface.substring(0, boxSurface.length() - "-pits".length());
			if (RoadTexture.findSurface(context, plain) != null)
				return plain;
		}
		return entrySurface;
	}

	/**
	 * Whether a side has a barrier of its own, not the one before it going on: then
	 * its style is set, and its width and height go with it (a wall after a fence
	 * without its width would have none).
	 *
	 * @param side the segment's side
	 * @return whether it has
	 */
	private static boolean ownBarrier(SegmentSide side)
	{
		return side.getBarrierStyle() != null && !side.getBarrierStyle().isEmpty();
	}

	/**
	 * A part's side surface.
	 *
	 * @param part the part
	 * @param trackSurface the track's next to it
	 * @return the part's, or the track's when it has none
	 */
	private static String sideSurface(Pits.GeneratorPart part, String trackSurface)
	{
		return part.getSurface() == null ? trackSurface : part.getSurface();
	}

	/**
	 * Gives the pit side of the segments from the track's pit entry to its pit exit
	 * a pit lane, from the parts' settings: the entry's and exit's border is flat
	 * (plan, 0 high) and their side narrows to nothing and widens back; the pits'
	 * side is the pit lane (3 times the pit width) less their border, the pit wall.
	 * The pits go where the game places them with the segments as they are.
	 *
	 * @param parts the settings of the entry (its border's surface and width, its
	 *        side's surface, null for the track's before it, and with
	 *        variable-width borders its widths, NaN for the defaults), the pits (their
	 *        surface, border type, and but for "none" their border's surface, height
	 *        and width) and the exit (as the entry's, the track's after it)
	 * @return what stopped the pits being added, or null when they were
	 */
	public Problem addPits(Pits.Generator parts)
	{
		Pits pits = context.getPits();
		SegmentVector data = context.getTrackData().getSegments();
		Segment pitEntry = null;
		Segment pitStart = null;
		Segment pitEnd = null;
		Segment pitExit = null;

		Iterator<Segment> it = data.iterator();
		while (it.hasNext())
		{
			Segment obj = it.next();
			String name = obj.getName();
			if (name.equals(pits.getEntry()))
				pitEntry = obj;
			if (name.equals(pits.getStart()))
				pitStart = obj;
			if (name.equals(pits.getEnd()))
				pitEnd = obj;
			if (name.equals(pits.getExit()))
				pitExit = obj;
		}

		// no side is right, as in the games

		if (pitEntry == null)
		{
			if (pits.getEntry() == null || pits.getEntry().isEmpty())
				return new Problem("Pit Entry", "No pit entry specified.", false, false);
			return new Problem("Pit Entry", "Pit entry " + pits.getEntry() + " not found.", false, false);
		}

		if (pitStart == null)
		{
			if (pits.getStart() == null || pits.getStart().isEmpty())
				return new Problem("Pit Start", "No pit start specified.", true, false);
			return new Problem("Pit Start", "Pit start " + pits.getStart() + " not found.", true, false);
		}

		if (pitEnd == null)
		{
			if (pits.getEnd() == null || pits.getEnd().isEmpty())
				return new Problem("Pit End", "No pit end specified.", true, false);
			return new Problem("Pit End", "Pit end " + pits.getEnd() + " not found.", true, false);
		}

		if (pitExit == null)
		{
			if (pits.getExit() == null || pits.getExit().isEmpty())
				return new Problem("Pit Exit", "No pit exit specified.", false, false);
			return new Problem("Pit Exit", "Pit exit " + pits.getExit() + " not found.", false, false);
		}

		// with variable-width borders (CSR, experimental): not over a plan border with a
		// wall or catch fence inside it (a run-off's), which would stand in the pit lane
		String runoff = runoffWallProblem(data, data.indexOf(pitEntry), data.indexOf(pitExit), !onLeft(pits));
		if (runoff != null)
			return new Problem("Add Pits", runoff, false, true);

		// where the game puts the pits, from the segments as they are: the generator
		// only changes their sides
		Set<String> boxSegments = pitBoxSegments();

		SegmentSide side = null;
		double borderWidth = 0;
		double sideWidth = 0;
		Segment nextSegment = pitExit.getNextShape();
		if (nextSegment == null && !data.isEmpty())
			nextSegment = data.get(0);
		if (nextSegment == null)
			return new Problem("Add Pits", null, false, false);
		if (onLeft(pits))
		{
			keepBorderWidth(nextSegment, false);
			nextSegment.getLeft().setBorderSurface(nextSegment.getValidLeftBorderSurface(context));
			nextSegment.getLeft().setBorderStyle(nextSegment.getValidLeftBorderStyle(context));

			nextSegment.getLeft().setSideStartWidth(nextSegment.getValidLeftSideStartWidth(context));
			nextSegment.getLeft().setSideSurface(nextSegment.getValidLeftSideSurface(context));

			nextSegment.getLeft().setBarrierWidth(nextSegment.getValidLeftBarrierWidth(context));
			nextSegment.getLeft().setBarrierHeight(nextSegment.getValidLeftBarrierHeight(context));
			nextSegment.getLeft().setBarrierSurface(nextSegment.getValidLeftBarrierSurface(context));
			nextSegment.getLeft().setBarrierStyle(nextSegment.getValidLeftBarrierStyle(context));

			side = pitExit.getLeft();
			borderWidth = GameSides.of(nextSegment, false, context).borderStartWidth;
			sideWidth = nextSegment.getLeft().getSideStartWidth();
		}
		else
		{
			keepBorderWidth(nextSegment, true);
			nextSegment.getRight().setBorderSurface(nextSegment.getValidRightBorderSurface(context));
			nextSegment.getRight().setBorderStyle(nextSegment.getValidRightBorderStyle(context));

			nextSegment.getRight().setSideStartWidth(nextSegment.getValidRightSideStartWidth(context));
			nextSegment.getRight().setSideSurface(nextSegment.getValidRightSideSurface(context));

			nextSegment.getRight().setBarrierWidth(nextSegment.getValidRightBarrierWidth(context));
			nextSegment.getRight().setBarrierHeight(nextSegment.getValidRightBarrierHeight(context));
			nextSegment.getRight().setBarrierSurface(nextSegment.getValidRightBarrierSurface(context));
			nextSegment.getRight().setBarrierStyle(nextSegment.getValidRightBarrierStyle(context));

			side = pitExit.getRight();
			borderWidth = GameSides.of(nextSegment, true, context).borderStartWidth;
			sideWidth = nextSegment.getRight().getSideStartWidth();
		}

		Pits.GeneratorPart exitPart = parts.getExit();
		// the exit's barrier is the one after it, so it goes on unchanged: the
		// segments only get a barrier from the one before them, the pit end
		SegmentSide after = onLeft(pits) ? nextSegment.getLeft() : nextSegment.getRight();
		double barrierWidthAfter = after.getBarrierWidth();
		double barrierHeightAfter = after.getBarrierHeight();
		int start = data.indexOf(pitExit);
		int end = data.indexOf(pitEnd);
		int count;
		if (start < end)
			count = start + data.size() - end;
		else
			count = start - end;

		for (int i = 0; i < count; i++)
		{
			// the exit can be after the start line and the end before it
			int index = Math.floorMod(start - i, data.size());
			side = onLeft(pits) ? data.get(index).getLeft() : data.get(index).getRight();
			// exit border is always "plan" with height 0 (driveable surface)
			side.setBorderStyle("plan");
			side.setBorderSurface(exitPart.getBorderSurface());
			side.setBorderHeight(0);
			side.setBorderWidth(exitPart.getBorderWidth());
			side.setSideSurface(sideSurface(exitPart, after.getSideSurface()));
			if (!ownBarrier(side))
			{
				side.setBarrierHeight(barrierHeightAfter);
				side.setBarrierWidth(barrierWidthAfter);
			}
		}
		// from the pit lane's width at the pit end down to the side after the exit,
		// evenly over all the exit's segments
		List<Segment> exitSegments = new ArrayList<Segment>();
		for (int i = count - 1; i >= 0; i--)
			exitSegments.add(data.get(Math.floorMod(start - i, data.size())));
		if (context.getVariableBorderWidth())
			// the border narrows from the pits' width to the one after the exit, and
			// the side widens from nothing to the one after, unless other widths are given
			taperBorder(exitSegments, onLeft(pits),
				valueOrDefault(exitPart.getBorderStartWidth(), pits.getValidWidth() * 3),
				valueOrDefault(exitPart.getBorderEndWidth(), borderWidth),
				valueOrDefault(exitPart.getSideStartWidth(), 0),
				valueOrDefault(exitPart.getSideEndWidth(), sideWidth));
		else
			taper(exitSegments, onLeft(pits), pits.getValidWidth() * 3, borderWidth + sideWidth, exitPart.getBorderWidth());

		Segment previousSegment = pitEntry.getPreviousShape();
		if (previousSegment == null)
			previousSegment = data.get(data.size() - 1);

		if (onLeft(pits))
		{
			keepBorderWidth(previousSegment, false);
			previousSegment.getLeft().setBorderSurface(previousSegment.getValidLeftBorderSurface(context));
			previousSegment.getLeft().setBorderStyle(previousSegment.getValidLeftBorderStyle(context));

			previousSegment.getLeft().setSideStartWidth(previousSegment.getValidLeftSideStartWidth(context));
			previousSegment.getLeft().setSideSurface(previousSegment.getValidLeftSideSurface(context));

			previousSegment.getLeft().setBarrierWidth(previousSegment.getValidLeftBarrierWidth(context));
			previousSegment.getLeft().setBarrierHeight(previousSegment.getValidLeftBarrierHeight(context));
			previousSegment.getLeft().setBarrierSurface(previousSegment.getValidLeftBarrierSurface(context));
			previousSegment.getLeft().setBarrierStyle(previousSegment.getValidLeftBarrierStyle(context));

			side = pitEntry.getLeft();
			borderWidth = previousSegment.getValidLeftBorderEndWidth(context);
			sideWidth = previousSegment.getValidLeftSideEndWidth(context);
		}
		else
		{
			keepBorderWidth(previousSegment, true);
			previousSegment.getRight().setBorderSurface(previousSegment.getValidRightBorderSurface(context));
			previousSegment.getRight().setBorderStyle(previousSegment.getValidRightBorderStyle(context));

			previousSegment.getRight().setSideStartWidth(previousSegment.getValidRightSideStartWidth(context));
			previousSegment.getRight().setSideSurface(previousSegment.getValidRightSideSurface(context));

			previousSegment.getRight().setBarrierWidth(previousSegment.getValidRightBarrierWidth(context));
			previousSegment.getRight().setBarrierHeight(previousSegment.getValidRightBarrierHeight(context));
			previousSegment.getRight().setBarrierSurface(previousSegment.getValidRightBarrierSurface(context));
			previousSegment.getRight().setBarrierStyle(previousSegment.getValidRightBarrierStyle(context));

			side = pitEntry.getRight();
			borderWidth = previousSegment.getValidRightBorderEndWidth(context);
			sideWidth = previousSegment.getValidRightSideEndWidth(context);
		}

		Pits.GeneratorPart entryPart = parts.getEntry();
		// its side surface was set above to the one the game uses
		SegmentSide before = onLeft(pits) ? previousSegment.getLeft() : previousSegment.getRight();
		start = data.indexOf(pitEntry);
		end = data.indexOf(pitStart);
		if (start > end)
			count = end + data.size() - start;
		else
			count = end - start;

		for (int i = 0; i < count; i++)
		{
			int index = (start + i) % data.size();
			side = onLeft(pits) ? data.get(index).getLeft() : data.get(index).getRight();
			// entry border is always "plan" with height 0 (driveable surface)
			side.setBorderStyle("plan");
			side.setBorderSurface(entryPart.getBorderSurface());
			side.setBorderHeight(0);
			side.setBorderWidth(entryPart.getBorderWidth());
			side.setSideSurface(sideSurface(entryPart, before.getSideSurface()));
			// the barrier goes on from the segment before the entry, but where a segment has its own
			if (!ownBarrier(side))
			{
				side.setBarrierHeight(Double.NaN);
				side.setBarrierWidth(Double.NaN);
			}
		}
		// from the side before the entry up to the pit lane's width at the pit start,
		// evenly over all the entry's segments
		List<Segment> entrySegments = new ArrayList<Segment>();
		for (int i = 0; i < count; i++)
			entrySegments.add(data.get((start + i) % data.size()));
		if (context.getVariableBorderWidth())
			// the border widens from the one before the entry to the pits' width, and
			// the side narrows from the one before to nothing, unless other widths are given
			taperBorder(entrySegments, onLeft(pits),
				valueOrDefault(entryPart.getBorderStartWidth(), borderWidth),
				valueOrDefault(entryPart.getBorderEndWidth(), pits.getValidWidth() * 3),
				valueOrDefault(entryPart.getSideStartWidth(), sideWidth),
				valueOrDefault(entryPart.getSideEndWidth(), 0));
		else
			taper(entrySegments, onLeft(pits), borderWidth + sideWidth, pits.getValidWidth() * 3, entryPart.getBorderWidth());

		Pits.GeneratorPart pitPart = parts.getPits();
		String boxSurface = pitPart.getSurface();
		// the entry's side can be the track's grass or sand now: the lane is paved
		String entrySurface = sideSurface(entryPart, before.getSideSurface());
		String laneSurface = laneSurface(boxSurface, roadSurface(entrySurface) ? entrySurface : SegmentSide.DEFAULT_PIT_ENTRY_SURFACE);
		start = data.indexOf(pitStart);
		end = data.indexOf(pitEnd);
		if (start > end)
			count = end + data.size() - start + 1;
		else
			count = end - start + 1;

		for (int i = 0; i < count; i++)
		{
			int index = (start + i) % data.size();
			side = onLeft(pits) ? data.get(index).getLeft() : data.get(index).getRight();
			double width = pits.getValidWidth() * 3;
			String borderType = pitPart.getBorderType();
			if (borderType.equals("none"))
			{
				// no border: one without a width, set so the entry's isn't inherited;
				// the side is the whole pit lane
				side.setBorderHeight(0);
				side.setBorderWidth(0);
				side.setBorderSurface(boxSurface);
				side.setBorderStyle("plan");
			}
			else
			{
				side.setBorderHeight(pitPart.getBorderHeight());
				side.setBorderWidth(pitPart.getBorderWidth());
				side.setBorderSurface(pitPart.getBorderSurface());
				side.setBorderStyle(borderType);
				width -= side.getBorderWidth();
			}
			side.setSideStartWidth(width);
			side.setSideEndWidth(width);
			// the pit boxes' markings only where there are pits
			Segment segment = data.get(index);
			side.setSideSurface(boxSegments == null || boxSegments.contains(segment.getName()) ? boxSurface : laneSurface);
			// the barrier goes on from the track: the game doesn't draw it along the
			// pit buildings, but cars still hit it there
			if (!ownBarrier(side))
			{
				side.setBarrierHeight(Double.NaN);
				side.setBarrierWidth(Double.NaN);
			}
		}
		return null;
	}

	/**
	 * Works the segments' values and shapes out again, as the editor's view does when
	 * it redraws.
	 *
	 * @param context the track
	 */
	private static void reshape(TrackContext context)
	{
		context.getTrackData().calculateSegmentValues(context);
		utils.Properties.getInstance().setCurrentA(0);
		utils.Properties.getInstance().setCurrentY(0);
		utils.Properties.getInstance().setCurrentX(0);
		int i = 0;
		for (Segment segment : context.getTrackData().getSegments())
		{
			segment.setCount(++i);
			try
			{
				segment.calcShape(context);
			}
			catch (Exception e)
			{
				// a segment that can't be shaped is left as it is, as the view does
			}
		}
	}

	/**
	 * A length as the messages give it.
	 *
	 * @param value the length, m
	 * @return the value without trailing zeros, to the cm
	 */
	private static String meters(double value)
	{
		String text = String.format(java.util.Locale.US, "%.2f", value);
		if (text.contains("."))
			text = text.replaceAll("0+$", "").replaceAll("\\.$", "");
		return "-0".equals(text) ? "0" : text;
	}
}
