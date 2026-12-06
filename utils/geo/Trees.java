package utils.geo;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * OpenStreetMap's trees: single trees (natural=tree, a point), rows of trees
 * (natural=tree_row, a line) and woods (natural=wood, landuse=forest, an area,
 * filled with trees: see fillWoods), as the barrier import downloads them with its
 * Trees option, and where each tree stands in the track's frame.
 */
public final class Trees
{
	/** a tree's height when OpenStreetMap doesn't give one, m (as OSM2World has it) */
	public static final double	DEFAULT_HEIGHT	= 10;
	/** how far apart the trees in a row are, m */
	public static final double	ROW_SPACING		= 8;
	/** how near a single tree a row's tree can be: nearer, it's that tree (mapped on the row too), m */
	private static final double	SAME_TREE		= 3;

	/** the genera with needles (conifers), for a tree with no leaf_type */
	private static final String	CONIFERS		= "pinus|picea|abies|larix|pseudotsuga|taxus|cedrus|juniperus|thuja|cupressus|chamaecyparis|sequoia"
		+ "|sequoiadendron|tsuga|metasequoia|taxodium|araucaria|cryptomeria|platycladus|calocedrus";

	private Trees()
	{
	}

	/** what OpenStreetMap says of a tree or a row of them */
	public static class Kind
	{
		/** its height, its crown's width and its trunk's girth (circumference), m; NaN when not given */
		public final double	height, crown, girth;
		/** leaf_type (broadleaved, needleleaved...), leaf_cycle, genus, species, or null */
		public final String	leafType, leafCycle, genus, species;

		Kind(Map<String, Object> tags)
		{
			height = length(Json.string(tags, "height"), 150);
			crown = length(Json.string(tags, "diameter_crown"), 60);
			girth = length(Json.string(tags, "circumference"), 40);
			leafType = lower(Json.string(tags, "leaf_type"));
			leafCycle = lower(Json.string(tags, "leaf_cycle"));
			String g = Json.string(tags, "genus"), s = Json.string(tags, "species");
			if (g == null && s != null && s.trim().contains(" "))
				g = s.trim().substring(0, s.trim().indexOf(' '));
			genus = g == null ? null : g.trim();
			species = s == null ? null : s.trim();
		}

		/** @return whether it has needles: leaf_type, else its genus */
		public boolean conifer()
		{
			if (leafType != null)
				return leafType.startsWith("needle");
			return genus != null && genus.toLowerCase(Locale.ROOT).matches(CONIFERS);
		}
	}

	/** a single tree: where it is (degrees) */
	public static final class Tree extends Kind
	{
		public final long	id;
		public final double	lat, lon;

		Tree(long id, double lat, double lon, Map<String, Object> tags)
		{
			super(tags);
			this.id = id;
			this.lat = lat;
			this.lon = lon;
		}
	}

	/** a row of trees: its line's points (latitude, longitude) */
	public static final class Row extends Kind
	{
		public final long		id;
		public final double[][]	points;

		Row(long id, double[][] points, Map<String, Object> tags)
		{
			super(tags);
			this.id = id;
			this.points = points;
		}
	}

	/** a tree where it stands in the track's frame: x, y (m), and its size (m) */
	public static final class Placed
	{
		public final double		x, y;
		/** its height, its crown's width and its trunk's width, m */
		public final double		height, crown, trunk;
		public final boolean	conifer;
		/** whether its height is OpenStreetMap's (else DEFAULT_HEIGHT) */
		public final boolean	tagged;
		/** the row it's in, or null for a single tree */
		public final Row		row;
		/** the wood it's in (see fillWoods), or null */
		public final Wood		wood;

		/** a tree in a wood: its height and kind made up (see fillWoods) */
		Placed(double x, double y, double height, boolean conifer, Wood wood)
		{
			this.x = x;
			this.y = y;
			this.row = null;
			this.wood = wood;
			this.conifer = conifer;
			this.tagged = false;
			this.height = height;
			crown = height * (conifer ? 0.4 : 0.6);
			trunk = Math.max(0.15, crown / 12);
		}

		Placed(double x, double y, Kind kind, Row row)
		{
			this.x = x;
			this.y = y;
			this.row = row;
			this.wood = null;
			conifer = kind.conifer();
			tagged = !Double.isNaN(kind.height);
			height = tagged ? kind.height : DEFAULT_HEIGHT;
			// a crown about half as wide as the tree is high (a conifer's narrower), and no wider than it's high
			double c = !Double.isNaN(kind.crown) ? kind.crown : height * (conifer ? 0.4 : 0.6);
			crown = Math.max(0.5, Math.min(c, height));
			double t = !Double.isNaN(kind.girth) ? kind.girth / Math.PI : crown / 12;
			trunk = Math.max(0.1, Math.min(t, crown / 2));
		}
	}

	/** a wood's trees' heights, m: from the lowest to the lowest and this (they're made up) */
	private static final double	FOREST_LOWEST			= 15, FOREST_RANGE = 10;

	/** a wood (natural=wood, landuse=forest): its outlines (latitude, longitude) and what OpenStreetMap says of its trees */
	public static final class Wood
	{
		public final long				id;
		/** its outer outlines and the holes in it (clearings), each closed */
		public final List<double[][]>	outer, inner;
		/** leaf_type (broadleaved, needleleaved, mixed...) and leaf_cycle, or null */
		public final String				leafType, leafCycle;

		Wood(long id, List<double[][]> outer, List<double[][]> inner, Map<String, Object> tags)
		{
			this.id = id;
			this.outer = outer;
			this.inner = inner;
			leafType = lower(Json.string(tags, "leaf_type"));
			leafCycle = lower(Json.string(tags, "leaf_cycle"));
		}
	}

	/** @return the woods in an Overpass answer: natural=wood and landuse=forest, ways and multipolygons (with their holes) */
	public static List<Wood> parseWoods(String json) throws IOException
	{
		List<Wood> woods = new ArrayList<Wood>();
		for (Object element : Json.array(Json.parse(json), "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !("wood".equals(Json.string(tags, "natural")) || "forest".equals(Json.string(tags, "landuse"))))
				continue;
			String type = Json.string(element, "type");
			List<double[][]> outer = new ArrayList<double[][]>(), inner = new ArrayList<double[][]>();
			if ("way".equals(type))
			{
				List<double[][]> lines = new ArrayList<double[][]>();
				if (Barriers.addLine(lines, Json.array(element, "geometry")))
					outer.addAll(Barriers.joinRings(lines));
			}
			else if ("relation".equals(type) && Json.array(element, "members") != null)
			{
				// its outer and inner outlines are often drawn as several ways each
				List<double[][]> outerLines = new ArrayList<double[][]>(), innerLines = new ArrayList<double[][]>();
				for (Object member : Json.array(element, "members"))
					if ("way".equals(Json.string(member, "type")) && Json.array(member, "geometry") != null)
						Barriers.addLine("inner".equals(Json.string(member, "role")) ? innerLines : outerLines, Json.array(member, "geometry"));
				outer.addAll(Barriers.joinRings(outerLines));
				inner.addAll(Barriers.joinRings(innerLines));
			}
			else
				continue;
			// only closed outlines are areas
			outer.removeIf(r -> r.length < 4 || !same(r[0], r[r.length - 1]));
			inner.removeIf(r -> r.length < 4 || !same(r[0], r[r.length - 1]));
			if (!outer.isEmpty())
				woods.add(new Wood((long) Json.number(element, "id"), outer, inner, tags));
		}
		return woods;
	}

	private static boolean same(double[] a, double[] b)
	{
		return Math.abs(a[0] - b[0]) < 1e-7 && Math.abs(a[1] - b[1]) < 1e-7;
	}

	/** a wood's outlines in the track's frame, m: outer and inner rings, x and y */
	public static final class Area
	{
		public final Wood				wood;
		public final List<double[][]>	outer	= new ArrayList<double[][]>(), inner = new ArrayList<double[][]>();
		/** the box round its outer outlines: min x, min y, max x, max y */
		final double[]					box		= { Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE };

		Area(Wood wood, Imagery.Frame frame)
		{
			this.wood = wood;
			for (double[][] ring : wood.outer)
				outer.add(project(ring, frame, box));
			for (double[][] ring : wood.inner)
				inner.add(project(ring, frame, null));
		}

		/** @return whether the point is in the wood: in an outer outline, not in a hole */
		public boolean contains(double x, double y)
		{
			if (x < box[0] || x > box[2] || y < box[1] || y > box[3])
				return false;
			boolean in = false;
			for (double[][] ring : outer)
				in ^= inRing(ring, x, y);
			for (double[][] ring : inner)
				if (inRing(ring, x, y))
					return false;
			return in;
		}

		private static double[][] project(double[][] ring, Imagery.Frame frame, double[] box)
		{
			double[][] xy = new double[ring.length][];
			for (int i = 0; i < ring.length; i++)
			{
				xy[i] = frame.xy(ring[i][0], ring[i][1]);
				if (box != null)
				{
					box[0] = Math.min(box[0], xy[i][0]);
					box[1] = Math.min(box[1], xy[i][1]);
					box[2] = Math.max(box[2], xy[i][0]);
					box[3] = Math.max(box[3], xy[i][1]);
				}
			}
			return xy;
		}
	}

	/** @return the woods' outlines in the track's frame */
	public static List<Area> areas(List<Wood> woods, Imagery.Frame frame)
	{
		List<Area> areas = new ArrayList<Area>();
		for (Wood wood : woods)
			areas.add(new Area(wood, frame));
		return areas;
	}

	static boolean inRing(double[][] ring, double x, double y)
	{
		boolean in = false;
		for (int i = 0, j = ring.length - 1; i < ring.length; j = i++)
			if ((ring[i][1] > y) != (ring[j][1] > y)
				&& x < (ring[j][0] - ring[i][0]) * (y - ring[i][1]) / (ring[j][1] - ring[i][1]) + ring[i][0])
				in = !in;
		return in;
	}

	/**
	 * Fills the woods with trees, within an area: one in each square of a grid
	 * spacing wide, somewhere in it (the grid is the track's frame's, so a tree stays
	 * put whatever else changes), in a wood and not kept out. Its height is made up,
	 * FOREST_LOWEST to FOREST_LOWEST + FOREST_RANGE; it's a conifer or not by the
	 * wood's leaf_type (by chance in a mixed wood or one that doesn't say). The same
	 * every time: the chances are the square's.
	 *
	 * @param within the area to fill: min x, min y, max x, max y (the terrain's
	 *        border), or null for all of the woods
	 * @param keepOut where there are no trees (the track, buildings), or null
	 * @param most the most trees: past it, no more
	 */
	public static List<Placed> fillWoods(List<Area> areas, double[] within, double spacing, java.util.function.BiPredicate<Double, Double> keepOut,
		int most)
	{
		List<Placed> trees = new ArrayList<Placed>();
		spacing = Math.max(utils.Properties.CLOSEST_FOREST_SPACING, spacing);
		java.util.Set<Long> taken = new java.util.HashSet<Long>();
		for (Area area : areas)
		{
			double x0 = area.box[0], y0 = area.box[1], x1 = area.box[2], y1 = area.box[3];
			if (within != null)
			{
				x0 = Math.max(x0, within[0]);
				y0 = Math.max(y0, within[1]);
				x1 = Math.min(x1, within[2]);
				y1 = Math.min(y1, within[3]);
			}
			if (x0 > x1 || y0 > y1)
				continue;
			long i0 = (long) Math.floor(x0 / spacing), i1 = (long) Math.floor(x1 / spacing);
			long j0 = (long) Math.floor(y0 / spacing), j1 = (long) Math.floor(y1 / spacing);
			for (long i = i0; i <= i1; i++)
				for (long j = j0; j <= j1; j++)
				{
					if (trees.size() >= most)
						return trees;
					long key = i * 0x1000003L + j;
					java.util.Random chance = new java.util.Random(key * 0x9E3779B97F4A7C15L);
					// somewhere in the square, not too near the next one's
					double x = (i + 0.15 + 0.7 * chance.nextDouble()) * spacing, y = (j + 0.15 + 0.7 * chance.nextDouble()) * spacing;
					if (within != null && (x < within[0] || x > within[2] || y < within[1] || y > within[3]))
						continue;
					if (!area.contains(x, y) || keepOut != null && keepOut.test(x, y) || !taken.add(key))
						continue;
					String leaf = area.wood.leafType;
					boolean conifer = leaf != null && leaf.startsWith("needle") || (leaf == null || !leaf.startsWith("broad")) && chance.nextBoolean();
					trees.add(new Placed(x, y, FOREST_LOWEST + FOREST_RANGE * chance.nextDouble(), conifer, area.wood));
				}
		}
		return trees;
	}

	/**
	 * @param areas the parts of the track (its road, borders, sides and barriers),
	 *        and buildings' outlines: rings, x and y in the track's frame
	 * @param margin how far from them trees are kept, m
	 * @return whether a point is in one of the areas, or that near one
	 */
	public static java.util.function.BiPredicate<Double, Double> keepOut(List<double[][]> areas, double margin)
	{
		final double cell = 25;
		java.util.Map<Long, List<double[][]>> grid = new java.util.HashMap<Long, List<double[][]>>();
		for (double[][] ring : areas)
		{
			double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
			for (double[] p : ring)
			{
				minX = Math.min(minX, p[0]);
				minY = Math.min(minY, p[1]);
				maxX = Math.max(maxX, p[0]);
				maxY = Math.max(maxY, p[1]);
			}
			if (!(maxX - minX < 5000 && maxY - minY < 5000))
				continue;
			for (long i = (long) Math.floor((minX - margin) / cell); i <= (long) Math.floor((maxX + margin) / cell); i++)
				for (long j = (long) Math.floor((minY - margin) / cell); j <= (long) Math.floor((maxY + margin) / cell); j++)
					grid.computeIfAbsent(i * 0x1000003L + j, k -> new ArrayList<double[][]>()).add(ring);
		}
		return (x, y) -> {
			List<double[][]> near = grid.get((long) Math.floor(x / cell) * 0x1000003L + (long) Math.floor(y / cell));
			if (near == null)
				return false;
			for (double[][] ring : near)
			{
				if (inRing(ring, x, y))
					return true;
				for (int i = 0; i < ring.length; i++)
				{
					double[] a = ring[i], b = ring[(i + 1) % ring.length];
					double dx = b[0] - a[0], dy = b[1] - a[1], l = dx * dx + dy * dy;
					double s = l > 0 ? Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / l)) : 0;
					if (Math.hypot(a[0] + s * dx - x, a[1] + s * dy - y) < margin)
						return true;
				}
			}
			return false;
		};
	}

	/** @return the single trees in an Overpass answer (natural=tree nodes) */
	public static List<Tree> parseTrees(String json) throws IOException
	{
		List<Tree> trees = new ArrayList<Tree>();
		for (Object element : Json.array(Json.parse(json), "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !"node".equals(Json.string(element, "type")) || !"tree".equals(Json.string(tags, "natural")))
				continue;
			double lat = Json.number(element, "lat"), lon = Json.number(element, "lon");
			if (Double.isNaN(lat) || Double.isNaN(lon))
				continue;
			trees.add(new Tree((long) Json.number(element, "id"), lat, lon, tags));
		}
		return trees;
	}

	/** @return the rows of trees in an Overpass answer (natural=tree_row ways, out geom) */
	public static List<Row> parseRows(String json) throws IOException
	{
		List<Row> rows = new ArrayList<Row>();
		for (Object element : Json.array(Json.parse(json), "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags == null || !"way".equals(Json.string(element, "type")) || !"tree_row".equals(Json.string(tags, "natural")))
				continue;
			List<Object> geometry = Json.array(element, "geometry");
			List<double[]> points = new ArrayList<double[]>();
			for (Object p : geometry)
			{
				double lat = Json.number(p, "lat"), lon = Json.number(p, "lon");
				if (!Double.isNaN(lat) && !Double.isNaN(lon))
					points.add(new double[] { lat, lon });
			}
			if (points.size() >= 2)
				rows.add(new Row((long) Json.number(element, "id"), points.toArray(new double[0][]), tags));
		}
		return rows;
	}

	/**
	 * @param frame where the track's frame is on the earth
	 * @return where the trees stand in the track's frame: each single tree, and a tree
	 *         every ROW_SPACING along each row (half that in from its ends, one in the
	 *         middle of a shorter row), leaving out those that are a single tree
	 *         mapped on the row too
	 */
	public static List<Placed> place(List<Tree> trees, List<Row> rows, Imagery.Frame frame)
	{
		List<Placed> placed = new ArrayList<Placed>();
		for (Tree t : trees)
		{
			double[] xy = frame.xy(t.lat, t.lon);
			placed.add(new Placed(xy[0], xy[1], t, null));
		}
		int singles = placed.size();
		for (Row row : rows)
		{
			double[][] line = new double[row.points.length][];
			for (int i = 0; i < line.length; i++)
				line[i] = frame.xy(row.points[i][0], row.points[i][1]);
			double length = 0;
			for (int i = 1; i < line.length; i++)
				length += Math.hypot(line[i][0] - line[i - 1][0], line[i][1] - line[i - 1][1]);
			if (length <= 0)
				continue;
			int count = Math.max(1, (int) Math.round(length / ROW_SPACING));
			double step = length / count;
			for (int k = 0; k < count; k++)
			{
				double[] at = along(line, step * (k + 0.5));
				boolean mapped = false;
				for (int i = 0; i < singles && !mapped; i++)
					mapped = Math.hypot(placed.get(i).x - at[0], placed.get(i).y - at[1]) < SAME_TREE;
				if (!mapped)
					placed.add(new Placed(at[0], at[1], row, row));
			}
		}
		return placed;
	}

	/** @return the point a distance along a line, m */
	private static double[] along(double[][] line, double distance)
	{
		for (int i = 1; i < line.length; i++)
		{
			double d = Math.hypot(line[i][0] - line[i - 1][0], line[i][1] - line[i - 1][1]);
			if (distance <= d || i == line.length - 1)
			{
				double t = d > 0 ? Math.max(0, Math.min(1, distance / d)) : 0;
				return new double[] { line[i - 1][0] + (line[i][0] - line[i - 1][0]) * t, line[i - 1][1] + (line[i][1] - line[i - 1][1]) * t };
			}
			distance -= d;
		}
		return line[line.length - 1].clone();
	}

	private static String lower(String tag)
	{
		return tag == null || tag.trim().isEmpty() ? null : tag.trim().toLowerCase(Locale.ROOT);
	}

	/**
	 * @return a length tag in meters ("12", "12 m", "120 cm", "40 ft"), or NaN when
	 *         there's none, it isn't one, or it's 0 or more than most
	 */
	static double length(String tag, double most)
	{
		if (tag == null)
			return Double.NaN;
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*~?\\s*([0-9]+(?:[.,][0-9]+)?)\\s*(m|cm|mm|ft|'|feet)?\\s*$").matcher(tag.toLowerCase(Locale.ROOT));
		if (!m.find())
			return Double.NaN;
		double v = Double.parseDouble(m.group(1).replace(',', '.'));
		String unit = m.group(2);
		if ("cm".equals(unit))
			v /= 100;
		else if ("mm".equals(unit))
			v /= 1000;
		else if ("ft".equals(unit) || "'".equals(unit) || "feet".equals(unit))
			v *= 0.3048;
		return v > 0 && v <= most ? v : Double.NaN;
	}
}
