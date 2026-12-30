package utils.geo;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import utils.SegmentVector;
import utils.check.TrackContext;
import utils.circuit.BarrierSides;
import utils.circuit.GameTrack;

/**
 * Pits beside the track (on its side, not on a road of their own) as OpenStreetMap
 * maps them, proposed for a track imported from it: read only, nothing is changed.
 * From the raceways' download (the pit lane: raceways named as one, or tagged
 * service=pit_lane, raceway=pit_lane), and the features' (the buildings beside the
 * lane, and any wall between the lane and the track). Where the lane leaves the
 * track and comes back (the pit entry and exit), where it runs alongside it at about
 * one distance (the pits: their start and end), which side, how wide the lane is,
 * the speed limit, where the pit buildings are and how many pits they hold.
 */
public final class OsmPits
{
	/**
	 * names of pit lanes, whole words (as Raceways.DEFAULT_EXCLUDE has them): "pit" or
	 * "pits" only with a word for the lane after it, or alone, not "Pit Straight" (the
	 * track's straight beside the pits)
	 */
	private static final Pattern	PIT_NAMES		= Pattern.compile(
		"\\bpits? ?(lane|road|exit|entry|in|out|line)\\b|boxengasse|voie des stands|all(e|\\u00e9)e des stands|corsia (dei )?box|calle de boxes|\\bpitstraat\\b"
			// a name that's only the word ("Pits"; French tracks: "Stand"), not "Ligne droite des stands", the pit straight
			+ "|^\\s*(pits?|stands?|box(es)?|boxen)\\s*$",
		Pattern.CASE_INSENSITIVE);
	/** names of pit buildings, whole words */
	private static final Pattern	BUILDING_NAMES	= Pattern.compile("\\bbox(es)?\\b|\\bpits?\\b|\\bgarages?\\b|\\bboxen\\b|\\bstands\\b", Pattern.CASE_INSENSITIVE);
	/** how far apart the lane is sampled, m */
	private static final double		STEP			= 1;
	/** how far from the road's edge the lane's center line can be and still be on the track (where it leaves or joins it), m */
	private static final double		ON_TRACK		= 1;
	/** how far the lane's distance from the track's center may differ from the pits' typical distance along them, m */
	private static final double		PARALLEL		= 2.5;
	/** how far beyond the lane's outer edge a building can start and be a pit building, m */
	private static final double		BUILDING_REACH	= 15;
	/** how far a branch's end may be from the lane to join it, m */
	private static final double		JOINS			= 1.5;
	/** a pit's length when the track doesn't say, m (Pits: empty = 15 m) */
	public static final double		PIT_LENGTH		= 15;
	/**
	 * how far the lane's inner edge may be from the road's edge and still be on the
	 * track's side, m: the games have pits only on it (entry, pits and exit), never on
	 * a road of their own
	 */
	public static final double		ATTACHED		= 10;
	/** how many m along a made-up entry or exit takes for each m it moves out from the road, m */
	public static final double		TAPER			= 8;
	/** a pit lane's width when OpenStreetMap doesn't say, m */
	public static final double		LANE_WIDTH		= 5;
	/** how far before the entry and past the exit as found (the way's) the outline's split from and merge with the track are looked for, m */
	public static final double		END_REACH		= 50;
	/** how much of the lane beside the pits a road's surface has to hold to be its outline, 0 to 1 */
	public static final double		OUTLINE_COVERS	= 0.8;
	/** how much of the track's center line beside the pits an outline may hold: more, and it's the track's surface (or the whole venue's), not the lane's */
	public static final double		OUTLINE_TRACK	= 0.2;
	/**
	 * with no outline in OpenStreetMap, one is made (Proposal.outlineMade): how far
	 * past the fast lane's outer edge the garage side (an area in front of the garages,
	 * or a pit building's front) is looked for along the pits, m
	 */
	public static final double		GARAGE_REACH	= 20;
	/** how near the fast lane's outer edge an area has to start to be the one in front of the garages, m */
	private static final double		AREA_NEAR		= 1.5;
	/** how much of the pits the garage side has to be found along for an outline to be made, 0 to 1 */
	public static final double		MADE_COVERS		= 0.5;
	/** how far short of a pit building's front an area in front of the garages is kept, m (the pit side's barrier there, and a little) */
	private static final double		BUILDING_SHORT	= 1.5;
	/** a gap along the pits this short where no garage side is found is bridged, m */
	private static final double		MADE_GAP		= 10;
	/**
	 * how far the made outline keeps out to the garages past where they're last found,
	 * m: its step back to the fast lane past the pits' ends, not on them (the pit lane
	 * fit measures across the track there, along the step)
	 */
	private static final double		MADE_HOLD		= 3;

	private OsmPits()
	{
	}

	/** one way OpenStreetMap has: its tags and its points in the track's frame */
	private static final class Way
	{
		long				id;
		Map<String, Object>	tags;
		double[][]			xy;
		/** its nodes' ids, one for each point (none when the download hasn't them) */
		long[]				nodes;
		/** the circuit (type=circuit) that lists it as its pit lane (role pit_lane, pit or pits), else null */
		String				circuitPitLane;

		String tag(String key)
		{
			Object v = tags.get(key);
			return v == null ? null : v.toString();
		}

		/** @return its English name when it has one (for the report, and as names are matched), else its name */
		String name()
		{
			String n = tag("name:en");
			return n != null ? n : tag("name");
		}

		/** @return whether its name, or its English one, matches */
		boolean named(Pattern names)
		{
			return tag("name") != null && names.matcher(tag("name")).find() || tag("name:en") != null && names.matcher(tag("name:en")).find();
		}
	}

	/** where a point is beside the track: how far along it (m, the lap from the start line) and how far right of its center (m, left negative) */
	private static final class Beside
	{
		final double	along, right, halfRight, halfLeft;

		Beside(double along, double right, double halfRight, double halfLeft)
		{
			this.along = along;
			this.right = right;
			this.halfRight = halfRight;
			this.halfLeft = halfLeft;
		}

		/** @return how far outside the road's edge on its side, m (negative: on the road) */
		double outside()
		{
			return right >= 0 ? right - halfRight : -right - halfLeft;
		}
	}

	/** The track's center line, step by step as the game builds it, for where points are beside it. */
	public static final class Centre
	{
		final List<double[]>	steps	= new ArrayList<double[]>();
		/** the lap's length, m */
		public final double		lap;
		final SegmentVector		segments;
		final double[]			starts;

		/**
		 * @return where a point (the track's frame) is beside the track: m along the lap
		 *         (0 to its length), how far right of the center line (left negative), and
		 *         how far outside the road's edge on its side (negative: on the road)
		 */
		public double[] locate(double x, double y)
		{
			Beside b = beside(x, y);
			if (b == null)
				return null;
			return new double[] { ((b.along % lap) + lap) % lap, b.right, b.outside() };
		}

		public Centre(TrackContext context)
		{
			segments = context.getTrackData().getSegments();
			starts = BarrierSides.segmentStarts(segments);
			lap = starts[starts.length - 1];
			GameTrack track = GameTrack.build(context);
			Map<String, Integer> index = new HashMap<String, Integer>();
			for (int i = 0; i < segments.size(); i++)
				index.put(segments.get(i).getName(), i);
			Map<String, int[]> count = new HashMap<String, int[]>(), seen = new HashMap<String, int[]>();
			for (GameTrack.Seg m : track.segs)
			{
				int[] c = count.get(String.valueOf(m.name));
				if (c == null)
					count.put(String.valueOf(m.name), c = new int[1]);
				c[0]++;
			}
			for (GameTrack.Seg m : track.segs)
			{
				Integer i = index.get(String.valueOf(m.name));
				if (i == null)
					continue;
				int[] k = seen.get(String.valueOf(m.name));
				if (k == null)
					seen.put(String.valueOf(m.name), k = new int[1]);
				int n = count.get(String.valueOf(m.name))[0];
				double from = starts[i] + (starts[i + 1] - starts[i]) * k[0] / n, to = starts[i] + (starts[i + 1] - starts[i]) * (k[0] + 1) / n;
				k[0]++;
				float[][] v = m.vertex;
				// start and end of the step's center line, its along, and its half widths
				double sx = (v[GameTrack.TR_SL][0] + v[GameTrack.TR_SR][0]) / 2, sy = (v[GameTrack.TR_SL][1] + v[GameTrack.TR_SR][1]) / 2;
				double ex = (v[GameTrack.TR_EL][0] + v[GameTrack.TR_ER][0]) / 2, ey = (v[GameTrack.TR_EL][1] + v[GameTrack.TR_ER][1]) / 2;
				double half = Math.hypot(v[GameTrack.TR_SR][0] - v[GameTrack.TR_SL][0], v[GameTrack.TR_SR][1] - v[GameTrack.TR_SL][1]) / 2;
				steps.add(new double[] { sx, sy, ex, ey, from, to, half });
			}
		}

		Beside beside(double x, double y)
		{
			double best = Double.POSITIVE_INFINITY;
			Beside at = null;
			for (double[] s : steps)
			{
				double ex = s[2] - s[0], ey = s[3] - s[1], l2 = ex * ex + ey * ey;
				if (l2 < 1e-12)
					continue;
				double u = Math.max(0, Math.min(1, ((x - s[0]) * ex + (y - s[1]) * ey) / l2));
				double cx = s[0] + ex * u, cy = s[1] + ey * u, d = Math.hypot(x - cx, y - cy);
				if (d < best)
				{
					best = d;
					double l = Math.sqrt(l2);
					// right of the direction of travel: (ey, -ex)
					double right = ((x - cx) * ey - (y - cy) * ex) / l;
					at = new Beside(s[4] + u * (s[5] - s[4]), right, s[6], s[6]);
				}
			}
			return at;
		}

		/**
		 * @return the point (the track's frame) a place along the lap is at, on the
		 *         center line or right of it (left negative); null without the track
		 */
		public double[] point(double along, double right)
		{
			double a = ((along % lap) + lap) % lap;
			// the step it's in (the last one when it's past them all, rounding)
			double[] best = null;
			for (double[] s : steps)
			{
				best = s;
				if (s[4] <= a && a <= s[5])
					break;
			}
			if (best == null)
				return null;
			double u = best[5] > best[4] ? (a - best[4]) / (best[5] - best[4]) : 0;
			double ex = best[2] - best[0], ey = best[3] - best[1], l = Math.hypot(ex, ey);
			double x = best[0] + ex * u, y = best[1] + ey * u;
			if (l < 1e-9)
				return new double[] { x, y };
			// right of the direction of travel: (ey, -ex)
			return new double[] { x + right * ey / l, y - right * ex / l };
		}

		/** @return a place along the lap in words: m from the start line (before it negative), and the segment it's in */
		String where(double along)
		{
			double a = ((along % lap) + lap) % lap;
			int i = 0;
			while (i + 1 < starts.length - 1 && starts[i + 1] <= a)
				i++;
			double line = a > lap / 2 ? a - lap : a;
			return String.format(Locale.US, "%.1f m %s the start line (%.1f m into %s)", Math.abs(line), line < 0 ? "before" : "after", a - starts[i],
				segments.get(i).getName());
		}

		/** @return the segment at a place along the lap */
		String segment(double along)
		{
			double a = ((along % lap) + lap) % lap;
			int i = 0;
			while (i + 1 < starts.length - 1 && starts[i + 1] <= a)
				i++;
			return segments.get(i).getName();
		}
	}

	/** what was found, in words */
	public static final class Proposal
	{
		/** "right" or "left", or null when no pit lane was found beside the track */
		public String				side;
		/** where the lane leaves and joins the track, and where it runs alongside it (the pits), m along the lap */
		public double				entry	= Double.NaN, start = Double.NaN, end = Double.NaN, exit = Double.NaN;
		/**
		 * the nodes the lane leaves and joins the track at: ones it shares with a track
		 * raceway, on the road; 0 when it shares none there (then where its end is,
		 * nearest the track)
		 */
		public long					entryNode, exitNode;
		/** the entry's way, in words, when it's another pit way than the lane's (the lane's own entry is detached); else null */
		public String				entryBranch;
		/** the pit buildings, m along the lap; NaN when there are none */
		public double				buildingsStart	= Double.NaN, buildingsEnd = Double.NaN;
		/** the lane's width, m (LANE_WIDTH when OpenStreetMap doesn't say) */
		public double				laneWidth;
		/** whether OpenStreetMap gives the lane's width (else it's LANE_WIDTH) */
		public boolean				laneWidthMapped;
		/** how far the lane's center is from the track's, typically, and from the road's edge to the lane's inner edge, m */
		public double				laneOffset, gap;
		/** the speed limit, km/h, NaN when OpenStreetMap doesn't say */
		public double				speedLimit	= Double.NaN;
		/** how many pits the buildings hold, PIT_LENGTH each */
		public int					pits;
		/** how much of the pits has a wall between the lane and the track in OpenStreetMap, 0 to 1 */
		public double				wallCover;
		/** how far that wall is from the road's edge, typically, m; NaN without one */
		public double				wallFrom	= Double.NaN;
		/**
		 * a barrier between the road and the lane along the entry, on to the pits: where
		 * it starts, m along the lap (NaN for none), and how far from the road's edge it
		 * is, typically; and along the exit, from the pits: where it ends
		 */
		public double				entryWallStart	= Double.NaN, entryWallFrom = Double.NaN, exitWallEnd = Double.NaN, exitWallFrom = Double.NaN;
		/** the track's center line the places are along */
		private Centre				centre;
		/** the pit lane's points (the track's frame), as it runs with the track; null when there's none */
		public double[][]			lane;
		/**
		 * the pit lane's outline (the track's frame, closed): an area tagged as the pit
		 * lane, or a road's surface (area:highway=raceway) holding most of the lane beside
		 * the pits (OUTLINE_COVERS); null when OpenStreetMap has none
		 */
		public double[][]			outline;
		/** the outline's way, and whether it's tagged as the pit lane (else it's a road's surface that holds it) */
		public long					outlineId;
		public boolean				outlineTagged;
		/**
		 * whether the outline is the track's surface too: a road's surface holding more
		 * of the track's center line round the lap than of the lane (one area for the
		 * whole road, as Salzburgring's): along the pits its edge is the lane's
		 */
		public boolean				outlineShared;
		/** how much of the lane beside the pits the outline holds, 0 to 1 */
		public double				outlineCovers;
		/**
		 * whether the outline is made, OpenStreetMap having none: the fast lane (the pit
		 * lane's line, laneWidth wide), and along the pits out to the garages (an area in
		 * front of them, else a pit building's front); what it's made from, in words
		 */
		public boolean				outlineMade;
		public String				outlineMadeFrom;
		/**
		 * with an outline, and the entry or exit attached: whether it's where the outline
		 * starts to split from the track, or finishes merging with it (else the outline
		 * doesn't meet the track there, and it isn't known well enough to use)
		 */
		public boolean				entryFromOutline, exitFromOutline;
		/** the outline's way, and the ways looked at for it (the track's surface among them) */
		private Way					outlineWay;
		private List<Way>			outlineCandidates;
		/**
		 * whether the entry, the pits and the exit are each on the track's side as
		 * OpenStreetMap has them (the lane within ATTACHED of the road's edge all along,
		 * and leaving and joining the track): the games have no other pits
		 */
		public boolean				entryAttached, pitsAttached, exitAttached;
		/** where an entry on the track's side can be, m along the lap: the attached entry's, or where the lane is attached from */
		public double				attachedEntry	= Double.NaN;
		/** where an exit on the track's side can be, m along the lap */
		public double				attachedExit	= Double.NaN;
		/** what OpenStreetMap has between the road and the lane beside the pits: from, to (m along the lap), and how far from the road's edge it is, nearest and farthest */
		public final List<double[]>	between	= new ArrayList<double[]>();
		/** where an attached entry of its own joins the lane, m along the lap, NaN for none */
		public double				branchJoins		= Double.NaN;
		/** whether the entry or exit is made up (the lane's own is detached): a ramp to where the lane is attached */
		public boolean				entryMadeUp, exitMadeUp;

		/** @return where the pits themselves start, m along the lap: the buildings', else where the lane runs alongside */
		public double pitsStart()
		{
			return Double.isNaN(buildingsStart) ? start : buildingsStart;
		}

		/** @return where the pits themselves end, m along the lap */
		public double pitsEnd()
		{
			return Double.isNaN(buildingsEnd) ? end : buildingsEnd;
		}

		/**
		 * @return where a point (the track's frame) is beside the pits: m along the lap
		 *         (0 to the lap's length), how far outside the road's edge, and whether it's
		 *         along the entry (1), the pits (0) or the exit (2); null when it's not on
		 *         the pits' side between the entry and the exit
		 */
		public double[] place(double x, double y)
		{
			if (side == null || centre == null || Double.isNaN(entry) || Double.isNaN(exit))
				return null;
			Beside b = centre.beside(x, y);
			if (b == null || ("right".equals(side) ? b.right <= 0 : b.right >= 0))
				return null;
			double lap = centre.lap, a = unwrap(b.along, entry, lap);
			if (a > unwrap(exit, entry, lap))
				return null;
			int zone = a < unwrap(pitsStart(), entry, lap) ? 1 : a > unwrap(pitsEnd(), entry, lap) ? 2 : 0;
			return new double[] { ((b.along % lap) + lap) % lap, b.outside(), zone };
		}

		/** @return the lap's length, m; NaN without the track */
		public double lap()
		{
			return centre == null ? Double.NaN : centre.lap;
		}

		/** @return a place along the lap in words (m from the start line, the segment it's in), null without the track */
		public String where(double along)
		{
			return centre == null ? null : centre.where(along);
		}

		/** @return the point (the track's frame) at a place along the lap, right of the center line (left negative); null without the track */
		public double[] point(double along, double right)
		{
			return centre == null ? null : centre.point(along, right);
		}

		/** @return the name of the segment at a place along the lap, null without the track */
		public String segmentAt(double along)
		{
			return centre == null ? null : centre.segment(along);
		}

		/** @return whether the games can have the pits as OpenStreetMap has them */
		public boolean attached()
		{
			return entryAttached && pitsAttached && exitAttached;
		}

		/**
		 * @return whether a point (the track's frame) is between the road and the pit
		 *         lane: on the pits' side, from the entry to the exit, off the road but
		 *         nearer it than the lane (where the pit wall is, which the pits' border
		 *         stands for)
		 */
		public boolean betweenRoadAndLane(double x, double y)
		{
			if (side == null || centre == null || Double.isNaN(entry) || Double.isNaN(exit))
				return false;
			Beside b = centre.beside(x, y);
			if (b == null || ("right".equals(side) ? b.right <= 0 : b.right >= 0))
				return false;
			double a = unwrap(b.along, entry, centre.lap);
			if (a > unwrap(exit, entry, centre.lap))
				return false;
			double off = b.outside();
			return off > -0.5 && off < gap + 0.5;
		}
		/** the report */
		public final List<String>	lines	= new ArrayList<String>();

		public String report()
		{
			return String.join(System.lineSeparator(), lines);
		}
	}

	/**
	 * @param context the track as it is (imported from OpenStreetMap: placed on the
	 *            earth by its georeference)
	 * @param frame the track's frame on the earth (Imagery.Frame from its georeference)
	 * @param racewaysJson the raceways' download (OsmImportDialog.RACEWAYS_SAVED)
	 * @param featuresJson the features' download (osm_barriers.json), or null
	 * @return what OpenStreetMap has for pits beside the track
	 */
	public static Proposal propose(TrackContext context, Imagery.Frame frame, String racewaysJson, String featuresJson) throws IOException
	{
		Proposal p = new Proposal();
		Centre centre = new Centre(context);
		p.centre = centre;
		List<Way> raceways = ways(racewaysJson, frame);
		List<Way> pitWays = new ArrayList<Way>();
		for (Way w : raceways)
			if (isPitLane(w))
				pitWays.add(w);
		if (pitWays.isEmpty())
		{
			p.lines.add("No pit lane: OpenStreetMap has no raceway named or tagged as one here.");
			return p;
		}
		// the ways joined end to start into lanes (each way the way its oneway tag says)
		List<List<Way>> chains = chains(pitWays);
		List<double[][]> lanes = new ArrayList<double[][]>();
		for (List<Way> chain : chains)
			lanes.add(points(chain));
		// the longest is the pit lane; the others enter or leave it
		int main = 0;
		for (int i = 1; i < lanes.size(); i++)
			if (length(lanes.get(i)) > length(lanes.get(main)))
				main = i;
		double[][] lane = resample(lanes.get(main), STEP);
		List<Beside> at = new ArrayList<Beside>();
		for (double[] q : lane)
			at.add(centre.beside(q[0], q[1]));
		// which side: where the lane is off the road, most of it
		int rightCount = 0, leftCount = 0;
		List<Double> offsets = new ArrayList<Double>();
		for (Beside b : at)
			if (b.outside() > ON_TRACK)
			{
				if (b.right > 0)
					rightCount++;
				else
					leftCount++;
				offsets.add(Math.abs(b.right));
			}
		if (offsets.isEmpty())
		{
			p.lines.add("The pit lane OpenStreetMap has is on the track all along it: nothing beside the track.");
			return p;
		}
		boolean right = rightCount >= leftCount;
		p.side = right ? "right" : "left";
		// the way it runs: with the track, by where it's alongside it
		p.laneOffset = median(offsets);
		int[] run = parallel(at, right, p.laneOffset);
		if (run == null)
		{
			p.lines.add("The pit lane never runs alongside the track at one distance for long: its pits can't be on the track's side.");
			return p;
		}
		// the sampled points, with at
		List<double[]> sampled = new ArrayList<double[]>(java.util.Arrays.asList(lane));
		p.start = at.get(run[0]).along;
		p.end = at.get(run[1]).along;
		// (for the dialog's map)
		p.lane = lanes.get(main).clone();
		// where it leaves and joins the track: the nodes it shares with the track's
		// raceways there (on the road), else its ends (on the road, or nearest to it)
		p.entry = at.get(0).along;
		p.exit = at.get(at.size() - 1).along;
		boolean entryOn = at.get(0).outside() <= ON_TRACK, exitOn = at.get(at.size() - 1).outside() <= ON_TRACK;
		Junction[] ends = junctions(chains.get(main), raceways, pitWays, centre, length(lanes.get(main)), run);
		String entryNode = "", exitNode = "";
		if (ends[0] != null)
		{
			p.entry = ends[0].along;
			p.entryNode = ends[0].node;
			entryOn = true;
			entryNode = " at node " + ends[0].node + ", which it shares with " + ends[0].with;
		}
		else
			entryNode = " (it shares no node with the track there: where its first point is nearest)";
		if (ends[1] != null)
		{
			p.exit = ends[1].along;
			p.exitNode = ends[1].node;
			exitOn = true;
			exitNode = " at node " + ends[1].node + ", which it shares with " + ends[1].with;
		}
		else
			exitNode = " (it shares no node with the track there: where its last point is nearest)";
		// the lane's width, speed limit
		p.laneWidth = LANE_WIDTH;
		for (Way w : chains.get(main))
		{
			double width = number(w.tag("width"));
			if (!Double.isNaN(width) && width > 0)
			{
				p.laneWidth = width;
				p.laneWidthMapped = true;
			}
			double speed = speed(w.tag("maxspeed"));
			if (!Double.isNaN(speed))
				p.speedLimit = speed;
		}
		double half = right ? at.get(run[0]).halfRight : at.get(run[0]).halfLeft;
		p.gap = p.laneOffset - half - p.laneWidth / 2;

		p.lines.add(String.format(Locale.US, "Pit lane: %s (%d way%s, %.0f m), on the %s, %.1f m wide%s.", names(chains.get(main)), chains.get(main).size(),
			chains.get(main).size() == 1 ? "" : "s", length(lanes.get(main)), p.side, p.laneWidth, p.laneWidthMapped ? "" : " (OpenStreetMap doesn't say: the default)"));
		p.lines.add("Leaves the track " + centre.where(p.entry) + entryNode
			+ (entryOn ? "" : String.format(Locale.US, ", its first point %.1f m off the road", at.get(0).outside())) + ".");
		p.lines.add(String.format(Locale.US, "Alongside the track at %.1f m from its center (%.1f m from the road's edge to the lane's), from %s to %s: %.0f m.", p.laneOffset,
			p.gap, centre.where(p.start), centre.where(p.end), unwrap(p.end, p.start, centre.lap) - p.start));
		p.lines.add("Joins the track " + centre.where(p.exit) + exitNode
			+ (exitOn ? "" : String.format(Locale.US, ", its last point %.1f m off the road", at.get(at.size() - 1).outside())) + ".");
		p.lines.add(String.format(Locale.US, "Entry %.0f m long, exit %.0f m long.", unwrap(p.start, p.entry, centre.lap) - p.entry, unwrap(p.exit, p.end, centre.lap) - p.end));
		// on the track's side or detached (the games have pits only on the side)
		double laneHalf = p.laneWidth / 2;
		Part entryPart = new Part(at, 0, run[0] - 1, laneHalf), pitsPart = new Part(at, run[0], run[1], laneHalf),
			exitPart = new Part(at, run[1] + 1, at.size() - 1, laneHalf);
		p.entryAttached = entryOn && entryPart.attached();
		p.pitsAttached = pitsPart.attached();
		p.exitAttached = exitOn && exitPart.attached();
		p.attachedEntry = p.entryAttached ? p.entry : entryPart.lastDetached >= 0 && entryPart.lastDetached + 1 < at.size() ? at.get(entryPart.lastDetached + 1).along : p.start;
		p.attachedExit = p.exitAttached ? p.exit : exitPart.firstDetached > 0 ? at.get(exitPart.firstDetached - 1).along : p.end;
		p.lines.add(entryPart.say("Entry", centre, entryOn ? null : "it doesn't leave from the track"));
		p.lines.add(pitsPart.say("Pits", centre, null));
		p.lines.add(exitPart.say("Exit", centre, exitOn ? null : "it doesn't join the track"));

		// the buildings first: an entry of its own has to join the lane before them
		List<Way> features = featuresJson == null ? null : ways(featuresJson, frame);
		if (featuresJson != null)
			features(p, centre, features, right);
		else
			p.lines.add("No features' download: no buildings or pit wall looked for.");
		// its outline: what's mapped of its surface; else one made from the lane's line and the garages
		outline(p, raceways, features, sampled.subList(run[0], run[1] + 1), sampled);

		// the other pit ways: entries or exits on the lane (an entry of its own taken in place of the lane's detached one: its points)
		double[][] mainPoints = lanes.get(main);
		List<double[]> entryPoints = null;
		List<Beside> entryAt = null;
		for (int i = 0; i < lanes.size(); i++)
		{
			if (i == main)
				continue;
			double[][] other = lanes.get(i);
			double[] s = other[0], e = other[other.length - 1];
			Beside bs = centre.beside(s[0], s[1]), be = centre.beside(e[0], e[1]);
			String what = names(chains.get(i));
			if (nearLine(e, mainPoints) <= JOINS && bs.outside() <= ON_TRACK)
			{
				Beside join = centre.beside(e[0], e[1]);
				// on the track's side all along, and joining the lane where it's attached on to the pits
				List<Beside> branch = new ArrayList<Beside>();
				List<double[]> branchPoints = new ArrayList<double[]>();
				for (double[] q : resample(other, STEP))
				{
					branch.add(centre.beside(q[0], q[1]));
					branchPoints.add(q);
				}
				Part part = new Part(branch, 0, branch.size() - 1, laneHalf);
				// (before the pits themselves: the buildings, else where the lane runs alongside)
				double pitsFrom = Double.isNaN(p.buildingsStart) ? p.start : p.buildingsStart;
				boolean onwards = unwrap(pitsFrom, join.along, centre.lap) - join.along < centre.lap / 2;
				boolean usable = part.attached() && onwards;
				p.branchJoins = usable ? join.along : p.branchJoins;
				p.lines.add(String.format(Locale.US, "Another entry: %s leaves the track %s and joins the lane beside %s (%.0f m long): %s.", what, centre.where(bs.along),
					centre.where(join.along), length(other), usable ? String.format(Locale.US, "on the track's side all along (at most %.1f m from the road's edge)", part.maxGap)
						: !part.attached() ? String.format(Locale.US, "detached (up to %.1f m from the road's edge)", part.maxGap) : "it joins the lane past the pits' start"));
				if (usable && !p.entryAttached)
				{
					p.attachedEntry = bs.along;
					p.entryAttached = true;
					p.entry = bs.along;
					// its first node, when it shares it with the track
					Way head = chains.get(i).get(0);
					p.entryNode = head.nodes != null && trackNodes(raceways, pitWays).containsKey(head.nodes[0]) ? head.nodes[0] : 0;
					p.entryBranch = what;
					entryPoints = branchPoints;
					entryAt = branch;
					p.lines.add("  The pits' entry is this one: the lane's own is detached.");
				}
			}
			else if (nearLine(s, mainPoints) <= JOINS && be.outside() <= ON_TRACK)
				p.lines.add(String.format(Locale.US, "Another exit: %s leaves the lane beside %s and joins the track %s (%.0f m long).", what, centre.where(bs.along),
					centre.where(be.along), length(other)));
			else
				p.lines.add(String.format(Locale.US, "Another pit way, %s (%.0f m), neither enters nor leaves the lane: left out.", what, length(other)));
		}
		// no outline: one made from the lane's line and the garages; with an entry of its own, from that entry on to the
		// lane where it joins it, and the lane from there (not the lane's detached entry)
		if (p.outline == null && features != null)
		{
			List<double[]> made = sampled;
			List<Beside> madeAt = at;
			if (entryPoints != null && !entryPoints.isEmpty())
			{
				double[] join = entryPoints.get(entryPoints.size() - 1);
				int k = 0;
				for (int i = 1; i < sampled.size(); i++)
					if (Math.hypot(sampled.get(i)[0] - join[0], sampled.get(i)[1] - join[1]) < Math.hypot(sampled.get(k)[0] - join[0], sampled.get(k)[1] - join[1]))
						k = i;
				made = new ArrayList<double[]>(entryPoints);
				madeAt = new ArrayList<Beside>(entryAt);
				made.addAll(sampled.subList(Math.min(k + 1, sampled.size()), sampled.size()));
				madeAt.addAll(at.subList(Math.min(k + 1, at.size()), at.size()));
			}
			madeOutline(p, centre, features, made, madeAt, right);
			if (p.outlineMade && entryPoints != null)
			{
				p.outlineMadeFrom += ", from " + p.entryBranch + " (the lane's own entry is detached)";
				p.lines.add("  Made from " + p.entryBranch + " where it leaves the track, on to the lane where it joins it: not the lane's own detached entry.");
			}
		}
		if (!Double.isNaN(p.speedLimit))
			p.lines.add(String.format(Locale.US, "Speed limit: %.0f km/h.", p.speedLimit));
		else
			p.lines.add("Speed limit: OpenStreetMap doesn't say.");


		// the pits themselves: beside the buildings when there are some, else the lane alongside
		double pitsStart = Double.isNaN(p.buildingsStart) ? p.start : p.buildingsStart, pitsEnd = Double.isNaN(p.buildingsEnd) ? p.end : p.buildingsEnd;
		p.lines.add("");
		if (p.attached())
			p.lines.add("The games can have these pits as OpenStreetMap has them: entry, pits and exit on the track's side.");
		else if (!p.pitsAttached)
		{
			p.lines.add("The games can't have these pits: the lane beside them is detached from the track.");
			return p;
		}
		else
			p.lines.add("As OpenStreetMap has them the pits' " + (p.entryAttached ? "" : "entry") + (!p.entryAttached && !p.exitAttached ? " and " : "")
				+ (p.exitAttached ? "" : "exit") + " can't be on the track's side: below, " + (p.entryAttached ? "" : String.format(Locale.US,
					"the entry is made up, a ramp from the track %.0f m long out to where the lane is attached from (%s)", TAPER * (p.laneOffset - (p.laneOffset - p.gap - p.laneWidth / 2)),
					centre.where(p.attachedEntry))) + (!p.entryAttached && !p.exitAttached ? ", and " : "")
				+ (p.exitAttached ? "" : String.format(Locale.US, "the exit is made up, a ramp %.0f m long back to the track from where the lane is attached to (%s)",
					TAPER * (p.laneOffset - (p.laneOffset - p.gap - p.laneWidth / 2)), centre.where(p.attachedExit))) + ".");
		double halfRoad = p.laneOffset - p.gap - p.laneWidth / 2;
		if (!p.entryAttached)
		{
			// a ramp from the track out to where the lane is attached from
			p.entry = p.attachedEntry - TAPER * (p.laneOffset - halfRoad);
			p.entryMadeUp = true;
		}
		if (!p.exitAttached)
		{
			p.exit = p.attachedExit + TAPER * (p.laneOffset - halfRoad);
			p.exitMadeUp = true;
		}
		// the entry and exit where the outline splits from and merges with the track,
		// when they're attached as OpenStreetMap has them
		if (p.entryAttached && !p.entryMadeUp)
			endFromOutline(p, true);
		if (p.exitAttached && !p.exitMadeUp)
			endFromOutline(p, false);
		// a made outline is the lane's own line widened: it leaves and joins the track where the lane does
		if (p.outlineMade)
		{
			if (p.entryAttached && !p.entryMadeUp)
			{
				p.entryFromOutline = true;
				p.lines.add("Entry from the made outline: where the lane leaves the track, " + centre.where(p.entry) + (p.entryNode != 0 ? ", at node " + p.entryNode : "") + ".");
			}
			if (p.exitAttached && !p.exitMadeUp)
			{
				p.exitFromOutline = true;
				p.lines.add("Exit from the made outline: where the lane joins the track, " + centre.where(p.exit) + (p.exitNode != 0 ? ", at node " + p.exitNode : "") + ".");
			}
		}
		if (features != null)
			entryExitWalls(p, centre, features, right, pitsStart, pitsEnd);
		p.lines.add("As Properties > Pits would have it (" + p.side + " side, the pits " + (Double.isNaN(p.buildingsStart) ? "where the lane runs alongside" : "beside the buildings")
			+ "):");
		p.lines.add(String.format(Locale.US, "  entry %s, start %s, end %s, exit %s", centre.segment(p.entry), centre.segment(pitsStart), centre.segment(pitsEnd), centre.segment(p.exit)));
		// as the generator's fields measure them: a spiral by its formula length, longer than the game drives it
		utils.SegmentVector segments = context.getTrackData().getSegments();
		double[] driven = utils.circuit.BarrierSides.segmentStarts(segments), formula = utils.circuit.PitGenerator.positions(segments);
		double round = formula[segments.size()], genEntry = OsmPitInputs.along(p.entry, driven, formula), genStart = OsmPitInputs.along(pitsStart, driven, formula),
			genEnd = OsmPitInputs.along(pitsEnd, driven, formula), genExit = OsmPitInputs.along(p.exit, driven, formula);
		p.lines.add(String.format(Locale.US, "  pit generator: entry length %.0f m, pits offset %.0f m, pits length %.0f m, exit length %.0f m%s",
			OsmPitInputs.from(genEntry, genStart, round), genStart > round / 2 ? genStart - round : genStart, OsmPitInputs.from(genStart, genEnd, round),
			OsmPitInputs.from(genEnd, genExit, round),
			Double.isNaN(p.buildingsStart) ? "" : String.format(Locale.US, ", buildings offset 0 m, %d pits of %.0f m", p.pits, PIT_LENGTH)));
		if (!Double.isNaN(p.speedLimit))
			p.lines.add(String.format(Locale.US, "  speed limit %.0f km/h", p.speedLimit));
		// the pit wall: the border between the road and the lane, as wide as the gap where the
		// command centers are (a wide wall), else a plain wall
		p.lines.add(String.format(Locale.US, "  pit wall: the border between the road and the lane, %.1f m from the road's edge to the lane's", p.gap)
			+ (p.between.isEmpty() ? "; OpenStreetMap has no command centers on it: where they go, a wall that wide, else a plain wall"
				: "; a wall that wide along what OpenStreetMap has between them (the command centers, see above), else a plain wall"));
		return p;
	}

	/** A stretch of the lane (entry, pits or exit): how far it gets from the road's edge, and where it's detached. */
	private static final class Part
	{
		/** the most the lane's inner edge is from the road's edge, m, and where along the lap */
		double			maxGap, maxAt	= Double.NaN;
		/** the first and last of the lane's points detached (more than ATTACHED from the road's edge), -1 for none */
		int				firstDetached	= -1, lastDetached = -1;
		final double	from, to;
		final boolean	empty;

		Part(List<Beside> at, int first, int last, double laneHalf)
		{
			empty = last < first;
			from = empty ? Double.NaN : at.get(first).along;
			to = empty ? Double.NaN : at.get(last).along;
			for (int i = first; i <= last; i++)
			{
				double gap = Math.max(0, at.get(i).outside() - laneHalf);
				if (gap > maxGap)
				{
					maxGap = gap;
					maxAt = at.get(i).along;
				}
				if (gap > ATTACHED)
				{
					if (firstDetached < 0)
						firstDetached = i;
					lastDetached = i;
				}
			}
		}

		boolean attached()
		{
			return firstDetached < 0;
		}

		String say(String what, Centre centre, String also)
		{
			if (empty)
				return what + ": none.";
			if (attached() && also == null)
				return String.format(Locale.US, "%s: on the track's side (at most %.1f m from the road's edge).", what, maxGap);
			return String.format(Locale.US, "%s: DETACHED%s%s: the games have pits only on the track's side (the lane within %.0f m of the road's edge).", what,
				attached() ? "" : String.format(Locale.US, ", up to %.1f m from the road's edge (%s)", maxGap, centre.where(maxAt)), also == null ? "" : (attached() ? ", " : "; ") + also, ATTACHED);
		}
	}

	/** The buildings beside the pits, and any wall between the lane and the track. */
	private static void features(Proposal p, Centre centre, List<Way> features, boolean right)
	{
		double from = p.start, to = unwrap(p.end, p.start, centre.lap);
		double laneOuter = p.laneOffset + p.laneWidth / 2, laneInner = p.laneOffset - p.laneWidth / 2;
		// the buildings: on the pits' side, starting within BUILDING_REACH of the lane's outer edge, beside the pits
		List<double[]> buildings = new ArrayList<double[]>();
		for (Way w : features)
		{
			if (w.tag("building") == null || w.xy.length < 3)
				continue;
			double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY, near = Double.POSITIVE_INFINITY;
			boolean side = true;
			for (double[] q : w.xy)
			{
				Beside b = centre.beside(q[0], q[1]);
				side &= right ? b.right > 0 : b.right < 0;
				double a = unwrap(b.along, from - centre.lap / 4, centre.lap);
				lo = Math.min(lo, a);
				hi = Math.max(hi, a);
				near = Math.min(near, Math.abs(b.right));
			}
			// (as long along the track as it is: one whose points fall beside two parts of the
			// track, where it crosses itself or comes back past, isn't beside the pits)
			double size = 0;
			for (double[] a : w.xy)
				for (double[] b : w.xy)
					size = Math.max(size, Math.hypot(a[0] - b[0], a[1] - b[1]));
			if (!side || near < laneOuter - 1 || near > laneOuter + BUILDING_REACH || hi < from || lo > to || hi - lo > 1.5 * size + 10)
				continue;
			String name = w.name();
			boolean pitName = w.named(BUILDING_NAMES);
			buildings.add(new double[] { lo, hi, near, pitName ? 1 : 0, w.id });
			p.lines.add(String.format(Locale.US, "Building %s: from %s to %s, %.1f m from the track's center%s.", (name != null ? "\"" + name + "\" " : "") + "(way " + w.id + ")",
				centre.where(lo), centre.where(hi), near, pitName ? ", named as pits" : ""));
		}
		if (buildings.isEmpty())
			p.lines.add("No buildings beside the pits.");
		else
		{
			// the buildings next to each other, with a named one among them; else all of them
			Collections.sort(buildings, (x, y) -> Double.compare(x[0], y[0]));
			double lo = Double.NaN, hi = Double.NaN;
			boolean named = false;
			for (double[] b : buildings)
				named |= b[3] == 1;
			for (double[] b : buildings)
			{
				if (Double.isNaN(lo))
				{
					lo = b[0];
					hi = b[1];
					continue;
				}
				if (b[0] <= hi + 2 * PIT_LENGTH)
					hi = Math.max(hi, b[1]);
				else if (!named || containsNamed(buildings, lo, hi))
					break;
				else
				{
					lo = b[0];
					hi = b[1];
				}
			}
			p.buildingsStart = Math.max(lo, from);
			p.buildingsEnd = Math.min(hi, to);
			p.pits = (int) Math.floor((p.buildingsEnd - p.buildingsStart) / PIT_LENGTH);
			p.lines.add(String.format(Locale.US, "Pit buildings: from %s to %s (%.0f m beside the pits): %d pits of %.0f m.", centre.where(p.buildingsStart),
				centre.where(p.buildingsEnd), p.buildingsEnd - p.buildingsStart, p.pits, PIT_LENGTH));
		}
		// a wall between the road and the lane: how much of the pits has one, by the metre
		int n = Math.max(1, (int) Math.ceil(to - from));
		boolean[] walled = new boolean[n];
		List<Double> wallFrom = new ArrayList<Double>();
		for (Way w : features)
		{
			String barrier = w.tag("barrier");
			if (barrier == null || barrier.equals("kerb") || barrier.equals("fence") && w.tag("material") == null)
				continue;
			double[][] q = resample(w.xy, STEP);
			for (double[] point : q)
			{
				Beside b = centre.beside(point[0], point[1]);
				double off = Math.abs(b.right), half = right ? b.halfRight : b.halfLeft;
				if ((right ? b.right > 0 : b.right < 0) && off > half && off < laneInner)
				{
					int k = (int) Math.floor(unwrap(b.along, from, centre.lap) - from);
					if (k >= 0 && k < n)
					{
						walled[k] = true;
						wallFrom.add(off - half);
					}
				}
			}
		}
		// what OpenStreetMap has between the road and the lane: a pit wall's command
		// centers (the teams' stands on it), as a wide wall
		for (Way w : features)
		{
			// (structures only: buildings, man-made structures and shelters; not other
			// amenities, a car park say; the pit wall itself is counted below, painted
			// areas aren't anything)
			if (w.xy.length < 2 || w.tag("building") == null && w.tag("building:part") == null && w.tag("man_made") == null
				&& !"shelter".equals(w.tag("amenity")))
				continue;
			int inside = 0;
			double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY, near = Double.POSITIVE_INFINITY, far = 0;
			for (double[] point : w.xy)
			{
				Beside b = centre.beside(point[0], point[1]);
				double off = Math.abs(b.right), half = right ? b.halfRight : b.halfLeft;
				double a = unwrap(b.along, from, centre.lap);
				if ((right ? b.right > 0 : b.right < 0) && off > half - 0.5 && off < laneInner + 0.5 && a <= to)
				{
					inside++;
					lo = Math.min(lo, a);
					hi = Math.max(hi, a);
					near = Math.min(near, off - half);
					far = Math.max(far, off - half);
				}
			}
			if (inside < Math.max(2, (w.xy.length + 1) / 2))
				continue;
			String what = w.tag("building") != null ? "building" : w.tag("building:part") != null ? "building part" : w.tag("man_made") != null ? "man_made=" + w.tag("man_made")
				: "amenity=" + w.tag("amenity");
			p.between.add(new double[] { lo, hi, near, far });
			p.lines.add(String.format(Locale.US, "Between the road and the lane: %s%s (way %d), from %s to %s, %.1f to %.1f m from the road's edge.", what,
				w.name() != null ? " \"" + w.name() + "\"" : "", w.id, centre.where(lo), centre.where(hi), near, far));
		}
		int count = 0;
		for (boolean w : walled)
			count += w ? 1 : 0;
		p.wallCover = (double) count / n;
		if (!wallFrom.isEmpty())
			p.wallFrom = median(wallFrom);
		p.lines.add(p.wallCover < 0.05 ? "Pit wall: none between the lane and the track in OpenStreetMap (the pits would need one put there)."
			: String.format(Locale.US, "Pit wall: OpenStreetMap has one along %.0f%% of the pits, %.1f m from the road's edge.", 100 * p.wallCover, median(wallFrom)));
		if (p.between.isEmpty())
			p.lines.add("Command centers: none mapped between the road and the lane.");
	}

	/** how far apart the bits of a barrier along the entry or exit can be and still be one, m */
	private static final double	WALL_GAP	= 10;

	/**
	 * A barrier between the road and the lane along the entry, on to the pits, and
	 * along the exit from them: the entry and exit are built like the pits there, a
	 * border out to the barrier with a wall at its edge and the lane beyond.
	 */
	private static void entryExitWalls(Proposal p, Centre centre, List<Way> features, boolean right, double pitsStart, double pitsEnd)
	{
		double lap = centre.lap;
		double startAt = unwrap(pitsStart, p.entry, lap), endAt = unwrap(pitsEnd, p.entry, lap), exitAt = unwrap(p.exit, p.entry, lap);
		int n = Math.max(1, (int) Math.ceil(exitAt - p.entry));
		boolean[] walled = new boolean[n];
		double[] from = new double[n];
		for (Way w : features)
		{
			String barrier = w.tag("barrier");
			if (barrier == null || barrier.equals("kerb") || barrier.equals("fence") && w.tag("material") == null)
				continue;
			for (double[] point : resample(w.xy, STEP))
			{
				Beside b = centre.beside(point[0], point[1]);
				if (b == null || (right ? b.right <= 0 : b.right >= 0))
					continue;
				double off = b.outside();
				if (!(off > 0 && off < p.gap + 0.5))
					continue;
				int k = (int) Math.floor(unwrap(b.along, p.entry, lap) - p.entry);
				if (k >= 0 && k < n)
				{
					walled[k] = true;
					from[k] = off;
				}
			}
		}
		// back from the pits along the entry while the barrier goes on, and on from them along the exit
		int pitsFrom = (int) Math.floor(startAt - p.entry), pitsTo = Math.min(n - 1, (int) Math.ceil(endAt - p.entry));
		int first = -1, gap = 0;
		for (int k = Math.min(pitsFrom, n - 1); k >= 0 && gap <= WALL_GAP; k--)
		{
			if (walled[k])
			{
				first = k;
				gap = 0;
			}
			else
				gap++;
		}
		// the barrier has to reach the pits, or near them
		if (first >= 0 && first < pitsFrom - 1 && reaches(walled, pitsFrom, -1))
		{
			p.entryWallStart = p.entry + first;
			p.entryWallFrom = medianOf(walled, from, first, pitsFrom);
		}
		int last = -1;
		gap = 0;
		for (int k = Math.max(0, pitsTo); k < n && gap <= WALL_GAP; k++)
		{
			if (walled[k])
			{
				last = k;
				gap = 0;
			}
			else
				gap++;
		}
		if (last > pitsTo + 1 && reaches(walled, pitsTo, 1))
		{
			p.exitWallEnd = p.entry + last + 1;
			p.exitWallFrom = medianOf(walled, from, pitsTo, last + 1);
		}
		if (!Double.isNaN(p.entryWallStart))
			p.lines.add(String.format(Locale.US, "Along the entry: a barrier between the road and the lane from %s on to the pits (%.0f m), %.1f m from the road's edge: a wall there, the lane behind it.",
				centre.where(p.entryWallStart), startAt - p.entryWallStart, p.entryWallFrom));
		if (!Double.isNaN(p.exitWallEnd))
			p.lines.add(String.format(Locale.US, "Along the exit: a barrier between the road and the lane from the pits to %s (%.0f m), %.1f m from the road's edge: a wall there, the lane behind it.",
				centre.where(p.exitWallEnd), p.exitWallEnd - endAt, p.exitWallFrom));
	}

	/** @return whether there's a barrier within WALL_GAP of a place, going one way from it */
	private static boolean reaches(boolean[] walled, int at, int way)
	{
		for (int k = at, i = 0; i <= WALL_GAP && k >= 0 && k < walled.length; k += way, i++)
			if (walled[k])
				return true;
		return false;
	}

	private static double medianOf(boolean[] walled, double[] from, int lo, int hi)
	{
		List<Double> values = new ArrayList<Double>();
		for (int k = Math.max(0, lo); k < Math.min(hi, walled.length); k++)
			if (walled[k])
				values.add(from[k]);
		return values.isEmpty() ? Double.NaN : median(values);
	}

	private static boolean containsNamed(List<double[]> buildings, double lo, double hi)
	{
		for (double[] b : buildings)
			if (b[3] == 1 && b[0] >= lo && b[1] <= hi)
				return true;
		return false;
	}

	/** @return the stretch of the lane (first and last index) longest alongside the track at about offset, or null */
	private static int[] parallel(List<Beside> at, boolean right, double offset)
	{
		int[] best = null;
		int from = -1;
		for (int i = 0; i <= at.size(); i++)
		{
			boolean in = i < at.size() && (right ? at.get(i).right > 0 : at.get(i).right < 0) && Math.abs(Math.abs(at.get(i).right) - offset) <= PARALLEL;
			if (in && from < 0)
				from = i;
			if (!in && from >= 0)
			{
				if (best == null || i - 1 - from > best[1] - best[0])
					best = new int[] { from, i - 1 };
				from = -1;
			}
		}
		// at least a few pits long
		return best == null || (best[1] - best[0]) * STEP < 3 * PIT_LENGTH ? null : best;
	}

	/** a node the pit lane shares with one of the track's raceways, on the road */
	private static final class Junction
	{
		long	node;
		/** which of the lane's nodes it is, counted along its ways */
		int		index;
		/** m along the lap, and along the lane from its start (as it runs with the track) */
		double	along, onLane;
		/** the track's way, in words */
		String	with;
	}

	/**
	 * @param chain the pit lane's ways, end to start
	 * @param run where it runs alongside the track (the pits), as indices of its points
	 *            STEP apart from its start
	 * @return the nodes the lane leaves and joins the track at, null for either when
	 *         there's none: of the ones it shares with a track raceway, on the road, the
	 *         one before the pits nearest the lane's start, and on along any straight
	 *         after it that are too (a lane drawn on the road before it leaves); and
	 *         after the pits, the one nearest its end, and back along any straight
	 *         before it. Not one between (a track way that crosses the lane)
	 */
	private static Junction[] junctions(List<Way> chain, List<Way> raceways, List<Way> pitWays, Centre centre, double laneLength, int[] run)
	{
		Map<Long, Way> track = trackNodes(raceways, pitWays);
		List<Junction> found = new ArrayList<Junction>();
		double s = 0;
		double[] last = null;
		int index = -1;
		for (Way w : chain)
		{
			for (int i = 0; i < w.xy.length; i++)
			{
				double[] q = w.xy[i];
				// (a way's first node is the one before's last)
				if (last != null && same(last, q))
					continue;
				index++;
				if (last != null)
					s += Math.hypot(q[0] - last[0], q[1] - last[1]);
				last = q;
				if (w.nodes == null || !track.containsKey(w.nodes[i]))
					continue;
				Beside b = centre.beside(q[0], q[1]);
				if (b == null || b.outside() > ON_TRACK)
					continue;
				Junction j = new Junction();
				j.node = w.nodes[i];
				j.index = index;
				j.along = b.along;
				j.onLane = s;
				Way t = track.get(j.node);
				j.with = t.name() != null ? "\"" + t.name() + "\" (way " + t.id + ")" : "way " + t.id;
				found.add(j);
			}
		}
		// the pits, along the lane (its points are STEP apart from its start)
		double pitsFrom = run[0] * STEP;
		double pitsTo = Math.min(run[1] * STEP, laneLength);
		Junction entry = null, exit = null;
		for (Junction j : found)
		{
			if (j.onLane <= pitsFrom && (entry == null || j.onLane < entry.onLane))
				entry = j;
			if (j.onLane >= pitsTo && (exit == null || j.onLane > exit.onLane))
				exit = j;
		}
		// on along the road: the next node on it too
		for (boolean more = entry != null; more;)
		{
			more = false;
			for (Junction j : found)
				if (j.index == entry.index + 1 && j.onLane <= pitsFrom)
				{
					entry = j;
					more = true;
					break;
				}
		}
		for (boolean more = exit != null; more;)
		{
			more = false;
			for (Junction j : found)
				if (j.index == exit.index - 1 && j.onLane >= pitsTo)
				{
					exit = j;
					more = true;
					break;
				}
		}
		return new Junction[] { entry, exit };
	}

	/**
	 * Finds the pit lane's outline (Proposal.outline): of the closed ways that are an
	 * area tagged as a pit lane (raceway=pitlane and the like), or a road's surface
	 * (area:highway=raceway), the one holding the most of the lane beside the pits, at
	 * least OUTLINE_COVERS of it; not one that holds the track's center line beside
	 * them too (more than OUTLINE_TRACK of it). One that holds more of the track's
	 * center line round the lap than of the lane is the track's surface too, mapped
	 * as one area with the lane (Salzburgring's ends short of the track beside the
	 * pits, but holds 2 km of the lap): along the pits its edge is the lane's, and it's
	 * taken when no other holds as much (Proposal.outlineShared).
	 *
	 * @param beside the lane's points beside the pits (the track's frame)
	 * @param lane   all the lane's points, STEP apart
	 */
	private static void outline(Proposal p, List<Way> raceways, List<Way> features, List<double[]> beside, List<double[]> lane)
	{
		List<Way> candidates = new ArrayList<Way>(raceways);
		if (features != null)
			candidates.addAll(features);
		// the track's center line beside the pits
		List<double[]> road = new ArrayList<double[]>();
		for (double a = p.start, to = unwrap(p.end, p.start, p.centre.lap); a <= to; a += STEP)
		{
			double[] q = p.centre.point(a, 0);
			if (q != null)
				road.add(q);
		}
		// and round the lap
		List<double[]> wholeLap = new ArrayList<double[]>();
		for (double a = 0; a < p.centre.lap; a += STEP)
		{
			double[] q = p.centre.point(a, 0);
			if (q != null)
				wholeLap.add(q);
		}
		Way best = null, holdsTrack = null;
		double bestCovers = 0;
		boolean bestShared = false;
		java.util.Set<Long> seen = new java.util.HashSet<Long>();
		for (Way w : candidates)
		{
			if (w.xy.length < 4 || !same(w.xy[0], w.xy[w.xy.length - 1]) || !seen.add(w.id))
				continue;
			String raceway = w.tag("raceway"), motorsport = w.tag("motorsport");
			boolean tagged = raceway != null && raceway.matches("pit_?lane|pits?") || motorsport != null && motorsport.matches("pit_?lane|pits?");
			if (!tagged && !"raceway".equals(w.tag("area:highway")) || "no".equals(w.tag("area")))
				continue;
			java.awt.geom.Path2D.Double shape = new java.awt.geom.Path2D.Double();
			shape.moveTo(w.xy[0][0], w.xy[0][1]);
			for (int i = 1; i < w.xy.length; i++)
				shape.lineTo(w.xy[i][0], w.xy[i][1]);
			shape.closePath();
			int in = 0;
			for (double[] q : beside)
				if (shape.contains(q[0], q[1]))
					in++;
			double covers = beside.isEmpty() ? 0 : (double) in / beside.size();
			int track = 0;
			for (double[] q : road)
				if (shape.contains(q[0], q[1]))
					track++;
			int lapIn = 0, laneIn = 0;
			for (double[] q : wholeLap)
				if (shape.contains(q[0], q[1]))
					lapIn++;
			for (double[] q : lane)
				if (shape.contains(q[0], q[1]))
					laneIn++;
			if (!road.isEmpty() && track > OUTLINE_TRACK * road.size())
			{
				if (covers >= OUTLINE_COVERS)
					holdsTrack = w;
				continue;
			}
			boolean shared = lapIn > laneIn;
			// (tagged as the pit lane first, at as much, then one that isn't the track's surface too)
			if (covers > bestCovers
				|| covers == bestCovers && best != null && (tagged && !isPitArea(best) || tagged == isPitArea(best) && !shared && bestShared))
			{
				best = w;
				bestCovers = covers;
				bestShared = shared;
			}
		}
		if (best != null && bestCovers >= OUTLINE_COVERS)
		{
			p.outline = best.xy;
			p.outlineId = best.id;
			p.outlineTagged = isPitArea(best);
			p.outlineCovers = bestCovers;
			p.outlineShared = bestShared;
			p.outlineWay = best;
			p.outlineCandidates = candidates;
			p.lines.add(String.format(Locale.US, "Outline: way %d, %s, holding %.0f%% of the lane beside the pits.", best.id,
				p.outlineTagged ? "tagged as the pit lane"
					: bestShared ? "a road's surface (area:highway=raceway) that's the track's surface too: one area for the road and the lane, its edge the lane's along the pits"
					: "a road's surface (area:highway=raceway) not tagged as the pit lane",
				100 * bestCovers));
		}
		else
			p.lines.add(best == null ? "Outline: none. OpenStreetMap has no area tagged as the pit lane, and no road's surface (area:highway=raceway) around it"
				+ (holdsTrack == null ? "." : String.format(Locale.US, " other than way %d%s, which holds the track too (the track's surface, or the whole venue's).",
					holdsTrack.id, holdsTrack.name() != null ? " (\"" + holdsTrack.name() + "\")" : ""))
				: String.format(Locale.US, "Outline: none. The road's surface that holds the most of the lane beside the pits (way %d) holds only %.0f%% of it (%.0f%% needed).",
					best.id, 100 * bestCovers, 100 * OUTLINE_COVERS));
	}

	/**
	 * With no outline in OpenStreetMap, one made (Proposal.outlineMade): the fast lane,
	 * the pit lane's line laneWidth wide (its width tag, else LANE_WIDTH), and along the
	 * pits (pitsStart to pitsEnd) its outer edge out to the garages: an area in front
	 * of them (a closed way with area:highway, motorsport or raceway, starting within
	 * AREA_NEAR of the fast lane's outer edge), its far edge; else the nearest pit
	 * building's front, within GARAGE_REACH of that edge. Only when the garage side is
	 * found along MADE_COVERS of the pits or more: else there's not enough to go on,
	 * and no outline is made.
	 *
	 * @param lane the lane's points, STEP apart, and where each is beside the track (at)
	 */
	private static void madeOutline(Proposal p, Centre centre, List<Way> features, List<double[]> lane, List<Beside> at, boolean right)
	{
		int n = lane.size();
		if (n < 2)
			return;
		double half = p.laneWidth / 2, lap = centre.lap;
		double from = unwrap(p.pitsStart(), p.entry, lap), to = unwrap(p.pitsEnd(), p.entry, lap);
		// the areas in front of the garages, and the buildings
		List<Way> areas = new ArrayList<Way>(), buildings = new ArrayList<Way>();
		for (Way w : features)
		{
			if (w.xy.length < 4 || !same(w.xy[0], w.xy[w.xy.length - 1]) || w.tag("barrier") != null)
				continue;
			if (w.tag("building") != null)
				buildings.add(w);
			else if (w.tag("area:highway") != null || w.tag("motorsport") != null || w.tag("raceway") != null)
				areas.add(w);
		}
		double[][] near = new double[n][], far = new double[n][];
		double[] out = new double[n];
		boolean[] stall = new boolean[n], found = new boolean[n];
		java.util.Set<String> used = new java.util.LinkedHashSet<String>();
		int stalls = 0, finds = 0, byArea = 0;
		for (int i = 0; i < n; i++)
		{
			double[] q = lane.get(i), a = lane.get(Math.max(0, i - 1)), b = lane.get(Math.min(n - 1, i + 1));
			double tx = b[0] - a[0], ty = b[1] - a[1], tl = Math.hypot(tx, ty);
			if (tl < 1e-9)
			{
				near[i] = q;
				far[i] = q;
				continue;
			}
			// the way out from the track: the one away from its center line
			double ux = -ty / tl, uy = tx / tl;
			Beside here = at.get(i), there = centre.beside(q[0] + ux, q[1] + uy);
			if (there != null && Math.abs(there.right) < Math.abs(here.right))
			{
				ux = -ux;
				uy = -uy;
			}
			near[i] = new double[] { q[0] - ux * half, q[1] - uy * half };
			out[i] = half;
			double along = unwrap(here.along, p.entry, lap);
			if (along >= from && along <= to)
			{
				stall[i] = true;
				stalls++;
				// from just inside the fast lane's outer edge, outwards
				double[] start = { q[0] + ux * (half - 0.5), q[1] + uy * (half - 0.5) }, end = { q[0] + ux * (half + GARAGE_REACH), q[1] + uy * (half + GARAGE_REACH) };
				double garage = Double.NaN;
				String what = null;
				for (Way w : areas)
				{
					List<Double> ts = crossings(start, end, w.xy);
					boolean inside = contains(w.xy, start[0], start[1]);
					double enter = inside ? 0 : ts.isEmpty() ? Double.NaN : ts.get(0);
					if (Double.isNaN(enter) || enter > 0.5 + AREA_NEAR)
						continue;
					// its far edge: the crossing out of it
					double leave = Double.NaN;
					for (double t : ts)
						if (t > enter + 0.01)
						{
							leave = t;
							break;
						}
					if (!Double.isNaN(leave) && (Double.isNaN(garage) || leave > garage))
					{
						garage = leave;
						what = "area way " + w.id;
					}
				}
				boolean area = !Double.isNaN(garage);
				// the nearest pit building's front: with an area, the area stops short of it; without one, the
				// outline is the fast lane there (the pit lane fit steps the pit side out to the buildings' front)
				double front = Double.NaN;
				String building = null;
				for (Way w : buildings)
					for (double t : crossings(start, end, w.xy))
						if (t > 0 && (Double.isNaN(front) || t < front))
						{
							front = t;
							building = "building way " + w.id + (w.name() != null ? " \"" + w.name() + "\"" : "");
						}
				if (area && !Double.isNaN(front))
					garage = Math.min(garage, front - BUILDING_SHORT);
				if (area && garage - 0.5 > 0.5)
				{
					out[i] = half - 0.5 + garage;
					found[i] = true;
					finds++;
					byArea++;
					used.add(what);
				}
				else if (!Double.isNaN(front) && front - 0.5 > 0.5)
				{
					found[i] = true;
					finds++;
					used.add(building);
				}
			}
		}
		if (stalls == 0 || finds < MADE_COVERS * stalls)
		{
			p.lines.add(String.format(Locale.US, "No outline made: the garage side (an area in front of the garages, or a pit building's front, within %.0f m of the fast lane) "
				+ "is found along %.0f%% of the pits (%.0f%% needed).", GARAGE_REACH, stalls == 0 ? 0 : 100.0 * finds / stalls, 100 * MADE_COVERS));
			return;
		}
		// short gaps along the pits bridged: out to the garages either side
		for (int i = 0; i < n; i++)
		{
			if (!stall[i] || found[i])
				continue;
			int j = i;
			while (j < n && stall[j] && !found[j])
				j++;
			if (i > 0 && found[i - 1] && j < n && found[j] && (j - i) * STEP <= MADE_GAP)
				for (int k = i; k < j; k++)
					out[k] = out[i - 1] + (out[j] - out[i - 1]) * (k - i + 1) / (j - i + 1);
			i = j;
		}
		// out to the garages a little past where they're first and last found
		int hold = (int) Math.round(MADE_HOLD / STEP);
		double[] kept = out.clone();
		for (int i = 0; i < n; i++)
			if (found[i])
				for (int k = Math.max(0, i - hold); k <= Math.min(n - 1, i + hold); k++)
					if (!found[k])
						kept[k] = Math.max(kept[k], out[i]);
		out = kept;
		for (int i = 0; i < n; i++)
		{
			double[] q = lane.get(i);
			double dx = q[0] - near[i][0], dy = q[1] - near[i][1], dl = Math.hypot(dx, dy);
			far[i] = dl < 1e-9 ? q : new double[] { q[0] + dx / dl * out[i], q[1] + dy / dl * out[i] };
		}
		// the outline: the fast lane's inner edge along, back along the outer edge (out to the garages along the pits)
		double[][] ring = new double[2 * n + 1][];
		for (int i = 0; i < n; i++)
		{
			ring[i] = near[i];
			ring[2 * n - 1 - i] = far[i];
		}
		ring[2 * n] = ring[0];
		p.outline = ring;
		p.outlineMade = true;
		p.outlineCovers = (double) finds / stalls;
		p.outlineMadeFrom = String.format(Locale.US, "the pit lane's line, the fast lane %.1f m wide%s, %s",
			p.laneWidth, p.laneWidthMapped ? " (OpenStreetMap's width)" : " (OpenStreetMap doesn't say: the default)",
			byArea * 2 >= finds ? "and along the pits out to the area in front of the garages"
				: "with the pit buildings beside it along the pits (the fit takes the pit side out to their front)");
		p.lines.add(String.format(Locale.US, "Outline made (OpenStreetMap has none): %s, found along %.0f%% of the pits (%s).", p.outlineMadeFrom, 100.0 * finds / stalls,
			String.join(", ", used)));
	}

	/** @return how far along the ray from a to b it crosses the closed line, m, sorted */
	private static List<Double> crossings(double[] a, double[] b, double[][] line)
	{
		List<Double> ts = new ArrayList<Double>();
		double len = Math.hypot(b[0] - a[0], b[1] - a[1]);
		for (int i = 0; i + 1 < line.length; i++)
		{
			double[] q = line[i], e = line[i + 1];
			double den = (b[0] - a[0]) * (e[1] - q[1]) - (b[1] - a[1]) * (e[0] - q[0]);
			if (Math.abs(den) < 1e-12)
				continue;
			double t = ((q[0] - a[0]) * (e[1] - q[1]) - (q[1] - a[1]) * (e[0] - q[0])) / den;
			double u = ((q[0] - a[0]) * (b[1] - a[1]) - (q[1] - a[1]) * (b[0] - a[0])) / den;
			if (t >= 0 && t <= 1 && u >= 0 && u <= 1)
				ts.add(t * len);
		}
		Collections.sort(ts);
		return ts;
	}

	private static boolean contains(double[][] poly, double x, double y)
	{
		boolean in = false;
		for (int i = 0, j = poly.length - 1; i < poly.length; j = i++)
			if ((poly[i][1] > y) != (poly[j][1] > y) && x < (poly[j][0] - poly[i][0]) * (y - poly[i][1]) / (poly[j][1] - poly[i][1]) + poly[i][0])
				in = !in;
		return in;
	}

	/**
	 * The entry or exit, from the outline (only for one attached to the track as
	 * OpenStreetMap has it, not made up): where it starts to split from the track,
	 * and where it finishes merging with it. Of its points before the pits (along the
	 * track, from END_REACH before the entry as found) or after them (up to END_REACH
	 * past the exit as found), the ones on the track's surface: the nodes it shares
	 * with another road's surface (area:highway=raceway), else, when it shares none,
	 * the ones on the road (ON_TRACK); the first of them along the track, or the last.
	 * An outline that's the track's surface too (Proposal.outlineShared): its points on
	 * the pits' side on the road's edge (ON_TRACK), the nearest the pits: where its edge
	 * leaves the road's, and comes back to it. The edge it leaves or joins by can be a
	 * taper or a step. Sets
	 * Proposal.entryFromOutline or exitFromOutline, and the entry or exit to it, when
	 * there's one.
	 */
	private static void endFromOutline(Proposal p, boolean entry)
	{
		Way outline = p.outlineWay;
		if (outline == null || p.centre == null || Double.isNaN(p.start) || Double.isNaN(p.end) || Double.isNaN(entry ? p.entry : p.exit))
			return;
		// the nodes of the track's surface: the other roads' surfaces the track runs
		// through (some of its center line inside them)
		java.util.Set<Long> surface = new java.util.HashSet<Long>();
		if (outline.nodes != null && !p.outlineShared)
			for (Way w : p.outlineCandidates)
				if (w != outline && w.id != outline.id && w.nodes != null && "raceway".equals(w.tag("area:highway")) && holdsTrack(w, p.centre))
					for (long n : w.nodes)
						surface.add(n);
		boolean shares = false;
		if (outline.nodes != null)
			for (long n : outline.nodes)
				shares |= surface.contains(n);
		double lap = p.centre.lap;
		// the stretch looked in, along the track, from the pits outwards: back from their
		// start (entry), on from their end (exit)
		double reach = entry ? unwrap(p.start, p.entry, lap) - p.entry + END_REACH : unwrap(p.exit, p.end, lap) - p.end + END_REACH;
		double best = Double.NaN, bestAlong = Double.NaN;
		long bestNode = 0;
		for (int i = 0; i < outline.xy.length; i++)
		{
			Beside b = p.centre.beside(outline.xy[i][0], outline.xy[i][1]);
			if (b == null)
				continue;
			// how far out from the pits, along the track
			double out = entry ? unwrap(p.start, b.along, lap) - b.along : unwrap(b.along, p.end, lap) - p.end;
			if (out <= 0 || out > reach)
				continue;
			boolean merged;
			if (p.outlineShared)
				merged = ("right".equals(p.side) ? b.right > 0 : b.right < 0) && b.outside() <= ON_TRACK;
			else
				merged = shares ? surface.contains(outline.nodes[i]) : b.outside() <= ON_TRACK;
			if (merged && (Double.isNaN(best) || (p.outlineShared ? out < best : out > best)))
			{
				best = out;
				bestAlong = b.along;
				bestNode = outline.nodes != null ? outline.nodes[i] : 0;
			}
		}
		String what = entry ? "Entry" : "Exit";
		if (Double.isNaN(best))
		{
			p.lines.add(what + " from the outline: none. The outline doesn't meet the track " + (entry ? "before" : "after") + " the pits"
				+ (p.outlineShared ? " (no point of its edge on the road's edge on the pits' side there)."
					: shares ? " (it shares no node with the track's surface there)." : " (no point of it on the road there)."));
			return;
		}
		if (entry)
		{
			p.entryFromOutline = true;
			p.entry = bestAlong;
			p.entryNode = bestNode;
		}
		else
		{
			p.exitFromOutline = true;
			p.exit = bestAlong;
			p.exitNode = bestNode;
		}
		p.lines.add(what + " from the outline: where it " + (entry ? "starts to split from" : "finishes merging with") + " the track, " + p.centre.where(bestAlong)
			+ (p.outlineShared ? (bestNode != 0 ? ", at node " + bestNode : "") + ", where its edge " + (entry ? "leaves" : "comes back to") + " the road's edge on the pits' side."
				: shares ? ", at node " + bestNode + ", the " + (entry ? "first" : "last") + " it shares with the track's surface." : ", its " + (entry ? "first" : "last")
				+ " point on the road."));
	}

	/** @return whether a closed way holds some of the track's center line (looked at every 5 m round the lap) */
	private static boolean holdsTrack(Way w, Centre centre)
	{
		if (w.xy.length < 4 || !same(w.xy[0], w.xy[w.xy.length - 1]))
			return false;
		java.awt.geom.Path2D.Double shape = new java.awt.geom.Path2D.Double();
		shape.moveTo(w.xy[0][0], w.xy[0][1]);
		for (int i = 1; i < w.xy.length; i++)
			shape.lineTo(w.xy[i][0], w.xy[i][1]);
		shape.closePath();
		java.awt.geom.Rectangle2D box = shape.getBounds2D();
		for (double a = 0; a < centre.lap; a += 5)
		{
			double[] q = centre.point(a, 0);
			if (q != null && box.contains(q[0], q[1]) && shape.contains(q[0], q[1]))
				return true;
		}
		return false;
	}

	private static boolean isPitArea(Way w)
	{
		String raceway = w.tag("raceway"), motorsport = w.tag("motorsport");
		return raceway != null && raceway.matches("pit_?lane|pits?") || motorsport != null && motorsport.matches("pit_?lane|pits?");
	}

	/** @return the track's raceways' nodes (not the pit ways'), each with a way it's on */
	private static Map<Long, Way> trackNodes(List<Way> raceways, List<Way> pitWays)
	{
		Map<Long, Way> track = new java.util.HashMap<Long, Way>();
		for (Way w : raceways)
			if (!pitWays.contains(w) && w.nodes != null)
				for (long n : w.nodes)
					track.putIfAbsent(n, w);
		return track;
	}

	private static boolean isPitLane(Way w)
	{
		if (!"raceway".equals(w.tag("highway")) && w.tag("service") == null)
			return false;
		String service = w.tag("service"), raceway = w.tag("raceway");
		if ("pit_lane".equals(service) || "pit_lane".equals(raceway) || "pitlane".equals(raceway) || "yes".equals(w.tag("pit_lane")))
			return true;
		// one the circuit's relation lists as its pit lane
		if (w.circuitPitLane != null)
			return true;
		return w.named(PIT_NAMES);
	}

	/** @return the ways joined where one ends and another starts, each the way its oneway tag says */
	private static List<List<Way>> chains(List<Way> ways)
	{
		List<Way> left = new ArrayList<Way>();
		for (Way w : ways)
		{
			if ("-1".equals(w.tag("oneway")))
			{
				double[][] r = w.xy.clone();
				Collections.reverse(java.util.Arrays.asList(r));
				w.xy = r;
				if (w.nodes != null)
				{
					long[] n = new long[w.nodes.length];
					for (int i = 0; i < n.length; i++)
						n[i] = w.nodes[n.length - 1 - i];
					w.nodes = n;
				}
			}
			left.add(w);
		}
		List<List<Way>> chains = new ArrayList<List<Way>>();
		while (!left.isEmpty())
		{
			List<Way> chain = new ArrayList<Way>();
			chain.add(left.remove(0));
			boolean grew = true;
			while (grew)
			{
				grew = false;
				for (int i = 0; i < left.size(); i++)
				{
					Way w = left.get(i);
					double[] head = chain.get(0).xy[0], tail = chain.get(chain.size() - 1).xy[chain.get(chain.size() - 1).xy.length - 1];
					if (same(w.xy[0], tail))
					{
						chain.add(left.remove(i));
						grew = true;
						break;
					}
					if (same(w.xy[w.xy.length - 1], head))
					{
						chain.add(0, left.remove(i));
						grew = true;
						break;
					}
				}
			}
			chains.add(chain);
		}
		return chains;
	}

	private static boolean same(double[] a, double[] b)
	{
		return Math.hypot(a[0] - b[0], a[1] - b[1]) < 0.5;
	}

	private static double[][] points(List<Way> chain)
	{
		List<double[]> all = new ArrayList<double[]>();
		for (Way w : chain)
			for (double[] q : w.xy)
				if (all.isEmpty() || !same(all.get(all.size() - 1), q))
					all.add(q);
		return all.toArray(new double[0][]);
	}

	private static String names(List<Way> chain)
	{
		List<String> names = new ArrayList<String>();
		for (Way w : chain)
		{
			String n = w.name() != null ? "\"" + w.name() + "\"" : "way " + w.id;
			if (w.circuitPitLane != null && w.name() == null)
				n += " (the pit lane of " + w.circuitPitLane + ")";
			if (!names.contains(n))
				names.add(n);
		}
		return String.join(", ", names);
	}

	private static double length(double[][] line)
	{
		double l = 0;
		for (int i = 1; i < line.length; i++)
			l += Math.hypot(line[i][0] - line[i - 1][0], line[i][1] - line[i - 1][1]);
		return l;
	}

	private static double[][] resample(double[][] line, double step)
	{
		List<double[]> out = new ArrayList<double[]>();
		if (line.length == 0)
			return new double[0][];
		out.add(line[0]);
		double carry = 0;
		for (int i = 1; i < line.length; i++)
		{
			double[] a = line[i - 1], b = line[i];
			double l = Math.hypot(b[0] - a[0], b[1] - a[1]);
			double t = step - carry;
			while (t <= l)
			{
				out.add(new double[] { a[0] + (b[0] - a[0]) * t / l, a[1] + (b[1] - a[1]) * t / l });
				t += step;
			}
			carry = l - (t - step);
		}
		double[] last = line[line.length - 1];
		if (!same(out.get(out.size() - 1), last))
			out.add(last);
		return out.toArray(new double[0][]);
	}

	/** @return how far a point is from a line */
	private static double nearLine(double[] p, double[][] line)
	{
		double best = Double.POSITIVE_INFINITY;
		for (int i = 1; i < line.length; i++)
		{
			double[] a = line[i - 1], b = line[i];
			double ex = b[0] - a[0], ey = b[1] - a[1], l2 = ex * ex + ey * ey;
			double u = l2 > 0 ? Math.max(0, Math.min(1, ((p[0] - a[0]) * ex + (p[1] - a[1]) * ey) / l2)) : 0;
			best = Math.min(best, Math.hypot(p[0] - a[0] - ex * u, p[1] - a[1] - ey * u));
		}
		return best;
	}

	/** @return along, as the first place at or after from round the lap */
	private static double unwrap(double along, double from, double lap)
	{
		double d = ((along - from) % lap + lap) % lap;
		return from + d;
	}

	private static double median(List<Double> values)
	{
		List<Double> v = new ArrayList<Double>(values);
		Collections.sort(v);
		return v.get(v.size() / 2);
	}

	private static double number(String s)
	{
		if (s == null)
			return Double.NaN;
		try
		{
			return Double.parseDouble(s.trim().replaceAll("\\s*m$", ""));
		}
		catch (NumberFormatException e)
		{
			return Double.NaN;
		}
	}

	/** @return a maxspeed tag in km/h ("80", "50 mph"), NaN when it isn't one */
	private static double speed(String s)
	{
		if (s == null)
			return Double.NaN;
		s = s.trim().toLowerCase(Locale.ROOT);
		boolean mph = s.endsWith("mph");
		double v = number(s.replace("mph", "").replace("km/h", "").trim());
		return mph ? v * 1.609344 : v;
	}

	/** @return the ways in an Overpass answer with their points (out geom), in the track's frame */
	private static List<Way> ways(String json, Imagery.Frame frame) throws IOException
	{
		List<Way> ways = new ArrayList<Way>();
		for (Object e : Json.array(Json.parse(json), "elements"))
		{
			if (!"way".equals(Json.string(e, "type")))
				continue;
			List<Object> geometry = Json.array(e, "geometry");
			Map<String, Object> tags = Json.object(e, "tags");
			if (geometry.size() < 2 || tags == null)
				continue;
			Way w = new Way();
			w.id = (long) Json.number(e, "id");
			w.tags = tags;
			w.xy = new double[geometry.size()][];
			for (int i = 0; i < geometry.size(); i++)
				w.xy[i] = frame.xy(Json.number(geometry.get(i), "lat"), Json.number(geometry.get(i), "lon"));
			List<Object> nodes = Json.array(e, "nodes");
			if (nodes != null && nodes.size() == geometry.size())
			{
				w.nodes = new long[nodes.size()];
				for (int i = 0; i < nodes.size(); i++)
					w.nodes[i] = ((Number) nodes.get(i)).longValue();
			}
			ways.add(w);
		}
		// the circuit's relation (type=circuit): the ways it lists as its pit lane
		Map<Long, Way> byId = new java.util.HashMap<Long, Way>();
		for (Way w : ways)
			byId.put(w.id, w);
		for (Object e : Json.array(Json.parse(json), "elements"))
		{
			Map<String, Object> tags = Json.object(e, "tags");
			if (!"relation".equals(Json.string(e, "type")) || tags == null || !"circuit".equals(Json.string(tags, "type")))
				continue;
			String name = Json.string(tags, "name:en") != null ? Json.string(tags, "name:en") : Json.string(tags, "name");
			String circuit = "relation " + (long) Json.number(e, "id") + (name != null ? " \"" + name + "\"" : "");
			List<Object> members = Json.array(e, "members");
			if (members == null)
				continue;
			for (Object m : members)
			{
				String role = Json.string(m, "role");
				Way w = "way".equals(Json.string(m, "type")) ? byId.get((long) Json.number(m, "ref")) : null;
				if (w != null && role != null && role.matches(CIRCUIT_PIT_ROLES) && w.circuitPitLane == null)
					w.circuitPitLane = circuit;
			}
		}
		return ways;
	}

	/** the roles of a circuit relation's members that are its pit lane */
	private static final String	CIRCUIT_PIT_ROLES	= "pit_?lane|pits?";
}
