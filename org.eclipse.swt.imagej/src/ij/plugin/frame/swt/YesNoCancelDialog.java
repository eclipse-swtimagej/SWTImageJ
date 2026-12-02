package ij.plugin.frame.swt;

import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

/**
 * A modal dialog box with a one line message and "Yes", "No" and "Cancel"
 * buttons.
 */
/* Changed using JFace! */
public class YesNoCancelDialog {

	private boolean cancelPressed, yesPressed;

	public YesNoCancelDialog(Shell parent, String title, String msg) {

		this(parent, title, msg, "  Yes  ", "  No  ");
	}

	public YesNoCancelDialog(Shell parent, String title, String msg, String yesLabel, String noLabel) {

		Display dis = Display.getDefault();
		dis.syncExec(new Runnable() {

			public void run() {

				/* Centered over the parent (embedded) or as in AWT ImageJ (standalone) */
				String[] buttons = msg.startsWith("Save") ? new String[]{"Save", "Don't Save", "Cancel"} : new String[]{yesLabel, noLabel, "Cancel"};
				int result = ij.gui.DialogParent.confirm(ij.gui.DialogParent.usable(parent) ? parent : ij.gui.DialogParent.get(Display.getDefault()), title, msg, buttons);
				switch(result) {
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
