/*
 *   GameKeysCheck.java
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
package utils.check;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import utils.GameType;

/**
 * Checks what Check says about the keys and sections of a track file that the game
 * in use doesn't read (GameKeys, TrackLoader). It fails when:
 * <ul>
 * <li>a game doesn't read its track file's main sections and keys, or reads the
 * surfaces' colors (color R1, G1, B1), which no game does, or the Georeference,
 * which only TORCS does;</li>
 * <li>the name of a list's item (a segment, a surface, a camera...) counts as the
 * game's, so an item named oddly would be reported;</li>
 * <li>a key in the file that neither the editor nor the game reads isn't said to be
 * read by neither, and one the editor doesn't read but the game reads a key of the
 * same name isn't said so;</li>
 * <li>the surfaces' colors, which saving keeps, aren't reported once, as one message
 * with their three names and how many there are;</li>
 * <li>what the editor keeps for itself (Export ACC's settings, CSR's Georeference,
 * a side's barrier locked) is reported as not read by the game;</li>
 * <li>a message about sections the game doesn't read doesn't count them and their
 * keys.</li>
 * </ul>
 */
public class GameKeysCheck
{
	private static int failures = 0;

	public static void main(String[] args) throws Exception
	{
		names();
		listItems();
		sections();
		File track = new File(args[0]);
		File copy = File.createTempFile("gamekeys", ".xml");
		copy.deleteOnExit();
		try
		{
			// a track with: a key no one reads, one the games read a key of the same
			// name of, a segment named as no game's section, Export ACC's settings,
			// and a Georeference
			String text = new String(Files.readAllBytes(track.toPath()), StandardCharsets.UTF_8);
			text = text.replaceFirst("(<section name=\"Main Track\">)", "$1\n    <attnum name=\"friction bonus\" val=\"1\"/>\n"
				+ "    <attnum name=\"radius\" unit=\"m\" val=\"50\"/>");
			text = text.replaceFirst("(<section name=\"Track Segments\">\\s*<section name=\")[^\"]*", "$1odd segment");
			text = text.replaceFirst("(<section name=\"Terrain Generation\")\\s*/>", "$1>\n      <attnum name=\"acc group 1 distance\" unit=\"m\" val=\"100\"/>\n"
				+ "    </section>");
			text = text.replaceFirst("(\\s*<section name=\"Graphic\">)", "\n  <section name=\"Georeference\">\n"
				+ "    <attnum name=\"latitude\" unit=\"deg\" val=\"30.1\"/>\n    <attnum name=\"longitude\" unit=\"deg\" val=\"-97.6\"/>\n"
				+ "  </section>$1");
			Files.write(copy.toPath(), text.getBytes(StandardCharsets.UTF_8));
			for (GameType game : GameType.values())
				track(copy, game);
		}
		finally
		{
			copy.delete();
		}
		System.out.println(failures == 0 ? "all ok" : failures + " failed");
		System.exit(failures == 0 ? 0 : 1);
	}

	/** What each game reads, and what it doesn't */
	private static void names()
	{
		for (GameType game : GameType.values())
		{
			for (String name : new String[] { "Header", "Main Track", "Track Segments", "Surfaces", "Graphic", "Cameras", "Starting Grid", "Pits",
				"Left Side", "Right Border", "width", "radius", "texture name", "friction" })
				check(GameKeys.names(game).contains(name), game.getShortName() + " reads " + name);
			for (String name : new String[] { "color R1", "color G1", "color B1", "friction bonus" })
				check(!GameKeys.names(game).contains(name), game.getShortName() + " doesn't read " + name);
			check(GameKeys.names(game).contains("Georeference") == (game == GameType.TORCS), game.getShortName() + " reads Georeference: "
				+ (game == GameType.TORCS));
			check(GameKeys.unread(game, list("Surfaces", "road", "color R1"), false) == 2, game.getShortName()
				+ ": a surface's color R1 isn't read");
			check(GameKeys.unread(game, list("Georeference", "latitude"), false) == (game == GameType.TORCS ? -1 : 0), game.getShortName()
				+ ": Georeference/latitude " + (game == GameType.TORCS ? "is read" : "isn't read, at Georeference"));
		}
		check(GameKeys.isEditors(list("Graphic", "Terrain Generation", "acc group 1 distance")), "acc group 1 distance is the editor's");
		check(GameKeys.isEditors(list("Georeference", "latitude")), "the Georeference is the editor's");
		check(GameKeys.isEditors(list("Main Track", "Track Segments", "front", "Left Side", "barrier locked")), "barrier locked is the editor's");
		check(!GameKeys.isEditors(list("Header", "name")), "Header/name isn't the editor's");
	}

	/** A list's items have the track's names, not the game's */
	private static void listItems()
	{
		for (GameType game : GameType.values())
		{
			String g = game.getShortName() + ": ";
			check(GameKeys.unread(game, list("Main Track", "Track Segments", "front/a", "Left Side", "width"), false) == -1,
				g + "a segment's name, even with a slash, isn't the game's");
			check(GameKeys.unread(game, list("Cameras", "my camera"), true) == -1, g + "a camera (a section) has the track's name");
			check(GameKeys.unread(game, list("Surfaces", "color R1"), false) == 1, g + "a key in Surfaces itself isn't an item");
			check(GameKeys.unread(game, list("Main Track", "My Section"), true) == 1, g + "a section in Main Track isn't an item");
		}
	}

	/** What the messages say about sections the game doesn't read */
	private static void sections()
	{
		TrackLoader.NotRead one = new TrackLoader.NotRead(list("Main Track", "Foo", "a"), new int[] { 1, 10, 11 }, 1);
		one.add(list("Main Track", "Foo", "b"), 1);
		check(one.message(GameType.SPEED_DREAMS), "Line 10: section Main Track/Foo (2 keys): Speed Dreams doesn't read it; saving keeps it");
		List<String> front = list("Main Track", "Track Segments", "front", "Foo", "a");
		List<String> back = list("Main Track", "Track Segments", "back", "Foo", "a");
		check(TrackLoader.NotRead.place(front, 3).equals(TrackLoader.NotRead.place(back, 3)), "Foo in each segment is in one place");
		TrackLoader.NotRead each = new TrackLoader.NotRead(front, new int[] { 1, 2, 3, 20, 21 }, 3);
		each.add(list("Main Track", "Track Segments", "front", "Foo", "b"), 3);
		each.add(back, 3);
		check(each.message(GameType.TORCS), "Line 20: section Main Track/Track Segments/front/Foo (3 keys in 2 sections): TORCS doesn't read them; saving keeps them");
		TrackLoader.NotRead key = new TrackLoader.NotRead(list("Header", "foo"), new int[] { 1, 5 }, 1);
		check(key.message(GameType.CARS_SPORTS_RACING), "Line 5: Header/foo: Cars Sports Racing doesn't read it; saving keeps it");
	}

	/** What Check says about the track for a game, with CSR's experimental preference on */
	private static void track(File file, GameType game) throws Exception
	{
		LoadedTrack track = new LoadedTrack(game, "", "");
		track.setVariableBorderWidthPreference(true);
		track = TrackLoader.load(file, track, (title, message, error) -> {});
		List<String> messages = track.getTrackData().getUnusedKeys();
		String g = game.getShortName() + ": ";
		String name = game.getName();
		has(messages, "Line \\d+: Main Track/friction bonus: neither the editor nor " + name + " reads it, so saving removes it", g + "friction bonus");
		has(messages, "Line \\d+: Main Track/radius: the editor doesn't read it, so saving removes it, though " + name + " reads that name",
			g + "Main Track/radius");
		has(messages, "Line \\d+: Surfaces/road/color R1, color G1 and color B1 \\(12 keys in all\\): " + name
			+ " doesn't read them; saving keeps them", g + "the surfaces' colors, once");
		for (String message : messages)
		{
			if (message.endsWith("saving keeps it") || message.endsWith("saving keeps them"))
				check(message.contains("color R1"), g + "nothing else is reported as kept and not read: " + message);
		}
	}

	private static List<String> list(String... names)
	{
		return Arrays.asList(names);
	}

	private static void has(List<String> messages, String regex, String what)
	{
		for (String message : messages)
		{
			if (message.matches(regex))
			{
				check(true, what);
				return;
			}
		}
		check(false, what + ": no message like " + regex + " in " + messages);
	}

	private static void check(String actual, String expected)
	{
		check(actual.equals(expected), expected + (actual.equals(expected) ? "" : ", but it says: " + actual));
	}

	private static void check(boolean ok, String what)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what);
		if (!ok)
			failures++;
	}
}
