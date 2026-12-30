package ij.swt;

import java.awt.BasicStroke;
import java.awt.Graphics;
import java.awt.Shape;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Path;

/**
 * Drawing with an SWT GC for the selections, overlays and the canvas, with the
 * AWT values ImageJ uses (java.awt.Color, BasicStroke, Shape). The methods draw
 * exactly as the SWTGraphics2D bridge did (used before), so the pixels stayed the
 * same when the classes were converted from Graphics to GC.
 *
 * The drawing semantics follow SWTGraphics2D of the JFreeChart SWT bridge
 * (https://github.com/jfree/swtgraphics2d, EPL 2.0), original author Henry
 * Proudhon, contributors David Gilbert, Cedric Chabanois, Ronnie Duan, Kevin
 * Xu.
 */
public final class GCDraw {

	/* Outlines with many vertices and a solid 1-pixel stroke: cosmetic pen (see useCosmeticPen) */
	private static final int COSMETIC_MIN_POINTS = 256;

	private GCDraw() {

	}

	/**
	 * The GC of graphics on an SWT GC (GCGraphics). For the classes which are drawn
	 * with a GC and still called with Graphics.
	 *
	 * @throws IllegalArgumentException
	 *             for other graphics (AWT)
	 */
	public static GC gc(Graphics g) {

		if(g instanceof GCGraphics sg)
			return sg.getGC();
		throw new IllegalArgumentException("Graphics of an SWT GC required: " + (g == null ? null : g.getClass().getName()));
	}

	/**
	 * Graphics on the GC with the transform of the GC (e.g., the translation of a
	 * tile of OffscreenDrawing). For the classes which are still drawn with
	 * Graphics. To be disposed (restores the state of the GC, does not dispose it).
	 */
	public static java.awt.Graphics2D graphics(GC gc) {

		return new GCGraphics(gc);
	}

	/** The SWT colour of an AWT colour (SWT colours need not be disposed) */
	public static org.eclipse.swt.graphics.Color color(java.awt.Color c) {

		return new org.eclipse.swt.graphics.Color(c.getRed(), c.getGreen(), c.getBlue());
	}

	/** Sets the foreground colour and its transparency (as Graphics.setColor) */
	public static void setColor(GC gc, java.awt.Color c) {

		if(c == null)
			return;
		gc.setForeground(color(c));
		gc.setAlpha(c.getAlpha());
	}

	/** Sets width, join, cap and dashes of the stroke (as Graphics2D.setStroke) */
	public static void setStroke(GC gc, BasicStroke bs) {

		if(bs == null)
			throw new IllegalArgumentException("Null 'stroke' argument.");
		gc.setLineWidth((int)bs.getLineWidth());
		gc.setLineJoin(lineJoin(bs.getLineJoin()));
		gc.setLineCap(lineCap(bs.getEndCap()));
		gc.setLineStyle(SWT.LINE_SOLID);
		float[] dashes = bs.getDashArray();
		if(dashes != null) {
			int[] swtDashes = new int[dashes.length];
			for(int i = 0; i < swtDashes.length; i++)
				swtDashes[i] = (int)dashes[i];
			gc.setLineDash(swtDashes);
		}
	}

	/** Sets the stroke of an AWT Stroke (only BasicStroke) */
	public static void setStroke(GC gc, java.awt.Stroke stroke) {

		if(stroke instanceof BasicStroke bs)
			setStroke(gc, bs);
		else
			throw new RuntimeException("Can only handle 'Basic Stroke' at present.");
	}

	public static int lineCap(int awtLineCap) {

		switch(awtLineCap) {
			case BasicStroke.CAP_BUTT:
				return SWT.CAP_FLAT;
			case BasicStroke.CAP_ROUND:
				return SWT.CAP_ROUND;
			case BasicStroke.CAP_SQUARE:
				return SWT.CAP_SQUARE;
			default:
				throw new IllegalArgumentException("AWT LineCap " + awtLineCap + " not recognised");
		}
	}

	public static int lineJoin(int awtLineJoin) {

		switch(awtLineJoin) {
			case BasicStroke.JOIN_BEVEL:
				return SWT.JOIN_BEVEL;
			case BasicStroke.JOIN_MITER:
				return SWT.JOIN_MITER;
			case BasicStroke.JOIN_ROUND:
				return SWT.JOIN_ROUND;
			default:
				throw new IllegalArgumentException("AWT LineJoin " + awtLineJoin + " not recognised");
		}
	}

	/** A rectangle outline with four lines of the stroke (as Graphics.drawRect) */
	public static void drawRect(GC gc, int x, int y, int width, int height) {

		if(width < 0 || height < 0)
			return;
		if(height == 0 || width == 0) {
			gc.drawLine(x, y, x + width, y + height);
		} else {
			gc.drawLine(x, y, x + width - 1, y);
			gc.drawLine(x + width, y, x + width, y + height - 1);
			gc.drawLine(x + width, y + height, x + 1, y + height);
			gc.drawLine(x, y + height, x, y + 1);
		}
	}

	/** Fills with the foreground colour (as Graphics.fillRect) */
	public static void fillRect(GC gc, int x, int y, int width, int height) {

		org.eclipse.swt.graphics.Color bg = gc.getBackground();
		gc.setBackground(gc.getForeground());
		gc.fillRectangle(x, y, width, height);
		gc.setBackground(bg);
	}

	public static void drawRoundRect(GC gc, int x, int y, int width, int height, int arcWidth, int arcHeight) {

		gc.drawRoundRectangle(x, y, width - 1, height - 1, arcWidth, arcHeight);
	}

	public static void fillRoundRect(GC gc, int x, int y, int width, int height, int arcWidth, int arcHeight) {

		org.eclipse.swt.graphics.Color bg = gc.getBackground();
		gc.setBackground(gc.getForeground());
		gc.fillRoundRectangle(x, y, width - 1, height - 1, arcWidth, arcHeight);
		gc.setBackground(bg);
	}

	public static void drawOval(GC gc, int x, int y, int width, int height) {

		gc.drawOval(x, y, width - 1, height - 1);
	}

	public static void fillOval(GC gc, int x, int y, int width, int height) {

		org.eclipse.swt.graphics.Color bg = gc.getBackground();
		gc.setBackground(gc.getForeground());
		gc.fillOval(x, y, width - 1, height - 1);
		gc.setBackground(bg);
	}

	/*
	 * Outlines with many vertices and a solid 1-pixel stroke are drawn with a
	 * cosmetic pen (line width 0: always one pixel). A line width of 1 is a
	 * geometric pen on Windows (GDI ExtCreatePen) which is widened with joins and
	 * caps: the time grows quadratically with the number of vertices (measured: 2000
	 * vertices 26 ms, 20000 vertices 4.9 s, cosmetic 1 ms). A particle analysis with
	 * "Show All" of many outlines blocked the user interface for minutes. Small
	 * outlines keep the geometric pen (the same look on HiDPI displays).
	 */
	private static boolean useCosmeticPen(GC gc, int npoints) {

		return npoints >= COSMETIC_MIN_POINTS && gc.getLineWidth() <= 1 && gc.getLineStyle() == SWT.LINE_SOLID;
	}

	private static int[] points(int[] xPoints, int[] yPoints, int npoints) {

		int[] points = new int[npoints * 2];
		for(int i = 0; i < npoints; i++) {
			points[2 * i] = xPoints[i];
			points[2 * i + 1] = yPoints[i];
		}
		return points;
	}

	public static void drawPolygon(GC gc, int[] xPoints, int[] yPoints, int npoints) {

		int[] points = points(xPoints, yPoints, npoints);
		if(useCosmeticPen(gc, npoints)) {
			int width = gc.getLineWidth();
			gc.setLineWidth(0);
			gc.drawPolygon(points);
			gc.setLineWidth(width);
		} else
			gc.drawPolygon(points);
	}

	public static void drawPolyline(GC gc, int[] xPoints, int[] yPoints, int npoints) {

		if(npoints <= 1)
			return;
		int[] points = points(xPoints, yPoints, npoints);
		if(useCosmeticPen(gc, npoints)) {
			int width = gc.getLineWidth();
			gc.setLineWidth(0);
			gc.drawPolyline(points);
			gc.setLineWidth(width);
		} else
			gc.drawPolyline(points);
	}

	public static void fillPolygon(GC gc, int[] xPoints, int[] yPoints, int npoints) {

		int[] points = points(xPoints, yPoints, npoints);
		org.eclipse.swt.graphics.Color bg = gc.getBackground();
		gc.setBackground(gc.getForeground());
		gc.fillPolygon(points);
		gc.setBackground(bg);
	}

	/** Draws the outline of an AWT shape with the stroke */
	public static void draw(GC gc, Shape shape) {

		Path path = path(gc, shape);
		try {
			gc.drawPath(path);
		} finally {
			path.dispose();
		}
	}

	/* SWT fonts of AWT fonts (zooming creates many sizes: the least recently used are disposed later) */
	private static final int MAX_FONTS = 128;

	private static final java.util.Map<java.awt.Font, org.eclipse.swt.graphics.Font> fonts = new java.util.LinkedHashMap<java.awt.Font, org.eclipse.swt.graphics.Font>(16, 0.75f, true) {

		private static final long serialVersionUID = 1L;

		@Override
		protected boolean removeEldestEntry(java.util.Map.Entry<java.awt.Font, org.eclipse.swt.graphics.Font> eldest) {

			if(size() <= MAX_FONTS)
				return false;
			org.eclipse.swt.graphics.Font f = eldest.getValue();
			/* not while it may still be set in a GC which is drawing */
			org.eclipse.swt.widgets.Display.getDefault().asyncExec(() -> {
				if(!f.isDisposed())
					f.dispose();
			});
			return true;
		}
	};

	/** The SWT font of an AWT font (cached, not to be disposed) */
	public static org.eclipse.swt.graphics.Font font(GC gc, java.awt.Font font) {

		synchronized(fonts) {
			org.eclipse.swt.graphics.Font f = fonts.get(font);
			if(f == null || f.isDisposed() || f.getDevice() != gc.getDevice()) {
				f = new org.eclipse.swt.graphics.Font(gc.getDevice(), SWTConvert.toSwtFontData(gc.getDevice(), font));
				fonts.put(font, f);
			}
			return f;
		}
	}

	/** Sets the SWT font of an AWT font */
	public static void setFont(GC gc, java.awt.Font font) {

		if(font != null)
			gc.setFont(font(gc, font));
	}

	/**
	 * Draws a string with the baseline at y (as Graphics.drawString), with the
	 * font of the GC and a transparent background.
	 */
	public static void drawString(GC gc, String text, int x, int y) {

		if(text == null)
			throw new NullPointerException("Null 'text' argument.");
		int ascent = gc.getFontMetrics().getAscent();
		gc.drawString(text, x, y - ascent, true);
	}

	/** The width of a string in the font of the GC */
	public static int stringWidth(GC gc, String text) {

		return gc.textExtent(text).x;
	}

	/** The transform of the GC as an AWT transform */
	public static java.awt.geom.AffineTransform getTransform(GC gc) {

		org.eclipse.swt.graphics.Transform t = new org.eclipse.swt.graphics.Transform(gc.getDevice());
		try {
			gc.getTransform(t);
			float[] e = new float[6];
			t.getElements(e);
			return new java.awt.geom.AffineTransform(e);
		} finally {
			t.dispose();
		}
	}

	/** Sets the transform of the GC (null: identity) */
	public static void setTransform(GC gc, java.awt.geom.AffineTransform at) {

		if(at == null || at.isIdentity()) {
			gc.setTransform(null);
			return;
		}
		org.eclipse.swt.graphics.Transform t = new org.eclipse.swt.graphics.Transform(gc.getDevice(), (float)at.getScaleX(), (float)at.getShearY(), (float)at.getShearX(), (float)at.getScaleY(), (float)at.getTranslateX(), (float)at.getTranslateY());
		try {
			gc.setTransform(t);
		} finally {
			t.dispose();
		}
	}

	/** Clips to a rectangle (as Graphics.setClip with a path of the rectangle) */
	public static void setClip(GC gc, int x, int y, int width, int height) {

		Path clip = path(gc, new java.awt.geom.Rectangle2D.Double(x, y, width, height));
		try {
			gc.setClipping(clip);
		} finally {
			clip.dispose();
		}
	}

	/**
	 * Draws the part (sx1, sy1)-(sx2, sy2) of an AWT image into the rectangle
	 * (dx1, dy1)-(dx2, dy2), as Graphics.drawImage (not flipped).
	 *
	 * @return false if the image could not be converted
	 */
	public static boolean drawImage(GC gc, java.awt.Image image, int dx1, int dy1, int dx2, int dy2, int sx1, int sy1, int sx2, int sy2) {

		org.eclipse.swt.graphics.ImageData data = SWTConvert.convertAWTImageToSWT(image);
		if(data == null)
			return false;
		org.eclipse.swt.graphics.Image im = new org.eclipse.swt.graphics.Image(gc.getDevice(), data);
		try {
			gc.drawImage(im, sx1, sy1, sx2 - sx1, sy2 - sy1, dx1, dy1, dx2 - dx1, dy2 - dy1);
		} finally {
			im.dispose();
		}
		return true;
	}

	/**
	 * Sets the transparency of an AlphaComposite (as Graphics2D.setComposite;
	 * other composites are ignored).
	 */
	public static void setComposite(GC gc, java.awt.Composite composite) {

		if(composite instanceof java.awt.AlphaComposite acomp)
			gc.setAlpha((int)(acomp.getAlpha() * 0xFF));
	}

	/** Fills an AWT shape with the foreground colour (with its winding rule) */
	public static void fill(GC gc, Shape shape) {

		Path path = path(gc, shape);
		try {
			boolean pattern = gc.getForegroundPattern() != null;
			org.eclipse.swt.graphics.Color bg = gc.getBackground();
			if(!pattern)
				gc.setBackground(gc.getForeground());
			if(shape instanceof Path2D p2d) {
				switch(p2d.getWindingRule()) {
					case Path2D.WIND_EVEN_ODD:
						gc.setFillRule(SWT.FILL_EVEN_ODD);
						break;
					case Path2D.WIND_NON_ZERO:
						gc.setFillRule(SWT.FILL_WINDING);
						break;
					default:
						break;
				}
			}
			gc.fillPath(path);
			if(!pattern)
				gc.setBackground(bg);
		} finally {
			path.dispose();
		}
	}

	/** An SWT path of an AWT shape (to be disposed) */
	public static Path path(GC gc, Shape shape) {

		float[] coords = new float[6];
		Path path = new Path(gc.getDevice());
		PathIterator pit = shape.getPathIterator(null);
		while(!pit.isDone()) {
			switch(pit.currentSegment(coords)) {
				case PathIterator.SEG_MOVETO:
					path.moveTo(coords[0], coords[1]);
					break;
				case PathIterator.SEG_LINETO:
					path.lineTo(coords[0], coords[1]);
					break;
				case PathIterator.SEG_QUADTO:
					path.quadTo(coords[0], coords[1], coords[2], coords[3]);
					break;
				case PathIterator.SEG_CUBICTO:
					path.cubicTo(coords[0], coords[1], coords[2], coords[3], coords[4], coords[5]);
					break;
				case PathIterator.SEG_CLOSE:
					path.close();
					break;
				default:
					break;
			}
			pit.next();
		}
		return path;
	}
}
