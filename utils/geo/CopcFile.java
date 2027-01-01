package utils.geo;

import java.io.File;
import java.io.IOException;
import java.lang.ref.SoftReference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A Cloud Optimized Point Cloud (COPC) a web server sends parts of: one LAZ file
 * (LAS 1.4) whose points are an octree's nodes, each node one chunk of the file.
 * Its "copc" VLR (the first) says the octree's cube and where the hierarchy's first
 * page is; the hierarchy's entries say each node's place (D-X-Y-Z), where its chunk
 * is and how many points it has, or (-1 points) where a page of the hierarchy for
 * its part of the tree is. A node's chunk is read as a LAZ file of its own: the
 * file's header, its laszip VLR with the node's points as its chunk size, and the
 * chunk (CloudTerrain.read, laszip4j); a file whose points aren't compressed (the
 * header says so) has them as they are. Its terrain is the points of the classes
 * given, from the nodes near the places asked for, down the tree till they're as
 * dense as wanted (CloudTerrain.nodes). Each part read is kept on disk
 * (CloudTerrain.KEEP_DAYS), and each node's terrain for the session.
 */
final class CopcFile implements CloudTerrain.Octree
{
	/** where the file is */
	final String					url;
	/** where its parts are kept between sessions (a folder of its own) */
	private final File				kept;
	/** the classes of its points that are the terrain */
	private final boolean[]			terrain;

	/** how much of the file's start is read for its header and VLRs, bytes */
	static final int				HEAD	= 1 << 16;
	/** the LAS 1.4 header's size, bytes */
	static final int				HEADER	= 375;

	/** the header and VLRs read; where the laszip VLR is in it (its header and data), -1 for none */
	private byte[]					head;
	private int						lazAt	= -1, lazLength;
	/** the octree's cube: its middle and half its size (m) */
	private double					cx, cy, half;
	/** its points' extent (the header's): west, south, east, north */
	private double					west, south, east, north;
	/** its points' first and last times, as the copc VLR has them (see days) */
	private double					firstTime, lastTime;
	/** the hierarchy's entries by key: where the node's chunk is, its size and how many points (-1: where its page of the hierarchy is) */
	private final Map<String, long[]>		entries	= new HashMap<String, long[]>();
	/** the nodes over each square of a depth ("D-X-Y"): their Z */
	private final Map<String, List<Long>>	columns	= new HashMap<String, List<Long>>();
	/** each node's terrain read this session */
	private final Map<String, SoftReference<CloudTerrain.Piece>>	nodes	= new HashMap<String, SoftReference<CloudTerrain.Piece>>();

	CopcFile(String url, File kept, boolean[] terrain)
	{
		this.url = url;
		this.kept = kept;
		this.terrain = terrain;
	}

	private static ByteBuffer le(byte[] b)
	{
		return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
	}

	/** Reads the header, the VLRs and the hierarchy's first page, once. */
	private synchronized void open() throws IOException
	{
		if (head != null)
			return;
		long[] root = range("head", 0, HEAD - 1, this::readHead);
		readPage(root[0], root[1]);
		head = headRead;
	}

	/** the header as read, before the hierarchy's first page is (then it's head) */
	private byte[]					headRead;

	/** Reads the header and the VLRs. @return where the hierarchy's first page is, and its size */
	private long[] readHead(byte[] h) throws IOException
	{
		lazAt = -1;
		ByteBuffer b = le(h);
		if (h.length < HEADER || h[0] != 'L' || h[1] != 'A' || h[2] != 'S' || h[3] != 'F' || h[24] != 1 || h[25] != 4)
			throw new IOException("COPC: not a LAS 1.4 file: " + url);
		east = b.getDouble(179);
		west = b.getDouble(187);
		north = b.getDouble(195);
		south = b.getDouble(203);
		int vlrs = b.getInt(100);
		int at = b.getShort(94) & 0xffff;
		long root = -1, rootSize = 0;
		for (int i = 0; i < vlrs && at + 54 <= h.length; i++)
		{
			String user = new String(h, at + 2, 16, StandardCharsets.US_ASCII).replace("\0", "");
			int id = b.getShort(at + 18) & 0xffff, length = b.getShort(at + 20) & 0xffff;
			if (at + 54 + length > h.length)
				break;
			if (user.equals("copc") && id == 1)
			{
				int d = at + 54;
				cx = b.getDouble(d);
				cy = b.getDouble(d + 8);
				half = b.getDouble(d + 24);
				root = b.getLong(d + 40);
				rootSize = b.getLong(d + 48);
				firstTime = length >= 72 ? b.getDouble(d + 56) : 0;
				lastTime = length >= 72 ? b.getDouble(d + 64) : 0;
			}
			else if (user.equals("laszip encoded") && id == 22204)
			{
				lazAt = at;
				lazLength = 54 + length;
			}
			at += 54 + length;
		}
		if (root < 0 || !(half > 0))
			throw new IOException("COPC: no copc VLR (not a cloud optimized point cloud): " + url);
		if ((h[104] & 0x80) != 0 && lazAt < 0)
			throw new IOException("COPC: compressed points but no laszip VLR: " + url);
		headRead = h;
		return new long[] { root, rootSize };
	}

	/** @return how far off its points' extent a place is, m (0 on it); once it's been read (nodes) */
	double away(double x, double y)
	{
		return Math.hypot(Math.max(0, Math.max(west - x, x - east)), Math.max(0, Math.max(south - y, y - north)));
	}

	/**
	 * @return the days its first and last points were measured, as yyyymmdd; 0 for one
	 *         its time doesn't say: seconds of a week, none, or not of the year it's
	 *         said to be from (0: any since 1995) or one next to it. Once it's been read
	 */
	int[] days(int year)
	{
		return new int[] { day(firstTime, year), day(lastTime, year) };
	}

	/** seconds from 1970 to GPS's start, January 6th 1980 */
	private static final long	GPS_START	= 315964800L;

	private static int day(double time, int year)
	{
		// seconds of the week (or none) say no day
		if (!(Math.abs(time) > 7 * 86400) || Math.abs(time) > 1e10)
			return 0;
		// "adjusted" GPS time has a billion taken off (some files that do don't say so): whichever gives the year
		for (double off : new double[] { 1e9, 0 })
		{
			java.time.LocalDate d = java.time.LocalDate.ofEpochDay((long) Math.floor((time + off + GPS_START) / 86400));
			if (year > 0 ? Math.abs(d.getYear() - year) <= 1 : d.getYear() >= 1995 && !d.isAfter(java.time.LocalDate.now()))
				return d.getYear() * 10000 + d.getMonthValue() * 100 + d.getDayOfMonth();
		}
		return 0;
	}

	/** Reads a page of the hierarchy: its entries. */
	private synchronized void readPage(long at, long size) throws IOException
	{
		if (size % 32 != 0 || size <= 0 || size > (1 << 26))
			throw new IOException("COPC: a hierarchy page of " + size + " bytes: " + url);
		ByteBuffer p = le(range("h" + at + "-" + size, at, at + size - 1, b -> whole(b, size)));
		for (int o = 0; o + 32 <= p.capacity(); o += 32)
		{
			String key = p.getInt(o) + "-" + p.getInt(o + 4) + "-" + p.getInt(o + 8) + "-" + p.getInt(o + 12);
			long[] e = { p.getLong(o + 16), p.getInt(o + 24), p.getInt(o + 28) };
			if (entries.put(key, e) == null)
			{
				int last = key.lastIndexOf('-');
				columns.computeIfAbsent(key.substring(0, last), k -> new ArrayList<Long>()).add(Long.parseLong(key.substring(last + 1)));
			}
		}
	}

	/** the nodes over a square of a depth, each's page of the hierarchy read if it's in one of its own */
	@Override
	public Map<String, Long> column(int d, long nx, long ny) throws IOException
	{
		String column = d + "-" + nx + "-" + ny;
		List<Long> zs;
		synchronized (this)
		{
			List<Long> c = columns.get(column);
			zs = c == null ? new ArrayList<Long>() : new ArrayList<Long>(c);
		}
		Map<String, Long> out = new LinkedHashMap<String, Long>();
		for (long nz : zs)
		{
			String key = column + "-" + nz;
			long[] e;
			synchronized (this)
			{
				e = entries.get(key);
				if (e != null && e[2] == -1)
				{
					readPage(e[0], e[1]);
					e = entries.get(key);
				}
			}
			out.put(key, e == null || e[2] < 0 ? 0 : e[2]);
		}
		return out;
	}

	/** @return the octree's square: west, south and its size (m) */
	double[] square() throws IOException
	{
		open();
		return new double[] { cx - half, cy - half, 2 * half };
	}

	/** @return the nodes over places wanted, down the tree till the points over a square are density a square meter or more */
	List<String> nodes(CloudTerrain.Wanted wanted, double density) throws IOException
	{
		open();
		return CloudTerrain.nodes(this, cx - half, cy - half, 2 * half, wanted, density);
	}

	/** @return the terrain of nodes: theirs this session, else read (kept or downloaded, see pieces) */
	List<CloudTerrain.Piece> pieces(List<String> keys, EdgeHeights.Progress progress) throws IOException
	{
		open();
		List<CloudTerrain.Piece> out = new ArrayList<CloudTerrain.Piece>();
		List<String> toRead = new ArrayList<String>();
		synchronized (this)
		{
			for (String k : keys)
			{
				SoftReference<CloudTerrain.Piece> s = nodes.get(k);
				CloudTerrain.Piece p = s == null ? null : s.get();
				if (p != null)
					out.add(p);
				else
					toRead.add(k);
			}
		}
		out.addAll(EptCloud.readAll(toRead, keys.size() - toRead.size(), keys.size(), this::piece, progress));
		return out;
	}

	/** @return a node's terrain, read from its chunk */
	private CloudTerrain.Piece piece(String key) throws IOException
	{
		final long[] e;
		synchronized (this)
		{
			e = entries.get(key);
		}
		if (e == null || e[2] <= 0)
			return new CloudTerrain.Piece(cx - half, cy - half, new float[0]);
		CloudTerrain.Piece p = range("n" + e[0] + "-" + e[1], e[0], e[0] + e[1] - 1,
			chunk -> CloudTerrain.read(las(whole(chunk, e[1]), (int) e[2]), terrain, cx - half, cy - half));
		synchronized (this)
		{
			nodes.put(key, new SoftReference<CloudTerrain.Piece>(p));
		}
		return p;
	}

	/**
	 * @return a node's chunk as a LAS or LAZ file of its own: the header (no other
	 *         VLRs or EVLRs, its points the node's), the laszip VLR with them as its
	 *         chunk size (read in one go: no chunk table wanted) and 8 bytes where the
	 *         chunk table's place would be, then the chunk
	 */
	byte[] las(byte[] chunk, int points)
	{
		boolean compressed = (head[104] & 0x80) != 0;
		int vlr = compressed ? lazLength : 0, start = HEADER + vlr + (compressed ? 8 : 0);
		ByteBuffer o = ByteBuffer.allocate(start + chunk.length).order(ByteOrder.LITTLE_ENDIAN);
		o.put(head, 0, HEADER);
		if (compressed)
		{
			o.put(head, lazAt, lazLength);
			o.putLong(0);
		}
		o.put(chunk);
		int format = head[104] & 0x3f;
		o.putShort(94, (short) HEADER);
		o.putInt(96, HEADER + vlr);
		o.putInt(100, compressed ? 1 : 0);
		o.putInt(107, format < 6 ? points : 0);
		for (int k = 0; k < 5; k++)
			o.putInt(111 + 4 * k, 0);
		o.putLong(227, 0);
		o.putLong(235, 0);
		o.putInt(243, 0);
		o.putLong(247, points);
		for (int k = 0; k < 15; k++)
			o.putLong(255 + 8 * k, 0);
		if (compressed)
			o.putInt(HEADER + 54 + 12, points);
		return o.array();
	}

	/** @return a part's bytes, all size of them there */
	private byte[] whole(byte[] part, long size) throws IOException
	{
		if (part.length != size)
			throw new IOException("COPC: " + part.length + " of a part's " + size + " bytes: " + url);
		return part;
	}

	/** @return what's in a part of the file (first to last byte): kept, else downloaded and kept under a name (CloudTerrain.read) */
	private <T> T range(String name, long first, long last, CloudTerrain.Parse<T> parse) throws IOException
	{
		return CloudTerrain.read(new File(kept, name), () -> Web.getRange(url, first, last), parse);
	}
}
