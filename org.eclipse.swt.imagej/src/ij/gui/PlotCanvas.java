package ij.gui;

import java.awt.Dimension;
import java.awt.Point;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.MouseEvent;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.internal.DPIUtil;
import org.eclipse.swt.widgets.Composite;

import ij.IJ;
import ij.ImagePlus;
import ij.process.ImageProcessor;



/** This subclass of ImageCanvas has special provisions for plots:
 * - Zooming: sets the plot range
 * - Scrolling: moves data area
 *  This behavior is suppressed if the plot is frozen
 * */
public class PlotCanvas extends ImageCanvas {
	/** The plot displayed */
	Plot plot;
	int xScrolled, yScrolled;	//distance scrolled so far
	int oldWidth, oldHeight;
	int rangeArrowIndexWhenPressed = -1;
	/** A higher-resolution rendering of the current plot, cached for a crisper HiDPI display */
	private Image hiResImage;
	private double hiResScale = 1.0;
	private ImageProcessor hiResSourceIp;
	private int hiResContentVersion = -1;

	/** Creates a new PlotCanvas */
	public PlotCanvas(final Composite parent, ImagePlus imp) {
		super(parent,imp);
		oldWidth = imp.getWidth();
		oldHeight = imp.getHeight();
	}

	/** Tells the PlotCanvas which plot to use for zooming etc.
	 *	Call this immediately after construction */
	public void setPlot(Plot plot) {
		this.plot = plot;
	}

	/** Returns the Plot displayed in this canvas */
	public Plot getPlot() {
		return plot;
	}

	/** Whether the plot is frozen, i.e. its ImageProcessor can not be changed */
	public boolean isFrozen() {
		return plot != null && plot.isFrozen();
	}

	/** Zoom operations that are handled by ij.plugin.Zoom */
	public void zoom(String arg) {
		int cursorX = -1, cursorY = -1;
		if (cursorOverImage()) {
			Point cursorLoc = getCursorLoc();
			cursorX = screenX(cursorLoc.x);
			cursorY = screenY(cursorLoc.y);
		}
		java.awt.Rectangle roiRect = null;
		Roi roi = imp.getRoi();
		if (roi != null && roi.isArea())
			roiRect = roi.getBounds();
		if (arg.equals("in")) {
			if (roiRect != null) {
				plot.zoomToRect(roiRect);
				imp.deleteRoi();
			} else
				zoomIn(cursorX, cursorY);
		} else if (arg.equals("out")) {
				zoomOut(cursorX, cursorY);
		} else if (arg.equals("orig")) {
			unzoom();
		} else if (arg.equals("100%")) {
			zoom100Percent();
		} else if (arg.equals("to") && roiRect != null) {
			
			plot.zoomToRect(roiRect);
			imp.deleteRoi();
		} else if (arg.equals("set"))
			new PlotDialog(plot, PlotDialog.SET_RANGE).showDialog(null);
		else if (arg.equals("max")) {
			ImageWindow win = imp.getWindow();
			//win.setBounds(win.getMaximumBounds());
			win.maximize();
		} else if (arg.equals("scale"))
			plot.setLimitsToFit(true);
	}

	/** Zooms in by modifying the plot range; sx and sy are screen coordinates */
	public void zoomIn(int sx, int sy) {
		zoom(sx, sy, Math.sqrt(2));
	}

    /** Zooms out by modifying the plot range; sx and sy are screen coordinates */
	public void zoomOut(int sx, int sy) {
		zoom(sx, sy, Math.sqrt(0.5));
	}

	void zoom(int sx, int sy, double zoomFactor) {//n__ 
		if (plot == null || plot.isFrozen()) {
			if (zoomFactor > 1)
				super.zoomIn(sx, sy);
			else
				super.zoomOut(sx, sy);
			return;
		}
		plot.zoom(sx, sy, zoomFactor);
	}

	/** Implements the Image/Zoom/Original Scale command.
	 *	Sets the original range of the x, y axes (unless the plot is frozen) */
	public void unzoom() {
		if (plot == null || plot.isFrozen()) {
			super.unzoom();
			return;
		}
		resetMagnification();
		plot.setLimitsToDefaults(true);
	}

	/** Implements the Image/Zoom/View 100% command: Sets the original frame size as specified
	 *	in Edit/Options/Plots (unless the plot is frozen) */
	public void zoom100Percent() {
		if (plot == null || plot.isFrozen()) {
			super.zoom100Percent();
			return;
		}
		resetMagnification();
		plot.setFrameSize(PlotWindow.plotWidth, PlotWindow.plotHeight);
	}

	/** Resizes the plot (unless frozen) to fit the window */
	/*Changed for SWT!*/
	public void fitToWindow() {
		if (plot == null || plot.isFrozen()) {
			super.fitToWindow();
			return;
		}
		ImageWindow win = imp.getWindow();
		if (win==null) return;
		Rectangle bounds = win.getSwtParentBounds();
		//Dimension extraSize = win.getExtraSize();
		int width = bounds.width;//-extraSize.width;//(insets.left+insets.right+ImageWindow.HGAP*2);
		int height = bounds.height;//-extraSize.height;//(insets.top+insets.bottom+ImageWindow.VGAP*2);
		//IJ.log("fitToWindow "+bounds+"-> w*h="+width+"*"+height);
		resizeCanvas(width, height);
		//getParent().doLayout();
		super.getParent().layout();
	}

	/** Resizes the canvas when the user resizes the window. To avoid a race condition while creating
	 *	a new window, this is ignored if no window exists or the window has not been activated yet.
     */
	void resizeCanvas(int width, int height) {
		if (plot == null || plot.isFrozen()) {
			super.resizeCanvas(width, height);
			return;
		}
		resetMagnification();
		if (width == oldWidth && height == oldHeight) return;
		if (plot == null) return;
		ImageWindow win = imp.getWindow();
		if (win==null || !(win instanceof PlotWindow)) return;
		if (!win.isVisible()) return;
		if (!((PlotWindow)win).wasActivated) return;				// window layout not finished yet?
		Dimension minSize = plot.getMinimumSize();
		int plotWidth  =  width < minSize.width	 ? minSize.width  : width;
		int plotHeight = height < minSize.height ? minSize.height : height;
		plot.setSize(plotWidth, plotHeight);
		setSize(width, height);
		oldWidth = width;
		oldHeight = height;
		((PlotWindow)win).canvasResized();
	}

	/** The image of a PlotCanvas is always shown at 100% magnification unless the plot is frozen */
	public void setMagnification(double magnification) {
		if (plot == null || plot.isFrozen())
			super.setMagnification(magnification);
		else
			resetMagnification();
	}

	/** Scrolling a PlotCanvas is updating the plot, not viewing part of the plot, unless the plot is frozen */
	public void setSourceRect(Rectangle r) {
		if (plot.isFrozen()) {
		Rectangle recSwt = new Rectangle(r.x, r.y, r.width, r.height);
			super.setSourceRect(recSwt);
		}
		else
			resetMagnification();
	}

	void resetMagnification() {
		magnification = 1.0;
		srcRect.x = 0;
		srcRect.y = 0;
	}

	/**
	 * Renders the plot a second time at a higher pixel density (using the same scaling
	 * machinery as "High-Resolution Plot...") purely for display, so it looks crisp
	 * instead of interpolated/blurry on a HiDPI display, and so the curve/grid/frame
	 * lines - always drawn with ImageProcessor's plain, non-anti-aliased pixel
	 * rasterizer, never true Graphics2D antialiasing, since that rasterizer is shared
	 * with real image analysis, which must stay pixel-exact - look smoother even on a
	 * standard-DPI display, via supersampling-then-downscale instead of true AA. The
	 * interactive plot itself (data range, mouse mapping, "Live" refresh, etc.) is
	 * completely unaffected - only a throwaway clone is scaled, see
	 * Plot.makeHighResolution().
	 */
	@Override
	protected Image getDisplaySwtImage() {
		if (plot == null || plot.isFrozen() || !hiDpiAwareRendering) {
			disposeHiResImage();
			return super.getDisplaySwtImage();
		}
		// at least 2x even on a standard-DPI display, purely for line/text smoothing
		double scale = Math.max(2.0, DPIUtil.getDeviceZoom() / 100.0);
		ImageProcessor currentIp = imp.getProcessor();
		int currentVersion = plot.getContentVersion();
		if (hiResImage == null || hiResImage.isDisposed() || hiResSourceIp != currentIp
				|| hiResContentVersion != currentVersion || hiResScale != scale) {
			disposeHiResImage();
			ImagePlus hiResImp = plot.makeHighResolution(null, (float)scale, true, false);
			if (hiResImp != null) {
				hiResImage = hiResImp.getSwtImage();
				hiResScale = scale;
				hiResSourceIp = currentIp;
				hiResContentVersion = currentVersion;
			}
		}
		return hiResImage != null ? hiResImage : super.getDisplaySwtImage();
	}

	/* A plot is drawn from its own (high-resolution) display image, never from the viewport */
	@Override
	protected boolean useViewport() {
		return false;
	}

	@Override
	protected double getDisplayImageScale() {
		return (plot != null && !plot.isFrozen() && hiDpiAwareRendering
				&& hiResImage != null && !hiResImage.isDisposed()) ? hiResScale : 1.0;
	}

	private void disposeHiResImage() {
		if (hiResImage != null && !hiResImage.isDisposed())
			hiResImage.dispose();
		hiResImage = null;
		hiResSourceIp = null;
	}

	@Override
	public void dispose() {
		disposeHiResImage();
		super.dispose();
	}

	/** overrides ImageCanvas.setupScroll; if plot is not frozen, scrolling modifies the plot data range */
	protected void setupScroll(int ox, int oy) {
		if (plot.isFrozen()) {
			super.setupScroll(ox, oy);
			return;
		}
		xMouseStart = ox;
		yMouseStart = oy;
		xScrolled = 0;
		yScrolled = 0;
	}

	/** overrides ImageCanvas.scroll; if plot is not frozen, scrolling modifies the plot data range */
	protected void scroll(int sx, int sy) {
		if (plot.isFrozen()) {
			super.scroll(sx, sy);
			return;
		}
		if (sx == 0 && sy == 0) return;
		if (xScrolled == 0 && yScrolled == 0)
			plot.saveMinMax();
		int dx = sx - xMouseStart;
		int dy = sy - yMouseStart;
		plot.scroll(dx-xScrolled, dy-yScrolled);
		xScrolled = dx;
		yScrolled = dy;
		Thread.yield();
	}


	/** overrides ImageCanvas.mousePressed: no further processing of clicks on 'range' arrows */
	public void mouseDown(org.eclipse.swt.events.MouseEvent e) {
		rangeArrowIndexWhenPressed = getRangeArrowIndex(e);
		if (rangeArrowIndexWhenPressed <0)
			super.mouseDown(e);
	}

	/** Overrides ImageCanvas.mouseReleased, handles clicks on 'range' arrows */
	public void mouseUp(org.eclipse.swt.events.MouseEvent e) {
		if (rangeArrowIndexWhenPressed>=0 && rangeArrowIndexWhenPressed==getRangeArrowIndex(e))
			plot.zoomOnRangeArrow(rangeArrowIndexWhenPressed);
		else
			super.mouseUp(e);
	}

    /** Returns the index of the arrow for modifying the range when the mouse click was
     *  at such an arrow, otherwise -1 */
    int getRangeArrowIndex(org.eclipse.swt.events.MouseEvent e) {
        ImageWindow win = imp.getWindow();
        int rangeArrowIndex = -1;
        if (win instanceof PlotWindow) {
            int x = e.x;
		    int y = e.y;
            rangeArrowIndex = ((PlotWindow)win).getRangeArrowIndex(x, y);
        }
        return rangeArrowIndex;
    }
    /*
	 * Changed for SWT! We have no visible PlotWindow so we implement the mouse
	 * listener here!
	 */

    public void mouseScrolled(MouseEvent e) {
		ImageCanvas ic = imp.getCanvas();
		if (plot.isFrozen() || !(ic instanceof PlotCanvas)) { // frozen plots are like normal images
			super.mouseScrolled(e);
			return;
		}
		int rotation = e.count;
		int amount = e.count;
		if (e.x < plot.leftMargin || e.x > plot.leftMargin + plot.frameWidth)// n__
			return;
		if (e.y < plot.topMargin || e.y > plot.topMargin + plot.frameHeight)
			return;
		boolean ctrl = (e.stateMask & SWT.CONTROL) != 0;
		if (amount < 1)
			amount = 1;
		if (rotation == 0)
			return;
		if (ctrl || IJ.shiftKeyDown()) {
			double zoomFactor = rotation < 0 ? Math.pow(2, 0.2) : Math.pow(0.5, 0.2);
			Point loc = ic.getCursorLoc();
			int x = ic.screenX(loc.x);
			int y = ic.screenY(loc.y);
			((PlotCanvas) ic).zoom(x, y, zoomFactor);
		} else if (IJ.spaceBarDown())
			plot.scroll(rotation * amount * Math.max(ic.imageWidth / 50, 1), 0);
		else
			plot.scroll(0, rotation * amount * Math.max(ic.imageHeight / 50, 1));
	}
    /** overrides ImageCanvas.mouseExited; removes 'range' arrows */
	public void mouseExit(MouseEvent e) {
		ImageWindow win = imp.getWindow();
		if (win instanceof PlotWindow)
			((PlotWindow) win).mouseExit(e);
		super.mouseExit(e);
	}

	
}
