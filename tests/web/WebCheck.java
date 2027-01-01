/*
 *   WebCheck.java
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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Checks Web against an HTTP server of its own on this computer (no internet):
 * cancelling (Cancelled, check, sleep, isCancelled, cancelAll, interrupts, a
 * pool's shutdownNow), what each download method does (tries, waiting out busy
 * answers, HTTP 429), tooSlow, a connection that can't be made (notConnected: not
 * too slow), a download cancelled while connecting (nothing sent once it connects),
 * exchange (a redirect not followed, headers both ways, any status), statusCode and
 * describeError through causes,
 * serverSaid, a server that doesn't send parts of files, wasBusy, and compressed
 * answers (gzip, zlib and bare deflate).
 *
 * Usage: WebCheck. Exit codes: 0 all ok, 1 a check failed, 2 it couldn't run.
 * It takes about a minute: Web's own pauses between tries (2 and 4 s) and a busy
 * server's waits (1 s each) are part of what's checked.
 */
public class WebCheck
{
	private static int				failed;
	private static String			base;
	private static final String		BUSY_TEXT	= "Too many requests, slow down";
	private static final String		EXCEPTION	= "<?xml version=\"1.0\"?><ows:ExceptionReport><ows:Exception exceptionCode=\"InvalidSubsetting\">"
		+ "<ows:ExceptionText>Subset outside the coverage</ows:ExceptionText></ows:Exception></ows:ExceptionReport>";
	private static final AtomicInteger	busyOnce = new AtomicInteger(), busyPart = new AtomicInteger(), down = new AtomicInteger(), whole = new AtomicInteger(), busy = new AtomicInteger(),
		redirectTargets = new AtomicInteger();
	private static volatile String	askedEncoding	= "", askedAgent = "";
	private static String			big;

	public static void main(String[] args) throws Exception
	{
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
			Thread t = new Thread(r, "WebCheck server");
			t.setDaemon(true);
			return t;
		}));
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < 2000; i++)
			b.append("elevation ").append(i).append(' ');
		big = b.toString();
		serve(server);
		server.start();
		base = "http://127.0.0.1:" + server.getAddress().getPort();

		cancelling();
		downloads();
		exchange();
		interrupts();
		tooSlow();
		connecting();
		cancelledConnecting();
		postOnce();
		errors();
		wasBusy();
		compression();

		server.stop(0);
		System.out.println(failed == 0 ? "all ok" : failed + " failed");
		System.exit(failed == 0 ? 0 : 1);
	}

	/** the server's answers, by path */
	private static void serve(HttpServer server)
	{
		server.createContext("/ok", x -> answer(x, 200, "ok"));
		// busy (Retry-After 1 s) every other time
		server.createContext("/busyonce", x -> {
			if (busyOnce.incrementAndGet() % 2 == 1)
				busy(x);
			else
				answer(x, 200, "ok");
		});
		server.createContext("/busy", x -> {
			busy.incrementAndGet();
			busy(x);
		});
		server.createContext("/down", x -> {
			down.incrementAndGet();
			answer(x, 503, null);
		});
		// /code/404 answers HTTP 404, and so on
		server.createContext("/code/", x -> answer(x, Integer.parseInt(x.getRequestURI().getPath().substring(6)), null));
		server.createContext("/timedout", x -> answer(x, 500, "Request timed out"));
		server.createContext("/slow", x -> {
			try
			{
				Thread.sleep(10000);
			}
			catch (InterruptedException e)
			{
			}
			answer(x, 200, "late");
		});
		server.createContext("/slow3", x -> {
			try
			{
				Thread.sleep(3000);
			}
			catch (InterruptedException e)
			{
			}
			answer(x, 200, "late");
		});
		server.createContext("/wcs", x -> answer(x, 404, EXCEPTION));
		// exchange: a redirect setting two cookies, where it goes, what a request sent, a page not there
		server.createContext("/exchange/redirect", x -> {
			x.getResponseHeaders().add("Location", "/exchange/target");
			x.getResponseHeaders().add("Set-Cookie", "session=abc; Path=/; HttpOnly");
			x.getResponseHeaders().add("Set-Cookie", "lang=pt; Path=/");
			answer(x, 302, null);
		});
		server.createContext("/exchange/target", x -> {
			redirectTargets.incrementAndGet();
			answer(x, 200, "here");
		});
		server.createContext("/exchange/echo", x -> answer(x, 200, x.getRequestMethod() + " cookie=" + x.getRequestHeaders().getFirst("Cookie") + " body="
			+ new String(readAll(x.getRequestBody()), StandardCharsets.UTF_8)));
		server.createContext("/exchange/missing", x -> answer(x, 404, "not here"));
		server.createContext("/whole", x -> {
			whole.incrementAndGet();
			answer(x, 200, "the whole file");
		});
		// the same, busy (Retry-After 1 s) every one but each fourth
		server.createContext("/busypart", x -> {
			if (busyPart.incrementAndGet() % 4 != 0)
			{
				busy(x);
				return;
			}
			x.getResponseHeaders().add("Content-Range", "bytes 1-2/4");
			answer(x, 206, "bc");
		});
		server.createContext("/part", x -> {
			x.getResponseHeaders().add("Content-Range", "bytes 1-2/4");
			answer(x, 206, "bc");
		});
		// "abcd"'s last two bytes, asked for as its end (bytes=-2)
		server.createContext("/tail", x -> {
			if (!"bytes=-2".equals(x.getRequestHeaders().getFirst("Range")))
			{
				answer(x, 400, "asked for " + x.getRequestHeaders().getFirst("Range"));
				return;
			}
			x.getResponseHeaders().add("Content-Range", "bytes 2-3/4");
			answer(x, 206, "cd");
		});
		server.createContext("/post", x -> {
			byte[] in = readAll(x.getRequestBody());
			send(x, 200, in);
		});
		// the big text, as the path ends: plain, gzip, zlib (deflate as it should be), raw (bare deflate), empty
		server.createContext("/text/", x -> {
			askedEncoding = String.valueOf(x.getRequestHeaders().getFirst("Accept-Encoding"));
			askedAgent = String.valueOf(x.getRequestHeaders().getFirst("User-Agent"));
			String p = x.getRequestURI().getPath();
			byte[] body = big.getBytes(StandardCharsets.UTF_8);
			String encoding = null;
			if (p.endsWith("gzip"))
			{
				body = gzip(body);
				encoding = "gzip";
			}
			else if (p.endsWith("zlib"))
			{
				body = deflate(body, false);
				encoding = "deflate";
			}
			else if (p.endsWith("raw"))
			{
				body = deflate(body, true);
				encoding = "deflate";
			}
			else if (p.endsWith("empty"))
			{
				body = new byte[0];
				encoding = "deflate";
			}
			if (encoding != null)
				x.getResponseHeaders().add("Content-Encoding", encoding);
			send(x, p.contains("error") ? 500 : 200, body);
		});
	}

	/** Cancelled, isCancelled, check, sleep and what stops it */
	private static void cancelling() throws Exception
	{
		System.out.println("-- cancelling");
		is("Cancelled is a cancel", Web.isCancelled(new Web.Cancelled()));
		is("through ExecutionException (a SwingWorker's get)", Web.isCancelled(new ExecutionException(new Web.Cancelled())));
		is("InterruptedException is a cancel", Web.isCancelled(new InterruptedException()));
		is("caused by InterruptedException", Web.isCancelled(new IOException("x", new InterruptedException())));
		is("InterruptedIOException is a cancel", Web.isCancelled(new InterruptedIOException()));
		is("IOException(\"cancelled\") isn't (the message doesn't count)", !Web.isCancelled(new IOException("cancelled")));
		is("a socket timeout isn't", !Web.isCancelled(new SocketTimeoutException("Read timed out")));
		is("nor caused by one", !Web.isCancelled(new IOException("x", new SocketTimeoutException())));
		is("null isn't", !Web.isCancelled((Throwable) null) && !Web.isCancelled((IOException) null));
		is("describeError(Cancelled): Download cancelled.", Web.describeError(new Web.Cancelled()).equals("Download cancelled."));
		is("check(true) goes on", fail(() -> {
			Web.check(true);
			return null;
		}) == null);
		is("check(false) stops", fail(() -> {
			Web.check(false);
			return null;
		}) instanceof Web.Cancelled);
		long t = System.currentTimeMillis();
		Web.sleep(200);
		is("sleep(200) waits", System.currentTimeMillis() - t >= 190);

		Thread main = Thread.currentThread();
		later(200, Web::cancelAll);
		t = System.currentTimeMillis();
		IOException e = fail(() -> {
			Web.sleep(5000);
			return null;
		});
		long took = System.currentTimeMillis() - t;
		is("cancelAll stops sleep (" + took + " ms)", Web.isCancelled(e) && took < 1500);
		Thread.interrupted();
		later(200, main::interrupt);
		t = System.currentTimeMillis();
		e = fail(() -> {
			Web.sleep(5000);
			return null;
		});
		took = System.currentTimeMillis() - t;
		is("an interrupt stops sleep (" + took + " ms)", e instanceof Web.Cancelled && took < 1500);
		is("and the thread stays interrupted", Thread.interrupted());
	}

	/** each download method: tries, busy answers, posting */
	private static void downloads() throws Exception
	{
		System.out.println("-- downloads");
		busyOnce.set(0);
		long t = System.currentTimeMillis();
		String text = text(() -> Web.get(base + "/busyonce"));
		is("get waits out a busy answer: " + text + " in " + (System.currentTimeMillis() - t) + " ms", "ok".equals(text) && busyOnce.get() == 2);
		Web.clearBusy();
		busyOnce.set(0);
		IOException e = fail(() -> Web.getOnce(base + "/busyonce"));
		is("getOnce doesn't: " + e, Web.tooMany(e) && busyOnce.get() == 1);
		pastBusy();
		busyOnce.set(0);
		long[] told = { 0 };
		text = text(() -> Web.getOnceWaitBusy(base + "/busyonce", (bytes, attempt) -> told[0] = bytes));
		is("getOnceWaitBusy does, telling the bytes as they come (" + told[0] + ")", "ok".equals(text) && busyOnce.get() == 2 && told[0] == 2);
		Web.clearBusy();

		down.set(0);
		t = System.currentTimeMillis();
		e = fail(() -> Web.get(base + "/down"));
		is("get tries HTTP 503 3 times (" + down.get() + ", " + (System.currentTimeMillis() - t) + " ms)", Web.statusCode(e) == 503 && down.get() == 3);
		down.set(0);
		fail(() -> Web.getOnceWaitBusy(base + "/down"));
		is("getOnceWaitBusy once (" + down.get() + ")", down.get() == 1);
		down.set(0);
		fail(() -> Web.post(base + "/down", "a=1", 2, 5, null));
		is("post with 2 tries twice (" + down.get() + ")", down.get() == 2);
		e = fail(() -> Web.get(base + "/code/404"));
		is("HTTP 404 isn't asked for again", Web.statusCode(e) == 404 && Web.isClientError(e));
		is("post sends the form", "data=x".equals(text(() -> Web.post(base + "/post", "data=x"))));
		is("postJson sends JSON", "{\"a\":1}".equals(text(() -> Web.postJson(base + "/post", "{\"a\":1}"))));
		is("getRange gets the part", "bc".equals(text(() -> Web.getRange(base + "/part", 1, 2))));
		is("getTail gets the end, asked for as the end", "cd".equals(text(() -> Web.getTail(base + "/tail", 2))));
	}

	/** exchange: one request, not following redirects, its answer whatever its status */
	private static void exchange() throws Exception
	{
		System.out.println("-- exchange");
		Web.Answer a = Web.exchange(base + "/exchange/redirect", null, null);
		is("a redirect isn't followed: " + a.code + " to " + a.header("location"), a.code == 302 && "/exchange/target".equals(a.header("Location"))
			&& redirectTargets.get() == 0);
		is("its cookies: " + a.headers("set-cookie"), a.headers("Set-Cookie").size() == 2 && a.headers("Set-Cookie").get(0).startsWith("session=abc"));
		is("a header not sent: none", a.header("X-Nothing") == null && a.headers("X-Nothing").isEmpty());
		a = Web.exchange(base + "/exchange/echo", null, java.util.Collections.singletonMap("Cookie", "session=abc"));
		is("a GET sends the headers given: " + Web.text(a.body), Web.text(a.body).equals("GET cookie=session=abc body="));
		a = Web.exchange(base + "/exchange/echo", "username=a%40b.pt&password=x", null);
		is("a form is POSTed: " + Web.text(a.body), Web.text(a.body).equals("POST cookie=null body=username=a%40b.pt&password=x"));
		a = Web.exchange(base + "/exchange/missing", null, null);
		is("an error page comes, not thrown: " + a.code + " " + Web.text(a.body), a.code == 404 && Web.text(a.body).equals("not here"));
		busyOnce.set(0);
		a = Web.exchange(base + "/busyonce", null, null);
		is("a busy answer waited out: " + a.code + " " + Web.text(a.body) + ", busy " + Web.wasBusy(), a.code == 200 && busyOnce.get() == 2 && Web.wasBusy());
		Web.clearBusy();
		IOException[] got = { null };
		long[] took = { 0 };
		Thread w = new Thread(() -> {
			long t0 = System.currentTimeMillis();
			got[0] = fail(() -> Web.exchange(base + "/slow", null, null));
			took[0] = System.currentTimeMillis() - t0;
		});
		w.start();
		Thread.sleep(500);
		w.interrupt();
		w.join();
		is("an interrupt stops it after " + took[0] + " ms", Web.isCancelled(got[0]) && took[0] < 1500);
	}

	/** an interrupt or cancelAll while waiting for the answer disconnects it at once */
	private static void interrupts() throws Exception
	{
		System.out.println("-- stopping a download waiting for its answer (the server takes 10 s)");
		String[] methods = { "get", "getOnce", "post" };
		for (String method : methods)
		{
			long[] took = { 0 };
			IOException[] got = { null };
			Thread w = new Thread(() -> {
				long t0 = System.currentTimeMillis();
				got[0] = fail(() -> method.equals("get") ? Web.get(base + "/slow")
					: method.equals("getOnce") ? Web.getOnce(base + "/slow") : Web.post(base + "/slow", "a=1"));
				took[0] = System.currentTimeMillis() - t0;
			});
			w.start();
			Thread.sleep(500);
			w.interrupt();
			w.join();
			is(method + ": an interrupt stops it after " + took[0] + " ms", Web.isCancelled(got[0]) && took[0] < 1500);
		}
		long[] took = { 0 };
		IOException[] got = { null };
		Thread w = new Thread(() -> {
			long t0 = System.currentTimeMillis();
			got[0] = fail(() -> Web.get(base + "/slow"));
			took[0] = System.currentTimeMillis() - t0;
		});
		w.start();
		Thread.sleep(500);
		Web.cancelAll();
		w.join();
		is("cancelAll stops it after " + took[0] + " ms", Web.isCancelled(got[0]) && took[0] < 1500);

		ExecutorService pool = Executors.newFixedThreadPool(2);
		Future<byte[]> one = pool.submit(() -> Web.get(base + "/slow")), two = pool.submit(() -> Web.get(base + "/slow"));
		Thread.sleep(500);
		long t = System.currentTimeMillis();
		pool.shutdownNow();
		boolean ended = pool.awaitTermination(5, TimeUnit.SECONDS);
		is("a pool's shutdownNow stops both in " + (System.currentTimeMillis() - t) + " ms", ended && one.isDone() && two.isDone() && System.currentTimeMillis() - t < 1500);

		// busy for its Retry-After of 60 s: cancelAll stops the wait
		HttpServer slowBusy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		slowBusy.createContext("/", x -> {
			x.getResponseHeaders().add("Retry-After", "60");
			answer(x, 429, null);
		});
		slowBusy.start();
		later(500, Web::cancelAll);
		t = System.currentTimeMillis();
		IOException e = fail(() -> Web.get("http://127.0.0.1:" + slowBusy.getAddress().getPort() + "/"));
		is("cancelAll stops a 60 s busy wait after " + (System.currentTimeMillis() - t) + " ms", Web.isCancelled(e) && System.currentTimeMillis() - t < 2000);
		slowBusy.stop(0);
		Thread.interrupted();
		Web.clearBusy();

		Thread.sleep(700);
		is("nothing left active: " + Web.activeRequests(), Web.activeRequests() == 0);
		boolean watching = false;
		for (Thread thread : Thread.getAllStackTraces().keySet())
			watching |= thread.getName().equals("Web interrupt watch");
		is("the interrupt watch ends when nothing is active", !watching);
	}

	/** tooSlow: HTTP 502, 503, 504 and timeouts, nothing else */
	private static void tooSlow() throws Exception
	{
		System.out.println("-- tooSlow");
		for (int code : new int[] { 400, 404, 413, 429, 500, 502, 503, 504 })
		{
			IOException e = fail(() -> Web.getOnce(base + "/code/" + code));
			is("HTTP " + code + (code >= 502 ? " is" : " isn't") + " too slow", Web.tooSlow(e) == code >= 502);
		}
		is("a 500 saying it timed out isn't (the message doesn't count)", !Web.tooSlow(fail(() -> Web.getOnce(base + "/timedout"))));
		is("a socket timeout is", Web.tooSlow(new SocketTimeoutException("Read timed out")));
		is("and caused by one", Web.tooSlow(new IOException("x", new SocketTimeoutException())));
		is("a real read timeout is (3 s answer, 1 s to wait)", Web.tooSlow(fail(() -> Web.post(base + "/slow3", "a=1", 1, 1, null))));
		is("a cancel, an unknown host, null aren't",
			!Web.tooSlow(new Web.Cancelled()) && !Web.tooSlow(new UnknownHostException("x")) && !Web.tooSlow(null));
		is("isHttpErrorOrTimeout: HTTP 404 yes, 429 no", Web.isHttpErrorOrTimeout(fail(() -> Web.getOnce(base + "/code/404")))
			&& !Web.isHttpErrorOrTimeout(fail(() -> Web.getOnce(base + "/code/429"))));
	}

	/** a connection that can't be made isn't a slow answer: asking for less won't help */
	private static void connecting() throws Exception
	{
		System.out.println("-- connecting");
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
		try
		{
			String url = "http://127.0.0.1:" + full.getLocalPort() + "/";
			long t = System.currentTimeMillis();
			IOException e = fail(() -> Web.getOnce(url));
			long took = System.currentTimeMillis() - t;
			if (e != null && e.getCause() instanceof SocketTimeoutException)
			{
				is("no connection in time (" + took + " ms): not connected", Web.notConnected(e) && took >= 900 && took < 3000);
				is("not a timeout, not too slow, not an HTTP error or timeout", !Web.isTimeout(e) && !Web.tooSlow(e) && !Web.isHttpErrorOrTimeout(e));
				is("a network error, no status", Web.isNetworkError(e) && Web.statusCode(e) == -1);
				is("describeError: " + Web.describeError(e), Web.describeError(e).equals("Couldn't connect to 127.0.0.1 (no answer in 1 s)."));
				t = System.currentTimeMillis();
				e = fail(() -> Web.get(url));
				took = System.currentTimeMillis() - t;
				is("get tries 3 times (" + took + " ms)", Web.notConnected(e) && took >= 8000);
			}
			else
				// (some systems refuse a connection when the queue is full rather than leave it waiting)
				System.out.println("skipped no connection in time: this system answers a full queue with " + e);
		}
		finally
		{
			for (Socket s : queue)
				s.close();
			full.close();
			Web.connectMs = connect;
		}
		ServerSocket closed = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
		int port = closed.getLocalPort();
		closed.close();
		IOException e = fail(() -> Web.getOnce("http://127.0.0.1:" + port + "/"));
		is("refused: not connected, not too slow: " + Web.describeError(e),
			Web.notConnected(e) && !Web.tooSlow(e) && Web.describeError(e).equals("Connection refused by 127.0.0.1."));
		e = fail(() -> Web.getOnce("http://nowhere.invalid/"));
		is("an unknown host: not connected: " + Web.describeError(e), Web.notConnected(e) && !Web.tooSlow(e) && Web.describeError(e).startsWith("Could not resolve nowhere.invalid."));
		is("a read timeout is still too slow, and connected", Web.tooSlow(fail(() -> Web.post(base + "/slow3", "a=1", 1, 1, null)))
			&& !Web.notConnected(fail(() -> Web.post(base + "/slow3", "a=1", 1, 1, null))));
	}

	/**
	 * a download cancelled while connecting (which can't be stopped): when the
	 * connection then gets through, nothing is sent and it ends at once
	 */
	private static void cancelledConnecting() throws Exception
	{
		System.out.println("-- cancelled while connecting");
		int connect = Web.connectMs;
		Web.connectMs = 8000;
		// a server that doesn't take its connections at first: once its queue is full, the next waits
		ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
		List<Socket> queue = new ArrayList<>();
		for (int i = 0; i < 4; i++)
		{
			Socket s = new Socket();
			try
			{
				s.connect(new InetSocketAddress("127.0.0.1", server.getLocalPort()), 300);
				queue.add(s);
			}
			catch (IOException e)
			{
				s.close();
			}
		}
		List<String> heard = java.util.Collections.synchronizedList(new ArrayList<>());
		try
		{
			long[] took = { 0 };
			IOException[] got = { null };
			Thread w = new Thread(() -> {
				long t0 = System.currentTimeMillis();
				got[0] = fail(() -> Web.post("http://127.0.0.1:" + server.getLocalPort() + "/interpreter", "data=a big query", 1, 30, null));
				took[0] = System.currentTimeMillis() - t0;
			});
			w.start();
			Thread.sleep(300);
			w.interrupt();
			Thread.sleep(300);
			// the server takes its connections now: the one waiting gets through
			for (Socket s : queue)
				s.close();
			Thread taker = new Thread(() -> {
				try
				{
					while (true)
					{
						Socket c = server.accept();
						c.setSoTimeout(2000);
						try
						{
							java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
							String line = r.readLine();
							if (line != null)
								heard.add(line);
						}
						catch (IOException e)
						{
						}
						c.close();
					}
				}
				catch (IOException e)
				{
					// closed
				}
			});
			taker.setDaemon(true);
			taker.start();
			w.join();
			Thread.sleep(500);
			if (Web.notConnected(got[0]) && !Web.isCancelled(got[0]))
				// (some systems refuse a connection when the queue is full rather than leave it waiting)
				System.out.println("skipped cancelled while connecting: this system answers a full queue with " + got[0]);
			else
			{
				is("cancelled while connecting, then connected: cancelled after " + took[0] + " ms", Web.isCancelled(got[0]) && took[0] < 6000);
				is("nothing sent: the server heard " + heard, heard.isEmpty());
			}
		}
		finally
		{
			for (Socket s : queue)
				s.close();
			server.close();
			Web.connectMs = connect;
			Thread.interrupted();
		}
	}

	/** a POST whose connection closes before an answer: Java doesn't send it again by itself */
	private static void postOnce() throws Exception
	{
		System.out.println("-- a POST whose connection closes before an answer");
		ServerSocket server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
		AtomicInteger posts = new AtomicInteger();
		Thread taker = new Thread(() -> {
			try
			{
				while (true)
				{
					Socket c = server.accept();
					c.setSoTimeout(2000);
					try
					{
						java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
						String line = r.readLine();
						if (line != null && line.startsWith("POST"))
							posts.incrementAndGet();
					}
					catch (IOException e)
					{
					}
					// read, and closed without answering
					c.close();
				}
			}
			catch (IOException e)
			{
				// closed
			}
		});
		taker.setDaemon(true);
		taker.start();
		try
		{
			IOException e = fail(() -> Web.post("http://127.0.0.1:" + server.getLocalPort() + "/interpreter", "data=q", 1, 5, null));
			Thread.sleep(300);
			is("one try: sent once (" + posts.get() + "), " + e, e != null && posts.get() == 1);
			is("sun.net.http.retryPost: " + System.getProperty("sun.net.http.retryPost"), "false".equals(System.getProperty("sun.net.http.retryPost")));
		}
		finally
		{
			server.close();
		}
	}

	/** statusCode, describeError and serverSaid through causes; a server without parts; busy messages */
	private static void errors() throws Exception
	{
		System.out.println("-- errors");
		IOException notFound = fail(() -> Web.get(base + "/code/404"));
		is("statusCode through two wrappers", Web.statusCode(new IOException("a", new IOException("b", notFound))) == 404);
		is("a message saying HTTP 404 isn't a 404", Web.statusCode(new IOException("HTTP 404 from somewhere")) == -1);
		is("describeError names the host through a wrapper", Web.describeError(new IOException("x", notFound)).contains("127.0.0.1"));
		is("describeError of another failure: its message", Web.describeError(new IOException("failed: y")).equals("Failed: y"));

		IOException e = fail(() -> Web.get(base + "/wcs"));
		is("serverSaid: [" + Web.serverSaid(e) + "]", Web.serverSaid(e).equals("Subset outside the coverage"));
		is("serverSaid through a wrapper", Web.serverSaid(new IOException("x", e)).equals("Subset outside the coverage"));
		is("the message keeps it: " + e.getMessage(), e.getMessage().equals("HTTP 404 from 127.0.0.1: Subset outside the coverage"));
		is("serverSaid of other failures is empty", Web.serverSaid(new UnknownHostException("x")).isEmpty() && Web.serverSaid(null).isEmpty());

		whole.set(0);
		long t = System.currentTimeMillis();
		e = fail(() -> Web.getRange(base + "/whole", 0, 1));
		is("no parts of files: asked once (" + whole.get() + ", " + (System.currentTimeMillis() - t) + " ms)", whole.get() == 1 && System.currentTimeMillis() - t < 1000);
		is("statusCode 200, " + Web.describeError(e), Web.statusCode(e) == 200 && Web.describeError(e).equals("127.0.0.1 does not support partial file downloads."));
		down.set(0);
		t = System.currentTimeMillis();
		fail(() -> Web.getRange(base + "/down", 0, 1));
		long took = System.currentTimeMillis() - t;
		is("getRange tries HTTP 503 3 times in " + took + " ms, no pause after the last", down.get() == 3 && took < 8000);

		pastBusy();
		e = fail(() -> Web.getOnce(base + "/busy"));
		String d = Web.describeError(e, "the Test service");
		// (the header as the server spells it: Retry-After, or Retry-after)
		is("busy, not waited: " + d, d.startsWith("Rate limit exceeded by the Test service (HTTP 429). Try again in 1s. It said: ")
			&& d.toLowerCase().endsWith("retry-after: 1; " + BUSY_TEXT.toLowerCase()));
		pastBusy();
		busy.set(0);
		t = System.currentTimeMillis();
		e = fail(() -> Web.get(base + "/busy"));
		d = Web.describeError(new IOException("wrapped", e), "the Test service");
		is("busy after waiting (" + busy.get() + " asks, " + (System.currentTimeMillis() - t) + " ms): " + d,
			d.startsWith("The Test service still had too many requests (HTTP 429) after being asked " + busy.get() + " times, waiting in between.")
				&& d.toLowerCase().endsWith("retry-after: 1; " + BUSY_TEXT.toLowerCase()) && busy.get() == 5 && System.currentTimeMillis() - t < 7000);
		is("still too many (HTTP 429)", Web.tooMany(e));
		// a part of a file: as a whole one
		pastBusy();
		t = System.currentTimeMillis();
		String part = text(() -> Web.getRange(base + "/busypart", 1, 2));
		took = System.currentTimeMillis() - t;
		is("getRange busy three times: waited out as the service asks (" + busyPart.get() + " asks, " + took + " ms), and it says so: " + part,
			part.equals("bc") && busyPart.get() == 4 && took >= 2900 && took < 5500 && Web.wasBusy());
		pastBusy();
		busy.set(0);
		e = fail(() -> Web.getRange(base + "/busy", 0, 1));
		is("getRange always busy: gives up after " + busy.get() + " asks, still too many (HTTP 429)", busy.get() == 5 && Web.tooMany(e) && Web.wasBusy());
		// told busy by another download of the host: waited for before asking
		t = System.currentTimeMillis();
		pastBusy();
		fail(() -> Web.getOnce(base + "/busy"));
		t = System.currentTimeMillis();
		part = text(() -> Web.getRange(base + "/part", 1, 2));
		is("getRange of a host just busy: asked (" + (System.currentTimeMillis() - t) + " ms): " + part, part.equals("bc"));
		pastBusy();
	}

	/** wasBusy: this thread's last download only */
	private static void wasBusy() throws Exception
	{
		System.out.println("-- wasBusy");
		busyOnce.set(0);
		Web.getOnceWaitBusy(base + "/busyonce");
		is("busy once, then answered: busy", Web.wasBusy());
		Web.get(base + "/ok");
		is("the next, answered at once: not busy", !Web.wasBusy());
		busyOnce.set(0);
		Web.getOnceWaitBusy(base + "/busyonce");
		Web.getRange(base + "/part", 1, 2);
		is("getRange after a busy one: not busy", !Web.wasBusy());
		pastBusy();
		busyOnce.set(0);
		fail(() -> Web.getOnce(base + "/busyonce"));
		is("turned away, not waiting: busy", Web.wasBusy());
		fail(() -> Web.getOnceWaitBusy(base + "/down"));
		is("HTTP 503: not busy", !Web.wasBusy());
		fail(() -> Web.get("not an address"));
		is("a bad address: not busy", !Web.wasBusy());
		pastBusy();

		busyOnce.set(0);
		Thread other = new Thread(() -> fail(() -> Web.getOnce(base + "/busyonce")));
		other.start();
		other.join();
		Web.clearBusy();
		Web.get(base + "/ok");
		is("another thread turned away, not this one: not busy", !Web.wasBusy());
		pastBusy();
		busyOnce.set(0);
		other = new Thread(() -> fail(() -> Web.getOnceWaitBusy(base + "/busyonce")));
		other.start();
		Thread.sleep(150);
		long t = System.currentTimeMillis();
		Web.get(base + "/ok");
		long took = System.currentTimeMillis() - t;
		other.join();
		is("waited " + took + " ms for the busy time another download was told: busy", Web.wasBusy() && took > 500);
		pastBusy();
	}

	/** answers compressed in transit */
	private static void compression() throws Exception
	{
		System.out.println("-- compressed answers");
		for (String kind : new String[] { "plain", "gzip", "zlib", "raw" })
		{
			String got = text(() -> Web.get(base + "/text/" + kind));
			is(kind + ": " + (got.length() > 60 ? got.length() + " characters" : got), got.equals(big));
		}
		is("asks for gzip only: " + askedEncoding, askedEncoding.equals("gzip"));
		// the services ask for the app named, not a library's default: its name/version and where it is
		String agent = "trackeditor/" + utils.Properties.getInstance().version + " (+" + Web.PROJECT + "; ";
		is("says what's asking: " + askedAgent, askedAgent.startsWith(agent) && askedAgent.endsWith(System.getProperty("java.version") + ")")
			&& Web.PROJECT.equals("https://github.com/IOBYTE/trackeditor"));
		is("an empty deflate answer is empty", "".equals(text(() -> Web.get(base + "/text/empty"))));
		IOException e = fail(() -> Web.getOnce(base + "/text/error-zlib"));
		is("a zlib error answer's text", Web.serverSaid(e).startsWith("elevation 0 elevation 1"));
	}

	/** waits out the server's busy time (1 s) and forgets it */
	private static void pastBusy() throws InterruptedException
	{
		Thread.sleep(1100);
		Web.clearBusy();
	}

	private static void later(long ms, Runnable r)
	{
		Thread t = new Thread(() -> {
			try
			{
				Thread.sleep(ms);
			}
			catch (InterruptedException e)
			{
			}
			r.run();
		});
		t.setDaemon(true);
		t.start();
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

	/** @return the answer as text, or "error ..." */
	private static String text(Call c)
	{
		try
		{
			return Web.text((byte[]) c.run());
		}
		catch (IOException e)
		{
			return "error " + e;
		}
	}

	private static void busy(HttpExchange x) throws IOException
	{
		x.getResponseHeaders().add("Retry-After", "1");
		answer(x, 429, BUSY_TEXT);
	}

	private static void answer(HttpExchange x, int code, String body) throws IOException
	{
		send(x, code, body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8));
	}

	private static void send(HttpExchange x, int code, byte[] body) throws IOException
	{
		// what was sent read first: Java 8's server closes the connection when the
		// request's body is left unread, and Java 8's client then sends the next
		// request on it, which fails before it gets here and uses up a try
		readAll(x.getRequestBody());
		x.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
		if (body.length > 0)
			x.getResponseBody().write(body);
		x.close();
	}

	private static byte[] readAll(InputStream in) throws IOException
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buffer = new byte[4096];
		int n;
		while ((n = in.read(buffer)) > 0)
			out.write(buffer, 0, n);
		return out.toByteArray();
	}

	private static byte[] gzip(byte[] b) throws IOException
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (GZIPOutputStream z = new GZIPOutputStream(out))
		{
			z.write(b);
		}
		return out.toByteArray();
	}

	private static byte[] deflate(byte[] b, boolean bare) throws IOException
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (DeflaterOutputStream z = new DeflaterOutputStream(out, new Deflater(Deflater.DEFAULT_COMPRESSION, bare)))
		{
			z.write(b);
		}
		return out.toByteArray();
	}
}
