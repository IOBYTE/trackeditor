package gui.view;

import gui.EditorFrame;
import gui.TrackObjectDialog;
import gui.segment.SegmentEditorDlg;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Vector;

import javax.swing.AbstractAction;
import javax.swing.ImageIcon;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

import utils.Properties;
import utils.MutableDouble;
import utils.SegmentVector;
import utils.circuit.Curve;
import utils.circuit.GraphicObject;
import utils.circuit.ObjShapeHandle;
import utils.circuit.ObjShapeObject;
import utils.circuit.ObjShapeRelief;
import utils.circuit.ObjShapeTerrain;
import utils.circuit.ObjectMap;
import utils.circuit.Reliefs;
import utils.circuit.Segment;
import utils.circuit.Straight;
import utils.circuit.TerrainGeneration;
import utils.circuit.XmlObjPits;
import utils.undo.DeletedObject;
import utils.undo.MovedObject;
import utils.undo.NameCounters;
import utils.undo.ObjectMapObject;
import utils.undo.Undo;
import utils.undo.UndoAddGraphicObject;
import utils.undo.UndoAddObject;
import utils.undo.UndoAddSegment;
import utils.undo.UndoDeleteAllGraphicObjects;
import utils.undo.UndoDeleteAllObjects;
import utils.undo.UndoDeleteGraphicObject;
import utils.undo.UndoDeleteObject;
import utils.undo.UndoDeleteRelief;
import utils.undo.UndoDeleteSegment;
import utils.undo.UndoEditAllObjects;
import utils.undo.UndoEditGraphicObject;
import utils.undo.UndoEditObject;
import utils.undo.UndoEditRelief;
import utils.undo.UndoMoveAllGraphicObjects;
import utils.undo.UndoMoveGraphicObject;


/**
 * <p>
 * Titre : Torcs Tune
 * </p>
 * <p>
 * Description : Torcs tuning
 * </p>
 * <p>
 * Copyright : Copyright (c) 2002 Patrice Espie
 * </p>
 * <p>
 * Societe
 * </p>
 *
 * @author Patrice Espie
 * @version 0.1a
 */

public class CircuitView extends JComponent implements KeyListener, MouseListener, MouseMotionListener, WindowListener, MouseWheelListener
{
	private static final long serialVersionUID = 1L;

	/** zooming factor */
	double						zoomFactor						= 1.0;
	/** affine transformation */
	AffineTransform				affineTransform					= new AffineTransform();
	AffineTransform				inverseAffineTransform			= new AffineTransform();

	/** xml document containing current circuit */
	//	EPXMLDocument circuit;
	/** bounding rectangle of all elements of the circuits, in meters */
	Rectangle2D.Double			boundingRectangle				= new Rectangle2D.Double(0, 0, 0, 0);
	/** width of zone outside circuit terrain, shown on screen */
	double						outZoneWidth					= 100;									// meters
	/** height of zone outside circuit terrain, shown on screen */
	double						outZoneHeight					= 100;
	/**
	 * the room around the track's bounds the view can be moved and zoomed into, beyond
	 * half the window (outZoneWidth, outZoneHeight), m: as a map, any place shown can
	 * be zoomed in on where the mouse is (see viewPad)
	 */
	double						pad								= 0;									// meters
	/** situation on circuit terrain of the screen center */
	Point2D.Double				screenCenter					= new Point2D.Double(0, 0);			// meters

	/** pits shape */
	XmlObjPits					pits;
	/** the pit buildings' outlines, in track coordinates, and what they were worked out from */
	private PitOutlines			pitOutlines;
	private String				pitOutlinesKey;
	/** terrain shape */
	ObjShapeTerrain				terrain;

	/** event to fire when selection has changed */
	CircuitViewSelectionEvent	selectionChangedEvent			= new CircuitViewSelectionEvent(this);
	/** current selected shape */
	public Segment				selectedShape					= null;
	/** current handled shape */
	public Segment				handledShape					= null;
	/** current dragging state */
	boolean						dragging						= false;

	/** current object dragging state */
	boolean						objectDragging					= false;
	/** current object shape */
	private ObjShapeObject		objectShape						= null;
	/** offset between mouse click position and object position */
	private Point2D.Double		objectOffset					= new Point2D.Double();
	private String				objectName						= null;

	private ObjShapeRelief		reliefShape						= null;
	private int					reliefPointIndex				= 0;
	private boolean				showReliefs						= false;
	/** the lines along buildings' (see utils.circuit.BuildingReliefs) color */
	private static final Color	BUILDING_LINE					= new Color(0xc0, 0x60, 0x10);
	private boolean				reliefDragging					= false;
	// the undo step of a right-button drag, added when the drag first moves something
	private utils.undo.UndoInterface	pendingDragUndo				= null;
	private Point2D.Double		reliefOffset					= new Point2D.Double();

	/** mouse presses point */
	private Point 				origin							= new Point();
	/**
	 * the view dragged like a map (OpenStreetMap): the press on the screen, where the
	 * last drag was, whether it has moved far enough to be a drag (PAN_START), and
	 * whether the last press was one (no click then)
	 */
	private Point				panStart						= null;
	private Point				panLast							= null;
	private boolean				panning							= false;
	private boolean				panned							= false;
	/** the left button's press, done when it's released without dragging the view (see leftPressed) */
	private MouseEvent			leftPress						= null;
	/** how far the mouse moves with a button down before it drags the view, pixels */
	private static final int	PAN_START						= 3;
	/** how much one notch of the mouse wheel zooms */
	private static final double	WHEEL_ZOOM						= 1.2;
	/** the most the view zooms in, pixels a meter */
	private static final double	MAX_ZOOM						= 200;
	/** the least the track's bounds are across, zoomed out, pixels */
	private static final double	MIN_TRACK_PIXELS				= 100;

	/** how near one of OpenStreetMap's barriers' ends the pointer must be to pick it, pixels */
	private static final int					BARRIER_END_PICK	= 7;
	/** mouse pressed point, in meters */
	Point2D.Double				clickPoint						= new Point2D.Double(0, 0);
	/** mouse current point, in meters */
	Point2D.Double				mousePoint						= new Point2D.Double(0, 0);
	/** handles to be shown */
	ArrayList<Segment>			handles							= new ArrayList<Segment>();
	/** temp handle for calculs */
	ObjShapeHandle				handle							= new ObjShapeHandle();
	/** dragging handle index */
	int							handleDragging					= -1;
	/** current moved shape, for undo management */
	Segment						currentMovedShape				= null;

	/** flag for skipping recurrent events */
	boolean						isAncestorResizing				= false;

	/** UI dialog */
	public SegmentEditorDlg		segmentParamDialog;

	/** current operating state */
	int							currentState;

	/** operating states */
	static public final int		STATE_NONE						= 0;
	static public final int		STATE_CREATE_STRAIGHT			= 1;
	static public final int		STATE_CREATE_LEFT_SEGMENT		= 2;
	static public final int		STATE_CREATE_RIGHT_SEGMENT		= 3;
	static public final int		STATE_DELETE					= 4;
	static public final int		STATE_SHOW_BGRD_START_POSITION	= 5;
	static public final int		STATE_MOVE_SEGMENTS				= 6;
	static public final int		STATE_SUBDIVIDE					= 7;
	static public final int		STATE_FINISH_LINE				= 8;
//	static public final int		STATE_SHOW_OBJECTS				= 9;
//	static public final int		STATE_SHOW_RELIEFSS				= 10;

	/** arrow showing state */
	public boolean				showArrows						= false;

	/** undo list */
	protected ArrayList<CircuitViewSelectionListener>	undoSteps	= new ArrayList<CircuitViewSelectionListener>();
	/** redo list */
	protected ArrayList<CircuitViewSelectionListener>	redoSteps	= new ArrayList<CircuitViewSelectionListener>();

	/** show terrain border */
	boolean						terrainBorderMustBeShown		= true;

	/** selection listener management */
	private transient Vector<CircuitViewSelectionListener>	selectionListeners;
	// told after each redraw, when the track's shape may have changed (the 3D view)
	private final java.util.List<Runnable>	trackChangeListeners	= new java.util.concurrent.CopyOnWriteArrayList<Runnable>();

	//private double				imgCo							= 1.0; //3.4;
	//private Point2D.Double		imgOffset						= new Point2D.Double(0, 0);
	/** background image */
	ImageIcon					backgroundImg					= null;
	/** background image position, in meters */
	Rectangle2D.Double			backgroundRectangle				= new Rectangle2D.Double();
	/** background image showing state */
	public boolean				showBackground					= true;

	/** object showing state */
	public boolean				showObjects						= false;
	// the track cameras: where each is, and the road colored by the one filming it
	private boolean				showCameras						= false;
	private utils.circuit.GameTrack	cameraTrack						= null;
	// where each camera's marker was drawn, for its tooltip
	private final java.util.Map<utils.circuit.Camera, Point>	cameraMarkers	= new java.util.LinkedHashMap<utils.circuit.Camera, Point>();
	private java.util.Set<utils.circuit.Camera>	filmingCameras	= new java.util.HashSet<utils.circuit.Camera>();

	/** upward link to parent frame */
	EditorFrame					editorFrame;

	Graphics					graphics						= null;

	private final String sep = System.getProperty("file.separator");

	/**
	 * constructor
	 *
	 * @param editorFrame
	 *            Upward link
	 */
	public CircuitView(EditorFrame editorFrame)
	{
		try
		{
			addKeyListener(this);
			addMouseListener(this);
			addMouseMotionListener(this);
			addMouseWheelListener(this);
			this.editorFrame = editorFrame;
			terrain = new ObjShapeTerrain();
			Properties.getInstance().addPropertiesListener(new ActionListener()
			{

				public void actionPerformed(ActionEvent e)
				{
					setCircuit();
				}

			});

			jbInit();
		} catch (Exception e)
		{
			e.printStackTrace();
		}
	}

	/**
	 *
	 */
	protected void setCircuit()
	{
		//		System.out.println("CircuitView.setCircuit");
		//		terrain = new ObjShapeTerrain();
		//		terrain.calcShape(null, boundingRectangle);
	}

	/**
	 * blank constructor
	 */
	public CircuitView()
	{
		this(null);
	}

	public Rectangle2D.Double getBoundingRectangle()
	{
		return boundingRectangle;
	}

	/**
	 * Identifies whether or not this component can receive the focus.
	 *
	 * @return
	 */
	public boolean isFocusTraversable()
	{
		return true;
	}

	public void screenToReal(MouseEvent e, Point2D.Double point)
	{
		point.setLocation(e.getX(), e.getY());
		inverseAffineTransform.transform(point, point);
	}

	/** input events management */
	public void keyTyped(KeyEvent e)
	{
	}
	/** input events management */
	public void keyPressed(KeyEvent e)
	{
	}
	/** input events management */
	public void keyReleased(KeyEvent e)
	{
	}

	/** input events management */
	public void mouseClicked(MouseEvent e)
	{
		if (editorFrame.getTrackData() == null || invisibleConsumed || panned)
			return;

		// a double-click on the ground, nothing under it: zoomed in there (as a map)
		if (e.getButton() == MouseEvent.BUTTON1 && e.getClickCount() == 2 && currentState == STATE_NONE && selectedShape == null
			&& !showObjects && !editorFrame.getEditTrackEdges())
		{
			zoomAt(e.getPoint(), 2);
			return;
		}

		if (e.getButton() == MouseEvent.BUTTON1)
		{
			screenToReal(e, clickPoint);
			screenToReal(e, mousePoint);

			try
			{
				switch (currentState)
				{
					case STATE_NONE :
					{
					}
						break;

					case STATE_CREATE_LEFT_SEGMENT :
					{
						if (handledShape == null)
							return;

						// create a standard curve segment
						SegmentVector data = editorFrame.getTrackData().getSegments();
						int pos = data.indexOf(handledShape);
						Curve newShape = new Curve("lft",handledShape);
						newShape.setArcDeg(90);
						newShape.setRadiusStart(50);
						newShape.setRadiusEnd(50);
						newShape.inheritProperties(handledShape);
						NameCounters counters = new NameCounters();
						newShape.setName(data.newSegmentName(true));
						data.insertElementAt(newShape,pos+1);
						newShape.setCount(data.indexOf(newShape) + 1);
						Undo.add(new UndoAddSegment(editorFrame, newShape, counters));
						selectedShape = newShape;
						openSegmentDialog(newShape);
						segmentParamDialog.addWindowListener(this);
						editorFrame.documentIsModified = true;
						this.redrawCircuit();
					}
						break;
					case STATE_CREATE_RIGHT_SEGMENT :
					{
						if (handledShape == null)
							return;

						// create a standard curve segment
						SegmentVector data = editorFrame.getTrackData().getSegments();
						int pos = data.indexOf(handledShape);
						Curve newShape = new Curve("rgt",handledShape);
						newShape.setArcDeg(90);
						newShape.setRadiusStart(50);
						newShape.setRadiusEnd(50);
						newShape.inheritProperties(handledShape);
						NameCounters counters = new NameCounters();
						newShape.setName(data.newSegmentName(true));
						data.insertElementAt(newShape,pos+1);
						newShape.setCount(data.indexOf(newShape) + 1);
						Undo.add(new UndoAddSegment(editorFrame, newShape, counters));
						selectedShape = newShape;
						openSegmentDialog(newShape);
						segmentParamDialog.addWindowListener(this);
						editorFrame.documentIsModified = true;
						this.redrawCircuit();
					}
						break;

					case STATE_CREATE_STRAIGHT :
					{
						if (handledShape == null)
							return;

						// create a standard straight segment
						SegmentVector data = editorFrame.getTrackData().getSegments();
						int pos = data.indexOf(handledShape);
						Straight newShape = new Straight();
						newShape.setLength(50);
						newShape.inheritProperties(handledShape);
						NameCounters counters = new NameCounters();
						newShape.setName(data.newSegmentName(false));
						data.insertElementAt(newShape, pos + 1);
						newShape.setCount(data.indexOf(newShape) + 1);
						Undo.add(new UndoAddSegment(editorFrame, newShape, counters));
						selectedShape = newShape;
						openSegmentDialog(newShape);
						segmentParamDialog.addWindowListener(this);
						editorFrame.documentIsModified = true;
						this.redrawCircuit();
					}
						break;

					case STATE_DELETE :
					{
						if (handledShape == null)
							return;

						try
						{
							boolean mustFireEvent = (selectedShape != null);

							selectedShape = null;

							if (mustFireEvent)
								fireSelectionChanged(selectionChangedEvent);

							if (segmentParamDialog != null)
							{
								if (!segmentParamDialog.dirty)
								{
									//popUndo();
								}

								segmentParamDialog.dispose();
								segmentParamDialog = null;
							}

							// must check for a segment under the mouse
							SegmentVector data = editorFrame.getTrackData().getSegments();
							int pos = data.indexOf(handledShape);
							// the segment after keeps its look and where it ends, so only the
							// deleted segment's part of the track changes (see Segment.keep)
							Segment next = pos + 1 < data.size() ? data.get(pos + 1) : null;
							Segment.Carried carried = null;
							if (next != null)
							{
								editorFrame.getTrackData().calculateSegmentValues(editorFrame);
								carried = next.getCarried(editorFrame);
							}
							UndoDeleteSegment undo = new UndoDeleteSegment(editorFrame, handledShape, next);
							Undo.add(undo);
							data.remove(pos);
							if (next != null)
							{
								editorFrame.getTrackData().calculateSegmentValues(editorFrame);
								next.keep(editorFrame, carried);
								undo.nextChanged();
							}
							handledShape = null;
							//selectedShape = newShape;

							editorFrame.documentIsModified = true;

							this.redrawCircuit();

							setState(STATE_NONE);
							editorFrame.toggleButtonDelete.setSelected(false);

							editorFrame.documentIsModified = true;
						} catch (Exception ex)
						{
							ex.printStackTrace();
						}
					}
						break;

					case STATE_SUBDIVIDE:
					{
						if (handledShape == null)
						{
							return;
						}
						// with Shift: exactly where clicked, even on a segment with a spline (not on
						// the nearest step boundary)
						String error = new SegmentSplitter(editorFrame).split(handledShape, mousePoint, e.isShiftDown());
						handledShape = null;
						editorFrame.toggleButtonSubdivide.setSelected(false);
						setState(STATE_NONE);
						if (error != null)
						{
							redrawCircuit();
							JOptionPane.showMessageDialog(editorFrame, error, "Subdivide", JOptionPane.INFORMATION_MESSAGE);
							break;
						}
						editorFrame.documentIsModified = true;
						redrawCircuit();
					}
						break;
					case STATE_FINISH_LINE :
					{
						if (handledShape == null)
							return;

						boolean mustFireEvent = (selectedShape != null);

						selectedShape = null;

						if (mustFireEvent)
							fireSelectionChanged(selectionChangedEvent);

						JOptionPane.showMessageDialog(editorFrame, "Not implemented yet!", "Moving Finish Line", JOptionPane.INFORMATION_MESSAGE);

						// nothing was changed
						handledShape = null;

						this.redrawCircuit();

						setState(STATE_NONE);
						editorFrame.finishLineToggleButton.setSelected(false);
					}
						break;
				}
			} catch (Exception ex)
			{
				ex.printStackTrace();
			}
		}
	}

	/** @return a key for an object map pixel */
	private static long pixelKey(int x, int y)
	{
		return ((long) x << 32) | (y & 0xffffffffL);
	}

	/** @return where each object is in its object map's list */
	private static java.util.Map<ObjShapeObject, Integer> objectIndexes(ObjectMap objectMap)
	{
		java.util.Map<ObjShapeObject, Integer> indexes = new java.util.IdentityHashMap<ObjShapeObject, Integer>();
		for (int i = 0; i < objectMap.getObjects().size(); i++)
			indexes.put(objectMap.getObjects().get(i), i);
		return indexes;
	}

	/** @return the objects of a color in an object map, by their pixel */
	private static java.util.Map<Long, ObjShapeObject> objectPixels(ObjectMap objectMap, int rgb)
	{
		java.util.Map<Long, ObjShapeObject> pixels = new java.util.HashMap<Long, ObjShapeObject>();
		for (ObjShapeObject object : objectMap.getObjects())
		{
			if (object.getRGB() == rgb)
				pixels.put(pixelKey(object.getImageX(), object.getImageY()), object);
		}
		return pixels;
	}

	/**
	 * @return the objects of seed's color in its object map that touch it (side or
	 *         corner), directly or through others: the patch it is in, without seed.
	 *         Pixels of other object maps aren't next to it, whatever their position.
	 */
	private static Vector<ObjectMapObject> adjacentObjects(ObjectMap objectMap, ObjShapeObject seed)
	{
		java.util.Map<Long, ObjShapeObject> pixels = objectPixels(objectMap, seed.getRGB());
		java.util.Set<ObjShapeObject> found = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<ObjShapeObject, Boolean>());
		java.util.ArrayDeque<ObjShapeObject> todo = new java.util.ArrayDeque<ObjShapeObject>();

		// a search with a list of objects to look around, not a recursion: a big
		// patch would overflow the stack
		found.add(seed);
		todo.add(seed);
		while (!todo.isEmpty())
		{
			ObjShapeObject object = todo.removeFirst();
			for (int dx = -1; dx <= 1; dx++)
			{
				for (int dy = -1; dy <= 1; dy++)
				{
					ObjShapeObject next = pixels.get(pixelKey(object.getImageX() + dx, object.getImageY() + dy));
					if (next != null && found.add(next))
						todo.add(next);
				}
			}
		}

		java.util.Map<ObjShapeObject, Integer> indexes = objectIndexes(objectMap);
		Vector<ObjectMapObject> adjacent = new Vector<ObjectMapObject>();
		for (ObjShapeObject object : found)
		{
			if (object != seed)
				adjacent.add(new ObjectMapObject(objectMap, object, indexes.get(object)));
		}
		return adjacent;
	}

	/**
	 * @return in every object map, the objects of shape's color that touch another
	 *         one of its color (side or corner) in the same map, except shape
	 */
	private Vector<ObjectMapObject> allAdjacentObjects(ObjShapeObject shape)
	{
		Vector<ObjectMapObject> adjacent = new Vector<ObjectMapObject>();
		for (ObjectMap objectMap : editorFrame.getObjectMaps())
		{
			java.util.Map<Long, ObjShapeObject> pixels = objectPixels(objectMap, shape.getRGB());
			java.util.Map<ObjShapeObject, Integer> indexes = objectIndexes(objectMap);
			for (ObjShapeObject object : pixels.values())
			{
				if (object == shape)
					continue;
				boolean touches = false;
				for (int dx = -1; dx <= 1 && !touches; dx++)
				{
					for (int dy = -1; dy <= 1 && !touches; dy++)
					{
						ObjShapeObject next = pixels.get(pixelKey(object.getImageX() + dx, object.getImageY() + dy));
						touches = next != null && next != object;
					}
				}
				if (touches)
					adjacent.add(new ObjectMapObject(objectMap, object, indexes.get(object)));
			}
		}
		return adjacent;
	}

	/**
	 * Deletes object map objects as one undo step. They are deleted from the end of
	 * each map's list, the way the undo step puts them back (in reverse), so each one
	 * goes back where it was.
	 */
	private void deleteMapObjects(Vector<ObjectMapObject> objects)
	{
		if (objects.isEmpty())
			return;

		objects.sort((a, b) -> {
			int map = Integer.compare(editorFrame.getObjectMaps().indexOf(a.objectMap), editorFrame.getObjectMaps().indexOf(b.objectMap));
			return map != 0 ? map : Integer.compare(b.objectIndex, a.objectIndex);
		});

		Undo.add(new UndoDeleteAllObjects(objects));

		// one pass over each map's list, not a search of it for every object
		java.util.Map<ObjectMap, java.util.Set<ObjShapeObject>> byMap = new java.util.IdentityHashMap<ObjectMap, java.util.Set<ObjShapeObject>>();
		for (ObjectMapObject object : objects)
		{
			byMap.computeIfAbsent(object.objectMap,
				map -> java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<ObjShapeObject, Boolean>())).add(object.object);
		}
		for (java.util.Map.Entry<ObjectMap, java.util.Set<ObjShapeObject>> entry : byMap.entrySet())
		{
			entry.getKey().getObjects().removeIf(entry.getValue()::contains);
			// its image has to be written again
			entry.getKey().setChanged(true);
		}

		selectedShape = null;
		editorFrame.documentIsModified = true;
		invalidate();
		repaint();
	}

	private ObjectMap findObjectMap(ObjShapeObject object)
	{
		for (int i = 0; i < editorFrame.getObjectMaps().size(); i++)
		{
			ObjectMap objectMap = editorFrame.getObjectMaps().get(i);

			if (objectMap.hasObject(object))
				return objectMap;
		}
		return null;
	}

	/** input events management */
	public void mousePressed(MouseEvent e)
	{
		if (editorFrame.getTrackData() == null)
			return;

		origin = e.getPoint();
		panStart = e.getLocationOnScreen();
		panLast = panStart;
		panning = false;
		panned = false;
		leftPress = null;

		// the invisible barriers drawn with OpenStreetMap's: drawing one, a point dragged, a menu
		invisibleConsumed = invisiblePressed(e);
		if (invisibleConsumed)
			return;

		// editing the track's edges: a handle pressed is dragged (or, right-clicked, a menu)
		if (editorFrame.getEditTrackEdges() && edgePressed(e))
			return;

		// a right-click on the end of one of OpenStreetMap's barriers (shown): the
		// segment beside it split level with it
		if (e.getButton() == MouseEvent.BUTTON3 && barrierEndPressed(e))
			return;

		if (e.getButton() == MouseEvent.BUTTON3)
		{
			Segment obj = findObjAtMousePos();

			if (obj != null && obj.getType().equals("object"))
			{
				objectDragging = true;
				objectShape = (ObjShapeObject) obj;
				pendingDragUndo = new UndoEditObject(findObjectMap(objectShape), objectShape);

				Point2D.Double real = new Point2D.Double(0, 0);
				screenToReal(e, real);
				objectOffset.setLocation(objectShape.getTrackLocation().x - real.x, objectShape.getTrackLocation().y - real.y);
			}
			else if (obj != null && obj.getType().equals("graphic object"))
			{
				objectDragging = true;
				objectShape = (ObjShapeObject) obj;
				for (GraphicObject graphicObject : editorFrame.getGraphicObjects())
				{
					if (graphicObject.getShape() == objectShape)
					{
						pendingDragUndo = new UndoEditGraphicObject(graphicObject);

						Point2D.Double real = new Point2D.Double(0, 0);
						screenToReal(e, real);
						objectOffset.setLocation(objectShape.getTrackLocation().x - real.x, objectShape.getTrackLocation().y - real.y);
						break;
					}
				}
			}
			else if (obj != null && obj.getType().equals("relief"))
			{
				reliefDragging = true;
				reliefShape = (ObjShapeRelief) obj;
				pendingDragUndo = new UndoEditRelief(editorFrame.getReliefs().getReliefs(), reliefShape);

				Point2D.Double real = new Point2D.Double(0, 0);
				screenToReal(e, real);
				reliefPointIndex = reliefShape.getPointIndex(real);
				Point2D.Double point = reliefShape.getPoint2D(real);
				reliefOffset.setLocation(point.x - real.x, point.y - real.y);
			}
		}
		// the left button: done when it's released, unless the view is dragged (see leftPressed)
		if (e.getButton() == MouseEvent.BUTTON1)
			leftPress = e;
	}

	/**
	 * The left button's press: selects what's under it (a segment's dialog, an object,
	 * a relief). Done when the button's released without the view being dragged, so
	 * dragging across the track to move the view (as a map) selects nothing.
	 */
	private void leftPressed(MouseEvent e)
	{
		{
			if (editorFrame.getTrackData() == null)
				return;

			screenToReal(e, clickPoint);

			// must check for a segment under the mouse
			Segment obj = findObjAtMousePos();

			Segment lastSelectedShape = selectedShape;

			boolean selectedShapeChanged = (selectedShape != obj);
			selectedShape = obj;

			handleDragging = -1;

			if (selectedShape != null)
			{
				if (showObjects &&
					(selectedShape.getType().equals("str") || selectedShape.getType().equals("lft") || selectedShape.getType().equals("rgt")) ||
					(e.isShiftDown() && (selectedShape.getType().equals("object") || selectedShape.getType().equals("graphic object"))))
				{
					if (selectedShape.getType().equals("str") || selectedShape.getType().equals("lft") || selectedShape.getType().equals("rgt"))
					{
						noObjectSelected(e);
					}
					else if (selectedShape.getType().equals("object"))
					{
						objectDragging = false;
						objectShape = (ObjShapeObject) selectedShape;
						Undo.add(new UndoDeleteObject(findObjectMap(objectShape), objectShape));
						findObjectMap(objectShape).removeObject(objectShape);
						selectedShape = null;
						objectShape = null;
						invalidate();
						repaint();
						editorFrame.documentIsModified = true;
					}
					else if (selectedShape.getType().equals("graphic object"))
					{
						for (GraphicObject graphicObject : editorFrame.getGraphicObjects())
						{
							if (graphicObject.getShape() == selectedShape)
							{
								objectDragging = false;
								Undo.add(new UndoDeleteGraphicObject(editorFrame.getGraphicObjects(), graphicObject));
								editorFrame.getGraphicObjects().remove(graphicObject);
								selectedShape = null;
								invalidate();
								repaint();
								editorFrame.documentIsModified = true;
								break;
							}
						}
					}
				}
				else
				{
					dragging = true;

					int curHandle = 0;
					for (Iterator<Segment> i = handles.iterator(); i.hasNext(); curHandle++)
					{
						ObjShapeHandle h = (ObjShapeHandle) i.next();

						// is the mouse in the handledShape handle ?
						if (e.getX() > h.trPoints[0].getX() - ObjShapeHandle.handleSize
								&& e.getX() < h.trPoints[0].getX() + ObjShapeHandle.handleSize
								&& e.getY() > h.trPoints[0].getY() - ObjShapeHandle.handleSize
								&& e.getY() < h.trPoints[0].getY() + ObjShapeHandle.handleSize)
						{
							handleDragging = curHandle;
							selectedShape = handledShape;
							break;
						}
					}
				}
			}
			else if (showObjects)
			{
				noObjectSelected(e);
			}

			if (lastSelectedShape != selectedShape)
				fireSelectionChanged(selectionChangedEvent);

			switch (currentState)
			{
			case STATE_NONE :
			{
				if (selectedShape != null)
				{
					if (selectedShape.getType().equals("object"))
					{
						objectSelected((ObjShapeObject)selectedShape, e);
					}
					else if (selectedShape.getType().equals("graphic object"))
					{
						objectSelected((ObjShapeObject)selectedShape, e);
					}
					else if (selectedShape.getType().equals("relief"))
					{
						reliefSelected((ObjShapeRelief)selectedShape, e);
					}
					else
					{
						// the dialog adds the undo step when something is actually changed
						openSegmentDialog(selectedShape);
						// a click on a side shows that side's tab, on the road the segment's own
						String side = selectedShape.sideAt(clickPoint);
						if (segmentParamDialog != null)
							segmentParamDialog.showTab(side != null ? side : "Center");
					}
				}

				if (selectedShapeChanged)
				{
					invalidate();
					repaint();
				}
			}
			break;

			case STATE_SHOW_BGRD_START_POSITION :
			{
				//						if (backgroundRectangle.contains(clickPoint))
				//						{
				//							backgroundRectangle.setRect(backgroundRectangle.getX()
				// - clickPoint.getX(),
				//									backgroundRectangle.getY() - clickPoint.getY(),
				// backgroundRectangle.getWidth(),
				//									backgroundRectangle.getHeight());
				//
				//							torcstuneSection.setAttributeOfPart("attnum", "name",
				// "bgrd img x", "val", Integer
				//									.toString((int) backgroundRectangle.getX()));
				//							torcstuneSection.setAttributeOfPart("attnum", "name",
				// "bgrd img y", "val", Integer
				//									.toString((int) backgroundRectangle.getY()));
				//							torcstuneSection.setAttributeOfPart("attnum", "name",
				// "bgrd img width", "val", Integer
				//									.toString((int) backgroundRectangle.getWidth()));
				//							torcstuneSection.setAttributeOfPart("attnum", "name",
				// "bgrd img height", "val", Integer
				//									.toString((int) backgroundRectangle.getHeight()));
				//
				//							editorFrame.documentIsModified = true;
				//							invalidate();
				//							repaint();
				//
				//							setState(STATE_NONE);
				//						}
			}
			break;
			}
		}
	}

	/** input events management */
	public void mouseReleased(MouseEvent e)
	{
		if (editorFrame.getTrackData() == null)
			return;

		if (edgeDrag != null)
		{
			edgeReleased();
			return;
		}
		if (invisibleDrag != null)
		{
			invisibleReleased();
			return;
		}
		if (invisibleConsumed)
			return;

		// the view dragged: nothing else (no click); else the left button's press now
		boolean wasPanning = panning;
		panning = false;
		panned = wasPanning;
		if (e.getButton() == MouseEvent.BUTTON1)
		{
			MouseEvent press = leftPress;
			leftPress = null;
			if (wasPanning)
				return;
			if (press != null)
				leftPressed(press);
		}

		if (e.getButton() == MouseEvent.BUTTON1)
		{
			switch (currentState)
			{
				case STATE_NONE :
				{
					if (dragging)
					{
						try
						{
							this.redrawCircuit();
						} catch (Exception ex)
						{
							ex.printStackTrace();
						}
					}
				}
					break;
			}

			dragging = false;
		}
		else if (e.getButton() == MouseEvent.BUTTON3 && objectDragging)
		{
			// moved (the drag adds its undo when it starts moving)
			boolean moved = pendingDragUndo == null;
			pendingDragUndo = null;
			objectDragging = false;
			if (moved && objectShape != null && objectShape.getType().equals("graphic object"))
			{
				for (GraphicObject graphicObject : editorFrame.getGraphicObjects())
				{
					if (graphicObject.getShape() == objectShape)
					{
						warnIfOutsideTerrain(graphicObject);
						break;
					}
				}
			}
			objectShape = null;
		}
		else if (e.getButton() == MouseEvent.BUTTON3 && reliefDragging)
		{
			pendingDragUndo = null;
			reliefDragging = false;
			reliefShape = null;
			reliefPointIndex = -1;
		}
		else if (e.getButton() == MouseEvent.BUTTON3)
		{
			// a click, not a drag of the view: a menu for the place (Street View there)
			if (!wasPanning)
				placeMenu(e);
		}
	}

	/**
	 * A right-click on the ground of a track placed on the earth (a georeference):
	 * Street View there in the browser, facing along the track (where it's nearest)
	 * or back along it.
	 */
	private void placeMenu(MouseEvent e)
	{
		// with the objects shown, a right-click is for them
		if (editorFrame.getTrackData() == null || showObjects)
			return;
		final Point2D.Double real = new Point2D.Double();
		screenToReal(e, real);
		double[][] piece = nearestTrackPiece(real.x, real.y);
		if (piece == null)
			return;
		final double yaw = Math.atan2(piece[1][1] - piece[0][1], piece[1][0] - piece[0][0]);
		JPopupMenu menu = new JPopupMenu();
		// the editor's 3D view, there (any track)
		JMenuItem view = new JMenuItem("3D view here, facing along the track");
		view.setToolTipText("Opens the 3D view (or moves it) to look from here, " + PLACE_EYE_TIP + ", the way the track runs nearest here");
		view.addActionListener(a -> editorFrame.open3DViewAt(real.x, real.y, yaw));
		menu.add(view);
		JMenuItem viewBack = new JMenuItem("3D view here, facing back along the track");
		viewBack.addActionListener(a -> editorFrame.open3DViewAt(real.x, real.y, yaw + Math.PI));
		menu.add(viewBack);
		// Google's Street View, there (a track placed on the earth)
		utils.circuit.Georeference geo = editorFrame.getTrackData().getGeoreference();
		if (geo != null)
		{
			utils.geo.Imagery.Frame frame = new utils.geo.Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
			final double[] at = frame.latLon(real.x, real.y);
			final double heading = trackHeading(frame, piece);
			menu.addSeparator();
			JMenuItem along = new JMenuItem("Street View here, facing along the track");
			along.setToolTipText("Opens Google Street View in your browser at the nearest place it has pictures, facing the way the track runs nearest here");
			along.addActionListener(a -> streetView(at, heading));
			menu.add(along);
			JMenuItem back = new JMenuItem("Street View here, facing back along the track");
			back.addActionListener(a -> streetView(at, (heading + 180) % 360));
			menu.add(back);
			// both at once
			menu.addSeparator();
			JMenuItem both = new JMenuItem("3D view and Street View here, facing along the track");
			both.setToolTipText("Opens the 3D view here and Google Street View in your browser, both facing the way the track runs nearest here");
			both.addActionListener(a -> {
				editorFrame.open3DViewAt(real.x, real.y, yaw);
				streetView(at, heading);
			});
			menu.add(both);
			JMenuItem bothBack = new JMenuItem("3D view and Street View here, facing back along the track");
			bothBack.addActionListener(a -> {
				editorFrame.open3DViewAt(real.x, real.y, yaw + Math.PI);
				streetView(at, (heading + 180) % 360);
			});
			menu.add(bothBack);
		}
		menu.show(this, e.getX(), e.getY());
	}

	private static final String	PLACE_EYE_TIP	= "2.5 m above the track's surface";

	/** @return the piece of the track's center line nearest (x, y): its start and end, the way the track runs; null when there's no track */
	private double[][] nearestTrackPiece(double x, double y)
	{
		double best = Double.POSITIVE_INFINITY;
		double[] from = null, to = null;
		for (Segment segment : editorFrame.getTrackData().getSegments())
		{
			java.awt.geom.Path2D.Double path = segment.centerLine();
			if (path == null)
				continue;
			double[] c = new double[6], last = null;
			for (java.awt.geom.PathIterator it = path.getPathIterator(null, 0.5); !it.isDone(); it.next())
			{
				int type = it.currentSegment(c);
				double[] p = { c[0], c[1] };
				if (type == java.awt.geom.PathIterator.SEG_LINETO && last != null)
				{
					double d = java.awt.geom.Line2D.ptSegDist(last[0], last[1], p[0], p[1], x, y);
					if (d < best && (p[0] != last[0] || p[1] != last[1]))
					{
						best = d;
						from = last;
						to = p;
					}
				}
				last = p;
			}
		}
		return from == null ? null : new double[][] { from, to };
	}

	/** @return the compass heading (degrees clockwise from north) a piece of the track runs, on the earth */
	private static double trackHeading(utils.geo.Imagery.Frame frame, double[][] piece)
	{
		double[] a = frame.latLon(piece[0][0], piece[0][1]), b = frame.latLon(piece[1][0], piece[1][1]);
		double lat1 = Math.toRadians(a[0]), lat2 = Math.toRadians(b[0]), dLon = Math.toRadians(b[1] - a[1]);
		double bearing = Math.toDegrees(Math.atan2(Math.sin(dLon) * Math.cos(lat2), Math.cos(lat1) * Math.sin(lat2) - Math.sin(lat1) * Math.cos(lat2) * Math.cos(dLon)));
		return (bearing + 360) % 360;
	}

	/** @return Google Maps' address for Street View at a place, facing a heading (NaN: as Google chooses) */
	public static String streetViewUrl(double[] latLon, double heading)
	{
		return String.format(java.util.Locale.US, "https://www.google.com/maps/@?api=1&map_action=pano&viewpoint=%.7f,%.7f", latLon[0], latLon[1])
			+ (Double.isNaN(heading) ? "" : String.format(java.util.Locale.US, "&heading=%.0f", heading)) + "&pitch=0&fov=90";
	}

	/** Opens Street View in the browser, or shows its address when there's no browser to open */
	private void streetView(double[] latLon, double heading)
	{
		String url = streetViewUrl(latLon, heading);
		try
		{
			if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE))
			{
				java.awt.Desktop.getDesktop().browse(new java.net.URI(url));
				return;
			}
			// (Linux desktops Java doesn't know)
			new ProcessBuilder("xdg-open", url).start();
		}
		catch (Exception ex)
		{
			JOptionPane.showMessageDialog(this, "<html>Couldn't open the browser. Street View is at:<br>" + url + "</html>", "Street View",
				JOptionPane.INFORMATION_MESSAGE);
		}
	}

	/** input events management */
	public void mouseEntered(MouseEvent e)
	{
	}
	/** input events management */
	public void mouseExited(MouseEvent e)
	{
		// the segment under the cursor isn't any more (going to the tool bar, say)
		if (!dragging && clearHandled())
			repaint();
		// the cursor coordinates are only shown while the cursor is over the view
		else if (editorFrame.getCursorCoordinates())
			repaint();
	}

	/**
	 * Clears the segment marked as under the cursor (yellow) and its handles.
	 *
	 * @return whether there was one
	 */
	private boolean clearHandled()
	{
		boolean had = handledShape != null || !handles.isEmpty();
		handledShape = null;
		handles.clear();
		return had;
	}

	private void addPendingDragUndo()
	{
		if (pendingDragUndo != null)
		{
			Undo.add(pendingDragUndo);
			pendingDragUndo = null;
		}
	}

	/**
	 * A graphic object name no other graphic object (or name in also) uses: the game
	 * can't load a track with two objects of the same name.
	 */
	private String uniqueGraphicObjectName(String base, java.util.Set<String> also)
	{
		if (base == null || base.isEmpty())
			base = "object";
		java.util.Set<String> used = new java.util.HashSet<String>();
		for (GraphicObject object : editorFrame.getGraphicObjects())
			used.add(object.getName());
		if (also != null)
			used.addAll(also);
		if (!used.contains(base))
			return base;
		int number = 1;
		while (used.contains(base + "-" + number))
			number++;
		return base + "-" + number;
	}

	/**
	 * The object map new objects go into, or null (after telling the user) if there is
	 * none or its image couldn't be read: a pixel of an empty image can't be written.
	 */
	private ObjectMap currentObjectMapToAddTo()
	{
		int index = editorFrame.getCurrentObjectMap();
		if (index < 0 || index >= editorFrame.getObjectMaps().size())
			return null;
		ObjectMap objectMap = editorFrame.getObjectMaps().get(index);
		if (objectMap.getImageWidth() <= 0 || objectMap.getImageHeight() <= 0)
		{
			JOptionPane.showMessageDialog(editorFrame, "The object map image " + objectMap.getObjectMap() + " couldn't be read, so objects can't be added to it.",
					"Add New Object", JOptionPane.ERROR_MESSAGE);
			return null;
		}
		return objectMap;
	}

	private ObjectMap getObjectMapFromObject(ObjShapeObject shape)
	{
		for (ObjectMap objectMap : editorFrame.getObjectMaps())
		{
			for (ObjShapeObject object : objectMap.getObjects())
			{
				if (object == shape)
				{
					return objectMap;
				}
			}
		}
		return null;
	}

	/** input events management */
	public void mouseDragged(MouseEvent e)
	{
		if (editorFrame.getTrackData() == null)
			return;

		if (edgeDrag != null)
		{
			edgeDragged(e);
			return;
		}
		if (invisibleDrag != null)
		{
			invisibleDragged(e);
			return;
		}
		if (invisibleConsumed)
			return;

		if (SwingUtilities.isRightMouseButton(e)) // right button, with or without a modifier key
		{
			if (objectShape != null && objectDragging == true)
			{
				addPendingDragUndo();
				Point2D.Double real = new Point2D.Double();
				screenToReal(e, real);

				real.x = real.x + objectOffset.x;
				real.y = real.y + objectOffset.y;

				if (objectShape.getType().equals("object"))
				{
					ObjectMap objectMap = getObjectMapFromObject(objectShape);

					int imageXY[] = { 0, 0 };
					realToImage(real, objectMap.getImageWidth(), objectMap.getImageHeight(), imageXY);

					objectShape.setImageXY(imageXY[0], imageXY[1]);
					objectShape.calcShape(new Point2D.Double(real.x, real.y));

					editorFrame.documentIsModified = true;
					objectMap.setChanged(true);
					invalidate();
					repaint();
				}
				else if (objectShape.getType().equals("graphic object"))
				{
					objectShape.calcShape(new Point2D.Double(real.x, real.y));

					editorFrame.documentIsModified = true;
					invalidate();
					repaint();
				}
			}
			else if (reliefShape != null && reliefDragging == true)
			{
				addPendingDragUndo();
				Point2D.Double real = new Point2D.Double();
				screenToReal(e, real);

				real.x = real.x + reliefOffset.x;
				real.y = real.y + reliefOffset.y;

				reliefShape.setPoint2D(reliefPointIndex, real, boundingRectangle);
				editorFrame.documentIsModified = true;
				editorFrame.getReliefs().setChanged(true);
				invalidate();
				repaint();
			}
			// the ground: the view, dragged
			else
				pan(e);
		}
		else if (SwingUtilities.isMiddleMouseButton(e)) // middle button
			pan(e);
		else if (leftPress != null || panning)
			// the left button, pressed on nothing that's dragged: the view, dragged
			pan(e);
		else
		{
			screenToReal(e, mousePoint);

			switch (currentState)
			{
				case STATE_MOVE_SEGMENTS :
				{
					if (handleDragging == -1)
						return;

					if (handledShape.getType().equals("str"))
					{
						//						dragStraightEnd();
					} else
					{
						//						dragCurveEnd();
					}
				}
					break;
			}
		}
	}

	/** input events management */
	public void mouseMoved(MouseEvent e)
	{
		if (editorFrame.getTrackData() == null)
			return;

		screenToReal(e, mousePoint);
		showCameraTip(e);
		if (invisibleDrawing != null)
		{
			invisibleMouse = e.getPoint();
			repaint();
		}

		if (editorFrame.getEditTrackEdges())
		{
			EdgeHandle over = edgeAt(e.getPoint());
			if (!sameHandle(over, edgeHover))
			{
				edgeHover = over;
				setCursor(over == null ? java.awt.Cursor.getDefaultCursor() : java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
				repaint();
			}
		}

		if (editorFrame.getCursorCoordinates())
		{
			invalidate();
			repaint();
		}

		try
		{
			switch (currentState)
			{
				case STATE_NONE :
				{
					// must check for a object under the mouse
					Segment obj = findObjAtMousePos();

					if (obj != null)
					{
						if (obj.getType().equals("graphic object") ||
							obj.getType().equals("object") ||
							obj.getType().equals("rgt") ||
							obj.getType().equals("lft") ||
							obj.getType().equals("str"))
						{
							objectName = new String(obj.getName());
							invalidate();
							repaint();
						}
					}
					else if (objectName != null)
					{
						objectName = null;
						invalidate();
						repaint();
					}
				}
					break;

				case STATE_CREATE_LEFT_SEGMENT :
				case STATE_CREATE_RIGHT_SEGMENT :
				case STATE_CREATE_STRAIGHT :
				case STATE_MOVE_SEGMENTS :
				case STATE_DELETE :
				case STATE_SUBDIVIDE :
				case STATE_FINISH_LINE :
				{
					if (dragging)
						return;

					// must check for a segment under the mouse
					Segment obj = findObjAtMousePos();

					if (obj == null)
					{
						if (handles.size() > 0)
						{
							handles.clear();
						}

						if (handledShape != null)
						{
							handledShape = null;

							invalidate();
							repaint();
						}
					}
					else
					{
						handles.clear();
						handledShape = obj;

						if (currentState == STATE_CREATE_LEFT_SEGMENT ||
							currentState == STATE_CREATE_RIGHT_SEGMENT ||
							currentState == STATE_CREATE_STRAIGHT ||
							currentState == STATE_FINISH_LINE)
						{
							double maxDist = Double.MAX_VALUE;
							Iterator<Segment> i = editorFrame.getTrackData().getSegments().iterator();
							while (i.hasNext())
							{
								Segment o = i.next();

								if (maxDist > o.endTrackCenter.distance(mousePoint))
								{
									maxDist = o.endTrackCenter.distance(mousePoint);
									obj = o;
								}
							}

							handledShape = obj;
							handle.calcShape(handledShape.endTrackCenter);

							handles.add(handle);
						}
						invalidate();
						repaint();
					}
				}
					break;

//				case STATE_DELETE :
//				{
//				}
//					break;
			}
		} catch (Exception ex)
		{
			ex.printStackTrace();
		}
	}

	public void mouseWheelMoved(MouseWheelEvent e)
	{
		if (editorFrame.getTrackData() == null)
			return;

		// zoomed in or out where the mouse is, as a map (OpenStreetMap): the place under
		// it stays there (a touchpad's small steps zoom as smoothly)
		zoomAt(e.getPoint(), Math.pow(WHEEL_ZOOM, -e.getPreciseWheelRotation()));
		screenToReal(e, mousePoint);

		if (editorFrame.getCursorCoordinates())
		{
			invalidate();
			repaint();
		}

		if (editorFrame.getCursorNames())
		{
			// must check for a object under the mouse
			Segment obj = findObjAtMousePos();

			if (obj != null)
			{
				if (obj.getType().equals("graphic object") ||
					obj.getType().equals("object") ||
					obj.getType().equals("rgt") ||
					obj.getType().equals("lft") ||
					obj.getType().equals("str"))
				{
					objectName = new String(obj.getName());
					invalidate();
					repaint();
				}
			}
			else if (objectName != null)
			{
				objectName = null;
				invalidate();
				repaint();
			}
		}
	}

	//	/** input events management */
	//	/**
	//	 * Drags end of handledShape (straight segment)
	//	 *
	//	 * @param currentPoint
	//	 * Point to move end of handledShape to (in meters)
	//	 */
	//	void dragStraightEnd()
	//	{
	//		try
	//		{
	//			// must find the curve segment concerned by this movement
	//
	//			XmlObjShape prevSegment = handledShape;
	//
	//			for (;;)
	//			{
	//				if (prevSegment == paintTrackSegments.get(0))
	//					return;
	//
	//				prevSegment = prevSegment.previousShape;
	//
	//				if (prevSegment == handledShape)
	//					return;
	//
	//				if (prevSegment.getClass().getName().indexOf("Curve") != -1)
	//					break;
	//			}
	//
	//			Curve curveSegment = (Curve) prevSegment;
	//
	//			if (curveSegment.allDatas[Curve.radiusStart] !=
	// curveSegment.allDatas[Curve.endRadius])
	//				return; // this curve segment doesn't have a constant radiusStart
	//
	//			XmlObjShape straightSegment = handledShape;
	//
	//			// define points O, B, C;
	//			Point2D.Double O, B, C;
	//
	//			O = curveSegment.center;
	//			B = mousePoint;
	//			C = curveSegment.startTrackCenter;
	//
	//			if (O.distance(B) == 0)
	//				return;
	//
	//			// calc A point (2 solutions)
	//			double alpha = Math.acos(Curve.radiusStart / O.distance(B));
	//			while (alpha < -Math.PI)
	//				alpha += EPMath.PI_MUL_2;
	//			while (alpha > Math.PI)
	//				alpha -= EPMath.PI_MUL_2;
	//
	//			double beta = Math.atan2(B.getY() - O.getY(), B.getX() - O.getX());
	//			while (beta < -Math.PI)
	//				beta += EPMath.PI_MUL_2;
	//			while (beta > Math.PI)
	//				beta -= EPMath.PI_MUL_2;
	//
	//			Point2D.Double A1 = new Point2D.Double();
	//			Point2D.Double A2 = new Point2D.Double();
	//
	//			double alphaToA1 = beta + alpha;
	//			double alphaToA2 = beta - alpha;
	//
	//			A1.setLocation(O.getX() + Math.cos(alphaToA1) * Curve.radiusStart,
	// O.getY() +
	// Math.sin(alphaToA1)
	//					* Curve.radiusStart);
	//			A2.setLocation(O.getX() + Math.cos(alphaToA2) * Curve.radiusStart,
	// O.getY() +
	// Math.sin(alphaToA2)
	//					* Curve.radiusStart);
	//
	//			// select 'good' solution
	//
	//			double d1 = A1.distance(curveSegment.endTrackCenter);
	//			double d2 = A2.distance(curveSegment.endTrackCenter);
	//
	//			double arc;
	//
	//			if (d1 < d2)
	//				arc = Math.atan2(C.getY() - O.getY(), C.getX() - O.getX())
	//						- Math.atan2(A1.getY() - O.getY(), A1.getX() - O.getX());
	//			else
	//				arc = Math.atan2(C.getY() - O.getY(), C.getX() - O.getX())
	//						- Math.atan2(A2.getY() - O.getY(), A2.getX() - O.getX());
	//			while (arc < 0)
	//				arc += EPMath.PI_MUL_2;
	//			while (arc >= EPMath.PI_MUL_2)
	//				arc -= EPMath.PI_MUL_2;
	//
	//			if (currentMovedShape != curveSegment)
	//			{
	//				// install undo step
	//				UndoStep undoStep = new UndoStepModifyTrackSegment(curveSegment);
	//				undoSteps.add(undoStep);
	//				redoSteps.clear();
	//				undoStep.redo();
	//
	//				currentMovedShape = curveSegment;
	//			}
	//
	//			curveSegment.segment.setAttributeOfPart("attnum", "name", "arc", "unit",
	// "rad");
	//			curveSegment.segment.setAttributeOfPartDouble("attnum", "name", "arc",
	// "val", Math.abs(arc));
	//
	//			calcGeometricObjects();
	//
	//			editorFrame.documentIsModified = true;
	//		} catch (Exception e)
	//		{
	//			e.printStackTrace();
	//		}
	//	}
	//
	//	/**
	//	 * Drags end of handledShape (curve segment)
	//	 *
	//	 * @param currentPoint
	//	 * Point to move end of handledShape to (in meters)
	//	 */
	//	void dragCurveEnd()
	//	{
	//		try
	//		{
	//			Point2D.Double a = handledShape.startTrackCenter;
	//			Point2D.Double b = mousePoint;
	//
	//			double dAB = b.distance(a);
	//
	//			if (dAB == 0)
	//				return;
	//
	//			double alpha = handledShape.startTrackAlpha;
	//			while (alpha < -Math.PI)
	//				alpha += EPMath.PI_MUL_2;
	//			while (alpha > Math.PI)
	//				alpha -= EPMath.PI_MUL_2;
	//
	//			double beta = Math.atan2(b.getY() - a.getY(), b.getX() - a.getX());
	//			while (beta < -Math.PI)
	//				beta += EPMath.PI_MUL_2;
	//			while (beta > Math.PI)
	//				beta -= EPMath.PI_MUL_2;
	//
	//			double gamma = (beta - alpha);
	//			while (gamma < -Math.PI)
	//				gamma += EPMath.PI_MUL_2;
	//			while (gamma > Math.PI)
	//				gamma -= EPMath.PI_MUL_2;
	//
	//			if (gamma == 0)
	//				return;
	//
	//			double arc = Math.abs(2 * gamma);
	//
	//			double r = dAB / (2 * Math.sin(gamma));
	//
	//			boolean rgt = handledShape.segment.getAttributeOfPart("attstr", "name",
	// "type", "val").equals("rgt");
	//
	//			if (Math.abs(r) < trackWidth
	//					/ 2
	//					+ handledShape.allDatas[rgt ? XmlObjShape.rightBorderWidth :
	// XmlObjShape.leftBorderWidth]
	//					+ handledShape.allDatas[rgt ? Math.max(XmlObjShape.rightSideStartWidth,
	//							XmlObjShape.rightSideEndWidth) : Math.max(XmlObjShape.leftSideStartWidth,
	//							XmlObjShape.leftSideEndWidth)])
	//				return; // radiusStart would be too little
	//
	//			if (!((r < 0 && rgt) || (r > 0 && !rgt)))
	//				return; // the curvature would be inversed
	//
	//			if (arc >= 360)
	//				return; // the arc would be to big
	//
	//			if (arc * Math.abs(r) > 2000)
	//				return; // the segment would be too long
	//
	//			if (currentMovedShape != handledShape)
	//			{
	//				// install undo step
	//				UndoStep undoStep = new UndoStepModifyTrackSegment(handledShape);
	//				undoSteps.add(undoStep);
	//				redoSteps.clear();
	//				undoStep.redo();
	//
	//				currentMovedShape = handledShape;
	//			}
	//
	//			handledShape.segment.setAttributeOfPart("attnum", "name", "radiusStart",
	// "unit", "m");
	//			handledShape.segment.setAttributeOfPartDouble("attnum", "name",
	// "radiusStart",
	// "val", Math.abs(r));
	//			handledShape.segment.setAttributeOfPartDouble("attnum", "name", "end
	// radiusStart", "val", Math.abs(r)); // constant
	//			// rayon
	//
	//			handledShape.segment.setAttributeOfPart("attnum", "name", "arc", "unit",
	// "rad");
	//			handledShape.segment.setAttributeOfPartDouble("attnum", "name", "arc",
	// "val", arc);
	//
	//			calcGeometricObjects();
	//
	//			editorFrame.documentIsModified = true;
	//		} catch (Exception e)
	//		{
	//			e.printStackTrace();
	//		}
	//	}
	//
	/**
	 * Look for an object under mouse position
	 *
	 * @param e
	 *            Event containing mouse position (mouse move event)
	 * @return Object under mouse pos, or null if none
	 */
	protected Segment findObjAtMousePos()
	{
		if (editorFrame.getTrackData() == null)
			return null;

		// must look for an object under the mouse first
		if (showObjects)
		{
			for (ObjectMap objectMap : editorFrame.getObjectMaps())
			{
				for (ObjShapeObject object : objectMap.getObjects())
				{
					try
					{
						if (Class.forName("utils.circuit.Segment").isAssignableFrom(object.getClass())
								&& object.contains(mousePoint))
						{
							// object found !
							return object;
						}
					}
					catch (Exception ex)
					{
						ex.printStackTrace();
					}
				}
			}

			for (GraphicObject graphicObject : shownGraphicObjects())
			{
				ObjShapeObject object = graphicObject.getShape();

				try
				{
					if (Class.forName("utils.circuit.Segment").isAssignableFrom(object.getClass())
							&& object.contains(mousePoint))
					{
						// object found !
						return object;
					}
				}
				catch (Exception ex)
				{
					ex.printStackTrace();
				}
			}
		}

		try
		{
			Iterator<Segment> i = editorFrame.getTrackData().getSegments().iterator();
			while (i.hasNext())
			{
				Segment obj = i.next();

				if (Class.forName("utils.circuit.Segment").isAssignableFrom(obj.getClass())
						&& obj.contains(mousePoint))
				{
					// object found !
					return obj;
				}
			}
		} catch (Exception ex)
		{
			ex.printStackTrace();
		}

		if (showReliefs)
		{
			Vector<ObjShapeRelief> reliefs = editorFrame.getReliefs().getReliefs();

			for (int i = 0; i < reliefs.size(); i++)
			{
				ObjShapeRelief relief = reliefs.get(i);

				try
				{
					if (Class.forName("utils.circuit.ObjShapeRelief").isAssignableFrom(relief.getClass())
							&& relief.contains(mousePoint))
					{
						// relief found !
						return relief;
					}
				}
				catch (Exception ex)
				{
					ex.printStackTrace();
				}
			}
		}
		return null;
	}

	//	/**
	//	 * Set zoom factor and
	//	 */
	//	public void setZoomFactorSeeAllTerrain()
	//	{
	//	}
	//
	/**
	 * Drags the view with the mouse, as a map: once it has moved PAN_START from the
	 * press, the ground under it moves with it.
	 */
	private void pan(MouseEvent e)
	{
		Point now = e.getLocationOnScreen();
		if (!panning)
		{
			if (panStart == null || now.distance(panStart) <= PAN_START)
				return;
			panning = true;
		}
		JViewport viewPort = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
		if (viewPort != null && panLast != null)
		{
			Point at = viewPort.getViewPosition();
			int x = Math.max(0, Math.min(getWidth() - viewPort.getWidth(), at.x + panLast.x - now.x));
			int y = Math.max(0, Math.min(getHeight() - viewPort.getHeight(), at.y + panLast.y - now.y));
			viewPort.setViewPosition(new Point(x, y));
			repaint();
		}
		panLast = now;
	}

	/**
	 * Zooms by the factor with the place under the point (in the view's pixels) staying
	 * under it, no further in than MAX_ZOOM nor out than the track's bounds
	 * MIN_TRACK_PIXELS across.
	 */
	public void zoomAt(Point point, double factor)
	{
		if (boundingRectangle == null || !(factor > 0))
			return;
		Rectangle r = getVisibleRect();
		double size = Math.max(boundingRectangle.getWidth(), boundingRectangle.getHeight());
		double least = size > 0 ? MIN_TRACK_PIXELS / size : 0;
		double zoom = Math.max(Math.min(zoomFactor * factor, MAX_ZOOM), Math.min(least, zoomFactor));
		if (zoom == zoomFactor)
			return;
		// the visible center (see getVisibleCenter) and the point's way from it, in pixels
		double dx = point.getX() - (r.getX() + r.getWidth() / 2), dy = point.getY() - (r.getY() + r.getHeight() / 2);
		Point2D.Double c = getVisibleCenter();
		showAt(zoom, new Point2D.Double(c.getX() + dx / zoomFactor - dx / zoom, c.getY() + dy / zoomFactor - dy / zoom));
	}

	/**
	 * Augments zoom factor by multiplying it by 1.2
	 */
	public void incZoomFactor()
	{
		setZoomFactor(zoomFactor * 1.2);
	}

	/**
	 * Lowers zoom factor by dividing it by 1.2
	 */
	public void decZoomFactor()
	{
		setZoomFactor(zoomFactor / 1.2);
	}

	/**
	 * Define precise zoom factor
	 *
	 * @param newZoomFactor
	 */
	public double getZoomFactor()
	{
		return zoomFactor;
	}

	/**
	 * @return the point at the center of the visible part of the view, in the same
	 *         coordinates as screenCenter (which is only updated when painting)
	 */
	public Point2D.Double getVisibleCenter()
	{
		if (boundingRectangle == null)
			return null;
		Rectangle r = getVisibleRect();
		return new Point2D.Double(r.getX() / zoomFactor + boundingRectangle.getX() - pad,
			r.getY() / zoomFactor + boundingRectangle.getY() - pad);
	}

	/** @return the track, its terrain border and its reliefs: what fitToWindow shows, m */
	private Rectangle2D.Double contentBounds()
	{
		// the terrain border is the track's bounds and the border margin around them
		double border = editorFrame.getTrackData().getGraphic().getTerrainGeneration().getBorderMargin();
		if (Double.isNaN(border))
			border = TerrainGeneration.DEFAULT_BORDER_MARGIN;
		Rectangle2D.Double content = new Rectangle2D.Double(boundingRectangle.getX() - border,
			boundingRectangle.getY() - border, boundingRectangle.getWidth() + 2 * border,
			boundingRectangle.getHeight() + 2 * border);

		// the reliefs (see ObjShapeRelief.calcShape)
		Reliefs reliefs = editorFrame.getReliefs();
		if (reliefs != null)
		{
			for (ObjShapeRelief relief : reliefs.getReliefs())
			{
				for (double[] vertex : relief.getVertices())
					content.add(vertex[0] + boundingRectangle.getX(), -vertex[2] + boundingRectangle.getY());
			}
		}
		return content;
	}

	/** how much room, beyond what's shown fitting the window, the view can be moved into, a share of the track's size */
	private static final double	PAD_SHARE	= 0.25;

	/** @return the room around the track's bounds the view can be moved and zoomed into (pad), m */
	private double viewPad()
	{
		Rectangle2D.Double content = contentBounds();
		double out = Math.max(Math.max(boundingRectangle.getX() - content.getX(), content.getMaxX() - boundingRectangle.getMaxX()),
			Math.max(boundingRectangle.getY() - content.getY(), content.getMaxY() - boundingRectangle.getMaxY()));
		return Math.max(0, out) + PAD_SHARE * Math.max(boundingRectangle.getWidth(), boundingRectangle.getHeight());
	}

	/**
	 * Zooms and scrolls to show all of the track, its terrain border and its reliefs,
	 * centered in the window.
	 */
	public void fitToWindow()
	{
		if (boundingRectangle == null)
			return;

		Rectangle2D.Double content = contentBounds();
		Rectangle r = getVisibleRect();
		if (r.getWidth() <= 0 || r.getHeight() <= 0 || content.getWidth() <= 0 || content.getHeight() <= 0)
			return;

		// a little room around it
		double zoom = 0.95 * Math.min(r.getWidth() / content.getWidth(), r.getHeight() / content.getHeight());

		// showAt's center is in the view's own coordinates, which are flipped vertically
		// about the track's bounds
		double centerX = content.getCenterX();
		double centerY = 2 * boundingRectangle.getY() + boundingRectangle.getHeight() - content.getCenterY();
		showAt(zoom, new Point2D.Double(centerX, centerY));
	}

	/**
	 * Zooms to the zoom factor with the point (from getVisibleCenter) at the center.
	 */
	public void showAt(double newZoomFactor, Point2D.Double center)
	{
		screenCenter = new Point2D.Double(center.getX(), center.getY());
		setZoomFactor(newZoomFactor);
	}

	public void setZoomFactor(double newZoomFactor)
	{
		try
		{
			if (boundingRectangle == null)
			{
				return;
			}

			// update internal zoom factor
			zoomFactor = newZoomFactor;
			pad = viewPad();

			// new visible part of screen in pixels
			Rectangle r = getVisibleRect();

			// out zone size in meters
			outZoneWidth = (r.getWidth() / 2) / zoomFactor + pad;
			outZoneHeight = (r.getHeight() / 2) / zoomFactor + pad;

			// new visible part of screen in meters
			Rectangle2D.Double visibleRect = new Rectangle2D.Double(r.getX() / zoomFactor + boundingRectangle.getX()
					- outZoneWidth, r.getY() / zoomFactor + boundingRectangle.getY() - outZoneHeight, r.getWidth()
					/ zoomFactor, r.getHeight() / zoomFactor);

			// set new screen size in pixels
			setMaximumSize(new Dimension(
					(int) (newZoomFactor * (boundingRectangle.getWidth() + visibleRect.getWidth() + 2 * pad)),
					(int) (newZoomFactor * (boundingRectangle.getHeight() + visibleRect.getHeight() + 2 * pad))));
			setMinimumSize(getMaximumSize());
			setPreferredSize(getMaximumSize());
			setSize(getMaximumSize());

			// define affine transformation
			affineTransform.setToIdentity();
			affineTransform.translate((outZoneWidth + boundingRectangle.getWidth() / 2) * zoomFactor,
					(outZoneHeight + boundingRectangle.getHeight() / 2) * zoomFactor);
			affineTransform.scale(zoomFactor, -zoomFactor);
			affineTransform.translate(-boundingRectangle.getX() - boundingRectangle.getWidth() / 2, -boundingRectangle
					.getY()
					- boundingRectangle.getHeight() / 2);
			inverseAffineTransform = affineTransform.createInverse();

			// scroll to keep same screen center as previously: set straight on the
			// viewport, as scrolling to a rectangle is held inside the view's size from
			// before (zooming in, it would stay where it was)
			int x = (int) Math.round(zoomFactor * (screenCenter.getX() - boundingRectangle.getX() + outZoneWidth) - r.getWidth() / 2);
			int y = (int) Math.round(zoomFactor * (screenCenter.getY() - boundingRectangle.getY() + outZoneHeight) - r.getHeight() / 2);
			JViewport viewPort = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
			if (viewPort != null)
			{
				x = Math.max(0, Math.min(getWidth() - viewPort.getWidth(), x));
				y = Math.max(0, Math.min(getHeight() - viewPort.getHeight(), y));
				viewPort.setViewPosition(new Point(x, y));
			}
			else
				scrollRectToVisible(new Rectangle(x, y, (int) r.getWidth(), (int) r.getHeight()));

			// calculate and draw
			revalidate();
			invalidate();
			repaint();
		} catch (Exception e)
		{
			e.printStackTrace();
		}
	}

	/**
	 * Paint all paintable objects
	 *
	 * @param g
	 */
	public void paint(Graphics g)
	{
		if (editorFrame.getTrackData() == null)
			return;

		graphics = g;

		// visible part of screen in pixels
		Rectangle r = getVisibleRect();

		// the point under the cursor, from where the cursor is now: opening a track,
		// zooming and scrolling change it without the mouse moving (null when the
		// cursor isn't over the view)
		Point mouse = getMousePosition();
		if (mouse != null)
		{
			mousePoint.setLocation(mouse.getX(), mouse.getY());
			inverseAffineTransform.transform(mousePoint, mousePoint);
		}

		if (editorFrame.getTrackData() != null && editorFrame.getTrackData().getSegments() != null)
		{
			if (boundingRectangle == null)
			{
				drawCursorText(g, r, mouse);
				return;
			}

			// out zone size in meters
			outZoneWidth = (r.getWidth() / 2) / zoomFactor + pad;
			outZoneHeight = (r.getHeight() / 2) / zoomFactor + pad;

			Rectangle2D.Double visibleRect = new Rectangle2D.Double(r.getX() / zoomFactor + boundingRectangle.getX()
					- outZoneWidth, r.getY() / zoomFactor + boundingRectangle.getY() - outZoneHeight, r.getWidth()
					/ zoomFactor, r.getHeight() / zoomFactor);

			// visible part of screen center in meters
			screenCenter = new Point2D.Double(visibleRect.getX() + visibleRect.getWidth() / 2, visibleRect.getY()
					+ visibleRect.getHeight() / 2);

			// Paints background image

			if (showBackground && backgroundImg != null && !editorFrame.getTrackData().getSegments().isEmpty())
			{
				Segment firstObj = editorFrame.getTrackData().getSegments().get(0);
				Point2D.Double p1 = new Point2D.Double(0, 0);
				p1.setLocation(firstObj.points[0]);
				p1.setLocation(p1.getX() + Properties.getInstance().getImgOffset().getX(), p1.getY() + Properties.getInstance().getImgOffset().getY());
				Point2D.Double p2 = new Point2D.Double(backgroundRectangle.getWidth(), backgroundRectangle.getHeight());
				p2.setLocation(p2.getX(), p2.getY());

				p1 = (Point2D.Double) affineTransform.transform(p1, null);

				g.drawImage(backgroundImg.getImage(), (int) (p1.getX()), (int) (p1.getY()),
						(int) (p2.getX() * zoomFactor), (int) (p2.getY() * zoomFactor), null);
			}

			// paint the circuit
			//			Rectangle2D.Double br = boundingRectangle;
			//			g.drawRect((int)br.x,(int)br.y,(int)br.width,(int)br.height);

			// over the background image, only the parts the project says (Properties > Image: Show)
			int parts = showBackground && backgroundImg != null ? Properties.getInstance().getShownParts() : Segment.DRAW_ALL;
			// the barriers that are the pit buildings aren't drawn: worked out first
			refreshPitOutlines();
			if (editorFrame.getColorSegments())
				fillSegments(g, parts);

			// OpenStreetMap's areas of ground with a surface, its run-offs and its kerbs: over the segments' colors, under
			// the track's lines, so the track is all shown whichever of them are shown
			// (in the color the segments are drawn in after)
			Color segmentColor = g.getColor();
			if (editorFrame.getShowOsmSurfaces())
				drawOsmSurfaces((Graphics2D) g);
			if (editorFrame.getShowOsmRunoffs())
				drawOsmRunoffs((Graphics2D) g);
			if (editorFrame.getShowOsmKerbs())
				drawOsmKerbs((Graphics2D) g);
			g.setColor(segmentColor);
			Iterator<Segment> i = editorFrame.getTrackData().getSegments().iterator();
			while (i.hasNext())
			{
				Segment obj = i.next();

				if (obj != selectedShape)
				{
					obj.draw(g, affineTransform, parts);
				}
			}
			//		}
			//
			//			if (pits != null)
			//				pits.draw(g, affineTransform);

			// CSR, experimental: the sides' strips, always, in lines as the rest of the segments are (colours are for what
			// OpenStreetMap has)
			if ((parts & Segment.DRAW_SIDES) != 0)
				drawSideStrips((Graphics2D) g);

			// the pit buildings go with the sides they stand on
			if ((parts & Segment.DRAW_SIDES) != 0)
				drawPitBuildings(g);

			if (showCameras)
				drawCameras(g);

			if (terrain != null && terrainBorderMustBeShown)
			{
				terrain.calcShape(editorFrame, boundingRectangle);
				terrain.draw(g, affineTransform);
			}

			if (selectedShape != null)
			{
				g.setColor(Color.red);
				selectedShape.draw(g, affineTransform, parts);
			}

			if (handledShape != null)
			{
				g.setColor(Color.YELLOW);
				handledShape.draw(g, affineTransform);
			}

			g.setColor(Color.blue);
			i = handles.iterator();

			while (i.hasNext())
			{
				i.next().draw(g, affineTransform);
			}

			if (editorFrame.getShowCenterLine())
				drawCenterLine((Graphics2D) g);

			if (editorFrame.getShowRoadEdges())
				drawRoadEdges((Graphics2D) g);

			if (editorFrame.getShowOsmRoadEdges() || editorFrame.getShowOsmCenterLine())
				drawOsmRaceways((Graphics2D) g, editorFrame.getShowOsmCenterLine(), editorFrame.getShowOsmRoadEdges());

			if (editorFrame.getEditTrackEdges())
				drawEdgeHandles((Graphics2D) g);

			if (editorFrame.getShowMarshalPosts())
				drawMarshalPosts((Graphics2D) g);

			if (editorFrame.getShowOsmPitLanes())
				drawOsmPitLanes((Graphics2D) g);

			if (editorFrame.getShowOsmServiceWays())
				drawOsmServiceWays((Graphics2D) g);

			if (editorFrame.getShowOsmMarkings())
				drawOsmMarkings((Graphics2D) g);

			if (osmWoods != null)
				drawOsmWoods((Graphics2D) g);

			if (osmTrees != null)
				drawOsmTrees((Graphics2D) g);

			if (osmBuildings != null)
				drawOsmBuildings((Graphics2D) g);

			if (osmPoles != null)
				drawOsmPoles((Graphics2D) g);

			if (osmBarriers != null)
				drawOsmBarriers((Graphics2D) g);

			if (osmBarriers != null && (invisibleLines != null || invisibleDrawing != null))
				drawInvisibleBarriers((Graphics2D) g);

			if (pitsPreview != null)
				drawPitsPreview((Graphics2D) g);

			if (showObjects)
			{
				for (ObjectMap objectMap : editorFrame.getObjectMaps())
				{
					for (ObjShapeObject object : objectMap.getObjects())
					{
						g.setColor(object.getColor());
						if (object == selectedShape)
						{
							Graphics2D g2 = (Graphics2D) g;
							g2.setStroke(new BasicStroke(3));
						}

						object.draw(g, affineTransform);

						if (object == selectedShape)
						{
							Graphics2D g2 = (Graphics2D) g;
							g2.setStroke(new BasicStroke(1));
						}
					}
				}

				for (GraphicObject graphicObject : shownGraphicObjects())
				{
					ObjShapeObject object = graphicObject.getShape();

					g.setColor(object.getColor());
					if (object == selectedShape)
					{
						Graphics2D g2 = (Graphics2D) g;
						g2.setStroke(new BasicStroke(3));
					}

					object.draw(g, affineTransform);

					if (object == selectedShape)
					{
						Graphics2D g2 = (Graphics2D) g;
						g2.setStroke(new BasicStroke(1));
					}
				}
			}

			if (showReliefs)
			{
				g.setColor(Color.blue);
				Reliefs reliefs = editorFrame.getReliefs();
				for (int j = 0; j < reliefs.getReliefs().size(); j++)
				{
					ObjShapeRelief relief = reliefs.getReliefs().get(j);

					relief.draw(g, affineTransform);
				}
				// the lines along the buildings, in their own color: made with the elevation map, not edited here
				g.setColor(BUILDING_LINE);
				for (ObjShapeRelief line : reliefs.getBuildingReliefs())
					line.draw(g, affineTransform);
			}
		}
		// over the track, so it can be read
		drawCursorText(g, r, mouse);
	}

	/** The cursor's coordinates and the name of what's under it, when the preferences say */
	private void drawCursorText(Graphics g, Rectangle r, Point mouse)
	{
		g.setColor(getForeground());
		if (editorFrame.getCursorCoordinates() && mouse != null)
		{
			if (editorFrame.getTrackData() != null && editorFrame.getTrackData().getSegments() != null)
			{
				String coordinates = null;

				// must check for a object under the mouse
				Segment obj = findObjAtMousePos();

				if (obj != null)
				{
					if (obj.getType().equals("rgt") ||
						obj.getType().equals("lft") ||
						obj.getType().equals("str"))
					{
						MutableDouble height = new MutableDouble();
						MutableDouble slopeLeft = new MutableDouble();
						MutableDouble slopeRight = new MutableDouble();
						if (obj.getHeightAndSlopeAt(mousePoint.x, mousePoint.y, height, slopeLeft, slopeRight))
						{
							double slope = (slopeLeft.getValue() + slopeRight.getValue()) / 2.0;

							coordinates = String.format("x: %.3f y: %.3f z: %.3f grade: %.3f", mousePoint.x, mousePoint.y, height.getValue(), slope);
						}
					}
				}

				if (coordinates == null)
				{
					coordinates = String.format("x: %.3f y: %.3f", mousePoint.x, mousePoint.y);
				}

				graphics.drawString(coordinates, r.x + 10, r.y + 20);
			}
		}

		if (editorFrame.getCursorNames())
		{
			if (objectName != null)
			{
				graphics.drawString(objectName, r.x + 10, r.y + 40);
			}
		}

	}

//	public Dimension getPreferredScrollableViewportSize()
//	{
//		return (getPreferredSize());
//	}
//	public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction)
//	{
//		return (10);
//	}
//	public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction)
//	{
//		return (10);
//	}
//	public boolean getScrollableTracksViewportWidth()
//	{
//		return (false);
//	}
//	public boolean getScrollableTracksViewportHeight()
//	{
//		return (false);
//	}


	private void jbInit() throws Exception
	{
		this.setMinimumSize(new Dimension(32767, 32767));
		this.setPreferredSize(new Dimension(32767, 32767));
		this.setSize(new Dimension(32767, 32767));

		//		this.addHierarchyBoundsListener(new
		// java.awt.event.HierarchyBoundsAdapter()
		//		{
		//			public void ancestorResized(HierarchyEvent e)
		//			{
		//				this_ancestorResized(e);
		//			}
		//		});
	}
	//
	//	void this_ancestorResized(HierarchyEvent e)
	//	{
	//		if (isAncestorResizing)
	//			return;
	//
	//		isAncestorResizing = true;
	//
	//		try
	//		{
	//			if (circuit != null)
	//			{
	//				// create the geometric representation of the circuit
	//				calcGeometricObjects();
	//			}
	//		} catch (Exception ex)
	//		{
	//			ex.printStackTrace();
	//		}
	//
	//		isAncestorResizing = false;
	//	}
	//
	public void setState(int state)
	{
		currentState = state;
		setCursor(java.awt.Cursor.getDefaultCursor());
		// no segment marked as under the cursor for the mode before (deleting's yellow)
		clearHandled();
		repaint();

		boolean mustFire = (selectedShape != null);
		selectedShape = null;

		if (mustFire)
			fireSelectionChanged(selectionChangedEvent);

		if (segmentParamDialog != null)
		{
			if (!segmentParamDialog.dirty)
			{
				//popUndo();
			}

			segmentParamDialog.dispose();
			segmentParamDialog = null;
		}
	}
	//
	//	public void showArrows(boolean show)
	//	{
	//		showArrows = show;
	//
	//		try
	//		{
	//			calcGeometricObjects();
	//		} catch (Exception e)
	//		{
	//			e.printStackTrace();
	//		}
	//	}
	//
//	public void popUndo()
//	{
//		//undoSteps.remove(undoSteps.size() - 1);
//	}

//	public void undo()
//	{
//		if (undoSteps.size() > 0)
//		{
//			UndoStep undoStep = (UndoStep) undoSteps.remove(undoSteps.size() - 1);
//			redoSteps.add(undoStep);
//
//			undoStep.undo();
//
//			try
//			{
//				this.redrawCircuit();
//			} catch (Exception e)
//			{
//				e.printStackTrace();
//			}
//
//			if (undoSteps.size() == 0)
//				editorFrame.documentIsModified = false;
//		}
//	}
//
//	public void redo()
//	{
//		if (redoSteps.size() > 0)
//		{
//			UndoStep undoStep = (UndoStep) redoSteps.remove(redoSteps.size() - 1);
//			undoSteps.add(undoStep);
//
//			undoStep.redo();
//
//			try
//			{
//				this.redrawCircuit();
//			} catch (Exception e)
//			{
//				e.printStackTrace();
//			}
//
//			editorFrame.documentIsModified = true;
//		}
//	}

	/**
	 * Loads the background image shown behind the track, or removes it when
	 * fileName is empty. Only shows the image: the caller records it in the
	 * project and marks the track modified if that changed.
	 */
	public void setBackgroundImage(String fileName)
	{
		backgroundImg = null;

		if (fileName != null && !fileName.isEmpty())
		{
			ImageIcon image = null;
			try
			{
				Path imagePath = Paths.get(fileName);
				Path trackPath = Paths.get(Properties.getInstance().getPath());

				// add path to track to image file name if none present
				if (imagePath.getParent() == null)
				{
					imagePath = Paths.get(trackPath.toString(), fileName);
				}

				File img = new File(imagePath.toString());

				if (img.isFile())
				{
					image = new ImageIcon(imagePath.toString());
					if (image.getImageLoadStatus() != java.awt.MediaTracker.COMPLETE)
						image = null;
				}
			}
			catch (java.nio.file.InvalidPathException e)
			{
				// a name with characters the file system doesn't allow
			}

			if (image != null)
			{
				backgroundImg = image;
				int width = backgroundImg.getIconWidth();
				int height = backgroundImg.getIconHeight();
				double scale = Properties.getInstance().getImageScale();
				if (!(scale > 0))
					scale = 1;
				backgroundRectangle.setFrame(0, 0, width*scale, height*scale);
			}
			else
			{
				JOptionPane.showMessageDialog(editorFrame, "Couldn't open : " + fileName, "Background Image", JOptionPane.ERROR_MESSAGE);
			}
		}

		editorFrame.backgroundImageChanged();
		invalidate();
		repaint();
	}

	/** @return whether there is a background image to show */
	public boolean hasBackgroundImage()
	{
		return backgroundImg != null;
	}

	/**
	 * @return Returns the showBackground.
	 */
	public boolean isShowBackground()
	{
		return showBackground;
	}
	/**
	 * @param showBackground The showBackground to set.
	 */
	public void setShowBackground(boolean showBackground)
	{
		this.showBackground = showBackground;
		if(showBackground && Properties.getInstance().getImage() != null)
		{
			setBackgroundImage(Properties.getInstance().getImage());
		}
	}

	/**
	 * Graphic objects are only placed by Speed Dreams trackgen, so they are hidden
	 * (and not written) when editing a CSR track.
	 */
	private Vector<GraphicObject> shownGraphicObjects()
	{
		if (!editorFrame.hasGraphicObjects())
			return new Vector<GraphicObject>();

		return editorFrame.getGraphicObjects();
	}

	public void setObjects(Vector<GraphicObject> objects)
	{
		for (GraphicObject object : objects)
		{
			ObjShapeObject shape = object.getShape();

			Point2D.Double location = new Point2D.Double();
			location.x = object.getX();
			location.y = object.getY();

			shape.calcShape(location);
		}
	}

	public void setObjectMaps(Vector<ObjectMap> objectMaps)
	{
		double border = editorFrame.getTrackData().getGraphic().getTerrainGeneration().getBorderMargin();

		if (Double.isNaN(border))
		{
			border = 0;
		}

		for (int i = 0; i < objectMaps.size(); i++)
	 	{
			ObjectMap objectMap = objectMaps.get(i);
			Vector<ObjShapeObject> objects = objectMap.getObjects();

			for (int j = 0; j < objects.size(); j++)
			{
				ObjShapeObject object = objects.get(j);

				Point2D.Double location = new Point2D.Double();
				imageToReal(object.getImageX(), object.getImageY(), objectMap.getImageWidth(), objectMap.getImageHeight(), location);

				object.calcShape(location);
			}
	 	}
	}

	public void setReliefs(Reliefs reliefs)
	{
		for (int i = 0; i < reliefs.getReliefs().size(); i++)
	 	{
			ObjShapeRelief relief = reliefs.getReliefs().get(i);

			relief.calcShape(boundingRectangle);
	 	}
		// the lines along the buildings, made with the elevation map: shown, not edited
		for (ObjShapeRelief line : reliefs.getBuildingReliefs())
			line.calcShape(boundingRectangle);
	}

	/**
	 * @return the game's bounds (GameTrack.gameBounds) as a rectangle in the editor's
	 *         frame, or null when the track can't be built
	 */
	private Rectangle2D.Double gameBoundsRectangle()
	{
		try
		{
			utils.circuit.GameTrack track = utils.circuit.GameTrack.build(editorFrame);
			if (track == null || track.segs.isEmpty())
				return null;
			float[] b = track.gameBounds();
			if (!(b[3] > b[0] && b[4] > b[1]))
				return null;
			return new Rectangle2D.Double(b[0], b[1], b[3] - b[0], b[4] - b[1]);
		}
		catch (RuntimeException e)
		{
			return null;
		}
	}

	/**
	 * @return Returns the showObjects.
	 */
	public boolean isShowObjects()
	{
		return showObjects;
	}
	/**
	 * @param showObjects The showObjects to set.
	 */
	public void setShowObjects(boolean showObjects)
	{
		this.showObjects = showObjects;
		if (showObjects)
		{
			if (shownGraphicObjects().size() > 0)
			{
				editorFrame.setCurrentObjectGraphic(true);
			}
			else if (editorFrame.getObjectMaps().size() > 0)
			{
				editorFrame.setCurrentObjectMap(0);
				editorFrame.setCurrentObjectGraphic(false);
			}
			setObjectMaps(editorFrame.getObjectMaps());
		}
	}

	/**
	 * @return Returns the showReliefs.
	 */
	public boolean isShowReliefs()
	{
		return showReliefs;
	}
	/**
	 * @param showReliefs The showObjects to set.
	 */
	public void setShowReliefs(boolean showReliefs)
	{
		this.showReliefs = showReliefs;
		if (showReliefs && editorFrame.getReliefs().hasLines())
		{
			setReliefs(editorFrame.getReliefs());
		}
	}

	public void showTerrainBorder(boolean terrainBorderMustBeShown)
	{
		this.terrainBorderMustBeShown = terrainBorderMustBeShown;
	}

	public synchronized void removeSelectionListener(CircuitViewSelectionListener l)
	{
		if (selectionListeners != null && selectionListeners.contains(l))
		{
			Vector<CircuitViewSelectionListener> v = (Vector<CircuitViewSelectionListener>) selectionListeners.clone();
			v.removeElement(l);
			selectionListeners = v;
		}
	}

	public synchronized void addSelectionListener(CircuitViewSelectionListener l)
	{
		Vector<CircuitViewSelectionListener> v = selectionListeners == null ? new Vector<CircuitViewSelectionListener>(2) : (Vector<CircuitViewSelectionListener>) selectionListeners.clone();
		if (!v.contains(l))
		{
			v.addElement(l);
			selectionListeners = v;
		}
	}

	protected void fireSelectionChanged(CircuitViewSelectionEvent e)
	{
		if (selectionListeners != null)
		{
			Vector<CircuitViewSelectionListener> listeners = selectionListeners;
			int count = listeners.size();
			for (int i = 0; i < count; i++)
			{
				listeners.elementAt(i).circuitViewSelectionChanged(e);
			}
		}
	}

	/**
	 * Tells l after each redraw, when the track's shape may have changed: every edit
	 * of the track, and closing or opening one, ends in a redraw.
	 */
	public void addTrackChangeListener(Runnable l)
	{
		trackChangeListeners.add(l);
	}

	public void removeTrackChangeListener(Runnable l)
	{
		trackChangeListeners.remove(l);
	}

	public void fireTrackChanged()
	{
		for (Runnable l : trackChangeListeners)
			l.run();
	}

	/** The pit buildings' footprints, or Speed Dreams' low wall, with the pits' numbers */
	private static final class PitOutlines
	{
		boolean					noBuilding;
		/** each pit's corners: x, y of the front's start and end, then of the back's end and start */
		final List<double[]>	pits	= new ArrayList<double[]>();
	}

	/** how deep trackgen makes the pit buildings */
	private static final double	PIT_DEEP	= 10.0;

	/** @return where the game puts the pit buildings, as the 3D view draws them; null when there are none */
	private PitOutlines pitOutlines()
	{
		utils.circuit.GameTrack.PitLayout layout;
		utils.circuit.GameTrack track;
		try
		{
			track = utils.circuit.GameTrack.build(editorFrame);
			layout = track == null ? null : track.pitPlaces();
		}
		catch (RuntimeException e)
		{
			markPitBuildingBarriers(null);
			return null;
		}
		markPitBuildingBarriers(track);
		if (layout == null)
			return null;
		PitOutlines outlines = new PitOutlines();
		outlines.noBuilding = layout.noBuilding;
		boolean right = layout.side == utils.circuit.GameTrack.TR_RGT;
		for (utils.circuit.GameTrack.LocalPos p : layout.pits)
		{
			float[] xy = layout.global(p, p.toStart, p.toRight);
			float[] n = utils.circuit.GameTrack.sideNormal(p.seg, xy[0], xy[1], layout.side);
			double x2 = xy[0], y2 = xy[1];
			double x3 = right ? x2 + layout.len * n[1] : x2 - layout.len * n[1];
			double y3 = right ? y2 - layout.len * n[0] : y2 + layout.len * n[0];
			double dx = -PIT_DEEP * n[0], dy = -PIT_DEEP * n[1];
			outlines.pits.add(new double[] { x2, y2, x3, y3, x3 + dx, y3 + dy, x2 + dx, y2 + dy });
		}
		return outlines;
	}

	/**
	 * Has the segments not draw their barriers along the pit buildings, where the game
	 * makes them the pit buildings (GameTrack's TR_PITBUILDING) and trackgen builds none
	 */
	private void markPitBuildingBarriers(utils.circuit.GameTrack track)
	{
		java.util.Map<String, java.util.BitSet> marks = new java.util.HashMap<String, java.util.BitSet>();
		if (track != null)
		{
			java.util.Map<String, int[]> step = new java.util.HashMap<String, int[]>();
			for (utils.circuit.GameTrack.Seg m : track.segs)
			{
				int[] k = step.computeIfAbsent(String.valueOf(m.name), x -> new int[1]);
				for (int side = 0; side < 2; side++)
					if (m.barrier[side] != null && m.barrier[side].style == utils.circuit.GameTrack.TR_PITBUILDING)
						// TR_SIDE_RGT is 0: the right's bit is step * 2 + 1
						marks.computeIfAbsent(String.valueOf(m.name), x -> new java.util.BitSet()).set(k[0] * 2 + (side == utils.circuit.GameTrack.TR_SIDE_RGT ? 1 : 0));
				k[0]++;
			}
		}
		for (Segment segment : editorFrame.getTrackData().getSegments())
			segment.setPitBuildingBarriers(marks.get(segment.getName()));
	}

	/** Works out the pit buildings again (and the barriers they are) when what they're worked out from has changed */
	private void refreshPitOutlines()
	{
		if (editorFrame.getTrackData() == null || editorFrame.getTrackData().getMainTrack() == null)
			return;
		String key = pitOutlinesKey();
		if (!key.equals(pitOutlinesKey))
		{
			pitOutlinesKey = key;
			pitOutlines = pitOutlines();
		}
	}

	/** @return what the pit buildings are worked out from, besides the segments */
	private String pitOutlinesKey()
	{
		utils.circuit.Pits p = editorFrame.getTrackData().getMainTrack().getPits();
		// (and the segments' names and steps: which steps' barriers are the pit buildings)
		StringBuilder steps = new StringBuilder();
		for (Segment segment : editorFrame.getTrackData().getSegments())
			steps.append(segment.getName()).append(':').append(segment.nbSteps).append(',');
		if (p == null)
			return "none|" + steps.toString().hashCode();
		return steps.toString().hashCode() + "|" + editorFrame.getGameType() + "|" + p.getSide() + "|" + p.getLength() + "|" + p.getStyle() + "|" + p.getMaxPits()
			+ "|" + p.getEntry() + "|" + p.getStart() + "|" + p.getStartBuildings() + "|" + p.getStopBuildings()
			+ "|" + p.getEnd() + "|" + p.getExit();
	}

	/**
	 * Outline the pit buildings, as the game places them: each pit's front on the
	 * pit lane and its back behind it, or the low wall of Speed Dreams' "no
	 * building" pits, with each pit's number when there's room for it.
	 */
	public boolean isShowCameras()
	{
		return showCameras;
	}

	public void setShowCameras(boolean showCameras)
	{
		this.showCameras = showCameras;
		if (!showCameras)
		{
			cameraMarkers.clear();
			setToolTipText(null);
		}
	}

	/** Explains the camera under the mouse, when cameras are shown. */
	private void showCameraTip(MouseEvent e)
	{
		utils.circuit.Camera found = null;
		if (showCameras)
			for (java.util.Map.Entry<utils.circuit.Camera, Point> marker : cameraMarkers.entrySet())
				if (marker.getValue().distance(e.getPoint()) <= 9)
					found = marker.getKey();
		if (found == null)
		{
			// else OpenStreetMap's tower or pole there: what it is and how tall
			String tip = osmPoleLabelAt(e.getPoint());
			if (!java.util.Objects.equals(tip, getToolTipText()))
				setToolTipText(tip);
			return;
		}
		// the unit as the game reads it: without one, meters on a straight and radians on a curve
		String units = found.isToStartUnitsKnown() ? found.getToStartUnits() : null;
		utils.circuit.GameTrack.Seg seg = cameraTrack == null ? null : cameraTrack.firstStep(found.getSegment());
		if ((units == null || units.isEmpty()) && seg != null)
			units = seg.type == utils.circuit.GameTrack.TR_STR ? "m" : found.isToStartUnitsKnown() ? "rad" : "deg";
		StringBuilder text = new StringBuilder("<html><b>").append(html(found.getName())).append("</b>");
		text.append("<br>Segment: ").append(html(found.getSegment()));
		text.append("<br>To Start: ").append(number(found.getToStart())).append(units == null || units.isEmpty() ? "" : " " + units);
		text.append("<br>To Right: ").append(number(found.getToRight())).append(" m");
		text.append("<br>Height: ").append(number(found.getHeight())).append(" m");
		text.append("<br>Films from ").append(html(found.getFovStart())).append(" up to ").append(html(found.getFovEnd()));
		if (!filmingCameras.contains(found))
			text.append("<br><font color=red>Never used: cameras later in the list cover its entire range</font>");
		setToolTipText(text.append("</html>").toString());
	}

	private static String html(String text)
	{
		return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;");
	}

	private static String number(double value)
	{
		if (Double.isNaN(value))
			return "0 (default)";
		String text = String.format(java.util.Locale.US, "%.2f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
		return "-0".equals(text) ? "0" : text;
	}

	// the cameras' colors; none is gray, which is the road no camera films
	private static final Color[]	CAMERA_COLORS	= { new Color(0x378ADD), new Color(0x1D9E75), new Color(0xD85A30),
		new Color(0x7F77DD), new Color(0xBA7517), new Color(0xD4537E), new Color(0x639922), new Color(0x1F6F8B),
		new Color(0x2AA8BE), new Color(0xC83C3C) };

	/**
	 * The track cameras as the game places them: the road colored by the camera
	 * that films it (later cameras taking over from earlier ones, gray where none
	 * does), and each camera where it stands, with its name and lines to where
	 * its stretch starts and ends.
	 */
	private void drawCameras(Graphics g)
	{
		java.util.List<utils.circuit.Camera> cameras = editorFrame.getTrackData().getCameras();
		if (cameraTrack == null)
			cameraTrack = utils.circuit.GameTrack.build(editorFrame);
		utils.circuit.GameTrack track = cameraTrack;
		if (track == null || track.segs.isEmpty())
			return;
		utils.circuit.Camera[] owners = track.cameraOwners(cameras);
		// the colors in the order the cameras film round the lap, so neighbors differ,
		// then the cameras that film nothing
		java.util.Map<utils.circuit.Camera, Color> colors = new java.util.HashMap<utils.circuit.Camera, Color>();
		filmingCameras = new java.util.HashSet<utils.circuit.Camera>();
		for (utils.circuit.Camera owner : owners)
			if (owner != null && !colors.containsKey(owner))
			{
				colors.put(owner, CAMERA_COLORS[colors.size() % CAMERA_COLORS.length]);
				filmingCameras.add(owner);
			}
		for (utils.circuit.Camera camera : cameras)
			if (!colors.containsKey(camera))
				colors.put(camera, CAMERA_COLORS[colors.size() % CAMERA_COLORS.length]);
		cameraMarkers.clear();

		Graphics2D g2 = (Graphics2D) g;
		Color oldColor = g2.getColor();
		java.awt.Stroke oldStroke = g2.getStroke();
		java.awt.Font oldFont = g2.getFont();
		Object oldAntialias = g2.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		Point2D.Double p = new Point2D.Double();

		// the road, a piece of each segment at a time
		for (utils.circuit.GameTrack.Seg seg : track.segs)
		{
			utils.circuit.Camera owner = seg.id < owners.length ? owners[seg.id] : null;
			Color c = owner == null ? new Color(150, 150, 150) : colors.get(owner);
			g2.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 120));
			boolean straight = seg.type == utils.circuit.GameTrack.TR_STR;
			int pieces = straight ? 1 : Math.max(2, (int) Math.ceil(Math.toDegrees(seg.arc) / 5));
			int[] x = new int[2 * pieces + 2], y = new int[2 * pieces + 2];
			for (int k = 0; k <= pieces; k++)
			{
				float toStart = straight ? seg.length * k / pieces : seg.arc * k / pieces;
				for (int side = 0; side < 2; side++)
				{
					float[] xy = utils.circuit.GameTrack.local2Global(seg, toStart, side == 0 ? 0 : seg.width);
					p.setLocation(xy[0], xy[1]);
					affineTransform.transform(p, p);
					int i = side == 0 ? k : 2 * pieces + 1 - k;
					x[i] = (int) Math.round(p.getX());
					y[i] = (int) Math.round(p.getY());
				}
			}
			g2.fillPolygon(x, y, x.length);
		}

		// the cameras, and lines to the start and the end of what they film
		g2.setFont(oldFont.deriveFont(java.awt.Font.BOLD, 11f));
		for (utils.circuit.Camera camera : cameras)
		{
			utils.circuit.GameTrack.Seg seg = track.firstStep(camera.getSegment());
			if (seg == null)
				continue;
			float[] eye = track.cameraEye(camera);
			p.setLocation(eye[0], eye[1]);
			affineTransform.transform(p, p);
			int cx = (int) Math.round(p.getX()), cy = (int) Math.round(p.getY());
			cameraMarkers.put(camera, new Point(cx, cy));
			Color c = colors.get(camera);
			g2.setStroke(new BasicStroke(1, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1, new float[] { 4, 4 }, 0));
			g2.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 160));
			for (String name : new String[] { camera.getFovStart(), camera.getFovEnd() })
			{
				utils.circuit.GameTrack.Seg s = track.firstStep(name);
				if (s == null)
					continue;
				float[] xy = utils.circuit.GameTrack.local2Global(s, 0, s.width / 2);
				p.setLocation(xy[0], xy[1]);
				affineTransform.transform(p, p);
				g2.drawLine(cx, cy, (int) Math.round(p.getX()), (int) Math.round(p.getY()));
			}
			g2.setStroke(new BasicStroke(1));
			int[] tx = { cx, cx + 7, cx - 7 }, ty = { cy - 8, cy + 6, cy + 6 };
			g2.setColor(c);
			g2.fillPolygon(tx, ty, 3);
			g2.setColor(Color.black);
			g2.drawPolygon(tx, ty, 3);
			String name = camera.getName() == null ? "" : camera.getName();
			g2.setColor(new Color(255, 255, 255, 190));
			java.awt.FontMetrics metrics = g2.getFontMetrics();
			g2.fillRect(cx + 9, cy - metrics.getAscent() + 2, metrics.stringWidth(name) + 4, metrics.getHeight() - 2);
			g2.setColor(c.darker());
			g2.drawString(name, cx + 11, cy + 2);
		}
		g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, oldAntialias);
		g2.setColor(oldColor);
		g2.setStroke(oldStroke);
		g2.setFont(oldFont);
	}

	private void drawPitBuildings(Graphics g)
	{
		if (editorFrame.getTrackData().getMainTrack() == null)
			return;
		refreshPitOutlines();
		if (pitOutlines == null)
			return;

		Graphics2D g2 = (Graphics2D) g;
		Color oldColor = g2.getColor();
		java.awt.Stroke oldStroke = g2.getStroke();
		java.awt.Font oldFont = g2.getFont();
		Color line = new Color(230, 120, 0);
		Color fill = new Color(230, 120, 0, 50);
		g2.setStroke(new BasicStroke(pitOutlines.noBuilding ? 2 : 1));
		g2.setFont(oldFont.deriveFont(java.awt.Font.PLAIN, 10f));
		java.awt.FontMetrics metrics = g2.getFontMetrics();
		Point2D.Double p = new Point2D.Double();
		int number = 1;
		for (double[] c : pitOutlines.pits)
		{
			int[] x = new int[4], y = new int[4];
			for (int i = 0; i < 4; i++)
			{
				p.setLocation(c[2 * i], c[2 * i + 1]);
				affineTransform.transform(p, p);
				x[i] = (int) Math.round(p.getX());
				y[i] = (int) Math.round(p.getY());
			}
			if (pitOutlines.noBuilding)
			{
				// only the wall, along the pit's front
				g2.setColor(line);
				g2.drawLine(x[0], y[0], x[1], y[1]);
			}
			else
			{
				g2.setColor(fill);
				g2.fillPolygon(x, y, 4);
				g2.setColor(line);
				g2.drawPolygon(x, y, 4);
			}
			// the number in the middle of the building, or just behind the wall
			String text = Integer.toString(number++);
			double front = Math.hypot(x[1] - x[0], y[1] - y[0]);
			if (front >= metrics.stringWidth(text) + 4 && front >= metrics.getAscent() + 2)
			{
				double cx, cy;
				if (pitOutlines.noBuilding)
				{
					double depth = Math.hypot(x[3] - x[0], y[3] - y[0]);
					double k = depth > 0 ? (metrics.getAscent() + 2) / depth : 0;
					cx = (x[0] + x[1]) / 2.0 + k * (x[3] - x[0]);
					cy = (y[0] + y[1]) / 2.0 + k * (y[3] - y[0]);
				}
				else
				{
					cx = (x[0] + x[1] + x[2] + x[3]) / 4.0;
					cy = (y[0] + y[1] + y[2] + y[3]) / 4.0;
				}
				g2.setColor(line.darker());
				g2.drawString(text, (int) Math.round(cx - metrics.stringWidth(text) / 2.0),
					(int) Math.round(cy + metrics.getAscent() / 2.0 - 1));
			}
		}
		g2.setColor(oldColor);
		g2.setStroke(oldStroke);
		g2.setFont(oldFont);
	}

	/** a building of OpenStreetMap's, or a part of one, to draw: its outlines' lines in the track's frame, m */
	public static final class OsmBuilding
	{
		final boolean			part;
		final List<double[][]>	lines;
		/** for each line, whether it's an inner one (a courtyard) */
		final boolean[]			inner;
		/** what it is (building=* or building:part=*), and its name or null */
		final String			kind, name;
		/** its height, m, NaN for unknown; where its walls start, m */
		final double			height, minHeight;
		/** where the height is from: "height", "levels", or null */
		final String			heightFrom;
		/** its footprint, m²: its closed outer lines less its inner ones */
		final double			area;
		/** what OpenStreetMap has on it (Building info), null when that isn't known */
		final utils.geo.Barriers.Building	source;

		/** @param source what OpenStreetMap has on it, for Building info */
		public OsmBuilding(utils.geo.Barriers.Building source, List<double[][]> lines)
		{
			this(source.part, lines, source.inner, source.kind, source.name, source.height, source.minHeight, source.heightFrom, source);
		}

		public OsmBuilding(boolean part, List<double[][]> lines, boolean[] inner, String kind, String name, double height, double minHeight,
			String heightFrom)
		{
			this(part, lines, inner, kind, name, height, minHeight, heightFrom, null);
		}

		private OsmBuilding(boolean part, List<double[][]> lines, boolean[] inner, String kind, String name, double height, double minHeight,
			String heightFrom, utils.geo.Barriers.Building source)
		{
			this.source = source;
			this.part = part;
			this.lines = lines;
			this.inner = inner;
			this.kind = kind;
			this.name = name;
			this.height = height;
			this.minHeight = minHeight;
			this.heightFrom = heightFrom;
			double a = 0;
			for (int l = 0; l < lines.size(); l++)
			{
				double[][] line = lines.get(l);
				double[] first = line[0], last = line[line.length - 1];
				if (line.length < 4 || first[0] != last[0] || first[1] != last[1])
					continue;
				double twice = 0;
				for (int i = 0; i + 1 < line.length; i++)
					twice += line[i][0] * line[i + 1][1] - line[i + 1][0] * line[i][1];
				a += (inner != null && l < inner.length && inner[l] ? -1 : 1) * Math.abs(twice) / 2;
			}
			area = Math.max(0, a);
		}

		/** @return its label: its name or what it is, and its height (L for one from levels, D for its kind's default) */
		String label()
		{
			String what = name != null ? name : "yes".equals(kind) ? (part ? "part" : "building") : kind;
			String high = Double.isNaN(height) ? "?" : String.format(java.util.Locale.US, "%.0f m%s", height, "levels".equals(heightFrom) ? " (L)" : "default".equals(heightFrom) ? " (D)" : "");
			if (minHeight > 0)
				high += String.format(java.util.Locale.US, " from %.0f m", minHeight);
			return what + " " + high;
		}
	}

	/**
	 * What File > Import > Pits from OpenStreetMap found (OsmPitsDialog): the pit
	 * lane and where the pits' entry, start, end and exit are, in the editor's frame.
	 */
	public static final class PitsPreview
	{
		/** the pit lane's points, as OpenStreetMap has it; null for none */
		public double[][]	lane;
		/** the pit lane's outline (closed), as OpenStreetMap has it; null for none */
		public double[][]	outline;
		/** its width, m */
		public double		laneWidth;
		/** the places marked (x, y), and their names */
		public final List<double[]>	marks	= new ArrayList<double[]>();
		public final List<String>	names	= new ArrayList<String>();
	}

	/** the pits OsmPitsDialog shows, null for none */
	private PitsPreview	pitsPreview	= null;

	/** Shows what OsmPitsDialog found on the map, or nothing (null). */
	public void setPitsPreview(PitsPreview preview)
	{
		pitsPreview = preview;
		repaint();
	}

	/** the pit lane's outline filled see-through orange (dashed edge), the lane as a band as wide as it is, and the places marked as dots with their names */
	private void drawPitsPreview(Graphics2D g)
	{
		PitsPreview p = pitsPreview;
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		java.awt.Stroke stroke = g.getStroke();
		Color color = g.getColor();
		Color orange = new Color(0xFF, 0x8C, 0x00);
		if (p.outline != null && p.outline.length > 2)
		{
			java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
			path.moveTo(p.outline[0][0], p.outline[0][1]);
			for (int i = 1; i < p.outline.length; i++)
				path.lineTo(p.outline[i][0], p.outline[i][1]);
			path.closePath();
			java.awt.Shape shape = affineTransform.createTransformedShape(path);
			g.setColor(new Color(orange.getRed(), orange.getGreen(), orange.getBlue(), 60));
			g.fill(shape);
			g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, new float[] { 6f, 4f }, 0f));
			g.setColor(orange);
			g.draw(shape);
		}
		if (p.lane != null && p.lane.length > 1)
		{
			java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
			path.moveTo(p.lane[0][0], p.lane[0][1]);
			for (int i = 1; i < p.lane.length; i++)
				path.lineTo(p.lane[i][0], p.lane[i][1]);
			java.awt.Shape shape = affineTransform.createTransformedShape(path);
			float width = (float) Math.max(2, p.laneWidth * Math.abs(affineTransform.getScaleX()));
			g.setStroke(new BasicStroke(width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
			g.setColor(new Color(orange.getRed(), orange.getGreen(), orange.getBlue(), 70));
			g.draw(shape);
			g.setStroke(new BasicStroke(1.5f));
			g.setColor(orange);
			g.draw(shape);
		}
		java.awt.Font font = g.getFont();
		g.setFont(font.deriveFont(java.awt.Font.BOLD));
		for (int i = 0; i < p.marks.size(); i++)
		{
			java.awt.geom.Point2D at = affineTransform.transform(new java.awt.geom.Point2D.Double(p.marks.get(i)[0], p.marks.get(i)[1]), null);
			int x = (int) Math.round(at.getX()), y = (int) Math.round(at.getY());
			g.setStroke(new BasicStroke(2f));
			g.setColor(orange);
			g.fillOval(x - 6, y - 6, 12, 12);
			g.setColor(Color.BLACK);
			g.drawOval(x - 6, y - 6, 12, 12);
			String name = p.names.get(i);
			// (a dark outline so it reads on any background)
			for (int dx = -1; dx <= 1; dx++)
				for (int dy = -1; dy <= 1; dy++)
					g.drawString(name, x + 10 + dx, y - 8 + dy);
			g.setColor(Color.WHITE);
			g.drawString(name, x + 10, y - 8);
		}
		g.setFont(font);
		g.setColor(color);
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	/** OpenStreetMap's buildings: drawn as brown outlines, filled lightly; null for none */
	private List<OsmBuilding>	osmBuildings	= null;

	/** Shows OpenStreetMap's buildings (the Show OpenStreetMap buildings button), or none (null). */
	public void setOsmBuildings(List<OsmBuilding> buildings)
	{
		osmBuildings = buildings;
		if (buildings == null)
			osmPoles = null;
		repaint();
	}

	/** OpenStreetMap's towers and poles and its power lines, shown with the buildings; null for none */
	private utils.geo.Poles.Found	osmPoles	= null;

	/** @return OpenStreetMap's towers, poles, power lines, boards and gantries shown, within the terrain's border (see Poles.Found.within); null for none */
	private utils.geo.Poles.Found osmPolesInside()
	{
		return osmPoles == null ? null : osmPoles.within(terrainBorder());
	}

	/** Shows OpenStreetMap's towers, poles and power lines with its buildings, or none (null). */
	public void setOsmPoles(utils.geo.Poles.Found poles)
	{
		osmPoles = poles;
		repaint();
	}

	/** the smallest a tower or pole is drawn, pixels across, so it shows when zoomed out */
	private static final double	POLE_SMALLEST	= 5;

	/**
	 * Draws OpenStreetMap's power lines, thin and grey, its advertising boards as thick
	 * orange lines (screens dark), its gantries as thick purple ones, and its towers
	 * and poles as dots their width (at least POLE_SMALLEST), colored by kind:
	 * floodlights yellow, lamps pale yellow, towers brown, masts grey, flagpoles red,
	 * advertising columns orange, pylons and power poles dark grey.
	 */
	private void drawOsmPoles(Graphics2D g)
	{
		// only the ones within the terrain's border, as the buildings
		utils.geo.Poles.Found osmPoles = osmPolesInside();
		java.awt.Stroke stroke = g.getStroke();
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		g.setStroke(new java.awt.BasicStroke(1f));
		g.setColor(new Color(0x5A, 0x5A, 0x6E));
		for (double[][] line : osmPoles.lines)
		{
			java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
			for (int i = 0; i < line.length; i++)
			{
				Point2D.Double p = new Point2D.Double(line[i][0], line[i][1]);
				affineTransform.transform(p, p);
				if (i == 0)
					path.moveTo(p.x, p.y);
				else
					path.lineTo(p.x, p.y);
			}
			g.draw(path);
		}
		double scale = Math.abs(affineTransform.getScaleX());
		for (utils.geo.Poles.Board board : osmPoles.boards)
		{
			g.setStroke(new java.awt.BasicStroke((float) Math.max(3, board.kind.thickness * scale), java.awt.BasicStroke.CAP_BUTT,
				java.awt.BasicStroke.JOIN_ROUND));
			g.setColor(board.kind == utils.geo.Poles.BoardKind.GANTRY ? new Color(0x7A, 0x4A, 0xA8)
				: board.kind == utils.geo.Poles.BoardKind.SCREEN ? new Color(0x30, 0x30, 0x38) : new Color(0xE8, 0x80, 0x20));
			g.draw(boardPath(board));
		}
		g.setStroke(new java.awt.BasicStroke(1f));
		for (utils.geo.Poles.Placed pole : osmPoles.poles)
		{
			Point2D.Double p = new Point2D.Double(pole.x, pole.y);
			affineTransform.transform(p, p);
			double d = Math.max(POLE_SMALLEST, pole.width * scale);
			java.awt.geom.Ellipse2D.Double dot = new java.awt.geom.Ellipse2D.Double(p.x - d / 2, p.y - d / 2, d, d);
			g.setColor(poleColor(pole.kind));
			g.fill(dot);
			g.setColor(Color.DARK_GRAY);
			g.draw(dot);
		}
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	/** @return the 2D view's color for a kind of tower or pole */
	private static Color poleColor(utils.geo.Poles.Kind kind)
	{
		switch (kind)
		{
		case FLOODLIGHT:
			return new Color(0xF0, 0xC0, 0x20);
		case LAMP:
			return new Color(0xF5, 0xE6, 0x96);
		case TOWER:
			return new Color(0x9A, 0x64, 0x3C);
		case COMMUNICATION:
		case MAST:
			return new Color(0xA0, 0xA0, 0xAA);
		case FLAGPOLE:
			return new Color(0xD0, 0x30, 0x30);
		case AD_COLUMN:
			return new Color(0xE8, 0x80, 0x20);
		default:
			return new Color(0x50, 0x50, 0x5A);
		}
	}

	/** @return a board's line in the view */
	private java.awt.geom.Path2D.Double boardPath(utils.geo.Poles.Board board)
	{
		java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
		for (int i = 0; i < board.points.length; i++)
		{
			Point2D.Double p = new Point2D.Double(board.points[i][0], board.points[i][1]);
			affineTransform.transform(p, p);
			if (i == 0)
				path.moveTo(p.x, p.y);
			else
				path.lineTo(p.x, p.y);
		}
		return path;
	}

	/** @return the label of the tower, pole, board or gantry within a few pixels of a point in the view, or null */
	private String osmPoleLabelAt(Point screen)
	{
		utils.geo.Poles.Placed pole = osmPoleAt(screen);
		utils.geo.Poles.Found osmPoles = osmPolesInside();
		if (pole != null || osmPoles == null)
			return pole == null ? null : pole.label();
		double scale = Math.abs(affineTransform.getScaleX());
		for (utils.geo.Poles.Board board : osmPoles.boards)
		{
			java.awt.Shape near = new java.awt.BasicStroke((float) Math.max(3, board.kind.thickness * scale) + 4).createStrokedShape(boardPath(board));
			if (near.contains(screen))
				return board.label();
		}
		return null;
	}

	/** @return the tower or pole within a few pixels of a point in the view, or null */
	public utils.geo.Poles.Placed osmPoleAt(Point screen)
	{
		utils.geo.Poles.Found osmPoles = osmPolesInside();
		if (osmPoles == null)
			return null;
		double scale = Math.abs(affineTransform.getScaleX());
		utils.geo.Poles.Placed best = null;
		double bestDistance = Double.MAX_VALUE;
		for (utils.geo.Poles.Placed pole : osmPoles.poles)
		{
			Point2D.Double p = new Point2D.Double(pole.x, pole.y);
			affineTransform.transform(p, p);
			double d = p.distance(screen.x, screen.y), reach = Math.max(POLE_SMALLEST, pole.width * scale) / 2 + 2;
			if (d <= reach && d < bestDistance)
			{
				best = pole;
				bestDistance = d;
			}
		}
		return best;
	}

	/**
	 * Draws OpenStreetMap's buildings, under the barriers: the whole buildings filled
	 * lightly, with a brown outline, and their parts' outlines thinner and dashed
	 * (a building mapped in parts has both). A multipolygon's lines are filled
	 * together, even-odd, so its courtyards stay open.
	 */
	private void drawOsmBuildings(Graphics2D g)
	{
		java.awt.Stroke stroke = g.getStroke();
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		java.awt.Stroke whole = new java.awt.BasicStroke(1.5f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND);
		java.awt.Stroke part = new java.awt.BasicStroke(1f, java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_ROUND, 10f,
			new float[] { 4f, 3f }, 0f);
		Color fill = new Color(0xC8, 0xA0, 0x78, 90), outline = new Color(0x6E, 0x4A, 0x2A);
		for (OsmBuilding b : osmBuildingsInside())
		{
			java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double(java.awt.geom.Path2D.WIND_EVEN_ODD);
			for (double[][] line : b.lines)
			{
				for (int i = 0; i < line.length; i++)
				{
					Point2D.Double p = new Point2D.Double(line[i][0], line[i][1]);
					affineTransform.transform(p, p);
					if (i == 0)
						path.moveTo(p.x, p.y);
					else
						path.lineTo(p.x, p.y);
				}
				double[] first = line[0], last = line[line.length - 1];
				if (first[0] == last[0] && first[1] == last[1])
					path.closePath();
			}
			if (!b.part)
			{
				g.setColor(fill);
				g.fill(path);
			}
			g.setColor(outline);
			g.setStroke(b.part ? part : whole);
			g.draw(path);
		}
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	/**
	 * @return the buildings' stats, a line each: how many buildings and parts, their
	 *         footprint, where their heights are from, how many are raised off the
	 *         ground, the tallest, and the commonest kinds (for the barrier import)
	 */
	public static List<String> osmBuildingStats(List<OsmBuilding> buildings)
	{
		int whole = 0, parts = 0, byHeight = 0, byLevels = 0, raised = 0;
		double area = 0, partsArea = 0;
		OsmBuilding tallest = null;
		java.util.TreeMap<String, Integer> kinds = new java.util.TreeMap<String, Integer>();
		for (OsmBuilding b : buildings)
		{
			if (b.part)
			{
				parts++;
				partsArea += b.area;
			}
			else
			{
				whole++;
				area += b.area;
				kinds.merge(b.kind, 1, Integer::sum);
			}
			if ("height".equals(b.heightFrom))
				byHeight++;
			else if ("levels".equals(b.heightFrom))
				byLevels++;
			if (b.minHeight > 0)
				raised++;
			if (!Double.isNaN(b.height) && (tallest == null || b.height > tallest.height))
				tallest = b;
		}
		List<String> lines = new ArrayList<String>();
		lines.add(String.format(java.util.Locale.US, "%d building%s, and %d part%s", whole, whole == 1 ? "" : "s", parts, parts == 1 ? "" : "s"));
		lines.add(String.format(java.util.Locale.US, "Footprint: %,.0f m\u00b2 (parts %,.0f m\u00b2)", area, partsArea));
		int byDefault = whole + parts - byHeight - byLevels;
		lines.add(String.format(java.util.Locale.US, "Heights: %d tagged, %d from levels (L, %.1f m each), %d default for their kind (D)", byHeight,
			byLevels, utils.geo.Barriers.LEVEL, byDefault));
		if (raised > 0)
			lines.add(String.format(java.util.Locale.US, "Raised off the ground (min_height): %d", raised));
		if (tallest != null)
			lines.add("Tallest: " + tallest.label());
		if (!kinds.isEmpty())
		{
			StringBuilder kindLine = new StringBuilder("Kinds:");
			int shown = 0;
			for (java.util.Map.Entry<String, Integer> e : kinds.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue())
				.collect(java.util.stream.Collectors.toList()))
			{
				if (shown++ == 8)
				{
					kindLine.append(", ...");
					break;
				}
				kindLine.append(shown == 1 ? " " : ", ").append(e.getKey()).append(' ').append(e.getValue());
			}
			lines.add(kindLine.toString());
		}
		return lines;
	}

	/** @return how many buildings the 2D view shows (0 when it shows none) */
	public int osmBuildingCount()
	{
		return osmBuildings == null ? 0 : osmBuildingsInside().size();
	}

	/**
	 * @return the buildings wholly within the terrain's border, the area trackgen
	 *         builds terrain on (the track's bounds and the border margin around them,
	 *         see objectMapArea): the ones that could stand in the game. All of them
	 *         when the track has no bounds yet.
	 */
	private List<OsmBuilding> osmBuildingsInside()
	{
		return osmBuildingsInside(osmBuildings);
	}

	/**
	 * @return the terrain's border, the area trackgen builds terrain on (see
	 *         objectMapArea), track m; null when the track has no bounds yet
	 */
	public Rectangle2D.Double terrainBorder()
	{
		if (boundingRectangle == null || boundingRectangle.getWidth() <= 0 || boundingRectangle.getHeight() <= 0)
			return null;
		return objectMapArea();
	}

	/** @return those of the buildings wholly within the terrain's border (see osmBuildingsInside()) */
	public List<OsmBuilding> osmBuildingsInside(List<OsmBuilding> buildings)
	{
		if (boundingRectangle == null || boundingRectangle.getWidth() <= 0 || boundingRectangle.getHeight() <= 0)
			return buildings;
		Rectangle2D.Double area = objectMapArea();
		List<OsmBuilding> inside = new ArrayList<OsmBuilding>();
		for (OsmBuilding b : buildings)
		{
			boolean in = true;
			for (double[][] line : b.lines)
			{
				for (double[] point : line)
					if (!area.contains(point[0], point[1]))
					{
						in = false;
						break;
					}
				if (!in)
					break;
			}
			if (in)
				inside.add(b);
		}
		return inside;
	}

	/** OpenStreetMap's trees, in the track's frame: drawn as green circles their crowns' width; null for none */
	private List<utils.geo.Trees.Placed>	osmTrees	= null;

	/** Shows OpenStreetMap's trees (the Show OpenStreetMap trees button), or none (null). */
	public void setOsmTrees(List<utils.geo.Trees.Placed> trees)
	{
		osmTrees = trees;
		if (trees == null)
			osmWoods = null;
		repaint();
	}

	/** OpenStreetMap's woods, in the track's frame: drawn shaded green under the trees, within the terrain border; null for none */
	private List<utils.geo.Trees.Area>	osmWoods	= null;

	/** Shows OpenStreetMap's woods (with its trees: see setOsmTrees, which clears them), or none (null). */
	public void setOsmWoods(List<utils.geo.Trees.Area> woods)
	{
		osmWoods = woods;
		repaint();
	}

	/** Draws the woods: shaded green, within the terrain border, their holes left out. */
	private void drawOsmWoods(Graphics2D g)
	{
		java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double(java.awt.geom.Path2D.WIND_EVEN_ODD);
		for (utils.geo.Trees.Area area : osmWoods)
		{
			for (double[][] ring : area.outer)
				addRing(path, ring);
			for (double[][] ring : area.inner)
				addRing(path, ring);
		}
		java.awt.Shape shape = affineTransform.createTransformedShape(path);
		Rectangle2D.Double border = terrainBorder();
		java.awt.Shape clip = g.getClip();
		if (border != null)
			g.clip(affineTransform.createTransformedShape(border));
		g.setColor(new Color(0x4E, 0x8F, 0x3E, 45));
		g.fill(shape);
		g.setColor(new Color(0x3A, 0x6E, 0x2C, 120));
		g.draw(shape);
		g.setClip(clip);
	}

	private static void addRing(java.awt.geom.Path2D.Double path, double[][] ring)
	{
		for (int i = 0; i < ring.length; i++)
			if (i == 0)
				path.moveTo(ring[i][0], ring[i][1]);
			else
				path.lineTo(ring[i][0], ring[i][1]);
		path.closePath();
	}

	/** @return how many trees the 2D view shows (0 when it shows none) */
	public int osmTreeCount()
	{
		return osmTrees == null ? 0 : osmTreesInside(osmTrees).size();
	}

	/** @return those of the trees standing within the terrain's border (all when the track has no bounds yet) */
	public List<utils.geo.Trees.Placed> osmTreesInside(List<utils.geo.Trees.Placed> trees)
	{
		Rectangle2D.Double area = terrainBorder();
		if (area == null)
			return trees;
		List<utils.geo.Trees.Placed> inside = new ArrayList<utils.geo.Trees.Placed>();
		for (utils.geo.Trees.Placed tree : trees)
			if (area.contains(tree.x, tree.y))
				inside.add(tree);
		return inside;
	}

	/**
	 * Draws OpenStreetMap's trees, under the buildings: each a circle its crown's
	 * width (at least a few pixels), filled lightly, the conifers darker, with a
	 * dot for the trunk.
	 */
	private void drawOsmTrees(Graphics2D g)
	{
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		java.awt.Stroke stroke = g.getStroke();
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		g.setStroke(new java.awt.BasicStroke(1f));
		Color broadFill = new Color(0x5C, 0xA0, 0x48, 90), broadLine = new Color(0x3A, 0x6E, 0x2C);
		Color needleFill = new Color(0x2E, 0x6B, 0x45, 110), needleLine = new Color(0x1C, 0x48, 0x2C);
		double scale = Math.hypot(affineTransform.getScaleX(), affineTransform.getShearY());
		java.awt.Rectangle seen = g.getClipBounds() != null ? g.getClipBounds() : new java.awt.Rectangle(0, 0, getWidth(), getHeight());
		for (utils.geo.Trees.Placed tree : osmTreesInside(osmTrees))
		{
			// a wood's trees only when they're big enough to see one by one (the wood's shaded)
			if (tree.wood != null && tree.crown * scale / 2 < 3)
				continue;
			Point2D.Double p = new Point2D.Double(tree.x, tree.y);
			affineTransform.transform(p, p);
			double r = Math.max(2.5, tree.crown * scale / 2);
			if (p.x + r < seen.x || p.y + r < seen.y || p.x - r > seen.x + seen.width || p.y - r > seen.y + seen.height)
				continue;
			java.awt.geom.Ellipse2D.Double crown = new java.awt.geom.Ellipse2D.Double(p.x - r, p.y - r, 2 * r, 2 * r);
			g.setColor(tree.conifer ? needleFill : broadFill);
			g.fill(crown);
			g.setColor(tree.conifer ? needleLine : broadLine);
			g.draw(crown);
			if (r >= 6)
			{
				double d = Math.max(1.5, tree.trunk * scale / 2);
				g.fill(new java.awt.geom.Ellipse2D.Double(p.x - d, p.y - d, 2 * d, 2 * d));
			}
		}
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	/** OpenStreetMap's barriers, in the track's frame, m: drawn as red lines; null for none */
	private List<double[][]>	osmBarriers	= null;

	/** Shows OpenStreetMap's barriers (the Show OpenStreetMap barriers button), or none (null). */
	public void setOsmBarriers(List<double[][]> barriers)
	{
		osmBarriers = barriers;
		if (barriers == null)
			osmBarrierInfo = null;
		repaint();
	}

	/** what OpenStreetMap has on each barrier shown, in the same order; null when not known */
	private List<utils.geo.Barriers.Barrier>	osmBarrierInfo;

	/** Keeps what OpenStreetMap has on the barriers shown (setOsmBarriers), in their order, for a right-click on one. */
	public void setOsmBarrierInfo(List<utils.geo.Barriers.Barrier> barriers)
	{
		osmBarrierInfo = barriers;
	}

	/** @return the index of the barrier shown nearest (x, y) on the screen, within BARRIER_END_PICK pixels; -1 for none */
	private int osmBarrierAt(int x, int y)
	{
		if (osmBarriers == null)
			return -1;
		int best = -1;
		double bestDistance = BARRIER_END_PICK;
		for (int k = 0; k < osmBarriers.size(); k++)
		{
			double[][] line = osmBarriers.get(k);
			Point2D previous = null;
			for (double[] point : line)
			{
				Point2D s = affineTransform.transform(new Point2D.Double(point[0], point[1]), null);
				if (previous != null)
				{
					double d = java.awt.geom.Line2D.ptSegDist(previous.getX(), previous.getY(), s.getX(), s.getY(), x, y);
					if (d <= bestDistance)
					{
						bestDistance = d;
						best = k;
					}
				}
				previous = s;
			}
		}
		return best;
	}

	/** Shows what's known about one of the barriers shown: OpenStreetMap's way, its tags, and what the track builds it as. */
	private void showBarrierInfo(int index)
	{
		double[][] line = osmBarriers.get(index);
		double length = 0;
		for (int i = 1; i < line.length; i++)
			length += Math.hypot(line[i][0] - line[i - 1][0], line[i][1] - line[i - 1][1]);
		StringBuilder text = new StringBuilder();
		utils.geo.Barriers.Barrier b = osmBarrierInfo != null && index < osmBarrierInfo.size() ? osmBarrierInfo.get(index) : null;
		if (b != null)
		{
			text.append("OpenStreetMap way ").append(b.id).append(": https://www.openstreetmap.org/way/").append(b.id).append("\n\n");
			text.append("Kind: ").append(b.kind).append("\n");
			utils.geo.Barriers.Profile profile = utils.geo.Barriers.profile(b.kind);
			text.append(String.format(java.util.Locale.US, "Built as: %s (surface %s), %s high, %s wide\n", b.style, profile.surface,
				Double.isNaN(b.height) ? meters(profile.height) + " (OpenStreetMap doesn't say: the kind's)" : meters(b.height),
				Double.isNaN(b.width) ? meters(profile.width) + (utils.geo.Barriers.FENCE.equals(b.style) ? " (a fence)" : " (OpenStreetMap doesn't say: the kind's)") : meters(b.width)));
		}
		text.append(String.format(java.util.Locale.US, "Length: %.1f m, %d points\n", length, line.length));
		Segment beside = segmentAcross((line[0][0] + line[line.length - 1][0]) / 2, (line[0][1] + line[line.length - 1][1]) / 2);
		if (beside != null)
			text.append("Beside: ").append(beside.getName()).append(" (its middle)\n");
		if (b != null && !b.tags.isEmpty())
		{
			text.append("\nTags:\n");
			for (java.util.Map.Entry<String, String> tag : b.tags.entrySet())
				text.append("  ").append(tag.getKey()).append(" = ").append(tag.getValue()).append("\n");
		}
		javax.swing.JTextArea area = new javax.swing.JTextArea(text.toString());
		area.setEditable(false);
		area.setCaretPosition(0);
		javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(area);
		scroll.setPreferredSize(new java.awt.Dimension(520, Math.min(420, 60 + 16 * area.getLineCount())));
		JOptionPane.showMessageDialog(editorFrame, scroll, "Barrier", JOptionPane.INFORMATION_MESSAGE);
	}

	private static String meters(double value)
	{
		return Double.isNaN(value) ? "?" : String.format(java.util.Locale.US, "%.2f m", value).replace(".00 m", " m");
	}

	/** Draws OpenStreetMap's barriers as red lines, over the track. */
	private void drawOsmBarriers(Graphics2D g)
	{
		java.awt.Stroke stroke = g.getStroke();
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		g.setStroke(new java.awt.BasicStroke(2f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
		g.setColor(Color.RED);
		for (double[][] line : osmBarriers)
		{
			if (line.length < 2)
				continue;
			java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
			for (int i = 0; i < line.length; i++)
			{
				Point2D.Double p = new Point2D.Double(line[i][0], line[i][1]);
				affineTransform.transform(p, p);
				if (i == 0)
					path.moveTo(p.x, p.y);
				else
					path.lineTo(p.x, p.y);
			}
			g.draw(path);
			// its ends, which a segment can be split at (right-click one)
			for (double[] end : new double[][] { line[0], line[line.length - 1] })
			{
				Point2D.Double p = new Point2D.Double(end[0], end[1]);
				affineTransform.transform(p, p);
				g.drawOval((int) Math.round(p.x) - 3, (int) Math.round(p.y) - 3, 6, 6);
			}
		}
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	/** An invisible barrier drawn with OpenStreetMap's barriers (utils.geo.InvisibleBarriers): its points in the track's frame, m */
	public static final class Invisible
	{
		/** whether it's yours (drawn or changed here), not one the barrier import added */
		public final boolean		yours;
		public final List<double[]>	points;

		public Invisible(boolean yours, List<double[]> points)
		{
			this.yours = yours;
			this.points = points;
		}
	}

	/** the invisible barriers shown with OpenStreetMap's barriers; null for none */
	private List<Invisible>	invisibleLines;
	/** the one being drawn (its points so far), or null; and the one it goes on from (Draw on from here), put back if it's stopped */
	private Invisible		invisibleDrawing, invisibleContinued;
	/** where the mouse is while one's drawn, on the screen */
	private Point			invisibleMouse;
	/** the one whose point is being dragged, its point, and the ends it had (an editor's, made yours when it's moved) */
	private Invisible		invisibleDrag;
	private int				invisibleDragPoint;
	private double[][]		invisibleDragEnds;
	private boolean			invisibleMoved;
	/** whether the last press was the invisible barriers' (its click and release are theirs too) */
	private boolean			invisibleConsumed;

	private static final Color	INVISIBLE_YOURS		= new Color(0x1E, 0x5B, 0xFF);
	private static final Color	INVISIBLE_EDITORS	= new Color(0x00, 0xB4, 0xD8);
	/** how near a point or a line has to be to be picked, pixels */
	private static final int	INVISIBLE_PICK		= 6;

	/** Shows the invisible barriers (with OpenStreetMap's barriers), or none (null). */
	public void setInvisibleBarriers(List<Invisible> lines)
	{
		invisibleLines = lines == null ? null : new ArrayList<Invisible>(lines);
		invisibleDrag = null;
		repaint();
	}

	/**
	 * Starts drawing an invisible barrier: each left click a point (on the end of a
	 * barrier, there; it ends there once it has two points), a right-click,
	 * double-click or Enter ends it, Escape stops.
	 *
	 * @param from its first point, or null for the first click's
	 */
	public void startInvisibleBarrier(double[] from)
	{
		if (osmBarriers == null)
			return;
		if (invisibleLines == null)
			invisibleLines = new ArrayList<Invisible>();
		invisibleDrawing = new Invisible(true, new ArrayList<double[]>());
		if (from != null)
			invisibleDrawing.points.add(from.clone());
		setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.CROSSHAIR_CURSOR));
		javax.swing.InputMap keys = getInputMap(WHEN_IN_FOCUSED_WINDOW);
		keys.put(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "invisibleStop");
		keys.put(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "invisibleEnd");
		getActionMap().put("invisibleStop", new AbstractAction()
		{
			@Override
			public void actionPerformed(ActionEvent e)
			{
				stopInvisibleBarrier(false);
			}
		});
		getActionMap().put("invisibleEnd", new AbstractAction()
		{
			@Override
			public void actionPerformed(ActionEvent e)
			{
				stopInvisibleBarrier(true);
			}
		});
		requestFocusInWindow();
		repaint();
		editorFrame.invisibleBarrierDrawing(true);
	}

	/** @return whether an invisible barrier is being drawn */
	public boolean isDrawingInvisibleBarrier()
	{
		return invisibleDrawing != null;
	}

	/** Ends drawing the invisible barrier as Enter does: kept with two points or more. */
	public void endInvisibleBarrier()
	{
		if (invisibleDrawing != null)
			stopInvisibleBarrier(true);
	}

	/** Ends drawing: kept (with two points or more) or not. */
	private void stopInvisibleBarrier(boolean keep)
	{
		Invisible drawn = invisibleDrawing;
		invisibleDrawing = null;
		invisibleMouse = null;
		setCursor(null);
		javax.swing.InputMap keys = getInputMap(WHEN_IN_FOCUSED_WINDOW);
		keys.remove(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
		keys.remove(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
		Invisible continued = invisibleContinued;
		invisibleContinued = null;
		if (keep && drawn != null && drawn.points.size() >= 2)
		{
			invisibleLines.add(drawn);
			saveInvisible(new ArrayList<double[][]>(), continued != null ? "drawing on from an invisible barrier's end" : "drawing an invisible barrier");
		}
		else if (continued != null)
			invisibleLines.add(continued);
		repaint();
		editorFrame.invisibleBarrierDrawing(false);
	}

	/** keeps the invisible barriers as they are now, the edit (what) on Edit > Undo */
	private void saveInvisible(List<double[][]> removed, String what)
	{
		editorFrame.saveInvisibleBarriers(invisibleLines, removed, what);
	}

	/** @return the place a click at (x, y) on the screen puts a point: a barrier's end or another invisible barrier's point there, else where it is; and whether it's a barrier's end */
	private double[] invisibleSnap(int x, int y, boolean[] onBarrierEnd)
	{
		double[] end = osmBarrierEndAt(x, y);
		if (end != null)
		{
			if (onBarrierEnd != null)
				onBarrierEnd[0] = true;
			return end.clone();
		}
		if (invisibleLines != null)
			for (Invisible line : invisibleLines)
				for (int i = 0; i < line.points.size(); i++)
				{
					if (line == invisibleDrag && i == invisibleDragPoint)
						continue;
					double[] p = line.points.get(i);
					Point2D s = affineTransform.transform(new Point2D.Double(p[0], p[1]), null);
					if (Math.hypot(s.getX() - x, s.getY() - y) <= INVISIBLE_PICK)
						return p.clone();
				}
		Point2D.Double real = new Point2D.Double(x, y);
		inverseAffineTransform.transform(real, real);
		// zoomed in, a barrier's end a little further than the pixels: within INVISIBLE_SNAP on the ground
		double[] near = osmBarrierEndNear(real.x, real.y, INVISIBLE_SNAP);
		if (near != null)
		{
			if (onBarrierEnd != null)
				onBarrierEnd[0] = true;
			return near.clone();
		}
		return new double[] { real.x, real.y };
	}

	/** how near a barrier's end a point snaps to it, whatever the zoom, m */
	private static final double	INVISIBLE_SNAP	= 2;

	/** @return the nearest end of one of OpenStreetMap's barriers (shown) within that many meters of (x, y) in the track's frame, or null */
	private double[] osmBarrierEndNear(double x, double y, double meters)
	{
		if (osmBarriers == null)
			return null;
		double[] best = null;
		double bestDistance = meters;
		for (double[][] line : osmBarriers)
		{
			if (line.length < 2)
				continue;
			for (double[] end : new double[][] { line[0], line[line.length - 1] })
			{
				double d = Math.hypot(end[0] - x, end[1] - y);
				if (d <= bestDistance)
				{
					bestDistance = d;
					best = end;
				}
			}
		}
		return best;
	}

	/** @return the invisible barrier with a point at (x, y) on the screen, and the point's index; null for none */
	private Object[] invisiblePointAt(int x, int y)
	{
		if (invisibleLines == null)
			return null;
		Object[] best = null;
		double bestDistance = INVISIBLE_PICK;
		for (Invisible line : invisibleLines)
			for (int i = 0; i < line.points.size(); i++)
			{
				double[] p = line.points.get(i);
				Point2D s = affineTransform.transform(new Point2D.Double(p[0], p[1]), null);
				double d = Math.hypot(s.getX() - x, s.getY() - y);
				if (d <= bestDistance)
				{
					bestDistance = d;
					best = new Object[] { line, i };
				}
			}
		return best;
	}

	/** @return the invisible barrier with a piece at (x, y) on the screen, and the piece's first point's index; null for none */
	private Object[] invisiblePieceAt(int x, int y)
	{
		if (invisibleLines == null)
			return null;
		Object[] best = null;
		double bestDistance = INVISIBLE_PICK;
		for (Invisible line : invisibleLines)
			for (int i = 0; i + 1 < line.points.size(); i++)
			{
				Point2D a = affineTransform.transform(new Point2D.Double(line.points.get(i)[0], line.points.get(i)[1]), null);
				Point2D b = affineTransform.transform(new Point2D.Double(line.points.get(i + 1)[0], line.points.get(i + 1)[1]), null);
				double d = java.awt.geom.Line2D.ptSegDist(a.getX(), a.getY(), b.getX(), b.getY(), x, y);
				if (d <= bestDistance)
				{
					bestDistance = d;
					best = new Object[] { line, i };
				}
			}
		return best;
	}

	/** @return the ends an editor's invisible barrier has, to remove it when it's changed */
	private static double[][] ends(Invisible line)
	{
		return new double[][] { line.points.get(0).clone(), line.points.get(line.points.size() - 1).clone() };
	}

	/** @return yours in its place: an editor's made yours (the editor's removed), else itself */
	private Invisible makeYours(Invisible line, List<double[][]> removed)
	{
		if (line.yours)
			return line;
		removed.add(ends(line));
		Invisible yours = new Invisible(true, line.points);
		invisibleLines.set(invisibleLines.indexOf(line), yours);
		return yours;
	}

	/**
	 * A press for the invisible barriers: drawing, a point dragged, or (right-click)
	 * a menu for one.
	 *
	 * @return whether it was theirs
	 */
	private boolean invisiblePressed(MouseEvent e)
	{
		if (invisibleDrawing != null)
		{
			requestFocusInWindow();
			if (e.getButton() == MouseEvent.BUTTON1 && e.getClickCount() < 2)
			{
				boolean[] onEnd = { false };
				invisibleDrawing.points.add(invisibleSnap(e.getX(), e.getY(), onEnd));
				// to another barrier's end: joined, done
				if (onEnd[0] && invisibleDrawing.points.size() >= 2)
					stopInvisibleBarrier(true);
				else
					repaint();
			}
			else
				stopInvisibleBarrier(true);
			return true;
		}
		if (osmBarriers == null || invisibleLines == null)
			return false;
		final Object[] point = invisiblePointAt(e.getX(), e.getY());
		if (e.getButton() == MouseEvent.BUTTON1 && point != null)
		{
			invisibleDrag = (Invisible) point[0];
			invisibleDragPoint = (Integer) point[1];
			invisibleDragEnds = ends(invisibleDrag);
			invisibleMoved = false;
			return true;
		}
		if (e.getButton() != MouseEvent.BUTTON3)
			return false;
		final Object[] piece = point != null ? null : invisiblePieceAt(e.getX(), e.getY());
		if (point == null && piece == null)
			return false;
		final Invisible line = (Invisible) (point != null ? point[0] : piece[0]);
		JPopupMenu menu = new JPopupMenu();
		// on a barrier's end too: its items first
		double[] barrierEnd = osmBarrierEndAt(e.getX(), e.getY());
		if (barrierEnd != null)
		{
			barrierEndItems(menu, barrierEnd);
			menu.addSeparator();
		}
		String whose = line.yours ? "your invisible barrier" : "the invisible barrier the barrier import added";
		if (point != null)
		{
			final int i = (Integer) point[1];
			if (line.points.size() > 2)
			{
				JMenuItem drop = new JMenuItem("Delete this point");
				drop.addActionListener(a -> {
					List<double[][]> removed = new ArrayList<double[][]>();
					Invisible yours = makeYours(line, removed);
					yours.points.remove(i);
					saveInvisible(removed, "deleting an invisible barrier's point");
					repaint();
				});
				menu.add(drop);
			}
			if (i == 0 || i == line.points.size() - 1)
			{
				JMenuItem on = new JMenuItem("Draw on from here");
				on.setToolTipText("More points after this end");
				on.addActionListener(a -> {
					List<double[][]> removed = new ArrayList<double[][]>();
					Invisible yours = makeYours(line, removed);
					if (!removed.isEmpty())
						saveInvisible(removed, "making the editor's invisible barrier yours");
					invisibleLines.remove(yours);
					startInvisibleBarrier(null);
					List<double[]> points = new ArrayList<double[]>(yours.points);
					if (i == 0)
						java.util.Collections.reverse(points);
					invisibleDrawing.points.addAll(points);
					invisibleContinued = yours;
				});
				menu.add(on);
			}
		}
		else
		{
			final int i = (Integer) piece[1];
			JMenuItem add = new JMenuItem("Add a point here");
			add.addActionListener(a -> {
				List<double[][]> removed = new ArrayList<double[][]>();
				Invisible yours = makeYours(line, removed);
				Point2D.Double real = new Point2D.Double(e.getX(), e.getY());
				inverseAffineTransform.transform(real, real);
				yours.points.add(i + 1, new double[] { real.x, real.y });
				saveInvisible(removed, "adding a point to an invisible barrier");
				repaint();
			});
			menu.add(add);
		}
		JMenuItem delete = new JMenuItem("Delete " + whose);
		delete.setToolTipText(line.yours ? "Gone" : "The barrier import doesn't add it again (it's kept as removed)");
		delete.addActionListener(a -> {
			List<double[][]> removed = new ArrayList<double[][]>();
			if (!line.yours)
				removed.add(ends(line));
			invisibleLines.remove(line);
			saveInvisible(removed, "deleting an invisible barrier");
			repaint();
		});
		menu.add(delete);
		menu.show(this, e.getX(), e.getY());
		return true;
	}

	/** A point of an invisible barrier dragged (snapping to barriers' ends and the others' points). */
	private void invisibleDragged(MouseEvent e)
	{
		invisibleDrag.points.set(invisibleDragPoint, invisibleSnap(e.getX(), e.getY(), null));
		invisibleMoved = true;
		repaint();
	}

	/** The drag ends: kept, an editor's made yours. */
	private void invisibleReleased()
	{
		Invisible line = invisibleDrag;
		invisibleDrag = null;
		if (!invisibleMoved)
			return;
		List<double[][]> removed = new ArrayList<double[][]>();
		if (!line.yours)
		{
			removed.add(invisibleDragEnds);
			invisibleLines.set(invisibleLines.indexOf(line), new Invisible(true, line.points));
		}
		saveInvisible(removed, "moving an invisible barrier's point");
		repaint();
	}

	/** Draws the invisible barriers: yours solid, the editor's dashed; and the one being drawn, to the mouse. */
	private void drawInvisibleBarriers(Graphics2D g)
	{
		java.awt.Stroke stroke = g.getStroke();
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		List<Invisible> all = new ArrayList<Invisible>(invisibleLines == null ? new ArrayList<Invisible>() : invisibleLines);
		if (invisibleDrawing != null)
			all.add(invisibleDrawing);
		for (Invisible line : all)
		{
			g.setColor(line.yours ? INVISIBLE_YOURS : INVISIBLE_EDITORS);
			g.setStroke(line.yours ? new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
				: new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10, new float[] { 6, 4 }, 0));
			java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
			for (int i = 0; i < line.points.size(); i++)
			{
				Point2D.Double p = new Point2D.Double(line.points.get(i)[0], line.points.get(i)[1]);
				affineTransform.transform(p, p);
				if (i == 0)
					path.moveTo(p.x, p.y);
				else
					path.lineTo(p.x, p.y);
			}
			if (line == invisibleDrawing && invisibleMouse != null && !line.points.isEmpty())
				path.lineTo(invisibleMouse.x, invisibleMouse.y);
			g.draw(path);
			g.setStroke(new BasicStroke(1.5f));
			for (double[] point : line.points)
			{
				Point2D.Double p = new Point2D.Double(point[0], point[1]);
				affineTransform.transform(p, p);
				if (line.yours)
					g.fillRect((int) Math.round(p.x) - 3, (int) Math.round(p.y) - 3, 6, 6);
				else
					g.drawOval((int) Math.round(p.x) - 3, (int) Math.round(p.y) - 3, 6, 6);
			}
		}
		if (invisibleDrawing != null)
		{
			// what to do, at the view's top right (the top left has the cursor's
			// coordinates and the name of what's under it)
			String[] hint = { "Drawing an invisible barrier: click its points (on a barrier's end it snaps, and ends there once it has two).",
				"Right-click, double-click, Enter or its button again ends it; Escape stops." };
			java.awt.FontMetrics fm = g.getFontMetrics();
			int w = 0;
			for (String h : hint)
				w = Math.max(w, fm.stringWidth(h));
			Rectangle view = getVisibleRect();
			int x = Math.max(view.x + 8, view.x + view.width - (w + 12) - 8), y = view.y + 8;
			g.setColor(new Color(255, 255, 255, 220));
			g.fillRoundRect(x, y, w + 12, hint.length * fm.getHeight() + 8, 6, 6);
			g.setColor(INVISIBLE_YOURS);
			for (int i = 0; i < hint.length; i++)
				g.drawString(hint[i], x + 6, y + 4 + fm.getAscent() + i * fm.getHeight());
		}
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	/** @return the end of one of OpenStreetMap's barriers (shown) at (x, y) on the screen, or null */
	private double[] osmBarrierEndAt(int x, int y)
	{
		if (osmBarriers == null)
			return null;
		double[] best = null;
		double bestDistance = BARRIER_END_PICK;
		for (double[][] line : osmBarriers)
		{
			if (line.length < 2)
				continue;
			for (double[] end : new double[][] { line[0], line[line.length - 1] })
			{
				Point2D s = affineTransform.transform(new Point2D.Double(end[0], end[1]), null);
				double d = Math.hypot(s.getX() - x, s.getY() - y);
				if (d <= bestDistance)
				{
					bestDistance = d;
					best = end;
				}
			}
		}
		return best;
	}

	/**
	 * @return the segment whose lines across the track, where it starts and ends,
	 *         the place is between (carried on out), the nearest of them; or null
	 */
	private Segment segmentAcross(double x, double y)
	{
		Segment best = null;
		double bestDistance = Double.MAX_VALUE;
		for (Segment segment : editorFrame.getTrackData().getSegments())
		{
			double[] start = segment.stepLine(false, 0), end = segment.stepLine(false, segment.nbSteps);
			if (start == null || end == null)
				continue;
			// the track's way across a line on the left is its out turned a quarter clockwise
			double afterStart = (x - start[0]) * start[3] - (y - start[1]) * start[2];
			double beforeEnd = (x - end[0]) * end[3] - (y - end[1]) * end[2];
			if (afterStart < 0 || beforeEnd > 0)
				continue;
			double d = Math.hypot(x - segment.startTrackCenter.x, y - segment.startTrackCenter.y);
			if (d < bestDistance)
			{
				bestDistance = d;
				best = segment;
			}
		}
		return best;
	}

	/** Splits the segment a barrier's end is beside, exactly level with it. */
	private void splitAtBarrierEnd(double[] end)
	{
		Segment segment = segmentAcross(end[0], end[1]);
		if (segment == null)
		{
			JOptionPane.showMessageDialog(editorFrame, "No segment is level with this barrier end.", "Split segment", JOptionPane.INFORMATION_MESSAGE);
			return;
		}
		String error = new SegmentSplitter(editorFrame).split(segment, new Point2D.Double(end[0], end[1]), true);
		if (error != null)
		{
			redrawCircuit();
			JOptionPane.showMessageDialog(editorFrame, error, "Split segment", JOptionPane.INFORMATION_MESSAGE);
			return;
		}
		editorFrame.documentIsModified = true;
		redrawCircuit();
		invalidate();
		repaint();
	}

	/**
	 * A right-click on the end of one of OpenStreetMap's barriers (shown): a menu to
	 * split the segment beside it level with it.
	 *
	 * @return whether the press was on one
	 */
	private boolean barrierEndPressed(MouseEvent e)
	{
		final double[] end = osmBarrierEndAt(e.getX(), e.getY());
		final int barrier = osmBarrierAt(e.getX(), e.getY());
		final int runoff = editorFrame.getShowOsmRunoffs() ? osmRunoffAt(e.getX(), e.getY()) : -1;
		final int kerb = editorFrame.getShowOsmKerbs() ? osmKerbAt(e.getX(), e.getY()) : -1;
		final OsmBuilding building = osmBuildingAt(e.getX(), e.getY());
		final int surface = editorFrame.getShowOsmSurfaces() ? osmSurfaceAt(e.getX(), e.getY()) : -1;
		final int pitLane = editorFrame.getShowOsmPitLanes() ? osmPitLaneAt(e.getX(), e.getY()) : -1;
		if (end == null && barrier < 0 && runoff < 0 && kerb < 0 && building == null && surface < 0 && pitLane < 0)
			return false;
		JPopupMenu menu = new JPopupMenu();
		if (end != null)
			barrierEndItems(menu, end);
		if (barrier >= 0)
		{
			JMenuItem info = new JMenuItem("Barrier info");
			info.setToolTipText("What OpenStreetMap has on this barrier, and what the track builds it as");
			info.addActionListener(a -> showBarrierInfo(barrier));
			menu.add(info);
		}
		if (runoff >= 0)
		{
			JMenuItem info = new JMenuItem("Run-off info");
			info.setToolTipText("What OpenStreetMap has on this run-off");
			info.addActionListener(a -> showRunoffInfo(runoff));
			menu.add(info);
		}
		if (kerb >= 0)
		{
			JMenuItem info = new JMenuItem("Kerb info");
			info.setToolTipText("What OpenStreetMap has on this kerb, and the curb it makes");
			info.addActionListener(a -> showKerbInfo(kerb));
			menu.add(info);
		}
		if (building != null)
		{
			JMenuItem info = new JMenuItem(building.part ? "Building part info" : "Building info");
			info.setToolTipText("What OpenStreetMap has on this building: its tags, height, roof and footprint");
			info.addActionListener(a -> showBuildingInfo(building));
			menu.add(info);
		}
		if (pitLane >= 0)
		{
			JMenuItem info = new JMenuItem("Pit lane info");
			info.setToolTipText("What OpenStreetMap has on this pit lane, and the track's pits");
			info.addActionListener(a -> showPitLaneInfo(pitLane));
			menu.add(info);
		}
		if (surface >= 0)
		{
			JMenuItem info = new JMenuItem("Surface info");
			info.setToolTipText("What OpenStreetMap has on this area, and the surface it gives the sides on it");
			info.addActionListener(a -> showSurfaceInfo(surface));
			menu.add(info);
		}
		menu.show(this, e.getX(), e.getY());
		return true;
	}

	/** Adds a barrier end's items to a menu: split the segment beside it level with it, draw an invisible barrier from it. */
	private void barrierEndItems(JPopupMenu menu, final double[] end)
	{
		Segment beside = segmentAcross(end[0], end[1]);
		if (beside != null)
		{
			JMenuItem split = new JMenuItem("Split " + beside.getName() + " level with this barrier end");
			split.setToolTipText("The segment ends where the track is level with the barrier's end (not on a step: its corners move to its new steps)");
			split.addActionListener(a -> splitAtBarrierEnd(end));
			menu.add(split);
		}
		JMenuItem invisible = new JMenuItem("Draw an invisible barrier from here");
		invisible.setToolTipText("Click its points; on another barrier's end it ends there. The barrier import matches the sides to it.");
		invisible.addActionListener(a -> startInvisibleBarrier(end));
		menu.add(invisible);
	}

	/** the track's center line, dashed, over the segments */
	private void drawCenterLine(Graphics2D g)
	{
		java.awt.Stroke stroke = g.getStroke();
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10, new float[] { 8, 5 }, 0));
		g.setColor(new Color(0xFF, 0x4D, 0xD2));
		java.awt.geom.Path2D.Double line = new java.awt.geom.Path2D.Double();
		for (Segment segment : editorFrame.getTrackData().getSegments())
		{
			java.awt.geom.Path2D.Double path = segment.centerLine();
			if (path != null)
				line.append(path, true);
		}
		g.draw(affineTransform.createTransformedShape(line));
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	/** the colors segments' roads are filled with, one after the other: see-through, so the background shows */
	private static final Color[]	SEGMENT_COLORS	= { new Color(0xE6, 0x39, 0x46, 110), new Color(0x2A, 0x9D, 0x8F, 110),
		new Color(0xF4, 0xA2, 0x61, 110), new Color(0x45, 0x7B, 0xE0, 110), new Color(0x9B, 0x5D, 0xE5, 110), new Color(0x8A, 0xC9, 0x26, 110) };

	/**
	 * Fills each segment, its road, borders and sides, with the next color:
	 * neighbors never match
	 */
	private void fillSegments(Graphics g, int parts)
	{
		Color color = g.getColor();
		int k = 0;
		for (Segment segment : editorFrame.getTrackData().getSegments())
		{
			g.setColor(SEGMENT_COLORS[k++ % SEGMENT_COLORS.length]);
			segment.fill(g, affineTransform, parts);
		}
		g.setColor(color);
	}

	/** OpenStreetMap's marshal posts (x, y in the editor's frame) and their labels, and the file, its time and the georeference they're for */
	private double[][]		marshalPosts;
	private String[]		marshalLabels;
	private String			marshalKey;

	/** @return how many marshal posts Import features' download has (0 for none, or no download) */
	public int marshalPostCount()
	{
		double[][] posts = marshalPosts();
		return posts == null ? 0 : posts.length;
	}

	/** @return OpenStreetMap's marshal posts, from Import features' download, loaded again when the file or the georeference changes; null for none */
	private double[][] marshalPosts()
	{
		utils.circuit.Georeference geo = editorFrame.getTrackData() == null ? null : editorFrame.getTrackData().getGeoreference();
		java.io.File json = utils.SourceFolder.file(utils.Properties.getInstance().getPath(), gui.OsmFeaturesDialog.SAVED);
		String key = json == null || geo == null ? null
			: json.getAbsolutePath() + "|" + json.lastModified() + "|" + geo.getLatitude() + "|" + geo.getLongitude() + "|" + geo.getHeading();
		if (key == null)
			return null;
		if (!key.equals(marshalKey))
		{
			marshalKey = key;
			marshalPosts = null;
			marshalLabels = null;
			try
			{
				if (json.isFile())
				{
					List<utils.geo.Barriers.MarshalPost> posts = utils.geo.Barriers
						.parseMarshalPosts(new String(java.nio.file.Files.readAllBytes(json.toPath()), java.nio.charset.StandardCharsets.UTF_8));
					utils.geo.Imagery.Frame frame = new utils.geo.Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
					marshalPosts = new double[posts.size()][];
					marshalLabels = new String[posts.size()];
					for (int i = 0; i < posts.size(); i++)
					{
						marshalPosts[i] = frame.xy(posts.get(i).lat, posts.get(i).lon);
						marshalLabels[i] = posts.get(i).label;
					}
				}
			}
			catch (java.io.IOException e)
			{
				marshalPosts = null;
			}
		}
		return marshalPosts;
	}

	/** OpenStreetMap's marshal posts: an orange diamond each, with its number or name */
	private void drawMarshalPosts(Graphics2D g)
	{
		double[][] posts = marshalPosts();
		if (posts == null)
			return;
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		java.awt.Stroke stroke = g.getStroke();
		g.setStroke(new BasicStroke(1.2f));
		java.awt.Rectangle clip = g.getClipBounds();
		for (int i = 0; i < posts.length; i++)
		{
			Point2D q = affineTransform.transform(new Point2D.Double(posts[i][0], posts[i][1]), null);
			if (clip != null && !clip.intersects(q.getX() - 60, q.getY() - 20, 120, 40))
				continue;
			int x = (int) Math.round(q.getX()), y = (int) Math.round(q.getY()), r = 6;
			int[] xs = { x, x + r, x, x - r }, ys = { y - r, y, y + r, y };
			g.setColor(new Color(0xF2, 0x8C, 0x28));
			g.fillPolygon(xs, ys, 4);
			g.setColor(new Color(0x5A, 0x2E, 0x00));
			g.drawPolygon(xs, ys, 4);
			if (marshalLabels[i] != null)
				g.drawString(marshalLabels[i], x + r + 3, y + 4);
		}
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	/** OpenStreetMap's kerbs (each its points, x, y in the editor's frame), whether each is an outline, and the file, its time and the georeference they're for */
	private double[][][]	osmKerbs;
	private boolean[]		osmKerbAreas;
	private String			osmKerbsKey;
	/** what OpenStreetMap has on each kerb, in osmKerbs' order; null for none */
	private List<utils.geo.Barriers.Kerb>	osmKerbInfo;

	/** @return how many kerbs Import features' download has (0 for none, or no download) */
	public int osmKerbCount()
	{
		double[][][] kerbs = osmKerbs();
		return kerbs == null ? 0 : kerbs.length;
	}

	/** @return OpenStreetMap's kerbs, from Import features' download, loaded again when the file or the georeference changes; null for none */
	private double[][][] osmKerbs()
	{
		utils.circuit.Georeference geo = editorFrame.getTrackData() == null ? null : editorFrame.getTrackData().getGeoreference();
		java.io.File json = utils.SourceFolder.file(utils.Properties.getInstance().getPath(), gui.OsmFeaturesDialog.SAVED);
		String key = json == null || geo == null ? null
			: json.getAbsolutePath() + "|" + json.lastModified() + "|" + geo.getLatitude() + "|" + geo.getLongitude() + "|" + geo.getHeading();
		if (key == null)
			return null;
		if (!key.equals(osmKerbsKey))
		{
			osmKerbsKey = key;
			osmKerbs = null;
			osmKerbAreas = null;
			osmKerbInfo = null;
			try
			{
				if (json.isFile())
				{
					List<utils.geo.Barriers.Kerb> kerbs = utils.geo.Barriers
						.parseKerbs(new String(java.nio.file.Files.readAllBytes(json.toPath()), java.nio.charset.StandardCharsets.UTF_8));
					utils.geo.Imagery.Frame frame = new utils.geo.Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
					osmKerbs = new double[kerbs.size()][][];
					osmKerbAreas = new boolean[kerbs.size()];
					osmKerbInfo = kerbs;
					for (int i = 0; i < kerbs.size(); i++)
					{
						utils.geo.Barriers.Kerb k = kerbs.get(i);
						osmKerbs[i] = new double[k.lat.length][];
						for (int j = 0; j < k.lat.length; j++)
							osmKerbs[i][j] = frame.xy(k.lat[j], k.lon[j]);
						osmKerbAreas[i] = k.area;
					}
				}
			}
			catch (java.io.IOException e)
			{
				osmKerbs = null;
			}
		}
		return osmKerbs;
	}

	/** the light blue a kerb's outline is filled with, see-through */
	private static final Color	KERB_FILL	= new Color(0x66, 0xB8, 0xF0, 150);

	/**
	 * OpenStreetMap's kerbs: each one's outline (or line, when it's mapped as one) in
	 * blue, an outline filled in light blue, those that give the road a curb (Import
	 * features' curbs): the one nearest the road's edge, not one beyond it
	 */
	private void drawOsmKerbs(Graphics2D g)
	{
		double[][][] kerbs = osmKerbs();
		if (kerbs == null)
			return;
		boolean[] used = osmKerbsUsed(kerbs);
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		java.awt.Stroke stroke = g.getStroke();
		g.setStroke(new BasicStroke(1.5f));
		Color outline = new Color(0x00, 0x7A, 0xCC);
		for (int i = 0; i < kerbs.length; i++)
		{
			if (!used[i])
				continue;
			java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
			for (int j = 0; j < kerbs[i].length; j++)
			{
				Point2D q = affineTransform.transform(new Point2D.Double(kerbs[i][j][0], kerbs[i][j][1]), null);
				if (j == 0)
					path.moveTo(q.getX(), q.getY());
				else
					path.lineTo(q.getX(), q.getY());
			}
			if (osmKerbAreas[i])
			{
				path.closePath();
				g.setColor(KERB_FILL);
				g.fill(path);
			}
			g.setColor(outline);
			g.draw(path);
		}
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	/** the road's edges as OpenStreetMap gives them, and the file, its time and the georeference they're for */
	private double[][][]	roadEdges;
	private String			roadEdgesKey;

	/** @return the road's edges as OpenStreetMap gives them (RoadEdges), loaded again when the file or the georeference changes; null for none */
	private double[][][] roadEdges()
	{
		utils.circuit.Georeference geo = editorFrame.getTrackData().getGeoreference();
		java.io.File csv = utils.SourceFolder.file(utils.Properties.getInstance().getPath(), gui.OsmImportDialog.HEIGHTS_SAVED);
		String key = csv == null || geo == null ? null
			: csv.getAbsolutePath() + "|" + csv.lastModified() + "|" + geo.getLatitude() + "|" + geo.getLongitude() + "|" + geo.getHeading();
		if (key == null)
			return null;
		if (!key.equals(roadEdgesKey))
		{
			roadEdgesKey = key;
			try
			{
				roadEdges = utils.geo.RoadEdges.load(csv, geo);
			}
			catch (java.io.IOException e)
			{
				roadEdges = null;
			}
		}
		return roadEdges;
	}





	/** OpenStreetMap's runoffs (each its points, x, y in the editor's frame), whether each is an outline, and the file, its time and the georeference they're for */
	private double[][][]	osmRunoffs;
	private boolean[]		osmRunoffAreas;
	/** each run-off's painted color, OpenStreetMap's surface:colour; null where it has none */
	private Color[]			osmRunoffColors;
	private String			osmRunoffsKey;
	/** what OpenStreetMap has on each run-off, in osmRunoffs' order; null for none */
	private List<utils.geo.Barriers.Runoff>	osmRunoffInfo;

	/** @return how many runoffs Import features' download has (0 for none, or no download) */
	public int osmRunoffCount()
	{
		double[][][] runoffs = osmRunoffs();
		return runoffs == null ? 0 : runoffs.length;
	}

	/** @return OpenStreetMap's runoffs, from Import features' download, loaded again when the file or the georeference changes; null for none */
	private double[][][] osmRunoffs()
	{
		utils.circuit.Georeference geo = editorFrame.getTrackData() == null ? null : editorFrame.getTrackData().getGeoreference();
		java.io.File json = utils.SourceFolder.file(utils.Properties.getInstance().getPath(), gui.OsmFeaturesDialog.SAVED);
		String key = json == null || geo == null ? null
			: json.getAbsolutePath() + "|" + json.lastModified() + "|" + geo.getLatitude() + "|" + geo.getLongitude() + "|" + geo.getHeading();
		if (key == null)
			return null;
		if (!key.equals(osmRunoffsKey))
		{
			osmRunoffsKey = key;
			osmRunoffs = null;
			osmRunoffAreas = null;
			osmRunoffColors = null;
			osmRunoffInfo = null;
			try
			{
				if (json.isFile())
				{
					List<utils.geo.Barriers.Runoff> runoffs = utils.geo.Barriers
						.parseRunoffs(new String(java.nio.file.Files.readAllBytes(json.toPath()), java.nio.charset.StandardCharsets.UTF_8));
					utils.geo.Imagery.Frame frame = new utils.geo.Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
					osmRunoffs = new double[runoffs.size()][][];
					osmRunoffAreas = new boolean[runoffs.size()];
					osmRunoffColors = new Color[runoffs.size()];
					osmRunoffInfo = runoffs;
					for (int i = 0; i < runoffs.size(); i++)
					{
						utils.geo.Barriers.Runoff k = runoffs.get(i);
						osmRunoffs[i] = new double[k.lat.length][];
						for (int j = 0; j < k.lat.length; j++)
							osmRunoffs[i][j] = frame.xy(k.lat[j], k.lon[j]);
						osmRunoffAreas[i] = k.area;
						osmRunoffColors[i] = utils.geo.Barriers.colour(k.colour);
					}
				}
			}
			catch (java.io.IOException e)
			{
				osmRunoffs = null;
			}
		}
		return osmRunoffs;
	}

	/**
	 * OpenStreetMap's runoffs: each one's outline (or line, when it's mapped as one),
	 * only those that touch the road or a curb (their outline comes within
	 * RUNOFF_REACH of them, or they overlap them)
	 */
	/** how near the road or a curb a run-off's outline must come to be shown, m */
	public static final double	RUNOFF_REACH	= 1.0;

	/** which run-offs touch the road or a curb, and the run-offs and segments' points that was found for */
	private boolean[]			osmRunoffsTouching;
	private List<Object>		osmRunoffsTouchingKey;

	/**
	 * @return which run-offs touch the road or a curb (their outline comes within
	 *         RUNOFF_REACH of them, or they overlap them), found again when the
	 *         run-offs change or the segments' points are worked out again
	 */
	private boolean[] osmRunoffsTouching(double[][][] runoffs)
	{
		List<Object> key = new ArrayList<Object>();
		key.add(runoffs);
		for (Segment segment : editorFrame.getTrackData().getSegments())
			key.add(segment.getPoints());
		boolean same = osmRunoffsTouchingKey != null && key.size() == osmRunoffsTouchingKey.size();
		for (int i = 0; same && i < key.size(); i++)
			same = key.get(i) == osmRunoffsTouchingKey.get(i);
		if (!same)
		{
			osmRunoffsTouchingKey = key;
			utils.circuit.RoadTouch road = new utils.circuit.RoadTouch(editorFrame.getTrackData());
			osmRunoffsTouching = new boolean[runoffs.length];
			for (int i = 0; i < runoffs.length; i++)
				osmRunoffsTouching[i] = road.touches(runoffs[i], RUNOFF_REACH);
		}
		return osmRunoffsTouching;
	}

	/**
	 * @return the index of the run-off shown (one touching the road or a curb) at (x, y)
	 *         on the screen: the one whose outline is nearest, within BARRIER_END_PICK
	 *         pixels, else the smallest area it's inside; -1 for none
	 */
	private int osmRunoffAt(int x, int y)
	{
		double[][][] runoffs = osmRunoffs();
		if (runoffs == null)
			return -1;
		return osmShapeAt(runoffs, osmRunoffAreas, osmRunoffsTouching(runoffs), x, y);
	}

	/** @return the index of the kerb shown (one that gives the road a curb) at (x, y) on the screen, as osmRunoffAt; -1 for none */
	private int osmKerbAt(int x, int y)
	{
		double[][][] kerbs = osmKerbs();
		if (kerbs == null)
			return -1;
		return osmShapeAt(kerbs, osmKerbAreas, osmKerbsUsed(kerbs), x, y);
	}

	/** @return which kerbs give the road a curb (as drawOsmKerbs shows them) */
	private boolean[] osmKerbsUsed(double[][][] kerbs)
	{
		List<utils.circuit.RoadSurface.Kerb> near = new ArrayList<utils.circuit.RoadSurface.Kerb>();
		for (int i = 0; i < kerbs.length; i++)
			near.add(new utils.circuit.RoadSurface.Kerb(kerbs[i], osmKerbAreas[i], Double.NaN));
		return utils.circuit.RoadSurface.usedKerbs(editorFrame, near);
	}

	/**
	 * @return the index of the shape shown (used) at (x, y) on the screen: the one whose
	 *         outline is nearest, within BARRIER_END_PICK pixels, else the smallest area
	 *         it's inside; -1 for none
	 */
	private int osmShapeAt(double[][][] runoffs, boolean[] areas, boolean[] used, int x, int y)
	{
		int nearest = -1, inside = -1;
		double bestDistance = BARRIER_END_PICK, smallest = Double.MAX_VALUE;
		for (int i = 0; i < runoffs.length; i++)
		{
			if (!used[i] || runoffs[i].length < 2)
				continue;
			java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
			Point2D previous = null;
			for (int j = 0; j < runoffs[i].length; j++)
			{
				Point2D q = affineTransform.transform(new Point2D.Double(runoffs[i][j][0], runoffs[i][j][1]), null);
				if (previous == null)
					path.moveTo(q.getX(), q.getY());
				else
				{
					path.lineTo(q.getX(), q.getY());
					double d = java.awt.geom.Line2D.ptSegDist(previous.getX(), previous.getY(), q.getX(), q.getY(), x, y);
					if (d <= bestDistance)
					{
						bestDistance = d;
						nearest = i;
					}
				}
				previous = q;
			}
			if (areas[i])
			{
				path.closePath();
				if (path.contains(x, y))
				{
					double area = Math.abs(polygonArea(runoffs[i]));
					if (area < smallest)
					{
						smallest = area;
						inside = i;
					}
				}
			}
		}
		return nearest >= 0 ? nearest : inside;
	}

	/** @return the polygon's area (signed), square m */
	private static double polygonArea(double[][] points)
	{
		double sum = 0;
		for (int i = 0, j = points.length - 1; i < points.length; j = i++)
			sum += points[j][0] * points[i][1] - points[i][0] * points[j][1];
		return sum / 2;
	}

	/** Shows what OpenStreetMap has on one of the kerbs shown, and what the track makes of it. */
	private void showKerbInfo(int index)
	{
		double[][] points = osmKerbs[index];
		boolean area = osmKerbAreas[index];
		utils.geo.Barriers.Kerb k = osmKerbInfo != null && index < osmKerbInfo.size() ? osmKerbInfo.get(index) : null;
		double length = 0;
		for (int i = 1; i < points.length; i++)
			length += Math.hypot(points[i][0] - points[i - 1][0], points[i][1] - points[i - 1][1]);
		StringBuilder text = new StringBuilder();
		if (k != null)
		{
			text.append("OpenStreetMap way ").append(k.id).append(": https://www.openstreetmap.org/way/").append(k.id).append("\n\n");
			text.append("Width tag: ").append(Double.isNaN(k.width) ? "none" : meters(k.width)).append("\n");
		}
		if (area)
			text.append(String.format(java.util.Locale.US, "An area: %.1f m\u00b2, outline %.1f m, %d points\n", Math.abs(polygonArea(points)), length, points.length));
		else
			text.append(String.format(java.util.Locale.US, "A line along the road's edge (not closed): %.1f m, %d points\n", length, points.length));
		double cx = 0, cy = 0;
		for (double[] p : points)
		{
			cx += p[0];
			cy += p[1];
		}
		Segment beside = segmentAcross(cx / points.length, cy / points.length);
		if (beside != null)
			text.append("Beside: ").append(beside.getName()).append(" (its middle)\n");
		text.append(String.format(java.util.Locale.US, "Shown as it gives the road a curb: the kerb nearest the road's edge there (one beyond another doesn't).\n"
			+ "Import features makes it a curb border (a curb inside the plan border where a narrow run-off is beyond it): as wide as the kerb\n"
			+ "(%s, a line's %s when it has no width tag), at most %s, %s high, surface %s or %s.\n",
			area ? "measured across its outline" : "its width tag", meters(utils.circuit.RoadSurface.KERB_LINE_WIDTH), meters(utils.circuit.RoadSurface.MAX_KERB),
			meters(utils.circuit.SegmentSide.DEFAULT_BORDER_CURB_HEIGHT), utils.circuit.SegmentSide.DEFAULT_BORDER_CURB_RIGHT_SURFACE,
			utils.circuit.SegmentSide.DEFAULT_BORDER_CURB_LEFT_SURFACE));
		if (k != null && !k.tags.isEmpty())
		{
			text.append("\nTags:\n");
			for (java.util.Map.Entry<String, String> tag : k.tags.entrySet())
				text.append("  ").append(tag.getKey()).append(" = ").append(tag.getValue()).append("\n");
		}
		javax.swing.JTextArea info = new javax.swing.JTextArea(text.toString());
		info.setEditable(false);
		info.setCaretPosition(0);
		javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(info);
		scroll.setPreferredSize(new java.awt.Dimension(680, Math.min(420, 60 + 16 * info.getLineCount())));
		JOptionPane.showMessageDialog(editorFrame, scroll, "Kerb", JOptionPane.INFORMATION_MESSAGE);
	}

	/**
	 * @return the building shown (see osmBuildingsInside) at (x, y) on the screen: the
	 *         one whose outline is nearest, within BARRIER_END_PICK pixels, else the
	 *         smallest it's inside (a part before its building); null for none
	 */
	private OsmBuilding osmBuildingAt(int x, int y)
	{
		if (osmBuildings == null)
			return null;
		OsmBuilding nearest = null, inside = null;
		double bestDistance = BARRIER_END_PICK, smallest = Double.MAX_VALUE;
		for (OsmBuilding b : osmBuildingsInside())
		{
			java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double(java.awt.geom.Path2D.WIND_EVEN_ODD);
			for (double[][] line : b.lines)
			{
				Point2D previous = null;
				for (double[] p : line)
				{
					Point2D q = affineTransform.transform(new Point2D.Double(p[0], p[1]), null);
					if (previous == null)
						path.moveTo(q.getX(), q.getY());
					else
					{
						path.lineTo(q.getX(), q.getY());
						double d = java.awt.geom.Line2D.ptSegDist(previous.getX(), previous.getY(), q.getX(), q.getY(), x, y);
						// (the smaller of two on one line: a part's outline along its building's)
						if (d < bestDistance || d == bestDistance && nearest != null && b.area < nearest.area)
						{
							bestDistance = d;
							nearest = b;
						}
					}
					previous = q;
				}
				path.closePath();
			}
			if (path.contains(x, y) && b.area < smallest)
			{
				smallest = b.area;
				inside = b;
			}
		}
		return nearest != null ? nearest : inside;
	}

	/** Shows what OpenStreetMap has on one of the buildings shown. */
	private void showBuildingInfo(OsmBuilding shown)
	{
		utils.geo.Barriers.Building b = shown.source;
		StringBuilder text = new StringBuilder();
		java.util.Locale us = java.util.Locale.US;
		if (b != null)
			text.append("OpenStreetMap ").append(b.type).append(" ").append(b.id).append(": https://www.openstreetmap.org/").append(b.type).append("/")
				.append(b.id).append("\n\n");
		text.append(shown.part ? "A part of a building: building:part=" : "A building: building=").append(shown.kind).append("\n");
		if (shown.name != null)
		{
			String english = b == null ? null : b.ownTags.get("name:en");
			text.append("Name: ").append(shown.name).append(english != null && !english.equals(shown.name) ? " (in English: " + english + ")" : "").append("\n");
		}
		if (b != null && b.building != null)
			text.append("Part of: ").append(b.building.type).append(" ").append(b.building.id)
				.append(b.building.name != null ? " (" + b.building.name + ")" : "").append("\n");
		if (b != null && !b.parts.isEmpty())
			text.append(String.format(us, "Parts: %d%s\n", b.parts.size(), b.replacedByParts
				? " (they cover its outline, so in 3D only they're built: its outline is only its footprint)" : ""));
		// its height, and where that's from
		if (!Double.isNaN(shown.height))
		{
			String from = "height".equals(shown.heightFrom) ? "its height tag" : "levels".equals(shown.heightFrom) ? "its levels"
				: "its kind's default levels (OpenStreetMap doesn't say)";
			text.append(String.format(us, "Height: %.1f m to the top of its roof, from %s\n", shown.height, from));
		}
		if (b != null && !Double.isNaN(b.wallHeight))
			text.append(String.format(us, "Walls: from %.1f m to %.1f m above the ground (where its roof starts)\n", shown.minHeight, b.wallHeight));
		else if (shown.minHeight > 0)
			text.append(String.format(us, "Walls from: %.1f m above the ground\n", shown.minHeight));
		if (b != null)
		{
			if (!Double.isNaN(b.levels))
				text.append(String.format(us, "Levels: %s\n", number(b.levels)));
			StringBuilder roof = new StringBuilder();
			if (b.roofShape != null)
				roof.append(b.roofShape);
			if (!Double.isNaN(b.roofHeight))
				roof.append(roof.length() > 0 ? ", " : "").append(String.format(us, "%.1f m high", b.roofHeight));
			if (!Double.isNaN(b.roofLevels))
				roof.append(roof.length() > 0 ? ", " : "").append(number(b.roofLevels)).append(" levels");
			if (!Double.isNaN(b.roofAngle))
				roof.append(roof.length() > 0 ? ", " : "").append(String.format(us, "%.0f\u00b0 slope", b.roofAngle));
			if (!Double.isNaN(b.roofDirection))
				roof.append(roof.length() > 0 ? ", " : "").append(String.format(us, "falling to %.0f\u00b0", b.roofDirection));
			if (b.roofOrientation != null)
				roof.append(roof.length() > 0 ? ", " : "").append("ridge ").append(b.roofOrientation);
			if (roof.length() > 0)
				text.append("Roof: ").append(roof).append("\n");
			if (b.colour != null || b.material != null)
				text.append("Walls' look: ").append(b.colour != null ? b.colour : "").append(b.colour != null && b.material != null ? ", " : "")
					.append(b.material != null ? b.material : "").append("\n");
			if (b.roofColour != null || b.roofMaterial != null)
				text.append("Roof's look: ").append(b.roofColour != null ? b.roofColour : "").append(b.roofColour != null && b.roofMaterial != null ? ", " : "")
					.append(b.roofMaterial != null ? b.roofMaterial : "").append("\n");
		}
		// its footprint
		int inner = 0;
		for (int i = 0; shown.inner != null && i < shown.inner.length; i++)
			if (shown.inner[i])
				inner++;
		text.append(String.format(us, "Footprint: %.0f m\u00b2, %d outline%s%s\n", shown.area, shown.lines.size(), shown.lines.size() == 1 ? "" : "s",
			inner == 0 ? "" : String.format(us, " (%d inner: courtyards)", inner)));
		double cx = 0, cy = 0;
		int n = 0;
		for (double[] p : shown.lines.get(0))
		{
			cx += p[0];
			cy += p[1];
			n++;
		}
		Segment beside = n == 0 ? null : segmentAcross(cx / n, cy / n);
		if (beside != null)
			text.append("Beside: ").append(beside.getName()).append(" (its middle)\n");
		if (b == null)
			text.append("\nIts OpenStreetMap id and tags aren't known here: show the buildings again (File > Import > Features from OpenStreetMap).\n");
		else
		{
			if (!b.ownTags.isEmpty())
			{
				text.append("\nTags:\n");
				for (java.util.Map.Entry<String, String> tag : new java.util.TreeMap<String, String>(b.ownTags).entrySet())
					text.append("  ").append(tag.getKey()).append(" = ").append(tag.getValue()).append("\n");
			}
			// a part's look taken from its building, where it has none of its own
			java.util.Map<String, String> taken = new java.util.TreeMap<String, String>();
			for (java.util.Map.Entry<String, String> tag : b.tags.entrySet())
				if (!b.ownTags.containsKey(tag.getKey()))
					taken.put(tag.getKey(), tag.getValue());
			if (!taken.isEmpty())
			{
				text.append("\nFrom its building (it has none of its own):\n");
				for (java.util.Map.Entry<String, String> tag : taken.entrySet())
					text.append("  ").append(tag.getKey()).append(" = ").append(tag.getValue()).append("\n");
			}
		}
		javax.swing.JTextArea info = new javax.swing.JTextArea(text.toString());
		info.setEditable(false);
		info.setCaretPosition(0);
		javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(info);
		scroll.setPreferredSize(new java.awt.Dimension(640, Math.min(460, 60 + 16 * info.getLineCount())));
		JOptionPane.showMessageDialog(editorFrame, scroll, shown.part ? "Building part" : "Building", JOptionPane.INFORMATION_MESSAGE);
	}

	/**
	 * @return the index of OpenStreetMap's surface area shown at (x, y) on the
	 *         screen: the smallest it's inside (a gravel trap in a field of grass);
	 *         -1 for none
	 */
	private int osmSurfaceAt(int x, int y)
	{
		java.awt.geom.Path2D.Double[] areas = osmSurfaces();
		if (areas == null)
			return -1;
		Point2D at;
		try
		{
			at = affineTransform.inverseTransform(new Point2D.Double(x, y), null);
		}
		catch (java.awt.geom.NoninvertibleTransformException e)
		{
			return -1;
		}
		int found = -1;
		double smallest = Double.MAX_VALUE;
		for (int i = 0; i < areas.length; i++)
		{
			java.awt.geom.Rectangle2D b = areas[i].getBounds2D();
			if (b.contains(at) && areas[i].contains(at) && b.getWidth() * b.getHeight() < smallest)
			{
				smallest = b.getWidth() * b.getHeight();
				found = i;
			}
		}
		return found;
	}

	/**
	 * @return the index of OpenStreetMap's pit lane shown at (x, y) on the screen:
	 *         a line within BARRIER_END_PICK pixels (the nearest), else the smallest
	 *         outline it's inside; -1 for none
	 */
	private int osmPitLaneAt(int x, int y)
	{
		java.awt.geom.Path2D.Double[] lanes = osmPitLanes();
		if (lanes == null)
			return -1;
		int line = -1, area = -1;
		double nearest = Double.MAX_VALUE, smallest = Double.MAX_VALUE;
		java.awt.geom.Rectangle2D pick = new java.awt.geom.Rectangle2D.Double(x - BARRIER_END_PICK, y - BARRIER_END_PICK, 2 * BARRIER_END_PICK,
			2 * BARRIER_END_PICK);
		for (int i = 0; i < lanes.length; i++)
		{
			if (lanes[i] == null)
				continue;
			java.awt.Shape shape = affineTransform.createTransformedShape(lanes[i]);
			if (osmPitLaneAreas[i])
			{
				java.awt.geom.Rectangle2D b = shape.getBounds2D();
				if (shape.contains(x, y) && b.getWidth() * b.getHeight() < smallest)
				{
					smallest = b.getWidth() * b.getHeight();
					area = i;
				}
				continue;
			}
			if (!shape.getBounds2D().intersects(pick))
				continue;
			// the nearest of its pieces
			double[] c = new double[6], last = null;
			for (java.awt.geom.PathIterator it = shape.getPathIterator(null, 0.5); !it.isDone(); it.next())
			{
				int kind = it.currentSegment(c);
				if (kind == java.awt.geom.PathIterator.SEG_LINETO && last != null)
				{
					double d = java.awt.geom.Line2D.ptSegDist(last[0], last[1], c[0], c[1], x, y);
					if (d <= BARRIER_END_PICK && d < nearest)
					{
						nearest = d;
						line = i;
					}
				}
				last = new double[] { c[0], c[1] };
			}
		}
		return line >= 0 ? line : area;
	}

	/** Shows what OpenStreetMap has on one of its surface areas, and what the track makes of it. */
	private void showSurfaceInfo(int index)
	{
		java.awt.geom.Path2D.Double path = osmSurfaces[index];
		utils.geo.Barriers.SurfaceArea a = osmSurfaceInfo == null ? null : osmSurfaceInfo[index];
		java.util.Locale us = java.util.Locale.US;
		StringBuilder text = new StringBuilder();
		if (a != null)
		{
			String kind = a.relation ? "relation" : "way";
			text.append("OpenStreetMap ").append(kind).append(" ").append(a.id).append(": https://www.openstreetmap.org/").append(kind).append("/").append(a.id)
				.append("\n\n");
			String tag = a.tags.get("surface");
			text.append("Surface tag: ").append(tag == null ? "none" : tag).append("\n");
			text.append("Surface used: ").append(osmSurfaceNames[index]).append(" (from ").append(surfaceFrom(a.tags)).append(")\n");
			if (a.tags.get("name") != null)
				text.append("Name: ").append(a.tags.get("name")).append("\n");
		}
		else
			text.append("Surface used: ").append(osmSurfaceNames[index]).append("\n");
		double[] measure = measure(path);
		text.append(String.format(us, "An area: %.0f m\u00b2, outline %.1f m, %d points%s\n", measure[0], measure[1], (int) measure[2],
			measure[3] > 1 ? ", " + (int) measure[3] + " rings" : ""));
		java.awt.geom.Rectangle2D b = path.getBounds2D();
		Segment beside = segmentAcross(b.getCenterX(), b.getCenterY());
		if (beside != null)
			text.append("Beside: ").append(beside.getName()).append(" (its middle)\n");
		// the sides on it: those whose middle is inside
		List<String> on = new ArrayList<String>();
		if (editorFrame.getTrackData() != null)
			for (Segment segment : editorFrame.getTrackData().getSegments())
				for (boolean right : new boolean[] { false, true })
				{
					utils.circuit.Point3D[] q = segment.getPoints();
					if (q == null || segment.nbSteps <= 0 || q.length % segment.nbSteps != 0)
						continue;
					int stride = q.length / segment.nbSteps, middle = (segment.nbSteps / 2) * stride;
					int inner = right ? 23 : 11, outer = right ? 20 : 8;
					if (middle + Math.max(inner, outer) >= q.length || q[middle + inner] == null || q[middle + outer] == null)
						continue;
					double mx = (q[middle + inner].x + q[middle + outer].x) / 2, my = (q[middle + inner].y + q[middle + outer].y) / 2;
					if (path.contains(mx, my))
						on.add(segment.getName() + (right ? " right" : " left"));
				}
		if (!on.isEmpty())
			text.append("Sides on it (their middles): ").append(on.size() <= 12 ? String.join(", ", on)
				: String.join(", ", on.subList(0, 12)) + " and " + (on.size() - 12) + " more").append("\n");
		text.append("Import features gives each side the surface of the ground most of it is on (the smallest area at each place);\n"
			+ "with CSR's experimental preference on, the surfaces across it: the innermost is the side's own, the others strips out to its edge.\n");
		if (a != null && !a.tags.isEmpty())
		{
			text.append("\nTags:\n");
			for (java.util.Map.Entry<String, String> t : a.tags.entrySet())
				text.append("  ").append(t.getKey()).append(" = ").append(t.getValue()).append("\n");
		}
		infoDialog(text, "Surface");
	}

	/** @return what an area's surface comes from: its surface tag, else what it is */
	private static String surfaceFrom(java.util.Map<String, String> tags)
	{
		if (tags.get("surface") != null)
			return "its surface tag";
		for (String key : new String[] { "landuse", "natural", "landcover", "area:highway" })
			if (tags.get(key) != null)
				return key + "=" + tags.get(key);
		return "its tags";
	}

	/** Shows what OpenStreetMap has on one of its pit lanes, and the track's pits. */
	private void showPitLaneInfo(int index)
	{
		java.awt.geom.Path2D.Double path = osmPitLanes[index];
		boolean area = osmPitLaneAreas[index];
		utils.geo.Barriers.PitLane lane = osmPitLaneInfo != null && index < osmPitLaneInfo.size() ? osmPitLaneInfo.get(index) : null;
		java.util.Locale us = java.util.Locale.US;
		StringBuilder text = new StringBuilder();
		if (lane != null)
		{
			String kind = lane.relation ? "relation" : "way";
			text.append("OpenStreetMap ").append(kind).append(" ").append(lane.id).append(": https://www.openstreetmap.org/").append(kind).append("/")
				.append(lane.id).append("\n\n");
			String raceway = lane.tags.get("raceway"), motorsport = lane.tags.get("motorsport");
			if (raceway != null && !lane.road)
				text.append("Kind: a pit lane (raceway=").append(raceway).append(")\n");
			else if (motorsport != null && !lane.road)
				text.append("Kind: a pit lane (motorsport=").append(motorsport).append(")\n");
			else if (area)
				text.append("Kind: a raceway area (area:highway=raceway) round the pit road, taken to be its outline\n");
			else
				text.append("Kind: a raceway way named as a pit road (highway=raceway, not tagged as a pit lane)\n");
			if (lane.name != null)
				text.append("Name: ").append(lane.name).append("\n");
			for (String key : new String[] { "width", "oneway", "surface", "maxspeed", "lanes" })
				if (lane.tags.get(key) != null)
					text.append(Character.toUpperCase(key.charAt(0))).append(key.substring(1)).append(": ").append(lane.tags.get(key)).append("\n");
		}
		double[] measure = measure(path);
		if (area)
			text.append(String.format(us, "An area: %.0f m\u00b2, outline %.1f m, %d points\n", measure[0], measure[1], (int) measure[2]));
		else
			text.append(String.format(us, "A line: %.1f m, %d points\n", measure[1], (int) measure[2]));
		// the segments beside its ends (a line), or its middle (an area)
		double[] first = null, last = null, c = new double[6];
		for (java.awt.geom.PathIterator it = path.getPathIterator(null); !it.isDone(); it.next())
		{
			int kind = it.currentSegment(c);
			if (kind == java.awt.geom.PathIterator.SEG_MOVETO || kind == java.awt.geom.PathIterator.SEG_LINETO)
			{
				if (first == null)
					first = new double[] { c[0], c[1] };
				last = new double[] { c[0], c[1] };
			}
		}
		if (!area && first != null)
		{
			Segment from = segmentAcross(first[0], first[1]), to = segmentAcross(last[0], last[1]);
			if (from != null && to != null)
				text.append("From beside ").append(from.getName()).append(" to beside ").append(to.getName()).append(" (its first and last points)\n");
		}
		else
		{
			java.awt.geom.Rectangle2D b = path.getBounds2D();
			Segment beside = segmentAcross(b.getCenterX(), b.getCenterY());
			if (beside != null)
				text.append("Beside: ").append(beside.getName()).append(" (its middle)\n");
		}
		// the track's pits, as they're set
		utils.circuit.Pits pits = editorFrame.getPits();
		if (pits != null && pits.getSide() != null)
		{
			text.append("\nThe track's pits: on the ").append(pits.getSide()).append(" side");
			if (pits.getEntry() != null)
				text.append(", entry ").append(pits.getEntry());
			if (pits.getStart() != null)
				text.append(", first pit ").append(pits.getStart());
			if (pits.getEnd() != null)
				text.append(", last pit ").append(pits.getEnd());
			if (pits.getExit() != null)
				text.append(", exit ").append(pits.getExit());
			text.append("\n");
			if (!Double.isNaN(pits.getWidth()) || !Double.isNaN(pits.getLength()) || pits.getMaxPits() > 0)
				text.append(String.format(us, "  pits %s wide, %s long%s\n", Double.isNaN(pits.getWidth()) ? "?" : meters(pits.getWidth()),
					Double.isNaN(pits.getLength()) ? "?" : meters(pits.getLength()), pits.getMaxPits() > 0 ? ", " + pits.getMaxPits() + " of them" : ""));
		}
		else
			text.append("\nThe track has no pits yet: the pits import from OpenStreetMap lays them out along this lane.\n");
		if (lane != null && !lane.tags.isEmpty())
		{
			text.append("\nTags:\n");
			for (java.util.Map.Entry<String, String> t : lane.tags.entrySet())
				text.append("  ").append(t.getKey()).append(" = ").append(t.getValue()).append("\n");
		}
		infoDialog(text, "Pit lane");
	}

	/**
	 * @return a path's area (its closed rings added up), its length, how many
	 *         points, and how many rings or lines
	 */
	private static double[] measure(java.awt.geom.Path2D.Double path)
	{
		double area = 0, length = 0, points = 0, rings = 0, ringArea = 0;
		double[] c = new double[6], start = null, last = null;
		for (java.awt.geom.PathIterator it = path.getPathIterator(null); !it.isDone(); it.next())
		{
			int kind = it.currentSegment(c);
			if (kind == java.awt.geom.PathIterator.SEG_MOVETO)
			{
				area += Math.abs(ringArea);
				ringArea = 0;
				start = new double[] { c[0], c[1] };
				last = start;
				points++;
				rings++;
			}
			else if (kind == java.awt.geom.PathIterator.SEG_LINETO && last != null)
			{
				length += Math.hypot(c[0] - last[0], c[1] - last[1]);
				ringArea += (last[0] * c[1] - c[0] * last[1]) / 2;
				last = new double[] { c[0], c[1] };
				points++;
			}
			else if (kind == java.awt.geom.PathIterator.SEG_CLOSE && last != null && start != null)
			{
				length += Math.hypot(start[0] - last[0], start[1] - last[1]);
				ringArea += (last[0] * start[1] - start[0] * last[1]) / 2;
				last = start;
			}
		}
		area += Math.abs(ringArea);
		return new double[] { area, length, points, rings };
	}

	/** shows the text in a scrolling information box */
	private void infoDialog(StringBuilder text, String title)
	{
		javax.swing.JTextArea info = new javax.swing.JTextArea(text.toString());
		info.setEditable(false);
		info.setCaretPosition(0);
		javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(info);
		scroll.setPreferredSize(new java.awt.Dimension(660, Math.min(460, 60 + 16 * info.getLineCount())));
		JOptionPane.showMessageDialog(editorFrame, scroll, title, JOptionPane.INFORMATION_MESSAGE);
	}

	/** Shows what OpenStreetMap has on one of the run-offs shown, and what the track makes of it. */
	private void showRunoffInfo(int index)
	{
		double[][] points = osmRunoffs[index];
		boolean area = osmRunoffAreas[index];
		utils.geo.Barriers.Runoff r = osmRunoffInfo != null && index < osmRunoffInfo.size() ? osmRunoffInfo.get(index) : null;
		double length = 0;
		for (int i = 1; i < points.length; i++)
			length += Math.hypot(points[i][0] - points[i - 1][0], points[i][1] - points[i - 1][1]);
		StringBuilder text = new StringBuilder();
		if (r != null)
		{
			String kind = r.relation ? "relation" : "way";
			text.append("OpenStreetMap ").append(kind).append(" ").append(r.id).append(": https://www.openstreetmap.org/").append(kind).append("/").append(r.id)
				.append(r.relation ? " (this outline is one of its member ways)" : "").append("\n\n");
			text.append("Surface tag: ").append(r.surfaceTag == null ? "none" : r.surfaceTag).append("\n");
			text.append("Surface used: ").append(r.surface).append(r.isLikeTrack() ? " (taken to be the track's: as a border it's paved, the road's surface)" : "").append("\n");
			if (r.colour != null)
				text.append("Painted: ").append(r.colour).append("\n");
		}
		if (area)
			text.append(String.format(java.util.Locale.US, "An area: %.0f m\u00b2, outline %.1f m, %d points\n", Math.abs(polygonArea(points)), length, points.length));
		else
			text.append(String.format(java.util.Locale.US, "A line (not closed): %.1f m, %d points\n", length, points.length));
		double cx = 0, cy = 0;
		for (double[] p : points)
		{
			cx += p[0];
			cy += p[1];
		}
		Segment beside = segmentAcross(cx / points.length, cy / points.length);
		if (beside != null)
			text.append("Beside: ").append(beside.getName()).append(" (its middle)\n");
		text.append(String.format(java.util.Locale.US, "Shown as it comes within %s of the road or a curb. Import features makes a narrow one along the road a plan border\n"
			+ "(starting within %s of the road's edge, no wider than %s, for at least %s of road); others only end segments.\n",
			meters(RUNOFF_REACH), meters(utils.circuit.RoadSurface.RUNOFF_TOUCH), meters(utils.circuit.RoadSurface.NARROW_RUNOFF),
			meters(utils.circuit.RoadSurface.LONG_RUNOFF)));
		if (r != null && !r.tags.isEmpty())
		{
			text.append("\nTags:\n");
			for (java.util.Map.Entry<String, String> tag : r.tags.entrySet())
				text.append("  ").append(tag.getKey()).append(" = ").append(tag.getValue()).append("\n");
		}
		javax.swing.JTextArea info = new javax.swing.JTextArea(text.toString());
		info.setEditable(false);
		info.setCaretPosition(0);
		javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(info);
		scroll.setPreferredSize(new java.awt.Dimension(620, Math.min(420, 60 + 16 * info.getLineCount())));
		JOptionPane.showMessageDialog(editorFrame, scroll, "Run-off", JOptionPane.INFORMATION_MESSAGE);
	}

	private void drawOsmRunoffs(Graphics2D g)
	{
		double[][][] runoffs = osmRunoffs();
		if (runoffs == null)
			return;
		boolean[] used = osmRunoffsTouching(runoffs);
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		java.awt.Stroke stroke = g.getStroke();
		g.setStroke(new BasicStroke(1.5f));
		Color plain = new Color(0x00, 0xCC, 0x70);
		for (int i = 0; i < runoffs.length; i++)
		{
			if (!used[i])
				continue;
			java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
			for (int j = 0; j < runoffs[i].length; j++)
			{
				Point2D q = affineTransform.transform(new Point2D.Double(runoffs[i][j][0], runoffs[i][j][1]), null);
				if (j == 0)
					path.moveTo(q.getX(), q.getY());
				else
					path.lineTo(q.getX(), q.getY());
			}
			if (osmRunoffAreas[i])
				path.closePath();
			// in its painted color, filled see-through, where OpenStreetMap has one
			Color painted = osmRunoffColors[i];
			if (painted != null && osmRunoffAreas[i])
			{
				g.setColor(new Color(painted.getRed(), painted.getGreen(), painted.getBlue(), 110));
				g.fill(path);
				g.setColor(painted.darker());
			}
			else
				g.setColor(painted != null ? painted : plain);
			g.draw(path);
		}
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}





	/**
	 * OpenStreetMap's areas of ground with a surface (each its outline, its rings
	 * joined up, x, y in the editor's frame), their surfaces, and the file, its
	 * time and the georeference they're for
	 */
	private java.awt.geom.Path2D.Double[]	osmSurfaces;
	private String[]						osmSurfaceNames;
	/** what OpenStreetMap has on each, in the same order */
	private utils.geo.Barriers.SurfaceArea[]	osmSurfaceInfo;
	private String							osmSurfacesKey;

	/** @return how many areas with a surface Import features' download has (0 for none, or no download) */
	public int osmSurfaceCount()
	{
		java.awt.geom.Path2D.Double[] areas = osmSurfaces();
		return areas == null ? 0 : areas.length;
	}

	/**
	 * @return OpenStreetMap's areas with a surface, from Import features' download,
	 *         the largest first, loaded again when the file or the georeference
	 *         changes; null for none
	 */
	private java.awt.geom.Path2D.Double[] osmSurfaces()
	{
		utils.circuit.Georeference geo = editorFrame.getTrackData() == null ? null : editorFrame.getTrackData().getGeoreference();
		java.io.File json = utils.SourceFolder.file(utils.Properties.getInstance().getPath(), gui.OsmFeaturesDialog.SAVED);
		String key = json == null || geo == null ? null
			: json.getAbsolutePath() + "|" + json.lastModified() + "|" + geo.getLatitude() + "|" + geo.getLongitude() + "|" + geo.getHeading();
		if (key == null)
			return null;
		if (!key.equals(osmSurfacesKey))
		{
			osmSurfacesKey = key;
			osmSurfaces = null;
			osmSurfaceNames = null;
			osmSurfaceInfo = null;
			try
			{
				if (json.isFile())
				{
					List<utils.geo.Barriers.SurfaceArea> areas = utils.geo.Barriers
						.parseSurfaces(new String(java.nio.file.Files.readAllBytes(json.toPath()), java.nio.charset.StandardCharsets.UTF_8));
					utils.geo.Imagery.Frame frame = new utils.geo.Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
					List<Object[]> shapes = new ArrayList<Object[]>();
					for (utils.geo.Barriers.SurfaceArea a : areas)
					{
						List<List<double[]>> pieces = new ArrayList<List<double[]>>();
						for (int w = 0; w < a.lat.size(); w++)
						{
							List<double[]> piece = new ArrayList<double[]>();
							for (int j = 0; j < a.lat.get(w).length; j++)
								piece.add(frame.xy(a.lat.get(w)[j], a.lon.get(w)[j]));
							if (piece.size() >= 2)
								pieces.add(piece);
						}
						java.awt.geom.Path2D.Double path = rings(pieces);
						java.awt.geom.Rectangle2D b = path.getBounds2D();
						if (b.isEmpty())
							continue;
						shapes.add(new Object[] { path, a.surface, b.getWidth() * b.getHeight(), a });
					}
					// the largest first: a gravel trap is drawn over the field of grass it's in
					shapes.sort((p, q) -> Double.compare((Double) q[2], (Double) p[2]));
					osmSurfaces = new java.awt.geom.Path2D.Double[shapes.size()];
					osmSurfaceNames = new String[shapes.size()];
					osmSurfaceInfo = new utils.geo.Barriers.SurfaceArea[shapes.size()];
					for (int i = 0; i < shapes.size(); i++)
					{
						osmSurfaces[i] = (java.awt.geom.Path2D.Double) shapes.get(i)[0];
						osmSurfaceNames[i] = (String) shapes.get(i)[1];
						osmSurfaceInfo[i] = (utils.geo.Barriers.SurfaceArea) shapes.get(i)[3];
					}
				}
			}
			catch (java.io.IOException e)
			{
				osmSurfaces = null;
			}
		}
		return osmSurfaces;
	}

	/**
	 * @return an area's ways joined end to end into closed rings (a multipolygon's
	 *         members come in pieces), the holes left by the even-odd rule
	 */
	/**
	 * @return the lanes without the outlines found for a pit road (Barriers.parsePitLanes:
	 *         a raceway area round the road, the pit lane's surface not tagged as such)
	 *         that hold more of the track's center line than of the pit roads: the
	 *         track's surface, or the venue's, with the pit lane inside it (Salzburgring:
	 *         2 km of track to 0.3 km of pit road; Suzuka: the whole lap), not the pit
	 *         lane's, which holds the track only where they meet (Circuit of the
	 *         Americas: none)
	 */
	static List<utils.geo.Barriers.PitLane> withoutTrackOutlines(List<utils.geo.Barriers.PitLane> lanes, utils.geo.Imagery.Frame frame,
		Iterable<Segment> segments)
	{
		// the pit roads' lines, and the track's center line: a point every 2 m
		List<double[]> roads = new ArrayList<double[]>();
		for (utils.geo.Barriers.PitLane lane : lanes)
			if (lane.road && !lane.area)
				for (int w = 0; w < lane.lat.size(); w++)
				{
					double[] last = null;
					for (int j = 0; j < lane.lat.get(w).length; j++)
					{
						double[] p = frame.xy(lane.lat.get(w)[j], lane.lon.get(w)[j]);
						if (last != null)
							every2m(last, p, roads);
						last = p;
					}
				}
		if (roads.isEmpty())
			return lanes;
		List<double[]> centre = new ArrayList<double[]>();
		for (Segment segment : segments)
		{
			java.awt.geom.Path2D.Double path = segment.centerLine();
			if (path == null)
				continue;
			double[] c = new double[6], last = null;
			for (java.awt.geom.PathIterator it = path.getPathIterator(null, 0.5); !it.isDone(); it.next())
			{
				int type = it.currentSegment(c);
				double[] p = { c[0], c[1] };
				if (type == java.awt.geom.PathIterator.SEG_LINETO && last != null)
					every2m(last, p, centre);
				last = p;
			}
		}
		List<utils.geo.Barriers.PitLane> kept = new ArrayList<utils.geo.Barriers.PitLane>();
		for (utils.geo.Barriers.PitLane lane : lanes)
		{
			if (lane.road && lane.area)
			{
				List<List<double[]>> pieces = new ArrayList<List<double[]>>();
				for (int w = 0; w < lane.lat.size(); w++)
				{
					List<double[]> piece = new ArrayList<double[]>();
					for (int j = 0; j < lane.lat.get(w).length; j++)
						piece.add(frame.xy(lane.lat.get(w)[j], lane.lon.get(w)[j]));
					pieces.add(piece);
				}
				java.awt.geom.Path2D.Double shape = rings(pieces);
				int track = 0, road = 0;
				for (double[] q : centre)
					if (shape.contains(q[0], q[1]))
						track++;
				for (double[] q : roads)
					if (shape.contains(q[0], q[1]))
						road++;
				if (track > road)
					continue;
			}
			kept.add(lane);
		}
		return kept;
	}

	/** adds the points every 2 m (at most) from a to b, not a itself */
	private static void every2m(double[] a, double[] b, List<double[]> points)
	{
		int steps = Math.max(1, (int) Math.ceil(Math.hypot(b[0] - a[0], b[1] - a[1]) / 2));
		for (int s = 1; s <= steps; s++)
			points.add(new double[] { a[0] + (b[0] - a[0]) * s / steps, a[1] + (b[1] - a[1]) * s / steps });
	}

	private static java.awt.geom.Path2D.Double rings(List<List<double[]>> pieces)
	{
		java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double(java.awt.geom.Path2D.WIND_EVEN_ODD);
		List<List<double[]>> left = new ArrayList<List<double[]>>(pieces);
		while (!left.isEmpty())
		{
			List<double[]> ring = new ArrayList<double[]>(left.remove(0));
			// joined on at either end, turned round when it meets the wrong way, until it closes
			boolean grew = true;
			while (grew && !same(ring.get(0), ring.get(ring.size() - 1)))
			{
				grew = false;
				for (int i = 0; i < left.size() && !grew; i++)
				{
					List<double[]> p = left.get(i);
					double[] first = p.get(0), last = p.get(p.size() - 1);
					if (same(ring.get(ring.size() - 1), first))
						ring.addAll(p.subList(1, p.size()));
					else if (same(ring.get(ring.size() - 1), last))
					{
						List<double[]> r = new ArrayList<double[]>(p);
						java.util.Collections.reverse(r);
						ring.addAll(r.subList(1, r.size()));
					}
					else if (same(ring.get(0), last))
						ring.addAll(0, p.subList(0, p.size() - 1));
					else if (same(ring.get(0), first))
					{
						List<double[]> r = new ArrayList<double[]>(p);
						java.util.Collections.reverse(r);
						ring.addAll(0, r.subList(0, r.size() - 1));
					}
					else
						continue;
					left.remove(i);
					grew = true;
				}
			}
			for (int j = 0; j < ring.size(); j++)
				if (j == 0)
					path.moveTo(ring.get(j)[0], ring.get(j)[1]);
				else
					path.lineTo(ring.get(j)[0], ring.get(j)[1]);
			path.closePath();
		}
		return path;
	}

	/** @return whether two points are one, m */
	private static boolean same(double[] a, double[] b)
	{
		return Math.abs(a[0] - b[0]) < 1e-6 && Math.abs(a[1] - b[1]) < 1e-6;
	}

	/**
	 * CSR, experimental: each side's strips (SideStrip), a black line round each, as
	 * the rest of the segments' geometry is drawn: always (colours are for what
	 * OpenStreetMap has)
	 */
	private void drawSideStrips(Graphics2D g)
	{
		if (editorFrame.getTrackData() == null)
			return;
		java.awt.Rectangle clip = g.getClipBounds();
		Color color = g.getColor();
		g.setColor(Color.BLACK);
		for (Segment segment : editorFrame.getTrackData().getSegments())
			for (boolean right : new boolean[] { false, true })
			{
				utils.circuit.SegmentSide side = right ? segment.getRight() : segment.getLeft();
				if (!side.hasStrips())
					continue;
				java.util.List<java.awt.geom.Path2D.Double> outlines = segment.stripOutlines(right);
				for (int k = 0; k < outlines.size(); k++)
				{
					java.awt.Shape shape = affineTransform.createTransformedShape(outlines.get(k));
					if (clip != null && !shape.getBounds2D().intersects(clip))
						continue;
					g.draw(shape);
				}
			}
		g.setColor(color);
	}

	/** @return the color a surface's area is drawn in (its fill is see-through) */
	public static Color osmSurfaceColor(String surface)
	{
		switch (surface == null ? "" : surface)
		{
		case "grass":
			return new Color(0x4C, 0xA6, 0x3C);
		case "sand":
			return new Color(0xE3, 0xC8, 0x6A);
		case "gravel":
			return new Color(0x9C, 0x93, 0x86);
		case "asphalt":
			return new Color(0x4A, 0x4A, 0x4A);
		case "concrete":
			return new Color(0xB8, 0xB8, 0xB0);
		case "dirt":
			return new Color(0x8B, 0x5E, 0x34);
		default:
			return new Color(0x7A, 0x8A, 0x9A);
		}
	}

	/**
	 * OpenStreetMap's pit lanes (each its outline, its rings joined up, or its line,
	 * x, y in the editor's frame), whether each is an area, and the file, its time
	 * and the georeference they're for
	 */
	private java.awt.geom.Path2D.Double[]	osmPitLanes;
	private boolean[]						osmPitLaneAreas;
	/** what OpenStreetMap has on each, in the same order */
	private List<utils.geo.Barriers.PitLane>	osmPitLaneInfo;
	private String							osmPitLanesKey;

	/** @return how many pit lanes Import features' download has (0 for none, or no download) */
	public int osmPitLaneCount()
	{
		java.awt.geom.Path2D.Double[] lanes = osmPitLanes();
		return lanes == null ? 0 : lanes.length;
	}

	/**
	 * @return OpenStreetMap's pit lanes, from Import features' download, loaded
	 *         again when the file or the georeference changes; null for none
	 */
	private java.awt.geom.Path2D.Double[] osmPitLanes()
	{
		utils.circuit.Georeference geo = editorFrame.getTrackData() == null ? null : editorFrame.getTrackData().getGeoreference();
		java.io.File json = utils.SourceFolder.file(utils.Properties.getInstance().getPath(), gui.OsmFeaturesDialog.SAVED);
		String key = json == null || geo == null ? null
			: json.getAbsolutePath() + "|" + json.lastModified() + "|" + geo.getLatitude() + "|" + geo.getLongitude() + "|" + geo.getHeading();
		if (key == null)
			return null;
		if (!key.equals(osmPitLanesKey))
		{
			osmPitLanesKey = key;
			osmPitLanes = null;
			osmPitLaneAreas = null;
			osmPitLaneInfo = null;
			try
			{
				if (json.isFile())
				{
					List<utils.geo.Barriers.PitLane> lanes = utils.geo.Barriers
						.parsePitLanes(new String(java.nio.file.Files.readAllBytes(json.toPath()), java.nio.charset.StandardCharsets.UTF_8));
					utils.geo.Imagery.Frame frame = new utils.geo.Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
					if (editorFrame.getTrackData().getSegments() != null)
						lanes = withoutTrackOutlines(lanes, frame, editorFrame.getTrackData().getSegments());
					osmPitLanes = new java.awt.geom.Path2D.Double[lanes.size()];
					osmPitLaneAreas = new boolean[lanes.size()];
					osmPitLaneInfo = lanes;
					for (int i = 0; i < lanes.size(); i++)
					{
						utils.geo.Barriers.PitLane lane = lanes.get(i);
						List<List<double[]>> pieces = new ArrayList<List<double[]>>();
						for (int w = 0; w < lane.lat.size(); w++)
						{
							List<double[]> piece = new ArrayList<double[]>();
							for (int j = 0; j < lane.lat.get(w).length; j++)
								piece.add(frame.xy(lane.lat.get(w)[j], lane.lon.get(w)[j]));
							pieces.add(piece);
						}
						osmPitLaneAreas[i] = lane.area;
						if (lane.area)
							osmPitLanes[i] = rings(pieces);
						else
						{
							java.awt.geom.Path2D.Double line = new java.awt.geom.Path2D.Double();
							for (List<double[]> piece : pieces)
								for (int j = 0; j < piece.size(); j++)
									if (j == 0)
										line.moveTo(piece.get(j)[0], piece.get(j)[1]);
									else
										line.lineTo(piece.get(j)[0], piece.get(j)[1]);
							osmPitLanes[i] = line;
						}
					}
				}
			}
			catch (java.io.IOException e)
			{
				osmPitLanes = null;
			}
		}
		return osmPitLanes;
	}

	/**
	 * OpenStreetMap's service roads and paths (each its line, x, y in the editor's
	 * frame), whether each is a road, and the file, its time and the georeference
	 * they're for
	 */
	private java.awt.geom.Path2D.Double[]	osmServiceWays;
	private boolean[]						osmServiceRoads;
	private String							osmServiceWaysKey;

	/** @return how many service roads and paths Import features' download has (0 for none, or no download) */
	public int osmServiceWayCount()
	{
		java.awt.geom.Path2D.Double[] ways = osmServiceWays();
		return ways == null ? 0 : ways.length;
	}

	/**
	 * @return OpenStreetMap's service roads and paths, from Import features'
	 *         download, loaded again when the file or the georeference changes;
	 *         null for none
	 */
	private java.awt.geom.Path2D.Double[] osmServiceWays()
	{
		utils.circuit.Georeference geo = editorFrame.getTrackData() == null ? null : editorFrame.getTrackData().getGeoreference();
		java.io.File json = utils.SourceFolder.file(utils.Properties.getInstance().getPath(), gui.OsmFeaturesDialog.SAVED);
		String key = json == null || geo == null ? null
			: json.getAbsolutePath() + "|" + json.lastModified() + "|" + geo.getLatitude() + "|" + geo.getLongitude() + "|" + geo.getHeading();
		if (key == null)
			return null;
		if (!key.equals(osmServiceWaysKey))
		{
			osmServiceWaysKey = key;
			osmServiceWays = null;
			osmServiceRoads = null;
			try
			{
				if (json.isFile())
				{
					List<utils.geo.Barriers.ServiceWay> ways = utils.geo.Barriers
						.parseServiceWays(new String(java.nio.file.Files.readAllBytes(json.toPath()), java.nio.charset.StandardCharsets.UTF_8));
					utils.geo.Imagery.Frame frame = new utils.geo.Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
					osmServiceWays = new java.awt.geom.Path2D.Double[ways.size()];
					osmServiceRoads = new boolean[ways.size()];
					for (int i = 0; i < ways.size(); i++)
					{
						utils.geo.Barriers.ServiceWay way = ways.get(i);
						java.awt.geom.Path2D.Double line = new java.awt.geom.Path2D.Double();
						for (int j = 0; j < way.lat.length; j++)
						{
							double[] p = frame.xy(way.lat[j], way.lon[j]);
							if (j == 0)
								line.moveTo(p[0], p[1]);
							else
								line.lineTo(p[0], p[1]);
						}
						osmServiceWays[i] = line;
						osmServiceRoads[i] = way.isRoad();
					}
				}
			}
			catch (java.io.IOException e)
			{
				osmServiceWays = null;
			}
		}
		return osmServiceWays;
	}

	/** the colors OpenStreetMap's service roads and paths are drawn in */
	private static final Color	OSM_SERVICE_ROAD_COLOR	= new Color(0xD9, 0x7A, 0x1F);
	private static final Color	OSM_PATH_COLOR			= new Color(0xA0, 0x52, 0x2D);

	/**
	 * OpenStreetMap's service roads (orange, solid) and paths (brown, dashed), only
	 * where they're between the track's road and its barriers (on its curbs and
	 * sides). Only shown: they aren't part of the track.
	 */
	private void drawOsmServiceWays(Graphics2D g)
	{
		java.awt.geom.Path2D.Double[] ways = osmServiceWays();
		if (ways == null)
			return;
		java.awt.geom.Path2D.Double between = osmSurfaceClip();
		if (between.getBounds2D().isEmpty())
			return;
		java.awt.Shape oldClip = g.getClip();
		g.clip(affineTransform.createTransformedShape(between));
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		java.awt.Stroke stroke = g.getStroke();
		Color color = g.getColor();
		java.awt.Rectangle clip = g.getClipBounds();
		java.awt.Stroke road = new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
		java.awt.Stroke path = new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, new float[] { 5f, 4f }, 0f);
		for (int i = 0; i < ways.length; i++)
		{
			java.awt.Shape shape = affineTransform.createTransformedShape(ways[i]);
			if (clip != null && !shape.getBounds2D().intersects(clip))
				continue;
			g.setStroke(osmServiceRoads[i] ? road : path);
			g.setColor(osmServiceRoads[i] ? OSM_SERVICE_ROAD_COLOR : OSM_PATH_COLOR);
			g.draw(shape);
		}
		g.setClip(oldClip);
		g.setColor(color);
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	/**
	 * OpenStreetMap's markings, the lines painted on the ground (each its line, x, y
	 * in the editor's frame), their colors and whether each is chequered, and the
	 * file, its time and the georeference they're for
	 */
	private java.awt.geom.Path2D.Double[]	osmMarkings;
	private Color[]							osmMarkingColors;
	private boolean[]						osmMarkingsChequered;
	private String							osmMarkingsKey;

	/** @return how many markings Import features' download has (0 for none, or no download) */
	public int osmMarkingCount()
	{
		java.awt.geom.Path2D.Double[] markings = osmMarkings();
		return markings == null ? 0 : markings.length;
	}

	/**
	 * @return OpenStreetMap's markings (motorsport=marking), from Import features'
	 *         download, loaded again when the file or the georeference changes;
	 *         null for none
	 */
	private java.awt.geom.Path2D.Double[] osmMarkings()
	{
		utils.circuit.Georeference geo = editorFrame.getTrackData() == null ? null : editorFrame.getTrackData().getGeoreference();
		java.io.File json = utils.SourceFolder.file(utils.Properties.getInstance().getPath(), gui.OsmFeaturesDialog.SAVED);
		String key = json == null || geo == null ? null
			: json.getAbsolutePath() + "|" + json.lastModified() + "|" + geo.getLatitude() + "|" + geo.getLongitude() + "|" + geo.getHeading();
		if (key == null)
			return null;
		if (!key.equals(osmMarkingsKey))
		{
			osmMarkingsKey = key;
			osmMarkings = null;
			osmMarkingColors = null;
			osmMarkingsChequered = null;
			try
			{
				if (json.isFile())
				{
					List<utils.geo.Barriers.Marking> markings = utils.geo.Barriers
						.parseMarkings(new String(java.nio.file.Files.readAllBytes(json.toPath()), java.nio.charset.StandardCharsets.UTF_8));
					utils.geo.Imagery.Frame frame = new utils.geo.Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
					osmMarkings = new java.awt.geom.Path2D.Double[markings.size()];
					osmMarkingColors = new Color[markings.size()];
					osmMarkingsChequered = new boolean[markings.size()];
					for (int i = 0; i < markings.size(); i++)
					{
						utils.geo.Barriers.Marking marking = markings.get(i);
						java.awt.geom.Path2D.Double line = new java.awt.geom.Path2D.Double();
						for (int j = 0; j < marking.lat.length; j++)
						{
							double[] p = frame.xy(marking.lat[j], marking.lon[j]);
							if (j == 0)
								line.moveTo(p[0], p[1]);
							else
								line.lineTo(p[0], p[1]);
						}
						if (marking.isClosed())
							line.closePath();
						osmMarkings[i] = line;
						osmMarkingColors[i] = markingColor(marking.colour);
						osmMarkingsChequered[i] = marking.chequered;
					}
				}
			}
			catch (java.io.IOException e)
			{
				osmMarkings = null;
			}
		}
		return osmMarkings;
	}

	/** @return the color for a colour= value (a name or #rrggbb), white when it has none or isn't known */
	private static Color markingColor(String colour)
	{
		if (colour == null)
			return Color.WHITE;
		String c = colour.trim().toLowerCase(java.util.Locale.ROOT);
		try
		{
			if (c.matches("#[0-9a-f]{6}"))
				return Color.decode(c);
			if (c.matches("#[0-9a-f]{3}"))
				return Color.decode("#" + c.charAt(1) + c.charAt(1) + c.charAt(2) + c.charAt(2) + c.charAt(3) + c.charAt(3));
		}
		catch (NumberFormatException e)
		{
			return Color.WHITE;
		}
		switch (c)
		{
			case "yellow":
				return new Color(0xF2, 0xC9, 0x1D);
			case "red":
				return new Color(0xD7, 0x26, 0x1E);
			case "blue":
				return new Color(0x1E, 0x5F, 0xD7);
			case "green":
				return new Color(0x2E, 0x9E, 0x3A);
			case "orange":
				return new Color(0xF0, 0x8A, 0x1A);
			case "black":
				return Color.BLACK;
			default:
				return Color.WHITE;
		}
	}

	/** the outline drawn round OpenStreetMap's markings, so white ones show off the road too */
	private static final Color	OSM_MARKING_OUTLINE	= new Color(0x30, 0x30, 0x30, 180);

	/**
	 * OpenStreetMap's markings, the lines painted on the ground (motorsport=marking),
	 * over the track in their colour (white when none is mapped) with a dark edge, a
	 * ring as an outline, a chequered line in black and white. Only shown: they
	 * aren't part of the track.
	 */
	private void drawOsmMarkings(Graphics2D g)
	{
		java.awt.geom.Path2D.Double[] markings = osmMarkings();
		if (markings == null)
			return;
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		java.awt.Stroke stroke = g.getStroke();
		Color color = g.getColor();
		java.awt.Rectangle clip = g.getClipBounds();
		java.awt.Stroke edge = new BasicStroke(3.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER);
		java.awt.Stroke line = new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER);
		java.awt.Stroke checks = new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[] { 4f, 4f }, 0f);
		for (int i = 0; i < markings.length; i++)
		{
			java.awt.Shape shape = affineTransform.createTransformedShape(markings[i]);
			if (clip != null && !shape.getBounds2D().intersects(clip))
				continue;
			g.setStroke(edge);
			g.setColor(OSM_MARKING_OUTLINE);
			g.draw(shape);
			g.setStroke(line);
			g.setColor(osmMarkingsChequered[i] ? Color.WHITE : osmMarkingColors[i]);
			g.draw(shape);
			if (osmMarkingsChequered[i])
			{
				g.setStroke(checks);
				g.setColor(Color.BLACK);
				g.draw(shape);
			}
		}
		g.setColor(color);
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	/** the color OpenStreetMap's pit lanes are drawn in */
	private static final Color	OSM_PIT_LANE_COLOR	= new Color(0x1E, 0x6F, 0xEB);

	/**
	 * OpenStreetMap's pit lanes' outlines, over the track, filled see-through: those
	 * mapped as areas (raceway=pitlane and the like), and the raceway areas round the
	 * pit roads (raceway ways named as the pit lane, its entry or exit). No centre
	 * lines: not a pit road's, nor a pit lane's mapped as a line. Only shown: they
	 * aren't part of the track.
	 */
	private void drawOsmPitLanes(Graphics2D g)
	{
		java.awt.geom.Path2D.Double[] lanes = osmPitLanes();
		if (lanes == null)
			return;
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		java.awt.Stroke stroke = g.getStroke();
		Color color = g.getColor();
		java.awt.Rectangle clip = g.getClipBounds();
		for (int i = 0; i < lanes.length; i++)
		{
			// only outlines: no centre lines, a pit road's or a pit lane mapped as a line
			if (!osmPitLaneAreas[i])
				continue;
			java.awt.Shape shape = affineTransform.createTransformedShape(lanes[i]);
			if (clip != null && !shape.getBounds2D().intersects(clip))
				continue;
			g.setColor(new Color(OSM_PIT_LANE_COLOR.getRed(), OSM_PIT_LANE_COLOR.getGreen(), OSM_PIT_LANE_COLOR.getBlue(), 50));
			g.fill(shape);
			g.setStroke(new BasicStroke(1.5f));
			g.setColor(OSM_PIT_LANE_COLOR);
			g.draw(shape);
		}
		g.setColor(color);
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	/**
	 * the track's curbs and sides, between its road and its barriers (x, y in the
	 * editor's frame), and the segments' points it was made from
	 */
	private java.awt.geom.Path2D.Double	osmSurfaceClip;
	private List<Object>				osmSurfaceClipKey;

	/**
	 * @return the track's curbs and sides together, where the surface areas are
	 *         shown: made again when the segments' points are worked out again
	 */
	private java.awt.geom.Path2D.Double osmSurfaceClip()
	{
		List<Object> key = new ArrayList<Object>();
		for (Segment segment : editorFrame.getTrackData().getSegments())
			key.add(segment.getPoints());
		boolean same = osmSurfaceClipKey != null && key.size() == osmSurfaceClipKey.size();
		for (int i = 0; same && i < key.size(); i++)
			same = key.get(i) == osmSurfaceClipKey.get(i);
		if (!same)
		{
			osmSurfaceClipKey = key;
			osmSurfaceClip = new java.awt.geom.Path2D.Double(java.awt.geom.Path2D.WIND_NON_ZERO);
			for (Segment segment : editorFrame.getTrackData().getSegments())
				segment.addQuads(osmSurfaceClip, Segment.DRAW_CURBS | Segment.DRAW_SIDES);
		}
		return osmSurfaceClip;
	}

	/**
	 * OpenStreetMap's areas of ground with a surface (grass, sand, gravel, asphalt,
	 * concrete, dirt), as Import features gives the sides their surfaces from: each
	 * filled see-through in its surface's color and outlined, the largest first,
	 * shown only between the track's road and its barriers (on its curbs and sides),
	 * where they give the sides their surfaces
	 */
	private void drawOsmSurfaces(Graphics2D g)
	{
		java.awt.geom.Path2D.Double[] areas = osmSurfaces();
		if (areas == null)
			return;
		java.awt.geom.Path2D.Double between = osmSurfaceClip();
		if (between.getBounds2D().isEmpty())
			return;
		java.awt.Shape oldClip = g.getClip();
		g.clip(affineTransform.createTransformedShape(between));
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		java.awt.Stroke stroke = g.getStroke();
		Color color = g.getColor();
		g.setStroke(new BasicStroke(1f));
		java.awt.Rectangle clip = g.getClipBounds();
		for (int i = 0; i < areas.length; i++)
		{
			java.awt.Shape shape = affineTransform.createTransformedShape(areas[i]);
			if (clip != null && !shape.intersects(clip))
				continue;
			Color c = osmSurfaceColor(osmSurfaceNames[i]);
			g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 90));
			g.fill(shape);
			g.setColor(c);
			g.draw(shape);
		}
		g.setClip(oldClip);
		g.setColor(color);
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	// ------------------------------------------------------------ the track's edges

	/** a handle on the track's edge where a segment starts (and the one before ends): its segment, and which edge */
	private static final class EdgeHandle
	{
		final int		segment;
		final boolean	left;
		/** where it is, and the center line's point and the way out across the track there (to its side) */
		final double[]	at, center, out;

		EdgeHandle(int segment, boolean left, double[] at, double[] center, double[] out)
		{
			this.segment = segment;
			this.left = left;
			this.at = at;
			this.center = center;
			this.out = out;
		}
	}

	/** the track's left and right edge where the first step starts, in a segment's points (Segment.TRACK_START_LEFT and TRACK_START_RIGHT) */
	private static final int	START_LEFT	= 0, START_RIGHT = 3;
	/** how near a handle the mouse has to be to take it, pixels */
	private static final int	EDGE_GRAB	= 7;
	/** the narrowest a half width can be dragged to, m */
	private static final double	EDGE_MIN	= 0.5;
	/** how far out a road edge is looked for to snap to, m */
	private static final double	EDGE_SNAP	= 40;

	/** the handle being dragged, its undo step, and the one the mouse is over */
	private EdgeHandle			edgeDrag;
	private utils.undo.UndoTrackWidths	edgeUndo;
	/** the locked barriers as the drag found them (BarrierLock), and the steps putting them back */
	private utils.circuit.BarrierLock.Held	edgeHeld;
	private utils.undo.UndoGroup			edgeLockSteps;
	private EdgeHandle			edgeHover;

	private static boolean sameHandle(EdgeHandle a, EdgeHandle b)
	{
		return a == null ? b == null : b != null && a.segment == b.segment && a.left == b.left;
	}

	/** @return the handle on the edge where the segment starts, null when it has no shape */
	private EdgeHandle edgeHandle(int s, boolean left)
	{
		SegmentVector segments = editorFrame.getTrackData().getSegments();
		Segment segment = segments.get(s);
		utils.circuit.Point3D[] p = segment.getPoints();
		if (p == null || segment.nbSteps <= 0 || p.length < START_RIGHT + 1)
			return null;
		utils.circuit.Point3D l = p[START_LEFT], r = p[START_RIGHT];
		double dx = l.x - r.x, dy = l.y - r.y, lg = Math.hypot(dx, dy);
		if (lg < 1e-9)
			return null;
		dx /= lg;
		dy /= lg;
		// the half widths are from the center line: it's that far in from the left edge
		double[] widths = segment.getValidMainWidths(editorFrame);
		double[] center = { l.x - dx * widths[0], l.y - dy * widths[0] };
		return left ? new EdgeHandle(s, true, new double[] { l.x, l.y }, center, new double[] { dx, dy })
			: new EdgeHandle(s, false, new double[] { r.x, r.y }, center, new double[] { -dx, -dy });
	}

	/** @return the handle near the point on the screen, null for none */
	private EdgeHandle edgeAt(Point point)
	{
		SegmentVector segments = editorFrame.getTrackData().getSegments();
		EdgeHandle best = null;
		double nearest = EDGE_GRAB;
		for (int s = 0; s < segments.size(); s++)
			for (boolean left : new boolean[] { true, false })
			{
				EdgeHandle h = edgeHandle(s, left);
				if (h == null)
					continue;
				Point2D q = affineTransform.transform(new Point2D.Double(h.at[0], h.at[1]), null);
				double d = q.distance(point);
				if (d <= nearest)
				{
					nearest = d;
					best = h;
				}
			}
		return best;
	}

	/** @return whether the press was on a handle: a drag starts, or (right button) its menu shows */
	private boolean edgePressed(MouseEvent e)
	{
		EdgeHandle h = edgeAt(e.getPoint());
		if (h == null)
			return false;
		if (e.getButton() == MouseEvent.BUTTON3)
		{
			edgeMenu(h, e);
			return true;
		}
		if (e.getButton() != MouseEvent.BUTTON1)
			return false;
		edgeDrag = h;
		edgeHover = h;
		edgeUndo = new utils.undo.UndoTrackWidths(editorFrame.getTrackData().getSegments(),
			"changing the track's " + (h.left ? "left" : "right") + " edge where " + editorFrame.getTrackData().getSegments().get(h.segment).getName() + " starts");
		edgeHeld = utils.circuit.BarrierLock.hold(editorFrame);
		edgeLockSteps = new utils.undo.UndoGroup();
		return true;
	}

	private void edgeDragged(MouseEvent e)
	{
		Point2D.Double real = new Point2D.Double();
		screenToReal(e, real);
		double w = (real.x - edgeDrag.center[0]) * edgeDrag.out[0] + (real.y - edgeDrag.center[1]) * edgeDrag.out[1];
		setEdgeWidth(edgeDrag, Math.max(EDGE_MIN, w), edgeUndo);
		keepLockedBarriers(edgeHeld, edgeLockSteps);
		redrawCircuit();
	}

	/**
	 * Puts the locked barriers back where they were held (BarrierLock): their sides
	 * get the widths that keep them there with the track's new edge
	 */
	private void keepLockedBarriers(utils.circuit.BarrierLock.Held held, utils.undo.UndoGroup steps)
	{
		if (held == null)
			return;
		utils.circuit.BarrierLock.Result kept = utils.circuit.BarrierLock.restore(editorFrame, held, null);
		if (kept.step != null)
			steps.add(kept.step);
	}

	/** @return the track widths' step with the locked barriers' steps after it, as one; null when nothing changed */
	private static utils.undo.UndoInterface withLockSteps(utils.undo.UndoInterface widths, utils.undo.UndoGroup lockSteps)
	{
		if (lockSteps == null || lockSteps.isEmpty())
			return widths;
		utils.undo.UndoGroup group = new utils.undo.UndoGroup();
		group.add(widths);
		group.add(lockSteps);
		return group;
	}

	private void edgeReleased()
	{
		utils.undo.UndoInterface step = edgeUndo == null ? null : withLockSteps(edgeUndo.finish(), edgeLockSteps);
		if (step != null)
		{
			utils.undo.Undo.add(step);
			editorFrame.documentIsModified = true;
		}
		edgeDrag = null;
		edgeUndo = null;
		edgeHeld = null;
		edgeLockSteps = null;
		redrawCircuit();
		segmentDialogAgain();
	}

	/**
	 * The open segment dialog shown again after an edge changed its segment's
	 * widths: else its sliders show the widths before, and its next undo step starts
	 * from the segment as it was before (undoing it would undo the edge too).
	 */
	private void segmentDialogAgain()
	{
		undoneOrRedone();
	}

	/**
	 * Sets the half width at the handle: the start of its segment and the end of the
	 * one before (the lap round), each segment's other widths kept as they are
	 * (set, so none follows the one changed)
	 */
	private void setEdgeWidth(EdgeHandle h, double width, utils.undo.UndoTrackWidths undo)
	{
		SegmentVector segments = editorFrame.getTrackData().getSegments();
		int n = segments.size();
		double w = Math.round(width * 1000) / 1000.0;
		Segment after = segments.get(h.segment), before = segments.get((h.segment - 1 + n) % n);
		for (Segment segment : before == after ? new Segment[] { after } : new Segment[] { before, after })
		{
			undo.before(segment);
			double[] v = segment.getValidMainWidths(editorFrame);
			segment.setWidthStartLeft(v[0]);
			segment.setWidthStartRight(v[1]);
			segment.setWidthEndLeft(v[2]);
			segment.setWidthEndRight(v[3]);
		}
		// edited by hand: Import features no longer gives the track its outline's widths
		gui.OsmFeaturesDialog.trackEdgesEdited();
		if (h.left)
		{
			after.setWidthStartLeft(w);
			before.setWidthEndLeft(w);
		}
		else
		{
			after.setWidthStartRight(w);
			before.setWidthEndRight(w);
		}
	}

	/** The handle's menu: its edge snapped to OpenStreetMap's road edge there, when there's one. */
	private void edgeMenu(EdgeHandle h, MouseEvent e)
	{
		JPopupMenu menu = new JPopupMenu();
		String name = editorFrame.getTrackData().getSegments().get(h.segment).getName();
		double snap = snapWidth(h);
		JMenuItem item = new JMenuItem(Double.isNaN(snap) ? "No OpenStreetMap road edge to snap to here"
			: String.format(java.util.Locale.US, "Snap the %s edge to the OpenStreetMap road edge (%.2f m)", h.left ? "left" : "right", snap));
		item.setEnabled(!Double.isNaN(snap));
		item.setToolTipText("<html>Where " + name + " starts: the half width out to OpenStreetMap's road edge<br>"
			+ "(the OpenStreetMap import's " + utils.SourceFolder.NAME + "/" + gui.OsmImportDialog.HEIGHTS_SAVED + ")</html>");
		item.addActionListener(a -> {
			utils.undo.UndoTrackWidths undo = new utils.undo.UndoTrackWidths(editorFrame.getTrackData().getSegments(),
				"snapping the track's " + (h.left ? "left" : "right") + " edge where " + name + " starts to the OpenStreetMap road edge");
			utils.circuit.BarrierLock.Held held = utils.circuit.BarrierLock.hold(editorFrame);
			utils.undo.UndoGroup lockSteps = new utils.undo.UndoGroup();
			setEdgeWidth(h, snap, undo);
			keepLockedBarriers(held, lockSteps);
			utils.undo.UndoInterface step = withLockSteps(undo.finish(), lockSteps);
			if (step != null)
			{
				utils.undo.Undo.add(step);
				editorFrame.documentIsModified = true;
			}
			redrawCircuit();
			segmentDialogAgain();
		});
		menu.add(item);
		menu.show(this, e.getX(), e.getY());
	}

	/** @return the half width out to OpenStreetMap's road edge from the handle's center along its line, NaN for none */
	private double snapWidth(EdgeHandle h)
	{
		double[][][] edges = roadEdges();
		if (edges == null)
			return Double.NaN;
		double best = Double.NaN;
		for (double[][] edge : edges)
			for (int i = 0; i < edge.length; i++)
			{
				double[] a = edge[i], b = edge[(i + 1) % edge.length];
				double ex = b[0] - a[0], ey = b[1] - a[1];
				double den = h.out[0] * ey - h.out[1] * ex;
				if (Math.abs(den) < 1e-12)
					continue;
				double wx = a[0] - h.center[0], wy = a[1] - h.center[1];
				double t = (wx * ey - wy * ex) / den, u = (wx * h.out[1] - wy * h.out[0]) / den;
				if (u < 0 || u > 1 || t < EDGE_MIN || t > EDGE_SNAP)
					continue;
				if (Double.isNaN(best) || t < best)
					best = t;
			}
		return best;
	}

	/** The handles on the track's edges at the segment ends, and the widths at the one dragged or under the mouse. */
	private void drawEdgeHandles(Graphics2D g)
	{
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		java.awt.Stroke stroke = g.getStroke();
		SegmentVector segments = editorFrame.getTrackData().getSegments();
		EdgeHandle active = edgeDrag != null ? edgeDrag : edgeHover;
		java.awt.Rectangle clip = g.getClipBounds();
		for (int s = 0; s < segments.size(); s++)
			for (boolean left : new boolean[] { true, false })
			{
				EdgeHandle h = edgeHandle(s, left);
				if (h == null)
					continue;
				Point2D q = affineTransform.transform(new Point2D.Double(h.at[0], h.at[1]), null);
				if (clip != null && !clip.contains(q))
					continue;
				boolean on = active != null && active.segment == s && active.left == left;
				int r = on ? 6 : 4;
				if (on)
				{
					// its line across the track, which it moves along
					Point2D c = affineTransform.transform(new Point2D.Double(h.center[0], h.center[1]), null);
					Point2D far = affineTransform.transform(new Point2D.Double(h.center[0] + h.out[0] * EDGE_SNAP, h.center[1] + h.out[1] * EDGE_SNAP), null);
					g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10, new float[] { 3, 3 }, 0));
					g.setColor(new Color(0x37, 0x8A, 0xDD));
					g.draw(new java.awt.geom.Line2D.Double(c, far));
					g.setStroke(stroke);
				}
				java.awt.geom.Ellipse2D.Double dot = new java.awt.geom.Ellipse2D.Double(q.getX() - r, q.getY() - r, 2 * r, 2 * r);
				g.setColor(on ? new Color(0x37, 0x8A, 0xDD) : Color.WHITE);
				g.fill(dot);
				g.setColor(on ? Color.WHITE : new Color(0x18, 0x5F, 0xA5));
				g.draw(dot);
			}
		if (active != null)
		{
			Segment segment = segments.get(active.segment);
			double[] w = segment.getValidMainWidths(editorFrame);
			String text = String.format(java.util.Locale.US, "%s start: left %.2f m, right %.2f m, width %.2f m", segment.getName(), w[0], w[1], w[0] + w[1]);
			Point2D q = affineTransform.transform(new Point2D.Double(active.at[0], active.at[1]), null);
			java.awt.FontMetrics fm = g.getFontMetrics();
			int x = (int) q.getX() + 12, y = (int) q.getY() - 12, tw = fm.stringWidth(text);
			g.setColor(new Color(0, 0, 0, 190));
			g.fillRoundRect(x - 4, y - fm.getAscent() - 2, tw + 8, fm.getHeight() + 4, 6, 6);
			g.setColor(Color.WHITE);
			g.drawString(text, x, y);
		}
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	/**
	 * The road's edges the OSM import worked out (its source/edge_heights.csv: the
	 * center line's spline, each side's half width out), dashed, over the segments:
	 * where the track's edges leave them, the segments don't follow the road.
	 */
	private void drawRoadEdges(Graphics2D g)
	{
		double[][][] roadEdges = roadEdges();
		if (roadEdges == null)
			return;
		java.awt.Stroke stroke = g.getStroke();
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10, new float[] { 9, 4 }, 0));
		g.setColor(new Color(0x00, 0xA6, 0xD6));
		for (double[][] edge : roadEdges)
		{
			java.awt.geom.Path2D.Double line = new java.awt.geom.Path2D.Double();
			line.moveTo(edge[0][0], edge[0][1]);
			for (int i = 1; i < edge.length; i++)
				line.lineTo(edge[i][0], edge[i][1]);
			line.closePath();
			g.draw(affineTransform.createTransformedShape(line));
		}
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	/** OpenStreetMap's raceways as mapped (OsmRaceways), and the file, its time and the georeference they're for */
	private OsmRaceways	osmRaceways;
	private String		osmRacewaysKey;

	/** OpenStreetMap's raceways as mapped, x, y in the editor's frame */
	private static final class OsmRaceways
	{
		/** the center lines (highway=raceway lines), and whether each is a pit lane */
		final List<double[][]>	lines		= new ArrayList<double[][]>();
		final List<Boolean>		pitLanes	= new ArrayList<Boolean>();
		/** the surface's outlines (area:highway=raceway), and the areas mapped the older way (highway=raceway, area=yes) */
		final List<double[][]>	outlines	= new ArrayList<double[][]>();
		final List<double[][]>	areas		= new ArrayList<double[][]>();
	}

	/** @return OpenStreetMap's raceways from the OSM import's download, loaded again when the file or the georeference changes; null for none */
	private OsmRaceways osmRaceways()
	{
		utils.circuit.Georeference geo = editorFrame.getTrackData() == null ? null : editorFrame.getTrackData().getGeoreference();
		java.io.File json = utils.SourceFolder.file(utils.Properties.getInstance().getPath(), gui.OsmImportDialog.RACEWAYS_SAVED);
		String key = json == null || geo == null ? null
			: json.getAbsolutePath() + "|" + json.lastModified() + "|" + geo.getLatitude() + "|" + geo.getLongitude() + "|" + geo.getHeading();
		if (key == null)
			return null;
		if (!key.equals(osmRacewaysKey))
		{
			osmRacewaysKey = key;
			osmRaceways = null;
			try
			{
				if (json.isFile())
				{
					String text = new String(java.nio.file.Files.readAllBytes(json.toPath()), java.nio.charset.StandardCharsets.UTF_8);
					utils.geo.Imagery.Frame frame = new utils.geo.Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
					OsmRaceways r = new OsmRaceways();
					for (utils.geo.Raceways.Way way : utils.geo.Raceways.parse(text))
						if (!way.area)
						{
							r.lines.add(inFrame(frame, way.lat, way.lon));
							r.pitLanes.add(way.pitLane);
						}
					for (utils.geo.Raceways.Outline o : utils.geo.Raceways.parseOutlines(text))
						r.outlines.add(inFrame(frame, o.lat, o.lon));
					for (utils.geo.Raceways.Outline o : utils.geo.Raceways.parseAreaOutlines(text))
						r.areas.add(inFrame(frame, o.lat, o.lon));
					osmRaceways = r;
				}
			}
			catch (java.io.IOException | RuntimeException e)
			{
				osmRaceways = null;
			}
		}
		return osmRaceways;
	}

	private static double[][] inFrame(utils.geo.Imagery.Frame frame, double[] lat, double[] lon)
	{
		double[][] points = new double[lat.length][];
		for (int i = 0; i < lat.length; i++)
			points[i] = frame.xy(lat[i], lon[i]);
		return points;
	}

	private static final Color	OSM_CENTER_LINE_COLOR	= new Color(0x1E, 0x9E, 0x3A);
	private static final Color	OSM_PIT_LANE_LINE_COLOR	= new Color(0x1E, 0x9E, 0x3A, 110);
	private static final Color	OSM_EDGE_COLOR			= new Color(0xE8, 0x6A, 0x00);

	/**
	 * OpenStreetMap's raceways as mapped (the OSM import's source/osm_raceways.json),
	 * over the segments, with a dot at each of their points: the center lines (pit
	 * lanes lighter), and the surface's outlines (area:highway=raceway solid, areas
	 * mapped the older way dashed)
	 */
	private void drawOsmRaceways(Graphics2D g, boolean centerLines, boolean edges)
	{
		OsmRaceways r = osmRaceways();
		if (r == null)
			return;
		java.awt.Stroke stroke = g.getStroke();
		Object antialias = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		if (edges)
		{
			g.setColor(OSM_EDGE_COLOR);
			java.awt.Stroke solid = new BasicStroke(1.2f), dashed = new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10, new float[] { 6, 4 }, 0);
			for (double[][] line : r.outlines)
				drawOsmLine(g, line, solid);
			for (double[][] line : r.areas)
				drawOsmLine(g, line, dashed);
		}
		if (centerLines)
		{
			java.awt.Stroke solid = new BasicStroke(1.2f);
			for (int i = 0; i < r.lines.size(); i++)
			{
				g.setColor(r.pitLanes.get(i) ? OSM_PIT_LANE_LINE_COLOR : OSM_CENTER_LINE_COLOR);
				drawOsmLine(g, r.lines.get(i), solid);
			}
		}
		g.setStroke(stroke);
		if (antialias != null)
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, antialias);
	}

	/** draws the line (x, y in the editor's frame) and a dot at each of its points */
	private void drawOsmLine(Graphics2D g, double[][] line, java.awt.Stroke stroke)
	{
		if (line.length < 2)
			return;
		java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
		path.moveTo(line[0][0], line[0][1]);
		for (int i = 1; i < line.length; i++)
			path.lineTo(line[i][0], line[i][1]);
		g.setStroke(stroke);
		g.draw(affineTransform.createTransformedShape(path));
		java.awt.geom.Point2D.Double p = new java.awt.geom.Point2D.Double();
		for (double[] point : line)
		{
			p.setLocation(point[0], point[1]);
			affineTransform.transform(p, p);
			g.fill(new java.awt.geom.Ellipse2D.Double(p.x - 2, p.y - 2, 4, 4));
		}
	}

	public void redrawCircuit()
	{
		if (editorFrame.getTrackData() == null)
		{
			fireTrackChanged();
			return;
		}

		SegmentVector track = editorFrame.getTrackData().getSegments();

		// a failed import can leave no segments
		if (track == null)
		{
			fireTrackChanged();
			return;
		}

		editorFrame.getTrackData().calculateSegmentValues(editorFrame);

		// the segments change, so the pit buildings and the cameras may move
		pitOutlinesKey = null;
		cameraTrack = null;

		int size = track.size();

		Properties.getInstance().setCurrentA(0);
		Properties.getInstance().setCurrentY(0);
		Properties.getInstance().setCurrentX(0);

		for(int i=0; i<size; i++)
		{
			Segment obj = track.get(i);
			obj.setCount(i+1);
			try
			{
				obj.calcShape(editorFrame);
			} catch (Exception e)
			{
				// TODO Auto-generated catch block
				e.printStackTrace();
			}
		}

		// calculate the bounding rectangle
		boundingRectangle = null;

		for(int i=0; i<size; i++)
		{
			Rectangle2D.Double r = track.get(i).getBounds();

			if (boundingRectangle == null)
				boundingRectangle = new Rectangle2D.Double(r.x, r.y, r.width, r.height);	// a copy, add() changes it
			else
				boundingRectangle.add(r);
		}
		// the game's bounds, as its track loader finds them: they're the frame trackgen
		// and the game put the reliefs, the terrain's border and the object maps in
		// (the drawn shapes' can be metres off, where a curve's side or border changes
		// width: the loader takes it at its widest all along)
		Rectangle2D.Double game = gameBoundsRectangle();
		if (game != null)
			boundingRectangle = game;

		if (showObjects)
		{
			setObjectMaps(editorFrame.getObjectMaps());
			setObjects(shownGraphicObjects());
		}

		if (showReliefs)
		{
			setReliefs(editorFrame.getReliefs());
		}

//		 zoom
		setZoomFactor(zoomFactor);

		fireTrackChanged();
	}

	/**
	 * Selects the segment, scrolls it to the middle of the view (zooming out first
	 * when it doesn't fit) and, as clicking it does, opens the segment dialog on it.
	 *
	 * @return false if the segment isn't part of the track any more
	 */
	public boolean showSegment(Segment segment)
	{
		return showSegment(segment, null);
	}

	/**
	 * Shows the segment as showSegment(Segment) does, and the segment dialog's tab
	 * with the title (Left, Center or Right) when the dialog opens.
	 *
	 * @return false if the segment isn't part of the track any more
	 */
	public boolean showSegment(Segment segment, String tab)
	{
		boolean found = false;
		if (editorFrame.getTrackData() != null)
		{
			for (Segment other : editorFrame.getTrackData().getSegments())
				found |= other == segment;
		}
		if (!found)
			return false;

		final Rectangle2D.Double bounds = segment.getBounds();
		boolean usable = bounds != null && !Double.isNaN(bounds.getWidth()) && !Double.isNaN(bounds.getHeight())
			&& !Double.isInfinite(bounds.getWidth()) && !Double.isInfinite(bounds.getHeight());
		Rectangle visible = getVisibleRect();
		if (usable && visible.width > 0 && visible.height > 0 && bounds.getWidth() > 0 && bounds.getHeight() > 0
			&& (bounds.getWidth() * zoomFactor > visible.width * 0.9 || bounds.getHeight() * zoomFactor > visible.height * 0.9))
		{
			setZoomFactor(0.8 * Math.min(visible.width / bounds.getWidth(), visible.height / bounds.getHeight()));
		}

		Segment previous = selectedShape;
		selectedShape = segment;
		if (previous != segment)
			fireSelectionChanged(selectionChangedEvent);
		invalidate();
		repaint();
		if (currentState == STATE_NONE)
		{
			openSegmentDialog(segment);
			if (tab != null && segmentParamDialog != null)
				segmentParamDialog.showTab(tab);
		}

		// once a new zoom has given the view its size
		if (usable)
		{
			SwingUtilities.invokeLater(new Runnable()
			{
				public void run()
				{
					Point2D.Double center = new Point2D.Double(bounds.getCenterX(), bounds.getCenterY());
					affineTransform.transform(center, center);
					Rectangle shown = getVisibleRect();
					scrollRectToVisible(new Rectangle((int) center.getX() - shown.width / 2,
						(int) center.getY() - shown.height / 2, shown.width, shown.height));
				}
			});
		}
		return true;
	}

	private void openSegmentDialog(Segment shape)
	{
		// showing the segment starts its undo step, before any interactive fix
		if (segmentParamDialog != null)
		{
			segmentParamDialog.setShape(shape);
			segmentParamDialog.setVisible(true);
		}

		if (segmentParamDialog == null)
		{
			segmentParamDialog = new SegmentEditorDlg(this, editorFrame, "", false, shape);
			segmentParamDialog.addWindowListener(this);
		}
	}

	/**
	 * After an undo or redo the open segment dialog shows the segment as it is now,
	 * and later edits start from that state. It closes if its segment was removed.
	 */
	/**
	 * Called when another track replaces the one shown: the segment dialog and the
	 * selection belong to the old track.
	 */
	public void trackReplaced()
	{
		boolean mustFire = (selectedShape != null);
		selectedShape = null;
		handledShape = null;
		// the background image belongs to the track that was open
		backgroundImg = null;
		editorFrame.backgroundImageChanged();

		if (segmentParamDialog != null)
		{
			segmentParamDialog.dispose();
			segmentParamDialog = null;
		}

		if (mustFire)
			fireSelectionChanged(selectionChangedEvent);
	}

	public void undoneOrRedone()
	{
		if (segmentParamDialog == null)
			return;

		Segment shape = segmentParamDialog.getSegment();
		SegmentVector track = editorFrame.getTrackData().getSegments();

		// made another kind and back (undone): the segment in its place, by its identity
		if (shape != null && track != null && !track.contains(shape))
			for (Segment s : track)
				if (s.getUid() == shape.getUid())
				{
					if (selectedShape == shape)
						selectedShape = s;
					shape = s;
					break;
				}

		if (shape == null || track == null || !track.contains(shape))
		{
			segmentParamDialog.dispose();
			segmentParamDialog = null;
			selectedShape = null;
			return;
		}

		segmentParamDialog.setShape(shape, false);
	}

	private void reliefSelected(ObjShapeRelief shape, MouseEvent me)
	{
		// where the menu was opened: the pointer can move before an item is picked
		final Point2D.Double menuPoint = new Point2D.Double(mousePoint.x, mousePoint.y);

		class AddPointBeforeAction extends AbstractAction
		{
			private static final long serialVersionUID = 1L;

			public AddPointBeforeAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				Vector<ObjShapeRelief> reliefs = editorFrame.getReliefs().getReliefs();
				int index = reliefs.indexOf(shape);

				if (index != -1)
				{
					Undo.add(new UndoEditRelief(reliefs, shape));
					reliefs.get(index).addPoint2D(menuPoint, true);
					editorFrame.getReliefs().setChanged(true);
					reliefs.get(index).calcShape(boundingRectangle);
					selectedShape = null;
					invalidate();
					repaint();
					editorFrame.documentIsModified = true;
					return;
				}
			}
		}

		AddPointBeforeAction addPointBeforeAction = new AddPointBeforeAction("Add Point Before", null, "Add relief point before this point.");

		class AddPointAfterAction extends AbstractAction
		{
			private static final long serialVersionUID = 1L;

			public AddPointAfterAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				Vector<ObjShapeRelief> reliefs = editorFrame.getReliefs().getReliefs();
				int index = reliefs.indexOf(shape);

				if (index != -1)
				{
					Undo.add(new UndoEditRelief(reliefs, shape));
					reliefs.get(index).addPoint2D(menuPoint, false);
					editorFrame.getReliefs().setChanged(true);
					reliefs.get(index).calcShape(boundingRectangle);
					selectedShape = null;
					invalidate();
					repaint();
					editorFrame.documentIsModified = true;
					return;
				}
			}
		}

		AddPointAfterAction addPointAfterAction = new AddPointAfterAction("Add Point After", null, "Add relief point after this point.");

/*
		class EditPointAction extends AbstractAction
		{
			public EditPointAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				JOptionPane.showMessageDialog(editorFrame, "Not implemented yet!", "Edit Relief Point", JOptionPane.INFORMATION_MESSAGE);
				selectedShape = null;
				invalidate();
				repaint();
			}
		}

		EditPointAction editPointAction = new EditPointAction("Edit Relief Point", null, "Edit relief point.");

		class EditReliefAction extends AbstractAction
		{
			public EditReliefAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				JOptionPane.showMessageDialog(editorFrame, "Not implemented yet!", "Edit Relief", JOptionPane.INFORMATION_MESSAGE);
				selectedShape = null;
				invalidate();
				repaint();
			}
		}

		EditReliefAction editReliefAction = new EditReliefAction("Edit Relief", null, "Edit relief.");
*/
		class DeletePointAction extends AbstractAction
		{
			private static final long serialVersionUID = 1L;

			public DeletePointAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				Vector<ObjShapeRelief> reliefs = editorFrame.getReliefs().getReliefs();
				int index = reliefs.indexOf(shape);

				if (index != -1)
				{
					Undo.add(new UndoEditRelief(reliefs, shape));
					reliefs.get(index).deletePoint2D(menuPoint);
					editorFrame.getReliefs().setChanged(true);
					reliefs.get(index).calcShape(boundingRectangle);
					selectedShape = null;
					invalidate();
					repaint();
					editorFrame.documentIsModified = true;
					return;
				}
			}
		}

		DeletePointAction deletePointAction = new DeletePointAction("Delete Relief Point", null, "Delete relief point.");

		class DeleteReliefAction extends AbstractAction
		{
			private static final long serialVersionUID = 1L;

			public DeleteReliefAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				Vector<ObjShapeRelief> reliefs = editorFrame.getReliefs().getReliefs();
				int index = reliefs.indexOf(shape);

				if (index != -1)
				{
					Undo.add(new UndoDeleteRelief(editorFrame.getReliefs(), shape));
					reliefs.remove(shape);
					editorFrame.getReliefs().setChanged(true);
					// the last relief gone: the track no longer needs a relief file
					editorFrame.getReliefs().dropFileIfEmpty();
					selectedShape = null;
					invalidate();
					repaint();
					editorFrame.documentIsModified = true;
					return;
				}
			}
		}

		DeleteReliefAction deleteReliefAction = new DeleteReliefAction("Delete Relief", null, "Delete relief.");

		JPopupMenu menu = new JPopupMenu();

		Vector<ObjShapeRelief> reliefs = editorFrame.getReliefs().getReliefs();
		int reliefIndex = reliefs.indexOf(shape);

		if (reliefIndex != -1)
		{
			int pointIndex = reliefs.get(reliefIndex).getPointIndex(mousePoint);

			if (pointIndex != -1)
			{
				String info = "Relief " + (reliefIndex + 1) + " Point " + (pointIndex + 1);
				JMenuItem itemInfo = new JMenuItem(info);
				menu.add(itemInfo);
				menu.addSeparator();
			}
		}

//		JMenuItem itemEditPoint = new JMenuItem("Edit Point");
//		JMenuItem itemEditRelief = new JMenuItem("Edit Relief");
		JMenuItem itemAddPointBefore = new JMenuItem("Add Point Before");
		JMenuItem itemAddPointAfter = new JMenuItem("Add Relief After");
		JMenuItem itemDeletePoint = new JMenuItem("Delete Point");
		JMenuItem itemDeleteRelief = new JMenuItem("Delete Relief");

//	    itemEditPoint.setAction(editPointAction);
//	    itemEditRelief.setAction(editReliefAction);
	    itemAddPointBefore.setAction(addPointBeforeAction);
	    itemAddPointAfter.setAction(addPointAfterAction);
	    itemDeletePoint.setAction(deletePointAction);
	    itemDeleteRelief.setAction(deleteReliefAction);

//	    menu.add(itemEditPoint);
//	    menu.add(itemEditRelief);
	    menu.add(itemAddPointBefore);
	    menu.add(itemAddPointAfter);
	    menu.add(itemDeletePoint);
	    menu.add(itemDeleteRelief);

	    menu.addPopupMenuListener(new PopupMenuListener()
	    {
	        public void popupMenuCanceled(final PopupMenuEvent e)
	        {
	    		selectedShape = null;
	    		invalidate();
	    		repaint();
	        }
	        public void popupMenuWillBecomeInvisible(final PopupMenuEvent e)
	        {
	        }
	        public void popupMenuWillBecomeVisible(final PopupMenuEvent e)
	        {
	        }
	    });

	    menu.show(me.getComponent(), me.getX(), me.getY());
	}

	private void objectSelected(ObjShapeObject shape, MouseEvent me)
	{
		boolean isGraphicObject = shape.getType().equals("graphic object");

		class CopyAction extends AbstractAction
		{
			private static final long serialVersionUID = 1L;

			public CopyAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				if (isGraphicObject)
				{
					editorFrame.setCurrentObjectGraphic(true);
				}
				else
				{
					editorFrame.setCurrentObjectGraphic(false);
					int objectMapIndex = 0;
					for (ObjectMap objectMap : editorFrame.getObjectMaps())
					{
						for (ObjShapeObject object : objectMap.getObjects())
						{
							if (shape == object)
							{
								editorFrame.setCurrentObjectMap(objectMapIndex);
								break;
							}
						}
						objectMapIndex++;
					}
				}
				editorFrame.setCurrentObjectColor(shape.getRGB());
				editorFrame.setPasteObject(true);
				selectedShape = null;
				invalidate();
				repaint();
			}
		}

		CopyAction copyAction = new CopyAction("Copy Object", null, "Edit object.");

		class EditAction extends AbstractAction
		{
			private static final long serialVersionUID = 1L;

			public EditAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				editorFrame.setPasteObject(false);

				if (isGraphicObject)
				{
					for (GraphicObject graphicObject : editorFrame.getGraphicObjects())
					{
						if (graphicObject.getShape() == shape)
						{
							Undo.add(new UndoEditGraphicObject(graphicObject));

							TrackObjectDialog editObjectDialog = new TrackObjectDialog(editorFrame, false, graphicObject, me.getXOnScreen(), me.getYOnScreen());

							editObjectDialog.setModal(true);
							editObjectDialog.setVisible(true);

							if (editObjectDialog.isChanged())
							{
								editorFrame.documentIsModified = true;
							}
							else
							{
								Undo.pop();
							}

							selectedShape = null;
							invalidate();
							repaint();
							return;
						}
					}

					return;
				}

				Vector<ObjectMap> objectMaps = editorFrame.getObjectMaps();

				for (int i = 0; i < objectMaps.size(); i++)
				{
					ObjectMap	objectMap = objectMaps.get(i);
					Vector<ObjShapeObject>	objects = objectMap.getObjects();

					for (int j = 0; j < objects.size(); j++)
					{
						if (objects.elementAt(j) == shape)
						{
							editorFrame.setCurrentObjectMap(i);

							Undo.add(new UndoEditObject(objectMap, shape));

							TrackObjectDialog editObjectDialog = new TrackObjectDialog(editorFrame, false, shape, me.getXOnScreen(), me.getYOnScreen());

							editObjectDialog.setModal(true);
							editObjectDialog.setVisible(true);

							if (editObjectDialog.isChanged())
							{
								editorFrame.documentIsModified = true;
							}
							else
							{
								Undo.pop();
							}

							selectedShape = null;
							invalidate();
							repaint();
							return;
						}
					}
				}
			}
		}

		EditAction editAction = new EditAction("Edit Object", null, "Edit object.");

		class EditAllAction extends AbstractAction
		{
			private static final long serialVersionUID = 1L;

			public EditAllAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				editorFrame.setPasteObject(false);

				if (isGraphicObject)
				{
					for (GraphicObject graphicObject : editorFrame.getGraphicObjects())
					{
						if (graphicObject.getShape() == shape)
						{
							JOptionPane.showMessageDialog(editorFrame, "Not implemented yet!", "Edit All Objects", JOptionPane.INFORMATION_MESSAGE);
							return;
						}
					}

					return;
				}

				Vector<ObjectMap> objectMaps = editorFrame.getObjectMaps();

				for (int i = 0; i < objectMaps.size(); i++)
				{
					ObjectMap	objectMap = objectMaps.get(i);
					Vector<ObjShapeObject>	objects = objectMap.getObjects();

					for (int j = 0; j < objects.size(); j++)
					{
						if (objects.elementAt(j) == shape)
						{
							// the dialog works on the current object map
							editorFrame.setCurrentObjectMap(i);

							int originalRGB = shape.getRGB();	// save the original rgb
							TrackObjectDialog editObjectsDialog = new TrackObjectDialog(editorFrame, true, shape, me.getXOnScreen(), me.getYOnScreen());

							editObjectsDialog.setModal(true);
							editObjectsDialog.setVisible(true);

							// the same color: nothing to change, and no image to write again
							if (editObjectsDialog.isChanged() && shape.getRGB() != originalRGB)
							{
								int newRGB = shape.getRGB();	// save the new rgb
								shape.setRGB(originalRGB);		// restore the original rgb

								Vector<ObjectMapObject> editedObjects = new Vector<ObjectMapObject>();

								// find all the objects with the original color
								for (int k = 0; k < objectMaps.size(); k++)
								{
									objectMap = objectMaps.get(k);

									for (int l = 0; l < objectMap.getObjects().size(); l++)
									{
										ObjShapeObject object = objectMap.getObjects().get(l);

										if (object.getRGB() == originalRGB)
										{
											// remember the object to change
											editedObjects.add(new ObjectMapObject(objectMap, object));
										}
									}
								}

								Undo.add(new UndoEditAllObjects(editedObjects));

								// change all the objects; every map with one of them has to be written again
								for (int k = 0; k < editedObjects.size(); k++)
								{
									editedObjects.get(k).object.setRGB(newRGB);
									editedObjects.get(k).objectMap.setChanged(true);
								}

								editorFrame.documentIsModified = true;
							}
							// (no undo step was added for a canceled dialog, so there is none to remove)

							selectedShape = null;
							invalidate();
							repaint();
							return;
						}
					}
				}
			}
		}

		EditAllAction editAllAction = new EditAllAction("Edit All Objects", null, "Edit all objects of this type.");

		class DeleteAction extends AbstractAction
		{
			private static final long serialVersionUID = 1L;

			public DeleteAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				editorFrame.setPasteObject(false);

				if (isGraphicObject)
				{
					for (GraphicObject graphicObject : editorFrame.getGraphicObjects())
					{
						if (graphicObject.getShape() == shape)
						{
							Undo.add(new UndoDeleteGraphicObject(editorFrame.getGraphicObjects(), graphicObject));
							editorFrame.getGraphicObjects().remove(graphicObject);
							selectedShape = null;
							invalidate();
							repaint();
							editorFrame.documentIsModified = true;
							return;
						}
					}

					return;
				}

				Vector<ObjectMap> objectMaps = editorFrame.getObjectMaps();

				for (int i = 0; i < objectMaps.size(); i++)
				{
					ObjectMap objectMap = objectMaps.get(i);
					int index = objectMap.getObjectIndex(shape);

					if (index != -1)
					{
						Undo.add(new UndoDeleteObject(objectMap, shape));
						objectMap.removeObject(shape);
						selectedShape = null;
						invalidate();
						repaint();
						editorFrame.documentIsModified = true;
						return;
					}
				}
			}
		}

		DeleteAction deleteAction = new DeleteAction("Delete Object", null, "Delete object.");

		class DeleteAllAction extends AbstractAction
		{
			private static final long serialVersionUID = 1L;

			public DeleteAllAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				editorFrame.setPasteObject(false);

				if (isGraphicObject)
				{
					Vector<DeletedObject> deletedObjects = new Vector<DeletedObject>();

					for (int i = 0; i < editorFrame.getGraphicObjects().size(); i++)
					{
						if (editorFrame.getGraphicObjects().get(i).getShape().getRGB() == shape.getRGB())
						{
							deletedObjects.add(0, new DeletedObject(editorFrame.getGraphicObjects().get(i), i));
						}
					}

					Undo.add(new UndoDeleteAllGraphicObjects(editorFrame.getGraphicObjects(), deletedObjects));

					for (int i = 0; i < deletedObjects.size(); i++)
					{
						editorFrame.getGraphicObjects().remove(deletedObjects.get(i).object);
					}

					selectedShape = null;
					editorFrame.documentIsModified = true;
					invalidate();
					repaint();
					return;
				}

				int rgb = shape.getRGB();
				Vector<ObjectMapObject> deletedObjects = new Vector<ObjectMapObject>();
				Vector<ObjectMap> objectMaps = editorFrame.getObjectMaps();

				for (int i = 0; i < objectMaps.size(); i++)
				{
					ObjectMap objectMap = objectMaps.get(i);

					for (int j = objectMap.getObjects().size() - 1; j >= 0; j--)
					{
						ObjShapeObject object = objectMap.getObjects().get(j);

						if (object.getRGB() == rgb)
						{
							deletedObjects.add(new ObjectMapObject(objectMap, object));
						}
					}
				}

				Undo.add(new UndoDeleteAllObjects(deletedObjects));

				for (int i = 0; i < deletedObjects.size(); i++)
				{
					ObjectMapObject deletedObject = deletedObjects.get(i);

					deletedObject.objectMap.removeObject(deletedObject.object);
				}

				selectedShape = null;
				editorFrame.documentIsModified = true;
				invalidate();
				repaint();
			}
		}

		DeleteAllAction deleteAllAction = new DeleteAllAction("Delete All Objects", null, "Delete all objects of this type.");

		class DeleteAdjacentAction extends AbstractAction
		{
			private static final long serialVersionUID = 1L;

			public DeleteAdjacentAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				editorFrame.setPasteObject(false);

				ObjectMap objectMap = findObjectMap(shape);
				if (objectMap == null)
					return;

				deleteMapObjects(adjacentObjects(objectMap, shape));
			}
		}

		DeleteAdjacentAction deleteAdjacentAction = new DeleteAdjacentAction("Delete Adjacent Objects", null, "Delete adjacent objects of this type.");

		class DeleteAllAdjacentAction extends AbstractAction
		{
			private static final long serialVersionUID = 1L;

			public DeleteAllAdjacentAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				editorFrame.setPasteObject(false);

				deleteMapObjects(allAdjacentObjects(shape));
			}
		}

		DeleteAllAdjacentAction deleteAllAdjacentAction = new DeleteAllAdjacentAction("Delete All Adjacent Objects", null, "Delete all adjacent objects of this type.");

		class MoveToObjectsAction extends AbstractAction
		{
			private static final long serialVersionUID = 1L;

			public MoveToObjectsAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				editorFrame.setPasteObject(false);

				ObjectMap	shapeObjectMap = null;
				for (ObjectMap	objectMap : editorFrame.getObjectMaps())
				{
					Vector<ObjShapeObject>	objects = objectMap.getObjects();

					for (int j = 0; j < objects.size(); j++)
					{
						if (objects.elementAt(j) == shape)
						{
							shapeObjectMap = objectMap;
							break;
						}
					}
				}
				// an object that isn't in an object map (any more) has nothing to move
				if (shapeObjectMap == null)
					return;
				String name = editorFrame.getObjectColorName(shape.getRGB());
				name = uniqueGraphicObjectName(name, null);
				GraphicObject graphicObject = new GraphicObject(name, shape.getRGB(), shape.getTrackLocation());
				editorFrame.getGraphicObjects().add(graphicObject);
				Undo.add(new UndoMoveGraphicObject(editorFrame.getGraphicObjects(), graphicObject, shapeObjectMap, shape));
				shapeObjectMap.removeObject(shape);
				editorFrame.documentIsModified = true;
				redrawCircuit();
			}
		}

		MoveToObjectsAction moveToObjectsAction = new MoveToObjectsAction("Move Object To Objects", null, "Move object to Objects.");

		class MoveAllToObjectsAction extends AbstractAction
		{
			private static final long serialVersionUID = 1L;

			public MoveAllToObjectsAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				Vector<MovedObject>	movedObjects = new Vector<MovedObject>();
				java.util.Set<String>	newNames = new java.util.HashSet<String>();
				int 				rgb = shape.getRGB();

				editorFrame.setPasteObject(false);

				for (ObjectMap objectMap : editorFrame.getObjectMaps())
				{
					for (ObjShapeObject object : objectMap.getObjects())
					{
						if (rgb == object.getRGB())
						{
							// a name no graphic object (or object moved before it) uses
							String name = uniqueGraphicObjectName(editorFrame.getObjectColorName(rgb), newNames);
							newNames.add(name);
							MovedObject movedObject = new MovedObject(new GraphicObject(name, rgb, object.getTrackLocation()), new ObjectMapObject(objectMap, object));
							movedObjects.add(movedObject);
						}
					}
				}

				for (MovedObject movedObject : movedObjects)
				{
					editorFrame.getGraphicObjects().add(movedObject.newObject);
				}
				Undo.add(new UndoMoveAllGraphicObjects(editorFrame.getGraphicObjects(), movedObjects));
				for (MovedObject movedObject : movedObjects)
				{
					movedObject.oldObject.objectMap.removeObject(movedObject.oldObject.object);
				}
				editorFrame.documentIsModified = true;
				redrawCircuit();
			}
		}

		MoveAllToObjectsAction moveAllToObjectsAction = new MoveAllToObjectsAction("Move All Objects To Objects", null, "Move all objects of this type to Objects.");

		JPopupMenu menu = new JPopupMenu();
		JMenuItem itemCopy = new JMenuItem("Copy");
	    JMenuItem itemEdit = new JMenuItem("Edit");
	    JMenuItem itemEditAll = isGraphicObject ? null : new JMenuItem("Edit All");
	    JMenuItem itemDelete = new JMenuItem("Delete");
	    JMenuItem itemDeleteAll = new JMenuItem("Delete All");
	    JMenuItem itemDeleteAdjacent = isGraphicObject ? null : new JMenuItem("Delete Adjacent");
	    JMenuItem itemDeleteAllAdjacent = isGraphicObject ? null : new JMenuItem("Delete All Adjacent");
	    boolean canMoveToObjects = !isGraphicObject && editorFrame.hasGraphicObjects();
	    JMenuItem itemMoveToObjects = canMoveToObjects ? new JMenuItem("Move To Objects") : null;
	    JMenuItem itemMoveAllToObjects = canMoveToObjects ? new JMenuItem("Move To Objects") : null;

	    itemCopy.setAction(copyAction);
	    itemEdit.setAction(editAction);
	    itemDelete.setAction(deleteAction);
	    itemDeleteAll.setAction(deleteAllAction);
	    if (isGraphicObject)
	    {
	    }
	    else
	    {
	    	itemEditAll.setAction(editAllAction);
	    	itemDeleteAdjacent.setAction(deleteAdjacentAction);
	    	itemDeleteAllAdjacent.setAction(deleteAllAdjacentAction);
		    if (canMoveToObjects)
		    {
			    itemMoveToObjects.setAction(moveToObjectsAction);
			    itemMoveAllToObjects.setAction(moveAllToObjectsAction);
		    }
	    }

	    menu.add(itemCopy);
	    menu.addSeparator();
	    menu.add(itemEdit);
	    if (!isGraphicObject)
	    {
	    	menu.add(itemEditAll);
	    }
	    menu.addSeparator();
	    menu.add(itemDelete);
		menu.add(itemDeleteAll);
	    if (!isGraphicObject)
	    {
		    menu.addSeparator();
		    menu.add(itemDeleteAdjacent);
		    menu.add(itemDeleteAllAdjacent);
		    if (canMoveToObjects)
		    {
			    menu.addSeparator();
			    menu.add(itemMoveToObjects);
			    menu.add(itemMoveAllToObjects);
		    }
	    }

	    menu.addPopupMenuListener(new PopupMenuListener()
	    {
	        public void popupMenuCanceled(final PopupMenuEvent e)
	        {
	    		selectedShape = null;
	    		invalidate();
	    		repaint();
	        }
	        public void popupMenuWillBecomeInvisible(final PopupMenuEvent e)
	        {
	        }
	        public void popupMenuWillBecomeVisible(final PopupMenuEvent e)
	        {
	        }
	    });

	    menu.show(me.getComponent(), me.getX(), me.getY());
	}

	private void addNewObject(MouseEvent me)
	{
		// only Speed Dreams has graphic objects: the others only have object maps
		if (!editorFrame.hasGraphicObjects())
		{
			if (editorFrame.getObjectMaps().isEmpty() && !createObjectMap(me))
				return;
			addToObjectMap(me);
			return;
		}

		if (editorFrame.getObjectMaps().isEmpty() && editorFrame.getGraphicObjects().isEmpty())
		{
			String[] options = {"Add to ObjectMap", "Add to Objects", "Cancel"};

			int option = JOptionPane.showOptionDialog(editorFrame, "Add New Object",
					"Add New Object", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);

			if (option == 0)
			{
				if (createObjectMap(me))
					addToObjectMap(me);
			}
			else if (option == 1)
			{
				addToObjects(me);
			}
			return;
		}

		if (!editorFrame.getObjectMaps().isEmpty())
		{
			String[] options = {"Yes", "No", "Cancel"};

			int option = JOptionPane.showOptionDialog(editorFrame, "Add new object to ObjectMap?",
					"Add New Object", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);

			if (option == 0)
			{
				addToObjectMap(me);
			}
			else if (option == 1)
			{
				addToObjects(me);
			}
		}
		else // no object maps
		{
			String[] options = {"Yes", "No", "Cancel"};

			int option = JOptionPane.showOptionDialog(editorFrame, "Add new object to Objects?",
					"Add New Object", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);

			if (option == 0)
			{
				addToObjects(me);
			}
			else if (option == 1)
			{
				if (createObjectMap(me))
					addToObjectMap(me);
			}
		}
	}

	private void addToObjects(MouseEvent me)
	{
		Point2D.Double real = new Point2D.Double();
		screenToReal(me, real);

		// named after its type, made unique: the game keeps one object per name
		String name = uniqueGraphicObjectName(editorFrame.getObjectColorName(editorFrame.getCurrentObjectColor()), null);

		GraphicObject	graphicObject = new GraphicObject(name, editorFrame.getCurrentObjectColor(), real);

		TrackObjectDialog	addObjectDialog = new TrackObjectDialog(editorFrame, graphicObject, me.getXOnScreen(), me.getYOnScreen());

		addObjectDialog.setModal(true);
		addObjectDialog.setVisible(true);

		if (addObjectDialog.isChanged())
		{
			editorFrame.setCurrentObjectColor(graphicObject.getColor());
			editorFrame.getGraphicObjects().add(graphicObject);
			Undo.add(new UndoAddGraphicObject(editorFrame.getGraphicObjects(), graphicObject));
			editorFrame.setCurrentObjectGraphic(true);
			editorFrame.setCurrentObjectColor(graphicObject.getColor());
			editorFrame.documentIsModified = true;
			redrawCircuit();
			warnIfOutsideTerrain(graphicObject);
		}
	}

	/**
	 * Warns when an individual object is where trackgen makes no terrain: outside the
	 * border margin or the relief border, or in a hole (see ObjShapeTerrain). Trackgen
	 * finds no height there, so it leaves the object out, unless it's on the track.
	 */
	private void warnIfOutsideTerrain(GraphicObject object)
	{
		if (boundingRectangle == null)
			return;
		terrain.calcShape(editorFrame, boundingRectangle);
		ObjShapeTerrain.Place place = terrain.place(object.getX(), object.getY());
		if (place == ObjShapeTerrain.Place.ON || isOnTrack(object.getX(), object.getY()))
			return;
		JOptionPane.showMessageDialog(editorFrame, "Object " + object.getName() +
			(place == ObjShapeTerrain.Place.IN_HOLE ? " is inside a terrain hole" : " is outside the terrain boundary") + ".\n" +
			"Trackgen finds no terrain or track height there, so it leaves the object out.",
			"Object Outside Terrain", JOptionPane.WARNING_MESSAGE);
	}

	/** @return whether the position is on a segment's shape (trackgen uses the track's height there) */
	private boolean isOnTrack(double x, double y)
	{
		Point2D.Double point = new Point2D.Double(x, y);
		for (Segment segment : editorFrame.getTrackData().getSegments())
		{
			if (segment.contains(point))
				return true;
		}
		return false;
	}

	/**
	 * Makes object-map1.png (or uses the existing one) the first object map.
	 *
	 * @return true if there is now an object map to add objects to
	 */
	private boolean createObjectMap(MouseEvent me)
	{
		if (Double.isNaN(editorFrame.getTerrainGeneration().getBorderMargin()))
		{
			JOptionPane.showMessageDialog(editorFrame, "Setting margin to 100 meters.", "No Border Margin", JOptionPane.INFORMATION_MESSAGE);
			editorFrame.getTerrainGeneration().setBorderMargin(100);
		}

		boolean write = true;

		Path filename = Paths.get(Properties.getInstance().getPath() + sep + "object-map1.png");

		if (filename.toFile().exists())
		{
			String[] options1 = {"Overwrite", "Use Existing", "Cancel"};

			int option1 = JOptionPane.showOptionDialog(editorFrame, filename.getFileName().toString() + " already exists!",
					"Create Object Map", JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, options1, options1[0]);

			if (option1 == 1)
			{
				write = false;
			}
			else if (option1 != 0)
			{
				// Cancel, or the dialog was closed: leave the file alone
				return false;
			}
		}

		try
		{
			if (write)
			{
				int imageWidth = 1024;
				int imageHeight = (int)Math.round(1024 * (boundingRectangle.height / boundingRectangle.width));

				ObjectMap.createImage(filename, imageWidth, imageHeight);
			}

			ObjectMap	objectMap = new ObjectMap();

			objectMap.setName("map 1");
			objectMap.setObjectMap(filename.getFileName().toString());

			editorFrame.getObjectMaps().add(objectMap);
			editorFrame.documentIsModified = true;
		}
		catch (IOException ex)
		{
			JOptionPane.showMessageDialog(editorFrame, "Couldn't " + (write ? "create" : "read") + " " + filename + "\n\n" + ex.getLocalizedMessage(),
					"Create Object Map", JOptionPane.ERROR_MESSAGE);
			return false;
		}

		editorFrame.setCurrentObjectMap(0);
		return true;
	}

	private void addToObjectMap(MouseEvent me)
	{
		ObjectMap objectMap = null;
		if (editorFrame.getObjectMaps().isEmpty() && !createObjectMap(me))
			return;
		if (editorFrame.getCurrentObjectMap() < 0 || editorFrame.getCurrentObjectMap() >= editorFrame.getObjectMaps().size())
		{
			editorFrame.setCurrentObjectMap(0);
		}

		objectMap = editorFrame.getObjectMaps().get(editorFrame.getCurrentObjectMap());

		// an image that couldn't be read has no size, so objects can't be placed in it
		if (objectMap.getImageWidth() <= 0 || objectMap.getImageHeight() <= 0)
		{
			JOptionPane.showMessageDialog(editorFrame, "The object map image " + objectMap.getObjectMap() + " couldn't be read, so objects can't be added to it.",
					"Add New Object", JOptionPane.ERROR_MESSAGE);
			return;
		}

		Point2D.Double real = new Point2D.Double();
		screenToReal(me, real);

		int imageXY[] = { 0, 0 };
		realToImage(real, objectMap.getImageWidth(), objectMap.getImageHeight(), imageXY);

		ObjShapeObject	object = new ObjShapeObject(editorFrame.getObjectColorName(editorFrame.getCurrentObjectColor()), editorFrame.getCurrentObjectColor(), imageXY[0], imageXY[1]);

		object.setLocation(real);

		TrackObjectDialog	addObjectDialog = new TrackObjectDialog(editorFrame, object, me.getXOnScreen(), me.getYOnScreen());

		addObjectDialog.setModal(true);
		addObjectDialog.setVisible(true);

		if (addObjectDialog.isChanged())
		{
			ObjectMap newObjectMap = editorFrame.getObjectMaps().get(editorFrame.getCurrentObjectMap());
			if (newObjectMap != objectMap)
			{
				if (objectMap.getImageWidth() != newObjectMap.getImageWidth() ||
					objectMap.getImageHeight() != newObjectMap.getImageHeight())
				{
					// convert location to image coordinates
					realToImage(real, newObjectMap.getImageWidth(), newObjectMap.getImageHeight(), imageXY);
					object.setImageX(imageXY[0]);
					object.setImageY(imageXY[1]);
				}
			}
			newObjectMap.addObject(object);
			Undo.add(new UndoAddObject(newObjectMap, object));
			editorFrame.setCurrentObjectGraphic(false);
			editorFrame.setCurrentObjectColor(object.getRGB());
			editorFrame.documentIsModified = true;
			redrawCircuit();
		}
	}

	/**
	 * The area an object map covers, like trackgen: the track's bounds plus the
	 * terrain border margin (100 m when the track doesn't set one, as in trackgen).
	 */
	private Rectangle2D.Double objectMapArea()
	{
		double border = editorFrame.getTrackData().getGraphic().getTerrainGeneration().getBorderMargin();
		if (Double.isNaN(border))
			border = 100;
		return new Rectangle2D.Double(boundingRectangle.getMinX() - border,
									  boundingRectangle.getMinY() - border,
									  boundingRectangle.getWidth() + (border * 2),
									  boundingRectangle.getHeight() + (border * 2));
	}

	/**
	 * The object map pixel for a track position: the inverse of imageToReal, kept
	 * inside the image so an object near the edge isn't lost when the image is written.
	 */
	private void realToImage(Point2D.Double real, int imageWidth, int imageHeight, int imageXY[])
	{
		Rectangle2D.Double rect = objectMapArea();
		int column = (int) Math.round((real.x - rect.x) * imageWidth / rect.width);
		int row = (int) Math.round((real.y - rect.y) * imageHeight / rect.height);
		imageXY[0] = Math.max(0, Math.min(imageWidth - 1, column));
		imageXY[1] = Math.max(0, Math.min(imageHeight - 1, imageHeight - 1 - row));
	}

	/**
	 * The track position of an object map pixel, as trackgen places it: the game reads
	 * the image bottom row first, so pixel row imageY is row (height - 1 - imageY) up
	 * from the bottom of the area, and each pixel is placed at its low corner.
	 */
	public void imageToReal(int imageX, int imageY, int imageWidth, int imageHeight, Point2D.Double real)
	{
		Rectangle2D.Double rect = objectMapArea();
		double widthScale = rect.getWidth() / imageWidth;
		double heightScale = rect.getHeight() / imageHeight;

		real.x = rect.getMinX() + (imageX * widthScale);
		real.y = rect.getMinY() + ((imageHeight - 1 - imageY) * heightScale);
	}

	private void noObjectSelected(MouseEvent me)
	{
		class AddNewAction extends AbstractAction
		{
			private static final long serialVersionUID = 1L;

			public AddNewAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				editorFrame.setPasteObject(false);

				addNewObject(me);
			}
		}

		AddNewAction addNewAction = new AddNewAction("Add New Object", null, "Add a new object.");

		class PasteAction extends AbstractAction
		{
			private static final long serialVersionUID = 1L;

			public PasteAction(String text, ImageIcon icon, String desc)
			{
				super(text, icon);
				putValue(SHORT_DESCRIPTION, desc);
			}
			public void actionPerformed(ActionEvent e)
			{
				Point2D.Double real = new Point2D.Double();
				screenToReal(me, real);

				if (editorFrame.isCurrentObjectGraphic())
				{
					// named after its type, made unique: the game keeps one object per name
					String name = uniqueGraphicObjectName(editorFrame.getObjectColorName(editorFrame.getCurrentObjectColor()), null);

					GraphicObject	object = new GraphicObject(name, editorFrame.getCurrentObjectColor(), real);
					editorFrame.getGraphicObjects().add(object);
					Undo.add(new UndoAddGraphicObject(editorFrame.getGraphicObjects(), object));
					editorFrame.documentIsModified = true;
					redrawCircuit();
					warnIfOutsideTerrain(object);
					return;
				}
				else
				{
					ObjectMap objectMap = currentObjectMapToAddTo();
					if (objectMap == null)
						return;

					int imageXY[] = { 0, 0 };
					realToImage(real, objectMap.getImageWidth(), objectMap.getImageHeight(), imageXY);

					ObjShapeObject	object = new ObjShapeObject(editorFrame.getObjectColorName(editorFrame.getCurrentObjectColor()), editorFrame.getCurrentObjectColor(), imageXY[0], imageXY[1]);

					objectMap.addObject(object);
					Undo.add(new UndoAddObject(objectMap, object));
				}

				editorFrame.documentIsModified = true;
				redrawCircuit();
			}
		}

		if (me.isControlDown() && editorFrame.getCurrentObjectColor() != 0)
		{
			Point2D.Double real = new Point2D.Double();
			screenToReal(me, real);

			if (editorFrame.isCurrentObjectGraphic())
			{
				// named after its type, made unique: the game keeps one object per name
				String name = uniqueGraphicObjectName(editorFrame.getObjectColorName(editorFrame.getCurrentObjectColor()), null);

				GraphicObject	object = new GraphicObject(name, editorFrame.getCurrentObjectColor(), real);
				editorFrame.getGraphicObjects().add(object);
				Undo.add(new UndoAddGraphicObject(editorFrame.getGraphicObjects(), object));
				editorFrame.setCurrentObjectColor(object.getColor());
				editorFrame.documentIsModified = true;
				redrawCircuit();
				warnIfOutsideTerrain(object);
				return;
			}
			else if (editorFrame.getCurrentObjectMap() != -1)
			{
				ObjectMap objectMap = currentObjectMapToAddTo();
				if (objectMap == null)
					return;

				int imageXY[] = { 0, 0 };
				realToImage(real, objectMap.getImageWidth(), objectMap.getImageHeight(), imageXY);

				ObjShapeObject	object = new ObjShapeObject(editorFrame.getObjectColorName(editorFrame.getCurrentObjectColor()), editorFrame.getCurrentObjectColor(), imageXY[0], imageXY[1]);

				objectMap.addObject(object);
				Undo.add(new UndoAddObject(objectMap, object));
				editorFrame.setCurrentObjectColor(object.getRGB());
				editorFrame.documentIsModified = true;
				redrawCircuit();
				return;
			}
		}

		PasteAction pasteAction = new PasteAction("Paste Object", null, "Paste object.");

		JPopupMenu menu = new JPopupMenu();

	    JMenuItem item1 = new JMenuItem("AddNew");

	    item1.setAction(addNewAction);

	    menu.add(item1);

		if (editorFrame.isPasteObject())
		{
		    JMenuItem item2 = new JMenuItem("Paste");

		    item2.setAction(pasteAction);

		    menu.add(item2);
		}

		selectedShape = null;
		invalidate();
		repaint();

		menu.show(me.getComponent(), me.getX(), me.getY());
	}

	/* (non-Javadoc)
	 * @see java.awt.event.WindowListener#windowActivated(java.awt.event.WindowEvent)
	 */
	public void windowActivated(WindowEvent e)
	{
		// TODO Auto-generated method stub

	}

	/* (non-Javadoc)
	 * @see java.awt.event.WindowListener#windowClosed(java.awt.event.WindowEvent)
	 */
	public void windowClosed(WindowEvent e)
	{
		//System.out.println("JDialog is closing");
		this.selectedShape = null;
		this.redrawCircuit();
	}

	/* (non-Javadoc)
	 * @see java.awt.event.WindowListener#windowClosing(java.awt.event.WindowEvent)
	 */
	public void windowClosing(WindowEvent e)
	{
		// TODO Auto-generated method stub

	}

	/* (non-Javadoc)
	 * @see java.awt.event.WindowListener#windowDeactivated(java.awt.event.WindowEvent)
	 */
	public void windowDeactivated(WindowEvent e)
	{
		// TODO Auto-generated method stub

	}

	/* (non-Javadoc)
	 * @see java.awt.event.WindowListener#windowDeiconified(java.awt.event.WindowEvent)
	 */
	public void windowDeiconified(WindowEvent e)
	{
		// TODO Auto-generated method stub

	}

	/* (non-Javadoc)
	 * @see java.awt.event.WindowListener#windowIconified(java.awt.event.WindowEvent)
	 */
	public void windowIconified(WindowEvent e)
	{
		// TODO Auto-generated method stub

	}

	/* (non-Javadoc)
	 * @see java.awt.event.WindowListener#windowOpened(java.awt.event.WindowEvent)
	 */
	public void windowOpened(WindowEvent e)
	{
		// TODO Auto-generated method stub

	}
}
