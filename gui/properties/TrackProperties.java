/*
 *   TrackProperties.java
 *   Created on 27 ??? 2005
 *
 *    The TrackProperties.java is part of TrackEditor-0.3.1.
 *
 *    TrackEditor-0.3.1 is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    TrackEditor-0.3.1 is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 *
 *    You should have received a copy of the GNU General Public License
 *    along with TrackEditor-0.3.1; if not, write to the Free Software
 *    Foundation, Inc., 59 Temple Place, Suite 330, Boston, MA  02111-1307  USA
 */
package gui.properties;

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.Arrays;
import java.util.Collections;
import java.util.Vector;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;

import gui.EditorFrame;
import utils.MutableDouble;
import utils.MutableString;
import utils.SurfaceComboBox;
import utils.circuit.MainTrack;
import utils.circuit.Segment;
import utils.circuit.SegmentSide;

/**
 * @author babis
 *
 * TODO To change the template for this generated type comment go to
 * Window - Preferences - Java - Code Style - Code Templates
 */
public class TrackProperties extends PropertyPanel
{
	private static final long serialVersionUID = 1L;

	private JLabel				widthLabel					= new JLabel();
	private JTextField			widthTextField				= hintTextField("15.0 (default)");
	private JLabel				surfaceLabel				= new JLabel();
	private SurfaceComboBox		surfaceComboBox				= null;
	private JLabel				profilLabel					= new JLabel();
	private JComboBox<String>	profilComboBox				= null;
	private JLabel				profilStepsLengthLabel		= new JLabel();
	private JTextField			profilStepsLengthTextField	= hintTextField("0.0 (default)");
	private JLabel				racelineWidthscaleLabel		= new JLabel();
	private JTextField			racelineWidthscaleTextField	= hintTextField("1.0 (default)");
	private JLabel				racelineIntLabel			= new JLabel();
	private JTextField			racelineIntTextField		= hintTextField("2.0 (default)");
	private JLabel				racelineExtLabel			= new JLabel();
	private JTextField			racelineExtTextField		= hintTextField("2.0 (default)");
	private JTabbedPane			tabbedPane					= null;

	private String[]			roadSurfaceItems			=
	{"asphalt-lines", "asphalt-l-left", "asphalt-l-right",
     "asphalt-l-both", "asphalt-pits", "asphalt", "dirt", "dirt-b", "asphalt2", "road1", "road1-pits",
     "road1-asphalt", "asphalt-road1", "b-road1", "b-road1-l2", "b-road1-l2p", "concrete", "concrete2",
     "concrete3", "b-asphalt", "b-asphalt-l1", "b-asphalt-l1p", "asphalt2-lines", "asphalt2-l-left",
     "asphalt2-l-right", "asphalt2-l-both", "grass", "grass3", "grass5", "grass6", "grass7", "gravel", "sand3",
     "sand", "curb-5cm-r", "curb-5cm-l", "curb-l", "tar-grass3-l", "tar-grass3-r", "tar-sand", "b-road1-grass6",
     "b-road1-grass6-l2", "b-road1-gravel-l2", "b-road1-sand3", "b-road1-sand3-l2", "b-asphalt-grass7",
     "b-asphalt-grass7-l1", "b-asphalt-grass6", "b-asphalt-grass6-l1", "b-asphalt-sand3", "b-asphalt-sand3-l1",
     "barrier", "barrier2", "barrier-turn", "barrier-grille", "wall", "wall2", "tire-wall"};
	private Vector<String>		roadSurfaceVector			= new Vector<String>(Arrays.asList(roadSurfaceItems));

	// "none" says what the game does without a value
	private String[]			borderStyleItems			= {"none (plan)", "plan", "curb", "wall"};
	
	private String[]			borderSurfaceItems			=
	{"curb-5cm-r", "curb-5cm-l", "curb-l", "tar-grass3-l",
	 "tar-grass3-r", "tar-sand", "b-road1-grass6", "b-road1-grass6-l2", "b-road1-gravel-l2", "b-road1-sand3",
	 "b-road1-sand3-l2", "b-asphalt-grass7", "b-asphalt-grass7-l1", "b-asphalt-grass6", "b-asphalt-grass6-l1",
	 "b-asphalt-sand3", "b-asphalt-sand3-l1", "grass", "grass3", "grass5", "grass6", "grass7", "gravel",
	 "sand3", "sand", "asphalt-lines", "asphalt-l-left", "asphalt-l-right", "asphalt-l-both", "asphalt-pits",
	 "asphalt", "dirt", "dirt-b", "asphalt2", "road1", "road1-pits", "road1-asphalt", "asphalt-road1",
	 "b-road1", "b-road1-l2", "b-road1-l2p", "concrete", "concrete2", "concrete3", "b-asphalt", "b-asphalt-l1",
	 "b-asphalt-l1p", "asphalt2-lines", "asphalt2-l-left", "asphalt2-l-right", "asphalt2-l-both", "barrier",
	 "barrier2", "barrier-turn", "barrier-grille", "wall", "wall2", "tire-wall"};
	private Vector<String>		borderSurfaceVector			= new Vector<String>(Arrays.asList(borderSurfaceItems));
	private String[]			sideSurfaceItems			=
	{"grass", "grass3", "grass5", "grass6", "grass7", "gravel",
	 "sand3", "sand", "asphalt-lines", "asphalt-l-left", "asphalt-l-right", "asphalt-l-both", "asphalt-pits",
	 "asphalt", "dirt", "dirt-b", "asphalt2", "road1", "road1-pits", "road1-asphalt", "asphalt-road1",
	 "b-road1", "b-road1-l2", "b-road1-l2p", "concrete", "concrete2", "concrete3", "b-asphalt", "b-asphalt-l1",
	 "b-asphalt-l1p", "asphalt2-lines", "asphalt2-l-left", "asphalt2-l-right", "asphalt2-l-both", "curb-5cm-r",
	 "curb-5cm-l", "curb-l", "tar-grass3-l", "tar-grass3-r", "tar-sand", "b-road1-grass6", "b-road1-grass6-l2",
	 "b-road1-gravel-l2", "b-road1-sand3", "b-road1-sand3-l2", "b-asphalt-grass7", "b-asphalt-grass7-l1",
	 "b-asphalt-grass6", "b-asphalt-grass6-l1", "b-asphalt-sand3", "b-asphalt-sand3-l1", "barrier", "barrier2",
	 "barrier-turn", "barrier-grille", "wall", "wall2", "tire-wall"};
	private Vector<String>		sideSurfaceVector			= new Vector<String>(Arrays.asList(sideSurfaceItems));
	private String[]			barrierStyleItems			= {"none (fence)", "fence", "fence1", "fence2", "wall"};
	// only Speed Dreams has fence1/fence2 (for the others they are written as fence)
	private String[]			basicBarrierStyleItems		= {"none (fence)", "fence", "wall"};
	private String[]			barrierSurfaceItems			=
	{"barrier", "barrier2", "barrier-turn", "barrier-grille",
	 "wall", "wall2", "tire-wall", "asphalt-lines", "asphalt-l-left", "asphalt-l-right", "asphalt-l-both",
	 "asphalt-pits", "asphalt", "dirt", "dirt-b", "asphalt2", "road1", "road1-pits", "road1-asphalt",
	 "asphalt-road1", "b-road1", "b-road1-l2", "b-road1-l2p", "concrete", "concrete2", "concrete3", "b-asphalt",
	 "b-asphalt-l1", "b-asphalt-l1p", "asphalt2-lines", "asphalt2-l-left", "asphalt2-l-right",
	 "asphalt2-l-both", "curb-5cm-r", "curb-5cm-l", "curb-l", "tar-grass3-l", "tar-grass3-r", "tar-sand",
	 "b-road1-grass6", "b-road1-grass6-l2", "b-road1-gravel-l2", "b-road1-sand3", "b-road1-sand3-l2",
	 "b-asphalt-grass7", "b-asphalt-grass7-l1", "b-asphalt-grass6", "b-asphalt-grass6-l1", "b-asphalt-sand3",
	 "b-asphalt-sand3-l1", "grass", "grass3", "grass5", "grass6", "grass7", "gravel", "sand3", "sand"};
	private Vector<String>		barrierSurfaceVector		= new Vector<String>(Arrays.asList(barrierSurfaceItems));

	/**
	 *
	 */
	/**
	 * @return the barrier styles for the current game type. Only a Speed Dreams track
	 * gets fence1/fence2, but a style already set (read from a Speed Dreams track) stays
	 * listed so opening the dialog doesn't change it.
	 */
	private String[] getBarrierStyleItems(String currentStyle)
	{
		if (getEditorFrame().getGameType().hasFence1Fence2())
			return barrierStyleItems;

		if (currentStyle != null && (currentStyle.equals("fence1") || currentStyle.equals("fence2")))
		{
			String[] items = java.util.Arrays.copyOf(basicBarrierStyleItems, basicBarrierStyleItems.length + 1);
			items[items.length - 1] = currentStyle;
			return items;
		}

		return basicBarrierStyleItems;
	}

	public TrackProperties(EditorFrame editorFrame)
	{
		super(editorFrame);
		initialize();
	}

	/**
	 * This method initializes this
	 *
	 * @return void
	 */
	private void initialize()
	{
		addDefaultSurfaces(roadSurfaceVector);
		addDefaultSurfaces(sideSurfaceVector);
		addDefaultSurfaces(borderSurfaceVector);
		addDefaultSurfaces(barrierSurfaceVector);
		// no surface: the game's default, first
		roadSurfaceVector.add(0, "none (asphalt)");
		sideSurfaceVector.add(0, "none (grass)");
		borderSurfaceVector.add(0, "none (grass)");
		barrierSurfaceVector.add(0, "none (barrier)");
		
		this.setLayout(null);
		this.setBorder(javax.swing.BorderFactory.createEtchedBorder(javax.swing.border.EtchedBorder.LOWERED));

		addLabel(this, 0, widthLabel, "Width", 140);
		addLabel(this, 1, surfaceLabel, "Surface", 140);
		addLabel(this, 2, profilLabel, "Profil", 140);
		addLabel(this, 3, profilStepsLengthLabel, "Profil Steps Length", 140);
		addLabel(this, 4, racelineWidthscaleLabel, "Raceline Width Scale", 140);
		addLabel(this, 5, racelineIntLabel, "Raceline Int", 140);
		addLabel(this, 6, racelineExtLabel, "Raceline Ext", 140);

		addTextField(this, 0, widthTextField, getEditorFrame().getTrackData().getMainTrack().getWidth(), 150, 125);
		showFileText(widthTextField, null, "Main Track/width");
		listen(widthTextField, this::showWidth);
		showWidth();

		this.add(getSurfaceComboBox(), null);
		this.add(getProfilComboBox(), null);

		addTextField(this, 3, profilStepsLengthTextField, getEditorFrame().getTrackData().getMainTrack().getProfilStepsLength(), 150, 125);
		showFileText(profilStepsLengthTextField, null, "Main Track/profil steps length");
		listen(profilStepsLengthTextField, this::showStepsLength);
		showStepsLength();
		addTextField(this, 4, racelineWidthscaleTextField, getEditorFrame().getTrackData().getMainTrack().getRacelineWidthscale(), 150, 125);
		showFileText(racelineWidthscaleTextField, null, "Main Track/raceline widthscale");
		addTextField(this, 5, racelineIntTextField, getEditorFrame().getTrackData().getMainTrack().getRacelineInt(), 150, 125);
		showFileText(racelineIntTextField, null, "Main Track/raceline int");
		addTextField(this, 6, racelineExtTextField, getEditorFrame().getTrackData().getMainTrack().getRacelineExt(), 150, 125);
		showFileText(racelineExtTextField, null, "Main Track/raceline ext");

		this.add(getTabbedPane(), null);
	}

	/**
	 * @return whether text is a width the track can't have (0 or less), so Ok
	 *         doesn't use it
	 */
	private static boolean badWidth(String text)
	{
		try
		{
			return Double.parseDouble(text.trim()) <= 0;
		}
		catch (NumberFormatException e)
		{
			return false;
		}
	}

	/** A width of 0 or less is shown in red, with why in its tool tip */
	private void showWidth()
	{
		double width = getEditorFrame().getTrackData().getMainTrack().getWidth();
		boolean keeps = !Double.isNaN(width) && width > 0;
		showNotUsed(widthTextField, !badWidth(numberText(widthTextField)) ? null
			: "the track needs a width greater than 0. "
			+ (keeps ? "Ok keeps the width " + width + " m." : "Enter a width, or clear the box to use the default ("
			+ MainTrack.GAME_DEFAULT_WIDTH + " m)."));
	}

	/**
	 * @return whether text is a profil steps length the editor doesn't allow (less
	 *         than Segment.MIN_PROFIL_STEPS_LENGTH, except 0 for none), so Ok
	 *         doesn't use it: the segment editor refuses it too
	 */
	private static boolean badStepsLength(String text)
	{
		try
		{
			double value = Double.parseDouble(text.trim());
			return value != 0 && value < Segment.MIN_PROFIL_STEPS_LENGTH;
		}
		catch (NumberFormatException e)
		{
			return false;
		}
	}

	/** A profil steps length the editor doesn't allow is shown in red, with why in its tool tip */
	private void showStepsLength()
	{
		double length = getEditorFrame().getTrackData().getMainTrack().getProfilStepsLength();
		boolean keeps = Double.isNaN(length) || length == 0 || length >= Segment.MIN_PROFIL_STEPS_LENGTH;
		showNotUsed(profilStepsLengthTextField, !badStepsLength(numberText(profilStepsLengthTextField)) ? null
			: "it must be 0 (none), or at least " + Segment.MIN_PROFIL_STEPS_LENGTH
			+ " m: a shorter one builds each segment in very many steps. "
			+ (!keeps ? "Enter a length, or clear the box for none." : Double.isNaN(length) ? "Ok keeps it unset."
			: "Ok keeps " + length + " m."));
	}

	/** Shows the field in red with why it isn't used in its tool tip, or as usual when why is null */
	private static void showNotUsed(JTextField field, String why)
	{
		if (why != null)
		{
			field.setForeground(java.awt.Color.RED);
			field.setToolTipText("<html><body style='width: 300px'><font color=red><b>Not used:</b> "
				+ why + "</font></body></html>");
		}
		else if (!showFileTextTip(field))
		{
			field.setForeground(javax.swing.UIManager.getColor("TextField.foreground"));
			field.setToolTipText(null);
		}
	}

	/** Runs show whenever the field's text changes */
	private static void listen(JTextField field, final Runnable show)
	{
		field.getDocument().addDocumentListener(new javax.swing.event.DocumentListener()
		{
			public void insertUpdate(javax.swing.event.DocumentEvent e)
			{
				show.run();
			}

			public void removeUpdate(javax.swing.event.DocumentEvent e)
			{
				show.run();
			}

			public void changedUpdate(javax.swing.event.DocumentEvent e)
			{
				show.run();
			}
		});
	}

	/**
	 * The surfaces the track can use: the default ones (the names it starts with,
	 * when the game's surfaces file wasn't found) only when it includes them, and
	 * its own
	 */
	private void addDefaultSurfaces(Vector<String> surfaceVector)
	{
		String[] fallback = surfaceVector.toArray(new String[0]);
		surfaceVector.clear();
		surfaceVector.addAll(getEditorFrame().getUsableSurfaceNames(fallback));
		Collections.sort(surfaceVector);
	}

	private void addSurface(Vector<String> surfaceVector, String surface)
	{
		// add this surface if it's not found in default list
		if (surface != null)
		{
			boolean found = false;
			for (int i = 0; i < surfaceVector.size(); i++)
			{
				if (surfaceVector.elementAt(i).equals(surface))
				{
					found = true;
					break;
				}
			}
			if (!found)
			{
				surfaceVector.add(surface);
				// the "none" choice stays first
				int first = !surfaceVector.isEmpty() && isNone(surfaceVector.get(0)) ? 1 : 0;
				Collections.sort(surfaceVector.subList(first, surfaceVector.size()));
			}
		}
	}

	/**
	 * This method initializes surfaceComboBox
	 *
	 * @return javax.swing.JComboBox
	 */
	private SurfaceComboBox getSurfaceComboBox()
	{
		if (surfaceComboBox == null)
		{
			String newSurface = getEditorFrame().getTrackData().getMainTrack().getSurface();
			addSurface(roadSurfaceVector, newSurface);			
			surfaceComboBox = new SurfaceComboBox(getEditorFrame(), roadSurfaceVector);
			surfaceComboBox.setBounds(150, 37, 200, 23);
			selectItem(surfaceComboBox, newSurface);
		}
		return surfaceComboBox;
	}

	/**
	 * This method initializes profilComboBox
	 *
	 * @return javax.swing.JComboBox
	 */
	private JComboBox<String> getProfilComboBox()
	{
		if (profilComboBox == null)
		{
			// the games don't read the Main Track's profil: a segment's is spline when not set
			String[] items = {"none (ignored)", "linear", "spline"};
			profilComboBox = new JComboBox<String>(items);
			profilComboBox.setBounds(150, 64, 125, 23);
			selectItem(profilComboBox, getEditorFrame().getTrackData().getMainTrack().getProfil());
		}
		return profilComboBox;
	}

	/**
	 * This method initializes tabbedPane
	 *
	 * @return javax.swing.JTabbedPane
	 */
	private JTabbedPane getTabbedPane()
	{
		if (tabbedPane == null)
		{
			tabbedPane = new JTabbedPane();
			tabbedPane.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
			tabbedPane.setBounds(10, 205, 510, 337);

			tabbedPane.addTab("Left", null, new SidePanel(getEditorFrame().getTrackData().getMainTrack().getLeft()), null);
			tabbedPane.addTab("Right", null, new SidePanel(getEditorFrame().getTrackData().getMainTrack().getRight()), null);
		}
		return tabbedPane;
	}

	private class SidePanel extends JPanel
	{
		private static final long serialVersionUID = 1L;

		private SegmentSide 		side;

		/**
		 * @return a key's paths for this side: in version 4 its section's ("Main
		 *         Track/Left Border/width"), in version 3 the Main Track's ("Main
		 *         Track/lborder width")
		 */
		private String[] sideKeys(String section, String key)
		{
			boolean left = side == getEditorFrame().getTrackData().getMainTrack().getLeft();
			return new String[] { "Main Track/" + (left ? "Left " : "Right ") + section + "/" + key,
				"Main Track/" + (left ? "l" : "r") + section.toLowerCase() + " " + key };
		}
		private JLabel				sideWidthLabel				= new JLabel();
		private JTextField 			sideWidthTextField			= hintTextField("0.0 (default)");
		private JLabel				sideSurfaceLabel			= new JLabel();
		private SurfaceComboBox		sideSurfaceComboBox			= null;
		private JLabel				sideBankingTypeLabel		= new JLabel();
		private JComboBox<String>	sideBankingTypeComboBox		= null;
		private JLabel				borderWidthLabel			= new JLabel();
		private JTextField			borderWidthTextField		= hintTextField("0.0 (default)");
		private JLabel				borderHeightLabel			= new JLabel();
		// a plan border has no height
		private JTextField			borderHeightTextField		= hintTextField(() -> "curb".equals(style(this.borderStyleComboBox))
			|| "wall".equals(style(this.borderStyleComboBox)) ? "0.0 (default)" : "0.0 (plan: always 0)");
		private JLabel				borderSurfaceLabel			= new JLabel();
		private SurfaceComboBox		borderSurfaceComboBox		= null;
		private JLabel				borderStyleLabel			= new JLabel();
		private JComboBox<String>	borderStyleComboBox			= null;
		private JLabel				barrierWidthLabel			= new JLabel();
		// only a wall has a width
		private JTextField			barrierWidthTextField		= hintTextField(() -> "wall".equals(style(this.barrierStyleComboBox))
			? "0.5 (default)" : "0.0 (fence: always 0)");
		private JLabel				barrierHeightLabel			= new JLabel();
		// version 3 tracks' barriers are higher
		private JTextField			barrierHeightTextField		= hintTextField(() -> getEditorFrame().getTrackData().getHeader()
			.getVersion() == 3 ? "1.0 (default)" : "0.6 (default)");
		private JLabel				barrierSurfaceLabel			= new JLabel();
		private SurfaceComboBox		barrierSurfaceComboBox		= null;
		private JLabel				barrierStyleLabel			= new JLabel();
		private JComboBox<String>	barrierStyleComboBox		= null;
		private boolean				initialized					= false;

		/**
		 *
		 */
		public SidePanel(SegmentSide side)
		{
			super();
			this.side = side;
			initialize();
		}

		/**
		 *
		 */
		private void initialize()
		{
			setLayout(null);
			
			// the Main Track has only one side width: segments have start and end widths
			addLabel(this, 0, sideWidthLabel, "Side Width", 140);
			addLabel(this, 1, sideSurfaceLabel, "Side Surface", 140);
			addLabel(this, 2, sideBankingTypeLabel, "Side Banking Type", 140);
			addLabel(this, 3, borderWidthLabel, "Border Width", 140);
			addLabel(this, 4, borderHeightLabel, "Border Height", 140);
			addLabel(this, 5, borderSurfaceLabel, "Border Surface", 140);
			addLabel(this, 6, borderStyleLabel, "Border Style", 140);
			addLabel(this, 7, barrierWidthLabel, "Barrier Width", 140);
			addLabel(this, 8, barrierHeightLabel, "Barrier Height", 140);
			addLabel(this, 9, barrierSurfaceLabel, "Barrier Surface", 140);
			addLabel(this, 10, barrierStyleLabel, "Barrier Style", 140);
			
			addTextField(this, 0, sideWidthTextField, side.getMainTrackSideWidth(), 150, 125);
			showFileText(sideWidthTextField, null, sideKeys("Side", "width"));

			add(getSideSurfaceComboBox(), null);
			add(getSideBankingTypeComboBox(), null);

			addTextField(this, 3, borderWidthTextField, side.getBorderWidth(), 150, 125);
			showFileText(borderWidthTextField, null, sideKeys("Border", "width"));
			addTextField(this, 4, borderHeightTextField, side.getBorderHeight(), 150, 125);
			showFileText(borderHeightTextField, null, sideKeys("Border", "height"));

			add(getBorderSurfaceComboBox(), null);
			add(getBorderStyleComboBox(), null);

			addTextField(this, 7, barrierWidthTextField, side.getBarrierWidth(), 150, 125);
			showFileText(barrierWidthTextField, null, sideKeys("Barrier", "width"));
			addTextField(this, 8, barrierHeightTextField, side.getBarrierHeight(), 150, 125);
			showFileText(barrierHeightTextField, null, sideKeys("Barrier", "height"));

			add(getBarrierSurfaceComboBox(), null);
			add(getBarrierStyleComboBox(), null);

			switch (style(borderStyleComboBox))
			{
			case "none":
				borderWidthTextField.setEnabled(false);
				borderHeightTextField.setEnabled(false);
				borderSurfaceComboBox.setEnabled(false);
				break;
			case "plan":
				borderWidthTextField.setEnabled(true);
				borderHeightTextField.setEnabled(false);
				borderSurfaceComboBox.setEnabled(true);
				break;
			case "wall":
				borderWidthTextField.setEnabled(true);
				borderHeightTextField.setEnabled(true);
				borderSurfaceComboBox.setEnabled(true);
				break;
			case "curb":
				borderWidthTextField.setEnabled(true);
				borderHeightTextField.setEnabled(true);
				borderSurfaceComboBox.setEnabled(true);
				break;
			}
			switch (style(barrierStyleComboBox))
			{
			case "none":
				barrierWidthTextField.setEnabled(false);
				barrierHeightTextField.setEnabled(false);
				barrierSurfaceComboBox.setEnabled(false);
				break;
			case "fence":
			case "fence1":
			case "fence2":
				barrierWidthTextField.setEnabled(false);
				barrierHeightTextField.setEnabled(true);
				barrierSurfaceComboBox.setEnabled(true);
				break;
			case "wall":
				barrierWidthTextField.setEnabled(true);
				barrierHeightTextField.setEnabled(true);
				barrierSurfaceComboBox.setEnabled(true);
				break;
			}

			// a plan border has no height and a fence no width: one the file gives
			// shows why it shouldn't
			listen(borderHeightTextField, this::showPlanBorderHeight);
			listen(barrierWidthTextField, this::showFenceBarrierWidth);
			showPlanBorderHeight();
			showFenceBarrierWidth();
			initialized = true;
		}

		/**
		 * A plan border has no height (except in TORCS, which keeps it for the
		 * borders after it), and no style is plan: see showIgnored.
		 */
		private void showPlanBorderHeight()
		{
			String style = style(borderStyleComboBox);
			boolean plan = getEditorFrame().getGameType().planBorderResetsHeight()
				&& ("none".equals(style) || "plan".equals(style));
			showIgnored(borderHeightTextField, plan,
				"A plan border always has a height of 0, so this value isn't needed. Clear it.",
				"A plan border has no height: the game ignores %s and uses 0. Clear it, or set the border style to curb or wall");
		}

		/**
		 * A fence has no width, and no style is a fence (fence1 and fence2 are
		 * fences only in Speed Dreams version 4 tracks, as Check says): see
		 * showIgnored.
		 */
		private void showFenceBarrierWidth()
		{
			String style = style(barrierStyleComboBox);
			boolean fence1Fence2 = getEditorFrame().getGameType().hasFence1Fence2()
				&& getEditorFrame().getTrackData().getHeader().getVersion() != 3;
			boolean fence = "none".equals(style) || "fence".equals(style)
				|| (fence1Fence2 && ("fence1".equals(style) || "fence2".equals(style)));
			showIgnored(barrierWidthTextField, fence,
				"A fence always has a width of 0, so this value isn't needed. Clear it.",
				"A fence has no width: the game ignores %s and uses 0. Clear it, or set the barrier style to wall");
		}

		/**
		 * A value the style doesn't have shouldn't be set: the game ignores it and
		 * uses 0. One other than 0 is shown in red, and 0 is only redundant; either
		 * way the field can be used until it is cleared, and then it's disabled.
		 *
		 * @param ignored whether the style has no such value
		 * @param redundant the tool tip for 0
		 * @param wrong the tool tip for another value, with %s for it
		 */
		private void showIgnored(JTextField field, boolean ignored, String redundant, String wrong)
		{
			String text = field.getText().trim();
			if (!ignored || text.isEmpty())
			{
				if (!ignored && showFileTextTip(field))
					return;
				field.setForeground(javax.swing.UIManager.getColor("TextField.foreground"));
				field.setToolTipText(null);
				if (ignored)
					field.setEnabled(false);
				return;
			}

			field.setEnabled(true);
			double value;
			try
			{
				value = Double.parseDouble(text);
			}
			catch (NumberFormatException e)
			{
				value = Double.NaN;
			}
			if (value == 0)
			{
				field.setForeground(javax.swing.UIManager.getColor("TextField.foreground"));
				field.setToolTipText(redundant);
			}
			else
			{
				field.setForeground(java.awt.Color.RED);
				field.setToolTipText(String.format(wrong, text));
			}
		}

		/** @return the style chosen, "none" for none, or null before the list is made */
		private String style(JComboBox<String> comboBox)
		{
			if (comboBox == null)
				return null;
			Object item = comboBox.getSelectedItem();
			return item == null || isNone(item) ? "none" : item.toString();
		}

		/**
		 * This method initializes sideSurfaceComboBox
		 *
		 * @return utils.SurfaceComboBox
		 */
		private SurfaceComboBox getSideSurfaceComboBox()
		{
			if (sideSurfaceComboBox == null)
			{
				addSurface(sideSurfaceVector, side.getSideSurface());
				sideSurfaceComboBox = new SurfaceComboBox(getEditorFrame(), sideSurfaceVector);
				sideSurfaceComboBox.setBounds(150, 37, 200, 23);
				selectItem(sideSurfaceComboBox, side.getSideSurface());
				sideSurfaceComboBox.addActionListener(new ActionListener()
				{
					public void actionPerformed(ActionEvent e)
					{
						// the track changes on Ok (exit), so Cancel leaves it alone
					}
				});
			}
			return sideSurfaceComboBox;
		}

		/**
		 * This method initializes sideBankingTypeComboBox
		 *
		 * @return javax.swing.JComboBox
		 */
		private JComboBox<String> getSideBankingTypeComboBox()
		{
			if (sideBankingTypeComboBox == null)
			{
				String[] items = {"none (level)", "level", "tangent"};
				sideBankingTypeComboBox = new JComboBox<String>();
				sideBankingTypeComboBox.setBounds(150, 64, 125, 23);
				sideBankingTypeComboBox.setModel(new DefaultComboBoxModel<String>(items));
				selectItem(sideBankingTypeComboBox, side.getSideBankingType());
				sideBankingTypeComboBox.addActionListener(new ActionListener()
				{
					public void actionPerformed(ActionEvent e)
					{
						// the track changes on Ok (exit), so Cancel leaves it alone
					}
				});
			}
			return sideBankingTypeComboBox;
		}

		/**
		 * This method initializes borderSurfaceComboBox
		 *
		 * @return utils.SurfaceComboBox
		 */
		private SurfaceComboBox getBorderSurfaceComboBox()
		{
			if (borderSurfaceComboBox == null)
			{
				addSurface(borderSurfaceVector, side.getBorderSurface());
				borderSurfaceComboBox = new SurfaceComboBox(getEditorFrame(), borderSurfaceVector);
				borderSurfaceComboBox.setBounds(150, 145, 200, 23);
				selectItem(borderSurfaceComboBox, side.getBorderSurface());
				borderSurfaceComboBox.addActionListener(new ActionListener()
				{
					public void actionPerformed(ActionEvent e)
					{
						// the track changes on Ok (exit), so Cancel leaves it alone
					}
				});
			}
			return borderSurfaceComboBox;
		}

		/**
		 * This method initializes borderStyleComboBox
		 *
		 * @return javax.swing.JComboBox
		 */
		private JComboBox<String> getBorderStyleComboBox()
		{
			if (borderStyleComboBox == null)
			{
				borderStyleComboBox = new JComboBox<String>();
				borderStyleComboBox.setBounds(150, 172, 125, 23);
				borderStyleComboBox.setModel(new DefaultComboBoxModel<String>(borderStyleItems));
				String style = side.getBorderStyle();
				selectItem(borderStyleComboBox, style);
				borderStyleComboBox.addActionListener(new ActionListener()
				{
					public void actionPerformed(ActionEvent e)
					{
						// the track changes on Ok (exit), so Cancel leaves it alone
						
						if (!initialized)
							return;
						borderHeightTextField.repaint();

						switch (style(borderStyleComboBox))
						{
						case "none":
							borderWidthTextField.setText(null);
							borderWidthTextField.setEnabled(false);
							borderHeightTextField.setText(null);
							borderHeightTextField.setEnabled(false);
							borderSurfaceComboBox.setEnabled(false);
							borderSurfaceComboBox.setSelectedIndex(0);
							break;
						case "plan":
							borderWidthTextField.setEnabled(true);
							borderWidthTextField.setText(Double.toString(SegmentSide.DEFAULT_BORDER_PLAN_WIDTH));
							// no height: a plan border has none
							borderHeightTextField.setEnabled(false);
							borderHeightTextField.setText(null);
							borderSurfaceComboBox.setEnabled(true);
							if (side.isRight())
							{
								borderSurfaceComboBox.setSelectedItem(SegmentSide.DEFAULT_BORDER_PLAN_RIGHT_SURFACE);
							}
							else
							{
								borderSurfaceComboBox.setSelectedItem(SegmentSide.DEFAULT_BORDER_PLAN_LEFT_SURFACE);
							}
							break;
						case "wall":
							borderWidthTextField.setEnabled(true);
							borderWidthTextField.setText(Double.toString(SegmentSide.DEFAULT_BORDER_WALL_WIDTH));
							borderHeightTextField.setEnabled(true);
							borderHeightTextField.setText(Double.toString(SegmentSide.DEFAULT_BORDER_WALL_HEIGHT));
							borderSurfaceComboBox.setEnabled(true);
							borderSurfaceComboBox.setSelectedItem(SegmentSide.DEFAULT_BORDER_WALL_SURFACE);
							break;
						case "curb":
							borderWidthTextField.setEnabled(true);
							borderWidthTextField.setText(Double.toString(SegmentSide.DEFAULT_BORDER_CURB_WIDTH));
							borderHeightTextField.setEnabled(true);
							borderHeightTextField.setText(Double.toString(SegmentSide.DEFAULT_BORDER_CURB_HEIGHT));
							borderSurfaceComboBox.setEnabled(true);
							if (side.isRight())
							{
								borderSurfaceComboBox.setSelectedItem(SegmentSide.DEFAULT_BORDER_CURB_RIGHT_SURFACE);
							}
							else
							{
								borderSurfaceComboBox.setSelectedItem(SegmentSide.DEFAULT_BORDER_CURB_LEFT_SURFACE);
							}
							break;
						}
						showPlanBorderHeight();
					}
				});
			}
			return borderStyleComboBox;
		}

		/**
		 * This method initializes barrierSurfaceComboBox
		 *
		 * @return utils.SurfaceComboBox
		 */
		private SurfaceComboBox getBarrierSurfaceComboBox()
		{
			if (barrierSurfaceComboBox == null)
			{
				addSurface(barrierSurfaceVector, side.getBarrierSurface());
				barrierSurfaceComboBox = new SurfaceComboBox(getEditorFrame(), barrierSurfaceVector);
				barrierSurfaceComboBox.setBounds(150, 253, 200, 23);
				selectItem(barrierSurfaceComboBox, side.getBarrierSurface());
				barrierSurfaceComboBox.addActionListener(new ActionListener()
				{
					public void actionPerformed(ActionEvent e)
					{
						// the track changes on Ok (exit), so Cancel leaves it alone
					}
				});
			}
			return barrierSurfaceComboBox;
		}

		/**
		 * This method initializes barrierStyleComboBox
		 *
		 * @return javax.swing.JComboBox
		 */
		private JComboBox<String> getBarrierStyleComboBox()
		{
			if (barrierStyleComboBox == null)
			{
				barrierStyleComboBox = new JComboBox<String>();
				barrierStyleComboBox.setBounds(150, 280, 125, 23);
				String style = side.getBarrierStyle();
				barrierStyleComboBox.setModel(new DefaultComboBoxModel<String>(getBarrierStyleItems(style)));
				selectItem(barrierStyleComboBox, style);
				barrierStyleComboBox.addActionListener(new ActionListener()
				{
					public void actionPerformed(ActionEvent e)
					{
						// the track changes on Ok (exit), so Cancel leaves it alone
						
						if (!initialized)
							return;
						barrierWidthTextField.repaint();

						switch (style(barrierStyleComboBox))
						{
						case "none":
							barrierWidthTextField.setEnabled(false);
							barrierWidthTextField.setText(null);
							barrierHeightTextField.setText(null);
							barrierHeightTextField.setEnabled(false);
							barrierSurfaceComboBox.setEnabled(false);
							barrierSurfaceComboBox.setSelectedIndex(0);
							break;
						case "fence":
						case "fence1":
						case "fence2":
							// no width: a fence has none
							barrierWidthTextField.setEnabled(false);
							barrierWidthTextField.setText(null);
							barrierHeightTextField.setEnabled(true);
							barrierHeightTextField.setText(Double.toString(SegmentSide.DEFAULT_BARRIER_FENCE_HEIGHT));
							barrierSurfaceComboBox.setEnabled(true);
							barrierSurfaceComboBox.setSelectedItem(SegmentSide.DEFAULT_BARRIER_FENCE_SURFACE);
							break;
						case "wall":
							barrierWidthTextField.setEnabled(true);
							barrierWidthTextField.setText(Double.toString(SegmentSide.DEFAULT_BARRIER_WALL_WIDTH));
							barrierHeightTextField.setEnabled(true);
							barrierHeightTextField.setText(Double.toString(SegmentSide.DEFAULT_BARRIER_WALL_HEIGHT));
							barrierSurfaceComboBox.setEnabled(true);
							barrierSurfaceComboBox.setSelectedItem(SegmentSide.DEFAULT_BARRIER_WALL_SURFACE);
							break;
						}
						showFenceBarrierWidth();
					}
				});
			}
			return barrierStyleComboBox;
		}
	}
	
	/**
	 *
	 */
	public void exit()
	{
		MutableString stringResult = new MutableString();
		MutableDouble doubleResult = new MutableDouble();

		// a width of 0 or less isn't used (see showWidth)
		MainTrack mainTrack = getEditorFrame().getTrackData().getMainTrack();
		if (!badWidth(numberText(widthTextField)) && isDifferent(numberText(widthTextField), mainTrack.getWidth(), doubleResult))
		{
			mainTrack.setWidth(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

        if (isDifferent(chosenItem(surfaceComboBox),
        	getEditorFrame().getTrackData().getMainTrack().getSurface(), stringResult))
        {
        	getEditorFrame().getTrackData().getMainTrack().setSurface(stringResult.getValue());
        	getEditorFrame().documentIsModified = true;
        }

		if (isDifferent(chosenItem(profilComboBox),
	        getEditorFrame().getTrackData().getMainTrack().getProfil(), stringResult))
		{
			getEditorFrame().getTrackData().getMainTrack().setProfil(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		// one the editor doesn't allow isn't used (see showStepsLength)
		if (!badStepsLength(numberText(profilStepsLengthTextField)) && isDifferent(numberText(profilStepsLengthTextField),
            getEditorFrame().getTrackData().getMainTrack().getProfilStepsLength(), doubleResult))
        {
            getEditorFrame().getTrackData().getMainTrack().setProfilStepsLength(doubleResult.getValue());
            getEditorFrame().documentIsModified = true;
        }

        if (isDifferent(numberText(racelineWidthscaleTextField),
            getEditorFrame().getTrackData().getMainTrack().getRacelineWidthscale(), doubleResult))
        {
            getEditorFrame().getTrackData().getMainTrack().setRacelineWidthscale(doubleResult.getValue());
            getEditorFrame().documentIsModified = true;
        }

        if (isDifferent(numberText(racelineIntTextField),
            getEditorFrame().getTrackData().getMainTrack().getRacelineInt(), doubleResult))
        {
            getEditorFrame().getTrackData().getMainTrack().setRacelineInt(doubleResult.getValue());
            getEditorFrame().documentIsModified = true;
        }

        if (isDifferent(numberText(racelineExtTextField),
            getEditorFrame().getTrackData().getMainTrack().getRacelineExt(), doubleResult))
        {
            getEditorFrame().getTrackData().getMainTrack().setRacelineExt(doubleResult.getValue());
            getEditorFrame().documentIsModified = true;
        }

        SidePanel left = (SidePanel) tabbedPane.getComponentAt(0);

		SegmentSide mainLeft = getEditorFrame().getTrackData().getMainTrack().getLeft();
		if (isDifferent(numberText(left.sideWidthTextField), mainLeft.getMainTrackSideWidth(), doubleResult))
		{
			// the Main Track's one width is kept as both
			mainLeft.setSideStartWidth(doubleResult.getValue());
			mainLeft.setSideEndWidth(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}
		if (isDifferent(chosenItem(left.sideSurfaceComboBox),
            getEditorFrame().getTrackData().getMainTrack().getLeft().getSideSurface(), stringResult))
		{
			getEditorFrame().getTrackData().getMainTrack().getLeft().setSideSurface(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}
		if (isDifferent(chosenItem(left.sideBankingTypeComboBox),
            getEditorFrame().getTrackData().getMainTrack().getLeft().getSideBankingType(), stringResult))
		{
			getEditorFrame().getTrackData().getMainTrack().getLeft().setSideBankingType(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}
        if (isDifferent(numberText(left.borderWidthTextField),
            getEditorFrame().getTrackData().getMainTrack().getLeft().getBorderWidth(), doubleResult))
        {
            getEditorFrame().getTrackData().getMainTrack().getLeft().setBorderWidth(doubleResult.getValue());
            getEditorFrame().documentIsModified = true;        	
        }
        if (isDifferent(numberText(left.borderHeightTextField),
            getEditorFrame().getTrackData().getMainTrack().getLeft().getBorderHeight(), doubleResult))
        {
            getEditorFrame().getTrackData().getMainTrack().getLeft().setBorderHeight(doubleResult.getValue());
            getEditorFrame().documentIsModified = true;        	
        }
		if (isDifferent(chosenItem(left.borderSurfaceComboBox),
            getEditorFrame().getTrackData().getMainTrack().getLeft().getBorderSurface(), stringResult))
		{
			getEditorFrame().getTrackData().getMainTrack().getLeft().setBorderSurface(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}
		if (isDifferent(chosenItem(left.borderStyleComboBox),
            getEditorFrame().getTrackData().getMainTrack().getLeft().getBorderStyle(), stringResult))
		{
			getEditorFrame().getTrackData().getMainTrack().getLeft().setBorderStyle(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}
        if (isDifferent(numberText(left.barrierWidthTextField),
            getEditorFrame().getTrackData().getMainTrack().getLeft().getBarrierWidth(), doubleResult))
        {
            getEditorFrame().getTrackData().getMainTrack().getLeft().setBarrierWidth(doubleResult.getValue());
            getEditorFrame().documentIsModified = true;        	
        }
        if (isDifferent(numberText(left.barrierHeightTextField),
            getEditorFrame().getTrackData().getMainTrack().getLeft().getBarrierHeight(), doubleResult))
        {
            getEditorFrame().getTrackData().getMainTrack().getLeft().setBarrierHeight(doubleResult.getValue());
            getEditorFrame().documentIsModified = true;        	
        }
		if (isDifferent(chosenItem(left.barrierSurfaceComboBox),
            getEditorFrame().getTrackData().getMainTrack().getLeft().getBarrierSurface(), stringResult))
		{
			getEditorFrame().getTrackData().getMainTrack().getLeft().setBarrierSurface(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}
		if (isDifferent(chosenItem(left.barrierStyleComboBox),
            getEditorFrame().getTrackData().getMainTrack().getLeft().getBarrierStyle(), stringResult))
		{
			getEditorFrame().getTrackData().getMainTrack().getLeft().setBarrierStyle(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

        SidePanel right = (SidePanel) tabbedPane.getComponentAt(1);

		SegmentSide mainRight = getEditorFrame().getTrackData().getMainTrack().getRight();
		if (isDifferent(numberText(right.sideWidthTextField), mainRight.getMainTrackSideWidth(), doubleResult))
		{
			// the Main Track's one width is kept as both
			mainRight.setSideStartWidth(doubleResult.getValue());
			mainRight.setSideEndWidth(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}
		if (isDifferent(chosenItem(right.sideSurfaceComboBox),
            getEditorFrame().getTrackData().getMainTrack().getRight().getSideSurface(), stringResult))
		{
			getEditorFrame().getTrackData().getMainTrack().getRight().setSideSurface(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}
		if (isDifferent(chosenItem(right.sideBankingTypeComboBox),
            getEditorFrame().getTrackData().getMainTrack().getRight().getSideBankingType(), stringResult))
		{
			getEditorFrame().getTrackData().getMainTrack().getRight().setSideBankingType(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}
        if (isDifferent(numberText(right.borderWidthTextField),
            getEditorFrame().getTrackData().getMainTrack().getRight().getBorderWidth(), doubleResult))
        {
            getEditorFrame().getTrackData().getMainTrack().getRight().setBorderWidth(doubleResult.getValue());
            getEditorFrame().documentIsModified = true;        	
        }
        if (isDifferent(numberText(right.borderHeightTextField),
            getEditorFrame().getTrackData().getMainTrack().getRight().getBorderHeight(), doubleResult))
        {
            getEditorFrame().getTrackData().getMainTrack().getRight().setBorderHeight(doubleResult.getValue());
            getEditorFrame().documentIsModified = true;        	
        }
		if (isDifferent(chosenItem(right.borderSurfaceComboBox),
            getEditorFrame().getTrackData().getMainTrack().getRight().getBorderSurface(), stringResult))
		{
			getEditorFrame().getTrackData().getMainTrack().getRight().setBorderSurface(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}
		if (isDifferent(chosenItem(right.borderStyleComboBox),
            getEditorFrame().getTrackData().getMainTrack().getRight().getBorderStyle(), stringResult))
		{
			getEditorFrame().getTrackData().getMainTrack().getRight().setBorderStyle(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}
        if (isDifferent(numberText(right.barrierWidthTextField),
            getEditorFrame().getTrackData().getMainTrack().getRight().getBarrierWidth(), doubleResult))
        {
            getEditorFrame().getTrackData().getMainTrack().getRight().setBarrierWidth(doubleResult.getValue());
            getEditorFrame().documentIsModified = true;        	
        }
        if (isDifferent(numberText(right.barrierHeightTextField),
            getEditorFrame().getTrackData().getMainTrack().getRight().getBarrierHeight(), doubleResult))
        {
            getEditorFrame().getTrackData().getMainTrack().getRight().setBarrierHeight(doubleResult.getValue());
            getEditorFrame().documentIsModified = true;        	
        }
		if (isDifferent(chosenItem(right.barrierSurfaceComboBox),
            getEditorFrame().getTrackData().getMainTrack().getRight().getBarrierSurface(), stringResult))
		{
			getEditorFrame().getTrackData().getMainTrack().getRight().setBarrierSurface(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}
		if (isDifferent(chosenItem(right.barrierStyleComboBox),
            getEditorFrame().getTrackData().getMainTrack().getRight().getBarrierStyle(), stringResult))
		{
			getEditorFrame().getTrackData().getMainTrack().getRight().setBarrierStyle(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
		}
	}
}  //  @jve:decl-index=0:visual-constraint="10,10"
