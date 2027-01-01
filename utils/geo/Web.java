package utils.geo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.io.PushbackInputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import javax.net.ssl.SSLException;

/**
 * Java 8 HTTP utility for downloading map tiles, elevation data, and Overpass API
 * responses. Sends an application-identifying User-Agent header to comply with
 * OpenStreetMap and Overpass usage policies, requests transparent GZIP
 * compression, and automatically retries failed requests with per-host HTTP 429
 * rate-limit tracking and active cancellation.
 */
public final class Web
{
	private static final String		FORM			= "application/x-www-form-urlencoded; charset=UTF-8";
	private static final String		JSON			= "application/json; charset=UTF-8";
	/** How long to wait for a connection, in ms (a test sets it shorter). */
	static int						connectMs		= 20_000;
	private static final int		READ_MS			= 120_000;
	/** How often an interrupted thread's request is looked for, to disconnect it (see watch). */
	private static final int		WATCH_MS		= 200;

	/** Maximum number of HTTP 429 rate-limit waits allowed per request. */
	static final int				RATE_WAITS		= 4;
	/** Initial backoff delay in seconds when an HTTP 429 response omits Retry-After; doubles on each subsequent wait. */
	static final int				FIRST_WAIT		= 30;
	/** Maximum backoff delay in seconds for any single HTTP 429 wait. */
	static final int				LONGEST_WAIT	= 300;

	private static final Pattern	SCRIPT_STYLE	= Pattern.compile("(?s)<(script|style)[^>]*>.*?</\\1>");
	private static final Pattern	HTML_TAG		= Pattern.compile("(?s)<[^>]*>");
	private static final Pattern	WHITESPACE		= Pattern.compile("\\s+");

	static
	{
		// Java sends a POST again by itself when the connection closes before an answer
		// (sun.net.http.retryPost): a query the server was working on would run twice.
		// Web's own tries ask again, with their pause. (Read once, when Java's HTTP client
		// is first used: here, before Web's first download. Unless set on the command line.)
		if (System.getProperty("sun.net.http.retryPost") == null)
			System.setProperty("sun.net.http.retryPost", "false");
	}

	/** Per-host rate-limit state keyed by lower-case host name. */
	private static final ConcurrentHashMap<String, HostRateLimit>	HOST_LIMITS		= new ConcurrentHashMap<>();
	/** Whether each thread's last download found its service busy (see wasBusy). */
	private static final ThreadLocal<Boolean>						LAST_WAS_BUSY		= ThreadLocal.withInitial(() -> Boolean.FALSE);
	/** Most recent HTTP 429 detail across any host (used as fallback when no host is specified). */
	private static volatile String									lastBusyDetail		= "";

	/** Active connections and worker threads currently executing a request, used by {@link #cancelAll()}. */
	private static final Set<ActiveRequest>	ACTIVE_REQUESTS	= ConcurrentHashMap.newKeySet();
	/** Monotonic epoch incremented on each {@link #cancelAll()} call so in-flight retries abort cleanly. */
	private static final AtomicLong			CANCEL_EPOCH	= new AtomicLong();

	private static final class ActiveRequest
	{
		final Thread					thread;
		volatile HttpURLConnection		connection;
		volatile boolean				cancelled;

		ActiveRequest(Thread thread)
		{
			this.thread = thread;
		}

		void abort()
		{
			cancelled = true;
			HttpURLConnection c = connection;
			if (c != null)
			{
				try
				{
					c.disconnect();
				}
				catch (RuntimeException ignored)
				{
				}
			}
			thread.interrupt();
		}
	}

	private static final class HostRateLimit
	{
		final AtomicLong	busyUntil	= new AtomicLong();
		final AtomicInteger	busyAnswers	= new AtomicInteger();
		volatile String		lastBusy	= "";

		void extendCooldown(long untilMs)
		{
			long current;
			do
			{
				current = busyUntil.get();
				if (untilMs <= current)
					return;
			}
			while (!busyUntil.compareAndSet(current, untilMs));
		}

		long remainingMs()
		{
			return busyUntil.get() - System.currentTimeMillis();
		}
	}

	private Web()
	{
	}

	/** Callback interface for tracking incremental download progress. */
	public interface Received
	{
		/**
		 * Called as response data arrives.
		 *
		 * @param bytes   total bytes received so far during the current attempt
		 * @param attempt 0-based retry attempt index (0 on first try, 1 on second, etc.)
		 */
		void received(long bytes, int attempt);
	}

	/**
	 * Immediately aborts all currently in-flight downloads across all threads by
	 * disconnecting their underlying HTTP sockets and interrupting their threads.
	 * Safe to call from UI threads when closing a track or shutting down.
	 */
	public static void cancelAll()
	{
		CANCEL_EPOCH.incrementAndGet();
		for (ActiveRequest req : new ArrayList<>(ACTIVE_REQUESTS))
			req.abort();
	}

	/**
	 * Returns the number of HTTP requests currently in flight, counting those
	 * waiting to ask again (and callers in {@link #sleep(long)}).
	 */
	public static int activeRequests()
	{
		return ACTIVE_REQUESTS.size();
	}

	/**
	 * Where the editor is: in the User-Agent, so a service's operators can see what's
	 * asking and reach its makers (OpenStreetMap's tile policy asks for a contact URL
	 * or email, Overpass for an app that's identified).
	 */
	public static final String	PROJECT	= "https://github.com/IOBYTE/trackeditor";

	/**
	 * Builds the User-Agent header identifying this application, its version and
	 * where it is ({@link #PROJECT}), and the Java runtime: for example
	 * "trackeditor/1.9.5 (+https://github.com/IOBYTE/trackeditor; Speed Dreams, TORCS
	 * and CSR track editor; Java 21.0.13)".
	 */
	public static String userAgent()
	{
		// name/version (+contact; comments), as the services ask
		utils.Properties properties = utils.Properties.getInstance();
		return properties.title + "/" + properties.version + " (+" + PROJECT + "; Speed Dreams, TORCS and CSR track editor; Java "
			+ System.getProperty("java.version") + ")";
	}

	/*
	 * Downloads. Each kind has its own name rather than being chosen by which
	 * parameters are passed:
	 *   get              up to 3 tries, waiting out busy answers (HTTP 429)
	 *   getOnce          one try, not waiting (map tiles: asked for again as the map moves)
	 *   getOnceWaitBusy  one try, waiting out busy answers (a piece asked for in
	 *                    smaller pieces when it's too slow, not when it's busy)
	 *   post, postJson   up to 3 tries (or as many as asked), waiting out busy answers
	 *   getRange         part of a file, up to 3 tries
	 *   exchange         one request not following redirects, its answer whatever its
	 *                    status, with its headers (a sign-in keeping cookies: see Dgt)
	 * Any of them stops at once, with Cancelled, when its thread is interrupted
	 * (a SwingWorker's cancel(true), a pool's shutdownNow()) or on cancelAll().
	 */

	/**
	 * Downloads the resource at the given URL: up to 3 tries, waiting out HTTP 429
	 * (Too Many Requests) answers without counting them as tries.
	 */
	public static byte[] get(String url) throws IOException
	{
		return get(url, null);
	}

	/**
	 * As {@link #get(String)}, telling {@code received} as the answer arrives.
	 *
	 * @param received optional progress listener (may be {@code null})
	 */
	public static byte[] get(String url, Received received) throws IOException
	{
		return request(url, null, FORM, 3, READ_MS, received, true);
	}

	/**
	 * One try, not waiting out HTTP 429 answers: for map tiles, which are asked for
	 * again as the map is panned or zoomed.
	 */
	public static byte[] getOnce(String url) throws IOException
	{
		return request(url, null, FORM, 1, READ_MS, null, false);
	}

	/**
	 * One try, but waiting out HTTP 429 (Too Many Requests) answers: for a large
	 * piece that's asked for in smaller pieces when it's too slow (see
	 * {@link #tooSlow(IOException)}), where asking for the same again would take as long.
	 */
	public static byte[] getOnceWaitBusy(String url) throws IOException
	{
		return getOnceWaitBusy(url, null);
	}

	/**
	 * As {@link #getOnceWaitBusy(String)}, telling {@code received} as the answer arrives.
	 *
	 * @param received optional progress listener (may be {@code null})
	 */
	public static byte[] getOnceWaitBusy(String url, Received received) throws IOException
	{
		return request(url, null, FORM, 1, READ_MS, received, true);
	}

	/**
	 * Sends a URL-encoded form (POST): up to 3 tries, waiting out HTTP 429 answers.
	 */
	public static byte[] post(String url, String form) throws IOException
	{
		return post(url, form, null);
	}

	/**
	 * As {@link #post(String, String)}, telling {@code received} as the answer arrives.
	 *
	 * @param received optional progress listener (may be {@code null})
	 */
	public static byte[] post(String url, String form, Received received) throws IOException
	{
		return request(url, form, FORM, 3, READ_MS, received, true);
	}

	/**
	 * Sends a URL-encoded form (POST) with its own number of tries and time to wait
	 * for each answer, waiting out HTTP 429 answers.
	 *
	 * @param tries       at most this many tries (not counting HTTP 429 waits)
	 * @param readSeconds how long each try waits for the answer
	 * @param received    optional progress listener (may be {@code null})
	 */
	public static byte[] post(String url, String form, int tries, int readSeconds, Received received) throws IOException
	{
		return request(url, form, FORM, tries, readSeconds * 1000, received, true);
	}

	/** Sends JSON (POST): up to 3 tries, waiting out HTTP 429 answers. */
	public static byte[] postJson(String url, String json) throws IOException
	{
		return request(url, json, JSON, 3, READ_MS, null, true);
	}

	/**
	 * One request that doesn't follow redirects, and its answer whatever its status
	 * (a redirect, a page, an error page): for a sign-in that goes from page to page
	 * keeping its cookies (see Dgt). Like getOnceWaitBusy: one try, waiting out busy
	 * answers (HTTP 429), stopped by an interrupt or cancelAll(), NotConnected when no
	 * connection could be made.
	 *
	 * @param form    a URL-encoded form to POST, or null to GET
	 * @param headers more request headers (Cookie, say), or null
	 */
	public static Answer exchange(String url, String form, Map<String, String> headers) throws IOException
	{
		return retrying(url, 1, true, (target, hostState, attempt, startEpoch) -> exchangeOnce(target, hostState, form, headers, startEpoch));
	}

	/** An exchange's answer (see exchange): its status, headers and body, whatever the status. */
	public static final class Answer
	{
		/** the HTTP status: 200, a redirect's 302, ... */
		public final int						code;
		/** the body, uncompressed; empty when there was none */
		public final byte[]						body;
		/** where it was asked */
		public final URL						url;
		private final Map<String, List<String>>	headers	= new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);

		Answer(int code, byte[] body, Map<String, List<String>> headers, URL url)
		{
			this.code = code;
			this.body = body;
			this.url = url;
			for (Map.Entry<String, List<String>> h : headers.entrySet())
				// (the status line comes as a header with no name)
				if (h.getKey() != null)
					this.headers.put(h.getKey(), new ArrayList<>(h.getValue()));
		}

		/** @return the header's first value (Location, say), or null */
		public String header(String name)
		{
			List<String> values = headers.get(name);
			return values == null || values.isEmpty() ? null : values.get(0);
		}

		/** @return all the header's values (Set-Cookie, say): none when it wasn't sent */
		public List<String> headers(String name)
		{
			List<String> values = headers.get(name);
			return values == null ? new ArrayList<>() : new ArrayList<>(values);
		}
	}

	/** Decodes a UTF-8 byte array into a string. */
	public static String text(byte[] bytes)
	{
		return new String(bytes, StandardCharsets.UTF_8);
	}

	/**
	 * Downloads an inclusive byte range {@code [first, last]} using an HTTP Range
	 * request (used for reading tiles from cloud-optimized GeoTIFF files; see
	 * {@code RemoteTiff}): up to 3 tries, waiting out HTTP 429 answers.
	 *
	 * @throws IOException if the server does not support range requests and returns
	 *                     HTTP 200 instead of HTTP 206, or if all 3 attempts fail
	 */
	public static byte[] getRange(String url, long first, long last) throws IOException
	{
		return ranged(url, first + "-" + last, (int) Math.min(Integer.MAX_VALUE, Math.max(0L, last - first + 1)));
	}

	/**
	 * Downloads a file's last bytes, however long the file (an HTTP Range request for
	 * its end: a zip's directory, say): up to 3 tries. A file shorter than that comes
	 * whole.
	 *
	 * @throws IOException as getRange
	 */
	public static byte[] getTail(String url, long bytes) throws IOException
	{
		return ranged(url, "-" + bytes, (int) Math.min(Integer.MAX_VALUE, Math.max(0L, bytes)));
	}

	/** a Range request for the bytes spec says (as the header has it, after "bytes="), up to 3 tries, waiting out busy answers (HTTP 429) as get does */
	private static byte[] ranged(String url, String spec, int expectedSize) throws IOException
	{
		return retrying(url, 3, true, (target, hostState, attempt, startEpoch) -> range(target, hostState, spec, expectedSize, startEpoch));
	}

	/**
	 * Extracts the numeric HTTP status code from an {@link IOException} thrown by this
	 * utility, or one it caused (such as {@code 404}, {@code 429}, or {@code 503}): from
	 * the exception, never its message. Returns {@code -1}
	 * if the failure was not caused by an HTTP status response (e.g., DNS failure,
	 * socket timeout, or cancellation).
	 */
	public static int statusCode(IOException e)
	{
		// this utility's own exceptions, the outermost first (a caller's may wrap one, as its cause)
		for (Throwable c = e; c != null; c = c.getCause() == c ? null : c.getCause())
		{
			if (c instanceof HttpError)
				return ((HttpError) c).statusCode;
			if (c instanceof TooMany)
				return 429;
		}
		return -1;
	}

	/**
	 * The text of the server's error answer, for an HTTP error thrown by this
	 * utility (or one it caused): its HTML tags taken out, at most 300 characters.
	 * A WCS's exception report, say. Empty when there was none, or the failure
	 * wasn't an HTTP error answer.
	 */
	public static String serverSaid(IOException e)
	{
		HttpError error = cause(e, HttpError.class);
		return error == null ? "" : error.detail;
	}

	/**
	 * Checks whether the server was too slow or busy to make the answer: HTTP 502
	 * (Bad Gateway), 503 (Service Unavailable) or 504 (Gateway Timeout), or no
	 * answer in time (see {@link #isTimeout(IOException)}). Asking for less (a smaller
	 * piece) may then work. Not a bad request, a busy answer (HTTP 429, see
	 * {@link #tooMany}), a connection that couldn't be made (see
	 * {@link #notConnected(IOException)}), or a cancel.
	 */
	public static boolean tooSlow(IOException e)
	{
		if (e == null || isCancelled(e))
			return false;
		int code = statusCode(e);
		if (code == 502 || code == 503 || code == 504)
			return true;
		return isTimeout(e);
	}

	/**
	 * Checks whether the exception was caused by HTTP 429 (Too Many Requests) after
	 * exhausting all rate-limit waits.
	 */
	public static boolean tooMany(IOException e)
	{
		return statusCode(e) == 429; // 429 Too Many Requests
	}

	/**
	 * Checks whether the server was connected to but didn't answer in time (a socket
	 * timeout reading the answer). Not a connection that couldn't be made in time:
	 * see {@link #notConnected(IOException)}.
	 */
	public static boolean isTimeout(IOException e)
	{
		if (e == null || isCancelled(e) || notConnected(e))
			return false;
		return cause(e, SocketTimeoutException.class) != null;
	}

	/**
	 * Checks whether no connection to the server could be made: none in time, refused,
	 * an unknown host, a secure connection that failed. Asking for less won't help
	 * (unlike {@link #tooSlow(IOException)}); asking again later may.
	 */
	public static boolean notConnected(IOException e)
	{
		return e != null && !isCancelled(e) && cause(e, NotConnected.class) != null;
	}

	/**
	 * Checks whether a request failed with an HTTP error other than 429,
	 * or timed out.
	 */
	public static boolean isHttpErrorOrTimeout(IOException ex)
	{
	    int status = statusCode(ex);
	    return tooSlow(ex) || (status >= 400 && status < 600 && status != 429);
	}

	/**
	 * Checks whether the exception represents a non-retriable HTTP {@code 4xx} client
	 * error (such as {@code 400 Bad Request}, {@code 401 Unauthorized},
	 * {@code 403 Forbidden}, {@code 404 Not Found}, or {@code 416 Range Not Satisfiable}),
	 * excluding {@code HTTP 429} rate-limit responses.
	 */
	public static boolean isClientError(IOException e)
	{
		int code = statusCode(e);
		return code >= 400 && code < 500 && code != 429;
	}

	/**
	 * Checks whether the exception represents a transient HTTP {@code 5xx} server
	 * error (such as {@code 500 Internal Server Error}, {@code 502 Bad Gateway},
	 * {@code 503 Service Unavailable}, or {@code 504 Gateway Timeout}).
	 */
	public static boolean isServerError(IOException e)
	{
		int code = statusCode(e);
		return code >= 500 && code < 600;
	}

	/**
	 * Checks whether the exception was caused by a transport-level network failure
	 * (such as DNS lookup failure, connection refused, socket reset, or timeout)
	 * where no HTTP status response was received and the request was not cancelled.
	 */
	public static boolean isNetworkError(IOException e)
	{
		return e != null && statusCode(e) == -1 && !isCancelled(e);
	}

	/**
	 * Checks whether the exception was caused by cooperative cancellation
	 * ({@link #cancelAll()}, thread interruption,
	 * or the caller's progress saying stop, see {@link #check(boolean)}) rather than
	 * a network or server error.
	 */
	public static boolean isCancelled(IOException e)
	{
		return isCancelled((Throwable) e);
	}

	/**
	 * Checks whether {@code t}, or anything it was caused by, is a cancel: a
	 * {@link Cancelled}, an interrupt ({@link InterruptedException}, or an
	 * {@link InterruptedIOException} that isn't a socket timeout). Takes what a
	 * SwingWorker's {@code get()} throws ({@code ExecutionException},
	 * {@code InterruptedException}).
	 */
	public static boolean isCancelled(Throwable t)
	{
		for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause())
		{
			if (c instanceof Cancelled || c instanceof InterruptedException)
				return true;
			if (c instanceof InterruptedIOException && !(c instanceof SocketTimeoutException))
				return true;
		}
		return false;
	}

	/**
	 * Stops the download when the caller's progress says so, or the thread was
	 * interrupted. Use: {@code Web.check(progress == null || progress.done(done, of));}
	 *
	 * @param keepGoing false to stop
	 * @throws Cancelled when keepGoing is false or the thread was interrupted
	 */
	public static void check(boolean keepGoing) throws Cancelled
	{
		if (!keepGoing || Thread.currentThread().isInterrupted())
			throw new Cancelled();
	}

	/**
	 * Waits {@code ms} milliseconds between requests (a service's rate, or a pause
	 * before asking again), stopping early on {@link #cancelAll()} or an interrupt.
	 *
	 * @throws Cancelled when stopped
	 */
	public static void sleep(long ms) throws IOException
	{
		sleep(ms, CANCEL_EPOCH.get());
	}

	/**
	 * Formats a concise, human-readable status message suitable for UI error dialogs
	 * or status bars from an {@link IOException} thrown by this utility, naming the
	 * server by its host.
	 */
	public static String describeError(IOException e)
	{
		return describeError(e, null);
	}

	/**
	 * Formats a concise, human-readable status message suitable for UI error dialogs
	 * or status bars, naming the service {@code serviceLabel} (e.g., {@code "the
	 * Environment Agency's service"}) when given, else the server by its host.
	 *
	 * @param e            the {@link IOException} to describe
	 * @param serviceLabel optional explicit display name override (may be {@code null} or blank)
	 */
	public static String describeError(IOException e, String serviceLabel)
	{
		String text = describe(e, serviceLabel);
		// (a sentence starting with the service's name: "the Environment Agency's service ...")
		return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
	}

	private static String describe(IOException e, String serviceLabel)
	{
		if (e == null)
			return "Unknown download error.";
		if (isCancelled(e))
			return "Download cancelled.";

		String host = extractHost(e);
		String explicit = serviceLabel == null ? "" : serviceLabel.trim();
		String resolved = !explicit.isEmpty() ? explicit : host;
		String target = !resolved.isEmpty() ? resolved : "the remote service";
		int code = statusCode(e);

		if (code == 429) // 429 Too Many Requests
		{
			TooMany busy = cause(e, TooMany.class);
			String said = host.isEmpty() ? lastBusy() : lastBusy(host);
			String text;
			if (busy != null && busy.waits > 0)
				text = target + " still had too many requests (HTTP 429) after being asked " + Math.max(busy.answers, busy.waits + 1)
					+ " times, waiting in between. Try again later: its limit can be for everyone asking from your network.";
			else
			{
				int wait = host.isEmpty() ? busySeconds() : busySeconds(host);
				if (wait <= 0 && busy != null)
					wait = busy.seconds;
				text = wait > 0 ? "Rate limit exceeded by " + target + " (HTTP 429). Try again in " + wait + "s."
					: "Rate limit exceeded by " + target + " (HTTP 429). Please wait and try again.";
			}
			return said.isEmpty() ? text : text + " It said: " + said;
		}
		if (code == 400) // HTTP_BAD_REQUEST
			return "Invalid request rejected by " + target + " (HTTP 400).";
		if (code == 401 || code == 403) // HTTP_UNAUTHORIZED HTTP_FORBIDDEN
			return "Access denied by " + target + " (HTTP " + code + ").";
		if (code == 404) // HTTP_NOT_FOUND
			return "Requested data was not found on " + target + " (HTTP 404).";
		if (code == 416) //416 Range Not Satisfiable
			return "Requested file range is out of bounds on " + target + " (HTTP 416).";
		if (cause(e, NoRanges.class) != null)
			return target + " does not support partial file downloads.";
		if (code >= 400 && code < 500)
			return "Request rejected by " + target + " (HTTP " + code + ").";
		if (code == 502 || code == 503 || code == 504)
			return target + " is temporarily overloaded or unavailable (HTTP " + code + ").";
		if (code >= 500 && code < 600)
			return target + " encountered an internal server error (HTTP " + code + ").";

		if (cause(e, CutOff.class) != null)
			return "The download from " + target + " was cut off before all of it came.";

		Throwable root = rootCause(e);
		if (notConnected(e) && root instanceof SocketTimeoutException)
			return "Couldn't connect to " + target + " (no answer in " + (connectMs + 999) / 1000 + " s).";
		if (root instanceof SocketTimeoutException || tooSlow(e))
			return "Connection to " + target + " timed out.";
		if (root instanceof UnknownHostException)
			return "Could not resolve " + target + ". Check your internet connection.";
		if (root instanceof ConnectException)
			return "Connection refused by " + target + ".";
		if (root instanceof NoRouteToHostException)
			return "No network route to " + target + ".";
		if (root instanceof SSLException)
			return "Secure connection (SSL/TLS) to " + target + " failed.";
		if (root instanceof SocketException)
			return "Network connection to " + target + " was interrupted.";

		if (!resolved.isEmpty())
			return "Failed to download data from " + resolved + ".";
		String msg = e.getMessage();
		return (msg == null || msg.trim().isEmpty()) ? "Download failed due to a network error." : msg.trim();
	}

	/**
	 * Returns the Retry-After header, rate-limit headers, and leading response text
	 * from the most recent HTTP 429 error across any host, or an empty string if none occurred.
	 */
	public static String lastBusy()
	{
		return lastBusyDetail;
	}

	/**
	 * Returns the Retry-After header, rate-limit headers, and leading response text
	 * from the most recent HTTP 429 error for the given URL or host name.
	 */
	public static String lastBusy(String urlOrHost)
	{
		HostRateLimit state = HOST_LIMITS.get(normalizeHost(urlOrHost));
		return state == null ? "" : state.lastBusy;
	}

	/**
	 * Whether the calling thread's last download (get, getOnce, getOnceWaitBusy,
	 * post, postJson or getRange) found its service busy: answered HTTP 429 (Too
	 * Many Requests), or waited for a busy time another download was told of to
	 * pass. Whether it then came or failed. Busy answers to other threads'
	 * downloads don't count. Use it to
	 * ask a busy service less often.
	 */
	public static boolean wasBusy()
	{
		return LAST_WAS_BUSY.get();
	}

	/**
	 * Returns the number of HTTP 429 (Too Many Requests) responses received for the
	 * given URL or host name so far.
	 */
	public static int busyAnswers(String urlOrHost)
	{
		HostRateLimit state = HOST_LIMITS.get(normalizeHost(urlOrHost));
		return state == null ? 0 : state.busyAnswers.get();
	}

	/**
	 * Returns the maximum remaining wait seconds across all rate-limited hosts,
	 * or 0 if no host is currently in a cooldown window.
	 */
	public static int busySeconds()
	{
		long maxLeft = 0;
		for (HostRateLimit state : HOST_LIMITS.values())
		{
			long left = state.remainingMs();
			if (left > maxLeft)
				maxLeft = left;
		}
		return maxLeft > 0 ? (int) ((maxLeft + 999) / 1000) : 0;
	}

	/**
	 * Returns the remaining cooldown seconds for the given URL or host name,
	 * or 0 if that specific host is not currently rate-limited.
	 */
	public static int busySeconds(String urlOrHost)
	{
		HostRateLimit state = HOST_LIMITS.get(normalizeHost(urlOrHost));
		if (state == null)
			return 0;
		long left = state.remainingMs();
		return left > 0 ? (int) ((left + 999) / 1000) : 0;
	}

	/**
	 * Resets all stored HTTP 429 rate-limit timers, counters, and error details
	 * across all hosts (useful between track-editing sessions or test runs).
	 */
	public static void clearBusy()
	{
		HOST_LIMITS.clear();
		lastBusyDetail = "";
	}

	/**
	 * Resets stored HTTP 429 rate-limit state for a single URL or host name.
	 */
	public static void clearBusy(String urlOrHost)
	{
		HOST_LIMITS.remove(normalizeHost(urlOrHost));
	}

	private static byte[] range(URL target, HostRateLimit hostState, String spec, int expectedSize, long startEpoch) throws IOException
	{
		ActiveRequest active = register();
		HttpURLConnection c = null;
		boolean keepAlive = false;
		try
		{
			checkCancelled(startEpoch, active);
			// Do not request Accept-Encoding: gzip on byte-range requests so byte offsets remain exact
			c = open(target, READ_MS, false);
			active.connection = c;
			checkCancelled(startEpoch, active);

			c.setRequestProperty("Range", "bytes=" + spec);
			connect(c, target, startEpoch, active);
			int code = c.getResponseCode();
			if (code == 429)
				throw busy(c, target, hostState);
			if (code != 206)
			{
				if (code == 200)
					throw new NoRanges(target.getHost());
				String said = errorText(c);
				throw new HttpError(code, target.getHost(), said);
			}
			long wanted = partLength(c, spec, target.getHost());
			try (InputStream in = decodeResponseStream(c, c.getInputStream()))
			{
				ByteArrayOutputStream bytes = new ByteArrayOutputStream(expectedSize);
				byte[] buffer = new byte[65536];
				int n;
				while ((n = in.read(buffer)) > 0)
				{
					checkCancelled(startEpoch, active);
					bytes.write(buffer, 0, n);
				}
				if (wanted >= 0 && bytes.size() < wanted)
					throw new CutOff(target.getHost(), bytes.size(), wanted);
				whole(c, bytes.size(), target.getHost());
				keepAlive = true;
				return bytes.toByteArray();
			}
		}
		catch (IOException e)
		{
			checkCancelled(startEpoch, active);
			throw e;
		}
		finally
		{
			unregister(active);
			if (c != null && !keepAlive)
				c.disconnect();
		}
	}

	/**
	 * Executes an HTTP request with retry, cancellation, and per-host rate-limit backoff handling.
	 *
	 * @param waitWhenBusy if {@code true}, HTTP 429 responses (or an active cooldown
	 *                     on the target host) trigger a sleep up to {@link #RATE_WAITS}
	 *                     times without consuming a standard retry attempt
	 */
	private static byte[] request(String url, String form, String type, int tries, int readMs, Received received, boolean waitWhenBusy)
		throws IOException
	{
		return retrying(url, tries, waitWhenBusy,
			(target, hostState, attempt, startEpoch) -> once(target, hostState, form, type, readMs, received, attempt, startEpoch));
	}

	/** one try of a request (see retrying) */
	private interface Attempt<T>
	{
		T run(URL target, HostRateLimit hostState, int attempt, long startEpoch) throws IOException;
	}

	/**
	 * Tries up to tries times, the busy answers (HTTP 429) waited out when
	 * waitWhenBusy without counting as tries; stopped by a cancel. See request.
	 */
	private static <T> T retrying(String url, int tries, boolean waitWhenBusy, Attempt<T> once) throws IOException
	{
		LAST_WAS_BUSY.set(false);
		long startEpoch = CANCEL_EPOCH.get();
		URL target = new URL(url);
		HostRateLimit hostState = hostLimit(target);
		IOException last = null;
		int waits = 0, busyCount = 0;

		for (int attempt = 0; attempt < tries; attempt++)
		{
			checkCancelled(startEpoch, null);

			// If another thread already placed this host in a rate-limit cooldown, wait it out first
			if (waitWhenBusy)
			{
				long existingWaitMs = hostState.remainingMs();
				if (existingWaitMs > 0)
				{
					if (waits >= RATE_WAITS)
						throw new TooMany(target.getHost(), (int) ((existingWaitMs + 999) / 1000), waits);
					sleep(existingWaitMs, startEpoch);
					waits++;
					LAST_WAS_BUSY.set(true);
					attempt--;
					continue;
				}
			}

			try
			{
				return once.run(target, hostState, attempt, startEpoch);
			}
			catch (TooMany busy)
			{
				checkCancelled(startEpoch, null);
				last = busy;
				busyCount++;
				LAST_WAS_BUSY.set(true);
				if (waitWhenBusy && waits < RATE_WAITS)
				{
					long seconds = Math.min(LONGEST_WAIT, busy.seconds > 0 ? busy.seconds : (long) FIRST_WAIT << waits);
					long until = System.currentTimeMillis() + 1000L * seconds;
					hostState.extendCooldown(until);
					long waitMs = Math.max(1000L * seconds, hostState.remainingMs());
					sleep(waitMs, startEpoch);
					waits++;
					LAST_WAS_BUSY.set(true);
					// Rate-limit waits do not count against the standard retry limit
					attempt--;
					continue;
				}
				// still busy after waiting RATE_WAITS times: asking again a few seconds on won't do better
				if (waitWhenBusy || attempt == tries - 1)
					break;
				sleep(2000L * (attempt + 1), startEpoch);
			}
			catch (IOException e)
			{
				checkCancelled(startEpoch, null);
				last = e;
				// (a server that doesn't send parts of files won't on asking again)
				if (isClientError(e) || e instanceof NoRanges)
					throw e;
				if (attempt == tries - 1)
					break;
				sleep(2000L * (attempt + 1), startEpoch);
			}
		}
		if (last instanceof TooMany)
		{
			((TooMany) last).waits = waits;
			((TooMany) last).answers = busyCount;
		}
		throw last;
	}

	private static byte[] once(URL target, HostRateLimit hostState, String form, String type, int readMs, Received received, int attempt,
		long startEpoch) throws IOException
	{
		ActiveRequest active = register();
		HttpURLConnection c = null;
		boolean keepAlive = false;
		try
		{
			checkCancelled(startEpoch, active);
			c = open(target, readMs, true);
			active.connection = c;
			checkCancelled(startEpoch, active);

			if (form != null)
			{
				c.setRequestMethod("POST");
				c.setDoOutput(true);
				c.setRequestProperty("Content-Type", type);
			}
			connect(c, target, startEpoch, active);
			if (form != null)
				try (OutputStream out = c.getOutputStream())
				{
					out.write(form.getBytes(StandardCharsets.UTF_8));
				}

			int code = c.getResponseCode();
			if (code == 429)
				throw busy(c, target, hostState);
			if (code != 200)
			{
				// Append a plain-text snippet of the error body while preserving the "HTTP " prefix
				String said = errorText(c);
				throw new HttpError(code, target.getHost(), said);
			}

			try (InputStream in = decodeResponseStream(c, c.getInputStream()))
			{
				byte[] bytes = body(in, received, attempt, startEpoch, active);
				whole(c, bytes.length, target.getHost());
				keepAlive = true;
				return bytes;
			}
		}
		catch (IOException e)
		{
			checkCancelled(startEpoch, active);
			throw e;
		}
		finally
		{
			unregister(active);
			if (c != null && !keepAlive)
				c.disconnect();
		}
	}

	/** one exchange (see exchange): its answer whatever its status, but a busy one (HTTP 429) */
	private static Answer exchangeOnce(URL target, HostRateLimit hostState, String form, Map<String, String> headers, long startEpoch)
		throws IOException
	{
		ActiveRequest active = register();
		HttpURLConnection c = null;
		boolean keepAlive = false;
		try
		{
			checkCancelled(startEpoch, active);
			c = open(target, READ_MS, true);
			active.connection = c;
			c.setInstanceFollowRedirects(false);
			if (headers != null)
				for (Map.Entry<String, String> h : headers.entrySet())
					c.setRequestProperty(h.getKey(), h.getValue());
			if (form != null)
			{
				c.setRequestMethod("POST");
				c.setDoOutput(true);
				c.setRequestProperty("Content-Type", FORM);
			}
			connect(c, target, startEpoch, active);
			if (form != null)
				try (OutputStream out = c.getOutputStream())
				{
					out.write(form.getBytes(StandardCharsets.UTF_8));
				}

			int code = c.getResponseCode();
			if (code == 429)
				throw busy(c, target, hostState);
			InputStream raw = code >= 400 ? c.getErrorStream() : c.getInputStream();
			byte[] bytes = new byte[0];
			if (raw != null)
				try (InputStream in = decodeResponseStream(c, raw))
				{
					bytes = body(in, null, 0, startEpoch, active);
					if (code == 200)
						whole(c, bytes.length, target.getHost());
				}
			keepAlive = true;
			return new Answer(code, bytes, headerFields(c), target);
		}
		catch (IOException e)
		{
			checkCancelled(startEpoch, active);
			throw e;
		}
		finally
		{
			unregister(active);
			if (c != null && !keepAlive)
				c.disconnect();
		}
	}

	/** @return a busy answer's (HTTP 429) exception, its wait and what it said kept for the host */
	private static TooMany busy(HttpURLConnection c, URL target, HostRateLimit hostState)
	{
		int seconds = retryAfter(c.getHeaderField("Retry-After"));
		String detail = busyDetail(c);
		hostState.busyAnswers.incrementAndGet();
		hostState.lastBusy = detail;
		lastBusyDetail = detail;
		return new TooMany(target.getHost(), seconds);
	}

	/** @return the answer's body, stopped by a cancel, telling received (or null) as it comes */
	private static byte[] body(InputStream in, Received received, int attempt, long startEpoch, ActiveRequest active) throws IOException
	{
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		byte[] buffer = new byte[16384];
		int n;
		if (received != null)
			received.received(0, attempt);
		while ((n = in.read(buffer)) > 0)
		{
			checkCancelled(startEpoch, active);
			bytes.write(buffer, 0, n);
			if (received != null)
				received.received(bytes.size(), attempt);
		}
		return bytes.toByteArray();
	}

	/**
	 * Makes sure an answer came whole: Java ends one whose connection was lost before
	 * all its Content-Length bytes came as if that were all of it. (One sent in chunks,
	 * or compressed, says itself when it's cut short.)
	 *
	 * @param c      the connection, its answer read
	 * @param length how many bytes came
	 * @param host   where from
	 * @throws CutOff when fewer came than the answer said
	 */
	private static void whole(HttpURLConnection c, long length, String host) throws CutOff
	{
		String encoding = c.getContentEncoding();
		if (encoding != null && !encoding.trim().isEmpty() && !encoding.trim().equalsIgnoreCase("identity")
			|| c.getHeaderField("Transfer-Encoding") != null)
			return;
		long said = c.getContentLengthLong();
		if (said >= 0 && length < said)
			throw new CutOff(host, length, said);
	}

	/**
	 * How long a part of a file should be: what was asked for, less what's past the
	 * file's end (from Content-Range, "bytes 0-999/5000").
	 *
	 * @param c    the connection, its answer 206
	 * @param spec what was asked for: "0-999", or "-1000" for the last 1000 bytes
	 * @param host where from
	 * @return its length, bytes; -1 when the answer doesn't say where in the file it is
	 * @throws CutOff when the server's part starts elsewhere or ends sooner
	 */
	private static long partLength(HttpURLConnection c, String spec, String host) throws CutOff
	{
		String range = c.getHeaderField("Content-Range");
		java.util.regex.Matcher m = range == null ? null
			: java.util.regex.Pattern.compile("(?i)\\s*bytes\\s+(\\d{1,18})-(\\d{1,18})/(\\d{1,18}|\\*)\\s*").matcher(range);
		if (m == null || !m.matches())
			return -1;
		long from = Long.parseLong(m.group(1)), to = Long.parseLong(m.group(2));
		long total = m.group(3).equals("*") ? -1 : Long.parseLong(m.group(3));
		int dash = spec.indexOf('-');
		long first, last;
		if (dash == 0)
		{
			if (total < 0)
				return to - from + 1;
			first = Math.max(0, total - Long.parseLong(spec.substring(1)));
			last = total - 1;
		}
		else
		{
			first = Long.parseLong(spec.substring(0, dash));
			last = Long.parseLong(spec.substring(dash + 1));
			// (a file whose length isn't said may end sooner)
			last = total < 0 ? Math.min(last, to) : Math.min(last, total - 1);
		}
		if (from != first || to < last)
			throw new CutOff(host, from != first ? 0 : to - from + 1, last - first + 1);
		return last - first + 1;
	}

	/**
	 * The answer, uncompressed when it came compressed (Content-Encoding gzip, or
	 * deflate though it's only gzip that's asked for). "deflate" should be zlib
	 * (RFC 1950: a 2-byte header, then deflate) but some servers send bare deflate:
	 * zlib's header tells them apart. An empty answer stays empty.
	 */
	private static InputStream decodeResponseStream(HttpURLConnection c, InputStream raw) throws IOException
	{
		if (raw == null)
			return null;
		String encoding = c.getContentEncoding();
		if (encoding == null)
			return raw;
		String lower = encoding.trim().toLowerCase(Locale.ROOT);
		boolean gzip = lower.equals("gzip") || lower.equals("x-gzip"), deflate = lower.equals("deflate");
		if (!gzip && !deflate)
			return raw;
		PushbackInputStream in = new PushbackInputStream(raw, 2);
		int b0 = in.read();
		if (b0 < 0)
			return in;
		int b1 = in.read();
		if (b1 >= 0)
			in.unread(b1);
		in.unread(b0);
		if (gzip)
			return new GZIPInputStream(in);
		// zlib: compression method 8 (deflate) in the low 4 bits, and the 2 bytes a multiple of 31
		boolean zlib = b1 >= 0 && (b0 & 0x0f) == 8 && ((b0 << 8) | b1) % 31 == 0;
		return new InflaterInputStream(in, new Inflater(!zlib));
	}

	private static String extractHost(IOException e)
	{
		for (Throwable c = e; c != null; c = c.getCause() == c ? null : c.getCause())
		{
			if (c instanceof HttpError)
				return ((HttpError) c).host;
			if (c instanceof TooMany)
				return ((TooMany) c).host;
			if (c instanceof NotConnected)
				return ((NotConnected) c).host;
			if (c instanceof CutOff)
				return ((CutOff) c).host;
		}
		return "";
	}

	/** @return e, or what it was caused by, that's a kind, or null */
	private static <T extends Throwable> T cause(Throwable e, Class<T> kind)
	{
		for (Throwable c = e; c != null; c = c.getCause() == c ? null : c.getCause())
			if (kind.isInstance(c))
				return kind.cast(c);
		return null;
	}

	private static Throwable rootCause(Throwable t)
	{
		Throwable cur = t;
		while (cur.getCause() != null && cur.getCause() != cur)
			cur = cur.getCause();
		return cur;
	}

	/**
	 * Registers the current thread's request (or wait) as active, so cancelAll(), or
	 * the thread being interrupted (see watch), disconnects it.
	 */
	private static ActiveRequest register()
	{
		ActiveRequest active = new ActiveRequest(Thread.currentThread());
		ACTIVE_REQUESTS.add(active);
		if (watching.compareAndSet(false, true))
		{
			Thread t = new Thread(Web::watch, "Web interrupt watch");
			t.setDaemon(true);
			t.start();
		}
		return active;
	}

	private static void unregister(ActiveRequest active)
	{
		ACTIVE_REQUESTS.remove(active);
	}

	/** whether the watch thread is running */
	private static final AtomicBoolean	watching	= new AtomicBoolean();

	/**
	 * While any request is active: every WATCH_MS, disconnects those whose thread
	 * has been interrupted. An interrupt doesn't stop HttpURLConnection waiting for
	 * an answer (it's noticed only when data comes, or the read times out, up to
	 * READ_MS later); disconnecting does.
	 */
	private static void watch()
	{
		while (true)
		{
			try
			{
				Thread.sleep(WATCH_MS);
			}
			catch (InterruptedException e)
			{
				// (nothing interrupts this thread)
			}
			for (ActiveRequest req : ACTIVE_REQUESTS)
				if (!req.cancelled && req.thread.isInterrupted())
					req.abort();
			if (ACTIVE_REQUESTS.isEmpty())
			{
				watching.set(false);
				// a request registered since: it started a watch, or this one goes on
				if (ACTIVE_REQUESTS.isEmpty() || !watching.compareAndSet(false, true))
					return;
			}
		}
	}

	private static void checkCancelled(long startEpoch, ActiveRequest active) throws IOException
	{
		if ((active != null && active.cancelled)
			|| CANCEL_EPOCH.get() != startEpoch
			|| Thread.currentThread().isInterrupted())
		{
			throw new Cancelled();
		}
	}

	private static HostRateLimit hostLimit(URL target)
	{
		String host = target.getHost() == null ? "" : target.getHost().toLowerCase(Locale.ROOT);
		return HOST_LIMITS.computeIfAbsent(host, k -> new HostRateLimit());
	}

	private static String normalizeHost(String urlOrHost)
	{
		if (urlOrHost == null)
			return "";
		String trimmed = urlOrHost.trim();
		if (trimmed.contains("://"))
		{
			try
			{
				String host = new URL(trimmed).getHost();
				return host == null ? "" : host.toLowerCase(Locale.ROOT);
			}
			catch (MalformedURLException ignored)
			{
				// Fall back to treating input as a raw host string
			}
		}
		int slash = trimmed.indexOf('/');
		String hostOnly = slash >= 0 ? trimmed.substring(0, slash) : trimmed;
		int colon = hostOnly.indexOf(':');
		if (colon >= 0)
			hostOnly = hostOnly.substring(0, colon);
		return hostOnly.toLowerCase(Locale.ROOT);
	}

	/**
	 * Connects, its own step: a connection that can't be made is NotConnected (not a
	 * slow answer: see isTimeout, tooSlow). After the request's method and headers are
	 * set, before its form is sent.
	 */
	private static void connect(HttpURLConnection c, URL target, long startEpoch, ActiveRequest active) throws IOException
	{
		try
		{
			c.connect();
		}
		catch (IOException e)
		{
			checkCancelled(startEpoch, active);
			throw new NotConnected(target.getHost(), e);
		}
		// cancelled while connecting (which can't be stopped): nothing is sent, the
		// connection is closed (not waiting for an answer no one wants)
		checkCancelled(startEpoch, active);
	}

	private static HttpURLConnection open(URL url, int readMs, boolean allowCompression) throws IOException
	{
		HttpURLConnection c = (HttpURLConnection) url.openConnection();
		c.setConnectTimeout(connectMs);
		c.setReadTimeout(readMs);
		c.setRequestProperty("User-Agent", userAgent());
		if (allowCompression)
			// (not deflate: servers differ on what it means, see decodeResponseStream)
			c.setRequestProperty("Accept-Encoding", "gzip");
		return c;
	}

	/**
	 * Waits ms, registered as active while it does, so cancelAll() interrupts the
	 * wait (a busy service's can be minutes) rather than it being seen only when it
	 * ends.
	 */
	private static void sleep(long ms, long startEpoch) throws IOException
	{
		// registered before the check: a cancelAll() between them is then either seen by the check or interrupts the wait
		ActiveRequest active = register();
		try
		{
			checkCancelled(startEpoch, active);
			Thread.sleep(ms);
		}
		catch (InterruptedException ie)
		{
			Thread.currentThread().interrupt();
			throw new Cancelled(ie);
		}
		finally
		{
			unregister(active);
		}
		checkCancelled(startEpoch, active);
	}

	/**
	 * Reads up to 4 KB from an HTTP error stream (decompressing GZIP/Deflate if needed),
	 * strips HTML/script tags, and returns the first 300 characters as plain text.
	 */
	private static String errorText(HttpURLConnection c)
	{
		try (InputStream raw = c.getErrorStream();
			InputStream in = decodeResponseStream(c, raw))
		{
			return readSnippet(in);
		}
		catch (IOException | RuntimeException e)
		{
			return "";
		}
	}

	/**
	 * The headers of a connection's answer in the order the server sent them: each
	 * name (in any case) with its values in that order. getHeaderFields gives the
	 * values of a header sent more than once in reverse order before Java 18
	 * (JDK-8133686), which would have two cookies of one name the wrong way round;
	 * getHeaderField(n) gives them in order on every version.
	 *
	 * @param c the connection, its answer's status read
	 * @return the headers, without the status line
	 */
	static Map<String, List<String>> headerFields(HttpURLConnection c)
	{
		Map<String, List<String>> fields = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		// (the status line first, with no name; neither a name nor a value past the
		// last header; a value can be left out, as an HttpOnly cookie is when a
		// CookieHandler is set)
		for (int i = 0;; i++)
		{
			String name = c.getHeaderFieldKey(i), value = c.getHeaderField(i);
			if (name == null && value == null)
				break;
			if (name != null && value != null)
				fields.computeIfAbsent(name, k -> new ArrayList<>()).add(value);
		}
		return fields;
	}

	/**
	 * Formats all rate-limit headers and the plain-text error body from an HTTP 429
	 * response for logging or user display.
	 */
	private static String busyDetail(HttpURLConnection c)
	{
		StringBuilder s = new StringBuilder();
		for (Map.Entry<String, List<String>> h : headerFields(c).entrySet())
		{
			String name = h.getKey();
			String lower = name.toLowerCase(Locale.ROOT);
			if (lower.equals("retry-after") || lower.contains("ratelimit") || lower.contains("rate-limit") || lower.contains("quota"))
			{
				s.append(s.length() == 0 ? "" : ", ").append(name).append(": ").append(String.join(" ", h.getValue()));
			}
		}
		String text = errorText(c);
		if (!text.isEmpty())
			s.append(s.length() == 0 ? "" : "; ").append(text);
		return s.toString();
	}

	private static String readSnippet(InputStream in) throws IOException
	{
		if (in == null)
			return "";
		byte[] buffer = new byte[4096];
		int n = 0;
		int r;
		while (n < buffer.length && (r = in.read(buffer, n, buffer.length - n)) > 0)
			n += r;
		String text = new String(buffer, 0, n, StandardCharsets.UTF_8);
		text = SCRIPT_STYLE.matcher(text).replaceAll(" ");
		text = HTML_TAG.matcher(text).replaceAll(" ");
		text = WHITESPACE.matcher(text).replaceAll(" ").trim();
		return text.length() > 300 ? text.substring(0, 300) + "..." : text;
	}

	/**
	 * Parses an HTTP {@code Retry-After} header (either an integer number of seconds
	 * or an RFC 1123 HTTP date) into remaining seconds, returning 0 if absent or invalid.
	 */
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
				long when = ZonedDateTime.parse(h, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli();
				return (int) Math.max(0, (when - System.currentTimeMillis() + 999) / 1000);
			}
			catch (RuntimeException notADate)
			{
				return 0;
			}
		}
	}

	/**
	 * Thrown when a download is stopped: by {@link #cancelAll()},
	 * the thread being interrupted, or the caller's progress saying stop (see
	 * {@link #check(boolean)}). Test for it with {@link #isCancelled(Throwable)}, not its message.
	 */
	public static final class Cancelled extends InterruptedIOException
	{
		private static final long serialVersionUID = 1L;

		public Cancelled()
		{
			super("cancelled");
		}

		public Cancelled(Throwable cause)
		{
			super("cancelled");
			initCause(cause);
		}
	}

	/** Exception representing a non-200/206 HTTP status response with its status code and host preserved. */
	static class HttpError extends IOException
	{
		private static final long serialVersionUID = 1L;
		final int		statusCode;
		final String	host;
		/** the text of the server's answer (see errorText), or "" */
		final String	detail;

		HttpError(int statusCode, String host, String detail)
		{
			super("HTTP " + statusCode + " from " + host + (detail == null || detail.isEmpty() ? "" : ": " + detail));
			this.statusCode = statusCode;
			this.host = host == null ? "" : host;
			this.detail = detail == null ? "" : detail;
		}
	}

	/**
	 * Thrown by getRange when the server sends the whole file (HTTP 200) rather than
	 * the part asked for: it doesn't do parts of files, so asking again won't help.
	 */
	static final class NoRanges extends HttpError
	{
		private static final long serialVersionUID = 1L;

		NoRanges(String host)
		{
			super(200, host, "server doesn't send parts of files");
		}
	}

	/** Thrown when only the start of an answer came (the connection was lost): asked for again like any other failure. */
	static final class CutOff extends IOException
	{
		private static final long	serialVersionUID	= 1L;
		final String				host;

		CutOff(String host, long came, long wanted)
		{
			super("the download from " + host + " was cut off: " + came + " of " + wanted + " bytes came");
			this.host = host == null ? "" : host;
		}
	}

	/** Thrown when no connection to the server could be made (see notConnected): its cause says why. */
	static final class NotConnected extends IOException
	{
		private static final long	serialVersionUID	= 1L;
		final String				host;

		NotConnected(String host, IOException cause)
		{
			super("no connection to " + host + (cause.getMessage() == null ? "" : ": " + cause.getMessage()), cause);
			this.host = host == null ? "" : host;
		}
	}

	/** Exception thrown when a server returns HTTP 429, carrying its host and parsed Retry-After duration in seconds. */
	static final class TooMany extends IOException
	{
		private static final long	serialVersionUID = 1L;
		final String				host;
		final int					seconds;
		/** how many times it waited and asked again before giving up (0 when it didn't wait) */
		int							waits;
		/** how many busy answers the request had in all (when it gave up) */
		int							answers;

		TooMany(String host, int seconds)
		{
			this(host, seconds, 0);
		}

		TooMany(String host, int seconds, int waits)
		{
			super("HTTP 429 from " + host);
			this.host = host == null ? "" : host;
			this.seconds = seconds;
			this.waits = waits;
		}
	}
}
