/*
 *   RemoteTiff.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils.geo;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * A cloud-optimised GeoTIFF on a web server, read a part at a time with HTTP
 * range requests (Web.getRange): its header and image file directories, then
 * only the tiles a place needs, at full resolution or one of its overviews. Like
 * GeoTiff: one band of heights, tiled, uncompressed, LZW, Deflate or PackBits,
 * with or without a predictor, TIFF or BigTIFF; north up, placed by its tie point
 * and pixel scale; GDAL's no-data value.
 */
public final class RemoteTiff
{
	/** one resolution of the image: the full one or an overview */
	public static final class Level
	{
		public final int	width, height;
		final int			blockW, blockH, compression, predictor, format, bytesPer;
		final long[]		offsets, counts;
		/** the tiles read, by index (null for one that's empty) */
		final Map<Integer, float[]>	blocks	= new HashMap<Integer, float[]>();

		Level(int width, int height, int blockW, int blockH, int compression, int predictor, int format, int bytesPer, long[] offsets,
			long[] counts)
		{
			this.width = width;
			this.height = height;
			this.blockW = blockW;
			this.blockH = blockH;
			this.compression = compression;
			this.predictor = predictor;
			this.format = format;
			this.bytesPer = bytesPer;
			this.offsets = offsets;
			this.counts = counts;
		}

		int across()
		{
			return (width + blockW - 1) / blockW;
		}
	}

	public final String			url;
	private final ByteOrder		order;
	/** the full resolution first, then the overviews, finer to coarser */
	public final List<Level>	levels;
	/** the top left corner of the top left pixel and the full resolution's pixel size (map units) */
	public final double			left, top, pixelX, pixelY;
	/** no data: NaN, or the file's value */
	public final double			noData;

	/** how much of the file's start is read for its header and directories, bytes (GDAL's COGs keep them there) */
	private static final int	HEAD		= 1 << 16;
	/** tiles this close in the file are fetched in one request, bytes */
	private static final long	GAP			= 1 << 16;
	/** the most one request asks for, bytes */
	private static final long	MOST		= 8L << 20;

	private final byte[]		head;

	private RemoteTiff(String url, ByteOrder order, byte[] head, List<Level> levels, double left, double top, double pixelX, double pixelY,
		double noData)
	{
		this.url = url;
		this.order = order;
		this.head = head;
		this.levels = levels;
		this.left = left;
		this.top = top;
		this.pixelX = pixelX;
		this.pixelY = pixelY;
		this.noData = noData;
	}

	/** @return the image's right and bottom edges (map units) */
	public double right()
	{
		return left + levels.get(0).width * pixelX;
	}

	public double bottom()
	{
		return top - levels.get(0).height * pixelY;
	}

	/** @return whether a point (map units) is on the image */
	public boolean contains(double x, double y)
	{
		return x >= left && x <= right() && y <= top && y >= bottom();
	}

	/** @return a level's pixel size (map units): the full resolution's, times how much smaller it is */
	public double pixel(int level)
	{
		return pixelX * levels.get(0).width / (double) levels.get(level).width;
	}

	/** @return the coarsest level whose pixels are no larger than resolution (map units), else the full one */
	public int levelFor(double resolution)
	{
		int best = 0;
		for (int i = 1; i < levels.size(); i++)
			if (pixel(i) <= resolution * 1.0001)
				best = i;
		return best;
	}

	/** Reads a file's header and directories. */
	public static RemoteTiff open(String url) throws IOException
	{
		byte[] head = Web.getRange(url, 0, HEAD - 1);
		if (head.length < 16)
			throw new IOException("not a TIFF: " + url);
		ByteOrder order;
		if (head[0] == 'I' && head[1] == 'I')
			order = ByteOrder.LITTLE_ENDIAN;
		else if (head[0] == 'M' && head[1] == 'M')
			order = ByteOrder.BIG_ENDIAN;
		else
			throw new IOException("not a TIFF: " + url);
		ByteBuffer h = ByteBuffer.wrap(head).order(order);
		int magic = h.getShort(2) & 0xffff;
		boolean big = magic == 43;
		if (magic != 42 && !big)
			throw new IOException("not a TIFF: " + url);
		long ifd = big ? h.getLong(8) : h.getInt(4) & 0xffffffffL;

		Reader reader = new Reader(url, head, order);
		List<Level> levels = new ArrayList<Level>();
		double[] scale = null, tie = null;
		long[] geoKeys = null;
		String noDataText = null;
		for (int guard = 0; ifd != 0 && guard < 32; guard++)
		{
			Directory d = reader.directory(ifd, big);
			ifd = d.next;
			long subfile = d.one(254, 0);
			// a transparency mask isn't an image
			if ((subfile & 4) != 0)
				continue;
			int width = (int) d.one(256, -1), height = (int) d.one(257, -1);
			int bits = (int) d.one(258, 1), samples = (int) d.one(277, 1);
			if (!d.tags.containsKey(322))
				throw new IOException("TIFF: not tiled (not a cloud-optimised GeoTIFF): " + url);
			if (samples != 1)
				throw new IOException("TIFF: " + samples + " bands, one expected: " + url);
			if (bits % 8 != 0 || bits < 8 || bits > 64)
				throw new IOException("TIFF: " + bits + " bit samples: " + url);
			int compression = (int) d.one(259, 1);
			if (compression != 1 && compression != 5 && compression != 8 && compression != 32946 && compression != 32773)
				throw new IOException("TIFF: compression " + compression + " can't be read (only none, LZW, Deflate or PackBits): " + url);
			Level level = new Level(width, height, (int) d.one(322, 0), (int) d.one(323, 0), compression, (int) d.one(317, 1),
				(int) d.one(339, 1), bits / 8, d.tags.get(324), d.tags.get(325));
			if (level.offsets == null || level.counts == null || level.blockW <= 0 || level.blockH <= 0)
				throw new IOException("TIFF: no tiles: " + url);
			if (levels.isEmpty())
			{
				scale = d.doubles.get(33550);
				tie = d.doubles.get(33922);
				geoKeys = d.tags.get(34735);
				noDataText = d.texts.get(42113);
			}
			levels.add(level);
		}
		if (levels.isEmpty())
			throw new IOException("TIFF: no image: " + url);
		if (scale == null || tie == null || tie.length < 6)
			throw new IOException("TIFF: not georeferenced (no pixel scale or tie point): " + url);
		double left = tie[3] - tie[0] * scale[0], top = tie[4] + tie[1] * scale[1];
		if (geoKeys != null)
			for (int i = 4; i + 3 < geoKeys.length; i += 4)
				if (geoKeys[i] == 1025 && geoKeys[i + 3] == 2)
				{
					left -= scale[0] / 2;
					top += scale[1] / 2;
				}
		double noData = Double.NaN;
		if (noDataText != null)
			try
			{
				noData = Double.parseDouble(noDataText.trim());
			}
			catch (NumberFormatException e)
			{
				// none
			}
		// coarser levels last
		levels.sort((p, q) -> Integer.compare(q.width, p.width));
		return new RemoteTiff(url, order, head, levels, left, top, scale[0], scale[1], noData);
	}

	/**
	 * Fetches the tiles of a level that cover a rectangle (map units, with a pixel
	 * more all round for interpolating), the ones close together in the file in one
	 * request, unless they're here already.
	 *
	 * @param progress told as they arrive (tiles done, tiles in all), or null
	 */
	public void load(int level, double x0, double y0, double x1, double y1, EdgeHeights.Progress progress) throws IOException
	{
		Level l = levels.get(level);
		double p = pixel(level);
		int c0 = (int) Math.floor((Math.min(x0, x1) - left) / p) - 1, c1 = (int) Math.floor((Math.max(x0, x1) - left) / p) + 1;
		int r0 = (int) Math.floor((top - Math.max(y0, y1)) / p) - 1, r1 = (int) Math.floor((top - Math.min(y0, y1)) / p) + 1;
		c0 = Math.max(0, c0);
		r0 = Math.max(0, r0);
		c1 = Math.min(l.width - 1, c1);
		r1 = Math.min(l.height - 1, r1);
		TreeSet<Integer> wanted = new TreeSet<Integer>();
		for (int by = r0 / l.blockH; by <= r1 / l.blockH && c0 <= c1 && r0 <= r1; by++)
			for (int bx = c0 / l.blockW; bx <= c1 / l.blockW; bx++)
				wanted.add(by * l.across() + bx);
		loadBlocks(l, wanted, progress);
	}

	/** Fetches the tiles under points (map units) and their neighbours for interpolating. */
	public void loadPoints(int level, double[] x, double[] y, EdgeHeights.Progress progress) throws IOException
	{
		Level l = levels.get(level);
		double p = pixel(level);
		TreeSet<Integer> wanted = new TreeSet<Integer>();
		for (int i = 0; i < x.length; i++)
		{
			if (Double.isNaN(x[i]) || !contains(x[i], y[i]))
				continue;
			double fx = (x[i] - left) / p - 0.5, fy = (top - y[i]) / p - 0.5;
			for (int dy = 0; dy <= 1; dy++)
				for (int dx = 0; dx <= 1; dx++)
				{
					int c = Math.max(0, Math.min(l.width - 1, (int) Math.floor(fx) + dx)), r = Math.max(0, Math.min(l.height - 1, (int) Math.floor(fy) + dy));
					wanted.add((r / l.blockH) * l.across() + c / l.blockW);
				}
		}
		loadBlocks(l, wanted, progress);
	}

	private void loadBlocks(Level l, TreeSet<Integer> wanted, EdgeHeights.Progress progress) throws IOException
	{
		List<Integer> needed = new ArrayList<Integer>();
		synchronized (l.blocks)
		{
			for (int index : wanted)
				if (index < l.offsets.length && !l.blocks.containsKey(index))
					needed.add(index);
		}
		// in the file's order, so the ones next to each other go in one request
		needed.sort((a, b) -> Long.compare(l.offsets[a], l.offsets[b]));
		int done = 0;
		if (progress != null && !progress.done(0, needed.size()))
			throw new IOException("cancelled");
		int i = 0;
		while (i < needed.size())
		{
			int first = i;
			long start = l.offsets[needed.get(i)], end = start + l.counts[needed.get(i)];
			while (i + 1 < needed.size())
			{
				int next = needed.get(i + 1);
				if (l.counts[next] == 0)
				{
					i++;
					continue;
				}
				if (l.offsets[next] - end > GAP || l.offsets[next] + l.counts[next] - start > MOST)
					break;
				end = Math.max(end, l.offsets[next] + l.counts[next]);
				i++;
			}
			byte[] bytes = end > start ? Web.getRange(url, start, end - 1) : new byte[0];
			for (int k = first; k <= i; k++)
			{
				int index = needed.get(k);
				float[] block = null;
				if (l.counts[index] > 0)
				{
					int from = (int) (l.offsets[index] - start);
					if (from < 0 || from + l.counts[index] > bytes.length)
						throw new IOException("TIFF: a tile came short: " + url);
					byte[] raw = java.util.Arrays.copyOfRange(bytes, from, from + (int) l.counts[index]);
					block = decode(l, raw);
				}
				synchronized (l.blocks)
				{
					l.blocks.put(index, block);
				}
				done++;
			}
			i++;
			if (progress != null && !progress.done(done, needed.size()))
				throw new IOException("cancelled");
		}
	}

	private float[] decode(Level l, byte[] raw) throws IOException
	{
		int expected = l.blockW * l.blockH * l.bytesPer;
		byte[] block = GeoTiff.decompress(raw, l.compression, expected);
		if (block.length < expected)
			throw new IOException("TIFF: a tile is short: " + url);
		GeoTiff.undoPredictor(block, l.predictor, l.blockW, l.blockH, l.bytesPer, order);
		ByteBuffer bb = ByteBuffer.wrap(block).order(l.predictor == 3 ? ByteOrder.BIG_ENDIAN : order);
		float[] values = new float[l.blockW * l.blockH];
		for (int k = 0; k < values.length; k++)
		{
			double v = GeoTiff.sample(bb, k * l.bytesPer, l.bytesPer, l.format);
			values[k] = (!Double.isNaN(noData) && v == noData) || v <= -1000 || v > 10000 ? Float.NaN : (float) v;
		}
		return values;
	}

	/** @return a pixel's height (NaN for none, or a tile not loaded) */
	private double pixelValue(Level l, int c, int r)
	{
		if (c < 0 || r < 0 || c >= l.width || r >= l.height)
			return Double.NaN;
		float[] block;
		synchronized (l.blocks)
		{
			block = l.blocks.get((r / l.blockH) * l.across() + c / l.blockW);
		}
		return block == null ? Double.NaN : block[(r % l.blockH) * l.blockW + c % l.blockW];
	}

	/**
	 * @return the height at x, y (map units) at a level, interpolated between the
	 *         four pixels around (those with heights), NaN off the image, where it has
	 *         none, or where its tiles aren't loaded (see load)
	 */
	public double at(int level, double x, double y)
	{
		if (!contains(x, y))
			return Double.NaN;
		Level l = levels.get(level);
		double p = pixel(level);
		double fx = (x - left) / p - 0.5, fy = (top - y) / p - 0.5;
		int c = (int) Math.floor(fx), r = (int) Math.floor(fy);
		double tx = fx - c, ty = fy - r, sum = 0, weights = 0;
		for (int dy = 0; dy <= 1; dy++)
			for (int dx = 0; dx <= 1; dx++)
			{
				double v = pixelValue(l, Math.max(0, Math.min(l.width - 1, c + dx)), Math.max(0, Math.min(l.height - 1, r + dy)));
				if (Double.isNaN(v))
					continue;
				double w = (dx == 0 ? 1 - tx : tx) * (dy == 0 ? 1 - ty : ty);
				sum += w * v;
				weights += w;
			}
		return weights > 1e-9 ? sum / weights : Double.NaN;
	}

	/** an image file directory's tags */
	private static final class Directory
	{
		final Map<Integer, long[]>		tags	= new HashMap<Integer, long[]>();
		final Map<Integer, double[]>	doubles	= new HashMap<Integer, double[]>();
		final Map<Integer, String>		texts	= new HashMap<Integer, String>();
		long							next;

		long one(int tag, long otherwise)
		{
			long[] v = tags.get(tag);
			return v == null || v.length == 0 ? otherwise : v[0];
		}
	}

	/** reads the file's directories: from the header read already, else with more requests */
	private static final class Reader
	{
		private final String	url;
		private final byte[]	head;
		private final ByteOrder	order;

		Reader(String url, byte[] head, ByteOrder order)
		{
			this.url = url;
			this.head = head;
			this.order = order;
		}

		/** @return bytes at an offset in the file */
		ByteBuffer bytes(long at, long length) throws IOException
		{
			if (length > Integer.MAX_VALUE / 2)
				throw new IOException("TIFF: a tag is too long: " + url);
			if (at + length <= head.length)
				return ByteBuffer.wrap(head, (int) at, (int) length).slice().order(order);
			return ByteBuffer.wrap(Web.getRange(url, at, at + length - 1)).order(order);
		}

		Directory directory(long at, boolean big) throws IOException
		{
			Directory d = new Directory();
			ByteBuffer countBytes = bytes(at, big ? 8 : 2);
			long count = big ? countBytes.getLong(0) : countBytes.getShort(0) & 0xffff;
			int entry = big ? 20 : 12;
			ByteBuffer e = bytes(at + (big ? 8 : 2), count * entry + (big ? 8 : 4));
			for (int i = 0; i < count; i++)
			{
				int p = i * entry;
				int tag = e.getShort(p) & 0xffff, type = e.getShort(p + 2) & 0xffff;
				long n = big ? e.getLong(p + 4) : e.getInt(p + 4) & 0xffffffffL;
				int size = GeoTiff.typeSize(type);
				long length = n * size;
				ByteBuffer v;
				if (length <= (big ? 8 : 4))
				{
					byte[] inline = new byte[(int) length];
					for (int k = 0; k < length; k++)
						inline[k] = e.get(p + (big ? 12 : 8) + k);
					v = ByteBuffer.wrap(inline).order(order);
				}
				else
					v = bytes(big ? e.getLong(p + 12) : e.getInt(p + 8) & 0xffffffffL, length);
				if (type == 2)
				{
					byte[] s = new byte[(int) n];
					for (int k = 0; k < n; k++)
						s[k] = v.get(k);
					d.texts.put(tag, new String(s, "ISO-8859-1").replace("\0", "").trim());
				}
				else if (type == 11 || type == 12)
				{
					double[] values = new double[(int) n];
					for (int k = 0; k < n; k++)
						values[k] = type == 11 ? v.getFloat(4 * k) : v.getDouble(8 * k);
					d.doubles.put(tag, values);
				}
				else
				{
					long[] values = new long[(int) n];
					for (int k = 0; k < n; k++)
					{
						int q = k * size;
						switch (type)
						{
							case 1:
							case 7:
								values[k] = v.get(q) & 0xff;
								break;
							case 6:
								values[k] = v.get(q);
								break;
							case 3:
								values[k] = v.getShort(q) & 0xffff;
								break;
							case 8:
								values[k] = v.getShort(q);
								break;
							case 4:
							case 13:
								values[k] = v.getInt(q) & 0xffffffffL;
								break;
							case 9:
								values[k] = v.getInt(q);
								break;
							case 16:
							case 17:
							case 18:
								values[k] = v.getLong(q);
								break;
							default:
								values[k] = 0;
						}
					}
					d.tags.put(tag, values);
				}
			}
			d.next = big ? e.getLong((int) (count * entry)) : e.getInt((int) (count * entry)) & 0xffffffffL;
			return d;
		}
	}
}
