package ij.swt;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.Paint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Line2D;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.image.BufferedImage;
import java.awt.image.BufferedImageOp;
import java.awt.image.ImageObserver;
import java.awt.image.RenderedImage;
import java.awt.image.renderable.RenderableImage;
import java.text.AttributedCharacterIterator;
import java.util.Map;

import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.LineAttributes;
import org.eclipse.swt.graphics.Path;

/**
 * A small Graphics2D on an SWT GC for code which still draws with
 * java.awt.Graphics, e.g. selections of plugins which override
 * Roi.draw(Graphics). It draws with GCDraw (the same pixels as the drawing
 * with a GC): colours, strokes, shapes, text, images, transforms and clips.
 * Gradients, rendered images and glyph vectors are not supported.
 *
 * The GC is not disposed by dispose(); its transform, clip, colours, alpha,
 * font and line attributes are restored to the state when this graphics was
 * created.
 *
 * Follows SWTGraphics2D of the JFreeChart SWT bridge
 * (https://github.com/jfree/swtgraphics2d, EPL 2.0), original author Henry
 * Proudhon, contributors David Gilbert, Cedric Chabanois, Ronnie Duan, Kevin
 * Xu.
 */
public class GCGraphics extends Graphics2D {

	private final GC gc;
	private AffineTransform transform;
	private Color color = Color.black;
	private Paint paint = Color.black;
	private Color background = Color.white;
	private Font font;
	private Stroke stroke;
	private Composite composite = AlphaComposite.getInstance(AlphaComposite.SRC, 1f);
	private Shape clip; // in device space of the GC (with the transform), null: none
	private final RenderingHints hints = new RenderingHints(null);
	/* the GC state to restore */
	private final AffineTransform savedTransform;
	private final org.eclipse.swt.graphics.Rectangle savedClip;
	private final boolean savedClipped;
	private final org.eclipse.swt.graphics.Color savedForeground, savedBackground;
	private final org.eclipse.swt.graphics.Font savedFont;
	private final int savedAlpha;
	private final LineAttributes savedLine;
	private boolean disposed;

	/**
	 * A graphics on the GC with the current transform of the GC (e.g., the
	 * translation of a tile of OffscreenDrawing) and a default stroke.
	 */
	public GCGraphics(GC gc) {

		if(gc == null)
			throw new IllegalArgumentException("Null 'gc' argument.");
		this.gc = gc;
		savedTransform = GCDraw.getTransform(gc);
		savedClipped = gc.isClipped();
		savedClip = gc.getClipping();
		savedForeground = gc.getForeground();
		savedBackground = gc.getBackground();
		savedFont = gc.getFont();
		savedAlpha = gc.getAlpha();
		savedLine = gc.getLineAttributes();
		transform = new AffineTransform(savedTransform);
		setStroke(new BasicStroke());
	}

	/** The SWT graphics context */
	public GC getGC() {

		return gc;
	}

	@Override
	public Graphics create() {

		GCGraphics copy = new GCGraphics(gc);
		copy.color = color;
		copy.paint = paint;
		copy.background = background;
		copy.font = font;
		copy.stroke = stroke;
		copy.composite = composite;
		copy.clip = clip;
		copy.hints.putAll(hints);
		return copy;
	}

	@Override
	public void dispose() {

		if(disposed || gc.isDisposed())
			return;
		disposed = true;
		GCDraw.setTransform(gc, null);
		if(savedClipped)
			gc.setClipping(savedClip);
		else
			gc.setClipping((org.eclipse.swt.graphics.Rectangle)null);
		GCDraw.setTransform(gc, savedTransform);
		gc.setForeground(savedForeground);
		gc.setBackground(savedBackground);
		gc.setFont(savedFont);
		gc.setAlpha(savedAlpha);
		gc.setLineAttributes(savedLine);
	}

	/* Colours and paint */
	@Override
	public Color getColor() {

		return color;
	}

	@Override
	public void setColor(Color c) {

		if(c == null)
			return;
		color = c;
		paint = c;
		gc.setForeground(GCDraw.color(c));
		int alpha = c.getAlpha();
		if(composite instanceof AlphaComposite ac && ac.getRule() == AlphaComposite.SRC_OVER)
			alpha = (int)(alpha * ac.getAlpha());
		gc.setAlpha(alpha);
	}

	@Override
	public Paint getPaint() {

		return paint;
	}

	/** Colours only (other paints are ignored) */
	@Override
	public void setPaint(Paint p) {

		if(p instanceof Color c)
			setColor(c);
		else if(p != null)
			paint = p;
	}

	@Override
	public Color getBackground() {

		return background;
	}

	@Override
	public void setBackground(Color c) {

		background = c;
	}

	@Override
	public Composite getComposite() {

		return composite;
	}

	/** AlphaComposite: the transparency (other rules are not supported by SWT) */
	@Override
	public void setComposite(Composite comp) {

		if(comp == null)
			throw new IllegalArgumentException("Null 'comp' argument.");
		composite = comp;
		if(comp instanceof AlphaComposite ac) {
			if(ac.getRule() == AlphaComposite.SRC_OVER)
				gc.setAlpha((int)(color.getAlpha() * ac.getAlpha()));
			else
				GCDraw.setComposite(gc, comp);
		}
	}

	@Override
	public void setPaintMode() {

	}

	/** Not supported by SWT (ignored) */
	@Override
	public void setXORMode(Color c) {

	}

	/* Stroke */
	@Override
	public Stroke getStroke() {

		return stroke;
	}

	@Override
	public void setStroke(Stroke s) {

		if(s == null)
			return;
		stroke = s;
		GCDraw.setStroke(gc, s);
	}

	/* Rendering hints (stored, not used) */
	@Override
	public void setRenderingHint(RenderingHints.Key key, Object value) {

		hints.put(key, value);
	}

	@Override
	public Object getRenderingHint(RenderingHints.Key key) {

		return hints.get(key);
	}

	@Override
	public void setRenderingHints(Map<?, ?> map) {

		hints.clear();
		hints.putAll(map);
	}

	@Override
	public void addRenderingHints(Map<?, ?> map) {

		hints.putAll(map);
	}

	@Override
	public RenderingHints getRenderingHints() {

		return (RenderingHints)hints.clone();
	}

	/* Transform */
	@Override
	public AffineTransform getTransform() {

		return new AffineTransform(transform);
	}

	@Override
	public void setTransform(AffineTransform t) {

		transform = t == null ? new AffineTransform() : new AffineTransform(t);
		GCDraw.setTransform(gc, transform);
	}

	@Override
	public void transform(AffineTransform t) {

		AffineTransform at = getTransform();
		at.concatenate(t);
		setTransform(at);
	}

	@Override
	public void translate(int x, int y) {

		translate((double)x, (double)y);
	}

	@Override
	public void translate(double tx, double ty) {

		transform(AffineTransform.getTranslateInstance(tx, ty));
	}

	@Override
	public void rotate(double theta) {

		transform(AffineTransform.getRotateInstance(theta));
	}

	@Override
	public void rotate(double theta, double x, double y) {

		transform(AffineTransform.getRotateInstance(theta, x, y));
	}

	@Override
	public void scale(double sx, double sy) {

		transform(AffineTransform.getScaleInstance(sx, sy));
	}

	@Override
	public void shear(double shx, double shy) {

		transform(AffineTransform.getShearInstance(shx, shy));
	}

	/* Clip */
	@Override
	public Shape getClip() {

		if(clip == null)
			return null;
		try {
			return transform.createInverse().createTransformedShape(clip);
		} catch(NoninvertibleTransformException e) {
			return null;
		}
	}

	@Override
	public Rectangle getClipBounds() {

		Shape s = getClip();
		return s == null ? null : s.getBounds();
	}

	@Override
	public void setClip(Shape region) {

		if(region == null) {
			clip = null;
			GCDraw.setTransform(gc, null);
			if(savedClipped)
				gc.setClipping(savedClip);
			else
				gc.setClipping((org.eclipse.swt.graphics.Rectangle)null);
			GCDraw.setTransform(gc, transform);
			return;
		}
		clip = transform.createTransformedShape(region);
		Path path = GCDraw.path(gc, region);
		try {
			gc.setClipping(path);
		} finally {
			path.dispose();
		}
	}

	@Override
	public void setClip(int x, int y, int width, int height) {

		setClip(new Rectangle(x, y, width, height));
	}

	@Override
	public void clip(Shape s) {

		if(s instanceof Line2D)
			s = s.getBounds2D();
		Shape current = getClip();
		if(current == null) {
			setClip(s);
			return;
		}
		Area a = new Area(s);
		a.intersect(new Area(current));
		setClip(a);
	}

	@Override
	public void clipRect(int x, int y, int width, int height) {

		clip(new Rectangle(x, y, width, height));
	}

	/* Shapes */
	@Override
	public void draw(Shape s) {

		GCDraw.draw(gc, s);
	}

	@Override
	public void fill(Shape s) {

		GCDraw.fill(gc, s);
	}

	@Override
	public boolean hit(Rectangle rect, Shape s, boolean onStroke) {

		Shape ts = onStroke ? stroke.createStrokedShape(s) : s;
		return transform.createTransformedShape(ts).intersects(rect);
	}

	@Override
	public void drawLine(int x1, int y1, int x2, int y2) {

		gc.drawLine(x1, y1, x2, y2);
	}

	@Override
	public void drawRect(int x, int y, int width, int height) {

		GCDraw.drawRect(gc, x, y, width, height);
	}

	@Override
	public void fillRect(int x, int y, int width, int height) {

		GCDraw.fillRect(gc, x, y, width, height);
	}

	@Override
	public void clearRect(int x, int y, int width, int height) {

		if(background == null)
			return;
		Color saved = color;
		setColor(background);
		fillRect(x, y, width, height);
		setColor(saved);
	}

	@Override
	public void drawRoundRect(int x, int y, int width, int height, int arcWidth, int arcHeight) {

		GCDraw.drawRoundRect(gc, x, y, width, height, arcWidth, arcHeight);
	}

	@Override
	public void fillRoundRect(int x, int y, int width, int height, int arcWidth, int arcHeight) {

		GCDraw.fillRoundRect(gc, x, y, width, height, arcWidth, arcHeight);
	}

	@Override
	public void drawOval(int x, int y, int width, int height) {

		GCDraw.drawOval(gc, x, y, width, height);
	}

	@Override
	public void fillOval(int x, int y, int width, int height) {

		GCDraw.fillOval(gc, x, y, width, height);
	}

	@Override
	public void drawArc(int x, int y, int width, int height, int startAngle, int arcAngle) {

		gc.drawArc(x, y, width - 1, height - 1, startAngle, arcAngle);
	}

	@Override
	public void fillArc(int x, int y, int width, int height, int startAngle, int arcAngle) {

		org.eclipse.swt.graphics.Color bg = gc.getBackground();
		gc.setBackground(gc.getForeground());
		gc.fillArc(x, y, width - 1, height - 1, startAngle, arcAngle);
		gc.setBackground(bg);
	}

	@Override
	public void drawPolyline(int[] xPoints, int[] yPoints, int nPoints) {

		GCDraw.drawPolyline(gc, xPoints, yPoints, nPoints);
	}

	@Override
	public void drawPolygon(int[] xPoints, int[] yPoints, int nPoints) {

		GCDraw.drawPolygon(gc, xPoints, yPoints, nPoints);
	}

	@Override
	public void fillPolygon(int[] xPoints, int[] yPoints, int nPoints) {

		GCDraw.fillPolygon(gc, xPoints, yPoints, nPoints);
	}

	/* Text */
	@Override
	public Font getFont() {

		if(font == null)
			font = SWTConvert.toAwtFont(gc.getDevice(), gc.getFont());
		return font;
	}

	@Override
	public void setFont(Font f) {

		if(f == null)
			return;
		font = f;
		GCDraw.setFont(gc, f);
	}

	/** The metrics of the SWT font as it is drawn */
	@Override
	public FontMetrics getFontMetrics(Font f) {

		final org.eclipse.swt.graphics.Font swtFont = GCDraw.font(gc, f);
		org.eclipse.swt.graphics.Font current = gc.getFont();
		gc.setFont(swtFont);
		final org.eclipse.swt.graphics.FontMetrics m = gc.getFontMetrics();
		gc.setFont(current);
		return new FontMetrics(f) {

			private static final long serialVersionUID = 1L;

			@Override
			public int getAscent() {

				return m.getAscent();
			}

			@Override
			public int getDescent() {

				return m.getDescent();
			}

			@Override
			public int getLeading() {

				return m.getLeading();
			}

			@Override
			public int getHeight() {

				return m.getHeight();
			}

			@Override
			public int stringWidth(String str) {

				org.eclipse.swt.graphics.Font saved = gc.getFont();
				gc.setFont(swtFont);
				int w = gc.textExtent(str).x;
				gc.setFont(saved);
				return w;
			}

			@Override
			public int charWidth(char ch) {

				return stringWidth(String.valueOf(ch));
			}
		};
	}

	@Override
	public FontRenderContext getFontRenderContext() {

		return new FontRenderContext(new AffineTransform(), true, true);
	}

	@Override
	public void drawString(String str, int x, int y) {

		if(font != null)
			GCDraw.setFont(gc, font);
		GCDraw.drawString(gc, str, x, y);
	}

	@Override
	public void drawString(String str, float x, float y) {

		drawString(str, (int)x, (int)y);
	}

	@Override
	public void drawString(AttributedCharacterIterator iterator, int x, int y) {

		drawString(text(iterator), x, y);
	}

	@Override
	public void drawString(AttributedCharacterIterator iterator, float x, float y) {

		drawString(text(iterator), (int)x, (int)y);
	}

	private static String text(AttributedCharacterIterator it) {

		StringBuilder sb = new StringBuilder();
		for(char c = it.first(); c != AttributedCharacterIterator.DONE; c = it.next())
			sb.append(c);
		return sb.toString();
	}

	/** Not supported (glyph vectors are filled as shapes) */
	@Override
	public void drawGlyphVector(GlyphVector g, float x, float y) {

		fill(g.getOutline(x, y));
	}

	/* Images */
	@Override
	public boolean drawImage(Image img, int x, int y, ImageObserver observer) {

		if(img == null)
			return true;
		int w = img.getWidth(null), h = img.getHeight(null);
		if(w < 0 || h < 0)
			return false;
		return GCDraw.drawImage(gc, img, x, y, x + w, y + h, 0, 0, w, h);
	}

	@Override
	public boolean drawImage(Image img, int x, int y, int width, int height, ImageObserver observer) {

		if(img == null)
			return true;
		int w = img.getWidth(null), h = img.getHeight(null);
		if(w < 0 || h < 0)
			return false;
		if(width <= 0 || height <= 0)
			return true;
		return GCDraw.drawImage(gc, img, x, y, x + width, y + height, 0, 0, w, h);
	}

	@Override
	public boolean drawImage(Image img, int x, int y, Color bgcolor, ImageObserver observer) {

		if(img != null && bgcolor != null)
			fillWith(bgcolor, x, y, img.getWidth(null), img.getHeight(null));
		return drawImage(img, x, y, observer);
	}

	@Override
	public boolean drawImage(Image img, int x, int y, int width, int height, Color bgcolor, ImageObserver observer) {

		if(img != null && bgcolor != null)
			fillWith(bgcolor, x, y, width, height);
		return drawImage(img, x, y, width, height, observer);
	}

	@Override
	public boolean drawImage(Image img, int dx1, int dy1, int dx2, int dy2, int sx1, int sy1, int sx2, int sy2, ImageObserver observer) {

		if(img == null)
			return true;
		if(dx2 <= dx1 || dy2 <= dy1 || sx2 <= sx1 || sy2 <= sy1) {
			/* flipped (not drawn by SWT): an intermediate AWT image */
			int w = Math.abs(dx2 - dx1), h = Math.abs(dy2 - dy1);
			if(w == 0 || h == 0)
				return true;
			int x = Math.min(dx1, dx2), y = Math.min(dy1, dy2);
			BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
			Graphics2D g2 = bi.createGraphics();
			g2.drawImage(img, dx1 - x, dy1 - y, dx2 - x, dy2 - y, sx1, sy1, sx2, sy2, null);
			g2.dispose();
			return GCDraw.drawImage(gc, bi, x, y, x + w, y + h, 0, 0, w, h);
		}
		return GCDraw.drawImage(gc, img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2);
	}

	@Override
	public boolean drawImage(Image img, int dx1, int dy1, int dx2, int dy2, int sx1, int sy1, int sx2, int sy2, Color bgcolor, ImageObserver observer) {

		if(img != null && bgcolor != null)
			fillWith(bgcolor, Math.min(dx1, dx2), Math.min(dy1, dy2), Math.abs(dx2 - dx1), Math.abs(dy2 - dy1));
		return drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, observer);
	}

	@Override
	public boolean drawImage(Image img, AffineTransform xform, ImageObserver obs) {

		if(img == null)
			return true;
		AffineTransform saved = getTransform();
		if(xform != null)
			transform(xform);
		try {
			return drawImage(img, 0, 0, obs);
		} finally {
			setTransform(saved);
		}
	}

	@Override
	public void drawImage(BufferedImage img, BufferedImageOp op, int x, int y) {

		if(img == null)
			return;
		drawImage(op == null ? img : op.filter(img, null), x, y, null);
	}

	/** Buffered images only */
	@Override
	public void drawRenderedImage(RenderedImage img, AffineTransform xform) {

		if(img instanceof BufferedImage bi)
			drawImage(bi, xform, null);
	}

	/** Not supported (ignored) */
	@Override
	public void drawRenderableImage(RenderableImage img, AffineTransform xform) {

	}

	private void fillWith(Color c, int x, int y, int width, int height) {

		if(width <= 0 || height <= 0)
			return;
		Color saved = color;
		setColor(c);
		fillRect(x, y, width, height);
		setColor(saved);
	}

	/** Not supported by SWT on a GC (ignored) */
	@Override
	public void copyArea(int x, int y, int width, int height, int dx, int dy) {

	}

	/** The default screen configuration (null when headless) */
	@Override
	public GraphicsConfiguration getDeviceConfiguration() {

		if(GraphicsEnvironment.isHeadless())
			return null;
		return GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
	}
}
