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

	/** @return the answer, trying only once, telling received how much has arrived */
	public static byte[] getOnce(String url, Received received) throws IOException
	{
		return request(url, null, 1, received);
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

	private static byte[] request(String url, String form, String type, int tries, int readMs, Received received) throws IOException
	{
		IOException last = null;
		for (int attempt = 0; attempt < tries; attempt++)
		{
			if (Thread.currentThread().isInterrupted())
				throw new IOException("cancelled");
			try
			{
				return once(url, form, type, readMs, received, attempt);
			}
			catch (IOException e)
			{
				last = e;
				// a request the service refused won't do better the next time
				if (e.getMessage() != null && e.getMessage().startsWith("HTTP 4") && !e.getMessage().startsWith("HTTP 429"))
					throw e;
				if (attempt == tries - 1)
					break;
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
		throw last;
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
		if (code != 200)
		{
			c.disconnect();
			throw new IOException("HTTP " + code + " from " + new URL(url).getHost());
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
