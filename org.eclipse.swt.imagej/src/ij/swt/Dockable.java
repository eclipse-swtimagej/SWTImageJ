package ij.swt;

import org.eclipse.swt.widgets.Shell;

/**
 * Marks the window of a plugin which an embedding application (see
 * {@link ImageJHost}) may show in a view of its own instead of a separate window.
 * The marks are data of the shell, set before the shell is shown. The host
 * moves the controls of the shell into its view when the shell is shown and
 * keeps the (empty) shell hidden, e.g., for the dialogs of the plugin.
 */
public final class Dockable {

	/** The data key of the name of the view (e.g., "Threshold"). */
	public static final String NAME = "swtimagej.dockable";
	/** The data key of the menu command which opens the window (it shows the view again). */
	public static final String COMMAND = "swtimagej.dockable.command";
	/**
	 * The data key which asks the host to close the window when the view is closed:
	 * the controls go back into the shell, then the shell is closed (the
	 * ShellListener of the plugin saves its settings and stops its threads).
	 */
	public static final String CLOSE = "swtimagej.dockable.close";

	private Dockable() {

	}

	/**
	 * Marks the shell as a window which may be shown in a view of the host.
	 *
	 * @param shell
	 *            the shell of the plugin (before it is shown)
	 * @param name
	 *            the name of the view
	 * @param command
	 *            the menu command which opens the window or null
	 */
	public static void mark(Shell shell, String name, String command) {

		if(shell == null || shell.isDisposed())
			return;
		shell.setData(NAME, name);
		if(command != null)
			shell.setData(COMMAND, command);
		shell.setData(CLOSE, Boolean.TRUE);
	}
}
