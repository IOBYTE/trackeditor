package utils.geo;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Where terrain heights come from: web services that answer heights at points
 * given as latitude and longitude. Each covers part of the world at its own
 * resolution, and says how to credit it.
 */
public abstract class ElevationSource
{
	/** the services' addresses (a test can point them elsewhere) */
	public static String	openTopoData	= "https://api.opentopodata.org";
	public static String	openMeteo		= "https://api.open-meteo.com";
	public static String	pdokAhn			= "https://service.pdok.nl/rws/ahn/wcs/v1_0";
	public static String	ignAltimetry	= "https://data.geopf.fr/altimetrie/1.0/calcul/alti/rest/elevation.json";
	public static String	eaLidar			= "https://environment.data.gov.uk/geoservices/datasets/13787b9a-26a4-4775-8523-806d13af58fc/wcs";
	public static String	ideeMdt			= "https://servicios.idee.es/wcs-inspire/mdt";
	public static String	gsiTiles		= "https://cyberjapandata.gsi.go.jp/xyz";

	/** shown in the source list */
	public final String		name;
	/** what to write in the saved file and show: where the heights come from */
	public final String		credit;
	/** the terrain's resolution, m */
	public final double		resolution;
	/** a sensible spacing of samples along each edge, m */
	public final double		spacing;

	protected ElevationSource(String name, String credit, double resolution, double spacing)
	{
		this.name = name;
		this.credit = credit;
		this.resolution = resolution;
		this.spacing = spacing;
	}

	/** @return whether the source may have terrain there (a rough test) */
	public abstract boolean covers(double lat, double lon);

	/** @return the heights (NaN where there's none) at points given as latitude and longitude, degrees */
	public abstract double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException;

	@Override
	public String toString()
	{
		return name;
	}

	public static final ElevationSource			USGS		= new ElevationSource("USGS 3DEP, 1 to 10 m (United States)",
		"USGS 3DEP (public domain)", 1, 4)
	{
		@Override
		public boolean covers(double lat, double lon)
		{
			return EdgeHeights.covers(lat, lon);
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			return EdgeHeights.usgs(lat, lon, progress);
		}
	};

	/**
	 * The Netherlands' AHN (lidar, 2020 to 2022): its ground model (DTM, without
	 * buildings and trees) from PDOK's coverage service, in squares around the
	 * track, a meter a pixel
	 */
	public static final ElevationSource			AHN			= new ElevationSource("AHN4, 0.5 m (the Netherlands)",
		"AHN4 DTM (Rijkswaterstaat, CC0) via PDOK", 1, 2)
	{
		/** each square fetched, m, and its pixels across */
		private static final int	TILE	= 400, PIXELS = 400;

		@Override
		public boolean covers(double lat, double lon)
		{
			return lat >= 50.74 && lat <= 53.56 && lon >= 3.35 && lon <= 7.23;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			double[][] rd = new double[lat.length][];
			java.util.Map<Long, List<Integer>> tiles = new java.util.TreeMap<Long, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]))
					continue;
				rd[i] = RdNew.fromLatLon(lat[i], lon[i]);
				long key = ((long) Math.floor(rd[i][0] / TILE) << 32) ^ ((long) Math.floor(rd[i][1] / TILE) & 0xffffffffL);
				List<Integer> list = tiles.get(key);
				if (list == null)
					tiles.put(key, list = new ArrayList<Integer>());
				list.add(i);
			}
			int done = 0, tile = 0;
			String format = "GEOTIFF_FLOAT32";
			for (java.util.Map.Entry<Long, List<Integer>> e : tiles.entrySet())
			{
				List<Integer> points = e.getValue();
				double[] p = rd[points.get(0)];
				double x0 = Math.floor(p[0] / TILE) * TILE, y0 = Math.floor(p[1] / TILE) * TILE;
				pause(300);
				GeoTiff tiff;
				try
				{
					tiff = GeoTiff.read(coverage(x0, y0, format), new double[] { x0, y0, x0 + TILE, y0 + TILE });
				}
				catch (IOException ex)
				{
					// another name for the same format
					if (tile != 0 || !"GEOTIFF_FLOAT32".equals(format) || "cancelled".equals(ex.getMessage()))
						throw ex;
					format = "image/tiff";
					tiff = GeoTiff.read(coverage(x0, y0, format), new double[] { x0, y0, x0 + TILE, y0 + TILE });
				}
				tile++;
				for (int i : points)
					z[i] = tiff.at(rd[i][0], rd[i][1]);
				done += points.size();
				if (progress != null && !progress.done(done, lat.length))
					throw new IOException("cancelled");
			}
			return z;
		}

		/** @return a GeoTIFF of the square from x0, y0 (RD New, m) */
		private byte[] coverage(double x0, double y0, String format) throws IOException
		{
			String url = String.format(Locale.US,
				"%s?SERVICE=WCS&VERSION=1.0.0&REQUEST=GetCoverage&COVERAGE=dtm_05m&CRS=EPSG:28992&RESPONSE_CRS=EPSG:28992"
					+ "&BBOX=%.0f,%.0f,%.0f,%.0f&WIDTH=%d&HEIGHT=%d&FORMAT=%s",
				pdokAhn, x0, y0, x0 + TILE, y0 + TILE, PIXELS, PIXELS, URLEncoder.encode(format, "UTF-8"));
			byte[] bytes = Web.get(url);
			if (bytes.length > 0 && bytes[0] == '<')
			{
				// a service exception: its text
				String text = Web.text(bytes).replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
				throw new IOException("PDOK: " + (text.length() > 300 ? text.substring(0, 300) + "..." : text));
			}
			return bytes;
		}
	};

	/**
	 * France's IGN (Geoplateforme altimetry service): LiDAR HD's ground model, 0.5
	 * m, where it's been flown, and RGE ALTI, 1 m (lidar and aerial survey), where
	 * not yet
	 */
	public static final ElevationSource			IGN			= new ElevationSource("IGN LiDAR HD and RGE ALTI, 0.5 to 1 m (France)",
		"IGN LiDAR HD and RGE ALTI (Licence Ouverte 2.0) via the Geoplateforme", 1, 2)
	{
		/** the service's most points a request; its resources, finest first */
		private static final int		MOST		= 5000;
		private final String[]			resources	= { "ign_lidar_hd_mnt_mono_wld", "ign_rge_alti_wld" };

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, FRANCE) && !(lat >= 43.72 && lat <= 43.76 && lon >= 7.40 && lon <= 7.44)
				|| lat >= 41.3 && lat <= 43.1 && lon >= 8.5 && lon <= 9.6;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			int done = 0, total = 0;
			for (String resource : resources)
			{
				// the points the finer resources had nothing at
				List<Integer> left = new ArrayList<Integer>();
				for (int i = 0; i < lat.length; i++)
					if (Double.isNaN(z[i]) && valid(lat[i], lon[i]))
						left.add(i);
				total += left.size();
				for (int s = 0; s < left.size(); s += MOST)
				{
					int e = Math.min(left.size(), s + MOST);
					StringBuilder la = new StringBuilder(), lo = new StringBuilder();
					for (int k = s; k < e; k++)
					{
						la.append(k > s ? "|" : "").append(String.format(Locale.US, "%.7f", lat[left.get(k)]));
						lo.append(k > s ? "|" : "").append(String.format(Locale.US, "%.7f", lon[left.get(k)]));
					}
					// five requests a second at most
					pause(250);
					String json = "{\"lon\":\"" + lo + "\",\"lat\":\"" + la + "\",\"resource\":\"" + resource
						+ "\",\"delimiter\":\"|\",\"zonly\":\"true\",\"measures\":\"false\"}";
					byte[] bytes;
					try
					{
						bytes = Web.postJson(ignAltimetry, json);
					}
					catch (IOException ex)
					{
						throw new IOException("IGN: " + ex.getMessage());
					}
					Object answer = Json.parse(Web.text(bytes));
					List<Object> values = Json.array(answer, "elevations");
					if (values == null)
						throw new IOException("IGN: " + Web.text(bytes).replaceAll("\\s+", " ").trim());
					for (int k = s; k < e && k - s < values.size(); k++)
					{
						Object v = values.get(k - s);
						// -99999: nothing there
						if (v instanceof Double && (Double) v > -1000)
							z[left.get(k)] = (Double) v;
					}
					done += e - s;
					if (progress != null && !progress.done(done, total))
						throw new IOException("cancelled");
				}
			}
			return z;
		}
	};

	/**
	 * England's Environment Agency: its LIDAR composite ground model (DTM), 1 m,
	 * from its coverage service, in squares around the track in the National Grid
	 */
	public static final ElevationSource			EA			= new ElevationSource("Environment Agency LIDAR, 1 m (England)",
		"Environment Agency LIDAR Composite DTM 1 m (\u00a9 Environment Agency, Open Government Licence)", 1, 2)
	{
		/** each square fetched, m (a pixel a meter) */
		private static final int	TILE	= 400;

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, ENGLAND);
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			double[][] grid = new double[lat.length][];
			java.util.Map<Long, List<Integer>> tiles = new java.util.TreeMap<Long, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]))
					continue;
				grid[i] = BritishGrid.fromLatLon(lat[i], lon[i]);
				long key = ((long) Math.floor(grid[i][0] / TILE) << 32) ^ ((long) Math.floor(grid[i][1] / TILE) & 0xffffffffL);
				List<Integer> list = tiles.get(key);
				if (list == null)
					tiles.put(key, list = new ArrayList<Integer>());
				list.add(i);
			}
			int done = 0;
			for (List<Integer> points : tiles.values())
			{
				double[] p = grid[points.get(0)];
				double x0 = Math.floor(p[0] / TILE) * TILE, y0 = Math.floor(p[1] / TILE) * TILE;
				pause(300);
				String url = String.format(Locale.US,
					"%s?service=WCS&version=2.0.1&request=GetCoverage&coverageId=13787b9a-26a4-4775-8523-806d13af58fc__Lidar_Composite_Elevation_DTM_1m"
						+ "&format=image/tiff&geotiff:compression=Deflate&subset=E(%.0f,%.0f)&subset=N(%.0f,%.0f)",
					eaLidar, x0, x0 + TILE, y0, y0 + TILE);
				byte[] bytes = Web.get(url);
				if (bytes.length > 0 && bytes[0] == '<')
				{
					// a service exception (outside the survey, say): its text
					String text = Web.text(bytes).replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
					throw new IOException("Environment Agency: " + (text.length() > 300 ? text.substring(0, 300) + "..." : text));
				}
				GeoTiff tiff = GeoTiff.read(bytes, new double[] { x0, y0, x0 + TILE, y0 + TILE });
				for (int i : points)
					z[i] = tiff.at(grid[i][0], grid[i][1]);
				done += points.size();
				if (progress != null && !progress.done(done, lat.length))
					throw new IOException("cancelled");
			}
			return z;
		}
	};


	/**
	 * Mainland Norway: Kartverket's National Detailed Elevation Model (NDH),
	 * Digital Terrain Model (DTM1), at 1 m. The WCS services are split among
	 * ETRS89 / UTM zones 32N, 33N and 35N (EPSG:25832, 25833 and 25835).
	 * Heights are metres in the Norwegian NN2000 vertical datum.
	 */
	public static final ElevationSource			NORWAY		= new ElevationSource("Kartverket NDH DTM1, 1 m (mainland Norway)",
		"Kartverket Nasjonal detaljert høydemodell (NDH), DTM1 (CC BY 4.0) via Geonorge WCS", 1, 2)
	{
		/** A modest square around each group of points; WCS requests stay well below its pixel limit. */
		private static final int TILE = 400;
		private final Imagery.Projection[] projections = {
			Imagery.utm(32, false), Imagery.utm(33, false), Imagery.utm(35, false)
		};
		private final String	kartverketDtm32	= "https://wcs.geonorge.no/skwms1/wcs.hoyde-dtm-nhm-25832";
		private final String	kartverketDtm33	= "https://wcs.geonorge.no/skwms1/wcs.hoyde-dtm-nhm-25833";
		private final String	kartverketDtm35	= "https://wcs.geonorge.no/skwms1/wcs.hoyde-dtm-nhm-25835";
		private final String[] services = { kartverketDtm32, kartverketDtm33, kartverketDtm35 };
		private final String[] coverages = { "nhm_dtm_topo_25832", "nhm_dtm_topo_25833", "nhm_dtm_topo_25835" };

		/** Select the national UTM service used for this longitude. */
		private int zone(double lon)
		{
			return lon < 12 ? 0 : lon < 24 ? 1 : 2;
		}

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, NORWAY_MAINLAND);
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			double[] x = new double[lat.length], y = new double[lat.length];
			int[] zones = new int[lat.length];
			java.util.Map<String, List<Integer>> tiles = new java.util.TreeMap<String, List<Integer>>();

			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
					continue;
				int zone = zone(lon[i]);
				zones[i] = zone;
				double[] p = projections[zone].project(lat[i], lon[i]);
				x[i] = p[0];
				y[i] = p[1];
				String key = zone + " " + (long) Math.floor(x[i] / TILE) + " " + (long) Math.floor(y[i] / TILE);
				List<Integer> list = tiles.get(key);
				if (list == null)
					tiles.put(key, list = new ArrayList<Integer>());
				list.add(i);
			}

			int done = 0;
			for (List<Integer> points : tiles.values())
			{
				int first = points.get(0), zone = zones[first];
				double x0 = Math.floor(x[first] / TILE) * TILE;
				double y0 = Math.floor(y[first] / TILE) * TILE;
				pause(300);
				GeoTiff tiff = GeoTiff.read(coverage(zone, x0, y0),
					new double[] { x0, y0, x0 + TILE, y0 + TILE });
				for (int i : points)
					z[i] = tiff.at(x[i], y[i]);
				done += points.size();
				if (progress != null && !progress.done(done, lat.length))
					throw new IOException("cancelled");
			}
			return z;
		}

		/** @return a 1 m GeoTIFF for a square in the selected UTM zone */
		private byte[] coverage(int zone, double x0, double y0) throws IOException
		{
			String url = String.format(Locale.US,
				"%s?SERVICE=WCS&VERSION=1.0.0&REQUEST=GetCoverage&COVERAGE=%s&CRS=EPSG:%d"
					+ "&BBOX=%.0f,%.0f,%.0f,%.0f&WIDTH=%d&HEIGHT=%d&FORMAT=GeoTIFF",
				services[zone], coverages[zone], zone == 0 ? 25832 : zone == 1 ? 25833 : 25835,
				x0, y0, x0 + TILE, y0 + TILE, TILE, TILE);
			byte[] bytes = Web.get(url);
			if (bytes.length > 0 && bytes[0] == '<')
			{
				String text = Web.text(bytes).replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
				throw new IOException("Kartverket: " + (text.length() > 300 ? text.substring(0, 300) + "..." : text));
			}
			return bytes;
		}
	};

	/**
	 * Spain's IGN: its digital terrain model MDT05 (5 m, from the PNOA lidar flights)
	 * from IDEE's INSPIRE coverage service, in squares around the track in latitude
	 * and longitude (ETRS89, which GPS's WGS84 matches to well under a meter there)
	 */
	public static final ElevationSource			SPAIN		= new ElevationSource("IGN MDT05, 5 m (Spain)",
		"IGN MDT05 (CC BY 4.0 scne.es) via IDEE", 5, 4)
	{
		/**
		 * each square fetched, m, and its pixels across: the model's own 5 m cells. It's
		 * asked for in UTM metres, where the service has it at full precision: in
		 * latitude and longitude it has much of it in whole metres.
		 */
		private static final double					TILE		= 500;
		private static final int					PIXELS		= 100;
		/** the mainland, the Balearic Islands, Ceuta and Melilla: ETRS89 / UTM zone 30N, EPSG:25830 */
		private final Imagery.Projection			mainland	= Imagery.utm(30, false);
		/** the Canary Islands: REGCAN95 / UTM zone 28N, EPSG:4083 */
		private final Imagery.Projection			islands		= Imagery.utm(28, false);

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, SPAIN_MAINLAND) && !(lat >= 42.42 && lat <= 42.66 && lon >= 1.40 && lon <= 1.79)
				// the Balearic and Canary Islands, Ceuta and Melilla
				|| lat >= 38.6 && lat <= 40.15 && lon >= 1.15 && lon <= 4.4
				|| canaries(lat, lon)
				|| lat >= 35.85 && lat <= 35.93 && lon >= -5.40 && lon <= -5.26
				|| lat >= 35.25 && lat <= 35.33 && lon >= -2.98 && lon <= -2.91;
		}

		private boolean canaries(double lat, double lon)
		{
			return lat >= 27.6 && lat <= 29.45 && lon >= -18.2 && lon <= -13.3;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			// each point in its UTM zone's metres, and the squares they're in
			double[] x = new double[lat.length], y = new double[lat.length];
			boolean[] island = new boolean[lat.length];
			java.util.Map<String, List<Integer>> tiles = new java.util.TreeMap<String, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]))
					continue;
				island[i] = canaries(lat[i], lon[i]);
				double[] p = (island[i] ? islands : mainland).project(lat[i], lon[i]);
				x[i] = p[0];
				y[i] = p[1];
				String key = (island[i] ? "28 " : "30 ") + (long) Math.floor(x[i] / TILE) + " " + (long) Math.floor(y[i] / TILE);
				List<Integer> list = tiles.get(key);
				if (list == null)
					tiles.put(key, list = new ArrayList<Integer>());
				list.add(i);
			}
			int done = 0;
			for (List<Integer> points : tiles.values())
			{
				int first = points.get(0);
				double x0 = Math.floor(x[first] / TILE) * TILE, y0 = Math.floor(y[first] / TILE) * TILE;
				pause(300);
				AsciiGrid grid = AsciiGrid.read(coverage(island[first], x0, y0));
				for (int i : points)
					z[i] = grid.at(x[i], y[i]);
				done += points.size();
				if (progress != null && !progress.done(done, lat.length))
					throw new IOException("cancelled");
			}
			return z;
		}

		/**
		 * @return an ASCII grid (ArcGrid) of the square from x0, y0 (UTM metres, zone 28
		 *         for the Canary Islands, else 30), a cell bigger all round, so a point
		 *         anywhere in the square is between four cells' centers
		 */
		private byte[] coverage(boolean canaries, double x0, double y0) throws IOException
		{
			double cell = TILE / PIXELS;
			String url = String.format(Locale.US,
				"%s?SERVICE=WCS&VERSION=1.0.0&REQUEST=GetCoverage&COVERAGE=%s&CRS=%s"
					+ "&BBOX=%.1f,%.1f,%.1f,%.1f&WIDTH=%d&HEIGHT=%d&FORMAT=ArcGrid&INTERPOLATIONMETHOD=bilinear",
				ideeMdt, canaries ? "Elevacion4083_5" : "Elevacion25830_5", canaries ? "EPSG:4083" : "EPSG:25830",
				x0 - cell, y0 - cell, x0 + TILE + cell, y0 + TILE + cell, PIXELS + 2, PIXELS + 2);
			byte[] bytes = Web.get(url);
			if (bytes.length > 0 && bytes[0] == '<')
			{
				// a service exception: its text
				String text = Web.text(bytes).replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
				throw new IOException("IDEE: " + (text.length() > 300 ? text.substring(0, 300) + "..." : text));
			}
			return bytes;
		}
	};

	/**
	 * Japan: the Geospatial Information Authority of Japan's elevation tiles (GSI
	 * Tiles, Fundamental Geospatial Data Digital Elevation Model), in Web Mercator
	 * tiles of 256 by 256 heights (text: rows north to south, commas between, "e"
	 * for none, metres; each the height at its pixel's middle). The 5 m ones at zoom
	 * 15 where Japan has them (DEM5A from airborne laser, 0.3 m; DEM5B and DEM5C from
	 * photos), else the 10 m one at zoom 14 (DEM10B from the maps' contours, 5 m).
	 */
	public static final ElevationSource			JAPAN		= new ElevationSource("GSI DEM, 5 to 10 m (Japan)",
		"GSI Tiles elevation tiles (Fundamental Geospatial Data Digital Elevation Model), Geospatial Information Authority of Japan", 5, 4)
	{
		/** the layers, finest first, and the zoom each is at */
		private final String[]						LAYERS	= { "dem5a", "dem5b", "dem5c", "dem" };
		private final int[]							ZOOMS	= { 15, 15, 15, 14 };
		/** the tiles fetched: their heights, row by row from the north, null for none there */
		private final java.util.Map<String, float[]>	tiles	= new java.util.HashMap<String, float[]>();

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, JAPAN_MAIN)
				// the Ryukyu Islands, short of Taiwan
				|| lat >= 24.0 && lat <= 29.0 && lon >= 122.9 && lon <= 131.4;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			// each tile fetched once a time (a tile's heights are 256 KB: not kept after)
			synchronized (tiles)
			{
				tiles.clear();
			}
			for (int i = 0; i < lat.length; i++)
			{
				if (valid(lat[i], lon[i]) && Math.abs(lat[i]) < 85)
					for (int k = 0; k < LAYERS.length && Double.isNaN(z[i]); k++)
						z[i] = height(LAYERS[k], ZOOMS[k], lat[i], lon[i]);
				if (progress != null && (i % 50 == 49 || i == lat.length - 1) && !progress.done(i + 1, lat.length))
					throw new IOException("cancelled");
			}
			return z;
		}

		/** @return the layer's height there, between the four nearest; NaN where any of them has none */
		private double height(String layer, int zoom, double lat, double lon) throws IOException
		{
			double size = 256 * Math.pow(2, zoom);
			double s = Math.sin(Math.toRadians(lat));
			// the pixels' middles are half a pixel in
			double px = (lon + 180) / 360 * size - 0.5;
			double py = (0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)) * size - 0.5;
			long x0 = (long) Math.floor(px), y0 = (long) Math.floor(py);
			double fx = px - x0, fy = py - y0;
			double a = at(layer, zoom, x0, y0), b = at(layer, zoom, x0 + 1, y0);
			double c = at(layer, zoom, x0, y0 + 1), d = at(layer, zoom, x0 + 1, y0 + 1);
			return (a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy;
		}

		/** @return the layer's height at a pixel of the whole map at that zoom, NaN for none */
		private double at(String layer, int zoom, long x, long y) throws IOException
		{
			long n = 1L << zoom;
			if (y < 0 || y >= n * 256)
				return Double.NaN;
			x = ((x % (n * 256)) + n * 256) % (n * 256);
			float[] tile = tile(layer, zoom, x / 256, y / 256);
			return tile == null ? Double.NaN : tile[(int) (y % 256) * 256 + (int) (x % 256)];
		}

		private float[] tile(String layer, int zoom, long tx, long ty) throws IOException
		{
			String key = layer + "/" + zoom + "/" + tx + "/" + ty;
			synchronized (tiles)
			{
				if (tiles.containsKey(key))
					return tiles.get(key);
			}
			float[] heights = null;
			pause(100);
			try
			{
				heights = parseTile(Web.text(Web.get(gsiTiles + "/" + key + ".txt")));
			}
			catch (IOException e)
			{
				// none there: the 5 m ones cover parts of Japan only
				if (e.getMessage() == null || !e.getMessage().startsWith("HTTP 404"))
					throw new IOException("GSI elevation tiles: " + e.getMessage(), e);
			}
			synchronized (tiles)
			{
				tiles.put(key, heights);
			}
			return heights;
		}
	};

	/** @return a GSI elevation tile's heights, row by row from the north: NaN for "e" (none) */
	static float[] parseTile(String text) throws IOException
	{
		float[] heights = new float[256 * 256];
		Arrays.fill(heights, Float.NaN);
		String[] rows = text.split("\r?\n");
		for (int r = 0; r < rows.length && r < 256; r++)
		{
			String[] values = rows[r].split(",");
			for (int c = 0; c < values.length && c < 256; c++)
			{
				String v = values[c].trim();
				if (v.isEmpty() || v.equals("e"))
					continue;
				try
				{
					heights[r * 256 + c] = Float.parseFloat(v);
				}
				catch (NumberFormatException e)
				{
					throw new IOException("GSI elevation tile: not a height: " + (v.length() > 20 ? v.substring(0, 20) : v));
				}
			}
		}
		return heights;
	}

	/**
	 * Japan's main islands, Tsushima and the islands south to Yakushima, roughly
	 * (latitude, longitude, degrees): short of Korea and Russia
	 */
	private static final double[][]	JAPAN_MAIN	= { { 30.2, 129.4 }, { 33.0, 128.9 }, { 34.1, 129.1 }, { 34.75, 129.2 }, { 34.75, 129.6 },
		{ 34.3, 130.6 }, { 35.6, 132.3 }, { 36.6, 133.0 }, { 37.6, 136.5 }, { 38.4, 138.0 }, { 41.3, 139.7 }, { 42.3, 139.2 }, { 43.4, 140.2 },
		{ 45.6, 141.4 }, { 45.6, 142.1 }, { 44.4, 145.4 }, { 43.8, 145.6 }, { 43.4, 146.0 }, { 42.8, 144.0 }, { 41.3, 141.6 }, { 39.9, 142.3 },
		{ 37.9, 141.3 }, { 35.6, 141.0 }, { 34.5, 140.1 }, { 33.0, 140.0 }, { 33.3, 135.9 }, { 32.6, 134.3 }, { 31.0, 131.6 },
		{ 30.2, 131.2 }, { 30.0, 130.3 } };

	public static final ElevationSource			NZ_DEM		= new OpenTopoData("NZ DEM, 8 m (New Zealand)",
		"LINZ NZ 8m DEM (CC BY 4.0) via Open Topo Data", "nzdem8m", 8, 4)
	{
		@Override
		public boolean covers(double lat, double lon)
		{
			return lat >= -48 && lat <= -34 && lon >= 166 && lon <= 179;
		}
	};

	/**
	 * Baden-Wuerttemberg's DGM1 bare-earth terrain model, downloaded as GeoTIFF
	 * from the LGL INSPIRE WCS. The service uses ETRS89 / UTM zone 32N (EPSG:25832).
	 */
	public static final ElevationSource			BW_DGM1		= new ElevationSource("Baden-Wuerttemberg DGM1, 1 m",
		"Digitales Gelaendemodell DGM1 (LGL Baden-Wuerttemberg, DL-DE BY 2.0) via LGL INSPIRE WCS", 1, 2)
	{
		private static final int TILE = 400;
		private static final String WCS = "https://owsproxy.lgl-bw.de/owsproxy/wcs/WCS_INSP_BW_Hoehe_Coverage_DGM1";
		private static final String COVERAGE = "EL.ElevationGridCoverage";
		private static final String CRS = "http://www.opengis.net/def/crs/EPSG/0/25832";
		private final Imagery.Projection projection = Imagery.utm(32, false);

		@Override
		public boolean covers(double lat, double lon)
		{
			return inside(lat, lon, BADEN_WUERTTEMBERG);
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			double[][] xy = new double[lat.length][];
			java.util.Map<Long, List<Integer>> tiles = new java.util.TreeMap<Long, List<Integer>>();
			for (int i = 0; i < lat.length; i++)
			{
				if (!valid(lat[i], lon[i]) || !covers(lat[i], lon[i]))
					continue;
				xy[i] = projection.project(lat[i], lon[i]);
				long key = ((long) Math.floor(xy[i][0] / TILE) << 32)
					^ ((long) Math.floor(xy[i][1] / TILE) & 0xffffffffL);
				List<Integer> points = tiles.get(key);
				if (points == null)
					tiles.put(key, points = new ArrayList<Integer>());
				points.add(i);
			}

			int done = 0;
			for (List<Integer> points : tiles.values())
			{
				int first = points.get(0);
				double x0 = Math.floor(xy[first][0] / TILE) * TILE;
				double y0 = Math.floor(xy[first][1] / TILE) * TILE;
				pause(300);
				GeoTiff tiff = GeoTiff.read(coverage(x0, y0), new double[] { x0, y0, x0 + TILE, y0 + TILE });
				for (int i : points)
					z[i] = tiff.at(xy[i][0], xy[i][1]);
				done += points.size();
				if (progress != null && !progress.done(done, lat.length))
					throw new IOException("cancelled");
			}
			return z;
		}

		/** Download one 400 m square in EPSG:25832 as a native-resolution GeoTIFF. */
		private byte[] coverage(double x0, double y0) throws IOException
		{
			String e = "E," + CRS + "(" + String.format(Locale.US, "%.0f,%.0f", x0, x0 + TILE) + ")";
			String n = "N," + CRS + "(" + String.format(Locale.US, "%.0f,%.0f", y0, y0 + TILE) + ")";
			String url = WCS + "?SERVICE=WCS&VERSION=2.0.1&REQUEST=GetCoverage&COVERAGEID=" + COVERAGE
				+ "&SUBSETTINGCRS=" + URLEncoder.encode(CRS, "UTF-8")
				+ "&SUBSET=" + URLEncoder.encode(e, "UTF-8")
				+ "&SUBSET=" + URLEncoder.encode(n, "UTF-8")
				+ "&FORMAT=" + URLEncoder.encode("image/tiff", "UTF-8");
			byte[] bytes = Web.get(url);
			if (bytes.length > 0 && bytes[0] == '<')
			{
				String text = Web.text(bytes).replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
				throw new IOException("Baden-Wuerttemberg DGM1: "
					+ (text.length() > 300 ? text.substring(0, 300) + "..." : text));
			}
			return bytes;
		}
	};

	/** Baden-Wuerttemberg, approximate state boundary (latitude, longitude). */
	private static final double[][]	BADEN_WUERTTEMBERG	= {
		{ 49.80, 7.60 }, { 49.80, 8.10 }, { 49.72, 8.45 }, { 49.62, 8.65 }, { 49.55, 8.95 },
		{ 49.55, 9.35 }, { 49.50, 9.65 }, { 49.40, 10.05 }, { 49.35, 10.45 }, { 48.95, 10.50 },
		{ 48.65, 10.45 }, { 48.35, 10.45 }, { 48.10, 10.40 }, { 47.80, 10.35 }, { 47.55, 10.25 },
		{ 47.55, 9.70 }, { 47.60, 9.35 }, { 47.55, 9.00 }, { 47.55, 8.60 }, { 47.55, 8.25 },
		{ 47.55, 7.80 }, { 47.65, 7.55 }, { 47.85, 7.55 }, { 48.05, 7.60 }, { 48.30, 7.55 },
		{ 48.55, 7.55 }, { 48.80, 7.60 }, { 49.05, 7.55 }, { 49.30, 7.55 }, { 49.55, 7.55 } };

	public static final ElevationSource			EU_DEM		= new OpenTopoData("EU-DEM, 25 m (Europe)",
		"Copernicus EU-DEM v1.1 via Open Topo Data", "eudem25m", 25, 8)
	{
		@Override
		public boolean covers(double lat, double lon)
		{
			return lat >= 34 && lat <= 72 && lon >= -25 && lon <= 45 || lat >= 27 && lat <= 30 && lon >= -18.5 && lon <= -13;
		}
	};

	public static final ElevationSource			SRTM		= new OpenTopoData("SRTM, 30 m (60\u00b0N to 56\u00b0S)",
		"NASA SRTM GL1 v3 (public domain) via Open Topo Data", "srtm30m", 30, 10)
	{
		@Override
		public boolean covers(double lat, double lon)
		{
			return lat >= -56 && lat <= 60;
		}
	};

	public static final ElevationSource			COPERNICUS	= new ElevationSource("Copernicus DEM, 90 m (world)",
		"Copernicus DEM GLO-90 (\u00a9 DLR e.V. 2010-2014 and \u00a9 Airbus Defence and Space GmbH 2014-2018, provided under COPERNICUS by the European Union and ESA) via Open-Meteo",
		90, 20)
	{
		@Override
		public boolean covers(double lat, double lon)
		{
			return Math.abs(lat) <= 85;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			for (int s = 0; s < lat.length; s += 100)
			{
				int e = Math.min(lat.length, s + 100);
				StringBuilder la = new StringBuilder(), lo = new StringBuilder();
				for (int i = s; i < e; i++)
				{
					la.append(i > s ? "," : "").append(String.format(Locale.US, "%.6f", valid(lat[i], lon[i]) ? lat[i] : 0));
					lo.append(i > s ? "," : "").append(String.format(Locale.US, "%.6f", valid(lat[i], lon[i]) ? lon[i] : 0));
				}
				pause(200);
				Object answer = Json.parse(Web.text(Web.get(openMeteo + "/v1/elevation?latitude=" + la + "&longitude=" + lo)));
				if (Json.string(answer, "reason") != null)
					throw new IOException("Open-Meteo: " + Json.string(answer, "reason"));
				List<Object> values = Json.array(answer, "elevation");
				for (int i = s; i < e && i - s < values.size(); i++)
				{
					Object v = values.get(i - s);
					if (v instanceof Double && valid(lat[i], lon[i]))
						z[i] = (Double) v;
				}
				if (progress != null && !progress.done(e, lat.length))
					throw new IOException("cancelled");
			}
			return z;
		}
	};

	/** the sources, best first where they overlap */
	public static final List<ElevationSource>	ALL			= Collections.unmodifiableList(new ArrayList<ElevationSource>(
		Arrays.asList(USGS, AHN, IGN, EA, NORWAY, SPAIN, JAPAN, NZ_DEM, BW_DGM1, EU_DEM, SRTM, COPERNICUS)));

	/** @return the best source there: the finest that covers it */
	public static ElevationSource best(double lat, double lon)
	{
		for (ElevationSource source : ALL)
			if (source.covers(lat, lon))
				return source;
		return COPERNICUS;
	}

	/**
	 * metropolitan France's mainland, roughly (latitude, longitude, degrees): a little
	 * generous along the coasts, close along the borders
	 */
	private static final double[][]	FRANCE	= { { 51.09, 2.54 }, { 50.80, 3.10 }, { 50.33, 4.10 }, { 50.17, 4.82 }, { 49.80, 4.90 }, { 49.55, 5.80 }, { 49.47, 6.37 },
		{ 49.20, 6.75 }, { 49.05, 7.60 }, { 48.97, 8.23 }, { 48.60, 7.80 }, { 47.60, 7.59 }, { 47.45, 7.00 }, { 46.95, 6.45 },
		{ 46.45, 6.10 }, { 46.13, 5.96 }, { 46.17, 6.20 }, { 46.31, 6.24 }, { 46.42, 6.60 }, { 46.38, 6.80 }, { 46.10, 6.90 },
		{ 45.92, 7.04 }, { 45.60, 7.00 }, { 45.10, 6.80 }, { 44.90, 7.00 }, { 44.40, 6.90 }, { 44.15, 7.60 }, { 43.79, 7.53 },
		{ 43.20, 6.70 }, { 43.05, 5.90 }, { 43.35, 4.60 }, { 43.25, 3.40 }, { 42.43, 3.17 }, { 42.45, 2.00 }, { 42.70, 1.75 },
		{ 42.62, 1.40 }, { 42.85, 0.70 }, { 42.70, 0.00 }, { 42.95, -0.60 }, { 43.10, -1.40 }, { 43.35, -1.79 },
		{ 44.70, -1.30 }, { 46.20, -1.60 }, { 47.30, -2.60 }, { 47.80, -4.40 }, { 48.40, -4.90 }, { 48.80, -3.00 },
		{ 48.60, -1.60 }, { 49.70, -1.95 }, { 49.50, 0.10 }, { 50.10, 1.50 } };

	/**
	 * mainland Spain, roughly (latitude, longitude, degrees): a little generous along
	 * the coasts, close along the borders with Portugal and France (Andorra is left
	 * out in covers)
	 */
	private static final double[][]	SPAIN_MAINLAND	= { { 41.87, -8.90 }, { 42.90, -9.40 }, { 43.85, -7.70 }, { 43.65, -5.80 },
		{ 43.55, -3.80 }, { 43.42, -1.79 }, { 43.25, -1.40 }, { 42.95, -0.60 }, { 42.70, 0.00 }, { 42.85, 0.70 },
		{ 42.60, 1.40 }, { 42.45, 1.75 }, { 42.43, 2.00 }, { 42.45, 3.25 }, { 41.90, 3.35 }, { 41.10, 1.30 },
		{ 40.45, 0.65 }, { 39.50, -0.15 }, { 38.70, 0.35 }, { 37.55, -0.55 }, { 36.65, -2.10 }, { 36.65, -4.30 },
		{ 35.95, -5.65 }, { 36.45, -6.40 }, { 37.15, -7.42 }, { 37.60, -7.50 }, { 38.20, -7.00 }, { 38.80, -7.00 },
		{ 39.40, -7.30 }, { 39.70, -7.00 }, { 40.20, -6.90 }, { 41.00, -6.80 }, { 41.60, -6.20 }, { 41.95, -6.50 },
		{ 41.90, -7.20 }, { 42.15, -8.10 } };

	/**
	 * An ASCII grid (Esri's ArcGrid, as a coverage service sends it): its header
	 * (ncols, nrows, the lower left corner or center, cellsize or dx and dy,
	 * NODATA_value) and its rows of heights from the top
	 */
	static final class AsciiGrid
	{
		int		cols, rows;
		/** the lower left corner, and a cell's size across and up */
		double	x0, y0, dx, dy;
		double	noData	= Double.NaN;
		double[]	z;

		static AsciiGrid read(byte[] bytes) throws IOException
		{
			AsciiGrid g = new AsciiGrid();
			String[] tokens = Web.text(bytes).trim().split("\\s+");
			double xCenter = Double.NaN, yCenter = Double.NaN, x = Double.NaN, y = Double.NaN;
			int k = 0;
			try
			{
				while (k + 1 < tokens.length && Character.isLetter(tokens[k].charAt(0)))
				{
					String key = tokens[k].toLowerCase(Locale.ROOT);
					double value = Double.parseDouble(tokens[k + 1]);
					switch (key)
					{
					case "ncols":
						g.cols = (int) value;
						break;
					case "nrows":
						g.rows = (int) value;
						break;
					case "xllcorner":
						x = value;
						break;
					case "yllcorner":
						y = value;
						break;
					case "xllcenter":
						xCenter = value;
						break;
					case "yllcenter":
						yCenter = value;
						break;
					case "cellsize":
						g.dx = g.dy = value;
						break;
					case "dx":
						g.dx = value;
						break;
					case "dy":
						g.dy = value;
						break;
					case "nodata_value":
						g.noData = value;
						break;
					default:
						break;
					}
					k += 2;
				}
				if (g.cols <= 0 || g.rows <= 0 || !(g.dx > 0) || !(g.dy > 0))
					throw new IOException("not a grid");
				g.x0 = Double.isNaN(x) ? xCenter - g.dx / 2 : x;
				g.y0 = Double.isNaN(y) ? yCenter - g.dy / 2 : y;
				if (Double.isNaN(g.x0) || Double.isNaN(g.y0))
					throw new IOException("no corner");
				g.z = new double[g.cols * g.rows];
				for (int i = 0; i < g.z.length; i++)
				{
					double v = Double.parseDouble(tokens[k + i]);
					g.z[i] = v == g.noData ? Double.NaN : v;
				}
			}
			catch (NumberFormatException | ArrayIndexOutOfBoundsException ex)
			{
				throw new IOException("not an ASCII grid");
			}
			return g;
		}

		/** @return the height at x, y between the cells' centers (NaN off the grid or next to a cell without one) */
		double at(double x, double y)
		{
			// the cells' centers: columns from the left, rows from the top
			double c = (x - x0) / dx - 0.5, r = rows - 0.5 - (y - y0) / dy;
			if (c < -0.5 || r < -0.5 || c > cols - 0.5 || r > rows - 0.5)
				return Double.NaN;
			c = Math.max(0, Math.min(cols - 1, c));
			r = Math.max(0, Math.min(rows - 1, r));
			int c0 = Math.min((int) c, cols - 2 < 0 ? 0 : cols - 2), r0 = Math.min((int) r, rows - 2 < 0 ? 0 : rows - 2);
			int c1 = Math.min(c0 + 1, cols - 1), r1 = Math.min(r0 + 1, rows - 1);
			double fc = c - c0, fr = r - r0;
			double a = z[r0 * cols + c0], b = z[r0 * cols + c1], d = z[r1 * cols + c0], e = z[r1 * cols + c1];
			return (a * (1 - fc) + b * fc) * (1 - fr) + (d * (1 - fc) + e * fc) * fr;
		}
	}

	/** England, roughly (latitude, longitude, degrees): Wales and Scotland have their own surveys */
	private static final double[][]	ENGLAND	= { { 55.81, -2.03 }, { 55.60, -2.25 }, { 55.30, -2.70 }, { 55.05, -3.05 }, { 54.90, -3.60 },
		{ 54.50, -3.70 }, { 53.40, -3.20 }, { 53.25, -3.05 }, { 53.00, -2.75 }, { 52.75, -3.05 }, { 52.40, -3.00 }, { 52.10, -3.10 },
		{ 51.85, -2.70 }, { 51.60, -2.65 }, { 51.40, -3.30 }, { 51.20, -4.50 }, { 50.60, -5.80 }, { 49.85, -6.50 }, { 50.00, -5.00 },
		{ 50.50, -3.50 }, { 50.55, -1.00 }, { 50.70, 0.50 }, { 51.00, 1.50 }, { 51.40, 1.50 }, { 52.50, 1.90 }, { 53.00, 0.60 },
		{ 53.60, 0.20 }, { 54.50, -0.40 }, { 55.00, -1.30 }, { 55.81, -1.90 } };


	/** Mainland Norway, approximate outline for source selection (latitude, longitude). */
	private static final double[][]	NORWAY_MAINLAND	= {
		{ 57.85, 6.00 }, { 58.10, 6.20 }, { 58.35, 6.00 }, { 58.65, 6.30 },
		{ 59.00, 5.10 }, { 59.55, 5.00 }, { 60.10, 4.50 }, { 60.70, 4.60 },
		{ 61.20, 5.00 }, { 61.80, 4.70 }, { 62.40, 5.00 }, { 63.00, 5.00 },
		{ 63.70, 5.20 }, { 64.30, 6.00 }, { 65.00, 7.00 }, { 65.70, 9.00 },
		{ 66.30, 11.00 }, { 67.00, 13.00 }, { 67.60, 13.50 }, { 68.20, 13.50 },
		{ 68.80, 14.00 }, { 69.30, 15.00 }, { 69.80, 17.00 }, { 70.20, 19.00 },
		{ 70.70, 21.00 }, { 71.30, 25.00 }, { 71.15, 28.00 }, { 70.70, 30.00 },
		{ 70.10, 31.30 }, { 69.50, 30.00 }, { 68.90, 29.00 }, { 68.30, 28.50 },
		{ 67.80, 27.50 }, { 67.20, 26.00 }, { 66.60, 24.50 }, { 66.00, 23.50 },
		{ 65.30, 22.00 }, { 64.70, 21.00 }, { 64.00, 20.50 }, { 63.30, 19.00 },
		{ 62.70, 18.00 }, { 62.00, 17.00 }, { 61.30, 14.50 }, { 60.70, 13.00 },
		{ 60.00, 12.00 }, { 59.30, 11.00 }, { 58.70, 9.50 }, { 58.20, 8.50 },
		{ 57.85, 7.50 }
	};

	/** @return whether a place is inside a polygon of latitudes and longitudes */
	static boolean inside(double lat, double lon, double[][] polygon)
	{
		boolean in = false;
		for (int i = 0, j = polygon.length - 1; i < polygon.length; j = i++)
		{
			double[] a = polygon[i], b = polygon[j];
			if (a[0] > lat != b[0] > lat && lon < (b[1] - a[1]) * (lat - a[0]) / (b[0] - a[0]) + a[1])
				in = !in;
		}
		return in;
	}

	static boolean valid(double lat, double lon)
	{
		return Math.abs(lat) <= 90 && Math.abs(lon) <= 180;
	}

	private static long	lastCall;

	/** waits until ms have passed since the last call (the services ask for no more than so many a second) */
	static synchronized void pause(long ms) throws IOException
	{
		long wait = lastCall + ms - System.currentTimeMillis();
		if (wait > 0)
		{
			try
			{
				Thread.sleep(wait);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
				throw new IOException("cancelled");
			}
		}
		lastCall = System.currentTimeMillis();
	}

	/**
	 * Open Topo Data's free public API (api.opentopodata.org): at most 100 points a
	 * request and a request a second (and 1000 a day).
	 */
	static class OpenTopoData extends ElevationSource
	{
		private final String	dataset;

		OpenTopoData(String name, String credit, String dataset, double resolution, double spacing)
		{
			super(name, credit, resolution, spacing);
			this.dataset = dataset;
		}

		@Override
		public boolean covers(double lat, double lon)
		{
			return true;
		}

		@Override
		public double[] heights(double[] lat, double[] lon, EdgeHeights.Progress progress) throws IOException
		{
			double[] z = new double[lat.length];
			Arrays.fill(z, Double.NaN);
			for (int s = 0; s < lat.length; s += 100)
			{
				int e = Math.min(lat.length, s + 100);
				StringBuilder locations = new StringBuilder();
				for (int i = s; i < e; i++)
					locations.append(i > s ? "|" : "").append(
						String.format(Locale.US, "%.6f,%.6f", valid(lat[i], lon[i]) ? lat[i] : 0, valid(lat[i], lon[i]) ? lon[i] : 0));
				pause(1100);
				String url = openTopoData + "/v1/" + dataset + "?interpolation=bilinear&locations=" + URLEncoder.encode(locations.toString(), "UTF-8");
				byte[] bytes;
				try
				{
					bytes = Web.get(url);
				}
				catch (IOException ex)
				{
					if (ex.getMessage() != null && ex.getMessage().startsWith("HTTP 429"))
						throw new IOException("Open Topo Data's free API allows 1000 requests a day, and they're used up: try again tomorrow, or another source");
					throw ex;
				}
				Object answer = Json.parse(Web.text(bytes));
				if (!"OK".equals(Json.string(answer, "status")))
					throw new IOException("Open Topo Data: " + (Json.string(answer, "error") != null ? Json.string(answer, "error") : Json.string(answer, "status")));
				List<Object> results = Json.array(answer, "results");
				for (int i = s; i < e && i - s < results.size(); i++)
				{
					double v = Json.number(results.get(i - s), "elevation");
					if (!Double.isNaN(v) && valid(lat[i], lon[i]))
						z[i] = v;
				}
				if (progress != null && !progress.done(e, lat.length))
					throw new IOException("cancelled");
			}
			return z;
		}
	}
}
