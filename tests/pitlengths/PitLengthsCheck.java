/*
 *   PitLengthsCheck.java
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
package utils.circuit;

/**
 * Checks where Add Pits using lengths puts the pits' parts along the track, and
 * what it says is wrong with the lengths (PitLengths): the pits centered on the
 * start line and across it, an offset after it, the distances wrapped round the
 * lap (and within 5 mm of its end the start line), TORCS filling the pits with as
 * many pits as fit and having no buildings, and each problem's wording. Needs no
 * track and no window.
 */
public class PitLengthsCheck
{
	/** how many checks failed */
	private static int	failures	= 0;

	/** Not made: it's only run */
	private PitLengthsCheck()
	{
	}

	/**
	 * Runs the checks: exits with 1 when one fails.
	 *
	 * @param args none
	 */
	public static void main(String[] args)
	{
		double lap = 4000, pit = 15;

		// centered on the start line: half the pits before it
		PitLengths centered = new PitLengths(120, true, Double.NaN, 300, 15, 10, 120);
		same("centered: offset", -150, centered.offset());
		same("centered: no problem", null, centered.problem(false, pit, lap));
		positions("centered", centered.positions(false, pit, lap), 3730, 3850, 3865, 15, 150, 270, 10);

		// an offset after the line: nothing wraps
		PitLengths after = new PitLengths(100, false, 50, 200, 0, 12, 80);
		same("offset: no problem", null, after.problem(false, pit, lap));
		positions("offset", after.positions(false, pit, lap), 3950, 50, 50, 230, 250, 330, 12);

		// the offset isn't used when centered
		PitLengths centeredOffset = new PitLengths(120, true, 999, 300, 15, 10, 120);
		positions("centered, an offset typed", centeredOffset.positions(false, pit, lap), 3730, 3850, 3865, 15, 150, 270, 10);

		// TORCS: as many pits as fit, no buildings (the buildings offset and count typed aren't used)
		PitLengths torcs = new PitLengths(120, false, -150, 300, 40, 3, 120);
		same("TORCS: count", 20, torcs.count(true, pit));
		same("TORCS: buildings", 0, torcs.buildings(true));
		same("TORCS: no problem", null, torcs.problem(true, pit, lap));
		positions("TORCS", torcs.positions(true, pit, lap), 3730, 3850, 3850, 150, 150, 270, 20);
		same("not TORCS: count", 3, torcs.count(false, pit));
		same("not TORCS: buildings", 40, torcs.buildings(false));

		// wrapping
		same("wrap: before the line", 3990, PitLengths.wrap(-10, lap));
		same("wrap: round again", 10, PitLengths.wrap(4010, lap));
		same("wrap: within 5 mm of the end", 0, PitLengths.wrap(3999.996, lap));
		same("wrap: 6 mm from the end", 3999.994, PitLengths.wrap(3999.994, lap));
		same("wrap: the end", 0, PitLengths.wrap(4000, lap));

		// each problem, in the order they're looked for
		problem("no entry", new PitLengths(0, true, Double.NaN, 300, 15, 10, 120), false,
			"Entry Length has to be more than 0");
		problem("entry not a number", new PitLengths(Double.NaN, true, Double.NaN, 300, 15, 10, 120), false,
			"Entry Length has to be more than 0");
		problem("no pits", new PitLengths(120, true, Double.NaN, -1, 15, 10, 120), false,
			"Pits Length has to be more than 0");
		problem("offset not a number", new PitLengths(120, false, Double.NaN, 300, 15, 10, 120), false,
			"Pits Offset has to be a number");
		problem("no exit", new PitLengths(120, true, Double.NaN, 300, 15, 10, 0), false,
			"Exit Length has to be more than 0");
		problem("buildings before the pits", new PitLengths(120, true, Double.NaN, 300, -1, 10, 120), false,
			"Buildings Offset can't be less than 0");
		problem("buildings not a number", new PitLengths(120, true, Double.NaN, 300, Double.NaN, 10, 120), false,
			"Buildings Offset can't be less than 0");
		problem("TORCS: less than a pit", new PitLengths(120, true, Double.NaN, 10, 15, 10, 120), true,
			"Pits Length has to be at least one pit long (15 m)");
		problem("TORCS: not a whole number of pits", new PitLengths(120, true, Double.NaN, 310, 15, 10, 120), true,
			"TORCS fills the pits with pits from the pit start to the pit end, so Pits Length has to be a whole number of pits: 300 or 315 m");
		problem("TORCS: within a cm of a whole number of pits", new PitLengths(120, true, Double.NaN, 300.009, 15, 10, 120), true, null);
		problem("no count", new PitLengths(120, true, Double.NaN, 300, 15, Integer.MAX_VALUE, 120), false,
			"Number of Pits has to be 1 or more");
		problem("no pits counted", new PitLengths(120, true, Double.NaN, 300, 15, 0, 120), false,
			"Number of Pits has to be 1 or more");
		problem("longer than the track", new PitLengths(1500, true, Double.NaN, 1000, 15, 10, 1500), false,
			"The entry, pits and exit are 4000 m long, but the track is only 4000 m long");
		problem("buildings past the pits", new PitLengths(120, true, Double.NaN, 300, 150.5, 10, 120), false,
			"The buildings end 300.5 m from the pit start (Buildings Offset and 10 pits of 15 m), but they have to end before "
				+ "the pits do, at 300 m: the stop buildings segment comes after them, in the pits");
		problem("TORCS: buildings not looked at", new PitLengths(120, true, Double.NaN, 300, -1, 10, 120), true, null);

		if (failures > 0)
		{
			System.out.println(failures + " failed");
			System.exit(1);
		}
		System.out.println("Pit lengths: all as expected");
	}

	/**
	 * Checks where the pits' parts are.
	 *
	 * @param what what's checked
	 * @param p where they are
	 * @param entryStart where the entry should start
	 * @param pitStart where the pits should start
	 * @param buildingsStart where the buildings should start
	 * @param buildingsEnd where the buildings should end
	 * @param pitEnd where the pits should end
	 * @param exitEnd where the exit should end
	 * @param count how many pits there should be
	 */
	private static void positions(String what, PitLengths.Positions p, double entryStart, double pitStart, double buildingsStart,
		double buildingsEnd, double pitEnd, double exitEnd, int count)
	{
		same(what + ": entry start", entryStart, p.entryStart);
		same(what + ": pit start", pitStart, p.pitStart);
		same(what + ": buildings start", buildingsStart, p.buildingsStart);
		same(what + ": buildings end", buildingsEnd, p.buildingsEnd);
		same(what + ": pit end", pitEnd, p.pitEnd);
		same(what + ": exit end", exitEnd, p.exitEnd);
		same(what + ": count", count, p.count);
	}

	/**
	 * Checks the problem with lengths on a lap of 4,000 m with pits of 15 m.
	 *
	 * @param what what's checked
	 * @param lengths the lengths
	 * @param torcs whether the game is TORCS
	 * @param expected the problem, or null for none
	 */
	private static void problem(String what, PitLengths lengths, boolean torcs, String expected)
	{
		same(what, expected, lengths.problem(torcs, 15, 4000));
	}

	/**
	 * Checks a number, to a nanometre.
	 *
	 * @param what what's checked
	 * @param expected what it should be
	 * @param actual what it is
	 */
	private static void same(String what, double expected, double actual)
	{
		if (Math.abs(expected - actual) > 1e-9)
			fail(what, expected + "", actual + "");
	}

	/**
	 * Checks a text.
	 *
	 * @param what what's checked
	 * @param expected what it should be, or null
	 * @param actual what it is, or null
	 */
	private static void same(String what, String expected, String actual)
	{
		if (expected == null ? actual != null : !expected.equals(actual))
			fail(what, expected, actual);
	}

	/**
	 * Says what failed.
	 *
	 * @param what what was checked
	 * @param expected what it should be
	 * @param actual what it is
	 */
	private static void fail(String what, String expected, String actual)
	{
		System.out.println("FAILED " + what + ": expected " + expected + ", got " + actual);
		failures++;
	}
}
