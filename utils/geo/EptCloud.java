package utils.geo;

import java.io.File;
import java.io.IOException;
import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A LiDAR point cloud published as Entwine Point Tiles (EPT): an octree of LAZ
 * files a web server sends. Its ept.json says the tree's cube (bounds) and how its
 * points are laid out; its hierarchy (ept-hierarchy/D-X-Y-Z.json) says how many
 * points each node has (D its depth, X, Y and Z its place among that depth's
 * cubes; -1 for a node whose part of the tree is in a file of its own); each
 * node's points are in ept-data/D-X-Y-Z.laz, a sample of the points in its cube
 * that its children's samples add to. Its terrain (CloudTerrain) is the points of
 * the classes given (the ground), from the nodes near the places asked for, down the
 * tree till the points are as dense as wanted. Each file read is kept on disk
 * (CloudTerrain.KEEP_DAYS), and each node's terrain for the session.
 */
final class EptCloud implements CloudTerrain.Octree
{
	/** where the cloud is (ept.json's folder, no / at its end) */
	final String					url;
	/** the cloud's coordinates (m) from latitude and longitude */
	final Projections.Projection	projection;
	/** the classes of its points that are the terrain */
	private final boolean[]			terrain;
	/** where its files are kept between sessions */
	private final File				kept;

	/** how many nodes are read at once */
	static final int				THREADS	= 4;

	/** ept.json's cube: west, south, bottom, east, north, top (m) */
	private double[]				bounds;
	/** the nodes' point counts by key, -1 for one whose part of the tree isn't read yet */
	private final Map<String, Long>	counts	= new HashMap<String, Long>();
	/** the nodes over each square of a depth ("D-X-Y"): their Z */
	private final Map<String, List<Long>>	columns	= new HashMap<String, List<Long>>();
	/** each node's terrain read this session */
	private final Map<String, SoftReference<CloudTerrain.Piece>>	nodes	= new HashMap<String, SoftReference<CloudTerrain.Piece>>();

	EptCloud(String url, Projections.Projection projection, File kept, int... terrain)
	{
		this.url = url;
		this.projection = projection;
		this.kept = kept;
		this.terrain = CloudTerrain.classes(terrain);
	}

	/** Reads ept.json and the hierarchy's first file, once. */
	private synchronized void open() throws IOException
	{
		if (bounds != null)
			return;
		double[] cube = file("ept.json", this::readBounds);
		readHierarchy("0-0-0-0");
		bounds = cube;
	}

	/** @return ept.json's cube, from its text */
	private double[] readBounds(byte[] json) throws IOException
	{
		Object ept = Json.parse(new String(json, "UTF-8"));
		List<Object> b = Json.array(ept, "bounds");
		if (b.size() != 6)
			throw new IOException("EPT: no bounds in " + url + "/ept.json");
		String type = Json.string(ept, "dataType");
		if (!"laszip".equals(type))
			throw new IOException("EPT: " + type + " points can't be read (only laszip): " + url);
		double[] cube = new double[6];
		for (int i = 0; i < 6; i++)
			cube[i] = ((Number) b.get(i)).doubleValue();
		return cube;
	}

	/** Reads one of the hierarchy's files: its nodes' counts. */
	private synchronized void readHierarchy(String key) throws IOException
	{
		Object h = file("ept-hierarchy/" + key + ".json", json -> {
			Object tree = Json.parse(new String(json, "UTF-8"));
			if (!(tree instanceof Map))
				throw new IOException("EPT: " + url + "/ept-hierarchy/" + key + ".json isn't a hierarchy");
			return tree;
		});
		for (Map.Entry<?, ?> e : ((Map<?, ?>) h).entrySet())
			if (e.getValue() instanceof Number)
			{
				String node = e.getKey().toString();
				int last = node.lastIndexOf('-');
				if (last < 0)
					continue;
				if (counts.put(node, ((Number) e.getValue()).longValue()) == null)
					columns.computeIfAbsent(node.substring(0, last), k -> new ArrayList<Long>()).add(Long.parseLong(node.substring(last + 1)));
			}
	}

	/** @return a node's point count, its part of the hierarchy read if it isn't yet; 0 for no such node */
	private long count(String key) throws IOException
	{
		Long n;
		synchronized (this)
		{
			n = counts.get(key);
		}
		if (n == null)
			return 0;
		if (n < 0)
		{
			readHierarchy(key);
			synchronized (this)
			{
				n = counts.get(key);
			}
			if (n == null || n < 0)
				return 0;
		}
		return n;
	}

	/** the nodes over a square of a depth, each's part of the tree read if it isn't yet (the squares under it are known then) */
	@Override
	public Map<String, Long> column(int d, long nx, long ny) throws IOException
	{
		String column = d + "-" + nx + "-" + ny;
		List<Long> zs;
		synchronized (this)
		{
			List<Long> c = columns.get(column);
			zs = c == null ? new ArrayList<Long>() : new ArrayList<Long>(c);
		}
		Map<String, Long> out = new LinkedHashMap<String, Long>();
		for (long nz : zs)
			out.put(column + "-" + nz, count(column + "-" + nz));
		return out;
	}

	/**
	 * @return the nodes over places wanted, from the root down till the points over a
	 *         square are density a square meter or more (CloudTerrain.nodes)
	 */
	List<String> nodes(CloudTerrain.Wanted wanted, double density) throws IOException
	{
		open();
		return CloudTerrain.nodes(this, bounds[0], bounds[1], bounds[3] - bounds[0], wanted, density);
	}

	/**
	 * @return the terrain of nodes: each read from where it's kept or downloaded and
	 *         kept, THREADS at a time, telling progress (nodes done, nodes in all)
	 */
	CloudTerrain terrain(List<String> keys, EdgeHeights.Progress progress) throws IOException
	{
		open();
		List<CloudTerrain.Piece> pieces = new ArrayList<CloudTerrain.Piece>();
		List<String> toRead = new ArrayList<String>();
		synchronized (this)
		{
			for (String k : keys)
			{
				SoftReference<CloudTerrain.Piece> s = nodes.get(k);
				CloudTerrain.Piece p = s == null ? null : s.get();
				if (p != null)
					pieces.add(p);
				else
					toRead.add(k);
			}
		}
		pieces.addAll(readAll(toRead, keys.size() - toRead.size(), keys.size(), k -> {
			CloudTerrain.Piece p = file("ept-data/" + k + ".laz", laz -> CloudTerrain.read(laz, terrain, bounds[0], bounds[1]));
			synchronized (EptCloud.this)
			{
				nodes.put(k, new SoftReference<CloudTerrain.Piece>(p));
			}
			return p;
		}, progress));
		return new CloudTerrain(pieces);
	}

	/** reads one of a list's items */
	interface Reader<T, R>
	{
		R read(T item) throws IOException;
	}

	/** @return the items read THREADS at a time, in their order, telling progress (done before, then each done, of all) */
	static <T, R> List<R> readAll(List<T> items, int before, int all, Reader<T, R> reader, EdgeHeights.Progress progress) throws IOException
	{
		List<R> out = new ArrayList<R>();
		if (items.isEmpty())
			return out;
		java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(Math.min(THREADS, items.size()));
		final java.util.concurrent.atomic.AtomicInteger done = new java.util.concurrent.atomic.AtomicInteger(before);
		try
		{
			List<java.util.concurrent.Future<R>> futures = new ArrayList<java.util.concurrent.Future<R>>();
			for (final T item : items)
				futures.add(pool.submit(() -> {
					R r = reader.read(item);
					done.incrementAndGet();
					return r;
				}));
			for (java.util.concurrent.Future<R> f : futures)
			{
				while (true)
					try
					{
						out.add(f.get(200, java.util.concurrent.TimeUnit.MILLISECONDS));
						break;
					}
					catch (java.util.concurrent.TimeoutException e)
					{
						Web.check(progress == null || progress.done(done.get(), all));
					}
				Web.check(progress == null || progress.done(done.get(), all));
			}
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new Web.Cancelled();
		}
		catch (java.util.concurrent.ExecutionException e)
		{
			Throwable c = e.getCause();
			if (c instanceof IOException)
				throw (IOException) c;
			throw new IOException(c.toString(), c);
		}
		finally
		{
			pool.shutdownNow();
		}
		return out;
	}

	/** @return what's in one of the cloud's files (a path under url): kept, else downloaded and kept (CloudTerrain.read) */
	private <T> T file(String path, CloudTerrain.Parse<T> parse) throws IOException
	{
		return CloudTerrain.read(new File(kept, path.replace('/', File.separatorChar)), () -> Web.get(url + "/" + path), parse);
	}
}
