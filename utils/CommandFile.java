/*
 *   CommandFile.java
 *
 *    This program is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 */
package utils;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads a command file, for a command-line import (OsmTrackImport): sections of
 * values, as a dialog's report has them under "To run it again" (gui.CommandSection
 * writes them). Each line is one of these:
 * <ul>
 * <li>[name]: a section starts, up to the next one; the name trimmed</li>
 * <li>name = value: a value of the section it's in. The name is everything before
 * the first =, the value everything after it, each trimmed: a value may be empty,
 * and may have = and # in it</li>
 * <li># ...: a comment, the # first but for spaces</li>
 * <li>blank, or spaces only</li>
 * </ul>
 * The file is UTF-8, with or without a byte order mark, its lines ending in CRLF,
 * LF or CR.
 */
public final class CommandFile
{
	/** A name = value line of the section read. */
	public static final class Value
	{
		/** the name, trimmed */
		public final String	name;
		/** the value, trimmed: empty when there's nothing after the = */
		public final String	value;
		/** the file's line it's on, from 1 */
		public final int	line;

		/**
		 * A name = value line.
		 *
		 * @param name the name, trimmed
		 * @param value the value, trimmed
		 * @param line the file's line it's on, from 1
		 */
		Value(String name, String value, int line)
		{
			this.name = name;
			this.value = value;
			this.line = line;
		}
	}

	/**
	 * Gets a command file's section, line by line, as a dialog's report or the import
	 * command writes it (utils.geo.FeaturesImport.section, gui.CommandSection in a
	 * dialog: Text without one).
	 */
	public interface Section
	{
		/**
		 * Adds a value.
		 *
		 * @param name its name
		 * @param value its value, as a command file has it
		 */
		void line(String name, Object value);

		/**
		 * Adds a comment.
		 *
		 * @param comment the comment
		 */
		void comment(String comment);

		/**
		 * Adds an option's value.
		 *
		 * @param name its name
		 * @param control its control in the dialog (its field's name)
		 * @param value its value, as a command file has it
		 */
		void control(String name, String control, Object value);

		/**
		 * Options the dialog doesn't show for the track: no line.
		 *
		 * @param controls their controls in the dialog
		 */
		void hidden(String... controls);
	}

	/** A command file's section as text: its name in brackets, then its values and comments, a line each. */
	public static final class Text implements Section
	{
		/** the section so far */
		private final StringBuilder	text	= new StringBuilder();

		/**
		 * A section with only its name.
		 *
		 * @param name the section's name, as its [name] line has it
		 */
		public Text(String name)
		{
			text.append('[').append(name).append("]\n");
		}

		@Override
		public void line(String name, Object value)
		{
			text.append(name).append(" = ").append(value).append('\n');
		}

		@Override
		public void comment(String comment)
		{
			for (String line : comment.split("\\R"))
				text.append("# ").append(line).append('\n');
		}

		@Override
		public void control(String name, String control, Object value)
		{
			line(name, value);
		}

		@Override
		public void hidden(String... controls)
		{
			// (no line)
		}

		@Override
		public String toString()
		{
			return text.toString();
		}
	}

	/** A line that's none of a command file's, or a file that isn't UTF-8 text. */
	public static final class FormatException extends IOException
	{
		/** (an IOException's: serializable) */
		private static final long	serialVersionUID	= 1L;

		/** the file's line that's wrong, from 1 */
		public final int			line;

		/**
		 * What's wrong, and where.
		 *
		 * @param line the file's line that's wrong, from 1
		 * @param message what's wrong with it
		 */
		FormatException(int line, String message)
		{
			super(message);
			this.line = line;
		}
	}

	/** None are made: read is all there is. */
	private CommandFile()
	{
	}

	/**
	 * Reads one section's values. Every line is read, so a line that's none of a
	 * command file's is found in any section, and before the first one; the values
	 * before the first section and in the other sections are left out.
	 *
	 * @param file the command file
	 * @param section the section's name, as its [name] line has it
	 * @return the section's values in the file's order, those of every [name] line
	 *         with the name (none when it has none); null when there's no such line
	 * @throws FormatException for a line that's none of a command file's, or text
	 *             that isn't UTF-8, with the line
	 * @throws IOException when the file can't be read
	 */
	public static List<Value> read(File file, String section) throws IOException
	{
		String text = decode(Files.readAllBytes(file.toPath()));
		if (text.startsWith("\uFEFF"))
			text = text.substring(1);
		List<Value> values = new ArrayList<Value>();
		boolean in = false, found = false;
		String[] lines = text.split("\r\n|\n|\r", -1);
		for (int i = 0; i < lines.length; i++)
		{
			int line = i + 1;
			String t = lines[i].trim();
			if (t.isEmpty() || t.startsWith("#"))
				continue;
			if (t.startsWith("["))
			{
				if (t.length() < 2 || !t.endsWith("]"))
					throw notALine(line, t);
				in = t.substring(1, t.length() - 1).trim().equals(section);
				found |= in;
				continue;
			}
			int equals = t.indexOf('=');
			String name = equals < 0 ? "" : t.substring(0, equals).trim();
			if (name.isEmpty())
				throw notALine(line, t);
			if (in)
				values.add(new Value(name, t.substring(equals + 1).trim(), line));
		}
		return found ? values : null;
	}

	/**
	 * The problem with a line that's none of a command file's.
	 *
	 * @param line the file's line, from 1
	 * @param text what it has, trimmed
	 * @return the problem, the line's text in it
	 */
	private static FormatException notALine(int line, String text)
	{
		return new FormatException(line, "not a [section], a name = value line or a # comment: " + text);
	}

	/**
	 * The file's text, as UTF-8.
	 *
	 * @param bytes the file
	 * @return its text, a byte order mark kept
	 * @throws FormatException where it isn't UTF-8, with the line
	 */
	private static String decode(byte[] bytes) throws FormatException
	{
		CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
			.onUnmappableCharacter(CodingErrorAction.REPORT);
		ByteBuffer in = ByteBuffer.wrap(bytes);
		// (UTF-8 has no more characters than bytes)
		CharBuffer out = CharBuffer.allocate(bytes.length);
		CoderResult result = decoder.decode(in, out, true);
		if (!result.isError())
			result = decoder.flush(out);
		if (result.isError())
		{
			// the line the first byte that isn't UTF-8 is on: the line ends before it, a
			// CRLF counting once
			int line = 1;
			for (int i = 0; i < in.position(); i++)
				if (bytes[i] == '\n' || bytes[i] == '\r' && (i + 1 >= bytes.length || bytes[i + 1] != '\n'))
					line++;
			throw new FormatException(line, "not UTF-8 text");
		}
		out.flip();
		return out.toString();
	}
}
