package utils.undo;

import java.util.ArrayList;
import java.util.List;

/**
 * Several undo steps as one: undone last first, redone first first.
 */
public class UndoGroup implements UndoInterface
{
	/** @return what undoing it undoes: its first step's, for the Undo and Redo buttons' tooltips */
	@Override
	public String getDescription()
	{
		for (UndoInterface step : steps)
			if (step.getDescription() != null)
				return step.getDescription();
		return null;
	}

	private final List<UndoInterface>	steps	= new ArrayList<UndoInterface>();

	public void add(UndoInterface step)
	{
		if (step != null)
			steps.add(step);
	}

	public boolean isEmpty()
	{
		return steps.isEmpty();
	}

	@Override
	public void undo()
	{
		for (int i = steps.size() - 1; i >= 0; i--)
			steps.get(i).undo();
	}

	@Override
	public void redo()
	{
		for (UndoInterface step : steps)
			step.redo();
	}
}
