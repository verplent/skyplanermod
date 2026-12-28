package io.github.verplent.skyblockplanner.client;

import com.mojang.blaze3d.Blaze3D;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import java.util.Vector;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.cef.CefClient;
import org.cef.CefSettings;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.callback.CefBeforeDownloadCallback;
import org.cef.callback.CefContextMenuParams;
import org.cef.callback.CefDownloadItem;
import org.cef.callback.CefFileDialogCallback;
import org.cef.callback.CefJSDialogCallback;
import org.cef.callback.CefMenuModel;
import org.cef.handler.CefContextMenuHandlerAdapter;
import org.cef.handler.CefDialogHandler;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefDownloadHandlerAdapter;
import org.cef.handler.CefJSDialogHandlerAdapter;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.cef.handler.CefRequestHandlerAdapter;
import org.cef.misc.BoolRef;
import org.cef.network.CefRequest;
//? if >=26.3 {
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.system.MemoryUtil;
//?} else {
/*import org.lwjgl.PointerBuffer;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
*///?}

/** What a normal browser does around its pages: links, questions, and choosing and saving files. */
final class PageEvents {
	/** Opens links in the system's browser. The game test replaces it. */
	static Consumer<URI> opener = link -> Blaze3D.openUri(link);

	private PageEvents() {
	}

	static void addTo(CefClient client) {
		client.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
			@Override
			public boolean onBeforePopup(CefBrowser browser, CefFrame frame, String url, String name) {
				openLink(url);
				return true;
			}
		});
		client.addRequestHandler(new CefRequestHandlerAdapter() {
			@Override
			public boolean onBeforeBrowse(CefBrowser browser, CefFrame frame, CefRequest request, boolean userGesture, boolean redirect) {
				if (!frame.isMain() || request.getURL().startsWith(PageServer.ORIGIN + "/")) return false;
				openLink(request.getURL());
				return true;
			}

			@Override
			public void onRenderProcessTerminated(CefBrowser browser, TerminationStatus status, int code, String text) {
				PlannerApp.LOGGER.error("The page crashed: {} {}", status, text);
				browser.reload();
			}
		});
		client.addContextMenuHandler(new CefContextMenuHandlerAdapter() {
			@Override
			public void onBeforeContextMenu(CefBrowser browser, CefFrame frame, CefContextMenuParams params, CefMenuModel model) {
				model.clear();
			}
		});
		client.addDisplayHandler(new CefDisplayHandlerAdapter() {
			@Override
			public boolean onConsoleMessage(CefBrowser browser, CefSettings.LogSeverity level, String message, String source, int line) {
				if (level == CefSettings.LogSeverity.LOGSEVERITY_ERROR) PlannerApp.LOGGER.warn("{}:{}: {}", source, line, message);
				return true;
			}
		});
		client.addJSDialogHandler(new CefJSDialogHandlerAdapter() {
			@Override
			public boolean onJSDialog(CefBrowser browser, String origin, JSDialogType type, String message, String input,
					CefJSDialogCallback callback, BoolRef suppress) {
				Minecraft.getInstance().execute(() -> ask(message, type == JSDialogType.JSDIALOGTYPE_ALERT, yes -> callback.Continue(yes, "")));
				return true;
			}

			@Override
			public boolean onBeforeUnloadDialog(CefBrowser browser, String message, boolean reload, CefJSDialogCallback callback) {
				callback.Continue(true, ""); // The pages save everything right away.
				return true;
			}
		});
		client.addDialogHandler((browser, mode, title, path, filters, extensions, descriptions, callback) -> {
			chooseFile(mode, path, file -> answer(callback, file));
			return true;
		});
		client.addDownloadHandler(new CefDownloadHandlerAdapter() {
			@Override
			public boolean onBeforeDownload(CefBrowser browser, CefDownloadItem item, String name, CefBeforeDownloadCallback callback) {
				// Without an answer, nothing is saved.
				chooseFile(CefDialogHandler.FileDialogMode.FILE_DIALOG_SAVE, name, file -> {
					if (file != null) callback.Continue(file, false);
				});
				return true;
			}
		});
	}

	private static void openLink(String url) {
		if (!url.startsWith("https://") && !url.startsWith("http://")) return;
		try {
			URI link = new URI(url);
			Minecraft.getInstance().execute(() -> opener.accept(link));
		} catch (URISyntaxException e) {
			PlannerApp.LOGGER.warn("Not a link: {}", url);
		}
	}

	private static void ask(String message, boolean onlyOk, Consumer<Boolean> answer) {
		Minecraft client = Minecraft.getInstance();
		Screen before = client.gui.screen();
		boolean[] yes = new boolean[1];
		client.gui.setScreen(new ConfirmScreen(answered -> {
			yes[0] = answered;
			client.gui.setScreen(before);
		}, Component.literal("SkyBlock Planner"), Component.literal(message),
				onlyOk ? CommonComponents.GUI_OK : CommonComponents.GUI_YES, onlyOk ? CommonComponents.GUI_BACK : CommonComponents.GUI_NO) {
			// The page waits for the answer, so it also needs one when something else closes this screen.
			@Override
			public void removed() {
				answer.accept(yes[0]);
			}
		});
	}

	private static void answer(CefFileDialogCallback callback, String file) {
		if (file == null) callback.Cancel();
		else callback.Continue(new Vector<>(List.of(file)));
	}

	/** Shows the system's own window for files. The answer is null if the user cancels it. */
	//? if >=26.3 {
	private static void chooseFile(CefDialogHandler.FileDialogMode mode, String name, Consumer<String> answer) {
		Minecraft client = Minecraft.getInstance();
		client.execute(() -> {
			SDL_DialogFileCallback[] callback = new SDL_DialogFileCallback[1];
			callback[0] = SDL_DialogFileCallback.create((data, files, filter) -> {
				// A list of texts that ends with 0. No list means that there is no such window on this system.
				long first = files == MemoryUtil.NULL ? MemoryUtil.NULL : MemoryUtil.memGetAddress(files);
				if (files == MemoryUtil.NULL) PlannerApp.LOGGER.error("The system can't show a window to choose a file");
				String file = first == MemoryUtil.NULL ? null : MemoryUtil.memUTF8(first);
				client.execute(() -> {
					callback[0].free();
					answer.accept(file);
				});
			});
			long window = client.getWindow().handle();
			if (mode == CefDialogHandler.FileDialogMode.FILE_DIALOG_SAVE) {
				SDLDialog.SDL_ShowSaveFileDialog(callback[0], 0, window, null, Path.of(System.getProperty("user.home"), name).toString());
			} else {
				SDLDialog.SDL_ShowOpenFileDialog(callback[0], 0, window, null, (CharSequence) null, false);
			}
		});
	}
	//?} else {
	/*private static void chooseFile(CefDialogHandler.FileDialogMode mode, String name, Consumer<String> answer) {
		Minecraft client = Minecraft.getInstance();
		// The window keeps its thread until it is closed, and the game has to go on drawing meanwhile.
		Thread.ofPlatform().daemon().name("SkyBlock Planner file window").start(() -> {
			String file = mode == CefDialogHandler.FileDialogMode.FILE_DIALOG_SAVE
					? TinyFileDialogs.tinyfd_saveFileDialog("SkyBlock Planner", Path.of(System.getProperty("user.home"), name).toString(),
							(PointerBuffer) null, (CharSequence) null)
					: TinyFileDialogs.tinyfd_openFileDialog("SkyBlock Planner", (CharSequence) null, (PointerBuffer) null, (CharSequence) null, false);
			client.execute(() -> answer.accept(file));
		});
	}
	*///?}
}
