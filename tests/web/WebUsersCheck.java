/*
 *   WebUsersCheck.java
 *
 *    This file is part of the track editor.
 *
 *    The track editor is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    The track editor is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 */
package utils.geo;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Checks how the editor's downloads use Web, each service pointed at an HTTP server
 * of its own on this computer (no internet): the Overpass servers (Raceways: an
 * interrupt between rounds; the rest is tests/overpass), the Environment Agency's LiDAR (ElevationSource.EA: its service busy
 * after waiting, a tile it hasn't), TINITALY (a WCS's exception told), Open Topo
 * Data (used up, progress saying stop, an interrupt in the pause between
 * requests), an image server too slow for big pieces (Imagery.Export: asked for in
 * quarters) and USGS's heights (EdgeHeights.usgs: batches too big halved,
 * progress saying stop), neither asking for less of a server that can't be
 * connected to, and DGT's downloads (Dgt.download through Web.exchange: a file,
 * its cookies sent back, a spent address, a redirect away from https, an error
 * page, a busy answer, a cancel).
 *
 * The downloads kept go to a home folder of its own, deleted after (not
 * ~/.trackeditor). Usage: WebUsersCheck. Exit codes: 0 all ok, 1 a check failed,
 * 2 it couldn't run. It takes about 35 s: Web's pauses between tries and a busy
 * server's waits are part of what's checked.
 */
public class WebUsersCheck
{
	private static int					failed;
	private static String				base;
	private static final AtomicInteger	pieces = new AtomicInteger(), tooBig = new AtomicInteger(), eaTiles = new AtomicInteger(),
		eaCoverage = new AtomicInteger(), dgtBusy = new AtomicInteger();
	private static volatile String		dgtCookie;

	public static void main(String[] args) throws Exception
	{
		// before ElevationSource is loaded: its sources keep their downloads under the home folder
		File home = Files.createTempDirectory("webcheck-home").toFile();
		System.setProperty("user.home", home.getPath());
		HttpServer server;
		try
		{
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		}
		catch (IOException e)
		{
			System.out.println("can't start a server on this computer: " + e);
			System.exit(2);
			return;
		}
		server.setExecutor(Executors.newCachedThreadPool(r -> {
			Thread t = new Thread(r, "WebUsersCheck server");
			t.setDaemon(true);
			return t;
		}));
		serve(server);
		server.start();
		base = "http://127.0.0.1:" + server.getAddress().getPort();
		try
		{
			overpass();
			elevation();
			imagery();
			usgs();
			unreachable();
			dgt();
		}
		finally
		{
			server.stop(0);
			try (Stream<java.nio.file.Path> files = Files.walk(home.toPath()))
			{
				files.sorted(Comparator.reverseOrder()).map(java.nio.file.Path::toFile).forEach(File::delete);
			}
		}
		System.out.println(failed == 0 ? "all ok" : failed + " failed");
		System.exit(failed == 0 ? 0 : 1);
	}

	/** the server's answers, by path */
	private static void serve(HttpServer server)
	{
		// DGT: a file (a TIFF's first bytes) setting a cookie, telling the cookie it got back
		server.createContext("/dgt/file", x -> {
			dgtCookie = String.valueOf(x.getRequestHeaders().getFirst("Cookie"));
			x.getResponseHeaders().add("Set-Cookie", "KEYCLOAK_SESSION=s1; Path=/; Secure");
			send(x, 200, new byte[] { 'I', 'I', 42, 0, 8, 0, 0, 0 });
		});
		server.createContext("/dgt/spent", x -> answer(x, 200, "<html><body>The download link has expired</body></html>"));
		server.createContext("/dgt/away", x -> {
			x.getResponseHeaders().add("Location", "http://example.com/elsewhere");
			answer(x, 302, null);
		});
		server.createContext("/dgt/missing", x -> answer(x, 404, "<html><body><h1>Not Found</h1></body></html>"));
		server.createContext("/dgt/busyonce", x -> {
			if (dgtBusy.incrementAndGet() == 1)
			{
				x.getResponseHeaders().add("Retry-After", "1");
				answer(x, 429, null);
			}
			else
				send(x, 200, new byte[] { 'M', 'M', 0, 42 });
		});
		server.createContext("/dgt/slow", x -> {
			try
			{
				Thread.sleep(10000);
			}
			catch (InterruptedException e)
			{
			}
			answer(x, 200, "late");
		});
		server.createContext("/down", x -> answer(x, 503, null));
		// the Environment Agency: tiles down, the coverage service always busy
		server.createContext("/ea/tiles", x -> {
			eaTiles.incrementAndGet();
			answer(x, 503, null);
		});
		server.createContext("/ea/missing", x -> answer(x, 404, null));
		server.createContext("/ea/wcs", x -> {
			eaCoverage.incrementAndGet();
			x.getResponseHeaders().add("Retry-After", "1");
			answer(x, 429, "Rate limit exceeded");
		});
		server.createContext("/tinitaly", x -> answer(x, 400, "<ows:ExceptionReport><ows:Exception><ows:ExceptionText>"
			+ "InvalidSubsetting: outside the coverage</ows:ExceptionText></ows:Exception></ows:ExceptionReport>"));
		server.createContext("/topo/busy", x -> {
			x.getResponseHeaders().add("Retry-After", "1");
			answer(x, 429, null);
		});
		// Open Topo Data's answer: heights 100, 101, ... for the locations asked for
		server.createContext("/topo/ok", x -> {
			String q = URLDecoder.decode(x.getRequestURI().getRawQuery().replaceAll(".*locations=", ""), "UTF-8");
			int n = q.split("\\|").length;
			StringBuilder r = new StringBuilder("{\"status\":\"OK\",\"results\":[");
			for (int i = 0; i < n; i++)
				r.append(i > 0 ? "," : "").append("{\"elevation\":").append(100 + i).append("}");
			answer(x, 200, r.append("]}").toString());
		});
		// an image server too slow for pieces over 300 pixels (HTTP 502)
		server.createContext("/export", x -> {
			Matcher m = Pattern.compile("size=(\\d+),(\\d+)").matcher(x.getRequestURI().getQuery());
			m.find();
			int w = Integer.parseInt(m.group(1)), h = Integer.parseInt(m.group(2));
			if (Math.max(w, h) > 300)
			{
				answer(x, 502, null);
				return;
			}
			pieces.incrementAndGet();
			ByteArrayOutputStream image = new ByteArrayOutputStream();
			ImageIO.write(new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), "jpg", image);
			send(x, 200, image.toByteArray());
		});
		// USGS getSamples: more than 10 points too many (HTTP 413); heights 200, 201, ...
		server.createContext("/samples", x -> {
			String g = URLDecoder.decode(x.getRequestURI().getRawQuery().replaceAll(".*geometry=", ""), "UTF-8");
			int n = g.split("\\],\\[").length;
			if (n > 10)
			{
				tooBig.incrementAndGet();
				answer(x, 413, null);
				return;
			}
			StringBuilder r = new StringBuilder("{\"samples\":[");
			for (int i = 0; i < n; i++)
				r.append(i > 0 ? "," : "").append("{\"locationId\":").append(i).append(",\"value\":").append(200 + i).append("}");
			answer(x, 200, r.append("]}").toString());
		});
	}

	/** Raceways.overpass: the servers in turn, round them all up to ROUNDS times */
	private static void overpass() throws Exception
	{
		System.out.println("-- Overpass");
		String service = Raceways.service;
		String[] servers = Raceways.servers;
		int wait = Raceways.ROUND_WAIT;
		try
		{
			// (busy, refused and down servers: see tests/overpass)
			Raceways.service = Raceways.OVERPASS;
			Raceways.servers = new String[] { base + "/down" };
			Raceways.ROUND_WAIT = 30;
			IOException[] stopped = { null };
			Thread w = new Thread(() -> stopped[0] = fail(() -> Raceways.overpass("q", 5, null)));
			w.start();
			Thread.sleep(3000);
			long t = System.currentTimeMillis();
			w.interrupt();
			w.join();
			long took = System.currentTimeMillis() - t;
			is("interrupted in the 30 s between rounds: " + stopped[0] + ", " + took + " ms after", stopped[0] instanceof Web.Cancelled && took < 1000);
		}
		finally
		{
			Raceways.service = service;
			Raceways.servers = servers;
			Raceways.ROUND_WAIT = wait;
		}
	}

	/** ElevationSource: the Environment Agency, TINITALY and Open Topo Data */
	private static void elevation() throws Exception
	{
		System.out.println("-- elevation sources");
		ElevationSource.eaTiles = base + "/ea/tiles";
		ElevationSource.eaLidar = base + "/ea/wcs";
		long t = System.currentTimeMillis();
		IOException e = fail(() -> ElevationSource.EA.heights(new double[] { 52.0733 }, new double[] { -1.0147 }, null));
		String m = message(e);
		is("Environment Agency busy after waiting (" + eaTiles.get() + " tile tries, " + eaCoverage.get() + " asks, " + (System.currentTimeMillis() - t)
			+ " ms): " + m, m.startsWith("The Environment Agency's service still had too many requests (HTTP 429) after being asked 5 times, waiting in between.")
				&& m.toLowerCase().endsWith("retry-after: 1; rate limit exceeded"));
		is("and still too many (HTTP 429) to those that ask", Web.tooMany(e) && Web.statusCode(e) == 429);
		Thread.sleep(1100);
		Web.clearBusy();
		ElevationSource.eaTiles = base + "/ea/missing";
		e = fail(() -> ElevationSource.EA.heights(new double[] { 52.5 }, new double[] { -1.5 }, null));
		is("Environment Agency without the tile (HTTP 404): " + message(e), message(e).equals("Environment Agency: no survey here"));

		ElevationSource.tinitalyWcs = base + "/tinitaly";
		e = fail(() -> ElevationSource.TINITALY.heights(new double[] { 45.6156 }, new double[] { 9.2811 }, null));
		is("TINITALY's WCS exception (HTTP 400) told: " + message(e), message(e).contains("InvalidSubsetting: outside the coverage"));

		ElevationSource topo = ElevationSource.NZ_DEM;
		ElevationSource.openTopoData = base + "/topo/busy";
		e = fail(() -> topo.heights(new double[] { -41.3 }, new double[] { 174.8 }, null));
		is("Open Topo Data used up (HTTP 429): " + message(e), message(e).startsWith("Open Topo Data's free API allows 1000 requests a day") && Web.tooMany(e));
		Thread.sleep(1100);
		Web.clearBusy();
		ElevationSource.openTopoData = base + "/topo/ok";
		double[] lat = new double[250], lon = new double[250];
		for (int i = 0; i < lat.length; i++)
		{
			lat[i] = -41.3 + i * 1e-4;
			lon[i] = 174.8;
		}
		int[] told = { 0 };
		e = fail(() -> topo.heights(lat, lon, (done, of) -> {
			told[0] = done;
			return false;
		}));
		is("Open Topo Data: progress says stop after " + told[0] + ": " + e, e instanceof Web.Cancelled && told[0] == 100);
		double[][] z = { null };
		e = fail(() -> z[0] = topo.heights(lat, lon, (done, of) -> true));
		is("Open Topo Data: going on, all 250 heights", e == null && z[0] != null && z[0][0] == 100 && z[0][249] == 149);
		IOException[] got = { null };
		Thread w = new Thread(() -> got[0] = fail(() -> topo.heights(lat, lon, null)));
		w.start();
		// (a request a second: in the pause before the second)
		Thread.sleep(1500);
		t = System.currentTimeMillis();
		w.interrupt();
		w.join();
		long took = System.currentTimeMillis() - t;
		is("Open Topo Data: interrupted in the pause between requests, " + took + " ms after", Web.isCancelled(got[0]) && took < 500);
	}

	/** Imagery.Export: a piece too big for the server asked for in quarters */
	private static void imagery() throws Exception
	{
		System.out.println("-- imagery");
		Imagery.Export export = new Imagery.Export("test", "test", 1, base + "/export", (la, lo) -> true);
		// 500 m square at 1 m pixels: a piece of 500 pixels, too big
		IOException e = fail(() -> export.fetch(51.0, 0.0, 51.0 + 500 / 111000.0, 500 / 70000.0, 1, null));
		is("an image server too slow for a piece (HTTP 502): " + pieces.get() + " smaller pieces instead, " + (e == null ? "made" : message(e)),
			e == null && pieces.get() == 4);
		e = fail(() -> export.fetch(51.0, 0.0, 51.01, 0.01, 1, (done, of) -> false));
		is("progress says stop: " + e, e instanceof Web.Cancelled);
	}

	/** EdgeHeights.usgs: batches too big for the service halved, progress saying stop */
	private static void usgs() throws Exception
	{
		System.out.println("-- USGS heights");
		String service = EdgeHeights.service;
		try
		{
			EdgeHeights.service = base + "/samples";
			double[] lat = new double[60], lon = new double[60];
			for (int i = 0; i < 60; i++)
			{
				lat[i] = 30.13 + i * 1e-4;
				lon[i] = -97.64;
			}
			double[][] z = { null };
			IOException e = fail(() -> z[0] = EdgeHeights.usgs(lat, lon, null));
			int missing = 0;
			if (z[0] != null)
				for (double v : z[0])
					if (Double.isNaN(v))
						missing++;
			is("batches too big (HTTP 413) halved " + tooBig.get() + " times: " + (z[0] == null ? message(e) : (60 - missing) + " of 60 heights"),
				e == null && z[0] != null && missing == 0 && tooBig.get() > 0);
			int[] told = { 0 };
			e = fail(() -> EdgeHeights.usgs(lat, lon, (done, of) -> {
				told[0] = done;
				return false;
			}));
			is("progress says stop after " + told[0] + ": " + e, e instanceof Web.Cancelled && told[0] == 50);
		}
		finally
		{
			EdgeHeights.service = service;
		}
	}

	/** a server that can't be connected to: the piece or batch isn't asked for in smaller parts */
	private static void unreachable() throws Exception
	{
		System.out.println("-- a server that can't be connected to");
		int connect = Web.connectMs;
		Web.connectMs = 1000;
		// a server that never takes its connections: once its queue is full, the next can't be made
		ServerSocket full = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
		List<Socket> queue = new ArrayList<>();
		for (int i = 0; i < 4; i++)
		{
			Socket s = new Socket();
			try
			{
				s.connect(new InetSocketAddress("127.0.0.1", full.getLocalPort()), 300);
				queue.add(s);
			}
			catch (IOException e)
			{
				s.close();
			}
		}
		String service = EdgeHeights.service;
		try
		{
			String url = "http://127.0.0.1:" + full.getLocalPort();
			IOException probe = fail(() -> Web.getOnce(url + "/"));
			if (probe == null || !(probe.getCause() instanceof SocketTimeoutException))
			{
				// (some systems refuse a connection when the queue is full rather than leave it waiting)
				System.out.println("skipped a server that can't be connected to: this system answers a full queue with " + probe);
				return;
			}
			Imagery.Export export = new Imagery.Export("test", "test", 1, url + "/export", (la, lo) -> true);
			long t = System.currentTimeMillis();
			IOException e = fail(() -> export.fetch(51.0, 0.0, 51.0 + 500 / 111000.0, 500 / 70000.0, 1, null));
			long took = System.currentTimeMillis() - t;
			is("imagery: one try, not asked for in quarters (" + took + " ms): " + message(e), Web.notConnected(e) && took < 2500);
			EdgeHeights.service = url + "/samples";
			double[] lat = new double[60], lon = new double[60];
			for (int i = 0; i < 60; i++)
			{
				lat[i] = 30.13 + i * 1e-4;
				lon[i] = -97.64;
			}
			t = System.currentTimeMillis();
			e = fail(() -> EdgeHeights.usgs(lat, lon, null));
			took = System.currentTimeMillis() - t;
			is("USGS heights: the batch not halved (" + took + " ms): " + message(e), Web.notConnected(e) && took < 2500);
		}
		finally
		{
			EdgeHeights.service = service;
			for (Socket s : queue)
				s.close();
			full.close();
			Web.connectMs = connect;
		}
	}

	/** Dgt.download, its requests through Web.exchange (the sign-in needs DGT's own https site: not here) */
	private static void dgt() throws Exception
	{
		System.out.println("-- DGT downloads");
		byte[] file = Dgt.download(base + "/dgt/file");
		is("a file: " + (file == null ? "none" : file.length + " bytes") + ", no cookie sent yet (" + dgtCookie + ")",
			file != null && file.length == 8 && file[0] == 'I' && "null".equals(dgtCookie));
		Dgt.download(base + "/dgt/file");
		is("its cookie sent back the next time: " + dgtCookie, "KEYCLOAK_SESSION=s1".equals(dgtCookie));
		is("a spent address (a page, no sign-in): null", Dgt.download(base + "/dgt/spent") == null);
		IOException e = fail(() -> Dgt.download(base + "/dgt/away"));
		is("a redirect away from https: " + message(e), message(e).equals("DGT: a redirect away from https: http://example.com/elsewhere"));
		e = fail(() -> Dgt.download(base + "/dgt/missing"));
		is("an error page: " + message(e) + ", status " + Web.statusCode(e), message(e).equals("DGT: HTTP 404 from 127.0.0.1: Not Found") && Web.statusCode(e) == 404);
		file = Dgt.download(base + "/dgt/busyonce");
		is("a busy answer waited out: " + (file == null ? "none" : file.length + " bytes"), file != null && file.length == 4 && dgtBusy.get() == 2);
		Web.clearBusy();
		IOException[] got = { null };
		long[] took = { 0 };
		Thread w = new Thread(() -> {
			long t0 = System.currentTimeMillis();
			got[0] = fail(() -> Dgt.download(base + "/dgt/slow"));
			took[0] = System.currentTimeMillis() - t0;
		});
		w.start();
		Thread.sleep(500);
		w.interrupt();
		w.join();
		is("an interrupt stops it after " + took[0] + " ms", Web.isCancelled(got[0]) && took[0] < 1500);
	}

	private static void is(String what, boolean ok)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what);
		if (!ok)
			failed++;
	}

	private interface Call
	{
		Object run() throws IOException;
	}

	/** @return what it threw, or null */
	private static IOException fail(Call c)
	{
		try
		{
			c.run();
			return null;
		}
		catch (IOException e)
		{
			return e;
		}
	}

	private static String message(IOException e)
	{
		return e == null ? "no error" : String.valueOf(e.getMessage());
	}

	private static void answer(HttpExchange x, int code, String body) throws IOException
	{
		send(x, code, body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8));
	}

	private static void send(HttpExchange x, int code, byte[] body) throws IOException
	{
		x.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
		if (body.length > 0)
			x.getResponseBody().write(body);
		x.close();
	}
}
