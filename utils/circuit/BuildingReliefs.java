package utils.circuit;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Vector;

import utils.geo.BuildingPads;
import utils.geo.ElevationMap;

/**
 * Relief lines along buildings' outlines, so trackgen's terrain meets their walls:
 * trackgen puts a terrain point at each of a relief line's points and keeps the
 * line's sides as triangles' edges, and gives each point the elevation map's height
 * there (a relief point's own height is only used without an elevation map), which
 * is the building's base, as the map is flat under it (see BuildingPads).
 *
 * Each line is open: trackgen (EasyMesh) drops the triangles made only of a closed
 * line's points that turn the wrong way, which would leave a hole in a concave
 * building's corner (or under a building drawn clockwise); an open line's are kept.
 * It goes all the way round the outline and along its last side to CLOSING_GAP short
 * of where it started, so the terrain meets the building on every side: a line
 * without its last side lets the terrain cut across there, away from the building's
 * base. (Ending where it started doesn't do: a point repeated there stops EasyMesh,
 * and a line back to its first point is a closed line.) It's an interior relief inside
 * the track's lap and an exterior one outside it, as trackgen builds the terrain
 * inside the lap and outside it apart.
 *
 * A building too near the track (its road, borders, sides or barriers), the
 * terrain's edge or another building's line gets none: lines that cross the
 * track's edges or each other stop trackgen ("cannot recover the boundary side").
 * Its ground is still flat in the map.
 */
public final class BuildingReliefs
{
	/** how far a line keeps from the track, m */
	public static final double	CLEAR			= 2;
	/** how far a line keeps from the terrain's edge, m */
	public static final double	EDGE			= 2;
	/** how far a line keeps from another building's line, m */
	public static final double	APART			= 1;
	/** the shortest side a line has, m: shorter ones are joined to the next */
	public static final double	SHORTEST_SIDE	= 0.5;
	/** how far short of its first point a line ends, along the outline's last side, m */
	static final double			CLOSING_GAP		= SHORTEST_SIDE;
	/** how far apart a line is checked, m */
	static final double			STEP			= 0.5;

	/** The lines, and the buildings that got none and why. */
	public static final class Result
	{
		public final List<ObjShapeRelief>	lines		= new ArrayList<ObjShapeRelief>();
		/** buildings with a line, and without one: too near the track, the terrain's edge or another building, too small */
		public int							buildings, nearTrack, nearEdge, crowded, small;
	}

	private BuildingReliefs()
	{
	}

	/**
	 * @param pads the buildings, with their bases (BuildingPads.flatten)
	 * @param track the track as the game builds it
	 * @param area the elevation map's area, the terrain's (editor m)
	 * @return a line along each building's outline that can have one, the larger buildings first
	 */
	public static Result make(List<BuildingPads.Pad> pads, GameTrack track, ElevationMap.Area area)
	{
		Result result = new Result();
		if (pads == null || track == null)
			return result;
		java.util.function.BiPredicate<Double, Double> nearTrack = utils.geo.Trees.keepOut(trackAreas(track), CLEAR);
		double[][] lap = lap(track);
		float[] origin = track.gameOrigin();
		Index taken = new Index(APART);

		List<BuildingPads.Pad> order = new ArrayList<BuildingPads.Pad>(pads);
		order.sort((p, q) -> Double.compare(q.area(), p.area()));
		for (BuildingPads.Pad pad : order)
		{
			if (Double.isNaN(pad.gameBase))
				continue;
			List<double[][]> rings = new ArrayList<double[][]>();
			for (double[][] ring : pad.rings)
			{
				double[][] simple = simplify(ring);
				if (simple.length >= 3)
					rings.add(simple);
			}
			if (rings.isEmpty())
			{
				result.small++;
				continue;
			}
			String why = null;
			for (double[][] ring : rings)
				for (int i = 0; i < ring.length && why == null; i++)
				{
					double[] a = ring[i], b = ring[(i + 1) % ring.length];
					int n = Math.max(1, (int) Math.ceil(Math.hypot(b[0] - a[0], b[1] - a[1]) / STEP));
					for (int k = 0; k < n && why == null; k++)
					{
						double x = a[0] + (b[0] - a[0]) * k / n, y = a[1] + (b[1] - a[1]) * k / n;
						if (x < area.left + EDGE || x > area.right - EDGE || y < area.bottom + EDGE || y > area.top - EDGE)
							why = "edge";
						else if (nearTrack.test(x, y))
							why = "track";
						else if (taken.near(x, y))
							why = "crowded";
					}
				}
			if ("edge".equals(why))
				result.nearEdge++;
			else if ("track".equals(why))
				result.nearTrack++;
			else if ("crowded".equals(why))
				result.crowded++;
			if (why != null)
				continue;

			boolean interior = lap != null && BuildingPads.inside(lap, rings.get(0)[0][0], rings.get(0)[0][1]);
			for (int r = 0; r < rings.size(); r++)
			{
				double[][] ring = rings.get(r);
				taken.add(ring);
				Vector<double[]> vertices = new Vector<double[]>();
				// the game's frame, as AC3D has it: x, the height, and -y
				for (double[] p : line(ring))
					vertices.add(new double[] { p[0] - origin[0], pad.gameBase, -(p[1] - origin[1]) });
				String name = Reliefs.BUILDING_PREFIX + pad.id + (rings.size() > 1 ? "-" + (r + 1) : "");
				result.lines.add(new ObjShapeRelief(name, interior ? ObjShapeRelief.ReliefType.Interior : ObjShapeRelief.ReliefType.Exterior,
					ObjShapeRelief.LineType.Open, vertices));
			}
			result.buildings++;
		}
		return result;
	}

	/**
	 * @return the open line along the ring: its points, and one on its last side
	 *         CLOSING_GAP short of the first (none on a last side too short for it)
	 */
	static double[][] line(double[][] ring)
	{
		double[] last = ring[ring.length - 1], first = ring[0];
		double length = Math.hypot(first[0] - last[0], first[1] - last[1]);
		if (length <= 2 * CLOSING_GAP)
			return ring;
		double[][] line = java.util.Arrays.copyOf(ring, ring.length + 1);
		double t = (length - CLOSING_GAP) / length;
		line[ring.length] = new double[] { last[0] + (first[0] - last[0]) * t, last[1] + (first[1] - last[1]) * t };
		return line;
	}

	/** @return a ring without sides shorter than SHORTEST_SIDE (a point that near the last kept one is left out) */
	static double[][] simplify(double[][] ring)
	{
		List<double[]> kept = new ArrayList<double[]>();
		for (double[] p : ring)
			if (kept.isEmpty() || Math.hypot(p[0] - kept.get(kept.size() - 1)[0], p[1] - kept.get(kept.size() - 1)[1]) >= SHORTEST_SIDE)
				kept.add(p);
		while (kept.size() > 1 && Math.hypot(kept.get(0)[0] - kept.get(kept.size() - 1)[0], kept.get(0)[1] - kept.get(kept.size() - 1)[1]) < SHORTEST_SIDE)
			kept.remove(kept.size() - 1);
		return kept.toArray(new double[0][]);
	}

	/**
	 * The building lines too near the track as it is now (CLEAR, as make keeps them):
	 * the track changed after they were made (Import features widening a side to its
	 * barrier, say), and a line across a side stops trackgen ("cannot recover the
	 * boundary side"). Read where trackgen puts them: from the game's origin as the
	 * track has it now.
	 *
	 * @param lines building lines (Reliefs.getBuildingReliefs)
	 * @param track the track as the game builds it
	 * @return the lines too near it; none without a track
	 */
	public static List<ObjShapeRelief> tooNear(List<ObjShapeRelief> lines, GameTrack track)
	{
		List<ObjShapeRelief> near = new ArrayList<ObjShapeRelief>();
		if (lines == null || lines.isEmpty() || track == null || track.segs.isEmpty())
			return near;
		java.util.function.BiPredicate<Double, Double> nearTrack = utils.geo.Trees.keepOut(trackAreas(track), CLEAR);
		float[] origin = track.gameOrigin();
		for (ObjShapeRelief line : lines)
		{
			Vector<double[]> v = line.getVertices();
			boolean found = false;
			int sides = line.isClosed() ? v.size() : v.size() - 1;
			for (int i = 0; i < sides && !found; i++)
			{
				double[] a = v.get(i), b = v.get((i + 1) % v.size());
				// the editor's frame: AC3D's x and -z, from the game's origin
				double ax = a[0] + origin[0], ay = -a[2] + origin[1], bx = b[0] + origin[0], by = -b[2] + origin[1];
				int n = Math.max(1, (int) Math.ceil(Math.hypot(bx - ax, by - ay) / STEP));
				for (int k = 0; k <= n && !found; k++)
					found = nearTrack.test(ax + (bx - ax) * k / n, ay + (by - ay) * k / n);
			}
			if (found)
				near.add(line);
		}
		return near;
	}

	/** @return the track's parts as the game builds them, each step's road and each side's borders, sides and barriers */
	static List<double[][]> trackAreas(GameTrack track)
	{
		List<double[][]> areas = new ArrayList<double[][]>();
		for (GameTrack.Seg main : track.segs)
		{
			add(areas, main);
			for (int side = 0; side < 2; side++)
				for (GameTrack.Seg s = main.side(side); s != null; s = s.side(side))
					add(areas, s);
		}
		return areas;
	}

	private static void add(List<double[][]> areas, GameTrack.Seg seg)
	{
		int[] order = { GameTrack.TR_SL, GameTrack.TR_EL, GameTrack.TR_ER, GameTrack.TR_SR };
		double[][] ring = new double[4][];
		for (int k = 0; k < 4; k++)
		{
			float[] p = seg.vertex[order[k]];
			if (p == null || !Float.isFinite(p[0]) || !Float.isFinite(p[1]))
				return;
			ring[k] = new double[] { p[0], p[1] };
		}
		areas.add(ring);
	}

	/** @return the track's middle around the lap, a ring; null for none */
	static double[][] lap(GameTrack track)
	{
		List<double[]> points = new ArrayList<double[]>();
		for (GameTrack.Seg m : track.segs)
		{
			float[] l = m.vertex[GameTrack.TR_SL], r = m.vertex[GameTrack.TR_SR];
			if (l != null && r != null && Float.isFinite(l[0]) && Float.isFinite(r[0]))
				points.add(new double[] { (l[0] + r[0]) / 2.0, (l[1] + r[1]) / 2.0 });
		}
		return points.size() < 3 ? null : points.toArray(new double[0][]);
	}

	/** The lines already made, to keep the next ones apart from them. */
	static final class Index
	{
		final double						reach;
		final double						cell	= 25;
		final Map<Long, List<double[][]>>	grid	= new HashMap<Long, List<double[][]>>();

		Index(double reach)
		{
			this.reach = reach;
		}

		void add(double[][] ring)
		{
			double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
			for (double[] p : ring)
			{
				minX = Math.min(minX, p[0]);
				minY = Math.min(minY, p[1]);
				maxX = Math.max(maxX, p[0]);
				maxY = Math.max(maxY, p[1]);
			}
			for (long i = (long) Math.floor((minX - reach) / cell); i <= (long) Math.floor((maxX + reach) / cell); i++)
				for (long j = (long) Math.floor((minY - reach) / cell); j <= (long) Math.floor((maxY + reach) / cell); j++)
					grid.computeIfAbsent(i * 0x1000003L + j, k -> new ArrayList<double[][]>()).add(ring);
		}

		/** @return whether a point is on or inside a line already made, or within reach of one */
		boolean near(double x, double y)
		{
			List<double[][]> rings = grid.get((long) Math.floor(x / cell) * 0x1000003L + (long) Math.floor(y / cell));
			if (rings == null)
				return false;
			for (double[][] ring : rings)
			{
				if (BuildingPads.inside(ring, x, y))
					return true;
				for (int i = 0; i < ring.length; i++)
					if (BuildingPads.segmentDistance(ring[i], ring[(i + 1) % ring.length], x, y) < reach)
						return true;
			}
			return false;
		}
	}
}
