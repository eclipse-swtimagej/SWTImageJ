package ij.gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.image.IndexColorModel;
import java.util.Timer;
import java.util.TimerTask;
import java.util.Vector;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.DisposeEvent;
import org.eclipse.swt.events.DisposeListener;
import org.eclipse.swt.events.MouseEvent;
import org.eclipse.swt.events.MouseListener;
import org.eclipse.swt.events.MouseMoveListener;
import org.eclipse.swt.events.MouseTrackListener;
import org.eclipse.swt.events.MouseWheelListener;
import org.eclipse.swt.events.PaintEvent;
import org.eclipse.swt.events.PaintListener;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageDataProvider;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.imagej.editor.ExtendedPopupMenu;
import org.eclipse.swt.internal.DPIUtil;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.Shell;
import org.jfree.swt.SWTGraphics2D;
import org.jfree.swt.SWTUtils;

import ij.IJ;
import ij.ImageJ;
import ij.CompositeImage;
import ij.ImagePlus;
import ij.Menus;
import ij.Prefs;
import ij.WindowManager;
import ij.macro.MacroRunner;
import ij.measure.ResultsTable;
import ij.plugin.PointToolOptions;
import ij.plugin.WandToolOptions;
import ij.plugin.frame.Recorder;
import ij.plugin.frame.RoiManager;
import ij.plugin.tool.PlugInTool;
import ij.process.Blitter;
import ij.process.ByteProcessor;
import ij.process.ColorProcessor;
import ij.process.FloatPolygon;
import ij.process.ImageProcessor;
import ij.process.IntProcessor;
import ij.swt.SwtToAwtLegacy;
import ij.util.Tools;

public class ImageCanvas extends Canvas implements MouseListener, MouseWheelListener, MouseTrackListener, Cloneable, MouseMoveListener, PaintListener, DisposeListener {

	protected int startX;
	protected int startY;
	protected int endX;
	protected int endY;
	private Display shellDisplay;
	protected org.eclipse.swt.graphics.Cursor defaultCursor = new org.eclipse.swt.graphics.Cursor(shellDisplay, SWT.CURSOR_ARROW);
	protected org.eclipse.swt.graphics.Cursor handCursor = new org.eclipse.swt.graphics.Cursor(shellDisplay, SWT.CURSOR_HAND);
	protected org.eclipse.swt.graphics.Cursor moveCursor = new org.eclipse.swt.graphics.Cursor(shellDisplay, SWT.CURSOR_SIZEALL);
	protected org.eclipse.swt.graphics.Cursor crosshairCursor = new org.eclipse.swt.graphics.Cursor(shellDisplay, SWT.CURSOR_CROSS);
	public static boolean usePointer = Prefs.usePointerCursor;
	protected ImagePlus imp;
	protected Image img; // the image to display!
	protected boolean imageUpdated;
	/*
	 * Large images: the window draws only the visible region (the viewport image, see
	 * getViewportImage()) instead of an SWT image of the whole image (SWT fails above
	 * 536,870,911 pixels, cairo on Linux above 32767 pixels on a side). Only the display:
	 * the pixels of the image are only read.
	 */
	public static final long VIEWPORT_PIXELS = 4_000_000L;
	/*
	 * The threshold in megapixels (Edit>Options>Appearance, saved in the preferences): images
	 * with more pixels are drawn from the visible region. Default VIEWPORT_PIXELS (4 MP, about
	 * 2000 x 2000): from there the update after a change (filter, LUT, display range, threshold)
	 * is faster with the viewport, while scrolling and zooming copy the visible region again
	 * (below one frame, see getViewportImage()). Higher values draw more images as before.
	 */
	public static final String VIEWPORT_KEY = "canvas.viewport.mp";
	/*
	 * At most 536 MP: SWT cannot create an image of more than 536,870,911 pixels (4 bytes per
	 * pixel in one Java array), larger images must always use the viewport.
	 */
	public static final double VIEWPORT_MIN_MP = 1, VIEWPORT_MAX_MP = 536;
	/** The values offered in Edit>Options>Appearance (megapixels). */
	public static final double[] VIEWPORT_CHOICES_MP = {1, 4, 16, 25, 50, 100, 250, 500};
	private static long viewportPixels = toViewportPixels(Prefs.get(VIEWPORT_KEY, VIEWPORT_PIXELS / 1e6));
	private Image viewportImage;
	private String viewportKey;
	/*
	 * Maximum sampling (see setViewportMaximum()): each screen pixel of a zoomed-out view shows
	 * the largest value of the image pixels it covers, so narrow peaks are not lost.
	 */
	private boolean viewportMaximum;
	/*
	 * While the view moves, regions with more image pixels are sampled nearest neighbour (fast),
	 * the maximum follows when it rests.
	 */
	private static final long MAXIMUM_MOVING_PIXELS = 16_000_000L;
	/*
	 * Scrolling: while the view moves over unchanged content, the viewport is sampled with a
	 * margin of VIEWPORT_MARGIN of the visible region on each side; the following frames inside
	 * the margin only draw a part of it (no new sampling, no new image). At rest and after each
	 * change of the content the visible region is sampled exactly as before (a running
	 * simulation never pays for the margin).
	 */
	private static final double VIEWPORT_MARGIN = 0.25;
	/* The part of viewportImage drawn into the window (its pixels), null: the whole image */
	private Rectangle viewportSource;
	/* The region of the image a margin image covers */
	private Rectangle marginRegion;
	/* The content of the last viewport, and whether it changed since (setImageUpdated()) */
	private String viewportContent;
	private boolean viewportContentChanged = true;
	/*
	 * The view moves if the visible region or the window size changed twice within this time
	 * (scrolling, zooming with the wheel, resizing): then the viewport is sampled once per point,
	 * and REFINE_MILLIS after the last such frame at full resolution (see getViewportImage()).
	 * A single change (one zoom step, a jump) is drawn at full resolution at once.
	 */
	private static final long MOVE_NANOS = 150_000_000L;
	private static final int REFINE_MILLIS = 150;
	private String viewportGeometry;
	private long viewportGeometryChanged;
	private final Runnable viewportRefine = () -> {
		if(!isDisposed())
			redraw();
	};
	protected Rectangle srcRect;
	protected int imageWidth, imageHeight;
	protected int xMouse; // current cursor offscreen x location
	private double xMouseD = -1, yMouseD = -1; // the same, fractional (see getCursorLocD())
	protected int yMouse; // current cursor offscreen y location
	private boolean showCursorStatus = true;
	private int sx2, sy2;
	private boolean disablePopupMenu;
	private static org.eclipse.swt.graphics.Color zoomIndicatorColor;
	private static Font smallFont, largeFont;
	private Font font;
	private Rectangle[] labelRects;
	private boolean maxBoundsReset;
	private Overlay showAllOverlay;
	private static final int LIST_OFFSET = 100000;
	private static Color showAllColor = Prefs.getColor(Prefs.SHOW_ALL_COLOR, new Color(0, 255, 255));
	private Color defaultColor = showAllColor;
	private static Color labelColor, bgColor;
	private int resetMaxBoundsCount;
	private Roi currentRoi;
	private int mousePressedX, mousePressedY;
	private long mousePressedTime;
	private boolean overOverlayLabel;
	private boolean isClicked;
	public float aspectRatioX = 1.0f;
	public float aspectRatioY = 1.0f;
	/*
	 * Chart view: while a part of a calibration or scale bar is drawn, the stretch it is drawn
	 * with (see drawOverlayRoi()), 0: the stretch of the canvas
	 */
	private float barAspectX, barAspectY;
	/* Chart view: the corner of the image each bar (by name) is anchored at, for one drawOverlay() */
	private java.util.Map<String, double[]> barAnchors;
	/* The names of the parts of a calibration bar (CalibrationBar) and a scale bar (ScaleBar) */
	private static final String CALIBRATION_BAR = "|CB|", SCALE_BAR = "|SB|";
	public boolean fitToParent = false;
	/**
	 * If the mouse moves less than this in screen pixels, successive zoom
	 * operations are on the same image pixel
	 */
	protected final static int MAX_MOUSEMOVE_ZOOM = 10;
	/**
	 * Screen coordinates where the last zoom operation was done (initialized to
	 * impossible value)
	 */
	protected int lastZoomSX = -9999999;
	protected int lastZoomSY = -9999999;
	/** Image (=offscreen) coordinates where the cursor was moved to for zooming */
	protected int zoomTargetOX = -1;
	protected int zoomTargetOY;
	protected ImageJ ij;
	protected double magnification;
	/**
	 * Whether Plot windows render an extra, higher-resolution copy of themselves (at
	 * least 2x, more on a Retina/HiDPI display) purely for display, so lines/text look
	 * smoother instead of jagged/blurry - see PlotCanvas.getDisplaySwtImage(). This does
	 * NOT affect normal image windows - their pixels must never be smoothed/scaled here,
	 * since that would misrepresent the actual pixel data during image analysis.
	 * Turn off for faster Plot rendering/updates. Enabled by default only on a
	 * Retina/HiDPI display: on a standard display the downscaled copy is blurrier
	 * than the plot itself.
	 */
	public static final String HIDPI_AWARE_KEY = "canvas.hidpiAware";
	public static boolean hiDpiAwareRendering = Prefs.get(HIDPI_AWARE_KEY, DPIUtil.getDeviceZoom() > 100);
	public int dstWidth;
	public int dstHeight;
	protected int xMouseStart;
	protected int yMouseStart;
	protected int xSrcStart;
	protected int ySrcStart;
	protected int flags;
	private boolean mouseExited = true;
	private boolean customRoi;
	private boolean drawNames;
	private AtomicBoolean paintPending;
	private boolean scaleToFit;
	/* The image could not be fitted because the parent had no size yet (e.g., a hidden view)! */
	private boolean fitPending;
	/* The image is shown at 100% (Prefs.open100Percent) when the parent has a size */
	private boolean openPending;
	private boolean painted;
	private boolean hideZoomIndicator;
	/** Navigator (see setNavigatorMode()): off, for pyramid and large images, for all images. */
	public static final int NAVIGATOR_OFF = 0, NAVIGATOR_LARGE = 1, NAVIGATOR_ALL = 2;
	private static int navigatorMode = (int)Prefs.get("canvas.navigator", NAVIGATOR_LARGE);
	private Image navigatorImage;
	private String navigatorKey;
	private boolean navigatorChanged;
	/* Where the navigator was drawn (canvas pixels), null if not shown */
	private Rectangle navigatorBounds;
	private boolean navigating;
	/* While the thumbnail is sampled: no pixels of a viewport provider (the image is the overview) */
	private boolean navigatorSampling;
	private boolean flattening;
	private Timer pressTimer;
	private Menu roiPopupMenu;
	private Rectangle imageBoundPos;
	private static int longClickDelay = 1000; // ms
	public GC gc;
	public Composite parent;
	private Image screenImage;
	private Menu embeddedPopupMenu;
	public Rectangle zoomRectangle;
	private org.eclipse.swt.graphics.Image cachedPasteSwtImage;
	private ij.process.ImageProcessor cachedPasteProcessor;
	private org.eclipse.swt.graphics.Image cachedBlendedSwtImage;
	private int cachedBlendX = Integer.MIN_VALUE,
			cachedBlendY = Integer.MIN_VALUE;
	private int cachedBlendMode = -1;
	/** Preferences key for the "hide labels on tiny ROIs" speed option. */
	public static final String SUPPRESS_SMALL_LABELS_KEY = "overlay.hideSmallLabels";
	/** Omit labels on ROIs too small on screen to be legible. Off by default. */
	public static boolean suppressSmallLabels = Prefs.get(SUPPRESS_SMALL_LABELS_KEY, false);
	/** Skip ROIs that cannot touch the visible region. Invisible to the user. */
	public static boolean cullInvisibleRois = true;
	/** Below this many overlay elements, these optimizations cost more than they save. */
	private static final int CULL_THRESHOLD = 64;
	/**
	 * Minimum on-screen size, in pixels, an ROI must have before its label is
	 * worth drawing.
	 */
	private static final int MIN_LABEL_ROI_SIZE = 12;
	/** Set true to log how many ROIs and labels each paint actually draws. */
	private static boolean debugCulling = false;

	public Menu getEmbeddedPopupMenu() {

		return embeddedPopupMenu;
	}

	public void setEmbeddedPopupMenu(Menu embeddedPopupMenu) {

		this.embeddedPopupMenu = embeddedPopupMenu;
	}

	/*
	 * public ImageCanvasSwt(final Composite parent) { this(parent, SWT.NULL); }
	 */
	public static Composite createComposite(ImagePlus imp) {

		Shell parent = new Shell(Display.getDefault());
		Composite comp = new Composite(parent, SWT.NONE);
		comp.setLayout(new GridLayout(1, true));
		comp.setSize(imp.getWidth(), imp.getHeight());
		return comp;
	}

	/* For Comapat. */
	public ImageCanvas(ImagePlus imp) {

		this(createComposite(imp), imp);
	}

	/* Keep the parent field valid if the canvas is moved to a new window (e.g., RGB to stack)! */
	@Override
	public boolean setParent(Composite newParent) {

		boolean moved = super.setParent(newParent);
		if(moved) {
			parent = newParent;
		}
		return moved;
	}

	public ImageCanvas(final Composite parent, ImagePlus imp) {

		super(parent, SWT.TRANSPARENT | SWT.DOUBLE_BUFFERED);
		this.parent = parent;
		// super(parent, SWT.NULL | SWT.NO_BACKGROUND | SWT.DOUBLE_BUFFERED);
		this.imp = imp;// implement later!
		// gc =new GC(this);
		paintPending = new AtomicBoolean(false);
		ij = IJ.getInstance();
		int width = imp.getWidth();
		int height = imp.getHeight();
		imageWidth = width;
		imageHeight = height;
		srcRect = new Rectangle(0, 0, imageWidth, imageHeight);
		setSize(imageWidth, imageHeight);
		magnification = 1.0;
		// addMouseMotionListener(this);
		// addKeyListener(ij); // ImageJ handles keyboard shortcuts
		// setFocusTraversalKeysEnabled(false);
		// setScaleToFit(true);
		/* SWT listener! */
		ij = IJ.getInstance();
		addKeyListener(ij);// by ImageJ?
		addMouseListener(this);
		addMouseWheelListener(this);
		// addDragDetectListener(this);
		addMouseMoveListener(this);
		addPaintListener(this);
		addMouseTrackListener(this);
		addDisposeListener(this);
		setCursor(crosshairCursor);
	}

	/* Are we in the plot modus (anisotropic view)? */
	public boolean isFitToParent() {

		return fitToParent;
	}

	public void setFitToParent(boolean fitToParent) {

		this.fitToParent = fitToParent;
	}

	/**
	 * Maximum sampling for zoomed-out views: each screen pixel shows the largest value of the
	 * image pixels it covers (along each axis that is zoomed out) instead of the pixel under its
	 * centre, so narrow peaks (e.g. one scan of a chromatogram in a stretched plot view, see
	 * setFitToParent()) do not disappear. The largest pixel value: with an inverting LUT the
	 * darkest; RGB images the largest value of each channel; composites each channel before the
	 * channels are mixed. Display only, the image is not changed. Off by default (nearest
	 * neighbour, as in ImageJ). When on, the canvas draws through the viewport (see
	 * getViewportImage()) for images of all sizes.
	 */
	public void setViewportMaximum(boolean maximum) {

		if(maximum == viewportMaximum)
			return;
		viewportMaximum = maximum;
		disposeViewportImage();
		redraw();
	}

	/** True if zoomed-out views show the maximum of the covered pixels (see setViewportMaximum()). */
	public boolean isViewportMaximum() {

		return viewportMaximum;
	}

	/*
	 * Extra method for the SyncWindows class (in SWT the Window is not a frame
	 * object!)
	 */
	public ImageWindow getImageWindow() {

		return imp.getWindow();
	}

	public void updateImage(ImagePlus imp) {

		this.imp = imp;
		int width = imp.getWidth();
		int height = imp.getHeight();
		imageWidth = width;
		imageHeight = height;
		srcRect = new Rectangle(0, 0, imageWidth, imageHeight);
		setSize(imageWidth, imageHeight);
		magnification = 1.0;
	}

	/**
	 * Update this ImageCanvas to have the same zoom and scale settings as the one
	 * specified.
	 */
	public void update(ImageCanvas ic) {

		if(ic == null || ic == this || ic.imp == null)
			return;
		if(ic.imp.getWidth() != imageWidth || ic.imp.getHeight() != imageHeight)
			return;
		srcRect = new Rectangle(ic.srcRect.x, ic.srcRect.y, ic.srcRect.width, ic.srcRect.height);
		setMagnification(ic.magnification);
		setSize(ic.dstWidth, ic.dstHeight);
	}

	/** Sets the region of the image (in pixels) to be displayed. */
	public void setSourceRect(Rectangle r) {

		if(r == null)
			return;
		r = new Rectangle(r.x, r.y, r.width, r.height);
		imageWidth = imp.getWidth();
		imageHeight = imp.getHeight();
		if(r.x < 0)
			r.x = 0;
		if(r.y < 0)
			r.y = 0;
		if(r.width < 1)
			r.width = 1;
		if(r.height < 1)
			r.height = 1;
		if(r.width > imageWidth)
			r.width = imageWidth;
		if(r.height > imageHeight)
			r.height = imageHeight;
		if(r.x + r.width > imageWidth)
			r.x = imageWidth - r.width;
		if(r.y + r.height > imageHeight)
			r.y = imageHeight - r.height;
		if(srcRect == null)
			srcRect = r;
		else {
			srcRect.x = r.x;
			srcRect.y = r.y;
			srcRect.width = r.width;
			srcRect.height = r.height;
		}
		if(dstWidth == 0) {
			/* Changed for SWT! */
			Point sizePoint = getSize();
			Dimension size = new Dimension(sizePoint.x, sizePoint.y);// width and height?
			dstWidth = size.width;
			dstHeight = size.height;
		}
		magnification = (double)dstWidth / srcRect.width;
		imp.setTitle(imp.getTitle());
		if(IJ.debugMode)
			IJ.log("setSourceRect: " + magnification + " " + (int)(srcRect.height * magnification + 0.5) + " " + dstHeight + " " + srcRect);
	}

	public void setSrcRect(Rectangle srcRect) {

		setSourceRect(srcRect);
	}

	public void setSrcRect(java.awt.Rectangle srcRect) {

		setSourceRect(SWTUtils.toSwtRectangle(srcRect));
	}

	public java.awt.Rectangle getSrcRect() {

		return SWTUtils.toAwtRectangleSimple(srcRect);
	}

	public org.eclipse.swt.graphics.Rectangle getSrcRectSwt() {

		return srcRect;
	}

	/** Obsolete; replaced by setSize() */
	public void setDrawingSize(int width, int height) {

		dstWidth = width;
		dstHeight = height;
		setSize(dstWidth, dstHeight);
	}

	/* Compatibility method for a thread access! */
	public Point getCanvasSize() {

		AtomicReference<Point> size = new AtomicReference<Point>();
		Display.getDefault().syncExec(() -> {
			size.set(ImageCanvas.this.getSize());
		});
		return size.get();
	}

	public void setSize(int width, int height) {

		Display.getDefault().syncExec(() -> {
			ImageCanvas.super.setSize(width, height);
			dstWidth = width;
			dstHeight = height;
		});
	}

	/**
	 * ImagePlus.updateAndDraw calls this method to force the paint() method to
	 * update the image from the ImageProcessor.
	 */
	public void setImageUpdated() {

		imageUpdated = true;
		navigatorChanged = true;
	}

	public void setPaintPending(boolean state) {

		paintPending.set(state);
	}

	public boolean getPaintPending() {

		return paintPending.get();
	}
	/*
	 * Changed for SWT Not needed for SWT Canvas! public void update(Graphics g) {
	 * paint(g); }
	 */

	@Override
	public void paintControl(PaintEvent event) {

		paint(event);
	}

	public SWTGraphics2D getGraphics() {

		SWTGraphics2D g = new SWTGraphics2D(gc);
		return g;
	}

	/*
	 * At most one full redraw is queued (asyncExec) at a time. Without it every
	 * repaint request queued its own redraw, and each one painted the whole canvas:
	 * e.g., the particle analysis adds each particle to the ROI Manager with "Show
	 * All" (updateShowAll > imp.draw > repaint), so n particles gave n paints of up
	 * to n ROIs with labels (minutes for many particles). A syncExec of another
	 * thread waited behind all of them. A request while a redraw is queued is
	 * covered by it: the redraw paints the current state. The flag is cleared
	 * before the redraw, so a later change gets a new one.
	 */
	private final AtomicBoolean fullRedrawQueued = new AtomicBoolean(false);

	private void queueFullRedraw() {

		if(!fullRedrawQueued.compareAndSet(false, true))
			return;
		Display.getDefault().asyncExec(() -> {
			fullRedrawQueued.set(false);
			if(ImageCanvas.this.isDisposed() == false)
				super.redraw();
		});
	}

	/* A region: not needed if a full redraw is queued anyway */
	private void queueRegionRedraw(int x, int y, int width, int height) {

		if(fullRedrawQueued.get())
			return;
		Display.getDefault().asyncExec(() -> {
			if(ImageCanvas.this.isDisposed() == false && !fullRedrawQueued.get())
				super.redraw(x, y, width, height, false);
		});
	}

	/* For SWT compatibility! */
	public void repaint() {

		queueFullRedraw();
	}

	/* For SWT compatibility! */
	public void repaint(int x, int y, int width, int height) {

		queueRegionRedraw(x, y, width, height);
	}

	public void redraw() {

		queueFullRedraw();
	}

	public void redraw(int x, int y, int width, int height) {

		queueRegionRedraw(x, y, width, height);
	}

	/* Changed for SWT! */
	public void requestFocus() {

		if(isDisposed())
			return;
		/*
		 * Only take the focus inside the active shell. setFocus() activates (brings to
		 * front) the shell of the canvas, e.g., the window of an embedding application
		 * while a macro runs from another shell (Script Explorer, Editor)!
		 */
		Shell active = getDisplay().getActiveShell();
		if(active == null || active == getShell())
			this.setFocus();
	}

	/* Draws the overlays and the selection (a paint method with a GC argument) */
	public void paint(GC gc) {

		SWTGraphics2D g = new SWTGraphics2D(gc);
		paint(g);
		g.dispose();
		gc.dispose();
	}

	/* Draws the overlays and the selection, for the flatten() command */
	public void paint(Graphics g) {

		Roi roi = imp.getRoi();
		Overlay overlay = imp.getOverlay();
		if(overlay != null)
			drawOverlay(overlay, g);
		if(showAllOverlay != null)
			drawOverlay(showAllOverlay, g);
		if(roi != null)
			drawRoi(roi, g);
	}

	/* Paint function without temp image (see next function below)! */
	public void paint(PaintEvent event) {

		if(IJ.isMacOSX()) {
			// DPIUtil.setDeviceZoom(100);
		}
		this.gc = event.gc;
		/* ImageJ paints starts here! */
		painted = true;
		Roi roi = imp.getRoi();
		Overlay overlay = imp.getOverlay();
		/*
		 * The paste content is read once: another thread can end or abort the paste
		 * (Roi.endPaste()/abortPaste() set roi.clipboard to null) while this paint runs.
		 */
		ImagePlus pasteClipboard = roi != null ? roi.clipboard : null;
		boolean pastePreviewMode = pasteClipboard != null;
		if(!pastePreviewMode) {
			if(cachedPasteSwtImage != null || cachedBlendedSwtImage != null) {
				// Paste just ended — dispose all caches and schedule a full repaint to
				// clear any ghost yellow-rect artifacts left outside the clipped region.
				if(cachedPasteSwtImage != null && !cachedPasteSwtImage.isDisposed())
					cachedPasteSwtImage.dispose();
				cachedPasteSwtImage = null;
				if(cachedBlendedSwtImage != null && !cachedBlendedSwtImage.isDisposed())
					cachedBlendedSwtImage.dispose();
				cachedBlendedSwtImage = null;
				cachedPasteProcessor = null;
				cachedBlendX = Integer.MIN_VALUE;
				cachedBlendY = Integer.MIN_VALUE;
				cachedBlendMode = -1;
				final ImageCanvas self = this;
				Display.getDefault().asyncExec(() -> {
					if(!self.isDisposed())
						self.redraw();
				});
			}
			if(roi != null || overlay != null || showAllOverlay != null || Prefs.paintDoubleBuffered || (IJ.isLinux() && magnification < 0.25)) {
				if(roi != null)
					roi.updatePaste();
			}
		} else if(cachedPasteSwtImage != null && cachedPasteProcessor != pasteClipboard.getProcessor()) {
			if(!cachedPasteSwtImage.isDisposed())
				cachedPasteSwtImage.dispose();
			cachedPasteSwtImage = null;
			cachedPasteProcessor = null;
		}
		try {
			boolean viewport = useViewport();
			if(imageUpdated) {
				imageUpdated = false;
				disposeViewportImage();
				viewportContentChanged = true;
				if(img != null) {
					img.dispose();
				}
				imp.updateImage();
			}
			/*
			 * Chart view: the image is stretched to the canvas, the same size as the overlays, ROIs
			 * and mouse coordinates are scaled with (aspect ratio, updated here before they are
			 * drawn: after a resize they stay on their place)
			 */
			Rectangle max = fitToParent ? getClientArea() : parent.getClientArea();
			int width = max.width;
			int height = max.height;
			if(fitToParent)
				setAspectRatio(width, height);
			/* The size of the image on the screen (fit to parent: the canvas, anisotropic) */
			int dw = fitToParent ? width : (int)(srcRect.width * magnification + 0.5);
			int dh = fitToParent ? height : (int)(srcRect.height * magnification + 0.5);
			img = viewport ? getViewportImage(dw, dh) : getDisplaySwtImage();
			/*
			 * After the image: PlotCanvas creates its high-resolution image in getDisplaySwtImage()
			 * (the previous one was disposed above when the plot changed), the scale belongs to it.
			 */
			double displayImageScale = viewport ? 1.0 : getDisplayImageScale();
			if(IJ.isMacOSX() || IJ.isLinux()) {
				if(displayImageScale > 1.0) {
					/*
					 * 'img' is a higher-resolution rendering being downscaled to the
					 * canvas's logical size (currently only PlotCanvas does this, for a
					 * crisp HiDPI plot) - that needs smoothing to look right. A normal
					 * 1:1 image must NOT be smoothed here: that would misrepresent the
					 * actual pixel data during image analysis.
					 */
					gc.setAdvanced(true);
					gc.setInterpolation(SWT.HIGH);
					gc.setAntialias(SWT.ON);
				} else {
					/* On Windows drastically reduces the speed of display! */
					gc.setInterpolation(SWT.NONE);
				}
			}
			SWTGraphics2D g = new SWTGraphics2D(gc);
			setInterpolation(g, Prefs.interpolateScaledImages);
			// setInterpolation(gc, Prefs.interpolateScaledImages);
			if(img != null) {
				/*
				 * displayImageScale > 1 means 'img' is a higher-resolution rendering of the
				 * same content covering the same srcRect (see PlotCanvas.getDisplaySwtImage()):
				 * the source rect must be scaled up to match its actual pixel dimensions, while
				 * the destination rect stays the same logical size.
				 */
				if(viewport) {
					/* The viewport image is the visible region: drawn whole to its size on the screen */
					Rectangle b = img.getBounds();
					if(viewportSource != null)
						/* While scrolling: the visible part of an image with a margin (see getMarginImage()) */
						gc.drawImage(img, viewportSource.x, viewportSource.y, viewportSource.width, viewportSource.height, 0, 0, dw, dh);
					else if(b.width == dw && b.height == dh)
						/* Windows, Linux with a monitor zoom: sampled for each device pixel, drawn 1:1 */
						gc.drawImage(img, 0, 0);
					else
						gc.drawImage(img, 0, 0, b.width, b.height, 0, 0, dw, dh);
				} else {
					int sx = (int)Math.round(srcRect.x * displayImageScale);
					int sy = (int)Math.round(srcRect.y * displayImageScale);
					int sw = (int)Math.round(srcRect.width * displayImageScale);
					int sh = (int)Math.round(srcRect.height * displayImageScale);
					if(fitToParent) {
						gc.drawImage(img, sx, sy, sw, sh, 0, 0, width, height);
					}
					/* Isotropic rendering of the image (as in ImageJ by default)! */
					else {
						gc.drawImage(img, sx, sy, sw, sh, 0, 0, (int)(srcRect.width * magnification + 0.5), (int)(srcRect.height * magnification + 0.5));
					}
				}
			}
			if(overlay != null)
				drawOverlay(overlay, g);
			if(showAllOverlay != null)
				drawOverlay(showAllOverlay, g);
			if(pastePreviewMode) {
				drawPastePreview(gc, roi, pasteClipboard);
				drawRoi(roi, g);
			} else if(roi != null)
				drawRoi(roi, g);
			navigatorBounds = null;
			if(fitToParent == false) {
				if(srcRect.width < imageWidth || srcRect.height < imageHeight) {
					drawZoomIndicator(gc);
				}
			}
			if(imp.isTooltipVisible())
				drawTooltipOverlay(gc, imp.getTooltipX(), imp.getTooltipY(), imp.getTooltipText());
			// if (IJ.debugMode) showFrameRate(g);
			g.dispose();
		} catch(OutOfMemoryError e) {
			IJ.outOfMemory("Paint");
		}
		setPaintPending(false);
		// gc.dispose();
		if(IJ.isMacOSX()) {
			// DPIUtil.setDeviceZoom(200);
		}
	}

	private void drawPastePreview(GC gc, Roi roi, ImagePlus clipboard) {

		ij.process.ImageProcessor clipIp = clipboard.getProcessor();
		// Invalidate all caches when the clipboard content itself changes.
		if(cachedPasteProcessor != clipIp) {
			if(cachedPasteSwtImage != null && !cachedPasteSwtImage.isDisposed())
				cachedPasteSwtImage.dispose();
			cachedPasteSwtImage = null;
			if(cachedBlendedSwtImage != null && !cachedBlendedSwtImage.isDisposed())
				cachedBlendedSwtImage.dispose();
			cachedBlendedSwtImage = null;
			cachedBlendX = Integer.MIN_VALUE;
			cachedBlendY = Integer.MIN_VALUE;
			cachedBlendMode = -1;
			cachedPasteProcessor = clipIp;
		}
		calculateAspectRatio();
		java.awt.Rectangle r = roi.getBounds();
		int sx = (int)(screenX(r.x) * aspectRatioX);
		int sy = (int)(screenY(r.y) * aspectRatioY);
		int dw = Math.max(1, (int)(r.width * magnification * aspectRatioX));
		int dh = Math.max(1, (int)(r.height * magnification * aspectRatioY));
		int clipW = clipIp.getWidth(), clipH = clipIp.getHeight();
		int pasteMode = Roi.pasteMode;
		if(pasteMode == Blitter.COPY) {
			// COPY: result is position-independent — cache once per clipboard change.
			if(cachedPasteSwtImage == null) {
				cachedPasteSwtImage = clipIp.createSwtImage();
			}
			if(cachedPasteSwtImage != null && !cachedPasteSwtImage.isDisposed())
				gc.drawImage(cachedPasteSwtImage, 0, 0, clipW, clipH, sx, sy, dw, dh);
		} else {
			// Non-COPY: blended result depends on the background at the current position.
			// Recompute whenever position or mode changes; cache for held positions.
			if(cachedBlendedSwtImage == null || cachedBlendX != r.x || cachedBlendY != r.y || cachedBlendMode != pasteMode) {
				if(cachedBlendedSwtImage != null && !cachedBlendedSwtImage.isDisposed())
					cachedBlendedSwtImage.dispose();
				cachedBlendedSwtImage = computeBlendedPreview(clipIp, r, pasteMode);
				cachedBlendX = r.x;
				cachedBlendY = r.y;
				cachedBlendMode = pasteMode;
			}
			org.eclipse.swt.graphics.Image toDraw = cachedBlendedSwtImage != null ? cachedBlendedSwtImage : cachedPasteSwtImage;
			if(toDraw != null && !toDraw.isDisposed())
				gc.drawImage(toDraw, 0, 0, clipW, clipH, sx, sy, dw, dh);
		}
	}

	private org.eclipse.swt.graphics.Image computeBlendedPreview(ij.process.ImageProcessor clipIp, java.awt.Rectangle r, int pasteMode) {

		ij.process.ImageProcessor bgIp = imp.getProcessor();
		int imgW = imp.getWidth(), imgH = imp.getHeight();
		int clipW = clipIp.getWidth(), clipH = clipIp.getHeight();
		// Create a clipboard-sized processor filled from the background, handling
		// out-of-bounds paste positions by leaving those pixels as zero.
		ij.process.ImageProcessor region = bgIp.createProcessor(clipW, clipH);
		int x1 = Math.max(0, r.x), y1 = Math.max(0, r.y);
		int x2 = Math.min(imgW, r.x + clipW), y2 = Math.min(imgH, r.y + clipH);
		if(x2 > x1 && y2 > y1) {
			bgIp.setRoi(x1, y1, x2 - x1, y2 - y1);
			ij.process.ImageProcessor chunk = bgIp.crop();
			bgIp.resetRoi();
			region.insert(chunk, x1 - r.x, y1 - r.y);
		}
		region.copyBits(clipIp, 0, 0, pasteMode);
		return region.createSwtImage();
	}

	/* Paint function with intermediate image */
	public void paint2(PaintEvent event) {

		if(IJ.isMacOSX()) {
			DPIUtil.setDeviceZoom(100);
		}
		this.gc = event.gc;
		/* ImageJ paints starts here! */
		painted = true;
		Roi roi = imp.getRoi();
		Overlay overlay = imp.getOverlay();
		if(roi != null || overlay != null || showAllOverlay != null || Prefs.paintDoubleBuffered || (IJ.isLinux() && magnification < 0.25)) {
			if(roi != null)
				roi.updatePaste();
		}
		// gc.setAntialias(SWT.DEFAULT);
		// gc.setAdvanced(true);
		// gc.setAntialias(SWT.OFF);
		// gc.setInterpolation(SWT.OFF);
		// SWTGraphics2D g = new SWTGraphics2D(gc);
		/* Is clipping of visible area here necessary? */
		// gc.setClipping(srcRect);
		/*
		 * Alternative: all paint operations on one image (screenImage) as noted here:
		 * https://www.eclipse.org/articles/Article-Image-Viewer/Image_viewer.html
		 * However the polygon drawing is the most expensive operation.
		 */
		try {
			if(imageUpdated) {
				imageUpdated = false;
				if(img != null) {
					img.dispose();
				}
				imp.updateImage();
			}
			img = imp.getSwtImage();
			/*
			 * Chart view: the image is stretched to the canvas, the same size as the overlays, ROIs
			 * and mouse coordinates are scaled with (aspect ratio, updated here before they are
			 * drawn: after a resize they stay on their place)
			 */
			Rectangle max = fitToParent ? getClientArea() : parent.getClientArea();
			int width = max.width;
			int height = max.height;
			if(fitToParent)
				setAspectRatio(width, height);
			screenImage = new Image(Display.getDefault(), width, height);
			GC newGC = new GC(screenImage);
			// Transform transformOld = new Transform(newGC.getDevice());
			// newGC.getTransform(transformOld);
			// Transform transform = new Transform(newGC.getDevice());
			// transform.scale(2.0f, 1.0f);
			// newGC.setTransform(transform);
			if(IJ.isMacOSX() || IJ.isLinux()) {
				/* On Windows drastically reduces the speed of display! */
				newGC.setInterpolation(SWT.NONE);
			}
			SWTGraphics2D g = new SWTGraphics2D(newGC);
			setInterpolation(g, Prefs.interpolateScaledImages);
			// setInterpolation(gc, Prefs.interpolateScaledImages);
			// newGC.setClipping(this.getClientArea());
			if(img != null) {
				/*
				 * The source and destination coordinates are different from AWT (first comes
				 * the destination! Also the SWT API difference srcRect.width and srcRect.height
				 * where we give the width and height and not the calculated coordinate (e.g.,
				 * srcRect.y + srcRect.height)!)
				 */
				/*
				 * Anisotropic rendering of the image (like a plot - image is stretched to the
				 * current canvas size)!
				 */
				if(fitToParent) {
					gc.drawImage(img, srcRect.x, srcRect.y, srcRect.width, srcRect.height, 0, 0, width, height);
				}
				/* Isotropic rendering of the image (as in ImageJ by default)! */
				else {
					newGC.drawImage(img, srcRect.x, srcRect.y, srcRect.width, srcRect.height, 0, 0, (int)(srcRect.width * magnification + 0.5), (int)(srcRect.height * magnification + 0.5));
				}
			}
			if(overlay != null)
				drawOverlay(overlay, g);
			if(showAllOverlay != null)
				drawOverlay(showAllOverlay, g);
			if(roi != null)
				drawRoi(roi, g);
			navigatorBounds = null;
			if(fitToParent == false) {
				if(srcRect.width < imageWidth || srcRect.height < imageHeight) {
					drawZoomIndicator(newGC);
				}
			}
			// if (IJ.debugMode) showFrameRate(g);
			g.dispose();
			/* ImageJ methods stop here! */
			newGC.dispose();
			// transform.dispose();
			// transformOld.dispose();
			gc.drawImage(screenImage, 0, 0);
			screenImage.dispose();
		} catch(OutOfMemoryError e) {
			IJ.outOfMemory("Paint");
		}
		setPaintPending(false);
		// gc.dispose();
		if(IJ.isMacOSX()) {
			DPIUtil.setDeviceZoom(200);
		}
	}

	/**
	 * Returns the SWT Image to draw for this canvas. Default: the normal, single-resolution
	 * image of the displayed ImagePlus. Subclasses (e.g. PlotCanvas) may override to supply a
	 * higher-resolution rendering of the same content for a crisper HiDPI display - see
	 * getDisplayImageScale().
	 */
	protected Image getDisplaySwtImage() {

		return imp.getSwtImage();
	}

	/**
	 * Returns the pixel-density ratio of the image returned by getDisplaySwtImage() relative to
	 * the ImagePlus's normal processor (1.0 by default, i.e. same resolution).
	 */
	protected double getDisplayImageScale() {

		return 1.0;
	}

	/** True for a large image (see getViewportMegapixels()): the window draws only the visible region. */
	public static boolean isLargeImage(int width, int height) {

		return (long)width * height > viewportPixels || width > 32767 || height > 32767;
	}

	/** The threshold in megapixels above which images are drawn from the visible region (default 100). */
	public static double getViewportMegapixels() {

		return viewportPixels / 1e6;
	}

	/**
	 * Sets the threshold (megapixels, 1 - 536, saved in the preferences) and updates the open
	 * images. Images with more than 32767 pixels on a side always use the visible region.
	 */
	public static void setViewportMegapixels(double mp) {

		long pixels = toViewportPixels(mp);
		Prefs.set(VIEWPORT_KEY, pixels / 1e6);
		if(pixels == viewportPixels)
			return;
		viewportPixels = pixels;
		int[] ids = WindowManager.getIDList();
		if(ids != null) {
			for(int id : ids) {
				ImagePlus imp = WindowManager.getImage(id);
				if(imp != null)
					imp.updateAndDraw();
			}
		}
	}

	/** For macros: call("ij.gui.ImageCanvas.setViewportMegapixels", "4"); returns the threshold. */
	public static String setViewportMegapixels(String mp) {

		setViewportMegapixels(Tools.parseDouble(mp, getViewportMegapixels()));
		return "" + getViewportMegapixels();
	}

	private static long toViewportPixels(double mp) {

		if(Double.isNaN(mp))
			mp = VIEWPORT_PIXELS / 1e6;
		mp = Math.max(VIEWPORT_MIN_MP, Math.min(VIEWPORT_MAX_MP, mp));
		return Math.round(mp * 1e6);
	}

	/*
	 * The viewport is used for large images (composite images: their channels are mixed in the
	 * visible region, see CompositeImage.getViewportComposite()); not for canvases with their
	 * own display image (PlotCanvas).
	 */
	protected boolean useViewport() {

		return (isLargeImage(imageWidth, imageHeight) || viewportMaximum || imp.getViewportProvider() != null) && getDisplayImageScale() == 1.0;
	}

	/**
	 * The display image of the visible region (srcRect) for dw x dh pixels on the screen
	 * (public for tests). Zoomed out: one image pixel for each screen pixel (nearest
	 * neighbour, the pixel under its centre); zoomed in: the pixels of the region (scaled by drawImage as before).
	 * On a Retina screen one image pixel for each device pixel (2 x 2 per point, see
	 * getViewportScale()), as the system shows the whole image there. The
	 * image is only read: its pixels are copied into a new small processor of the same type
	 * with the LUT and the display range of the image, which creates the SWT image as before
	 * (createSwtImage). The processor of the image (pixels, ROI, snapshot, LUT) is not changed.
	 * Kept until the region, the size or the image changes.
	 */
	public Image getViewportImage(int dw, int dh) {

		ImageProcessor ip = imp.getProcessor();
		boolean moving = isViewportMoving(dw, dh);
		viewportSource = null;
		int zoom = getViewportDeviceZoom();
		if(zoom != 100)
			return getDeviceViewportImage(ip, dw, dh, zoom, moving);
		int scale = getViewportScale();
		/*
		 * While the view moves (scrolling, zooming, resizing): one sample per point instead of per
		 * device pixel (a quarter of the pixels on a Retina screen), the full resolution follows
		 * when it rests (see isViewportMoving())
		 */
		if(moving && scale > 1 && (srcRect.width > dw || srcRect.height > dh)) {
			scale = 1;
			refineViewportLater();
		}
		/* Zoomed in: up to the detail of a viewport provider (e.g. a pyramid), else the pixels of the region */
		double detail = getViewportDetail();
		int vw = Math.max(1, (int)Math.min(Math.ceil(srcRect.width * detail), dw * scale));
		int vh = Math.max(1, (int)Math.min(Math.ceil(srcRect.height * detail), dh * scale));
		boolean maximum = useViewportMaximum(moving);
		String content = (maximum ? "max " : "") + getViewportContentKey(ip);
		boolean contentUnchanged = !viewportContentChanged && content.equals(viewportContent);
		viewportContent = content;
		viewportContentChanged = false;
		if(moving && contentUnchanged) {
			Image margin = getMarginImage(ip, vw, vh, maximum, content);
			if(margin != null) {
				refineViewportLater();
				return margin;
			}
		}
		String key = srcRect + " " + vw + "x" + vh + " " + content;
		if(viewportImage != null && !viewportImage.isDisposed() && key.equals(viewportKey))
			return viewportImage;
		disposeViewportImage();
		ImageProcessor vp = sampleViewport(ip, srcRect, vw, vh, maximum);
		viewportImage = vp.createSwtImage();
		viewportKey = key;
		return viewportImage;
	}

	/**
	 * Device pixels per point for the viewport image: 2 on a Retina screen (macOS), else 1.
	 * The viewport image is then sampled for each device pixel and drawn into the window at
	 * half its size, which macOS maps 1:1 to the device pixels (no interpolation), as it
	 * draws the whole image of smaller images. Windows and Linux: see getViewportDeviceZoom().
	 */
	protected int getViewportScale() {

		if(!IJ.isMacOSX() || isDisposed())
			return 1;
		int zoom = getMonitor() != null ? getMonitor().getZoom() : DPIUtil.getDeviceZoom();
		return zoom >= 200 ? 2 : 1;
	}

	/**
	 * Windows and Linux with a monitor zoom other than 100 % (e.g. 150 %, 200 %, GDK_SCALE=2):
	 * the zoom of the viewport image in device pixels, else 100 (macOS: see getViewportScale()).
	 * SWT would scale an image made from ImageData to the monitor zoom itself, from the samples
	 * per point (half the detail at 200 % when zoomed out; on Windows also smoothly, blurred at
	 * 100 % image zoom). With an interpolated zoomed-in image (Edit>Options>Appearance) the
	 * previous drawing is kept.
	 */
	protected int getViewportDeviceZoom() {

		if(IJ.isMacOSX() || isDisposed() || (Prefs.interpolateScaledImages && magnification > 1.0))
			return 100;
		int zoom = getMonitor() != null ? getMonitor().getZoom() : DPIUtil.getDeviceZoom();
		return zoom > 0 ? zoom : 100;
	}

	/*
	 * The viewport image for a monitor zoom other than 100 % (Windows, Linux): the visible region
	 * sampled for each device pixel of the dw x dh points on the screen (also when zoomed in:
	 * nearest neighbour at the device pixel centres, as Java2D in AWT ImageJ), given to SWT as
	 * the image data of this zoom. The image has dw x dh points and is drawn 1:1 (no scaling
	 * by SWT or the system). Other zooms (e.g. the window on another monitor) are derived from
	 * the device data (nearest neighbour) until the next repaint samples them again. While the
	 * view moves: sampled for each point (100 %), SWT enlarges it to the monitor zoom.
	 */
	private Image getDeviceViewportImage(ImageProcessor ip, int dw, int dh, int zoom, boolean moving) {

		int pw = Math.max(1, dw), ph = Math.max(1, dh);
		int sampleZoom = zoom;
		if(moving && zoom > 100 && (srcRect.width > pw || srcRect.height > ph)) {
			sampleZoom = 100;
			refineViewportLater();
		}
		int vw = Math.max(1, (int)Math.round(pw * sampleZoom / 100.0));
		int vh = Math.max(1, (int)Math.round(ph * sampleZoom / 100.0));
		boolean maximum = useViewportMaximum(moving);
		String key = srcRect + " " + pw + "x" + ph + " zoom " + sampleZoom + (maximum ? " max " : " ") + getViewportContentKey(ip);
		if(viewportImage != null && !viewportImage.isDisposed() && key.equals(viewportKey))
			return viewportImage;
		disposeViewportImage();
		ImageProcessor vp = sampleViewport(ip, srcRect, vw, vh, maximum);
		/* The display data directly (no SWT image of the sampled region in between) */
		ImageData device = vp.createSwtImageData();
		/* SWT needs the data at 100 % when the image is created */
		ImageData points = sampleZoom == 100 ? device : device.scaledTo(pw, ph);
		int sampled = sampleZoom;
		viewportImage = new Image(getDisplay(), (ImageDataProvider)z -> {
			if(z == sampled)
				return device;
			if(z == 100)
				return points;
			return device.scaledTo(Math.max(1, (int)Math.round(pw * z / 100.0)), Math.max(1, (int)Math.round(ph * z / 100.0)));
		});
		viewportKey = key;
		return viewportImage;
	}

	/*
	 * The visible region (srcRect) sampled to vw x vh pixels: the channels of a composite mixed
	 * (composite mode), else the processor (also the current channel in the color and grayscale
	 * modes of a composite: it has the LUT and the display range of its channel).
	 */
	private ImageProcessor sampleViewport(ImageProcessor ip, Rectangle r, int vw, int vh, boolean maximum) {

		if(imp instanceof CompositeImage) {
			ImageProcessor vp = ((CompositeImage)imp).getViewportComposite(r.x, r.y, r.width, r.height, vw, vh, maximum);
			if(vp != null)
				return vp;
		}
		/* A viewport provider (e.g. a pyramid): the current channel */
		ImageProcessor pp = getProviderViewport(imp, ip, imp.getChannel() - 1, r.x, r.y, r.width, r.height, vw, vh);
		if(pp != null)
			return pp;
		return getViewportProcessor(ip, r.x, r.y, r.width, r.height, vw, vh, maximum);
	}

	/*
	 * While scrolling over unchanged content: an image of the visible region with a margin
	 * (VIEWPORT_MARGIN on each side, within the image), sampled with the steps of the view
	 * (vw x vh samples for srcRect). As long as the visible region stays inside it and its size
	 * does not change, only viewportSource moves. Its grid is that of the margin region: the
	 * view can be up to half a sample off its exact position, the exact image follows at rest
	 * (refineViewportLater()). Returns null if the margin would not cover more than the view
	 * (the whole image is visible).
	 */
	private Image getMarginImage(ImageProcessor ip, int vw, int vh, boolean maximum, String content) {

		String key = "margin " + srcRect.width + "x" + srcRect.height + " " + vw + "x" + vh + " " + content;
		Rectangle m = marginRegion;
		boolean inside = m != null && srcRect.x >= m.x && srcRect.y >= m.y && srcRect.x + srcRect.width <= m.x + m.width && srcRect.y + srcRect.height <= m.y + m.height;
		if(!(inside && key.equals(viewportKey) && viewportImage != null && !viewportImage.isDisposed())) {
			int mx = (int)Math.ceil(srcRect.width * VIEWPORT_MARGIN), my = (int)Math.ceil(srcRect.height * VIEWPORT_MARGIN);
			int x0 = Math.max(0, srcRect.x - mx), y0 = Math.max(0, srcRect.y - my);
			int x1 = Math.min(imageWidth, srcRect.x + srcRect.width + mx), y1 = Math.min(imageHeight, srcRect.y + srcRect.height + my);
			/* The samples of the margin region with the steps of the view */
			int mw = Math.max(vw, (int)Math.round((x1 - x0) * (double)vw / srcRect.width));
			int mh = Math.max(vh, (int)Math.round((y1 - y0) * (double)vh / srcRect.height));
			if(mw == vw && mh == vh)
				return null;
			m = new Rectangle(x0, y0, x1 - x0, y1 - y0);
			disposeViewportImage();
			ImageProcessor vp = sampleViewport(ip, m, mw, mh, maximum);
			viewportImage = vp.createSwtImage();
			viewportKey = key;
			marginRegion = m;
		}
		Rectangle b = viewportImage.getBounds();
		int sx = (int)Math.round((srcRect.x - m.x) * (double)b.width / m.width);
		int sy = (int)Math.round((srcRect.y - m.y) * (double)b.height / m.height);
		sx = Math.max(0, Math.min(b.width - vw, sx));
		sy = Math.max(0, Math.min(b.height - vh, sy));
		viewportSource = new Rectangle(sx, sy, vw, vh);
		return viewportImage;
	}

	/*
	 * Maximum sampling if it is on: while the view moves only for regions up to
	 * MAXIMUM_MOVING_PIXELS (it reads all pixels of the region), larger ones follow at rest.
	 */
	private boolean useViewportMaximum(boolean moving) {

		if(!viewportMaximum)
			return false;
		if(moving && (long)srcRect.width * srcRect.height > MAXIMUM_MOVING_PIXELS) {
			refineViewportLater();
			return false;
		}
		return true;
	}

	/* The content of the viewport image: the pixels, for a composite also its display state, the version of a provider */
	private String getViewportContentKey(ImageProcessor ip) {

		String key = Integer.toString(System.identityHashCode(ip.getPixels()));
		if(imp instanceof CompositeImage)
			key += " v" + ((CompositeImage)imp).getDisplayVersion();
		ViewportProvider provider = imp.getViewportProvider();
		if(provider != null)
			key += " p" + System.identityHashCode(provider) + "." + provider.getVersion() + " " + imp.getCurrentSlice() + " " + ip.getMin() + "-" + ip.getMax();
		return key;
	}

	/* Samples per image pixel of a viewport provider (at least 1), else 1 */
	private double getViewportDetail() {

		ViewportProvider provider = imp.getViewportProvider();
		return provider != null ? Math.max(1.0, provider.getMaxDetail()) : 1.0;
	}

	/**
	 * The pixels of a viewport provider (see ImagePlus.setViewportProvider()) for the region
	 * (x, y, w, h) sampled to vw x vh, with the LUT, display range and threshold of ip; null
	 * if there is no provider or it has no pixels (then the image is sampled).
	 */
	public static ImageProcessor getProviderViewport(ImagePlus imp, ImageProcessor ip, int c, int x, int y, int w, int h, int vw, int vh) {

		ViewportProvider provider = imp.getViewportProvider();
		if(provider == null || imp.getCanvas() != null && imp.getCanvas().navigatorSampling)
			return null;
		int[] pos = imp.convertIndexToPosition(imp.getCurrentSlice());
		ImageProcessor vp = provider.getViewportPixels(c, pos[1] - 1, pos[2] - 1, x, y, w, h, vw, vh);
		if(vp == null || vp.getWidth() != vw || vp.getHeight() != vh)
			return null;
		copyDisplay(ip, vp);
		return vp;
	}

	/**
	 * The region (x, y, w, h) of the image sampled to vw x vh pixels (nearest neighbour: the
	 * pixel under the centre of each screen pixel, in 32.32 fixed point as Java2D in AWT ImageJ)
	 * in a new processor of the same type, with the LUT, the display range and the threshold
	 * of the image. Only reads ip.
	 */
	public static ImageProcessor getViewportProcessor(ImageProcessor ip, int x0, int y0, int w, int h, int vw, int vh) {

		return getViewportProcessor(ip, x0, y0, w, h, vw, vh, false);
	}

	/**
	 * As getViewportProcessor(ip, x0, y0, w, h, vw, vh); with maximum each pixel along an axis
	 * that is zoomed out (w &gt; vw, h &gt; vh) is the largest value of the image pixels it covers
	 * (see setViewportMaximum()), along the other axis the pixel under its centre.
	 */
	public static ImageProcessor getViewportProcessor(ImageProcessor ip, int x0, int y0, int w, int h, int vw, int vh, boolean maximum) {

		// IntProcessor: createProcessor() of ColorProcessor would give an RGB image
		ImageProcessor vp = ip instanceof IntProcessor ? new IntProcessor(vw, vh) : ip.createProcessor(vw, vh);
		Object src = ip.getPixels();
		Object dst = vp.getPixels();
		long width = ip.getWidth();
		/*
		 * The step and the first sample (half a step) in 32.32 fixed point. Where the centre of a
		 * screen pixel lies exactly on the border of two image pixels (e.g. 1600 -> 1200 at 37.5 %),
		 * the rounded step takes the left/upper one, as Java2D in AWT ImageJ does (tested: at most
		 * 2 columns differ). The exact rule floor((i + 0.5) * w / vw) would take the other one.
		 */
		long incX = ((long)w << 32) / vw;
		long incY = ((long)h << 32) / vh;
		int[] xs = new int[vw];
		for(int x = 0; x < vw; x++)
			xs[x] = x0 + (int)((incX / 2 + x * incX) >> 32);
		java.util.function.IntConsumer sampleRow;
		if(maximum && (w > vw || h > vh))
			sampleRow = maximumRows(ip, src, dst, x0, y0, w, h, vw, vh, xs, incY);
		else
			sampleRow = y -> {
				int row = (int)((y0 + ((incY / 2 + y * incY) >> 32)) * width);
				int k = y * vw;
				if(src instanceof byte[] s)
					for(int x = 0; x < vw; x++)
						((byte[])dst)[k + x] = s[row + xs[x]];
				else if(src instanceof short[] s)
					for(int x = 0; x < vw; x++)
						((short[])dst)[k + x] = s[row + xs[x]];
				else if(src instanceof float[] s)
					for(int x = 0; x < vw; x++)
						((float[])dst)[k + x] = s[row + xs[x]];
				else if(src instanceof int[] s)
					for(int x = 0; x < vw; x++)
						((int[])dst)[k + x] = s[row + xs[x]];
				else if(src instanceof double[] s)
					for(int x = 0; x < vw; x++)
						((double[])dst)[k + x] = s[row + xs[x]];
			};
		/* The rows are independent: in parallel for a large viewport or region (the same result) */
		if((long)vw * vh >= ImageProcessor.PARALLEL_PIXELS || (maximum && (long)w * h >= ImageProcessor.PARALLEL_PIXELS))
			java.util.stream.IntStream.range(0, vh).parallel().forEach(sampleRow);
		else
			for(int y = 0; y < vh; y++)
				sampleRow.accept(y);
		copyDisplay(ip, vp);
		return vp;
	}

	/*
	 * The display. 8-bit: the current LUT of the image, which contains its display range and
	 * the red of a threshold (getColorModel() would be the base LUT). 16 and 32-bit: the LUT,
	 * the display range (scales them to 8-bit) and the threshold (its red is applied when the
	 * 8-bit image is created).
	 */
	private static void copyDisplay(ImageProcessor ip, ImageProcessor vp) {

		if(ip instanceof ByteProcessor)
			vp.setColorModel(ip.getCurrentColorModel());
		else if(ip instanceof IntProcessor) { // LUT and display range (no threshold for ColorProcessor types)
			vp.setColorModel(ip.getColorModel());
			vp.setMinAndMax(ip.getMin(), ip.getMax());
		} else if(!(ip instanceof ColorProcessor)) {
			vp.setColorModel(ip.getColorModel());
			vp.setMinAndMax(ip.getMin(), ip.getMax());
			if(ip.getMinThreshold() != ImageProcessor.NO_THRESHOLD)
				vp.setThreshold(ip.getMinThreshold(), ip.getMaxThreshold(), ip.getLutUpdateMode());
		}
	}

	/*
	 * Maximum sampling (see getViewportProcessor()): the rows of the viewport, each pixel the
	 * largest value of the image pixels [xa, xb) x [ya, yb) it covers. Along an axis that is not
	 * zoomed out one pixel (the nearest, xs and the rows of the nearest sampling). Unsigned for
	 * 8 and 16-bit, each channel for RGB, NaN only if all covered pixels are NaN.
	 */
	private static java.util.function.IntConsumer maximumRows(ImageProcessor ip, Object src, Object dst, int x0, int y0, int w, int h, int vw, int vh, int[] xs, long incY) {

		long width = ip.getWidth();
		int[] xa = new int[vw], xb = new int[vw];
		for(int x = 0; x < vw; x++) {
			if(w > vw) {
				xa[x] = x0 + (int)((long)x * w / vw);
				xb[x] = x0 + (int)((long)(x + 1) * w / vw);
			} else {
				xa[x] = xs[x];
				xb[x] = xs[x] + 1;
			}
		}
		int[] ya = new int[vh], yb = new int[vh];
		for(int y = 0; y < vh; y++) {
			if(h > vh) {
				ya[y] = y0 + (int)((long)y * h / vh);
				yb[y] = y0 + (int)((long)(y + 1) * h / vh);
			} else {
				ya[y] = y0 + (int)((incY / 2 + y * incY) >> 32);
				yb[y] = ya[y] + 1;
			}
		}
		boolean rgb = ip instanceof ColorProcessor && !(ip instanceof IntProcessor);
		return y -> {
			int k = y * vw;
			if(src instanceof byte[] s) {
				byte[] d = (byte[])dst;
				for(int x = 0; x < vw; x++) {
					int m = 0;
					for(long r = ya[y]; r < yb[y]; r++) {
						int row = (int)(r * width);
						for(int c = xa[x]; c < xb[x]; c++)
							m = Math.max(m, s[row + c] & 0xff);
					}
					d[k + x] = (byte)m;
				}
			} else if(src instanceof short[] s) {
				short[] d = (short[])dst;
				for(int x = 0; x < vw; x++) {
					int m = 0;
					for(long r = ya[y]; r < yb[y]; r++) {
						int row = (int)(r * width);
						for(int c = xa[x]; c < xb[x]; c++)
							m = Math.max(m, s[row + c] & 0xffff);
					}
					d[k + x] = (short)m;
				}
			} else if(src instanceof float[] s) {
				float[] d = (float[])dst;
				for(int x = 0; x < vw; x++) {
					float m = Float.NaN;
					for(long r = ya[y]; r < yb[y]; r++) {
						int row = (int)(r * width);
						for(int c = xa[x]; c < xb[x]; c++) {
							float v = s[row + c];
							if(v > m || m != m)
								m = v;
						}
					}
					d[k + x] = m;
				}
			} else if(src instanceof double[] s) {
				double[] d = (double[])dst;
				for(int x = 0; x < vw; x++) {
					double m = Double.NaN;
					for(long r = ya[y]; r < yb[y]; r++) {
						int row = (int)(r * width);
						for(int c = xa[x]; c < xb[x]; c++) {
							double v = s[row + c];
							if(v > m || m != m)
								m = v;
						}
					}
					d[k + x] = m;
				}
			} else if(src instanceof int[] s) {
				int[] d = (int[])dst;
				for(int x = 0; x < vw; x++) {
					int m;
					if(rgb) { // each channel (alpha, red, green, blue)
						int a = 0, rd = 0, g = 0, b = 0;
						for(long r = ya[y]; r < yb[y]; r++) {
							int row = (int)(r * width);
							for(int c = xa[x]; c < xb[x]; c++) {
								int v = s[row + c];
								a = Math.max(a, v >>> 24);
								rd = Math.max(rd, (v >> 16) & 0xff);
								g = Math.max(g, (v >> 8) & 0xff);
								b = Math.max(b, v & 0xff);
							}
						}
						m = (a << 24) | (rd << 16) | (g << 8) | b;
					} else {
						m = Integer.MIN_VALUE;
						for(long r = ya[y]; r < yb[y]; r++) {
							int row = (int)(r * width);
							for(int c = xa[x]; c < xb[x]; c++)
								m = Math.max(m, s[row + c]);
						}
					}
					d[k + x] = m;
				}
			}
		};
	}

	/*
	 * True if the visible region or the size on the screen changed since the last viewport and
	 * the change before was less than MOVE_NANOS ago (a continuous movement).
	 */
	private boolean isViewportMoving(int dw, int dh) {

		String geometry = srcRect.x + "," + srcRect.y + "," + srcRect.width + "," + srcRect.height + " " + dw + "x" + dh;
		boolean moving = false;
		if(viewportGeometry != null && !geometry.equals(viewportGeometry)) {
			long now = System.nanoTime();
			moving = now - viewportGeometryChanged < MOVE_NANOS;
			viewportGeometryChanged = now;
		}
		viewportGeometry = geometry;
		return moving;
	}

	/* A repaint at full resolution REFINE_MILLIS after the last frame of a movement (rescheduled by each frame) */
	private void refineViewportLater() {

		if(!isDisposed())
			getDisplay().timerExec(REFINE_MILLIS, viewportRefine);
	}

	private void disposeViewportImage() {

		if(viewportImage != null && !viewportImage.isDisposed())
			viewportImage.dispose();
		viewportImage = null;
		viewportKey = null;
		viewportSource = null;
		marginRegion = null;
	}

	private void setInterpolation(Graphics g, boolean interpolate) {

		if(magnification == 1)
			return;
		else if(magnification < 1.0 || interpolate) {
			Object value = RenderingHints.VALUE_RENDER_QUALITY;
			((Graphics2D)g).setRenderingHint(RenderingHints.KEY_RENDERING, value);
		} else if(magnification > 1.0) {
			Object value = RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR;
			((Graphics2D)g).setRenderingHint(RenderingHints.KEY_INTERPOLATION, value);
		}
	}

	public void setInterpolation(GC gc, boolean interpolate) {

		if(magnification == 1.0) {
			return;
		}
		gc.setAdvanced(true);
		if(magnification < 1.0 || interpolate) {
			gc.setInterpolation(SWT.HIGH);
			gc.setAntialias(SWT.ON);
			gc.setTextAntialias(SWT.ON);
			return;
		}
		if(magnification > 1.0) {
			gc.setInterpolation(SWT.NONE);
			gc.setAntialias(SWT.OFF);
			gc.setTextAntialias(SWT.OFF);
		}
	}

	private void drawRoi(Roi roi, Graphics g) {

		if(roi == currentRoi) {
			Color lineColor = roi.getStrokeColor();
			Color fillColor = roi.getFillColor();
			float lineWidth = roi.getStrokeWidth();
			roi.setStrokeColor(null);
			roi.setFillColor(null);
			boolean strokeSet = roi.getStroke() != null;
			if(strokeSet)
				roi.setStrokeWidth(1);
			roi.draw(g);
			roi.setStrokeColor(lineColor);
			if(strokeSet)
				roi.setStrokeWidth(lineWidth);
			roi.setFillColor(fillColor);
			currentRoi = null;
		} else
			roi.draw(g);
	}

	public int getSliceNumber(String label) {

		if(label == null)
			return 0;
		int slice = 0;
		if(label.length() >= 14 && label.charAt(4) == '-' && label.charAt(9) == '-')
			slice = (int)Tools.parseDouble(label.substring(0, 4), 0);
		else if(label.length() >= 17 && label.charAt(5) == '-' && label.charAt(11) == '-')
			slice = (int)Tools.parseDouble(label.substring(0, 5), 0);
		else if(label.length() >= 20 && label.charAt(6) == '-' && label.charAt(13) == '-')
			slice = (int)Tools.parseDouble(label.substring(0, 6), 0);
		return slice;
	}
	/*
	 * ImageCanvas overlay drawing: visibility culling + label suppression,
	 * both switchable at runtime.
	 * Two independent flags, both public and static so they can be flipped from a
	 * script without recompiling:
	 * ImageCanvas.cullInvisibleRois - skip ROIs outside the visible region.
	 * Purely an optimization; the rendered
	 * result is identical either way.
	 * ImageCanvas.suppressSmallLabels - omit labels on ROIs too small on screen
	 * to read. This one does change what the
	 * user sees, which is why it is separate.
	 * From the script editor (Beanshell):
	 * ij.gui.ImageCanvas.suppressSmallLabels = false;
	 * IJ.getImage().getCanvas().redraw();
	 * Both are additionally gated on the overlay being large (CULL_THRESHOLD) and
	 * on not flattening, for the reasons noted at the call site.
	 */

	private void drawOverlay(Overlay overlay, Graphics g) {

		if(imp != null && imp.getHideOverlay() && overlay != showAllOverlay)
			return;
		flattening = imp != null && ImagePlus.flattenTitle.equals(imp.getTitle());
		if(imp != null && showAllOverlay != null && overlay != showAllOverlay)
			overlay.drawLabels(false);
		Color labelColor = overlay.getLabelColor();
		if(labelColor == null)
			labelColor = Color.white;
		initGraphics(overlay, g, labelColor, Roi.getColor());
		int n = overlay.size();
		int currentImage = imp != null ? imp.getCurrentSlice() : -1;
		int stackSize = imp.getStackSize();
		if(stackSize == 1)
			currentImage = -1;
		int channel = 0, slice = 0, frame = 0;
		boolean hyperstack = imp.isHyperStack();
		if(imp.getNChannels() > 1)
			hyperstack = true;
		if(hyperstack) {
			channel = imp.getChannel();
			slice = imp.getSlice();
			frame = imp.getFrame();
		}
		drawNames = overlay.getDrawNames() && overlay.getDrawLabels();
		boolean drawLabels = drawNames || overlay.getDrawLabels();
		if(drawLabels)
			labelRects = new Rectangle[n];
		else
			labelRects = null;
		font = overlay.getLabelFont();
		if(overlay.scalableLabels() && font != null) {
			double mag = getMagnification();
			if(mag != 1.0)
				font = font.deriveFont((float)(font.getSize() * mag));
		}
		Roi activeRoi = imp.getRoi();
		boolean roiManagerShowAllMode = overlay == showAllOverlay && !Prefs.showAllSliceOnly;
		/*
		 * Both optimizations are skipped while flattening: the canvas srcRect and
		 * magnification do not describe the output raster there, so culling would
		 * silently drop ROIs and the size test would drop labels from the
		 * flattened image. A null "visible" and a negative "minLabelSize" mean
		 * "draw everything", so every disabled or excluded path behaves exactly
		 * as the original method did.
		 */
		Rectangle visible = null;
		double minLabelSize = -1;
		boolean optimize = !flattening && n >= CULL_THRESHOLD;
		if(optimize) {
			double mag = getMagnification();
			if(cullInvisibleRois && srcRect != null) {
				/*
				 * Labels are centred on the ROI and sized in screen pixels, so
				 * convert their overhang back into image coordinates. drawRoiLabel
				 * uses 12pt at most when no overlay label font is set.
				 */
				int labelSize = (font != null) ? font.getSize() : 12;
				int pad = (int)Math.ceil(labelSize / Math.max(mag, 0.01)) + 4;
				visible = new Rectangle(srcRect.x - pad, srcRect.y - pad, srcRect.width + 2 * pad, srcRect.height + 2 * pad);
			}
			if(suppressSmallLabels && drawLabels && mag > 0)
				minLabelSize = MIN_LABEL_ROI_SIZE / mag;
		}
		/*
		 * Roi.getBounds() allocates, and both tests need it, so it is fetched once
		 * per ROI and shared. When both optimizations are off it is not fetched at
		 * all.
		 */
		boolean needBounds = visible != null || minLabelSize > 0;
		barAnchors = fitToParent ? getBarAnchors(overlay) : null;
		int drawn = 0, labelled = 0;
		for(int i = 0; i < n; i++) {
			if(overlay == null)
				break;
			Roi roi = overlay.get(i);
			if(roi == null)
				break;
			java.awt.Rectangle rec = roi.getBounds();
			Rectangle bounds = needBounds ? new Rectangle(rec.x, rec.y, rec.width, rec.height) : null;
			if(!isPotentiallyVisible(roi, bounds, visible))
				continue;
			drawn++;
			int labelIndex = drawLabels ? i + LIST_OFFSET : -1;
			if(labelIndex >= 0 && minLabelSize > 0 && bounds != null && !roi.nonScalable) {
				// Either dimension being legible is enough, so that long thin
				// ROIs keep their labels.
				if(bounds.width < minLabelSize && bounds.height < minLabelSize)
					labelIndex = -1;
			}
			if(labelIndex >= 0)
				labelled++;
			int c = roi.getCPosition();
			int z = roi.getZPosition();
			int t = roi.getTPosition();
			if(hyperstack) {
				int position = roi.getPosition();
				if(position > 0) {
					if(imp.getNChannels() == stackSize) {
						c = position;
						z = t = 0;
					} else if(imp.getNSlices() == stackSize) {
						z = position;
						c = t = 0;
					} else if(imp.getNFrames() == stackSize) {
						t = position;
						c = z = 0;
					}
				}
				boolean match = (c == 0 || c == channel) && (z == 0 || z == slice) && (t == 0 || t == frame);
				// IJ.log("drawOverlay1: i="+i+", pos="+roi.getPosition()+" "+c+" "+z+" "+t+" "+match+" "+roiManagerShowAllMode);
				if(match || roiManagerShowAllMode || position == PointRoi.POINTWISE_POSITION)
					drawOverlayRoi(g, roi, labelIndex);
			} else {
				int position = stackSize > 1 ? roi.getPosition() : 0;
				if(stackSize > 1 && position == 0 && c == 1) {
					if(z == 1)
						position = t;
					else if(t == 1)
						position = z;
				}
				if(position == 0 && stackSize > 1)
					position = getSliceNumber(roi.getName());
				if(position > 0 && imp.getCompositeMode() == IJ.COMPOSITE)
					position = 0;
				if(position == PointRoi.POINTWISE_POSITION)
					position = 0;
				if((roi instanceof PointRoi) && Prefs.showAllPoints)
					position = 0;
				if(position == 0 || position == currentImage || roiManagerShowAllMode)
					drawOverlayRoi(g, roi, labelIndex);
			}
		}
		if(debugCulling)
			IJ.log("drawOverlay: " + drawn + "/" + n + " ROIs, " + labelled + " labels, mag=" + IJ.d2s(getMagnification(), 3) + ", cull=" + cullInvisibleRois + ", suppress=" + suppressSmallLabels + ", srcRect=" + srcRect);
		((Graphics2D)g).setStroke(Roi.onePixelWide);
		drawNames = false;
		font = null;
	}

	/*
	 * Chart view: a calibration bar is drawn unstretched (the smaller stretch of the canvas in x
	 * and y for both) and a scale bar is stretched only along its length (its length is a
	 * distance in the image: the horizontal bar keeps the stretch in x, the vertical one in y);
	 * thickness and text are unstretched. Each bar stays at the corner of the image it was placed
	 * at (see getBarAnchors()). The other overlays: as the image.
	 */
	private void drawOverlayRoi(Graphics g, Roi roi, int index) {

		String name = roi.getName();
		double[] anchor = barAnchors != null && name != null ? barAnchors.get(name) : null;
		if(anchor == null) {
			drawRoi(g, roi, index);
			return;
		}
		float ax = aspectRatioX, ay = aspectRatioY;
		float u = Math.min(ax, ay);
		float bx = u, by = u;
		double anchorX = anchor[0], anchorY = anchor[1];
		if(SCALE_BAR.equals(name)) {
			java.awt.Rectangle r = roi.getBounds();
			boolean vertical = roi instanceof TextRoi ? ((TextRoi)roi).getAngle() != 0 : r.height > r.width;
			if(roi instanceof TextRoi) {
				/* The label: unstretched, centred where the stretched bar has its centre (ScaleBar centres it on the bar) */
				double[] centre = barAnchors.get(SCALE_BAR + (vertical ? "v" : "h"));
				if(centre != null && vertical)
					anchorY = centre[0];
				else if(centre != null)
					anchorX = centre[0];
			} else if(vertical)
				by = ay;
			else
				bx = ax;
		}
		/* Drawn with the stretch bx, by: moved so that the anchor is where the stretched image has it */
		double dx = (anchorX - srcRect.x) * magnification * (ax - bx);
		double dy = (anchorY - srcRect.y) * magnification * (ay - by);
		Graphics2D g2d = (Graphics2D)g;
		java.awt.geom.AffineTransform saved = g2d.getTransform();
		barAspectX = bx;
		barAspectY = by;
		aspectRatioX = bx;
		aspectRatioY = by;
		try {
			g2d.translate(dx, dy);
			drawRoi(g, roi, index);
		} finally {
			barAspectX = barAspectY = 0;
			aspectRatioX = ax;
			aspectRatioY = ay;
			g2d.setTransform(saved);
		}
	}

	/*
	 * Chart view: for the calibration and the scale bar of the overlay (their parts have the
	 * names "|CB|" and "|SB|") the corner of the image they were placed at: of the bounds of all
	 * their parts, in x and y the side nearer to its image edge.
	 */
	private java.util.Map<String, double[]> getBarAnchors(Overlay overlay) {

		java.util.Map<String, double[]> anchors = null;
		if(overlay == null)
			return null;
		for(String name : new String[]{CALIBRATION_BAR, SCALE_BAR}) {
			java.awt.Rectangle u = null;
			for(int i = 0; i < overlay.size(); i++) {
				Roi roi = overlay.get(i);
				if(roi != null && name.equals(roi.getName()))
					u = u == null ? roi.getBounds() : u.union(roi.getBounds());
			}
			if(u == null)
				continue;
			if(anchors == null)
				anchors = new java.util.HashMap<>();
			/* The edge with the smaller gap (a bar larger than the image extends past the other one) */
			double x = Math.abs(imageWidth - (u.x + u.width)) < Math.abs(u.x) ? u.x + u.width : u.x;
			double y = Math.abs(imageHeight - (u.y + u.height)) < Math.abs(u.y) ? u.y + u.height : u.y;
			anchors.put(name, new double[]{x, y});
		}
		if(anchors != null && anchors.containsKey(SCALE_BAR)) {
			/* The centres of the horizontal and the vertical scale bar: the thinnest of their rectangles */
			java.awt.Rectangle h = null, v = null;
			for(int i = 0; i < overlay.size(); i++) {
				Roi roi = overlay.get(i);
				if(roi == null || roi instanceof TextRoi || !SCALE_BAR.equals(roi.getName()))
					continue;
				java.awt.Rectangle r = roi.getBounds();
				if(r.width >= r.height && (h == null || r.height < h.height))
					h = r;
				if(r.height > r.width && (v == null || r.width < v.width))
					v = r;
			}
			if(h != null)
				anchors.put(SCALE_BAR + "h", new double[]{h.x + h.width / 2.0});
			if(v != null)
				anchors.put(SCALE_BAR + "v", new double[]{v.y + v.height / 2.0});
		}
		return anchors;
	}

	/**
	 * Returns true if the ROI can touch the visible region, i.e. if it still
	 * has to be drawn.
	 *
	 * Deliberately conservative. Bounds are inflated by the stroke width, and
	 * arrow heads get a larger allowance because they reach well past
	 * getBounds(). The comparisons use &gt;= and &lt;= rather than
	 * Rectangle.intersects() so that zero-width or zero-height ROIs (single
	 * points, perfectly horizontal lines) are not culled - intersects()
	 * rejects empty rectangles outright.
	 *
	 * @param roi
	 *            the ROI to test.
	 * @param bounds
	 *            the ROI's bounds, or null if they were not fetched
	 *            (in which case nothing is culled).
	 * @param visible
	 *            the padded visible region in image coordinates, or null
	 *            when culling is disabled.
	 * @return true if the ROI must be drawn.
	 */
	private boolean isPotentiallyVisible(Roi roi, Rectangle bounds, Rectangle visible) {

		if(visible == null || bounds == null)
			return true;
		/*
		 * Non-scalable ROIs are positioned in screen coordinates, so their
		 * image-space bounds say nothing about where they land. Never cull
		 * them. Roi.nonScalable is protected and this class is in the same
		 * package, so it can be read directly.
		 */
		if(roi.nonScalable)
			return true;
		int slack = (int)Math.ceil(roi.getStrokeWidth());
		if(roi instanceof Arrow)
			slack *= 3; // the head extends past the line bounds
		return (bounds.x + bounds.width + slack) >= visible.x && (bounds.x - slack) <= (visible.x + visible.width) && (bounds.y + bounds.height + slack) >= visible.y && (bounds.y - slack) <= (visible.y + visible.height);
	}

	void drawOverlay(Graphics g) {

		drawOverlay(imp.getOverlay(), g);
	}

	private void initGraphics(Overlay overlay, Graphics g, Color textColor, Color defaultColor) {

		if(smallFont == null) {
			smallFont = new Font("SansSerif", Font.PLAIN, 9);
			largeFont = IJ.font12;
		}
		if(textColor != null) {
			labelColor = textColor;
			if(overlay != null && overlay.getDrawBackgrounds()) {
				double brightness = (labelColor.getRed() + labelColor.getGreen() + labelColor.getBlue()) / 3.0;
				if(labelColor == Color.green)
					brightness = 255;
				bgColor = brightness <= 85 ? Color.white : Color.black;
			} else
				bgColor = null;
		} else {
			int red = defaultColor.getRed();
			int green = defaultColor.getGreen();
			int blue = defaultColor.getBlue();
			if((red + green + blue) / 3 < 128)
				labelColor = Color.white;
			else
				labelColor = Color.black;
			bgColor = defaultColor;
		}
		this.defaultColor = defaultColor;
		Font font = overlay != null ? overlay.getLabelFont() : null;
		if(font != null && font.getSize() > 12)
			((Graphics2D)g).setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setColor(defaultColor);
	}

	void drawRoi(Graphics g, Roi roi, int index) {

		ImagePlus imp2 = roi.getImage();
		roi.setImage(imp);
		Color saveColor = roi.getStrokeColor();
		if(saveColor == null && roi.getFillColor() == null)
			roi.setStrokeColor(defaultColor);
		if(roi.getStroke() == null)
			((Graphics2D)g).setStroke(Roi.onePixelWide);
		if(roi instanceof TextRoi)
			((TextRoi)roi).drawText(g);
		else
			roi.drawOverlay(g);
		roi.setStrokeColor(saveColor);
		if(index >= 0) {
			if(roi == currentRoi)
				g.setColor(Roi.getColor());
			else
				g.setColor(defaultColor);
			drawRoiLabel(g, index, roi);
		}
		if(imp2 != null)
			roi.setImage(imp2);
		else
			roi.setImage(null);
	}

	void drawRoiLabel(Graphics g, int index, Roi roi) {

		if(roi.isCursor())
			return;
		boolean pointRoi = roi instanceof PointRoi;
		java.awt.Rectangle r = roi.getBounds();
		calculateAspectRatio();
		int x = (int)(screenX(r.x) * aspectRatioX);
		int y = (int)(screenY(r.y) * aspectRatioY);
		double mag = getMagnification();
		int width = (int)(r.width * mag * aspectRatioX);
		int height = (int)(r.height * mag * aspectRatioY);
		int size = width > 40 || height > 40 ? 12 : 9;
		int pointSize = 0;
		int crossSize = 0;
		if(pointRoi) {
			pointSize = ((PointRoi)roi).getSize();
			switch(pointSize) {
				case 0:
				case 1:
					size = 9;
					break;
				case 2:
				case 3:
					size = 10;
					break;
				case 4:
					size = 12;
					break;
			}
			crossSize = pointSize + 10 + 2 * pointSize;
		}
		if(font != null) {
			g.setFont(font);
			size = font.getSize();
		} else if(size == 12)
			g.setFont(largeFont);
		else
			g.setFont(smallFont);
		boolean drawingList = index >= LIST_OFFSET;
		if(drawingList)
			index -= LIST_OFFSET;
		String label = "" + (index + 1);
		if(drawNames)
			label = roi.getName();
		if(label == null)
			return;
		FontMetrics metrics = g.getFontMetrics();
		int w = metrics.stringWidth(label);
		x = x + width / 2 - w / 2;
		y = y + height / 2 + Math.max(size / 2, 6);
		int h = metrics.getAscent() + metrics.getDescent();
		int xoffset = 0, yoffset = 0;
		if(pointRoi) {
			xoffset = 6 + pointSize;
			yoffset = h - 6 + pointSize;
		}
		if(bgColor != null) {
			int h2 = h;
			if(font != null && font.getSize() > 14)
				h2 = (int)(h2 * 0.8);
			g.setColor(bgColor);
			g.fillRoundRect(x - 1 + xoffset, y - h2 + 2 + yoffset, w + 1, h2 - 2, 5, 5);
		}
		if(labelRects != null && index < labelRects.length) {
			if(pointRoi) {
				/*
				 * x/y above have since been mutated into the label TEXT's draw position (see
				 * "x = x + width/2 - w/2" etc.), so the point's own screen position is
				 * recomputed fresh from r.x/r.y here - but it must still go through the same
				 * aspectRatioX/aspectRatioY scaling the original x/y did (line ~1117), or this
				 * rectangle ends up in a different (unscaled) coordinate space than every other
				 * ROI's labelRects entry, breaking click-to-select whenever the aspect ratio
				 * isn't 1:1 (see activateOverlayRoi(), which expects aspect-ratio-scaled coords).
				 */
				int x2 = (int)(screenX(r.x) * aspectRatioX);
				int y2 = (int)(screenY(r.y) * aspectRatioY);
				int crossSize2 = crossSize / 2;
				Rectangle markerRect = new Rectangle(x2 - crossSize2, y2 - crossSize2, crossSize, crossSize);
				/*
				 * crossSize above is fixed, based only on the marker's own point size setting -
				 * never on the label font. The label's drawn position (x + xoffset,
				 * y - 2 + yoffset, matching the drawString() call below) drifts further away
				 * from the marker as the font grows (yoffset includes h, the font's own
				 * ascent+descent), so at larger font sizes the visible label text moves well
				 * outside this fixed-size hit box, making it unclickable. Union in the text's
				 * own bounding box too, so either the marker or its (possibly much larger)
				 * label can be clicked to select the ROI.
				 */
				Rectangle textRect = new Rectangle(x + xoffset - 3, y - 2 + yoffset - h + 1, w + 4, h);
				labelRects[index] = markerRect.union(textRect);
			} else
				labelRects[index] = new Rectangle(x - 3, y - h + 1, w + 4, h);
		}
		g.setColor(labelColor);
		/* The position of the AWT version: the label is centered in its background! */
		g.drawString(label, x + xoffset, y - 2 + yoffset);
		g.setColor(defaultColor);
	}

	private void drawTooltipOverlay(GC gc, int x, int y, String text) {

		if(text == null || text.isEmpty())
			return;
		/*
		 * gc is the same native GC that drawOverlay()/drawRoiLabel() just drew ROI Manager
		 * "Labels" through moments ago (via the SWTGraphics2D AWT bridge wrapping this exact
		 * gc, in paint(PaintEvent) above) - that leaves a small 9-12pt font stuck on it
		 * afterwards, which this method would otherwise silently inherit instead of using the
		 * canvas's own normal font, making the tooltip text shrink whenever Labels is on.
		 */
		gc.setFont(getFont());
		calculateAspectRatio();
		int sx = (int)(screenX(x) * aspectRatioX);
		int sy = (int)(screenY(y) * aspectRatioY);
		org.eclipse.swt.graphics.Point extent = gc.textExtent(text);
		int boxWidth = extent.x + 6;
		int boxHeight = extent.y + 4;
		int boxX = sx + 10;
		int boxY = sy + 10;
		/*
		 * Keep the tooltip inside the visible canvas: if it would be cut off at the right or
		 * bottom edge (e.g., near the x-axis), it is drawn left of or above the cursor instead!
		 */
		org.eclipse.swt.graphics.Point canvasSize = getSize();
		if(boxX + boxWidth >= canvasSize.x)
			boxX = sx - 10 - boxWidth;
		if(boxY + boxHeight >= canvasSize.y)
			boxY = sy - 10 - boxHeight;
		boxX = Math.max(0, Math.min(boxX, canvasSize.x - boxWidth - 1));
		boxY = Math.max(0, Math.min(boxY, canvasSize.y - boxHeight - 1));
		Display display = getDisplay();
		gc.setBackground(display.getSystemColor(SWT.COLOR_INFO_BACKGROUND));
		gc.setForeground(display.getSystemColor(SWT.COLOR_INFO_FOREGROUND));
		gc.fillRectangle(boxX, boxY, boxWidth, boxHeight);
		gc.drawRectangle(boxX, boxY, boxWidth, boxHeight);
		gc.drawText(text, boxX + 3, boxY + 2, true);
	}

	/**
	 * The navigator mode for all image windows: NAVIGATOR_OFF (the small zoom indicator),
	 * NAVIGATOR_LARGE (pyramid and large images, the default) or NAVIGATOR_ALL. Saved in the
	 * preferences.
	 */
	public static void setNavigatorMode(int mode) {

		navigatorMode = Math.max(NAVIGATOR_OFF, Math.min(NAVIGATOR_ALL, mode));
		Prefs.set("canvas.navigator", navigatorMode);
	}

	public static int getNavigatorMode() {

		return navigatorMode;
	}

	/* Whether the zoomed-in view shows the navigator instead of the zoom indicator */
	private boolean useNavigator() {

		return navigatorMode == NAVIGATOR_ALL
				|| navigatorMode == NAVIGATOR_LARGE && (imp.getViewportProvider() != null || isLargeImage(imageWidth, imageHeight));
	}

	/*
	 * The navigator: a thumbnail of the whole image (with its LUTs, display ranges and channels)
	 * and the visible region as a rectangle, in the upper left corner. Clicking or dragging in
	 * it moves the view there (see navigateTo()).
	 */
	private void drawNavigator(GC gc) {

		int max = Math.max(48, Math.min(160, Math.min(dstWidth, dstHeight) / 3));
		double ar = (double)imageHeight / imageWidth;
		int w1 = Math.max(4, ar > 1 ? (int)Math.round(max / ar) : max);
		int h1 = Math.max(4, ar > 1 ? max : (int)Math.round(max * ar));
		int x1 = 10, y1 = 10;
		Image thumb = getNavigatorImage(w1, h1);
		if(thumb != null) {
			org.eclipse.swt.graphics.Rectangle b = thumb.getBounds();
			gc.drawImage(thumb, 0, 0, b.width, b.height, x1, y1, w1, h1);
		}
		gc.setLineWidth(1);
		gc.setForeground(getDisplay().getSystemColor(SWT.COLOR_DARK_GRAY));
		gc.drawRectangle(x1 - 1, y1 - 1, w1 + 1, h1 + 1);
		int x2 = x1 + (int)Math.floor(w1 * (double)srcRect.x / imageWidth);
		int y2 = y1 + (int)Math.floor(h1 * (double)srcRect.y / imageHeight);
		int w2 = Math.max(3, (int)Math.round(w1 * (double)srcRect.width / imageWidth));
		int h2 = Math.max(3, (int)Math.round(h1 * (double)srcRect.height / imageHeight));
		gc.setForeground(getDisplay().getSystemColor(SWT.COLOR_BLACK));
		gc.drawRectangle(x2 - 1, y2 - 1, w2 + 1, h2 + 1);
		gc.setForeground(getDisplay().getSystemColor(SWT.COLOR_YELLOW));
		gc.drawRectangle(x2, y2, w2 - 1, h2 - 1);
		navigatorBounds = new Rectangle(x1, y1, w1, h1);
	}

	/* The thumbnail, sampled again when the image, its display or the size changes */
	private Image getNavigatorImage(int w, int h) {

		ImageProcessor ip = imp.getProcessor();
		if(ip == null)
			return null;
		int scale = getViewportScale(); // device pixels per point (Retina)
		String key = w + "x" + h + "@" + scale + " " + System.identityHashCode(ip.getPixels()) + " " + System.identityHashCode(ip.getColorModel()) + " "
				+ imp.getCurrentSlice() + " " + ip.getMin() + "-" + ip.getMax() + (imp instanceof CompositeImage ? " v" + ((CompositeImage)imp).getDisplayVersion() : "");
		if(navigatorImage != null && !navigatorImage.isDisposed() && key.equals(navigatorKey) && !navigatorChanged)
			return navigatorImage;
		disposeNavigatorImage();
		navigatorSampling = true;
		try {
			ImageProcessor tp = sampleViewport(ip, new Rectangle(0, 0, imageWidth, imageHeight), w * scale, h * scale, false);
			navigatorImage = tp.createSwtImage();
		} finally {
			navigatorSampling = false;
		}
		navigatorKey = key;
		navigatorChanged = false;
		return navigatorImage;
	}

	private void disposeNavigatorImage() {

		if(navigatorImage != null && !navigatorImage.isDisposed())
			navigatorImage.dispose();
		navigatorImage = null;
	}

	/* Centres the view on the image position of the navigator point (sx, sy) */
	private void navigateTo(int sx, int sy) {

		Rectangle nb = navigatorBounds;
		if(nb == null)
			return;
		double fx = Math.max(0, Math.min(1, (sx - nb.x) / (double)nb.width));
		double fy = Math.max(0, Math.min(1, (sy - nb.y) / (double)nb.height));
		int nx = (int)Math.round(fx * imageWidth - srcRect.width / 2.0);
		int ny = (int)Math.round(fy * imageHeight - srcRect.height / 2.0);
		nx = Math.max(0, Math.min(imageWidth - srcRect.width, nx));
		ny = Math.max(0, Math.min(imageHeight - srcRect.height, ny));
		if(nx == srcRect.x && ny == srcRect.y)
			return;
		srcRect.x = nx;
		srcRect.y = ny;
		imp.draw();
	}

	/* Converted to SWT! */
	void drawZoomIndicator(GC gc) {

		if(hideZoomIndicator)
			return;
		if(useNavigator()) {
			drawNavigator(gc);
			return;
		}
		int x1 = 10;
		int y1 = 10;
		double aspectRatio = (double)imageHeight / imageWidth;
		int w1 = 64;
		if(aspectRatio > 1.0)
			w1 = (int)(w1 / aspectRatio);
		int h1 = (int)(w1 * aspectRatio);
		if(w1 < 4)
			w1 = 4;
		if(h1 < 4)
			h1 = 4;
		int w2 = (int)(w1 * ((double)srcRect.width / imageWidth));
		int h2 = (int)(h1 * ((double)srcRect.height / imageHeight));
		if(w2 < 1)
			w2 = 1;
		if(h2 < 1)
			h2 = 1;
		int x2 = (int)(w1 * ((double)srcRect.x / imageWidth));
		int y2 = (int)(h1 * ((double)srcRect.y / imageHeight));
		if(zoomIndicatorColor == null)
			zoomIndicatorColor = getDisplay().getSystemColor(SWT.COLOR_BLUE);
		gc.setForeground(zoomIndicatorColor);
		gc.setBackground(zoomIndicatorColor);
		gc.setLineWidth(1);
		gc.drawRectangle(x1, y1, w1, h1);
		if(w2 * h2 <= 200 || w2 < 10 || h2 < 10)
			gc.fillRectangle(x1 + x2, y1 + y2, w2, h2);
		else
			gc.drawRectangle(x1 + x2, y1 + y2, w2, h2);
	}

	long firstFrame;
	int frames, fps;

	void showFrameRate(Graphics g) {

		frames++;
		if(System.currentTimeMillis() > firstFrame + 1000) {
			firstFrame = System.currentTimeMillis();
			fps = frames;
			frames = 0;
		}
		g.setColor(Color.white);
		g.fillRect(10, 12, 50, 15);
		g.setColor(Color.black);
		g.drawString((int)(fps + 0.5) + " fps", 10, 25);
	}

	public Dimension getPreferredSize() {

		return new Dimension(dstWidth, dstHeight);
	}

	/** Returns the current cursor location in image coordinates. */
	/**
	 * The last cursor position in image coordinates with the fraction of the pixel (e.g. for
	 * the status bar of a pyramid image, whose full resolution has more pixels), or null.
	 */
	public double[] getCursorLocD() {

		return xMouseD < 0 ? null : new double[]{xMouseD, yMouseD};
	}

	/**
	 * The largest magnification: 32 (3200%); with a viewport provider (e.g. a pyramid) up to 4
	 * times its full resolution (getMaxDetail()), so that the full resolution can be seen.
	 */
	public double getMaxMagnification() {

		ViewportProvider provider = imp != null ? imp.getViewportProvider() : null;
		return provider != null ? Math.max(32.0, 4 * provider.getMaxDetail()) : 32.0;
	}

	/** The next higher magnification, up to getMaxMagnification() (beyond 32: doubled). */
	public double getHigherMagnification(double currentMag) {

		double max = getMaxMagnification();
		double newMag = currentMag >= 32.0 - 1e-9 ? currentMag * 2 : getHigherZoomLevel(currentMag);
		return Math.min(newMag, max);
	}

	public Point getCursorLocSwt() {

		return new Point(xMouse, yMouse);
	}

	/** Returns the current cursor location in image coordinates. */
	public java.awt.Point getCursorLoc() {

		return new java.awt.Point(xMouse, yMouse);
	}

	/** Returns 'true' if the cursor is over this image. */
	public boolean cursorOverImage() {

		return !mouseExited;
	}

	/** Returns the mouse event modifiers. */
	public int getModifiers() {

		return flags;
	}

	/** Returns the ImagePlus object that is associated with this ImageCanvas. */
	public ImagePlus getImage() {

		return imp;
	}

	/** Sets the cursor based on the current tool and cursor location. */
	public void setCursor(int sx, int sy, int ox, int oy) {

		xMouse = ox;
		yMouse = oy;
		mouseExited = false;
		Roi roi = imp.getRoi();
		ImageWindow win = imp.getWindow();
		overOverlayLabel = false;
		if(win == null)
			return;
		if(IJ.spaceBarDown()) {
			setCursor(handCursor);
			return;
		}
		int id = Toolbar.getToolId();
		switch(id) {
			case Toolbar.MAGNIFIER:
				setCursor(moveCursor);
				break;
			case Toolbar.HAND:
				setCursor(handCursor);
				break;
			default: // selection tool
				PlugInTool tool = Toolbar.getPlugInTool();
				boolean arrowTool = roi != null && (roi instanceof Arrow) && tool != null && "Arrow Tool".equals(tool.getToolName());
				if((id >= Toolbar.CUSTOM1) && !arrowTool) {
					if(Prefs.usePointerCursor)
						setCursor(defaultCursor);
					else
						setCursor(crosshairCursor);
				} else if(roi != null && roi.getState() != roi.CONSTRUCTING && roi.isHandle(sx, sy) >= 0) {
					setCursor(handCursor);
				} else if((imp.getOverlay() != null || showAllOverlay != null) && overOverlayLabel(sx, sy, ox, oy) && (roi == null || roi.getState() != roi.CONSTRUCTING)) {
					overOverlayLabel = true;
					setCursor(handCursor);
				} else if(Prefs.usePointerCursor || (roi != null && roi.getState() != roi.CONSTRUCTING && roi.contains(ox, oy)))
					setCursor(defaultCursor);
				else
					setCursor(crosshairCursor);
		}
	}

	private boolean overOverlayLabel(int sx, int sy, int ox, int oy) {

		Overlay o = showAllOverlay;
		if(o == null)
			o = imp.getOverlay();
		if(o == null || !o.isSelectable() || !o.isDraggable() || !o.getDrawLabels() || labelRects == null)
			return false;
		for(int i = o.size() - 1; i >= 0; i--) {
			/*
			 * For the particle analysis we reverse the aspect ratio scaling (division) for
			 * the label selections (rectangle contains), e.g., for the ROI Manager!
			 */
			if(labelRects != null && labelRects[i] != null && labelRects[i].contains((int)(sx * aspectRatioX), (int)(sy * aspectRatioY))) {
				Roi roi = imp.getRoi();
				if(roi == null || !roi.contains(ox, oy))
					return true;
				else
					return false;
			}
		}
		return false;
	}

	/**
	 * Converts a screen x-coordinate to an offscreen x-coordinate (nearest pixel
	 * center).
	 */
	public int offScreenX(int sx) {

		return srcRect.x + (int)(sx / magnification);
	}

	/**
	 * Converts a screen y-coordinate to an offscreen y-coordinate (nearest pixel
	 * center).
	 */
	public int offScreenY(int sy) {

		return srcRect.y + (int)(sy / magnification);
	}

	/**
	 * Converts a screen x-coordinate to an offscreen x-coordinate (Roi coordinate
	 * of nearest pixel border).
	 */
	public int offScreenX2(int sx) {

		return srcRect.x + (int)Math.round(sx / magnification);
	}

	/**
	 * Converts a screen y-coordinate to an offscreen y-coordinate (Roi coordinate
	 * of nearest pixel border).
	 */
	public int offScreenY2(int sy) {

		return srcRect.y + (int)Math.round(sy / magnification);
	}

	/**
	 * Converts a screen x-coordinate to a floating-point offscreen x-coordinate.
	 */
	public double offScreenXD(int sx) {

		return srcRect.x + sx / magnification;
	}

	/**
	 * Converts a screen y-coordinate to a floating-point offscreen y-coordinate.
	 */
	public double offScreenYD(int sy) {

		return srcRect.y + sy / magnification;
	}

	/** Converts an offscreen x-coordinate to a screen x-coordinate. */
	public int screenX(int ox) {

		return (int)((ox - srcRect.x) * magnification);
	}

	/** Converts an offscreen y-coordinate to a screen y-coordinate. */
	public int screenY(int oy) {

		return (int)((oy - srcRect.y) * magnification);
	}

	/**
	 * Converts a floating-point offscreen x-coordinate to a screen x-coordinate.
	 */
	public int screenXD(double ox) {

		return (int)((ox - srcRect.x) * magnification);
	}

	/**
	 * Converts a floating-point offscreen x-coordinate to a screen x-coordinate.
	 */
	public int screenYD(double oy) {

		return (int)((oy - srcRect.y) * magnification);
	}

	public double getMagnification() {

		return magnification;
	}

	public void setMagnification(double magnification) {

		setMagnification2(magnification);
	}

	void setMagnification2(double magnification) {

		double max = getMaxMagnification();
		if(magnification > max)
			magnification = max;
		if(magnification < zoomLevels[0])
			magnification = zoomLevels[0];
		this.magnification = magnification;
		imp.setTitle(imp.getTitle());
	}

	/** Resizes the canvas when the user resizes the window. */
	void resizeCanvas(int width, int height) {

		ImageWindow win = imp.getWindow();
		if(!maxBoundsReset && (width > dstWidth || height > dstHeight) && win != null && win.maxBounds != null && width != win.maxBounds.width - 10) {
			if(resetMaxBoundsCount != 0)
				resetMaxBounds(); // Works around problem that prevented window
			// from being larger than maximized size
			resetMaxBoundsCount++;
		}
		if(openPending) {
			fitToWindowOnOpen();
			return;
		}
		if(scaleToFit || fitPending || IJ.altKeyDown()) {
			fitToWindow();
			return;
		}
		if(width > imageWidth * magnification)
			width = (int)(imageWidth * magnification);
		if(height > imageHeight * magnification)
			height = (int)(imageHeight * magnification);
		Point size = getSize();
		if(srcRect.width < imageWidth || srcRect.height < imageHeight || (painted && (width != size.x || height != size.y))) {
			setSize(width, height);
			srcRect.width = (int)(dstWidth / magnification);
			srcRect.height = (int)(dstHeight / magnification);
			if((srcRect.x + srcRect.width) > imageWidth)
				srcRect.x = imageWidth - srcRect.width;
			if((srcRect.y + srcRect.height) > imageHeight)
				srcRect.y = imageHeight - srcRect.height;
			repaint();
		}
	}

	/*
	 * Changed for SWT! Fits the whole image into the window (or the embedding composite). The
	 * magnification is calculated from the image size (not from the current source rectangle,
	 * which is smaller when zoomed in). Without a size of the parent yet (e.g., in a hidden view)
	 * the image is fitted on the next resize!
	 */
	public void fitToWindow() {

		ImageWindow window = imp.getWindow();
		if(window == null || window.parentComposite == null)
			return;
		AtomicReference<Rectangle> clientArea = new AtomicReference<Rectangle>();
		Display.getDefault().syncExec(() -> {
			if(!window.parentComposite.isDisposed())
				clientArea.set(window.parentComposite.getClientArea());
		});
		if(clientArea.get() == null || clientArea.get().width <= 0 || clientArea.get().height <= 0) {
			fitPending = true;
			return;
		}
		fitPending = false;
		double xmag = clientArea.get().width / (double)imageWidth;
		double ymag = clientArea.get().height / (double)imageHeight;
		setMagnification(Math.min(xmag, ymag));
		int width = (int)(imageWidth * magnification);
		int height = (int)(imageHeight * magnification);
		boolean fullImage = srcRect.x == 0 && srcRect.y == 0 && srcRect.width == imageWidth && srcRect.height == imageHeight;
		srcRect = new Rectangle(0, 0, imageWidth, imageHeight);
		if(width == dstWidth && height == dstHeight && fullImage) {
			repaint();
			return;
		}
		setSize(width, height);
		window.scResizeEvent(width, height);
		Display.getDefault().syncExec(() -> {
			if(!isDisposed())
				layout();
		});
		repaint();
	}

	/**
	 * Shows a new image: at 100% (the upper left part if the image is larger than
	 * the window) if "Open images at 100%" is selected in Edit>Options>Appearance
	 * (Prefs.open100Percent), else fitted to the window (see fitToWindow).
	 */
	public void fitToWindowOnOpen() {

		if(!Prefs.open100Percent) {
			openPending = false;
			fitToWindow();
			return;
		}
		ImageWindow window = imp.getWindow();
		if(window == null || window.parentComposite == null)
			return;
		AtomicReference<Rectangle> clientArea = new AtomicReference<Rectangle>();
		Display.getDefault().syncExec(() -> {
			if(!window.parentComposite.isDisposed())
				clientArea.set(window.parentComposite.getClientArea());
		});
		if(clientArea.get() == null || clientArea.get().width <= 0 || clientArea.get().height <= 0) {
			openPending = true;
			return;
		}
		openPending = false;
		fitPending = false;
		setMagnification(1.0);
		int width = Math.min(imageWidth, clientArea.get().width);
		int height = Math.min(imageHeight, clientArea.get().height);
		srcRect = new Rectangle(0, 0, width, height);
		setSize(width, height);
		window.scResizeEvent(width, height);
		Display.getDefault().syncExec(() -> {
			if(!isDisposed())
				layout();
		});
		repaint();
	}

	public double outofBoundsMag() {

		ImageWindow window = imp.getWindow();
		Rectangle bounds = window.parentComposite.getClientArea();
		double w = bounds.width;
		double h = bounds.height;
		double magX = (w / imageWidth);
		double magY = (h / imageHeight);
		double maxMag = Math.max(magX, magY);
		return maxMag;
	}

	public double outWidthBounds() {

		ImageWindow window = imp.getWindow();
		Rectangle bounds = window.parentComposite.getClientArea();
		double w = bounds.width;
		double magX = (w / imageWidth);
		return magX;
	}

	public double outofHeightBounds() {

		ImageWindow window = imp.getWindow();
		Rectangle bounds = window.parentComposite.getClientArea();
		double h = bounds.height;
		double magY = (h / imageHeight);
		return magY;
	}

	void setMaxBounds() {

		if(maxBoundsReset) {
			maxBoundsReset = false;
			ImageWindow win = imp.getWindow();
			if(win != null && !IJ.isLinux() && win.maxBounds != null) {
				win.getShell().setMaximumSize(win.maxBounds.x, win.maxBounds.y);
				win.setMaxBoundsTime = System.currentTimeMillis();
			}
		}
	}

	void resetMaxBounds() {

		/*
		 * ImageWindow win = imp.getWindow(); if (win!=null &&
		 * (System.currentTimeMillis()-win.setMaxBoundsTime)>500L) {
		 * win.setMaximizedBounds(win.maxWindowBounds); maxBoundsReset = true; }
		 */
	}

	private static final double[] zoomLevels = {1 / 72.0, 1 / 48.0, 1 / 32.0, 1 / 24.0, 1 / 16.0, 1 / 12.0, 1 / 8.0, 1 / 6.0, 1 / 4.0, 1 / 3.0, 1 / 2.0, 0.75, 1.0, 2.0, 3.0, 4.0, 6.0, 8.0, 12.0, 16.0, 24.0, 32.0};
	/*
	 * private static final double[] zoomLevels = { 1 / 72.0, 1 / 48.0, 1 / 32.0, 1/
	 * 24.0, 1 / 16.0, 1 / 12.0, 0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 1.0,
	 * 1.1, 1.2, 1.3, 1.4, 1.5, 1.6, 1.7, 1.8, 1.9, 2.0, 2.1, 2.2, 2.3, 2.4, 2.5,
	 * 2.6, 2.7, 2.8, 2.9, 3.0, 3.1, 3.2, 3.3, 3.4, 3.5, 3.6, 3.7, 3.8, 3.9, 4.0,
	 * 4.1, 4.2, 4.3, 4.4, 4.5, 4.6, 4.7, 4.8, 4.9, 5.0, 5.1, 5.2, 5.3, 5.4, 5.5,
	 * 5.6, 5.7, 5.8, 5.9, 6.0, 6.1, 6.2, 6.3, 6.4, 6.5, 6.6, 6.7, 6.8, 6.9, 7.0,
	 * 7.1, 7.2, 7.3, 7.4, 7.5, 7.6, 7.7, 7.8, 7.9, 8.0, 8.1, 8.2, 8.3, 8.4, 8.5,
	 * 8.6, 8.7, 8.8, 8.9, 9.0, 9.1, 9.2, 9.3, 9.4, 9.5, 9.6, 9.7, 9.8, 9.9, 10.0,
	 * 12.0, 16.0, 24.0, 32.0 };
	 */
	/*
	 * private static final double[] zoomLevels = {
	 * 0.01,0.02,0.05,0.06,0.07,0.08,0.09,0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8,
	 * 0.9, 1.0, 1.1, 1.2, 1.3, 1.4, 1.5, 1.6, 1.7, 1.8, 1.9, 2.0, 2.1, 2.2, 2.3,
	 * 2.4, 2.5, 2.6, 2.7, 2.8, 2.9, 3.0, 3.1, 3.2, 3.3, 3.4, 3.5, 3.6, 3.7, 3.8,
	 * 3.9, 4.0, 4.1, 4.2, 4.3, 4.4, 4.5, 4.6, 4.7, 4.8, 4.9, 5.0, 5.1, 5.2, 5.3,
	 * 5.4, 5.5, 5.6, 5.7, 5.8, 5.9, 6.0, 6.1, 6.2, 6.3, 6.4, 6.5, 6.6, 6.7, 6.8,
	 * 6.9, 7.0, 7.1, 7.2, 7.3, 7.4, 7.5, 7.6, 7.7, 7.8, 7.9, 8.0, 8.1, 8.2, 8.3,
	 * 8.4, 8.5, 8.6, 8.7, 8.8, 8.9, 9.0, 9.1, 9.2, 9.3, 9.4, 9.5, 9.6, 9.7, 9.8,
	 * 9.9, 10.0, 10.1, 10.2, 10.3, 10.4, 10.5, 10.6, 10.7, 10.8, 10.9, 11.0, 11.1,
	 * 11.2, 11.3, 11.4, 11.5, 11.6, 11.7, 11.8, 11.9, 12.0, 12.1, 12.2, 12.3, 12.4,
	 * 12.5, 12.6, 12.7, 12.8, 12.9, 13.0, 13.1, 13.2, 13.3, 13.4, 13.5, 13.6, 13.7,
	 * 13.8, 13.9, 14.0, 14.1, 14.2, 14.3, 14.4, 14.5, 14.6, 14.7, 14.8, 14.9, 15.0,
	 * 15.1, 15.2, 15.3, 15.4, 15.5, 15.6, 15.7, 15.8, 15.9, 16.0, 24.0, 32.0 };
	 */

	public static double getLowerZoomLevel(double currentMag) {

		double newMag = zoomLevels[0];
		for(int i = 0; i < zoomLevels.length; i++) {
			if(zoomLevels[i] < currentMag)
				newMag = zoomLevels[i];
			else
				break;
		}
		return newMag;
	}

	public static double getHigherZoomLevel(double currentMag) {

		double newMag = 32.0;
		for(int i = zoomLevels.length - 1; i >= 0; i--) {
			if(zoomLevels[i] > currentMag)
				newMag = zoomLevels[i];
			else
				break;
		}
		return newMag;
	}

	/**
	 * Zooms in by making the window bigger. If it can't be made bigger, then makes
	 * the source rectangle (srcRect) smaller and centers it on the position in the
	 * image where the cursor was when zooming has started. Note that sx and sy are
	 * screen coordinates.
	 */
	public void zoomIn(int sx, int sy) {

		if(magnification >= getMaxMagnification() - 1e-9)
			return;
		scaleToFit = false;
		boolean mouseMoved = sqr(sx - lastZoomSX) + sqr(sy - lastZoomSY) > MAX_MOUSEMOVE_ZOOM * MAX_MOUSEMOVE_ZOOM;
		lastZoomSX = sx;
		lastZoomSY = sy;
		if(mouseMoved || zoomTargetOX < 0) {
			boolean cursorInside = sx >= 0 && sy >= 0 && sx < dstWidth && sy < dstHeight;
			zoomTargetOX = offScreenX(cursorInside ? sx : dstWidth / 2); // where to zoom, offscreen (image) coordinates
			zoomTargetOY = offScreenY(cursorInside ? sy : dstHeight / 2);
		}
		double newMag = getHigherMagnification(magnification);
		int newWidth = (int)(imageWidth * newMag * aspectRatioX);
		int newHeight = (int)(imageHeight * newMag * aspectRatioY);
		Dimension newSize = canEnlarge(newWidth, newHeight);
		Rectangle[] clientArea = new Rectangle[1];
		Display.getDefault().syncExec(() -> {
			ImageWindow window = imp.getWindow();
			clientArea[0] = window.parentComposite.getClientArea();
		});
		// Rectangle clientArea = imp.getWindow().parentComposite.getClientArea();
		if(newSize != null) {
			setSize(newSize.width, newSize.height);
			imp.getWindow().scResizeEvent(newSize.width, newSize.height);
			if(newSize.width != newWidth || newSize.height != newHeight) {
				/*
				 * Changed for the SWT parent. If the next zoom level runs out of the max width
				 * we increase the size to the max of the parent!
				 */
				if(newSize.width != newWidth) {
					newSize = new Dimension(clientArea[0].width, newSize.height);
					setSize(newSize.width, newSize.height);
					imp.getWindow().scResizeEvent(newSize.width, newSize.height);
				}
				/*
				 * If the next zoom level runs out of the max height we increase the height to
				 * the max of the parent!
				 */
				else {
					/* Changed for the SWT parent. Resize to max parent! */
					newSize = new Dimension(newSize.width, clientArea[0].height);
					setSize(newSize.width, newSize.height);
					imp.getWindow().scResizeEvent(newSize.width, newSize.height);
				}
				adjustSourceRect(newMag, zoomTargetOX, zoomTargetOY);
			} else {
				setMagnification(newMag);
			}
			Display.getDefault().syncExec(() -> {
				imp.getWindow().parentComposite.layout();
			});
		} else { // can't enlarge window. Maximize it!
			newSize = new Dimension(clientArea[0].width, clientArea[0].height);
			setSize(newSize.width, newSize.height);
			imp.getWindow().scResizeEvent(newSize.width, newSize.height);
			adjustSourceRect(newMag, zoomTargetOX, zoomTargetOY);
		}
		repaint();
	}

	/** Centers the viewable area on offscreen (image) coordinates x, y */
	void adjustSourceRect(double newMag, int x, int y) {

		int w = (int)Math.round(dstWidth / newMag / aspectRatioX);
		if(w * newMag < dstWidth)
			w++;
		int h = (int)Math.round(dstHeight / newMag / aspectRatioY);
		if(h * newMag < dstHeight)
			h++;
		Rectangle r = new Rectangle(x - w / 2, y - h / 2, w, h);
		if(r.x < 0)
			r.x = 0;
		if(r.y < 0)
			r.y = 0;
		if(r.x + w > imageWidth)
			r.x = imageWidth - w;
		if(r.y + h > imageHeight)
			r.y = imageHeight - h;
		srcRect = r;
		setMagnification(newMag);
	}

	/**
	 * Returns the size to which the window can be enlarged, or null if it can't be
	 * enlarged. <code>newWidth, newHeight</code> is the size needed for showing the
	 * full image at the magnification needed
	 */
	protected Dimension canEnlarge(int newWidth, int newHeight) {

		if(IJ.altKeyDown())
			return null;
		/*
		 * ImageWindow win = imp.getWindow(); if (win==null) return null; Rectangle r1 =
		 * imageWindowSwt.sComp.getBounds(); Insets insets = win.getInsets(); Point loc
		 * = getLocation(); if (loc.x>insets.left+5 || loc.y>insets.top+5) { r1.width =
		 * newWidth+insets.left+insets.right+ImageWindow.HGAP*2; r1.height =
		 * newHeight+insets.top+insets.bottom+ImageWindow.VGAP*2+win.getSliderHeight();
		 * } else { r1.width = r1.width - dstWidth + newWidth; r1.height = r1.height -
		 * dstHeight + newHeight; } Rectangle max = new Rectangle(0,0,500,500); boolean
		 * fitsHorizontally = r1.x+r1.width<max.x+max.width; boolean fitsVertically =
		 * r1.y+r1.height<max.y+max.height; if (fitsHorizontally && fitsVertically)
		 * return new Dimension(newWidth, newHeight); else if (fitsVertically &&
		 * newHeight<dstWidth) return new Dimension(dstWidth, newHeight); else if
		 * (fitsHorizontally && newWidth<dstHeight) return new Dimension(newWidth,
		 * dstHeight); else return null;
		 */
		Rectangle[] max = new Rectangle[1];
		Display.getDefault().syncExec(() -> {
			ImageWindow window = imp.getWindow();
			max[0] = window.parentComposite.getClientArea();
		});
		// Rectangle max = Display.getDefault().getPrimaryMonitor().getBounds();
		// Rectangle max =SWTUtils.toSwtRectangle( GUI.getMaxWindowBounds(new
		// JFrame()));
		// Rectangle r1 = getBounds();
		// System.out.println("Rectangle:" + newWidth + " " + newHeight + " Max
		// Rectangle: " + max.width + " " + max.height
		// + " Current ImageCanvas: " + r1.width + " " + r1.height);
		// r1.width = newWidth;
		// r1.height = newHeight;
		// System.out.println("ImageCanvas: "+r1);
		// System.out.println(newWidth+" "+ newHeight);
		/*
		 * boolean fitsHorizontally = newWidth <= max.width; boolean fitsVertically =
		 * newHeight <= max.height; if (fitsHorizontally && fitsVertically) { return new
		 * Dimension(newWidth, newHeight); } else return null;
		 */
		boolean fitsHorizontally = newWidth <= max[0].width;
		boolean fitsVertically = newHeight <= max[0].height;
		if(fitsHorizontally && fitsVertically)
			return new Dimension(newWidth, newHeight);
		if(fitsVertically)
			return new Dimension(dstWidth, newHeight);
		else if(fitsHorizontally)
			return new Dimension(newWidth, dstHeight);
		else
			return null;
	}

	/**
	 * Zooms out by making the source rectangle (srcRect) larger and centering it on
	 * (x,y). If we can't make it larger, then make the window smaller. Note that sx
	 * and sy are screen coordinates.
	 */
	public void zoomOut(int sx, int sy) {

		/* Anisotropic view (plot view): enlarge the source rectangle only! */
		if(fitToParent) {
			zoomOutFitToParent(sx, sy);
			return;
		}
		if(magnification <= zoomLevels[0])
			return;
		boolean mouseMoved = sqr(sx - lastZoomSX) + sqr(sy - lastZoomSY) > MAX_MOUSEMOVE_ZOOM * MAX_MOUSEMOVE_ZOOM;
		lastZoomSX = sx;
		lastZoomSY = sy;
		if(mouseMoved || zoomTargetOX < 0) {
			boolean cursorInside = sx >= 0 && sy >= 0 && sx < dstWidth && sy < dstHeight;
			zoomTargetOX = offScreenX(cursorInside ? sx : dstWidth / 2); // where to zoom, offscreen (image) coordinates
			zoomTargetOY = offScreenY(cursorInside ? sy : dstHeight / 2);
		}
		double oldMag = magnification;
		double newMag = getLowerZoomLevel(magnification);
		double srcRatio = (double)srcRect.width / srcRect.height;
		double imageRatio = (double)imageWidth / imageHeight;
		double initialMag = getMagnification();
		if(Math.abs(srcRatio - imageRatio) > 0.05) {
			double scale = oldMag / newMag;
			int newSrcWidth = (int)Math.round(srcRect.width * scale);
			int newSrcHeight = (int)Math.round(srcRect.height * scale);
			if(newSrcWidth > imageWidth)
				newSrcWidth = imageWidth;
			if(newSrcHeight > imageHeight)
				newSrcHeight = imageHeight;
			int newSrcX = srcRect.x - (newSrcWidth - srcRect.width) / 2;
			int newSrcY = srcRect.y - (newSrcHeight - srcRect.height) / 2;
			if(newSrcX + newSrcWidth > imageWidth)
				newSrcX = imageWidth - newSrcWidth;
			if(newSrcY + newSrcHeight > imageHeight)
				newSrcY = imageHeight - newSrcHeight;
			if(newSrcX < 0)
				newSrcX = 0;
			if(newSrcY < 0)
				newSrcY = 0;
			srcRect = new Rectangle(newSrcX, newSrcY, newSrcWidth, newSrcHeight);
			int newDstWidth = (int)(srcRect.width * newMag);
			int newDstHeight = (int)(srcRect.height * newMag);
			setMagnification(newMag);
			setMaxBounds();
			if(newDstWidth < dstWidth || newDstHeight < dstHeight) {
				setSize(newDstWidth, newDstHeight);
				imp.getWindow().scResizeEvent(newDstWidth, newDstHeight);
				// imp.getWindow().pack();
				// imageWindowSwt.sComp.layout();
			} else
				/* SWT redraw! */
				repaint();
			// redraw();
			Display.getDefault().syncExec(() -> {
				imp.getWindow().parentComposite.layout();
			});
			return;
		}
		if(imageWidth * newMag > dstWidth) {
			int w = (int)Math.round(dstWidth / newMag);
			if(w * newMag < dstWidth)
				w++;
			int h = (int)Math.round(dstHeight / newMag);
			if(h * newMag < dstHeight)
				h++;
			Rectangle r = new Rectangle(zoomTargetOX - w / 2, zoomTargetOY - h / 2, w, h);
			if(r.x < 0)
				r.x = 0;
			if(r.y < 0)
				r.y = 0;
			if(r.x + w > imageWidth)
				r.x = imageWidth - w;
			if(r.y + h > imageHeight)
				r.y = imageHeight - h;
			srcRect = r;
			setMagnification(newMag);
		} else {
			srcRect = new Rectangle(0, 0, imageWidth, imageHeight);
			setSize((int)(imageWidth * newMag), (int)(imageHeight * newMag));
			imp.getWindow().scResizeEvent((int)(imageWidth * newMag), (int)(imageHeight * newMag));
			setMagnification(newMag);
			// getParent().layout();
			// imp.getWindow().pack();
		}
		setMaxBounds();
		// repaint();
		/* SWT redraw! */
		repaint();
		// redraw();
	}

	/**
	 * Zooms out in the anisotropic view (plot view, see {@link #isFitToParent()}). The canvas
	 * keeps the size of its parent and the source rectangle is stretched to it, so only the
	 * source rectangle is enlarged (centered on the zoom target) until the whole image is
	 * displayed. Note that sx and sy are screen coordinates.
	 */
	private void zoomOutFitToParent(int sx, int sy) {

		if(srcRect.width >= imageWidth && srcRect.height >= imageHeight)
			return;
		boolean mouseMoved = sqr(sx - lastZoomSX) + sqr(sy - lastZoomSY) > MAX_MOUSEMOVE_ZOOM * MAX_MOUSEMOVE_ZOOM;
		lastZoomSX = sx;
		lastZoomSY = sy;
		if(mouseMoved || zoomTargetOX < 0) {
			boolean cursorInside = sx >= 0 && sy >= 0 && sx < dstWidth && sy < dstHeight;
			zoomTargetOX = offScreenX(cursorInside ? sx : dstWidth / 2);
			zoomTargetOY = offScreenY(cursorInside ? sy : dstHeight / 2);
		}
		double oldMag = magnification;
		double newMag = getLowerZoomLevel(oldMag);
		double scale = newMag < oldMag ? oldMag / newMag : 2.0;
		int newSrcWidth = Math.min(imageWidth, (int)Math.round(srcRect.width * scale));
		int newSrcHeight = Math.min(imageHeight, (int)Math.round(srcRect.height * scale));
		int newSrcX = zoomTargetOX - newSrcWidth / 2;
		int newSrcY = zoomTargetOY - newSrcHeight / 2;
		if(newSrcX + newSrcWidth > imageWidth)
			newSrcX = imageWidth - newSrcWidth;
		if(newSrcY + newSrcHeight > imageHeight)
			newSrcY = imageHeight - newSrcHeight;
		if(newSrcX < 0)
			newSrcX = 0;
		if(newSrcY < 0)
			newSrcY = 0;
		srcRect = new Rectangle(newSrcX, newSrcY, newSrcWidth, newSrcHeight);
		setMagnification(newMag);
		/* The aspect ratio depends on the source rectangle and the magnification! */
		calculateAspectRatio();
		setMaxBounds();
		repaint();
	}

	int sqr(int x) {

		return x * x;
	}

	/** Implements the Image/Zoom/Original Scale command. */
	public void unzoom() {

		/*
		 * Changed for SWT: the window (or the embedding composite) is not resized, the image is
		 * shown as it was opened - the whole image fitted into the window (see ImageWindow)!
		 */
		fitToWindow();
		setMaxBounds();
	}

	/** Implements the Image/Zoom/View 100% command. */
	public void zoom100Percent() {

		if(magnification == 1.0)
			return;
		/* Starts from the original (fitted) scale! */
		unzoom();
		if(magnification == 1.0)
			return;
		if(magnification < 1.0) {
			while(magnification < 1.0)
				zoomIn(imageWidth / 2, imageHeight / 2);
		} else if(magnification > 1.0) {
			while(magnification > 1.0)
				zoomOut(imageWidth / 2, imageHeight / 2);
		} else
			return;
		int x = xMouse, y = yMouse;
		if(mouseExited) {
			x = imageWidth / 2;
			y = imageHeight / 2;
		}
		int sx = screenX(x);
		int sy = screenY(y);
		adjustSourceRect(1.0, sx, sy);
		/* SWT redraw! */
		repaint();
		// redraw();
	}

	protected void scroll(int sx, int sy) {

		int ox = xSrcStart + (int)(sx / magnification); // convert to offscreen coordinates
		int oy = ySrcStart + (int)(sy / magnification);
		int newx = xSrcStart + (xMouseStart - ox);
		int newy = ySrcStart + (yMouseStart - oy);
		if(newx < 0)
			newx = 0;
		if(newy < 0)
			newy = 0;
		if((newx + srcRect.width) > imageWidth)
			newx = imageWidth - srcRect.width;
		if((newy + srcRect.height) > imageHeight)
			newy = imageHeight - srcRect.height;
		srcRect.x = newx;
		srcRect.y = newy;
		imp.draw();
		Thread.yield();
	}

	Color getColor(int index) {

		IndexColorModel cm = (IndexColorModel)imp.getProcessor().getColorModel();
		return new Color(cm.getRGB(index));
	}

	/**
	 * Sets the foreground drawing color (or background color if 'setBackground' is
	 * true) to the color of the pixel at (ox,oy).
	 */
	public void setDrawingColor(int ox, int oy, boolean setBackground) {

		int type = imp.getType();
		int[] v = imp.getPixel(ox, oy);
		switch(type) {
			case ImagePlus.GRAY8: {
				if(setBackground)
					setBackgroundColor(getColor(v[0]));
				else
					setForegroundColor(getColor(v[0]));
				break;
			}
			case ImagePlus.GRAY16:
			case ImagePlus.GRAY32:
			case ImagePlus.GRAY64: {
				double min = imp.getProcessor().getMin();
				double max = imp.getProcessor().getMax();
				double value;
				if(type == ImagePlus.GRAY32)
					value = Float.intBitsToFloat(v[0]);
				else if(type == ImagePlus.GRAY64)
					value = imp.getProcessor().getPixelValue(ox, oy);
				else
					value = v[0];
				int index = (int)(255.0 * ((value - min) / (max - min)));
				if(index < 0)
					index = 0;
				if(index > 255)
					index = 255;
				if(setBackground)
					setBackgroundColor(getColor(index));
				else
					setForegroundColor(getColor(index));
				break;
			}
		}
		Color c;
		if(setBackground)
			c = Toolbar.getBackgroundColor();
		else {
			c = Toolbar.getForegroundColor();
			imp.setColor(c);
		}
		IJ.showStatus("(" + c.getRed() + ", " + c.getGreen() + ", " + c.getBlue() + ")");
	}

	private void setForegroundColor(Color c) {

		Toolbar.setForegroundColor(c);
		if(IJ.recording())
			Recorder.record("setForegroundColor", c.getRed(), c.getGreen(), c.getBlue());
	}

	private void setBackgroundColor(Color c) {

		Toolbar.setBackgroundColor(c);
		if(IJ.recording())
			Recorder.record("setBackgroundColor", c.getRed(), c.getGreen(), c.getBlue());
	}

	@Override
	public void mouseScrolled(MouseEvent e) {

		/* MouseWheel ported to SWT! */
		int rotation = e.count;
		int amount = e.count;
		amount = (int)Math.ceil(amount / 3.0f);
		// int rotation = e.getWheelRotation();
		// int amount = e.getScrollAmount();
		boolean ctrl = (e.stateMask & SWT.CONTROL) != 0;
		if(fitToParent) {
			return;
		}
		if(amount < 1)
			amount = 1;
		if(rotation == 0)
			return;
		int width = imp.getWidth();
		int height = imp.getHeight();
		// Rectangle srcRect = getSrcRect();
		int xstart = srcRect.x;
		int ystart = srcRect.y;
		if((ctrl || IJ.shiftKeyDown()) && this != null) {
			java.awt.Point pLoc = getCursorLoc();
			Point loc = new org.eclipse.swt.graphics.Point(pLoc.x, pLoc.y);
			int x = screenX(loc.x);
			int y = screenY(loc.y);
			if(rotation < 0)
				zoomIn(x, y);
			else
				zoomOut(x, y);
			return;
		} else if(IJ.spaceBarDown() || srcRect.height == height) {
			srcRect.x += rotation * amount * Math.max(width / 200, 1);
			if(srcRect.x < 0)
				srcRect.x = 0;
			if(srcRect.x + srcRect.width > width)
				srcRect.x = width - srcRect.width;
		} else {
			srcRect.y += rotation * amount * Math.max(height / 200, 1);
			if(srcRect.y < 0)
				srcRect.y = 0;
			if(srcRect.y + srcRect.height > height)
				srcRect.y = height - srcRect.height;
		}
		if(srcRect.x != xstart || srcRect.y != ystart)
			redraw();
	}

	@Override
	public void mouseDoubleClick(MouseEvent arg0) {

	}

	@Override
	public void mouseDown(MouseEvent e) {

		/* Converting SWT to AWT MouseEvents! */
		isClicked = true;
		flags = SwtToAwtLegacy.fromSwtMouseEvent(e);
		// System.out.println(flags);
		java.awt.event.MouseEvent evt = SWTUtils.toAwtMouseEvent(e);
		calculateAspectRatio();
		startX = toViewX(e.x);
		startY = toViewY(e.y);
		/* The navigator: moves the view (no tool) */
		if(e.button == 1 && navigatorBounds != null && navigatorBounds.contains(e.x, e.y)) {
			navigating = true;
			navigateTo(e.x, e.y);
			return;
		}
		// System.out.println(flags);
		/* ImageJ starts here (mousePressed)! */
		showCursorStatus = true;
		int toolID = Toolbar.getToolId();
		ImageWindow win = imp.getWindow();
		if(win != null && win.running2 && toolID != Toolbar.MAGNIFIER) {
			if(win instanceof StackWindow)
				((StackWindow)win).setAnimate(false);
			else
				win.running2 = false;
			return;
		}
		// int x = e.getX();
		// int y = e.getY();
		/* Using SWT! */
		calculateAspectRatio();
		int x = toViewX(e.x);
		int y = toViewY(e.y);
		// if ((e.stateMask & SWT.SHIFT) != 0 && e.button == 1)
		// flags = e.getModifiers();
		// if (toolID != Toolbar.MAGNIFIER
		// && (e.isPopupTrigger() || (!IJ.isMacintosh() && (flags & Event.META_MASK) !=
		// 0))) {
		/* Using SWT! */
		if(toolID != Toolbar.MAGNIFIER && (e.button == 3 || (!IJ.isMacintosh() && (flags & SWT.COMMAND) != 0))) {
			handlePopupMenu(e);
			return;
		}
		int ox = offScreenX(x);
		int oy = offScreenY(y);
		xMouse = ox;
		yMouse = oy;
		if(IJ.spaceBarDown()) {
			// temporarily switch to "hand" tool of space bar down
			setupScroll(ox, oy);
			return;
		}
		if(overOverlayLabel && (imp.getOverlay() != null || showAllOverlay != null)) {
			if(activateOverlayRoi(ox, oy))
				return;
		}
		if((System.currentTimeMillis() - mousePressedTime) < 300L && !drawingTool()) {
			if(activateOverlayRoi(ox, oy))
				return;
		}
		mousePressedX = ox;
		mousePressedY = oy;
		mousePressedTime = System.currentTimeMillis();
		PlugInTool tool = Toolbar.getPlugInTool();
		if(tool != null) {
			tool.mouseDown(imp, e);
			if(evt.isConsumed())
				return;
		}
		if(customRoi && imp.getOverlay() != null)
			return;
		if(toolID >= Toolbar.CUSTOM1) {
			if(tool != null && "Arrow Tool".equals(tool.getToolName()))
				handleRoiMouseDown(e);
			else
				Toolbar.getInstance().runMacroTool(toolID);
			return;
		}
		final Roi roi1 = imp.getRoi();
		/* Convert to SWT Rectangle */
		Rectangle rec = null;
		if(roi1 != null) {
			java.awt.Rectangle bounds = roi1.getBounds();
			rec = SWTUtils.toSwtRectangle(bounds);
		}
		final int size1 = roi1 != null ? roi1.size() : 0;
		final Rectangle r1 = roi1 != null ? rec : null;
		switch(toolID) {
			case Toolbar.MAGNIFIER:
				if(IJ.shiftKeyDown())
					zoomToSelection(ox, oy);
				else if((e.stateMask & (SWT.ALT | SWT.ALT | SWT.CTRL)) != 0) {
					zoomOut(x, y);
					if(getMagnification() < 1.0) {
						// imp.repaintWindow();
					}
				} else {
					zoomIn(x, y);
					if(getMagnification() <= 1.0) {
						// imp.repaintWindow();
					}
				}
				break;
			case Toolbar.HAND:
				setupScroll(ox, oy);
				break;
			case Toolbar.DROPPER:
				setDrawingColor(ox, oy, IJ.altKeyDown());
				break;
			case Toolbar.WAND:
				double tolerance = WandToolOptions.getTolerance();
				Roi roi = imp.getRoi();
				if(roi != null && (tolerance == 0.0 || imp.isThreshold()) && roi.contains(ox, oy)) {
					/* Convert to SWT Rectangle */
					Rectangle r = SWTUtils.toSwtRectangle(roi.getBounds());
					// Rectangle r = roi.getBounds();
					if(r.width == imageWidth && r.height == imageHeight)
						imp.deleteRoi();
					else if(!evt.isAltDown()) {
						handleRoiMouseDown(e);
						return;
					}
				}
				if(roi != null) {
					int handle = roi.isHandle(x, y);
					if(handle >= 0) {
						roi.mouseDownInHandle(handle, x, y);
						return;
					}
				}
				if(!imp.okToDeleteRoi())
					break;
				setRoiModState(evt, roi, -1);
				String mode = WandToolOptions.getMode();
				if(Prefs.smoothWand)
					mode = mode + " smooth";
				int npoints = IJ.doWand(imp, ox, oy, tolerance, mode);
				if(IJ.recording() && npoints > 0) {
					if(Recorder.scriptMode())
						Recorder.recordCall("IJ.doWand(imp, " + ox + ", " + oy + ", " + tolerance + ", \"" + mode + "\");");
					else {
						if(tolerance == 0.0 && mode.equals("Legacy"))
							Recorder.record("doWand", ox, oy);
						else
							Recorder.recordString("doWand(" + ox + ", " + oy + ", " + tolerance + ", \"" + mode + "\");\n");
					}
				}
				break;
			case Toolbar.OVAL:
				if(Toolbar.getBrushSize() > 0)
					new RoiBrush();
				else
					handleRoiMouseDown(e);
				break;
			default: // selection tool
				handleRoiMouseDown(e);
		}
		if(longClickDelay > 0) {
			if(pressTimer == null)
				pressTimer = new java.util.Timer();
			final Point cursorLoc = getCursorLocSwt();
			pressTimer.schedule(new TimerTask() {

				public void run() {

					if(pressTimer != null) {
						pressTimer.cancel();
						pressTimer = null;
					}
					Roi roi2 = imp.getRoi();
					int size2 = roi2 != null ? roi2.size() : 0;
					java.awt.Rectangle r2 = roi2 != null ? roi2.getBounds() : null;
					boolean empty = r2 != null && r2.width == 0 && r2.height == 0;
					int state = roi2 != null ? roi2.getState() : -1;
					boolean unchanged = state != Roi.MOVING_HANDLE && r1 != null && r2 != null && r2.x == r1.x && r2.y == r1.y && r2.width == r1.width && r2.height == r1.height && size2 == size1 && !(size2 > 1 && state == Roi.CONSTRUCTING);
					boolean cursorMoved = !getCursorLoc().equals(cursorLoc);
					if((roi1 == null && (size2 <= 1 || empty)) || unchanged) {
						if(roi1 == null)
							imp.deleteRoi();
						if(!cursorMoved && Toolbar.getToolId() != Toolbar.HAND)
							handlePopupMenu(e);
					}
				}
			}, longClickDelay);
		}
		// redraw();
	}

	private boolean drawingTool() {

		int id = Toolbar.getToolId();
		return id == Toolbar.POLYLINE || id == Toolbar.FREELINE || id >= Toolbar.CUSTOM1;
	}

	void zoomToSelection(int x, int y) {

		IJ.setKeyUp(IJ.ALL_KEYS);
		String macro = "args = split(getArgument);\n" + "x1=parseInt(args[0]); y1=parseInt(args[1]); flags=20;\n" + "while (flags&20!=0) {\n" + "getCursorLoc(x2, y2, z, flags);\n" + "if (x2>=x1) x=x1; else x=x2;\n" + "if (y2>=y1) y=y1; else y=y2;\n" + "makeRectangle(x, y, abs(x2-x1), abs(y2-y1));\n" + "wait(10);\n" + "}\n" + "run('To Selection');\n";
		new MacroRunner(macro, x + " " + y);
	}

	protected void setupScroll(int ox, int oy) {

		xMouseStart = ox;
		yMouseStart = oy;
		xSrcStart = srcRect.x;
		ySrcStart = srcRect.y;
	}

	protected void handlePopupMenu(MouseEvent e) {

		/* Converting SWT to AWT MouseEvents! */
		// java.awt.event.MouseEvent evt = SWTUtils.toAwtMouseEvent(e);
		if(disablePopupMenu)
			return;
		// if (IJ.debugMode)
		// IJ.log("show popup: " + (e.isPopupTrigger() ? "true" : "false"));
		// int sx = e.getX();
		// int sy = e.getY();
		calculateAspectRatio();
		int sx = toViewX(e.x);
		int sy = toViewY(e.y);
		// int sx = e.x;
		// int sy = e.y;
		int ox = offScreenX(sx);
		int oy = offScreenY(sy);
		Roi roi = imp.getRoi();
		if(roi != null && roi.getType() == Roi.COMPOSITE && Toolbar.getToolId() == Toolbar.OVAL && Toolbar.getBrushSize() > 0)
			return; // selection brush tool
		if(roi != null && (roi.getType() == Roi.POLYGON || roi.getType() == Roi.POLYLINE || roi.getType() == Roi.ANGLE) && roi.getState() == roi.CONSTRUCTING) {
			roi.handleMouseUp(sx, sy); // simulate double-click to finalize
			roi.handleMouseUp(sx, sy); // polygon or polyline selection
			return;
		}
		if(roi != null && !(((e.stateMask & SWT.ALT) == SWT.ALT) || (e.stateMask & SWT.SHIFT) == SWT.SHIFT)) {
			// if(roi != null && !(evt.isAltDown() || evt.isShiftDown())) { // show ROI
			// popup?
			if(roi.contains(ox, oy)) {
				if(roiPopupMenu == null)
					addRoiPopupMenu();
				if(IJ.isMacOSX())
					// IJ.wait(10);
					roiPopupMenu.setVisible(true);
				return;
				/* Must be changed for SWT! */
				// roiPopupMenu.show(this, sx, sy);
				/*
				 * ImageJ instance = IJ.getInstance(); ImageJContextMenuAction
				 * imageContextMenuAction = instance.getImageContextMenuAction();
				 * imageContextMenuAction.swtPopupMenu(e, roiPopupMenu, this); return;
				 */
			}
		}
		/* If embedded we create a custom menu! */
		if(ImageJ.SWT_MODE == 1) {
			ImageJ ij = IJ.getInstance();
			if(ij == null)
				return;
			if(embeddedPopupMenu != null && embeddedPopupMenu.isDisposed() == false) {
				embeddedPopupMenu.dispose();
			}
			embeddedPopupMenu = new org.eclipse.swt.widgets.Menu(this.getShell(), SWT.POP_UP);
			new ExtendedPopupMenu(embeddedPopupMenu, this);
			// GUI.scalePopupMenu(roiPopupMenu);
			if(embeddedPopupMenu != null && embeddedPopupMenu.isDisposed() == false) {
				embeddedPopupMenu.setVisible(true);
			}
			/* Must be changed for SWT! */
			if(IJ.isMacOSX() == false)
				setMenu(roiPopupMenu);
			return;
		} else {
			org.eclipse.swt.widgets.Menu popup = Menus.getPopupMenu();
			// Must be changed for SWT!
			if(popup != null) {
				popup.setVisible(true);
			}
		}
	}

	@Override
	public void mouseExit(MouseEvent e) {

		/* Converting SWT to AWT MouseEvents! */
		// java.awt.event.MouseEvent evt = SWTUtils.toAwtMouseEvent(e);
		java.awt.event.MouseEvent evt = SWTUtils.toAwtMouseEvent(e);
		flags = SwtToAwtLegacy.fromSwtMouseEvent(e);
		PlugInTool tool = Toolbar.getPlugInTool();
		if(tool != null) {
			tool.mouseExit(imp, e);
			if(evt.isConsumed())
				return;
		}
		ImageWindow win = imp.getWindow();
		if(win != null)
			setCursor(defaultCursor);
		IJ.showStatus("");
		mouseExited = true;
		// For the SWT on canvas tooltip if enabled!
		win.mouseExited();
		// redraw();
	}

	@Override
	public void mouseHover(MouseEvent e) {

	}

	/* In SWT not available. Implemented here from mouse move with Button detection)! */
	public void mouseDragged(MouseEvent e) {

		/* AWT dragging using deprecated flag value! */
		flags = SwtToAwtLegacy.fromSwtMouseEvent(e);
		/* Using SWT! */
		// java.awt.event.MouseEvent evt = SWTUtils.toAwtMouseEvent(e);
		java.awt.event.MouseEvent evt = SWTUtils.toAwtMouseEvent(e);
		calculateAspectRatio();
		int x = toViewX(e.x);
		int y = toViewY(e.y);
		xMouse = offScreenX(x);
		yMouse = offScreenY(y);
		mousePressedX = mousePressedY = -1;
		if(flags == 0) // workaround for Mac OS 9 bug with deprecated AWT flag.
			flags = java.awt.event.MouseEvent.BUTTON1_MASK;
		if(Toolbar.getToolId() == Toolbar.HAND || IJ.spaceBarDown())
			scroll(x, y);
		else {
			PlugInTool tool = Toolbar.getPlugInTool();
			if(tool != null) {
				tool.mouseDragged(imp, e);
				if(evt.isConsumed())
					return;
			}
			IJ.setInputEvent(evt);
			Roi roi = imp.getRoi();
			if(roi != null)
				roi.handleMouseDrag(x, y, 0);
		}
		// redraw();
	}

	protected void handleRoiMouseDown(MouseEvent e) {
		// int sx = e.getX();
		// int sy = e.getY();

		/* Converting SWT to AWT MouseEvents! */
		java.awt.event.MouseEvent evt = SWTUtils.toAwtMouseEvent(e);
		calculateAspectRatio();
		int sx = toViewX(e.x);
		int sy = toViewY(e.y);
		int ox = offScreenX(sx);
		int oy = offScreenY(sy);
		Roi roi = imp.getRoi();
		int tool = Toolbar.getToolId();
		int handle = roi != null ? roi.isHandle(sx, sy) : -1;
		boolean multiPointMode = roi != null && (roi instanceof PointRoi) && handle == -1 && tool == Toolbar.POINT && Toolbar.getMultiPointMode();
		if(multiPointMode) {
			double oxd = roi.offScreenXD(sx);
			double oyd = roi.offScreenYD(sy);
			if(evt.isShiftDown() && !IJ.isMacro()) {
				FloatPolygon points = roi.getFloatPolygon();
				if(points.npoints > 0) {
					double x0 = points.xpoints[0];
					double y0 = points.ypoints[0];
					double slope = Math.abs((oxd - x0) / (oyd - y0));
					if(slope >= 1.0)
						oyd = points.ypoints[0];
					else
						oxd = points.xpoints[0];
				}
			}
			((PointRoi)roi).addUserPoint(imp, oxd, oyd);
			imp.setRoi(roi);
			return;
		}
		if(roi != null && (roi instanceof PointRoi)) {
			int npoints = ((PolygonRoi)roi).getNCoordinates();
			if(npoints > 1 && handle == -1 && !IJ.altKeyDown() && !(tool == Toolbar.POINT && !Toolbar.getMultiPointMode() && IJ.shiftKeyDown())) {
				String msg = "Type shift-a (Edit>Selection>Select None) to delete\npoints. Use multi-point tool to add points.";
				GenericDialog gd = new GenericDialog("Point Selection");
				gd.addMessage(msg);
				gd.addHelp(PointToolOptions.help);
				gd.hideCancelButton();
				gd.showDialog();
				return;
			}
		}
		setRoiModState(evt, roi, handle);
		if(roi != null) {
			if(handle >= 0) {
				roi.mouseDownInHandle(handle, sx, sy);
				return;
			}
			/* Convert to SWT Rectangle */
			Rectangle rec = SWTUtils.toSwtRectangle(roi.getBounds());
			Rectangle r = rec;
			int type = roi.getType();
			if(type == Roi.RECTANGLE && r.width == imp.getWidth() && r.height == imp.getHeight() && roi.getPasteMode() == Roi.NOT_PASTING && !(roi instanceof ImageRoi)) {
				imp.deleteRoi();
				return;
			}
			if(roi.contains(ox, oy)) {
				if(roi.modState == Roi.NO_MODS)
					roi.handleMouseDown(sx, sy);
				else {
					imp.deleteRoi();
					imp.createNewRoi(sx, sy);
				}
				return;
			}
			boolean segmentedTool = tool == Toolbar.POLYGON || tool == Toolbar.POLYLINE || tool == Toolbar.ANGLE;
			if(segmentedTool && (type == Roi.POLYGON || type == Roi.POLYLINE || type == Roi.ANGLE) && roi.getState() == roi.CONSTRUCTING)
				return;
			if(segmentedTool && !(IJ.shiftKeyDown() || IJ.altKeyDown())) {
				imp.deleteRoi();
				return;
			}
		}
		imp.createNewRoi(sx, sy);
	}

	void setRoiModState(java.awt.event.MouseEvent evt, Roi roi, int handle) {

		if(roi == null || (handle >= 0 && roi.modState == Roi.NO_MODS))
			return;
		if(roi.state == Roi.CONSTRUCTING)
			return;
		int tool = Toolbar.getToolId();
		if(tool > Toolbar.FREEROI && tool != Toolbar.WAND && tool != Toolbar.POINT) {
			roi.modState = Roi.NO_MODS;
			return;
		}
		if(evt.isShiftDown())
			roi.modState = Roi.ADD_TO_ROI;
		else if(evt.isAltDown())
			roi.modState = Roi.SUBTRACT_FROM_ROI;
		else
			roi.modState = Roi.NO_MODS;
	}

	/** Disable/enable popup menu. */
	public void disablePopupMenu(boolean status) {

		disablePopupMenu = status;
	}

	public void setShowAllList(Overlay showAllList) {

		this.showAllOverlay = showAllList;
		labelRects = null;
	}

	public Overlay getShowAllList() {

		return showAllOverlay;
	}

	/** Obsolete */
	public void setShowAllROIs(boolean showAllROIs) {

		RoiManager rm = RoiManager.getInstance();
		if(rm != null)
			rm.runCommand(showAllROIs ? "show all" : "show none");
	}

	/** Obsolete */
	public boolean getShowAllROIs() {

		return getShowAllList() != null;
	}

	/** Obsolete */
	public static Color getShowAllColor() {

		if(showAllColor != null && showAllColor.getRGB() == 0xff80ffff)
			showAllColor = Color.cyan;
		return showAllColor;
	}

	/** Obsolete */
	public static void setShowAllColor(Color c) {

		if(c == null)
			return;
		showAllColor = c;
		labelColor = null;
	}

	/** Experimental - Disabled for SWT at the moment! */
	public static void setCursor(java.awt.Cursor cursor, int type) {

		// crosshairCursor = cursor;
	}

	/** To SWT cursor! */
	public void setCursor(Cursor cursor) {

		switch(cursor.getType()) {
			case Cursor.DEFAULT_CURSOR:
				setCursor(defaultCursor);
				break;
			case Cursor.HAND_CURSOR:
				setCursor(handCursor);
				break;
			case Cursor.MOVE_CURSOR:
				setCursor(moveCursor);
				break;
			case Cursor.CROSSHAIR_CURSOR:
				setCursor(crosshairCursor);
				break;
			default:
				setCursor(defaultCursor);
				break;
		}
		// crosshairCursor = cursor;
	}

	/** Use ImagePlus.setOverlay(ij.gui.Overlay). */
	public void setOverlay(Overlay overlay) {

		imp.setOverlay(overlay);
	}

	/** Use ImagePlus.getOverlay(). */
	public Overlay getOverlay() {

		return imp.getOverlay();
	}

	/**
	 * @deprecated replaced by ImagePlus.setOverlay(ij.gui.Overlay)
	 */
	public void setDisplayList(Vector list) {

		if(list != null) {
			Overlay list2 = new Overlay();
			list2.setVector(list);
			imp.setOverlay(list2);
		} else
			imp.setOverlay(null);
		Overlay overlay = imp.getOverlay();
		if(overlay != null)
			overlay.drawLabels(overlay.size() > 0 && overlay.get(0).getStrokeColor() == null);
		else
			customRoi = false;
		/* Changed for SWT! */
		// repaint();
		redraw();
	}

	/**
	 * @deprecated replaced by ImagePlus.setOverlay(Shape, Color, BasicStroke)
	 */
	public void setDisplayList(Shape shape, Color color, BasicStroke stroke) {

		imp.setOverlay(shape, color, stroke);
	}

	/**
	 * @deprecated replaced by ImagePlus.setOverlay(Roi, Color, int, Color)
	 */
	public void setDisplayList(Roi roi, Color color) {

		roi.setStrokeColor(color);
		Overlay list = new Overlay();
		list.add(roi);
		imp.setOverlay(list);
	}

	/**
	 * @deprecated replaced by ImagePlus.getOverlay()
	 */
	public Vector getDisplayList() {

		Overlay overlay = imp.getOverlay();
		if(overlay == null)
			return null;
		Vector displayList = new Vector();
		for(int i = 0; i < overlay.size(); i++)
			displayList.add(overlay.get(i));
		return displayList;
	}

	/**
	 * Allows plugins (e.g., Orthogonal_Views) to create a custom ROI using a
	 * display list.
	 */
	public void setCustomRoi(boolean customRoi) {

		this.customRoi = customRoi;
	}

	public boolean getCustomRoi() {

		return customRoi;
	}

	/**
	 * Called by IJ.showStatus() to prevent status bar text from being overwritten
	 * until the cursor moves at least 12 pixels.
	 */
	public void setShowCursorStatus(boolean status) {

		showCursorStatus = status;
		if(status == true)
			sx2 = sy2 = -1000;
		else {
			sx2 = screenX(xMouse);
			sy2 = screenY(yMouse);
		}
	}

	@Override
	/* SWT of mouseReleased and mouseClicked! */
	public void mouseUp(MouseEvent e) {

		/* Converting SWT to AWT MouseEvents! */
		/*
		 * For flags see:
		 * https://docs.oracle.com/javase%2F7%2Fdocs%2Fapi%2F%2F/constant-values.html#
		 * java.awt.event.MouseEvent.MOUSE_CLICKED
		 */
		if(navigating) {
			navigating = false;
			return;
		}
		java.awt.event.MouseEvent evt = SWTUtils.toAwtMouseEvent(e);
		/* mouseClicked implementation! */
		if(isClicked) {
			mouseClicked(e);
		}
		isClicked = false;
		calculateAspectRatio();
		endX = toViewX(e.x);
		endY = toViewY(e.y);
		/* ImageJ starts here! */
		if(pressTimer != null) {
			pressTimer.cancel();
			pressTimer = null;
		}
		// int ox = offScreenX(e.getX());
		// int oy = offScreenY(e.getY());
		/* SWT mouse events! */
		calculateAspectRatio();
		int ox = offScreenX(toViewX(e.x));
		int oy = offScreenY(toViewY(e.y));
		Overlay overlay = imp.getOverlay();
		if((overlay != null || showAllOverlay != null) && ox == mousePressedX && oy == mousePressedY) {
			boolean cmdDown = IJ.isMacOSX() && evt.isMetaDown();
			Roi roi = imp.getRoi();
			if(roi != null && roi.getBounds().width == 0)
				roi = null;
			if((evt.isAltDown() || evt.isControlDown() || cmdDown) && roi == null) {
				if(activateOverlayRoi(ox, oy))
					return;
			} else if((System.currentTimeMillis() - mousePressedTime) > 250L && !drawingTool()) { // long press
				if(activateOverlayRoi(ox, oy))
					return;
			}
		}
		PlugInTool tool = Toolbar.getPlugInTool();
		if(tool != null) {
			tool.mouseUp(imp, e);
			if(evt.isConsumed())
				return;
		}
		flags = SwtToAwtLegacy.fromSwtMouseEvent(e);
		/* We ,must use here the deprecated AWT flags for existing macros and plugins! */
		flags &= ~java.awt.event.MouseEvent.BUTTON1_MASK; // make sure button 1 bit is not set
		flags &= ~java.awt.event.MouseEvent.BUTTON2_MASK; // make sure button 2 bit is not set
		flags &= ~java.awt.event.MouseEvent.BUTTON3_MASK; // make sure button 3 bit is not set
		Roi roi = imp.getRoi();
		if(roi != null) {
			/* Convert to SWT Rectangle */
			Rectangle r = SWTUtils.toSwtRectangle(roi.getBounds());
			// Rectangle r = roi.getBounds();
			int type = roi.getType();
			if((r.width == 0 || r.height == 0) && !(type == Roi.POLYGON || type == Roi.POLYLINE || type == Roi.ANGLE || type == Roi.LINE) && !(roi instanceof TextRoi) && roi.getState() == roi.CONSTRUCTING && type != roi.POINT)
				imp.deleteRoi();
			else
				roi.handleMouseUp(evt.getX(), evt.getY());
		}
		// redraw();
	}

	private boolean activateOverlayRoi(int ox, int oy) {

		int currentImage = -1;
		int stackSize = imp.getStackSize();
		if(stackSize > 1)
			currentImage = imp.getCurrentSlice();
		int channel = 0, slice = 0, frame = 0;
		boolean hyperstack = imp.isHyperStack();
		if(hyperstack) {
			channel = imp.getChannel();
			slice = imp.getSlice();
			frame = imp.getFrame();
		}
		Overlay o = showAllOverlay;
		if(o == null)
			o = imp.getOverlay();
		if(o == null || !o.isSelectable())
			return false;
		boolean roiManagerShowAllMode = o == showAllOverlay && !Prefs.showAllSliceOnly;
		boolean labels = o.getDrawLabels();
		int sx = screenX(ox);
		int sy = screenY(oy);
		/*
		 * labelRects (populated by drawRoiLabel()) are stored in aspect-ratio-scaled screen
		 * coordinates (x = screenX(...) * aspectRatioX, etc.) - overOverlayLabel() above already
		 * re-applies that same scaling before testing a click against them; this method didn't,
		 * so clicking directly on a label to select its ROI in the ROI Manager silently missed
		 * whenever the aspect ratio wasn't 1:1.
		 */
		calculateAspectRatio();
		int labelSx = (int)(sx * aspectRatioX);
		int labelSy = (int)(sy * aspectRatioY);
		for(int i = o.size() - 1; i >= 0; i--) {
			Roi roi = o.get(i);
			if(roi == null)
				continue;
			boolean containsMousePoint = false;
			if(roi instanceof Line) { // grab line roi near its center
				double grabLineWidth = 1.1 + 5. / magnification;
				containsMousePoint = (((Line)roi).getFloatPolygon(grabLineWidth)).contains(ox, oy);
			} else
				containsMousePoint = roi.contains(ox, oy);
			if(containsMousePoint || (labels && labelRects != null && labelRects[i] != null && labelRects[i].contains(labelSx, labelSy))) {
				if(hyperstack && roi.getPosition() == 0) {
					int c = roi.getCPosition();
					int z = roi.getZPosition();
					int t = roi.getTPosition();
					if(!((c == 0 || c == channel) && (z == 0 || z == slice) && (t == 0 || t == frame) || roiManagerShowAllMode))
						continue;
				} else {
					int position = stackSize > 1 ? roi.getPosition() : 0;
					if(!(position == 0 || position == currentImage || roiManagerShowAllMode))
						continue;
				}
				if(!IJ.altKeyDown() && roi.getType() == Roi.COMPOSITE && roi.getBounds().width == imp.getWidth() && roi.getBounds().height == imp.getHeight())
					return false;
				// if (Toolbar.getToolId()==Toolbar.OVAL && Toolbar.getBrushSize()>0)
				// Toolbar.getInstance().setTool(Toolbar.RECTANGLE);
				roi.setImage(null);
				imp.setRoi(roi);
				roi.handleMouseDown(sx, sy);
				roiManagerSelect(roi, false);
				ResultsTable.selectRow(roi);
				return true;
			}
		}
		return false;
	}

	public boolean roiManagerSelect(Roi roi, boolean delete) {

		RoiManager rm = RoiManager.getInstance();
		if(rm == null)
			return false;
		int index = rm.getRoiIndex(roi);
		if(index < 0)
			return false;
		if(delete) {
			rm.select(imp, index);
			rm.runCommand("delete");
		} else
			rm.selectAndMakeVisible(imp, index);
		return true;
	}

	@Override
	public void mouseMove(MouseEvent e) {

		/* Converting SWT to AWT MouseEvents! */
		if(navigating) {
			if((e.stateMask & SWT.BUTTON1) != 0)
				navigateTo(e.x, e.y);
			else
				navigating = false;
			return;
		}
		java.awt.event.MouseEvent evt = SWTUtils.toAwtMouseEvent(e);
		flags = SwtToAwtLegacy.fromSwtMouseEvent(e);
		/* Detect mouse drag - Left Button pressed! */
		if((e.stateMask & SWT.BUTTON1) != 0) {
			calculateAspectRatio();
			endX = toViewX(e.x);
			endY = toViewY(e.y);
			mouseDragged(e);
			return;
		}
		calculateAspectRatio();
		int sx = toViewX(e.x);
		int sy = toViewY(e.y);
		int ox = offScreenX(sx);
		int oy = offScreenY(sy);
		xMouseD = offScreenXD(sx);
		yMouseD = offScreenYD(sy);
		// System.out.println(flags);
		setCursor(sx, sy, ox, oy);
		mousePressedX = mousePressedY = -1;
		IJ.setInputEvent(evt);
		PlugInTool tool = Toolbar.getPlugInTool();
		if(tool != null) {
			tool.mouseMove(imp, e);
			if(evt.isConsumed())
				return;
		}
		Roi roi = imp.getRoi();
		int type = roi != null ? roi.getType() : -1;
		if(type > 0 && (type == Roi.POLYGON || type == Roi.POLYLINE || type == Roi.ANGLE || type == Roi.LINE) && roi.getState() == roi.CONSTRUCTING)
			roi.mouseMoved(evt);
		else {
			if(ox < imageWidth && oy < imageHeight) {
				ImageWindow win = imp.getWindow();
				// Cursor must move at least 12 pixels before text
				// displayed using IJ.showStatus() is overwritten.
				if((sx - sx2) * (sx - sx2) + (sy - sy2) * (sy - sy2) > 144)
					showCursorStatus = true;
				if(win != null && showCursorStatus)
					win.mouseMoved(ox, oy);
			} else
				IJ.showStatus("");
		}
		// redraw();
	}

	@Override
	public void mouseEnter(MouseEvent e) {

		/* Converting SWT to AWT MouseEvents! */
		// java.awt.event.MouseEvent evt = SWTUtils.toAwtMouseEvent(e);
		// flags = 504;
		// java.awt.event.MouseEvent evt = SWTUtils.toAwtMouseEvent(e);
		flags = SwtToAwtLegacy.fromSwtMouseEvent(e);
		PlugInTool tool = Toolbar.getPlugInTool();
		if(tool != null)
			tool.mouseEnter(imp, e);
	}

	/* In SWT as mouseClicked used. Activated from MouseUp! */
	public void mouseClicked(MouseEvent e) {

		/* Converting SWT to AWT MouseEvents! */
		flags = SwtToAwtLegacy.fromSwtMouseEvent(e);
		// java.awt.event.MouseEvent evt = SWTUtils.toAwtMouseEvent(e);
		PlugInTool tool = Toolbar.getPlugInTool();
		if(tool != null)
			tool.mouseClicked(imp, e);
	}

	public void setScaleToFit(boolean scaleToFit) {

		this.scaleToFit = scaleToFit;
	}

	public boolean getScaleToFit() {

		return scaleToFit;
	}

	public boolean hideZoomIndicator(boolean hide) {

		boolean hidden = this.hideZoomIndicator;
		if(!(srcRect.width < imageWidth || srcRect.height < imageHeight))
			return hidden;
		this.hideZoomIndicator = hide;
		setPaintPending(true);
		// repaint();
		/* Changed for SWT! */
		redraw();
		long t0 = System.currentTimeMillis();
		while(getPaintPending() && (System.currentTimeMillis() - t0) < 500L)
			IJ.wait(10);
		return hidden;
	}

	public void repaintOverlay() {

		labelRects = null;
		// repaint();
		/* SWT paint! */
		if(ImageCanvas.this.isDisposed() == false)
			Display.getDefault().asyncExec(() -> {
				redraw();
			});
	}

	/**
	 * Sets the context menu long click delay in milliseconds (default is 1000). Set
	 * to 0 to disable long click triggering.
	 */
	public static void setLongClickDelay(int delay) {

		longClickDelay = delay;
	}

	/* SWT Popup! */
	void addRoiPopupMenu() {

		ImageJ ij = IJ.getInstance();
		if(ij == null)
			return;
		if(roiPopupMenu != null && roiPopupMenu.isDisposed() == false) {
			roiPopupMenu.dispose();
		}
		roiPopupMenu = new org.eclipse.swt.widgets.Menu(this.getShell(), SWT.POP_UP);
		// GUI.scalePopupMenu(roiPopupMenu);
		addPopupItem("ROI Properties... ", "Properties... ", roiPopupMenu, ij);
		addPopupItem("Roi Defaults...", null, roiPopupMenu, ij);
		addPopupItem("Add to Overlay", "Add Selection...", roiPopupMenu, ij);
		addPopupItem("Add to ROI Manager", "Add to Manager", roiPopupMenu, ij);
		addPopupItem("Duplicate...", null, roiPopupMenu, ij);
		addPopupItem("Fit Spline", null, roiPopupMenu, ij);
		addPopupItem("Create Mask", null, roiPopupMenu, ij);
		addPopupItem("Measure", null, roiPopupMenu, ij);
		/* Must be changed for SWT! */
		if(IJ.isMacOSX() == false)
			setMenu(roiPopupMenu);
	}

	private void addPopupItem(String label, String command, org.eclipse.swt.widgets.Menu pm, ImageJ ij) {

		org.eclipse.swt.widgets.MenuItem mi = new org.eclipse.swt.widgets.MenuItem(pm, SWT.PUSH);
		if(command != null) {
			// String actionCommand=(String)mi.getData("ActionCommand");
			mi.setData("ActionCommand", command);
		}
		mi.setText(label);
		mi.addSelectionListener(ij);
		// pm.add(mi);
	}

	/**
	 * Dispose the garbage here called from the dispose listener!
	 */
	public void dispose() {

		removeMouseListener(this);
		removeMouseWheelListener(this);
		removeMouseMoveListener(this);
		removePaintListener(this);
		removeMouseTrackListener(this);
		// removeDragDetectListener(this);
		defaultCursor.dispose();
		handCursor.dispose();
		moveCursor.dispose();
		crosshairCursor.dispose();
		if(img != null && !img.isDisposed()) {
			img.dispose();
		}
		if(cachedPasteSwtImage != null && !cachedPasteSwtImage.isDisposed()) {
			cachedPasteSwtImage.dispose();
		}
		if(cachedBlendedSwtImage != null && !cachedBlendedSwtImage.isDisposed()) {
			cachedBlendedSwtImage.dispose();
		}
		disposeViewportImage();
	}

	@Override
	public void widgetDisposed(DisposeEvent e) {

		disposeNavigatorImage();
		dispose();
	}

	/*
	 * A method to calculate the aspectRatio with zoom for an anistropic display of
	 * images if enabled (e.g., heatmap).
	 */
	public void calculateAspectRatio() {

		Display.getDefault().syncExec(() -> {
			if(fitToParent) {
				if(barAspectX > 0) {
					/* A part of a calibration or scale bar is drawn (see drawOverlayRoi()) */
					aspectRatioX = barAspectX;
					aspectRatioY = barAspectY;
					return;
				}
				/* Store the display aspect ratio for Mouse events! (the size the image is drawn to, see paint) */
				Rectangle area = getClientArea();
				setAspectRatio(area.width, area.height);
			} else {
				aspectRatioX = 1.0f;
				aspectRatioY = 1.0f;
			}
		});
	}

	/**
	 * Chart view (fitToParent): the screen x of the image x coordinate ox, computed exactly and
	 * rounded once, as the stretched image is drawn (screenX() * aspectRatioX rounds to the
	 * magnification first: overlays would be off by up to the stretch factor in pixels).
	 */
	public int fitScreenX(double ox) {

		return (int)Math.round((ox - srcRect.x) * magnification * aspectRatioX);
	}

	/**
	 * Chart view (fitToParent): the mouse x (canvas pixels) as the x of the unstretched view
	 * that offScreenX() expects, so that offScreenX() gives the image pixel the stretched image
	 * draws there (pixel k from fitScreenX(k) on). Dividing by aspectRatioX and rounding, then
	 * rounding again in offScreenX(), gave the neighbouring pixel near the pixel borders. The
	 * position within the pixel is kept as far as possible (offScreenXD()). Normal view: x.
	 */
	public int toViewX(int x) {

		return fitToParent ? toView(x, aspectRatioX) : x;
	}

	/** Chart view: the mouse y as the y of the unstretched view (see toViewX()). */
	public int toViewY(int y) {

		return fitToParent ? toView(y, aspectRatioY) : y;
	}

	private int toView(int pos, float aspect) {

		double scale = magnification * aspect; // screen pixels per image pixel
		if(scale <= 0)
			return pos;
		int s = (int)Math.floor(pos / (double)aspect);
		if(magnification < 1.0)
			return s; // several image pixels per unit of the unstretched view
		/* The pixel drawn at the centre of this screen pixel, then a view position inside it */
		long k = (long)Math.floor((pos + 0.5) / scale);
		int min = (int)Math.ceil(k * magnification), max = (int)Math.ceil((k + 1) * magnification) - 1;
		return Math.max(min, Math.min(max, s));
	}

	/** Chart view (fitToParent): the screen y of the image y coordinate oy (see fitScreenX()). */
	public int fitScreenY(double oy) {

		return (int)Math.round((oy - srcRect.y) * magnification * aspectRatioY);
	}

	/* Chart view: the scaling of the image (srcRect) stretched to width x height, relative to the magnification */
	private void setAspectRatio(int width, int height) {

		if(srcRect.width <= 0 || srcRect.height <= 0 || magnification <= 0 || width <= 0 || height <= 0)
			return;
		aspectRatioX = (float)(((double)width / srcRect.width) / magnification);
		aspectRatioY = (float)(((double)height / srcRect.height) / magnification);
	}
	// @Override
	// public void keyPressed(KeyEvent e) {
	/*
	 * CommandLister hotkeys = new CommandLister(); String[] shortcuts =
	 * hotkeys.getShortcuts(); for (int i = 0; i < shortcuts.length; i++) { if
	 * (shortcuts[i].contains("\t^")) { shortcuts[i] += " (macro)"; } } for (int i =
	 * 0; i < shortcuts.length; i++) { String[] splitShortcut =
	 * shortcuts[i].split("\t"); splitShortcut[0] = splitShortcut[0].trim(); if
	 * (splitShortcut[0].equals("" + e.character)) { IJ.doCommand(splitShortcut[1]);
	 * } Also allow the F keys for a shortcut! if (splitShortcut[0].equals("F1") &&
	 * e.keyCode == SWT.F1) { IJ.doCommand(splitShortcut[1]); } else if
	 * (splitShortcut[0].equals("F2") && e.keyCode == SWT.F2) {
	 * IJ.doCommand(splitShortcut[1]); } else if (splitShortcut[0].equals("F3") &&
	 * e.keyCode == SWT.F3) { IJ.doCommand(splitShortcut[1]); } else if
	 * (splitShortcut[0].equals("F4") && e.keyCode == SWT.F4) {
	 * IJ.doCommand(splitShortcut[1]); } else if (splitShortcut[0].equals("F5") &&
	 * e.keyCode == SWT.F5) { IJ.doCommand(splitShortcut[1]); } else if
	 * (splitShortcut[0].equals("F6") && e.keyCode == SWT.F6) {
	 * IJ.doCommand(splitShortcut[1]); } else if (splitShortcut[0].equals("F7") &&
	 * e.keyCode == SWT.F7) { IJ.doCommand(splitShortcut[1]); } else if
	 * (splitShortcut[0].equals("F8") && e.keyCode == SWT.F8) {
	 * IJ.doCommand(splitShortcut[1]); } else if (splitShortcut[0].equals("F9") &&
	 * e.keyCode == SWT.F9) { IJ.doCommand(splitShortcut[1]); } else if
	 * (splitShortcut[0].equals("F10") && e.keyCode == SWT.F10) {
	 * IJ.doCommand(splitShortcut[1]); } else if (splitShortcut[0].equals("F11") &&
	 * e.keyCode == SWT.F11) { IJ.doCommand(splitShortcut[1]); } else if
	 * (splitShortcut[0].equals("F12") && e.keyCode == SWT.F12) {
	 * IJ.doCommand(splitShortcut[1]); } else if (splitShortcut[0].equals("F13") &&
	 * e.keyCode == SWT.F13) { IJ.doCommand(splitShortcut[1]); } else if
	 * (splitShortcut[0].equals("F14") && e.keyCode == SWT.F14) {
	 * IJ.doCommand(splitShortcut[1]); } else if (splitShortcut[0].equals("F15") &&
	 * e.keyCode == SWT.F15) { IJ.doCommand(splitShortcut[1]); } else if
	 * (splitShortcut[0].equals("F16") && e.keyCode == SWT.F16) {
	 * IJ.doCommand(splitShortcut[1]); } else if (splitShortcut[0].equals("F17") &&
	 * e.keyCode == SWT.F17) { IJ.doCommand(splitShortcut[1]); } else if
	 * (splitShortcut[0].equals("F18") && e.keyCode == SWT.F18) {
	 * IJ.doCommand(splitShortcut[1]); } else if (splitShortcut[0].equals("F19") &&
	 * e.keyCode == SWT.F19) { IJ.doCommand(splitShortcut[1]); } else if
	 * (splitShortcut[0].equals("F20") && e.keyCode == SWT.F20) {
	 * IJ.doCommand(splitShortcut[1]); } }
	 */
	// ij.keyPressed(e);
	// }
	// @Override
	/*
	 * public void keyReleased(KeyEvent e) {
	 * ij.keyReleased(SWTUtils.toAwtKeyEvent(e)); }
	 */
}
