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
 * Checks Google's GEM-15 terrain model (ElevationSource.GEM15) offline, against a
 * made-up bucket on this computer that sends parts of files and has one square of
 * the model, laid out as the real ones are (a BigTIFF on the square's UTM zone,
 * Float32 tiles compressed with Deflate, NaN for no data, an overview):
 * <ul>
 * <li>a place's square: its folder and name, as the bucket has them;</li>
 * <li>the best source where no national one is (Kyalami), not where one is
 * (Hockenheim);</li>
 * <li>the heights between the pixels' middles, on the square's zone; none where the
 * model has no data, or where there's no square (the sea), which is asked for once a
 * session;</li>
 * <li>an elevation map's area at the overview as fine as asked for, the same
 * heights.</li>
 * </ul>
 * Usage: Gem15Check (no arguments)
 */
public class Gem15Check
{
	private static int					failed;
	/** the made-up square's model: its left and top edges on UTM zone 23 south (m), its pixel (m), size (pixels), tile size */
	private static double				left, top;
	private static final double			PIXEL		= 15;
	private static final int			SIZE		= 640, TILE = 16;
	private static final Projections.Projection	UTM	= Projections.utm(23, true);
	/** the square the bucket has (Interlagos's) */
	private static final String			SQUARE		= "/gem/m30_m50/wm47sm24/dtm/zall/mosaic.tif";
	private static final AtomicLong		requests	= new AtomicLong(), missing = new AtomicLong();

	/** the made-up heights: a plane, at full resolution's pixel c, r (from the top left) */
	static float plane(double c, double r)
	{
		return (float) (750 + 0.01 * c + 0.02 * r);
	}

	/** @return the height between the pixels' middles at a point of the zone */
	static double expected(double x, double y)
	{
		return 750 + 0.01 * ((x - left) / PIXEL - 0.5) + 0.02 * ((top - y) / PIXEL - 0.5);
	}

	/** @return a tile's pixels compressed (zlib, as TIFF's Deflate), each the plane's at its middle in full resolution's pixels, scale pixels each; a block of no data (NaN) at full resolution */
	static byte[] tile(int tx, int ty, int scale)
	{
		ByteBuffer b = ByteBuffer.allocate(TILE * TILE * 4).order(ByteOrder.LITTLE_ENDIAN);
		for (int r = 0; r < TILE; r++)
			for (int c = 0; c < TILE; c++)
			{
				int pc = tx * TILE + c, pr = ty * TILE + r;
				// no data: the full resolution's pixels 480 to 495 across, 160 to 175 down
				boolean none = scale == 1 && pc >= 480 && pc < 496 && pr >= 160 && pr < 176;
				b.putFloat(none ? Float.NaN : plane((pc + 0.5) * scale - 0.5, (pr + 0.5) * scale - 0.5));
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

	/** @return the made-up model: a BigTIFF on UTM zone 23 south (EPSG:32723), the full resolution and a 30 m overview, no data "nan" as GDAL writes it */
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
		byte[] noData = "nan\0".getBytes(StandardCharsets.US_ASCII);
		short[] geoKeys = { 1, 1, 0, 3, 1024, 0, 1, 1, 1025, 0, 1, 1, 3072, 0, 1, (short) 32723 };
		long scaleAt = values, tieAt = scaleAt + 24, keysAt = tieAt + 48;
		long[] offsetsAt = new long[2], countsAt = new long[2];
		long at = keysAt + 2L * geoKeys.length;
		for (int level = 0; level < 2; level++)
		{
			offsetsAt[level] = at;
			at += 8L * tiles.get(level).size();
			countsAt[level] = at;
			at += 4L * tiles.get(level).size();
		}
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
		b.putDouble(PIXEL).putDouble(PIXEL).putDouble(0);
		b.putDouble(0).putDouble(0).putDouble(0).putDouble(left).putDouble(top).putDouble(0);
		for (short k : geoKeys)
			b.putShort(k);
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

	/** @return a point of the zone's latitude and longitude (the projection turned round, a few steps) */
	static double[] latLon(double x, double y)
	{
		double lat = -23.7, lon = -46.7;
		for (int k = 0; k < 10; k++)
		{
			double[] p = UTM.project(lat, lon), dx = UTM.project(lat, lon + 1e-4), dy = UTM.project(lat + 1e-4, lon);
			double a = (dx[0] - p[0]) / 1e-4, b = (dy[0] - p[0]) / 1e-4, c = (dx[1] - p[1]) / 1e-4, d = (dy[1] - p[1]) / 1e-4;
			double ex = x - p[0], ey = y - p[1], det = a * d - b * c;
			lon += (d * ex - b * ey) / det;
			lat += (a * ey - c * ex) / det;
		}
		return new double[] { lat, lon };
	}

	public static void main(String[] args) throws Exception
	{
		// the made-up square's model where Interlagos is, its corner on whole pixels
		double[] interlagos = UTM.project(-23.7032, -46.7001);
		left = Math.floor(interlagos[0] / PIXEL) * PIXEL - PIXEL * SIZE / 2;
		top = Math.floor(interlagos[1] / PIXEL) * PIXEL + PIXEL * SIZE / 2;
		final byte[] file = model();
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/gem/", x -> {
			try
			{
				if (x.getRequestURI().getPath().equals(SQUARE))
					serve(x, file);
				else
				{
					// (no such square: the sea)
					missing.incrementAndGet();
					requests.incrementAndGet();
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
		ElevationSource.gem15 = "http://127.0.0.1:" + server.getAddress().getPort() + "/gem";
		run(server, file);
	}

	/** answers a request for the model, or a part of it (Range), counting it */
	static void serve(com.sun.net.httpserver.HttpExchange x, byte[] file) throws IOException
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
		x.sendResponseHeaders(code, last - first + 1);
		try (OutputStream o = x.getResponseBody())
		{
			o.write(file, first, last - first + 1);
		}
	}

	static void run(HttpServer server, byte[] file) throws Exception
	{
		ElevationSource gem = ElevationSource.GEM15;
		try
		{
			String[][] cells = { { "-23.7032", "-46.7001", "m30_m50/wm47sm24" }, { "-20.5", "-40.5", "m30_m50/wm41sm21" }, { "49.33", "8.57", "p40_p0/w8s49" },
				{ "-1.5", "5.5", "m10_p0/w5sm2" }, { "-0.5", "-0.5", "m10_m10/wm1sm1" }, { "0.2", "0.3", "p0_p0/w0s0" }, { "-10", "-50", "m10_m50/wm50sm10" } };
			StringBuilder names = new StringBuilder();
			boolean named = true;
			for (String[] c : cells)
			{
				String n = ElevationSource.gem15Cell(Double.parseDouble(c[0]), Double.parseDouble(c[1]));
				named &= n.equals(c[2]);
				names.append(names.length() == 0 ? "" : ", ").append(n);
			}
			check(named, "a place's square: its ten-degree folder and one-degree square, as the bucket names them", names.toString());

			check(ElevationSource.best(-25.997, 28.071) == gem && ElevationSource.best(49.33, 8.57) == ElevationSource.BW_DGM1
				&& ElevationSource.best(52.07, -1.02) == ElevationSource.EA && ElevationSource.find("gem-15") == gem,
				"the best source where no national one is (Kyalami), not where one is (Hockenheim, Silverstone); found by its id", "");

			// three points on the model, one in its block of no data (pixels 480-495 across, 160-175 down), one at sea (a square the bucket hasn't)
			double[][] grid = { { left + 4703.3, top - 4699.6 }, { left + 101.25, top - 9300.75 }, { left + 9450.5, top - 220.2 }, { left + 488 * PIXEL, top - 168 * PIXEL } };
			double[] lat = new double[5], lon = new double[5];
			for (int k = 0; k < 4; k++)
			{
				double[] ll = latLon(grid[k][0], grid[k][1]);
				lat[k] = ll[0];
				lon[k] = ll[1];
			}
			lat[4] = -24.5;
			lon[4] = -45.5;
			double[] z = gem.heights(lat, lon, null);
			double worst = 0;
			for (int k = 0; k < 3; k++)
			{
				double[] g = UTM.project(lat[k], lon[k]);
				worst = Math.max(worst, Math.abs(z[k] - expected(g[0], g[1])));
			}
			check(worst < 1e-3 && Double.isNaN(z[3]) && Double.isNaN(z[4]) && missing.get() == 1,
				"the heights between the pixels' middles on the square's UTM zone; none where the model has no data (NaN), or where there's no square (the sea)",
				String.format(Locale.US, "%.3f, %.3f, %.3f, %s, %s m: %.5f m off at worst; %d asked for that isn't there", z[0], z[1], z[2], z[3], z[4], worst,
					missing.get()));

			long before = requests.get();
			double[] again = gem.heights(lat, lon, null);
			check(java.util.Arrays.equals(again, z) && requests.get() == before, "asked again this session: nothing downloaded, the square that isn't there not asked for again",
				(requests.get() - before) + " requests");

			RemoteTiff t = RemoteTiff.open(ElevationSource.gem15 + "/m30_m50/wm47sm24/dtm/zall/mosaic.tif");
			check(t.epsg == 32723 && Double.isNaN(t.noData), "the model's coordinate system (EPSG:32723, UTM zone 23 south) and no data (\"nan\": NaN) read from its header",
				"EPSG " + t.epsg + ", no data " + t.noData);

			ElevationSource.Area area = gem.area(lat[0] - 0.01, lon[0] - 0.01, lat[0] + 0.01, lon[0] + 0.01, 30, null);
			double[] g0 = UTM.project(lat[0], lon[0]);
			double a = area.at(lat[0], lon[0]), sea = area.at(lat[4], lon[4]);
			check(gem.sendsAreas() && Math.abs(a - expected(g0[0], g0[1])) < 1e-3 && Double.isNaN(sea),
				"an elevation map's area, at the overview as fine as asked for (30 m): the same heights, none in a square that isn't there",
				String.format(Locale.US, "%.3f m, %s", a, sea));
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
