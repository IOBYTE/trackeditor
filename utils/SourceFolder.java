/*
 *   SourceFolder.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils;

import java.io.File;
import java.io.IOException;

/**
 * The folder in a track's folder where what's downloaded for the track is kept
 * (OpenStreetMap's barriers and raceways, the ground's heights, the file a track
 * was imported from), to use again without downloading: "source". The game
 * doesn't read it. The background image stays in the track's folder: the project
 * shows it from there.
 */
public final class SourceFolder
{
	/** the folder's name in the track's folder */
	public static final String	NAME	= "source";

	private SourceFolder()
	{
	}

	/** @return the source folder of the track in trackPath, or null when there's no track folder */
	public static File of(String trackPath)
	{
		return trackPath == null || trackPath.isEmpty() ? null : new File(trackPath, NAME);
	}

	/** @return the file called name in the source folder of the track in trackPath, or null when there's no track folder */
	public static File file(String trackPath, String name)
	{
		File folder = of(trackPath);
		return folder == null ? null : new File(folder, name);
	}

	/** Makes the folder a file is to be written in, when it isn't there yet. */
	public static void makeFolderOf(File file) throws IOException
	{
		File folder = file.getAbsoluteFile().getParentFile();
		if (folder != null && !folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory())
			throw new IOException("can't make the folder " + folder);
	}
}
