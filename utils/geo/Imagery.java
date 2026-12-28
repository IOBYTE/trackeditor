package utils.geo;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/**
 * Aerial images for the 2D view's background: from a source that allows them to
 * be saved (or the user's own, with a world file), turned and scaled to the
 * editor's own frame, and saved with the source's credit in a corner.
 */
public final class Imagery
{
	/** the WGS84 sphere Web Mercator uses, m */
	static final double	R	= 6378137;

	private Imagery()
	{
	}

	/** told how far the download is; @return false to stop */
	public interface Progress
	{
		/** @return false to stop: count of the pieces (tiles, or parts of a large image) are in */
		boolean done(int count, int of);

		/** how much of the piece being downloaded has arrived; attempt 0 for the first try, 1 for the second... */
		default void received(long bytes, int attempt)
		{
		}
	}

	/** told of each piece of an image as it comes in */
	public interface Pieces
	{
		/**
		 * A piece of the image has come in.
		 *
		 * @param picture the piece: a picture of part of the area
		 */
		void piece(Picture picture);
	}

	/** a map projection: latitude and longitude (degrees) to x, y (m, or degrees) */
	public interface Projection
	{
		double[] project(double lat, double lon);
	}

	public static final Projection	LAT_LON		= (lat, lon) -> new double[] { lon, lat };

	public static final Projection	WEB_MERCATOR	= Projections.WEB_MERCATOR::project;

	public static final Projection	RD_NEW		= RdNew::fromLatLon;

	/** @return UTM (WGS84) in a zone, north or south (see Projections.utm) */
	public static Projection utm(int zone, boolean south)
	{
		return Projections.utm(zone, south)::project;
	}

	/**
	 * An image of the earth: its pixels from projected x, y by an affine transform
	 * (a world file's six numbers: x size, rotations, y size, and the top left
	 * pixel's center).
	 */
	public static final class Picture
	{
		final BufferedImage	image;
		final Projection	projection;
		/** pixel center (col, row) = inverse of x = A col + B row + C, y = D col + E row + F */
		final double		a, b, c, d, e, f;
		final double		det;
		/**
		 * the size of the source's pixels it came in, m (ground meters, at its middle):
		 * coarser than asked when the finer tiles would have been too many; NaN when not known
		 */
		public double		sourcePixels	= Double.NaN;
		/**
		 * the pixels round its edge that are there only for interpolating the pixels
		 * next to them (a piece of a larger image, with its neighbors' pixels): it
		 * covers only from the centers of the outermost of them on; none (0) for a
		 * picture that covers up to its pixels' outer edges
		 */
		int					border;
		/**
		 * its pixels that are a server's placeholder for having no image there
		 * (Placeholder), a row after another: never drawn; null for none
		 */
		boolean[]			holes;

		public Picture(BufferedImage image, Projection projection, double[] worldFile)
		{
			this.image = image;
			this.projection = projection;
			a = worldFile[0];
			d = worldFile[1];
			b = worldFile[2];
			e = worldFile[3];
			c = worldFile[4];
			f = worldFile[5];
			det = a * e - b * d;
		}

		/** @return the color at a place, interpolated, or -1 outside (or in its border's outer part) */
		int colorAt(double lat, double lon)
		{
			double[] p = projection.project(lat, lon);
			double dx = p[0] - c, dy = p[1] - f;
			double col = (e * dx - b * dy) / det, row = (a * dy - d * dx) / det;
			if (border > 0
				&& (col < border - 1 || row < border - 1 || col > image.getWidth() - border || row > image.getHeight() - border))
				return -1;
			if (holes != null && nextToHole(col, row))
				return HOLE;
			return bilinear(image, col, row);
		}

		/**
		 * Whether a pixel position's color would be interpolated from a hole.
		 *
		 * @param col its column (pixel centers at whole numbers)
		 * @param row its row
		 * @return whether a pixel it's interpolated from (bilinear's) is a hole
		 */
		private boolean nextToHole(double col, double row)
		{
			int w = image.getWidth(), h = image.getHeight();
			if (col < -0.5 || row < -0.5 || col > w - 0.5 || row > h - 0.5)
				return false;
			int c0 = (int) Math.floor(col), r0 = (int) Math.floor(row);
			double tx = col - c0, ty = row - r0;
			for (int dr = 0; dr <= 1; dr++)
				for (int dc = 0; dc <= 1; dc++)
					if ((dc == 0 ? 1 - tx : tx) * (dr == 0 ? 1 - ty : ty) > 0
						&& holes[Math.max(0, Math.min(h - 1, r0 + dr)) * w + Math.max(0, Math.min(w - 1, c0 + dc))])
						return true;
			return false;
		}
	}

	/** @return the image's color at a pixel position (pixel centers at whole numbers), or -1 outside */
	public static int bilinear(BufferedImage image, double col, double row)
	{
		int w = image.getWidth(), h = image.getHeight();
		if (col < -0.5 || row < -0.5 || col > w - 0.5 || row > h - 0.5)
			return -1;
		int c0 = (int) Math.floor(col), r0 = (int) Math.floor(row);
		double tx = col - c0, ty = row - r0;
		double[] sum = new double[3];
		for (int dr = 0; dr <= 1; dr++)
			for (int dc = 0; dc <= 1; dc++)
			{
				int rgb = image.getRGB(Math.max(0, Math.min(w - 1, c0 + dc)), Math.max(0, Math.min(h - 1, r0 + dr)));
				double wgt = (dc == 0 ? 1 - tx : tx) * (dr == 0 ? 1 - ty : ty);
				sum[0] += wgt * ((rgb >> 16) & 0xff);
				sum[1] += wgt * ((rgb >> 8) & 0xff);
				sum[2] += wgt * (rgb & 0xff);
			}
		return ((int) Math.round(sum[0]) << 16) | ((int) Math.round(sum[1]) << 8) | (int) Math.round(sum[2]);
	}

	/** a source of aerial images */
	public abstract static class Source
	{
		public final String	name;
		/** written in the image's corner */
		public final String	credit;
		/** its finest pixels, m */
		public final double	resolution;

		Source(String name, String credit, double resolution)
		{
			this.name = name;
			this.credit = credit;
			this.resolution = resolution;
		}

		public abstract boolean covers(double lat, double lon);

		/** the same source when it has the same name: sources() makes them anew each time */
		@Override
		public boolean equals(Object o)
		{
			return o instanceof Source && ((Source) o).name.equals(name);
		}

		@Override
		public int hashCode()
		{
			return name.hashCode();
		}

		/**
		 * @return a picture covering the area (degrees: south, west, north, east) at
		 *         about resolution m a pixel
		 */
		public abstract Picture fetch(double south, double west, double north, double east, double resolution, Progress progress) throws IOException;

		/**
		 * Gets the image of an area piece by piece, each piece given to pieces as it
		 * comes in: by default the one picture of the box round the area (fetch).
		 *
		 * @param outline the area's outline: its points' latitude and longitude
		 *            (degrees), in order round it
		 * @param resolution about how large its pixels are, m
		 * @param pieces told of each piece
		 * @param progress told how far the download is; null for none
		 * @throws IOException when the image can't be had
		 */
		public void fetch(List<double[]> outline, double resolution, Pieces pieces, Progress progress) throws IOException
		{
			double south = 90, north = -90, west = 180, east = -180;
			for (double[] point : outline)
			{
				south = Math.min(south, point[0]);
				north = Math.max(north, point[0]);
				west = Math.min(west, point[1]);
				east = Math.max(east, point[1]);
			}
			pieces.piece(fetch(south, west, north, east, resolution, progress));
		}

		@Override
		public String toString()
		{
			return name;
		}
	}

	/** Web Mercator tiles ("Google" tiling), from a URL with {z}, {x} and {y} */
	static class Tiles extends Source
	{
		private final String	url;
		private final int		maxZoom;
		private final java.util.function.BiPredicate<Double, Double>	covers;

		Tiles(String name, String credit, double resolution, String url, int maxZoom, java.util.function.BiPredicate<Double, Double> covers)
		{
			super(name, credit, resolution);
			this.url = url;
			this.maxZoom = maxZoom;
			this.covers = covers;
		}

		@Override
		public boolean covers(double lat, double lon)
		{
			return covers.test(lat, lon);
		}

		@Override
		public Picture fetch(double south, double west, double north, double east, double resolution, Progress progress) throws IOException
		{
			// the zoom whose pixels are at least as fine as asked
			double lat = (south + north) / 2;
			double atZero = 2 * Math.PI * R * Math.cos(Math.toRadians(lat)) / 256;
			int z = (int) Math.ceil(Math.log(atZero / resolution) / Math.log(2));
			z = Math.max(1, Math.min(maxZoom, z));
			// too many tiles at that zoom (its pixels up to twice as fine as asked): the next
			// coarser one, as long as its pixels are at most twice as coarse as asked
			double size;
			int x0, x1, y0, y1, across, down;
			for (;;)
			{
				size = 256 * Math.pow(2, z);
				x0 = (int) Math.floor(worldX(west, size) / 256);
				x1 = (int) Math.floor(worldX(east, size) / 256);
				y0 = (int) Math.floor(worldY(north, size) / 256);
				y1 = (int) Math.floor(worldY(south, size) / 256);
				across = x1 - x0 + 1;
				down = y1 - y0 + 1;
				if ((long) across * down <= MAX_TILES)
					break;
				if (z <= 1 || atZero / Math.pow(2, z - 1) > 2 * resolution)
					throw new IOException(String.format(Locale.US, "%d tiles: too many; ask for coarser pixels", across * down));
				z--;
			}
			BufferedImage mosaic = new BufferedImage(across * 256, down * 256, BufferedImage.TYPE_INT_RGB);
			Graphics2D g = mosaic.createGraphics();
			g.setColor(new Color(0x55, 0x55, 0x55));
			g.fillRect(0, 0, mosaic.getWidth(), mosaic.getHeight());
			int done = 0, missing = 0;
			IOException last = null;
			Web.check(progress == null || progress.done(0, across * down));
			for (int ty = y0; ty <= y1; ty++)
				for (int tx = x0; tx <= x1; tx++)
				{
					String u = url.replace("{z}", Integer.toString(z)).replace("{x}", Integer.toString(tx)).replace("{y}", Integer.toString(ty));
					try
					{
						BufferedImage tile = ImageIO.read(new ByteArrayInputStream(Web.get(u)));
						if (tile != null)
							g.drawImage(tile, (tx - x0) * 256, (ty - y0) * 256, 256, 256, null);
						else
							missing++;
					}
					catch (IOException ex)
					{
						if (Web.isCancelled(ex))
							throw ex;
						last = ex;
						missing++;
					}
					done++;
					Web.check(progress == null || progress.done(done, across * down));
				}
			g.dispose();
			if (missing == done)
				throw last != null ? last : new IOException("no tiles came");
			// the mosaic's pixels in world pixels at zoom z (a Web Mercator scaled)
			final double sz = size;
			Projection world = (la, lo) -> new double[] { worldX(lo, sz), worldY(la, sz) };
			Picture picture = new Picture(mosaic, world, new double[] { 1, 0, 0, 1, x0 * 256 + 0.5, y0 * 256 + 0.5 });
			picture.sourcePixels = atZero / Math.pow(2, z);
			return picture;
		}

		/** the most tiles one picture is made of: 2500 of 256 by 256 pixels, about 650 MB */
		static final int	MAX_TILES	= 2500;

		static double worldX(double lon, double size)
		{
			return (lon + 180) / 360 * size;
		}

		static double worldY(double lat, double size)
		{
			double s = Math.sin(Math.toRadians(Math.max(-85.0511, Math.min(85.0511, lat))));
			return (0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)) * size;
		}
	}

	/** an ArcGIS image server's exportImage, in Web Mercator, in pieces of at most PIECE pixels */
	static class Export extends Source
	{
		/** the most pixels across or down that one piece of the image is asked for in */
		static final int	PIECE	= 2000;
		/** a piece with the server's placeholder is asked for again finer only up to this many times its pixels across */
		static final double	FINER	= 3;
		/**
		 * the coarsest pixels the server gives all it has at (grid m): asked for
		 * coarser, it can send its placeholder for parts it has finer; NaN when not
		 * known (it's not asked for again)
		 */
		private double		fullTo	= Double.NaN;

		private final String	url;
		/** what else each piece's address asks for (which bands, say), from &amp; on; or empty */
		private final String	extra;
		private final java.util.function.BiPredicate<Double, Double>	covers;
		/**
		 * the grid the image is asked for in, and its spatial reference's number: Web
		 * Mercator (3857), unless the server can't move its images there properly (one
		 * that shifts them across datums without the shift between them): its own
		 */
		private final Projection	grid;
		private final int			wkid;

		Export(String name, String credit, double resolution, String url, java.util.function.BiPredicate<Double, Double> covers)
		{
			this(name, credit, resolution, url, "", covers);
		}

		Export(String name, String credit, double resolution, String url, String extra, java.util.function.BiPredicate<Double, Double> covers)
		{
			this(name, credit, resolution, url, extra, covers, WEB_MERCATOR, 3857);
		}

		Export(String name, String credit, double resolution, String url, String extra, java.util.function.BiPredicate<Double, Double> covers,
			Projection grid, int wkid)
		{
			super(name, credit, resolution);
			this.url = url;
			this.extra = extra;
			this.covers = covers;
			this.grid = grid;
			this.wkid = wkid;
		}

		@Override
		public boolean covers(double lat, double lon)
		{
			return covers.test(lat, lon);
		}

		@Override
		public Picture fetch(double south, double west, double north, double east, double resolution, Progress progress) throws IOException
		{
			// the box round the area's corners in the grid (a grid other than Web Mercator
			// isn't square to latitude and longitude)
			double[] sw = { Double.MAX_VALUE, Double.MAX_VALUE }, ne = { -Double.MAX_VALUE, -Double.MAX_VALUE };
			for (double[] corner : new double[][] { grid.project(south, west), grid.project(south, east), grid.project(north, west),
				grid.project(north, east) })
			{
				sw[0] = Math.min(sw[0], corner[0]);
				sw[1] = Math.min(sw[1], corner[1]);
				ne[0] = Math.max(ne[0], corner[0]);
				ne[1] = Math.max(ne[1], corner[1]);
			}
			// Web Mercator meters are larger than ground meters by 1 / cos(latitude);
			// another grid's (transverse Mercator) are ground meters
			double px = wkid == 3857 ? resolution / Math.cos(Math.toRadians((south + north) / 2)) : resolution;
			int w = (int) Math.ceil((ne[0] - sw[0]) / px), h = (int) Math.ceil((ne[1] - sw[1]) / px);
			if ((long) w * h > 100000000L)
				throw new IOException(String.format(Locale.US, "%d by %d pixels: too many; ask for coarser pixels", w, h));
			BufferedImage mosaic = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
			Graphics2D g = mosaic.createGraphics();
			int across = (w + PIECE - 1) / PIECE, down = (h + PIECE - 1) / PIECE, done = 0;
			Web.check(progress == null || progress.done(0, across * down));
			for (int j = 0; j < down; j++)
				for (int i = 0; i < across; i++)
				{
					int pw = Math.min(PIECE, w - i * PIECE), ph = Math.min(PIECE, h - j * PIECE);
					double xmin = sw[0] + i * PIECE * px, ymax = ne[1] - j * PIECE * px;
					// (each part scaled to the size asked for, at its place in the mosaic)
					piece((part, partW, partH, partX, partY) -> g.drawImage(part, (int) Math.round((partX - sw[0]) / px),
						(int) Math.round((ne[1] - partY) / px), partW, partH, null), pw, ph, xmin, ymax, px, px, progress);
					done++;
					Web.check(progress == null || progress.done(done, across * down));
				}
			g.dispose();
			return new Picture(mosaic, grid, new double[] { px, 0, 0, -px, sw[0] + px / 2, ne[1] - px / 2 });
		}

		/**
		 * Gets the image of an area in pieces of at most PIECE pixels, only those that
		 * the area's outline meets, each given to pieces as it comes in: with a pixel's
		 * border from the server round it (Picture.border), so that it's interpolated
		 * up to its edge as it is inside, from the pixels its neighbors have. The box
		 * round the area isn't kept whole, so its size has no limit here: the area's
		 * image has its own. Where a piece has the server's placeholder for having no
		 * image (Placeholder), it's left out (Picture.holes); asked for coarser than the
		 * pixels the server gives all it has at (fullTo), the piece is asked for again
		 * at those, and made smaller, first.
		 *
		 * @param outline the area's outline: its points' latitude and longitude
		 *            (degrees), in order round it
		 * @param resolution about how large its pixels are, m
		 * @param pieces told of each piece
		 * @param progress told how far the download is; null for none
		 * @throws IOException when a piece can't be had
		 */
		@Override
		public void fetch(List<double[]> outline, double resolution, Pieces pieces, Progress progress) throws IOException
		{
			// the outline in the grid, and the box round it
			int n = outline.size();
			double[] gx = new double[n], gy = new double[n];
			double south = 90, north = -90, xmin = Double.MAX_VALUE, ymin = Double.MAX_VALUE, xmax = -Double.MAX_VALUE, ymax = -Double.MAX_VALUE;
			for (int k = 0; k < n; k++)
			{
				double[] point = outline.get(k), p = grid.project(point[0], point[1]);
				gx[k] = p[0];
				gy[k] = p[1];
				south = Math.min(south, point[0]);
				north = Math.max(north, point[0]);
				xmin = Math.min(xmin, p[0]);
				ymin = Math.min(ymin, p[1]);
				xmax = Math.max(xmax, p[0]);
				ymax = Math.max(ymax, p[1]);
			}
			// Web Mercator meters are larger than ground meters by 1 / cos(latitude);
			// another grid's (transverse Mercator) are ground meters
			double px = wkid == 3857 ? resolution / Math.cos(Math.toRadians((south + north) / 2)) : resolution;
			// each piece PIECE pixels at most with its border, inner of them without
			int w = (int) Math.ceil((xmax - xmin) / px), h = (int) Math.ceil((ymax - ymin) / px), inner = PIECE - 2;
			int across = (w + inner - 1) / inner, down = (h + inner - 1) / inner;
			// the pieces the area meets (or comes within two pixels of: its edge's pixels are
			// interpolated from the pixels round them)
			List<int[]> needed = new ArrayList<int[]>();
			for (int j = 0; j < down; j++)
				for (int i = 0; i < across; i++)
				{
					int pw = Math.min(inner, w - i * inner), ph = Math.min(inner, h - j * inner);
					double left = xmin + i * inner * px, top = ymax - j * inner * px;
					if (meets(gx, gy, left - 2 * px, top - (ph + 2) * px, left + (pw + 2) * px, top + 2 * px))
						needed.add(new int[] { i, j, pw, ph });
				}
			int done = 0;
			Web.check(progress == null || progress.done(0, needed.size()));
			for (int[] piece : needed)
			{
				// the piece and its border
				int pw = piece[2] + 2, ph = piece[3] + 2;
				double left = xmin + piece[0] * inner * px - px, top = ymax - piece[1] * inner * px + px;
				BufferedImage image = assemble(pw, ph, left, top, px, px, progress);
				boolean[] holes = Placeholder.find(image);
				if (holes != null && px > fullTo && px <= FINER * fullTo)
				{
					// asked for again at the pixels the server gives all it has at (as
					// near as whole pixels across and down the piece come), and made smaller
					int fw = (int) Math.ceil(pw * px / fullTo), fh = (int) Math.ceil(ph * px / fullTo);
					BufferedImage fine = assemble(fw, fh, left, top, pw * px / fw, ph * px / fh, progress);
					holes = shrink(fine, Placeholder.find(fine), image);
				}
				Picture picture = new Picture(image, grid, new double[] { px, 0, 0, -px, left + px / 2, top - px / 2 });
				picture.border = 1;
				picture.holes = holes;
				pieces.piece(picture);
				done++;
				Web.check(progress == null || progress.done(done, needed.size()));
			}
		}

		/**
		 * The image of a box, asked for in parts of at most PIECE pixels across and
		 * down (and in smaller ones when the server is too slow for those), each
		 * scaled to the size asked for, as in a mosaic.
		 *
		 * @param w its pixels across
		 * @param h its pixels down
		 * @param xmin its left side's x (grid m)
		 * @param ymax its top side's y (grid m)
		 * @param sx the width of its pixels (grid m)
		 * @param sy their height (grid m)
		 * @param progress told how much has arrived; null for nothing
		 * @return the image
		 * @throws IOException when a part can't be had
		 */
		private BufferedImage assemble(int w, int h, double xmin, double ymax, double sx, double sy, Progress progress) throws IOException
		{
			BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
			Graphics2D g = image.createGraphics();
			try
			{
				Part draw = (part, partW, partH, partX, partY) -> g.drawImage(part, (int) Math.round((partX - xmin) / sx),
					(int) Math.round((ymax - partY) / sy), partW, partH, null);
				for (int y = 0; y < h; y += PIECE)
					for (int x = 0; x < w; x += PIECE)
						piece(draw, Math.min(PIECE, w - x), Math.min(PIECE, h - y), xmin + x * sx, ymax - y * sy, sx, sy, progress);
			}
			finally
			{
				g.dispose();
			}
			return image;
		}

		/**
		 * Sets the pixels the server gives all it has at, Web Mercator m (or its own
		 * grid's): asked for coarser, it can send its placeholder (Placeholder) for
		 * parts it has finer.
		 *
		 * @param pixels the coarsest such pixels
		 * @return this source
		 */
		Export fullTo(double pixels)
		{
			fullTo = pixels;
			return this;
		}

		/** told of each part of the image as it comes: its pixels, and its box in pixels and in the grid */
		private interface Part
		{
			/**
			 * A part of the image has come in.
			 *
			 * @param image the server's image of the part
			 * @param pw the part's pixels across, as asked for
			 * @param ph its pixels down
			 * @param xmin its left side's x (grid m)
			 * @param ymax its top side's y (grid m)
			 */
			void got(BufferedImage image, int pw, int ph, double xmin, double ymax);
		}

		/** @return the address of a piece: its box in Web Mercator m, and its size in pixels */
		String pieceUrl(double xmin, double ymin, double xmax, double ymax, int pw, int ph)
		{
			return String.format(Locale.US, "%s?bbox=%.3f,%.3f,%.3f,%.3f&bboxSR=%d&imageSR=%d&size=%d,%d&format=jpg"
				+ "&interpolation=RSP_BilinearInterpolation&f=image%s", url, xmin, ymin, xmax, ymax, wkid, wkid, pw, ph, extra);
		}

		/**
		 * Gets a piece of the image, pw by ph pixels from xmin, ymax (grid m), and
		 * gives it to out. When the server is too slow or busy to make it (HTTP 502,
		 * 503 or 504, or no answer in time), it's asked for in four quarters instead,
		 * as a smaller image is quicker to make: at once, as asking again for the
		 * same can take as long again; down to SMALLEST_PIECE pixels across, which
		 * gets Web.get's tries.
		 *
		 * @param out told of the piece, or of each of its parts
		 * @param pw the piece's pixels across
		 * @param ph its pixels down
		 * @param xmin its left side's x (grid m)
		 * @param ymax its top side's y (grid m)
		 * @param sx the width of its pixels (grid m)
		 * @param sy their height (grid m)
		 * @param progress told how much has arrived; null for nothing
		 * @throws IOException when it can't be had
		 */
		private void piece(Part out, int pw, int ph, double xmin, double ymax, double sx, double sy, Progress progress) throws IOException
		{
			String u = pieceUrl(xmin, ymax - ph * sy, xmin + pw * sx, ymax, pw, ph);
			byte[] bytes;
			try
			{
				bytes = Math.max(pw, ph) > SMALLEST_PIECE ? Web.getOnceWaitBusy(u, progress == null ? null : progress::received)
					: Web.get(u, progress == null ? null : progress::received);
			}
			catch (IOException e)
			{
				if (!Web.tooSlow(e) || Math.max(pw, ph) <= SMALLEST_PIECE)
					throw e;
				int hw = (pw + 1) / 2, hh = (ph + 1) / 2;
				piece(out, hw, hh, xmin, ymax, sx, sy, progress);
				if (pw > hw)
					piece(out, pw - hw, hh, xmin + hw * sx, ymax, sx, sy, progress);
				if (ph > hh)
					piece(out, hw, ph - hh, xmin, ymax - hh * sy, sx, sy, progress);
				if (pw > hw && ph > hh)
					piece(out, pw - hw, ph - hh, xmin + hw * sx, ymax - hh * sy, sx, sy, progress);
				return;
			}
			BufferedImage part = ImageIO.read(new ByteArrayInputStream(bytes));
			if (part == null)
				throw new IOException(name + ": " + Web.text(bytes).replaceAll("\\s+", " ").trim());
			out.got(part, pw, ph, xmin, ymax);
		}
	}

	/**
	 * An OGC API - Maps collection's map (…/collections/{id}/map), in Web Mercator,
	 * in pieces of at most Export.PIECE pixels, as PNG (DGT's answers JPEG with an
	 * error)
	 */
	static class OgcMap extends Export
	{
		private final String	map;

		OgcMap(String name, String credit, double resolution, String map, java.util.function.BiPredicate<Double, Double> covers)
		{
			super(name, credit, resolution, map, covers);
			this.map = map;
		}

		@Override
		String pieceUrl(double xmin, double ymin, double xmax, double ymax, int pw, int ph)
		{
			String crs = "http%3A%2F%2Fwww.opengis.net%2Fdef%2Fcrs%2FEPSG%2F0%2F3857";
			return String.format(Locale.US, "%s?bbox=%.3f,%.3f,%.3f,%.3f&bbox-crs=%s&crs=%s&width=%d&height=%d&f=png", map, xmin, ymin, xmax, ymax,
				crs, crs, pw, ph);
		}
	}

	/** the smallest piece of an image server's export that's split when the server is too slow for it, pixels across */
	static final int	SMALLEST_PIECE	= 250;

	/** a pixel of an image's placeholder (Placeholder): no color */
	static final int	HOLE			= -2;

	/**
	 * Finds where an image server has sent its placeholder for having no image (a
	 * checker of black and white squares, as TxGIO's StratMap sends): the pixels
	 * that are black or white and gray, in an area where they're almost all there
	 * is, both are, and they alternate across rows and down columns (unlike a white
	 * roof beside its shadow); then from there the black and white pixels next to it,
	 * and the grays between them (a JPEG's squares' edges), up to EDGE pixels away.
	 */
	static final class Placeholder
	{
		/** the areas looked at: CELL pixels square, each with the CELLS by CELLS of them round it */
		private static final int	CELL	= 16, CELLS = 7;
		/** the most a black pixel's channels are, the least a white one's, and the most a gray's differ */
		private static final int	BLACK	= 45, WHITE = 210, GRAY_SPREAD = 36;
		/** how far the placeholder is followed from its areas, pixels */
		private static final int	EDGE	= 128;

		/** none made: it's found with find */
		private Placeholder()
		{
		}

		/**
		 * The placeholder in an image.
		 *
		 * @param image the image (as a server sent it)
		 * @return its placeholder's pixels, a row after another; null when it has none
		 */
		static boolean[] find(BufferedImage image)
		{
			int w = image.getWidth(), h = image.getHeight();
			int[] rgb = image.getRGB(0, 0, w, h, null, 0, w);
			// each pixel: 1 black, 2 white, 3 a gray, 0 another color
			byte[] kind = new byte[w * h];
			boolean any = false;
			for (int k = 0; k < rgb.length; k++)
			{
				int r = rgb[k] >> 16 & 255, g = rgb[k] >> 8 & 255, b = rgb[k] & 255;
				int most = Math.max(r, Math.max(g, b)), least = Math.min(r, Math.min(g, b));
				if (most - least > GRAY_SPREAD)
					continue;
				kind[k] = (byte) (most <= BLACK ? 1 : least >= WHITE ? 2 : 3);
				any |= kind[k] != 3;
			}
			if (!any)
				return null;
			// each cell's black and white pixels, and the rows and columns in it where black and
			// white change places twice (crossing a square)
			int across = (w + CELL - 1) / CELL, down = (h + CELL - 1) / CELL;
			int[] black = new int[across * down], white = new int[across * down], size = new int[across * down];
			int[] rowsChanging = new int[across * down], columnsChanging = new int[across * down], rows = new int[across * down],
				columns = new int[across * down];
			for (int y = 0; y < h; y++)
				for (int x = 0; x < w; x++)
				{
					int cell = y / CELL * across + x / CELL;
					size[cell]++;
					if (kind[y * w + x] == 1)
						black[cell]++;
					else if (kind[y * w + x] == 2)
						white[cell]++;
				}
			// changes along each row of a window of cells: counted for the window's middle cell's
			// rows (and below for columns), each over the window's width
			int half = CELLS / 2;
			for (int cy = 0; cy < down; cy++)
				for (int cx = 0; cx < across; cx++)
				{
					int cell = cy * across + cx;
					int x0 = Math.max(0, (cx - half) * CELL), x1 = Math.min(w, (cx + half + 1) * CELL);
					int y0 = Math.max(0, (cy - half) * CELL), y1 = Math.min(h, (cy + half + 1) * CELL);
					for (int y = cy * CELL; y < Math.min(h, cy * CELL + CELL); y++)
					{
						rows[cell]++;
						if (changes(kind, y * w + x0, 1, x1 - x0) >= 2)
							rowsChanging[cell]++;
					}
					for (int x = cx * CELL; x < Math.min(w, cx * CELL + CELL); x++)
					{
						columns[cell]++;
						if (changes(kind, y0 * w + x, w, y1 - y0) >= 2)
							columnsChanging[cell]++;
					}
				}
			// the cells whose windows are the placeholder
			boolean[] hole = new boolean[w * h];
			int[] queue = new int[w * h], distance = new int[w * h];
			java.util.Arrays.fill(distance, -1);
			int tail = 0;
			for (int cy = 0; cy < down; cy++)
				for (int cx = 0; cx < across; cx++)
				{
					long b = 0, wh = 0, n = 0, rc = 0, r = 0, cc = 0, c = 0;
					for (int j = Math.max(0, cy - half); j <= Math.min(down - 1, cy + half); j++)
						for (int i = Math.max(0, cx - half); i <= Math.min(across - 1, cx + half); i++)
						{
							int cell = j * across + i;
							b += black[cell];
							wh += white[cell];
							n += size[cell];
							rc += rowsChanging[cell];
							r += rows[cell];
							cc += columnsChanging[cell];
							c += columns[cell];
						}
					if (b + wh < 0.75 * n || b < 0.15 * n || wh < 0.15 * n || rc < 0.3 * r || cc < 0.3 * c)
						continue;
					for (int y = cy * CELL; y < Math.min(h, cy * CELL + CELL); y++)
						for (int x = cx * CELL; x < Math.min(w, cx * CELL + CELL); x++)
						{
							int k = y * w + x;
							hole[k] = true;
							distance[k] = 0;
							queue[tail++] = k;
						}
				}
			if (tail == 0)
				return null;
			// on from them: black and white pixels, and grays within two pixels of them
			boolean[] nearSquare = new boolean[w * h];
			for (int y = 0; y < h; y++)
				for (int x = 0; x < w; x++)
					if (kind[y * w + x] == 1 || kind[y * w + x] == 2)
						for (int j = Math.max(0, y - 2); j <= Math.min(h - 1, y + 2); j++)
							for (int i = Math.max(0, x - 2); i <= Math.min(w - 1, x + 2); i++)
								nearSquare[j * w + i] = true;
			for (int head = 0; head < tail; head++)
			{
				int k = queue[head], x = k % w, y = k / w;
				if (distance[k] >= EDGE)
					continue;
				for (int d = 0; d < 4; d++)
				{
					int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), ny = y + (d == 2 ? 1 : d == 3 ? -1 : 0);
					if (nx < 0 || ny < 0 || nx >= w || ny >= h)
						continue;
					int m = ny * w + nx;
					if (distance[m] >= 0 || !(kind[m] == 1 || kind[m] == 2 || kind[m] == 3 && nearSquare[m]))
						continue;
					distance[m] = distance[k] + 1;
					hole[m] = true;
					queue[tail++] = m;
				}
			}
			return hole;
		}

		/**
		 * The times black and white change places along a line of pixels (other pixels
		 * between them passed over).
		 *
		 * @param kind each pixel's kind (1 black, 2 white)
		 * @param from the line's first pixel
		 * @param step from a pixel to the next
		 * @param count the pixels in the line
		 * @return the changes
		 */
		private static int changes(byte[] kind, int from, int step, int count)
		{
			int last = 0, changes = 0;
			for (int k = 0, p = from; k < count; k++, p += step)
			{
				int now = kind[p];
				if (now != 1 && now != 2)
					continue;
				if (last != 0 && now != last)
					changes++;
				last = now;
			}
			return changes;
		}
	}

	/**
	 * Makes an image smaller: each of its pixels the mean of the larger image's that
	 * it covers, but for those that are holes, and a hole itself when half of it or
	 * more is.
	 *
	 * @param fine the larger image
	 * @param fineHoles its holes, a row after another; null for none
	 * @param coarse the smaller image, drawn into
	 * @return the smaller image's holes, a row after another; null for none
	 */
	static boolean[] shrink(BufferedImage fine, boolean[] fineHoles, BufferedImage coarse)
	{
		int fw = fine.getWidth(), fh = fine.getHeight(), w = coarse.getWidth(), h = coarse.getHeight();
		int[] rgb = fine.getRGB(0, 0, fw, fh, null, 0, fw);
		double kx = (double) fw / w, ky = (double) fh / h;
		boolean[] holes = new boolean[w * h];
		boolean any = false;
		for (int row = 0; row < h; row++)
		{
			double y0 = row * ky, y1 = y0 + ky;
			for (int col = 0; col < w; col++)
			{
				double x0 = col * kx, x1 = x0 + kx;
				double r = 0, g = 0, b = 0, weight = 0, hole = 0;
				for (int fy = (int) y0; fy < Math.min(fh, (int) Math.ceil(y1)); fy++)
				{
					double wy = Math.min(fy + 1, y1) - Math.max(fy, y0);
					for (int fx = (int) x0; fx < Math.min(fw, (int) Math.ceil(x1)); fx++)
					{
						double wxy = wy * (Math.min(fx + 1, x1) - Math.max(fx, x0));
						int k = fy * fw + fx;
						if (fineHoles != null && fineHoles[k])
						{
							hole += wxy;
							continue;
						}
						r += wxy * (rgb[k] >> 16 & 255);
						g += wxy * (rgb[k] >> 8 & 255);
						b += wxy * (rgb[k] & 255);
						weight += wxy;
					}
				}
				if (hole >= weight)
				{
					holes[row * w + col] = true;
					any = true;
				}
				else
					coarse.setRGB(col, row, (int) Math.round(r / weight) << 16 | (int) Math.round(g / weight) << 8 | (int) Math.round(b / weight));
			}
		}
		return any ? holes : null;
	}

	/**
	 * Whether a polygon and a box meet: a side of the polygon has a part in the box,
	 * or the box is inside the polygon.
	 *
	 * @param x the polygon's points' x, in order round it
	 * @param y their y
	 * @param xmin the box's least x
	 * @param ymin its least y
	 * @param xmax its most x
	 * @param ymax its most y
	 * @return whether they meet
	 */
	static boolean meets(double[] x, double[] y, double xmin, double ymin, double xmax, double ymax)
	{
		int n = x.length;
		for (int k = 0; k < n; k++)
			if (crosses(x[k], y[k], x[(k + 1) % n], y[(k + 1) % n], xmin, ymin, xmax, ymax))
				return true;
		return inside(x, y, (xmin + xmax) / 2, (ymin + ymax) / 2);
	}

	/**
	 * Whether a line has a part in a box: Liang and Barsky's clipping.
	 *
	 * @param x0 the line's start's x
	 * @param y0 its y
	 * @param x1 the line's end's x
	 * @param y1 its y
	 * @param xmin the box's least x
	 * @param ymin its least y
	 * @param xmax its most x
	 * @param ymax its most y
	 * @return whether some of the line is in the box (its sides included)
	 */
	private static boolean crosses(double x0, double y0, double x1, double y1, double xmin, double ymin, double xmax, double ymax)
	{
		double dx = x1 - x0, dy = y1 - y0, from = 0, to = 1;
		double[] p = { -dx, dx, -dy, dy }, q = { x0 - xmin, xmax - x0, y0 - ymin, ymax - y0 };
		for (int k = 0; k < 4; k++)
		{
			if (p[k] == 0)
			{
				// along the box's side: outside it, or not
				if (q[k] < 0)
					return false;
			}
			else
			{
				double t = q[k] / p[k];
				if (p[k] < 0)
					from = Math.max(from, t);
				else
					to = Math.min(to, t);
				if (from > to)
					return false;
			}
		}
		return true;
	}

	/**
	 * Whether a point is inside a polygon: the polygon's sides that a line east of it
	 * crosses are odd.
	 *
	 * @param x the polygon's points' x, in order round it
	 * @param y their y
	 * @param px the point's x
	 * @param py its y
	 * @return whether it's inside
	 */
	private static boolean inside(double[] x, double[] y, double px, double py)
	{
		boolean in = false;
		for (int k = 0, j = x.length - 1; k < x.length; j = k++)
			if ((y[k] > py) != (y[j] > py) && px < x[j] + (py - y[j]) * (x[k] - x[j]) / (y[k] - y[j]))
				in = !in;
		return in;
	}

	/** the addresses used (a test can point them elsewhere) */
	public static String	usgsNaip	= "https://imagery.nationalmap.gov/arcgis/rest/services/USGSNAIPPlus/ImageServer/exportImage";
	public static String	stratMapCentralTexas	= "https://imagery.geographic.texas.gov/server/rest/services/StratMap/StratMap21_NCCIR_CapArea_Brazos_Kerr/ImageServer/exportImage";
	public static String	pdokTiles	= "https://service.pdok.nl/hwh/luchtfotorgb/wmts/v1_0?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=Actueel_orthoHR"
		+ "&STYLE=&FORMAT=image/jpeg&tileMatrixSet=EPSG:3857&tileMatrix={z}&tileRow={y}&tileCol={x}";
	public static String	pnoaTiles	= "https://www.ign.es/wmts/pnoa-ma?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=OI.OrthoimageCoverage"
		+ "&STYLE=default&FORMAT=image/jpeg&TILEMATRIXSET=GoogleMapsCompatible&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}";
	public static String	eoxTiles	= "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless_3857/default/g/{z}/{y}/{x}.jpg";
	/** Wallonia's latest orthophoto (SPW's ORTHO_LAST map service: its export, as an image server's) */
	public static String	walloniaOrtho	= "https://geoservices.wallonie.be/arcgis/rest/services/IMAGERIE/ORTHO_LAST/MapServer/export";
	/** Flanders' most recent winter orthophoto mosaic (Digitaal Vlaanderen's WMTS, Web Mercator tiles) */
	public static String	flandersTiles	= "https://geo.api.vlaanderen.be/OMWRGBMRVL/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=omwrgbmrvl"
		+ "&STYLE=&FORMAT=image/png&TILEMATRIXSET=GoogleMapsVL&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}";
	/** IGN's orthophoto of France, BD ORTHO 20 cm (the Géoplateforme's WMTS, Web Mercator tiles to zoom 19, Licence Ouverte) */
	public static String	ignOrthoTiles	= "https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=ORTHOIMAGERY.ORTHOPHOTOS"
		+ "&STYLE=normal&FORMAT=image/jpeg&TILEMATRIXSET=PM&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}";
	/** GSI's seamless aerial photos of Japan (GSI Tiles, to zoom 18; the source must be cited) */
	public static String	gsiPhotoTiles	= "https://cyberjapandata.gsi.go.jp/xyz/seamlessphoto/{z}/{x}/{y}.jpg";
	/** the DGT's 25 cm orthophotos of mainland Portugal, 2025 (its OGC API's map of the collection) */
	public static String	dgtOrthoMap		= "https://ogcapi.dgterritorio.gov.pt/collections/ortos2025-rgb/map";
	/**
	 * Regione Lombardia's image services of AGEA's orthophotos (20 cm): 2024's and
	 * 2021's. AGEA owns them: they may be looked at (as a background to trace), and
	 * credited "Fonte/Proprietà: Agenzia per le erogazioni in agricoltura (AGEA)",
	 * but not passed on (a track's background picture made from them isn't for a
	 * game's data) or used commercially. Their grid is Gauss-Boaga's west zone (EPSG:3003)
	 */
	public static String	lombardyOrtho2024	= "https://www.cartografia.servizirl.it/arcgis5/rest/services/Ortofoto/Ortofoto_2024/ImageServer/exportImage";
	public static String	lombardyOrtho2021	= "https://www.cartografia.servizirl.it/arcgis5/rest/services/Ortofoto/Ortofoto_2021/ImageServer/exportImage";
	/** basemap.at's orthophoto of Austria (Web Mercator tiles, CC BY 4.0) */
	public static String	basemapAtTiles	= "https://maps.wien.gv.at/basemap/bmaporthofoto30cm/normal/google3857/{z}/{y}/{x}.jpeg";

	/** the sources, best first where they overlap */
	public static List<Source> sources()
	{
		List<Source> list = new ArrayList<Source>();
		// Travis County (Austin, COTA) in central Texas' 2021 StratMap flight, 6-inch there
		// (red, green, blue and infrared: the first three), before NAIP, which takes it in
		// Its 15 cm pixels are Web Mercator m (0.13 m on the ground at COTA). Asked for
		// coarser than twice them, it sends its placeholder for parts it has: at COTA a
		// strip at 0.35 Web Mercator m that came whole at 0.30
		list.add(new Export("TxGIO StratMap 2021, 15 cm (Travis County, Texas)",
			"StratMap 2021 / Texas Geographic Information Office (TxGIO), Capital Area Council of Governments and partners", 0.1524,
			stratMapCentralTexas, "&bandIds=0,1,2", (lat, lon) -> lat >= 30.005 && lat <= 30.645 && lon >= -98.195 && lon <= -97.35).fullTo(0.3048));
		list.add(new Export("USGS NAIP, about 1 m (United States)", "USDA NAIP / USGS The National Map: Orthoimagery (public domain)", 0.6, usgsNaip,
			(lat, lon) -> EdgeHeights.covers(lat, lon)));
		// Belgium's regions, before the Netherlands (whose rough box takes in Flanders)
		list.add(new Tiles("Digitaal Vlaanderen orthophoto, 25 cm (Flanders)", "Orthofotomozaiek, meest recent / Digitaal Vlaanderen", 0.25,
			flandersTiles, 19, (lat, lon) -> inFlanders(lat, lon)));
		list.add(new Export("SPW orthophoto, 25 cm (Wallonia)", "Orthophotos / Service public de Wallonie (SPW)", 0.25, walloniaOrtho,
			(lat, lon) -> ElevationSource.BELGIUM.covers(lat, lon) && !inFlanders(lat, lon)));
		list.add(new Tiles("PDOK aerial photo, 8 cm (the Netherlands)", "Luchtfoto Beeldmateriaal / PDOK (CC BY 4.0)", 0.08, pdokTiles, 20,
			(lat, lon) -> lat >= 50.74 && lat <= 53.56 && lon >= 3.35 && lon <= 7.23));
		list.add(new Tiles("IGN PNOA aerial photo, 25 cm (Spain)", "PNOA CC BY 4.0 scne.es", 0.25, pnoaTiles, 19,
			(lat, lon) -> ElevationSource.SPAIN.covers(lat, lon)));
		list.add(new Tiles("IGN BD ORTHO, 20 cm (France)", "BD ORTHO / IGN (Licence Ouverte Etalab 2.0)", 0.2, ignOrthoTiles, 19,
			(lat, lon) -> ElevationSource.IGN.covers(lat, lon) || inMonaco(lat, lon)));
		list.add(new OgcMap("DGT orthophoto 2025, 25 cm (Portugal)", "Ortofotos 25 cm 2025 / Direção-Geral do Território (DGT)", 0.25, dgtOrthoMap,
			(lat, lon) -> ElevationSource.PORTUGAL.covers(lat, lon)));
		list.add(new Tiles("GSI seamless aerial photo, about 0.5 m (Japan)", "Source: GSI Tiles, seamless aerial photos (Geospatial Information Authority of Japan)",
			0.5, gsiPhotoTiles, 18, (lat, lon) -> ElevationSource.JAPAN.covers(lat, lon)));
		list.add(new Tiles("basemap.at orthophoto, 30 cm (Austria)", "Datenquelle: basemap.at (CC BY 4.0)", 0.3, basemapAtTiles, 19,
			(lat, lon) -> ElevationSource.BEV.covers(lat, lon)));
		// Lombardy (Monza, Cremona, Franciacorta): the newest flight first, 2021's if it can't be had.
		// Asked for in their own grid (Gauss-Boaga, Monte Mario): moved into Web Mercator,
		// the server leaves out the shift between the datums, putting them about 80 m off
		// (75 m south, 27 m east at Monza)
		list.add(new Export("Regione Lombardia orthophoto AGEA 2024, 20 cm (Lombardy; not to pass on)",
			"Fonte/Propriet\u00e0: Agenzia per le erogazioni in agricoltura (AGEA) - Regione Lombardia", 0.2, lombardyOrtho2024, "",
			(lat, lon) -> ElevationSource.inLombardy(lat, lon), GaussBoaga::fromLatLon, 3003));
		list.add(new Export("Regione Lombardia orthophoto AGEA 2021, 20 cm (Lombardy; not to pass on)",
			"Fonte/Propriet\u00e0: Agenzia per le erogazioni in agricoltura (AGEA) - Regione Lombardia", 0.2, lombardyOrtho2021, "",
			(lat, lon) -> ElevationSource.inLombardy(lat, lon), GaussBoaga::fromLatLon, 3003));
		list.add(new Tiles("Sentinel-2 cloudless 2016, 10 m (world)",
			"Sentinel-2 cloudless - https://s2maps.eu by EOX IT Services GmbH (Contains modified Copernicus Sentinel data 2016)", 10, eoxTiles, 15,
			(lat, lon) -> Math.abs(lat) <= 85));
		return Collections.unmodifiableList(list);
	}

	/**
	 * @return whether a place is in Flanders (with Brussels), roughly: in Belgium,
	 *         in Flanders' mosaic's extent and north of about the language border
	 *         (50.76 N); the rest of Belgium is Wallonia's
	 */
	static boolean inFlanders(double lat, double lon)
	{
		return ElevationSource.BELGIUM.covers(lat, lon) && lat >= 50.76 && lat <= 51.52 && lon >= 2.53 && lon <= 5.92;
	}

	/** @return whether a place is in Monaco (IGN's orthophoto takes it in) */
	static boolean inMonaco(double lat, double lon)
	{
		return lat >= 43.72 && lat <= 43.755 && lon >= 7.405 && lon <= 7.44;
	}

	/** @return the finest source there */
	public static Source best(double lat, double lon)
	{
		for (Source s : sources())
			if (s.covers(lat, lon))
				return s;
		return sources().get(sources().size() - 1);
	}

	/**
	 * Where the editor's frame is on the earth: its 0, 0 at latitude, longitude
	 * (degrees) and its x axis bearing heading (degrees clockwise from north), y to
	 * its left.
	 */
	public static final class Frame
	{
		final double	lat0, lon0, kx, ky, sinH, cosH;

		public Frame(double lat0, double lon0, double heading)
		{
			this.lat0 = lat0;
			this.lon0 = lon0;
			ky = RacewayFit.EARTH_RADIUS * Math.PI / 180;
			kx = ky * Math.cos(Math.toRadians(lat0));
			sinH = Math.sin(Math.toRadians(heading));
			cosH = Math.cos(Math.toRadians(heading));
		}

		/** @return latitude and longitude of editor x, y (m) */
		public double[] latLon(double x, double y)
		{
			double east = x * sinH - y * cosH, north = x * cosH + y * sinH;
			return new double[] { lat0 + north / ky, lon0 + east / kx };
		}

		/** @return editor x, y (m) of a latitude and longitude: latLon turned back */
		public double[] xy(double lat, double lon)
		{
			double north = (lat - lat0) * ky, east = (lon - lon0) * kx;
			return new double[] { east * sinH + north * cosH, -east * cosH + north * sinH };
		}
	}

	/**
	 * Fills in a turned image's holes (where its source had only its placeholder for
	 * having no image) from the sources after it, the next best, in turn: those that
	 * cover the holes' middle, until there are none.
	 *
	 * @param warp the turned image
	 * @param source its source
	 * @param sources the sources, best first where they overlap (sources())
	 * @param resolution about how large its pixels are, m: a source's are asked for
	 *            no finer than its own
	 * @param asking told of each source as it's asked
	 * @param progress told how far each download is; null for none
	 * @return the sources that filled some of the holes, in turn
	 * @throws IOException when a source's image can't be had
	 */
	public static List<Source> fillHoles(Warp warp, Source source, List<Source> sources, double resolution,
		java.util.function.Consumer<Source> asking, Progress progress) throws IOException
	{
		List<Source> filled = new ArrayList<Source>();
		for (int k = sources.indexOf(source) + 1; k < sources.size() && warp.holes() > 0; k++)
		{
			Source next = sources.get(k);
			List<double[]> outline = warp.holesOutline();
			double lat = 0, lon = 0;
			for (double[] point : outline)
			{
				lat += point[0] / outline.size();
				lon += point[1] / outline.size();
			}
			if (!next.covers(lat, lon))
				continue;
			int before = warp.holes();
			if (asking != null)
				asking.accept(next);
			next.fetch(outline, Math.max(resolution, next.resolution), warp.filler(), progress);
			if (warp.holes() < before)
				filled.add(next);
		}
		return filled;
	}

	/**
	 * @return the picture turned to the editor's frame: left, top (editor m) and
	 *         resolution (m a pixel), width by height pixels, with credit in its
	 *         corner; places the picture doesn't cover are gray
	 */
	public static BufferedImage warp(Picture picture, Frame frame, double left, double top, double resolution, int width, int height, String credit)
	{
		Warp warp = new Warp(frame, left, top, resolution, width, height);
		warp.piece(picture);
		return warp.image(credit);
	}

	/**
	 * An image of a rectangle in the editor's frame, its top left at left, top
	 * (editor m), resolution m a pixel, width by height pixels: filled in from
	 * pictures of the earth as they come in, each where it covers; gray where none
	 * does. Where a picture has only a server's placeholder (its holes) and none
	 * other has given a color, the image has a hole, which other pictures can fill
	 * (filler).
	 */
	public static final class Warp implements Pieces
	{
		/** the color where no picture covers */
		private static final int	GRAY		= 0x555555;
		/** the image is gone through in blocks this many pixels square: a picture skips those it can't cover */
		private static final int	BLOCK		= 64;
		/** the points along each side of the rectangle in its outline */
		private static final int	SIDE_POINTS	= 16;

		/** the editor's frame */
		private final Frame			frame;
		/** the rectangle's left side's x and top side's y, editor m, and the size of its pixels, m */
		private final double		left, top, resolution;
		/** its pixels across and down */
		private final int			width, height;
		/** its image, as filled in so far */
		private final BufferedImage	image;
		/** the grid the blocks' boxes are in: the last picture's */
		private Projection			boxesIn;
		/** each block's box in that grid: x, y least, x, y most */
		private double[][]			boxes;
		/** the pixels a picture has given a color, a row after another */
		private final java.util.BitSet	colored		= new java.util.BitSet();
		/** the pixels only a picture's holes have covered, a row after another */
		private final java.util.BitSet	holes		= new java.util.BitSet();

		/**
		 * A rectangle's image, all gray to start with.
		 *
		 * @param frame the editor's frame
		 * @param left the rectangle's left side's x, editor m
		 * @param top its top side's y, editor m
		 * @param resolution the size of its pixels, m
		 * @param width its pixels across
		 * @param height its pixels down
		 */
		public Warp(Frame frame, double left, double top, double resolution, int width, int height)
		{
			this.frame = frame;
			this.left = left;
			this.top = top;
			this.resolution = resolution;
			this.width = width;
			this.height = height;
			image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
			Graphics2D g = image.createGraphics();
			g.setColor(new Color(GRAY));
			g.fillRect(0, 0, width, height);
			g.dispose();
		}

		/**
		 * The rectangle's outline, for asking for its image: SIDE_POINTS points along
		 * each side.
		 *
		 * @return its points' latitude and longitude (degrees), in order round it
		 */
		public List<double[]> outline()
		{
			double right = left + width * resolution, bottom = top - height * resolution;
			double[][] corners = { { left, top }, { right, top }, { right, bottom }, { left, bottom } };
			List<double[]> points = new ArrayList<double[]>();
			for (int k = 0; k < 4; k++)
			{
				double[] from = corners[k], to = corners[(k + 1) % 4];
				for (int s = 0; s < SIDE_POINTS; s++)
				{
					double t = (double) s / SIDE_POINTS;
					points.add(frame.latLon(from[0] + t * (to[0] - from[0]), from[1] + t * (to[1] - from[1])));
				}
			}
			return points;
		}

		/**
		 * Fills in the pixels a picture covers: those whose centers are on it (inside
		 * its border, when it has one), but for its holes.
		 *
		 * @param picture the picture
		 */
		@Override
		public void piece(Picture picture)
		{
			draw(picture, false);
		}

		/**
		 * What fills in the image's holes, and only them, from other pictures (another
		 * source's).
		 *
		 * @return it
		 */
		public Pieces filler()
		{
			return picture -> draw(picture, true);
		}

		/**
		 * How many of the image's pixels are holes: covered only by pictures' holes.
		 *
		 * @return the count
		 */
		public int holes()
		{
			return holes.cardinality();
		}

		/**
		 * The outline of the box round the image's holes, for asking another source for
		 * them: two pixels round them more, SIDE_POINTS points along each side.
		 *
		 * @return its points' latitude and longitude (degrees), in order round it; empty
		 *         when there are no holes
		 */
		public List<double[]> holesOutline()
		{
			List<double[]> points = new ArrayList<double[]>();
			if (holes.isEmpty())
				return points;
			int col0 = width, col1 = -1, row0 = holes.nextSetBit(0) / width, row1 = holes.previousSetBit(width * height - 1) / width;
			for (int k = holes.nextSetBit(0); k >= 0; k = holes.nextSetBit(k + 1))
			{
				col0 = Math.min(col0, k % width);
				col1 = Math.max(col1, k % width);
			}
			double x0 = left + Math.max(0, col0 - 2) * resolution, x1 = left + Math.min(width, col1 + 3) * resolution;
			double y0 = top - Math.max(0, row0 - 2) * resolution, y1 = top - Math.min(height, row1 + 3) * resolution;
			double[][] corners = { { x0, y0 }, { x1, y0 }, { x1, y1 }, { x0, y1 } };
			for (int k = 0; k < 4; k++)
			{
				double[] from = corners[k], to = corners[(k + 1) % 4];
				for (int s = 0; s < SIDE_POINTS; s++)
				{
					double t = (double) s / SIDE_POINTS;
					points.add(frame.latLon(from[0] + t * (to[0] - from[0]), from[1] + t * (to[1] - from[1])));
				}
			}
			return points;
		}

		/**
		 * Fills in pixels from a picture.
		 *
		 * @param picture the picture
		 * @param onlyHoles whether only the image's holes are filled in
		 */
		private void draw(Picture picture, boolean onlyHoles)
		{
			// the picture's box in its grid: round its pixels' outer corners, and a pixel more
			int w = picture.image.getWidth(), h = picture.image.getHeight();
			double xmin = Double.MAX_VALUE, ymin = Double.MAX_VALUE, xmax = -Double.MAX_VALUE, ymax = -Double.MAX_VALUE;
			for (double[] corner : new double[][] { { -0.5, -0.5 }, { w - 0.5, -0.5 }, { -0.5, h - 0.5 }, { w - 0.5, h - 0.5 } })
			{
				double x = picture.a * corner[0] + picture.b * corner[1] + picture.c, y = picture.d * corner[0] + picture.e * corner[1] + picture.f;
				xmin = Math.min(xmin, x);
				ymin = Math.min(ymin, y);
				xmax = Math.max(xmax, x);
				ymax = Math.max(ymax, y);
			}
			double pixel = Math.hypot(picture.a, picture.d) + Math.hypot(picture.b, picture.e);
			xmin -= pixel;
			ymin -= pixel;
			xmax += pixel;
			ymax += pixel;
			double[][] in = boxes(picture.projection);
			int across = (width + BLOCK - 1) / BLOCK;
			for (int k = 0; k < in.length; k++)
			{
				double[] box = in[k];
				if (box[2] < xmin || box[0] > xmax || box[3] < ymin || box[1] > ymax)
					continue;
				int col0 = (k % across) * BLOCK, row0 = (k / across) * BLOCK;
				for (int row = row0; row < Math.min(height, row0 + BLOCK); row++)
				{
					double y = top - (row + 0.5) * resolution;
					for (int col = col0; col < Math.min(width, col0 + BLOCK); col++)
					{
						int at = row * width + col;
						if (onlyHoles && !holes.get(at))
							continue;
						double[] ll = frame.latLon(left + (col + 0.5) * resolution, y);
						int c = picture.colorAt(ll[0], ll[1]);
						if (c >= 0)
						{
							image.setRGB(col, row, c);
							colored.set(at);
							holes.clear(at);
						}
						else if (c == HOLE && !colored.get(at))
							holes.set(at);
					}
				}
			}
		}

		/**
		 * Each block's box in a grid: round its corner pixels' centers, and a
		 * hundredth of its size more (a grid isn't quite straight in the editor's
		 * frame); made again for a grid other than the last one.
		 *
		 * @param grid the grid
		 * @return the boxes, a row of blocks after another: x, y least, x, y most
		 */
		private double[][] boxes(Projection grid)
		{
			if (grid == boxesIn)
				return boxes;
			int across = (width + BLOCK - 1) / BLOCK, down = (height + BLOCK - 1) / BLOCK;
			double[][] made = new double[across * down][];
			for (int j = 0; j < down; j++)
				for (int i = 0; i < across; i++)
				{
					int col0 = i * BLOCK, col1 = Math.min(width, col0 + BLOCK) - 1, row0 = j * BLOCK, row1 = Math.min(height, row0 + BLOCK) - 1;
					double xmin = Double.MAX_VALUE, ymin = Double.MAX_VALUE, xmax = -Double.MAX_VALUE, ymax = -Double.MAX_VALUE;
					for (int[] corner : new int[][] { { col0, row0 }, { col1, row0 }, { col0, row1 }, { col1, row1 } })
					{
						double[] ll = frame.latLon(left + (corner[0] + 0.5) * resolution, top - (corner[1] + 0.5) * resolution);
						double[] p = grid.project(ll[0], ll[1]);
						xmin = Math.min(xmin, p[0]);
						ymin = Math.min(ymin, p[1]);
						xmax = Math.max(xmax, p[0]);
						ymax = Math.max(ymax, p[1]);
					}
					double more = 0.01 * Math.max(xmax - xmin, ymax - ymin);
					made[j * across + i] = new double[] { xmin - more, ymin - more, xmax + more, ymax + more };
				}
			boxes = made;
			boxesIn = grid;
			return made;
		}

		/**
		 * The image as it is, with the source's credit written in it.
		 *
		 * @param credit written in its bottom right corner; null or empty for none
		 * @return the image
		 */
		public BufferedImage image(String credit)
		{
			if (credit != null && !credit.isEmpty())
			{
				Graphics2D g = image.createGraphics();
				g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
				g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, Math.max(11, Math.min(18, width / 90))));
				FontMetrics fm = g.getFontMetrics();
				int tw = fm.stringWidth(credit) + 10, th = fm.getHeight() + 4;
				g.setColor(new Color(0, 0, 0, 150));
				g.fillRect(width - tw, height - th, tw, th);
				g.setColor(Color.WHITE);
				g.drawString(credit, width - tw + 5, height - 4 - fm.getDescent());
				g.dispose();
			}
			return image;
		}
	}

	public static void writeJpeg(BufferedImage image, File file) throws IOException
	{
		ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
		ImageWriteParam param = writer.getDefaultWriteParam();
		param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
		param.setCompressionQuality(0.9f);
		ImageOutputStream out = ImageIO.createImageOutputStream(file);
		try
		{
			writer.setOutput(out);
			writer.write(null, new IIOImage(image, null, null), param);
		}
		finally
		{
			out.close();
			writer.dispose();
		}
	}

	/**
	 * @return a world file's six numbers (x pixel size, y rotation, x rotation, y
	 *         pixel size, x and y of the top left pixel's center)
	 */
	public static double[] readWorldFile(File file) throws IOException
	{
		List<String> lines = new ArrayList<String>();
		for (String line : java.nio.file.Files.readAllLines(file.toPath(), java.nio.charset.StandardCharsets.ISO_8859_1))
			if (!line.trim().isEmpty())
				lines.add(line.trim());
		if (lines.size() < 6)
			throw new IOException(file.getName() + " has " + lines.size() + " numbers, 6 expected");
		double[] v = new double[6];
		try
		{
			for (int i = 0; i < 6; i++)
				v[i] = Double.parseDouble(lines.get(i).replace(',', '.'));
		}
		catch (NumberFormatException e)
		{
			throw new IOException(file.getName() + " isn't a world file");
		}
		return v;
	}

	/** @return the world file next to an image (name.pgw, name.jgw, name.pngw, name.wld...), or null */
	public static File worldFileFor(File image)
	{
		String name = image.getName();
		int dot = name.lastIndexOf('.');
		String base = dot < 0 ? name : name.substring(0, dot), ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
		List<String> candidates = new ArrayList<String>();
		if (ext.length() >= 2)
			candidates.add(base + "." + ext.charAt(0) + ext.charAt(ext.length() - 1) + "w");
		candidates.add(base + "." + ext + "w");
		candidates.add(base + ".wld");
		candidates.add(name + ".wld");
		for (String c : candidates)
			for (String variant : new String[] { c, c.toUpperCase(Locale.ROOT) })
			{
				File f = new File(image.getParentFile(), variant);
				if (f.isFile())
					return f;
			}
		return null;
	}

	/**
	 * @return the projection a .prj next to the image names (Web Mercator, UTM, RD
	 *         New or latitude and longitude), or null when there's none or it isn't one of these
	 */
	public static Projection projectionFor(File image, StringBuilder description)
	{
		String name = image.getName();
		int dot = name.lastIndexOf('.');
		File prj = new File(image.getParentFile(), (dot < 0 ? name : name.substring(0, dot)) + ".prj");
		if (!prj.isFile())
			return null;
		String text;
		try
		{
			text = new String(java.nio.file.Files.readAllBytes(prj.toPath()), java.nio.charset.StandardCharsets.ISO_8859_1);
		}
		catch (IOException e)
		{
			return null;
		}
		String t = text.toLowerCase(Locale.ROOT);
		java.util.regex.Matcher utm = java.util.regex.Pattern.compile("utm[_ ]zone[_ ]?(\\d{1,2})\\s*([ns])?").matcher(t);
		if (utm.find())
		{
			int zone = Integer.parseInt(utm.group(1));
			boolean south = "s".equals(utm.group(2)) || t.contains("southern");
			description.append("UTM zone ").append(zone).append(south ? " south" : " north");
			return utm(zone, south);
		}
		if (t.contains("pseudo-mercator") || t.contains("pseudo_mercator") || t.contains("web_mercator") || t.contains("mercator_auxiliary_sphere")
			|| t.contains("3857"))
		{
			description.append("Web Mercator");
			return WEB_MERCATOR;
		}
		if (t.contains("amersfoort") || t.contains("rd_new") || t.contains("rd new") || t.contains("28992"))
		{
			description.append("RD New");
			return RD_NEW;
		}
		if (t.startsWith("geogcs") || t.contains("\"wgs 84\"") && !t.contains("projcs"))
		{
			description.append("latitude and longitude");
			return LAT_LON;
		}
		return null;
	}
}
