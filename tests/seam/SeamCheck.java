package utils.circuit;

import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import utils.GameType;
import utils.SegmentVector;
import utils.check.CheckMessage;
import utils.check.LoadedTrack;
import utils.check.TrackChecker;
import utils.check.TrackLoader;
import utils.geo.Barriers;
import utils.geo.Imagery;
import utils.geo.InvisibleBarriers;

/**
 * Runs the import's hairpin zippers on a track (as OsmFeaturesDialog does: zip,
 * split and join, till they need neither) and checks what they give. It fails on:
 * zippers that don't settle or fail; a hole in a zipped hairpin's sides, or two of
 * its sides overlapping; a T joint (a side's corner on another's edge, not at a
 * corner of it); the road moving (its height, or its edge off the old one by more
 * than a step's chord bows from its curve); a seam's corner the game builds at two
 * heights, one for each leg (the sides' heights given as the import gives them, the
 * ground taken as the road's heights spread round it, and the corners where the
 * sides meet levelled; and again with no ground heights, only levelled); and a checker warning more than
 * expected (as the zippers left it last time: see --update). With --settled, also on
 * the zippers needing anything at all the first time round: a track an import saved is
 * as its zippers left it, and importing it again, or zipping it again, must change
 * nothing (a corner worked out from segment ends a zipper made, not from the road, moves
 * the next time). Once they settle, they're worked out once more without what the rounds
 * before found (the mouths carried from round to round): that must ask for
 * nothing either, on any track, for the same reason.
 *
 * The segments are split as the import splits them (SegmentCuts.split: the step a cut
 * is in, and as far through it; the pieces as the file has them), so the zippers here
 * settle where the import's do: split its own way, a cut landed a few mm off the line
 * it was for, and the zipper asked for it again, a cut too near an end to be made.
 *
 * The import's other steps (road widths, kerbs, run-off) aren't run: only the
 * barrier plan and the zippers, on the track as it is, then the sides stopped at
 * their curves' centres as the import's last step stops them (so a zipper's corners
 * it moves are caught too).
 *
 * To find out why: --trace prints what the zippers did each round (Zipper.Result.trace:
 * how each hairpin was zipped, its seam's corners, what the Solver turned down and why,
 * the cuts it asked for), and --dump writes each zipped hairpin's sides, as they came
 * out, to a folder: a picture (SVG: each side a quad, coloured along the track so the
 * two legs differ, its segment named at its first step, the holes, overlaps and T
 * joints found marked) and a text file of the quads (for a script), one of each for
 * each hairpin (a failed one too, with nothing marked).
 *
 * Arguments: the track's folder (its XML, and source/osm_barriers.json, with
 * source/invisible_barriers.json if there is one), the file of the checker's
 * warnings expected after (each with how many, its places and segments' names left
 * out; - for none: the warnings aren't compared), then --update to write that file
 * again instead of comparing with it, --settled, --trace, --dump and the folder.
 */
public class SeamCheck
{
	/** how big a hole or an overlap has to be to count, m² */
	static final double	AREA	= 0.01;
	/** how near a corner is to another side's edge to be on it, and to its end to be at it, m */
	static final double	NEAR	= 0.01;
	/** how much more than a step's chord bows from its curve the road's edge may move, m; and its height */
	static final double	ROAD	= 0.01;
	/** the grid holes are looked for on, m: a crack narrower than that is closed */
	static final double	CELL	= 0.05;
	/** how steep a side may be, out from the road (rise over width) */
	static final double	STEEP	= 0.7;
	/** as the import's ZIP_ROUNDS */
	static final int	ROUNDS	= 6;

	static List<BarrierSides.Line>	lines	= new ArrayList<BarrierSides.Line>();
	static List<double[][]>			yours	= new ArrayList<double[][]>();
	static int						failures;
	/** where --dump writes the hairpins' sides; null for nowhere */
	static File						dump;

	public static void main(String[] args) throws Exception
	{
		File dir = new File(args[0]);
		File xml = new File(dir, dir.getName() + ".xml");
		LoadedTrack settings = new LoadedTrack(GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		LoadedTrack t = TrackLoader.load(xml, settings, (ti, m, e) -> {});
		utils.circuit.Georeference geo = t.getTrackData().getGeoreference();
		Imagery.Frame frame = new Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
		for (Barriers.Barrier b : Barriers.parse(new String(Files.readAllBytes(new File(dir, "source/osm_barriers.json").toPath()), "UTF-8")))
		{
			double[][] p = new double[b.lat.length][];
			for (int i = 0; i < p.length; i++)
				p[i] = frame.xy(b.lat[i], b.lon[i]);
			lines.add(new BarrierSides.Line(b.style, b.kind, b.height, b.width, p));
		}
		File inv = new File(dir, "source/invisible_barriers.json");
		if (inv.exists())
			for (InvisibleBarriers.Line l : InvisibleBarriers.read(inv).yours())
			{
				double[][] p = new double[l.lat.length][];
				for (int i = 0; i < p.length; i++)
					p[i] = frame.xy(l.lat[i], l.lon[i]);
				yours.add(p);
			}

		refresh(t);
		List<double[]> roadBefore = road(t);
		// the ground, as the track was built on it: its road's and sides' corners' heights
		BarrierSides.Ground ground = ground(t);
		List<String> steepBefore = steep(t);
		File expected = args[1].equals("-") ? null : new File(args[1]);
		List<String> options = Arrays.asList(args).subList(2, args.length);
		boolean update = options.contains("--update"), wantSettled = options.contains("--settled"), trace = options.contains("--trace");
		if (update && expected == null)
			throw new IllegalArgumentException("--update needs the expected warnings' file, not -");
		int at = options.indexOf("--dump");
		if (at >= 0)
		{
			if (at + 1 >= options.size())
				throw new IllegalArgumentException("--dump needs a folder");
			dump = new File(options.get(at + 1));
			if (!dump.isDirectory() && !dump.mkdirs())
				throw new IllegalArgumentException("--dump: no folder " + dump + ", and it couldn't be made");
		}

		// the zippers' rounds
		BarrierSides.Plan plan = plan(t);
		Zipper.Result zip = null;
		int splits = 0, joins = 0, segments = t.getTrackData().getSegments().size(), rounds = 0;
		boolean settled = false;
		// (what the zippers asked for the first time round)
		List<Double> firstCuts = null, firstJoins = null;
		for (int round = 0; round < ROUNDS; round++)
		{
			rounds = round + 1;
			List<BarrierSides.Line> zl = new ArrayList<BarrierSides.Line>(lines);
			List<double[][]> drawn = new ArrayList<double[][]>(yours);
			drawn.addAll(plan.invisibleBridges);
			for (double[][] p : drawn)
				if (p.length >= 2)
					zl.add(new BarrierSides.Line(BarrierSides.gapStyle(t), BarrierSides.INVISIBLE_KIND, Double.NaN, 0, p));
			zip = Zipper.zip(t, plan, zl, zip, round == ROUNDS - 1);
			if (trace)
			{
				System.out.println("--      round " + (round + 1) + ": " + count(zip.cuts.size(), "cut") + ", " + count(zip.joins.size(), "join") + ", " + count(zip.regions.size(), "zipper")
					+ ", " + zip.ready + " ready, " + zip.failed.size() + " failed");
				for (String line : zip.trace)
					System.out.println("--        " + line);
			}
			if (firstCuts == null)
			{
				firstCuts = new ArrayList<Double>(zip.cuts);
				firstJoins = new ArrayList<Double>(zip.joins);
			}
			if (zip.cuts.isEmpty() && zip.joins.isEmpty())
			{
				settled = true;
				break;
			}
			if (round == ROUNDS - 1)
				break;
			int[] done = splitAndJoin(t, plan, zip);
			splits += done[0];
			joins += done[1];
			refresh(t);
			plan = plan(t);
		}
		// and the same from scratch: the zippers worked out again on the track as they left
		// it, without what the rounds before found (Result previous: the mouths
		// carried from one round to the next), must ask for nothing either (what they find
		// is from the road and the ends that can't move, so a track saved, or imported
		// again, is zipped the same)
		Zipper.Result fresh = null;
		if (settled)
		{
			List<BarrierSides.Line> zl = new ArrayList<BarrierSides.Line>(lines);
			List<double[][]> drawn = new ArrayList<double[][]>(yours);
			drawn.addAll(plan.invisibleBridges);
			for (double[][] p : drawn)
				if (p.length >= 2)
					zl.add(new BarrierSides.Line(BarrierSides.gapStyle(t), BarrierSides.INVISIBLE_KIND, Double.NaN, 0, p));
			fresh = Zipper.zip(t, plan, zl, null, false);
			if (trace && !(fresh.cuts.isEmpty() && fresh.joins.isEmpty()))
			{
				System.out.println("--      from scratch: " + count(fresh.cuts.size(), "cut") + ", " + count(fresh.joins.size(), "join"));
				for (String line : fresh.trace)
					System.out.println("--        " + line);
			}
		}
		int zipped = Zipper.apply(t, plan, zip);
		BarrierSides.apply(t, plan);
		refresh(t);
		// the sides' heights, as the import gives them: the ground's at the barriers and at
		// the hairpins' seams
		BarrierSides.sideHeights(t, plan, ground);
		refresh(t);
		// and the corners where the sides meet at one height, as the import then does
		BarrierSides.levelSharedCorners(t, new int[1]);
		refresh(t);
		// and the sides that reach past their curves' centres stopped short of them, as the
		// import's last step does: none of the zippers' (it would move a corner the other
		// leg shares)
		SegmentVector segs = t.getTrackData().getSegments();
		double[][] widthsBefore = new double[segs.size()][];
		for (int s = 0; s < segs.size(); s++)
		{
			Segment segment = segs.get(s);
			widthsBefore[s] = new double[] { GameSides.of(segment, false, t).sideStartWidth, GameSides.of(segment, false, t).sideEndWidth,
				GameSides.of(segment, true, t).sideStartWidth, GameSides.of(segment, true, t).sideEndWidth };
		}
		int[] capped = new int[1];
		RoadSurface.capSidesAtCentres(t, capped);
		refresh(t);
		double[] alongCapped = alongs(t);
		List<String> zippedCapped = new ArrayList<String>();
		for (int s = 0; s < segs.size(); s++)
			for (int hand = 0; hand < 2; hand++)
			{
				GameSides.State st = GameSides.of(segs.get(s), hand == 1, t);
				if (st.sideStartWidth == widthsBefore[s][hand * 2] && st.sideEndWidth == widthsBefore[s][hand * 2 + 1])
					continue;
				for (double[] region : zip.regions)
					if ((int) region[0] == hand && alongCapped[s] < region[2] - 1e-6 && alongCapped[s + 1] > region[1] + 1e-6)
					{
						zippedCapped.add(String.format(Locale.US, "%s %s %.2f..%.2f m wide, was %.2f..%.2f", segs.get(s).getName(), hand == 1 ? "right" : "left", st.sideStartWidth,
							st.sideEndWidth, widthsBefore[s][hand * 2], widthsBefore[s][hand * 2 + 1]));
						break;
					}
			}
		System.out.printf(Locale.US, "%d zippers, %d sides zipped; segments %d -> %d (%d split, %d joined), %d round%s; %d side%s stopped at %s curve's centre%n", zip.regions.size(), zipped,
			segments, t.getTrackData().getSegments().size(), splits, joins, rounds, rounds == 1 ? "" : "s", capped[0], capped[0] == 1 ? "" : "s", capped[0] == 1 ? "its" : "their");
		List<String> failedAt = new ArrayList<String>();
		for (double[] f : zip.failed)
			failedAt.add(String.format(Locale.US, "the %s one %.0f-%.0f m", f[0] == 1 ? "right" : "left", f[1], f[2]));
		check(settled && zip.failed.isEmpty(), "the zippers settle", settled ? zip.failed.size() + " failed: " + String.join(", ", failedAt) : "still cutting or joining after " + ROUNDS + " rounds");
		if (fresh != null)
			check(fresh.cuts.isEmpty() && fresh.joins.isEmpty(), "the zippers ask for nothing from scratch (without what the rounds before found)",
				count(fresh.cuts.size(), "cut") + " at " + places(fresh.cuts) + ", " + count(fresh.joins.size(), "join") + " at " + places(fresh.joins));
		if (wantSettled)
			check(firstCuts.isEmpty() && firstJoins.isEmpty(), "the track as saved needs nothing from the zippers",
				firstCuts.size() + " cut" + (firstCuts.size() == 1 ? "" : "s") + " at " + places(firstCuts) + ", " + firstJoins.size() + " join" + (firstJoins.size() == 1 ? "" : "s") + " at " + places(firstJoins));
		check(zippedCapped.isEmpty(), "no zipped side narrowed at its curve's centre", zippedCapped.size() + ": " + String.join("; ", zippedCapped));
		// every corner a zipper planned built where it planned it: each side in a zipper (both
		// its ends the zipper's) as wide at each end as the zipper made it, within NEAR, after
		// the import's last steps (but at an opening, where the side keeps its own step). One
		// moved by a step after the zipper leaves a hole or a T joint beside it
		List<String> moved = new ArrayList<String>();
		plannedAt.clear();
		for (int hand = 0; hand < 2; hand++)
		{
			Map<Double, Double> widths = zip.widths.size() > hand ? zip.widths.get(hand) : null;
			if (widths == null || widths.isEmpty())
				continue;
			for (int s = 0; s < segs.size(); s++)
			{
				Point3D[] p = segs.get(s).getPoints();
				Double[] w = { planned(widths, alongCapped[s]), planned(widths, alongCapped[s + 1]) };
				if (p == null || p.length < 28 || w[0] == null || w[1] == null)
					continue;
				for (int end = 0; end < 2; end++)
				{
					if (zip.openings.get(hand).contains(Math.round(alongCapped[s + end] * 1000)))
						continue;
					int b = end == 0 ? 0 : (p.length / 28 - 1) * 28;
					double[] in = xy(p[b + (hand == 0 ? (end == 0 ? 11 : 10) : (end == 0 ? 23 : 22))]);
					double[] out = xy(p[b + (hand == 0 ? (end == 0 ? 8 : 9) : (end == 0 ? 20 : 21))]);
					double built = Math.hypot(out[0] - in[0], out[1] - in[1]);
					if (Math.abs(built - w[end]) <= NEAR || built < 1e-9)
						continue;
					plannedAt.add(new double[] { hand, in[0] + (out[0] - in[0]) / built * w[end], in[1] + (out[1] - in[1]) / built * w[end], out[0], out[1] });
					moved.add(String.format(Locale.US, "%s's %s side at its %s %.2f m wide, planned %.2f", segs.get(s).getName(), hand == 1 ? "right" : "left", end == 0 ? "start" : "end",
						built, w[end]));
				}
			}
		}
		check(moved.isEmpty(), "every corner the zippers planned built where they planned it (within 1 cm)",
			moved.size() + ": " + String.join("; ", moved.subList(0, Math.min(8, moved.size()))) + (moved.size() > 8 ? "; and " + (moved.size() - 8) + " more" : ""));

		// the zipped hairpins' sides
		sketches = zip.sketches;
		double[] along = alongs(t);
		heights(t, zip, "");
		for (double[] region : zip.regions)
			seams(t, along, (int) region[0], region[1], region[2]);
		// (a failed one's sides too, as they came out, for --dump)
		if (dump != null)
			for (double[] f : zip.failed)
				draw(t, along, (int) f[0], f[1], f[2], "failed: no zipper", new ArrayList<double[]>(), new ArrayList<double[]>(), new ArrayList<double[]>());

		roads(roadBefore, road(t));
		List<String> steepAfter = steep(t);
		steepAfter.removeAll(steepBefore);
		check(steepAfter.isEmpty(), "no side steeper than " + Math.round(STEEP * 100) + "% that wasn't before", String.join("; ", steepAfter));

		Map<String, Integer> after = warnings(t);
		if (expected == null)
			System.out.println("--      the checker's warnings not compared (no expected file)");
		else if (update)
		{
			List<String> out = new ArrayList<String>();
			for (Map.Entry<String, Integer> e : new java.util.TreeMap<String, Integer>(after).entrySet())
				out.add(e.getValue() + "\t" + e.getKey());
			Files.write(expected.toPath(), out, java.nio.charset.StandardCharsets.UTF_8);
			System.out.println("wrote " + expected);
		}
		else
		{
			Map<String, Integer> before = new HashMap<String, Integer>();
			for (String line : Files.readAllLines(expected.toPath(), java.nio.charset.StandardCharsets.UTF_8))
			{
				int tab = line.indexOf('\t');
				if (tab > 0)
					before.put(line.substring(tab + 1), Integer.parseInt(line.substring(0, tab)));
			}
			List<String> added = new ArrayList<String>();
			for (Map.Entry<String, Integer> e : after.entrySet())
			{
				int was = before.containsKey(e.getKey()) ? before.get(e.getKey()) : 0;
				if (e.getValue() > was)
				{
					// (with where they are, as the checker gave them: the first few)
					List<String> as = warned.get(e.getKey());
					added.add((e.getValue() - was) + "x " + e.getKey() + " [" + String.join(" | ", as.subList(0, Math.min(3, as.size()))) + (as.size() > 3 ? " | ..." : "") + "]");
				}
			}
			check(added.isEmpty(), "no checker warnings more than expected", String.join("; ", added));
		}

		// without the ground's heights (Import features' side heights option off, or no
		// elevation data): the sides with none, then the corners where they meet levelled
		// as the import does, the two legs metres apart in height on a hill
		for (Segment segment : t.getTrackData().getSegments())
			for (utils.circuit.SegmentSide side : new utils.circuit.SegmentSide[] { segment.getLeft(), segment.getRight() })
			{
				side.setSideStartHeight(Double.NaN);
				side.setSideEndHeight(Double.NaN);
			}
		refresh(t);
		BarrierSides.levelSharedCorners(t, new int[1]);
		refresh(t);
		heights(t, zip, ", without the ground's heights");
		System.out.println(failures == 0 ? "PASSED" : "FAILED " + failures);
		System.exit(failures == 0 ? 0 : 1);
	}

	static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (ok || detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failures++;
	}

	static BarrierSides.Plan plan(LoadedTrack t)
	{
		return BarrierSides.plan(t, lines, 80, true, yours, new ArrayList<double[][]>());
	}

	static void refresh(LoadedTrack t) throws Exception
	{
		t.getTrackData().calculateSegmentValues(t);
		utils.Properties.getInstance().setCurrentA(0);
		utils.Properties.getInstance().setCurrentX(0);
		utils.Properties.getInstance().setCurrentY(0);
		SegmentVector sv = t.getTrackData().getSegments();
		for (int i = 0; i < sv.size(); i++)
		{
			sv.get(i).setCount(i + 1);
			sv.get(i).calcShape(t);
		}
	}

	/** As OsmFeaturesDialog: the cuts (none within a cm of an end), then the joins, by the segment after each */
	static int[] splitAndJoin(LoadedTrack t, BarrierSides.Plan plan, Zipper.Result zip) throws Exception
	{
		double[] st = plan.alongStart;
		SegmentVector sv = t.getTrackData().getSegments();
		List<Segment> after = new ArrayList<Segment>();
		for (double x : zip.joins)
			for (int k = 1; k < st.length - 1; k++)
				if (Math.abs(st[k] - x) <= 0.02)
				{
					after.add(sv.get(k));
					break;
				}
		List<Double> sorted = new ArrayList<Double>(zip.cuts), cuts = new ArrayList<Double>();
		Collections.sort(sorted);
		for (double x : sorted)
		{
			if (!cuts.isEmpty() && x - cuts.get(cuts.size() - 1) < 0.01)
				continue;
			int k = Arrays.binarySearch(st, x);
			if (k < 0)
				k = -k - 2;
			if (k < 0 || k >= st.length - 1 || x - st[k] < 0.01 || st[k + 1] - x < 0.01)
				continue;
			cuts.add(x);
		}
		// (largest first, split as the import splits them)
		Collections.reverse(cuts);
		int split = SegmentCuts.split(t, cuts, st, new ArrayList<Double>(), new utils.undo.UndoGroup()).split;
		refresh(t);
		int joined = 0;
		for (Segment next : after)
		{
			int at = sv.indexOf(next);
			if (at >= 1 && utils.circuit.SegmentJoiner.join(t, sv.get(at - 1), next.getName()) != null)
				joined++;
		}
		return new int[] { split, joined };
	}

	/** @return the zipper's width at the segment end that far along (within a cm); null for none */
	static Double planned(Map<Double, Double> widths, double along)
	{
		for (Map.Entry<Double, Double> e : widths.entrySet())
			if (Math.abs(e.getKey() - along) < 0.01)
				return e.getValue();
		return null;
	}

	/** @return where along the track, m: the first few, and how many more */
	static String places(List<Double> along)
	{
		List<String> out = new ArrayList<String>();
		for (int i = 0; i < along.size() && i < 8; i++)
			out.add(String.format(Locale.US, "%.2f", along.get(i)));
		if (along.size() > 8)
			out.add("and " + (along.size() - 8) + " more");
		return along.isEmpty() ? "-" : String.join(", ", out);
	}

	/** @return how far along the track each segment starts, as the plan measures it */
	static double[] alongs(LoadedTrack t)
	{
		return plan(t).alongStart;
	}

	/**
	 * @return the ground as the track is built on it (its sides given the ground's
	 *         heights when it was imported): the heights of its road's, borders' and
	 *         sides' corners, the nearest weighted most
	 */
	static BarrierSides.Ground ground(LoadedTrack t)
	{
		final List<double[]> edge = new ArrayList<double[]>();
		for (GameTrack.Seg m : GameTrack.build(t).segs)
			for (int h : new int[] { -1, GameTrack.TR_SIDE_LFT, GameTrack.TR_SIDE_RGT })
				for (GameTrack.Seg x = h < 0 ? m : m.side(h); x != null; x = h < 0 ? null : x.side(h))
					for (int v : new int[] { GameTrack.TR_SL, GameTrack.TR_SR, GameTrack.TR_EL, GameTrack.TR_ER })
						edge.add(new double[] { x.vertex[v][0], x.vertex[v][1], x.vertex[v][2] });
		return new BarrierSides.Ground()
		{
			@Override
			public double height(double x, double y)
			{
				double sw = 0, sz = 0;
				for (double[] p : edge)
				{
					double d2 = (p[0] - x) * (p[0] - x) + (p[1] - y) * (p[1] - y);
					if (d2 > 200 * 200)
						continue;
					double w = 1 / Math.max(1e-6, d2 * d2);
					sw += w;
					sz += w * p[2];
				}
				return sw == 0 ? Double.NaN : sz / sw;
			}
		};
	}

	/**
	 * Checks the zipped hairpins' seams are one height: where two sides of a hairpin's
	 * two legs share a corner (to a cm), the game builds it at one height (NEAR)
	 */
	static void heights(LoadedTrack t, Zipper.Result zip, String how)
	{
		Map<String, List<double[]>> corners = new HashMap<String, List<double[]>>();
		List<GameTrack.Seg> segs = GameTrack.build(t).segs;
		for (int i = 0; i < segs.size(); i++)
		{
			GameTrack.Seg m = segs.get(i);
			for (int hand = 0; hand < 2; hand++)
			{
				GameTrack.Seg s = null;
				int h = hand == 1 ? GameTrack.TR_SIDE_RGT : GameTrack.TR_SIDE_LFT;
				for (GameTrack.Seg x = m.side(h); x != null && s == null; x = x.side(h))
					if (x.type2 == GameTrack.TR_RSIDE || x.type2 == GameTrack.TR_LSIDE)
						s = x;
				if (s == null)
					continue;
				for (int v : hand == 1 ? new int[] { GameTrack.TR_SR, GameTrack.TR_ER } : new int[] { GameTrack.TR_SL, GameTrack.TR_EL })
				{
					float[] p = s.vertex[v];
					String key = Math.round(p[0] * 100) + "," + Math.round(p[1] * 100) + "," + hand;
					List<double[]> list = corners.get(key);
					if (list == null)
						corners.put(key, list = new ArrayList<double[]>());
					list.add(new double[] { p[0], p[1], p[2], i });
				}
			}
		}
		int n = segs.size();
		List<String> gaps = new ArrayList<String>();
		double worst = 0;
		for (List<double[]> list : corners.values())
			for (double[] a : list)
				for (double[] b : list)
				{
					int d = (int) Math.abs(a[3] - b[3]);
					// (two legs: not one step and the next)
					if (d <= 1 || d >= n - 1)
						continue;
					double dz = Math.abs(a[2] - b[2]);
					if (dz > NEAR)
					{
						String s = String.format(Locale.US, "%.2f m at (%.1f, %.1f)", dz, a[0], a[1]);
						if (!gaps.contains(s))
							gaps.add(s);
						worst = Math.max(worst, dz);
					}
				}
		Collections.sort(gaps, Collections.reverseOrder());
		check(gaps.isEmpty(), "the seams' corners one height on both legs" + how,
			String.format(Locale.US, "%d corners apart, up to %.2f m: %s", gaps.size(), worst, String.join(", ", gaps.subList(0, Math.min(6, gaps.size())))));
	}

	/** @return the sides steeper than STEEP out from the road (a side with heights it shouldn't have): segment, hand, how steep */
	static List<String> steep(LoadedTrack t)
	{
		List<String> out = new ArrayList<String>();
		for (GameTrack.Seg m : GameTrack.build(t).segs)
			for (int h : new int[] { GameTrack.TR_SIDE_LFT, GameTrack.TR_SIDE_RGT })
				for (GameTrack.Seg x = m.side(h); x != null; x = x.side(h))
				{
					if (x.type2 != GameTrack.TR_RSIDE && x.type2 != GameTrack.TR_LSIDE)
						continue;
					float[][] v = x.vertex;
					for (int[] e : new int[][] { { GameTrack.TR_SL, GameTrack.TR_SR }, { GameTrack.TR_EL, GameTrack.TR_ER } })
					{
						double w = Math.hypot(v[e[1]][0] - v[e[0]][0], v[e[1]][1] - v[e[0]][1]);
						if (w > 0.5 && Math.abs(v[e[1]][2] - v[e[0]][2]) / w > STEEP)
						{
							String s = m.name + "'s " + (h == GameTrack.TR_SIDE_LFT ? "left" : "right") + " side";
							if (!out.contains(s))
								out.add(s);
						}
					}
				}
		return out;
	}

	/** Checks a zipped hairpin's sides: no hole, no overlap, no T joint */
	static void seams(LoadedTrack t, double[] along, int hand, double from, double to) throws java.io.IOException
	{
		List<double[][]> sides = new ArrayList<double[][]>();
		List<Double> at = new ArrayList<Double>();
		List<double[][]> covered = new ArrayList<double[][]>();
		quads(t, along, hand, from, to, sides, at, covered, new ArrayList<String>());
		String where = String.format(Locale.US, "the %s zipper %.0f-%.0f m", hand == 0 ? "left" : "right", from, to);
		// holes: rings the sides go round, with nothing in them
		List<String> holes = new ArrayList<String>();
		List<double[]> holesAt = holes(covered);
		for (double[] h : holesAt)
			holes.add(String.format(Locale.US, "%.2f m2 at (%.1f, %.1f)", h[0], h[1], h[2]));
		check(holes.isEmpty(), where + ": no holes", String.join(", ", holes));
		// overlaps between sides not next to each other
		List<String> overlaps = new ArrayList<String>();
		List<double[]> overlapsAt = new ArrayList<double[]>();
		for (int i = 0; i < sides.size(); i++)
			for (int j = i + 2; j < sides.size(); j++)
			{
				if (!boxes(sides.get(i), sides.get(j)))
					continue;
				Area a = new Area(path(sides.get(i)));
				a.intersect(new Area(path(sides.get(j))));
				double area = area(a);
				if (area > AREA)
				{
					double[] c = centre(a);
					overlaps.add(String.format(Locale.US, "%.2f m2 at (%.1f, %.1f)", area, c[0], c[1]));
					overlapsAt.add(new double[] { area, c[0], c[1] });
				}
			}
		check(overlaps.isEmpty(), where + ": no sides overlapping", String.join(", ", overlaps));
		// T joints: a side's outer corner on another's outer edge, not at its ends
		List<String> joints = new ArrayList<String>();
		List<double[]> jointsAt = new ArrayList<double[]>();
		for (int i = 0; i < sides.size(); i++)
			for (double[] c : new double[][] { sides.get(i)[2], sides.get(i)[3] })
				for (int j = 0; j < sides.size(); j++)
				{
					if (Math.abs(i - j) < 2)
						continue;
					double[] a = sides.get(j)[3], b = sides.get(j)[2];
					double len = Math.hypot(b[0] - a[0], b[1] - a[1]);
					if (len < 2 * NEAR)
						continue;
					double u = ((c[0] - a[0]) * (b[0] - a[0]) + (c[1] - a[1]) * (b[1] - a[1])) / len;
					if (u <= NEAR || u >= len - NEAR)
						continue;
					double d = Math.abs((c[0] - a[0]) * (b[1] - a[1]) - (c[1] - a[1]) * (b[0] - a[0])) / len;
					String s = String.format(Locale.US, "(%.2f, %.2f)", c[0], c[1]);
					if (d <= NEAR && !joints.contains(s))
					{
						joints.add(s);
						jointsAt.add(c);
					}
				}
		check(joints.isEmpty(), where + ": no T joints", joints.size() + " at " + String.join(", ", joints));
		if (dump != null)
			draw(t, along, hand, from, to, count(holesAt.size(), "hole") + ", " + count(overlapsAt.size(), "overlap") + ", " + count(jointsAt.size(), "T joint"), holesAt, overlapsAt,
				jointsAt);
	}

	/**
	 * The sides of a hairpin's segments as they are, step by step, as the game builds them:
	 * each a quad (inner start, inner end, outer end, outer start), with how far along
	 * its middle is and its segment's name; and what covers the ground there (the sides,
	 * the road and the borders between them)
	 */
	static void quads(LoadedTrack t, double[] along, int hand, double from, double to, List<double[][]> sides, List<Double> at, List<double[][]> covered, List<String> names)
	{
		SegmentVector sv = t.getTrackData().getSegments();
		for (int s = 0; s < sv.size(); s++)
		{
			if (along[s + 1] < from - 1 || along[s] > to + 1)
				continue;
			Point3D[] p = sv.get(s).getPoints();
			if (p == null)
				continue;
			int steps = p.length / 28;
			for (int k = 0; k < steps; k++)
			{
				int b = k * 28;
				// inner start, inner end, outer end, outer start
				double[][] q = hand == 0 ? new double[][] { xy(p[b + 11]), xy(p[b + 10]), xy(p[b + 9]), xy(p[b + 8]) }
					: new double[][] { xy(p[b + 23]), xy(p[b + 22]), xy(p[b + 21]), xy(p[b + 20]) };
				sides.add(q);
				at.add(along[s] + (along[s + 1] - along[s]) * (k + 0.5) / steps);
				names.add(k == 0 ? sv.get(s).getName() : "");
				covered.add(q);
				covered.add(new double[][] { xy(p[b]), xy(p[b + 1]), xy(p[b + 2]), xy(p[b + 3]) });
				// (the borders, between the road and the sides)
				int bo = hand == 0 ? 4 : 16;
				covered.add(new double[][] { xy(p[b + bo]), xy(p[b + bo + 1]), xy(p[b + bo + 2]), xy(p[b + bo + 3]) });
			}
		}
	}

	/**
	 * For --dump: writes a hairpin's sides as they are to the folder, a picture (SVG) and
	 * the quads as text (each step: its segment, how far along, then its four corners'
	 * x y). On the picture: the problems found, holes (red) and overlaps (orange) each a
	 * circle as big as it is, T joints (magenta dots), corners a zipper planned but built
	 * elsewhere (cyan, a line from where it was planned to where it is); and what the
	 * zippers worked out there (Zipper.Result.sketches: the seam's outermost and innermost
	 * corners, green and blue, its other corners, teal, what the Solver turned down and
	 * where, red; a nose's edges tried, brown dashes, its tips, black, and where each of
	 * its plans didn't fit, magenta, labelled on a close-up). Then a close-up of the nose
	 * (name-nose.svg), and of each problem, a few metres round it (name-hole-1.svg and so
	 * on), where a crack a few cm wide shows.
	 */
	static void draw(LoadedTrack t, double[] along, int hand, double from, double to, String what, List<double[]> holes, List<double[]> overlaps, List<double[]> joints)
		throws java.io.IOException
	{
		List<double[][]> sides = new ArrayList<double[][]>(), covered = new ArrayList<double[][]>();
		List<Double> at = new ArrayList<Double>();
		List<String> names = new ArrayList<String>();
		quads(t, along, hand, from, to, sides, at, covered, names);
		if (covered.isEmpty())
			return;
		String name = String.format(Locale.US, "%s-%.0f-%.0f", hand == 0 ? "left" : "right", from, to);
		String title = "the " + (hand == 0 ? "left" : "right") + " sides " + String.format(Locale.US, "%.2f-%.2f m", from, to) + ": " + what;
		List<String> text = new ArrayList<String>();
		text.add("# " + title);
		text.add("# segment, step's middle m along, then inner start, inner end, outer end, outer start: x y each");
		String segment = "";
		for (int k = 0; k < sides.size(); k++)
		{
			segment = names.get(k).isEmpty() ? segment : names.get(k);
			StringBuilder line = new StringBuilder(segment.replace(' ', '_') + String.format(Locale.US, " %.3f", at.get(k)));
			for (double[] v : sides.get(k))
				line.append(String.format(Locale.US, " %.4f %.4f", v[0], v[1]));
			text.add(line.toString());
		}
		Files.write(new File(dump, name + ".txt").toPath(), text, java.nio.charset.StandardCharsets.UTF_8);
		// the picture: everything covered, 2 m round
		double[] box = { Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY };
		for (double[][] q : covered)
			for (double[] v : q)
			{
				box[0] = Math.min(box[0], v[0]);
				box[1] = Math.min(box[1], v[1]);
				box[2] = Math.max(box[2], v[0]);
				box[3] = Math.max(box[3], v[1]);
			}
		box[0] -= 2;
		box[1] -= 2;
		box[2] += 2;
		box[3] += 2;
		// (the corners planned elsewhere, and what the zippers worked out, there)
		List<double[]> planned = new ArrayList<double[]>();
		for (double[] m : plannedAt)
			if ((int) m[0] == hand && inside(box, m[1], m[2]))
				planned.add(m);
		List<Zipper.Sketch> drawn = new ArrayList<Zipper.Sketch>();
		for (Zipper.Sketch s : sketches)
			if (s.hand == hand)
				for (double[][] l : s.lines)
					if (inside(box, l[0][0], l[0][1]))
					{
						drawn.add(s);
						break;
					}
		Files.write(new File(dump, name + ".svg").toPath(), picture(box, 1600, title, sides, covered, names, holes, overlaps, joints, planned, drawn, false).getBytes("UTF-8"));
		// a close-up of the nose, as far as its edges and tips tried go (Zipper's nose sketches)
		double[] nose = { Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY };
		for (Zipper.Sketch sk : drawn)
			if ("guide".equals(sk.kind) || "tip".equals(sk.kind))
				for (double[][] l : sk.lines)
					for (double[] v : l)
						if (inside(box, v[0], v[1]))
						{
							nose[0] = Math.min(nose[0], v[0] - 2);
							nose[1] = Math.min(nose[1], v[1] - 2);
							nose[2] = Math.max(nose[2], v[0] + 2);
							nose[3] = Math.max(nose[3], v[1] + 2);
						}
		if (nose[0] < nose[2])
			Files.write(new File(dump, name + "-nose.svg").toPath(), picture(nose, 1400, title + " (its nose)", sides, covered, names, holes, overlaps, joints, planned, drawn, true)
				.getBytes("UTF-8"));
		// a close-up of each problem
		String[] kinds = { "hole", "overlap", "tjoint", "planned" };
		List<List<double[]>> found = new ArrayList<List<double[]>>();
		found.add(holes);
		found.add(overlaps);
		found.add(joints);
		found.add(planned);
		for (int kind = 0; kind < kinds.length; kind++)
			for (int k = 0; k < found.get(kind).size() && k < CLOSE_UPS; k++)
			{
				double[] f = found.get(kind).get(k);
				double x = kind < 2 ? f[1] : kind == 2 ? f[0] : f[1], y = kind < 2 ? f[2] : kind == 2 ? f[1] : f[2];
				double r = kind < 2 ? Math.max(1.5, 3 * Math.sqrt(f[0])) : kind == 3 ? Math.max(1.5, 2 * Math.hypot(f[3] - f[1], f[4] - f[2])) : 1.5;
				double[] close = { x - r, y - r, x + r, y + r };
				Files.write(new File(dump, name + "-" + kinds[kind] + "-" + (k + 1) + ".svg").toPath(),
					picture(close, 1000, title + String.format(Locale.US, " (%s %d at %.2f, %.2f)", kinds[kind], k + 1, x, y), sides, covered, names, holes, overlaps, joints, planned, drawn,
						true).getBytes("UTF-8"));
			}
	}

	/** how many close-ups of each kind of problem --dump draws, at most */
	static final int					CLOSE_UPS	= 12;
	/** the corners zippers planned but built elsewhere (see the check): hand, where planned (x y), where built (x y) */
	static List<double[]>				plannedAt	= new ArrayList<double[]>();
	/** what the zippers worked out the last time round, for --dump */
	static List<Zipper.Sketch>			sketches	= new ArrayList<Zipper.Sketch>();

	static boolean inside(double[] box, double x, double y)
	{
		return x >= box[0] && x <= box[2] && y >= box[1] && y <= box[3];
	}

	/** @return a picture of what's in the box (x0, y0, x1, y1), so many pixels across: see draw */
	static String picture(double[] box, double pixels, String title, List<double[][]> sides, List<double[][]> covered, List<String> names, List<double[]> holes,
		List<double[]> overlaps, List<double[]> joints, List<double[]> planned, List<Zipper.Sketch> drawn, boolean close)
	{
		double x0 = box[0], y0 = box[1], x1 = box[2], y1 = box[3];
		double scale = pixels / Math.max(x1 - x0, y1 - y0), px = 1.0 / scale;
		StringBuilder svg = new StringBuilder();
		svg.append(String.format(Locale.US, "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"%.0f\" height=\"%.0f\" viewBox=\"%.3f %.3f %.3f %.3f\">%n", (x1 - x0) * scale,
			(y1 - y0) * scale + 40, x0, -y1 - 40 * px, x1 - x0, y1 - y0 + 40 * px));
		svg.append(label(x0 + 4 * px, -y1 - 15 * px, px, 16, title));
		// (y up: the editor's frame)
		svg.append("<g transform=\"scale(1,-1)\">\n");
		for (int k = 0; k < covered.size(); k++)
			if (k % 3 != 0 && near(box, covered.get(k)))
				svg.append(polygon(covered.get(k), "#d8d8d8", "#a0a0a0", px));
		for (int k = 0; k < sides.size(); k++)
		{
			if (!near(box, sides.get(k)))
				continue;
			// (along the hairpin, blue to red: its two legs apart)
			double f = sides.size() == 1 ? 0 : (double) k / (sides.size() - 1);
			String fill = String.format("#%02x%02x%02x", (int) (60 + 180 * f), 110, (int) (240 - 180 * f));
			svg.append(polygon(sides.get(k), fill, "#202020", px));
		}
		for (Zipper.Sketch s : drawn)
		{
			String colour = "outer".equals(s.kind) ? "#00a000" : "inner".equals(s.kind) ? "#0000c0" : "corner".equals(s.kind) ? "#008080" : "turned".equals(s.kind) ? "#e00000"
				: "guide".equals(s.kind) ? "#8b4513" : "short".equals(s.kind) ? "#ff00ff" : "#000000";
			double size = "corner".equals(s.kind) ? 3 : 5;
			for (double[][] l : s.lines)
				if (l.length == 1)
					svg.append(String.format(Locale.US, "<circle cx=\"%.4f\" cy=\"%.4f\" r=\"%.4f\" fill=\"%s\"/>%n", l[0][0], l[0][1], size * px, colour));
				else
				{
					StringBuilder points = new StringBuilder();
					for (double[] v : l)
						points.append(String.format(Locale.US, "%.4f,%.4f ", v[0], v[1]));
					svg.append(String.format(Locale.US, "<polyline points=\"%s\" fill=\"none\" stroke=\"%s\" stroke-width=\"%.4f\"%s/>%n", points.toString().trim(), colour, 2 * px,
						"turned".equals(s.kind) || "guide".equals(s.kind) ? String.format(Locale.US, " stroke-dasharray=\"%.4f %.4f\"", 6 * px, 4 * px) : ""));
				}
		}
		for (double[] h : holes)
			svg.append(String.format(Locale.US, "<circle cx=\"%.4f\" cy=\"%.4f\" r=\"%.4f\" fill=\"none\" stroke=\"red\" stroke-width=\"%.4f\"/>%n", h[1], h[2],
				Math.max(close ? 10 * px : 0.3, Math.sqrt(h[0] / Math.PI)), 3 * px));
		for (double[] o : overlaps)
			svg.append(String.format(Locale.US, "<circle cx=\"%.4f\" cy=\"%.4f\" r=\"%.4f\" fill=\"none\" stroke=\"orange\" stroke-width=\"%.4f\"/>%n", o[1], o[2],
				Math.max(close ? 10 * px : 0.3, Math.sqrt(o[0] / Math.PI)), 3 * px));
		for (double[] j : joints)
			svg.append(String.format(Locale.US, "<circle cx=\"%.4f\" cy=\"%.4f\" r=\"%.4f\" fill=\"magenta\"/>%n", j[0], j[1], 4 * px));
		for (double[] m : planned)
			svg.append(String.format(Locale.US, "<line x1=\"%.4f\" y1=\"%.4f\" x2=\"%.4f\" y2=\"%.4f\" stroke=\"cyan\" stroke-width=\"%.4f\"/><circle cx=\"%.4f\" cy=\"%.4f\" r=\"%.4f\" fill=\"cyan\"/>%n",
				m[1], m[2], m[3], m[4], 2 * px, m[1], m[2], 4 * px));
		svg.append("</g>\n");
		// the names (text upright): the segments' at their first steps; the sketches' labels in a close-up
		for (int k = 0; k < sides.size(); k++)
			if (!names.get(k).isEmpty() && near(box, sides.get(k)))
			{
				double cx = 0, cy = 0;
				for (double[] v : sides.get(k))
				{
					cx += v[0] / 4;
					cy += v[1] / 4;
				}
				svg.append(label(cx, -cy, px, close ? 12 : 9, names.get(k)));
			}
		for (Zipper.Sketch s : drawn)
			if (close && !"corner".equals(s.kind) && !s.label.isEmpty() && inside(box, s.lines.get(0)[0][0], s.lines.get(0)[0][1]))
				svg.append(label(s.lines.get(0)[0][0] + 6 * px, -s.lines.get(0)[0][1], px, 11, s.label));
		svg.append("</svg>\n");
		return svg.toString();
	}

	/**
	 * @return text at x, y (the picture's frame, y down), so many pixels high (px: the
	 *         picture's metres a pixel): drawn in pixels, as text a few cm high on a
	 *         close-up isn't drawn well
	 */
	static String label(double x, double y, double px, int size, String text)
	{
		return String.format(Locale.US, "<g transform=\"translate(%.4f,%.4f) scale(%.6f)\"><text x=\"0\" y=\"0\" font-size=\"%d\" font-family=\"sans-serif\">%s</text></g>%n", x, y, px, size,
			xml(text));
	}

	/** @return whether any of the points is in the box, or near it (a quad half in it) */
	static boolean near(double[] box, double[][] q)
	{
		double[] wider = { box[0] - 5, box[1] - 5, box[2] + 5, box[3] + 5 };
		for (double[] v : q)
			if (inside(wider, v[0], v[1]))
				return true;
		return false;
	}

	static String polygon(double[][] q, String fill, String line, double stroke)
	{
		StringBuilder points = new StringBuilder();
		for (double[] v : q)
			points.append(String.format(Locale.US, "%.4f,%.4f ", v[0], v[1]));
		return String.format(Locale.US, "<polygon points=\"%s\" fill=\"%s\" stroke=\"%s\" stroke-width=\"%.4f\" fill-opacity=\"0.8\"/>%n", points.toString().trim(), fill, line, stroke);
	}

	static String count(int n, String what)
	{
		return n + " " + what + (n == 1 ? "" : "s");
	}

	static String xml(String s)
	{
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	/** Checks the road: its edges and heights where they were (but for a step's chord against its curve) */
	static void roads(List<double[]> before, List<double[]> after)
	{
		double worstEdge = 0, worstHeight = 0;
		double[] worstAt = null;
		for (double[] v : after)
		{
			double best = Double.POSITIVE_INFINITY, allowance = 0, z = 0;
			for (int k = 0; k + 1 < before.size(); k += 2)
			{
				double[] a = before.get(k), b = before.get(k + 1);
				if (a[3] != v[3] || Math.abs(a[0] - v[0]) > 50 || Math.abs(a[1] - v[1]) > 50)
					continue;
				double ex = b[0] - a[0], ey = b[1] - a[1], len2 = ex * ex + ey * ey;
				double u = len2 == 0 ? 0 : Math.max(0, Math.min(1, ((v[0] - a[0]) * ex + (v[1] - a[1]) * ey) / len2));
				double d = Math.hypot(v[0] - a[0] - u * ex, v[1] - a[1] - u * ey);
				if (d < best)
				{
					best = d;
					z = a[2] + (b[2] - a[2]) * u;
					// how far the curve bows from this chord there: its turn to the next chord
					double turn = 0;
					if (k + 3 < before.size())
					{
						double[] c = before.get(k + 3);
						turn = Math.abs(Math.atan2(ex * (c[1] - b[1]) - ey * (c[0] - b[0]), ex * (c[0] - b[0]) + ey * (c[1] - b[1])));
					}
					allowance = Math.sqrt(len2) * turn / 8;
				}
			}
			if (best - allowance > worstEdge)
			{
				worstEdge = best - allowance;
				worstAt = v;
			}
			worstHeight = Math.max(worstHeight, Math.abs(v[2] - z));
		}
		check(worstEdge <= ROAD, "the road's edges where they were",
			worstAt == null ? "" : String.format(Locale.US, "%.3f m off at (%.1f, %.1f)", worstEdge, worstAt[0], worstAt[1]));
		check(worstHeight <= ROAD, "the road's heights where they were", String.format(Locale.US, "up to %.3f m", worstHeight));
	}

	/** @return each step's road edge, start and end: x, y, z, and which (0 left, 1 right) */
	static List<double[]> road(LoadedTrack t)
	{
		List<double[]> out = new ArrayList<double[]>();
		SegmentVector sv = t.getTrackData().getSegments();
		for (int s = 0; s < sv.size(); s++)
		{
			Point3D[] p = sv.get(s).getPoints();
			if (p == null)
				continue;
			for (int b = 0; b < p.length; b += 28)
				for (int[] e : new int[][] { { 0, 1, 0 }, { 3, 2, 1 } })
				{
					out.add(new double[] { p[b + e[0]].x, p[b + e[0]].y, p[b + e[0]].z, e[2] });
					out.add(new double[] { p[b + e[1]].x, p[b + e[1]].y, p[b + e[1]].z, e[2] });
				}
		}
		// (as pairs: the left's, then the right's, per step)
		List<double[]> left = new ArrayList<double[]>(), right = new ArrayList<double[]>();
		for (int i = 0; i < out.size(); i += 2)
			(out.get(i)[3] == 0 ? left : right).addAll(out.subList(i, i + 2));
		left.addAll(right);
		return left;
	}

	/** @return the checker's warnings, each without its places, numbers and segments' names (they change), and how many */
	/** each warning the checker gave last (warnings), as it gave it, by the warning as the expected file has it */
	static Map<String, List<String>>	warned	= new HashMap<String, List<String>>();

	static Map<String, Integer> warnings(LoadedTrack t)
	{
		Map<String, Integer> out = new HashMap<String, Integer>();
		warned.clear();
		for (CheckMessage m : new TrackChecker(t).check())
		{
			// (a surface or texture the game's data has, not found: one for each segment, run outside the game's folders)
			if (m.getText().contains(" not found"))
				continue;
			String s = m.getText().replaceAll("\\((-?[0-9.]+), (-?[0-9.]+)\\)", "(x, y)").replaceAll("(straight|curve) [0-9]+", "SEG")
				.replaceAll("[0-9]+(\\.[0-9]+)?", "N");
			out.put(s, out.containsKey(s) ? out.get(s) + 1 : 1);
			if (!warned.containsKey(s))
				warned.put(s, new ArrayList<String>());
			warned.get(s).add(m.getText());
		}
		return out;
	}

	static double[] xy(Point3D p)
	{
		return new double[] { p.x, p.y };
	}

	static Path2D.Double path(double[][] q)
	{
		Path2D.Double p = new Path2D.Double();
		p.moveTo(q[0][0], q[0][1]);
		for (int i = 1; i < q.length; i++)
			p.lineTo(q[i][0], q[i][1]);
		p.closePath();
		return p;
	}

	static boolean boxes(double[][] a, double[][] b)
	{
		double ax0 = 1e18, ax1 = -1e18, ay0 = 1e18, ay1 = -1e18, bx0 = 1e18, bx1 = -1e18, by0 = 1e18, by1 = -1e18;
		for (double[] p : a)
		{
			ax0 = Math.min(ax0, p[0]);
			ax1 = Math.max(ax1, p[0]);
			ay0 = Math.min(ay0, p[1]);
			ay1 = Math.max(ay1, p[1]);
		}
		for (double[] p : b)
		{
			bx0 = Math.min(bx0, p[0]);
			bx1 = Math.max(bx1, p[0]);
			by0 = Math.min(by0, p[1]);
			by1 = Math.max(by1, p[1]);
		}
		return ax0 <= bx1 && bx0 <= ax1 && ay0 <= by1 && by0 <= ay1;
	}

	/** @return the area's rings: each a list of points */
	static List<List<double[]>> rings(Area a)
	{
		List<List<double[]>> out = new ArrayList<List<double[]>>();
		List<double[]> ring = null;
		double[] c = new double[6];
		for (PathIterator it = a.getPathIterator(null); !it.isDone(); it.next())
		{
			int type = it.currentSegment(c);
			if (type == PathIterator.SEG_MOVETO)
			{
				ring = new ArrayList<double[]>();
				out.add(ring);
			}
			if (type == PathIterator.SEG_MOVETO || type == PathIterator.SEG_LINETO)
				ring.add(new double[] { c[0], c[1] });
		}
		return out;
	}

	static double signed(List<double[]> r)
	{
		double s = 0;
		for (int i = 0; i < r.size(); i++)
		{
			double[] p = r.get(i), q = r.get((i + 1) % r.size());
			s += p[0] * q[1] - q[0] * p[1];
		}
		return s / 2;
	}

	static double area(Area a)
	{
		double s = 0;
		for (List<double[]> r : rings(a))
			s += signed(r);
		return Math.abs(s);
	}

	static double[] centre(Area a)
	{
		java.awt.geom.Rectangle2D b = a.getBounds2D();
		return new double[] { b.getCenterX(), b.getCenterY() };
	}

	/**
	 * @return the holes the quads leave (drawn on a grid of CELL: a crack narrower than
	 *         that is closed): the parts of the grid they don't cover, not joined to
	 *         its edge, more than AREA; area, and where
	 */
	static List<double[]> holes(List<double[][]> quads)
	{
		double x0 = 1e18, x1 = -1e18, y0 = 1e18, y1 = -1e18;
		for (double[][] q : quads)
			for (double[] p : q)
			{
				x0 = Math.min(x0, p[0]);
				x1 = Math.max(x1, p[0]);
				y0 = Math.min(y0, p[1]);
				y1 = Math.max(y1, p[1]);
			}
		x0 -= 1;
		y0 -= 1;
		int w = (int) Math.ceil((x1 + 1 - x0) / CELL), h = (int) Math.ceil((y1 + 1 - y0) / CELL);
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_BYTE_GRAY);
		java.awt.Graphics2D g = img.createGraphics();
		g.setColor(java.awt.Color.WHITE);
		for (double[][] q : quads)
		{
			Path2D.Double path = new Path2D.Double();
			for (int i = 0; i < q.length; i++)
			{
				double px = (q[i][0] - x0) / CELL, py = (q[i][1] - y0) / CELL;
				if (i == 0)
					path.moveTo(px, py);
				else
					path.lineTo(px, py);
			}
			path.closePath();
			g.fill(path);
			g.draw(path);
		}
		g.dispose();
		byte[] grid = ((java.awt.image.DataBufferByte) img.getRaster().getDataBuffer()).getData();
		int[] label = new int[w * h];
		List<double[]> out = new ArrayList<double[]>();
		int next = 0;
		int[] queue = new int[w * h];
		for (int start = 0; start < w * h; start++)
		{
			if (grid[start] != 0 || label[start] != 0)
				continue;
			next++;
			int head = 0, tail = 0, count = 0;
			boolean edge = false;
			double sx = 0, sy = 0;
			queue[tail++] = start;
			label[start] = next;
			while (head < tail)
			{
				int c = queue[head++], cx = c % w, cy = c / w;
				count++;
				sx += cx;
				sy += cy;
				if (cx == 0 || cy == 0 || cx == w - 1 || cy == h - 1)
					edge = true;
				int[] around = { c - 1, c + 1, c - w, c + w };
				boolean[] ok = { cx > 0, cx < w - 1, cy > 0, cy < h - 1 };
				for (int k = 0; k < 4; k++)
					if (ok[k] && grid[around[k]] == 0 && label[around[k]] == 0)
					{
						label[around[k]] = next;
						queue[tail++] = around[k];
					}
			}
			double area = count * CELL * CELL;
			if (!edge && area > AREA)
				out.add(new double[] { area, x0 + sx / count * CELL, y0 + sy / count * CELL });
		}
		return out;
	}
}
