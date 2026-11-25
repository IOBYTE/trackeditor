package utils.geo;

/**
 * The Netherlands' grid, RD New (EPSG:28992), from WGS84 latitude and longitude:
 * the approximation formulas of Schreutelkamp and Strang van Hees, good to
 * about a meter over the country (the exact transformation, RDNAPTRANS, needs
 * correction grids). Enough to find a track in the AHN, whose track was placed
 * from OpenStreetMap about as closely.
 */
public final class RdNew
{
	private static final double		LAT0	= 52.15517440, LON0 = 5.38720621, X0 = 155000, Y0 = 463000;
	/** x = X0 + sum of R[p][q] dPhi^p dLam^q, with dPhi and dLam in 10000 seconds of arc */
	private static final double[][]	R		= { { 0, 190094.945, -0.008, -32.391, 0 }, { -0.705, -11832.228, 0, -0.608, 0 }, { 0, -114.221, 0, 0.148, 0 },
		{ 0, -2.340, 0, 0, 0 } };
	private static final double[][]	S		= { { 0, 0.433, 3638.893, 0, 0.092 }, { 309056.544, -0.032, -157.984, 0, -0.054 }, { 73.077, 0, -6.439, 0, 0 },
		{ 59.788, 0, 0, 0, 0 } };

	private RdNew()
	{
	}

	/** @return x, y in RD New (m) of a place given as latitude and longitude, degrees */
	public static double[] fromLatLon(double lat, double lon)
	{
		double dPhi = 0.36 * (lat - LAT0), dLam = 0.36 * (lon - LON0);
		double x = X0, y = Y0;
		double pp = 1;
		for (int p = 0; p < 4; p++)
		{
			double qq = 1;
			for (int q = 0; q < 5; q++)
			{
				x += R[p][q] * pp * qq;
				y += S[p][q] * pp * qq;
				qq *= dLam;
			}
			pp *= dPhi;
		}
		return new double[] { x, y };
	}
}
