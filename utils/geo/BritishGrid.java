package utils.geo;

/**
 * Great Britain's National Grid (OSGB36, EPSG:27700) from WGS84 latitude and
 * longitude: a Helmert shift to the Airy 1830 ellipsoid, then Ordnance Survey's
 * transverse Mercator formulas. Good to a few meters (the exact transformation,
 * OSTN15, needs a correction grid), about as close as OpenStreetMap places a
 * track.
 */
public final class BritishGrid
{
	/** the Airy 1830 ellipsoid, and the grid's projection */
	private static final double	A		= 6377563.396, B = 6356256.909, F0 = 0.9996012717;
	private static final double	LAT0	= Math.toRadians(49), LON0 = Math.toRadians(-2), E0 = 400000, N0 = -100000;
	/** WGS84 to OSGB36: shifts, m; scale, ppm; rotations, seconds of arc */
	private static final double	TX		= -446.448, TY = 125.157, TZ = -542.060, S = 20.4894, RX = -0.1502, RY = -0.2470, RZ = -0.8421;

	private BritishGrid()
	{
	}

	/** @return easting and northing (m) of a place given as latitude and longitude, degrees */
	public static double[] fromLatLon(double lat, double lon)
	{
		// WGS84 to cartesian
		double phi = Math.toRadians(lat), lam = Math.toRadians(lon);
		double a = 6378137, b = 6356752.314245, e2 = 1 - b * b / (a * a);
		double nu = a / Math.sqrt(1 - e2 * Math.sin(phi) * Math.sin(phi));
		double x = nu * Math.cos(phi) * Math.cos(lam), y = nu * Math.cos(phi) * Math.sin(lam), z = (1 - e2) * nu * Math.sin(phi);

		// the Helmert shift
		double s = S * 1e-6, rx = Math.toRadians(RX / 3600), ry = Math.toRadians(RY / 3600), rz = Math.toRadians(RZ / 3600);
		double x2 = TX + (1 + s) * x - rz * y + ry * z;
		double y2 = TY + rz * x + (1 + s) * y - rx * z;
		double z2 = TZ - ry * x + rx * y + (1 + s) * z;

		// cartesian to Airy latitude and longitude
		double ea2 = 1 - B * B / (A * A), p = Math.sqrt(x2 * x2 + y2 * y2);
		phi = Math.atan2(z2, p * (1 - ea2));
		for (int i = 0; i < 10; i++)
		{
			double n = A / Math.sqrt(1 - ea2 * Math.sin(phi) * Math.sin(phi));
			phi = Math.atan2(z2 + ea2 * n * Math.sin(phi), p);
		}
		lam = Math.atan2(y2, x2);

		// transverse Mercator
		double n = (A - B) / (A + B), n2 = n * n, n3 = n2 * n;
		double sin = Math.sin(phi), cos = Math.cos(phi), tan = Math.tan(phi);
		double v = A * F0 / Math.sqrt(1 - ea2 * sin * sin);
		double rho = A * F0 * (1 - ea2) / Math.pow(1 - ea2 * sin * sin, 1.5);
		double eta2 = v / rho - 1;
		double dp = phi - LAT0, sp = phi + LAT0;
		double m = B * F0 * ((1 + n + 1.25 * n2 + 1.25 * n3) * dp - (3 * n + 3 * n2 + 21.0 / 8 * n3) * Math.sin(dp) * Math.cos(sp)
			+ (15.0 / 8 * n2 + 15.0 / 8 * n3) * Math.sin(2 * dp) * Math.cos(2 * sp) - 35.0 / 24 * n3 * Math.sin(3 * dp) * Math.cos(3 * sp));
		double cos3 = cos * cos * cos, cos5 = cos3 * cos * cos, tan2 = tan * tan, tan4 = tan2 * tan2;
		double i1 = m + N0, i2 = v / 2 * sin * cos, i3 = v / 24 * sin * cos3 * (5 - tan2 + 9 * eta2);
		double i3a = v / 720 * sin * cos5 * (61 - 58 * tan2 + tan4);
		double i4 = v * cos, i5 = v / 6 * cos3 * (v / rho - tan2), i6 = v / 120 * cos5 * (5 - 18 * tan2 + tan4 + 14 * eta2 - 58 * tan2 * eta2);
		double dl = lam - LON0, dl2 = dl * dl;
		double north = i1 + i2 * dl2 + i3 * dl2 * dl2 + i3a * dl2 * dl2 * dl2;
		double east = E0 + i4 * dl + i5 * dl2 * dl + i6 * dl2 * dl2 * dl;
		return new double[] { east, north };
	}
}
