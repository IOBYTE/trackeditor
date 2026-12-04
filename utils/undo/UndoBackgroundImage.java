package utils.undo;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import gui.EditorFrame;
import utils.EditorPoint;
import utils.Properties;

/**
 * Undoes getting or aligning a background image: the image the view shows, its
 * scale and where it is, and the picture file written for it as it was before
 * (the new one usually replaces the old one of the same name), in memory.
 */
public class UndoBackgroundImage implements UndoInterface
{
	private final EditorFrame	editorFrame;
	private final String		description;
	/** the picture file written, and what it held before and after (null: none) */
	private final File			file;
	private byte[]				fileBefore, fileAfter;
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
	}

	@Override
	public String getDescription()
	{
		return description;
	}

	/** @return this, with the image as it is now kept as after (call once the new image is shown) */
	public UndoBackgroundImage finish()
	{
		after = shown();
		fileAfter = read(file);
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

	private void show(Object[] state, byte[] picture)
	{
		if (file != null)
		{
			try
			{
				if (picture == null)
					Files.deleteIfExists(file.toPath());
				else
					Files.write(file.toPath(), picture);
			}
			catch (IOException e)
			{
				// the picture stays as it is; where it's shown is still put back
			}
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

	@Override
	public void undo()
	{
		show(before, fileBefore);
	}

	@Override
	public void redo()
	{
		show(after, fileAfter);
	}
}
