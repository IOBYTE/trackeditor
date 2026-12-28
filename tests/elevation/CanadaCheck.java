package utils.geo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import com.sun.net.httpserver.HttpServer;

/**
 * Checks Canada's HRDEM mosaic (ElevationSource.CANADA) offline, against made-up
 * tiles laid out as NRCan's cloud-optimised GeoTIFFs are (BigTIFFs on Canada Atlas
 * Lambert, EPSG:3979, Float32 tiles compressed with LZW, -32767 for no data, an
 * overview, a list of where the tiles are too long to read whole with the
 * header, named i_j-mosaic-1m-dtm.tif by their square of the 500 km grid) on a
 * server on this computer that sends parts of files:
 * <ul>
 * <li>Canada Atlas Lambert with the datum shift to NAD83(CSRS): NRCan's catalog's
 * tile corners (its latitudes and longitudes, WGS84) on the tiles' edges;</li>
 * <li>it covers Calabogie, Mosport and Montreal, not Watkins Glen;</li>
 * <li>the heights between the pixels' middles, from the tile of the place's square;
 * where the tile has no data, SRTM's;</li>
 * <li>only the entries of the list of where the tiles are that the tiles read need;
 * asked again in a session, nothing downloaded;</li>
 * <li>where a square has no tile of its own, a neighbour's that reaches into it (as
 * 5_3, 7_8 and 11_4 do at the mosaic's edges);</li>
 * <li>an elevation map's area at the overview as fine as asked for, the same
 * heights.</li>
 * </ul>
 * Usage: CanadaCheck (no arguments)
 */
public class CanadaCheck
{
	private static int						failed;
	/** the made-up tile: its left and top edges on EPSG:3979 (m), size (pixels a meter), tile size */
	private static double					left, top;
	private static final int				SIZE	= 1600, TILE = 16;
	/** the requests for each file, by its path */
	private static final Map<String, AtomicInteger>	asked	= new ConcurrentHashMap<String, AtomicInteger>();
	/** where the full resolution's list of tile offsets is in the file, and how long; the bytes asked for from it */
	private static long						listAt, listLength;
	private static final AtomicLong			listBytes	= new AtomicLong();

	/** the made-up heights: a plane, at full resolution's pixel c, r (from the top left) */
	static float plane(double c, double r)
	{
		return (float) (150 + 0.01 * c + 0.02 * r);
	}

	/** @return the height between the pixels' middles at a point of EPSG:3979 */
	static double expected(double x, double y)
	{
		return 150 + 0.01 * (x - left - 0.5) + 0.02 * (top - y - 0.5);
	}

	/** @return bytes compressed as TIFF's LZW: MSB first codes, 256 clear, 257 end, the code width growing one code early */
	static byte[] lzw(byte[] in)
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		long[] bits = { 0, 0 };
		Map<Long, Integer> table = new HashMap<Long, Integer>();
		int next = 258, width = 9, prefix = -1;
		write(out, bits, 256, width);
		for (byte by : in)
		{
			int c = by & 0xff;
			if (prefix < 0)
			{
				prefix = c;
				continue;
			}
			Integer known = table.get(((long) prefix << 8) | c);
			if (known != null)
			{
				prefix = known;
				continue;
			}
			write(out, bits, prefix, width);
			table.put(((long) prefix << 8) | c, next++);
			if (next >= (1 << width) && width < 12)
				width++;
			if (next >= 4093)
			{
				write(out, bits, 256, width);
				table.clear();
				next = 258;
				width = 9;
			}
			prefix = c;
		}
		if (prefix >= 0)
		{
			write(out, bits, prefix, width);
			// (the reader adds a code for that one before it reads the end)
			if (next + 1 >= (1 << width) && width < 12)
				width++;
		}
		write(out, bits, 257, width);
		if (bits[1] > 0)
			out.write((int) (bits[0] << (8 - bits[1])) & 0xff);
		return out.toByteArray();
	}

	/** writes a code, most significant bit first: bits holds what's waiting and how many */
	private static void write(ByteArrayOutputStream out, long[] bits, int code, int width)
	{
		bits[0] = (bits[0] << width) | code;
		bits[1] += width;
		while (bits[1] >= 8)
		{
			out.write((int) (bits[0] >> (bits[1] - 8)) & 0xff);
			bits[1] -= 8;
		}
		bits[0] &= (1L << bits[1]) - 1;
	}

	/** @return a tile's pixels compressed (LZW), each the plane's at its middle in full resolution's pixels, scale pixels each; a block of no data at full resolution */
	static byte[] tile(int tx, int ty, int scale)
	{
		ByteBuffer b = ByteBuffer.allocate(TILE * TILE * 4).order(ByteOrder.LITTLE_ENDIAN);
		for (int r = 0; r < TILE; r++)
			for (int c = 0; c < TILE; c++)
			{
				int pc = tx * TILE + c, pr = ty * TILE + r;
				// no data: the full resolution's pixels 800 to 815 across, 400 to 415 down
				boolean none = scale == 1 && pc >= 800 && pc < 816 && pr >= 400 && pr < 416;
				b.putFloat(none ? -32767f : plane((pc + 0.5) * scale - 0.5, (pr + 0.5) * scale - 0.5));
			}
		return lzw(b.array());
	}

	/** a BigTIFF directory entry: its tag, type, count and value (inline) or where its values are */
	private static void entry(ByteBuffer b, int tag, int type, long count, long value)
	{
		b.putShort((short) tag).putShort((short) type).putLong(count).putLong(value);
	}

	/** @return the made-up tile: a BigTIFF, the full resolution and a 2 m overview, its full resolution's list of tile offsets longer than RemoteTiff reads with the header */
	static byte[] model() throws IOException
	{
		int[] sizes = { SIZE, SIZE / 2 };
		List<List<byte[]>> tiles = new ArrayList<List<byte[]>>();
		for (int level = 0; level < 2; level++)
		{
			List<byte[]> t = new ArrayList<byte[]>();
			int across = sizes[level] / TILE;
			for (int ty = 0; ty < across; ty++)
				for (int tx = 0; tx < across; tx++)
					t.add(tile(tx, ty, level == 0 ? 1 : 2));
			tiles.add(t);
		}
		// the layout: the header, two directories, their values, then the tiles
		int entries0 = 17, entries1 = 14;
		long ifd0 = 16, ifd1 = ifd0 + 8 + 20L * entries0 + 8, values = ifd1 + 8 + 20L * entries1 + 8;
		byte[] noData = "-32767\0".getBytes(StandardCharsets.US_ASCII);
		short[] geoKeys = { 1, 1, 0, 3, 1024, 0, 1, 1, 1025, 0, 1, 1, 3072, 0, 1, 3979 };
		long scaleAt = values, tieAt = scaleAt + 24, keysAt = tieAt + 48, noDataAt = keysAt + 2L * geoKeys.length;
		long[] offsetsAt = new long[2], countsAt = new long[2];
		long at = noDataAt + noData.length;
		for (int level = 0; level < 2; level++)
		{
			offsetsAt[level] = at;
			at += 8L * tiles.get(level).size();
			countsAt[level] = at;
			at += 4L * tiles.get(level).size();
		}
		listAt = offsetsAt[0];
		listLength = 8L * tiles.get(0).size();
		long[][] tileAt = new long[2][];
		for (int level = 0; level < 2; level++)
		{
			tileAt[level] = new long[tiles.get(level).size()];
			for (int k = 0; k < tileAt[level].length; k++)
			{
				tileAt[level][k] = at;
				at += tiles.get(level).get(k).length;
			}
		}
		ByteBuffer b = ByteBuffer.allocate((int) at).order(ByteOrder.LITTLE_ENDIAN);
		b.put((byte) 'I').put((byte) 'I').putShort((short) 43).putShort((short) 8).putShort((short) 0).putLong(ifd0);
		for (int level = 0; level < 2; level++)
		{
			b.position((int) (level == 0 ? ifd0 : ifd1));
			b.putLong(level == 0 ? entries0 : entries1);
			if (level == 1)
				entry(b, 254, 4, 1, 1);
			entry(b, 256, 4, 1, sizes[level]);
			entry(b, 257, 4, 1, sizes[level]);
			entry(b, 258, 3, 1, 32);
			entry(b, 259, 3, 1, 5);
			entry(b, 262, 3, 1, 1);
			entry(b, 277, 3, 1, 1);
			entry(b, 284, 3, 1, 1);
			entry(b, 317, 3, 1, 1);
			entry(b, 322, 3, 1, TILE);
			entry(b, 323, 3, 1, TILE);
			entry(b, 324, 16, tiles.get(level).size(), offsetsAt[level]);
			entry(b, 325, 4, tiles.get(level).size(), countsAt[level]);
			entry(b, 339, 3, 1, 3);
			if (level == 0)
			{
				entry(b, 33550, 12, 3, scaleAt);
				entry(b, 33922, 12, 6, tieAt);
				entry(b, 34735, 3, geoKeys.length, keysAt);
				// (a value of 8 bytes or less is in the entry itself)
				b.putShort((short) 42113).putShort((short) 2).putLong(noData.length);
				b.put(java.util.Arrays.copyOf(noData, 8));
			}
			b.putLong(level == 0 ? ifd1 : 0);
		}
		b.position((int) scaleAt);
		b.putDouble(1).putDouble(1).putDouble(0);
		b.putDouble(0).putDouble(0).putDouble(0).putDouble(left).putDouble(top).putDouble(0);
		for (short k : geoKeys)
			b.putShort(k);
		b.put(noData);
		for (int level = 0; level < 2; level++)
		{
			b.position((int) offsetsAt[level]);
			for (long t : tileAt[level])
				b.putLong(t);
			for (byte[] t : tiles.get(level))
				b.putInt(t.length);
		}
		for (int level = 0; level < 2; level++)
			for (int k = 0; k < tiles.get(level).size(); k++)
			{
				b.position((int) tileAt[level][k]);
				b.put(tiles.get(level).get(k));
			}
		return b.array();
	}

	/** @return a point of EPSG:3979's latitude and longitude (the projection turned round, a few steps) */
	static double[] latLon(double x, double y)
	{
		double lat = 45.3, lon = -76.7;
		for (int k = 0; k < 10; k++)
		{
			Projections.Projection p3979 = Projections.CANADA_ATLAS_LAMBERT;
			double[] p = p3979.project(lat, lon), dx = p3979.project(lat, lon + 1e-4), dy = p3979.project(lat + 1e-4, lon);
			double a = (dx[0] - p[0]) / 1e-4, b = (dy[0] - p[0]) / 1e-4, c = (dx[1] - p[1]) / 1e-4, d = (dy[1] - p[1]) / 1e-4;
			double ex = x - p[0], ey = y - p[1], det = a * d - b * c;
			lon += (d * ex - b * ey) / det;
			lat += (a * ey - c * ex) / det;
		}
		return new double[] { lat, lon };
	}

	/**
	 * NRCan's catalog's tiles (STAC, hrdem-mosaic-1m, December 2026): each one's
	 * square on EPSG:3979 (west, south, east, north, m), and points of its outline
	 * as the catalog has them, latitude and longitude on WGS84 to 6 decimals
	 */
	private static final String[]	CATALOG	= {
		"8_2 1000000 -500000 1500000 0 42.689997,-77.100336;43.927592,-76.476168;45.278714,-75.899935;46.634212,-75.287890;47.230568,-76.791226;47.612458,-78.821729;47.950279,-80.886492;47.084416,-81.840127;45.690059,-82.256194;44.302493,-82.647079;43.540614,-81.743954;43.229800,-79.866316;42.879560,-78.015175",
		"2_6 -2000000 1500000 -1500000 2000000 59.565154,-123.399379;60.850338,-124.455485;62.166523,-125.869456;63.467460,-127.413575;63.098600,-130.030602;62.297101,-132.740320;61.445042,-135.302873;60.351357,-134.839892;59.143249,-133.155763;57.915775,-131.592632;57.809753,-129.632791;58.549312,-127.218842;59.239585,-124.698822",
		"11_4 2500000 500000 3050000 1000000 44.601463,-54.817007;45.682615,-53.518870;46.874681,-52.177168;48.052115,-50.760544;49.013489,-52.544996;49.943710,-54.411987;50.839856,-56.363934;50.069981,-57.865281;48.784117,-59.139435;47.488636,-60.337669;46.602283,-58.991418;45.773340,-57.171519;44.912462,-55.419423",
		"6_9 0 3000000 500000 3500000 75.855670,-76.682372;77.114403,-74.587683;78.459950,-72.348832;79.773718,-69.587693;80.416705,-75.267825;80.756165,-83.552242;80.911687,-92.246280;79.960134,-95.000038;78.548510,-95.000033;77.122683,-95.000029;76.472994,-91.542765;76.326151,-85.459255;76.044803,-79.546183" };

	public static void main(String[] args) throws Exception
	{
		// the made-up tile where Calabogie is, its corner on whole meters
		double[] calabogie = Projections.CANADA_ATLAS_LAMBERT.project(45.3050822, -76.6758076);
		left = Math.floor(calabogie[0]) - 700;
		top = Math.floor(calabogie[1]) + 700;
		final byte[] file = model();
		// /hrdem: the tile of Calabogie's square (8_2); /edge: none there, its northern neighbour's (8_3) reaching into it
		final Map<String, byte[]> files = new HashMap<String, byte[]>();
		files.put("/hrdem/8_2-mosaic-1m-dtm.tif", file);
		files.put("/edge/8_3-mosaic-1m-dtm.tif", file);
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", x -> {
			try
			{
				String path = x.getRequestURI().getPath();
				asked.computeIfAbsent(path, p -> new AtomicInteger()).incrementAndGet();
				if (path.startsWith("/otd/"))
					srtm(x);
				else if (files.containsKey(path))
					serve(x, files.get(path));
				else
				{
					x.sendResponseHeaders(404, -1);
					x.close();
				}
			}
			catch (RuntimeException | IOException e)
			{
				e.printStackTrace();
				throw e;
			}
		});
		server.start();
		String base = "http://127.0.0.1:" + server.getAddress().getPort();
		ElevationSource.canadaCogs = base + "/hrdem";
		ElevationSource.openTopoData = base + "/otd";
		run(server, file, base);
	}

	/** answers Open Topo Data's SRTM: 77 m everywhere */
	static void srtm(com.sun.net.httpserver.HttpExchange x) throws IOException
	{
		String query = java.net.URLDecoder.decode(x.getRequestURI().getRawQuery(), "UTF-8");
		int points = query.substring(query.indexOf("locations=") + "locations=".length()).split("\\|").length;
		StringBuilder b = new StringBuilder("{\"status\":\"OK\",\"results\":[");
		for (int k = 0; k < points; k++)
			b.append(k > 0 ? "," : "").append("{\"elevation\":77.0}");
		byte[] body = b.append("]}").toString().getBytes(StandardCharsets.UTF_8);
		x.sendResponseHeaders(200, body.length);
		try (OutputStream o = x.getResponseBody())
		{
			o.write(body);
		}
	}

	/** answers a request for a tile, or a part of it (Range), counting what's asked for from its list of tile offsets */
	static void serve(com.sun.net.httpserver.HttpExchange x, byte[] file) throws IOException
	{
		String range = x.getRequestHeaders().getFirst("Range");
		int first = 0, last = file.length - 1, code = 200;
		if (range != null)
		{
			String spec = range.substring("bytes=".length());
			first = Integer.parseInt(spec.substring(0, spec.indexOf('-')));
			last = Math.min(file.length - 1, Integer.parseInt(spec.substring(spec.indexOf('-') + 1)));
			code = 206;
			x.getResponseHeaders().add("Content-Range", "bytes " + first + "-" + last + "/" + file.length);
		}
		// (the header's first part, which RemoteTiff reads to open it, not counted)
		long overlap = Math.min(last + 1, listAt + listLength) - Math.max(first, listAt);
		if (overlap > 0 && first > 0)
			listBytes.addAndGet(overlap);
		x.sendResponseHeaders(code, last - first + 1);
		try (OutputStream o = x.getResponseBody())
		{
			o.write(file, first, last - first + 1);
		}
	}

	/** @return the requests for the paths starting with a prefix */
	static int requests(String prefix)
	{
		int n = 0;
		for (Map.Entry<String, AtomicInteger> e : asked.entrySet())
			if (e.getKey().startsWith(prefix))
				n += e.getValue().get();
		return n;
	}

	static void run(HttpServer server, byte[] file, String base) throws Exception
	{
		ElevationSource canada = ElevationSource.CANADA;
		try
		{
			double worst = 0;
			for (String t : CATALOG)
			{
				String[] p = t.split(" ");
				double x0 = Double.parseDouble(p[1]), y0 = Double.parseDouble(p[2]), x1 = Double.parseDouble(p[3]), y1 = Double.parseDouble(p[4]);
				for (String v : p[5].split(";"))
				{
					String[] ll = v.split(",");
					double[] xy = Projections.CANADA_ATLAS_LAMBERT.project(Double.parseDouble(ll[0]), Double.parseDouble(ll[1]));
					worst = Math.max(worst, Math.min(Math.min(Math.abs(xy[0] - x0), Math.abs(xy[0] - x1)), Math.min(Math.abs(xy[1] - y0), Math.abs(xy[1] - y1))));
				}
			}
			check(worst < 0.1, "Canada Atlas Lambert with the datum shift to NAD83(CSRS): NRCan's catalog's tile corners on the tiles' edges (8_2, 2_6, 11_4, 6_9)",
				String.format(Locale.US, "%.3f m off at worst (the catalog's 6 decimals are 0.1 m)", worst));

			check(canada.covers(45.3050822, -76.6758076) && canada.covers(44.0478, -78.6758) && canada.covers(45.5006, -73.5228) && !canada.covers(42.3369, -76.9272),
				"covers Calabogie, Mosport and Montreal, not Watkins Glen", "");

			// three points on the made-up tile, one in its block of no data (pixels 800-815 across, 400-415 down)
			double[][] grid = { { left + 703.3, top - 699.6 }, { left + 101.25, top - 1500.75 }, { left + 1450.5, top - 220.2 }, { left + 808, top - 408 } };
			double[] lat = new double[4], lon = new double[4];
			for (int k = 0; k < 4; k++)
			{
				double[] ll = latLon(grid[k][0], grid[k][1]);
				lat[k] = ll[0];
				lon[k] = ll[1];
			}
			ElevationSource.Sampled s = canada.sample(lat, lon, null);
			double[] z = s.heights;
			double off = 0;
			for (int k = 0; k < 3; k++)
			{
				double[] g = Projections.CANADA_ATLAS_LAMBERT.project(lat[k], lon[k]);
				off = Math.max(off, Math.abs(z[k] - expected(g[0], g[1])));
			}
			check(off < 1e-3 && z[3] == 77 && s.resolution[0] == 1 && s.resolution[3] == ElevationSource.SRTM.resolution && requests("/hrdem/8_2") > 0 && requests("/hrdem/") == requests("/hrdem/8_2"),
				"the heights between the pixels' middles, from the tile of the place's square (8_2); SRTM's where the tile has no data",
				String.format(Locale.US, "%.3f, %.3f, %.3f, %.3f m (%.0f m data): %.5f m off at worst", z[0], z[1], z[2], z[3], s.resolution[3], off));
			check(listBytes.get() > 0 && listBytes.get() <= 3 * 8 * 4 + 3 * 4096 && listLength > RemoteTiff.LONG_LIST,
				"only the entries of the list of where the tiles are that its tiles need, not the whole list",
				String.format(Locale.US, "%d of the list's %d bytes past the header asked for, %d requests for the tile (the file %d bytes)", listBytes.get(), listLength,
					requests("/hrdem/"), file.length));

			int before = requests("/hrdem/");
			double[] again = canada.heights(lat, lon, null);
			check(java.util.Arrays.equals(again, z) && requests("/hrdem/") == before, "asked again this session: nothing downloaded from the tiles",
				(requests("/hrdem/") - before) + " requests");

			// none in Calabogie's square: its northern neighbour's tile reaching into it
			ElevationSource.canadaCogs = base + "/edge";
			double[] edge = canada.heights(new double[] { lat[0], lat[1] }, new double[] { lon[0], lon[1] }, null);
			int edgeAsked = requests("/edge/");
			canada.heights(new double[] { lat[0], lat[1] }, new double[] { lon[0], lon[1] }, null);
			check(edge[0] == z[0] && edge[1] == z[1] && requests("/edge/8_2-") == 1 && requests("/edge/8_3-") > 0 && requests("/edge/") == edgeAsked,
				"where a square has no tile of its own (404), a neighbour's that reaches into it; each tile looked for once a session",
				String.format(Locale.US, "%.3f, %.3f m; 8_2 asked for %d time(s), 8_3 %d, %d tiles looked for", edge[0], edge[1], requests("/edge/8_2-"), requests("/edge/8_3-"),
					asked.keySet().stream().filter(k -> k.startsWith("/edge/")).count()));
			ElevationSource.canadaCogs = base + "/hrdem";

			ElevationSource.Area area = canada.area(lat[0] - 0.002, lon[0] - 0.003, lat[0] + 0.002, lon[0] + 0.003, 2, null);
			double[] g0 = Projections.CANADA_ATLAS_LAMBERT.project(lat[0], lon[0]);
			double a = area.at(lat[0], lon[0]);
			check(canada.sendsAreas() && Math.abs(a - expected(g0[0], g0[1])) < 1e-3, "an elevation map's area, at the overview as fine as asked for (2 m): the same heights",
				String.format(Locale.US, "%.3f m", a));
		}
		finally
		{
			server.stop(0);
		}
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
