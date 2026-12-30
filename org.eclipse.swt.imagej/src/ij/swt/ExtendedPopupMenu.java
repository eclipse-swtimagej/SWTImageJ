package ij.swt;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;

import ij.IJ;
import ij.Menus;
import ij.gui.ImageCanvas;

/**
 * The context menu of the image canvas in an embedding application: an "ImageJ"
 * menu with a copy of the ImageJ menu bar.
 */
public class ExtendedPopupMenu {

	public ExtendedPopupMenu(Menu popup, ImageCanvas imageCanvas) {

		/* Dispose the items of a previous menu and recreate them dynamically! */
		for(MenuItem it : popup.getItems()) {
			it.dispose();
		}
		Menu menuSub = new Menu(popup);
		MenuItem menuItem = new MenuItem(popup, SWT.CASCADE);
		menuItem.setMenu(menuSub);
		menuItem.setText("ImageJ");
		Menu cascadeMenu = menuItem.getMenu();
		builtImageJContextMenu(cascadeMenu);
		/*
		 * To add a new Menu:
		 * new MenuItem(popup, SWT.SEPARATOR);
		 */
	}

	public void builtImageJContextMenu(Menu builtMenu) {

		Menu menuBar = Menus.getMenuBar();
		recurseMenu(menuBar, builtMenu);
	}

	private void recurseMenu(Menu fromMenu, Menu menuToBuild) {

		int items = fromMenu.getItemCount();
		if(items == 0)
			return;
		for(int i = 0; i < items; i++) {
			MenuItem fromMenuItem = fromMenu.getItem(i);
			String label = fromMenuItem.getText();
			Object data = fromMenuItem.getData("ActionCommand");
			if((fromMenuItem.getStyle() & SWT.SEPARATOR) != 0) {
				new MenuItem(menuToBuild, SWT.SEPARATOR);
			} else if((fromMenuItem.getStyle() & SWT.CASCADE) == 0) {
				if((fromMenuItem.getStyle() & SWT.CHECK) != 0) {
					MenuItem menuItem = new MenuItem(menuToBuild, SWT.CHECK);
					menuItem.setText(label);
					boolean selectionState = fromMenuItem.getSelection();
					menuItem.setSelection(selectionState);
					menuItem.setData(data);
					menuItem.addSelectionListener(new SelectionListener() {

						public void widgetSelected(SelectionEvent e) {

							String cmd = (String)data;
							if(data != null) {
								IJ.doCommand(cmd);
							} else {
								IJ.doCommand(label);
							}
						}

						public void widgetDefaultSelected(SelectionEvent e) {

						}
					});
				} else {
					MenuItem menuItem = new MenuItem(menuToBuild, SWT.NONE);
					menuItem.setText(label);
					menuItem.setData(data);
					menuItem.addSelectionListener(new SelectionListener() {

						public void widgetSelected(SelectionEvent e) {

							String cmd = (String)data;
							if(data != null) {
								IJ.doCommand(cmd);
							} else {
								IJ.doCommand(label);
							}
						}

						public void widgetDefaultSelected(SelectionEvent e) {

						}
					});
				}
			} else {
				Menu menuSub = new Menu(menuToBuild);
				MenuItem menuItem = new MenuItem(menuToBuild, SWT.CASCADE);
				menuItem.setMenu(menuSub);
				menuItem.setText(label);
				menuItem.setData(data);
				Menu cascadeMenu = fromMenuItem.getMenu();
				recurseMenu(cascadeMenu, menuSub);
			}
		}
	}
}
