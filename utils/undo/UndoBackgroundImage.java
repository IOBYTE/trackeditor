package utils.undo;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import gui.EditorFrame;
import utils.EditorPoint;
import utils.Properties;

/**
 * Undoes getting or aligning a background image: the image the view shows, its
 * scale and where it is, the picture file written for it as it was before (the new
 * one usually replaces the old one of the same name), in memory, and the record of
 * where the image came from (DataCredits.BACKGROUND_IMAGE, the track's file's data
 * sources' background image line). When the picture or the record can't be written,
 * undo and redo fail and change nothing: the step stays the one to undo or redo.
 */
public class UndoBackgroundImage implements UndoInterface
{
	private final EditorFrame	editorFrame;
	private final String		description;
	/** the picture file written, and what it held before and after (null: none) */
	private final File			file;
	private byte[]				fileBefore, fileAfter;
	/** the record of where the image came from, and what it held before and after (null: none) */
	private final File			record;
	private byte[]				recordBefore, recordAfter;
	/** the image the view shows, its scale and offset, before and after */
	private Object[]			before, after;

	/**
	 * @param file the picture file about to be written, kept as it is now
	 * @param description what undoing it undoes, for the Undo button's tooltip
	 */
	public UndoBackgroundImage(EditorFrame editorFrame, File file, String description)
	{
		this.editorFrame = editorFrame;
		this.file = file;
		this.description = description;
		before = shown();
		fileBefore = read(file);
		record = utils.SourceFolder.file(Properties.getInstance().getPath(), utils.geo.DataCredits.BACKGROUND_IMAGE);
		recordBefore = read(record);
	}

	@Override
	public String getDescription()
	{
		return description;
	}

	/**
	 * @return this, with the image as it is now kept as after (call once the new image
	 *         is shown and its record written)
	 */
	public UndoBackgroundImage finish()
	{
		after = shown();
		fileAfter = read(file);
		recordAfter = read(record);
		return this;
	}

	private static Object[] shown()
	{
		Properties properties = Properties.getInstance();
		EditorPoint offset = properties.getImgOffset();
		return new Object[] { properties.getImage(), properties.getImageScale(), offset.getX(), offset.getY(), properties.isImageLocked() };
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

	/**
	 * Writes the record and the picture, then shows the image as the state has it.
	 *
	 * @throws java.io.UncheckedIOException when either can't be written: the record is
	 *         put back as it was, and the image shown isn't changed
	 */
	private void show(Object[] state, byte[] picture, byte[] recorded)
	{
		// the record as it is now, to put back when the picture can't be written
		boolean hadRecord = record != null && record.isFile();
		byte[] recordNow = read(record);
		try
		{
			put(record, recorded);
			try
			{
				put(file, picture);
			}
			catch (IOException e)
			{
				// (a record that couldn't be read is left as it is)
				if (!hadRecord || recordNow != null)
					try
					{
						put(record, recordNow);
					}
					catch (IOException again)
					{
						e.addSuppressed(again);
					}
				throw e;
			}
		}
		catch (IOException e)
		{
			throw new java.io.UncheckedIOException("couldn't write the background image's files", e);
		}
		if (file != null)
		{
			// Java keeps images by name: forget the one shown
			java.awt.Toolkit.getDefaultToolkit().getImage(file.getPath()).flush();
		}
		Properties properties = Properties.getInstance();
		properties.setImage((String) state[0]);
		properties.setImageScale((Double) state[1]);
		properties.getImgOffset().setLocation((Double) state[2], (Double) state[3]);
		properties.setImageLocked((Boolean) state[4]);
		editorFrame.getCircuitView().setBackgroundImage((String) state[0]);
		editorFrame.documentIsModified = true;
	}

	/** Writes what the file is to hold: none when null, and nothing when there's no file */
	private static void put(File file, byte[] content) throws IOException
	{
		if (file == null)
			return;
		if (content == null)
			Files.deleteIfExists(file.toPath());
		else
		{
			utils.SourceFolder.makeFolderOf(file);
			Files.write(file.toPath(), content);
		}
	}

	@Override
	public void undo()
	{
		show(before, fileBefore, recordBefore);
	}

	@Override
	public void redo()
	{
		show(after, fileAfter, recordAfter);
	}
}
