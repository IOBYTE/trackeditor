package utils.geo;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import utils.circuit.Georeference;

/**
 * The road's edges as OpenStreetMap gives them (its center line, half its width
 * out each side), from the CSV the OSM import keeps in the track's source folder
 * (EdgeHeights.writeBounds): for drawing over the track, to see where the
 * segments leave them.
 */
public final class RoadEdges
{
	private RoadEdges()
	{
	}

	/** the header line with where the edges' frame is on the earth */
	private static final Pattern	START	= Pattern.compile(
		"#\\s*Start:\\s*(-?[0-9.]+),\\s*(-?[0-9.]+)\\s+at x\\s+(-?[0-9.]+),\\s*y\\s+(-?[0-9.]+).*?x axis\\s+(-?[0-9.]+)\\s*deg");

	/**
	 * @return the right and left edges, in the editor's frame for the georeference
	 *         (x, y, m), each a closed line; null when the file isn't there, has no
	 *         start in its header, or the track has no georeference
	 */
	public static double[][][] load(File csv, Georeference geo) throws IOException
	{
		if (csv == null || !csv.isFile() || geo == null || Double.isNaN(geo.getLatitude()) || Double.isNaN(geo.getLongitude()))
			return null;
		Imagery.Frame frame = new Imagery.Frame(geo.getLatitude(), geo.getLongitude(), geo.getHeading());
		List<double[]> right = new ArrayList<double[]>(), left = new ArrayList<double[]>();
		double lat0 = Double.NaN, lon0 = Double.NaN, kx = Double.NaN, ky = RacewayFit.EARTH_RADIUS * Math.PI / 180, axis = 90;
		BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(csv), StandardCharsets.UTF_8));
		try
		{
			String line;
			while ((line = in.readLine()) != null)
			{
				line = line.trim();
				if (line.startsWith("#"))
				{
					Matcher m = START.matcher(line);
					if (m.find())
					{
						double slat = Double.parseDouble(m.group(1)), slon = Double.parseDouble(m.group(2));
						double sx = Double.parseDouble(m.group(3)), sy = Double.parseDouble(m.group(4));
						axis = Double.parseDouble(m.group(5));
						// the frame's x, y turned to east, north (the x axis axis degrees from north)
						double[] en = eastNorth(sx, sy, axis);
						lat0 = slat - en[1] / ky;
						kx = RacewayFit.EARTH_RADIUS * Math.cos(Math.toRadians(lat0)) * Math.PI / 180;
						lon0 = slon - en[0] / kx;
					}
					continue;
				}
				if (Double.isNaN(lat0))
					continue;
				String[] f = line.split(",");
				if (f.length < 6)
					continue;
				try
				{
					right.add(xy(frame, Double.parseDouble(f[0]), Double.parseDouble(f[1]), axis, lat0, lon0, kx, ky));
					left.add(xy(frame, Double.parseDouble(f[3]), Double.parseDouble(f[4]), axis, lat0, lon0, kx, ky));
				}
				catch (NumberFormatException e)
				{
					// the column names
				}
			}
		}
		finally
		{
			in.close();
		}
		if (right.size() < 2)
			return null;
		return new double[][][] { right.toArray(new double[0][]), left.toArray(new double[0][]) };
	}

	private static double[] eastNorth(double x, double y, double axis)
	{
		// x along the axis (axis degrees clockwise from north), y 90 degrees anticlockwise from it
		double a = Math.toRadians(axis);
		return new double[] { x * Math.sin(a) - y * Math.cos(a), x * Math.cos(a) + y * Math.sin(a) };
	}

	private static double[] xy(Imagery.Frame frame, double x, double y, double axis, double lat0, double lon0, double kx, double ky)
	{
		double[] en = eastNorth(x, y, axis);
		return frame.xy(lat0 + en[1] / ky, lon0 + en[0] / kx);
	}
}
