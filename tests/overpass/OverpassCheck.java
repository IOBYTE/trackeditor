package utils.geo;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;

/**
 * Checks how the Overpass downloads (Download raceways, Download features) try
 * again, offline, against servers on this computer standing in for Overpass's:
 * <ul>
 * <li>servers that fail the first few requests (HTTP 503, busy) answer later: the
 * download goes round them again (Raceways.ROUNDS) and gets the answer;</li>
 * <li>servers that refuse the query (HTTP 400) aren't asked again;</li>
 * <li>servers that never answer: given up on after every round, saying what each
 * said.</li>
 * </ul>
 */
public class OverpassCheck
{
	private static int	failed;

	public static void main(String[] args) throws Exception
	{
		Raceways.ROUND_WAIT = 0;
		AtomicInteger asked = new AtomicInteger();
		final int[] busyFor = { 0 }, status = { 503 };
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", x -> {
			int n = asked.incrementAndGet();
			byte[] body = (n <= busyFor[0] ? "busy" : "{\"elements\":[]}").getBytes(StandardCharsets.UTF_8);
			x.sendResponseHeaders(n <= busyFor[0] ? status[0] : 200, body.length);
			try (OutputStream out = x.getResponseBody())
			{
				out.write(body);
			}
		});
		server.start();
		int port = server.getAddress().getPort();
		Raceways.servers = new String[] { "http://127.0.0.1:" + port + "/a", "http://localhost:" + port + "/b", "http://127.0.0.1:" + port + "/c" };
		try
		{
			// busy for the first round (3 servers, 2 tries each) and one more
			busyFor[0] = 7;
			String answer = Raceways.overpass("[out:json];", 5, null);
			check(answer.contains("elements") && asked.get() == 8, "busy the first time round: asked round them again, and answered",
				asked.get() + " requests");

			asked.set(0);
			busyFor[0] = 1000;
			status[0] = 400;
			String why = fails();
			check(why != null && asked.get() == 3, "a query every server refuses: not asked again", asked.get() + " requests: " + why);

			asked.set(0);
			status[0] = 503;
			why = fails();
			check(why != null && asked.get() == Raceways.ROUNDS * 3 * 2 && why.contains("HTTP 503"),
				"never answering: given up after every round, saying what they said", asked.get() + " requests: " + why);
		}
		finally
		{
			server.stop(0);
		}
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/** @return why the download failed, or null when it didn't */
	private static String fails()
	{
		try
		{
			Raceways.overpass("[out:json];", 5, null);
			return null;
		}
		catch (IOException e)
		{
			return e.getMessage();
		}
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
