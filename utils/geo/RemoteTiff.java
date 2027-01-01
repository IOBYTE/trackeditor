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
import java.lang.ref.SoftReference;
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
 * only the tiles a place needs, at full resolution or one of its overviews; a
 * large file's list of where its tiles are, too, only the entries for the tiles
 * read (Index), so opening a national model of tens of gigabytes reads a few
 * kilobytes, not the megabytes of the whole list. Like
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
		/** where each tile starts in the file, and how long it is (0 for none) */
		final Index			offsets, counts;
		/** the tiles read, by index (EMPTY for one that's empty): let go when memory's short, unless a Part has them */
		private final Map<Integer, SoftReference<float[]>>	blocks	= new HashMap<Integer, SoftReference<float[]>>();

		Level(int width, int height, int blockW, int blockH, int compression, int predictor, int format, int bytesPer, Index offsets,
			Index counts)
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

	/**
	 * A level's tile offsets or byte counts: all of them, read with the directory, or,
	 * when the list is long and past the header (a large file's), only the entries
	 * asked for (RemoteTiff.read), as tiles are wanted.
	 */
	static final class Index
	{
		/** how many entries */
		final int						length;
		/** all of them, or null: read as asked for */
		private final long[]			all;
		/** where the list is in the file, and its entries' type (TIFF's: 3 short, 4 long, 16 long8) and size, bytes */
		final long						at;
		final int						type, size;
		/** the entries read, by index */
		private final Map<Integer, Long>	read	= new HashMap<Integer, Long>();

		Index(long[] all)
		{
			this.all = all;
			length = all.length;
			at = 0;
			type = 0;
			size = 0;
		}

		Index(long at, int type, long length)
		{
			this.all = null;
			this.length = (int) length;
			this.at = at;
			this.type = type;
			this.size = GeoTiff.typeSize(type);
		}

		synchronized boolean has(int i)
		{
			return all != null || read.containsKey(i);
		}

		/** @return entry i, read already (see has) */
		synchronized long get(int i)
		{
			return all != null ? all[i] : read.get(i);
		}

		synchronized void put(int i, long value)
		{
			read.put(i, value);
		}
	}

	/** a tile with nothing in it */
	private static final float[]	EMPTY	= new float[0];

	/** Tiles of a level fetched (load, loadPoints), and the heights on them: kept as long as this is. */
	public final class Part
	{
		private final Level					level;
		/** how large its pixels are across and down (map units) */
		private final double				across, down;
		/** its tiles, by index (EMPTY for one that's empty) */
		private final Map<Integer, float[]>	blocks	= new HashMap<Integer, float[]>();

		private Part(int level)
		{
			this.level = levels.get(level);
			across = pixel(level);
			down = pixelDown(level);
		}

		/** @return whether a point (map units) is on the image */
		public boolean contains(double x, double y)
		{
			return RemoteTiff.this.contains(x, y);
		}

		/** @return a pixel's height (NaN for none, or a tile not fetched) */
		private double pixelValue(int c, int r)
		{
			if (c < 0 || r < 0 || c >= level.width || r >= level.height)
				return Double.NaN;
			float[] block = blocks.get((r / level.blockH) * level.across() + c / level.blockW);
			return block == null || block == EMPTY ? Double.NaN : block[(r % level.blockH) * level.blockW + c % level.blockW];
		}

		/**
		 * @return the height at x, y (map units), interpolated between the four pixels
		 *         around (those with heights), NaN off the image, where it has none, or
		 *         where its tiles weren't fetched
		 */
		public double at(double x, double y)
		{
			if (!contains(x, y))
				return Double.NaN;
			double fx = (x - left) / across - 0.5, fy = (top - y) / down - 0.5;
			int c = (int) Math.floor(fx), r = (int) Math.floor(fy);
			double tx = fx - c, ty = fy - r, sum = 0, weights = 0;
			for (int dy = 0; dy <= 1; dy++)
				for (int dx = 0; dx <= 1; dx++)
				{
					double v = pixelValue(Math.max(0, Math.min(level.width - 1, c + dx)), Math.max(0, Math.min(level.height - 1, r + dy)));
					if (Double.isNaN(v))
						continue;
					double w = (dx == 0 ? 1 - tx : tx) * (dy == 0 ? 1 - ty : ty);
					sum += w * v;
					weights += w;
				}
			return weights > 1e-9 ? sum / weights : Double.NaN;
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
	/** its coordinate system's EPSG code (GeoTIFF's projected, else geographic, type key), 0 for none said */
	public final int			epsg;

	/** how much of the file's start is read for its header and directories, bytes (GDAL's COGs keep them there) */
	private static final int	HEAD		= 1 << 16;
	/** a list of where the tiles are this long, bytes, and past the header, is read only for the tiles read (Index) */
	static final long			LONG_LIST	= 1 << 16;
	/** entries of such a list this close are read in one request, bytes */
	private static final long	LIST_GAP	= 1 << 12;
	/** tiles this close in the file are fetched in one request, bytes */
	private static final long	GAP			= 1 << 16;
	/** the most one request asks for, bytes */
	private static final long	MOST		= 8L << 20;

	private final byte[]		head;

	private RemoteTiff(String url, ByteOrder order, byte[] head, List<Level> levels, double left, double top, double pixelX, double pixelY,
		double noData, int epsg)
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
		this.epsg = epsg;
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

	/** @return a level's pixel size down (map units): pixel's, but of its rows */
	private double pixelDown(int level)
	{
		return pixelY * levels.get(0).height / (double) levels.get(level).height;
	}

	/** @return a level's pixel size across (map units): the full resolution's, times how much smaller it is */
	public double pixel(int level)
	{
		return pixelX * levels.get(0).width / (double) levels.get(level).width;
	}

	/** @return the coarsest level whose pixels are no larger than resolution (map units), else the full one */
	public int levelFor(double resolution)
	{
		int best = 0;
		for (int i = 1; i < levels.size(); i++)
			if (Math.max(pixel(i), pixelDown(i)) <= resolution * 1.0001)
				best = i;
		return best;
	}

	/** Reads a file's header and directories; one that's damaged is an IOException too, whatever goes wrong in it. */
	public static RemoteTiff open(String url) throws IOException
	{
		try
		{
			return parse(url);
		}
		catch (RuntimeException e)
		{
			throw new IOException("TIFF: damaged: " + url, e);
		}
	}

	private static RemoteTiff parse(String url) throws IOException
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
				(int) d.one(339, 1), bits / 8, d.index(324), d.index(325));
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
		int projected = 0, geographic = 0;
		if (geoKeys != null)
			for (int i = 4; i + 3 < geoKeys.length; i += 4)
			{
				// (a key's value in place: no other tag holds it)
				boolean inPlace = geoKeys[i + 1] == 0;
				if (geoKeys[i] == 1025 && geoKeys[i + 3] == 2)
				{
					left -= scale[0] / 2;
					top += scale[1] / 2;
				}
				else if (geoKeys[i] == 3072 && inPlace)
					projected = (int) geoKeys[i + 3];
				else if (geoKeys[i] == 2048 && inPlace)
					geographic = (int) geoKeys[i + 3];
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
		return new RemoteTiff(url, order, head, levels, left, top, scale[0], scale[1], noData, projected != 0 ? projected : geographic);
	}

	/**
	 * Fetches the tiles of a level that cover a rectangle (map units, with a pixel
	 * more all round for interpolating), the ones close together in the file in one
	 * request, unless they're here already.
	 *
	 * @param progress told as they arrive (tiles done, tiles in all), or null
	 * @return the tiles, with the heights on them
	 */
	public Part load(int level, double x0, double y0, double x1, double y1, EdgeHeights.Progress progress) throws IOException
	{
		Level l = levels.get(level);
		double p = pixel(level), q = pixelDown(level);
		int c0 = (int) Math.floor((Math.min(x0, x1) - left) / p) - 1, c1 = (int) Math.floor((Math.max(x0, x1) - left) / p) + 1;
		int r0 = (int) Math.floor((top - Math.max(y0, y1)) / q) - 1, r1 = (int) Math.floor((top - Math.min(y0, y1)) / q) + 1;
		c0 = Math.max(0, c0);
		r0 = Math.max(0, r0);
		c1 = Math.min(l.width - 1, c1);
		r1 = Math.min(l.height - 1, r1);
		TreeSet<Integer> wanted = new TreeSet<Integer>();
		for (int by = r0 / l.blockH; by <= r1 / l.blockH && c0 <= c1 && r0 <= r1; by++)
			for (int bx = c0 / l.blockW; bx <= c1 / l.blockW; bx++)
				wanted.add(by * l.across() + bx);
		return loadBlocks(new Part(level), wanted, progress);
	}

	/** Fetches the tiles under points (map units) and their neighbours for interpolating. @return them, with the heights on them */
	public Part loadPoints(int level, double[] x, double[] y, EdgeHeights.Progress progress) throws IOException
	{
		Level l = levels.get(level);
		double p = pixel(level), q = pixelDown(level);
		TreeSet<Integer> wanted = new TreeSet<Integer>();
		for (int i = 0; i < x.length; i++)
		{
			if (Double.isNaN(x[i]) || !contains(x[i], y[i]))
				continue;
			double fx = (x[i] - left) / p - 0.5, fy = (top - y[i]) / q - 0.5;
			for (int dy = 0; dy <= 1; dy++)
				for (int dx = 0; dx <= 1; dx++)
				{
					int c = Math.max(0, Math.min(l.width - 1, (int) Math.floor(fx) + dx)), r = Math.max(0, Math.min(l.height - 1, (int) Math.floor(fy) + dy));
					wanted.add((r / l.blockH) * l.across() + c / l.blockW);
				}
		}
		return loadBlocks(new Part(level), wanted, progress);
	}

	private Part loadBlocks(Part part, TreeSet<Integer> wanted, EdgeHeights.Progress progress) throws IOException
	{
		final Level l = part.level;
		List<Integer> needed = new ArrayList<Integer>();
		synchronized (l.blocks)
		{
			for (int index : wanted)
			{
				if (index >= l.offsets.length)
					continue;
				SoftReference<float[]> had = l.blocks.get(index);
				float[] block = had == null ? null : had.get();
				if (block != null)
					part.blocks.put(index, block);
				else
					needed.add(index);
			}
		}
		// where they are in the file (a large file's list read only for them)
		read(l.offsets, needed);
		read(l.counts, needed);
		// in the file's order, so the ones next to each other go in one request
		needed.sort((a, b) -> Long.compare(l.offsets.get(a), l.offsets.get(b)));
		int done = 0;
		Web.check(progress == null || progress.done(0, needed.size()));
		int i = 0;
		while (i < needed.size())
		{
			int first = i;
			long start = l.offsets.get(needed.get(i)), end = start + l.counts.get(needed.get(i));
			while (i + 1 < needed.size())
			{
				int next = needed.get(i + 1);
				if (l.counts.get(next) == 0)
				{
					i++;
					continue;
				}
				if (l.offsets.get(next) - end > GAP || l.offsets.get(next) + l.counts.get(next) - start > MOST)
					break;
				end = Math.max(end, l.offsets.get(next) + l.counts.get(next));
				i++;
			}
			byte[] bytes = end > start ? Web.getRange(url, start, end - 1) : new byte[0];
			for (int k = first; k <= i; k++)
			{
				int index = needed.get(k);
				float[] block = EMPTY;
				if (l.counts.get(index) > 0)
				{
					int from = (int) (l.offsets.get(index) - start);
					if (from < 0 || from + l.counts.get(index) > bytes.length)
						throw new IOException("TIFF: a tile came short: " + url);
					byte[] raw = java.util.Arrays.copyOfRange(bytes, from, from + (int) l.counts.get(index));
					block = decode(l, raw);
				}
				synchronized (l.blocks)
				{
					l.blocks.put(index, new SoftReference<float[]>(block));
				}
				part.blocks.put(index, block);
				done++;
			}
			i++;
			Web.check(progress == null || progress.done(done, needed.size()));
		}
		return part;
	}

	/**
	 * Reads the entries of a list (Index) that aren't read yet for tiles wanted: those
	 * close together in the file in one request.
	 */
	private void read(Index index, List<Integer> wanted) throws IOException
	{
		List<Integer> missing = new ArrayList<Integer>();
		for (int i : wanted)
			if (!index.has(i))
			{
				// in the header read already: no need to ask
				long at = index.at + (long) i * index.size;
				if (at + index.size <= head.length)
				{
					ByteBuffer b = ByteBuffer.wrap(head, (int) at, index.size).slice().order(order);
					index.put(i, index.type == 3 ? b.getShort(0) & 0xffff : index.type == 4 ? b.getInt(0) & 0xffffffffL : b.getLong(0));
				}
				else
					missing.add(i);
			}
		if (missing.isEmpty())
			return;
		java.util.Collections.sort(missing);
		int k = 0;
		while (k < missing.size())
		{
			int first = k;
			while (k + 1 < missing.size() && (long) (missing.get(k + 1) - missing.get(k)) * index.size <= LIST_GAP
				&& (long) (missing.get(k + 1) - missing.get(first) + 1) * index.size <= MOST)
				k++;
			int from = missing.get(first), to = missing.get(k);
			ByteBuffer b = ByteBuffer.wrap(Web.getRange(url, index.at + (long) from * index.size, index.at + (long) (to + 1) * index.size - 1)).order(order);
			if (b.capacity() < (to - from + 1) * index.size)
				throw new IOException("TIFF: the list of its tiles came short: " + url);
			for (int j = first; j <= k; j++)
			{
				int q = (missing.get(j) - from) * index.size;
				index.put(missing.get(j), index.type == 3 ? b.getShort(q) & 0xffff : index.type == 4 ? b.getInt(q) & 0xffffffffL : b.getLong(q));
			}
			k++;
		}
	}

	/** @return a tile's heights, row by row from the top, NaN for none; one that's damaged is an IOException, whatever goes wrong in it */
	private float[] decode(Level l, byte[] raw) throws IOException
	{
		try
		{
			return values(l, raw);
		}
		catch (RuntimeException e)
		{
			throw new IOException("TIFF: a tile is damaged: " + url, e);
		}
	}

	private float[] values(Level l, byte[] raw) throws IOException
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

	/** an image file directory's tags */
	private static final class Directory
	{
		final Map<Integer, long[]>		tags	= new HashMap<Integer, long[]>();
		final Map<Integer, double[]>	doubles	= new HashMap<Integer, double[]>();
		final Map<Integer, String>		texts	= new HashMap<Integer, String>();
		/** the tile offsets and byte counts not read with the directory (a long list past the header): where, its type and length */
		final Map<Integer, long[]>		later	= new HashMap<Integer, long[]>();
		long							next;

		/** @return a tag's list of tile offsets or byte counts: read, or to read as tiles are wanted; null for none */
		Index index(int tag)
		{
			long[] all = tags.get(tag), where = later.get(tag);
			return all != null ? new Index(all) : where != null ? new Index(where[0], (int) where[1], where[2]) : null;
		}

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
			byte[] part = Web.getRange(url, at, at + length - 1);
			if (part.length < length)
				throw new IOException("TIFF: a directory came short: " + url);
			return ByteBuffer.wrap(part).order(order);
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
				long elsewhere = big ? e.getLong(p + 12) : e.getInt(p + 8) & 0xffffffffL;
				// a long list of where the tiles are, past the header: only the entries for the tiles read, later
				if ((tag == 324 || tag == 325) && (type == 3 || type == 4 || type == 16) && length > LONG_LIST && elsewhere + length > head.length)
				{
					d.later.put(tag, new long[] { elsewhere, type, n });
					continue;
				}
				if (length <= (big ? 8 : 4))
				{
					byte[] inline = new byte[(int) length];
					for (int k = 0; k < length; k++)
						inline[k] = e.get(p + (big ? 12 : 8) + k);
					v = ByteBuffer.wrap(inline).order(order);
				}
				else
					v = bytes(elsewhere, length);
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
