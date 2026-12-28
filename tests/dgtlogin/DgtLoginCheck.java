/*
 *   DgtLoginCheck.java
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

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

import utils.geo.Dgt;

/**
 * Checks the import command's DGT sign-in (OsmTrackImport.DgtLogin): what it asks on
 * a terminal (a stand-in that answers as given), and what it says without one. The
 * account's looked for in a preferences' node no computer has, so none is saved,
 * and the node mustn't be made by looking. Nothing is saved, and it needs no network.
 */
public class DgtLoginCheck
{
	private static int	failed;

	/** a terminal that answers with the lines and passwords given, in turn, and keeps what it was asked */
	private static final class Answers implements OsmTrackImport.DgtLogin.Terminal
	{
		final Deque<String>	lines		= new ArrayDeque<String>();
		final Deque<String>	passwords	= new ArrayDeque<String>();
		final List<String>	asked		= new ArrayList<String>();

		Answers(String[] lines, String... passwords)
		{
			this.lines.addAll(Arrays.asList(lines));
			this.passwords.addAll(Arrays.asList(passwords));
		}

		@Override
		public String readLine(String prompt)
		{
			asked.add(prompt);
			return lines.poll();
		}

		@Override
		public char[] readPassword(String prompt)
		{
			asked.add(prompt);
			String p = passwords.poll();
			return p == null ? null : p.toCharArray();
		}
	}

	public static void main(String[] args) throws Exception
	{
		String node = "/trackeditor-dgtlogin-check-" + System.nanoTime();

		// no terminal, nothing saved: no account, and it says how to get one
		ByteArrayOutputStream said = new ByteArrayOutputStream();
		OsmTrackImport.DgtLogin login = new OsmTrackImport.DgtLogin(new PrintStream(said, true, "UTF-8"), null, node);
		String[] account = login.ask(null);
		String text = new String(said.toByteArray(), StandardCharsets.UTF_8);
		check(account == null, "no terminal and nothing saved: no account", Arrays.toString(account));
		check(text.contains("no account is saved on this computer, and there's no terminal to ask for one on") && text.contains("Sign in once in the editor"),
			"it says how to get one", text.trim());
		check(!login.hasSaved(), "nothing's saved", "");

		// a terminal: the e-mail and the password typed
		said.reset();
		Answers answers = new Answers(new String[] { " racer@example.com ", "n" }, "secret");
		login = new OsmTrackImport.DgtLogin(new PrintStream(said, true, "UTF-8"), answers, node);
		account = login.ask(null);
		text = new String(said.toByteArray(), StandardCharsets.UTF_8);
		check(account != null && account[0].equals("racer@example.com") && account[1].equals("secret"), "the account typed",
			Arrays.toString(account));
		check(answers.asked.size() >= 2 && answers.asked.get(0).contains("DGT e-mail") && answers.asked.get(1).contains("DGT password"),
			"it asks for the e-mail, then the password (unseen)", answers.asked.toString());
		check(text.contains(Dgt.REGISTER) && text.contains("sent only to the DGT's sign-in page"), "it says where to make one, and where the password goes",
			text.trim());
		// (where a password can be saved, it asks whether to: answered no)
		check(answers.asked.size() == (SavedLogin.available() ? 3 : 2) && (answers.asked.size() == 2 || answers.asked.get(2).contains("Save the e-mail")),
			"it asks whether to save it only where it can be", answers.asked.toString());
		login.accepted("racer@example.com", "secret");
		check(!login.hasSaved(), "answered no: not saved", "");

		// refused: it says why, and asks again
		said.reset();
		answers = new Answers(new String[] { "racer@example.com", "n" }, "another");
		login = new OsmTrackImport.DgtLogin(new PrintStream(said, true, "UTF-8"), answers, node);
		account = login.ask("The e-mail or password was refused.");
		text = new String(said.toByteArray(), StandardCharsets.UTF_8);
		check(text.contains("DGT: The e-mail or password was refused."), "refused: it says why", text.trim());
		check(account != null && account[1].equals("another"), "and asks again", Arrays.toString(account));

		// nothing typed, or the input's end: no account
		login = new OsmTrackImport.DgtLogin(new PrintStream(new ByteArrayOutputStream(), true, "UTF-8"), new Answers(new String[] { "" }), node);
		account = login.ask(null);
		check(account == null, "no e-mail typed: no account", Arrays.toString(account));
		login = new OsmTrackImport.DgtLogin(new PrintStream(new ByteArrayOutputStream(), true, "UTF-8"), new Answers(new String[] { "racer@example.com" }), node);
		account = login.ask(null);
		check(account == null, "no password typed: no account", Arrays.toString(account));
		login = new OsmTrackImport.DgtLogin(new PrintStream(new ByteArrayOutputStream(), true, "UTF-8"), new Answers(new String[0]), node);
		account = login.ask(null);
		check(account == null, "the input's end: no account", Arrays.toString(account));

		// looking for a saved account didn't make the preferences' node
		check(!java.util.prefs.Preferences.userRoot().nodeExists(node), "looking made no preferences", node);

		System.out.println(failed == 0 ? "ok" : "FAILED " + failed);
		System.exit(failed == 0 ? 0 : 1);
	}

	private static void check(boolean ok, String what, String detail)
	{
		if (!ok)
			failed++;
		System.out.println("  " + (ok ? "ok" : "FAILED") + ": " + what + (ok || detail.isEmpty() ? "" : " (" + detail + ")"));
	}
}
