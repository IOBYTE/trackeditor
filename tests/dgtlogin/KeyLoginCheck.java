/*
 *   KeyLoginCheck.java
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

import utils.geo.Imagery;

/**
 * Checks the import command's asking for an image source's key
 * (OsmTrackImport.KeyLogin, its Imagery.Key.asker: Finland's NLS's key): what it
 * asks on a terminal (a stand-in that answers as given), and what it says without
 * one. The key's looked for in a preferences' node no computer has, so none is
 * saved, and the node mustn't be made by looking. Nothing is saved, and it needs no
 * network.
 */
public class KeyLoginCheck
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
		String node = "/trackeditor-keylogin-check-" + System.nanoTime();
		Imagery.Key key = Imagery.NLS_KEY;

		// no terminal, nothing saved: no key, and it says how to get one
		ByteArrayOutputStream said = new ByteArrayOutputStream();
		OsmTrackImport.KeyLogin login = new OsmTrackImport.KeyLogin(new PrintStream(said, true, "UTF-8"), null, node);
		String got = login.ask(key, null);
		String text = new String(said.toByteArray(), StandardCharsets.UTF_8);
		check(got == null, "no terminal and nothing saved: no key", String.valueOf(got));
		check(text.contains("no key is saved on this computer, and there's no terminal to ask for one on") && text.contains("Give it once in the editor"),
			"it says how to get one", text.trim());
		check(!login.hasSaved(key), "nothing's saved", "");

		// a terminal: the key typed (unseen), trimmed
		said.reset();
		Answers answers = new Answers(new String[] { "n" }, " 0123-abcd ");
		login = new OsmTrackImport.KeyLogin(new PrintStream(said, true, "UTF-8"), answers, node);
		got = login.ask(key, null);
		text = new String(said.toByteArray(), StandardCharsets.UTF_8);
		check("0123-abcd".equals(got), "the key typed, trimmed", String.valueOf(got));
		check(!answers.asked.isEmpty() && answers.asked.get(0).contains(key.service + " key"), "it asks for the key (unseen)", answers.asked.toString());
		check(text.contains(key.register) && text.contains("sent only to its own address"), "it says where to make one, and where the key goes", text.trim());
		// (where a key can be saved, it asks whether to: answered no)
		check(answers.asked.size() == (SavedLogin.available() ? 2 : 1) && (answers.asked.size() == 1 || answers.asked.get(1).contains("Save the key")),
			"it asks whether to save it only where it can be", answers.asked.toString());
		login.accepted(key, "0123-abcd");
		check(!login.hasSaved(key), "answered no: not saved", "");

		// refused: it says why, and asks again
		said.reset();
		answers = new Answers(new String[] { "n" }, "another");
		login = new OsmTrackImport.KeyLogin(new PrintStream(said, true, "UTF-8"), answers, node);
		got = login.ask(key, "The key was refused.");
		text = new String(said.toByteArray(), StandardCharsets.UTF_8);
		check(text.contains(key.service + ": The key was refused."), "refused: it says why", text.trim());
		check("another".equals(got), "and asks again", String.valueOf(got));

		// nothing typed, or the input's end: no key
		login = new OsmTrackImport.KeyLogin(new PrintStream(new ByteArrayOutputStream(), true, "UTF-8"), new Answers(new String[0], "  "), node);
		got = login.ask(key, null);
		check(got == null, "no key typed: no key", String.valueOf(got));
		login = new OsmTrackImport.KeyLogin(new PrintStream(new ByteArrayOutputStream(), true, "UTF-8"), new Answers(new String[0]), node);
		got = login.ask(key, null);
		check(got == null, "the input's end: no key", String.valueOf(got));

		// looking for a saved key didn't make the preferences' node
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
