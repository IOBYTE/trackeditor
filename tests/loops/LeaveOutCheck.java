package utils;

import java.util.regex.Pattern;
import utils.geo.Raceways;

/**
 * Checks which raceways' names the import leaves out by default
 * (Raceways.DEFAULT_EXCLUDE): other layouts and pit lanes, not the circuit's own
 * corners named after them. See README.md.
 */
public class LeaveOutCheck
{
	/** left out: names in OpenStreetMap at the circuits beside them */
	static final String[]	OUT		= { "NASCAR Short Course", "2021 NASCAR chicane", "NASCAR", "Pit Lane", "COTA Short Track", "MotoGP Long Lap Penalty",
		"Drag Strip", "Club Course", "Flat Oval Layout" };
	/** kept: corners of the circuits */
	static final String[]	KEPT	= { "NASCAR Bend", "NASCAR Turn 1", "Nascar corner", "Paddock Hill", "International Pits Straight" };

	private LeaveOutCheck()
	{
	}

	public static void main(String[] args)
	{
		Pattern leaveOut = Pattern.compile(Raceways.DEFAULT_EXCLUDE, Pattern.CASE_INSENSITIVE);
		int failed = 0;
		for (String name : OUT)
			if (!leaveOut.matcher(name).find())
			{
				System.out.println("FAILED  " + name + " isn't left out");
				failed++;
			}
		for (String name : KEPT)
			if (leaveOut.matcher(name).find())
			{
				System.out.println("FAILED  " + name + " is left out, a corner of the circuit");
				failed++;
			}
		System.out.println(failed == 0 ? "ok      names left out by default: " + OUT.length + " left out, " + KEPT.length + " kept" : failed + " failed");
		System.exit(failed == 0 ? 0 : 1);
	}
}
