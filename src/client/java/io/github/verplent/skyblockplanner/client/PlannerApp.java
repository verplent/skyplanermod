package io.github.verplent.skyblockplanner.client;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import io.github.verplent.skyblockplanner.Settings;
import io.github.verplent.skyblockplanner.SharedProgress;
import java.awt.Rectangle;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What the planner keeps while the game runs: its settings, the pinned items, the timer and the pop-ups. The pins are
 * shared with the desktop planner, if it is installed. Everything happens on the game's main thread, except for
 * reading and writing the file shared with the desktop planner.
 */
public final class PlannerApp {
	static final Logger LOGGER = LoggerFactory.getLogger("SkyBlock Planner");
	private static final Gson GSON = new Gson();
	/** What the desktop planner saves its progress as, also in the shared file. */
	static final String PROGRESS = "verplent-mining-planner-v2";

	// The size of one pop-up, from src-tauri/src/notifications.rs of the desktop planner.
	static final int NOTE_WIDTH = 340;
	static final int NOTE_HEIGHT = 76;
	private static final int MAX_NOTES = 5;
	private static final long NOTE_MILLIS = 5000;

	record Note(String title, String text, long until) {
	}

	private final Path folder;
	private final Settings settings;
	private final Overlays overlays;
	private final Timer timer;
	private Values values;
	private MyPlayer me;
	private Notifications notifications;
	private final List<Note> notes = new ArrayList<>();
	private String search = "";
	/** When the file shared with the desktop planner was last seen to change. */
	private volatile long sharedModified = Long.MIN_VALUE;

	PlannerApp(Path folder) throws IOException {
		this.folder = folder;
		settings = new Settings(folder.resolve("settings.json"));
		overlays = new Overlays(settings);
		timer = new Timer(this);
		Theme.load(this);
	}

	void start() {
		try {
			// Tells the loader that this version works, see its Builds.
			Files.deleteIfExists(folder.resolve("builds").resolve("starting"));
		} catch (IOException e) {
			LOGGER.warn("The loader will think that this version did not start", e);
		}
		Thread.startVirtualThread(this::watchShared);
	}

	void stop() {
		try {
			settings.flush();
		} catch (IOException e) {
			LOGGER.error("The settings could not be saved", e);
		}
	}

	/** Called every tick. */
	void tick() {
		timer.tick();
		values().tick();
		me().tick();
		notifications().tick();
		long now = System.currentTimeMillis();
		notes.removeIf(note -> note.until <= now);
	}

	// ---- Settings ----

	Settings settings() {
		return settings;
	}

	Overlays overlays() {
		return overlays;
	}

	Timer timer() {
		return timer;
	}

	/** The item value tracker. Made when first needed, because it needs the library. */
	MyPlayer me() {
		if (me == null) me = new MyPlayer(this);
		return me;
	}

	Notifications notifications() {
		if (notifications == null) notifications = new Notifications(this);
		return notifications;
	}

	Values values() {
		if (values == null) values = new Values(this, PlannerClient.library());
		return values;
	}

	void save(String name, Object value) {
		settings.set(name, value);
	}

	/** The size of the planner, as a share of the normal one. */
	float size() {
		Float zoom = settings.get("size", Float.class);
		return zoom == null ? 1 : Math.clamp(zoom, 0.5f, 2);
	}

	/** @param step 1 for larger, -1 for smaller, 0 for the normal size */
	void zoom(int step) {
		int percent = Math.round(size() * 100);
		save("size", step == 0 ? 1f : Math.clamp(percent + step * 10, 50, 200) / 100f);
	}

	/** The text that the planner opens with, once. */
	/** Read by the loader when the game starts. */
	boolean actionsBuilds() {
		return "actions".equals(settings.get("channel", String.class));
	}

	void actionsBuilds(boolean on) {
		save("channel", on ? "actions" : "releases");
	}

	void search(String text) {
		search = text;
	}

	String takeSearch() {
		String text = search;
		search = "";
		return text;
	}

	// ---- Pins ----

	/** The pinned items, in the order of the planner. */
	public List<String> pins() {
		String[] names = settings.get("pins", String[].class);
		return names == null ? List.of() : List.of(names);
	}

	boolean pinned(String name) {
		return pins().contains(name);
	}

	void pin(String name, boolean on) {
		Set<String> names = new LinkedHashSet<>(pins());
		if (on ? !names.add(name) : !names.remove(name)) return;
		List<String> list = List.copyOf(names);
		save("pins", list);
		Thread.startVirtualThread(() -> sharePins(list));
	}

	/** The ids that were saved from the library, like ◇ Save item of the desktop planner. */
	List<String> saved() {
		String[] ids = settings.get("saved", String[].class);
		return ids == null ? List.of() : List.of(ids);
	}

	boolean isSaved(String id) {
		return saved().contains(id);
	}

	void setSaved(String id, boolean on) {
		Set<String> ids = new LinkedHashSet<>(saved());
		if (on ? ids.add(id) : ids.remove(id)) save("saved", List.copyOf(ids));
	}

	/** The progress shared with the desktop planner, or null if it is not installed. */
	private static SharedProgress shared() {
		Path folder = SharedProgress.desktopFolder();
		return folder == null ? null : new SharedProgress(folder);
	}

	static boolean sharesWithDesktop() {
		return SharedProgress.desktopFolder() != null;
	}

	/** Saves the pins into the desktop planner's progress, and keeps everything else of it. */
	private synchronized void sharePins(List<String> pins) {
		SharedProgress shared = shared();
		if (shared == null) return;
		for (int attempt = 0; attempt < 3; attempt++) {
			JsonObject saved = shared.read();
			long changed = saved.get("changed").getAsLong();
			JsonObject data = saved.get("data") != null && saved.get("data").isJsonObject() ? saved.getAsJsonObject("data") : new JsonObject();
			JsonObject state = state(data);
			JsonArray list = new JsonArray();
			pins.forEach(list::add);
			state.add("pins", list);
			state.remove("bookmarks"); // An older name of the pins.
			data.addProperty(PROGRESS, state.toString());
			try {
				long written = shared.writeAfter(changed, data);
				if (written >= 0) {
					sharedModified = shared.modified();
					return;
				}
			} catch (IOException e) {
				LOGGER.warn("The pins could not be shared with the desktop planner", e);
				return;
			}
		}
	}

	private static JsonObject state(JsonObject data) {
		JsonElement saved = data.get(PROGRESS);
		if (saved != null && saved.isJsonPrimitive()) {
			try {
				JsonObject state = GSON.fromJson(saved.getAsString(), JsonObject.class);
				if (state != null) return state;
			} catch (JsonParseException e) {
				// Broken: the pins start a new one.
			}
		}
		return new JsonObject();
	}

	/** Takes the pins that the desktop planner has saved. Checks the shared file every two seconds. */
	private void watchShared() {
		try {
			SharedProgress shared = shared();
			long modified = shared == null ? 0 : shared.modified();
			if (shared != null && modified != sharedModified) {
				sharedModified = modified;
				JsonObject saved = shared.read();
				if (saved.get("data") != null && saved.get("data").isJsonObject()) {
					JsonObject state = state(saved.getAsJsonObject("data"));
					Set<String> names = new LinkedHashSet<>();
					for (String field : new String[] {"pins", "bookmarks"}) {
						if (state.get(field) instanceof JsonArray array) array.forEach(name -> {
							if (name.isJsonPrimitive()) names.add(name.getAsString());
						});
					}
					if (state.has("pins") || state.has("bookmarks")) {
						List<String> list = List.copyOf(names);
						Minecraft.getInstance().execute(() -> save("pins", list));
					}
				}
			}
		} catch (RuntimeException e) {
			LOGGER.warn("The desktop planner's progress could not be read", e);
		}
		CompletableFuture.delayedExecutor(2, TimeUnit.SECONDS, Thread::startVirtualThread).execute(this::watchShared);
	}

	// ---- Pop-ups ----

	void note(String title, String text) {
		if (!overlays.shown(Overlays.Kind.NOTES) && !(Minecraft.getInstance().gui.screen() instanceof PlannerScreen)) return;
		notes.add(new Note(title, text, System.currentTimeMillis() + NOTE_MILLIS));
		while (notes.size() > MAX_NOTES) notes.removeFirst();
	}

	List<Note> notes() {
		return notes;
	}

	void dismiss(Note note) {
		notes.remove(note);
	}

	// ---- The timer and the pop-ups over the game, in pixels of the window ----

	/** The place of the timer, or of the pop-ups. While there are none, of an example. */
	Rectangle place(Ui ui, Overlays.Kind kind) {
		boolean isTimer = kind == Overlays.Kind.TIMER;
		int w = ui.px(isTimer ? Timer.WIDTH : NOTE_WIDTH);
		int h = ui.px(isTimer ? Timer.HEIGHT : Math.max(1, notes.size()) * NOTE_HEIGHT);
		int freeX = ui.width - w;
		int freeY = ui.height - h;
		int x = overlays.x(kind, w, ui.width, isTimer ? Math.round(freeX * 0.98f) : freeX - ui.px(16));
		int y = overlays.y(kind, h, ui.height, isTimer ? Math.round(freeY * 0.03f) : freeY - ui.px(8));
		return new Rectangle(x, y, w, h);
	}

	/** The planner shows them even if they are turned off for the time while playing. */
	void drawOverlays(Ui ui, boolean inPlanner, double mouseX, double mouseY) {
		if (inPlanner || overlays.shown(Overlays.Kind.TIMER)) drawTimer(ui, false, mouseX, mouseY);
		if (inPlanner || overlays.shown(Overlays.Kind.NOTES)) drawNotes(ui, false, mouseX, mouseY);
	}

	/** @param example whether to show an example while the timer is closed */
	Rectangle drawTimer(Ui ui, boolean example, double mouseX, double mouseY) {
		Rectangle place = place(ui, Overlays.Kind.TIMER);
		if (timer.open()) timer.draw(ui, place, background(Overlays.Kind.TIMER), shadow(Overlays.Kind.TIMER), mouseX, mouseY);
		else if (example) drawExample(ui, Overlays.Kind.TIMER, place, "0:05:00", "The timer shows up here");
		return place;
	}

	/** @param example whether to show an example while there are no pop-ups */
	Rectangle drawNotes(Ui ui, boolean example, double mouseX, double mouseY) {
		Rectangle place = place(ui, Overlays.Kind.NOTES);
		if (notes.isEmpty()) {
			if (example) drawExample(ui, Overlays.Kind.NOTES, place, "Dark Auction", "Pop-ups show up here");
			return place;
		}
		int h = ui.px(NOTE_HEIGHT);
		int y = place.y;
		for (Note note : notes) {
			Rectangle box = new Rectangle(place.x, y, place.width, h - ui.px(6));
			drawNote(ui, box, note.title, note.text, box.contains(mouseX, mouseY));
			y += h;
		}
		return place;
	}

	/** The pop-up under the mouse, or null. */
	Note noteAt(Ui ui, double mouseX, double mouseY) {
		Rectangle place = place(ui, Overlays.Kind.NOTES);
		if (notes.isEmpty() || !place.contains(mouseX, mouseY)) return null;
		int index = (int) ((mouseY - place.y) / ui.px(NOTE_HEIGHT));
		return index >= 0 && index < notes.size() ? notes.get(index) : null;
	}

	private int background(Overlays.Kind kind) {
		return overlays.ownBackground(kind) ? overlays.background(kind) : 0xF219191B;
	}

	private boolean shadow(Overlays.Kind kind) {
		return overlays.ownBackground(kind) && overlays.opacity(kind) < 50;
	}

	private void drawNote(Ui ui, Rectangle box, String title, String text, boolean over) {
		boolean shadow = shadow(Overlays.Kind.NOTES);
		ui.round(box.x, box.y, box.width, box.height, ui.px(12), background(Overlays.Kind.NOTES));
		ui.fill(box.x, box.y + ui.px(10), ui.px(3), box.height - ui.px(20), Ui.ACCENT);
		int middle = (int) box.getCenterY();
		int x = box.x + ui.px(18);
		ui.text(title, x, middle - ui.px(10), 14, true, Ui.TEXT, shadow);
		ui.text(ui.cut(text, box.width - ui.px(28), 12, false), x, middle + ui.px(11), 12, false, Ui.MUTED, shadow);
		if (over) ui.text("x", box.x + box.width - ui.px(22), box.y + ui.px(16), 12, true, Ui.MUTED, shadow);
	}

	private void drawExample(Ui ui, Overlays.Kind kind, Rectangle place, String title, String text) {
		drawNote(ui, place, title, text, false);
	}
}
