package utils.geo;

import java.awt.image.BufferedImage;
import java.awt.image.WritableRaster;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;


import utils.circuit.GameTrack;

/**
 * An elevation map for trackgen made from the ground's real heights: the
 * picture trackgen reads as Terrain Generation's "elevation map" for the heights
 * of the terrain it adds (its outer edge and the points inside it), between its
 * "minimum altitude" (black) and "maximum altitude" (white).
 *
 * As trackgen's LoadElevation reads it, the picture covers the game's bounds and
 * the border margin around them: its left edge is the lowest x, its top edge the
 * highest y; a pixel's gray (no gamma) is its height in a straight line from the
 * minimum to the maximum altitude, and trackgen takes the pixel a point falls in
 * (columns and rows spread over the width less one: see sampleX).
 *
 * The map is 16 bit gray: steps of a 65535th of the altitudes' range, as CSR's
 * trackgen reads it (elevation.cpp's ReadGray16, see heightOf16). CSR's trackgen
 * blends a 16 bit map's four pixels around a point (GetElevation), each pixel the
 * ground at the point sampleX and sampleY give it, instead of taking the one it falls in. An older
 * trackgen reads a picture with its PNG loader (GfTexReadImageFromPNG), which
 * keeps only the top 8 bits, so it reads the same map in steps of a 255th (see heightOf).
 *
 * TORCS's trackgen can't read gray at all: its loader (GfImgReadPng) needs 4 bytes
 * a pixel once a picture is converted, and only fills 8 bit RGB out to that, so it
 * turns a gray map down ("bad byte count") and the terrain gets no heights. For a
 * TORCS track the map is written as 8 bit RGB (see forGame), as TORCS's own maps are.
 *
 * The ground's heights come from an elevation source: the whole area at once (a
 * GeoTIFF, from a source that sends one), each pixel blended from it, or else
 * sampled on a grid and spread over the pixels. They are moved to the track's heights: by the typical
 * difference between the track's road and the ground under it (the median, so a
 * bridge or a cutting doesn't count), as the barrier import does, and down by the
 * game's origin's height, as the game moves the track.
 */
public final class ElevationMap
{
	/** the most points asked of the elevation source, for a map in a sensible time */
	public static final int		MAX_SAMPLES		= 8000;
	/**
	 * the pixel size aimed for, m, from a source that sends heights as points, or
	 * one coarser than this: finer than the terrain trackgen makes (see pixelSize)
	 */
	public static final double	PIXEL			= 2;
	/** the most pixels across or down (trackgen reads a map of any size: this keeps the download and the memory sensible) */
	public static final int		MAX_PIXELS		= 4096;
	/** the most pixels across or down whose survey is looked up, for the report */
	private static final int	SURVEYED		= 200;
	/** how many points around the lap the ground is compared with the road at */
	public static final int		ROAD_POINTS		= 60;

	/** Where the map is: the rectangle in the editor's frame, and the game's origin's height. */
	public static final class Area
	{
		/** the rectangle, editor m: the game's bounds and the margin around them */
		public final double	left, bottom, right, top;
		/** the game's origin's height, m: the game's heights are the editor's less it */
		public final double	originZ;

		public Area(double left, double bottom, double right, double top, double originZ)
		{
			this.left = left;
			this.bottom = bottom;
			this.right = right;
			this.top = top;
			this.originZ = originZ;
		}

		public double width()
		{
			return right - left;
		}

		public double height()
		{
			return top - bottom;
		}
	}

	/** The road's middle at some points around the lap, editor m, with the road's heights there. */
	public static final class Road
	{
		public final double[]	x, y, z;

		public Road(double[] x, double[] y, double[] z)
		{
			this.x = x;
			this.y = y;
			this.z = z;
		}
	}

	/** What was made. */
	public static final class Result
	{
		/** the picture: 16 bit gray, its top row the highest y */
		public BufferedImage	image;
		/** its black's and white's heights, game m: Terrain Generation's minimum and maximum altitude */
		public double			minimum, maximum;
		/** how far the ground's heights were moved to the track's, m, and from how many road points */
		public double			offset;
		public int				roadPoints;
		/** the grid's spacing, m, its points, and how many had no height (filled from their neighbors) */
		public double			spacing;
		public int				samples, missing;
		/** the surveys the ground's heights are from and when they were (ElevationSource.surveyed), with how many of those looked at are from each, the most first */
		public java.util.Map<String, Integer>	surveys	= new java.util.LinkedHashMap<String, Integer>();
		/** how many buildings have flat ground under them */
		public int				pads;
		/** the map's pixel size, m (the larger of across and down) */
		public double			pixel;
		/** whether the source sent the area whole (a GeoTIFF), its pixels then the samples */
		public boolean			fromArea;
		/** what failed and was done without, a sentence each (ElevationSource.noting) */
		public final List<String>	problems	= new ArrayList<String>();
		/** why the source couldn't send the area whole when it can, and points were asked for instead; null otherwise */
		public String			fallback;
	}

	private ElevationMap()
	{
	}

	/** @return the map's area for the track: the game's bounds and the border margin around them */
	public static Area area(GameTrack track, double margin)
	{
		float[] b = track.gameBounds();
		return new Area(b[0] - margin, b[1] - margin, b[3] + margin, b[4] + margin, b[2]);
	}

	/**
	 * @return the road's middle at ROAD_POINTS of the track's steps, evenly around
	 *         the lap, at the step's start, as the game builds it
	 */
	public static Road road(GameTrack track)
	{
		int n = Math.min(ROAD_POINTS, track.segs.size());
		double[] x = new double[n], y = new double[n], z = new double[n];
		for (int i = 0; i < n; i++)
		{
			GameTrack.Seg m = track.segs.get((int) ((long) i * track.segs.size() / n));
			float[] l = m.vertex[GameTrack.TR_SL], r = m.vertex[GameTrack.TR_SR];
			x[i] = (l[0] + r[0]) / 2.0;
			y[i] = (l[1] + r[1]) / 2.0;
			z[i] = (l[2] + r[2]) / 2.0;
		}
		return new Road(x, y, z);
	}

	/** @return the grid's spacing, m: the source's resolution, or more so the grid has at most MAX_SAMPLES points */
	public static double spacing(Area area, ElevationSource source)
	{
		double s = Math.max(source == null ? 1 : source.resolution, Math.sqrt(area.width() * area.height() / MAX_SAMPLES));
		// the grid's points along each side are this far apart or closer
		while ((gridCount(area.width(), s) * (long) gridCount(area.height(), s)) > MAX_SAMPLES)
			s *= 1.05;
		return s;
	}

	/** @return how many grid points along a length at most spacing apart: both ends included */
	static int gridCount(double length, double spacing)
	{
		return Math.max(2, (int) Math.ceil(length / spacing) + 1);
	}

	/**
	 * @return the map's pixel size, m: from a source that sends the area whole (a
	 *         GeoTIFF) and is finer than PIXEL, its own resolution when the map fits
	 *         in MAX_PIXELS that way, else as fine as fits (PIXEL at the most); else
	 *         PIXEL. Past MAX_PIXELS at PIXEL, pixelCount makes the pixels coarser
	 */
	public static double pixelSize(Area area, ElevationSource source)
	{
		if (source == null || !source.sendsAreas() || !(source.resolution < PIXEL))
			return PIXEL;
		// pixelCount's pixels across a length L are ceil(L / size) + 1
		double fits = Math.max(area.width(), area.height()) / (MAX_PIXELS - 1);
		return Math.min(PIXEL, Math.max(source.resolution, fits));
	}

	/** @return how many pixels across a length: pixel m each, at least 2 and at most MAX_PIXELS */
	static int pixelCount(double length, double pixel)
	{
		return Math.max(2, Math.min(MAX_PIXELS, (int) Math.ceil(length / pixel - 1e-9) + 1));
	}

	/**
	 * @return the x of a column's pixel as trackgen reads it: it takes the column a
	 *         point falls in, the length spread over the columns less one, so the
	 *         column covers from its index to the next one, and the last column
	 *         only the right edge; the middle of that, the last column at the edge
	 */
	static double sampleX(Area area, int column, int columns)
	{
		double k = area.width() / (columns - 1);
		return area.left + Math.min(column + 0.5, columns - 1) * k;
	}

	/** @return the y of a pixel's row (0 at the top) as trackgen reads it: the top row is the highest y (see sampleX) */
	static double sampleY(Area area, int row, int rows)
	{
		int fromBottom = rows - 1 - row;
		double k = area.height() / (rows - 1);
		return area.bottom + Math.min(fromBottom + 0.5, rows - 1) * k;
	}

	/**
	 * Makes the map: asks the source for the ground's heights on the grid and at
	 * the road's points, moves them to the track's and spreads them over the
	 * picture's pixels.
	 *
	 * @param frame where the editor's frame is on the earth (the Georeference)
	 * @param progress told how many points are in, and asked whether to go on; may be null
	 * @throws IOException when the source can't be reached, has no heights there, or progress stops it
	 */
	public static Result make(Area area, Road road, Imagery.Frame frame, ElevationSource source, EdgeHeights.Progress progress)
		throws IOException
	{
		return make(area, road, frame, source, progress, null);
	}

	/**
	 * Makes the map as make above, with flat ground under buildings, sloped around
	 * them (see BuildingPads.flatten): each pad's base and gameBase are set.
	 *
	 * @param pads the buildings' footprints, or null for none
	 */
	public static Result make(Area area, Road road, Imagery.Frame frame, ElevationSource source, EdgeHeights.Progress progress,
		List<BuildingPads.Pad> pads) throws IOException
	{
		Result result = new Result();
		double pixel = pixelSize(area, source);
		int roadCount = road == null ? 0 : road.x.length;
		double[] roadGround = new double[roadCount];

		// the whole area at once, from a source that sends it (a GeoTIFF), else points on a grid
		ElevationSource.Area whole = null;
		try
		{
			double[] b = latLonBounds(area, frame, 2 * PIXEL);
			// at the map's pixel size: the source's own resolution when the map fits in
			// MAX_PIXELS at it, the same pixels the track's and the barriers' heights are
			// read from (see ElevationSource.USGS); coarser only for a large track
			final double finest = Math.min(pixel, PIXEL);
			whole = ElevationSource.noting(result.problems, () -> source.area(b[0], b[1], b[2], b[3], finest, progress));
		}
		catch (IOException e)
		{
			// a service that's too busy for the area is too busy for its heights a point at a time: many more requests
			if (Web.isCancelled(e) || Web.tooMany(e))
				throw e;
			result.fallback = e.getMessage() == null ? e.toString() : e.getMessage();
		}
		// heights asked for as points are spread over PIXEL m pixels: finer ones would add nothing
		if (whole == null)
			pixel = PIXEL;
		int columns = pixelCount(area.width(), pixel), rows = pixelCount(area.height(), pixel);
		// the ground's heights at the pixels (rows from the top), as the source has them
		double[] ground = new double[columns * rows];
		result.pixel = Math.max(area.width() / (columns - 1), area.height() / (rows - 1));
		if (whole != null)
		{
			result.fromArea = true;
			result.spacing = result.pixel;
			result.samples = ground.length;
			for (int row = 0; row < rows; row++)
			{
				double y = sampleY(area, row, rows);
				for (int col = 0; col < columns; col++)
				{
					double[] ll = frame.latLon(sampleX(area, col, columns), y);
					ground[row * columns + col] = whole.at(ll[0], ll[1]);
				}
			}
			for (int i = 0; i < roadCount; i++)
			{
				double[] ll = frame.latLon(road.x[i], road.y[i]);
				roadGround[i] = whole.at(ll[0], ll[1]);
			}
			// the surveys they're from, at up to SURVEYED pixels across and down
			List<String> surveys = new ArrayList<String>();
			int step = Math.max(1, (Math.max(columns, rows) + SURVEYED - 1) / SURVEYED);
			for (int row = step / 2; row < rows; row += step)
				for (int col = step / 2; col < columns; col += step)
					if (!Double.isNaN(ground[row * columns + col]))
					{
						double[] ll = frame.latLon(sampleX(area, col, columns), sampleY(area, row, rows));
						String survey = whole.survey(ll[0], ll[1]);
						surveys.add(survey != null ? survey : source.survey());
					}
			result.surveys = ElevationSource.mostFirst(surveys);
			result.missing = fill(ground, columns, rows);
		}
		else
		{
			double spacing = spacing(area, source);
			int nx = gridCount(area.width(), spacing), ny = gridCount(area.height(), spacing);
			double sx = area.width() / (nx - 1), sy = area.height() / (ny - 1);
			result.spacing = Math.max(sx, sy);
			result.samples = nx * ny;

			// the grid's points, row by row from the bottom, then the road's
			double[] lat = new double[nx * ny + roadCount], lon = new double[lat.length];
			for (int j = 0; j < ny; j++)
				for (int i = 0; i < nx; i++)
				{
					double[] ll = frame.latLon(area.left + i * sx, area.bottom + j * sy);
					lat[j * nx + i] = ll[0];
					lon[j * nx + i] = ll[1];
				}
			for (int i = 0; i < roadCount; i++)
			{
				double[] ll = frame.latLon(road.x[i], road.y[i]);
				lat[nx * ny + i] = ll[0];
				lon[nx * ny + i] = ll[1];
			}
			ElevationSource.Sampled got = ElevationSource.noting(result.problems, () -> source.sample(lat, lon, progress));
			double[] z = got.heights;
			result.surveys = ElevationSource.mostFirst(java.util.Arrays.asList(got.surveys).subList(0, nx * ny));

			double[] grid = new double[nx * ny];
			System.arraycopy(z, 0, grid, 0, grid.length);
			result.missing = fill(grid, nx, ny);
			if (result.missing == grid.length)
				throw new IOException(source.name + " has no heights here");
			System.arraycopy(z, nx * ny, roadGround, 0, roadCount);
			for (int row = 0; row < rows; row++)
			{
				double y = sampleY(area, row, rows);
				for (int col = 0; col < columns; col++)
					ground[row * columns + col] = bilinear(grid, nx, ny, (sampleX(area, col, columns) - area.left) / sx, (y - area.bottom) / sy);
			}
		}
		if (result.missing == result.samples)
			throw new IOException(source.name + " has no heights here");

		// flat under the buildings, sloped around them
		BuildingPads.flatten(ground, columns, rows, area, pads);

		// the ground moved to the track's heights: the median difference at the road
		List<Double> differences = new ArrayList<Double>();
		for (int i = 0; i < roadCount; i++)
			if (!Double.isNaN(roadGround[i]) && !Double.isNaN(road.z[i]))
				differences.add(road.z[i] - roadGround[i]);
		result.offset = median(differences);
		result.roadPoints = differences.size();
		if (pads != null)
			for (BuildingPads.Pad pad : pads)
			{
				pad.gameBase = pad.base + result.offset - area.originZ;
				if (!Double.isNaN(pad.base))
					result.pads++;
			}

		// the pixels' heights in the game's frame (in place: a large map's arrays are big)
		double[] heights = ground;
		double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
		for (int i = 0; i < heights.length; i++)
		{
			double h = ground[i] + result.offset - area.originZ;
			heights[i] = h;
			low = Math.min(low, h);
			high = Math.max(high, h);
		}

		// black and white: the lowest and highest, a little apart at least, at 0.1 m
		result.minimum = Math.floor(low * 10) / 10;
		result.maximum = Math.max(Math.ceil(high * 10) / 10, result.minimum + 1);
		result.image = new BufferedImage(columns, rows, BufferedImage.TYPE_USHORT_GRAY);
		WritableRaster raster = result.image.getRaster();
		double scale = MAX_GRAY / (result.maximum - result.minimum);
		for (int row = 0; row < rows; row++)
			for (int col = 0; col < columns; col++)
			{
				int gray = (int) Math.round((heights[row * columns + col] - result.minimum) * scale);
				raster.setSample(col, row, 0, Math.max(0, Math.min(MAX_GRAY, gray)));
			}
		return result;
	}

	/**
	 * @return the latitudes and longitudes the area covers: south, west, north and
	 *         east (degrees), from its corners, and pad (m) more all round
	 */
	static double[] latLonBounds(Area area, Imagery.Frame frame, double pad)
	{
		double south = Double.POSITIVE_INFINITY, west = Double.POSITIVE_INFINITY, north = Double.NEGATIVE_INFINITY, east = Double.NEGATIVE_INFINITY;
		for (double[] c : new double[][] { { area.left, area.bottom }, { area.right, area.bottom }, { area.right, area.top }, { area.left, area.top } })
		{
			double[] ll = frame.latLon(c[0], c[1]);
			south = Math.min(south, ll[0]);
			north = Math.max(north, ll[0]);
			west = Math.min(west, ll[1]);
			east = Math.max(east, ll[1]);
		}
		double ky = RacewayFit.EARTH_RADIUS * Math.PI / 180, kx = ky * Math.cos(Math.toRadians((south + north) / 2));
		return new double[] { south - pad / ky, west - pad / kx, north + pad / ky, east + pad / kx };
	}

	/**
	 * @return the map as the game's trackgen can read it: for TORCS, 8 bit RGB, its
	 *         gray rounded to a 255th (each channel the same, as trackgen reads the
	 *         first); else as it is, 16 bit gray
	 */
	public static BufferedImage forGame(BufferedImage image, utils.GameType game)
	{
		if (game != utils.GameType.TORCS)
			return image;
		int w = image.getWidth(), h = image.getHeight();
		BufferedImage rgb = new BufferedImage(w, h, BufferedImage.TYPE_3BYTE_BGR);
		java.awt.image.Raster from = image.getRaster();
		WritableRaster to = rgb.getRaster();
		int bits = from.getSampleModel().getSampleSize(0), max = (1 << bits) - 1;
		int[] row = new int[w];
		for (int y = 0; y < h; y++)
		{
			from.getSamples(0, y, w, 1, 0, row);
			for (int x = 0; x < w; x++)
				row[x] = (int) Math.round(row[x] * 255.0 / max);
			for (int band = 0; band < 3; band++)
				to.setSamples(0, y, w, 1, band, row);
		}
		return rgb;
	}

	/** the map's white: its grays are 16 bit */
	public static final int		MAX_GRAY		= 65535;

	/** @return the height trackgen reads from a 16 bit gray map's gray: the minimum altitude and the steps of 65535 to the maximum */
	public static double heightOf16(int gray, double minimum, double maximum)
	{
		return minimum + gray * (maximum - minimum) / MAX_GRAY;
	}

	/**
	 * @return the height trackgen reads from an 8 bit gray (a 16 bit map's top 8
	 *         bits, as its PNG loader keeps them): the minimum altitude and the steps
	 *         of 255 to the maximum
	 */
	public static double heightOf(int gray, double minimum, double maximum)
	{
		return minimum + gray * (maximum - minimum) / 255;
	}

	/** the PNG text keyword the heights' credit is kept under (see write, and DataCredits.readMapCredit) */
	public static final String	CREDIT_KEY	= DataCredits.CREDIT_KEY;

	/** @return what the map's PNG says the heights are from: the source's credit, and that they're changed */
	public static String creditOf(ElevationSource source)
	{
		return source.credit + "; modified: resampled into a terrain elevation map";
	}

	/**
	 * Writes the picture as an 8 bit gray PNG, with where its heights come from as
	 * a text chunk (CREDIT_KEY, UTF-8), as the sources' licences ask: trackgen
	 * doesn't read it.
	 *
	 * @param credit where the heights come from (creditOf), or null for none
	 */
	public static void write(BufferedImage image, File file, String credit) throws IOException
	{
		ImageWriter writer = ImageIO.getImageWritersByFormatName("png").next();
		try
		{
			IIOMetadata metadata = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(image), null);
			if (credit != null && !credit.isEmpty())
			{
				IIOMetadataNode text = new IIOMetadataNode("iTXtEntry");
				text.setAttribute("keyword", CREDIT_KEY);
				text.setAttribute("compressionFlag", "FALSE");
				text.setAttribute("compressionMethod", "0");
				text.setAttribute("languageTag", "");
				text.setAttribute("translatedKeyword", "");
				text.setAttribute("text", credit);
				IIOMetadataNode itxt = new IIOMetadataNode("iTXt");
				itxt.appendChild(text);
				IIOMetadataNode root = new IIOMetadataNode("javax_imageio_png_1.0");
				root.appendChild(itxt);
				metadata.mergeTree("javax_imageio_png_1.0", root);
			}
			// a file written whole or not at all, as the game's other files
			File temp = new File(file.getPath() + ".tmp");
			try (ImageOutputStream out = ImageIO.createImageOutputStream(temp))
			{
				writer.setOutput(out);
				writer.write(null, new IIOImage(image, null, metadata), null);
			}
			java.nio.file.Files.move(temp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		}
		finally
		{
			writer.dispose();
		}
	}

	/** @return the median, or 0 for none */
	static double median(List<Double> values)
	{
		if (values.isEmpty())
			return 0;
		List<Double> sorted = new ArrayList<Double>(values);
		Collections.sort(sorted);
		int n = sorted.size();
		return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2;
	}

	/** @return the grid's height at a point given in grid steps from its bottom left, blended from the four around it */
	static double bilinear(double[] grid, int nx, int ny, double gx, double gy)
	{
		gx = Math.max(0, Math.min(nx - 1, gx));
		gy = Math.max(0, Math.min(ny - 1, gy));
		int i = Math.min(nx - 2, (int) Math.floor(gx)), j = Math.min(ny - 2, (int) Math.floor(gy));
		double fx = gx - i, fy = gy - j;
		double a = grid[j * nx + i], b = grid[j * nx + i + 1], c = grid[(j + 1) * nx + i], d = grid[(j + 1) * nx + i + 1];
		return (a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy;
	}

	/**
	 * Fills the grid's points with no height from their neighbors, ring by ring
	 * inwards from those that have one: each the mean of its neighbors that had one
	 * a ring before.
	 *
	 * @return how many had none (all of them when none has one: then it's left as it is)
	 * @throws IOException Web.Cancelled, when the thread is interrupted
	 */
	static int fill(double[] grid, int nx, int ny) throws IOException
	{
		int missing = 0;
		for (double v : grid)
			if (Double.isNaN(v))
				missing++;
		if (missing == 0 || missing == grid.length)
			return missing;
		// the points next to one that has a height: the ring to fill
		int[] ring = new int[1024];
		int count = 0;
		java.util.BitSet waiting = new java.util.BitSet(grid.length);
		for (int k = 0; k < grid.length; k++)
			if (Double.isNaN(grid[k]) && !Double.isNaN(around(grid, nx, ny, k)))
			{
				if (count == ring.length)
					ring = java.util.Arrays.copyOf(ring, 2 * count);
				ring[count++] = k;
				waiting.set(k);
			}
		while (count > 0)
		{
			Web.check(true);
			// all worked out before any is filled in: a ring's points don't count for each other
			double[] heights = new double[count];
			for (int k = 0; k < count; k++)
				heights[k] = around(grid, nx, ny, ring[k]);
			for (int k = 0; k < count; k++)
				grid[ring[k]] = heights[k];
			// the next: those with none beside them
			int[] next = new int[Math.max(1024, count)];
			int nextCount = 0;
			for (int k = 0; k < count; k++)
			{
				int i = ring[k] % nx, j = ring[k] / nx;
				for (int b = Math.max(0, j - 1); b <= Math.min(ny - 1, j + 1); b++)
					for (int a = Math.max(0, i - 1); a <= Math.min(nx - 1, i + 1); a++)
					{
						int at = b * nx + a;
						if (!Double.isNaN(grid[at]) || waiting.get(at))
							continue;
						if (nextCount == next.length)
							next = java.util.Arrays.copyOf(next, 2 * nextCount);
						next[nextCount++] = at;
						waiting.set(at);
					}
			}
			ring = next;
			count = nextCount;
		}
		return missing;
	}

	/** @return the mean of the heights of the up to 8 points round one, NaN when none has one */
	private static double around(double[] grid, int nx, int ny, int k)
	{
		int i = k % nx, j = k / nx, count = 0;
		double sum = 0;
		for (int b = Math.max(0, j - 1); b <= Math.min(ny - 1, j + 1); b++)
			for (int a = Math.max(0, i - 1); a <= Math.min(nx - 1, i + 1); a++)
			{
				double h = grid[b * nx + a];
				if (b * nx + a != k && !Double.isNaN(h))
				{
					sum += h;
					count++;
				}
			}
		return count == 0 ? Double.NaN : sum / count;
	}
}
