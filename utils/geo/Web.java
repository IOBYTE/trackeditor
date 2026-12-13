package utils.geo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Downloads from the map and terrain services, with the user agent they ask
 * apps to send (OpenStreetMap's tile and Overpass policies want one that names
 * the app) and a few tries, as they're busy at times.
 */
public final class Web
{
	private Web()
	{
	}

	public static String userAgent()
	{
		return utils.AppName.get() + " (Speed Dreams, TORCS and CSR track editor; Java " + System.getProperty("java.version") + ")";
	}

	public static byte[] get(String url) throws IOException
	{
		return request(url, null, 3);
	}

	/** @return the answer, telling received as it arrives (null for nothing) */
	public static byte[] get(String url, Received received) throws IOException
	{
		return request(url, null, 3, received);
	}

	/** @return whether a request failed because the server was too slow or busy for it (HTTP 502, 503 or 504, or no answer in time), not because it was wrong */
	public static boolean tooSlow(IOException e)
	{
		String m = e.getMessage() == null ? "" : e.getMessage();
		return m.startsWith("HTTP 502") || m.startsWith("HTTP 503") || m.startsWith("HTTP 504") || e instanceof java.net.SocketTimeoutException
			|| m.toLowerCase(java.util.Locale.ROOT).contains("timed out");
	}

	/**
	 * @return the answer, trying only once, telling received how much has arrived;
	 *         but waiting and asking again while the service says it's had too many
	 *         requests (HTTP 429, see RATE_WAITS): a piece of a large download, which
	 *         is made smaller when the service is too slow for it, not when it's busy
	 */
	public static byte[] getOnce(String url, Received received) throws IOException
	{
		return request(url, null, FORM, 1, READ, received, true);
	}

	/**
	 * @return the answer, as get, but waiting and asking again while the service
	 *         says it's had too many requests (HTTP 429, see RATE_WAITS)
	 */
	public static byte[] getPatiently(String url) throws IOException
	{
		return request(url, null, FORM, 3, READ, null, true);
	}

	/** @return whether a request failed because the service had had too many (HTTP 429), however long it was waited for */
	public static boolean tooMany(IOException e)
	{
		return e instanceof TooMany || e.getMessage() != null && e.getMessage().startsWith("HTTP 429");
	}

	/** what the last "too many requests" answer (HTTP 429) said: its rate limit headers and text */
	private static volatile String	lastBusy	= "";

	/**
	 * @return what the last "too many requests" answer (HTTP 429) said about its
	 *         limit: its Retry-After and rate limit headers, and the start of its
	 *         text; empty when it said nothing
	 */
	public static String lastBusy()
	{
		return lastBusy;
	}

	/** @return the start of an error answer's text, without markup; empty when there's none */
	private static String errorText(HttpURLConnection c)
	{
		try (InputStream in = c.getErrorStream())
		{
			if (in == null)
				return "";
			byte[] buffer = new byte[4096];
			int n = 0, r;
			while (n < buffer.length && (r = in.read(buffer, n, buffer.length - n)) > 0)
				n += r;
			String text = new String(buffer, 0, n, StandardCharsets.UTF_8).replaceAll("(?s)<(script|style)[^>]*>.*?</\\1>", " ")
				.replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
			return text.length() > 300 ? text.substring(0, 300) + "..." : text;
		}
		catch (IOException | RuntimeException e)
		{
			return "";
		}
	}

	/** @return a 429 answer's rate limit headers and the start of its text, without markup */
	private static String busyDetail(HttpURLConnection c)
	{
		StringBuilder s = new StringBuilder();
		for (java.util.Map.Entry<String, java.util.List<String>> h : c.getHeaderFields().entrySet())
		{
			String name = h.getKey();
			if (name == null)
				continue;
			String lower = name.toLowerCase(java.util.Locale.ROOT);
			if (lower.equals("retry-after") || lower.contains("ratelimit") || lower.contains("rate-limit") || lower.contains("quota"))
				s.append(s.length() == 0 ? "" : ", ").append(name).append(": ").append(String.join(" ", h.getValue()));
		}
		try (InputStream in = c.getErrorStream())
		{
			if (in != null)
			{
				byte[] buffer = new byte[4096];
				int n = 0, r;
				while (n < buffer.length && (r = in.read(buffer, n, buffer.length - n)) > 0)
					n += r;
				String text = new String(buffer, 0, n, StandardCharsets.UTF_8).replaceAll("(?s)<(script|style)[^>]*>.*?</\\1>", " ")
					.replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
				if (!text.isEmpty())
					s.append(s.length() == 0 ? "" : "; ").append(text.length() > 300 ? text.substring(0, 300) + "..." : text);
			}
		}
		catch (IOException | RuntimeException e)
		{
			// what it said can't be read: only the headers
		}
		return s.toString();
	}

	/** @return how many "too many requests" answers (HTTP 429) services have sent so far: a download slows down when it goes up */
	public static int busyAnswers()
	{
		return busyAnswers;
	}

	/** @return the answer, trying only once (for map tiles: the map asks again as it's moved) */
	public static byte[] getOnce(String url) throws IOException
	{
		return request(url, null, 1);
	}

	/**
	 * @return bytes first to last (inclusive) of a file, as an HTTP range request
	 *         gets them (a cloud-optimised GeoTIFF read a part at a time, see RemoteTiff)
	 * @throws IOException when the server doesn't send parts of files: it would send the whole
	 */
	public static byte[] getRange(String url, long first, long last) throws IOException
	{
		IOException failed = null;
		for (int attempt = 0; attempt < 3; attempt++)
		{
			if (Thread.currentThread().isInterrupted())
				throw new IOException("cancelled");
			try
			{
				return range(url, first, last);
			}
			catch (IOException e)
			{
				failed = e;
				if (e.getMessage() != null && e.getMessage().startsWith("HTTP 4") && !e.getMessage().startsWith("HTTP 429"))
					throw e;
				try
				{
					Thread.sleep(2000L * (attempt + 1));
				}
				catch (InterruptedException ie)
				{
					Thread.currentThread().interrupt();
					throw new IOException("cancelled");
				}
			}
		}
		throw failed;
	}

	private static byte[] range(String url, long first, long last) throws IOException
	{
		HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
		c.setConnectTimeout(20000);
		c.setReadTimeout(READ);
		c.setRequestProperty("User-Agent", userAgent());
		c.setRequestProperty("Range", "bytes=" + first + "-" + last);
		int code = c.getResponseCode();
		if (code != 206)
		{
			c.disconnect();
			throw new IOException(code == 200 ? new URL(url).getHost() + " doesn't send parts of files" : "HTTP " + code + " from " + new URL(url).getHost());
		}
		InputStream in = c.getInputStream();
		try
		{
			ByteArrayOutputStream bytes = new ByteArrayOutputStream((int) Math.min(Integer.MAX_VALUE, last - first + 1));
			byte[] buffer = new byte[65536];
			int n;
			while ((n = in.read(buffer)) > 0)
				bytes.write(buffer, 0, n);
			return bytes.toByteArray();
		}
		finally
		{
			in.close();
		}
	}

	/** told how much of an answer has arrived */
	public interface Received
	{
		/** @param bytes so far; @param attempt 0 for the first try, 1 for the second... */
		void received(long bytes, int attempt);
	}

	/** @return the answer to a form POST (application/x-www-form-urlencoded) */
	public static byte[] post(String url, String form) throws IOException
	{
		return request(url, form, 3, null);
	}

	/** @return the answer to a form POST, telling received as it arrives */
	public static byte[] post(String url, String form, Received received) throws IOException
	{
		return request(url, form, 3, received);
	}

	/** @return the answer to a form POST, trying that many times */
	public static byte[] post(String url, String form, int tries, Received received) throws IOException
	{
		return request(url, form, tries, received);
	}

	/**
	 * @return the answer to a form POST, trying that many times, each try waiting
	 *         no more than readSeconds for the answer
	 */
	public static byte[] post(String url, String form, int tries, int readSeconds, Received received) throws IOException
	{
		return request(url, form, FORM, tries, readSeconds * 1000, received);
	}

	/** @return the answer to a POST of JSON (application/json) */
	public static byte[] postJson(String url, String json) throws IOException
	{
		return request(url, json, JSON, 3, READ, null);
	}

	public static String text(byte[] bytes)
	{
		return new String(bytes, StandardCharsets.UTF_8);
	}

	private static byte[] request(String url, String form, int tries) throws IOException
	{
		return request(url, form, tries, null);
	}

	private static byte[] request(String url, String form, int tries, Received received) throws IOException
	{
		return request(url, form, FORM, tries, READ, received);
	}

	private static final String	FORM	= "application/x-www-form-urlencoded; charset=UTF-8", JSON = "application/json; charset=UTF-8";
	/** how long a try waits for the answer, ms, unless told */
	private static final int	READ	= 120000;

	/** the most times a request waits for a service that says it's had too many (HTTP 429), and asks again */
	static final int			RATE_WAITS		= 4;
	/** the first wait when the service doesn't say how long (Retry-After), s: doubled each time */
	static final int			FIRST_WAIT		= 30;
	/** the longest wait, s */
	static final int			LONGEST_WAIT	= 300;

	/** when the wait for a busy service (HTTP 429) ends, ms (System.currentTimeMillis), 0 when not waiting */
	private static volatile long	busyUntil;
	/** the "too many requests" answers (HTTP 429) so far */
	private static volatile int		busyAnswers;

	/** @return how many seconds are left of a wait for a busy service (HTTP 429), 0 when not waiting: to show while downloading */
	public static int busySeconds()
	{
		long left = busyUntil - System.currentTimeMillis();
		return left > 0 ? (int) ((left + 999) / 1000) : 0;
	}

	/** A service's "too many requests" (HTTP 429), with how long it said to wait (Retry-After), s, or 0. */
	static final class TooMany extends IOException
	{
		final int	seconds;

		TooMany(String message, int seconds)
		{
			super(message);
			this.seconds = seconds;
		}
	}

	private static byte[] request(String url, String form, String type, int tries, int readMs, Received received) throws IOException
	{
		// a single try is a map tile's: asked again as the map is moved; more, wait for a busy service
		return request(url, form, type, tries, readMs, received, tries > 1);
	}

	/**
	 * @param waitWhenBusy whether a "too many requests" (HTTP 429) is waited out (as
	 *        long as the service says, Retry-After, else FIRST_WAIT s doubling) and
	 *        asked again, up to RATE_WAITS times, apart from the tries
	 */
	private static byte[] request(String url, String form, String type, int tries, int readMs, Received received, boolean waitWhenBusy)
		throws IOException
	{
		IOException last = null;
		int waits = 0;
		for (int attempt = 0; attempt < tries; attempt++)
		{
			if (Thread.currentThread().isInterrupted())
				throw new IOException("cancelled");
			try
			{
				return once(url, form, type, readMs, received, attempt);
			}
			catch (TooMany busy)
			{
				last = busy;
				busyAnswers++;
				if (waitWhenBusy && waits < RATE_WAITS)
				{
					long seconds = Math.min(LONGEST_WAIT, busy.seconds > 0 ? busy.seconds : (long) FIRST_WAIT << waits);
					busyUntil = System.currentTimeMillis() + 1000L * seconds;
					try
					{
						sleep(1000L * seconds);
					}
					finally
					{
						busyUntil = 0;
					}
					waits++;
					// the wait isn't a try
					attempt--;
					continue;
				}
				if (attempt == tries - 1)
					break;
				sleep(2000L * (attempt + 1));
			}
			catch (IOException e)
			{
				last = e;
				// a request the service refused won't do better the next time
				if (e.getMessage() != null && e.getMessage().startsWith("HTTP 4") && !e.getMessage().startsWith("HTTP 429"))
					throw e;
				if (attempt == tries - 1)
					break;
				sleep(2000L * (attempt + 1));
			}
		}
		throw last;
	}

	private static void sleep(long ms) throws IOException
	{
		try
		{
			Thread.sleep(ms);
		}
		catch (InterruptedException ie)
		{
			Thread.currentThread().interrupt();
			throw new IOException("cancelled");
		}
	}

	/** @return the seconds a Retry-After header says (a number of seconds, or an HTTP date), 0 for none */
	static int retryAfter(String header)
	{
		if (header == null || header.trim().isEmpty())
			return 0;
		String h = header.trim();
		try
		{
			return Math.max(0, Integer.parseInt(h));
		}
		catch (NumberFormatException e)
		{
			try
			{
				long when = java.time.ZonedDateTime.parse(h, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli();
				return (int) Math.max(0, (when - System.currentTimeMillis() + 999) / 1000);
			}
			catch (RuntimeException notADate)
			{
				return 0;
			}
		}
	}

	private static byte[] once(String url, String form, String type, int readMs, Received received, int attempt) throws IOException
	{
		HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
		c.setConnectTimeout(20000);
		c.setReadTimeout(readMs);
		c.setRequestProperty("User-Agent", userAgent());
		if (form != null)
		{
			c.setRequestMethod("POST");
			c.setDoOutput(true);
			c.setRequestProperty("Content-Type", type);
			OutputStream out = c.getOutputStream();
			try
			{
				out.write(form.getBytes(StandardCharsets.UTF_8));
			}
			finally
			{
				out.close();
			}
		}
		int code = c.getResponseCode();
		if (code == 429)
		{
			int seconds = retryAfter(c.getHeaderField("Retry-After"));
			lastBusy = busyDetail(c);
			c.disconnect();
			throw new TooMany("HTTP 429 from " + new URL(url).getHost(), seconds);
		}
		if (code != 200)
		{
			// and what the server says went wrong, after (the message still starts "HTTP code")
			String said = errorText(c);
			c.disconnect();
			throw new IOException("HTTP " + code + " from " + new URL(url).getHost() + (said.isEmpty() ? "" : ": " + said));
		}
		InputStream in = c.getInputStream();
		try
		{
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			byte[] buffer = new byte[16384];
			int n;
			if (received != null)
				received.received(0, attempt);
			while ((n = in.read(buffer)) > 0)
			{
				bytes.write(buffer, 0, n);
				if (received != null)
					received.received(bytes.size(), attempt);
			}
			return bytes.toByteArray();
		}
		finally
		{
			in.close();
		}
	}
}
