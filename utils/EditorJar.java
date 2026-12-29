/*
 *   EditorJar.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/**
 * Where the editor's classes are (its jar, or a class folder), and which build they
 * are (stamp): for the editor, the checker and the import command alike, none of
 * which need the editor's window for it. A jar built with CMake has its build stamp
 * in its manifest (cmake/stamp.cmake); run from a class folder (Eclipse) the stamp
 * is worked out from the classes and the sources next to them.
 */
public final class EditorJar
{
	/** the build stamp's attributes in the manifest (cmake/stamp.cmake) */
	static final String		TIME		= "Build-Time", HOST = "Build-Host", COMMIT = "Build-Commit", CHANGES = "Build-Changes",
		SOURCES = "Build-Sources";
	/** what the stamp says of what isn't known */
	static final String		NOT_KNOWN	= "not known";
	/** how many hex digits of the sources' SHA-256 the stamp keeps (as cmake/stamp.cmake does) */
	static final int		DIGITS		= 16;
	/** how long Git may take to say what's changed, s */
	private static final int	GIT_WAIT	= 10;

	/** the stamp, once it's worked out (stamp) */
	private static Stamp		stamp;

	/** None are made: file, stamp and the like are all there is. */
	private EditorJar()
	{
	}

	/**
	 * The jar or class folder the editor runs from.
	 *
	 * @return the editor's jar when it's run from one (java -jar, or the jar alone on
	 *         the class path), else where its classes are
	 */
	public static File file()
	{
		String classPath = System.getProperty("java.class.path", "");
		File given = new File(classPath);
		if (!classPath.isEmpty() && !classPath.contains(File.pathSeparator) && given.isFile())
			return given;
		java.net.URL location = EditorJar.class.getProtectionDomain().getCodeSource().getLocation();
		try
		{
			return new File(location.toURI());
		}
		catch (Exception e)
		{
			try
			{
				return new File(java.net.URLDecoder.decode(location.getPath(), "UTF-8"));
			}
			catch (Exception e2)
			{
				return new File(location.getPath());
			}
		}
	}

	/**
	 * When the editor was built, to tell one build from another: its jar's Build-Time,
	 * else when the jar was last written (a jar from before the stamp), or when its
	 * classes were last compiled (a class folder).
	 *
	 * @return the time (ISO 8601, UTC, to the second), or null when it can't be read
	 */
	public static String created()
	{
		return stamp().time;
	}

	/**
	 * The editor and its build, for a report's heading and the settings an import
	 * keeps: its version, then its build stamp (Stamp.line).
	 *
	 * @return like 1.9.5, sources 9b1e4d2c0a11c3f0, built 2026-12-29T14:05:12Z on
	 *         BOB-PC from commit 3f2a9c1e7b04 with 3 changed files, jar
	 *         C:\Users\Bob\trackeditor\trackeditor.jar
	 */
	public static String editor()
	{
		return Properties.getInstance().version + ", " + stamp().line();
	}

	/**
	 * Starts working out the stamp when the editor runs from a class folder, so it
	 * describes the sources as they were when the editor started (they may be edited
	 * while it runs); from a jar there's nothing to work out.
	 */
	public static void startStamp()
	{
		if (!file().isDirectory())
			return;
		Thread t = new Thread(EditorJar::stamp, "build stamp");
		t.setDaemon(true);
		t.start();
	}

	/**
	 * The editor's build stamp: worked out the first time it's asked for, then kept.
	 *
	 * @return the stamp (some of it maybe not known)
	 */
	public static synchronized Stamp stamp()
	{
		if (stamp == null)
		{
			File file = file();
			try
			{
				stamp = file.isDirectory() ? folder(file) : jar(file);
			}
			catch (RuntimeException e)
			{
				stamp = new Stamp(file, file.isFile(), false, null, null, null, -1, null, null, 0);
			}
		}
		return stamp;
	}

	/**
	 * Which build the editor is, as its build stamp says (stamp).
	 */
	public static final class Stamp
	{
		/** the jar or class folder the editor runs from */
		public final File		file;
		/** whether it's a jar */
		public final boolean	jar;
		/** whether the stamp is from its manifest (cmake/stamp.cmake), not worked out at run time */
		public final boolean	stamped;
		/** when it was built (ISO 8601, UTC): Build-Time, or for a class folder its newest class's time; null when not known */
		public final String		time;
		/** the computer it was built on, null when not known (or not said: a class folder) */
		public final String		host;
		/** the commit it was built from (12 hex digits), null when not known */
		public final String		commit;
		/** how many tracked files differed from the commit, the jar left out; -1 when not known */
		public final int		changes;
		/** the sources' hash (Build-Sources: hash), null when not known */
		public final String		sources;
		/** why the sources aren't known, or null */
		public final String		noSources;
		/** a class folder's sources saved after their classes were compiled (worked out at run time) */
		public final int		newer;

		Stamp(File file, boolean jar, boolean stamped, String time, String host, String commit, int changes, String sources, String noSources,
			int newer)
		{
			this.file = file;
			this.jar = jar;
			this.stamped = stamped;
			this.time = time;
			this.host = host;
			this.commit = commit;
			this.changes = changes;
			this.sources = sources;
			this.noSources = noSources;
			this.newer = newer;
		}

		/**
		 * The stamp as a report says it: what the editor was built from (its sources'
		 * hash: two builds from the same sources have the same one), when and where it
		 * was built, the commit and how many files were changed from it, and the jar or
		 * class folder.
		 *
		 * @return like sources 9b1e4d2c0a11c3f0, built 2026-12-29T14:05:12Z on BOB-PC
		 *         from commit 3f2a9c1e7b04 with 3 changed files, jar
		 *         C:\Users\Bob\trackeditor\trackeditor.jar; for a class folder, like
		 *         sources 9b1e4d2c0a11c3f0, compiled 2026-12-28T21:05:12Z from commit
		 *         3f2a9c1e7b04 with 3 changed files, classes in C:\Users\Bob\trackeditor
		 *         (no jar)
		 */
		public String line()
		{
			StringBuilder b = new StringBuilder();
			b.append("sources ").append(sources != null ? sources : NOT_KNOWN + (noSources != null ? " (" + noSources + ")" : ""));
			if (jar && !stamped)
			{
				b.append(", jar ").append(file.getAbsolutePath()).append(time != null ? " written " + time : "").append(" (it has no build stamp)");
				return b.toString();
			}
			if (time != null)
				b.append(stamped ? ", built " : ", compiled ").append(time);
			if (host != null)
				b.append(" on ").append(host);
			if (commit != null)
				b.append(" from commit ").append(commit)
					.append(changes < 0 ? "" : changes == 0 ? " with no changes" : " with " + changes + (changes == 1 ? " changed file" : " changed files"));
			else
				b.append(", commit ").append(NOT_KNOWN);
			b.append(jar ? ", jar " : ", classes in ").append(file.getAbsolutePath()).append(jar ? "" : " (no jar)");
			if (newer > 0)
				b.append("; ").append(newer).append(newer == 1 ? " source was saved after its class was compiled"
					: " sources were saved after their classes were compiled");
			return b.toString();
		}

		@Override
		public String toString()
		{
			return line();
		}
	}

	/**
	 * The stamp of a jar: its manifest's (cmake/stamp.cmake), or for one made before
	 * the stamp, when it was last written.
	 */
	private static Stamp jar(File file)
	{
		Manifest m = null;
		try (JarFile jar = new JarFile(file))
		{
			m = jar.getManifest();
		}
		catch (IOException e)
		{
			// (not known, then)
		}
		Stamp s = stamped(file, true, m);
		if (s != null)
			return s;
		return new Stamp(file, true, false, modified(file), null, null, -1, null, null, 0);
	}

	/**
	 * The stamp a manifest has, if it has one.
	 *
	 * @param file the jar or class folder it's from
	 * @param jar whether it's a jar
	 * @param m the manifest, or null
	 * @return its stamp, or null when it has none (no Build-Sources)
	 */
	private static Stamp stamped(File file, boolean jar, Manifest m)
	{
		if (m == null)
			return null;
		Attributes a = m.getMainAttributes();
		String sources = known(a.getValue(SOURCES));
		if (sources == null)
			return null;
		int changes = -1;
		try
		{
			changes = Integer.parseInt(a.getValue(CHANGES).trim());
		}
		catch (RuntimeException e)
		{
			// (not known)
		}
		return new Stamp(file, jar, true, known(a.getValue(TIME)), known(a.getValue(HOST)), known(a.getValue(COMMIT)), changes, sources, null, 0);
	}

	/** @return the value, or null when it's missing or not known */
	private static String known(String value)
	{
		return value == null || value.trim().isEmpty() || value.trim().equals(NOT_KNOWN) ? null : value.trim();
	}

	/**
	 * The stamp of a class folder: its manifest's when it has one (a stamped build's
	 * classes), else worked out: the sources' hash as cmake/stamp.cmake has it, from
	 * the sources CMakeLists.txt lists, found next to the classes (Eclipse compiles
	 * them where they are) or a folder or two up; when the classes were compiled (the
	 * newest); the commit, from Git's files; and the changed files, if Git can be run.
	 */
	private static Stamp folder(File folder)
	{
		Manifest m = null;
		File mf = new File(folder, "META-INF" + File.separator + "MANIFEST.MF");
		if (mf.isFile())
			try (InputStream in = new FileInputStream(mf))
			{
				m = new Manifest(in);
			}
			catch (IOException e)
			{
				// (worked out, then)
			}
		Stamp s = stamped(folder, false, m);
		if (s != null)
			return s;
		File sourceDir = null;
		List<String> sources = null;
		for (File d = folder; d != null && sourceDir == null && depth(folder, d) <= 2; d = d.getParentFile())
		{
			sources = sources(new File(d, "CMakeLists.txt"));
			if (sources != null)
				sourceDir = d;
		}
		if (sourceDir == null)
			return new Stamp(folder, false, false, newestClass(folder), null, null, -1, null, "no CMakeLists.txt with the sources next to the classes",
				0);
		String hash = null, noSources = null;
		long newest = Long.MIN_VALUE;
		int newer = 0;
		try
		{
			hash = hash(sourceDir, sources);
		}
		catch (IOException e)
		{
			noSources = "can't read " + e.getMessage();
		}
		for (String source : sources)
		{
			File c = new File(folder, source.substring(0, source.length() - ".java".length()) + ".class");
			File j = new File(sourceDir, source);
			if (!c.isFile())
				continue;
			newest = Math.max(newest, c.lastModified());
			if (j.lastModified() > c.lastModified())
				newer++;
		}
		String time = newest == Long.MIN_VALUE ? null : iso(newest);
		return new Stamp(folder, false, false, time, null, commit(sourceDir), changes(sourceDir), hash, noSources, newer);
	}

	/** @return how many folders up from folder d is (0 for folder itself) */
	private static int depth(File folder, File d)
	{
		int n = 0;
		for (File f = folder; f != null && !f.equals(d); f = f.getParentFile())
			n++;
		return n;
	}

	/**
	 * The sources a CMakeLists.txt builds the editor from: its set(_JAVA_SRC ...) list.
	 *
	 * @param cmake the file
	 * @return the paths, as it has them (from its folder), or null when it isn't there
	 *         or has no such list
	 */
	static List<String> sources(File cmake)
	{
		if (!cmake.isFile())
			return null;
		String text;
		try
		{
			text = new String(Files.readAllBytes(cmake.toPath()), StandardCharsets.UTF_8);
		}
		catch (IOException e)
		{
			return null;
		}
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\s*set\\(\\s*_JAVA_SRC\\s([^)]*)\\)").matcher(text);
		if (!m.find())
			return null;
		List<String> list = new ArrayList<String>();
		for (String token : m.group(1).trim().split("\\s+"))
			if (!token.isEmpty())
				list.add(token);
		return list.isEmpty() ? null : list;
	}

	/**
	 * The sources' hash, as cmake/stamp.cmake works it out: a line for each source,
	 * sorted by path, its path, a space and the SHA-256 of its text with the CR at the
	 * end of each line dropped (lf), then a line feed; the SHA-256 of the lines, its
	 * first DIGITS hex digits.
	 *
	 * @param dir where the paths are from
	 * @param sources the paths
	 * @return the hash
	 * @throws IOException when a source can't be read (its path the message)
	 */
	static String hash(File dir, List<String> sources) throws IOException
	{
		List<String> sorted = new ArrayList<String>(sources);
		Collections.sort(sorted);
		StringBuilder lines = new StringBuilder();
		for (String source : sorted)
		{
			byte[] bytes;
			try
			{
				bytes = Files.readAllBytes(new File(dir, source).toPath());
			}
			catch (IOException e)
			{
				throw new IOException(source);
			}
			lines.append(source).append(' ').append(sha256(lf(bytes))).append('\n');
		}
		return sha256(lines.toString().getBytes(StandardCharsets.UTF_8)).substring(0, DIGITS);
	}

	/**
	 * A text with the CR at the end of each line dropped, as CMake's file(READ) and
	 * sed 's/\r$//' drop it: one before a line feed, and one at the end.
	 *
	 * @param bytes the text
	 * @return it so
	 */
	private static byte[] lf(byte[] bytes)
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream(bytes.length);
		for (int i = 0; i < bytes.length; i++)
			if (!(bytes[i] == '\r' && (i + 1 == bytes.length || bytes[i + 1] == '\n')))
				out.write(bytes[i]);
		return out.toByteArray();
	}

	/** @return the bytes' SHA-256, in lower case hex */
	private static String sha256(byte[] bytes)
	{
		try
		{
			StringBuilder b = new StringBuilder();
			for (byte x : MessageDigest.getInstance("SHA-256").digest(bytes))
				b.append(String.format("%02x", x & 0xff));
			return b.toString();
		}
		catch (java.security.NoSuchAlgorithmException e)
		{
			throw new IllegalStateException(e);
		}
	}

	/** @return the newest .class file's time in the folder's top two levels (no source list), or null */
	private static String newestClass(File folder)
	{
		long newest = Long.MIN_VALUE;
		File[] top = folder.listFiles();
		if (top != null)
			for (File f : top)
			{
				File[] inside = f.isDirectory() ? f.listFiles() : new File[] { f };
				if (inside != null)
					for (File c : inside)
						if (c.getName().endsWith(".class"))
							newest = Math.max(newest, c.lastModified());
			}
		return newest == Long.MIN_VALUE ? null : iso(newest);
	}

	/** @return when the file was last written (ISO 8601, UTC), or null */
	private static String modified(File file)
	{
		long t = file.lastModified();
		return t == 0 ? null : iso(t);
	}

	/** @return the time (ms since 1970) as ISO 8601, UTC, to the second */
	private static String iso(long ms)
	{
		return DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(ms).truncatedTo(ChronoUnit.SECONDS));
	}

	/**
	 * The commit the sources are checked out at, from Git's own files (Git needn't be
	 * installed): HEAD, the branch it names, or packed-refs.
	 *
	 * @param dir the sources' folder
	 * @return its first 12 hex digits, or null when it's not a Git checkout or can't be read
	 */
	static String commit(File dir)
	{
		try
		{
			File git = new File(dir, ".git");
			if (git.isFile())
			{
				// a worktree: .git says where its Git folder is
				String line = read(git).trim();
				if (!line.startsWith("gitdir:"))
					return null;
				File to = new File(line.substring("gitdir:".length()).trim());
				git = to.isAbsolute() ? to : new File(dir, to.getPath());
			}
			if (!git.isDirectory())
				return null;
			String head = read(new File(git, "HEAD")).trim();
			String id = null;
			if (head.startsWith("ref:"))
			{
				String ref = head.substring("ref:".length()).trim();
				File loose = new File(git, ref.replace('/', File.separatorChar));
				if (loose.isFile())
					id = read(loose).trim();
				else
				{
					// (a worktree's branch is in the main Git folder's files)
					File common = new File(git, "commondir");
					File main = common.isFile() ? new File(git, read(common).trim()) : git;
					File packed = new File(main, "packed-refs");
					loose = new File(main, ref.replace('/', File.separatorChar));
					if (loose.isFile())
						id = read(loose).trim();
					else if (packed.isFile())
						for (String line : read(packed).split("\\R"))
							if (line.endsWith(" " + ref) && !line.startsWith("#"))
								id = line.substring(0, line.indexOf(' '));
				}
			}
			else
				id = head;
			return id != null && id.matches("[0-9a-f]{12,}") ? id.substring(0, 12) : null;
		}
		catch (IOException | RuntimeException e)
		{
			return null;
		}
	}

	/**
	 * How many tracked files differ from the commit, as cmake/stamp.cmake counts them:
	 * Git's git status --porcelain --untracked-files=no, the jar left out.
	 *
	 * @param dir the sources' folder
	 * @return the count, or -1 when Git can't be run there (not installed, not a checkout)
	 */
	static int changes(File dir)
	{
		if (!new File(dir, ".git").exists())
			return -1;
		try
		{
			ProcessBuilder pb = new ProcessBuilder("git", "status", "--porcelain", "--untracked-files=no", "--", ".", ":(exclude)trackeditor.jar");
			pb.directory(dir);
			Process p = pb.start();
			p.getOutputStream().close();
			// its warnings (line ends on Windows) read apart, so they aren't counted
			InputStream err = p.getErrorStream();
			Thread drain = new Thread(() -> {
				try
				{
					readAll(err);
				}
				catch (IOException e)
				{
					// (gone with the process)
				}
			}, "git status");
			drain.setDaemon(true);
			drain.start();
			byte[] out = readAll(p.getInputStream());
			if (!p.waitFor(GIT_WAIT, TimeUnit.SECONDS))
			{
				p.destroy();
				return -1;
			}
			if (p.exitValue() != 0)
				return -1;
			int n = 0;
			for (String line : new String(out, StandardCharsets.UTF_8).split("\n"))
				if (!line.trim().isEmpty())
					n++;
			return n;
		}
		catch (IOException | InterruptedException | RuntimeException e)
		{
			return -1;
		}
	}

	/** @return the file's text (UTF-8) */
	private static String read(File f) throws IOException
	{
		return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
	}

	/** @return all the stream's bytes */
	private static byte[] readAll(InputStream in) throws IOException
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buffer = new byte[8192];
		for (int n; (n = in.read(buffer)) > 0;)
			out.write(buffer, 0, n);
		return out.toByteArray();
	}
}
