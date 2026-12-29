/*
 *   CheckMessage.java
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

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A message of the track checks: its text, what it is about, and the kinds of
 * message the Check dialog can hide.
 */
public final class CheckMessage
{
	/**
	 * What the messages say about something in the file that saving removes: "saving
	 * removes it", or "saving for Speed Dreams removes it" (a game's name can have
	 * spaces); or that the game doesn't read, which saving keeps: "Speed Dreams
	 * doesn't read them; saving keeps them" (see TrackLoader)
	 */
	private static final Pattern	SAVING_MESSAGE		=
		Pattern.compile("\\bsaving (for .+? )?removes (it|this one)\\b|\\bdoesn't read (it|them); saving keeps (it|them)$");

	/** What the messages say about a texture that isn't found, the data folder set or not */
	private static final Pattern	TEXTURE_NOT_FOUND	= Pattern.compile(" texture .+ (not found$|isn't in the track's folder)");

	/** How the messages suggesting converting a texture to png end */
	public static final String		PNG_MESSAGE			= " should be converted to png format";

	/** what a side past a curve's center says (GameSides.insideCurve): Fix Folded Sides fixes it */
	public static final String		FOLDS				= "so the game folds the side and its barrier over";

	/** A value too large to be a number, as Java prints it: "Infinity", with its unit */
	private static final Pattern	INFINITY			= Pattern.compile("(-?)\\bInfinity( (m|deg))?\\b");

	/**
	 * A huge number as the messages print it: 13 digits or more (a trillion, which no
	 * track value is), with or without thousands separators, or in E notation
	 */
	private static final Pattern	HUGE_NUMBER			= Pattern.compile(
		"(?<![\\w.,])-?(?:\\d{1,3}(?:,\\d{3}){4,}|\\d{13,})(?:\\.\\d+)?(?![\\w,])|(?<![\\w.])-?\\d+(?:\\.\\d+)?E-?\\d+\\b");

	private final String			text;
	private final Subject			subject;
	// about an object's model: its AC3D file or textures
	private final boolean			objectFile;
	// only suggests converting an .rgb texture to png
	private final boolean			png;
	// says the file has something that saving removes, or that the game doesn't read
	private final boolean			saving;
	// says a texture isn't found
	private final boolean			texture;
	// says a side reaches past a curve's center
	private final boolean			fold;
	// its kind, as a short fixed tag (TrackChecker), or null
	private final String			tag;
	// the check that gave it (TrackChecker.check), or null
	private final String			group;

	/**
	 * @param subject what it is about, or null
	 * @param objectFile whether it's about an object's model: its AC3D file or textures
	 */
	public CheckMessage(String text, Subject subject, boolean objectFile)
	{
		this(text, subject, objectFile, null);
	}

	/**
	 * @param subject what it is about, or null
	 * @param objectFile whether it's about an object's model: its AC3D file or textures
	 * @param tag its kind, as a short fixed tag (like crack), or null
	 */
	public CheckMessage(String text, Subject subject, boolean objectFile, String tag)
	{
		this(text, subject, objectFile, tag, tag);
	}

	/**
	 * @param subject what it is about, or null
	 * @param objectFile whether it's about an object's model: its AC3D file or textures
	 * @param tag its kind, as a short fixed tag (like crack), or null
	 * @param group the check that gave it (like cracks), or null
	 */
	public CheckMessage(String text, Subject subject, boolean objectFile, String tag, String group)
	{
		this.tag = tag;
		this.group = group;
		text = readableNumbers(text);
		this.text = text;
		this.subject = subject;
		this.objectFile = objectFile;
		this.png = text.endsWith(PNG_MESSAGE);
		this.saving = SAVING_MESSAGE.matcher(text).find();
		this.texture = TEXTURE_NOT_FOUND.matcher(text).find();
		this.fold = text.contains(FOLDS);
	}

	/**
	 * @return the text with a value too large to be a number (as 1e999 is) as "infinite"
	 *         or "minus infinite", and a huge number in short, as 1e300, not its 300 digits
	 */
	static String readableNumbers(String text)
	{
		if (text.contains("Infinity"))
		{
			text = text.replace("Infinity m long", "infinitely long").replace("Infinity m in ", "infinitely far in ");
			Matcher matcher = INFINITY.matcher(text);
			StringBuffer out = new StringBuffer();
			while (matcher.find())
				matcher.appendReplacement(out, matcher.group(1).isEmpty() ? "infinite" : "minus infinite");
			matcher.appendTail(out);
			text = out.toString();
		}

		Matcher matcher = HUGE_NUMBER.matcher(text);
		if (!matcher.find())
			return text;
		StringBuffer out = new StringBuffer();
		do
		{
			BigDecimal value = new BigDecimal(matcher.group().replace(",", "")).round(new MathContext(3));
			// the digits, without trailing zeros, and the power of ten: -5.5e300
			String digits = value.unscaledValue().abs().toString().replaceAll("0+$", "");
			int exponent = digits.length() - 1 + value.unscaledValue().abs().toString().length() - digits.length() - value.scale();
			String mantissa = digits.length() == 1 ? digits : digits.charAt(0) + "." + digits.substring(1);
			matcher.appendReplacement(out, (value.signum() < 0 ? "-" : "") + mantissa + "e" + exponent);
		}
		while (matcher.find());
		matcher.appendTail(out);
		return out.toString();
	}

	public String getText()
	{
		return text;
	}

	/**
	 * @return its kind, as a short fixed tag, one for each kind of message (like crack,
	 *         side-overlap, radius-missing), for a report to sort and count its messages
	 *         by; null when not known
	 */
	public String getTag()
	{
		return tag;
	}

	/** @return the check that gave it (like cracks, segments, unused-keys: TrackChecker.check names them), null when not known */
	public String getGroup()
	{
		return group;
	}

	/** @return what it is about, or null for nothing that can be shown */
	public Subject getSubject()
	{
		return subject;
	}

	/** @return whether it's about an object's model: its AC3D file or textures */
	public boolean isObjectFile()
	{
		return objectFile;
	}

	/** @return whether it only suggests converting an .rgb texture to png */
	public boolean isPng()
	{
		return png;
	}

	/**
	 * @return whether it says the file has something that saving removes, or that the
	 *         game doesn't read
	 */
	public boolean isSaving()
	{
		return saving;
	}

	/** @return whether it says a texture isn't found */
	public boolean isTexture()
	{
		return texture;
	}

	public boolean isFold()
	{
		return fold;
	}

	@Override
	public String toString()
	{
		return text;
	}
}
