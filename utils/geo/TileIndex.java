package utils.geo;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * An index of a point cloud's tiles, as the Open LiDAR Data collection on AWS (Flai)
 * has one beside each dataset's tiles: a shapefile of each tile's outline (.shp,
 * polygons on the dataset's coordinates) and its attributes (.dbf), the tile's file
 * name among them (a field, "fname"). The outlines' file is read whole, once (a
 * country's few megabytes); the attributes only the header and the records of the
 * tiles wanted (their bytes asked for: records are all as long). What's read is kept
 * on disk (CloudTerrain.KEEP_DAYS).
 */
final class TileIndex
{
	/** where the index is: its files' address without .shp or .dbf */
	final String				url;
	/** where its parts are kept between sessions (a folder of its own) */
	private final File			kept;
	/** the field of the tile's file name */
	private final String		field;

	/** the tiles' outlines (by record, from 0): west, south, east, north; null till read */
	private double[][]			boxes;
	/** the attributes: the header's length, a record's, and where the name is in one and how long */
	private int					headerLength	= -1, recordLength, nameAt, nameLength;
	/** the names read, by record (from 0) */
	private final Map<Integer, String>	names	= new HashMap<Integer, String>();

	TileIndex(String url, File kept, String field)
	{
		this.url = url;
		this.kept = kept;
		this.field = field;
	}

	/** @return the tiles' extent: west, south, east, north (the outlines' header, its first 100 bytes) */
	double[] bounds() throws IOException
	{
		return part("shp-head", ".shp", 0, 99, head -> {
			ByteBuffer h = ByteBuffer.wrap(head);
			if (h.order(ByteOrder.BIG_ENDIAN).getInt(0) != 9994)
				throw new IOException("tile index: not a shapefile: " + url + ".shp");
			h.order(ByteOrder.LITTLE_ENDIAN);
			return new double[] { h.getDouble(36), h.getDouble(44), h.getDouble(52), h.getDouble(60) };
		});
	}

	/** @return the file names of the tiles over places wanted (their outlines' boxes, the dataset's coordinates) */
	List<String> tiles(CloudTerrain.Wanted wanted) throws IOException
	{
		double[][] all = boxes();
		List<String> out = new ArrayList<String>();
		for (int i = 0; i < all.length; i++)
		{
			double[] b = all[i];
			if (b != null && wanted.near(b[0], b[1], b[2], b[3]))
				out.add(name(i));
		}
		return out;
	}

	/** @return the outlines, read once */
	private synchronized double[][] boxes() throws IOException
	{
		if (boxes != null)
			return boxes;
		return boxes = CloudTerrain.read(new File(kept, "shp"), () -> Web.get(url + ".shp"), this::readBoxes);
	}

	/** @return the outlines' boxes, from the whole file of them */
	private double[][] readBoxes(byte[] shp) throws IOException
	{
		ByteBuffer b = ByteBuffer.wrap(shp);
		// the header says how long the file is (in 16 bit words)
		if (shp.length < 100 || b.getInt(0) != 9994 || 2L * b.getInt(24) > shp.length)
			throw new IOException("tile index: not a shapefile, or cut short: " + url + ".shp");
		List<double[]> out = new ArrayList<double[]>();
		for (int at = 100; at + 8 <= shp.length;)
		{
			b.order(ByteOrder.BIG_ENDIAN);
			int length = 2 * b.getInt(at + 4);
			if (length < 4 || at + 8 + length > shp.length)
				break;
			b.order(ByteOrder.LITTLE_ENDIAN);
			int type = b.getInt(at + 8);
			// (a null shape has no outline)
			out.add(type == 0 || length < 36 ? null : new double[] { b.getDouble(at + 12), b.getDouble(at + 20), b.getDouble(at + 28), b.getDouble(at + 36) });
			at += 8 + length;
		}
		return out.toArray(new double[out.size()][]);
	}

	/** @return a tile's file name, from its record */
	private String name(int record) throws IOException
	{
		synchronized (this)
		{
			String n = names.get(record);
			if (n != null)
				return n;
			if (headerLength < 0)
				readHeader();
		}
		long at = headerLength + (long) record * recordLength;
		String n = part("dbf-" + record, ".dbf", at, at + recordLength - 1, r -> new String(r, nameAt, nameLength, StandardCharsets.ISO_8859_1).trim());
		synchronized (this)
		{
			names.put(record, n);
		}
		return n;
	}

	/** Reads the attributes' header: where the name field is. */
	private void readHeader() throws IOException
	{
		ByteBuffer start = ByteBuffer.wrap(part("dbf-start", ".dbf", 0, 31, b -> b)).order(ByteOrder.LITTLE_ENDIAN);
		int length = start.getShort(8) & 0xffff, record = start.getShort(10) & 0xffff;
		byte[] h = part("dbf-head", ".dbf", 0, length - 1, b -> b);
		// the fields, 32 bytes each, after the first 32; a record starts with its deletion mark
		int at = 1;
		for (int f = 32; f + 32 <= h.length && h[f] != 0x0d; f += 32)
		{
			int end = f;
			while (end < f + 11 && h[end] != 0)
				end++;
			String name = new String(h, f, end - f, StandardCharsets.ISO_8859_1);
			int size = h[f + 16] & 0xff;
			if (name.equalsIgnoreCase(field))
			{
				nameAt = at;
				nameLength = size;
				recordLength = record;
				headerLength = length;
				return;
			}
			at += size;
		}
		throw new IOException("tile index: no " + field + " field: " + url + ".dbf");
	}

	/** @return what's in a part of one of the index's files (all its bytes there): kept, else downloaded and kept (CloudTerrain.read) */
	private <T> T part(String name, String extension, long first, long last, CloudTerrain.Parse<T> parse) throws IOException
	{
		return CloudTerrain.read(new File(kept, name), () -> Web.getRange(url + extension, first, last), bytes -> {
			if (bytes.length != last - first + 1)
				throw new IOException("tile index: " + name + " cut short: " + url + extension);
			return parse.parse(bytes);
		});
	}
}
