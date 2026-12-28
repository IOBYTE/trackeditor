package utils.undo;

import java.util.ArrayList;
import java.util.List;

/**
 * Several undo steps as one: undone last first, redone first first.
 */
public class UndoGroup implements UndoInterface
{
	/**
	 * @return what undoing it undoes: the description of its first step that has one,
	 *         for the Undo and Redo buttons' tooltips; null when none has
	 */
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

	/** @return how many steps it has */
	public int size()
	{
		return steps.size();
	}

	/**
	 * Undoes its steps, last first. When one fails, the ones after it that it undid
	 * are done again, so the group is undone whole or not at all, and the failure is
	 * passed on (the one that failed is as its own undo left it).
	 */
	@Override
	public void undo()
	{
		for (int i = steps.size() - 1; i >= 0; i--)
		{
			try
			{
				steps.get(i).undo();
			}
			catch (RuntimeException e)
			{
				for (int k = i + 1; k < steps.size(); k++)
					try
					{
						steps.get(k).redo();
					}
					catch (RuntimeException again)
					{
						e.addSuppressed(again);
					}
				throw e;
			}
		}
	}

	/** Redoes its steps, first first: as undo, when one fails the ones before it are undone again. */
	@Override
	public void redo()
	{
		for (int i = 0; i < steps.size(); i++)
		{
			try
			{
				steps.get(i).redo();
			}
			catch (RuntimeException e)
			{
				for (int k = i - 1; k >= 0; k--)
					try
					{
						steps.get(k).undo();
					}
					catch (RuntimeException again)
					{
						e.addSuppressed(again);
					}
				throw e;
			}
		}
	}
}
