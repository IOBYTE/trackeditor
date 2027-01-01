package utils.geo;

import java.io.File;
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
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import com.sun.net.httpserver.HttpServer;

/**
 * Checks Spain's PNOA-LiDAR (ElevationSource.SPAIN_LIDAR, TileIndex, CopcFile)
 * offline, against a made-up copy of the Open LiDAR Data collection on this
 * computer laid out as the real one is: a survey's folder of cloud optimized point
 * clouds (copc/, 2 km tiles, their points not compressed here) with an index of them
 * (shp/: the tiles' outlines and a record for each with its file name), a survey
 * newer than the other, and the other surveys' folders missing. The points are on a
 * sloping plane: the ground (class 2), with trees (5) and buildings (6) above it:
 * <ul>
 * <li>it covers the Circuit de Barcelona-Catalunya and is the best source there,
 * not outside Spain;</li>
 * <li>the heights are the ground's plane, across two tiles, from the newest survey
 * that has the place, the older one where only it has; none off every tile;</li>
 * <li>only the tiles near the places asked about are read (their records in the
 * index, not the others'), and only their nodes near the places; a page of the
 * hierarchy of its own is read;</li>
 * <li>asked again in a session, nothing is downloaded; in another session, nothing
 * either (the parts read are kept);</li>
 * <li>an elevation map's area has the same heights.</li>
 * </ul>
 * Usage: SpainLidarCheck (no arguments)
 */
public class SpainLidarCheck
{
	private static int						failed;
	private static final Projections.Projection	UTM		= Projections.utm(31, false);
	/** the files the server has (path to bytes), and how often each was asked for */
	private static final Map<String, byte[]>		files	= new HashMap<String, byte[]>();
	private static final Map<String, AtomicLong>	asked	= new ConcurrentHashMap<String, AtomicLong>();
	private static final String					NEW		= "/cnig/Lidar_2015-2021_epsg25831", OLD = "/cnig/Lidar_2008-2015_epsg25831";

	/** the times of a tile's first and last points that its copc VLR says */
	static double	firstTime, lastTime;

	/** the made-up ground: a sloping plane (the zone's coordinates, m); the older survey's is 5 m higher */
	static double plane(double x, double y, boolean old)
	{
		return 150 + 0.01 * (x - 438000) + 0.02 * (y - 4600000) + (old ? 5 : 0);
	}

	/**
	 * @return a COPC file (LAS 1.4, points format 6 not compressed) of a 2 km tile
	 *         whose south-west corner is x0, y0: at depth 0 points 32 m apart, at 1 16
	 *         m, at 2 4 m; one in four (odd across and up) a tree (10 m up) or a
	 *         building (8 m up); the
	 *         hierarchy's first page sends on to another for node 1-0-0-*'s part
	 */
	static byte[] copc(double x0, double y0, boolean old)
	{
		double half = 1000, cx = x0 + half, cy = y0 + half, cz = 200;
		double[] spacing = { 32, 16, 4 };
		Map<String, List<double[]>> nodes = new TreeMap<String, List<double[]>>();
		for (int d = 0; d < 3; d++)
		{
			double w = 2 * half / (1 << d);
			int iy = 0;
			for (double y = spacing[d] / 2; y < 2 * half; y += spacing[d], iy++)
			{
				int ix = 0;
				for (double x = spacing[d] / 2; x < 2 * half; x += spacing[d], ix++)
				{
					int c = ix % 2 == 1 && iy % 2 == 1 ? ((ix / 2 + iy / 2) % 2 == 0 ? 5 : 6) : 2;
					double z = plane(x0 + x, y0 + y, old) + (c == 5 ? 10 : c == 6 ? 8 : 0);
					String key = d + "-" + (long) Math.floor(x / w) + "-" + (long) Math.floor(y / w) + "-" + (long) Math.floor((z - (cz - half)) / w);
					nodes.computeIfAbsent(key, n -> new ArrayList<double[]>()).add(new double[] { x0 + x, y0 + y, z, c });
				}
			}
		}
		long points = 0;
		for (List<double[]> p : nodes.values())
			points += p.size();
		int record = 30, vlr = 54 + 160, start = 375 + vlr;
		// the points, then the hierarchy's pages (its first: depths 0 and 1 save 1-0-0-*, which send on to the second)
		int at = start;
		Map<String, long[]> where = new HashMap<String, long[]>();
		for (Map.Entry<String, List<double[]>> e : nodes.entrySet())
		{
			where.put(e.getKey(), new long[] { at, (long) record * e.getValue().size(), e.getValue().size() });
			at += record * e.getValue().size();
		}
		List<String> first = new ArrayList<String>(), second = new ArrayList<String>();
		for (String key : nodes.keySet())
			if (key.startsWith("0-") || key.startsWith("1-") && !key.startsWith("1-0-0-"))
				first.add(key);
			else if (key.startsWith("1-0-0-") || key.startsWith("2-0-0-") || key.startsWith("2-1-0-") || key.startsWith("2-0-1-") || key.startsWith("2-1-1-"))
				second.add(key);
			else
				first.add(key);
		List<String> sends = new ArrayList<String>();
		for (String key : second)
			if (key.startsWith("1-0-0-"))
				sends.add(key);
		int evlr = at, page1 = evlr + 60, page1Size = 32 * (first.size() + sends.size()), page2 = page1 + page1Size, page2Size = 32 * second.size();
		ByteBuffer b = ByteBuffer.allocate(page2 + page2Size).order(ByteOrder.LITTLE_ENDIAN);
		b.put("LASF".getBytes(StandardCharsets.US_ASCII)).putShort((short) 0).putShort((short) 0x10).put(new byte[16]).put((byte) 1).put((byte) 4);
		b.put(new byte[32]).put(java.util.Arrays.copyOf("SpainLidarCheck".getBytes(StandardCharsets.US_ASCII), 32)).putShort((short) 1).putShort((short) 2016);
		b.putShort((short) 375).putInt(start).putInt(1).put((byte) 6).putShort((short) record).putInt(0);
		for (int i = 0; i < 5; i++)
			b.putInt(0);
		b.putDouble(0.001).putDouble(0.001).putDouble(0.001).putDouble(cx).putDouble(cy).putDouble(0);
		b.putDouble(x0 + 2 * half).putDouble(x0).putDouble(y0 + 2 * half).putDouble(y0).putDouble(400).putDouble(0);
		b.putLong(0).putLong(evlr).putInt(1).putLong(points);
		for (int i = 0; i < 15; i++)
			b.putLong(0);
		// the copc VLR
		b.putShort((short) 0).put(java.util.Arrays.copyOf("copc".getBytes(StandardCharsets.US_ASCII), 16)).putShort((short) 1).putShort((short) 160).put(new byte[32]);
		b.putDouble(cx).putDouble(cy).putDouble(cz).putDouble(half).putDouble(spacing[0]).putLong(page1).putLong(page1Size).putDouble(firstTime).putDouble(lastTime);
		for (int i = 0; i < 11; i++)
			b.putLong(0);
		int i = 0;
		for (List<double[]> list : nodes.values())
			for (double[] p : list)
			{
				b.putInt((int) Math.round((p[0] - cx) * 1000)).putInt((int) Math.round((p[1] - cy) * 1000)).putInt((int) Math.round(p[2] * 1000));
				b.putShort((short) 100).put((byte) 0x11).put((byte) 0).put((byte) p[3]).put((byte) 0).putShort((short) 0).putShort((short) 1).putDouble(1e8 + i++);
			}
		b.putShort((short) 0).put(java.util.Arrays.copyOf("copc".getBytes(StandardCharsets.US_ASCII), 16)).putShort((short) 1000).putLong(page1Size + page2Size).put(new byte[32]);
		for (String key : first)
			entry(b, key, where.get(key));
		for (String key : sends)
			entry(b, key, new long[] { page2, page2Size, -1 });
		for (String key : second)
			entry(b, key, where.get(key));
		return b.array();
	}

	private static void entry(ByteBuffer b, String key, long[] w)
	{
		for (String part : key.split("-"))
			b.putInt(Integer.parseInt(part));
		b.putLong(w[0]).putInt((int) w[1]).putInt((int) w[2]);
	}

	/** @return a tile index's shapefile (.shp) and attributes (.dbf) for tiles (west, south corners of 2 km squares) and their names */
	static byte[][] index(double[][] corners, String[] names)
	{
		int n = corners.length, content = 4 + 32 + 4 + 4 + 4 + 16 * 5;
		ByteBuffer s = ByteBuffer.allocate(100 + n * (8 + content));
		double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
		for (double[] c : corners)
		{
			x0 = Math.min(x0, c[0]);
			y0 = Math.min(y0, c[1]);
			x1 = Math.max(x1, c[0] + 2000);
			y1 = Math.max(y1, c[1] + 2000);
		}
		s.order(ByteOrder.BIG_ENDIAN).putInt(9994);
		s.position(24);
		s.putInt(s.capacity() / 2);
		s.order(ByteOrder.LITTLE_ENDIAN).putInt(1000).putInt(5).putDouble(x0).putDouble(y0).putDouble(x1).putDouble(y1);
		s.position(100);
		for (int r = 0; r < n; r++)
		{
			double[] c = corners[r];
			s.order(ByteOrder.BIG_ENDIAN).putInt(r + 1).putInt(content / 2);
			s.order(ByteOrder.LITTLE_ENDIAN).putInt(5).putDouble(c[0]).putDouble(c[1]).putDouble(c[0] + 2000).putDouble(c[1] + 2000).putInt(1).putInt(5).putInt(0);
			double[][] ring = { { c[0], c[1] }, { c[0], c[1] + 2000 }, { c[0] + 2000, c[1] + 2000 }, { c[0] + 2000, c[1] }, { c[0], c[1] } };
			for (double[] p : ring)
				s.putDouble(p[0]).putDouble(p[1]);
		}
		// the attributes: a short field before the name, as the real index has others after it
		int header = 32 + 2 * 32 + 1, record = 1 + 3 + 254;
		ByteBuffer d = ByteBuffer.allocate(header + n * record + 1).order(ByteOrder.LITTLE_ENDIAN);
		d.put((byte) 3).put((byte) 126).put((byte) 12).put((byte) 27).putInt(n).putShort((short) header).putShort((short) record);
		d.position(32);
		d.put(java.util.Arrays.copyOf("version".getBytes(StandardCharsets.US_ASCII), 11)).put((byte) 'C').putInt(0).put((byte) 3).put(new byte[15]);
		d.put(java.util.Arrays.copyOf("fname".getBytes(StandardCharsets.US_ASCII), 11)).put((byte) 'C').putInt(0).put((byte) 254).put(new byte[15]);
		d.put((byte) 0x0d);
		for (int r = 0; r < n; r++)
		{
			d.put((byte) ' ').put("1.4".getBytes(StandardCharsets.US_ASCII));
			byte[] name = java.util.Arrays.copyOf(names[r].getBytes(StandardCharsets.US_ASCII), 254);
			for (int k = names[r].length(); k < 254; k++)
				name[k] = ' ';
			d.put(name);
		}
		d.put((byte) 0x1a);
		return new byte[][] { s.array(), d.array() };
	}

	static long asked(String prefix)
	{
		long n = 0;
		for (Map.Entry<String, AtomicLong> e : asked.entrySet())
			if (e.getKey().startsWith(prefix))
				n += e.getValue().get();
		return n;
	}

	/** @return a point of the zone's latitude and longitude (the projection turned round, a few steps) */
	static double[] latLon(double x, double y)
	{
		double lat = 41.57, lon = 2.26;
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
		File home = java.nio.file.Files.createTempDirectory("spain-check").toFile();
		System.setProperty("user.home", home.getPath());
		// the newer survey: two tiles meeting at the circuit (south-west corners 438000, 4600000 and 438000, 4602000), one far away
		String[] names = { "PNOA_2016_CAT_438-4602_ORT-CLA-COL.copc.laz", "PNOA_2016_CAT_438-4604_ORT-CLA-COL.copc.laz", "PNOA_2016_CAT_500-4650_ORT-CLA-COL.copc.laz" };
		double[][] corners = { { 438000, 4600000 }, { 438000, 4602000 }, { 500000, 4648000 } };
		byte[][] idx = index(corners, names);
		files.put(NEW + "/shp/files_bbox_Lidar_2015-2021_epsg25831.shp", idx[0]);
		files.put(NEW + "/shp/files_bbox_Lidar_2015-2021_epsg25831.dbf", idx[1]);
		// (the first tile's times as some are: a billion off GPS's, none at first; the second's seconds of the week)
		for (int k = 0; k < 3; k++)
		{
			firstTime = k == 1 ? 378931.4 : 0;
			lastTime = k == 1 ? 381009.2 : 154271009.5;
			files.put(NEW + "/copc/" + names[k], copc(corners[k][0], corners[k][1], false));
		}
		firstTime = -74000000;
		lastTime = -73990000 + 86400 * 2;
		// the older survey: the first tile again (its ground 5 m higher), and one east of the others that only it has
		String[] oldNames = { "PNOA_2009_Lote_438-4602_ORT-CLA-COL.copc.laz", "PNOA_2009_Lote_440-4602_ORT-CLA-COL.copc.laz" };
		double[][] oldCorners = { { 438000, 4600000 }, { 440000, 4600000 } };
		byte[][] oldIdx = index(oldCorners, oldNames);
		files.put(OLD + "/shp/files_bbox_Lidar_2008-2015_epsg25831.shp", oldIdx[0]);
		files.put(OLD + "/shp/files_bbox_Lidar_2008-2015_epsg25831.dbf", oldIdx[1]);
		for (int k = 0; k < 2; k++)
			files.put(OLD + "/copc/" + oldNames[k], copc(oldCorners[k][0], oldCorners[k][1], true));
		// the other zones' surveys: no tiles near (an index of one far away)
		for (String survey : new String[] { "Lidar_2015-2021_epsg25830", "Lidar_2015-2021_epsg25829", "Lidar_2015-2021_epsg4083", "Lidar_2008-2015_epsg25830",
			"Lidar_2008-2015_epsg25829", "Lidar_2008-2015_epsg4083" })
		{
			byte[][] none = index(new double[][] { { 0, 0 } }, new String[] { "far.copc.laz" });
			files.put("/cnig/" + survey + "/shp/files_bbox_" + survey + ".shp", none[0]);
			files.put("/cnig/" + survey + "/shp/files_bbox_" + survey + ".dbf", none[1]);
		}

		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		com.sun.net.httpserver.HttpHandler handler = x -> {
			String path = x.getRequestURI().getPath().replaceFirst("^/cnig\\d/", "/cnig/");
			byte[] file = files.get(path);
			String range = x.getRequestHeaders().getFirst("Range");
			asked.computeIfAbsent(path + (range == null ? "" : "#" + range), p -> new AtomicLong()).incrementAndGet();
			if (file == null)
			{
				x.sendResponseHeaders(404, -1);
				x.close();
				return;
			}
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
		};
		server.createContext("/cnig/", handler);
		for (int k = 2; k <= 5; k++)
			server.createContext("/cnig" + k + "/", handler);
		server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(4));
		server.start();
		ElevationSource.pnoaLidar = "http://127.0.0.1:" + server.getAddress().getPort() + "/cnig";
		ElevationSource es = ElevationSource.SPAIN_LIDAR;
		try
		{
			check(es.covers(41.57, 2.2611) && !es.covers(43.73, 7.42) && ElevationSource.best(41.57, 2.2611) == es && ElevationSource.find("pnoa-lidar") == es,
				"covers the Circuit de Barcelona-Catalunya and is the best source there, not outside Spain (Monaco); found by its id", "");

			// places (the zone's coordinates): three on the first tile (one in its south-west quarter, whose part of the hierarchy is on a page of its own), one on the second, one only the older survey has, one off every tile
			double[][] at = { { 438400.3, 4601700.6 }, { 439100.25, 4600500.5 }, { 438300.3, 4600400.6 }, { 438600.7, 4602400.2 }, { 441000.4, 4601000.9 }, { 437000, 4601000 } };
			double[] lat = new double[at.length], lon = new double[at.length];
			for (int k = 0; k < at.length; k++)
			{
				double[] ll = latLon(at[k][0], at[k][1]);
				lat[k] = ll[0];
				lon[k] = ll[1];
			}
			double[] z = es.heights(lat, lon, null);
			double worst = 0;
			for (int k = 0; k < 5; k++)
			{
				double[] g = UTM.project(lat[k], lon[k]);
				worst = Math.max(worst, Math.abs(z[k] - plane(g[0], g[1], k == 4)));
			}
			check(worst < 0.005 && Double.isNaN(z[5]),
				"the heights are the ground's plane (trees and buildings left out), across two tiles, from the newest survey that has the place, the older where only it has; none off every tile",
				String.format(Locale.US, "%.3f, %.3f, %.3f, %.3f, %.3f (older), %s m: %.4f m off at worst", z[0], z[1], z[2], z[3], z[4], z[5], worst));

			String[] surveys = es.sample(lat, lon, null).surveys;
			check("PNOA_2016_CAT: surveyed up to 2016-08-03".equals(surveys[0]) && surveys[0].equals(surveys[1]) && surveys[0].equals(surveys[2])
				&& "PNOA_2016_CAT: surveyed in 2016".equals(surveys[3]) && "PNOA_2009_Lote: surveyed 2009-05-10 to 2009-05-12".equals(surveys[4]) && surveys[5] == null,
				"which survey each height is from and when it was flown, from its tile's name and its points' times", java.util.Arrays.toString(surveys));

			long far = asked(NEW + "/copc/" + names[2]), oldFirst = asked(OLD + "/copc/" + oldNames[0]);
			long records = asked(NEW + "/shp/files_bbox_Lidar_2015-2021_epsg25831.dbf#bytes=");
			long pages = 0, nodes = 0;
			for (Map.Entry<String, AtomicLong> e : asked.entrySet())
				if (e.getKey().startsWith(NEW + "/copc/" + names[0] + "#"))
					nodes++;
			byte[] tile = files.get(NEW + "/copc/" + names[0]);
			ByteBuffer t = ByteBuffer.wrap(tile).order(ByteOrder.LITTLE_ENDIAN);
			long page1 = t.getLong(375 + 54 + 40), page1Size = t.getLong(375 + 54 + 48);
			pages = asked(NEW + "/copc/" + names[0] + "#bytes=" + (page1 + page1Size) + "-");
			check(far == 0 && oldFirst == 0 && pages >= 1 && records > 0,
				"only the tiles near the places are read (not the far one, nor the older survey's where the newer has the place), and the hierarchy's page of its own",
				String.format(Locale.US, "far tile %d, older survey's first tile %d requests, %d of the first tile's parts (%d of the second page), %d requests of the index's records", far,
					oldFirst, nodes, pages, records));

			long before = asked("/");
			double[] again = es.heights(lat, lon, null);
			check(java.util.Arrays.equals(again, z) && asked("/") == before, "asked again this session: nothing downloaded", (asked("/") - before) + " requests");

			// another session: the surveys made again (another address for the same collection) read what's kept
			ElevationSource.pnoaLidar = "http://127.0.0.1:" + server.getAddress().getPort() + "/cnig2";
			before = asked("/");
			double[] kept = es.heights(lat, lon, null);
			check(java.util.Arrays.equals(kept, z) && asked("/") == before, "another session: what's kept is read, nothing downloaded", (asked("/") - before) + " requests");

			// more sessions, every file kept (the index's parts, the tiles' headers, hierarchies and nodes) cut short: each downloaded again
			double[] parts = { 0.5, 1, 0 };
			for (int k = 0; k < parts.length; k++)
			{
				Map<File, byte[]> were = cut(new File(new File(home, ".trackeditor"), "copc"), parts[k]);
				ElevationSource.pnoaLidar = "http://127.0.0.1:" + server.getAddress().getPort() + "/cnig" + (3 + k);
				String problem = "";
				double[] mended = null;
				try
				{
					mended = es.heights(lat, lon, null);
				}
				catch (IOException | RuntimeException e)
				{
					problem = ", " + e;
				}
				check(java.util.Arrays.equals(mended, z) && changed(were) == 0 && were.size() > 20,
					"another session, every file kept " + (parts[k] == 1 ? "a byte short" : parts[k] == 0 ? "empty" : "cut in half") + ": downloaded again, the same heights",
					were.size() + " files, " + changed(were) + " still damaged" + problem);
				for (Map.Entry<File, byte[]> e : were.entrySet())
					java.nio.file.Files.write(e.getKey().toPath(), e.getValue());
			}

			ElevationSource.Area area = es.area(lat[0] - 0.002, lon[0] - 0.002, lat[0] + 0.002, lon[0] + 0.002, 1, null);
			double a = area.at(lat[0], lon[0]);
			double[] g0 = UTM.project(lat[0], lon[0]);
			check(es.sendsAreas() && Math.abs(a - plane(g0[0], g0[1], false)) < 0.005, "an elevation map's area has the same heights", String.format(Locale.US, "%.3f m", a));
			check(surveys[0].equals(area.survey(lat[0], lon[0])), "and says the same survey", area.survey(lat[0], lon[0]));
		}
		finally
		{
			server.stop(0);
		}
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** Cuts every file kept in a folder short: to a part of its length (0: empty), or less a byte (1). @return their bytes before */
	static Map<File, byte[]> cut(File folder, double part) throws IOException
	{
		Map<File, byte[]> were = new java.util.TreeMap<File, byte[]>();
		File[] in = folder.listFiles();
		if (in != null)
			for (File f : in)
				if (f.isDirectory())
					were.putAll(cut(f, part));
				else
				{
					byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
					were.put(f, b);
					java.nio.file.Files.write(f.toPath(), java.util.Arrays.copyOf(b, part == 1 ? b.length - 1 : (int) (b.length * part)));
				}
		return were;
	}

	/** @return how many files aren't as they were (a tile's header cut past what's read of it, kept as it is, isn't one) */
	static int changed(Map<File, byte[]> were) throws IOException
	{
		int n = 0;
		for (Map.Entry<File, byte[]> e : were.entrySet())
		{
			if (e.getKey().getName().equals("head") && e.getKey().length() > 1000)
				continue;
			if (!e.getKey().isFile() || !java.util.Arrays.equals(java.nio.file.Files.readAllBytes(e.getKey().toPath()), e.getValue()))
				n++;
		}
		return n;
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
