package utils.geo;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Invisible barriers drawn with OpenStreetMap's barriers, kept in the track's
 * source folder (SAVED, not in the track's file): the barrier import matches the
 * sides to them as to OpenStreetMap's, as invisible barriers (CSR: the cars hit
 * them; the other games: the sides end there with no barrier).
 * <ul>
 * <li>yours: drawn in the 2D view (or the editor's, changed there), always used</li>
 * <li>the editor's: the ones the barrier import added itself, across gaps between
 * barriers' ends, as it last matched them: kept to show, as the import makes them
 * again each time</li>
 * <li>removed: the editor's that were deleted or changed in the 2D view (by their
 * ends): the import doesn't add those again</li>
 * </ul>
 * One of yours can be given a kind of barrier (Set barrier type in the 2D view):
 * it's then built as that barrier along it, not an invisible one (a barrier
 * OpenStreetMap is missing).
 * <p>
 * In latitude and longitude, so they stay put when the track is placed again.
 */
public final class InvisibleBarriers
{
	/** the file in the track's source folder */
	public static final String	SAVED	= "invisible_barriers.json";

	/** one invisible barrier: its points */
	public static final class Line
	{
		/** whether it's yours (drawn, or changed), not the editor's */
		public final boolean	yours;
		public final double[]	lat, lon;
		/**
		 * the kind of barrier you've said it is (BarrierTypes.KINDS, Set barrier type):
		 * built as that barrier along it, its middle; null for an invisible one
		 */
		public String			kind;

		public Line(boolean yours, double[] lat, double[] lon)
		{
			if (lat.length != lon.length)
				throw new IllegalArgumentException("as many latitudes as longitudes");
			this.yours = yours;
			this.lat = lat;
			this.lon = lon;
		}
	}

	public final List<Line>		lines	= new ArrayList<Line>();
	/** the editor's ones removed: each its two ends, latitude and longitude of one, then of the other */
	public final List<double[]>	removed	= new ArrayList<double[]>();

	/** @return yours */
	public List<Line> yours()
	{
		List<Line> l = new ArrayList<Line>();
		for (Line line : lines)
			if (line.yours)
				l.add(line);
		return l;
	}

	/** @return the editor's */
	public List<Line> editors()
	{
		List<Line> l = new ArrayList<Line>();
		for (Line line : lines)
			if (!line.yours)
				l.add(line);
		return l;
	}

	/** @return the file's, or none when it's not there; @throws IOException when it can't be read */
	public static InvisibleBarriers read(File file) throws IOException
	{
		InvisibleBarriers b = new InvisibleBarriers();
		if (file == null || !file.isFile())
			return b;
		Object root = Json.parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
		List<Object> lines = Json.array(root, "lines");
		if (lines != null)
			for (Object o : lines)
			{
				double[] lat = numbers(Json.array(o, "lat")), lon = numbers(Json.array(o, "lon"));
				if (lat != null && lon != null && lat.length == lon.length && lat.length >= 2)
				{
					Line line = new Line(!"editor".equals(Json.string(o, "by")), lat, lon);
					String kind = Json.string(o, "kind");
					if (kind != null && BarrierTypes.known(kind) && !BarrierTypes.NONE.equals(kind))
						line.kind = kind;
					b.lines.add(line);
				}
			}
		List<Object> removed = Json.array(root, "removed");
		if (removed != null)
			for (Object o : removed)
			{
				double[] ends = numbers(o instanceof List ? cast(o) : null);
				if (ends != null && ends.length == 4)
					b.removed.add(ends);
			}
		return b;
	}

	@SuppressWarnings("unchecked")
	private static List<Object> cast(Object o)
	{
		return (List<Object>) o;
	}

	private static double[] numbers(List<Object> list)
	{
		if (list == null)
			return null;
		double[] v = new double[list.size()];
		for (int i = 0; i < v.length; i++)
		{
			Object o = list.get(i);
			if (!(o instanceof Number))
				return null;
			v[i] = ((Number) o).doubleValue();
		}
		return v;
	}

	/** Writes them (the source folder made if need be); none at all removes the file. */
	public void write(File file) throws IOException
	{
		if (lines.isEmpty() && removed.isEmpty())
		{
			Files.deleteIfExists(file.toPath());
			return;
		}
		StringBuilder s = new StringBuilder("{\n  \"about\": \"Invisible barriers with OpenStreetMap's barriers (the track editor's barrier import):"
			+ " yours (drawn in the 2D view), the editor's (added across gaps), and the editor's removed (by their ends)\",\n  \"lines\": [");
		for (int i = 0; i < lines.size(); i++)
		{
			Line line = lines.get(i);
			s.append(i == 0 ? "\n" : ",\n").append("    {\"by\": \"").append(line.yours ? "you" : "editor").append("\", \"lat\": ");
			numbers(s, line.lat);
			s.append(", \"lon\": ");
			numbers(s, line.lon);
			if (line.kind != null)
				s.append(", \"kind\": \"").append(line.kind.replace("\"", "")).append('"');
			s.append('}');
		}
		s.append(lines.isEmpty() ? "],\n  \"removed\": [" : "\n  ],\n  \"removed\": [");
		for (int i = 0; i < removed.size(); i++)
		{
			s.append(i == 0 ? "\n    " : ",\n    ");
			numbers(s, removed.get(i));
		}
		s.append(removed.isEmpty() ? "]\n}\n" : "\n  ]\n}\n");
		utils.SourceFolder.makeFolderOf(file);
		File part = new File(file.getPath() + ".part");
		Files.write(part.toPath(), s.toString().getBytes(StandardCharsets.UTF_8));
		Files.move(part.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
	}

	private static void numbers(StringBuilder s, double[] v)
	{
		s.append('[');
		for (int i = 0; i < v.length; i++)
			s.append(i == 0 ? "" : ", ").append(String.format(Locale.US, "%.8f", v[i]));
		s.append(']');
	}
}
