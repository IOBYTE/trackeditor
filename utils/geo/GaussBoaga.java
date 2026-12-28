package utils.geo;

/**
 * Italy's Gauss-Boaga grid, west zone (Monte Mario / Italy zone 1, EPSG:3003),
 * from WGS84 latitude and longitude: a Helmert shift to the Monte Mario datum
 * (International 1924 ellipsoid), the inverse of EPSG's "Monte Mario to WGS 84 (4)"
 * (1660, mainland Italy, good to about 4 m), then transverse Mercator as Snyder has
 * it (central meridian 9 E, scale 0.9996, false easting 1500000 m). Regione
 * Lombardia keeps its orthophotos in it: asked for in Web Mercator, its server
 * moves them across datums without a shift, tens of meters off.
 */
public final class GaussBoaga
{
	/** the International 1924 ellipsoid */
	private static final double	A		= 6378388, F = 1 / 297.0;
	private static final double	LON0	= Math.toRadians(9), K0 = 0.9996, E0 = 1500000;
	/**
	 * Monte Mario to WGS84 (position vector): shifts, m; rotations, seconds of arc;
	 * scale, ppm. WGS84 to Monte Mario is the same with every sign turned round,
	 * which is close enough for parameters this small.
	 */
	private static final double	TX		= -104.1, TY = -49.1, TZ = -9.9, RX = 0.971, RY = -2.917, RZ = 0.714, S = -11.68;

	private GaussBoaga()
	{
	}

	/** @return easting and northing (m) of a place given as WGS84 latitude and longitude, degrees */
	public static double[] fromLatLon(double lat, double lon)
	{
		// WGS84 to cartesian
		double phi = Math.toRadians(lat), lam = Math.toRadians(lon);
		double a = 6378137, f = 1 / 298.257223563, e2 = f * (2 - f);
		double nu = a / Math.sqrt(1 - e2 * Math.sin(phi) * Math.sin(phi));
		double x = nu * Math.cos(phi) * Math.cos(lam), y = nu * Math.cos(phi) * Math.sin(lam), z = (1 - e2) * nu * Math.sin(phi);

		// the Helmert shift, WGS84 to Monte Mario
		double s = -S * 1e-6, rx = -Math.toRadians(RX / 3600), ry = -Math.toRadians(RY / 3600), rz = -Math.toRadians(RZ / 3600);
		double x2 = -TX + (1 + s) * (x - rz * y + ry * z);
		double y2 = -TY + (1 + s) * (rz * x + y - rx * z);
		double z2 = -TZ + (1 + s) * (-ry * x + rx * y + z);

		// cartesian to International 1924 latitude and longitude
		double ei2 = F * (2 - F), p = Math.sqrt(x2 * x2 + y2 * y2);
		phi = Math.atan2(z2, p * (1 - ei2));
		for (int i = 0; i < 10; i++)
		{
			double n = A / Math.sqrt(1 - ei2 * Math.sin(phi) * Math.sin(phi));
			phi = Math.atan2(z2 + ei2 * n * Math.sin(phi), p);
		}
		lam = Math.atan2(y2, x2);

		// transverse Mercator (Snyder)
		double ep2 = ei2 / (1 - ei2);
		double sin = Math.sin(phi), cos = Math.cos(phi), tan = Math.tan(phi);
		double n = A / Math.sqrt(1 - ei2 * sin * sin);
		double t = tan * tan, c = ep2 * cos * cos, al = cos * (lam - LON0);
		double m = A * ((1 - ei2 / 4 - 3 * ei2 * ei2 / 64 - 5 * ei2 * ei2 * ei2 / 256) * phi
			- (3 * ei2 / 8 + 3 * ei2 * ei2 / 32 + 45 * ei2 * ei2 * ei2 / 1024) * Math.sin(2 * phi)
			+ (15 * ei2 * ei2 / 256 + 45 * ei2 * ei2 * ei2 / 1024) * Math.sin(4 * phi) - (35 * ei2 * ei2 * ei2 / 3072) * Math.sin(6 * phi));
		double east = E0 + K0 * n * (al + (1 - t + c) * al * al * al / 6 + (5 - 18 * t + t * t + 72 * c - 58 * ep2) * Math.pow(al, 5) / 120);
		double north = K0 * (m + n * tan * (al * al / 2 + (5 - t + 9 * c + 4 * c * c) * Math.pow(al, 4) / 24
			+ (61 - 58 * t + t * t + 600 * c - 330 * ep2) * Math.pow(al, 6) / 720));
		return new double[] { east, north };
	}
}
