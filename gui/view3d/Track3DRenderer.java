/*
 *   Track3DRenderer.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package gui.view3d;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import com.jogamp.common.nio.Buffers;
import com.jogamp.opengl.GL;
import com.jogamp.opengl.GL2;
import com.jogamp.opengl.GLAutoDrawable;
import com.jogamp.opengl.GLEventListener;
import com.jogamp.opengl.fixedfunc.GLLightingFunc;
import com.jogamp.opengl.fixedfunc.GLMatrixFunc;
import com.jogamp.opengl.fixedfunc.GLPointerFunc;
import com.jogamp.opengl.glu.GLU;
import com.jogamp.opengl.util.texture.Texture;
import com.jogamp.opengl.util.texture.TextureData;
import com.jogamp.opengl.util.texture.TextureIO;
import com.jogamp.opengl.util.texture.awt.AWTTextureIO;

/**
 * Draws the road with OpenGL (the fixed-function pipeline, which every desktop
 * driver has): filled and lit, or as a wireframe of the triangles' edges.
 */
public class Track3DRenderer implements GLEventListener
{
	public enum Coloring { TEXTURE, SURFACE, HEIGHT, PLAIN };

	// what to draw and how; set on the event thread, read when drawing
	private volatile RoadMesh		mesh;
	private volatile boolean		wireframe	= false;
	private volatile boolean		lighting	= true;
	private volatile boolean		culling		= false;
	private volatile boolean		raceline	= true;
	private volatile Coloring		coloring	= Coloring.TEXTURE;
	private volatile double			heightScale	= 1;
	private volatile boolean		buffersStale	= true;
	final OrbitCamera				camera		= new OrbitCamera();

	// a zoom toward the road under the cursor, done after the next frame (it needs its depth)
	private volatile int			zoomX, zoomY;
	private volatile double			zoomFactor	= 0;

	private final Track3DWindow		window;
	private final GLU				glu			= new GLU();
	private int						drawnTriangles;
	// the track's triangles, made again on each change, and the terrain's and
	// objects' (trackgen's files), made again only when they change: they can be
	// many times the track's
	private final Batch				trackBatch		= new Batch();
	private final Batch				sceneryBatch	= new Batch();
	// the race's clock while driving from the grid (0 is the start), or NaN: all lights on
	private volatile double			startClock		= Double.NaN;
	// where the track's cameras are
	private volatile boolean		showCameras		= false;
	// OpenStreetMap's run-offs laid on the sides (the mesh has them when they're asked for)
	private volatile boolean		showRunoffs		= false;
	// the textures loaded so far, by file and time, and the ones that couldn't be read
	private final Map<String, Texture>	textures	= new HashMap<String, Texture>();
	// the textures with parts that can be seen through, such as a fence's gaps
	private final java.util.Set<Texture>	translucent	= new HashSet<Texture>();
	// the textures that don't repeat (the pit doors' logo): both batches'
	private final java.util.Set<Texture>	clamped		= new HashSet<Texture>();
	private final Map<String, String>	textureErrors	= new HashMap<String, String>();
	private float					anisotropy		= 0;
	private int						width = 1, height = 1;
	private String					renderer	= "";

	Track3DRenderer(Track3DWindow window)
	{
		this.window = window;
	}

	/** Sets the race's clock the start lights follow, or NaN to show them all on. */
	void setStartClock(double clock)
	{
		startClock = clock;
	}

	/**
	 * Whether a start light is on in a race, as Speed Dreams and CSR switch them:
	 * a red one from index / 10 s before the start (the clock starts at -2 s) until
	 * the start, the green start one for the first 30 s; the others not in a race.
	 */
	static boolean lightOn(String role, int index, double clock)
	{
		if (Double.isNaN(clock))
			return true;
		if ("st_red".equals(role))
			return clock < 0 && Math.floor(Math.max(-clock, 0) * 10) < index;
		if ("st_green_st".equals(role))
			return clock >= 0 && clock < 30;
		return false;
	}

	void setShowRunoffs(boolean on)
	{
		showRunoffs = on;
	}

	void setShowCameras(boolean on)
	{
		showCameras = on;
	}

	void setMesh(RoadMesh mesh)
	{
		this.mesh = mesh;
		buffersStale = true;
	}

	RoadMesh getMesh()
	{
		return mesh;
	}

	void setWireframe(boolean wireframe)
	{
		this.wireframe = wireframe;
	}

	void setLighting(boolean lighting)
	{
		this.lighting = lighting;
	}

	/** Hides the back of one-sided surfaces, as the game does. */
	void setCulling(boolean culling)
	{
		this.culling = culling;
	}

	/** Shows the raceline layer on the road, where its surface has one. */
	void setRaceline(boolean raceline)
	{
		this.raceline = raceline;
	}

	void setColoring(Coloring coloring)
	{
		this.coloring = coloring;
		buffersStale = true;
	}

	void setHeightScale(double heightScale)
	{
		camera.scaleHeights(heightScale / this.heightScale);
		this.heightScale = heightScale;
		buffersStale = true;
	}

	double getHeightScale()
	{
		return heightScale;
	}

	/** Zooms toward the road under a pixel (from the top left, in surface pixels) after the next frame. */
	void zoomAt(int x, int y, double factor)
	{
		zoomX = x;
		zoomY = y;
		zoomFactor = factor;
	}

	int getHeight()
	{
		return height;
	}

	int getWidth()
	{
		return width;
	}

	@Override
	public void init(GLAutoDrawable drawable)
	{
		GL2 gl = drawable.getGL().getGL2();
		renderer = gl.glGetString(GL.GL_RENDERER) + ", OpenGL " + gl.glGetString(GL.GL_VERSION);
		window.rendererFound(renderer);

		gl.glEnable(GL.GL_DEPTH_TEST);
		gl.glDepthFunc(GL.GL_LEQUAL);
		gl.glShadeModel(GLLightingFunc.GL_FLAT);
		gl.glEnable(GLLightingFunc.GL_COLOR_MATERIAL);
		gl.glColorMaterial(GL.GL_FRONT_AND_BACK, GLLightingFunc.GL_AMBIENT_AND_DIFFUSE);
		gl.glEnable(GLLightingFunc.GL_NORMALIZE);
		// the normals follow trackgen's winding: a back face is lit from its own side
		gl.glLightModeli(GL2.GL_LIGHT_MODEL_TWO_SIDE, 1);
		gl.glLightModelfv(GL2.GL_LIGHT_MODEL_AMBIENT, new float[] { 0.38f, 0.38f, 0.38f, 1 }, 0);
		gl.glLightfv(GLLightingFunc.GL_LIGHT0, GLLightingFunc.GL_DIFFUSE, new float[] { 0.7f, 0.7f, 0.68f, 1 }, 0);
		gl.glLightfv(GLLightingFunc.GL_LIGHT0, GLLightingFunc.GL_AMBIENT, new float[] { 0, 0, 0, 1 }, 0);
		gl.glLightfv(GLLightingFunc.GL_LIGHT0, GLLightingFunc.GL_SPECULAR, new float[] { 0, 0, 0, 1 }, 0);
		gl.glEnable(GLLightingFunc.GL_LIGHT0);
		gl.glEnable(GL.GL_MULTISAMPLE);
		if (gl.isExtensionAvailable("GL_EXT_texture_filter_anisotropic"))
		{
			float[] max = new float[1];
			gl.glGetFloatv(GL.GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, max, 0);
			anisotropy = Math.min(8, max[0]);
		}
		// a new context has none of the textures
		textures.clear();
		translucent.clear();
		textureErrors.clear();
		buffersStale = true;
	}

	@Override
	public void reshape(GLAutoDrawable drawable, int x, int y, int w, int h)
	{
		width = Math.max(1, w);
		height = Math.max(1, h);
	}

	@Override
	public void dispose(GLAutoDrawable drawable)
	{
		GL2 gl = drawable.getGL().getGL2();
		for (Texture texture : textures.values())
			texture.destroy(gl);
		textures.clear();
		translucent.clear();
	}

	@Override
	public void display(GLAutoDrawable drawable)
	{
		long start = System.nanoTime();
		GL2 gl = drawable.getGL().getGL2();
		RoadMesh mesh = this.mesh;

		if (buffersStale && mesh != null)
		{
			fillBuffers(gl, mesh);
			buffersStale = false;
		}

		gl.glViewport(0, 0, width, height);
		gl.glClearColor(0.62f, 0.74f, 0.86f, 1);
		gl.glClear(GL.GL_COLOR_BUFFER_BIT | GL.GL_DEPTH_BUFFER_BIT);
		drawBackground(gl);

		gl.glMatrixMode(GLMatrixFunc.GL_PROJECTION);
		gl.glLoadIdentity();
		glu.gluPerspective(camera.fov, (double) width / height, camera.near(), camera.far());
		gl.glMatrixMode(GLMatrixFunc.GL_MODELVIEW);
		gl.glLoadIdentity();
		double[] eye = camera.eye();
		glu.gluLookAt(eye[0], eye[1], eye[2], camera.targetX, camera.targetY, camera.targetZ, 0, 0, 1);
		// a sun from the south-west, high up; set after the camera so it stays fixed in the world
		gl.glLightfv(GLLightingFunc.GL_LIGHT0, GLLightingFunc.GL_POSITION, new float[] { -0.35f, -0.55f, 0.76f, 0 }, 0);

		if (drawnTriangles > 0)
		{
			gl.glEnableClientState(GLPointerFunc.GL_VERTEX_ARRAY);
			if (wireframe)
			{
				// every edge, near or far
				gl.glDisable(GLLightingFunc.GL_LIGHTING);
				gl.glDisable(GL.GL_DEPTH_TEST);
				// dark, on the light sky
				gl.glColor3f(0.16f, 0.2f, 0.25f);
				gl.glLineWidth(1);
				for (Batch batch : new Batch[] { trackBatch, sceneryBatch })
				{
					if (batch.triangles == 0)
						continue;
					gl.glVertexPointer(3, GL.GL_FLOAT, 0, batch.lines);
					gl.glDrawArrays(GL.GL_LINES, 0, batch.triangles * 6);
				}
				gl.glEnable(GL.GL_DEPTH_TEST);
			}
			else
			{
				if (lighting)
					gl.glEnable(GLLightingFunc.GL_LIGHTING);
				else
					gl.glDisable(GLLightingFunc.GL_LIGHTING);
				gl.glEnableClientState(GLPointerFunc.GL_NORMAL_ARRAY);
				gl.glEnableClientState(GLPointerFunc.GL_COLOR_ARRAY);
				gl.glEnableClientState(GLPointerFunc.GL_TEXTURE_COORD_ARRAY);
				// a texture's clear parts (a fence's gaps) aren't drawn, and don't hide what is behind
				gl.glEnable(GL2.GL_ALPHA_TEST);
				gl.glAlphaFunc(GL.GL_GREATER, 0.02f);
				// the raceline layer's coordinates, for the second texture unit
				gl.glClientActiveTexture(GL.GL_TEXTURE1);
				gl.glEnableClientState(GLPointerFunc.GL_TEXTURE_COORD_ARRAY);
				gl.glClientActiveTexture(GL.GL_TEXTURE0);
				// what can't be seen through first
				for (Batch batch : new Batch[] { trackBatch, sceneryBatch })
				{
					if (batch.triangles == 0)
						continue;
					usePointers(gl, batch);
					for (int r = 0; r < batch.runs.size(); r++)
					{
						if (translucent.contains(batch.runTextures.get(r)))
							continue;
						bind(gl, batch.runTextures.get(r), batch.runRacelines.get(r), batch.runs.get(r)[2]);
						gl.glDrawArrays(GL.GL_TRIANGLES, batch.runs.get(r)[0], batch.runs.get(r)[1]);
					}
				}
				// OpenStreetMap's run-offs on the sides, before what can be seen through
				if (showRunoffs && mesh != null && mesh.runoffs.triangles.length > 0)
				{
					gl.glDisableClientState(GLPointerFunc.GL_COLOR_ARRAY);
					gl.glDisableClientState(GLPointerFunc.GL_NORMAL_ARRAY);
					gl.glDisableClientState(GLPointerFunc.GL_VERTEX_ARRAY);
					gl.glDisableClientState(GLPointerFunc.GL_TEXTURE_COORD_ARRAY);
					drawRunoffs(gl, mesh.runoffs);
					gl.glEnableClientState(GLPointerFunc.GL_VERTEX_ARRAY);
					gl.glEnableClientState(GLPointerFunc.GL_TEXTURE_COORD_ARRAY);
					gl.glEnableClientState(GLPointerFunc.GL_NORMAL_ARRAY);
					gl.glEnableClientState(GLPointerFunc.GL_COLOR_ARRAY);
				}
				// then the strips with textures that can be seen through, blended as the games do
				// (a fence's wires fade with the distance instead of breaking up), from the
				// farthest from the camera to the nearest, as Speed Dreams sorts its transparent
				// objects, so a near one doesn't hide one behind it
				gl.glEnable(GL.GL_BLEND);
				gl.glBlendFunc(GL.GL_SRC_ALPHA, GL.GL_ONE_MINUS_SRC_ALPHA);
				List<SeeThrough> seeThrough = new ArrayList<SeeThrough>(trackBatch.seeThrough);
				seeThrough.addAll(sceneryBatch.seeThrough);
				int count = seeThrough.size();
				Integer[] order = new Integer[count];
				double[] distance = new double[count];
				for (int i = 0; i < count; i++)
				{
					float[] center = seeThrough.get(i).center;
					double dx = center[0] - eye[0], dy = center[1] - eye[1], dz = center[2] - eye[2];
					distance[i] = dx * dx + dy * dy + dz * dz;
					order[i] = i;
				}
				java.util.Arrays.sort(order, (i, j) -> Double.compare(distance[j], distance[i]));
				SeeThrough bound = null;
				Batch pointed = null;
				for (int i : order)
				{
					SeeThrough strip = seeThrough.get(i);
					if (strip.batch != pointed)
					{
						usePointers(gl, strip.batch);
						pointed = strip.batch;
					}
					// neighbors often have the same texture: bind only what changes
					if (bound == null || strip.texture != bound.texture || strip.layer != bound.layer || strip.faces != bound.faces)
						bind(gl, strip.texture, strip.layer, strip.faces);
					bound = strip;
					gl.glDrawArrays(GL.GL_TRIANGLES, strip.first, strip.count);
				}
				// the start lights, on or off as the race's clock says; unlit, as in the game
				double clock = startClock;
				if (!trackBatch.lightRuns.isEmpty())
				{
					gl.glDisable(GLLightingFunc.GL_LIGHTING);
					usePointers(gl, trackBatch);
				}
				for (LightRun light : trackBatch.lightRuns)
				{
					bind(gl, lightOn(light.role, light.index, clock) ? light.on : light.off, null, DOUBLE_SIDED);
					gl.glDrawArrays(GL.GL_TRIANGLES, light.first, light.count);
				}
				if (showCameras)
				{
					// drawn here, not from the arrays: their size follows the distance
					gl.glDisableClientState(GLPointerFunc.GL_COLOR_ARRAY);
					gl.glDisableClientState(GLPointerFunc.GL_NORMAL_ARRAY);
					gl.glDisableClientState(GLPointerFunc.GL_VERTEX_ARRAY);
					gl.glDisableClientState(GLPointerFunc.GL_TEXTURE_COORD_ARRAY);
					drawCameraMarkers(gl, mesh, eye);
					gl.glEnableClientState(GLPointerFunc.GL_VERTEX_ARRAY);
					gl.glEnableClientState(GLPointerFunc.GL_TEXTURE_COORD_ARRAY);
					gl.glEnableClientState(GLPointerFunc.GL_NORMAL_ARRAY);
				}
				gl.glDisable(GL.GL_BLEND);
				gl.glActiveTexture(GL.GL_TEXTURE1);
				gl.glDisable(GL.GL_TEXTURE_2D);
				gl.glActiveTexture(GL.GL_TEXTURE0);
				gl.glClientActiveTexture(GL.GL_TEXTURE1);
				gl.glDisableClientState(GLPointerFunc.GL_TEXTURE_COORD_ARRAY);
				gl.glClientActiveTexture(GL.GL_TEXTURE0);
				gl.glDisable(GL.GL_TEXTURE_2D);
				gl.glDisable(GL2.GL_ALPHA_TEST);
				gl.glDisableClientState(GLPointerFunc.GL_TEXTURE_COORD_ARRAY);
				gl.glDisableClientState(GLPointerFunc.GL_NORMAL_ARRAY);
				gl.glDisableClientState(GLPointerFunc.GL_COLOR_ARRAY);
				gl.glDisable(GLLightingFunc.GL_LIGHTING);
				gl.glDisable(GL.GL_CULL_FACE);
			}
			gl.glDisableClientState(GLPointerFunc.GL_VERTEX_ARRAY);
		}

		// wait for the drawing, so the time shown is the real frame time
		gl.glFinish();
		double ms = (System.nanoTime() - start) / 1e6;

		if (zoomFactor != 0)
		{
			double factor = zoomFactor;
			zoomFactor = 0;
			camera.zoom(factor, roadUnder(gl, zoomX, zoomY));
			window.requestRedraw();
		}

		window.frameDrawn(ms, drawnTriangles);
	}

	/** The sky: a vertical gradient behind everything. */
	private void drawBackground(GL2 gl)
	{
		gl.glDisable(GL.GL_DEPTH_TEST);
		gl.glDisable(GLLightingFunc.GL_LIGHTING);
		gl.glMatrixMode(GLMatrixFunc.GL_PROJECTION);
		gl.glLoadIdentity();
		gl.glMatrixMode(GLMatrixFunc.GL_MODELVIEW);
		gl.glLoadIdentity();
		// the track is shaded flat: blend the sky's colors
		gl.glShadeModel(GLLightingFunc.GL_SMOOTH);
		gl.glBegin(GL2.GL_QUADS);
		// a light sky, paler toward the bottom
		gl.glColor3f(0.86f, 0.9f, 0.93f);
		gl.glVertex2f(-1, -1);
		gl.glVertex2f(1, -1);
		gl.glColor3f(0.62f, 0.74f, 0.86f);
		gl.glVertex2f(1, 1);
		gl.glVertex2f(-1, 1);
		gl.glEnd();
		gl.glShadeModel(GLLightingFunc.GL_FLAT);
		gl.glEnable(GL.GL_DEPTH_TEST);
	}

	/** @return the point of the road drawn at a pixel (from the top left), or null when there is none */
	private double[] roadUnder(GL2 gl, int x, int y)
	{
		if (x < 0 || y < 0 || x >= width || y >= height)
			return null;
		FloatBuffer depth = Buffers.newDirectFloatBuffer(1);
		gl.glReadPixels(x, height - 1 - y, 1, 1, GL2.GL_DEPTH_COMPONENT, GL.GL_FLOAT, depth);
		float z = depth.get(0);
		if (z >= 1)
			return null;

		double[] modelview = new double[16], projection = new double[16];
		int[] viewport = { 0, 0, width, height };
		gl.glGetDoublev(GLMatrixFunc.GL_MODELVIEW_MATRIX, modelview, 0);
		gl.glGetDoublev(GLMatrixFunc.GL_PROJECTION_MATRIX, projection, 0);
		double[] point = new double[3];
		if (!glu.gluUnProject(x + 0.5, height - 1 - y + 0.5, z, modelview, 0, projection, 0, viewport, 0, point, 0))
			return null;
		return point;
	}

	/**
	 * The arrays one set of strips is drawn from: their triangles sorted by
	 * texture and sidedness, in runs.
	 */
	private static final class Batch
	{
		FloatBuffer		vertices, normals, colors, texCoords, racelineCoords, lines;
		int				triangles;
		// the texture and raceline texture of each run, its first vertex, its vertex
		// count and how it is culled
		final List<Texture>		runTextures		= new ArrayList<Texture>();
		final List<Texture>		runRacelines	= new ArrayList<Texture>();
		final List<int[]>		runs			= new ArrayList<int[]>();
		// the strips with textures that can be seen through, drawn one by one
		final List<SeeThrough>	seeThrough		= new ArrayList<SeeThrough>();
		// the start lights, drawn last, each with its on or its off texture
		final List<LightRun>	lightRuns		= new ArrayList<LightRun>();
		final java.util.Set<Texture>	clamped	= new HashSet<Texture>();
		// what the arrays were made from: the strips, the textures they use, the
		// coloring, the height exaggeration and the heights colored by
		List<TrackScene.Strip>	strips;
		Map<String, Texture>	textures;
		Coloring				coloring;
		double					heightScale, minZ, maxZ;
	}

	/** Points OpenGL at a batch's arrays */
	private static void usePointers(GL2 gl, Batch batch)
	{
		gl.glVertexPointer(3, GL.GL_FLOAT, 0, batch.vertices);
		gl.glNormalPointer(GL.GL_FLOAT, 0, batch.normals);
		gl.glColorPointer(3, GL.GL_FLOAT, 0, batch.colors);
		gl.glTexCoordPointer(2, GL.GL_FLOAT, 0, batch.texCoords);
		gl.glClientActiveTexture(GL.GL_TEXTURE1);
		gl.glTexCoordPointer(2, GL.GL_FLOAT, 0, batch.racelineCoords);
		gl.glClientActiveTexture(GL.GL_TEXTURE0);
	}

	/**
	 * Builds the vertex, normal, color, texture and edge arrays from trackgen's
	 * strips: the track's each time, the terrain's and objects' only when they
	 * or how they are drawn changed.
	 */
	private void fillBuffers(GL2 gl, RoadMesh mesh)
	{
		List<TrackScene.Strip> strips = mesh.scene == null ? new ArrayList<TrackScene.Strip>() : mesh.scene.strips;

		// the textures
		boolean textured = coloring == Coloring.TEXTURE;
		Map<String, Texture> stripTextures = new HashMap<String, Texture>();
		List<String> missing = new ArrayList<String>();
		if (textured)
		{
			for (int i = 0; i < mesh.textureNames.length; i++)
			{
				Texture texture = texture(gl, mesh.textureFiles[i]);
				stripTextures.put(mesh.textureNames[i], texture);
				if (texture == null)
				{
					File file = mesh.textureFiles[i];
					String error = file == null ? null : textureErrors.get(textureKey(file));
					missing.add(TrackScene.textureDisplayName(mesh.textureNames[i]) + (file == null ? ": not found" : ": " + error));
				}
			}
		}
		window.texturesMissing(missing);

		List<TrackScene.Strip> track = new ArrayList<TrackScene.Strip>(), scenery = new ArrayList<TrackScene.Strip>();
		for (TrackScene.Strip strip : strips)
			(strip.part == TrackScene.Part.TERRAIN || strip.part == TrackScene.Part.OBJECT ? scenery : track).add(strip);
		fillBatch(trackBatch, track, stripTextures, mesh);
		if (sceneryChanged(scenery, stripTextures, mesh))
			fillBatch(sceneryBatch, scenery, stripTextures, mesh);
		clamped.clear();
		clamped.addAll(trackBatch.clamped);
		clamped.addAll(sceneryBatch.clamped);
		drawnTriangles = trackBatch.triangles + sceneryBatch.triangles;
	}

	/** @return whether the terrain's and objects' arrays have to be made again */
	private boolean sceneryChanged(List<TrackScene.Strip> strips, Map<String, Texture> stripTextures, RoadMesh mesh)
	{
		Batch b = sceneryBatch;
		if (b.strips == null || b.strips.size() != strips.size() || b.coloring != coloring || b.heightScale != heightScale)
			return true;
		// the same strips: the scene keeps them while their files don't change
		for (int i = 0; i < strips.size(); i++)
			if (b.strips.get(i) != strips.get(i))
				return true;
		// colored by height between the whole scene's lowest and highest points
		if (coloring == Coloring.HEIGHT && (b.minZ != mesh.minZ || b.maxZ != mesh.maxZ))
			return true;
		// a texture loaded again (another OpenGL context, or its file changed)
		for (Map.Entry<String, Texture> e : b.textures.entrySet())
			if (stripTextures.get(e.getKey()) != e.getValue())
				return true;
		return false;
	}

	/** Builds a batch's arrays from its strips. */
	private void fillBatch(Batch batch, List<TrackScene.Strip> strips, Map<String, Texture> stripTextures, RoadMesh mesh)
	{
		boolean textured = coloring == Coloring.TEXTURE;
		int triangles = 0;
		for (TrackScene.Strip strip : strips)
			triangles += strip.triangles().length / 3;
		float[] v = new float[triangles * 9], n = new float[triangles * 9], c = new float[triangles * 9], t = new float[triangles * 6], rt = new float[triangles * 6], l = new float[triangles * 18];

		// the strips sorted by texture and sidedness so each is bound and culled once
		List<TrackScene.Strip> sorted = new ArrayList<TrackScene.Strip>(strips);
		if (textured)
			sorted.sort((a, b) -> faces(a) != faces(b) ? Integer.compare(faces(a), faces(b)) :
				!a.texture.equals(b.texture) ? a.texture.compareTo(b.texture) : String.valueOf(a.racelineTexture).compareTo(String.valueOf(b.racelineTexture)));
		else
			sorted.sort((a, b) -> Integer.compare(faces(a), faces(b)));
		// the start lights last, out of the runs, as their textures change
		sorted.sort((a, b) -> Boolean.compare(a.part == TrackScene.Part.TRACK_LIGHT, b.part == TrackScene.Part.TRACK_LIGHT));

		batch.runs.clear();
		batch.runTextures.clear();
		batch.runRacelines.clear();
		batch.seeThrough.clear();
		batch.lightRuns.clear();
		batch.clamped.clear();
		Map<String, Texture> used = new HashMap<String, Texture>();
		float scale = (float) heightScale;
		double heightRange = Math.max(1e-6, mesh.maxZ - mesh.minZ);
		int tri = 0;
		for (TrackScene.Strip strip : sorted)
		{
			Texture texture = textured ? stripTextures.get(strip.texture) : null;
			Texture layer = textured && strip.racelineTexture != null ? stripTextures.get(strip.racelineTexture) : null;
			if (textured)
			{
				used.put(strip.texture, texture);
				if (strip.racelineTexture != null)
					used.put(strip.racelineTexture, layer);
			}
			if (strip.clamp && texture != null)
				batch.clamped.add(texture);
			int[] order = strip.triangles();
			if (strip.part == TrackScene.Part.TRACK_LIGHT)
			{
				Texture off = textured && strip.textureOff != null ? stripTextures.get(strip.textureOff) : null;
				if (off != null)
					batch.clamped.add(off);
				batch.lightRuns.add(new LightRun(texture, off, strip.lightRole, strip.lightIndex, tri * 3, order.length));
			}
			else
			{
				int last = batch.runs.size() - 1;
				if (batch.runs.isEmpty() || batch.runTextures.get(last) != texture || batch.runRacelines.get(last) != layer || batch.runs.get(last)[2] != faces(strip))
				{
					batch.runs.add(new int[] { tri * 3, 0, faces(strip) });
					batch.runTextures.add(texture);
					batch.runRacelines.add(layer);
				}
				batch.runs.get(batch.runs.size() - 1)[1] += order.length;
				if (translucent.contains(texture) && order.length > 0)
					batch.seeThrough.add(new SeeThrough(batch, strip, texture, layer, faces(strip), tri * 3, order.length, scale));
			}
			boolean flip = texture != null && texture.getMustFlipVertically();
			boolean flipLayer = layer != null && layer.getMustFlipVertically();
			// a texture is lit as it is; a missing one shows the surface's color
			// an object's material color when it has no texture
			float[] plain = texture != null ? new float[] { 1, 1, 1 } : coloring == Coloring.PLAIN ? partColor(strip.part) :
				strip.color != null ? strip.color : surfaceColor(strip.surface != null ? strip.surface : strip.texture);
			for (int k = 0; k < order.length; k += 3, tri++)
			{
				int a = order[k], b = order[k + 1], d = order[k + 2];
				float ax = strip.x(b) - strip.x(a), ay = strip.y(b) - strip.y(a), az = (strip.z(b) - strip.z(a)) * scale;
				float bx = strip.x(d) - strip.x(a), by = strip.y(d) - strip.y(a), bz = (strip.z(d) - strip.z(a)) * scale;
				float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
				if (Math.abs(nx) + Math.abs(ny) + Math.abs(nz) < 1e-12f)
				{
					// a cap's sliver: any normal
					nx = 0;
					ny = 0;
					nz = 1;
				}
				for (int corner = 0; corner < 3; corner++)
				{
					int i = order[k + corner], o = tri * 9 + corner * 3, to = tri * 6 + corner * 2;
					v[o] = strip.x(i);
					v[o + 1] = strip.y(i);
					v[o + 2] = strip.z(i) * scale;
					n[o] = nx;
					n[o + 1] = ny;
					n[o + 2] = nz;
					float[] rgb = texture == null && coloring == Coloring.HEIGHT ? heightColor((strip.z(i) - mesh.minZ) / heightRange) : plain;
					c[o] = rgb[0];
					c[o + 1] = rgb[1];
					c[o + 2] = rgb[2];
					t[to] = strip.u(i);
					t[to + 1] = flip ? 1 - strip.v(i) : strip.v(i);
					rt[to] = strip.racelineU(i);
					rt[to + 1] = flipLayer ? 1 - strip.racelineV(i) : strip.racelineV(i);
				}
				int[] edges = { a, b, b, d, d, a };
				for (int e = 0; e < 6; e++)
				{
					int o = tri * 18 + e * 3;
					l[o] = strip.x(edges[e]);
					l[o + 1] = strip.y(edges[e]);
					l[o + 2] = strip.z(edges[e]) * scale;
				}
			}
		}

		batch.vertices = Buffers.newDirectFloatBuffer(v);
		batch.normals = Buffers.newDirectFloatBuffer(n);
		batch.colors = Buffers.newDirectFloatBuffer(c);
		batch.texCoords = Buffers.newDirectFloatBuffer(t);
		batch.racelineCoords = Buffers.newDirectFloatBuffer(rt);
		batch.lines = Buffers.newDirectFloatBuffer(l);
		batch.triangles = tri;
		batch.strips = strips;
		batch.textures = used;
		batch.coloring = coloring;
		batch.heightScale = heightScale;
		batch.minZ = mesh.minZ;
		batch.maxZ = mesh.maxZ;
	}

	/**
	 * Each track camera where the game puts it: a pole from the ground, a body and
	 * a lens aimed at where its stretch starts, in its color, and a sign with its
	 * name turned to the viewer. Real size close by; further away bigger than
	 * that, so they can be found on the whole track, but still smaller on the
	 * screen the further they are. None for the camera looked from.
	 */
	/**
	 * OpenStreetMap's run-offs laid on the sides: flat colors, shaded by the sun as
	 * the lit track is, drawn a little nearer than the sides so they don't flicker
	 */
	private void drawRunoffs(GL2 gl, RunoffLayer layer)
	{
		float scale = (float) heightScale;
		gl.glActiveTexture(GL.GL_TEXTURE1);
		gl.glDisable(GL.GL_TEXTURE_2D);
		gl.glActiveTexture(GL.GL_TEXTURE0);
		gl.glDisable(GL.GL_TEXTURE_2D);
		gl.glDisable(GL.GL_CULL_FACE);
		gl.glDisable(GLLightingFunc.GL_LIGHTING);
		gl.glEnable(GL.GL_POLYGON_OFFSET_FILL);
		gl.glPolygonOffset(-1f, -4f);
		// the sun, as the lit track has it
		double sx = -0.35, sy = -0.55, sz = 0.76, sl = Math.sqrt(sx * sx + sy * sy + sz * sz);
		float[] t = layer.triangles, c = layer.colors;
		gl.glBegin(GL.GL_TRIANGLES);
		for (int i = 0, n = 0; i + 8 < t.length; i += 9, n += 3)
		{
			double ux = t[i + 3] - t[i], uy = t[i + 4] - t[i + 1], uz = (t[i + 5] - t[i + 2]) * scale;
			double vx = t[i + 6] - t[i], vy = t[i + 7] - t[i + 1], vz = (t[i + 8] - t[i + 2]) * scale;
			double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx, nl = Math.sqrt(nx * nx + ny * ny + nz * nz);
			float light = 1;
			if (lighting && nl > 0)
				light = (float) (0.55 + 0.45 * Math.abs(nx * sx + ny * sy + nz * sz) / (nl * sl));
			gl.glColor3f(c[n] * light, c[n + 1] * light, c[n + 2] * light);
			gl.glVertex3f(t[i], t[i + 1], t[i + 2] * scale);
			gl.glVertex3f(t[i + 3], t[i + 4], t[i + 5] * scale);
			gl.glVertex3f(t[i + 6], t[i + 7], t[i + 8] * scale);
		}
		gl.glEnd();
		gl.glDisable(GL.GL_POLYGON_OFFSET_FILL);
		if (lighting)
			gl.glEnable(GLLightingFunc.GL_LIGHTING);
	}

	private void drawCameraMarkers(GL2 gl, RoadMesh mesh, double[] eye)
	{
		List<RoadMesh.CameraMarker> markers = mesh.cameraMarkers;
		if (markers == null || markers.isEmpty())
			return;
		float scale = (float) heightScale;
		gl.glActiveTexture(GL.GL_TEXTURE1);
		gl.glDisable(GL.GL_TEXTURE_2D);
		gl.glActiveTexture(GL.GL_TEXTURE0);
		gl.glDisable(GL.GL_CULL_FACE);
		for (RoadMesh.CameraMarker m : markers)
		{
			float ground = m.ground * scale, top = ground + m.height;
			double dx = m.x - eye[0], dy = m.y - eye[1], dz = top - eye[2];
			double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
			if (distance < 3)
				continue;
			// real size close by; further away they grow, but more slowly than the distance, so they get smaller on the screen
			float s = (float) Math.max(1, Math.pow(distance / 40, 0.5));
			float fx = m.aimX, fy = m.aimY;
			gl.glDisable(GL.GL_TEXTURE_2D);
			if (lighting)
				gl.glEnable(GLLightingFunc.GL_LIGHTING);
			if (top - ground > 0.6f * s)
				box(gl, m.x, m.y, ground, top - 0.6f * s, fx, fy, 0.15f * s, 0.15f * s, 0.3f, 0.3f, 0.3f);
			box(gl, m.x - fx * 0.4f * s, m.y - fy * 0.4f * s, top - 0.6f * s, top + 0.6f * s, fx, fy, 1.6f * s, 0.9f * s,
				m.color[0], m.color[1], m.color[2]);
			box(gl, m.x + fx * 0.6f * s, m.y + fy * 0.6f * s, top - 0.35f * s, top + 0.35f * s, fx, fy, 0.5f * s, 0.6f * s,
				0.12f, 0.12f, 0.15f);
			// the name, facing the viewer
			Texture name = m.nameImage == null ? null : texture(gl, m.nameImage);
			double flat = Math.hypot(dx, dy);
			// the viewer's right
			float rx = flat < 1e-6 ? 1 : (float) (dy / flat), ry = flat < 1e-6 ? 0 : (float) (-dx / flat);
			float w = 0.45f * s * Math.max(4, m.name.length()), h = 1.1f * s, z = top + 1.0f * s;
			gl.glDisable(GLLightingFunc.GL_LIGHTING);
			if (name != null)
			{
				name.enable(gl);
				name.bind(gl);
				gl.glTexEnvi(GL2.GL_TEXTURE_ENV, GL2.GL_TEXTURE_ENV_MODE, GL2.GL_MODULATE);
				gl.glColor3f(1, 1, 1);
			}
			else
				gl.glColor3f(m.color[0], m.color[1], m.color[2]);
			float top0 = name != null && name.getMustFlipVertically() ? 0 : 1, bottom0 = 1 - top0;
			gl.glBegin(GL2.GL_QUADS);
			gl.glTexCoord2f(0, bottom0);
			gl.glVertex3f(m.x - rx * w / 2, m.y - ry * w / 2, z);
			gl.glTexCoord2f(1, bottom0);
			gl.glVertex3f(m.x + rx * w / 2, m.y + ry * w / 2, z);
			gl.glTexCoord2f(1, top0);
			gl.glVertex3f(m.x + rx * w / 2, m.y + ry * w / 2, z + h);
			gl.glTexCoord2f(0, top0);
			gl.glVertex3f(m.x - rx * w / 2, m.y - ry * w / 2, z + h);
			gl.glEnd();
		}
		gl.glDisable(GL.GL_TEXTURE_2D);
		gl.glDisable(GLLightingFunc.GL_LIGHTING);
	}

	/** A box standing from z0 to z1 at (x, y), its length along (fx, fy), with a normal for each face. */
	private static void box(GL2 gl, float x, float y, float z0, float z1, float fx, float fy, float length, float width,
		float r, float g, float b)
	{
		float rx = fy, ry = -fx;
		float[][] c = new float[8][];
		int k = 0;
		for (int up = 0; up < 2; up++)
			for (int a = -1; a <= 1; a += 2)
				for (int d = -1; d <= 1; d += 2)
					c[k++] = new float[] { x + fx * a * length / 2 + rx * d * width / 2, y + fy * a * length / 2 + ry * d * width / 2,
						up == 0 ? z0 : z1 };
		int[][] faces = { { 0, 2, 3, 1 }, { 4, 5, 7, 6 }, { 0, 1, 5, 4 }, { 2, 6, 7, 3 }, { 0, 4, 6, 2 }, { 1, 3, 7, 5 } };
		float[][] normals = { { 0, 0, -1 }, { 0, 0, 1 }, { -fx, -fy, 0 }, { fx, fy, 0 }, { -rx, -ry, 0 }, { rx, ry, 0 } };
		gl.glColor3f(r, g, b);
		gl.glBegin(GL2.GL_QUADS);
		for (int f = 0; f < faces.length; f++)
		{
			gl.glNormal3f(normals[f][0], normals[f][1], normals[f][2]);
			for (int i : faces[f])
				gl.glVertex3f(c[i][0], c[i][1], c[i][2]);
		}
		gl.glEnd();
	}

	/** A start light: its textures, role and index, and where it is in the arrays. */
	private static final class LightRun
	{
		final Texture	on, off;
		final String	role;
		final int		index, first, count;

		LightRun(Texture on, Texture off, String role, int index, int first, int count)
		{
			this.on = on;
			this.off = off;
			this.role = role;
			this.index = index;
			this.first = first;
			this.count = count;
		}
	}

	/** A strip with a texture that can be seen through: where it is in the arrays, and its middle. */
	private static final class SeeThrough
	{
		final Batch		batch;
		final Texture	texture, layer;
		final int		faces, first, count;
		final float[]	center;

		SeeThrough(Batch batch, TrackScene.Strip strip, Texture texture, Texture layer, int faces, int first, int count, float scale)
		{
			this.batch = batch;
			this.texture = texture;
			this.layer = layer;
			this.faces = faces;
			this.first = first;
			this.count = count;
			// the middle of its bounds
			float x0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y0 = Float.MAX_VALUE, y1 = -Float.MAX_VALUE, z0 = Float.MAX_VALUE, z1 = -Float.MAX_VALUE;
			for (int i = 0; i < strip.size(); i++)
			{
				x0 = Math.min(x0, strip.x(i));
				x1 = Math.max(x1, strip.x(i));
				y0 = Math.min(y0, strip.y(i));
				y1 = Math.max(y1, strip.y(i));
				z0 = Math.min(z0, strip.z(i));
				z1 = Math.max(z1, strip.z(i));
			}
			center = new float[] { (x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2 * scale };
		}
	}

	/** Binds a run's texture and raceline layer, and culls as the game does. */
	private void bind(GL2 gl, Texture texture, Texture layer, int faces)
	{
		// the raceline layer is multiplied in, and doesn't repeat, as in the game
		if (!raceline)
			layer = null;
		gl.glActiveTexture(GL.GL_TEXTURE1);
		if (layer != null)
		{
			layer.enable(gl);
			layer.bind(gl);
			gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, GL.GL_CLAMP_TO_EDGE);
			gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, GL.GL_CLAMP_TO_EDGE);
			gl.glTexEnvi(GL2.GL_TEXTURE_ENV, GL2.GL_TEXTURE_ENV_MODE, GL2.GL_MODULATE);
		}
		else
			gl.glDisable(GL.GL_TEXTURE_2D);
		gl.glActiveTexture(GL.GL_TEXTURE0);
		if (texture != null)
		{
			texture.enable(gl);
			texture.bind(gl);
			int wrap = clamped.contains(texture) ? GL.GL_CLAMP_TO_EDGE : GL.GL_REPEAT;
			gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, wrap);
			gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, wrap);
		}
		else
			gl.glDisable(GL.GL_TEXTURE_2D);
		// the game culls one-sided surfaces only; a fence's two faces always,
		// as they are in the same place and would show through each other
		if (culling && faces == ONE_SIDED || faces == BACK_TO_BACK)
			gl.glEnable(GL.GL_CULL_FACE);
		else
			gl.glDisable(GL.GL_CULL_FACE);
	}

	// how a run of strips is culled
	private static final int	ONE_SIDED		= 0;
	private static final int	DOUBLE_SIDED	= 1;
	private static final int	BACK_TO_BACK	= 2;

	private static int faces(TrackScene.Strip strip)
	{
		return strip.backToBack ? BACK_TO_BACK : strip.doubleSided ? DOUBLE_SIDED : ONE_SIDED;
	}

	/** Plain colors that tell the road, borders, sides, barriers, terrain and objects apart. */
	private static float[] partColor(TrackScene.Part part)
	{
		switch (part == null ? TrackScene.Part.ROAD : part)
		{
		case BORDER:
			return new float[] { 0.72f, 0.7f, 0.66f };
		case SIDE:
			return new float[] { 0.5f, 0.58f, 0.48f };
		case BARRIER:
			return new float[] { 0.78f, 0.78f, 0.8f };
		case TURN_MARK:
			return new float[] { 0.86f, 0.62f, 0.24f };
		case START_BRIDGE:
			return new float[] { 0.62f, 0.5f, 0.72f };
		case PIT_BUILDING:
			return new float[] { 0.82f, 0.8f, 0.72f };
		case PIT_DOOR:
			return new float[] { 0.44f, 0.52f, 0.66f };
		case CROSSING:
			return new float[] { 0.7f, 0.66f, 0.6f };
		case TERRAIN:
			return new float[] { 0.42f, 0.52f, 0.36f };
		case OBJECT:
			return new float[] { 0.66f, 0.56f, 0.46f };
		default:
			return new float[] { 0.6f, 0.64f, 0.63f };
		}
	}

	private static String textureKey(File file)
	{
		return file.getAbsolutePath() + "|" + file.lastModified();
	}

	/** @return whether some of the image can be seen through */
	private static boolean seeThrough(BufferedImage image)
	{
		if (!image.getColorModel().hasAlpha())
			return false;
		int[] row = new int[image.getWidth()];
		for (int y = 0; y < image.getHeight(); y++)
		{
			image.getRGB(0, y, row.length, 1, row, 0, row.length);
			for (int argb : row)
				if ((argb >>> 24) < 250)
					return true;
		}
		return false;
	}

	/** @return whether some of an SGI image can be seen through */
	private static boolean seeThrough(TextureData data)
	{
		if (data.getPixelFormat() != GL.GL_RGBA || !(data.getBuffer() instanceof ByteBuffer))
			return false;
		ByteBuffer pixels = ((ByteBuffer) data.getBuffer()).duplicate();
		pixels.rewind();
		int size = data.getWidth() * data.getHeight() * 4;
		for (int i = 3; i < size && i < pixels.limit(); i += 4)
			if ((pixels.get(i) & 0xff) < 250)
				return true;
		return false;
	}

	/** @return the texture of an image file, loaded once, or null when it can't be read */
	private Texture texture(GL2 gl, File file)
	{
		if (file == null)
			return null;
		String key = textureKey(file);
		Texture texture = textures.get(key);
		if (texture != null || textureErrors.containsKey(key))
			return texture;
		try
		{
			String name = file.getName().toLowerCase();
			if (name.endsWith(".rgb") || name.endsWith(".rgba") || name.endsWith(".sgi") || name.endsWith(".bw"))
			{
				TextureData data = TextureIO.newTextureData(gl.getGLProfile(), file, true, TextureIO.SGI);
				texture = TextureIO.newTexture(data);
				if (seeThrough(data))
					translucent.add(texture);
			}
			else
			{
				BufferedImage image = ImageIO.read(file);
				if (image == null)
					throw new java.io.IOException("not an image ImageIO can read");
				texture = AWTTextureIO.newTexture(gl.getGLProfile(), image, true);
				if (seeThrough(image))
					translucent.add(texture);
			}
			texture.setTexParameteri(gl, GL.GL_TEXTURE_WRAP_S, GL.GL_REPEAT);
			texture.setTexParameteri(gl, GL.GL_TEXTURE_WRAP_T, GL.GL_REPEAT);
			texture.setTexParameteri(gl, GL.GL_TEXTURE_MIN_FILTER, GL.GL_LINEAR_MIPMAP_LINEAR);
			texture.setTexParameteri(gl, GL.GL_TEXTURE_MAG_FILTER, GL.GL_LINEAR);
			if (anisotropy > 1)
				texture.setTexParameterf(gl, GL.GL_TEXTURE_MAX_ANISOTROPY_EXT, anisotropy);
			textures.put(key, texture);
		}
		catch (Exception | LinkageError e)
		{
			textureErrors.put(key, e.getMessage() == null ? e.toString() : e.getMessage());
		}
		return texture;
	}

	/** A muted gray with a slight tint that tells surfaces apart. */
	private static float[] surfaceColor(String surface)
	{
		int h = surface == null ? 0 : surface.hashCode() & 0x7fffffff;
		float hue = (h % 360) / 360f;
		float saturation = (10 + (h >> 9) % 18) / 100f;
		float brightness = (58 + (h >> 4) % 18) / 100f;
		int rgb = java.awt.Color.HSBtoRGB(hue, saturation, brightness);
		return new float[] { ((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f };
	}

	/** Low is teal, high is amber. */
	private static float[] heightColor(double t)
	{
		float[][] stops = { { 46, 110, 120 }, { 120, 150, 110 }, { 214, 170, 90 }, { 205, 110, 70 } };
		t = Math.max(0, Math.min(1, t)) * (stops.length - 1);
		int i = Math.min(stops.length - 2, (int) t);
		float f = (float) (t - i);
		float[] a = stops[i], b = stops[i + 1];
		return new float[] { (a[0] + (b[0] - a[0]) * f) / 255, (a[1] + (b[1] - a[1]) * f) / 255, (a[2] + (b[2] - a[2]) * f) / 255 };
	}
}
