package utils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;

/**
 * An account (e-mail and password) saved on this computer when the user asks for it,
 * the password in the system's own protected storage:
 * <ul>
 * <li>Windows: encrypted for the user's Windows account (DPAPI, through PowerShell's
 * ConvertFrom-SecureString), kept in the preferences: only that account on this
 * computer can decrypt it</li>
 * <li>macOS: the login keychain (security)</li>
 * <li>Linux: the desktop's keyring (secret-tool, libsecret)</li>
 * </ul>
 * The e-mail is kept in the preferences. The password is passed to those tools on
 * their standard input, never on a command line, and kept as base64 of its UTF-8
 * (no quoting to get wrong). Where none of them works it can't be saved (available).
 */
public final class SavedLogin
{
	/** how long one of the tools may take, s */
	private static final long	WAIT	= 30;

	private final Preferences	preferences;
	/** the service the account is for, as the keychain or keyring names it, and the preferences' keys start */
	private final String		service;

	/**
	 * @param preferences where the e-mail (and on Windows the encrypted password) is kept
	 * @param service what the account is for, a word: "DgtAccount"
	 */
	public SavedLogin(Preferences preferences, String service)
	{
		this.preferences = preferences;
		this.service = service;
	}

	private enum Store
	{
		WINDOWS, MAC, LINUX, NONE
	}

	private static Store store()
	{
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		return os.startsWith("windows") ? Store.WINDOWS : os.contains("mac") ? Store.MAC : os.contains("linux") ? Store.LINUX : Store.NONE;
	}

	/** whether a password could be saved: the system's store's tool is there (checked once) */
	private static Boolean	available;

	/** @return whether this computer has protected storage the password can be saved in */
	public static synchronized boolean available()
	{
		if (available == null)
		{
			switch (store())
			{
			case WINDOWS:
				available = run(null, "powershell", "-NoProfile", "-NonInteractive", "-Command", "exit 0") != null;
				break;
			case MAC:
				available = run(null, "security", "help") != null || run(null, "/usr/bin/security", "list-keychains") != null;
				break;
			case LINUX:
				available = run(null, "secret-tool", "--version") != null;
				break;
			default:
				available = false;
			}
		}
		return available;
	}

	/** @return the system's store, in words, for the dialogs */
	public static String where()
	{
		switch (store())
		{
		case WINDOWS:
			return "encrypted for your Windows account (only it can read it, on this computer)";
		case MAC:
			return "in your login keychain";
		case LINUX:
			return "in your desktop's keyring";
		default:
			return "nowhere (this computer has no protected storage the editor can use)";
		}
	}

	/** @return the e-mail saved, or null */
	public String email()
	{
		String e = preferences.get(service + ".email", null);
		return e == null || e.isEmpty() ? null : e;
	}

	/** @return whether an account is saved */
	public boolean saved()
	{
		return email() != null;
	}

	/** @return { e-mail, password } as saved, or null when none is or it can't be read */
	public String[] load()
	{
		String email = email();
		if (email == null || !available())
			return null;
		String encoded = null;
		switch (store())
		{
		case WINDOWS:
			String blob = preferences.get(service + ".password", null);
			if (blob == null)
				return null;
			encoded = run(blob + "\n", "powershell", "-NoProfile", "-NonInteractive", "-Command",
				"$s = ConvertTo-SecureString ([Console]::In.ReadLine()); "
					+ "$b = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($s); "
					+ "try { [Console]::Out.Write([Runtime.InteropServices.Marshal]::PtrToStringBSTR($b)) } "
					+ "finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($b) }");
			break;
		case MAC:
			encoded = run(null, "security", "find-generic-password", "-s", service, "-a", email, "-w");
			break;
		case LINUX:
			encoded = run(null, "secret-tool", "lookup", "service", service, "account", email);
			break;
		default:
			return null;
		}
		String password = decode(encoded);
		return password == null || password.isEmpty() ? null : new String[] { email, password };
	}

	/** @return whether the account was saved */
	public boolean save(String email, String password)
	{
		if (email == null || email.isEmpty() || password == null || password.isEmpty() || !available())
			return false;
		String encoded = Base64.getEncoder().encodeToString(password.getBytes(StandardCharsets.UTF_8));
		String previous = email();
		boolean ok;
		switch (store())
		{
		case WINDOWS:
			String blob = run(encoded + "\n", "powershell", "-NoProfile", "-NonInteractive", "-Command",
				"ConvertTo-SecureString ([Console]::In.ReadLine()) -AsPlainText -Force | ConvertFrom-SecureString");
			ok = blob != null && !blob.trim().isEmpty();
			if (ok)
				preferences.put(service + ".password", blob.trim());
			break;
		case MAC:
			// (security's interactive mode reads the command from standard input; base64 needs no quoting)
			ok = run("add-generic-password -U -s \"" + service + "\" -a \"" + quoted(email) + "\" -w \"" + encoded + "\"\n", "security", "-i") != null;
			break;
		case LINUX:
			ok = run(encoded, "secret-tool", "store", "--label=Track editor: " + service, "service", service, "account", email) != null;
			break;
		default:
			ok = false;
		}
		if (!ok)
			return false;
		// (another e-mail's password saved before: gone)
		if (previous != null && !previous.equals(email))
			forgetPassword(previous);
		preferences.put(service + ".email", email);
		flush();
		return true;
	}

	/** Takes the saved account out, the password from the system's store too. */
	public void forget()
	{
		String email = email();
		if (email != null)
			forgetPassword(email);
		preferences.remove(service + ".email");
		preferences.remove(service + ".password");
		flush();
	}

	private void forgetPassword(String email)
	{
		switch (store())
		{
		case WINDOWS:
			preferences.remove(service + ".password");
			break;
		case MAC:
			run(null, "security", "delete-generic-password", "-s", service, "-a", email);
			break;
		case LINUX:
			run(null, "secret-tool", "clear", "service", service, "account", email);
			break;
		default:
		}
	}

	private void flush()
	{
		try
		{
			preferences.flush();
		}
		catch (java.util.prefs.BackingStoreException e)
		{
			// kept when the preferences are next written
		}
	}

	/** @return the password from its base64, or null */
	private static String decode(String encoded)
	{
		if (encoded == null)
			return null;
		try
		{
			return new String(Base64.getDecoder().decode(encoded.trim()), StandardCharsets.UTF_8);
		}
		catch (IllegalArgumentException e)
		{
			return null;
		}
	}

	/** @return s with what ends a quoted string in security's interactive mode escaped */
	private static String quoted(String s)
	{
		return s.replace("\\", "\\\\").replace("\"", "\\\"");
	}

	/**
	 * Runs a tool, the input (when there is one) on its standard input.
	 *
	 * @return what it wrote, or null when it failed (not there, a non-zero exit, too long)
	 */
	private static String run(String input, String... command)
	{
		List<String> c = new ArrayList<String>();
		for (String s : command)
			c.add(s);
		Process p;
		try
		{
			p = new ProcessBuilder(c).redirectErrorStream(false).start();
		}
		catch (IOException e)
		{
			return null;
		}
		try
		{
			try (OutputStream in = p.getOutputStream())
			{
				if (input != null)
					in.write(input.getBytes(StandardCharsets.UTF_8));
			}
			// (read while it runs; its errors drained so it can't block on them)
			final ByteArrayOutputStream out = new ByteArrayOutputStream();
			Thread reader = drain(p.getInputStream(), out);
			Thread errors = drain(p.getErrorStream(), new ByteArrayOutputStream());
			if (!p.waitFor(WAIT, TimeUnit.SECONDS))
			{
				p.destroyForcibly();
				return null;
			}
			reader.join(2000);
			errors.join(2000);
			return p.exitValue() == 0 ? new String(out.toByteArray(), StandardCharsets.UTF_8) : null;
		}
		catch (IOException e)
		{
			p.destroyForcibly();
			return null;
		}
		catch (InterruptedException e)
		{
			p.destroyForcibly();
			Thread.currentThread().interrupt();
			return null;
		}
	}

	private static Thread drain(final InputStream from, final ByteArrayOutputStream to)
	{
		Thread t = new Thread(() -> {
			byte[] b = new byte[4096];
			try
			{
				for (int n; (n = from.read(b)) > 0;)
					to.write(b, 0, n);
			}
			catch (IOException e)
			{
				// it ended
			}
		}, "SavedLogin output");
		t.setDaemon(true);
		t.start();
		return t;
	}
}
