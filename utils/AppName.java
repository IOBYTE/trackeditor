/*
 *   AppName.java
 *
 *    This file is part of the track editor.
 *
 *    The track editor is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    The track editor is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 */
package utils;

/**
 * The editor's name, for its title and the files it writes. Without Swing, so the
 * track checker uses it too (see TrackEditor).
 */
public final class AppName
{
	private AppName()
	{
	}

	/**
	 * @return the editor's name (Properties' title), however it's run: from its jar,
	 *         whatever that's called, or another way, like from Eclipse
	 */
	public static String get()
	{
		return Properties.getInstance().title;
	}
}
