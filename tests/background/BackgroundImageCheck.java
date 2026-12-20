/*
 *   BackgroundImageCheck.java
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

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

import javax.imageio.ImageIO;

/**
 * Checks that a JPEG background keeps its scale and place (BackgroundImageInfo):
 * written, read back, written again only when they change, replaced, the picture
 * untouched (the file the same byte for byte once the comment is taken out), and
 * carried over to another georeference's frame. Exit codes: 0 all ok, 1 a check
 * failed.
 */
public class BackgroundImageCheck
{
	private static int failed;

	public static void main(String[] args) throws Exception
	{
		File dir = Files.createTempDirectory("background").toFile();
		File jpg = new File(dir, "image.jpg"), png = new File(dir, "image.png");
		BufferedImage image = new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB);
		for (int x = 0; x < 64; x++)
			for (int y = 0; y < 48; y++)
				image.setRGB(x, y, (x * 4) << 16 | (y * 5) << 8 | 40);
		ImageIO.write(image, "jpg", jpg);
		ImageIO.write(image, "png", png);
		byte[] original = Files.readAllBytes(jpg.toPath());

		check(BackgroundImageInfo.read(jpg) == null, "a JPEG the editor hasn't written to keeps nothing", "");
		BackgroundImageInfo info = new BackgroundImageInfo(0.25, -120.5, 340.25, 30.1328, -97.6411, 12.5);
		check(BackgroundImageInfo.write(jpg, info), "written", "");
		check(!BackgroundImageInfo.write(jpg, info), "the same again: left as it is", "");
		BackgroundImageInfo back = BackgroundImageInfo.read(jpg);
		check(back != null && back.scale == 0.25 && back.left == -120.5 && back.top == 340.25 && back.latitude == 30.1328 && back.longitude == -97.6411
			&& back.heading == 12.5, "read back exactly", back == null ? "nothing" : back.text());
		BackgroundImageInfo other = new BackgroundImageInfo(0.5, 1, 2, Double.NaN, Double.NaN, Double.NaN);
		check(BackgroundImageInfo.write(jpg, other), "replaced", "");
		back = BackgroundImageInfo.read(jpg);
		check(back != null && back.scale == 0.5 && back.left == 1 && back.top == 2 && Double.isNaN(back.latitude), "the new values, no georeference",
			back == null ? "nothing" : back.text());
		// the picture: the file as it was once the one comment is taken out
		byte[] now = Files.readAllBytes(jpg.toPath());
		int comment = -1;
		for (int i = 2; i + 1 < now.length && comment < 0; i++)
			if ((now[i] & 0xFF) == 0xFF && (now[i + 1] & 0xFF) == 0xFE)
				comment = i;
		int length = comment < 0 ? 0 : ((now[comment + 2] & 0xFF) << 8 | (now[comment + 3] & 0xFF)) + 2;
		byte[] without = new byte[now.length - length];
		if (comment >= 0)
		{
			System.arraycopy(now, 0, without, 0, comment);
			System.arraycopy(now, comment + length, without, comment, now.length - comment - length);
		}
		check(comment >= 0 && Arrays.equals(without, original), "the picture byte for byte as it was", now.length + " bytes, " + original.length + " before");
		BufferedImage read = ImageIO.read(jpg);
		check(read != null && read.getWidth() == 64 && read.getHeight() == 48, "still a JPEG Java reads", "");
		check(!BackgroundImageInfo.write(png, info) && BackgroundImageInfo.read(png) == null, "a PNG isn't written to", "");
		// the frames
		double[] same = info.topLeftIn(30.1328, -97.6411, 12.5);
		check(same[0] == -120.5 && same[1] == 340.25, "the same georeference: the same corner", same[0] + ", " + same[1]);
		double[] none = info.topLeftIn(Double.NaN, Double.NaN, Double.NaN);
		check(none[0] == -120.5 && none[1] == 340.25, "no georeference: the same corner", none[0] + ", " + none[1]);
		double[] moved = info.topLeftIn(30.1330, -97.6400, 12.5);
		double[] ll = new utils.geo.Imagery.Frame(30.1328, -97.6411, 12.5).latLon(-120.5, 340.25);
		double[] ll2 = new utils.geo.Imagery.Frame(30.1330, -97.6400, 12.5).latLon(moved[0], moved[1]);
		check(Math.abs(ll[0] - ll2[0]) < 1e-9 && Math.abs(ll[1] - ll2[1]) < 1e-9, "another georeference: the same place on the earth",
			moved[0] + ", " + moved[1]);
		check(info.topLeftIn(30.1328, -97.6411, 20) == null, "a frame turned another way: no place (only the scale)", "");
		for (File f : dir.listFiles())
			f.delete();
		dir.delete();
		System.out.println(failed == 0 ? "ok" : failed + " failed");
		System.exit(failed == 0 ? 0 : 1);
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
