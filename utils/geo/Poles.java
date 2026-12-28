package utils.geo;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * OpenStreetMap's towers and poles around a track, as the barrier import downloads
 * them with its Buildings option: floodlight towers and masts, timing, camera and
 * other towers, communication masts, flagpoles, street lamps near the raceways,
 * power pylons and poles, and the power lines between them. A tower mapped as a
 * building comes with the buildings instead. Each stands as a column, as tall as
 * OpenStreetMap says (height=*), else its kind's usual height. With them come the
 * advertising (billboards, boards along the track, advertising columns) and the
 * gantries over the track: see Board. Barriers.query downloads them.
 */
public final class Poles
{
	/** what a tower or pole is: its name, usual height and width, m */
	public enum Kind
	{
		FLOODLIGHT("floodlight tower", 30, 1.5), TOWER("tower", 20, 4), COMMUNICATION("communication tower", 40, 3), MAST("mast", 25, 1),
		FLAGPOLE("flagpole", 10, 0.2), LAMP("street lamp", 8, 0.25), PYLON("power pylon", 30, 6), POWER_POLE("power pole", 10, 0.3),
		AD_COLUMN("advertising column", 3, 1.2);

		public final String	label;
		public final double	height, width;

		Kind(String label, double height, double width)
		{
			this.label = label;
			this.height = height;
			this.width = width;
		}
	}

	/** a power line's height when its pylons or poles don't give one, m: a line's, a minor line's */
	public static final double	LINE_HEIGHT		= 25, MINOR_LINE_HEIGHT = 9;
	/** how far down from the top of a pylon or pole its line hangs, of its height */
	public static final double	LINE_DROP		= 0.1;
	/** how near a line's point a pylon or pole is to be the one it hangs from, m */
	private static final double	SAME_PLACE		= 2;
	/** the tallest a height=* can be and still be a tower's, m */
	private static final double	TALLEST			= 600;

	/** what a board is: its name, usual height (its top), how high its panel starts, its thickness, and whether it stands on posts, m */
	public enum BoardKind
	{
		BILLBOARD("billboard", 6, 3, 0.3, true), BOARD("advertising board", 1, 0, 0.1, false), SCREEN("screen", 6, 2, 0.5, true),
		GANTRY("gantry", 7, 5.8, 1, true);

		public final String		label;
		public final double		height, bottom, thickness;
		public final boolean	posts;

		BoardKind(String label, double height, double bottom, double thickness, boolean posts)
		{
			this.label = label;
			this.height = height;
			this.bottom = bottom;
			this.thickness = thickness;
			this.posts = posts;
		}
	}

	/** a billboard's or screen's width when it's mapped as a point, m */
	public static final double	BILLBOARD_WIDTH	= 6;

	/**
	 * a board in the track's frame: a panel along its points, from bottom to top
	 * above the ground (m), standing on posts at its ends (a billboard's, a gantry's)
	 * or on the ground
	 */
	public static final class Board
	{
		public final double[][]	points;
		public final BoardKind	kind;
		public final String		name;
		public final double		bottom, top;
		public final boolean	defaultHeight;

		Board(double[][] points, BoardKind kind, String name, double height)
		{
			this.points = points;
			this.kind = kind;
			this.name = name;
			this.defaultHeight = Double.isNaN(height);
			this.top = defaultHeight ? kind.height : height;
			// the panel as deep as its kind's, from its top down
			this.bottom = Math.max(0, this.top - (kind.height - kind.bottom));
		}

		/** @return what it is, and its height (D: its kind's usual height) */
		public String label()
		{
			return (name != null ? name + " (" + kind.label + ")" : kind.label) + String.format(Locale.US, ", %.0f m%s", top, defaultHeight ? " (D)" : "");
		}
	}

	/** a tower or pole on the earth */
	public static final class Pole
	{
		public final double		latitude, longitude;
		/** its outline (latitude, longitude) when it's mapped as one, else null */
		public final double[][]	outline;
		public final Kind		kind;
		/** what OpenStreetMap calls it (tower:type, name or ref), or null */
		public final String		name;
		/** its height, m: OpenStreetMap's or its kind's */
		public final double		height;
		/** whether its height is its kind's, OpenStreetMap not giving one */
		public final boolean	defaultHeight;

		Pole(double latitude, double longitude, double[][] outline, Kind kind, String name, double height)
		{
			this.latitude = latitude;
			this.longitude = longitude;
			this.outline = outline;
			this.kind = kind;
			this.name = name;
			this.defaultHeight = Double.isNaN(height);
			this.height = defaultHeight ? kind.height : height;
		}
	}

	/** a power line on the earth: its points (latitude, longitude) */
	public static final class Line
	{
		public final double[][]	points;
		public final boolean	minor;

		Line(double[][] points, boolean minor)
		{
			this.points = points;
			this.minor = minor;
		}
	}

	/** a tower or pole in the track's frame, m */
	public static final class Placed
	{
		public final double		x, y, width, height;
		public final Kind		kind;
		public final String		name;
		public final boolean	defaultHeight;

		Placed(double x, double y, double width, Pole p)
		{
			this.x = x;
			this.y = y;
			this.width = width;
			this.height = p.height;
			this.kind = p.kind;
			this.name = p.name;
			this.defaultHeight = p.defaultHeight;
		}

		/** @return what it is, and its height (D: its kind's usual height) */
		public String label()
		{
			return (name != null ? name + " (" + kind.label + ")" : kind.label)
				+ String.format(Locale.US, ", %.0f m%s", height, defaultHeight ? " (D)" : "");
		}
	}

	/** the towers and poles in the track's frame, and the power lines: their points x, y and height (m) */
	public static final class Found
	{
		public final List<Placed>		poles	= new ArrayList<Placed>();
		public final List<double[][]>	lines	= new ArrayList<double[][]>();
		/** the advertising boards and gantries */
		public final List<Board>		boards	= new ArrayList<Board>();

		public boolean isEmpty()
		{
			return poles.isEmpty() && lines.isEmpty() && boards.isEmpty();
		}

		/**
		 * @param border the terrain's border (track m), or null for no border
		 * @return the ones within it: the towers and poles standing in it, the boards
		 *         and gantries wholly in it, and the power lines' runs of points in it
		 */
		public Found within(java.awt.geom.Rectangle2D border)
		{
			if (border == null)
				return this;
			Found inside = new Found();
			for (Placed p : poles)
				if (border.contains(p.x, p.y))
					inside.poles.add(p);
			for (Board b : boards)
				if (allIn(b.points, border))
					inside.boards.add(b);
			for (double[][] line : lines)
			{
				List<double[]> run = new ArrayList<double[]>();
				for (double[] p : line)
				{
					if (border.contains(p[0], p[1]))
						run.add(p);
					else
					{
						if (run.size() >= 2)
							inside.lines.add(run.toArray(new double[0][]));
						run.clear();
					}
				}
				if (run.size() >= 2)
					inside.lines.add(run.toArray(new double[0][]));
			}
			return inside;
		}

		private static boolean allIn(double[][] points, java.awt.geom.Rectangle2D border)
		{
			for (double[] p : points)
				if (!border.contains(p[0], p[1]))
					return false;
			return true;
		}
	}

	private Poles()
	{
	}

	/** @return the towers and poles in an Overpass answer (out geom) */
	public static List<Pole> parse(String json) throws IOException
	{
		List<Pole> poles = new ArrayList<Pole>();
		for (Object element : Json.array(Json.parse(json), "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			Kind kind = tags == null ? null : kind(tags);
			if (kind == null)
				continue;
			String type = Json.string(element, "type");
			double lat = Double.NaN, lon = Double.NaN;
			double[][] outline = null;
			if ("node".equals(type))
			{
				lat = Json.number(element, "lat");
				lon = Json.number(element, "lon");
			}
			else if ("way".equals(type))
			{
				// a tower mapped as an outline (not a building: those come with the buildings)
				if (Json.string(tags, "building") != null)
					continue;
				outline = points(Json.array(element, "geometry"));
				if (outline.length == 0)
					continue;
				// its middle: a closed outline's first point is its last, once
				int n = outline.length > 2 && outline[0][0] == outline[outline.length - 1][0] && outline[0][1] == outline[outline.length - 1][1]
					? outline.length - 1 : outline.length;
				lat = 0;
				lon = 0;
				for (int i = 0; i < n; i++)
				{
					lat += outline[i][0] / n;
					lon += outline[i][1] / n;
				}
			}
			if (Double.isNaN(lat) || Double.isNaN(lon))
				continue;
			poles.add(new Pole(lat, lon, outline, kind, name(tags, kind), height(Json.string(tags, "height"))));
		}
		return poles;
	}

	/** @return the power lines in an Overpass answer (out geom) */
	public static List<Line> parseLines(String json) throws IOException
	{
		List<Line> lines = new ArrayList<Line>();
		for (Object element : Json.array(Json.parse(json), "elements"))
		{
			Map<String, Object> tags = Json.object(element, "tags");
			String power = tags == null ? null : Json.string(tags, "power");
			if (!"way".equals(Json.string(element, "type")) || !("line".equals(power) || "minor_line".equals(power)))
				continue;
			double[][] points = points(Json.array(element, "geometry"));
			if (points.length >= 2)
				lines.add(new Line(points, "minor_line".equals(power)));
		}
		return lines;
	}

	/** @return the towers, poles, power lines, advertising and gantries in an Overpass answer (out geom), in the track's frame */
	public static Found read(String json, Imagery.Frame frame) throws IOException
	{
		Found found = place(parse(json), parseLines(json), frame);
		found.boards.addAll(boards(json, frame));
		return found;
	}

	/**
	 * @return the towers and poles where they stand in the track's frame, and the
	 *         power lines hanging from them (at a line's usual height where no pylon
	 *         or pole is mapped at its point)
	 */
	public static Found place(List<Pole> poles, List<Line> lines, Imagery.Frame frame)
	{
		Found found = new Found();
		for (Pole p : poles)
		{
			double[] at = frame.xy(p.latitude, p.longitude);
			double width = p.kind.width;
			if (p.outline != null)
			{
				// as wide as its outline, about
				double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
				for (double[] o : p.outline)
				{
					double[] q = frame.xy(o[0], o[1]);
					minX = Math.min(minX, q[0]);
					maxX = Math.max(maxX, q[0]);
					minY = Math.min(minY, q[1]);
					maxY = Math.max(maxY, q[1]);
				}
				double w = Math.sqrt(Math.max(0, (maxX - minX) * (maxY - minY)));
				if (w > 0.1)
					width = w;
			}
			found.poles.add(new Placed(at[0], at[1], width, p));
		}
		for (Line l : lines)
		{
			double usual = l.minor ? MINOR_LINE_HEIGHT : LINE_HEIGHT;
			double[][] points = new double[l.points.length][];
			for (int i = 0; i < points.length; i++)
			{
				double[] at = frame.xy(l.points[i][0], l.points[i][1]);
				double height = usual;
				for (Placed p : found.poles)
					if ((p.kind == Kind.PYLON || p.kind == Kind.POWER_POLE) && Math.hypot(p.x - at[0], p.y - at[1]) < SAME_PLACE)
					{
						height = p.height * (1 - LINE_DROP);
						break;
					}
				points[i] = new double[] { at[0], at[1], height };
			}
			found.lines.add(points);
		}
		return found;
	}

	/**
	 * @return the advertising boards and gantries in an Overpass answer (out geom), in
	 *         the track's frame: a mapped line's board along it; a point's (a billboard's,
	 *         a screen's) BILLBOARD_WIDTH wide, facing its direction=*, else facing the
	 *         nearest raceway (along it)
	 */
	public static List<Board> boards(String json, Imagery.Frame frame) throws IOException
	{
		List<Board> boards = new ArrayList<Board>();
		List<double[][]> raceways = new ArrayList<double[][]>();
		List<Object> elements = Json.array(Json.parse(json), "elements");
		for (Object element : elements)
		{
			Map<String, Object> tags = Json.object(element, "tags");
			if (tags != null && "way".equals(Json.string(element, "type")) && "raceway".equals(Json.string(tags, "highway")))
				raceways.add(xy(points(Json.array(element, "geometry")), frame));
		}
		for (Object element : elements)
		{
			Map<String, Object> tags = Json.object(element, "tags");
			BoardKind kind = tags == null ? null : boardKind(tags);
			if (kind == null)
				continue;
			String name = Json.string(tags, "name");
			if (name == null)
				name = Json.string(tags, "ref");
			double height = height(Json.string(tags, "height"));
			String type = Json.string(element, "type");
			if ("way".equals(type))
			{
				double[][] points = xy(points(Json.array(element, "geometry")), frame);
				if (points.length >= 2)
					boards.add(new Board(points, kind, name, height));
			}
			else if ("node".equals(type))
			{
				double lat = Json.number(element, "lat"), lon = Json.number(element, "lon");
				if (Double.isNaN(lat) || Double.isNaN(lon))
					continue;
				double[] at = frame.xy(lat, lon);
				// along the panel: square to the way it faces, else along the nearest raceway
				double[] along = null;
				double facing = compass(Json.string(tags, "direction"));
				if (!Double.isNaN(facing))
				{
					double r = Math.toRadians(facing);
					double[] ahead = frame.xy(lat + Math.cos(r) * 1e-4, lon + Math.sin(r) * 1e-4 / Math.cos(Math.toRadians(lat)));
					along = new double[] { -(ahead[1] - at[1]), ahead[0] - at[0] };
				}
				else
					along = nearestDirection(raceways, at);
				if (along == null)
					along = new double[] { 1, 0 };
				double length = Math.hypot(along[0], along[1]);
				double ux = along[0] / length * BILLBOARD_WIDTH / 2, uy = along[1] / length * BILLBOARD_WIDTH / 2;
				boards.add(new Board(new double[][] { { at[0] - ux, at[1] - uy }, { at[0] + ux, at[1] + uy } }, kind, name, height));
			}
		}
		return boards;
	}

	/** @return what the tags make a board, or null when they don't */
	static BoardKind boardKind(Map<String, Object> tags)
	{
		if ("gantry".equals(Json.string(tags, "man_made")))
			return BoardKind.GANTRY;
		String advertising = Json.string(tags, "advertising");
		if (advertising == null)
			return null;
		switch (advertising)
		{
		case "billboard":
			return BoardKind.BILLBOARD;
		case "screen":
			return BoardKind.SCREEN;
		case "board":
		case "poster_box":
			return BoardKind.BOARD;
		default:
			return null;
		}
	}

	/** @return the direction of the piece of the lines nearest a point, or null when there are none */
	private static double[] nearestDirection(List<double[][]> lines, double[] at)
	{
		double best = Double.MAX_VALUE;
		double[] direction = null;
		for (double[][] line : lines)
			for (int i = 0; i + 1 < line.length; i++)
			{
				double d = java.awt.geom.Line2D.ptSegDist(line[i][0], line[i][1], line[i + 1][0], line[i + 1][1], at[0], at[1]);
				if (d < best && (line[i][0] != line[i + 1][0] || line[i][1] != line[i + 1][1]))
				{
					best = d;
					direction = new double[] { line[i + 1][0] - line[i][0], line[i + 1][1] - line[i][1] };
				}
			}
		return direction;
	}

	/** @return a direction=* as a compass bearing in degrees (a number or N, NE, ...), or NaN when it isn't one */
	static double compass(String tag)
	{
		if (tag == null)
			return Double.NaN;
		String t = tag.trim().toUpperCase(Locale.ROOT);
		String[] points = { "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW" };
		for (int i = 0; i < points.length; i++)
			if (points[i].equals(t))
				return i * 22.5;
		try
		{
			return Double.parseDouble(t);
		}
		catch (NumberFormatException e)
		{
			return Double.NaN;
		}
	}

	/** @return points (latitude, longitude) in the track's frame */
	private static double[][] xy(double[][] points, Imagery.Frame frame)
	{
		double[][] xy = new double[points.length][];
		for (int i = 0; i < points.length; i++)
			xy[i] = frame.xy(points[i][0], points[i][1]);
		return xy;
	}

	/** @return what the tags make it, or null when it isn't a tower or pole */
	static Kind kind(Map<String, Object> tags)
	{
		String manMade = Json.string(tags, "man_made"), towerType = Json.string(tags, "tower:type"), power = Json.string(tags, "power");
		if ("tower".equals(manMade))
			return "lighting".equals(towerType) ? Kind.FLOODLIGHT : "communication".equals(towerType) ? Kind.COMMUNICATION : Kind.TOWER;
		if ("mast".equals(manMade))
			return "lighting".equals(towerType) ? Kind.FLOODLIGHT : Kind.MAST;
		if ("flagpole".equals(manMade))
			return Kind.FLAGPOLE;
		if ("street_lamp".equals(Json.string(tags, "highway")))
			return Kind.LAMP;
		if ("tower".equals(power))
			return Kind.PYLON;
		if ("pole".equals(power))
			return Kind.POWER_POLE;
		if ("column".equals(Json.string(tags, "advertising")))
			return Kind.AD_COLUMN;
		return null;
	}

	/** @return what OpenStreetMap calls it: its name, else its ref, else what kind of tower it is (tower:type), else null */
	private static String name(Map<String, Object> tags, Kind kind)
	{
		String name = Json.string(tags, "name");
		if (name == null)
			name = Json.string(tags, "ref");
		if (name == null && kind == Kind.TOWER)
		{
			String type = Json.string(tags, "tower:type");
			if (type != null)
				name = type.replace('_', ' ');
		}
		return name;
	}

	/** @return a height=* in meters ("30", "30 m", "98 ft"), or NaN when there's none or it isn't one */
	static double height(String tag)
	{
		if (tag == null)
			return Double.NaN;
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*([0-9]+(?:[.,][0-9]+)?)\\s*(m|ft|'|feet)?\\s*$").matcher(tag.toLowerCase(Locale.ROOT));
		if (!m.find())
			return Double.NaN;
		double v = Double.parseDouble(m.group(1).replace(',', '.'));
		if (m.group(2) != null && !"m".equals(m.group(2)))
			v *= 0.3048;
		return v > 0 && v <= TALLEST ? v : Double.NaN;
	}

	/** @return a way's points (latitude, longitude), from its geometry (out geom) */
	private static double[][] points(List<Object> geometry)
	{
		List<double[]> points = new ArrayList<double[]>();
		for (Object g : geometry)
		{
			double lat = Json.number(g, "lat"), lon = Json.number(g, "lon");
			if (!Double.isNaN(lat) && !Double.isNaN(lon))
				points.add(new double[] { lat, lon });
		}
		return points.toArray(new double[0][]);
	}
}
