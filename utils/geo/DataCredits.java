package utils.geo;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Where a track's imported data comes from, and the credits its licences ask for
 * when the track is shared: OpenStreetMap's (ODbL) for what was imported from it,
 * and the elevation sources' for the heights. Found from what the imports keep in
 * the track's source folder (utils.SourceFolder) and the credit in the elevation
 * map's PNG (ElevationMap.write), so a track imported before the credits were
 * written gets them too. Saved as a comment in the track's file (no key: the game
 * doesn't read it).
 */
public final class DataCredits
{
	/** the OpenStreetMap credit, as the OSM Foundation's attribution guideline suggests it */
	public static final String	OSM			= "Contains information from OpenStreetMap, which is made available at openstreetmap.org "
		+ "under the Open Database License (ODbL): https://www.openstreetmap.org/copyright";

	/** OpenStreetMap downloads kept in the source folder (gui.OsmImportDialog's and gui.OsmFeaturesDialog's) */
	static final String[]		OSM_FILES	= { "osm_raceways.json", "osm_roads.json", "osm_barriers.json" };
	/** the import's edge heights (gui.OsmImportDialog.HEIGHTS_SAVED) */
	static final String			EDGE_HEIGHTS	= "edge_heights.csv";
	/** the barrier import's ground heights (BarrierHeights.SAVED) */
	static final String			BARRIER_HEIGHTS	= "osm_elevations.json";

	private DataCredits()
	{
	}

	/**
	 * @param trackPath the track's folder
	 * @param elevationMap the Terrain Generation's elevation map, a file in the track's folder; null for none
	 * @return the credits, a line each; empty when the track has no imported data
	 */
	public static List<String> of(String trackPath, String elevationMap)
	{
		List<String> lines = new ArrayList<String>();
		if (trackPath == null || trackPath.isEmpty())
			return lines;
		File folder = new File(trackPath, utils.SourceFolder.NAME);

		// the import's edge heights: the first comment line says where the center line
		// and the heights are from (EdgeHeights.writeBounds), as the older name_bounds_3d.csv did
		String edgeLine = null;
		List<File> edgeFiles = new ArrayList<File>();
		edgeFiles.add(new File(folder, EDGE_HEIGHTS));
		File[] older = folder.listFiles((dir, name) -> name.endsWith("_bounds_3d.csv"));
		if (older != null)
			for (File f : older)
				edgeFiles.add(f);
		for (File f : edgeFiles)
		{
			edgeLine = firstComment(f);
			if (edgeLine != null)
				break;
		}

		boolean osm = edgeLine != null && edgeLine.contains("OpenStreetMap");
		for (String name : OSM_FILES)
			osm |= new File(folder, name).isFile();
		if (osm)
			lines.add(OSM + " (the track's layout, and what else was imported from it: borders, barriers, the pit lane)" + osmDates(folder) + ".");

		String edge = sourceIn(edgeLine);
		if (edge != null)
			lines.add("Track heights: " + edge + modified("sampled along the track's edges") + downloaded(edgeFile(edgeFiles)) + ".");

		File barrierFile = new File(folder, BARRIER_HEIGHTS);
		BarrierHeights barrier = BarrierHeights.read(barrierFile);
		if (barrier != null && barrier.credit != null && !barrier.credit.isEmpty())
			lines.add("Barrier side heights: " + barrier.credit + extra(barrier.credit) + modified("sampled along the barriers") + downloaded(barrierFile) + ".");

		if (elevationMap != null && !elevationMap.trim().isEmpty())
		{
			File mapFile = new File(trackPath, elevationMap.trim());
			String map = readMapCredit(mapFile);
			if (map != null)
				lines.add("Terrain elevation map (" + elevationMap.trim() + "): " + map + extra(map) + "; made " + date(mapFile.lastModified()) + ".");
		}

		String image = backgroundImage(trackPath, folder);
		if (image != null)
			lines.add(image);
		return lines;
	}

	/**
	 * the background image's record in the source folder (gui.BackgroundImageDialog
	 * writes it when it gets one): lines "image: ", "source: ", "credit: " and
	 * "downloaded: " (ISO 8601, UTC)
	 */
	public static final String	BACKGROUND_IMAGE	= "background_image.txt";
	/** the background image's name when it's got without a record (the dialog's default) */
	static final String			DEFAULT_IMAGE		= "background.jpg";

	/**
	 * Keeps where a background image came from and when, in the track's source
	 * folder (BACKGROUND_IMAGE). Not kept when it can't be written: the track's
	 * file then gives the image's date only.
	 */
	public static void keepBackgroundImage(String trackPath, String image, String source, String credit)
	{
		File file = utils.SourceFolder.file(trackPath, BACKGROUND_IMAGE);
		if (file == null)
			return;
		StringBuilder s = new StringBuilder();
		s.append("image: ").append(image).append('\n');
		s.append("source: ").append(source == null ? "" : source.replace('\n', ' ')).append('\n');
		s.append("credit: ").append(credit == null ? "" : credit.replace('\n', ' ')).append('\n');
		s.append("downloaded: ").append(java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)).append('\n');
		try
		{
			utils.SourceFolder.makeFolderOf(file);
			Files.write(file.toPath(), s.toString().getBytes(StandardCharsets.UTF_8));
		}
		catch (IOException | RuntimeException e)
		{
			// the image's date only
		}
	}

	/**
	 * @return the background image's line: its source and when it was downloaded, as
	 *         its record has them; else, for the dialog's default image there without
	 *         one, the file's date; null for none. It's the editor's 2D view's, not the
	 *         game's: listed for when it was taken against the other data's dates.
	 */
	static String backgroundImage(String trackPath, File folder)
	{
		java.util.Map<String, String> record = new java.util.HashMap<String, String>();
		File recordFile = new File(folder, BACKGROUND_IMAGE);
		if (recordFile.isFile())
			try
			{
				for (String line : Files.readAllLines(recordFile.toPath(), StandardCharsets.UTF_8))
				{
					int colon = line.indexOf(": ");
					if (colon > 0)
						record.put(line.substring(0, colon), line.substring(colon + 2).trim());
				}
			}
			catch (IOException | RuntimeException e)
			{
				record.clear();
			}
		String name = record.containsKey("image") ? record.get("image") : DEFAULT_IMAGE;
		File image = new File(trackPath, name);
		if (!image.isFile())
			return null;
		String source = record.get("source"), credit = record.get("credit"), when = record.get("downloaded");
		StringBuilder s = new StringBuilder("Background image (" + name + ", the editor's 2D view's, not the game's): ");
		if (source == null || source.isEmpty())
			s.append("its source not recorded; the file is dated ").append(date(image.lastModified()));
		else
		{
			s.append(source);
			if (credit != null && !credit.isEmpty() && !credit.equals(source))
				s.append(" (").append(credit).append(')');
			s.append("; downloaded ").append(when == null || when.length() < 10 ? date(image.lastModified()) : when.substring(0, 10));
		}
		return s.append("; when the photos were taken isn't given.").toString();
	}

	/** @return the edge heights' file the first comment was read from: the first that's there */
	private static File edgeFile(List<File> files)
	{
		for (File f : files)
			if (firstComment(f) != null)
				return f;
		return null;
	}

	/** @return "; downloaded" and the file's date (when it was written: when its heights were got); empty when it isn't there */
	private static String downloaded(File file)
	{
		return file == null || !file.isFile() ? "" : "; downloaded " + date(file.lastModified());
	}

	/** @return a time (ms since 1970) as its date, UTC (2026-12-24) */
	static String date(long ms)
	{
		return java.time.Instant.ofEpochMilli(ms).toString().substring(0, 10);
	}

	/** what was read from an OpenStreetMap download, by its path, and the file's size and date it was read at */
	private static final java.util.Map<String, Object[]>	OSM_READ	= new java.util.HashMap<String, Object[]>();

	/**
	 * @return when the OpenStreetMap downloads' data is from: each download's "data as
	 *         of" (Overpass's timestamp_osm_base), and the range of dates its ways were
	 *         last edited (the raceways' for the raceways); empty when none says
	 */
	static String osmDates(File folder)
	{
		StringBuilder s = new StringBuilder();
		String[] what = { "raceways", "roads", "barriers and the rest" };
		for (int k = 0; k < OSM_FILES.length; k++)
		{
			String[] dates = osmFileDates(new File(folder, OSM_FILES[k]), k == 0);
			if (dates == null)
				continue;
			s.append(s.length() == 0 ? "; OpenStreetMap's data: " : "; ").append(what[k]);
			if (dates[0] != null)
				s.append(" as of ").append(dates[0]);
			if (dates[1] != null)
				s.append(dates[0] != null ? "," : "").append(dates[1].equals(dates[2]) ? " last edited " + dates[1]
					: " last edited from " + dates[1] + " to " + dates[2]);
		}
		return s.toString();
	}

	/**
	 * @param raceways whether only the raceways' ways (highway=raceway, area:highway=raceway) count for the edits
	 * @return a download's data as of, and its ways' first and last edit dates (each null when it doesn't say); null when it isn't there
	 */
	static synchronized String[] osmFileDates(File file, boolean raceways)
	{
		if (!file.isFile())
			return null;
		Object[] kept = OSM_READ.get(file.getPath());
		if (kept != null && (Long) kept[0] == file.length() && (Long) kept[1] == file.lastModified())
			return (String[]) kept[2];
		String[] dates = { null, null, null };
		try
		{
			Object root = Json.parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
			String base = Json.string(Json.object(root, "osm3s"), "timestamp_osm_base");
			if (base != null && base.length() >= 10)
				dates[0] = base.substring(0, 10);
			List<Object> elements = Json.array(root, "elements");
			if (elements != null)
				for (Object e : elements)
				{
					if (!"way".equals(Json.string(e, "type")))
						continue;
					java.util.Map<String, Object> tags = Json.object(e, "tags");
					if (raceways && (tags == null || !"raceway".equals(Json.string(tags, "highway")) && !"raceway".equals(Json.string(tags, "area:highway"))))
						continue;
					String t = Json.string(e, "timestamp");
					if (t == null || t.length() < 10)
						continue;
					t = t.substring(0, 10);
					if (dates[1] == null || t.compareTo(dates[1]) < 0)
						dates[1] = t;
					if (dates[2] == null || t.compareTo(dates[2]) > 0)
						dates[2] = t;
				}
		}
		catch (IOException | RuntimeException e)
		{
			// says nothing
		}
		OSM_READ.put(file.getPath(), new Object[] { file.length(), file.lastModified(), dates });
		return dates;
	}

	/**
	 * the PNG text keyword an elevation map's credit is kept under (ElevationMap.write):
	 * here, so the checker reads it without ElevationMap, which needs the editor's window
	 * code (utils.check.ImportGuard)
	 */
	public static final String	CREDIT_KEY	= "Source";

	/** @return where an elevation map's heights come from, as ElevationMap.write keeps it in its PNG; null when it says nothing or can't be read */
	public static String readMapCredit(File file)
	{
		if (file == null || !file.isFile())
			return null;
		try (javax.imageio.stream.ImageInputStream in = javax.imageio.ImageIO.createImageInputStream(file))
		{
			java.util.Iterator<javax.imageio.ImageReader> readers = javax.imageio.ImageIO.getImageReaders(in);
			if (!readers.hasNext())
				return null;
			javax.imageio.ImageReader reader = readers.next();
			try
			{
				reader.setInput(in);
				javax.imageio.metadata.IIOMetadata metadata = reader.getImageMetadata(0);
				if (metadata == null || !java.util.Arrays.asList(metadata.getMetadataFormatNames()).contains("javax_imageio_png_1.0"))
					return null;
				org.w3c.dom.Node root = metadata.getAsTree("javax_imageio_png_1.0");
				for (org.w3c.dom.Node chunk = root.getFirstChild(); chunk != null; chunk = chunk.getNextSibling())
				{
					if (!"iTXt".equals(chunk.getNodeName()) && !"tEXt".equals(chunk.getNodeName()))
						continue;
					for (org.w3c.dom.Node entry = chunk.getFirstChild(); entry != null; entry = entry.getNextSibling())
					{
						if (!(entry instanceof javax.imageio.metadata.IIOMetadataNode))
							continue;
						javax.imageio.metadata.IIOMetadataNode e = (javax.imageio.metadata.IIOMetadataNode) entry;
						String value = e.getAttribute(e.hasAttribute("text") ? "text" : "value");
						if (CREDIT_KEY.equals(e.getAttribute("keyword")) && value != null && !value.isEmpty())
							return value;
					}
				}
				return null;
			}
			finally
			{
				reader.dispose();
			}
		}
		catch (IOException | RuntimeException e)
		{
			return null;
		}
	}

	/** @return the lines as the track's file's comment: a heading and a line each; null for none */
	public static String comment(List<String> lines)
	{
		if (lines == null || lines.isEmpty())
			return null;
		StringBuilder s = new StringBuilder("\nData sources (their licences ask for these credits when the track is shared):\n");
		for (String line : lines)
			s.append("  ").append(line).append('\n');
		// "--" can't be in an XML comment
		return s.toString().replace("--", "- -");
	}

	/** @return the elevation source's credit a line names, with what the licence asks for besides; null for none */
	static String sourceIn(String line)
	{
		if (line == null)
			return null;
		for (ElevationSource s : ElevationSource.ALL)
			if (line.contains(s.credit))
				return s.credit + extra(s.credit);
		return null;
	}

	/**
	 * @return what a source's terms ask for besides its credit: Open-Meteo's free API
	 *         licence (CC BY 4.0, non-commercial use); GSI's statement that its tiles
	 *         were processed, in its own words
	 */
	static String extra(String credit)
	{
		String s = "";
		if (credit.contains("Open-Meteo"))
			s += " (Open-Meteo.com, CC BY 4.0; its free API is for non-commercial use)";
		if (credit.contains("Geospatial Information Authority of Japan"))
			s += " (地理院タイル（標高タイル）を加工して作成)";
		return s;
	}

	private static String modified(String how)
	{
		return "; modified: " + how;
	}

	/** @return a file's first line when it's a comment (#), without the #; null otherwise */
	static String firstComment(File file)
	{
		if (!file.isFile())
			return null;
		try (BufferedReader in = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8))
		{
			String line = in.readLine();
			return line != null && line.startsWith("#") ? line.substring(1).trim() : null;
		}
		catch (IOException | RuntimeException e)
		{
			return null;
		}
	}
}
