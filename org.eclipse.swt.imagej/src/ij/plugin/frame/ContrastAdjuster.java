package ij.plugin.frame;

import ij.swt.DialogLayout;
import ij.swt.Dockable;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.ColorModel;
import java.awt.image.IndexColorModel;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.PaintEvent;
import org.eclipse.swt.events.PaintListener;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.events.ShellEvent;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

import ij.CompositeImage;
import ij.IJ;
import ij.ImageJ;
import ij.ImagePlus;
import ij.ImageStack;
import ij.Prefs;
import ij.Undo;
import ij.WindowManager;
import ij.gui.GUI;
import ij.gui.GenericDialog;
import ij.gui.ImageWindow;
import ij.gui.Roi;
import ij.gui.StackWindow;
import ij.gui.YesNoCancelDialog;
import ij.measure.Calibration;
import ij.measure.ResultsTable;
import ij.process.ByteProcessor;
import ij.process.ColorProcessor;
import ij.process.DoubleProcessor;
import ij.process.FloatProcessor;
import ij.process.ImageProcessor;
import ij.process.ImageStatistics;
import ij.process.LUT;
import ij.process.ShortProcessor;

/**
 * This plugin implements the Brightness/Contrast, Window/level and Color
 * Balance commands, all in the Image/Adjust sub-menu. It allows the user to
 * interactively adjust the brightness and contrast of the active image. It is
 * multi-threaded to provide a more responsive user interface.
 */
public class ContrastAdjuster extends PlugInDialog implements Runnable, SelectionListener, ItemListener {

	public static final String LOC_KEY = "b&c.loc";
	public static final String[] sixteenBitRanges = {"Automatic", "8-bit (0-255)", "10-bit (0-1023)", "12-bit (0-4095)", "14-bit (0-16383)", "15-bit (0-32767)", "16-bit (0-65535)"};
	static final int AUTO_THRESHOLD = 5000;
	static final String[] channelLabels = {"Red", "Green", "Blue", "Cyan", "Magenta", "Yellow", "All"};
	static final String[] altChannelLabels = {"Channel 1", "Channel 2", "Channel 3", "Channel 4", "Channel 5", "Channel 6", "All"};
	static final String[] greyChannelLabels = {"LUT level"};
	// ColorProcessor.setMinAndMax(min, max, channels): R=4, G=2, B=1 and bitwise or thereof. Thus, 7='all':
	static final int[] channelConstants = {4, 2, 1, 3, 5, 6, 7};
	ContrastPlot plot;
	Thread thread; // background thread that starts the tasks (which run in the user interface thread)
	private static ContrastAdjuster instance;
	int sliderRange = 256;
	org.eclipse.swt.widgets.Composite panel, tPanel;
	org.eclipse.swt.widgets.Button autoB, resetB, setB, applyB;
	ImageJ ij;
	double min, max;
	double defaultMin, defaultMax;
	int contrast, brightness;
	org.eclipse.swt.widgets.Slider minSlider, maxSlider, contrastSlider,
			brightnessSlider;
	org.eclipse.swt.widgets.Label minLabel, maxLabel, windowLabel, levelLabel;
	static final int SETUP = 0, // tasks (array indices in taskPending), in order of priority: setup first
			RESET = 1, AUTO = 2, SET = 3, APPLY = 4, // then buttons
			MIN = 5, MAX = 6, BRIGHTNESS = 7, CONTRAST = 8; // task indices of sliders
	static final int FIRST_SLIDER = MIN;
	private final boolean[] taskPending = new boolean[9]; // any changes must be synchronized by 'this'
	private volatile boolean done; // stops background thread upon close()
	int autoThreshold;
	GridBagLayout gridbag;
	GridBagConstraints c;
	int y = 0;
	boolean windowLevel, balance;
	/* Created when the dialog is built and disposed with the shell (see run())! */
	org.eclipse.swt.graphics.Font monoFont;
	org.eclipse.swt.graphics.Font sanFont = IJ.font10;
	int channels = 7; // RGB
	org.eclipse.swt.widgets.Combo choice;
	org.eclipse.swt.widgets.Button logHistCheckbox;
	boolean isLogHist = false;
	private String blankLabel8 = "--------";
	private String blankLabel12 = "------------";
	private double scale = Prefs.getGuiScale();
	private int digits;
	private java.util.WeakHashMap<ImageProcessor, Integer> rgbPixelsHashes = // per RGB image: hashCode of the pixels
			new java.util.WeakHashMap<ImageProcessor, Integer>(); // as last set by the ContrastAdjuster
	private int currentImageID; // ID of the image for which setup was done last
	private volatile boolean newRGBChannel; // Color Balance: other channel selected, make RGB adjustments so far permanent
	protected Shell thisShell;
	protected Color color;

	public ContrastAdjuster() {

		super("B&C");
	}

	public Shell getShell() {

		return shell;
	}

	public void run(String arg) {

		Display.getDefault().syncExec(() -> {
			windowLevel = arg.equals("wl");
			balance = arg.equals("balance");
			if(windowLevel)
				setTitle("W&L");
			else if(balance) {
				setTitle("Color");
				channels = 4;
			}
			if(instance != null) {
				if(!instance.getTitle().equals(getTitle())) {
					ContrastAdjuster ca = instance;
					Prefs.saveLocation(LOC_KEY, ca.shell.getLocation());
					ca.close();
				} else {
					/* Not a hidden shell (a window shown in a view of an embedding application) */
					if(instance.shell.isVisible())
						instance.shell.setActive();
					/* Already open: this instance is not used (see below)! */
					shell.dispose();
					return;
				}
			}
			instance = ContrastAdjuster.this;
			monoFont = new org.eclipse.swt.graphics.Font(Display.getDefault(), new FontData("Monospaced", 8, SWT.NORMAL));
			shell.addDisposeListener(_ -> monoFont.dispose());
			IJ.register(ContrastAdjuster.class);
			WindowManager.addWindow(ContrastAdjuster.this);
			ij = IJ.getInstance();
			shell.setLayout(new org.eclipse.swt.layout.GridLayout(1, true));
			plot = new ContrastPlot(shell);
			GridData layoutData = new GridData(SWT.FILL, SWT.FILL, true, true, 1, 1);
			plot.setLayoutData(layoutData);
			// add(plot);
			plot.addKeyListener(ij);
			// min and max labels
			if(!windowLevel) {
				panel = new org.eclipse.swt.widgets.Composite(shell, SWT.NONE);
				panel.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false, 1, 1));
				panel.setLayout(new org.eclipse.swt.layout.GridLayout(2, true));
				minLabel = new org.eclipse.swt.widgets.Label(panel, SWT.NONE);
				minLabel.setLayoutData(new GridData(SWT.LEFT, SWT.FILL, true, false, 1, 1));
				// minLabel.setLayoutData("WEST");
				minLabel.setText(blankLabel8);
				minLabel.setFont(monoFont);
				if(IJ.debugMode)
					minLabel.setBackground(Display.getDefault().getSystemColor(SWT.COLOR_YELLOW));
				maxLabel = new org.eclipse.swt.widgets.Label(panel, SWT.NONE);
				maxLabel.setLayoutData(new GridData(SWT.RIGHT, SWT.FILL, true, false, 1, 1));
				maxLabel.setFont(monoFont);
				maxLabel.setText(blankLabel8);
				if(IJ.debugMode)
					maxLabel.setBackground(Display.getDefault().getSystemColor(SWT.COLOR_YELLOW));
				blankLabel8 = "        ";
			}
			logHistCheckbox = new org.eclipse.swt.widgets.Button(shell, SWT.CHECK);
			logHistCheckbox.setLayoutData(new GridData(SWT.LEFT, SWT.FILL, false, false, 1, 1));
			logHistCheckbox.setSelection(isLogHist);
			logHistCheckbox.setText("Log scale");
			logHistCheckbox.addSelectionListener(ContrastAdjuster.this);
			logHistCheckbox.addKeyListener(ij);
			// min slider
			if(!windowLevel) {
				minSlider = new org.eclipse.swt.widgets.Slider(shell, SWT.HORIZONTAL);
				minSlider.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false, 1, 1));
				minSlider.setValues(sliderRange / 2, 0, sliderRange, 1, 1, 1);
				minSlider.addSelectionListener(ContrastAdjuster.this);
				minSlider.addKeyListener(ij);
				addLabel("Minimum", null);
			}
			// max slider
			if(!windowLevel) {
				maxSlider = new org.eclipse.swt.widgets.Slider(shell, SWT.HORIZONTAL);
				maxSlider.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false, 1, 1));
				maxSlider.setValues(sliderRange / 2, 0, sliderRange, 1, 1, 1);
				maxSlider.addSelectionListener(ContrastAdjuster.this);
				maxSlider.addKeyListener(ij);
				addLabel("Maximum", null);
			}
			// brightness slider
			brightnessSlider = new org.eclipse.swt.widgets.Slider(shell, SWT.HORIZONTAL);
			brightnessSlider.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false, 1, 1));
			brightnessSlider.setValues(sliderRange / 2, 0, sliderRange, 1, 1, 1);
			brightnessSlider.addSelectionListener(ContrastAdjuster.this);
			brightnessSlider.addKeyListener(ij);
			if(windowLevel) {
				org.eclipse.swt.widgets.Label label = new org.eclipse.swt.widgets.Label(shell, SWT.NONE);
				label.setLayoutData(layoutData);
				label.setText(blankLabel12);
				addLabel("Level: ", levelLabel = label);
			} else
				addLabel("Brightness", null);
			// contrast slider
			if(!balance) {
				contrastSlider = new org.eclipse.swt.widgets.Slider(shell, SWT.HORIZONTAL);
				contrastSlider.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false, 1, 1));
				contrastSlider.setValues(sliderRange / 2, 0, sliderRange, 1, 1, 1);
				contrastSlider.addSelectionListener(ContrastAdjuster.this);
				contrastSlider.addKeyListener(ij);
				if(windowLevel) {
					windowLabel = new org.eclipse.swt.widgets.Label(shell, SWT.NONE);
					windowLabel.setLayoutData(layoutData);
					windowLabel.setText(blankLabel12);
					addLabel("Window: ", windowLabel);
				} else
					addLabel("Contrast", null);
			}
			// color channel popup menu
			if(balance) {
				choice = new org.eclipse.swt.widgets.Combo(shell, SWT.DROP_DOWN | SWT.READ_ONLY);
				choice.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false, 1, 1));
				addBalanceChoices();
				choice.addSelectionListener(ContrastAdjuster.this);
			}
			int trim = IJ.isMacOSX() ? 20 : 0;
			panel = new org.eclipse.swt.widgets.Composite(shell, SWT.NONE);
			panel.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false, 1, 1));
			panel.setLayout(new org.eclipse.swt.layout.GridLayout(2, true));
			autoB = new org.eclipse.swt.widgets.Button(panel, SWT.NONE);
			autoB.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false, 1, 1));
			autoB.setText("Auto");
			autoB.addSelectionListener(ContrastAdjuster.this);
			autoB.addKeyListener(ij);
			resetB = new org.eclipse.swt.widgets.Button(panel, SWT.NONE);
			resetB.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false, 1, 1));
			resetB.setText("Reset");
			resetB.addSelectionListener(ContrastAdjuster.this);
			resetB.addKeyListener(ij);
			setB = new org.eclipse.swt.widgets.Button(panel, SWT.NONE);
			setB.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false, 1, 1));
			setB.setText("Set");
			setB.addSelectionListener(ContrastAdjuster.this);
			setB.addKeyListener(ij);
			applyB = new org.eclipse.swt.widgets.Button(panel, SWT.NONE);
			applyB.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false, 1, 1));
			applyB.setText("Apply");
			applyB.addSelectionListener(ContrastAdjuster.this);
			applyB.addKeyListener(ij);
			shell.addKeyListener(ij); // ImageJ handles keyboard shortcuts
			shell.layout();
			Point loc = Prefs.getLocation(LOC_KEY);
			if(loc != null)
				shell.setLocation(loc.x, loc.y);
			else
				GUI.centerOnImageJScreen(shell);
			shell.setSize(200, 500);
			shell.pack();
			/* Changed for SWT: a larger window enlarges the plot, not smaller than its content */
			DialogLayout.growPlots(shell, plot);
			/* Changed for SWT: an embedding application may show the window in a view */
			if(balance)
				Dockable.mark(shell, "Color Balance", "Color Balance...");
			else if(windowLevel)
				Dockable.mark(shell, "Window/Level", "Window/Level...");
			else
				Dockable.mark(shell, "Brightness/Contrast", "Brightness/Contrast...");
			shell.setVisible(true);
		});
		if(shell.isDisposed())
			return;
		thread = new Thread(this, "ContrastAdjuster");
		// thread.setPriority(thread.getPriority()-1);
		thread.start();
		requestSetup();
	}

	void addBalanceChoices() {

		ImagePlus imp = WindowManager.getCurrentImage();
		if(imp != null && imp.isComposite()) {
			for(int i = 0; i < altChannelLabels.length; i++)
				choice.add(altChannelLabels[i]);
		} else if(imp != null && ((imp.getType() == ImagePlus.GRAY8) || (imp.getType() == ImagePlus.GRAY16) || (imp.getType() == ImagePlus.GRAY32) || (imp.getType() == ImagePlus.GRAY64))) {
			for(int i = 0; i < greyChannelLabels.length; i++)
				choice.add(greyChannelLabels[i]);
		} else {
			for(int i = 0; i < channelLabels.length; i++)
				choice.add(channelLabels[i]);
		}
	}

	void addLabel(String text, org.eclipse.swt.widgets.Label label2) {

		if(label2 == null && IJ.isMacOSX())
			text += "    ";
		org.eclipse.swt.widgets.Label label = new org.eclipse.swt.widgets.Label(shell, SWT.NONE);
		label.setLayoutData(new GridData(SWT.LEFT, SWT.FILL, true, true, 1, 1));
		label.setFont(sanFont);
		label.setText(text);
		if(label2 != null) {
			label2.setFont(monoFont);
			label2.setLayoutData(new GridData(SWT.LEFT, SWT.FILL, true, true, 1, 1));
			label2.setText(text);
		}
	}

	/** Slider callback */
	public synchronized void adjustmentValueChanged(SelectionEvent e) {

		Object source = e.getSource();
		if(source == null)
			return;
		if(source == minSlider)
			taskPending[MIN] = true;
		else if(source == maxSlider)
			taskPending[MAX] = true;
		else if(source == contrastSlider)
			taskPending[CONTRAST] = true;
		else if(source == brightnessSlider)
			taskPending[BRIGHTNESS] = true;
		notify();
	}

	@Override
	public void widgetSelected(SelectionEvent e) {

		if(e.widget instanceof org.eclipse.swt.widgets.Slider) {
			adjustmentValueChanged(e);
		} else if(e.widget instanceof org.eclipse.swt.widgets.Combo) {
			itemStateChanged(e);
		} else if(e.widget instanceof org.eclipse.swt.widgets.Button) {
			org.eclipse.swt.widgets.Button button = (org.eclipse.swt.widgets.Button)e.widget;
			int style = button.getStyle();
			if((style & SWT.CHECK) != 0) {
				itemStateChanged(e);
			} else {
				actionPerformed(e);
			}
		}
	}

	/** Button callback */
	public synchronized void actionPerformed(SelectionEvent e) {

		Object source = e.getSource();
		if(source == null)
			return;
		// remove any pending (previously requested) tasks from slider adjustments
		taskPending[MIN] = taskPending[MAX] = taskPending[BRIGHTNESS] = taskPending[CONTRAST] = false;
		if(source == resetB)
			taskPending[RESET] = true;
		else if(source == autoB)
			taskPending[AUTO] = true;
		else if(source == setB)
			taskPending[SET] = true;
		else if(source == applyB)
			taskPending[APPLY] = true;
		notify();
	}

	/**
	 * Choice callback. The position of the image is set without the monitor of this
	 * object (requestSetup() is also called with the monitor of the image)
	 */
	public void itemStateChanged(SelectionEvent e) {

		Object source = e.getSource();
		if(source == logHistCheckbox) {
			isLogHist = logHistCheckbox.getSelection();
			// IJ.log("log state changed");
			requestSetup();
		} else { // the other possible source is the color/channels choice
			int index = choice.getSelectionIndex();
			if(index < 0)
				return;
			channels = channelConstants[index];
			ImagePlus imp = WindowManager.getCurrentImage();
			if(imp != null) {
				if(imp.isComposite()) {
					if(imp.isLockedByAnotherThread()) { // e.g. by a filter: no channel change
						IJ.beep();
						IJ.showStatus("Image is locked");
						int channel = imp.getChannel(); // choice back to the current channel
						if(channel >= 1 && channel <= choice.getItemCount() && channel <= channelConstants.length) {
							choice.select(channel - 1);
							channels = channelConstants[channel - 1];
						}
					} else if(index + 1 <= imp.getNChannels())
						imp.setPosition(index + 1, imp.getSlice(), imp.getFrame());
					else {
						choice.select(channelLabels.length - 1);
						channels = 7; // 'all' channels/colors
					}
				} else { // not composite, i.e. RGB
					synchronized(this) {
						newRGBChannel = true; // keep adjustments of previous channel (handled by doTask)
						taskPending[RESET] = true; // Then reset sliders for the new channel
						notify();
					}
				}
			}
		}
	}

	/**
	 * Requests a setup by the background thread (e.g. if the image may have
	 * changed). The background thread then starts setup(). Doesn't wait (it may be
	 * called with the monitor of the image).
	 */
	private synchronized void requestSetup() {

		taskPending[SETUP] = true;
		notify();
	}

	/**
	 * Called on requestSetup(), always does a full setup since there is no quicker
	 * way to check whether the image or its data have changed
	 */
	void setup(ImagePlus imp) {

		if(isRGB(imp) && imp.isLocked())
			return;
		ImageProcessor ip = imp.getProcessor();
		if(ip == null)
			return; // if imp was asynchronously closed and flushed
		Roi roi = imp.getRoi();
		if(roi != null)
			roi.endPaste();
		// Range and statistics for histogram
		// RGB: setup does not modify the pixels or snapshot (keeps Undo, e.g. of
		// 'Apply');
		// a new RGB image gets our own snapshot only when adjusting it (doTask)
		double min2 = imp.getDisplayRangeMin();
		double max2 = imp.getDisplayRangeMax();
		boolean newRGBImage = isRGB(imp) && !hasOwnRGBSnapshot(ip);
		if(newRGBImage) { // RGB image that we have not worked on before: min-max range is 0-255
			min2 = 0.0;
			max2 = 255.0;
		}
		int bitDepth = imp.getBitDepth();
		int range16 = bitDepth == 16 && !imp.getCalibration().isSigned16Bit() ? ImagePlus.getDefault16bitRange() : 0; // 'Unsigned 16-bit range' setting, 0 = automatic
		if(range16 > 0) { // same defaultMin&Max as reset(imp) would obtain via imp.resetDisplayRange()
			defaultMin = 0; // ... if imp.setDefaultDisplayRange(min, max) has not been called
			defaultMax = (1 << range16) - 1;
		} else if(bitDepth == 16 || bitDepth == 32 || bitDepth == 64) {
			ImageStatistics stats = getRawStatistics(imp, /* useRoi= */false); // whole image
			if(stats == null)
				return; // image asynchronously closed
			defaultMin = stats.min;
			defaultMax = stats.max;
			avoidZeroDefaultRange(bitDepth);
		} else {
			defaultMin = 0;
			defaultMax = 255;
		}
		if(!isRGB(imp) && imp.getDisplayRangeMin() == min2 && imp.getDisplayRangeMax() == max2) // RGB: pixels are already as displayed, do not modify them
			setMinAndMax(imp, min2, max2); // (not if another thread, e.g. a macro, has set a new range meanwhile)
		if(imp.getProcessor() == null)
			return; // image asynchronously closed
		min = newRGBImage ? min2 : imp.getDisplayRangeMin();
		max = newRGBImage ? max2 : imp.getDisplayRangeMax();
		plot.defaultMin = defaultMin;
		plot.defaultMax = defaultMax;
		int valueRange = (int)(defaultMax - defaultMin);
		int newSliderRange = valueRange;
		if(newSliderRange > 640 && newSliderRange < 1280)
			newSliderRange /= 2;
		else if(newSliderRange >= 1280)
			newSliderRange /= 5;
		if(newSliderRange < 256)
			newSliderRange = 256;
		if(newSliderRange > 1024)
			newSliderRange = 1024;
		double displayRange = max - min;
		if(valueRange >= 1280 && valueRange != 0 && displayRange / valueRange < 0.25)
			newSliderRange *= 1.6666;
		if(newSliderRange != sliderRange) {
			sliderRange = newSliderRange;
			updateScrollBars(null, true);
		} else
			updateScrollBars(null, false);
		if(balance) {
			if(imp.isComposite()) {
				int channel = imp.getChannel();
				if(channel <= 4) {
					choice.removeAll();
					addBalanceChoices();
					choice.select(channel - 1);
					channels = channelConstants[channel - 1];
				}
				if(!choice.getItem(0).equals("Channel 1")) { // if the choice is wrong
					choice.removeAll();
					addBalanceChoices();
				}
			} else if((imp.getType() == ImagePlus.GRAY8) || (imp.getType() == ImagePlus.GRAY16) || (imp.getType() == ImagePlus.GRAY32) || (imp.getType() == ImagePlus.GRAY64)) { // grey image
				if(!choice.getItem(0).equals("LUT level")) { // if the choice is wrong
					choice.removeAll();
					addBalanceChoices();
					/* An SWT Combo has no selection then (an AWT Choice selects the first item) */
					choice.select(0);
				}
			} else { // RGB, not composite
				if(!choice.getItem(0).equals("Red")) { // if the choice is wrong
					choice.removeAll();
					addBalanceChoices();
				}
				if(choice.getSelectionIndex() < 0)
					choice.select(0);
				channels = channelConstants[choice.getSelectionIndex()]; // may be wrong after a composite image
			}
		}
		if(isRGB(imp))
			rememberRGBPixels(ip); // pixels may have changed in setMinAndMax
		plotHistogram(imp);
		autoThreshold = 0;
		currentImageID = imp.getID();
		updatePlot();
		updateLabels(imp);
		imp.updateAndDraw();
		if(imp.isComposite())
			IJ.setKeyUp(KeyEvent.VK_SHIFT); // shift is for "all channels" in composite images
	}

	/**
	 * If all pixel values of a 16/32/64-bit image are the same (except NaNs), widens
	 * defaultMin...defaultMax interval so that sliders and histogram plot work
	 * correctly and that pixel value is displayed with a mid color
	 */
	void avoidZeroDefaultRange(int bitDepth) {

		if(defaultMin == defaultMax) { // false for NaN
			double delta = Math.max(1.0, Math.abs(defaultMin) * 1e-6); // delta=1.0 might be below double resolution for huge values
			defaultMin -= delta;
			defaultMax += delta;
			if(bitDepth == 16) { // not mid color if min or max of 16-bit range
				if(defaultMin < 0)
					defaultMin = 0;
				if(defaultMax > 65535)
					defaultMax = 65535;
			}
		}
	}

	void setMinAndMax(ImagePlus imp, double min, double max) {

		boolean rgb = imp.getType() == ImagePlus.COLOR_RGB;
		if(imp.getProcessor() == null)
			return; // image asynchronously closed
		if(channels != 7 && rgb)
			imp.setDisplayRange(min, max, channels);
		else
			imp.setDisplayRange(min, max);
	}

	void updatePlot() {

		plot.min = min;
		plot.max = max;
		plot.repaint();
	}

	void updateLabels(ImagePlus imp) {

		if(imp.getProcessor() == null)
			return; // image asynchronously closed
		double min = imp.getDisplayRangeMin();
		double max = imp.getDisplayRangeMax();
		int type = imp.getType();
		Calibration cal = imp.getCalibration();
		boolean realValue = type == ImagePlus.GRAY32 || type == ImagePlus.GRAY64;
		if(cal.calibrated()) {
			min = cal.getCValue((int)min);
			max = cal.getCValue((int)max);
			realValue = true;
		}
		digits = realValue ? 4 : 0;
		if(realValue) {
			double s = min < 0 || max < 0 ? 0.1 : 1.0;
			double amin = Math.abs(min);
			double amax = Math.abs(max);
			if(amin > 99.0 * s || amax > 99.0 * s)
				digits = 3;
			if(amin > 999.0 * s || amax > 999.0 * s)
				digits = 2;
			if(amin > 9999.0 * s || amax > 9999.0 * s)
				digits = 1;
			if(amin > 99999.0 * s || amax > 99999.0 * s)
				digits = 0;
			if(amin > 9999999.0 * s || amax > 9999999.0 * s)
				digits = -2;
			if((amin > 0 && amin < 0.001) || (amax > 0 && amax < 0.001))
				digits = -2;
		}
		if(windowLevel) {
			double window = max - min;
			double level = min + (window) / 2.0;
			windowLabel.setText(ResultsTable.d2s(window, digits));
			levelLabel.setText(ResultsTable.d2s(level, digits));
		} else {
			String minString = IJ.d2s(min, min == 0.0 ? 0 : digits) + blankLabel8;
			minLabel.setText(minString.substring(0, blankLabel8.length()));
			String maxString = blankLabel8 + IJ.d2s(max, digits);
			maxString = maxString.substring(maxString.length() - blankLabel8.length(), maxString.length());
			maxLabel.setText(maxString);
		}
	}

	void updateScrollBars(org.eclipse.swt.widgets.Slider sb, boolean newRange) {

		if(sb == null || sb != contrastSlider) {
			double mid = sliderRange / 2;
			double c = ((defaultMax - defaultMin) / (max - min)) * mid;
			if(c > mid)
				c = sliderRange - ((max - min) / (defaultMax - defaultMin)) * mid;
			contrast = (int)c;
			if(contrastSlider != null) {
				if(newRange)
					contrastSlider.setValues(contrast, 0, sliderRange, 1, 1, 1);
				else {
					contrastSlider.setSelection(contrast);
				}
			}
		}
		if(sb == null || sb != brightnessSlider) {
			double level = min + (max - min) / 2.0;
			double normalizedLevel = 1.0 - (level - defaultMin) / (defaultMax - defaultMin);
			brightness = (int)(normalizedLevel * sliderRange);
			if(newRange)
				brightnessSlider.setValues(brightness, 0, sliderRange, 1, 1, 1);
			else
				brightnessSlider.setSelection(brightness);
		}
		if(minSlider != null && (sb == null || sb != minSlider)) {
			if(newRange)
				minSlider.setValues(scaleDown(min), 0, sliderRange, 1, 1, 1);
			else
				minSlider.setSelection(scaleDown(min));
		}
		if(maxSlider != null && (sb == null || sb != maxSlider)) {
			if(newRange)
				maxSlider.setValues(scaleDown(max), 0, sliderRange, 1, 1, 1);
			else
				maxSlider.setSelection(scaleDown(max));
		}
	}

	/** Converts image pixel value to slider value */
	int scaleDown(double v) {

		if(v < defaultMin)
			v = defaultMin;
		if(v > defaultMax)
			v = defaultMax;
		return (int)((v - defaultMin) * (sliderRange - 1.0) / (defaultMax - defaultMin));
	}

	/** Restore image outside non-rectangular roi. */
	/** 'Min' slider moved */
	void adjustMin(ImagePlus imp, ImageProcessor ip, double minvalue) {

		min = defaultMin + minvalue * (defaultMax - defaultMin) / (sliderRange - 1.0);
		if(max > defaultMax)
			max = defaultMax;
		if(min > max)
			max = min;
		setMinAndMax(imp, min, max);
		if(min == max)
			setThreshold(ip);
		if(isRGB(imp))
			restoreOutsideMask(imp, ip);
		updateScrollBars(minSlider, false);
	}

	/** 'Max' slider moved */
	void adjustMax(ImagePlus imp, ImageProcessor ip, double maxvalue) {

		max = defaultMin + maxvalue * (defaultMax - defaultMin) / (sliderRange - 1.0);
		// IJ.log("adjustMax: "+maxvalue+" "+max);
		if(min < defaultMin)
			min = defaultMin;
		if(max < min)
			min = max;
		setMinAndMax(imp, min, max);
		if(min == max)
			setThreshold(ip);
		if(isRGB(imp))
			restoreOutsideMask(imp, ip);
		updateScrollBars(maxSlider, false);
	}

	/** 'Brightness' slider moved ('Level' in W/L mode) */
	void adjustBrightness(ImagePlus imp, ImageProcessor ip, double bvalue) {

		double center = defaultMin + (defaultMax - defaultMin) * ((sliderRange - bvalue) / sliderRange);
		double width = max - min;
		min = center - width / 2.0;
		max = center + width / 2.0;
		setMinAndMax(imp, min, max);
		if(min == max)
			setThreshold(ip);
		if(isRGB(imp))
			restoreOutsideMask(imp, ip);
		updateScrollBars(brightnessSlider, false);
	}

	/** 'Contrast' slider moved ('Window' in W/L mode) */
	void adjustContrast(ImagePlus imp, ImageProcessor ip, int cvalue) {

		double slope;
		double center = min + (max - min) / 2.0;
		double range = defaultMax - defaultMin;
		double mid = sliderRange / 2;
		if(cvalue <= mid)
			slope = cvalue / mid;
		else
			slope = mid / (sliderRange - cvalue);
		if(slope > 0.0) {
			min = center - (0.5 * range) / slope;
			max = center + (0.5 * range) / slope;
		}
		setMinAndMax(imp, min, max);
		if(isRGB(imp))
			restoreOutsideMask(imp, ip);
		updateScrollBars(contrastSlider, false);
	}

	/**
	 * Reset display range. When called after Reset button pressed,
	 * 'fromResetButton' should be true for macro recording.
	 */
	void reset(ImagePlus imp, ImageProcessor ip, boolean fromResetButton) {

		if(isRGB(imp))
			ip.reset();
		int bitDepth = imp.getBitDepth();
		if((bitDepth == 16 || bitDepth == 32 || bitDepth == 64) && imp.getProcessor() != null) {
			imp.resetDisplayRange();
			defaultMin = imp.getDisplayRangeMin();
			defaultMax = imp.getDisplayRangeMax();
			avoidZeroDefaultRange(bitDepth);
			plot.defaultMin = defaultMin;
			plot.defaultMax = defaultMax;
		}
		min = defaultMin;
		max = defaultMax;
		setMinAndMax(imp, min, max);
		updateScrollBars(null, false);
		autoThreshold = 0;
		if(fromResetButton && IJ.recording()) {
			if(Recorder.scriptMode())
				Recorder.recordCall("IJ.resetMinAndMax(imp);");
			else
				Recorder.record("resetMinAndMax");
		}
		// when invoked by Reset button, doTask refreshes histogram thereafter
	}

	/**
	 * For RGB images: If the pixels were modified by another operation (or there is
	 * no snapshot of the ContrastAdjuster yet), takes the current pixels as the new
	 * unadjusted image
	 */
	private void ensureOwnRGBSnapshot(ImageProcessor ip) {

		if(!(ip instanceof ColorProcessor) || hasOwnRGBSnapshot(ip))
			return; // not RGB or we have a ContrastAdjuster snapshot
		Undo.reset(); // the undo snapshot will be overwritten
		if(ip.getPixels() == null)
			return;
		ip.snapshot();
		((ColorProcessor)ip).caSnapshot(true);
		ip.setMinAndMax(0, 255); // pixels remain as they are
		min = 0;
		max = 255;
	}

	/**
	 * Returns whether the image is a 24-bit RGB image that needs special treatment
	 * because brightness/contrast/balance adjustment is done by modifying the image
	 * data.
	 */
	private static boolean isRGB(ImagePlus imp) {

		return imp != null && imp.getType() == ImagePlus.COLOR_RGB;
	}

	/**
	 * Whether the snapshot of an RGB image holds the unadjusted pixels, i.e.,
	 * whether the pixels were modified only by the ContrastAdjuster since it has
	 * taken the snapshot
	 */
	private boolean hasOwnRGBSnapshot(ImageProcessor ip) {

		if(!(ip instanceof ColorProcessor && ((ColorProcessor)ip).caSnapshot() && ip.getSnapshotPixels() != null))
			return false;
		Object pixels = ip.getPixels();
		Integer hash = rgbPixelsHashes.get(ip);
		if(hash == null)
			return false;
		return pixels != null && java.util.Arrays.hashCode((int[])pixels) == hash.intValue();
	}

	/**
	 * Remembers the RGB pixels as set by the ContrastAdjuster (for detecting
	 * modifications by others)
	 */
	private void rememberRGBPixels(ImageProcessor ip) {

		if(ip instanceof ColorProcessor) {
			Object pixels = ip.getPixels();
			if(pixels == null)
				return;
			rgbPixelsHashes.put(ip, Integer.valueOf(java.util.Arrays.hashCode((int[])pixels)));
		}
	}

	/**
	 * Restores the pixels within the roi's bounding rectangle that are outside the
	 * mask, i.e. not contained in the (non-rectangular) roi. Here, used for RGB
	 * images only
	 */
	void restoreOutsideMask(ImagePlus imp, ImageProcessor ip) {

		Roi roi = imp.getRoi();
		if(roi == null || !roi.isArea())
			return; // line & point selections: whole image modified, no masking
		ImageProcessor mask = imp.getMask();
		if(mask != null) {
			Rectangle r = ip.getRoi();
			if(mask.getWidth() != r.width || mask.getHeight() != r.height) {
				ip.setRoi(imp.getRoi());
				mask = ip.getMask();
			}
			ip.reset(mask);
		}
	}

	/**
	 * Returns a new ImageProcessor that uses the same pixels array as the given one,
	 * but has its own roi and mask. Other threads that use the image's processor
	 * (e.g. via ImagePlus.getProcessor, which sets its roi) then cannot interfere.
	 * May return null if the image was asynchronously closed
	 */
	static ImageProcessor getPixelsProcessor(ImageProcessor ip) {

		int w = ip.getWidth(), h = ip.getHeight();
		Object pixels = ip.getPixels();
		if(pixels instanceof byte[])
			return new ByteProcessor(w, h, (byte[])pixels, ip.getColorModel());
		else if(pixels instanceof short[])
			return new ShortProcessor(w, h, (short[])pixels, ip.getColorModel());
		else if(pixels instanceof float[])
			return new FloatProcessor(w, h, (float[])pixels, ip.getColorModel());
		else if(pixels instanceof double[])
			return new DoubleProcessor(w, h, (double[])pixels, ip.getColorModel());
		else if(pixels instanceof int[])
			return new ColorProcessor(w, h, (int[])pixels);
		else
			return null; // pixels = null, image asynchronously closed
	}

	/**
	 * Raw (uncalibrated) statistics of the area roi (whole image if roi is null or
	 * not an area). 'ip2' must not be the image's processor (see
	 * getPixelsProcessor), its roi and histogram range are modified by this method.
	 * hMin, hMax: histogram range; 0, 0 for min-max of the pixel values
	 */
	static ImageStatistics getRawStatistics(ImageProcessor ip2, Roi roi, double hMin, double hMax) {

		if(roi != null && roi.isArea()) // not for single-Point rois, in agreement with rawStatistics in ImageJ 1.54u
			ip2.setRoi(roi);
		ip2.setHistogramRange(hMin, hMax);
		return ImageStatistics.getStatistics(ip2, ImageStatistics.AREA + ImageStatistics.MEAN + ImageStatistics.MODE + ImageStatistics.MIN_MAX, null);
	}

	/**
	 * Raw (uncalibrated) statistics of the image, or of its area roi if 'useRoi' is
	 * true. Does not modify the roi or mask of the image's processor (thread-safe,
	 * see getPixelsProcessor). May return null if the image was asynchronously
	 * closed
	 */
	static ImageStatistics getRawStatistics(ImagePlus imp, boolean useRoi) {

		ImageProcessor ip = imp.getProcessor();
		if(ip == null)
			return null;
		ImageProcessor ip2 = getPixelsProcessor(ip);
		if(ip2 == null)
			return null;
		return getRawStatistics(ip2, useRoi ? imp.getRoi() : null, 0, 0);
	}

	/**
	 * Statistics of an RGB image, or of its area roi if 'useRoi' is true, with the
	 * histogram being the sum of the histograms of the channels selected by
	 * 'channels' (4=red, 2=green, 1=blue). Only histogram, longPixelCount,
	 * pixelCount, maxCount, mode, min, max and the histogram range are set. Does
	 * not modify the roi or mask of the image's processor (thread-safe, see
	 * getPixelsProcessor). May return null if the image was asynchronously closed
	 */
	static ImageStatistics getRGBStatistics(ImagePlus imp, int channels, boolean useRoi) {

		ImageProcessor ip = imp.getProcessor();
		if(ip == null)
			return null;
		int[] pixels = (int[])ip.getPixels();
		if(pixels == null)
			return null; // image asynchronously closed
		int width = ip.getWidth(), height = ip.getHeight();
		Rectangle r = new Rectangle(0, 0, width, height);
		byte[] maskPixels = null;
		Roi roi = useRoi ? imp.getRoi() : null;
		if(roi != null && roi.isArea()) {
			ImageProcessor ip2 = getPixelsProcessor(ip);
			if(ip2 == null)
				return null; // image asynchronously closed
			ip2.setRoi(roi);
			r = ip2.getRoi();
			maskPixels = ip2.getMaskArray();
		}
		boolean includeRed = (channels & 4) != 0, includeGreen = (channels & 2) != 0, includeBlue = (channels & 1) != 0;
		int[] histogram = new int[256];
		for(int y = r.y, yM = 0; yM < r.height; y++, yM++) {
			int p = y * width + r.x; // pointer in pixels array
			int pM = yM * r.width; // pointer in maskPixels array (roi rectangle)
			for(int xM = 0; xM < r.width; xM++, p++, pM++) {
				if(maskPixels != null && maskPixels[pM] == 0)
					continue;
				int c = pixels[p];
				if(includeRed)
					histogram[(c >> 16) & 255]++;
				if(includeGreen)
					histogram[(c >> 8) & 255]++;
				if(includeBlue)
					histogram[c & 255]++;
			}
		}
		ImageStatistics stats = new ImageStatistics();
		stats.histogram = histogram;
		stats.nBins = 256;
		stats.histMin = 0;
		stats.histMax = 255;
		stats.binSize = 1;
		int min = -1, max = 0;
		for(int i = 0; i < 256; i++) {
			int count = histogram[i];
			stats.pixelCount += count;
			if(count > stats.maxCount) {
				stats.maxCount = count;
				stats.mode = i;
			}
			if(count > 0) {
				if(min < 0)
					min = i;
				max = i;
			}
		}
		stats.longPixelCount = stats.pixelCount;
		stats.dmode = stats.mode;
		stats.min = Math.max(min, 0);
		stats.max = max;
		return stats;
	}

	void plotHistogram(ImagePlus imp) {

		ImageStatistics stats = null;
		boolean isRGB = isRGB(imp);
		if(isRGB) {
			if(balance) // color balance mode
				setTitle("Color");
			stats = getRGBStatistics(imp, channels, /* useRoi= */true);
		} else {
			if(balance)
				setTitle("Color");
			if(balance && ((imp.getType() == ImagePlus.GRAY8) || (imp.getType() == ImagePlus.GRAY16) || (imp.getType() == ImagePlus.GRAY32) || (imp.getType() == ImagePlus.GRAY64)) && !imp.isComposite()) { // image is grey
				setTitle("LUT Color");
			}
			int range = imp.getType() == ImagePlus.GRAY16 ? ImagePlus.getDefault16bitRange() : 0;
			ImageProcessor ip = imp.getProcessor();
			if(ip == null)
				return; // image asynchronously closed
			if(range != 0 && ip.getMax() == (1 << range) - 1 && !(imp.getCalibration().isSigned16Bit())) {// (1<<range) is 2^range
				ImageProcessor ip2 = getPixelsProcessor(ip);
				if(ip2 == null)
					return;
				stats = getRawStatistics(ip2, imp.getRoi(), 0, Math.pow(2, range) - 1);
			} else
				stats = getRawStatistics(imp, true); // raw values, like defaultMin, defaultMax
		}
		if(stats == null)
			return;
		int bitDepth = imp.getBitDepth();
		boolean isRawHistogram = bitDepth == 16 || bitDepth == 32 || bitDepth == 64;
		double histBinSize = isRawHistogram ? stats.binSize : 1.0; // 8-bit & RGB: one bin per value 0-255
		double histStart = 0.0; // value at the center of bin 0, see ContrastPlot
		if(isRawHistogram) { // 16-bit, 32-bit, 64-bit: a bin is a value range
			double centerOffset = bitDepth == 16 ? Math.max(histBinSize - 1.0, 0.0) / 2.0 : // integers v ... v+binSize-1 (or one integer)
					histBinSize / 2.0; // float: v ... v+binSize
			histStart = stats.histMin + centerOffset;
		}
		// Default histogram color for images without LUT is now defined in the
		// setHistogram method
		plot.setHistogram(imp, stats, isLogHist, histStart, histBinSize, isRGB);
	}

	/** Called if the Apply button was pressed */
	void apply(ImagePlus imp, ImageProcessor ip) {

		if(balance && imp.isComposite())
			return;
		int bitDepth = imp.getBitDepth();
		if((bitDepth == 8 || bitDepth == 16) && !IJ.isMacro()) {
			String msg = "WARNING: the pixel values will\nchange if you click \"OK\".";
			if(!IJ.showMessageWithCancel("Apply Lookup Table?", msg))
				return;
		}
		String option = null;
		if(!isRGB(imp))
			if(!imp.lock()) // lock, except for RGB images, which are already locked by doTask(task)
				return;
		if(isRGB(imp)) {
			if(imp.getStackSize() > 1)
				applyRGBStack(imp);
			else
				applyRGB(imp, ip);
			return;
		}
		if(bitDepth == 32 || bitDepth == 64) {
			IJ.beep();
			IJ.error("\"Apply\" does not work with 32-bit or 64-bit images");
			imp.unlock();
			return;
		}
		// The display range min-max is mapped to the output range outMin-outMax: 0-255
		// for 8-bit images.
		// For 16-bit images, the output range is the range of the 'Unsigned 16-bit
		// range' setting
		// or (if 'Automatic') the defaultMin-defaultMax range of the x axis of the plot,
		// i.e., the
		// pixel value range of the image. Thus, after 'Apply', the image looks like the
		// preview.
		int outMin = 0, outMax = 255;
		if(bitDepth == 16) {
			int defaultRange = ImagePlus.getDefault16bitRange();
			if(defaultRange > 0)
				outMax = (1 << defaultRange) - 1; // 1<<n is 2^n
			else {
				outMin = (int)Math.max(0, Math.round(defaultMin));
				outMax = (int)Math.min(65535, Math.round(defaultMax));
			}
		}
		int tableSize = bitDepth == 16 ? 65536 : 256;
		int[] table = new int[tableSize];
		int min = (int)imp.getDisplayRangeMin();
		int max = (int)imp.getDisplayRangeMax();
		if(IJ.debugMode)
			IJ.log("Apply: mapping " + min + "-" + max + " to " + outMin + "-" + outMax);
		for(int i = 0; i < tableSize; i++) {
			if(i <= min)
				table[i] = outMin;
			else if(i >= max)
				table[i] = outMax;
			else
				table[i] = outMin + (int)(((double)(i - min) / (max - min)) * (outMax - outMin + 1));
		}
		if(imp.getStackSize() > 1 && !imp.isComposite()) {
			ImageStack stack = imp.getStack();
			YesNoCancelDialog d = new YesNoCancelDialog("Entire Stack?", "Apply LUT to all " + stack.size() + " stack slices?");
			if(d.cancelPressed()) {
				imp.unlock();
				return;
			}
			if(d.yesPressed()) {
				if(imp.getStack().isVirtual()) {
					imp.unlock();
					IJ.error("\"Apply\" does not work with virtual stacks. Use\nImage>Duplicate to convert to a normal stack.");
					return;
				}
				Roi roi = imp.getRoi();
				for(int i = 1; i <= stack.size(); i++) {
					ImageProcessor ip2 = stack.getProcessor(i); // shares the pixels, has its own roi & mask
					if(roi != null && roi.isArea()) {
						ip2.setRoi(roi);
						if(ip2.getMask() != null)
							ip2.snapshot();
					}
					ip2.applyTable(table);
					ip2.reset(ip2.getMask()); // does nothing if no mask
				}
				Undo.reset(); // no undo for the whole stack
				option = "stack";
			} else {
				applyTable(imp, ip, table);
				option = "slice";
			}
		} else // single-slice image
			applyTable(imp, ip, table);
		reset(imp, ip, false); // back to default display range
		imp.changes = true;
		imp.unlock();
		if(IJ.recording()) {
			if(Recorder.scriptMode()) {
				if(option == null)
					option = "";
				Recorder.recordCall("IJ.run(imp, \"Apply LUT\", \"" + option + "\");");
			} else {
				if(option != null)
					Recorder.record("run", "Apply LUT", option);
				else
					Recorder.record("run", "Apply LUT");
			}
		}
	}

	/**
	 * Applies the table to the roi of the current 8-bit or 16-bit image, with Undo.
	 * The roi and mask are set on a separate processor sharing the pixels and
	 * snapshot, so other threads that use the image's processor cannot interfere
	 */
	private void applyTable(ImagePlus imp, ImageProcessor ip, int[] table) {

		if(ip == null || ip.getPixels() == null)
			return; // image asynchronously closed
		ip.snapshot(); // for Undo
		ImageProcessor ip2 = getPixelsProcessor(ip);
		if(ip2 == null)
			return;
		ip2.setSnapshotPixels(ip.getSnapshotPixels());
		Roi roi = imp.getRoi();
		if(roi != null && roi.isArea())
			ip2.setRoi(roi);
		ip2.applyTable(table);
		ip2.reset(ip2.getMask()); // restore pixels outside a non-rectangular roi
		Undo.setup(Undo.FILTER, imp);
	}

	/**
	 * 'Apply' for RGB single images (not for RGB stacks or stack slices): The
	 * adjusted pixels become the new unadjusted pixels. Undoable: the snapshot then
	 * holds the previous (unadjusted) pixels and 'Undo' swaps them (as long as
	 * nothing else modifies the image or its snapshot, incl. further adjustments
	 * with B&C)
	 */
	void applyRGB(ImagePlus imp, ImageProcessor ip) {

		recordSetMinAndMax(ip.getMin(), ip.getMax());
		Object unadjustedPixels = ip.getSnapshotPixels(); // our own snapshot, see ensureOwnRGBSnapshot
		((ColorProcessor)ip).caSnapshot(false); // otherwise setSnapshotPixels(null) is ignored
		ip.setSnapshotPixels(null); // so snapshot() creates a new array, keeps unadjustedPixels
		ip.snapshot(); // the adjusted pixels as new unadjusted image
		ip.setMinAndMax(0, 255); // pixels remain as they are
		reset(imp, ip, false); // back to default display range
		if(unadjustedPixels != null) {
			ip.setSnapshotPixels(unadjustedPixels); // also sets caSnapshot=false: B&C takes a new snapshot when needed
			Undo.setup(Undo.FILTER, imp); // Undo swaps pixels and snapshot
		}
		imp.changes = true;
	}

	private void applyRGBStack(ImagePlus imp) {

		double min = imp.getDisplayRangeMin();
		double max = imp.getDisplayRangeMax();
		if(IJ.debugMode)
			IJ.log("applyRGBStack: " + min + "-" + max);
		int current = imp.getCurrentSlice();
		int n = imp.getStackSize();
		if(!IJ.showMessageWithCancel("Update Entire Stack?", "Apply brightness and contrast settings\n" + "to all " + n + " slices in the stack?\n \n" + "NOTE: There is no Undo for this operation."))
			return;
		Roi roi = imp.getRoi();
		boolean areaRoi = roi != null && roi.isArea();
		ImageStack stack = imp.getStack();
		for(int i = 1; i <= n; i++) {
			IJ.showProgress(i, n);
			IJ.showStatus(i + "/" + n);
			if(i != current) {
				ImageProcessor ip = stack.getProcessor(i); // shares the pixels, has its own roi & mask
				if(areaRoi)
					ip.setRoi(roi); // also crops the mask if the roi extends beyond the image
				ImageProcessor mask = ip.getMask();
				if(mask != null)
					ip.snapshot();
				if(channels != 7)
					((ColorProcessor)ip).setMinAndMax(min, max, channels);
				else
					ip.setMinAndMax(min, max);
				if(mask != null)
					ip.reset(mask);
			}
		}
		IJ.showStatus("");
		imp.setStack(null, stack);
		imp.setSlice(current);
		imp.changes = true;
		requestSetup(); // like reset(imp...) in applyRGB: B&C takes the applied pixels as unadjusted, range 0-255
		if(IJ.recording()) {
			if(Recorder.scriptMode())
				Recorder.recordCall("IJ.run(imp, \"Apply LUT\", \"stack\");");
			else
				Recorder.record("run", "Apply LUT", "stack");
		}
	}

	void setThreshold(ImageProcessor ip) {

		if(!(ip instanceof ByteProcessor))
			return;
		if(((ByteProcessor)ip).isInvertedLut())
			ip.setThreshold(max, 255, ImageProcessor.NO_LUT_UPDATE);
		else
			ip.setThreshold(0, max, ImageProcessor.NO_LUT_UPDATE);
	}

	/**
	 * Called if the Auto button was pressed. The new range is chosen based on the
	 * selection. Nevertheless, it applies the new display range (the
	 * brightness&contrast) to the whole image, not only the selection for all image
	 * types including RGB (in contrast to other functions, which are limited to the
	 * selection for RGB images).
	 */
	void autoAdjust(ImagePlus imp, ImageProcessor ip) {

		boolean isRGB = isRGB(imp);
		if(isRGB)
			ip.reset();
		ImageStatistics stats = isRGB ? getRGBStatistics(imp, channels, /* useRoi= */true) : getRawStatistics(imp, /* useRoi= */true);
		if(stats == null)
			return; // image asynchronously closed
		long pixelCount = Math.max(stats.longPixelCount, stats.pixelCount); // Byte/Short/FloatStatistics set only pixelCount
		int limit = (int)(pixelCount / 10);
		int[] histogram = stats.histogram;
		if(autoThreshold < 10)
			autoThreshold = AUTO_THRESHOLD;
		else
			autoThreshold /= 2;
		int threshold = (int)(pixelCount / autoThreshold);
		int i = -1;
		boolean found = false;
		int count;
		do {
			i++;
			count = histogram[i];
			if(count > limit)
				count = 0;
			found = count > threshold;
		} while(!found && i < 255);
		int hmin = i;
		i = 256;
		do {
			i--;
			count = histogram[i];
			if(count > limit)
				count = 0;
			found = count > threshold;
		} while(!found && i > 0);
		int hmax = i;
		Roi roi = imp.getRoi();
		if(hmax >= hmin) {
			if(isRGB)
				imp.deleteRoi();
			min = stats.histMin + hmin * stats.binSize;
			max = stats.histMin + hmax * stats.binSize;
			if(min == max) {
				min = stats.min;
				max = stats.max;
			}
			setMinAndMax(imp, min, max);
			if(isRGB && roi != null)
				imp.setRoi(roi);
		} else {
			reset(imp, ip, false); // can't increase contrast any more, start with default contrast
			return;
		}
		updateScrollBars(null, false);
		if(IJ.recording()) {
			if(Recorder.scriptMode())
				Recorder.recordCall("IJ.run(imp, \"Enhance Contrast\", \"saturated=0.35\");");
			else
				Recorder.record("run", "Enhance Contrast", "saturated=0.35");
		}
	}

	/** Called if the Set button was pressed (except Window/Level mode) */
	void setMinAndMax(ImagePlus imp, ImageProcessor ip) {

		min = imp.getDisplayRangeMin();
		max = imp.getDisplayRangeMax();
		Calibration cal = imp.getCalibration();
		double minValue = cal.getCValue(min);
		double maxValue = cal.getCValue(max);
		int channels = imp.getNChannels();
		GenericDialog gd = new GenericDialog("Set Display Range");
		gd.addNumericField("Minimum displayed value: ", minValue, digits, 9, "");
		gd.addNumericField("Maximum displayed value: ", maxValue, digits, 9, "");
		gd.addChoice("Unsigned 16-bit range:", sixteenBitRanges, sixteenBitRanges[get16bitRangeIndex()]);
		String label = "Propagate to all other ";
		label = imp.isComposite() ? label + channels + " channel images" : label + "open images of this type";
		gd.addCheckbox(label, false);
		boolean allChannels = false;
		if(imp.isComposite() && channels > 1) {
			label = "Propagate to the other ";
			label = channels == 2 ? label + "channel of this image" : label + (channels - 1) + " channels of this image";
			gd.addCheckbox(label, allChannels);
		}
		gd.showDialog();
		if(gd.wasCanceled())
			return;
		minValue = gd.getNextNumber();
		maxValue = gd.getNextNumber();
		minValue = cal.getRawValue(minValue);
		maxValue = cal.getRawValue(maxValue);
		int rangeIndex = gd.getNextChoiceIndex();
		int range1 = ImagePlus.getDefault16bitRange();
		int range2 = set16bitRange(rangeIndex);
		if(range1 != range2 && imp.getType() == ImagePlus.GRAY16 && !cal.isSigned16Bit()) {
			reset(imp, ip, false); // user has chosen a different 16-bit range, apply it (ignoring the numeric fields)
			minValue = imp.getDisplayRangeMin();
			maxValue = imp.getDisplayRangeMax();
		}
		boolean propagate = gd.getNextBoolean();
		if(imp.isComposite() && channels > 1)
			allChannels = gd.getNextBoolean();
		if(maxValue >= minValue) {
			min = minValue;
			max = maxValue;
			setMinAndMax(imp, min, max);
			updateScrollBars(null, false);
			if(isRGB(imp))
				restoreOutsideMask(imp, ip);
			if(allChannels && imp.isLockedByAnotherThread()) { // e.g. by a filter: no channel change
				IJ.beep();
				IJ.showStatus("Image is locked, only the current channel was set");
			} else if(allChannels) {
				int channel = imp.getChannel();
				for(int c = 1; c <= channels; c++) {
					imp.setPositionWithoutUpdate(c, imp.getSlice(), imp.getFrame());
					imp.setDisplayRange(min, max);
					// IJ.log("setDisplayRange: "+c+" "+min+" "+max);
				}
				((CompositeImage)imp).reset();
				imp.setPosition(channel, imp.getSlice(), imp.getFrame());
			}
			if(propagate)
				propagate(imp);
			if(IJ.recording()) {
				if(imp.getBitDepth() == 32 || imp.getBitDepth() == 64)
					recordSetMinAndMax(min, max);
				else {
					int imin = (int)min;
					int imax = (int)max;
					if(cal.isSigned16Bit()) {
						imin = (int)cal.getCValue(imin);
						imax = (int)cal.getCValue(imax);
					}
					recordSetMinAndMax(imin, imax);
				}
				if(range2 > 0) {
					if(Recorder.scriptMode())
						Recorder.recordCall("ImagePlus.setDefault16bitRange(" + range2 + ");");
					else
						Recorder.recordString("call(\"ij.ImagePlus.setDefault16bitRange\", " + range2 + ");\n");
				}
			}
		}
	}

	/**
	 * Implements the "Propagate to all other ... images" of the "Set" dialog. Does
	 * not propagate to RGB images because this would modify the pixel values.
	 */
	private void propagate(ImagePlus img) {

		if(isRGB(img)) {
			GenericDialog gd = new GenericDialog("Contrast Adjuster");
			gd.addMessage("Propagation of RGB images not supported. As a work-around,\nconvert images to multi-channel composite color.");
			gd.hideCancelButton();
			gd.showDialog();
			return;
		}
		int[] list = WindowManager.getIDList();
		if(list == null)
			return;
		int nImages = list.length;
		if(nImages <= 1)
			return;
		ImageProcessor ip = img.getProcessor();
		if(ip == null)
			return; // image asynchronously closed
		double min = ip.getMin();
		double max = ip.getMax();
		int depth = img.getBitDepth();
		if(depth == 24)
			return;
		int id = img.getID();
		if(img.isComposite()) {
			int nChannels = img.getNChannels();
			for(int i = 0; i < nImages; i++) {
				ImagePlus img2 = WindowManager.getImage(list[i]);
				if(img2 == null)
					continue;
				int nChannels2 = img2.getNChannels();
				if(img2.isComposite() && img2.getBitDepth() == depth && img2.getID() != id && img2.getNChannels() == nChannels && img2.getWindow() != null && !img2.isLockedByAnotherThread()) { // channel changes not allowed for locked images
					int channel = img2.getChannel();
					for(int c = 1; c <= nChannels; c++) {
						LUT lut = ((CompositeImage)img).getChannelLut(c);
						img2.setPosition(c, img2.getSlice(), img2.getFrame());
						img2.setDisplayRange(lut.min, lut.max);
						img2.updateAndDraw();
					}
					img2.setPosition(channel, img2.getSlice(), img2.getFrame());
				}
			}
		} else {
			for(int i = 0; i < nImages; i++) {
				ImagePlus img2 = WindowManager.getImage(list[i]);
				if(img2 != null && img2.getBitDepth() == depth && img2.getID() != id && img2.getNChannels() == 1 && img2.getWindow() != null) {
					ImageProcessor ip2 = img2.getProcessor();
					ip2.setMinAndMax(min, max);
					img2.updateAndDraw();
				}
			}
		}
	}

	public static int get16bitRangeIndex() {

		int range = ImagePlus.getDefault16bitRange();
		int index = 0;
		if(range == 8)
			index = 1;
		else if(range == 10)
			index = 2;
		else if(range == 12)
			index = 3;
		else if(range == 14)
			index = 4;
		else if(range == 15)
			index = 5;
		else if(range == 16)
			index = 6;
		return index;
	}

	public static int set16bitRange(int index) {

		int range = 0;
		if(index == 1)
			range = 8;
		else if(index == 2)
			range = 10;
		else if(index == 3)
			range = 12;
		else if(index == 4)
			range = 14;
		else if(index == 5)
			range = 15;
		else if(index == 6)
			range = 16;
		ImagePlus.setDefault16bitRange(range);
		return range;
	}

	public static String[] getSixteenBitRanges() {

		return sixteenBitRanges;
	}

	/** Called if the Set button was pressed in Window/Level mode */
	void setWindowLevel(ImagePlus imp, ImageProcessor ip) {

		min = imp.getDisplayRangeMin();
		max = imp.getDisplayRangeMax();
		Calibration cal = imp.getCalibration();
		double minValue = cal.getCValue(min);
		double maxValue = cal.getCValue(max);
		// IJ.log("setWindowLevel: "+min+" "+max);
		double windowValue = maxValue - minValue;
		double levelValue = minValue + windowValue / 2.0;
		GenericDialog gd = new GenericDialog("Set W&L");
		gd.addNumericField("Window Center (Level): ", levelValue, digits, 9, "");
		gd.addNumericField("Window Width: ", windowValue, digits, 9, "");
		gd.addCheckbox("Propagate to all open images", false);
		gd.showDialog();
		if(gd.wasCanceled())
			return;
		levelValue = gd.getNextNumber();
		windowValue = gd.getNextNumber();
		minValue = levelValue - (windowValue / 2.0);
		maxValue = levelValue + (windowValue / 2.0);
		minValue = cal.getRawValue(minValue);
		maxValue = cal.getRawValue(maxValue);
		boolean propagate = gd.getNextBoolean();
		if(maxValue >= minValue) {
			min = minValue;
			max = maxValue;
			setMinAndMax(imp, minValue, maxValue);
			updateScrollBars(null, false);
			if(isRGB(imp))
				restoreOutsideMask(imp, ip);
			if(propagate)
				propagate(imp);
			if(IJ.recording()) {
				if(imp.getBitDepth() == 32 || imp.getBitDepth() == 64)
					recordSetMinAndMax(min, max);
				else {
					int imin = (int)min;
					int imax = (int)max;
					if(cal.isSigned16Bit()) {
						imin = (int)cal.getCValue(imin);
						imax = (int)cal.getCValue(imax);
					}
					recordSetMinAndMax(imin, imax);
				}
			}
		}
	}

	public static void recordSetMinAndMax(double min, double max) {

		if((int)min == min && (int)max == max) {
			int imin = (int)min, imax = (int)max;
			if(Recorder.scriptMode()) {
				Recorder.recordCall("imp.setDisplayRange(" + imin + ", " + imax + ");");
				Recorder.recordCall("imp.updateAndDraw();");
			} else
				Recorder.record("setMinAndMax", imin, imax);
		} else {
			// Use 16-digit precision so 64-bit display ranges round-trip losslessly
			// through the recorded macro. d2s with `-16` returns the value in
			// scientific notation when needed and keeps 16 significant digits.
			int digits = -16;
			if(Recorder.scriptMode()) {
				Recorder.recordCall("imp.setDisplayRange(" + IJ.d2s(min, digits) + ", " + IJ.d2s(max, digits) + ");");
				Recorder.recordCall("imp.updateAndDraw();");
			} else
				Recorder.recordString("setMinAndMax(" + IJ.d2s(min, digits) + ", " + IJ.d2s(max, digits) + ");");
		}
	}

	/**
	 * Separate thread that waits for tasks. The tasks run in the user interface
	 * thread (widgets, dialogs), one after the other.
	 */
	public void run() {

		while(!done) {
			int task;
			synchronized(this) {
				while((task = nextTask()) < 0 && !done) { // get task from 'taskPending'
					try {
						wait(); // nothing to do, wait
					} catch(InterruptedException e) {
					}
				}
			}
			if(done)
				return;
			Display display = Display.getDefault();
			if(display.isDisposed())
				return;
			final int nextTask = task;
			display.syncExec(() -> {
				if(!done && !shell.isDisposed())
					runTask(nextTask);
			});
		}
	}

	/** Runs one task in the user interface thread */
	private void runTask(int task) {

		ImagePlus imp = WindowManager.getCurrentImage();
		try {
			if(imp != null && imp.getID() != currentImageID) {
				doTask(SETUP, imp); // image has changed without a SETUP request
				if(task == SETUP || task >= FIRST_SLIDER)
					return; // setup done; also skip any stray slider tasks
			}
			doTask(task, imp); // do the operation retrieved from 'taskPending'
		} catch(Throwable e) {
			ImageProcessor ip = imp == null ? null : imp.getProcessor();
			if(ip != null && ip.getPixels() != null) // otherwise the image was closed during the task: ignore
				IJ.handleException(e); // report any exception but keep B&C working
		}
	}

	/**
	 * Returns the index of the next task to do and removes it. Returns -1 if nothing
	 * to do. Call only from synchronized(this)
	 */
	private int nextTask() {

		for(int i = 0; i < taskPending.length; i++)
			if(taskPending[i]) {
				taskPending[i] = false;
				return i;
			}
		return -1;
	}

	/** Handles one task */
	void doTask(int task, ImagePlus imp) {

		// IJ.log("doTask task="+task+" imp="+imp);
		boolean locked = false; // whether we have locked the (RGB) image and must unlock it
		try { // 'try' ensures that imp.lock() for RGB images is followed by unlock in case of an exception
			if(task == SETUP) { // B&C window activated: the image may have changed, update
				if(imp != null && !(IJ.isMacro() && imp.getBitDepth() == 24)) // macro: avoid that setup could modify an RGB image
					setup(imp);
				return;
			}
			if(imp == null) { // all other tasks need an image
				IJ.beep();
				IJ.showStatus("No image");
				return;
			}
			if(imp.getOverlay() != null && imp.getOverlay().isCalibrationBar()) {
				IJ.beep(); // if we have a color/grayscale calibration bar, it would be wrong after adjusting
				IJ.showStatus("Has calibration bar");
				return;
			}
			ImageProcessor ip = imp.getProcessor();
			if(ip == null || ip.getPixels() == null)
				return; // image asynchronously closed
			boolean isRGBImage = isRGB(imp);
			if(isRGBImage) {
				if(!imp.lock()) {
					imp = null;
					return;
				} // RGB: pixels may be modified, lock the image
				locked = true;
				if(newRGBChannel) { // Color dialog: other channel selected, make adjustments so far permanent
					((ColorProcessor)ip).caSnapshot(false);
					newRGBChannel = false;
				}
				ensureOwnRGBSnapshot(ip); // We need our own snapshot; make one if pixels were modified by another operation
			}
			switch(task) {
				case RESET:
					reset(imp, ip, true);
					break;
				case AUTO:
					autoAdjust(imp, ip);
					break;
				case SET:
					if(windowLevel)
						setWindowLevel(imp, ip);
					else
						setMinAndMax(imp, ip);
					break;
				case APPLY:
					apply(imp, ip);
					break;
				case MIN:
					adjustMin(imp, ip, minSlider.getSelection());
					break;
				case MAX:
					adjustMax(imp, ip, maxSlider.getSelection());
					break;
				case BRIGHTNESS:
					adjustBrightness(imp, ip, brightnessSlider.getSelection());
					break;
				case CONTRAST:
					adjustContrast(imp, ip, contrastSlider.getSelection());
					break;
			}
			/* A dialog (e.g., "Set") runs the event loop: the window may have been closed */
			if(shell.isDisposed())
				return;
			plotHistogram(imp);
			updatePlot();
			updateLabels(imp);
			if((IJ.shiftKeyDown() || (balance && channels == 7)) && imp.isComposite())
				((CompositeImage)imp).updateAllChannelsAndDraw();
			else
				imp.updateChannelAndDraw();
			if(isRGBImage)
				rememberRGBPixels(ip);
		} finally {
			if(locked)
				imp.unlock();
		}
	}

	/** Overrides close() in PlugInDialog. */
	public void close() {

		Display.getDefault().syncExec(() -> {
			if(!shell.isDisposed())
				shell.close();
		});
	}

	/** Overrides shellClosed() in PlugInDialog. */
	public void shellClosed(ShellEvent e) {

		e.doit = false;
		/*
		 * We dispose the image os which is created in the paintContol method and
		 * disposed in the setHistogram method, too but not automatically when the shell
		 * is closed!
		 */
		if(plot != null && plot.os != null && !plot.os.isDisposed()) {
			plot.os.dispose();
		}
		if(instance == this)
			instance = null;
		done = true; // tells the background thread to terminate
		Prefs.saveLocation(LOC_KEY, shell.getLocation());
		synchronized(this) {
			notify();
		}
		// e.doit=true;
		super.shellClosed(e);
	}

	/**
	 * When the B&C frame comes to the foreground, the image may have changed, do a
	 * setup.
	 */
	public void shellActivated(ShellEvent e) {

		super.shellActivated(e);
		// This also happens after any of the ContrastAdjusters dialogs (e.g. 'Set'),
		// which re-activates this window when the dialog closes.
		requestSetup();
		WindowManager.setWindow(this);
	}

	/**
	 * Changed for SWT: another image has been activated. The dialog shows the new
	 * image (as a window and in a view of an embedding application, whose hidden
	 * window is never activated). User interface thread.
	 */
	public static void imageActivated() {

		ContrastAdjuster ca = instance;
		if(ca == null || ca.shell == null || ca.shell.isDisposed())
			return;
		ca.requestSetup();
	}

	/** Resets this ContrastAdjuster and brings it to the front. */
	public void updateAndDraw() {

		requestSetup();
		toFront();
	}

	/**
	 * Requests the background thread to update the ContrastAdjuster, i.e. do a new
	 * setup. Called by ImagePlus.setSlice() and others
	 */
	public static void update() {

		ContrastAdjuster ca = instance; // local copy: 'instance' may become null in another thread
		if(ca == null)
			return;
		ImagePlus imp = WindowManager.getCurrentImage();
		ImageWindow win = imp == null ? null : imp.getWindow();
		if(win instanceof StackWindow && ((StackWindow)win).getAnimate())
			return; // no setup (histogram) for each frame of a stack animation
		ca.requestSetup();
	}

	@Override
	public void itemStateChanged(ItemEvent e) {
		// TODO Auto-generated method stub

	}

	@Override
	public void widgetDefaultSelected(SelectionEvent arg0) {
		// TODO Auto-generated method stub

	}
} // ContrastAdjuster class

class ContrastPlot extends org.eclipse.swt.widgets.Canvas implements org.eclipse.swt.events.MouseListener, PaintListener {

	Color[] hColors;
	static final int WIDTH = 161, HEIGHT = 64;
	double defaultMin = 0;
	double defaultMax = 255;
	double min = 0;
	double max = 255;
	int[] histogram;
	double histStart, histBinSize; // value at the center of histogram bin 0, bin width (raw)
	int hmax;
	boolean isRGB;
	public org.eclipse.swt.graphics.Image os;
	org.eclipse.swt.graphics.Color color = ij.swt.Color.gray;
	double scale = Prefs.getGuiScale();
	int width = WIDTH;
	int height = HEIGHT;
	/* The preferred size (width and height are the size of the control) */
	private int baseWidth, baseHeight;

	public ContrastPlot(Shell shell) {

		super(shell, SWT.DOUBLE_BUFFERED);
		addMouseListener(this);
		width = (int)(width * 1.3); // increase size
		height = (int)(height * 1.3); // increase size
		baseWidth = width;
		baseHeight = height;
		addPaintListener(this);
		/* Changed for SWT: the plot fills its space (e.g., a larger window or a view) */
		addListener(SWT.Resize, e -> {
			org.eclipse.swt.graphics.Point size = getSize();
			int w = Math.max(32, size.x - 2), h = Math.max(16, size.y - 20);
			if(w == width && h == height)
				return;
			width = w;
			height = h;
			if(os != null && !os.isDisposed())
				os.dispose();
			os = null; // drawn again in the new size
			redraw();
		});
		/*
		 * if (scale > 1.0) { width = (int) (width * scale); height = (int) (height *
		 * scale); }
		 */
		// setSize(width + 1, height + 1);
	}

	/**
	 * Overrides Component getPreferredSize(). Added to work around a bug in Java
	 * 1.4.1 on Mac OS X.
	 */
	public Dimension getPreferredSize() {

		return new Dimension(width + 1, height + 1);
	}

	public org.eclipse.swt.graphics.Point computeSize(int widthHint, int heightHint, boolean changed) {

		org.eclipse.swt.graphics.Point size = super.computeSize(widthHint, heightHint, changed);
		size.x = baseWidth + 2;
		size.y = baseHeight + 20;
		return size;
	}

	/** Sets the data and prepares for the histogram plot (user interface thread). */
	void setHistogram(ImagePlus imp, ImageStatistics stats, boolean isLogHist, double histStart, double histBinSize, boolean isRGB) {

		ImageProcessor ip = imp.getProcessor();
		if(ip == null || stats == null)
			return;
		histogram = stats.histogram;
		this.histStart = histStart;
		this.histBinSize = histBinSize;
		this.isRGB = isRGB;
		if(histogram.length != 256) {
			histogram = null;
			return;
		}
		if(isLogHist) {
			for(int j = 0; j < 256; j++) {
				histogram[j] = (int)(Math.log(histogram[j] + 1) * 100);
			}
		}
		hColors = new Color[256];
		for(int i = 0; i < 256; i++) { // set the default histogram color when there is no LUT
			hColors[i] = new Color(110, 110, 150);
		}
		int impType = imp.getType();
		if((impType == ImagePlus.GRAY8) || (impType == ImagePlus.GRAY16) || (impType == ImagePlus.GRAY32) || (impType == ImagePlus.GRAY64)) { // if image has LUT
			ColorModel cm = ip.getColorModel();
			if(cm instanceof IndexColorModel && ((IndexColorModel)cm).getMapSize() == 256) {
				IndexColorModel icm = (IndexColorModel)cm;
				byte[] red = new byte[256];
				byte[] green = new byte[256];
				byte[] blue = new byte[256];
				icm.getReds(red);
				icm.getGreens(green);
				icm.getBlues(blue);
				for(int i = 0; i < 256; i++) {
					hColors[i] = new Color(red[i] & 255, green[i] & 255, blue[i] & 255);
				}
			}
		}
		int maxCount = 0;
		int mode = 0;
		for(int i = 0; i < 256; i++) {
			if(histogram[i] > maxCount) {
				maxCount = histogram[i];
				mode = i;
			}
		}
		int maxCount2 = 0;
		for(int i = 0; i < 256; i++) {
			if((histogram[i] > maxCount2) && (i != mode))
				maxCount2 = histogram[i];
		}
		if(isLogHist) {
			hmax = (int)(Math.log(stats.maxCount + 1) * 100);
		} else {
			hmax = stats.maxCount;
		}
		if((hmax > (maxCount2 * 2)) && (maxCount2 != 0)) {
			hmax = (int)(maxCount2 * 1.5);
			histogram[mode] = hmax;
		}
		if(os != null && !os.isDisposed())
			os.dispose();
		os = null; // image invalid after data update
	}

	/*
	 * public void update(Graphics g) { paint(g); }
	 */
	/* Only for compatibility! */
	/* A redraw is queued */
	private final java.util.concurrent.atomic.AtomicBoolean redrawQueued = new java.util.concurrent.atomic.AtomicBoolean();

	/* From another thread queued (at most one redraw), not waited for  */
	public void repaint() {

		Display display = Display.getDefault();
		if(display.getThread() == Thread.currentThread()) {
			if(!isDisposed())
				redraw();
			return;
		}
		if(!redrawQueued.compareAndSet(false, true))
			return;
		display.asyncExec(() -> {
			redrawQueued.set(false);
			if(!isDisposed())
				redraw();
		});
	}

	@Override
	public void paintControl(PaintEvent e) {

		GC gc = e.gc;
		paint(gc);
		// gc.dispose();
	}

	public void paint(GC gc) {

		double range = defaultMax - defaultMin;
		boolean validRange = range > 0; // false also for NaN
		int x1, y1, x2, y2;
		double slope = max > min ? height / (max - min) : 0.0;
		if(isRGB) { // in RGB mode, histogram changes, not the transfer curve
			x1 = 0; // show a diagonal transfer curve, 'max' tick mark hidden by frame (not needed)
			y1 = height;
			x2 = width;
			y2 = 0;
		} else { // calculate transfer curve end points
			if(min >= defaultMin) {
				x1 = xPosition(min);
				y1 = height;
			} else {
				x1 = xPosition(defaultMin);
				y1 = max > min ? height - (int)((defaultMin - min) * slope) : height;
			}
			if(max <= defaultMax) {
				x2 = xPosition(max);
				y2 = 0;
			} else {
				x2 = xPosition(defaultMax);
				y2 = max > min ? height - (int)((defaultMax - min) * slope) : 0;
			}
		}
		if(histogram != null && validRange) {
			if(os == null && hmax != 0) { // new histogram, new image required
				os = new org.eclipse.swt.graphics.Image(Display.getDefault(), width, height);
				GC gcos = new GC(os);
				gcos.setBackground(ij.swt.Color.white);
				gcos.fillRectangle(0, 0, width, height);
				int[] columnCount = new int[width + 1]; // highest count of the bins in this column
				int[] columnBin = new int[width + 1]; // bin with this count (for the color)
				for(int i = 0; i < 256; i++) {
					double v = histStart + i * histBinSize; // value at the center of the bin
					if(!(v >= defaultMin && v <= defaultMax))
						continue; // not on the x axis of the plot
					int x = xPosition(v);
					if(histogram[i] > columnCount[x]) {
						columnCount[x] = histogram[i];
						columnBin[x] = i;
					}
				}
				/*
				 * Changed for SWT: a plot wider than the bins (a larger window or a view) draws
				 * each bin as a filled bar over its x range (no gaps between the columns)
				 */
				int bins = 0;
				for(int i = 0; i < 256; i++) {
					double v = histStart + i * histBinSize;
					if(v >= defaultMin && v <= defaultMax)
						bins++;
				}
				if(bins > 0 && width - 2 > bins) {
					for(int i = 0; i < 256; i++) {
						double v = histStart + i * histBinSize;
						if(!(v >= defaultMin && v <= defaultMax) || histogram[i] <= 0)
							continue;
						int xa = Math.max(1, xPosition(v - histBinSize / 2));
						int xb = Math.min(width, Math.max(xa + 1, xPosition(v + histBinSize / 2)));
						int y = Math.max(1, height - (int)((long)height * Math.min(histogram[i], hmax) / hmax));
						gcos.setBackground(hColors != null ? hColors[lutIndex(v)] : ij.swt.Color.gray);
						gcos.fillRectangle(xa, y, xb - xa, height - y);
					}
					columnCount = new int[width + 1]; // nothing more to draw
				}
				gcos.setBackground(ij.swt.Color.black);
				for(int x = 1; x < width; x++) { // x=0 and x=width are the frame
					if(columnCount[x] == 0)
						continue;
					if(hColors != null)
						gcos.setForeground(hColors[lutIndex(histStart + columnBin[x] * histBinSize)]);
					int y = height - (int)((long)height * columnCount[x] / hmax);
					if(y < 1)
						y = 1; // dot always below the frame line
					gcos.drawLine(x, height, x, y);
					gcos.fillRectangle(x, y, 1, 1);
				}
				gcos.dispose();
			}
			if(os != null)
				gc.drawImage(os, 0, 0);
		} else {
			gc.setBackground(ij.swt.Color.white);
			gc.fillRectangle(0, 0, width, height);
		}
		gc.setForeground(ij.swt.Color.black);
		/* Changed for SWT: a smooth transfer curve */
		gc.setAntialias(SWT.ON);
		gc.drawLine(x1, y1, x2, y2);
		gc.setAntialias(SWT.OFF);
		if(!isRGB && max >= defaultMin && max <= defaultMax)
			gc.drawLine(x2, height - 5, x2, height); // tick mark for 'max', only if inside the plot range
		gc.drawRectangle(0, 0, width, height);
	}

	/**
	 * Screen x of a value; defaultMin and defaultMax are at the first and last
	 * column inside the frame
	 */
	int xPosition(double v) {

		double range = defaultMax - defaultMin;
		if(!(range > 0))
			return width / 2;
		int x = 1 + (int)Math.round((v - defaultMin) / range * (width - 2));
		return x < 0 ? 0 : (x > width ? width : x);
	}

	/**
	 * Index in the LUT (0-255) for displaying a value with the current display range
	 * min-max
	 */
	int lutIndex(double v) {

		int j;
		if(max > min)
			j = (int)((v - min) / (max - min) * 255 + 0.5);
		else
			j = v < min ? 0 : (v > max ? 255 : 128);
		return j < 0 ? 0 : (j > 255 ? 255 : j);
	}

	public void mousePressed(MouseEvent e) {

	}

	public void mouseReleased(MouseEvent e) {

	}

	public void mouseExited(MouseEvent e) {

	}

	public void mouseClicked(MouseEvent e) {

	}

	public void mouseEntered(MouseEvent e) {

	}

	@Override
	public void mouseDoubleClick(org.eclipse.swt.events.MouseEvent arg0) {
		// TODO Auto-generated method stub

	}

	@Override
	public void mouseDown(org.eclipse.swt.events.MouseEvent arg0) {
		// TODO Auto-generated method stub

	}

	@Override
	public void mouseUp(org.eclipse.swt.events.MouseEvent arg0) {
		// TODO Auto-generated method stub

	}
} // ContrastPlot class
/*
 * class TrimmedLabel extends org.eclipse.swt.widgets.Label { int trim =
 * IJ.isMacOSX()?0:6; public TrimmedLabel(String title) { super(title); } public
 * Dimension getMinimumSize() { return new
 * Dimension(super.getMinimumSize().width, super.getMinimumSize().height-trim);
 * } public Dimension getPreferredSize() { return getMinimumSize(); } } //
 * TrimmedLabel class
 */
