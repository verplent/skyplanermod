package io.github.verplent.skyblockplanner.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.verplent.skyblockplanner.Materials;
import io.github.verplent.skyblockplanner.PlannerData;
import java.awt.Rectangle;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * The planner, drawn by the game itself in the look of the desktop planner: the item library, the recipe and materials
 * of each item, the pinned items and the settings. Everything is in pixels of the window, see {@link Ui}.
 */
public final class PlannerScreen extends Screen {
	enum Page {
		LIBRARY("Item library"), ITEM("Item"), PINNED("Pinned"), SETTINGS("Settings");

		final String title;

		Page(String title) {
			this.title = title;
		}
	}

	/** Something to click on. */
	private record Control(String name, Rectangle place, Runnable action) {
	}

	/** A line of the materials of an item. */
	private record Row(Materials.Node node, int depth) {
	}

	private static final int MISSING_PER_PIN = 8;
	/** All items, with the names in small letters for the search. */
	private static List<String[]> catalog;

	private final PlannerApp app;
	private final PlannerData data;
	private Page page = Page.LIBRARY;
	private String item;
	private final Deque<String> history = new ArrayDeque<>();
	private int recipe;
	private String query = "";
	/** Ctrl and A: the next letters replace the search. */
	private boolean allSelected;
	private List<String> results = List.of();
	private double scroll;
	private int maxScroll;
	private double mouseX = -1;
	private double mouseY = -1;
	private List<Control> controls = new ArrayList<>();
	private Rectangle window = new Rectangle();
	private Rectangle titleBar = new Rectangle();
	/** How far the user has moved the planner away from the middle. */
	private int movedX;
	private int movedY;
	private boolean draggingWindow;
	private boolean draggingTimer;
	private int holdX;
	private int holdY;
	private String tooltip;
	private Map<String, Long> owned = Map.of();
	private long nextCount;
	/** The key that opened the planner, while it is still down from that. Its letter should not end up in the search. */
	private int opener = OpenKey.held();
	private boolean swallow = opener != OpenKey.NONE;

	PlannerScreen(PlannerApp app) {
		super(Component.literal("SkyBlock Planner"));
		this.app = app;
		this.data = PlannerClient.data();
		String search = app.takeSearch();
		if (!search.isEmpty()) setQuery(search);
		else updateResults();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	/** The game only hears about letters while something wants text, and turns that off whenever the screen changes. */
	@Override
	protected void init() {
		minecraft.textInputManager().startTextInput(this);
	}

	@Override
	public void removed() {
		minecraft.textInputManager().stopTextInput(this);
		OpenKey.chosen(null);
	}

	// ---- For the game test ----

	Page page() {
		return page;
	}

	String query() {
		return query;
	}

	String item() {
		return item;
	}

	List<String> results() {
		return results;
	}

	/** The middle of a control, in pixels of the window, or null if it is not on the screen. */
	int[] middle(String name) {
		for (Control control : controls) {
			if (control.name.equals(name) || control.name.equals("~" + name)) return new int[] {(int) control.place.getCenterX(), (int) control.place.getCenterY()};
		}
		return null;
	}

	double scrolled() {
		return scroll;
	}

	List<String> controlNames() {
		return controls.stream().map(Control::name).toList();
	}

	// ---- What is shown ----

	void show(Page next) {
		page = next;
		scroll = 0;
		if (next != Page.ITEM) history.clear();
	}

	void openItem(String name) {
		if (!data.items().containsKey(name)) return;
		if (page == Page.ITEM && item != null && !item.equals(name)) history.push(item);
		item = name;
		recipe = 0;
		page = Page.ITEM;
		scroll = 0;
	}

	private void back() {
		if (page == Page.ITEM && !history.isEmpty()) {
			item = history.pop();
			recipe = 0;
			scroll = 0;
		} else if (page != Page.LIBRARY) {
			show(Page.LIBRARY);
		}
	}

	void setQuery(String text) {
		query = text;
		allSelected = false;
		page = Page.LIBRARY;
		scroll = 0;
		updateResults();
	}

	private void updateResults() {
		if (catalog == null) {
			catalog = data.items().keySet().stream().sorted(String.CASE_INSENSITIVE_ORDER)
					.map(name -> new String[] {name, name.toLowerCase(Locale.ROOT)}).toList();
		}
		String wanted = query.strip().toLowerCase(Locale.ROOT);
		if (wanted.isEmpty()) {
			results = catalog.stream().map(entry -> entry[0]).toList();
			return;
		}
		// The best matches first: the same name, then names that start with it, then the rest.
		results = catalog.stream().filter(entry -> entry[1].contains(wanted))
				.sorted(Comparator.comparingInt(entry -> entry[1].equals(wanted) ? 0 : entry[1].startsWith(wanted) ? 1 : 2))
				.map(entry -> entry[0]).toList();
	}

	private Map<String, Long> owned() {
		long now = System.currentTimeMillis();
		if (now >= nextCount) {
			nextCount = now + 500;
			owned = Inventory.count(data);
		}
		return owned;
	}

	// ---- Drawing ----

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int x, int y, float delta) {
		graphics.fill(0, 0, width, height, 0x60000000);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float delta) {
		super.extractRenderState(graphics, x, y, delta);
		Ui ui = new Ui(graphics);
		List<Control> next = new ArrayList<>();
		tooltip = null;
		place(ui);
		ui.box(window.x, window.y, window.width, window.height, ui.px(14), 0xF7141416, Ui.EDGE);
		drawTitle(ui, next);
		int side = ui.px(190);
		drawSidebar(ui, next, side);

		int pad = ui.px(22);
		Rectangle content = new Rectangle(window.x + side + pad, titleBar.y + titleBar.height + ui.px(8),
				window.width - side - 2 * pad, window.y + window.height - titleBar.y - titleBar.height - ui.px(8) - pad);
		graphics.enableScissor(content.x, content.y, content.x + content.width, content.y + content.height);
		int top = content.y - (int) scroll;
		int bottom = switch (page) {
			case LIBRARY -> drawLibrary(ui, next, content, top);
			case ITEM -> drawItem(ui, next, content, top);
			case PINNED -> drawPinned(ui, next, content, top);
			case SETTINGS -> drawSettings(ui, next, content, top);
		};
		graphics.disableScissor();
		maxScroll = Math.max(0, bottom + (int) scroll - content.y - content.height);
		scroll = Math.clamp(scroll, 0, maxScroll);
		if (maxScroll > 0) {
			int track = content.height;
			int thumb = Math.max(ui.px(30), track * content.height / (content.height + maxScroll));
			int at = (int) ((track - thumb) * scroll / maxScroll);
			ui.round(window.x + window.width - ui.px(10), content.y + at, ui.px(4), thumb, ui.px(2), 0x60FFFFFF);
		}
		// Only what can be seen can be clicked.
		next.removeIf(control -> control.name.startsWith("~") && !content.intersects(control.place));
		controls = next;

		app.drawOverlays(ui, true, mouseX, mouseY);
		lastTimer = app.place(ui, Overlays.Kind.TIMER);
		if (tooltip != null) drawTooltip(ui, tooltip);
		ui.end();
	}

	private void place(Ui ui) {
		float size = app.size();
		int w = Math.round(Math.max(ui.width * 0.68f, ui.px(1000)) * size);
		int h = Math.round(Math.max(ui.height * 0.76f, ui.px(640)) * size);
		w = Math.clamp(w, Math.min(ui.px(620), ui.width - 16), ui.width - 16);
		h = Math.clamp(h, Math.min(ui.px(420), ui.height - 16), ui.height - 16);
		movedX = Math.clamp(movedX, -(ui.width - w) / 2, (ui.width - w) / 2);
		movedY = Math.clamp(movedY, -(ui.height - h) / 2, (ui.height - h) / 2);
		window = new Rectangle((ui.width - w) / 2 + movedX, (ui.height - h) / 2 + movedY, w, h);
		titleBar = new Rectangle(window.x, window.y, window.width, ui.px(52));
	}

	private boolean over(Rectangle place) {
		return place.contains(mouseX, mouseY);
	}

	private void drawTitle(Ui ui, List<Control> next) {
		int middle = titleBar.y + titleBar.height / 2;
		int x = ui.text("SkyBlock Planner", window.x + ui.px(22), middle, 14, true, Ui.TEXT);
		ui.text("in the game", x + ui.px(10), middle, 12, false, Ui.MUTED);
		int size = ui.px(30);
		Rectangle close = new Rectangle(window.x + window.width - ui.px(14) - size, middle - size / 2, size, size);
		if (over(close)) ui.round(close.x, close.y, size, size, ui.px(8), 0xFF3A3A40);
		ui.text("x", close.x + size / 2 - ui.textWidth("x", 14, true) / 2, middle, 14, true, Ui.MUTED);
		next.add(new Control("close", close, this::onClose));
		ui.fill(window.x + ui.px(1), titleBar.y + titleBar.height, window.width - ui.px(2), Math.max(1, ui.px(1)), Ui.EDGE);
	}

	private void drawSidebar(Ui ui, List<Control> next, int side) {
		int x = window.x + ui.px(12);
		int y = titleBar.y + titleBar.height + ui.px(14);
		int w = side - ui.px(20);
		int h = ui.px(34);
		String pins = app.pins().isEmpty() ? "" : " (" + app.pins().size() + ")";
		Object[][] entries = {
				{"library", "Item library", (Runnable) () -> show(Page.LIBRARY), page == Page.LIBRARY || page == Page.ITEM},
				{"pinned", "Pinned" + pins, (Runnable) () -> show(Page.PINNED), page == Page.PINNED},
				{"timer", "Timer: " + (app.timer().open() ? "on" : "off"), (Runnable) () -> app.timer().toggleOpen(), false},
				{"overlays", "Overlays", (Runnable) this::editOverlays, false},
				{"settings", "Settings", (Runnable) () -> show(Page.SETTINGS), page == Page.SETTINGS},
		};
		for (Object[] entry : entries) {
			Rectangle place = new Rectangle(x, y, w, h);
			boolean selected = (Boolean) entry[3];
			if (selected || over(place)) ui.round(x, y, w, h, ui.px(8), selected ? 0xFF2A2A2E : 0xFF202024);
			if (selected) ui.round(x, y + ui.px(8), ui.px(3), h - ui.px(16), ui.px(1), Ui.ACCENT);
			ui.text((String) entry[1], x + ui.px(14), y + h / 2, 12, selected, selected ? Ui.TEXT : Ui.MUTED);
			next.add(new Control("nav:" + entry[0], place, (Runnable) entry[2]));
			y += h + ui.px(4);
		}
		ui.fill(window.x + side, titleBar.y + titleBar.height, Math.max(1, ui.px(1)), window.y + window.height - titleBar.y - titleBar.height, Ui.EDGE);
	}

	private void editOverlays() {
		minecraft.gui.setScreen(new OverlayScreen(app, PlannerClient.hud(), true));
	}

	/** A button with its right or left edge at x. Returns its place. */
	private Rectangle button(Ui ui, List<Control> next, String name, String text, int x, int middle, boolean main, boolean alignRight, Runnable action) {
		int w = ui.textWidth(text, 12, true) + ui.px(24);
		int h = ui.px(30);
		Rectangle place = new Rectangle(alignRight ? x - w : x, middle - h / 2, w, h);
		boolean hover = over(place);
		int color = main ? (hover ? 0xFFFF9D57 : Ui.ACCENT) : (hover ? 0xFF3A3A40 : 0xFF2A2A2E);
		ui.round(place.x, place.y, w, h, ui.px(8), color);
		ui.text(text, place.x + ui.px(12), middle, 12, true, main ? 0xFF1A1A1A : Ui.TEXT);
		next.add(new Control(name, place, action));
		return place;
	}

	private static String number(long value) {
		return String.format(Locale.ROOT, "%,d", value);
	}

	private int tierColor(String name) {
		PlannerData.Item found = data.items().get(name);
		return Ui.tier(found == null ? "COMMON" : found.tier());
	}

	private static String tierName(String tier) {
		String lower = tier.replace('_', ' ').toLowerCase(Locale.ROOT);
		return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
	}

	// ---- Item library ----

	private int drawLibrary(Ui ui, List<Control> next, Rectangle content, int y) {
		int h = ui.px(38);
		Rectangle box = new Rectangle(content.x, y, content.width, h);
		ui.box(box.x, box.y, box.width, box.height, ui.px(10), 0xFF1E1E21, Ui.ACCENT);
		int textX = box.x + ui.px(14);
		int middle = box.y + h / 2;
		if (query.isEmpty()) {
			ui.text("Search items, like Hyperion or Titanium", textX, middle, 12, false, Ui.MUTED);
			if (System.currentTimeMillis() / 530 % 2 == 0) ui.fill(textX, middle - ui.px(8), Math.max(1, ui.px(1)), ui.px(16), Ui.TEXT);
		} else {
			String shown = ui.cut(query, box.width - ui.px(28), 12, false);
			int end = textX + ui.textWidth(shown, 12, false);
			if (allSelected) ui.fill(textX - ui.px(2), middle - ui.px(10), end - textX + ui.px(4), ui.px(20), 0xFF6A4220);
			ui.text(shown, textX, middle, 12, false, Ui.TEXT);
			if (!allSelected && System.currentTimeMillis() / 530 % 2 == 0) ui.fill(end + ui.px(1), middle - ui.px(8), Math.max(1, ui.px(1)), ui.px(16), Ui.TEXT);
		}
		next.add(new Control("search", box, () -> allSelected = false));
		y += h + ui.px(14);
		String count = results.size() == 1 ? "1 item" : number(results.size()) + " items";
		ui.text(query.isEmpty() ? count : count + " for \"" + query.strip() + "\"", content.x, y + ui.px(6), 12, false, Ui.MUTED);
		y += ui.px(22);
		if (results.isEmpty()) {
			ui.text("Nothing has that name.", content.x, y + ui.px(16), 12, false, Ui.MUTED);
			return y + ui.px(32);
		}
		int row = ui.px(32);
		int first = Math.max(0, (content.y - y) / row);
		int last = Math.min(results.size(), first + content.height / row + 2);
		for (int i = first; i < last; i++) {
			String name = results.get(i);
			int at = y + i * row;
			Rectangle place = new Rectangle(content.x, at, content.width, row - ui.px(2));
			if (over(place) && content.contains(mouseX, mouseY)) ui.round(place.x, place.y, place.width, place.height, ui.px(7), 0xFF222226);
			ui.icon(data, name, place.x + ui.px(8), at + (row - ui.px(24)) / 2 - ui.px(1), ui.px(24));
			ui.text(ui.cut(name, place.width - ui.px(150), 12, true), place.x + ui.px(42), at + row / 2 - ui.px(1), 12, true, tierColor(name));
			PlannerData.Recipe made = data.recipe(name);
			String kind = made == null ? "" : made.forge() ? "Forge" : "Crafting";
			if (!kind.isEmpty()) ui.text(kind, place.x + place.width - ui.px(12) - ui.textWidth(kind, 12, false), at + row / 2 - ui.px(1), 12, false, Ui.MUTED);
			if (app.pinned(name)) ui.text("Pinned", place.x + place.width - ui.px(90) - ui.textWidth("Pinned", 12, false), at + row / 2 - ui.px(1), 12, false, Ui.ACCENT);
			next.add(new Control("~row:" + name, place, () -> openItem(name)));
		}
		return y + results.size() * row;
	}

	// ---- One item ----

	private int drawItem(Ui ui, List<Control> next, Rectangle content, int y) {
		PlannerData.Item found = data.items().get(item);
		button(ui, next, "~back", history.isEmpty() ? "< Library" : "< " + history.peek(), content.x, y + ui.px(15), false, false, this::back);
		y += ui.px(46);
		int icon = ui.px(48);
		ui.icon(data, item, content.x, y, icon);
		ui.text(ui.cut(item, content.width - icon - ui.px(140), 14, true), content.x + icon + ui.px(16), y + ui.px(14), 14, true, tierColor(item));
		List<PlannerData.Recipe> recipes = found.recipes();
		PlannerData.Recipe main = data.recipe(item);
		String kind = main == null ? "Not made from other items" : main.forge() ? "Made in the Forge" : "Crafted";
		ui.text(tierName(found.tier()) + "  ·  " + kind, content.x + icon + ui.px(16), y + ui.px(36), 12, false, Ui.MUTED);
		boolean pinned = app.pinned(item);
		String name = item;
		button(ui, next, "~pin", pinned ? "Unpin" : "Pin", content.x + content.width, y + ui.px(24), !pinned, true, () -> app.pin(name, !pinned));
		y += icon + ui.px(22);

		int gap = ui.px(18);
		int leftWidth = Math.min(ui.px(330), content.width / 2);
		int left = drawRecipe(ui, next, recipes, content.x, y, leftWidth);
		int right = drawMaterials(ui, next, main, content.x + leftWidth + gap, y, content.width - leftWidth - gap);
		return Math.max(left, right);
	}

	private int drawRecipe(Ui ui, List<Control> next, List<PlannerData.Recipe> recipes, int x, int y, int w) {
		int pad = ui.px(16);
		int top = y;
		y += pad;
		if (recipes.isEmpty()) {
			ui.text("Recipe", x + pad, y + ui.px(8), 14, true, Ui.TEXT);
			ui.text("There is no recipe for it.", x + pad, y + ui.px(36), 12, false, Ui.MUTED);
			int h = ui.px(76);
			drawCardBehind(ui, x, top, w, h);
			return top + h;
		}
		recipe = Math.floorMod(recipe, recipes.size());
		PlannerData.Recipe shown = recipes.get(recipe);
		int middle = y + ui.px(8);
		ui.text(shown.forge() ? "Forge recipe" : "Crafting recipe", x + pad, middle, 14, true, Ui.TEXT);
		if (recipes.size() > 1) {
			String of = (recipe + 1) + " of " + recipes.size();
			Rectangle nextButton = button(ui, next, "~recipe-next", ">", x + w - pad, middle, false, true, () -> recipe++);
			int textX = nextButton.x - ui.px(8) - ui.textWidth(of, 12, false);
			ui.text(of, textX, middle, 12, false, Ui.MUTED);
			button(ui, next, "~recipe-prev", "<", textX - ui.px(8), middle, false, true, () -> recipe--);
		}
		y += ui.px(30);
		int slot = ui.px(46);
		int slotGap = ui.px(4);
		if (shown.forge()) {
			int i = 0;
			for (var entry : shown.ingredients().entrySet()) {
				Rectangle place = new Rectangle(x + pad, y, w - 2 * pad, ui.px(34));
				slot(ui, next, "~slot:" + i++, entry.getKey(), entry.getValue(), place.x, place.y, ui.px(34));
				ui.text(ui.cut(entry.getKey(), place.width - ui.px(48), 12, true), place.x + ui.px(44), place.y + ui.px(17), 12, true, tierColor(entry.getKey()));
				y += ui.px(40);
			}
			ui.text("Takes " + duration(shown.seconds()), x + pad, y + ui.px(10), 12, false, Ui.MUTED);
			y += ui.px(26);
		} else {
			for (int i = 0; i < 9; i++) {
				int sx = x + pad + i % 3 * (slot + slotGap);
				int sy = y + i / 3 * (slot + slotGap);
				String ingredient = i < shown.slots().size() ? shown.slots().get(i) : null;
				int count = i < shown.counts().size() ? shown.counts().get(i) : 0;
				slot(ui, next, "~slot:" + i, ingredient, count, sx, sy, slot);
			}
			int arrowX = x + pad + 3 * (slot + slotGap) + ui.px(8);
			int arrowY = y + (3 * slot + 2 * slotGap) / 2;
			ui.text("->", arrowX, arrowY, 14, true, Ui.MUTED);
			slot(ui, next, "~slot:result", item, shown.count(), arrowX + ui.px(30), arrowY - slot / 2, slot);
			y += 3 * slot + 2 * slotGap + ui.px(10);
		}
		if (shown.requires() != null && !shown.requires().isEmpty()) {
			ui.text(ui.cut("Needs " + shown.requires(), w - 2 * pad, 12, false), x + pad, y + ui.px(10), 12, false, Ui.MUTED);
			y += ui.px(24);
		}
		y += pad - ui.px(6);
		drawCardBehind(ui, x, top, w, y - top);
		return y;
	}

	/** Cards are drawn after what is in them, so their height is known: the card goes behind as an outline. */
	private static void drawCardBehind(Ui ui, int x, int y, int w, int h) {
		ui.outline(new Rectangle(x, y, w, h), Ui.EDGE);
	}

	private void slot(Ui ui, List<Control> next, String name, String ingredient, long count, int x, int y, int size) {
		Rectangle place = new Rectangle(x, y, size, size);
		boolean hover = ingredient != null && over(place);
		ui.round(x, y, size, size, ui.px(7), hover ? 0xFF303036 : 0xFF222226);
		if (ingredient == null) return;
		int icon = size * 3 / 4;
		ui.icon(data, ingredient, x + (size - icon) / 2, y + (size - icon) / 2, icon);
		if (count > 1) {
			String text = count >= 10_000 ? count / 1000 + "k" : Long.toString(count);
			ui.text(text, x + size - ui.px(4) - ui.textWidth(text, 12, true), y + size - ui.px(9), 12, true, Ui.TEXT, true);
		}
		if (hover) tooltip = ingredient + (count > 1 ? " × " + number(count) : "");
		next.add(new Control(name, place, () -> openItem(ingredient)));
	}

	private static String duration(int seconds) {
		if (seconds <= 0) return "no time";
		long days = seconds / 86_400;
		long hours = seconds / 3600 % 24;
		long minutes = seconds / 60 % 60;
		List<String> parts = new ArrayList<>();
		if (days > 0) parts.add(days + "d");
		if (hours > 0) parts.add(hours + "h");
		if (minutes > 0) parts.add(minutes + "m");
		if (parts.isEmpty()) parts.add(seconds + "s");
		return String.join(" ", parts);
	}

	private int drawMaterials(Ui ui, List<Control> next, PlannerData.Recipe main, int x, int y, int w) {
		int pad = ui.px(16);
		int top = y;
		y += pad;
		ui.text("What it takes", x + pad, y + ui.px(8), 14, true, Ui.TEXT);
		y += ui.px(30);
		if (main == null) {
			ui.text("Nothing: it is not made from other items.", x + pad, y + ui.px(6), 12, false, Ui.MUTED);
			y += ui.px(26) + pad;
			drawCardBehind(ui, x, top, w, y - top);
			return y;
		}
		Materials.Plan plan = Materials.plan(data, item, 1, owned());
		if (plan.missing().isEmpty()) {
			ui.text("You carry everything for it.", x + pad, y + ui.px(6), 12, true, Ui.DONE);
		} else {
			ui.text("Still to get, counting what you carry:", x + pad, y + ui.px(6), 12, false, Ui.MUTED);
		}
		y += ui.px(26);
		int row = ui.px(26);
		for (var entry : plan.missing().entrySet()) {
			String name = entry.getKey();
			Rectangle place = new Rectangle(x + pad, y, w - 2 * pad, row);
			if (over(place)) ui.round(place.x - ui.px(4), place.y, place.width + ui.px(8), row, ui.px(6), 0xFF222226);
			ui.icon(data, name, place.x, y + ui.px(3), ui.px(20));
			ui.text(ui.cut(number(entry.getValue()) + " × " + name, place.width - ui.px(30), 12, false), place.x + ui.px(28), y + row / 2, 12, false, Ui.TEXT);
			next.add(new Control("~missing:" + name, place, () -> openItem(name)));
			y += row;
		}
		y += ui.px(14);
		ui.text("Made from", x + pad, y + ui.px(6), 12, true, Ui.MUTED);
		y += ui.px(24);
		List<Row> rows = new ArrayList<>();
		flatten(plan.root(), 0, rows);
		for (Row line : rows.subList(1, rows.size())) {
			Materials.Node node = line.node;
			Rectangle place = new Rectangle(x + pad, y, w - 2 * pad, row);
			int indent = (line.depth - 1) * ui.px(16);
			if (over(place)) ui.round(place.x - ui.px(4), place.y, place.width + ui.px(8), row, ui.px(6), 0xFF222226);
			ui.icon(data, node.name(), place.x + indent, y + ui.px(3), ui.px(20));
			String have = node.have() > 0 ? "  (" + number(Math.min(node.have(), node.need())) + " carried)" : "";
			int color = node.done() ? Ui.DONE : Ui.TEXT;
			ui.text(ui.cut(number(node.need()) + " × " + node.name() + have, place.width - indent - ui.px(30), 12, false),
					place.x + indent + ui.px(28), y + row / 2, 12, false, color);
			String name = node.name();
			next.add(new Control("~tree:" + name, place, () -> openItem(name)));
			y += row;
		}
		y += pad;
		drawCardBehind(ui, x, top, w, y - top);
		return y;
	}

	private static void flatten(Materials.Node node, int depth, List<Row> rows) {
		rows.add(new Row(node, depth));
		for (Materials.Node child : node.children()) flatten(child, depth + 1, rows);
	}

	// ---- Pinned items ----

	private int drawPinned(Ui ui, List<Control> next, Rectangle content, int y) {
		ui.text("Pinned items", content.x, y + ui.px(12), 14, true, Ui.TEXT);
		Overlays overlays = app.overlays();
		boolean on = overlays.on(Overlays.Kind.PINS);
		button(ui, next, "~pins-overlay", on ? "Shown while playing" : "Hidden while playing", content.x + content.width, y + ui.px(12), false, true,
				() -> overlays.on(Overlays.Kind.PINS, !on));
		y += ui.px(30);
		ui.text("What each pinned item still needs, counting what you carry. Items you carry are used for the first one first.",
				content.x, y + ui.px(8), 12, false, Ui.MUTED);
		y += ui.px(34);
		List<String> pins = app.pins();
		if (pins.isEmpty()) {
			ui.text("Nothing is pinned yet. Open an item in the library and pin it.", content.x, y + ui.px(10), 12, false, Ui.MUTED);
			return y + ui.px(30);
		}
		List<Materials.Plan> plans = Materials.planAll(data, pins, owned());
		int row = ui.px(24);
		for (Materials.Plan plan : plans) {
			String name = plan.root().name();
			int top = y;
			int pad = ui.px(14);
			y += pad;
			ui.icon(data, name, content.x + pad, y, ui.px(32));
			ui.text(ui.cut(name, content.width - ui.px(260), 14, true), content.x + pad + ui.px(44), y + ui.px(9), 14, true, tierColor(name));
			boolean ready = plan.missing().isEmpty();
			ui.text(ready ? "Ready to make" : plan.missing().size() + " materials still to get", content.x + pad + ui.px(44), y + ui.px(27), 12, false,
					ready ? Ui.DONE : Ui.MUTED);
			Rectangle unpin = button(ui, next, "~unpin:" + name, "Unpin", content.x + content.width - pad, y + ui.px(16), false, true, () -> app.pin(name, false));
			button(ui, next, "~open:" + name, "Open", unpin.x - ui.px(8), y + ui.px(16), false, true, () -> openItem(name));
			y += ui.px(44);
			int shown = 0;
			for (var entry : plan.missing().entrySet()) {
				if (shown++ == MISSING_PER_PIN) break;
				ui.icon(data, entry.getKey(), content.x + pad + ui.px(44), y + ui.px(2), ui.px(18));
				ui.text(ui.cut(number(entry.getValue()) + " × " + entry.getKey(), content.width - ui.px(120), 12, false),
						content.x + pad + ui.px(70), y + row / 2, 12, false, Ui.TEXT);
				y += row;
			}
			int more = plan.missing().size() - MISSING_PER_PIN;
			if (more > 0) {
				ui.text("and " + more + " more", content.x + pad + ui.px(70), y + row / 2, 12, false, Ui.MUTED);
				y += row;
			}
			y += pad - ui.px(4);
			drawCardBehind(ui, content.x, top, content.width, y - top);
			y += ui.px(12);
		}
		return y;
	}

	// ---- Settings ----

	private int drawSettings(Ui ui, List<Control> next, Rectangle content, int y) {
		ui.text("Settings", content.x, y + ui.px(12), 14, true, Ui.TEXT);
		y += ui.px(44);
		int right = content.x + content.width;
		int row = ui.px(58);

		Map<String, Object> key = OpenKey.state();
		boolean choosing = (Boolean) key.get("choosing");
		setting(ui, content.x, y, "Open the planner with", choosing ? "Press a key, or Escape to keep the old one" : (String) key.get("name"));
		Rectangle change = button(ui, next, "~key-change", choosing ? "Press a key..." : "Change", right, y + ui.px(16), choosing, true, OpenKey::choose);
		if (!(Boolean) key.get("isDefault")) button(ui, next, "~key-reset", "Reset", change.x - ui.px(8), y + ui.px(16), false, true, OpenKey::reset);
		y += row;

		int percent = Math.round(app.size() * 100);
		setting(ui, content.x, y, "Size of the planner", percent + "%. Ctrl and + or - also change it.");
		Rectangle bigger = button(ui, next, "~size+", "+", right, y + ui.px(16), false, true, () -> app.zoom(1));
		Rectangle smaller = button(ui, next, "~size-", "-", bigger.x - ui.px(8), y + ui.px(16), false, true, () -> app.zoom(-1));
		if (percent != 100) button(ui, next, "~size-reset", "Reset", smaller.x - ui.px(8), y + ui.px(16), false, true, () -> app.zoom(0));
		y += row;

		setting(ui, content.x, y, "Overlays over the game", "The pinned items, the timer and the pop-ups: on or off, place and background.");
		button(ui, next, "~edit-overlays", "Edit", right, y + ui.px(16), false, true, this::editOverlays);
		y += row;

		boolean actions = app.actionsBuilds();
		setting(ui, content.x, y, "Update to Actions builds instead of releases", actions
				? "The loader also takes builds of open pull requests, from the next start on. They can contain unfinished work."
				: "The loader takes the newest release when the game starts.");
		button(ui, next, "~channel", actions ? "On" : "Off", right, y + ui.px(16), actions, true, () -> app.actionsBuilds(!actions));
		y += row;

		setting(ui, content.x, y, "Desktop planner", PlannerApp.sharesWithDesktop()
				? "Your pins are shared with the desktop planner on this computer."
				: "Install the desktop planner to share your pins with it.");
		y += row;

		setting(ui, content.x, y, "Commands", "/sp opens the planner, /sp <item> searches, /sp overlays edits the overlays.");
		return y + row;
	}

	private static void setting(Ui ui, int x, int y, String title, String text) {
		ui.text(title, x, y + ui.px(8), 12, true, Ui.TEXT);
		ui.text(text, x, y + ui.px(28), 12, false, Ui.MUTED);
	}

	private void drawTooltip(Ui ui, String text) {
		int w = ui.textWidth(text, 12, true) + ui.px(20);
		int h = ui.px(28);
		int x = Math.min((int) mouseX + ui.px(14), ui.width - w - 4);
		int y = Math.max(4, (int) mouseY - h - ui.px(6));
		ui.box(x, y, w, h, ui.px(7), 0xFF101012, Ui.EDGE);
		ui.text(text, x + ui.px(10), y + h / 2, 12, true, Ui.TEXT);
	}

	// ---- Mouse ----

	/** The game rounds its size in GUI pixels up, so multiplying by the GUI scale would be a bit off. */
	static double pixelsX(double x) {
		var window = Minecraft.getInstance().getWindow();
		return x * window.getWidth() / window.getGuiScaledWidth();
	}

	static double pixelsY(double y) {
		var window = Minecraft.getInstance().getWindow();
		return y * window.getHeight() / window.getGuiScaledHeight();
	}

	@Override
	public void mouseMoved(double x, double y) {
		double oldX = mouseX;
		double oldY = mouseY;
		mouseX = pixelsX(x);
		mouseY = pixelsY(y);
		if (draggingWindow) {
			movedX += (int) Math.round(mouseX - oldX);
			movedY += (int) Math.round(mouseY - oldY);
		} else if (draggingTimer) {
			var window = minecraft.getWindow();
			Rectangle place = timerPlace();
			app.overlays().move(Overlays.Kind.TIMER, (int) mouseX - holdX, (int) mouseY - holdY, place.width, place.height, window.getWidth(), window.getHeight());
		}
	}

	private Rectangle timerPlace() {
		return lastTimer;
	}

	/** Where the timer was drawn last. */
	private Rectangle lastTimer = new Rectangle();

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		mouseX = pixelsX(event.x());
		mouseY = pixelsY(event.y());
		if (OpenKey.isChoosing() && event.button() != InputConstants.MOUSE_BUTTON_LEFT && event.button() != InputConstants.MOUSE_BUTTON_RIGHT) {
			OpenKey.chosen(InputConstants.Type.MOUSE.getOrCreate(event.button()));
			return true;
		}
		if (event.button() == InputConstants.MOUSE_BUTTON_4) {
			back();
			return true;
		}
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
		if (overlayClick()) return true;
		for (Control control : controls) {
			if (control.place.contains(mouseX, mouseY)) {
				control.action.run();
				return true;
			}
		}
		if (titleBar.contains(mouseX, mouseY)) {
			draggingWindow = true;
			return true;
		}
		return window.contains(mouseX, mouseY);
	}

	/** The timer and the pop-ups are over the planner. */
	private boolean overlayClick() {
		Ui ui = Ui.measuring();
		Timer timer = app.timer();
		if (timer.open()) {
			Rectangle place = app.place(ui, Overlays.Kind.TIMER);
			if (timer.click(mouseX, mouseY)) return true;
			if (place.contains(mouseX, mouseY)) {
				draggingTimer = true;
				holdX = (int) mouseX - place.x;
				holdY = (int) mouseY - place.y;
				return true;
			}
		}
		PlannerApp.Note note = app.noteAt(ui, mouseX, mouseY);
		if (note != null) {
			app.dismiss(note);
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		draggingWindow = false;
		draggingTimer = false;
		return true;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double sideways, double amount) {
		if (Minecraft.getInstance().hasControlDown()) {
			app.zoom((int) Math.signum(amount));
			return true;
		}
		if (app.timer().open() && app.timer().scroll(pixelsX(x), pixelsY(y), amount)) return true;
		scroll = Math.clamp(scroll - amount * Ui.measuring().px(64), 0, maxScroll);
		return true;
	}

	// ---- Keyboard ----

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (OpenKey.isChoosing()) {
			OpenKey.chosen(event.isEscape() ? null : InputConstants.getKey(event));
			// The letter of this key is not for the search.
			swallow = true;
			return true;
		}
		// A key that is held down is reported again and again.
		swallow = event.key() == opener;
		if (swallow) return true;
		if (event.isEscape()) {
			onClose();
			return true;
		}
		if (minecraft.hasControlDown()) {
			switch (event.key()) {
				case InputConstants.KEY_EQUALS, InputConstants.KEY_ADD -> app.zoom(1);
				case InputConstants.KEY_MINUS -> app.zoom(-1);
				case InputConstants.KEY_0 -> app.zoom(0);
				case InputConstants.KEY_A -> allSelected = !query.isEmpty();
				case InputConstants.KEY_C -> minecraft.keyboardHandler.setClipboard(query);
				case InputConstants.KEY_V -> type(minecraft.keyboardHandler.getClipboard().replaceAll("[\\r\\n\\t]+", " "));
				default -> {
				}
			}
			return true;
		}
		int line = Ui.measuring().px(32);
		switch (event.key()) {
			case InputConstants.KEY_BACKSPACE -> {
				if (allSelected || minecraft.hasControlDown()) setQuery("");
				else if (!query.isEmpty()) setQuery(query.substring(0, query.offsetByCodePoints(query.length(), -1)));
				else if (page != Page.LIBRARY) back();
			}
			case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
				if (page == Page.LIBRARY && !results.isEmpty()) openItem(results.getFirst());
			}
			case InputConstants.KEY_DOWN -> scroll = Math.min(maxScroll, scroll + line);
			case InputConstants.KEY_UP -> scroll = Math.max(0, scroll - line);
			case InputConstants.KEY_PAGEDOWN -> scroll = Math.min(maxScroll, scroll + 10 * line);
			case InputConstants.KEY_PAGEUP -> scroll = Math.max(0, scroll - 10 * line);
			case InputConstants.KEY_HOME -> scroll = 0;
			case InputConstants.KEY_END -> scroll = maxScroll;
			default -> {
			}
		}
		return true;
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		if (event.key() == opener) {
			opener = OpenKey.NONE;
			swallow = false;
		}
		return true;
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (swallow || OpenKey.isChoosing()) return true;
		type(Character.toString(event.codepoint()));
		return true;
	}

	private void type(String text) {
		if (text.isEmpty()) return;
		setQuery(allSelected ? text : query + text);
	}
}
