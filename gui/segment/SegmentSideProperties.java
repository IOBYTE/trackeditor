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
	// CSR, experimental: the side's column's tabs, one for the side itself, one for
	// each of its strips (SideStrip) and one to add a strip, in the order the slices
	// are across the side as seen from above: on the left side the side's own surface
	// is at the right, next to the border, on the right side at the left
	private javax.swing.JTabbedPane	sliceTabs				= null;
	// while the tabs are being filled in (choosing one then isn't the user's)
	private boolean					fillingTabs				= false;
	// the strip whose tab is shown, its index in the side's strips; -1 for the side
	private int						shownStrip				= -1;
	// the strip shown: its widths, surface, and buttons to remove it and move it
	private SegmentSlider			stripStartDistanceSlider	= null;
	private SegmentSlider			stripEndDistanceSlider		= null;
	private SegmentSlider			stripStartWidthSlider	= null;
	private SegmentSlider			stripEndWidthSlider		= null;
	private JLabel					stripSurfaceLabel		= null;
	private SurfaceComboBox			stripSurfaceComboBox	= null;
	private Vector<String>			stripSurfaceVector		= new Vector<String>();
	private javax.swing.JButton		stripRemoveButton		= null;
	private javax.swing.JButton		stripAddButton			= null;
	/** the title of the tab that adds a strip */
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
	// CSR, experimental: the border's strips (BorderStrip), shown one at a time in the
	// Border column's tabs: its distances (the first only), widths, heights and fence
	// height; its surface and style, its fence's surface, style and position; and the
	// buttons that move or remove it
	private javax.swing.JTabbedPane	borderSliceTabs		= null;
	private int					shownBorderStrip		= OWN;
	private boolean				fillingBorderTabs		= false;
	private SegmentSlider		bStripStartDistanceSlider	= null;
	private SegmentSlider		bStripEndDistanceSlider		= null;
	private SegmentSlider		bStripStartWidthSlider		= null;
	private SegmentSlider		bStripEndWidthSlider		= null;
	private SegmentSlider		bStripStartHeightSlider		= null;
	private SegmentSlider		bStripEndHeightSlider		= null;
	private SegmentSlider		bStripFenceHeightSlider		= null;
	private JLabel				bStripSurfaceLabel			= null;
	private JLabel				bStripFenceLabel			= null;
	private SurfaceComboBox		bStripSurfaceComboBox		= null;
	private Vector<String>		bStripSurfaceVector			= new Vector<String>();
	private JComboBox<String>	bStripStyleComboBox			= null;
	private SurfaceComboBox		bStripFenceSurfaceComboBox	= null;
	private Vector<String>		bStripFenceSurfaceVector	= new Vector<String>();
	private JComboBox<String>	bStripFenceStyleComboBox	= null;
	private JComboBox<String>	bStripFencePositionComboBox	= null;
	private javax.swing.JButton	bStripRemoveButton			= null;
	private javax.swing.JButton	bStripAddButton				= null;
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
		addDefaultSurfaces(barrierSurfaceVector, barrierSurfaceItems);
		addDefaultSurfaces(bStripSurfaceVector, borderSurfaceItems);
		addDefaultSurfaces(bStripFenceSurfaceVector, barrierSurfaceItems);
		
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

		// a border strip's and its fence's, the same way
		bStripSurfaceVector.clear();
		addDefaultSurfaces(bStripSurfaceVector, borderSurfaceItems);
		bStripFenceSurfaceVector.clear();
		addDefaultSurfaces(bStripFenceSurfaceVector, barrierSurfaceItems);
		if (bStripSurfaceComboBox != null)
			panel.remove(bStripSurfaceComboBox);
		if (bStripFenceSurfaceComboBox != null)
			panel.remove(bStripFenceSurfaceComboBox);
		bStripSurfaceComboBox = null;
		bStripFenceSurfaceComboBox = null;
		panel.add(getBStripSurfaceComboBox(), null);
		panel.add(getBStripFenceSurfaceComboBox(), null);

		barrierSurfaceVector.clear();
		addDefaultSurfaces(barrierSurfaceVector, barrierSurfaceItems);
		panel.remove(barrierSurfaceComboBox);
		barrierSurfaceComboBox = null;
		panel.add(getBarrierSurfaceComboBox(), null);
		// the side's or a strip's, as its tab says (the side's new surface box shows), and the border's
		showSlice(shownStrip);
		showBorderSlice(shownBorderStrip);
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
			panel.setSize(823, 461);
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
			panel.add(getBorderSliceTabs(), null);
			panel.add(getBStripStartDistanceSlider(), null);
			panel.add(getBStripEndDistanceSlider(), null);
			panel.add(getBStripStartWidthSlider(), null);
			panel.add(getBStripEndWidthSlider(), null);
			panel.add(getBStripStartHeightSlider(), null);
			panel.add(getBStripEndHeightSlider(), null);
			panel.add(getBStripFenceHeightSlider(), null);
			bStripSurfaceLabel = new JLabel("Surface / style");
			bStripSurfaceLabel.setBounds(0, 325, 120, 23);
			bStripSurfaceLabel.setVisible(false);
			panel.add(bStripSurfaceLabel, null);
			bStripFenceLabel = new JLabel("Fence");
			bStripFenceLabel.setBounds(0, 375, 40, 23);
			bStripFenceLabel.setVisible(false);
			panel.add(bStripFenceLabel, null);
			panel.add(getBStripSurfaceComboBox(), null);
			panel.add(getBStripStyleComboBox(), null);
			panel.add(getBStripFenceSurfaceComboBox(), null);
			panel.add(getBStripFenceStyleComboBox(), null);
			panel.add(getBStripFencePositionComboBox(), null);
			panel.add(getBStripRemoveButton(), null);
			panel.add(getBStripAddButton(), null);
			panel.add(getSideStartHeightSlider(), null);
			panel.add(getSideEndHeightSlider(), null);
			edgeLabel = new JLabel("Edge");
			edgeLabel.setBounds(tangentX() + 38, 375, 55, 23);
			panel.add(edgeLabel, null);
			panel.add(getEdgeComboBox(), null);
			panel.add(getSliceTabs(), null);
			panel.add(getStripStartDistanceSlider(), null);
			panel.add(getStripEndDistanceSlider(), null);
			panel.add(getStripStartWidthSlider(), null);
			panel.add(getStripEndWidthSlider(), null);
			stripSurfaceLabel = new JLabel("Surface");
			stripSurfaceLabel.setBounds(391, 325, 55, 23);
			stripSurfaceLabel.setVisible(false);
			panel.add(stripSurfaceLabel, null);
			panel.add(getStripSurfaceComboBox(), null);
			panel.add(getStripRemoveButton(), null);
			panel.add(getStripAddButton(), null);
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
	 * CSR, experimental: the border's slice tabs, over the Border column (as the Side
	 * column's): the border's own (Border), each strip (BorderStrip), and + to add one,
	 * left to right as the border is seen from above
	 */
	private javax.swing.JTabbedPane getBorderSliceTabs()
	{
		if (borderSliceTabs == null)
		{
			borderSliceTabs = new javax.swing.JTabbedPane(javax.swing.JTabbedPane.TOP, javax.swing.JTabbedPane.SCROLL_TAB_LAYOUT)
			{
				@Override
				public java.awt.Dimension getPreferredSize()
				{
					int w = 6;
					for (int i = 0; i < getTabCount(); i++)
					{
						java.awt.Rectangle r = getUI().getTabBounds(this, i);
						if (r != null)
							w += r.width;
					}
					return new java.awt.Dimension(w, 25);
				}
			};
			borderSliceTabs.setBounds(618, 0, 200, 25);
			borderSliceTabs.setVisible(false);
			borderSliceTabs.addChangeListener(e -> {
				if (fillingBorderTabs || filling || side == null)
					return;
				int i = borderSliceTabs.getSelectedIndex();
				if (i < 0)
					return;
				showBorderSlice(borderSliceOrder()[i]);
			});
		}
		return borderSliceTabs;
	}

	/**
	 * @return what each border tab is, left to right: OWN or a strip's index. As
	 *         the border is seen from above: outwards from the track to the left on the
	 *         left side, to the right on the right side
	 */
	private int[] borderSliceOrder()
	{
		int n = side == null ? 0 : side.getBorderStrips().size();
		int[] order = new int[n + 1];
		for (int i = 0; i < n + 1; i++)
			order[side != null && side.isRight() ? i : n - i] = i == 0 ? OWN : i - 1;
		return order;
	}

	/** Fills in the border's tabs and shows the slice shown before, or the border's own when it hasn't that many strips */
	private void showBorderSlices()
	{
		if (panel == null || side == null)
			return;
		int n = side.getBorderStrips().size();
		if (shownBorderStrip >= n)
			shownBorderStrip = OWN;
		fillingBorderTabs = true;
		try
		{
			javax.swing.JTabbedPane tabs = getBorderSliceTabs();
			tabs.removeAll();
			int selected = 0;
			int[] order = borderSliceOrder();
			for (int i = 0; i < order.length; i++)
			{
				int slice = order[i];
				JPanel empty = new JPanel();
				empty.setPreferredSize(new java.awt.Dimension(0, 0));
				if (slice == OWN)
					tabs.addTab("Border", null, empty, "<html>The border's own slice: its style, height and surface; with strips, from the road's edge<br>"
						+ "to where the first strip starts (CSR, experimental)</html>");
				else
					tabs.addTab("Strip " + (slice + 1), null, empty, "<html>A strip of the border, laid out from the road's edge: the first starts at its distances,<br>"
						+ "each after it where the one before ends; the last reaches the border's outer edge (CSR, experimental)</html>");
				if (slice == shownBorderStrip)
					selected = i;
			}
			tabs.setSelectedIndex(selected);
			tabs.setSize(tabs.getPreferredSize().width, tabs.getHeight());
		}
		finally
		{
			fillingBorderTabs = false;
		}
		showBorderSlice(shownBorderStrip);
	}

	/**
	 * Shows the border's own sliders and boxes (OWN), or a strip's in their place: the
	 * ones its style uses, its values in them, and its buttons
	 */
	private void showBorderSlice(int slice)
	{
		if (panel == null || bStripStartWidthSlider == null)
			return;
		shownBorderStrip = slice;
		boolean variable = variableBorder();
		java.util.List<utils.circuit.BorderStrip> strips = side == null ? java.util.Collections.<utils.circuit.BorderStrip> emptyList() : side.getBorderStrips();
		boolean strip = variable && slice >= 0 && slice < strips.size();
		utils.circuit.BorderStrip s = strip ? strips.get(slice) : null;
		borderLabel.setVisible(!variable);
		getBorderSliceTabs().setVisible(variable);
		getBorderHeightSlider().setVisible(!variable);
		getBorderWidthSlider().setVisible(!variable);
		getBorderStartHeightSlider().setVisible(variable && !strip);
		getBorderEndHeightSlider().setVisible(variable && !strip);
		getBorderStartWidthSlider().setVisible(variable && !strip);
		getBorderEndWidthSlider().setVisible(variable && !strip);
		borderSurfaceLabel.setVisible(!strip);
		getBorderSurfaceComboBox().setVisible(!strip);
		borderStyleLabel.setVisible(!strip);
		getBorderStyleComboBox().setVisible(!strip);
		boolean fence = strip && s.isFence(), wall = strip && s.isWall();
		getBStripStartDistanceSlider().setVisible(strip && slice == 0);
		getBStripEndDistanceSlider().setVisible(strip && slice == 0);
		getBStripStartWidthSlider().setVisible(strip && !fence);
		getBStripEndWidthSlider().setVisible(strip && !fence);
		getBStripStartHeightSlider().setVisible(strip && s.hasHeight());
		getBStripEndHeightSlider().setVisible(strip && s.hasHeight());
		getBStripFenceHeightSlider().setVisible(fence || wall);
		bStripSurfaceLabel.setVisible(strip);
		bStripSurfaceLabel.setText(fence ? "Style" : "Surface / style");
		bStripFenceLabel.setVisible(fence || wall);
		// a wall's fence's surface, style and position only once it has a fence height
		boolean hasFence = fence || (wall && s.fenceHeight() > 0);
		bStripFenceLabel.setEnabled(hasFence);
		getBStripFenceSurfaceComboBox().setEnabled(hasFence);
		getBStripFenceStyleComboBox().setEnabled(hasFence);
		getBStripFencePositionComboBox().setEnabled(hasFence);
		getBStripSurfaceComboBox().setVisible(strip && !fence);
		getBStripStyleComboBox().setVisible(strip);
		getBStripFenceSurfaceComboBox().setVisible(fence || wall);
		getBStripFenceStyleComboBox().setVisible(fence || wall);
		getBStripFencePositionComboBox().setVisible(wall);
		getBStripAddButton().setVisible(variable);
		getBStripRemoveButton().setVisible(variable);
		getBStripRemoveButton().setEnabled(strip);
		if (strip)
		{
			boolean was = filling;
			filling = true;
			try
			{
				getBStripStartDistanceSlider().setValue(s.getStartDistance());
				getBStripEndDistanceSlider().setValue(s.getEndDistance());
				getBStripStartWidthSlider().setValue(s.getStartWidth());
				getBStripEndWidthSlider().setValue(s.getEndWidth());
				getBStripStartHeightSlider().setValue(s.getStartHeight());
				getBStripEndHeightSlider().setValue(s.getEndHeight());
				getBStripFenceHeightSlider().setValue(s.getFenceHeight());
				// what's used for a value not set, greyed out: an end is its start; a height or
				// a fence's height its style's default
				getBStripEndDistanceSlider().setInherited(s.getStartDistance(),
					"Not set: the strip ends as far out as it starts. Check the box to set it.");
				getBStripStartWidthSlider().setInherited(s.getEndWidth(), Double.isNaN(s.getEndWidth())
					? "Not set: the strip reaches the border's outer edge (only the last one can). Check the box to set it."
					: "Not set: the strip starts as wide as it ends. Check the box to set it.");
				getBStripEndWidthSlider().setInherited(s.getStartWidth(), Double.isNaN(s.getStartWidth())
					? "Not set: the strip reaches the border's outer edge (only the last one can). Check the box to set it."
					: "Not set: the strip ends as wide as it starts. Check the box to set it.");
				getBStripStartHeightSlider().setInherited(Double.isNaN(s.getEndHeight()) ? s.heightAt(0) : s.getEndHeight(),
					"Not set: " + (Double.isNaN(s.getEndHeight()) ? "the " + s.style() + "'s default height" : "as high as it ends") + ". Check the box to set it.");
				getBStripEndHeightSlider().setInherited(Double.isNaN(s.getStartHeight()) ? s.heightAt(1) : s.getStartHeight(),
					"Not set: " + (Double.isNaN(s.getStartHeight()) ? "the " + s.style() + "'s default height" : "as high as it starts") + ". Check the box to set it.");
				getBStripFenceHeightSlider().setInherited(s.fenceHeight(),
					s.isFence() ? "Not set: a fence's default height. Check the box to set it." : "Not set: the wall has no fence. Check the box to give it one.");
				getBStripStyleComboBox().setSelectedItem(s.style());
				// a surface, a fence's surface, style or position not set shows what's used
				String border = segment != null ? utils.circuit.GameSides.of(segment, side.isRight(), parent.editorFrame).borderSurface : side.getBorderSurface();
				String surface = s.surface(side.isRight(), border);
				addSurface(bStripSurfaceVector, surface);
				getBStripSurfaceComboBox().setModel(new DefaultComboBoxModel<String>(bStripSurfaceVector));
				getBStripSurfaceComboBox().setSelectedItem(surface);
				addSurface(bStripFenceSurfaceVector, s.fenceSurface());
				getBStripFenceSurfaceComboBox().setModel(new DefaultComboBoxModel<String>(bStripFenceSurfaceVector));
				getBStripFenceSurfaceComboBox().setSelectedItem(s.fenceSurface());
				getBStripFenceStyleComboBox().setSelectedItem(s.fenceStyle());
				getBStripFencePositionComboBox().setSelectedItem(s.fencePosition());
			}
			finally
			{
				filling = was;
			}
		}
		arrange();
	}

	/**
	 * @return the border's strips as the editor keeps them: ending with one without widths
	 *         that reaches its outer edge (in the Main Track's side surface when one is
	 *         added), and the first taking the distances (a first moved or removed hands
	 *         them on); empty stays empty
	 */
	private java.util.List<utils.circuit.BorderStrip> borderKept(java.util.List<utils.circuit.BorderStrip> strips)
	{
		if (strips.isEmpty())
			return strips;
		java.util.List<utils.circuit.BorderStrip> r = new java.util.ArrayList<utils.circuit.BorderStrip>(strips);
		utils.circuit.BorderStrip last = r.get(r.size() - 1);
		if (last.isFence() || !Double.isNaN(last.getStartWidth()))
			r.add(new utils.circuit.BorderStrip(null, Double.NaN, Double.NaN, utils.circuit.GameSides.mainSideSurface(parent.editorFrame, side.isRight())));
		return r;
	}

	/** puts the strip shown in place of what it was, and redraws */
	private void setShownBorderStrip(utils.circuit.BorderStrip strip)
	{
		if (shownBorderStrip < 0 || shownBorderStrip >= side.getBorderStrips().size())
			return;
		java.util.List<utils.circuit.BorderStrip> strips = new java.util.ArrayList<utils.circuit.BorderStrip>(side.getBorderStrips());
		if (strip.equals(strips.get(shownBorderStrip)))
			return;
		strips.set(shownBorderStrip, strip);
		int n = strips.size();
		side.setBorderStrips(borderKept(strips));
		if (side.getBorderStrips().size() != n)
			showBorderSlices();
		else
			showBorderSlice(shownBorderStrip);
		parent.sideChanged();
	}

	/**
	 * Adds a 0.5 m plan strip in the border's surface before the last one (the last
	 * fills out to the border's outer edge: one in the Main Track's side surface when
	 * there were none), and shows it. A first strip on a curb border starts where its
	 * curb ends (at most half the border's width).
	 */
	private void addBorderStrip()
	{
		java.util.List<utils.circuit.BorderStrip> strips = new java.util.ArrayList<utils.circuit.BorderStrip>(side.getBorderStrips());
		utils.circuit.BorderStrip plan = new utils.circuit.BorderStrip(null, utils.circuit.BorderStrip.DEFAULT_PLAN_WIDTH,
			utils.circuit.BorderStrip.DEFAULT_PLAN_WIDTH, null);
		int at = strips.isEmpty() ? 0 : strips.size() - 1;
		if (at == 0 && segment != null)
		{
			utils.circuit.GameSides.State state = utils.circuit.GameSides.of(segment, side.isRight(), parent.editorFrame);
			if ("curb".equals(state.borderStyle))
			{
				double d0 = Math.min(utils.circuit.BorderStrip.DEFAULT_CURB_WIDTH, state.borderStartWidth / 2);
				double d1 = Math.min(utils.circuit.BorderStrip.DEFAULT_CURB_WIDTH, state.borderEndWidth / 2);
				plan = plan.withDistances(Math.round(d0 * 1000) / 1000.0, Math.round(d1 * 1000) / 1000.0);
			}
			// (the first one already there hands its distances on to the new first)
			if (!strips.isEmpty() && strips.get(0).hasDistance())
			{
				plan = plan.withDistances(strips.get(0).getStartDistance(), strips.get(0).getEndDistance());
				strips.set(0, strips.get(0).withDistances(Double.NaN, Double.NaN));
			}
		}
		strips.add(at, plan);
		shownBorderStrip = at;
		side.setBorderStrips(borderKept(strips));
		showBorderSlices();
		parent.sideChanged();
	}

	/** the strips with the first strip's distances on whichever is first now (after a move or a removal) */
	private static java.util.List<utils.circuit.BorderStrip> firstTakesDistances(java.util.List<utils.circuit.BorderStrip> strips)
	{
		utils.circuit.BorderStrip withDistances = null;
		for (int i = 0; i < strips.size(); i++)
			if (strips.get(i).hasDistance())
			{
				withDistances = strips.get(i);
				strips.set(i, withDistances.withDistances(Double.NaN, Double.NaN));
			}
		if (withDistances != null && !strips.isEmpty())
			strips.set(0, strips.get(0).withDistances(withDistances.getStartDistance(), withDistances.getEndDistance()));
		return strips;
	}

	private SegmentSlider borderStripSlider(double min, double max, String section, String attr, String method, String tip)
	{
		SegmentSlider slider = new SegmentSlider(min, max, 0, 0.001, Double.NaN, section, attr, method, true, false);
		slider.setBounds(0, 25, 50, 290);
		slider.setToolTipText(tip);
		slider.addSliderListener(this);
		slider.setVisible(false);
		return slider;
	}

	private SegmentSlider getBStripStartDistanceSlider()
	{
		if (bStripStartDistanceSlider == null)
			bStripStartDistanceSlider = borderStripSlider(0, 50, "Distance", "Start", "BStripStartDistance",
				"<html>How far out from the road's edge the first strip starts at the segment's start:<br>the border's own slice (its curb) is that wide</html>");
		return bStripStartDistanceSlider;
	}

	private SegmentSlider getBStripEndDistanceSlider()
	{
		if (bStripEndDistanceSlider == null)
			bStripEndDistanceSlider = borderStripSlider(0, 50, "Distance", "End", "BStripEndDistance",
				"<html>How far out from the road's edge the first strip starts at the segment's end:<br>the border's own slice (its curb) is that wide</html>");
		return bStripEndDistanceSlider;
	}

	private SegmentSlider getBStripStartWidthSlider()
	{
		if (bStripStartWidthSlider == null)
			bStripStartWidthSlider = borderStripSlider(0, 50, "Width", "Start", "BStripStartWidth",
				"<html>How wide the strip is at the segment's start. The last strip has none:<br>it reaches the border's outer edge</html>");
		return bStripStartWidthSlider;
	}

	private SegmentSlider getBStripEndWidthSlider()
	{
		if (bStripEndWidthSlider == null)
			bStripEndWidthSlider = borderStripSlider(0, 50, "Width", "End", "BStripEndWidth",
				"<html>How wide the strip is at the segment's end. The last strip has none:<br>it reaches the border's outer edge</html>");
		return bStripEndWidthSlider;
	}

	private SegmentSlider getBStripStartHeightSlider()
	{
		if (bStripStartHeightSlider == null)
			bStripStartHeightSlider = borderStripSlider(0, 5, "Height", "Start", "BStripStartHeight",
				"<html>A curb's height at its outer edge, or a wall's, at the segment's start<br>(not set: 0.05 m for a curb, 1 m for a wall)</html>");
		return bStripStartHeightSlider;
	}

	private SegmentSlider getBStripEndHeightSlider()
	{
		if (bStripEndHeightSlider == null)
			bStripEndHeightSlider = borderStripSlider(0, 5, "Height", "End", "BStripEndHeight",
				"<html>A curb's height at its outer edge, or a wall's, at the segment's end<br>(not set: as at its start)</html>");
		return bStripEndHeightSlider;
	}

	private SegmentSlider getBStripFenceHeightSlider()
	{
		if (bStripFenceHeightSlider == null)
			bStripFenceHeightSlider = borderStripSlider(0, 20, "Fence", "", "BStripFenceHeight",
				"<html>A fence's height (not set: 4 m), or the height of the fence on a wall's top<br>(not set or 0: the wall has none)</html>");
		return bStripFenceHeightSlider;
	}

	private SurfaceComboBox getBStripSurfaceComboBox()
	{
		if (bStripSurfaceComboBox == null)
		{
			bStripSurfaceComboBox = new SurfaceComboBox(parent.editorFrame, bStripSurfaceVector);
			bStripSurfaceComboBox.setBounds(0, 350, 150, 23);
			bStripSurfaceComboBox.setVisible(false);
			bStripSurfaceComboBox.setToolTipText("The strip's surface (not set: a curb's, a wall's, or a plan's the border's)");
			bStripSurfaceComboBox.addActionListener(e -> {
				if (filling || side == null || shownBorderStrip < 0 || bStripSurfaceComboBox.getSelectedItem() == null)
					return;
				setShownBorderStrip(side.getBorderStrips().get(shownBorderStrip).withSurface(bStripSurfaceComboBox.getSelectedItem() + ""));
			});
		}
		return bStripSurfaceComboBox;
	}

	private JComboBox<String> getBStripStyleComboBox()
	{
		if (bStripStyleComboBox == null)
		{
			bStripStyleComboBox = new JComboBox<String>(utils.circuit.BorderStrip.STYLES);
			bStripStyleComboBox.setBounds(0, 350, 80, 23);
			bStripStyleComboBox.setVisible(false);
			bStripStyleComboBox.setToolTipText("<html>plan: flat; curb: rises to its height, then drops back; wall: a block the cars hit,<br>"
				+ "with a fence on its top if it has a fence height; fence: no width, standing where it is</html>");
			bStripStyleComboBox.addActionListener(e -> {
				if (filling || side == null || shownBorderStrip < 0 || bStripStyleComboBox.getSelectedItem() == null)
					return;
				utils.circuit.BorderStrip s = side.getBorderStrips().get(shownBorderStrip);
				String style = bStripStyleComboBox.getSelectedItem() + "";
				if (style.equals(s.style()))
					return;
				// (what the new style doesn't use left out)
				s = s.withStyle(utils.circuit.BorderStrip.PLAN.equals(style) ? null : style);
				if (!s.hasHeight())
					s = s.withHeights(Double.NaN, Double.NaN);
				if (s.isFence())
					s = s.withWidths(Double.NaN, Double.NaN).withSurface(null).withFence(s.getFenceStyle(), s.getFenceHeight(), s.getFenceSurface(), null);
				else if (!s.isWall())
					s = s.withFence(null, Double.NaN, null, null);
				setShownBorderStrip(s);
			});
		}
		return bStripStyleComboBox;
	}

	private SurfaceComboBox getBStripFenceSurfaceComboBox()
	{
		if (bStripFenceSurfaceComboBox == null)
		{
			bStripFenceSurfaceComboBox = new SurfaceComboBox(parent.editorFrame, bStripFenceSurfaceVector);
			bStripFenceSurfaceComboBox.setBounds(0, 375, 120, 23);
			bStripFenceSurfaceComboBox.setVisible(false);
			bStripFenceSurfaceComboBox.setToolTipText("The fence's surface (not set: barrier-grille)");
			bStripFenceSurfaceComboBox.addActionListener(e -> {
				if (filling || side == null || shownBorderStrip < 0 || bStripFenceSurfaceComboBox.getSelectedItem() == null)
					return;
				utils.circuit.BorderStrip s = side.getBorderStrips().get(shownBorderStrip);
				setShownBorderStrip(s.withFence(s.getFenceStyle(), s.getFenceHeight(), bStripFenceSurfaceComboBox.getSelectedItem() + "", s.getFencePosition()));
			});
		}
		return bStripFenceSurfaceComboBox;
	}

	private JComboBox<String> getBStripFenceStyleComboBox()
	{
		if (bStripFenceStyleComboBox == null)
		{
			String[] items = new String[utils.circuit.BorderStrip.FENCE_STYLES.length + 1];
			items[0] = "";
			System.arraycopy(utils.circuit.BorderStrip.FENCE_STYLES, 0, items, 1, utils.circuit.BorderStrip.FENCE_STYLES.length);
			bStripFenceStyleComboBox = new JComboBox<String>(items);
			bStripFenceStyleComboBox.setBounds(0, 375, 70, 23);
			bStripFenceStyleComboBox.setVisible(false);
			bStripFenceStyleComboBox.setToolTipText("The fence's style, drawn as a barrier of that style is (not set: fence)");
			bStripFenceStyleComboBox.addActionListener(e -> {
				if (filling || side == null || shownBorderStrip < 0)
					return;
				Object v = bStripFenceStyleComboBox.getSelectedItem();
				utils.circuit.BorderStrip s = side.getBorderStrips().get(shownBorderStrip);
				setShownBorderStrip(s.withFence(v == null || "".equals(v) ? null : v + "", s.getFenceHeight(), s.getFenceSurface(), s.getFencePosition()));
			});
		}
		return bStripFenceStyleComboBox;
	}

	private JComboBox<String> getBStripFencePositionComboBox()
	{
		if (bStripFencePositionComboBox == null)
		{
			String[] items = new String[utils.circuit.BorderStrip.FENCE_POSITIONS.length + 1];
			items[0] = "";
			System.arraycopy(utils.circuit.BorderStrip.FENCE_POSITIONS, 0, items, 1, utils.circuit.BorderStrip.FENCE_POSITIONS.length);
			bStripFencePositionComboBox = new JComboBox<String>(items);
			bStripFencePositionComboBox.setBounds(0, 375, 75, 23);
			bStripFencePositionComboBox.setVisible(false);
			bStripFencePositionComboBox.setToolTipText("Where the fence stands on the wall's top: front (the road's side), middle or rear (not set: middle)");
			bStripFencePositionComboBox.addActionListener(e -> {
				if (filling || side == null || shownBorderStrip < 0)
					return;
				Object v = bStripFencePositionComboBox.getSelectedItem();
				utils.circuit.BorderStrip s = side.getBorderStrips().get(shownBorderStrip);
				setShownBorderStrip(s.withFence(s.getFenceStyle(), s.getFenceHeight(), s.getFenceSurface(), v == null || "".equals(v) ? null : v + ""));
			});
		}
		return bStripFencePositionComboBox;
	}

	private javax.swing.JButton getBStripAddButton()
	{
		if (bStripAddButton == null)
		{
			bStripAddButton = new javax.swing.JButton("Add Strip");
			bStripAddButton.setBounds(0, 430, 110, 23);
			bStripAddButton.setVisible(false);
			bStripAddButton.setToolTipText("<html>Add a 0.5 m plan strip before the last one; the strips always end with one<br>"
				+ "without widths that reaches the border's outer edge (CSR, experimental)</html>");
			bStripAddButton.addActionListener(e -> {
				if (side != null)
					addBorderStrip();
			});
		}
		return bStripAddButton;
	}

	private javax.swing.JButton getBStripRemoveButton()
	{
		if (bStripRemoveButton == null)
		{
			bStripRemoveButton = new javax.swing.JButton("Delete Strip");
			bStripRemoveButton.setBounds(0, 430, 110, 23);
			bStripRemoveButton.setVisible(false);
			bStripRemoveButton.setToolTipText("<html>Delete the strip shown: the strips after it move in. The strips still end with one that reaches<br>"
				+ "the border's outer edge (the Main Track's side surface if this was it); the last one left goes with it</html>");
			bStripRemoveButton.addActionListener(e -> {
				if (side == null || shownBorderStrip < 0 || shownBorderStrip >= side.getBorderStrips().size())
					return;
				// asked first, as everywhere else in the editor: the segment editor has no undo
				if (JOptionPane.showConfirmDialog(this, "Delete border strip " + (shownBorderStrip + 1) + "?", "Delete Strip",
					JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION)
					return;
				java.util.List<utils.circuit.BorderStrip> strips = new java.util.ArrayList<utils.circuit.BorderStrip>(side.getBorderStrips());
				strips.remove(shownBorderStrip);
				shownBorderStrip = shownBorderStrip - 1;
				// all of them gone but a fill: that goes too
				boolean onlyFill = strips.size() == 1 && strips.get(0).isPlan() && !strips.get(0).hasDistance()
					&& Double.isNaN(strips.get(0).getStartWidth());
				side.setBorderStrips(onlyFill ? new java.util.ArrayList<utils.circuit.BorderStrip>() : borderKept(firstTakesDistances(strips)));
				if (onlyFill || side.getBorderStrips().isEmpty())
					shownBorderStrip = OWN;
				showBorderSlices();
				parent.sideChanged();
			});
		}
		return bStripRemoveButton;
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
	/**
	 * CSR, experimental: the tabs over the side's column, one for the side itself and
	 * one for each of its strips with surfaces of their own (SideStrip), and one to add
	 * a strip. Only the tabs show: what each is about shows under them in the column.
	 */
	private javax.swing.JTabbedPane getSliceTabs()
	{
		if (sliceTabs == null)
		{
			// in one row, as wide as its tabs
			sliceTabs = new javax.swing.JTabbedPane(javax.swing.JTabbedPane.TOP, javax.swing.JTabbedPane.SCROLL_TAB_LAYOUT)
			{
				@Override
				public java.awt.Dimension getPreferredSize()
				{
					int w = 6;
					for (int i = 0; i < getTabCount(); i++)
					{
						java.awt.Rectangle r = getUI().getTabBounds(this, i);
						if (r != null)
							w += r.width;
					}
					return new java.awt.Dimension(w, 25);
				}
			};
			sliceTabs.setBounds(311, 0, 200, 25);
			sliceTabs.setVisible(false);
			sliceTabs.addChangeListener(e -> {
				if (fillingTabs || filling || side == null)
					return;
				int i = sliceTabs.getSelectedIndex();
				if (i < 0)
					return;
				showSlice(sliceOrder()[i]);
			});
		}
		return sliceTabs;
	}

	/** in sliceOrder: the side's own tab */
	private static final int	OWN	= -1;

	/**
	 * @return what each tab is, left to right: OWN or a strip's index. As the
	 *         side is seen from above: outwards from the track to the left on the left
	 *         side, to the right on the right side
	 */
	private int[] sliceOrder()
	{
		int n = side == null ? 0 : side.getStrips().size();
		int[] order = new int[n + 1];
		for (int i = 0; i < n + 1; i++)
			order[side != null && side.isRight() ? i : n - i] = i == 0 ? OWN : i - 1;
		return order;
	}

	/**
	 * Fills in the tabs for the side's strips and shows the strip shown before, or the
	 * side when it hasn't that many
	 */
	private void showSlices()
	{
		if (panel == null || side == null)
			return;
		int n = side.getStrips().size();
		if (shownStrip >= n)
			shownStrip = OWN;
		fillingTabs = true;
		try
		{
			javax.swing.JTabbedPane tabs = getSliceTabs();
			tabs.removeAll();
			int selected = 0;
			int[] order = sliceOrder();
			for (int i = 0; i < order.length; i++)
			{
				int slice = order[i];
				JPanel empty = new JPanel();
				empty.setPreferredSize(new java.awt.Dimension(0, 0));
				if (slice == OWN)
					tabs.addTab("Side", null, empty, "<html>The side's own surface: from the border out to the first strip,<br>"
						+ "and any gaps the strips leave (CSR, experimental)</html>");
				else
					tabs.addTab("Strip " + (slice + 1), null, empty, "<html>A strip with a surface of its own, laid out from the border: it starts at its distances,<br>"
						+ "or without them where the strip before it ends; the last one without widths reaches the barrier (CSR, experimental)</html>");
				if (slice == shownStrip)
					selected = i;
			}
			tabs.setSelectedIndex(selected);
			tabs.setSize(tabs.getPreferredSize().width, tabs.getHeight());
		}
		finally
		{
			fillingTabs = false;
		}
		showSlice(shownStrip);
	}

	/**
	 * Shows the side's own sliders and surface (OWN), or a strip's widths, surface
	 * and buttons in their place
	 */
	private void showSlice(int slice)
	{
		shownStrip = slice;
		boolean variable = variableBorder();
		// (only with variable borders: a side's strips are CSR's version 4 only)
		boolean strip = variable && slice >= 0 && side != null && slice < side.getStrips().size();
		sideLabel.setVisible(!variable);
		getSliceTabs().setVisible(variable);
		getSideStartHeightSlider().setVisible(variable && !strip);
		getSideEndHeightSlider().setVisible(variable && !strip);
		getSideStartTangentSlider().setVisible(variable && !strip);
		getSideEndTangentSlider().setVisible(variable && !strip);
		edgeLabel.setVisible(variable && !strip);
		getEdgeComboBox().setVisible(variable && !strip);
		getSideStartWidthSlider().setVisible(!strip);
		getSideEndWidthSlider().setVisible(!strip);
		sideSurfaceLabel.setVisible(!strip);
		getSideSurfaceComboBox().setVisible(!strip);
		getStripStartDistanceSlider().setVisible(strip);
		getStripEndDistanceSlider().setVisible(strip);
		getStripStartWidthSlider().setVisible(strip);
		getStripEndWidthSlider().setVisible(strip);
		stripSurfaceLabel.setVisible(strip);
		getStripSurfaceComboBox().setVisible(strip);
		// add and delete at the bottom, as in the rest of the editor: delete for a strip only
		getStripAddButton().setVisible(variable);
		getStripRemoveButton().setVisible(variable);
		getStripRemoveButton().setEnabled(strip);
		if (strip)
		{
			utils.circuit.SideStrip s = side.getStrips().get(slice);
			boolean was = filling;
			filling = true;
			try
			{
				getStripStartDistanceSlider().setValue(s.getStartDistance());
				getStripEndDistanceSlider().setValue(s.getEndDistance());
				getStripStartWidthSlider().setValue(s.getStartWidth());
				getStripEndWidthSlider().setValue(s.getEndWidth());
				// the side's surfaces, and this strip's if it isn't one of them
				stripSurfaceVector.clear();
				stripSurfaceVector.addAll(sideSurfaceVector);
				addSurface(stripSurfaceVector, s.getSurface());
				getStripSurfaceComboBox().setModel(new DefaultComboBoxModel<String>(stripSurfaceVector));
				if (s.getSurface() != null)
					getStripSurfaceComboBox().setSelectedItem(s.getSurface());
				else
					getStripSurfaceComboBox().setSelectedIndex(-1);
			}
			finally
			{
				filling = was;
			}
		}
		arrange();
	}

	/**
	 * @return the strips ending with one that reaches the barrier, when the side's barrier
	 *         is locked (its outer edge is the barrier's): as they are when the last has no
	 *         widths, else with one without widths in the Main Track's side surface added
	 *         (as the fitters end them). Empty stays empty, and with the barrier not locked
	 *         they're as they are (the side's own surface may show past them)
	 */
	private java.util.List<utils.circuit.SideStrip> withFill(java.util.List<utils.circuit.SideStrip> strips)
	{
		if (strips.isEmpty() || !side.isBarrierLocked() || !strips.get(strips.size() - 1).hasWidth())
			return strips;
		java.util.List<utils.circuit.SideStrip> r = new java.util.ArrayList<utils.circuit.SideStrip>(strips);
		r.add(new utils.circuit.SideStrip(Double.NaN, Double.NaN, utils.circuit.GameSides.mainSideSurface(parent.editorFrame, side.isRight())));
		return r;
	}

	/**
	 * Adds a strip 1 m wide in the side's surface as it shows, after the last strip with
	 * widths (before the one that fills out to the barrier, which the strips then end
	 * with: one in the Main Track's side surface when they had none), and shows it
	 */
	private void addStrip()
	{
		java.util.List<utils.circuit.SideStrip> strips = new java.util.ArrayList<utils.circuit.SideStrip>(side.getStrips());
		// the side's surface as the game has it (one not set is the previous segment's)
		String surface = segment != null ? utils.circuit.GameSides.of(segment, side.isRight(), parent.editorFrame).sideSurface : side.getSideSurface();
		if (surface == null)
			surface = side.getSideSurface();
		if (surface == null && !sideSurfaceVector.isEmpty())
			surface = sideSurfaceVector.get(0);
		int at = strips.isEmpty() || strips.get(strips.size() - 1).hasWidth() ? strips.size() : strips.size() - 1;
		strips.add(at, new utils.circuit.SideStrip(1, 1, surface));
		shownStrip = at;
		side.setStrips(withFill(strips));
		showSlices();
		parent.sideChanged();
	}

	/** puts the strip shown in the side's strips in place of what it was, and redraws */
	private void setShownStrip(utils.circuit.SideStrip strip)
	{
		if (shownStrip < 0 || shownStrip >= side.getStrips().size())
			return;
		java.util.List<utils.circuit.SideStrip> strips = new java.util.ArrayList<utils.circuit.SideStrip>(side.getStrips());
		if (strip.equals(strips.get(shownStrip)))
			return;
		strips.set(shownStrip, strip);
		int n = strips.size();
		side.setStrips(withFill(strips));
		if (side.getStrips().size() != n)
			showSlices();
		parent.sideChanged();
	}

	private SegmentSlider getStripStartDistanceSlider()
	{
		if (stripStartDistanceSlider == null)
		{
			stripStartDistanceSlider = new SegmentSlider(0, 100, 0, 0.001, 0, "Distance", "Start", "StripStartDistance", true, false);
			stripStartDistanceSlider.setBounds(248, 25, 50, 290);
			stripStartDistanceSlider.setToolTipText("<html>How far out from the border the strip starts at the segment's start.<br>"
				+ "Without distances it starts where the strip before it ends (the first at the border).</html>");
			stripStartDistanceSlider.addSliderListener(this);
			stripStartDistanceSlider.setVisible(false);
		}
		return stripStartDistanceSlider;
	}

	private SegmentSlider getStripEndDistanceSlider()
	{
		if (stripEndDistanceSlider == null)
		{
			stripEndDistanceSlider = new SegmentSlider(0, 100, 0, 0.001, 0, "Distance", "End", "StripEndDistance", true, false);
			stripEndDistanceSlider.setBounds(303, 25, 50, 290);
			stripEndDistanceSlider.setToolTipText("<html>How far out from the border the strip starts at the segment's end.<br>"
				+ "Without distances it starts where the strip before it ends (the first at the border).</html>");
			stripEndDistanceSlider.addSliderListener(this);
			stripEndDistanceSlider.setVisible(false);
		}
		return stripEndDistanceSlider;
	}

	private SegmentSlider getStripStartWidthSlider()
	{
		if (stripStartWidthSlider == null)
		{
			stripStartWidthSlider = new SegmentSlider(0, 100, 0, 0.001, 1, "Width", "Start", "StripStartWidth", true, false);
			stripStartWidthSlider.setBounds(358, 25, 50, 290);
			stripStartWidthSlider.addSliderListener(this);
			stripStartWidthSlider.setVisible(false);
		}
		return stripStartWidthSlider;
	}

	private SegmentSlider getStripEndWidthSlider()
	{
		if (stripEndWidthSlider == null)
		{
			stripEndWidthSlider = new SegmentSlider(0, 100, 0, 0.001, 1, "Width", "End", "StripEndWidth", true, false);
			stripEndWidthSlider.setBounds(413, 25, 50, 290);
			stripEndWidthSlider.addSliderListener(this);
			stripEndWidthSlider.setVisible(false);
		}
		return stripEndWidthSlider;
	}

	private SurfaceComboBox getStripSurfaceComboBox()
	{
		if (stripSurfaceComboBox == null)
		{
			stripSurfaceComboBox = new SurfaceComboBox(parent.editorFrame, stripSurfaceVector);
			stripSurfaceComboBox.setBounds(311, 350, 200, 23);
			stripSurfaceComboBox.setVisible(false);
			stripSurfaceComboBox.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					if (filling || side == null || shownStrip < 0 || stripSurfaceComboBox.getSelectedItem() == null)
						return;
					utils.circuit.SideStrip s = side.getStrips().get(shownStrip);
					setShownStrip(s.withSurface(stripSurfaceComboBox.getSelectedItem() + ""));
				}
			});
		}
		return stripSurfaceComboBox;
	}

	private javax.swing.JButton getStripAddButton()
	{
		if (stripAddButton == null)
		{
			stripAddButton = new javax.swing.JButton("Add Strip");
			stripAddButton.setBounds(0, 430, 110, 23);
			stripAddButton.setVisible(false);
			stripAddButton.setToolTipText("<html>Add a 1 m strip after the last one that has widths; with the barrier locked,<br>"
				+ "the strips still end with one without widths that reaches the barrier (CSR, experimental)</html>");
			stripAddButton.addActionListener(e -> {
				if (side != null)
					addStrip();
			});
		}
		return stripAddButton;
	}

	private javax.swing.JButton getStripRemoveButton()
	{
		if (stripRemoveButton == null)
		{
			stripRemoveButton = new javax.swing.JButton("Delete Strip");
			stripRemoveButton.setBounds(361, 430, 110, 23);
			stripRemoveButton.setVisible(false);
			stripRemoveButton.setToolTipText("<html>Delete the strip shown: the strips after it without distances move in. With the barrier locked,<br>"
				+ "the strips still end with one without widths that reaches the barrier (the Main Track's side surface if this was it)</html>");
			stripRemoveButton.addActionListener(e -> {
				if (side == null || shownStrip < 0 || shownStrip >= side.getStrips().size())
					return;
				// asked first, as everywhere else in the editor: the segment editor has no undo
				if (JOptionPane.showConfirmDialog(this, "Delete side strip " + (shownStrip + 1) + "?", "Delete Strip",
					JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION)
					return;
				java.util.List<utils.circuit.SideStrip> strips = new java.util.ArrayList<utils.circuit.SideStrip>(side.getStrips());
				strips.remove(shownStrip);
				// the tab next to it, towards the side's own surface
				shownStrip = shownStrip - 1;
				// all of them gone but the fill the segment editor added (no distances or widths, in the
				// Main Track's side surface): that goes too
				boolean onlyFill = strips.size() == 1 && !strips.get(0).hasWidth() && !strips.get(0).hasDistance()
					&& java.util.Objects.equals(strips.get(0).getSurface(), utils.circuit.GameSides.mainSideSurface(parent.editorFrame, side.isRight()));
				side.setStrips(onlyFill ? new java.util.ArrayList<utils.circuit.SideStrip>() : withFill(strips));
				if (onlyFill)
					shownStrip = OWN;
				showSlices();
				parent.sideChanged();
			});
		}
		return stripRemoveButton;
	}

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
		// (and with variable borders, the side's or a strip's, as its tab says)
		showSlices();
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
		showBorderSlices();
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
		// the columns' controls back in the panel to lay them out
		unhost(sideHosted());
		unhost(borderHosted());
		boolean right = side.isRight();
		java.util.List<java.awt.Component> barrierSliders = shown(getBarrierHeightSlider(), getBarrierWidthSlider());
		java.util.List<java.awt.Component> sideSliders = right
			? shown(getSideStartHeightSlider(), getSideEndHeightSlider(), getSideStartWidthSlider(), getSideEndWidthSlider(),
				getSideStartTangentSlider(), getSideEndTangentSlider(), getStripStartDistanceSlider(), getStripEndDistanceSlider(),
				getStripStartWidthSlider(), getStripEndWidthSlider())
			: shown(getSideStartTangentSlider(), getSideEndTangentSlider(), getSideStartHeightSlider(), getSideEndHeightSlider(),
				getSideStartWidthSlider(), getSideEndWidthSlider(), getStripStartWidthSlider(), getStripEndWidthSlider(),
				getStripStartDistanceSlider(), getStripEndDistanceSlider());
		java.util.List<java.awt.Component> borderSliders = shown(getBorderStartHeightSlider(), getBorderEndHeightSlider(),
			getBorderStartWidthSlider(), getBorderEndWidthSlider(), getBorderHeightSlider(), getBorderWidthSlider());
		// or a border strip's (CSR, experimental), out from the track as the side's are
		borderSliders.addAll(right
			? shown(getBStripStartDistanceSlider(), getBStripEndDistanceSlider(), getBStripStartWidthSlider(), getBStripEndWidthSlider(),
				getBStripStartHeightSlider(), getBStripEndHeightSlider(), getBStripFenceHeightSlider())
			: shown(getBStripFenceHeightSlider(), getBStripStartHeightSlider(), getBStripEndHeightSlider(), getBStripStartWidthSlider(),
				getBStripEndWidthSlider(), getBStripStartDistanceSlider(), getBStripEndDistanceSlider()));
		java.util.List<java.util.List<java.awt.Component>> columns = new java.util.ArrayList<java.util.List<java.awt.Component>>();
		columns.add(barrierSliders);
		columns.add(sideSliders);
		columns.add(borderSliders);
		java.awt.Component[][] titles = { { barrierLabel, getBarrierLockCheckBox() }, { sideLabel, getSliceTabs() }, { borderLabel, getBorderSliceTabs() } };
		java.awt.Component[][] below = { { barrierSurfaceLabel, getBarrierSurfaceComboBox(), barrierStyleLabel, getBarrierStyleComboBox() },
			{ sideSurfaceLabel, getSideSurfaceComboBox(), stripSurfaceLabel, getStripSurfaceComboBox() },
			{ borderSurfaceLabel, getBorderSurfaceComboBox(), borderStyleLabel, getBorderStyleComboBox(), bStripSurfaceLabel } };
		// each column's width: its sliders, title or widest box
		int[] width = new int[3];
		int total = 0;
		for (int c = 0; c < 3; c++)
		{
			width[c] = Math.max(columns.get(c).size() * PITCH - (PITCH - SLIDER), titleWidth(titles[c]));
			// (a column with tabs as wide whichever tab is shown: as its widest, seven sliders: a wall strip with a fence)
			if (c > 0 && (c == 1 ? getSliceTabs() : getBorderSliceTabs()).isVisible())
				width[c] = Math.max(width[c], TABBED_WIDTH);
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
		int x = gap, sideCentre = 0, borderCentre = 0;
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
			int belowCentre = centre;
			if (c == 2)
				borderCentre = centre;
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
		// add and delete at the bottom
		row(sideCentre, getStripAddButton(), getStripRemoveButton());
		// a border strip's boxes under its sliders, side by side: its surface and style, its fence's surface, style and
		// position
		row(borderCentre, getBStripSurfaceComboBox(), getBStripStyleComboBox());
		if (bStripFenceLabel != null)
			bStripFenceLabel.setSize(bStripFenceLabel.getPreferredSize().width, bStripFenceLabel.getHeight());
		row(borderCentre, bStripFenceLabel, getBStripFenceSurfaceComboBox(), getBStripFenceStyleComboBox(), getBStripFencePositionComboBox());
		row(borderCentre, getBStripAddButton(), getBStripRemoveButton());
		// with the tabs (CSR, experimental), each column's controls in the tab pane's panel, its add and delete buttons under
		// it, as the rest of the editor has them
		host(getSliceTabs(), sideContent(), sideHosted(), getStripAddButton(), getStripRemoveButton());
		host(getBorderSliceTabs(), borderContent(), borderHosted(), getBStripAddButton(), getBStripRemoveButton());
		panel.repaint();
	}

	/** the Side and Border tab panes' panels: the shown tab's controls, moved to whichever tab is shown */
	private JPanel									sideContent, borderContent;
	/** the controls in those panels, and where each is in the panel without them (its y), px */
	private final java.util.Map<java.awt.Component, Integer>	hostedY		= new java.util.IdentityHashMap<java.awt.Component, Integer>();
	/** the top of a column's sliders and the bottom of its lowest controls, in the panel without tab panes, px */
	private static final int						HOSTED_TOP	= 25, HOSTED_BOTTOM = 423;
	/** the widest a column with tabs gets, whichever tab: seven sliders (a wall strip with a fence), px */
	private static final int						TABBED_WIDTH	= 7 * PITCH - (PITCH - SLIDER);

	private JPanel sideContent()
	{
		if (sideContent == null)
			sideContent = contentPanel();
		return sideContent;
	}

	private JPanel borderContent()
	{
		if (borderContent == null)
			borderContent = contentPanel();
		return borderContent;
	}

	private static JPanel contentPanel()
	{
		JPanel content = new JPanel();
		content.setLayout(null);
		return content;
	}

	/** @return the Side column's controls that go in its tab pane: all but its title and its add and delete buttons */
	private java.awt.Component[] sideHosted()
	{
		return new java.awt.Component[] { getSideStartHeightSlider(), getSideEndHeightSlider(), getSideStartWidthSlider(), getSideEndWidthSlider(),
			getSideStartTangentSlider(), getSideEndTangentSlider(), getStripStartDistanceSlider(), getStripEndDistanceSlider(),
			getStripStartWidthSlider(), getStripEndWidthSlider(), sideSurfaceLabel, getSideSurfaceComboBox(), stripSurfaceLabel,
			getStripSurfaceComboBox(), edgeLabel, getEdgeComboBox() };
	}

	/** @return the Border column's controls that go in its tab pane */
	private java.awt.Component[] borderHosted()
	{
		return new java.awt.Component[] { getBorderStartHeightSlider(), getBorderEndHeightSlider(), getBorderStartWidthSlider(),
			getBorderEndWidthSlider(), getBorderHeightSlider(), getBorderWidthSlider(), getBStripStartDistanceSlider(),
			getBStripEndDistanceSlider(), getBStripStartWidthSlider(), getBStripEndWidthSlider(), getBStripStartHeightSlider(),
			getBStripEndHeightSlider(), getBStripFenceHeightSlider(), borderSurfaceLabel, getBorderSurfaceComboBox(), borderStyleLabel,
			getBorderStyleComboBox(), bStripSurfaceLabel, bStripFenceLabel, getBStripSurfaceComboBox(), getBStripStyleComboBox(),
			getBStripFenceSurfaceComboBox(), getBStripFenceStyleComboBox(), getBStripFencePositionComboBox() };
	}

	/**
	 * Puts a column's controls back in the panel, where arrange lays them out: across where it put them, down where they
	 * were made (in the tab pane's panel they're placed from its corner)
	 */
	private void unhost(java.awt.Component[] controls)
	{
		for (java.awt.Component c : controls)
		{
			Integer y = hostedY.remove(c);
			if (y == null)
				continue;
			java.awt.Point at = c.getLocation();
			if (c.getParent() != null)
				at = javax.swing.SwingUtilities.convertPoint(c.getParent(), at, panel);
			panel.add(c);
			c.setLocation(at.x, y);
		}
	}

	/**
	 * With its tab pane shown (CSR, experimental): the column's tab pane round its controls, which go in the pane's panel
	 * (in the tab shown), where arrange put them; its add and delete buttons under the pane. Else they stay in the panel.
	 */
	private void host(javax.swing.JTabbedPane tabs, JPanel content, java.awt.Component[] controls, java.awt.Component add,
		java.awt.Component delete)
	{
		if (!tabs.isVisible() || tabs.getTabCount() == 0)
		{
			unhost(controls);
			return;
		}
		// across: the controls shown, and the tabs
		int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
		for (java.awt.Component c : controls)
		{
			if (c == null || !c.isVisible())
				continue;
			// (where arrange put it in the panel)
			java.awt.Point at = c.getParent() != null && c.getParent() != panel
				? javax.swing.SwingUtilities.convertPoint(c.getParent(), c.getLocation(), panel) : c.getLocation();
			minX = Math.min(minX, at.x);
			maxX = Math.max(maxX, at.x + c.getWidth());
		}
		if (minX > maxX)
		{
			unhost(controls);
			return;
		}
		int pad = 8, strip = tabs.getPreferredSize().width;
		// as wide whichever tab is shown (TABBED_WIDTH), round the column's centre
		int w = Math.max(Math.max(maxX - minX, TABBED_WIDTH) + 2 * pad, strip), x = (minX + maxX) / 2 - w / 2;
		// the pane's panel in the tab shown, to measure the pane's insets
		putContent(tabs, content);
		tabs.setBounds(x, 0, w, 500);
		tabs.validate();
		java.awt.Rectangle area = content.getBounds();
		int bottomInset = 500 - (area.y + area.height);
		int down = Math.max(0, area.y + 3 - HOSTED_TOP);
		int h = HOSTED_BOTTOM + down + 3 + bottomInset;
		tabs.setSize(w, h);
		// the controls in the pane's panel, from its corner
		for (java.awt.Component c : controls)
		{
			if (c == null)
				continue;
			int y = hostedY.containsKey(c) ? hostedY.get(c) : c.getY();
			java.awt.Point at = c.getParent() != null && c.getParent() != panel
				? javax.swing.SwingUtilities.convertPoint(c.getParent(), c.getLocation(), panel) : c.getLocation();
			hostedY.put(c, y);
			if (c.getParent() != content)
				content.add(c);
			c.setLocation(at.x - x - area.x, y + down - area.y);
		}
		tabs.validate();
		content.repaint();
		// the add and delete buttons under the pane
		for (java.awt.Component b : new java.awt.Component[] { add, delete })
			b.setLocation(b.getX(), h + 4);
		if (panel.getHeight() < h + 4 + add.getHeight() + 4)
			panel.setSize(panel.getWidth(), h + 4 + add.getHeight() + 4);
	}

	/** puts the pane's panel in the tab shown, an empty panel in each of the others */
	private static void putContent(javax.swing.JTabbedPane tabs, JPanel content)
	{
		int selected = tabs.getSelectedIndex();
		// (out of the tab it was in first: a pane takes a component in a tab out of the tab it's in, tab and all)
		for (int i = 0; i < tabs.getTabCount(); i++)
			if (i != selected && tabs.getComponentAt(i) == content)
				tabs.setComponentAt(i, new JPanel());
		if (selected >= 0 && tabs.getComponentAt(selected) != content)
			tabs.setComponentAt(selected, content);
	}

	/** puts the components that are shown side by side, 5 px apart, centred on centre */
	private static void row(int centre, java.awt.Component... components)
	{
		java.util.List<java.awt.Component> list = shown(components);
		int w = -5;
		for (java.awt.Component c : list)
			w += c.getWidth() + 5;
		int x = centre - w / 2;
		for (java.awt.Component c : list)
		{
			c.setLocation(x, c.getY());
			x += c.getWidth() + 5;
		}
	}

	/** @return the components that are shown, in order */
	private static java.util.List<java.awt.Component> shown(java.awt.Component... components)
	{
		java.util.List<java.awt.Component> list = new java.util.ArrayList<java.awt.Component>();
		for (java.awt.Component c : components)
			if (c != null && c.isVisible())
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
		// a border strip's (CSR, experimental): in place of the strip shown, both sliders of a pair as they show
		if (slider == bStripStartDistanceSlider || slider == bStripEndDistanceSlider || slider == bStripStartWidthSlider
			|| slider == bStripEndWidthSlider || slider == bStripStartHeightSlider || slider == bStripEndHeightSlider || slider == bStripFenceHeightSlider)
		{
			if (filling || side == null || shownBorderStrip < 0 || shownBorderStrip >= side.getBorderStrips().size())
				return;
			utils.circuit.BorderStrip s = side.getBorderStrips().get(shownBorderStrip);
			if (slider == bStripStartDistanceSlider || slider == bStripEndDistanceSlider)
				s = s.withDistances(bStripStartDistanceSlider.getValue(), bStripEndDistanceSlider.getValue());
			else if (slider == bStripStartWidthSlider || slider == bStripEndWidthSlider)
				s = s.withWidths(bStripStartWidthSlider.getValue(), bStripEndWidthSlider.getValue());
			else if (slider == bStripStartHeightSlider || slider == bStripEndHeightSlider)
				s = s.withHeights(bStripStartHeightSlider.getValue(), bStripEndHeightSlider.getValue());
			else
				s = s.withFence(s.getFenceStyle(), bStripFenceHeightSlider.getValue(), s.getFenceSurface(), s.getFencePosition());
			setShownBorderStrip(s);
			return;
		}
		// a strip's distances and widths (CSR, experimental): in place of the strip shown
		if (slider == stripStartWidthSlider || slider == stripEndWidthSlider || slider == stripStartDistanceSlider || slider == stripEndDistanceSlider)
		{
			if (filling || side == null || shownStrip < 0 || shownStrip >= side.getStrips().size())
				return;
			utils.circuit.SideStrip s = side.getStrips().get(shownStrip);
			// both sliders as they show: one left blank is the other all along, both blank none
			// (a strip without distances starts where the one before it ends; the last without widths reaches the barrier)
			if (slider == stripStartWidthSlider || slider == stripEndWidthSlider)
				setShownStrip(s.withWidths(stripStartWidthSlider.getValue(), stripEndWidthSlider.getValue()));
			else
				setShownStrip(s.withDistances(stripStartDistanceSlider.getValue(), stripEndDistanceSlider.getValue()));
			return;
		}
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
