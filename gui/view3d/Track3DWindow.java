/*
 *   Track3DWindow.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package gui.view3d;

import java.io.File;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.prefs.Preferences;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.ToolTipManager;

import com.jogamp.opengl.GLCapabilities;
import com.jogamp.opengl.GLException;
import com.jogamp.opengl.GLProfile;
import com.jogamp.opengl.awt.GLCanvas;

import gui.EditorFrame;
import utils.Properties;
import utils.TrackData;
import utils.circuit.GameTrack;

/**
 * A separate window that shows the open track's road in 3D and follows every edit
 * made in the main window. Left-drag rotates, right-drag (or Shift and left-drag)
 * pans, the wheel zooms toward the road under the cursor, a double-click fits the
 * track in the window. Looking around (as in Street View), the eye stays where it
 * is: a drag turns the view, the wheel changes the field of view, a double-click
 * steps to the road there.
 */
public class Track3DWindow extends JFrame
{
	private static final long serialVersionUID = 1L;

	private static Track3DWindow	instance;
	// some Windows drivers offer multisampling only in pixel formats AWT can't give a window
	private static boolean			multisampling	= true;

	private final EditorFrame		editorFrame;
	private final GLCanvas			canvas;
	private final Track3DRenderer	renderer;
	// plays a lap from the track's cameras
	private final CameraPlayer		player;
	private final Runnable			trackListener;
	private final JLabel			trackLabel		= new JLabel();
	private final JLabel			frameLabel		= new JLabel();
	private final JLabel			textureLabel	= new JLabel();
	// the terrain or objects shown are missing or older than the track
	private final JLabel			trackgenLabel	= new JLabel();
	private final JButton			regenerateButton	= new JButton("Regenerate");
	private final JToggleButton		wireframeButton	= new JToggleButton("Wireframe");
	private final JToggleButton		lightingButton	= new JToggleButton("Lighting", true);
	private final JToggleButton		cullingButton	= new JToggleButton("Cull");
	private final JToggleButton		racelineButton	= new JToggleButton("Raceline");
	private final JToggleButton		terrainButton	= new JToggleButton("Terrain");
	private final JToggleButton		objectsButton	= new JToggleButton("Objects");
	private final JToggleButton		buildingsButton	= new JToggleButton("Buildings");
	private final JToggleButton		treesButton		= new JToggleButton("Trees");
	private final JButton			camerasButton	= new JButton("Cameras ▾");
	private final JToggleButton		showCamerasButton	= new JToggleButton("Show cameras");
	private final JToggleButton		playButton		= new JToggleButton("Play cameras");
	private final JToggleButton		driveButton		= new JToggleButton("Drive");
	private final JToggleButton		lookButton		= new JToggleButton("Look around");
	private final JComboBox<String>	colorBox		= new JComboBox<String>(new String[] { "textures", "by surface", "by height", "plain" });
	private final JComboBox<String>	heightBox		= new JComboBox<String>(new String[] { "1", "2", "5", "10" });
	private TrackData				shownTrack;
	private boolean					rebuildPending;
	private String					rendererName	= "";
	private int						lastX, lastY;
	private boolean					panning;
	// the track camera last looked from
	private int						cameraIndex		= -1;
	// the size and position when neither maximized nor minimized, which is what is saved
	private Rectangle				normalBounds;
	// called once the first frame is drawn, to close the loading splash
	private Runnable				whenDrawn;
	// gives the editor the camera and raceline layer, to keep in the track's project
	private final Supplier<String>	viewSource		= this::viewState;

	/**
	 * Opens the window, or brings it to the front. Opening can take a while on a big
	 * track, so a splash shows until the first frame is drawn. Then done gets null,
	 * or the error when the window can't open: the JOGL jars or their native
	 * libraries are missing, or there is no OpenGL.
	 */
	public static void open(EditorFrame editorFrame, Consumer<Throwable> done)
	{
		if (instance != null && instance.isDisplayable())
		{
			instance.setExtendedState(instance.getExtendedState() & ~ICONIFIED);
			instance.setVisible(true);
			instance.toFront();
			done.accept(null);
			return;
		}
		LoadingSplash splash = new LoadingSplash(editorFrame);
		// building the window keeps the event thread busy: give the splash time to show first
		Timer start = new Timer(100, e -> {
			splash.paintNow();
			try
			{
				create(editorFrame);
			}
			catch (Throwable t)
			{
				if (instance != null)
					instance.dispose();
				instance = null;
				splash.dispose();
				done.accept(t);
				return;
			}
			instance.whenDrawn(() -> {
				splash.dispose();
				done.accept(null);
			});
		});
		start.setRepeats(false);
		start.start();
	}

	private static void create(EditorFrame editorFrame)
	{
		try
		{
			instance = new Track3DWindow(editorFrame, multisampling);
			instance.setVisible(true);
		}
		catch (GLException e)
		{
			if (!multisampling)
				throw e;
			if (instance != null)
				instance.dispose();
			multisampling = false;
			instance = new Track3DWindow(editorFrame, false);
			instance.setVisible(true);
		}
		instance.toFront();
	}

	/** Runs whenDrawn after the first frame, or after a while if nothing gets drawn. */
	private void whenDrawn(Runnable whenDrawn)
	{
		this.whenDrawn = whenDrawn;
		// an OpenGL error while drawing is only printed: don't keep the splash up for it
		Timer timeout = new Timer(20000, e -> drawn());
		timeout.setRepeats(false);
		timeout.start();
	}

	private void drawn()
	{
		Runnable run = whenDrawn;
		whenDrawn = null;
		if (run != null)
			run.run();
	}

	/**
	 * A small window that says the 3D view is loading, shown while the event thread
	 * is busy building it.
	 */
	private static class LoadingSplash extends JWindow
	{
		private static final long serialVersionUID = 1L;

		LoadingSplash(EditorFrame editorFrame)
		{
			super(editorFrame);
			JLabel label = new JLabel("Loading the 3D view...");
			label.setFont(label.getFont().deriveFont(Font.BOLD, 14f));
			JPanel panel = new JPanel(new BorderLayout());
			panel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Color.GRAY),
				BorderFactory.createEmptyBorder(20, 32, 20, 32)));
			panel.add(label, BorderLayout.CENTER);
			setContentPane(panel);
			pack();
			setLocationRelativeTo(editorFrame);
			setAlwaysOnTop(true);
			setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
			setVisible(true);
		}

		/** Paints it now, as it can't be painted while the window is built. */
		void paintNow()
		{
			getRootPane().paintImmediately(0, 0, getRootPane().getWidth(), getRootPane().getHeight());
		}
	}

	private Track3DWindow(EditorFrame editorFrame, boolean multisample)
	{
		super("3D View");
		this.editorFrame = editorFrame;
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);

		// the OpenGL canvas is drawn by the system: Swing's popups have to be windows to show over it
		JPopupMenu.setDefaultLightWeightPopupEnabled(false);
		ToolTipManager.sharedInstance().setLightWeightPopupEnabled(false);

		GLProfile profile = GLProfile.getMaxFixedFunc(true);
		GLCapabilities capabilities = new GLCapabilities(profile);
		capabilities.setDepthBits(24);
		if (multisample)
		{
			capabilities.setSampleBuffers(true);
			capabilities.setNumSamples(4);
		}
		canvas = new GLCanvas(capabilities);
		renderer = new Track3DRenderer(this);
		canvas.addGLEventListener(renderer);
		canvas.setFocusable(true);
		player = new CameraPlayer(editorFrame, this, renderer);

		add(createToolBar(), BorderLayout.NORTH);
		restoreSettings();
		add(canvas, BorderLayout.CENTER);
		JPanel south = new JPanel(new BorderLayout());
		south.add(player.bar, BorderLayout.NORTH);
		south.add(createStatusBar(), BorderLayout.SOUTH);
		add(south, BorderLayout.SOUTH);
		add(player.editPanel, BorderLayout.EAST);
		addMouseAndKeys();

		restoreBounds();
		trackListener = new Runnable()
		{
			public void run()
			{
				trackChanged();
			}
		};
		editorFrame.getCircuitView().addTrackChangeListener(trackListener);
		// a terrain or object file read in the background: shown when it is
		TrackScene.setLoadedListener(trackListener);
		editorFrame.set3DViewSource(viewSource);
		addWindowListener(new WindowAdapter()
		{
			public void windowClosed(WindowEvent e)
			{
				// back to the view from before playing, which is kept
				player.setActive(false);
				editorFrame.getCircuitView().removeTrackChangeListener(trackListener);
				TrackScene.setLoadedListener(null);
				// the next window shows the track the same way
				String state = viewState();
				if (state != null)
					editorFrame.set3DView(state);
				editorFrame.remove3DViewSource(viewSource);
				saveBounds();
				drawn();
			}
		});
		// saved as it changes, so it is kept also when the editor quits with the window open
		addComponentListener(new ComponentAdapter()
		{
			public void componentMoved(ComponentEvent e)
			{
				boundsChanged();
			}

			public void componentResized(ComponentEvent e)
			{
				boundsChanged();
			}
		});
		addWindowStateListener(e -> saveBounds());

		rebuild();
	}

	private JToolBar createToolBar()
	{
		JToolBar toolBar = new JToolBar();
		toolBar.setFloatable(false);
		colorBox.setLightWeightPopupEnabled(false);
		heightBox.setLightWeightPopupEnabled(false);

		wireframeButton.setToolTipText("Show the edges of the triangles (W)");
		wireframeButton.addActionListener(e -> setWireframe(wireframeButton.isSelected()));
		lightingButton.setToolTipText("Light the track from above (L). When off, colors are flat.");
		lightingButton.addActionListener(e -> setLighting(lightingButton.isSelected()));
		cullingButton.setToolTipText("Hide the back of one-sided surfaces, as the game does: the road's underside disappears (C)");
		cullingButton.addActionListener(e -> setCulling(cullingButton.isSelected()));
		racelineButton.setToolTipText("Show the raceline layer that a raceline export adds to the road (R). On by default when a road surface has a raceline texture.");
		racelineButton.addActionListener(e -> setRaceline(racelineButton.isSelected()));
		terrainButton.setToolTipText("<html>Show the terrain trackgen made last (the track's -msh.ac file) (G).<br>" +
			"It is read from the file, so it doesn't follow your edits until you export the track again.</html>");
		terrainButton.addActionListener(e -> setTerrain());
		objectsButton.setToolTipText("<html>Show the objects trackgen placed last (the track's -obj-N.ac files) (O).<br>" +
			"They are read from the files, so they don't follow your edits until you export the track again.</html>");
		objectsButton.addActionListener(e -> setTerrain());
		buildingsButton.setToolTipText("<html>Show OpenStreetMap's buildings around the track as boxes with flat roofs, in their colors (B).<br>"
			+ "They're from the barrier import's download (its Buildings option) and stand on the elevation map's ground.<br>"
			+ "They're only shown here: trackgen doesn't build them, so the game doesn't have them.</html>");
		buildingsButton.addActionListener(e -> setTerrain());
		treesButton.setToolTipText("<html>Show OpenStreetMap's trees around the track (E): its single trees, and a tree every "
			+ (int) utils.geo.Trees.ROW_SPACING + " m along its rows of trees,<br>"
			+ "a cone for a conifer, a ball for the others, as tall and wide as OpenStreetMap says (else " + (int) utils.geo.Trees.DEFAULT_HEIGHT + " m high).<br>"
			+ "They're from the barrier import's download (its Trees option) and stand on the elevation map's ground.<br>"
			+ "They're only shown here: trackgen doesn't build them, so the game doesn't have them.</html>");
		treesButton.addActionListener(e -> setTerrain());
		JButton refresh = new JButton("Refresh");
		refresh.setToolTipText("<html>Build the view again from the track as it is now (F5): for changes it doesn't follow by itself,<br>" +
			"such as the Properties (Terrain Generation's road surface, surfaces and textures).</html>");
		refresh.addActionListener(e -> refresh());
		JButton fit = new JButton("Fit");
		fit.setToolTipText("Show the whole track from the current direction (F, or double-click)");
		fit.addActionListener(e -> frame());
		JButton top = new JButton("Top");
		top.setToolTipText("Look straight down (T)");
		top.addActionListener(e -> fit(true));
		JButton angled = new JButton("Angled");
		angled.setToolTipText("Look at the track at an angle (P)");
		angled.addActionListener(e -> fit(false));
		camerasButton.setToolTipText("<html>View everything one of the track's cameras covers (N for the next camera).<br>" +
			"The game turns it to follow a car and zooms in on it.</html>");
		camerasButton.addActionListener(e -> showCameras());
		showCamerasButton.setToolTipText("Show where the track's cameras are, in the colors the 2D view gives them (M)");
		showCamerasButton.addActionListener(e -> setShowCameras(showCamerasButton.isSelected()));
		lookButton.setToolTipText("<html>Stand still and look around, as in Street View (V): drag to turn, the wheel zooms in and out,<br>"
			+ "double-click the road to step there. In the main window, right-click the track and choose 3D view here to stand there.</html>");
		lookButton.addActionListener(e -> setLookAround(lookButton.isSelected()));
		JButton zoomIn = new JButton("+");
		zoomIn.setToolTipText("Zoom in (+, or the wheel)");
		zoomIn.addActionListener(e -> zoom(0.8));
		JButton zoomOut = new JButton("−");
		zoomOut.setToolTipText("Zoom out (-, or the wheel)");
		zoomOut.addActionListener(e -> zoom(1.25));
		colorBox.setToolTipText("How the road is colored");
		colorBox.setMaximumSize(colorBox.getPreferredSize());
		colorBox.addActionListener(e -> {
			int i = colorBox.getSelectedIndex();
			renderer.setColoring(Track3DRenderer.Coloring.values()[i]);
			saveSettings();
			requestRedraw();
		});
		heightBox.setToolTipText("Exaggerate the heights, for flat tracks");
		heightBox.setMaximumSize(heightBox.getPreferredSize());
		heightBox.addActionListener(e -> {
			renderer.setHeightScale(Double.parseDouble((String) heightBox.getSelectedItem()));
			saveSettings();
			requestRedraw();
		});

		toolBar.add(wireframeButton);
		toolBar.add(lightingButton);
		toolBar.add(cullingButton);
		toolBar.add(racelineButton);
		toolBar.add(terrainButton);
		toolBar.add(objectsButton);
		toolBar.add(buildingsButton);
		toolBar.add(treesButton);
		toolBar.add(refresh);
		toolBar.addSeparator();
		toolBar.add(fit);
		toolBar.add(top);
		toolBar.add(angled);
		toolBar.add(lookButton);
		toolBar.add(camerasButton);
		toolBar.add(showCamerasButton);
		toolBar.add(zoomIn);
		toolBar.add(zoomOut);
		toolBar.addSeparator();
		toolBar.add(new JLabel("Color "));
		toolBar.add(colorBox);
		toolBar.add(Box.createHorizontalStrut(8));
		toolBar.add(new JLabel("Height × "));
		toolBar.add(heightBox);
		toolBar.add(Box.createHorizontalGlue());
		playButton.setToolTipText("<html>Drive a lap and look from the track's cameras, as the game's road views do (space pauses).<br>"
			+ "The strip below shows which camera covers each part of the lap; Edit Camera changes the current one.</html>");
		playButton.addActionListener(e -> play(playButton, driveButton, false));
		driveButton.setToolTipText("<html>Drive a lap from the driver's seat, along the racing line or the middle of the road (space pauses),<br>"
			+ "or through the pits at the pit lane's speed limit.<br>"
			+ "The strip below shows where the segments start: click it to go there.</html>");
		driveButton.addActionListener(e -> play(driveButton, playButton, true));
		toolBar.add(driveButton);
		toolBar.add(playButton);
		return toolBar;
	}

	private JPanel createStatusBar()
	{
		JPanel status = new JPanel(new BorderLayout());
		status.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
		JPanel left = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
		left.add(trackLabel);
		trackgenLabel.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 8));
		trackgenLabel.setForeground(new Color(0xB4, 0x5A, 0x09));
		left.add(trackgenLabel);
		regenerateButton.setToolTipText("<html>Save the track and export it again, so trackgen<br>" +
			"makes the terrain (-msh.ac) and objects (-obj-N.ac) from the track as it is now.</html>");
		regenerateButton.setMargin(new java.awt.Insets(0, 6, 0, 6));
		regenerateButton.addActionListener(e -> regenerate());
		regenerateButton.setVisible(false);
		left.add(regenerateButton);
		status.add(left, BorderLayout.WEST);
		textureLabel.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 0));
		status.add(textureLabel, BorderLayout.CENTER);
		status.add(frameLabel, BorderLayout.EAST);
		return status;
	}

	private void addMouseAndKeys()
	{
		MouseAdapter mouse = new MouseAdapter()
		{
			public void mousePressed(MouseEvent e)
			{
				canvas.requestFocusInWindow();
				lastX = e.getX();
				lastY = e.getY();
				panning = SwingUtilities.isRightMouseButton(e) || SwingUtilities.isMiddleMouseButton(e) || e.isShiftDown();
			}

			public void mouseDragged(MouseEvent e)
			{
				double scale = surfaceScale();
				double dx = (e.getX() - lastX) * scale, dy = (e.getY() - lastY) * scale;
				lastX = e.getX();
				lastY = e.getY();
				if (lookButton.isSelected())
					renderer.camera.turn(dx, dy, renderer.getHeight());
				else if (panning)
					renderer.camera.pan(dx, dy, renderer.getHeight());
				else
					renderer.camera.orbit(dx, dy);
				requestRedraw();
			}

			public void mouseClicked(MouseEvent e)
			{
				if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e))
				{
					if (lookButton.isSelected())
					{
						double scale = surfaceScale();
						renderer.stepTo((int) (e.getX() * scale), (int) (e.getY() * scale), PLACE_EYE);
						requestRedraw();
					}
					else
						frame();
				}
			}

			public void mouseWheelMoved(MouseWheelEvent e)
			{
				double scale = surfaceScale();
				if (lookButton.isSelected())
					renderer.camera.widen(Math.pow(1.15, e.getPreciseWheelRotation()));
				else
					renderer.zoomAt((int) (e.getX() * scale), (int) (e.getY() * scale), Math.pow(1.15, e.getPreciseWheelRotation()));
				requestRedraw();
			}
		};
		canvas.addMouseListener(mouse);
		canvas.addMouseMotionListener(mouse);
		canvas.addMouseWheelListener(mouse);

		canvas.addKeyListener(new KeyAdapter()
		{
			public void keyPressed(KeyEvent e)
			{
				double step = 20;
				switch (e.getKeyCode())
				{
				case KeyEvent.VK_W:
					wireframeButton.setSelected(!wireframeButton.isSelected());
					setWireframe(wireframeButton.isSelected());
					break;
				case KeyEvent.VK_L:
					lightingButton.setSelected(!lightingButton.isSelected());
					setLighting(lightingButton.isSelected());
					break;
				case KeyEvent.VK_C:
					cullingButton.setSelected(!cullingButton.isSelected());
					setCulling(cullingButton.isSelected());
					break;
				case KeyEvent.VK_R:
					racelineButton.setSelected(!racelineButton.isSelected());
					setRaceline(racelineButton.isSelected());
					break;
				case KeyEvent.VK_G:
					terrainButton.setSelected(!terrainButton.isSelected());
					setTerrain();
					break;
				case KeyEvent.VK_O:
					objectsButton.setSelected(!objectsButton.isSelected());
					setTerrain();
					break;
				case KeyEvent.VK_B:
					buildingsButton.setSelected(!buildingsButton.isSelected());
					setTerrain();
					break;
				case KeyEvent.VK_E:
					treesButton.setSelected(!treesButton.isSelected());
					setTerrain();
					break;
				case KeyEvent.VK_N:
					nextCamera();
					break;
				case KeyEvent.VK_V:
					setLookAround(!lookButton.isSelected());
					break;
				case KeyEvent.VK_F5:
					refresh();
					break;
				case KeyEvent.VK_M:
					showCamerasButton.setSelected(!showCamerasButton.isSelected());
					setShowCameras(showCamerasButton.isSelected());
					break;
				case KeyEvent.VK_SPACE:
					if (!player.isActive())
						return;
					player.setPlaying(!player.isPlaying());
					break;
				case KeyEvent.VK_F:
					frame();
					break;
				case KeyEvent.VK_P:
					fit(false);
					break;
				case KeyEvent.VK_T:
					fit(true);
					break;
				case KeyEvent.VK_PLUS:
				case KeyEvent.VK_EQUALS:
				case KeyEvent.VK_ADD:
					zoom(0.8);
					break;
				case KeyEvent.VK_MINUS:
				case KeyEvent.VK_SUBTRACT:
					zoom(1.25);
					break;
				case KeyEvent.VK_LEFT:
				case KeyEvent.VK_RIGHT:
				case KeyEvent.VK_UP:
				case KeyEvent.VK_DOWN:
				{
					int dx = e.getKeyCode() == KeyEvent.VK_LEFT ? -1 : e.getKeyCode() == KeyEvent.VK_RIGHT ? 1 : 0;
					int dy = e.getKeyCode() == KeyEvent.VK_UP ? -1 : e.getKeyCode() == KeyEvent.VK_DOWN ? 1 : 0;
					if (lookButton.isSelected())
						renderer.camera.turn(-dx * step * 2, -dy * step * 2, renderer.getHeight());
					else if (e.isShiftDown())
						renderer.camera.pan(-dx * step, -dy * step, renderer.getHeight());
					else
						renderer.camera.orbit(dx * step / 2, dy * step / 2);
					requestRedraw();
					break;
				}
				default:
					return;
				}
				e.consume();
			}
		});
	}

	/** @return OpenGL pixels per mouse unit (above 1 on a scaled display) */
	private double surfaceScale()
	{
		float[] scale = canvas.getCurrentSurfaceScale(new float[2]);
		return scale[1] > 0 ? scale[1] : 1;
	}

	private void setWireframe(boolean on)
	{
		renderer.setWireframe(on);
		saveSettings();
		requestRedraw();
	}

	private void setCulling(boolean on)
	{
		renderer.setCulling(on);
		saveSettings();
		requestRedraw();
	}

	private void setShowCameras(boolean on)
	{
		renderer.setShowCameras(on);
		saveSettings();
		requestRedraw();
	}

	private void setRaceline(boolean on)
	{
		renderer.setRaceline(on);
		rebuild();
	}

	/** The terrain or the objects were turned on or off */
	private void setTerrain()
	{
		saveSettings();
		rebuild();
	}

	private void setLighting(boolean on)
	{
		renderer.setLighting(on);
		saveSettings();
		requestRedraw();
	}

	/**
	 * Shows the track as it was shown last time: wireframe, lighting, culling, color
	 * and height exaggeration are the same for every track.
	 */
	private void restoreSettings()
	{
		Preferences preferences = Preferences.userNodeForPackage(Track3DWindow.class);
		wireframeButton.setSelected(preferences.getBoolean("View3DWireframe", false));
		lightingButton.setSelected(preferences.getBoolean("View3DLighting", true));
		cullingButton.setSelected(preferences.getBoolean("View3DCull", false));
		showCamerasButton.setSelected(preferences.getBoolean("View3DShowCameras", false));
		terrainButton.setSelected(preferences.getBoolean("View3DTerrain", false));
		objectsButton.setSelected(preferences.getBoolean("View3DObjects", false));
		buildingsButton.setSelected(preferences.getBoolean("View3DBuildings", false));
		treesButton.setSelected(preferences.getBoolean("View3DTrees", false));
		renderer.setShowCameras(showCamerasButton.isSelected());
		renderer.setWireframe(wireframeButton.isSelected());
		renderer.setLighting(lightingButton.isSelected());
		renderer.setCulling(cullingButton.isSelected());
		// read both first: setting one saves the other
		int color = preferences.getInt("View3DColor", 0);
		String height = preferences.get("View3DHeightScale", "1");
		if (color >= 0 && color < colorBox.getItemCount())
			colorBox.setSelectedIndex(color);
		// not an item: stays at 1
		heightBox.setSelectedItem(height);
	}

	private void saveSettings()
	{
		Preferences preferences = Preferences.userNodeForPackage(Track3DWindow.class);
		preferences.putBoolean("View3DWireframe", wireframeButton.isSelected());
		preferences.putBoolean("View3DLighting", lightingButton.isSelected());
		preferences.putBoolean("View3DCull", cullingButton.isSelected());
		preferences.putBoolean("View3DShowCameras", showCamerasButton.isSelected());
		preferences.putBoolean("View3DTerrain", terrainButton.isSelected());
		preferences.putBoolean("View3DObjects", objectsButton.isSelected());
		preferences.putBoolean("View3DBuildings", buildingsButton.isSelected());
		preferences.putBoolean("View3DTrees", treesButton.isSelected());
		preferences.putInt("View3DColor", colorBox.getSelectedIndex());
		preferences.put("View3DHeightScale", (String) heightBox.getSelectedItem());
	}

	/**
	 * @return the camera and raceline layer, kept in the track's project: the
	 *         camera's {@link OrbitCamera#state} without its field of view, 1 when
	 *         the raceline layer shows, and the field of view. Null when no track
	 *         is shown, or not yet the open one.
	 */
	private String viewState()
	{
		RoadMesh mesh = renderer.getMesh();
		if (shownTrack == null || shownTrack != editorFrame.getTrackData() || mesh == null || mesh.isEmpty())
			return null;
		double[] c = renderer.camera.state(renderer.getHeightScale());
		return String.format(Locale.ROOT, "%.5f %.5f %.3f %.3f %.3f %.3f %d %.2f", c[0], c[1], c[2], c[3], c[4], c[5],
			racelineButton.isSelected() ? 1 : 0, c[6]);
	}

	/** @return a {@link #viewState}'s numbers, or null when there is none or it can't be read */
	private static double[] parseViewState(String state)
	{
		if (state == null)
			return null;
		String[] parts = state.trim().split("\\s+");
		// the field of view was added later
		if (parts.length != 7 && parts.length != 8)
			return null;
		double[] values = new double[8];
		values[7] = OrbitCamera.FOV_DEGREES;
		try
		{
			for (int i = 0; i < parts.length; i++)
			{
				values[i] = Double.parseDouble(parts[i]);
				if (Double.isNaN(values[i]) || Double.isInfinite(values[i]))
					return null;
			}
		}
		catch (NumberFormatException e)
		{
			return null;
		}
		return values;
	}

	/**
	 * Starts or stops looking around from where the eye is, as in Street View; it
	 * stops playing the cameras or driving, the eye staying where they had it.
	 */
	private void setLookAround(boolean on)
	{
		lookButton.setSelected(on);
		if (on && player.isActive())
		{
			playButton.setSelected(false);
			driveButton.setSelected(false);
			player.setActive(false, true);
		}
		canvas.requestFocusInWindow();
		requestRedraw();
	}

	private void fit(boolean top)
	{
		setLookAround(false);
		player.setPlaying(false);
		RoadMesh mesh = renderer.getMesh();
		if (mesh != null && !mesh.isEmpty())
			renderer.camera.fit(mesh, renderer.getHeightScale(), top);
		requestRedraw();
	}

	private void frame()
	{
		setLookAround(false);
		player.setPlaying(false);
		RoadMesh mesh = renderer.getMesh();
		if (mesh != null && !mesh.isEmpty())
			renderer.camera.frame(mesh, renderer.getHeightScale());
		requestRedraw();
	}

	/** The menu of the track's cameras. */
	private void showCameras()
	{
		RoadMesh mesh = renderer.getMesh();
		if (mesh == null || mesh.cameras.isEmpty())
			return;
		JPopupMenu menu = new JPopupMenu();
		for (int i = 0; i < mesh.cameras.size(); i++)
		{
			final int index = i;
			JMenuItem item = new JMenuItem(mesh.cameras.get(i).name);
			item.addActionListener(e -> lookFromCamera(index));
			menu.add(item);
		}
		menu.show(camerasButton, 0, camerasButton.getHeight());
	}

	private void nextCamera()
	{
		RoadMesh mesh = renderer.getMesh();
		if (mesh != null && !mesh.cameras.isEmpty())
			lookFromCamera((cameraIndex + 1) % mesh.cameras.size());
	}

	/** how high the eye is above the track's surface when the view is put at a place, m: about Street View's camera */
	private static final double	PLACE_EYE		= 2.5;
	/** how far ahead it turns around, m, and its field of view, degrees */
	private static final double	PLACE_AHEAD		= 30, PLACE_FOV = 60;

	/**
	 * Looks from a place in the open window (see EditorFrame.open3DViewAt): the eye
	 * PLACE_EYE above the track's surface nearest (x, y), looking level that way
	 *
	 * @param yaw radians from the x axis, in the track's frame
	 */
	public static void lookFromPlace(double x, double y, double yaw)
	{
		if (instance != null && instance.isDisplayable())
			instance.lookFrom(x, y, yaw);
	}

	private void lookFrom(double x, double y, double yaw)
	{
		RoadMesh mesh = renderer.getMesh();
		if (mesh == null || mesh.isEmpty() || mesh.scene == null || mesh.scene.track == null)
			return;
		GameTrack track = mesh.scene.track;
		// the step nearest, to find the surface's height from
		GameTrack.Seg near = null;
		double best = Double.MAX_VALUE;
		for (GameTrack.Seg s : track.segs)
		{
			double cx = (s.vertex[GameTrack.TR_SL][0] + s.vertex[GameTrack.TR_SR][0] + s.vertex[GameTrack.TR_EL][0] + s.vertex[GameTrack.TR_ER][0]) / 4;
			double cy = (s.vertex[GameTrack.TR_SL][1] + s.vertex[GameTrack.TR_SR][1] + s.vertex[GameTrack.TR_EL][1] + s.vertex[GameTrack.TR_ER][1]) / 4;
			double d = Math.hypot(cx - x, cy - y);
			if (d < best)
			{
				best = d;
				near = s;
			}
		}
		if (near == null)
			return;
		double ground = track.shapeG(near, (float) x, (float) y);
		if (Double.isNaN(ground) || Double.isInfinite(ground))
			ground = (near.vertex[GameTrack.TR_SL][2] + near.vertex[GameTrack.TR_SR][2]) / 2;
		double scale = renderer.getHeightScale();
		double[] eye = { x, y, ground * scale + PLACE_EYE };
		cameraIndex = -1;
		player.setPlaying(false);
		renderer.camera.lookFrom(eye, yaw, 0, PLACE_AHEAD, PLACE_FOV, mesh);
		lookButton.setSelected(true);
		trackLabel.setText(String.format(java.util.Locale.US, "From %.0f, %.0f", x, y));
		setExtendedState(getExtendedState() & ~ICONIFIED);
		toFront();
		requestRedraw();
	}

	/** Looks from the track's camera, toward the middle of what it films. */
	private void lookFromCamera(int index)
	{
		RoadMesh mesh = renderer.getMesh();
		if (mesh == null || mesh.isEmpty() || index >= mesh.cameras.size())
			return;
		cameraIndex = index;
		player.setPlaying(false);
		GameTrack.CameraView view = mesh.cameras.get(index);
		double scale = renderer.getHeightScale();
		// the exaggeration lifts the ground under it, not its height above the ground
		double[] eye = { view.eye[0], view.eye[1], (view.eye[2] - view.height) * scale + view.height };

		// the game turns it to follow a car and zooms in on it: show all it films instead
		double[] middle = { view.target[0], view.target[1], view.target[2] * scale };
		double yaw0 = Math.atan2(middle[1] - eye[1], middle[0] - eye[0]);
		double minYaw = 0, maxYaw = 0, minPitch = Double.MAX_VALUE, maxPitch = -Double.MAX_VALUE;
		for (float[] p : view.filmed)
		{
			double dx = p[0] - eye[0], dy = p[1] - eye[1], dz = p[2] * scale - eye[2];
			double yaw = Math.IEEEremainder(Math.atan2(dy, dx) - yaw0, 2 * Math.PI);
			minYaw = Math.min(minYaw, yaw);
			maxYaw = Math.max(maxYaw, yaw);
			double pitch = Math.atan2(dz, Math.hypot(dx, dy));
			minPitch = Math.min(minPitch, pitch);
			maxPitch = Math.max(maxPitch, pitch);
		}
		double margin = Math.toRadians(3);
		double halfWidth = Math.min(Math.toRadians(80), (maxYaw - minYaw) / 2 + margin);
		double halfHeight = (maxPitch - minPitch) / 2 + margin;
		double aspect = (double) renderer.getWidth() / renderer.getHeight();
		double fov = Math.toDegrees(2 * Math.max(halfHeight, Math.atan(Math.tan(halfWidth) / aspect)));
		double distance = Math.sqrt(Math.pow(middle[0] - eye[0], 2) + Math.pow(middle[1] - eye[1], 2) + Math.pow(middle[2] - eye[2], 2));
		renderer.camera.lookFrom(eye, yaw0 + (minYaw + maxYaw) / 2, (minPitch + maxPitch) / 2, distance,
			Math.max(10, Math.min(120, fov)), mesh);
		trackLabel.setText("Camera: " + view.name);
		requestRedraw();
	}

	private void zoom(double factor)
	{
		if (lookButton.isSelected())
			renderer.camera.widen(factor);
		else
			renderer.camera.zoom(factor, null);
		requestRedraw();
	}

	void requestRedraw()
	{
		canvas.repaint();
	}

	/** Starts or stops playing the cameras or driving: one at a time. */
	private void play(JToggleButton button, JToggleButton other, boolean drive)
	{
		other.setSelected(false);
		player.setActive(false);
		if (button.isSelected())
		{
			lookButton.setSelected(false);
			player.setDrive(drive);
			player.setActive(true);
		}
		canvas.requestFocusInWindow();
	}

	/** The playback bar or the camera's panel was shown or hidden. */
	void layoutChanged()
	{
		getContentPane().revalidate();
		getContentPane().repaint();
	}

	/** A camera was edited in the playback: the Cameras menu follows. */
	void cameraEdited()
	{
		trackChanged();
	}

	/**
	 * Builds the view again from the track as it is now, keeping where it's seen from: the
	 * view follows the track's edits by itself, but not the Properties dialog's changes.
	 */
	private void refresh()
	{
		rebuild();
		canvas.requestFocusInWindow();
	}

	/** The main window redrew the track: rebuild the road once the current events are done. */
	private void trackChanged()
	{
		if (rebuildPending)
			return;
		rebuildPending = true;
		SwingUtilities.invokeLater(new Runnable()
		{
			public void run()
			{
				rebuildPending = false;
				if (isDisplayable())
					rebuild();
			}
		});
	}

	private void rebuild()
	{
		// another track: its raceline layer when its road names one
		TrackData track = editorFrame.getTrackData();
		boolean newTrack = track != shownTrack;
		double[] saved = null;
		if (newTrack)
		{
			// driving, playing the cameras or looking around was on the track before:
			// stopped, so the camera goes where the new track is seen from, not back
			// to where it was on the old one
			playButton.setSelected(false);
			driveButton.setSelected(false);
			lookButton.setSelected(false);
			player.trackReplaced();
			// as it was last shown, else with its raceline layer when its road names one
			saved = parseViewState(editorFrame.get3DView());
			racelineButton.setSelected(saved != null ? saved[6] != 0 : TrackScene.namesRaceline(editorFrame));
			renderer.setRaceline(racelineButton.isSelected());
		}
		RoadMesh mesh = RoadMesh.build(editorFrame, racelineButton.isSelected(), terrainButton.isSelected(), objectsButton.isSelected(),
			buildingsButton.isSelected(), treesButton.isSelected());
		renderer.setMesh(mesh);

		// from where it was last shown, else all of it in view
		if (newTrack && !mesh.isEmpty())
		{
			if (saved != null)
				renderer.camera.setState(new double[] { saved[0], saved[1], saved[2], saved[3], saved[4], saved[5], saved[7] }, mesh, renderer.getHeightScale());
			else
				renderer.camera.fit(mesh, renderer.getHeightScale(), false);
		}
		// shown once it has a road to look at: a track with none yet (still being read,
		// or a failed import's) gets its camera at the first rebuild that has one
		if (!mesh.isEmpty() || track == null)
			shownTrack = track;

		String name = trackName();
		setTitle(name == null ? "3D View" : "3D View — " + name);
		trackLabel.setText(mesh.isEmpty() ? "No track open" : String.format("%,d triangles in %,d segments", mesh.triangleCount, mesh.segmentCount) + shownNote(mesh));
		trackgenWarning(mesh);
		camerasButton.setEnabled(!mesh.cameras.isEmpty());
		if (newTrack)
			cameraIndex = -1;
		playButton.setEnabled(!mesh.isEmpty());
		driveButton.setEnabled(!mesh.isEmpty());
		if (mesh.isEmpty() && player.isActive())
		{
			playButton.setSelected(false);
			driveButton.setSelected(false);
			player.setActive(false);
		}
		// paused, a view moved away from the car (turned round, or a track camera's)
		// stays where it is: only playing or stepping puts it back at the car. One
		// still at the car follows it, so an edited camera shows its new view.
		OrbitCamera camera = renderer.camera;
		double[] paused = player.isActive() && !player.isPlaying() && player.viewMoved() && !mesh.isEmpty() ?
			new double[] { camera.targetX, camera.targetY, camera.targetZ, camera.yaw, camera.pitch, camera.distance, camera.fov } : null;
		player.trackChanged();
		if (paused != null)
		{
			camera.targetX = paused[0];
			camera.targetY = paused[1];
			camera.targetZ = paused[2];
			camera.yaw = paused[3];
			camera.pitch = paused[4];
			camera.distance = paused[5];
			camera.fov = paused[6];
			camera.radius = mesh.getRadius();
		}
		requestRedraw();
	}

	/** @return which of trackgen's files are shown: the terrain's and the objects' */
	private String shownNote(RoadMesh mesh)
	{
		if (mesh.scene == null)
			return "";
		String note = mesh.scene.loading ? " — reading " + (terrainButton.isSelected() && objectsButton.isSelected() ? "terrain and objects" :
			terrainButton.isSelected() ? "terrain" : "objects") + "…" : "";
		if (mesh.scene.terrainFile != null)
			note += " — terrain from " + mesh.scene.terrainFile.getName();
		java.util.List<File> objects = mesh.scene.objectFiles;
		if (!objects.isEmpty())
			note += (note.isEmpty() ? " — " : ", ") + "objects from " + (objects.size() == 1 ? objects.get(0).getName() : objects.size() + " files");
		int old = mesh.scene.oldObjectFiles.size();
		if (old > 0)
			note += (note.isEmpty() ? " — " : ", ") + old + " object file" + (old == 1 ? "" : "s") + " from an earlier export left out";
		if (mesh.scene.buildingsNote != null)
			note += (note.isEmpty() ? " — " : ", ") + mesh.scene.buildingsNote;
		if (mesh.scene.treesNote != null)
			note += (note.isEmpty() ? " — " : ", ") + mesh.scene.treesNote;
		return note;
	}

	/**
	 * Warns when the terrain or objects asked for aren't there or are older than
	 * the track's xml, and offers to make them again. A track without objects
	 * (no object maps or graphic objects) isn't expected to have object files.
	 */
	private void trackgenWarning(RoadMesh mesh)
	{
		java.util.List<String> problems = new java.util.ArrayList<String>();
		// the files that couldn't be read, and why: in the tooltip
		java.util.Map<File, String> unreadable = new java.util.LinkedHashMap<File, String>();
		// none yet while files are still being read: the files found say once they are
		if (mesh.scene != null && !mesh.scene.loading)
		{
			long saved = trackSaved();
			if (terrainButton.isSelected())
			{
				File file = mesh.scene.terrainFile;
				File bad = null;
				for (File f : mesh.scene.unreadableFiles.keySet())
					if (f.getName().toLowerCase().endsWith("-msh.ac"))
						bad = f;
				if (bad != null)
				{
					problems.add("can't read the terrain (" + bad.getName() + ")");
					unreadable.put(bad, mesh.scene.unreadableFiles.get(bad));
				}
				else if (file == null)
					problems.add("no terrain file (-msh.ac)");
				else if (file.lastModified() < saved)
					problems.add("the terrain is older than the track");
			}
			if (objectsButton.isSelected())
			{
				java.util.List<File> files = mesh.scene.objectFiles;
				int bad = 0;
				for (java.util.Map.Entry<File, String> e : mesh.scene.unreadableFiles.entrySet())
					if (!e.getKey().getName().toLowerCase().endsWith("-msh.ac"))
					{
						unreadable.put(e.getKey(), e.getValue());
						bad++;
					}
				if (bad > 0)
					problems.add("can't read " + (bad == 1 ? "an object file" : bad + " object files"));
				if (files.isEmpty())
				{
					if (bad == 0 && hasObjects())
						problems.add(mesh.scene.oldObjectFiles.isEmpty() ? "no object files (-obj-N.ac)" : "the object files are from an earlier export than the terrain");
				}
				else
				{
					long oldest = Long.MAX_VALUE;
					for (File file : files)
						oldest = Math.min(oldest, file.lastModified());
					if (oldest < saved)
						problems.add("the objects are older than the track");
				}
			}
		}
		if (problems.isEmpty())
		{
			trackgenLabel.setText("");
			trackgenLabel.setToolTipText(null);
		}
		else
		{
			String text = String.join(", ", problems);
			trackgenLabel.setText("⚠ " + Character.toUpperCase(text.charAt(0)) + text.substring(1));
			StringBuilder tip = new StringBuilder("<html>");
			for (java.util.Map.Entry<File, String> e : unreadable.entrySet())
				tip.append(escape(java.util.Collections.singletonList(e.getKey().getName() + ": " + (e.getValue() == null ? "can't be read" : e.getValue())))).append("<br>");
			tip.append("They are made by trackgen when the track is exported.<br>Regenerate exports the track again.</html>");
			trackgenLabel.setToolTipText(tip.toString());
		}
		regenerateButton.setVisible(!problems.isEmpty());
	}

	/** @return whether trackgen places objects for the track: it has object maps with objects, or graphic objects */
	private boolean hasObjects()
	{
		if (editorFrame.getTrackData() == null)
			return false;
		if (!editorFrame.getGraphicObjects().isEmpty())
			return true;
		for (utils.circuit.ObjectMap map : editorFrame.getObjectMaps())
			if (!map.getObjects().isEmpty())
				return true;
		return false;
	}

	/**
	 * @return when the track was last saved: its xml's time, or that of the
	 *         xml trackgen reads when it is another (TORCS's in its data folder,
	 *         see TrackScene.trackgenFolder) and newer; 0 when there is none
	 */
	private long trackSaved()
	{
		String name = trackName();
		String path = Properties.getInstance().getPath();
		if (name == null || path == null)
			return 0;
		long saved = new File(path, name + ".xml").lastModified();
		File folder = TrackScene.trackgenFolder(editorFrame);
		if (folder != null)
			saved = Math.max(saved, new File(folder, name + ".xml").lastModified());
		return saved;
	}

	/** Exports the track again, so trackgen makes its terrain and objects, then shows them */
	private void regenerate()
	{
		editorFrame.regenerateTrackgenFiles();
		rebuild();
	}

	private String trackName()
	{
		if (editorFrame.getTrackData() == null)
			return null;
		String path = Properties.getInstance().getPath();
		if (path == null)
			return null;
		int sep = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
		return path.substring(sep + 1);
	}

	/** Called from the drawing thread once OpenGL is ready. */
	void rendererFound(String name)
	{
		SwingUtilities.invokeLater(() -> rendererName = name);
	}

	/** Called from the drawing thread with the textures that couldn't be shown, and why. */
	void texturesMissing(java.util.List<String> missing)
	{
		SwingUtilities.invokeLater(() -> {
			textureLabel.setText(missing.isEmpty() ? "" : missing.size() == 1 ? "1 texture missing" : missing.size() + " textures missing");
			textureLabel.setToolTipText(missing.isEmpty() ? null : "<html>" + escape(missing) + "</html>");
		});
	}

	private static String escape(java.util.List<String> lines)
	{
		StringBuilder text = new StringBuilder();
		for (String line : lines)
		{
			if (text.length() > 0)
				text.append("<br>");
			text.append(line.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"));
		}
		return text.toString();
	}

	/** Called from the drawing thread after each frame. */
	void frameDrawn(double ms, int triangles)
	{
		SwingUtilities.invokeLater(() -> {
			frameLabel.setText(String.format("%.1f ms    %s", ms, rendererName));
			drawn();
		});
	}

	/**
	 * Puts the window where it was last time, at the same size and maximized if it
	 * was. Next to the editor the first time, or when the saved place is no longer
	 * on any screen (a monitor was unplugged).
	 */
	private void restoreBounds()
	{
		Preferences preferences = Preferences.userNodeForPackage(Track3DWindow.class);
		Rectangle main = editorFrame.getBounds();
		int w = Math.max(400, preferences.getInt("View3DWidth", 900)), h = Math.max(300, preferences.getInt("View3DHeight", 620));
		int x = preferences.getInt("View3DX", main.x + 60), y = preferences.getInt("View3DY", main.y + 60);
		if (!onScreen(new Rectangle(x, y, w, h)))
		{
			x = main.x + 60;
			y = main.y + 60;
		}
		normalBounds = new Rectangle(x, y, w, h);
		setBounds(normalBounds);
		if (preferences.getBoolean("View3DMaximized", false))
			setExtendedState(getExtendedState() | MAXIMIZED_BOTH);
	}

	/** @return whether enough of the title bar is on a screen to grab it */
	private static boolean onScreen(Rectangle r)
	{
		Rectangle titleBar = new Rectangle(r.x, r.y, r.width, 30);
		for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
		{
			Rectangle visible = device.getDefaultConfiguration().getBounds().intersection(titleBar);
			if (visible.width >= 100 && visible.height >= 10)
				return true;
		}
		return false;
	}

	private void boundsChanged()
	{
		if (isShowing() && getExtendedState() == NORMAL)
			normalBounds = getBounds();
		saveBounds();
	}

	private void saveBounds()
	{
		if (normalBounds == null)
			return;
		Preferences preferences = Preferences.userNodeForPackage(Track3DWindow.class);
		preferences.putInt("View3DX", normalBounds.x);
		preferences.putInt("View3DY", normalBounds.y);
		preferences.putInt("View3DWidth", normalBounds.width);
		preferences.putInt("View3DHeight", normalBounds.height);
		preferences.putBoolean("View3DMaximized", (getExtendedState() & MAXIMIZED_BOTH) == MAXIMIZED_BOTH);
	}
}
