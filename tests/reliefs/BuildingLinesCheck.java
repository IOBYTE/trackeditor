package utils;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Vector;

import utils.ac3d.Ac3d;
import utils.ac3d.Ac3dObject;
import utils.check.LoadedTrack;
import utils.check.TrackLoader;
import utils.circuit.BuildingReliefs;
import utils.circuit.GameTrack;
import utils.circuit.ObjShapeRelief;
import utils.circuit.Reliefs;

/**
 * Checks that the building lines the track has come too near since they were made
 * (BuildingReliefs.tooNear, left out when the track is saved) are found: on the
 * test oval, a line across a side's outer edge and one just inside the clearance,
 * but not one well clear; and given a track whose relief file has building lines,
 * every one the track checker says crosses the terrain's edge (trackgen's "EasyMesh
 * cannot recover the boundary side").
 *
 * Run it with the editor's classes: BuildingLinesCheck path/to/oval.xml [path/to/track.xml]
 */
public class BuildingLinesCheck
{
	private static int	failed;

	public static void main(String[] args) throws Exception
	{
		LoadedTrack oval = load(new File(args[0]));
		GameTrack track = GameTrack.build(oval);
		float[] o = track.gameOrigin();
		// front's right side's outer edge: y = -9.5 here, x from 0 to 100
		List<ObjShapeRelief> lines = new ArrayList<ObjShapeRelief>();
		lines.add(square("osm-building-way-1", 40, -9.5, o));
		lines.add(square("osm-building-way-2", 60, -9.5 - BuildingReliefs.CLEAR - 0.5, o));
		lines.add(square("osm-building-way-3", 80, -9.5 - BuildingReliefs.CLEAR - 6, o));
		List<String> near = names(BuildingReliefs.tooNear(lines, track));
		check(near.contains("osm-building-way-1"), "a line across a side's outer edge: too near", near.toString());
		check(near.contains("osm-building-way-2"), "a line inside the clearance: too near", near.toString());
		check(!near.contains("osm-building-way-3"), "a line well clear: kept", near.toString());

		if (args.length > 1)
		{
			File file = new File(args[1]);
			LoadedTrack loaded = load(file);
			String reliefFile = loaded.getTrackData().getGraphic().getTerrainGeneration().getReliefFile();
			List<ObjShapeRelief> buildings = buildingLines(new File(file.getParentFile(), reliefFile));
			List<String> tooNear = names(BuildingReliefs.tooNear(buildings, GameTrack.build(loaded)));
			// the checker's crossings
			List<String> crossing = new ArrayList<String>();
			for (utils.check.CheckMessage message : new utils.check.TrackChecker(loaded).check())
			{
				String line = message.getText();
				if (line.contains("crosses the terrain's"))
				{
					int a = line.indexOf('"'), b = line.indexOf('"', a + 1);
					if (a >= 0 && b > a)
						crossing.add(line.substring(a + 1, b));
				}
			}
			System.out.println(String.format(Locale.US, "%s: %d building lines, %d too near the track, %d crossing its edge: %s", file.getName(), buildings.size(),
				tooNear.size(), crossing.size(), crossing));
			check(tooNear.containsAll(crossing), "every building line crossing the terrain's edge is too near", "missing: " + minus(crossing, tooNear));
		}
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** a 4 m square line round a building, its middle at x, y (the editor's frame), in the game's frame as AC3D has it */
	private static ObjShapeRelief square(String name, double x, double y, float[] o)
	{
		double[][] corners = { { x - 2, y - 2 }, { x + 2, y - 2 }, { x + 2, y + 2 }, { x - 2, y + 2 }, { x - 2, y - 1.5 } };
		Vector<double[]> vertices = new Vector<double[]>();
		for (double[] c : corners)
			vertices.add(new double[] { c[0] - o[0], 0, -(c[1] - o[1]) });
		return new ObjShapeRelief(name, ObjShapeRelief.ReliefType.Exterior, ObjShapeRelief.LineType.Open, vertices);
	}

	private static List<ObjShapeRelief> buildingLines(File file) throws Exception
	{
		Ac3d ac = new Ac3d();
		ac.read(file);
		List<ObjShapeRelief> lines = new ArrayList<ObjShapeRelief>();
		for (Ac3dObject kid : ac.getRoot().getKids())
			if (kid.getName() != null && kid.getName().startsWith(Reliefs.BUILDING_PREFIX))
				lines.add(new ObjShapeRelief(kid.getName(), "interior".equals(kid.getData()) ? ObjShapeRelief.ReliefType.Interior
					: ObjShapeRelief.ReliefType.Exterior, ObjShapeRelief.LineType.Open, new Vector<double[]>(kid.getVertices())));
		return lines;
	}

	private static List<String> names(List<ObjShapeRelief> lines)
	{
		List<String> names = new ArrayList<String>();
		for (ObjShapeRelief line : lines)
			names.add(line.getReliefName());
		return names;
	}

	private static List<String> minus(List<String> a, List<String> b)
	{
		List<String> left = new ArrayList<String>(a);
		left.removeAll(b);
		return left;
	}

	private static LoadedTrack load(File file) throws Exception
	{
		LoadedTrack settings = new LoadedTrack(GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		return TrackLoader.load(file, settings, (title, message, error) -> {});
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
