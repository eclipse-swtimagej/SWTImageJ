package ij.gui;

import org.eclipse.swt.widgets.Display;

import ij.IJ;

/**
 * SWT counterpart of the Enqueuer of ImageJ 1.54u11: widget calls from any thread without
 * waiting for the user interface thread.
 * <p>
 * {@link #run(Runnable)} runs immediately on the user interface thread, otherwise it is
 * queued with Display.asyncExec and returns at once, i.e., the change happens later. Queued
 * runnables keep their order (also with syncExec, which uses the same queue). Since it never
 * waits, it may be called while holding a lock (in synchronized code).
 * <p>
 * {@link #runAndWait(Runnable)} waits until the user interface thread has run it (syncExec).
 * Never call it while holding a lock that code on the user interface thread may need
 * (painting, listeners, synchronized WindowManager methods, ...): the user interface thread
 * would wait for the lock and the calling thread for the user interface thread, a deadlock.
 */
public class SwtEnqueuer {

	/* The display of the user interface thread, remembered on first use there */
	private static volatile Display display;

	private SwtEnqueuer() {

	}

	/**
	 * The display of the user interface thread. From another thread the remembered display,
	 * otherwise Display.getDefault() (as before).
	 */
	public static Display getDisplay() {

		Display current = Display.getCurrent();
		if(current != null) {
			display = current;
			return current;
		}
		Display d = display;
		return d != null && !d.isDisposed() ? d : Display.getDefault();
	}

	/**
	 * Runs r immediately on the user interface thread (exceptions are thrown to the caller),
	 * otherwise queues it with asyncExec (exceptions are reported by IJ.handleException). Does
	 * nothing if the display is disposed.
	 */
	public static void run(Runnable r) {

		Display d = getDisplay();
		if(d.getThread() == Thread.currentThread()) {
			r.run();
			return;
		}
		if(d.isDisposed())
			return;
		try {
			d.asyncExec(() -> {
				try {
					r.run();
				} catch(Throwable e) {
					IJ.handleException(e);
				}
			});
		} catch(org.eclipse.swt.SWTException e) {
			/* Disposed meanwhile (shutdown) */
		}
	}

	/**
	 * Runs r on the user interface thread and waits until it has finished. See the class
	 * documentation: not while holding a lock.
	 */
	public static void runAndWait(Runnable r) {

		Display d = getDisplay();
		if(d.getThread() == Thread.currentThread()) {
			r.run();
			return;
		}
		if(d.isDisposed())
			return;
		d.syncExec(r);
	}
}
