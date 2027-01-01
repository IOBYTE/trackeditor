package utils.geo;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import com.sun.net.httpserver.HttpServer;

/**
 * Checks the heights across a bridge when OpenStreetMap's servers don't answer: the
 * whole import (the import command), offline, of a made-up lap in Navarra that crosses a
 * road in a cutting 6 m deep, its ground from a made-up copy of Navarra's coverage
 * service (NavarraCheck):
 * <ul>
 * <li>the servers answering: the road's straight across the cutting, and the bridges
 * and tunnels are kept in the track's source folder;</li>
 * <li>not answering, in the same folder: the kept ones are used, the same heights, and
 * the report says so and how old they are;</li>
 * <li>not answering, with none kept, or with another circuit's: into the cutting, and
 * the report says why;</li>
 * <li>the report says which survey the heights came from and when it was; so do the
 * barriers' import's (CSR, experimental: the ground's heights along them, and again from
 * what's kept) and the terrain's elevation map's.</li>
 * </ul>
 * Usage: KeptBridgesCheck (no arguments)
 */
public class KeptBridgesCheck
{
	private static int					failed;
	private static final AtomicBoolean	up	= new AtomicBoolean(true);
	/** the lap's middle, UTM m, half its straights' length and its bends' radius */
	private static final double			X	= 568500, Y = 4712500, HALF = 400, R = 120;

	/** the ground: a gentle slope, with a cutting 20 m wide across the south straight */
	private static double ground(double x, double y)
	{
		return 400 + 0.01 * (x - X) - (Math.abs(x - X) < 10 && y < Y ? 6 : 0);
	}

	private static String way(long id, String tags, double[][] xy, boolean closed)
	{
		StringBuilder nodes = new StringBuilder(), geometry = new StringBuilder();
		for (int i = 0; i < xy.length; i++)
		{
			double[] ll = NavarraCheck.latLon(xy[i][0], xy[i][1]);
			nodes.append(i == 0 ? "" : ",").append(id * 1000 + (closed && i == xy.length - 1 ? 0 : i));
			geometry.append(i == 0 ? "" : ",").append(String.format(Locale.US, "{\"lat\":%.7f,\"lon\":%.7f}", ll[0], ll[1]));
		}
		return "{\"type\":\"way\",\"id\":" + id + ",\"nodes\":[" + nodes + "],\"geometry\":[" + geometry + "],\"tags\":{" + tags + "}}";
	}

	private static String answer(String... elements)
	{
		return "{\"version\":0.6,\"osm3s\":{\"timestamp_osm_base\":\"2026-12-01T00:00:00Z\"},\"elements\":[" + String.join(",", elements) + "]}";
	}

	/** @return the lap: two straights and two half circles, clockwise from the south straight's east end */
	private static double[][] lap()
	{
		java.util.List<double[]> p = new java.util.ArrayList<double[]>();
		for (double x = HALF; x >= -HALF; x -= 50)
			p.add(new double[] { X + x, Y - R });
		for (int k = 1; k < 12; k++)
			p.add(new double[] { X - HALF - R * Math.sin(Math.PI * k / 12), Y - R * Math.cos(Math.PI * k / 12) });
		for (double x = -HALF; x <= HALF; x += 50)
			p.add(new double[] { X + x, Y + R });
		for (int k = 1; k < 12; k++)
			p.add(new double[] { X + HALF + R * Math.sin(Math.PI * k / 12), Y + R * Math.cos(Math.PI * k / 12) });
		p.add(p.get(0));
		return p.toArray(new double[0][]);
	}

	/** Runs the import in a folder. @return its track import report */
	private static String run(File folder, String raceways) throws Exception
	{
		return run(folder, raceways, null, "track import");
	}

	/**
	 * Runs the import in a folder.
	 *
	 * @param barriers the barriers to import too, with the elevation map, as experimental CSR; null for neither
	 * @param reportOf which step's report
	 * @return the report
	 */
	private static String run(File folder, String raceways, String barriers, String reportOf) throws Exception
	{
		File source = new File(folder, "source");
		source.mkdirs();
		for (File f : new File[] { new File(folder, "reports") })
			if (f.listFiles() != null)
				for (File r : f.listFiles())
					r.delete();
		for (File f : folder.listFiles())
			if (f.isFile())
				f.delete();
		Files.write(new File(source, "osm_raceways.json").toPath(), raceways.getBytes(StandardCharsets.UTF_8));
		double[] c = NavarraCheck.latLon(X, Y);
		String settings = "[osm track import]\ngame = csr\ncsr experimental = " + (barriers != null ? "yes" : "no") + "\ntrack name = Lap\nproject name = " + folder.getName() + "\nproject category = "
			+ folder.getParentFile().getName() + "\nproject subcategory = none\nproject version = 4\nproject folder = " + folder.getPath()
			+ "\nraceways = source/osm_raceways.json\n" + String.format(Locale.US, "center = %.5f, %.5f\nradius = 2\n", c[0], c[1])
			+ "layout = main circuit\nelevation source = navarra-mdt\nelevation spacing = 2\nbanking = yes\nwidth = 12\nthen barriers = " + (barriers != null ? "yes" : "no")
			+ "\nthen pits = no\nthen background image = no\nthen elevation map = " + (barriers != null ? "yes" : "no") + "\n"
			+ (barriers != null ? "[osm features import]\ngame = csr\ncsr experimental = yes\nbarriers = source/osm_barriers.json\nside heights = yes\nside heights source = navarra-mdt\n" : "");
		if (barriers != null)
			Files.write(new File(source, "osm_barriers.json").toPath(), barriers.getBytes(StandardCharsets.UTF_8));
		File command = new File(folder, "import.txt");
		Files.write(command.toPath(), settings.getBytes(StandardCharsets.UTF_8));
		ByteArrayOutputStream said = new ByteArrayOutputStream();
		PrintStream out = new PrintStream(said, true, "UTF-8");
		int code = utils.OsmTrackImport.run("import", new String[] { command.getPath() }, out, out);
		File[] reports = new File(folder, "reports").listFiles();
		if (reports != null)
			for (File r : reports)
				if (r.getName().contains(reportOf))
					return new String(Files.readAllBytes(r.toPath()), StandardCharsets.UTF_8);
		return "exit " + code + ": " + new String(said.toByteArray(), StandardCharsets.UTF_8);
	}

	/** @return how far the edges' heights as kept go down and up again within 80 m, at most, m */
	private static double drop(File folder) throws Exception
	{
		java.util.List<Double> z = new java.util.ArrayList<Double>();
		for (String line : Files.readAllLines(new File(folder, "source/edge_heights.csv").toPath()))
			if (!line.startsWith("#") && !line.startsWith("right"))
				z.add(Double.parseDouble(line.split(",")[2]));
		double worst = 0;
		int n = z.size(), away = 20;
		for (int i = 0; i < n; i++)
			worst = Math.max(worst, Math.min(z.get((i + n - away) % n), z.get((i + away) % n)) - z.get(i));
		return worst;
	}

	private static String lineWith(String report, String text)
	{
		for (String line : report.split("\\r?\\n"))
			if (line.contains(text))
				return line.trim();
		return "(no \"" + text + "\")";
	}

	public static void main(String[] args) throws Exception
	{
		System.setProperty("java.awt.headless", "true");
		File home = Files.createTempDirectory("kept-bridges").toFile();
		System.setProperty("user.home", home.getPath());
		NavarraCheck.ground = KeptBridgesCheck::ground;
		String lap = way(11, "\"highway\":\"raceway\",\"name\":\"Lap\"", lap(), true);
		String road = way(12, "\"highway\":\"service\",\"tunnel\":\"yes\",\"layer\":\"-1\"", new double[][] { { X, Y - 300 }, { X, Y - 20 } }, false);
		final String raceways = answer(lap), crossings = answer(lap, road);
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/wcs", x -> {
			byte[] body = NavarraCheck.coverage(x.getRequestURI().getQuery());
			x.sendResponseHeaders(body == null ? 404 : 200, body == null ? -1 : body.length);
			if (body != null)
				x.getResponseBody().write(body);
			x.close();
		});
		server.createContext("/osm", x -> {
			byte[] body = (up.get() ? crossings : "busy").getBytes(StandardCharsets.UTF_8);
			x.sendResponseHeaders(up.get() ? 200 : 400, body.length);
			x.getResponseBody().write(body);
			x.close();
		});
		server.start();
		String base = "http://127.0.0.1:" + server.getAddress().getPort();
		ElevationSource.navarraWcs = base + "/wcs";
		Raceways.servers = new String[] { base + "/osm" };
		Raceways.ROUND_WAIT = 0;
		try
		{
			File folder = new File(home, "tracks/lap"), bare = new File(home, "tracks/bare"), other = new File(home, "tracks/other");
			String report = run(folder, raceways);
			File kept = new File(folder, "source/osm_crossings.json");
			check(report.contains("Heights straight across the elevation data's gap at a bridge") && drop(folder) < 0.1 && kept.isFile(),
				"the servers answering: straight across the cutting, the bridges kept", lineWith(report, "straight across") + String.format(Locale.US, ", %.2f m down and up again at most", drop(folder)));
			check(report.contains("survey: Navarra MDT 2024, 2 m (Navarra, Spain): surveyed July to September 2024"), "the report says when the heights' survey was",
				lineWith(report, "survey:"));

			// with barriers and the elevation map: each step's report says so too
			File more = new File(home, "tracks/more");
			String fence = answer(way(21, "\"barrier\":\"fence\"", new double[][] { { X - 300, Y + R + 15 }, { X + 300, Y + R + 15 } }, false));
			String survey = "survey: Navarra MDT 2024, 2 m (Navarra, Spain): surveyed July to September 2024 (earlier where that has none)";
			String features = run(more, raceways, fence, "features import");
			check(features.contains("  " + survey + " ("), "the barriers' import's report says so too", lineWith(features, "survey:"));
			String map = run(more, raceways, fence, "elevation map");
			check(map.contains("  " + survey) && !map.contains("% of the map"), "and the elevation map's", lineWith(map, "survey:"));
			String kept2 = run(more, raceways, fence, "features import");
			check(lineWith(kept2, "survey:").equals(lineWith(features, "survey:")) && new String(Files.readAllBytes(new File(more, "source/osm_elevations.json").toPath()), StandardCharsets.UTF_8).contains("\"surveys\": ["),
				"and again from the heights kept", lineWith(kept2, "survey:"));

			up.set(false);
			report = run(folder, raceways);
			check(report.contains("Heights straight across the elevation data's gap at a bridge") && drop(folder) < 0.1
				&& report.contains("the ones kept in the track's source folder are used (OpenStreetMap's data as of 2026-12-01T00:00:00Z)") && !report.contains("aren't straightened") && kept.isFile(),
				"not answering: the kept ones used, and said so", lineWith(report, "kept in the track's source folder are") + String.format(Locale.US, ", %.2f m down and up again at most", drop(folder)));

			report = run(bare, raceways);
			check(report.contains("so the heights aren't straightened across them") && drop(bare) > 5, "not answering, none kept: into the cutting, and said so",
				lineWith(report, "aren't straightened") + String.format(Locale.US, ", %.2f m down and up again at most", drop(bare)));

			new File(other, "source").mkdirs();
			Files.write(new File(other, "source/osm_crossings.json").toPath(), crossings.replace("\"id\":11,", "\"id\":99,").getBytes(StandardCharsets.UTF_8));
			report = run(other, raceways);
			check(report.contains("so the heights aren't straightened across them"), "another circuit's kept: not used", lineWith(report, "aren't straightened"));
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
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + (detail.length() > 400 ? detail.substring(0, 400) + "..." : detail)));
		if (!ok)
			failed++;
	}
}
