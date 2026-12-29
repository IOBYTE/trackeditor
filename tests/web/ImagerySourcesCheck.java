/*
 *   ImagerySourcesCheck.java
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
import java.net.ServerSocket;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import javax.imageio.ImageIO;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Checks what some image sources need besides their pixels, against servers of
 * its own on this computer (no internet), whose pixels' colors are a function of
 * where they are, in COTA's frame:
 * <ul>
 * <li>a city's tiles with a color of their own outside it (Imagery.Tiles.blank,
 * Buenos Aires' gray), and some tiles that don't come: there the picture has
 * holes, filled from the next source; a roof of that color inside the city isn't
 * one;</li>
 * <li>a city's WMS that answers white outside it even when asked for no color
 * there, as JPEG (Imagery.Export.blank, Sao Paulo's): holes there, its JPEG's
 * blurred edge too (but for a few pixels, where a piece's edge leaves a strip of
 * white too narrow to be clear of the blur), filled from the next source; a white
 * roof inside isn't one;</li>
 * <li>a source that falls back (Source.fallsBack) when its server doesn't answer:
 * the image from the sources after it (Imagery.fetch, fillHoles), passed over
 * when it's one of those; one that doesn't fall back fails; stopped, it stops;</li>
 * <li>tiles that need a key (Imagery.Tiles.keyed, Finland's NLS's): asked for
 * once, asked again when refused (with why), the one that worked kept for the run
 * and told to the asker (to save it); without an asker, or one that won't give
 * one, it fails, saying where a key is made.</li>
 * </ul>
 * Usage: ImagerySourcesCheck. Exit codes: 0 all ok, 1 a check failed, 2 it couldn't
 * run. It takes about a minute (a server that doesn't answer is asked three times,
 * for each of three checks) and a few hundred MB.
 */
public class ImagerySourcesCheck
{
	/** the checks failed */
	private static int					failed;
	/** the color where no picture covers the image (Imagery.Warp's) */
	private static final int			GRAY		= 0x555555;
	/** the city's tiles' color outside it (Buenos Aires') */
	private static final int			CITY_GRAY	= 0xD2D2D2;
	/** the city's WMS's color outside it (Sao Paulo's) */
	private static final int			WHITE		= 0xFFFFFF;
	/** the next source's red and blue */
	private static final int			NEXT		= 7 << 16 | 100;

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

	/** where the city is (Web Mercator m): west of this */
	private static volatile double		cityEast;
	/** the tiles that don't come: those whose column and row add up to a multiple of this */
	private static final int			MISSING		= 9;
	/** the key the keyed tiles want */
	private static final String			GOOD		= "good key";
	/** the keyed tiles' requests: with no key, the wrong one, the right one */
	private static final AtomicInteger	noKey		= new AtomicInteger(), wrongKey = new AtomicInteger(), rightKey = new AtomicInteger();

	/** none made: its checks are static */
	private ImagerySourcesCheck()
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
			Thread t = new Thread(r, "ImagerySourcesCheck server");
			t.setDaemon(true);
			return t;
		}));
		// the city's tiles (Buenos Aires'): its colors in it, gray outside; some don't come
		server.createContext("/tiles/", x -> tile(x, false));
		// tiles that need a key (the NLS's): refused without it (401) or with another (403)
		server.createContext("/keyed/", x -> tile(x, true));
		// the city's WMS (Sao Paulo's): white outside it, even asked for no color there; JPEG
		// asked for, JPEG answered
		server.createContext("/city", x -> {
			double[] box = new double[4];
			int w = 0, h = 0;
			String format = "";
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
			}
			BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
			double sx = (box[2] - box[0]) / w, sy = (box[3] - box[1]) / h;
			for (int j = 0; j < h; j++)
				for (int i = 0; i < w; i++)
				{
					double px = box[0] + (i + 0.5) * sx, py = box[3] - (j + 0.5) * sy;
					image.setRGB(i, j, px >= cityEast ? WHITE : roof(px, py) ? WHITE : color(px, py));
				}
			send(x, image, format.equals("image/jpeg") ? "jpg" : "png");
		});
		// the next source (an image server's exportImage): its own colors (red 7 and blue 100, NEXT)
		server.createContext("/next", x -> {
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
			BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
			double sx = (box[2] - box[0]) / w, sy = (box[3] - box[1]) / h;
			for (int j = 0; j < h; j++)
				for (int i = 0; i < w; i++)
					image.setRGB(i, j, color(box[0] + (i + 0.5) * sx, box[3] - (j + 0.5) * sy) & 0x00FF00 | NEXT);
			send(x, image, "png");
		});
		server.start();
		String at = "http://127.0.0.1:" + server.getAddress().getPort();
		// a server that doesn't answer: a port nothing listens on
		int closed;
		try (ServerSocket s = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")))
		{
			closed = s.getLocalPort();
		}
		try
		{
			blanksFound();
			Imagery.Export next = new Imagery.Export("next", "next's credit", 0.6, at + "/next", (la, lo) -> true);
			Imagery.Tiles tiles = new Imagery.Tiles("city tiles", "its credit", 0.5, at + "/tiles/{z}/{x}/{y}.png", 18, (la, lo) -> true)
				.blank(CITY_GRAY);
			city(tiles, next, 0.5, CITY_GRAY, true, "tiles");
			Imagery.Wms wms = (Imagery.Wms) new Imagery.Wms("city WMS", "its credit", 0.1, at + "/city", "ortho", (la, lo) -> true).blank(WHITE);
			city(wms, next, 0.22, WHITE, false, "WMS (JPEG)");
			Imagery.Source down = new Imagery.Wms("down", "its credit", 0.2, "http://127.0.0.1:" + closed + "/wms", "ortho", (la, lo) -> true)
				.fallsBack();
			Imagery.Source downAlone = new Imagery.Wms("down, not falling back", "its credit", 0.2, "http://127.0.0.1:" + closed + "/wms", "ortho",
				(la, lo) -> true);
			fallsBack(down, downAlone, tiles, next);
			Imagery.Source stopping = new Imagery.Wms("city WMS falling back", "its credit", 0.1, at + "/city", "ortho", (la, lo) -> true).fallsBack();
			stopped(stopping);
			keyed(at);
		}
		finally
		{
			server.stop(0);
		}
		System.out.println(failed == 0 ? "all ok" : failed + " failed");
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * Answers a tile request: the city's colors in it (with a roof of its gray, too
	 * small to be taken for none), gray outside it; the tiles whose column and row
	 * add up to a multiple of MISSING not there (404). Keyed, only with the key.
	 *
	 * @param x the exchange
	 * @param keyed whether it needs the key
	 * @throws IOException when it can't be answered
	 */
	private static void tile(HttpExchange x, boolean keyed) throws IOException
	{
		String query = x.getRequestURI().getRawQuery();
		if (keyed)
		{
			String key = null;
			for (String kv : query == null ? new String[0] : query.split("&"))
				if (kv.startsWith("api-key="))
					key = URLDecoder.decode(kv.substring(8), "UTF-8");
			if (key == null || !key.equals(GOOD))
			{
				(key == null ? noKey : wrongKey).incrementAndGet();
				x.sendResponseHeaders(key == null ? 401 : 403, -1);
				x.close();
				return;
			}
			rightKey.incrementAndGet();
		}
		String[] parts = x.getRequestURI().getPath().replace(".png", "").split("/");
		int z = Integer.parseInt(parts[2]), tx = Integer.parseInt(parts[3]), ty = Integer.parseInt(parts[4]);
		if (!keyed && (tx + ty) % MISSING == 0)
		{
			x.sendResponseHeaders(404, -1);
			x.close();
			return;
		}
		double size = 256 * Math.pow(2, z), world = 2 * Math.PI * Imagery.R;
		BufferedImage image = new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB);
		for (int j = 0; j < 256; j++)
			for (int i = 0; i < 256; i++)
			{
				double px = ((tx * 256 + i + 0.5) / size - 0.5) * world, py = (0.5 - (ty * 256 + j + 0.5) / size) * world;
				boolean outside = !keyed && px >= cityEast;
				// (a roof of the gray: 12 pixels square, in each tile)
				boolean roof = !keyed && i >= 100 && i < 112 && j >= 100 && j < 112;
				image.setRGB(i, j, outside || roof ? CITY_GRAY : color(px, py));
			}
		send(x, image, "png");
	}

	/**
	 * Whether a place is under a white roof, in the city: 2 m square, every 50 m.
	 *
	 * @param x its x in Web Mercator, m
	 * @param y its y
	 * @return whether it is
	 */
	private static boolean roof(double x, double y)
	{
		return Math.floorMod((long) Math.floor(x), 50L) < 2 && Math.floorMod((long) Math.floor(y), 50L) < 2;
	}

	/**
	 * Sends an image.
	 *
	 * @param x the exchange
	 * @param image the image
	 * @param format its format: png or jpg
	 * @throws IOException when it can't be sent
	 */
	private static void send(HttpExchange x, BufferedImage image, String format) throws IOException
	{
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		ImageIO.write(image, format, bytes);
		x.getResponseHeaders().add("Content-Type", format.equals("png") ? "image/png" : "image/jpeg");
		x.sendResponseHeaders(200, bytes.size());
		try (OutputStream out = x.getResponseBody())
		{
			bytes.writeTo(out);
		}
	}

	/**
	 * The servers' color at a place: red and green from x and y in steps of a third
	 * and a half meter, blue 20 or 220 in a checker of 7 m.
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
	 * Where an image has the color for none: an area of it (and the JPEG's blurred
	 * edge round it), and no color; not a square of it too small to be an area.
	 *
	 * @throws IOException when the JPEG can't be made
	 */
	private static void blanksFound() throws IOException
	{
		int w = 200, h = 150;
		BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		for (int j = 0; j < h; j++)
			for (int i = 0; i < w; i++)
				image.setRGB(i, j, i >= 120 || i >= 40 && i < 60 && j >= 40 && j < 60 ? WHITE : color(i * 0.37, j * 0.53));
		// as JPEG, as a server sends it
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		ImageIO.write(image, "jpg", bytes);
		BufferedImage jpeg = ImageIO.read(new java.io.ByteArrayInputStream(bytes.toByteArray()));
		boolean[] holes = Imagery.blanks(jpeg, WHITE);
		int area = 0, areaHoles = 0, roof = 0, rest = 0, edge = 0;
		for (int j = 0; j < h; j++)
			for (int i = 0; i < w; i++)
			{
				boolean hole = holes != null && holes[j * w + i];
				int c = jpeg.getRGB(i, j);
				boolean whitish = (c >> 16 & 255) > 200 && (c >> 8 & 255) > 200 && (c & 255) > 200;
				if (i >= 120)
				{
					area++;
					if (hole)
						areaHoles++;
				}
				else if (hole && i >= 40 && i < 60 && j >= 40 && j < 60)
					roof++;
				else if (hole)
					rest++;
				else if (whitish && i >= 112)
					edge++;
			}
		is(String.format(Locale.US, "the color for none in a JPEG: its area %d of %d pixels holes; a square of it 20 pixels across %d; elsewhere %d; "
			+ "whitish left at its edge %d", areaHoles, area, roof, rest, edge), areaHoles >= area - area / 1000 && roof == 0 && rest <= 2 * h
				&& edge == 0);
		// no color (a PNG's transparent pixels) is none too
		BufferedImage clear = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		boolean[] none = Imagery.blanks(clear, WHITE);
		int count = 0;
		for (boolean b : none == null ? new boolean[0] : none)
			if (b)
				count++;
		is("no color is none too: " + count + " of 4096 pixels holes", count == 4096);
	}

	/**
	 * A city's source with its color for none outside it: holes there (and where
	 * tiles don't come), filled from the next source; its roofs of that color left
	 * as they are.
	 *
	 * @param city the city's source
	 * @param next the next source
	 * @param res the image's pixels, m
	 * @param none its color for none
	 * @param missing whether some of its tiles don't come (holes in the city too)
	 * @param what what it is, for the checks' lines
	 * @throws IOException when the image can't be had
	 */
	private static void city(Imagery.Source city, Imagery.Source next, double res, int none, boolean missing, String what) throws IOException
	{
		int width = (int) Math.ceil(WIDE / res), height = (int) Math.ceil(HIGH / res);
		Imagery.Warp warp = new Imagery.Warp(FRAME, LEFT, TOP, res, width, height);
		double[] box = box(warp.outline());
		double[] sw = Imagery.WEB_MERCATOR.project(box[0], box[1]), ne = Imagery.WEB_MERCATOR.project(box[2], box[3]);
		cityEast = sw[0] + 0.45 * (ne[0] - sw[0]);
		IOException why = Imagery.fetch(city, warp, res, warp, null);
		int[] in = new int[5], out = new int[5];
		count(warp.image(null), res, none, in, out);
		is(String.format(Locale.US, "%s at %.2f m: in the city %d of %d pixels its (%d its color for none: roofs), %d holes%s; outside it %d of %d holes",
			what, res, in[1] + in[4], in[0], in[4], in[2], missing ? " (tiles that didn't come)" : "", out[2], out[0]),
			why == null && all(in[1] + in[2] + in[4], in[0]) && in[4] > 0 && (missing ? in[2] > 0 : in[2] == 0) && out[2] == out[0]);
		List<Imagery.Source> filled = Imagery.fillHoles(warp, city, Arrays.asList(city, next), res, null, null);
		in = new int[5];
		out = new int[5];
		BufferedImage image = warp.image(null);
		count(image, res, none, in, out);
		// its color for none anywhere outside the city (to a pixel from its edge, the JPEG's
		// blur too): a few at most, where a piece's edge leaves a strip of it too narrow to
		// be clear of the JPEG's blur
		int left = 0, outside = 0;
		for (int j = 0; j < height; j++)
			for (int i = 0; i < width; i++)
			{
				double[] ll = FRAME.latLon(LEFT + (i + 0.5) * res, TOP - (j + 0.5) * res);
				if (Imagery.WEB_MERCATOR.project(ll[0], ll[1])[0] < cityEast + res)
					continue;
				outside++;
				int c = image.getRGB(i, j);
				if (Math.abs((c >> 16 & 255) - (none >> 16 & 255)) <= 48 && Math.abs((c >> 8 & 255) - (none >> 8 & 255)) <= 48
					&& Math.abs((c & 255) - (none & 255)) <= 48)
					left++;
			}
		is(String.format(Locale.US, "%s: the holes filled from the next source (%d left): outside the city %d of %d pixels its; in it %d of %d the city's, "
			+ "%d the next's%s; near its color for none outside the city %d of %d", what, warp.holes(), out[3], out[0], in[1] + in[4], in[0], in[3],
			missing ? " (tiles that didn't come)" : "", left, outside), warp.holes() == 0 && filled.size() == 1 && out[3] == out[0]
				&& all(in[1] + in[3] + in[4], in[0]) && (missing ? in[3] > 0 : all(in[1] + in[4], in[0])) && left <= outside / 1000);
	}

	/**
	 * Whether a count is all of them: but for one in ten thousand, as a pixel
	 * interpolated at the edge of a blue square (or blurred by a JPEG) can be any
	 * color, the next source's too.
	 *
	 * @param some the count
	 * @param of the pixels counted
	 * @return whether it is
	 */
	private static boolean all(int some, int of)
	{
		return some >= of - of / 10000;
	}

	/**
	 * Counts an image's pixels in the city and outside it (3 m and more from its
	 * edge): each's count, the city's colors, the gray ones (holes), the next
	 * source's (its red and blue) and the color for none.
	 *
	 * @param image the image
	 * @param res its pixels, m
	 * @param none the color for none
	 * @param in counted in the city
	 * @param out counted outside it
	 */
	private static void count(BufferedImage image, double res, int none, int[] in, int[] out)
	{
		double margin = 3 / Math.cos(Math.toRadians(FRAME.latLon(0, 0)[0]));
		for (int j = 0; j < image.getHeight(); j += 3)
			for (int i = 0; i < image.getWidth(); i += 3)
			{
				double[] ll = FRAME.latLon(LEFT + (i + 0.5) * res, TOP - (j + 0.5) * res);
				double x = Imagery.WEB_MERCATOR.project(ll[0], ll[1])[0];
				int[] where = x < cityEast - margin ? in : x > cityEast + margin ? out : null;
				if (where == null)
					continue;
				int c = image.getRGB(i, j) & 0xFFFFFF;
				where[0]++;
				if (c == GRAY)
					where[2]++;
				else if ((c & 0xFF00FF) == NEXT)
					where[3]++;
				else if (Math.abs((c >> 16 & 255) - (none >> 16 & 255)) <= 8 && Math.abs((c >> 8 & 255) - (none >> 8 & 255)) <= 8
					&& Math.abs((c & 255) - (none & 255)) <= 8)
					where[4]++;
				else
					where[1]++;
			}
	}

	/**
	 * A source that falls back, whose server doesn't answer: the image all holes, all
	 * filled from the next source; one that doesn't fall back fails; one after the
	 * first, passed over.
	 *
	 * @param down the source that falls back
	 * @param downAlone one that doesn't
	 * @param tiles a source with holes (the city's tiles)
	 * @param next the next source
	 * @throws IOException when the image can't be had
	 */
	private static void fallsBack(Imagery.Source down, Imagery.Source downAlone, Imagery.Source tiles, Imagery.Source next) throws IOException
	{
		double res = 1;
		int width = (int) Math.ceil(WIDE / res), height = (int) Math.ceil(HIGH / res);
		Imagery.Warp warp = new Imagery.Warp(FRAME, LEFT, TOP, res, width, height);
		IOException why = Imagery.fetch(down, warp, res, warp, null);
		int holes = warp.holes();
		List<Imagery.Source> filled = Imagery.fillHoles(warp, down, Arrays.asList(down, next), res, null, null);
		int theNext = 0;
		BufferedImage image = warp.image(null);
		for (int j = 0; j < height; j++)
			for (int i = 0; i < width; i++)
				if ((image.getRGB(i, j) & 0xFF00FF) == NEXT)
					theNext++;
		is(String.format(Locale.US, "a source that falls back, its server not answering (%s): %d of %d pixels holes, then %d the next source's (%d left)",
			why, holes, width * height, theNext, warp.holes()), why != null && holes == width * height && filled.equals(Arrays.asList(next))
				&& theNext == width * height && warp.holes() == 0);
		IOException failed = null;
		try
		{
			Imagery.fetch(downAlone, new Imagery.Warp(FRAME, LEFT, TOP, res, width, height), res, warp, null);
		}
		catch (IOException e)
		{
			failed = e;
		}
		is("one that doesn't fall back fails: " + failed, failed != null && !Web.isCancelled(failed));
		// after a source with holes: passed over, the next asked
		Imagery.Warp after = new Imagery.Warp(FRAME, LEFT, TOP, res, width, height);
		Imagery.fetch(tiles, after, res, after, null);
		List<Imagery.Source> asked = new ArrayList<Imagery.Source>(), passed = new ArrayList<Imagery.Source>();
		filled = Imagery.fillHoles(after, tiles, Arrays.asList(tiles, down, next), res, asked::add, (s, e) -> passed.add(s), null);
		is(String.format(Locale.US, "one after a source with holes: asked %s, passed over %s, filled from %s (%d holes left)", asked, passed, filled,
			after.holes()), asked.equals(Arrays.asList(down, next)) && passed.equals(Arrays.asList(down)) && filled.equals(Arrays.asList(next))
				&& after.holes() == 0);
	}

	/**
	 * A source that falls back, stopped: it stops (Web.Cancelled), not falling back.
	 *
	 * @param source the source
	 */
	private static void stopped(Imagery.Source source)
	{
		Imagery.Warp warp = new Imagery.Warp(FRAME, LEFT, TOP, 1, (int) Math.ceil(WIDE), (int) Math.ceil(HIGH));
		IOException got = null;
		try
		{
			Imagery.fetch(source, warp, 1, warp, (done, of) -> false);
		}
		catch (IOException e)
		{
			got = e;
		}
		is("a source that falls back, stopped: " + got + " (" + warp.holes() + " holes)", got instanceof Web.Cancelled && warp.holes() == 0);
	}

	/** an asker that answers with the keys given, in turn, and keeps what it was asked and told */
	private static final class Answers implements Imagery.Key.Asker
	{
		final java.util.Deque<String>	keys		= new java.util.ArrayDeque<String>();
		final List<String>				problems	= new ArrayList<String>();
		final List<String>				accepted	= new ArrayList<String>();

		Answers(String... keys)
		{
			this.keys.addAll(Arrays.asList(keys));
		}

		@Override
		public String ask(Imagery.Key key, String problem)
		{
			problems.add(String.valueOf(problem));
			return keys.poll();
		}

		@Override
		public void accepted(Imagery.Key key, String value)
		{
			accepted.add(value);
		}
	}

	/**
	 * Tiles that need a key: asked for once, asked again when refused, the one that
	 * worked kept and told to the asker; none to be had, it fails saying where a key
	 * is made.
	 *
	 * @param at the server's address
	 * @throws IOException when the image can't be had
	 */
	private static void keyed(String at) throws IOException
	{
		Imagery.Key.Asker before = Imagery.Key.asker;
		try
		{
			Imagery.Key key = new Imagery.Key("the test service", "https://example.com/keys", "TestKey");
			Imagery.Tiles tiles = new Imagery.Tiles("keyed", "its credit", 2, at + "/keyed/{z}/{x}/{y}.png?api-key={key}", 18, (la, lo) -> true).keyed(key);
			Answers answers = new Answers("wrong key", GOOD);
			Imagery.Key.asker = answers;
			double res = 2;
			int width = (int) Math.ceil(WIDE / res), height = (int) Math.ceil(HIGH / res);
			Imagery.Warp warp = new Imagery.Warp(FRAME, LEFT, TOP, res, width, height);
			Imagery.fetch(tiles, warp, res, warp, null);
			int gray = 0;
			BufferedImage image = warp.image(null);
			for (int j = 0; j < height; j++)
				for (int i = 0; i < width; i++)
					if ((image.getRGB(i, j) & 0xFFFFFF) == GRAY)
						gray++;
			is(String.format(Locale.US, "a key: asked %s, told it worked %s; the server refused the wrong one %d time(s), had no key %d; %d gray pixels",
				answers.problems, answers.accepted, wrongKey.get(), noKey.get(), gray), answers.problems.equals(Arrays.asList("null", "The key was refused."))
					&& answers.accepted.equals(Arrays.asList(GOOD)) && wrongKey.get() == 1 && noKey.get() == 0 && gray == 0);
			int right = rightKey.get();
			Imagery.fetch(tiles, new Imagery.Warp(FRAME, LEFT, TOP, res, width, height), res, warp, null);
			is("asked again for its tiles: not asked for the key again (" + answers.problems.size() + " asks), " + (rightKey.get() - right)
				+ " tiles with it", answers.problems.size() == 2 && rightKey.get() > right);
			// none to be had: no asker, or one that won't give one
			for (int t = 0; t < 2; t++)
			{
				Imagery.Key none = new Imagery.Key("the test service", "https://example.com/keys", "TestKey");
				Imagery.Tiles without = new Imagery.Tiles("keyed", "its credit", 2, at + "/keyed/{z}/{x}/{y}.png?api-key={key}", 18, (la, lo) -> true)
					.keyed(none);
				Imagery.Key.asker = t == 0 ? null : new Answers();
				IOException got = null;
				try
				{
					Imagery.fetch(without, new Imagery.Warp(FRAME, LEFT, TOP, res, width, height), res, warp, null);
				}
				catch (IOException e)
				{
					got = e;
				}
				is((t == 0 ? "no one to ask" : "no key given") + ": " + got,
					got != null && got.getMessage().contains("needs a free key") && got.getMessage().contains("https://example.com/keys"));
			}
		}
		finally
		{
			Imagery.Key.asker = before;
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
