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

		/** @return the color at a place, interpolated, or -1 outside */
		int colorAt(double lat, double lon)
		{
			double[] p = projection.project(lat, lon);
			double dx = p[0] - c, dy = p[1] - f;
			double col = (e * dx - b * dy) / det, row = (a * dy - d * dx) / det;
			return bilinear(image, col, row);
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
			double size = 256 * Math.pow(2, z);
			int x0 = (int) Math.floor(worldX(west, size) / 256), x1 = (int) Math.floor(worldX(east, size) / 256);
			int y0 = (int) Math.floor(worldY(north, size) / 256), y1 = (int) Math.floor(worldY(south, size) / 256);
			int across = x1 - x0 + 1, down = y1 - y0 + 1;
			if ((long) across * down > 2500)
				throw new IOException(String.format(Locale.US, "%d tiles: too many; ask for coarser pixels", across * down));
			BufferedImage mosaic = new BufferedImage(across * 256, down * 256, BufferedImage.TYPE_INT_RGB);
			Graphics2D g = mosaic.createGraphics();
			g.setColor(new Color(0x55, 0x55, 0x55));
			g.fillRect(0, 0, mosaic.getWidth(), mosaic.getHeight());
			int done = 0, missing = 0;
			IOException last = null;
			if (progress != null && !progress.done(0, across * down))
				throw new IOException("cancelled");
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
						if ("cancelled".equals(ex.getMessage()))
							throw ex;
						last = ex;
						missing++;
					}
					done++;
					if (progress != null && !progress.done(done, across * down))
						throw new IOException("cancelled");
				}
			g.dispose();
			if (missing == done)
				throw last != null ? last : new IOException("no tiles came");
			// the mosaic's pixels in world pixels at zoom z (a Web Mercator scaled)
			final double sz = size;
			Projection world = (la, lo) -> new double[] { worldX(lo, sz), worldY(la, sz) };
			return new Picture(mosaic, world, new double[] { 1, 0, 0, 1, x0 * 256 + 0.5, y0 * 256 + 0.5 });
		}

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

	/** an ArcGIS image server's exportImage, in Web Mercator, in pieces of at most 2000 pixels */
	static class Export extends Source
	{
		private final String	url;
		/** what else each piece's address asks for (which bands, say), from & on; or empty */
		private final String	extra;
		private final java.util.function.BiPredicate<Double, Double>	covers;

		Export(String name, String credit, double resolution, String url, java.util.function.BiPredicate<Double, Double> covers)
		{
			this(name, credit, resolution, url, "", covers);
		}

		Export(String name, String credit, double resolution, String url, String extra, java.util.function.BiPredicate<Double, Double> covers)
		{
			super(name, credit, resolution);
			this.url = url;
			this.extra = extra;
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
			double[] sw = WEB_MERCATOR.project(south, west), ne = WEB_MERCATOR.project(north, east);
			// Web Mercator meters are larger than ground meters by 1 / cos(latitude)
			double px = resolution / Math.cos(Math.toRadians((south + north) / 2));
			int w = (int) Math.ceil((ne[0] - sw[0]) / px), h = (int) Math.ceil((ne[1] - sw[1]) / px);
			if ((long) w * h > 100000000L)
				throw new IOException(String.format(Locale.US, "%d by %d pixels: too many; ask for coarser pixels", w, h));
			BufferedImage mosaic = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
			Graphics2D g = mosaic.createGraphics();
			int piece = 2000, across = (w + piece - 1) / piece, down = (h + piece - 1) / piece, done = 0;
			if (progress != null && !progress.done(0, across * down))
				throw new IOException("cancelled");
			for (int j = 0; j < down; j++)
				for (int i = 0; i < across; i++)
				{
					int pw = Math.min(piece, w - i * piece), ph = Math.min(piece, h - j * piece);
					double xmin = sw[0] + i * piece * px, ymax = ne[1] - j * piece * px;
					piece(g, i * piece, j * piece, pw, ph, xmin, ymax, px, progress);
					done++;
					if (progress != null && !progress.done(done, across * down))
						throw new IOException("cancelled");
				}
			g.dispose();
			return new Picture(mosaic, WEB_MERCATOR, new double[] { px, 0, 0, -px, sw[0] + px / 2, ne[1] - px / 2 });
		}

		/** @return the address of a piece: its box in Web Mercator m, and its size in pixels */
		String pieceUrl(double xmin, double ymin, double xmax, double ymax, int pw, int ph)
		{
			return String.format(Locale.US, "%s?bbox=%.3f,%.3f,%.3f,%.3f&bboxSR=3857&imageSR=3857&size=%d,%d&format=jpg"
				+ "&interpolation=RSP_BilinearInterpolation&f=image%s", url, xmin, ymin, xmax, ymax, pw, ph, extra);
		}

		/**
		 * Draws a piece of the image at (x, y) in the mosaic, pw by ph pixels from xmin,
		 * ymax (Web Mercator m). When the server is too slow or busy to make it (HTTP
		 * 502, 503 or 504, or no answer in time), it's asked for in four quarters
		 * instead, as a smaller image is quicker to make: at once, as asking again for
		 * the same can take as long again; down to SMALLEST_PIECE pixels across, which
		 * gets Web.get's tries.
		 */
		private void piece(Graphics2D g, int x, int y, int pw, int ph, double xmin, double ymax, double px, Progress progress) throws IOException
		{
			String u = pieceUrl(xmin, ymax - ph * px, xmin + pw * px, ymax, pw, ph);
			byte[] bytes;
			try
			{
				bytes = Math.max(pw, ph) > SMALLEST_PIECE ? Web.getOnce(u, progress == null ? null : progress::received)
					: Web.get(u, progress == null ? null : progress::received);
			}
			catch (IOException e)
			{
				if (!Web.tooSlow(e) || Math.max(pw, ph) <= SMALLEST_PIECE)
					throw e;
				int hw = (pw + 1) / 2, hh = (ph + 1) / 2;
				piece(g, x, y, hw, hh, xmin, ymax, px, progress);
				if (pw > hw)
					piece(g, x + hw, y, pw - hw, hh, xmin + hw * px, ymax, px, progress);
				if (ph > hh)
					piece(g, x, y + hh, hw, ph - hh, xmin, ymax - hh * px, px, progress);
				if (pw > hw && ph > hh)
					piece(g, x + hw, y + hh, pw - hw, ph - hh, xmin + hw * px, ymax - hh * px, px, progress);
				return;
			}
			BufferedImage part = ImageIO.read(new ByteArrayInputStream(bytes));
			if (part == null)
				throw new IOException(name + ": " + Web.text(bytes).replaceAll("\\s+", " ").trim());
			g.drawImage(part, x, y, pw, ph, null);
		}
	}

	/**
	 * An OGC API - Maps collection's map (…/collections/{id}/map), in Web Mercator,
	 * in pieces of at most 2000 pixels, as PNG (DGT's answers JPEG with an error)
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
	/** basemap.at's orthophoto of Austria (Web Mercator tiles, CC BY 4.0) */
	public static String	basemapAtTiles	= "https://maps.wien.gv.at/basemap/bmaporthofoto30cm/normal/google3857/{z}/{y}/{x}.jpeg";

	/** the sources, best first where they overlap */
	public static List<Source> sources()
	{
		List<Source> list = new ArrayList<Source>();
		// Travis County (Austin, COTA) in central Texas' 2021 StratMap flight, 6-inch there
		// (red, green, blue and infrared: the first three), before NAIP, which takes it in
		list.add(new Export("TxGIO StratMap 2021, 15 cm (Travis County, Texas)",
			"StratMap 2021 / Texas Geographic Information Office (TxGIO), Capital Area Council of Governments and partners", 0.1524,
			stratMapCentralTexas, "&bandIds=0,1,2", (lat, lon) -> lat >= 30.005 && lat <= 30.645 && lon >= -98.195 && lon <= -97.35));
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
	 * @return the picture turned to the editor's frame: left, top (editor m) and
	 *         resolution (m a pixel), width by height pixels, with credit in its
	 *         corner; places the picture doesn't cover are gray
	 */
	public static BufferedImage warp(Picture picture, Frame frame, double left, double top, double resolution, int width, int height, String credit)
	{
		BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		int gray = 0x555555;
		for (int row = 0; row < height; row++)
		{
			double y = top - (row + 0.5) * resolution;
			for (int col = 0; col < width; col++)
			{
				double x = left + (col + 0.5) * resolution;
				double[] ll = frame.latLon(x, y);
				int c = picture.colorAt(ll[0], ll[1]);
				out.setRGB(col, row, c < 0 ? gray : c);
			}
		}
		if (credit != null && !credit.isEmpty())
		{
			Graphics2D g = out.createGraphics();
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
		return out;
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
