package utils.undo;

import utils.EditorPoint;
import utils.Properties;

/** The background image moved in the 2D view (dragged with the right button): undo puts it back where it was. */
public class UndoImageOffset implements UndoInterface
{
	/** @return what undoing it undoes, for the Undo and Redo buttons' tooltips */
	@Override
	public String getDescription()
	{
		return "moving the background image";
	}

	private double	x, y;

	/** @param before where the image was before it was moved */
	public UndoImageOffset(EditorPoint before)
	{
		x = before.getX();
		y = before.getY();
	}

	/** puts the image where this has it, keeping where it was for the other way */
	private void swap()
	{
		EditorPoint offset = Properties.getInstance().getImgOffset();
		double nx = offset.getX(), ny = offset.getY();
		offset.setLocation(x, y);
		Properties.getInstance().setImgOffset(offset);
		x = nx;
		y = ny;
	}

	public void undo()
	{
		swap();
	}

	public void redo()
	{
		swap();
	}
}
