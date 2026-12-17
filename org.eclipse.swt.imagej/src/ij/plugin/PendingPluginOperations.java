package ij.plugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

import ij.IJ;

/**
 * Applies changes to the plugins folder that could not be made while ImageJ was running, because the jar
 * files of loaded plugins are locked (on Windows). A plugin manager writes them to the file
 * {@code plugins.pending} next to the plugins folder; they are applied once at startup, before the plugins
 * folder is scanned.
 * <p>
 * One operation per line, absolute paths separated by a tab, lines starting with # are comments:
 *
 * <pre>
 * delete	&lt;file in the plugins folder&gt;
 * move	&lt;file in the ImageJ folder&gt;	&lt;file in the plugins folder&gt;
 * </pre>
 *
 * Only files inside the plugins folder are deleted or replaced, and only files from the folder that contains
 * the plugins folder are moved. Operations that fail (still locked) are kept for the next start.
 */
public final class PendingPluginOperations {

	public static final String FILE_NAME = "plugins.pending";
	private static boolean applied;

	private PendingPluginOperations() {
	}

	/** Applies the pending operations the first time it is called; later calls do nothing. */
	public static synchronized void applyOnce(String pluginsPath) {

		if(applied || pluginsPath == null)
			return;
		applied = true;
		try {
			apply(new File(pluginsPath).getAbsoluteFile());
		} catch(Throwable e) { // never prevent ImageJ from starting
			IJ.log("Pending plugin operations: " + e);
		}
	}

	/** Returns the number of operations done. */
	static int apply(File pluginsDir) throws IOException {

		File root = pluginsDir.getParentFile();
		if(root == null)
			return 0;
		File file = new File(root, FILE_NAME);
		if(!file.isFile())
			return 0;
		List<String> remaining = new ArrayList<>();
		int done = 0;
		for(String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
			if(line.isBlank() || line.startsWith("#"))
				continue;
			String[] parts = line.split("\t");
			try {
				if(parts.length == 2 && parts[0].equals("delete")) {
					File target = new File(parts[1]);
					if(isInside(pluginsDir, target))
						Files.deleteIfExists(target.toPath());
					done++;
				} else if(parts.length == 3 && parts[0].equals("move")) {
					File source = new File(parts[1]);
					File target = new File(parts[2]);
					if(isInside(root, source) && isInside(pluginsDir, target) && source.isFile()) {
						File parent = target.getParentFile();
						if(parent != null && !parent.isDirectory())
							parent.mkdirs();
						Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
					}
					done++;
				} // unknown lines are dropped
			} catch(IOException stillLocked) {
				remaining.add(line);
			}
		}
		if(remaining.isEmpty()) {
			Files.deleteIfExists(file.toPath());
		} else {
			remaining.add(0, "# Not yet applied (files still in use)");
			Files.write(file.toPath(), remaining, StandardCharsets.UTF_8);
		}
		if(IJ.debugMode)
			IJ.log("PendingPluginOperations: " + done + " done, " + (remaining.isEmpty() ? 0 : remaining.size() - 1) + " kept");
		return done;
	}

	private static boolean isInside(File dir, File f) throws IOException {

		String d = dir.getCanonicalPath();
		if(!d.endsWith(File.separator))
			d += File.separator;
		return f.getCanonicalPath().startsWith(d);
	}
}
