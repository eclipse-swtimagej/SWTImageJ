package ij.gui;

import ij.process.ImageProcessor;

/**
 * A source of finer pixels for the display of an image, e.g. the levels of a
 * multi-resolution pyramid (see ImagePlus.setViewportProvider()). The image holds
 * an overview (a lower resolution in memory, used for ROIs and measurements); when
 * the view is zoomed in, the canvas asks the provider for more samples per image
 * pixel than the image has, up to getMaxDetail(). The canvas applies the LUT, the
 * display range and the threshold of the image (or of each channel of a composite
 * image) to the returned pixels.
 * <p>
 * The methods are called on the display thread: getViewportPixels() must not wait
 * long. A provider that loads pixels (from a file or the network) returns what is
 * available (e.g. a coarser level), loads the rest in the background, then increments
 * its version and calls repaint() of the canvas.
 */
public interface ViewportProvider {

	/**
	 * The largest number of samples per image pixel (along x and y) the provider can
	 * give, e.g. 16 if the full resolution is 16 times the size of the image.
	 */
	double getMaxDetail();

	/**
	 * The pixels of one channel for the region (x, y, w, h) of the image (in pixels of
	 * the image), sampled to vw x vh pixels: a processor of the type of the image
	 * (8, 16, 32 or 64-bit, RGB). Returns null to sample the image itself.
	 *
	 * @param c the channel (0-based)
	 * @param z the slice (0-based)
	 * @param t the frame (0-based)
	 */
	ImageProcessor getViewportPixels(int c, int z, int t, int x, int y, int w, int h, int vw, int vh);

	/** Changes when the provider has new pixels: the canvas samples the view again. */
	long getVersion();

	/**
	 * For the status bar: the value at (x, y) of the image (fractional pixel coordinates of
	 * the image) from the finest pixels the provider has without waiting, as {value, x, y,
	 * detail}: x and y in pixels of the full resolution, detail the samples per image pixel
	 * of the pixels the value is from (e.g. getMaxDetail() for the full resolution). The
	 * value is the raw pixel value (8 or 16-bit), the float value (32-bit), the double value
	 * (64-bit) or the RGB value as an int. Null if the provider has no such value (the image is used).
	 */
	default double[] getPixelValue(int c, int z, int t, double x, double y) {

		return null;
	}

	/**
	 * Called with false when the image stops using the provider because the image was
	 * changed (e.g. by a filter): the provider can stop loading and free its caches. Called
	 * with true when the image uses it again (e.g. after Edit > Undo).
	 */
	default void setActive(boolean active) {
	}
}
