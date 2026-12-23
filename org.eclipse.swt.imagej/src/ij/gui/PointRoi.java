package ij.gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.util.Arrays;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Random;

import ij.IJ;
import ij.ImagePlus;
import ij.Prefs;
import ij.WindowManager;
import ij.measure.ResultsTable;
import ij.plugin.Colors;
import ij.plugin.PointToolOptions;
import ij.plugin.filter.Analyzer;
import ij.plugin.frame.Recorder;
import ij.process.ByteProcessor;
import ij.process.FloatPolygon;
import ij.process.ImageProcessor;
import ij.util.Java2;
import ij.util.Tools;

/**
 * This class represents a collection of points that can be associated with
 * counters. Use the getPolygon() or getFloatPolygon() methods to retrieve the
 * coordinates of the points.
 * 
 * @see <a href=
 *      "http://wsr.imagej.net/macros/js/PointProperties.js">PointProperties.js</a>
 */
public class PointRoi extends PolygonRoi {

	public static final String[] sizes = {"Tiny", "Small", "Medium", "Large", "Extra Large", "XXL", "XXXL"};
	public static final String[] types = {"Hybrid", "Cross", "Dot", "Circle"};
	public static final int HYBRID = 0, CROSS = 1, CROSSHAIR = 1, DOT = 2,
			CIRCLE = 3;
	/** Returned by getPosition if point stack positions are different */
	public static final int POINTWISE_POSITION = -2;
	private static final String TYPE_KEY = "point.type";
	private static final String SIZE_KEY = "point.size";
	private static final String CROSS_COLOR_KEY = "point.cross.color";
	private static final int TINY = 1, SMALL = 3, MEDIUM = 5, LARGE = 7,
			EXTRA_LARGE = 11, XXL = 17, XXXL = 25;
	private static final BasicStroke twoPixelsWide = new BasicStroke(2);
	private static final BasicStroke threePixelsWide = new BasicStroke(3);
	private static final BasicStroke fivePixelsWide = new BasicStroke(5);
	private static int defaultType = HYBRID;
	private static int defaultSize = SMALL;
	/*
	 * Was `private static Font font;`/`private static int fontSize = 9;` - a single shared
	 * class-level slot instead of a per-ROI one. draw() (below) recomputes/overwrites it from
	 * THIS instance's own `size` every time any PointRoi with nPoints>1 and showLabels draws
	 * itself, so whichever PointRoi last happened to draw (e.g. the original multi-point
	 * selection before its points were split off into individual single-point ROIs) leaves its
	 * own font size stuck for every OTHER PointRoi's label rendering afterwards -
	 * copyAttributes() below even had `this.fontSize = p2.fontSize`, a no-op while static since
	 * that's the same slot on both sides, which only makes sense as an instance-field copy.
	 */
	private Font font;
	private static Color defaultCrossColor = Color.white;
	private int fontSize = 9;
	public static final int MAX_COUNTERS = 100;
	private static String[] counterChoices;
	private static Color[] colors;
	private boolean showLabels;
	private int type = HYBRID;
	private int size = SMALL;
	private static int defaultCounter;
	private int counter;
	private int nCounters = 1;
	private short[] counters; // for each point, 0-100 for counter (=category that can be defined by the user)
	private int[] positions; // for each point, the stack slice, or 0 for 'show on all'
	private int[] counts = new int[MAX_COUNTERS];
	private ResultsTable rt;
	private long lastPointTime;
	private int[] counterInfo;
	private boolean promptBeforeDeleting;
	private boolean promptBeforeDeletingCalled;
	private int nMarkers;
	private boolean addToOverlay;
	public static PointRoi savedPoints;
	static {
		setDefaultType((int)Prefs.get(TYPE_KEY, HYBRID));
		setDefaultSize((int)Prefs.get(SIZE_KEY, 1));
	}

	public PointRoi() {

		this(0.0, 0.0);
		deletePoint(0);
	}

	/**
	 * Creates a new PointRoi using the specified int arrays of offscreen
	 * coordinates.
	 */
	public PointRoi(int[] ox, int[] oy, int points) {

		super(itof(ox), itof(oy), points, POINT);
		updateCounts();
	}

	/**
	 * Creates a new PointRoi using the specified float arrays of offscreen
	 * coordinates.
	 */
	public PointRoi(float[] ox, float[] oy, int points) {

		super(ox, oy, points, POINT);
		updateCounts();
	}

	/**
	 * Creates a new PointRoi using the specified float arrays of offscreen
	 * coordinates.
	 */
	public PointRoi(float[] ox, float[] oy) {

		this(ox, oy, ox.length);
	}

	/** Creates a new PointRoi using the specified coordinate arrays and options. */
	public PointRoi(float[] ox, float[] oy, String options) {

		this(ox, oy, ox.length);
		setOptions(options);
	}

	/** Creates a new PointRoi from a FloatPolygon. */
	public PointRoi(FloatPolygon poly) {

		this(poly.xpoints, poly.ypoints, poly.npoints);
	}

	/** Creates a new PointRoi from a Polygon. */
	public PointRoi(Polygon poly) {

		this(itof(poly.xpoints), itof(poly.ypoints), poly.npoints);
	}

	/** Creates a new PointRoi using the specified coordinates and options. */
	public PointRoi(double ox, double oy, String options) {

		super(makeXorYArray(ox, null, false), makeXorYArray(oy, null, true), 1, POINT);
		width = 1;
		height = 1;
		incrementCounter(null);
		setOptions(options);
	}

	/** Creates a new PointRoi using the specified offscreen int coordinates. */
	public PointRoi(int ox, int oy) {

		super(makeXorYArray(ox, null, false), makeXorYArray(oy, null, true), 1, POINT);
		width = 1;
		height = 1;
		incrementCounter(null);
	}

	/** Creates a new PointRoi using the specified offscreen double coordinates. */
	public PointRoi(double ox, double oy) {

		super(makeXorYArray(ox, null, false), makeXorYArray(oy, null, true), 1, POINT);
		width = 1;
		height = 1;
		incrementCounter(null);
	}

	/** Creates a new PointRoi using the specified screen coordinates. */
	public PointRoi(int sx, int sy, ImagePlus imp) {

		super(makeXorYArray(sx, imp, false), makeXorYArray(sy, imp, true), 1, POINT);
		// defaultCounter = 0;
		setImage(imp);
		width = 1;
		height = 1;
		type = defaultType;
		size = defaultSize;
		showLabels = !Prefs.noPointLabels;
		if(imp != null) {
			int r = 10 + size;
			double mag = ic != null ? ic.getMagnification() : 1;
			if(mag < 1)
				r = (int)(r / mag);
			imp.draw(x - r, y - r, 2 * r, 2 * r);
		}
		setCounter(Toolbar.getMultiPointMode() ? defaultCounter : 0);
		incrementCounter(imp);
		enlargeArrays(50);
		record(x, y, false);
	}

	private void record(int xx, int yy, boolean addingPoint) {

		if(!IJ.recording())
			return;
		String add = Prefs.pointAddToOverlay ? " add" : "";
		String options = sizes[convertSizeToIndex(size)] + " " + Colors.colorToString(getColor()) + " " + types[type] + add;
		options = options.toLowerCase();
		if(addingPoint)
			options = "add";
		if(Recorder.scriptMode())
			Recorder.recordCall("imp.setRoi(new PointRoi(" + xx + "," + yy + ",\"" + options + "\"));");
		else
			Recorder.record("makePoint", xx, yy, options);
	}

	public void setOptions(String options) {

		if(options == null)
			return;
		if(options.contains("tiny"))
			size = TINY;
		else if(options.contains("medium"))
			size = MEDIUM;
		else if(options.contains("extra"))
			size = EXTRA_LARGE;
		else if(options.contains("large"))
			size = LARGE;
		else if(options.contains("xxxl"))
			size = XXXL;
		else if(options.contains("xxl"))
			size = XXL;
		if(options.contains("cross"))
			type = CROSS;
		else if(options.contains("dot"))
			type = DOT;
		else if(options.contains("circle"))
			type = CIRCLE;
		if(options.contains("nolabel"))
			setShowLabels(false);
		else if(options.contains("label"))
			setShowLabels(true);
		setStrokeColor(Colors.getColor(options, Roi.getColor()));
		addToOverlay = options.contains("add");
	}

	static float[] itof(int[] arr) {

		if(arr == null)
			return null;
		int n = arr.length;
		float[] temp = new float[n];
		for(int i = 0; i < n; i++)
			temp[i] = arr[i];
		return temp;
	}

	/**
	 * Creates a one-element array with a coordinate; if 'imp' is non-null converts
	 * from a screen coordinate to an image (offscreen) coordinate. The array can be
	 * used for adding to an existing point selection
	 */
	static float[] makeXorYArray(double value, ImagePlus imp, boolean isY) {

		if(imp != null) {
			ImageCanvas canvas = imp.getCanvas();
			if(canvas != null) { // offset 0.5 converts from area to pixel center coordinates
				value = (isY ? canvas.offScreenYD((int)value) : canvas.offScreenXD((int)value)) - 0.5;
				if(!magnificationForSubPixel(canvas.getMagnification()))
					value = Math.round(value);
			}
		}
		return new float[]{(float)value};
	}

	void handleMouseMove(int ox, int oy) {

	}

	protected void handleMouseUp(int sx, int sy) {

		super.handleMouseUp(sx, sy);
		modifyRoi(); // adds this point to previous points if shift key down
	}

	/** Draws the points on the image. */
	public void draw(Graphics g) {

		updatePolygon();
		if(showLabels && nPoints > 1) {
			fontSize = 8;
			double scale = size >= XXL ? 2 : 1.5;
			fontSize += scale * convertSizeToIndex(size);
			fontSize = (int)Math.round(fontSize);
			font = new Font("SansSerif", Font.PLAIN, fontSize);
			g.setFont(font);
			if(fontSize > 9)
				Java2.setAntialiasedText(g, true);
		}
		int[] positions = this.positions; // use a copy to avoid NullPointerException on asynchronous change to null
		int slice = imp != null && positions != null && imp.getStackSize() > 1 ? imp.getCurrentSlice() : 0;
		ImageCanvas ic = imp != null ? imp.getCanvas() : null;
		if(ic != null && overlay && ic.getShowAllList() != null && ic.getShowAllList().contains(this) && !Prefs.showAllSliceOnly)
			slice = 0; // In RoiManager's "show all" mode and not "associate with slice", draw point
						// irrespective of currently selected slice
		if(Prefs.showAllPoints)
			slice = 0; // "Show on all slices" in Point tool options
		if(ic != null && ic.isFitToParent()) {
			/* Chart view: the points exactly where the stretched image draws them (see ImageCanvas.fitScreenX()) */
			ic.calculateAspectRatio();
			fitPolygon();
		}
		/* Only the points in the drawn area (with the size of a point and its label around it) */
		java.awt.Rectangle clip = g.getClipBounds();
		if(clip == null && g instanceof org.jfree.swt.SWTGraphics2D sg && (sg.getTransform().getType() & ~AffineTransform.TYPE_TRANSLATION) == 0) {
			/* the canvas (or the area to repaint), with a translation (smooth view) in its coordinates */
			org.eclipse.swt.graphics.Rectangle r = sg.getGC().getClipping();
			clip = new java.awt.Rectangle(r.x, r.y, r.width, r.height);
		}
		int margin = (int)Math.ceil((2 * size + 12 + (showLabels && nPoints > 1 ? 12 * fontSize : 0)) * Math.max(1.0, flattenScale));
		int x0 = clip != null ? clip.x - margin : Integer.MIN_VALUE, y0 = clip != null ? clip.y - margin : Integer.MIN_VALUE;
		int x1 = clip != null ? clip.x + clip.width + margin : Integer.MAX_VALUE, y1 = clip != null ? clip.y + clip.height + margin : Integer.MAX_VALUE;
		if(!(nPoints > 100 && drawPoints(g, slice, positions, x0, y0, x1, y1)))
			for(int i = 0; i < nPoints; i++) {
				int x = xp2[i], y = yp2[i];
				if(x < x0 || y < y0 || x > x1 || y > y1)
					continue;
				if(slice == 0 || (positions != null && (slice == positions[i] || positions[i] == 0)))
					drawPoint(g, x, y, i + 1);
			}
		if(updateFullWindow) {
			updateFullWindow = false;
			imp.draw();
		}
		PointToolOptions.update();
		flattenScale = 1.0;
	}

	/*
	 * Many points of one colour without labels on an SWT graphics context: the same shapes as
	 * drawPoint(), but in batches with fewer changes of the colour and stroke. A batch is drawn as soon as a
	 * point would overlap a point of it (a grid of cells as large as a point), so overlapping
	 * points are drawn in the same order as point by point. Returns false if not possible (then
	 * drawPoint() draws each point).
	 */
	private boolean drawPoints(Graphics g, int slice, int[] positions, int x0, int y0, int x1, int y1) {

		if(!(g instanceof org.jfree.swt.SWTGraphics2D sg) || (showLabels && nPoints > 1) || flattenScale > 1.0 || (nCounters > 1 && counters != null))
			return false;
		if(type != HYBRID && type != CROSS && type != DOT && type != CIRCLE)
			return false;
		if(x0 == Integer.MIN_VALUE || y0 == Integer.MIN_VALUE || x1 == Integer.MAX_VALUE || y1 == Integer.MAX_VALUE)
			return false;
		boolean lines = type == HYBRID || type == CROSS;
		/* half the extent of a point (with the widest stroke) and the grid of cells */
		int half = (lines ? size + 2 : size / 2 + 2) + 3;
		int cell = 2 * half + 1;
		long gw = (x1 - x0) / cell + 1, gh = (y1 - y0) / cell + 1;
		if(gw * gh > 4_000_000)
			return false;
		/* the visible points (in their order) */
		int[] vx = new int[nPoints], vy = new int[nPoints];
		int count = 0;
		for(int i = 0; i < nPoints; i++) {
			int x = xp2[i], y = yp2[i];
			if(x < x0 || y < y0 || x > x1 || y > y1)
				continue;
			if(!(slice == 0 || (positions != null && (slice == positions[i] || positions[i] == 0))))
				continue;
			vx[count] = x;
			vy[count++] = y;
		}
		if(count >= LAYER_POINTS && drawPointLayer(sg, vx, vy, count, half))
			return true;
		int[] grid = new int[(int)(gw * gh)];
		PointBatch batch = new PointBatch(sg, lines);
		int batchId = 1;
		for(int i = 0; i < count; i++) {
			int x = vx[i], y = vy[i];
			/* the cells of the bounding box (at most 2 x 2) */
			int cx0 = (x - half - x0) / cell, cy0 = (y - half - y0) / cell;
			int cx1 = (x + half - x0) / cell, cy1 = (y + half - y0) / cell;
			cx0 = Math.max(cx0, 0);
			cy0 = Math.max(cy0, 0);
			cx1 = (int)Math.min(cx1, gw - 1);
			cy1 = (int)Math.min(cy1, gh - 1);
			boolean overlaps = false;
			for(int cy = cy0; cy <= cy1 && !overlaps; cy++)
				for(int cx = cx0; cx <= cx1; cx++)
					if(grid[(int)(cy * gw + cx)] == batchId) {
						overlaps = true;
						break;
					}
			if(overlaps) {
				batch.draw();
				batchId++;
			}
			for(int cy = cy0; cy <= cy1; cy++)
				for(int cx = cx0; cx <= cx1; cx++)
					grid[(int)(cy * gw + cx)] = batchId;
			batch.add(x, y);
		}
		batch.draw();
		return true;
	}

	/* The buffers of the last point layer (see drawPointLayer()), used again */
	private transient int[] layerPixels;
	private transient byte[] layerData, layerAlpha;

	/* From this number of visible points on: a point layer if it is faster (see drawPointLayer()) */
	private static final int LAYER_POINTS = 500;

	/*
	 * Many points as one image (a layer): one point is drawn by SWT on black and on white (its
	 * colour and coverage, in device pixels), then copied to the position of each point in a
	 * transparent image in parallel (horizontal bands, each with all points in their order: the
	 * same overlapping as point by point), which is drawn with one call. Returns false if not
	 * possible (no canvas, or a monitor zoom drawn by SWT, e.g. 150 % on Windows).
	 */
	private boolean drawPointLayer(org.jfree.swt.SWTGraphics2D sg, int[] xs, int[] ys, int count, int half) {

		ImageCanvas ic = imp != null ? imp.getCanvas() : null;
		if(ic == null || ic.isDisposed())
			return false;
		int scale;
		if(IJ.isMacOSX())
			scale = ic.getViewportScale();
		else if(ic.getViewportDeviceZoom() == 100)
			scale = 1;
		else
			return false;
		org.eclipse.swt.graphics.GC gc = sg.getGC();
		org.eclipse.swt.graphics.Device device = gc.getDevice();
		/* the area of the points in the drawn area (points) */
		org.eclipse.swt.graphics.Rectangle clip = gc.getClipping();
		int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
		for(int i = 0; i < count; i++) {
			minX = Math.min(minX, xs[i]);
			maxX = Math.max(maxX, xs[i]);
			minY = Math.min(minY, ys[i]);
			maxY = Math.max(maxY, ys[i]);
		}
		/* one point more around the drawn area: with a fractional translation (smooth view) its border lies between two points */
		int lx0 = Math.max(clip.x - 1, minX - half), ly0 = Math.max(clip.y - 1, minY - half);
		int lx1 = Math.min(clip.x + clip.width + 1, maxX + half + 1), ly1 = Math.min(clip.y + clip.height + 1, maxY + half + 1);
		if(lx1 <= lx0 || ly1 <= ly0)
			return true;
		int w = (lx1 - lx0) * scale, h = (ly1 - ly0) * scale;
		/*
		 * The layer costs about 1.5 ns per device pixel (creating the image), drawing a point
		 * directly about 2 us (measured on macOS): a layer for at least 1 point per 1000 pixels
		 */
		if((long)count * 1000 < (long)w * h)
			return false;
		int[] sprite = pointSprite(gc, half, scale);
		if(sprite == null)
			return false;
		int sw = (2 * half + 1) * scale;
		/*
		 * The visible pixels of the point as runs in each row: start, end and whether all are
		 * opaque (copied as a block), so the transparent pixels around the shape cost nothing
		 */
		int[][] runs = new int[sw][];
		for(int y = 0; y < sw; y++) {
			int[] r = new int[3 * sw];
			int k = 0;
			for(int x = 0; x < sw;) {
				int a = sprite[y * sw + x] >>> 24;
				if(a == 0) {
					x++;
					continue;
				}
				boolean opaque = a == 255;
				int x2 = x + 1;
				while(x2 < sw && (sprite[y * sw + x2] >>> 24 == 255) == opaque && sprite[y * sw + x2] >>> 24 != 0)
					x2++;
				r[k++] = x;
				r[k++] = x2;
				r[k++] = opaque ? 1 : 0;
				x = x2;
			}
			runs[y] = java.util.Arrays.copyOf(r, k);
		}
		/* the points copied to the layer (premultiplied ARGB), in bands of rows in parallel */
		int n = w * h;
		/* the buffers of the previous layer again (cleared): no new 40 MB for each frame of a large canvas */
		if(layerPixels == null || layerPixels.length < n || layerPixels.length > 2 * n) {
			layerPixels = new int[n];
			layerData = new byte[n * 4];
			layerAlpha = new byte[n];
		} else
			ImageProcessor.forRange(n, (from, to) -> java.util.Arrays.fill(layerPixels, from, to, 0));
		int[] layer = layerPixels;
		int bands = Math.max(1, Math.min(h / 8, Runtime.getRuntime().availableProcessors() * 4));
		java.util.function.IntConsumer band = b -> {
			int r0 = (int)((long)b * h / bands), r1 = (int)((long)(b + 1) * h / bands);
			for(int i = 0; i < count; i++) {
				int py = (ys[i] - half - ly0) * scale;
				if(py >= r1 || py + sw <= r0)
					continue;
				int px = (xs[i] - half - lx0) * scale;
				int sy0 = Math.max(r0 - py, 0), sy1 = Math.min(r1 - py, sw);
				int sx0 = Math.max(-px, 0), sx1 = Math.min(w - px, sw);
				for(int sy = sy0; sy < sy1; sy++) {
					int si = sy * sw, di = (py + sy) * w + px;
					int[] r = runs[sy];
					for(int k = 0; k < r.length; k += 3) {
						int rx0 = Math.max(r[k], sx0), rx1 = Math.min(r[k + 1], sx1);
						if(rx0 >= rx1)
							continue;
						if(r[k + 2] == 1) {
							System.arraycopy(sprite, si + rx0, layer, di + rx0, rx1 - rx0);
							continue;
						}
						/* partly covered pixels: blended over the points below (premultiplied) */
						for(int sx = rx0; sx < rx1; sx++) {
							int src = sprite[si + sx];
							int a = src >>> 24;
							int d = layer[di + sx], inv = 255 - a;
							int da = a + ((d >>> 24) * inv + 127) / 255;
							int dr = ((src >> 16) & 0xff) + (((d >> 16) & 0xff) * inv + 127) / 255;
							int dg = ((src >> 8) & 0xff) + (((d >> 8) & 0xff) * inv + 127) / 255;
							int db = (src & 0xff) + ((d & 0xff) * inv + 127) / 255;
							layer[di + sx] = Math.min(da, 255) << 24 | Math.min(dr, 255) << 16 | Math.min(dg, 255) << 8 | Math.min(db, 255);
						}
					}
				}
			}
		};
		if(count >= 20000 || (long)w * h >= ImageProcessor.PARALLEL_PIXELS)
			java.util.stream.IntStream.range(0, bands).parallel().forEach(band);
		else
			for(int b = 0; b < bands; b++)
				band.accept(b);
		/* the image data: 32 bit (big endian, copied unchanged by SWT on macOS) with the alpha */
		byte[] data = layerData.length == n * 4 ? layerData : java.util.Arrays.copyOf(layerData, n * 4);
		byte[] alpha = layerAlpha.length == n ? layerAlpha : java.util.Arrays.copyOf(layerAlpha, n);
		ImageProcessor.forRange(n, (from, to) -> {
			for(int i = from; i < to; i++) {
				int c = layer[i];
				int a = c >>> 24;
				int k = i * 4;
				if(a == 0) {
					data[k + 1] = data[k + 2] = data[k + 3] = 0;
					alpha[i] = 0;
					continue;
				}
				if(a == 255) {
					data[k + 1] = (byte)(c >> 16);
					data[k + 2] = (byte)(c >> 8);
					data[k + 3] = (byte)c;
				} else {
					/* straight colours (SWT premultiplies them itself) */
					data[k + 1] = (byte)Math.min(255, (((c >> 16) & 0xff) * 255 + a / 2) / a);
					data[k + 2] = (byte)Math.min(255, (((c >> 8) & 0xff) * 255 + a / 2) / a);
					data[k + 3] = (byte)Math.min(255, ((c & 0xff) * 255 + a / 2) / a);
				}
				alpha[i] = (byte)a;
			}
		});
		org.eclipse.swt.graphics.ImageData id = new org.eclipse.swt.graphics.ImageData(w, h, 32, new org.eclipse.swt.graphics.PaletteData(0xff0000, 0xff00, 0xff), 4, data);
		id.alphaData = alpha;
		org.eclipse.swt.graphics.Image image = new org.eclipse.swt.graphics.Image(device, id);
		int gcAlpha = gc.getAlpha();
		try {
			gc.setAlpha(255);
			/* device pixels: drawn at 1/scale of the size (macOS maps them 1:1, see ImageCanvas.getViewportScale()) */
			gc.drawImage(image, 0, 0, w, h, lx0, ly0, w / scale, h / scale);
		} finally {
			gc.setAlpha(gcAlpha);
			image.dispose();
		}
		return true;
	}

	/*
	 * One point drawn by drawPoint() in the centre of (2 * half + 1) points (scale device pixels
	 * each), as premultiplied ARGB: drawn on black (the colour) and on white (the coverage:
	 * the difference), with the drawing attributes of gc. null if not possible.
	 */
	private int[] pointSprite(org.eclipse.swt.graphics.GC gc, int half, int scale) {

		int sw = (2 * half + 1) * scale;
		org.eclipse.swt.graphics.Device device = gc.getDevice();
		int sp = 2 * half + 1; // points
		int[][] rgb = new int[2][];
		for(int k = 0; k < 2; k++) {
			int background = k == 0 ? org.eclipse.swt.SWT.COLOR_BLACK : org.eclipse.swt.SWT.COLOR_WHITE;
			/* drawn at the device zoom as on the canvas (an SWT transform would shift thin lines) */
			org.eclipse.swt.graphics.Image img = new org.eclipse.swt.graphics.Image(device, (org.eclipse.swt.graphics.ImageGcDrawer)(sgc, iw, ih) -> {
				sgc.setBackground(device.getSystemColor(background));
				sgc.fillRectangle(0, 0, iw, ih);
				sgc.setAntialias(gc.getAntialias());
				org.jfree.swt.SWTGraphics2D g2 = new org.jfree.swt.SWTGraphics2D(sgc);
				sgc.setLineAttributes(gc.getLineAttributes());
				drawPoint(g2, half, half, 1);
				g2.dispose();
			}, sp, sp);
			try {
				org.eclipse.swt.graphics.ImageData d = img.getImageData(100 * scale);
				if(d.width != sw || d.height != sw)
					return null;
				int[] px = new int[sw * sw];
				for(int y = 0; y < sw; y++)
					for(int x = 0; x < sw; x++) {
						org.eclipse.swt.graphics.RGB c = d.palette.getRGB(d.getPixel(x, y));
						px[y * sw + x] = c.red << 16 | c.green << 8 | c.blue;
					}
				rgb[k] = px;
			} finally {
				img.dispose();
			}
		}
		int[] sprite = new int[sw * sw];
		for(int i = 0; i < sprite.length; i++) {
			int b = rgb[0][i], wh = rgb[1][i];
			int cover = 0;
			for(int sh = 0; sh < 24; sh += 8)
				cover += 255 - (((wh >> sh) & 0xff) - ((b >> sh) & 0xff));
			int a = Math.max(0, Math.min(255, (cover + 1) / 3));
			int r = Math.min(a, (b >> 16) & 0xff), g = Math.min(a, (b >> 8) & 0xff), bl = Math.min(a, b & 0xff);
			sprite[i] = a << 24 | r << 16 | g << 8 | bl;
		}
		return sprite;
	}

	/*
	 * Points collected for drawing (see drawPoints()): all lines, then all fills, then all
	 * outlines, each with the colour and stroke set once, with the same calls on the GC as
	 * SWTGraphics2D makes for drawPoint()
	 */
	private final class PointBatch {

		final org.jfree.swt.SWTGraphics2D g;
		final org.eclipse.swt.graphics.GC gc;
		final Color color;
		final boolean lines, fills, outlines;
		final int size2 = size / 2, scaledSize = (int)Math.round(size + 1);
		int[] xs = new int[256], ys = new int[256];
		int count;

		PointBatch(org.jfree.swt.SWTGraphics2D g, boolean lines) {

			this.g = g;
			gc = g.getGC();
			Color c = strokeColor != null ? strokeColor : ROIColor;
			if(!overlay && isActiveOverlayRoi())
				c = c == Color.cyan ? Color.magenta : Color.cyan;
			color = c;
			this.lines = lines;
			fills = type == HYBRID || type == DOT;
			outlines = ((size > TINY || type == DOT) && fills) || type == CIRCLE;
		}

		void add(int x, int y) {

			if(count == xs.length) {
				xs = Arrays.copyOf(xs, 2 * count);
				ys = Arrays.copyOf(ys, 2 * count);
			}
			xs[count] = x;
			ys[count++] = y;
		}

		/* Draws the collected points in the order of drawPoint() and starts a new batch */
		void draw() {

			if(count == 0)
				return;
			if(lines) {
				g.setColor(type == HYBRID ? Color.white : color);
				if(size > XXL)
					g.setStroke(fivePixelsWide);
				else if(size > LARGE)
					g.setStroke(threePixelsWide);
				int d = size + 2;
				for(int i = 0; i < count; i++) {
					int x = xs[i], y = ys[i];
					gc.drawLine(x - d, y, x + d, y);
					gc.drawLine(x, y - d, x, y + d);
				}
			}
			if(type != CROSS && size > SMALL)
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			if(fills) {
				g.setColor(color);
				if(size > LARGE)
					g.setStroke(onePixelWide);
				/* as drawPoint() with SWTGraphics2D (ovals as large as with Java2D): the background is the colour */
				org.eclipse.swt.graphics.Color background = gc.getBackground();
				gc.setBackground(gc.getForeground());
				for(int i = 0; i < count; i++) {
					int x = xs[i], y = ys[i];
					if(size > LARGE && type == DOT)
						gc.fillOval(x - size2, y - size2, size, size);
					else if(size > LARGE && type == HYBRID)
						gc.fillOval(x - (size2 - 1), y - (size2 - 1), size - 3, size - 3);
					else if(size > SMALL && type == HYBRID)
						gc.fillOval(x - size2, y - size2, size - 1, size - 1);
					else
						gc.fillRectangle(x - size2, y - size2, size, size);
				}
				gc.setBackground(background);
			}
			if(outlines) {
				if(type == CIRCLE) {
					g.setColor(color);
					if(size > LARGE)
						g.setStroke(twoPixelsWide);
				} else
					g.setColor(Color.black);
				/* the outlines as large as with Java2D (see drawPoint()) */
				for(int i = 0; i < count; i++) {
					int x = xs[i], y = ys[i];
					if(type == CIRCLE)
						gc.drawOval(x - scaledSize / 2, y - scaledSize / 2, scaledSize, scaledSize);
					else if(size > LARGE && type == HYBRID)
						gc.drawOval(x - (size2 - 1), y - (size2 - 1), size - 3, size - 3);
					else if(size > SMALL && type == HYBRID)
						gc.drawOval(x - size2, y - size2, size - 1, size - 1);
					else
						gc.drawOval(x - (size2 + 1), y - (size2 + 1), size + 1, size + 1);
				}
			}
			count = 0;
		}
	}

	void drawPoint(Graphics g, int x, int y, int n) {

		int size2 = size / 2;
		/* SWTGraphics2D draws and fills ovals one pixel smaller than Java2D: as large as in ImageJ */
		int o = g instanceof org.jfree.swt.SWTGraphics2D ? 1 : 0;
		boolean colorSet = false;
		Graphics2D g2d = (Graphics2D)g;
		AffineTransform saveXform = null;
		if(flattenScale > 1.0) {
			saveXform = g2d.getTransform();
			g2d.translate(x, y);
			g2d.scale(flattenScale, flattenScale);
			x = y = 0;
		}
		Color color = strokeColor != null ? strokeColor : ROIColor;
		if(!overlay && isActiveOverlayRoi()) {
			if(color == Color.cyan)
				color = Color.magenta;
			else
				color = Color.cyan;
		}
		if(nCounters > 1 && counters != null && n <= counters.length)
			color = getColor(counters[n - 1]);
		if(type == HYBRID || type == CROSS) {
			if(type == HYBRID)
				g.setColor(Color.white);
			else {
				g.setColor(color);
				colorSet = true;
			}
			if(size > XXL)
				g2d.setStroke(fivePixelsWide);
			else if(size > LARGE)
				g2d.setStroke(threePixelsWide);
			g.drawLine(x - (size + 2), y, x + size + 2, y);
			g.drawLine(x, y - (size + 2), x, y + size + 2);
		}
		if(type != CROSS && size > SMALL)
			g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		if(type == HYBRID || type == DOT) {
			if(!colorSet) {
				g.setColor(color);
				colorSet = true;
			}
			if(size > LARGE)
				g2d.setStroke(onePixelWide);
			/*
			 * Hybrid: a round fill in the box of its black circle below (the square of ImageJ
			 * stuck out of the circle from size LARGE on)
			 */
			if(size > LARGE && type == DOT)
				g.fillOval(x - size2, y - size2, size + o, size + o);
			else if(size > LARGE && type == HYBRID)
				g.fillOval(x - (size2 - 1), y - (size2 - 1), size - 3 + o, size - 3 + o);
			else if(size > SMALL && type == HYBRID)
				g.fillOval(x - size2, y - size2, size - 1 + o, size - 1 + o);
			else
				g.fillRect(x - size2, y - size2, size, size);
		}
		if(showLabels && nPoints > 1) {
			int xoffset = 2;
			if(size == LARGE)
				xoffset = 3;
			if(size == EXTRA_LARGE)
				xoffset = 4;
			if(size == XXL)
				xoffset = 5;
			if(size == XXXL)
				xoffset = 7;
			int yoffset = xoffset;
			if(size >= LARGE)
				yoffset = yoffset - 1;
			if(nCounters == 1) {
				if(!colorSet)
					g.setColor(color);
				g.drawString("" + n, x + xoffset, y + yoffset + fontSize);
			} else if(counters != null) {
				g.setColor(getColor(counters[n - 1]));
				g.drawString("" + counters[n - 1], x + xoffset, y + yoffset + fontSize);
			}
		}
		if((size > TINY || type == DOT) && (type == HYBRID || type == DOT)) {
			g.setColor(Color.black);
			if(size > LARGE && type == HYBRID)
				g.drawOval(x - (size2 - 1), y - (size2 - 1), size - 3 + o, size - 3 + o);
			else if(size > SMALL && type == HYBRID)
				g.drawOval(x - size2, y - size2, size - 1 + o, size - 1 + o);
			else
				g.drawOval(x - (size2 + 1), y - (size2 + 1), size + 1 + o, size + 1 + o);
		}
		if(type == CIRCLE) {
			int scaledSize = (int)Math.round(size + 1);
			g.setColor(color);
			if(size > LARGE)
				g2d.setStroke(twoPixelsWide);
			g.drawOval(x - scaledSize / 2, y - scaledSize / 2, scaledSize + o, scaledSize + o);
		}
		if(saveXform != null)
			g2d.setTransform(saveXform);
	}

	public void drawPixels(ImageProcessor ip) {

		ip.setLineWidth(Analyzer.markWidth);
		double x0 = bounds == null ? x : bounds.x;
		double y0 = bounds == null ? y : bounds.y;
		for(int i = 0; i < nPoints; i++) {
			ip.moveTo((int)Math.round(x0 + xpf[i]), (int)Math.round(y0 + ypf[i]));
			ip.lineTo((int)Math.round(x0 + xpf[i]), (int)Math.round(y0 + ypf[i]));
		}
	}

	/** Adds a point to this PointRoi. */
	public void addPoint(ImagePlus imp, double ox, double oy) {

		if(nPoints == xpf.length)
			enlargeArrays();
		addPoint2(imp, ox, oy);
		resetBoundingRect();
	}

	public void addUserPoint(ImagePlus imp, double ox, double oy) {

		addPoint(imp, ox, oy);
		nMarkers++;
		record((int)Math.round(ox), (int)Math.round(oy), true);
	}

	private void addPoint2(ImagePlus imp, double ox, double oy) {

		double xbase = getXBase();
		double ybase = getYBase();
		xpf[nPoints] = (float)(ox - xbase);
		ypf[nPoints] = (float)(oy - ybase);
		xp2[nPoints] = (int)ox;
		yp2[nPoints] = (int)oy;
		nPoints++;
		incrementCounter(imp);
		lastPointTime = System.currentTimeMillis();
	}

	/** Adds a point to this PointRoi. */
	public PointRoi addPoint(double x, double y) {

		addPoint(null, x, y);
		return this;
	}

	/** Adds a point at the specified stack position. */
	public void addPoint(double x, double y, int position) {

		if(counters == null) {
			int size = nPoints * 2;
			if(size < 100)
				size = 100;
			counters = new short[size];
			positions = new int[size];
		}
		addPoint(null, x, y);
		positions[nPoints - 1] = position;
	}

	protected void deletePoint(int index) {

		super.deletePoint(index);
		if(index >= 0 && index <= nPoints && counters != null) {
			counts[counters[index]]--;
			for(int i = index; i < nPoints; i++) {
				counters[i] = counters[i + 1];
				positions[i] = positions[i + 1];
			}
			if(rt != null && WindowManager.getWindow(getCountsTitle()) != null)
				displayCounts();
		} else if(index == 0 && nPoints == 0)
			counts[0] = 0;
	}

	private synchronized void incrementCounter(ImagePlus imp) {

		counts[counter]++;
		boolean isStack = imp != null && imp.getStackSize() > 1;
		if(counter != 0 || isStack || counters != null) {
			if(counters == null) {
				int size = nPoints * 2;
				if(size < 100)
					size = 100;
				counters = new short[size];
				positions = new int[size];
			}
			if(nPoints >= counters.length) {
				short[] temp = new short[counters.length * 2];
				System.arraycopy(counters, 0, temp, 0, counters.length);
				counters = temp;
				int[] temp1 = new int[counters.length * 2];
				System.arraycopy(positions, 0, temp1, 0, positions.length);
				positions = temp1;
			}
			counters[nPoints - 1] = (short)counter;
			if(imp != null)
				positions[nPoints - 1] = imp.getStackSize() > 1 ? imp.getCurrentSlice() : 0;
		}
		if(rt != null && WindowManager.getWindow(getCountsTitle()) != null)
			displayCounts();
	}

	/** Returns the index of the current counter. */
	public int getCounter() {

		return counter;
	}

	/**
	 * Returns the count associated with the specified counter index.
	 * 
	 * @see #getLastCounter
	 * @see <a href=
	 *      "http://wsr.imagej.net/macros/js/PointProperties.js">PointProperties.js</a>
	 */
	public int getCount(int counter) {

		if(counter == 0 && counters == null)
			return nPoints;
		else
			return counts[counter];
	}

	/** Returns the index of the last counter. */
	public int getLastCounter() {

		return nCounters - 1;
	}

	/** Returns the number of counters. */
	public int getNCounters() {

		int n = 0;
		for(int counter = 0; counter < nCounters; counter++) {
			if(getCount(counter) > 0)
				n++;
		}
		return n;
	}

	/** Returns the counter assocated with the specified point. */
	public int getCounter(int index) {

		if(counters == null || index >= counters.length)
			return 0;
		else
			return counters[index];
	}

	/** Deletes all counters and stack position associations */
	public void resetCounters() {

		for(int i = 0; i < counts.length; i++)
			counts[i] = 0;
		counters = null;
		positions = null;
		PointToolOptions.update();
	}

	/**
	 * Returns the points of this Roi that are not contained in the specified area
	 * ROI. Returns null if there are no resulting points or Roi is not an area roi.
	 */
	public PointRoi subtractPoints(Roi roi) {

		return checkContained(roi, false);
	}

	/**
	 * Returns the points of this Roi that are contained in the specified area ROI.
	 * Returns null if there are no resulting points or Roi is not an area roi.
	 */
	public PointRoi containedPoints(Roi roi) {

		return checkContained(roi, true);
	}

	/**
	 * Returns the points contained (not contained) in <code>roi</code> if
	 * <code>keepContained</code> is true (false).
	 */
	PointRoi checkContained(Roi roi, boolean keepContained) {

		if(!roi.isArea())
			return null;
		FloatPolygon points = getFloatPolygon();
		FloatPolygon points2 = new FloatPolygon();
		for(int i = 0; i < points.npoints; i++) {
			if(keepContained == roi.containsPoint(points.xpoints[i], points.ypoints[i]))
				points2.addPoint(points.xpoints[i], points.ypoints[i]);
		}
		if(points2.npoints == 0)
			return null;
		else {
			PointRoi roi2 = new PointRoi(points2.xpoints, points2.ypoints, points2.npoints);
			roi2.copyAttributes(this);
			return roi2;
		}
	}

	public ImageProcessor getMask() {

		ImageProcessor mask = cachedMask;
		if(mask != null && mask.getPixels() != null)
			return mask;
		mask = new ByteProcessor(width, height);
		double deltaX = getXBase() - x;
		double deltaY = getYBase() - y;
		for(int i = 0; i < nPoints; i++)
			mask.putPixel((int)Math.round(xpf[i] + deltaX), (int)Math.round(ypf[i] + deltaY), 255);
		cachedMask = mask;
		return mask;
	}

	/** Returns true if (x,y) is one of the points in this collection. */
	public boolean contains(int x, int y) {

		for(int i = 0; i < nPoints; i++) {
			if(x == this.x + xpf[i] && y == this.y + ypf[i])
				return true;
		}
		return false;
	}

	public void setShowLabels(boolean showLabels) {

		this.showLabels = showLabels;
	}

	public boolean getShowLabels() {

		return showLabels;
	}

	public static void setDefaultType(int type) {

		if(type >= 0 && type < types.length) {
			defaultType = type;
			PointRoi instance = getPointRoiInstance();
			if(instance != null)
				instance.setPointType(defaultType);
			Prefs.set(TYPE_KEY, type);
		}
	}

	public static int getDefaultType() {

		return defaultType;
	}

	/** Sets the point type (0=hybrid, 1=cross, 2=dot, 3=circle). */
	public void setPointType(int type) {

		if(type >= 0 && type < types.length)
			this.type = type;
	}

	/** Returns the point type (0=hybrid, 1=cross, 2=dot, 3=circle). */
	public int getPointType() {

		return type;
	}

	/** Sets the default point size, where 'size' is 0-6 (Tiny-XXXL). */
	public static void setDefaultSize(int size) {

		int index = size;
		if(index >= 0 && index < sizes.length) {
			defaultSize = convertIndexToSize(index);
			PointRoi instance = getPointRoiInstance();
			if(instance != null)
				instance.setSize(index);
			Prefs.set(SIZE_KEY, index);
		}
	}

	/** Returns the default point size 0-6 (Tiny-XXXL). */
	public static int getDefaultSize() {

		return convertSizeToIndex(defaultSize);
	}

	/** Sets the point size, where 'size' is 0-6 (Tiny-XXXL). */
	public void setSize(int size) {

		if(size >= 0 && size < sizes.length)
			this.size = convertIndexToSize(size);
	}

	/** Returns the current point size 0-6 (Tiny-XXXL). */
	public int getSize() {

		return convertSizeToIndex(size);
	}

	private static int convertSizeToIndex(int size) {

		switch(size) {
			case TINY:
				return 0;
			case SMALL:
				return 1;
			case MEDIUM:
				return 2;
			case LARGE:
				return 3;
			case EXTRA_LARGE:
				return 4;
			case XXL:
				return 5;
			case XXXL:
				return 6;
		}
		return 1;
	}

	private static int convertIndexToSize(int index) {

		switch(index) {
			case 0:
				return TINY;
			case 1:
				return SMALL;
			case 2:
				return MEDIUM;
			case 3:
				return LARGE;
			case 4:
				return EXTRA_LARGE;
			case 5:
				return XXL;
			case 6:
				return XXXL;
		}
		return SMALL;
	}

	/** Always returns true. */
	public boolean subPixelResolution() {

		return true;
	}

	private static PointRoi getPointRoiInstance() {

		ImagePlus imp = WindowManager.getCurrentImage();
		if(imp != null) {
			Roi roi = imp.getRoi();
			if(roi != null) {
				if(roi instanceof PointRoi)
					return (PointRoi)roi;
			}
		}
		return null;
	}

	public void setCounter(int counter) {

		this.counter = counter;
		if(counter > nCounters - 1 && nCounters < MAX_COUNTERS)
			nCounters = counter + 1;
	}

	public boolean promptBeforeDeleting() {

		if(promptBeforeDeletingCalled && getNCounters() == 1)
			return promptBeforeDeleting;
		else
			return (nMarkers > 8 || getNCounters() > 1) && imp != null && imp.getWindow() != null;
	}

	public void promptBeforeDeleting(Boolean prompt) {

		promptBeforeDeleting = prompt;
		promptBeforeDeletingCalled = true;
	}

	public static void setDefaultCounter(int counter) {

		defaultCounter = counter;
	}

	/**
	 * Returns an array containing for each point: The counter number (0-100) in the
	 * lower 8 bits, and the slice number (or 0, if the point appears on all slices)
	 * in the higher 24 bits. Used when writing a Roi to file (RoiEncoder)
	 */
	public int[] getCounters() {

		if(nPoints > 65535)
			return null;
		int[] temp = new int[nPoints];
		if(counters != null) {
			for(int i = 0; i < nPoints; i++)
				temp[i] = (counters[i] & 0xff) + (positions[i] << 8);
		}
		return temp;
	}

	/**
	 * Sets the counter number and slice number for each point from an array, where
	 * the lower 8 bits are the counter number and the higher 24 bits contain the
	 * slice position of each point. Used when reading a roi from file (RoiDecoder).
	 */
	public void setCounters(int[] counters) {

		if(counters != null) {
			int n = counters.length;
			this.counters = new short[n * 2];
			this.positions = new int[n * 2];
			for(int i = 0; i < n; i++) {
				int counter = counters[i] & 0xff;
				int position = counters[i] >> 8;
				this.counters[i] = (short)counter;
				this.positions[i] = position;
				if(counter < counts.length && counter > nCounters - 1)
					nCounters = counter + 1;
			}
			updateCounts();
		}
	}

	/**
	 * Sets the stack position (image number) of all points in this Roi. The points
	 * are only displayed when the stack is at the specified position. Set to zero
	 * to have the points displayed on all images in the stack. The stack position,
	 * when set, determines the visibility of this Roi (i) if it is part of an
	 * overlay (normal overlay or the RoiManager's 'Show All' overlay), or (ii) if
	 * it is the currently active Roi and Prefs.showAllPoints ('Show an all slices'
	 * in the Point Tool Options dialog) is off. Clears any association of this Roi
	 * to a hyperstack position. Stack positions of individual points are
	 * overwritten.
	 * 
	 * Note that the behavior differs from that of the other Roi types: For the
	 * other Roi types, setPosition does not restrict the visibility to stack slice
	 * 'n' if that roi is the currently active Roi; it only affects the visibility
	 * if that Roi is part of an overlay.
	 */
	public void setPosition(int n) {

		if(n < 0 && n != POINTWISE_POSITION)
			n = 0;
		if(n == 0) {
			positions = null;
		} else {
			if(positions == null) {
				if(counters == null)
					counters = new short[nPoints * 2];
				positions = new int[counters.length];
			}
			if(n != POINTWISE_POSITION)
				Arrays.fill(positions, n);
		}
		super.setPosition(nPoints > 1 ? 0 : n);
	}

	/**
	 * Returns the stack position (image number) of the points in this Roi, if all
	 * points have the same position. Returns 0 if none of the points is associated
	 * with a particular stack image, and PointRoi.POINTWISE_POSITION = -2 if there
	 * are different stack positions for different points.
	 */
	public int getPosition() {

		int position = 0;
		if(positions == null || nPoints < 1)
			position = 0;
		else if(nPoints == 1)
			return super.getPosition();
		else {
			position = positions[0];
			for(int i = 1; i < nPoints; i++) {
				if(positions[i] != position)
					position = POINTWISE_POSITION;
			}
		}
		return position;
	}

	/** Updates the counts for each category in 'counters' */
	public void updateCounts() {

		Arrays.fill(counts, 0);
		for(int i = 0; i < nPoints; i++)
			counts[(counters == null || counters[i] >= counts.length) ? 0 : counters[i]]++;
	}

	/**
	 * Returns the stack slice of the point with the given index, or 0 if no slice
	 * defined for this point
	 */
	public int getPointPosition(int index) {

		if(positions != null && index < nPoints)
			return positions[index];
		else
			return 0;
	}

	/**
	 * Returns whether this Roi contains a point associated to the given stack
	 * slice. Returns true for (non-existant) slice 0. Does not care whether points
	 * would be shown irrespective of the slice number (as given by the Point Tool
	 * options "Show on all slices", Prefs.showAllPoints).
	 */
	public boolean hasPointPosition(int slice) {

		if(slice < 0)
			return false;
		if(slice == 0)
			return true;
		if(positions == null)
			return true;
		return Tools.indexOf(positions, slice) >= 0;
	}

	public void displayCounts() {

		ImagePlus imp = getImage();
		String firstColumnHdr = "Slice";
		rt = new ResultsTable();
		int row = 0;
		if(imp != null && imp.getStackSize() > 1 && positions != null) {
			int nChannels = 1;
			int nSlices = 1;
			int nFrames = 1;
			boolean isHyperstack = true;
			if(imp.isComposite() || imp.isHyperStack()) {
				nChannels = imp.getNChannels();
				nSlices = imp.getNSlices();
				nFrames = imp.getNFrames();
				int nDimensions = 2;
				if(nChannels > 1)
					nDimensions++;
				if(nSlices > 1)
					nDimensions++;
				if(nFrames > 1)
					nDimensions++;
				if(nDimensions == 3) {
					isHyperstack = false;
					if(nChannels > 1)
						firstColumnHdr = "Channel";
				} else
					firstColumnHdr = "Image";
			}
			int firstSlice = Integer.MAX_VALUE;
			for(int i = 0; i < nPoints; i++) {
				if(positions[i] > 0 && positions[i] < firstSlice)
					firstSlice = positions[i];
			}
			if(firstSlice == Integer.MAX_VALUE)
				firstSlice = 0;
			int lastSlice = 0;
			if(firstSlice > 0) {
				for(int i = 0; i < nPoints; i++) {
					if(positions[i] > lastSlice)
						lastSlice = positions[i];
				}
			}
			if(firstSlice > 0) {
				for(int slice = firstSlice; slice <= lastSlice; slice++) {
					rt.setValue(firstColumnHdr, row, slice);
					if(isHyperstack) {
						int[] position = imp.convertIndexToPosition(slice);
						if(nChannels > 1)
							rt.setValue("Channel", row, position[0]);
						if(nSlices > 1)
							rt.setValue("Slice", row, position[1]);
						if(nFrames > 1)
							rt.setValue("Frame", row, position[2]);
					}
					for(int counter = 0; counter < nCounters; counter++) {
						int count = 0;
						for(int i = 0; i < nPoints; i++) {
							if(slice == positions[i] && counter == counters[i])
								count++;
						}
						rt.setValue("Ctr " + counter, row, count);
					}
					row++;
				}
			}
		}
		rt.setValue(firstColumnHdr, row, "Total");
		for(int i = 0; i < nCounters; i++)
			rt.setValue("Ctr " + i, row, counts[i]);
		rt.show(getCountsTitle());
		if(IJ.debugMode)
			debug();
	}

	private void debug() {

		FloatPolygon p = getFloatPolygon();
		ResultsTable rt = new ResultsTable();
		for(int i = 0; i < nPoints; i++) {
			if(counters != null) {
				rt.setValue("Counter", i, counters[i]);
				rt.setValue("Position", i, positions[i]);
			}
			rt.setValue("X", i, p.xpoints[i]);
			rt.setValue("Y", i, p.ypoints[i]);
		}
		rt.show(getCountsTitle());
	}

	private String getCountsTitle() {

		return "Counts_" + (imp != null ? imp.getTitle() : "");
	}

	public synchronized static String[] getCounterChoices() {

		if(counterChoices == null) {
			counterChoices = new String[MAX_COUNTERS];
			for(int i = 0; i < MAX_COUNTERS; i++)
				counterChoices[i] = "" + i;
		}
		return counterChoices;
	}

	private static Color getColor(int index) {

		if(colors == null) {
			colors = new Color[MAX_COUNTERS];
			colors[0] = Color.yellow;
			colors[1] = Color.magenta;
			colors[2] = Color.cyan;
			colors[3] = Color.orange;
			colors[4] = Color.green;
			colors[5] = Color.blue;
			colors[6] = Color.white;
			colors[7] = Color.darkGray;
			colors[8] = Color.pink;
			colors[9] = Color.lightGray;
		}
		if(colors[index] != null)
			return colors[index];
		else {
			Random ran = new Random();
			float r = (float)ran.nextDouble();
			float g = (float)ran.nextDouble();
			float b = (float)ran.nextDouble();
			Color c = new Color(r, g, b);
			colors[index] = c;
			return c;
		}
	}

	/**
	 * Returns a point index if it has been at least one second since the last point
	 * was added and the specified screen coordinates are inside or near a point,
	 * otherwise returns -1.
	 */
	public int isHandle(int sx, int sy) {

		if((System.currentTimeMillis() - lastPointTime) < 1000L) {
			boolean samePoint = sx == xp2[nPoints - 1] && sy == yp2[nPoints - 1];
			if(!samePoint)
				return -1;
		}
		int size = HANDLE_SIZE + this.size;
		int halfSize = size / 2;
		int handle = -1;
		int sx2, sy2;
		int slice = !Prefs.showAllPoints && positions != null && imp != null && imp.getStackSize() > 1 ? imp.getCurrentSlice() : 0;
		for(int i = 0; i < nPoints; i++) {
			if(slice != 0 && slice != positions[i])
				continue;
			sx2 = xp2[i] - halfSize;
			sy2 = yp2[i] - halfSize;
			if(sx >= sx2 && sx <= sx2 + size && sy >= sy2 && sy <= sy2 + size) {
				handle = i;
				break;
			}
		}
		return handle;
	}

	/**
	 * Returns the points as an array of Points. Wilhelm Burger: modified to use
	 * FloatPolygon for correct point positions.
	 */
	public Point[] getContainedPoints() {

		FloatPolygon p = getFloatPolygon();
		Point[] points = new Point[p.npoints];
		for(int i = 0; i < p.npoints; i++)
			points[i] = new Point((int)Math.round(p.xpoints[i]), (int)Math.round(p.ypoints[i]));
		return points;
	}

	/** Returns the points as a FloatPolygon. */
	public FloatPolygon getContainedFloatPoints() {

		return getFloatPolygon();
	}

	/**
	 * Custom iterator for points contained in a {@link PointRoi}. Author: W. Burger
	 */
	public Iterator<Point> iterator() {

		return new Iterator<Point>() {

			final Point[] pnts = getContainedPoints();
			final int n = pnts.length;
			int next = (n == 0) ? 1 : 0;

			@Override
			public boolean hasNext() {

				return next < n;
			}

			@Override
			public Point next() {

				if(next >= n) {
					throw new NoSuchElementException();
				}
				Point pnt = pnts[next];
				next = next + 1;
				return pnt;
			}

			@Override
			public void remove() {

				throw new UnsupportedOperationException();
			}
		};
	}

	@Override
	protected int getClosestPoint(double x, double y, FloatPolygon points) {

		int index = -1;
		double distance = Double.MAX_VALUE;
		int slice = imp != null && positions != null && imp.getStackSize() > 1 ? imp.getCurrentSlice() : 0;
		if(Prefs.showAllPoints)
			slice = 0;
		for(int i = 0; i < points.npoints; i++) {
			double dx = points.xpoints[i] - x;
			double dy = points.ypoints[i] - y;
			double distance2 = dx * dx + dy * dy;
			if(distance2 < distance && (slice == 0 || slice == positions[i])) {
				distance = distance2;
				index = i;
			}
		}
		return index;
	}

	/** Returns a copy of this PointRoi. */
	public synchronized Object clone() {

		PointRoi r = (PointRoi)super.clone();
		r.layerPixels = null; // its own layer buffers
		r.layerData = r.layerAlpha = null;
		if(counters != null) {
			r.counters = new short[counters.length];
			for(int i = 0; i < counters.length; i++)
				r.counters[i] = counters[i];
		}
		if(positions != null) {
			r.positions = new int[positions.length];
			for(int i = 0; i < positions.length; i++)
				r.positions[i] = positions[i];
		}
		if(counts != null) {
			r.counts = new int[counts.length];
			for(int i = 0; i < counts.length; i++)
				r.counts[i] = counts[i];
		}
		return r;
	}

	/* Returns a version of this PointRoi that only contains points inside 'roi'. */
	public PointRoi crop(Roi roi) {

		PointRoi points = (PointRoi)clone();
		Polygon p = points.getPolygon();
		for(int i = points.size() - 1; i >= 0; i--) {
			if(!roi.contains(p.xpoints[i], p.ypoints[i])) {
				points.deletePoint(i);
			}
		}
		return points;
	}

	@Override
	public void copyAttributes(Roi roi2) {

		super.copyAttributes(roi2);
		if(roi2 instanceof PointRoi) {
			PointRoi p2 = (PointRoi)roi2;
			this.type = p2.type;
			this.size = p2.size;
			this.showLabels = p2.showLabels;
			this.fontSize = p2.fontSize;
		}
	}

	public void setCounterInfo(int[] info) {

		counterInfo = info;
	}

	public int[] getCounterInfo() {

		return counterInfo;
	}

	public boolean addToOverlay() {

		return addToOverlay;
	}

	public String toString() {

		if(nPoints > 1)
			return ("Roi[Points, count=" + nPoints + ", pos=" + getPositionAsString() + ", psize=" + size + "]");
		else
			return ("Roi[Point, x=" + x + ", y=" + y + ", pos=" + getPositionAsString() + ", psize=" + size + "]");
	}

	/** @deprecated */
	public void setHideLabels(boolean hideLabels) {

		this.showLabels = !hideLabels;
	}

	/** @deprecated */
	public static void setDefaultMarkerSize(String size) {

	}

	/** @deprecated */
	public static String getDefaultMarkerSize() {

		return sizes[defaultSize];
	}

	/** Deprecated */
	public static void setDefaultCrossColor(Color color) {

	}

	/** Deprecated */
	public static Color getDefaultCrossColor() {

		return null;
	}
}
