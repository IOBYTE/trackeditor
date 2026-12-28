/*
 *   ImageryPiecesCheck.java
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
package utils.geo;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import javax.imageio.ImageIO;

import com.sun.net.httpserver.HttpServer;

/**
 * Checks a background image from an image server (Imagery.Export) asked for piece
 * by piece and turned to the track as each piece comes in (Imagery.Warp), against
 * an image server of its own on this computer (no internet) whose pixels' colors
 * are a function of where they are: in COTA's frame, turned 128 degrees from
 * north, the same image as the whole box round the area turned at the end (as it
 * was), also from a server that wants pieces asked for in quarters; at 0.22 m,
 * where the whole box is too many pixels, the whole image made, asking only for
 * the pieces it needs; progress saying stop. Then from a server with a placeholder
 * (a checker of black and white squares) where it has no image, and in a strip
 * beside that when asked for coarser than its full resolution: at 0.3 m its pieces
 * with the placeholder asked for again at that and made smaller (the strip comes),
 * at 0.22 m none; where it has no image, holes, filled from the next source
 * (Imagery.fillHoles), the rest left as it was. Then from a WMS of a region
 * (Imagery.Wms) with no image outside it, white there unless asked for PNG with no
 * color there, and from an image server of it the same (Imagery.Export.clears,
 * PNG32 and transparent): its coarse map of the area asked for once, its pieces inside the
 * region as JPEG, those the region's edge crosses as PNG with no color outside it,
 * those wholly outside not asked for; no white in the image, holes outside the
 * region, filled from the next source. And that turning one picture (the user's
 * own, or a tile source's) gives the same image as going through every pixel.
 *
 * Usage: ImageryPiecesCheck. Exit codes: 0 all ok, 1 a check failed, 2 it couldn't
 * run. It takes about a minute and a few hundred MB.
 */
public class ImageryPiecesCheck
{
	/** the checks failed */
	private static int					failed;
	/** the pieces the server has made */
	private static final AtomicInteger	made		= new AtomicInteger();
	/** the pieces it has refused as too large */
	private static final AtomicInteger	refused		= new AtomicInteger();
	/** the pixels of the pieces it has made */
	private static final AtomicLong		pixels		= new AtomicLong();
	/** the server says it's too slow (HTTP 502) for pieces larger than this, pixels across or down */
	private static volatile int			slowOver	= Integer.MAX_VALUE;
	/** the color where no picture covers the image (Imagery.Warp's) */
	private static final int			GRAY		= 0x555555;

	/** COTA's frame */
	private static final Imagery.Frame	FRAME		= new Imagery.Frame(30.1335359, -97.642248, 128.1109308932052);
	/** its image's left side's x, m */
	private static final double			LEFT		= -272;
	/** its top side's y, m */
	private static final double			TOP			= 1680;
	/** its width, m */
	private static final double			WIDE		= 1344;
	/** its height, m */
	private static final double			HIGH		= 1795.2;

	/** the placeholder server's full resolution: its pixels coarser than this, Web Mercator m, leave the strip out */
	private static final double			FULL_TO		= 0.30;
	/**
	 * where the placeholder server has no image (Web Mercator m): west of blockEast
	 * and north of blockSouth; and, asked for coarser than FULL_TO, the strip east of
	 * that to stripEast too
	 */
	private static volatile double		blockEast, blockSouth, stripEast;
	/** the placeholder server's pieces asked for at FULL_TO or finer */
	private static final AtomicInteger	fine		= new AtomicInteger();
	/** the next source's red and blue */
	private static final int			NEXT		= 7 << 16 | 100;
	/** where the WMS has an image (Web Mercator m): west of this */
	private static volatile double		regionEast;
	/**
	 * the WMS's requests: as JPEG; as PNG with no color where it has none, and of
	 * those its coarse map (Imagery.Wms.GAPS pixels across or down at most); in
	 * another format
	 */
	private static final AtomicInteger	asJpeg		= new AtomicInteger(), asClear = new AtomicInteger(), coarseMaps = new AtomicInteger(),
		otherFormat = new AtomicInteger();
	/** the WMS's color where it has no image, unless asked for none */
	private static final int			WHITE		= 0xFFFFFF;

	/** none made: its checks are static */
	private ImageryPiecesCheck()
	{
	}

	/**
	 * Runs the checks.
	 *
	 * @param args none
	 * @throws Exception when a check can't be made
	 */
	public static void main(String[] args) throws Exception
	{
		HttpServer server;
		try
		{
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		}
		catch (IOException e)
		{
			System.out.println("can't start a server on this computer: " + e);
			System.exit(2);
			return;
		}
		server.setExecutor(Executors.newCachedThreadPool(r -> {
			Thread t = new Thread(r, "ImageryPiecesCheck server");
			t.setDaemon(true);
			return t;
		}));
		server.createContext("/export", x -> {
			// an exportImage: its box (bbox) and size; PNG, so the colors come as made
			double[] box = new double[4];
			int w = 0, h = 0;
			for (String kv : x.getRequestURI().getRawQuery().split("&"))
			{
				String[] p = kv.split("=", 2);
				String[] v = URLDecoder.decode(p[1], "UTF-8").split(",");
				if (p[0].equals("bbox"))
					for (int k = 0; k < 4; k++)
						box[k] = Double.parseDouble(v[k]);
				else if (p[0].equals("size"))
				{
					w = Integer.parseInt(v[0]);
					h = Integer.parseInt(v[1]);
				}
			}
			if (Math.max(w, h) > slowOver)
			{
				refused.incrementAndGet();
				x.sendResponseHeaders(502, -1);
				x.close();
				return;
			}
			made.incrementAndGet();
			pixels.addAndGet((long) w * h);
			BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
			double sx = (box[2] - box[0]) / w, sy = (box[3] - box[1]) / h;
			for (int j = 0; j < h; j++)
				for (int i = 0; i < w; i++)
					image.setRGB(i, j, color(box[0] + (i + 0.5) * sx, box[3] - (j + 0.5) * sy));
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			ImageIO.write(image, "png", bytes);
			x.getResponseHeaders().add("Content-Type", "image/png");
			x.sendResponseHeaders(200, bytes.size());
			try (OutputStream out = x.getResponseBody())
			{
				bytes.writeTo(out);
			}
		});
		// an image server with a placeholder (TxGIO's: a checker of black and white squares,
		// 32 pixels of the piece's) where it has no image
		server.createContext("/placeholder", x -> image(x, (box, w, h) -> {
			double sx = (box[2] - box[0]) / w, sy = (box[3] - box[1]) / h;
			boolean coarse = sx > FULL_TO * 1.001;
			if (!coarse)
				fine.incrementAndGet();
			int[] rgb = new int[w * h];
			for (int j = 0; j < h; j++)
				for (int i = 0; i < w; i++)
				{
					double px = box[0] + (i + 0.5) * sx, py = box[3] - (j + 0.5) * sy;
					boolean none = px < blockEast && py > blockSouth || coarse && px >= blockEast && px < stripEast && py <= blockSouth;
					rgb[j * w + i] = none ? (i / 32 + j / 32) % 2 == 0 ? 0 : 0xFFFFFF : color(px, py);
				}
			return rgb;
		}));
		// the next source: its own colors (red 7 and blue 100, NEXT)
		server.createContext("/fallback", x -> image(x, (box, w, h) -> {
			double sx = (box[2] - box[0]) / w, sy = (box[3] - box[1]) / h;
			int[] rgb = new int[w * h];
			for (int j = 0; j < h; j++)
				for (int i = 0; i < w; i++)
					rgb[j * w + i] = color(box[0] + (i + 0.5) * sx, box[3] - (j + 0.5) * sy) & 0x00FF00 | NEXT;
			return rgb;
		}));
		// a WMS of a region (west of regionEast) with no image outside it: white there, unless
		// asked for PNG with no color there (TRANSPARENT). It answers PNG either way, so the
		// colors come as made
		server.createContext("/wms", x -> {
			double[] box = new double[4];
			int w = 0, h = 0;
			String format = "";
			boolean clear = false;
			for (String kv : x.getRequestURI().getRawQuery().split("&"))
			{
				String[] p = kv.split("=", 2);
				String v = URLDecoder.decode(p[1], "UTF-8");
				if (p[0].equals("BBOX"))
					for (int k = 0; k < 4; k++)
						box[k] = Double.parseDouble(v.split(",")[k]);
				else if (p[0].equals("WIDTH"))
					w = Integer.parseInt(v);
				else if (p[0].equals("HEIGHT"))
					h = Integer.parseInt(v);
				else if (p[0].equals("FORMAT"))
					format = v;
				else if (p[0].equals("TRANSPARENT"))
					clear = v.equals("TRUE");
			}
			regionImage(x, box, w, h, format.equals("image/jpeg") && !clear, format.equals("image/png") && clear);
		});
		// the same region's image server (an ArcGIS export): white where it has no image, unless
		// asked for PNG32 with no color there (transparent)
		server.createContext("/regionExport", x -> {
			double[] box = new double[4];
			int w = 0, h = 0;
			String format = "";
			boolean clear = false;
			for (String kv : x.getRequestURI().getRawQuery().split("&"))
			{
				String[] p = kv.split("=", 2);
				String v = URLDecoder.decode(p[1], "UTF-8");
				if (p[0].equals("bbox"))
					for (int k = 0; k < 4; k++)
						box[k] = Double.parseDouble(v.split(",")[k]);
				else if (p[0].equals("size"))
				{
					w = Integer.parseInt(v.split(",")[0]);
					h = Integer.parseInt(v.split(",")[1]);
				}
				else if (p[0].equals("format"))
					format = v;
				else if (p[0].equals("transparent"))
					clear = v.equals("true");
			}
			regionImage(x, box, w, h, format.equals("jpg") && !clear, format.equals("png32") && clear);
		});
		server.start();
		Imagery.Export export = new Imagery.Export("test", "test", 0.15, "http://127.0.0.1:" + server.getAddress().getPort() + "/export", (la, lo) -> true);
		try
		{
			sameAsWhole(export, "COTA's area at 0.6 m");
			slowOver = 700;
			sameAsWhole(export, "from a server too slow for pieces over 700 pixels");
			is("the server refused " + refused.get() + " pieces as too large, asked for in quarters", refused.get() > 0);
			slowOver = Integer.MAX_VALUE;
			tooManyForTheBox(export);
			stopped(export);
			String at = "http://127.0.0.1:" + server.getAddress().getPort();
			Imagery.Export first = new Imagery.Export("first", "first's credit", 0.15, at + "/placeholder", (la, lo) -> true).fullTo(FULL_TO);
			Imagery.Export next = new Imagery.Export("next", "next's credit", 0.6, at + "/fallback", (la, lo) -> true);
			holes(first, next, 0.3);
			holes(first, next, 0.22);
			wms(new Imagery.Wms("region", "region's credit", 0.15, at + "/wms", "ortho", (la, lo) -> true), next, 0.22);
			wms(new Imagery.Export("region's export", "its credit", 0.15, at + "/regionExport", (la, lo) -> true).clears(), next, 0.22);
		}
		finally
		{
			server.stop(0);
		}
		onePicture();
		System.out.println(failed == 0 ? "all ok" : failed + " failed");
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * The server's color at a place: red and green from x and y in steps of a third
	 * and a half meter, blue a checker of 7 m.
	 *
	 * @param x the place's x in Web Mercator, m
	 * @param y its y
	 * @return the color
	 */
	private static int color(double x, double y)
	{
		int r = (int) Math.floorMod((long) Math.floor(x * 3), 256L), g = (int) Math.floorMod((long) Math.floor(y * 2), 256L);
		int b = (int) Math.floorMod((long) Math.floor(x / 7) + (long) Math.floor(y / 7), 2L) * 200 + 20;
		return r << 16 | g << 8 | b;
	}

	/**
	 * Small enough for the whole box: the pieces turned as they come in, the same
	 * image as the box turned at the end, to a color step (the server's box is
	 * written to a millimeter, so a pixel's center on a step of its colors may round
	 * either way).
	 *
	 * @param export the server
	 * @param what what's checked, for the check's line
	 * @throws IOException when the image can't be had
	 */
	private static void sameAsWhole(Imagery.Export export, String what) throws IOException
	{
		double res = 0.6;
		int width = (int) Math.ceil(WIDE / res), height = (int) Math.ceil(HIGH / res);
		Imagery.Warp warp = new Imagery.Warp(FRAME, LEFT, TOP, res, width, height);
		double[] box = box(warp.outline());
		made.set(0);
		Imagery.Picture whole = export.fetch(box[0], box[1], box[2], box[3], res, null);
		int wholeMade = made.get();
		BufferedImage before = Imagery.warp(whole, FRAME, LEFT, TOP, res, width, height, "credit");
		made.set(0);
		export.fetch(warp.outline(), res, warp, null);
		BufferedImage now = warp.image("credit");
		int differ = 0, most = 0;
		for (int j = 0; j < height; j++)
			for (int i = 0; i < width; i++)
			{
				int a = before.getRGB(i, j), b = now.getRGB(i, j);
				if (a != b)
				{
					differ++;
					for (int s = 0; s < 24; s += 8)
						most = Math.max(most, Math.abs((a >> s & 255) - (b >> s & 255)));
				}
			}
		is(String.format(Locale.US, "%s: %d by %d, the whole box turned (%d pieces) and the pieces turned as they came (%d): %d pixels differ%s", what,
			width, height, wholeMade, made.get(), differ, differ == 0 ? "" : " by " + most + " at most"), most <= 1);
	}

	/**
	 * At 0.22 m: too many pixels for the box round the area, the area's own image
	 * made whole from the pieces it needs.
	 *
	 * @param export the server
	 * @throws IOException when the pieces can't be had
	 */
	private static void tooManyForTheBox(Imagery.Export export) throws IOException
	{
		double res = 0.22;
		int width = (int) Math.ceil(WIDE / res), height = (int) Math.ceil(HIGH / res);
		Imagery.Warp warp = new Imagery.Warp(FRAME, LEFT, TOP, res, width, height);
		double[] box = box(warp.outline());
		IOException whole = null;
		try
		{
			export.fetch(box[0], box[1], box[2], box[3], res, null);
		}
		catch (IOException e)
		{
			whole = e;
		}
		is("0.22 m: the whole box " + (whole == null ? "made" : "refused: " + whole.getMessage()), whole != null && whole.getMessage().contains("too many"));
		made.set(0);
		pixels.set(0);
		int[] told = { -1, -1 };
		long t = System.currentTimeMillis();
		export.fetch(warp.outline(), res, warp, (done, of) -> {
			told[0] = done;
			told[1] = of;
			return true;
		});
		BufferedImage image = warp.image(null);
		long took = System.currentTimeMillis() - t;
		int gray = 0;
		for (int j = 0; j < height; j++)
			for (int i = 0; i < width; i++)
				if ((image.getRGB(i, j) & 0xFFFFFF) == GRAY)
					gray++;
		is(String.format(Locale.US, "0.22 m from the pieces: %d by %d, %d gray pixels, in %.1f s", width, height, gray, took / 1000.0), gray == 0);
		// the box's pieces: Imagery.Export.PIECE pixels at most, across and down
		double px = res / Math.cos(Math.toRadians((box[0] + box[2]) / 2));
		double[] sw = Imagery.WEB_MERCATOR.project(box[0], box[1]), ne = Imagery.WEB_MERCATOR.project(box[2], box[3]);
		long w = (long) Math.ceil((ne[0] - sw[0]) / px), h = (long) Math.ceil((ne[1] - sw[1]) / px);
		long across = (w + Imagery.Export.PIECE - 1) / Imagery.Export.PIECE, down = (h + Imagery.Export.PIECE - 1) / Imagery.Export.PIECE;
		is(String.format(Locale.US, "only the pieces it needs: %d of the box's %d (progress %d of %d), %.0f million pixels of its %.0f million", made.get(),
			across * down, told[0], told[1], pixels.get() / 1e6, w * h / 1e6), made.get() < across * down && told[0] == made.get() && told[1] == made.get());
		// the colors where the server has them: every 37th row and 41st column, few far off
		// (a pixel interpolated next to a step of the blue checker's is between its colors)
		int far = 0, seen = 0;
		for (int j = 0; j < height; j += 37)
			for (int i = 0; i < width; i += 41)
			{
				double[] ll = FRAME.latLon(LEFT + (i + 0.5) * res, TOP - (j + 0.5) * res);
				double[] p = Imagery.WEB_MERCATOR.project(ll[0], ll[1]);
				int c = image.getRGB(i, j), e = color(p[0], p[1]);
				if (Math.max(Math.abs((c >> 8 & 255) - (e >> 8 & 255)), Math.abs((c & 255) - (e & 255))) > 200)
					far++;
				seen++;
			}
		is("the server's colors where it has them: " + far + " of " + seen + " far off", far * 100 < seen);
	}

	/**
	 * Where a server has its placeholder: asked for coarser than its full resolution,
	 * its pieces with the placeholder asked for again at that and made smaller (the
	 * strip it has then comes); what it hasn't at all left as holes, and filled from
	 * the next source (Imagery.fillHoles).
	 *
	 * @param first the source with the placeholder
	 * @param next the next source
	 * @param res the image's pixels, m
	 * @throws IOException when the image can't be had
	 */
	private static void holes(Imagery.Export first, Imagery.Export next, double res) throws IOException
	{
		int width = (int) Math.ceil(WIDE / res), height = (int) Math.ceil(HIGH / res);
		Imagery.Warp warp = new Imagery.Warp(FRAME, LEFT, TOP, res, width, height);
		// the placeholder: the box's north-west, and a strip east of that
		double[] box = box(warp.outline());
		double[] sw = Imagery.WEB_MERCATOR.project(box[0], box[1]), ne = Imagery.WEB_MERCATOR.project(box[2], box[3]);
		blockEast = sw[0] + 0.3 * (ne[0] - sw[0]);
		stripEast = sw[0] + 0.45 * (ne[0] - sw[0]);
		blockSouth = ne[1] - 0.35 * (ne[1] - sw[1]);
		made.set(0);
		fine.set(0);
		int[] pieces = { 0 };
		first.fetch(warp.outline(), res, warp, (done, of) -> {
			pieces[0] = of;
			return true;
		});
		boolean coarse = res / Math.cos(Math.toRadians((box[0] + box[2]) / 2)) > FULL_TO;
		String size = String.format(Locale.US, "%.2f m", res);
		int again = made.get() - pieces[0];
		is(String.format(Locale.US, "%s: %d pieces, %d requests: %s", size, pieces[0], made.get(),
			coarse ? fine.get() + " of them asked for again, at its full resolution (in parts of 2000 pixels at most)" : "none asked for again"),
			coarse ? again > 0 && fine.get() == again : again == 0);
		int[] block = new int[4], strip = new int[4], rest = new int[4];
		count(warp.image(null), res, block, strip, rest);
		is(String.format(Locale.US, "%s: where it has no image, %d of %d pixels holes (%d holes in all); the strip %d of %d its; elsewhere %d of %d", size,
			block[2], block[0], warp.holes(), strip[1], strip[0], rest[1], rest[0]),
			block[2] == block[0] && all(strip) && all(rest));
		List<Imagery.Source> asked = new java.util.ArrayList<Imagery.Source>();
		List<Imagery.Source> filled = Imagery.fillHoles(warp, first, java.util.Arrays.<Imagery.Source> asList(first, next), res, asked::add, null);
		block = new int[4];
		strip = new int[4];
		rest = new int[4];
		count(warp.image(null), res, block, strip, rest);
		is(String.format(Locale.US, "%s: the holes filled from the next source (%d holes left): %d of %d pixels its; the strip %d of %d the first's; "
			+ "elsewhere %d of %d", size, warp.holes(), block[3], block[0], strip[1], strip[0], rest[1], rest[0]),
			warp.holes() == 0 && filled.size() == 1 && asked.size() == 1 && block[3] == block[0] && all(strip) && all(rest));
	}

	/**
	 * A WMS of a region, or an image server (an ArcGIS export) that says it can send
	 * no color where it has none (Imagery.Export.clears), with no image outside it:
	 * its coarse map of the area's box (Imagery.Export.GAPS pixels) asked for once;
	 * its pieces inside the region as JPEG, those the region's edge crosses as PNG
	 * with no color outside it, those wholly outside not asked for; no white (its color outside when asked for JPEG) in the
	 * image, holes outside the region, filled from the next source
	 * (Imagery.fillHoles), the region's left as it was.
	 *
	 * @param first the WMS, or the image server
	 * @param next the next source
	 * @param res the image's pixels, m
	 * @throws IOException when the image can't be had
	 */
	private static void wms(Imagery.Export first, Imagery.Export next, double res) throws IOException
	{
		int width = (int) Math.ceil(WIDE / res), height = (int) Math.ceil(HIGH / res);
		Imagery.Warp warp = new Imagery.Warp(FRAME, LEFT, TOP, res, width, height);
		double[] box = box(warp.outline());
		double[] sw = Imagery.WEB_MERCATOR.project(box[0], box[1]), ne = Imagery.WEB_MERCATOR.project(box[2], box[3]);
		regionEast = sw[0] + 0.4 * (ne[0] - sw[0]);
		asJpeg.set(0);
		asClear.set(0);
		coarseMaps.set(0);
		otherFormat.set(0);
		int[] pieces = { 0 };
		first.fetch(warp.outline(), res, warp, (done, of) -> {
			pieces[0] = of;
			return true;
		});
		String size = String.format(Locale.US, "%s at %.2f m", first instanceof Imagery.Wms ? "WMS" : "image server", res);
		int clearPieces = asClear.get() - coarseMaps.get(), unasked = pieces[0] - asJpeg.get() - clearPieces;
		is(String.format(Locale.US, "%s: its coarse map asked for %d time(s); %d pieces: %d as JPEG, %d as PNG with no color where it has none, "
			+ "%d not asked for (none of the region's), %d in another format", size, coarseMaps.get(), pieces[0], asJpeg.get(), clearPieces, unasked,
			otherFormat.get()), coarseMaps.get() == 1 && asJpeg.get() > 0 && clearPieces > 0 && unasked > 0 && otherFormat.get() == 0);
		int[] in = new int[5], out = new int[5];
		region(warp.image(null), res, in, out);
		is(String.format(Locale.US, "%s: in the region %d of %d pixels its; outside it %d of %d holes (%d holes in all); %d white", size, in[1], in[0],
			out[2], out[0], warp.holes(), in[4] + out[4]), all(in) && out[2] == out[0] && in[4] + out[4] == 0);
		List<Imagery.Source> filled = Imagery.fillHoles(warp, first, java.util.Arrays.<Imagery.Source> asList(first, next), res, null, null);
		in = new int[5];
		out = new int[5];
		region(warp.image(null), res, in, out);
		is(String.format(Locale.US, "%s: the holes filled from the next source (%d holes left): outside the region %d of %d pixels its; in it %d of %d "
			+ "the first's; %d white", size, warp.holes(), out[3], out[0], in[1], in[0], in[4] + out[4]),
			warp.holes() == 0 && filled.size() == 1 && out[3] == out[0] && all(in) && in[4] + out[4] == 0);
	}

	/**
	 * Answers a request of the region's server (a WMS's, or an image server's): its
	 * colors in the region; outside it white, or no color when asked for so. PNG
	 * either way, so the colors come as made. Counted as JPEG, with no color where
	 * it has none (and of those its coarse map), or in another format.
	 *
	 * @param x the exchange
	 * @param box the image's box (Web Mercator m): x, y least, x, y most
	 * @param w its pixels across
	 * @param h its pixels down
	 * @param jpeg whether it was asked for as JPEG
	 * @param clear whether it was asked for with no color where the server has no image
	 * @throws IOException when it can't be answered
	 */
	private static void regionImage(com.sun.net.httpserver.HttpExchange x, double[] box, int w, int h, boolean jpeg, boolean clear) throws IOException
	{
		if (jpeg)
			asJpeg.incrementAndGet();
		else if (clear)
		{
			asClear.incrementAndGet();
			if (Math.max(w, h) <= Imagery.Export.GAPS)
				coarseMaps.incrementAndGet();
		}
		else
			otherFormat.incrementAndGet();
		BufferedImage image = new BufferedImage(w, h, clear ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
		double sx = (box[2] - box[0]) / w, sy = (box[3] - box[1]) / h;
		for (int j = 0; j < h; j++)
			for (int i = 0; i < w; i++)
			{
				double px = box[0] + (i + 0.5) * sx, py = box[3] - (j + 0.5) * sy;
				image.setRGB(i, j, px < regionEast ? 0xFF000000 | color(px, py) : clear ? 0 : 0xFF000000 | WHITE);
			}
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		ImageIO.write(image, "png", bytes);
		x.getResponseHeaders().add("Content-Type", "image/png");
		x.sendResponseHeaders(200, bytes.size());
		try (OutputStream out = x.getResponseBody())
		{
			bytes.writeTo(out);
		}
	}

	/**
	 * Counts an image's pixels in the WMS's region and outside it (3 m and more from
	 * its edge): each's count, those of the WMS's colors, the gray ones (holes), the
	 * next source's (its red and blue) and the white ones.
	 *
	 * @param image the image
	 * @param res its pixels, m
	 * @param in counted in the region
	 * @param out counted outside it
	 */
	private static void region(BufferedImage image, double res, int[] in, int[] out)
	{
		double margin = 3 / Math.cos(Math.toRadians(FRAME.latLon(0, 0)[0]));
		for (int j = 0; j < image.getHeight(); j += 7)
			for (int i = 0; i < image.getWidth(); i += 7)
			{
				double[] ll = FRAME.latLon(LEFT + (i + 0.5) * res, TOP - (j + 0.5) * res);
				double x = Imagery.WEB_MERCATOR.project(ll[0], ll[1])[0];
				int[] where = x < regionEast - margin ? in : x > regionEast + margin ? out : null;
				if (where == null)
					continue;
				int c = image.getRGB(i, j) & 0xFFFFFF;
				where[0]++;
				if (c == GRAY)
					where[2]++;
				else if ((c & 0xFF00FF) == NEXT)
					where[3]++;
				else if (c == WHITE)
					where[4]++;
				else
					where[1]++;
			}
	}

	/**
	 * Whether a count's pixels are all the first source's: but for one in ten
	 * thousand, as a pixel made smaller from finer ones can be any color at the edge
	 * of a blue square, the gray or the next source's too.
	 *
	 * @param counted a count (count)
	 * @return whether they are
	 */
	private static boolean all(int[] counted)
	{
		return counted[1] >= counted[0] - counted[0] / 10000;
	}

	/**
	 * Counts an image's pixels where the placeholder server has no image, in its strip
	 * and elsewhere (3 m and more from their edges): each's count, those of the first
	 * source's colors, the gray ones (holes) and the next source's (its red and blue).
	 *
	 * @param image the image
	 * @param res its pixels, m
	 * @param block counted where it has no image
	 * @param strip counted in the strip
	 * @param rest counted elsewhere
	 */
	private static void count(BufferedImage image, double res, int[] block, int[] strip, int[] rest)
	{
		double margin = 3 / Math.cos(Math.toRadians(FRAME.latLon(0, 0)[0]));
		for (int j = 0; j < image.getHeight(); j += 7)
			for (int i = 0; i < image.getWidth(); i += 7)
			{
				double[] ll = FRAME.latLon(LEFT + (i + 0.5) * res, TOP - (j + 0.5) * res);
				double[] p = Imagery.WEB_MERCATOR.project(ll[0], ll[1]);
				double inBlock = Math.min(blockEast - p[0], p[1] - blockSouth), inStrip = Math.min(Math.min(p[0] - blockEast, stripEast - p[0]), blockSouth - p[1]);
				int[] where;
				if (inBlock > margin)
					where = block;
				else if (inStrip > margin)
					where = strip;
				else if (inBlock < -margin && inStrip < -margin)
					where = rest;
				else
					continue;
				int c = image.getRGB(i, j) & 0xFFFFFF;
				where[0]++;
				if (c == GRAY)
					where[2]++;
				else if ((c & 0xFF00FF) == NEXT)
					where[3]++;
				else
					where[1]++;
			}
	}

	/** makes a server's image of a box: its pixels' colors, a row after another */
	private interface Maker
	{
		/**
		 * An image's pixels.
		 *
		 * @param box its box (Web Mercator m): x, y least, x, y most
		 * @param w its pixels across
		 * @param h its pixels down
		 * @return its pixels' colors, a row after another
		 */
		int[] make(double[] box, int w, int h);
	}

	/**
	 * Answers an exportImage: its box (bbox) and size from the address; PNG, so the
	 * colors come as made.
	 *
	 * @param x the exchange
	 * @param maker makes the image
	 * @throws IOException when it can't be answered
	 */
	private static void image(com.sun.net.httpserver.HttpExchange x, Maker maker) throws IOException
	{
		double[] box = new double[4];
		int w = 0, h = 0;
		for (String kv : x.getRequestURI().getRawQuery().split("&"))
		{
			String[] p = kv.split("=", 2);
			String[] v = URLDecoder.decode(p[1], "UTF-8").split(",");
			if (p[0].equals("bbox"))
				for (int k = 0; k < 4; k++)
					box[k] = Double.parseDouble(v[k]);
			else if (p[0].equals("size"))
			{
				w = Integer.parseInt(v[0]);
				h = Integer.parseInt(v[1]);
			}
		}
		made.incrementAndGet();
		BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		image.setRGB(0, 0, w, h, maker.make(box, w, h), 0, w);
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		ImageIO.write(image, "png", bytes);
		x.getResponseHeaders().add("Content-Type", "image/png");
		x.sendResponseHeaders(200, bytes.size());
		try (OutputStream out = x.getResponseBody())
		{
			bytes.writeTo(out);
		}
	}

	/**
	 * Progress saying stop: Web.Cancelled.
	 *
	 * @param export the server
	 */
	private static void stopped(Imagery.Export export)
	{
		Imagery.Warp warp = new Imagery.Warp(FRAME, LEFT, TOP, 1, (int) Math.ceil(WIDE), (int) Math.ceil(HIGH));
		IOException got = null;
		try
		{
			export.fetch(warp.outline(), 1, warp, (done, of) -> false);
		}
		catch (IOException e)
		{
			got = e;
		}
		is("progress says stop: " + got, got instanceof Web.Cancelled);
	}

	/** One picture (part of the area, at its own pixels, turned a little) turned to the track: as every pixel gone through gives. */
	private static void onePicture()
	{
		Random random = new Random(7);
		for (int t = 0; t < 2; t++)
		{
			Imagery.Projection grid = t == 0 ? Imagery.WEB_MERCATOR : Imagery.utm(14, false);
			double[] ll = FRAME.latLon(200 + 100 * t, 600), p = grid.project(ll[0], ll[1]);
			int w = 700 + 50 * t, h = 500 + 30 * t;
			double size = 0.9 + 0.3 * t, turn = Math.toRadians(3 + 3 * t);
			BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
			for (int j = 0; j < h; j++)
				for (int i = 0; i < w; i++)
					image.setRGB(i, j, random.nextInt(0x1000000));
			Imagery.Picture picture = new Imagery.Picture(image, grid,
				new double[] { size * Math.cos(turn), size * Math.sin(turn), size * Math.sin(turn), -size * Math.cos(turn), p[0], p[1] });
			double res = 0.7 + 0.2 * t;
			int width = (int) Math.ceil(WIDE / res), height = (int) Math.ceil(HIGH / res);
			BufferedImage turned = Imagery.warp(picture, FRAME, LEFT, TOP, res, width, height, null);
			int differ = 0, covered = 0;
			for (int row = 0; row < height; row++)
				for (int col = 0; col < width; col++)
				{
					double[] q = FRAME.latLon(LEFT + (col + 0.5) * res, TOP - (row + 0.5) * res);
					int c = picture.colorAt(q[0], q[1]);
					if (c >= 0)
						covered++;
					if ((turned.getRGB(col, row) & 0xFFFFFF) != (c < 0 ? GRAY : c))
						differ++;
				}
			is(String.format(Locale.US, "one picture in %s turned: %d of %d pixels covered, %d differ from every pixel gone through",
				t == 0 ? "Web Mercator" : "UTM", covered, width * height, differ), differ == 0 && covered > 0);
		}
	}

	/**
	 * The box round an outline.
	 *
	 * @param outline its points' latitude and longitude (degrees)
	 * @return south, west, north, east (degrees)
	 */
	private static double[] box(List<double[]> outline)
	{
		double south = 90, west = 180, north = -90, east = -180;
		for (double[] p : outline)
		{
			south = Math.min(south, p[0]);
			north = Math.max(north, p[0]);
			west = Math.min(west, p[1]);
			east = Math.max(east, p[1]);
		}
		return new double[] { south, west, north, east };
	}

	/**
	 * Says how a check went.
	 *
	 * @param what what's checked, and what was found
	 * @param ok whether it's as it should be
	 */
	private static void is(String what, boolean ok)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what);
		if (!ok)
			failed++;
	}
}
