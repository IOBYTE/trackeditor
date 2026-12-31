package utils.circuit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import utils.GameType;
import utils.NewTrack;
import utils.Properties;
import utils.SegmentVector;
import utils.TrackData;
import utils.TrackFitter;
import utils.check.LoadedTrack;
import utils.undo.UndoGroup;
import utils.undo.UndoInterface;

/**
 * Checks the barriers a tight turn brings in blended back out beside it
 * (TightTurnBlend), on a track made up here for each game: two straights and two
 * hairpins, the sides wider than there's room for inside the hairpins. It fails when:
 * <ul>
 * <li>there's no step to blend first, or one is left after;</li>
 * <li>the ramp isn't as long as asked (a segment ends there) and straight, or a side
 * further away, on the outside or in the turn changes;</li>
 * <li>a curb in the turn, or a pit lane's side, isn't minded;</li>
 * <li>doing it again changes something, undoing it doesn't put it all back, or a
 * length of 0 or CSR's experimental variable widths do anything;</li>
 * <li>where the segments start along the import's data isn't carried on to the pieces.</li>
 * </ul>
 * Usage: TightTurnsCheck (no arguments)
 */
public class TightTurnsCheck
{
	/** the straights' length, the hairpins' radius, the road's width and the sides', m */
	private static final double	STRAIGHT	= 200, RADIUS = 12, WIDTH = 10, SIDE = 15;

	private static int			failed;

	private TightTurnsCheck()
	{
	}

	/**
	 * Runs the checks.
	 *
	 * @param args none
	 * @throws Exception a segment's shape can't be worked out
	 */
	public static void main(String[] args) throws Exception
	{
		for (GameType game : new GameType[] { GameType.SPEED_DREAMS, GameType.TORCS, GameType.CARS_SPORTS_RACING })
		{
			blended(game, 30, 0);
			blended(game, 50, 1.234);
			// longer than the straights: the ramps from both ends meet
			LoadedTrack t = track(game, 0);
			int[] changed = new int[2];
			TightTurnBlend.imported(t, 300, null, () -> shapes(t), changed);
			check(worst(t, 0) < 0.0005 && changed[0] > 0, game + ", 300 m: no step left where the ramps meet", worst(t, 0) + " m");
		}
		spirals(30);
		spirals(55);
		// not asked for
		LoadedTrack none = track(GameType.SPEED_DREAMS, 0);
		String was = sides(none);
		int[] changed = new int[2];
		TightTurnBlend.imported(none, 0, null, () -> shapes(none), changed);
		check(was.equals(sides(none)) && changed[0] == 0, "0 m: a step, as before", "");
		LoadedTrack variable = track(GameType.CARS_SPORTS_RACING, 0);
		variable.setVariableBorderWidthPreference(true);
		variable.getTrackData().getHeader().setVersion(4);
		was = sides(variable);
		TightTurnBlend.imported(variable, 30, null, () -> shapes(variable), changed);
		check(variable.getVariableBorderWidth() && was.equals(sides(variable)), "variable widths: nothing changes", "");
		// a pit lane beside the start of the turn's way out
		LoadedTrack pits = track(GameType.SPEED_DREAMS, 0);
		Pits p = new Pits();
		p.setSide("left");
		String straight = pits.getTrackData().getSegments().get(2).getName();
		p.setEntry(straight);
		p.setStart(straight);
		p.setEnd(straight);
		p.setExit(straight);
		pits.getTrackData().getMainTrack().setPits(p);
		TightTurnBlend.imported(pits, 30, null, () -> shapes(pits), changed);
		boolean kept = false;
		for (Segment s : pits.getTrackData().getSegments())
			if (s.getName().equals(straight))
			{
				GameSides.State state = GameSides.of(s, false, pits);
				kept = Math.abs(s.getLength() - STRAIGHT) < 0.01 && state.sideStartWidth == SIDE && state.sideEndWidth == SIDE;
			}
		check(kept && changed[0] > 0, "the pit lane's side is left as it is, the other straight's blended", "");
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** Blends the track's barriers and checks them, with a curb this wide in the hairpins. */
	private static void blended(GameType game, double length, double curb) throws Exception
	{
		String what = String.format(Locale.US, "%s, %.0f m%s: ", game, length, curb > 0 ? ", curbs in the hairpins" : "");
		LoadedTrack t = track(game, curb);
		SegmentVector segments = t.getTrackData().getSegments();
		double step = worst(t, 0), inside = GameSides.of(segments.get(1), false, t).sideStartWidth;
		check(step > 5, what + "the hairpins' barriers step in", String.format(Locale.US, "%.2f m", step));

		// as the barriers' import does it, with undo steps
		String was = sides(t);
		UndoGroup undo = new UndoGroup();
		double[] starts = BarrierSides.segmentStarts(segments);
		List<Double> cuts = TightTurnBlend.cuts(t, null, length, starts);
		check(cuts.size() == 4, what + "a segment ends where each ramp does", cuts.toString());
		SegmentCuts.split(t, cuts, starts, new ArrayList<Double>(), undo);
		shapes(t);
		int[] changed = new int[1];
		undo.add(TightTurnBlend.apply(t, length, changed));
		shapes(t);
		check(changed[0] == 4, what + "four sides blended", changed[0] + "");
		check(worst(t, 0) < 0.0005, what + "no step left", String.format(Locale.US, "%.3f m", worst(t, 0)));
		double off = 0, outside = 0, turn = 0, at = 0, lap = 0;
		for (Segment s : segments)
			lap += s.getLength();
		double arc = Math.PI * RADIUS;
		for (Segment s : segments)
		{
			GameSides.State left = GameSides.of(s, false, t), right = GameSides.of(s, true, t);
			outside = Math.max(outside, Math.max(Math.abs(right.sideStartWidth - SIDE), Math.abs(right.sideEndWidth - SIDE)));
			if (s instanceof Curve)
				turn = Math.max(turn, Math.abs(left.sideStartWidth - inside));
			else
				for (int e = 0; e < 2; e++)
				{
					// how far from the nearest hairpin
					double x = (at + e * s.getLength()) % (STRAIGHT + arc), d = Math.min(x, Math.abs(STRAIGHT - x));
					double want = inside + curb + (SIDE - inside - curb) * Math.min(1, d / length);
					off = Math.max(off, Math.abs((e == 0 ? left.borderStartWidth + left.sideStartWidth : left.borderEndWidth + left.sideEndWidth) - want));
				}
			at += s.getLength();
		}
		check(off < 0.03, what + "out in a straight ramp that long, and as they were beyond it", String.format(Locale.US, "%.3f m off at most", off));
		check(outside == 0 && turn == 0, what + "the outside and the hairpins as they were", outside + ", " + turn);
		// again: nothing more
		String now = sides(t);
		int[] again = new int[1];
		UndoInterface more = TightTurnBlend.apply(t, length, again);
		check(more == null && again[0] == 0 && TightTurnBlend.cuts(t, null, length, BarrierSides.segmentStarts(segments)).isEmpty() && now.equals(sides(t)),
			what + "again, nothing changes", again[0] + "");
		undo.undo();
		shapes(t);
		check(was.equals(sides(t)), what + "undone, all as it was", "");
		undo.redo();
		shapes(t);
		check(now.equals(sides(t)), what + "and redone", "");

		// an import's: where the segments start along the data, here 1.01 times the track
		LoadedTrack fresh = track(game, curb);
		double[] data = BarrierSides.segmentStarts(fresh.getTrackData().getSegments());
		for (int i = 0; i < data.length; i++)
			data[i] *= 1.01;
		int[] both = new int[2];
		double[] carried = TightTurnBlend.imported(fresh, length, data, () -> shapes(fresh), both);
		shapes(fresh);
		double[] built = BarrierSides.segmentStarts(fresh.getTrackData().getSegments());
		double apart = carried.length == built.length ? 0 : 1e9;
		for (int i = 0; i < built.length && apart < 1e9; i++)
			apart = Math.max(apart, Math.abs(carried[i] - 1.01 * built[i]));
		check(both[0] == 4 && both[1] == 4 && apart < 0.02, what + "an import's, the pieces' starts along its data with them", String.format(Locale.US, "%.4f m", apart));
	}

	/**
	 * Spirals into and out of a hairpin, much longer by the game's formula than along the
	 * road: checks how far along the road the ramps go.
	 */
	private static void spirals(double length) throws Exception
	{
		String what = String.format(Locale.US, "spirals, %.0f m: ", length);
		LoadedTrack t = track(GameType.SPEED_DREAMS, 0);
		SegmentVector segments = t.getTrackData().getSegments();
		// the hairpin, a spiral either side of it
		for (int way = 0; way < 2; way++)
		{
			Curve c = new Curve();
			c.setType("lft");
			c.setRadiusStart(way == 0 ? 600 : 40);
			c.setRadiusEnd(way == 0 ? 40 : 600);
			c.setArcDeg(60);
			c.setName("spiral " + (way + 1));
			segments.insertElementAt(c, way == 0 ? 1 : 3);
		}
		Curve hairpin = (Curve) segments.get(2);
		double inside = GameSides.of(hairpin, false, t).sideStartWidth;
		for (Segment s : segments)
			if (s != hairpin && s != segments.get(5))
			{
				s.getLeft().setSideStartWidth(SIDE);
				s.getLeft().setSideEndWidth(SIDE);
			}
		hairpin.getLeft().setSideStartWidth(inside);
		hairpin.getLeft().setSideEndWidth(inside);
		shapes(t);
		double[] starts = BarrierSides.segmentStarts(segments);
		check(segments.get(1).getFormulaLength() > 1.5 * (starts[2] - starts[1]), what + "a spiral is much longer by its formula than along the road",
			String.format(Locale.US, "%.1f and %.1f m", segments.get(1).getFormulaLength(), starts[2] - starts[1]));
		double step = (starts[2] - starts[1]) / segments.get(1).nbSteps;
		int[] changed = new int[2];
		TightTurnBlend.imported(t, length, null, () -> shapes(t), changed);
		shapes(t);
		starts = BarrierSides.segmentStarts(segments);
		int h = segments.indexOf(hairpin);
		// how far along the road from the hairpin the side is first as wide as it was, each way
		double before = 1e9, after = 1e9;
		for (int s = h - 1; s >= 0 && before == 1e9; s--)
			if (GameSides.of(segments.get(s), false, t).sideStartWidth >= SIDE - 0.001)
				before = starts[h] - starts[s];
		for (int s = h + 1; s < segments.size() && after == 1e9; s++)
			if (GameSides.of(segments.get(s), false, t).sideEndWidth >= SIDE - 0.001)
				after = starts[s + 1] - starts[h + 1];
		check(Math.abs(before - length) <= step / 2 + 0.1 && Math.abs(after - length) <= step / 2 + 0.1, what + "the ramps are that long along the road, to the nearest step",
			String.format(Locale.US, "%.2f and %.2f m", before, after));
		check(worst(t, 0) < 0.0005, what + "no step left", String.format(Locale.US, "%.3f m", worst(t, 0)));
	}

	/** @return the most the edge on a hand (0 the left) steps out or in from one segment to the next, m */
	private static double worst(LoadedTrack t, int hand)
	{
		SegmentVector segments = t.getTrackData().getSegments();
		double worst = 0;
		for (int s = 0; s < segments.size(); s++)
		{
			GameSides.State a = GameSides.of(segments.get(s), hand == 1, t), b = GameSides.of(segments.get((s + 1) % segments.size()), hand == 1, t);
			worst = Math.max(worst, Math.abs(a.borderEndWidth + a.sideEndWidth - b.borderStartWidth - b.sideStartWidth));
		}
		return worst;
	}

	/** @return every segment's length and its sides' widths */
	private static String sides(LoadedTrack t)
	{
		StringBuilder b = new StringBuilder();
		for (Segment s : t.getTrackData().getSegments())
			for (int hand = 0; hand < 2; hand++)
			{
				GameSides.State state = GameSides.of(s, hand == 1, t);
				b.append(String.format(Locale.US, "%s %.3f %.4f %.4f %s; ", s.getName(), s.getLength(), state.sideStartWidth, state.sideEndWidth, state.barrierStyle));
			}
		return b.toString();
	}

	/** Two straights and two left hairpins, the sides fitted to the hairpins as an import's are. */
	private static LoadedTrack track(GameType game, double curb) throws Exception
	{
		Properties.setInstance(new Properties());
		LoadedTrack t = new LoadedTrack(game, "", "");
		TrackData data = new TrackData();
		t.setTrackData(data);
		data.getMainTrack().setProfilStepsLength(4);
		data.getMainTrack().setWidth(WIDTH);
		data.getMainTrack().setSurface("asphalt");
		for (SegmentSide side : new SegmentSide[] { data.getMainTrack().getLeft(), data.getMainTrack().getRight() })
		{
			side.setNewTrackDefaults();
			side.setBorderWidth(0);
			side.setSideStartWidth(SIDE);
			side.setSideEndWidth(SIDE);
		}
		SegmentVector track = new SegmentVector();
		for (int i = 0; i < 4; i++)
		{
			Segment s;
			if (i % 2 == 0)
			{
				s = new Straight();
				s.setLength(STRAIGHT);
			}
			else
			{
				Curve c = new Curve();
				c.setType("lft");
				c.setRadiusStart(RADIUS);
				c.setRadiusEnd(RADIUS);
				c.setArcDeg(180);
				s = c;
			}
			s.setName("piece " + (i + 1));
			s.getLeft().setBorderWidth(i % 2 == 0 ? 0 : curb);
			if (curb > 0)
				s.getLeft().setBorderStyle(i % 2 == 0 ? "plan" : "curb");
			track.add(s);
		}
		track.get(0).setHeightStart(0);
		track.get(3).setHeightEnd(0);
		data.setSegments(track);
		TrackFitter.fitSidesToCurves(track, t);
		shapes(t);
		return t;
	}

	private static void shapes(LoadedTrack t)
	{
		try
		{
			NewTrack.shapes(t);
		}
		catch (Exception e)
		{
			throw new IllegalStateException(e);
		}
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
