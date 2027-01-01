package utils.geo;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.sun.net.httpserver.HttpServer;

/**
 * Checks Baden-Wuerttemberg's DGM1 (ElevationSource.BW_DGM1) offline, against a
 * made-up Open GeoData portal on this computer: its 2 km zips each with a few 1 km
 * squares as XYZ text (a sloping plane, heights to the centimeter), as the portal's
 * are:
 * <ul>
 * <li>the heights between the meters' middles, to the centimeter (not rounded to
 * whole meters, as the LGL's coverage service sends them), across squares and
 * zips;</li>
 * <li>only the squares wanted read out of a zip (its directory from its end, then
 * each square's file): no zip downloaded whole, each zip's directory read once, a
 * square once a session;</li>
 * <li>none where the portal hasn't the zip, or the zip hasn't the square;</li>
 * <li>a server that doesn't send parts of files: the zip whole, kept, and the zips
 * whole from then on;</li>
 * <li>what's kept (a square's file out of its zip, a zip downloaded by hand) read
 * with no downloads;</li>
 * <li>an elevation map's area the same heights;</li>
 * <li>XYZ text: a line that isn't a point passed over, no data (0) none.</li>
 * </ul>
 * Usage: BwDgm1Check (no arguments)
 */
public class BwDgm1Check
{
	private static int								failed;
	/** the made-up portal's zips, by name */
	private static final Map<String, byte[]>		zips		= new ConcurrentHashMap<String, byte[]>();
	private static final AtomicInteger				tails		= new AtomicInteger(), parts = new AtomicInteger(), wholes = new AtomicInteger(),
		missing = new AtomicInteger();
	/** whether the portal sends parts of files; whether it answers at all (500 when not) */
	private static volatile boolean					ranges		= true, up = true;
	private static final Projections.Projection		UTM			= Projections.utm(32, false);

	/** the made-up heights: a plane, to the centimeter, for meter i, j (its south west corner, m east and north on the Grid) */
	static double plane(long i, long j)
	{
		return Math.round((100 + 0.01 * (i - 468000) + 0.02 * (j - 5463000)) * 100) / 100.0;
	}

	/** @return the height between the meters' middles at a point of the Grid */
	static double expected(double x, double y)
	{
		return 100 + 0.01 * (x - 0.5 - 468000) + 0.02 * (y - 0.5 - 5463000);
	}

	/** @return a point of the Grid's latitude and longitude (the projection turned round, a few steps) */
	static double[] latLon(double x, double y)
	{
		double lat = 49.33, lon = 8.57;
		for (int k = 0; k < 8; k++)
		{
			double[] p = UTM.project(lat, lon), dx = UTM.project(lat, lon + 1e-4), dy = UTM.project(lat + 1e-4, lon);
			double a = (dx[0] - p[0]) / 1e-4, b = (dy[0] - p[0]) / 1e-4, c = (dx[1] - p[1]) / 1e-4, d = (dy[1] - p[1]) / 1e-4;
			double ex = x - p[0], ey = y - p[1], det = a * d - b * c;
			lon += (d * ex - b * ey) / det;
			lat += (a * ey - c * ex) / det;
		}
		return new double[] { lat, lon };
	}

	/** @return XYZ text for the meters within 4 m of points (m east and north), those in square sx, sy only */
	static byte[] xyz(long sx, long sy, double[][] points)
	{
		StringBuilder b = new StringBuilder();
		java.util.Set<Long> done = new java.util.HashSet<Long>();
		for (double[] p : points)
			for (long j = (long) Math.floor(p[1]) - 4; j <= (long) Math.floor(p[1]) + 4; j++)
				for (long i = (long) Math.floor(p[0]) - 4; i <= (long) Math.floor(p[0]) + 4; i++)
					if (Math.floorDiv(i, 1000) == sx && Math.floorDiv(j, 1000) == sy && done.add(i * 10000000L + j))
						b.append(String.format(Locale.US, "%.2f %.2f %.2f\r\n", i + 0.5, j + 0.5, plane(i, j)));
		return b.toString().getBytes(StandardCharsets.US_ASCII);
	}

	/** @return a zip as the portal's: a folder, a large licence first (so its directory isn't in its first bytes), then each square's XYZ and a CSV */
	static byte[] zip(String name, long[][] squares, double[][] points) throws IOException
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		String folder = name.replace(".zip", "") + "/";
		try (ZipOutputStream z = new ZipOutputStream(out))
		{
			z.putNextEntry(new ZipEntry(folder));
			z.putNextEntry(new ZipEntry(folder + "GOVDATA-Datenlizenz_Deutschland.pdf"));
			byte[] noise = new byte[150000];
			new java.util.Random(1).nextBytes(noise);
			z.write(noise);
			for (long[] s : squares)
			{
				z.putNextEntry(new ZipEntry(folder + "dgm1_32_" + s[0] + "_" + s[1] + "_1_bw_2022.csv"));
				z.write("Kachel;Jahr\r\n".getBytes(StandardCharsets.US_ASCII));
				z.putNextEntry(new ZipEntry(folder + "dgm1_32_" + s[0] + "_" + s[1] + "_1_bw_2022.xyz"));
				z.write(xyz(s[0], s[1], points));
			}
		}
		return out.toByteArray();
	}

	public static void main(String[] args) throws Exception
	{
		File home = java.nio.file.Files.createTempDirectory("bwdgm1").toFile();
		System.setProperty("user.home", home.getPath());
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/dgm/", x -> {
			String name = x.getRequestURI().getPath().substring(5), range = x.getRequestHeaders().getFirst("Range");
			byte[] zip = zips.get(name), body;
			int code;
			if (!up)
			{
				code = 500;
				body = "down".getBytes(StandardCharsets.US_ASCII);
			}
			else if (zip == null)
			{
				missing.incrementAndGet();
				code = 404;
				body = "not here".getBytes(StandardCharsets.US_ASCII);
			}
			else if (range == null || !ranges)
			{
				wholes.incrementAndGet();
				code = 200;
				body = zip;
			}
			else
			{
				String spec = range.substring("bytes=".length());
				int first, last;
				if (spec.startsWith("-"))
				{
					tails.incrementAndGet();
					first = Math.max(0, zip.length - Integer.parseInt(spec.substring(1)));
					last = zip.length - 1;
				}
				else
				{
					parts.incrementAndGet();
					first = Integer.parseInt(spec.substring(0, spec.indexOf('-')));
					last = Math.min(zip.length - 1, Integer.parseInt(spec.substring(spec.indexOf('-') + 1)));
				}
				code = 206;
				body = java.util.Arrays.copyOfRange(zip, first, last + 1);
				x.getResponseHeaders().add("Content-Range", "bytes " + first + "-" + last + "/" + zip.length);
			}
			x.sendResponseHeaders(code, body.length);
			try (OutputStream o = x.getResponseBody())
			{
				o.write(body);
			}
		});
		server.start();
		ElevationSource.bwOpenGeoData = "http://127.0.0.1:" + server.getAddress().getPort() + "/dgm";
		ElevationSource bw = ElevationSource.BW_DGM1;
		try
		{
			// A in square 468 5463; B across 468 | 469 east (and zips 467 | 469); C across 5463 | 5464 north (zips 469_5462 | 469_5464)
			double[][] grid = { { 468345.3, 5463722.8 }, { 468999.8, 5463500.4 }, { 469500.6, 5463999.9 } };
			zips.put("dgm1_32_467_5462_2_bw.zip", zip("dgm1_32_467_5462_2_bw.zip", new long[][] { { 468, 5463 } }, grid));
			zips.put("dgm1_32_469_5462_2_bw.zip", zip("dgm1_32_469_5462_2_bw.zip", new long[][] { { 469, 5463 } }, grid));
			zips.put("dgm1_32_469_5464_2_bw.zip", zip("dgm1_32_469_5464_2_bw.zip", new long[][] { { 469, 5464 } }, grid));
			// D in square 470 5463: in zip 469_5462, which hasn't it; E Stuttgart: no zip
			double[][] all = { grid[0], grid[1], grid[2], { 470500.2, 5463500.2 } };
			double[] lat = new double[5], lon = new double[5];
			for (int k = 0; k < 4; k++)
			{
				double[] ll = latLon(all[k][0], all[k][1]);
				lat[k] = ll[0];
				lon[k] = ll[1];
			}
			lat[4] = 48.78;
			lon[4] = 9.18;
			double worst = 0;
			double[] z = bw.heights(lat, lon, null);
			for (int k = 0; k < 3; k++)
			{
				double[] p = UTM.project(lat[k], lon[k]);
				worst = Math.max(worst, Math.abs(z[k] - expected(p[0], p[1])));
			}
			boolean whole = true;
			for (int k = 0; k < 3; k++)
				whole &= Math.abs(z[k] - Math.rint(z[k])) < 1e-6;
			check(worst < 1e-3 && !whole && Double.isNaN(z[3]) && Double.isNaN(z[4]),
				"the heights between the meters' middles, to the centimeter, across squares and zips; none where the zip hasn't the square or there's no zip",
				String.format(Locale.US, "%.3f, %.3f, %.3f, %s, %s m: %.5f m off at worst", z[0], z[1], z[2], z[3], z[4], worst));
			check(wholes.get() == 0 && tails.get() == 3 && parts.get() == 3 && missing.get() == 1,
				"only the squares wanted read out of the zips: each zip's directory from its end once, each square's file, no zip whole",
				String.format(Locale.US, "%d ends, %d files, %d whole, %d not there", tails.get(), parts.get(), wholes.get(), missing.get()));
			File kept = ElevationSource.bwKept();
			String[] keptNames = kept.list();
			java.util.Arrays.sort(keptNames == null ? new String[0] : keptNames);
			check(new File(kept, "dgm1_32_468_5463_1_bw.xyz.deflate").isFile() && new File(kept, "dgm1_32_469_5463_1_bw.xyz.deflate").isFile()
				&& new File(kept, "dgm1_32_469_5464_1_bw.xyz.deflate").isFile() && keptNames.length == 6,
				"each square read kept, as the zip has it, and its year beside it", String.join(", ", keptNames));
			int asks = tails.get() + parts.get();
			String survey = bw.sample(new double[] { lat[0] }, new double[] { lon[0] }, null).surveys[0];
			check(survey.endsWith("its files of 2022") && tails.get() + parts.get() == asks, "each height says the year its square's file is of", survey);
			check(survey.equals(bw.area(lat[0] - 1e-4, lon[0] - 1e-4, lat[0] + 1e-4, lon[0] + 1e-4, 1, null).survey(lat[0], lon[0])), "so does an area", "");
			// a square kept from before its year was: looked up in the zip's directory
			String year = "dgm1_32_468_5463_1_bw.xyz.deflate.year";
			check(new File(kept, year).delete() && bw.sample(new double[] { lat[0] }, new double[] { lon[0] }, null).surveys[0].equals(survey) && new File(kept, year).isFile(),
				"one kept without its year: looked up", "");

			int before = tails.get() + parts.get() + wholes.get() + missing.get();
			double[] again = bw.heights(lat, lon, null);
			check(java.util.Arrays.equals(java.util.Arrays.copyOf(again, 3), java.util.Arrays.copyOf(z, 3))
				&& tails.get() + parts.get() + wholes.get() + missing.get() == before + 0, "asked again this session: no downloads (the zip with none, once)",
				(tails.get() + parts.get() + wholes.get() + missing.get() - before) + " more requests");

			// F in square 468 5464 (zip 467_5464), from a server that doesn't send parts of files
			double[] f = { 468120.7, 5464380.3 };
			zips.put("dgm1_32_467_5464_2_bw.zip", zip("dgm1_32_467_5464_2_bw.zip", new long[][] { { 468, 5464 } }, new double[][] { f }));
			ranges = false;
			double[] fl = latLon(f[0], f[1]);
			double fz = bw.heights(new double[] { fl[0] }, new double[] { fl[1] }, null)[0];
			double[] fp = UTM.project(fl[0], fl[1]);
			// (the request for its end answered with all of it, which isn't read: then the zip asked for whole)
			check(Math.abs(fz - expected(fp[0], fp[1])) < 1e-3 && wholes.get() == 2 && new File(kept, "dgm1_32_467_5464_2_bw.zip").isFile(),
				"a server that doesn't send parts of files: the zip whole, kept", String.format(Locale.US, "%.3f m, %d answered whole", fz, wholes.get()));
			// I in square 470 5465 (zip 469_5464, already there): whole from now on, its end not asked for
			double[] i5 = { 470400.4, 5465300.6 };
			zips.put("dgm1_32_469_5464_2_bw.zip", zip("dgm1_32_469_5464_2_bw.zip", new long[][] { { 469, 5464 }, { 470, 5465 } }, new double[][] { grid[2], i5 }));
			int askedEnds = tails.get();
			double[] il = latLon(i5[0], i5[1]);
			double iz = bw.heights(new double[] { il[0] }, new double[] { il[1] }, null)[0];
			double[] ip = UTM.project(il[0], il[1]);
			check(Math.abs(iz - expected(ip[0], ip[1])) < 1e-3 && wholes.get() == 3 && tails.get() == askedEnds,
				"once a zip's sent whole, the zips are asked for whole this session", String.format(Locale.US, "%.3f m, %d answered whole", iz, wholes.get()));
			ranges = true;

			// G in square 466 5463, its zip downloaded by hand; H in 467 5465, its file out of a zip kept: read with the portal down
			double[] g = { 466700.4, 5463200.6 }, h = { 467300.2, 5465600.8 };
			java.nio.file.Files.write(new File(kept, "dgm1_32_465_5462_2_bw.zip").toPath(),
				zip("dgm1_32_465_5462_2_bw.zip", new long[][] { { 466, 5463 } }, new double[][] { g }));
			ByteArrayOutputStream deflated = new ByteArrayOutputStream();
			try (DeflaterOutputStream d = new DeflaterOutputStream(deflated, new Deflater(Deflater.DEFAULT_COMPRESSION, true)))
			{
				d.write(xyz(467, 5465, new double[][] { h }));
			}
			java.nio.file.Files.write(new File(kept, "dgm1_32_467_5465_1_bw.xyz.deflate").toPath(), deflated.toByteArray());
			up = false;
			before = tails.get() + parts.get() + wholes.get() + missing.get();
			double[] gl = latLon(g[0], g[1]), hl = latLon(h[0], h[1]);
			double[] gh = bw.heights(new double[] { gl[0], hl[0] }, new double[] { gl[1], hl[1] }, null);
			double[] gp = UTM.project(gl[0], gl[1]), hp = UTM.project(hl[0], hl[1]);
			check(Math.abs(gh[0] - expected(gp[0], gp[1])) < 1e-3 && Math.abs(gh[1] - expected(hp[0], hp[1])) < 1e-3
				&& tails.get() + parts.get() + wholes.get() + missing.get() == before,
				"what's kept read with no downloads: a zip downloaded by hand, a square's file out of its zip", String.format(Locale.US, "%.3f, %.3f m", gh[0], gh[1]));
			up = true;

			// J in square 472 5463, its file out of the zip kept but cut in half: downloaded again
			double[] j = { 472300.7, 5463400.2 };
			zips.put("dgm1_32_471_5462_2_bw.zip", zip("dgm1_32_471_5462_2_bw.zip", new long[][] { { 472, 5463 } }, new double[][] { j }));
			ByteArrayOutputStream cut = new ByteArrayOutputStream();
			try (DeflaterOutputStream d = new DeflaterOutputStream(cut, new Deflater(Deflater.DEFAULT_COMPRESSION, true)))
			{
				d.write(xyz(472, 5463, new double[][] { j }));
			}
			File cutFile = new File(kept, "dgm1_32_472_5463_1_bw.xyz.deflate");
			java.nio.file.Files.write(cutFile.toPath(), java.util.Arrays.copyOf(cut.toByteArray(), cut.size() / 2));
			double[] jl = latLon(j[0], j[1]), jp = UTM.project(jl[0], jl[1]);
			double jz = Double.NaN;
			String problem = "";
			try
			{
				jz = bw.heights(new double[] { jl[0] }, new double[] { jl[1] }, null)[0];
			}
			catch (IOException e)
			{
				problem = ", " + e;
			}
			check(Math.abs(jz - expected(jp[0], jp[1])) < 1e-3 && !cutFile.isFile(), "a kept square cut in half: thrown away and downloaded again",
				jz + " m" + problem);

			// an elevation map's area: the same heights
			ElevationSource.Area area = bw.area(lat[0] - 0.001, lon[0] - 0.001, lat[0] + 0.001, lon[0] + 0.001, 1, null);
			double[] p0 = UTM.project(lat[0], lon[0]);
			check(bw.sendsAreas() && area != null && Math.abs(area.at(lat[0], lon[0]) - expected(p0[0], p0[1])) < 1e-3 && Math.abs(area.at(lat[0], lon[0]) - z[0]) < 1e-9,
				"an elevation map's area: the same heights as the edges'", area == null ? "none" : String.format(Locale.US, "%.3f m", area.at(lat[0], lon[0])));

			// XYZ text: a header and a line that isn't a point passed over, no data (0) none, commas, a fourth column, a byte order mark
			String text = "\ufeffx y z\r\n0.50 0.50 101.25\r\n1.50,0.50,101.5,7\r\n2.50 0.50 0\r\n3.50 0.50 abc\r\n0.50 1.50 -1.75\n1.5\t1.5\t99.99";
			float[] parsed = ElevationSource.parseXyz(new java.io.ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), 0, 0, 4);
			check(parsed[0] == 101.25f && parsed[1] == 101.5f && Float.isNaN(parsed[2]) && Float.isNaN(parsed[3]) && parsed[4] == -1.75f && parsed[5] == 99.99f
				&& Float.isNaN(parsed[6]), "XYZ text: a header passed over, no data (0) none, a line that isn't a point passed over, commas, tabs, a fourth column",
				java.util.Arrays.toString(java.util.Arrays.copyOf(parsed, 8)));
		}
		finally
		{
			server.stop(0);
			// the home folder made for it, and what's kept in it
			try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(home.toPath()))
			{
				files.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
			}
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
