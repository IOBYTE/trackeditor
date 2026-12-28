/*
 *   ImageProperties.java
 *   Created on 27 ??? 2005
 *
 *    The ImageProperties.java is part of TrackEditor-0.3.1.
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

import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;

import gui.EditorFrame;
import utils.Properties;
import utils.MutableDouble;
import utils.MutableString;

/**
 * @author babis
 *
 * TODO To change the template for this generated type comment go to
 * Window - Preferences - Java - Code Style - Code Templates
 */
public final class ImageProperties extends PropertyPanel
{
	private static final long serialVersionUID = 1L;

	private JLabel		pathLabel				= new JLabel();
	private JTextField	pathTextField			= new JTextField();
	private JButton		pathButton				= null;
	private JLabel 		imageScaleLabel			= new JLabel();
	private JTextField	imageScaleTextField		= new JTextField();
	private JLabel 		imageOffsetXLabel		= new JLabel();
	private JTextField	imageOffsetXTextField	= new JTextField();
	private JLabel 		imageOffsetYLabel		= new JLabel();
	private JTextField	imageOffsetYTextField	= new JTextField();
	/** the image's position and scale can't be changed: not dragged in the 2D view, nor in these fields */
	private JCheckBox	lockedCheckBox			= new JCheckBox("Position locked");
	// which parts of the track are drawn over the background image
	private JLabel		showLabel				= new JLabel();
	private JCheckBox	roadCheckBox			= new JCheckBox("Road");
	private JCheckBox	curbCheckBox			= new JCheckBox("Curb");
	private JCheckBox	sideCheckBox			= new JCheckBox("Side");
	private JCheckBox	barrierCheckBox			= new JCheckBox("Barrier");

	// what an empty field means
	private static final String	DEFAULT_SCALE	= "1";
	private static final String	DEFAULT_OFFSET	= "0";

	/**
	 *
	 */
	public ImageProperties(EditorFrame editorFrame)
	{
		super(editorFrame);
		initialize();
	}

	/**
	 *
	 */
	private void initialize()
	{
		setLayout(null);
		setBorder(javax.swing.BorderFactory.createEtchedBorder(javax.swing.border.EtchedBorder.LOWERED));

		addLabel(this, 0, pathLabel, "Path", 80);
		addLabel(this, 1, imageScaleLabel, "Image scale", 80);
		addLabel(this, 2, imageOffsetXLabel, "Image Offset X", 80);
		addLabel(this, 3, imageOffsetYLabel, "Image Offset Y", 80);

		addTextField(this, 0, pathTextField, Properties.getInstance().getImage(), 100, 335);
		// the tool tip says where the image is, or that it isn't found (in red)
		// the editor's own image, not the track's: it can be anywhere
		pathTextField.putClientProperty(FULL_PATH_ALLOWED, Boolean.TRUE);
		showFileFound(pathTextField, "in the track's folder", Properties.getInstance().getPath());
		addTextField(this, 1, imageScaleTextField, Properties.getInstance().getImageScale(), 100, 125);
		addTextField(this, 2, imageOffsetXTextField, Properties.getInstance().getImgOffset().getX(), 100, 125);
		addTextField(this, 3, imageOffsetYTextField, Properties.getInstance().getImgOffset().getY(), 100, 125);

		this.add(getPathButton(), null);

		lockedCheckBox.setSelected(Properties.getInstance().isImageLocked());
		lockedCheckBox.setToolTipText("<html>The image stays where it is: it can't be dragged in the 2D view, and its scale and offsets can't be changed here.<br>"
			+ "Get Background Image locks the image it places, as it's placed where it is on the earth.</html>");
		lockedCheckBox.setBounds(235, 10 + 2 * 27, 150, 23);
		lockedCheckBox.addActionListener(e -> lockFields());
		this.add(lockedCheckBox, null);
		lockFields();

		addLabel(this, 4, showLabel, "Show", 80);
		Properties properties = Properties.getInstance();
		JCheckBox[] shown = { roadCheckBox, curbCheckBox, sideCheckBox, barrierCheckBox };
		boolean[] selected = { properties.isShowRoad(), properties.isShowCurbs(), properties.isShowSides(), properties.isShowBarriers() };
		String[] what = { "the road", "the borders (curbs)", "the sides", "the barriers" };
		for (int i = 0; i < shown.length; i++)
		{
			shown[i].setSelected(selected[i]);
			shown[i].setToolTipText("While the background image is shown, draw " + what[i] + " only when this is checked");
			shown[i].setBounds(100 + i * 80, 10 + 4 * 27, 78, 23);
			this.add(shown[i], null);
		}
	}

	/** The scale and offset fields can't be changed while the position is locked. */
	private void lockFields()
	{
		boolean unlocked = !lockedCheckBox.isSelected();
		imageScaleTextField.setEnabled(unlocked);
		imageOffsetXTextField.setEnabled(unlocked);
		imageOffsetYTextField.setEnabled(unlocked);
	}

	/**
	 * This method initializes pathButton
	 *
	 * @return javax.swing.JButton
	 */
	public JButton getPathButton()
	{
		if (pathButton == null)
		{
			pathButton = new JButton();
			pathButton.setBounds(440, 9, 80, 25);
			pathButton.setText("Browse");
			pathButton.addActionListener(new java.awt.event.ActionListener()
			{
				public void actionPerformed(java.awt.event.ActionEvent e)
				{
					selectPath();
				}
			});
		}
		return pathButton;
	}

	/**
	 *
	 */
	protected void selectPath()
	{
		Path trackPath = Paths.get(Properties.getInstance().getPath());
		Path filename;
		try
		{
			filename = Paths.get(pathTextField.getText());
		}
		catch (InvalidPathException e)
		{
			// a name with characters the file system doesn't allow: start in the track directory
			filename = trackPath.resolve("image.png");
		}
		Boolean old = UIManager.getBoolean("FileChooser.readOnly");  
		UIManager.put("FileChooser.readOnly", Boolean.TRUE);  
		JFileChooser fc = new JFileChooser();
		fc.setSelectedFiles(null);
		fc.setSelectedFile(null);
		fc.rescanCurrentDirectory();
		fc.setApproveButtonMnemonic(0);
		fc.setDialogTitle("Background image file selection");
		fc.setFileHidingEnabled(false);
		fc.setVisible(true);
		// check parent directory
		if (filename.getParent() == null || filename.getParent().toString().equals(trackPath.toString()))
		{
			// use track directory
			fc.setCurrentDirectory(new File(trackPath.toString()));
		}
		else
		{
			// try to use actual directory
			File file = new File(filename.getParent().toString());
			if (file.exists())
			{
				// use file directory
				fc.setCurrentDirectory(file);
			}
			else
			{
				// directory doesn't exist so use track directory
				fc.setCurrentDirectory(new File(trackPath.toString()));
			}
		}
		fc.setAcceptAllFileFilterUsed(false);
		FileNameExtensionFilter filter = new FileNameExtensionFilter("PNG and JPG images", "png", "jpg", "jpeg");
		fc.addChoosableFileFilter(filter);
		int result = fc.showOpenDialog(this);
		UIManager.put("FileChooser.readOnly", old);
		if (result == JFileChooser.APPROVE_OPTION)
		{
			Path selectedFile = Paths.get(fc.getSelectedFile().toString());

			// remove directory if same as track directory
			if (selectedFile.getParent().toString().equals(trackPath.toString()))
			{
				selectedFile = selectedFile.getFileName();
			}

			pathTextField.setText(selectedFile.toString());
			// a JPEG that keeps where it goes (saved from the editor before): its scale and place
			double[] placed = getEditorFrame().backgroundFromImage(fc.getSelectedFile());
			if (placed != null)
			{
				setTextField(imageScaleTextField, placed[0]);
				if (!Double.isNaN(placed[1]))
				{
					setTextField(imageOffsetXTextField, placed[1]);
					setTextField(imageOffsetYTextField, placed[2]);
				}
			}
		}
	}

	private static String orDefault(String text, String value)
	{
		if (text == null || text.trim().isEmpty())
			return value;

		return text.trim();
	}

	/**
	 * Checks that the image scale is greater than 0 (empty means 1).
	 * Otherwise shows the field, tells the user and returns false.
	 */
	public boolean checkScale(java.awt.Component parent, JTabbedPane tabs)
	{
		double scale = getDouble(orDefault(imageScaleTextField.getText(), DEFAULT_SCALE));
		if (scale > 0)
			return true;

		tabs.setSelectedComponent(this);
		JOptionPane.showMessageDialog(parent,
			"Image > Image scale: \"" + imageScaleTextField.getText().trim() + "\" must be greater than 0.\n\n" +
			"Fix it or clear the field to use 1.",
			"Properties", JOptionPane.ERROR_MESSAGE);
		imageScaleTextField.requestFocusInWindow();
		imageScaleTextField.selectAll();
		return false;
	}

	public void exit()
	{
		MutableString stringResult = new MutableString();
		MutableDouble doubleResult = new MutableDouble();
		boolean reload = false;

		Properties properties = Properties.getInstance();
		if (roadCheckBox.isSelected() != properties.isShowRoad() || curbCheckBox.isSelected() != properties.isShowCurbs()
			|| sideCheckBox.isSelected() != properties.isShowSides() || barrierCheckBox.isSelected() != properties.isShowBarriers())
		{
			properties.setShowRoad(roadCheckBox.isSelected());
			properties.setShowCurbs(curbCheckBox.isSelected());
			properties.setShowSides(sideCheckBox.isSelected());
			properties.setShowBarriers(barrierCheckBox.isSelected());
			getEditorFrame().documentIsModified = true;
		}

		if (lockedCheckBox.isSelected() != properties.isImageLocked())
		{
			properties.setImageLocked(lockedCheckBox.isSelected());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(pathTextField.getText(), Properties.getInstance().getImage(), stringResult))
		{
			Properties.getInstance().setImage(stringResult.getValue());
			getEditorFrame().documentIsModified = true;
			reload = true;
		}

		if (isDifferent(orDefault(imageScaleTextField.getText(), DEFAULT_SCALE),
			Properties.getInstance().getImageScale(), doubleResult))
		{
			Properties.getInstance().setImageScale(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
			reload = true;
		}

		if (isDifferent(orDefault(imageOffsetXTextField.getText(), DEFAULT_OFFSET),
			Properties.getInstance().getImgOffset().getX(), doubleResult))
		{
			Properties.getInstance().getImgOffset().setX(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		if (isDifferent(orDefault(imageOffsetYTextField.getText(), DEFAULT_OFFSET),
			Properties.getInstance().getImgOffset().getY(), doubleResult))
		{
			Properties.getInstance().getImgOffset().setY(doubleResult.getValue());
			getEditorFrame().documentIsModified = true;
		}

		// the view loads the image and works out its size from the scale
		if (reload)
			getEditorFrame().getCircuitView().setBackgroundImage(Properties.getInstance().getImage());
	}
}  //  @jve:decl-index=0:visual-constraint="10,10"
