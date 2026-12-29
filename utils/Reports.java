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
 * step, so they sort in the order they were made and two can be compared. Each says
 * the editor's build (EditorJar.editor) and its run of the chain (Run), so a
 * report can be matched with the build that made it and the other reports of its
 * run.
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

	/**
	 * A run of the chain: the steps that make a track one after another, the
	 * OpenStreetMap import then the features, the pits, the background image and the
	 * elevation map as it asks for them, as the import command or the editor's Import
	 * runs them (beginChain). Every report of one run has its ID, so the reports of
	 * one run can be told from another's; a step run by itself is a run of its own.
	 */
	public static final class Run
	{
		/** its ID: 8 hex digits, at random */
		public final String	id;
		/** when it started (ISO 8601, local time, as a report's Saved line has it) */
		public final String	started;
		/** the step it started with, as a report's file name has it (such as "OSM track import") */
		public final String	step;
		/** when it started, to the ms */
		private final long	startedAt	= System.currentTimeMillis();
		/** what Check found at the end of each step of the run so far, by step (stepChecked) */
		private final java.util.Map<String, String>	steps	= new java.util.LinkedHashMap<String, String>();

		/**
		 * A run starting now.
		 *
		 * @param step the step it starts with
		 */
		Run(String step)
		{
			this.id = String.format("%08x", java.util.concurrent.ThreadLocalRandom.current().nextInt());
			this.started = LocalDateTime.now().withNano(0).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
			this.step = step;
		}

		/** @return the run as a report's Run line says it, like 7f3a9c21, started 2026-12-29T09:05:12 with the OSM track import */
		public String line()
		{
			return id + ", started " + started + " with the " + step;
		}

		/** @return how long since it started, s */
		public long seconds()
		{
			return (System.currentTimeMillis() - startedAt + 500) / 1000;
		}

		/** @return a folder's name for it: when it started, as a report's file name has it (sorts as it reads; Windows takes it) */
		public String folderName()
		{
			return started.replace('T', ' ').replace(':', '-');
		}

		@Override
		public String toString()
		{
			return line();
		}
	}

	/** the run of the chain going on (beginChain), or null */
	private static Run	chain;

	/**
	 * Notes what Check found at the end of a step, for the run of the chain going on:
	 * its reports list what Check found after each step of it so far. A step run by
	 * itself has its own Check in its report only.
	 *
	 * @param step the step, as its report's file name has it
	 * @param messages what Check found (messages)
	 */
	public static synchronized void stepChecked(String step, java.util.List<utils.check.CheckMessage> messages)
	{
		if (chain == null)
			return;
		int shown = 0;
		for (utils.check.CheckMessage m : messages)
			if (kind(m) < 0)
				shown++;
		// (a step reported again: its last)
		chain.steps.remove(step);
		chain.steps.put(step, messages.size() + (messages.size() == 1 ? " message, " : " messages, ") + shown + " shown at first, "
			+ chain.seconds() + " s into the run");
	}

	/**
	 * Starts a run of the chain: the steps' reports from now until endChain are of
	 * this run (run).
	 *
	 * @param step the step it starts with, as a report's file name has it
	 * @return the run
	 */
	public static synchronized Run beginChain(String step)
	{
		chain = new Run(step);
		return chain;
	}

	/**
	 * Ends a run of the chain: the steps after it are runs of their own, or of the
	 * next chain.
	 *
	 * @param run the run (beginChain); one that's already ended (another begun since) is left as it is
	 */
	public static synchronized void endChain(Run run)
	{
		if (chain == run)
			chain = null;
	}

	/**
	 * The run a step's report is of: the chain's while one goes on, else a run of the
	 * step's own.
	 *
	 * @param step the step, as its report's file name has it
	 * @return the run
	 */
	public static synchronized Run run(String step)
	{
		return chain != null ? chain : new Run(step);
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
			int kind = kind(m);
			(kind < 0 ? shown : hidden.get(kind)).add(tagged(m));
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
	 * A message as a report lists it: its tag (the check that gave it), then its text.
	 *
	 * @param m the message
	 * @return like [cracks] Segment curve 12: ...; the text alone when it has no tag
	 */
	public static String tagged(utils.check.CheckMessage m)
	{
		return (m.getTag() != null ? "[" + m.getTag() + "] " : "") + m.getText().trim();
	}

	/**
	 * The kind of message Check hides at first that a message is (check).
	 *
	 * @param m the message
	 * @return 0 for an object's file, 1 for converting a texture to png, 2 for what
	 *         saving changes or the game doesn't read, 3 for a texture not found; -1 for
	 *         one Check shows at first
	 */
	private static int kind(utils.check.CheckMessage m)
	{
		boolean[] is = { m.isObjectFile(), m.isPng(), m.isSaving(), m.isTexture() };
		for (int i = 0; i < is.length; i++)
			if (is[i])
				return i;
		return -1;
	}

	/**
	 * The input data's identity, for a report: the files in the track's source folder
	 * (what was downloaded or read for the track, kept there), each with its size,
	 * when it was written and the start of its SHA-256, so two runs can be told to have
	 * read the same data or not.
	 */
	public static final class Inputs
	{
		/** a line each: name, size, time, hash */
		private final java.util.List<String>	files	= new java.util.ArrayList<String>();
		/** the hash of their names and hashes together */
		private final String					all;

		/**
		 * The files in a folder, by name (not those in folders inside it).
		 *
		 * @param folder the folder, or null
		 */
		Inputs(File folder)
		{
			StringBuilder lines = new StringBuilder();
			File[] list = folder == null ? null : folder.listFiles(File::isFile);
			if (list != null)
			{
				java.util.Arrays.sort(list, (x, y) -> x.getName().compareTo(y.getName()));
				for (File file : list)
				{
					String hash = sha256(file);
					files.add(file.getName() + ": " + identity(file, hash));
					lines.append(file.getName()).append(' ').append(hash).append('\n');
				}
			}
			all = files.isEmpty() ? null : sha256(lines.toString().getBytes(StandardCharsets.UTF_8)).substring(0, 12);
		}

		/** @return a line for the heading: how many files, and their hash together */
		String summary()
		{
			return files.isEmpty() ? "none in the track's source folder"
				: files.size() + (files.size() == 1 ? " file" : " files") + " in the track's source folder, together sha256 " + all + " (each at the end)";
		}

		/** @return the files, a heading then a line each, each ending with a line break; nothing for none */
		String lines()
		{
			if (files.isEmpty())
				return "";
			StringBuilder b = new StringBuilder("Input data (the track's source folder as this report was saved: each file's size, when it was written,"
				+ " and the start of its SHA-256)\n");
			for (String line : files)
				b.append("  ").append(line).append('\n');
			return b.toString();
		}
	}

	/**
	 * A file's identity, for a report: its size, when it was written and the start of
	 * its SHA-256.
	 *
	 * @param file the file
	 * @param hash its SHA-256 (sha256), or null to work it out
	 * @return like 595 KB, written 2026-12-27 21:33:12, sha256 0123456789ab
	 */
	public static String identity(File file, String hash)
	{
		String h = hash != null ? hash : sha256(file);
		return String.format(java.util.Locale.US, "%,d KB, written %s, sha256 %s", (file.length() + 1023) / 1024,
			LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(file.lastModified()), java.time.ZoneId.systemDefault()).withNano(0)
				.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).replace('T', ' '),
			h.length() > 12 ? h.substring(0, 12) : h);
	}

	/** @return a file's SHA-256 in lower case hex, or "not readable" */
	static String sha256(File file)
	{
		try (java.io.InputStream in = new java.io.FileInputStream(file))
		{
			java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
			byte[] buffer = new byte[65536];
			for (int n; (n = in.read(buffer)) > 0;)
				md.update(buffer, 0, n);
			return hex(md.digest());
		}
		catch (IOException | java.security.NoSuchAlgorithmException e)
		{
			return "not readable";
		}
	}

	/** @return the bytes' SHA-256 in lower case hex */
	static String sha256(byte[] bytes)
	{
		try
		{
			return hex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
		}
		catch (java.security.NoSuchAlgorithmException e)
		{
			throw new IllegalStateException(e);
		}
	}

	/** @return the bytes in lower case hex */
	private static String hex(byte[] bytes)
	{
		StringBuilder b = new StringBuilder();
		for (byte x : bytes)
			b.append(String.format("%02x", x & 0xff));
		return b.toString();
	}

	/**
	 * What a step couldn't do or left unfinished, for its report: each with where it
	 * is, a line each.
	 *
	 * @param items the lines (none: nothing failed)
	 * @return the lines, a heading then a line each, each ending with a line break
	 */
	public static String unfinished(java.util.List<String> items)
	{
		StringBuilder b = new StringBuilder("Failed or left unfinished: ").append(items.isEmpty() ? "nothing" : String.valueOf(items.size())).append('\n');
		for (String item : items)
			b.append("  ").append(item.replaceAll("\\R", "\n    ")).append('\n');
		return b.toString();
	}

	/**
	 * The downloads that failed, from a step's downloads as its report has them (each
	 * what was asked for, then its result on the lines after, indented), for what
	 * failed or was left unfinished (unfinished).
	 *
	 * @param downloads the downloads, or null
	 * @return a line each: download, what was asked for, and why it failed
	 */
	public static java.util.List<String> failedDownloads(String downloads)
	{
		java.util.List<String> failed = new java.util.ArrayList<String>();
		if (downloads != null)
			for (String entry : downloads.split("\\R(?=\\S)"))
			{
				String[] lines = entry.split("\\R\\s*", 2);
				if (lines.length == 2 && lines[1].trim().startsWith("failed"))
					failed.add("download: " + lines[0].trim() + ": " + lines[1].trim().replaceAll("\\s*\\R\\s*", " "));
			}
		return failed;
	}

	/**
	 * A report's figures: a plain block of numbers, one a line, each named the same in
	 * every report of its step, to compare one run with another (with diff, say). The
	 * track's (track), what Check found (check), and the step's own.
	 */
	public static final class Figures
	{
		/** how many words of a message its sort has (sort) */
		private static final int					SORT_WORDS	= 8;
		/** the figures by name, in the order they were added */
		private final java.util.Map<String, String>	values	= new java.util.LinkedHashMap<String, String>();
		/** the few worst places for a figure, by its name */
		private final java.util.Map<String, String>	worst	= new java.util.LinkedHashMap<String, String>();
		/** how many worst places a figure has at most */
		static final int								WORST	= 5;

		/**
		 * Adds the few worst places for a figure, worst first.
		 *
		 * @param name the figure's name
		 * @param places the places, worst first (WORST of them at most are kept)
		 * @return these figures
		 */
		public Figures worst(String name, java.util.List<String> places)
		{
			if (!places.isEmpty())
				worst.put(name, String.join("; ", places.subList(0, Math.min(WORST, places.size()))));
			return this;
		}

		/**
		 * Adds a figure.
		 *
		 * @param name its name
		 * @param value an int, a double (written to 0.01) or text
		 * @return these figures
		 */
		public Figures add(String name, Object value)
		{
			values.put(name, value instanceof Double || value instanceof Float
				? String.format(java.util.Locale.US, "%.2f", ((Number) value).doubleValue()).replaceFirst("\\.?0+$", "") : String.valueOf(value));
			return this;
		}

		/**
		 * Adds another's figures, after these.
		 *
		 * @param other the figures
		 * @return these figures
		 */
		public Figures addAll(Figures other)
		{
			values.putAll(other.values);
			worst.putAll(other.worst);
			return this;
		}

		/**
		 * Adds the track's figures: its segments (straights and curves), and the lap's
		 * length along their center lines, as the game builds them (a spiral in steps).
		 *
		 * @param context the track
		 * @return these figures
		 */
		public Figures track(utils.check.TrackContext context)
		{
			utils.SegmentVector segments = context.getTrackData() == null ? null : context.getTrackData().getSegments();
			int straights = 0;
			double lap = 0;
			double step = segments == null ? Double.NaN : context.getTrackData().getMainTrack().getProfilStepsLength();
			if (!(step > 0))
				step = utils.circuit.MainTrack.DEFAULT_PROFIL_STEPS_LENGTH;
			if (segments != null)
				for (utils.circuit.Segment s : segments)
				{
					if (s instanceof utils.circuit.Straight)
						straights++;
					if (s instanceof utils.circuit.Curve)
					{
						utils.circuit.Curve c = (utils.circuit.Curve) s;
						lap += TrackFitter.Spiral.length(c.getRadiusStart(), c.getValidRadiusEnd(), c.getArcRad(), step);
					}
					else
						lap += s.getLength();
				}
			int n = segments == null ? 0 : segments.size();
			return add("segments", n).add("straights", straights).add("curves", n - straights).add("lap length (m)", lap);
		}

		/**
		 * Adds an OpenStreetMap import's fit's figures (TrackFitter.Result).
		 *
		 * @param fit the fit
		 * @return these figures
		 */
		public Figures fit(TrackFitter.Result fit)
		{
			if (fit.endOffsets != null && fit.endOffsets.length == fit.segments.size() + 1)
			{
				Integer[] order = new Integer[fit.segments.size()];
				for (int i = 0; i < order.length; i++)
					order[i] = i;
				java.util.Arrays.sort(order, (x, y) -> Double.compare(fit.endOffsets[y], fit.endOffsets[x]));
				java.util.List<String> places = new java.util.ArrayList<String>();
				for (int i : order)
					places.add(String.format(java.util.Locale.US, "%s's start %.2f m", fit.segments.get(i).getName(), fit.endOffsets[i]));
				worst("fit offset from the data, at segment ends", places);
			}
			return add("fit length (m)", fit.length).add("fit straights", fit.straights).add("fit curves", fit.curves).add("fit spirals", fit.spirals)
				.add("fit spiral corners", fit.spiralCorners).add("fit tight curves made wider", fit.tightCurves).add("fit drift stretches", fit.driftStretches)
				.add("fit largest offset (m)", fit.maxOffset).add("fit mean offset (m)", fit.meanOffset).add("fit typical width (m)", fit.typicalWidth)
				.add("fit narrowest (m)", fit.minWidth).add("fit widest (m)", fit.maxWidth)
				.add("fit lowest (m)", fit.minHeight == Double.MAX_VALUE ? 0.0 : fit.minHeight)
				.add("fit highest (m)", fit.maxHeight == -Double.MAX_VALUE ? 0.0 : fit.maxHeight).add("fit warnings", fit.warnings.size());
		}

		/**
		 * Adds what Check found: how many messages, how many it shows at first and of
		 * each kind it hides at first, how many new and gone since the step began, and
		 * how many of each kind (its tag), in order.
		 *
		 * @param messages what Check found (messages)
		 * @param changes what the step changed in it (changes), or null
		 * @return these figures
		 */
		public Figures check(java.util.List<utils.check.CheckMessage> messages, Changes changes)
		{
			int[] kinds = new int[4];
			int shown = 0;
			java.util.Map<String, Integer> sorts = new java.util.TreeMap<String, Integer>();
			// the segments with the most messages of each tag: the worst places
			java.util.Map<String, java.util.Map<String, Integer>> places = new java.util.TreeMap<String, java.util.Map<String, Integer>>();
			for (utils.check.CheckMessage m : messages)
			{
				utils.circuit.Segment segment = m.getSubject() == null ? null : m.getSubject().getSegment();
				if (segment != null && kind(m) < 0)
					places.computeIfAbsent(m.getTag() != null ? m.getTag() : "untagged", t -> new java.util.LinkedHashMap<String, Integer>())
						.merge(segment.getName(), 1, Integer::sum);
				int kind = kind(m);
				if (kind < 0)
					shown++;
				else
					kinds[kind]++;
				// (by its kind; one without: by its sort)
				sorts.merge(m.getTag() != null ? "[" + m.getTag() + "]" : sort(m.getText()), 1, Integer::sum);
			}
			add("check messages", messages.size()).add("check shown at first", shown).add("check objects' files", kinds[0])
				.add("check textures to png", kinds[1]).add("check what saving changes", kinds[2]).add("check textures not found", kinds[3]);
			if (changes != null)
				add("check new", changes.brought.size()).add("check gone", changes.gone.size());
			for (java.util.Map.Entry<String, Integer> e : sorts.entrySet())
				add("check " + e.getKey(), e.getValue());
			for (java.util.Map.Entry<String, java.util.Map<String, Integer>> e : places.entrySet())
			{
				java.util.List<java.util.Map.Entry<String, Integer>> by = new java.util.ArrayList<java.util.Map.Entry<String, Integer>>(e.getValue().entrySet());
				// the most first; as many: in the track's order
				java.util.Collections.sort(by, (x, y) -> y.getValue() - x.getValue());
				java.util.List<String> words = new java.util.ArrayList<String>();
				for (java.util.Map.Entry<String, Integer> p : by)
					words.add(p.getKey() + " (" + p.getValue() + ")");
				worst("check [" + e.getKey() + "] messages, by segment", words);
			}
			return this;
		}

		/**
		 * The sort of message Check gives, to count them by: its text without its
		 * subject (Segment curve 12:), up to its first colon or full stop, its numbers
		 * #, its segments segment #, its hand left/right, its first SORT_WORDS words
		 * (segments' other names come later).
		 *
		 * @param text the message
		 * @return its sort
		 */
		static String sort(String text)
		{
			String s = text.trim().replaceAll("\\R.*", "").replaceFirst("^[A-Z][^:]{0,60}?(segment|Segment) [^:]+: ", "")
				.replaceFirst("^(Segment|Terrain|Track|Pit|Camera|Surface|Object|Line \\d+)[^:]{0,40}: ", "");
			int end = s.length();
			for (String stop : new String[] { ": ", ". " })
			{
				int i = s.indexOf(stop);
				if (i > 0 && i < end)
					end = i;
			}
			s = s.substring(0, end).replaceFirst("\\.$", "").replaceAll("\\b(curve|straight|segment)s? [^ ,;:()]*\\d[^ ,;:()]*", "segment #")
				.replaceAll("-?\\d+(\\.\\d+)?", "#").replaceAll("\\b(left|right)\\b", "left/right").trim();
			String[] words = s.split("\\s+");
			return words.length <= SORT_WORDS ? s : String.join(" ", java.util.Arrays.copyOf(words, SORT_WORDS)).replaceFirst("[,;]$", "");
		}

		/** @return the figures, a heading then one a line (name: value), each ending with a line break */
		public String lines()
		{
			StringBuilder b = new StringBuilder("Figures (one a line, each named the same in every report of this step, to compare runs)\n");
			for (java.util.Map.Entry<String, String> e : values.entrySet())
				b.append("  ").append(e.getKey()).append(": ").append(e.getValue()).append('\n');
			if (!worst.isEmpty())
			{
				b.append("Worst places (the few worst for each figure, worst first)\n");
				for (java.util.Map.Entry<String, String> e : worst.entrySet())
					b.append("  ").append(e.getKey()).append(": ").append(e.getValue()).append('\n');
			}
			return b.toString();
		}
	}

	/**
	 * What Check finds after each stage of a step, for its report (lines): how many
	 * messages after the stage, how many of them Check shows at first, and how many
	 * are new and gone since the stage before (changes, as the step's report finds
	 * them since the step), so the stage that brought a message (or took it away) can
	 * be told. The step notes each stage that changed something (done), and has Check
	 * count them where its track's shapes are worked out (count): the stages done
	 * since are counted together.
	 */
	public static final class Stages
	{
		/** what Check found after the last stage counted (before the step at first), or null */
		private Found					last;
		/** a line for each count */
		private final java.util.List<String>	lines	= new java.util.ArrayList<String>();
		/** the stages done since the last count */
		private final java.util.List<String>	pending	= new java.util.ArrayList<String>();
		/** when the stages since the last count began (System.nanoTime) */
		private long							clock	= System.nanoTime();

		/**
		 * None counted yet.
		 *
		 * @param before what Check found before the step (found), or null when it wasn't run
		 */
		public Stages(Found before)
		{
			last = before;
			if (before != null)
				lines.add(line("before it", before, null));
		}

		/**
		 * Starts timing the stages again from now (after a wait for the person, say):
		 * the next count's time is from here.
		 */
		public void clock()
		{
			clock = System.nanoTime();
		}

		/**
		 * Notes a stage that changed something: counted at the next count.
		 *
		 * @param what what it did, like "12 segments split where barriers or kerbs end"
		 */
		public void done(String what)
		{
			pending.add(what);
		}

		/**
		 * Counts the stages done since the last count, if any: Check runs.
		 *
		 * @param check what Check finds now (found: the track's shapes worked out)
		 */
		public void count(java.util.function.Supplier<Found> check)
		{
			if (pending.isEmpty())
				return;
			long started = System.nanoTime();
			counted(check.get(), started);
			// (Check's time isn't the next stages')
			clock = System.nanoTime();
		}

		/**
		 * Counts the stages done since the last count, if any, with what Check has found
		 * (at the step's end: what its report has).
		 *
		 * @param now what Check finds now
		 */
		public void counted(Found now)
		{
			counted(now, System.nanoTime());
		}

		/**
		 * Counts the stages done since the last count, with what Check found, Check
		 * started when the stages were done.
		 *
		 * @param now what Check found
		 * @param checked when Check started (System.nanoTime): the stages took till then, Check since
		 */
		public void counted(Found now, long checked)
		{
			if (pending.isEmpty())
				return;
			lines.add(line("after " + String.join(", then ", pending), now, last != null ? changes(last, now) : null)
				+ String.format(java.util.Locale.US, " (%.1f s; Check %.1f s)", (checked - clock) / 1e9, (System.nanoTime() - checked) / 1e9));
			pending.clear();
			last = now;
		}

		/** @return how many counts there are, to go back to (back) */
		public int mark()
		{
			return lines.size();
		}

		/**
		 * Goes back to a count, as the stages after it were undone (a step that failed).
		 *
		 * @param mark the count (mark)
		 * @param found what Check found then
		 */
		public void back(int mark, Found found)
		{
			while (lines.size() > mark)
				lines.remove(lines.size() - 1);
			pending.clear();
			last = found;
		}

		/** @return what Check found at the last count */
		public Found last()
		{
			return last;
		}

		/**
		 * The counts, for the step's report.
		 *
		 * @return the lines, a heading then a line a count, each ending with a line
		 *         break; nothing when there's no stage counted
		 */
		public String lines()
		{
			boolean counted = false;
			for (String line : lines)
				counted |= line.startsWith("  after ");
			if (!counted)
				return "";
			StringBuilder b = new StringBuilder("Check after each stage (messages; how many Check shows at first; new and gone since the stage before;"
				+ " how long the stages took, and Check)\n");
			for (String line : lines)
				b.append(line).append('\n');
			return b.toString();
		}

		/** @return a count's line */
		private static String line(String when, Found found, Changes changes)
		{
			int shown = 0;
			for (utils.check.CheckMessage m : found.messages)
				if (kind(m) < 0)
					shown++;
			return "  " + when + ": " + found.messages.size() + (found.messages.size() == 1 ? " message" : " messages") + ", " + shown + " shown at first"
				+ (changes != null ? ", " + changes.brought.size() + " new, " + changes.gone.size() + " gone" : "");
		}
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
		/** the messages Check finds now that it didn't before the step, as a report lists them (tagged) */
		public final java.util.List<String>			brought	= new java.util.ArrayList<String>();
		/** the messages Check found before the step that it doesn't now, as a report lists them (tagged) */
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
		// (each text and its key once: a step's stages compare a few thousand messages)
		String[] was = new String[b], wasKey = new String[b];
		for (int i = 0; i < b; i++)
		{
			was[i] = before.messages.get(i).getText().trim();
			wasKey[i] = sameAs(was[i]);
		}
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
					if ((pass == 0 ? was[i].equals(text) : wasKey[i].equals(key)) && samePlace(before.places.get(i), after.places.get(j)))
					{
						used[i] = true;
						matched[j] = true;
					}
				}
			}
		for (int j = 0; j < a; j++)
			if (!matched[j])
				changes.brought.add(tagged(after.messages.get(j)));
		for (int i = 0; i < b; i++)
			if (!used[i])
				changes.gone.add(tagged(before.messages.get(i)));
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
	 * Saves a report in the track's reports folder, of the run going on (run).
	 *
	 * @param trackPath the track's folder (Properties.getPath)
	 * @param step the step, as the file's name has it (such as "OSM track import")
	 * @param track the track's name
	 * @param text the report: what the step's popup says, then what it used
	 * @return the file written
	 */
	public static File save(String trackPath, String step, String track, String text) throws IOException
	{
		return save(trackPath, step, track, run(step), text);
	}

	/**
	 * Saves a report in the track's reports folder, with a heading: the step, the
	 * track, when it was saved, the editor that made it and its build
	 * (EditorJar.editor), and the run of the chain it's of.
	 *
	 * @param trackPath the track's folder (Properties.getPath)
	 * @param step the step, as the file's name has it (such as "OSM track import")
	 * @param track the track's name
	 * @param run the run it's of (run, when the step started or ended: Save report is
	 *            pressed later)
	 * @param text the report: what the step's popup says, then what it used
	 * @return the file written
	 */
	public static File save(String trackPath, String step, String track, Run run, String text) throws IOException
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
		b.append("Editor: ").append(EditorJar.editor()).append('\n');
		b.append("Run: ").append(run.line()).append("; this report ").append(run.seconds()).append(" s into it\n");
		Inputs inputs = new Inputs(SourceFolder.of(trackPath));
		b.append("Input data: ").append(inputs.summary()).append('\n');
		b.append('\n').append(text.trim()).append('\n');
		java.util.Map<String, String> steps;
		synchronized (Reports.class)
		{
			steps = new java.util.LinkedHashMap<String, String>(run.steps);
		}
		if (steps.size() > 1)
		{
			b.append("\nCheck after each step of this run so far (messages; how many Check shows at first; when)\n");
			for (java.util.Map.Entry<String, String> e : steps.entrySet())
				b.append("  ").append(e.getKey()).append(": ").append(e.getValue()).append('\n');
		}
		b.append('\n').append(inputs.lines());
		SourceFolder.makeFolderOf(file);
		// the system's own line ends: a Windows editor shows it as written
		Files.write(file.toPath(), b.toString().replaceAll("\\R", System.lineSeparator()).getBytes(StandardCharsets.UTF_8));
		return file;
	}
}
