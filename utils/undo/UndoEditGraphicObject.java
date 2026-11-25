package utils.undo;

import utils.circuit.GraphicObject;

/**
 * Undoes an edit of a graphic object by copying the old values back into the
 * object itself, so other undo steps that refer to it (delete, move) still find it.
 */
public class UndoEditGraphicObject implements UndoInterface
{
	/** @return what undoing it undoes, for the Undo and Redo buttons' tooltips */
	@Override
	public String getDescription()
	{
		return "editing " + object.getName();
	}

	private GraphicObject	object;
	private GraphicObject	before;	// the values before the edit
	private GraphicObject	after;	// the values when it was undone

	public UndoEditGraphicObject(GraphicObject object)
	{
		this.object = object;
		before = (GraphicObject) object.clone();
	}

	public void undo()
	{
		after = (GraphicObject) object.clone();
		object.set(before);
	}

	public void redo()
	{
		object.set(after);
	}
}
