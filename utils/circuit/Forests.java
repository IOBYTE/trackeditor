package utils.circuit;

import java.util.ArrayList;
import java.util.List;

import utils.check.TrackContext;
import utils.geo.Barriers;
import utils.geo.Imagery;
import utils.geo.Trees;

/**
 * The trees in OpenStreetMap's woods around a track (see Trees.fillWoods), kept
 * off the track (its road, borders, sides and barriers, as the game builds them)
 * and off buildings: for the 2D and 3D views.
 */
public final class Forests
{
	/** how far from the track and buildings a wood's trees are kept, m */
	public static final double	MARGIN	= 2;

	private Forests()
	{
	}

	/**
	 * @param json the barrier import's download (osm_barriers.json)
	 * @param within the area to fill: min x, min y, max x, max y (the terrain's border), or null
	 * @param spacing how far apart the trees are, m
	 * @param most the most trees
	 * @return the woods' trees
	 */
	public static List<Trees.Placed> fill(TrackContext trackContext, String json, List<Trees.Area> areas, Imagery.Frame frame, double[] within,
		double spacing, int most)
	{
		if (areas.isEmpty() || most <= 0)
			return new ArrayList<Trees.Placed>();
		List<double[][]> out = trackAreas(trackContext);
		try
		{
			for (Barriers.Building building : Barriers.parseBuildings(json))
				for (int i = 0; i < building.outlines.size(); i++)
					if (!building.inner[i])
					{
						double[][] ring = building.outlines.get(i);
						double[][] xy = new double[ring.length][];
						for (int k = 0; k < ring.length; k++)
							xy[k] = frame.xy(ring[k][0], ring[k][1]);
						out.add(xy);
					}
		}
		catch (Exception e)
		{
			// none
		}
		return Trees.fillWoods(areas, within, spacing, Trees.keepOut(out, MARGIN), most);
	}

	/** @return the track's parts as the game builds them, each step's: its road, and each side's borders, sides and barriers */
	public static List<double[][]> trackAreas(TrackContext trackContext)
	{
		List<double[][]> areas = new ArrayList<double[][]>();
		GameTrack track;
		try
		{
			track = GameTrack.build(trackContext);
		}
		catch (RuntimeException e)
		{
			return areas;
		}
		if (track == null)
			return areas;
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
		float[][] v = seg.vertex;
		int[] order = { GameTrack.TR_SL, GameTrack.TR_EL, GameTrack.TR_ER, GameTrack.TR_SR };
		double[][] ring = new double[4][];
		for (int k = 0; k < 4; k++)
		{
			float[] p = v[order[k]];
			if (p == null || !Float.isFinite(p[0]) || !Float.isFinite(p[1]))
				return;
			ring[k] = new double[] { p[0], p[1] };
		}
		areas.add(ring);
	}
}
