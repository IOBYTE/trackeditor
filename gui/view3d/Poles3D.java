package gui.view3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import utils.geo.Poles;

/**
 * OpenStreetMap's towers and poles for the 3D view, shown with its buildings (see
 * Poles): each a column standing on the ground, as tall as OpenStreetMap says,
 * else its kind's usual height. Towers and pylons are square (pylons narrowing as
 * they rise), masts, lamps, flagpoles and power poles round; a floodlight has a
 * lamp at the top, an advertising column is round and white. The power lines are
 * thin cables from pylon to pylon. The advertising boards are panels along their
 * lines, white on both faces; billboards, screens and gantries stand on posts at
 * their ends.
 */
final class Poles3D
{
	private static final float[]	CONCRETE	= { 0.72f, 0.7f, 0.66f };
	private static final float[]	STEEL		= { 0.58f, 0.6f, 0.63f };
	private static final float[]	WHITE		= { 0.9f, 0.9f, 0.9f };
	private static final float[]	LAMP		= { 1f, 0.93f, 0.62f };
	private static final float[]	CABLE		= { 0.18f, 0.18f, 0.2f };
	private static final float[]	PANEL		= { 0.95f, 0.95f, 0.93f };
	private static final float[]	SCREEN		= { 0.12f, 0.12f, 0.14f };
	/** a billboard's or gantry's posts' width, m */
	private static final double		POST_WIDTH	= 0.4;

	/** a round column's sides */
	private static final int		ROUND		= 8;
	/** how much narrower a pylon is at the top than at the bottom */
	private static final double		PYLON_TOP	= 0.25;
	/** a floodlight's lamp: how wide and tall, m */
	private static final double		LAMP_WIDTH	= 4, LAMP_HEIGHT = 2;
	/** a cable's thickness, m: thicker than a real one, so it shows */
	private static final double		CABLE_WIDTH	= 0.1;

	private Poles3D()
	{
	}

	/** @return the buildings with the towers, poles and power lines added, and the note saying how many */
	static Buildings3D.Result add(Buildings3D.Result buildings, Poles.Found found, Buildings3D.Ground ground)
	{
		if (found.isEmpty())
			return buildings;
		TrackScene.Strip concrete = strip("poles-concrete", CONCRETE), steel = strip("poles-steel", STEEL), white = strip("poles-white", WHITE),
			lamps = strip("poles-lamps", LAMP), cables = strip("poles-cables", CABLE);
		TrackScene.Strip panels = strip("poles-boards", PANEL), screens = strip("poles-screens", SCREEN);
		Ints concreteT = new Ints(), steelT = new Ints(), whiteT = new Ints(), lampsT = new Ints(), cablesT = new Ints(), panelsT = new Ints(),
			screensT = new Ints();
		for (Poles.Placed p : found.poles)
		{
			double z = ground.at(p.x, p.y), r = p.width / 2;
			switch (p.kind)
			{
			case TOWER:
				addColumn(concrete, concreteT, p.x, p.y, z, z + p.height, r, r, 4);
				break;
			case COMMUNICATION:
				addColumn(concrete, concreteT, p.x, p.y, z, z + p.height, r, r * 0.6, ROUND);
				break;
			case PYLON:
				addColumn(steel, steelT, p.x, p.y, z, z + p.height, r, r * PYLON_TOP, 4);
				break;
			case FLOODLIGHT:
				addColumn(steel, steelT, p.x, p.y, z, z + p.height - LAMP_HEIGHT, r, r, ROUND);
				addColumn(lamps, lampsT, p.x, p.y, z + p.height - LAMP_HEIGHT, z + p.height, LAMP_WIDTH / 2, LAMP_WIDTH / 2, 4);
				break;
			case FLAGPOLE:
				addColumn(white, whiteT, p.x, p.y, z, z + p.height, r, r * 0.5, ROUND);
				break;
			case AD_COLUMN:
				addColumn(panels, panelsT, p.x, p.y, z, z + p.height, r, r, ROUND);
				break;
			default:
				addColumn(steel, steelT, p.x, p.y, z, z + p.height, r, r * 0.7, ROUND);
				break;
			}
		}
		for (double[][] line : found.lines)
			for (int i = 0; i + 1 < line.length; i++)
			{
				double[] a = line[i], b = line[i + 1];
				addCable(cables, cablesT, a[0], a[1], ground.at(a[0], a[1]) + a[2], b[0], b[1], ground.at(b[0], b[1]) + b[2]);
			}
		for (Poles.Board b : found.boards)
		{
			boolean screen = b.kind == Poles.BoardKind.SCREEN;
			// each piece standing on the ground under its middle (a gantry's beam level, on its ends' higher ground)
			double level = Double.NEGATIVE_INFINITY;
			if (b.kind == Poles.BoardKind.GANTRY)
				level = Math.max(ground.at(b.points[0][0], b.points[0][1]), ground.at(b.points[b.points.length - 1][0], b.points[b.points.length - 1][1]));
			for (int i = 0; i + 1 < b.points.length; i++)
			{
				double[] p = b.points[i], q = b.points[i + 1];
				double z = level > Double.NEGATIVE_INFINITY ? level : ground.at((p[0] + q[0]) / 2, (p[1] + q[1]) / 2);
				addPanel(screen ? screens : panels, screen ? screensT : panelsT, p, q, z + b.bottom, z + b.top, b.kind.thickness);
			}
			if (b.kind.posts && b.bottom > 0)
				for (double[] end : new double[][] { b.points[0], b.points[b.points.length - 1] })
				{
					double z = ground.at(end[0], end[1]), top = level > Double.NEGATIVE_INFINITY ? level + b.bottom : z + b.bottom;
					addColumn(steel, steelT, end[0], end[1], z, top, POST_WIDTH / 2, POST_WIDTH / 2, 4);
				}
		}
		concrete.setTriangles(concreteT.toArray());
		panels.setTriangles(panelsT.toArray());
		screens.setTriangles(screensT.toArray());
		steel.setTriangles(steelT.toArray());
		white.setTriangles(whiteT.toArray());
		lamps.setTriangles(lampsT.toArray());
		cables.setTriangles(cablesT.toArray());
		List<TrackScene.Strip> strips = new ArrayList<TrackScene.Strip>(buildings.strips);
		for (TrackScene.Strip s : new TrackScene.Strip[] { concrete, steel, white, lamps, cables, panels, screens })
			if (s.size() >= 3)
				strips.add(s);
		// "N buildings (ground from ...)": the towers and poles go before the brackets
		String what = String.format(Locale.US, ", %,d tower%s and pole%s%s", found.poles.size(), found.poles.size() == 1 ? "" : "s",
			found.poles.size() == 1 ? "" : "s", found.lines.isEmpty() ? "" : String.format(Locale.US, ", %,d power line%s", found.lines.size(),
				found.lines.size() == 1 ? "" : "s"))
			+ (found.boards.isEmpty() ? "" : String.format(Locale.US, ", %,d advertising board%s and gantr%s", found.boards.size(),
				found.boards.size() == 1 ? "" : "s", found.boards.size() == 1 ? "y" : "ies"));
		int bracket = buildings.note.indexOf(" (");
		String note = bracket < 0 ? buildings.note + what : buildings.note.substring(0, bracket) + what + buildings.note.substring(bracket);
		return new Buildings3D.Result(strips, buildings.count, note);
	}

	private static TrackScene.Strip strip(String name, float[] color)
	{
		TrackScene.Strip strip = new TrackScene.Strip();
		strip.name = name;
		strip.part = TrackScene.Part.BUILDING;
		strip.texture = "";
		strip.color = color;
		return strip;
	}

	/** a column round x, y from bottom to top, its corners rBottom out at the bottom and rTop at the top, with a top */
	private static void addColumn(TrackScene.Strip s, Ints tri, double x, double y, double bottom, double top, double rBottom, double rTop, int sides)
	{
		int at = s.size();
		// a square's sides square to the axes
		double turn = sides == 4 ? Math.PI / 4 : 0;
		for (int k = 0; k < sides; k++)
		{
			double a = turn + 2 * Math.PI * k / sides;
			s.add(0, 0, (float) (x + rBottom * Math.cos(a)), (float) (y + rBottom * Math.sin(a)), (float) bottom);
			s.add(0, 1, (float) (x + rTop * Math.cos(a)), (float) (y + rTop * Math.sin(a)), (float) top);
		}
		for (int k = 0; k < sides; k++)
		{
			int b0 = at + 2 * k, t0 = b0 + 1, b1 = at + 2 * ((k + 1) % sides), t1 = b1 + 1;
			// counterclockwise seen from outside: the face looks out
			tri.add(b0, b1, t1);
			tri.add(b0, t1, t0);
		}
		int middle = s.size();
		s.add(0.5f, 1, (float) x, (float) y, (float) top);
		for (int k = 0; k < sides; k++)
			tri.add(at + 2 * k + 1, at + 2 * ((k + 1) % sides) + 1, middle);
	}

	/** a panel from p to q, from bottom to top, thickness thick: a flat box, closed */
	private static void addPanel(TrackScene.Strip s, Ints tri, double[] p, double[] q, double bottom, double top, double thickness)
	{
		double dx = q[0] - p[0], dy = q[1] - p[1], length = Math.hypot(dx, dy);
		if (length < 0.01)
			return;
		// half its thickness to each side
		double ox = -dy / length * thickness / 2, oy = dx / length * thickness / 2;
		// counterclockwise seen from above: its right side's ends, then its left side's
		double[][] base = { { p[0] - ox, p[1] - oy }, { q[0] - ox, q[1] - oy }, { q[0] + ox, q[1] + oy }, { p[0] + ox, p[1] + oy } };
		int at = s.size();
		for (double[] c : base)
		{
			s.add(0, 0, (float) c[0], (float) c[1], (float) bottom);
			s.add(0, 1, (float) c[0], (float) c[1], (float) top);
		}
		for (int k = 0; k < 4; k++)
		{
			int b0 = at + 2 * k, t0 = b0 + 1, b1 = at + 2 * ((k + 1) % 4), t1 = b1 + 1;
			// counterclockwise seen from outside: the face looks out
			tri.add(b0, b1, t1);
			tri.add(b0, t1, t0);
		}
		// its top, looking up, and its bottom, looking down
		tri.add(at + 1, at + 3, at + 5);
		tri.add(at + 1, at + 5, at + 7);
		tri.add(at, at + 4, at + 2);
		tri.add(at, at + 6, at + 4);
	}

	/** a cable from one point to another: a thin square tube, CABLE_WIDTH across */
	private static void addCable(TrackScene.Strip s, Ints tri, double x0, double y0, double z0, double x1, double y1, double z1)
	{
		double dx = x1 - x0, dy = y1 - y0, length = Math.hypot(dx, dy);
		if (length < 0.01)
			return;
		// across the cable (level) and up, half a width each
		double h = CABLE_WIDTH / 2, ax = -dy / length * h, ay = dx / length * h;
		double[][] corners = { { ax, ay, 0 }, { 0, 0, h }, { -ax, -ay, 0 }, { 0, 0, -h } };
		int at = s.size();
		for (double[] c : corners)
		{
			s.add(0, 0, (float) (x0 + c[0]), (float) (y0 + c[1]), (float) (z0 + c[2]));
			s.add(1, 0, (float) (x1 + c[0]), (float) (y1 + c[1]), (float) (z1 + c[2]));
		}
		for (int k = 0; k < 4; k++)
		{
			int a0 = at + 2 * k, a1 = a0 + 1, b0 = at + 2 * ((k + 1) % 4), b1 = b0 + 1;
			// counterclockwise seen from outside: the face looks out
			tri.add(a0, b1, a1);
			tri.add(a0, b0, b1);
		}
	}

	/** a growing list of ints */
	private static final class Ints
	{
		private int[]	a	= new int[256];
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
