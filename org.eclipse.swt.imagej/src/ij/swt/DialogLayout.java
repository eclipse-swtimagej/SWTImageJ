package ij.swt;

import java.util.HashSet;
import java.util.Set;

import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;

/**
 * Resizing of dialogs with plots (e.g., Brightness/Contrast, Threshold): a larger
 * dialog gives the extra height to the plots (the other rows keep their height and
 * grow in width only), and the dialog cannot be made smaller than its content (the
 * rows of a GridLayout would be squeezed and their texts clipped). Also applies to
 * the controls in a view of an embedding application (see {@link Dockable}).
 */
public final class DialogLayout {

	private DialogLayout() {

	}

	/**
	 * Called in the user interface thread after the shell has been packed (before it
	 * is shown).
	 *
	 * @param shell
	 *            the packed shell of the dialog
	 * @param plots
	 *            the controls which take the extra height
	 */
	public static void growPlots(Shell shell, Control... plots) {

		if(shell == null || shell.isDisposed())
			return;
		Set<Control> growing = new HashSet<Control>();
		for(Control plot : plots) {
			/* The plot and its parents up to the shell */
			for(Control c = plot; c != null && c != shell; c = c.getParent())
				growing.add(c);
		}
		keepHeight(shell, growing);
		shell.layout(true, true);
		shell.setMinimumSize(shell.computeSize(SWT.DEFAULT, SWT.DEFAULT));
	}

	/* The rows without a plot take no extra height */
	private static void keepHeight(Composite parent, Set<Control> growing) {

		for(Control child : parent.getChildren()) {
			if(!growing.contains(child) && child.getLayoutData() instanceof GridData data)
				data.grabExcessVerticalSpace = false;
			if(child instanceof Composite composite)
				keepHeight(composite, growing);
		}
	}
}
