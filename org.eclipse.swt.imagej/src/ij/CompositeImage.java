package ij;

import java.awt.Color;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferInt;
import java.awt.image.DirectColorModel;
import java.awt.image.IndexColorModel;
import java.awt.image.MemoryImageSource;
import java.awt.image.Raster;
import java.awt.image.SampleModel;
import java.awt.image.WritableRaster;

import org.eclipse.swt.graphics.Device;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.PaletteData;
import org.eclipse.swt.widgets.Display;

import ij.io.FileInfo;
import ij.plugin.frame.Channels;
import ij.plugin.frame.ContrastAdjuster;
import ij.process.ColorProcessor;
import ij.process.ImageProcessor;
import ij.process.LUT;

public class CompositeImage extends ImagePlus {

	/** Display modes (note: TRANSPARENT mode has not yet been implemented) */
	public static final int COMPOSITE = 1, COLOR = 2, GRAYSCALE = 3,
			TRANSPARENT = 4;
	public static final int MAX_CHANNELS = 8;
	public static final Color[] colors = {Color.red, Color.green, Color.blue, Color.white, Color.cyan, Color.magenta, Color.yellow, Color.white};
	int[] rgbPixels;
	boolean newPixels;
	MemoryImageSource imageSource;
	Image awtImage;
	WritableRaster rgbRaster;
	SampleModel rgbSampleModel;
	BufferedImage rgbImage;
	ColorModel rgbCM;
	ImageProcessor[] cip;
	LUT[] lut;
	int currentChannel = -1;
	int previousChannel;
	int currentSlice = 1;
	int currentFrame = 1;
	boolean singleChannel;
	/* Counts the updates of the display (channels, LUTs, display ranges, mode, position): the key of the viewport image */
	private volatile int displayVersion;
	boolean[] active = new boolean[MAX_CHANNELS];
	int mode = COLOR;
	int bitDepth;
	double[] displayRanges;
	byte[][] channelLuts;
	boolean customLuts;
	boolean syncChannels;
	org.eclipse.swt.graphics.Image rgbSwtImage;
	org.eclipse.swt.graphics.Image swtImage;

	public CompositeImage(ImagePlus imp) {

		this(imp, COLOR);
	}

	public CompositeImage(ImagePlus imp, int mode) {

		if(mode < COMPOSITE || mode > GRAYSCALE)
			mode = COLOR;
		this.mode = mode;
		int channels = imp.getNChannels();
		bitDepth = getBitDepth();
		if(IJ.debugMode)
			IJ.log("CompositeImage: " + imp + " " + mode + " " + channels);
		ImageStack stack2;
		boolean isRGB = imp.getBitDepth() == 24;
		if(isRGB) {
			if(imp.getImageStackSize() > 1)
				throw new IllegalArgumentException("RGB stacks not supported");
			stack2 = getRGBStack(imp);
		} else
			stack2 = imp.getImageStack();
		int stackSize = stack2.getSize();
		if(channels == 1 && isRGB)
			channels = 3;
		if(channels == 1 && stackSize <= MAX_CHANNELS && !imp.dimensionsSet)
			channels = stackSize;
		if(channels < 1 || (stackSize % channels) != 0)
			throw new IllegalArgumentException("stacksize not multiple of channels");
		if(mode == COMPOSITE && channels > MAX_CHANNELS)
			this.mode = COLOR;
		compositeImage = true;
		int z = imp.getNSlices();
		int t = imp.getNFrames();
		if(channels == stackSize || channels * z * t != stackSize)
			setDimensions(channels, stackSize / channels, 1);
		else
			setDimensions(channels, z, t);
		setStack(imp.getTitle(), stack2);
		setCalibration(imp.getCalibration());
		FileInfo fi = imp.getOriginalFileInfo();
		if(fi != null) {
			displayRanges = fi.displayRanges;
			channelLuts = fi.channelLuts;
		}
		setFileInfo(fi);
		Object info = imp.getProperty("Info");
		if(info != null)
			setProperty("Info", imp.getProperty("Info"));
		setProperties(imp.getPropertiesAsArray());
		if(mode == COMPOSITE) {
			for(int i = 0; i < MAX_CHANNELS; i++)
				active[i] = true;
		} else
			active[0] = true;
		// if (!(channels==3&&stackSize==3))
		setRoi(imp.getRoi());
		setOverlay(imp.getOverlay());
		if(channels != stackSize)
			setOpenAsHyperStack(true);
	}

	@Override
	/*
	 * The AWT image is only created if it's requested (e.g., by a plugin or to save the
	 * image), the canvas paints the SWT image. The field img isn't set: else
	 * updateImage() doesn't update the SWT image.
	 */
	public Image getImage() {

		return inUiThread(() -> {
			updateImage(true);
			if(ip == null)
				return null;
			if(mode != IJ.COMPOSITE || rgbPixels == null)
				return ip.createImage();
			/* A copy: the next update changes rgbPixels */
			DataBuffer dataBuffer = new DataBufferInt(rgbPixels.clone(), width * height, 0);
			WritableRaster raster = Raster.createWritableRaster(getRGBSampleModel(), dataBuffer, null);
			return new BufferedImage(rgbCM, raster, false, null);
		});
	}

	@Override
	public org.eclipse.swt.graphics.Image getSwtImage() {

		/* Also if it has been disposed (see ImagePlus.getSwtImage()) */
		org.eclipse.swt.graphics.Image image = imgSwt;
		if(image == null || image.isDisposed()) {
			updateImage(true);
			image = imgSwt;
		}
		return image;
	}

	@Override
	/*
	 * public org.eclipse.swt.graphics.Image getSwtImage(Display shellDisplay) { if
	 * (imgSwt==null) updateImage(); return swtImage; }
	 */
	public void updateChannelAndDraw() {

		if(!customLuts)
			singleChannel = true;
		updateAndDraw();
	}

	public void updateAllChannelsAndDraw() {

		if(mode != COMPOSITE)
			updateChannelAndDraw();
		else {
			syncChannels = true;
			singleChannel = false;
			updateAndDraw();
		}
	}

	@Override
	public ImageProcessor getChannelProcessor() {

		if(cip != null && currentChannel != -1)
			return cip[currentChannel];
		else
			return getProcessor();
	}

	synchronized void setup(int channels, ImageStack stack2) {

		if(stack2 != null && stack2.getSize() > 0 && (stack2.getProcessor(1) instanceof ColorProcessor)) { // RGB?
			cip = null;
			lut = null;
			return;
		}
		setupLuts(channels);
		if(mode == COMPOSITE) {
			cip = new ImageProcessor[channels];
			for(int i = 0; i < channels; ++i) {
				cip[i] = stack2.getProcessor(i + 1);
				cip[i].setLut(lut[i]);
			}
			currentSlice = currentFrame = 1;
		}
	}

	void setupLuts(int channels) {

		if(ip == null)
			return;
		if(lut == null || lut.length < channels) {
			if(displayRanges != null && channels != displayRanges.length / 2)
				displayRanges = null;
			if(displayRanges == null && ip.getMin() == 0.0 && ip.getMax() == 0.0)
				ip.resetMinAndMax();
			lut = new LUT[channels];
			LUT lut2 = channels > MAX_CHANNELS ? createLutFromColor(Color.white) : null;
			for(int i = 0; i < channels; ++i) {
				if(channelLuts != null && i < channelLuts.length) {
					lut[i] = createLutFromBytes(channelLuts[i]);
					customLuts = true;
				} else if(i < MAX_CHANNELS)
					lut[i] = createLutFromColor(colors[i]);
				else
					lut[i] = (LUT)lut2.clone();
				if(displayRanges != null) {
					lut[i].min = displayRanges[i * 2];
					lut[i].max = displayRanges[i * 2 + 1];
				} else {
					lut[i].min = ip.getMin();
					lut[i].max = ip.getMax();
				}
			}
			displayRanges = null;
		}
	}

	public void resetDisplayRanges() {

		int channels = getNChannels();
		if(lut == null)
			setupLuts(channels);
		ImageStack stack2 = getImageStack();
		if(lut == null || channels != lut.length || channels > stack2.getSize() || channels > MAX_CHANNELS)
			return;
		for(int i = 0; i < channels; ++i) {
			ImageProcessor ip2 = stack2.getProcessor(i + 1);
			ip2.resetMinAndMax();
			lut[i].min = ip2.getMin();
			lut[i].max = ip2.getMax();
		}
	}

	public void updateAndDraw() {

		if(win == null) {
			img = null;
			if(imgSwt != null && !imgSwt.isDisposed()) {
				// imgSwt.dispose();
			}
			imgSwt = null;
			return;
		}
		updateImage();
		if(win != null)
			notifyListeners(UPDATED);
		/* Changed for SWT. Else a deadlock occurs (thread is locking in synchronized method) */
		if(IJ.isMacro() == false)
			draw();
	}

	/*
	 * This method is called by ImageCanvas.paint() to
	 * update the RGB version of this composite image
	 * when the are changes to the pixel values, the
	 * LUTs or the display mode.
	 */
	@Override
	public synchronized void updateImage() {

		updateImage(!isLargeDisplay());
	}

	/*
	 * full: the display image of the whole image (the RGB pixels of the channels mixed, the SWT
	 * image). Else (a large image, see ImageCanvas.isLargeImage()) only the state of the channels
	 * is updated: the window draws the visible region (getViewportComposite()), the whole image
	 * is created when it is requested (getImage(), getSwtImage()).
	 */
	private synchronized void updateImage(boolean full) {

		displayVersion++;
		if(!full)
			releaseDisplayImage();
		int imageSize = width * height;
		int nChannels = getNChannels();
		int redValue, greenValue, blueValue;
		int ch = getChannel();
		// IJ.log("updateImage: "+ch+"/"+nChannels+" "+currentSlice+" "+currentFrame);
		if(ch > nChannels)
			ch = nChannels;
		boolean newChannel = false;
		if(ch - 1 != currentChannel) {
			previousChannel = currentChannel;
			currentChannel = ch - 1;
			newChannel = true;
		}
		ImageProcessor ip = getProcessor();
		if(mode != COMPOSITE) {
			if(newChannel) {
				setupLuts(nChannels);
				LUT cm = lut[currentChannel];
				if(ip != null && !(ip instanceof ColorProcessor)) {
					if(mode == COLOR)
						ip.setLut(cm);
					if(!(cm.min == 0.0 && cm.max == 0.0))
						ip.setMinAndMax(cm.min, cm.max);
				}
				if(!IJ.isMacro())
					ContrastAdjuster.update();
				for(int i = 0; i < MAX_CHANNELS; i++)
					active[i] = i == currentChannel ? true : false;
				Channels.updateChannels();
			}
			if(ip != null && full) {
				// img = ip.createImage();
				/*
				 * if (imgSwt != null && !imgSwt.isDisposed()) {
				 * imgSwt.dispose();
				 * }
				 */
				imgSwt = ip.createSwtImage();
			}
			return;
		}
		if(nChannels == 1) {
			cip = null;
			rgbPixels = null;
			awtImage = null;
			if(swtImage != null && !swtImage.isDisposed()) {
				disposeSwt(swtImage);
				swtImage = null;
			}
			if(ip != null && full) {
				// img = ip.createImage();
				/*
				 * if (imgSwt != null && !imgSwt.isDisposed()) {
				 * imgSwt.dispose();
				 * }
				 */
				imgSwt = ip.createSwtImage();
			}
			return;
		}
		if(cip == null || cip[0].getWidth() != width || cip[0].getHeight() != height || getBitDepth() != bitDepth) {
			setup(nChannels, getImageStack());
			rgbPixels = null;
			rgbSampleModel = null;
			if(currentChannel >= nChannels) {
				setSlice(1);
				currentChannel = 0;
				newChannel = true;
			}
			bitDepth = getBitDepth();
		}
		if(newChannel) {
			getProcessor().setMinAndMax(cip[currentChannel].getMin(), cip[currentChannel].getMax());
			if(!IJ.isMacro())
				ContrastAdjuster.update();
		}
		// IJ.log(nChannels+" "+ch+" "+currentChannel+" "+newChannel);
		if(getSlice() != currentSlice || getFrame() != currentFrame) {
			currentSlice = getSlice();
			currentFrame = getFrame();
			int position = getStackIndex(1, currentSlice, currentFrame);
			if(cip == null)
				return;
			for(int i = 0; i < nChannels; ++i)
				cip[i].setPixels(getImageStack().getProcessor(position + i).getPixels());
		}
		if(!full) {
			/* The state which the mixing below sets, without the RGB pixels of the whole image */
			if(cip == null)
				return;
			cip[currentChannel].setMinAndMax(ip.getMin(), ip.getMax());
			syncChannelRanges();
			singleChannel = false;
			return;
		}
		if(rgbPixels == null) {
			rgbPixels = new int[imageSize];
			newPixels = true;
			imageSource = null;
			rgbRaster = null;
			rgbImage = null;
			if(rgbSwtImage != null && !rgbSwtImage.isDisposed()) {
				disposeSwt(rgbSwtImage);
			}
			rgbSwtImage = null;
		}
		cip[currentChannel].setMinAndMax(ip.getMin(), ip.getMax());
		int projectionMode = getProjectionMode();
		long t0 = IJ.debugMode ? System.nanoTime() : 0L;
		if(singleChannel && nChannels <= 3) {
			switch(currentChannel) {
				case 0:
					cip[0].updateComposite(rgbPixels, ImageProcessor.UPDATE_RED);
					break;
				case 1:
					cip[1].updateComposite(rgbPixels, ImageProcessor.UPDATE_GREEN);
					break;
				case 2:
					cip[2].updateComposite(rgbPixels, ImageProcessor.UPDATE_BLUE);
					break;
			}
		} else if(projectionMode == ImageProcessor.INVERT_PROJECTION) {
			makeInvertedComposite(cip, width, height, active, rgbPixels);
		} else {
			if(cip == null)
				return;
			syncChannelRanges();
			/* 8 and 16 bit: all channels block by block (the same pixels as channel by channel) */
			boolean mixed = nChannels <= cip.length && ImageProcessor.updateComposites(java.util.Arrays.copyOf(cip, nChannels), java.util.Arrays.copyOf(active, nChannels), projectionMode, rgbPixels);
			if(!mixed) {
				if(active[0])
					cip[0].updateComposite(rgbPixels, ImageProcessor.SET_FIRST_CHANNEL);
				else {
					int fill = projectionMode == ImageProcessor.MIN_PROJECTION ? 0xffffff : 0;
					for(int i = 1; i < imageSize; i++)
						rgbPixels[i] = fill;
				}
				if(cip == null || nChannels > cip.length)
					return;
				for(int i = 1; i < nChannels; i++)
					if(active[i])
						cip[i].updateComposite(rgbPixels, projectionMode);
			}
		}
		if(IJ.debugMode)
			IJ.log("" + (System.nanoTime() - t0) / 1000L);
		// createBufferedImage(); Changed for SWT!
		createImageSwt();
		if(img == null && awtImage != null) {
			img = awtImage;
		}
		if(img == null && swtImage != null) {
			imgSwt = swtImage;
		}
		singleChannel = false;
	}

	/* The projection of the channels (property "CompositeProjection"): sum (default), max, min or invert */
	private int getProjectionMode() {

		int projectionMode = ImageProcessor.SUM_PROJECTION;
		String prop = getProp("CompositeProjection");
		if(prop != null) {
			if(prop.contains("Max") || prop.contains("max"))
				projectionMode = ImageProcessor.MAX_PROJECTION;
			else if(prop.contains("Min") || prop.contains("min"))
				projectionMode = ImageProcessor.MIN_PROJECTION;
			else if(prop.contains("Invert") || prop.contains("invert"))
				projectionMode = ImageProcessor.INVERT_PROJECTION;
		}
		return projectionMode;
	}

	/* All channels with the display range of the current one (updateAllChannelsAndDraw()) */
	private void syncChannelRanges() {

		if(!syncChannels || cip == null)
			return;
		ImageProcessor ip2 = getProcessor();
		double min = ip2.getMin(), max = ip2.getMax();
		for(int i = 0; i < getNChannels() && i < cip.length; i++) {
			cip[i].setMinAndMax(min, max);
			lut[i].min = min;
			lut[i].max = max;
		}
		syncChannels = false;
	}

	/* A large image: the SWT image of the whole image (created on request) is outdated */
	private void releaseDisplayImage() {

		org.eclipse.swt.graphics.Image old = imgSwt;
		imgSwt = null;
		if(old != null && old != swtImage && old != rgbSwtImage)
			disposeSwt(old);
	}

	/**
	 * Counts the updates of the display (channels, LUTs, display ranges, mode, position). The
	 * window draws the viewport image again when it changes.
	 */
	public int getDisplayVersion() {

		return displayVersion;
	}

	/**
	 * The viewport of a composite in the composite mode: the region (x, y, w, h) of the image,
	 * each channel sampled to vw x vh pixels (nearest neighbour, see
	 * ImageCanvas.getViewportProcessor()) and the channels mixed as in updateImage() (sum, max,
	 * min or inverted, the active channels). Returns null in the other modes, with one channel or
	 * RGB stacks: then the processor is drawn.
	 */
	public synchronized ImageProcessor getViewportComposite(int x, int y, int w, int h, int vw, int vh) {

		return getViewportComposite(x, y, w, h, vw, vh, false);
	}

	/**
	 * As getViewportComposite(x, y, w, h, vw, vh); with maximum each channel is sampled with the
	 * maximum of the covered pixels (see ImageCanvas.setViewportMaximum()) before it is mixed.
	 */
	public synchronized ImageProcessor getViewportComposite(int x, int y, int w, int h, int vw, int vh, boolean maximum) {

		int nChannels = getNChannels();
		if(mode != COMPOSITE || nChannels == 1 || cip == null || nChannels > cip.length)
			return null;
		syncChannelRanges();
		int projectionMode = getProjectionMode();
		/*
		 * 8 and 16 bit channels in memory: sampled and mixed in one pass row by row (the same
		 * pixels as below, without a sampled copy of each channel)
		 */
		if(getViewportProvider() == null && !(maximum && (w > vw || h > vh)) && projectionMode != ImageProcessor.INVERT_PROJECTION) {
			int[] rgb = new int[vw * vh];
			ImageProcessor[] channels = java.util.Arrays.copyOf(cip, nChannels);
			if(ImageProcessor.updateCompositesSampled(channels, java.util.Arrays.copyOf(active, nChannels), projectionMode, rgb, ij.gui.ImageCanvas.viewportColumns(x, w, vw), ij.gui.ImageCanvas.viewportRows(y, h, vh, width)))
				return new ColorProcessor(vw, vh, rgb);
		}
		ImageProcessor[] vcip = new ImageProcessor[nChannels];
		for(int i = 0; i < nChannels; i++) {
			/* The inverted composite reads all channels */
			if(active[i] || projectionMode == ImageProcessor.INVERT_PROJECTION) {
				/* A viewport provider (e.g. a pyramid) gives finer pixels of the channel */
				ImageProcessor pp = getViewportProvider() != null ? ij.gui.ImageCanvas.getProviderViewport(this, cip[i], i, x, y, w, h, vw, vh) : null;
				vcip[i] = pp != null ? pp : ij.gui.ImageCanvas.getViewportProcessor(cip[i], x, y, w, h, vw, vh, maximum);
			}
		}
		int[] rgb = new int[vw * vh];
		if(projectionMode == ImageProcessor.INVERT_PROJECTION) {
			makeInvertedComposite(vcip, vw, vh, active, rgb);
		} else {
			if(active[0])
				vcip[0].updateComposite(rgb, ImageProcessor.SET_FIRST_CHANNEL);
			else if(projectionMode == ImageProcessor.MIN_PROJECTION)
				java.util.Arrays.fill(rgb, 0xffffff);
			for(int i = 1; i < nChannels; i++)
				if(active[i])
					vcip[i].updateComposite(rgb, projectionMode);
		}
		return new ColorProcessor(vw, vh, rgb);
	}

	// Creates multi-channel composite view with inverted LUTs
	// https://forum.image.sc/t/multi-channel-composite-view-with-inverted-luts-in-imagej-fiji/61163
	// Peter Haub, 12'2021
	private void makeInvertedComposite(ImageProcessor[] cip, int w, int h, boolean[] chnActive, int[] rgbPixels) {

		int bitDepth = getBitDepth();
		int nChn = getNChannels();
		int nChnActive = 0;
		for(int c = 0; c < nChn; c++) {
			if(chnActive[c])
				nChnActive++;
		}
		byte[][] in8 = null;
		short[][] in16 = null;
		float[][] in32 = null;
		double[][] in64 = null;
		switch(bitDepth) {
			case 8:
				in8 = new byte[nChn][];
				break;
			case 16:
				in16 = new short[nChn][];
				break;
			case 32:
				in32 = new float[nChn][];
				break;
			case 64:
				in64 = new double[nChn][];
				break;
		}
		double[] mins = new double[nChn];
		double[] maxs = new double[nChn];
		double[] scale = new double[nChn];
		LUT[] luts = getLuts();
		for(int c = 0; c < nChn; c++) {
			mins[c] = cip[c].getMin();
			maxs[c] = cip[c].getMax();
			scale[c] = (255.0 / (maxs[c] - mins[c]));
			switch(bitDepth) {
				case 8:
					in8[c] = (byte[])cip[c].getPixels();
					break;
				case 16:
					in16[c] = (short[])cip[c].getPixels();
					break;
				case 32:
					in32[c] = (float[])cip[c].getPixels();
					break;
				case 64:
					in64[c] = (double[])cip[c].getPixels();
					break;
			}
		}
		byte[][] p8 = in8;
		short[][] p16 = in16;
		float[][] p32 = in32;
		double[][] p64 = in64;
		int nActive = nChnActive;
		/* The pixels are independent: in parallel blocks, each with its own temporary arrays */
		ij.process.ImageProcessor.forRange(w * h, (from, to) -> {
			int[] v = new int[nChn];
			int[] r = new int[nChn];
			int[] g = new int[nChn];
			int[] b = new int[nChn];
			int sumR, sumG, sumB;
			int newR, newG, newB;
			for(int idx = from; idx < to; idx++) {
				for(int c = 0; c < nChn; c++) {
					switch(bitDepth) {
						case 8:
							v[c] = (int)Math.floor(((p8[c][idx] & 0xff) - mins[c]) * scale[c]);
							break;
						case 16:
							v[c] = (int)Math.floor(((p16[c][idx] & 0xffff) - mins[c]) * scale[c]);
							break;
						case 32:
							v[c] = (int)Math.floor((p32[c][idx] - mins[c]) * scale[c]);
							break;
						case 64:
							v[c] = (int)Math.floor((p64[c][idx] - mins[c]) * scale[c]);
							break;
					}
					v[c] = Math.min(v[c], 255);
					v[c] = Math.max(v[c], 0);
					r[c] = luts[c].getRed(v[c]);
					g[c] = luts[c].getGreen(v[c]);
					b[c] = luts[c].getBlue(v[c]);
				}
				// Modify 'composite merge' condition here
				sumR = sumG = sumB = 0;
				for(int c = 0; c < nChn; c++) {
					if(chnActive[c]) {
						sumR += r[c];
						sumG += g[c];
						sumB += b[c];
					}
				}
				newR = sumR - (nActive - 1) * 255;
				newG = sumG - (nActive - 1) * 255;
				newB = sumB - (nActive - 1) * 255;
				newR = Math.max(newR, 0);
				newG = Math.max(newG, 0);
				newB = Math.max(newB, 0);
				rgbPixels[idx] = newR * 256 * 256 + newG * 256 + newB;
			}
		});
	}

	void createImage() {

		if(imageSource == null) {
			rgbCM = new DirectColorModel(32, 0xff0000, 0xff00, 0xff);
			imageSource = new MemoryImageSource(width, height, rgbCM, rgbPixels, 0, width);
			imageSource.setAnimated(true);
			imageSource.setFullBufferUpdates(true);
			awtImage = Toolkit.getDefaultToolkit().createImage(imageSource);
			newPixels = false;
		} else if(newPixels) {
			imageSource.newPixels(rgbPixels, rgbCM, 0, width);
			newPixels = false;
		} else
			imageSource.newPixels();
	}

	void createSwtImage(Device device) {

		if(imageSource == null) {
			rgbCM = new DirectColorModel(32, 0xff0000, 0xff00, 0xff);
			imageSource = new MemoryImageSource(width, height, rgbCM, rgbPixels, 0, width);
			imageSource.setAnimated(true);
			imageSource.setFullBufferUpdates(true);
			swtImage = new org.eclipse.swt.graphics.Image(device, rgbImageData());
			newPixels = false;
		} else if(newPixels) {
			imageSource.newPixels(rgbPixels, rgbCM, 0, width);
			newPixels = false;
		} else
			imageSource.newPixels();
	}

	void createBufferedImage() {

		if(rgbSampleModel == null)
			rgbSampleModel = getRGBSampleModel();
		if(rgbRaster == null) {
			DataBuffer dataBuffer = new DataBufferInt(rgbPixels, width * height, 0);
			rgbRaster = Raster.createWritableRaster(rgbSampleModel, dataBuffer, null);
		}
		if(rgbImage == null)
			rgbImage = new BufferedImage(rgbCM, rgbRaster, false, null);
		awtImage = rgbImage;
	}

	/* Disposed in the user interface thread: it may paint this image at the moment */
	private static void disposeSwt(org.eclipse.swt.graphics.Image image) {

		if(image == null || image.isDisposed())
			return;
		Display display = Display.getDefault();
		if(display.getThread() == Thread.currentThread())
			image.dispose();
		else
			display.asyncExec(() -> {
				if(!image.isDisposed())
					image.dispose();
			});
	}

	/*
	 * The image data of the mixed RGB pixels as in ColorProcessor.createSwtImageData(): 32 bit
	 * (big endian), which SWT copies unchanged on macOS (24 bit with setPixels() is converted
	 * pixel by pixel, several times slower). Copied in parallel blocks for large images.
	 */
	private ImageData rgbImageData() {

		int size = width * height;
		byte[] data = new byte[size * 4];
		int[] rgb = rgbPixels;
		ImageProcessor.forRange(size, (from, to) -> java.nio.ByteBuffer.wrap(data, from * 4, (to - from) * 4).order(java.nio.ByteOrder.BIG_ENDIAN).asIntBuffer().put(rgb, from, to - from));
		return new ImageData(width, height, 32, new PaletteData(0xff0000, 0xff00, 0xff), 4, data);
	}

	void createImageSwt() {

		/*
		 * if (rgbSampleModel == null) rgbSampleModel = getRGBSampleModel(); if
		 * (rgbRaster == null) { DataBuffer dataBuffer = new DataBufferInt(pixels, width
		 * * height, 0); rgbRaster = Raster.createWritableRaster(rgbSampleModel,
		 * dataBuffer, null); }
		 */
		/*
		 * if (imageSwt == null) { //Constructs a new direct palette given the red,
		 * green and blue masks. PaletteData palette = new PaletteData(0xFF0000, 0xFF00,
		 * 0xFF); ImageData data = new ImageData(width, height, 24, palette); int[]
		 * pixelArray = new int[3]; for (int y = 0; y < data.height; y++) { for (int x =
		 * 0; x < data.width; x++) { rgbRaster.getPixel(x, y, pixelArray); int pixel =
		 * palette.getPixel(new RGB(pixelArray[0], pixelArray[1], pixelArray[2]));
		 * data.setPixel(x, y, pixel); } } imageSwt = new
		 * org.eclipse.swt.graphics.Image(device, data); }
		 */
		// if (rgbRaster == null) {
		if(rgbSwtImage != null) {
			if(rgbSwtImage.isDisposed() == false) {
				disposeSwt(rgbSwtImage);
			}
			rgbSwtImage = null;
		}
		// }
		// swtImage.dispose();
		if(swtImage != null && !swtImage.isDisposed()) {
			disposeSwt(swtImage);
		}
		swtImage = null;
		if(rgbSwtImage == null) {
			// int[] pixels = new int[width * height];
			// rgb.get(pixels);
			rgbSwtImage = new org.eclipse.swt.graphics.Image(Display.getDefault(), rgbImageData());
		}
		swtImage = rgbSwtImage;
	}

	SampleModel getRGBSampleModel() {

		rgbCM = new DirectColorModel(24, 0xff0000, 0xff00, 0xff);
		WritableRaster wr = rgbCM.createCompatibleWritableRaster(1, 1);
		SampleModel sampleModel = wr.getSampleModel();
		sampleModel = sampleModel.createCompatibleSampleModel(width, height);
		return sampleModel;
	}

	ImageStack getRGBStack(ImagePlus imp) {

		ImageProcessor ip = imp.getProcessor();
		int w = ip.getWidth();
		int h = ip.getHeight();
		int size = w * h;
		byte[] r = new byte[size];
		byte[] g = new byte[size];
		byte[] b = new byte[size];
		((ColorProcessor)ip).getRGB(r, g, b);
		ImageStack stack = new ImageStack(w, h);
		stack.addSlice("Red", r);
		stack.addSlice("Green", g);
		stack.addSlice("Blue", b);
		stack.setColorModel(ip.getDefaultColorModel());
		return stack;
	}

	public LUT createLutFromColor(Color color) {

		return LUT.createLutFromColor(color);
	}

	LUT createLutFromBytes(byte[] bytes) {

		if(bytes == null || bytes.length != 768)
			return createLutFromColor(Color.white);
		byte[] r = new byte[256];
		byte[] g = new byte[256];
		byte[] b = new byte[256];
		for(int i = 0; i < 256; i++)
			r[i] = bytes[i];
		for(int i = 0; i < 256; i++)
			g[i] = bytes[256 + i];
		for(int i = 0; i < 256; i++)
			b[i] = bytes[512 + i];
		return new LUT(r, g, b);
	}
	/** Returns the color used to display the image subtitle and "B&C" histogram. */
	/*
	 * public Color getChannelColor() { if (lut==null || mode==GRAYSCALE) return
	 * Color.black; IndexColorModel cm = lut[getChannelIndex()]; if (cm==null)
	 * return Color.black; int index = cm.getMapSize() - 1; int r =
	 * cm.getRed(index); int g = cm.getGreen(index); int b = cm.getBlue(index);
	 * //IJ.log(index+" "+r+" "+g+" "+b); if (r<100 || g<100 || b<100) return new
	 * Color(r, g, b); else return Color.black; }
	 */

	/** Returns the color used to display the image subtitle and "B&C" histogram. */
	public org.eclipse.swt.graphics.Color getChannelColor() {

		if(lut == null || mode == GRAYSCALE)
			return ij.swt.Color.black;
		IndexColorModel cm = lut[getChannelIndex()];
		if(cm == null)
			return ij.swt.Color.black;
		int index = cm.getMapSize() - 1;
		int r = cm.getRed(index);
		int g = cm.getGreen(index);
		int b = cm.getBlue(index);
		// IJ.log(index+" "+r+" "+g+" "+b);
		if(r < 100 || g < 100 || b < 100)
			return new org.eclipse.swt.graphics.Color(r, g, b);
		else
			return ij.swt.Color.black;
	}

	public ImageProcessor getProcessor(int channel) {

		if(cip == null || channel > cip.length)
			return null;
		else
			return cip[channel - 1];
	}

	public boolean[] getActiveChannels() {

		return active;
	}

	public synchronized void setMode(int mode) {

		if(mode < COMPOSITE || mode > GRAYSCALE)
			return;
		if(mode == COMPOSITE && getNChannels() > MAX_CHANNELS)
			mode = COLOR;
		if(!(mode == COMPOSITE && mode == this.mode)) {
			for(int i = 0; i < MAX_CHANNELS; i++)
				active[i] = true;
		}
		if(this.mode != COMPOSITE && mode == COMPOSITE)
			img = null;
		this.mode = mode;
		if(mode == COLOR || mode == GRAYSCALE) {
			if(cip != null) {
				for(int i = 0; i < cip.length; i++) {
					if(cip[i] != null)
						cip[i].setPixels(null);
					cip[i] = null;
				}
			}
			cip = null;
			rgbPixels = null;
			awtImage = null;
			if(swtImage != null && !swtImage.isDisposed()) {
				disposeSwt(swtImage);
			}
			swtImage = null;
			currentChannel = -1;
		}
		if(mode == GRAYSCALE || mode == TRANSPARENT)
			ip.setColorModel(ip.getDefaultColorModel());
		Channels.updateChannels();
	}

	public int getMode() {

		return mode;
	}

	public String getModeAsString() {

		switch(mode) {
			case COMPOSITE:
				return "composite";
			case COLOR:
				return "color";
			case GRAYSCALE:
				return "grayscale";
		}
		return "";
	}

	/* Returns the LUT used by the specified channel. */
	public LUT getChannelLut(int channel) {

		int channels = getNChannels();
		if(lut == null)
			setupLuts(channels);
		if(channel < 1 || channel > lut.length)
			throw new IllegalArgumentException("Channel out of range: " + channel);
		return lut[channel - 1];
	}

	/* Returns the LUT used by the current channel. */
	public LUT getChannelLut() {

		int c = getChannelIndex();
		return lut[c];
	}

	/* Returns a copy of this image's channel LUTs as an array. */
	public LUT[] getLuts() {

		int channels = getNChannels();
		if(lut == null)
			setupLuts(channels);
		LUT[] luts = new LUT[channels];
		for(int i = 0; i < channels; i++) {
			if(i < lut.length)
				luts[i] = (LUT)lut[i].clone();
			else
				luts[i] = (LUT)lut[0].clone();
		}
		return luts;
	}

	/* Sets the channel LUTs with clones of the LUTs in 'luts'. */
	public void setLuts(LUT[] luts) {

		int channels = getNChannels();
		if(lut == null)
			setupLuts(channels);
		if(luts == null || luts.length < channels)
			throw new IllegalArgumentException("Lut array is null or too small");
		for(int i = 0; i < channels; i++)
			setChannelLut(luts[i], i + 1);
	}

	/**
	 * Copies the LUTs and display mode of 'imp' to this image. Does nothing if
	 * 'imp' is not a CompositeImage or 'imp' and this image do not have the same
	 * number of channels.
	 */
	public synchronized void copyLuts(ImagePlus imp) {

		int channels = getNChannels();
		if(!imp.isComposite() || imp.getNChannels() != channels)
			return;
		CompositeImage ci = (CompositeImage)imp;
		LUT[] luts = ci.getLuts();
		if(luts != null && luts.length == channels) {
			lut = luts;
			cip = null;
		}
		int mode2 = ci.getMode();
		setMode(mode2);
		if(mode2 == COMPOSITE) {
			boolean[] active2 = ci.getActiveChannels();
			for(int i = 0; i < MAX_CHANNELS; i++)
				active[i] = active2[i];
		}
		if(ci.hasCustomLuts())
			customLuts = true;
	}

	int getChannelIndex() {

		int channels = getNChannels();
		if(lut == null)
			setupLuts(channels);
		int index = getChannel() - 1;
		return index;
	}

	public void reset() {

		int nChannels = getNChannels();
		if(nChannels > MAX_CHANNELS && getMode() == COMPOSITE)
			setMode(COLOR);
		setup(nChannels, getImageStack());
	}

	public void completeReset() {

		cip = null;
		lut = null;
	}

	/* Sets the LUT of the current channel. */
	public void setChannelLut(LUT table) {

		int c = getChannelIndex();
		double min = lut[c].min;
		double max = lut[c].max;
		lut[c] = table;
		lut[c].min = min;
		lut[c].max = max;
		if(mode == COMPOSITE && cip != null && c < cip.length) {
			cip[c].setColorModel(lut[c]);
			imageSource = null;
			newPixels = true;
			img = null;
		}
		currentChannel = -1;
		getProcessor().setLut(table);
		customLuts = true;
		if(!IJ.isMacro())
			ContrastAdjuster.update();
	}

	/* Sets the LUT of the specified channel using a clone of 'table'. */
	public synchronized void setChannelLut(LUT table, int channel) {

		int channels = getNChannels();
		if(lut == null)
			setupLuts(channels);
		if(channel < 1 || channel > lut.length)
			throw new IllegalArgumentException("Channel out of range");
		lut[channel - 1] = (LUT)table.clone();
		if(getWindow() != null && channel == getChannel())
			getProcessor().setLut(lut[channel - 1]);
		if(cip != null && cip.length >= channel && cip[channel - 1] != null)
			cip[channel - 1].setLut(lut[channel - 1]);
		else
			cip = null;
		customLuts = true;
	}

	/* Sets the IndexColorModel of the current channel. */
	public void setChannelColorModel(IndexColorModel cm) {

		setChannelLut(new LUT(cm, 0.0, 0.0));
	}

	public void setDisplayRange(double min, double max) {

		ip.setMinAndMax(min, max);
		int c = getChannelIndex();
		lut[c].min = min;
		lut[c].max = max;
		if(getWindow() == null && cip != null && c < cip.length)
			cip[c].setLut(lut[c]);
	}

	public double getDisplayRangeMin() {

		if(lut == null)
			setupLuts(getNChannels());
		double min = lut[getChannelIndex()].min;
		int bd = getBitDepth();
		if(bd != 32 && bd != 64)
			min = Math.round(min);
		return min;
	}

	public double getDisplayRangeMax() {

		if(lut == null)
			setupLuts(getNChannels());
		double max = lut[getChannelIndex()].max;
		int bd = getBitDepth();
		if(bd != 32 && bd != 64)
			max = Math.round(max);
		return max;
	}

	public void resetDisplayRange() {

		if(getType() == GRAY16 && getDefault16bitRange() != 0) {
			int defaultRange = getDefault16bitRange();
			for(int i = 1; i <= getNChannels(); i++) {
				LUT lut = getChannelLut(i);
				lut.min = 0;
				lut.max = Math.pow(2, defaultRange) - 1;
				if(getWindow() != null)
					setChannelLut(lut, i);
			}
		} else {
			ip.resetMinAndMax();
			int c = getChannelIndex();
			lut[c].min = ip.getMin();
			lut[c].max = ip.getMax();
		}
	}

	public boolean hasCustomLuts() {

		return customLuts && mode != GRAYSCALE;
	}

	public void close() {

		super.close();
		rgbPixels = null;
		imageSource = null;
		awtImage = null;
		if(swtImage != null && !swtImage.isDisposed()) {
			disposeSwt(swtImage);
		}
		swtImage = null;
		rgbRaster = null;
		rgbSampleModel = null;
		rgbImage = null;
		if(rgbSwtImage != null && !rgbSwtImage.isDisposed()) {
			disposeSwt(rgbSwtImage);
		}
		rgbSwtImage = null;
		rgbCM = null;
		if(cip != null) {
			for(int i = 0; i < cip.length; i++)
				cip[i] = null;
			cip = null;
		}
		if(lut != null) {
			for(int i = 0; i < lut.length; i++)
				lut[i] = null;
			lut = null;
		}
		if(channelLuts != null) {
			for(int i = 0; i < channelLuts.length; i++)
				channelLuts[i] = null;
			channelLuts = null;
		}
	}

	/** Deprecated */
	public synchronized void setChannelsUpdated() {

		if(cip != null) {
			for(int i = 0; i < cip.length; i++) {
				if(cip[i] != null)
					cip[i].setPixels(null);
				cip[i] = null;
			}
		}
		cip = null;
		lut = null;
		img = null;
		if(imgSwt != null && !imgSwt.isDisposed()) {
			disposeSwt(imgSwt);
		}
		imgSwt = null;
		currentChannel = -1;
		previousChannel = 0;
		currentSlice = currentFrame = 1;
		singleChannel = false;
		rgbPixels = null;
		awtImage = null;
		// swtImage.dispose();
		if(swtImage != null && !swtImage.isDisposed()) {
			disposeSwt(swtImage);
		}
		swtImage = null;
		channelLuts = null;
		boolean[] active = new boolean[MAX_CHANNELS];
	}
}
