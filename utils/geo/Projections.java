package utils.geo;

/**
 * Map projections, without any of the editor's window code: the elevation
 * sources use these, and the track checker reaches them (utils.check.ImportGuard).
 * Imagery has the same, for its pictures.
 */
public final class Projections
{
	/** the WGS84 sphere Web Mercator uses, m */
	public static final double	R	= 6378137;

	private Projections()
	{
	}

	/** a map projection: latitude and longitude (degrees) to x, y (m, or degrees) */
	public interface Projection
	{
		double[] project(double lat, double lon);
	}

	public static final Projection	WEB_MERCATOR	= (lat, lon) -> {
		double phi = Math.toRadians(Math.max(-85.0511, Math.min(85.0511, lat)));
		return new double[] { R * Math.toRadians(lon), R * Math.log(Math.tan(Math.PI / 4 + phi / 2)) };
	};

	/**
	 * ETRS89 Lambert azimuthal equal-area for Europe (EPSG:3035), as Snyder has it on
	 * the ellipsoid (GRS80, centered at 52 N 10 E, false easting 4321000, northing
	 * 3210000): x is easting, y northing, m. ETRS89 and WGS84 differ by well under a
	 * meter's worth here, so latitude and longitude are taken as either.
	 */
	public static final Projection	LAEA_EUROPE	= laea(52, 10, 4321000, 3210000);

	private static Projection laea(double lat0deg, double lon0deg, final double falseEast, final double falseNorth)
	{
		final double a = 6378137, f = 1 / 298.257222101, e2 = f * (2 - f), e = Math.sqrt(e2);
		final double lat0 = Math.toRadians(lat0deg), lon0 = Math.toRadians(lon0deg);
		final double qp = q(Math.PI / 2, e, e2), rq = a * Math.sqrt(qp / 2);
		final double beta0 = Math.asin(q(lat0, e, e2) / qp);
		final double d = a * (Math.cos(lat0) / Math.sqrt(1 - e2 * Math.sin(lat0) * Math.sin(lat0))) / (rq * Math.cos(beta0));
		return (lat, lon) -> {
			double beta = Math.asin(q(Math.toRadians(lat), e, e2) / qp), dl = Math.toRadians(lon) - lon0;
			double b = rq * Math.sqrt(2 / (1 + Math.sin(beta0) * Math.sin(beta) + Math.cos(beta0) * Math.cos(beta) * Math.cos(dl)));
			return new double[] { falseEast + b * d * Math.cos(beta) * Math.sin(dl),
				falseNorth + (b / d) * (Math.cos(beta0) * Math.sin(beta) - Math.sin(beta0) * Math.cos(beta) * Math.cos(dl)) };
		};
	}

	/** Snyder's q for the authalic latitude */
	private static double q(double phi, double e, double e2)
	{
		double s = Math.sin(phi);
		return (1 - e2) * (s / (1 - e2 * s * s) - 1 / (2 * e) * Math.log((1 - e * s) / (1 + e * s)));
	}

	/** @return UTM (WGS84) in a zone, north or south, as Snyder has Transverse Mercator */
	public static Projection utm(int zone, boolean south)
	{
		final double a = R, f = 1 / 298.257223563, e2 = f * (2 - f), ep2 = e2 / (1 - e2), k0 = 0.9996;
		final double lon0 = Math.toRadians(zone * 6 - 183);
		return (lat, lon) -> {
			double phi = Math.toRadians(lat), lam = Math.toRadians(lon);
			double sin = Math.sin(phi), cos = Math.cos(phi), tan = Math.tan(phi);
			double n = a / Math.sqrt(1 - e2 * sin * sin);
			double t = tan * tan, c = ep2 * cos * cos, A = cos * (lam - lon0);
			double m = a * ((1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2 * e2 * e2 / 256) * phi
				- (3 * e2 / 8 + 3 * e2 * e2 / 32 + 45 * e2 * e2 * e2 / 1024) * Math.sin(2 * phi)
				+ (15 * e2 * e2 / 256 + 45 * e2 * e2 * e2 / 1024) * Math.sin(4 * phi) - (35 * e2 * e2 * e2 / 3072) * Math.sin(6 * phi));
			double x = k0 * n * (A + (1 - t + c) * A * A * A / 6 + (5 - 18 * t + t * t + 72 * c - 58 * ep2) * Math.pow(A, 5) / 120) + 500000;
			double y = k0 * (m + n * tan * (A * A / 2 + (5 - t + 9 * c + 4 * c * c) * Math.pow(A, 4) / 24
				+ (61 - 58 * t + t * t + 600 * c - 330 * ep2) * Math.pow(A, 6) / 720));
			return new double[] { x, south ? y + 10000000 : y };
		};
	}

	/**
	 * @return Transverse Mercator on the GRS80 ellipsoid (ETRS89, which GPS's WGS84
	 *         matches to well under a meter in Europe), as Snyder has it, with its
	 *         origin at lat0, lon0 (degrees), scale k0 there, and false easting and
	 *         northing (m): Portugal's PT-TM06 (EPSG:3763) is tm(39.66825833, -8.13310833, 1, 0, 0)
	 */
	public static Projection tm(double lat0deg, double lon0deg, final double k0, final double falseEast, final double falseNorth)
	{
		final double a = 6378137, f = 1 / 298.257222101, e2 = f * (2 - f), ep2 = e2 / (1 - e2);
		final double lon0 = Math.toRadians(lon0deg), m0 = meridian(Math.toRadians(lat0deg), a, e2);
		return (lat, lon) -> {
			double phi = Math.toRadians(lat), lam = Math.toRadians(lon);
			double sin = Math.sin(phi), cos = Math.cos(phi), tan = Math.tan(phi);
			double n = a / Math.sqrt(1 - e2 * sin * sin);
			double t = tan * tan, c = ep2 * cos * cos, A = cos * (lam - lon0);
			double x = k0 * n * (A + (1 - t + c) * A * A * A / 6 + (5 - 18 * t + t * t + 72 * c - 58 * ep2) * Math.pow(A, 5) / 120);
			double y = k0 * (meridian(phi, a, e2) - m0 + n * tan * (A * A / 2 + (5 - t + 9 * c + 4 * c * c) * Math.pow(A, 4) / 24
				+ (61 - 58 * t + t * t + 600 * c - 330 * ep2) * Math.pow(A, 6) / 720));
			return new double[] { falseEast + x, falseNorth + y };
		};
	}

	/** @return the distance along the meridian from the equator to latitude phi (radians), m */
	private static double meridian(double phi, double a, double e2)
	{
		return a * ((1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2 * e2 * e2 / 256) * phi
			- (3 * e2 / 8 + 3 * e2 * e2 / 32 + 45 * e2 * e2 * e2 / 1024) * Math.sin(2 * phi)
			+ (15 * e2 * e2 / 256 + 45 * e2 * e2 * e2 / 1024) * Math.sin(4 * phi) - (35 * e2 * e2 * e2 / 3072) * Math.sin(6 * phi));
	}
}
