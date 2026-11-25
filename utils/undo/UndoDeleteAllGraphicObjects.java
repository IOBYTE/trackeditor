package utils.undo;

import java.util.Vector;

import utils.circuit.GraphicObject;

public class UndoDeleteAllGraphicObjects implements UndoInterface
{
	/** @return what undoing it undoes, for the Undo and Redo buttons' tooltips */
	@Override
	public String getDescription()
	{
		return "deleting objects";
	}

	Vector<GraphicObject>	graphicObjects;
	Vector<DeletedObject>	undo;
	Vector<DeletedObject>	redo;
	
	public UndoDeleteAllGraphicObjects(Vector<GraphicObject> graphicObjects, Vector<DeletedObject> deletedObjects)
	{
		this.graphicObjects = graphicObjects;
		this.undo = deletedObjects;
	}

	public void undo()
	{
		for (int i = undo.size() - 1; i >= 0 ; i--)
		{
			// objects deleted since (in the Properties dialog) can leave the list shorter
			graphicObjects.add(Math.min(undo.get(i).objectIndex, graphicObjects.size()), undo.get(i).object);
		}
		redo = undo;
		undo = null;
	}
	
	public void redo()
	{
		for (int i = 0; i < redo.size(); i++)
		{			
			graphicObjects.remove(redo.get(i).object);
		}
		undo = redo;
		redo = null;		
	}
}
