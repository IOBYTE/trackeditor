/*
 *   Reports.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * The reports of the steps that make a track (the OpenStreetMap import, and later
 * the features, the pits and track generation), kept as text files in the
 * track's reports folder: one file a report, named for when it was saved and its
 * step, so they sort in the order they were made and two can be compared.
 */
public final class Reports
{
	/** the folder's name in the track's folder */
	public static final String				NAME	= "reports";

	/** the time at the start of a report's file name: sorts as it reads, and Windows takes it */
	private static final DateTimeFormatter	STAMP	= DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss");

	private Reports()
	{
	}

	/** @return the reports folder of the track in trackPath, or null when there's no track folder */
	public static File folder(String trackPath)
	{
		return trackPath == null || trackPath.isEmpty() ? null : new File(trackPath, NAME);
	}

	/**
	 * @return what Check finds on the track as it is now (utils.check.TrackChecker),
	 *         for a step's report: how many messages, then each one, the ones Check
	 *         shows at first, then the kinds it hides at first (objects' files,
	 *         converting textures to png, what saving changes, textures not found)
	 */
	public static String check(utils.check.TrackContext context)
	{
		return check(messages(context));
	}

	/**
	 * What Check finds on a track, for a step's report (check, and found to compare
	 * it with what it found before the step).
	 *
	 * @param context the track
	 * @return its messages, as Check has them, without its last line ("Checking
	 *         complete!")
	 */
	public static java.util.List<utils.check.CheckMessage> messages(utils.check.TrackContext context)
	{
		java.util.List<utils.check.CheckMessage> all = new utils.check.TrackChecker(context).check();
		all.removeIf(m -> m.getSubject() == null && "Checking complete!".equals(m.getText().trim()));
		return all;
	}

	/**
	 * What Check found, for a step's report: how many messages, then each one, the
	 * ones Check shows at first, then the kinds it hides at first (objects' files,
	 * converting textures to png, what saving changes and what the game doesn't read,
	 * textures not found).
	 *
	 * @param all the messages (messages)
	 * @return the lines, each ending with a line break
	 */
	public static String check(java.util.List<utils.check.CheckMessage> all)
	{
		String[] kinds = { "Objects' files", "Converting textures to png", "What saving changes, and what the game doesn't read", "Textures not found" };
		java.util.List<java.util.List<String>> hidden = new java.util.ArrayList<java.util.List<String>>();
		for (int i = 0; i < kinds.length; i++)
			hidden.add(new java.util.ArrayList<String>());
		java.util.List<String> shown = new java.util.ArrayList<String>();
		for (utils.check.CheckMessage m : all)
		{
			boolean[] is = { m.isObjectFile(), m.isPng(), m.isSaving(), m.isTexture() };
			int kind = -1;
			for (int i = 0; i < is.length && kind < 0; i++)
				if (is[i])
					kind = i;
			(kind < 0 ? shown : hidden.get(kind)).add(m.getText().trim());
		}
		StringBuilder b = new StringBuilder();
		b.append(all.size()).append(all.size() == 1 ? " message" : " messages").append(", ").append(shown.size()).append(" shown by Check at first\n");
		for (String text : shown)
			b.append("  ").append(text.replaceAll("\\R", "\n    ")).append('\n');
		for (int i = 0; i < kinds.length; i++)
		{
			if (hidden.get(i).isEmpty())
				continue;
			b.append(kinds[i]).append(" (Check hides them at first): ").append(hidden.get(i).size()).append('\n');
			for (String text : hidden.get(i))
				b.append("  ").append(text.replaceAll("\\R", "\n    ")).append('\n');
		}
		return b.toString();
	}

	/**
	 * What a step changed in what Check finds, for its report (changes): the
	 * messages Check finds now that it didn't before the step, and the ones it found
	 * before that it doesn't now.
	 */
	public static final class Changes
	{
		/** how many messages Check found before the step */
		public final int								before;
		/** the messages Check finds now that it didn't before the step, as Check has them */
		public final java.util.List<String>			brought	= new java.util.ArrayList<String>();
		/** the messages Check found before the step that it doesn't now */
		public final java.util.List<String>			gone	= new java.util.ArrayList<String>();

		/**
		 * None yet: changes adds them.
		 *
		 * @param before how many messages Check found before the step
		 */
		private Changes(int before)
		{
			this.before = before;
		}

		/**
		 * The changes, for the report.
		 *
		 * @param step what the step is called in them ("the import")
		 * @return the lines, each ending with a line break: how many are new, each one,
		 *         then how many are gone, each one
		 */
		public String lines(String step)
		{
			StringBuilder b = new StringBuilder();
			b.append("New since ").append(step).append(": ").append(brought.isEmpty() ? "none" : String.valueOf(brought.size())).append(" (Check found ")
				.append(before).append(before == 1 ? " message" : " messages").append(" before it)\n");
			for (String text : brought)
				b.append("  ").append(text.replaceAll("\\R", "\n    ")).append('\n');
			b.append("Gone since ").append(step).append(": ").append(gone.isEmpty() ? "none" : String.valueOf(gone.size())).append('\n');
			for (String text : gone)
				b.append("  ").append(text.replaceAll("\\R", "\n    ")).append('\n');
			return b.toString();
		}
	}

	/** how far apart two messages' segments may be and the messages still be the same one before and after a step, m (changes) */
	private static final double	SAME_PLACE	= 10;

	/**
	 * What Check found on a track at one time (found), and where each message's
	 * segment was then: to compare with what it finds after a step (changes). The
	 * places are kept as they were, as the step moves, splits and renumbers the
	 * segments.
	 */
	public static final class Found
	{
		/** the messages, as Check has them (messages) */
		public final java.util.List<utils.check.CheckMessage>	messages;
		/** where each one's segment's center line started and ended (x, y, x, y in the track's frame), null for one about no segment */
		private final java.util.List<double[]>				places	= new java.util.ArrayList<double[]>();

		/**
		 * The messages, and where their segments are now.
		 *
		 * @param messages the messages (messages)
		 */
		private Found(java.util.List<utils.check.CheckMessage> messages)
		{
			this.messages = messages;
			for (utils.check.CheckMessage m : messages)
			{
				utils.check.Subject s = m.getSubject();
				utils.circuit.Segment segment = s != null && s.getKind() == utils.check.Subject.Kind.SEGMENT ? s.getSegment() : null;
				places.add(segment == null ? null
					: new double[] { segment.startTrackCenter.x, segment.startTrackCenter.y, segment.endTrackCenter.x, segment.endTrackCenter.y });
			}
		}
	}

	/**
	 * What Check finds on a track now, with where each message's segment is (Found).
	 *
	 * @param context the track
	 * @return the messages, and their places
	 */
	public static Found found(utils.check.TrackContext context)
	{
		return new Found(messages(context));
	}

	/**
	 * What a step changed in what Check finds. A message after it is the same as one
	 * before when the two read the same, or differ only in their numbers (a
	 * segment's number, as the segments after one split are renumbered, a distance
	 * or a position), and are about the same place: their segments no more than
	 * SAME_PLACE m apart, or both about no segment. So a step that splits segments
	 * doesn't make every message after the split new, and a problem that moves from
	 * one corner to another is new there and gone from the other. Those that read the
	 * same are matched first.
	 *
	 * @param before what Check found before the step (found)
	 * @param after what it finds now
	 * @return the messages the step brought, and the ones it took away
	 */
	public static Changes changes(Found before, Found after)
	{
		Changes changes = new Changes(before.messages.size());
		int b = before.messages.size(), a = after.messages.size();
		boolean[] used = new boolean[b], matched = new boolean[a];
		// the same text first, then the same but for their numbers
		for (int pass = 0; pass < 2; pass++)
			for (int j = 0; j < a; j++)
			{
				if (matched[j])
					continue;
				String text = after.messages.get(j).getText().trim(), key = sameAs(text);
				for (int i = 0; i < b && !matched[j]; i++)
				{
					if (used[i])
						continue;
					String was = before.messages.get(i).getText().trim();
					if ((pass == 0 ? was.equals(text) : sameAs(was).equals(key)) && samePlace(before.places.get(i), after.places.get(j)))
					{
						used[i] = true;
						matched[j] = true;
					}
				}
			}
		for (int j = 0; j < a; j++)
			if (!matched[j])
				changes.brought.add(after.messages.get(j).getText().trim());
		for (int i = 0; i < b; i++)
			if (!used[i])
				changes.gone.add(before.messages.get(i).getText().trim());
		return changes;
	}

	/**
	 * Whether two messages are about the same place (changes): both about no
	 * segment, or about segments no more than SAME_PLACE m apart (one split from the
	 * other overlaps it).
	 *
	 * @param p where one's segment's center line started and ended (Found), null for none
	 * @param q the other's
	 * @return whether they're the same place
	 */
	private static boolean samePlace(double[] p, double[] q)
	{
		if (p == null || q == null)
			return p == q;
		double apart = Math.min(Math.min(java.awt.geom.Line2D.ptSegDist(p[0], p[1], p[2], p[3], q[0], q[1]),
			java.awt.geom.Line2D.ptSegDist(p[0], p[1], p[2], p[3], q[2], q[3])),
			Math.min(java.awt.geom.Line2D.ptSegDist(q[0], q[1], q[2], q[3], p[0], p[1]), java.awt.geom.Line2D.ptSegDist(q[0], q[1], q[2], q[3], p[2], p[3])));
		return apart <= SAME_PLACE;
	}

	/**
	 * A message's text with its numbers left out, to find the same message before and
	 * after a step (changes).
	 *
	 * @param text the text
	 * @return it with each number made #
	 */
	private static String sameAs(String text)
	{
		return text.trim().replaceAll("-?\\d+(\\.\\d+)?", "#");
	}

	/**
	 * Saves a report in the track's reports folder, with a heading: the step, the
	 * track, when it was saved and the editor that made it.
	 *
	 * @param trackPath the track's folder (Properties.getPath)
	 * @param step the step, as the file's name has it (such as "OSM track import")
	 * @param track the track's name
	 * @param text the report: what the step's popup says, then what it used
	 * @return the file written
	 */
	public static File save(String trackPath, String step, String track, String text) throws IOException
	{
		File folder = folder(trackPath);
		if (folder == null)
			throw new IOException("the track has no folder yet");
		LocalDateTime now = LocalDateTime.now().withNano(0);
		File file = new File(folder, now.format(STAMP) + " " + step + ".txt");
		// (two saved within the same second: the second gets a number)
		for (int n = 2; file.exists(); n++)
			file = new File(folder, now.format(STAMP) + " " + step + " " + n + ".txt");
		StringBuilder b = new StringBuilder();
		b.append(step).append(" report\n");
		b.append("Track: ").append(track).append('\n');
		b.append("Track folder: ").append(trackPath).append('\n');
		b.append("Saved: ").append(now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)).append('\n');
		String jar = EditorJar.created();
		b.append("Editor: ").append(Properties.getInstance().version).append(", jar created ").append(jar != null ? jar : "not known (not run from a jar)")
			.append('\n');
		b.append('\n').append(text.trim()).append('\n');
		SourceFolder.makeFolderOf(file);
		// the system's own line ends: a Windows editor shows it as written
		Files.write(file.toPath(), b.toString().replaceAll("\\R", System.lineSeparator()).getBytes(StandardCharsets.UTF_8));
		return file;
	}
}
