package utils.geo;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Checks what becomes of heights when one of the services they're from fails, offline,
 * against made-up services on this computer and with a home folder of its own for
 * what's kept:
 * <ul>
 * <li>the source that fills in holes: the heights there are come, the holes stay, and
 * it's noted (Sampled.problems); a cancel still stops it;</li>
 * <li>USGS's newer survey: the piece kept from before it stays and is used, and it's
 * asked for again next time;</li>
 * <li>MASE's map service sending a page instead of a height: asked again, and what isn't
 * plainly a height or none isn't kept;</li>
 * <li>a finer source failing halfway: none of it used, and noted; the center line's data
 * coarser than the edges': the edges' own heights kept;</li>
 * <li>a square of a survey that can't be downloaded: noted.</li>
 * </ul>
 * Usage: DoneWithoutCheck (no arguments)
 */
public class DoneWithoutCheck
{
	private static int							failed;
	private static final Projections.Projection	UTM	= Projections.utm(32, false);

	/** a height at a place in a map's units (NaN for none) */
	private interface Ground
	{
		double at(double x, double y);
	}

	/** answers a request: its code, then its body */
	private interface Handler
	{
		Object[] answer(HttpExchange x) throws IOException;
	}

	private static String serve(Handler h) throws IOException
	{
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", x -> {
			Object[] a = h.answer(x);
			byte[] body = (byte[]) a[1];
			x.sendResponseHeaders((Integer) a[0], body.length == 0 ? -1 : body.length);
			if (body.length > 0)
				x.getResponseBody().write(body);
			x.close();
		});
		server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(6));
		server.start();
		return "http://127.0.0.1:" + server.getAddress().getPort();
	}

	private static Object[] text(int code, String text)
	{
		return new Object[] { code, text.getBytes(StandardCharsets.UTF_8) };
	}

	/** @return a GeoTIFF of a box, each pixel the ground's at its middle */
	private static byte[] tiff(double west, double south, double east, double north, int width, int height, Ground ground)
	{
		byte[] b = EmiliaRomagnaCheck.tiff(west, south, east, north, width, height);
		ByteBuffer q = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
		q.position(b.length - 4 * width * height);
		double dx = (east - west) / width, dy = (north - south) / height;
		for (int r = 0; r < height; r++)
			for (int c = 0; c < width; c++)
				q.putFloat((float) ground.at(west + (c + 0.5) * dx, north - (r + 0.5) * dy));
		return b;
	}

	/** @return TINITALY's answer: the ground over the square asked for (subset=E(a,b), subset=N(a,b)) */
	private static Object[] tinitaly(HttpExchange x, Ground ground)
	{
		String q = x.getRequestURI().getQuery();
		double[] e = subset(q, "E"), n = subset(q, "N");
		return new Object[] { 200, tiff(e[0], n[0], e[1], n[1], (int) ((e[1] - e[0]) / 10), (int) ((n[1] - n[0]) / 10), ground) };
	}

	private static double[] subset(String q, String axis)
	{
		int i = q.indexOf("subset=" + axis + "(") + 9;
		String[] v = q.substring(i, q.indexOf(")", i)).split(",");
		return new double[] { Double.parseDouble(v[0]), Double.parseDouble(v[1]) };
	}

	/** @return the latitude and longitude of a place on UTM 32N */
	private static double[] latLon(double e, double n)
	{
		double lat = n / 111000, lon = 9;
		for (int i = 0; i < 50; i++)
		{
			double[] p = UTM.project(lat, lon);
			lat += (n - p[1]) / 111000;
			lon += (e - p[0]) / 80000;
		}
		return new double[] { lat, lon };
	}

	/** gets something, what went wrong instead when it doesn't come */
	private static String of(ElevationSource.Getting<String> get)
	{
		try
		{
			return get.get();
		}
		catch (IOException | RuntimeException e)
		{
			return "failed: " + e;
		}
	}

	/** @return a made-up source: its heights and how fine they are at each point, anywhere on earth */
	private static ElevationSource source(String name, double resolution, ElevationSource.Getting<Double> height)
	{
		return new ElevationSource(name, name, resolution, 2)
		{
			public boolean covers(double lat, double lon)
			{
				return true;
			}

			public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
			{
				double[] z = new double[lat.length];
				for (int i = 0; i < z.length; i++)
					z[i] = height.get();
				return z;
			}
		};
	}

	public static void main(String[] args) throws Exception
	{
		File home = java.nio.file.Files.createTempDirectory("donewithout").toFile(), kept = new File(home, ".trackeditor");
		System.setProperty("user.home", home.getPath());
		String down = serve(x -> text(500, "down"));
		ElevationSource.openTopoData = ElevationSource.openMeteo = ElevationSource.gem15 = down;
		ElevationSource.emiliaRomagnaWcs = down + "/";

		// --- a source's holes, and what fills them in down
		ElevationSource.tinitalyWcs = serve(x -> tinitaly(x, (e, n) -> e > 620100 && e < 620160 ? Double.NaN : 250)) + "/wcs";
		double[] lat = new double[30], lon = new double[30];
		for (int i = 0; i < lat.length; i++)
		{
			double[] ll = latLon(620020 + 20 * i, 4950500);
			lat[i] = ll[0];
			lon[i] = ll[1];
		}
		String[] problems = { "" };
		String holes = of(() -> {
			ElevationSource.Sampled s = ElevationSource.TINITALY.finest(lat, lon, null, Arrays.asList(ElevationSource.TINITALY));
			int has = 0, none = 0;
			for (double z : s.heights)
				if (Double.isNaN(z))
					none++;
				else if (z == 250)
					has++;
			problems[0] = String.join(" | ", s.problems);
			return has + " heights, " + none + " holes";
		});
		check(holes.equals("27 heights, 3 holes") && problems[0].startsWith("EU-DEM, 25 m (Europe) failed (HTTP 500"),
			"holes in a source, and the one that fills them in not answering: the heights there are come, and it's noted", holes + "; " + problems[0]);

		// (made-up sources: the next one asked; nothing at all is a failure; a cancel stops it)
		ElevationSource broken = source("broken", 10, () -> {
			throw new IOException("no answer");
		}), works = source("works", 20, () -> 7.0), stopped = source("stopped", 10, () -> {
			throw new Web.Cancelled();
		});
		double[] one = { 1 };
		String next = of(() -> {
			double[] z = { 5, Double.NaN };
			ElevationSource.fillIn(z, new double[] { 1, 1 }, new double[] { 1, 1 }, null, broken, works);
			return Arrays.toString(z);
		}), nothing = of(() -> {
			ElevationSource.fillIn(new double[] { Double.NaN }, one, one, null, broken);
			return "no heights and no failure";
		}), cancelled = of(() -> {
			try
			{
				ElevationSource.fillIn(new double[] { 5, Double.NaN }, new double[] { 1, 1 }, new double[] { 1, 1 }, null, stopped, works);
				return "went on";
			}
			catch (IOException e)
			{
				return Web.isCancelled(e) ? "stopped" : e.toString();
			}
		});
		check(next.equals("[5.0, 7.0]") && nothing.contains("no answer") && cancelled.equals("stopped"),
			"the next source that fills in asked; none at all is still a failure; a cancel stops it", next + "; " + nothing + "; " + cancelled);

		// --- IGN stopped while it's waited for: a cancel, not a failure
		ElevationSource.ignAltimetry = serve(x -> {
			try
			{
				Thread.sleep(6000);
			}
			catch (InterruptedException e)
			{
				// answered now
			}
			return text(200, "{}");
		});
		String[] ign = { "" };
		Thread waiting = new Thread(() -> ign[0] = of(() -> {
			try
			{
				ElevationSource.IGN.heights(new double[] { 47.95 }, new double[] { 0.21 }, null);
				return "heights";
			}
			catch (IOException e)
			{
				return Web.isCancelled(e) ? "stopped" : e.toString();
			}
		}));
		waiting.start();
		Thread.sleep(1000);
		waiting.interrupt();
		waiting.join();
		check(ign[0].equals("stopped"), "IGN stopped while it's waited for: known as a cancel", ign[0]);

		// --- USGS: a newer survey in its catalog, the pieces down
		boolean[] newer = { false }, up = { true };
		ElevationSource.usgsExport = serve(x -> {
			if (!up[0])
				return text(500, "down");
			String q = x.getRequestURI().getQuery();
			String[] v = q.substring(q.indexOf("bbox=") + 5).split("&")[0].split(",");
			return new Object[] { 200, tiff(Double.parseDouble(v[0]), Double.parseDouble(v[1]), Double.parseDouble(v[2]), Double.parseDouble(v[3]), 1002, 1002,
				(e, n) -> newer[0] ? 160 : 150) };
		});
		ElevationSource.usgsCatalog = serve(x -> text(200, "{\"features\":[{\"attributes\":{\"OBJECTID\":" + (newer[0] ? "2,\"pubdate\":2000" : "1,\"pubdate\":1000")
			+ ",\"LowPS\":1}}]}"));
		EdgeHeights.service = EdgeHeights.pointService = down;
		double[] cotaLat = { 30.1330 }, cotaLon = { -97.6400 };
		double first = ElevationSource.USGS.heights(cotaLat, cotaLon, null)[0];
		newer[0] = true;
		up[0] = false;
		nextSession(new File(kept, "usgs-3dep"));
		List<String> said = new ArrayList<String>();
		String old = of(() -> "" + ElevationSource.noting(said, () -> ElevationSource.USGS.heights(cotaLat, cotaLon, null))[0]);
		check(first == 150 && old.equals("150.0") && tifs(new File(kept, "usgs-3dep")) == 1 && said.size() == 1 && said.get(0).contains("newer survey"),
			"USGS's newer survey not to be had: the piece kept from before it stays and is used, and it's noted", old + " m, " + tifs(new File(kept, "usgs-3dep")) + " kept; " + said);
		// (due no sooner than its last check says: it wasn't noted as looked at)
		up[0] = true;
		nextSession(null);
		String fresh = of(() -> "" + ElevationSource.USGS.heights(cotaLat, cotaLon, null)[0]);
		check(fresh.equals("160.0") && tifs(new File(kept, "usgs-3dep")) == 1, "next time, when it can be had: the newer one", fresh + " m");

		// --- MASE: a page, then something else, then a height; and none
		ElevationSource.tinitalyWcs = serve(x -> tinitaly(x, (e, n) -> 100)) + "/wcs";
		delete(new File(kept, "tinitaly"));
		String height = "@3 Stretched value;Pixel Value; 27;183.115997;";
		String[] answers = { "<html><body>Server busy</body></html>", height };
		AtomicInteger asked = new AtomicInteger();
		ElevationSource.maseWms = serve(x -> text(200, answers[Math.min(answers.length - 1, asked.getAndIncrement())]));
		double[] ml = { 45.62 }, mo = { 9.285 };
		String busy = of(() -> "" + ElevationSource.MASE_LOMBARDY.heights(ml, mo, null)[0]);
		check(busy.startsWith("183.11") && asked.get() == 2, "MASE sends a busy page once: asked again", busy + ", asked " + asked.get());
		ElevationSource.maseWms = serve(x -> text(200, asked.getAndIncrement() == 0 ? "try later" : height));
		asked.set(0);
		double[] ml2 = { 45.6205 };
		String odd = of(() -> "" + ElevationSource.MASE_LOMBARDY.heights(ml2, mo, null)[0]), again = of(() -> "" + ElevationSource.MASE_LOMBARDY.heights(ml2, mo, null)[0]);
		check(Math.abs(Double.parseDouble(odd) - 100) < 1e-6 && again.startsWith("183.11"), "an answer that's neither a height nor none: another source's height, and not kept as none", odd + ", then " + again);
		ElevationSource.maseWms = serve(x -> {
			asked.incrementAndGet();
			return text(200, "@2 Pixel Value; NoData; @3 Pixel Value; NoData; ");
		});
		asked.set(0);
		double[] ml3 = { 45.6210 };
		String noData = of(() -> ElevationSource.MASE_LOMBARDY.heights(ml3, mo, null)[0] + ", " + ElevationSource.MASE_LOMBARDY.heights(ml3, mo, null)[0]);
		check(noData.equals("100.0, 100.0") && asked.get() == 1, "NoData: none there, kept as that", noData + ", asked " + asked.get());

		// --- the finer source failing halfway through a lap: TINITALY's (100 m) all round, not some of MASE's (103 m)
		int n = 20;
		double[] x = new double[n], y = new double[n], w = new double[n];
		for (int i = 0; i < n; i++)
		{
			x[i] = 16 * Math.cos(2 * Math.PI * i / n);
			y[i] = 16 * Math.sin(2 * Math.PI * i / n);
			w[i] = 5;
		}
		asked.set(0);
		// (the edges' 40 answered, the center line's not)
		ElevationSource.maseWms = serve(q -> asked.incrementAndGet() <= 40 ? text(200, "@3 Stretched value;Pixel Value; 27;103.0;") : text(500, "down"));
		RacewayFit fit = RacewayFit.exact(45.63, 9.285);
		String[] noted = { "" };
		String lap = of(() -> {
			EdgeHeights h = EdgeHeights.edges(x, y, w, w, null, fit, 0.5, 0, ElevationSource.TINITALY, null);
			noted[0] = String.join(" | ", problemsOf(h));
			return String.format(Locale.US, "%.1f m, %.0f m data", h.left[3], h.resolution);
		});
		check(lap.equals("100.0 m, 10 m data") && noted[0].contains("MASE PST LiDAR"), "a finer source failing halfway round a lap: the heights say what they're from, and it's noted",
			lap + "; " + noted[0]);

		// --- the center line's data coarser than the edges' at one place: the edges keep their own heights there
		RacewayFit ocean = RacewayFit.exact(0.5, -150);
		ElevationSource holed = new ElevationSource("holed, 1 m", "holed", 1, 2)
		{
			public boolean covers(double la, double lo)
			{
				return false;
			}

			public double[] heights(double[] la, double[] lo, EdgeHeights.Progress progress) throws IOException
			{
				double[] z = new double[la.length];
				for (int i = 0; i < z.length; i++)
				{
					double ky = RacewayFit.EARTH_RADIUS * Math.PI / 180, r = Math.hypot((la[i] - 0.5) * ky, (lo[i] + 150) * ky * Math.cos(Math.toRadians(0.5)));
					// the middle of the road (16 m from the lap's middle, within 2 m) on the east side: none
					z[i] = Math.abs(r - 16) < 2 && lo[i] > -150 && Math.abs(la[i] - 0.5) * ky < 3 ? Double.NaN : 50;
				}
				fillIn(z, la, lo, null, source("coarse, 25 m", 25, () -> 58.0));
				return z;
			}
		};
		EdgeHeights own = EdgeHeights.edges(x, y, w, w, null, ocean, 0.5, 0, holed, null);
		double worst = 0;
		for (int i = 0; i < n; i++)
			worst = Math.max(worst, Math.max(Math.abs(own.left[i] - 50), Math.abs(own.right[i] - 50)));
		check(worst < 0.01 && own.resolution == 1, "the center line's data coarser than the edges' at one place, 8 m off: the edges' own heights there",
			String.format(Locale.US, "%.2f m off at worst, %.0f m data", worst, own.resolution));

		// --- a square of a survey not to be had (Baden-Wuerttemberg's: 468 5462, in the zip that fails; the next has none)
		ElevationSource.bwOpenGeoData = serve(q -> q.getRequestURI().getPath().contains("_467_") ? text(500, "down") : text(200, "?"));
		File bw = new File(kept, "bw-dgm1");
		bw.mkdirs();
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		try (java.io.OutputStream d = new java.util.zip.DeflaterOutputStream(out, new java.util.zip.Deflater(9, true)))
		{
			for (int r = 398; r < 403; r++)
				for (int c = 298; c < 303; c++)
					d.write(String.format(Locale.US, "%d.50 %d.50 77.00%n", 469000 + c, 5462000 + r).getBytes(StandardCharsets.US_ASCII));
		}
		java.nio.file.Files.write(new File(bw, "dgm1_32_469_5462_1_bw.xyz.deflate").toPath(), out.toByteArray());
		double[] here = latLon(469300.2, 5462400.3), there = latLon(468300.2, 5462400.3);
		List<String> part = new ArrayList<String>();
		String squares = of(() -> {
			double[] z = ElevationSource.noting(part, () -> ElevationSource.BW_DGM1.heights(new double[] { here[0], there[0] }, new double[] { here[1], there[1] }, null));
			return z[0] + ", " + z[1];
		});
		check(squares.equals("77.0, NaN") && part.size() == 1 && part.get(0).startsWith("Part of Baden"), "a square of a survey not to be had: noted", squares + "; " + part);

		delete(home);
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	private static List<String> problemsOf(EdgeHeights h)
	{
		return h.problems;
	}

	/** Forgets USGS's pieces read this session, and (with their folder) makes the kept ones due a check for newer data. */
	private static void nextSession(File folder) throws Exception
	{
		java.lang.reflect.Field f = ElevationSource.USGS.getClass().getDeclaredField("pieces");
		f.setAccessible(true);
		((Map<?, ?>) f.get(ElevationSource.USGS)).clear();
		if (folder != null)
			for (File r : folder.listFiles())
				if (r.getName().endsWith(".json"))
					java.nio.file.Files.write(r.toPath(), new String(java.nio.file.Files.readAllBytes(r.toPath()), StandardCharsets.UTF_8)
						.replaceAll("\"checked\": \\d+", "\"checked\": 1000").getBytes(StandardCharsets.UTF_8));
	}

	/** @return how many pieces are kept */
	private static int tifs(File folder)
	{
		int n = 0;
		for (String s : folder.list())
			if (s.endsWith(".tif"))
				n++;
		return n;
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
