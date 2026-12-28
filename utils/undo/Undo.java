/*
 *   Undo.java
 *   Created on 29 ??? 2005
 *
 *    The Undo.java is part of TrackEditor-0.6.0.
 *
 *    TrackEditor-0.6.0 is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    TrackEditor-0.6.0 is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 *
 *    You should have received a copy of the GNU General Public License
 *    along with TrackEditor-0.6.0; if not, write to the Free Software
 *    Foundation, Inc., 59 Temple Place, Suite 330, Boston, MA  02111-1307  USA
 */
package utils.undo;

import java.util.ArrayList;
import java.util.List;
import java.util.Vector;


/**
 * The editor's undo and redo lists, one of each (everything here is static). A
 * step (UndoInterface) is added once its edit is done; undo and redo move it from
 * one list to the other once it has undone or redone its edit. Loading another
 * track clears them.
 *
 * @author Charalampos Alexopoulos
 */
public class Undo
{
	private static Vector<UndoInterface>	undoSegments	= new Vector<UndoInterface>();
	private static Vector<UndoInterface>	redoSegments	= new Vector<UndoInterface>();
	/** Told whenever there may be a different step to undo or redo, for the buttons and menu items */
	private static List<Runnable>			listeners		= new ArrayList<Runnable>();
	/** Told of each step added, undone or redone, once it has been */
	private static List<java.util.function.Consumer<UndoInterface>>	stepListeners	= new ArrayList<java.util.function.Consumer<UndoInterface>>();
	/** what the steps added with one say they undo, in place of their own (getDescription) */
	private static java.util.Map<UndoInterface, String>	descriptions	= new java.util.IdentityHashMap<UndoInterface, String>();
	/** the steps that can be made again from what's kept (addReproducible) */
	private static java.util.Set<UndoInterface>			reproducible	= java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<UndoInterface, Boolean>());
	/** told of each step added, undone and redone, or null */
	private static Recorder								recorder;

	/**
	 * Told of each step added, undone, redone or dropped (pop), and whether it can
	 * be made again from what's kept (a dialog's settings in the project, a file in
	 * the track's source folder): for the project's record of the edits that can't
	 * (Properties.getEditedAfterImport).
	 */
	public interface Recorder
	{
		/** @param by +1 for a step added or redone, -1 for one undone or dropped */
		void step(UndoInterface step, String description, boolean reproducible, int by);
	}

	public static void setRecorder(Recorder r)
	{
		recorder = r;
	}

	private static void record(UndoInterface step, int by)
	{
		if (recorder != null)
			recorder.step(step, describe(step), reproducible.contains(step), by);
	}

	/**
	 * Adds a step that can be made again from what's kept: one made by a dialog whose
	 * settings the project keeps (Import features), or one kept in files beside the
	 * track (the invisible barriers, your barrier types, the background image, a fit
	 * again from the import's record).
	 */
	public static void addReproducible(UndoInterface undo, String description)
	{
		reproducible.add(undo);
		add(undo, description);
	}

	/** Not needed: everything in it is static */
	public Undo()
	{

	}

	/**
	 * Undoes the last step. It goes on the redo list only once it's undone: when its
	 * undo fails (the exception is passed on) it stays the step to undo, so the lists
	 * still say what's done (a group puts back what of it it undid, see UndoGroup).
	 *
	 * @return the step that was undone, or null if there was nothing to undo
	 */
	public static UndoInterface undo()
	{
		if (undoSegments.size() > 0)
		{
			UndoInterface last = undoSegments.lastElement();
			last.undo();
			undoSegments.remove(undoSegments.lastIndexOf(last));
			redoSegments.add(last);
			record(last, -1);
			changed();
			stepped(last);
			return last;
		}
		return null;
	}

	/**
	 * Redoes the last step undone. As undo: it goes back on the undo list only once
	 * it's redone, and stays the step to redo when its redo fails.
	 *
	 * @return the step that was redone, or null if there was nothing to redo
	 */
	public static UndoInterface redo()
	{
		if (redoSegments.size() > 0)
		{
			UndoInterface last = redoSegments.lastElement();
			last.redo();
			redoSegments.remove(redoSegments.lastIndexOf(last));
			undoSegments.add(last);
			record(last, 1);
			changed();
			stepped(last);
			return last;
		}
		return null;
	}

	/** Adds a step just done: it's the step to undo, and what there was to redo is dropped. */
	public static void add(UndoInterface undo)
	{
		undoSegments.add(undo);
		for (UndoInterface dropped : redoSegments)
		{
			descriptions.remove(dropped);
			reproducible.remove(dropped);
		}
		redoSegments.clear();
		record(undo, 1);
		changed();
		stepped(undo);
	}

	/**
	 * Adds the step, saying what undoing it undoes for the buttons' tooltips, when
	 * its own getDescription doesn't say it well (a step used for several things).
	 */
	public static void add(UndoInterface undo, String description)
	{
		if (description != null)
			descriptions.put(undo, description);
		add(undo);
	}

	/** @return the step undo undoes now, or null when there's none */
	public static UndoInterface undoStep()
	{
		return undoSegments.isEmpty() ? null : undoSegments.lastElement();
	}

	/** @return the step redo redoes now, or null when there's none */
	public static UndoInterface redoStep()
	{
		return redoSegments.isEmpty() ? null : redoSegments.lastElement();
	}

	/** @return what undoing the next step undoes, or null when it doesn't say or there's none */
	public static String undoDescription()
	{
		return undoSegments.isEmpty() ? null : describe(undoSegments.lastElement());
	}

	/** @return what redoing the next step redoes, or null when it doesn't say or there's none */
	public static String redoDescription()
	{
		return redoSegments.isEmpty() ? null : describe(redoSegments.lastElement());
	}

	private static String describe(UndoInterface step)
	{
		String description = descriptions.get(step);
		return description != null ? description : step.getDescription();
	}

	/**
	 * Forgets all undo and redo steps, for when a different track is loaded.
	 */
	public static void clear()
	{
		undoSegments.clear();
		redoSegments.clear();
		descriptions.clear();
		reproducible.clear();
		changed();
	}

	public static void pop()
	{
		if (undoSegments.size() > 0)
		{
			UndoInterface last = undoSegments.lastElement();
			undoSegments.remove(last);
			record(last, -1);
			descriptions.remove(last);
			reproducible.remove(last);
			changed();
		}
	}

	/** Removes the most recent redo step without redoing it. */
	public static void popRedo()
	{
		if (redoSegments.size() > 0)
		{
			UndoInterface dropped = redoSegments.remove(redoSegments.size() - 1);
			descriptions.remove(dropped);
			reproducible.remove(dropped);
			changed();
		}
	}

	/** @return whether there is a step to undo */
	public static boolean canUndo()
	{
		return !undoSegments.isEmpty();
	}

	/** @return whether there is a step to redo */
	public static boolean canRedo()
	{
		return !redoSegments.isEmpty();
	}

	/**
	 * Tells the listener whenever there may be a different step to undo or redo, on
	 * the thread that changed them (the editor's listener goes on to the event
	 * dispatch thread itself: the steps here use no window, for the import command).
	 */
	public static void addListener(Runnable listener)
	{
		listeners.add(listener);
	}

	/**
	 * Tells the listener of each step added, undone or redone, once it has been, on
	 * the thread that did it: the track may be different, and what keeps its own view
	 * of it (the open segment dialog's undo step) has to start again from it.
	 */
	public static void addStepListener(java.util.function.Consumer<UndoInterface> listener)
	{
		stepListeners.add(listener);
	}

	private static void stepped(UndoInterface step)
	{
		for (java.util.function.Consumer<UndoInterface> listener : stepListeners)
			listener.accept(step);
	}

	private static void changed()
	{
		for (Runnable listener : listeners)
			listener.run();
	}
}
