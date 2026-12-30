/*
 *   TrackContext.java
 *
 *    This file is part of the track editor.
 *
 *    The track editor is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    The track editor is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 */
package utils.check;

import java.util.Vector;

import utils.GameType;
import utils.TrackData;
import utils.circuit.GraphicObject;
import utils.circuit.ObjectMap;
import utils.circuit.Pits;
import utils.circuit.Reliefs;
import utils.circuit.Segment;
import utils.circuit.Surface;
import utils.circuit.TerrainGeneration;
import utils.circuit.TrackObject;

/**
 * What the track model, the track writer and the checks need from the editor: the
 * track and the settings of the game it's edited for. The editor's window is one;
 * a command line checker can be another, without a window.
 */
public interface TrackContext
{
	/** @return the track */
	TrackData getTrackData();

	/** @return the game the track is edited for */
	GameType getGameType();

	/** @return the game's data directory, or null when not set */
	String getDataDirectory();

	/** @return the game's local directory (Speed Dreams'), or null when it has none */
	String getLocalDirectory();

	/** @return the game's default surfaces, from its data/tracks/surfaces.xml */
	Vector<Surface> getDefaultSurfaces();

	/** @return the game's default objects, from its data/tracks/objects.xml */
	Vector<TrackObject> getDefaultObjects();

	/** @return whether objects of the game's default objects are checked too */
	boolean getCheckDefaultObjects();

	/**
	 * @return the folders the game finds the track's own textures and 3D model in, in
	 *         the order it looks, then the other folders given that aren't null
	 */
	String[] getTrackFolders(String... more);

	/** @return why the game won't list the track where it is, or null */
	String getTrackPlacementProblem();

	/** @return the track's pits */
	default Pits getPits()
	{
		return getTrackData().getMainTrack().getPits();
	}

	/** @return the track's reliefs */
	default Reliefs getReliefs()
	{
		return getTrackData().getReliefs();
	}

	/** @return the track's terrain generation */
	default TerrainGeneration getTerrainGeneration()
	{
		return getTrackData().getTerrainGeneration();
	}

	/** @return the track's object maps */
	default Vector<ObjectMap> getObjectMaps()
	{
		return getTrackData().getObjectMaps();
	}

	/**
	 * @return whether the track can have objects placed one by one (Terrain
	 *         Generation's Objects): Speed Dreams'; CSR, experimental (CSR doesn't
	 *         build them yet)
	 */
	default boolean hasGraphicObjects()
	{
		return getGameType().hasGraphicObjects() || getCsrExperimental();
	}

	/** @return the track's graphic objects */
	default Vector<GraphicObject> getGraphicObjects()
	{
		return getTrackData().getGraphicObjects();
	}

	/** @return the track's segment of that name, or null */
	default Segment getSegment(String name)
	{
		return getTrackData().getSegments().getSegment(name);
	}

	/** @return whether the track is edited for Cars Sports Racing */
	default boolean getCarsSportsRacing()
	{
		return getGameType() == GameType.CARS_SPORTS_RACING;
	}

	/** @return whether the experimental preference for variable-width borders is on */
	default boolean getVariableBorderWidthPreference()
	{
		return false;
	}

	/**
	 * @return whether CSR's experimental features are on: the preference counts only
	 *         when the game is CSR, so it stays set for when CSR is chosen again
	 */
	default boolean getCsrExperimental()
	{
		return getCarsSportsRacing() && getVariableBorderWidthPreference();
	}

	/**
	 * @return whether pits across the start line have to start a whole number of pits
	 *         before it for the pit boxes painted after it to line up with them:
	 *         trackgen starts the pit side's texture again at the line. The trackgen
	 *         CSR's experimental features are for starts it at the first pit instead
	 */
	default boolean getPitsLineUpAtStart()
	{
		return !getCsrExperimental();
	}

	/**
	 * @return whether the track has a Georeference (where it is on the earth), for
	 *         every game: kept in the track's file where it can be (see
	 *         keepsGeoreference), else in its project file. The barriers and the
	 *         background image from OpenStreetMap and the map services are placed by it.
	 */
	default boolean hasGeoreference()
	{
		return true;
	}

	/**
	 * @return whether the track's file keeps the Georeference: TORCS reads one; CSR's
	 *         file carries it with the experimental preference on (for the tools that
	 *         place the track on a map). Otherwise (Speed Dreams, CSR without the
	 *         preference) it's kept in the project file.
	 */
	default boolean keepsGeoreference()
	{
		return getGameType() == GameType.TORCS || getCsrExperimental();
	}

	/**
	 * @return whether a segment's borders can have a start and an end width: CSR's
	 *         version 4 track loader reads "start width" and "end width" in a segment's
	 *         Border (like a side's), and the editor uses them when the experimental
	 *         preference is on
	 */
	default boolean getVariableBorderWidth()
	{
		return getCsrExperimental() && getTrackData() != null
			&& getTrackData().getHeader().getVersion() == 4;
	}

	/**
	 * @return whether the main track's width can vary: a segment's "width start
	 *         left", "width start right", "width end left" and "width end right"
	 *         (half widths from the center line). The same experimental CSR
	 *         preference as the borders' (see getVariableBorderWidth): CSR's version 4
	 *         track only. When it's off the track is built with the Main Track
	 *         width all round, and the file keeps the values it has.
	 */
	default boolean getVariableTrackWidth()
	{
		return getVariableBorderWidth();
	}
}
