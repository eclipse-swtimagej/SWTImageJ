package ij.plugin.frame;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.PrintGraphics;
import java.awt.PrintJob;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.ClipboardOwner;
import java.awt.datatransfer.Transferable;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.CharArrayReader;
import java.io.EOFException;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.LineNumberReader;
import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.DefaultInformationControl;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.DocumentEvent;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IDocumentListener;
import org.eclipse.jface.text.IRegion;
import org.eclipse.jface.text.ITextHover;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.text.ITextViewerExtension2;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.Region;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.AnnotationModel;
import org.eclipse.jface.text.source.AnnotationPainter;
import org.eclipse.jface.text.source.AnnotationRulerColumn;
import org.eclipse.jface.text.source.CompositeRuler;
import org.eclipse.jface.text.source.IAnnotationAccess;
import org.eclipse.jface.text.source.IAnnotationAccessExtension;
import org.eclipse.jface.text.source.IAnnotationPresentation;
import org.eclipse.jface.text.source.LineNumberRulerColumn;
import org.eclipse.jface.text.source.OverviewRuler;
import org.eclipse.jface.text.source.projection.ProjectionAnnotation;
import org.eclipse.jface.text.source.projection.ProjectionAnnotationModel;
import org.eclipse.jface.text.source.projection.ProjectionSupport;
import org.eclipse.jface.text.source.projection.ProjectionViewer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.events.ModifyEvent;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.events.ShellEvent;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.printing.PrintDialog;
import org.eclipse.swt.printing.Printer;
import org.eclipse.swt.printing.PrinterData;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MessageBox;
import org.eclipse.swt.widgets.Shell;

import ij.Executer;
import ij.IJ;
import ij.ImageJ;
import ij.ImagePlus;
import ij.Menus;
import ij.Prefs;
import ij.WindowManager;
import ij.gui.GenericDialog;
import ij.gui.YesNoCancelDialog;
import ij.io.SaveDialog;
import ij.macro.Debugger;
import ij.macro.FunctionFinder;
import ij.macro.Interpreter;
import ij.macro.MacroConstants;
import ij.macro.MacroRunner;
import ij.macro.Program;
import ij.plugin.JavaScriptEvaluator;
import ij.plugin.MacroInstaller;
import ij.plugin.Macro_Runner;
import ij.plugin.frame.swt.WindowSwt;
import ij.swt.Color;
import ij.text.TextWindow;
import ij.util.Tools;

/** This is a simple TextArea based editor for editing and compiling plugins. */
public class Editor extends PlugInFrame implements WindowSwt, SelectionListener, org.eclipse.swt.events.ModifyListener, org.eclipse.swt.events.KeyListener, org.eclipse.swt.events.MouseListener, ClipboardOwner, MacroConstants, Runnable, Debugger {

	/**
	 * ImportPackage statements added in front of scripts. Contains no newlines so
	 * that lines numbers in error messages are not changed.
	 */
	public static String JavaScriptIncludes = "importPackage(Packages.ij);" + "importPackage(Packages.ij.gui);" + "importPackage(Packages.ij.process);" + "importPackage(Packages.ij.measure);" + "importPackage(Packages.ij.util);" + "importPackage(Packages.ij.macro);" + "importPackage(Packages.ij.plugin);" + "importPackage(Packages.ij.io);" + "importPackage(Packages.ij.text);" + "importPackage(Packages.ij.plugin.filter);" + "importPackage(Packages.ij.plugin.frame);" + "importPackage(Packages.ij.plugin.tool);" + "importPackage(java.lang);" + "importPackage(java.awt);" + "importPackage(java.awt.image);" + "importPackage(org.eclipse.swt.graphics.Image);" + "importPackage(java.awt.geom);" + "importPackage(org.eclipse.swt.widgets.Event);" + "importPackage(java.util);" + "importPackage(java.io);" + "function print(s) {IJ.log(s);};";
	private static String JS_EXAMPLES = "img = IJ.openImage(\"http://imagej.net/images/blobs.gif\")\n" + "img = IJ.createImage(\"Untitled\", \"16-bit ramp\", 500, 500, 1)\n" + "img.show()\n" + "ip = img.getProcessor()\n" + "ip.getStats()\n" + "IJ.setAutoThreshold(img, \"IsoData\")\n" + "IJ.run(img, \"Analyze Particles...\", \"show=Overlay display clear\")\n" + "ip.invert()\n" + "ip.blurGaussian(5)\n" + "ip.get(10,10)\n" + "ip.set(10,10,222)\n" + "(To run, move cursor to end of a line and press 'enter'.\n" + "Visible images are automatically updated.)\n";
	public static final int MAX_SIZE = 28000, XINC = 10, YINC = 18;
	public static final int MONOSPACED = 1, MENU_BAR = 2, RUN_BAR = 4,
			INSTALL_BUTTON = 8;
	public static final int MACROS_MENU_ITEMS = 15;
	/** Severities for addMarker()/addMarker() - meant to be fed from a compiler/parser's own reported error/warning/info locations. */
	public static final int MARKER_ERROR = 0, MARKER_WARNING = 1,
			MARKER_INFO = 2;
	private static final String[] MARKER_ANNOTATION_TYPES = {"ij.editor.marker.error", "ij.editor.marker.warning", "ij.editor.marker.info"};
	public static final String INTERACTIVE_NAME = "Interactive Interpreter";
	static final String FONT_SIZE = "editor.font.size";
	static final String FONT_MONO = "editor.font.mono";
	static final String FONT_NAME = "editor.font.name";
	static final String CASE_SENSITIVE = "editor.case-sensitive";
	static final String DEFAULT_DIR = "editor.dir";
	static final String INSERT_SPACES = "editor.spaces";
	static final String TAB_INC = "editor.tab-inc";
	private final static int MACRO = 0, JAVASCRIPT = 1, BEANSHELL = 2,
			PYTHON = 3;
	/*
	 * "Java" is included here (even though .java files don't get a run bar of
	 * their own, see getOptions()) so that if a .java file ends up loaded into
	 * a window that already has this combo - e.g. an editor window originally
	 * opened for a macro/script and then reused for a different file - the
	 * combo has something correct to select instead of silently keeping
	 * whatever it showed before (see the language.select(i) loop below).
	 */
	private final static String[] languages = {"Macro", "JavaScript", "BeanShell", "Python", "Java"};
	private final static String[] extensions = {".ijm", ".js", ".bsh", ".py", ".java"};
	public static Editor currentMacroEditor;
	private StyledText ta;
	private String path;
	protected boolean changes;
	private static String searchString = "";
	private static boolean caseSensitive = Prefs.get(CASE_SENSITIVE, true);
	private static int lineNumber = 1;
	private static int xoffset, yoffset;
	private static int nWindows;
	private org.eclipse.swt.widgets.Menu fileMenu, editMenu;
	private Properties p = new Properties();
	private int[] macroStarts;
	private String[] macroNames;
	private org.eclipse.swt.widgets.Menu mb;
	private org.eclipse.swt.widgets.Menu macrosMenu;
	private int nMacros;
	private Program pgm;
	private int eventCount;
	private String shortcutsInUse;
	private int inUseCount;
	private MacroInstaller installer;
	private static String defaultDir = Prefs.get(DEFAULT_DIR, null);;
	private boolean dontShowWindow;
	private int[] sizes = {9, 10, 11, 12, 13, 14, 16, 18, 20, 24, 36, 48, 60, 72};
	private int fontSizeIndex = (int)Prefs.get(FONT_SIZE, 6); // defaults to 16-point
	private org.eclipse.swt.widgets.MenuItem monospaced;
	private static boolean wholeWords;
	private boolean isMacroWindow;
	private int debugStart, debugEnd;
	private static TextWindow debugWindow;
	private boolean step;
	private int previousLine;
	private static Editor instance;
	private int runToLine;
	private String downloadUrl;
	private boolean downloading;
	private FunctionFinder functionFinder;
	private ArrayList undoBuffer = new ArrayList();
	private boolean performingUndo;
	private long lastUndoCheckpointTime;
	/*
	 * Keystrokes within this many ms of the previous one are folded into the
	 * same undo step, so Ctrl/Cmd+Z reverts a burst of typing at a time
	 * instead of a single character at a time.
	 */
	private static final long UNDO_COALESCE_MILLIS = 800;
	private boolean checkForCurlyQuotes;
	private static int tabInc = (int)Prefs.get(TAB_INC, 3);
	private static boolean insertSpaces = Prefs.get(INSERT_SPACES, false);
	private org.eclipse.swt.widgets.MenuItem insertSpacesItem;
	private boolean interactiveMode;
	private Interpreter interpreter;
	private JavaScriptEvaluator evaluator;
	private int messageCount;
	private String rejectMacrosMsg;
	private org.eclipse.swt.widgets.Button runButton, installButton;
	private org.eclipse.swt.widgets.Combo language;
	private boolean visible;
	protected String text;
	protected String titleEditorShell;
	private org.eclipse.swt.graphics.Font font;
	protected ProjectionViewer sourceViewer;// Extends TextViewer!
	protected AnnotationModel _annotationModel;
	private org.eclipse.swt.graphics.Font fontNew;
	/** Explicit font family chosen via the "Font..." picker, or null to use the Monospaced Font checkbox. */
	private String fontFamily = Prefs.get(FONT_NAME, "").trim().length() > 0 ? Prefs.get(FONT_NAME, "") : null;
	private LineNumberRulerColumn lnrc;
	/* The text background the ruler colors were adjusted to (null: not yet)! */
	private org.eclipse.swt.graphics.RGB rulerTextBackground;
	private int rulerColumns;
	/** The Color most recently created and applied by syncRulerColors() - disposed there before a replacement is created. */
	private org.eclipse.swt.graphics.Color rulerSyncedBackground;
	protected JavaLineStyler lineStyler;
	protected MacroLineStyler lineMacroStyler;
	protected CompletionEditor completionEditor;
	protected Composite composite;
	boolean okayToClose;
	protected ProjectionSupport projectionSupport;
	protected ProjectionAnnotationModel projectionAnnotationModel;
	protected Document document;
	/** The document's own (non-folding-specific) annotation model - what addMarker()/clearMarkers() add to/remove from. */
	private AnnotationModel annotationModel;
	private AnnotationPainter markerAnnotationPainter;
	/** One color per MARKER_ERROR/MARKER_WARNING/MARKER_INFO, used for both the ruler dot and the squiggly underline. */
	private org.eclipse.swt.graphics.Color[] markerColors;
	private final List<Annotation> markerAnnotations = new ArrayList<>();
	/** Shared by projectionSupport and the overview ruler; caches real native Color objects, so it needs disposing on close(). */
	private EditorSharedTextColors sharedTextColors;
	protected Timer timer;
	boolean contextMenu = false;
	boolean embedded = false;

	public Editor() {

		this(24, 80, 0, MENU_BAR, false, false);
	}

	public Editor(String name) {

		this(24, 80, 0, getOptions(name), false, false);
	}

	public Editor(String name, boolean contextMenu) {

		this(24, 80, 0, getOptions(name), contextMenu, false);
	}

	/**/
	public Editor(String name, boolean contextMenu, boolean embedded) {

		this(24, 80, 0, getOptions(name), contextMenu, embedded);
	}

	public Editor(int rows, int columns, int fontSize, int options) {

		this(rows, columns, fontSize, options, false, false);
	}

	/* New Constructor to set a StyledText context menu and embedded! */
	public Editor(int rows, int columns, int fontSize, int options, boolean contextMenu, boolean embedded) {

		super("Editor", SWT.DIALOG_TRIM | SWT.RESIZE);
		this.contextMenu = contextMenu;
		this.embedded = embedded;
		Display.getDefault().syncExec(() -> {
			WindowManager.addWindow(Editor.this);
			getShell().setLayout(new FillLayout());
			composite = new Composite(shell, SWT.NONE);
			GridLayout compositeLayout = new GridLayout(1, true);
			/*
			 * GridLayout defaults to a 5px margin on every side. sourceViewer's control (the
			 * ruler columns + text area) is a direct child of this composite, so that margin
			 * showed up as extra blank space flanking the rulers - easy to mistake for the
			 * ruler columns themselves being too wide.
			 */
			compositeLayout.marginWidth = 0;
			compositeLayout.marginHeight = 0;
			composite.setLayout(compositeLayout);
			/* Add a menu to the Shell! */
			mb = new org.eclipse.swt.widgets.Menu(getShell(), SWT.BAR);
			/*
			 * Create the first menus and menu items. The Macros and Debug menus will
			 * be created when opening a specific file (see method 'create')!
			 */
			addMenuBar(options, mb);
			getShell().setMenuBar(mb);
			boolean addRunBar = (options & RUN_BAR) != 0;
			ImageJ ij = IJ.getInstance();
			if(addRunBar) {
				org.eclipse.swt.widgets.Composite panel = new org.eclipse.swt.widgets.Composite(composite, SWT.NONE);
				panel.addKeyListener(ij);
				panel.setLayoutData(new GridData(SWT.FILL, SWT.FILL, false, false, 1, 1));
				panel.setLayout(new GridLayout(3, false));
				runButton = new org.eclipse.swt.widgets.Button(panel, SWT.NONE);
				runButton.addKeyListener(ij);
				runButton.setText("Run");
				runButton.addSelectionListener(Editor.this);
				font = new org.eclipse.swt.graphics.Font(Display.getDefault(), new FontData("SansSerif", sizes[fontSizeIndex], SWT.NORMAL));
				if((options & INSTALL_BUTTON) != 0) {
					installButton = new org.eclipse.swt.widgets.Button(panel, SWT.NONE);
					installButton.addKeyListener(ij);
					installButton.setText("Install");
					installButton.addSelectionListener(Editor.this);
				}
				language = new org.eclipse.swt.widgets.Combo(panel, SWT.DROP_DOWN | SWT.READ_ONLY);
				language.addKeyListener(ij);
				for(int i = 0; i < languages.length; i++)
					language.add(languages[i]);
				language.addSelectionListener(Editor.this);
				language.select(0);
			}
			/* Shared by the ruler column, ProjectionSupport's own fold column, and markerAnnotationPainter below. */
			EditorAnnotationAccess editorAnnotationAccess = new EditorAnnotationAccess();
			/*
			 * The ruler on the right side! Passing null here (as this originally did) for the
			 * IAnnotationAccess means this overview ruler - meant to give a whole-document
			 * overview of every marker, including ones currently scrolled out of view - can
			 * never paint anything, exactly like AnnotationRulerColumn without one (see the
			 * comment on annotationRuler below). It also has its own separate per-type
			 * allow-list, just like AnnotationRulerColumn - addAnnotationType() calls for
			 * MARKER_ANNOTATION_TYPES are added once markerColors exists, further below.
			 */
			/*
			 * Declared as the concrete class (not IOverviewRuler) so setUseSaturatedColors()
			 * below is reachable - it isn't on the interface. Without it, OverviewRuler blends
			 * every registered color toward black or white for contrast (real, intentional JFace
			 * behavior - see getColor()/getStrokeColor()/getFillColor()), which for a light
			 * background and mid-tone colors like ours lands mostly toward black, muting
			 * red/orange/blue into a dark, barely-distinguishable smudge.
			 */
			sharedTextColors = new EditorSharedTextColors();
			OverviewRuler overviewRuler = new OverviewRuler(editorAnnotationAccess, 12, sharedTextColors);
			overviewRuler.setUseSaturatedColors(true);
			/* The ruler on the left side with two columns (line number, annotations)! */
			CompositeRuler ruler = new CompositeRuler();
			lnrc = new LineNumberRulerColumn();
			/* Muted grey, like Eclipse's own line number column! */
			lnrc.setForeground(Color.darkGray);
			/*
			 * Passing editorAnnotationAccess here (rather than the no-arg constructor, which
			 * leaves this column without any IAnnotationAccess at all) is what makes THIS ruler
			 * column - as opposed to the folding-only one ProjectionSupport manages internally
			 * below - actually able to paint anything: EditorAnnotationAccess.paint() only ever
			 * delegates to IAnnotationPresentation.paint(), which is never called for any
			 * annotation without an access object. This is what addMarker()'s error/warning/info
			 * dots (see MarkerAnnotation) are drawn through.
			 */
			AnnotationRulerColumn annotationRuler = new AnnotationRulerColumn(12, editorAnnotationAccess);
			/*
			 * AnnotationRulerColumn has its OWN per-type allow-list (separate from
			 * AnnotationPainter's, registered further below) - fAnnotationAccessExtension being
			 * non-null is not enough by itself; every annotation TYPE the ruler should be
			 * willing to paint at all must also be added here, or skip() always returns true
			 * and nothing is ever drawn, no matter how correct the model/access wiring is.
			 */
			for(String markerAnnotationType : MARKER_ANNOTATION_TYPES) {
				annotationRuler.addAnnotationType(markerAnnotationType);
			}
			ruler.addDecorator(0, annotationRuler);
			ruler.addDecorator(1, lnrc);
			/* Create a JFace Projection TextViewer! */
			sourceViewer = new ProjectionViewer(composite, ruler, overviewRuler, true, SWT.MULTI | SWT.BORDER | SWT.V_SCROLL | SWT.H_SCROLL);
			/*
			 * AnnotationRulerColumn (and therefore the fold ruler column ProjectionSupport
			 * creates) only ever draws an annotation by delegating to
			 * fAnnotationAccessExtension.paint(...), and only when that field is non-null.
			 * Passing null here as the IAnnotationAccess means every fold annotation is
			 * silently never painted, no matter how correct the model/positions are.
			 */
			projectionSupport = new ProjectionSupport(sourceViewer, editorAnnotationAccess, sharedTextColors);
			projectionSupport.install();
			document = new Document();
			/*
			 * SourceViewer.setDocument(document, annotationModel, ...) only builds its
			 * internal "visual annotation model" (and, through ProjectionViewer's override
			 * of createVisualAnnotationModel, the real ProjectionAnnotationModel used for
			 * folding) when the annotationModel argument is non-null! Calling the 1-arg
			 * setDocument(document) passes null and permanently disables both, so an
			 * unrelated, throwaway AnnotationModel must be passed here just to trigger that
			 * setup. It also has to happen BEFORE doOperation(TOGGLE): ProjectionViewer only
			 * wires the fold ruler column to a live model while a visual annotation model
			 * already exists. Kept (not thrown away) since addMarker()/clearMarkers() below add
			 * to/remove from this exact model - it's the same one the ruler/overview ruler are
			 * wired against.
			 */
			annotationModel = new AnnotationModel();
			sourceViewer.setDocument(document, annotationModel);
			// turn projection (code folding) mode on now that a document/visual annotation model exists
			sourceViewer.doOperation(ProjectionViewer.TOGGLE);
			/* This is the viewer's real, internally managed folding annotation model! */
			projectionAnnotationModel = sourceViewer.getProjectionAnnotationModel();
			markerColors = new org.eclipse.swt.graphics.Color[]{new org.eclipse.swt.graphics.Color(Display.getDefault(), 220, 50, 50), // MARKER_ERROR
					new org.eclipse.swt.graphics.Color(Display.getDefault(), 230, 160, 20), // MARKER_WARNING
					new org.eclipse.swt.graphics.Color(Display.getDefault(), 60, 130, 220) // MARKER_INFO
			};
			/* addAnnotationType(Object) alone registers JFace's own built-in squiggly-underline drawing strategy for that type. */
			markerAnnotationPainter = new AnnotationPainter(sourceViewer, editorAnnotationAccess);
			for(int severity = 0; severity < MARKER_ANNOTATION_TYPES.length; severity++) {
				markerAnnotationPainter.addAnnotationType(MARKER_ANNOTATION_TYPES[severity]);
				markerAnnotationPainter.setAnnotationTypeColor(MARKER_ANNOTATION_TYPES[severity], markerColors[severity]);
				overviewRuler.addAnnotationType(MARKER_ANNOTATION_TYPES[severity]);
				overviewRuler.setAnnotationTypeColor(MARKER_ANNOTATION_TYPES[severity], markerColors[severity]);
				overviewRuler.setAnnotationTypeLayer(MARKER_ANNOTATION_TYPES[severity], IAnnotationPresentation.DEFAULT_LAYER + 1);
			}
			sourceViewer.addPainter(markerAnnotationPainter);
			/*
			 * ITextViewerExtension2.setTextHover() works directly against this plain
			 * ProjectionViewer without needing a full SourceViewerConfiguration (the usual way
			 * hovers are wired in a real Eclipse editor, but overkill for just this one hover).
			 * setHoverControlCreator() MUST be called first: setTextHover() immediately tries to
			 * install the hover manager, but that install is a no-op unless a hover control
			 * creator is already set - without it, the hover is registered but nothing ever
			 * actually listens for the mouse resting over the text, so no popup ever appears.
			 */
			sourceViewer.setHoverControlCreator(shell -> new DefaultInformationControl(shell));
			sourceViewer.setTextHover(new MarkerHover(), IDocument.DEFAULT_CONTENT_TYPE, ITextViewerExtension2.DEFAULT_HOVER_STATE_MASK);
			completionEditor = new CompletionEditor(sourceViewer, Editor.this);
			/*
			 * Color.lightGray/Color.white are hardcoded light-theme RGBs (see ij.swt.Color), so
			 * in dark mode these two columns stayed light-colored while every other widget here
			 * (ta, lnrc, ...) adapts automatically since they're never given an explicit
			 * background. SWT.COLOR_WIDGET_BACKGROUND tracks the current OS theme instead.
			 */
			org.eclipse.swt.graphics.Color rulerBackground = Display.getDefault().getSystemColor(SWT.COLOR_WIDGET_BACKGROUND);
			annotationRuler.getControl().setBackground(rulerBackground);
			overviewRuler.getControl().setBackground(rulerBackground);
			sourceViewer.getControl().setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true, 7, 1));
			ta = sourceViewer.getTextWidget();
			/*
			 * An embedding application can style the text widget dark with a CSS theme (e.g., the
			 * dark theme of a RCP application) while the system colors of the rulers stay light. The rulers
			 * follow the text colors if the text background is dark (checked when the text is
			 * painted, so a later theme change is followed, too)!
			 */
			ta.addListener(SWT.Paint, _ -> syncRulerColors(ruler, overviewRuler.getControl()));
			/* Add a context menu to the StyledText widget if set! */
			if(contextMenu) {
				mb = new Menu(ta.getShell(), SWT.POP_UP);
				addMenuBar(options, mb);
				ta.setMenu(mb);
			}
			// ta.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true, 7, 1));
			ta.addModifyListener(Editor.this);
			ta.addKeyListener(Editor.this);
			ta.addMouseListener(Editor.this); // ImageJ handles keyboard shortcuts
			Editor.this.getShell().addKeyListener(ij); // ImageJ handles keyboard shortcuts
			/*
			 * The fold ruler column is added to the CompositeRuler dynamically (inside
			 * doOperation(TOGGLE) above), after the ruler's own composite/canvas already
			 * had its initial layout computed. A plain layout() only re-lays-out
			 * immediate children from cached sizes and would not notice/allocate space
			 * for that new column, so force a full recursive re-layout here.
			 */
			composite.layout(true, true);
			// getShell().layout();
			setFont();
			positionWindow();
			if(addRunBar)
				ta.setFocus(); // needed for selections to show
			if(!IJ.isJava18() && !IJ.isLinux())
				insertSpaces = false;
		});
		document.addDocumentListener(new IDocumentListener() {

			/* Adding a reconciler for the document! */
			public void documentChanged(final DocumentEvent event) {

				/*
				 * Undo-checkpoint recording lives here rather than in the widget's
				 * ModifyListener (textValueChanged) because content assist / template
				 * proposals apply their text via document.replace(...), which updates
				 * ta's displayed text but does NOT fire the widget's ModifyEvent - so
				 * an inserted completion was invisible to undo entirely. Every actual
				 * edit, typed or completion-inserted, does go through the document,
				 * so recording it here catches both uniformly.
				 */
				String currentText = event.getDocument().get();
				recordUndoCheckpoint(currentText);
				if(timer != null) {
					timer.cancel();
				}
				timer = new Timer();
				TimerTask timerTask = new TimerTask() {

					@Override
					public void run() {

						/*
						 * Deferred via asyncExec to run only after the triggering key event's own
						 * call stack (StyledText.doContent()/doBackspace() -> modifyContent() ->
						 * showCaret()/document.replace() -> ...) has fully unwound and the widget
						 * is idle again. lineStyler/lineMacroStyler cache block-comment offsets
						 * from parseBlockComments(), computed once in create() and otherwise never
						 * updated, so any edit leaves them stale relative to the live document -
						 * but reparsing/redrawing synchronously from documentChanged()/
						 * documentAboutToBeChanged() reentered StyledText mid-edit
						 * and crashed with "IllegalArgumentException: Index out of bounds" out of
						 * StyledText.setCaretLocations()/getPointAtOffset(): a style range computed
						 * from text that hadn't actually landed in the widget yet left its internal
						 * caret/TextLayout state briefly inconsistent. Doing it later, outside any
						 * edit's call stack, avoids that entirely.
						 */
						Display.getDefault().asyncExec(() -> {
							if(ta == null || ta.isDisposed())
								return;
							updateFoldingStructure();
							String liveText = ta.getText();
							if(lineStyler != null) {
								lineStyler.parseBlockComments(liveText);
								ta.redraw();
							} else if(lineMacroStyler != null) {
								lineMacroStyler.parseBlockComments(liveText);
								ta.redraw();
							}
						});
					}
				};
				timer.schedule(timerTask, 200);
			}

			@Override
			public void documentAboutToBeChanged(DocumentEvent event) {

			}
		});
	}

	/**
	 * Recomputes the foldable regions by matching curly braces in the document
	 * and updates the projection annotation model, adding/removing annotations
	 * so that the ruler's fold markers reflect the current source code.
	 */
	private void updateFoldingStructure() {

		if(projectionAnnotationModel == null) {
			return;
		}
		List<Position> positions = computeFoldingPositions(document);
		Map<ProjectionAnnotation, Position> additions = new HashMap<>();
		for(Position position : positions) {
			additions.put(new ProjectionAnnotation(), position);
		}
		List<Annotation> deletions = new ArrayList<>();
		Iterator<?> iterator = projectionAnnotationModel.getAnnotationIterator();
		while(iterator.hasNext()) {
			deletions.add((Annotation)iterator.next());
		}
		projectionAnnotationModel.modifyAnnotations(deletions.toArray(new Annotation[deletions.size()]), additions, new Annotation[0]);
	}

	/**
	 * Scans the document for matching '{' / '}' pairs, ignoring braces found
	 * inside line comments, block comments and string/char literals, and
	 * returns one foldable position for every block that spans more than one
	 * line.
	 */
	private static List<Position> computeFoldingPositions(IDocument document) {

		List<Position> positions = new ArrayList<>();
		String content = document.get();
		Deque<Integer> openOffsets = new ArrayDeque<>();
		boolean inLineComment = false;
		boolean inBlockComment = false;
		char stringChar = 0;
		int length = content.length();
		for(int i = 0; i < length; i++) {
			char c = content.charAt(i);
			char next = (i + 1 < length) ? content.charAt(i + 1) : '\0';
			if(inLineComment) {
				if(c == '\n')
					inLineComment = false;
				continue;
			}
			if(inBlockComment) {
				if(c == '*' && next == '/') {
					inBlockComment = false;
					i++;
				}
				continue;
			}
			if(stringChar != 0) {
				if(c == '\\')
					i++;
				else if(c == stringChar)
					stringChar = 0;
				continue;
			}
			if(c == '/' && next == '/') {
				inLineComment = true;
				i++;
				continue;
			}
			if(c == '/' && next == '*') {
				inBlockComment = true;
				i++;
				continue;
			}
			if(c == '"' || c == '\'') {
				stringChar = c;
				continue;
			}
			if(c == '{') {
				openOffsets.push(i);
				continue;
			}
			if(c == '}') {
				if(openOffsets.isEmpty())
					continue;
				int openOffset = openOffsets.pop();
				try {
					int startLine = document.getLineOfOffset(openOffset);
					int endLine = document.getLineOfOffset(i);
					if(endLine > startLine) {
						int startOffset = document.getLineOffset(startLine);
						int endOfEndLine = document.getLineOffset(endLine) + document.getLineLength(endLine);
						positions.add(new Position(startOffset, endOfEndLine - startOffset));
					}
				} catch(BadLocationException e) {
					// document changed concurrently, skip this region
				}
			}
		}
		return positions;
	}

	/**
	 * Minimal IAnnotationAccess/IAnnotationAccessExtension so the fold ruler column
	 * actually paints its annotations. This standalone RCP app has no dependency on
	 * org.eclipse.ui.texteditor, so Eclipse's own DefaultMarkerAnnotationAccess isn't
	 * available; ProjectionAnnotation already knows how to draw itself (it implements
	 * IAnnotationPresentation), this class just has to forward to that.
	 */
	private static class EditorAnnotationAccess implements IAnnotationAccess, IAnnotationAccessExtension {

		@Override
		public Object getType(Annotation annotation) {

			return annotation.getType();
		}

		@Override
		public boolean isMultiLine(Annotation annotation) {

			return true;
		}

		@Override
		public boolean isTemporary(Annotation annotation) {

			return !annotation.isPersistent();
		}

		@Override
		public String getTypeLabel(Annotation annotation) {

			return annotation.getType();
		}

		@Override
		public int getLayer(Annotation annotation) {

			if(annotation instanceof IAnnotationPresentation presentation) {
				return presentation.getLayer();
			}
			return IAnnotationAccessExtension.DEFAULT_LAYER;
		}

		@Override
		public void paint(Annotation annotation, GC gc, Canvas canvas, Rectangle bounds) {

			if(annotation instanceof IAnnotationPresentation presentation) {
				presentation.paint(gc, canvas, bounds);
			}
		}

		@Override
		public boolean isPaintable(Annotation annotation) {

			return annotation instanceof IAnnotationPresentation;
		}

		@Override
		public boolean isSubtype(Object annotationType, Object potentialSupertype) {

			return annotationType != null && annotationType.equals(potentialSupertype);
		}

		@Override
		public Object[] getSupertypes(Object annotationType) {

			return new Object[0];
		}
	}

	/**
	 * A suggested fix for a marker: description is shown to the user (e.g. in the hover, next
	 * to "Double-click to apply"), replacement is the text that replaces the marker's whole
	 * range when applied via applyQuickFix(int).
	 */
	public static class QuickFix {

		public final String description;
		public final String replacement;

		public QuickFix(String description, String replacement) {

			this.description = description;
			this.replacement = replacement;
		}
	}

	/**
	 * A single compiler/parser-reported marker (error/warning/info) at a specific character
	 * range. Implementing IAnnotationPresentation is what makes it paint its own colored dot
	 * in the annotation ruler - EditorAnnotationAccess.paint() already delegates to any such
	 * annotation generically, exactly like it already does for ProjectionAnnotation's own fold
	 * triangles; the squiggly underline in the text itself is drawn separately, by
	 * markerAnnotationPainter (registered per-type in the constructor). The marker's message
	 * (shown in the hover, see MarkerHover) is inherited from Annotation.getText().
	 */
	private static class MarkerAnnotation extends Annotation implements IAnnotationPresentation {

		private final org.eclipse.swt.graphics.Color color;
		private final QuickFix quickFix;

		MarkerAnnotation(int severity, String message, org.eclipse.swt.graphics.Color color, QuickFix quickFix) {

			super(MARKER_ANNOTATION_TYPES[severity], false, message);
			this.color = color;
			this.quickFix = quickFix;
		}

		@Override
		public int getLayer() {

			return IAnnotationPresentation.DEFAULT_LAYER + 1;
		}

		@Override
		public void paint(GC gc, Canvas canvas, Rectangle bounds) {

			int size = Math.max(4, Math.min(bounds.width, bounds.height) - 2);
			int x = bounds.x + Math.max(0, (bounds.width - size) / 2);
			int y = bounds.y + Math.max(0, (bounds.height - size) / 2);
			gc.setBackground(color);
			gc.fillOval(x, y, size, size);
		}
	}

	/**
	 * Shows a marker's message (and, if it has one, its quick fix's description) as a hover
	 * popup while the mouse rests over the marked-up text - registered onto sourceViewer in the
	 * constructor via ITextViewerExtension2.setTextHover(), which (unlike a full
	 * SourceViewerConfiguration) works directly against the plain ProjectionViewer already used
	 * here.
	 */
	private class MarkerHover implements ITextHover {

		@Override
		public String getHoverInfo(ITextViewer textViewer, IRegion hoverRegion) {

			MarkerAnnotation marker = findMarkerAt(hoverRegion.getOffset());
			if(marker == null) {
				return null;
			}
			String info = marker.getText();
			if(marker.quickFix != null) {
				info += "\n\nDouble-click to apply fix: " + marker.quickFix.description;
			}
			return info;
		}

		@Override
		public IRegion getHoverRegion(ITextViewer textViewer, int offset) {

			MarkerAnnotation marker = findMarkerAt(offset);
			if(marker == null) {
				return null;
			}
			Position position = annotationModel.getPosition(marker);
			return position == null ? null : new Region(position.getOffset(), position.getLength());
		}
	}

	/** @return the marker (if any) among markerAnnotations whose range includes offset, or null. */
	private MarkerAnnotation findMarkerAt(int offset) {

		for(Annotation annotation : markerAnnotations) {
			if(annotation instanceof MarkerAnnotation marker) {
				Position position = annotationModel.getPosition(marker);
				if(position != null && position.includes(offset)) {
					return marker;
				}
			}
		}
		return null;
	}

	/**
	 * Adds a marker (a colored dot in the ruler, plus a matching squiggly underline under the
	 * given text) spanning the character range [startOffset, endOffset) - meant to be fed
	 * directly from a compiler/parser's own reported error/warning/info locations, when it
	 * already works in character offsets rather than line numbers. severity is one of
	 * MARKER_ERROR/MARKER_WARNING/MARKER_INFO; message is shown as the marker's hover text. See
	 * addMarker(int,int,String) for the line-number-addressed equivalent, and getQuickFixAt(int)
	 * /applyQuickFix(int) for the optional suggested-fix mechanism.
	 */
	public void addMarker(int startOffset, int endOffset, int severity, String message) {

		addMarker(startOffset, endOffset, severity, message, null);
	}

	/** Same as addMarker(int,int,int,String), plus a suggested fix the user can apply (see applyQuickFix(int)). */
	public void addMarker(int startOffset, int endOffset, int severity, String message, QuickFix quickFix) {

		if(severity < 0 || severity >= MARKER_ANNOTATION_TYPES.length || endOffset <= startOffset) {
			return;
		}
		MarkerAnnotation annotation = new MarkerAnnotation(severity, message, markerColors[severity], quickFix);
		Position position = new Position(startOffset, endOffset - startOffset);
		Display.getDefault().syncExec(() -> {
			markerAnnotations.add(annotation);
			annotationModel.addAnnotation(annotation, position);
		});
	}

	/**
	 * Adds a marker spanning an entire line, addressed the way most compilers/parsers report
	 * their own line numbers: 1-based (line 1 is the first line). See
	 * addMarker(int,int,int,String) instead for a precise character-range marker.
	 */
	public void addMarker(int line, int severity, String message) {

		addMarker(line, severity, message, null);
	}

	/** Same as addMarker(int,int,String), plus a suggested fix the user can apply (see applyQuickFix(int)). */
	public void addMarker(int line, int severity, String message, QuickFix quickFix) {

		AtomicReference<IRegion> lineRegion = new AtomicReference<>();
		Display.getDefault().syncExec(() -> {
			try {
				lineRegion.set(document.getLineInformation(line - 1));
			} catch(BadLocationException e) {
				lineRegion.set(null);
			}
		});
		IRegion region = lineRegion.get();
		if(region == null) {
			return;
		}
		addMarker(region.getOffset(), region.getOffset() + region.getLength(), severity, message, quickFix);
	}

	/** @return the quick fix for the marker at offset, if any (see MARKER_ERROR/MARKER_WARNING/MARKER_INFO), or null. */
	public QuickFix getQuickFixAt(int offset) {

		MarkerAnnotation marker = findMarkerAt(offset);
		return marker == null ? null : marker.quickFix;
	}

	/**
	 * Replaces the marker's whole range at offset with its quick fix's replacement text (see
	 * addMarker(..., QuickFix)), then removes that marker. Also wired to a double-click on the
	 * marked-up text itself (see mouseDoubleClick()). Does nothing (returns false) if there's no
	 * marker with a quick fix at offset.
	 */
	public boolean applyQuickFix(int offset) {

		MarkerAnnotation marker = findMarkerAt(offset);
		if(marker == null || marker.quickFix == null) {
			return false;
		}
		Position position = annotationModel.getPosition(marker);
		if(position == null) {
			return false;
		}
		Display.getDefault().syncExec(() -> {
			ta.replaceTextRange(position.getOffset(), position.getLength(), marker.quickFix.replacement);
			markerAnnotations.remove(marker);
			annotationModel.removeAnnotation(marker);
		});
		return true;
	}

	/** Removes every marker previously added via addMarker() - e.g. right before a fresh compile/parse pass. */
	public void clearMarkers() {

		Display.getDefault().syncExec(() -> {
			for(Annotation annotation : markerAnnotations) {
				annotationModel.removeAnnotation(annotation);
			}
			markerAnnotations.clear();
		});
	}

	public void setContextMenuStyledText(boolean contextMenu) {

		this.contextMenu = contextMenu;
	}

	public Composite getComposite() {

		return composite;
	}

	private static int getOptions(String name) {

		int options = MENU_BAR;
		if(name == null)
			return options;
		if(name.endsWith(".ijm") || name.endsWith(".js") || name.endsWith(".bsh") || name.endsWith(".py"))
			options |= RUN_BAR;
		if(name.endsWith(".ijm"))
			options |= INSTALL_BUTTON;
		return options;
	}

	void addMenuBar(int options, Menu mb) {

		org.eclipse.swt.widgets.MenuItem m = new org.eclipse.swt.widgets.MenuItem(mb, SWT.CASCADE);
		m.setText("File");
		fileMenu = new org.eclipse.swt.widgets.Menu(getShell(), SWT.DROP_DOWN);
		m.setMenu(fileMenu);
		org.eclipse.swt.widgets.MenuItem newItem = new org.eclipse.swt.widgets.MenuItem(fileMenu, SWT.PUSH);
		newItem.setText("New...");
		int cmdOrCtrl = IJ.isMacOSX() ? SWT.COMMAND : SWT.CTRL;
		newItem.setAccelerator(cmdOrCtrl + SWT.SHIFT + 'n');
		newItem.addSelectionListener(Editor.this);
		org.eclipse.swt.widgets.MenuItem openItem = new org.eclipse.swt.widgets.MenuItem(fileMenu, SWT.PUSH);
		openItem.setText("Open...");
		openItem.setAccelerator(cmdOrCtrl + 'o');
		openItem.addSelectionListener(Editor.this);
		org.eclipse.swt.widgets.MenuItem saveItem = new org.eclipse.swt.widgets.MenuItem(fileMenu, SWT.PUSH);
		saveItem.setText("Save");
		saveItem.setAccelerator(cmdOrCtrl + 's');
		saveItem.addSelectionListener(Editor.this);
		org.eclipse.swt.widgets.MenuItem saveAsItem = new org.eclipse.swt.widgets.MenuItem(fileMenu, SWT.PUSH);
		saveAsItem.setText("Save As...");
		saveAsItem.addSelectionListener(Editor.this);
		org.eclipse.swt.widgets.MenuItem revertItem = new org.eclipse.swt.widgets.MenuItem(fileMenu, SWT.PUSH);
		revertItem.setText("Revert");
		revertItem.setAccelerator(SWT.ALT + 's');
		revertItem.addSelectionListener(Editor.this);
		org.eclipse.swt.widgets.MenuItem printItem = new org.eclipse.swt.widgets.MenuItem(fileMenu, SWT.PUSH);
		printItem.setText("Print");
		printItem.addSelectionListener(Editor.this);
		org.eclipse.swt.widgets.MenuItem medit = new org.eclipse.swt.widgets.MenuItem(mb, SWT.CASCADE);
		medit.setText("Edit");
		editMenu = new org.eclipse.swt.widgets.Menu(getShell(), SWT.DROP_DOWN);
		medit.setMenu(editMenu);
		org.eclipse.swt.widgets.MenuItem undoItem = new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.PUSH);
		undoItem.addSelectionListener(Editor.this);
		if(IJ.isWindows()) {
			undoItem.setText("Undo  Ctrl+Z");
			undoItem.setAccelerator(cmdOrCtrl + 'z');
		} else {
			undoItem.setText("Undo");
			undoItem.setAccelerator(cmdOrCtrl + 'z');
		}
		new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.SEPARATOR);
		org.eclipse.swt.widgets.MenuItem cutItem = new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.PUSH);
		cutItem.addSelectionListener(Editor.this);
		if(IJ.isWindows())
			cutItem.setText("Cut  Ctrl+X");
		else {
			cutItem.setText("Cut");
			cutItem.setAccelerator(cmdOrCtrl + 'x');
		}
		org.eclipse.swt.widgets.MenuItem copyItem = new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.PUSH);
		copyItem.addSelectionListener(Editor.this);
		if(IJ.isWindows()) {
			copyItem.setText("Copy  Ctrl+C");
			copyItem.setAccelerator(cmdOrCtrl + 'c');
		} else {
			copyItem.setText("Copy");
			copyItem.setAccelerator(cmdOrCtrl + 'c');
		}
		org.eclipse.swt.widgets.MenuItem pasteItem = new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.PUSH);
		pasteItem.addSelectionListener(Editor.this);
		if(IJ.isWindows()) {
			pasteItem.setText("Paste  Ctrl+V");
			pasteItem.setAccelerator(cmdOrCtrl + 'v');
		} else {
			pasteItem.setText("Paste");
			pasteItem.setAccelerator(cmdOrCtrl + 'v');
		}
		new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.SEPARATOR);
		org.eclipse.swt.widgets.MenuItem findItem = new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.PUSH);
		findItem.setText("Find...");
		findItem.setAccelerator(cmdOrCtrl + 'f');
		findItem.addSelectionListener(Editor.this);
		org.eclipse.swt.widgets.MenuItem findNextItem = new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.PUSH);
		findNextItem.setText("Find Next");
		findNextItem.setAccelerator(cmdOrCtrl + 'g');
		findNextItem.addSelectionListener(Editor.this);
		org.eclipse.swt.widgets.MenuItem goToLineItem = new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.PUSH);
		goToLineItem.setText("Go to Line...");
		goToLineItem.setAccelerator(cmdOrCtrl + 'l');
		goToLineItem.addSelectionListener(Editor.this);
		new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.SEPARATOR);
		org.eclipse.swt.widgets.MenuItem selectAllItem = new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.PUSH);
		selectAllItem.setText("Select All");
		selectAllItem.setAccelerator(cmdOrCtrl + 'a');
		selectAllItem.addSelectionListener(Editor.this);
		org.eclipse.swt.widgets.MenuItem balanceItem = new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.PUSH);
		balanceItem.setText("Balance");
		balanceItem.setAccelerator(cmdOrCtrl + 'b');
		balanceItem.addSelectionListener(Editor.this);
		org.eclipse.swt.widgets.MenuItem detabItem = new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.PUSH);
		detabItem.setText("Detab...");
		detabItem.addSelectionListener(Editor.this);
		org.eclipse.swt.widgets.MenuItem insertSpacesItem = new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.CHECK);
		insertSpacesItem.setText("Tab Key Inserts Spaces");
		insertSpacesItem.addSelectionListener(Editor.this);
		insertSpacesItem.addSelectionListener(Editor.this);
		insertSpacesItem.setSelection(insertSpaces);
		org.eclipse.swt.widgets.MenuItem zapGremlinsItem = new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.PUSH);
		zapGremlinsItem.setText("Zap Gremlins");
		zapGremlinsItem.addSelectionListener(Editor.this);
		org.eclipse.swt.widgets.MenuItem copyToImageInfoItem = new org.eclipse.swt.widgets.MenuItem(editMenu, SWT.PUSH);
		copyToImageInfoItem.setText("Copy to Image Info");
		copyToImageInfoItem.addSelectionListener(Editor.this);
		/* Implement for SWT! */
		/*
		 * if ((options&MENU_BAR)!=0) setMenuBar(mb);
		 */
		org.eclipse.swt.widgets.MenuItem font = new org.eclipse.swt.widgets.MenuItem(mb, SWT.CASCADE);
		font.setText("Font");
		org.eclipse.swt.widgets.Menu fontMenu = new org.eclipse.swt.widgets.Menu(getShell(), SWT.DROP_DOWN);
		font.setMenu(fontMenu);
		org.eclipse.swt.widgets.MenuItem makeTextSmallerItem = new org.eclipse.swt.widgets.MenuItem(fontMenu, SWT.PUSH);
		makeTextSmallerItem.setText("Make Text Smaller");
		makeTextSmallerItem.setAccelerator(cmdOrCtrl + '-');
		makeTextSmallerItem.addSelectionListener(Editor.this);
		org.eclipse.swt.widgets.MenuItem makeTextLargerItem = new org.eclipse.swt.widgets.MenuItem(fontMenu, SWT.PUSH);
		makeTextLargerItem.setText("Make Text Larger");
		makeTextLargerItem.setAccelerator(cmdOrCtrl + '=');
		makeTextLargerItem.addSelectionListener(Editor.this);
		new org.eclipse.swt.widgets.MenuItem(fontMenu, SWT.SEPARATOR);
		monospaced = new org.eclipse.swt.widgets.MenuItem(fontMenu, SWT.CHECK);
		monospaced.setSelection(Prefs.get(FONT_MONO, false));
		monospaced.setText("Monospaced Font");
		if((options & MONOSPACED) != 0)
			monospaced.setSelection(true);
		monospaced.addSelectionListener(Editor.this);
		org.eclipse.swt.widgets.MenuItem chooseFontItem = new org.eclipse.swt.widgets.MenuItem(fontMenu, SWT.PUSH);
		chooseFontItem.setText("Font...");
		chooseFontItem.addSelectionListener(Editor.this);
		org.eclipse.swt.widgets.MenuItem saveSettingsItem = new org.eclipse.swt.widgets.MenuItem(fontMenu, SWT.PUSH);
		saveSettingsItem.setText("Save Settings");
		saveSettingsItem.addSelectionListener(Editor.this);
	}

	public void positionWindow() {

		Dimension screen = IJ.getScreenSize();
		Point window = getShell().getSize();
		if(window.x == 0)
			return;
		int left = screen.width / 2 - window.x / 2;
		int top = screen.height / (IJ.isWindows() ? 6 : 5);
		if(IJ.isMacOSX())
			top = (screen.height - window.y) / 4;
		if(top < 0)
			top = 0;
		if(nWindows <= 0 || xoffset > 8 * XINC) {
			xoffset = 0;
			yoffset = 0;
		}
		getShell().setLocation(left + xoffset, top + yoffset);
		xoffset += XINC;
		yoffset += YINC;
		nWindows++;
	}

	void setWindowTitle(String title) {

		Menus.updateWindowMenuItem(getShell().getText(), title);
		getShell().setText(title);
	}

	public void create(String name, String text) {

		int cmdOrCtrl = IJ.isMacOSX() ? SWT.COMMAND : SWT.CTRL;
		// Decide outside the UI runnable so the confirmation dialog below can block.
		final boolean autoInstall = confirmAutoInstall(name, text);
		Display.getDefault().syncExec(() -> {
			ta.append(text);
			if(IJ.isMacOSX())
				IJ.wait(25); // needed to get setCaretPosition() on OS X
			ta.setCaretOffset(0);
			setWindowTitle(name);
			/*
			 * create() runs again on every revert()/reopen of this same ta (via open() ->
			 * create()), so remove whichever styler is currently registered first - otherwise
			 * StyledText ends up with two LineStyleListeners computing colors independently,
			 * each "winning" for whichever lines it last redrew, producing inconsistent colors
			 * across the same document.
			 */
			if(lineStyler != null) {
				ta.removeLineStyleListener(lineStyler);
				lineStyler = null;
			}
			if(lineMacroStyler != null) {
				ta.removeLineStyleListener(lineMacroStyler);
				lineMacroStyler = null;
			}
			/* Add a Java styler to the document! */
			if(name.endsWith(".java")) {
				lineStyler = new JavaLineStyler();
				lineStyler.parseBlockComments(text);
				ta.addLineStyleListener(lineStyler);
				ta.redraw();
			} else if(name.endsWith(".txt") || name.endsWith(".ijm")) {
				lineMacroStyler = new MacroLineStyler();
				lineMacroStyler.parseBlockComments(text);
				ta.addLineStyleListener(lineMacroStyler);
				ta.redraw();
			}
			/* Build the initial code folding structure! */
			updateFoldingStructure();
			/*
			 * Macro functions only make sense as completions for macro files; .java
			 * gets basic keyword/statement snippets instead; everything else gets
			 * no completion.
			 */
			if(completionEditor != null) {
				completionEditor.configureForFile(name);
			}
			/* Original ImageJ extension cases! */
			boolean macroExtension = name.endsWith(".txt") || name.endsWith(".ijm");
			if(macroExtension || name.endsWith(".js") || name.endsWith(".bsh") || name.endsWith(".py") || name.indexOf(".") == -1) {
				org.eclipse.swt.widgets.MenuItem macroItem = new org.eclipse.swt.widgets.MenuItem(mb, SWT.CASCADE);
				macroItem.setText("Macros");
				org.eclipse.swt.widgets.Menu macroMenu = new org.eclipse.swt.widgets.Menu(getShell(), SWT.DROP_DOWN);
				macroItem.setMenu(macroMenu);
				org.eclipse.swt.widgets.MenuItem runMacroItem = new org.eclipse.swt.widgets.MenuItem(macroMenu, SWT.PUSH);
				runMacroItem.setText("Run Macro");
				runMacroItem.setAccelerator(cmdOrCtrl + 'r');
				runMacroItem.addSelectionListener(Editor.this);
				org.eclipse.swt.widgets.MenuItem evaluateLineItem = new org.eclipse.swt.widgets.MenuItem(macroMenu, SWT.PUSH);
				evaluateLineItem.setText("Evaluate Line");
				evaluateLineItem.setAccelerator(cmdOrCtrl + 'y');
				evaluateLineItem.addSelectionListener(Editor.this);
				org.eclipse.swt.widgets.MenuItem abortMacroItem = new org.eclipse.swt.widgets.MenuItem(macroMenu, SWT.PUSH);
				abortMacroItem.setText("Abort Macro");
				abortMacroItem.addSelectionListener(Editor.this);
				org.eclipse.swt.widgets.MenuItem installMacrosItem = new org.eclipse.swt.widgets.MenuItem(macroMenu, SWT.PUSH);
				installMacrosItem.setText("Install Macros");
				installMacrosItem.setAccelerator(cmdOrCtrl + 'i');
				installMacrosItem.addSelectionListener(Editor.this);
				org.eclipse.swt.widgets.MenuItem macrosFunctionsItem = new org.eclipse.swt.widgets.MenuItem(macroMenu, SWT.PUSH);
				macrosFunctionsItem.setText("Macro Functions...");
				macrosFunctionsItem.setAccelerator(cmdOrCtrl + SWT.SHIFT + 'm');
				macrosFunctionsItem.addSelectionListener(Editor.this);
				org.eclipse.swt.widgets.MenuItem functionFinderItem = new org.eclipse.swt.widgets.MenuItem(macroMenu, SWT.PUSH);
				functionFinderItem.setText("Function Finder...");
				functionFinderItem.setAccelerator(cmdOrCtrl + SWT.SHIFT + 'f');
				functionFinderItem.addSelectionListener(Editor.this);
				org.eclipse.swt.widgets.MenuItem enterInteractiveModeItem = new org.eclipse.swt.widgets.MenuItem(macroMenu, SWT.PUSH);
				enterInteractiveModeItem.setText("Enter Interactive Mode");
				enterInteractiveModeItem.addSelectionListener(Editor.this);
				org.eclipse.swt.widgets.MenuItem assignToRepeatCmdItem = new org.eclipse.swt.widgets.MenuItem(macroMenu, SWT.PUSH);
				assignToRepeatCmdItem.setText("Assign to Repeat Cmd");
				assignToRepeatCmdItem.setAccelerator(cmdOrCtrl + SWT.SHIFT + 'a');
				assignToRepeatCmdItem.addSelectionListener(Editor.this);
				new org.eclipse.swt.widgets.MenuItem(macroMenu, SWT.SEPARATOR);
				org.eclipse.swt.widgets.MenuItem evaluateMacroItem = new org.eclipse.swt.widgets.MenuItem(macroMenu, SWT.PUSH);
				evaluateMacroItem.setText("Evaluate Macro");
				evaluateMacroItem.addSelectionListener(Editor.this);
				org.eclipse.swt.widgets.MenuItem evaluateJavaScriptItem = new org.eclipse.swt.widgets.MenuItem(macroMenu, SWT.PUSH);
				evaluateJavaScriptItem.setText("Evaluate JavaScript");
				evaluateJavaScriptItem.setAccelerator(cmdOrCtrl + 'j');
				evaluateJavaScriptItem.addSelectionListener(Editor.this);
				org.eclipse.swt.widgets.MenuItem evaluateBeanShellItem = new org.eclipse.swt.widgets.MenuItem(macroMenu, SWT.PUSH);
				evaluateBeanShellItem.setText("Evaluate BeanShell");
				evaluateBeanShellItem.setAccelerator(cmdOrCtrl + SWT.SHIFT + 'b');
				evaluateBeanShellItem.addSelectionListener(Editor.this);
				org.eclipse.swt.widgets.MenuItem evaluatePythonItem = new org.eclipse.swt.widgets.MenuItem(macroMenu, SWT.PUSH);
				evaluatePythonItem.setText("Evaluate Python");
				evaluatePythonItem.setAccelerator(cmdOrCtrl + 'p');
				evaluatePythonItem.addSelectionListener(Editor.this);
				org.eclipse.swt.widgets.MenuItem showLogWindowItem = new org.eclipse.swt.widgets.MenuItem(macroMenu, SWT.PUSH);
				showLogWindowItem.setText("Show Log Window");
				showLogWindowItem.setAccelerator(cmdOrCtrl + SWT.SHIFT + 'l');
				showLogWindowItem.addSelectionListener(Editor.this);
				new org.eclipse.swt.widgets.MenuItem(macroMenu, SWT.SEPARATOR);
				// MACROS_MENU_ITEMS must be updated if items are added to Editor.this menu
				if(!(name.endsWith(".js") || name.endsWith(".bsh") || name.endsWith(".py"))) {
					org.eclipse.swt.widgets.MenuItem debugItem = new org.eclipse.swt.widgets.MenuItem(mb, SWT.CASCADE);
					debugItem.setText("Debug");
					org.eclipse.swt.widgets.Menu debugMenu = new org.eclipse.swt.widgets.Menu(getShell(), SWT.DROP_DOWN);
					debugItem.setMenu(debugMenu);
					org.eclipse.swt.widgets.MenuItem debugMacroItem = new org.eclipse.swt.widgets.MenuItem(debugMenu, SWT.PUSH);
					debugMacroItem.setText("Debug Macro");
					debugMacroItem.setAccelerator(SWT.MOD1 + 'd');
					debugMacroItem.addSelectionListener(Editor.this);
					org.eclipse.swt.widgets.MenuItem stepItem = new org.eclipse.swt.widgets.MenuItem(debugMenu, SWT.PUSH);
					stepItem.setText("Step");
					stepItem.setAccelerator(SWT.MOD1 + 'e');
					stepItem.addSelectionListener(Editor.this);
					org.eclipse.swt.widgets.MenuItem traceItem = new org.eclipse.swt.widgets.MenuItem(debugMenu, SWT.PUSH);
					traceItem.setText("Trace");
					traceItem.setAccelerator(SWT.MOD1 + 't');
					traceItem.addSelectionListener(Editor.this);
					org.eclipse.swt.widgets.MenuItem fastTraceItem = new org.eclipse.swt.widgets.MenuItem(debugMenu, SWT.PUSH);
					fastTraceItem.setText("Fast Trace");
					fastTraceItem.setAccelerator(SWT.MOD1 + SWT.SHIFT + 't');
					fastTraceItem.addSelectionListener(Editor.this);
					org.eclipse.swt.widgets.MenuItem runItem = new org.eclipse.swt.widgets.MenuItem(debugMenu, SWT.PUSH);
					runItem.setText("Run");
					runItem.addSelectionListener(Editor.this);
					org.eclipse.swt.widgets.MenuItem runToInsertionPointItem = new org.eclipse.swt.widgets.MenuItem(debugMenu, SWT.PUSH);
					runToInsertionPointItem.setText("Run to Insertion Point");
					runToInsertionPointItem.setAccelerator(SWT.MOD1 + SWT.SHIFT + 'e');
					runToInsertionPointItem.addSelectionListener(Editor.this);
					org.eclipse.swt.widgets.MenuItem abortItem = new org.eclipse.swt.widgets.MenuItem(debugMenu, SWT.PUSH);
					abortItem.setText("Abort");
					abortItem.addSelectionListener(Editor.this);
				}
			} else {
				new org.eclipse.swt.widgets.MenuItem(fileMenu, SWT.SEPARATOR);
				org.eclipse.swt.widgets.MenuItem compileAndRunItem = new org.eclipse.swt.widgets.MenuItem(fileMenu, SWT.PUSH);
				compileAndRunItem.setText("Compile and Run");
				compileAndRunItem.setAccelerator(cmdOrCtrl + 'r');
				compileAndRunItem.addSelectionListener(Editor.this);
			}
			if(language != null) {
				for(int i = 0; i < languages.length; i++) {
					if(name.endsWith(extensions[i])) {
						// language.select(languages[i]);
						language.select(i);
						break;
					}
				}
			}
			if(autoInstall) {
				boolean installInPluginsMenu = !name.contains("Tool.");
				installMacros(text, installInPluginsMenu);
				if(text.startsWith("//@AutoInstallAndHide"))
					dontShowWindow = true;
			}
			if(IJ.getInstance() != null && embedded == true) {
				return;
			}
			if(IJ.getInstance() != null && !dontShowWindow)
				// show();
				getShell().setVisible(true);
			if(dontShowWindow) {
				// dispose();
				getShell().close();
				dontShowWindow = false;
			}
			if(name.equals(INTERACTIVE_NAME)) {
				enterInteractiveMode();
				String txt = ta.getText();
				ta.setCaretOffset(txt.length());
			}
			checkForCurlyQuotes = true;
			changes = false;
		});
		WindowManager.setWindow(this);
	}

	public void createMacro(String name, String text) {

		create(name, text);
	}

	public void setRejectMacrosMsg(String msg) {

		rejectMacrosMsg = msg;
	}

	public String getRejectMacrosMsg() {

		return rejectMacrosMsg;
	}

	/**
	 * Returns true if 'text' starts with "//@AutoInstall" and its macros should be
	 * installed (and any "AutoRun" macro executed) right away. Files that live in
	 * the ImageJ/macros directory (e.g. StartupMacros, the user's own tool sets)
	 * are installed as before. Anything else (File>Open, drag and drop, the recent
	 * files list, text URLs, the single-instance channel) is attacker-chosen data
	 * as far as the Editor can tell, so the user must confirm first; on Cancel the
	 * text is merely displayed.
	 */
	private boolean confirmAutoInstall(String name, String text) {

		if(text == null || name == null)
			return false;
		if(!(text.startsWith("//@AutoInstall") && (name.endsWith(".ijm") || name.endsWith(".txt"))))
			return false;
		if(rejectMacrosMsg != null)
			return true; // installMacros() shows the veto message itself
		if(isInMacrosDirectory())
			return true;
		String msg = "\"" + name + "\" starts with \"//@AutoInstall\".\n \n"
				+ "Opening it will install its macros and may immediately run an\n"
				+ "\"AutoRun\" macro with your privileges (macros can execute\n"
				+ "programs, read and write files, and download data).\n \n"
				+ "Click OK to install the macros or Cancel to only display the text.";
		return IJ.showMessageWithCancel("Install Macros?", msg);
	}

	/** Returns true if the file opened in this editor is located in the ImageJ/macros directory. */
	private boolean isInMacrosDirectory() {

		String macrosDir = Menus.getMacrosPath();
		if(path == null || macrosDir == null)
			return false;
		try {
			String dir = new File(macrosDir).getCanonicalPath();
			if(!dir.endsWith(File.separator))
				dir += File.separator;
			return new File(path).getCanonicalPath().startsWith(dir);
		} catch(IOException e) {
			return false;
		}
	}

	void installMacros(String text, boolean installInPluginsMenu) {

		if(rejectMacrosMsg != null) {
			if(rejectMacrosMsg.length() > 0)
				IJ.showMessage("", rejectMacrosMsg);
			return;
		}
		String functions = Interpreter.getAdditionalFunctions();
		if(functions != null && text != null) {
			if(!(text.endsWith("\n") || functions.startsWith("\n")))
				text = text + "\n" + functions;
			else
				text = text + functions;
		}
		installer = new MacroInstaller();
		installer.setFileName(getShell().getText());
		int nShortcuts = installer.install(text, macrosMenu);
		if(installInPluginsMenu || nShortcuts > 0)
			installer.install(null);
		dontShowWindow = installer.isAutoRunAndHide();
		currentMacroEditor = this;
	}

	/** Opens a file and replaces the text (if any) by the contents of the file. */
	public void open(String dir, String name) {

		path = dir + name;
		File file = new File(path);
		if(!file.exists()) {
			IJ.error("File not found: " + path);
			return;
		}
		try {
			StringBuffer sb = new StringBuffer(5000);
			BufferedReader r = new BufferedReader(new FileReader(file));
			while(true) {
				String s = r.readLine();
				if(s == null)
					break;
				else
					sb.append(s + "\n");
			}
			r.close();
			AtomicReference<String> textTa = new AtomicReference<String>();
			Display.getDefault().syncExec(() -> {
				textTa.set(ta.getText());
			});
			String text2 = textTa.get();
			if(ta != null && text2.length() > 0) {
				ta.setText(""); // delete previous contents (if any)
				eventCount = 0;
			}
			create(name, new String(sb));
			changes = false;
		} catch(Exception e) {
			IJ.handleException(e);
			return;
		}
	}

	public String getText() {

		AtomicReference<String> fileRef = new AtomicReference<String>();
		Display.getDefault().syncExec(() -> {
			if(ta == null)
				fileRef.set("");
			else
				fileRef.set(ta.getText());
		});
		return fileRef.get();
	}

	public StyledText getTextArea() {

		return ta;
	}

	public void display(String title, String text) {

		Display.getDefault().syncExec(() -> {
			ta.selectAll();
			// x is the offset of the first selected character, relative to the first
			// character of the widget content. y is the length of the selection.
			ta.replaceTextRange(ta.getSelectionRange().x, ta.getSelectionRange().y, text);
			ta.setCaretOffset(0);
			setWindowTitle(title);
		});
		changes = false;
		if(IJ.getInstance() != null)
			setVisible(true);
		WindowManager.setWindow(this);
	}

	void save() {

		if(path == null) {
			saveAs();
			return;
		}
		File f = new File(path);
		if(f.exists() && !f.canWrite()) {
			IJ.showMessage("Editor", "Unable to save because file is write-protected. \n \n" + path);
			return;
		}
		String text = ta.getText();
		char[] chars = new char[text.length()];
		text.getChars(0, text.length(), chars, 0);
		try {
			BufferedReader br = new BufferedReader(new CharArrayReader(chars));
			BufferedWriter bw = new BufferedWriter(new FileWriter(path));
			while(true) {
				String s = br.readLine();
				if(s == null)
					break;
				bw.write(s, 0, s.length());
				bw.newLine();
			}
			bw.close();
			IJ.showStatus(text.length() + " chars saved to " + path);
			changes = false;
		} catch(IOException e) {
		}
	}

	void compileAndRun() {

		if(path == null)
			saveAs();
		if(path != null) {
			save();
			String text = ta.getText();
			if(text.contains("implements PlugInFilter") && text.contains("IJ.run("))
				IJ.log("<<Plugins that call IJ.run() should probably implement PlugIn, not PlugInFilter.>>");
			IJ.runPlugIn("ij.plugin.Compiler", path);
		}
	}

	final void runMacro(boolean debug) {

		AtomicReference<String> rec = new AtomicReference<String>();
		Display.getDefault().syncExec(() -> {
			if(path != null)
				Macro_Runner.setFilePath(path);
			if(getShell().getText().endsWith(".js")) {
				evaluateJavaScript();
				// We need to set the values so we can return (we are in a anonymous class).
				rec.set("return");
				return;
			} else if(getShell().getText().endsWith(".bsh")) {
				evaluateScript(".bsh");
				rec.set("return");
				return;
			} else if(getShell().getText().endsWith(".py")) {
				evaluateScript(".py");
				rec.set("return");
				return;
			}
			int start = ta.getSelectionRange().x;
			int end = start + ta.getSelectionRange().y;
			String text;
			if(start == end)
				text = ta.getText();
			else
				text = ta.getSelectionText();
			Interpreter.abort(); // abort any currently running macro
			if(checkForCurlyQuotes) {
				// replace curly quotes with standard quotes; only if there are some
				// (setText would mark the text as changed and reset the scroll position)
				String text2 = ta.getText();
				if(text2.indexOf('\u201C') >= 0 || text2.indexOf('\u201D') >= 0) {
					text = text.replaceAll("\u201C", "\"");
					text = text.replaceAll("\u201D", "\"");
					text2 = text2.replaceAll("\u201C", "\"");
					text2 = text2.replaceAll("\u201D", "\"");
					ta.setText(text2);
					changes = true;
				}
				checkForCurlyQuotes = false;
			}
			currentMacroEditor = Editor.this;
			if(text.startsWith("// include ")) { // include additional functions
				String path = text.substring(11, text.indexOf("\n"));
				boolean isURL = path.startsWith("http://") || path.startsWith("https://");
				if(!isURL) {
					boolean fullPath = path.startsWith("/") || path.startsWith("\\") || path.indexOf(":\\") == 1 || path.indexOf(":/") == 1;
					if(!fullPath) {
						String macrosDir = Menus.getMacrosPath();
						if(macrosDir != null)
							path = Menus.getMacrosPath() + path;
					}
					File f = new File(path);
					if(!f.exists())
						IJ.error("Include file not found:\n" + path);
				}
				if(isURL)
					text = text + IJ.openUrlAsString(path);
				else
					text = text + IJ.openAsString(path);
			}
			rec.set(text);
		});
		// new MacroRunner(rec.get(), debug ? this : null);
		// We need to set the values so we can return (we are in a anonymous class).
		String recResult = rec.get();
		if(recResult.equals("return")) {
			return;
		}
		text = doInclude(recResult);
		MacroRunner mr = new MacroRunner();
		if(debug)
			mr.setEditor(this);
		mr.run(text);
	}

	/** Process optional #include statment at begining of macro. */
	public static String doInclude(String code) {

		if(code.startsWith("#include ") || code.startsWith("// include ")) {
			if(IJ.isWindows())
				code = code.replaceAll("\r\n", "\n");
			int offset = code.startsWith("#include ") ? 9 : 11;
			int eol = code.indexOf("\n");
			String path = code.substring(offset, eol);
			boolean isURL = path.startsWith("http://") || path.startsWith("https://");
			if(!isURL) {
				boolean fullPath = path.startsWith("/") || path.startsWith("\\") || path.indexOf(":\\") == 1 || path.indexOf(":/") == 1;
				if(!fullPath) {
					String macrosDir = Menus.getMacrosPath();
					if(macrosDir != null)
						path = Menus.getMacrosPath() + path;
				}
				File f = new File(path);
				if(!f.exists())
					IJ.error("Include file not found:\n" + path);
			}
			code = code.substring(eol + 1, code.length());
			if(isURL)
				code = "//\n" + code + IJ.openUrlAsString(path);
			else
				code = "//\n" + code + IJ.openAsString(path);
		}
		return code;
	}

	void evaluateMacro() {

		String title = getTitle();
		if(title.endsWith(".js") || title.endsWith(".bsh") || title.endsWith(".py"))
			setWindowTitle(title.substring(0, title.length() - 3) + ".ijm");
		runMacro(false);
	}

	void evaluateJavaScript() {

		if(!getTitle().endsWith(".js"))
			setWindowTitle(SaveDialog.setExtension(getTitle(), ".js"));
		int start = ta.getSelectionRange().x;
		int end = start + ta.getSelectionRange().y;
		String text;
		if(start == end)
			text = ta.getText();
		else
			text = ta.getSelectionText();
		if(text.equals(""))
			return;
		boolean strictMode = false;
		if(IJ.isJava18()) {
			// text.matches("^( |\t)*(\"use strict\"|'use strict')");
			String text40 = text.substring(0, Math.min(40, text.length()));
			strictMode = text40.contains("'use strict'") || text40.contains("\"use strict\"");
		}
		text = getJSPrefix("") + text;
		if(IJ.isJava18()) {
			text = "load(\"nashorn:mozilla_compat.js\");" + text;
			if(strictMode)
				text = "'use strict';" + text;
		}
		if(!(IJ.isMacOSX() && !IJ.is64Bit())) {
			// Use JavaScript engine built into Java 6 and later.
			IJ.runPlugIn("ij.plugin.JavaScriptEvaluator", text);
		} else {
			Object js = IJ.runPlugIn("JavaScript", text);
			if(js == null)
				download("/download/tools/JavaScript.jar");
		}
	}

	public void evaluateScript(String ext) {

		if(downloading) {
			IJ.beep();
			IJ.showStatus("Download in progress");
			return;
		}
		if(ext.endsWith(".js")) {
			evaluateJavaScript();
			return;
		}
		if(!getTitle().endsWith(ext))
			setWindowTitle(SaveDialog.setExtension(getTitle(), ext));
		int start = ta.getSelectionRange().x;
		int end = start + ta.getSelectionRange().y;
		String text;
		if(start == end)
			text = ta.getText();
		else
			text = ta.getSelectionText();
		if(text.equals(""))
			return;
		String plugin, url;
		if(ext.equals(".bsh")) {
			plugin = "bsh";
			url = "/plugins/bsh/BeanShell.jar";
		} else {
			// download Jython from http://imagej.net/ij/plugins/jython/
			plugin = "Jython";
			url = "/plugins/jython/Jython.jar";
		}
		Object obj = IJ.runPlugIn(plugin, text);
		if(obj == null)
			download(url);
	}

	private void download(String url) {

		this.downloadUrl = url;
		Thread thread = new Thread(this, "Downloader");
		thread.setPriority(Math.max(thread.getPriority() - 2, Thread.MIN_PRIORITY));
		thread.start();
	}

	void evaluateLine() {

		int start = ta.getSelectionRange().x;
		int end = start + ta.getSelectionRange().y;
		if(end > start) {
			runMacro(false);
			return;
		}
		String text = ta.getText();
		while(start > 0) {
			start--;
			if(text.charAt(start) == '\n') {
				start++;
				break;
			}
		}
		while(end < text.length() - 1) {
			end++;
			if(text.charAt(end) == '\n')
				break;
		}
		ta.setSelection(start, end);
		// ta.setSelectionEnd(end);
		runMacro(false);
	}

	void print() {

		/*
		 * PrintJob pjob = Toolkit.getDefaultToolkit().getPrintJob(this, "Cool Stuff",
		 * p); if (pjob != null) { Graphics pg = pjob.getGraphics( ); if (pg != null) {
		 * String s = ta.getText(); printString(pjob, pg, s); pg.dispose( ); } pjob.end(
		 * ); }
		 */
		PrintDialog dialog = new PrintDialog(getShell());
		PrinterData printerData = dialog.open();
		if(printerData != null) {
			// Create the printer
			Printer printer = new Printer(printerData);
			try {
				// Print the contents of the file
				ta.print(printer);
				/*
				 * Or with options: StyledTextPrintOptions options = new
				 * StyledTextPrintOptions(); options.footer = "\t\t<page>"; options.jobName =
				 * "Example"; options.printLineBackground = true; Runnable runnable =
				 * styledText.print(new Printer(), options); runnable.run();
				 */
			} catch(Exception e) {
				MessageBox mb = new MessageBox(getShell(), SWT.ICON_ERROR | SWT.OK);
				mb.setMessage(e.getMessage());
				mb.open();
			}
			// Dispose the printer
			printer.dispose();
		}
	}

	void printString(PrintJob pjob, Graphics pg, String s) {

		int pageNum = 1;
		int linesForThisPage = 0;
		int linesForThisJob = 0;
		int topMargin = 30;
		int leftMargin = 30;
		int bottomMargin = 30;
		if(!(pg instanceof PrintGraphics))
			throw new IllegalArgumentException("Graphics contextt not PrintGraphics");
		if(IJ.isMacintosh()) {
			topMargin = 0;
			leftMargin = 0;
			bottomMargin = 0;
		}
		StringReader sr = new StringReader(s);
		LineNumberReader lnr = new LineNumberReader(sr);
		String nextLine;
		int pageHeight = pjob.getPageDimension().height - bottomMargin;
		Font helv = new Font(getFontName(), Font.PLAIN, 10);
		pg.setFont(helv);
		FontMetrics fm = pg.getFontMetrics(helv);
		int fontHeight = fm.getHeight();
		int fontDescent = fm.getDescent();
		int curHeight = topMargin;
		try {
			do {
				nextLine = lnr.readLine();
				if(nextLine != null) {
					nextLine = detabLine(nextLine);
					if((curHeight + fontHeight) > pageHeight) {
						// New Page
						pageNum++;
						linesForThisPage = 0;
						pg.dispose();
						pg = pjob.getGraphics();
						if(pg != null)
							pg.setFont(helv);
						curHeight = topMargin;
					}
					curHeight += fontHeight;
					if(pg != null) {
						pg.drawString(nextLine, leftMargin, curHeight - fontDescent);
						linesForThisPage++;
						linesForThisJob++;
					}
				}
			} while(nextLine != null);
		} catch(EOFException eof) {
			// Fine, ignore
		} catch(Throwable t) { // Anything else
			IJ.handleException(t);
		}
	}

	String detabLine(String s) {

		if(s.indexOf('\t') < 0)
			return s;
		int tabSize = 4;
		StringBuffer sb = new StringBuffer((int)(s.length() * 1.25));
		char c;
		for(int i = 0; i < s.length(); i++) {
			c = s.charAt(i);
			if(c == '\t') {
				for(int j = 0; j < tabSize; j++)
					sb.append(' ');
			} else
				sb.append(c);
		}
		return sb.toString();
	}

	void undo() {

		/*
		 * if (IJ.isWindows()) { IJ.showMessage("Editor", "Press Ctrl-Z to undo");
		 * return; }
		 */
		if(IJ.debugMode)
			IJ.log("Undo1: " + undoBuffer.size());
		if(undoBuffer.size() > 1) {
			undoBuffer.remove(undoBuffer.size() - 1);
			String text = (String)undoBuffer.get(undoBuffer.size() - 1);
			performingUndo = true;
			replaceWithMinimalDiff(ta.getText(), text);
			if(IJ.debugMode)
				IJ.log("Undo2: " + undoBuffer.size() + " " + text);
		}
	}

	/**
	 * Replaces the widget's content with newText using the smallest possible
	 * replaceTextRange() covering only the part that actually differs from
	 * oldText, instead of a wholesale ta.setText(newText). A full setText()
	 * resets both the caret and the scroll position (topIndex) to the very
	 * top of the file, no matter how small the actual change is - which is
	 * exactly the "cursor jumps to the top" behaviour that made undo unusable
	 * in a long, scrolled-down file even after restoring the caret offset
	 * afterwards. A real document-based editor's undo (Eclipse included) only
	 * ever touches the changed region, which is why its viewport barely
	 * moves; this mirrors that by diffing the common leading/trailing text
	 * and replacing just what differs in between, wherever in the document
	 * that happens to be.
	 */
	private void replaceWithMinimalDiff(String oldText, String newText) {

		int prefix = 0;
		int maxPrefix = Math.min(oldText.length(), newText.length());
		while(prefix < maxPrefix && oldText.charAt(prefix) == newText.charAt(prefix))
			prefix++;
		int oldSuffix = oldText.length();
		int newSuffix = newText.length();
		while(oldSuffix > prefix && newSuffix > prefix && oldText.charAt(oldSuffix - 1) == newText.charAt(newSuffix - 1)) {
			oldSuffix--;
			newSuffix--;
		}
		String replacement = newText.substring(prefix, newSuffix);
		ta.replaceTextRange(prefix, oldSuffix - prefix, replacement);
		/*
		 * Land the caret where the undone change actually was (right after the
		 * restored text), not wherever the caret happened to already be - that
		 * was the bug: pressing undo repeatedly for edits scattered across the
		 * file just left the caret (and view) sitting at the PREVIOUS undo's
		 * location instead of following each new change to where it actually is.
		 */
		ta.setCaretOffset(newSuffix);
		revealCaretLine();
	}

	/**
	 * If the caret's line is already visible, does nothing (no gratuitous
	 * scrolling for an undo that happened to be on-screen already). Otherwise
	 * scrolls so that line ends up roughly centred, matching Eclipse: simply
	 * scrolling the minimum distance (StyledText.showSelection()) snaps the
	 * changed line to whichever edge of the viewport it approaches from,
	 * which reads as an abrupt jump; centring it instead leaves the
	 * surrounding context visible, like Eclipse's own "reveal" behaviour.
	 */
	private void revealCaretLine() {

		int line = ta.getLineAtOffset(ta.getCaretOffset());
		int topIndex = ta.getTopIndex();
		int lineHeight = ta.getLineHeight();
		int clientHeight = ta.getClientArea().height;
		int visibleLines = lineHeight > 0 ? Math.max(1, clientHeight / lineHeight) : 1;
		int bottomIndex = topIndex + visibleLines - 1;
		if(line < topIndex || line > bottomIndex) {
			ta.setTopIndex(Math.max(0, line - visibleLines / 2));
		}
	}

	boolean copy() {

		String s;
		s = ta.getSelectionText();
		/*
		 * Clipboard clip = getToolkit().getSystemClipboard(); if (clip!=null) {
		 * StringSelection cont = new StringSelection(s); clip.setContents(cont,this);
		 */
		// StringSelection cont = new StringSelection(s);
		if(s.isEmpty()) {
			return false;
		}
		org.eclipse.swt.dnd.Clipboard clip = new org.eclipse.swt.dnd.Clipboard(Display.getDefault());
		if(clip != null) {
			TextTransfer textTransfer = TextTransfer.getInstance();
			clip.setContents(new Object[]{s}, new Transfer[]{textTransfer});
			return true;
		} else
			return false;
	}

	void cut() {

		if(copy()) {
			int start = ta.getSelectionRange().x;
			int length = ta.getSelectionRange().y;
			ta.replaceTextRange(start, length, "");
			if(IJ.isMacOSX())
				ta.setCaretOffset(start);
		}
	}

	private void assignToRepeatCommand() {

		String title = getTitle();
		if(!(title.endsWith(".ijm") || title.endsWith(".txt") || !title.contains("."))) {
			IJ.error("Assign to Repeat Command", "One or more lines of macro code required.");
			return;
		}
		int start = ta.getSelectionRange().x;
		int end = ta.getSelectionRange().x + ta.getSelectionRange().y;
		String text;
		if(start == end)
			text = ta.getText();
		else
			text = ta.getSelectionText();
		Executer.setAsRepeatCommand(text);
	}

	void paste() {

		String s;
		s = ta.getSelectionText();
		org.eclipse.swt.dnd.Clipboard cb = new org.eclipse.swt.dnd.Clipboard(Display.getDefault());
		TextTransfer transfer = TextTransfer.getInstance();
		s = (String)cb.getContents(transfer);
		if(s != null) {
			int start = ta.getSelectionRange().x;
			int length = ta.getSelectionRange().y;
			ta.replaceTextRange(start, length, s);
			// if (IJ.isMacOSX())
			ta.setCaretOffset(start + s.length());
			checkForCurlyQuotes = true;
		}
	}

	// workaround for TextArea.getCaretPosition() bug on Windows
	private int offset(int pos) {

		if(!IJ.isWindows())
			return 0;
		String text = ta.getText();
		int rcount = 0;
		for(int i = 0; i <= pos; i++) {
			if(text.charAt(i) == '\r')
				rcount++;
		}
		if(IJ.debugMode)
			IJ.log("offset: " + pos + " " + rcount);
		return pos - rcount >= 0 ? rcount : 0;
	}

	void copyToInfo() {

		ImagePlus imp = WindowManager.getCurrentImage();
		if(imp == null) {
			IJ.noImage();
			return;
		}
		int start = ta.getSelectionRange().x;
		int end = ta.getSelectionRange().x + ta.getSelectionRange().y;
		String text;
		if(start == end)
			text = ta.getText();
		else
			text = ta.getSelectionText();
		imp.setProperty("Info", text);
	}

	@Override
	public void widgetSelected(SelectionEvent e) {

		if(e.widget instanceof Combo) {
			itemStateChanged(e);
		} else {
			actionPerformed(e);
		}
	}

	public void actionPerformed(SelectionEvent e) {

		String what;
		if(e.widget instanceof org.eclipse.swt.widgets.Button) {
			org.eclipse.swt.widgets.Button b = (org.eclipse.swt.widgets.Button)e.widget;
			what = b.getText();// e.getActionCommand();
		} else if(e.widget instanceof org.eclipse.swt.widgets.Combo) {
			org.eclipse.swt.widgets.Combo m = (org.eclipse.swt.widgets.Combo)e.widget;
			what = m.getText();// e.getActionCommand();
			itemStateChanged(e);
		} else {
			org.eclipse.swt.widgets.MenuItem m = (org.eclipse.swt.widgets.MenuItem)e.widget;
			what = m.getText();// e.getActionCommand();
		}
		// int flags = e.getModifiers();
		boolean altKeyDown = (e.stateMask & SWT.ALT) != 0;
		if(e.getSource() == runButton) {
			/*
			 * runMacro() already special-cases .js/.bsh/.py by checking the window
			 * title's suffix (see runMacro(boolean)) - .java needs the same
			 * treatment here, since compiling and running is a completely
			 * different action from executing macro text, not a variant of it.
			 */
			if(getShell().getText().endsWith(".java")) {
				compileAndRun();
			} else {
				runMacro(false);
			}
			return;
		} else if(e.getSource() == installButton) {
			String text = ta.getText();
			if(text.contains("macro \"") || text.contains("macro\""))
				installMacros(text, true);
			else
				IJ.error("Editor", "File must contain at least one macro or macro tool.");
			return;
		}
		if("Save".equals(what))
			save();
		else if("Compile and Run".equals(what)) {
			compileAndRun();
		} else if("Run Macro".equals(what)) {
			if(altKeyDown) {
				enableDebugging();
				runMacro(true);
			} else
				runMacro(false);
		} else if("Debug Macro".equals(what)) {
			enableDebugging();
			runMacro(true);
		} else if("Step".equals(what))
			setDebugMode(STEP);
		else if("Trace".equals(what))
			setDebugMode(TRACE);
		else if("Fast Trace".equals(what))
			setDebugMode(FAST_TRACE);
		else if("Run".equals(what))
			setDebugMode(RUN_TO_COMPLETION);
		else if("Run to Insertion Point".equals(what))
			runToInsertionPoint();
		else if("Abort".equals(what) || "Abort Macro".equals(what)) {
			Interpreter.abort();
			IJ.beep();
		} else if("Evaluate Line".equals(what))
			evaluateLine();
		else if("Install Macros".equals(what))
			installMacros(ta.getText(), true);
		else if("Macro Functions...".equals(what))
			showMacroFunctions();
		else if("Function Finder...".equals(what))
			functionFinder = new FunctionFinder(this);
		else if("Evaluate Macro".equals(what))
			evaluateMacro();
		else if("Evaluate JavaScript".equals(what))
			evaluateJavaScript();
		else if("Evaluate BeanShell".equals(what))
			evaluateScript(".bsh");
		else if("Evaluate Python".equals(what))
			evaluateScript(".py");
		else if("Show Log Window".equals(what))
			showLogWindow();
		else if("Revert".equals(what))
			revert();
		else if("Print...".equals(what))
			print();
		else if(what.startsWith("Undo"))
			undo();
		else if(what.startsWith("Paste"))
			paste();
		else if(what.equals("Copy to Image Info"))
			copyToInfo();
		else if(what.startsWith("Copy"))
			copy();
		else if(what.startsWith("Cut"))
			cut();
		else if("Save As...".equals(what))
			saveAs();
		else if("Select All".equals(what))
			selectAll();
		else if("Find...".equals(what))
			find(null);
		else if("Find Next".equals(what))
			find(searchString);
		else if("Go to Line...".equals(what))
			gotoLine();
		else if("Balance".equals(what))
			balance();
		else if("Detab...".equals(what))
			detab();
		else if("Zap Gremlins".equals(what))
			zapGremlins();
		else if("Make Text Larger".equals(what))
			changeFontSize(true);
		else if("Make Text Smaller".equals(what))
			changeFontSize(false);
		else if("Monospaced Font".equals(what)) {
			setFont();
		} else if("Font...".equals(what))
			chooseFont();
		else if("Save Settings".equals(what))
			saveSettings();
		else if("New...".equals(what))
			IJ.run("Text Window");
		else if("Open...".equals(what))
			IJ.open();
		else if(what.equals("Enter Interactive Mode"))
			enterInteractiveMode();
		else if(what.equals("Assign to Repeat Cmd"))
			assignToRepeatCommand();
		else if(what.endsWith(".ijm") || what.endsWith(".java") || what.endsWith(".js") || what.endsWith(".bsh") || what.endsWith(".py"))
			openExample(what);
		else {
			if(altKeyDown) {
				enableDebugging();
				installer.runMacro(what, this);
			} else
				installer.runMacro(what, null);
		}
	}

	/**
	 * Opens an example from the Help/Examples menu and runs if "Autorun Exampes" is
	 * checked.
	 */
	public static boolean openExample(String name) {

		boolean isJava = name.endsWith(".java");
		boolean isJavaScript = name.endsWith(".js");
		boolean isBeanShell = name.endsWith(".bsh");
		boolean isPython = name.endsWith(".py");
		boolean isMacro = name.endsWith(".ijm");
		if(!(isMacro || isJava || isJavaScript || isBeanShell || isPython))
			return false;
		boolean run = !isJava && !name.contains("_Tool") && Prefs.autoRunExamples;
		int rows = 24;
		int columns = 70;
		int options = MENU_BAR + RUN_BAR;
		if(isMacro)
			options += INSTALL_BUTTON;
		String text = null;
		Editor ed = new Editor(rows, columns, 0, options);
		String dir = "Macro/";
		if(isJava)
			dir = "Java/";
		else if(isJavaScript)
			dir = "JavaScript/";
		else if(isBeanShell)
			dir = "BeanShell/";
		else if(isPython)
			dir = "Python/";
		String url = "https://wsr.imagej.net/download/Examples/" + dir + name;
		text = IJ.openUrlAsString(url);
		if(text.startsWith("<Error: ")) {
			IJ.error("Open Example", text);
			return true;
		}
		ed.create(name, text);
		if(run)
			ed.runMacro(false);
		return true;
	}

	protected void showMacroFunctions() {

		String url = "/developer/macro/functions.html";
		String selText = ta.getSelectionText().replace("\n", " ");
		String[] selectedWords = Tools.split(selText, "/,(,[\"\'&+");
		if(selectedWords.length == 1 && selectedWords[0].length() > 0)
			url += "#" + selectedWords[0];// append selection as hash tag
		IJ.runPlugIn("ij.plugin.BrowserLauncher", IJ.URL2 + url);
	}

	final void runToInsertionPoint() {

		Interpreter interp = Interpreter.getInstance();
		if(interp == null)
			IJ.beep();
		else {
			runToLine = getCurrentLine();
			setDebugMode(RUN_TO_CARET);
		}
	}

	final int getCurrentLine() {

		int pos = ta.getCaretOffset();
		int currentLine = 0;
		String text = ta.getText();
		if(IJ.isWindows())
			text = text.replaceAll("\r\n", "\n");
		char[] chars = new char[text.length()];
		chars = text.toCharArray();
		int count = 0;
		int start = 0, end = 0;
		int len = chars.length;
		for(int i = 0; i < len; i++) {
			if(chars[i] == '\n') {
				count++;
				start = end;
				end = i;
				if(pos >= start && pos < end) {
					currentLine = count;
					break;
				}
			}
		}
		if(currentLine == 0 && pos > end)
			currentLine = count;
		return currentLine;
	}

	final void enableDebugging() {

		step = true;
		int start = ta.getSelectionRange().x;
		int end = ta.getSelectionRange().x + ta.getSelectionRange().y;
		if(start == debugStart && end == debugEnd)
			ta.setSelection(start, start);
	}

	final void setDebugMode(int mode) {

		step = true;
		Interpreter interp = Interpreter.getInstance();
		if(interp != null) {
			if(interp.getDebugger() == null)
				fixLineEndings();
			interp.setDebugger(this);
			interp.setDebugMode(mode);
		}
	}

	@Override
	public void modifyText(ModifyEvent e) {

		textValueChanged(e);
	}

	public void textValueChanged(ModifyEvent e) {

		/*
		 * Undo-checkpoint recording used to live here, but this ModifyListener is
		 * attached to the widget, and widget-level edits are only ONE of the ways
		 * the text changes - see the documentChanged() listener registered in the
		 * constructor, which is where that now happens, since it catches
		 * document.replace()-driven edits (completions, templates) too.
		 */
		if(isMacroWindow)
			return;
		// first few textValueChanged events may be bogus
		eventCount++;
		if(eventCount > 2 || !IJ.isMacOSX() && eventCount > 1)
			changes = true;
		if(IJ.isMacOSX()) // screen update bug work around
			ta.setCaretOffset(ta.getCaretOffset());
	}

	/**
	 * Records an undo checkpoint for the document's current full text. Called
	 * from the document listener (not the widget's ModifyListener) so that
	 * every real edit is captured regardless of whether it came from typing
	 * (widget -> document) or from a completion/template proposal applying
	 * itself directly via document.replace(...) (document only, never touches
	 * the widget's ModifyEvent).
	 */
	private void recordUndoCheckpoint(String text) {

		if(performingUndo) {
			performingUndo = false;
			return;
		}
		long now = System.currentTimeMillis();
		/*
		 * Every edit used to push a brand new full-text snapshot - so Ctrl/Cmd+Z
		 * only ever undid a single character (or, for a completion, sometimes
		 * nothing at all - see above), which is why undo felt broken. Instead,
		 * keep amending the MOST RECENT snapshot while edits keep happening in a
		 * quick burst, and only start a new undo step once there has been a
		 * pause (or this is the very first change) - one step per burst, like a
		 * normal editor.
		 */
		if(!undoBuffer.isEmpty() && (now - lastUndoCheckpointTime) < UNDO_COALESCE_MILLIS) {
			undoBuffer.set(undoBuffer.size() - 1, text);
		} else {
			int length = 0;
			for(int i = 0; i < undoBuffer.size(); i++)
				length += ((String)undoBuffer.get(i)).length();
			if(length < 2000000)
				undoBuffer.add(text);
			else {
				for(int i = 1; i < undoBuffer.size(); i++)
					undoBuffer.set(i - 1, undoBuffer.get(i));
				undoBuffer.set(undoBuffer.size() - 1, text);
			}
		}
		lastUndoCheckpointTime = now;
	}

	public void keyPressed(KeyEvent e) {

	}

	public void mousePressed(MouseEvent e) {

	}

	public void mouseExited(MouseEvent e) {

	}

	public void mouseEntered(MouseEvent e) {

	}

	public void mouseReleased(MouseEvent e) {

	}

	public void mouseClicked(MouseEvent e) {

	}

	private void showLinePos() { // show line numbers in status bar (Norbert Vischer)

		char[] chars = ta.getText().toCharArray();
		if(chars.length > 1e6)
			return;
		int selStart = ta.getSelectionRange().x;
		int selEnd = ta.getSelectionRange().x + ta.getSelectionRange().y;
		int line = 0;
		int startLine = 1;
		int endLine = 1;
		for(int i = 1; i <= chars.length; i++) {
			if(chars[i - 1] == '\n')
				line++;
			if(i == selStart)
				startLine = line + 1;
			if(i <= selEnd)
				endLine = line + 1;
			if(i >= selEnd)
				break;
		}
		String msg = "Line " + startLine;
		if(startLine != endLine) {
			msg += "-" + endLine;
		}
		IJ.showStatus(msg);
	}

	public void keyReleased(org.eclipse.swt.events.KeyEvent e) {

		int pos = ta.getCaretOffset();
		// showLinePos();
		if(insertSpaces && pos > 0 && e.keyCode == SWT.TAB) {
			String spaces = " ";
			for(int i = 1; i < tabInc; i++)
				spaces += " ";
			ta.replaceTextRange(pos - 1, pos, spaces);
		}
		char chara = e.character;
		if(chara == SWT.CR || chara == SWT.LF)
			chara = '\n';
		if(interactiveMode && chara == '\n')
			runMacro(e);
	}

	private void runMacro(org.eclipse.swt.events.KeyEvent e) {

		boolean isScript = getTitle().endsWith(".js");
		String text = ta.getText();
		int pos2 = ta.getCaretOffset() - 2;
		if(pos2 < 0)
			pos2 = 0;
		int pos1 = 0;
		for(int i = pos2; i >= 0; i--) {
			if(i == 0 || text.charAt(i) == '\n') {
				pos1 = i;
				break;
			}
		}
		if(isScript) {
			if(evaluator == null) {
				interpreter = null;
				evaluator = new JavaScriptEvaluator();
			}
		} else {
			if(interpreter == null) {
				evaluator = null;
				interpreter = new Interpreter();
			}
		}
		String code = text.substring(pos1, pos2 + 1);
		if(code.length() == 0 || code.equals("\n"))
			return;
		else if(code.length() <= 6 && code.contains("help")) {
			ta.append("  Type a statement (e.g., \"run('Invert')\") to run it.\n");
			ta.append("  Enter an expression (e.g., \"x/2\" or \"log(2)\") to evaluate it.\n");
			ta.append("  Move cursor to end of line and press 'enter' to repeat.\n");
			ta.append("  \"quit\" - exit interactive mode\n");
			ta.append("  " + (IJ.isMacOSX() ? "cmd" : "ctrl") + "+M - enter interactive mode\n");
			if(isScript) {
				ta.append("  \"macro\" - switch language to macro\n");
				ta.append("  \"examples\" - show JavaScript examples\n");
			} else {
				ta.append("  " + (IJ.isMacOSX() ? "cmd" : "ctrl") + "+shift+F - open Function Finder\n");
				ta.append("  \"js\" - switch language to JavaScript\n");
			}
		} else if(isScript && code.length() == 9 && code.contains("examples")) {
			ta.append(JS_EXAMPLES);
		} else if(code.length() <= 3 && code.contains("js")) {
			interactiveMode = false;
			interpreter = null;
			evaluator = null;
			changeExtension(".js");
			enterInteractiveMode();
		} else if(code.length() <= 6 && code.contains("macro")) {
			interactiveMode = false;
			interpreter = null;
			evaluator = null;
			changeExtension(".txt");
			enterInteractiveMode();
		} else if(code.length() <= 6 && code.contains("quit")) {
			interactiveMode = false;
			interpreter = null;
			evaluator = null;
			ta.append("[Exiting interactive mode.]\n");
		} else if(isScript) {
			boolean updateImage = code.contains("ip.");
			code = "load(\"nashorn:mozilla_compat.js\");" + JavaScriptIncludes + code;
			String rtn = evaluator.eval(code);
			if(rtn != null && rtn.length() > 0) {
				int index = rtn.indexOf("at line number ");
				if(index > -1)
					rtn = rtn.substring(0, index);
				insertText(rtn);
			}
			if(updateImage && (rtn == null || rtn.length() == 0)) {
				ImagePlus imp = WindowManager.getCurrentImage();
				if(imp != null)
					imp.updateAndDraw();
			}
		} else if(!code.startsWith("[Macro ") && !code.contains("waitForUser")) {
			String rtn = interpreter.eval(code);
			if(rtn != null)
				insertText(rtn);
		}
		ta.setSelection(ta.getText().length());
	}

	private void changeExtension(String ext) {

		String title = getTitle();
		int index = title.indexOf(".");
		if(index > -1)
			title = title.substring(0, index);
		getShell().setText(title + ext);
	}

	private void enterInteractiveMode() {

		if(interactiveMode)
			return;
		String title = getTitle();
		if(ta != null && ta.getText().length() > 400 && !(title.startsWith("Untitled") || title.startsWith(INTERACTIVE_NAME))) {
			GenericDialog gd = new GenericDialog("Enter Interactive Mode");
			gd.addMessage("Enter mode that supports interactive\nediting and running of macros and scripts?");
			gd.setOKLabel("Enter");
			gd.showDialog();
			if(gd.wasCanceled())
				return;
		}
		String language = title.endsWith(".js") ? "JavaScript " : "Macro ";
		messageCount++;
		String help = messageCount <= 2 ? " Type \"help\" for info." : "";
		ta.append("[" + language + "interactive mode." + help + "]\n");
		interactiveMode = true;
	}

	public void insertText(String text) {

		if(ta == null)
			return;
		int start = ta.getSelectionRange().x;
		String tex = text + "\n";
		ta.replaceTextRange(start, 0, "  " + tex);
		// ta.setSelection(ta.getText().length());
	}

	public void keyTyped(KeyEvent e) {

	}

	public void itemStateChanged(SelectionEvent e) {

		org.eclipse.swt.widgets.Combo m = (org.eclipse.swt.widgets.Combo)e.widget;
		String cmd = m.getText();// e.getActionCommand();
		// String cmd = e.text;
		if(e.getSource() == language) {
			setExtension(cmd);
			return;
		}
		// Combo item = (Combo) e.getSource();
		/*
		 * if ("Tab Key Inserts Spaces".equals(cmd)) { insertSpaces = e.getStateChange()
		 * == 1; Prefs.set(INSERT_SPACES, insertSpaces); } else setFont();
		 */
	}

	private void setExtension(String language) {

		String title = getTitle();
		int dot = title.lastIndexOf(".");
		if(dot >= 0)
			title = title.substring(0, dot);
		for(int i = 0; i < languages.length; i++) {
			if(language.equals(languages[i])) {
				title += extensions[i];
				break;
			}
		}
		setWindowTitle(title);
	}

	/**
	 * Override windowActivated in PlugInFrame to prevent Mac menu bar from being
	 * installed.
	 */
	public void windowActivated(WindowEvent e) {

		if(IJ.debugMode)
			IJ.log("Editor.windowActivated");
		WindowManager.setWindow(this);
		instance = this;
	}

	/* True while the shell itself is closing (the shell is disposed by SWT afterwards)! */
	private boolean closingFromShell;
	/* True after a successful close() (avoids a second cleanup, e.g., from a tab dispose listener)! */
	private boolean closed;

	/** Overrides shellClosed() in PlugInFrame. */
	public void shellClosed(ShellEvent e) {

		e.doit = false;
		closingFromShell = true;
		try {
			close();
		} finally {
			closingFromShell = false;
		}
		if(okayToClose) {
			e.doit = true;
			super.shellClosed(e);
		}
	}

	/** Overrides close() in PlugInFrame. */
	public void close() {

		if(closed) {
			okayToClose = true;
			return;
		}
		okayToClose = true;
		if(shell == null || shell.isDisposed()) {
			/*
			 * ij.WindowManager.closeAllWindows() (app-wide shutdown) calls close() on every
			 * registered window in turn - by the time it reaches this one, its Shell may already
			 * be disposed through a different path (e.g. a parent Composite/Shell that cascaded
			 * its own disposal first). Everything below assumes a live shell/widgets (getTitle(),
			 * sourceViewer.removePainter(), font.dispose(), ...) and would itself throw
			 * "Widget is disposed" against an already-gone one - there's nothing left to save or
			 * clean up widget-side at that point, so just keep the WindowManager registry
			 * consistent and stop.
			 */
			WindowManager.removeWindow(this);
			nWindows--;
			instance = null;
			return;
		}
		ImageJ ij = IJ.getInstance();
		if(!getTitle().equals("Errors") && changes && !IJ.isMacro() && ij != null && !ij.quittingViaMacro()) {
			String msg = "Save changes to \"" + getTitle() + "\"?";
			YesNoCancelDialog d = new YesNoCancelDialog("Editor", msg);
			if(d.cancelPressed())
				okayToClose = false;
			else if(d.yesPressed())
				save();
		}
		if(okayToClose) {
			// setVisible(false);
			// dispose();
			WindowManager.removeWindow(this);
			nWindows--;
			instance = null;
			changes = false;
			if(functionFinder != null)
				functionFinder.close();
		} else {
			/* Canceled by the user: the editor stays open and needs its fonts! */
			return;
		}
		closed = true;
		if(markerAnnotationPainter != null && sourceViewer != null) {
			/*
			 * sourceViewer.removePainter(...) - NOT markerAnnotationPainter.dispose() directly -
			 * is the correct teardown: it unregisters the painter from PaintManager AND calls
			 * its deactivate(true)/disablePainting() while the StyledText is still alive. Calling
			 * dispose() here instead leaves it registered but already nulled-out internally, so
			 * the widget's OWN later disposal cascade (TextViewer.handleDispose() ->
			 * setDocument(null,...) -> PaintManager.inputDocumentAboutToBeChanged() ->
			 * deactivate() again) throws a NullPointerException trying to remove a paint
			 * listener from an already-null text widget reference.
			 * This MUST run before font/fontNew are disposed below: deactivate(true) forces one
			 * last repaint of the squiggly decorations (redraw=true), which re-measures ta's
			 * current font via TextLayout.setFont() - if that font was already disposed first,
			 * SWT rejects it with "IllegalArgumentException: Argument not valid".
			 */
			sourceViewer.removePainter(markerAnnotationPainter);
		}
		/*
		 * If closed programmatically (e.g., the macro function close("*.ijm")) the widgets must
		 * be removed, too. Else the editor stays visible and paints with the disposed fonts
		 * below ("IllegalArgumentException: Argument not valid" in TextLayout.setFont)!
		 */
		if(!closingFromShell)
			disposeWidgets();
		if(font != null && !font.isDisposed())
			font.dispose();
		if(fontNew != null && !fontNew.isDisposed())
			fontNew.dispose();
		if(markerColors != null)
			for(org.eclipse.swt.graphics.Color color : markerColors)
				if(color != null && !color.isDisposed())
					color.dispose();
		if(sharedTextColors != null)
			sharedTextColors.dispose();
	}

	/**
	 * @return whether the last call to {@link #close()} actually deregistered this Editor from
	 *         WindowManager (false if the user cancelled an unsaved-changes prompt). Callers
	 *         that embed an Editor (e.g. ScriptExplorer) and need to know whether it's safe to
	 *         also dispose its Shell/widgets - or whether the close should be aborted instead -
	 *         should check this right after calling close().
	 */
	public boolean isOkayToClose() {

		return okayToClose;
	}

	public void saveAs() {

		String name1 = getTitle();
		if(name1.indexOf(".") == -1)
			name1 += ".txt";
		if(defaultDir != null && name1.endsWith(".java") && !defaultDir.startsWith(Menus.getPlugInsPath())) {
			defaultDir = null;
		}
		if(defaultDir == null) {
			if(name1.endsWith(".txt") || name1.endsWith(".ijm"))
				defaultDir = Menus.getMacrosPath();
			else
				defaultDir = Menus.getPlugInsPath();
		}
		SaveDialog sd = new SaveDialog("Save As...", defaultDir, name1, null);
		String name2 = sd.getFileName();
		String dir = sd.getDirectory();
		if(name2 != null) {
			if(name2.endsWith(".java"))
				updateClassName(name1, name2);
			path = dir + name2;
			save();
			changes = false;
			setWindowTitle(name2);
			setDefaultDirectory(dir);
			if(defaultDir != null)
				Prefs.set(DEFAULT_DIR, defaultDir);
			if(IJ.recording())
				Recorder.record("saveAs", "Text", path);
		}
	}

	protected void revert() {

		if(!changes)
			return;
		String title = getTitle();
		if(path == null || !(new File(path).exists()) || !path.endsWith(title)) {
			IJ.showStatus("Cannot revert, no file " + getTitle());
			return;
		}
		if(!IJ.showMessageWithCancel("Revert?", "Revert to saved version of\n\"" + getTitle() + "\"?"))
			return;
		String directory = path.substring(0, path.length() - title.length());
		open(directory, title);
		undoBuffer = new ArrayList();
		lastUndoCheckpointTime = 0;
	}

	/** Changes a plugins class name to reflect a new file name. */
	public void updateClassName(String oldName, String newName) {

		if(newName.indexOf("_") < 0)
			IJ.showMessage("Plugin Editor", "Plugins without an underscore in their name will not\n" + "be automatically installed when ImageJ is restarted.");
		if(oldName.equals(newName) || !oldName.endsWith(".java") || !newName.endsWith(".java"))
			return;
		oldName = oldName.substring(0, oldName.length() - 5);
		newName = newName.substring(0, newName.length() - 5);
		String text1 = ta.getText();
		int index = text1.indexOf("public class " + oldName);
		if(index < 0)
			return;
		String text2 = text1.substring(0, index + 13) + newName + text1.substring(index + 13 + oldName.length(), text1.length());
		ta.setText(text2);
	}

	void find(String s) {

		if(s == null) {
			GenericDialog gd = new GenericDialog("Find");
			gd.addStringField("Find: ", searchString, 20);
			String[] labels = {"Case Sensitive", "Whole Words"};
			boolean[] states = {caseSensitive, wholeWords};
			gd.addCheckboxGroup(1, 2, labels, states);
			gd.showDialog();
			if(gd.wasCanceled())
				return;
			s = gd.getNextString();
			caseSensitive = gd.getNextBoolean();
			wholeWords = gd.getNextBoolean();
			Prefs.set(CASE_SENSITIVE, caseSensitive);
		}
		if(s.equals(""))
			return;
		String text = ta.getText();
		String s2 = s;
		if(!caseSensitive) {
			text = text.toLowerCase(Locale.US);
			s = s.toLowerCase(Locale.US);
		}
		int index = -1;
		if(wholeWords) {
			int position = ta.getCaretOffset() + 1;
			while(true) {
				index = text.indexOf(s, position);
				if(index == -1)
					break;
				if(isWholeWordMatch(text, s, index))
					break;
				position = index + 1;
				if(position >= text.length() - 1) {
					index = -1;
					break;
				}
			}
		} else
			index = text.indexOf(s, ta.getCaretOffset() + 1);
		searchString = s2;
		if(index < 0) {
			IJ.beep();
			return;
		}
		ta.setSelection(index, index + s.length());
	}

	boolean isWholeWordMatch(String text, String word, int index) {

		char c = index == 0 ? ' ' : text.charAt(index - 1);
		if(Character.isLetterOrDigit(c) || c == '_')
			return false;
		c = index + word.length() >= text.length() ? ' ' : text.charAt(index + word.length());
		if(Character.isLetterOrDigit(c) || c == '_')
			return false;
		return true;
	}

	void gotoLine() {

		GenericDialog gd = new GenericDialog("Go to Line");
		gd.addNumericField("Go to line number: ", lineNumber, 0);
		gd.showDialog();
		if(gd.wasCanceled())
			return;
		int n = (int)gd.getNextNumber();
		if(n < 1)
			return;
		String text = ta.getText();
		char[] chars = new char[text.length()];
		chars = text.toCharArray();
		int count = 1, loc = 0;
		for(int i = 0; i < chars.length; i++) {
			if(chars[i] == '\n')
				count++;
			if(count == n) {
				loc = i + 1;
				break;
			}
		}
		ta.setCaretOffset(loc);
		lineNumber = n;
	}

	// extracts characters "({[]})" as string and removes inner pairs
	private void balance() { // modified: N.Vischer

		String text = ta.getText();
		char[] chars = new char[text.length()];
		chars = text.toCharArray();
		maskComments(chars);
		maskQuotes(chars);
		int position = ta.getCaretOffset();
		if(position == 0) {
			IJ.error("Balance", "This command locates the pair of brackets, curly braces or\nparentheses that surround the insertion point.");
			return;
		}
		int start = -1;
		int stop = -1;
		String leftBows = "";
		for(int i = position - 1; i >= 0; i--) {
			char ch = chars[i];
			if("({[]})".indexOf(ch) >= 0) {
				leftBows = ch + leftBows;
				leftBows = leftBows.replace("[]", "");// skip nested pairs
				leftBows = leftBows.replace("()", "");
				leftBows = leftBows.replace("{}", "");
				if(leftBows.equals("[") || leftBows.equals("{") || leftBows.equals("(")) {
					start = i;
					break;
				}
			}
		}
		String rightBows = "";
		for(int i = position; i < chars.length; i++) {
			char ch = chars[i];
			if("({[]})".indexOf(ch) >= 0) {
				rightBows += ch;
				rightBows = rightBows.replace("[]", "");// skip nested pairs
				rightBows = rightBows.replace("()", "");
				rightBows = rightBows.replace("{}", "");
				String pair = leftBows + rightBows;
				if(pair.equals("[]") || pair.equals("{}") || pair.equals("()")) {
					stop = i;
					break;
				}
			}
		}
		if(start == -1 || stop == -1) {
			IJ.beep();
			return;
		}
		// ta.setSelectionStart(start);
		// ta.setSelectionEnd(stop + 1);
		ta.setSelection(start, stop + 1);
		IJ.showStatus(chars.length + " " + position + " " + start + " " + stop);
	}

	// replaces contents of comments with blanks
	private void maskComments(char[] chars) {

		int n = chars.length;
		boolean inSlashSlashComment = false;
		boolean inSlashStarComment = false;
		for(int i = 0; i < n - 1; i++) {
			if(chars[i] == '/' && chars[i + 1] == '/')
				inSlashSlashComment = true;
			if(chars[i] == '\n')
				inSlashSlashComment = false;
			if(!inSlashSlashComment) {
				if(chars[i] == '/' && chars[i + 1] == '*')
					inSlashStarComment = true;
				if(chars[i] == '*' && chars[i + 1] == '/')
					inSlashStarComment = false;
			}
			if(inSlashSlashComment || inSlashStarComment)
				chars[i] = ' ';
		}
	}

	// replaces contents of single and double quotes with blanks - N. Vischer
	private void maskQuotes(char[] chars) {

		int n = chars.length;
		char quote = '\'';// single quote
		for(int loop = 1; loop <= 2; loop++) {
			if(loop == 2)
				quote = '"';// double quote
			boolean inQuotes = false;
			int startMask = 0;
			int stopMask = 0;
			for(int i = 0; i < n - 1; i++) {
				boolean escaped = i > 0 && chars[i - 1] == '\\';
				if(chars[i] == '\n')
					inQuotes = false;
				if(chars[i] == quote && !escaped) {
					if(!inQuotes) {
						startMask = i;
						inQuotes = true;
					} else {
						stopMask = i;
						for(int jj = startMask; jj <= stopMask; jj++) {
							chars[jj] = ' ';
						}
						inQuotes = false;
					}
				}
			}
		}
	}

	// replaces contents of comments with blanks
	private void rmaskComments(char[] chars) {

		int n = chars.length;
		boolean inSlashSlashComment = false;
		boolean inSlashStarComment = false;
		for(int i = 0; i < n - 1; i++) {
			if(chars[i] == '/' && chars[i + 1] == '/')
				inSlashSlashComment = true;
			if(chars[i] == '\n')
				inSlashSlashComment = false;
			if(chars[i] == '/' && chars[i + 1] == '*')
				inSlashStarComment = true;
			if(chars[i] == '*' && chars[i + 1] == '/')
				inSlashStarComment = false;
			if(inSlashSlashComment || inSlashStarComment)
				chars[i] = ' ';
		}
	}

	void zapGremlins() {

		String text = ta.getText();
		char[] chars = new char[text.length()];
		chars = text.toCharArray();
		int count = 0;
		boolean inQuotes = false;
		char quoteChar = 0;
		for(int i = 0; i < chars.length; i++) {
			char c = chars[i];
			if(!inQuotes && (c == '"' || c == '\'')) {
				inQuotes = true;
				quoteChar = c;
			} else {
				if(inQuotes && (c == quoteChar || c == '\n'))
					inQuotes = false;
			}
			if(!inQuotes && c != '\n' && c != '\t' && (c < 32 || c > 127)) {
				count++;
				chars[i] = ' ';
			}
		}
		if(count > 0) {
			text = new String(chars);
			ta.setText(text);
		}
		if(count > 0)
			IJ.showMessage("Zap Gremlins", count + " invalid characters converted to spaces");
		else
			IJ.showMessage("Zap Gremlins", "No invalid characters found");
	}

	private void detab() {

		GenericDialog gd = new GenericDialog("Detab");
		gd.addNumericField("Spaces per tab: ", tabInc, 0);
		gd.addCheckbox("Tab key inserts spaces: ", insertSpaces);
		gd.showDialog();
		if(gd.wasCanceled())
			return;
		int tabInc2 = tabInc;
		tabInc = (int)gd.getNextNumber();
		if(tabInc < 1)
			tabInc = 1;
		if(tabInc > 8)
			tabInc = 8;
		if(tabInc != tabInc2)
			Prefs.set(TAB_INC, tabInc);
		boolean insertSpaces2 = insertSpaces;
		insertSpaces = gd.getNextBoolean();
		if(insertSpaces != insertSpaces2) {
			Prefs.set(INSERT_SPACES, insertSpaces);
			insertSpacesItem.setSelection(insertSpaces);
		}
		int nb = 0;
		int pos = 1;
		String text = ta.getText();
		if(text.indexOf('\t') < 0)
			return;
		char[] chars = new char[text.length()];
		chars = text.toCharArray();
		StringBuffer sb = new StringBuffer((int)(chars.length * 1.25));
		for(int i = 0; i < chars.length; i++) {
			char c = chars[i];
			if(c == '\t') {
				nb = tabInc - ((pos - 1) % tabInc);
				while(nb > 0) {
					sb.append(' ');
					++pos;
					--nb;
				}
			} else if(c == '\n') {
				sb.append(c);
				pos = 1;
			} else {
				sb.append(c);
				++pos;
			}
		}
		ta.setText(sb.toString());
	}

	void selectAll() {

		ta.selectAll();
		showLinePos();
	}

	void changeFontSize(boolean larger) {

		int in = fontSizeIndex;
		if(larger) {
			fontSizeIndex++;
			if(fontSizeIndex == sizes.length)
				fontSizeIndex = sizes.length - 1;
		} else {
			fontSizeIndex--;
			if(fontSizeIndex < 0)
				fontSizeIndex = 0;
		}
		IJ.showStatus(sizes[fontSizeIndex] + " point");
		setFont();
	}

	void saveSettings() {

		Prefs.set(FONT_SIZE, fontSizeIndex);
		Prefs.set(FONT_MONO, monospaced.getSelection());
		IJ.showStatus("Font settings saved (size=" + sizes[fontSizeIndex] + ", monospaced=" + monospaced.getSelection() + ")");
	}

	/* Removes the (embedded) editor composite, its tab (e.g., Script Explorer) and the shell! */
	private void disposeWidgets() {

		if(composite != null && !composite.isDisposed()) {
			Composite parent = composite.getParent();
			if(parent instanceof org.eclipse.swt.custom.CTabFolder) {
				for(org.eclipse.swt.custom.CTabItem item : ((org.eclipse.swt.custom.CTabFolder)parent).getItems()) {
					if(item.getControl() == composite) {
						item.dispose();
						break;
					}
				}
			}
			if(!composite.isDisposed())
				composite.dispose();
		}
		if(shell != null && !shell.isDisposed())
			shell.dispose();
	}

	void setFont() {

		FontData fD0;
		if(fontFamily != null && fontFamily.length() > 0)
			fD0 = new FontData(fontFamily, sizes[fontSizeIndex], SWT.NORMAL);
		else {
			fD0 = JFaceResources.getFont(getFontName()).getFontData()[0];
			fD0.setHeight(sizes[fontSizeIndex]);
		}
		org.eclipse.swt.graphics.Font oldFont = fontNew;
		fontNew = new org.eclipse.swt.graphics.Font(Display.getDefault(), fD0);
		ta.setFont(fontNew);
		/* Keep the line numbers in lock-step with the text, like Eclipse does! */
		if(lnrc != null) {
			lnrc.setFont(fontNew);
		}
		if(oldFont != null) {
			oldFont.dispose();
		}
		/*
		 * A bigger font means wider digits, so the line-number column needs more
		 * pixels too - but nothing recomputes column widths on its own after the
		 * initial layout. Without this, big line numbers get clipped by a ruler
		 * still sized for the old, smaller font.
		 */
		if(composite != null && !composite.isDisposed()) {
			composite.layout(true, true);
		}
	}

	String getFontName() {

		return monospaced.getSelection() ? JFaceResources.TEXT_FONT : "SansSerif";
	}

	private static final String SYSTEM_DEFAULT_LABEL = "<System Default>";

	/** Opens a simple picker listing every installed font family, plus the OS's default font. */
	private void chooseFont() {

		Display display = Display.getDefault();
		java.util.TreeSet<String> names = new java.util.TreeSet<String>();
		for(FontData fd : display.getFontList(null, true))
			names.add(fd.getName());
		String systemFontName = display.getSystemFont().getFontData()[0].getName();
		final org.eclipse.swt.widgets.Shell dialog = new org.eclipse.swt.widgets.Shell(getShell(), SWT.DIALOG_TRIM | SWT.APPLICATION_MODAL | SWT.RESIZE);
		dialog.setText("Select Font");
		dialog.setLayout(new org.eclipse.swt.layout.GridLayout(1, false));
		final org.eclipse.swt.widgets.List list = new org.eclipse.swt.widgets.List(dialog, SWT.BORDER | SWT.V_SCROLL | SWT.SINGLE);
		org.eclipse.swt.layout.GridData listData = new org.eclipse.swt.layout.GridData(SWT.FILL, SWT.FILL, true, true);
		listData.widthHint = 260;
		listData.heightHint = 320;
		list.setLayoutData(listData);
		list.add(SYSTEM_DEFAULT_LABEL);
		for(String name : names)
			list.add(name);
		String current = fontFamily != null && fontFamily.length() > 0 ? fontFamily : SYSTEM_DEFAULT_LABEL;
		int index = list.indexOf(current);
		list.select(index >= 0 ? index : 0);
		list.showSelection();
		org.eclipse.swt.widgets.Composite buttons = new org.eclipse.swt.widgets.Composite(dialog, SWT.NONE);
		buttons.setLayout(new org.eclipse.swt.layout.RowLayout());
		buttons.setLayoutData(new org.eclipse.swt.layout.GridData(SWT.END, SWT.CENTER, false, false));
		org.eclipse.swt.widgets.Button okButton = new org.eclipse.swt.widgets.Button(buttons, SWT.PUSH);
		okButton.setText("OK");
		okButton.addListener(SWT.Selection, _ -> {
			String[] selection = list.getSelection();
			String chosen = selection.length > 0 ? selection[0] : SYSTEM_DEFAULT_LABEL;
			fontFamily = chosen.equals(SYSTEM_DEFAULT_LABEL) ? systemFontName : chosen;
			Prefs.set(FONT_NAME, fontFamily);
			monospaced.setSelection(isMonospacedFont(fontFamily));
			setFont();
			dialog.close();
		});
		org.eclipse.swt.widgets.Button cancelButton = new org.eclipse.swt.widgets.Button(buttons, SWT.PUSH);
		cancelButton.setText("Cancel");
		cancelButton.addListener(SWT.Selection, _ -> dialog.close());
		dialog.setDefaultButton(okButton);
		dialog.pack();
		org.eclipse.swt.graphics.Rectangle sb = getShell().getBounds();
		org.eclipse.swt.graphics.Point ds = dialog.getSize();
		dialog.setLocation(sb.x + (sb.width - ds.x) / 2, sb.y + (sb.height - ds.y) / 2);
		dialog.open();
	}

	/** Heuristic: a monospaced font renders a narrow and a wide character at the same width. */
	private static boolean isMonospacedFont(String family) {

		Font f = new Font(family, Font.PLAIN, 12);
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.FontMetrics fm = img.getGraphics().getFontMetrics(f);
		return fm.charWidth('i') == fm.charWidth('W');
	}

	public void setFont(org.eclipse.swt.graphics.Font font) {

		Display.getDefault().syncExec(() -> {
			ta.setFont(font);
		});
	}

	public int getFontSize() {

		return sizes[fontSizeIndex];
	}

	public void append(String s) {

		ta.append(s);
	}

	public void setIsMacroWindow(boolean mw) {

		isMacroWindow = mw;
	}

	public static void setDefaultDirectory(String dir) {

		dir = IJ.addSeparator(dir);
		defaultDir = dir;
	}

	public void lostOwnership(Clipboard clip, Transferable cont) {

	}

	public int debug(Interpreter interp, int mode) {

		if(IJ.debugMode)
			IJ.log("debug: " + interp.getLineNumber() + "  " + mode + "  " + interp);
		if(mode == RUN_TO_COMPLETION)
			return 0;
		int n = interp.getLineNumber();
		if(mode == RUN_TO_CARET) {
			if(n == runToLine) {
				mode = STEP;
				interp.setDebugMode(mode);
			} else
				return 0;
		}
		if(!isShellVisible()) { // abort macro if user closes window
			interp.abortMacro();
			return 0;
		}
		if(n == previousLine) {
			previousLine = 0;
			return 0;
		}
		/* Changed for SWT! */
		Object win = WindowManager.getActiveWindow();
		if(win != this)
			IJ.wait(50);
		Display.getDefault().syncExec(() -> {
			getShell().setActive();
		});
		previousLine = n;
		Display.getDefault().syncExec(() -> {
			text = ta.getText();
			if(IJ.isWindows())
				text = text.replaceAll("\r\n", "\n");
			ta.setText(text);
		});
		char[] chars = new char[text.length()];
		chars = text.toCharArray();
		int count = 1;
		debugStart = 0;
		int len = chars.length;
		debugEnd = len;
		for(int i = 0; i < len; i++) {
			if(chars[i] == '\n')
				count++;
			if(count == n && debugStart == 0)
				debugStart = i + 1;
			else if(count == n + 1) {
				debugEnd = i;
				break;
			}
		}
		// IJ.log("debug: "+debugStart+" "+debugEnd+" "+len+" "+count);
		if(debugStart == 1)
			debugStart = 0;
		if((debugStart == 0 || debugStart == len) && debugEnd == len)
			return 0; // skip code added with Interpreter.setAdditionalFunctions()
		Display.getDefault().syncExec(() -> {
			ta.setSelection(debugStart, debugEnd);
		});
		if(debugWindow != null && !debugWindow.isShellVisible()) {
			interp.setDebugger(null);
			debugWindow = null;
		} else
			debugWindow = interp.updateDebugWindow(interp.getVariables(), debugWindow);
		if(debugWindow != null) {
			interp.updateArrayInspector();
			Display.getDefault().syncExec(() -> {
				getShell().setActive();
			});
		}
		if(mode == STEP) {
			step = false;
			while(!step && !interp.done() && isShellVisible()) {
				IJ.wait(5);
			}
		} else {
			if(mode == FAST_TRACE)
				IJ.wait(5);
			else
				IJ.wait(150);
		}
		return 0;
	}

	private boolean isShellVisible() {

		/*
		 * An embedded Editor's own top-level Shell is intentionally never shown - only its
		 * composite is reparented into whatever container embeds it (e.g. ScriptExplorer's
		 * CTabFolder), so shellEd.isVisible() below is always false for it, which would make
		 * every debug()/step callback think "the user closed the window" and immediately
		 * abort the macro. What actually matters here for an embedded Editor is whether it -
		 * i.e. its still-open tab - has been closed/disposed yet, not raw OS-level visibility.
		 */
		if(embedded) {
			return shell != null && !shell.isDisposed();
		}
		visible = false;
		Display.getDefault().syncExec(() -> {
			Shell shellEd = getShell();
			if(shellEd != null && !shell.isDisposed()) {
				visible = shellEd.isVisible();
			}
		});
		return visible;
	}

	public static Editor getInstance() {

		return instance;
	}

	public static String getJSPrefix(String arg) {

		if(arg == null)
			arg = "";
		return JavaScriptIncludes + "function getArgument() {return \"" + arg + "\";};";
	}

	/** Changes Windows (CRLF) line separators to line feeds (LF). */
	public void fixLineEndings() {

		if(!IJ.isWindows())
			return;
		String text = ta.getText();
		text = text.replaceAll("\r\n", "\n");
		ta.setText(text);
	}

	public void showLogWindow() {

		Object log = WindowManager.getWindow("Log");
		if(log != null) {
			if(log instanceof Shell) {
				((Shell)log).setActive();
			} else if(log instanceof WindowSwt) {
				((WindowSwt)log).getShell().setActive();
			}
		} else
			IJ.log("");
	}

	public boolean fileChanged() {

		return changes;
	}

	/** Downloads BeanShell or Jython interpreter using a separate thread. */
	public void run() {

		if(downloading || downloadUrl == null)
			return;
		downloading = true;
		boolean ok = Macro_Runner.downloadJar(downloadUrl);
		downloading = false;
	}

	@Override
	public void mouseDoubleClick(org.eclipse.swt.events.MouseEvent arg0) {

		try {
			applyQuickFix(ta.getOffsetAtPoint(new Point(arg0.x, arg0.y)));
		} catch(IllegalArgumentException e) {
			// double-click landed past the end of a line/the document - nothing to apply there
		}
	}

	@Override
	public void mouseDown(org.eclipse.swt.events.MouseEvent arg0) {

	}

	@Override
	public void mouseUp(org.eclipse.swt.events.MouseEvent arg0) {

		showLinePos();
		/* also for mouse clicked! */
		// showLinePos();
	}

	@Override
	public void keyPressed(org.eclipse.swt.events.KeyEvent evt) {

		// IJ.setKeyDown(evt.keyCode);
		if((evt.stateMask & SWT.MOD1) != 0) {
			/*
			 * Cmd on macOS, Ctrl on Windows/Linux (SWT.MOD1 is the platform's primary
			 * accelerator modifier). Match on the produced character rather than a
			 * single fixed key combo so this works regardless of keyboard layout, and
			 * also accept the numeric keypad +/-.
			 */
			if(evt.character == '+' || evt.character == '=' || evt.keyCode == SWT.KEYPAD_ADD) {
				changeFontSize(true);
				evt.doit = false;
				return;
			} else if(evt.character == '-' || evt.character == '_' || evt.keyCode == SWT.KEYPAD_SUBTRACT) {
				changeFontSize(false);
				evt.doit = false;
				return;
			} else if(evt.character == 'z' || evt.character == 'Z') {
				/*
				 * The Undo menu item's accelerator (also cmdOrCtrl + 'z') only fires
				 * when THIS editor's own Shell/menu bar is the active one - true when
				 * it's a standalone floating window, but never true when embedded
				 * inside a host RCP application's shell (e.g. openchrom), since the
				 * editor's own Shell is never shown there and the host's completely
				 * unrelated menu bar is what's actually active. Handling it here too,
				 * directly against the widget that actually has focus, works either
				 * way.
				 */
				undo();
				evt.doit = false;
				return;
			} else if((evt.character == 'a' || evt.character == 'A') && (evt.stateMask & SWT.SHIFT) == 0) {
				/*
				 * Same reasoning as the undo case above: the Select All menu item's
				 * accelerator (cmdOrCtrl + 'a') only fires when this editor's own
				 * Shell/menu bar is active, which is never the case when embedded in
				 * a host RCP application's shell. Handle it here too.
				 */
				selectAll();
				evt.doit = false;
				return;
			}
			/*
			 * Same reasoning as Undo/Select All above, extended to every other menu
			 * accelerator that matters for an embedded (Script Explorer) tab: Save,
			 * Run/Compile and Run, and the whole Debug menu, none of which fire via
			 * their MenuItem.setAccelerator() when this Editor's own Shell is never
			 * the active one. Checked directly against the widget that actually has
			 * focus instead, so it works the same whether the Editor is a standalone
			 * floating window or embedded in a host application/CTabFolder.
			 */
			boolean shiftDown = (evt.stateMask & SWT.SHIFT) != 0;
			if(evt.character == 's' || evt.character == 'S') {
				save();
				evt.doit = false;
				return;
			} else if(evt.character == 'r' || evt.character == 'R') {
				if(getShell().getText().endsWith(".java"))
					compileAndRun();
				else
					runMacro(false);
				evt.doit = false;
				return;
			} else if(evt.character == 'd' || evt.character == 'D') {
				enableDebugging();
				runMacro(true);
				evt.doit = false;
				return;
			} else if(shiftDown && (evt.character == 'e' || evt.character == 'E')) {
				runToInsertionPoint();
				evt.doit = false;
				return;
			} else if(evt.character == 'e' || evt.character == 'E') {
				setDebugMode(STEP);
				evt.doit = false;
				return;
			} else if(shiftDown && (evt.character == 't' || evt.character == 'T')) {
				setDebugMode(FAST_TRACE);
				evt.doit = false;
				return;
			} else if(evt.character == 't' || evt.character == 'T') {
				setDebugMode(TRACE);
				evt.doit = false;
				return;
			} else if(shiftDown && (evt.character == 'f' || evt.character == 'F')) {
				functionFinder = new FunctionFinder(this);
				evt.doit = false;
				return;
			} else if(evt.character == 'f' || evt.character == 'F') {
				find(null);
				evt.doit = false;
				return;
			} else if(evt.character == 'g' || evt.character == 'G') {
				find(searchString);
				evt.doit = false;
				return;
			} else if(shiftDown && (evt.character == 'l' || evt.character == 'L')) {
				showLogWindow();
				evt.doit = false;
				return;
			} else if(evt.character == 'l' || evt.character == 'L') {
				gotoLine();
				evt.doit = false;
				return;
			} else if(shiftDown && (evt.character == 'b' || evt.character == 'B')) {
				evaluateScript(".bsh");
				evt.doit = false;
				return;
			} else if(evt.character == 'b' || evt.character == 'B') {
				balance();
				evt.doit = false;
				return;
			} else if(shiftDown && (evt.character == 'a' || evt.character == 'A')) {
				assignToRepeatCommand();
				evt.doit = false;
				return;
			} else if(evt.character == 'y' || evt.character == 'Y') {
				evaluateLine();
				evt.doit = false;
				return;
			} else if(evt.character == 'i' || evt.character == 'I') {
				installMacros(ta.getText(), true);
				evt.doit = false;
				return;
			} else if(shiftDown && (evt.character == 'm' || evt.character == 'M')) {
				showMacroFunctions();
				evt.doit = false;
				return;
			} else if(evt.character == 'j' || evt.character == 'J') {
				evaluateJavaScript();
				evt.doit = false;
				return;
			} else if(evt.character == 'p' || evt.character == 'P') {
				evaluateScript(".py");
				evt.doit = false;
				return;
			}
		}
		completionEditor.keyPressed(evt);
	}

	@Override
	public void widgetDefaultSelected(SelectionEvent arg0) {

	}

	/*
	 * Adjusts the colors of all ruler columns (annotations, line numbers and the folding column
	 * which ProjectionSupport adds later) to match the text widget's own background exactly -
	 * previously only the dark-mode branch did this (building a Color from ta's own background
	 * RGB); the light-mode branch instead fell back to the generic SWT.COLOR_WIDGET_BACKGROUND
	 * system color, which on most platforms is a light grey, not the pure white ta actually uses -
	 * visibly mismatched background seam on light themes, "since a while" tracking back to when
	 * that fallback was introduced. Always deriving the color from ta's live background instead
	 * matches exactly in either mode, with no light/dark special case needed for the color itself
	 * (only the line-number foreground still varies - a readable muted blend on dark backgrounds,
	 * plain dark grey otherwise).
	 */
	private void syncRulerColors(CompositeRuler ruler, org.eclipse.swt.widgets.Control overview) {

		if(ta == null || ta.isDisposed()) {
			return;
		}
		org.eclipse.swt.graphics.RGB bg = ta.getBackground().getRGB();
		/* The folding column can be added after the first check: count the columns, too! */
		int columns = 0;
		for(java.util.Iterator<?> it = ruler.getDecoratorIterator(); it.hasNext(); it.next()) {
			columns++;
		}
		if(bg.equals(rulerTextBackground) && columns == rulerColumns) {
			return;
		}
		rulerTextBackground = bg;
		rulerColumns = columns;
		boolean dark = (bg.red * 299 + bg.green * 587 + bg.blue * 114) / 1000 < 128;
		if(rulerSyncedBackground != null && !rulerSyncedBackground.isDisposed()) {
			rulerSyncedBackground.dispose();
		}
		org.eclipse.swt.graphics.Color background = new org.eclipse.swt.graphics.Color(bg);
		rulerSyncedBackground = background;
		for(java.util.Iterator<?> it = ruler.getDecoratorIterator(); it.hasNext();) {
			Object column = it.next();
			if(column instanceof LineNumberRulerColumn) {
				LineNumberRulerColumn numbers = (LineNumberRulerColumn)column;
				numbers.setBackground(background);
				if(dark) {
					org.eclipse.swt.graphics.RGB fg = ta.getForeground().getRGB();
					/* The line numbers in a muted tone between text and background! */
					numbers.setForeground(new org.eclipse.swt.graphics.Color((fg.red + bg.red) / 2, (fg.green + bg.green) / 2, (fg.blue + bg.blue) / 2));
				} else {
					numbers.setForeground(Color.darkGray);
				}
				numbers.redraw();
			} else if(column instanceof org.eclipse.jface.text.source.IVerticalRulerColumn) {
				org.eclipse.swt.widgets.Control control = ((org.eclipse.jface.text.source.IVerticalRulerColumn)column).getControl();
				if(control != null && !control.isDisposed()) {
					control.setBackground(background);
					control.redraw();
				}
			}
		}
		overview.setBackground(background);
		overview.redraw();
	}
}