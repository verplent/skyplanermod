package io.github.verplent.skyblockplanner.client;

import static io.github.verplent.skyblockplanner.client.PlannerScreen.ACCENT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.CARD;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.COUNT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.DEEP;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.EDGE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.HOVER;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.LORE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.MUTED;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.SURFACE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.TEXT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.TITLE;

import io.github.verplent.skyblockplanner.Hotm;
import io.github.verplent.skyblockplanner.Library;
import io.github.verplent.skyblockplanner.client.PlannerScreen.Body;
import io.github.verplent.skyblockplanner.client.PlannerScreen.Control;
import io.github.verplent.skyblockplanner.client.Ui.Weight;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The desktop planner's Heart of the Mountain Calculator: the tree of all ten tiers, five loadouts with their powder,
 * and the recommended builds. A click on a perk unlocks the shortest way to it.
 */
final class HotmPage {
	private static final int LOADOUTS = 5;
	private static final String INTRO = "HOTM Tier 10 · Core of the Mountain 10 · 25 tokens. Plan your tree offline and choose the exact level for each perk.";
	private static final String HELP = "Click a node to select it and unlock the shortest available path if needed (1 token per perk). Set the target level "
			+ "above the tree, use Max, or remove a perk if the remaining build stays connected. Gold = maxed; green = unlocked; purple symbol = pickaxe "
			+ "ability. Core stays at level 10. Ability level 2 is included by the maxed Core; Blue Cheese bonuses are not bought with powder.";
	private static final String COSTS = "Costs are summed from each individual upgrade, rounded down. Glacite is the in-game powder name.";

	// The colors of the perks, as the desktop planner draws them.
	private static final int LOCKED_BG = 0xFF202023;
	private static final int LOCKED_EDGE = 0xFF404045;
	private static final int LOCKED_TEXT = 0xFFA5A5AD;
	private static final int AVAILABLE_EDGE = 0xFF65656A;
	private static final int AVAILABLE_TEXT = 0xFFEEEEEE;
	private static final int ON_BG = 0xFF1E3028;
	private static final int ON_EDGE = 0xFF6BC198;
	private static final int ON_TEXT = 0xFFD7F5E3;
	private static final int MAX_BG = 0xFF39291C;
	private static final int MAX_EDGE = 0xFFFF9D52;
	private static final int MAX_TEXT = 0xFFFFDABD;
	private static final int GEM_ON = 0xFF72DFAC;
	private static final int GEM_MAX = 0xFFFFC080;
	private static final int GEM_ABILITY = 0xFFC3A7FF;
	private static final int LINE_OFF = 0xFF424247;
	private static final int[] POWDER = {0xFF55E9B1, 0xFFF58AE8, 0xFF7AD4FF};

	/** One of the five loadouts: the perks and their levels, whether the Core's powder counts, and where it came from. */
	private record Loadout(Map<String, Integer> levels, boolean coreBill, String source) {
	}

	private record Saved(int active, List<Loadout> loadouts) {
	}

	private final PlannerScreen s;
	private final Hotm hotm = PlannerClient.hotm();
	private final List<Map<String, Integer>> trees = new ArrayList<>();
	private final boolean[] coreBill = new boolean[LOADOUTS];
	private final String[] source = new String[LOADOUTS];
	/** The preset chosen for each loadout, by id, or null. */
	private final String[] choice = new String[LOADOUTS];
	private int active;
	private String selected;
	private String message = "";
	/** A button that asks to be clicked again, like Reset build. */
	private String armed;
	private boolean budgetOpen = true;
	private boolean presetsOpen;
	private boolean allPerksOpen;
	private boolean choicesOpen;
	private Rectangle choicesPlace = new Rectangle();
	private final StringBuilder levelText = new StringBuilder();
	private final PlannerScreen.Field levelField = new PlannerScreen.Field() {
		@Override
		public String text() {
			return levelText.toString();
		}

		@Override
		public void text(String value) {
			levelText.setLength(0);
			levelText.append(value.replaceAll("[^0-9]", ""), 0, Math.min(4, value.replaceAll("[^0-9]", "").length()));
		}

		@Override
		public void enter() {
			if (!levelText.isEmpty()) set(selected, Integer.parseInt(levelText.toString()));
			s.field = null;
		}
	};

	HotmPage(PlannerScreen screen) {
		this.s = screen;
		selected = hotm.root();
		Saved saved = screen.app.settings().get("hotm", Saved.class);
		for (int i = 0; i < LOADOUTS; i++) {
			Loadout loadout = saved != null && saved.loadouts() != null && i < saved.loadouts().size() ? saved.loadouts().get(i) : null;
			trees.add(loadout == null ? new LinkedHashMap<>() : hotm.clean(loadout.levels()));
			coreBill[i] = loadout != null && loadout.coreBill();
			source[i] = loadout == null ? null : loadout.source();
		}
		active = saved == null ? 0 : Math.clamp(saved.active(), 0, LOADOUTS - 1);
	}

	// ---- What the game test and the Player inspector use ----

	Map<String, Integer> tree() {
		return trees.get(active);
	}

	int active() {
		return active;
	}

	String message() {
		return message;
	}

	String selected() {
		return selected;
	}

	boolean hasEmpty() {
		return trees.stream().anyMatch(Map::isEmpty);
	}

	/**
	 * Puts a player's tree into the first empty loadout, or into the open one if all are in use. tier and core: the
	 * player's real HOTM tier and Core of the Mountain level, 0 if not known.
	 */
	void load(Map<String, Integer> nodes, String label, int tier, int core) {
		List<String> skipped = new ArrayList<>();
		Map<String, Integer> levels = hotm.fromHypixel(nodes, skipped);
		int slot = 0;
		while (slot < LOADOUTS && !trees.get(slot).isEmpty()) slot++;
		if (slot == LOADOUTS) slot = active;
		String real = tier > 0 ? label + " is from a HOTM " + tier + " player" + (core > 0 ? " with Core of the Mountain " + core : "")
				+ ". This calculator plans for HOTM 10 and Core 10." : "";
		trees.set(slot, levels);
		coreBill[slot] = false;
		source[slot] = real.isEmpty() ? null : real;
		choice[slot] = null;
		active = slot;
		selected = hotm.root();
		armed = null;
		save();
		message = "Loaded " + label + " into loadout " + (slot + 1) + "." + (real.isEmpty() ? "" : " " + real)
				+ (skipped.isEmpty() ? "" : " Not in this calculator: " + String.join(", ", skipped).replace('_', ' ') + ".");
	}

	void leave() {
		choicesOpen = false;
		armed = null;
	}

	boolean choicesOpen() {
		return choicesOpen;
	}

	void closeChoices() {
		choicesOpen = false;
	}

	// ---- Changes ----

	private void save() {
		List<Loadout> loadouts = new ArrayList<>();
		for (int i = 0; i < LOADOUTS; i++) loadouts.add(new Loadout(trees.get(i), coreBill[i], source[i]));
		s.app.save("hotm", new Saved(active, loadouts));
	}

	private void click(String name) {
		armed = null;
		selected = name;
		message = "";
		if (s.field == levelField) s.field = null;
		Hotm.Change change = hotm.unlock(name, tree());
		message = change.message();
		save();
	}

	void set(String name, int level) {
		armed = null;
		Hotm.Change change = hotm.set(name, level, tree());
		if (!change.message().isEmpty()) message = change.message();
		save();
	}

	private void remove(String name) {
		armed = null;
		message = hotm.remove(name, tree()).message();
		if (s.field == levelField) s.field = null;
		save();
	}

	private void switchTo(int slot) {
		armed = null;
		active = slot;
		selected = hotm.root();
		message = "";
		choicesOpen = false;
		save();
	}

	private void reset() {
		if (!"reset".equals(armed)) {
			armed = "reset";
			message = "Reset only HOTM Loadout " + (active + 1) + "? Click Reset build again.";
			return;
		}
		armed = null;
		tree().clear();
		source[active] = null;
		selected = hotm.root();
		message = "";
		save();
	}

	private void maxAll() {
		armed = null;
		hotm.maxAll(tree());
		save();
	}

	private void apply(Hotm.Preset preset) {
		if (!tree().isEmpty() && !tree().equals(preset.levels()) && !"apply".equals(armed)) {
			armed = "apply";
			message = "Replace only Loadout " + (active + 1) + " with " + preset.name() + "? Your other four loadouts will not change. Click Apply again.";
			return;
		}
		armed = null;
		trees.set(active, new LinkedHashMap<>(preset.levels()));
		source[active] = null;
		selected = hotm.root();
		choice[active] = preset.id();
		message = "Applied " + preset.name() + " to Loadout " + (active + 1) + ".";
		save();
	}

	private Hotm.Preset matched() {
		return hotm.presets().stream().filter(preset -> preset.levels().equals(tree())).findFirst().orElse(null);
	}

	private Hotm.Preset shownPreset() {
		Hotm.Preset matched = matched();
		String id = choice[active] != null ? choice[active] : matched != null ? matched.id() : hotm.presets().getFirst().id();
		return hotm.presets().stream().filter(preset -> preset.id().equals(id)).findFirst().orElse(hotm.presets().getFirst());
	}

	// ---- Drawing ----

	private int px(double size) {
		return s.ui.px(size);
	}

	int draw(int x, int y, int w) {
		Ui ui = s.ui;
		s.header(x, y, s.library.navIcon("HOTM Calculator"), "Planning / Heart of the Mountain", "Heart of the Mountain Calculator", TITLE);
		y += px(50) + px(16);
		for (String part : ui.wrap(INTRO, Math.min(w, px(707)), 14, Weight.REGULAR)) {
			ui.text(part, x, y + px(10), 14, Weight.REGULAR, MUTED);
			y += px(21);
		}
		y += px(18);
		return s.card(x, y, w, top -> {
			int left = x + px(20);
			int inner = w - px(40);
			boolean wide = inner >= px(860);
			int sideW = wide ? px(290) : inner;
			int mainW = wide ? inner - sideW - px(12) : inner;
			int mainEnd = main(left, top, mainW);
			int sideEnd = side(wide ? left + mainW + px(12) : left, wide ? top : mainEnd + px(16), sideW);
			int at = Math.max(mainEnd, sideEnd) + px(14);
			for (String text : List.of(HELP, COSTS)) {
				for (String part : ui.wrap(text, inner, 11, Weight.REGULAR)) {
					ui.text(part, left, at + px(7), 11, Weight.REGULAR, MUTED);
					at += px(16);
				}
				at += px(8);
			}
			return at - px(8);
		});
	}

	/** The tree, the selected perk under it, and the last message. */
	private int main(int x, int y, int w) {
		Ui ui = s.ui;
		ui.icon(s.library.navIcon("HOTM Calculator"), x, y + px(3), px(18));
		ui.text("All 10 tiers", x + px(24), y + px(12), 16, Weight.BOLD, TEXT);
		int legend = x + w;
		String[][] keys = {{"Ability", "C3A7FF"}, {"Locked", "77777E"}, {"Unlocked", "6BC198"}, {"Maxed", "FF9D52"}};
		for (String[] key : keys) {
			legend -= ui.textWidth(key[0], 10, Weight.REGULAR);
			ui.text(key[0], legend, y + px(12), 10, Weight.REGULAR, MUTED);
			legend -= px(11);
			ui.round(legend, y + px(9), px(7), px(7), px(2), 0xFF000000 | Integer.parseInt(key[1], 16));
			legend -= px(9);
		}
		int boxY = y + px(46);
		int pad = px(7);
		int gap = px(4);
		int label = px(37);
		int row = px(55);
		int column = (w - 2 * pad - label - 7 * gap) / 7;
		int boardH = 10 * row + 9 * gap;
		ui.box(x, boxY, w, boardH + 2 * pad, px(12), DEEP, EDGE);
		int boardX = x + pad;
		int boardY = boxY + pad;
		Map<String, Integer> tree = tree();
		Map<String, Rectangle> places = new LinkedHashMap<>();
		for (Hotm.Perk perk : hotm.perks()) {
			places.put(perk.name(), new Rectangle(boardX + label + gap + perk.x() * (column + gap), boardY + (10 - perk.tier()) * (row + gap), column, row));
		}
		// The lines between perks, under them. They are orange where both ends are unlocked.
		int thick = Math.max(2, px(3));
		for (Hotm.Perk perk : hotm.perks()) {
			for (Hotm.Perk other : hotm.neighbors(perk)) {
				if (perk.name().compareTo(other.name()) >= 0) continue;
				Rectangle a = places.get(perk.name());
				Rectangle b = places.get(other.name());
				int color = owned(perk, tree) && owned(other, tree) ? ACCENT : LINE_OFF;
				int ax = (int) a.getCenterX();
				int ay = (int) a.getCenterY();
				int bx = (int) b.getCenterX();
				int by = (int) b.getCenterY();
				ui.fill(Math.min(ax, bx) - thick / 2, Math.min(ay, by) - thick / 2, Math.abs(ax - bx) + thick, Math.abs(ay - by) + thick, color);
			}
		}
		for (int tier = 10; tier >= 1; tier--) {
			ui.text("TIER " + tier, boardX, boardY + (10 - tier) * (row + gap) + row / 2, 9, Weight.BOLD, COUNT);
		}
		for (Hotm.Perk perk : hotm.perks()) node(perk, places.get(perk.name()), tree);

		int at = boxY + boardH + 2 * pad + px(10);
		at = detail(x, at, w);
		if (!message.isEmpty()) {
			at += px(8);
			for (String part : ui.wrap(message, w, 12, Weight.REGULAR)) {
				ui.text(part, x, at + px(8), 12, Weight.REGULAR, COUNT);
				at += px(17);
			}
		}
		return at;
	}

	private static boolean owned(Hotm.Perk perk, Map<String, Integer> tree) {
		return perk.kind().equals(Hotm.CORE) || tree.containsKey(perk.name());
	}

	private int level(Hotm.Perk perk) {
		return perk.kind().equals(Hotm.CORE) ? 10 : tree().getOrDefault(perk.name(), 0);
	}

	private void node(Hotm.Perk perk, Rectangle place, Map<String, Integer> tree) {
		Ui ui = s.ui;
		int level = level(perk);
		boolean core = perk.kind().equals(Hotm.CORE);
		boolean ability = perk.kind().equals(Hotm.ABILITY);
		boolean maxed = level > 0 && level == perk.max();
		boolean available = hotm.available(perk, tree);
		int bg = core || maxed ? MAX_BG : level > 0 ? ON_BG : LOCKED_BG;
		int edge = core ? ACCENT : maxed ? MAX_EDGE : level > 0 ? ON_EDGE : available ? AVAILABLE_EDGE : LOCKED_EDGE;
		int color = core || maxed ? MAX_TEXT : level > 0 ? ON_TEXT : available ? AVAILABLE_TEXT : LOCKED_TEXT;
		boolean hover = s.overContent(place) && !choicesOpen;
		if (perk.name().equals(selected)) ui.round(place.x - px(3), place.y - px(3), place.width + px(6), place.height + px(6), px(10), COUNT);
		ui.box(place.x, place.y, place.width, place.height, px(8), hover && level == 0 ? 0xFF2A2A2E : bg, edge);
		String gem = core ? "♥" : ability ? "✦" : level > 0 ? "◆" : "◇";
		int gemColor = core || maxed ? GEM_MAX : ability ? GEM_ABILITY : level > 0 ? GEM_ON : color;
		List<String> lines = ui.wrap(perk.name(), place.width - px(6), 11, Weight.MEDIUM);
		if (lines.size() > 2) lines = List.of(lines.get(0), ui.cut(lines.get(1) + " " + lines.get(2), place.width - px(6), 11, Weight.MEDIUM));
		String small = ability ? level > 0 ? "Ability Lv. 2" : "Locked" : level + " / " + perk.max();
		int lineH = px(13);
		int total = px(12) + lines.size() * lineH + px(10);
		int top = place.y + (place.height - total) / 2;
		int cx = (int) place.getCenterX();
		centered(gem, cx, top + px(6), 11, Weight.REGULAR, gemColor);
		for (int i = 0; i < lines.size(); i++) centered(lines.get(i), cx, top + px(12) + i * lineH + lineH / 2, 11, Weight.MEDIUM, color);
		centered(small, cx, top + px(12) + lines.size() * lineH + px(5), 9, Weight.MEDIUM, color);
		s.next.add(new Control("~perk:" + perk.name(), place, () -> click(perk.name())));
		if (hover && !ui.dry) s.late = () -> tooltip(perk);
	}

	private void centered(String text, int cx, int middle, int size, Weight weight, int color) {
		s.ui.text(text, cx - s.ui.textWidth(text, size, weight) / 2, middle, size, weight, color);
	}

	/** The selected perk: its level, the buttons to change it, and its powder. */
	private int detail(int x, int y, int w) {
		Ui ui = s.ui;
		Hotm.Perk perk = hotm.perk(selected);
		int level = level(perk);
		int h = px(76);
		ui.box(x, y, w, h, px(10), SURFACE, EDGE);
		int middle = y + px(8) + px(17);
		int at = ui.text(perk.name(), x + px(10), middle, 14, Weight.BOLD, TEXT) + px(12);
		String note;
		if (perk.kind().equals(Hotm.CORE)) {
			note = "Level 10 / 10 · fixed; five extra tokens already included.";
		} else if (level == 0) {
			smallButton("~unlock", "Unlock path", at, middle, () -> click(perk.name()));
			note = "Locked · uses one token plus any needed connecting perks.";
		} else {
			if (perk.max() > 1) {
				at = ui.text("Target level", at, middle, 14, Weight.REGULAR, TEXT) + px(6);
				Rectangle box = new Rectangle(at, middle - px(17), px(64), px(35));
				boolean typing = s.field == levelField;
				ui.box(box.x, box.y, box.width, box.height, px(9), SURFACE, typing ? ACCENT : EDGE);
				s.input(typing ? levelText.toString() : String.valueOf(level), box.x + px(8), middle, box.width - px(16), 14, false, typing);
				s.next.add(new Control("~level", box, () -> {
					levelText.setLength(0);
					levelText.append(level);
					s.field = levelField;
					s.allSelected = true;
				}));
				at = box.x + box.width + px(6);
				at = smallButton("~minus", "−", at, middle, () -> set(perk.name(), level - 1)).x + px(30) + px(6);
				at = smallButton("~plus", "+", at, middle, () -> set(perk.name(), level + 1)).x + px(30) + px(6);
				Rectangle max = smallButton("~max", "Max", at, middle, () -> set(perk.name(), perk.max()));
				at = max.x + max.width + px(6);
			}
			smallButton("~remove", "Remove perk", at, middle, () -> remove(perk.name()));
			note = perk.kind().equals(Hotm.ABILITY) ? "Ability level 2 from Core; no powder upgrade."
					: Library.number(Hotm.cost(perk, level)) + " " + hotm.powders().get(perk.powder()) + " spent"
							+ (level < perk.max() ? " · Next level: " + Library.number(Hotm.cost(perk, level + 1) - Hotm.cost(perk, level)) + " "
									+ hotm.powders().get(perk.powder()) : "");
		}
		ui.text(ui.cut(note, w - px(20), 12, Weight.REGULAR), x + px(10), y + h - px(8) - px(9), 12, Weight.REGULAR, MUTED);
		return y + h;
	}

	/** A small button of the selected perk. */
	private Rectangle smallButton(String name, String text, int x, int middle, Runnable action) {
		Ui ui = s.ui;
		int w = Math.max(px(30), ui.textWidth(text, 12, Weight.MEDIUM) + px(20));
		Rectangle place = new Rectangle(x, middle - px(16), w, px(32));
		ui.box(place.x, place.y, w, place.height, px(9), s.overContent(place) ? HOVER : SURFACE, EDGE);
		centered(text, (int) place.getCenterX(), middle, 12, Weight.MEDIUM, TEXT);
		s.next.add(new Control(name, place, action));
		return place;
	}

	/** A box of the right column with a title that folds it. */
	private int fold(String name, String title, boolean open, Runnable toggle, int x, int y, int w, Body body) {
		Ui ui = s.ui;
		int pad = px(14);
		Body inside = top -> {
			Rectangle head = new Rectangle(x + pad, top, w - 2 * pad, px(28));
			ui.text(open ? "▾" : "▸", head.x, top + px(14), 13, Weight.BOLD, MUTED);
			ui.text(title, head.x + px(16), top + px(14), 13, Weight.BOLD, TEXT);
			s.next.add(new Control(name, head, toggle));
			return open ? body.draw(top + px(28) + px(10)) : top + px(28);
		};
		List<Control> real = s.next;
		ui.dry = true;
		s.next = new ArrayList<>();
		int bottom = inside.draw(y + pad) + pad;
		ui.dry = false;
		s.next = real;
		ui.box(x, y, w, bottom - y, px(10), SURFACE, EDGE);
		return inside.draw(y + pad) + pad;
	}

	private int side(int x, int y, int w) {
		int inner = w - px(28);
		int left = x + px(14);
		y = fold("~fold:budget", "Loadouts & powder budget", budgetOpen, () -> budgetOpen = !budgetOpen, x, y, w, top -> budget(left, top, inner));
		y += px(12);
		return fold("~fold:presets", "Recommended HOTM presets", presetsOpen, () -> {
			presetsOpen = !presetsOpen;
			choicesOpen = false;
		}, x, y, w, top -> presets(left, top, inner));
	}

	private int budget(int x, int y, int w) {
		Ui ui = s.ui;
		ui.text("HOTM Loadouts", x, y + px(7), 11, Weight.MEDIUM, MUTED);
		y += px(20);
		int gap = px(5);
		int bw = (w - 4 * gap) / LOADOUTS;
		for (int i = 0; i < LOADOUTS; i++) {
			int slot = i;
			Rectangle place = new Rectangle(x + i * (bw + gap), y, bw, px(64));
			boolean on = i == active;
			int count = trees.get(i).size();
			ui.box(place.x, place.y, bw, place.height, px(9), on ? 0xFF3A2D26 : s.overContent(place) ? HOVER : CARD, on ? ACCENT : EDGE);
			String small = count > 0 ? count + "/" + hotm.tokens() + " tokens" : "Empty";
			List<String> lines = ui.wrap(small, bw - px(4), 9, Weight.REGULAR);
			int numberY = place.y + (lines.size() > 1 ? px(20) : px(24));
			centered(String.valueOf(i + 1), (int) place.getCenterX(), numberY, 18, Weight.BOLD, on ? COUNT : TEXT);
			for (int l = 0; l < Math.min(2, lines.size()); l++) {
				centered(lines.get(l), (int) place.getCenterX(), numberY + px(21) + l * px(11), 9, Weight.REGULAR, on ? COUNT : MUTED);
			}
			s.next.add(new Control("~loadout:" + (i + 1), place, () -> switchTo(slot)));
		}
		y += px(64) + px(10);
		String info = "Loadout " + (active + 1) + " of 5 · Independent perks, powder totals and autosave." + (source[active] != null ? " " + source[active] : "");
		y = paragraph(info, x, y, w, 12, MUTED) + px(10);

		Map<String, Integer> tree = tree();
		long[] total = hotm.total(tree, coreBill[active]);
		List<String[]> stats = new ArrayList<>();
		stats.add(new String[] {"Tokens used / available", tree.size() + " / " + hotm.tokens()});
		for (int i = 0; i < 3; i++) stats.add(new String[] {hotm.powders().get(i), Library.number(total[i])});
		y = stats(stats, x, y, w) + px(10);
		int barH = px(6);
		ui.round(x, y, w, barH, barH / 2, 0xFF2A2A2F);
		if (!tree.isEmpty()) ui.round(x, y, Math.max(barH, w * tree.size() / hotm.tokens()), barH, barH / 2, ACCENT);
		y += barH + px(8);
		String core = (hotm.tokens() - tree.size()) + " tokens remaining · Fixed Core cost: 150,000 Mithril / 1,400,000 Gemstone / 3,000,000 Glacite"
				+ (coreBill[active] ? " (included above)" : " (excluded above)");
		y = paragraph(core, x, y, w, 11, MUTED) + px(10);

		List<String> label = ui.wrap("Include already-maxed Core powder in totals", w - px(54), 13, Weight.REGULAR);
		Rectangle check = new Rectangle(x, y, w, Math.max(px(38), label.size() * px(18) + px(16)));
		ui.box(check.x, check.y, w, check.height, px(9), s.overContent(check) ? HOVER : SURFACE, EDGE);
		s.checkbox(x + px(12), (int) check.getCenterY(), coreBill[active]);
		int line = check.y + (check.height - label.size() * px(18)) / 2 + px(9);
		for (String part : label) {
			ui.text(part, x + px(40), line, 13, Weight.REGULAR, TEXT);
			line += px(18);
		}
		s.next.add(new Control("~core-bill", check, () -> {
			coreBill[active] = !coreBill[active];
			save();
		}));
		y += check.height + px(10);
		Rectangle reset = smallButton("~reset", "Reset build", x, y + px(17), this::reset);
		int maxWidth = ui.textWidth("Max selected perks", 12, Weight.MEDIUM) + px(20);
		if (reset.x + reset.width + px(8) + maxWidth <= x + w) {
			smallButton("~max-all", "Max selected perks", reset.x + reset.width + px(8), y + px(17), this::maxAll);
		} else {
			y += px(40);
			smallButton("~max-all", "Max selected perks", x, y + px(17), this::maxAll);
		}
		return y + px(34);
	}

	/** Stat boxes two to a row, like the desktop's budget. */
	private int stats(List<String[]> stats, int x, int y, int w) {
		Ui ui = s.ui;
		int gap = px(8);
		int cw = (w - gap) / 2;
		for (int i = 0; i < stats.size(); i += 2) {
			int h = 0;
			for (int j = i; j < Math.min(stats.size(), i + 2); j++) h = Math.max(h, ui.wrap(stats.get(j)[0], cw - px(16), 11, Weight.MEDIUM).size());
			int boxH = px(8) + h * px(15) + px(4) + px(26) + px(8);
			for (int j = i; j < Math.min(stats.size(), i + 2); j++) {
				int cx = x + (j - i) * (cw + gap);
				ui.box(cx, y, cw, boxH, px(10), CARD, EDGE);
				int at = y + px(8);
				for (String part : ui.wrap(stats.get(j)[0], cw - px(16), 11, Weight.MEDIUM)) {
					ui.text(part, cx + px(8), at + px(7), 11, Weight.MEDIUM, MUTED);
					at += px(15);
				}
				int color = j == 0 ? TEXT : POWDER[(j - 1) % 3];
				String value = stats.get(j)[1];
				int size = 21;
				while (size > 13 && ui.textWidth(value, size, Weight.BOLD) > cw - px(16)) size--;
				ui.text(ui.cut(value, cw - px(16), size, Weight.BOLD), cx + px(8), y + px(8) + h * px(15) + px(4) + px(13), size, Weight.BOLD, color);
			}
			y += boxH + gap;
		}
		return y - gap;
	}

	private int paragraph(String text, int x, int y, int w, int size, int color) {
		for (String part : s.ui.wrap(text, w, size, Weight.REGULAR)) {
			s.ui.text(part, x, y + px(size * 0.6), size, Weight.REGULAR, color);
			y += px(size + 5);
		}
		return y;
	}

	private int presets(int x, int y, int w) {
		Ui ui = s.ui;
		Hotm.Preset preset = shownPreset();
		ui.text("HOTM X · CORE X · 25 TOKENS", x, y + px(7), 11, Weight.MEDIUM, MUTED);
		y += px(20);
		y = paragraphBold("Recommended HOTM Presets", x, y, w) + px(6);
		y = paragraph("Endgame targets: task-critical perks at max level; utility and connecting perks stay at level 1 unless maxed by default. "
				+ "Preview without changing your loadout. Powder is a target cost, not a balance check.", x, y, w, 12, MUTED) + px(10);
		ui.text("Select a build", x, y + px(8), 13, Weight.REGULAR, MUTED);
		y += px(20);
		Rectangle box = new Rectangle(x, y, w, px(37));
		ui.box(box.x, box.y, w, box.height, px(9), s.overContent(box) ? HOVER : SURFACE, choicesOpen ? ACCENT : EDGE);
		ui.text(ui.cut(preset.name(), w - px(36), 14, Weight.REGULAR), box.x + px(10), (int) box.getCenterY(), 14, Weight.REGULAR, TEXT);
		ui.text("▾", box.x + w - px(22), (int) box.getCenterY(), 14, Weight.REGULAR, MUTED);
		s.next.add(new Control("~preset-choose", box, () -> choicesOpen = !choicesOpen));
		if (!ui.dry) {
			choicesPlace = box;
			if (choicesOpen) s.over = this::drawChoices;
		}
		y += box.height + px(8);
		s.button("~preset-apply", "Apply to Loadout " + (active + 1), x, y + px(20), true, false, () -> apply(preset));
		y += px(40) + px(10);
		y = paragraph(preset.goal(), x, y, w, 13, LORE) + px(6);
		Hotm.Preset matched = matched();
		String current = "Current build: " + (matched != null ? matched.name() : tree().isEmpty() ? "Empty" : "Custom / edited");
		y = paragraph(current, x, y, w, 12, MUTED) + px(8);
		List<String[]> stats = new ArrayList<>();
		stats.add(new String[] {"Tokens", preset.levels().size() + " / " + hotm.tokens()});
		for (int i = 0; i < 3; i++) {
			stats.add(new String[] {hotm.powders().get(i), Library.number(preset.total().get(i) + (coreBill[active] ? hotm.coreCost().get(i) : 0))});
		}
		y = stats(stats, x, y, w) + px(10);
		y = paragraph("Recommended active ability: " + preset.ability() + " (level 2 with Core X; level 3 with Blue Cheese). Only one active ability at a time. "
				+ "Core powder is " + (coreBill[active] ? "included" : "excluded") + " in these totals.", x, y, w, 12, MUTED) + px(8);
		Rectangle all = new Rectangle(x, y, w, px(24));
		ui.text((allPerksOpen ? "▾ " : "▸ ") + "View all " + preset.levels().size() + " selected perks and levels", x, y + px(12), 12, Weight.MEDIUM, TEXT);
		s.next.add(new Control("~preset-all", all, () -> allPerksOpen = !allPerksOpen));
		y += px(28);
		if (allPerksOpen) {
			List<Hotm.Perk> chosen = hotm.perks().stream().filter(perk -> preset.levels().containsKey(perk.name()))
					.sorted((a, b) -> a.tier() != b.tier() ? a.tier() - b.tier() : a.x() - b.x()).toList();
			for (Hotm.Perk perk : chosen) {
				String role = preset.goals().contains(perk.name()) ? "priority" : preset.extra().contains(perk.name()) ? "utility" : "path";
				String text = perk.name() + " · " + preset.levels().get(perk.name()) + "/" + perk.max() + " (" + role + ")";
				boolean priority = role.equals("priority");
				int cw = Math.min(w, ui.textWidth(text, 11, Weight.REGULAR) + px(16));
				ui.box(x, y, cw, px(22), px(11), priority ? 0xFF2A1C12 : CARD, priority ? 0xFF6A4220 : EDGE);
				ui.text(ui.cut(text, cw - px(16), 11, Weight.REGULAR), x + px(8), y + px(11), 11, Weight.REGULAR, priority ? COUNT : LORE);
				y += px(26);
			}
			y += px(4);
		}
		if (!preset.skipped().isEmpty()) y = paragraph("Token limit prevented: " + String.join(", ", preset.skipped()) + ".", x, y, w, 12, MUTED) + px(6);
		return paragraph("Basis: " + preset.source() + ". Built from the available perk effects and local board model; not a measured best-in-slot "
				+ "guarantee for update 0.28. Perk costs follow the existing calculator. The most useful perks depend on tool, mining route and speed "
				+ "thresholds. Use Max selected perks below if you also want every utility perk fully upgraded.", x, y, w, 12, MUTED);
	}

	private int paragraphBold(String text, int x, int y, int w) {
		for (String part : s.ui.wrap(text, w, 16, Weight.BOLD)) {
			s.ui.text(part, x, y + px(11), 16, Weight.BOLD, TEXT);
			y += px(22);
		}
		return y;
	}

	/** The open list of presets, over the page. */
	private void drawChoices() {
		Ui ui = s.ui;
		List<Hotm.Preset> presets = hotm.presets();
		int row = px(30);
		int w = Math.max(choicesPlace.width, presets.stream().mapToInt(preset -> ui.textWidth(preset.name(), 14, Weight.REGULAR)).max().orElse(0) + px(24));
		int x = Math.min(choicesPlace.x, s.content.x + s.content.width - w - px(8));
		Rectangle box = new Rectangle(x, choicesPlace.y + choicesPlace.height + px(4), w, presets.size() * row + px(8));
		if (box.y + box.height > s.content.y + s.content.height) box.y = choicesPlace.y - px(4) - box.height;
		ui.box(box.x, box.y, box.width, box.height, px(10), 0xFF1C1C1F, EDGE);
		String shown = shownPreset().id();
		for (int i = 0; i < presets.size(); i++) {
			Hotm.Preset preset = presets.get(i);
			Rectangle place = new Rectangle(box.x + px(4), box.y + px(4) + i * row, box.width - px(8), row);
			boolean on = preset.id().equals(shown);
			if (on || place.contains(s.mouseX, s.mouseY)) ui.round(place.x, place.y, place.width, place.height, px(7), on ? 0xFF482A19 : HOVER);
			ui.text(preset.name(), place.x + px(10), (int) place.getCenterY(), 14, Weight.REGULAR, TEXT);
			s.popup.add(new Control("~preset:" + preset.id(), place, () -> {
				choice[active] = preset.id();
				choicesOpen = false;
				armed = null;
			}));
		}
	}

	// ---- The tooltip of a perk ----

	private record Line(String label, String value, int color) {
	}

	private void tooltip(Hotm.Perk perk) {
		Ui ui = s.ui;
		int level = level(perk);
		List<Object> parts = new ArrayList<>();
		boolean core = perk.kind().equals(Hotm.CORE);
		boolean ability = perk.kind().equals(Hotm.ABILITY);
		if (core) {
			parts.add(new Line("Level", "10 / 10 (fixed)", TEXT));
			parts.add(new Line("Effects", hotm.effect(perk.name(), 10), ON_TEXT));
			parts.add("Total Powder · 0 → 10");
			for (int i = 0; i < 3; i++) parts.add(new Line("Total", Library.number(hotm.coreCost().get(i)) + " " + hotm.powders().get(i), POWDER[i]));
			parts.add(new Line("Remaining", "0 (maxed in this calculator)", TEXT));
			parts.add(new Line("Budget", coreBill[active] ? "Included in loadout total" : "Excluded from loadout total", TEXT));
		} else if (ability) {
			parts.add(new Line("Status", level > 0 ? "Unlocked · effective Lv. 2" : "Locked · 1 token (+ path if required)", TEXT));
			parts.add(new Line("If selected", level > 0 ? hotm.effect(perk.name(), 2) : "Not unlocked", ON_TEXT));
			parts.add(new Line("With max Core (Lv. 2)", hotm.effect(perk.name(), 2), ON_TEXT));
			parts.add(new Line("With Blue Cheese (Lv. 3)", hotm.effect(perk.name(), 3), ON_TEXT));
			parts.add(new Line("Total Powder", "0 · token unlock", TEXT));
			parts.add(new Line("Remaining Powder", "0", TEXT));
			parts.add(new String[] {"Only one pickaxe ability can be selected in-game."});
		} else {
			parts.add(new Line("Level", level + " / " + perk.max() + (level == 0 ? " · Locked" : level == perk.max() ? " · MAX" : ""), TEXT));
			parts.add(new Line("Current effect", level > 0 ? hotm.effect(perk.name(), level) : "Not active", ON_TEXT));
			if (level < perk.max() && perk.max() > 1) {
				parts.add(new Line(level > 0 ? "Next level (" + (level + 1) + ")" : "At unlock (Lv. 1)", hotm.effect(perk.name(), level + 1), ON_TEXT));
			}
			if (level != perk.max() || perk.max() > 1) parts.add(new Line("Max level (" + perk.max() + ")", hotm.effect(perk.name(), perk.max()), ON_TEXT));
			parts.add("Powder costs");
			long spent = Hotm.cost(perk, level);
			long total = Hotm.cost(perk, perk.max());
			String powder = " " + hotm.powders().get(perk.powder());
			int color = POWDER[perk.powder()];
			parts.add(new Line("Invested", Library.number(spent) + powder, color));
			parts.add(new Line("Next level", Library.number(level < perk.max() ? Hotm.cost(perk, level + 1) - spent : 0) + powder, color));
			parts.add(new Line("Total · 0 → " + perk.max(), Library.number(total) + powder, color));
			parts.add(new Line("Remaining to max", Library.number(total - spent) + powder, color));
			if (level == 0) parts.add(new String[] {"Level 1 uses a token; connecting perks may need more tokens."});
			if (perk.max() > 1) parts.add(new String[] {"Base max level; Blue Cheese bonus not included in powder costs."});
		}
		int w = px(320);
		int labelW = px(118);
		int valueW = w - px(24) - labelW;
		// Measured first, then drawn.
		int h = px(12) + px(20) + px(18);
		for (Object part : parts) {
			if (part instanceof Line line) h += Math.max(1, ui.wrap(String.valueOf(line.value), valueW, 12, Weight.REGULAR).size()) * px(16) + px(3);
			else if (part instanceof String) h += px(22);
			else h += ui.wrap(((String[]) part)[0], w - px(24), 11, Weight.REGULAR).size() * px(15) + px(4);
		}
		h += px(8);
		int x = (int) Math.min(s.mouseX + px(16), ui.width - w - 4);
		int y = (int) Math.min(s.mouseY + px(16), ui.height - h - 4);
		if (y < 4) y = 4;
		ui.box(x, y, w, h, px(10), 0xF20E0E10, EDGE);
		int at = y + px(12);
		ui.text(perk.name(), x + px(12), at + px(9), 14, Weight.BOLD, TITLE);
		at += px(20);
		String kind = ability ? "Pickaxe Ability" : core ? "Permanent upgrade" : "Perk";
		ui.text("HOTM " + perk.tier() + " · " + kind, x + px(12), at + px(7), 11, Weight.MEDIUM, MUTED);
		at += px(18);
		for (Object part : parts) {
			if (part instanceof Line line) {
				ui.text(line.label, x + px(12), at + px(8), 11, Weight.REGULAR, MUTED);
				List<String> value = ui.wrap(String.valueOf(line.value), valueW, 12, Weight.REGULAR);
				for (String piece : value) {
					ui.text(piece, x + px(12) + labelW, at + px(8), 12, Weight.REGULAR, line.color);
					at += px(16);
				}
				if (value.isEmpty()) at += px(16);
				at += px(3);
			} else if (part instanceof String section) {
				ui.fill(x + px(12), at + px(5), w - px(24), Math.max(1, px(1)), EDGE);
				ui.text(section, x + px(12), at + px(14), 11, Weight.BOLD, COUNT);
				at += px(22);
			} else {
				for (String piece : ui.wrap(((String[]) part)[0], w - px(24), 11, Weight.REGULAR)) {
					ui.text(piece, x + px(12), at + px(7), 11, Weight.REGULAR, MUTED);
					at += px(15);
				}
				at += px(4);
			}
		}
	}
}
