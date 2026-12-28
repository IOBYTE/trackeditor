package gui;

import utils.GameType;

/**
 * Checks what opening a project says when it was last saved with another game, or
 * with CSR's experimental preference the other way (EditorFrame.projectSettingsDifference,
 * which openProject shows with an offer to change the preferences to the project's).
 * It fails when:
 * <ul>
 * <li>a project saved for the editor's game, with its preference, says anything;</li>
 * <li>one from before the game was kept in it, or with a game the editor doesn't
 * know, says anything;</li>
 * <li>one saved for another game doesn't say so, or names the wrong game it's read
 * for;</li>
 * <li>one for another game than CSR says anything when only the preference differs
 * (it counts only for CSR);</li>
 * <li>a CSR one saved with the preference on or off, opened with it the other way,
 * doesn't say what that does; or one that doesn't say how it was saved says
 * anything.</li>
 * </ul>
 * Usage: ProjectSettingsCheck (no arguments)
 */
public class ProjectSettingsCheck
{
	/** the checks failed so far */
	private static int	failed;

	/** Not made: the checks are static. */
	private ProjectSettingsCheck()
	{
	}

	/**
	 * Runs the checks, then exits 0 when they all passed, else 1.
	 *
	 * @param args none
	 */
	public static void main(String[] args)
	{
		GameType csr = GameType.CARS_SPORTS_RACING, sd = GameType.SPEED_DREAMS, torcs = GameType.TORCS;
		String same = EditorFrame.projectSettingsDifference(csr, true, "CARS_SPORTS_RACING", Boolean.TRUE);
		check(same == null, "the same game and preference: nothing", String.valueOf(same));
		String old = EditorFrame.projectSettingsDifference(csr, true, null, null), unknown = EditorFrame.projectSettingsDifference(sd, false, "RACER", null);
		check(old == null && unknown == null, "no game kept, or one not known: nothing", old + " / " + unknown);
		String other = EditorFrame.projectSettingsDifference(csr, true, "SPEED_DREAMS", Boolean.FALSE);
		check(other != null && other.contains("saved for Speed Dreams") && other.contains("set for Cars Sports Racing with the experimental preference on")
			&& other.contains("read the way Cars Sports Racing reads it"), "another game: said, read the editor's way", String.valueOf(other));
		String toCsr = EditorFrame.projectSettingsDifference(torcs, false, "CARS_SPORTS_RACING", Boolean.TRUE);
		check(toCsr != null && toCsr.contains("saved for Cars Sports Racing with the experimental preference on") && toCsr.contains("set for TORCS.")
			&& toCsr.contains("the way TORCS reads it"), "a CSR project in TORCS: said, with the project's preference", String.valueOf(toCsr));
		String notCsr = EditorFrame.projectSettingsDifference(sd, true, "SPEED_DREAMS", Boolean.FALSE);
		check(notCsr == null, "another game than CSR, only the preference differs: nothing", String.valueOf(notCsr));
		String off = EditorFrame.projectSettingsDifference(csr, false, "CARS_SPORTS_RACING", Boolean.TRUE);
		check(off != null && off.contains("experimental preference on, and the editor is set for Cars Sports Racing with the experimental preference off")
			&& off.contains("aren't used"), "saved with the preference on, opened with it off: said", String.valueOf(off));
		String on = EditorFrame.projectSettingsDifference(csr, true, "CARS_SPORTS_RACING", Boolean.FALSE);
		check(on != null && on.contains("options and tools are on for a track made without them"), "saved with it off, opened with it on: said",
			String.valueOf(on));
		String unsaid = EditorFrame.projectSettingsDifference(csr, true, "CARS_SPORTS_RACING", null);
		check(unsaid == null, "a CSR project that doesn't say its preference: nothing", String.valueOf(unsaid));
		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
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
		System.out.println((ok ? "ok      " : "FAILED  ") + what + ": " + detail.replace("\n", " | "));
		if (!ok)
			failed++;
	}
}
