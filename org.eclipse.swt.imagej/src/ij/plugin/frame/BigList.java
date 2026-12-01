package ij.plugin.frame;

import java.util.ArrayList;
import java.util.Collection;
import java.util.concurrent.atomic.AtomicBoolean;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;

/**
 * A replacement for org.eclipse.swt.widgets.List that can hold hundreds of
 * thousands of rows on Windows (used by the RoiManager).
 *
 * Why this exists: SWT's List is a native LISTBOX. Its scroll position arrives
 * in the high word of WM_VSCROLL's wParam, which is 16 bits, so it wraps at
 * 65536 and the widget starts repainting from row 0. A Table created with
 * SWT.VIRTUAL is a SysListView32 in LVS_OWNERDATA mode, which is built for
 * large item counts and scrolls correctly.
 *
 * The strings live in this object, not in the widget. Row text is handed to the
 * Table only when Windows asks to paint that row (SWT.SetData), so populating
 * 100k rows costs almost nothing.
 *
 * Threads: the content (add, remove, setItem, getItem, getItemCount, ...) may be
 * used from any thread, e.g., the particle analysis adds its ROIs in its own
 * thread without a syncExec for each row. The widget is updated in the user
 * interface thread (asyncExec, many changes coalesced into one update). The
 * selection, the scrolling and the widget itself (getControl()) belong to the
 * user interface thread.
 *
 * The public methods mirror the subset of List's API that RoiManager uses. Where
 * a Control is required (layout, focus, listeners, dispose) use getControl().
 */
public class BigList {

	private final Table table;
	private final Display display;
	/* The texts (guarded by itself) */
	private final ArrayList<String> model = new ArrayList<String>();
	private final TableColumn column;
	/*
	 * The changes of the rows the selection of the widget does not know yet (guarded
	 * by the model): CLEAR (all rows replaced or removed), the index of a removed row
	 * or -(index + 2) for an inserted row. See syncSelection().
	 */
	private final ArrayList<Integer> selectionChanges = new ArrayList<Integer>();
	private static final int CLEAR = -1;

	/** Coalesces many add()/remove() calls into one native item-count update. */
	private final AtomicBoolean syncPending = new AtomicBoolean(false);
	private volatile int batchDepth;

	/** Creates the list (in the user interface thread). */
	public BigList(Composite parent, boolean multi) {
		int style = SWT.VIRTUAL | SWT.V_SCROLL | SWT.H_SCROLL | SWT.BORDER
				| SWT.FULL_SELECTION | (multi ? SWT.MULTI : SWT.SINGLE);
		table = new Table(parent, style);
		display = table.getDisplay();
		table.setHeaderVisible(false);
		table.setLinesVisible(false);

		column = new TableColumn(table, SWT.LEFT);
		column.setWidth(200);

		table.addListener(SWT.SetData, new Listener() {
			public void handleEvent(Event event) {
				TableItem item = (TableItem) event.item;
				int index = event.index;
				String text = getItem(index);
				if (text != null)
					item.setText(text);
			}
		});

		// Keep the single column as wide as the client area.
		table.addListener(SWT.Resize, new Listener() {
			public void handleEvent(Event event) {
				int w = table.getClientArea().width;
				if (w > 0)
					column.setWidth(w);
			}
		});
	}

	// ---------------------------------------------------------------- content

	public void add(String s) {
		synchronized (model) {
			model.add(s);
		}
		requestSync();
	}

	public void add(String s, int index) {
		synchronized (model) {
			if (index < 0 || index > model.size())
				index = model.size();
			model.add(index, s);
			if (index < model.size() - 1)
				selectionChange(-(index + 2));
		}
		requestSync();
	}

	public void addAll(Collection<String> items) {
		synchronized (model) {
			model.addAll(items);
		}
		requestSync();
	}

	public void setItem(int index, String s) {
		synchronized (model) {
			if (index < 0 || index >= model.size())
				return;
			model.set(index, s);
		}
		if (isUiThread()) {
			if (!table.isDisposed() && index < table.getItemCount())
				table.clear(index); // force a re-request of this row's text
		} else
			requestSync();
	}

	public void remove(int index) {
		synchronized (model) {
			if (index < 0 || index >= model.size())
				return;
			model.remove(index);
			selectionChange(index);
		}
		requestSync();
	}

	/** Indices need not be sorted; duplicates are tolerated. */
	public void remove(int[] indices) {
		if (indices == null || indices.length == 0)
			return;
		int[] sorted = indices.clone();
		java.util.Arrays.sort(sorted);
		synchronized (model) {
			for (int i = sorted.length - 1; i >= 0; i--) {
				if (i < sorted.length - 1 && sorted[i] == sorted[i + 1])
					continue;
				if (sorted[i] >= 0 && sorted[i] < model.size()) {
					model.remove(sorted[i]);
					selectionChange(sorted[i]);
				}
			}
		}
		requestSync();
	}

	public void remove(String s) {
		synchronized (model) {
			int i = model.indexOf(s);
			if (i < 0)
				return;
			model.remove(i);
			selectionChange(i);
		}
		requestSync();
	}

	public void removeAll() {
		synchronized (model) {
			model.clear();
			selectionChange(CLEAR);
		}
		requestSync();
	}

	/** Replaces all texts (e.g., sorted), no row is selected then. */
	public void setItems(Collection<String> items) {
		synchronized (model) {
			model.clear();
			model.addAll(items);
			selectionChange(CLEAR);
		}
		requestSync();
	}

	public String getItem(int index) {
		synchronized (model) {
			return (index >= 0 && index < model.size()) ? model.get(index) : null;
		}
	}

	public String[] getItems() {
		synchronized (model) {
			return model.toArray(new String[model.size()]);
		}
	}

	public int getItemCount() {
		synchronized (model) {
			return model.size();
		}
	}

	public int indexOf(String s) {
		synchronized (model) {
			return model.indexOf(s);
		}
	}

	// -------------------------------------------------------------- selection
	// (user interface thread)

	/*
	 * Remembers a change of the rows for the selection (the caller holds the model).
	 * The rows of an empty selection need no changes.
	 */
	private void selectionChange(int change) {
		if (change == CLEAR)
			selectionChanges.clear();
		else if (!selectionChanges.isEmpty() && selectionChanges.get(0) == CLEAR)
			return;
		selectionChanges.add(change);
	}

	/*
	 * The widget keeps its selection by the row numbers: if rows have been removed,
	 * inserted or replaced, the selection follows its rows (a removed row isn't
	 * selected anymore). Called before each access to the selection, thus also a
	 * macro which deletes or sorts never finds an old selection.
	 * 
	 * Returns the number of rows which belongs to the selection (read in one step with
	 * the changes: with a later number the widget could drop a selected last row).
	 */
	private int syncSelection() {
		ArrayList<Integer> changes;
		int size;
		synchronized (model) {
			size = model.size();
			if (selectionChanges.isEmpty())
				return size;
			changes = new ArrayList<Integer>(selectionChanges);
			selectionChanges.clear();
		}
		if (table.isDisposed())
			return size;
		int[] sel = table.getSelectionIndices();
		int n = sel.length;
		if (n == 0)
			return size;
		java.util.Arrays.sort(sel);
		for (int change : changes) {
			if (change == CLEAR) {
				n = 0;
			} else if (change >= 0) {
				int pos = java.util.Arrays.binarySearch(sel, 0, n, change);
				boolean removed = pos >= 0;
				if (!removed)
					pos = -(pos + 1);
				else
					n--;
				for (int i = pos; i < n; i++)
					sel[i] = (removed ? sel[i + 1] : sel[i]) - 1;
			} else {
				int pos = java.util.Arrays.binarySearch(sel, 0, n, -(change + 2));
				for (int i = pos >= 0 ? pos : -(pos + 1); i < n; i++)
					sel[i]++;
			}
			if (n == 0)
				break;
		}
		table.deselectAll();
		if (table.getItemCount() != size)
			table.setItemCount(size);
		/* select() and not setSelection(): the list isn't scrolled */
		if (n > 0)
			table.select(java.util.Arrays.copyOf(sel, n));
		return size;
	}

	public int getSelectionIndex() {
		syncSelection();
		int[] sel = table.getSelectionIndices();
		return sel.length == 0 ? -1 : sel[0];
	}

	public int[] getSelectionIndices() {
		syncSelection();
		return table.getSelectionIndices();
	}

	public int getSelectionCount() {
		syncSelection();
		return table.getSelectionCount();
	}

	public boolean isSelected(int index) {
		syncSelection();
		return table.isSelected(index);
	}

	public String[] getSelection() {
		syncSelection();
		int[] sel = table.getSelectionIndices();
		String[] out = new String[sel.length];
		for (int i = 0; i < sel.length; i++)
			out[i] = getItem(sel[i]);
		return out;
	}

	public void setSelection(int index) {
		flush();
		table.setSelection(index);
	}

	public void setSelection(int[] indices) {
		flush();
		table.setSelection(indices);
	}

	public void select(int index) {
		flush();
		table.select(index);
	}

	public void deselect(int index) {
		syncSelection();
		table.deselect(index);
	}

	public void deselectAll() {
		syncSelection();
		table.deselectAll();
	}

	public void selectAll() {
		flush();
		table.selectAll();
	}

	// ------------------------------------------------------------- scrolling

	public void showSelection() {
		flush();
		table.showSelection();
	}

	public void setTopIndex(int index) {
		flush();
		table.setTopIndex(index);
	}

	public int getTopIndex() {
		return table.getTopIndex();
	}

	// ------------------------------------------------------------- delegation

	/** The real widget: use for setLayoutData, dispose, setFocus, listeners, etc. */
	public Table getControl() {
		return table;
	}

	public void addSelectionListener(SelectionListener l) {
		table.addSelectionListener(l);
	}

	public void removeSelectionListener(SelectionListener l) {
		table.removeSelectionListener(l);
	}

	public void addListener(int eventType, Listener l) {
		table.addListener(eventType, l);
	}

	public void setFont(Font font) {
		table.setFont(font);
	}

	public Font getFont() {
		return table.getFont();
	}

	public void setEnabled(boolean enabled) {
		table.setEnabled(enabled);
	}

	public void setMenu(Menu menu) {
		table.setMenu(menu);
	}

	public void redraw() {
		table.redraw();
	}

	/** Thread-safe. */
	public boolean isDisposed() {
		return table.isDisposed();
	}

	// ------------------------------------------------------------- batching

	/**
	 * Optional. Wrap a long add/remove loop in begin/endBatch to guarantee a
	 * single widget update. Without it, updates are coalesced automatically on
	 * the next pass of the event loop.
	 */
	public synchronized void beginBatch() {
		batchDepth++;
	}

	public synchronized void endBatch() {
		if (--batchDepth <= 0) {
			batchDepth = 0;
			flush();
		}
	}

	private boolean isUiThread() {
		return display.getThread() == Thread.currentThread();
	}

	/* One widget update for all changes until it runs (any thread) */
	private void requestSync() {
		if (batchDepth > 0 || table.isDisposed() || display.isDisposed())
			return;
		if (!syncPending.compareAndSet(false, true))
			return;
		display.asyncExec(this::update);
	}

	/**
	 * Push the model size into the widget: at once in the user interface thread,
	 * else as soon as the user interface thread is free.
	 */
	public void flush() {
		if (isUiThread())
			update();
		else {
			syncPending.set(false);
			requestSync();
		}
	}

	private void update() {
		syncPending.set(false);
		if (table.isDisposed())
			return;
		int size = syncSelection();
		if (table.getItemCount() != size)
			table.setItemCount(size);
		table.clearAll();
	}
}
