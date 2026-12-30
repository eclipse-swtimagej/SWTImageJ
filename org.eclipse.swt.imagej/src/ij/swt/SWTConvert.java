package ij.swt;

import java.awt.Graphics;
import java.awt.HeadlessException;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.DirectColorModel;
import java.awt.image.IndexColorModel;
import java.awt.image.WritableRaster;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Device;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.PaletteData;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.Rectangle;

import ij.ImageJ;

/**
 * Conversions between AWT and SWT: colours, fonts, rectangles, mouse events and
 * images.
 *
 * Taken from SWTUtils of the JFreeChart SWT bridge
 * (https://github.com/jfree/swtgraphics2d, EPL 2.0), (C) Copyright 2006-2021,
 * by Henry Proudhon and Contributors. Original author: Henry Proudhon
 * (henry.proudhon AT mines-paristech.fr); contributors: David Gilbert, Cedric
 * Chabanois (resource pools), Ronnie Duan
 * (https://sourceforge.net/p/jfreechart/bugs/914/), Kevin Xu (parts of patch
 * https://sourceforge.net/p/jfreechart/patches/297/). The image conversions
 * are based on SWT snippet 156 (http://www.eclipse.org/swt/snippets/) with
 * improvements from
 * https://stackoverflow.com/questions/6498467/conversion-from-bufferedimage-to-swt-image
 * and
 * http://www.java2s.com/Code/Java/SWT-JFace-Eclipse/ConvertbetweenSWTImageandAWTBufferedImage.htm.
 */
public final class SWTConvert {

	private SWTConvert() {

	}

	/**
	 * The font family which Java uses for a logical font name (SansSerif, Serif,
	 * Monospaced, Dialog, DialogInput) on this platform, else the family itself.
	 * The native toolkits do not know the logical names (e.g., the ImageJ ROI
	 * labels are drawn with SansSerif): SWT would use a fallback font which looks
	 * different from (and smaller than) the AWT version of ImageJ.
	 */
	public static String physicalFamily(String family) {

		if(family == null)
			return null;
		String platform = SWT.getPlatform();
		boolean mac = "cocoa".equals(platform);
		boolean win = "win32".equals(platform);
		switch(family.toLowerCase(java.util.Locale.ROOT)) {
			case "sansserif":
			case "dialog":
				return mac ? "Lucida Grande" : win ? "Arial" : "DejaVu Sans";
			case "serif":
				return mac ? "Times" : win ? "Times New Roman" : "DejaVu Serif";
			case "monospaced":
			case "dialoginput":
				return mac ? "Menlo" : win ? "Courier New" : "DejaVu Sans Mono";
			default:
				return family;
		}
	}

	/**
	 * The data of an SWT font for an AWT font: the physical family, the style and
	 * the size in points converted with the resolution of the device.
	 *
	 * @param device
	 *            the SWT device to draw on (display or GC device)
	 */
	public static FontData toSwtFontData(Device device, java.awt.Font font) {

		FontData fontData = new FontData();
		fontData.setName(physicalFamily(font.getFamily()));
		// SWT and AWT share the same style constants
		fontData.setStyle(font.getStyle());
		// convert the font size (in pt for AWT) to the height for SWT
		int height = (int)Math.round(font.getSize() * 72.0 / device.getDPI().y);
		fontData.setHeight(height);
		return fontData;
	}

	/**
	 * An AWT font for an SWT font (family, style and size, adjusted to the
	 * different resolutions of SWT and AWT).
	 */
	public static java.awt.Font toAwtFont(Device device, Font font) {

		FontData fontData = font.getFontData()[0];
		int awtStyle = java.awt.Font.PLAIN;
		int swtStyle = fontData.getStyle();
		if((swtStyle & SWT.BOLD) != 0)
			awtStyle |= java.awt.Font.BOLD;
		if((swtStyle & SWT.ITALIC) != 0)
			awtStyle |= java.awt.Font.ITALIC;
		float fontSize = fontData.getHeight();
		if(device != null)
			fontSize = adjustFontSizeForDpi(device, fontSize);
		return new java.awt.Font(fontData.getName(), awtStyle, 1).deriveFont(fontSize);
	}

	private static float adjustFontSizeForDpi(Device device, float originalSize) {

		try {
			Point swtDpi = device.getDPI();
			int awtDpi = Toolkit.getDefaultToolkit().getScreenResolution();
			return originalSize * swtDpi.y / awtDpi;
		} catch(HeadlessException | NullPointerException e) {
			// the original size if the resolution is not available
			return originalSize;
		}
	}

	/** An AWT colour with the RGB values of an SWT colour */
	public static java.awt.Color toAwtColor(Color color) {

		return new java.awt.Color(color.getRed(), color.getGreen(), color.getBlue());
	}

	/**
	 * An SWT colour with the RGB values of an AWT colour (without a device, need not
	 * be disposed; the alpha is not used)
	 */
	public static Color toSwtColor(java.awt.Color color) {

		return new Color(color.getRed(), color.getGreen(), color.getBlue());
	}

	/** An SWT rectangle for an AWT rectangle (rounded to integers) */
	public static Rectangle toSwtRectangle(Rectangle2D rect2d) {

		return new Rectangle((int)Math.round(rect2d.getMinX()), (int)Math.round(rect2d.getMinY()), (int)Math.round(rect2d.getWidth()), (int)Math.round(rect2d.getHeight()));
	}

	/** An AWT rectangle for an SWT rectangle */
	public static java.awt.Rectangle toAwtRectangle(Rectangle rect) {

		return new java.awt.Rectangle(rect.x, rect.y, rect.width, rect.height);
	}

	/**
	 * An AWT mouse event for an SWT mouse event (button, position, the Ctrl, Shift,
	 * Alt and Command keys), for the code which still takes AWT events.
	 */
	public static MouseEvent toAwtMouseEvent(org.eclipse.swt.events.MouseEvent event) {

		int button = MouseEvent.NOBUTTON;
		switch(event.button) {
			case 1:
				button = MouseEvent.BUTTON1;
				break;
			case 2:
				button = MouseEvent.BUTTON2;
				break;
			case 3:
				button = MouseEvent.BUTTON3;
				break;
		}
		int modifiers = 0;
		if((event.stateMask & SWT.CTRL) != 0)
			modifiers |= InputEvent.CTRL_DOWN_MASK;
		if((event.stateMask & SWT.SHIFT) != 0)
			modifiers |= InputEvent.SHIFT_DOWN_MASK;
		if((event.stateMask & SWT.ALT) != 0)
			modifiers |= InputEvent.ALT_DOWN_MASK;
		if((event.stateMask & SWT.COMMAND) != 0)
			modifiers |= InputEvent.META_DOWN_MASK;
		return new MouseEvent(ImageJ.DUMMY_PANEL, event.hashCode(), event.time, modifiers, event.x, event.y, 1, false, button);
	}

	/**
	 * SWT image data as a buffered image of the type (e.g.,
	 * BufferedImage.TYPE_INT_RGB)
	 */
	public static BufferedImage convertToAWT(ImageData data, int type) {

		BufferedImage bufferedImage = convertToAWT(data);
		BufferedImage buff = new BufferedImage(bufferedImage.getWidth(), bufferedImage.getHeight(), type);
		Graphics g = buff.getGraphics();
		g.drawImage(bufferedImage, 0, 0, null);
		g.dispose();
		return buff;
	}

	/** SWT image data as a buffered image (the alpha data is not converted) */
	public static BufferedImage convertToAWT(ImageData data) {

		PaletteData palette = data.palette;
		if(palette.isDirect) {
			ColorModel colorModel = new DirectColorModel(data.depth, palette.redMask, palette.greenMask, palette.blueMask);
			BufferedImage bufferedImage = new BufferedImage(colorModel, colorModel.createCompatibleWritableRaster(data.width, data.height), false, null);
			WritableRaster raster = bufferedImage.getRaster();
			int[] pixelArray = new int[3];
			for(int y = 0; y < data.height; y++) {
				for(int x = 0; x < data.width; x++) {
					RGB rgb = palette.getRGB(data.getPixel(x, y));
					pixelArray[0] = rgb.red;
					pixelArray[1] = rgb.green;
					pixelArray[2] = rgb.blue;
					raster.setPixels(x, y, 1, 1, pixelArray);
				}
			}
			return bufferedImage;
		}
		RGB[] rgbs = palette.getRGBs();
		byte[] red = new byte[rgbs.length];
		byte[] green = new byte[rgbs.length];
		byte[] blue = new byte[rgbs.length];
		for(int i = 0; i < rgbs.length; i++) {
			red[i] = (byte)rgbs[i].red;
			green[i] = (byte)rgbs[i].green;
			blue[i] = (byte)rgbs[i].blue;
		}
		IndexColorModel colorModel;
		if(data.transparentPixel != -1)
			colorModel = new IndexColorModel(data.depth, rgbs.length, red, green, blue, data.transparentPixel);
		else
			colorModel = new IndexColorModel(data.depth, rgbs.length, red, green, blue);
		BufferedImage bufferedImage = new BufferedImage(colorModel, colorModel.createCompatibleWritableRaster(data.width, data.height), false, null);
		WritableRaster raster = bufferedImage.getRaster();
		int[] pixelArray = new int[1];
		for(int y = 0; y < data.height; y++) {
			for(int x = 0; x < data.width; x++) {
				pixelArray[0] = data.getPixel(x, y);
				raster.setPixel(x, y, pixelArray);
			}
		}
		return bufferedImage;
	}

	/**
	 * An AWT image as SWT image data (with the transparency of buffered images with
	 * alpha)
	 *
	 * @return null if the size of the image is not known yet
	 */
	public static ImageData convertAWTImageToSWT(Image image) {

		if(image == null)
			throw new IllegalArgumentException("Null 'image' argument.");
		int w = image.getWidth(null);
		int h = image.getHeight(null);
		if(w == -1 || h == -1)
			return null;
		/* could also be a VolatileImage */
		boolean alpha = image instanceof BufferedImage bi && bi.getColorModel().hasAlpha();
		BufferedImage bi = new BufferedImage(w, h, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
		Graphics g = bi.getGraphics();
		g.drawImage(image, 0, 0, null);
		g.dispose();
		return convertToSWT(bi);
	}

	/**
	 * A buffered image as SWT image data (direct, indexed and other colour models,
	 * with alpha)
	 */
	public static ImageData convertToSWT(BufferedImage bufferedImage) {

		ColorModel cm = bufferedImage.getColorModel();
		if(cm instanceof DirectColorModel colorModel) {
			PaletteData palette = new PaletteData(colorModel.getRedMask(), colorModel.getGreenMask(), colorModel.getBlueMask());
			ImageData data = new ImageData(bufferedImage.getWidth(), bufferedImage.getHeight(), colorModel.getPixelSize(), palette);
			boolean alpha = colorModel.hasAlpha();
			for(int y = 0; y < data.height; y++) {
				for(int x = 0; x < data.width; x++) {
					int rgb = bufferedImage.getRGB(x, y);
					data.setPixel(x, y, palette.getPixel(new RGB((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF)));
					if(alpha)
						data.setAlpha(x, y, (rgb >>> 24) & 0xFF);
				}
			}
			return data;
		} else if(cm instanceof IndexColorModel colorModel) {
			int size = colorModel.getMapSize();
			byte[] reds = new byte[size];
			byte[] greens = new byte[size];
			byte[] blues = new byte[size];
			colorModel.getReds(reds);
			colorModel.getGreens(greens);
			colorModel.getBlues(blues);
			RGB[] rgbs = new RGB[size];
			for(int i = 0; i < rgbs.length; i++)
				rgbs[i] = new RGB(reds[i] & 0xFF, greens[i] & 0xFF, blues[i] & 0xFF);
			PaletteData palette = new PaletteData(rgbs);
			ImageData data = new ImageData(bufferedImage.getWidth(), bufferedImage.getHeight(), colorModel.getPixelSize(), palette);
			data.transparentPixel = colorModel.getTransparentPixel();
			WritableRaster raster = bufferedImage.getRaster();
			int[] pixelArray = new int[1];
			for(int y = 0; y < data.height; y++) {
				for(int x = 0; x < data.width; x++) {
					raster.getPixel(x, y, pixelArray);
					data.setPixel(x, y, pixelArray[0]);
				}
			}
			return data;
		} else if(cm != null) {
			/* other colour models (e.g., TYPE_3BYTE_BGR, TYPE_4BYTE_ABGR, gray) */
			boolean alpha = cm.hasAlpha();
			PaletteData palette = new PaletteData(0xFF0000, 0x00FF00, 0x0000FF);
			ImageData data = new ImageData(bufferedImage.getWidth(), bufferedImage.getHeight(), 24, palette);
			for(int y = 0; y < data.height; y++) {
				for(int x = 0; x < data.width; x++) {
					int rgb = bufferedImage.getRGB(x, y);
					data.setPixel(x, y, rgb & 0xFFFFFF);
					if(alpha)
						data.setAlpha(x, y, (rgb >>> 24) & 0xFF);
				}
			}
			return data;
		}
		return null;
	}
}
