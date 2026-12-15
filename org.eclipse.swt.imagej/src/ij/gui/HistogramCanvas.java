package ij.gui;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.MouseEvent;
import org.eclipse.swt.events.PaintEvent;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.PaletteData;
import org.eclipse.swt.graphics.Path;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;

import ij.ImagePlus;
import ij.process.ImageProcessor;

/**
 * The canvas of a HistogramWindow. The histogram is drawn as vector graphics at the
 * size of the window (and in device pixels on HiDPI screens): it stays sharp and grows
 * with the window. The ImagePlus of the window keeps the classic histogram image (for
 * saving, copying, macros); only the display is drawn here.
 */
public class HistogramCanvas extends ImageCanvas {

	/* Margins and gaps in points */
	private static final int MARGIN = 12, BAR_HEIGHT = 12, GAP = 4;
	private Font font;
	/* The plot frame of the last paint (for the mouse) */
	private Rectangle plotFrame;

	public HistogramCanvas(Composite parent, ImagePlus imp) {

		super(parent, imp);
		/* Drawn to the size of the canvas: no fit to the window by magnification */
		fitToParent = true;
		super.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true, 1, 1));
	}

	/* The canvas always fills the space above the buttons (ImageWindow sets its own size hints) */
	@Override
	public void setLayoutData(Object layoutData) {

		if(!(getLayoutData() instanceof GridData))
			super.setLayoutData(layoutData);
	}

	@Override
	public void paint(PaintEvent event) {

		GC gc = event.gc;
		Rectangle area = getClientArea();
		gc.setAdvanced(true);
		gc.setAntialias(SWT.ON);
		gc.setTextAntialias(SWT.ON);
		Color white = getDisplay().getSystemColor(SWT.COLOR_WHITE);
		Color black = getDisplay().getSystemColor(SWT.COLOR_BLACK);
		gc.setBackground(white);
		gc.fillRectangle(area);
		ImageWindow win = imp.getWindow();
		if(!(win instanceof HistogramWindow))
			return;
		HistogramWindow hw = (HistogramWindow)win;
		long[] histogram = hw.histogram;
		if(histogram == null || hw.stats == null)
			return;
		if(font == null) {
			FontData fd = getDisplay().getSystemFont().getFontData()[0];
			font = new Font(getDisplay(), fd.getName(), Math.max(10, fd.getHeight()), SWT.NORMAL);
			addDisposeListener(_ -> font.dispose());
		}
		gc.setFont(font);
		gc.setForeground(black);
		int line = gc.getFontMetrics().getHeight();
		String[][] rows = hw.getTextRows();
		/* From the bottom: text rows, range labels, color bar, plot */
		int textHeight = rows.length * (line + 2);
		int x = MARGIN, w = Math.max(area.width - 2 * MARGIN, 16);
		int plotHeight = Math.max(area.height - 2 * MARGIN - textHeight - line - BAR_HEIGHT - 3 * GAP, 24);
		int y = MARGIN;
		plotFrame = new Rectangle(x, y, w, plotHeight);
		int mode = hw.getRgbMode();
		long[][] channels = hw.getChannelHistograms();
		long maxCount = hw.yMax > 0 ? hw.yMax : hw.newMaxCount;
		if(channels != null && hw.yMax <= 0) {
			/* One scale for the intensity and the channels (each with a dominant peak clipped) */
			for(long[] channel : channels)
				maxCount = Math.max(maxCount, clippedMax(channel));
		}
		if(maxCount <= 0)
			maxCount = 1;
		/* Smooth (display only): a 1-2-1 average over neighboring bins; the scale stays the same */
		boolean smooth = hw.isSmooth();
		/* Area: the channels as transparent areas, the other modes as an area instead of bars */
		boolean areaMode = hw.isArea();
		double[] counts = counts(histogram, smooth);
		if(channels != null) {
			/* The intensity in light gray, the channels as step lines on it (log: all logarithmic) */
			Color light = new Color(205, 205, 205);
			Path fill = centers(counts, maxCount, hw.logScale, plotFrame, true);
			gc.setBackground(light);
			gc.fillPath(fill);
			fill.dispose();
			gc.setLineWidth(2);
			gc.setLineJoin(SWT.JOIN_ROUND);
			gc.setLineCap(SWT.CAP_ROUND);
			gc.setClipping(plotFrame.x, plotFrame.y, plotFrame.width + 1, plotFrame.height + 1);
			if(areaMode) {
				gc.setAlpha(60);
				for(int c = 0; c < 3; c++) {
					Path channelArea = centers(counts(channels[c], smooth), maxCount, hw.logScale, plotFrame, true);
					gc.setBackground(CHANNEL_COLORS[c]);
					gc.fillPath(channelArea);
					channelArea.dispose();
				}
				gc.setAlpha(255);
			}
			for(int c = 0; c < 3; c++) {
				Path curve = centers(counts(channels[c], smooth), maxCount, hw.logScale, plotFrame, false);
				gc.setForeground(CHANNEL_COLORS[c]);
				gc.drawPath(curve);
				curve.dispose();
			}
			gc.setClipping((Rectangle)null);
			gc.setLineWidth(1);
			gc.setLineCap(SWT.CAP_FLAT);
			gc.setLineJoin(SWT.JOIN_MITER);
		} else {
			/* Red, green, blue mode: in the color of the channel */
			Color color = black;
			Color logColor = getDisplay().getSystemColor(SWT.COLOR_GRAY);
			if(mode >= HistogramWindow.RED && mode <= HistogramWindow.BLUE) {
				color = CHANNEL_COLORS[mode - HistogramWindow.RED];
				RGB rgb = color.getRGB();
				logColor = new Color((rgb.red + 2 * 255) / 3, (rgb.green + 2 * 255) / 3, (rgb.blue + 2 * 255) / 3);
			}
			if(hw.logScale)
				fillSteps(gc, counts, maxCount, true, plotFrame, logColor, smooth || areaMode);
			fillSteps(gc, counts, maxCount, false, plotFrame, color, smooth || areaMode);
		}
		gc.setForeground(black);
		gc.setLineWidth(1);
		gc.drawRectangle(x, y, w, plotHeight);
		/* The color bar, taken from the classic histogram image */
		y += plotHeight + GAP;
		drawColorBar(gc, x, y, w, BAR_HEIGHT);
		gc.setForeground(black);
		gc.drawRectangle(x, y, w, BAR_HEIGHT);
		/* The range and the RGB mode */
		y += BAR_HEIGHT + GAP;
		String[] range = hw.getRangeLabels();
		gc.drawString(range[0], x, y, true);
		gc.drawString(range[1], x + w - gc.textExtent(range[1]).x, y, true);
		if(range[2] != null)
			gc.drawString(range[2], x + (w - gc.textExtent(range[2]).x) / 2, y, true);
		/* Statistics in two columns, or a table: intensity, red, green, blue */
		y += line + GAP;
		for(int r = 0; r < rows.length; r++) {
			String[] row = rows[r];
			for(int c = 0; c < row.length; c++) {
				if(row[c] == null)
					continue;
				int cx = x + 4 + (row.length == 4 ? (c == 0 ? 0 : (int)(w * (0.16 + 0.21 * c))) : c * w / 2);
				if(channels != null && r == 0 && c > 0) {
					/* The legend: a line in the color of the channel before its name */
					gc.setForeground(CHANNEL_COLORS[c - 1]);
					gc.setLineWidth(2);
					gc.drawLine(cx, y + line / 2, cx + 12, y + line / 2);
					gc.setLineWidth(1);
					gc.setForeground(black);
					gc.drawString(row[c], cx + 16, y, true);
				} else
					gc.drawString(row[c], channels != null && c > 0 ? cx + 16 : cx, y, true);
			}
			y += line + 2;
		}
	}

	/* Red, green, blue: strong enough to read as lines on the light gray intensity */
	private static final Color[] CHANNEL_COLORS = {new Color(214, 39, 40), new Color(30, 150, 50), new Color(30, 90, 220)};

	/* The largest count, a dominant peak clipped as in HistogramWindow.drawHistogram() */
	private static long clippedMax(long[] histogram) {

		int mode = 0;
		for(int i = 1; i < histogram.length; i++)
			if(histogram[i] > histogram[mode])
				mode = i;
		long second = 0;
		for(int i = 0; i < histogram.length; i++)
			if(i != mode && histogram[i] > second)
				second = histogram[i];
		long max = histogram[mode];
		return (max > second * 2 && second != 0) ? (long)(second * 1.5) : max;
	}

	/*
	 * The histogram as one filled step outline (linear or logarithmic): every bin
	 * covers its share of the width, in device pixels on HiDPI screens.
	 */
	private void fillSteps(GC gc, double[] histogram, long maxCount, boolean log, Rectangle f, Color color, boolean area) {

		/* Area (or smoothed): an area through the bin centers instead of bars */
		Path path = area ? centers(histogram, maxCount, log, f, true) : steps(histogram, maxCount, log, f, true);
		gc.setBackground(color);
		gc.fillPath(path);
		path.dispose();
	}

	/*
	 * The histogram as a line through the bin centers (a frequency polygon): the
	 * same counts as the bars, without the staircase of the steps. Closed: the area
	 * down to the bottom of the frame.
	 */
	private Path centers(double[] histogram, long maxCount, boolean log, Rectangle f, boolean closed) {

		int n = histogram.length;
		double max = log ? Math.log(maxCount + 0.5) : maxCount;
		float bottom = f.y + f.height;
		Path path = new Path(getDisplay());
		for(int i = 0; i < n; i++) {
			float x = f.x + (i + 0.5f) * f.width / n;
			float y = bottom - (float)height(histogram[i], max, log, f.height);
			if(i == 0) {
				if(closed) {
					path.moveTo(f.x, bottom);
					path.lineTo(f.x, y);
					path.lineTo(x, y);
				} else
					path.moveTo(x, y);
			} else
				path.lineTo(x, y);
			if(i == n - 1 && closed) {
				path.lineTo(f.x + f.width, y);
				path.lineTo(f.x + f.width, bottom);
				path.close();
			}
		}
		return path;
	}

	/*
	 * The counts for drawing; smoothed: each bin weighted 2 with its neighbors 1
	 * (at the ends only the bins that exist), a count > 0 stays > 0.
	 */
	private static double[] counts(long[] histogram, boolean smooth) {

		int n = histogram.length;
		double[] counts = new double[n];
		for(int i = 0; i < n; i++) {
			if(!smooth || n < 3) {
				counts[i] = histogram[i];
				continue;
			}
			double sum = 2.0 * histogram[i], weight = 2;
			if(i > 0) {
				sum += histogram[i - 1];
				weight++;
			}
			if(i < n - 1) {
				sum += histogram[i + 1];
				weight++;
			}
			counts[i] = sum / weight;
		}
		return counts;
	}

	/* The height of a count in the frame (log: at least 1 for a count > 0) */
	private static double height(double v, double max, boolean log, int frameHeight) {

		double h;
		if(log)
			h = v == 0 ? 0 : Math.max(frameHeight * Math.log(v + 0.5) / max, 1);
		else
			h = frameHeight * (double)v / max;
		return Math.min(h, frameHeight);
	}

	private Path steps(double[] histogram, long maxCount, boolean log, Rectangle f, boolean closed) {

		int n = histogram.length;
		double max = log ? Math.log(maxCount + 0.5) : maxCount;
		float bottom = f.y + f.height;
		Path path = new Path(getDisplay());
		path.moveTo(f.x, bottom);
		for(int i = 0; i < n; i++) {
			double h = height(histogram[i], max, log, f.height);
			float x0 = f.x + (float)i * f.width / n;
			float x1 = f.x + (float)(i + 1) * f.width / n;
			float top = bottom - (float)h;
			path.lineTo(x0, top);
			path.lineTo(x1, top);
		}
		path.lineTo(f.x + f.width, bottom);
		if(closed)
			path.close();
		return path;
	}

	/* One row of the color bar of the classic image (HistogramWindow.drawAlignedColorBar), stretched */
	private void drawColorBar(GC gc, int x, int y, int w, int h) {

		ImageProcessor ip = imp.getProcessor();
		if(ip == null || !(ip.getPixels() instanceof int[]))
			return;
		int bx = HistogramWindow.XMARGIN;
		int by = HistogramWindow.YMARGIN + HistogramWindow.HIST_HEIGHT + 2 + HistogramWindow.BAR_HEIGHT / 2;
		int bw = HistogramWindow.HIST_WIDTH;
		if(by >= ip.getHeight() || bx + bw > ip.getWidth())
			return;
		int[] pixels = (int[])ip.getPixels();
		ImageData data = new ImageData(bw, 1, 24, new PaletteData(0xFF0000, 0x00FF00, 0x0000FF));
		int[] row = new int[bw];
		System.arraycopy(pixels, by * ip.getWidth() + bx, row, 0, bw);
		for(int i = 0; i < bw; i++)
			row[i] &= 0xffffff;
		data.setPixels(0, 0, bw, row, 0);
		Image bar = new Image(getDisplay(), data);
		gc.setInterpolation(SWT.HIGH);
		gc.drawImage(bar, 0, 0, bw, 1, x, y, w, h);
		bar.dispose();
	}

	/* The value and count of the bin under the mouse (shown by HistogramWindow.mouseMoved) */
	@Override
	public void mouseMove(MouseEvent e) {

		ImageWindow win = imp.getWindow();
		if(!(win instanceof HistogramWindow) || plotFrame == null)
			return;
		/* To the x of the classic image, where HistogramWindow maps it to the bin */
		int x = -1;
		if(e.x >= plotFrame.x && e.x < plotFrame.x + plotFrame.width)
			x = HistogramWindow.XMARGIN + (int)((long)(e.x - plotFrame.x) * HistogramWindow.HIST_WIDTH / plotFrame.width);
		win.mouseMoved(x, 0);
	}
}
