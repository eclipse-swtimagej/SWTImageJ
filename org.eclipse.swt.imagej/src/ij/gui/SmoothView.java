package ij.gui;

import java.lang.reflect.Method;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;

import ij.IJ;
import ij.ImagePlus;
import ij.Prefs;

/**
 * Smooth zoom and scrolling of an image canvas (Edit>Options>Appearance, see
 * {@link ImageCanvas#smoothZoom}): the view moves by fractions of an image pixel, the
 * trackpad scrolls with its precise deltas (also the momentum on macOS), pinch and
 * ctrl/shift + wheel zoom continuously around the cursor, and the zoom steps (+, -, the
 * magnifier) are animated. Stacks keep the wheel for the slices
 * (Edit>Options>Misc), the space bar held down scrolls them.
 */
final class SmoothView {

	/*
	 * The zoom motion: the input (pinch, wheel, steps) sets a target, the view follows it
	 * softly (exponentially, time constants in seconds); released, a pinch or trackpad zoom
	 * goes on with its speed and slows down (inertia).
	 */
	private static final double FOLLOW_GESTURE = 0.045, FOLLOW_STEP = 0.065;
	private static final double INERTIA_DECAY = 0.2, INERTIA_MAX = 3.0, INERTIA_GAIN = 0.6;
	/* A continuous input (trackpad zoom) without events for this time is released */
	private static final double RELEASE_GAP = 0.06;
	/* The end of a motion, in screen pixels at the edge of the canvas: the inertia (per second), the rest */
	private static final double INERTIA_END = 4, REST_END = 0.4;
	/*
	 * Scrolling: the view follows the deltas softly (time constants in seconds): the events of
	 * the trackpad do not arrive in step with the frames (0, 2, 0, 1 pixel steps when slow)
	 */
	private static final double PAN_FOLLOW_TRACKPAD = 0.025, PAN_FOLLOW_WHEEL = 0.05;
	/* The momentum after the fingers left the trackpad: only movements of almost nothing are left out */
	private static final double MOMENTUM_END = 0.05;
	/*
	 * Slower than this (screen pixels per frame): the view moves by device pixels (Retina, drawn
	 * from an image made in the background, see ImageCanvas.setSmoothFine())
	 */
	private static final double FINE_SPEED = 4;
	/* Screen pixels for one count of a wheel without precise deltas */
	private static final double WHEEL_STEP = 12;
	/* The zoom for one wheel count */
	private static final double WHEEL_ZOOM = 1.25;
	/* Trackpad zoom (ctrl/shift + scroll): per screen pixel */
	private static final double PRECISE_ZOOM = 0.01;
	private static final String GESTURE_KEY = "ij.smoothGesture";

	private final ImageCanvas ic;
	private boolean running;
	/* The zoom motion: logarithms of the magnification */
	private double current, target, velocity, follow;
	private boolean input;
	private long lastFrame, lastInput;
	private double ox, oy;
	private int sx, sy;
	/* The scrolling motion: the target and the current view origin (image coordinates) */
	private boolean panning;
	private double panX, panY, panTargetX, panTargetY, panFollow;
	private long panLastFrame;
	private double pinchLast = 1;
	private double lastTimestamp = -1;

	private SmoothView(ImageCanvas ic) {

		this.ic = ic;
	}

	/** The smooth view of the canvas (created at the first use). */
	static SmoothView of(ImageCanvas ic) {

		if(ic.smoothView == null)
			ic.smoothView = new SmoothView(ic);
		return ic.smoothView;
	}

	/**
	 * Adds the wheel listeners (called by the constructor of the canvas before its own
	 * wheel listener: a handled event stops there). Without the option they do nothing.
	 */
	static void installWheel(ImageCanvas ic) {

		Listener wheel = e -> {
			if(ic.smoothAllowed())
				of(ic).wheel(e);
		};
		ic.addListener(SWT.MouseVerticalWheel, wheel);
		ic.addListener(SWT.MouseHorizontalWheel, wheel);
		if(ImageCanvas.smoothZoom)
			installGesture(ic);
	}

	/**
	 * Adds the gesture listener (pinch) once. Only with the option: a gesture listener
	 * changes the handling of touch input on some systems.
	 */
	static void installGesture(ImageCanvas ic) {

		if(ic.isDisposed() || ic.getData(GESTURE_KEY) != null)
			return;
		ic.setData(GESTURE_KEY, Boolean.TRUE);
		ic.addListener(SWT.Gesture, e -> {
			if(ic.smoothAllowed())
				of(ic).gesture(e);
		});
	}

	/*
	 * Pinch: each event zooms by its change of the magnification, around the fingers. Not with
	 * the begin and the end of the gesture: on macOS every two-finger scroll begins as a gesture
	 * too, and its end is not sent (no movement).
	 */
	private void gesture(Event e) {

		switch(e.detail) {
			case SWT.GESTURE_BEGIN:
				pinchLast = 1;
				/* Fingers on the trackpad again: the inertia stops */
				if(running && !input)
					velocity = 0;
				break;
			case SWT.GESTURE_MAGNIFY:
				if(!(e.magnification > 0))
					break;
				double factor = e.magnification / pinchLast;
				pinchLast = e.magnification;
				zoomBy(factor, e.x, e.y, true);
				break;
			case SWT.GESTURE_END:
				/* Released: the inertia begins */
				input = false;
				break;
			default:
				break;
		}
	}

	private void wheel(Event e) {

		ImagePlus imp = ic.getImage();
		if(imp == null)
			return;
		double[] precise = PreciseScroll.current();
		if(precise != null && precise[2] == lastTimestamp) {
			/* The second wheel event (vertical and horizontal) of the same trackpad event */
			consume(e);
			return;
		}
		boolean vertical = e.type == SWT.MouseVerticalWheel;
		boolean zoom = (e.stateMask & (SWT.CONTROL | SWT.SHIFT)) != 0;
		if(zoom) {
			zoomWheel(e, precise, false);
			return;
		}
		java.awt.Rectangle r = ic.getSrcRect();
		boolean whole = r.width >= imp.getWidth() && r.height >= imp.getHeight();
		/*
		 * Stacks: a mouse wheel changes the slice, as before (the space bar held down scrolls). A
		 * trackpad moves the view of a zoomed-in stack (consumed: the slice stays), with the
		 * whole image visible it changes the slice.
		 */
		if(imp.getStackSize() > 1 && Prefs.mouseWheelStackScrolling && !IJ.spaceBarDown() && (precise == null || whole))
			return;
		if(whole)
			return;
		double dx, dy;
		if(precise != null) {
			lastTimestamp = precise[2];
			dx = precise[0];
			dy = precise[1];
			if(precise[3] != 0 && Math.hypot(dx, dy) < MOMENTUM_END) {
				consume(e);
				return;
			}
		} else {
			double d = e.count * WHEEL_STEP;
			boolean horizontal = !vertical || IJ.spaceBarDown() || r.height >= imp.getHeight();
			dx = horizontal ? d : 0;
			dy = horizontal ? 0 : d;
		}
		stop();
		/* The image follows the fingers (the content moves with the delta) */
		panBy(dx, dy, precise != null ? PAN_FOLLOW_TRACKPAD : PAN_FOLLOW_WHEEL);
		consume(e);
	}

	/**
	 * Zooms by a wheel event (handled and consumed): with the precise deltas of a trackpad or
	 * by the count of a wheel. As with the control key towards the user (count < 0) zooms in,
	 * reversed away from the user (as in a GIS).
	 */
	void zoomWheel(Event e, boolean reverse) {

		double[] precise = PreciseScroll.current();
		if(precise != null && precise[2] == lastTimestamp) {
			consume(e);
			return;
		}
		zoomWheel(e, precise, reverse);
	}

	private void zoomWheel(Event e, double[] precise, boolean reverse) {

		double sign = reverse ? -1 : 1;
		if(precise != null) {
			lastTimestamp = precise[2];
			/* Shift: macOS sends the vertical scrolling as horizontal */
			double d = sign * (precise[1] != 0 ? precise[1] : precise[0]);
			if(precise[3] != 0 && Math.abs(d) * PRECISE_ZOOM * edge() < MOMENTUM_END) {
				consume(e);
				return;
			}
			zoomBy(Math.exp(-d * PRECISE_ZOOM), e.x, e.y, true);
		} else if(e.count != 0)
			/* As before: towards the user (count < 0) zooms in */
			zoomBy(Math.pow(WHEEL_ZOOM, -sign * e.count), e.x, e.y, false);
		consume(e);
	}

	private static void consume(Event e) {

		e.doit = false;
		/* No further listeners (the canvas' own wheel listener, the window) */
		e.type = SWT.None;
	}

	/**
	 * A zoom step to the next zoom level (of the target of a running animation) around (sx, sy),
	 * if not inside the canvas around its centre. Animated (the + and - commands, the
	 * magnifier) or at once (ImageCanvas.zoomIn() and zoomOut(), also called in loops until a
	 * magnification is reached). From another thread the call waits for the end of the
	 * animation.
	 */
	static void zoomStep(ImageCanvas ic, int sx, int sy, boolean in, boolean animated) {

		if(Display.getCurrent() == null) {
			Display.getDefault().syncExec(() -> of(ic).step(sx, sy, in, animated));
			long end = System.currentTimeMillis() + 1000;
			while(animated && of(ic).running && System.currentTimeMillis() < end)
				IJ.wait(10);
			return;
		}
		of(ic).step(sx, sy, in, animated);
	}

	private void step(int x, int y, boolean in, boolean animated) {

		if(ic.isDisposed())
			return;
		org.eclipse.swt.graphics.Point size = ic.getSize();
		/* A hidden view lays the canvas out with no size: the size of the view */
		if(size.x <= 0 || size.y <= 0)
			size = new org.eclipse.swt.graphics.Point(ic.dstWidth, ic.dstHeight);
		boolean inside = x >= 0 && y >= 0 && x < size.x && y < size.y;
		if(!inside) {
			x = size.x / 2;
			y = size.y / 2;
		}
		/* The target of a running motion (rounded: exp(log(8)) is 7.999...) */
		double base = running ? Math.round(Math.exp(target) * 1e6) / 1e6 : ic.getMagnification();
		double mag = in ? ic.getHigherMagnification(base) : ImageCanvas.getLowerZoomLevel(base);
		if(Math.abs(mag - base) < 1e-9)
			return;
		if(animated)
			zoomTo(mag, x, y);
		else {
			stop();
			ic.setView(mag, ic.offScreenXD(x), ic.offScreenYD(y), x, y);
			ic.zoomTitle();
		}
	}

	/*
	 * Zooms by factor around (x, y): the target of the motion. Continuous input (pinch,
	 * trackpad) is followed closely and measures the speed for the inertia, a wheel count is
	 * followed more softly.
	 */
	private void zoomBy(double factor, int x, int y, boolean continuous) {

		if(!(factor > 0))
			return;
		long now = System.nanoTime();
		begin(x, y);
		double step = Math.log(factor);
		target = clamp(target + step);
		if(continuous) {
			double dt = input ? (now - lastInput) / 1e9 : 0;
			if(dt > 0.004 && dt < 0.1) {
				double v = step / dt;
				velocity += (v - velocity) * 0.5;
			} else if(!input)
				velocity = 0;
			input = true;
			follow = FOLLOW_GESTURE;
		} else {
			input = false;
			velocity = 0;
			follow = FOLLOW_STEP;
		}
		lastInput = now;
		start();
	}

	/* A zoom step to mag around (x, y) */
	private void zoomTo(double mag, int x, int y) {

		begin(x, y);
		target = clamp(Math.log(mag));
		input = false;
		velocity = 0;
		follow = FOLLOW_STEP;
		start();
	}

	/* The anchor: the image point under (x, y) in the view as it is drawn now */
	private void begin(int x, int y) {

		panning = false;
		if(!running)
			current = target = Math.log(ic.getMagnification());
		/* The same place of the fingers or the cursor: the same image point (no drift by rounding) */
		else if(x == sx && y == sy)
			return;
		ox = ic.offScreenXD(x);
		oy = ic.offScreenYD(y);
		sx = x;
		sy = y;
	}

	private double clamp(double log) {

		double min = Math.log(ImageCanvas.getMinMagnification()), max = Math.log(ic.getMaxMagnification());
		if(log < min || log > max)
			velocity = 0;
		return Math.max(min, Math.min(max, log));
	}

	private void start() {

		if(running)
			return;
		running = true;
		lastFrame = System.nanoTime();
		ic.getDisplay().timerExec(0, this::frame);
	}

	private void frame() {

		if(!running || ic.isDisposed()) {
			running = false;
			return;
		}
		long now = System.nanoTime();
		double dt = Math.max(0.001, Math.min(0.05, (now - lastFrame) / 1e9));
		lastFrame = now;
		/* A trackpad zoom without events (no gesture end): released */
		if(input && (now - lastInput) / 1e9 > RELEASE_GAP)
			input = false;
		if(!input && velocity != 0) {
			double v = Math.max(-INERTIA_MAX, Math.min(INERTIA_MAX, velocity)) * INERTIA_GAIN;
			target = clamp(target + v * dt);
			velocity *= Math.exp(-dt / INERTIA_DECAY);
			/* Ends when slower than half a pixel per frame (no long creeping by single pixels) */
			if(Math.abs(velocity) * INERTIA_GAIN * edge() < INERTIA_END)
				velocity = 0;
		}
		double change = (target - current) * (1 - Math.exp(-dt / follow));
		current += change;
		/* Zooming changes every pixel position: whole screen pixels (cheap), the device image is for moves */
		ic.setSmoothFine(false);
		boolean done = !input && velocity == 0 && Math.abs(target - current) * edge() < REST_END;
		if(done)
			current = target;
		ic.setView(Math.exp(current), ox, oy, sx, sy);
		if(done) {
			running = false;
			ic.zoomTitle();
		} else
			ic.getDisplay().timerExec(15, this::frame);
	}

	/* Half the larger side of the canvas: a change of the log magnification by d moves its edges by d * edge() pixels */
	private double edge() {

		org.eclipse.swt.graphics.Point size = ic.getSize();
		return Math.max(1, Math.max(size.x, size.y) / 2.0);
	}

	/* Scrolls by (dx, dy) screen pixels, followed softly with the time constant tau */
	private void panBy(double dx, double dy, double tau) {

		double mag = ic.getMagnification();
		if(!panning) {
			panX = panTargetX = ic.getViewX();
			panY = panTargetY = ic.getViewY();
		}
		panTargetX -= dx / mag;
		panTargetY -= dy / mag;
		/* Not beyond the image (the view would wait there) */
		java.awt.Rectangle r = ic.getSrcRect();
		ImagePlus imp = ic.getImage();
		org.eclipse.swt.graphics.Point size = ic.getSize();
		panTargetX = Math.max(0, Math.min(panTargetX, Math.max(0, imp.getWidth() - size.x / mag)));
		panTargetY = Math.max(0, Math.min(panTargetY, Math.max(0, imp.getHeight() - size.y / mag)));
		panFollow = tau;
		if(!panning) {
			panning = true;
			panLastFrame = System.nanoTime();
			ic.getDisplay().timerExec(0, this::panFrame);
		}
	}

	private void panFrame() {

		if(!panning || ic.isDisposed()) {
			panning = false;
			return;
		}
		long now = System.nanoTime();
		double dt = Math.max(0.001, Math.min(0.05, (now - panLastFrame) / 1e9));
		panLastFrame = now;
		double k = 1 - Math.exp(-dt / panFollow);
		double mag = ic.getMagnification();
		fine(Math.hypot(panTargetX - panX, panTargetY - panY) * k * mag);
		panX += (panTargetX - panX) * k;
		panY += (panTargetY - panY) * k;
		boolean done = Math.abs(panTargetX - panX) * mag < 0.2 && Math.abs(panTargetY - panY) * mag < 0.2;
		if(done) {
			panX = panTargetX;
			panY = panTargetY;
		}
		ic.panTo(panX, panY);
		if(done)
			panning = false;
		else
			ic.getDisplay().timerExec(8, this::panFrame);
	}

	/*
	 * Device pixels below FINE_SPEED (pixels per frame), whole screen pixels again only above
	 * twice that: the device image is not made again for each speed change
	 */
	private boolean fine;

	private void fine(double speed) {

		fine = fine ? speed < 2 * FINE_SPEED : speed < FINE_SPEED;
		ic.setSmoothFine(fine);
	}

	/* Another change of the view (e.g. the hand tool, a zoom): the scrolling motion ends */
	void stopPan() {

		panning = false;
	}

	private void stop() {

		running = false;
		input = false;
		velocity = 0;
	}

	/**
	 * macOS: the precise scrolling deltas of the trackpad (points, including the momentum) of
	 * the current scroll event, {dx, dy, timestamp, momentum phase (0: the fingers are on the
	 * trackpad)}; null for a mouse wheel and on other
	 * systems (SWT gives the deltas only as whole counts). Read with the internal Cocoa
	 * classes of SWT by reflection.
	 */
	static final class PreciseScroll {

		private static boolean failed = !IJ.isMacOSX();
		private static Method sharedApplication, currentEvent, sel, fpret, bool, msgSend;
		private static long selDx, selDy, selPrecise, selType, selTime, selMomentum;

		static double[] current() {

			if(failed)
				return null;
			try {
				if(sharedApplication == null)
					init();
				Object app = sharedApplication.invoke(null);
				Object event = currentEvent.invoke(app);
				if(event == null)
					return null;
				long id = event.getClass().getField("id").getLong(event);
				/* NSEventTypeScrollWheel */
				if((long)msgSend.invoke(null, id, selType) != 22)
					return null;
				if(!(boolean)bool.invoke(null, id, selPrecise))
					return null;
				double dx = (double)fpret.invoke(null, id, selDx);
				double dy = (double)fpret.invoke(null, id, selDy);
				double time = (double)fpret.invoke(null, id, selTime);
				long momentum = (long)msgSend.invoke(null, id, selMomentum);
				return new double[]{dx, dy, time, momentum};
			} catch(Throwable t) {
				failed = true;
				return null;
			}
		}

		private static void init() throws Exception {

			ClassLoader loader = Display.class.getClassLoader();
			Class<?> os = Class.forName("org.eclipse.swt.internal.cocoa.OS", true, loader);
			Class<?> nsApp = Class.forName("org.eclipse.swt.internal.cocoa.NSApplication", true, loader);
			sel = os.getMethod("sel_registerName", String.class);
			fpret = os.getMethod("objc_msgSend_fpret", long.class, long.class);
			bool = os.getMethod("objc_msgSend_bool", long.class, long.class);
			msgSend = os.getMethod("objc_msgSend", long.class, long.class);
			selDx = (long)sel.invoke(null, "scrollingDeltaX");
			selDy = (long)sel.invoke(null, "scrollingDeltaY");
			selPrecise = (long)sel.invoke(null, "hasPreciseScrollingDeltas");
			selType = (long)sel.invoke(null, "type");
			selTime = (long)sel.invoke(null, "timestamp");
			selMomentum = (long)sel.invoke(null, "momentumPhase");
			currentEvent = nsApp.getMethod("currentEvent");
			sharedApplication = nsApp.getMethod("sharedApplication");
		}
	}
}
