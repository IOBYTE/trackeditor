package utils.geo;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Checks downloads that end too soon (Web) and GeoTIFFs cut short (GeoTiff,
 * RemoteTiff), offline, against a server on this computer that says what it's going to
 * send and stops before it has:
 * <ul>
 * <li>an answer shorter than its Content-Length, or than the part of a file asked for,
 * is asked for again; the download fails, saying so, when it's always cut off;</li>
 * <li>parts that end at the file's end, and answers with no length or in chunks, are
 * taken;</li>
 * <li>a GeoTIFF cut at any length is an IOException and nothing else.</li>
 * </ul>
 * Usage: CutShortCheck (no arguments)
 */
public class CutShortCheck
{
	private static int					failed;
	/** the file the server has */
	private static byte[]				file	= new byte[5000];
	/** how many of the next answers are cut off, and how many there were */
	private static final AtomicInteger	cuts	= new AtomicInteger(), answers = new AtomicInteger();

	/** answers one request: /file (whole or a part), /short (a part shorter than asked for, said so), /nolength, /chunks */
	private static void answer(Socket s) throws IOException
	{
		BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
		String request = in.readLine(), range = null;
		if (request == null)
			return;
		for (String l; (l = in.readLine()) != null && !l.isEmpty();)
			if (l.toLowerCase().startsWith("range: bytes="))
				range = l.substring(13).trim();
		answers.incrementAndGet();
		String path = request.split(" ")[1], head = "HTTP/1.1 200 OK\r\n";
		byte[] body = file;
		if (range != null)
		{
			int dash = range.indexOf('-'), first, last = file.length - 1;
			if (dash == 0)
				first = Math.max(0, file.length - Integer.parseInt(range.substring(1)));
			else
			{
				first = Integer.parseInt(range.substring(0, dash));
				last = Math.min(last, Integer.parseInt(range.substring(dash + 1)));
			}
			if (first > last)
			{
				// past the file's end
				s.getOutputStream().write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
				return;
			}
			if (path.equals("/short"))
				last = first + (last - first) / 2;
			body = Arrays.copyOfRange(file, first, last + 1);
			head = "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes " + first + "-" + last + "/" + file.length + "\r\n";
		}
		OutputStream o = s.getOutputStream();
		if (path.equals("/chunks"))
		{
			o.write((head + "Transfer-Encoding: chunked\r\nConnection: close\r\n\r\n" + Integer.toHexString(body.length) + "\r\n").getBytes(StandardCharsets.US_ASCII));
			o.write(body);
			o.write("\r\n0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
		}
		else
		{
			o.write((head + (path.equals("/nolength") ? "" : "Content-Length: " + body.length + "\r\n") + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
			o.write(body, 0, cuts.getAndDecrement() > 0 ? body.length * 2 / 5 : body.length);
		}
		o.flush();
		s.shutdownOutput();
	}

	/** a download */
	private interface Get
	{
		byte[] get() throws IOException;
	}

	/** a download, the first few answers cut off: what came of it, "whole" when it's the bytes wanted, and how many answers it took */
	private static String of(Get get, int cut, byte[] wanted)
	{
		cuts.set(cut);
		answers.set(0);
		String came;
		try
		{
			byte[] b = get.get();
			came = Arrays.equals(b, wanted) ? "whole" : b.length + " of " + wanted.length + " bytes taken";
		}
		catch (IOException e)
		{
			came = Web.describeError(e);
		}
		return came + ", answers " + answers.get();
	}

	public static void main(String[] args) throws Exception
	{
		for (int i = 0; i < file.length; i++)
			file[i] = (byte) (i * 31 + i / 256);
		ServerSocket server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
		Thread t = new Thread(() -> {
			while (!server.isClosed())
				try (Socket s = server.accept())
				{
					answer(s);
				}
				catch (IOException e)
				{
					// the next one
				}
		});
		t.setDaemon(true);
		t.start();
		String at = "http://127.0.0.1:" + server.getLocalPort();
		byte[] part = Arrays.copyOfRange(file, 100, 1100), end = Arrays.copyOfRange(file, 4500, 5000);

		is("a file cut off once: asked for again", of(() -> Web.get(at + "/file"), 1, file), "whole, answers 2");
		is("always cut off: it fails, and says so", of(() -> Web.get(at + "/file"), 9, file), "The download from 127.0.0.1 was cut off before all of it came., answers 3");
		is("a part of a file cut off once: asked for again", of(() -> Web.getRange(at + "/file", 100, 1099), 1, part), "whole, answers 2");
		is("a file's end cut off once: asked for again", of(() -> Web.getTail(at + "/file", 500), 1, end), "whole, answers 2");
		is("a server that sends less than the part asked for, and says so: it fails", of(() -> Web.getRange(at + "/short", 100, 1099), 0, part),
			"The download from 127.0.0.1 was cut off before all of it came., answers 3");
		is("a sign-in's answer cut off (asked for once only): it fails", of(() -> Web.exchange(at + "/file", null, null).body, 1, file),
			"The download from 127.0.0.1 was cut off before all of it came., answers 1");
		// what's short for a reason, or doesn't say
		is("a part that ends at the file's end, sooner than asked: taken", of(() -> Web.getRange(at + "/file", 4500, 9999), 0, end), "whole, answers 1");
		is("the last bytes of a file shorter than that: all of it", of(() -> Web.getTail(at + "/file", 65536), 0, file), "whole, answers 1");
		is("an answer that doesn't say how long it is: taken", of(() -> Web.get(at + "/nolength"), 0, file), "whole, answers 1");
		is("an answer in chunks: taken", of(() -> Web.get(at + "/chunks"), 0, file), "whole, answers 1");

		// GeoTIFFs cut at every length up to the pixels, then here and there
		byte[] tiff = EmiliaRomagnaCheck.tiff(12.68, 43.96, 12.69, 43.97, 60, 50);
		int whole = 0, io = 0, other = 0;
		String kind = "";
		for (int n = 0; n < tiff.length; n += n < 600 ? 1 : 97)
			try
			{
				GeoTiff.read(Arrays.copyOf(tiff, n));
				whole++;
			}
			catch (IOException e)
			{
				io++;
			}
			catch (RuntimeException e)
			{
				other++;
				kind = ", " + e.getClass().getSimpleName();
			}
		check(whole == 0 && other == 0 && GeoTiff.read(tiff).width == 60, "a GeoTIFF cut at any length: an IOException", io + " so, " + other + " another kind" + kind + ", " + whole + " read");

		// a count in its directory damaged: nothing that long made room for
		byte[] damaged = tiff.clone();
		// (the 11th entry, the pixel scale: how many)
		java.nio.ByteBuffer.wrap(damaged).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(8 + 2 + 10 * 12 + 4, 0x3fffffff);
		String said;
		try
		{
			GeoTiff.read(damaged);
			said = "read";
		}
		catch (IOException e)
		{
			said = "IOException";
		}
		catch (RuntimeException | OutOfMemoryError e)
		{
			said = e.toString();
		}
		is("a GeoTIFF with a damaged count", said, "IOException");

		// one read a part at a time, its file cut short on the server
		io = other = 0;
		kind = "";
		for (int n = 17; n < 600; n += 13)
		{
			file = Arrays.copyOf(tiff, n);
			try
			{
				RemoteTiff.open(at + "/file");
			}
			catch (IOException e)
			{
				io++;
			}
			catch (RuntimeException e)
			{
				other++;
				kind = ", " + e.getClass().getSimpleName();
			}
		}
		check(other == 0 && io > 0, "one read a part at a time, cut short on its server: an IOException", io + " so, " + other + " another kind" + kind);

		server.close();
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	private static void is(String what, String got, String wanted)
	{
		check(got.equals(wanted), what, got);
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
