package utils.geo;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;

/**
 * Checks the heights where two pieces of a terrain model meet, for the sources that
 * download it in pieces (TINITALY, Australia's, Norway's, Flanders', Emilia-Romagna's),
 * offline, against made-up coverage services on this computer whose ground is a plane
 * (a slope of 5% east and 3% north): the heights across a piece's edge and round its
 * corner are the plane's, with no step. And a piece kept from before pieces had a
 * pixel more all round is used while the service is down, and replaced once it's up.
 * With a home folder of its own for what's kept.
 *
 * Usage: PieceEdgeCheck (no arguments)
 */
public class PieceEdgeCheck
{
	private static int					failed;
	private static volatile boolean		up		= true;
	private static final AtomicInteger	asked	= new AtomicInteger();
	/** meters a degree of latitude */
	private static final double			KY		= RacewayFit.EARTH_RADIUS * Math.PI / 180;

	/** a place in a model's own map units */
	private interface Grid
	{
		double[] of(double lat, double lon);
	}

	/** the plane: 100 m at a place in map units, rising so much a unit east and north */
	private static double	atX, atY, east, north;

	private static double plane(double x, double y)
	{
		return 100 + (x - atX) * east + (y - atY) * north;
	}

	/** @return a GeoTIFF of a box, each pixel the plane's at its middle */
	private static byte[] tiff(double x0, double y0, double x1, double y1, int width, int height)
	{
		byte[] b = EmiliaRomagnaCheck.tiff(x0, y0, x1, y1, width, height);
		ByteBuffer q = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
		q.position(b.length - 4 * width * height);
		double dx = (x1 - x0) / width, dy = (y1 - y0) / height;
		for (int r = 0; r < height; r++)
			for (int c = 0; c < width; c++)
				q.putFloat((float) plane(x0 + (c + 0.5) * dx, y1 - (r + 0.5) * dy));
		return b;
	}

	/** @return the two numbers of a WCS 2.0 subset: subset=E(a,b) */
	private static double[] subset(String query, String axis)
	{
		String q = query.toLowerCase(Locale.ROOT), name = "subset=" + axis.toLowerCase(Locale.ROOT) + "(";
		int i = q.indexOf(name) + name.length();
		String[] v = q.substring(i, q.indexOf(")", i)).split(",");
		return new double[] { Double.parseDouble(v[0]), Double.parseDouble(v[1]) };
	}

	private static byte[] coverage(String path, String query)
	{
		if (path.startsWith("/tinitaly"))
		{
			double[] x = subset(query, "E"), y = subset(query, "N");
			return tiff(x[0], y[0], x[1], y[1], (int) Math.round((x[1] - x[0]) / 10), (int) Math.round((y[1] - y[0]) / 10));
		}
		if (path.startsWith("/flanders"))
		{
			// its own pixels, those the box touches: 0.00001 degrees, wherever the box starts
			double p = 1e-5;
			double[] x = subset(query, "x"), y = subset(query, "y");
			long c0 = (long) Math.floor(x[0] / p + 1e-6), c1 = (long) Math.ceil(x[1] / p - 1e-6), r0 = (long) Math.floor(y[0] / p + 1e-6), r1 = (long) Math.ceil(y[1] / p - 1e-6);
			return tiff(c0 * p, r0 * p, c1 * p, r1 * p, (int) (c1 - c0), (int) (r1 - r0));
		}
		String[] box = EmiliaRomagnaCheck.param(query, "BBOX").split(",");
		return tiff(Double.parseDouble(box[0]), Double.parseDouble(box[1]), Double.parseDouble(box[2]), Double.parseDouble(box[3]),
			Integer.parseInt(EmiliaRomagnaCheck.param(query, "WIDTH")), Integer.parseInt(EmiliaRomagnaCheck.param(query, "HEIGHT")));
	}

	/** @return the latitude and longitude of a place in map units, near one */
	private static double[] latLon(Grid grid, double x, double y, double lat, double lon)
	{
		for (int i = 0; i < 40; i++)
		{
			double[] p = grid.of(lat, lon), a = grid.of(lat + 1e-5, lon), o = grid.of(lat, lon + 1e-5);
			double xa = (a[0] - p[0]) / 1e-5, ya = (a[1] - p[1]) / 1e-5, xo = (o[0] - p[0]) / 1e-5, yo = (o[1] - p[1]) / 1e-5;
			double det = xa * yo - xo * ya, ex = x - p[0], ey = y - p[1];
			lat += (ex * yo - xo * ey) / det;
			lon += (xa * ey - ex * ya) / det;
		}
		return new double[] { lat, lon };
	}

	/**
	 * Checks a source across the edges between the pieces nearest a place.
	 *
	 * @param grid its map units; pieceX, pieceY a piece's size in them, from x0, y0
	 * @param pixel its pixels, m; unitX, unitY a map unit's size there, m
	 */
	private static void edges(ElevationSource source, Grid grid, double lat, double lon, double x0, double y0, double pieceX, double pieceY, double pixel,
		double unitX, double unitY)
	{
		double[] p = grid.of(lat, lon);
		// the corner where four pieces meet
		atX = x0 + Math.round((p[0] - x0) / pieceX) * pieceX;
		atY = y0 + Math.round((p[1] - y0) / pieceY) * pieceY;
		east = 0.05 * unitX;
		north = 0.03 * unitY;
		int n = 41;
		double[] la = new double[3 * n], lo = new double[3 * n];
		for (int k = 0; k < n; k++)
		{
			// across the edge between east and west, between north and south (off the corner by 5 pixels), and across the corner
			double t = (k - n / 2) * pixel * 1.5 / (n / 2) + pixel * 1e-3;
			double[][] at = { { t, 5 * pixel }, { -5 * pixel, t }, { t, t } };
			for (int j = 0; j < 3; j++)
			{
				double[] ll = latLon(grid, atX + at[j][0] / unitX, atY + at[j][1] / unitY, lat, lon);
				la[j * n + k] = ll[0];
				lo[j * n + k] = ll[1];
			}
		}
		double worst = 0, step = 0;
		String problem = "";
		asked.set(0);
		try
		{
			double[] z = source.heights(la, lo, null);
			double before = Double.NaN;
			for (int i = 0; i < z.length; i++)
			{
				double[] g = grid.of(la[i], lo[i]);
				double off = z[i] - plane(g[0], g[1]);
				worst = Double.isNaN(off) ? Double.NaN : Math.max(worst, Math.abs(off));
				if (i % n > 0)
					step = Math.max(step, Math.abs(off - before));
				before = off;
			}
		}
		catch (IOException e)
		{
			problem = ", " + e;
		}
		// (a float's rounding, and the addresses' decimals)
		check(problem.isEmpty() && worst < 0.002 && asked.get() == 3, source.name + ": no step where pieces meet",
			String.format(Locale.US, "%.3f m off the ground at worst, a step of %.3f m, %d pieces%s", worst, step, asked.get(), problem));
	}

	public static void main(String[] args) throws Exception
	{
		File home = java.nio.file.Files.createTempDirectory("piece-edge").toFile(), kept = new File(home, ".trackeditor");
		System.setProperty("user.home", home.getPath());
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", x -> {
			asked.incrementAndGet();
			byte[] body = up ? coverage(x.getRequestURI().getPath(), x.getRequestURI().getQuery()) : "down".getBytes(StandardCharsets.US_ASCII);
			x.sendResponseHeaders(up ? 200 : 500, body.length);
			x.getResponseBody().write(body);
			x.close();
		});
		server.start();
		String base = "http://127.0.0.1:" + server.getAddress().getPort();
		ElevationSource.tinitalyWcs = base + "/tinitaly";
		ElevationSource.australiaWcs = base + "/australia";
		ElevationSource.flandersDtm = base + "/flanders";
		ElevationSource.emiliaRomagnaWcs = base + "/emilia/";
		// (Norway's three services' addresses are its own)
		java.lang.reflect.Field f = ElevationSource.NORWAY.getClass().getDeclaredField("services");
		f.setAccessible(true);
		java.util.Arrays.fill((String[]) f.get(ElevationSource.NORWAY), base + "/norway");

		final Projections.Projection utm = Projections.utm(32, false);
		Grid degrees = (lat, lon) -> new double[] { lon, lat }, utm32 = (lat, lon) -> utm.project(lat, lon);
		// Monza, Sydney Motorsport Park, the Valerbanen, Zolder, Misano
		edges(ElevationSource.TINITALY, utm32, 45.62, 9.285, 0, 0, 2000, 2000, 10, 1, 1);
		double dx = 5.5063478185957097e-05, dy = 5.16012325277870332e-05;
		edges(ElevationSource.AUSTRALIA, degrees, -33.80, 150.87, 114.098579728147413 - dx / 2, -9.86610996464120404 + dy / 2, 400 * dx, 400 * dy, 5,
			KY * Math.cos(Math.toRadians(33.8)), KY);
		edges(ElevationSource.NORWAY, utm32, 60.70, 11.89, 0, 0, 400, 400, 1, 1, 1);
		edges(ElevationSource.BELGIUM, degrees, 50.99, 5.258, 0, 0, 0.006, 0.004, 1, KY * Math.cos(Math.toRadians(50.99)), KY);
		edges(ElevationSource.EMILIA_ROMAGNA, degrees, 43.962, 12.684, 0, 0, 0.004, 0.003, 0.5, KY * Math.cos(Math.toRadians(43.962)), KY);

		// a TINITALY piece kept from before (none more all round it, 77 m): used while the service is down, then replaced
		File folder = new File(kept, "tinitaly"), old = new File(folder, "260-2475.tif");
		east = north = 0;
		byte[] before = tiff(520000, 4950000, 522000, 4952000, 200, 200);
		ByteBuffer q = ByteBuffer.wrap(before).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = before.length - 4 * 200 * 200; i < before.length; i += 4)
			q.putFloat(i, 77);
		delete(folder);
		folder.mkdirs();
		java.nio.file.Files.write(old.toPath(), before);
		double[] ll = latLon(utm32, 521000, 4951000, 44.7, 9.27);
		up = false;
		String down = one(ll);
		boolean stays = old.isFile();
		up = true;
		String again = one(ll);
		check(down.equals("77.0") && stays && again.equals("100.0") && !old.isFile() && folder.list().length == 1,
			"a piece kept from before: used while the service is down, then replaced", down + ", then " + again + "; kept " + String.join(", ", folder.list()));

		server.stop(0);
		delete(home);
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	private static String one(double[] ll)
	{
		try
		{
			return "" + ElevationSource.TINITALY.heights(new double[] { ll[0] }, new double[] { ll[1] }, null)[0];
		}
		catch (IOException e)
		{
			return e.toString();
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
