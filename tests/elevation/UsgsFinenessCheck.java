package utils.geo;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;

/**
 * Checks how fine USGS 3DEP's data is said to be (ElevationSource.USGS), offline,
 * against a made-up image service and catalog on this computer: 1 m lidar west of a
 * line, with a hole in it, and 1/3 arc second (10 m) data all over. With a home folder
 * of its own for what's kept.
 *
 * Usage: UsgsFinenessCheck (no arguments)
 */
public class UsgsFinenessCheck
{
	private static int					failed;
	private static final AtomicInteger	pieces	= new AtomicInteger(), catalogs = new AtomicInteger();
	/** the catalog's answer: null for an error */
	private static volatile String		catalog;
	private static volatile boolean		up		= true;

	private static String ring(double x0, double y0, double x1, double y1)
	{
		return String.format(Locale.US, "[[%.1f,%.1f],[%.1f,%.1f],[%.1f,%.1f],[%.1f,%.1f],[%.1f,%.1f]]", x0, y0, x0, y1, x1, y1, x1, y0, x0, y0);
	}

	private static String raster(int id, double pixel, String... rings)
	{
		return raster(id, pixel, 100 * id, "R" + id, "20140324", "\"20140421\"", rings);
	}

	private static String raster(int id, double pixel, int best, String name, String start, String end, String... rings)
	{
		String attributes = ",\"Best\":" + best + ",\"Name\":\"" + name + "\",\"StartDate\":" + start + ",\"EndDate\":" + end;
		return String.format(Locale.US, "{\"attributes\":{\"OBJECTID\":%d,\"pubdate\":20200101,\"LowPS\":%s" + attributes + "},\"geometry\":{\"rings\":[%s]}}", id, pixel, String.join(",", rings));
	}

	/** @return how fine each height is said to be, or what went wrong */
	private static String fine(double[] lat, double[] lon, ElevationSource... others)
	{
		try
		{
			ElevationSource.Sampled s = ElevationSource.USGS.finest(lat, lon, null, Arrays.asList(others));
			StringBuilder b = new StringBuilder();
			for (int i = 0; i < lat.length; i++)
				b.append(i == 0 ? "" : " ").append(String.format(Locale.US, "%.0f", s.resolution[i])).append(s.from[i] == ElevationSource.USGS ? "" : "*");
			return b.toString();
		}
		catch (IOException e)
		{
			return e.toString();
		}
	}

	public static void main(String[] args) throws Exception
	{
		File home = java.nio.file.Files.createTempDirectory("usgs-fineness").toFile(), folder = new File(new File(home, ".trackeditor"), "usgs-3dep");
		System.setProperty("user.home", home.getPath());
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", x -> {
			String path = x.getRequestURI().getPath(), q = x.getRequestURI().getQuery();
			byte[] body;
			int code = 200;
			if (path.equals("/catalog"))
			{
				catalogs.incrementAndGet();
				body = (catalog == null ? "{\"error\":{\"code\":500,\"message\":\"busy\"}}" : catalog).getBytes(StandardCharsets.UTF_8);
			}
			else if (path.equals("/export") && up)
			{
				pieces.incrementAndGet();
				String[] v = q.substring(q.indexOf("bbox=") + 5).split("&")[0].split(",");
				body = EmiliaRomagnaCheck.tiff(Double.parseDouble(v[0]), Double.parseDouble(v[1]), Double.parseDouble(v[2]), Double.parseDouble(v[3]), 1002, 1002);
				ByteBuffer b = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN);
				for (int i = body.length - 4 * 1002 * 1002; i < body.length; i += 4)
					b.putFloat(i, 150);
			}
			else if (path.equals("/samples"))
				body = "{\"samples\":[{\"locationId\":0,\"value\":\"150\",\"resolution\":1},{\"locationId\":1,\"value\":\"151\",\"resolution\":10.3},{\"locationId\":2,\"value\":\"152\"}]}"
					.getBytes(StandardCharsets.UTF_8);
			else
			{
				code = 500;
				body = "down".getBytes(StandardCharsets.US_ASCII);
			}
			x.sendResponseHeaders(code, body.length);
			x.getResponseBody().write(body);
			x.close();
		});
		server.start();
		String base = "http://127.0.0.1:" + server.getAddress().getPort();
		ElevationSource.usgsExport = base + "/export";
		ElevationSource.usgsCatalog = base + "/catalog";
		EdgeHeights.service = base + "/samples";
		EdgeHeights.pointService = base + "/none";

		// COTA; the lidar ends 100 m east of the first point, and has a hole 200 to 300 m west of it
		double[] at = Projections.WEB_MERCATOR.project(30.1328, -97.6411);
		double m = 1 / Math.cos(Math.toRadians(30.1328)), x = at[0], y = at[1];
		String lidar = raster(1, 1.16, ring(x - 5000, y - 5000, x + 100 * m, y + 5000), ring(x - 300 * m, y - 200, x - 200 * m, y + 200)),
			all = raster(2, 10.3, ring(x - 50000, y - 50000, x + 50000, y + 50000));
		double lonM = 180 / (Math.PI * RacewayFit.EARTH_RADIUS) * m;
		// (the first point, 150 m west of it, in the hole, 200 m east, 1500 m east: another piece)
		double[] lat = new double[5], lon = { -97.6411, -97.6411 - 150 * lonM, -97.6411 - 250 * lonM, -97.6411 + 200 * lonM, -97.6411 + 1500 * lonM };
		Arrays.fill(lat, 30.1328);
		String known = "1 1 10 10 10";

		// the catalog not answering
		catalog = null;
		String none = fine(lat, lon);
		int got = pieces.get();
		check(none.equals("1 1 1 1 1"), "a catalog that doesn't answer: 1 m, as the source says", none);

		// another session: the pieces kept without saying how fine they are: asked, not downloaded again
		catalog = "{\"features\":[" + lidar + "," + all + "]}";
		nextSession();
		String asked = fine(lat, lon);
		check(asked.equals(known) && pieces.get() == got, "the finest raster each place is in the outline of: 1 m with the lidar, 10 m in its hole and past its end", asked
			+ ", " + (pieces.get() - got) + " pieces downloaded again");
		int before = catalogs.get();
		nextSession();
		String kept = fine(lat, lon);
		check(kept.equals(known) && catalogs.get() == before && pieces.get() == got, "another session: from what's kept", kept + ", " + (catalogs.get() - before) + " asks");

		// which survey each is from: the lidar's, the newer one on top where two are as fine, a model put together from many past them
		delete(folder);
		nextSession();
		String had = catalog;
		catalog = "{\"features\":[" + raster(1, 1.16, 90149, "TX_Old_2011", "20110103", "\"20110103\"", ring(x - 5000, y - 5000, x + 100 * m, y + 5000)) + ","
			+ raster(3, 1.16, 19946, "TX_New_2019", "20190104", "\"20190221\"", ring(x - 200 * m, y - 200, x + 100 * m, y + 200)) + ","
			+ raster(2, 10.3, 200000, "n31w098", "19540101", "\"20231220\"", ring(x - 50000, y - 50000, x + 50000, y + 50000)) + "]}";
		String[] said3 = ElevationSource.USGS.sample(lat, lon, null).surveys;
		nextSession();
		before = catalogs.get();
		String[] kept3 = ElevationSource.USGS.sample(lat, lon, null).surveys;
		String many = "n31w098: put together from surveys of 1954 to 2023";
		check(Arrays.equals(said3, new String[] { "TX_New_2019: surveyed 2019-01-04 to 2019-02-21", "TX_New_2019: surveyed 2019-01-04 to 2019-02-21", "TX_Old_2011: surveyed 2011-01-03", many, many })
			&& Arrays.equals(said3, kept3) && catalogs.get() == before, "which survey each height is from and when it was, and the same from what's kept", Arrays.toString(said3));
		ElevationSource.Area area = ElevationSource.USGS.area(lat[0] - 1e-4, lon[1], lat[0] + 1e-4, lon[4], 1, null);
		boolean same = true;
		for (int i = 0; i < lat.length; i++)
			same &= said3[i].equals(area.survey(lat[i], lon[i]));
		check(same, "an area says the same surveys", "");
		delete(folder);
		nextSession();
		catalog = had;
		fine(lat, lon);

		double coarsest = ElevationSource.USGS.sample(new double[] { lat[0], lat[3] }, new double[] { lon[0], lon[3] }, null).coarsest();
		double lidarOnly = ElevationSource.USGS.sample(new double[] { lat[0], lat[1] }, new double[] { lon[0], lon[1] }, null).coarsest();
		check(RacewayImport.banking(coarsest) == RacewayImport.Banking.LEVEL && RacewayImport.banking(lidarOnly) == RacewayImport.Banking.BANK,
			"10 m data isn't used for banking, the lidar's is", "a lap reaching past the lidar " + RacewayImport.banking(coarsest) + ", one on it " + RacewayImport.banking(lidarOnly));

		ElevationSource finer = new ElevationSource("finer, 3 m", "finer", 3, 2)
		{
			public boolean covers(double la, double lo)
			{
				return true;
			}

			public double[] heights(double[] la, double[] lo, EdgeHeights.Progress progress)
			{
				double[] h = new double[la.length];
				Arrays.fill(h, 140);
				return h;
			}
		};
		String mixed = fine(lat, lon, finer);
		check(mixed.equals("1 1 3* 3* 3*"), "a finer source is asked where USGS has only 10 m", mixed + " (* the finer one's)");

		// not all of the catalog's rasters sent, in a home with nothing kept
		delete(folder);
		nextSession();
		catalog = "{\"exceededTransferLimit\":true,\"features\":[" + all + "]}";
		String part = fine(lat, lon);
		before = catalogs.get();
		catalog = "{\"features\":[" + all + "," + lidar + "]}";
		nextSession();
		String then = fine(lat, lon);
		check(part.equals("1 1 1 1 1") && then.equals(known), "a catalog that doesn't send them all: not known, and asked again next time", part + ", then " + then);

		// one that sends no outlines
		delete(folder);
		nextSession();
		catalog = "{\"features\":[{\"attributes\":{\"OBJECTID\":1,\"pubdate\":1,\"LowPS\":1}},{\"attributes\":{\"OBJECTID\":2,\"pubdate\":1,\"LowPS\":10}}]}";
		String bare = fine(lat, lon);
		check(bare.equals("1 1 1 1 1"), "rasters without outlines: taken as all over", bare);

		// a point at a time, the image service down
		delete(folder);
		nextSession();
		up = false;
		String points = fine(new double[] { lat[0], lat[1], lat[2] }, new double[] { lon[0], lon[1], lon[2] });
		check(points.equals("1 10 1"), "a point at a time: as the service says of each, 1 m when it doesn't", points);

		// pixel sizes in Web Mercator's meters: 1 m lidar in Hawaii, Maine and the north of Alaska; 1/9, 1/3 and 1 arc second; Alaska's 5 m
		double[] pixels = { 1.06, 1.42, 3.05, 3.44, 10.31, 30.92, 5 / Math.cos(Math.toRadians(20)), Double.NaN, 0 };
		StringBuilder said = new StringBuilder();
		for (double p : pixels)
			said.append(said.length() == 0 ? "" : " ").append(String.format(Locale.US, "%.0f", EdgeHeights.usgsResolution(p)));
		check(said.toString().equals("1 1 1 3 10 30 5 0 0"), "a pixel size taken as the 3DEP product it is", said.toString());

		server.stop(0);
		delete(home);
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** Forgets what USGS's source read this session: what it has next is what's kept. */
	private static void nextSession() throws Exception
	{
		for (String name : new String[] { "pieces", "fineness", "surveys" })
		{
			java.lang.reflect.Field f = ElevationSource.USGS.getClass().getDeclaredField(name);
			f.setAccessible(true);
			((Map<?, ?>) f.get(ElevationSource.USGS)).clear();
		}
	}

	private static void delete(File f)
	{
		File[] in = f.listFiles();
		if (in != null)
			for (File g : in)
				delete(g);
		f.delete();
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
