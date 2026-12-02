/*Yes, No, Cancel Dialog copied from the Bio7 project.
 * Author: Marcel Austenfeld*/
package ij.gui;

import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

/**
 * A modal dialog box with a one line message and "Yes", "No" and "Cancel"
 * buttons.
 */
/*Changed for Bio7 using JFace!*/
public class YesNoCancelDialog {

	private boolean cancelPressed, yesPressed;

	public YesNoCancelDialog(String title, String msg) {
		this( title, msg, "  Yes  ", "  No  ");
	}

	public YesNoCancelDialog(String title, String msg, String yesLabel, String noLabel) {
		this(null, title, msg, yesLabel, noLabel);
	}

	/**
	 * A dialog centered over the given shell (e.g., the image window which asks to
	 * save its changes). With null (or a hidden shell) the active window, the
	 * current image window or the ImageJ window is used.
	 */
	public YesNoCancelDialog(Shell parent, String title, String msg) {
		this(parent, title, msg, "  Yes  ", "  No  ");
	}

	public YesNoCancelDialog(Shell parent, String title, String msg, String yesLabel, String noLabel) {
		//if (msg.contains("[NON_BLOCKING]")) {
				//	setModal(false);
				//	msg = msg.replace("[NON_BLOCKING]", "");
				//}
		Display dis = Display.getDefault();
		dis.syncExec(new Runnable() {

			public void run() {

				Shell owner = usable(parent) ? parent : parentShell(Display.getDefault());
				/* Centered over the parent (embedded) or as in AWT ImageJ (standalone) */
				String[] buttons = msg.startsWith("Save") ? new String[] { "Save", "Don't Save", "Cancel" } : new String[] { yesLabel, noLabel, "Cancel" };
				int result = DialogParent.confirm(owner, title, msg, buttons);

				switch (result) {
				case 0:
					yesPressed = true;
					break;
				case 1:

					break;
				case 2:
					cancelPressed = true;
					break;

				default:
					break;
				}
			}
		});

	}

	/*
	 * The shell to center the dialog over (a visible one): the active shell, the
	 * current image window or the ImageJ window. Null centers the dialog on the
	 * monitor (before: a new invisible shell, so the dialog was at its position,
	 * at the top left).
	 */
	static Shell parentShell(Display display) {
		return DialogParent.get(display);
	}

	private static boolean usable(Shell shell) {
		return DialogParent.usable(shell);
	}

	/** Returns true if the user dismissed dialog by pressing "Cancel". */
	public boolean cancelPressed() {
		return cancelPressed;
	}

	/** Returns true if the user dismissed dialog by pressing "Yes". */
	public boolean yesPressed() {
		return yesPressed;
	}

	void closeDialog() {
		// dispose();
	}
}
