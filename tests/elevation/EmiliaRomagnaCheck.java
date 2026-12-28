package utils.geo;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;

/**
 * Checks Emilia-Romagna's LIDAR terrain models (ElevationSource.EMILIA_ROMAGNA)
 * offline, against made-up coverage services on this computer that answer as the
 * region's do (December 2026): a piece wholly off a survey's rectangle gets 404,
 * one on it a GeoTIFF on latitude and longitude. With a home folder of its own for
 * what's kept:
 * <ul>
 * <li>at Misano, off the newest survey (2025-26, 404) and on 2023-24: 2023-24's
 * heights between the pixels' middles, and the oldest (2022) not asked;</li>
 * <li>the 404 kept as the survey having nothing there: asked again, nothing
 * downloaded;</li>
 * <li>a service that isn't there (404 for its capabilities too): the import stops
 * with its error, rather than taking coarser data.</li>
 * </ul>
 * Usage: EmiliaRomagnaCheck (no arguments)
 */
public class EmiliaRomagnaCheck
{
	private static int								failed;
	/** the requests for each service, by its path */
	private static final Map<String, AtomicInteger>	asked	= new ConcurrentHashMap<String, AtomicInteger>();

	/** the made-up heights (2023-24's) at a point, m */
	static double plane(double lon, double lat)
	{
		return 20 + 1000 * (lon - 12.68) + 2000 * (lat - 43.96);
	}

	/**
	 * @return a GeoTIFF of the box (west, south, east, north, degrees) width by height
	 *         pixels, each the plane's at its middle: uncompressed Float32 in one strip,
	 *         on WGS84 latitude and longitude
	 */
	static byte[] tiff(double west, double south, double east, double north, int width, int height)
	{
		int entries = 13, values = 8 + 2 + 12 * entries + 4;
		short[] keys = { 1, 1, 0, 3, 1024, 0, 1, 2, 1025, 0, 1, 1, 2048, 0, 1, 4326 };
		int scaleAt = values, tieAt = scaleAt + 24, keysAt = tieAt + 48, noDataAt = keysAt + 2 * keys.length, data = noDataAt + 8;
		byte[] noData = "-9999\0\0\0".getBytes(StandardCharsets.US_ASCII);
		ByteBuffer b = ByteBuffer.allocate(data + 4 * width * height).order(ByteOrder.LITTLE_ENDIAN);
		b.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(8);
		b.putShort((short) entries);
		int[][] e = { { 256, 3, 1, width }, { 257, 3, 1, height }, { 258, 3, 1, 32 }, { 259, 3, 1, 1 }, { 262, 3, 1, 1 }, { 273, 4, 1, data },
			{ 277, 3, 1, 1 }, { 278, 3, 1, height }, { 279, 4, 1, 4 * width * height }, { 339, 3, 1, 3 }, { 33550, 12, 3, scaleAt },
			{ 33922, 12, 6, tieAt }, { 34735, 3, keys.length, keysAt } };
		for (int[] t : e)
		{
			b.putShort((short) t[0]).putShort((short) t[1]).putInt(t[2]);
			if (t[1] == 3 && t[2] == 1)
				b.putShort((short) t[3]).putShort((short) 0);
			else
				b.putInt(t[3]);
		}
		b.putInt(0);
		double dx = (east - west) / width, dy = (north - south) / height;
		b.position(scaleAt);
		b.putDouble(dx).putDouble(dy).putDouble(0);
		b.putDouble(0).putDouble(0).putDouble(0).putDouble(west).putDouble(north).putDouble(0);
		for (short k : keys)
			b.putShort(k);
		b.put(noData);
		for (int r = 0; r < height; r++)
			for (int c = 0; c < width; c++)
				b.putFloat((float) plane(west + (c + 0.5) * dx, north - (r + 0.5) * dy));
		return b.array();
	}

	/** @return a query's value (case ignored), or null */
	static String param(String query, String name)
	{
		for (String kv : query.split("&"))
			if (kv.toUpperCase(Locale.ROOT).startsWith(name + "="))
				return kv.substring(name.length() + 1);
		return null;
	}

	public static void main(String[] args) throws Exception
	{
		File home = java.nio.file.Files.createTempDirectory("emiliaromagna").toFile();
		System.setProperty("user.home", home.getPath());
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		// /wcs/: 2025-26's rectangle stops short of Misano (404 for its pieces), 2023-24 has it, 2022 too; /gone/: no services
		server.createContext("/", x -> {
			try
			{
				String path = x.getRequestURI().getPath(), query = x.getRequestURI().getRawQuery();
				String request = param(query, "REQUEST");
				asked.computeIfAbsent(path + " " + request, p -> new AtomicInteger()).incrementAndGet();
				byte[] body;
				int code = 200;
				if (path.startsWith("/gone/") || "GetCoverage".equals(request) && path.endsWith("/dtmrer2025_26"))
				{
					code = 404;
					body = "<html>404 - Contenuto non trovato</html>".getBytes(StandardCharsets.UTF_8);
				}
				else if ("GetCapabilities".equals(request))
					body = "<WCS_Capabilities/>".getBytes(StandardCharsets.UTF_8);
				else
				{
					String[] box = param(query, "BBOX").split(",");
					body = tiff(Double.parseDouble(box[0]), Double.parseDouble(box[1]), Double.parseDouble(box[2]), Double.parseDouble(box[3]),
						Integer.parseInt(param(query, "WIDTH")), Integer.parseInt(param(query, "HEIGHT")));
				}
				x.sendResponseHeaders(code, body.length);
				try (OutputStream o = x.getResponseBody())
				{
					o.write(body);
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
		ElevationSource.emiliaRomagnaWcs = base + "/wcs/";
		ElevationSource er = ElevationSource.EMILIA_ROMAGNA;
		try
		{
			// Misano's start, and two points in the same piece
			double[] lat = { 43.9621812, 43.9632, 43.9645 }, lon = { 12.6842104, 12.6851, 12.6873 };
			check(er.covers(lat[0], lon[0]), "covers Misano", "");
			double[] z = er.heights(lat, lon, null);
			double off = 0;
			for (int k = 0; k < z.length; k++)
				off = Math.max(off, Math.abs(z[k] - plane(lon[k], lat[k])));
			int newest = count("/wcs/dtmrer2025_26 GetCoverage"), checked = count("/wcs/dtmrer2025_26 GetCapabilities"), middle = count("/wcs/dtmrer2023_24 GetCoverage"),
				oldest = count("/wcs/dtmrer2022 ");
			check(off < 1e-3 && newest == 1 && checked == 1 && middle == 1 && oldest == 0,
				"off the newest survey (2025-26: 404, its service there): 2023-24's heights between the pixels' middles; the oldest (2022) not asked",
				String.format(Locale.US, "%.3f, %.3f, %.3f m: %.5f m off at worst; asked 2025-26 %d time(s) (its capabilities %d), 2023-24 %d, 2022 %d", z[0], z[1], z[2], off,
					newest, checked, middle, oldest));

			int before = total();
			double[] again = er.heights(lat, lon, null);
			File[] none = new File(new File(home, ".trackeditor"), "emilia-romagna").listFiles((d, n) -> n.startsWith("dtmrer2025_26-") && n.endsWith(".none"));
			check(java.util.Arrays.equals(again, z) && total() == before && none != null && none.length == 1,
				"the 404 kept as the survey having nothing there: asked again, nothing downloaded", (total() - before) + " requests, " + (none == null ? 0 : none.length) + " kept");

			// a piece nowhere asked before, with no services at all
			ElevationSource.emiliaRomagnaWcs = base + "/gone/";
			String error = null;
			try
			{
				er.heights(new double[] { 43.9700 }, new double[] { 12.6950 }, null);
			}
			catch (IOException e)
			{
				error = e.getMessage();
			}
			check(error != null && error.contains("404"),
				"a service that isn't there (404 for its capabilities too): the import stops with its error", String.valueOf(error));
		}
		finally
		{
			server.stop(0);
		}
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** @return the requests whose path and request start with a prefix */
	static int count(String prefix)
	{
		int n = 0;
		for (Map.Entry<String, AtomicInteger> e : asked.entrySet())
			if (e.getKey().startsWith(prefix))
				n += e.getValue().get();
		return n;
	}

	static int total()
	{
		return count("");
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
