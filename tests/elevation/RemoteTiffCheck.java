package utils.geo;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;

/**
 * Checks GeoTIFFs read a part at a time (RemoteTiff) offline, against made-up ones on a
 * server on this computer:
 * <ul>
 * <li>pixels longer across than down: the heights between them right, at full
 * resolution and an overview;</li>
 * <li>the tiles read let go when memory's short, unless an area still has them (run with
 * a small heap: -Xmx256m);</li>
 * <li>Austria's (ElevationSource.BEV) newest edition failing: an older one's heights,
 * noted, and the newest looked for again; not there: an older one's, not noted.</li>
 * </ul>
 * Usage: RemoteTiffCheck (no arguments)
 */
public class RemoteTiffCheck
{
	private static int									failed;
	private static final int							TILE	= 64;
	/** the files the server has, by path; one with no bytes fails (HTTP 500) */
	private static final Map<String, byte[]>			files	= new ConcurrentHashMap<String, byte[]>();
	private static final AtomicInteger					asked	= new AtomicInteger();

	private static double plane(double x, double y, double x0, double y0, double height)
	{
		return height + 0.01 * (x - x0) + 0.03 * (y - y0);
	}

	/**
	 * @return a tiled GeoTIFF (Float32, uncompressed) of width by height pixels (whole
	 *         tiles) of dx by dy from left, top, and its overview at half that, each
	 *         pixel the plane's at its middle
	 */
	private static byte[] tiff(double left, double top, double dx, double dy, int width, int height, double base)
	{
		int entries = 13, levels = 2;
		int ifd = 2 + 12 * entries + 4, scaleAt = 8 + levels * ifd, tieAt = scaleAt + 24, at = tieAt + 48;
		int[] lists = new int[levels], tiles = new int[levels];
		for (int l = 0; l < levels; l++)
		{
			tiles[l] = (width >> l) / TILE * ((height >> l) / TILE);
			lists[l] = at;
			at += 8 * tiles[l];
		}
		int data = at, size = TILE * TILE * 4;
		ByteBuffer b = ByteBuffer.allocate(data + size * (tiles[0] + tiles[1])).order(ByteOrder.LITTLE_ENDIAN);
		b.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(8);
		int next = data;
		for (int l = 0; l < levels; l++)
		{
			b.position(8 + l * ifd);
			b.putShort((short) entries);
			int[][] e = { { 254, 4, 1, l }, { 256, 4, 1, width >> l }, { 257, 4, 1, height >> l }, { 258, 3, 1, 32 }, { 259, 3, 1, 1 }, { 277, 3, 1, 1 }, { 322, 3, 1, TILE },
				{ 323, 3, 1, TILE }, { 324, 4, tiles[l], lists[l] }, { 325, 4, tiles[l], lists[l] + 4 * tiles[l] }, { 339, 3, 1, 3 }, { 33550, 12, 3, scaleAt },
				{ 33922, 12, 6, tieAt } };
			for (int[] t : e)
			{
				b.putShort((short) t[0]).putShort((short) t[1]).putInt(t[2]);
				if (t[1] == 3)
					b.putShort((short) t[3]).putShort((short) 0);
				else
					b.putInt(t[3]);
			}
			b.putInt(l + 1 < levels ? 8 + (l + 1) * ifd : 0);
			int across = (width >> l) / TILE;
			for (int k = 0; k < tiles[l]; k++)
			{
				b.putInt(lists[l] + 4 * k, next);
				b.putInt(lists[l] + 4 * (tiles[l] + k), size);
				b.position(next);
				for (int r = 0; r < TILE; r++)
					for (int c = 0; c < TILE; c++)
						b.putFloat((float) plane(left + (k % across * TILE + c + 0.5) * (dx * (1 << l)), top - (k / across * TILE + r + 0.5) * (dy * (1 << l)), left, top, base));
				next += size;
			}
		}
		b.position(scaleAt);
		b.putDouble(dx).putDouble(dy).putDouble(0).putDouble(0).putDouble(0).putDouble(0).putDouble(left).putDouble(top).putDouble(0);
		return b.array();
	}

	/** uses up the memory there is, so what may be let go is */
	private static void shortOfMemory()
	{
		List<byte[]> all = new ArrayList<byte[]>();
		try
		{
			while (true)
				all.add(new byte[1 << 20]);
		}
		catch (OutOfMemoryError e)
		{
			all = null;
		}
	}

	public static void main(String[] args) throws Exception
	{
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", x -> {
			byte[] file = files.get(x.getRequestURI().getPath());
			asked.incrementAndGet();
			if (file == null || file.length == 0)
			{
				x.sendResponseHeaders(file == null ? 404 : 500, -1);
				x.close();
				return;
			}
			String[] range = x.getRequestHeaders().getFirst("Range").substring(6).split("-");
			int first = Integer.parseInt(range[0]), last = Math.min(file.length - 1, Integer.parseInt(range[1]));
			x.getResponseHeaders().add("Content-Range", "bytes " + first + "-" + last + "/" + file.length);
			x.sendResponseHeaders(206, last - first + 1);
			x.getResponseBody().write(file, first, last - first + 1);
			x.close();
		});
		server.start();
		String base = "http://127.0.0.1:" + server.getAddress().getPort();

		// pixels 3 m across and 1 m down
		files.put("/long.tif", tiff(1000, 9000, 3, 1, 512, 512, 100));
		RemoteTiff t = RemoteTiff.open(base + "/long.tif");
		StringBuilder said = new StringBuilder();
		double worst = 0;
		for (int level = 0; level < 2; level++)
		{
			double[] x = { 1400.3, 2200.9, 1100.2 }, y = { 8900.4, 8700.7, 8530.1 };
			RemoteTiff.Part points = t.loadPoints(level, x, y, null), box = t.load(level, 1050, 8510, 2400, 8950, null);
			for (int k = 0; k < x.length; k++)
			{
				double off = Math.max(Math.abs(points.at(x[k], y[k]) - plane(x[k], y[k], 1000, 9000, 100)), Math.abs(box.at(x[k], y[k]) - plane(x[k], y[k], 1000, 9000, 100)));
				worst = Double.isNaN(off) ? Double.NaN : Math.max(worst, off);
			}
			said.append(level == 0 ? "" : ", ").append("level ").append(level).append(" at worst ").append(String.format(Locale.US, "%.4f m off", worst));
		}
		check(worst < 0.001 && t.levelFor(6) == 1 && t.levelFor(5) == 0, "pixels longer across than down: the heights between them", said.toString());

		// memory: 512 by 512 is 1 MB a level
		RemoteTiff.Part held = t.load(0, 1000, 8488, 2536, 9000, null);
		int before = asked.get();
		t.load(0, 1000, 8488, 2536, 9000, null);
		boolean again = asked.get() == before;
		shortOfMemory();
		double still = held.at(1400.3, 8900.4);
		held = null;
		shortOfMemory();
		before = asked.get();
		double fetched = t.loadPoints(0, new double[] { 1400.3 }, new double[] { 8900.4 }, null).at(1400.3, 8900.4);
		double wanted = plane(1400.3, 8900.4, 1000, 9000, 100);
		check(again && Math.abs(still - wanted) < 0.001 && Math.abs(fetched - wanted) < 0.001 && asked.get() > before,
			"the tiles read aren't asked for again, are let go when memory's short, and not while they're in use",
			String.format(Locale.US, "%.3f m while in use, %.3f m fetched again with %d requests", still, fetched, asked.get() - before));

		// Austria: the Red Bull Ring's 50 km tile, 2024's 300 m, 2023's 200 m
		double lat = 47.2197, lon = 14.7647;
		double[] p = Projections.LAEA_EUROPE.project(lat, lon);
		long e = (long) Math.floor(p[0] / 50000) * 50000, n = (long) Math.floor(p[1] / 50000) * 50000;
		String tile = "CRS3035RES50000mN" + n + "E" + e + ".tif", newest = "/20240915/ALS_DTM_" + tile, older = "/20230915/ALS_DTM_" + tile;
		ElevationSource.bevDownload = base;
		// (1024 pixels across the tile and a little more)
		files.put(older, tiff(e, n + 50000, 50, 50, 1024, 1024, 200));
		files.put(newest, new byte[0]);
		List<String> problems = new ArrayList<String>();
		String failing = bev(problems, lat, lon), noted = problems.toString();
		problems.clear();
		files.put(newest, tiff(e, n + 50000, 50, 50, 1024, 1024, 300));
		String back = bev(problems, lat, lon);
		double off = plane(p[0], p[1], e, n + 50000, 0);
		check(failing.equals(whole(200 + off)) && noted.contains("The newest edition of BEV") && back.equals(whole(300 + off)) && problems.isEmpty(),
			"Austria's newest edition failing: an older one's heights, noted; the newest when it's back", failing + " m, then " + back + " m; " + noted);

		server.stop(0);
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	private static String whole(double z)
	{
		return String.format(Locale.US, "%.1f", z);
	}

	private static String bev(List<String> problems, double lat, double lon)
	{
		try
		{
			return whole(ElevationSource.noting(problems, () -> ElevationSource.BEV.heights(new double[] { lat }, new double[] { lon }, null))[0]);
		}
		catch (IOException e)
		{
			return e.toString();
		}
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
