package ij.text;

/**
 * Displays the text windows of ImageJ (the "Results" and the other tables, the
 * "Log" and the other text windows) in views of an application which embeds
 * ImageJ, instead of in windows. The provider decides in {@link #accepts} which
 * windows it displays (e.g., by {@link TextWindow#isTable()} or the title). The
 * TextWindow and its TextPanel of an accepted window still exist, but hidden:
 * they keep the text, the selection and all functions (macros, plugins and menu
 * commands work as with a visible window). The provider reads the text from the
 * TextPanel (getColumnHeadings, getLineCount, getLine, getText, the selection)
 * and calls TextPanel or TextWindow methods for the actions of its view (e.g.,
 * setSelection, clearSelection, close).
 * <p>
 * Register a provider with {@link TextWindow#setViewProvider}; without a
 * provider (the default) the text windows are displayed as usual.
 * <p>
 * The methods may be called in any thread (e.g., by a macro which adds rows or
 * writes to the Log), except accepts, which is called in the user interface
 * thread. Many calls of changed may follow each other (e.g., one for each
 * measured row): the provider should collect them and update its view once.
 */
public interface TextWindowViewProvider {

	/**
	 * Returns true if this text window is displayed by the provider (called in the
	 * user interface thread when the window is created, or when the provider is
	 * registered or updated, see {@link TextWindow#updateViewProvider()}).
	 */
	boolean accepts(TextWindow win);

	/** Shows the text in the view (a new window, or brought to front). */
	void show(TextWindow win);

	/** The title, the column headings or the lines of the text have changed. */
	void changed(TextWindow win);

	/**
	 * The selected lines have changed (see TextPanel.getSelectionStart and
	 * getSelectionEnd; -1 if no line is selected).
	 */
	void selectionChanged(TextWindow win);

	/**
	 * The text is no longer displayed by the provider: the window was closed, or
	 * the provider was removed, replaced or no longer accepts it (then the text is
	 * displayed in its window again).
	 */
	void closed(TextWindow win);
}
