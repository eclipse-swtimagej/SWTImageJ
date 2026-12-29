package ij.plugin.filter;

import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.BufferedOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionAdapter;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.events.TypedEvent;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.RowLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;

import ij.IJ;
import ij.ImagePlus;
import ij.Macro;
import ij.gui.DialogListener;
import ij.gui.GUI;
import ij.gui.GenericDialog;
import ij.gui.Roi;
import ij.io.OpenDialog;
import ij.io.SaveDialog;
import ij.plugin.TextReader;
import ij.plugin.frame.Recorder;
import ij.process.ByteProcessor;
import ij.process.DoubleProcessor;
import ij.process.FloatProcessor;
import ij.process.ImageProcessor;
import ij.util.Tools;

/** This plugin convolves images using user user defined kernels. */
public class Convolver implements ExtendedPlugInFilter, DialogListener, ActionListener {

	private ImagePlus imp;
	private int kw, kh;
	private boolean canceled;
	private float[] kernel;
	private boolean isLineRoi;
	org.eclipse.swt.widgets.Button open;
	private org.eclipse.swt.widgets.Button save;
	private GenericDialog gd;
	private org.eclipse.swt.widgets.Label messageLabel;
	private boolean normalize = true;
	private int nSlices;
	private int flags = DOES_ALL | CONVERT_TO_FLOAT | SUPPORTS_MASKING | KEEP_PREVIEW | FINAL_PROCESSING | SNAPSHOT;
	private int nPasses = 1;
	private boolean kernelError;
	private PlugInFilterRunner pfr;
	private Thread mainThread;
	private int pass;
	private static String defaultKernelText = "-1 -1 -1 -1 -1\n-1 -1 -1 -1 -1\n-1 -1 24 -1 -1\n-1 -1 -1 -1 -1\n-1 -1 -1 -1 -1\n";
	private static boolean defaultNormalizeFlag = true;
	private static String lastKernelText = defaultKernelText;
	private static boolean lastNormalizeFlag = defaultNormalizeFlag;
	private String kernelText = defaultKernelText;
	private boolean normalizeFlag = defaultNormalizeFlag;
	private boolean dialogItemChangedCalled;

	public int setup(String arg, ImagePlus imp) {

		this.imp = imp;
		mainThread = Thread.currentThread();
		if(imp == null) {
			IJ.noImage();
			return DONE;
		}
		if(arg.equals("final") && imp.getRoi() == null) {
			imp.getProcessor().resetMinAndMax();
			imp.updateAndDraw();
			return DONE;
		}
		IJ.resetEscape();
		Roi roi = imp.getRoi();
		isLineRoi = roi != null && roi.isLine();
		nSlices = imp.getStackSize();
		if(imp.getBitDepth() == 64) // 64-bit images are convolved in double precision
			flags = (flags | DOES_64) & ~CONVERT_TO_FLOAT;
		if(imp.getStackSize() == 1)
			flags |= PARALLELIZE_IMAGES;
		else
			flags |= PARALLELIZE_STACKS;
		imp.startTiming();
		return flags;
	}

	public void run(ImageProcessor ip) {

		if(canceled)
			return;
		if(isLineRoi)
			ip.resetRoi();
		if(!kernelError)
			convolve(ip, kernel, kw, kh);
	}

	public int showDialog(ImagePlus imp, String command, PlugInFilterRunner pfr) {

		boolean interactive = Macro.getOptions() == null;
		if(interactive) {
			kernelText = lastKernelText;
			normalizeFlag = lastNormalizeFlag;
		}
		gd = GUI.newNonBlockingDialog("Convolver...", imp);
		gd.setInsets(5, 20, 0);
		gd.addMessage(" \nKernel:"); // reserve two lines
		messageLabel = (org.eclipse.swt.widgets.Label)gd.getMessage();
		gd.setInsets(5, 20, 0);
		gd.addTextAreas(kernelText, null, 10, 30);
		Composite makeButtonPanel;
		if(!GraphicsEnvironment.isHeadless()) {
			AtomicReference<Composite> comp = new AtomicReference<Composite>();
			Display.getDefault().syncExec(() -> {
				comp.set(makeButtonPanel(gd));
			});
			gd.addPanel(comp.get());
		}
		gd.addCheckbox("Normalize Kernel", normalizeFlag);
		gd.addPreviewCheckbox(pfr);
		gd.addDialogListener(this);
		gd.showDialog();
		if(gd.wasCanceled())
			return DONE;
		this.pfr = pfr;
		if(interactive) {
			lastKernelText = kernelText;
			lastNormalizeFlag = normalizeFlag;
		}
		return IJ.setupDialog(imp, flags);
	}

	public boolean dialogItemChanged(GenericDialog gd, TypedEvent e) {

		kernelText = gd.getNextText();
		normalizeFlag = gd.getNextBoolean();
		normalize = normalizeFlag;
		kernelError = !decodeKernel(kernelText);
		dialogItemChangedCalled = true;
		if(!kernelError) {
			IJ.showStatus("Convolve: " + kw + "x" + kh + " kernel");
			return true;
		} else
			return !gd.isPreviewActive();
	}

	boolean decodeKernel(String text) {

		if(Macro.getOptions() != null && !hasNewLine(text))
			return decodeSquareKernel(text);
		String[] rows = Tools.split(text.trim(), "\n");
		kh = rows.length;
		if(kh == 0)
			return false;
		String[] values = Tools.split(rows[0].trim());
		kw = values.length;
		kernel = new float[kw * kh];
		boolean done = gd.wasOKed();
		int i = 0;
		String err = null;
		for(int y = 0; y < kh; y++) {
			values = Tools.split(rows[y]);
			if(values.length != kw)
				err = "Row " + (y + 1) + " is not the same length\nas the first row";
			else
				for(int x = 0; x < kw; x++)
					kernel[i++] = (float)Tools.parseDouble(values[x], 0.0);
		}
		if((kw & 1) != 1 || (kh & 1) != 1)
			err = "Kernel must have odd width and height.\nThis one is " + kw + "x" + kh + ".";
		if(err == null) {
			messageLabel.setText(kw + "x" + kh + " kernel");
		} else {
			if(done)
				IJ.error("Convolver", err);
			else
				messageLabel.setText(err);
			return false;
		}
		return true;
	}

	boolean hasNewLine(String text) {

		for(int i = 0; i < text.length(); i++) {
			if(text.charAt(i) == '\n')
				return true;
		}
		return false;
	}

	boolean decodeSquareKernel(String text) {

		String[] values = Tools.split(text);
		int n = values.length;
		kw = (int)Math.sqrt(n);
		kh = kw;
		n = kw * kh;
		kernel = new float[n];
		for(int i = 0; i < n; i++)
			kernel[i] = (float)Tools.parseDouble(values[i]);
		if(kw >= 3 && (kw & 1) == 1) {
			StringBuffer sb = new StringBuffer();
			int i = 0;
			for(int y = 0; y < kh; y++) {
				for(int x = 0; x < kw; x++) {
					sb.append("" + kernel[i++]);
					if(x < kw - 1)
						sb.append(" ");
				}
				sb.append("\n");
			}
			kernelText = new String(sb);
			gd.getTextArea1().setText(new String(sb));
			return true;
		} else {
			IJ.error("Kernel must be square with odd width. This one is " + kw + "x" + kh + ".");
			return false;
		}
	}

	/** Creates a panel containing "Save...", "Save..." and "Preview" buttons. */
	Composite makeButtonPanel(GenericDialog gd) {

		// Panel buttons = new Panel();
		// buttons.setLayout(new FlowLayout(FlowLayout.CENTER, 5, 0));
		Composite buttons = new Composite(gd.getShell(), SWT.NONE);
		RowLayout rl_composite = new RowLayout(SWT.HORIZONTAL);
		buttons.setLayout(rl_composite);
		buttons.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 1, 1));
		// open = new Button("Open...");
		open = new org.eclipse.swt.widgets.Button(buttons, SWT.NONE);
		open.setText("Open...");
		;
		// open.addActionListener(this);
		open.addSelectionListener(new SelectionAdapter() {

			@Override
			public void widgetSelected(SelectionEvent e) {

				gd.actionPerformed(e);
			}
		});
		// buttons.add(open);
		// save = new Button("Save...");
		save = new org.eclipse.swt.widgets.Button(buttons, SWT.NONE);
		save.setText("Save...");
		// save.addActionListener(this);
		save.addSelectionListener(new SelectionAdapter() {

			@Override
			public void widgetSelected(SelectionEvent e) {

				gd.actionPerformed(e);
			}
		});
		// buttons.add(save);
		return buttons;
	}

	/**
	 * Convolves <code>ip</code> with a kernel of width <code>kw</code> and height
	 * <code>kh</code>. Returns false if the user cancels the operation.
	 */
	public boolean convolve(ImageProcessor ip, float[] kernel, int kw, int kh) {

		if((kw & 1) != 1 || (kh & 1) != 1)
			throw new IllegalArgumentException("Kernel width or height not odd (" + kw + "x" + kh + ")");
		boolean notFloat = !(ip instanceof FloatProcessor);
		boolean isDouble = ip instanceof DoubleProcessor; // NEW
		ImageProcessor ip2 = ip;
		if(isDouble) { // NEW: keep full precision, no float detour
			return convolveDouble(ip2, kernel, kw, kh);
		}
		if(notFloat) {
			ip2 = ip2.convertToFloat();
			if(kernel.length == 1)
				return true;
		}
		boolean ok = convolveFloat(ip2, kernel, kw, kh);
		if(notFloat && ok) {
			if(ip instanceof ByteProcessor)
				ip2 = ip2.convertToByte(false);
			else
				ip2 = ip2.convertToShort(false);
			ip.setPixels(ip2.getPixels());
		}
		return !canceled;
	}

	/**
	 * If 'normalize' is true (the default), the convolve(), convolveFloat() and
	 * convolveFloat1D() (4 argument version) methods divide each kernel coefficient
	 * by the sum of the coefficients, preserving image brightness.
	 */
	public void setNormalize(boolean normalizeKernel) {

		normalize = normalizeKernel;
	}

	/**
	 * Convolves the float image <code>ip</code> with a kernel of width
	 * <code>kw</code> and height <code>kh</code>. Returns false if the user cancels
	 * the operation by pressing 'Esc'.
	 */
	public boolean convolveFloat(ImageProcessor ip, float[] kernel, int kw, int kh) {

		if(!(ip instanceof FloatProcessor))
			throw new IllegalArgumentException("FloatProcessor required");
		if(canceled)
			return false;
		int width = ip.getWidth();
		int height = ip.getHeight();
		Rectangle r = ip.getRoi();
		int x1 = r.x;
		int y1 = r.y;
		int x2 = x1 + r.width;
		int y2 = y1 + r.height;
		int uc = kw / 2;
		int vc = kh / 2;
		float[] pixels = (float[])ip.getPixels();
		float[] pixels2 = (float[])ip.getSnapshotPixels();
		if(pixels2 == null)
			pixels2 = (float[])ip.getPixelsCopy();
		double scale = normalize ? getScale(kernel) : 1.0;
		Thread thread = Thread.currentThread();
		boolean isMainThread = thread == mainThread || thread.getName().indexOf("Preview") != -1;
		if(isMainThread)
			pass++;
		double sum;
		int offset, i;
		boolean edgePixel;
		int xedge = width - uc;
		int yedge = height - vc;
		long lastTime = System.currentTimeMillis();
		for(int y = y1; y < y2; y++) {
			long time = System.currentTimeMillis();
			if(time - lastTime > 100) {
				lastTime = time;
				if(thread.isInterrupted())
					return false;
				if(isMainThread) {
					if(IJ.escapePressed()) {
						canceled = true;
						ip.reset();
						ImageProcessor originalIp = imp.getProcessor();
						if(originalIp.getNChannels() > 1)
							originalIp.reset();
						return false;
					}
					showProgress((y - y1) / (double)(y2 - y1));
				}
			}
			for(int x = x1; x < x2; x++) {
				if(canceled)
					return false;
				sum = 0.0;
				i = 0;
				edgePixel = y < vc || y >= yedge || x < uc || x >= xedge;
				for(int v = -vc; v <= vc; v++) {
					offset = x + (y + v) * width;
					for(int u = -uc; u <= uc; u++) {
						if(edgePixel) {
							if(i >= kernel.length) // work around for JIT compiler bug on Linux
								IJ.log("kernel index error: " + i);
							sum += getPixel(x + u, y + v, pixels2, width, height) * kernel[i++];
						} else
							sum += pixels2[offset + u] * kernel[i++];
					}
				}
				pixels[x + y * width] = (float)(sum * scale);
			}
		}
		return true;
	}

	/** 64-bit double-precision convolution (no narrowing to float). */
	public boolean convolveDouble(ImageProcessor ip, float[] kernel, int kw, int kh) {

		if(canceled)
			return false;
		int width = ip.getWidth();
		int height = ip.getHeight();
		Rectangle r = ip.getRoi();
		double[] pixels = (double[])ip.getPixels();
		double[] pixels2 = (double[])ip.getSnapshotPixels();
		if(pixels2 == null) {
			ip.snapshot();
			pixels2 = (double[])ip.getSnapshotPixels();
		}
		int x1 = r.x, y1 = r.y, x2 = x1 + r.width, y2 = y1 + r.height;
		int uc = kw / 2, vc = kh / 2;
		double scale = 0.0;
		if(normalize) {
			for(int i = 0; i < kernel.length; i++)
				scale += kernel[i];
			if(scale == 0.0)
				scale = 1.0;
			scale = 1.0 / scale;
		} else {
			scale = 1.0;
		}
		double[] dkernel = new double[kernel.length];
		for(int i = 0; i < kernel.length; i++)
			dkernel[i] = kernel[i];
		final double fscale = scale;
		final double[] src = pixels2;
		/* The rows are independent: in parallel for large images (progress by the calling thread) */
		Thread caller = Thread.currentThread();
		java.util.concurrent.atomic.AtomicInteger done = new java.util.concurrent.atomic.AtomicInteger();
		java.util.stream.IntStream ys = java.util.stream.IntStream.range(y1, y2);
		if((long)r.width * r.height * kernel.length >= ImageProcessor.PARALLEL_PIXELS && r.height > 1)
			ys = ys.parallel();
		ys.forEach(y -> {
			if(canceled)
				return;
			for(int x = x1; x < x2; x++) {
				double sum = 0.0;
				int ki = 0;
				for(int v = -vc; v <= vc; v++) {
					int yy = y + v;
					if(yy < 0)
						yy = 0;
					if(yy >= height)
						yy = height - 1;
					int offset = yy * width;
					for(int u = -uc; u <= uc; u++) {
						int xx = x + u;
						if(xx < 0)
							xx = 0;
						if(xx >= width)
							xx = width - 1;
						sum += src[offset + xx] * dkernel[ki++];
					}
				}
				pixels[y * width + x] = sum * fscale;
			}
			int n = done.incrementAndGet();
			if((n % 25) == 0 && Thread.currentThread() == caller)
				showProgress((double)n / r.height);
		});
		if(canceled)
			return false;
		showProgress(1.0);
		return true;
	}

	/**
	 * Convolves the image <code>ip</code> with a kernel of width <code>kw</code>
	 * and height <code>kh</code>.
	 */
	public void convolveFloat1D(FloatProcessor ip, float[] kernel, int kw, int kh) {

		convolveFloat1D(ip, kernel, kw, kh, normalize ? getScale(kernel) : 1.0);
	}

	/**
	 * Convolves the image <code>ip</code> with a kernel of width <code>kw</code>
	 * and height <code>kh</code>.
	 */
	public void convolveFloat1D(FloatProcessor ip, float[] kernel, int kw, int kh, double scale) {

		int width = ip.getWidth();
		int height = ip.getHeight();
		Rectangle r = ip.getRoi();
		int x1 = r.x;
		int y1 = r.y;
		int x2 = x1 + r.width;
		int y2 = y1 + r.height;
		int uc = kw / 2;
		int vc = kh / 2;
		float[] pixels = (float[])ip.getPixels();
		float[] pixels2 = (float[])ip.getSnapshotPixels();
		if(pixels2 == null)
			pixels2 = (float[])ip.getPixelsCopy();
		boolean vertical = kw == 1;
		double sum;
		int offset, i;
		boolean edgePixel;
		int xedge = width - uc;
		int yedge = height - vc;
		for(int y = y1; y < y2; y++) {
			for(int x = x1; x < x2; x++) {
				sum = 0.0;
				i = 0;
				if(vertical) {
					edgePixel = y < vc || y >= yedge;
					offset = x + (y - vc) * width;
					for(int v = -vc; v <= vc; v++) {
						if(edgePixel)
							sum += getPixel(x + uc, y + v, pixels2, width, height) * kernel[i++];
						else
							sum += pixels2[offset + uc] * kernel[i++];
						offset += width;
					}
				} else {
					edgePixel = x < uc || x >= xedge;
					offset = x + (y - vc) * width;
					for(int u = -uc; u <= uc; u++) {
						if(edgePixel)
							sum += getPixel(x + u, y + vc, pixels2, width, height) * kernel[i++];
						else
							sum += pixels2[offset + u] * kernel[i++];
					}
				}
				pixels[x + y * width] = (float)(sum * scale);
			}
		}
	}

	public static double getScale(float[] kernel) {

		double scale = 1.0;
		double sum = 0.0;
		for(int i = 0; i < kernel.length; i++)
			sum += kernel[i];
		if(sum != 0.0)
			scale = 1.0 / sum;
		return scale;
	}

	private float getPixel(int x, int y, float[] pixels, int width, int height) {

		if(x <= 0)
			x = 0;
		if(x >= width)
			x = width - 1;
		if(y <= 0)
			y = 0;
		if(y >= height)
			y = height - 1;
		return pixels[x + y * width];
	}

	void save() {

		org.eclipse.swt.widgets.Text ta1 = gd.getTextArea1();
		ta1.selectAll();
		String text = ta1.getText();
		ta1.setSelection(0, 0);
		if(text == null || text.length() == 0)
			return;
		text += "\n";
		SaveDialog sd = new SaveDialog("Save as Text...", "kernel", ".txt");
		String name = sd.getFileName();
		if(name == null)
			return;
		String directory = sd.getDirectory();
		PrintWriter pw = null;
		try {
			FileOutputStream fos = new FileOutputStream(directory + name);
			BufferedOutputStream bos = new BufferedOutputStream(fos);
			pw = new PrintWriter(bos);
		} catch(IOException e) {
			IJ.error("" + e);
			return;
		}
		IJ.wait(250); // give system time to redraw ImageJ window
		pw.print(text);
		pw.close();
	}

	void open() {

		OpenDialog od = new OpenDialog("Open Kernel...", "");
		String directory = od.getDirectory();
		String name = od.getFileName();
		if(name == null)
			return;
		String path = directory + name;
		TextReader tr = new TextReader();
		ImageProcessor ip = tr.open(path);
		if(ip == null)
			return;
		int width = ip.getWidth();
		int height = ip.getHeight();
		if((width & 1) != 1 || (height & 1) != 1) {
			IJ.error("Convolver", "Kernel must be have odd width and height");
			return;
		}
		StringBuffer sb = new StringBuffer();
		boolean integers = true;
		for(int y = 0; y < height; y++) {
			for(int x = 0; x < width; x++) {
				double v = ip.getPixelValue(x, y);
				if((int)v != v)
					integers = false;
			}
		}
		for(int y = 0; y < height; y++) {
			for(int x = 0; x < width; x++) {
				if(x != 0)
					sb.append(" ");
				double v = ip.getPixelValue(x, y);
				if(integers)
					sb.append(IJ.d2s(ip.getPixelValue(x, y), 0));
				else
					sb.append("" + ip.getPixelValue(x, y));
			}
			if(y != height - 1)
				sb.append("\n");
		}
		gd.getTextArea1().setText(new String(sb));
	}

	public void setNPasses(int nPasses) {

		this.nPasses = nPasses;
		pass = 0;
	}

	private void showProgress(double percent) {

		percent = (double)(pass - 1) / nPasses + percent / nPasses;
		IJ.showProgress(percent);
	}

	public void actionPerformed(ActionEvent e) {

		Object source = e.getSource();
		Recorder.disablePathRecording();
		if(source == save)
			save();
		else if(source == open)
			open();
	}
}
