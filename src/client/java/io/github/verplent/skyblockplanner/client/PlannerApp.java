package io.github.verplent.skyblockplanner.client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.Blaze3D;
import io.github.verplent.skyblockplanner.HypixelKey;
import io.github.verplent.skyblockplanner.PlayerRequests;
import io.github.verplent.skyblockplanner.Settings;
import io.github.verplent.skyblockplanner.SharedProgress;
import io.github.verplent.skyblockplanner.Updates;
import java.awt.Rectangle;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.dimaskama.mcef.api.MCEFApi;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.handler.CefLoadHandlerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Does for the planner's pages in the game what the desktop app does for them on the desktop (src-tauri of the desktop
 * planner). The planner, its timer and its pop-ups are pages of their own. Except for {@link #run}, everything happens
 * on the game's main thread.
 */
public final class PlannerApp {
	static final Logger LOGGER = LoggerFactory.getLogger("SkyBlock Planner");
	private static final URI PLANNER_RELEASES = URI.create("https://github.com/verplent/skyblock-planner/releases/");
	private static final String MOD_RELEASES = "https://github.com/verplent/skyplanermod/releases/latest";
	private static final Gson GSON = new Gson();

	// The sizes of the timer and of one pop-up, from src-tauri/src/timer.rs and notifications.rs of the desktop planner.
	private static final int TIMER_WIDTH = 268;
	private static final int TIMER_HEIGHT = 116;
	private static final int NOTE_WIDTH = 340;
	private static final int NOTE_HEIGHT = 76;
	private static final int MAX_NOTES = 5;
	private static final int NOTE_SECONDS = 5;

	private record Note(long id, String title, String text, boolean sound) {
	}

	private final Path folder;
	private final Settings settings;
	private final Overlays overlays;
	private final HypixelKey key;
	private volatile Updates updates;
	private CefClient browsers;
	private PageView planner;
	private PageView timer;
	private PageView popups;
	private final Set<PageView> loaded = new HashSet<>();
	private final List<Note> notes = new ArrayList<>();
	private long lastNote;
	private String search = "";
	/** Why the planner does not start, or null. */
	private String problem;
	private boolean offline;
	/** When the file shared with the desktop planner was last seen to change. */
	private volatile long sharedModified;
	private boolean maximized;
	/** How far the user has moved the planner away from the middle. */
	private int movedX;
	private int movedY;
	/** The page that asked to be moved with the mouse, or null. */
	private PageView dragged;

	PlannerApp(Path folder) throws IOException {
		this.folder = folder;
		settings = new Settings(folder.resolve("settings.json"));
		overlays = new Overlays(settings);
		key = new HypixelKey(folder.resolve("hypixel-key"));
	}

	/** Starts the browser in the background, so that the planner is there when it is opened and can show its pop-ups. */
	void start() {
		try {
			// Tells the loader that this version works, see its Builds.
			Files.deleteIfExists(folder.resolve("builds").resolve("starting"));
		} catch (IOException e) {
			LOGGER.warn("The loader will think that this version did not start", e);
		}
		CompletableFuture.runAsync(this::loadPages, Thread::startVirtualThread)
				.thenCombine(MCEFApi.getInstanceFuture(), (nothing, api) -> api)
				.thenAcceptAsync(api -> open(), Minecraft.getInstance())
				.whenComplete((nothing, error) -> {
					if (error == null) return;
					LOGGER.error("The planner could not be started", error);
					Throwable cause = error;
					while (cause.getCause() != null) cause = cause.getCause();
					problem = cause.getMessage() == null ? cause.toString() : cause.getMessage();
					offline = cause instanceof IOException;
				});
	}

	private void loadPages() {
		try (InputStream info = resource("/planner.json"); InputStream pages = resource("/planner.pages")) {
			var builtIn = GSON.fromJson(new InputStreamReader(info, StandardCharsets.UTF_8), Updates.BuiltIn.class);
			URI releases = FabricLoader.getInstance().isDevelopmentEnvironment() ? null : PLANNER_RELEASES;
			updates = new Updates(folder.resolve("pages"), settings, builtIn, pages, releases,
					state -> Minecraft.getInstance().execute(() -> emit(planner, "update-state", state)));
		} catch (IOException e) {
			throw new IllegalStateException("The planner's pages could not be read", e);
		}
	}

	void stop() {
		try {
			if (updates != null) updates.close();
		} catch (IOException e) {
			LOGGER.warn("The planner's pages could not be closed", e);
		}
	}

	private static InputStream resource(String name) throws IOException {
		InputStream in = PlannerApp.class.getResourceAsStream(name);
		if (in == null) throw new IOException("Missing " + name);
		return in;
	}

	private void open() {
		try {
			var server = new PageServer(() -> updates.pages(), new PlayerRequests(key), this::run);
			CefApp.getInstance().registerSchemeHandlerFactory("https", PageServer.HOST, server);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
		browsers = CefApp.getInstance().createClient();
		PageEvents.addTo(browsers);
		browsers.addLoadHandler(new CefLoadHandlerAdapter() {
			@Override
			public void onLoadEnd(CefBrowser browser, CefFrame frame, int status) {
				if (frame.isMain()) Minecraft.getInstance().execute(() -> loaded((PageView) browser));
			}
		});
		planner = page("index.html", 1280, 800);
		planner.visible(false);
		Thread.startVirtualThread(() -> updates.check());
		Thread.startVirtualThread(this::watchShared);
	}

	private PageView page(String name, int width, int height) {
		return new PageView(browsers, PageServer.ORIGIN + "/" + name, width, height, scale());
	}

	private void loaded(PageView page) {
		loaded.add(page);
		page.applyScale();
		if (page == planner) sendSearch();
		else showBackgrounds();
	}

	/** Has the page ready to be drawn, or null while the planner still starts. */
	PageView planner() {
		return planner != null && loaded.contains(planner) ? planner : null;
	}

	/** What the planner is doing while {@link #planner} is null. */
	String status() {
		if (problem != null) return problem;
		return switch (MCEFApi.initialize().getStage()) {
			case DOWNLOADING -> "Downloading the browser that shows it. This only happens once.";
			case EXTRACTING, INSTALL -> "Installing the browser that shows it. This only happens once.";
			default -> "Starting";
		};
	}

	String advice() {
		return offline ? "Check your internet connection and start the game again." : "Start the game again. Its log has the details.";
	}

	boolean failed() {
		return problem != null;
	}

	/** From 0 to 1, or -1 if that is not known. */
	double progress() {
		var start = MCEFApi.initialize();
		return start.getStage() == MCEFApi.Initialization.Stage.DOWNLOADING ? start.getPercentage() / 100 : -1;
	}

	void search(String text) {
		search = text;
		sendSearch();
	}

	private void sendSearch() {
		if (search.isEmpty() || planner() == null) return;
		planner.executeJavaScript("plannerGame.search(" + GSON.toJson(search) + ")", PageServer.ORIGIN, 0);
		search = "";
	}

	private void emit(PageView page, String event, Object payload) {
		if (page == null || !loaded.contains(page)) return;
		page.executeJavaScript("plannerGame.emit(" + GSON.toJson(event) + "," + GSON.toJson(payload) + ")", PageServer.ORIGIN, 0);
	}

	// ---- Sizes and places, in pixels of the window ----

	/** The planner looks the same on every screen: it takes less of a small window and more of a large one. */
	private float scale() {
		Float zoom = settings.get("size", Float.class);
		float fit = Math.max(0.75f, Minecraft.getInstance().getWindow().getHeight() / 1440f);
		return fit * (zoom == null ? 1 : Math.clamp(zoom, 0.5f, 2));
	}

	/** @param step 1 for larger, -1 for smaller, 0 for the normal size */
	void zoom(int step) {
		Float zoom = settings.get("size", Float.class);
		int percent = Math.round((zoom == null ? 1 : zoom) * 100);
		save("size", step == 0 ? 1f : Math.clamp(percent + step * 10, 50, 200) / 100f);
	}

	void placePlanner() {
		var window = Minecraft.getInstance().getWindow();
		int width = window.getWidth();
		int height = window.getHeight();
		float scale = scale();
		if (maximized) {
			planner.x = planner.y = 0;
			planner.size(width, height, scale);
			return;
		}
		int w = Math.min(width - 16, Math.max(Math.round(width * 0.68f), Math.round(1000 * scale)));
		int h = Math.min(height - 16, Math.max(Math.round(height * 0.76f), Math.round(640 * scale)));
		planner.size(w, h, scale);
		planner.x = Math.clamp((width - w) / 2 + movedX, 0, width - w);
		planner.y = Math.clamp((height - h) / 2 + movedY, 0, height - h);
	}

	/** The size of the timer, or of the pop-ups. While there are none, of an example. */
	private Rectangle place(Overlays.Kind kind) {
		var window = Minecraft.getInstance().getWindow();
		float scale = scale();
		boolean isTimer = kind == Overlays.Kind.TIMER;
		int w = Math.round((isTimer ? TIMER_WIDTH : NOTE_WIDTH) * scale);
		int h = Math.round((isTimer ? TIMER_HEIGHT : Math.max(1, notes.size()) * NOTE_HEIGHT) * scale);
		int freeX = window.getWidth() - w;
		int freeY = window.getHeight() - h;
		int x = overlays.x(kind, w, window.getWidth(), isTimer ? Math.round(freeX * 0.98f) : freeX - Math.round(16 * scale));
		int y = overlays.y(kind, h, window.getHeight(), isTimer ? Math.round(freeY * 0.03f) : freeY - Math.round(8 * scale));
		return new Rectangle(x, y, w, h);
	}

	private void placeOverlays() {
		if (timer != null) timer.place(place(Overlays.Kind.TIMER), scale());
		if (popups != null && !notes.isEmpty()) popups.place(place(Overlays.Kind.NOTES), scale());
	}

	/**
	 * Draws the timer and the pop-ups. The planner shows them even if they are turned off for the time while playing.
	 * The graphics have to be in pixels of the window.
	 */
	void drawOverlays(Ui ui, GuiGraphicsExtractor graphics, boolean inPlanner) {
		if (inPlanner || overlays.shown(Overlays.Kind.TIMER)) drawTimer(ui, graphics, false);
		if (inPlanner || overlays.shown(Overlays.Kind.NOTES)) drawNotes(ui, graphics, false);
	}

	/** @param example whether to show an example while the timer is closed */
	Rectangle drawTimer(Ui ui, GuiGraphicsExtractor graphics, boolean example) {
		placeOverlays();
		Rectangle place = place(Overlays.Kind.TIMER);
		if (timer != null && timer.painted()) timer.draw(graphics);
		else if (example) drawExample(ui, Overlays.Kind.TIMER, place, "0:05:00", "The timer shows up here");
		return place;
	}

	/** @param example whether to show an example while there are no pop-ups */
	Rectangle drawNotes(Ui ui, GuiGraphicsExtractor graphics, boolean example) {
		placeOverlays();
		Rectangle place = place(Overlays.Kind.NOTES);
		if (popups != null && !notes.isEmpty()) popups.draw(graphics);
		else if (example) drawExample(ui, Overlays.Kind.NOTES, place, "Dark Auction", "Pop-ups show up here");
		return place;
	}

	private void drawExample(Ui ui, Overlays.Kind kind, Rectangle place, String title, String text) {
		boolean shadow = overlays.opacity(kind) < 50;
		int middle = (int) place.getCenterY();
		int x = place.x + ui.px(18);
		ui.round(place.x, place.y, place.width, place.height, ui.px(12), overlays.background(kind));
		ui.text(title, x, middle - ui.px(10), 14, true, Ui.TEXT, shadow);
		ui.text(ui.cut(text, place.width - ui.px(28), 12, false), x, middle + ui.px(11), 12, false, Ui.MUTED, shadow);
	}

	/** Gives the timer and the pop-ups the background from the settings, or that of the planner's theme. */
	void showBackgrounds() {
		showBackground(timer, Overlays.Kind.TIMER, "#timer:not(.done)");
		showBackground(popups, Overlays.Kind.NOTES, ".note");
	}

	private void showBackground(PageView page, Overlays.Kind kind, String box) {
		if (page == null || !loaded.contains(page)) return;
		String style = "";
		if (overlays.ownBackground(kind)) {
			int color = overlays.color(kind);
			int opacity = overlays.opacity(kind);
			style = String.format(Locale.ROOT, "%s{background:rgb(%d %d %d/%d%%)!important;box-shadow:none!important%s}", box,
					color >> 16, color >> 8 & 0xFF, color & 0xFF, opacity,
					opacity < 50 ? ";text-shadow:0 1px 2px #000,0 0 3px #000" : "")
					+ (opacity == 0 ? box + "{border-color:transparent!important}" : "");
		}
		page.executeJavaScript("""
				(() => {
					let style = document.getElementById('overlayBackground');
					if (!style) document.head.append(style = Object.assign(document.createElement('style'), { id: 'overlayBackground' }));
					style.textContent = %s;
				})()""".formatted(GSON.toJson(style)), PageServer.ORIGIN, 0);
	}

	Overlays overlays() {
		return overlays;
	}

	/** The page at this place, or null. */
	PageView at(double x, double y) {
		if (popups != null && !notes.isEmpty() && popups.has(x, y)) return popups;
		if (timer != null && timer.has(x, y)) return timer;
		return planner() != null && planner.has(x, y) ? planner : null;
	}

	/** Moves the page that asked for it. */
	void drag(double x, double y) {
		if (dragged == planner) {
			movedX += (int) x;
			movedY += (int) y;
		} else if (dragged != null && dragged == timer) {
			var window = Minecraft.getInstance().getWindow();
			overlays.move(Overlays.Kind.TIMER, timer.x + (int) x, timer.y + (int) y, timer.width, timer.height, window.getWidth(), window.getHeight());
			placeOverlays();
		}
	}

	boolean dragging() {
		return dragged != null;
	}

	void stopDragging() {
		dragged = null;
	}

	Settings settings() {
		return settings;
	}

	void showOpenKey() {
		emit(planner, "open-key", OpenKey.state());
	}

	/** The browser slows a page down while it is hidden, so the planner is told when the desktop app has saved. */
	private void watchShared() {
		Path desktop = SharedProgress.desktopFolder();
		long modified = desktop == null ? 0 : new SharedProgress(desktop).modified();
		if (modified != sharedModified) game(() -> emit(planner, "shared-changed", null));
		sharedModified = modified;
		CompletableFuture.delayedExecutor(2, TimeUnit.SECONDS, Thread::startVirtualThread).execute(this::watchShared);
	}

	void save(String name, Object value) {
		try {
			settings.set(name, value);
		} catch (IOException e) {
			LOGGER.error("The settings could not be saved", e);
		}
	}

	// ---- What the pages ask for ----

	/** Src-tauri of the desktop planner has a command with each of these names. Runs on a thread of its own. */
	private Object run(String command, String page, JsonObject args) throws Exception {
		switch (command) {
			case "update_state" -> {
				return updates.state();
			}
			case "update_install" -> {
				if (updates.install()) game(this::reload);
				else if (updates.state().status().equals("installer")) game(() -> Blaze3D.openUri(URI.create(MOD_RELEASES)));
			}
			case "update_channel" -> updates.channel(args.get("channel").getAsString());
			case "window_minimize", "window_close" -> game(() -> {
				if (Minecraft.getInstance().gui.screen() instanceof PlannerScreen screen) screen.onClose();
			});
			case "window_maximize" -> game(() -> {
				maximized = !maximized;
				emit(planner, "window-maximized", maximized);
			});
			case "window_drag" -> game(() -> dragged = page.equals("/timer.html") ? timer : maximized ? null : planner);
			case "window_glass", "import_done" -> {
				// The planner's window can always be seen through, and there is nothing to import.
			}
			case "timer_open" -> {
				return ask(() -> timer != null);
			}
			case "timer_toggle" -> game(this::toggleTimer);
			case "notifications_show" -> {
				Note[] added = GSON.fromJson(args.get("notes"), Note[].class);
				boolean sound = args.get("sound").getAsBoolean();
				game(() -> showNotes(added, sound));
			}
			case "notifications_current" -> {
				return ask(() -> List.copyOf(notes));
			}
			case "notifications_dismiss" -> {
				long id = args.get("id").getAsLong();
				game(() -> removeNotes(Set.of(id)));
			}
			case "player_has_key" -> {
				return Map.of("saved", key.get() != null, "needed", false);
			}
			case "player_save_key" -> {
				String wrong = new PlayerRequests(key).saveKey(args.get("key").getAsString());
				if (wrong != null) throw new PageServer.Refused(wrong);
			}
			case "player_remove_key" -> key.remove();
			case "pins" -> save("pins", args.get("names"));
			case "pins_overlay" -> {
				return overlays.on(Overlays.Kind.PINS);
			}
			case "pins_overlay_set" -> overlays.on(Overlays.Kind.PINS, args.get("on").getAsBoolean());
			case "overlays_edit" -> game(() -> Minecraft.getInstance().gui.setScreen(new OverlayScreen(this, PlannerClient.hud(), true)));
			case "shared_changed" -> {
				return shared().changed();
			}
			case "shared_read" -> {
				return shared().read();
			}
			case "shared_write" -> {
				JsonObject data = args.getAsJsonObject("data");
				// Pages from before the merging do not say which save they know.
				long changed = args.has("after") ? shared().writeAfter(args.get("after").getAsLong(), data) : shared().write(data);
				if (changed < 0) throw new PageServer.Refused("newer");
				return changed;
			}
			case "open_key" -> {
				return ask(OpenKey::state);
			}
			case "open_key_choose" -> game(OpenKey::choose);
			case "open_key_reset" -> game(OpenKey::reset);
			default -> throw new IllegalArgumentException("There is no command " + command);
		}
		return null;
	}

	/** The progress shared with the desktop planner, see {@link SharedProgress}. */
	private static SharedProgress shared() throws PageServer.Refused {
		Path folder = SharedProgress.desktopFolder();
		if (folder == null) throw new PageServer.Refused("no-desktop-app");
		return new SharedProgress(folder);
	}

	private static void game(Runnable action) {
		Minecraft.getInstance().execute(action);
	}

	private static <T> T ask(Supplier<T> question) {
		return Minecraft.getInstance().submit(question).join();
	}

	private void reload() {
		for (PageView page : loaded) page.reloadIgnoreCache();
		loaded.clear();
		Thread.startVirtualThread(() -> updates.check());
	}

	private void toggleTimer() {
		if (timer == null) {
			timer = page("timer.html", Math.round(TIMER_WIDTH * scale()), Math.round(TIMER_HEIGHT * scale()));
		} else {
			if (dragged == timer) dragged = null;
			loaded.remove(timer);
			timer.close();
			timer = null;
		}
		emit(planner, "timer-open", timer != null);
	}

	private void showNotes(Note[] added, boolean sound) {
		// Turned off, they must not make a sound either.
		if (!overlays.shown(Overlays.Kind.NOTES) && !(Minecraft.getInstance().gui.screen() instanceof PlannerScreen)) return;
		Set<Long> ids = new HashSet<>();
		for (Note note : added) {
			notes.add(new Note(++lastNote, note.title, note.text, sound && ids.isEmpty())); // One sound for all that arrive together.
			ids.add(lastNote);
		}
		while (notes.size() > MAX_NOTES) notes.removeFirst();
		if (popups == null) popups = page("notification.html", NOTE_WIDTH, NOTE_HEIGHT);
		placeOverlays();
		emit(popups, "notifications-current", notes);
		CompletableFuture.delayedExecutor(NOTE_SECONDS, TimeUnit.SECONDS, Minecraft.getInstance()).execute(() -> removeNotes(ids));
	}

	private void removeNotes(Set<Long> ids) {
		if (notes.removeIf(note -> ids.contains(note.id))) emit(popups, "notifications-current", notes);
	}

	/** The pinned recipes, in the order of the planner. */
	public List<String> pins() {
		String[] names = settings.get("pins", String[].class);
		return names == null ? List.of() : List.of(names);
	}
}
