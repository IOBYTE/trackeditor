/*
 *   BackgroundImageInfo.java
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
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where a background image goes, kept in the image itself when it's a JPEG: its
 * scale (m a pixel), where its top left corner is in the editor's frame (m), and
 * the georeference that frame is for, if the track has one. It's a comment (a COM
 * segment) the editor adds after the image's own headers, or replaces: the picture
 * isn't decoded or encoded again, so nothing of it changes. The position is the
 * corner's, not the offset from the first segment the project keeps, so it still
 * fits when the track starts somewhere else; with the georeference, it fits another
 * track's frame too (if that frame isn't turned another way).
 */
public final class BackgroundImageInfo
{
	/** how the comment starts: the editor reads only its own */
	private static final String		PREFIX	= "trackeditor background image:";
	private static final Pattern	VALUE	= Pattern.compile("(\\w+)=(-?[0-9.]+(?:[eE][-+]?[0-9]+)?)");

	/** m a pixel */
	public final double				scale;
	/** the image's top left corner in the editor's frame, m */
	public final double				left, top;
	/** the frame's georeference (degrees), NaN for none */
	public final double				latitude, longitude, heading;

	public BackgroundImageInfo(double scale, double left, double top, double latitude, double longitude, double heading)
	{
		this.scale = scale;
		this.left = left;
		this.top = top;
		this.latitude = latitude;
		this.longitude = longitude;
		this.heading = heading;
	}

	/** @return whether the file is named as a JPEG (.jpg, .jpeg) */
	public static boolean isJpeg(File file)
	{
		String name = file.getName().toLowerCase(Locale.ROOT);
		return name.endsWith(".jpg") || name.endsWith(".jpeg");
	}

	/**
	 * @return where the image's top left corner is in a frame with this
	 *         georeference (NaN for none): the stored corner, carried over through
	 *         the earth when both frames have one; null when they're turned
	 *         differently (the image would have to turn with them)
	 */
	public double[] topLeftIn(double latitude, double longitude, double heading)
	{
		boolean here = !Double.isNaN(latitude) && !Double.isNaN(longitude) && !Double.isNaN(heading);
		boolean stored = !Double.isNaN(this.latitude) && !Double.isNaN(this.longitude) && !Double.isNaN(this.heading);
		if (!here || !stored || latitude == this.latitude && longitude == this.longitude && heading == this.heading)
			return new double[] { left, top };
		if (Math.abs(heading - this.heading) > 1e-6)
			return null;
		double[] ll = new utils.geo.Imagery.Frame(this.latitude, this.longitude, this.heading).latLon(left, top);
		return new utils.geo.Imagery.Frame(latitude, longitude, heading).xy(ll[0], ll[1]);
	}

	/** @return the values the image keeps, or null: it's not a JPEG, has none, or can't be read */
	public static BackgroundImageInfo read(File file)
	{
		if (!isJpeg(file) || !file.isFile())
			return null;
		try
		{
			byte[] data = Files.readAllBytes(file.toPath());
			int[] ours = find(data);
			if (ours == null || ours[0] < 0)
				return null;
			String text = new String(data, ours[0] + 4, ours[1] - ours[0] - 4, StandardCharsets.ISO_8859_1);
			if (!text.startsWith(PREFIX))
				return null;
			double scale = Double.NaN, left = Double.NaN, top = Double.NaN, lat = Double.NaN, lon = Double.NaN, heading = Double.NaN;
			Matcher m = VALUE.matcher(text.substring(PREFIX.length()));
			while (m.find())
			{
				double v = Double.parseDouble(m.group(2));
				switch (m.group(1))
				{
					case "scale":
						scale = v;
						break;
					case "left":
						left = v;
						break;
					case "top":
						top = v;
						break;
					case "latitude":
						lat = v;
						break;
					case "longitude":
						lon = v;
						break;
					case "heading":
						heading = v;
						break;
					default:
						break;
				}
			}
			if (!(scale > 0) || Double.isNaN(left) || Double.isNaN(top))
				return null;
			return new BackgroundImageInfo(scale, left, top, lat, lon, heading);
		}
		catch (IOException | RuntimeException e)
		{
			return null;
		}
	}

	/**
	 * Keeps the values in the image: adds the comment after its headers (APP0, the
	 * Exif's APP1 and the like), or replaces the one there, the rest byte for byte
	 * as it was. The file is replaced only once the new one is written.
	 *
	 * @return whether the image was changed: false when it's not a JPEG, isn't one
	 *         inside, or already keeps these values
	 */
	public static boolean write(File file, BackgroundImageInfo info) throws IOException
	{
		if (!isJpeg(file) || !file.isFile())
			return false;
		byte[] data = Files.readAllBytes(file.toPath());
		int[] ours = find(data);
		if (ours == null)
			return false;
		byte[] comment = info.text().getBytes(StandardCharsets.ISO_8859_1);
		if (ours[0] >= 0 && ours[1] - ours[0] - 4 == comment.length)
		{
			boolean same = true;
			for (int i = 0; i < comment.length && same; i++)
				same = data[ours[0] + 4 + i] == comment[i];
			if (same)
				return false;
		}
		// the old comment taken out, then the new one put where the headers end
		if (ours[0] >= 0)
		{
			byte[] without = new byte[data.length - (ours[1] - ours[0])];
			System.arraycopy(data, 0, without, 0, ours[0]);
			System.arraycopy(data, ours[1], without, ours[0], data.length - ours[1]);
			data = without;
			ours = find(data);
		}
		int at = ours[2];
		ByteArrayOutputStream out = new ByteArrayOutputStream(data.length + comment.length + 4);
		out.write(data, 0, at);
		out.write(0xFF);
		out.write(0xFE);
		out.write((comment.length + 2) >> 8);
		out.write((comment.length + 2) & 0xFF);
		out.write(comment, 0, comment.length);
		out.write(data, at, data.length - at);
		final byte[] bytes = out.toByteArray();
		AtomicFile.write(file.toPath(), temp -> Files.write(temp.toPath(), bytes));
		return true;
	}

	/** the comment's text */
	String text()
	{
		StringBuilder b = new StringBuilder(PREFIX);
		b.append(" scale=").append(number(scale)).append(" left=").append(number(left)).append(" top=").append(number(top));
		if (!Double.isNaN(latitude) && !Double.isNaN(longitude) && !Double.isNaN(heading))
			b.append(" latitude=").append(number(latitude)).append(" longitude=").append(number(longitude)).append(" heading=")
				.append(number(heading));
		b.append(" (m a pixel; the image's top left corner in the editor's frame, m; the frame's georeference)");
		return b.toString();
	}

	private static String number(double v)
	{
		// enough digits to read back the same value
		return Double.toString(v);
	}

	/**
	 * @return in the JPEG's headers (before its scan): where the editor's comment
	 *         starts and ends ({-1, -1} for none), and where the run of APPn
	 *         segments after the start ends (where a new comment goes); null when
	 *         it isn't a JPEG
	 */
	private static int[] find(byte[] d)
	{
		if (d.length < 4 || (d[0] & 0xFF) != 0xFF || (d[1] & 0xFF) != 0xD8)
			return null;
		int start = -1, end = -1, headers = 2;
		boolean inHeaders = true;
		int p = 2;
		while (p + 3 < d.length)
		{
			if ((d[p] & 0xFF) != 0xFF)
				return null;
			int marker = d[p + 1] & 0xFF;
			if (marker == 0xFF)
			{
				// fill byte
				p++;
				continue;
			}
			// the scan (and the end): the headers are over
			if (marker == 0xDA || marker == 0xD9)
				break;
			// markers without a length
			if (marker == 0x01 || marker >= 0xD0 && marker <= 0xD7)
			{
				p += 2;
				continue;
			}
			int length = ((d[p + 2] & 0xFF) << 8) | (d[p + 3] & 0xFF);
			int next = p + 2 + length;
			if (length < 2 || next > d.length)
				return null;
			if (marker == 0xFE && start < 0 && length - 2 >= PREFIX.length()
				&& new String(d, p + 4, PREFIX.length(), StandardCharsets.ISO_8859_1).equals(PREFIX))
			{
				start = p;
				end = next;
			}
			else if (inHeaders && marker >= 0xE0 && marker <= 0xEF)
				headers = next;
			else if (!(marker == 0xFE && start == p))
				inHeaders = false;
			p = next;
		}
		return new int[] { start, end, headers };
	}
}
