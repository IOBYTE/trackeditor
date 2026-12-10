package gui.view3d;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import gui.OsmFeaturesDialog;
import gui.EditorFrame;
import utils.Properties;
import utils.SourceFolder;
import utils.circuit.GameTrack;
import utils.circuit.Georeference;
import utils.geo.Imagery;
import utils.geo.Trees;

/**
 * OpenStreetMap's trees for the 3D view: the single trees, rows of trees and woods
 * (filled with trees, see Forests) in the barrier import's download (its Trees option), within the terrain
 * border, standing on the elevation map's ground (or the nearest road's). Each is a
 * six-sided trunk and a crown: a cone for a conifer, a rounded ball for the others,
 * as tall and wide as OpenStreetMap says (see Trees.Placed); a wood's trees are
 * plainer (fewer sides), as there are many. All of them are in a few strips
 * (trunks, broadleaved crowns, conifer crowns), so there can be many: MOST, the
 * single trees and rows first.
 */
final class Trees3D
{
	/** the trees' strips, how many there are, and a note on them */
	static final class Result
	{
		final List<TrackScene.Strip>	strips;
		final int						count;
		final String					note;

		Result(List<TrackScene.Strip> strips, int count, String note)
		{
			this.strips = java.util.Collections.unmodifiableList(strips);
			this.count = count;
			this.note = note;
		}
	}

	/** the most trees drawn: past it, the 3D view would slow down */
	static final int				MOST		= 30000;

	private static final float[]	TRUNK		= { 0.42f, 0.32f, 0.22f };
	private static final float[]	BROADLEAF	= { 0.36f, 0.56f, 0.27f };
	private static final float[]	CONIFER		= { 0.2f, 0.4f, 0.26f };

	/** the sides round a trunk and round a crown: a single tree's, and a wood's tree's */
	private static final int		TRUNK_SIDES	= 6, CROWN_SIDES = 8, WOOD_TRUNK_SIDES = 4, WOOD_CROWN_SIDES = 6;
	/** how far up a broadleaved tree its crown starts, and a conifer's, of its height */
	private static final double		BROAD_BASE	= 0.35, CONIFER_BASE = 0.15;

	private static String			cachedKey;
	private static Result			cached;

	private Trees3D()
	{
	}

	/** @return the open track's trees, or none and why */
	static synchronized Result build(EditorFrame editorFrame, GameTrack track)
	{
		String path = Properties.getInstance().getPath();
		File file = SourceFolder.file(path, OsmFeaturesDialog.SAVED);
		Georeference geo = editorFrame.getTrackData() == null ? null : editorFrame.getTrackData().getGeoreference();
		if (geo == null)
			return none("no georeference, so no trees");
		if (file == null || !file.isFile())
			return none("no trees downloaded (File > Import > Features from OpenStreetMap, with Trees)");
		java.awt.geom.Rectangle2D.Double border = editorFrame.getCircuitView() == null ? null : editorFrame.getCircuitView().terrainBorder();
		double spacing = Properties.getInstance().forestSpacingOrDefault();
		String key = border + "|" + file.getAbsolutePath() + "|" + file.lastModified() + "|" + geo.getLatitude() + "," + geo.getLongitude() + ","
			+ geo.getHeading() + "|" + spacing + "|" + Buildings3D.groundKey(editorFrame, track);
		if (key.equals(cachedKey))
			return cached;
		Result result;
		try
		{
			String json = new String(Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
			Imagery.Frame frame = new Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
			List<Trees.Placed> trees = Trees.place(Trees.parseTrees(json), Trees.parseRows(json), frame);
			if (border != null)
				trees.removeIf(t -> !border.contains(t.x, t.y));
			// and the woods' trees, as many as there's room for
			double[] within = border == null ? null : new double[] { border.x, border.y, border.x + border.width, border.y + border.height };
			trees.addAll(utils.circuit.Forests.fill(editorFrame, json, Trees.areas(Trees.parseWoods(json), frame), frame, within, spacing,
				MOST - trees.size()));
			String[] from = new String[1];
			Buildings3D.Ground ground = Buildings3D.ground(editorFrame, track, from);
			result = make(trees, ground, from[0] + (border != null ? ", within the terrain border" : ""));
		}
		catch (Exception e)
		{
			result = none("the trees couldn't be read: " + e.getMessage());
		}
		cachedKey = key;
		cached = result;
		return result;
	}

	private static Result none(String why)
	{
		return new Result(new ArrayList<TrackScene.Strip>(), 0, why);
	}

	/** @return the trees' strips, standing on the ground */
	static Result make(List<Trees.Placed> trees, Buildings3D.Ground ground, String groundFrom)
	{
		TrackScene.Strip trunks = strip("trees-trunks", TRUNK), broad = strip("trees-broadleaved", BROADLEAF), needles = strip("trees-conifers", CONIFER);
		Ints trunkTriangles = new Ints(), broadTriangles = new Ints(), needleTriangles = new Ints();
		int count = 0;
		for (Trees.Placed t : trees)
		{
			if (count == MOST)
				break;
			double z = ground.at(t.x, t.y), r = t.crown / 2;
			double base = z + t.height * (t.conifer ? CONIFER_BASE : BROAD_BASE);
			int trunkSides = t.wood != null ? WOOD_TRUNK_SIDES : TRUNK_SIDES, crownSides = t.wood != null ? WOOD_CROWN_SIDES : CROWN_SIDES;
			// the trunk up into the crown, so there's no gap where they meet
			addPrism(trunks, trunkTriangles, t.x, t.y, z, base + (t.height * (1 - (t.conifer ? CONIFER_BASE : BROAD_BASE))) * 0.3, t.trunk / 2,
				trunkSides);
			if (t.conifer)
				addCone(needles, needleTriangles, t.x, t.y, base, z + t.height, r, crownSides);
			else
				addBall(broad, broadTriangles, t.x, t.y, (base + z + t.height) / 2, r, (z + t.height - base) / 2, crownSides, t.wood != null ? 2 : 3);
			count++;
		}
		trunks.setTriangles(trunkTriangles.toArray());
		broad.setTriangles(broadTriangles.toArray());
		needles.setTriangles(needleTriangles.toArray());
		List<TrackScene.Strip> strips = new ArrayList<TrackScene.Strip>();
		for (TrackScene.Strip s : new TrackScene.Strip[] { trunks, broad, needles })
			if (s.size() >= 3)
				strips.add(s);
		int woods = 0;
		for (int i = 0; i < count; i++)
			if (trees.get(i).wood != null)
				woods++;
		String note = String.format(Locale.US, "%,d tree%s%s%s (%s)", count, count == 1 ? "" : "s",
			woods > 0 ? String.format(Locale.US, ", %,d in woods", woods) : "", count >= MOST ? ", the most shown" : "", groundFrom);
		return new Result(strips, count, note);
	}

	private static TrackScene.Strip strip(String name, float[] color)
	{
		TrackScene.Strip strip = new TrackScene.Strip();
		strip.name = name;
		strip.part = TrackScene.Part.TREE;
		strip.texture = "";
		strip.color = color;
		return strip;
	}

	/** a trunk: a prism round x, y from bottom to top, its corners r out */
	private static void addPrism(TrackScene.Strip s, Ints tri, double x, double y, double bottom, double top, double r, final int TRUNK_SIDES)
	{
		int at = s.size();
		for (int k = 0; k < TRUNK_SIDES; k++)
		{
			double a = 2 * Math.PI * k / TRUNK_SIDES;
			s.add(0, 0, (float) (x + r * Math.cos(a)), (float) (y + r * Math.sin(a)), (float) bottom);
			s.add(0, 1, (float) (x + r * Math.cos(a)), (float) (y + r * Math.sin(a)), (float) top);
		}
		for (int k = 0; k < TRUNK_SIDES; k++)
		{
			int b0 = at + 2 * k, t0 = b0 + 1, b1 = at + 2 * ((k + 1) % TRUNK_SIDES), t1 = b1 + 1;
			// counterclockwise seen from outside: the face looks out
			tri.add(b0, b1, t1);
			tri.add(b0, t1, t0);
		}
	}

	/** a conifer's crown: a cone round x, y from bottom (its base, closed) to its tip at top, r wide at the base */
	private static void addCone(TrackScene.Strip s, Ints tri, double x, double y, double bottom, double top, double r, final int CROWN_SIDES)
	{
		int at = s.size();
		for (int k = 0; k < CROWN_SIDES; k++)
		{
			double a = 2 * Math.PI * k / CROWN_SIDES;
			s.add(0, 0, (float) (x + r * Math.cos(a)), (float) (y + r * Math.sin(a)), (float) bottom);
		}
		int tip = s.size();
		s.add(0.5f, 1, (float) x, (float) y, (float) top);
		int under = s.size();
		s.add(0.5f, 0, (float) x, (float) y, (float) bottom);
		for (int k = 0; k < CROWN_SIDES; k++)
		{
			int p = at + k, q = at + (k + 1) % CROWN_SIDES;
			tri.add(p, q, tip);
			tri.add(q, p, under);
		}
	}

	/** a broadleaved tree's crown: a ball round x, y, z, r wide and h high (each half), rings round it between its poles */
	private static void addBall(TrackScene.Strip s, Ints tri, double x, double y, double z, double r, double h, final int CROWN_SIDES, final int rings)
	{
		int top = s.size();
		s.add(0.5f, 1, (float) x, (float) y, (float) (z + h));
		int first = s.size();
		for (int i = 1; i <= rings; i++)
		{
			double polar = Math.PI * i / (rings + 1);
			double rr = r * Math.sin(polar), zz = z + h * Math.cos(polar);
			for (int k = 0; k < CROWN_SIDES; k++)
			{
				// each ring turned half a side from the one above, for a rounder look
				double a = 2 * Math.PI * (k + (i % 2) * 0.5) / CROWN_SIDES;
				s.add(0, 0, (float) (x + rr * Math.cos(a)), (float) (y + rr * Math.sin(a)), (float) zz);
			}
		}
		int bottom = s.size();
		s.add(0.5f, 0, (float) x, (float) y, (float) (z - h));
		for (int k = 0; k < CROWN_SIDES; k++)
		{
			int k1 = (k + 1) % CROWN_SIDES;
			tri.add(top, first + k, first + k1);
			int last = first + (rings - 1) * CROWN_SIDES;
			tri.add(bottom, last + k1, last + k);
		}
		for (int i = 0; i + 1 < rings; i++)
		{
			int upper = first + i * CROWN_SIDES, lower = upper + CROWN_SIDES;
			// rings 1 and 3 are turned half a side on (see above): under an even ring, the
			// lower ring's points are half a side ahead of the upper's, under an odd one behind
			boolean ahead = (i + 1) % 2 == 0;
			for (int k = 0; k < CROWN_SIDES; k++)
			{
				int k1 = (k + 1) % CROWN_SIDES;
				if (ahead)
				{
					// lower k sits between upper k and k + 1
					tri.add(upper + k, lower + k, upper + k1);
					tri.add(upper + k1, lower + k, lower + k1);
				}
				else
				{
					// lower k sits between upper k - 1 and k
					tri.add(upper + k, lower + k, lower + k1);
					tri.add(upper + k, lower + k1, upper + k1);
				}
			}
		}
	}

	/** a growing list of ints */
	private static final class Ints
	{
		private int[]	a	= new int[1024];
		private int		n;

		void add(int i, int j, int k)
		{
			if (n + 3 > a.length)
				a = java.util.Arrays.copyOf(a, a.length * 2);
			a[n++] = i;
			a[n++] = j;
			a[n++] = k;
		}

		int[] toArray()
		{
			return java.util.Arrays.copyOf(a, n);
		}
	}
}
