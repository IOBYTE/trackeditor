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
			lines.add(OSM + " (the track's layout, and what else was imported from it: borders, barriers, the pit lane).");

		String edge = sourceIn(edgeLine);
		if (edge != null)
			lines.add("Track heights: " + edge + modified("sampled along the track's edges"));

		BarrierHeights barrier = BarrierHeights.read(new File(folder, BARRIER_HEIGHTS));
		if (barrier != null && barrier.credit != null && !barrier.credit.isEmpty())
			lines.add("Barrier side heights: " + barrier.credit + extra(barrier.credit) + modified("sampled along the barriers"));

		if (elevationMap != null && !elevationMap.trim().isEmpty())
		{
			String map = readMapCredit(new File(trackPath, elevationMap.trim()));
			if (map != null)
				lines.add("Terrain elevation map (" + elevationMap.trim() + "): " + map + extra(map) + ".");
		}
		return lines;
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
		return "; modified: " + how + ".";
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
