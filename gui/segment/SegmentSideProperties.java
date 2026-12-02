/*
 *   SegmentSideProperties.java
 *   Created on Aug 25, 2004
 *
 *    The SegmentSideProperties.java is part of TrackEditor-0.2.0.
 *
 *    TrackEditor-0.2.0 is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    TrackEditor-0.2.0 is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 *
 *    You should have received a copy of the GNU General Public License
 *    along with TrackEditor-0.2.0; if not, write to the Free Software
 *    Foundation, Inc., 59 Temple Place, Suite 330, Boston, MA  02111-1307  USA
 */
package gui.segment;

import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.Collections;
import java.util.Vector;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.border.EtchedBorder;

import utils.GameType;
import utils.SurfaceComboBox;
import utils.circuit.Segment;
import utils.circuit.SegmentSide;
import utils.undo.Snapshot;
import bsh.EvalError;
import bsh.Interpreter;
/**
 * @author babis
 *
 * TODO To change the template for this generated type comment go to Window -
 * Preferences - Java - Code Style - Code Templates
 */
public class SegmentSideProperties extends JPanel implements SliderListener
{
	private static final long serialVersionUID = 1L;

	private SegmentSide			side;
	private SegmentEditorDlg	parent;

	private String[]			borderStyleItems		= {"none", "plan", "wall", "curb"};
	private String[]			borderSurfaceItems		=
														{"curb-5cm-r", "curb-5cm-l", "curb-l", "tar-grass3-l",
			"tar-grass3-r", "tar-sand", "b-road1-grass6", "b-road1-grass6-l2", "b-road1-gravel-l2", "b-road1-sand3",
			"b-road1-sand3-l2", "b-asphalt-grass7", "b-asphalt-grass7-l1", "b-asphalt-grass6", "b-asphalt-grass6-l1",
			"b-asphalt-sand3", "b-asphalt-sand3-l1", "grass", "grass3", "grass5", "grass6", "grass7", "gravel",
			"sand3", "sand", "asphalt-lines", "asphalt-l-left", "asphalt-l-right", "asphalt-l-both", "asphalt-pits",
			"asphalt", "dirt", "dirt-b", "asphalt2", "road1", "road1-pits", "road1-asphalt", "asphalt-road1",
			"b-road1", "b-road1-l2", "b-road1-l2p", "concrete", "concrete2", "concrete3", "b-asphalt", "b-asphalt-l1",
			"b-asphalt-l1p", "asphalt2-lines", "asphalt2-l-left", "asphalt2-l-right", "asphalt2-l-both", "barrier",
			"barrier2", "barrier-turn", "barrier-grille", "wall", "wall2", "tire-wall"};
	private Vector<String>		borderSurfaceVector		= new Vector<String>();
	// CSR, experimental: the surfaces for the curb inside a plan border
	private Vector<String>		curbSurfaceVector		= new Vector<String>();
	private String[]			sideSurfaceItems		=
														{"grass", "grass3", "grass5", "grass6", "grass7", "gravel",
			"sand3", "sand", "asphalt-lines", "asphalt-l-left", "asphalt-l-right", "asphalt-l-both", "asphalt-pits",
			"asphalt", "dirt", "dirt-b", "asphalt2", "road1", "road1-pits", "road1-asphalt", "asphalt-road1",
			"b-road1", "b-road1-l2", "b-road1-l2p", "concrete", "concrete2", "concrete3", "b-asphalt", "b-asphalt-l1",
			"b-asphalt-l1p", "asphalt2-lines", "asphalt2-l-left", "asphalt2-l-right", "asphalt2-l-both", "curb-5cm-r",
			"curb-5cm-l", "curb-l", "tar-grass3-l", "tar-grass3-r", "tar-sand", "b-road1-grass6", "b-road1-grass6-l2",
			"b-road1-gravel-l2", "b-road1-sand3", "b-road1-sand3-l2", "b-asphalt-grass7", "b-asphalt-grass7-l1",
			"b-asphalt-grass6", "b-asphalt-grass6-l1", "b-asphalt-sand3", "b-asphalt-sand3-l1", "barrier", "barrier2",
			"barrier-turn", "barrier-grille", "wall", "wall2", "tire-wall"};
	private Vector<String>		sideSurfaceVector		= new Vector<String>();
	private String[]			barrierStyleItems		= {"none", "no barrier", "wall", "fence", "fence1", "fence2"};
	// only Speed Dreams has fence1/fence2 (for the others they are written as fence) and
	// no barrier (CSR's track loader reads past the end of its style list for the segment
	// after a "no barrier" side, and TORCS builds a wall)
	private String[]			basicBarrierStyleItems	= {"none", "wall", "fence"};
	private boolean				updatingBarrierStyle	= false;
	// true while setSide fills in the controls: that isn't an edit
	private boolean				filling					= false;
	// the segment the side belongs to, for its problems
	private Segment				segment					= null;
	private String[]			barrierSurfaceItems		=
														{"barrier", "barrier2", "barrier-turn", "barrier-grille",
			"wall", "wall2", "tire-wall", "asphalt-lines", "asphalt-l-left", "asphalt-l-right", "asphalt-l-both",
			"asphalt-pits", "asphalt", "dirt", "dirt-b", "asphalt2", "road1", "road1-pits", "road1-asphalt",
			"asphalt-road1", "b-road1", "b-road1-l2", "b-road1-l2p", "concrete", "concrete2", "concrete3", "b-asphalt",
			"b-asphalt-l1", "b-asphalt-l1p", "asphalt2-lines", "asphalt2-l-left", "asphalt2-l-right",
			"asphalt2-l-both", "curb-5cm-r", "curb-5cm-l", "curb-l", "tar-grass3-l", "tar-grass3-r", "tar-sand",
			"b-road1-grass6", "b-road1-grass6-l2", "b-road1-gravel-l2", "b-road1-sand3", "b-road1-sand3-l2",
			"b-asphalt-grass7", "b-asphalt-grass7-l1", "b-asphalt-grass6", "b-asphalt-grass6-l1", "b-asphalt-sand3",
			"b-asphalt-sand3-l1", "grass", "grass3", "grass5", "grass6", "grass7", "gravel", "sand3", "sand"};
	private Vector<String>		barrierSurfaceVector	= new Vector<String>();

	public JPanel				panel					= null;
	private JLabel				borderLabel				= null;
	private JLabel				borderSurfaceLabel		= null;
	private JLabel				borderStyleLabel		= null;
	private JLabel				sideLabel				= null;
	private JLabel				sideSurfaceLabel		= null;
	private JLabel				barrierLabel			= null;
	private JLabel				barrierStyleLabel		= null;
	private JLabel				barrierSurfaceLabel		= null;
	public JLabel				titleLabel				= null;
	private SegmentSlider		barrierHeightSlider		= null;
	private SurfaceComboBox		borderSurfaceComboBox	= null;
	private JComboBox<String>	borderStyleComboBox		= null;
	private SurfaceComboBox		sideSurfaceComboBox		= null;
	private SurfaceComboBox		barrierSurfaceComboBox	= null;
	private JComboBox<String>	barrierStyleComboBox	= null;
	private SegmentSlider		sideStartWidthSlider	= null;
	private SegmentSlider		borderWidthSlider		= null;
	private SegmentSlider		sideEndWidthSlider		= null;
	private SegmentSlider		barrierWidthSlider		= null;
	private SegmentSlider		borderHeightSlider		= null;
	// CSR, experimental: the border's start and end widths (see TrackContext.getVariableBorderWidth)
	private SegmentSlider		borderStartWidthSlider	= null;
	private SegmentSlider		borderEndWidthSlider	= null;
	// and its start and end heights, the same way
	private SegmentSlider		borderStartHeightSlider	= null;
	private SegmentSlider		borderEndHeightSlider	= null;
	// CSR, experimental: the curb inside a plan border (SegmentSide.curbStartWidth), its
	// heights and widths at the segment's start and end, and its surface
	private SegmentSlider		curbStartHeightSlider	= null;
	private SegmentSlider		curbEndHeightSlider		= null;
	private SegmentSlider		curbStartWidthSlider	= null;
	private SegmentSlider		curbEndWidthSlider		= null;
	private JLabel				curbSurfaceLabel		= null;
	private SurfaceComboBox		curbSurfaceComboBox		= null;
	// CSR, experimental: how high the side's outer edge is raised
	private SegmentSlider		sideStartHeightSlider	= null;
	private SegmentSlider		sideEndHeightSlider		= null;
	// CSR, experimental: how the side's width goes along the segment, linear or a
	// spline its width tangents set, and those tangents (SegmentSide.sideEdgeMode)
	private JLabel				edgeLabel				= null;
	private JComboBox<String>	edgeComboBox			= null;
	private SegmentSlider		sideStartTangentSlider	= null;
	private SegmentSlider		sideEndTangentSlider	= null;
	// CSR, experimental: the barrier is kept where the georeferenced data put it
	private javax.swing.JCheckBox	barrierLockCheckBox		= null;
	// where the border's label and its height and width sliders are with one width
	private int					borderLabelX, borderHeightX;
	private java.awt.Component[]	borderBelow;
	private int[]				borderBelowX;

	/**
	 *
	 */
	public SegmentSideProperties(SegmentEditorDlg parent, Segment segment, SegmentSide side)
	{
		this.parent = parent;
		
		// add new surfaces from Surfaces
		addDefaultSurfaces(sideSurfaceVector, sideSurfaceItems);
		addDefaultSurfaces(borderSurfaceVector, borderSurfaceItems);
		addDefaultSurfaces(curbSurfaceVector, borderSurfaceItems);
		addDefaultSurfaces(barrierSurfaceVector, barrierSurfaceItems);
		
		// the dialog shows the segment again once its panels exist, with the fixes
		setSide(segment, side, false);
		initialize();
	}

	/**
	 * This method initializes this
	 *
	 * @return void
	 */
	private void initialize()
	{
		titleLabel = new JLabel();
		this.setLayout(null);
		this.setBorder(BorderFactory.createEtchedBorder(EtchedBorder.LOWERED));
		this.setLocation(0, 0);
		titleLabel.setBounds(396, 5, 70, 23);
		titleLabel.setText("Right");
		titleLabel.setFont(new Font("Dialog", Font.BOLD, 18));
		this.add(getPanel(), null);
		this.add(titleLabel, null);
		// the panel fills the tab, its controls spread across it (arrange)
		this.addComponentListener(new java.awt.event.ComponentAdapter()
		{
			@Override
			public void componentResized(java.awt.event.ComponentEvent e)
			{
				arrange();
			}
		});
		arrange();
	}

	public void refresh()
	{
		sideSurfaceVector.clear();
		addDefaultSurfaces(sideSurfaceVector, sideSurfaceItems);
		panel.remove(sideSurfaceComboBox);
		sideSurfaceComboBox = null;
		panel.add(getSideSurfaceComboBox(), null);

		borderSurfaceVector.clear();
		addDefaultSurfaces(borderSurfaceVector, borderSurfaceItems);
		panel.remove(borderSurfaceComboBox);
		borderSurfaceComboBox = null;
		panel.add(getBorderSurfaceComboBox(), null);

		curbSurfaceVector.clear();
		addDefaultSurfaces(curbSurfaceVector, borderSurfaceItems);
		boolean curbShown = curbSurfaceComboBox != null && curbSurfaceComboBox.isVisible();
		if (curbSurfaceComboBox != null)
			panel.remove(curbSurfaceComboBox);
		curbSurfaceComboBox = null;
		panel.add(getCurbSurfaceComboBox(), null);
		getCurbSurfaceComboBox().setVisible(curbShown);
		showCurb();

		barrierSurfaceVector.clear();
		addDefaultSurfaces(barrierSurfaceVector, barrierSurfaceItems);
		panel.remove(barrierSurfaceComboBox);
		barrierSurfaceComboBox = null;
		panel.add(getBarrierSurfaceComboBox(), null);
		// the new boxes where the old ones were
		arrange();
	}

	/** the surfaces the track can use: the default ones only when it includes them */
	private void addDefaultSurfaces(Vector<String> surfaceVector, String[] fallback)
	{
		surfaceVector.addAll(parent.editorFrame.getUsableSurfaceNames(fallback));
	}

	/**
	 * This method initializes panel
	 *
	 * @return javax.swing.JPanel
	 */
	public JPanel getPanel()
	{
		if (panel == null)
		{
			borderLabel = new JLabel();
			borderStyleLabel = new JLabel();
			borderSurfaceLabel = new JLabel();
			panel = new JPanel();
			sideSurfaceLabel = new JLabel();
			sideLabel = new JLabel();
			barrierSurfaceLabel = new JLabel();
			barrierStyleLabel = new JLabel();
			barrierLabel = new JLabel();
			panel.setLayout(null);
			panel.setBorder(BorderFactory.createEtchedBorder(EtchedBorder.LOWERED));
			borderLabel.setBounds(698, 2, 50, 23);
			borderLabel.setText("Border");
			borderSurfaceLabel.setBounds(698, 325, 55, 23);
			borderSurfaceLabel.setText("Surface");
			borderStyleLabel.setBounds(703, 375, 55, 23);
			borderStyleLabel.setText("Style");
			panel.add(borderSurfaceLabel, null);
			panel.add(borderStyleLabel, null);
			panel.add(borderLabel, null);
			panel.add(sideLabel, null);
			panel.add(sideSurfaceLabel, null);
			panel.add(barrierLabel, null);
			panel.add(barrierStyleLabel, null);
			panel.add(barrierSurfaceLabel, null);
			panel.setLocation(3, 35);
			panel.setSize(823, 431);
			sideLabel.setText("Side");
			sideLabel.setSize(45, 23);
			sideLabel.setLocation(401, 2);
			sideSurfaceLabel.setText("Surface");
			sideSurfaceLabel.setBounds(391, 325, 55, 23);
			barrierLabel.setText("Barrier");
			barrierLabel.setBounds(85, 2, 50, 23);
			barrierStyleLabel.setText("Style");
			barrierStyleLabel.setBounds(90, 375, 55, 23);
			barrierSurfaceLabel.setText("Surface");
			barrierSurfaceLabel.setBounds(85, 325, 55, 23);
			panel.add(getBarrierHeightSlider(), null);
			panel.add(getBorderSurfaceComboBox(), null);
			panel.add(getBorderStyleComboBox(), null);
			panel.add(getSideSurfaceComboBox(), null);
			panel.add(getBarrierSurfaceComboBox(), null);
			panel.add(getBarrierStyleComboBox(), null);
			panel.add(getSideStartWidthSlider(), null);
			panel.add(getBorderWidthSlider(), null);
			panel.add(getSideEndWidthSlider(), null);
			panel.add(getBarrierWidthSlider(), null);
			panel.add(getBorderHeightSlider(), null);
			panel.add(getBorderStartWidthSlider(), null);
			panel.add(getBorderEndWidthSlider(), null);
			panel.add(getBorderStartHeightSlider(), null);
			panel.add(getBorderEndHeightSlider(), null);
			panel.add(getCurbStartHeightSlider(), null);
			panel.add(getCurbEndHeightSlider(), null);
			panel.add(getCurbStartWidthSlider(), null);
			panel.add(getCurbEndWidthSlider(), null);
			curbSurfaceLabel = new JLabel("Curb surface");
			curbSurfaceLabel.setBounds(0, 325, 80, 23);
			curbSurfaceLabel.setVisible(false);
			panel.add(curbSurfaceLabel, null);
			panel.add(getCurbSurfaceComboBox(), null);
			panel.add(getSideStartHeightSlider(), null);
			panel.add(getSideEndHeightSlider(), null);
			edgeLabel = new JLabel("Edge");
			edgeLabel.setBounds(tangentX() + 38, 375, 55, 23);
			panel.add(edgeLabel, null);
			panel.add(getEdgeComboBox(), null);
			panel.add(getSideStartTangentSlider(), null);
			panel.add(getSideEndTangentSlider(), null);
			panel.add(getBarrierLockCheckBox(), null);

			// laid out as the track is seen from above: the left side goes barrier,
			// side, border towards the track, and the right side border, side,
			// barrier away from it
			if (side.isRight())
			{
				// the barrier and border columns are the same distance from the side
				int shift = getBorderSurfaceComboBox().getX() - getBarrierSurfaceComboBox().getX();
				for (java.awt.Component c : new java.awt.Component[] { barrierLabel, barrierSurfaceLabel, barrierStyleLabel,
					getBarrierSurfaceComboBox(), getBarrierStyleComboBox(), getBarrierHeightSlider(), getBarrierWidthSlider(),
					getBarrierLockCheckBox() })
					c.setLocation(c.getX() + shift, c.getY());
				for (java.awt.Component c : new java.awt.Component[] { borderLabel, borderSurfaceLabel, borderStyleLabel,
					getBorderSurfaceComboBox(), getBorderStyleComboBox(), getBorderHeightSlider(), getBorderWidthSlider() })
					c.setLocation(c.getX() - shift, c.getY());
			}
			borderLabelX = borderLabel.getX();
			// the border's surface and style, which move with its title
			borderBelow = new java.awt.Component[] { borderSurfaceLabel, borderStyleLabel, getBorderSurfaceComboBox(), getBorderStyleComboBox() };
			borderBelowX = new int[borderBelow.length];
			for (int i = 0; i < borderBelow.length; i++)
				borderBelowX[i] = borderBelow[i].getX();
			borderHeightX = getBorderHeightSlider().getX();
			layOutBorder();
		}
		return panel;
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
			borderSurfaceComboBox = new SurfaceComboBox(parent.editorFrame, borderSurfaceVector);
			borderSurfaceComboBox.setBounds(618, 350, 200, 23);
			borderSurfaceComboBox.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					// a choice is an edit (undo, save, redraw); filling in the shown value isn't
					if (filling || borderSurfaceComboBox.getSelectedItem() == null)
						return;
					String surface = borderSurfaceComboBox.getSelectedItem() + "";
					if (surface.equals(side.getBorderSurface()))
						return;
					side.setBorderSurface(surface);
					parent.sideChanged();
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
			borderStyleComboBox.setBounds(658, 400, 120, 23);
			borderStyleComboBox.setModel(new DefaultComboBoxModel<String>(borderStyleItems));
			borderStyleComboBox.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					if (filling)
						return;
					String oldStyle = side.getBorderStyle();
					if (oldStyle == null || oldStyle.isEmpty())
						oldStyle = "none";
					String newStyle = borderStyleComboBox.getSelectedItem().toString();
					boolean styleChanged = !oldStyle.equals(newStyle);
					String style = newStyle;
					if ("none".equals(style))
						style = null;
					side.setBorderStyle(style);
					if (!styleChanged)
					{
						return;
					}
					switch (newStyle)
					{
					case "none":
						side.setBorderStyle(null);
						side.setBorderSurface(null);
						side.setBorderHeight(Double.NaN);
						side.setBorderWidth(Double.NaN);
						side.setBorderStartWidth(Double.NaN);
						side.setBorderEndWidth(Double.NaN);
						side.setBorderStartHeight(Double.NaN);
						side.setBorderEndHeight(Double.NaN);
						getBorderSurfaceComboBox().setSelectedIndex(-1);
						getBorderSurfaceComboBox().setEnabled(false);
						getBorderHeightSlider().setValue(side.getBorderHeight());
						getBorderHeightSlider().setEnabled(false);
						getBorderWidthSlider().setValue(side.getBorderWidth());
						getBorderWidthSlider().setEnabled(false);
						break;
					case "plan":
						if (side.isRight())
						{
							side.setBorderSurface(SegmentSide.DEFAULT_BORDER_PLAN_RIGHT_SURFACE);
						}
						else
						{
							side.setBorderSurface(SegmentSide.DEFAULT_BORDER_PLAN_LEFT_SURFACE);
						}
						side.setBorderHeight(SegmentSide.DEFAULT_BORDER_PLAN_HEIGHT);
						side.setBorderWidth(SegmentSide.DEFAULT_BORDER_PLAN_WIDTH);
						getBorderSurfaceComboBox().setEnabled(true);
						getBorderSurfaceComboBox().setSelectedItem(side.getBorderSurface());
						getBorderHeightSlider().setEnabled(true);
						getBorderHeightSlider().setValueFrozen(side.getBorderHeight());
						getBorderWidthSlider().setEnabled(true);
						getBorderWidthSlider().setValue(side.getBorderWidth());
						break;
					case "wall":
						side.setBorderSurface(SegmentSide.DEFAULT_BORDER_WALL_SURFACE);
						side.setBorderHeight(SegmentSide.DEFAULT_BORDER_WALL_HEIGHT);
						side.setBorderWidth(SegmentSide.DEFAULT_BORDER_WALL_WIDTH);
						getBorderSurfaceComboBox().setEnabled(true);
						getBorderSurfaceComboBox().setSelectedItem(side.getBorderSurface());
						getBorderHeightSlider().setEnabled(true);
						getBorderHeightSlider().setValue(side.getBorderHeight());
						getBorderWidthSlider().setEnabled(true);
						getBorderWidthSlider().setValue(side.getBorderWidth());
						break;
					case "curb":
						if (side.isRight())
						{
							side.setBorderSurface(SegmentSide.DEFAULT_BORDER_CURB_RIGHT_SURFACE);
						}
						else
						{
							side.setBorderSurface(SegmentSide.DEFAULT_BORDER_CURB_LEFT_SURFACE);
						}
						side.setBorderHeight(SegmentSide.DEFAULT_BORDER_CURB_HEIGHT);
						side.setBorderWidth(SegmentSide.DEFAULT_BORDER_CURB_WIDTH);
						getBorderSurfaceComboBox().setEnabled(true);
						getBorderSurfaceComboBox().setSelectedItem(side.getBorderSurface());
						getBorderHeightSlider().setEnabled(true);
						getBorderHeightSlider().setValue(side.getBorderHeight());
						getBorderWidthSlider().setEnabled(true);
						getBorderWidthSlider().setValue(side.getBorderWidth());
						break;
					}
					layOutBorder();
					parent.sideChanged();
				}
			});
		}
		return borderStyleComboBox;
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
			sideSurfaceComboBox = new SurfaceComboBox(parent.editorFrame, sideSurfaceVector);
			sideSurfaceComboBox.setBounds(311, 350, 200, 23);
			sideSurfaceComboBox.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					// a choice is an edit (undo, save, redraw); filling in the shown value isn't
					if (filling || sideSurfaceComboBox.getSelectedItem() == null)
						return;
					String surface = sideSurfaceComboBox.getSelectedItem() + "";
					if (surface.equals(side.getSideSurface()))
						return;
					side.setSideSurface(surface);
					parent.sideChanged();
				}
			});
		}
		return sideSurfaceComboBox;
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
			barrierSurfaceComboBox = new SurfaceComboBox(parent.editorFrame, barrierSurfaceVector)
			{
				private static final long serialVersionUID = 1L;

				public void setEnabled(boolean value)
				{
					super.setEnabled(value && !isVersion3());
					setToolTipText(isVersion3() ? VERSION3_BARRIER_TIP : null);
				}
			};
			barrierSurfaceComboBox.setEnabled(true);
			barrierSurfaceComboBox.setBounds(5, 350, 200, 23);
			barrierSurfaceComboBox.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					// a choice is an edit (undo, save, redraw); filling in the shown value isn't
					if (filling || barrierSurfaceComboBox.getSelectedItem() == null)
						return;
					String surface = barrierSurfaceComboBox.getSelectedItem() + "";
					if (surface.equals(side.getBarrierSurface()))
						return;
					side.setBarrierSurface(surface);
					parent.sideChanged();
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
	/**
	 * @return the barrier styles for the current game type. Only a Speed Dreams track
	 * gets fence1/fence2 or no barrier, but a style already set (read from a Speed Dreams
	 * track) stays listed so viewing the segment doesn't change it.
	 */
	private String[] barrierStyleItems(String currentStyle)
	{
		String[] items = barrierStyleItemsOfGame(currentStyle);
		// CSR, experimental: invisible (nothing drawn, but the cars hit it), and listed
		// when set so viewing the segment doesn't change it
		if (variableBorder() || utils.circuit.GameSides.INVISIBLE.equals(currentStyle))
		{
			items = java.util.Arrays.copyOf(items, items.length + 1);
			items[items.length - 1] = utils.circuit.GameSides.INVISIBLE;
		}
		return items;
	}

	private String[] barrierStyleItemsOfGame(String currentStyle)
	{
		if (parent.editorFrame.getGameType().hasNoBarrier())
			return barrierStyleItems;

		if (currentStyle != null && (currentStyle.equals("fence1") || currentStyle.equals("fence2") || currentStyle.equals("no barrier")))
		{
			String[] items = java.util.Arrays.copyOf(basicBarrierStyleItems, basicBarrierStyleItems.length + 1);
			items[items.length - 1] = currentStyle;
			return items;
		}

		return basicBarrierStyleItems;
	}

	private JComboBox<String> getBarrierStyleComboBox()
	{
		if (barrierStyleComboBox == null)
		{
			barrierStyleComboBox = new JComboBox<String>()
			{
				private static final long serialVersionUID = 1L;

				public void setEnabled(boolean value)
				{
					super.setEnabled(value && !isVersion3());
					setToolTipText(isVersion3() ? VERSION3_BARRIER_TIP : null);
				}
			};
			barrierStyleComboBox.setEnabled(true);
			barrierStyleComboBox.setBounds(45, 400, 120, 23);
			barrierStyleComboBox.setModel(new DefaultComboBoxModel<String>(barrierStyleItems(null)));
			barrierStyleComboBox.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					if (updatingBarrierStyle || filling)
						return;
					String oldStyle = side.getBarrierStyle();
					if (oldStyle == null || oldStyle.isEmpty())
						oldStyle = "none";
					String newStyle = barrierStyleComboBox.getSelectedItem().toString();
					boolean styleChanged = !oldStyle.equals(newStyle);
					String style = newStyle;
					if ("none".equals(style))
						style = null;
					side.setBarrierStyle(style);
					if (!styleChanged)
					{
						return;
					}
					switch (newStyle)
					{
					case "none":
						side.setBarrierSurface(null);
						side.setBarrierHeight(Double.NaN);
						side.setBarrierWidth(Double.NaN);
						getBarrierSurfaceComboBox().setSelectedIndex(-1);
						getBarrierSurfaceComboBox().setEnabled(false);
						getBarrierHeightSlider().setValue(side.getBarrierHeight());
						getBarrierHeightSlider().setEnabled(false);
						getBarrierWidthSlider().setValue(side.getBarrierWidth());
						getBarrierWidthSlider().setEnabled(false);
						break;
					case "no barrier":
						side.setBarrierSurface(null);
						side.setBarrierHeight(0.0);
						side.setBarrierWidth(0.0);
						getBarrierSurfaceComboBox().setSelectedIndex(-1);
						getBarrierSurfaceComboBox().setEnabled(false);
						getBarrierHeightSlider().setEnabled(true);
						getBarrierHeightSlider().setValueFrozen(side.getBarrierHeight());
						getBarrierWidthSlider().setEnabled(true);
						getBarrierWidthSlider().setValueFrozen(side.getBarrierWidth());
						break;
					case utils.circuit.GameSides.INVISIBLE:
						// nothing drawn, so no width or height; its surface is what the cars hit
						if (side.getBarrierSurface() == null || side.getBarrierSurface().isEmpty())
							side.setBarrierSurface(SegmentSide.DEFAULT_BARRIER_WALL_SURFACE);
						side.setBarrierHeight(0.0);
						side.setBarrierWidth(0.0);
						getBarrierSurfaceComboBox().setEnabled(true);
						getBarrierSurfaceComboBox().setSelectedItem(side.getBarrierSurface());
						getBarrierHeightSlider().setEnabled(true);
						getBarrierHeightSlider().setValueFrozen(side.getBarrierHeight());
						getBarrierWidthSlider().setEnabled(true);
						getBarrierWidthSlider().setValueFrozen(side.getBarrierWidth());
						break;
					case "wall":
						side.setBarrierSurface(SegmentSide.DEFAULT_BARRIER_WALL_SURFACE);
						side.setBarrierHeight(SegmentSide.DEFAULT_BARRIER_WALL_HEIGHT);
						side.setBarrierWidth(SegmentSide.DEFAULT_BARRIER_WALL_WIDTH);
						getBarrierSurfaceComboBox().setEnabled(true);
						getBarrierSurfaceComboBox().setSelectedItem(side.getBarrierSurface());
						getBarrierHeightSlider().setEnabled(true);
						getBarrierHeightSlider().setValue(side.getBarrierHeight());
						getBarrierWidthSlider().setEnabled(true);
						getBarrierWidthSlider().setValue(side.getBarrierWidth());
						break;
					case "fence":
						if (!oldStyle.equals("fence1") && !oldStyle.equals("fence2"))
						{
							side.setBarrierSurface(SegmentSide.DEFAULT_BARRIER_FENCE_SURFACE);
							side.setBarrierHeight(SegmentSide.DEFAULT_BARRIER_FENCE_HEIGHT);
							side.setBarrierWidth(SegmentSide.DEFAULT_BARRIER_FENCE_WIDTH);
							getBarrierSurfaceComboBox().setEnabled(true);
							getBarrierSurfaceComboBox().setSelectedItem(side.getBarrierSurface());
							getBarrierHeightSlider().setEnabled(true);
							getBarrierHeightSlider().setValue(side.getBarrierHeight());
							getBarrierWidthSlider().setEnabled(true);
							getBarrierWidthSlider().setValueFrozen(side.getBarrierWidth());
						}
						break;
					case "fence1":
						if (!oldStyle.equals("fence") && !oldStyle.equals("fence2"))
						{
							side.setBarrierSurface(SegmentSide.DEFAULT_BARRIER_FENCE_SURFACE);
							side.setBarrierHeight(SegmentSide.DEFAULT_BARRIER_FENCE_HEIGHT);
							side.setBarrierWidth(SegmentSide.DEFAULT_BARRIER_FENCE_WIDTH);
							getBarrierSurfaceComboBox().setEnabled(true);
							getBarrierSurfaceComboBox().setSelectedItem(side.getBarrierSurface());
							getBarrierHeightSlider().setEnabled(true);
							getBarrierHeightSlider().setValue(side.getBarrierHeight());
							getBarrierWidthSlider().setEnabled(true);
							getBarrierWidthSlider().setValueFrozen(side.getBarrierWidth());
						}
						break;
					case "fence2":
						if (!oldStyle.equals("fence") && !oldStyle.equals("fence1"))
						{
							side.setBarrierSurface(SegmentSide.DEFAULT_BARRIER_FENCE_SURFACE);
							side.setBarrierHeight(SegmentSide.DEFAULT_BARRIER_FENCE_HEIGHT);
							side.setBarrierWidth(SegmentSide.DEFAULT_BARRIER_FENCE_WIDTH);
							getBarrierSurfaceComboBox().setEnabled(true);
							getBarrierSurfaceComboBox().setSelectedItem(side.getBarrierSurface());
							getBarrierHeightSlider().setEnabled(true);
							getBarrierHeightSlider().setValue(side.getBarrierHeight());
							getBarrierWidthSlider().setEnabled(true);
							getBarrierWidthSlider().setValueFrozen(side.getBarrierWidth());
						}
						break;
					}
					parent.sideChanged();
				}
			});
		}
		return barrierStyleComboBox;
	}
	/**
	 * This method initializes barrierHeightSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getBarrierHeightSlider()
	{
		if (barrierHeightSlider == null)
		{
			barrierHeightSlider = new Version3BarrierSlider(side.getBarrierHeight(), "Height", "BarrierHeight")
			{
				private static final long serialVersionUID = 1L;

				double getVersion3Value()
				{
					return getVersion3BarrierHeight();
				}
			};
			barrierHeightSlider.setBounds(52, 25, 50, 290);
			barrierHeightSlider.addSliderListener(this);
			barrierHeightSlider.setEnabled(barrierHeightSlider.isEnabled());
		}
		return barrierHeightSlider;
	}

	private static final String VERSION3_BARRIER_TIP = "Version 3 tracks use the Main Track barrier for every segment.";

	private boolean isVersion3()
	{
		return parent.editorFrame.getTrackData().getHeader().getVersion() == 3;
	}

	/** The Main Track side the barrier of every segment of a version 3 track comes from */
	private SegmentSide getVersion3MainSide()
	{
		return side.isRight() ? parent.editorFrame.getTrackData().getMainTrack().getRight()
			: parent.editorFrame.getTrackData().getMainTrack().getLeft();
	}

	/** The barrier style a version 3 track uses: the Main Track's (fence when it has none) */
	private String getVersion3BarrierStyle()
	{
		String style = getVersion3MainSide().getBarrierStyle();
		return style == null || style.isEmpty() ? "fence" : style;
	}

	/** The barrier height a version 3 track uses: the Main Track's (1 m when it has none) */
	private double getVersion3BarrierHeight()
	{
		double height = getVersion3MainSide().getBarrierHeight();
		return Double.isNaN(height) ? 1.0 : height;
	}

	/** The barrier width a version 3 track uses: 0 for a fence, else the Main Track's (0.5 m when it has none) */
	private double getVersion3BarrierWidth()
	{
		if (getVersion3BarrierStyle().equals("fence"))
			return 0.0;
		double width = getVersion3MainSide().getBarrierWidth();
		return Double.isNaN(width) ? 0.5 : width;
	}

	/** The barrier surface a version 3 track uses: the Main Track's (barrier when it has none) */
	private String getVersion3BarrierSurface()
	{
		String surface = getVersion3MainSide().getBarrierSurface();
		return surface == null || surface.isEmpty() ? "barrier" : surface;
	}

	/**
	 * A barrier slider that, in a version 3 track, shows the Main Track's value and
	 * can't be changed: the version 3 loaders read the barrier only from the Main Track.
	 */
	private abstract class Version3BarrierSlider extends SegmentSlider
	{
		private static final long serialVersionUID = 1L;

		Version3BarrierSlider(double value, String section, String method)
		{
			super(0, 50, 0, 0.001, value, section, "", method, true, false);
		}

		abstract double getVersion3Value();

		public void setEnabled(boolean value)
		{
			if (isVersion3())
			{
				super.setEnabled(true);
				super.setValueFrozen(getVersion3Value());
			}
			else
			{
				super.setEnabled(value);
			}
			setToolTip(this, isVersion3() ? VERSION3_BARRIER_TIP : null);
		}

		public void setValue(double value)
		{
			if (isVersion3())
				super.setValueFrozen(getVersion3Value());
			else
				super.setValue(value);
		}

		public void setValueFrozen(double value)
		{
			super.setValueFrozen(isVersion3() ? getVersion3Value() : value);
		}
	}

	/** Shows the Main Track barrier of a version 3 track; none of it can be changed here */
	private void showVersion3Barrier()
	{
		String surface = getVersion3BarrierSurface();
		addSurface(barrierSurfaceVector, surface);
		getBarrierSurfaceComboBox().setSelectedItem(surface);
		getBarrierSurfaceComboBox().setEnabled(false);

		String style = getVersion3BarrierStyle();
		updatingBarrierStyle = true;
		getBarrierStyleComboBox().setModel(new DefaultComboBoxModel<String>(barrierStyleItems(style)));
		selectStyle(getBarrierStyleComboBox(), style);
		updatingBarrierStyle = false;
		getBarrierStyleComboBox().setEnabled(false);

		getBarrierHeightSlider().setEnabled(false);
		getBarrierWidthSlider().setEnabled(false);
	}

	private static void setToolTip(javax.swing.JComponent component, String text)
	{
		component.setToolTipText(text);
		for (java.awt.Component child : component.getComponents())
		{
			if (child instanceof javax.swing.JComponent)
				setToolTip((javax.swing.JComponent) child, text);
		}
	}

	/**
	 * This method initializes sideStartWidthSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getSideStartWidthSlider()
	{
		if (sideStartWidthSlider == null)
		{
			sideStartWidthSlider = new SegmentSlider(0, 100, 0, 0.001, side.getSideStartWidth(), "Width", "Start", "SideStartWidth", true, false);
			sideStartWidthSlider.setBounds(358, 25, 50, 290);
			sideStartWidthSlider.addSliderListener(this);
		}
		return sideStartWidthSlider;
	}
	/**
	 * This method initializes borderWidthSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getBorderWidthSlider()
	{
		if (borderWidthSlider == null)
		{
			borderWidthSlider = new SegmentSlider(0, 20, 0, 0.001, side.getBorderWidth(), "Width", "", "BorderWidth", true, false);
			borderWidthSlider.setBounds(720, 25, 50, 290);
			borderWidthSlider.addSliderListener(this);
		}
		return borderWidthSlider;
	}
	/**
	 * This method initializes sideEndWidthSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getSideEndWidthSlider()
	{
		if (sideEndWidthSlider == null)
		{
			sideEndWidthSlider = new SegmentSlider(0, 100, 0, 0.001, side.getSideEndWidth(), "Width", "End", "SideEndWidth", true, false);
			sideEndWidthSlider.setBounds(413, 25, 50, 290);
			sideEndWidthSlider.addSliderListener(this);
		}
		return sideEndWidthSlider;
	}
	/**
	 * This method initializes barrierWidthSlider
	 *
	 * @return gui.segment.SegmentSlider
	 */
	private SegmentSlider getBarrierWidthSlider()
	{
		if (barrierWidthSlider == null)
		{
			barrierWidthSlider = new Version3BarrierSlider(side.getBarrierWidth(), "Width", "BarrierWidth")
			{
				private static final long serialVersionUID = 1L;

				double getVersion3Value()
				{
					return getVersion3BarrierWidth();
				}
			};
			barrierWidthSlider.setBounds(107, 25, 50, 290);
			barrierWidthSlider.addSliderListener(this);
			barrierWidthSlider.setEnabled(barrierWidthSlider.isEnabled());
		}
		return barrierWidthSlider;
	}
	/**
	 * This method initializes borderHeightSlider
	 *
	 * @return gui.segment.SegmentSlider
	 */
	private SegmentSlider getBorderHeightSlider()
	{
		if (borderHeightSlider == null)
		{
			borderHeightSlider = new SegmentSlider(0, 5, 0, 0.001, side.getBorderHeight(), "Height", "", "BorderHeight", true, false);
			borderHeightSlider.setBounds(665, 25, 50, 290);
			borderHeightSlider.addSliderListener(this);
		}
		return borderHeightSlider;
	}

	/**
	 * CSR, experimental: a border's start and end widths, which take the place of its
	 * width, as a side's do: a border has a width or a start and end width, and the
	 * same at both ends is saved as its width.
	 */
	private SegmentSlider getBorderStartWidthSlider()
	{
		if (borderStartWidthSlider == null)
		{
			borderStartWidthSlider = new SegmentSlider(0, 20, 0, 0.001, side.getBorderStartWidth(), "Width", "Start", "BorderStartWidth", true, false);
			borderStartWidthSlider.setBounds(720, 25, 50, 290);
			borderStartWidthSlider.addSliderListener(this);
			borderStartWidthSlider.setVisible(false);
		}
		return borderStartWidthSlider;
	}

	private SegmentSlider getBorderEndWidthSlider()
	{
		if (borderEndWidthSlider == null)
		{
			borderEndWidthSlider = new SegmentSlider(0, 20, 0, 0.001, side.getBorderEndWidth(), "Width", "End", "BorderEndWidth", true, false);
			borderEndWidthSlider.setBounds(775, 25, 50, 290);
			borderEndWidthSlider.addSliderListener(this);
			borderEndWidthSlider.setVisible(false);
		}
		return borderEndWidthSlider;
	}

	/**
	 * CSR, experimental: a border's start and end heights, which take the place of its
	 * height as its start and end widths take the place of its width.
	 */
	private SegmentSlider getBorderStartHeightSlider()
	{
		if (borderStartHeightSlider == null)
		{
			borderStartHeightSlider = new SegmentSlider(0, 5, 0, 0.001, side.getBorderStartHeight(), "Height", "Start", "BorderStartHeight", true, false);
			borderStartHeightSlider.setBounds(610, 25, 50, 290);
			borderStartHeightSlider.addSliderListener(this);
			borderStartHeightSlider.setVisible(false);
		}
		return borderStartHeightSlider;
	}

	private SegmentSlider getBorderEndHeightSlider()
	{
		if (borderEndHeightSlider == null)
		{
			borderEndHeightSlider = new SegmentSlider(0, 5, 0, 0.001, side.getBorderEndHeight(), "Height", "End", "BorderEndHeight", true, false);
			borderEndHeightSlider.setBounds(665, 25, 50, 290);
			borderEndHeightSlider.addSliderListener(this);
			borderEndHeightSlider.setVisible(false);
		}
		return borderEndHeightSlider;
	}

	/**
	 * CSR, experimental: the curb inside a plan border (SegmentSide.curbStartWidth), at
	 * its inner edge: its heights (at its outer edge) and widths at the segment's
	 * start and end. Not set, a start is the previous segment's end and an end the
	 * start (GameSides).
	 */
	private SegmentSlider getCurbStartHeightSlider()
	{
		if (curbStartHeightSlider == null)
		{
			curbStartHeightSlider = new SegmentSlider(0, 1, 0, 0.001, side.getCurbStartHeight(), "Curb h", "Start", "CurbStartHeight", true, false);
			curbStartHeightSlider.setBounds(0, 25, 50, 290);
			curbStartHeightSlider.addSliderListener(this);
			curbStartHeightSlider.setVisible(false);
		}
		return curbStartHeightSlider;
	}

	private SegmentSlider getCurbEndHeightSlider()
	{
		if (curbEndHeightSlider == null)
		{
			curbEndHeightSlider = new SegmentSlider(0, 1, 0, 0.001, side.getCurbEndHeight(), "Curb h", "End", "CurbEndHeight", true, false);
			curbEndHeightSlider.setBounds(0, 25, 50, 290);
			curbEndHeightSlider.addSliderListener(this);
			curbEndHeightSlider.setVisible(false);
		}
		return curbEndHeightSlider;
	}

	private SegmentSlider getCurbStartWidthSlider()
	{
		if (curbStartWidthSlider == null)
		{
			curbStartWidthSlider = new SegmentSlider(0, 10, 0, 0.001, side.getCurbStartWidth(), "Curb w", "Start", "CurbStartWidth", true, false);
			curbStartWidthSlider.setBounds(0, 25, 50, 290);
			curbStartWidthSlider.addSliderListener(this);
			curbStartWidthSlider.setVisible(false);
		}
		return curbStartWidthSlider;
	}

	private SegmentSlider getCurbEndWidthSlider()
	{
		if (curbEndWidthSlider == null)
		{
			curbEndWidthSlider = new SegmentSlider(0, 10, 0, 0.001, side.getCurbEndWidth(), "Curb w", "End", "CurbEndWidth", true, false);
			curbEndWidthSlider.setBounds(0, 25, 50, 290);
			curbEndWidthSlider.addSliderListener(this);
			curbEndWidthSlider.setVisible(false);
		}
		return curbEndWidthSlider;
	}

	/** CSR, experimental: the surface of the curb inside a plan border */
	private SurfaceComboBox getCurbSurfaceComboBox()
	{
		if (curbSurfaceComboBox == null)
		{
			curbSurfaceComboBox = new SurfaceComboBox(parent.editorFrame, curbSurfaceVector);
			curbSurfaceComboBox.setBounds(0, 350, 200, 23);
			curbSurfaceComboBox.setVisible(false);
			curbSurfaceComboBox.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					// a choice is an edit (undo, save, redraw); filling in the shown value isn't
					if (filling || curbSurfaceComboBox.getSelectedItem() == null)
						return;
					String surface = curbSurfaceComboBox.getSelectedItem() + "";
					if (surface.equals(side.getCurbSurface()))
						return;
					side.setCurbSurface(surface);
					parent.sideChanged();
				}
			});
		}
		return curbSurfaceComboBox;
	}

	/**
	 * @return whether the curb inside a plan border is shown: CSR's experimental
	 *         variable borders, and the border is plan here (set or carried on)
	 */
	private boolean curbShown()
	{
		if (!variableBorder())
			return false;
		String style = side.getBorderStyle();
		if ((style == null || style.isEmpty()) && segment != null)
			style = utils.circuit.GameSides.of(segment, side.isRight(), parent.editorFrame).borderStyle;
		return "plan".equals(style);
	}

	/**
	 * Shows the curb inside a plan border, its values set or carried on (greyed
	 * out), or hides it where the border can't have one.
	 */
	private void showCurb()
	{
		if (curbStartHeightSlider == null)
			return;
		boolean shown = curbShown();
		for (java.awt.Component c : new java.awt.Component[] { getCurbStartHeightSlider(), getCurbEndHeightSlider(), getCurbStartWidthSlider(),
			getCurbEndWidthSlider(), getCurbSurfaceComboBox() })
			c.setVisible(shown);
		if (curbSurfaceLabel != null)
			curbSurfaceLabel.setVisible(shown);
		if (!shown)
			return;
		if (segment != null)
		{
			utils.circuit.GameSides.State state = utils.circuit.GameSides.of(segment, side.isRight(), parent.editorFrame);
			getCurbStartHeightSlider().setInherited(state.curbStartHeight,
				"Not set: the curb starts as high as the previous segment's curb ends. Check the box to set it.");
			getCurbEndHeightSlider().setInherited(state.curbEndHeight, "Not set: the curb ends as high as it starts. Check the box to set it.");
			getCurbStartWidthSlider().setInherited(state.curbStartWidth,
				"Not set: the curb starts as wide as the previous segment's curb ends (0: no curb). Check the box to set it.");
			getCurbEndWidthSlider().setInherited(state.curbEndWidth, "Not set: the curb ends as wide as it starts. Check the box to set it.");
		}
		getCurbStartHeightSlider().setValue(side.getCurbStartHeight());
		getCurbEndHeightSlider().setValue(side.getCurbEndHeight());
		getCurbStartWidthSlider().setValue(side.getCurbStartWidth());
		getCurbEndWidthSlider().setValue(side.getCurbEndWidth());
		String surface = side.getCurbSurface();
		addSurface(curbSurfaceVector, surface);
		boolean was = filling;
		filling = true;
		try
		{
			if (surface != null && !surface.isEmpty())
				getCurbSurfaceComboBox().setSelectedItem(surface);
			else
				getCurbSurfaceComboBox().setSelectedIndex(-1);
		}
		finally
		{
			filling = was;
		}
	}

	private SegmentSlider getSideStartHeightSlider()
	{
		if (sideStartHeightSlider == null)
		{
			sideStartHeightSlider = new SegmentSlider(-5, 5, 0, 0.001, side.getSideStartHeight(), "Height", "Start", "SideStartHeight", true, false);
			sideStartHeightSlider.setBounds(303, 25, 50, 290);
			sideStartHeightSlider.addSliderListener(this);
			sideStartHeightSlider.setVisible(false);
		}
		return sideStartHeightSlider;
	}

	private SegmentSlider getSideEndHeightSlider()
	{
		if (sideEndHeightSlider == null)
		{
			sideEndHeightSlider = new SegmentSlider(-5, 5, 0, 0.001, side.getSideEndHeight(), "Height", "End", "SideEndHeight", true, false);
			sideEndHeightSlider.setBounds(358, 25, 50, 290);
			sideEndHeightSlider.addSliderListener(this);
			sideEndHeightSlider.setVisible(false);
		}
		return sideEndHeightSlider;
	}

	/**
	 * @return where the side's tangent sliders go: away from the track, past its
	 *         height sliders on the left side, past its width sliders on the right
	 *         (between the side's sliders and the barrier's)
	 */
	private int tangentX()
	{
		return side.isRight() ? 523 : 193;
	}

	/**
	 * CSR, experimental: how the side's width goes from its start width to its end
	 * width: linear, a straight line, as the game builds it; or spline, a curve its
	 * start and end tangents set, as the profile's heights are (see SegmentSide.sideEdgeMode)
	 */
	private JComboBox<String> getEdgeComboBox()
	{
		if (edgeComboBox == null)
		{
			edgeComboBox = new JComboBox<String>(new String[] { SegmentSide.EDGE_LINEAR, SegmentSide.EDGE_SPLINE });
			edgeComboBox.setBounds(tangentX(), 400, 105, 23);
			edgeComboBox.setToolTipText("<html>How the side's width goes from its start width to its end width: linear, a straight line;<br>"
				+ "or spline, a curve its start and end tangents set, as the profile's heights are (CSR, experimental)</html>");
			edgeComboBox.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					if (filling || side == null || edgeComboBox.getSelectedItem() == null)
						return;
					boolean spline = SegmentSide.EDGE_SPLINE.equals(edgeComboBox.getSelectedItem());
					if (spline == side.isEdgeSpline())
						return;
					side.setSideEdgeMode(spline ? SegmentSide.EDGE_SPLINE : null);
					showSideTangents();
					parent.sideChanged();
				}
			});
		}
		return edgeComboBox;
	}

	private SegmentSlider getSideStartTangentSlider()
	{
		if (sideStartTangentSlider == null)
		{
			sideStartTangentSlider = new SegmentSlider(-200, 200, 0, 0.001, side.getSideStartTangent(), "Tangent", "Start", "SideStartTangent", true, false);
			sideStartTangentSlider.setBounds(tangentX(), 25, 50, 290);
			sideStartTangentSlider.addSliderListener(this);
			sideStartTangentSlider.setVisible(false);
		}
		return sideStartTangentSlider;
	}

	private SegmentSlider getSideEndTangentSlider()
	{
		if (sideEndTangentSlider == null)
		{
			sideEndTangentSlider = new SegmentSlider(-200, 200, 0, 0.001, side.getSideEndTangent(), "Tangent", "End", "SideEndTangent", true, false);
			sideEndTangentSlider.setBounds(tangentX() + 55, 25, 50, 290);
			sideEndTangentSlider.addSliderListener(this);
			sideEndTangentSlider.setVisible(false);
		}
		return sideEndTangentSlider;
	}

	/**
	 * Shows the side's edge mode and its tangents: with edge mode spline, a tangent that
	 * isn't set is the side before's end tangent, shown greyed out; a linear side's
	 * tangents aren't used
	 */
	private void showSideTangents()
	{
		if (panel == null)
			return;
		boolean wasFilling = filling;
		filling = true;
		try
		{
			getEdgeComboBox().setSelectedItem(side.isEdgeSpline() ? SegmentSide.EDGE_SPLINE : SegmentSide.EDGE_LINEAR);
		}
		finally
		{
			filling = wasFilling;
		}
		boolean spline = side.isEdgeSpline();
		getSideStartTangentSlider().setEnabled(spline);
		getSideEndTangentSlider().setEnabled(spline);
		getSideStartTangentSlider().setValue(side.getSideStartTangent());
		getSideEndTangentSlider().setValue(side.getSideEndTangent());
		if (spline && segment != null && variableBorder())
		{
			utils.circuit.GameSides.State state = utils.circuit.GameSides.of(segment, side.isRight(), parent.editorFrame);
			getSideStartTangentSlider().setInherited(state.sideStartTangent,
				"Not set: the side's width starts with the slope the previous segment's side ends with. Check the box to set it.");
			getSideEndTangentSlider().setInherited(state.sideEndTangent,
				"Not set: the side's width ends with the slope the previous segment's side ends with. Check the box to set it.");
		}
	}

	private static final String	LOCKED_TIP	= "<html>The barrier is locked where the georeferenced data (OpenStreetMap) put it:<br>"
		+ "the side's widths follow the border's and the track's to keep it there.<br>Uncheck Locked under Barrier to edit them.</html>";

	/** CSR, experimental: whether the barrier is kept where it is, the side's widths following the border's and the track's */
	private javax.swing.JCheckBox getBarrierLockCheckBox()
	{
		if (barrierLockCheckBox == null)
		{
			barrierLockCheckBox = new javax.swing.JCheckBox("Locked");
			barrierLockCheckBox.setBounds(135, 2, 70, 23);
			barrierLockCheckBox.setToolTipText("<html>Keep the barrier where it is: where the georeferenced data (OpenStreetMap) put it.<br>"
				+ "Changing the border's or the track's width changes the side's widths instead,<br>and the side's widths can't be edited.</html>");
			barrierLockCheckBox.setVisible(false);
			barrierLockCheckBox.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					if (filling)
						return;
					side.setBarrierLocked(barrierLockCheckBox.isSelected());
					showSideWidths();
					parent.sideChanged();
				}
			});
		}
		return barrierLockCheckBox;
	}

	/** @return whether the side's barrier is locked and kept where it is (CSR, experimental) */
	private boolean barrierLocked()
	{
		return segment != null && side.isBarrierLocked() && utils.circuit.BarrierLock.available(parent.editorFrame);
	}

	/**
	 * Shows the side's widths: with its barrier locked, the widths the game uses,
	 * which can't be changed here, and the border's widths only as wide as keep the
	 * side 0 wide or more; else the widths as they are, to edit.
	 */
	void showSideWidths()
	{
		if (panel == null)
			return;
		boolean available = segment != null && utils.circuit.BarrierLock.available(parent.editorFrame);
		boolean locked = barrierLocked();
		boolean wasFilling = filling;
		filling = true;
		try
		{
			getBarrierLockCheckBox().setVisible(available);
			getBarrierLockCheckBox().setSelected(side.isBarrierLocked());
		}
		finally
		{
			filling = wasFilling;
		}
		// the lock beside the barrier's title, or not
		arrange();
		if (locked)
		{
			utils.circuit.GameSides.State state = utils.circuit.GameSides.of(segment, side.isRight(), parent.editorFrame);
			getSideStartWidthSlider().setValueFrozen(Double.isNaN(side.getSideStartWidth()) ? state.sideStartWidth : side.getSideStartWidth());
			getSideEndWidthSlider().setValueFrozen(Double.isNaN(side.getSideEndWidth()) ? state.sideEndWidth : side.getSideEndWidth());
		}
		else
		{
			getSideStartWidthSlider().setEnabled(true);
			getSideEndWidthSlider().setEnabled(true);
			getSideStartWidthSlider().setValue(side.getSideStartWidth());
			getSideEndWidthSlider().setValue(side.getSideEndWidth());
		}
		double[] limits = locked ? utils.circuit.BarrierLock.limits(parent.editorFrame, segment, side.isRight()) : null;
		double start = limits == null ? Double.NaN : limits[0], end = limits == null ? Double.NaN : limits[1];
		getBorderStartWidthSlider().setLimits(Double.NaN, start, false);
		getBorderEndWidthSlider().setLimits(Double.NaN, end, false);
		getBorderWidthSlider().setLimits(Double.NaN, Double.isNaN(start) ? end : Double.isNaN(end) ? start : Math.min(start, end), false);
	}

	/** @return whether the border's start and end widths and heights are shown: CSR's, with the experimental preference on */
	private boolean variableBorder()
	{
		return parent.editorFrame.getVariableBorderWidth();
	}

	/**
	 * Shows the border's height and width, or its start and end heights and widths
	 * in their place, and places its sliders: the left side's border is next to the
	 * track at the right, so its sliders move left to make room
	 */
	private void layOutBorder()
	{
		if (panel == null)
			return;
		boolean variable = variableBorder();
		int slider = 55;
		// start height, end height, start width, end width in place of height, width
		int move = variable && !side.isRight() ? -2 * slider : 0;
		// the title, surface and style stay centred over the sliders: four take the
		// room of two, so they move by one slider, away from the track's side
		int centre = variable ? (side.isRight() ? slider : -slider) : 0;
		borderLabel.setLocation(borderLabelX + centre, borderLabel.getY());
		for (int i = 0; i < borderBelow.length; i++)
			borderBelow[i].setLocation(borderBelowX[i] + centre, borderBelow[i].getY());
		getBorderHeightSlider().setLocation(borderHeightX, getBorderHeightSlider().getY());
		getBorderStartHeightSlider().setLocation(borderHeightX + move, getBorderStartHeightSlider().getY());
		getBorderEndHeightSlider().setLocation(borderHeightX + move + slider, getBorderEndHeightSlider().getY());
		getBorderStartWidthSlider().setLocation(borderHeightX + move + 2 * slider, getBorderStartWidthSlider().getY());
		getBorderEndWidthSlider().setLocation(borderHeightX + move + 3 * slider, getBorderEndWidthSlider().getY());
		getBorderHeightSlider().setVisible(!variable);
		getBorderWidthSlider().setVisible(!variable);
		getBorderStartHeightSlider().setVisible(variable);
		getBorderEndHeightSlider().setVisible(variable);
		getBorderStartWidthSlider().setVisible(variable);
		getBorderEndWidthSlider().setVisible(variable);
		// the side's outer edge's start and end heights go before its widths, the
		// four centred where the two widths are without them
		getSideStartHeightSlider().setVisible(variable);
		getSideEndHeightSlider().setVisible(variable);
		edgeLabel.setVisible(variable);
		getEdgeComboBox().setVisible(variable);
		getSideStartTangentSlider().setVisible(variable);
		getSideEndTangentSlider().setVisible(variable);
		getSideStartWidthSlider().setLocation(variable ? 413 : 358, getSideStartWidthSlider().getY());
		getSideEndWidthSlider().setLocation(variable ? 468 : 413, getSideEndWidthSlider().getY());
		boolean enabled = getBorderWidthSlider().isEnabled();
		getBorderStartWidthSlider().setEnabled(enabled);
		getBorderEndWidthSlider().setEnabled(enabled);
		// (a plan border's height is 0: CSR ignores any other)
		boolean heights = getBorderHeightSlider().isEnabled() && !"plan".equals(side.getBorderStyle());
		getBorderStartHeightSlider().setEnabled(heights);
		getBorderEndHeightSlider().setEnabled(heights);
		showBorderWidths();
		showCurb();
		arrange();
	}

	/** a slider's width and the distance from one slider to the next, px */
	private static final int	SLIDER		= 50, PITCH = 55;
	/** the least room between two columns, and at the panel's edges, px */
	private static final int	MIN_GAP		= 10;

	/**
	 * Lays out the panel across the tab's width: the barrier, the side and the
	 * border, each a column of its sliders shown with its title over them and its
	 * surface and style under them, all centred on its sliders, the columns spread
	 * evenly. As the track is seen from above: the left side goes barrier, side,
	 * border towards the track, the right side border, side, barrier away from it.
	 * The side's tangents are away from the track, its edge mode under its surface.
	 */
	private void arrange()
	{
		if (panel == null || titleLabel == null)
			return;
		boolean right = side.isRight();
		java.util.List<java.awt.Component> barrierSliders = shown(getBarrierHeightSlider(), getBarrierWidthSlider());
		java.util.List<java.awt.Component> sideSliders = right
			? shown(getSideStartHeightSlider(), getSideEndHeightSlider(), getSideStartWidthSlider(), getSideEndWidthSlider(),
				getSideStartTangentSlider(), getSideEndTangentSlider())
			: shown(getSideStartTangentSlider(), getSideEndTangentSlider(), getSideStartHeightSlider(), getSideEndHeightSlider(),
				getSideStartWidthSlider(), getSideEndWidthSlider());
		java.util.List<java.awt.Component> borderSliders = shown(getBorderStartHeightSlider(), getBorderEndHeightSlider(),
			getBorderStartWidthSlider(), getBorderEndWidthSlider(), getBorderHeightSlider(), getBorderWidthSlider());
		// the curb inside a plan border (CSR, experimental), next to the track as it is:
		// to the border's right on the left side, to its left on the right side
		java.util.List<java.awt.Component> curbSliders = shown(getCurbStartHeightSlider(), getCurbEndHeightSlider(),
			getCurbStartWidthSlider(), getCurbEndWidthSlider());
		int borderOwn = borderSliders.size();
		if (right)
			borderSliders.addAll(0, curbSliders);
		else
			borderSliders.addAll(curbSliders);
		java.util.List<java.util.List<java.awt.Component>> columns = new java.util.ArrayList<java.util.List<java.awt.Component>>();
		columns.add(barrierSliders);
		columns.add(sideSliders);
		columns.add(borderSliders);
		java.awt.Component[][] titles = { { barrierLabel, getBarrierLockCheckBox() }, { sideLabel }, { borderLabel } };
		java.awt.Component[][] below = { { barrierSurfaceLabel, getBarrierSurfaceComboBox(), barrierStyleLabel, getBarrierStyleComboBox() },
			{ sideSurfaceLabel, getSideSurfaceComboBox() }, { borderSurfaceLabel, getBorderSurfaceComboBox(), borderStyleLabel, getBorderStyleComboBox() } };
		// each column's width: its sliders, title or widest box
		int[] width = new int[3];
		int total = 0;
		for (int c = 0; c < 3; c++)
		{
			width[c] = Math.max(columns.get(c).size() * PITCH - (PITCH - SLIDER), titleWidth(titles[c]));
			for (java.awt.Component b : below[c])
				width[c] = Math.max(width[c], b.getWidth());
			total += width[c];
		}
		int room = Math.max(getWidth() - 2 * panel.getX(), total + 4 * MIN_GAP);
		panel.setSize(room, panel.getHeight());
		titleLabel.setSize(titleLabel.getPreferredSize());
		titleLabel.setLocation(panel.getX() + (room - titleLabel.getWidth()) / 2, titleLabel.getY());
		int gap = (room - total) / 4;
		int[] order = right ? new int[] { 2, 1, 0 } : new int[] { 0, 1, 2 };
		int x = gap, sideCentre = 0;
		for (int c : order)
		{
			int centre = x + width[c] / 2;
			if (c == 1)
				sideCentre = centre;
			// the sliders side by side
			java.util.List<java.awt.Component> sliders = columns.get(c);
			int left = centre - (sliders.size() * PITCH - (PITCH - SLIDER)) / 2;
			for (int i = 0; i < sliders.size(); i++)
				sliders.get(i).setLocation(left + i * PITCH, sliders.get(i).getY());
			// the title, with the barrier's lock beside it
			int t = centre - titleWidth(titles[c]) / 2;
			for (java.awt.Component part : titles[c])
				if (part.isVisible())
				{
					part.setSize(part.getPreferredSize().width, part.getHeight());
					part.setLocation(t, part.getY());
					t += part.getWidth() + 5;
				}
			// with a curb in the border, the border's surface and style under its own
			// sliders, and the curb's surface under the curb's
			int belowCentre = centre;
			if (c == 2 && !curbSliders.isEmpty())
			{
				int curbFirst = right ? 0 : borderOwn, ownFirst = right ? curbSliders.size() : 0;
				belowCentre = left + ownFirst * PITCH + (borderOwn * PITCH - (PITCH - SLIDER)) / 2;
				int curbCentre = left + curbFirst * PITCH + (curbSliders.size() * PITCH - (PITCH - SLIDER)) / 2;
				curbSurfaceLabel.setSize(curbSurfaceLabel.getPreferredSize().width, curbSurfaceLabel.getHeight());
				curbSurfaceLabel.setLocation(curbCentre - curbSurfaceLabel.getWidth() / 2, curbSurfaceLabel.getY());
				getCurbSurfaceComboBox().setLocation(curbCentre - getCurbSurfaceComboBox().getWidth() / 2, getCurbSurfaceComboBox().getY());
			}
			for (java.awt.Component b : below[c])
			{
				if (b instanceof JLabel)
					b.setSize(b.getPreferredSize().width, b.getHeight());
				b.setLocation(belowCentre - b.getWidth() / 2, b.getY());
			}
			x += width[c] + gap;
		}
		// the edge mode under the side's surface, as the others' styles are
		edgeLabel.setSize(edgeLabel.getPreferredSize().width, edgeLabel.getHeight());
		edgeLabel.setLocation(sideCentre - edgeLabel.getWidth() / 2, edgeLabel.getY());
		getEdgeComboBox().setLocation(sideCentre - getEdgeComboBox().getWidth() / 2, getEdgeComboBox().getY());
		panel.repaint();
	}

	/** @return the components that are shown, in order */
	private static java.util.List<java.awt.Component> shown(java.awt.Component... components)
	{
		java.util.List<java.awt.Component> list = new java.util.ArrayList<java.awt.Component>();
		for (java.awt.Component c : components)
			if (c.isVisible())
				list.add(c);
		return list;
	}

	/** @return how wide a title is: its parts shown, side by side */
	private static int titleWidth(java.awt.Component[] parts)
	{
		int w = -5;
		for (java.awt.Component part : parts)
			if (part.isVisible())
				w += part.getPreferredSize().width + 5;
		return Math.max(0, w);
	}

	/**
	 * Shows the border's widths and heights: a width is both its start and its end
	 * width. A start width that isn't set is the previous segment's end width, and an
	 * end width that isn't set is the start width: those show greyed out. Heights the
	 * same way.
	 */
	private void showBorderWidths()
	{
		if (segment != null && variableBorder())
		{
			utils.circuit.GameSides.State state = utils.circuit.GameSides.of(segment, side.isRight(), parent.editorFrame);
			getBorderStartWidthSlider().setInherited(state.borderStartWidth,
				"Not set: the border starts as wide as the previous segment's border ends. Check the box to set it.");
			getBorderEndWidthSlider().setInherited(state.borderEndWidth,
				"Not set: the border ends as wide as it starts. Check the box to set it.");
			// (a curb whose "height" is set and whose width changes: its height goes with its width)
			double[] heights = utils.circuit.GameSides.borderHeights(state);
			getBorderStartHeightSlider().setInherited(heights[0],
				"Not set: the border starts as high as the previous segment's border ends, or 0 high where it has no width. Check the box to set it.");
			getBorderEndHeightSlider().setInherited(heights[1],
				"Not set: the border ends as high as it starts, or 0 high where it has no width. Check the box to set it.");
			shownHeights = heights;
		}
		else
		{
			shownHeights = null;
		}
		double width = side.getBorderWidth();
		getBorderWidthSlider().setValue(width);
		getBorderStartWidthSlider().setValue(Double.isNaN(width) ? side.getBorderStartWidth() : width);
		getBorderEndWidthSlider().setValue(Double.isNaN(width) ? side.getBorderEndWidth() : width);
		// one height is both of its heights, or for a curb whose width changes, which
		// that height makes taper, the heights it is drawn and saved with
		double height = side.getBorderHeight();
		getBorderStartHeightSlider().setValue(Double.isNaN(height) ? side.getBorderStartHeight() : shownHeights != null ? shownHeights[0] : height);
		getBorderEndHeightSlider().setValue(Double.isNaN(height) ? side.getBorderEndHeight() : shownHeights != null ? shownHeights[1] : height);
		// the side's outer edge: raised from where the side's tilt puts it, by 0 when not set
		getSideStartHeightSlider().setValue(side.getSideStartHeight());
		getSideEndHeightSlider().setValue(side.getSideEndHeight());
		getSideStartHeightSlider().setInherited(0,
			"Not set: the side's outer edge starts where the side's tilt puts it, 0 higher. Check the box to raise or lower it.");
		getSideEndHeightSlider().setInherited(0,
			"Not set: the side's outer edge ends where the side's tilt puts it, 0 higher. Check the box to raise or lower it.");
		showSideWidths();
		showSideTangents();
	}

	// the border's start and end heights as the sliders show them (showBorderWidths)
	private double[]			shownHeights;

	public void update()
	{
	}

	/**
	 * @return Returns the titleLabel.
	 */
	public String getTitle()
	{
		return titleLabel.getText();
	}
	/**
	 * @param titleLabel
	 *            The titleLabel to set.
	 */
	public void setTitle(String title)
	{
		this.titleLabel.setText(title);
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
				Collections.sort(surfaceVector);
			}
		}
	}

	/**
	 * @param fixes whether to offer the interactive fixes (when that preference is on)
	 */
	public void setSide(Segment segment, SegmentSide side, boolean fixes)
	{
		filling = true;
		try
		{
			fillSide(segment, side, fixes && parent.editorFrame.getInteractiveFixes());
		}
		finally
		{
			filling = false;
		}
		// before the panel exists there is nothing to show them on
		if (panel != null)
			showProblems();
	}

	/**
	 * Shows the side's values that the game ignores or reads differently, the ones
	 * Check reports (GameSides.problems), in red, with why in their tool tips.
	 */
	public void showProblems()
	{
		if (segment == null || side == null)
			return;
		java.util.Map<String, StringBuilder> tips = new java.util.HashMap<String, StringBuilder>();
		utils.SegmentVector segments = parent.editorFrame.getTrackData().getSegments();
		int i = segments == null ? -1 : segments.indexOf(segment);
		Segment previous = i > 0 ? segments.get(i - 1) : null;
		for (utils.circuit.GameSides.Problem problem : utils.circuit.GameSides.problems(segment, previous, side.isRight(), parent.editorFrame))
		{
			StringBuilder tip = tips.get(problem.field);
			if (tip == null)
				tips.put(problem.field, tip = new StringBuilder());
			else
				tip.append("<br>");
			tip.append("<b>Warning:</b> ").append(Character.toUpperCase(problem.text.charAt(0))).append(problem.text.substring(1)
				.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")).append('.');
		}
		// CSR: a tapered curb and the curb after it should have the same slope; shown
		// on both segments, as either one's height can be changed
		if (segments != null && i >= 0)
		{
			int count = segments.size();
			Segment before = segments.get((i - 1 + count) % count);
			Segment after = segments.get((i + 1) % count);
			// and a border that steps where it meets one of the same surface
			// (GameSides.borderStep): shown on its widths, its heights or both
			String ownStep = utils.circuit.GameSides.borderStep(segment, after, side.isRight(), parent.editorFrame);
			String fromBeforeStep = before == segment ? null
				: utils.circuit.GameSides.borderStep(before, segment, side.isRight(), parent.editorFrame);
			String own = ownStep != null ? ownStep : utils.circuit.GameSides.curbSlopeMismatch(segment, after, side.isRight(), parent.editorFrame);
			String fromBefore = fromBeforeStep != null ? fromBeforeStep : before == segment ? null
				: utils.circuit.GameSides.curbSlopeMismatch(before, segment, side.isRight(), parent.editorFrame);
			String[][] warnings = { { "This segment's ", own }, { "Segment " + before.getName() + "'s ", fromBefore } };
			for (String[] warning : warnings)
			{
				if (warning[1] == null)
					continue;
				boolean step = warning[1] == ownStep || warning[1] == fromBeforeStep;
				java.util.List<String> keys = new java.util.ArrayList<String>();
				if (!step || warning[1].contains("so its height") || warning[1].contains("width and height step"))
					keys.add("border height");
				if (step && warning[1].contains("so its width"))
					keys.add("border width");
				for (String key : keys)
				{
					StringBuilder tip = tips.get(key);
					if (tip == null)
						tips.put(key, tip = new StringBuilder());
					else
						tip.append("<br>");
					tip.append("<b>Warning:</b> ").append(warning[0]).append(warning[1]
						.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")).append('.');
				}
			}
		}
		getBorderWidthSlider().setProblem(tip(tips.get("border width")));
		getBorderStartWidthSlider().setProblem(tip(tips.get("border width")));
		getBorderEndWidthSlider().setProblem(tip(tips.get("border width")));
		getSideStartWidthSlider().setProblem(tip(tips.get("side start width")));
		getSideEndWidthSlider().setProblem(tip(tips.get("side end width")));
		// a locked barrier's side widths say why they can't be changed
		if (barrierLocked())
		{
			if (tips.get("side start width") == null)
				setToolTip(getSideStartWidthSlider(), LOCKED_TIP);
			if (tips.get("side end width") == null)
				setToolTip(getSideEndWidthSlider(), LOCKED_TIP);
		}
		getBorderHeightSlider().setProblem(tip(tips.get("border height")));
		getBorderStartHeightSlider().setProblem(tip(tips.get("border height")));
		getBorderEndHeightSlider().setProblem(tip(tips.get("border height")));
		getBarrierWidthSlider().setProblem(tip(tips.get("barrier width")));
		getBarrierHeightSlider().setProblem(tip(tips.get("barrier height")));
		// a version 3 track's barrier comes from the Main Track, and says so
		if (isVersion3())
		{
			for (SegmentSlider slider : new SegmentSlider[] { getBarrierWidthSlider(), getBarrierHeightSlider() })
			{
				if (slider.getToolTipText() == null)
					setToolTip(slider, VERSION3_BARRIER_TIP);
			}
		}
		showProblem(getBorderStyleComboBox(), borderStyleLabel, tip(tips.get("border style")));
		showProblem(getBarrierStyleComboBox(), barrierStyleLabel, tip(tips.get("barrier style")));
	}

	/** @return the warnings as a tool tip that wraps, null for none */
	private static String tip(StringBuilder warnings)
	{
		return warnings == null ? null : "<html><body style='width: 350px'><font color=red>" + warnings + "</font></body></html>";
	}

	private static void showProblem(JComboBox<String> comboBox, JLabel label, String tip)
	{
		comboBox.setForeground(tip != null ? java.awt.Color.RED : javax.swing.UIManager.getColor("ComboBox.foreground"));
		comboBox.setToolTipText(tip);
		label.setForeground(tip != null ? java.awt.Color.RED : javax.swing.UIManager.getColor("Label.foreground"));
		label.setToolTipText(tip);
	}

	/**
	 * Selects style, adding it to the list when the list doesn't have it (a style
	 * the game reads differently, like a "curb" barrier), so the segment's own style
	 * is shown instead of the previous segment's.
	 */
	private static void selectStyle(JComboBox<String> comboBox, String style)
	{
		DefaultComboBoxModel<String> model = (DefaultComboBoxModel<String>) comboBox.getModel();
		if (model.getIndexOf(style) == -1)
			model.addElement(style);
		comboBox.setSelectedItem(style);
	}

	/**
	 * Applies an interactive fix, and tells the dialog when it changed the side: the
	 * change has to be undoable and saved like any other edit.
	 */
	private void fix(Runnable fix, SegmentSide side)
	{
		Snapshot before = new Snapshot(side);
		fix.run();
		if (!before.sameAs(new Snapshot(side)))
			parent.fixApplied();
	}

	private void fillSide(Segment segment, SegmentSide side, boolean fixes)
	{
		this.side = side;
		this.segment = segment;

		// update side
		String surface = this.side.getSideSurface();
		addSurface(sideSurfaceVector, surface);

		if (surface != null)
			this.getSideSurfaceComboBox().setSelectedItem(surface);
		else
			this.getSideSurfaceComboBox().setSelectedIndex(-1);

		this.getSideStartWidthSlider().setValue(side.getSideStartWidth());
		this.getSideEndWidthSlider().setValue(side.getSideEndWidth());

		// update border
		surface = this.side.getBorderSurface();
		addSurface(borderSurfaceVector, surface);	

		if (surface != null && !surface.isEmpty())
			this.getBorderSurfaceComboBox().setSelectedItem(surface);
		else
			this.getBorderSurfaceComboBox().setSelectedIndex(-1);

		String style = side.getBorderStyle();
		if (style == null || style.isEmpty())
			style = "none";
		// a fresh list each time, so an unlisted style shown for one segment isn't offered for the next
		getBorderStyleComboBox().setModel(new DefaultComboBoxModel<String>(borderStyleItems));
		selectStyle(getBorderStyleComboBox(), style);
		if (fixes)
			fix(() -> fixBorder(segment, side), side);
		switch (style)
		{
		case "none":
			getBorderHeightSlider().setValue(side.getBorderHeight());
			getBorderHeightSlider().setEnabled(false);
			getBorderWidthSlider().setValue(side.getBorderWidth());
			getBorderWidthSlider().setEnabled(false);
			break;
		case "plan":
			getBorderHeightSlider().setEnabled(true);
			getBorderHeightSlider().setValueFrozen(side.getBorderHeight());
			getBorderWidthSlider().setEnabled(true);
			getBorderWidthSlider().setValue(side.getBorderWidth());
			break;
		case "wall":
			getBorderHeightSlider().setEnabled(true);
			getBorderHeightSlider().setValue(side.getBorderHeight());
			getBorderWidthSlider().setEnabled(true);
			getBorderWidthSlider().setValue(side.getBorderWidth());
			break;
		case "curb":
		default:
			// the game makes any other border style a wall
			getBorderHeightSlider().setEnabled(true);
			getBorderHeightSlider().setValue(side.getBorderHeight());
			getBorderWidthSlider().setEnabled(true);
			getBorderWidthSlider().setValue(side.getBorderWidth());
			break;
		}
		layOutBorder();

		// update barrier
		if (isVersion3())
		{
			// no interactive fixes either: the games ignore a segment's barrier
			showVersion3Barrier();
			this.validate();
			this.repaint();
			return;
		}
		surface = this.side.getBarrierSurface();
		addSurface(barrierSurfaceVector, surface);

		if (surface != null)
			this.getBarrierSurfaceComboBox().setSelectedItem(surface);
		else
			this.getBarrierSurfaceComboBox().setSelectedIndex(-1);
		
		this.getBarrierHeightSlider().setValue(side.getBarrierHeight());
		this.getBarrierWidthSlider().setValue(side.getBarrierWidth());

		style = side.getBarrierStyle();
		if (style == null || style.isEmpty())
			style = "none";
		// the list depends on the game type and on the current style
		updatingBarrierStyle = true;
		getBarrierStyleComboBox().setModel(new DefaultComboBoxModel<String>(barrierStyleItems(style)));
		selectStyle(getBarrierStyleComboBox(), style);
		updatingBarrierStyle = false;
		if (fixes)
			fix(() -> fixBarrier(segment, side), side);
		switch (style)
		{
		case "none":
			getBarrierSurfaceComboBox().setSelectedIndex(-1);
			getBarrierHeightSlider().setValue(side.getBarrierHeight());
			getBarrierHeightSlider().setEnabled(false);
			getBarrierWidthSlider().setValue(side.getBarrierWidth());
			getBarrierWidthSlider().setEnabled(false);
			break;
		case "no barrier":
		case utils.circuit.GameSides.INVISIBLE:
			getBarrierHeightSlider().setEnabled(true);
			getBarrierHeightSlider().setValueFrozen(side.getBarrierHeight());
			getBarrierWidthSlider().setEnabled(true);
			getBarrierWidthSlider().setValueFrozen(side.getBarrierWidth());
			break;
		case "wall":
			getBarrierHeightSlider().setEnabled(true);
			getBarrierHeightSlider().setValue(side.getBarrierHeight());
			getBarrierWidthSlider().setEnabled(true);
			getBarrierWidthSlider().setValue(side.getBarrierWidth());
			break;
		case "fence":
		case "fence1":
		case "fence2":
			getBarrierHeightSlider().setEnabled(true);
			getBarrierHeightSlider().setValue(side.getBarrierHeight());
			getBarrierWidthSlider().setEnabled(true);
			getBarrierWidthSlider().setValueFrozen(side.getBarrierWidth());
			break;
		case "plan":
		case "curb":
		default:
			// a style the game doesn't know (see fixBarrier), but the values set here
			// are still edited
			getBarrierHeightSlider().setEnabled(true);
			getBarrierHeightSlider().setValue(side.getBarrierHeight());
			getBarrierWidthSlider().setEnabled(true);
			getBarrierWidthSlider().setValue(side.getBarrierWidth());
			break;
		}

		this.validate();
		this.repaint();
	}

	/**
	 * The interactive fix for a segment's border, from what the game makes of it. Only
	 * Speed Dreams and CSR ignore a plan border's height (they use 0): TORCS keeps it for
	 * the curb and wall borders after it, so it isn't wrong there.
	 */
	private void fixBorder(Segment segment, SegmentSide side)
	{
		if (parent.editorFrame.getGameType().planBorderResetsHeight() && "plan".equals(getBorderStyle(segment, side)))
			checkBorderPlan(segment, side);
	}

	/**
	 * @return whether the game knows a segment barrier style: wall and fence, fence1 and
	 *         fence2 only in Speed Dreams, and no barrier only in Speed Dreams
	 */
	private boolean isKnownBarrierStyle(String style)
	{
		GameType game = parent.editorFrame.getGameType();
		return style.equals("wall") || style.equals("fence") ||
			(game.hasFence1Fence2() && (style.equals("fence1") || style.equals("fence2"))) ||
			(game.hasNoBarrier() && style.equals("no barrier")) ||
			(variableBorder() && style.equals(utils.circuit.GameSides.INVISIBLE));
	}

	/**
	 * The interactive fix for a segment's barrier (version 4 and 5 tracks: version 3
	 * tracks only have the Main Track's). A style the game doesn't know is offered to be
	 * changed (TORCS makes it a wall, the others keep the barrier from before); otherwise
	 * the barrier the game uses, set here or from before, is checked for its style.
	 */
	private void fixBarrier(Segment segment, SegmentSide side)
	{
		String own = side.getBarrierStyle();
		if (own != null && !own.isEmpty() && !isKnownBarrierStyle(own))
		{
			checkBarrierInvalid(segment, side);
			return;
		}
		String style = side.isRight() ? segment.getValidRightBarrierStyle(parent.editorFrame) : segment.getValidLeftBarrierStyle(parent.editorFrame);
		if (style.equals("no barrier"))
			checkBarrierNoBarrier(segment, side);
		else if (style.equals("wall"))
			checkBarrierWall(segment, side);
		else if (style.startsWith("fence"))
			checkBarrierFence(segment, side);
	}

	private void checkBorderPlan(Segment segment, SegmentSide side)
	{
		// fix up bad value (height should be 0)
		if (getBorderHeight(segment, side) != 0)
		{
			String[] options = { "Set height to 0.0", "Set style to wall", "Set style to curb", "Ignore" };
			switch (JOptionPane.showOptionDialog(null, "Found " + side.getName() + getBorderStyleText(segment, side) + " with " +
					getBorderHeightText(segment, side) + " " + getBorderWidthText(segment, side) + " " + getBorderSurfaceText(segment, side),
					"Invalid Border Height", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[3]))
			{
			case 0: // set height to 0
				side.setBorderHeight(0);
				break;
			case 1: // set style to wall
				side.setBorderStyle("wall");
				getBorderStyleComboBox().setSelectedItem(side.getBorderStyle());
				break;
			case 2: // set style to curb
				side.setBorderStyle("curb");
				getBorderStyleComboBox().setSelectedItem(side.getBorderStyle());
				break;
			case 3: // ignore
				// nothing
				break;
			}
		}
	}

	private void checkBarrierInvalid(Segment segment, SegmentSide side)
	{
		// fix up bad value (a style the game doesn't know)
		// only Speed Dreams is offered no barrier (see basicBarrierStyleItems)
		boolean withoutNoBarrier = !parent.editorFrame.getGameType().hasNoBarrier();
		String[] options = withoutNoBarrier ?
			new String[] { "Set style to none", "Set style to fence", "Set style to wall", "Ignore" } :
			new String[] { "Set style to none", "Set style to no barrier", "Set style to fence", "Set style to wall", "Ignore" };
		String result = parent.editorFrame.getGameType().otherBarrierStylesAreWalls() ? "the game makes it a wall" : "the game keeps the barrier from before";
		int choice = JOptionPane.showOptionDialog(null, "Found " + side.getName() + getBarrierStyleText(segment, side) + " with" +
				getBarrierWidthText(segment, side) + getBarrierHeightText(segment, side) + getBarrierSurfaceText(segment, side) +
				"\n(" + result + ")",
				"Invalid Barrier Style", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[options.length - 1]);
		// the choices after none are one further on in the full list
		if (withoutNoBarrier && choice >= 1)
			choice++;
		switch (choice)
		{
		case 0: // none
			side.setBarrierStyle(null);
			side.setBarrierSurface(null);
			side.setBarrierHeight(Double.NaN);
			side.setBarrierWidth(Double.NaN);
			getBarrierSurfaceComboBox().setSelectedIndex(-1);
			getBarrierHeightSlider().setValue(side.getBarrierHeight());
			getBarrierHeightSlider().setEnabled(false);
			getBarrierWidthSlider().setValue(side.getBarrierWidth());
			getBarrierWidthSlider().setEnabled(false);
			break;
		case 1: // no barrier
			side.setBarrierStyle("no barrier");
			side.setBarrierSurface(null);
			side.setBarrierHeight(0.0);
			side.setBarrierWidth(0.0);
			getBarrierSurfaceComboBox().setSelectedIndex(-1);
			getBarrierHeightSlider().setEnabled(true);
			getBarrierHeightSlider().setValueFrozen(side.getBarrierHeight());
			getBarrierWidthSlider().setEnabled(true);
			getBarrierWidthSlider().setValueFrozen(side.getBarrierWidth());
			break;
		case 2: // fence
			side.setBarrierStyle("fence");
			// fix up bad value (width should be 0)
			getBarrierStyleComboBox().setSelectedItem(side.getBarrierStyle());
			checkBarrierFence(segment, side);
			getBarrierHeightSlider().setEnabled(true);
			getBarrierHeightSlider().setValue(side.getBarrierHeight());
			getBarrierWidthSlider().setEnabled(true);
			getBarrierWidthSlider().setValueFrozen(side.getBarrierWidth());
			break;
		case 3: // wall
			side.setBarrierStyle("wall");
			getBarrierStyleComboBox().setSelectedItem(side.getBarrierStyle());
			checkBarrierWall(segment, side);
			getBarrierHeightSlider().setEnabled(true);
			getBarrierHeightSlider().setValue(side.getBarrierHeight());
			getBarrierWidthSlider().setEnabled(true);
			getBarrierWidthSlider().setValueFrozen(side.getBarrierWidth());
			break;
		case 4: // ignore
			// nothing
			break;
		}
	}
	
	private void checkBarrierWall(Segment segment, SegmentSide side)
	{
		// fix up bad value (width should not be 0)
		if (getBarrierWidth(segment, side) == 0)
		{
			String[] options1 = { "Set width to " + SegmentSide.DEFAULT_BARRIER_WALL_WIDTH, "Set style to fence", "Ignore" };
			switch (JOptionPane.showOptionDialog(null, "Found " + side.getName() + getBarrierStyleText(segment, side) + " with" +
					getBarrierWidthText(segment, side) + getBarrierHeightText(segment, side) + getBarrierSurfaceText(segment, side),
					"Invalid Barrier Width", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options1, options1[2]))
			{
			case 0: // set width to default
				side.setBarrierWidth(SegmentSide.DEFAULT_BARRIER_WALL_WIDTH);
				break;
			case 1: // set style to fence
				side.setBarrierStyle("fence");
				getBarrierStyleComboBox().setSelectedItem(side.getBarrierStyle());
				break;
			case 2: // ignore
				// nothing
				break;
			}
		}
		if (getBarrierHeight(segment, side) == 0)
		{
			String[] options1 = { "Set height to " + SegmentSide.DEFAULT_BARRIER_WALL_HEIGHT, "Ignore" };
			switch (JOptionPane.showOptionDialog(null, "Found " + side.getName() + getBarrierStyleText(segment, side) + " with" +
					getBarrierHeightText(segment, side) + getBarrierWidthText(segment, side) + getBarrierSurfaceText(segment, side),
					"Invalid Barrier Height", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options1, options1[1]))
			{
			case 0: // set height
				side.setBarrierHeight(SegmentSide.DEFAULT_BARRIER_WALL_HEIGHT);
				break;
			case 1: // ignore
				// nothing
				break;
			}
		}
	}

	private void checkBarrierFence(Segment segment, SegmentSide side)
	{
		// fix up bad value (width should be 0)
		if (getBarrierWidth(segment, side) != 0)
		{
			String[] options = { "Set width to 0.0", "Set style to wall", "Ignore" };
			switch (JOptionPane.showOptionDialog(null, "Found " + side.getName() + getBarrierStyleText(segment, side) + " with" +
					getBarrierWidthText(segment, side) + getBarrierHeightText(segment, side) + getBarrierSurfaceText(segment, side),
					"Invalid Barrier Width", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[2]))
			{
			case 0: // set width to 0
				side.setBarrierWidth(0);
				break;
			case 1: // set style to wall
				side.setBarrierStyle("wall");
				getBarrierStyleComboBox().setSelectedItem(side.getBarrierStyle());
				break;
			case 2: // ignore
				// nothing
				break;
			}
		}
		// fix up bad value (width should not be 0)
		if (getBarrierHeight(segment, side) == 0)
		{
			// (plan isn't a barrier style: only Speed Dreams has no barrier)
			boolean noBarrier = parent.editorFrame.getGameType().hasNoBarrier();
			String[] options = noBarrier ?
				new String[] { "Set height to " + SegmentSide.DEFAULT_BARRIER_FENCE_HEIGHT, "Set style to no barrier", "Ignore" } :
				new String[] { "Set height to " + SegmentSide.DEFAULT_BARRIER_FENCE_HEIGHT, "Ignore" };
			int choice = JOptionPane.showOptionDialog(null, "Found " + side.getName() + getBarrierStyleText(segment, side) + " with" +
					getBarrierWidthText(segment, side) + getBarrierHeightText(segment, side) + getBarrierSurfaceText(segment, side),
					"Invalid Barrier Height", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[options.length - 1]);
			if (choice == 0)
			{
				side.setBarrierHeight(SegmentSide.DEFAULT_BARRIER_FENCE_HEIGHT);
			}
			else if (noBarrier && choice == 1)
			{
				side.setBarrierStyle("no barrier");
				side.setBarrierHeight(0.0);
				side.setBarrierWidth(0.0);
				getBarrierStyleComboBox().setSelectedItem(side.getBarrierStyle());
			}
		}
	}

	private void checkBarrierNoBarrier(Segment segment, SegmentSide side)
	{
		// fix up bad values (height should be 0)
		if (getBarrierHeight(segment, side) != 0)
		{
			String[] options = { "Set height to 0.0", "Ignore" };
			switch (JOptionPane.showOptionDialog(null, "Found " + side.getName() + getBarrierStyleText(segment, side) + " with" +
					getBarrierHeightText(segment, side) + getBarrierWidthText(segment, side) + getBarrierSurfaceText(segment, side),
					"Invalid Barrier Height", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]))
			{
			case 0: // set height to 0
				side.setBarrierHeight(0);
				break;
			case 1: // ignore
				// nothing
				break;
			}
		}
		// fix up bad values (width should be 0)
		if (getBarrierWidth(segment, side) != 0)
		{
			String[] options = { "Set width to 0.0", "Ignore" };
			switch (JOptionPane.showOptionDialog(null, "Found " + side.getName() + getBarrierStyleText(segment, side) + " with" +
					getBarrierWidthText(segment, side) + getBarrierHeightText(segment, side) + getBarrierSurfaceText(segment, side),
					"Invalid Barrier Width", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]))
			{
			case 0: // set width to 0
				side.setBarrierWidth(0);
				break;
			case 1: // ignore
				// nothing
				break;
			}
		}
	}

	private double getBarrierHeight(Segment segment, SegmentSide side)
	{
		if (!Double.isNaN(side.getBarrierHeight()))
		{
			return side.getBarrierHeight();
		}
		
		return side.isRight() ? segment.getValidRightBarrierHeight(parent.editorFrame) : segment.getValidLeftBarrierHeight(parent.editorFrame);
	}

	private String getBarrierHeightText(Segment segment, SegmentSide side)
	{
		if (!Double.isNaN(side.getBarrierHeight()))
		{
			return " height " + side.getBarrierHeight();
		}
		
		return " inherited height " + getBarrierHeight(segment, side);
	}

	private double getBarrierWidth(Segment segment, SegmentSide side)
	{
		if (!Double.isNaN(side.getBarrierWidth()))
		{
			return side.getBarrierWidth();
		}
		
		return side.isRight() ? segment.getValidRightBarrierWidth(parent.editorFrame) : segment.getValidLeftBarrierWidth(parent.editorFrame);
	}

	private String getBarrierWidthText(Segment segment, SegmentSide side)
	{
		if (!Double.isNaN(side.getBarrierWidth()))
		{
			return " width " + side.getBarrierWidth();
		}
		
		return " inherited width " + getBarrierWidth(segment, side);
	}

	private String getBarrierSurface(Segment segment, SegmentSide side)
	{
		if (side.getBarrierSurface() != null && !side.getBarrierSurface().isEmpty())
		{
			return side.getBarrierSurface();
		}
		
		return side.isRight() ? segment.getValidRightBarrierSurface(parent.editorFrame) : segment.getValidLeftBarrierSurface(parent.editorFrame);
	}

	private String getBarrierSurfaceText(Segment segment, SegmentSide side)
	{
		if (side.getBarrierSurface() != null && !side.getBarrierSurface().isEmpty())
		{
			return " surface \"" + side.getBarrierSurface() + "\"";
		}
		
		return " inherited surface \"" + getBarrierSurface(segment, side) + "\"";
	}

	private String getBarrierStyle(Segment segment, SegmentSide side)
	{
		if (side.getBarrierStyle() != null && !side.getBarrierStyle().isEmpty())
		{
			return side.getBarrierStyle();
		}

		return side.isRight() ? segment.getValidRightBarrierStyle(parent.editorFrame) : segment.getValidLeftBarrierStyle(parent.editorFrame);
	}

	private String getBarrierStyleText(Segment segment, SegmentSide side)
	{
		if (side.getBarrierStyle() != null && !side.getBarrierStyle().isEmpty())
		{
			return " barrier style \"" + side.getBarrierStyle() + "\"";
		}

		return " inherited barrier style \"" + getBarrierStyle(segment, side) + "\"";
	}

	private double getBorderHeight(Segment segment, SegmentSide side)
	{
		if (!Double.isNaN(side.getBorderHeight()))
		{
			return side.getBorderHeight();
		}
		// CSR: its start and end heights, in its height's place: one that isn't 0
		for (double height : new double[] { side.getBorderStartHeight(), side.getBorderEndHeight() })
		{
			if (!Double.isNaN(height) && height != 0)
				return height;
		}
		
		return side.isRight() ? segment.getValidRightBorderHeight(parent.editorFrame) : segment.getValidLeftBorderHeight(parent.editorFrame);
	}

	private String getBorderHeightText(Segment segment, SegmentSide side)
	{
		if (!Double.isNaN(side.getBorderHeight()))
		{
			return " height " + side.getBorderHeight();
		}
		if (!Double.isNaN(side.getBorderStartHeight()) || !Double.isNaN(side.getBorderEndHeight()))
		{
			return " start height " + side.getBorderStartHeight() + " end height " + side.getBorderEndHeight();
		}
		
		return " inherited height " + getBorderHeight(segment, side);
	}

	private double getBorderWidth(Segment segment, SegmentSide side)
	{
		if (!Double.isNaN(side.getBorderWidth()))
		{
			return side.getBorderWidth();
		}
		
		return side.isRight() ? segment.getValidRightBorderWidth(parent.editorFrame) : segment.getValidLeftBorderWidth(parent.editorFrame);
	}

	private String getBorderWidthText(Segment segment, SegmentSide side)
	{
		if (!Double.isNaN(side.getBorderWidth()))
		{
			return " width " + side.getBorderWidth();
		}
		
		return " inherited width " + getBorderWidth(segment, side);
	}

	private String getBorderSurface(Segment segment, SegmentSide side)
	{
		if (side.getBorderSurface() != null && !side.getBorderSurface().isEmpty())
		{
			return side.getBorderSurface();
		}
		
		return side.isRight() ? segment.getValidRightBorderSurface(parent.editorFrame) : segment.getValidLeftBorderSurface(parent.editorFrame);
	}

	private String getBorderSurfaceText(Segment segment, SegmentSide side)
	{
		if (side.getBorderSurface() != null && !side.getBorderSurface().isEmpty())
		{
			return " surface \"" + side.getBorderSurface() + "\"";
		}
		
		return " inherited surface \"" + getBorderSurface(segment, side) + "\"";
	}

	private String getBorderStyle(Segment segment, SegmentSide side)
	{
		if (side.getBorderStyle() != null && !side.getBorderStyle().isEmpty())
		{
			return side.getBorderStyle();
		}

		return side.isRight() ? segment.getValidRightBorderStyle(parent.editorFrame) : segment.getValidLeftBorderStyle(parent.editorFrame);
	}

	private String getBorderStyleText(Segment segment, SegmentSide side)
	{
		if (side.getBorderStyle() != null && !side.getBorderStyle().isEmpty())
		{
			return " border style \"" + side.getBorderStyle() + "\"";
		}

		return " inherited border style \"" + getBorderStyle(segment, side) + "\"";
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see gui.segment.SliderListener#valueChanged(gui.segment.SegmentSlider)
	 */
	public void sliderChanged(SegmentSlider slider)
	{
		Interpreter line = new Interpreter();
		String command = "";

		try
		{
			line.set("side", side);

			String method = slider.getMethod();
			// (setting a start or end width clears the width, and a start or end height the height)
			double widthBefore = side.getBorderWidth();
			double heightBefore = side.getBorderHeight();
			// the other end keeps the height shown: one height, or for a curb whose
			// width changes the height there (GameSides.borderHeights), to a
			// micrometer as XmlWriter saves it
			double[] heightsBefore = shownHeights;

			if (Double.isNaN(slider.getValue()))
				command = "side.set" + method + "(Double.NaN)";
			else
				command = "side.set" + method + "(" + slider.getValue() + ")";

			line.eval(command);
			side = (SegmentSide) line.get("side");
			// a width or tangent changes the tangents a side's not set ones show
			if (method.startsWith("Side"))
				showSideTangents();
			// a curb value changes what its not set ones show
			if (method.startsWith("Curb"))
				showCurb();

			// a start or end width takes the place of the width, which was both; the same
			// at both ends is the width again (SegmentSide keeps one or the other)
			if (method.equals("BorderStartWidth") || method.equals("BorderEndWidth"))
			{
				if (!Double.isNaN(widthBefore))
				{
					if (method.equals("BorderStartWidth"))
						side.setBorderEndWidth(widthBefore);
					else
						side.setBorderStartWidth(widthBefore);
				}
				double start = side.getBorderStartWidth(), end = side.getBorderEndWidth();
				if (!Double.isNaN(start) && !Double.isNaN(end) && start == end)
					side.setBorderWidth(start);
				else
					side.setBorderWidth(Double.NaN);
				showBorderWidths();
			}
			// the same for heights
			if (method.equals("BorderStartHeight") || method.equals("BorderEndHeight"))
			{
				if (!Double.isNaN(heightBefore))
				{
					if (method.equals("BorderStartHeight"))
						side.setBorderEndHeight(heightsBefore != null ? Math.round(heightsBefore[1] * 1000000.0) / 1000000.0 : heightBefore);
					else
						side.setBorderStartHeight(heightsBefore != null ? Math.round(heightsBefore[0] * 1000000.0) / 1000000.0 : heightBefore);
				}
				// the same at both ends is the height, but not for a border whose
				// widths differ: CSR makes a curb with a "height" taper with its
				// width, and these say it is that high all along
				double start = side.getBorderStartHeight(), end = side.getBorderEndHeight();
				boolean widthsDiffer = false;
				if (segment != null)
				{
					utils.circuit.GameSides.State state = utils.circuit.GameSides.of(segment, side.isRight(), parent.editorFrame);
					widthsDiffer = state.borderStartWidth != state.borderEndWidth;
				}
				if (!Double.isNaN(start) && !Double.isNaN(end) && start == end && !widthsDiffer)
					side.setBorderHeight(start);
				else
					side.setBorderHeight(Double.NaN);
				showBorderWidths();
			}
		} catch (EvalError e)
		{
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
		parent.update();
	}

	public void checkBoxChanged(SegmentSlider slider)
	{
	}	
} //  @jve:decl-index=0:visual-constraint="42,-30"
