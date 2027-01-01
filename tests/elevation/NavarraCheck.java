package utils.geo;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.DeflaterOutputStream;

import com.sun.net.httpserver.HttpServer;

/**
 * Checks Navarra's terrain model of 2024 (ElevationSource.NAVARRA) offline, against a
 * made-up copy of IDENA's coverage service on this computer that answers as the real
 * one does: its own cells wherever the box asked for starts, a big-endian GeoTIFF in
 * tiles, deflated, placed by a transformation matrix, 3.4e38 where there's no data, and
 * an error (404) off its grid. The ground is a plane, with none west of a border:
 * <ul>
 * <li>it covers the Circuito de Navarra and is the best source there (before
 * PNOA-LiDAR, older), not outside Navarra, and is found by its id;</li>
 * <li>the heights are the plane's, with no step where the squares it's asked for in
 * meet; none past the border, where the other sources' are used and said so;</li>
 * <li>asked again nothing is downloaded, and a square kept cut short is downloaded
 * again;</li>
 * <li>an elevation map's area has the same heights, and PNOA-LiDAR's past the border;
 * none there, and said so, when PNOA-LiDAR doesn't answer.</li>
 * </ul>
 * Usage: NavarraCheck (no arguments)
 */
public class NavarraCheck
{
	private static int							failed;
	private static final Projections.Projection	UTM		= Projections.utm(30, false);
	/** the model's grid, as the service describes it */
	private static final double					LEFT	= 539160.375, TOP = 4796999.625;
	private static final int					ACROSS	= 73707, DOWN = 78500;
	/** no data west of this, UTM m */
	private static final double					BORDER	= 588000;
	private static final AtomicInteger			asked	= new AtomicInteger();
	private static volatile String				wrong	= "";

	/** the made-up ground, by a place's UTM coordinates (KeptBridgesCheck puts its own here) */
	static java.util.function.DoubleBinaryOperator	ground	= NavarraCheck::plane;

	private static double plane(double x, double y)
	{
		return 400 + 0.05 * (x - 568000) + 0.03 * (y - 4712000);
	}

	/** @return the service's answer for a box, or null off its grid */
	static byte[] coverage(String query) throws IOException
	{
		Matcher m = Pattern.compile("subset=E\\(([\\d.]+),([\\d.]+)\\)&subset=N\\(([\\d.]+),([\\d.]+)\\)").matcher(query);
		if (!m.find() || !query.contains("coverageId=IDENA.WCS__ELEVAC_Ras_MDT_2M&") || !query.contains("request=GetCoverage"))
		{
			wrong = query;
			return null;
		}
		int c0 = (int) Math.max(0, Math.round((Double.parseDouble(m.group(1)) - LEFT) / 2)), c1 = (int) Math.min(ACROSS, Math.round((Double.parseDouble(m.group(2)) - LEFT) / 2));
		int r0 = (int) Math.max(0, Math.round((TOP - Double.parseDouble(m.group(4))) / 2)), r1 = (int) Math.min(DOWN, Math.round((TOP - Double.parseDouble(m.group(3))) / 2));
		if (c1 <= c0 || r1 <= r0)
			return null;
		return tiff(LEFT + 2 * c0, TOP - 2 * r0, c1 - c0, r1 - r0);
	}

	private static byte[] tiff(double left, double top, int width, int height) throws IOException
	{
		int side = 256, across = (width + side - 1) / side, down = (height + side - 1) / side;
		List<byte[]> tiles = new ArrayList<byte[]>();
		for (int t = 0; t < across * down; t++)
		{
			ByteArrayOutputStream b = new ByteArrayOutputStream();
			DataOutputStream d = new DataOutputStream(new DeflaterOutputStream(b));
			for (int r = 0; r < side; r++)
				for (int c = 0; c < side; c++)
				{
					double x = left + 2 * (t % across * side + c + 0.5), y = top - 2 * (t / across * side + r + 0.5);
					d.writeFloat(x < BORDER && y < 4690000 ? Float.MAX_VALUE : (float) ground.applyAsDouble(x, y));
				}
			d.close();
			tiles.add(b.toByteArray());
		}
		int n = tiles.size();
		byte[] none = "3.4028234663852886E38\0".getBytes(StandardCharsets.US_ASCII);
		double[] transform = { 2, 0, 0, left, 0, -2, 0, top, 0, 0, 0, 0, 0, 0, 0, 1 };
		int[] keys = { 1, 1, 0, 3, 1024, 0, 1, 1, 1025, 0, 1, 1, 3072, 0, 1, 25830 };
		int entries = 14, at = 8 + 2 + 12 * entries + 4;
		int offsetsAt = at, countsAt = offsetsAt + 4 * n, transformAt = countsAt + 4 * n, keysAt = transformAt + 128, noneAt = keysAt + 32, data = noneAt + none.length;
		ByteArrayOutputStream b = new ByteArrayOutputStream();
		DataOutputStream d = new DataOutputStream(b);
		d.writeBytes("MM");
		d.writeShort(42);
		d.writeInt(8);
		d.writeShort(entries);
		int[][] tags = { { 256, 4, 1, width }, { 257, 4, 1, height }, { 258, 3, 1, 32 }, { 259, 3, 1, 32946 }, { 262, 3, 1, 1 }, { 277, 3, 1, 1 }, { 322, 4, 1, side },
			{ 323, 4, 1, side }, { 324, 4, n, offsetsAt }, { 325, 4, n, countsAt }, { 339, 3, 1, 3 }, { 34264, 12, 16, transformAt }, { 34735, 3, 16, keysAt },
			{ 42113, 2, none.length, noneAt } };
		for (int[] t : tags)
		{
			d.writeShort(t[0]);
			d.writeShort(t[1]);
			d.writeInt(t[2]);
			if (n == 1 && (t[0] == 324 || t[0] == 325))
				d.writeInt(t[0] == 324 ? data : tiles.get(0).length);
			else if (t[1] == 3 && t[2] == 1)
			{
				d.writeShort(t[3]);
				d.writeShort(0);
			}
			else
				d.writeInt(t[3]);
		}
		d.writeInt(0);
		int o = data;
		for (byte[] t : tiles)
		{
			d.writeInt(o);
			o += t.length;
		}
		for (byte[] t : tiles)
			d.writeInt(t.length);
		for (double v : transform)
			d.writeDouble(v);
		for (int k : keys)
			d.writeShort(k);
		d.write(none);
		for (byte[] t : tiles)
			d.write(t);
		return b.toByteArray();
	}

	/** @return a place's latitude and longitude (the projection turned round, a few steps) */
	static double[] latLon(double x, double y)
	{
		double lat = 42.5, lon = -2;
		for (int k = 0; k < 12; k++)
		{
			double[] p = UTM.project(lat, lon), e = UTM.project(lat, lon + 1e-4), n = UTM.project(lat + 1e-4, lon);
			double a = (e[0] - p[0]) / 1e-4, b = (n[0] - p[0]) / 1e-4, c = (e[1] - p[1]) / 1e-4, d = (n[1] - p[1]) / 1e-4;
			double ex = x - p[0], ey = y - p[1], det = a * d - b * c;
			lon += (d * ex - b * ey) / det;
			lat += (a * ey - c * ex) / det;
		}
		return new double[] { lat, lon };
	}

	/** @return places' latitudes, then their longitudes */
	private static double[][] latLons(double[][] at)
	{
		double[][] ll = new double[2][at.length];
		for (int k = 0; k < at.length; k++)
		{
			double[] p = latLon(at[k][0], at[k][1]);
			ll[0][k] = p[0];
			ll[1][k] = p[1];
		}
		return ll;
	}

	/** @return how far heights are off the plane at worst, NaN when there's none somewhere */
	private static double off(double[][] at, double[] z)
	{
		double worst = 0;
		for (int k = 0; k < z.length; k++)
			if (!(Math.abs(z[k] - plane(at[k][0], at[k][1])) <= worst))
				worst = Math.abs(z[k] - plane(at[k][0], at[k][1]));
		return worst;
	}

	/** another source, with one height everywhere */
	private static ElevationSource flat(String name, final double height, double resolution)
	{
		return new ElevationSource(name, name + "'s credit", resolution, 2)
		{
			@Override
			public boolean covers(double lat, double lon)
			{
				return true;
			}

			@Override
			public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress)
			{
				double[] z = new double[lat.length];
				Arrays.fill(z, height);
				return z;
			}
		};
	}

	public static void main(String[] args) throws Exception
	{
		File home = java.nio.file.Files.createTempDirectory("navarra-check").toFile();
		System.setProperty("user.home", home.getPath());
		// PNOA-LiDAR's collection: a tile over the border, and the other surveys with none near
		final Map<String, byte[]> cloud = new java.util.HashMap<String, byte[]>();
		for (String survey : new String[] { "Lidar_2015-2021_epsg25830", "Lidar_2015-2021_epsg25831", "Lidar_2015-2021_epsg25829", "Lidar_2015-2021_epsg4083",
			"Lidar_2008-2015_epsg25830", "Lidar_2008-2015_epsg25831", "Lidar_2008-2015_epsg25829", "Lidar_2008-2015_epsg4083" })
		{
			boolean here = survey.equals("Lidar_2015-2021_epsg25830");
			byte[][] index = SpainLidarCheck.index(new double[][] { here ? new double[] { 587000, 4681000 } : new double[] { 0, 0 } }, new String[] { "a.copc.laz" });
			cloud.put("/" + survey + "/shp/files_bbox_" + survey + ".shp", index[0]);
			cloud.put("/" + survey + "/shp/files_bbox_" + survey + ".dbf", index[1]);
			if (here)
				cloud.put("/" + survey + "/copc/a.copc.laz", SpainLidarCheck.copc(587000, 4681000, false));
		}
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/wcs", x -> {
			asked.incrementAndGet();
			byte[] body = coverage(x.getRequestURI().getQuery());
			int code = body == null ? 404 : 200;
			if (body == null)
				body = "<ows:ExceptionText>Empty intersection after subsetting</ows:ExceptionText>".getBytes(StandardCharsets.US_ASCII);
			x.sendResponseHeaders(code, body.length);
			x.getResponseBody().write(body);
			x.close();
		});
		server.createContext("/cnig", x -> {
			byte[] file = cloud.get(x.getRequestURI().getPath().substring("/cnig".length()));
			String range = x.getRequestHeaders().getFirst("Range");
			if (file == null)
				x.sendResponseHeaders(404, -1);
			else
			{
				int first = 0, last = file.length - 1;
				if (range != null)
				{
					String[] r = range.substring("bytes=".length()).split("-");
					first = Integer.parseInt(r[0]);
					last = Math.min(last, Integer.parseInt(r[1]));
					x.getResponseHeaders().add("Content-Range", "bytes " + first + "-" + last + "/" + file.length);
				}
				x.sendResponseHeaders(range == null ? 200 : 206, last - first + 1);
				x.getResponseBody().write(file, first, last - first + 1);
			}
			x.close();
		});
		server.createContext("/down", x -> {
			x.sendResponseHeaders(400, -1);
			x.close();
		});
		server.start();
		String base = "http://127.0.0.1:" + server.getAddress().getPort();
		ElevationSource.navarraWcs = base + "/wcs";
		ElevationSource.pnoaLidar = base + "/cnig";
		ElevationSource source = ElevationSource.NAVARRA;
		try
		{
			// Pamplona, Tudela; Logrono, Vitoria, Zaragoza, San Sebastian, Jaca, Biarritz
			double[][] in = { { 42.5591, -2.1680 }, { 42.817, -1.643 }, { 42.062, -1.606 } };
			double[][] out = { { 42.466, -2.450 }, { 42.846, -2.672 }, { 41.650, -0.889 }, { 43.318, -1.981 }, { 42.570, -0.549 }, { 43.480, -1.556 } };
			String not = "";
			for (double[] p : in)
				if (!source.covers(p[0], p[1]) || ElevationSource.best(p[0], p[1]) != source)
					not += " not " + p[0] + ", " + p[1];
			for (double[] p : out)
				if (source.covers(p[0], p[1]))
					not += " " + p[0] + ", " + p[1];
			check(not.isEmpty() && ElevationSource.find("navarra-mdt") == source && ElevationSource.best(42.466, -2.450) == ElevationSource.SPAIN_LIDAR,
				"covers the Circuito de Navarra, Pamplona and Tudela, the best source there, not the places round Navarra (PNOA-LiDAR's); found by its id", not);

			// across where four squares meet, 41 places along each of three lines (one from corner to corner: three of the squares)
			double x0 = LEFT + 29 * 1000, y0 = TOP - 84 * 1000;
			double[][] at = new double[123][];
			for (int k = 0; k < 41; k++)
			{
				double t = (k - 20) * 0.2 + 0.01;
				at[k] = new double[] { x0 + t, y0 + 30 };
				at[41 + k] = new double[] { x0 - 30, y0 + t };
				at[82 + k] = new double[] { x0 + t, y0 + t };
			}
			double[][] ll = latLons(at);
			double[] z = source.heights(ll[0], ll[1], null);
			check(off(at, z) < 0.002 && asked.get() == 3 && wrong.isEmpty(), "the heights are the ground's, no step where its squares meet",
				String.format(Locale.US, "%.4f m off at worst, %d squares%s", off(at, z), asked.get(), wrong));
			asked.set(0);
			double[] again = source.heights(ll[0], ll[1], null);
			check(Arrays.equals(z, again) && asked.get() == 0, "asked again: nothing downloaded", asked + " requests");
			Map<File, byte[]> were = SpainLidarCheck.cut(new File(new File(home, ".trackeditor"), "navarra"), 0.5);
			again = source.heights(ll[0], ll[1], null);
			check(Arrays.equals(z, again) && asked.get() == 3 && were.size() == 3 && SpainLidarCheck.changed(were) == 0, "squares kept cut short: downloaded again, the same heights",
				were.size() + " files, " + asked + " requests");

			// either side of the border, and a model as fine elsewhere
			at = new double[][] { { BORDER + 50, 4682300.5 }, { BORDER - 50, 4682300.5 } };
			ll = latLons(at);
			z = source.heights(ll[0], ll[1], null);
			check(Math.abs(z[0] - plane(at[0][0], at[0][1])) < 0.002 && Double.isNaN(z[1]), "none past the border", z[0] + ", " + z[1]);
			ElevationSource old = flat("old", 77, 2), coarse = flat("coarse", 55, 5);
			ElevationSource.Sampled s = source.finest(ll[0], ll[1], null, Arrays.asList(source, old, coarse));
			check(s.surveys[0].equals("Navarra MDT 2024, 2 m (Navarra, Spain): surveyed July to September 2024 (earlier where that has none)") && s.surveys[1].equals("old: date not known"),
				"each height says when its survey was, as far as its source does", s.surveys[0] + "; " + s.surveys[1]);
			check(s.heights[0] == z[0] && s.heights[1] == 77 && s.credit().contains("Gobierno de Navarra") && s.credit().contains("old's credit") && !s.credit().contains("coarse"),
				"another source's heights past the border only, and credited", s.heights[0] + ", " + s.heights[1] + ": " + s.credit());

			// an elevation map's area over the border
			double[] sw = latLon(587700, 4682100), ne = latLon(588300, 4682500);
			List<String> problems = new ArrayList<String>();
			ElevationSource.Area area = ElevationSource.noting(problems, () -> source.area(sw[0], sw[1], ne[0], ne[1], 2, null));
			double h0 = area.at(ll[0][0], ll[1][0]), h1 = area.at(ll[0][1], ll[1][1]), pnoa = SpainLidarCheck.plane(at[1][0], at[1][1], false);
			check(source.sendsAreas() && Math.abs(h0 - z[0]) < 1e-6 && Math.abs(h1 - pnoa) < 0.2 && problems.isEmpty(),
				"an elevation map's area has the same heights, and PNOA-LiDAR's past the border", String.format(Locale.US, "%.3f; %.3f m, PNOA-LiDAR's %.3f %s", h0, h1, pnoa, problems));
			// (with nothing kept of it)
			System.setProperty("user.home", new File(home, "other").getPath());
			ElevationSource.pnoaLidar = base + "/down";
			area = ElevationSource.noting(problems, () -> source.area(sw[0], sw[1], ne[0], ne[1], 2, null));
			check(Math.abs(area.at(ll[0][0], ll[1][0]) - z[0]) < 1e-6 && Double.isNaN(area.at(ll[0][1], ll[1][1])) && problems.size() == 1,
				"PNOA-LiDAR not answering: Navarra's heights stay, none past the border, and said so", problems.toString());
			double[] sw1 = latLon(568200, 4712000), ne1 = latLon(569500, 4713200);
			problems.clear();
			area = ElevationSource.noting(problems, () -> source.area(sw1[0], sw1[1], ne1[0], ne1[1], 2, null));
			double worst = 0;
			for (int k = 0; k < 400; k++)
			{
				double x = 568210 + 63 * (k % 20), y = 4712010 + 58 * (k / 20);
				double[] p = latLon(x, y);
				double off = Math.abs(area.at(p[0], p[1]) - plane(x, y));
				if (!(off <= worst))
					worst = off;
			}
			check(worst < 0.002 && problems.isEmpty(), "all inside Navarra: PNOA-LiDAR isn't asked", String.format(Locale.US, "%.4f m off at worst %s", worst, problems));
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
