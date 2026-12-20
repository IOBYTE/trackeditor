package utils.geo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Portugal's Direção-Geral do Território data centre (CDD): its catalogue search,
 * which anyone may use, and its downloads, which need a free account. It has no
 * key for programs, so a download signs in through its sign-in page (Keycloak) the
 * way a browser does, with the e-mail and password the editor asks the user for
 * (login), and keeps the session's cookies for the rest of the run. The password is
 * sent only to the sign-in page's own address on dgterritorio.gov.pt, over https,
 * and kept in memory only. Without the editor's window code (the track checker
 * reaches utils.geo, see utils.check.ImportGuard).
 */
public final class Dgt
{
	/** the catalogue's search (STAC, POST only) */
	public static String	search		= "https://cdd.dgterritorio.gov.pt/dgt-be/v1/search";
	/** where the account is made */
	public static final String	REGISTER	= "https://cdd.dgterritorio.gov.pt";

	/** asks the user for the account: e-mail and password, or null if they won't sign in */
	public interface Login
	{
		/**
		 * @param problem why it's asked again (the last ones were refused), or null
		 * @return { e-mail, password }, or null
		 */
		String[] ask(String problem);

		/** Told the account the DGT has just accepted (to save it, when the user asked to). */
		default void accepted(String email, String password)
		{
		}

		/** @return whether an account is saved on this computer, signed in with without asking */
		default boolean hasSaved()
		{
			return false;
		}
	}

	/** set by the editor's window; null (the track checker, say): no downloads */
	public static volatile Login	login;

	/**
	 * the account this run, once the DGT has accepted it (a file came after signing in
	 * with it): kept only in memory, for the rest of the run, never written anywhere
	 */
	private static volatile String[]	account;
	/** the account given but not accepted yet (signing in with it), or null */
	private static String[]				given;
	/** the session's cookies, by host and name */
	private static final Map<String, Map<String, String>>	cookies	= new HashMap<String, Map<String, String>>();

	private Dgt()
	{
	}

	/** @return the catalogue's answer (GeoJSON) for a collection's items meeting a box (degrees) */
	public static String find(String collection, double west, double south, double east, double north) throws IOException
	{
		String body = String.format(Locale.US, "{\"collections\":[\"%s\"],\"bbox\":[%.7f,%.7f,%.7f,%.7f],\"limit\":200}", collection, west, south,
			east, north);
		return Web.text(Web.postJson(search, body));
	}

	/**
	 * @return the file at a download address (its bytes, a GeoTIFF), signing in on
	 *         the way if the session hasn't; null if the address was spent (each
	 *         answers once): search again for a fresh one
	 */
	public static synchronized byte[] download(String href) throws IOException
	{
		String url = href, method = "GET", form = null;
		boolean signedIn = false;
		for (int hop = 0; hop < 20; hop++)
		{
			HttpURLConnection c = open(url, method, form);
			int code = c.getResponseCode();
			keepCookies(c);
			if (code >= 300 && code < 400)
			{
				String to = c.getHeaderField("Location");
				c.disconnect();
				if (to == null)
					throw new IOException("DGT: a redirect with nowhere to go");
				url = new URL(new URL(url), to).toString();
				if (!url.startsWith("https://"))
					throw new IOException("DGT: a redirect away from https: " + url);
				method = "GET";
				form = null;
				continue;
			}
			byte[] bytes = read(c, code);
			if (code != 200)
				throw new IOException("DGT: HTTP " + code + " from " + new URL(url).getHost() + ": " + shortText(bytes));
			if (bytes.length >= 4 && (bytes[0] == 'I' && bytes[1] == 'I' || bytes[0] == 'M' && bytes[1] == 'M'))
			{
				// signed in with it: the account's kept for the run
				if (signedIn && given != null)
				{
					account = given;
					given = null;
					Login l = login;
					if (l != null)
						l.accepted(account[0], account[1]);
				}
				return bytes;
			}
			String page = Web.text(bytes);
			String action = signInAction(page, url);
			if (action == null)
				// a page, not the file: the address was spent (or the sign-in went back to the site's front page)
				return null;
			if (signedIn)
			{
				// the account was refused: neither kept
				account = null;
				given = null;
				String why = signInError(page);
				String[] again = ask(why == null ? "The e-mail or password was refused." : why);
				form = signInForm(again);
				url = action;
				method = "POST";
				continue;
			}
			String[] using = account != null ? account : given != null ? given : ask(null);
			form = signInForm(using);
			url = action;
			method = "POST";
			signedIn = true;
		}
		throw new IOException("DGT: too many redirects signing in");
	}

	/**
	 * @return whether the account's been given this run (and not refused since): the
	 *         DGT's tiles can then be downloaded without asking the user anything
	 */
	public static boolean hasAccount()
	{
		return account != null;
	}

	/** @return whether it can sign in without asking the user: the account's been accepted this run, or one's saved on this computer */
	public static boolean signsInQuietly()
	{
		Login l = login;
		return account != null || l != null && l.hasSaved();
	}

	/** @return the e-mail of the account given this run (accepted, or being signed in with), for the sign-in dialog; null for none */
	public static String email()
	{
		String[] a = account != null ? account : given;
		return a == null ? null : a[0];
	}

	/** @return the account, asked for (kept for the run once the DGT accepts it) */
	private static String[] ask(String problem) throws IOException
	{
		Login l = login;
		String[] given = l == null ? null : l.ask(problem);
		if (given == null || given[0] == null || given[0].trim().isEmpty() || given[1] == null || given[1].isEmpty())
			throw new IOException("Portugal's LIDAR terrain needs a free DGT account (register at " + REGISTER
				+ "); or choose another elevation source");
		Dgt.given = new String[] { given[0].trim(), given[1] };
		return Dgt.given;
	}

	private static String signInForm(String[] given) throws IOException
	{
		return "username=" + URLEncoder.encode(given[0], "UTF-8") + "&password=" + URLEncoder.encode(given[1], "UTF-8") + "&credentialId=";
	}

	/**
	 * @return the sign-in form's address if the page is DGT's sign-in page (and the
	 *         form posts to its own host, over https), else null
	 */
	static String signInAction(String page, String pageUrl) throws IOException
	{
		if (!page.contains("name=\"password\"") && !page.contains("id=\"password\""))
			return null;
		Matcher m = Pattern.compile("<form[^>]*\\baction=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE).matcher(page);
		while (m.find())
		{
			String action = m.group(1).replace("&amp;", "&");
			URL to = new URL(new URL(pageUrl), action);
			if ("https".equals(to.getProtocol()) && to.getHost().endsWith("dgterritorio.gov.pt") && to.getPath().contains("login-actions"))
				return to.toString();
		}
		return null;
	}

	/** @return the sign-in page's message (a refused password, say), or null */
	static String signInError(String page)
	{
		Matcher m = Pattern.compile("(?s)<span[^>]*(?:input-error|kc-feedback-text|alert-error)[^>]*>(.*?)</span>").matcher(page);
		if (!m.find())
			return null;
		String text = m.group(1).replaceAll("(?s)<[^>]*>", " ").replace("&#39;", "'").replace("&amp;", "&").replaceAll("\\s+", " ").trim();
		return text.isEmpty() ? null : text;
	}

	private static HttpURLConnection open(String url, String method, String form) throws IOException
	{
		URL u = new URL(url);
		HttpURLConnection c = (HttpURLConnection) u.openConnection();
		c.setInstanceFollowRedirects(false);
		c.setConnectTimeout(30000);
		c.setReadTimeout(120000);
		c.setRequestMethod(method);
		c.setRequestProperty("User-Agent", Web.userAgent());
		String cookie = cookieHeader(u.getHost());
		if (cookie != null)
			c.setRequestProperty("Cookie", cookie);
		if (form != null)
		{
			c.setDoOutput(true);
			c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
			byte[] body = form.getBytes(StandardCharsets.UTF_8);
			try (OutputStream out = c.getOutputStream())
			{
				out.write(body);
			}
		}
		return c;
	}

	private static byte[] read(HttpURLConnection c, int code) throws IOException
	{
		try (InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream())
		{
			if (in == null)
				return new byte[0];
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buffer = new byte[65536];
			for (int n; (n = in.read(buffer)) > 0;)
				out.write(buffer, 0, n);
			return out.toByteArray();
		}
		finally
		{
			c.disconnect();
		}
	}

	private static String shortText(byte[] bytes)
	{
		String text = Web.text(bytes).replaceAll("(?s)<style.*?</style>", " ").replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
		return text.length() > 300 ? text.substring(0, 300) + "..." : text;
	}

	/** keeps the cookies a response sets, for its host (and its domain's other hosts where it says) */
	private static synchronized void keepCookies(HttpURLConnection c)
	{
		String host = c.getURL().getHost();
		for (Map.Entry<String, List<String>> header : c.getHeaderFields().entrySet())
		{
			if (header.getKey() == null || !header.getKey().equalsIgnoreCase("Set-Cookie"))
				continue;
			for (String value : header.getValue())
			{
				String[] parts = value.split(";");
				int eq = parts[0].indexOf('=');
				if (eq <= 0)
					continue;
				String name = parts[0].substring(0, eq).trim(), v = parts[0].substring(eq + 1).trim();
				Map<String, String> jar = cookies.get(host);
				if (jar == null)
					cookies.put(host, jar = new HashMap<String, String>());
				boolean expired = value.toLowerCase(Locale.ROOT).contains("max-age=0") || value.contains("1970");
				if (expired)
					jar.remove(name);
				else
					jar.put(name, v);
			}
		}
	}

	private static synchronized String cookieHeader(String host)
	{
		Map<String, String> jar = cookies.get(host);
		if (jar == null || jar.isEmpty())
			return null;
		StringBuilder s = new StringBuilder();
		for (Map.Entry<String, String> e : jar.entrySet())
			s.append(s.length() > 0 ? "; " : "").append(e.getKey()).append('=').append(e.getValue());
		return s.toString();
	}
}
