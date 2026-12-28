package utils.geo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.Deflater;

import com.sun.net.httpserver.HttpServer;

/**
 * Checks the Welsh Government's LiDAR terrain model (ElevationSource.WALES)
 * offline, against a made-up cloud-optimised GeoTIFF laid out as the real one is
 * (a BigTIFF on the National Grid, Float32 tiles compressed with Deflate, -9999
 * for no data, an overview, a list of where its tiles are too long to read whole
 * with the header) on a server on this computer that sends parts of files:
 * <ul>
 * <li>the heights between the pixels' middles, on the National Grid;</li>
 * <li>only the entries of the list of where the tiles are that the tiles read need
 * (RemoteTiff.Index), not the whole list;</li>
 * <li>none where the model has no data, and nothing asked for a place outside Wales
 * (Oulton Park, in England near the border);</li>
 * <li>an elevation map's area at the overview as fine as asked for, the same
 * heights.</li>
 * </ul>
 * Usage: WalesCheck (no arguments)
 */
public class WalesCheck
{
	private static int					failed;
	/** the made-up model: its left and top edges on the Grid (m), size (pixels a meter), tile size */
	private static double				left, top;
	private static final int			SIZE	= 1600, TILE = 16;
	private static final AtomicLong		requests	= new AtomicLong(), bytes = new AtomicLong();
	/** where the full resolution's list of tile offsets is in the file, and how long; the bytes asked for from it */
	private static long					listAt, listLength;
	private static final AtomicLong		listBytes	= new AtomicLong();

	/** the made-up heights: a plane, at full resolution's pixel c, r (from the top left) */
	static float plane(double c, double r)
	{
		return (float) (100 + 0.01 * c + 0.02 * r);
	}

	/** @return the height between the pixels' middles at a point of the Grid */
	static double expected(double x, double y)
	{
		return 100 + 0.01 * (x - left - 0.5) + 0.02 * (top - y - 0.5);
	}

	/** @return a tile's pixels compressed (zlib, as TIFF's Deflate), each the plane's at its middle in full resolution's pixels, scale pixels each; a block of no data at full resolution */
	static byte[] tile(int tx, int ty, int scale)
	{
		ByteBuffer b = ByteBuffer.allocate(TILE * TILE * 4).order(ByteOrder.LITTLE_ENDIAN);
		for (int r = 0; r < TILE; r++)
			for (int c = 0; c < TILE; c++)
			{
				int pc = tx * TILE + c, pr = ty * TILE + r;
				// no data: the full resolution's pixels 800 to 815 across, 400 to 415 down
				boolean none = scale == 1 && pc >= 800 && pc < 816 && pr >= 400 && pr < 416;
				b.putFloat(none ? -9999f : plane((pc + 0.5) * scale - 0.5, (pr + 0.5) * scale - 0.5));
			}
		Deflater d = new Deflater();
		d.setInput(b.array());
		d.finish();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buffer = new byte[4096];
		while (!d.finished())
			out.write(buffer, 0, d.deflate(buffer));
		return out.toByteArray();
	}

	/** a BigTIFF directory entry: its tag, type, count and value (inline) or where its values are */
	private static void entry(ByteBuffer b, int tag, int type, long count, long value)
	{
		b.putShort((short) tag).putShort((short) type).putLong(count).putLong(value);
	}

	/** @return the made-up model: a BigTIFF, the full resolution and a 2 m overview, its full resolution's list of tile offsets longer than RemoteTiff reads with the header */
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
		byte[] noData = "-9999\0".getBytes(StandardCharsets.US_ASCII);
		short[] geoKeys = { 1, 1, 0, 3, 1024, 0, 1, 1, 1025, 0, 1, 1, 3072, 0, 1, 27700 };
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
			entry(b, 259, 3, 1, 8);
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

	/** @return a point of the Grid's latitude and longitude (the projection turned round, a few steps) */
	static double[] latLon(double x, double y)
	{
		double lat = 52.5, lon = -3.5;
		for (int k = 0; k < 10; k++)
		{
			double[] p = BritishGrid.fromLatLon(lat, lon), dx = BritishGrid.fromLatLon(lat, lon + 1e-4), dy = BritishGrid.fromLatLon(lat + 1e-4, lon);
			double a = (dx[0] - p[0]) / 1e-4, b = (dy[0] - p[0]) / 1e-4, c = (dx[1] - p[1]) / 1e-4, d = (dy[1] - p[1]) / 1e-4;
			double ex = x - p[0], ey = y - p[1], det = a * d - b * c;
			lon += (d * ex - b * ey) / det;
			lat += (a * ey - c * ex) / det;
		}
		return new double[] { lat, lon };
	}

	public static void main(String[] args) throws Exception
	{
		// the made-up model where Anglesey Circuit (Trac Mon) is, its corner on whole meters
		double[] trac = BritishGrid.fromLatLon(53.1906, -4.4985);
		left = Math.floor(trac[0]) - 700;
		top = Math.floor(trac[1]) + 700;
		final byte[] file = model();
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/wales.tif", x -> {
			try
			{
				serve(x, file);
			}
			catch (RuntimeException | IOException e)
			{
				e.printStackTrace();
				throw e;
			}
		});
		server.start();
		ElevationSource.walesDtm = "http://127.0.0.1:" + server.getAddress().getPort() + "/wales.tif";
		run(server, file);
	}

	/** answers a request for the model, or a part of it (Range), counting what's sent */
	static void serve(com.sun.net.httpserver.HttpExchange x, byte[] file) throws IOException
	{
		{
			requests.incrementAndGet();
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
			bytes.addAndGet(last - first + 1);
			x.sendResponseHeaders(code, last - first + 1);
			try (OutputStream o = x.getResponseBody())
			{
				o.write(file, first, last - first + 1);
			}
		}
	}

	static void run(HttpServer server, byte[] file) throws Exception
	{
		ElevationSource wales = ElevationSource.WALES;
		try
		{
			// three points on the model, one in its block of no data (pixels 800-815 across, 400-415 down), Oulton Park in England
			double[][] grid = { { left + 703.3, top - 699.6 }, { left + 101.25, top - 1500.75 }, { left + 1450.5, top - 220.2 }, { left + 808, top - 408 } };
			double[] lat = new double[5], lon = new double[5];
			for (int k = 0; k < 4; k++)
			{
				double[] ll = latLon(grid[k][0], grid[k][1]);
				lat[k] = ll[0];
				lon[k] = ll[1];
			}
			lat[4] = 53.1797;
			lon[4] = -2.6158;
			check(wales.covers(lat[0], lon[0]) && wales.covers(51.7026, -4.3264) && !wales.covers(lat[4], lon[4]) && !wales.covers(53.19, -2.89)
				&& ElevationSource.best(lat[0], lon[0]) == wales && ElevationSource.best(lat[4], lon[4]) == ElevationSource.EA,
				"covers Wales (Anglesey Circuit, Pembrey), not England near the border (Oulton Park, Chester): the best source in Wales", "");
			double[] z = wales.heights(lat, lon, null);
			double worst = 0;
			for (int k = 0; k < 3; k++)
			{
				double[] g = BritishGrid.fromLatLon(lat[k], lon[k]);
				worst = Math.max(worst, Math.abs(z[k] - expected(g[0], g[1])));
			}
			check(worst < 1e-3 && Double.isNaN(z[3]) && Double.isNaN(z[4]), "the heights between the pixels' middles on the National Grid; none where the model has no data, or outside Wales",
				String.format(Locale.US, "%.3f, %.3f, %.3f, %s, %s m: %.5f m off at worst", z[0], z[1], z[2], z[3], z[4], worst));
			check(listBytes.get() > 0 && listBytes.get() <= 3 * 8 * 4 + 3 * 4096 && listLength > RemoteTiff.LONG_LIST,
				"only the entries of the list of where the tiles are that its tiles need, not the whole list",
				String.format(Locale.US, "%d of the list's %d bytes past the header asked for, %d requests, %d bytes in all (the file %d)", listBytes.get(), listLength, requests.get(), bytes.get(),
					file.length));

			long before = requests.get();
			double[] again = wales.heights(lat, lon, null);
			check(java.util.Arrays.equals(again, z) && requests.get() == before, "asked again this session: nothing downloaded", (requests.get() - before) + " requests");

			ElevationSource.Area area = wales.area(lat[0] - 0.002, lon[0] - 0.003, lat[0] + 0.002, lon[0] + 0.003, 2, null);
			double[] g0 = BritishGrid.fromLatLon(lat[0], lon[0]);
			double a = area.at(lat[0], lon[0]);
			check(wales.sendsAreas() && Math.abs(a - expected(g0[0], g0[1])) < 1e-3, "an elevation map's area, at the overview as fine as asked for (2 m): the same heights",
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
