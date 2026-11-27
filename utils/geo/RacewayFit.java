package utils.geo;

/**
 * Places a line given in meters east and north of a point on the earth (the
 * raceway's own line, RacewayLoop) back on the earth: an equirectangular frame,
 * fine over a few km.
 */
public final class RacewayFit
{
	/** the WGS84 equator radius: meters per degree of latitude is this times pi / 180 */
	public static final double	EARTH_RADIUS	= 6378137;

	/** the local map frame's origin, degrees */
	public final double			lat0, lon0;
	/** meters per degree east and north */
	public final double			kx, ky;

	private RacewayFit(double lat0, double lon0)
	{
		this.lat0 = lat0;
		this.lon0 = lon0;
		this.kx = EARTH_RADIUS * Math.cos(Math.toRadians(lat0)) * Math.PI / 180;
		this.ky = EARTH_RADIUS * Math.PI / 180;
	}

	/**
	 * @return the placing of a line that's already where it is on the earth, in
	 *         meters east and north of (lat0, lon0): the raceway's own line
	 *         (RacewayLoop), which needs no fitting
	 */
	public static RacewayFit exact(double lat0, double lon0)
	{
		return new RacewayFit(lat0, lon0);
	}

	/** @return x, y in the map frame (m east and north) of a point of the line: the same */
	public double[] toMap(double x, double y)
	{
		return new double[] { x, y };
	}

	/** @return latitude and longitude (degrees) of a point of the line */
	public double[] toLatLon(double x, double y)
	{
		return mapToLatLon(x, y);
	}

	/** @return latitude and longitude (degrees) of a point in the map frame (m east and north) */
	public double[] mapToLatLon(double mx, double my)
	{
		return new double[] { lat0 + my / ky, lon0 + mx / kx };
	}

	/** @return the bearing (degrees clockwise from north) of the line's x axis: east */
	public double xAxisBearing()
	{
		return 90;
	}

	/**
	 * @return where the line's first point is on the earth, as TrackFitter.importData
	 *         takes it: latitude, longitude, x, y, heading (NaN) and the x axis's
	 *         bearing
	 */
	public double[] start(double[] x, double[] y)
	{
		double[] ll = toLatLon(x[0], y[0]);
		return new double[] { ll[0], ll[1], x[0], y[0], Double.NaN, xAxisBearing() };
	}
}
