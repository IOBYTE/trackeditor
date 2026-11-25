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

	public static final ElevationSource			NZ_DEM		= new OpenTopoData("NZ DEM, 8 m (New Zealand)",
		"LINZ NZ 8m DEM (CC BY 4.0) via Open Topo Data", "nzdem8m", 8, 4)
	{
		@Override
		public boolean covers(double lat, double lon)
		{
			return lat >= -48 && lat <= -34 && lon >= 166 && lon <= 179;
		}
	};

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
		Arrays.asList(USGS, AHN, NZ_DEM, EU_DEM, SRTM, COPERNICUS)));

	/** @return the best source there: the finest that covers it */
	public static ElevationSource best(double lat, double lon)
	{
		for (ElevationSource source : ALL)
			if (source.covers(lat, lon))
				return source;
		return COPERNICUS;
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
