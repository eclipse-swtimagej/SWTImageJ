package ij.gui;

import java.io.IOException;

import ij.ImagePlus;
import ij.ImageStack;

/**
 * The full resolution behind an image that holds a lower resolution of a volume (a stack),
 * e.g. the levels of a multi-resolution pyramid (OME-Zarr). The image is used for the
 * display; analyses that need the full resolution (e.g. 3D measurements) read blocks of
 * level 0 (or of a finer level) from the provider. Level 0 is the full resolution.
 * <p>
 * Implemented by the viewport provider of the image (see
 * ImagePlus.setViewportProvider()), see of(ImagePlus). Images without such a provider are
 * not affected: they are their own full resolution.
 * <p>
 * The channels and frames are those of the image; the levels can be smaller in x, y and z.
 * Positions map with the downsampling factors: voxel x of level 0 is x /
 * getDownsample(l)[0] in level l and x / getImageDownsample()[0] in the image (likewise
 * y and z). The voxel size of level 0 is that of the image divided by
 * getImageDownsample().
 */
public interface VolumeProvider {

	/** The number of levels (1 or more). */
	int getLevelCount();

	/** The width of a level in voxels. */
	int getWidth(int level);

	/** The height of a level in voxels. */
	int getHeight(int level);

	/** The number of z planes of a level. */
	int getDepth(int level);

	/**
	 * Level-0 voxels per voxel of a level along x, y and z, e.g. {4, 4, 1} for a level reduced
	 * four times in x and y but not in z ({1, 1, 1} for level 0).
	 */
	double[] getDownsample(int level);

	/**
	 * Level-0 voxels per voxel (pixel and slice) of the image along x, y and z, e.g. {16, 16, 1}
	 * if the image is a level 16 times smaller in x and y with all planes.
	 */
	double[] getImageDownsample();

	/** 8, 16, 32 (float), 64 (double) or 24 (RGB): the type of the processors of readBlock(). */
	int getBitDepth();

	/**
	 * The size {w, h, d} of the blocks (chunks, tiles) in which a level is stored: blocks at
	 * multiples of it are read efficiently.
	 */
	int[] getBlockSize(int level);

	/**
	 * Reads a block of a level: d planes of w x h voxels at (x, y, z), inside of the level, of
	 * one channel and frame. May be called from several threads at once.
	 *
	 * @param c the channel (0-based)
	 * @param t the frame (0-based)
	 * @return a stack of d processors (w x h) of the bit depth (see getBitDepth())
	 */
	ImageStack readBlock(int level, int c, int t, int x, int y, int z, int w, int h, int d) throws IOException;

	/**
	 * The volume provider of an image (its viewport provider if it is one, and only while it
	 * matches the image, see ImagePlus.getViewportProvider()) or null.
	 */
	static VolumeProvider of(ImagePlus imp) {

		ViewportProvider p = imp != null ? imp.getViewportProvider() : null;
		return p instanceof VolumeProvider ? (VolumeProvider)p : null;
	}
}
