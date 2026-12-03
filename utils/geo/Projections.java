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
}
