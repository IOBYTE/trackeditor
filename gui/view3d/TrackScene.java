/*
 *   TrackScene.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package gui.view3d;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import gui.EditorFrame;
import utils.check.TrackContext;
import utils.GameType;
import utils.Properties;
import utils.ac3d.Ac3d;
import utils.ac3d.Ac3dMaterial;
import utils.ac3d.Ac3dObject;
import utils.ac3d.Ac3dSurface;
import utils.circuit.MainTrack;
import utils.circuit.RoadTexture;
import utils.circuit.Surface;
import utils.circuit.TerrainGeneration;
import utils.circuit.TrackCrossing;
import utils.circuit.TrackLight;
import utils.circuit.TurnMarks;
import utils.circuit.GameTrack;
import utils.check.TrackChecker;
import utils.check.TrackFolders;

/**
 * The track's road, borders, sides and barriers as the game's trackgen makes
 * them: textured triangle strips, each an object of the exported track, with
 * trackgen's names, texture coordinates and one or two sided surfaces.
 * {@link SceneCsrSd} follows Speed Dreams' and CSR's trackgen (track.cpp),
 * {@link SceneTorcs} TORCS' (trackscene*.cpp).
 */
public abstract class TrackScene
{
	/** One of trackgen's objects: a triangle strip. */
	public static final class Strip
	{
		public String		name;
		public String		texture;
		/** the surface whose texture it has */
		public String		surface;
		/** the raceline layer's texture, when the road's surface has one */
		public String		racelineTexture;
		public boolean		doubleSided;
		/**
		 * one of two strips in the same place facing opposite ways, a fence's two
		 * faces: only the one facing the viewer is drawn, as in the game
		 */
		public boolean		backToBack;
		/** the texture doesn't repeat: its edges stretch past it, as on the game's pit doors */
		public boolean		clamp;
		/**
		 * it lies on another face, a building's window or door on its wall: drawn
		 * with a depth offset so the depth buffer always puts it in front, at any distance
		 */
		public boolean		decal;
		/** the material's color of an object without a texture, or null */
		public float[]		color;
		/** what the strip is part of: the road, a border, a side or a barrier */
		public Part			part;
		/** a start light's texture when it is off, its role and its index */
		public String		textureOff;
		public String		lightRole;
		public int			lightIndex;
		/** x, y, z for each point */
		private float[]		points	= new float[48];
		/** u, v for each point */
		private float[]		uvs		= new float[32];
		/** u, v of the raceline layer for each point */
		private float[]		racelineUvs	= new float[32];
		private int			count;
		/** the points of each triangle, for an object made of triangles rather than a strip */
		private int[]		triangleList;

		public int size()
		{
			return count;
		}

		public float x(int i)
		{
			return points[i * 3];
		}

		public float y(int i)
		{
			return points[i * 3 + 1];
		}

		public float z(int i)
		{
			return points[i * 3 + 2];
		}

		public float u(int i)
		{
			return uvs[i * 2];
		}

		public float v(int i)
		{
			return uvs[i * 2 + 1];
		}

		public float racelineU(int i)
		{
			return racelineUvs[i * 2];
		}

		public float racelineV(int i)
		{
			return racelineUvs[i * 2 + 1];
		}

		void setRaceline(int i, float u, float v)
		{
			racelineUvs[i * 2] = u;
			racelineUvs[i * 2 + 1] = v;
		}

		void add(float u, float v, float x, float y, float z)
		{
			if (count * 3 + 3 > points.length)
			{
				points = java.util.Arrays.copyOf(points, points.length * 2);
				uvs = java.util.Arrays.copyOf(uvs, uvs.length * 2);
				racelineUvs = java.util.Arrays.copyOf(racelineUvs, racelineUvs.length * 2);
			}
			points[count * 3] = x;
			points[count * 3 + 1] = y;
			points[count * 3 + 2] = z;
			uvs[count * 2] = u;
			uvs[count * 2 + 1] = v;
			count++;
		}

		/** Makes it an object made of triangles: the points of each, in threes. */
		void setTriangles(int[] triangles)
		{
			triangleList = triangles;
		}

		/** @return the points of each triangle, as trackgen turns the strip into triangles */
		public int[] triangles()
		{
			if (triangleList != null)
				return triangleList;
			if (count < 3)
				return new int[0];
			int[] t = new int[(count - 2) * 3];
			t[0] = 0;
			t[1] = 1;
			t[2] = 2;
			int n = 3;
			for (int i = 2; i < count - 1; i++)
			{
				if (i % 2 == 0)
				{
					t[n++] = i;
					t[n++] = i - 1;
					t[n++] = i + 1;
				}
				else
				{
					t[n++] = i - 1;
					t[n++] = i;
					t[n++] = i + 1;
				}
			}
			return t;
		}
	}

	public enum Part { ROAD, BORDER, SIDE, BARRIER, TURN_MARK, START_BRIDGE, PIT_BUILDING, PIT_DOOR, CROSSING, TRACK_LIGHT, TERRAIN, OBJECT, BUILDING, TREE };

	/** how far a point may be from a piece's edge across and still be on it, m; and in from its ends */
	private static final float	ON_EDGE	= 0.002f, IN_EDGE = 0.001f;
	/** how far a point on a piece's edge across may be above or below it and still be its neighbor's, m */
	private static final float	EDGE_STEP	= 0.02f;

	/**
	 * CSR, experimental (CSR's trackgen does the same): where pieces of a part (the
	 * sides) meet across the track without sharing their points, gives each piece's
	 * edge across the others' points that lie on it, and builds its triangles on
	 * either side of that edge as a transition, zipped from the edge's points to the
	 * next ones'. A side wider on one side of a joint than on the other has the
	 * narrower one's outer corner on its edge across, and strips whose edges are apart
	 * there have each other's; a piece's edge with a point of another's on it but not
	 * its own (a T joint) leaves pixel gaps along it, the sky showing through, even
	 * where the two are as high. A point is on an edge within ON_EDGE of it, more than
	 * IN_EDGE in from its ends, and within EDGE_STEP of its height (not another part
	 * of the track's side passing by). A piece's edges across are its pairs of points,
	 * a strip's two a place (as the sides' are made); its texture goes on over the
	 * points it gets, which it gets as they are, so the edges are the same.
	 *
	 * @param part the part whose strips meet
	 */
	protected void transitions(Part part)
	{
		List<Strip> pieces = new ArrayList<Strip>();
		Map<Long, List<float[]>> grid = new HashMap<Long, List<float[]>>();
		for (Strip s : strips)
		{
			if (s.part != part || s.triangleList != null || s.count < 4 || s.count % 2 != 0)
				continue;
			pieces.add(s);
			for (int i = 0; i < s.count; i++)
			{
				float[] p = { s.x(i), s.y(i), s.z(i) };
				grid.computeIfAbsent(cell(p[0], p[1]), k -> new ArrayList<float[]>()).add(p);
			}
		}
		for (Strip s : pieces)
		{
			int rows = s.count / 2;
			// each edge across's points from the others: where along it (0 at its first point, 1 at its second), x, y, z
			List<List<float[]>> on = new ArrayList<List<float[]>>();
			boolean any = false;
			for (int r = 0; r < rows; r++)
			{
				List<float[]> found = pointsOn(s, 2 * r, 2 * r + 1, grid);
				on.add(found);
				any |= !found.isEmpty();
			}
			if (!any)
				continue;
			// the points each edge across gets, in the strip after its own
			int[][] rowPoints = new int[rows][];
			float[][] rowAt = new float[rows][];
			for (int r = 0; r < rows; r++)
			{
				List<float[]> found = on.get(r);
				int a = 2 * r, b = 2 * r + 1;
				rowPoints[r] = new int[found.size() + 2];
				rowAt[r] = new float[found.size() + 2];
				rowPoints[r][0] = a;
				rowAt[r][0] = 0;
				for (int k = 0; k < found.size(); k++)
				{
					float[] f = found.get(k);
					float t = f[0];
					rowPoints[r][k + 1] = s.count;
					rowAt[r][k + 1] = t;
					s.add(s.u(a) + t * (s.u(b) - s.u(a)), s.v(a) + t * (s.v(b) - s.v(a)), f[1], f[2], f[3]);
				}
				rowPoints[r][found.size() + 1] = b;
				rowAt[r][found.size() + 1] = 1;
			}
			// the triangles: each place to the next, as the strip has them where neither
			// edge got points, else zipped along the two, facing as the strip's do there
			List<Integer> triangles = new ArrayList<Integer>();
			for (int r = 0; r + 1 < rows; r++)
			{
				int a = 2 * r, b = a + 1, c = a + 2, d = a + 3;
				float facing = area(s, a, b, c);
				if (Math.abs(facing) < 1e-9f)
					facing = area(s, c, b, d);
				if (rowPoints[r].length == 2 && rowPoints[r + 1].length == 2)
				{
					add(triangles, a, b, c);
					add(triangles, c, b, d);
					continue;
				}
				int i = 0, j = 0, n = rowPoints[r].length - 1, m = rowPoints[r + 1].length - 1;
				while (i < n || j < m)
				{
					int p, q, o;
					if (j == m || i < n && rowAt[r][i + 1] <= rowAt[r + 1][j + 1])
					{
						p = rowPoints[r][i];
						q = rowPoints[r][++i];
						o = rowPoints[r + 1][j];
					}
					else
					{
						p = rowPoints[r + 1][j];
						q = rowPoints[r + 1][++j];
						o = rowPoints[r][i];
					}
					float turn = area(s, p, q, o);
					if (Math.abs(turn) < 1e-9f)
						continue;
					if (turn * facing < 0)
						add(triangles, p, o, q);
					else
						add(triangles, p, q, o);
				}
			}
			int[] t = new int[triangles.size()];
			for (int k = 0; k < t.length; k++)
				t[k] = triangles.get(k);
			s.setTriangles(t);
		}
	}

	/**
	 * Finds the points of the other pieces on one of a strip's edges across (see
	 * transitions).
	 *
	 * @param s the strip
	 * @param a its edge's first point
	 * @param b its edge's second point
	 * @param grid every side piece's points, by their cells (cell)
	 * @return the points on the edge, each as how far along it (0 at a, 1 at b), then
	 *         where it is; sorted along it
	 */
	private static List<float[]> pointsOn(Strip s, int a, int b, Map<Long, List<float[]>> grid)
	{
		List<float[]> found = new ArrayList<float[]>();
		float ax = s.x(a), ay = s.y(a), az = s.z(a), ex = s.x(b) - ax, ey = s.y(b) - ay, ez = s.z(b) - az;
		float length = (float) Math.sqrt(ex * ex + ey * ey);
		if (length < 2 * IN_EDGE)
			return found;
		int x0 = (int) Math.floor(Math.min(ax, ax + ex) - 1), x1 = (int) Math.floor(Math.max(ax, ax + ex) + 1);
		int y0 = (int) Math.floor(Math.min(ay, ay + ey) - 1), y1 = (int) Math.floor(Math.max(ay, ay + ey) + 1);
		for (int x = x0; x <= x1; x++)
			for (int y = y0; y <= y1; y++)
				for (float[] p : grid.getOrDefault(cell(x, y), java.util.Collections.<float[]> emptyList()))
				{
					float px = p[0] - ax, py = p[1] - ay;
					float t = (px * ex + py * ey) / (length * length);
					float off = Math.abs(px * ey - py * ex) / length;
					if (off > ON_EDGE || t * length < IN_EDGE || (1 - t) * length < IN_EDGE)
						continue;
					if (Math.abs(p[2] - (az + t * ez)) > EDGE_STEP)
						continue;
					boolean known = false;
					for (float[] f : found)
						known |= Math.abs(f[0] - t) * length < IN_EDGE;
					if (!known)
						found.add(new float[] { t, p[0], p[1], p[2] });
				}
		found.sort((f, g) -> Float.compare(f[0], g[0]));
		return found;
	}

	/**
	 * The grid's cell (1 m) a place is in.
	 *
	 * @param x the place's x, m
	 * @param y the place's y, m
	 * @return the cell's key
	 */
	private static long cell(float x, float y)
	{
		return ((long) Math.floor(x)) * 1000003L + (long) Math.floor(y);
	}

	/**
	 * A triangle's area in plan, from three of a strip's points.
	 *
	 * @param s the strip
	 * @param a the triangle's first point
	 * @param b its second
	 * @param c its third
	 * @return twice its area, positive when its points go anticlockwise
	 */
	private static float area(Strip s, int a, int b, int c)
	{
		return (s.x(b) - s.x(a)) * (s.y(c) - s.y(a)) - (s.x(c) - s.x(a)) * (s.y(b) - s.y(a));
	}

	/**
	 * Adds a triangle.
	 *
	 * @param triangles the triangles so far, three points each
	 * @param a its first point
	 * @param b its second
	 * @param c its third
	 */
	private static void add(List<Integer> triangles, int a, int b, int c)
	{
		triangles.add(a);
		triangles.add(b);
		triangles.add(c);
	}

	/** the strips in the order trackgen makes them; empty ones are left out */
	public final List<Strip>	strips	= new ArrayList<Strip>();
	/** the terrain file shown with the track (see terrain()), or null when it wasn't asked for or isn't there */
	public File					terrainFile;
	/** the object files shown with the track (see objects()); empty when they weren't asked for or aren't there */
	public final List<File>		objectFiles	= new ArrayList<File>();
	/** object files that are there but not from trackgen's last run (see findObjects), so not shown */
	public final List<File>		oldObjectFiles	= new ArrayList<File>();
	/** whether the terrain or objects are still being read (see setLoadedListener): shown once they are */
	public boolean				loading;
	/** the terrain or object files that are there but couldn't be read, and why */
	public final Map<File, String>	unreadableFiles	= new java.util.LinkedHashMap<File, String>();
	/**
	 * the OpenStreetMap buildings shown (see Buildings3D): how many and where their ground
	 * is from, or why there are none; null when they weren't asked for
	 */
	public String				buildingsNote;
	/** the OpenStreetMap trees shown (see Trees3D): how many and where their ground is from; null when not shown */
	public String				treesNote;

	protected final GameTrack	track;
	/** the track's game, data and folders: the editor's window, or the checker's (no window) */
	protected final TrackContext	trackContext;

	// trackgen's state
	protected Strip				current;
	protected Part				part;
	protected String			curTexture;
	protected String			curSurface;
	protected String			curRaceline;
	// the raceline texture of each texture, for the games that tell textures apart by their name only
	private final Map<String, String>	racelineOfTexture	= new HashMap<String, String>();
	/** whether the road has the raceline layer a raceline export gives it */
	protected boolean			racelineLayer;
	protected String			curTextureKey;
	protected int				curTexId, prevTexId;
	protected boolean			curDoubleSided, prevDoubleSided;
	// making a fence's two faces
	protected boolean			curBackToBack;
	// a texture that doesn't repeat
	protected boolean			curClamp;
	protected boolean			startNeeded;
	protected int				curTexType;
	protected boolean			curTexLink;
	protected float				curTexOffset;
	protected float				curTexSize;
	private final Map<String, Integer>	textureIds	= new HashMap<String, Integer>();

	protected TrackScene(GameTrack track, TrackContext trackContext)
	{
		this.track = track;
		this.trackContext = trackContext;
	}

	/**
	 * @param raceline with the raceline layer a raceline export adds to the road
	 * @return the open track's scene as its game's trackgen makes it, or null when there's no track
	 */
	public static TrackScene build(EditorFrame editorFrame, boolean raceline)
	{
		return build(editorFrame, raceline, false, false);
	}

	/**
	 * @param raceline with the raceline layer a raceline export adds to the road
	 * @param terrain with the terrain trackgen made last (see terrain())
	 * @param objects with the objects trackgen placed last (see objects())
	 * @return the open track's scene as its game's trackgen makes it, or null when there's no track
	 */
	public static TrackScene build(EditorFrame editorFrame, boolean raceline, boolean terrain, boolean objects)
	{
		return build(editorFrame, raceline, terrain, objects, false);
	}

	/**
	 * @param buildings with OpenStreetMap's buildings around the track, as boxes (see Buildings3D)
	 * @return the open track's scene as its game's trackgen makes it, or null when there's no track
	 */
	public static TrackScene build(EditorFrame editorFrame, boolean raceline, boolean terrain, boolean objects, boolean buildings)
	{
		return build(editorFrame, raceline, terrain, objects, buildings, false);
	}

	/** @param trees with OpenStreetMap's trees around the track (see Trees3D) */
	public static TrackScene build(EditorFrame editorFrame, boolean raceline, boolean terrain, boolean objects, boolean buildings, boolean trees)
	{
		TrackScene scene = generated(editorFrame, raceline);
		if (scene == null)
			return null;
		GameTrack track = scene.track;
		forgetCached(trackFolder());
		if (terrain)
			scene.terrain();
		if (objects)
			scene.objects();
		if (buildings)
		{
			Buildings3D.Result shown = Buildings3D.build(editorFrame, track);
			scene.strips.addAll(shown.strips);
			scene.buildingsNote = shown.note;
		}
		if (trees)
		{
			Trees3D.Result shown = Trees3D.build(editorFrame, track);
			scene.strips.addAll(shown.strips);
			scene.treesNote = shown.note;
		}
		// trackgen skips objects that aren't triangles
		scene.strips.removeIf(s -> s.size() < 3);
		return scene;
	}

	/**
	 * The track's scene as its game's trackgen makes it, without the terrain,
	 * objects, buildings or trees, which only the editor's window shows: for any
	 * track context, one with no window too (the checker's, tests)
	 *
	 * @param raceline with the raceline layer a raceline export adds to the road
	 * @return the scene, or null when there's no track
	 */
	public static TrackScene build(TrackContext trackContext, boolean raceline)
	{
		TrackScene scene = generated(trackContext, raceline);
		if (scene == null)
			return null;
		scene.strips.removeIf(s -> s.size() < 3);
		return scene;
	}

	/** @return the track's scene as generate() makes it, or null when there's no track */
	private static TrackScene generated(TrackContext trackContext, boolean raceline)
	{
		GameTrack track = GameTrack.build(trackContext);
		if (track == null)
			return null;
		TrackScene scene = track.game == GameType.TORCS ? new SceneTorcs(track, trackContext) : new SceneCsrSd(track, trackContext);
		scene.racelineLayer = raceline;
		scene.generate();
		return scene;
	}

	protected abstract void generate();

	protected static final float	LG_STEP_MAX	= 50.0f;

	/**
	 * The main track, as all three trackgens make it, with its raceline layer: trackgen -r
	 * makes the road again with each surface's raceline texture, its u in road widths and its
	 * v moved across by the racing line, and accc adds it to the road as a second texture.
	 */
	protected void mainTrack()
	{
		int lanes = roadLanes();
		if (lanes > 1)
		{
			// CSR, experimental: the road in lanes, so its texture isn't bent where its width changes
			TerrainGeneration terrain = trackContext.getTerrainGeneration();
			mainTrackLanes(lanes, TerrainGeneration.STEP_SPACING_EACH_LINE.equals(terrain.getStepSpacing()),
				terrain.getMinStep() > 0 ? terrain.getMinStep() : 0,
				TerrainGeneration.TEXTURE_ALONG_EACH_LINE.equals(terrain.getTextureAlong()));
			return;
		}
		part = Part.ROAD;
		prevTexId = 0;
		startNeeded = true;
		float running = 0;
		float texMaxT = 0;
		RaceLine raceLine = racelineLayer ? raceLine() : null;
		MainTrack main = trackContext.getTrackData().getMainTrack();
		double scale = Double.isNaN(main.getRacelineWidthscale()) ? 1.0 : main.getRacelineWidthscale();
		float rlOffset = (float) ((1.0 - 1.0 / scale) / 2.0);
		for (int i = 0; i < track.segs.size(); i++)
		{
			GameTrack.Seg seg = track.segs.get(i);
			checkDispList(seg.surface, "tkMn", i, seg.lgfromstart);
			float curTexSeg = (curTexLink ? seg.lgfromstart : 0) + curTexOffset;
			float texLen = curTexSeg / curTexSize;
			// the raceline layer's texture is a road width long
			float rlTexLen = curTexSeg / seg.width;
			if (startNeeded || running > LG_STEP_MAX)
			{
				newDispList(false, "tkMn", i);
				running = 0;
				texMaxT = texMaxT(GameTrack.width(seg, 0));
				roadPoint(texLen, texV(seg, 0, GameTrack.width(seg, 0), 1, texMaxT), seg.vertex[GameTrack.TR_SL], raceLine, rlTexLen, seg.lgfromstart, true, scale, rlOffset);
				roadPoint(texLen, texV(seg, 0, 0, 0, texMaxT), seg.vertex[GameTrack.TR_SR], raceLine, rlTexLen, seg.lgfromstart, false, scale, rlOffset);
			}
			float texStep = texStep(seg, seg);
			float rlTexStep = texStep * curTexSize / seg.width;
			for (float ts : steps(seg, seg))
			{
				texLen += texStep;
				rlTexLen += rlTexStep;
				float lg = seg.lgfromstart + (seg.type == GameTrack.TR_STR ? ts : ts * seg.radius);
				// variable track width: the road's width where the point is
				float w = GameTrack.width(seg, ts);
				if (seg.startWidth != seg.endWidth)
					texMaxT = texMaxT(w);
				roadPoint(texLen, texV(seg, ts, w, 1, texMaxT), point(seg, ts, w), raceLine, rlTexLen, lg, true, scale, rlOffset);
				roadPoint(texLen, texV(seg, ts, 0, 0, texMaxT), point(seg, ts, 0), raceLine, rlTexLen, lg, false, scale, rlOffset);
			}
			texLen = (curTexSeg + seg.length) / curTexSize;
			rlTexLen = (curTexSeg + seg.length) / seg.width;
			if (seg.startWidth != seg.endWidth)
				texMaxT = texMaxT(GameTrack.width(seg, endToStart(seg)));
			float end = endToStart(seg);
			roadPoint(texLen, texV(seg, end, GameTrack.width(seg, end), 1, texMaxT), seg.vertex[GameTrack.TR_EL], raceLine, rlTexLen, seg.lgfromstart + seg.length, true, scale, rlOffset);
			roadPoint(texLen, texV(seg, end, 0, 0, texMaxT), seg.vertex[GameTrack.TR_ER], raceLine, rlTexLen, seg.lgfromstart + seg.length, false, scale, rlOffset);
			startNeeded = false;
			running += seg.length;
		}
	}

	/**
	 * CSR, experimental: how many lanes the road is built in (Terrain Generation's "road
	 * lanes"), or 1 when it's built as trackgen always has, a strip between its two edges.
	 * The texture is stretched over each triangle on its own, so where the edges spread
	 * apart a line painted along the road (the center line, the asphalt's grain) runs
	 * parallel to one edge in one triangle and to the other in the next, and zigzags.
	 * Lanes, each between two fractions of the width, put points across the road; their
	 * edges are lines of the texture, so a line painted on one stays straight, and with
	 * an even number the middle is one of them.
	 */
	protected int roadLanes()
	{
		if (!trackContext.getCarsSportsRacing())
			return 1;
		int lanes = trackContext.getTerrainGeneration().getRoadLanes();
		return lanes == Integer.MAX_VALUE || lanes < 2 ? 1 : Math.min(lanes, TerrainGeneration.MAX_ROAD_LANES);
	}

	/**
	 * The main track in lanes (see roadLanes), each between two lines across the road, at
	 * fractions of its width from its right edge: 0 and 1 are its edges. Every line has a
	 * point where trackgen has the road's edges' (each segment's ends and its steps
	 * between), worked out once for the track and shared by the two lanes either side, so
	 * they meet without a seam. The road's edges keep all of them, as its borders and sides
	 * share them; a line between lanes leaves out those too close together: with
	 * stepSpacing "each line" closer than the outside edge's are (so the inside of a turn
	 * isn't crowded), and closer than minStep. Each lane's triangles zip its two lines
	 * together, going on along whichever is behind. A lane's run of triangles starts again
	 * where a strip of trackgen's would (LG_STEP_MAX) and where the texture or its mapping
	 * changes, with every line's point there. With alongEachLine the texture's u comes from
	 * each line's own length from the track's start, else from the center line's, as
	 * trackgen has it.
	 */
	private void mainTrackLanes(int lanes, boolean eachLine, double minStep, boolean alongEachLine)
	{
		int segCount = track.segs.size();
		// the places along the track every line has a point at: each segment's start and its
		// steps, and the last one's end
		List<int[]> stationSeg = new ArrayList<int[]>();
		List<Float> stationTs = new ArrayList<Float>();
		int[] firstStation = new int[segCount + 1];
		// how far apart the outside edge's points are in each segment, m
		double[] outsideSpacing = new double[segCount];
		for (int i = 0; i < segCount; i++)
		{
			GameTrack.Seg seg = track.segs.get(i);
			float[] steps = steps(seg, seg);
			firstStation[i] = stationTs.size();
			stationSeg.add(new int[] { i });
			stationTs.add(0f);
			for (float ts : steps)
			{
				stationSeg.add(new int[] { i });
				stationTs.add(ts);
			}
			outsideSpacing[i] = Math.max(lineLength(seg, 0), lineLength(seg, 1)) / (steps.length + 1);
		}
		firstStation[segCount] = stationTs.size();
		stationSeg.add(new int[] { segCount - 1 });
		stationTs.add(endToStart(track.segs.get(segCount - 1)));
		int stations = stationTs.size();

		// each line's points at the places, and how far along it each is from the track's start
		float[][][] points = new float[lanes + 1][stations][];
		double[][] fromStart = new double[lanes + 1][stations];
		for (int k = 0; k <= lanes; k++)
		{
			for (int j = 0; j < stations; j++)
			{
				int i = stationSeg.get(j)[0];
				GameTrack.Seg seg = track.segs.get(i);
				float ts = stationTs.get(j);
				// the track's end is its start, to the bit
				if (j == stations - 1)
					points[k][j] = points[k][0];
				else if (ts == 0 && (k == 0 || k == lanes))
					points[k][j] = seg.vertex[k == 0 ? GameTrack.TR_SR : GameTrack.TR_SL];
				else
					points[k][j] = point(seg, ts, laneToRight(seg, ts, k, lanes));
				if (j > 0)
					fromStart[k][j] = fromStart[k][j - 1] + Math.hypot(points[k][j][0] - points[k][j - 1][0], points[k][j][1] - points[k][j - 1][1]);
			}
		}

		// where a run of triangles starts again: lanes' strips start where trackgen's would,
		// and a texture that changes, or doesn't go on from the last segment's, starts again
		boolean[] runStarts = new boolean[segCount];
		float running = 0;
		for (int i = 0; i < segCount; i++)
		{
			GameTrack.Seg seg = track.segs.get(i);
			Surface surface = seg.surface == null ? null : RoadTexture.findSurface(trackContext, seg.surface);
			String link = surface == null ? null : surface.getTextureLinkWithPrevious();
			boolean linked = (link == null || link.equals("yes")) && !(surface != null && "yes".equals(surface.getTextureStartOnBoundary()));
			boolean sameSurface = i > 0 && java.util.Objects.equals(seg.surface, track.segs.get(i - 1).surface);
			runStarts[i] = i == 0 || !sameSurface || !linked || running > LG_STEP_MAX;
			if (runStarts[i])
				running = 0;
			running += seg.length;
		}

		// which of each line's points it keeps: all on the road's edges and where a run starts
		// or ends; between lanes, none closer than the spacing asks
		boolean[][] keep = new boolean[lanes + 1][stations];
		for (int k = 0; k <= lanes; k++)
		{
			double last = 0;
			for (int j = 0; j < stations; j++)
			{
				int i = stationSeg.get(j)[0];
				boolean runEdge = j == stations - 1 || (stationTs.get(j) == 0 && runStarts[i]) || (j + 1 < stations && stationTs.get(j + 1) == 0 && runStarts[stationSeg.get(j + 1)[0]]);
				double spacing = Math.max(eachLine ? outsideSpacing[i] * 0.999 : 0, minStep);
				keep[k][j] = k == 0 || k == lanes || runEdge || fromStart[k][j] - last >= spacing;
				if (keep[k][j])
					last = fromStart[k][j];
			}
		}

		part = Part.ROAD;
		RaceLine raceLine = racelineLayer ? raceLine() : null;
		MainTrack main = trackContext.getTrackData().getMainTrack();
		double scale = Double.isNaN(main.getRacelineWidthscale()) ? 1.0 : main.getRacelineWidthscale();
		float rlOffset = (float) ((1.0 - 1.0 / scale) / 2.0);
		for (int lane = 0; lane < lanes; lane++)
		{
			String name = "tkMnL" + lane + "_";
			prevTexId = 0;
			startNeeded = true;
			Map<Strip, List<Integer>> triangles = new IdentityHashMap<Strip, List<Integer>>();
			int runStart = 0;
			while (runStart < segCount)
			{
				int runEnd = runStart + 1;
				while (runEnd < segCount && !runStarts[runEnd])
					runEnd++;
				GameTrack.Seg first = track.segs.get(runStart);
				checkDispList(first.surface, name, runStart, first.lgfromstart);
				newDispList(false, name, runStart);
				int before = current.size();
				int[] counts = new int[2];
				List<Integer> sideIndices = new ArrayList<Integer>();
				// the lane's left line, then its right, from the run's first place to its last
				for (int side = 0; side < 2; side++)
				{
					int k = side == 0 ? lane + 1 : lane;
					for (int j = firstStation[runStart]; j <= firstStation[runEnd]; j++)
					{
						if (!keep[k][j])
							continue;
						// the run's last place is the next one's first: its texture goes on from this run's
						int i = j == firstStation[runEnd] ? runEnd - 1 : stationSeg.get(j)[0];
						GameTrack.Seg seg = track.segs.get(i);
						float ts = j == firstStation[runEnd] ? endToStart(seg) : stationTs.get(j);
						stationPoint(seg, ts, (float) k / lanes, laneToRight(seg, ts, k, lanes), points[k][j], fromStart[k][j],
							fromStart[k][j] - fromStart[k][firstStation[runStart]], alongEachLine, raceLine, scale, rlOffset);
						sideIndices.add(j);
						counts[side]++;
					}
				}
				// the points are all there unless the surface has no texture (setPoint adds none then)
				if (current.size() == before + counts[0] + counts[1])
				{
					List<Integer> list = triangles.get(current);
					if (list == null)
						triangles.put(current, list = new ArrayList<Integer>());
					int l = before, r = before + counts[0], lEnd = r - 1, rEnd = r + counts[1] - 1;
					// as a strip's triangles turn: left, right, next left; next left, right, next right
					while (l < lEnd || r < rEnd)
					{
						boolean nextLeft = r >= rEnd || (l < lEnd && sideIndices.get(l + 1 - before) <= sideIndices.get(r + 1 - before));
						// where a line has fewer points than the next one on a tight turn, going on
						// along the one that's further along can fold a triangle over: go on along the
						// other then
						if (l < lEnd && r < rEnd && !facesUp(current, l, r, nextLeft ? l + 1 : r + 1) && facesUp(current, l, r, nextLeft ? r + 1 : l + 1))
							nextLeft = !nextLeft;
						list.add(l);
						list.add(r);
						list.add(nextLeft ? ++l : ++r);
					}
				}
				startNeeded = false;
				runStart = runEnd;
			}
			for (Map.Entry<Strip, List<Integer>> entry : triangles.entrySet())
				entry.getKey().triangleList = triangleArray(entry.getValue());
		}
	}

	/** @return whether a lane's triangle left, right, next is wound as the road's are (not folded over), seen from above */
	private static boolean facesUp(Strip strip, int left, int right, int next)
	{
		double ax = strip.x(right) - strip.x(left), ay = strip.y(right) - strip.y(left);
		double bx = strip.x(next) - strip.x(left), by = strip.y(next) - strip.y(left);
		return ax * by - ay * bx > 0;
	}

	/** How long a line across the road, fraction of its width from its right edge, is in a segment, m. */
	private double lineLength(GameTrack.Seg seg, float fraction)
	{
		final int pieces = 16;
		float total = endToStart(seg);
		double length = 0;
		float[] last = null;
		for (int j = 0; j <= pieces; j++)
		{
			float ts = total * j / pieces;
			float[] xy = GameTrack.local2Global(seg, ts, fraction * GameTrack.width(seg, ts));
			if (last != null)
				length += Math.hypot(xy[0] - last[0], xy[1] - last[1]);
			last = xy;
		}
		return length;
	}

	/**
	 * A lane's point p, ts along seg on the line fraction of the road's width from its right
	 * edge (see mainTrackLanes). Its texture's u is the center line's length, as trackgen
	 * has it, or with alongEachLine the line's own: lineFromStart from the track's start
	 * when the texture goes on from segment to segment, else runLength from where the run of
	 * triangles starts (which is then the segment's start).
	 */
	private void stationPoint(GameTrack.Seg seg, float ts, float fraction, float toRight, float[] p, double lineFromStart, double runLength,
		boolean alongEachLine, RaceLine raceLine, double scale, float rlOffset)
	{
		float curTexSeg = (curTexLink ? seg.lgfromstart : 0) + curTexOffset;
		float along = ts == endToStart(seg) ? seg.length : seg.type == GameTrack.TR_STR ? ts : ts * seg.radius;
		double u = alongEachLine ? (curTexLink ? lineFromStart : runLength) + curTexOffset : curTexSeg + along;
		float texMaxT = texMaxT(seg.startWidth != seg.endWidth ? GameTrack.width(seg, ts) : GameTrack.width(seg, 0));
		lanePoint((float) (u / curTexSize), texV(seg, ts, toRight, fraction, texMaxT), fraction, p, raceLine, (curTexSeg + along) / seg.width,
			seg.lgfromstart + along, scale, rlOffset);
	}

	/**
	 * @return how far line k of a road in lanes is from the road's right edge, ts along
	 *         seg: with an even number of lanes, half of them share out the right half
	 *         and half the left, so the middle line is the center line (with variable
	 *         track width it needn't be halfway between the edges, and a line painted
	 *         down the middle of the texture stays on it); with an odd number, at even
	 *         fractions of the width
	 */
	private static float laneToRight(GameTrack.Seg seg, float ts, int k, int lanes)
	{
		float width = GameTrack.width(seg, ts);
		if (k == 0)
			return 0;
		if (k == lanes)
			return width;
		if (lanes % 2 != 0)
			return width * k / lanes;
		int half = lanes / 2;
		float right = Math.max(0, Math.min(width, GameTrack.centerToRight(seg, ts)));
		return k <= half ? right * k / half : right + (width - right) * (k - half) / half;
	}

	/**
	 * @return the texture's v toRight from the road's right edge (fraction of the way
	 *         across for a lane's line). A continuous texture's is measured from the
	 *         center line, as if the road were the Main Track's width either side of it,
	 *         so where the halves change the tiles stay put along the center line
	 *         instead of moving with the right edge (on a road of the Main Track's width
	 *         either side of its center line it's 0 at the right edge, as it's always
	 *         been). A discrete one's tiles run edge to edge: fraction of its tiles across
	 *         (the middle on the center line with lanes; see laneToRight).
	 */
	protected float texV(GameTrack.Seg seg, float ts, float toRight, float fraction, float texMaxT)
	{
		if (curTexType != 1)
			return fraction * texMaxT;
		float half = (float) (trackContext.getTrackData().getMainTrack().getValidWidth() / 2);
		return (toRight - GameTrack.centerToRight(seg, ts) + half) / curTexSize;
	}

	/**
	 * A lane's point, fraction of the road's width from its right edge: the texture's
	 * v, and the raceline layer's that fraction across, as roadPoint has them at the edges.
	 */
	private void lanePoint(float u, float v, float fraction, float[] p, RaceLine raceLine, float rlU, float lg, double scale, float rlOffset)
	{
		int before = current.size();
		setPoint(u, v, p, 0);
		if (raceLine != null && current.size() > before)
		{
			float rlto = (float) (raceLine.textureOffset(lg) / scale);
			current.setRaceline(before, rlU, rlOffset + fraction * (1.0f - 2.0f * rlOffset) + rlto);
		}
	}

	private void roadPoint(float u, float v, float[] p, RaceLine raceLine, float rlU, float lg, boolean left, double scale, float rlOffset)
	{
		int before = current.size();
		setPoint(u, v, p, 0);
		if (raceLine != null && current.size() > before)
		{
			float rlto = (float) (raceLine.textureOffset(lg) / scale);
			current.setRaceline(before, rlU, left ? 1.0f - rlOffset + rlto : rlOffset + rlto);
		}
	}

	/** @return whether a surface of the open track's road names a raceline texture */
	public static boolean namesRaceline(TrackContext trackContext)
	{
		if (trackContext.getTrackData() == null || trackContext.getTrackData().getSegments() == null)
			return false;
		for (utils.circuit.Segment segment : trackContext.getTrackData().getSegments())
		{
			Surface surface = RoadTexture.findSurface(trackContext, segment.getValidSurface(trackContext));
			if (surface != null && surface.getRacelineName() != null && !surface.getRacelineName().isEmpty())
				return true;
		}
		return false;
	}

	// the last racing line: it only changes with the road's shape, and takes a while on a long track
	private static RaceLine		lastRaceLine;
	private static long			lastRaceLineKey;

	private RaceLine raceLine()
	{
		MainTrack main = trackContext.getTrackData().getMainTrack();
		double ext = Double.isNaN(main.getRacelineExt()) ? 2.0 : main.getRacelineExt();
		double in = Double.isNaN(main.getRacelineInt()) ? 2.0 : main.getRacelineInt();
		long key = Double.doubleToLongBits(ext) * 31 + Double.doubleToLongBits(in);
		for (GameTrack.Seg seg : track.segs)
		{
			key = key * 31 + seg.type;
			key = key * 31 + Float.floatToIntBits(seg.length);
			key = key * 31 + Float.floatToIntBits(seg.radius);
			for (float[] v : seg.vertex)
				key = (key * 31 + Float.floatToIntBits(v[0])) * 31 + Float.floatToIntBits(v[1]);
		}
		synchronized (TrackScene.class)
		{
			if (lastRaceLine == null || lastRaceLineKey != key)
			{
				lastRaceLine = new RaceLine(track, ext, in);
				lastRaceLineKey = key;
			}
			return lastRaceLine;
		}
	}

	protected boolean torcs()
	{
		return track.game == GameType.TORCS;
	}

	/** NEWDISPLIST: a new strip, or a new texture for an empty one; texchange asks for a new start. */
	protected void newDispList(boolean texchange, String name, int id)
	{
		startNeeded = texchange;
		if (current != null && current.size() == 0)
		{
			// trackgen keeps the empty object, with its name
			current.texture = curTexture;
			current.surface = curSurface;
			current.racelineTexture = racelineLayer && part == Part.ROAD ? curRaceline : null;
			current.doubleSided = curDoubleSided;
			current.clamp = curClamp;
			current.part = part;
			return;
		}
		current = new Strip();
		current.name = name + id;
		current.texture = curTexture;
		current.surface = curSurface;
		current.racelineTexture = racelineLayer && part == Part.ROAD ? curRaceline : null;
		current.doubleSided = curDoubleSided;
		current.clamp = curClamp;
		current.part = part;
		strips.add(current);
	}

	/** SETPOINT: a point of the current strip; nothing when the texture has no name. */
	protected void setPoint(float u, float v, float x, float y, float z)
	{
		if (curTexture == null || curTexture.isEmpty())
			return;
		if (curBackToBack)
			current.backToBack = true;
		current.add(u, v, x, y, z);
	}

	protected void setPoint(float u, float v, float[] vertex, float zAdd)
	{
		setPoint(u, v, vertex[0], vertex[1], vertex[2] + zAdd);
	}

	/**
	 * CSR: where pit 1 starts, from the start line, m, and the pits' length; 0 when
	 * it has none. A pit box surface's texture (see pitBox) is drawn one tile a pit
	 * from there, as trackgen draws it (isPitBoxSurface)
	 */
	protected float		pitTexStart, pitTexLen;
	/** whether the last checkDispList started its list's texture again at pit 1 */
	protected boolean	pitRestart;

	/**
	 * @return whether a surface's texture is a pit box's ("asphalt-pits",
	 *         "concrete-pits", "road1-pits"...): a picture of one pit, which CSR's
	 *         trackgen lines up with the pit doors
	 */
	public static boolean pitBox(String surfaceName)
	{
		return surfaceName != null && surfaceName.endsWith("-pits");
	}

	/**
	 * CHECKDISPLIST: the surface's texture and mapping, with a new strip when the
	 * texture changes or has to start again (a pit box's at pit 1).
	 */
	protected void checkDispList(String surfaceName, String name, int id, float off)
	{
		Surface surface = surfaceName == null ? null : RoadTexture.findSurface(trackContext, surfaceName);
		String texture = text(surface == null ? null : surface.getTextureName(), torcs() ? "tr-asphalt.rgb" : "tr-asphalt.png");
		String bump = text(surface == null ? null : surface.getBumpName(), "");
		String raceline = text(surface == null ? null : surface.getRacelineName(), torcs() ? "" : "raceline.png");
		// TORCS tells textures apart by all three names, the others by the texture's
		String key = torcs() ? texture + "\n" + bump + "\n" + raceline : texture;
		curTexId = textureId(key);
		curTexture = texture;
		curSurface = surfaceName;
		// the raceline layer's texture: the surface's "raceline name", which Speed Dreams and CSR make
		// raceline.png when it has none and TORCS leaves empty (no layer). Speed Dreams and CSR tell
		// textures apart by their name only, so a texture keeps the raceline of the first surface it
		// is seen with; TORCS tells them apart by all three names (above)
		String layer = surface == null || surface.getRacelineName() == null ? (torcs() ? "" : "raceline.png") : surface.getRacelineName();
		if (!torcs())
		{
			if (!racelineOfTexture.containsKey(texture))
				racelineOfTexture.put(texture, layer);
			layer = racelineOfTexture.get(texture);
		}
		curRaceline = layer.isEmpty() ? null : layer;
		boolean surfaceChange = !torcs() && curDoubleSided != prevDoubleSided;
		// a pit box texture starts again at pit 1 (and nowhere else, see below)
		boolean pitTex = pitTexLen > 0 && pitBox(surfaceName);
		pitRestart = pitTex && off == pitTexStart;
		if (curTexId != prevTexId || surfaceChange || startNeeded || pitRestart)
		{
			String type = surface == null ? null : surface.getTextureType();
			curTexType = type == null || type.equals("continuous") ? 1 : 0;
			String link = surface == null ? null : surface.getTextureLinkWithPrevious();
			curTexLink = link == null || link.equals("yes");
			curTexOffset = surface != null && "yes".equals(surface.getTextureStartOnBoundary()) ? -off : 0;
			curTexSize = surface == null || Double.isNaN(surface.getTextureSize()) ? 20 : (float) surface.getTextureSize();
			if (pitTex)
			{
				// one tile a pit, from pit 1 on; before it counted back from it round the track
				curTexLink = true;
				curTexSize = pitTexLen;
				curTexOffset = -pitTexStart + (off < pitTexStart ? track.length() : 0);
			}
			prevTexId = curTexId;
			prevDoubleSided = curDoubleSided;
			newDispList(true, name, id);
		}
	}

	/** SETTEXTURE's texture id: one for each texture the game tells apart */
	private int textureId(String key)
	{
		Integer known = textureIds.get(key);
		if (known == null)
		{
			known = textureIds.size() + 1;
			textureIds.put(key, known);
		}
		return known;
	}

	/** CHECKDISPLIST2: a texture named without its extension, which is .rgb in TORCS and .png in the others. */
	protected void checkDispList2(String texture, String name, int id)
	{
		checkDispList3(texture + (torcs() ? ".rgb" : ".png"), name, id);
	}

	/**
	 * CHECKDISPLIST3: a texture file without a bump map or raceline, with a new strip
	 * when the texture changes, and in TORCS also when a start is needed.
	 */
	protected void checkDispList3(String texture, String name, int id)
	{
		curTexId = textureId(torcs() ? texture + "\n\n" : texture);
		curTexture = texture;
		curSurface = null;
		curRaceline = null;
		if (curTexId != prevTexId || torcs() && startNeeded)
		{
			prevTexId = curTexId;
			newDispList(true, name, id);
		}
	}

	/**
	 * The bridges TORCS's trackgen builds where the track crosses itself, after the
	 * rest of the track: objects made of triangles.
	 */
	protected void crossings()
	{
		TrackCrossing crossing = new TrackCrossing(track, trackContext);
		for (TrackCrossing.Geometry geometry : crossing.crossings)
		{
			for (TrackCrossing.CrossingObject object : geometry.objects())
			{
				if (object.triangles.isEmpty())
					continue;
				Strip strip = new Strip();
				strip.name = object.name;
				strip.texture = object.texture;
				strip.part = Part.CROSSING;
				for (double[] v : object.vertices)
					strip.add((float) v[3], (float) v[4], (float) v[0], (float) v[1], (float) v[2]);
				int[] triangles = new int[object.triangles.size() * 3];
				for (int i = 0; i < object.triangles.size(); i++)
					System.arraycopy(object.triangles.get(i), 0, triangles, i * 3, 3);
				strip.triangleList = triangles;
				strips.add(strip);
			}
		}
	}

	/** What trackgen adds after the barriers: the turn marks, the start bridge and the pit buildings. */
	protected void furniture()
	{
		curDoubleSided = false;
		// a sign's front and back are in the same place facing opposite ways, as a fence's faces
		curBackToBack = true;
		turnMarks();
		curBackToBack = false;
		// as trackgen -nb, when the project leaves it out (Properties > Terrain)
		if (Properties.getInstance().isStartBridge() || !trackContext.getGameType().hasNoBridgeTrackgen())
			startBridge();
		pitBuildings();
		pitDoors();
		trackLights();
	}

	/**
	 * The start lights: not trackgen's, the game adds them when a race starts.
	 * Each is a two-sided rectangle standing between its two corners, at the
	 * game's coordinates. They show lit, and go on and off as in a race when
	 * driving from the grid. Only Speed Dreams and CSR have
	 * them, and only the roles they know are drawn.
	 */
	private void trackLights()
	{
		if (!trackContext.getGameType().hasSpeedDreamsExtensions())
			return;
		// the corners are in the game's coordinates, moved to start at 0
		float[] origin = null;
		int k = 0;
		for (TrackLight light : trackContext.getTrackData().getTrackLights())
		{
			String role = light.getRole();
			if (role == null || !(role.equals("st_red") || role.equals("st_green") || role.equals("st_green_st") || role.equals("st_yellow")))
				continue;
			if (origin == null)
				origin = track.gameOrigin();
			float x1 = origin[0] + (float) orDefault(light.getTopLeftX(), 0), y1 = origin[1] + (float) orDefault(light.getTopLeftY(), 0), z1 = origin[2] + (float) orDefault(light.getTopLeftZ(), 0);
			float x2 = origin[0] + (float) orDefault(light.getBottomRightX(), 0), y2 = origin[1] + (float) orDefault(light.getBottomRightY(), 0), z2 = origin[2] + (float) orDefault(light.getBottomRightZ(), 0);
			Strip strip = new Strip();
			strip.name = "light " + (light.getName() != null ? light.getName() : String.valueOf(k + 1));
			k++;
			strip.part = Part.TRACK_LIGHT;
			strip.doubleSided = true;
			strip.clamp = true;
			strip.color = new float[] { (float) orDefault(light.getRed(), 1), (float) orDefault(light.getGreen(), 1), (float) orDefault(light.getBlue(), 1) };
			// the game loads the texture from its data folder
			strip.texture = lightTexture(light.getTextureOn());
			strip.textureOff = lightTexture(light.getTextureOff());
			strip.lightRole = role;
			strip.lightIndex = light.getIndex() == Integer.MAX_VALUE ? 0 : light.getIndex();
			// as the game makes it: down the top left edge, then the bottom right one
			strip.add(0, 0, x1, y1, z1);
			strip.add(0, 1, x1, y1, z2);
			strip.add(1, 0, x2, y2, z1);
			strip.add(1, 1, x2, y2, z2);
			strips.add(strip);
		}
	}

	/**
	 * The turn marks: a sign for each of a segment's marks, that many meters before
	 * it, outside the turn, with its back.
	 */
	private void turnMarks()
	{
		part = Part.TURN_MARK;
		TurnMarks marks = trackContext.getTrackData().getGraphic().getTurnMarks();
		float tmWidth = (float) orDefault(marks.getWidth(), TurnMarks.DEFAULT_WIDTH);
		float tmHeight = (float) orDefault(marks.getHeight(), TurnMarks.DEFAULT_HEIGHT);
		float tmVSpace = (float) orDefault(marks.getVerticalSpace(), TurnMarks.DEFAULT_VERTICAL_SPACE);
		float tmHSpace = (float) orDefault(marks.getHorizontalSpace(), TurnMarks.DEFAULT_HORIZONTAL_SPACE);
		float trackLength = track.length();
		for (GameTrack.Seg seg : track.segs)
		{
			if (seg.marks == null)
				continue;
			for (int mark : seg.marks)
			{
				// the segment that far before it
				float lgfs = seg.lgfromstart - mark;
				if (lgfs < 0)
					lgfs += trackLength;
				GameTrack.Seg mseg = track.segs.get(0);
				for (GameTrack.Seg s : track.segs)
				{
					if (lgfs >= s.lgfromstart && lgfs < s.lgfromstart + s.length)
					{
						mseg = s;
						break;
					}
				}
				String texture;
				float toRight;
				float toStart = lgfs - mseg.lgfromstart;
				if (mseg.type != GameTrack.TR_STR)
					toStart = toStart / mseg.radius;
				if (seg.type == GameTrack.TR_RGT)
				{
					texture = "turn" + mark + "R";
					// the track's width where the mark is (variable track width)
					toRight = GameTrack.width(mseg, toStart) + tmHSpace + tmWidth;
				}
				else
				{
					texture = "turn" + mark + "L";
					toRight = -tmHSpace;
				}
				float[] xy = GameTrack.local2Global(mseg, toStart, toRight);
				float x = xy[0], y = xy[1];
				float z = tmVSpace + track.shapeL(mseg, toStart, toRight);
				float[] n;
				if (seg.type == GameTrack.TR_LFT)
				{
					n = GameTrack.sideNormal(mseg, x, y, GameTrack.TR_RGT);
					n[0] = -n[0];
					n[1] = -n[1];
				}
				else
				{
					n = GameTrack.sideNormal(mseg, x, y, GameTrack.TR_LFT);
				}
				float x2 = x + tmWidth * n[0], y2 = y + tmWidth * n[1];
				checkDispList2(texture, "TuMk", mseg.id);
				setPoint(0.0f, 0.0f, x, y, z);
				setPoint(1.0f, 0.0f, x2, y2, z);
				setPoint(0.0f, 1.0f, x, y, z + tmHeight);
				setPoint(1.0f, 1.0f, x2, y2, z + tmHeight);
				checkDispList2("back-sign", "TuMk", mseg.id);
				setPoint(0.0f, 0.0f, x2, y2, z);
				setPoint(1.0f, 0.0f, x, y, z);
				setPoint(0.0f, 1.0f, x2, y2, z + tmHeight);
				setPoint(1.0f, 1.0f, x, y, z + tmHeight);
			}
		}
	}

	/** A start light's texture, where the game looks for it: from its data folder (see TrackFolders.findLightTexture) */
	private String lightTexture(String texture)
	{
		return texture == null || texture.isEmpty() ? "" : foundTexture("track light/", texture, TrackFolders.findLightTexture(trackContext, texture));
	}

	private static double orDefault(double value, double otherwise)
	{
		return Double.isNaN(value) ? otherwise : value;
	}

	private static final float	BR_HEIGHT_1	= 8.0f;
	private static final float	BR_HEIGHT_2	= 6.0f;
	private static final float	BR_WIDTH_0	= 2.0f;
	private static final float	BR_WIDTH_1	= 2.0f;

	/**
	 * The start bridge: a pylon outside each edge of the first segment and the beam
	 * across. Speed Dreams makes it of more strips than CSR and TORCS.
	 */
	private void startBridge()
	{
		part = Part.START_BRIDGE;
		boolean sd = track.game == GameType.SPEED_DREAMS;
		checkDispList2("pylon1", "S0Bg", 0);
		GameTrack.Seg mseg = track.segs.get(0);
		GameTrack.Seg seg = mseg.rside == null ? mseg : mseg.rside.rside != null ? mseg.rside.rside : mseg.rside;
		float x = seg.vertex[GameTrack.TR_SR][0];
		float y = (float) (seg.vertex[GameTrack.TR_SR][1] - 0.1);
		float z = seg.vertex[GameTrack.TR_SR][2];

		// the right pylon
		setPoint(0, 0, x, y, z);
		setPoint(0, 1, x, y, z + BR_HEIGHT_2);
		x += BR_WIDTH_0;
		setPoint(1, 0, x, y, z);
		setPoint(1, 1, x, y, z + BR_HEIGHT_2);
		y -= BR_WIDTH_1;
		setPoint(2, 0, x, y, z);
		setPoint(2, 1, x, y, z + BR_HEIGHT_2);
		x -= BR_WIDTH_0;
		setPoint(3, 0, x, y, z);
		setPoint(3, 1, x, y, z + BR_HEIGHT_2);
		y += BR_WIDTH_1;
		setPoint(4, 0, x, y, z);
		setPoint(4, 1, x, y, z + BR_HEIGHT_2);

		// the left pylon
		newDispList(false, "S1Bg", 0);
		seg = mseg.lside == null ? mseg : mseg.lside.lside != null ? mseg.lside.lside : mseg.lside;
		float x2 = seg.vertex[GameTrack.TR_SL][0];
		float y2 = (float) (seg.vertex[GameTrack.TR_SL][1] + 0.1);
		float z2 = seg.vertex[GameTrack.TR_SL][2];
		setPoint(0, 1, x2, y2, z + BR_HEIGHT_2);
		setPoint(0, 0, x2, y2, z2);
		x2 += BR_WIDTH_0;
		setPoint(1, 1, x2, y2, z + BR_HEIGHT_2);
		setPoint(1, 0, x2, y2, z2);
		y2 += BR_WIDTH_1;
		setPoint(2, 1, x2, y2, z + BR_HEIGHT_2);
		setPoint(2, 0, x2, y2, z2);
		x2 -= BR_WIDTH_0;
		setPoint(3, 1, x2, y2, z + BR_HEIGHT_2);
		setPoint(3, 0, x2, y2, z2);
		y2 -= BR_WIDTH_1;
		setPoint(4, 1, x2, y2, z + BR_HEIGHT_2);
		setPoint(4, 0, x2, y2, z2);

		// the right pylon's top
		checkDispList2("pylon2", "S2Bg", 0);
		setPoint(0, 1, x, y, z + BR_HEIGHT_1);
		setPoint(0, 0, x, y, z + BR_HEIGHT_2);
		y -= BR_WIDTH_1;
		setPoint(1, 1, x, y, z + BR_HEIGHT_1);
		setPoint(1, 0, x, y, z + BR_HEIGHT_2);
		x += BR_WIDTH_0;
		setPoint(2, 1, x, y, z + BR_HEIGHT_1);
		setPoint(2, 0, x, y, z + BR_HEIGHT_2);
		y += BR_WIDTH_1;
		setPoint(3, 1, x, y, z + BR_HEIGHT_1);
		setPoint(3, 0, x, y, z + BR_HEIGHT_2);
		x -= BR_WIDTH_0;
		if (sd)
			newDispList(false, "S3Bg", 0);
		setPoint(3, 1, x + BR_WIDTH_0, y, z + BR_HEIGHT_1);
		setPoint(3, 0, x, y, z + BR_HEIGHT_1);
		y -= BR_WIDTH_1;
		setPoint(4, 1, x + BR_WIDTH_0, y, z + BR_HEIGHT_1);
		setPoint(4, 0, x, y, z + BR_HEIGHT_1);
		// back to the start
		y += BR_WIDTH_1;

		// the left pylon's top
		newDispList(false, sd ? "S4Bg" : "S3Bg", 0);
		y2 += BR_WIDTH_1;
		setPoint(0, 1, x2 + BR_WIDTH_0, y2, z + BR_HEIGHT_1);
		setPoint(0, 0, x2, y2, z + BR_HEIGHT_1);
		y2 -= BR_WIDTH_1;
		setPoint(1, 1, x2 + BR_WIDTH_0, y2, z + BR_HEIGHT_1);
		setPoint(1, 0, x2, y2, z + BR_HEIGHT_1);
		x2 += BR_WIDTH_0;
		if (sd)
			newDispList(false, "S5Bg", 0);
		setPoint(1, 1, x2, y2, z + BR_HEIGHT_1);
		setPoint(1, 0, x2, y2, z + BR_HEIGHT_2);
		y2 += BR_WIDTH_1;
		setPoint(2, 1, x2, y2, z + BR_HEIGHT_1);
		setPoint(2, 0, x2, y2, z + BR_HEIGHT_2);
		x2 -= BR_WIDTH_0;
		setPoint(3, 1, x2, y2, z + BR_HEIGHT_1);
		setPoint(3, 0, x2, y2, z + BR_HEIGHT_2);
		y2 -= BR_WIDTH_1;
		setPoint(4, 1, x2, y2, z + BR_HEIGHT_1);
		setPoint(4, 0, x2, y2, z + BR_HEIGHT_2);

		// the beam across
		checkDispList2("pylon3", sd ? "S6Bg" : "S4Bg", 2);
		setPoint(0, 0, x2, y2, z + BR_HEIGHT_2);
		setPoint(1, 0, x, y, z + BR_HEIGHT_2);
		setPoint(0, 0.25f, x2, y2, z + BR_HEIGHT_1);
		setPoint(1, 0.25f, x, y, z + BR_HEIGHT_1);
		x += BR_WIDTH_0;
		x2 += BR_WIDTH_0;
		setPoint(0, 0.5f, x2, y2, z + BR_HEIGHT_1);
		setPoint(1, 0.5f, x, y, z + BR_HEIGHT_1);
		setPoint(0, 0.75f, x2, y2, z + BR_HEIGHT_2);
		setPoint(1, 0.75f, x, y, z + BR_HEIGHT_2);
		x -= BR_WIDTH_0;
		x2 -= BR_WIDTH_0;
		setPoint(0, 1, x2, y2, z + BR_HEIGHT_2);
		setPoint(1, 1, x, y, z + BR_HEIGHT_2);
	}

	private static final float	PIT_HEIGHT	= 5.0f;
	private static final float	PIT_DEEP	= 10.0f;
	private static final float	PIT_TOP		= 0.2f;

	/**
	 * The pit buildings: a cap at each end and, for each pit, its front, roof and
	 * back. Speed Dreams and CSR make them two-sided, in one strip; TORCS makes a
	 * strip for each pit, wound so the faces point out.
	 */
	private void pitBuildings()
	{
		GameTrack.PitLayout pits = track.pitBuildings();
		if (pits == null)
			return;
		part = Part.PIT_BUILDING;
		boolean torcs = torcs();
		String ext = torcs ? ".rgb" : ".png";
		boolean right = pits.side == GameTrack.TR_RGT;
		curDoubleSided = !torcs;
		int uid = 1;

		GameTrack.LocalPos pit = pits.pits.get(0);
		startNeeded = true;
		checkDispList3("concrete2" + ext, "P" + uid++ + "ts", pit.seg.id);
		float[] xy = pits.global(pit, pit.toStart, pit.toRight);
		float[] n = GameTrack.sideNormal(pit.seg, xy[0], xy[1], pits.side);
		float z2 = track.shapeG(pit.seg, xy[0], xy[1]);
		// Speed Dreams and CSR wind the caps the same way at both ends, TORCS by the side
		if (torcs && right)
			pitCapCW(xy[0], xy[1], z2, n);
		else
			pitCapCCW(xy[0], xy[1], z2, n);

		// each pit's front, roof and back
		int[] order = torcs && right ? new int[] { 1, 0, 3, 2, 5, 4, 7, 6, 9, 8 } : new int[] { 0, 1, 2, 3, 4, 5, 6, 7, 8, 9 };
		for (GameTrack.LocalPos p : pits.pits)
		{
			pit = p;
			startNeeded = true;
			checkDispList3("concrete" + ext, "P" + uid++ + "ts", pit.seg.id);
			xy = pits.global(pit, pit.toStart, pit.toRight);
			float x2 = xy[0], y2 = xy[1];
			n = GameTrack.sideNormal(pit.seg, x2, y2, pits.side);
			z2 = track.shapeG(pit.seg, x2, y2);
			float x3, y3;
			if (right)
			{
				x3 = x2 + pits.len * n[1];
				y3 = y2 - pits.len * n[0];
			}
			else
			{
				x3 = x2 - pits.len * n[1];
				y3 = y2 + pits.len * n[0];
			}
			float z3 = track.shapeG(pit.seg, x3, y3);
			float tx = PIT_TOP * n[0], ty = PIT_TOP * n[1];
			float dx = -PIT_DEEP * n[0], dy = -PIT_DEEP * n[1];
			float[][] points = {
				{ pits.len, 0.0f, x2, y2, z2 + PIT_HEIGHT - PIT_TOP },
				{ 0.0f, 0.0f, x3, y3, z3 + PIT_HEIGHT - PIT_TOP },
				{ pits.len, PIT_TOP, x2 + tx, y2 + ty, z2 + PIT_HEIGHT - PIT_TOP },
				{ 0.0f, PIT_TOP, x3 + tx, y3 + ty, z3 + PIT_HEIGHT - PIT_TOP },
				{ pits.len, 2.0f * PIT_TOP, x2 + tx, y2 + ty, z2 + PIT_HEIGHT },
				{ 0.0f, 2.0f * PIT_TOP, x3 + tx, y3 + ty, z3 + PIT_HEIGHT },
				{ pits.len, 2.0f * PIT_TOP + PIT_DEEP, x2 + dx, y2 + dy, z2 + PIT_HEIGHT },
				{ 0.0f, 2.0f * PIT_TOP + PIT_DEEP, x3 + dx, y3 + dy, z3 + PIT_HEIGHT },
				{ pits.len, 2.0f * PIT_TOP + PIT_DEEP + PIT_HEIGHT, x2 + dx, y2 + dy, z2 },
				{ 0.0f, 2.0f * PIT_TOP + PIT_DEEP + PIT_HEIGHT, x3 + dx, y3 + dy, z3 } };
			for (int i : order)
				setPoint(points[i][0], points[i][1], points[i][2], points[i][3], points[i][4]);
		}

		// the cap after the last pit
		startNeeded = true;
		checkDispList3("concrete2" + ext, "P" + uid++ + "ts", pit.seg.id);
		xy = pits.global(pit, pit.toStart, pit.toRight);
		n = GameTrack.sideNormal(pit.seg, xy[0], xy[1], pits.side);
		float x = right ? xy[0] + pits.len * n[1] : xy[0] - pits.len * n[1];
		float y = right ? xy[1] - pits.len * n[0] : xy[1] + pits.len * n[0];
		z2 = track.shapeG(pit.seg, x, y);
		if (torcs && right)
			pitCapCCW(x, y, z2, n);
		else
			pitCapCW(x, y, z2, n);
	}

	/**
	 * The pit doors: not trackgen's, the game adds them when a race starts, each
	 * pit's team logo on a 4.8 m high, two-sided rectangle across the front of its
	 * building. Here each door shows its pit's number instead, counting from the
	 * pit start.
	 */
	private void pitDoors()
	{
		GameTrack.PitLayout pits = track.pitPlaces();
		if (pits == null)
			return;
		if (pits.noBuilding)
		{
			lowPitWall(pits);
			return;
		}
		part = Part.PIT_DOOR;
		boolean right = pits.side == GameTrack.TR_RGT;
		double validWidth = trackContext.getTrackData().getMainTrack().getPits().getValidWidth();
		float width = (float) validWidth;
		float half = pits.len / 2;
		// the number fills the door, read from the track
		float u0 = 0, u1 = 1, v0 = 0, v1 = 1;
		curDoubleSided = true;
		curClamp = true;
		int uid = 1;
		for (GameTrack.LocalPos p : pits.pits)
		{
			// the game's pit position: the middle of the pit, half its width in from
			// the building; "to start" a length even in a curve, as for the buildings
			float toRight = right ? p.toRight + width / 2 : p.toRight - width / 2;
			float[] xy = pits.global(p, p.toStart + half, toRight);
			float[] n = GameTrack.sideNormal(p.seg, xy[0], xy[1], pits.side);
			startNeeded = true;
			String texture = pitNumberTexture(uid, 0);
			String name = "PD" + uid++;
			checkDispList3(texture, name, p.seg.id);
			// each door is its own object in the game, also when the texture doesn't change
			if (current.size() > 0)
				newDispList(true, name, p.seg.id);
			float x2 = xy[0] - width / 2 * n[0] + half * n[1];
			float y2 = xy[1] - width / 2 * n[1] - half * n[0];
			float z2 = track.shapeG(p.seg, x2, y2);
			setPoint(u0, v0, x2, y2, z2);
			setPoint(u0, v1, x2, y2, z2 + 4.8f);
			x2 = xy[0] - width / 2 * n[0] - half * n[1];
			y2 = xy[1] - width / 2 * n[1] + half * n[0];
			z2 = track.shapeG(p.seg, x2, y2);
			setPoint(u1, v0, x2, y2, z2);
			setPoint(u1, v1, x2, y2, z2 + 4.8f);
		}
		curClamp = false;
	}

	// the textures made here, not found in the track or game data: by name
	private static final Map<String, File>	generatedTextures	= new HashMap<String, File>();

	/** @return the file of a texture made here, or null when it isn't one */
	public static File generatedTexture(String name)
	{
		synchronized (generatedTextures)
		{
			return generatedTextures.get(name);
		}
	}

	/**
	 * Speed Dreams' low wall for "no building" pits: for each pit, 0.9 m high, a
	 * piece of wall, the team's logo and more wall. Here the logo is the pit's
	 * number. The wall is where the game puts it: it moves only the x of each
	 * pit's middle to the start of the wall, so it is a little off from the pits
	 * on tracks that don't run along y. With a pit indicator, each pit has one at
	 * the end of its logo, as a pit with a car has in the game.
	 */
	private void lowPitWall(GameTrack.PitLayout pits)
	{
		part = Part.PIT_DOOR;
		boolean right = pits.side == GameTrack.TR_RGT;
		float width = (float) trackContext.getTrackData().getMainTrack().getPits().getValidWidth();
		float half = pits.len / 2, quarter = pits.len / 4;
		curDoubleSided = true;
		curClamp = true;
		List<AcPart> indicator = pitIndicator();
		// the game only looks for the wall's texture in data/textures
		String data = trackContext.getDataDirectory();
		String wall = foundTexture("pit wall/", "tr-wall-gr.png", data == null ? null : data + File.separator + "data" + File.separator + "textures");
		int uid = 1;
		for (GameTrack.LocalPos p : pits.pits)
		{
			float toRight = right ? p.toRight + width / 2 : p.toRight - width / 2;
			float[] xy = pits.global(p, p.toStart + half, toRight);
			float[] n = GameTrack.sideNormal(p.seg, xy[0], xy[1], pits.side);
			// as the game has it: only x is moved
			float x0 = xy[0] - width / 2 * n[0] - quarter * n[1], y0 = xy[1];
			float[] along = { half, quarter, -quarter, -half };
			float[][] q = new float[4][];
			for (int k = 0; k < 4; k++)
			{
				float x = x0 - width / 2 * n[0] + along[k] * n[1];
				float y = y0 - width / 2 * n[1] - along[k] * n[0];
				q[k] = new float[] { x, y, track.shapeG(p.seg, x, y) };
			}
			int id = p.seg.id;
			lowWallPart(wall, "PW" + uid + "a", id, q[0], q[1], 0.25f);
			lowWallPart(pitNumberTexture(uid, 1), "PW" + uid + "b", id, q[1], q[2], 1);
			lowWallPart(wall, "PW" + uid + "c", id, q[2], q[3], 0.25f);
			if (indicator != null)
				addPitIndicator(indicator, q[2], uid);
			uid++;
		}
		curClamp = false;
	}

	/** A part of an AC3D model: an object's polygons with one texture, sidedness and color */
	private static final class AcPart
	{
		String			texture;
		boolean			doubleSided;
		float[]			color;
		/** x, y, z in the game's axes, then u, v, of each point */
		final List<float[]>	points		= new ArrayList<float[]>();
		final List<Integer>	triangles	= new ArrayList<Integer>();
	}

	/**
	 * The pit indicator the track's "pit indicator" asks for, as the game reads
	 * it: pit_indicator.ac for 1, normal_pit_indicator.ac above 1, from the
	 * track's folder or data/objects, in the game's axes.
	 *
	 * @return its parts, or null when there is none or it can't be read
	 */
	private List<AcPart> pitIndicator()
	{
		int value = trackContext.getTrackData().getMainTrack().getPits().getIndicator();
		if (value == Integer.MAX_VALUE || value < 1)
			return null;
		String name = value == 1 ? "pit_indicator.ac" : "normal_pit_indicator.ac";
		File file = TrackFolders.findPitIndicator(trackContext, name);
		return file == null ? null : readAc(file);
	}

	/** @return an AC3D model's parts, as the game's loader reads it, in the game's axes; null when it can't be read */
	private static List<AcPart> readAc(File file)
	{
		return readAc(file, null);
	}

	/**
	 * @param error gets why it can't be read, or null
	 * @return an AC3D model's parts, as the game's loader reads it, in the game's axes; null when it can't be read
	 */
	private static List<AcPart> readAc(File file, String[] error)
	{
		try
		{
			Ac3d ac3d = new Ac3d();
			ac3d.read(file);
			List<AcPart> parts = new ArrayList<AcPart>();
			double[][] identity = { { 1, 0, 0 }, { 0, 1, 0 }, { 0, 0, 1 }, { 0, 0, 0 } };
			acParts(ac3d.getRoot(), identity, ac3d.getMaterials(), parts);
			return parts;
		}
		catch (Exception e)
		{
			// a surface's vertex that isn't there, a number that isn't one, ...
			if (error != null)
				error[0] = readError(e);
			return null;
		}
		catch (OutOfMemoryError e)
		{
			if (error != null)
				error[0] = "too big to read: Java ran out of memory";
			return null;
		}
	}

	/** @return why a model couldn't be read, with the line when it is known */
	private static String readError(Exception e)
	{
		String message = e.getLocalizedMessage();
		if (message == null || message.isEmpty())
			message = e.getClass().getSimpleName();
		// the reader's own errors say the line and what is wrong; others say what they are
		else if (e.getClass() != Exception.class && e.getClass() != IllegalArgumentException.class &&
			!(e instanceof utils.ac3d.Ac3dException) && !(e instanceof java.io.IOException))
			message = e.getClass().getSimpleName() + ": " + message;
		if (e instanceof utils.ac3d.Ac3dException && ((utils.ac3d.Ac3dException) e).getLineNumber() > 0)
			message = "line " + ((utils.ac3d.Ac3dException) e).getLineNumber() + ": " + message;
		return message;
	}

	/** An object's polygons and its kids', placed by their loc and rot as the game's loader places them */
	private static void acParts(Ac3dObject object, double[][] parent, java.util.Vector<Ac3dMaterial> materials, List<AcPart> parts)
	{
		if (object == null)
			return;
		// the object's rot and loc, then its parent's: a point is a row times the matrix
		double[][] local = { { 1, 0, 0 }, { 0, 1, 0 }, { 0, 0, 1 }, { 0, 0, 0 } };
		double[] rot = object.getRot();
		if (rot != null && rot.length == 9)
			for (int r = 0; r < 3; r++)
				for (int c = 0; c < 3; c++)
					local[r][c] = rot[r * 3 + c];
		double[] loc = object.getLoc();
		if (loc != null && loc.length == 3)
			local[3] = loc.clone();
		double[][] matrix = new double[4][3];
		for (int r = 0; r < 4; r++)
			for (int c = 0; c < 3; c++)
			{
				double v = r == 3 ? parent[3][c] : 0;
				for (int k = 0; k < 3; k++)
					v += local[r][k] * parent[k][c];
				matrix[r][c] = v;
			}

		String texture = object.getTexture();
		if (Ac3d.NO_TEXTURE.equals(texture))
			texture = null;
		// the loader repeats and moves the texture by the object's texrep and texoff
		double[] texrep = object.getTexrep(), texoff = object.getTexoff();
		float repU = texrep != null && texrep.length == 2 ? (float) texrep[0] : 1, repV = texrep != null && texrep.length == 2 ? (float) texrep[1] : 1;
		float offU = texoff != null && texoff.length == 2 ? (float) texoff[0] : 0, offV = texoff != null && texoff.length == 2 ? (float) texoff[1] : 0;
		Map<String, AcPart> byKind = new HashMap<String, AcPart>();
		java.util.Vector<double[]> vertices = object.getVertices();
		for (Ac3dSurface surface : object.getSurfaces())
		{
			if (!surface.isPolygon() || surface.getRefs().size() < 3)
				continue;
			boolean doubleSided = surface.isDoubleSided();
			int mat = surface.getMat();
			String key = doubleSided + " " + mat;
			AcPart part = byKind.get(key);
			if (part == null)
			{
				part = new AcPart();
				part.texture = texture;
				part.doubleSided = doubleSided;
				if ((texture == null || texture.isEmpty()) && mat >= 0 && mat < materials.size())
				{
					double[] rgb = materials.get(mat).getRgb();
					if (rgb != null)
						part.color = new float[] { (float) rgb[0], (float) rgb[1], (float) rgb[2] };
				}
				byKind.put(key, part);
				parts.add(part);
			}
			int first = part.points.size();
			for (Ac3dSurface.Ref ref : surface.getRefs())
			{
				if (ref.index < 0 || ref.index >= vertices.size())
					throw new IllegalArgumentException("object " + (object.getName() == null ? "" : "\"" + object.getName() + "\" ") +
						"has a surface with vertex " + ref.index + ", but only " + vertices.size() + " vertices");
				double[] v = vertices.get(ref.index);
				double[] w = new double[3];
				for (int c = 0; c < 3; c++)
					w[c] = v[0] * matrix[0][c] + v[1] * matrix[1][c] + v[2] * matrix[2][c] + matrix[3][c];
				// AC3D's y is up: the game's x, y, z are its x, -z, y
				part.points.add(new float[] { (float) w[0], (float) -w[2], (float) w[1],
					(float) ref.coord[0] * repU + offU, (float) ref.coord[1] * repV + offV });
			}
			// a fan, as the game's loader makes polygons into triangles
			for (int k = 1; k + 1 < surface.getRefs().size(); k++)
			{
				part.triangles.add(first);
				part.triangles.add(first + k);
				part.triangles.add(first + k + 1);
			}
		}
		for (Ac3dObject kid : object.getKids())
			acParts(kid, matrix, materials, parts);
	}

	private static int[] triangleArray(List<Integer> triangles)
	{
		int[] array = new int[triangles.size()];
		for (int i = 0; i < array.length; i++)
			array[i] = triangles.get(i);
		return array;
	}

	/**
	 * A model trackgen wrote, as last read, and its strips: kept while the file
	 * doesn't change, so a change to the track doesn't read or copy them again
	 * (they can be many times the track's), and the renderer can keep their arrays.
	 */
	private static final class CachedAc
	{
		long			modified, length;
		/** null when it couldn't be read */
		List<AcPart>	parts;
		/** why it couldn't be read */
		String			error;
		// its strips, made for a part and an origin
		Part			part;
		float[]			origin;
		List<Strip>		strips;
	}

	// the terrain and object files read, and those being read
	private static final Map<File, CachedAc>	cachedAc	= new HashMap<File, CachedAc>();
	private static final java.util.Set<File>	reading		= new java.util.HashSet<File>();
	// counts the times the cache is emptied, so a file read for another track isn't kept
	private static int							cacheGeneration;
	// the track whose models are cached
	private static File							cachedFolder;
	private static Runnable						loadedListener;
	// reads them one at a time, away from the event thread: longjour's objects take seconds
	private static final java.util.concurrent.ExecutorService	reader	= java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "3D view terrain and objects reader");
		thread.setDaemon(true);
		return thread;
	});

	/**
	 * @param listener told on the event thread when a terrain or object file has
	 *        been read, so the scene can be built again with it; null for none
	 */
	public static void setLoadedListener(Runnable listener)
	{
		synchronized (cachedAc)
		{
			loadedListener = listener;
		}
	}

	/**
	 * @return a model as it is now, read before; null while it is being read: it
	 *         is then read in the background, and the listener told when it has been
	 */
	private static CachedAc cached(File file)
	{
		long modified = file.lastModified(), length = file.length();
		synchronized (cachedAc)
		{
			CachedAc cached = cachedAc.get(file);
			if (cached != null && cached.modified == modified && cached.length == length)
				return cached;
			if (reading.add(file))
			{
				int generation = cacheGeneration;
				reader.execute(() -> {
					CachedAc read = new CachedAc();
					read.modified = modified;
					read.length = length;
					String[] error = { null };
					read.parts = readAc(file, error);
					read.error = error[0];
					Runnable listener;
					synchronized (cachedAc)
					{
						reading.remove(file);
						if (generation == cacheGeneration)
							cachedAc.put(file, read);
						listener = loadedListener;
					}
					if (listener != null)
						javax.swing.SwingUtilities.invokeLater(listener);
				});
			}
			return null;
		}
	}

	/** @return a model's strips, made again only when its file, part or origin changed */
	private static List<Strip> cachedStrips(CachedAc cached, Part part, float[] origin, String name)
	{
		synchronized (cachedAc)
		{
			if (cached.strips != null && cached.part == part && java.util.Arrays.equals(cached.origin, origin))
				return cached.strips;
		}
		List<Strip> strips = new ArrayList<Strip>();
		int k = 0;
		for (AcPart p : cached.parts)
		{
			if (p.triangles.isEmpty())
				continue;
			Strip strip = new Strip();
			strip.name = name + "-" + k++;
			strip.part = part;
			strip.doubleSided = p.doubleSided;
			strip.color = p.color;
			// trackgen puts them in the track's 3D file, so the game finds their
			// textures as the track's (trackgen itself looks for an object's in the
			// track's folder, data/textures and data/img, not data/objects)
			strip.texture = p.texture == null ? "" : p.texture;
			for (float[] point : p.points)
				strip.add(point[3], point[4], origin[0] + point[0], origin[1] + point[1], origin[2] + point[2]);
			strip.triangleList = triangleArray(p.triangles);
			strips.add(strip);
		}
		synchronized (cachedAc)
		{
			cached.part = part;
			cached.origin = origin.clone();
			cached.strips = java.util.Collections.unmodifiableList(strips);
			return cached.strips;
		}
	}

	/**
	 * @return the folder trackgen reads the track from and writes its files
	 *         into: the track's folder for CSR and Speed Dreams, which are given
	 *         it (-i and -o, see Trackgen.folderArgs); for TORCS its
	 *         tracks/&lt;category&gt;/&lt;track&gt; in the data folder it runs in.
	 *         Null when no track is open.
	 */
	public static File trackgenFolder(EditorFrame editorFrame)
	{
		File folder = trackFolder();
		if (folder == null || editorFrame.getGameType() != GameType.TORCS)
			return folder;
		File data = editorFrame.getTrackgenDirectory();
		String category = editorFrame.getTrackData() == null ? null : editorFrame.getTrackData().getHeader().getCategory();
		if (data == null || category == null || category.isEmpty())
			return folder;
		return new File(new File(new File(data, "tracks"), category), folder.getName());
	}

	/** @return the files in a folder whose lower case names pass the test; never null */
	private static File[] filesNamed(File folder, java.util.function.Predicate<String> name)
	{
		File[] files = folder == null ? null : folder.listFiles((dir, n) -> name.test(n.toLowerCase()));
		return files == null ? new File[0] : files;
	}

	/**
	 * @return the terrain trackgen made last for the open track: its
	 *         &lt;track&gt;-msh.ac in the folder trackgen writes into (see
	 *         trackgenFolder), else the only *-msh.ac there; null when there is none
	 */
	public static File findTerrain(EditorFrame editorFrame)
	{
		File folder = trackgenFolder(editorFrame);
		if (folder == null)
			return null;
		String name = folder.getName().toLowerCase() + "-msh.ac";
		File[] all = filesNamed(folder, n -> n.endsWith("-msh.ac"));
		for (File file : all)
			if (file.getName().toLowerCase().equals(name) && file.isFile())
				return file;
		return all.length == 1 && all[0].isFile() ? all[0] : null;
	}

	/** Lets go of the cached models when another track is open */
	private static void forgetCached(File folder)
	{
		synchronized (cachedAc)
		{
			if (folder == null ? cachedFolder != null : !folder.equals(cachedFolder))
			{
				cachedAc.clear();
				cacheGeneration++;
			}
			cachedFolder = folder;
		}
	}

	/** @return the open track's folder, or null */
	private static File trackFolder()
	{
		String path = Properties.getInstance().getPath();
		return path == null || path.isEmpty() ? null : new File(path);
	}

	/**
	 * The terrain trackgen made last (&lt;track&gt;-msh.ac), as it is in the file.
	 * It is in the game's coordinates, so it is moved by the game's origin as
	 * the start lights are, and it doesn't follow the track's changes until trackgen is run again.
	 */
	private void terrain()
	{
		File file = trackContext instanceof EditorFrame ? findTerrain((EditorFrame) trackContext) : null;
		CachedAc cached = file == null ? null : cached(file);
		if (cached == null)
		{
			loading |= file != null;
			return;
		}
		if (cached.parts == null)
		{
			unreadableFiles.put(file, cached.error);
			return;
		}
		terrainFile = file;
		// trackgen writes it where the game's loader puts the track, its smallest
		// x, y and z at 0: here that is the game's origin further
		strips.addAll(cachedStrips(cached, Part.TERRAIN, track.gameOrigin(), "terrain"));
	}

	// a file system's times can be this far apart (FAT keeps two seconds)
	private static final long	TIME_SLACK	= 2000;

	/**
	 * The objects trackgen placed last for the open track: its
	 * &lt;track&gt;-obj-N.ac in the folder trackgen writes into (see
	 * trackgenFolder), else the *-obj-N.ac there when they are all of one
	 * track. trackgen doesn't remove the files of an earlier run, so only those
	 * of its last run are used: it writes them numbered from the first, after
	 * the terrain, so each is no older than the one before it, and the first no
	 * older than the terrain. The rest are left over.
	 *
	 * @param old gets the files left over from an earlier run, or null
	 * @return the files, in their order
	 */
	public static List<File> findObjects(EditorFrame editorFrame, List<File> old)
	{
		List<File> files = new ArrayList<File>();
		File folder = trackgenFolder(editorFrame);
		if (folder == null)
			return files;
		String name = folder.getName().toLowerCase();
		File[] all = filesNamed(folder, n -> n.matches(".+-obj(-\\d+)?\\.ac"));
		java.util.Set<String> tracks = new java.util.HashSet<String>();
		List<File> found = new ArrayList<File>();
		for (File file : all)
		{
			String n = file.getName().toLowerCase();
			String track = n.substring(0, n.lastIndexOf("-obj"));
			tracks.add(track);
			if (track.equals(name) && file.isFile())
				found.add(file);
		}
		if (found.isEmpty() && tracks.size() == 1)
			for (File file : all)
				if (file.isFile())
					found.add(file);
		// -obj-2 after -obj-1, -obj-10 after -obj-9
		found.sort((a, b) -> {
			int na = objectNumber(a), nb = objectNumber(b);
			return na != nb ? Integer.compare(na, nb) : a.getName().compareToIgnoreCase(b.getName());
		});
		File terrain = findTerrain(editorFrame);
		long previous = terrain == null ? 0 : terrain.lastModified();
		boolean last = true;
		for (File file : found)
		{
			long modified = file.lastModified();
			last = last && modified >= previous - TIME_SLACK;
			if (last)
			{
				files.add(file);
				previous = modified;
			}
			else if (old != null)
				old.add(file);
		}
		return files;
	}

	private static int objectNumber(File file)
	{
		String n = file.getName().toLowerCase();
		n = n.substring(n.lastIndexOf("-obj") + 4, n.length() - 3);
		try
		{
			return n.startsWith("-") ? Integer.parseInt(n.substring(1)) : 0;
		}
		catch (NumberFormatException e)
		{
			return 0;
		}
	}

	/**
	 * The objects trackgen placed last (&lt;track&gt;-obj-N.ac), as they are in
	 * the files. Like the terrain they are in the game's coordinates, moved by
	 * the game's origin, and they don't follow the track's changes until
	 * trackgen is run again. Their textures are found as the track's are.
	 */
	private void objects()
	{
		List<File> files = trackContext instanceof EditorFrame ? findObjects((EditorFrame) trackContext, oldObjectFiles) : new ArrayList<File>();
		if (files.isEmpty())
			return;
		float[] origin = track.gameOrigin();
		for (File file : files)
		{
			CachedAc cached = cached(file);
			if (cached == null)
			{
				loading = true;
				continue;
			}
			if (cached.parts == null)
			{
				unreadableFiles.put(file, cached.error);
				continue;
			}
			objectFiles.add(file);
			strips.addAll(cachedStrips(cached, Part.OBJECT, origin, file.getName()));
		}
	}

	/**
	 * A pit's indicator at a point, not turned, as the game puts it; its logo
	 * is the pit's number.
	 */
	private void addPitIndicator(List<AcPart> parts, float[] at, int number)
	{
		int k = 0;
		for (AcPart part : parts)
		{
			if (part.triangles.isEmpty())
				continue;
			Strip strip = new Strip();
			strip.name = "PI" + number + "-" + k++;
			strip.part = Part.PIT_DOOR;
			strip.doubleSided = part.doubleSided;
			strip.color = part.color;
			// the logo's band (v 0 to 0.33) gets the pit's number
			float vScale = 1;
			if (part.texture != null && part.texture.toLowerCase().startsWith("logo"))
			{
				strip.texture = pitNumberTexture(number, 2);
				strip.clamp = true;
				vScale = 1 / 0.33f;
			}
			else if (part.texture != null && !part.texture.isEmpty())
				strip.texture = indicatorTexture(part.texture, trackContext);
			else
				strip.texture = "";
			for (float[] p : part.points)
				strip.add(p[3], p[4] * vScale, at[0] + p[0], at[1] + p[1], at[2] + p[2]);
			int[] triangles = new int[part.triangles.size()];
			for (int i = 0; i < triangles.length; i++)
				triangles[i] = part.triangles.get(i);
			strip.triangleList = triangles;
			strips.add(strip);
		}
	}

	/**
	 * A texture of the pit indicator, where the game looks for it (see
	 * TrackFolders.pitIndicatorTextureFolders).
	 *
	 * @return its texture name
	 */
	private static String indicatorTexture(String texture, TrackContext trackContext)
	{
		return foundTexture("pit indicator/", texture, TrackFolders.pitIndicatorTextureFolders(trackContext));
	}

	/**
	 * A texture found in the folders the game looks in, not where the track's
	 * textures are found. Its name has a prefix, so the track's own textures with
	 * the same name aren't affected.
	 *
	 * @return its texture name
	 */
	private static String foundTexture(String prefix, String texture, String... folders)
	{
		return foundTexture(prefix, texture, TrackChecker.findFile(texture, folders));
	}

	/** @return the texture name of a texture found here as the file, null for none (see foundTexture) */
	private static String foundTexture(String prefix, String texture, File file)
	{
		String name = prefix + texture;
		synchronized (generatedTextures)
		{
			if (file != null)
				generatedTextures.put(name, file);
			else
				generatedTextures.remove(name);
		}
		return name;
	}

	/** @return a texture's name as the game knows it, without the prefix of one found here */
	public static String textureDisplayName(String name)
	{
		if (name != null && (name.startsWith("pit wall/") || name.startsWith("pit indicator/") || name.startsWith("track light/")))
			return name.substring(name.indexOf('/') + 1);
		return name;
	}

	/** A piece of the low pit wall from a to b, its texture up to vTop */
	private void lowWallPart(String texture, String name, int id, float[] a, float[] b, float vTop)
	{
		startNeeded = true;
		checkDispList3(texture, name, id);
		// each piece is its own object in the game
		if (current.size() > 0)
			newDispList(true, name, id);
		setPoint(0, 0, a[0], a[1], a[2]);
		setPoint(0, vTop, a[0], a[1], a[2] + 0.9f);
		setPoint(1, 0, b[0], b[1], b[2]);
		setPoint(1, vTop, b[0], b[1], b[2] + 0.9f);
	}

	/**
	 * A pit's number, for its door (kind 0), its part of the low pit wall (1) or
	 * its pit indicator's sign (2), made once for each number and kept in the
	 * temp folder until the editor exits.
	 *
	 * @return its texture name
	 */
	private static String pitNumberTexture(int number, int kind)
	{
		boolean door = kind == 0;
		String name = (door ? "pit door " : kind == 1 ? "pit wall " : "pit sign ") + number + ".png";
		synchronized (generatedTextures)
		{
			File file = generatedTextures.get(name);
			if (file != null && file.isFile())
				return name;
			try
			{
				// about a door's shape, 15 m by 4.8 m, the wall's logo, 7.5 m by 0.9 m,
				// or the indicator's sign, 0.8 m by 0.26 m
				int w = door ? 320 : kind == 1 ? 400 : 240, h = door ? 104 : kind == 1 ? 48 : 80;
				BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
				Graphics2D g = image.createGraphics();
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
				if (door)
				{
					// a light roller door: its slats, and a frame
					g.setColor(new Color(214, 216, 218));
					g.fillRect(0, 0, w, h);
					g.setColor(new Color(188, 191, 194));
					for (int y = 8; y < h; y += 8)
						g.drawLine(0, y, w, y);
					g.setColor(new Color(70, 74, 80));
					g.setStroke(new BasicStroke(6));
					g.drawRect(3, 3, w - 6, h - 6);
				}
				else
				{
					// a white wall
					g.setColor(new Color(238, 238, 234));
					g.fillRect(0, 0, w, h);
				}
				// the number
				String text = Integer.toString(number);
				g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, door ? 72 : kind == 1 ? 38 : 60));
				FontMetrics metrics = g.getFontMetrics();
				int x = (w - metrics.stringWidth(text)) / 2;
				int y = (h - metrics.getHeight()) / 2 + metrics.getAscent();
				g.setColor(new Color(30, 60, 140));
				g.drawString(text, x, y);
				g.dispose();
				file = File.createTempFile("trackeditor-pit-door-", ".png");
				file.deleteOnExit();
				ImageIO.write(image, "png", file);
				generatedTextures.put(name, file);
			}
			catch (Exception e)
			{
				// the door shows a plain color
			}
		}
		return name;
	}

	/** pitCapCCW: a pit building's end, counterclockwise */
	private void pitCapCCW(float x, float y, float z, float[] n)
	{
		setPoint(1.0f - PIT_TOP, PIT_HEIGHT - PIT_TOP, x + PIT_TOP * n[0], y + PIT_TOP * n[1], z + PIT_HEIGHT - PIT_TOP);
		setPoint(1.0f - PIT_TOP, PIT_HEIGHT, x + PIT_TOP * n[0], y + PIT_TOP * n[1], z + PIT_HEIGHT);
		setPoint(1.0f, PIT_HEIGHT - PIT_TOP, x, y, z + PIT_HEIGHT - PIT_TOP);
		setPoint(1.0f + PIT_DEEP, PIT_HEIGHT, x - PIT_DEEP * n[0], y - PIT_DEEP * n[1], z + PIT_HEIGHT);
		setPoint(1.0f, 0, x, y, z);
		setPoint(1.0f + PIT_DEEP, 0, x - PIT_DEEP * n[0], y - PIT_DEEP * n[1], z);
	}

	/** pitCapCW: a pit building's end, clockwise */
	private void pitCapCW(float x, float y, float z, float[] n)
	{
		setPoint(1.0f - PIT_TOP, PIT_HEIGHT, x + PIT_TOP * n[0], y + PIT_TOP * n[1], z + PIT_HEIGHT);
		setPoint(1.0f - PIT_TOP, PIT_HEIGHT - PIT_TOP, x + PIT_TOP * n[0], y + PIT_TOP * n[1], z + PIT_HEIGHT - PIT_TOP);
		setPoint(1.0f + PIT_DEEP, PIT_HEIGHT, x - PIT_DEEP * n[0], y - PIT_DEEP * n[1], z + PIT_HEIGHT);
		setPoint(1.0f, PIT_HEIGHT - PIT_TOP, x, y, z + PIT_HEIGHT - PIT_TOP);
		setPoint(1.0f + PIT_DEEP, 0, x - PIT_DEEP * n[0], y - PIT_DEEP * n[1], z);
		setPoint(1.0f, 0, x, y, z);
	}

	protected float texMaxT(float width)
	{
		return curTexType == 1 ? width / curTexSize : 1.0f + (float) Math.floor(width / curTexSize);
	}

	/** The positions along a segment where trackgen adds points between its ends: a length on a straight, an angle in a curve. */
	protected float[] steps(GameTrack.Seg seg, GameTrack.Seg mseg)
	{
		float lmax = track.trackStep;
		List<Float> list = new ArrayList<Float>();
		// a step's points come every lmax along its outside edge: an outside
		// radius of 0 or less, or more than MAX_STEP_POINTS points, means a broken
		// length or turn, and adding them would never end
		float outside = seg.type == GameTrack.TR_LFT ? mseg.radiusr : mseg.radiusl;
		float along = seg.type == GameTrack.TR_STR ? seg.length : Math.abs(seg.angleZE - seg.angleZS) * outside;
		if (!(lmax > 0) || (seg.type != GameTrack.TR_STR && !(outside > 0)) || !(along / lmax <= MAX_STEP_POINTS))
			return new float[0];
		// nor are a step's points worked out once the scene's would be more than
		// MAX_SCENE_POINTS (see below): otherwise each of a broken track's steps
		// would still add up to MAX_STEP_POINTS points only to drop them
		if (stepPoints + along / lmax > MAX_SCENE_POINTS)
			return new float[0];
		// a step too small to move the float it is added to (the angle of a step
		// on a huge radius) would never reach the end either
		if (seg.type == GameTrack.TR_STR)
		{
			if (seg.length + lmax == seg.length)
				return new float[0];
		}
		else
		{
			float step = lmax / outside;
			if (!(step > 0) || seg.angleZS + step == seg.angleZS || seg.angleZS - step == seg.angleZS
				|| seg.angleZE + step == seg.angleZE || seg.angleZE - step == seg.angleZE)
				return new float[0];
		}
		switch (seg.type)
		{
		case GameTrack.TR_STR:
			for (float ts = lmax; ts < seg.length; ts += lmax)
				list.add(ts);
			break;
		case GameTrack.TR_LFT:
		{
			float step = lmax / mseg.radiusr;
			float anz = seg.angleZS + step;
			for (float ts = step; anz < seg.angleZE; ts += step, anz += step)
				list.add(ts);
			break;
		}
		default:
		{
			float step = lmax / mseg.radiusl;
			float anz = seg.angleZS - step;
			for (float ts = step; anz > seg.angleZE; ts += step, anz -= step)
				list.add(ts);
			break;
		}
		}
		// and a scene with more points than MAX_SCENE_POINTS is of a broken track
		// (a huge arc or radius in its file): the rest of it gets no points between
		// its steps' ends, or building it would use all the memory
		if (stepPoints + (long) list.size() > MAX_SCENE_POINTS)
			return new float[0];
		stepPoints += list.size();
		float[] steps = new float[list.size()];
		for (int i = 0; i < steps.length; i++)
			steps[i] = list.get(i);
		return steps;
	}

	/** the points steps() has added to this scene, and the most it adds (see there) */
	private long				stepPoints		= 0;
	private static final int	MAX_SCENE_POINTS	= 2000000;

	/** the most points steps() adds in one step (see there) */
	private static final int	MAX_STEP_POINTS	= 100000;

	/** @return the u step between trackgen's points along a segment */
	protected float texStep(GameTrack.Seg seg, GameTrack.Seg mseg)
	{
		if (seg.type == GameTrack.TR_STR)
			return track.trackStep / curTexSize;
		float step = track.trackStep / (seg.type == GameTrack.TR_LFT ? mseg.radiusr : mseg.radiusl);
		return step * mseg.radius / curTexSize;
	}

	/** @return toStart at the end of a segment */
	protected static float endToStart(GameTrack.Seg seg)
	{
		return seg.type == GameTrack.TR_STR ? seg.length : seg.arc;
	}

	protected float[] point(GameTrack.Seg seg, float toStart, float toRight)
	{
		float[] xy = GameTrack.local2Global(seg, toStart, toRight);
		return new float[] { xy[0], xy[1], track.shapeL(seg, toStart, toRight) };
	}

	private static String text(String value, String otherwise)
	{
		return value == null ? otherwise : value;
	}
}
