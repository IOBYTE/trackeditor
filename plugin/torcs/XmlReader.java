/*
 *   XmlReader.java
 *   Created on 24 ??? 2005
 *
 *    The XmlReader.java is part of TrackEditor-0.6.0.
 *
 *    TrackEditor-0.6.0 is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    TrackEditor-0.6.0 is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 *
 *    You should have received a copy of the GNU General Public License
 *    along with TrackEditor-0.6.0; if not, write to the Free Software
 *    Foundation, Inc., 59 Temple Place, Suite 330, Boston, MA  02111-1307  USA
 */
package plugin.torcs;

import java.awt.geom.Point2D;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.List;
import java.util.Vector;

import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.JDOMException;
import org.jdom2.located.LocatedElement;
import org.jdom2.located.LocatedJDOMFactory;
import org.jdom2.input.SAXBuilder;
import org.xml.sax.InputSource;

import utils.DoubleValue;
import utils.GameType;
import utils.Properties;
import utils.SegmentVector;
import utils.check.ReadNotices;
import utils.check.TrackContext;
import utils.circuit.Camera;
import utils.circuit.Curve;
import utils.circuit.EnvironmentMapping;
import utils.circuit.Georeference;
import utils.circuit.Graphic;
import utils.circuit.GraphicObject;
import utils.circuit.LocalInfo;
import utils.circuit.MainTrack;
import utils.circuit.Segment;
import utils.circuit.SegmentSide;
import utils.circuit.StartingGrid;
import utils.circuit.Straight;
import utils.circuit.Surface;
import utils.circuit.TrackLight;
import utils.circuit.TrackObject;
import utils.circuit.ObjectMap;
import utils.circuit.Sector;

/**
 * @author Charalampos Alexopoulos
 *
 * TODO To change the template for this generated type comment go to Window -
 * Preferences - Java - Code Style - Code Templates
 */
public class XmlReader
{
	/**
	 * @return the line of the file the element is on (where its start tag ends),
	 *         0 if it wasn't read from a file
	 */
	private static int lineOf(Element e)
	{
		return e instanceof LocatedElement ? ((LocatedElement) e).getLine() : 0;
	}

	private TrackContext	trackContext = null;
	// where the problems the user has to know at once go
	private ReadNotices		notices = null;
	private List<String>	warnings	= new java.util.ArrayList<String>();
	// the elements the editor read, to find what it didn't (see getUnreadKeys)
	private final java.util.Set<Element>	read		=
		java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Element, Boolean>());
	// the keys read as the type they are (attnum or attstr), and the ones the editor
	// tried to read as the other type: the game doesn't read those either
	private final java.util.Set<Element>	typeMatched	=
		java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Element, Boolean>());
	private final java.util.Set<Element>	typeMismatched	=
		java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Element, Boolean>());
	// what the editor read and what it didn't, found once the track is read
	private final List<FileKey>				readKeys	= new java.util.ArrayList<FileKey>();
	private final List<FileKey>				unreadKeys	= new java.util.ArrayList<FileKey>();

	/**
	 * A key (attnum or attstr) or a section in the track file: its line, its path of
	 * section names and its name, and for a section how many keys it holds.
	 */
	public static class FileKey
	{
		public final int		line;
		public final String		path;
		public final boolean	section;
		public final int		keys;
		// an attnum read as text or an attstr read as a number: what it is
		public final String		wrongType;
		// why saving removes it, when it isn't just that the editor doesn't read it
		public final String		reason;
		// the names of the sections it's in, from the top, then its own (the path
		// splits wrongly at a slash in a name), and their lines in the file
		public final List<String>	names;
		public final int[]			lines;

		FileKey(Element element, String path, boolean section, int keys, String wrongType)
		{
			this(element, path, section, keys, wrongType, null);
		}

		FileKey(Element element, String path, boolean section, int keys, String wrongType, String reason)
		{
			this.line = lineOf(element);
			this.path = path;
			this.section = section;
			this.keys = keys;
			this.wrongType = wrongType;
			this.reason = reason;
			java.util.LinkedList<String> names = new java.util.LinkedList<String>();
			java.util.LinkedList<Integer> lines = new java.util.LinkedList<Integer>();
			// up to the file's own element, which has no name in the path
			for (Element e = element; e != null && e.getParentElement() != null; e = e.getParentElement())
			{
				names.addFirst(e.getAttributeValue("name"));
				lines.addFirst(lineOf(e));
			}
			this.names = java.util.Collections.unmodifiableList(names);
			this.lines = new int[lines.size()];
			for (int i = 0; i < this.lines.length; i++)
				this.lines[i] = lines.get(i);
		}
	}

	/**
	 * @param trackContext the track read into (its track data), and the game it is read for
	 * @param notices where the problems the user has to know at once go
	 */
	public XmlReader(TrackContext trackContext, ReadNotices notices)
	{
		this.trackContext = trackContext;
		this.notices = notices;
	}

    public void readXml(String filename) throws JDOMException, IOException
    {
		warnings.clear();
		warningPaths.clear();
		warningTexts.clear();
		duplicateWarnings.clear();
		reportedDuplicates.clear();

        Document doc = readFromFile(filename);
        Element element = doc.getRootElement();
        checkStructure(element);
        read.clear();
        typeMatched.clear();
        typeMismatched.clear();
        skippedSegments.clear();
        setTrackData(element);
        findUnread(element);
    }

    /** @return the keys the editor read, with their paths (see getKeyPaths) */
    public List<FileKey> getReadKeys()
    {
        return readKeys;
    }

    /**
     * @return the keys and sections in the file that saving doesn't keep: the ones the
     *         editor didn't read (a section is listed once when nothing in it was read),
     *         the segments it skipped, the second and later keys with the same name,
     *         and elements that aren't sections or keys
     */
    public List<FileKey> getUnreadKeys()
    {
        return unreadKeys;
    }

    private void findUnread(Element root)
    {
        readKeys.clear();
        unreadKeys.clear();
        findUnread(root, "");
    }

    private void findUnread(Element element, String path)
    {
        for (Object o : element.getChildren())
        {
            Element child = (Element) o;
            String name = child.getAttributeValue("name");
            String childPath = path.isEmpty() ? name : path + "/" + name;

            if (child.getName().equals("section"))
            {
                if (skippedSegments.containsKey(child))
                    unreadKeys.add(new FileKey(child, childPath, true, countKeys(child), null, skippedSegments.get(child)));
                else if (read.contains(child) || hasRead(child))
                    findUnread(child, childPath);
                else if (hasEarlierSection(element, child, name))
                    unreadKeys.add(new FileKey(child, childPath, true, countKeys(child), null,
                        "is in its section more than once: the game can't load a track file with two sections of "
                        + "the same name, and the editor reads only the first, so saving removes this one"));
                else
                    unreadKeys.add(new FileKey(child, childPath, true, countKeys(child), null));
            }
            else if (child.getName().equals("attnum") || child.getName().equals("attstr"))
            {
                if (read.contains(child) && typeMismatched.contains(child) && !typeMatched.contains(child))
                    unreadKeys.add(new FileKey(child, childPath, false, 1, child.getName()));
                else if (read.contains(child))
                    readKeys.add(new FileKey(child, childPath, false, 1, null));
                else if (ignoredKeys.containsKey(child))
                    unreadKeys.add(new FileKey(child, childPath, false, 1, null, ignoredKeys.get(child)));
                else if (reportedDuplicates.contains(child))
                    unreadKeys.add(new FileKey(child, childPath, false, 1, null,
                        "is in its section more than once: like the game, the first one is used, so saving removes this one"));
                else
                    unreadKeys.add(new FileKey(child, childPath, false, 1, null));
            }
            else
            {
                // the games' parameter parser skips any other element
                String tag = "<" + child.getName() + (name != null ? " name=\"" + name + "\"" : "") + ">";
                unreadKeys.add(new FileKey(child, path.isEmpty() ? tag : path + "/" + tag, false, 1, null,
                    "isn't a section, attnum or attstr, so no game reads it and saving removes it"));
            }
        }
    }

    /**
     * @return whether the key is of the type (attnum or attstr), and keeps track of it:
     *         the game reads a number only from an attnum, and text only from an attstr
     */
    private boolean isType(Element e, String tag)
    {
        if (e == null)
            return false;
        boolean ok = e.getName().equals(tag);
        (ok ? typeMatched : typeMismatched).add(e);
        return ok;
    }

	/** @return whether a section before section in parent has the name */
	private static boolean hasEarlierSection(Element parent, Element section, String name)
	{
		for (Element child : parent.getChildren("section"))
		{
			if (child == section)
				return false;
			if (name != null && name.equals(child.getAttributeValue("name")))
				return true;
		}
		return false;
	}

    /** @return whether anything in the section was read */
    private boolean hasRead(Element section)
    {
        for (Object o : section.getChildren())
        {
            Element child = (Element) o;
            if (read.contains(child) || hasRead(child))
                return true;
        }
        return false;
    }

    private static int countKeys(Element section)
    {
        int count = 0;
        for (Object o : section.getChildren())
        {
            Element child = (Element) o;
            count += child.getName().equals("section") ? countKeys(child) : 1;
        }
        return count;
    }

    /**
     * @return the paths of the keys (attnum and attstr) in a document, like a track file
     *         the writer made: its section names and the key's name
     */
    public static java.util.Set<String> getKeyPaths(Document doc)
    {
        java.util.Set<String> paths = new java.util.HashSet<String>();
        addKeyPaths(doc.getRootElement(), "", paths);
        return paths;
    }

    private static void addKeyPaths(Element element, String path, java.util.Set<String> paths)
    {
        for (Object o : element.getChildren())
        {
            Element child = (Element) o;
            String name = child.getAttributeValue("name");
            String childPath = path.isEmpty() ? name : path + "/" + name;
            if (child.getName().equals("section"))
                addKeyPaths(child, childPath, paths);
            else
                paths.add(childPath);
        }
    }

    /**
     * Rejects what the game's parameter parser rejects (it then can't load the track at all):
     * a params, section, attnum or attstr element without a name, an attnum or attstr
     * without a value, or an attnum or attstr that isn't inside a section.
     */
    private void checkStructure(Element root) throws JDOMException
    {
        try
        {
            if (root.getName().equals("params") && root.getAttribute("name") == null)
                throw new JDOMException(where(root) + "the <params> element has no name.");

            checkChildren(root, true);
        }
        catch (JDOMException e)
        {
            throw new JDOMException(e.getMessage() + "\n\nThe game can't load a track file like this either.");
        }
    }

    private void checkChildren(Element element, boolean isRoot) throws JDOMException
    {
        for (Object o : element.getChildren())
        {
            Element child = (Element) o;
            String tag = child.getName();

            if (tag.equals("section"))
            {
                if (child.getAttribute("name") == null)
                    throw new JDOMException(where(child) + "a section" + in(element, isRoot) + " has no name.");
                checkChildren(child, false);
            }
            else if (tag.equals("attnum") || tag.equals("attstr"))
            {
                if (isRoot)
                    throw new JDOMException(where(child) + "<" + tag + "> \"" + child.getAttributeValue("name") + "\" isn't inside a section.");
                if (child.getAttribute("name") == null)
                    throw new JDOMException(where(child) + "an <" + tag + ">" + in(element, isRoot) + " has no name.");
                if (child.getAttribute("val") == null)
                    throw new JDOMException(where(child) + "<" + tag + "> \"" + child.getAttributeValue("name") + "\"" + in(element, isRoot) + " has no value.");
            }
        }
    }

    private static String where(Element e)
    {
        String line = lineOf(e) > 0 ? "line " + lineOf(e) + ": " : "";
        return line;
    }

    private static String in(Element parent, boolean isRoot)
    {
        return isRoot ? "" : " in section \"" + parent.getAttributeValue("name") + "\"";
    }

	private void checkDefaultEntity(String text)
	{
	    boolean hasSurfacesEntity = text.contains("<!ENTITY default-surfaces ");
	    boolean hasSurfacesReference = false;
	    java.util.regex.Matcher surfacesMatcher =
	        java.util.regex.Pattern
	            .compile("(?s)<section\\s+name=\"Surfaces\"[^>]*>(.*?)</section>")
	            .matcher(text);

	    if (surfacesMatcher.find())
	        hasSurfacesReference = surfacesMatcher.group(1).contains("&default-surfaces;");

	    boolean hasObjectsEntity = text.contains("<!ENTITY default-objects ");
	    boolean hasObjectsReference = false;
	    java.util.regex.Matcher objectsMatcher =
	        java.util.regex.Pattern
	            .compile("(?s)<section\\s+name=\"Objects\"[^>]*>(.*?)</section>")
	            .matcher(text);

	    if (objectsMatcher.find())
	        hasObjectsReference = objectsMatcher.group(1).contains("&default-objects;");

		trackContext.getTrackData().setHasSurfacesEntity(hasSurfacesEntity);
		trackContext.getTrackData().setHasSurfacesReference(hasSurfacesReference);
		trackContext.getTrackData().setHasObjectsEntity(hasObjectsEntity);
		trackContext.getTrackData().setHasObjectsReference(hasObjectsReference);
	}

    private Document readFromFile(String fname) throws JDOMException, IOException
    {
        String text = new String(
                Files.readAllBytes(Paths.get(fname)),
                StandardCharsets.UTF_8
            );

        checkDefaultEntity(text);

        Document d = null;
        // not validating (JDOM's default), and with each element's line, for messages
        SAXBuilder sxb = new SAXBuilder();
        sxb.setJDOMFactory(new LocatedJDOMFactory());

        sxb.setEntityResolver(new NoOpEntityResolver());
        d = sxb.build(new File(fname));
        return d;
    }

    public void readDefaultSurfaces(String filename, Vector<Surface> surfaceData) throws JDOMException, IOException
    {
		Element surfaces = readDefaultFile(filename, "Surfaces");

    	if (surfaces != null)
    	{
    		getSurfaces(surfaces, surfaceData);
    	}
    }

    public void readDefaultObjects(String filename, Vector<TrackObject> objectData) throws JDOMException, IOException
    {
		Element objects = readDefaultFile(filename, "Objects");

		if (objects != null)
    	{
			getObjects(objects, objectData);
    	}
    }

	/**
	 * Reads a default surfaces or objects file (sections a track includes with
	 * &amp;default-surfaces; or &amp;default-objects;) into a section with the given name.
	 */
	private Element readDefaultFile(String filename, String section) throws JDOMException, IOException
	{
		String xml =
			"<params name=\"test\" type=\"param\" mode=\"mw\">" +
			"<section name=\"" + section + "\">" +
			readFragment(filename) +
			"</section>" +
			"</params>";
		// not validating: JDOM's default
		SAXBuilder sxb = new SAXBuilder();
		sxb.setFeature("http://xml.org/sax/features/validation", false);
		sxb.setFeature("http://apache.org/xml/features/nonvalidating/load-dtd-grammar", false);
		sxb.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
		Document doc;
		try
		{
			doc = sxb.build(new InputSource(new StringReader(xml)));
		}
		catch (JDOMException e)
		{
			throw new JDOMException(filename + " : " + e.getLocalizedMessage(), e);
		}
		return getChildWithName(doc.getRootElement(), section);
	}

	/**
	 * @return the text of a file that is included in a track, without its XML
	 * declaration. TORCS's objects.xml says it is UTF-8 but has a Latin-1 character
	 * in a comment, which the games' parser lets through, so a file that isn't
	 * valid UTF-8 is read as Latin-1.
	 */
	private static String readFragment(String filename) throws IOException
	{
		byte[] bytes;
		try
		{
			bytes = java.nio.file.Files.readAllBytes(Paths.get(filename));
		}
		catch (java.nio.file.NoSuchFileException e)
		{
			throw new IOException(filename + " (No such file or directory)", e);
		}

		String text;
		try
		{
			text = java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
		}
		catch (java.nio.charset.CharacterCodingException e)
		{
			text = new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1);
		}

		if (text.startsWith("\uFEFF"))
			text = text.substring(1);

	    return text.replaceFirst("^\\s*<\\?xml[^>]*\\?>", "");
	}

    private void setTrackData(Element root)
    {
        setTrackLights(root);
        setHeader(root);
        setLocalInfo(root);
        setSurfaces(root);
        setObjects(root);
        setStartingGrid(root);
        setGraphic(root);
        setCameras(root);
        setMainTrack(root);
        setSectors(root);
        setGeoreference(root);
		trackContext.getTrackData().calculateSegmentValues(trackContext);
    }

	/**
	 * The TORCS Georeference section (degrees, and meters for the altitude, like TORCS).
	 */
	private void setGeoreference(Element root)
	{
		Element element = getChildWithName(root, "Georeference");

		if (element == null)
			return;

		Georeference data = new Georeference();

		data.setLatitude(getAttrNumValue(element, "latitude", "deg"));
		data.setLongitude(getAttrNumValue(element, "longitude", "deg"));
		data.setAltitude(getAttrNumValue(element, "altitude", "m"));
		data.setHeading(getAttrNumValue(element, "heading", "deg"));

		trackContext.getTrackData().setGeoreference(data);
	}

    private void setMainTrack(Element root)
    {
        Element mainTrack = getChildWithName(root, "Main Track");

        if (mainTrack == null)
        {
            // keep an empty track rather than none, so the editor doesn't crash (as
            // for a Main Track without segments)
            trackContext.getTrackData().setSegments(new SegmentVector());
            notices.notice("Read Track", "The track has no \"Main Track\" section, so it has no segments.", false);
            return;
        }

        trackContext.getTrackData().getMainTrack().setWidth(getAttrNumValue(mainTrack, "width", "m"));
        trackContext.getTrackData().getMainTrack().setSurface(getAttrStrValue(mainTrack, "surface"));
        trackContext.getTrackData().getMainTrack().setProfil(getAttrStrValue(mainTrack, "profil"));
        trackContext.getTrackData().getMainTrack().setProfilStepsLength(getAttrNumValue(mainTrack, "profil steps length", "m"));
        trackContext.getTrackData().getMainTrack().setRacelineWidthscale(getAttrNumValue(mainTrack, "raceline widthscale"));
        trackContext.getTrackData().getMainTrack().setRacelineInt(getAttrNumValue(mainTrack, "raceline int"));
        trackContext.getTrackData().getMainTrack().setRacelineExt(getAttrNumValue(mainTrack, "raceline ext"));

		// only the version 5 loader reads these
		if (trackContext.getTrackData().getHeader().getVersion() == 5)
		{
			MainTrack main = trackContext.getTrackData().getMainTrack();
			main.setStartBearing(getAttrNumValue(mainTrack, "original bearing", "deg"));
			main.setStartX(getAttrNumValue(mainTrack, "start X", "m"));
			main.setStartY(getAttrNumValue(mainTrack, "start Y", "m"));
			main.setStartZ(getAttrNumValue(mainTrack, "start Z", "m"));
			main.setMinimumX(getAttrNumValue(mainTrack, "minimum X", "m"));
			main.setMinimumY(getAttrNumValue(mainTrack, "minimum Y", "m"));
			main.setMinimumZ(getAttrNumValue(mainTrack, "minimum Z", "m"));
			main.setExtentX(getAttrNumValue(mainTrack, "extent X", "m"));
			main.setExtentY(getAttrNumValue(mainTrack, "extent Y", "m"));
			main.setExtentZ(getAttrNumValue(mainTrack, "extent Z", "m"));
		}

        if (trackContext.getTrackData().getHeader().getVersion() == 3)
        {
			setSideV3(mainTrack, trackContext.getTrackData().getMainTrack().getLeft(), "l", true);
			setSideV3(mainTrack, trackContext.getTrackData().getMainTrack().getRight(), "r", true);
            setPitsV3(mainTrack);
        }
        else
        {
			setSide(mainTrack, trackContext.getTrackData().getMainTrack().getLeft(), "Left", true);
			setSide(mainTrack, trackContext.getTrackData().getMainTrack().getRight(), "Right", true);
            setPits(mainTrack);
        }

        setSegments(mainTrack);
    }

	/**
	 * Reads the track version like the games: a track without a version is
	 * version 0, and the games read versions 0, 1 and 2 with their version 3
	 * loader, so the editor reads (and saves) them as version 3.
	 */
	private void setVersion(Element header)
	{
		int version = header == null ? Integer.MAX_VALUE : getAttrIntValue(header, "version");
		if (version == Integer.MAX_VALUE || (version >= 0 && version <= 2))
		{
			warnings.add("The track has " + (version == Integer.MAX_VALUE ? "no version" : "version " + version) +
				", which the games read as version 3. The editor reads it, and will save it, as version 3.");
			version = 3;
		}
		trackContext.getTrackData().getHeader().setVersion(version);
	}

    /**
     * @param header
     */
    private void setHeader(Element root)
    {
        Element header = getChildWithName(root, "Header");

		setVersion(header);

        if (header == null)
            return;

        trackContext.getTrackData().getHeader().setName(getAttrStrValue(header, "name"));
        trackContext.getTrackData().getHeader().setShortName(getAttrStrValue(header, "short name"));
        trackContext.getTrackData().getHeader().setCategory(getAttrStrValue(header, "category"));
        trackContext.getTrackData().getHeader().setSubcategory(getAttrStrValue(header, "subcategory"));
        trackContext.getTrackData().getHeader().setCarCategory(getAttrStrValue(header, "car category"));
        trackContext.getTrackData().getHeader().setAuthor(getAttrStrValue(header, "author"));
        trackContext.getTrackData().getHeader().setEmail(getAttrStrValue(header, "email"));
        trackContext.getTrackData().getHeader().setCopyright(getAttrStrValue(header, "copyright"));
        trackContext.getTrackData().getHeader().setDescription(getAttrStrValue(header, "description"));
        trackContext.getTrackData().getHeader().setDisabledPenalties(getAttrStrValue(header, "disabled penalties"));
        trackContext.getTrackData().getHeader().setLoaderPrecision(getAttrStrValue(header, "loader precision"));
        trackContext.getTrackData().getHeader().setWallWidth(getAttrStrValue(header, "wall width"));
    }

    /**
     * @param root
     */
    private void setCameras(Element root)
    {
        Element cameras = getChildWithName(root, "Cameras");

        if (cameras == null)
            return;

        if (trackContext.getTrackData().getHeader().getVersion() == 3)
        	cameras = getChildWithName(cameras, "list");

        if (cameras == null)
            return;

        Vector<Camera> cameraData = new Vector<Camera>();
        List<?> sections = cameras.getChildren();
        Iterator<?> it = sections.iterator();
        while (it.hasNext())
        {
            Camera cam = new Camera();

            Element camera = (Element) it.next();
            read.add(camera);
            cam.setName(camera.getAttribute("name").getValue());
            cam.setComment(getAttrStrValue(camera, "comment"));
            cam.setSegment(getAttrStrValue(camera, "segment"));
            cam.setToRight(getAttrNumValue(camera, "to right"));
            // units can be meters for straights or degrees for curves
            DoubleValue toStart = getAttrNumUnitsValue(camera, "to start");
            if (toStart != null)
            {
                cam.setToStart(toStart.value);
                cam.setToStartUnits(toStart.units);
            }
            cam.setHeight(getAttrNumValue(camera, "height"));
            cam.setFovStart(getAttrStrValue(camera, "fov start"));
            cam.setFovEnd(getAttrStrValue(camera, "fov end"));

            cameraData.add(cam);
        }
        trackContext.getTrackData().setCameras(cameraData);
    }

    /**
     * @param root
     */
    private void setTrackLights(Element root)
    {
        Element lights = getChildWithName(root, "Track Lights");

        if (lights == null)
            return;

        Vector<TrackLight> lightData = new Vector<TrackLight>();
        List<?> sections = lights.getChildren();
        Iterator<?> it = sections.iterator();
        while (it.hasNext())
        {
            TrackLight lit = new TrackLight();

            Element light = (Element) it.next();
            read.add(light);
            lit.setName(light.getAttribute("name").getValue());

            Element corner = getChildWithName(light, "topleft");

            if (corner != null)
            {
                lit.setTopLeft(getAttrNumValue(corner, "x"),
                               getAttrNumValue(corner, "y"),
                               getAttrNumValue(corner, "z"));
            }

            corner = getChildWithName(light, "bottomright");

            if (corner != null)
            {
                lit.setBottomRight(getAttrNumValue(corner, "x"),
                                   getAttrNumValue(corner, "y"),
                                   getAttrNumValue(corner, "z"));
            }

            lit.setRole(getAttrStrValue(light, "role"));
            lit.setTextureOn(getAttrStrValue(light, "texture on"));
            lit.setTextureOff(getAttrStrValue(light, "texture off"));
            lit.setIndex(getAttrIntValue(light, "index"));
            lit.setRed(getAttrNumValue(light, "red"));
            lit.setGreen(getAttrNumValue(light, "green"));
            lit.setBlue(getAttrNumValue(light, "blue"));

            lightData.add(lit);
        }
        trackContext.getTrackData().setTrackLights(lightData);
    }

    /**
     * @param root
     */
    private void setSectors(Element root)
    {
        Element sectors = getChildWithName(root, "Sectors");

        if (sectors == null)
            return;

        Vector<Sector> sectorData = new Vector<Sector>();
        List<?> sections = sectors.getChildren();
        Iterator<?> it = sections.iterator();
        while (it.hasNext())
        {
            Sector sector = new Sector();

            Element element = (Element) it.next();
            read.add(element);
            sector.setName(element.getAttribute("name").getValue());
            sector.setComment(getAttrStrValue(element, "comment"));
            sector.setDistanceFromStart(getAttrNumValue(element, "distance from start", "m"));

            sectorData.add(sector);
        }
        trackContext.getTrackData().setSectors(sectorData);
    }

    /**
     * @param root
     */
    private void setStartingGrid(Element root)
    {
        Element element = getChildWithName(root, "Starting Grid");

        if (element == null)
            return;

        StartingGrid data = new StartingGrid();

        data.setRows(getAttrIntValue(element, "rows"));
        data.setPolePositionSide(getAttrStrValue(element, "pole position side"));
        data.setDistanceToStart(getAttrNumValue(element, "distance to start", "m"));
        data.setDistanceBetweenColumns(getAttrNumValue(element, "distance between columns", "m"));
        data.setOffsetWithinAColumn(getAttrNumValue(element, "offset within a column", "m"));
        data.setInitialHeight(getAttrNumValue(element, "initial height", "m"));

        trackContext.getTrackData().setStartingGrid(data);
    }

    /**
     * @param root
     */
    private void setLocalInfo(Element root)
    {
        Element element = getChildWithName(root, "Local Info");

        if (element == null)
            return;

        LocalInfo data = new LocalInfo();

        data.setStation(getAttrStrValue(element, "station"));
        data.setTimezone(getAttrNumValue(element, "timezone"));
        data.setTimeOfDay(getAttrNumValue(element, "time of day", "hour"));
        data.setSunAscension(getAttrNumValue(element, "sun ascension", "deg"));
        data.setAltitude(getAttrNumValue(element, "altitude", "m"));
        DoubleValue latitude = getAttrNumUnitsValue(element, "latitude");
        if (latitude != null)
        {
            data.setLatitude(latitude.value);
            data.setLatitudeUnits(latitude.units);
        }
        DoubleValue longitude = getAttrNumUnitsValue(element, "longitude");
        if (longitude != null)
        {
            data.setLongitude(longitude.value);
            data.setLongitudeUnits(longitude.units);
        }
        data.setClimat(getAttrIntValue(element, "climat"));
        data.setPrecipitation(getAttrNumValue(element, "precipitation"));
        data.setBestLap(getAttrNumValue(element, "best lap"));

        trackContext.getTrackData().setLocalInfo(data);
    }

    /**
     * @param root
     */
    private void setSurfaces(Element root)
    {
        Element surfaces = getChildWithName(root, "Surfaces");

        if (surfaces == null)
            return;

        if (trackContext.getTrackData().getHeader().getVersion() == 3)
            surfaces = getChildWithName(surfaces, "List");

        if (surfaces == null)
            return;

        Vector<Surface> surfaceData = new Vector<Surface>();
        getSurfaces(surfaces, surfaceData);
        trackContext.getTrackData().setSurfaces(surfaceData);
    }

    private void getSurfaces(Element surfaces, Vector<Surface> surfaceData)
    {
        List<?> sections = surfaces.getChildren();
        Iterator<?> it = sections.iterator();
        while (it.hasNext())
        {
            Surface surf = new Surface();

            Element surface = (Element) it.next();
            read.add(surface);
            surf.setName(surface.getAttribute("name").getValue());
            surf.setComment(getAttrStrValue(surface, "comment"));
            surf.setColorR1(getAttrNumValue(surface, "color R1"));
            surf.setColorG1(getAttrNumValue(surface, "color G1"));
            surf.setColorB1(getAttrNumValue(surface, "color B1"));
            surf.setColorR2(getAttrNumValue(surface, "color R2"));
            surf.setColorG2(getAttrNumValue(surface, "color G2"));
            surf.setColorB2(getAttrNumValue(surface, "color B2"));
            surf.setTextureName(getAttrStrValue(surface, "texture name"));
            surf.setTextureType(getAttrStrValue(surface, "texture type"));
            surf.setTextureSize(getAttrNumValue(surface, "texture size", "m"));
			surf.setTextureSizeV(getAttrNumValue(surface, "texture size v", "m"));
            surf.setTextureRandomness(getAttrNumValue(surface, "texture randomness", "m"));
            surf.setTextureLinkWithPrevious(getAttrStrValue(surface, "texture link with previous"));
            surf.setTextureStartOnBoundary(getAttrStrValue(surface, "texture start on boundary"));
            // a count, not a length
            surf.setTextureMipMap(getAttrNumValue(surface, "texture mipmap"));
            surf.setFriction(getAttrNumValue(surface, "friction"));
            surf.setRollingResistance(getAttrNumValue(surface, "rolling resistance"));
            surf.setBumpName(getAttrStrValue(surface, "bump name"));
            surf.setBumpSize(getAttrNumValue(surface, "bump size", "m"));
            surf.setRoughness(getAttrNumValue(surface, "roughness", "m"));
            surf.setRoughnessWavelength(getAttrNumValue(surface, "roughness wavelength", "m"));
            surf.setRacelineName(getAttrStrValue(surface, "raceline name"));
            surf.setDammage(getAttrNumValue(surface, "dammage"));
            surf.setRebound(getAttrNumValue(surface, "rebound"));

            surfaceData.add(surf);
        }
    }

    /**
     * @param root
     */
    private void setObjects(Element root)
    {
        Element objects = getChildWithName(root, "Objects");

        if (objects == null)
            return;

        Vector<TrackObject> objectData = new Vector<TrackObject>();
        getObjects(objects, objectData);
        trackContext.getTrackData().setObjects(objectData);
    }

    /**
     * @param root
     */
    private void getObjects(Element objects, Vector<TrackObject> objectData)
    {
        List<?> sections = objects.getChildren();
        Iterator<?> it = sections.iterator();
        while (it.hasNext())
        {
            TrackObject obj = new TrackObject();

            Element object = (Element) it.next();
            read.add(object);
            obj.setName(object.getAttribute("name").getValue());
            obj.setObject(getAttrStrValue(object, "object"));
            obj.setComment(getAttrStrValue(object, "comment"));
            obj.setColor(getAttrIntValue(object, "color"));
            obj.setOrientationType(getAttrStrValue(object, "orientation type"));
            obj.setBorderDistance(getAttrNumValue(object, "border distance", "m"));
            obj.setOrientation(getAttrNumValue(object, "orientation", "deg"));
            obj.setDeltaHeight(getAttrNumValue(object, "delta height"));
            obj.setDeltaVert(getAttrNumValue(object, "delta vert"));
            obj.setScaleType(getAttrStrValue(object, "scale type"));
            obj.setScale(getAttrNumValue(object, "scale"));
            obj.setScaleMin(getAttrNumValue(object, "scale min"));
            obj.setScaleMax(getAttrNumValue(object, "scale max"));
            obj.setUseMaterial(getAttrStrValue(object, "use material"));

            objectData.add(obj);
        }
    }

    /**
     *
     */
    private void setGraphic(Element root)
    {
        Element graphic = getChildWithName(root, "Graphic");

        if (graphic == null)
            return;

        Graphic	data = new Graphic();

        data.setDescription(getAttrStrValue(graphic, "3d description"));

        data.setSeparateObjects(getAttrStrValue(graphic, "3d separate objects"));
        data.setTerrainObjects(getAttrStrValue(graphic, "3d terrain"));
        data.setRoadObjects(getAttrStrValue(graphic, "3d road"));
        data.setRoad2Objects(getAttrStrValue(graphic, "3d road2"));
        data.setTreesObjects(getAttrStrValue(graphic, "3d trees"));
        data.setBuildingObjects(getAttrStrValue(graphic, "3d building"));
        data.setHouseObjects(getAttrStrValue(graphic, "3d house"));
        data.setCarsObjects(getAttrStrValue(graphic, "3d cars"));
        data.setTruckObjects(getAttrStrValue(graphic, "3d truck"));
        data.setTribunesObjects(getAttrStrValue(graphic, "3d tribunes"));
        data.setPubObjects(getAttrStrValue(graphic, "3d pub"));
        data.setDecorsObjects(getAttrStrValue(graphic, "3d decors"));
        data.setWaterObjects(getAttrStrValue(graphic, "3d water"));
        data.setGrassObjects(getAttrStrValue(graphic, "3d grass"));
        data.setSandObjects(getAttrStrValue(graphic, "3d sand"));
        data.setRockObjects(getAttrStrValue(graphic, "3d rock"));
        data.setCurbObjects(getAttrStrValue(graphic, "3d curb"));
        data.setFenceObjects(getAttrStrValue(graphic, "3d fence"));
        data.setBarrierObjects(getAttrStrValue(graphic, "3d barrier"));
        data.setWallObjects(getAttrStrValue(graphic, "3d wall"));
        data.setEnvironmentObjects(getAttrStrValue(graphic, "3d environment"));

        data.setBackgroundImage(getAttrStrValue(graphic, "background image"));
        data.setBackgroundType(getAttrIntValue(graphic, "background type"));
        data.setBackgroundColorR(getAttrNumValue(graphic, "background color R"));
        data.setBackgroundColorG(getAttrNumValue(graphic, "background color G"));
        data.setBackgroundColorB(getAttrNumValue(graphic, "background color B"));
        data.setAmbientColorR(getAttrNumValue(graphic, "ambient color R"));
        data.setAmbientColorG(getAttrNumValue(graphic, "ambient color G"));
        data.setAmbientColorB(getAttrNumValue(graphic, "ambient color B"));
        data.setDiffuseColorR(getAttrNumValue(graphic, "diffuse color R"));
        data.setDiffuseColorG(getAttrNumValue(graphic, "diffuse color G"));
        data.setDiffuseColorB(getAttrNumValue(graphic, "diffuse color B"));
        data.setSpecularColorR(getAttrNumValue(graphic, "specular color R"));
        data.setSpecularColorG(getAttrNumValue(graphic, "specular color G"));
        data.setSpecularColorB(getAttrNumValue(graphic, "specular color B"));
        data.setLightPositionX(getAttrNumValue(graphic, "light position x"));
        data.setLightPositionY(getAttrNumValue(graphic, "light position y"));
        data.setLightPositionZ(getAttrNumValue(graphic, "light position z"));
        data.setShininess(getAttrNumValue(graphic, "shininess"));
        data.setFovFactor(getAttrNumValue(graphic, "fov factor"));

        Element marks = getChildWithName(graphic, "Turn Marks");

        if (marks != null)
        {
            data.getTurnMarks().setWidth(getAttrNumValue(marks, "width", "m"));
            data.getTurnMarks().setHeight(getAttrNumValue(marks, "height", "m"));
            data.getTurnMarks().setVerticalSpace(getAttrNumValue(marks, "vertical space", "m"));
            data.getTurnMarks().setHorizontalSpace(getAttrNumValue(marks, "horizontal space", "m"));
        }

        Element terrain = getChildWithName(graphic, "Terrain Generation");

        if (terrain != null)
        {
	        data.getTerrainGeneration().setTrackStep(getAttrNumValue(terrain, "track step", "m"));
	        data.getTerrainGeneration().setBorderMargin(getAttrNumValue(terrain, "border margin", "m"));
	        data.getTerrainGeneration().setBorderStep(getAttrNumValue(terrain, "border step", "m"));
	        data.getTerrainGeneration().setBorderHeight(getAttrNumValue(terrain, "border height", "m"));
	        data.getTerrainGeneration().setOrientation(getAttrStrValue(terrain, "orientation"));
	        data.getTerrainGeneration().setMaximumAltitude(getAttrNumValue(terrain, "maximum altitude", "m"));
	        data.getTerrainGeneration().setMinimumAltitude(getAttrNumValue(terrain, "minimum altitude", "m"));
	        data.getTerrainGeneration().setGroupSize(getAttrNumValue(terrain, "group size", "m"));
	        data.getTerrainGeneration().setElevationMap(getAttrStrValue(terrain, "elevation map"));

	        String reliefFile = getAttrStrValue(terrain, "relief file");
			if (reliefFile != null)
			{
				try
				{
					data.getTerrainGeneration().getReliefs().setFileName(reliefFile);
				}
				catch (Exception e)
				{
					// the name as the track has it, and why without the file's path
					notices.notice("Relief File", utils.circuit.Reliefs.problem(reliefFile, e), true);
				}
			}

	        data.getTerrainGeneration().setReliefBorder(getAttrStrValue(terrain, "relief border"));
	        data.getTerrainGeneration().setSurface(getAttrStrValue(terrain, "surface"));
	        data.getTerrainGeneration().setRandomSeed(getAttrIntValue(terrain, "random seed"));
	        data.getTerrainGeneration().setUseObjectMaterials(getAttrStrValue(terrain, "use object materials"));
	        data.getTerrainGeneration().setTiledFile(getAttrStrValue(terrain, "tiled file"));
			// TORCS
	        data.getTerrainGeneration().setCrossingMode(getAttrStrValue(terrain, "crossing mode"));
			data.getTerrainGeneration().setTerrainTransition(getAttrNumValue(terrain, "terrain transition", "m"));
			data.getTerrainGeneration().setCrossingBridgeSocketGap(getAttrNumValue(terrain, "crossing bridge socket gap", "m"));
			data.getTerrainGeneration().setCrossingBridgeThickness(getAttrNumValue(terrain, "crossing bridge thickness", "m"));
			for (int i = 0; i < utils.circuit.TerrainGeneration.CROSSING_BRIDGE_SURFACE_KEYS.length; i++)
				data.getTerrainGeneration().setCrossingBridgeSurface(i, getAttrStrValue(terrain, utils.circuit.TerrainGeneration.CROSSING_BRIDGE_SURFACE_KEYS[i]));
			// accc's settings, for every game
			for (int i = 0; i < utils.circuit.TerrainGeneration.ACC_GROUP_DISTANCE_KEYS.length; i++)
				data.getTerrainGeneration().setAccGroupDistance(i, getAttrNumValue(terrain, utils.circuit.TerrainGeneration.ACC_GROUP_DISTANCE_KEYS[i], "m"));
			data.getTerrainGeneration().setAccSplitDistance(getAttrNumValue(terrain, utils.circuit.TerrainGeneration.ACC_SPLIT_DISTANCE_KEY, "m"));
			data.getTerrainGeneration().setAccExtendedStrips(getAttrStrValue(terrain, utils.circuit.TerrainGeneration.ACC_EXTENDED_STRIPS_KEY));
			// CSR, experimental: how trackgen builds the road's surface (kept for every game, so
			// a track opened as another game's doesn't lose them)
			data.getTerrainGeneration().setRoadLanes(getAttrIntValue(terrain, utils.circuit.TerrainGeneration.ROAD_LANES_KEY));
			data.getTerrainGeneration().setStepSpacing(getAttrStrValue(terrain, utils.circuit.TerrainGeneration.STEP_SPACING_KEY));
			data.getTerrainGeneration().setMinStep(getAttrNumValue(terrain, utils.circuit.TerrainGeneration.MIN_STEP_KEY, "m"));
			data.getTerrainGeneration().setTextureAlong(getAttrStrValue(terrain, utils.circuit.TerrainGeneration.TEXTURE_ALONG_KEY));

	        Element objects = getChildWithName(terrain, "Objects");

	        if (objects != null)
	        {
	        	Vector<GraphicObject>	graphicObjects = new Vector<GraphicObject>();
	        	Iterator<?> it = objects.getChildren().iterator();
	        	while (it.hasNext())
	        	{
	        		Element el = (Element) it.next();
					read.add(el);
	        		GraphicObject object = new GraphicObject(el.getAttribute("name").getValue(),
	        				getAttrIntValue(el, "color"),
	        				new Point2D.Double(getAttrNumValue(el, "x"), getAttrNumValue(el, "y")));
	        		object.setComment(getAttrStrValue(el, "comment"));
	        		object.setOrientation(getAttrNumValue(el, "orientation", "deg"));
	        		object.setHeight(getAttrNumValue(el, "height", "m"));
	        		graphicObjects.add(object);
	        	}
	        	data.getTerrainGeneration().setGraphicObjects(graphicObjects);
	        }

	        Element objectMaps = getChildWithName(terrain, "Object Maps");

	        if (objectMaps != null)
	        {
		        Vector<ObjectMap> objMap = new Vector<ObjectMap>();
		        Iterator<?> it = objectMaps.getChildren().iterator();
		        while (it.hasNext())
		        {
                    ObjectMap obj = new ObjectMap();

		            Element el = (Element) it.next();
		            read.add(el);
		            obj.setName(el.getAttribute("name").getValue());

		            try
		            {
		            	obj.setObjectMap(getAttrStrValue(el, "object map"));
		            }
		            catch (IOException e)
		            {
		            }

		            if (obj.getObjectMap() != null && !obj.getObjectMap().isEmpty())
		            {
		            	try
		            	{
		            		obj.readImage();
		            	}
		            	catch (IOException e)
		            	{
		            		String msg = obj.getObjectMap() + " : " + e.getLocalizedMessage();
		                	notices.notice("Object Map File", msg, true);
		            	}
		            }

		            objMap.add(obj);
		        }
		        data.getTerrainGeneration().setObjectMaps(objMap);
	        }
        }

        Element environment = getChildWithName(graphic, "Environment Mapping");

        if (environment != null)
        {
            Vector<EnvironmentMapping> envMap = new Vector<EnvironmentMapping>();
	        Iterator<?> it = environment.getChildren().iterator();
	        while (it.hasNext())
	        {
	            EnvironmentMapping env = new EnvironmentMapping();

	            Element el = (Element) it.next();
	            read.add(el);
	            env.setName(el.getAttribute("name").getValue());

	            env.setEnvMapImage(getAttrStrValue(el, "env map image"));

	            envMap.add(env);
	        }
	        data.setEnvironmentMapping(envMap);
        }

	    trackContext.getTrackData().setGraphic(data);
    }

    /**
     *
     */
    private void setPits(Element track)
    {
        Element pits = getChildWithName(track, "Pits");

        if (pits == null)
            return;

        trackContext.getPits().setStyle(getAttrIntValue(pits, "pit style"));
        // try alternate representation used by some TORCS tracks
        if (trackContext.getPits().getStyle() == Integer.MAX_VALUE)
        {
        	String pitStyle = getAttrStrValue(pits, "type");

            if (pitStyle != null)
            {
				if (pitStyle.equals("no pit"))
				{
                    trackContext.getPits().setStyle(0);
				}
				else if (pitStyle.equals("track side"))
				{
                    trackContext.getPits().setStyle(1);
				}
				// the games spell it "seperate path"; also read the correct spelling
				else if (pitStyle.equals("seperate path") || pitStyle.equals("separate path"))
				{
					trackContext.getPits().setStyle(2);
				}
            }
        }

        trackContext.getPits().setSide(getAttrStrValue(pits, "side"));
        trackContext.getPits().setEntry(getAttrStrValue(pits, "entry"));
        trackContext.getPits().setStart(getAttrStrValue(pits, "start"));
        trackContext.getPits().setStartBuildings(getAttrStrValue(pits, "start buildings"));
        trackContext.getPits().setStopBuildings(getAttrStrValue(pits, "stop buildings"));
        trackContext.getPits().setMaxPits(getAttrIntValue(pits, "max pits"));
        trackContext.getPits().setEnd(getAttrStrValue(pits, "end"));
        trackContext.getPits().setExit(getAttrStrValue(pits, "exit"));
        trackContext.getPits().setLength(getAttrNumValue(pits, "length", "m"));
        trackContext.getPits().setWidth(getAttrNumValue(pits, "width", "m"));
        trackContext.getPits().setIndicator(getAttrIntValue(pits, "pit indicator"));
        trackContext.getPits().setSpeedLimit(getAttrNumUnitsValue(pits, "speed limit"));
    }

    /**
    *
    */
	private void setPitsV3(Element mainTrack)
	{
		String pitStyle = getAttrStrValue(mainTrack, "pit type");

		if (pitStyle != null)
		{
			if (pitStyle.equals("no pit"))
			{
				trackContext.getPits().setStyle(0);
			}
			else if (pitStyle.equals("track side"))
			{
				trackContext.getPits().setStyle(1);
			}
			// the games spell it "seperate path"; also read the correct spelling
			else if (pitStyle.equals("seperate path") || pitStyle.equals("separate path"))
			{
				trackContext.getPits().setStyle(2);
			}
		}

		trackContext.getPits().setSide(getAttrStrValue(mainTrack, "pit side"));
		trackContext.getPits().setEntry(getAttrStrValue(mainTrack, "pit entry"));
		trackContext.getPits().setStart(getAttrStrValue(mainTrack, "pit start"));
		trackContext.getPits().setStartBuildings(getAttrStrValue(mainTrack, "start buildings"));
		trackContext.getPits().setStopBuildings(getAttrStrValue(mainTrack, "stop buildings"));
		trackContext.getPits().setMaxPits(getAttrIntValue(mainTrack, "max pits"));
		trackContext.getPits().setEnd(getAttrStrValue(mainTrack, "pit end"));
		trackContext.getPits().setExit(getAttrStrValue(mainTrack, "pit exit"));
		trackContext.getPits().setLength(getAttrNumValue(mainTrack, "pit length", "m"));
		trackContext.getPits().setWidth(getAttrNumValue(mainTrack, "pit width", "m"));
		trackContext.getPits().setSpeedLimit(getAttrNumUnitsValue(mainTrack, "speed limit"));
   }

	/**
	 * Reads a v3 side the way the games' v3 loader (track3.cpp) reads it: the
	 * Main Track has only "side width"; segments have only "side start width"
	 * and "side end width", and "side type" (banking type) and the barrier are
	 * read only for the Main Track. What else v3 means differently (the barrier
	 * height default, TORCS border heights) is in GameSides, and is written out
	 * when the track becomes v4 (Version3.convertToVersion4).
	 */
	private void setSideV3(Element seg, SegmentSide part, String sPart, boolean mainTrack)
	{
		if (mainTrack)
		{
			double width = getAttrNumValue(seg, sPart + "side width", "m");
			part.setSideStartWidth(width);
			part.setSideEndWidth(width);
		}
		else
		{
			part.setSideStartWidth(getAttrNumValue(seg, sPart + "side start width", "m"));
			part.setSideEndWidth(getAttrNumValue(seg, sPart + "side end width", "m"));
		}
		part.setSideSurface(getAttrStrValue(seg, sPart + "side surface"));
		if (mainTrack)
			part.setSideBankingType(getAttrStrValue(seg, sPart + "side type"));
		part.setBorderStyle(getAttrStrValue(seg, sPart + "border style"));
		part.setBorderWidth(getAttrNumValue(seg, sPart + "border width", "m"));
		part.setBorderHeight(getAttrNumValue(seg, sPart + "border height", "m"));
		part.setBorderSurface(getAttrStrValue(seg, sPart + "border surface"));
		if (mainTrack)
		{
			part.setBarrierStyle(getAttrStrValue(seg, sPart + "barrier style"));
			part.setBarrierWidth(getAttrNumValue(seg, sPart + "barrier width", "m"));
			part.setBarrierHeight(getAttrNumValue(seg, sPart + "barrier height", "m"));
			part.setBarrierSurface(getAttrStrValue(seg, sPart + "barrier surface"));
		}
	}

    private void setSegments(Element mainTrack)
    {
		Element segmentsSection;

        if (trackContext.getTrackData().getHeader().getVersion() == 3)
            segmentsSection = getChildWithName(mainTrack, "segments");
        else
            segmentsSection = getChildWithName(mainTrack, "Track Segments");

        if (segmentsSection == null)
        {
            // keep an empty track rather than none, so the editor doesn't crash
            trackContext.getTrackData().setSegments(new SegmentVector());
            notices.notice("Read Track", "The track has no \"" + (trackContext.getTrackData().getHeader().getVersion() == 3 ? "segments" : "Track Segments") +
                "\" section in its Main Track.", false);
            return;
        }

        List<?> segments = segmentsSection.getChildren();
        int missing = 0;
        int unknown = 0;
        String unknownResult = null;

        SegmentVector trackData = new SegmentVector();
        Iterator<?> it;
        Segment prev = null;
        Segment shape = null;

        it = segments.iterator();
        while (it.hasNext())
        {
            Element e = (Element) it.next();
            // the game only goes through the sections (a key here is listed as unread)
            if (!e.getName().equals("section"))
                continue;
            read.add(e);
            String type = getAttrStrValue(e, "type");
            // like the game, skip a segment without a type
            if (type == null)
            {
                skippedSegments.put(e, "has no type, so like the game the editor skips the segment and saving removes it");
                missing++;
                continue;
            }
            // a type the game doesn't know: the editor leaves the segment out too
            if (!(type.equals("str") || type.equals("lft") || type.equals("rgt")))
            {
                unknownResult = unknownTypeResult();
                skippedSegments.put(e, "has the type \"" + type + "\", which isn't str, lft or rgt: " + unknownResult
                    + ". The editor leaves the segment out, so saving removes it");
                unknown++;
                continue;
            }
            if (type.equals("str"))
            {
                shape = new Straight();
            } else
            {
                shape = new Curve(type, null);
            }
            shape = setSegment(e, shape, prev);
            trackData.add(shape);
            prev = shape;
        }

        if (missing > 0 || unknown > 0)
        {
            String message = "";
            if (missing > 0)
                message += missing + " segment" + (missing == 1 ? " has" : "s have") + " no type and "
                    + (missing == 1 ? "was" : "were") + " left out, as the game skips segments without a type.\n";
            if (unknown > 0)
                message += unknown + " segment" + (unknown == 1 ? " has a type" : "s have types") + " other than str, lft or rgt and "
                    + (unknown == 1 ? "was" : "were") + " left out:\n" + unknownResult + ".\n";
            message += "Check lists them.";
            notices.notice("Read Track", message, false);
        }

        trackContext.getTrackData().setSegments(trackData);
		trackContext.getTrackData().calculateSegmentValues(trackContext);

        for (Segment segment : trackContext.getTrackData().getSegments())
        {
            try
            {
                segment.calcShape(trackContext);
            }
            catch (Exception e)
            {
                e.printStackTrace();
            }
        }
    }

    /** (also RoundTrip: a segment as reading reads it) */
    Segment setSegment(Element seg, Segment shape,
            Segment prev)
    {
        SegmentSide left = shape.getLeft();
        SegmentSide right = shape.getRight();

        if (shape.getType().equals("str"))
        {
            shape.setLength(getAttrNumValue(seg, "lg", "m"));
        } else
        {
            double arc = getAttrNumValue(seg, "arc", "deg");
            ((Curve) shape).setArcDeg(arc);
            double startRad = getAttrNumValue(seg, "radius", "m");
            ((Curve) shape).setRadiusStart(startRad);
            double endRad = getAttrNumValue(seg, "end radius", "m");
            if (Double.isNaN(endRad))
            {
                ((Curve) shape).setRadiusEnd(startRad);
            } else
            {
                ((Curve) shape).setRadiusEnd(endRad);
            }
            ((Curve) shape).setMarks(getAttrStrValue(seg, "marks"));
        }
        shape.setComment(getAttrStrValue(seg, "comment"));
        String name = getSegmentName(seg);
        shape.setName(name);
        if (name.startsWith("curve "))
        {
            String tmp = name.substring(6);
            try
            {
                Integer tmpInt = Integer.parseInt(tmp);
                int i = tmpInt.intValue();
                if (i > Properties.getInstance().getCurveNameCount())
                {
                    Properties.getInstance().setCurveNameCount(i);
                }
            } catch (NumberFormatException e)
            {
                /* If what follows the word curve
                 * is not a number just ignore it */
            }
        }
        if (name.startsWith("straight "))
        {
            String tmp = name.substring(9);
            try
            {
                Integer tmpInt = Integer.parseInt(tmp);
                int i = tmpInt.intValue();
                if (i > Properties.getInstance().getStraightNameCount())
                {
                    Properties.getInstance().setStraightNameCount(i);
                }
            } catch (NumberFormatException e)
            {
                /* If what follows the word straight
                 * is not a number just ignore it */
            }
        }

        shape.setSurface(getAttrStrValue(seg, "surface"));
        shape.setPenalty(getAttrIntValue(seg, "penalty"));
        shape.setEnvMapIndex(getAttrIntValue(seg, "env map index"));
        shape.setDovFactor(getAttrNumValue(seg, "DoV factor"));

        shape.setHeightStart(getAttrNumValue(seg, "z start", "m"));
        shape.setHeightStartLeft(getAttrNumValue(seg, "z start left", "m"));
        shape.setHeightStartRight(getAttrNumValue(seg, "z start right", "m"));

        shape.setHeightEnd(getAttrNumValue(seg, "z end", "m"));
        shape.setHeightEndLeft(getAttrNumValue(seg, "z end left", "m"));
        shape.setHeightEndRight(getAttrNumValue(seg, "z end right", "m"));

		// variable track width: the main track's half widths from the center line
		shape.setWidthStartLeft(getAttrNumValue(seg, "width start left", "m"));
		shape.setWidthStartRight(getAttrNumValue(seg, "width start right", "m"));
		shape.setWidthEndLeft(getAttrNumValue(seg, "width end left", "m"));
		shape.setWidthEndRight(getAttrNumValue(seg, "width end right", "m"));
		// a road edge spline from an older editor (CSR, experimental, since removed): the
		// half widths above are what it gave, so the road is the same without it
		for (String hand : new String[] { "Left", "Right" })
		{
			Element edge = getChildWithName(seg, hand + " Road Edge");
			if (edge != null)
				skippedSegments.put(edge, "is a road edge spline, which the editor no longer has: the segment's half widths are what it "
					+ "gave and are kept, so the road doesn't change, and saving removes it");
		}

        shape.setGrade(getAttrNumValue(seg, "grade", "%"));
        shape.setBankingStart(getAttrNumValue(seg, "banking start", "deg"));
        shape.setBankingEnd(getAttrNumValue(seg, "banking end", "deg"));
        shape.setProfil(getAttrStrValue(seg, "profil"));
        shape.setProfilSteps(getAttrIntValue(seg, "profil steps"));
        shape.setProfilStepsLength(getAttrNumValue(seg, "profil steps length", "m"));
        shape.setProfilStartTangent(getAttrNumValue(seg, "profil start tangent", "%"));
        shape.setProfilEndTangent(getAttrNumValue(seg, "profil end tangent", "%"));
        shape.setProfilStartTangentLeft(getAttrNumValue(seg, "profil start tangent left", "%"));
        shape.setProfilEndTangentLeft(getAttrNumValue(seg, "profil end tangent left", "%"));
        shape.setProfilStartTangentRight(getAttrNumValue(seg, "profil start tangent right", "%"));
        shape.setProfilEndTangentRight(getAttrNumValue(seg, "profil end tangent right", "%"));

        if (trackContext.getTrackData().getHeader().getVersion() == 3)
        {
			setSideV3(seg, left, "l", false);
			setSideV3(seg, right, "r", false);
        }
        else
        {
			setSide(seg, left, "Left", false);
			setSide(seg, right, "Right", false);
        }

        return shape;
    }

    /**
     * @param el
     * @param left
     * @param string
     */
    private void setSide(Element seg, SegmentSide part,
			String sPart, boolean mainTrack)
    {
        Element el = getChildWithName(seg, sPart + " Side");
        if (el != null)
        {
            double width = getAttrNumValue(el, "width", "m");
			if (mainTrack)
			{
				// the games read only "width" for the Main Track ("start width" and
				// "end width" are segment keys), and the editor keeps it as both widths
				part.setSideStartWidth(width);
				part.setSideEndWidth(width);
			}
			else if (!trackContext.getGameType().widthSetsBothSideWidths())
			{
				// TORCS: the start width is "start width" (or else the previous end width),
				// the end width is "end width", or else "width", or else the start width
				part.setSideStartWidth(getAttrNumValue(el, "start width", "m"));
				double endWidth = getAttrNumValue(el, "end width", "m");
				if (Double.isNaN(endWidth) && !Double.isNaN(width))
				{
					endWidth = width;
					part.setEndWidthAsWidth(true);
				}
				part.setSideEndWidth(endWidth);
			}
			else if (Double.isNaN(width))
            {
                part.setSideStartWidth(getAttrNumValue(el, "start width", "m"));
                part.setSideEndWidth(getAttrNumValue(el, "end width", "m"));
            }
            else
            {
                part.setSideStartWidth(width);
                part.setSideEndWidth(width);
            }
            part.setSideSurface(getAttrStrValue(el, "surface"));
			// CSR, experimental: how high its outer edge is raised, whether its barrier is
			// kept where it is, and how its width goes along the segment
			if (!mainTrack)
				readSideExtras(el, part);
			// CSR's version 4 track, experimental: the side's strips with surfaces of their
			// own, kept like the border's start and end values, saved only with the
			// experimental preference on
			if (!mainTrack && trackContext.getCarsSportsRacing() && trackContext.getTrackData().getHeader().getVersion() == 4)
				readStrips(el, part);
			// the games only read the Main Track's banking type, not a segment's
			if (mainTrack)
				part.setSideBankingType(getAttrStrValue(el, "banking type"));
			// (some TORCS tracks have a side "type", but no game reads it: reading it as the
			// banking type would make the game use it once the track is saved)
        }

        el = getChildWithName(seg, sPart + " Border");
        if (el != null)
        {
            part.setBorderWidth(getAttrNumValue(el, "width", "m"));
            part.setBorderHeight(getAttrNumValue(el, "height", "m"));
			// CSR's version 4 loader reads a segment's border widths like a side's, when it
			// has no "width", and its heights the same way, when it has no "height" (then
			// they aren't read, so saving reports and removes them): kept even when the
			// editor's (experimental) preference doesn't use them
			if (!mainTrack && trackContext.getCarsSportsRacing() && trackContext.getTrackData().getHeader().getVersion() == 4)
			{
				if (Double.isNaN(part.getBorderWidth()))
				{
					part.setBorderStartWidth(getAttrNumValue(el, "start width", "m"));
					part.setBorderEndWidth(getAttrNumValue(el, "end width", "m"));
				}
				else
				{
					ignoreKeys(el, "start width", "end width", "CSR doesn't use it, because the border has a width, so saving removes it");
				}
				if (Double.isNaN(part.getBorderHeight()))
				{
					part.setBorderStartHeight(getAttrNumValue(el, "start height", "m"));
					part.setBorderEndHeight(getAttrNumValue(el, "end height", "m"));
				}
				else
				{
					ignoreKeys(el, "start height", "end height", "CSR doesn't use it, because the border has a height, so saving removes it");
				}
				// and its strips (BorderStrip), kept like the side's; saved only with the
				// experimental preference on
				readBorderStrips(el, part);
			}
            part.setBorderSurface(getAttrStrValue(el, "surface"));
            part.setBorderStyle(getAttrStrValue(el, "style"));
        }

        el = getChildWithName(seg, sPart + " Barrier");
        if (el != null)
        {
            part.setBarrierWidth(getAttrNumValue(el, "width", "m"));
            part.setBarrierHeight(getAttrNumValue(el, "height", "m"));
            part.setBarrierSurface(getAttrStrValue(el, "surface"));
            part.setBarrierStyle(getAttrStrValue(el, "style"));
        }
    }

	/** Reports the keys as ignored (found without reading them, so they stay unread) */
	private void ignoreKeys(Element section, String first, String second, String why)
	{
		ignoredKeys(section, why, first, second);
	}

	/** Reports the keys named as ignored, with why (see ignoreKeys) */
	private void ignoredKeys(Element section, String why, String... names)
	{
		java.util.List<String> list = java.util.Arrays.asList(names);
		for (Object o : section.getChildren())
		{
			Element key = (Element) o;
			if (list.contains(key.getAttributeValue("name")))
				ignoredKeys.put(key, why);
		}
	}

	/**
	 * CSR's version 4 track, experimental: a border's strips (BorderStrip), the
	 * numbered sections of its "Strips" section in order; one with a key it doesn't
	 * know is read without it (reported, not saved)
	 */
	private void readBorderStrips(Element border, SegmentSide part)
	{
		Element strips = getChildWithName(border, "Strips");
		if (strips == null)
			return;
		java.util.List<utils.circuit.BorderStrip> list = new java.util.ArrayList<utils.circuit.BorderStrip>();
		for (String name : numberedSections(strips))
		{
			Element strip = getChildWithName(strips, name);
			list.add(new utils.circuit.BorderStrip(getAttrStrValue(strip, "style"), getAttrNumValue(strip, "start distance", "m"),
				getAttrNumValue(strip, "end distance", "m"), getAttrNumValue(strip, "start width", "m"),
				getAttrNumValue(strip, "end width", "m"), getAttrNumValue(strip, "start height", "m"), getAttrNumValue(strip, "end height", "m"),
				getAttrStrValue(strip, "surface"), getAttrStrValue(strip, "fence style"), getAttrNumValue(strip, "fence height", "m"),
				getAttrStrValue(strip, "fence surface"), getAttrStrValue(strip, "fence position")));
		}
		part.setBorderStrips(list);
	}

	/** @return a "Strips" section's numbered sections' names, in their numbers' order */
	private static java.util.Collection<String> numberedSections(Element strips)
	{
		java.util.TreeMap<Integer, String> numbered = new java.util.TreeMap<Integer, String>();
		for (Object o : strips.getChildren())
		{
			Element child = (Element) o;
			String name = child.getAttributeValue("name");
			if (!child.getName().equals("section") || name == null)
				continue;
			try
			{
				numbered.putIfAbsent(Integer.parseInt(name.trim()), name);
			}
			catch (NumberFormatException e)
			{
				// not a numbered strip: not read, so reported and not saved
			}
		}
		return numbered.values();
	}

	/**
	 * Reads a side's "Strips" section (SideStrip): its numbered sections in number
	 * order, each with its start and end distances and widths and its surface
	 */
	private void readStrips(Element side, SegmentSide part)
	{
		Element strips = getChildWithName(side, "Strips");
		if (strips == null)
			return;
		java.util.TreeMap<Integer, String> numbered = new java.util.TreeMap<Integer, String>();
		for (Object o : strips.getChildren())
		{
			Element child = (Element) o;
			String name = child.getAttributeValue("name");
			if (!child.getName().equals("section") || name == null)
				continue;
			try
			{
				numbered.putIfAbsent(Integer.parseInt(name.trim()), name);
			}
			catch (NumberFormatException e)
			{
				// not a numbered strip: not read, so reported and not saved
			}
		}
		java.util.List<utils.circuit.SideStrip> list = new java.util.ArrayList<utils.circuit.SideStrip>();
		for (String name : numbered.values())
		{
			Element strip = getChildWithName(strips, name);
			list.add(new utils.circuit.SideStrip(getAttrNumValue(strip, "start distance", "m"), getAttrNumValue(strip, "end distance", "m"),
				getAttrNumValue(strip, "start width", "m"), getAttrNumValue(strip, "end width", "m"),
				getAttrStrValue(strip, "surface")));
		}
		part.setStrips(list);
	}

	/**
	 * CSR, experimental: a segment's side's height, barrier lock and edge mode.
	 * How high its outer edge is raised is read as a border's heights are: "height",
	 * else "start height" and "end height" (see SegmentSide.sideStartHeight).
	 */
	private void readSideExtras(Element side, SegmentSide part)
	{
		double height = getAttrNumValue(side, "height", "m");
		part.setSideStartHeight(Double.isNaN(height) ? getAttrNumValue(side, "start height", "m") : height);
		part.setSideEndHeight(Double.isNaN(height) ? getAttrNumValue(side, "end height", "m") : height);
		// and whether its barrier is kept where it is (see SegmentSide.barrierLocked)
		part.setBarrierLocked("yes".equals(getAttrStrValue(side, "barrier locked")));
		// and how its width goes along the segment (see SegmentSide.sideEdgeMode)
		part.setSideEdgeMode(getAttrStrValue(side, "edge mode"));
		part.setSideStartTangent(getAttrNumValue(side, "start tangent", "%"));
		part.setSideEndTangent(getAttrNumValue(side, "end tangent", "%"));
	}

    private Element getChildWithName(Element element,
            String name)
    {
		// the games' parameter parser keeps every value of a duplicate name, but finds the
		// first one (libs/tgf: GfHashGetStr), so use the first; the others are reported
		// once and not saved
		Element out = null;
		for (Object o : element.getChildren())
		{
			Element child = (Element) o;
			if (name.equals(child.getAttributeValue("name")))
			{
				if (out == null)
					out = child;
				else if (!child.getName().equals("section") && reportedDuplicates.add(child))
					duplicateWarnings.add(warn(child, "is in its section more than once: like the game, the first one is used, so this one isn't saved."));
			}
		}
		if (out != null)
			read.add(out);
		return out;
    }

    public String getSegmentName(Element element)
    {
        String out = null;

        if (element == null || element.getParent() == null)
        {
            return out;
        }

        String tmp = element.getParentElement().getAttribute("name").getValue();
        if (trackContext.getTrackData().getHeader().getVersion() == 3 && tmp.equals("segments"))
        {
            out = element.getAttribute("name").getValue();
        }
        else if (tmp.equals("Track Segments"))
        {
            out = element.getAttribute("name").getValue();
        }
        return out;
    }

    public String getAttrStrValue(Element element,
            String name)
    {
        String out = null;
        Element el = getChildWithName(element, name);

        try
        {
            if (isType(el, "attstr"))
            {
                out = el.getAttributeValue("val");
            }
        } catch (NullPointerException e)
        {

        }
        return out;
    }

    /**
     * Problems found while reading numbers: values the game reads differently than they
     * are written, or units it doesn't know. Shown to the user once the track is read.
     */
	// duplicate values already reported
	private final java.util.Set<Element>	reportedDuplicates	=
		java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Element, Boolean>());
	// the warnings about those, which getUnreadKeys lists too
	private final java.util.Set<String>		duplicateWarnings	= new java.util.HashSet<String>();
	// the segments skipped because they have no type the game knows, and why
	private final java.util.Map<Element, String>	skippedSegments	= new java.util.IdentityHashMap<Element, String>();
	// keys the game ignores, with why: saving removes them
	private final java.util.Map<Element, String>	ignoredKeys		= new java.util.IdentityHashMap<Element, String>();

	/**
	 * @return what the game does with a segment whose type isn't str, lft or rgt:
	 *         TORCS's version 4 loader stops; the others (TORCS's version 3 loader,
	 *         and Speed Dreams' and CSR's) have no case for it, so the segment keeps
	 *         the type and size worked out for the segment before it
	 */
	private String unknownTypeResult()
	{
		GameType game = trackContext.getGameType();
		if (game == GameType.TORCS && trackContext.getTrackData().getHeader().getVersion() >= 4)
			return "TORCS stops loading the track (\"Unknown track segment type\")";
		return game.getShortName() + " doesn't skip such a segment, but builds it with the shape of the segment before it "
			+ "(its type, length, radius and arc)";
	}

    public List<String> getWarnings()
    {
        return warnings;
    }

    /**
     * @return the warnings about values saving changes: getWarnings without the
     *         duplicate keys, which getUnreadKeys lists
     */
    public List<String> getValueWarnings()
    {
        List<String> values = new java.util.ArrayList<String>();
        for (String warning : warnings)
        {
            if (!duplicateWarnings.contains(warning))
                values.add(warning);
        }
        return values;
    }

    // where each warning is from: its key's path in the file (as getKeyPaths has
    // it), and for a value the game reads as another number, the text the file has
    private final java.util.Map<String, String>	warningPaths	= new java.util.HashMap<String, String>();
    private final java.util.Map<String, String>	warningTexts	= new java.util.HashMap<String, String>();

    /** @return the path in the file of the key the warning is about, null if none */
    public String getWarningPath(String warning)
    {
        return warningPaths.get(warning);
    }

    /**
     * @return the text the file has for the value the warning is about, when the
     *         game reads it as another number; null for other warnings
     */
    public String getWarningText(String warning)
    {
        return warningTexts.get(warning);
    }

    /** @return the key's path in the file, as getKeyPaths has it */
    private static String pathOf(Element e)
    {
        String path = e.getAttributeValue("name");
        for (Element parent = e.getParentElement(); parent != null && parent.getParentElement() != null; parent = parent.getParentElement())
            path = parent.getAttributeValue("name") + "/" + path;
        return path;
    }

    /** @return the warning, which is also added to the warnings */
    private String warn(Element e, String message)
    {
        String where = lineOf(e) > 0 ? "line " + lineOf(e) + ": " : "";
        String warning = where + "\"" + e.getAttributeValue("name") + "\" " + message;
        warnings.add(warning);
        warningPaths.put(warning, pathOf(e));
        return warning;
    }

    /**
     * Reads an attnum value the way the game does. A value that isn't a valid number is
     * read as far as it is one (like the game) and reported.
     */
    private double readNumber(Element e)
    {
        String text = e.getAttributeValue("val");
        boolean[] clean = { false };
        double value = GfParmNumbers.parse(text, clean);

        if (!clean[0])
        {
            String warning = warn(e, "has the value \"" + (text == null ? "" : text) + "\", which the game reads as " + format(value) +
                ". It is saved as " + format(value) + ".");
            warningTexts.put(warning, text == null ? "" : text);
        }
        // the game reads "nan" as a number that isn't one (its value is then undefined)
        else if (Double.isNaN(value))
        {
            warn(e, "has the value \"" + text + "\", which isn't a number, so the game can't use it, and the editor takes it as not set. Set a real value.");
        }

        return value;
    }

    private static String format(double value)
    {
        if (value == Math.rint(value) && !Double.isInfinite(value))
            return String.valueOf((long) value);
        return String.valueOf(value);
    }

    /**
     * Converts a value from the file's unit to the unit the editor keeps it in, through SI
     * like the game. No unit means SI, as it does for the game.
     */
    private double toEditorUnit(Element e, double value, String expectedUnit)
    {
        String unit = e.getAttributeValue("unit");
        List<String> unknown = new java.util.ArrayList<String>();
		double out = GfParmNumbers.convert(value, unit, expectedUnit, trackContext.getGameType(), unknown);

        for (String u : unknown)
        {
            warn(e, "uses the unit \"" + u + "\", which the game doesn't know, so like the game it is taken as SI.");
        }

        return out;
    }

    /**
     * @return the value in SI, or NaN when there is no such attnum
     */
    public double getAttrNumValue(Element element, String name)
    {
        return getAttrNumValue(element, name, null);
    }

    /**
     * @return the value and the file's unit, without converting it, or null when there is no such attnum
     */
    public DoubleValue getAttrNumUnitsValue(Element element, String name)
    {
        Element e = getChildWithName(element, name);
        if (isType(e, "attnum"))
        {
            double out = readNumber(e);

            if (!Double.isNaN(out))
            {
                return new DoubleValue(out, e.getAttributeValue("unit"));
            }
        }

        return null;
    }

    /**
     * @return the value converted to expectedUnit (SI when null), or NaN when there is no such attnum
     */
    public double getAttrNumValue(Element element, String name, String expectedUnit)
    {
        double out = Double.NaN;
        Element e = getChildWithName(element, name);
        if (isType(e, "attnum"))
        {
            out = readNumber(e);

            if (!Double.isNaN(out))
            {
                out = toEditorUnit(e, out, expectedUnit);
            }
        }
        return out;
    }

    public int getAttrIntValue(Element element, String name)
    {
    	int out = Integer.MAX_VALUE;
    	Element e = getChildWithName(element, name);
		if (isType(e, "attnum"))
    	{
			// the game reads every attnum as a number (decimal, or hexadecimal after "0x",
			// so "010" is 10, not octal 8), converts its unit and the code casts it
			double value = toEditorUnit(e, readNumber(e), null);

			if (Double.isNaN(value) || Double.isInfinite(value))
    		{
				// (a "nan" is reported by readNumber)
				if (Double.isInfinite(value))
					warn(e, "has the value \"" + e.getAttributeValue("val") + "\", too large to be a number: what the game makes of it is "
						+ "undefined. The editor uses 0. Set a real value.");
				out = 0;
    		}
			else
    		{
				if (Math.floor(value) != value)
    			{
					warn(e, "should be a whole number; the game uses " + (int) value + ".");
    			}
				out = (int) value;
    		}
    	}
    	return out;
    }
}
