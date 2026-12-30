package ij.process;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.PaletteData;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.internal.DPIUtil;
import org.eclipse.swt.widgets.Display;

/**
 * Draws on the pixels of an image with an SWT GC (e.g., the overlay and the
 * selection for flatten(), or ImageProcessor.drawRoi). One pixel of the GC is
 * one pixel of the image. On a HiDPI display SWT draws on an image at the device
 * zoom and scales the result down with interpolation, which smooths the lines
 * and slightly changes the colours of the image. Therefore the drawing is read at
 * the device zoom, each block of device pixels is averaged and the pixels which
 * were not drawn on keep their exact original colour. Must be called in the user
 * interface thread.
 *
 * The image is given to SWT at the device zoom with each pixel as a block of
 * device pixels (no interpolation by SWT): the blocks which were not drawn on
 * average to the original colour, and SWT does not scale the image (the most
 * expensive step before). The read back and the averaging work on rows in
 * parallel.
 */
public final class OffscreenDrawing {

	private OffscreenDrawing() {

	}

	/* Larger images are drawn in tiles of this size (the image at the device zoom has scale^2 the pixels) */
	private static final int TILE = 2048;

	/**
	 * Draws the image data with the drawer on top and returns the RGB pixels of
	 * the result (0xffRRGGBB). The drawer gets a GC in image coordinates for the
	 * drawing code of ImageJ (Roi.drawOverlayOn, ImageCanvas.paintOverlays), with
	 * the stroke of a new Graphics2D (one pixel wide, square caps and mitered
	 * joins). Large images are drawn in tiles: the GC is translated to the tile,
	 * therefore the drawer must keep the transform (get and set the saved
	 * transform, as ImageJ does).
	 *
	 * @param base
	 *            the image data drawn first (e.g., createSwtImageData() of a
	 *            processor)
	 * @param antialias
	 *            anti-aliased lines, shapes and text
	 * @param drawer
	 *            draws on the GC (called once per tile)
	 */
	public static int[] drawImageCoordinates(ImageData base, boolean antialias, Consumer<GC> drawer) {

		return draw(base, antialias, (gc, x0, y0) -> {
			ij.swt.GCDraw.setStroke(gc, new java.awt.BasicStroke());
			if(x0 != 0 || y0 != 0)
				ij.swt.GCDraw.setTransform(gc, java.awt.geom.AffineTransform.getTranslateInstance(-x0, -y0));
			try {
				drawer.accept(gc);
			} finally {
				gc.setTransform(null);
			}
		});
	}

	/** Draws on a GC of a tile: image coordinates minus (x0, y0) */
	@FunctionalInterface
	public interface TileDrawer {

		void draw(GC gc, int x0, int y0);
	}

	/**
	 * Draws the image data with the drawer on top and returns the RGB pixels of
	 * the result (0xffRRGGBB).
	 *
	 * @param base
	 *            the image data drawn first
	 * @param antialias
	 *            anti-aliased lines, shapes and text
	 * @param drawer
	 *            draws on the GC of each tile (with the offset of the tile)
	 */
	public static int[] draw(ImageData base, boolean antialias, TileDrawer drawer) {

		Display display = Display.getDefault();
		int width = base.width, height = base.height;
		int scale = Math.max(1, Math.round(DPIUtil.getDeviceZoom() / 100f));
		int[] original = toRGB(base);
		int[] result = new int[width * height];
		for(int y0 = 0; y0 < height; y0 += TILE)
			for(int x0 = 0; x0 < width; x0 += TILE) {
				int w = Math.min(TILE, width - x0), h = Math.min(TILE, height - y0);
				ImageData tile = w == width && h == height ? base : tile(base, x0, y0, w, h);
				int[] drawn = render(display, tile, original, width, x0, y0, scale, drawer, antialias);
				for(int y = 0; y < h; y++)
					for(int x = 0; x < w; x++) {
						int i = y * w + x, j = (y0 + y) * width + x0 + x;
						/* not drawn on: the exact original colour (with its alpha bits) */
						result[j] = (drawn[i] & 0xffffff) == (original[j] & 0xffffff) ? original[j] : drawn[i];
					}
			}
		return result;
	}

	/* A part of the image data */
	private static ImageData tile(ImageData base, int x0, int y0, int w, int h) {

		ImageData tile = new ImageData(w, h, base.depth, base.palette);
		int[] row = new int[w];
		for(int y = 0; y < h; y++) {
			base.getPixels(x0, y0 + y, w, row, 0);
			tile.setPixels(0, y, w, row, 0);
		}
		return tile;
	}

	/*
	 * Draws on an image of the tile and returns the pixels averaged to the size of
	 * the tile. At a device zoom above 100 % the image is given to SWT at the
	 * device zoom (each pixel of the tile as a block of scale x scale pixels).
	 */
	private static int[] render(Display display, ImageData tile, int[] original, int stride, int x0, int y0, int scale, TileDrawer drawer, boolean antialias) {

		int w = tile.width, h = tile.height;
		Image image;
		if(scale > 1) {
			ImageData zoomed = blocks(original, stride, x0, y0, w, h, scale);
			int zoom = 100 * scale;
			image = new Image(display, (org.eclipse.swt.graphics.ImageDataProvider)z -> z == zoom ? zoomed : z == 100 ? tile : null);
		} else
			image = new Image(display, tile);
		try {
			GC gc = new GC(image);
			try {
				gc.setAntialias(antialias ? SWT.ON : SWT.OFF);
				gc.setTextAntialias(antialias ? SWT.ON : SWT.OFF);
				drawer.draw(gc, x0, y0);
			} finally {
				gc.dispose();
			}
			if(scale > 1) {
				ImageData data = image.getImageData(100 * scale);
				if(data.width == w * scale && data.height == h * scale)
					return average(data, scale, w, h);
			}
			/* at 100 % (or no representation at the device zoom) */
			return toRGB(image.getImageData(100));
		} finally {
			image.dispose();
		}
	}

	/* The RGB pixels of a part of the image as image data with blocks of scale x scale pixels */
	private static ImageData blocks(int[] rgb, int stride, int x0, int y0, int w, int h, int scale) {

		int sw = w * scale, sh = h * scale;
		ImageData data = new ImageData(sw, sh, 32, new PaletteData(0xFF0000, 0x00FF00, 0x0000FF));
		byte[] bytes = data.data;
		int bpl = data.bytesPerLine;
		java.util.stream.IntStream.range(0, h).parallel().forEach(y -> {
			int line = y * scale * bpl;
			int offset = line;
			int src = (y0 + y) * stride + x0;
			for(int x = 0; x < w; x++) {
				int c = rgb[src + x];
				byte r = (byte)(c >> 16), g = (byte)(c >> 8), b = (byte)c;
				for(int dx = 0; dx < scale; dx++, offset += 4) {
					/* most significant byte first (as ImageData.getPixel): unused, red, green, blue */
					bytes[offset + 1] = r;
					bytes[offset + 2] = g;
					bytes[offset + 3] = b;
				}
			}
			for(int dy = 1; dy < scale; dy++)
				System.arraycopy(bytes, line, bytes, line + dy * bpl, sw * 4);
		});
		return data;
	}

	/* The mean colour of each block of scale x scale pixels of the image data */
	private static int[] average(ImageData data, int scale, int width, int height) {

		PaletteData palette = data.palette;
		if(!(palette.isDirect && (data.depth == 32 || data.depth == 24)))
			return averageRGB(toRGB(data), data.width, scale, width, height);
		int bpp = data.depth / 8, bpl = data.bytesPerLine, n = scale * scale;
		byte[] bytes = data.data;
		int rm = palette.redMask, gm = palette.greenMask, bm = palette.blueMask;
		int rs = palette.redShift, gs = palette.greenShift, bs = palette.blueShift;
		int[] result = new int[width * height];
		java.util.stream.IntStream.range(0, height).parallel().forEach(y -> {
			for(int x = 0; x < width; x++) {
				int r = 0, g = 0, b = 0;
				for(int dy = 0; dy < scale; dy++) {
					int offset = (y * scale + dy) * bpl + x * scale * bpp;
					for(int dx = 0; dx < scale; dx++, offset += bpp) {
						int pixel = 0;
						for(int k = 0; k < bpp; k++)
							pixel = (pixel << 8) | (bytes[offset + k] & 0xff);
						r += shift(pixel & rm, rs);
						g += shift(pixel & gm, gs);
						b += shift(pixel & bm, bs);
					}
				}
				result[y * width + x] = 0xff000000 | (r + n / 2) / n << 16 | (g + n / 2) / n << 8 | (b + n / 2) / n;
			}
		});
		return result;
	}

	/* The mean colour of each block of scale x scale pixels */
	private static int[] averageRGB(int[] rgb, int scaledWidth, int scale, int width, int height) {

		int n = scale * scale;
		int[] result = new int[width * height];
		for(int y = 0; y < height; y++)
			for(int x = 0; x < width; x++) {
				int r = 0, g = 0, b = 0;
				for(int dy = 0; dy < scale; dy++) {
					int offset = (y * scale + dy) * scaledWidth + x * scale;
					for(int dx = 0; dx < scale; dx++) {
						int c = rgb[offset + dx];
						r += c >> 16 & 0xff;
						g += c >> 8 & 0xff;
						b += c & 0xff;
					}
				}
				result[y * width + x] = 0xff000000 | (r + n / 2) / n << 16 | (g + n / 2) / n << 8 | (b + n / 2) / n;
			}
		return result;
	}

	/** Returns the pixels of the image data as RGB values (0xffRRGGBB). */
	public static int[] toRGB(ImageData data) {

		int width = data.width, height = data.height;
		int[] rgb = new int[width * height];
		PaletteData palette = data.palette;
		if(palette.isDirect && (data.depth == 32 || data.depth == 24)) {
			/* Fast: the bytes of the pixels (most significant first, as ImageData.getPixel) with the masks of the palette */
			int bpp = data.depth / 8, bpl = data.bytesPerLine;
			byte[] bytes = data.data;
			int rm = palette.redMask, gm = palette.greenMask, bm = palette.blueMask;
			int rs = palette.redShift, gs = palette.greenShift, bs = palette.blueShift;
			java.util.stream.IntStream.range(0, height).parallel().forEach(y -> {
				int offset = y * bpl;
				for(int x = 0; x < width; x++, offset += bpp) {
					int pixel = 0;
					for(int b = 0; b < bpp; b++)
						pixel = (pixel << 8) | (bytes[offset + b] & 0xff);
					rgb[y * width + x] = 0xff000000 | shift(pixel & rm, rs) << 16 | shift(pixel & gm, gs) << 8 | shift(pixel & bm, bs);
				}
			});
		} else {
			for(int y = 0; y < height; y++)
				for(int x = 0; x < width; x++) {
					RGB c = palette.getRGB(data.getPixel(x, y));
					rgb[y * width + x] = 0xff000000 | c.red << 16 | c.green << 8 | c.blue;
				}
		}
		return rgb;
	}

	/* A shift of PaletteData (negative: left) */
	private static int shift(int value, int shift) {

		return shift < 0 ? value >>> -shift : value << shift;
	}

	/**
	 * Sets the pixels of an 8-bit image which differ from the original RGB
	 * rendering to the index of the nearest color of its lookup table (as Java2D
	 * does when drawing on an image with an IndexColorModel).
	 */
	static void setNearestIndices(byte[] pixels, int[] before, int[] after, java.awt.image.IndexColorModel cm) {

		int n = cm.getMapSize();
		int[] lut = new int[n];
		cm.getRGBs(lut);
		Map<Integer, Integer> cache = new HashMap<Integer, Integer>();
		for(int i = 0; i < pixels.length; i++) {
			int c = after[i] & 0xffffff;
			if(c == (before[i] & 0xffffff))
				continue;
			Integer index = cache.get(c);
			if(index == null) {
				int r = c >> 16 & 0xff, g = c >> 8 & 0xff, b = c & 0xff;
				int best = 0;
				long bestDistance = Long.MAX_VALUE;
				for(int k = 0; k < n; k++) {
					int dr = r - (lut[k] >> 16 & 0xff), dg = g - (lut[k] >> 8 & 0xff), db = b - (lut[k] & 0xff);
					long d = (long)dr * dr + (long)dg * dg + (long)db * db;
					if(d < bestDistance) {
						bestDistance = d;
						best = k;
					}
				}
				index = best;
				cache.put(c, index);
			}
			pixels[i] = (byte)index.intValue();
		}
	}
}
