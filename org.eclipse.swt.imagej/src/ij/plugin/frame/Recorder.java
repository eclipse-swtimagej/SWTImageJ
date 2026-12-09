package ij.plugin.frame;

import java.awt.Color;
import java.awt.Polygon;
import java.util.Locale;
import java.util.StringTokenizer;
import java.util.Vector;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.events.ShellEvent;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;

import ij.IJ;
import ij.ImageListener;
import ij.ImagePlus;
import ij.Macro;
import ij.Prefs;
import ij.WindowManager;
import ij.gui.Arrow;
import ij.gui.GUI;
import ij.gui.Line;
import ij.gui.Roi;
import ij.gui.SwtEnqueuer;
import ij.gui.TextRoi;
import ij.gui.Toolbar;
import ij.measure.CurveFitter;
import ij.plugin.Colors;
import ij.plugin.Macro_Runner;
import ij.plugin.NewPlugin;
import ij.plugin.PlugIn;
import ij.plugin.frame.swt.WindowSwt;
import ij.util.Tools;

/**
 * This is ImageJ's macro recorder. The record methods may be called from any thread; they
 * append to the textArea via the SwtEnqueuer (on the user interface thread, without waiting)
 * to avoid deadlocks (see ImageJ 1.54u11).
 */
public class Recorder extends PlugInFrame implements PlugIn, WindowSwt, SelectionListener, ImageListener {

	/**
	 * This variable is true if the recorder is running. It should not be modified;
	 * one should use suspendRecording() and resumeRecording() to temporarily
	 * disable recording.
	 */
	public static boolean record;
	/** Set this variable true to allow recording within IJ.run() calls. */
	public static boolean recordInMacros;
	private final static int MACRO = 0, JAVASCRIPT = 1, BEANSHELL = 2, PYTHON = 3, JAVA = 4;
	private final static String[] modes = { "Macro", "JavaScript", "BeanShell", "Python", "Java" };
	private org.eclipse.swt.widgets.Combo mode;
	private org.eclipse.swt.widgets.Button createButton, runButton, helpButton;
	private org.eclipse.swt.widgets.Text fileName;
	private static Vector<Thread> notRecordingThreads = new Vector<Thread>();
	private String fitTypeStr = CurveFitter.fitList[0];
	protected Font font;
	private Composite composite;
	private static org.eclipse.swt.widgets.Text textArea;
	private static Recorder instance;
	/* The mode is Java or BeanShell; set on the user interface thread (setFileName()) */
	private static volatile boolean javaModeSelected;
	private static String commandName;
	private static String commandOptions;
	private static String defaultName = "Macro.ijm";
	private static boolean recordPath = true;
	private static volatile boolean scriptMode;
	private static boolean imageUpdated;
	private static int imageID;
	private static boolean fgColorSet, bgColorSet;
	private static boolean bbSet;

	public Recorder() {

		this(true);
	}

	public Recorder(boolean showFrame) {

		super("Recorder", SWT.DIALOG_TRIM | SWT.RESIZE);
		// super("Recorder");
		if (instance != null) {
			WindowManager.toFront(instance);
			return;
		}
		instance = this;
		record = true;
		scriptMode = false;
		recordInMacros = false;
		Display.getDefault().syncExec(() -> {

			WindowManager.addWindow(Recorder.this);
			getShell().setLayout(new FillLayout());
			composite = new Composite(getShell(), SWT.NONE);
			composite.setLayout(new GridLayout(8, false));
			// org.eclipse.swt.widgets.Composite panel = new
			// org.eclipse.swt.widgets.Composite(getShell(), SWT.NONE);
			org.eclipse.swt.widgets.Label label = new org.eclipse.swt.widgets.Label(composite, SWT.NONE);
			label.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 1, 1));
			label.setText("  Record:");
			mode = new org.eclipse.swt.widgets.Combo(composite, SWT.DROP_DOWN | SWT.READ_ONLY);
			mode.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 1, 1));
			for (int i = 0; i < modes.length; i++)
				mode.add(modes[i]);
			mode.addSelectionListener(Recorder.this);
			String m = Prefs.get("recorder.mode", modes[MACRO]);
			if (m.equals("Plugin"))
				m = modes[JAVA];
			int count = 0;
			for (int i = 0; i < modes.length; i++) {
				if (mode.getItem(i).equals(m)) {
					count = i;
				}
			}
			mode.select(count);
			// panel.add(mode);
			// panel.add(new Label(" Name:"));
			// fileName = new Text(defaultName, 15);
			fileName = new org.eclipse.swt.widgets.Text(composite, SWT.BORDER | SWT.SINGLE);
			fileName.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 1, 1));
			fileName.setText(defaultName);
			setFileName();
			// panel.add(fileName);
			org.eclipse.swt.widgets.Label emptyLabel = new org.eclipse.swt.widgets.Label(composite, SWT.NONE);
			/*
			 * emptyLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 1,
			 * 1)); emptyLabel.setText("   ");
			 */
			// panel.add(new Label(" "));
			createButton = new org.eclipse.swt.widgets.Button(composite, SWT.NONE);
			createButton.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 1, 1));
			createButton.setText("Create");
			createButton.addSelectionListener(Recorder.this);
			runButton = new org.eclipse.swt.widgets.Button(composite, SWT.NONE);
			runButton.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 1, 1));
			runButton.setText("Run");
			runButton.addSelectionListener(Recorder.this);
			// panel.add(makeMacro);
			// org.eclipse.swt.widgets.Label emptyLabel2 = new
			// org.eclipse.swt.widgets.Label(getShell(), SWT.NONE);
			// emptyLabel2.setText(" ");
			// panel.add(new Label(" "));
			helpButton = new org.eclipse.swt.widgets.Button(composite, SWT.NONE);
			helpButton.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 1, 1));
			helpButton.setText("?");
			helpButton.addSelectionListener(Recorder.this);
			// panel.pack();
			// panel.add(help);
			// add("North", panel);
			textArea = new org.eclipse.swt.widgets.Text(composite, SWT.MULTI | SWT.BORDER | SWT.V_SCROLL);
			textArea.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true, 8, 1));
			textArea.addKeyListener(new org.eclipse.swt.events.KeyAdapter() {

				@Override
				public void keyPressed(org.eclipse.swt.events.KeyEvent event) {

					// IJ.log("keyPressed: "+e);
					// event.keyCode == SWT.CONTROL
					if (event.character == 'r') {
						if (event.keyCode == SWT.CONTROL || event.keyCode == SWT.COMMAND)
							runCode();
					}
				}
			});
			// "", 15, 80, TextArea.SCROLLBARS_VERTICAL_ONLY
			font = new org.eclipse.swt.graphics.Font(Display.getDefault(), new FontData("Courier New", 12, SWT.NORMAL));
			textArea.setFont(font);
			/*
			 * if (IJ.isLinux()) textArea.setBackground(Color.white);
			 */
			// add("Center", textArea);
			// GUI.scale(this);
			getShell().layout();
			getShell().setSize(600, 400);
			GUI.centerOnImageJScreen(getShell());
			if (showFrame)
				getShell().setVisible(true);
			IJ.register(Recorder.class);
			fgColorSet = bgColorSet = false;
			bbSet = false;

		});
	}

	/**
	 * Disables recording of commands for the current Thread. Calls to
	 * suspendRecording and resumeRecording can be nested: If suspendRecording is
	 * called multiple times in a thread, one must call resumeRecording the same
	 * number of times to resume recording. The suspendRecording method does nothing
	 * if the Recorder window is not open.
	 */
	public static void suspendRecording() {

		if (getInstance() == null)
			return;
		notRecordingThreads.add(Thread.currentThread());
	}

	/**
	 * Enables recording of commands for the current Thread after a call to
	 * suspendRecording. The resumeRecording method is unrelated to recording in
	 * macros, i.e., resumeRecording does not enable recording in macros; use
	 * 'recordInMacros' for this.
	 */
	public static void resumeRecording() {

		if (getInstance() == null)
			return;
		notRecordingThreads.remove(Thread.currentThread());
	}

	/**
	 * Returns whether command recording is currently enabled, i.e. whether the
	 * Macro Recorder is open and recording is not suspended for the current thread.
	 */
	/**
	 * Appends to the textArea on the user interface thread: immediately there, otherwise
	 * queued without waiting (a thread holding a lock never waits for the user interface).
	 */
	private static void append(String text) {

		org.eclipse.swt.widgets.Text ta = textArea;
		if (ta == null)
			return;
		SwtEnqueuer.run(() -> {
			if (!ta.isDisposed())
				ta.append(text);
		});
	}

	private static boolean recordingEnabled() {

		if (getInstance() == null || textArea == null)
			return false;
		return !notRecordingThreads.contains(Thread.currentThread());
	}

	public static void record(String method) {

		if (recordingEnabled())
			append(method + ";\n");
	}

	/**
	 * Starts recording a command. Does nothing if the recorder is not open or the
	 * command being recorded has called IJ.run().
	 */
	public static void setCommand(String command) {

		String threadName = Thread.currentThread().getName();
		boolean isMacro = threadName.startsWith("Run$_");
		if (threadName.contains("Popup Menu") || threadName.contains("Developer Menu"))
			isMacro = false;
		if ((isMacro && !recordInMacros) || !recordingEnabled())
			return;
		commandName = command;
		commandOptions = null;
		recordPath = true;
		imageUpdated = false;
		imageID = 0;
		if (scriptMode) {
			ImagePlus imp = WindowManager.getCurrentImage();
			imageID = imp != null ? imp.getID() : 0;
			if (imageID != 0)
				ImagePlus.addImageListener(instance);
		}
		// IJ.log("setCommand: "+command+" "+Thread.currentThread().getName());
	}

	/** Returns the name of the command currently being recorded, or null. */
	public static String getCommand() {

		return commandName;
	}

	/** Replaces '\' characters with '/'. */
	public static String fixPath(String path) {

		if (path == null)
			path = "";
		if (!IJ.isWindows())
			return path;
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < path.length(); i++) {
			char c = path.charAt(i);
			if (c == '\\')
				sb.append("/");
			else
				sb.append(c);
		}
		return new String(sb);
	}

	/**
	 * Replaces special characters in a String for creation of a quoted macro
	 * String. Does not add quotes.
	 */
	public static String fixString(String str) {

		StringBuilder sb = new StringBuilder();
		char c;
		for (int i = 0; i < str.length(); i++) {
			c = str.charAt(i);
			if (c == '\\' || c == '"')
				sb.append("\\" + c);
			else if (c == '\n')
				sb.append("\\n");
			else if (c < ' ' || c > '~' && c < 0xa0) {
				sb.append('\\');
				String octal = Integer.toString(c, 8);
				while (octal.length() < 3)
					octal = '0' + octal;
				sb.append(octal);
			} else
				sb.append(c);
		}
		return new String(sb);
	}

	public static void record(String method, String arg) {

		if (IJ.debugMode)
			IJ.log("record: " + method + "  " + arg);
		if (!recordingEnabled())
			return;
		boolean sw = method.equals("selectWindow") || method.equals("selectImage");
		if (!(scriptMode && sw || commandName != null && sw)) {
			if (scriptMode && method.equals("roiManager"))
				append("rm.runCommand(imp,\"" + arg + "\");\n");
			else if (scriptMode && method.equals("run"))
				append("IJ." + method + "(\"" + arg + "\");\n");
			else {
				if (method.equals("setTool"))
					method = "//" + (scriptMode ? "IJ." : "") + method;
				append(method + "(\"" + arg + "\");\n");
			}
		}
	}

	public static void record(String method, String arg1, String arg2) {

		if (!recordingEnabled())
			return;
		if (arg1.equals("Open") || arg1.equals("Save") || method.equals("saveAs"))
			arg2 = fixPath(arg2);
		if (scriptMode && method.equals("roiManager"))
			append("rm.runCommand(\"" + arg1 + "\", \"" + arg2 + "\");\n");
		else {
			if (scriptMode && method.equals("saveAs"))
				method = "IJ." + method;
			append(method + "(\"" + arg1 + "\", \"" + arg2 + "\");\n");
		}
	}

	public static void record(String method, String arg1, String arg2, String arg3) {

		if (recordingEnabled())
			append(method + "(\"" + arg1 + "\", \"" + arg2 + "\",\"" + arg3 + "\");\n");
	}

	public static void record(String method, int a1) {

		if (recordingEnabled())
			append(method + "(" + a1 + ");\n");
	}

	public static void record(String method, int a1, int a2) {

		if (recordingEnabled())
			append(method + "(" + a1 + ", " + a2 + ");\n");
	}

	public static void record(String method, int a1, int a2, String a3) {

		if (recordingEnabled())
			append(method + "(" + a1 + ", " + a2 + ", \"" + a3 + "\");\n");
	}

	public static void record(String method, double a1, double a2) {

		if (recordingEnabled()) {
			int places = Math.abs(a1) < 0.0001 || Math.abs(a2) < 0.0001 ? 9 : 4;
			append(method + "(" + IJ.d2s(a1, places) + ", " + IJ.d2s(a2, places) + ");\n");
		}
	}

	public static void record(String method, int a1, int a2, int a3) {

		if (recordingEnabled()) {
			if (scriptMode && method.endsWith("groundColor"))
				method = "IJ." + method;
			append(method + "(" + a1 + ", " + a2 + ", " + a3 + ");\n");
		}
	}

	public static void record(String method, String a1, int a2) {

		if (recordingEnabled())
			append(method + "(\"" + a1 + "\", " + a2 + ");\n");
	}

	public static void record(String method, String args, int a1, int a2) {

		if (recordingEnabled())
			append(method + "(\"" + args + "\", " + a1 + ", " + a2 + ");\n");
	}

	public static void record(String method, int a1, int a2, int a3, int a4) {

		if (!recordingEnabled())
			return;
		if (scriptMode && method.startsWith("make")) {
			if (method.equals("makeRectangle"))
				recordString("imp.setRoi(" + a1 + "," + a2 + "," + a3 + "," + a4 + ");\n");
			else if (method.equals("makeOval"))
				recordString("imp.setRoi(new OvalRoi(" + a1 + "," + a2 + "," + a3 + "," + a4 + "));\n");
			else if (method.equals("makeLine"))
				recordString("imp.setRoi(new Line(" + a1 + "," + a2 + "," + a3 + "," + a4 + "));\n");
			else if (method.equals("makeArrow"))
				recordString("imp.setRoi(new Arrow(" + a1 + "," + a2 + "," + a3 + "," + a4 + "));\n");
		} else {
			if (method.equals("makeArrow")) {
				ImagePlus imp = WindowManager.getCurrentImage();
				Roi roi = imp != null ? imp.getRoi() : null;
				if (roi != null && (roi instanceof Line)) {
					Arrow arrow = (Arrow) roi;
					String options = Arrow.styles[arrow.getStyle()];
					if (arrow.getOutline())
						options += " outline";
					if (arrow.getDoubleHeaded())
						options += " double";
					if (arrow.getHeadSize() <= 5)
						options += " small";
					else if (arrow.getHeadSize() >= 15)
						options += " large";
					options = options.toLowerCase();
					int strokeWidth = (int) arrow.getStrokeWidth();
					append(
							method + "(" + a1 + ", " + a2 + ", " + a3 + ", " + a4 + ", \"" + options + "\");\n");
					if (strokeWidth != 1)
						append("Roi.setStrokeWidth(" + strokeWidth + ");\n");
					Color color = arrow.getStrokeColor();
					if (color != null)
						append("Roi.setStrokeColor(\"" + Colors.colorToString(color) + "\");\n");
					return;
				}
			}
			append(method + "(" + a1 + ", " + a2 + ", " + a3 + ", " + a4 + ");\n");
		}
	}

	public static void record(String method, int a1, int a2, int a3, int a4, int a5) {

		if (recordingEnabled())
			append(method + "(" + a1 + ", " + a2 + ", " + a3 + ", " + a4 + ", " + a5 + ");\n");
	}

	public static void record(String method, int a1, int a2, int a3, int a4, double a5) {

		if (recordingEnabled())
			append(method + "(" + a1 + ", " + a2 + ", " + a3 + ", " + a4 + ", " + IJ.d2s(a5, 2) + ");\n");
	}

	public static void record(String method, String path, String args, int a1, int a2, int a3, int a4, int a5) {

		if (recordingEnabled()) {
			path = fixPath(path);
			method = "//" + method;
			append(method + "(\"" + path + "\", " + "\"" + args + "\", " + a1 + ", " + a2 + ", " + a3 + ", "
					+ a4 + ", " + a5 + ");\n");
		}
	}

	public static void recordString(String str) {

		if (recordingEnabled())
			append(str);
	}

	/**
	 * Prevents recording the dialogs (GenericDialog, File Open/Save dialog) for the
	 * command recently started
	 */
	public static void disableCommandRecording() {

		commandName = null;
	}

	public static void recordCall(String call) {

		recordCall(call, false);
	}

	/** Records in scriptMode (not ImageJ macro language) */
	public static void recordCall(String call, boolean recordCommand) {

		if (IJ.debugMode)
			IJ.log("recordCall: " + call + "  " + commandName);
		if (!recordingEnabled() || !scriptMode)
			return;
		boolean isMacro = Thread.currentThread().getName().endsWith("Macro$") && !recordInMacros;
		if (isMacro || IJ.macroRunning())
			return;
		if (javaMode() && call.startsWith("rm.setSelected")) {
			call = call.replace("[", "new int[]{"); // e.g., rm.setSelectedIndexes([1,2]) to Java
			call = call.replace("])", "})");
		}
		if (javaMode() && call.startsWith("rt = "))
			call = "ResultTable " + call;
		append(call + "\n");
		if (!recordCommand)
			commandName = null;
	}

	public static void recordCall(String className, String call) {

		recordCall(javaMode() ? className + " " + call : call);
	}

	public static void recordRoi(Roi roi) {

		if (roi == null)
			return;
		Polygon polygon = roi.getPolygon();
		recordRoi(polygon, roi.getType());
	}

	public static void recordRoi(Polygon p, int type) {

		if (!recordingEnabled())
			return;
		if (scriptMode) {
			recordScriptRoi(p, type);
			return;
		}
		if (type == Roi.ANGLE || type == Roi.POINT) {
			String xarr = "newArray(", yarr = "newArray(";
			xarr += p.xpoints[0] + ",";
			yarr += p.ypoints[0] + ",";
			xarr += p.xpoints[1] + ",";
			yarr += p.ypoints[1] + ",";
			xarr += p.xpoints[2] + ")";
			yarr += p.ypoints[2] + ")";
			String typeStr = type == Roi.ANGLE ? "angle" : "point";
			append("makeSelection(\"" + typeStr + "\"," + xarr + "," + yarr + ");\n");
		} else {
			String method = type >= Roi.LINE && type <= Roi.FREELINE ? "makeLine" : "makePolygon";
			StringBuffer args = new StringBuffer();
			for (int i = 0; i < p.npoints; i++) {
				args.append(p.xpoints[i] + ",");
				args.append("" + p.ypoints[i]);
				if (i != p.npoints - 1)
					args.append(",");
			}
			append(method + "(" + args.toString() + ");\n");
		}
	}

	public static void recordScriptRoi(Polygon p, int type) {

		if (!recordingEnabled())
			return;
		StringBuffer x = new StringBuffer();
		for (int i = 0; i < p.npoints; i++) {
			x.append(p.xpoints[i]);
			if (i != p.npoints - 1)
				x.append(",");
		}
		String xpoints = x.toString();
		StringBuffer y = new StringBuffer();
		for (int i = 0; i < p.npoints; i++) {
			y.append(p.ypoints[i]);
			if (i != p.npoints - 1)
				y.append(",");
		}
		String ypoints = y.toString();
		if (javaMode()) {
			append("int[] xpoints = {" + xpoints + "};\n");
			append("int[] ypoints = {" + ypoints + "};\n");
		} else {
			append("xpoints = [" + xpoints + "];\n");
			append("ypoints = [" + ypoints + "];\n");
		}
		String typeStr = "POLYGON";
		switch (type) {
		case Roi.POLYLINE:
			typeStr = "POLYLINE";
			break;
		case Roi.ANGLE:
			typeStr = "ANGLE";
			break;
		}
		typeStr = "Roi." + typeStr;
		if (javaMode()) {
			if (type == Roi.POINT)
				append("imp.setRoi(new PointRoi(xpoints,ypoints," + p.npoints + "));\n");
			else
				append("imp.setRoi(new PolygonRoi(xpoints,ypoints," + p.npoints + "," + typeStr + "));\n");
		} else {
			if (type == Roi.POINT)
				append("imp.setRoi(new PointRoi(xpoints,ypoints));\n");
			else
				append("imp.setRoi(new PolygonRoi(xpoints,ypoints," + typeStr + "));\n");
		}
	}

	private static boolean javaMode() {

		if (instance == null)
			return false;
		return javaModeSelected;
	}

	public static void recordOption(String key, String value) {

		if (key == null)
			return;
		key = fixString(key);
		key = trimKey(key);
		value = addQuotes(value);
		checkForDuplicate(key + "=", value);
		if (commandOptions == null)
			commandOptions = key + "=" + value;
		else
			commandOptions += " " + key + "=" + value;
	}

	public static void recordOpen(String path) {

		if (!recordingEnabled() || !record || path == null)
			return;
		path = fixPath(path);
		String s = scriptMode ? "imp = IJ.openImage" : "open";
		boolean openingLut = false;
		if (scriptMode) {
			if (isTextOrTable(path))
				s = "IJ.open";
			else if (path != null && path.endsWith(".lut")) {
				s = "lut = Opener.openLut";
				openingLut = true;
			}
		}
		append(s + "(\"" + path + "\");\n");
		ImagePlus imp = WindowManager.getCurrentImage();
		if (openingLut && imp != null && !imp.getTitle().endsWith(".lut"))
			append("imp.setLut(lut);\n");
	}

	public static void recordPath(String key, String path) {

		if (key == null || !recordPath) {
			recordPath = true;
			return;
		}
		key = trimKey(key);
		path = fixPath(path);
		path = addQuotes(path);
		if (commandOptions != null && commandOptions.contains(key + "=" + path))
			return; // don't record duplicate
		checkForDuplicate(key + "=", path);
		if (commandOptions == null || commandOptions.equals(" "))
			commandOptions = key + "=" + path;
		else
			commandOptions += " " + key + "=" + path;
	}

	public static void recordOption(String key) {

		if (key == null)
			return;
		if (commandOptions == null && key.equals(" "))
			commandOptions = " ";
		else {
			key = trimKey(key);
			checkForDuplicate(" " + key, "");
			if (commandOptions == null || commandOptions.equals(" "))
				commandOptions = key;
			else
				commandOptions += " " + key;
		}
	}

	static void checkForDuplicate(String key, String value) {

		if (commandOptions != null && commandName != null && commandOptions.indexOf(key) != -1
				&& (value.equals("") || commandOptions.indexOf(value) == -1)) {
			if (key.endsWith("="))
				key = key.substring(0, key.length() - 1);
			IJ.showMessage("Recorder",
					"Duplicate keyword:\n \n" + "    Command: " + "\"" + commandName + "\"\n" + "    Keyword: " + "\""
							+ key + "\"\n" + "    Value: " + value + "\n \n"
							+ "Add an underscore to the corresponding label\n"
							+ "in the dialog to make the first word unique.");
		}
	}

	static String trimKey(String key) {

		int index = key.indexOf(" ");
		if (index > -1)
			key = key.substring(0, index);
		index = key.indexOf(":");
		if (index > -1)
			key = key.substring(0, index);
		key = key.toLowerCase(Locale.US);
		return key;
	}

	/** Writes the current command and options to the Recorder window. */
	public static void saveCommand() {

		String name = commandName;
		ImagePlus imp = WindowManager.getCurrentImage();
		// IJ.log("saveCommand: "+name+" "+isSaveAs()+" "+scriptMode+"
		// "+commandOptions);
		if (name != null && recordingEnabled()) {
			if (name.equals("Duplicate Image..."))
				name = "Duplicate...";
			if (name.equals("Make Binary") && imp != null && imp.getStackSize() == 1) {
				name = "Convert to Mask";
				commandOptions = null;
			}
			if (commandOptions == null && (name.equals("Fill") || name.equals("Clear") || name.equals("Draw"))) {
				Roi roi = imp != null ? imp.getRoi() : null;
				if (!(roi != null && (roi instanceof TextRoi) && (name.equals("Draw"))))
					commandOptions = "slice";
			}
			if (!fgColorSet && (name.equals("Fill") || name.equals("Draw")))
				setForegroundColor(Toolbar.getForegroundColor());
			else if (!bgColorSet && (name.equals("Clear") || name.equals("Clear Outside")))
				setBackgroundColor(Toolbar.getBackgroundColor());
			if (!bbSet && (name.equals("Convert to Mask") || name.equals("Erode") || name.equals("Dilate")
					|| name.equals("Skeletonize")))
				setBlackBackground();
			if (name.equals("Add Shortcut by Name... "))
				name = "Add Shortcut... ";
			if (commandOptions != null) {
				if (name.equals("Open...") || name.equals("URL..."))
					recordOpen(strip(commandOptions));
				else if (name.equals("TIFF Virtual Stack...") && scriptMode) {
					String s = "imp = IJ.openVirtual";
					String path = strip(commandOptions);
					append(s + "(\"" + path + "\");\n");
				} else if (isSaveAs()) {
					if (name.endsWith("..."))
						name = name.substring(0, name.length() - 3);
					if (name.equals("Save"))
						name = "Tiff";
					String path = strip(commandOptions);
					String s = scriptMode ? "IJ.saveAs(imp, " : "saveAs(";
					append(s + "\"" + name + "\", \"" + path + "\");\n");
				} else if (name.equals("Image..."))
					appendNewImage(false);
				else if (name.equals("Hyperstack...") || name.equals("New Hyperstack..."))
					appendNewImage(true);
				else if (name.equals("Set Slice..."))
					append((scriptMode ? "imp." : "") + "setSlice(" + strip(commandOptions) + ");\n");
				else if (name.equals("Rename..."))
					append(
							(scriptMode ? "imp.setTitle" : "rename") + "(\"" + strip(commandOptions) + "\");\n");
				else if (name.equals("Wand Tool..."))
					append("//run(\"" + name + "\", \"" + commandOptions + "\");\n");
				else if (name.equals("Results... ") && commandOptions.indexOf(".txt") == -1)
					append((scriptMode ? "IJ." : "") + "open(\"" + strip(commandOptions) + "\");\n");
				else if (name.equals("Results...")) // Save As>Results
					;
				else if (name.equals("Run...")) // Plugins>Macros>Run
					;
				else if (scriptMode && name.equals("Text Image... ")) // File>Import>Text Image
					;
				else {
					if (name.equals("Calibrate...")) {
						if (commandOptions.startsWith("function=None unit=[Gray Value]"))
							commandOptions = commandOptions.substring(0, 13);
						else if (commandOptions.startsWith("function=None")) {
							int index = commandOptions.indexOf(" text1=");
							if (index > 0)
								commandOptions = commandOptions.substring(0, index);
						}
					}
					if (name.equals("Scale Bar...")) {
						commandOptions = commandOptions.replace("thickness=4 ", "");
						commandOptions = commandOptions.replace("location=[Lower Right] ", "");
						commandOptions = commandOptions.replace("font=14 ", "");
						commandOptions = commandOptions.replace("color=White ", "");
						commandOptions = commandOptions.replace("background=None ", "");
						if (commandOptions.contains("height=50") || commandOptions.contains("thickness="))
							commandOptions = commandOptions.replace("horizontal ", "");
					}
					String prefix = "run(";
					if (scriptMode) {
						boolean addImp = imageUpdated
								|| (WindowManager.getCurrentImage() != null && (name.equals("Properties... ")
										|| name.equals("Fit Spline") || commandOptions.contains("save=")));
						if (commandOptions.contains("open="))
							addImp = false;
						prefix = addImp ? "IJ.run(imp, " : "IJ.run(";
					}
					append(prefix + "\"" + name + "\", \"" + commandOptions + "\");\n");
					if (nonAscii(commandOptions)) {
						if (commandOptions != null && !commandOptions.contains("=" + IJ.micronSymbol + "m"))
							append(
									"  <<warning: the options string contains one or more non-ascii characters>>\n");
					}
				}
			} else {
				Roi roi = imp != null ? imp.getRoi() : null;
				if (name.equals("Text Window") && !scriptMode)
					append("showText(\"Untitled.txt\", \"\");\n");
				else if (name.equals("Threshold...") || name.equals("Fonts...") || name.equals("Brightness/Contrast...")
						|| name.equals("Channels Tool..."))
					append((scriptMode ? "//IJ." : "//") + "run(\"" + name + "\");\n");
				else if (name.equals("Start Animation [\\]"))
					append("doCommand(\"Start Animation [\\\\]\");\n");
				else if (name.equals("Blobs"))
					append("run(\"Blobs (25K)\");\n");
				else if (name.equals("Split Channels") && scriptMode) {
					String text = "channels = ChannelSplitter.split(imp);\n";
					if (javaMode())
						text = "ImagePlus[] " + text;
					append(text);
				} else if (name.equals("Add to Manager"))
					;
				else if (name.equals("Find Commands..."))
					;
				else if (scriptMode && name.equals("Create Mask"))
					;
				else if (roi != null && (roi instanceof TextRoi)
						&& (name.equals("Draw") || name.equals("Add Selection...")))
					append(((TextRoi) roi).getMacroCode(name, imp));
				else {
					if (IJ.altKeyDown() && (name.equals("Open Next") || name.equals("Plot Profile")))
						append("setKeyDown(\"alt\"); ");
					if (scriptMode) {
						boolean addImp = imageUpdated
								|| (imp != null && (name.equals("Select None") || name.equals("Draw")
										|| name.equals("Fit Spline") || name.equals("Add Selection...")));
						String prefix = addImp ? "IJ.run(imp, " : "IJ.run(";
						append(prefix + "\"" + name + "\", \"\");\n");
					} else
						append("run(\"" + name + "\");\n");
				}
			}
		}
		commandName = null;
		commandOptions = null;
		if (imageID != 0) {
			ImagePlus.removeImageListener(instance);
			imageID = 0;
		}
	}

	private static boolean nonAscii(String s) {

		int len = s != null ? s.length() : 0;
		for (int i = 0; i < len; i++) {
			if (s.charAt(i) > 127)
				return true;
		}
		return false;
	}

	static boolean isTextOrTable(String path) {

		return path.endsWith(".txt") || path.endsWith(".csv") || path.endsWith(".xls") || path.endsWith(".tsv");
	}

	static boolean isSaveAs() {

		return commandName.equals("Tiff...") || commandName.equals("Gif...") || commandName.equals("Jpeg...")
				|| commandName.equals("Text Image...") || commandName.equals("ZIP...")
				|| commandName.equals("Raw Data...") || commandName.equals("BMP...") || commandName.equals("PNG...")
				|| commandName.equals("PGM...") || commandName.equals("FITS...") || commandName.equals("LUT...")
				|| commandName.equals("Selection...") || commandName.equals("XY Coordinates...")
				// || commandName.equals("Results...")
				|| commandName.equals("Text... ") || commandName.equals("Save");
	}

	static void appendNewImage(boolean hyperstack) {

		if (!recordingEnabled())
			return;
		String options = getCommandOptions() + " ";
		// IJ.log("appendNewImage: "+options);
		String title = Macro.getValue(options, "name", "Untitled");
		String type = Macro.getValue(options, "type", "8-bit");
		String fill = Macro.getValue(options, "fill", "");
		if (!fill.equals(""))
			type = type + " " + fill.toLowerCase();
		if (hyperstack) {
			String mode = Macro.getValue(options, "display", "");
			if (!mode.equals(""))
				type = type + " " + mode.toLowerCase() + "-mode";
			if (options.contains(" label"))
				type = type + " label";
		}
		int width = (int) Tools.parseDouble(Macro.getValue(options, "width", "512"));
		int height = (int) Tools.parseDouble(Macro.getValue(options, "height", "512"));
		String d1 = ", " + (int) Tools.parseDouble(Macro.getValue(options, "slices", "1"));
		String d2 = "", d3 = "";
		if (hyperstack) {
			d1 = ", " + (int) Tools.parseDouble(Macro.getValue(options, "channels", "1"));
			d2 = ", " + (int) Tools.parseDouble(Macro.getValue(options, "slices", "1"));
			d3 = ", " + (int) Tools.parseDouble(Macro.getValue(options, "frames", "1"));
		}
		append((scriptMode ? "imp = IJ.createImage" : "newImage") + "(\"" + title + "\", " + "\"" + type
				+ "\", " + width + ", " + height + d1 + d2 + d3 + ");\n");
	}

	static String strip(String value) {

		int index = value.indexOf('=');
		if (index >= 0)
			value = value.substring(index + 1);
		if (value.startsWith("[")) {
			int index2 = value.indexOf(']');
			if (index2 == -1)
				index2 = value.length();
			value = value.substring(1, index2);
		} else {
			index = value.indexOf(' ');
			if (index != -1)
				value = value.substring(0, index);
		}
		return value;
	}

	static String addQuotes(String value) {

		if (value == null)
			value = "";
		int index = value.indexOf(' ');
		if (index > -1)
			value = "[" + value + "]";
		return value;
	}

	/** Used by GenericDialog to determine if any options have been recorded. */
	public static String getCommandOptions() {

		return commandOptions;
	}

	/** Used by GenericDialog.notifyListeners() to clear the command options. */
	public static void resetCommandOptions() {

		commandOptions = null;
	}

	/** Called by actionPerformed, i.e. on the user interface thread: may access the textArea directly */
	void createMacro() {

		if (!recordingEnabled())
			return;
		String text = textArea.getText();
		if (text == null || text.equals("")) {
			IJ.showMessage("Recorder", "A macro cannot be created until at least\none command has been recorded.");
			return;
		}
		String name = fileName.getText();
		Editor ed = new Editor(name);
		boolean java = mode.getItem(mode.getSelectionIndex()).equals(modes[JAVA]);
		boolean beanshell = mode.getItem(mode.getSelectionIndex()).equals(modes[BEANSHELL]);
		boolean python = mode.getItem(mode.getSelectionIndex()).equals(modes[PYTHON]);
		int dotIndex = name.lastIndexOf(".");
		if (scriptMode) { // JavaScript, BeanShell, Python or Java
			if (dotIndex >= 0)
				name = name.substring(0, dotIndex);
			if (text.indexOf("rm.") != -1) {
				text = (java ? "RoiManager " : "") + "rm = RoiManager.getRoiManager();\n" + text;
			}
			if (text.contains("overlay.add"))
				text = (java ? "Overlay " : "") + "overlay = new Overlay();\n" + text;
			if ((text.contains("imp.") || text.contains("(imp") || text.contains("overlay.add"))
					&& !text.contains("IJ.openImage") && !text.contains("IJ.openVirtual")
					&& !text.contains("IJ.createImage"))
				text = (java ? "ImagePlus " : "") + "imp = IJ.getImage();\n" + text;
			if (text.contains("overlay.add"))
				text = text + "imp.setOverlay(overlay);\n";
			if (text.indexOf("imp =") != -1 && !(text.indexOf("IJ.getImage") != -1 || text.indexOf("IJ.saveAs") != -1
					|| text.indexOf("imp.close") != -1))
				text = text + "imp.show();\n";
			if (python) {
				text = text.replaceAll("new ", "");
				text = text.replaceAll("\n//", "\n#");
			}
			if (java) {
				name += ".java";
				createPlugin(text, name);
				return;
			} else if (beanshell)
				name += ".bsh";
			else if (python)
				name += ".py";
			else
				name += ".js";
		} else { // ImageJ macro
			if (!name.endsWith(".txt")) {
				if (dotIndex >= 0)
					name = name.substring(0, dotIndex);
				name += ".ijm";
			}
		}
		ed.createMacro(name, text);
		fgColorSet = bgColorSet = false;
		bbSet = false;
	}

	void createPlugin(String text, String name) {

		StringTokenizer st = new StringTokenizer(text, "\n");
		int n = st.countTokens();
		boolean impDeclared = false;
		boolean lutDeclared = false;
		String line;
		StringBuffer sb = new StringBuffer();
		for (int i = 0; i < n; i++) {
			line = st.nextToken();
			if (line != null && line.length() > 3) {
				sb.append("\t\t");
				if (line.startsWith("imp =") && !impDeclared) {
					sb.append("ImagePlus ");
					impDeclared = true;
				}
				if (line.startsWith("lut =") && !lutDeclared) {
					sb.append("LUT ");
					lutDeclared = true;
				}
				sb.append(line);
				sb.append('\n');
			}
		}
		String text2 = new String(sb);
		text2 = text2.replaceAll("print", "IJ.log");
		NewPlugin np = (NewPlugin) IJ.runPlugIn("ij.plugin.NewPlugin", text2);
		Editor ed = np.getEditor();
		ed.updateClassName(ed.getTitle(), name);
		ed.getShell().setText(name);
	}

	/** Temporarily disables path recording. */
	public static void disablePathRecording() {

		recordPath = false;
	}

	public static boolean scriptMode() {

		return scriptMode;
	}

	@Override
	public void widgetDefaultSelected(SelectionEvent evt) {

	}

	@Override
	public void widgetSelected(SelectionEvent evt) {

		if (evt.widget instanceof org.eclipse.swt.widgets.Combo) {
			itemStateChanged(evt);
		} else {
			actionPerformed(evt);
		}
	}

	public void actionPerformed(SelectionEvent e) {

		if (e.getSource() == createButton)
			createMacro();
		else if (e.getSource() == runButton)
			runCode();
		else if (e.getSource() == helpButton)
			showHelp();
	}

	public void itemStateChanged(SelectionEvent e) {

		setFileName();
		Prefs.set("recorder.mode", mode.getItem(mode.getSelectionIndex()));
	}

	void setFileName() {

		String name = mode.getItem(mode.getSelectionIndex());
		scriptMode = !name.equals(modes[MACRO]);
		javaModeSelected = name.equals(modes[BEANSHELL]) || name.equals(modes[JAVA]);
		if (name.equals(modes[MACRO]))
			fileName.setText("Macro.ijm");
		else if (name.equals(modes[JAVASCRIPT]))
			fileName.setText("Script.js");
		else if (name.equals(modes[BEANSHELL]))
			fileName.setText("Script.bsh");
		else if (name.equals(modes[PYTHON]))
			fileName.setText("Script.py");
		else
			fileName.setText("My_Plugin.java");
		fgColorSet = bgColorSet = false;
		bbSet = false;
	}

	public void imageUpdated(ImagePlus imp) {

		if (imp.getID() == imageID)
			imageUpdated = true;
	}

	public void imageOpened(ImagePlus imp) {

	}

	public void imageClosed(ImagePlus imp) {

	}

	/** Called by actionPerformed and keyPressed, i.e. on the user interface thread: may access the textArea directly */
	void runCode() {

		if (instance == null || !recordingEnabled())
			return;
		String name = fileName.getText();
		if (name == null)
			return;
		int start = textArea.getSelection().x;
		int end = textArea.getSelection().y;
		if (start == 0 && end == 0) {
			IJ.error("Run",
					"Executes the selected text or the line\ncontaining the cursor. Type ctrl+r as a shortcut.");
			return;
		}
		if (start == end) {
			String text = textArea.getText();
			while (start > 0) {
				start--;
				if (text.charAt(start) == '\n') {
					start++;
					break;
				}
			}
			if (end < text.length() && text.charAt(end) == '\n')
				end--;
			while (end < text.length() - 1) {
				end++;
				if (text.charAt(end) == '\n')
					break;
			}
			// textArea.setSelectionStart(start);
			// textArea.setSelectionEnd(end);
			textArea.setSelection(start, end);
		}
		String text = textArea.getSelectionText();
		if (text == null)
			return;
		if (name.endsWith("js"))
			(new Macro_Runner()).runJavaScript(text, "");
		else if (name.endsWith("bsh") || name.endsWith("java"))
			Macro_Runner.runBeanShell(text, "");
		else if (name.endsWith("py"))
			Macro_Runner.runPython(text, "");
		else
			IJ.runMacro(text, "");
	}

	void showHelp() {

		IJ.showMessage("Recorder", "Click \"Create\" to open the recorded commands\n" + "in an Editor window.\n" + " \n"
				+ "Click \"Run\" to execute the selected text or the line\n"
				+ "containing the cursor. Type ctrl+r as a shortcut.\n" + "In the Editor, after running \"Create\":\n"
				+ " \n" + "    Type ctrl+R (Macros>Run Macro) to\n" + "     run the macro or script.\n" + " \n"
				+ "    Use File>Save As to save it and\n" + "    ImageJ's Open command to open it.\n" + " \n"
				+ "    To create a command, save the macro or script in\n"
				+ "	   the plugins folder and run Help>Refresh Menus.\n");
	}

	public void shellClosed(ShellEvent e) {

		e.doit = false;
		WindowManager.removeWindow(Recorder.this);
		close();
		// e.doit = true;
		super.shellClosed(e);
	}

	public void close() {

		font.dispose();
		record = false;
		notRecordingThreads.clear();
		commandName = null;
		instance = null;
	}

	/**
	 * Returns the recorded text. May be called from any thread (e.g. by a macro); the text is
	 * read on the user interface thread, after all text appended before. From another thread
	 * it waits for the user interface thread: do not call it while holding a lock the user
	 * interface may need.
	 */
	public String getText() {

		if (!recordingEnabled())
			return "";
		org.eclipse.swt.widgets.Text ta = textArea;
		String[] text = { "" };
		SwtEnqueuer.runAndWait(() -> {
			if (ta != null && !ta.isDisposed())
				text[0] = ta.getText();
		});
		return text[0];
	}

	public static Recorder getInstance() {

		return instance;
	}

	public static void setForegroundColor(Color c) {

		record("setForegroundColor", c.getRed(), c.getGreen(), c.getBlue());
		fgColorSet = true;
	}

	public static void setBackgroundColor(Color c) {

		record("setBackgroundColor", c.getRed(), c.getGreen(), c.getBlue());
		bgColorSet = true;
	}

	public static void setBlackBackground() {

		String bb = Prefs.blackBackground ? "true" : "false";
		if (scriptMode)
			recordString("Prefs.blackBackground = " + bb + ";\n");
		else
			recordString("setOption(\"BlackBackground\", " + bb + ");\n");
		bbSet = true;
	}

	/** Override windowActivated in PlugInFrame. */
	public void shellActivated(ShellEvent e) {

		WindowManager.setWindow(this);
	}

	public Composite getComposite() {

		return composite;
	}
}
