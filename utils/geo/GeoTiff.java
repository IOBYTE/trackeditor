package utils.geo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Reads a one-band GeoTIFF of heights (Java 8 has no TIFF reader): strips or
 * tiles, uncompressed, LZW, Deflate or PackBits, with or without a predictor,
 * 8 to 64 bit integers or floats. Where it is comes from its tie point and pixel
 * scale (a north-up grid); its no-data value from GDAL's tag.
 */
public final class GeoTiff
{
	public final int		width, height;
	/** the heights, row by row from the top */
	public final float[]	values;
	/** the top left corner of the top left pixel, and the pixel size (map units) */
	public final double		left, top, pixelX, pixelY;
	/** no data: NaN, or the file's value */
	public final double		noData;

	private GeoTiff(int width, int height, float[] values, double left, double top, double pixelX, double pixelY, double noData)
	{
		this.width = width;
		this.height = height;
		this.values = values;
		this.left = left;
		this.top = top;
		this.pixelX = pixelX;
		this.pixelY = pixelY;
		this.noData = noData;
	}

	/**
	 * @return the height at x, y (map units), interpolated between the four
	 *         pixels around, or NaN outside or where there's no data
	 */
	public double at(double x, double y)
	{
		double fx = (x - left) / pixelX - 0.5, fy = (top - y) / pixelY - 0.5;
		int c0 = (int) Math.floor(fx), r0 = (int) Math.floor(fy);
		if (c0 < -1 || r0 < -1 || c0 >= width || r0 >= height)
			return Double.NaN;
		double tx = fx - c0, ty = fy - r0;
		double sum = 0, weights = 0;
		for (int dr = 0; dr <= 1; dr++)
			for (int dc = 0; dc <= 1; dc++)
			{
				int r = Math.max(0, Math.min(height - 1, r0 + dr)), c = Math.max(0, Math.min(width - 1, c0 + dc));
				double v = values[r * width + c];
				if (Double.isNaN(v) || v == noData || Math.abs(v) > 1e30)
					continue;
				double w = (dc == 0 ? 1 - tx : tx) * (dr == 0 ? 1 - ty : ty);
				sum += w * v;
				weights += w;
			}
		// no data around, or only a little: none
		return weights > 0.5 ? sum / weights : Double.NaN;
	}

	public static GeoTiff read(byte[] bytes) throws IOException
	{
		return read(bytes, null);
	}

	/**
	 * @param box where the image is when the file doesn't say: left, bottom, right,
	 *            top (map units), or null to need the file's georeference
	 */
	public static GeoTiff read(byte[] bytes, double[] box) throws IOException
	{
		return read(bytes, box, null);
	}

	/**
	 * Reads only part of a georeferenced file: the blocks it's in decoded, none
	 * other (a 5 km LIDAR tile read a square at a time, say)
	 * @param window the part: its left and top edges (map units, on the file's
	 *            pixel edges), and its width and height in the file's pixels;
	 *            pixels outside the file are no data (NaN)
	 */
	public static GeoTiff readWindow(byte[] bytes, double left, double top, int width, int height) throws IOException
	{
		return read(bytes, null, new double[] { left, top, width, height });
	}

	/** @return an image made from heights (row by row from the top), with no data NaN */
	public static GeoTiff of(int width, int height, float[] values, double left, double top, double pixelX, double pixelY)
	{
		return new GeoTiff(width, height, values, left, top, pixelX, pixelY, Double.NaN);
	}

	/** Reads a file or a part of it; one cut short or damaged is an IOException too, whatever goes wrong in it. */
	private static GeoTiff read(byte[] bytes, double[] box, double[] window) throws IOException
	{
		try
		{
			return parse(bytes, box, window);
		}
		catch (RuntimeException e)
		{
			throw new IOException("TIFF: cut short or damaged (" + bytes.length + " bytes)", e);
		}
	}

	private static GeoTiff parse(byte[] bytes, double[] box, double[] window) throws IOException
	{
		if (bytes.length < 8)
			throw new IOException("not a TIFF");
		ByteBuffer b = ByteBuffer.wrap(bytes);
		if (bytes[0] == 'I' && bytes[1] == 'I')
			b.order(ByteOrder.LITTLE_ENDIAN);
		else if (bytes[0] == 'M' && bytes[1] == 'M')
			b.order(ByteOrder.BIG_ENDIAN);
		else
			throw new IOException("not a TIFF");
		int magic = b.getShort(2) & 0xffff;
		boolean big = magic == 43;
		if (magic != 42 && !big)
			throw new IOException("not a TIFF");
		long ifd = big ? b.getLong(8) : b.getInt(4) & 0xffffffffL;
		Map<Integer, long[]> tags = new HashMap<Integer, long[]>();
		Map<Integer, double[]> doubles = new HashMap<Integer, double[]>();
		Map<Integer, String> texts = new HashMap<Integer, String>();
		int count = (int) (big ? b.getLong((int) ifd) : b.getShort((int) ifd) & 0xffff);
		int at = (int) ifd + (big ? 8 : 2);
		for (int i = 0; i < count; i++, at += big ? 20 : 12)
		{
			int tag = b.getShort(at) & 0xffff, type = b.getShort(at + 2) & 0xffff;
			long n = big ? b.getLong(at + 4) : b.getInt(at + 4) & 0xffffffffL;
			int size = typeSize(type);
			long bytesNeeded = n * size;
			// (a damaged count: nothing that long is in the file)
			if (n < 0 || n > bytes.length || bytesNeeded > bytes.length)
				throw new IOException("TIFF: cut short or damaged (a tag longer than the file)");
			int valueAt = bytesNeeded <= (big ? 8 : 4) ? at + (big ? 12 : 8) : (int) (big ? b.getLong(at + 12) : b.getInt(at + 8) & 0xffffffffL);
			if (type == 2)
			{
				byte[] s = new byte[(int) n];
				System.arraycopy(bytes, valueAt, s, 0, (int) n);
				texts.put(tag, new String(s, "ISO-8859-1").replace("\0", "").trim());
				continue;
			}
			if (type == 11 || type == 12)
			{
				double[] d = new double[(int) n];
				for (int k = 0; k < n; k++)
					d[k] = type == 11 ? b.getFloat(valueAt + 4 * k) : b.getDouble(valueAt + 8 * k);
				doubles.put(tag, d);
				continue;
			}
			long[] v = new long[(int) n];
			for (int k = 0; k < n; k++)
			{
				int p = valueAt + k * size;
				switch (type)
				{
					case 1:
					case 7:
						v[k] = bytes[p] & 0xff;
						break;
					case 6:
						v[k] = bytes[p];
						break;
					case 3:
						v[k] = b.getShort(p) & 0xffff;
						break;
					case 8:
						v[k] = b.getShort(p);
						break;
					case 4:
					case 13:
						v[k] = b.getInt(p) & 0xffffffffL;
						break;
					case 9:
						v[k] = b.getInt(p);
						break;
					case 16:
					case 17:
					case 18:
						v[k] = b.getLong(p);
						break;
					default:
						v[k] = 0;
				}
			}
			tags.put(tag, v);
		}

		int width = (int) one(tags, 256, -1), height = (int) one(tags, 257, -1);
		int bits = (int) one(tags, 258, 1);
		int compression = (int) one(tags, 259, 1);
		int samples = (int) one(tags, 277, 1);
		int predictor = (int) one(tags, 317, 1);
		int format = (int) one(tags, 339, 1);
		if (width <= 0 || height <= 0)
			throw new IOException("TIFF: no size");
		if (samples != 1)
			throw new IOException("TIFF: " + samples + " bands, one expected");
		int bytesPer = bits / 8;
		if (bits % 8 != 0 || bytesPer < 1 || bytesPer > 8)
			throw new IOException("TIFF: " + bits + " bit samples");

		double[] scale = doubles.get(33550), tie = doubles.get(33922), transform = doubles.get(34264);
		if ((scale == null || tie == null || tie.length < 6) && transform != null && transform.length >= 8 && transform[1] == 0
			&& transform[4] == 0)
		{
			// a transformation matrix (GeoServer's), not rotated: x = m0 i + m3, y = m5 j + m7
			scale = new double[] { transform[0], -transform[5] };
			tie = new double[] { 0, 0, 0, transform[3], transform[7], 0 };
		}
		boolean georeferenced = scale != null && tie != null && tie.length >= 6;
		if (!georeferenced)
		{
			if (box == null || window != null)
				throw new IOException("TIFF: not georeferenced (no pixel scale or tie point)");
			scale = new double[] { (box[2] - box[0]) / width, (box[3] - box[1]) / height };
			tie = new double[] { 0, 0, 0, box[0], box[3], 0 };
		}
		// the tie point: raster i, j at map x, y; pixel is area unless the file says
		// point (then the tie is at the pixel's center)
		double left = tie[3] - tie[0] * scale[0], top = tie[4] + tie[1] * scale[1];
		long[] geoKeys = tags.get(34735);
		if (geoKeys != null)
			for (int i = 4; i + 3 < geoKeys.length; i += 4)
				if (geoKeys[i] == 1025 && geoKeys[i + 3] == 2)
				{
					left -= scale[0] / 2;
					top += scale[1] / 2;
				}
		double noData = Double.NaN;
		String nd = texts.get(42113);
		if (nd != null)
		{
			try
			{
				noData = Double.parseDouble(nd);
			}
			catch (NumberFormatException e)
			{
				// none
			}
		}
		// a window: where it is in the file, in its pixels (the window's pixels, as the file's, must be the file's)
		int outW = width, outH = height, offX = 0, offY = 0;
		if (window != null)
		{
			offX = (int) Math.round((window[0] - left) / scale[0]);
			offY = (int) Math.round((top - window[1]) / scale[1]);
			if (Math.abs(left + offX * scale[0] - window[0]) > 1e-3 * Math.abs(scale[0]) || Math.abs(top - offY * scale[1] - window[1]) > 1e-3 * Math.abs(scale[1]))
				throw new IOException("TIFF: the part isn't on the file's pixels");
			outW = (int) window[2];
			outH = (int) window[3];
		}
		boolean tiled = tags.containsKey(322);
		int blockW = tiled ? (int) one(tags, 322, 0) : width;
		int blockH = tiled ? (int) one(tags, 323, 0) : (int) Math.min(height, one(tags, 278, height));
		long[] offsets = tags.get(tiled ? 324 : 273), counts = tags.get(tiled ? 325 : 279);
		if (offsets == null || counts == null)
			throw new IOException("TIFF: no image data");
		int across = (width + blockW - 1) / blockW;

		float[] values = new float[outW * outH];
		if (window != null)
			java.util.Arrays.fill(values, Float.NaN);
		for (int k = 0; k < offsets.length; k++)
		{
			if (window != null)
			{
				// only the blocks the window's in
				int bx0 = tiled ? (k % across) * blockW : 0, by0 = tiled ? (k / across) * blockH : k * blockH;
				if (bx0 >= offX + outW || bx0 + blockW <= offX || by0 >= offY + outH || by0 + blockH <= offY)
					continue;
			}
			int rowsHere = tiled ? blockH : Math.min(blockH, height - k * blockH);
			// a block left out (sparse, as GDAL writes one with no data): no data
			if (counts[k] == 0 || offsets[k] == 0)
			{
				int bx = tiled ? (k % across) * blockW : 0, by = tiled ? (k / across) * blockH : k * blockH;
				for (int y = by; y < by + rowsHere && y < height; y++)
					for (int x = bx; x < bx + blockW && x < width; x++)
					{
						int ox = x - offX, oy = y - offY;
						if (ox >= 0 && oy >= 0 && ox < outW && oy < outH)
							values[oy * outW + ox] = Float.NaN;
					}
				continue;
			}
			byte[] raw = new byte[(int) counts[k]];
			System.arraycopy(bytes, (int) offsets[k], raw, 0, raw.length);
			int expected = blockW * rowsHere * bytesPer;
			byte[] block = decompress(raw, compression, expected);
			if (block.length < expected)
				throw new IOException("TIFF: a block is short");
			undoPredictor(block, predictor, blockW, rowsHere, bytesPer, b.order());
			ByteBuffer bb = ByteBuffer.wrap(block).order(predictor == 3 ? ByteOrder.BIG_ENDIAN : b.order());
			int bx = tiled ? (k % across) * blockW : 0, by = tiled ? (k / across) * blockH : k * blockH;
			for (int r = 0; r < rowsHere; r++)
			{
				int y = by + r;
				if (y >= height)
					break;
				for (int c = 0; c < blockW; c++)
				{
					int x = bx + c;
					if (x >= width)
						break;
					if (window == null)
						values[y * width + x] = (float) sample(bb, (r * blockW + c) * bytesPer, bytesPer, format);
					else
					{
						int ox = x - offX, oy = y - offY;
						if (ox < 0 || oy < 0 || ox >= outW || oy >= outH)
							continue;
						float v = (float) sample(bb, (r * blockW + c) * bytesPer, bytesPer, format);
						// no data as NaN: the window's own
						values[oy * outW + ox] = v == noData || Math.abs(v) > 1e30 ? Float.NaN : v;
					}
				}
			}
		}

		if (window != null)
			return new GeoTiff(outW, outH, values, window[0], window[1], scale[0], scale[1], Double.NaN);
		return new GeoTiff(width, height, values, left, top, scale[0], scale[1], noData);
	}

	private static long one(Map<Integer, long[]> tags, int tag, long otherwise)
	{
		long[] v = tags.get(tag);
		return v == null || v.length == 0 ? otherwise : v[0];
	}

	/** (RemoteTiff reads cloud-optimised GeoTIFFs a part at a time with these) */
	static int typeSize(int type)
	{
		switch (type)
		{
			case 3:
			case 8:
				return 2;
			case 4:
			case 9:
			case 11:
			case 13:
				return 4;
			case 5:
			case 10:
			case 12:
			case 16:
			case 17:
			case 18:
				return 8;
			default:
				return 1;
		}
	}

	static double sample(ByteBuffer b, int p, int bytes, int format)
	{
		switch (bytes)
		{
			case 1:
				return format == 2 ? b.get(p) : b.get(p) & 0xff;
			case 2:
				return format == 2 ? b.getShort(p) : b.getShort(p) & 0xffff;
			case 4:
				return format == 3 ? b.getFloat(p) : format == 2 ? b.getInt(p) : b.getInt(p) & 0xffffffffL;
			default:
				return format == 3 ? b.getDouble(p) : b.getLong(p);
		}
	}

	static byte[] decompress(byte[] raw, int compression, int expected) throws IOException
	{
		switch (compression)
		{
			case 1:
				return raw;
			case 8:
			case 32946:
				return inflate(raw, expected);
			case 5:
				return lzw(raw, expected);
			case 32773:
				return packBits(raw, expected);
			default:
				throw new IOException("TIFF: compression " + compression + " isn't supported");
		}
	}

	private static byte[] inflate(byte[] raw, int expected) throws IOException
	{
		Inflater inflater = new Inflater();
		inflater.setInput(raw);
		ByteArrayOutputStream out = new ByteArrayOutputStream(expected);
		byte[] buffer = new byte[65536];
		try
		{
			while (!inflater.finished())
			{
				int n = inflater.inflate(buffer);
				if (n == 0 && (inflater.needsInput() || inflater.needsDictionary()))
					break;
				out.write(buffer, 0, n);
			}
		}
		catch (DataFormatException e)
		{
			throw new IOException("TIFF: bad Deflate data");
		}
		finally
		{
			inflater.end();
		}
		return out.toByteArray();
	}

	/** TIFF's LZW: MSB first codes, 256 clear, 257 end, early change */
	private static byte[] lzw(byte[] raw, int expected)
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream(expected);
		byte[][] table = new byte[4096][];
		int next = 258, width = 9;
		long bitBuffer = 0;
		int bitCount = 0, at = 0;
		byte[] previous = null;
		for (int i = 0; i < 256; i++)
			table[i] = new byte[] { (byte) i };
		while (true)
		{
			while (bitCount < width && at < raw.length)
			{
				bitBuffer = (bitBuffer << 8) | (raw[at++] & 0xff);
				bitCount += 8;
			}
			if (bitCount < width)
				break;
			int code = (int) ((bitBuffer >> (bitCount - width)) & ((1 << width) - 1));
			bitCount -= width;
			if (code == 257)
				break;
			if (code == 256)
			{
				next = 258;
				width = 9;
				previous = null;
				continue;
			}
			byte[] entry;
			if (code < next && table[code] != null)
				entry = table[code];
			else if (previous != null)
			{
				entry = new byte[previous.length + 1];
				System.arraycopy(previous, 0, entry, 0, previous.length);
				entry[previous.length] = previous[0];
			}
			else
				break;
			out.write(entry, 0, entry.length);
			if (previous != null && next < 4096)
			{
				byte[] added = new byte[previous.length + 1];
				System.arraycopy(previous, 0, added, 0, previous.length);
				added[previous.length] = entry[0];
				table[next++] = added;
			}
			previous = entry;
			if (next + 1 >= (1 << width) && width < 12)
				width++;
		}
		return out.toByteArray();
	}

	private static byte[] packBits(byte[] raw, int expected)
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream(expected);
		int at = 0;
		while (at < raw.length)
		{
			int n = raw[at++];
			if (n >= 0)
			{
				int k = Math.min(n + 1, raw.length - at);
				out.write(raw, at, k);
				at += k;
			}
			else if (n != -128 && at < raw.length)
			{
				byte v = raw[at++];
				for (int i = 0; i < 1 - n; i++)
					out.write(v);
			}
		}
		return out.toByteArray();
	}

	/** undoes horizontal differencing (2) or floating point differencing (3) */
	static void undoPredictor(byte[] block, int predictor, int w, int rows, int bytesPer, ByteOrder order)
	{
		if (predictor == 2)
		{
			ByteBuffer bb = ByteBuffer.wrap(block).order(order);
			for (int r = 0; r < rows; r++)
				for (int c = 1; c < w; c++)
				{
					int p = (r * w + c) * bytesPer, q = p - bytesPer;
					switch (bytesPer)
					{
						case 1:
							block[p] += block[q];
							break;
						case 2:
							bb.putShort(p, (short) (bb.getShort(p) + bb.getShort(q)));
							break;
						case 4:
							bb.putInt(p, bb.getInt(p) + bb.getInt(q));
							break;
						default:
							bb.putLong(p, bb.getLong(p) + bb.getLong(q));
					}
				}
		}
		else if (predictor == 3)
		{
			// bytes differenced along the row, stored most significant byte plane first
			int rowBytes = w * bytesPer;
			byte[] row = new byte[rowBytes];
			for (int r = 0; r < rows; r++)
			{
				int base = r * rowBytes;
				for (int i = 1; i < rowBytes; i++)
					block[base + i] += block[base + i - 1];
				for (int c = 0; c < w; c++)
					for (int k = 0; k < bytesPer; k++)
						row[c * bytesPer + k] = block[base + k * w + c];
				System.arraycopy(row, 0, block, base, rowBytes);
			}
		}
	}
}
