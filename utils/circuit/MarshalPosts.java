package utils.circuit;

import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Vector;

import utils.check.TrackContext;
import utils.undo.UndoInterface;

/**
 * OpenStreetMap's marshal posts as the track's objects, placed one by one
 * (Terrain Generation's Objects), of one object type: Speed Dreams', and CSR's,
 * experimental (CSR doesn't build them yet).
 */
public final class MarshalPosts
{
	/** the object type's name, and the comment its objects placed from OpenStreetMap have */
	public static final String	TYPE		= "marshal post";
	public static final String	COMMENT		= "OpenStreetMap marshal post";
	/** the object type's 3D model, and its color when no other type has it */
	public static final String	MODEL		= "marshal-post.ac";
	public static final int		COLOR		= 0xF28C28;
	/** the way the game turns the object: to face the track */
	public static final String	ORIENTATION	= "track";

	private MarshalPosts()
	{
	}

	/**
	 * Places an object at each marshal post, of the marshal post type (added when
	 * the track has none): the ones placed from OpenStreetMap before are replaced,
	 * the ones placed by hand stay.
	 *
	 * @param xy where each is, in the editor's frame
	 * @param labels each one's number or name, null for neither
	 * @return the undo step, null when nothing changed
	 */
	public static UndoInterface place(TrackContext trackContext, List<double[]> xy, List<String> labels)
	{
		Vector<TrackObject> types = trackContext.getTrackData().getObjects();
		Vector<GraphicObject> objects = trackContext.getGraphicObjects();
		if (types == null || objects == null)
			return null;
		final List<TrackObject> typesBefore = new ArrayList<TrackObject>(types);
		final List<GraphicObject> objectsBefore = new ArrayList<GraphicObject>(objects);

		TrackObject type = type(trackContext);
		if (type == null)
		{
			type = new TrackObject();
			type.setName(TYPE);
			type.setObject(MODEL);
			type.setColor(freeColor(trackContext));
			type.setOrientationType(ORIENTATION);
			type.setComment("placed at OpenStreetMap's marshal posts (Import features)");
			types.add(type);
		}
		int color = type.getColor();
		// the ones placed from OpenStreetMap before
		for (int i = objects.size() - 1; i >= 0; i--)
			if (objects.get(i).getColor() == color && COMMENT.equals(objects.get(i).getComment()))
				objects.remove(i);
		Set<String> names = new HashSet<String>();
		for (GraphicObject o : objects)
			names.add(o.getName());
		for (int i = 0; i < xy.size(); i++)
		{
			String label = labels.get(i);
			label = label == null ? "" : label.trim();
			// a name that says it's a post as it is ("Post 4"), a number after the type's name
			String base = label.toLowerCase(java.util.Locale.ROOT).contains("post") ? label : TYPE + " " + (label.isEmpty() ? Integer.toString(i + 1) : label);
			String name = base;
			for (int n = 2; names.contains(name); n++)
				name = base + " (" + n + ")";
			names.add(name);
			GraphicObject object = new GraphicObject(name, color, new Point2D.Double(xy.get(i)[0], xy.get(i)[1]));
			object.setComment(COMMENT);
			objects.add(object);
		}
		if (typesBefore.equals(types) && sameObjects(objectsBefore, objects))
			return null;
		final List<TrackObject> typesAfter = new ArrayList<TrackObject>(types);
		final List<GraphicObject> objectsAfter = new ArrayList<GraphicObject>(objects);
		return new UndoInterface()
		{
			@Override
			public String getDescription()
			{
				return "placing OpenStreetMap's marshal posts as objects";
			}

			@Override
			public void undo()
			{
				types.clear();
				types.addAll(typesBefore);
				objects.clear();
				objects.addAll(objectsBefore);
			}

			@Override
			public void redo()
			{
				types.clear();
				types.addAll(typesAfter);
				objects.clear();
				objects.addAll(objectsAfter);
			}
		};
	}

	/** @return the track's marshal post object type, or null */
	public static TrackObject type(TrackContext trackContext)
	{
		Vector<TrackObject> types = trackContext.getTrackData().getObjects();
		if (types != null)
			for (TrackObject t : types)
				if (TYPE.equals(t.getName()))
					return t;
		return null;
	}

	/** @return COLOR, or the next one no other object type (the track's or the game's) has */
	private static int freeColor(TrackContext trackContext)
	{
		Set<Integer> used = new HashSet<Integer>();
		for (List<TrackObject> list : new List[] { trackContext.getTrackData().getObjects(), trackContext.getDefaultObjects() })
			if (list != null)
				for (TrackObject t : list)
					used.add(t.getColor() & 0xFFFFFF);
		int color = COLOR;
		while (used.contains(color))
			color = (color + 1) & 0xFFFFFF;
		return color;
	}

	/** @return whether the two hold the same objects at the same places, by name */
	private static boolean sameObjects(List<GraphicObject> a, List<GraphicObject> b)
	{
		if (a.size() != b.size())
			return false;
		for (int i = 0; i < a.size(); i++)
		{
			GraphicObject p = a.get(i), q = b.get(i);
			if (!p.getName().equals(q.getName()) || p.getColor() != q.getColor() || p.getX() != q.getX() || p.getY() != q.getY())
				return false;
		}
		return true;
	}
}
