package utils.geo;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Your barrier types: the kinds you've said OpenStreetMap's ways are, kept in the
 * track's source folder (SAVED, not in the track's file), by way id. They stand
 * however OpenStreetMap tags the way, and through a download again. A way can be
 * one of the editor's kinds (KINDS, built as Barriers.profile has it), or not a
 * barrier at all (NONE). An area OpenStreetMap tags with nothing saying what it is
 * (Barriers.UnknownArea) you give a kind becomes that barrier, drawn as an area
 * (its footprint); a barrier you say isn't one is left out. The 2D view and
 * Import features both read them (Barriers.parse).
 */
public final class BarrierTypes
{
	/** the file in the track's source folder */
	public static final String		SAVED	= "barrier_types.json";
	/** not a barrier: left out */
	public static final String		NONE	= "not a barrier";
	/** the kinds a way can be given (Barriers.profile's), and NONE */
	public static final String[]	KINDS	= { "wall", Barriers.TYRE_WALL, Barriers.TECPRO, Barriers.SAFER, Barriers.PLASTIC, "concrete barrier", "retaining wall",
		"stone wall", "noise barrier", "solid fence", "guard rail", "cable barrier", "fence", "panel fence", "low fence", "railing", "gate", NONE };

	/** the kind of each way given one, by its id */
	private final Map<Long, String>	kinds	= new TreeMap<Long, String>();

	/** @return the kind you've given a way (a KINDS entry, NONE for not a barrier), or null for none: as OpenStreetMap has it */
	public String kind(long id)
	{
		return kinds.get(id);
	}

	/** Gives a way a kind, or (null) takes yours away: as OpenStreetMap has it again */
	public void set(long id, String kind)
	{
		if (kind == null)
			kinds.remove(id);
		else
			kinds.put(id, kind);
	}

	public boolean isEmpty()
	{
		return kinds.isEmpty();
	}

	/** @return the ways given kinds, by id */
	public Map<Long, String> all()
	{
		return java.util.Collections.unmodifiableMap(kinds);
	}

	/** @return yours in a file; none when it isn't there or can't be read (a broken one is left as it is, and none used) */
	public static BarrierTypes read(File file)
	{
		BarrierTypes types = new BarrierTypes();
		if (file == null || !file.isFile())
			return types;
		try
		{
			Object root = Json.parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
			List<Object> ways = Json.array(root, "ways");
			if (ways != null)
				for (Object way : ways)
				{
					String kind = Json.string(way, "kind");
					double id = Json.number(way, "id");
					if (kind != null && !Double.isNaN(id) && known(kind))
						types.kinds.put((long) id, kind);
				}
		}
		catch (IOException | RuntimeException e)
		{
			types.kinds.clear();
		}
		return types;
	}

	/** @return whether it's one of the kinds a way can be given */
	static boolean known(String kind)
	{
		for (String k : KINDS)
			if (k.equals(kind))
				return true;
		return false;
	}

	/** Writes yours to a file (none: the file deleted), by way of a temporary one so a failed write leaves the old one */
	public void write(File file) throws IOException
	{
		if (kinds.isEmpty())
		{
			Files.deleteIfExists(file.toPath());
			return;
		}
		StringBuilder s = new StringBuilder();
		s.append("{\n  \"about\": \"Your barrier types: the kinds you've said OpenStreetMap's ways are (the track editor's Set barrier type)\",\n  \"ways\": [\n");
		int n = 0;
		for (Map.Entry<Long, String> e : kinds.entrySet())
			s.append(n++ == 0 ? "" : ",\n").append("    { \"id\": ").append(e.getKey()).append(", \"kind\": \"").append(e.getValue().replace("\"", "")).append("\" }");
		s.append("\n  ]\n}\n");
		File parent = file.getAbsoluteFile().getParentFile();
		if (parent != null)
			parent.mkdirs();
		File part = new File(file.getPath() + ".part");
		Files.write(part.toPath(), s.toString().getBytes(StandardCharsets.UTF_8));
		Files.move(part.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
	}
}
