package utils.geo;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The smoothing splines an OpenStreetMap import made (the import setting "Splines
 * through OpenStreetMap's points"): the track's center line and the edges of its
 * surface's outline, kept in the track's source folder (SAVED) so Import features
 * uses the same curves: each a SmoothingSpline.Curve, its knots' positions and
 * second derivatives, so read again it's exactly the curve the import used. Their
 * points are meters east and north of a reference (lat0, lon0, as RacewayLoop's);
 * inFrame gives them in an editor's frame. The game doesn't read the file.
 */
public final class RacewaySplines
{
	/** the file in the track's source folder */
	public static final String					SAVED	= "osm_splines.json";

	/** the reference the points are east and north of */
	public final double							lat0, lon0;
	/** how far the splines may be from OpenStreetMap's points, m */
	public final double							tolerance;
	/** when OpenStreetMap's data they're from was (UTC), or null when not known */
	public final String							osm;
	/** the center line, or null when there's none */
	public final SmoothingSpline.Curve			centre;
	/** the outline's edges (none when OpenStreetMap has no outline there) */
	public final List<SmoothingSpline.Curve>	edges;

	public RacewaySplines(double lat0, double lon0, double tolerance, String osm, SmoothingSpline.Curve centre, List<SmoothingSpline.Curve> edges)
	{
		this.lat0 = lat0;
		this.lon0 = lon0;
		this.tolerance = tolerance;
		this.osm = osm;
		this.centre = centre;
		this.edges = edges == null ? new ArrayList<SmoothingSpline.Curve>() : edges;
	}

	/** @return the loop's splines, or null when it was built without them */
	public static RacewaySplines of(RacewayLoop loop, String osm)
	{
		if (loop == null || loop.splineTolerance() <= 0)
			return null;
		return new RacewaySplines(loop.lat0, loop.lon0, loop.splineTolerance(), osm, loop.centreSpline(), loop.edgeSplines());
	}

	/** Writes the splines to file. */
	public void write(File file) throws IOException
	{
		StringBuilder b = new StringBuilder();
		b.append("{\"what\":\"The smoothing splines of an OpenStreetMap import: cubic splines, each piece's knots' parameters (t, m along OpenStreetMap's line), "
			+ "positions (x east, y north of lat0, lon0, m) and second derivatives (ddx, ddy)\",\n");
		b.append("\"lat0\":").append(Double.toString(lat0)).append(",\"lon0\":").append(Double.toString(lon0)).append(",\"tolerance\":").append(Double.toString(tolerance)).append(',');
		b.append("\"osm\":").append(osm == null ? "null" : "\"" + osm.replace("\\", "\\\\").replace("\"", "\\\"") + "\"").append(",\n");
		b.append("\"centre\":").append(centre == null ? "null" : centre.toJson()).append(",\n\"edges\":[");
		for (int i = 0; i < edges.size(); i++)
			b.append(i == 0 ? "" : ",\n").append(edges.get(i).toJson());
		b.append("]}\n");
		Files.write(file.toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
	}

	/** @return the splines in file, or null when there's no file */
	public static RacewaySplines read(File file) throws IOException
	{
		if (file == null || !file.isFile())
			return null;
		Object json = Json.parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
		try
		{
			Object c = json instanceof java.util.Map ? ((java.util.Map<?, ?>) json).get("centre") : null;
			SmoothingSpline.Curve centre = c == null ? null : SmoothingSpline.Curve.read(c);
			List<SmoothingSpline.Curve> edges = new ArrayList<SmoothingSpline.Curve>();
			for (Object e : Json.array(json, "edges"))
				edges.add(SmoothingSpline.Curve.read(e));
			double lat0 = Json.number(json, "lat0"), lon0 = Json.number(json, "lon0"), tolerance = Json.number(json, "tolerance");
			if (Double.isNaN(lat0) || Double.isNaN(lon0))
				throw new IOException("no lat0, lon0");
			return new RacewaySplines(lat0, lon0, tolerance, Json.string(json, "osm"), centre, edges);
		}
		catch (RuntimeException e)
		{
			throw new IOException("not the splines' file: " + e, e);
		}
	}

	/**
	 * @return the splines in an editor's frame (Imagery.Frame: meters along the track's
	 *         georeference's heading and across it), exactly: from one frame to the other
	 *         is a turn, a move and a slight scaling, which a cubic spline goes through as
	 *         it is (its lat0 and lon0 still the reference the file's points are from)
	 */
	public RacewaySplines inFrame(Imagery.Frame frame)
	{
		double ky = RacewayFit.EARTH_RADIUS * Math.PI / 180, kx = ky * Math.cos(Math.toRadians(lat0));
		// east and north of the reference to the frame's: east scaled (its kx), then turned to the heading
		double[] o = frame.xy(lat0, lon0);
		double r = frame.kx / kx;
		double a = r * frame.sinH, b = frame.cosH, c = -r * frame.cosH, d = frame.sinH;
		List<SmoothingSpline.Curve> moved = new ArrayList<SmoothingSpline.Curve>();
		for (SmoothingSpline.Curve curve : edges)
			moved.add(curve.transformed(a, b, c, d, o[0], o[1]));
		return new RacewaySplines(lat0, lon0, tolerance, osm, centre == null ? null : centre.transformed(a, b, c, d, o[0], o[1]), moved);
	}
}
