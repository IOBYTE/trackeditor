/*
 *   UndoAddSegment.java
 *   Created on 29 ??? 2005
 *
 *    The UndoAddSegment.java is part of TrackEditor-0.6.0.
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

import gui.EditorFrame;
import utils.SegmentVector;
import utils.circuit.Segment;


/**
 * The undo step for adding a segment (the 2D view's new straight and curves): undo
 * takes it out of the track, and puts the name counters back to what they were
 * before it was named; redo puts it back where it was, and the counters as they
 * were when it was undone.
 *
 * @author Charalampos Alexopoulos
 */
public class UndoAddSegment implements UndoInterface
{
	/** @return what undoing it undoes, for the Undo and Redo buttons' tooltips */
	@Override
	public String getDescription()
	{
		return "adding " + (undo != null ? undo : redo).getName();
	}

	private SegmentVector	data;
	private Segment 		undo;
	private Segment 		redo;
	private int 			pos;
	// the name counters before the segment was named, and when it was undone
	private NameCounters	countersBefore;
	private NameCounters	countersAfter;

	/**
	 * @param countersBefore the name counters before the segment was given its name
	 */
	public UndoAddSegment(EditorFrame editorFrame, Segment segment, NameCounters countersBefore)
	{
		data = editorFrame.getTrackData().getSegments();
		this.countersBefore = countersBefore;
		undo = segment;
		redo = null;

		if (!data.validateLinks())
		{
			System.out.println("UndoAddSegment");
			data.dumpLinks();
		}
	}

	/* (non-Javadoc)
	 * @see utils.undo.UndoInterface#undo()
	 */
	public void undo()
	{
		pos = data.indexOf(undo);
		countersAfter = new NameCounters();
		countersBefore.restore();
		data.remove(undo);
		redo = undo;
		undo = null;

		if (!data.validateLinks())
		{
			System.out.println("UndoAddSegment");
			data.dumpLinks();
		}
	}

	/* (non-Javadoc)
	 * @see utils.undo.UndoInterface#redo()
	 */
	public void redo()
	{
		countersAfter.restore();
		data.insertElementAt(redo, pos);
		undo = redo;
		redo = null;

		if (!data.validateLinks())
		{
			System.out.println("UndoAddSegment");
			data.dumpLinks();
		}
	}
}
