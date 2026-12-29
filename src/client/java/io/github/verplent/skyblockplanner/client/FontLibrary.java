package io.github.verplent.skyblockplanner.client;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import org.lwjgl.system.Configuration;
import org.lwjgl.system.Library;
import org.lwjgl.system.Platform;
import org.lwjgl.system.SharedLibrary;
import org.lwjgl.system.linux.DynamicLinkLoader;
import org.lwjgl.util.freetype.FreeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps the browser from crashing the game's fonts on Linux.
 *
 * <p>The game's FreeType has its own HarfBuzz built in, but Linux only looks up each of its functions when it is first
 * called. The browser loads GTK, which makes the system's HarfBuzz visible to the whole game. If that happens while the
 * game still loads its fonts, the rest of the functions come from the system's HarfBuzz, which does not understand the
 * data of the other one. So FreeType is loaded here before anything else, with all of its functions looked up at once.
 */
public final class FontLibrary implements PreLaunchEntrypoint {
	private static final Logger LOGGER = LoggerFactory.getLogger("SkyBlock Planner");

	@Override
	public void onPreLaunch() {
		// A library that was chosen with a Java argument stays.
		if (Platform.get() != Platform.LINUX || Configuration.FREETYPE_LIBRARY_NAME.get() != null) return;
		try {
			// LWJGL unpacks the file and loads it, but without the lookup. That can only be chosen when a library is loaded
			// for the first time, so it has to go again.
			SharedLibrary lazy = Library.loadNative(FreeType.class, "org.lwjgl.freetype", Platform.mapLibraryNameBundled("freetype"), true);
			String path = lazy.getPath();
			lazy.free();
			// It is never closed, so LWJGL gets this one when the game loads its fonts.
			if (path == null || DynamicLinkLoader.dlopen(path, DynamicLinkLoader.RTLD_NOW) == 0) {
				LOGGER.warn("The game's font library could not be prepared for the browser: {}", path == null ? "no path" : DynamicLinkLoader.dlerror());
			}
		} catch (RuntimeException | LinkageError e) {
			LOGGER.warn("The game's font library could not be prepared for the browser", e);
		}
	}
}
