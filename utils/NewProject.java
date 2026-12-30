/*
 *   NewProject.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils;

/**
 * A new project's settings, as the editor's New Project dialog sets them, or the
 * import command's file gives them (NewTrack.make).
 */
public class NewProject
{
	/** the track's name: its folder's and its file's */
	public String	name;
	/** its category (its folder's under the game's tracks folder) */
	public String	category;
	/** its subcategory, or null */
	public String	subcategory;
	/** the track file's version */
	public int		version;
	/** its folder */
	public String	path;
	/** who made it */
	public String	author;
	/** their email */
	public String	email;
	/** its copyright */
	public String	copyright;
	/** what it is */
	public String	description;
	/** how far each side of a tight turn an imported track's barriers are blended, m; 0 for a step (utils.circuit.TightTurnBlend) */
	public double	tightTurnBlend	= utils.circuit.TightTurnBlend.LENGTH;

	/** None of them set yet. */
	public NewProject()
	{
	}
}
