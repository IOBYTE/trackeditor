/*
 *   SegmentEditorDlg.java
 *   Created on 28 ??? 2005
 *
 *    The SegmentEditorDlg.java is part of TrackEditor-0.3.1.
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
package gui.segment;

import gui.EditorFrame;
import gui.view.CircuitView;

import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Frame;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.util.Collections;
import java.util.Vector;

import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import utils.SurfaceComboBox;
import utils.circuit.Curve;
import utils.circuit.MainTrack;
import utils.circuit.Segment;
import utils.SegmentVector;
import utils.undo.Undo;
import utils.undo.UndoInterface;
import utils.undo.UndoSegmentChange;
import bsh.EvalError;
import bsh.Interpreter;

/**
 * @author babis
 *
 * TODO To change the template for this generated type comment go to Window -
 * Preferences - Java - Code Style - Code Templates
 */
public final class SegmentEditorDlg extends JDialog implements SliderListener
{
	private static final long serialVersionUID = 1L;

	private Segment					shape;
	CircuitView						view;
	EditorFrame						editorFrame;
	public boolean					dirty						= false;
	// the segment's state before the first edit; added to the undo list on that edit
	private UndoInterface			pendingUndo					= null;
	// the undo step for the shown segment, also once it has been added
	private UndoInterface			currentUndo					= null;
	// the rename being typed: the references it found when typing started
	private UndoSegmentChange.Rename	rename						= null;
	// true while setShape fills in the fields
	private boolean					filling						= false;
	// the shown segment's undo step and those keeping the locked barriers where
	// they are on other segments (BarrierLock): one step, and whether it has been added
	private utils.undo.UndoGroup	undoGroup					= null;
	private boolean					undoGroupAdded				= false;
	// where the locked barriers are, as of the last edit (BarrierLock)
	private utils.circuit.BarrierLock.Held	barriersHeld		= null;

	private JPanel					jContentPane				= null;	//  @jve:decl-index=0:visual-constraint="377,10"

	private JTabbedPane				jTabbedPane					= null;
	private JPanel					centerPanel					= null;	//  @jve:decl-index=0:visual-constraint="394,34"
	private SegmentSlider			radiusStartSlider			= null;
	private SegmentSlider			radiusEndSlider				= null;
	private SegmentSlider			arcSlider					= null;
	private SegmentSlider			lengthSlider				= null;
	private JLabel					nameLabel					= null;
	private JTextField				nameTextField				= null;
	private JLabel					surfaceLabel				= null;
	private SurfaceComboBox			surfaceComboBox				= null;

	private SegmentSlider			gradeSlider					= null;
	private SegmentSlider			startTangentSlider			= null;
	private SegmentSlider			startTangentLeftSlider		= null;
	private SegmentSlider			startTangentRightSlider		= null;
	private SegmentSlider			endTangentSlider			= null;
	private SegmentSlider			endTangentLeftSlider		= null;
	private SegmentSlider			endTangentRightSlider		= null;
	private SegmentSlider			bankingStartSlider			= null;
	private SegmentSlider			bankingEndSlider			= null;
	private SegmentSlider			heightStartSlider			= null;
	private SegmentSlider			heightStartLeftSlider		= null;
	private SegmentSlider			heightStartRightSlider		= null;
	private SegmentSlider			heightEndSlider				= null;
	private SegmentSlider			heightEndLeftSlider			= null;
	private SegmentSlider			heightEndRightSlider		= null;
	private SegmentSlider			profilStepsSlider			= null;
	private SegmentSlider			profilStepsLengthSlider		= null;
	// CSR, experimental: the track's half widths from its center line, at the start and
	// end (see TrackContext.getVariableTrackWidth)
	private SegmentSlider			widthStartLeftSlider		= null;
	private SegmentSlider			widthEndLeftSlider			= null;
	private SegmentSlider			widthStartRightSlider		= null;
	private SegmentSlider			widthEndRightSlider			= null;
	/** the dialog's width without the half widths, and the room they take */
	private static final int		DIALOG_WIDTH				= 1180;
	private static final int		MAIN_WIDTHS_ROOM			= 4 * 55;
	/** how high the editor opens when it hasn't been sized: room for the sides' tab panes and their buttons, px */
	private static final int		DIALOG_HEIGHT				= 620;

	private SegmentSideProperties	rightPanel					= null;
	private SegmentSideProperties	leftPanel					= null;

	private GroupButton				groupButton					= null;
	private ProfileButton			profileButton				= null;

	private JLabel					marksLabel					= null;
	private JTextField				marksTextField				= null;
	private JLabel					commentLabel				= null;
	private JTextField				commentTextField			= null;
	private JLabel					penaltyLabel				= null;
	private JTextField				penaltyTextField			= null;
	private JLabel					envMapIndexLabel			= null;
	private JTextField				envMapIndexTextField		= null;
	private JLabel					dovFactorLabel				= null;
	private JTextField				dovFactorTextField			= null;

	private String[]				roadSurfaceItems			=
	{"asphalt-lines", "asphalt-l-left", "asphalt-l-right",
     "asphalt-l-both", "asphalt-pits", "asphalt", "dirt", "dirt-b", "asphalt2", "road1", "road1-pits",
     "road1-asphalt", "asphalt-road1", "b-road1", "b-road1-l2", "b-road1-l2p", "concrete", "concrete2",
     "concrete3", "b-asphalt", "b-asphalt-l1", "b-asphalt-l1p", "asphalt2-lines", "asphalt2-l-left",
     "asphalt2-l-right", "asphalt2-l-both", "grass", "grass3", "grass5", "grass6", "grass7", "gravel", "sand3",
     "sand", "curb-5cm-r", "curb-5cm-l", "curb-l", "tar-grass3-l", "tar-grass3-r", "tar-sand", "b-road1-grass6",
     "b-road1-grass6-l2", "b-road1-gravel-l2", "b-road1-sand3", "b-road1-sand3-l2", "b-asphalt-grass7",
     "b-asphalt-grass7-l1", "b-asphalt-grass6", "b-asphalt-grass6-l1", "b-asphalt-sand3", "b-asphalt-sand3-l1",
     "barrier", "barrier2", "barrier-turn", "barrier-grille", "wall", "wall2", "tire-wall"};
	private Vector<String>			roadSurfaceVector			= new Vector<String>();

	/**
	 *
	 */
	public SegmentEditorDlg()
	{
		super((Frame) null, "", true);
	}

	public SegmentEditorDlg(CircuitView view, EditorFrame editorFrame, String title, boolean modal, Segment shape)
	{
		super(editorFrame, title, modal);

		enableEvents(AWTEvent.WINDOW_EVENT_MASK);

		try
		{
			this.view = view;
			this.editorFrame = editorFrame;

			// add new surfaces from Surfaces
			addDefaultSurfaces(roadSurfaceVector, roadSurfaceItems);

			setShape(shape);

			initialize();
			// the fields are only in the dialog now
			showFileTexts();
			//			pack();
			this.setVisible(true);
		} catch (Exception ex)
		{
			ex.printStackTrace();
		}
	}

	public void refresh()
	{
		roadSurfaceVector.clear();
		addDefaultSurfaces(roadSurfaceVector, roadSurfaceItems);
		centerPanel.remove(surfaceComboBox);
		surfaceComboBox = null;
		centerPanel.add(getSurfaceComboBox(), null);

		rightPanel.refresh();
		leftPanel.refresh();
		layOutMainWidths();
	}

	/**
	 * CSR, experimental: the track's half widths, each side of its center line, at the
	 * segment's start and end ("width start left" and so on), after the heights. They
	 * show with variable track width on, and the dialog widens for them.
	 */
	private SegmentSlider getWidthStartLeftSlider()
	{
		if (widthStartLeftSlider == null)
			widthStartLeftSlider = mainWidthSlider("L Width", "Start", "WidthStartLeft", 0);
		return widthStartLeftSlider;
	}

	private SegmentSlider getWidthEndLeftSlider()
	{
		if (widthEndLeftSlider == null)
			widthEndLeftSlider = mainWidthSlider("L Width", "End", "WidthEndLeft", 1);
		return widthEndLeftSlider;
	}

	private SegmentSlider getWidthStartRightSlider()
	{
		if (widthStartRightSlider == null)
			widthStartRightSlider = mainWidthSlider("R Width", "Start", "WidthStartRight", 2);
		return widthStartRightSlider;
	}

	private SegmentSlider getWidthEndRightSlider()
	{
		if (widthEndRightSlider == null)
			widthEndRightSlider = mainWidthSlider("R Width", "End", "WidthEndRight", 3);
		return widthEndRightSlider;
	}

	/** a half width's slider, the index-th of the four after the heights */
	private SegmentSlider mainWidthSlider(String section, String attr, String method, int index)
	{
		double value = (double) invokeGetter(method);
		double half = editorFrame.getTrackData().getMainTrack().getValidWidth() / 2;
		SegmentSlider slider = new SegmentSlider(0, 30, half, 0.001, value, section, attr, method, true, false);
		slider.setBounds(DIALOG_WIDTH - 20 + index * 55, 64, 50, 390);
		slider.addSliderListener(this);
		slider.setVisible(false);
		limit(slider, 0, 1000, true);
		return slider;
	}

	private Object invokeGetter(String method)
	{
		try
		{
			return Segment.class.getMethod("get" + method).invoke(shape);
		}
		catch (ReflectiveOperationException e)
		{
			return Double.NaN;
		}
	}

	/**
	 * Shows the half widths with variable track width on, widening the dialog for
	 * them, and what an unset one is: a start that isn't set is the previous segment's
	 * end (the first segment's is half the Main Track width), and an end that isn't
	 * set is the start. They show greyed out.
	 */
	private void layOutMainWidths()
	{
		boolean variable = editorFrame.getVariableTrackWidth();
		SegmentSlider[] sliders = { getWidthStartLeftSlider(), getWidthEndLeftSlider(), getWidthStartRightSlider(), getWidthEndRightSlider() };
		for (SegmentSlider slider : sliders)
			slider.setVisible(variable);
		// (wider when it's narrower than they need; else as it was sized)
		int width = DIALOG_WIDTH + (variable ? MAIN_WIDTHS_ROOM : 0);
		if (getWidth() < width)
			setSize(width, getHeight());
		if (!variable || shape == null)
			return;
		// the values, then what the game uses for those not set (left start, right
		// start, left end, right end)
		sliders[0].setValue(shape.getWidthStartLeft());
		sliders[1].setValue(shape.getWidthEndLeft());
		sliders[2].setValue(shape.getWidthStartRight());
		sliders[3].setValue(shape.getWidthEndRight());
		showMainWidthsUsed();
	}

	/** What the half widths not set are: the greyed out values (see layOutMainWidths) */
	private void showMainWidthsUsed()
	{
		if (!editorFrame.getVariableTrackWidth() || shape == null)
			return;
		SegmentSlider[] sliders = { getWidthStartLeftSlider(), getWidthEndLeftSlider(), getWidthStartRightSlider(), getWidthEndRightSlider() };
		double[] used = shape.getValidMainWidths(editorFrame.getTrackData());
		boolean first = editorFrame.getTrackData().getSegments().indexOf(shape) == 0;
		String startTip = first ? "Not set: the first segment starts half the Main Track width wide each side. Check the box to set it."
			: "Not set: the track starts as wide as the previous segment ends. Check the box to set it.";
		String endTip = "Not set: the track ends as wide as it starts. Check the box to set it.";
		sliders[0].setInherited(used[0], startTip);
		sliders[1].setInherited(used[2], endTip);
		sliders[2].setInherited(used[1], startTip);
		sliders[3].setInherited(used[3], endTip);
	}

	/** the surfaces the track can use: the default ones only when it includes them */
	private void addDefaultSurfaces(Vector<String> surfaceVector, String[] fallback)
	{
		surfaceVector.addAll(editorFrame.getUsableSurfaceNames(fallback));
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
	 *
	 */
	private void initialize()
	{
		// the size it was last left at (no narrower than its sliders need), else its own
		int needed = DIALOG_WIDTH + (editorFrame.getVariableTrackWidth() ? MAIN_WIDTHS_ROOM : 0);
		int width = editorFrame.getProject().getSegmentEditorWidth(), height = editorFrame.getProject().getSegmentEditorHeight();
		this.setSize(Math.max(needed, width), height > 0 ? height : DIALOG_HEIGHT);
		Point p = editorFrame.getLocation();
		p.x = editorFrame.getProject().getSegmentEditorX();
		p.y = editorFrame.getProject().getSegmentEditorY();
		this.setLocation(p);
		// kept as it's moved or sized, so however it's closed (or the editor is) it opens the same next time
		this.addComponentListener(new java.awt.event.ComponentAdapter()
		{
			@Override
			public void componentMoved(java.awt.event.ComponentEvent e)
			{
				exit();
			}

			@Override
			public void componentResized(java.awt.event.ComponentEvent e)
			{
				exit();
			}
		});
		this.setDefaultCloseOperation(javax.swing.WindowConstants.DISPOSE_ON_CLOSE);
		this.setContentPane(getJContentPane());
	}

	/**
	 * This method initializes jContentPane
	 *
	 * @return javax.swing.JPanel
	 */
	private JPanel getJContentPane()
	{
		if (jContentPane == null)
		{
			jContentPane = new JPanel();
			jContentPane.setLayout(new BorderLayout());
			jContentPane.add(getJTabbedPane(), null);
		}
		return jContentPane;
	}

	/**
	 * This method initializes jTabbedPane
	 *
	 * @return javax.swing.JTabbedPane
	 */
	private JTabbedPane getJTabbedPane()
	{
		if (jTabbedPane == null)
		{
			jTabbedPane = new JTabbedPane();
			jTabbedPane.addTab("Left", null, getLeftPanel(), null);
			jTabbedPane.addTab("Center", null, getCenterPanel(), null);
			jTabbedPane.addTab("Right", null, getRightPanel(), null);
			jTabbedPane.setSelectedIndex(1);
		}
		return jTabbedPane;
	}

	/**
	 * Values outside lowest and highest (NaN for no limit) aren't used, and nor is
	 * one that builds the segment in more steps than the editor allows: the box
	 * says why (see SegmentSlider.setLimits).
	 */
	private void limit(final SegmentSlider slider, double lowest, double highest, boolean zeroAllowed)
	{
		slider.setLimits(lowest, highest, zeroAllowed);
		slider.setValidator(v -> tooManySteps(slider, v));
	}

	/**
	 * @return why a curve can't have the radius: it must be at least half the
	 *         track's width, or the inside edge of the road crosses the curve's
	 *         centre; null when it can
	 */
	private String radiusProblem(double radius)
	{
		double half = editorFrame.getTrackData().getMainTrack().getValidWidth() / 2;
		if (radius < half)
			return String.format(java.util.Locale.US, "it must be at least half the track's width, %s m", formatMeters(half));
		return null;
	}

	private static String formatMeters(double value)
	{
		String text = String.format(java.util.Locale.US, "%.3f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
		return "-0".equals(text) ? "0" : text;
	}

	/**
	 * @return why the slider's value would build the segment in more steps than
	 *         the editor allows (Segment.MAX_STEPS), null when it wouldn't
	 */
	private String tooManySteps(SegmentSlider slider, double v)
	{
		String method = slider.getMethod();
		if (shape == null || method == null || method.isEmpty())
			return null;
		try
		{
			// tried on the segment, then put back
			java.lang.reflect.Method getter = shape.getClass().getMethod("get" + method);
			Class<?> type = getter.getReturnType();
			java.lang.reflect.Method setter = shape.getClass().getMethod("set" + method, type);
			Object old = getter.invoke(shape);
			double steps;
			double trackSteps;
			try
			{
				setter.invoke(shape, type == int.class ? (Object) (int) Math.min(v, Integer.MAX_VALUE - 1) : (Object) v);
				steps = shape.getGameSteps(editorFrame, shape.getFormulaLength());
				trackSteps = Segment.getTrackSteps(editorFrame);
			}
			finally
			{
				setter.invoke(shape, old);
			}
			if (steps > Segment.MAX_STEPS)
				return String.format(java.util.Locale.US, "the segment would need %,.0f steps, but the editor allows at most %,d", steps, Segment.MAX_STEPS);
			if (trackSteps > Segment.MAX_TRACK_STEPS)
				return String.format(java.util.Locale.US, "the track would need %,.0f steps, but the editor allows at most %,d", trackSteps, Segment.MAX_TRACK_STEPS);
		}
		catch (ReflectiveOperationException e)
		{
			// nothing to check this with
		}
		return null;
	}

	/** Shows the tab with the title: Left, Center or Right */
	public void showTab(String title)
	{
		int i = getJTabbedPane().indexOfTab(title);
		if (i >= 0)
			getJTabbedPane().setSelectedIndex(i);
	}
	/**
	 * This method initializes centerPanel
	 *
	 * @return javax.swing.JPanel
	 */
	private JPanel getCenterPanel()
	{
		if (centerPanel == null)
		{
			nameLabel = new JLabel();
			surfaceLabel = new JLabel();
			marksLabel = new JLabel();
			commentLabel = new JLabel();
			centerPanel = new JPanel();
			centerPanel.setLayout(null);
			nameLabel.setBounds(10, 5, 55, 23);
			nameLabel.setText("Name");
			surfaceLabel.setBounds(10, 33, 55, 23);
			surfaceLabel.setText("Surface");
	        marksLabel.setText("Marks");
	        marksLabel.setBounds(440, 5, 60, 23);
	        commentLabel.setText("Comment");
	        commentLabel.setBounds(440, 33, 60, 23);
	        centerPanel.add(nameLabel, null);
	        centerPanel.add(surfaceLabel, null);
			centerPanel.add(marksLabel, null);
			centerPanel.add(commentLabel, null);
			penaltyLabel = new JLabel("Penalty");
			penaltyLabel.setBounds(820, 5, 70, 23);
			penaltyLabel.setToolTipText("CSR penalty for this segment (empty = not set)");
			if (editorFrame.getGameType().hasSegmentPenalty())
				centerPanel.add(penaltyLabel, null);
			envMapIndexLabel = new JLabel("Env Map");
			envMapIndexLabel.setBounds(950, 5, 60, 23);
			envMapIndexLabel.setToolTipText("'env map index' (empty = not set)");
			centerPanel.add(envMapIndexLabel, null);
			dovFactorLabel = new JLabel("DoV Factor");
			dovFactorLabel.setBounds(820, 33, 70, 23);
			dovFactorLabel.setToolTipText("'DoV factor' (empty = not set)");
			if (editorFrame.getGameType().hasSpeedDreamsExtensions())
				centerPanel.add(dovFactorLabel, null);
			centerPanel.add(getNameTextField(), null);
			centerPanel.add(getMarksTextField(), null);
			centerPanel.add(getCommentTextField(), null);
			if (editorFrame.getGameType().hasSegmentPenalty())
				centerPanel.add(getPenaltyTextField(), null);
			centerPanel.add(getEnvMapIndexTextField(), null);
			if (editorFrame.getGameType().hasSpeedDreamsExtensions())
				centerPanel.add(getDovFactorTextField(), null);
			centerPanel.add(getSurfaceComboBox(), null);
			centerPanel.add(getRadiusStartSlider(), null);
			centerPanel.add(getRadiusEndSlider(), null);
			centerPanel.add(getArcSlider(), null);
			centerPanel.add(getLengthSlider(), null);
			centerPanel.add(getGradeSlider(), null);
			centerPanel.add(getStartTangentSlider(), null);
			centerPanel.add(getStartTangentLeftSlider(), null);
			centerPanel.add(getStartTangentRightSlider(), null);
			centerPanel.add(getBankingStartSlider(), null);
			centerPanel.add(getBankingEndSlider(), null);
			centerPanel.add(getEndTangentSlider(), null);
			centerPanel.add(getEndTangentLeftSlider(), null);
			centerPanel.add(getEndTangentRightSlider(), null);
			centerPanel.add(getHeightStartSlider(), null);
			centerPanel.add(getHeightStartLeftSlider(), null);
			centerPanel.add(getHeightStartRightSlider(), null);
			centerPanel.add(getHeightEndSlider(), null);
			centerPanel.add(getHeightEndLeftSlider(), null);
			centerPanel.add(getHeightEndRightSlider(), null);
			centerPanel.add(getGroupButton(), null);
			centerPanel.add(getProfileButton(), null);
			centerPanel.add(getProfileStepsSlider(), null);
			centerPanel.add(getProfileStepsLengthSlider(), null);
			centerPanel.add(getWidthStartLeftSlider(), null);
			centerPanel.add(getWidthEndLeftSlider(), null);
			centerPanel.add(getWidthStartRightSlider(), null);
			centerPanel.add(getWidthEndRightSlider(), null);
			// the boxes are as wide as their text: Marks and Comment start after them,
			// and their fields end where they did
			int after = getProfileButton().getX() + getProfileButton().getWidth() + 6;
			if (after > marksLabel.getX())
			{
				int labelX = after, fieldX = after + 70;
				int fieldEnd = getMarksTextField().getX() + getMarksTextField().getWidth();
				marksLabel.setLocation(labelX, marksLabel.getY());
				commentLabel.setLocation(labelX, commentLabel.getY());
				getMarksTextField().setBounds(fieldX, getMarksTextField().getY(), fieldEnd - fieldX, getMarksTextField().getHeight());
				getCommentTextField().setBounds(fieldX, getCommentTextField().getY(), fieldEnd - fieldX, getCommentTextField().getHeight());
			}
		}
		return centerPanel;
	}
	/**
	 * This method initializes radiusStartSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getRadiusStartSlider()
	{
		if (radiusStartSlider == null)
		{
			radiusStartSlider = new SegmentSlider(1, 1000, Double.NaN, 0.001);
			radiusStartSlider.setBounds(115, 64, 50, 390);
			radiusStartSlider.setSection("Radius");
			radiusStartSlider.setAttr("Start");
			if (!shape.getType().equals("str"))
			{
				radiusStartSlider.setMethod("RadiusStart");
			}
			radiusStartSlider.addSliderListener(this);
			limit(radiusStartSlider, 0.001, Segment.MAX_RADIUS, false);
			final SegmentSlider radiusStartSliderFinal = radiusStartSlider;
			radiusStartSlider.setValidator(v -> radiusProblem(v) != null ? radiusProblem(v) : tooManySteps(radiusStartSliderFinal, v));
		}
		return radiusStartSlider;
	}
	/**
	 * This method initializes radiusEndSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getRadiusEndSlider()
	{
		if (radiusEndSlider == null)
		{
			radiusEndSlider = new SegmentSlider(1, 1000, Double.NaN, 0.001);
			radiusEndSlider.setBounds(170, 64, 50, 390);
			radiusEndSlider.setSection("Radius");
			radiusEndSlider.setAttr("End");
			if (!shape.getType().equals("str"))
			{
				radiusEndSlider.setMethod("RadiusEnd");
			}
			radiusEndSlider.addSliderListener(this);
			limit(radiusEndSlider, 0.001, Segment.MAX_RADIUS, false);
			final SegmentSlider radiusEndSliderFinal = radiusEndSlider;
			radiusEndSlider.setValidator(v -> radiusProblem(v) != null ? radiusProblem(v) : tooManySteps(radiusEndSliderFinal, v));
		}
		return radiusEndSlider;
	}
	/**
	 * This method initializes arcSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getArcSlider()
	{
		if (arcSlider == null)
		{
			arcSlider = new SegmentSlider(1, 360, Double.NaN, 0.001);
			arcSlider.setBounds(60, 64, 50, 390);
			arcSlider.setSection("Arc");
			arcSlider.setAttr("");
			if (!shape.getType().equals("str"))
			{
				arcSlider.setMethod("ArcDeg");
			}
			arcSlider.addSliderListener(this);
			// a curve needs an arc: 0 has no length (and a spiral's points can't be
			// worked out), and less than 0 a length below 0; more than five turns is
			// only ever a mistyped arc
			limit(arcSlider, 0.001, Segment.MAX_ARC, false);
		}
		return arcSlider;
	}
	/**
	 * This method initializes lengthSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getLengthSlider()
	{
		if (lengthSlider == null)
		{
			lengthSlider = new SegmentSlider(0.001, 1000, 0.001, 0.001, shape.getLength(), "Length", "", "Length", false, false);
			lengthSlider.setBounds(5, 64, 50, 390);
			lengthSlider.addSliderListener(this);
			limit(lengthSlider, 0.001, Segment.MAX_LENGTH, false);
		}
		return lengthSlider;
	}
	/**
	 * This method initializes gradeSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getGradeSlider()
	{
		if (gradeSlider == null)
		{
			gradeSlider = new SegmentSlider(-45, 45, 0, 0.001, shape.getGrade(), "Grade", "", "Grade", true, false);
			gradeSlider.setBounds(225, 64, 50, 390);
			gradeSlider.addSliderListener(this);
		}
		return gradeSlider;
	}
	/**
	 * This method initializes startTangentSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getStartTangentSlider()
	{
		if (startTangentSlider == null)
		{
			startTangentSlider = new SegmentSlider(-45, 45, 0, 0.001, shape.getProfilStartTangent(), "Tangent", "Start", "ProfilStartTangent", true, false);
			startTangentSlider.setBounds(280, 64, 50, 390);
			startTangentSlider.addSliderListener(this);
		}
		return startTangentSlider;
	}
	/**
	 * This method initializes startTangentLeftSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getStartTangentLeftSlider()
	{
		if (startTangentLeftSlider == null)
		{
			startTangentLeftSlider = new SegmentSlider(-45, 45, 0, 0.001, shape.getProfilStartTangentLeft(), "L Tan", "Start", "ProfilStartTangentLeft", true, false);
			startTangentLeftSlider.setBounds(335, 64, 50, 390);
			startTangentLeftSlider.addSliderListener(this);
		}
		return startTangentLeftSlider;
	}
	/**
	 * This method initializes startTangentRightSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getStartTangentRightSlider()
	{
		if (startTangentRightSlider == null)
		{
			startTangentRightSlider = new SegmentSlider(-45, 45, 0, 0.001, shape.getProfilStartTangentRight(), "R Tan", "Start", "ProfilStartTangentRight", true, false);
			startTangentRightSlider.setBounds(390, 64, 50, 390);
			startTangentRightSlider.addSliderListener(this);
		}
		return startTangentRightSlider;
	}
	/**
	 * This method initializes endTangentSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getEndTangentSlider()
	{
		if (endTangentSlider == null)
		{
			endTangentSlider = new SegmentSlider(-45, 45, 0, 0.001, shape.getProfilEndTangent(), "Tangent", "End", "ProfilEndTangent", true, false);
			endTangentSlider.setBounds(445, 64, 50, 390);
			endTangentSlider.addSliderListener(this);
		}
		return endTangentSlider;
	}
	/**
	 * This method initializes endTangentSLeftlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getEndTangentLeftSlider()
	{
		if (endTangentLeftSlider == null)
		{
			endTangentLeftSlider = new SegmentSlider(-45, 45, 0, 0.001, shape.getProfilEndTangentLeft(), "L Tan", "End", "ProfilEndTangentLeft", true, false);
			endTangentLeftSlider.setBounds(500, 64, 50, 390);
			endTangentLeftSlider.addSliderListener(this);
		}
		return endTangentLeftSlider;
	}
	/**
	 * This method initializes endTangentRightSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getEndTangentRightSlider()
	{
		if (endTangentRightSlider == null)
		{
			endTangentRightSlider = new SegmentSlider(-45, 45, 0, 0.001, shape.getProfilEndTangentRight(), "R Tan", "End", "ProfilEndTangentRight", true, false);
			endTangentRightSlider.setBounds(555, 64, 50, 390);
			endTangentRightSlider.addSliderListener(this);
		}
		return endTangentRightSlider;
	}
	/**
	 * This method initializes profilStepsSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getProfileStepsSlider()
	{
		if (profilStepsSlider == null)
		{
			int minSteps = 1;
			if (!shape.getType().equals("str"))
				minSteps = 2;
			profilStepsSlider = new SegmentSlider(minSteps, 100, Double.NaN, 1, shape.getProfilSteps(), "Steps", "", "ProfilSteps", true, true);
			profilStepsSlider.setBounds(610, 64, 50, 390);
			profilStepsSlider.addSliderListener(this);
			limit(profilStepsSlider, minSteps, Segment.MAX_PROFIL_STEPS, false);
		}
		return profilStepsSlider;
	}
	/**
	 * This method initializes profilStepsLengthSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getProfileStepsLengthSlider()
	{
		if (profilStepsLengthSlider == null)
		{
			profilStepsLengthSlider = new SegmentSlider(0, 100, 0, 0.001, shape.getProfilStepsLength(), "Steps", "Len", "ProfilStepsLength", true, false);
			profilStepsLengthSlider.setBounds(665, 64, 50, 390);
			profilStepsLengthSlider.addSliderListener(this);
			// 0 is none: the segment is one step
			limit(profilStepsLengthSlider, Segment.MIN_PROFIL_STEPS_LENGTH, Double.NaN, true);
		}
		return profilStepsLengthSlider;
	}
	/**
	 * This method initializes bankingStartSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getBankingStartSlider()
	{
		if (bankingStartSlider == null)
		{
			bankingStartSlider = new SegmentSlider(-45, 45, 0, 0.001, shape.getBankingStart(), "Banking", "Start", "BankingStart", true, false);
			bankingStartSlider.setBounds(720, 64, 50, 390);
			bankingStartSlider.addSliderListener(this);
		}
		return bankingStartSlider;
	}
	/**
	 * This method initializes bankingEndSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getBankingEndSlider()
	{
		if (bankingEndSlider == null)
		{
			bankingEndSlider = new SegmentSlider(-45, 45, 0, 0.001, shape.getBankingEnd(), "Banking", "End", "BankingEnd", true, false);
			bankingEndSlider.setBounds(775, 64, 50, 390);
			bankingEndSlider.addSliderListener(this);
		}
		return bankingEndSlider;
	}
	/**
	 * This method initializes heightStartSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getHeightStartSlider()
	{
		if (heightStartSlider == null)
		{
			heightStartSlider = new SegmentSlider(-200, 650, 0, 0.001, shape.getHeightStart(), "Height", "Start", "HeightStart", true, false);
			heightStartSlider.setBounds(830, 64, 50, 390);
			heightStartSlider.addSliderListener(this);
		}
		return heightStartSlider;
	}
	/**
	 * This method initializes heightStartLeftSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getHeightStartLeftSlider()
	{
		if (heightStartLeftSlider == null)
		{
			heightStartLeftSlider = new SegmentSlider(-200, 650, 0, 0.001, shape.getHeightStartLeft(), "L Height", "Start", "HeightStartLeft", true, false);
			heightStartLeftSlider.setBounds(885, 64, 50, 390);
			heightStartLeftSlider.addSliderListener(this);
		}
		return heightStartLeftSlider;
	}
	/**
	 * This method initializes heightStartRightSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getHeightStartRightSlider()
	{
		if (heightStartRightSlider == null)
		{
			heightStartRightSlider = new SegmentSlider(-200, 650, 0, 0.001, shape.getHeightStartRight(), "R Height", "Start", "HeightStartRight", true, false);
			heightStartRightSlider.setBounds(940, 64, 50, 390);
			heightStartRightSlider.addSliderListener(this);
		}
		return heightStartRightSlider;
	}
	/**
	 * This method initializes heightEndSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getHeightEndSlider()
	{
		if (heightEndSlider == null)
		{
			heightEndSlider = new SegmentSlider(-200, 650, 0, 0.001, shape.getHeightEnd(), "Height", "End", "HeightEnd", true, false);
			heightEndSlider.setBounds(995, 64, 50, 390);
			heightEndSlider.addSliderListener(this);
		}
		return heightEndSlider;
	}
	/**
	 * This method initializes heightEndLeftSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getHeightEndLeftSlider()
	{
		if (heightEndLeftSlider == null)
		{
			heightEndLeftSlider = new SegmentSlider(-200, 650, 0, 0.001, shape.getHeightEndLeft(), "L Height", "End", "HeightEndLeft", true, false);
			heightEndLeftSlider.setBounds(1050, 64, 50, 390);
			heightEndLeftSlider.addSliderListener(this);
		}
		return heightEndLeftSlider;
	}
	/**
	 * This method initializes heightEndRightSlider
	 *
	 * @return gui.SegmentSlider
	 */
	private SegmentSlider getHeightEndRightSlider()
	{
		if (heightEndRightSlider == null)
		{
			heightEndRightSlider = new SegmentSlider(-200, 650, 0, 0.001, shape.getHeightEndRight(), "R Height", "End", "HeightEndRight", true, false);
			heightEndRightSlider.setBounds(1105, 64, 50, 390);
			heightEndRightSlider.addSliderListener(this);
		}
		return heightEndRightSlider;
	}

	/**
	 * This method initializes nameTextField
	 *
	 * @return javax.swing.JTextField
	 */
	private JTextField getNameTextField()
	{
		if (nameTextField == null)
		{
			nameTextField = new JTextField();
			nameTextField.setBounds(75, 5, 180, 23);
			nameTextField.setText(shape.getName());
			// typing again later is another rename, from the name then
			nameTextField.addFocusListener(new java.awt.event.FocusAdapter()
			{
				public void focusLost(java.awt.event.FocusEvent e)
				{
					rename = null;
				}
			});
			nameTextField.getDocument().addDocumentListener(new DocumentListener()
			{
				public void removeUpdate(DocumentEvent e)
				{
					nameChanged();
				}
				public void insertUpdate(DocumentEvent e)
				{
					nameChanged();
				}
				public void changedUpdate(DocumentEvent e)
				{
				}
			});
		}
		return nameTextField;
	}
	/**
	 * Renames the segment to what the Name field holds, if it is a name the game can
	 * use: set, without '/' and not used by another segment (the game can't load a
	 * track with two segments of the same name). Otherwise the field turns red and the
	 * segment keeps its name. The pits and cameras that refer to the segment follow.
	 */
	private void nameChanged()
	{
		if (filling)
		{
			nameTextField.setBackground(javax.swing.UIManager.getColor("TextField.background"));
			nameTextField.setToolTipText(null);
			return;
		}

		String name = nameTextField.getText();
		String problem = null;
		if (name == null || name.trim().isEmpty())
			problem = "A segment needs a name";
		else if (name.contains("/"))
			problem = "A segment name can't contain /";
		else
		{
			for (Segment other : editorFrame.getTrackData().getSegments())
			{
				if (other != shape && name.equals(other.getName()))
				{
					problem = "Another segment is already called " + name;
					break;
				}
			}
		}

		if (problem != null)
		{
			nameTextField.setBackground(new java.awt.Color(255, 200, 200));
			nameTextField.setToolTipText(problem);
			return;
		}

		nameTextField.setBackground(javax.swing.UIManager.getColor("TextField.background"));
		nameTextField.setToolTipText(null);

		String oldName = shape.getName();
		if (name.equals(oldName))
			return;

		// the undo step (added by changed) has to see the old name, so add it first
		changed();
		// only the references to this segment when the typing started follow it, not
		// one to a deleted segment that matches a name on the way
		if (rename == null)
		{
			if (currentUndo instanceof UndoSegmentChange)
				rename = ((UndoSegmentChange) currentUndo).startRename(oldName);
			else
				rename = UndoSegmentChange.rename(editorFrame.getTrackData(), oldName);
		}
		rename.to(name);
		shape.setName(name);
		updateTitle();
	}

	/**
	 * This method initializes marksTextField
	 *
	 * @return javax.swing.JTextField
	 */
	private JTextField getMarksTextField()
	{
		if (marksTextField == null)
		{
			marksTextField = new JTextField();
			marksTextField.setBounds(510, 5, 300, 23);
			marksTextField.addKeyListener(new KeyAdapter()
			{
				public void keyReleased(KeyEvent e)
				{
					if (!shape.getType().equals("str"))
					{
						String marks = marksTextField.getText();
						String old = ((Curve)shape).getMarks();
						if (!marks.equals(old == null ? "" : old))
						{
							changed();
							((Curve)shape).setMarks(marks);
						}
					}
				}
			});
		}
		return marksTextField;
	}
	/**
	 * This method initializes commentTextField
	 *
	 * @return javax.swing.JTextField
	 */
	private JTextField getCommentTextField()
	{
		if (commentTextField == null)
		{
			commentTextField = new JTextField();
			commentTextField.setBounds(510, 33, 300, 23);
			commentTextField.addKeyListener(new KeyAdapter()
			{
				public void keyReleased(KeyEvent e)
				{
					String comment = commentTextField.getText();
					String old = shape.getComment();
					if (!comment.equals(old == null ? "" : old))
					{
						changed();
						shape.setComment(comment);
					}
				}
			});
		}
		return commentTextField;
	}

	/**
	 * Text for an optional int: empty when not set.
	 */
	private static String intText(int value)
	{
		return value == Integer.MAX_VALUE ? "" : String.valueOf(value);
	}

	/**
	 * Text for an optional double: empty when not set.
	 */
	private static String doubleText(double value)
	{
		return Double.isNaN(value) ? "" : String.valueOf(value);
	}

	private JTextField getPenaltyTextField()
	{
		if (penaltyTextField == null)
		{
			penaltyTextField = new JTextField();
			penaltyTextField.setBounds(890, 5, 50, 23);
			penaltyTextField.addKeyListener(new KeyAdapter()
			{
				public void keyReleased(KeyEvent e)
				{
					String text = penaltyTextField.getText().trim();
					try
					{
						int value = text.isEmpty() ? Integer.MAX_VALUE : Integer.parseInt(text);
						if (value != shape.getPenalty())
						{
							shape.setPenalty(value);
							changed();
						}
					}
					catch (NumberFormatException ex)
					{
						// keep the last valid value while the user is typing
					}
				}
			});
		}
		return penaltyTextField;
	}

	private JTextField getEnvMapIndexTextField()
	{
		if (envMapIndexTextField == null)
		{
			envMapIndexTextField = new JTextField();
			envMapIndexTextField.setBounds(1010, 5, 50, 23);
			envMapIndexTextField.addKeyListener(new KeyAdapter()
			{
				public void keyReleased(KeyEvent e)
				{
					String text = envMapIndexTextField.getText().trim();
					try
					{
						int value = text.isEmpty() ? Integer.MAX_VALUE : Integer.parseInt(text);
						if (value != shape.getEnvMapIndex())
						{
							shape.setEnvMapIndex(value);
							changed();
						}
					}
					catch (NumberFormatException ex)
					{
						// keep the last valid value while the user is typing
					}
				}
			});
		}
		return envMapIndexTextField;
	}

	private JTextField getDovFactorTextField()
	{
		if (dovFactorTextField == null)
		{
			dovFactorTextField = new JTextField();
			dovFactorTextField.setBounds(890, 33, 50, 23);
			dovFactorTextField.addKeyListener(new KeyAdapter()
			{
				public void keyReleased(KeyEvent e)
				{
					String text = dovFactorTextField.getText().trim();
					try
					{
						double value = text.isEmpty() ? Double.NaN : Double.parseDouble(text);
						double old = shape.getDovFactor();
						if (!(value == old || (Double.isNaN(value) && Double.isNaN(old))))
						{
							shape.setDovFactor(value);
							changed();
						}
					}
					catch (NumberFormatException ex)
					{
						// keep the last valid value while the user is typing
					}
				}
			});
		}
		return dovFactorTextField;
	}
	/**
	 * This method initializes surfaceComboBox
	 *
	 * @return javax.swing.JComboBox
	 */
	private JComboBox<String> getSurfaceComboBox()
	{
		if (surfaceComboBox == null)
		{
			surfaceComboBox = new SurfaceComboBox(editorFrame, roadSurfaceVector);
			surfaceComboBox.setBounds(75, 33, 200, 23);
			surfaceComboBox.addActionListener(new ActionListener()
			{
				public void actionPerformed(ActionEvent e)
				{
					// selecting the shown segment's surface isn't an edit
					if (filling)
						return;
					shape.setSurface((String) surfaceComboBox.getSelectedItem());
					try
					{
						view.redrawCircuit();
					} catch (Exception e1)
					{
						e1.printStackTrace();
					}
					changed();
				}
			});

		}
		return surfaceComboBox;
	}

	public void updateTitle()
	{
		this.setTitle("Segment " + shape.getCount() + " : " + shape.getName());
	}

	/**
	 * Sets the undo step for the shown segment. It is only added to the undo list
	 * when the segment is changed, so looking at a segment doesn't add one.
	 */
	public void setPendingUndo(UndoInterface undo)
	{
		undoGroup = new utils.undo.UndoGroup();
		undoGroup.add(undo);
		undoGroupAdded = false;
		pendingUndo = undoGroup;
		currentUndo = undo;
		rename = null;
	}

	public Segment getSegment()
	{
		return shape;
	}

	/** whether the dialog is adding one of its own undo steps (addStep) */
	private boolean	addingStep	= false;

	/**
	 * Adds one of the dialog's own undo steps: the view starts the dialog's step
	 * again for any other step (CircuitView.undoStepped), not for these.
	 */
	private void addStep(UndoInterface step)
	{
		addingStep = true;
		try
		{
			Undo.add(step);
		}
		finally
		{
			addingStep = false;
		}
	}

	/** @return whether the dialog is adding one of its own undo steps */
	public boolean isAddingStep()
	{
		return addingStep;
	}

	/**
	 * Every edit in the dialog comes here: the track needs saving, and the first
	 * edit of the shown segment adds its undo step.
	 */
	private void changed()
	{
		if (filling)
			return;

		editorFrame.documentIsModified = true;
		dirty = true;

		if (pendingUndo != null)
		{
			addStep(pendingUndo);
			undoGroupAdded = pendingUndo == undoGroup;
			pendingUndo = null;
		}
	}

	/**
	 * CSR, experimental: gives the locked barriers' sides the widths that keep the
	 * barriers where they were before the edit (BarrierLock), as part of the edit's
	 * undo step, and shows them.
	 */
	private void keepBarriers()
	{
		if (filling || shape == null)
			return;
		if (barriersHeld != null)
		{
			utils.circuit.BarrierLock.Result result = utils.circuit.BarrierLock.restore(editorFrame, barriersHeld, shape);
			if (result.step != null)
			{
				if (undoGroup != null && (pendingUndo == undoGroup || undoGroupAdded))
					undoGroup.add(result.step);
				else
					addStep(result.step);
			}
			if (result.changed)
			{
				getRightPanel().showSideWidths();
				getLeftPanel().showSideWidths();
			}
			if (!result.problems.isEmpty())
				javax.swing.JOptionPane.showMessageDialog(this, "<html>The border and the track now reach past the locked barrier at:<br>"
					+ String.join("<br>", result.problems) + "<br>The side is 0 wide there, and the barrier has moved.</html>",
					"Locked barrier", javax.swing.JOptionPane.WARNING_MESSAGE);
		}
		holdBarriers();
	}

	/** Holds where the locked barriers are now, and limits the track's widths to what keeps them there */
	private void holdBarriers()
	{
		barriersHeld = utils.circuit.BarrierLock.hold(editorFrame);
		if (shape == null || !editorFrame.getVariableTrackWidth())
			return;
		SegmentSlider[] sliders = { getWidthStartLeftSlider(), getWidthEndLeftSlider(), getWidthStartRightSlider(), getWidthEndRightSlider() };
		for (int i = 0; i < sliders.length; i++)
		{
			double[] limits = utils.circuit.BarrierLock.limits(editorFrame, shape, i >= 2);
			double highest = limits == null || Double.isNaN(limits[2 + i % 2]) ? 1000 : Math.min(1000, limits[2 + i % 2]);
			limit(sliders[i], 0, highest, true);
		}
	}

	/**
	 * Shows a segment, offering the interactive fixes.
	 */
	public void setShape(Segment shape)
	{
		setShape(shape, true);
	}

	/**
	 * Shows a segment. Its undo step starts here, before an interactive fix can
	 * change it, so a fix is undone like any other edit. Filling in the fields
	 * fires their listeners, which isn't an edit.
	 *
	 * @param fixes whether to offer the interactive fixes: not when showing the
	 *        segment again after an undo or redo, which would offer to fix what
	 *        was just undone
	 */
	public void setShape(Segment shape, boolean fixes)
	{
		// the state before any edit; it becomes an undo step only if the segment
		// is changed, so just looking at a segment adds none
		setPendingUndo(new UndoSegmentChange(editorFrame, shape));
		filling = true;
		try
		{
			fillFields(shape, fixes);
			showFileTexts();
		}
		finally
		{
			filling = false;
		}
		holdBarriers();
	}

	/**
	 * Shows in red, in place of their values, what the file has for the segment's
	 * values that the game reads as other numbers (see TrackData.FileText).
	 */
	public void showFileTexts()
	{
		java.util.Map<String, utils.TrackData.FileText> texts = editorFrame.getTrackData() == null || shape == null
			? java.util.Collections.<String, utils.TrackData.FileText> emptyMap() : editorFrame.getTrackData().getFileTexts(shape);
		java.util.List<SegmentSlider> sliders = new java.util.ArrayList<SegmentSlider>();
		collectSliders(getContentPane(), sliders);
		for (SegmentSlider slider : sliders)
		{
			if (slider.getMethod() == null)
				continue;
			java.awt.Component side = javax.swing.SwingUtilities.getAncestorOfClass(SegmentSideProperties.class, slider);
			String field = side == null ? slider.getMethod() : (side == leftPanel ? "Left/" : "Right/") + slider.getMethod();
			utils.TrackData.FileText text = texts.get(field);
			slider.setFileText(text == null ? null : text.text, text == null ? Double.NaN : text.value, text == null ? null : text.message);
		}
	}

	private static void collectSliders(java.awt.Container container, java.util.List<SegmentSlider> sliders)
	{
		for (java.awt.Component component : container.getComponents())
		{
			if (component instanceof SegmentSlider)
				sliders.add((SegmentSlider) component);
			if (component instanceof java.awt.Container)
				collectSliders((java.awt.Container) component, sliders);
		}
	}

	/**
	 * An interactive fix changed the segment while the fields were filled in: an
	 * edit like any other, so the track needs saving and the undo step is added.
	 */
	void fixApplied()
	{
		editorFrame.documentIsModified = true;
		dirty = true;

		if (pendingUndo != null)
		{
			addStep(pendingUndo);
			undoGroupAdded = pendingUndo == undoGroup;
			pendingUndo = null;
		}
	}

	private void fillFields(Segment shape, boolean fixes)
	{
		this.shape = shape;
		addSurface(roadSurfaceVector, shape.getSurface());
		this.getRightPanel().setSide(shape, shape.getRight(), fixes);
		this.getLeftPanel().setSide(shape, shape.getLeft(), fixes);

		// update all fields

		try
		{
			if (!shape.getType().equals("str"))
			{
				Curve curve = (Curve)shape;
				this.getRadiusStartSlider().setEnabled(true);
				this.getRadiusEndSlider().setEnabled(true);
				this.getArcSlider().setEnabled(true);
				this.getLengthSlider().setEnabled(false);
				this.getLengthSlider().setValue(utils.circuit.SegmentSplitter.drivenLength(editorFrame, curve));
				getGroupButton().setEnabled(true);
				getGroupButton().setSelected(curve.getType());

				this.getArcSlider().setValue(curve.getArcDeg());
				this.getRadiusStartSlider().setValue(curve.getRadiusStart());
				this.getRadiusEndSlider().setValue(curve.getRadiusEnd());
				this.getMarksTextField().setEnabled(true);
				this.getMarksTextField().setText(curve.getMarks());

			} else
			{
				this.getRadiusStartSlider().setEnabled(false);
				this.getRadiusEndSlider().setEnabled(false);
				this.getArcSlider().setEnabled(false);
				this.getLengthSlider().setEnabled(true);
				// Left or Right makes it a curve
				getGroupButton().setEnabled(true);
				getGroupButton().setSelected("str");

				this.getLengthSlider().setValue(shape.getLength());
				this.getMarksTextField().setEnabled(false);
				this.getMarksTextField().setText("");
			}
			getNameTextField().setText(shape.getName());
			getCommentTextField().setText(shape.getComment());
			getPenaltyTextField().setText(intText(shape.getPenalty()));
			getEnvMapIndexTextField().setText(intText(shape.getEnvMapIndex()));
			getDovFactorTextField().setText(doubleText(shape.getDovFactor()));
			// the version 3 loaders don't read it
			boolean version3 = editorFrame.getTrackData().getHeader().getVersion() == 3;
			getDovFactorTextField().setEnabled(!version3);
			getDovFactorTextField().setToolTipText(version3 ? "Version 3 tracks have no DoV factor." : null);

			this.updateTitle();

			// add this surface if it's not found in default list
			String surface = shape.getSurface();
			if (surface != null)
			{
				boolean found = false;
				for (int i = 0; i < roadSurfaceVector.size(); i++)
				{
					if (roadSurfaceVector.elementAt(i).equals(surface))
					{
						found = true;
						break;
					}
				}
				if (!found)
				{
					roadSurfaceVector.add(surface);
					Collections.sort(roadSurfaceVector);
				}
			}

			if (shape.getSurface() != null)
				getSurfaceComboBox().setSelectedItem(shape.getSurface());
			else
				getSurfaceComboBox().setSelectedIndex(-1);

			this.getGradeSlider().setValue(shape.getGrade());
			this.getStartTangentSlider().setValue(shape.getProfilStartTangent());
			this.getStartTangentLeftSlider().setValue(shape.getProfilStartTangentLeft());
			this.getStartTangentRightSlider().setValue(shape.getProfilStartTangentRight());
			this.getEndTangentSlider().setValue(shape.getProfilEndTangent());
			this.getEndTangentLeftSlider().setValue(shape.getProfilEndTangentLeft());
			this.getEndTangentRightSlider().setValue(shape.getProfilEndTangentRight());
			this.getBankingStartSlider().setValue(shape.getBankingStart());
			this.getBankingEndSlider().setValue(shape.getBankingEnd());
			this.getHeightStartSlider().setValue(shape.getHeightStart());
			this.getHeightStartLeftSlider().setValue(shape.getHeightStartLeft());
			this.getHeightStartRightSlider().setValue(shape.getHeightStartRight());
			this.getHeightEndSlider().setValue(shape.getHeightEnd());
			this.getHeightEndLeftSlider().setValue(shape.getHeightEndLeft());
			this.getHeightEndRightSlider().setValue(shape.getHeightEndRight());
			this.getProfileStepsSlider().setValue(shape.getProfilSteps());
			this.getProfileStepsLengthSlider().setValue(shape.getProfilStepsLength());
			layOutMainWidths();
			if (shape.getProfil() == null || shape.getProfil().isEmpty())
			{
				getProfileButton().setSelected("none");
			}
			else
			{
				getProfileButton().setSelected(shape.getProfil());
			}
			if (shape.getValidProfil(editorFrame).equals("linear"))
			{
				this.getStartTangentSlider().setEnabled(false);
				this.getStartTangentLeftSlider().setEnabled(false);
				this.getStartTangentRightSlider().setEnabled(false);
				this.getEndTangentSlider().setEnabled(false);
				this.getEndTangentLeftSlider().setEnabled(false);
				this.getEndTangentRightSlider().setEnabled(false);
			}
		} catch (Exception e)
		{
			e.printStackTrace();
		}
		this.validate();
		this.repaint();
	}

	public void update()
	{
		keepBarriers();
		try
		{
			view.redrawCircuit();
		} catch (Exception e)
		{
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
		changed();
		dirty = true;
		showSideProblems();
	}

	/** Shows what the game makes differently of the sides as they are now (see SegmentSideProperties.showProblems) */
	private void showSideProblems()
	{
		if (leftPanel != null)
			leftPanel.showProblems();
		if (rightPanel != null)
			rightPanel.showProblems();
	}
	/**
	 * This method initializes rightPanel
	 *
	 * @return gui.segment.SegmentSideProperties
	 */
	private SegmentSideProperties getRightPanel()
	{
		if (rightPanel == null)
		{
			rightPanel = new SegmentSideProperties(this, shape, shape.getRight());
			rightPanel.setTitle("Right");
		}
		return rightPanel;
	}
	/**
	 * This method initializes leftPanel
	 *
	 * @return gui.segment.SegmentSideProperties
	 */
	private SegmentSideProperties getLeftPanel()
	{
		if (leftPanel == null)
		{
			leftPanel = new SegmentSideProperties(this, shape, shape.getLeft());
			leftPanel.setTitle("Left");
		}
		return leftPanel;
	}

	/**
	 *
	 */
	public void sideChanged()
	{
		keepBarriers();
		view.redrawCircuit();
		changed();
		dirty = true;
		showSideProblems();
	}
	/**
	 * This method initializes groupButton
	 *
	 * @return gui.segment.GroupButton
	 */
	private GroupButton getGroupButton()
	{
		if (groupButton == null)
		{
			groupButton = new GroupButton();
			groupButton.setBounds(280, 2, Math.max(70, groupButton.getWidth()), 49);
			groupButton.setParent(this);
		}
		return groupButton;
	}

	public void groupChanged()
	{
		if (filling)
			return;
		String type = getGroupButton().getSelected();
		if (type == null || type.equals(shape.getType()))
			return;
		boolean straight = "str".equals(type), wasStraight = "str".equals(shape.getType());
		if (!straight && !wasStraight)
		{
			// the other way round
			shape.setType(type);
			changed();
			view.redrawCircuit();
			return;
		}
		// another kind: a new segment in its place, with everything both kinds have
		SegmentVector data = editorFrame.getTrackData().getSegments();
		int pos = data.indexOf(shape);
		if (pos < 0)
			return;
		// an edit already made to it is its own undo step, before this one; with
		// none, there's nothing to undo but this
		pendingUndo = null;
		Segment before = shape;
		Segment after = utils.circuit.SegmentKind.to(before, type);
		data.replace(pos, after);
		after.setCount(pos + 1);
		addStep(new utils.undo.UndoReplaceSegment(editorFrame, before, after));
		editorFrame.documentIsModified = true;
		dirty = true;
		editorFrame.getTrackData().calculateSegmentValues(editorFrame);
		if (view.selectedShape == before)
			view.selectedShape = after;
		// the fields for its kind, and its own undo step from here
		setShape(after, false);
		view.redrawCircuit();
	}

	/**
	 * This method initializes profileButton
	 *
	 * @return gui.segment.ProfileButton
	 */
	private ProfileButton getProfileButton()
	{
		if (profileButton == null)
		{
			profileButton = new ProfileButton();
			profileButton.setBounds(getGroupButton().getX() + getGroupButton().getWidth() + 4, 2, Math.max(70, profileButton.getWidth()), 49);
			profileButton.setParent(this);
		}
		return profileButton;
	}

	public void profileChanged()
	{
		if (getProfileButton().getSelected().isEmpty() || getProfileButton().getSelected().equals("none"))
		{
			shape.setProfil("");
		}
		else
		{
			shape.setProfil(getProfileButton().getSelected());
		}

		if (shape.getValidProfil(editorFrame).equals("linear"))
		{
			// a linear profile has no tangents
			shape.setProfilStartTangent(Double.NaN);
			shape.setProfilEndTangent(Double.NaN);
			shape.setProfilStartTangentLeft(Double.NaN);
			shape.setProfilStartTangentRight(Double.NaN);
			shape.setProfilEndTangentLeft(Double.NaN);
			shape.setProfilEndTangentRight(Double.NaN);
			this.getStartTangentSlider().setEnabled(false);
			this.getStartTangentLeftSlider().setEnabled(false);
			this.getStartTangentRightSlider().setEnabled(false);
			this.getEndTangentSlider().setEnabled(false);
			this.getEndTangentLeftSlider().setEnabled(false);
			this.getEndTangentRightSlider().setEnabled(false);
		}
		else
		{
			this.getStartTangentSlider().setEnabled(true);
			this.getStartTangentLeftSlider().setEnabled(true);
			this.getStartTangentRightSlider().setEnabled(true);
			this.getEndTangentSlider().setEnabled(true);
			this.getEndTangentLeftSlider().setEnabled(true);
			this.getEndTangentRightSlider().setEnabled(true);
		}
		changed();
	}

	public void windowClosing(WindowEvent anEvent)
	{
		System.out.println("JDialog is closing");
	}


	/* (non-Javadoc)
	 * @see gui.segment.SliderListener#valueChanged(gui.segment.SegmentSlider)
	 */
	public void sliderChanged(SegmentSlider slider)
	{
		// TODO I don't know if this is the best way to fix this but it works
		if (slider.getMethod() == null || slider.getMethod().isEmpty())
			return;

		Interpreter line = new Interpreter();
		String command = "";

		try
		{
			line.set("shape", shape);

			String method = slider.getMethod();

			if (slider.getIntegerFormat())
			{
				if (slider.getValue() == Integer.MAX_VALUE)
					command = "shape.set" + method + "(Integer.MAX_VALUE)";
				else
					command = "shape.set" + method + "(" + (int) slider.getValue() + ")";
			}
			else
			{
				if (Double.isNaN(slider.getValue()))
					command = "shape.set" + method + "(Double.NaN)";
				else
					command = "shape.set" + method + "(" + slider.getValue() + ")";
			}

			line.eval(command);
			shape = (Segment) line.get("shape");
		} catch (EvalError e)
		{
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
		keepBarriers();
		double length = utils.circuit.SegmentSplitter.drivenLength(editorFrame, shape);
		view.redrawCircuit();
		double newLength = utils.circuit.SegmentSplitter.drivenLength(editorFrame, shape);
		if (length != newLength)
		{
			getLengthSlider().setValue(newLength);
		}
		// (a half width set or cleared changes what the others not set are)
		if (slider.getSection().endsWith(" Width"))
			showMainWidthsUsed();
		changed();
		dirty = true;
	}

	public void checkBoxChanged(SegmentSlider slider)
	{
		if (slider.getSection().equals("Height") && slider.getAttr().equals("Start"))
		{
			if (slider.isCheckBoxSelected())
			{
				shape.setHeightStart(shape.getCalculatedHeightStart());
				slider.setValue(shape.getHeightStart());

				shape.setHeightStartLeft(Double.NaN);
				heightStartLeftSlider.setValue(shape.getHeightStartLeft());

				shape.setHeightStartRight(Double.NaN);
				heightStartRightSlider.setValue(shape.getHeightStartRight());
			}
		}
		else if (slider.getSection().equals("L Height") && slider.getAttr().equals("Start"))
		{
			if (slider.isCheckBoxSelected())
			{
				shape.setHeightStartLeft(shape.getCalculatedHeightStartLeft());
				slider.setValue(shape.getHeightStartLeft());

				shape.setHeightStart(Double.NaN);
				heightStartSlider.setValue(shape.getHeightStart());
			}
		}
		else if (slider.getSection().equals("R Height") && slider.getAttr().equals("Start"))
		{
			if (slider.isCheckBoxSelected())
			{
				shape.setHeightStartRight(shape.getCalculatedHeightStartRight());
				slider.setValue(shape.getHeightStartRight());

				shape.setHeightStart(Double.NaN);
				heightStartSlider.setValue(shape.getHeightStart());
			}
		}
		else if (slider.getSection().equals("Height") && slider.getAttr().equals("End"))
		{
			if (slider.isCheckBoxSelected())
			{
				shape.setHeightEnd(shape.getCalculatedHeightEnd());
				slider.setValue(shape.getHeightEnd());

				shape.setHeightEndLeft(Double.NaN);
				heightEndLeftSlider.setValue(shape.getHeightEndLeft());

				shape.setHeightEndRight(Double.NaN);
				heightEndRightSlider.setValue(shape.getHeightEndRight());
			}
		}
		else if (slider.getSection().equals("L Height") && slider.getAttr().equals("End"))
		{
			if (slider.isCheckBoxSelected())
			{
				shape.setHeightEndLeft(shape.getCalculatedHeightEndLeft());
				slider.setValue(shape.getHeightEndLeft());

				shape.setHeightEnd(Double.NaN);
				heightEndSlider.setValue(shape.getHeightEnd());
			}
		}
		else if (slider.getSection().equals("R Height") && slider.getAttr().equals("End"))
		{
			if (slider.isCheckBoxSelected())
			{
				shape.setHeightEndRight(shape.getCalculatedHeightEndRight());
				slider.setValue(shape.getHeightEndRight());

				shape.setHeightEnd(Double.NaN);
				heightEndSlider.setValue(shape.getHeightEnd());
			}
		}
		else if (slider.getSection().equals("Grade") && slider.getAttr().equals(""))
		{
			if (slider.isCheckBoxSelected())
			{
				shape.setGrade(shape.getCalculatedGrade());
				slider.setValue(shape.getGrade());
			}
		}
		else if (slider.getSection().equals("Banking") && slider.getAttr().equals("Start"))
		{
			if (slider.isCheckBoxSelected())
			{
				shape.setBankingStart(shape.getCalculatedBankingStart());
				slider.setValue(shape.getBankingStart());
			}
		}
		else if (slider.getSection().equals("Banking") && slider.getAttr().equals("End"))
		{
			if (slider.isCheckBoxSelected())
			{
				shape.setBankingEnd(shape.getCalculatedBankingEnd());
				slider.setValue(shape.getBankingEnd());
			}
		}
		else if (slider.getSection().equals("Tangent") && slider.getAttr().equals("Start"))
		{
			if (slider.isCheckBoxSelected())
			{
				shape.setProfilStartTangent(shape.getCalculatedStartTangent());
				slider.setValue(shape.getProfilStartTangent());

				shape.setProfilStartTangentLeft(Double.NaN);
				startTangentLeftSlider.setValue(shape.getProfilStartTangentLeft());

				shape.setProfilStartTangentRight(Double.NaN);
				startTangentRightSlider.setValue(shape.getProfilStartTangentRight());
			}
		}
		else if (slider.getSection().equals("L Tan") && slider.getAttr().equals("Start"))
		{
			if (slider.isCheckBoxSelected())
			{
				shape.setProfilStartTangentLeft(shape.getCalculatedStartTangentLeft());
				slider.setValue(shape.getProfilStartTangentLeft());

				shape.setProfilStartTangent(Double.NaN);
				startTangentSlider.setValue(shape.getProfilStartTangent());
			}
		}
		else if (slider.getSection().equals("R Tan") && slider.getAttr().equals("Start"))
		{
			if (slider.isCheckBoxSelected())
			{
				shape.setProfilStartTangentRight(shape.getCalculatedStartTangentRight());
				slider.setValue(shape.getProfilStartTangentRight());

				shape.setProfilStartTangent(Double.NaN);
				startTangentSlider.setValue(shape.getProfilStartTangent());
			}
		}
		else if (slider.getSection().equals("Tangent") && slider.getAttr().equals("End"))
		{
			if (slider.isCheckBoxSelected())
			{
				shape.setProfilEndTangent(shape.getCalculatedEndTangent());
				slider.setValue(shape.getProfilEndTangent());

				shape.setProfilEndTangentLeft(Double.NaN);
				endTangentLeftSlider.setValue(shape.getProfilEndTangentLeft());

				shape.setProfilEndTangentRight(Double.NaN);
				endTangentRightSlider.setValue(shape.getProfilEndTangentRight());
			}
		}
		else if (slider.getSection().equals("L Tan") && slider.getAttr().equals("End"))
		{
			if (slider.isCheckBoxSelected())
			{
				shape.setProfilEndTangentLeft(shape.getCalculatedEndTangentLeft());
				slider.setValue(shape.getProfilEndTangentLeft());

				shape.setProfilEndTangent(Double.NaN);
				endTangentSlider.setValue(shape.getProfilEndTangent());
			}
		}
		else if (slider.getSection().equals("R Tan") && slider.getAttr().equals("End"))
		{
			if (slider.isCheckBoxSelected())
			{
				shape.setProfilEndTangentRight(shape.getCalculatedEndTangentRight());
				slider.setValue(shape.getProfilEndTangentRight());

				shape.setProfilEndTangent(Double.NaN);
				endTangentSlider.setValue(shape.getProfilEndTangent());
			}
		}
		else if (slider.getSection().equals("Steps") && slider.getAttr().equals("Len"))
		{
			if (slider.isCheckBoxSelected())
			{
				double stepsLength;
				if (shape.hasProfilSteps())
				{
					double length;
					if (!shape.getType().equals("str"))
					{
						Curve curve = (Curve) shape;
						length = curve.getArcRad() * (curve.getRadiusStart() + curve.getValidRadiusEnd()) / 2;
					}
					else
					{
						length = shape.getLength();
					}
					stepsLength = length / shape.getProfilSteps();
				}
				else
				{
					stepsLength = shape.getValidProfilStepsLength(editorFrame);
					if (Double.isNaN(stepsLength))
						stepsLength = MainTrack.DEFAULT_PROFIL_STEPS_LENGTH;
				}
				shape.setProfilStepsLength(stepsLength);
				slider.setValue(shape.getProfilStepsLength());

				shape.setProfilSteps(Integer.MAX_VALUE);
				profilStepsSlider.setValue(shape.getProfilSteps());
			}
		}
		else if (slider.getSection().equals("Steps") && slider.getAttr().equals(""))
		{
			if (slider.isCheckBoxSelected())
			{
				double length;
				if (!shape.getType().equals("str"))
				{
					Curve curve = (Curve) shape;
					length = curve.getArcRad() * (curve.getRadiusStart() + curve.getValidRadiusEnd()) / 2;
				}
				else
				{
					length = shape.getLength();
				}
				// start from the steps the game builds now
				int steps = shape.getValidSteps(editorFrame, length);
				shape.setProfilSteps(steps);
				slider.setValue(shape.getProfilSteps());

				shape.setProfilStepsLength(Double.NaN);
				profilStepsLengthSlider.setValue(shape.getProfilStepsLength());
			}
		}

		// ticking sets the value straight on the segment (and clears the ones it
		// replaces), and the slider then has no new value to report: it is an edit
		// all the same, to undo, save and draw
		if (slider.isCheckBoxSelected())
		{
			view.redrawCircuit();
			changed();
			dirty = true;
		}
	}

	protected void processWindowEvent(WindowEvent e)
	{
		super.processWindowEvent(e);
		if (e.getID() == WindowEvent.WINDOW_CLOSING)
		{
			exit();
			view.segmentParamDialog = null;
		}
		// back from the main window, where the track may have been changed: the
		// locked barriers are kept from where they are now
		else if (e.getID() == WindowEvent.WINDOW_ACTIVATED && !filling && shape != null)
		{
			holdBarriers();
		}
	}

	private void exit()
	{
		editorFrame.getProject().setSegmentEditorX(this.getX());
		editorFrame.getProject().setSegmentEditorY(this.getY());
		editorFrame.getProject().setSegmentEditorWidth(this.getWidth());
		editorFrame.getProject().setSegmentEditorHeight(this.getHeight());
	}
} //  @jve:decl-index=0:visual-constraint="10,10"

