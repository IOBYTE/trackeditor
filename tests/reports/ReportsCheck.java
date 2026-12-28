package utils;

import java.util.ArrayList;
import java.util.List;

import utils.check.CheckMessage;
import utils.check.Subject;
import utils.circuit.Segment;
import utils.circuit.Straight;

/**
 * Checks how a step's report finds what the step changed in what Check finds
 * (Reports.changes): Check's messages before and after, made up here, each about a
 * segment at a place or about none. It fails when:
 * <ul>
 * <li>a message that reads the same, about the same place, isn't the same one;</li>
 * <li>one that differs only in its numbers (its segment renumbered after a split,
 * a distance), about a segment split from the one before, isn't the same one;</li>
 * <li>one that differs only in its numbers but is about another corner (the problem
 * moved) is the same one, not new there and gone from the other;</li>
 * <li>one about no segment that differs only in its numbers isn't the same one.</li>
 * </ul>
 * Usage: ReportsCheck (no arguments)
 */
public class ReportsCheck
{
	/** the checks failed so far */
	private static int	failed;

	/** Not made: the checks are static. */
	private ReportsCheck()
	{
	}

	/**
	 * Runs the checks, then exits 0 when they all passed, else 1.
	 *
	 * @param args none
	 */
	public static void main(String[] args)
	{
		List<CheckMessage> before = new ArrayList<CheckMessage>(), after = new ArrayList<CheckMessage>();
		// the same, the same place
		before.add(about("Segment straight 2: no texture on its left side.", 0, 0, 50, 0));
		after.add(about("Segment straight 2: no texture on its left side.", 0, 0, 50, 0));
		// renumbered: split, the message about its second half, 2 m on
		before.add(about("Segment curve 3: on the left, its side runs 0.20 m above curve 4's.", 100, 0, 120, 0));
		after.add(about("Segment curve 4: on the left, its side runs 0.25 m above curve 5's.", 110, 0, 120, 0));
		// moved: the same kind of message, at another corner
		before.add(about("Segment curve 7: on the left, its side runs 0.20 m above curve 8's.", 300, 0, 320, 0));
		after.add(about("Segment curve 9: on the left, its side runs 0.20 m above curve 10's.", 600, 0, 620, 0));
		// about no segment, its numbers changed
		before.add(new CheckMessage("Terrain: 12 edges cross the track.", null, false));
		after.add(new CheckMessage("Terrain: 14 edges cross the track.", null, false));
		Reports.Changes changes = Reports.changes(found(before), found(after));
		check(changes.brought.size() == 1 && changes.brought.get(0).startsWith("Segment curve 9:"), "only the moved one new",
			changes.brought.toString());
		check(changes.gone.size() == 1 && changes.gone.get(0).startsWith("Segment curve 7:"), "only the moved one gone", changes.gone.toString());
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * A message about a segment.
	 *
	 * @param text the message
	 * @param x0 where the segment's center line starts, x
	 * @param y0 and y
	 * @param x1 where it ends, x
	 * @param y1 and y
	 * @return the message
	 */
	private static CheckMessage about(String text, double x0, double y0, double x1, double y1)
	{
		Segment segment = new Straight();
		segment.startTrackCenter.x = x0;
		segment.startTrackCenter.y = y0;
		segment.endTrackCenter.x = x1;
		segment.endTrackCenter.y = y1;
		return new CheckMessage(text, Subject.segment(segment, null), false);
	}

	/**
	 * What Check found, as Reports.found has it for these messages.
	 *
	 * @param messages the messages
	 * @return them, with their places
	 */
	private static Reports.Found found(List<CheckMessage> messages)
	{
		try
		{
			java.lang.reflect.Constructor<Reports.Found> made = Reports.Found.class.getDeclaredConstructor(List.class);
			made.setAccessible(true);
			return made.newInstance(messages);
		}
		catch (ReflectiveOperationException e)
		{
			throw new IllegalStateException(e);
		}
	}

	/**
	 * Prints a check's result, counting it when it failed.
	 *
	 * @param ok whether it passed
	 * @param what what it checks
	 * @param detail what was found
	 */
	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + ": " + detail);
		if (!ok)
			failed++;
	}
}
