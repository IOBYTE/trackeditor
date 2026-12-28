/*
 *   UndoDeleteSegment.java
 *   Created on 29 ??? 2005
 *
 *    The UndoDeleteSegment.java is part of TrackEditor-0.6.0.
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

import utils.check.TrackContext;

import utils.SegmentVector;
import utils.circuit.Segment;

/**
 * The undo step for taking a segment out of the track: deleting it in the 2D view,
 * or joining it to the one after (SegmentJoiner). Undo puts it back where it was,
 * and the segment after it as it was before (a delete changes that one so it keeps
 * its look, Segment.keep; a join so it covers both); redo takes it out again.
 *
 * @author Charalampos Alexopoulos
 */
public class UndoDeleteSegment implements UndoInterface
{
	/** @return what undoing it undoes, for the Undo and Redo buttons' tooltips */
	@Override
	public String getDescription()
	{
		return "deleting " + (undo != null ? undo : redo).getName();
	}

	/** the track's segments */
	private SegmentVector	data;
	/** the segment while it's out of the track: what undo puts back; null once undone */
	private Segment			undo;
	/** the segment once undone: what redo takes out again; null while it's out */
	private Segment			redo;
	/** where it is in the track's segments */
	private int				pos;
	/** the segment after, which the delete or join changes, or null */
	private Segment			next;
	/** a copy of the segment after as it was before: what undo puts back */
	private Segment			nextBefore;
	/** a copy of the segment after as the delete or join left it (nextChanged): what redo puts back */
	private Segment			nextAfter;

	/**
	 * Call before the segment is taken out.
	 *
	 * @param editorFrame the track it's in
	 * @param segment the segment taken out
	 * @param next the segment after, which the delete changes so it keeps its look
	 *        (a join, so it covers both), or null; call nextChanged once it has
	 */
	public UndoDeleteSegment(TrackContext editorFrame, Segment segment, Segment next)
	{
		this.next = next;
		if (next != null)
			nextBefore = (Segment) next.clone();
		data = editorFrame.getTrackData().getSegments();
		undo = segment;
		redo = null;
		pos = data.indexOf(undo);

		if (!data.validateLinks())
		{
			System.out.println("UndoDeleteSegment");
			data.dumpLinks();
		}
	}

	/**
	 * Records the segment after as the delete or join left it, for redo (without it,
	 * redo leaves that segment as it is).
	 */
	public void nextChanged()
	{
		if (next != null)
			nextAfter = (Segment) next.clone();
	}

	/** Puts the segment back where it was, and the segment after it as it was before. */
	@Override
	public void undo()
	{
		// deleting doesn't change the "curve N" / "straight N" counters (the
		// deleted segment keeps its name), so undoing it doesn't either
		data.insertElementAt(undo,pos);
		if (next != null)
			next.set(nextBefore);
		redo = undo;
		undo = null;

		if (!data.validateLinks())
		{
			System.out.println("UndoDeleteSegment");
			data.dumpLinks();
		}
	}

	/** Takes the segment out again, and the segment after it as the delete or join left it. */
	@Override
	public void redo()
	{
		pos = data.indexOf(redo);
		data.remove(redo);
		if (next != null && nextAfter != null)
			next.set(nextAfter);
		undo = redo;
		redo = null;

		if (!data.validateLinks())
		{
			System.out.println("UndoDeleteSegment");
			data.dumpLinks();
		}
	}
}
