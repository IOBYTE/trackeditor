package utils.undo;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import utils.geo.InvisibleBarriers;

/**
 * An edit to the invisible barriers in the 2D view (drawn, moved, a point added or
 * deleted, one deleted, given a kind of barrier), kept in the track's source folder
 * (InvisibleBarriers.SAVED) rather than in the track. Undoing it takes back just what
 * the edit changed, the lines (their points and kinds) and the removed list, from the
 * file as it is then: the barrier import may have added or dropped the editor's lines
 * since, and those are kept. When the file can't be read or written, undo and redo
 * fail, and the step stays the one to undo or redo.
 */
public class UndoInvisibleBarriers implements UndoInterface
{
	private final File				file;
	private final InvisibleBarriers	before, after;
	private final String			description;
	/** shows the file again, after it's changed */
	private final Runnable			refresh;

	/**
	 * @param file the file
	 * @param before as it was before the edit
	 * @param after as the edit left it
	 * @param description what undoing it undoes ("drawing an invisible barrier")
	 * @param refresh shows the file again after an undo or redo
	 */
	public UndoInvisibleBarriers(File file, InvisibleBarriers before, InvisibleBarriers after, String description, Runnable refresh)
	{
		this.file = file;
		this.before = before;
		this.after = after;
		this.description = description;
		this.refresh = refresh;
	}

	@Override
	public void undo()
	{
		change(after, before);
	}

	@Override
	public void redo()
	{
		change(before, after);
	}

	@Override
	public String getDescription()
	{
		return description;
	}

	/**
	 * Writes the file as it is now, less what's in from but not to, with what's in to
	 * but not from.
	 *
	 * @throws java.io.UncheckedIOException when the file can't be read or written
	 */
	private void change(InvisibleBarriers from, InvisibleBarriers to)
	{
		try
		{
			InvisibleBarriers now = InvisibleBarriers.read(file);
			List<InvisibleBarriers.Line> lines = new ArrayList<InvisibleBarriers.Line>(now.lines);
			for (InvisibleBarriers.Line line : from.lines)
				if (indexOf(to.lines, line) < 0)
				{
					int k = indexOf(lines, line);
					if (k >= 0)
						lines.remove(k);
				}
			for (InvisibleBarriers.Line line : to.lines)
				if (indexOf(from.lines, line) < 0 && indexOf(lines, line) < 0)
					lines.add(line);
			List<double[]> removed = new ArrayList<double[]>(now.removed);
			for (double[] ends : from.removed)
				if (indexOfEnds(to.removed, ends) < 0)
				{
					int k = indexOfEnds(removed, ends);
					if (k >= 0)
						removed.remove(k);
				}
			for (double[] ends : to.removed)
				if (indexOfEnds(from.removed, ends) < 0 && indexOfEnds(removed, ends) < 0)
					removed.add(ends);
			now.lines.clear();
			now.lines.addAll(lines);
			now.removed.clear();
			now.removed.addAll(removed);
			now.write(file);
		}
		catch (IOException ex)
		{
			throw new java.io.UncheckedIOException("couldn't change " + file, ex);
		}
		if (refresh != null)
			refresh.run();
	}

	/** @return where the line is in the list, the same points and kind (Set barrier type changes only that), or -1 */
	private static int indexOf(List<InvisibleBarriers.Line> lines, InvisibleBarriers.Line line)
	{
		for (int k = 0; k < lines.size(); k++)
		{
			InvisibleBarriers.Line l = lines.get(k);
			if (l.yours == line.yours && Arrays.equals(l.lat, line.lat) && Arrays.equals(l.lon, line.lon)
				&& (l.kind == null ? line.kind == null : l.kind.equals(line.kind)))
				return k;
		}
		return -1;
	}

	private static int indexOfEnds(List<double[]> list, double[] ends)
	{
		for (int k = 0; k < list.size(); k++)
			if (Arrays.equals(list.get(k), ends))
				return k;
		return -1;
	}
}
