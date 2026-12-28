/*
 *   TrackLoader.java
 *
 *    This file is part of the track editor.
 *
 *    The track editor is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    The track editor is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 */
package utils.check;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Vector;

import org.jdom2.JDOMException;

import plugin.torcs.XmlReader;
import plugin.torcs.XmlWriter;
import utils.GameType;
import utils.Properties;
import utils.TrackData;
import utils.circuit.ObjShapeObject;
import utils.circuit.ObjectMap;
import utils.circuit.Segment;
import utils.circuit.Surface;
import utils.circuit.TrackObject;

/**
 * Reads a track file into a track, as the editor opens it, without a window:
 * the file, then what saving won't keep from it and the values it changes,
 * which Check lists. The editor asks what to do in between (a version 5 track
 * for TORCS); load reads a track for checking without the editor.
 */
public class TrackLoader
{
	private static final String	sep	= System.getProperty("file.separator");

	private final TrackContext	trackContext;
	private final ReadNotices	notices;
	private XmlReader			xmlReader	= null;

	/**
	 * @param trackContext the track to read into: its track data, new for the file,
	 *        and the game and default objects it is read with
	 * @param notices where the problems the user has to know at once go
	 */
	public TrackLoader(TrackContext trackContext, ReadNotices notices)
	{
		this.trackContext = trackContext;
		this.notices = notices;
	}

	/**
	 * Reads the file into the track data, naming the object maps' objects.
	 *
	 * @return the values the game reads differently than they are written, to tell
	 *         the user about
	 */
	public List<String> read(File file) throws JDOMException, IOException
	{
		xmlReader = new XmlReader(trackContext, notices);
		xmlReader.readXml(file.getAbsolutePath());

		Vector<ObjectMap> objectMaps = trackContext.getTrackData().getObjectMaps();
		for (int i = 0; i < objectMaps.size(); i++)
		{
			Vector<ObjShapeObject> objects = objectMaps.get(i).getObjects();

			for (int j = 0; j < objects.size(); j++)
			{
				objects.get(j).setName(objectColorName(trackContext, objects.get(j).getRGB()));
			}
		}
		return xmlReader.getWarnings();
	}

	/**
	 * Keeps what saving won't keep from the file just read, and the values it
	 * changes, in the track data for Check (see TrackData.getUnusedKeys), as saving
	 * the track would write it now.
	 */
	public void findSavingChanges()
	{
		// what saving won't keep from the file, and the values it changes (shown
		// when the track was read too), for the Check dialog, in file order
		// with where each message is from, so the Check dialog can show it
		java.util.Map<String, String> paths = new java.util.HashMap<String, String>();
		List<String> unusedKeys = findUnusedKeys(paths);
		for (String warning : xmlReader.getValueWarnings())
		{
			String message = warning.startsWith("line ") ? "Line " + warning.substring("line ".length()) : warning;
			unusedKeys.add(message);
			if (xmlReader.getWarningPath(warning) != null)
				paths.put(message, xmlReader.getWarningPath(warning));
			addFileText(warning);
		}
		Collections.sort(unusedKeys, Comparator.comparingInt(TrackLoader::messageLine));
		trackContext.getTrackData().setUnusedKeys(unusedKeys);
		trackContext.getTrackData().setUnusedKeyPaths(paths);
		// the segment or item each is in, for Check to find after it's renamed
		java.util.Map<String, Object> items = new java.util.HashMap<String, Object>();
		for (java.util.Map.Entry<String, String> entry : paths.entrySet())
		{
			Object item = pathItem(trackContext.getTrackData(), entry.getValue());
			if (item != null)
				items.put(entry.getKey(), item);
		}
		trackContext.getTrackData().setUnusedKeyItems(items);
	}

	/**
	 * Reads a track for checking, as the editor opens it without its project: the
	 * game's default surfaces and objects, then the track. A version 5 track isn't
	 * converted for TORCS, as the editor offers to; a notice says so.
	 *
	 * @param game the game the track is read for
	 * @param dataDirectory the game's data directory, or null
	 * @param localDirectory Speed Dreams' local directory, or null for its standard
	 *        one (see TrackFolders.localDirectory)
	 * @param notices where the problems the user has to know at once go
	 * @return the track, ready to check (see TrackChecker)
	 */
	public static LoadedTrack load(File file, GameType game, String dataDirectory, String localDirectory, ReadNotices notices)
		throws JDOMException, IOException
	{
		// like the game, a track in a data folder's tracks folder uses that data folder
		String own = TrackFolders.dataDirectoryOf(file.getAbsoluteFile().getParentFile());
		LoadedTrack settings = new LoadedTrack(game, own != null ? own : dataDirectory, TrackFolders.localDirectory(game, localDirectory));
		readDefaults(settings, notices);
		return load(file, settings, notices);
	}

	/**
	 * Reads the game's default surfaces and objects into the track's, to read them
	 * once for many tracks (see load).
	 */
	public static void readDefaults(LoadedTrack track, ReadNotices notices)
	{
		readDefaultSurfaces(track, track.getDataDirectory(), track.getDefaultSurfaces(), notices);
		readDefaultObjects(track, track.getDataDirectory(), track.getDefaultObjects(), notices);
	}

	/**
	 * Reads a track for checking, as the other load does, with the game, directories,
	 * default surfaces and objects and settings of another track, read once for
	 * many tracks (see readDefaults).
	 *
	 * @param settings the game, directories, default surfaces and objects and
	 *        settings: it isn't changed
	 */
	public static LoadedTrack load(File file, LoadedTrack settings, ReadNotices notices) throws JDOMException, IOException
	{
		GameType game = settings.getGameType();
		// no project: like importing a track file, the settings start new
		Properties properties = new Properties();
		properties.setPath(file.getAbsoluteFile().getParent());
		Properties.setInstance(properties);

		LoadedTrack track = new LoadedTrack(game, settings.getDataDirectory(), settings.getLocalDirectory());
		track.getDefaultSurfaces().addAll(settings.getDefaultSurfaces());
		track.getDefaultObjects().addAll(settings.getDefaultObjects());
		track.setCheckDefaultObjects(settings.getCheckDefaultObjects());
		track.setVariableBorderWidthPreference(settings.getVariableBorderWidthPreference());

		track.setTrackData(new TrackData());
		TrackLoader loader = new TrackLoader(track, notices);
		track.setNumberWarnings(loader.read(file));
		if (game == GameType.TORCS && track.getTrackData().getHeader().getVersion() == 5)
		{
			notices.notice("Track Version", file.getName() + " is a version 5 track. TORCS can't load version 5 tracks: "
				+ "the editor offers to convert it to version 4.", false);
		}
		loader.findSavingChanges();
		return track;
	}

	/**
	 * @return why the game's default surfaces or objects couldn't be read: for a
	 *         file that isn't there, what's wrong with the data folder, and the one
	 *         that was likely meant (see TrackFolders.dataFolderProblem); else why
	 *         reading it failed, naming it from the data folder
	 */
	static String defaultsProblem(String dataDirectory, String fileName, Exception e)
	{
		File file = new File(fileName);
		if (!file.isFile())
		{
			TrackFolders.DataFolderProblem problem = TrackFolders.dataFolderProblem(new File(dataDirectory));
			if (problem != null)
				return problem.text + (problem.suggestion == null ? "" : " Use " + problem.suggestion + " as the data folder.");
		}
		String name = "data" + sep + "tracks" + sep + file.getName();
		String message = e.getLocalizedMessage();
		// a fault in the file: XmlReader names it by its path first
		if (message != null && message.startsWith(fileName + " : "))
			return name + " in the data folder " + dataDirectory + " : " + message.substring(fileName.length() + 3);
		return name + " in the data folder " + dataDirectory + " : " + utils.FileProblem.reason(e, file.toPath(), false);
	}

	/**
	 * Reads the game's default surfaces (data/tracks/surfaces.xml in its data
	 * directory) into the vector, when the data directory is set.
	 */
	public static void readDefaultSurfaces(TrackContext trackContext, String dataDirectory, Vector<Surface> surfaces, ReadNotices notices)
	{
		if (dataDirectory != null && !dataDirectory.isEmpty())
		{
			String defaultSurfaceFile = dataDirectory + sep + "data" + sep + "tracks" + sep + "surfaces.xml";
			try
			{
				XmlReader xmlreader = new XmlReader(trackContext, notices);
				xmlreader.readDefaultSurfaces(defaultSurfaceFile, surfaces);
			}
			catch (Exception e)
			{
				notices.notice("Opening Default Surfaces", defaultsProblem(dataDirectory, defaultSurfaceFile, e), true);
			}
		}
	}

	/**
	 * Reads the game's default objects (data/tracks/objects.xml in its data
	 * directory) into the vector, when the data directory is set.
	 */
	public static void readDefaultObjects(TrackContext trackContext, String dataDirectory, Vector<TrackObject> objects, ReadNotices notices)
	{
		if (dataDirectory != null && !dataDirectory.isEmpty())
		{
			String defaultObjectFile = dataDirectory + sep + "data" + sep + "tracks" + sep + "objects.xml";
			try
			{
				XmlReader xmlreader = new XmlReader(trackContext, notices);
				xmlreader.readDefaultObjects(defaultObjectFile, objects);
			}
			catch (Exception e)
			{
				// a data folder without either file: the default surfaces' message says what's wrong
				if (new File(defaultObjectFile).isFile()
					|| new File(dataDirectory + sep + "data" + sep + "tracks" + sep + "surfaces.xml").isFile())
					notices.notice("Opening Default Objects", defaultsProblem(dataDirectory, defaultObjectFile, e), true);
			}
		}
	}

	/**
	 * @return the name of the track's object, or else the default object, an object
	 *         map's color stands for, or null
	 */
	public static String objectColorName(TrackContext trackContext, int rgb)
	{
		Vector<TrackObject>	trackObjects = trackContext.getTrackData().getTrackObjects();
		Vector<TrackObject>	defaultObjects = trackContext.getDefaultObjects();

		for (int i = 0; i < trackObjects.size(); i++)
		{
			if (trackObjects.get(i).getColor() == rgb)
			{
				return trackObjects.get(i).getName();
			}
		}

		for (int i = 0; i < defaultObjects.size(); i++)
		{
			if (defaultObjects.get(i).getColor() == rgb)
			{
				return defaultObjects.get(i).getName();
			}
		}

		return null;
	}

	/**
	 * @return the keys and sections in the file just read that saving won't keep, as
	 *         messages: the ones the editor doesn't read (or skips, like the game), and
	 *         the ones it reads that it doesn't write for this game (the game doesn't
	 *         use them); and the ones saving keeps that the game doesn't read (see
	 *         GameKeys), once for each place in the file (see NotRead)
	 * @param paths gets the path in the file of what each message is about
	 */
	private List<String> findUnusedKeys(java.util.Map<String, String> paths)
	{
		GameType game = trackContext.getGameType();
		List<String> messages = new ArrayList<String>();
		for (XmlReader.FileKey key : xmlReader.getUnreadKeys())
		{
			String what = key.section ? "section " + key.path + " (" + key.keys + (key.keys == 1 ? " key" : " keys") + ")" : key.path;
			String message;
			if ("attstr".equals(key.wrongType))
				message = lineText(key) + what + " is text (attstr) but is read as a number (attnum), so the game doesn't use it and saving removes it";
			else if ("attnum".equals(key.wrongType))
				message = lineText(key) + what + " is a number (attnum) but is read as text (attstr), so the game doesn't use it and saving removes it";
			else if (key.reason != null)
				message = lineText(key) + what + ": " + key.reason;
			else if (GameKeys.unread(game, key.names, key.section) < 0)
				message = lineText(key) + what + ": the editor doesn't read it, so saving removes it, though " + game.getName() + " reads that name";
			else
				message = lineText(key) + what + ": neither the editor nor " + game.getName() + " reads it, so saving removes it";
			messages.add(message);
			paths.put(message, key.path);
		}
		try
		{
			java.util.Set<String> written = XmlReader.getKeyPaths(new XmlWriter(trackContext).getDocument(""));
			// what saving keeps that the game doesn't read, by its place
			java.util.Map<String, NotRead> notRead = new java.util.LinkedHashMap<String, NotRead>();
			for (XmlReader.FileKey key : xmlReader.getReadKeys())
			{
				if (!written.contains(key.path) && !writtenAsOther(key.path, written))
				{
					String message = lineText(key) + key.path + ": " + game.getName() + " doesn't use it, so saving for " +
						game.getShortName() + " removes it";
					messages.add(message);
					paths.put(message, key.path);
				}
				else if (written.contains(key.path))
				{
					// the editor's own keys aren't the game's
					int unread = GameKeys.unread(game, key.names, false);
					if (unread < 0 || GameKeys.isEditors(key.names))
						continue;
					String place = NotRead.place(key.names, unread);
					NotRead item = notRead.get(place);
					if (item == null)
						notRead.put(place, new NotRead(key.names, key.lines, unread));
					else
						item.add(key.names, unread);
				}
			}
			for (NotRead item : notRead.values())
			{
				String message = item.message(game);
				messages.add(message);
				paths.put(message, item.path);
			}
		}
		catch (Exception e)
		{
			// only this part of the check is lost
			e.printStackTrace();
		}
		return messages;
	}

	/**
	 * The keys saving keeps whose names the game doesn't read in a place of the file
	 * (a section, or such a section of each item of a list, like the surfaces), or the
	 * sections with such a name there and the keys in them: the first one, the other
	 * names, and how many there are
	 */
	static final class NotRead
	{
		final boolean					section;
		final int						line;
		final String					path;
		final String					first;
		// the keys' names after the first one's, in file order
		final java.util.Set<String>		names		= new java.util.LinkedHashSet<String>();
		// the sections (for sections), each as its names (a name can have a slash)
		final java.util.Set<String>		sections	= new java.util.HashSet<String>();
		int								keys;

		/**
		 * @param names a key's names (see XmlReader.FileKey)
		 * @param lines their lines
		 * @param unread the first of them the game doesn't read
		 */
		NotRead(List<String> names, int[] lines, int unread)
		{
			section = unread < names.size() - 1;
			line = lines[unread];
			path = String.join("/", names.subList(0, unread + 1));
			first = names.get(unread);
			add(names, unread);
		}

		/**
		 * @return the place of the file of what's at unread in the key's names, the same
		 *         for each item of a list: "key Surfaces/*" for a surface's key,
		 *         "section Main Track/Track Segments/* /Foo" for a segment's section
		 */
		static String place(List<String> names, int unread)
		{
			boolean section = unread < names.size() - 1;
			List<String> place = new ArrayList<String>();
			for (int i = 0; i < (section ? unread + 1 : unread); i++)
				place.add(GameKeys.isListItem(names, i, false) ? "*" : names.get(i));
			return (section ? "section " : "key ") + place;
		}

		void add(List<String> names, int unread)
		{
			if (!section && !names.get(unread).equals(first))
				this.names.add(names.get(unread));
			sections.add(names.subList(0, unread + 1).toString());
			keys++;
		}

		/**
		 * @return what it says: "Line 6: Surfaces/road/color R1, color G1 and color B1 (12
		 *         keys in all): Speed Dreams doesn't read them; saving keeps them", or for
		 *         sections "section Georeference (4 keys): ...", "section Main
		 *         Track/Track Segments/front/Foo (12 keys in 3 sections): ..."
		 */
		String message(GameType game)
		{
			String what;
			if (section)
				what = "section " + path + " (" + keys + (keys == 1 ? " key" : " keys")
					+ (sections.size() > 1 ? " in " + sections.size() + " sections" : "") + ")";
			else
			{
				what = path;
				int i = 0;
				for (String name : names)
					what += (++i == names.size() ? " and " : ", ") + name;
				if (keys > names.size() + 1)
					what += " (" + keys + " keys in all)";
			}
			int count = section ? sections.size() : keys;
			return (line > 0 ? "Line " + line + ": " : "") + what + ": " + game.getName() + " doesn't read "
				+ (count == 1 ? "it; saving keeps it" : "them; saving keeps them");
		}
	}

	/**
	 * @return whether the writer keeps the key under another name in its section: a
	 *         side's equal start and end widths become "width", and a border's equal
	 *         start and end heights "height" (and a TORCS end width
	 *         "width" can become "end width"), and the pits' "type" of some TORCS tracks
	 *         becomes "pit style", and a curve's end radius equal to its start radius
	 *         is left out
	 */
	private static boolean writtenAsOther(String path, java.util.Set<String> written)
	{
		int slash = path.lastIndexOf('/');
		if (slash < 0)
			return false;
		String section = path.substring(0, slash + 1);
		String name = path.substring(slash + 1);
		String[] others;
		switch (name)
		{
		case "start width":
		case "end width":
			others = new String[] {"width"};
			break;
		case "width":
			others = new String[] {"start width", "end width"};
			break;
		case "start height":
		case "end height":
			others = new String[] {"height"};
			break;
		case "height":
			others = new String[] {"start height", "end height"};
			break;
		case "type":
			others = section.endsWith("Pits/") ? new String[] {"pit style"} : new String[0];
			break;
		case "end radius":
			// left out when it's the start radius, which the game uses then
			others = new String[] {"radius"};
			break;
		default:
			others = new String[0];
		}
		for (String other : others)
		{
			if (written.contains(section + other))
				return true;
		}
		return false;
	}

	// the sections of the editor's lists whose items keep the file's text, longer first
	private static final String[]	LISTS	= { "Track Lights", "Cameras/list", "Cameras", "Surfaces/List", "Surfaces", "Objects", "Sectors" };

	/** @return the items of one of LISTS */
	static java.util.List<?> listItems(TrackData trackData, String list)
	{
		switch (list)
		{
		case "Track Lights":
			return trackData.getTrackLights();
		case "Cameras/list":
		case "Cameras":
			return trackData.getCameras();
		case "Surfaces/List":
		case "Surfaces":
			return trackData.getSurfaces();
		case "Objects":
			return trackData.getObjects();
		default:
			return trackData.getSectors();
		}
	}

	/** @return the name of an item of one of LISTS */
	static String itemName(Object item)
	{
		return item instanceof utils.circuit.TrackLight ? ((utils.circuit.TrackLight) item).getName()
			: item instanceof utils.circuit.Camera ? ((utils.circuit.Camera) item).getName()
			: item instanceof utils.circuit.Surface ? ((utils.circuit.Surface) item).getName()
			: item instanceof utils.circuit.TrackObject ? ((utils.circuit.TrackObject) item).getName()
			: item instanceof utils.circuit.Sector ? ((utils.circuit.Sector) item).getName() : null;
	}

	/**
	 * @return the item of a list with the name, the first as the game finds it, or
	 *         null: its values' text stays with it when it's renamed (see
	 *         TrackData.getKeyFileText)
	 */
	private static Object listItem(TrackData trackData, String list, String name)
	{
		for (Object item : listItems(trackData, list))
		{
			if (name.equals(itemName(item)))
				return item;
		}
		return null;
	}

	/**
	 * @return the segment (the first with the name) or item of one of LISTS a key's
	 *         path in the file is in, null for none
	 */
	private static Object pathItem(TrackData trackData, String path)
	{
		String[] place = TrackData.segmentPlace(path);
		if (place != null)
			return trackData.getSegments().getSegmentFromName(place[0]);
		for (String list : LISTS)
		{
			if (!path.startsWith(list + "/"))
				continue;
			String rest = path.substring(list.length() + 1);
			int slash = rest.indexOf('/');
			return slash <= 0 ? null : listItem(trackData, list, rest.substring(0, slash));
		}
		return null;
	}

	/**
	 * Keeps a value the file has as text the game reads as another number, for the
	 * segment dialog or the Properties dialog to show (see TrackData.FileText).
	 */
	private void addFileText(String warning)
	{
		TrackData trackData = trackContext.getTrackData();
		String text = xmlReader.getWarningText(warning);
		String path = xmlReader.getWarningPath(warning);
		String[] place = TrackData.segmentPlace(path);
		if (text == null)
			return;
		String message = warning.replaceFirst("^line \\d+: ", "");
		if (place == null)
		{
			// outside the segments, with the number the game reads (a field showing
			// another number, in another unit, doesn't show it): in a light by the
			// light (the first with its name, as the game finds it), else by its path
			if (path == null)
				return;
			TrackData.FileText fileText = new TrackData.FileText(text, plugin.torcs.GfParmNumbers.parse(text, new boolean[1]), message);
			for (String list : LISTS)
			{
				if (!path.startsWith(list + "/"))
					continue;
				String rest = path.substring(list.length() + 1);
				int slash = rest.indexOf('/');
				Object item = slash <= 0 ? null : listItem(trackData, list, rest.substring(0, slash));
				if (item != null)
				{
					trackData.addKeyFileText(item, rest.substring(slash + 1), fileText);
					return;
				}
				break;
			}
			trackData.addKeyFileText(null, path, fileText);
			return;
		}
		if (place.length < 3)
			return;
		Segment segment = trackData.getSegments().getSegmentFromName(place[0]);
		if (segment == null)
			return;
		for (int i = 2; i < place.length; i++)
		{
			String field = place[i];
			int slash = field.indexOf('/');
			Object owner = slash < 0 ? segment : field.startsWith("Left/") ? segment.getLeft() : segment.getRight();
			try
			{
				Object value = owner.getClass().getMethod("get" + field.substring(slash + 1)).invoke(owner);
				trackData.addFileText(segment, field, new TrackData.FileText(text, ((Number) value).doubleValue(), message));
			}
			catch (Exception e)
			{
				// a field the segment doesn't have (an arc on a straight)
			}
		}
	}

	private static String lineText(XmlReader.FileKey key)
	{
		return key.line > 0 ? "Line " + key.line + ": " : "";
	}

	/** @return the line a message starting with lineText is about, after all lines if none */
	private static int messageLine(String message)
	{
		java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("^Line (\\d+): ").matcher(message);
		return matcher.find() ? Integer.parseInt(matcher.group(1)) : Integer.MAX_VALUE;
	}
}
