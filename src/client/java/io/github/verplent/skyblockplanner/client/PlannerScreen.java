package io.github.verplent.skyblockplanner.client;

import io.github.verplent.skyblockplanner.CaseLoot;
import io.github.verplent.skyblockplanner.Motion;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.verplent.skyblockplanner.Library;
import io.github.verplent.skyblockplanner.Market;
import io.github.verplent.skyblockplanner.Materials;
import io.github.verplent.skyblockplanner.Pages;
import io.github.verplent.skyblockplanner.PlannerData;
import io.github.verplent.skyblockplanner.client.Ui.Weight;
import java.awt.Rectangle;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * The planner, drawn by the game itself in the look of the desktop planner: its side menu and top bar, the item
 * library with the details of every item, the recipes with what they take, the pinned items, the Player inspector, the
 * HOTM Calculator and the settings. All sizes are the desktop planner's, in pixels of the window, see {@link Ui}.
 */
public final class PlannerScreen extends Screen implements PlannerApp.Leaving {
	enum Page {
		LIBRARY("Item library"), DETAIL("Item"), ITEM("Recipe"), PINNED("Pinned"), PLAYER("Player inspector"), HOTM("HOTM Calculator"), GUIDE("Guide"), TRAIL("Trail"), EXTRA("Page"),
		SETTINGS("Settings");

		final String title;

		Page(String title) {
			this.title = title;
		}
	}

	/** A page and what it shows, for Back and Forward. */
	private record Route(Page page, String key) {
	}

	/** Something to click on. */
	record Control(String name, Rectangle place, Runnable action) {
	}

	/** A box to type in other than the search, like the player's name. */
	interface Field {
		String text();

		void text(String value);

		/** Enter was pressed. */
		void enter();
	}

	/** A line of the crafting tree. */
	private record Row(Materials.Node node, int depth) {
	}

	/** Draws the inside of a card from its top and returns where it ends. */
	interface Body {
		int draw(int y);
	}

	// The colors of the desktop planner's Ember theme.
	static final int BG = 0xFF101011;
	static final int SIDE = 0xFF141416;
	static final int CARD = 0xFF19191B;
	static final int SURFACE = 0xFF212124;
	static final int HOVER = 0xFF2A2A2E;
	static final int DEEP = 0xFF131315;
	static final int EDGE = 0xFF303034;
	static final int TEXT = 0xFFF1F1F3;
	static final int NAV = 0xFFCFCFD5;
	static final int MUTED = 0xFFA5A5AD;
	static final int LORE = 0xFFD3D3D9;
	static final int TITLE = 0xFFFAFAFA;
	static final int ACCENT = 0xFFFF8B38;
	static final int ACCENT_HOVER = 0xFFFF9D57;
	static final int ON_ACCENT = 0xFF1A1009;
	static final int SELECTED = 0xFF482A19;
	static final int DONE = 0xFF79EB95;
	static final int COUNT = 0xFFFFB479;

	private static final int SIDEBAR = 248;
	private static final int TOP = 60;
	static final int PAD = 28;
	private static final int LIMIT = 40;
	private static final int MISSING_PER_PIN = 8;

	// How long the animations take, in milliseconds.
	static final double OPEN = 240;
	static final double CLOSE = 170;
	private static final double ENTER = 260;
	private static final double HOVER_TIME = 110;
	private static final double SWITCH = 160;
	private static final double UNFOLD = 140;
	private static final double PRESS = 380;
	private static final double CHOOSE = 220;
	/** How long a group of the side menu takes to open or close. */
	private static final double FOLD = 420;
	private static final double SCROLL = 55;
	private static final double FILL = 650;
	/** After this, nothing of a new page moves any more. */
	private static final double ENTERED = 800;

	final PlannerApp app;
	private final PlannerData data;
	final Library library;
	/** It always opens on the Overview. */
	private Page page = Page.EXTRA;
	/** The recipe item on the ITEM page, by name. */
	private String item;
	/** The library entry on the DETAIL page, by id. */
	private String entry;
	private final Deque<Route> back = new ArrayDeque<>();
	private final Deque<Route> forward = new ArrayDeque<>();
	private int recipe;
	private String query = "";
	private String category = "";
	private String rarity = "";
	private int limit = LIMIT;
	/** The filter whose choices are open, or null. */
	private String choosing;
	private Rectangle choicesPlace = new Rectangle();
	private final Set<String> openFolds = new HashSet<>();
	/** Ctrl and A: the next letters replace the search. */
	boolean allSelected;
	private List<Library.Entry> results = List.of();
	private double scroll;
	/** Where the page scrolls to. */
	private double scrollTo;
	private int maxScroll;
	private double choiceScroll;
	/** Moves everything that is animated, see also {@link #glow}. */
	final Motion motion = new Motion();
	/** How far the planner has opened, from 0 to 1. It goes back to 0 over the game after it was closed. */
	private double opened;
	private boolean closing;
	/** For so long the planner and its page have been open, in milliseconds. */
	private double openFor;
	private double pageFor;
	/** 1 when the page came with a click, -1 when it came with Back, 0 when it came with the planner. */
	private int direction;
	/** Whether a card is drawn inside of another one, which already moves. */
	private boolean inCard;
	/** The last click on a control: its name, where in it, and for how long it has been there. */
	private String pressed;
	private int pressedX;
	private int pressedY;
	private double pressedFor;
	/** The chosen entry of the side menu, and where its background comes from. */
	private String chosen;
	private int chosenY;
	private double chosenFrom;
	private double chosenPart;
	private String foundChosen;
	private int foundChosenY;
	double mouseX = -1;
	double mouseY = -1;
	private List<Control> controls = new ArrayList<>();
	List<Control> popup = new ArrayList<>();
	/** Drawn over the page like the open choices of a filter, with its controls in popup. */
	Runnable over;
	/** What a drag of the mouse does, from a press until the button is let go: the moves in pixels. */
	java.util.function.BiConsumer<Double, Double> dragging;
	private Rectangle window = new Rectangle();
	private Rectangle topBar = new Rectangle();
	Rectangle content = new Rectangle();
	/** How far the user has moved the planner away from the middle. */
	private int movedX;
	private int movedY;
	private boolean draggingWindow;
	private boolean draggingTimer;
	private int holdX;
	private int holdY;
	/** Where the timer was drawn last. */
	private Rectangle lastTimer = new Rectangle();
	String tooltip;
	private Map<String, Long> owned = Map.of();
	private long nextCount;
	/** The key that opened the planner, while it is still down from that. Its letter should not end up in the search. */
	private int opener = OpenKey.held();
	private boolean swallow = opener != OpenKey.NONE;
	Ui ui;
	List<Control> next = new ArrayList<>();
	/** The box that takes what is typed, or null for the search. */
	Field field;
	/** Drawn over everything, like the tooltip of a perk. */
	Runnable late;
	final HotmPage hotm;
	final PlayerPage players;
	final Kit kit;
	final GuidePage guidePage;
	final TrailPage trailPage;
	final ExtraPage extraPage;
	/** The Nucleus Calculator, Kat pet care or the Museum on the EXTRA page. */
	private String extra = "home";
	/** What a page draws at the top of the content after the page, while it scrolls. */
	Runnable pinned;
	/** The trail, or another Mining page, on the TRAIL page, like speed. */
	private String trail = "speed";
	/** The page of a skill, a boss or an area on the GUIDE page, like FARMING. */
	private String guide;
	private double sideScroll;
	private double sideScrollTo;

	/** How far the side menu is scrolled, for tests. */
	double sideScroll() {
		return sideScrollTo;
	}
	private int sideMax;
	private Rectangle sideList = new Rectangle();

	PlannerScreen(PlannerApp app) {
		super(Component.literal("SkyBlock Planner"));
		Ui.forget();
		this.app = app;
		this.data = PlannerClient.data();
		this.library = PlannerClient.library();
		this.hotm = new HotmPage(this);
		this.players = new PlayerPage(this);
		this.kit = new Kit(this);
		this.guidePage = new GuidePage(this, kit);
		this.trailPage = new TrailPage(this, kit);
		this.extraPage = new ExtraPage(this, kit);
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
		app.me().opened();
		// The game also calls this when the size of the window changes.
		opened = Math.max(opened, app.stay());
		closing = false;
	}

	@Override
	public void removed() {
		minecraft.textInputManager().stopTextInput(this);
		OpenKey.chosen(null);
		// The game goes on at once. The planner only fades away over it.
		closing = true;
		mouseX = mouseY = -1;
		dragging = null;
		draggingWindow = draggingTimer = false;
		app.leave(this);
	}

	@Override
	public boolean drawLeaving(Ui ui) {
		draw(ui);
		return opened > 0;
	}

	@Override
	public double opened() {
		return opened;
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

	String entry() {
		return entry;
	}

	/** The names of the library's results. */
	List<String> results() {
		return results.stream().map(Library.Entry::n).toList();
	}

	/** The middle of a control, in pixels of the window, or null if it is not on the screen. */
	int[] middle(String name) {
		for (Control control : controls) {
			if (control.name.equals(name) || control.name.equals("~" + name)) return new int[] {(int) control.place.getCenterX(), (int) control.place.getCenterY()};
		}
		return null;
	}

	void showMore(int entries) {
		limit = entries;
	}

	double scrolled() {
		return scrollTo;
	}

	/** Where the page is right now, on its way to {@link #scrolled}. */
	double shownScroll() {
		return scroll;
	}

	List<String> controlNames() {
		return controls.stream().map(Control::name).toList();
	}

	// ---- What is shown ----

	private Route route() {
		return new Route(page, page == Page.ITEM ? item : page == Page.DETAIL ? entry : page == Page.GUIDE ? guide : page == Page.TRAIL ? trail : page == Page.EXTRA ? extra : null);
	}

	private void go(Route to) {
		if (to.equals(route())) return;
		back.push(route());
		forward.clear();
		enter(to, 1);
	}

	private void enter(Route to, int direction) {
		this.direction = direction;
		pageFor = 0;
		page = to.page;
		if (to.page == Page.ITEM) {
			item = to.key;
			recipe = 0;
		} else if (to.page == Page.DETAIL) {
			entry = to.key;
		} else if (to.page == Page.GUIDE) {
			guide = to.key;
		} else if (to.page == Page.TRAIL) {
			trail = to.key;
		} else if (to.page == Page.EXTRA) {
			extra = to.key;
		}
		scroll = scrollTo = 0;
		choosing = null;
		openFolds.clear();
		allSelected = false;
		field = to.page == Page.PLAYER ? players.field() : null;
		hotm.leave();
		kit.leave();
	}

	void show(Page next) {
		go(new Route(next, null));
	}

	/** The recipe page of an item of the recipes. */
	void openItem(String name) {
		if (data.items().containsKey(name)) go(new Route(Page.ITEM, name));
	}

	/** The details of an item of the library. */
	/** The page of a skill, a boss or an area, or the data credits. */
	void openGuide(String key) {
		go(new Route(Page.GUIDE, key));
	}

	/** What a shortcut of the Mining page opens, or null while the page is not in the mod. */
	Runnable shortcut(String key) {
		return switch (key) {
			case "hotm" -> () -> show(Page.HOTM);
			default -> trailPage.has(key) ? () -> openTrail(key) : ExtraPage.has(key) ? () -> openExtra(key) : null;
		};
	}

	/** Whether an item has a recipe page. */
	boolean hasRecipe(String name) {
		return data.items().containsKey(name);
	}

	/** A trail of the Mining page, or its accessories, attributes, calendar or mobs. */
	void openTrail(String key) {
		go(new Route(Page.TRAIL, key));
	}

	/** The Nucleus Calculator, Kat pet care or the Museum. */
	void openExtra(String key) {
		go(new Route(Page.EXTRA, key));
	}

	String extra() {
		return extra;
	}

	String trail() {
		return trail;
	}

	String guide() {
		return guide;
	}

	void openEntry(String id) {
		Library.Entry found = library.get(id);
		if (found != null) go(new Route(Page.DETAIL, found.id()));
	}

	private void back() {
		if (back.isEmpty()) return;
		forward.push(route());
		enter(back.pop(), -1);
	}

	private void forward() {
		if (forward.isEmpty()) return;
		back.push(route());
		enter(forward.pop(), 1);
	}

	/** Opens a web page after the game's own question whether to. */
	void openLink(String url) {
		net.minecraft.client.gui.screens.ConfirmLinkScreen.confirmLinkNow(this, java.net.URI.create(url));
	}

	// ---- The calculator in the search ----

	/** The result of the search as a calculation, or null. */
	private Double calculation;
	private String calculationHint = "Enter to copy";

	Double calculation() {
		return calculation;
	}

	private void copyCalculation() {
		if (calculation == null || !Double.isFinite(calculation)) return;
		String text = io.github.verplent.skyblockplanner.Calculator.format(calculation, false);
		minecraft.keyboardHandler.setClipboard(text);
		query = text;
		allSelected = false;
		calculation = io.github.verplent.skyblockplanner.Calculator.calculate(query);
		calculationHint = "Copied";
	}

	private void drawCalculation(Rectangle box) {
		Double value = calculation;
		boolean known = value != null && Double.isFinite(value);
		int h = ui.px(52);
		Rectangle place = new Rectangle(box.x, box.y + box.height + ui.px(6), box.width, h);
		ui.box(place.x, place.y, place.width, h, ui.px(10), 0xFF1C1C1F, EDGE);
		if (known && place.contains(mouseX, mouseY)) ui.round(place.x + 1, place.y + 1, place.width - 2, h - 2, ui.px(9), HOVER);
		int middle = place.y + h / 2;
		ui.text("=", place.x + ui.px(16), middle, 20, Weight.BOLD, ACCENT);
		String shown = known ? io.github.verplent.skyblockplanner.Calculator.format(value, true) : "No result";
		int end = ui.text(ui.cut(shown, place.width - ui.px(60), 16, Weight.BOLD), place.x + ui.px(42), middle - ui.px(8), 16, Weight.BOLD, TEXT);
		String hint = known ? (Math.abs(value) >= 1e4 ? io.github.verplent.skyblockplanner.Calculator.compact(value) + " · " : "") + calculationHint
				: "Divided by zero, or too large";
		ui.text(ui.cut(hint, place.width - ui.px(60), 12, Weight.REGULAR), place.x + ui.px(42), middle + ui.px(11), 12, Weight.REGULAR, MUTED);
		if (known) popup.add(new Control("calculation", place, this::copyCalculation));
	}

	void setQuery(String text) {
		calculation = io.github.verplent.skyblockplanner.Calculator.calculate(text);
		calculationHint = "Enter to copy";
		query = text;
		allSelected = false;
		if (page != Page.LIBRARY) show(Page.LIBRARY);
		scroll = scrollTo = 0;
		limit = LIMIT;
		updateResults();
	}

	private void updateResults() {
		results = library.find(query, category, rarity);
	}

	private Map<String, Long> owned() {
		long now = System.currentTimeMillis();
		if (now >= nextCount) {
			nextCount = now + 500;
			// What is carried, counted live, and what the synced profile has elsewhere: ender chest, backpacks, sacks.
			Map<String, Long> all = new java.util.HashMap<>(Inventory.count(data));
			data.byName(app.me().stock()).forEach((name, count) -> all.merge(name, count, Long::sum));
			owned = all;
		}
		return owned;
	}

	// ---- Drawing ----

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int x, int y, float delta) {
		// Glass lets the game show through, as the desktop's lets the desktop show.
		if (!Theme.look().theme.equals("glass")) graphics.fill(0, 0, width, height, Motion.fade(0x60000000, opened));
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float delta) {
		super.extractRenderState(graphics, x, y, delta);
		long start = System.nanoTime();
		Ui ui = new Ui(graphics);
		app.motion.frame(System.nanoTime());
		draw(ui);
		app.drawOverlays(ui, true, mouseX, mouseY);
		lastTimer = app.place(ui, Overlays.Kind.TIMER);
		if (late != null) unfold("late", 0, late);
		if (tooltip != null) unfold("tooltip", 0, () -> drawTooltip(tooltip));
		Debug.draw(ui, app, start);
		ui.end();
	}

	/** Everything of the planner but the overlays and tooltips. Also draws it while it closes, when it is no longer the game's screen. */
	private void draw(Ui ui) {
		this.ui = ui;
		motion.frame(System.nanoTime());
		opened = Motion.approach(opened, closing ? 0 : 1, motion.passed() / (closing ? CLOSE : OPEN));
		openFor += motion.passed();
		pageFor += motion.passed();
		ui.filled = Motion.on() ? Motion.out((pageFor - 80) / FILL) : 1;
		scroll = Motion.follow(scroll, scrollTo, SCROLL, motion.passed());
		sideScroll = Motion.follow(sideScroll, sideScrollTo, SCROLL, motion.passed());
		next = new ArrayList<>();
		popup = new ArrayList<>();
		tooltip = null;
		late = null;
		over = null;
		place();
		if (opened < 1) {
			// While it closes, the game no longer asks for the background.
			if (closing && !Theme.look().theme.equals("glass")) ui.fill(0, 0, ui.width, ui.height, Motion.fade(0x60000000, opened));
			ui.layer(Motion.out(opened), 0, ui.px(22) * (1 - Motion.out(opened)), 0.93 + 0.07 * Motion.back(opened), window.getCenterX(), window.getCenterY());
		}
		ui.box(window.x, window.y, window.width, window.height, ui.px(12), BG, EDGE);
		drawSidebar();
		drawTopBar();

		ui.scissor(content.x, content.y, content.width, content.height);
		int left = content.x + ui.px(PAD);
		int width = content.width - 2 * ui.px(PAD);
		int top = content.y + ui.px(PAD) - (int) scroll;
		boolean entering = Motion.on() && pageFor < ENTER;
		if (entering) ui.layer(Motion.out(pageFor / ENTER * 1.6), direction * ui.px(26) * (1 - Motion.out(pageFor / ENTER)), 0);
		int bottom = switch (page) {
			case LIBRARY -> drawLibrary(left, top, width);
			case DETAIL -> drawDetail(left, top, width);
			case ITEM -> drawItem(left, top, width);
			case PINNED -> drawPinned(left, top, width);
			case PLAYER -> players.draw(left, top, width);
			case HOTM -> hotm.draw(left, top, width);
			case GUIDE -> guidePage.draw(guide, left, top, width);
			case TRAIL -> trailPage.draw(trail, left, top, width);
			case EXTRA -> extraPage.draw(extra, left, top, width);
			case SETTINGS -> drawSettings(left, top, width);
		};
		// A page's header that stays at the top while the page scrolls under it.
		if (pinned != null) pinned.run();
		pinned = null;
		if (entering) ui.endLayer();
		ui.endScissor();
		maxScroll = Math.max(0, bottom + ui.px(PAD) + (int) scroll - content.y - content.height);
		scroll = Math.clamp(scroll, 0, maxScroll);
		scrollTo = Math.clamp(scrollTo, 0, maxScroll);
		if (maxScroll > 0) {
			int track = content.height - ui.px(8);
			int thumb = Math.max(ui.px(30), track * content.height / (content.height + maxScroll));
			int at = (int) ((track - thumb) * scroll / maxScroll);
			ui.round(window.x + window.width - ui.px(9), content.y + ui.px(4) + at, ui.px(5), thumb, ui.px(3), 0x50FFFFFF);
		}
		// Only what can be seen can be clicked.
		next.removeIf(control -> control.name.startsWith("~") && !content.intersects(control.place));
		drawPress();
		if (choosing != null) unfold("choices", -1, this::drawChoices);
		if (over != null) unfold("over", -1, over);
		List<Control> all = new ArrayList<>(popup);
		all.addAll(next);
		controls = all;
		if (ui.layered()) ui.endLayer();
	}

	// ---- Animations ----

	/** Lets something appear over the page. @param from -1 if it comes from above, 0 if it only fades in */
	private void unfold(String name, int from, Runnable drawing) {
		double part = Motion.out(motion.appear(name, UNFOLD));
		if (part >= 1) {
			drawing.run();
			return;
		}
		ui.layer(part, 0, from * ui.px(10) * (1 - part));
		drawing.run();
		ui.endLayer();
	}

	/** The color of something on the page that lights up under the mouse. */
	int glow(Rectangle place, int color, int lit) {
		return Theme.mix(color, lit, glow(place, overContent(place)));
	}

	/** How far it has lit up, from 0 to 1. It is known by its place on the page, which stays the same while that scrolls. */
	private double glow(Rectangle place, boolean lit) {
		return motion.glow((long) place.x << 40 ^ (long) (place.y + (int) scroll) << 16 ^ place.width, lit, HOVER_TIME);
	}

	/** How far something at this place of a new page has come in, from 0 to 1. From the top left to the bottom right. */
	private double entered(int x, int y) {
		if (!Motion.on() || pageFor >= ENTERED) return 1;
		double down = Math.clamp((double) (y - content.y) / Math.max(1, content.height), 0, 1);
		double across = Math.clamp((double) (x - content.x) / Math.max(1, content.width), 0, 1);
		return Motion.out((pageFor - 190 * down - 110 * across) / ENTER);
	}

	/** A ring of light that spreads from where a control was clicked. */
	private void drawPress() {
		if (pressed == null) return;
		pressedFor += motion.passed();
		Control control = next.stream().filter(one -> one.name.equals(pressed)).findFirst().orElse(null);
		if (!Motion.on() || control == null || pressedFor >= PRESS) {
			pressed = null;
			return;
		}
		double part = pressedFor / PRESS;
		Rectangle clip = control.name.startsWith("~") ? control.place.intersection(content) : control.place;
		if (clip.isEmpty()) return;
		// Always the same circle, only larger, because every size of a circle needs its own picture.
		int r = ui.px(32);
		int x = control.place.x + pressedX;
		int y = control.place.y + pressedY;
		double grow = Math.hypot(control.place.width, control.place.height) / r * (0.15 + 0.85 * Motion.out(part));
		ui.scissor(clip.x, clip.y, clip.width, clip.height);
		ui.layer(1 - part, 0, 0, grow, x, y);
		ui.round(x - r, y - r, 2 * r, 2 * r, r, 0x3CFFFFFF);
		ui.endLayer();
		ui.endScissor();
	}

	private void press(Control control) {
		// What takes text gets a caret instead.
		if (control.name.contains("search") || control.name.startsWith("~text:") || control.name.startsWith("~number:")) return;
		pressed = control.name;
		pressedX = (int) mouseX - control.place.x;
		pressedY = (int) mouseY - control.place.y;
		pressedFor = 0;
	}

	/** How far an entry of the side menu has come in from the left, from 0 to 1. */
	private double sideEntered(int y) {
		if (!Motion.on() || openFor >= ENTERED) return 1;
		return Motion.out((openFor - 60 - 260 * Math.clamp((double) (y - window.y) / Math.max(1, window.height), 0, 1)) / ENTER);
	}

	/** The background of the chosen entry slides to the next one. It is drawn before the entries, so it is where they were in the last frame. */
	private void drawChosen(int x, int w) {
		chosenPart = Motion.approach(chosenPart, 1, motion.passed() / CHOOSE);
		if (chosen == null) return;
		int y = (int) Math.round(chosenFrom + (chosenY - chosenFrom) * Motion.out(chosenPart)) - (int) sideScroll;
		double part = sideEntered(y);
		if (part < 1) ui.layer(part, -ui.px(18) * (1 - part), 0);
		ui.round(x, y, w, ui.px(36), ui.px(9), SELECTED);
		if (part < 1) ui.endLayer();
	}

	private void moveChosen() {
		if (!java.util.Objects.equals(chosen, foundChosen)) {
			chosenFrom = chosen == null ? foundChosenY : chosenFrom + (chosenY - chosenFrom) * Motion.out(chosenPart);
			chosenPart = 0;
			chosen = foundChosen;
		}
		chosenY = foundChosenY;
		foundChosen = null;
	}

	private void place() {
		float size = app.size();
		int w = Math.round(Math.max(ui.width * 0.8f, ui.px(1280)) * size);
		int h = Math.round(Math.max(ui.height * 0.86f, ui.px(780)) * size);
		w = Math.clamp(w, Math.min(ui.px(760), ui.width - 16), ui.width - 16);
		h = Math.clamp(h, Math.min(ui.px(460), ui.height - 16), ui.height - 16);
		movedX = Math.clamp(movedX, -(ui.width - w) / 2, (ui.width - w) / 2);
		movedY = Math.clamp(movedY, -(ui.height - h) / 2, (ui.height - h) / 2);
		window = new Rectangle((ui.width - w) / 2 + movedX, (ui.height - h) / 2 + movedY, w, h);
		int side = Math.min(ui.px(SIDEBAR), w / 3);
		topBar = new Rectangle(window.x + side, window.y, w - side, ui.px(TOP));
		content = new Rectangle(topBar.x, topBar.y + topBar.height, topBar.width, window.y + h - topBar.y - topBar.height - ui.px(1));
	}

	boolean over(Rectangle place) {
		return choosing == null && place.contains(mouseX, mouseY);
	}

	boolean overContent(Rectangle place) {
		return over(place) && content.contains(mouseX, mouseY);
	}

	int line() {
		return Math.max(1, ui.px(1));
	}

	// ---- Side menu and top bar ----

	private void drawSidebar() {
		int side = topBar.x - window.x;
		int radius = ui.px(12);
		ui.round(window.x + line(), window.y + line(), side, window.height - 2 * line(), radius, SIDE);
		ui.fill(window.x + side - radius, window.y + line(), radius, window.height - 2 * line(), SIDE);
		ui.fill(window.x + side, window.y + line(), line(), window.height - 2 * line(), EDGE);

		int x = window.x + ui.px(12);
		int w = side - ui.px(24);
		int y = window.y + ui.px(18);
		// The desktop planner's logo, name and author.
		int logo = ui.px(38);
		ui.round(x + ui.px(8), y, logo, logo, ui.px(9), SURFACE);
		ui.icon(library.logo(), x + ui.px(8), y, logo);
		int textX = x + ui.px(8) + logo + ui.px(11);
		int end = ui.text("SkyBlock Planner", textX, y + ui.px(11), 16, Weight.BOLD, TEXT);
		ui.text(".", end, y + ui.px(11), 16, Weight.BOLD, ACCENT);
		ui.text("by verplent", textX, y + ui.px(29), 12, Weight.REGULAR, MUTED);
		y += ui.px(56);

		// The entries scroll under the logo when they do not fit.
		sideList = new Rectangle(window.x, y, side, window.y + window.height - y - ui.px(8));
		ui.scissor(sideList.x, sideList.y, sideList.width, sideList.height);
		List<Control> before = next;
		next = new ArrayList<>();
		int top = y;
		y -= (int) sideScroll;
		drawChosen(x, w);
		String pins = app.pins().isEmpty() ? "" : " (" + app.pins().size() + ")";
		y = extraEntry("home", x, y, w);
		y = navEntry("library", "Item library", "Item library", page == Page.LIBRARY || page == Page.DETAIL || page == Page.ITEM, () -> show(Page.LIBRARY), x, y, w);
		y = navEntry("pinned", "Pinned", "Pinned" + pins, page == Page.PINNED, () -> show(Page.PINNED), x, y, w);
		y = navEntry("calendar", "Event calendar", "Event calendar", page == Page.TRAIL && "calendar".equals(trail), () -> openTrail("calendar"), x, y, w);
		y = navEntry("player", "Player inspector", "Player inspector", page == Page.PLAYER, () -> show(Page.PLAYER), x, y, w);
		y = extraEntry("museum", x, y, w);
		y = extraEntry("kat", x, y, w);
		y = extraEntry("values", x, y, w);
		y = navHeading("Dyes & skins", x, y);
		y = extraEntry("dye", x, y, w);
		y = miningMenu(x, y + ui.px(14), w);
		y = navHeading("In the game", x, y);
		y = navEntry("timer", "Event calendar", "Timer: " + (app.timer().open() ? "on" : "off"), false, () -> app.timer().toggleOpen(), x, y, w);
		y = navEntry("overlays", "Overview", "Overlays", false, this::editOverlays, x, y, w);
		y = navHeading("Skills", x, y);
		for (String key : guidePage.skills()) y = guideEntry(key, x, y, w);
		y = navHeading("Bosses & areas", x, y);
		for (String key : guidePage.areas()) y = guideEntry(key, x, y, w);
		y = navHeading("About", x, y);
		y = guideEntry("sources", x, y, w);
		ui.endScissor();
		moveChosen();
		sideMax = Math.max(0, y + (int) sideScroll - top - sideList.height);
		sideScroll = Math.clamp(sideScroll, 0, sideMax);
		sideScrollTo = Math.clamp(sideScrollTo, 0, sideMax);
		for (Control control : next) if (sideList.intersects(control.place)) before.add(new Control(control.name, control.place.intersection(sideList), control.action));
		next = before;
		if (sideMax > 0) {
			int track = sideList.height - ui.px(8);
			int thumb = Math.max(ui.px(30), track * sideList.height / (sideList.height + sideMax));
			ui.round(window.x + side - ui.px(8), sideList.y + ui.px(4) + (int) ((track - thumb) * sideScroll / sideMax), ui.px(4), thumb, ui.px(2), 0x40FFFFFF);
		}
	}

	/** Whether the Mining group of the side menu is open, and how tall its entries were in the last frame. */
	private boolean miningOpen;
	private int miningHeight;

	boolean miningOpen() {
		return miningOpen;
	}

	/** Whether the entries of a group are drawn: smaller and further in. */
	private boolean inGroup;
	/** How far the group is open, and how many of its entries were drawn. They come one after another. */
	private double groupPart = 1;
	private int groupIndex;

	/** All pages about mining, behind one entry that opens and closes. */
	private int miningMenu(int x, int y, int w) {
		// While it is closed, it is lit for the page inside it.
		boolean inside = page == Page.HOTM || page == Page.TRAIL && !"calendar".equals(trail) || page == Page.EXTRA && "nucleus".equals(extra);
		int middle = y + ui.px(18);
		y = navEntry("mining", "Mining", "Mining", inside && !miningOpen, () -> miningOpen = !miningOpen, x, y, w);
		ui.text(miningOpen ? "▾" : "▸", x + w - ui.px(22), middle, 14, Weight.MEDIUM, MUTED);
		groupPart = motion.glow("mining-menu", miningOpen, FOLD);
		groupIndex = 0;
		double part = Motion.out(groupPart);
		if (groupPart <= 0) return y;
		int shown = (int) Math.round(miningHeight * part);
		if (part < 1) ui.scissor(window.x, y, topBar.x - window.x, Math.max(1, shown));
		List<Control> others = next;
		next = new ArrayList<>();
		inGroup = true;
		int end = navEntry("hotm", "HOTM Calculator", "HOTM Calculator", miningOpen && page == Page.HOTM, () -> show(Page.HOTM), x, y, w);
		end = navEntry("nucleus", "Nucleus Calculator", "Nucleus Calculator", miningOpen && page == Page.EXTRA && "nucleus".equals(extra), () -> openExtra("nucleus"), x, end, w);
		end = recipeMenu(x, end, w);
		for (String key : trailPage.menu()) {
			// The calendar is at the top, because it is not only about mining.
			if (key.equals("calendar")) continue;
			end = navEntry("trail:" + key, trailPage.menuLabel(key), trailPage.menuLabel(key), miningOpen && page == Page.TRAIL && trailPage.selected(key, trail), () -> openTrail(key), x, end, w);
		}
		inGroup = false;
		List<Control> entries = next;
		next = others;
		miningHeight = end - y;
		if (part >= 1) {
			next.addAll(entries);
			return end;
		}
		ui.endScissor();
		Rectangle clip = new Rectangle(window.x, y, topBar.x - window.x, shown);
		for (Control control : entries) if (clip.intersects(control.place)) next.add(new Control(control.name, control.place.intersection(clip), control.action));
		return y + shown;
	}

	/** Which parts of the Recipes menu are open: "" for the menu, else a category. */
	private final java.util.Set<String> recipeFolds = new java.util.HashSet<>();

	private int recipeMenu(int x, int y, int w) {
		boolean open = recipeFolds.contains("");
		y = navEntry("recipes", "Recipes", (open ? "▾ " : "▸ ") + "Recipes", false, () -> fold(""), x, y, w);
		if (!open) return y;
		int count = 0;
		for (PlannerData.MenuCategory category : PlannerData.recipeMenu()) {
			int size = category.groups().stream().mapToInt(group -> group.entries().size()).sum();
			count += size;
			boolean shown = recipeFolds.contains(category.name());
			int h = ui.px(30);
			Rectangle place = new Rectangle(x + ui.px(12), y, w - ui.px(12), h);
			if (over(place)) ui.round(place.x, place.y, place.width, h, ui.px(8), 0xFF1E1E21);
			ui.text((shown ? "▾ " : "▸ ") + category.name() + " · " + size, place.x + ui.px(10), y + h / 2, 13, Weight.MEDIUM, NAV);
			next.add(new Control("nav:recipes:" + category.name(), place, () -> fold(category.name())));
			y += h + ui.px(2);
			if (!shown) continue;
			for (PlannerData.MenuGroup group : category.groups()) {
				if (!group.name().isEmpty()) {
					ui.text(ui.cut(group.name(), w - ui.px(40), 11, Weight.MEDIUM), x + ui.px(24), y + ui.px(12), 11, Weight.MEDIUM, MUTED);
					y += ui.px(22);
				}
				for (List<String> entry : group.entries()) y = recipeEntry(entry.get(0), entry.size() > 1 ? entry.get(1) : "", x + ui.px(14), y, w - ui.px(14));
			}
		}
		ui.text(count + " recipes / projects", x + ui.px(24), y + ui.px(10), 11, Weight.REGULAR, MUTED);
		return y + ui.px(24);
	}

	private void fold(String key) {
		if (!recipeFolds.remove(key)) recipeFolds.add(key);
	}

	private int recipeEntry(String name, String tier, int x, int y, int w) {
		int h = ui.px(30);
		Rectangle place = new Rectangle(x, y, w, h);
		boolean selected = page == Page.ITEM && name.equals(item);
		if (selected || over(place)) ui.round(x, y, w, h, ui.px(8), selected ? SELECTED : 0xFF1E1E21);
		PlannerData.Item found = data.items().get(name);
		if (found != null && found.icon() >= 0) ui.icon(found.icon(), x + ui.px(10), y + (h - ui.px(18)) / 2, ui.px(18));
		int tierW = tier.isEmpty() ? 0 : ui.textWidth(tier, 11, Weight.MEDIUM) + ui.px(10);
		ui.text(ui.cut(name, w - ui.px(46) - tierW, 12, Weight.REGULAR), x + ui.px(36), y + h / 2, 12, Weight.REGULAR, selected ? 0xFFFFFFFF : NAV);
		if (!tier.isEmpty()) ui.text(tier, x + w - tierW, y + h / 2, 11, Weight.MEDIUM, MUTED);
		next.add(new Control("nav:recipe:" + name, place, () -> openItem(name)));
		return y + h + ui.px(1);
	}

	private int navHeading(String text, int x, int y) {
		y += ui.px(14);
		ui.text(text, x + ui.px(10), y + ui.px(9), 12, Weight.MEDIUM, MUTED);
		return y + ui.px(26);
	}

	private int extraEntry(String key, int x, int y, int w) {
		String label = ExtraPage.label(key);
		return navEntry(key, label, label, page == Page.EXTRA && key.equals(extra), () -> openExtra(key), x, y, w);
	}

	private int guideEntry(String key, int x, int y, int w) {
		String label = guidePage.label(key);
		return navEntry("guide:" + key, label, label, page == Page.GUIDE && key.equals(guide), () -> openGuide(key), x, y, w);
	}

	private int navEntry(String name, String icon, String text, boolean selected, Runnable action, int x, int y, int w) {
		int h = ui.px(36);
		Rectangle place = new Rectangle(x, y, w, h);
		if (selected) {
			foundChosen = name;
			foundChosenY = y + (int) sideScroll;
		}
		double lit = motion.glow("nav:" + name, over(place) && !selected, HOVER_TIME);
		double part = sideEntered(y);
		if (inGroup && groupPart < 1) {
			double come = Motion.out(Math.clamp(groupPart * 2.2 - 1.2 * Math.min(1, groupIndex / 16.0), 0, 1));
			if (come < part) part = come;
			groupIndex++;
		}
		if (part < 1) ui.layer(part, -ui.px(inGroup ? 36 : 18) * (1 - part), 0);
		if (lit > 0) ui.round(x, y, w, h, ui.px(9), Motion.fade(0xFF1E1E21, lit));
		int size = ui.px(inGroup ? 18 : 22);
		int textX = ui.px(inGroup ? 48 : 44);
		int textSize = inGroup ? 13 : 14;
		ui.icon(library.navIcon(icon), x + ui.px(inGroup ? 22 : 11), y + (h - size) / 2, size);
		ui.text(ui.cut(text, w - textX - ui.px(6), textSize, Weight.MEDIUM), x + textX, y + h / 2, textSize, Weight.MEDIUM, selected ? 0xFFFFFFFF : NAV);
		if (part < 1) ui.endLayer();
		next.add(new Control("nav:" + name, place, action));
		return y + h + ui.px(2);
	}

	private void editOverlays() {
		minecraft.gui.setScreen(new OverlayScreen(app, PlannerClient.hud(), true));
	}

	private void drawTopBar() {
		ui.fill(topBar.x + line(), topBar.y + line(), topBar.width - 2 * line(), topBar.height - line(), 0xF2141416);
		ui.fill(topBar.x + line(), topBar.y + topBar.height - line(), topBar.width - 2 * line(), line(), EDGE);
		int middle = topBar.y + topBar.height / 2;
		int size = ui.px(36);
		Rectangle backPlace = squareButton("back", topBar.x + ui.px(24), middle, size, !back.isEmpty(), this::back);
		arrow(backPlace, true, !back.isEmpty());
		Rectangle forwardPlace = squareButton("forward", backPlace.x + size + ui.px(8), middle, size, !forward.isEmpty(), this::forward);
		arrow(forwardPlace, false, !forward.isEmpty());

		int right = topBar.x + topBar.width - ui.px(24);
		Rectangle close = squareButton("close", right - size, middle, size, true, this::onClose);
		cross(close);
		Rectangle settings = squareButton("nav:settings", close.x - ui.px(8) - size, middle, size, true, () -> show(Page.SETTINGS));
		sliders(settings, page == Page.SETTINGS);

		int free = settings.x - forwardPlace.x - forwardPlace.width - ui.px(32);
		int w = Math.min(ui.px(560), free);
		int h = ui.px(40);
		int x = Math.max(forwardPlace.x + forwardPlace.width + ui.px(16), topBar.x + (topBar.width - w) / 2);
		Rectangle box = new Rectangle(x, middle - h / 2, w, h);
		ui.box(box.x, box.y, box.width, box.height, ui.px(10), SURFACE, page == Page.LIBRARY ? 0xFF5A3A24 : EDGE);
		magnifier(box.x + ui.px(20), middle);
		input(query.isEmpty() ? "Search items, recipes and IDs… or calculate 64 * 1.5k" : query, box.x + ui.px(42), middle, box.width - ui.px(56), 14, query.isEmpty(),
				field == null);
		if (calculation != null && field == null && over == null) over = () -> drawCalculation(box);
		next.add(new Control("search", box, () -> {
			allSelected = false;
			field = null;
			if (page != Page.LIBRARY) show(Page.LIBRARY);
		}));
	}

	/** The text of a search box, with its caret. */
	void input(String text, int x, int middle, int space, int size, boolean placeholder) {
		input(text, x, middle, space, size, placeholder, true);
	}

	/** The text of a box, with its caret if it takes what is typed. */
	void input(String text, int x, int middle, int space, int size, boolean placeholder, boolean focused) {
		boolean blink = focused && System.currentTimeMillis() / 530 % 2 == 0;
		if (placeholder) {
			ui.text(ui.cut(text, space, size, Weight.REGULAR), x, middle, size, Weight.REGULAR, MUTED);
			if (blink) ui.fill(x, middle - ui.px(9), line(), ui.px(18), TEXT);
			return;
		}
		String shown = ui.cut(text, space, size, Weight.REGULAR);
		int end = x + ui.textWidth(shown, size, Weight.REGULAR);
		if (focused && allSelected) ui.fill(x - ui.px(2), middle - ui.px(11), end - x + ui.px(4), ui.px(22), 0xFF6A4220);
		ui.text(shown, x, middle, size, Weight.REGULAR, TEXT);
		if (!(focused && allSelected) && blink) ui.fill(end + ui.px(1), middle - ui.px(9), line(), ui.px(18), TEXT);
	}

	private Rectangle squareButton(String name, int x, int middle, int size, boolean enabled, Runnable action) {
		Rectangle place = new Rectangle(x, middle - size / 2, size, size);
		boolean hover = enabled && over(place);
		ui.box(place.x, place.y, size, size, ui.px(9), Theme.mix(SURFACE, HOVER, motion.glow(name, hover, HOVER_TIME)), EDGE);
		next.add(new Control(name, place, enabled ? action : () -> {
		}));
		return place;
	}

	/** ← or →, drawn with lines like the desktop's icons. */
	private void arrow(Rectangle place, boolean left, boolean enabled) {
		int color = Theme.map(enabled ? TEXT : 0xFF5A5A60);
		int cx = (int) place.getCenterX();
		int cy = (int) place.getCenterY();
		int half = ui.px(7);
		int thick = Math.max(2, ui.px(2));
		Shapes shapes = new Shapes().fill(cx - half, cy - thick / 2, 2 * half, thick, color);
		for (int i = 0; i <= ui.px(6); i++) {
			int tipX = left ? cx - half + i : cx + half - i - thick;
			shapes.fill(tipX, cy - i - thick / 2, thick, thick, color).fill(tipX, cy + i - thick / 2, thick, thick, color);
		}
		ui.draw(shapes);
	}

	private void cross(Rectangle place) {
		int cx = (int) place.getCenterX();
		int cy = (int) place.getCenterY();
		int thick = Math.max(2, ui.px(2));
		int color = Theme.map(TEXT);
		Shapes shapes = new Shapes();
		for (int i = -ui.px(6); i <= ui.px(6); i++) {
			shapes.fill(cx + i - thick / 2, cy + i - thick / 2, thick, thick, color).fill(cx + i - thick / 2, cy - i - thick / 2, thick, thick, color);
		}
		ui.draw(shapes);
	}

	/** The desktop's settings icon: three sliders. */
	private void sliders(Rectangle place, boolean active) {
		int color = active ? ACCENT : TEXT;
		int cx = (int) place.getCenterX();
		int cy = (int) place.getCenterY();
		int half = ui.px(8);
		int thick = Math.max(1, ui.px(2));
		int[] knobs = {ui.px(3), -ui.px(3), ui.px(1)};
		for (int i = 0; i < 3; i++) {
			int y = cy + (i - 1) * ui.px(6);
			ui.fill(cx - half, y - thick / 2, 2 * half, thick, color);
			int knob = ui.px(6);
			ui.round(cx + knobs[i] - knob / 2, y - knob / 2, knob, knob, knob / 2, color);
			ui.round(cx + knobs[i] - knob / 2 + thick, y - knob / 2 + thick, knob - 2 * thick, knob - 2 * thick, knob / 2, SURFACE);
		}
	}

	private void magnifier(int cx, int cy) {
		int r = ui.px(6);
		int thick = Math.max(1, ui.px(2));
		ui.round(cx - r, cy - r - ui.px(1), 2 * r, 2 * r, r, MUTED);
		ui.round(cx - r + thick, cy - r - ui.px(1) + thick, 2 * r - 2 * thick, 2 * r - 2 * thick, r - thick, SURFACE);
		Shapes handle = new Shapes();
		for (int i = 0; i < ui.px(5); i++) handle.fill(cx + r - ui.px(2) + i, cy + r - ui.px(3) + i, thick, thick, Theme.map(MUTED));
		ui.draw(handle);
	}

	// ---- Pieces of pages ----

	/** The top of a page: a picture, a small line above the title, and the title. Returns where the title ends. */
	int header(int x, int y, int icon, String above, String title, int color) {
		int box = ui.px(50);
		int textX = x;
		if (icon >= 0) {
			ui.box(x, y, box, box, ui.px(10), SURFACE, EDGE);
			ui.icon(icon, x + ui.px(9), y + ui.px(9), ui.px(32));
			textX = x + box + ui.px(14);
		}
		ui.text(above, textX, y + ui.px(8), 11, Weight.MEDIUM, NAV);
		return ui.text(title, textX, y + ui.px(30), 28, Weight.BOLD, color);
	}

	/** A card of the desktop planner. The inside is measured first, so that the background can go behind it. */
	int card(int x, int y, int w, Body body) {
		int pad = ui.px(20);
		// A card in a card that is being measured is only measured.
		if (ui.dry) return body.draw(y + pad) + pad;
		List<Control> real = next;
		ui.dry = true;
		next = new ArrayList<>();
		int bottom = body.draw(y + pad);
		ui.dry = false;
		next = real;
		// Far out of sight, only the place counts.
		if (y > content.y + content.height + ui.px(200) || bottom + pad < content.y - ui.px(200)) return bottom + pad;
		double part = inCard ? 1 : entered(content.x, y);
		boolean outer = !inCard;
		inCard = true;
		if (part < 1) ui.layer(part, 0, ui.px(24) * (1 - part));
		ui.box(x, y, w, bottom - y + pad, ui.px(12), CARD, EDGE);
		int end = body.draw(y + pad) + pad;
		if (part < 1) ui.endLayer();
		if (outer) inCard = false;
		return end;
	}

	void cardTitle(String text, int x, int y) {
		ui.text(text, x, y + ui.px(11), 16, Weight.BOLD, TEXT);
	}

	/** A button of the desktop planner. Returns its place. */
	Rectangle button(String name, String text, int x, int middle, boolean main, boolean alignRight, Runnable action) {
		int w = ui.textWidth(text, 14, Weight.MEDIUM) + ui.px(28);
		int h = ui.px(40);
		Rectangle place = new Rectangle(alignRight ? x - w : x, middle - h / 2, w, h);
		if (main) ui.round(place.x, place.y, w, h, ui.px(9), glow(place, ACCENT, ACCENT_HOVER));
		else ui.box(place.x, place.y, w, h, ui.px(9), glow(place, SURFACE, HOVER), EDGE);
		ui.text(text, place.x + ui.px(14), middle, 14, Weight.MEDIUM, main ? ON_ACCENT : TEXT);
		next.add(new Control(name, place, action));
		return place;
	}

	/** The rarity in a small frame, like the recipe pages of the desktop planner. */
	int pill(String text, int x, int middle, int color) {
		int w = ui.textWidth(text, 10, Weight.BOLD) + ui.px(14);
		int h = ui.px(20);
		ui.box(x, middle - h / 2, w, h, ui.px(6), 0xFF1A1A1C, color & 0x00FFFFFF | 0x66000000);
		ui.text(text, x + ui.px(7), middle, 10, Weight.BOLD, color);
		return x + w;
	}

	/** A small grey label like Forge or Crafting. */
	int chip(String text, int x, int middle, boolean accent) {
		int w = ui.textWidth(text, 12, Weight.REGULAR) + ui.px(20);
		int h = ui.px(26);
		ui.box(x, middle - h / 2, w, h, ui.px(13), accent ? 0xFF2A1C12 : SURFACE, accent ? 0xFF6A4220 : EDGE);
		ui.text(text, x + ui.px(10), middle, 12, Weight.REGULAR, accent ? COUNT : LORE);
		return x + w;
	}

	private String tierOf(String recipeItem) {
		Library.Entry found = library.named(recipeItem);
		if (found != null && found.tier() != null) return found.tier();
		PlannerData.Item known = data.items().get(recipeItem);
		return known == null ? "COMMON" : known.tier();
	}

	private int nameColor(String recipeItem) {
		return Ui.libraryTier(tierOf(recipeItem));
	}

	static String number(double value) {
		return Library.number(value);
	}

	/** A tile of the library: icon, name and rarity. Returns its height. */
	private int tile(Library.Entry found, String text, int x, int y, int w, int h, Runnable action) {
		Rectangle place = new Rectangle(x, y, w, h);
		double part = entered(x, y);
		if (part < 1) ui.layer(part, 0, 0, 0.9 + 0.1 * part, place.getCenterX(), place.getCenterY());
		ui.box(x, y, w, h, ui.px(10), glow(place, SURFACE, HOVER), EDGE);
		ui.icon(found.icon(), x + ui.px(13), y + (h - ui.px(32)) / 2, ui.px(32));
		String tag = found.tag();
		int tagWidth = tag.isEmpty() ? 0 : ui.textWidth(tag, 10, Weight.BOLD) + ui.px(10);
		int space = w - ui.px(57) - ui.px(12) - tagWidth;
		List<String> lines = ui.wrap(text, space, 14, Weight.MEDIUM);
		if (lines.size() > 3) lines = List.of(lines.get(0), lines.get(1), ui.cut(lines.get(2) + " " + lines.get(3), space, 14, Weight.MEDIUM));
		int lineHeight = ui.px(19);
		int top = y + h / 2 - (lines.size() - 1) * lineHeight / 2;
		for (int i = 0; i < lines.size(); i++) ui.text(lines.get(i), x + ui.px(57), top + i * lineHeight, 14, Weight.MEDIUM, 0xFFF5F5F6);
		if (!tag.isEmpty()) ui.text(tag, x + w - ui.px(12) - tagWidth + ui.px(10), y + h / 2, 10, Weight.BOLD, Ui.libraryTier(found.tier()));
		if (part < 1) ui.endLayer();
		next.add(new Control("~tile:" + found.id(), place, action));
		return h;
	}

	/** How high a tile has to be for the name. */
	private int tileHeight(Library.Entry found, String text, int w) {
		String tag = found.tag();
		int tagWidth = tag.isEmpty() ? 0 : ui.textWidth(tag, 10, Weight.BOLD) + ui.px(10);
		int lines = Math.min(3, ui.wrap(text, w - ui.px(57) - ui.px(12) - tagWidth, 14, Weight.MEDIUM).size());
		return Math.max(ui.px(57), ui.px(18) + lines * ui.px(19));
	}

	/** Tiles in columns of at least 210 pixels, like the desktop's grid. Returns where they end. */
	private int grid(List<Library.Entry> entries, List<String> texts, int x, int y, int w) {
		int gap = ui.px(8);
		int columns = Math.max(1, (w + gap) / (ui.px(210) + gap));
		int tileWidth = (w - (columns - 1) * gap) / columns;
		for (int i = 0; i < entries.size(); i += columns) {
			int h = 0;
			for (int j = i; j < Math.min(entries.size(), i + columns); j++) h = Math.max(h, tileHeight(entries.get(j), texts.get(j), tileWidth));
			// Rows far out of sight are only counted.
			if (y + h >= content.y - ui.px(200) && y <= content.y + content.height + ui.px(200)) {
				for (int j = i; j < Math.min(entries.size(), i + columns); j++) {
					Library.Entry found = entries.get(j);
					tile(found, texts.get(j), x + (j - i) * (tileWidth + gap), y, tileWidth, h, () -> openEntry(found.id()));
				}
			}
			y += h + gap;
		}
		return y - gap;
	}

	private int grid(List<Library.Entry> entries, int x, int y, int w) {
		return grid(entries, entries.stream().map(Library.Entry::n).toList(), x, y, w);
	}

	int entryGrid(List<String> ids, int x, int y, int w) {
		List<Library.Entry> entries = new ArrayList<>();
		for (String id : ids) {
			Library.Entry found = library.get(id);
			if (found != null) entries.add(found);
		}
		return grid(entries, x, y, w);
	}

	// ---- Item library ----

	private int drawLibrary(int x, int y, int w) {
		header(x, y, library.navIcon("Item library"), "Library", "Item library", TITLE);
		y += ui.px(50) + ui.px(24);
		return card(x, y, w, top -> {
			int left = x + ui.px(20);
			int inner = w - ui.px(40);
			int h = ui.px(44);
			Rectangle box = new Rectangle(left, top, inner, h);
			ui.box(box.x, box.y, box.width, h, ui.px(9), SURFACE, EDGE);
			input(query.isEmpty() ? "Find an item or paste its ID" : query, left + ui.px(14), top + h / 2, inner - ui.px(28), 16, query.isEmpty());
			next.add(new Control("~library-search", box, () -> {
				allSelected = false;
				field = null;
			}));
			int at = top + h + ui.px(18);
			int half = (inner - ui.px(16)) / 2;
			filter("category", "Type", category, left, at, half);
			filter("rarity", "Rarity", rarity, left + half + ui.px(16), at, half);
			at += ui.px(62);
			ui.text(number(results.size()) + " results · names and internal IDs", left, at + ui.px(6), 12, Weight.REGULAR, MUTED);
			at += ui.px(22);
			if (results.isEmpty()) return at;
			List<Library.Entry> shown = results.subList(0, Math.min(limit, results.size()));
			at = grid(shown, left, at, inner);
			if (limit < results.size()) {
				at += ui.px(14);
				button("~more", "Show 40 more", left, at + ui.px(20), false, false, () -> limit += LIMIT);
				at += ui.px(40);
			}
			return at;
		});
	}

	/** One of the library's filters: a label and a box that opens its choices. */
	private void filter(String name, String label, String value, int x, int y, int w) {
		ui.text(label, x, y + ui.px(7), 13, Weight.REGULAR, MUTED);
		Rectangle box = new Rectangle(x, y + ui.px(18), w, ui.px(36));
		boolean open = name.equals(choosing);
		ui.box(box.x, box.y, w, box.height, ui.px(9), glow(box, SURFACE, HOVER), open ? ACCENT : EDGE);
		ui.text(value.isEmpty() ? "All" : value.replace('_', ' '), box.x + ui.px(10), (int) box.getCenterY(), 14, Weight.REGULAR, TEXT);
		ui.text("▾", box.x + w - ui.px(22), (int) box.getCenterY(), 14, Weight.REGULAR, MUTED);
		next.add(new Control("~filter:" + name, box, () -> {
			choosing = open ? null : name;
			choiceScroll = 0;
		}));
		if (open && !ui.dry) choicesPlace = box;
	}

	/** The open list of a filter, over everything else. */
	private void drawChoices() {
		if (choosing == null) return;
		List<String> values = new ArrayList<>();
		values.add("");
		values.addAll(choosing.equals("rarity") ? library.tiers() : library.categories());
		int row = ui.px(30);
		int room = content.y + content.height - choicesPlace.y - choicesPlace.height - ui.px(8);
		int h = Math.min(values.size() * row + ui.px(8), Math.max(row * 4, room));
		Rectangle box = new Rectangle(choicesPlace.x, choicesPlace.y + choicesPlace.height + ui.px(4), choicesPlace.width, h);
		ui.box(box.x, box.y, box.width, box.height, ui.px(9), 0xFF1C1C1F, EDGE);
		int max = Math.max(0, values.size() * row + ui.px(8) - h);
		choiceScroll = Math.clamp(choiceScroll, 0, max);
		ui.scissor(box.x, box.y + line(), box.width, box.height - 2 * line());
		String current = choosing.equals("rarity") ? rarity : category;
		for (int i = 0; i < values.size(); i++) {
			int y = box.y + ui.px(4) + i * row - (int) choiceScroll;
			if (y + row < box.y || y > box.y + box.height) continue;
			Rectangle place = new Rectangle(box.x + ui.px(4), y, box.width - ui.px(8), row);
			String value = values.get(i);
			boolean hover = place.contains(mouseX, mouseY) && box.contains(mouseX, mouseY);
			if (hover || value.equals(current)) ui.round(place.x, place.y, place.width, row, ui.px(6), value.equals(current) ? SELECTED : HOVER);
			ui.text(value.isEmpty() ? "All" : value.replace('_', ' '), place.x + ui.px(8), y + row / 2, 14, Weight.REGULAR, TEXT);
			if (box.contains(place.getCenterX(), place.getCenterY())) {
				String filter = choosing;
				popup.add(new Control("choice:" + value, place, () -> {
					if (filter.equals("rarity")) rarity = value;
					else category = value;
					choosing = null;
					limit = LIMIT;
					updateResults();
				}));
			}
		}
		ui.endScissor();
		popup.add(new Control("choices", box, () -> {
		}));
	}

	// ---- The details of a library item ----

	private int drawDetail(int x, int y, int w) {
		Library.Entry found = library.get(entry);
		if (found == null) return y;
		int end = header(x, y, found.icon(), "Item library", found.n(), TITLE);
		int middle = y + ui.px(30);
		int after = end + ui.px(16);
		if (!found.tag().isEmpty()) after = ui.text(found.tag(), after, middle, 10, Weight.BOLD, Ui.libraryTier(found.tier())) + ui.px(16);
		boolean saved = app.isSaved(found.id());
		Rectangle save = button("~save", saved ? "◆  Saved" : "◇  Save item", after, middle, false, false, () -> app.setSaved(found.id(), !saved));
		if (!"MOB".equals(found.cat()) && !"NPC".equals(found.cat())) {
			boolean tracked = app.values().isTracked(found.id());
			save = button("~track", tracked ? "✓ Value tracked" : "Track value", save.x + save.width + ui.px(8), middle, false, false, () -> app.values().toggle(found.id()));
		}
		y += ui.px(50);
		Market.Search search = PlannerClient.market().search(found);
		if (search != null) {
			// Below the title if its name is too long for one more button next to it.
			int next = save.x + save.width + ui.px(8);
			boolean fits = next + marketWidth(search) <= x + w;
			if (!fits) y += ui.px(14) + ui.px(40);
			marketButton(search, fits ? next : x, fits ? middle : y - ui.px(20));
		}
		y += ui.px(24);

		int gap = ui.px(16);
		int left = Math.min(ui.px(360), w / 2);
		int detailsEnd = card(x, y, left, top -> drawDetails(found, x + ui.px(20), top, left - ui.px(40)));
		int mainX = x + left + gap;
		int mainW = w - left - gap;
		int inner = mainW - ui.px(40);
		int at = y;
		List<Library.Entry> rarities = library.rarities(found.id());
		if (rarities.size() > 1) {
			at = card(mainX, at, mainW, top -> {
				cardTitle("Rarities", mainX + ui.px(20), top);
				return grid(rarities, mainX + ui.px(20), top + ui.px(36), inner);
			}) + gap;
		}
		if (!found.offers().isEmpty()) {
			at = card(mainX, at, mainW, top -> {
				cardTitle("Shop inventory", mainX + ui.px(20), top);
				ui.text("Select an item for prices and ingredients.", mainX + ui.px(20), top + ui.px(36), 12, Weight.REGULAR, MUTED);
				return entryGrid(new ArrayList<>(new LinkedHashSet<>(found.offers())), mainX + ui.px(20), top + ui.px(54), inner);
			}) + gap;
		}
		if (!found.loot().isEmpty()) {
			at = card(mainX, at, mainW, top -> {
				cardTitle("Recorded drops", mainX + ui.px(20), top);
				int row = top + ui.px(36);
				int tileWidth = Math.min(ui.px(320), inner);
				for (JsonElement drop : found.loot()) {
					JsonArray pair = drop.getAsJsonArray();
					String chance = text(pair, 1);
					int bottom = smallItem(text(pair, 0), 0, mainX + ui.px(20), row, tileWidth);
					if (!chance.isEmpty()) ui.text(chance, mainX + ui.px(20) + tileWidth + ui.px(12), row + ui.px(29), 12, Weight.REGULAR, MUTED);
					row = bottom;
				}
				return row - ui.px(6);
			}) + gap;
		}
		boolean person = "MOB".equals(found.cat()) || "NPC".equals(found.cat());
		if (!person || !found.routes().isEmpty()) {
			at = card(mainX, at, mainW, top -> drawRoutes(found, mainX + ui.px(20), top, inner)) + gap;
		}
		if (!found.use().isEmpty()) {
			List<String> uses = new ArrayList<>(found.use());
			uses.sort(Comparator.comparingInt(library::placeOf));
			at = card(mainX, at, mainW, top -> {
				cardTitle("Used in", mainX + ui.px(20), top);
				return entryGrid(uses, mainX + ui.px(20), top + ui.px(36), inner);
			}) + gap;
		}
		return petCard(PlannerClient.pages().petOf(found.id()), x, Math.max(detailsEnd, at - gap), w);
	}

	private static String marketText(Market.Search search) {
		return "Open in " + search.place().label;
	}

	private int marketWidth(Market.Search search) {
		return ui.textWidth(marketText(search), 14, Weight.MEDIUM) + ui.px(28);
	}

	/** Searches for the item in the Bazaar or the Auction House of the game, which opens in place of the planner. */
	void marketButton(Market.Search search, int x, int middle) {
		Rectangle place = button("~market", marketText(search), x, middle, false, false, () -> {
			var connection = minecraft.getConnection();
			onClose();
			if (connection != null) connection.sendCommand(search.command());
		});
		if (overContent(place)) tooltip = "/" + search.command() + " · needs a Booster Cookie";
	}

	/** Kat's prices and the stats of every rarity under the page of a pet. Nothing for other items. */
	private int petCard(Pages.Pet pet, int x, int y, int w) {
		return pet == null ? y : extraPage.petCard(pet, x, y + ui.px(16), w);
	}

	private int drawDetails(Library.Entry found, int x, int y, int w) {
		cardTitle("Details", x, y);
		y += ui.px(34);
		ui.text("ID · " + found.id(), x, y + ui.px(6), 12, Weight.REGULAR, MUTED);
		y += ui.px(18);
		if (found.id().endsWith("_NPC") && found.offers().isEmpty() && found.l().isEmpty()) {
			ui.text("No shop offers are listed for this NPC.", x, y + ui.px(6), 12, Weight.REGULAR, MUTED);
			y += ui.px(18);
		}
		if (found.cat() != null) {
			ui.text(Library.label(found.cat()), x, y + ui.px(6), 12, Weight.REGULAR, MUTED);
			y += ui.px(18);
		}
		if (!found.l().isEmpty()) {
			y += ui.px(8);
			int height = ui.px(22);
			for (String text : found.l()) {
				for (String part : ui.wrap(text, w, 13, Weight.REGULAR)) {
					ui.text(part, x, y + height / 2, 13, Weight.REGULAR, LORE);
					y += height;
				}
			}
		}
		if (found.hint() != null) {
			y += ui.px(4);
			for (String part : ui.wrap(found.hint(), w, 12, Weight.REGULAR)) {
				ui.text(part, x, y + ui.px(8), 12, Weight.REGULAR, MUTED);
				y += ui.px(17);
			}
		}
		if (data.items().containsKey(found.n())) {
			y += ui.px(14);
			button("~planner", "Planner details  →  " + ui.cut(found.n(), w - ui.px(190), 14, Weight.MEDIUM), x, y + ui.px(20), false, false,
					() -> openItem(found.n()));
			y += ui.px(42);
		}
		for (JsonArray fold : found.folds()) {
			y += ui.px(8);
			y = fold(found.id() + "/" + fold.get(0).getAsString(), fold.get(0).getAsString(), fold.get(1), x, y, w);
		}
		return y;
	}

	/** A section of the details that opens with a click: a table for objects, else the text of the value. */
	int fold(String key, String title, JsonElement value, int x, int y, int w) {
		boolean open = openFolds.contains(key);
		int h = ui.px(48);
		Rectangle head = new Rectangle(x, y, w, h);
		if (!open) {
			ui.box(x, y, w, h, ui.px(10), glow(head, SURFACE, HOVER), EDGE);
			ui.text(title, x + ui.px(12), y + h / 2, 14, Weight.MEDIUM, TEXT);
			ui.text("▾", x + w - ui.px(24), y + h / 2, 14, Weight.REGULAR, MUTED);
			next.add(new Control("~fold:" + title, head, () -> openFolds.add(key)));
			return y + h;
		}
		int pad = ui.px(12);
		int half = (w - 2 * pad) / 2;
		List<List<List<String>>> rows = new ArrayList<>();
		List<String> paragraph = null;
		int bodyHeight = pad;
		if (value.isJsonObject()) {
			Map<String, String> table = new LinkedHashMap<>();
			table.put("Property", "Value");
			table.putAll(Library.rows(value));
			for (var row : table.entrySet()) {
				List<List<String>> cells = List.of(ui.wrap(row.getKey(), half - ui.px(8), 13, Weight.REGULAR), ui.wrap(row.getValue(), half - ui.px(8), 13, Weight.REGULAR));
				rows.add(cells);
				bodyHeight += Math.max(cells.get(0).size(), cells.get(1).size()) * ui.px(19) + ui.px(10);
			}
		} else {
			paragraph = ui.wrap(Library.pretty(value), w - 2 * pad, 13, Weight.REGULAR);
			bodyHeight += paragraph.size() * ui.px(20);
		}
		ui.box(x, y, w, h + bodyHeight, ui.px(10), SURFACE, EDGE);
		ui.text(title, x + ui.px(12), y + h / 2, 14, Weight.MEDIUM, TEXT);
		ui.text("▴", x + w - ui.px(24), y + h / 2, 14, Weight.REGULAR, MUTED);
		next.add(new Control("~fold:" + title, head, () -> openFolds.remove(key)));
		int at = y + h;
		if (paragraph != null) {
			for (String part : paragraph) {
				ui.text(part, x + pad, at + ui.px(10), 13, Weight.REGULAR, LORE);
				at += ui.px(20);
			}
		} else {
			for (int i = 0; i < rows.size(); i++) {
				List<List<String>> cells = rows.get(i);
				ui.fill(x + pad, at, w - 2 * pad, line(), EDGE);
				for (int c = 0; c < 2; c++) {
					for (int l = 0; l < cells.get(c).size(); l++) {
						ui.text(cells.get(c).get(l), x + pad + c * half, at + ui.px(14) + l * ui.px(19), 13, i == 0 ? Weight.MEDIUM : Weight.REGULAR, i == 0 ? MUTED : LORE);
					}
				}
				at += Math.max(cells.get(0).size(), cells.get(1).size()) * ui.px(19) + ui.px(10);
			}
		}
		return y + h + bodyHeight;
	}

	private int drawRoutes(Library.Entry found, int x, int y, int w) {
		cardTitle("How to obtain", x, y);
		y += ui.px(36);
		if (found.rift() != null) {
			for (String part : ui.wrap(found.rift(), w, 14, Weight.REGULAR)) {
				ui.text(part, x, y + ui.px(10), 14, Weight.REGULAR, LORE);
				y += ui.px(21);
			}
			y += ui.px(8);
		} else if (found.routes().isEmpty()) {
			for (String part : ui.wrap("No structured recipe, shop or drop is recorded for this ID. Check the item notes above.", w, 12, Weight.REGULAR)) {
				ui.text(part, x, y + ui.px(8), 12, Weight.REGULAR, MUTED);
				y += ui.px(17);
			}
		}
		for (JsonElement element : found.routes()) y = route(element.getAsJsonArray(), x, y, w) + ui.px(12);
		return y - ui.px(12);
	}

	private static String text(JsonArray array, int index) {
		return index < array.size() && array.get(index).isJsonPrimitive() ? array.get(index).getAsString() : "";
	}

	private static double value(JsonArray array, int index) {
		return index < array.size() && array.get(index).isJsonPrimitive() && array.get(index).getAsJsonPrimitive().isNumber() ? array.get(index).getAsDouble() : 0;
	}

	/** One way to get the item, in a box of its own. */
	private int route(JsonArray route, int x, int y, int w) {
		int pad = ui.px(16);
		List<Control> real = next;
		boolean wasDry = ui.dry;
		ui.dry = true;
		next = new ArrayList<>();
		int bottom = routeBody(route, x + pad, y + pad, w - 2 * pad);
		ui.dry = wasDry;
		next = real;
		ui.box(x, y, w, bottom - y + pad, ui.px(12), SURFACE, EDGE);
		return routeBody(route, x + pad, y + pad, w - 2 * pad) + pad;
	}

	private int routeBody(JsonArray route, int x, int y, int w) {
		String type = text(route, 0);
		if (type.equals("Drop")) {
			ui.text(text(route, 1), x, y + ui.px(9), 14, Weight.BOLD, TEXT);
			List<String> parts = new ArrayList<>();
			parts.add(text(route, 2).isEmpty() ? "Chance unknown" : text(route, 2));
			if (value(route, 3) > 1) parts.add("× " + number(value(route, 3)));
			if (route.size() > 4 && !route.get(4).isJsonNull()) {
				String extra = Library.pretty(route.get(4));
				if (!extra.isEmpty()) parts.add(extra);
			}
			ui.text(ui.cut(String.join(" · ", parts), w, 12, Weight.REGULAR), x, y + ui.px(30), 12, Weight.REGULAR, MUTED);
			return y + ui.px(40);
		}
		boolean craft = type.equals("crafting");
		boolean shop = type.equals("Shop");
		boolean kat = type.equals("Kat");
		String title = shop ? text(route, 1) + " · × " + number(value(route, 3))
				: kat ? "Kat · " + number(value(route, 1)) + " coins" : (craft ? "Crafting table" : "Forge") + " · × " + number(value(route, 1));
		ui.text(title, x, y + ui.px(9), 14, Weight.BOLD, TEXT);
		y += ui.px(24);
		if (!shop && value(route, 3) > 0) {
			ui.text(number(value(route, 3) / 3600) + " h · base time", x, y + ui.px(6), 12, Weight.REGULAR, MUTED);
			y += ui.px(18);
		}
		y += ui.px(8);
		JsonArray slots = route.size() > 2 && route.get(2).isJsonArray() ? route.get(2).getAsJsonArray() : new JsonArray();
		Map<String, Double> totals = new LinkedHashMap<>();
		for (JsonElement slot : slots) {
			if (slot.isJsonArray()) totals.merge(slot.getAsJsonArray().get(0).getAsString(), value(slot.getAsJsonArray(), 1), Double::sum);
		}
		int listX = x;
		int gridBottom = y;
		if (craft) {
			int slot = ui.px(57);
			int gap = ui.px(4);
			for (int i = 0; i < slots.size() && i < 9; i++) {
				int sx = x + i % 3 * (slot + gap);
				int sy = y + i / 3 * (slot + gap);
				Rectangle place = new Rectangle(sx, sy, slot, slot);
				JsonElement pair = slots.get(i);
				if (!pair.isJsonArray()) {
					ui.box(sx, sy, slot, slot, ui.px(8), DEEP, EDGE);
					continue;
				}
				String id = pair.getAsJsonArray().get(0).getAsString();
				Library.Entry found = library.get(id);
				ui.box(sx, sy, slot, slot, ui.px(8), overContent(place) ? HOVER : DEEP, EDGE);
				if (found != null) ui.icon(found.icon(), sx + (slot - ui.px(32)) / 2, sy + (slot - ui.px(32)) / 2, ui.px(32));
				String count = number(value(pair.getAsJsonArray(), 1));
				ui.text(count, sx + slot - ui.px(6) - ui.textWidth(count, 16, Weight.BOLD), sy + slot - ui.px(13), 16, Weight.BOLD, TEXT);
				if (overContent(place)) tooltip = (found == null ? id : found.n()) + " × " + count;
				if (found != null) next.add(new Control("~route-slot:" + i, place, () -> openEntry(found.id())));
			}
			gridBottom = y + 3 * slot + 2 * gap;
			listX = x + 3 * slot + 2 * gap + ui.px(24);
		}
		int listW = x + w - listX;
		int gap = ui.px(8);
		int columns = Math.max(1, (listW + gap) / (ui.px(210) + gap));
		int tileWidth = (listW - (columns - 1) * gap) / columns;
		int rows = Math.ceilDiv(totals.size(), columns);
		int tileHeight = ui.px(58);
		int listY = craft ? y + Math.max(0, (gridBottom - y - rows * (tileHeight + gap) + gap) / 2) : y;
		int i = 0;
		for (var total : totals.entrySet()) {
			Library.Entry found = library.get(total.getKey());
			int tx = listX + i % columns * (tileWidth + gap);
			int ty = listY + i / columns * (tileHeight + gap);
			if (found != null) {
				tile(found, number(total.getValue()) + " × " + found.n(), tx, ty, tileWidth, tileHeight, () -> openEntry(found.id()));
			} else {
				ui.text(number(total.getValue()) + " × " + Library.label(total.getKey()), tx, ty + tileHeight / 2, 12, Weight.REGULAR, MUTED);
			}
			i++;
		}
		int listBottom = totals.isEmpty() ? listY : listY + rows * (tileHeight + gap) - gap;
		return Math.max(gridBottom, listBottom);
	}

	/** A tile with an icon and a name that opens the item's details. Returns where the next one goes. */
	private int smallItem(String id, double count, int x, int y, int w) {
		Library.Entry found = library.get(id);
		if (found == null) {
			ui.text((count > 0 ? number(count) + " × " : "") + Library.label(id), x, y + ui.px(10), 12, Weight.REGULAR, MUTED);
			return y + ui.px(24);
		}
		return y + tile(found, (count > 0 ? number(count) + " × " : "") + found.n(), x, y, w, ui.px(58), () -> openEntry(found.id())) + ui.px(6);
	}

	// ---- The recipe of an item ----

	private int drawItem(int x, int y, int w) {
		PlannerData.Item found = data.items().get(item);
		if (found == null) return y;
		Library.Entry reference = library.named(item);
		int icon = found.icon() >= 0 ? found.icon() : reference == null ? -1 : reference.icon();
		int end = header(x, y, icon, "Recipes", item, nameColor(item));
		int middle = y + ui.px(30);
		end = pill(tierOf(item).replace('_', ' '), end + ui.px(14), middle, nameColor(item)) + ui.px(10);
		boolean pinned = app.pinned(item);
		String name = item;
		Rectangle pin = new Rectangle(end, middle - ui.px(16), ui.px(32), ui.px(32));
		ui.box(pin.x, pin.y, pin.width, pin.height, ui.px(8), pinned ? SELECTED : glow(pin, SURFACE, HOVER), pinned ? ACCENT : EDGE);
		ui.text(pinned ? "◆" : "◇", pin.x + pin.width / 2 - ui.textWidth("◆", 14, Weight.MEDIUM) / 2, middle, 14, Weight.MEDIUM, pinned ? ACCENT : TEXT);
		next.add(new Control("~pin", pin, () -> app.pin(name, !pinned)));
		if (overContent(pin)) tooltip = pinned ? "Unpin" : "Pin, to see what it still takes while playing";
		y += ui.px(62);

		List<PlannerData.Recipe> recipes = found.recipes();
		PlannerData.Recipe main = data.recipe(item);
		int chipX = x;
		int chips = y + ui.px(13);
		if (!recipes.isEmpty()) {
			recipe = Math.floorMod(recipe, recipes.size());
			PlannerData.Recipe shown = recipes.get(recipe);
			chipX = chip(shown.label(), chipX, chips, false) + ui.px(8);
			if (shown.requires() != null && !shown.requires().isEmpty()) chipX = chip(shown.requires(), chipX, chips, false) + ui.px(8);
			if (shown.forge()) chip("Forge Time: " + duration(shown.seconds()), chipX, chips, true);
		} else {
			chip("Not made from other items", chipX, chips, false);
		}
		y += ui.px(26) + ui.px(14);
		Market.Search search = null;
		for (String id : found.ids()) if (search == null) search = PlannerClient.market().search(library.get(id));
		if (search == null) search = PlannerClient.market().searchName(item);
		if (reference != null || search != null) {
			int buttonX = x;
			if (reference != null) {
				Rectangle view = button("~reference", "View item in the library", x, y + ui.px(20), false, false, () -> openEntry(reference.id()));
				buttonX = view.x + view.width + ui.px(8);
			}
			if (search != null) marketButton(search, buttonX, y + ui.px(20));
			y += ui.px(40) + ui.px(24);
		}

		int gap = ui.px(16);
		int right = Math.min(ui.px(320), w / 3);
		int leftW = w - right - gap;
		int rightX = x + leftW + gap;
		int recipeEnd = card(x, y, leftW, top -> drawRecipe(recipes, x + ui.px(20), top, leftW - ui.px(40)));
		Materials.Plan plan = main == null ? null : Materials.plan(data, item, 1, owned());
		int progressEnd = card(rightX, y, right, top -> drawProgress(plan, rightX + ui.px(20), top, right - ui.px(40)));
		y = Math.max(recipeEnd, progressEnd) + gap;
		Pages.Pet pet = PlannerClient.pages().petNamed(item);
		if (plan == null) return petCard(pet, x, y - gap, w);
		int top = y;
		int treeEnd = card(x, top, leftW, at -> drawTree(plan, x + ui.px(20), at, leftW - ui.px(40)));
		int totalEnd = card(rightX, top, right, at -> drawTotals(plan, rightX + ui.px(20), at, right - ui.px(40)));
		return petCard(pet, x, Math.max(treeEnd, totalEnd), w);
	}

	private int drawRecipe(List<PlannerData.Recipe> recipes, int x, int y, int w) {
		if (recipes.isEmpty()) {
			cardTitle("Recipe", x, y);
			ui.text("There is no recipe for it.", x, y + ui.px(40), 14, Weight.REGULAR, MUTED);
			return y + ui.px(54);
		}
		PlannerData.Recipe shown = recipes.get(recipe);
		String title = (shown.forge() ? "The Forge · " : shown.listed() ? shown.label() + " · " : "Crafting recipe · ") + shown.count() + " × " + item;
		cardTitle(ui.cut(title, w - (recipes.size() > 1 ? ui.px(150) : 0), 16, Weight.BOLD), x, y);
		if (recipes.size() > 1) {
			int middle = y + ui.px(11);
			Rectangle nextButton = button("~recipe-next", "›", x + w, middle, false, true, () -> recipe++);
			String of = (recipe + 1) + " of " + recipes.size();
			int textX = nextButton.x - ui.px(8) - ui.textWidth(of, 13, Weight.REGULAR);
			ui.text(of, textX, middle, 13, Weight.REGULAR, MUTED);
			button("~recipe-prev", "‹", textX - ui.px(8), middle, false, true, () -> recipe--);
		}
		y += ui.px(38);
		int panelEnd = gamePanel(shown, x, y);
		int listX = x + ui.px(272);
		int listW = w - ui.px(272);
		int listEnd = y;
		if (listW > ui.px(160)) {
			ui.text("Ingredients · total per recipe", listX, y + ui.px(8), 12, Weight.REGULAR, MUTED);
			int at = y + ui.px(20);
			int i = 0;
			for (var ingredient : shown.ingredients().entrySet()) {
				String name = ingredient.getKey();
				Rectangle place = new Rectangle(listX, at, listW - ui.px(26), ui.px(36));
				if (overContent(place)) ui.round(place.x - ui.px(6), place.y, place.width + ui.px(6), place.height, ui.px(8), 0xFF1F1F22);
				if (i > 0) ui.fill(listX, at, listW, line(), EDGE);
				ui.icon(data, name, listX, at + ui.px(8), ui.px(20));
				int end = ui.text(ui.cut(name, listW - ui.px(170), 14, Weight.MEDIUM), listX + ui.px(32), at + ui.px(18), 14, Weight.MEDIUM, nameColor(name));
				pill(tierOf(name).replace('_', ' '), end + ui.px(8), at + ui.px(18), nameColor(name));
				String count = "× " + number(ingredient.getValue());
				ui.text(count, listX + listW - ui.px(34) - ui.textWidth(count, 14, Weight.BOLD), at + ui.px(18), 14, Weight.BOLD, TEXT);
				boolean pinned = app.pinned(name);
				ui.text(pinned ? "◆" : "◇", listX + listW - ui.px(16), at + ui.px(18), 13, Weight.MEDIUM, pinned ? ACCENT : MUTED);
				Rectangle pin = new Rectangle(listX + listW - ui.px(24), at, ui.px(24), ui.px(36));
				next.add(new Control("~pin-ingredient:" + name, pin, () -> app.pin(name, !pinned)));
				next.add(new Control("~ingredient:" + name, place, () -> openItem(name)));
				at += ui.px(36);
				i++;
			}
			listEnd = at;
		}
		y = Math.max(panelEnd, listEnd) + ui.px(14);
		List<String> notes = new ArrayList<>();
		if (shown.requires() != null && !shown.requires().isEmpty()) notes.add("Requires: " + shown.requires());
		if (shown.forge()) notes.add("Base forge time · " + duration(shown.seconds()));
		if (!notes.isEmpty()) {
			ui.text(ui.cut(String.join(" / ", notes), w, 12, Weight.REGULAR), x, y + ui.px(6), 12, Weight.REGULAR, MUTED);
			y += ui.px(18);
		}
		if (shown.note() != null && !shown.note().isEmpty()) y = kit.small(shown.note(), x, y + ui.px(4), w);
		return y;
	}

	/** The crafting table or the Forge, drawn like the game's own, as the desktop planner does. */
	private int gamePanel(PlannerData.Recipe shown, int x, int y) {
		int slot = ui.px(40);
		int edge = Math.max(2, ui.px(3));
		int pad = ui.px(10);
		int label = ui.px(26);
		int w = ui.px(252);
		int forgeRows = Math.max(1, Math.ceilDiv(shown.ingredients().size(), 3));
		int rows = shown.listed() ? forgeRows : 3;
		int h = pad + label + rows * slot + pad;
		ui.fill(x, y, w, h, 0xFF000000);
		ui.fill(x + edge / 2, y + edge / 2, w - edge, h - edge, 0xFFFFFFFF);
		ui.fill(x + edge, y + edge, w - edge - edge / 2, h - edge - edge / 2, 0xFF555555);
		ui.fill(x + edge, y + edge, w - 2 * edge, h - 2 * edge, 0xFFC6C6C6);
		ui.gameText(shown.forge() ? "Forge inputs" : shown.listed() ? shown.label() : "Crafting", x + pad, y + pad, ui.px(14), 0xFF404040, false);
		int top = y + pad + label;
		List<String> slots;
		List<Integer> counts;
		if (shown.listed()) {
			slots = new ArrayList<>(shown.ingredients().keySet());
			counts = new ArrayList<>(shown.ingredients().values());
		} else {
			slots = shown.slots();
			counts = shown.counts();
		}
		int columns = shown.listed() ? Math.min(3, Math.max(1, slots.size())) : 3;
		int cells = shown.listed() ? slots.size() : 9;
		for (int i = 0; i < cells; i++) {
			String ingredient = i < slots.size() ? slots.get(i) : null;
			int count = i < counts.size() ? counts.get(i) : 0;
			gameSlot("~slot:" + i, ingredient, count, x + pad + i % columns * slot, top + i / columns * slot, slot);
		}
		int arrowX = x + pad + columns * slot + ui.px(10);
		int arrowY = top + rows * slot / 2;
		int arrowW = ui.px(30);
		int thick = ui.px(8);
		ui.fill(arrowX, arrowY - thick / 2, arrowW - ui.px(10), thick, 0xFF8B8B8B);
		for (int i = 0; i < ui.px(12); i++) ui.fill(arrowX + arrowW - ui.px(12) + i, arrowY - ui.px(12) + i, 1, 2 * (ui.px(12) - i), 0xFF8B8B8B);
		int result = ui.px(48);
		gameSlot("~slot:result", item, shown.count(), arrowX + arrowW + ui.px(10), arrowY - result / 2, result);
		return y + h;
	}

	private void gameSlot(String name, String ingredient, long count, int x, int y, int size) {
		int edge = Math.max(1, ui.px(2));
		ui.fill(x, y, size, size, 0xFF373737);
		ui.fill(x + edge, y + edge, size - edge, size - edge, 0xFFFFFFFF);
		ui.fill(x + edge, y + edge, size - 2 * edge, size - 2 * edge, 0xFF8B8B8B);
		if (ingredient == null) return;
		Rectangle place = new Rectangle(x, y, size, size);
		if (overContent(place)) ui.fill(x + edge, y + edge, size - 2 * edge, size - 2 * edge, 0xFFA3A3A3);
		int icon = size - 2 * edge - ui.px(6);
		ui.icon(data, ingredient, x + (size - icon) / 2, y + (size - icon) / 2, icon);
		if (count > 1) {
			String text = count >= 10_000 ? count / 1000 + "k" : Long.toString(count);
			int textSize = ui.px(14);
			ui.gameText(text, x + size - edge - ui.px(1) - ui.gameTextWidth(text, textSize), y + size - edge - ui.px(15), textSize, 0xFFFFFFFF, true);
		}
		if (overContent(place)) tooltip = ingredient + (count > 1 ? " × " + number(count) : "");
		next.add(new Control(name, place, () -> openItem(ingredient)));
	}

	private int drawProgress(Materials.Plan plan, int x, int y, int w) {
		int middle = y + ui.px(11);
		ui.text("Progress", x, middle, 16, Weight.BOLD, TEXT);
		int types = plan == null ? 0 : plan.totals().size();
		int carried = plan == null ? 0 : (int) plan.totals().keySet().stream().filter(name -> !plan.missing().containsKey(name)).count();
		double share = types == 0 ? 1 : (double) carried / types;
		String percent = Math.round(share * 100) + " %";
		ui.text(percent, x + w - ui.textWidth(percent, 20, Weight.BOLD), middle, 20, Weight.BOLD, TEXT);
		y += ui.px(34);
		int h = ui.px(8);
		ui.round(x, y, w, h, h / 2, 0xFF2A2A2F);
		if (share > 0) ui.round(x, y, Math.max(h, (int) (w * share * ui.filled)), h, h / 2, share >= 1 ? DONE : ACCENT);
		y += h + ui.px(14);
		ui.text(plan == null ? "Not made from other items." : carried + " of " + types + " material types carried", x, y + ui.px(6), 12, Weight.REGULAR, MUTED);
		y += ui.px(24);
		if (plan != null) {
			boolean pinned = app.pinned(item);
			String name = item;
			Rectangle pin = new Rectangle(x, y, w, ui.px(40));
			boolean hover = overContent(pin);
			if (pinned) ui.box(pin.x, pin.y, pin.width, pin.height, ui.px(9), hover ? HOVER : SURFACE, EDGE);
			else ui.round(pin.x, pin.y, pin.width, pin.height, ui.px(9), hover ? ACCENT_HOVER : ACCENT);
			String text = pinned ? "Pinned · shown while playing" : "Pin to follow it while playing";
			ui.text(text, pin.x + pin.width / 2 - ui.textWidth(text, 14, Weight.MEDIUM) / 2, pin.y + pin.height / 2, 14, Weight.MEDIUM, pinned ? TEXT : ON_ACCENT);
			next.add(new Control("~progress-pin", pin, () -> app.pin(name, !pinned)));
			y += ui.px(52);
		}
		for (String part : ui.wrap("Counts what you carry in your inventory. Saved locally, and shared with the desktop planner on this computer.", w, 12, Weight.REGULAR)) {
			ui.text(part, x, y + ui.px(6), 12, Weight.REGULAR, MUTED);
			y += ui.px(17);
		}
		return y;
	}

	private int drawTree(Materials.Plan plan, int x, int y, int w) {
		cardTitle("Crafting tree", x, y);
		ui.text("Everything it is made from. Quantities are already multiplied.", x, y + ui.px(32), 12, Weight.REGULAR, MUTED);
		y += ui.px(50);
		List<Row> rows = new ArrayList<>();
		flatten(plan.root(), 0, rows);
		int row = ui.px(46);
		for (Row line : rows.subList(1, rows.size())) {
			Materials.Node node = line.node;
			int indent = (line.depth - 1) * ui.px(22);
			Rectangle place = new Rectangle(x, y, w, row);
			if (overContent(place)) ui.round(x - ui.px(6), y, w + ui.px(12), row, ui.px(8), 0xFF1F1F22);
			if (line.depth > 1) ui.fill(x + indent - ui.px(12), y, line(), row, EDGE);
			checkbox(x + indent, y + row / 2, node.done());
			ui.icon(data, node.name(), x + indent + ui.px(28), y + (row - ui.px(24)) / 2, ui.px(24));
			String name = node.name();
			int end = ui.text(ui.cut(name, w - indent - ui.px(200), 14, Weight.MEDIUM), x + indent + ui.px(62), y + ui.px(16), 14, Weight.MEDIUM, nameColor(name));
			pill(tierOf(name).replace('_', ' '), end + ui.px(8), y + ui.px(16), nameColor(name));
			PlannerData.Recipe made = data.recipe(name);
			String under = node.have() > 0 ? number(Math.min(node.have(), node.need())) + " carried"
					: made == null ? "" : made.forge() ? "Forge Time: " + duration(made.seconds()) : "Crafted";
			if (!under.isEmpty()) ui.text(under, x + indent + ui.px(62), y + ui.px(33), 12, Weight.REGULAR, node.have() > 0 ? DONE : MUTED);
			String count = number(node.need()) + " ×";
			ui.text(count, x + w - ui.textWidth(count, 14, Weight.BOLD), y + row / 2, 14, Weight.BOLD, node.done() ? DONE : COUNT);
			next.add(new Control("~tree:" + name, place, () -> openItem(name)));
			y += row;
		}
		return y;
	}

	void checkbox(int x, int middle, boolean on) {
		int size = ui.px(18);
		ui.box(x, middle - size / 2, size, size, ui.px(4), on ? DONE : DEEP, on ? DONE : 0xFF4A4A50);
		if (on) ui.text("✓", x + ui.px(3), middle, 13, Weight.BOLD, 0xFF0F2414);
	}

	private int drawTotals(Materials.Plan plan, int x, int y, int w) {
		cardTitle("Total materials", x, y);
		boolean all = plan.missing().isEmpty();
		ui.text(all ? "You carry everything for it." : "Still to get, counting what you carry.", x, y + ui.px(32), 12, Weight.REGULAR, all ? DONE : MUTED);
		y += ui.px(50);
		int row = ui.px(42);
		for (var total : plan.totals().entrySet()) {
			String name = total.getKey();
			long missing = plan.missing().getOrDefault(name, 0L);
			Rectangle place = new Rectangle(x, y, w, row);
			if (overContent(place)) ui.round(x - ui.px(6), y, w + ui.px(12), row, ui.px(8), 0xFF1F1F22);
			checkbox(x, y + row / 2, missing == 0);
			ui.icon(data, name, x + ui.px(28), y + (row - ui.px(24)) / 2, ui.px(24));
			String count = number(missing == 0 ? total.getValue() : missing) + " ×";
			int countW = ui.textWidth(count, 14, Weight.BOLD);
			ui.text(ui.cut(name, w - ui.px(70) - countW, 14, Weight.MEDIUM), x + ui.px(60), y + row / 2, 14, Weight.MEDIUM, nameColor(name));
			ui.text(count, x + w - countW, y + row / 2, 14, Weight.BOLD, missing == 0 ? DONE : COUNT);
			next.add(new Control("~missing:" + name, place, () -> openItem(name)));
			y += row;
		}
		return y;
	}

	private static void flatten(Materials.Node node, int depth, List<Row> rows) {
		rows.add(new Row(node, depth));
		for (Materials.Node child : node.children()) flatten(child, depth + 1, rows);
	}

	private static String duration(int seconds) {
		if (seconds <= 0) return "no time";
		if (seconds % 3600 == 0 && seconds < 86_400 * 3) return seconds / 3600 + " h";
		long days = seconds / 86_400;
		long hours = seconds / 3600 % 24;
		long minutes = seconds / 60 % 60;
		List<String> parts = new ArrayList<>();
		if (days > 0) parts.add(days + " d");
		if (hours > 0) parts.add(hours + " h");
		if (minutes > 0) parts.add(minutes + " min");
		if (parts.isEmpty()) parts.add(seconds + " s");
		return String.join(" ", parts);
	}

	// ---- Pinned items ----

	private int drawPinned(int x, int y, int w) {
		header(x, y, library.navIcon("Pinned"), "Planner", "Pinned", TITLE);
		Overlays overlays = app.overlays();
		boolean on = overlays.on(Overlays.Kind.PINS);
		button("~pins-overlay", on ? "Shown while playing" : "Hidden while playing", x + w, y + ui.px(25), false, true, () -> overlays.on(Overlays.Kind.PINS, !on));
		y += ui.px(50) + ui.px(24);
		y = pinnedCard(x, y, w);
		List<String> saved = app.saved();
		if (!saved.isEmpty()) {
			y += ui.px(16);
			y = card(x, y, w, top -> {
				cardTitle("Saved from the library", x + ui.px(20), top);
				return entryGrid(saved, x + ui.px(20), top + ui.px(36), w - ui.px(40));
			});
		}
		return y;
	}

	/** The card of the pinned recipes, with their progress. Also on the Overview. */
	int pinnedCard(int x, int y, int w) {
		List<String> pins = app.pins();
		List<Materials.Plan> plans = Materials.planAll(data, pins, owned());
		return card(x, y, w, top -> {
			int left = x + ui.px(20);
			int inner = w - ui.px(40);
			cardTitle("Pinned recipes", left, top);
			long done = plans.stream().filter(plan -> plan.missing().isEmpty()).count();
			int types = plans.stream().mapToInt(plan -> plan.totals().size()).sum();
			int carried = plans.stream().mapToInt(plan -> (int) plan.totals().keySet().stream().filter(name -> !plan.missing().containsKey(name)).count()).sum();
			String percent = (types == 0 ? 0 : Math.round(100.0 * carried / types)) + "%";
			int right = stat(percent, "of materials", left + inner, top + ui.px(11)) - ui.px(16);
			right = stat(number(done), "complete", right, top + ui.px(11)) - ui.px(16);
			stat(number(pins.size()), "pinned", right, top + ui.px(11));
			int at = top + ui.px(40);
			if (pins.isEmpty()) {
				ui.text("No pinned recipes yet. Open a recipe and click its pin.", left, at + ui.px(10), 14, Weight.REGULAR, LORE);
				at += ui.px(28);
				button("~browse", "Browse the library", left, at + ui.px(20), false, false, () -> show(Page.LIBRARY));
				at += ui.px(52);
			}
			for (Materials.Plan plan : plans) at = pinRow(plan, left, at, inner) + ui.px(10);
			ui.text("Pins and progress are saved locally, and shared with the desktop planner on this computer.", left, at + ui.px(8), 12, Weight.REGULAR, MUTED);
			return at + ui.px(18);
		});
	}

	/** A number with a word after it, like 3 pinned, that ends at the right. Returns where it starts. */
	int stat(String value, String word, int right, int middle) {
		int wordWidth = ui.textWidth(word, 12, Weight.REGULAR);
		int valueWidth = ui.textWidth(value, 14, Weight.BOLD);
		ui.text(word, right - wordWidth, middle, 12, Weight.REGULAR, MUTED);
		ui.text(value, right - wordWidth - ui.px(6) - valueWidth, middle, 14, Weight.BOLD, TEXT);
		return right - wordWidth - ui.px(6) - valueWidth;
	}

	private int pinRow(Materials.Plan plan, int x, int y, int w) {
		String name = plan.root().name();
		int pad = ui.px(14);
		List<Map.Entry<String, Long>> missing = new ArrayList<>(plan.missing().entrySet());
		int shown = Math.min(MISSING_PER_PIN, missing.size());
		int rows = Math.ceilDiv(shown, 2);
		int h = pad + ui.px(48) + ui.px(14) + rows * ui.px(26) + (missing.size() > MISSING_PER_PIN ? ui.px(24) : 0) + pad;
		ui.box(x, y, w, h, ui.px(12), SURFACE, EDGE);
		int at = y + pad;
		ui.icon(data, name, x + pad, at + ui.px(6), ui.px(32));
		int end = ui.text(ui.cut(name, w - ui.px(340), 16, Weight.BOLD), x + pad + ui.px(46), at + ui.px(12), 16, Weight.BOLD, nameColor(name));
		pill(tierOf(name).replace('_', ' '), end + ui.px(8), at + ui.px(12), nameColor(name));
		boolean ready = missing.isEmpty();
		int types = plan.totals().size();
		double share = types == 0 ? 1 : 1 - (double) missing.size() / types;
		ui.text(ready ? "Ready to make" : missing.size() + " of " + types + " materials still to get", x + pad + ui.px(46), at + ui.px(33), 12, Weight.REGULAR,
				ready ? DONE : MUTED);
		Rectangle unpin = button("~unpin:" + name, "Unpin", x + w - pad, at + ui.px(22), false, true, () -> app.pin(name, false));
		button("~open:" + name, "Open", unpin.x - ui.px(8), at + ui.px(22), true, true, () -> openItem(name));
		at += ui.px(48) + ui.px(4);
		int barH = ui.px(6);
		ui.round(x + pad, at, w - 2 * pad, barH, barH / 2, 0xFF2A2A2F);
		if (share > 0) ui.round(x + pad, at, Math.max(barH, (int) ((w - 2 * pad) * share * ui.filled)), barH, barH / 2, ready ? DONE : ACCENT);
		at += ui.px(14);
		int half = (w - 2 * pad) / 2;
		for (int i = 0; i < shown; i++) {
			var missingEntry = missing.get(i);
			int cx = x + pad + i % 2 * half;
			int cy = at + i / 2 * ui.px(26);
			ui.icon(data, missingEntry.getKey(), cx, cy + ui.px(3), ui.px(20));
			ui.text(ui.cut(number(missingEntry.getValue()) + " × " + missingEntry.getKey(), half - ui.px(40), 13, Weight.REGULAR), cx + ui.px(28), cy + ui.px(13), 13,
					Weight.REGULAR, LORE);
		}
		at += rows * ui.px(26);
		if (missing.size() > MISSING_PER_PIN) ui.text("and " + (missing.size() - MISSING_PER_PIN) + " more", x + pad + ui.px(28), at + ui.px(10), 12, Weight.REGULAR, MUTED);
		return y + h;
	}

	// ---- Settings ----

	private int drawSettings(int x, int y, int w) {
		header(x, y, -1, "Planner", "Settings", TITLE);
		y += ui.px(50) + ui.px(24);
		int width = Math.min(w, ui.px(760));
		return card(x, y, width, top -> {
			int left = x + ui.px(20);
			int right = x + width - ui.px(20);
			int at = yourPlayer(left, top, right - left);
			Map<String, Object> key = OpenKey.state();
			boolean choosingKey = (Boolean) key.get("choosing");
			int start = at;
			at = setting("Open the planner with", choosingKey ? "Press a key, or Escape to keep the old one" : (String) key.get("name"), left, at, right - left);
			Rectangle change = button("~key-change", choosingKey ? "Press a key…" : "Change", right, start + ui.px(28), choosingKey, true, OpenKey::choose);
			if (!(Boolean) key.get("isDefault")) button("~key-reset", "Default key", change.x - ui.px(8), start + ui.px(28), false, true, OpenKey::reset);

			boolean pins = app.overlays().on(Overlays.Kind.PINS);
			start = at;
			at = setting("Show pinned items on the screen", "What each pinned item still needs, while you play.", left, at, right - left);
			toggle("~pins-switch", pins, right, start + ui.px(28), () -> app.overlays().on(Overlays.Kind.PINS, !pins));

			boolean actions = app.actionsBuilds();
			start = at;
			at = setting("Update to Actions builds instead of releases", actions
					? "The loader also takes builds of open pull requests, from the next start on. They can contain unfinished work."
					: "The loader takes the newest release when the game starts.", left, at, right - left);
			toggle("~channel", actions, right, start + ui.px(28), () -> app.actionsBuilds(!actions));

			int percent = Math.round(app.size() * 100);
			start = at;
			at = setting("Size of the planner", percent + "%. Ctrl and + or - also change it.", left, at, right - left);
			Rectangle bigger = button("~size+", "+", right, start + ui.px(28), false, true, () -> app.zoom(1));
			Rectangle smaller = button("~size-", "-", bigger.x - ui.px(8), start + ui.px(28), false, true, () -> app.zoom(-1));
			if (percent != 100) button("~size-reset", "Reset", smaller.x - ui.px(8), start + ui.px(28), false, true, () -> app.zoom(0));

			boolean animated = Motion.on();
			start = at;
			at = setting("Animations", "The planner opens, closes and moves smoothly, and so do the overlays.", left, at, right - left);
			toggle("~animations", animated, right, start + ui.px(28), () -> app.animations(!animated));

			start = at;
			at = setting("Overlays over the game", "The pinned items, the timer and the pop-ups: on or off, place and background.", left, at, right - left);
			button("~edit-overlays", "Edit", right, start + ui.px(28), false, true, this::editOverlays);

			Theme.Look look = Theme.look();
			start = at;
			at = setting("Theme", switch (look.theme) {
				case "burgundy" -> "Burgundy: deep red instead of orange.";
				case "glass" -> "Glass: the planner is see-through, so the game shows behind it.";
				default -> "Ember: the desktop planner's dark orange look.";
			}, left, at, right - left);
			int themeRight = right;
			for (String name : Theme.NAMES.reversed()) {
				Rectangle place = button("~theme:" + name, Theme.label(name), themeRight, start + ui.px(28), look.theme.equals(name), true, () -> {
					Theme.Look next = copy(look);
					next.theme = name;
					Theme.change(app, next);
				});
				themeRight = place.x - ui.px(8);
			}
			if (look.theme.equals("glass")) {
				start = at;
				at = setting("Glass opacity", look.opacity + "%. Lower shows more of the game.", left, at, right - left);
				Rectangle more = button("~glass+", "+", right, start + ui.px(28), false, true, () -> {
					Theme.Look next = copy(look);
					next.opacity = Math.min(100, look.opacity + 5);
					Theme.change(app, next);
				});
				button("~glass-", "-", more.x - ui.px(8), start + ui.px(28), false, true, () -> {
					Theme.Look next = copy(look);
					next.opacity = Math.max(5, look.opacity - 5);
					Theme.change(app, next);
				});
				start = at;
				at = setting("Glass color", look.hue < 0 ? "Default blue." : "Hue " + look.hue + "°.", left, at, right - left);
				int hueRight = right;
				for (int hue : Theme.HUES.reversed()) {
					int size = ui.px(26);
					Rectangle place = new Rectangle(hueRight - size, start + ui.px(28) - size / 2, size, size);
					int color = hue < 0 ? 0xFF8FD3FF : 0xFF000000 | Theme.oklch(0.72, 0.16, hue);
					ui.round(place.x - ui.px(2), place.y - ui.px(2), size + ui.px(4), size + ui.px(4), size, look.hue == hue ? 0xFFFFFFFF : 0x00000000);
					ui.round(place.x, place.y, size, size, size / 2, color);
					next.add(new Control("~glass-hue:" + hue, place, () -> {
						Theme.Look changed = copy(look);
						changed.hue = hue;
						Theme.change(app, changed);
					}));
					hueRight = place.x - ui.px(6);
				}
			}

			start = at;
			at = setting("Notifications", app.notifications().on() ? "Pop-ups before events start, and when your Forge is done." : "Turned off.", left, at, right - left);
			button("~open-notifications", "Open", right, start + ui.px(28), false, true, () -> openExtra("notifications"));

			at = caseSettings(left, at, right);

			at = setting("Desktop planner", PlannerApp.sharesWithDesktop()
					? "Your pins are shared with the desktop planner on this computer."
					: "Install the desktop planner to share your pins with it.", left, at, right - left);
			at = setting("Commands", "/sp opens the planner, /sp <item> searches, /sp overlays edits the overlays, /sp case shows a case opening.", left, at, right - left);
			return at - ui.px(18);
		});
	}

	/** One switch for each kind of loot that can be opened like a case, and a button to see how it looks. */
	private int caseSettings(int left, int at, int right) {
		Cases cases = PlannerClient.cases();
		for (CaseLoot.Kind kind : CaseLoot.Kind.values()) {
			boolean on = cases.on(kind);
			int start = at;
			at = setting("Case opening: " + kind.label, switch (kind) {
				case NUCLEUS -> "The loot bundle rolls by like a case. The chat and the sounds wait until it has stopped.";
				case VANGUARD -> "The loot of a Vanguard corpse rolls by. The chat and the sounds wait until it has stopped.";
				case KUUDRA -> "A Free or Paid Chest rolls before you see what is in it.";
				case DUNGEON -> "A chest of the Catacombs rolls before you see what is in it, also at Croesus.";
			}, left, at, right - left);
			toggle("~case:" + kind.key, on, right, start + ui.px(28), () -> cases.on(kind, !on));
			button("~case-test:" + kind.key, "Test", right - ui.px(56), start + ui.px(28), false, true, () -> {
				onClose();
				cases.example(kind);
			});
		}
		boolean sounds = cases.sounds();
		int start = at;
		at = setting("Case opening sounds", "A click for every item that goes by, and a sound when it stops. Escape skips the roll.", left, at, right - left);
		toggle("~case-sounds", sounds, right, start + ui.px(28), () -> cases.sounds(!sounds));
		return at;
	}

	/** What is typed as the player's name, before it is saved. */
	private String typedName;

	/** The desktop's "Your player": the profile the planner keeps loaded. */
	private int yourPlayer(int x, int y, int w) {
		MyPlayer me = app.me();
		ui.text("Your player", x, y + ui.px(14), 14, Weight.MEDIUM, TEXT);
		int at = y + ui.px(34);
		for (String part : ui.wrap(me.status(), w, 12, Weight.REGULAR)) {
			ui.text(part, x, at, 12, Weight.REGULAR, MUTED);
			at += ui.px(17);
		}
		int row = at + ui.px(4);
		int middle = row + ui.px(20);
		if (me.saved()) {
			int bx = ui.text(ui.cut(me.name(), ui.px(200), 14, Weight.BOLD), x, middle, 14, Weight.BOLD, TEXT) + ui.px(14);
			MyPlayer.Synced synced = me.current();
			if (synced != null && synced.profiles.size() > 1) {
				List<Kit.Choice> choices = new ArrayList<>();
				choices.add(new Kit.Choice("", "Last played"));
				for (Players.Profile profile : synced.profiles) choices.add(new Kit.Choice(profile.id(), profile.name()));
				kit.select("me-profile", null, choices, me.profile() == null ? "" : me.profile(), bx, row, ui.px(170), me::chooseProfile);
				bx += ui.px(178);
			}
			Rectangle again = button("~me-sync", "Sync now", bx, middle, false, false, () -> {
				if (!me.busy()) me.sync(null, true);
			});
			button("~me-remove", "Remove player", again.x + again.width + ui.px(8), middle, false, false, me::remove);
		} else {
			if (typedName == null) typedName = me.name() == null ? "" : me.name();
			Runnable save = () -> {
				if (!typedName.isBlank() && !me.busy()) me.sync(typedName.strip(), false);
			};
			kit.textBox("me-name", "Minecraft name…", typedName, x, row, ui.px(260), text -> typedName = text, save, 16);
			button("~me-save", "Save", x + ui.px(268), middle, true, false, save);
		}
		int end = row + ui.px(41);
		ui.fill(x, end + ui.px(10), w, line(), EDGE);
		return end + ui.px(24);
	}

	private static Theme.Look copy(Theme.Look look) {
		Theme.Look copy = new Theme.Look();
		copy.theme = look.theme;
		copy.opacity = look.opacity;
		copy.hue = look.hue;
		return copy;
	}

	/** A line of the settings, with room for its button on the right. Returns where the next one starts. */
	private int setting(String title, String text, int x, int y, int w) {
		ui.text(title, x, y + ui.px(14), 14, Weight.MEDIUM, TEXT);
		int at = y + ui.px(34);
		for (String part : ui.wrap(text, w - ui.px(240), 12, Weight.REGULAR)) {
			ui.text(part, x, at, 12, Weight.REGULAR, MUTED);
			at += ui.px(17);
		}
		int end = Math.max(y + ui.px(56), at);
		ui.fill(x, end + ui.px(4), w, line(), EDGE);
		return end + ui.px(18);
	}

	/** An on and off switch, with its right edge at x. */
	void toggle(String name, boolean on, int right, int middle, Runnable action) {
		int w = ui.px(44);
		int h = ui.px(24);
		Rectangle place = new Rectangle(right - w, middle - h / 2, w, h);
		double part = Motion.both(motion.toward("switch:" + name, on ? 1 : 0, SWITCH, on ? 1 : 0));
		ui.round(place.x, place.y, w, h, h / 2, Theme.mix(0xFF3A3A40, ACCENT, part));
		int knob = h - ui.px(6);
		int way = w - knob - 2 * ui.px(3);
		ui.round(place.x + ui.px(3) + (int) Math.round(way * part), place.y + ui.px(3), knob, knob, knob / 2, Theme.mix(TEXT, ON_ACCENT, part));
		next.add(new Control(name, place, action));
	}

	void drawTooltip(String text) {
		int w = ui.textWidth(text, 13, Weight.MEDIUM) + ui.px(20);
		int h = ui.px(30);
		int x = Math.min((int) mouseX + ui.px(14), ui.width - w - 4);
		int y = Math.max(4, (int) mouseY - h - ui.px(6));
		ui.box(x, y, w, h, ui.px(8), 0xFF0E0E10, EDGE);
		ui.text(text, x + ui.px(10), y + h / 2, 13, Weight.MEDIUM, TEXT);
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
		if (dragging != null) {
			dragging.accept(mouseX - oldX, mouseY - oldY);
		} else if (draggingWindow) {
			movedX += (int) Math.round(mouseX - oldX);
			movedY += (int) Math.round(mouseY - oldY);
		} else if (draggingTimer) {
			var gameWindow = minecraft.getWindow();
			app.overlays().move(Overlays.Kind.TIMER, (int) mouseX - holdX, (int) mouseY - holdY, lastTimer.width, lastTimer.height, gameWindow.getWidth(),
					gameWindow.getHeight());
		}
	}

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
		if (event.button() == InputConstants.MOUSE_BUTTON_5) {
			forward();
			return true;
		}
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
		if (overlayClick()) return true;
		if (pageChoicesOpen()) {
			for (Control control : popup) {
				if (control.place.contains(mouseX, mouseY)) {
					control.action.run();
					return true;
				}
			}
			closePageChoices();
			return true;
		}
		for (Control control : controls) {
			if (!control.place.contains(mouseX, mouseY)) continue;
			// A click next to the open choices closes them.
			if (choosing != null && !control.name.startsWith("choice") && !control.name.startsWith("~filter:")) {
				choosing = null;
				return true;
			}
			if (field instanceof Kit.Box && !control.name.startsWith("~number:") && !control.name.startsWith("~text:")) field = null;
			press(control);
			control.action.run();
			return true;
		}
		if (field instanceof Kit.Box) field = null;
		if (choosing != null) {
			choosing = null;
			return true;
		}
		// The top bar and the top of the side menu move the planner, like the title bar of a window.
		Rectangle logo = new Rectangle(window.x, window.y, topBar.x - window.x, topBar.height + Ui.measuring().px(14));
		if (topBar.contains(mouseX, mouseY) || logo.contains(mouseX, mouseY)) {
			draggingWindow = true;
			return true;
		}
		return window.contains(mouseX, mouseY);
	}

	/** The timer and the pop-ups are over the planner. */
	private boolean overlayClick() {
		Ui measure = Ui.measuring();
		Timer timer = app.timer();
		if (timer.open()) {
			Rectangle place = app.place(measure, Overlays.Kind.TIMER);
			if (timer.click(mouseX, mouseY)) return true;
			if (place.contains(mouseX, mouseY)) {
				draggingTimer = true;
				holdX = (int) mouseX - place.x;
				holdY = (int) mouseY - place.y;
				return true;
			}
		}
		PlannerApp.Note note = app.noteAt(measure, mouseX, mouseY);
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
		dragging = null;
		return true;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double sideways, double amount) {
		if (Minecraft.getInstance().hasControlDown()) {
			app.zoom((int) Math.signum(amount));
			return true;
		}
		if (app.timer().open() && app.timer().scroll(pixelsX(x), pixelsY(y), amount)) return true;
		if (choosing != null) {
			choiceScroll = Math.max(0, choiceScroll - amount * Ui.measuring().px(60));
			return true;
		}
		if (kit.scrollChoices(amount)) return true;
		if (pageChoicesOpen()) return true;
		if (sideList.contains(pixelsX(x), pixelsY(y))) {
			sideScrollTo = Math.clamp(sideScrollTo - amount * Ui.measuring().px(64), 0, sideMax);
			return true;
		}
		scrollTo = Math.clamp(scrollTo - amount * Ui.measuring().px(64), 0, maxScroll);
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
			if (pageChoicesOpen()) closePageChoices();
			else if (choosing != null) choosing = null;
			else {
				PlannerClient.closedWithEscape();
				onClose();
			}
			return true;
		}
		if (minecraft.hasControlDown()) {
			switch (event.key()) {
				case InputConstants.KEY_EQUALS, InputConstants.KEY_ADD -> app.zoom(1);
				case InputConstants.KEY_MINUS -> app.zoom(-1);
				case InputConstants.KEY_0 -> app.zoom(0);
				case InputConstants.KEY_A -> allSelected = !typed().isEmpty();
				case InputConstants.KEY_C -> minecraft.keyboardHandler.setClipboard(typed());
				case InputConstants.KEY_V -> type(minecraft.keyboardHandler.getClipboard().replaceAll("[\\r\\n\\t]+", " "));
				default -> {
				}
			}
			return true;
		}
		int step = Ui.measuring().px(40);
		switch (event.key()) {
			case InputConstants.KEY_BACKSPACE -> {
				if (field != null) {
					String text = field.text();
					field.text(allSelected || text.isEmpty() ? "" : text.substring(0, text.offsetByCodePoints(text.length(), -1)));
					allSelected = false;
				} else if (allSelected) setQuery("");
				else if (!query.isEmpty()) setQuery(query.substring(0, query.offsetByCodePoints(query.length(), -1)));
				else back();
			}
			case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
				if (field != null) field.enter();
				else if (calculation != null) copyCalculation();
				else if (page == Page.LIBRARY && !results.isEmpty()) openEntry(results.getFirst().id());
			}
			case InputConstants.KEY_DOWN -> scrollTo = Math.min(maxScroll, scrollTo + step);
			case InputConstants.KEY_UP -> scrollTo = Math.max(0, scrollTo - step);
			case InputConstants.KEY_PAGEDOWN -> scrollTo = Math.min(maxScroll, scrollTo + 10 * step);
			case InputConstants.KEY_PAGEUP -> scrollTo = Math.max(0, scrollTo - 10 * step);
			case InputConstants.KEY_HOME -> scrollTo = 0;
			case InputConstants.KEY_END -> scrollTo = maxScroll;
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
		if (field != null) {
			field.text(allSelected ? text : field.text() + text);
			allSelected = false;
			return;
		}
		setQuery(allSelected ? text : query + text);
	}

	/** Whether a page has a list of choices open, like the HOTM presets or the player's profiles. */
	private boolean pageChoicesOpen() {
		return hotm.choicesOpen() || players.choicesOpen() || kit.choicesOpen();
	}

	private void closePageChoices() {
		hotm.closeChoices();
		players.closeChoices();
		kit.closeChoices();
	}

	/** What the box that takes the letters holds. */
	private String typed() {
		return field != null ? field.text() : query;
	}
}
