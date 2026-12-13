package utils;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import utils.geo.Json;
import utils.geo.SmoothingSpline;

/**
 * What an OpenStreetMap import fitted the track to, kept in the track's source
 * folder (SAVED) so the track can be fitted again later exactly as it was (Import
 * features, for segments ending where the barriers end, or the corners whose sides
 * are zipped fitted another way), after the import dialog has closed and the
 * project has been saved and opened again: the fitter's data (the center line's
 * points, widths and heights every 2 m), its settings, where the track starts on
 * the earth, how the data runs along the center line's spline (RacewaySplines),
 * where the fitted track's segments start along the track and along the data, and
 * the segment ends and zipped stretches fitted to before. The game doesn't read it.
 */
public final class ImportRecord
{
	/** the file in the track's source folder */
	public static final String	SAVED	= "osm_import.json";

	/** the fitter's data: x, y, right and left half widths, left and right heights (TrackFitter.importData) */
	public double[][]			data;
	/** where the data starts on the earth (TrackFitter.importData's start), or null */
	public double[]				start;
	/** the fitter's settings, by name (TrackFitter.Options' fields) */
	public Map<String, Object>	options	= new java.util.LinkedHashMap<String, Object>();
	/** how far along the center line's spline each of the data's points is, from the first, and the lap's length; null without a spline */
	public double[]				along;
	public double				total;
	/** where on the spline the data's first point is, m, and whether the data runs the other way round it */
	public double				from;
	public boolean				reverse;
	/** whether the widths were measured from the fitted center line to the outline's edge splines (TrackFitter.Options.edges: RacewaySplines.edges) */
	public boolean				edges;
	/** where the fitted track's segments start, m along the track as built, and along the data (TrackFitter.Result.startsAlong), the lap last */
	public double[]				trackStarts, dataStarts;
	/** the segment ends fitted to, m along the data (TrackFitter.Options.breaks) */
	public final List<Double>	breaks	= new ArrayList<Double>();
	/** the zipped stretches fitted to, from and to, m along the data (TrackFitter.Options.zipped) */
	public final List<double[]>	zipped	= new ArrayList<double[]>();

	/** the options not kept: what each fit is given (the curves, the segment ends and zipped stretches) */
	private static final java.util.Set<String>	PER_FIT	= new java.util.HashSet<String>(java.util.Arrays.asList("centre", "edges", "breaks", "zipped"));

	/**
	 * @param centre the center line's curve the data's points are on, or null
	 * @return the record of a fit's data and settings
	 */
	public static ImportRecord of(double[][] data, double[] start, TrackFitter.Options options, TrackFitter.CentreLine centre, double from, boolean reverse)
	{
		ImportRecord r = new ImportRecord();
		r.data = new double[data.length][];
		for (int i = 0; i < data.length; i++)
			r.data[i] = data[i] == null ? null : data[i].clone();
		r.start = start == null ? null : start.clone();
		for (Field f : TrackFitter.Options.class.getFields())
		{
			if (Modifier.isStatic(f.getModifiers()) || PER_FIT.contains(f.getName()))
				continue;
			try
			{
				Object v = f.get(options);
				r.options.put(f.getName(), v instanceof double[] ? ((double[]) v).clone() : v instanceof Enum ? ((Enum<?>) v).name() : v);
			}
			catch (IllegalAccessException e)
			{
				throw new IllegalStateException(e);
			}
		}
		r.edges = options.edges != null;
		if (centre != null)
		{
			r.along = centre.dataAlong();
			r.total = centre.length();
			r.from = from;
			r.reverse = reverse;
		}
		return r;
	}

	/** @return the fitter's settings as kept (the curve, segment ends and zipped stretches not set) */
	public TrackFitter.Options options()
	{
		TrackFitter.Options o = new TrackFitter.Options();
		for (Map.Entry<String, Object> e : options.entrySet())
		{
			try
			{
				Field f = TrackFitter.Options.class.getField(e.getKey());
				Object v = e.getValue();
				Class<?> t = f.getType();
				if (t == double.class)
					f.setDouble(o, ((Number) v).doubleValue());
				else if (t == int.class)
					f.setInt(o, ((Number) v).intValue());
				else if (t == boolean.class)
					f.setBoolean(o, Boolean.TRUE.equals(v));
				else if (t.isEnum())
					f.set(o, enumValue(t, (String) v));
				else if (t == double[].class)
					f.set(o, v == null ? null : v instanceof double[] ? ((double[]) v).clone() : doubles(v));
			}
			catch (NoSuchFieldException | IllegalAccessException | RuntimeException ignored)
			{
				// a setting this editor hasn't (a newer one's), or no longer has: its default
			}
		}
		return o;
	}

	@SuppressWarnings({ "unchecked", "rawtypes" })
	private static Object enumValue(Class<?> type, String name)
	{
		return Enum.valueOf((Class<Enum>) type, name);
	}

	/**
	 * @param curve the center line's spline (RacewaySplines.centre, in the data's frame)
	 * @return the center line as the fitter's data has it: from the data's first
	 *         point, the way it runs; null without one
	 */
	public TrackFitter.CentreLine centre(final SmoothingSpline.Curve curve)
	{
		if (curve == null || along == null)
			return null;
		final double[] data = along.clone();
		final double lap = total, first = from;
		final boolean back = reverse;
		return new TrackFitter.CentreLine()
		{
			private double on(double s)
			{
				return back ? first - s : first + s;
			}

			public double length()
			{
				return lap;
			}

			public double[] at(double s)
			{
				return curve.at(on(s));
			}

			public double[] tangent(double s)
			{
				double[] t = curve.tangent(on(s));
				return back ? new double[] { -t[0], -t[1] } : t;
			}

			public double[] dataAlong()
			{
				return data.clone();
			}
		};
	}

	/** Keeps where the fitted track's segments start, along the track as built and along the data. */
	public void setFit(double[] trackStarts, double[] dataStarts)
	{
		this.trackStarts = trackStarts.clone();
		this.dataStarts = dataStarts.clone();
	}

	/**
	 * @param along m along the track as built (its segments may since have been split,
	 *            which doesn't move it)
	 * @return how far along the data that is: between its fitted segment's ends
	 */
	public double dataAlong(double along)
	{
		int n = trackStarts.length - 1;
		double lap = trackStarts[n];
		along = ((along % lap) + lap) % lap;
		int i = 0;
		while (i < n - 1 && trackStarts[i + 1] <= along)
			i++;
		double l = trackStarts[i + 1] - trackStarts[i];
		double f = l > 0 ? (along - trackStarts[i]) / l : 0;
		return dataStarts[i] + (dataStarts[i + 1] - dataStarts[i]) * f;
	}

	/** @return the record as JSON (read reads it) */
	public String toJson()
	{
		StringBuilder b = new StringBuilder("{\"what\":\"What an OpenStreetMap import fitted the track to, to fit it again later\",\n");
		b.append("\"options\":{");
		boolean first = true;
		for (Map.Entry<String, Object> e : options.entrySet())
		{
			b.append(first ? "" : ",").append('"').append(e.getKey()).append("\":");
			Object v = e.getValue();
			if (v == null)
				b.append("null");
			else if (v instanceof double[])
				numbers(b, (double[]) v);
			else if (v instanceof String)
				b.append('"').append(v).append('"');
			else if (v instanceof Double)
				b.append(number((Double) v));
			else
				b.append(v);
			first = false;
		}
		b.append("},\n\"start\":");
		if (start == null)
			b.append("null");
		else
			numbers(b, start);
		b.append(",\n\"data\":[");
		for (int i = 0; i < data.length; i++)
		{
			b.append(i == 0 ? "" : ",\n");
			if (data[i] == null)
				b.append("null");
			else
				numbers(b, data[i]);
		}
		b.append("],\n\"along\":");
		if (along == null)
			b.append("null");
		else
			numbers(b, along);
		b.append(",\"total\":").append(number(total)).append(",\"from\":").append(number(from)).append(",\"reverse\":").append(reverse).append(",\"edges\":").append(edges);
		b.append(",\n\"trackStarts\":");
		if (trackStarts == null)
			b.append("null");
		else
			numbers(b, trackStarts);
		b.append(",\n\"dataStarts\":");
		if (dataStarts == null)
			b.append("null");
		else
			numbers(b, dataStarts);
		b.append(",\n\"breaks\":[");
		for (int i = 0; i < breaks.size(); i++)
			b.append(i == 0 ? "" : ",").append(number(breaks.get(i)));
		b.append("],\"zipped\":[");
		for (int i = 0; i < zipped.size(); i++)
			b.append(i == 0 ? "" : ",").append('[').append(number(zipped.get(i)[0])).append(',').append(number(zipped.get(i)[1])).append(']');
		return b.append("]}\n").toString();
	}

	private static void numbers(StringBuilder b, double[] v)
	{
		b.append('[');
		for (int i = 0; i < v.length; i++)
			b.append(i == 0 ? "" : ",").append(number(v[i]));
		b.append(']');
	}

	/** (NaN as null: JSON has no NaN) */
	private static String number(double v)
	{
		return Double.isNaN(v) || Double.isInfinite(v) ? "null" : Double.toString(v);
	}

	/** Writes the record to file. */
	public void write(File file) throws IOException
	{
		Files.write(file.toPath(), toJson().getBytes(StandardCharsets.UTF_8));
	}

	/** @return the record in file, or null when there's none */
	public static ImportRecord read(File file) throws IOException
	{
		if (file == null || !file.isFile())
			return null;
		return parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
	}

	/** @return the record toJson wrote */
	public static ImportRecord parse(String text) throws IOException
	{
		try
		{
			Object json = Json.parse(text);
			Map<?, ?> root = (Map<?, ?>) json;
			ImportRecord r = new ImportRecord();
			Map<?, ?> o = (Map<?, ?>) root.get("options");
			for (Map.Entry<?, ?> e : o.entrySet())
				r.options.put((String) e.getKey(), e.getValue() instanceof List ? doubles(e.getValue()) : e.getValue());
			r.start = root.get("start") == null ? null : doubles(root.get("start"));
			List<?> d = (List<?>) root.get("data");
			r.data = new double[d.size()][];
			for (int i = 0; i < d.size(); i++)
				r.data[i] = d.get(i) == null ? null : doubles(d.get(i));
			r.along = root.get("along") == null ? null : doubles(root.get("along"));
			r.total = num(root.get("total"));
			r.from = num(root.get("from"));
			r.reverse = Boolean.TRUE.equals(root.get("reverse"));
			r.edges = Boolean.TRUE.equals(root.get("edges"));
			r.trackStarts = root.get("trackStarts") == null ? null : doubles(root.get("trackStarts"));
			r.dataStarts = root.get("dataStarts") == null ? null : doubles(root.get("dataStarts"));
			for (Object b : (List<?>) root.get("breaks"))
				r.breaks.add(num(b));
			for (Object z : (List<?>) root.get("zipped"))
			{
				double[] pair = doubles(z);
				r.zipped.add(new double[] { pair[0], pair[1] });
			}
			if (r.data.length < 6 || r.data[0] == null)
				throw new IOException("no data");
			return r;
		}
		catch (ClassCastException | NullPointerException e)
		{
			throw new IOException("not an import record: " + e, e);
		}
	}

	private static double num(Object v)
	{
		return v instanceof Number ? ((Number) v).doubleValue() : Double.NaN;
	}

	private static double[] doubles(Object v)
	{
		List<?> a = (List<?>) v;
		double[] out = new double[a.size()];
		for (int i = 0; i < out.length; i++)
			out[i] = num(a.get(i));
		return out;
	}

	@Override
	public String toString()
	{
		return String.format(Locale.US, "%d points, %d segments", data[0].length, trackStarts == null ? 0 : trackStarts.length - 1);
	}
}
