package ij.gui;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Point;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.ClipboardOwner;
import java.awt.datatransfer.Transferable;
import java.awt.event.WindowEvent;
import java.io.CharArrayWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.Properties;

import org.eclipse.swt.SWT;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.events.MouseEvent;
import org.eclipse.swt.events.SelectionAdapter;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.MenuItem;

import ij.IJ;
import ij.ImageListener;
import ij.ImagePlus;
import ij.Prefs;
import ij.WindowManager;
import ij.io.SaveDialog;
import ij.measure.ResultsTable;
import ij.process.ColorProcessor;
import ij.process.ImageProcessor;
import ij.util.Tools;

/**
 * This class implements the Analyze/Plot Profile command.
 * 
 * @author Michael Schmid
 * @author Wayne Rasband
 */
public class PlotWindow extends ImageWindow implements ImageListener, ClipboardOwner, RoiListener, Runnable {

	private static final int WIDTH = 600;
	private static final int HEIGHT = 340;
	private static final int FONT_SIZE = 14;
	private static final String PREFS_WIDTH = "pp.width";
	private static final String PREFS_HEIGHT = "pp.height";
	private static final String PREFS_FONT_SIZE = "pp.fontsize";
	private static final String PREFS_FONT_NAME = "pp.fontname";
	private static final String PREFS_NUMBER_FONT_SIZE = "pp.numberfontsize";
	private static final String PREFS_LABEL_FONT_SIZE = "pp.labelfontsize";
	private static final String PREFS_LEGEND_FONT_SIZE = "pp.legendfontsize";
	private static final String PREFS_LEGEND_FONT_NAME = "pp.legendfontname";
	/** @deprecated */
	public static final int CIRCLE = Plot.CIRCLE;
	/** @deprecated */
	public static final int X = Plot.X;
	/** @deprecated */
	public static final int BOX = Plot.BOX;
	/** @deprecated */
	public static final int TRIANGLE = Plot.TRIANGLE;
	/** @deprecated */
	public static final int CROSS = Plot.CROSS;
	/** @deprecated */
	public static final int LINE = Plot.LINE;
	/** Write first X column when listing or saving. */
	public static boolean saveXValues = true;
	/**
	 * Automatically close window after saving values. To set, use
	 * Edit/Options/Plots.
	 */
	public static boolean autoClose;
	/**
	 * Display the XY coordinates in a separate window. To set, use
	 * Edit/Options/Plots.
	 */
	public static boolean listValues;
	/**
	 * Interpolate line profiles. To set, use Edit/Options/Plots or
	 * setOption("InterpolateLines",boolean).
	 */
	public static boolean interpolate = true;
	// default values for new installations; values will be then saved in prefs
	private static int defaultFontSize = Prefs.getInt(PREFS_FONT_SIZE, FONT_SIZE);
	/** Font family applied to new/changed plots via the "Font..." picker, or null/empty for the built-in default. */
	private static String defaultFontFamily = Prefs.get(PREFS_FONT_NAME, "");
	/**
	 * Default sizes for the frame/number font, axis label font and legend font of new
	 * plots, set from Axis Options/Legend. -1 means "not explicitly customized" -
	 * follow the general Plot Defaults font size live instead of a frozen snapshot of
	 * it, the same way defaultLegendFontFamily falls back to the general font family.
	 */
	private static int defaultNumberFontSize = Prefs.getInt(PREFS_NUMBER_FONT_SIZE, -1);
	private static int defaultLabelFontSize = Prefs.getInt(PREFS_LABEL_FONT_SIZE, -1);
	private static int defaultLegendFontSize = Prefs.getInt(PREFS_LEGEND_FONT_SIZE, -1);
	/** Font family for new plots' legend, or null/empty to use the general default font family. */
	private static String defaultLegendFontFamily = Prefs.get(PREFS_LEGEND_FONT_NAME, "");
	/** The width of the plot (without frame) in pixels. */
	public static int plotWidth = WIDTH;
	/** The height of the plot in pixels. */
	public static int plotHeight = HEIGHT;
	/**
	 * The plot text size, can be overridden by Plot.setFont, Plot.setFontSize,
	 * Plot.setXLabelFont etc.
	 */
	public static int fontSize = defaultFontSize;
	/**
	 * Have axes with no grid lines. If both noGridLines and noTicks are true, only
	 * min&max value of the axes are given
	 */
	public static boolean noGridLines;
	/**
	 * Have axes with no ticks. If both noGridLines and noTicks are true, only
	 * min&max value of the axes are given
	 */
	public static boolean noTicks;
	private static final String OPTIONS = "pp.options";
	private static final int SAVE_X_VALUES = 1;
	private static final int AUTO_CLOSE = 2;
	private static final int LIST_VALUES = 4;
	private static final int INTERPOLATE = 8;
	private static final int NO_GRID_LINES = 16;
	private static final int NO_TICKS = 32;
	private static String moreButtonLabel = "More " + '\u00bb';
	private static String dataButtonLabel = "Data " + '\u00bb';
	boolean wasActivated; // true after window has been activated once, needed by PlotCanvas
	private org.eclipse.swt.widgets.Button list, data, more, live;
	org.eclipse.swt.widgets.Menu dataPopupMenu;
	org.eclipse.swt.widgets.Menu morePopupMenu;
	// private org.eclipse.swt.widgets.PopupMenu dataPopupMenu, morePopupMenu;
	private static final int NUM_MENU_ITEMS = 20; // how many menu items we have in total
	private org.eclipse.swt.widgets.MenuItem[] menuItems = new org.eclipse.swt.widgets.MenuItem[NUM_MENU_ITEMS];
	private Label statusLabel;
	private String userStatusText;
	private static String defaultDirectory = null;
	private static int options;
	private int defaultDigits = -1;
	private int markSize = 5;
	private static Plot staticPlot;
	private Plot plot;
	private PlotMaker plotMaker;
	private ImagePlus srcImp; // the source image for live plotting
	private Thread bgThread; // thread for plotting (in the background)
	private boolean doUpdate; // tells the background thread to update
	private Roi[] rangeArrowRois; // the overlays (arrows etc) for changing the range. Note: #10-15 must
									// correspond to PlotDialog.dialogType!
	private boolean rangeArrowsVisible;
	private int activeRangeArrow = -1;
	public Composite bottomPanel;
	private org.eclipse.swt.graphics.Font font;
	private org.eclipse.swt.graphics.Font fontLivePlot;
	private MenuItem item;
	private static Color inactiveRangeArrowColor = Color.GRAY;
	private static Color inactiveRangeRectColor = new Color(0x20404040, true); // transparent gray
	private static Color activeRangeArrowColor = Color.RED;
	private static Color activeRangeRectColor = new Color(0x18ff0000, true); // transparent red
	// static initializer
	static {
		options = Prefs.getInt(OPTIONS, SAVE_X_VALUES);
		autoClose = (options & AUTO_CLOSE) != 0;
		plotWidth = Prefs.getInt(PREFS_WIDTH, WIDTH);
		plotHeight = Prefs.getInt(PREFS_HEIGHT, HEIGHT);
		Dimension screen = IJ.getScreenSize();
		if(plotWidth > screen.width && plotHeight > screen.height) {
			plotWidth = WIDTH;
			plotHeight = HEIGHT;
		}
	}

	/**
	 * @deprecated replaced by the Plot class.
	 */
	public PlotWindow(String title, String xLabel, String yLabel, float[] xValues, float[] yValues) {

		super(createImage(title, xLabel, yLabel, xValues, yValues));
		plot = staticPlot;
		((PlotCanvas)getCanvas()).setPlot(plot);
	}

	/**
	 * @deprecated replaced by the Plot class.
	 */
	public PlotWindow(String title, String xLabel, String yLabel, double[] xValues, double[] yValues) {

		this(title, xLabel, yLabel, Tools.toFloat(xValues), Tools.toFloat(yValues));
	}

	/**
	 * Creates a PlotWindow from a given ImagePlus with a Plot object. (called when
	 * reading an ImagePlus with an associated plot from a file)
	 */
	public PlotWindow(ImagePlus imp, Plot plot) {

		super(imp);
		((PlotCanvas)getCanvas()).setPlot(plot);
		this.plot = plot;
		draw();
	}

	/** Creates a PlotWindow from a Plot object. */
	PlotWindow(Plot plot) {

		super(plot.getImagePlus());
		PlotCanvas plo = (PlotCanvas)getCanvas();
		plo.setPlot(plot);
		this.plot = plot;
		draw();
	}

	/**
	 * Called by the constructor to generate the image the plot will be drawn on.
	 * This is a static method because constructors cannot call instance methods.
	 */
	static ImagePlus createImage(String title, String xLabel, String yLabel, float[] xValues, float[] yValues) {

		staticPlot = new Plot(title, xLabel, yLabel, xValues, yValues);
		return new ImagePlus(title, staticPlot.getBlankProcessor());
	}

	/**
	 * Sets the x-axis and y-axis range.
	 * 
	 * @deprecated use the corresponding method of the Plot class
	 */
	public void setLimits(double xMin, double xMax, double yMin, double yMax) {

		plot.setLimits(xMin, xMax, yMin, yMax);
	}

	/**
	 * Adds a set of points to the plot or adds a curve if shape is set to LINE.
	 * Note that there are more options available by using the methods of the Plot
	 * class instead.
	 * 
	 * @param x
	 *            the x-coodinates
	 * @param y
	 *            the y-coodinates
	 * @param shape
	 *            Plot.CIRCLE, X, BOX, TRIANGLE, CROSS, LINE etc.
	 * @deprecated use the corresponding method of the Plot class
	 */
	public void addPoints(float[] x, float[] y, int shape) {

		plot.addPoints(x, y, shape);
	}

	/**
	 * Adds a set of points to the plot using double arrays. Must be called before
	 * the plot is displayed. Note that there are more options available by using
	 * the methods of the Plot class instead.
	 * 
	 * @deprecated use the corresponding method of the Plot class
	 */
	public void addPoints(double[] x, double[] y, int shape) {

		addPoints(Tools.toFloat(x), Tools.toFloat(y), shape);
	}

	/**
	 * Adds vertical error bars to the plot. Must be called before the plot is
	 * displayed. Note that there are more options available by using the methods of
	 * the Plot class instead.
	 * 
	 * @deprecated use the corresponding method of the Plot class
	 */
	public void addErrorBars(float[] errorBars) {

		plot.addErrorBars(errorBars);
	}

	/**
	 * Draws a label. Note that there are more options available by using the
	 * methods of the Plot class instead.
	 * 
	 * @deprecated use the corresponding method of the Plot class
	 */
	public void addLabel(double x, double y, String label) {

		plot.addLabel(x, y, label);
	}

	/**
	 * Changes the drawing color. The frame and labels are always drawn in black.
	 * Must be called before the plot is displayed. Note that there are more options
	 * available by using the methods of the Plot class instead.
	 * 
	 * @deprecated use the corresponding method of the Plot class
	 */
	public void setColor(Color c) {

		plot.setColor(c);
	}

	/**
	 * Changes the line width. Must be called before the plot is displayed. Note
	 * that there are more options available by using the methods of the Plot class
	 * instead.
	 * 
	 * @deprecated use the corresponding method of the Plot class
	 */
	public void setLineWidth(int lineWidth) {

		plot.setLineWidth(lineWidth);
	}

	/**
	 * Changes the font. Must be called before the plot is displayed. Note that
	 * there are more options available by using the methods of the Plot class
	 * instead.
	 * 
	 * @deprecated use the corresponding method of the Plot class
	 */
	public void changeFont(Font font) {

		plot.changeFont(font);
	}

	/** Displays the plot. */
	public void draw() {

		bottomPanel = new Composite(super.parentComposite, SWT.NONE);
		bottomPanel.setLayoutData(new GridData(SWT.FILL, SWT.FILL, false, false, 1, 1));
		GridLayout gl_composite = new GridLayout(6, false);
		gl_composite.verticalSpacing = 0;
		gl_composite.horizontalSpacing = 0;
		gl_composite.marginHeight = 0;
		gl_composite.marginWidth = 0;
		bottomPanel.setLayout(gl_composite);
		// int hgap = IJ.isMacOSX() ? 1 : 5;
		list = new org.eclipse.swt.widgets.Button(bottomPanel, SWT.NONE);
		list.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, false, false, 1, 1));
		list.setText(" List ");
		list.addSelectionListener(new SelectionAdapter() {

			@Override
			public void widgetSelected(SelectionEvent e) {

				actionPerformed(e);
			}
		});
		// list.addActionListener(this);
		// bottomPanel.add(list);
		// bottomPanel.setLayout(new FlowLayout(FlowLayout.RIGHT,hgap,0));
		data = new org.eclipse.swt.widgets.Button(bottomPanel, SWT.NONE);
		data.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, false, false, 1, 1));
		data.setText(dataButtonLabel);
		data.addSelectionListener(new SelectionAdapter() {

			@Override
			public void widgetSelected(SelectionEvent e) {

				actionPerformed(e);
			}
		});
		// data.addActionListener(this);
		// bottomPanel.add(data);
		more = new org.eclipse.swt.widgets.Button(bottomPanel, SWT.NONE);
		more.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, false, false, 1, 1));
		more.setText(moreButtonLabel);
		// more.addActionListener(this);
		// bottomPanel.add(more);
		if(plot != null && plot.getPlotMaker() != null) {
			live = new org.eclipse.swt.widgets.Button(bottomPanel, SWT.NONE);
			live.setText("Live");
			live.addSelectionListener(new SelectionAdapter() {

				@Override
				public void widgetSelected(SelectionEvent e) {

					actionPerformed(e);
				}
			});
			// live.addActionListener(this);
			// bottomPanel.add(live);
		}
		statusLabel = new Label(bottomPanel, SWT.NONE);
		statusLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, true, 2, 1));
		statusLabel.setText("");
		// statusLabel = new Label();
		// statusLabel.setFont(new Font("Monospaced", Font.PLAIN, 12));
		statusLabel.setBackground(new org.eclipse.swt.graphics.Color(220, 220, 220));
		// bottomPanel.add(statusLabel);
		// add(bottomPanel);
		/* install SWT popup menus! */
		getDataPopupMenu(data);
		getMorePopupMenu(more);
		plot.draw();
		/*
		 * LayoutManager lm = getLayout(); if (lm instanceof ImageLayout) ((ImageLayout)
		 * lm).ignoreNonImageWidths(true); // don't expand size to make the panel fit //
		 * GUI.scale(bottomPanel);
		 */
		// maximizeCoordinatesLabelWidth();
		super.parentComposite.layout();
		ImageProcessor ip = plot.getProcessor();
		boolean ipIsColor = ip instanceof ColorProcessor;
		boolean impIsColor = imp.getProcessor() instanceof ColorProcessor;
		if(ipIsColor != impIsColor)
			imp.setProcessor(null, ip);
		else
			imp.updateAndDraw();
		if(listValues)
			showList(/* useLabels= */false);
		else
			ic.requestFocus(); // have focus on the canvas, not the button, so that pressing the space bar
								// allows panning
		super.parentComposite.layout();
		if(Prefs.autoLivePlots && bgThread == null)
			enableLivePlot();
	}

	/**
	 * Sets the Plot object shown in this PlotWindow. Does not update the window.
	 */
	public void setPlot(Plot plot) {

		this.plot = plot;
		((PlotCanvas)getCanvas()).setPlot(plot);
	}

	/** Releases the resources used by this PlotWindow */
	public void dispose() {

		if(plot != null)
			plot.dispose();
		disableLivePlot();
		plot = null;
		plotMaker = null;
		srcImp = null;
		// super.shell.close();
	}

	/**
	 * Called when the window is activated (WindowListener) Window layout is
	 * finished at latest a few millisec after windowActivated, then the
	 * 'wasActivated' boolean is set to tell the ImageCanvas that resize events
	 * should lead to resizing the canvas (before, creating the layout can lead to
	 * resize events)
	 */
	public void windowActivated(WindowEvent e) {

		super.windowActivated(e);
		if(!wasActivated) {
			new Thread(new Runnable() {

				public void run() {

					IJ.wait(50); // sometimes, window layout is done only a few millisec after windowActivated
					wasActivated = true;
				}
			}).start();
		}
	}

	/** Called when the canvas is resized */
	void canvasResized() {

		if(plot == null)
			return;
		/*
		 * Dimension d1 = getExtraSize(); Dimension d2 = plot.getMinimumSize();
		 * setMinimumSize(new Dimension(d1.width + d2.width, d1.height + d2.height));
		 */
		maximizeCoordinatesLabelWidth();
	}

	/**
	 * Maximizes the width for the coordinate&status readout field and its parent
	 * bottomPanel
	 */
	void maximizeCoordinatesLabelWidth() {

		/*
		 * Insets insets = getInsets(); // by default, left & right insets are 0 anyhow
		 * Composite parent = statusLabel.getParent(); // the bottomPanel, has insets of
		 * 0 //if (!parent.isValid()) // parent.validate(); int cWidth = getWidth() - 2
		 * * HGAP - statusLabel.x; int cHeight = statusLabel.getPreferredSize().height;
		 * statusLabel.setPreferredSize(new Dimension(cWidth, cHeight));
		 * parent.setSize(getWidth() - 2 * HGAP, parent.getHeight());
		 */
	}

	/**
	 * Shows the text in the coordinate&status readout field at the bottom. This
	 * text may get temporarily replaced for 'tooltips' (mouse over range arrows
	 * etc.). Call with a null argument to enable coordinate readout again.
	 */
	public void showStatus(String text) {

		userStatusText = text;
		if(statusLabel != null)
			statusLabel.setText(text == null ? "" : text);
	}

	/**
	 * Names for popupMenu items. Update NUM_MENU_ITEMS at the top when adding new
	 * ones!
	 */
	private static int SAVE = 0, COPY = 1, COPY_ALL = 2, LIST_SIMPLE = 3,
			ADD_FROM_TABLE = 4, ADD_FROM_PLOT = 5, ADD_FIT = 6, // data menu
			SET_RANGE = 7, PREV_RANGE = 8, RESET_RANGE = 9, FIT_RANGE = 10, // the rest is in the more menu
			ZOOM_SELECTION = 11, AXIS_OPTIONS = 12, LEGEND = 13, STYLE = 14,
			TEMPLATE = 15, RESET_PLOT = 16, FREEZE = 17, HI_RESOLUTION = 18,
			PROFILE_PLOT_OPTIONS = 19;
	// the following commands are disabled when the plot is frozen
	private static int[] DISABLED_WHEN_FROZEN = new int[]{ADD_FROM_TABLE, ADD_FROM_PLOT, ADD_FIT, SET_RANGE, PREV_RANGE, RESET_RANGE, FIT_RANGE, ZOOM_SELECTION, AXIS_OPTIONS, LEGEND, STYLE, RESET_PLOT};

	/**
	 * Prepares and returns the popupMenu of the Data>> button
	 * 
	 * @param data
	 */
	org.eclipse.swt.widgets.Menu getDataPopupMenu(Button data) {

		dataPopupMenu = new org.eclipse.swt.widgets.Menu(data);
		data.setMenu(dataPopupMenu);
		data.addSelectionListener(new SelectionAdapter() {

			@Override
			public void widgetSelected(SelectionEvent e) {

				dataPopupMenu.setVisible(true);
			}
		});
		// dataPopupMenu = new PopupMenu();
		// GUI.scalePopupMenu(dataPopupMenu);
		menuItems[SAVE] = addSwtPopupItem(dataPopupMenu, "Save Data...");
		menuItems[COPY] = addSwtPopupItem(dataPopupMenu, "Copy 1st Data Set");
		menuItems[COPY_ALL] = addSwtPopupItem(dataPopupMenu, "Copy All Data");
		menuItems[LIST_SIMPLE] = addSwtPopupItem(dataPopupMenu, "List (Simple Headings)");
		new org.eclipse.swt.widgets.MenuItem(dataPopupMenu, SWT.SEPARATOR);
		menuItems[ADD_FROM_TABLE] = addSwtPopupItem(dataPopupMenu, "Add from Table...");
		menuItems[ADD_FROM_PLOT] = addSwtPopupItem(dataPopupMenu, "Add from Plot...");
		menuItems[ADD_FIT] = addSwtPopupItem(dataPopupMenu, "Add Fit...");
		return dataPopupMenu;
	}

	/** Prepares and returns the popupMenu of the More>> button */
	org.eclipse.swt.widgets.Menu getMorePopupMenu(Button more) {

		org.eclipse.swt.widgets.Menu morePopupMenu = new org.eclipse.swt.widgets.Menu(more);
		more.setMenu(morePopupMenu);
		more.addSelectionListener(new SelectionAdapter() {

			@Override
			public void widgetSelected(SelectionEvent e) {

				morePopupMenu.setVisible(true);
			}
		});
		// morePopupMenu = new PopupMenu();
		// GUI.scalePopupMenu(morePopupMenu);
		menuItems[SET_RANGE] = addSwtPopupItem(morePopupMenu, "Set Range...");
		menuItems[PREV_RANGE] = addSwtPopupItem(morePopupMenu, "Previous Range");
		menuItems[RESET_RANGE] = addSwtPopupItem(morePopupMenu, "Reset Range");
		menuItems[FIT_RANGE] = addSwtPopupItem(morePopupMenu, "Set Range to Fit All");
		menuItems[ZOOM_SELECTION] = addSwtPopupItem(morePopupMenu, "Zoom to Selection");
		new org.eclipse.swt.widgets.MenuItem(morePopupMenu, SWT.SEPARATOR);
		menuItems[AXIS_OPTIONS] = addSwtPopupItem(morePopupMenu, "Axis Options...");
		menuItems[LEGEND] = addSwtPopupItem(morePopupMenu, "Legend...");
		menuItems[STYLE] = addSwtPopupItem(morePopupMenu, "Contents Style...");
		menuItems[TEMPLATE] = addSwtPopupItem(morePopupMenu, "Use Template...");
		menuItems[RESET_PLOT] = addSwtPopupItem(morePopupMenu, "Reset Format");
		menuItems[FREEZE] = addSwtPopupItem(morePopupMenu, "Freeze Plot", true);
		menuItems[HI_RESOLUTION] = addSwtPopupItem(morePopupMenu, "High-Resolution Plot...");
		new org.eclipse.swt.widgets.MenuItem(morePopupMenu, SWT.SEPARATOR);
		menuItems[PROFILE_PLOT_OPTIONS] = addSwtPopupItem(morePopupMenu, "Plot Defaults...");
		return morePopupMenu;
	}

	org.eclipse.swt.widgets.MenuItem addSwtPopupItem(org.eclipse.swt.widgets.Menu popupMenu, String s) {

		return addSwtPopupItem(popupMenu, s, false);
	}

	org.eclipse.swt.widgets.MenuItem addSwtPopupItem(org.eclipse.swt.widgets.Menu popupMenu, String s, boolean isCheckboxItem) {

		if(isCheckboxItem) {
			item = new org.eclipse.swt.widgets.MenuItem(popupMenu, SWT.CHECK);
			item.setText(s);
			item.addSelectionListener(new SelectionListener() {

				public void widgetSelected(SelectionEvent e) {

					item.setSelection(!item.getSelection());
					itemStateChanged(e);
				}

				public void widgetDefaultSelected(SelectionEvent e) {

				}
			});
		} else {
			item = new org.eclipse.swt.widgets.MenuItem(popupMenu, SWT.NONE);
			// item.setSelection(checkBoxItem.getState());
			item.setText(s);
			item.addSelectionListener(new SelectionListener() {

				public void widgetSelected(SelectionEvent e) {

					actionPerformed(e);
				}

				public void widgetDefaultSelected(SelectionEvent e) {

				}
			});
		}
		return item;
	}
	/*
	 * MenuItem addPopupItem(PopupMenu popupMenu, String s) { return
	 * addPopupItem(popupMenu, s, false); } MenuItem addPopupItem(PopupMenu
	 * popupMenu, String s, boolean isCheckboxItem) { MenuItem mi = null; if
	 * (isCheckboxItem) { mi = new CheckboxMenuItem(s); ((CheckboxMenuItem)
	 * mi).addItemListener(this); } else { mi = new MenuItem(s);
	 * mi.addActionListener(this); } popupMenu.add(mi); return mi; }
	 */

	/** Called if user has activated a button or popup menu item */
	public void actionPerformed(SelectionEvent e) {

		try {
			Object b = e.getSource();
			if(b == live)
				toggleLivePlot();
			else if(b == list)
				showList(/* useLabels= */true);
			else if(b == data) {
				enableDisableMenuItems();
				// dataPopupMenu.show((Component) b, 1, 1);
			} else if(b == more) {
				enableDisableMenuItems();
				// morePopupMenu.show((Component) b, 1, 1);
			} else if(b == menuItems[SAVE])
				saveAsText();
			else if(b == menuItems[COPY])
				copyToClipboard(false);
			else if(b == menuItems[COPY_ALL])
				copyToClipboard(true);
			else if(b == menuItems[LIST_SIMPLE])
				showList(/* useLabels= */false);
			else if(b == menuItems[ADD_FROM_TABLE])
				new PlotContentsDialog(plot, PlotContentsDialog.ADD_FROM_TABLE).showDialog(this.shell);
			else if(b == menuItems[ADD_FROM_PLOT])
				new PlotContentsDialog(plot, PlotContentsDialog.ADD_FROM_PLOT).showDialog(this.shell);
			else if(b == menuItems[ADD_FIT])
				new PlotContentsDialog(plot, PlotContentsDialog.ADD_FIT).showDialog(this.shell);
			else if(b == menuItems[ZOOM_SELECTION]) {
				if(imp != null && imp.getRoi() != null && imp.getRoi().isArea())
					plot.zoomToRect(imp.getRoi().getBounds());
			} else if(b == menuItems[SET_RANGE])
				new PlotDialog(plot, PlotDialog.SET_RANGE).showDialog(this.shell);
			else if(b == menuItems[PREV_RANGE])
				plot.setPreviousMinMax();
			else if(b == menuItems[RESET_RANGE])
				plot.setLimitsToDefaults(true);
			else if(b == menuItems[FIT_RANGE])
				plot.setLimitsToFit(true);
			else if(b == menuItems[AXIS_OPTIONS])
				new PlotDialog(plot, PlotDialog.AXIS_OPTIONS).showDialog(this.shell);
			else if(b == menuItems[LEGEND])
				new PlotDialog(plot, PlotDialog.LEGEND).showDialog(this.shell);
			else if(b == menuItems[STYLE])
				new PlotContentsDialog(plot, PlotContentsDialog.STYLE).showDialog(this.shell);
			else if(b == menuItems[TEMPLATE])
				new PlotDialog(plot, PlotDialog.TEMPLATE).showDialog(this.shell);
			else if(b == menuItems[RESET_PLOT]) {
				/*
				 * "Reset Format" means back to ImageJ's true built-in defaults (Arial,
				 * FONT_SIZE=14) for EVERY font (frame/numbers, labels, legend), not
				 * whatever is currently in Plot Defaults - that includes font family,
				 * which the earlier fix wrongly kept pointed at the (customized) default
				 * family, so the legend never actually looked reset.
				 * Also clear the persisted Plot Defaults customizations themselves, so
				 * this reset actually sticks - otherwise a plot created after restarting
				 * would still pick up the old customized defaults, since Plot Defaults
				 * and this per-plot reset were otherwise independent.
				 */
				PlotWindow.setDefaultFontFamily("Arial");
				PlotWindow.setDefaultFontSize(FONT_SIZE);
				PlotWindow.setDefaultNumberFontSize(FONT_SIZE);
				PlotWindow.setDefaultLabelFontSize(FONT_SIZE);
				PlotWindow.setDefaultLegendFontFamily("Arial");
				PlotWindow.setDefaultLegendFontSize(FONT_SIZE);
				plot.setFont('f', new Font("Arial", Font.PLAIN, FONT_SIZE));
				plot.setXLabelFont(new Font("Arial", Font.PLAIN, FONT_SIZE));
				plot.setYLabelFont(new Font("Arial", Font.PLAIN, FONT_SIZE));
				if(plot.getFont('l') != null)
					plot.setFont('l', new Font("Arial", Font.PLAIN, FONT_SIZE));
				plot.setFormatFlags(Plot.getDefaultFlags());
				plot.setFrameSize(plotWidth, plotHeight); // updates the image only when size changed
				plot.updateImage();
				/*
				 * The plot's pixel size can shrink/grow here (smaller/larger margins for the
				 * reset font), but nothing tells the surrounding window to relayout for that
				 * unless the user actually drags the shell border - resizeControl() is the
				 * exact method ImageWindow's own resize listener calls in that case, so call
				 * it directly to get the same correct layout without requiring a manual resize.
				 */
				resizeControl();
			} else if(b == menuItems[HI_RESOLUTION])
				new PlotDialog(plot, PlotDialog.HI_RESOLUTION).showDialog(this.shell);
			else if(b == menuItems[PROFILE_PLOT_OPTIONS])
				IJ.doCommand("Plots...");
			ic.requestFocus(); // have focus on the canvas, not the button, so that pressing the space bar
								// allows panning
		} catch(Exception ex) {
			IJ.handleException(ex);
		}
	}

	private void enableDisableMenuItems() {

		boolean frozen = plot.isFrozen(); // prepare menu according to 'frozen' state of plot
		((org.eclipse.swt.widgets.MenuItem)menuItems[FREEZE]).setSelection(frozen);
		for(int i : DISABLED_WHEN_FROZEN)
			menuItems[i].setEnabled(!frozen);
		if(!PlotContentsDialog.tableWindowExists())
			menuItems[ADD_FROM_TABLE].setEnabled(false);
		if(plot.getDataObjectDesignations().length == 0)
			menuItems[ADD_FIT].setEnabled(false);
	}

	/** Called if the user activates/deactivates a CheckboxMenuItem */
	public void itemStateChanged(SelectionEvent e) {

		if(e.getSource() == menuItems[FREEZE]) {
			boolean frozen = ((org.eclipse.swt.widgets.MenuItem)menuItems[FREEZE]).getSelection();
			// System.out.println(frozen);
			plot.setFrozen(frozen);
		}
	}

	/**
	 * Updates the X and Y values when the mouse is moved and, if appropriate,
	 * shows/hides the overlay with the triangular buttons for changing the axis
	 * range limits. Overrides mouseMoved() in ImageWindow.
	 *
	 * @see ij.gui.ImageWindow#mouseMoved
	 */
	public void mouseMoved(int x, int y) {

		super.mouseMoved(x, y);
		if(plot == null)
			return;
		String statusText = null; // coordinate readout, status or tooltip, will be shown in coordinate&status
									// line
		// arrows and other symbols for modifying the plot range
		if(x < plot.leftMargin || y > plot.topMargin + plot.frameHeight) {
			if(!rangeArrowsVisible && !plot.isFrozen())
				showRangeArrows();
			if(activeRangeArrow < 0) // mouse is not on one of the symbols, ignore (nothing to display)
			{
			} else if(activeRangeArrow < 8) // mouse over an arrow: 0,3,4,7 for increase, 1,2,5,6 for decrease
				statusText = ((activeRangeArrow + 1) & 0x02) != 0 ? "Decrease Range" : "Increase Range";
			else if(activeRangeArrow == 8) // it's the 'R' icon
				statusText = "Reset Range";
			else if(activeRangeArrow == 9) // it's the 'F' icon
				statusText = "Full Range (Fit All)";
			else if(activeRangeArrow >= 10 && activeRangeArrow < 14) // space between arrow-pairs for single number
				statusText = "Set limit...";
			else if(activeRangeArrow >= 14)
				statusText = "Axis Range & Options...";
			boolean repaint = false;
			if(activeRangeArrow >= 0 && !rangeArrowRois[activeRangeArrow].contains(x, y)) {
				rangeArrowRois[activeRangeArrow].setFillColor(activeRangeArrow < 10 ? inactiveRangeArrowColor : inactiveRangeRectColor);
				repaint = true; // de-highlight arrow where cursor has moved out
				activeRangeArrow = -1;
			}
			if(activeRangeArrow < 0) { // no currently highlighted arrow, do we have a new one?
				int i = getRangeArrowIndex(x, y);
				if(i >= 0) { // we have an arrow or symbol at cursor position
					rangeArrowRois[i].setFillColor(i < 14 ? activeRangeArrowColor : activeRangeRectColor);
					activeRangeArrow = i;
					repaint = true;
				}
			}
			if(repaint)
				ic.repaint();
		} else if(rangeArrowsVisible)
			hideRangeArrows();
		if(statusText == null)
			statusText = userStatusText != null ? userStatusText : plot.getCoordinates(x, y);
		if(statusLabel != null)
			statusLabel.setText(statusText);
	}

	/** Called by PlotCanvas */
	void mouseExit(org.eclipse.swt.events.MouseEvent e) {

		if(rangeArrowsVisible)
			hideRangeArrows();
	}

	@Override
	public void mouseScrolled(MouseEvent e) {

		mouseWheelMoved(e);
	}

	/**
	 * Mouse wheel: zooms when shift or ctrl is pressed, scrolls in x if space bar
	 * down, in y otherwise.
	 */
	public synchronized void mouseWheelMoved(MouseEvent e) {

		if(plot.isFrozen() || !(ic instanceof PlotCanvas)) { // frozen plots are like normal images
			super.mouseScrolled(e);
			return;
		}
		int rotation = e.count;
		int amount = e.count;
		if(e.x < plot.leftMargin || e.x > plot.leftMargin + plot.frameWidth)// n__
			return;
		if(e.y < plot.topMargin || e.y > plot.topMargin + plot.frameHeight)
			return;
		boolean ctrl = (e.stateMask & SWT.CONTROL) != 0;
		if(amount < 1)
			amount = 1;
		if(rotation == 0)
			return;
		if(ctrl || IJ.shiftKeyDown()) {
			double zoomFactor = rotation < 0 ? Math.pow(2, 0.2) : Math.pow(0.5, 0.2);
			Point loc = ic.getCursorLoc();
			int x = ic.screenX(loc.x);
			int y = ic.screenY(loc.y);
			((PlotCanvas)ic).zoom(x, y, zoomFactor);
		} else if(IJ.spaceBarDown())
			plot.scroll(rotation * amount * Math.max(ic.imageWidth / 50, 1), 0);
		else
			plot.scroll(0, rotation * amount * Math.max(ic.imageHeight / 50, 1));
	}

	/**
	 * Creates an overlay with triangular buttons and othr symbols for changing the
	 * axis range limits and shows it
	 */
	void showRangeArrows() {

		if(imp == null)
			return;
		hideRangeArrows(); // in case we have old arrows from a different plot size or so
		rangeArrowRois = new Roi[4 * 2 + 2 + 4 + 2]; // 4 arrows per axis, + 'Reset' and 'Fit All' icons, + 4 numerical
														// input boxes + 2 axes
		int i = 0;
		int height = imp.getHeight();
		int arrowH = plot.topMargin < 14 ? 6 : 8; // height of arrows and distance between them; base is twice that
													// value
		float[] yP = new float[]{height - arrowH / 2, height - 3 * arrowH / 2, height - 5 * arrowH / 2 - 0.1f};
		for(float x : new float[]{plot.leftMargin, plot.leftMargin + plot.frameWidth}) { // create arrows for x axis
			float[] x0 = new float[]{x - arrowH / 2, x - 3 * arrowH / 2 - 0.1f, x - arrowH / 2};
			rangeArrowRois[i++] = new PolygonRoi(x0, yP, 3, Roi.POLYGON);
			float[] x1 = new float[]{x + arrowH / 2, x + 3 * arrowH / 2 + 0.1f, x + arrowH / 2};
			rangeArrowRois[i++] = new PolygonRoi(x1, yP, 3, Roi.POLYGON);
		}
		float[] xP = new float[]{arrowH / 2 - 0.1f, 3 * arrowH / 2, 5 * arrowH / 2 + 0.1f};
		for(float y : new float[]{plot.topMargin + plot.frameHeight, plot.topMargin}) { // create arrows for y axis
			float[] y0 = new float[]{y + arrowH / 2, y + 3 * arrowH / 2 + 0.1f, y + arrowH / 2};
			rangeArrowRois[i++] = new PolygonRoi(xP, y0, 3, Roi.POLYGON);
			float[] y1 = new float[]{y - arrowH / 2, y - 3 * arrowH / 2 - 0.1f, y - arrowH / 2};
			rangeArrowRois[i++] = new PolygonRoi(xP, y1, 3, Roi.POLYGON);
		}
		Font theFont = new Font("SansSerif", Font.BOLD, 13);
		TextRoi txtRoi = new TextRoi(1, height - 19, "\u2009R\u2009", theFont); // thin spaces to make roi slightly
																				// wider
		rangeArrowRois[8] = txtRoi;
		TextRoi txtRoi2 = new TextRoi(20, height - 19, "\u2009F\u2009", theFont);
		rangeArrowRois[9] = txtRoi2;
		rangeArrowRois[10] = new Roi(plot.leftMargin - arrowH / 2 + 1, height - 5 * arrowH / 2, arrowH - 2, arrowH * 2);// numerical
																														// box
																														// left
		rangeArrowRois[11] = new Roi(plot.leftMargin + plot.frameWidth - arrowH / 2 + 1, height - 5 * arrowH / 2, arrowH - 2, arrowH * 2);// numerical box right
		rangeArrowRois[12] = new Roi(arrowH / 2, plot.topMargin + plot.frameHeight - arrowH / 2 + 1, arrowH * 2, arrowH - 2);// numerical box bottom
		rangeArrowRois[13] = new Roi(arrowH / 2, plot.topMargin - arrowH / 2 + 1, arrowH * 2, arrowH - 2);// numerical
																											// box top
		int topMargin = plot.topMargin;
		int bottomMargin = topMargin + plot.frameHeight;
		int leftMargin = plot.leftMargin;
		int rightMargin = plot.leftMargin + plot.frameWidth;
		rangeArrowRois[14] = new Roi(leftMargin, bottomMargin + 2, // area to click for x axis options
				rightMargin - leftMargin + 1, 2 * arrowH);
		rangeArrowRois[15] = new Roi(leftMargin - 2 * arrowH - 2, topMargin, // area to click for y axis options
				2 * arrowH, bottomMargin - topMargin + 1);
		Overlay ovly = imp.getOverlay();
		if(ovly == null)
			ovly = new Overlay();
		for(Roi roi : rangeArrowRois) {
			if(roi instanceof PolygonRoi)
				roi.setFillColor(inactiveRangeArrowColor);
			else if(roi instanceof TextRoi) {
				roi.setStrokeColor(Color.WHITE);
				roi.setFillColor(inactiveRangeArrowColor);
			} else
				roi.setFillColor(inactiveRangeRectColor); // transparent gray for single number boxes and axis range
			ovly.add(roi);
		}
		imp.setOverlay(ovly);
		ic.repaint();
		rangeArrowsVisible = true;
	}

	public void hideRangeArrows() {

		if(imp == null || rangeArrowRois == null)
			return;
		Overlay ovly = imp.getOverlay();
		if(ovly == null)
			return;
		for(Roi roi : rangeArrowRois)
			ovly.remove(roi);
		ic.repaint();
		rangeArrowsVisible = false;
		activeRangeArrow = -1;
	}

	/**
	 * Returns the index of the range-modifying symbol or axis at the cursor
	 * position x,y, or -1 of none. Index numbers for arrows start with 0 at the
	 * 'down' arrow of the lower side of the x axis and end with 7 the up arrow at
	 * the upper side of the y axis. Numbers 8 & 9 are for "Reset Range" and "Fit
	 * All"; numbers 10-13 for a dialog to set a single limit, and 14-15 for the
	 * axis options.
	 */
	int getRangeArrowIndex(int x, int y) {

		if(!rangeArrowsVisible)
			return -1;
		for(int i = 0; i < rangeArrowRois.length; i++)
			if(rangeArrowRois[i].getBounds().contains(x, y))
				return i;
		return -1;
	}

	/** Shows the data of the backing plot in a Textwindow with columns */
	void showList(boolean useLabels) {

		ResultsTable rt = plot.getResultsTable(saveXValues, useLabels);
		if(rt == null)
			return;
		rt.show("Plot Values");
		if(autoClose) {
			imp.changes = false;
			close();
		}
	}

	/**
	 * Returns the plot values with simple headings (X, Y, Y1 etc, not the labels)
	 * as a ResultsTable. Use plot.getResultsTableWithLabels for a table with data
	 * set labels as column headings
	 */
	public ResultsTable getResultsTable() {

		return plot.getResultsTable(saveXValues);
	}

	/** creates the data that fills the showList() function values */
	private String getValuesAsString() {

		ResultsTable rt = getResultsTable();
		StringBuffer sb = new StringBuffer();
		for(int i = 0; i < rt.size(); i++) {
			sb.append(rt.getRowAsString(i));
			sb.append("\n");
		}
		return sb.toString();
	}

	/** Saves the data of the plot in a text file */
	void saveAsText() {

		if(plot.getXValues() == null) {
			IJ.error("Plot has no data");
			return;
		}
		SaveDialog sd = new SaveDialog("Save as Text", "Values", Prefs.defaultResultsExtension());
		String name = sd.getFileName();
		if(name == null)
			return;
		String directory = sd.getDirectory();
		IJ.wait(250); // give system time to redraw ImageJ window
		IJ.showStatus("Saving plot values...");
		ResultsTable rt = plot.getResultsTable(/* writeFirstXColumn= */saveXValues, /* useLabels= */true);
		try {
			rt.saveAs(directory + name);
		} catch(IOException e) {
			IJ.error("" + e);
			return;
		}
		if(autoClose) {
			imp.changes = false;
			close();
		}
	}

	/** Copy the first dataset or all values to the clipboard */
	void copyToClipboard(boolean writeAllColumns) {

		float[] xValues = plot.getXValues();
		float[] yValues = plot.getYValues();
		if(xValues == null)
			return;
		org.eclipse.swt.dnd.Clipboard cb = new org.eclipse.swt.dnd.Clipboard(Display.getDefault());
		/*
		 * Clipboard systemClipboard = null; try { systemClipboard =
		 * getToolkit().getSystemClipboard(); } catch (Exception e) { systemClipboard =
		 * null; }
		 */
		/*
		 * if (cb == null) { IJ.error("Unable to copy to Clipboard."); return; }
		 */
		IJ.showStatus("Copying plot values...");
		CharArrayWriter aw = new CharArrayWriter(10 * xValues.length);
		PrintWriter pw = new PrintWriter(aw); // uses platform's line termination characters
		if(writeAllColumns) {
			ResultsTable rt = plot.getResultsTableWithLabels();
			if(!Prefs.dontSaveHeaders) {
				String headings = rt.getColumnHeadings();
				pw.println(headings);
			}
			for(int i = 0; i < rt.size(); i++)
				pw.println(rt.getRowAsString(i));
		} else {
			int xdigits = 0;
			if(saveXValues)
				xdigits = plot.getPrecision(xValues);
			int ydigits = plot.getPrecision(yValues);
			for(int i = 0; i < Math.min(xValues.length, yValues.length); i++) {
				if(saveXValues)
					pw.println(IJ.d2s(xValues[i], xdigits) + "\t" + IJ.d2s(yValues[i], ydigits));
				else
					pw.println(IJ.d2s(yValues[i], ydigits));
			}
		}
		String text = aw.toString();
		pw.close();
		// StringSelection contents = new StringSelection(text);
		TextTransfer textTransfer = TextTransfer.getInstance();
		cb.setContents(new Object[]{text}, new Transfer[]{textTransfer});
		// systemClipboard.setContents(contents, this);
		IJ.showStatus(text.length() + " characters copied to Clipboard");
		if(autoClose) {
			imp.changes = false;
			close();
		}
	}

	public void lostOwnership(Clipboard clipboard, Transferable contents) {

	}

	public float[] getXValues() {

		return plot.getXValues();
	}

	public float[] getYValues() {

		return plot.getYValues();
	}

	/** Draws a new plot in this window. */
	public void drawPlot(Plot plot) {

		this.plot = plot;
		if(imp != null) {
			if(ic instanceof PlotCanvas)
				((PlotCanvas)ic).setPlot(plot);
			imp.setProcessor(null, plot.getProcessor());
			plot.setImagePlus(imp); // also adjusts the calibration of imp
		}
	}

	/** Called once when ImageJ quits. */
	public static void savePreferences(Properties prefs) {

		double min = ProfilePlot.getFixedMin();
		double max = ProfilePlot.getFixedMax();
		prefs.put(PREFS_WIDTH, Integer.toString(plotWidth));
		prefs.put(PREFS_HEIGHT, Integer.toString(plotHeight));
		prefs.put(PREFS_FONT_SIZE, Integer.toString(defaultFontSize));
		prefs.put(PREFS_FONT_NAME, defaultFontFamily != null ? defaultFontFamily : "");
		prefs.put(PREFS_NUMBER_FONT_SIZE, Integer.toString(defaultNumberFontSize));
		prefs.put(PREFS_LABEL_FONT_SIZE, Integer.toString(defaultLabelFontSize));
		prefs.put(PREFS_LEGEND_FONT_SIZE, Integer.toString(defaultLegendFontSize));
		prefs.put(PREFS_LEGEND_FONT_NAME, defaultLegendFontFamily != null ? defaultLegendFontFamily : "");
		int options = 0;
		if(!interpolate)
			options |= INTERPOLATE; // true=0, false=1
		prefs.put(OPTIONS, Integer.toString(options));
	}

	/**
	 * Enables or disables live plotting. Does nothing if the plot has no PlotMaker
	 * (then there is no 'live' button).
	 */
	public void enableLivePlot(boolean b) {

		if(plot == null || plot.getPlotMaker() == null || live == null)
			return;
		if(b && bgThread == null)
			enableLivePlot();
		else if(!b && bgThread != null)
			disableLivePlot();
	}

	private void toggleLivePlot() {

		boolean liveMode = bgThread != null;
		enableLivePlot(!liveMode);
	}

	/**
	 * Enables live plotting. This requires that the PlotWindow has been initialized
	 * with a Plot having a PlotMaker. Live plotting runs in a background thread.
	 */
	private void enableLivePlot() {

		if(plotMaker == null)
			plotMaker = plot != null ? plot.getPlotMaker() : null;
		if(plotMaker == null)
			return;
		srcImp = plotMaker.getSourceImage();
		if(srcImp == null)
			return;
		if(bgThread == null) {
			bgThread = new Thread(this, "Live Plot");
			bgThread.setPriority(Math.max(bgThread.getPriority() - 3, Thread.MIN_PRIORITY));
			doUpdate = true;
			bgThread.start();
		}
		if(IJ.debugMode)
			IJ.log("PlotWindow.createListeners");
		ImagePlus.addImageListener(this);
		Roi.addRoiListener(this);
		org.eclipse.swt.graphics.Font liveFont = live.getFont();
		FontData[] fontData = liveFont.getFontData();
		if(font != null && font.isDisposed() == false) {
			font.dispose();
		}
		font = new org.eclipse.swt.graphics.Font(liveFont.getDevice(), fontData);
		live.setFont(font);
		live.setForeground(IJ.getInstance().getDisplay().getSystemColor(SWT.COLOR_RED));
	}

	/** Disables live plotting (when currently active) */
	private void disableLivePlot() {

		if(IJ.debugMode)
			IJ.log("PlotWindow.disableLivePlot: " + srcImp);
		if(srcImp == null)
			return;
		if(bgThread != null)
			bgThread.interrupt();
		bgThread = null;
		ImagePlus.removeImageListener(this);
		Roi.removeRoiListener(this);
		if(live != null) {
			if(live.isDisposed() == false) {
				if(fontLivePlot != null && fontLivePlot.isDisposed() == false) {
					fontLivePlot.dispose();
				}
				org.eclipse.swt.graphics.Font liveFont = live.getFont();
				FontData[] fontData = liveFont.getFontData();
				fontLivePlot = new org.eclipse.swt.graphics.Font(liveFont.getDevice(), fontData);
				live.setFont(fontLivePlot);
				live.setForeground(Display.getDefault().getSystemColor(SWT.COLOR_BLACK));
			}
		}
	}

	/** For live plots, update the plot if the ROI of the source image changes */
	public synchronized void roiModified(ImagePlus img, int id) {

		if(IJ.debugMode)
			IJ.log("PlotWindow.roiModified: " + img + "  " + id);
		if(img == srcImp) {
			doUpdate = true;
			notify();
		}
	}

	// Unused
	public void imageOpened(ImagePlus imp) {

	}

	/**
	 * For live plots, this method is called if the source image content is changed.
	 */
	public synchronized void imageUpdated(ImagePlus imp) {

		if(imp == srcImp) {
			doUpdate = true;
			notify();
		}
	}

	/**
	 * For live plots, if either the source image or this image are closed, exit
	 * live mode
	 */
	public void imageClosed(ImagePlus imp) {

		if(imp == srcImp || imp == this.imp) {
			Display.getDefault().syncExec(() -> {
				disableLivePlot();
			});
			srcImp = null;
			plotMaker = null;
			plot.setPlotMaker(null);
			font.dispose();
			if(fontLivePlot != null && fontLivePlot.isDisposed() == false) {
				fontLivePlot.dispose();
			}
		}
	}

	// the background thread for live plotting.
	public void run() {

		while(true) {
			IJ.wait(50); // delay to make sure the roi has been updated
			Plot plot = plotMaker != null ? plotMaker.getPlot() : null;
			Plot oldPlot = this.plot; // local copy: dispose (closing the window) sets it to null
			if(doUpdate && plot != null && oldPlot != null && plot.getNumPlotObjects() > 0) {
				plot.useTemplate(oldPlot, oldPlot.templateFlags | Plot.COPY_SIZE | Plot.COPY_LABELS | Plot.COPY_AXIS_STYLE | Plot.COPY_CONTENTS_STYLE | Plot.COPY_LEGEND | Plot.COPY_EXTRA_OBJECTS);
				plot.setPlotMaker(plotMaker);
				this.plot = plot;
				((PlotCanvas)ic).setPlot(plot);
				ImageProcessor ip = plot.getProcessor();
				if(ip != null && imp != null) {
					imp.setProcessor(null, ip);
					plot.setImagePlus(imp);
				}
			}
			synchronized(this) {
				if(doUpdate) {
					doUpdate = false; // and loop again
				} else {
					try {
						wait();
					} // notify wakes up the thread
					catch(InterruptedException e) { // interrupted tells the thread to exit
						return;
					}
				}
			}
		}
	}

	/** Returns the Plot associated with this PlotWindow. */
	public Plot getPlot() {

		return plot;
	}

	/**
	 * Freezes the active plot window, so the image does not get redrawn for
	 * zooming, setting the range, etc.
	 */
	public static void freeze() {

		/* Changed for SWT! */
		Object win = WindowManager.getActiveWindow();
		if(win != null && (win instanceof PlotWindow))
			((PlotWindow)win).getPlot().setFrozen(true);
	}

	public static void setDefaultFontSize(int size) {

		if(size < 9)
			size = 9;
		defaultFontSize = size;
		Prefs.set(PREFS_FONT_SIZE, size); // persist immediately, see setDefaultFontFamily()
	}

	public static int getDefaultFontSize() {

		return defaultFontSize;
	}

	/** Default size for new plots' frame/number font, set from Axis Options' "Number Font Size". */
	public static void setDefaultNumberFontSize(int size) {

		if(size < 9)
			size = 9;
		defaultNumberFontSize = size;
		Prefs.set(PREFS_NUMBER_FONT_SIZE, size);
	}

	/** Returns the customized Number Font Size, or the general Plot Defaults font size if never customized. */
	public static int getDefaultNumberFontSize() {

		return defaultNumberFontSize > 0 ? defaultNumberFontSize : defaultFontSize;
	}

	/** Default size for new plots' x/y axis label font, set from Axis Options' "Label Font Size". */
	public static void setDefaultLabelFontSize(int size) {

		if(size < 9)
			size = 9;
		defaultLabelFontSize = size;
		Prefs.set(PREFS_LABEL_FONT_SIZE, size);
	}

	/** Returns the customized Label Font Size, or the general Plot Defaults font size if never customized. */
	public static int getDefaultLabelFontSize() {

		return defaultLabelFontSize > 0 ? defaultLabelFontSize : defaultFontSize;
	}

	/** Default size for new plots' legend font, set from the Legend dialog's "Font Size". */
	public static void setDefaultLegendFontSize(int size) {

		if(size < 9)
			size = 9;
		defaultLegendFontSize = size;
		Prefs.set(PREFS_LEGEND_FONT_SIZE, size);
	}

	/** Returns the customized Legend Font Size, or the general Plot Defaults font size if never customized. */
	public static int getDefaultLegendFontSize() {

		return defaultLegendFontSize > 0 ? defaultLegendFontSize : defaultFontSize;
	}

	/** Default font family for new plots' legend, or null/empty to use the general default font family. */
	public static void setDefaultLegendFontFamily(String family) {

		defaultLegendFontFamily = family;
		Prefs.set(PREFS_LEGEND_FONT_NAME, family != null ? family : "");
	}

	public static String getDefaultLegendFontFamily() {

		return defaultLegendFontFamily;
	}

	/** Sets the font family used for new plots' default font, or null/empty for the built-in default ("Arial"). */
	public static void setDefaultFontFamily(String family) {

		defaultFontFamily = family;
		/*
		 * Persist immediately rather than relying only on the deferred savePreferences(Properties)
		 * call at app quit (used by plotWidth/plotHeight/defaultFontSize) - that path depends on
		 * a clean shutdown (e.g. it's skipped if closing a window is cancelled), so save this
		 * directly too, the same way the Log/Results, Editor and ROI Manager font pickers do.
		 */
		Prefs.set(PREFS_FONT_NAME, family != null ? family : "");
	}

	/** Returns the font family used for new plots' default font, or null/empty for the built-in default ("Arial"). */
	public static String getDefaultFontFamily() {

		return defaultFontFamily;
	}
}
