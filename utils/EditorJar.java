/*
 *   EditorJar.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils;

import java.io.File;

/**
 * Where the editor's classes are (its jar, or a class folder), and when its jar was
 * made: for the editor, the checker and the import command alike, none of which
 * need the editor's window for it.
 */
public final class EditorJar
{
	/** None are made: file and created are all there is. */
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
	 * When the editor's jar was made, to tell one build from another.
	 *
	 * @return its creation time (ISO 8601, UTC, to the second), or null when the
	 *         editor isn't run from a jar or it can't be read
	 */
	public static String created()
	{
		try
		{
			File jar = file();
			if (!jar.isFile())
				return null;
			java.nio.file.attribute.BasicFileAttributes a = java.nio.file.Files.readAttributes(jar.toPath(),
				java.nio.file.attribute.BasicFileAttributes.class);
			return java.time.format.DateTimeFormatter.ISO_INSTANT.format(a.creationTime().toInstant().truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
		}
		catch (Exception e)
		{
			return null;
		}
	}
}
