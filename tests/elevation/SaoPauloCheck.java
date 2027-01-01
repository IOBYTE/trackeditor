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
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import com.sun.net.httpserver.HttpServer;

/**
 * Checks São Paulo's LiDAR point cloud (ElevationSource.SAO_PAULO, EptCloud)
 * offline, against a made-up Entwine Point Tiles cloud on this computer laid out as
 * the real one is (ept.json, a hierarchy whose first file sends on to another for
 * part of the tree, a LAS file a node, SIRGAS 2000 / UTM zone 23 south), its points
 * on a sloping plane: the ground (class 2) and paving (20), with low objects (19)
 * and buildings (6) above it, which aren't the terrain:
 * <ul>
 * <li>it covers Interlagos and is the best source there, not outside São Paulo;</li>
 * <li>the heights are the plane's (the objects and buildings left out); none where
 * the cloud has no terrain near;</li>
 * <li>only the nodes near the places asked about are downloaded, down the tree as
 * deep as the points want; the hierarchy's other file once;</li>
 * <li>asked again in a session, nothing is downloaded; in another session, nothing
 * either (the files are kept);</li>
 * <li>an elevation map's area doesn't go as deep (as for 2 m pixels), and has the
 * same heights.</li>
 * </ul>
 * Usage: SaoPauloCheck (no arguments)
 */
public class SaoPauloCheck
{
	private static int						failed;
	/** the made-up cloud's cube: west, south, bottom (m), and its size */
	private static double					west, south;
	private static final double				BOTTOM	= 500, SIZE = 512;
	private static final Projections.Projection	UTM	= Projections.utm(23, true);
	/** the files the server has (path to bytes), and how often each was asked for */
	private static final Map<String, byte[]>		files	= new HashMap<String, byte[]>();
	private static final Map<String, AtomicLong>	asked	= new ConcurrentHashMap<String, AtomicLong>();

	/** the made-up terrain: a sloping plane (m from the cube's west and south) */
	static double plane(double x, double y)
	{
		return 750 + 0.01 * x + 0.02 * y;
	}

	/** @return a LAS 1.2 file (points format 3) of points: x, y, z (the cloud's coordinates) and class */
	static byte[] las(List<double[]> points)
	{
		int n = points.size();
		ByteBuffer b = ByteBuffer.allocate(227 + 34 * n).order(ByteOrder.LITTLE_ENDIAN);
		b.put("LASF".getBytes(StandardCharsets.US_ASCII)).putShort((short) 0).putShort((short) 0).put(new byte[16]).put((byte) 1).put((byte) 2);
		b.put(new byte[32]).put(java.util.Arrays.copyOf("SaoPauloCheck".getBytes(StandardCharsets.US_ASCII), 32)).putShort((short) 1).putShort((short) 2017);
		b.putShort((short) 227).putInt(227).putInt(0).put((byte) 3).putShort((short) 34).putInt(n);
		b.putInt(n).putInt(0).putInt(0).putInt(0).putInt(0);
		double[] low = { Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE }, high = { -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE };
		for (double[] p : points)
			for (int k = 0; k < 3; k++)
			{
				low[k] = Math.min(low[k], p[k]);
				high[k] = Math.max(high[k], p[k]);
			}
		double ox = Math.floor(low[0]), oy = Math.floor(low[1]), oz = Math.floor(low[2]);
		b.putDouble(0.001).putDouble(0.001).putDouble(0.001).putDouble(ox).putDouble(oy).putDouble(oz);
		b.putDouble(high[0]).putDouble(low[0]).putDouble(high[1]).putDouble(low[1]).putDouble(high[2]).putDouble(low[2]);
		int i = 0;
		for (double[] p : points)
		{
			b.putInt((int) Math.round((p[0] - ox) * 1000)).putInt((int) Math.round((p[1] - oy) * 1000)).putInt((int) Math.round((p[2] - oz) * 1000));
			b.putShort((short) 100).put((byte) 0x09).put((byte) p[3]).put((byte) 0).put((byte) 0).putShort((short) 1);
			b.putDouble(237249 + 1e-5 * i++).putShort((short) 0).putShort((short) 0).putShort((short) 0);
		}
		return b.array();
	}

	/**
	 * Makes the cloud: at depth 0 points 16 m apart over the cube, at 1 4 m apart over
	 * it too, at 2 0.5 m apart over its south-west sixteenth, at 3 0.25 m apart over
	 * its south-west 64th; each in the node whose cube it's in. Every
	 * fourth point is a low object (19, 1.5 m up) or a building (6, 8 m up), the others
	 * ground (2) or paving (20).
	 */
	static void cloud() throws IOException
	{
		double[] spacing = { 16, 4, 0.5, 0.25 }, extent = { SIZE, SIZE, SIZE / 4, SIZE / 8 };
		Map<String, List<double[]>> nodes = new TreeMap<String, List<double[]>>();
		for (int d = 0; d < 4; d++)
		{
			double w = SIZE / (1 << d);
			int k = 0;
			for (double y = spacing[d] / 2; y < extent[d]; y += spacing[d])
				for (double x = spacing[d] / 2; x < extent[d]; x += spacing[d], k++)
				{
					int kind = k % 4;
					int c = kind == 0 ? 2 : kind == 1 ? 20 : kind == 2 ? 19 : 6;
					double z = plane(x, y) + (c == 19 ? 1.5 : c == 6 ? 8 : 0);
					String key = d + "-" + (long) Math.floor(x / w) + "-" + (long) Math.floor(y / w) + "-" + (long) Math.floor((z - BOTTOM) / w);
					nodes.computeIfAbsent(key, n -> new ArrayList<double[]>()).add(new double[] { west + x, south + y, z, c });
				}
		}
		// the hierarchy: its first file down to depth 1, 1-0-0-0's part of the tree in a file of its own
		StringBuilder first = new StringBuilder("{"), sub = new StringBuilder("{");
		for (Map.Entry<String, List<double[]>> e : nodes.entrySet())
		{
			String key = e.getKey();
			int d = Integer.parseInt(key.substring(0, key.indexOf('-')));
			files.put("/sp/ept-data/" + key + ".laz", las(e.getValue()));
			if (d == 0 || d == 1 && !key.startsWith("1-0-0-"))
				first.append(first.length() > 1 ? "," : "").append('"').append(key).append("\":").append(e.getValue().size());
			else
			{
				if (key.startsWith("1-0-0-"))
					first.append(first.length() > 1 ? "," : "").append('"').append(key).append("\":-1");
				sub.append(sub.length() > 1 ? "," : "").append('"').append(key).append("\":").append(e.getValue().size());
			}
		}
		files.put("/sp/ept-hierarchy/0-0-0-0.json", (first + "}").getBytes(StandardCharsets.US_ASCII));
		// (one file for both of 1-0-0-0's and 1-0-0-1's parts, as each node with -1 is asked for its own: the same counts)
		for (String key : nodes.keySet())
			if (key.startsWith("1-0-0-"))
				files.put("/sp/ept-hierarchy/" + key + ".json", (sub + "}").getBytes(StandardCharsets.US_ASCII));
		files.put("/sp/ept.json", String.format(Locale.US, "{\"bounds\":[%.0f,%.0f,%.0f,%.0f,%.0f,%.0f],\"span\":128,\"dataType\":\"laszip\",\"hierarchyType\":\"json\","
			+ "\"srs\":{\"authority\":\"EPSG\",\"horizontal\":\"31983\"},\"version\":\"1.0.0\"}", west, south, BOTTOM, west + SIZE, south + SIZE, BOTTOM + SIZE).getBytes(StandardCharsets.US_ASCII));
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

	/** @return how many node files (ept-data) of a depth were asked for, in all */
	static long nodesAsked(int depth)
	{
		long n = 0;
		for (Map.Entry<String, AtomicLong> e : asked.entrySet())
			if (e.getKey().startsWith("/sp/ept-data/" + depth + "-"))
				n += e.getValue().get();
		return n;
	}

	static long allAsked()
	{
		long n = 0;
		for (AtomicLong a : asked.values())
			n += a.get();
		return n;
	}

	/** where what's printed to System.err goes (the library keeps the stream it finds there first) */
	private static volatile OutputStream	errors;

	public static void main(String[] args) throws Exception
	{
		final java.io.PrintStream err = System.err;
		errors = err;
		System.setErr(new java.io.PrintStream(new OutputStream()
		{
			@Override
			public void write(int b) throws IOException
			{
				errors.write(b);
			}

			@Override
			public void write(byte[] b, int from, int length) throws IOException
			{
				errors.write(b, from, length);
			}
		}, true));
		// a home folder of its own, for what's kept
		File home = java.nio.file.Files.createTempDirectory("saopaulo-check").toFile();
		System.setProperty("user.home", home.getPath());
		// the made-up cloud where Interlagos is, its corner on whole meters
		double[] interlagos = UTM.project(-23.7032, -46.7001);
		west = Math.floor(interlagos[0]) - 50;
		south = Math.floor(interlagos[1]) - 50;
		cloud();
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		com.sun.net.httpserver.HttpHandler handler = x -> {
			String path = x.getRequestURI().getPath().replaceFirst("^/sp2/", "/sp/");
			byte[] file = files.get(path);
			asked.computeIfAbsent(path, p -> new AtomicLong()).incrementAndGet();
			if (file == null)
			{
				x.sendResponseHeaders(404, -1);
				x.close();
				return;
			}
			x.sendResponseHeaders(200, file.length);
			try (OutputStream o = x.getResponseBody())
			{
				o.write(file);
			}
		};
		server.createContext("/sp/", handler);
		server.createContext("/sp2/", handler);
		server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(4));
		server.start();
		String address = "http://127.0.0.1:" + server.getAddress().getPort() + "/sp";
		ElevationSource.saoPauloLidar = address;
		ElevationSource sp = ElevationSource.SAO_PAULO;
		try
		{
			check(sp.covers(-23.7032, -46.7001) && !sp.covers(-22.97, -43.40) && !sp.covers(49.33, 8.57) && ElevationSource.best(-23.7032, -46.7001) == sp
				&& ElevationSource.best(-22.97, -43.40) == ElevationSource.GEM15 && ElevationSource.find("pmsp-lidar") == sp,
				"covers Interlagos and is the best source there, not outside Sao Paulo (Jacarepagua, Hockenheim); found by its id", "");

			// places (m from the cube's west and south): one where depth 3's points are, one where depth 2's, one where depth 1's (4 m apart), one off the cloud (none)
			double[][] at = { { 20.3, 40.7 }, { 100.25, 60.5 }, { 200.2, 150.9 }, { 700, 700 } };
			double[] lat = new double[at.length], lon = new double[at.length];
			for (int k = 0; k < at.length; k++)
			{
				double[] ll = latLon(west + at[k][0], south + at[k][1]);
				lat[k] = ll[0];
				lon[k] = ll[1];
			}
			double[] z = sp.heights(lat, lon, null);
			double worst = 0;
			for (int k = 0; k < 3; k++)
			{
				double[] g = UTM.project(lat[k], lon[k]);
				worst = Math.max(worst, Math.abs(z[k] - plane(g[0] - west, g[1] - south)));
			}
			check(worst < 0.005 && Double.isNaN(z[3]), "the heights are the ground's and the paving's plane (low objects and buildings left out); none where the cloud has no terrain near",
				String.format(Locale.US, "%.3f, %.3f, %.3f, %s m: %.4f m off at worst", z[0], z[1], z[2], z[3], worst));

			// the nodes near: depth 1's south-east and north-west quarters (1-1-0-*, 1-0-1-*) aren't near any of the places
			Set<String> data = new java.util.TreeSet<String>();
			for (String p : asked.keySet())
				if (p.startsWith("/sp/ept-data/"))
					data.add(p.substring("/sp/ept-data/".length(), p.length() - 4));
			long all = 0;
			for (String p : files.keySet())
				if (p.startsWith("/sp/ept-data/"))
					all++;
			long hierarchy = 0;
			for (Map.Entry<String, AtomicLong> e : asked.entrySet())
				if (e.getKey().startsWith("/sp/ept-hierarchy/1-"))
					hierarchy += e.getValue().get();
			boolean far = false;
			for (String k : data)
				far |= k.startsWith("1-1-0-") || k.startsWith("1-0-1-");
			check(data.size() < all && nodesAsked(3) > 0 && hierarchy == 1 && !far,
				"only the nodes near the places asked about, down the tree as deep as the points want; the hierarchy's other file once",
				data.size() + " of " + all + " nodes (" + nodesAsked(3) + " of depth 3), " + hierarchy + " of the hierarchy's other files");

			long before = allAsked();
			double[] again = sp.heights(lat, lon, null);
			check(java.util.Arrays.equals(again, z) && allAsked() == before, "asked again this session: nothing downloaded", (allAsked() - before) + " requests");

			// another session: a cloud of its own reads what's kept
			EptCloud other = new EptCloud(address, UTM, new File(new File(new File(home, ".trackeditor"), "ept"), sp.id), 2, 20);
			final double[] p0 = UTM.project(lat[0], lon[0]);
			before = allAsked();
			CloudTerrain t = other.terrain(other.nodes((w, s, e, n) -> e >= p0[0] - 4 && w <= p0[0] + 4 && n >= p0[1] - 4 && s <= p0[1] + 4, CloudTerrain.POINTS), null);
			double kept = t.heightAt(p0[0], p0[1]);
			check(allAsked() == before && Math.abs(kept - z[0]) < 1e-6, "another session: what's kept is read, nothing downloaded", (allAsked() - before) + " requests, " + t.size() + " terrain points");

			// more sessions, every file kept (ept.json, the hierarchy, the nodes) cut short: those read are downloaded again
			for (double part : new double[] { 0.5, 1, 0 })
			{
				Map<File, byte[]> were = cut(new File(new File(home, ".trackeditor"), "ept"), part);
				EptCloud mended = new EptCloud(address, UTM, new File(new File(new File(home, ".trackeditor"), "ept"), sp.id), 2, 20);
				String problem = "";
				double worstMended = 0;
				// (the library that reads the points prints each cut file's error, as it's meant to fail: shown only when the check fails)
				java.io.ByteArrayOutputStream printed = new java.io.ByteArrayOutputStream();
				errors = printed;
				try
				{
					double[] x = new double[3], y = new double[3];
					for (int k = 0; k < 3; k++)
					{
						double[] g = UTM.project(lat[k], lon[k]);
						x[k] = g[0];
						y[k] = g[1];
					}
					CloudTerrain m = mended.terrain(mended.nodes(CloudTerrain.near(x, y, 4), CloudTerrain.POINTS), null);
					for (int k = 0; k < 3; k++)
						worstMended = Math.max(worstMended, Math.abs(m.heightAt(x[k], y[k]) - z[k]));
				}
				catch (IOException | RuntimeException e)
				{
					problem = ", " + e;
				}
				finally
				{
					errors = err;
				}
				if (!problem.isEmpty() || !(worstMended < 1e-6) || changed(were) != 0)
					System.out.print(printed);
				check(problem.isEmpty() && worstMended < 1e-6 && changed(were) == 0,
					"another session, every file kept " + (part == 1 ? "a byte short" : part == 0 ? "empty" : "cut in half") + ": downloaded again, the same heights",
					were.size() + " files, " + changed(were) + " still damaged, " + worstMended + " m off" + problem);
				for (Map.Entry<File, byte[]> e : were.entrySet())
					java.nio.file.Files.write(e.getKey().toPath(), e.getValue());
			}

			// an elevation map's area, in a home of its own (nothing kept): 2 m pixels' points, not depth 3's
			File home2 = java.nio.file.Files.createTempDirectory("saopaulo-check2").toFile();
			System.setProperty("user.home", home2.getPath());
			// (another address for the same cloud: a cloud of its own)
			ElevationSource.saoPauloLidar = "http://127.0.0.1:" + server.getAddress().getPort() + "/sp2";
			long deep = nodesAsked(3);
			ElevationSource.Area area = sp.area(lat[0] - 0.0002, lon[0] - 0.0002, lat[0] + 0.0002, lon[0] + 0.0002, 1, null);
			double a = area.at(lat[0], lon[0]);
			double[] g1 = UTM.project(lat[0], lon[0]);
			check(sp.sendsAreas() && nodesAsked(3) == deep && Math.abs(a - plane(g1[0] - west, g1[1] - south)) < 0.005,
				"an elevation map's area: as for 2 m pixels however fine they're asked for (depth 3's nodes not downloaded), the same heights",
				String.format(Locale.US, "%.3f m, %d of depth 3's asked for", a, nodesAsked(3) - deep));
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

	/** @return how many files aren't as they were */
	static int changed(Map<File, byte[]> were) throws IOException
	{
		int n = 0;
		for (Map.Entry<File, byte[]> e : were.entrySet())
			if (!e.getKey().isFile() || !java.util.Arrays.equals(java.nio.file.Files.readAllBytes(e.getKey().toPath()), e.getValue()))
				n++;
		return n;
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
