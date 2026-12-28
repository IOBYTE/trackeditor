package utils.undo;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * An edit kept in a file in the track's source folder rather than in the track
 * (your barrier types, BarrierTypes.SAVED): undo puts the file back as it was before
 * the edit, redo as the edit left it (no file where there was none). It doesn't
 * change the track, so it doesn't need saving after. When the file can't be
 * written, undo and redo fail, and the step stays the one to undo or redo.
 */
public class UndoSourceFile implements UndoInterface
{
	private final File		file;
	private final String	description;
	/** shows the file again, after it's changed */
	private final Runnable	refresh;
	/** what the file held before the edit and after it (null: no file) */
	private final byte[]	before;
	private byte[]			after;

	/**
	 * Call before the edit, then finish once it's made.
	 *
	 * @param file the file, kept as it is now
	 * @param description what undoing it undoes ("setting a barrier's type")
	 * @param refresh shows the file again after an undo or redo, or null
	 */
	public UndoSourceFile(File file, String description, Runnable refresh)
	{
		this.file = file;
		this.description = description;
		this.refresh = refresh;
		before = read(file);
	}

	/** @return this, the file as the edit left it kept as after; null when the edit didn't change it */
	public UndoSourceFile finish()
	{
		after = read(file);
		return Arrays.equals(before, after) ? null : this;
	}

	@Override
	public String getDescription()
	{
		return description;
	}

	@Override
	public void undo()
	{
		write(before);
	}

	@Override
	public void redo()
	{
		write(after);
	}

	private static byte[] read(File file)
	{
		try
		{
			return file != null && file.isFile() ? Files.readAllBytes(file.toPath()) : null;
		}
		catch (IOException e)
		{
			return null;
		}
	}

	/** @throws java.io.UncheckedIOException when the file can't be written */
	private void write(byte[] content)
	{
		try
		{
			if (content == null)
				Files.deleteIfExists(file.toPath());
			else
			{
				utils.SourceFolder.makeFolderOf(file);
				Files.write(file.toPath(), content);
			}
		}
		catch (IOException e)
		{
			throw new java.io.UncheckedIOException("couldn't write " + file, e);
		}
		if (refresh != null)
			refresh.run();
	}
}
