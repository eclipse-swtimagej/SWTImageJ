package ij.gui;

import java.util.function.Consumer;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

import ij.IJ;
import ij.ImageJ;
import ij.ImagePlus;
import ij.WindowManager;

/**
 * The parent shell of the SWT dialogs of ImageJ (messages, file and folder
 * dialogs, questions), so they are centered over a visible window and not at
 * the position of a new invisible shell (top left).
 */
public final class DialogParent {

	private DialogParent() {
	}

	/**
	 * A visible shell: the active shell, the current image window or the ImageJ
	 * window. Call it in the user interface thread.
	 *
	 * @return the shell or null if no window is visible
	 */
	public static Shell get(Display display) {
		Shell active = display.getActiveShell();
		if (usable(active)) {
			return active;
		}
		ImagePlus imp = WindowManager.getCurrentImage();
		ImageWindow win = imp != null ? imp.getWindow() : null;
		if (win != null && usable(win.getShell())) {
			return win.getShell();
		}
		ImageJ ij = IJ.getInstance();
		if (ij != null && usable(ij.getShell())) {
			return ij.getShell();
		}
		return null;
	}

	/**
	 * Runs the code with a parent shell for a dialog (in the user interface
	 * thread). Without a visible window a temporary invisible shell in the middle of
	 * the primary monitor is used (and disposed afterwards).
	 */
	public static void run(Display display, Consumer<Shell> dialog) {
		Shell parent = get(display);
		Shell temporary = null;
		if (parent == null) {
			temporary = new Shell(display, SWT.NO_TRIM | SWT.ON_TOP);
			Rectangle area = display.getPrimaryMonitor().getClientArea();
			temporary.setBounds(area.x + area.width / 2, area.y + area.height / 3, 1, 1);
			parent = temporary;
		}
		try {
			dialog.accept(parent);
		} finally {
			if (temporary != null && !temporary.isDisposed()) {
				temporary.dispose();
			}
		}
	}

	/**
	 * The location of a dialog as in AWT ImageJ (GUI.centerOnImageJScreen) for the
	 * standalone ImageJ: horizontally centered on the screen of the ImageJ window,
	 * at a quarter of the free height.
	 *
	 * @return the location or null embedded (e.g., in Bio7: centered over the
	 *         parent window)
	 */
	public static Point awtLocation(Display display, Point size) {
		ImageJ ij = IJ.getInstance();
		if (ImageJ.SWT_MODE != ImageJ.STANDALONE || ij == null || ij.getShell() == null || ij.getShell().isDisposed()) {
			return null;
		}
		Rectangle area = ij.getShell().getMonitor().getClientArea();
		return new Point(area.x + Math.max(0, (area.width - size.x) / 2), area.y + Math.max(0, (area.height - size.y) / 4));
	}

	/**
	 * A JFace question dialog (e.g., Save, Don't Save, Cancel): centered over the
	 * parent, standalone as in AWT ImageJ.
	 *
	 * @return the index of the pressed button (-1 if closed)
	 */
	public static int confirm(Shell parent, String title, String message, String[] buttons) {
		org.eclipse.jface.dialogs.MessageDialog dialog = new org.eclipse.jface.dialogs.MessageDialog(parent, title, null, message,
				org.eclipse.jface.dialogs.MessageDialog.CONFIRM, buttons, 0) {
			@Override
			protected Point getInitialLocation(Point initialSize) {
				Point awt = awtLocation(getShell().getDisplay(), initialSize);
				return awt != null ? awt : super.getInitialLocation(initialSize);
			}
		};
		return dialog.open();
	}

	public static boolean usable(Shell shell) {
		return shell != null && !shell.isDisposed() && shell.isVisible() && !shell.getMinimized();
	}
}
