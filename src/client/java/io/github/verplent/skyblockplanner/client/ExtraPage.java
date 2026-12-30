package io.github.verplent.skyblockplanner.client;

import static io.github.verplent.skyblockplanner.client.PlannerScreen.ACCENT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.CARD;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.DONE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.EDGE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.HOVER;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.MUTED;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.SURFACE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.TEXT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.TITLE;

import io.github.verplent.skyblockplanner.Library;
import io.github.verplent.skyblockplanner.Pages;
import io.github.verplent.skyblockplanner.client.Kit.Choice;
import io.github.verplent.skyblockplanner.client.PlannerScreen.Control;
import io.github.verplent.skyblockplanner.client.Ui.Weight;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/** The desktop planner's Nucleus Calculator, Kat pet care and Museum pages. */
final class ExtraPage {
	/** What the pages keep. */
	static final class Saved {
		String item = "Divan Fragment";
		double quantity = 24;
		boolean blessing;
		boolean roller;
		double mole;
		double bonus;
		String katText = "";
		String katType = "";
		boolean katOnly = true;
		Map<String, Boolean> museum = new HashMap<>();
		double museumXp;
		String museumText = "";
		String museumCategory = "";
		String museumSort = "path";
		boolean museumOpen;
	}

	/** A piece of a line of text, and its color. */
	private record Piece(String text, int color) {
	}

	static final List<String> KEYS = List.of("nucleus", "kat", "museum");
	/** The colors of the game's words, as the desktop shows them. */
	private static final Map<String, Integer> COLORS = Map.ofEntries(Map.entry("gold", 0xFFFFB84D), Map.entry("green", 0xFF6FE07A), Map.entry("aqua", 0xFF6FE3F2),
			Map.entry("light_purple", 0xFFF58AF0), Map.entry("yellow", 0xFFF7E463), Map.entry("red", 0xFFFF7474), Map.entry("blue", 0xFF8D9BFF),
			Map.entry("dark_purple", 0xFFCB7CF0), Map.entry("dark_green", 0xFF4FBF6A), Map.entry("dark_aqua", 0xFF38BFC9), Map.entry("dark_red", 0xFFE0606A),
			Map.entry("dark_gray", 0xFFA5A5AD));
	private static final Map<String, Integer> RARITY = Map.of("Common", 0xFFF1F3F5, "Uncommon", 0xFF66EF77, "Rare", 0xFF77AAFF, "Epic", 0xFFD2A0FF, "Legendary",
			0xFFFFC45C, "Mythic", 0xFFFF83EF, "Divine", 0xFF66F3FA, "Special", 0xFFFF7777);
	private static final Map<String, List<String>> CATEGORY_ICONS = Map.of("", List.of("GOLD_BLOCK"), "COMBAT", List.of("DIAMOND_SWORD"), "FARMING",
			List.of("GOLD_HOE", "GOLDEN_HOE"), "MINING", List.of("DIAMOND_PICKAXE"), "FISHING", List.of("FISHING_ROD"), "FORAGING", List.of("GOLD_AXE", "GOLDEN_AXE"),
			"DUNGEONEERING", List.of("TRIAL_KEY", "DUNGEON_CHEST_KEY"), "HUNTING", List.of("LEASH", "LEAD"));
	private static final List<String> CATEGORIES = List.of("", "COMBAT", "FARMING", "MINING", "FISHING", "FORAGING", "DUNGEONEERING", "HUNTING");
	private static final int TEAL = 0xFF5FE3D6;

	private final PlannerScreen s;
	private final Kit kit;
	private final Pages pages;
	private final Saved saved;
	private final Set<String> openPets = new HashSet<>();
	private Map<String, Boolean> undo;
	private Object oddsKey;
	private Pages.Odds odds;

	ExtraPage(PlannerScreen screen, Kit kit) {
		this.s = screen;
		this.kit = kit;
		this.pages = PlannerClient.pages();
		Saved loaded = screen.app.settings().get("extras", Saved.class);
		this.saved = loaded == null ? new Saved() : loaded;
		if (saved.museum == null) saved.museum = new HashMap<>();
		if (saved.item == null || !pages.lootNames().contains(saved.item)) saved.item = "Divan Fragment";
		if (saved.katText == null) saved.katText = "";
		if (saved.katType == null) saved.katType = "";
		if (saved.museumText == null) saved.museumText = "";
		if (saved.museumCategory == null) saved.museumCategory = "";
		if (saved.museumSort == null) saved.museumSort = "path";
	}

	Saved saved() {
		return saved;
	}

	private void save() {
		s.app.save("extras", saved);
	}

	private int px(double size) {
		return s.ui.px(size);
	}

	int draw(String key, int x, int y, int w) {
		return switch (key) {
			case "kat" -> kat(x, y, w);
			case "museum" -> museum(x, y, w);
			default -> nucleus(x, y, w);
		};
	}

	// ---- Parts ----

	private int hero(String eyebrow, int icon, String title, String text, int x, int y, int w) {
		Ui ui = s.ui;
		if (eyebrow != null) {
			ui.text(eyebrow, x, y + px(8), 12, Weight.MEDIUM, MUTED);
			y += px(20);
		}
		int box = px(42);
		int textX = x;
		if (icon >= 0) {
			ui.box(x, y, box, box, px(8), SURFACE, EDGE);
			ui.icon(icon, x + px(5), y + px(5), px(32));
			textX = x + box + px(10);
		}
		ui.text(ui.cut(title, w - (textX - x), 28, Weight.BOLD), textX, y + box / 2, 28, Weight.BOLD, TITLE);
		y += box + px(6);
		if (text != null) y = kit.paragraph(text, x, y, w, 14, Weight.REGULAR, MUTED);
		return y + px(20);
	}

	private int entryIcon(String id) {
		Library.Entry entry = s.library.get(id);
		return entry == null || entry.icon() == null ? -1 : entry.icon();
	}

	/** Words in colors, wrapped at the width. Returns where it ends. */
	private int rich(List<Piece> pieces, int x, int y, int w, int size) {
		Ui ui = s.ui;
		int line = px(Math.round(size * 1.5));
		int at = x;
		int space = ui.textWidth(" ", size, Weight.REGULAR);
		boolean any = false;
		for (Piece piece : pieces) {
			String[] words = piece.text().split("(?<= )");
			for (String word : words) {
				if (word.isEmpty()) continue;
				String bare = word.stripTrailing();
				int ww = ui.textWidth(bare, size, Weight.REGULAR);
				if (at > x && at + ww > x + w) {
					at = x;
					y += line;
				}
				ui.text(bare, at, y + line / 2, size, Weight.REGULAR, piece.color());
				at += ww + (word.endsWith(" ") ? space : 0);
				any = true;
			}
		}
		return any ? y + line : y;
	}

	private static int color(String name, int otherwise) {
		return name == null ? otherwise : COLORS.getOrDefault(name, otherwise);
	}

	// ---- Nucleus Calculator ----

	private Pages.Odds odds() {
		Object key = List.of(saved.item, (int) saved.quantity, saved.blessing, saved.roller, saved.mole, saved.bonus);
		if (!key.equals(oddsKey)) {
			oddsKey = key;
			odds = pages.odds(saved.item, (int) Math.max(1, Math.floor(saved.quantity)), saved.blessing, saved.roller, saved.mole, saved.bonus);
		}
		return odds;
	}

	private int nucleus(int x, int y, int w) {
		y = hero("Planning / probabilities", s.library.navIcon("Nucleus Calculator"), "Nucleus Calculator", "Loot planning for Ironman · base RNG without selected RNG Meter.", x, y, w);
		return kit.card(x, y, w, top -> {
			int in = x + px(20);
			int iw = w - px(40);
			List<Choice> items = pages.lootNames().stream().map(n -> new Choice(n, n)).toList();
			int at = kit.grid(2, 260, in, top, iw, (i, cx, cy, cw) -> i == 0 ? kit.select("nucleus:item", "Target item", items, saved.item, cx, cy, cw, value -> {
				saved.item = value;
				save();
			}) : kit.number("nucleus:quantity", "Target quantity", saved.quantity, cx, cy, cw, value -> {
				saved.quantity = Math.clamp(Math.floor(value), 1, 1_000_000);
				save();
			})) + px(10);
			at = kit.grid(4, 200, in, at, iw, (i, cx, cy, cw) -> switch (i) {
				case 0 -> kit.check("nucleus:blessing", saved.blessing, "Miner's Blessing (+1)", null, cx, cy + px(30), cw, () -> {
					saved.blessing = !saved.blessing;
					save();
				});
				case 1 -> kit.check("nucleus:roller", saved.roller, "High Roller (+1)", null, cx, cy + px(30), cw, () -> {
					saved.roller = !saved.roller;
					save();
				});
				case 2 -> kit.number("nucleus:mole", "Mole level (0–100)", saved.mole, cx, cy, cw, value -> {
					saved.mole = Math.clamp(value, 0, 100);
					save();
				});
				default -> kit.number("nucleus:bonus", "Extra roll chance (%)", saved.bonus, cx, cy, cw, value -> {
					saved.bonus = Math.clamp(value, 0, 65);
					save();
				});
			}) + px(16);
			Pages.Odds o = odds();
			List<String[]> stats = new ArrayList<>();
			stats.add(new String[] {"Expected-value runs", Library.number(o.estimate())});
			stats.add(new String[] {"Items per run", String.format(Locale.ROOT, "%.5g", o.perRun())});
			stats.add(new String[] {"Average loot rolls", String.format(Locale.ROOT, "%.2f", o.rolls())});
			if (o.half() >= 0) {
				stats.add(new String[] {"Chance at estimated runs", String.format(Locale.ROOT, "%.1f%%", 100 * o.atEstimate())});
				stats.add(new String[] {"50% chance", Library.number(o.half())});
				stats.add(new String[] {"90% chance", Library.number(o.most())});
				stats.add(new String[] {"95% chance", Library.number(o.nearly())});
			}
			at = kit.grid(stats.size(), 150, in, at, iw, (i, cx, cy, cw) -> stat(stats.get(i)[0], stats.get(i)[1], cx, cy, cw)) + px(14);
			return kit.small("Expected-value estimate = quantity / expected loot per run. Confidence estimates use a compound loot-roll distribution (14–20 base rolls, independent bonus rolls). RNG Meter, unique-crystal restrictions and any other conditional rolls are not modeled. Guaranteed Fine Gemstones are included. Jade Dye replaces a roll. Confidence shown for targets up to 200; larger targets show expected-value estimate only.",
					in, at, iw);
		});
	}

	private int stat(String label, String value, int x, int y, int w) {
		Ui ui = s.ui;
		int h = px(74);
		ui.box(x, y, w, h, px(10), CARD, EDGE);
		ui.text(ui.cut(label, w - px(24), 11, Weight.MEDIUM), x + px(12), y + px(20), 11, Weight.MEDIUM, MUTED);
		ui.text(ui.cut(value, w - px(24), 20, Weight.BOLD), x + px(12), y + px(48), 20, Weight.BOLD, TITLE);
		return y + h;
	}

	// ---- Kat pet care ----

	private boolean katMatches(Pages.Pet pet) {
		if (!saved.katType.isEmpty() && !saved.katType.equals(pet.type())) return false;
		if (saved.katOnly && Pages.upgrades(pet).isEmpty()) return false;
		String text = saved.katText.trim().toLowerCase(Locale.ROOT);
		if (text.isEmpty()) return true;
		StringBuilder words = new StringBuilder(pet.name()).append(" pet ").append(pet.type());
		for (Pages.Rarity r : pet.rarities()) {
			if (r.other() != null) words.append(' ').append(r.other());
			if (r.kat() != null) for (var item : r.kat().items()) words.append(' ').append(item.getKey());
		}
		return words.toString().toLowerCase(Locale.ROOT).contains(text);
	}

	private int kat(int x, int y, int w) {
		y = hero(null, s.library.navIcon("Kat pet care"), "Kat pet care", "What Kat needs to upgrade each pet. Click a pet for its stats and bonus effects.", x, y, w);
		y = kit.card(x, y, w, top -> {
			int in = x + px(20);
			int iw = w - px(40);
			int at = top;
			List<List<Piece>> notes = List.of(
					List.of(p("Kat is in the "), p("Hub", "green"), p(" at "), p("10.5 / 72 / -53.5", "aqua"), p(" and takes care of "), p("one pet", "green"), p(" at a time.")),
					List.of(p("The "), p("coins", "gold"), p(" cost drops by "), p("0.3%", "green"), p(" per pet level, up to "), p("30%", "green"), p(" at level 100.")),
					List.of(p("A "), p("Kat Flower", "light_purple"), p(" skips "), p("1 day", "yellow"), p(", a "), p("Kat Bouquet", "light_purple"), p(" skips "),
							p("5 days", "yellow"), p(". The "), p("Kiwi Shard", "light_purple"), p(" attribute saves up to "), p("10%", "green"), p(" of the time.")),
					List.of(p("The pet keeps its "), p("XP", "aqua"), p(", so its "), p("level", "aqua"), p(" can drop after an upgrade.")));
			for (List<Piece> note : notes) {
				s.ui.text("•", in + px(4), at + px(10), 14, Weight.BOLD, MUTED);
				at = rich(note, in + px(20), at, iw - px(20), 14) + px(2);
			}
			return at;
		}) + px(16);
		List<Pages.Pet> pets = pages.pets().stream().filter(this::katMatches).sorted(Comparator.comparing(pet -> !pet.name().toLowerCase(Locale.ROOT)
				.contains(saved.katText.trim().toLowerCase(Locale.ROOT)))).toList();
		// The filters.
		int filterY = y;
		Set<String> types = new TreeSet<>();
		for (Pages.Pet pet : pages.pets()) types.add(pet.type());
		List<Choice> typeChoices = new ArrayList<>();
		typeChoices.add(new Choice("", "All types"));
		for (String type : types) typeChoices.add(new Choice(type, type));
		boolean allOpen = !pets.isEmpty() && pets.stream().allMatch(pet -> openPets.contains(pet.name()));
		int searchW = Math.max(px(200), w - px(160) - px(260) - px(150) - 3 * px(10));
		kit.textBox("kat", "Find a pet or an upgrade item…", saved.katText, x, filterY, searchW, value -> saved.katText = value);
		int bx = x + searchW + px(10);
		kit.select("kat:type", null, typeChoices, saved.katType, bx, filterY, px(160), value -> {
			saved.katType = value;
			save();
		});
		bx += px(170);
		kit.check("kat:only", saved.katOnly, "Only pets Kat can upgrade", null, bx, filterY, px(260), () -> {
			saved.katOnly = !saved.katOnly;
			save();
		});
		bx += px(270);
		kit.smallButton("~kat:all", allOpen ? "Hide all stats" : "Show all stats", bx, filterY + px(2), false, () -> {
			for (Pages.Pet pet : pets) {
				if (allOpen) openPets.remove(pet.name());
				else openPets.add(pet.name());
			}
		});
		y = filterY + px(41) + px(10);
		y = kit.small(pets.size() + (pets.size() == 1 ? " pet" : " pets"), x, y, w) + px(8);
		return katTable(pets, x, y, w);
	}

	private static Piece p(String text) {
		return new Piece(text, TEXT);
	}

	private static Piece p(String text, String color) {
		return new Piece(text, color(color, TEXT));
	}

	private int katTable(List<Pages.Pet> pets, int x, int y, int w) {
		Ui ui = s.ui;
		int petW = Math.max(px(200), w / 6);
		int cellW = (w - petW) / 5;
		// The head.
		int headH = px(58);
		ui.fill(x, y, w, headH, 0xFF29292D);
		ui.text("Pet", x + px(10), y + px(18), 14, Weight.BOLD, TEXT);
		for (int i = 1; i < Pages.RARITIES.size(); i++) {
			String to = Pages.RARITIES.get(i);
			int cx = x + petW + (i - 1) * cellW + px(10);
			ui.text("to ", cx, y + px(18), 12, Weight.REGULAR, MUTED);
			ui.text(to, cx + ui.textWidth("to ", 12, Weight.REGULAR), y + px(18), 14, Weight.BOLD, RARITY.get(to));
			ui.text("Taming " + Pages.TAMING.get(to), cx, y + px(40), 12, Weight.REGULAR, MUTED);
		}
		y += headH;
		for (Pages.Pet pet : pets) {
			int top = y;
			// Only rows that can be seen are drawn; their height is still counted.
			boolean seen = top < s.content.y + s.content.height && top + px(400) > s.content.y;
			boolean was = ui.dry;
			if (!seen) ui.dry = true;
			List<Control> real = s.next;
			if (!seen) s.next = new ArrayList<>();
			int bottom = katRow(pet, x, y, w, petW, cellW);
			if (!seen) {
				ui.dry = was;
				s.next = real;
			}
			ui.fill(x, bottom, w, Math.max(1, px(1)), EDGE);
			y = bottom + Math.max(1, px(1));
			if (openPets.contains(pet.name())) y = katDetails(pet, x + px(10), y + px(8), w - px(20)) + px(10);
		}
		return y;
	}

	private int katRow(Pages.Pet pet, int x, int y, int w, int petW, int cellW) {
		Ui ui = s.ui;
		int bottom = y + px(56);
		List<Pages.Rarity> steps = Pages.upgrades(pet);
		Pages.Rarity special = steps.stream().filter(r -> !Pages.RARITIES.contains(r.name())).findFirst().orElse(null);
		if (steps.isEmpty()) {
			ui.text("Kat can’t upgrade this pet.", x + petW + px(10), y + px(28), 12, Weight.REGULAR, MUTED);
		} else if (special != null) {
			int cx = x + petW + px(10);
			ui.text(special.name(), cx, y + px(18), 14, Weight.BOLD, RARITY.getOrDefault(special.name(), TEXT));
			bottom = Math.max(bottom, cost(special.kat(), cx, y + px(32), w - petW - px(20)) + px(8));
		} else {
			for (int i = 1; i < Pages.RARITIES.size(); i++) {
				String to = Pages.RARITIES.get(i);
				int cx = x + petW + (i - 1) * cellW + px(10);
				Pages.Rarity step = steps.stream().filter(r -> r.name().equals(to)).findFirst().orElse(null);
				if (step == null) ui.text("–", cx, y + px(28), 12, Weight.REGULAR, MUTED);
				else bottom = Math.max(bottom, cost(step.kat(), cx, y + px(10), cellW - px(20)) + px(10));
			}
		}
		// The pet: its picture, name and type, which opens its stats.
		Rectangle place = new Rectangle(x, y, petW, bottom - y);
		boolean open = openPets.contains(pet.name());
		if (s.overContent(place) && !ui.dry) ui.round(x + px(2), y + px(2), petW - px(4), bottom - y - px(4), px(8), HOVER);
		int icon = entryIcon(pet.rarities().getLast().id());
		if (icon >= 0) ui.icon(icon, x + px(10), y + (bottom - y - px(28)) / 2, px(28));
		int textX = x + px(46);
		ui.text(ui.cut(pet.name(), petW - px(60), 14, Weight.BOLD), textX, y + (bottom - y) / 2 - px(8), 14, Weight.BOLD, open ? ACCENT : TEXT);
		ui.text(ui.cut(pet.type(), petW - px(60), 12, Weight.REGULAR), textX, y + (bottom - y) / 2 + px(10), 12, Weight.REGULAR, MUTED);
		s.next.add(new Control("~pet:" + pet.name(), place, () -> {
			if (!openPets.remove(pet.name())) openPets.add(pet.name());
		}));
		return bottom;
	}

	/** Kat's price: coins, items with their pictures, and the time. Returns where it ends. */
	private int cost(Pages.Cost cost, int x, int y, int w) {
		Ui ui = s.ui;
		int at = y;
		if (cost.coins() > 0) {
			ui.text(ui.cut(Library.number(cost.coins()) + " coins", w, 13, Weight.MEDIUM), x, at + px(9), 13, Weight.MEDIUM, COLORS.get("gold"));
			at += px(20);
		}
		for (var item : cost.items()) {
			String id = pages.material(item.getKey());
			int icon = id == null ? -1 : entryIcon(id);
			int textX = x;
			if (icon >= 0) {
				ui.icon(icon, x, at, px(18));
				textX += px(22);
			}
			String text = Library.number(item.getValue()) + " × " + item.getKey();
			List<String> lines = ui.wrap(text, w - (textX - x), 13, Weight.REGULAR);
			Rectangle place = new Rectangle(x, at, w, lines.size() * px(18));
			boolean over = id != null && s.overContent(place);
			for (String line : lines) {
				ui.text(line, textX, at + px(9), 13, Weight.REGULAR, over ? ACCENT : TEXT);
				at += px(18);
			}
			if (id != null) s.next.add(new Control("~entry:" + id, place, () -> s.openEntry(id)));
			at += px(2);
		}
		ui.text("⏱ " + Pages.duration(cost.seconds()), x, at + px(9), 12, Weight.REGULAR, MUTED);
		return at + px(18);
	}

	private int katDetails(Pages.Pet pet, int x, int y, int w) {
		Ui ui = s.ui;
		Pages.Rarity firstRow = pet.rarities().getFirst();
		int first = firstRow.first();
		int last = firstRow.last();
		boolean same = first == last;
		int rarityW = px(130);
		int statW = Math.max(px(170), w / 5);
		int columns = same ? 1 : 2;
		int effectX = x + rarityW + columns * statW;
		int effectW = x + w - effectX - px(10);
		ui.fill(x, y, w, px(38), 0xFF29292D);
		ui.text("Rarity", x + px(10), y + px(19), 13, Weight.BOLD, TEXT);
		if (!same) ui.text("Stats at level " + first, x + rarityW + px(10), y + px(19), 13, Weight.BOLD, TEXT);
		ui.text("Stats at level " + last, x + rarityW + (columns - 1) * statW + px(10), y + px(19), 13, Weight.BOLD, TEXT);
		ui.text(ui.cut(same ? "Bonus effects" : "Bonus effects, level " + first + " → " + last, effectW, 13, Weight.BOLD), effectX + px(10), y + px(19), 13, Weight.BOLD,
				TEXT);
		y += px(38);
		for (Pages.Rarity r : pet.rarities()) {
			int top = y + px(10);
			int bottom = top;
			ui.text(r.name(), x + px(10), top + px(9), 13, Weight.BOLD, RARITY.getOrDefault(r.name(), TEXT));
			if (r.other() != null) bottom = Math.max(bottom, kit.small(r.other(), x + px(10), top + px(20), rarityW - px(20)));
			for (int c = 0; c < columns; c++) {
				boolean lastColumn = c == columns - 1;
				int cx = x + rarityW + c * statW + px(10);
				int at = top;
				if (r.stats().isEmpty()) {
					ui.text("None", cx, at + px(9), 12, Weight.REGULAR, MUTED);
					at += px(18);
				}
				for (Pages.Stat stat : r.stats()) {
					String value = lastColumn ? stat.to() : stat.from();
					ui.text(ui.cut(stat.name(), statW - px(80), 13, Weight.REGULAR), cx, at + px(9), 13, Weight.REGULAR, color(stat.color(), TEXT));
					ui.text(value, cx + statW - px(20) - ui.textWidth(value, 13, Weight.BOLD), at + px(9), 13, Weight.BOLD, TEXT);
					at += px(18);
				}
				bottom = Math.max(bottom, at);
			}
			int at = top;
			for (Pages.Ability a : r.abilities()) {
				ui.text(ui.cut(a.name(), effectW - px(10), 13, Weight.BOLD), effectX + px(10), at + px(9), 13, Weight.BOLD, COLORS.get("gold"));
				at += px(18);
				List<Piece> pieces = new ArrayList<>();
				for (Pages.Part part : a.text()) {
					if (part.last() == null) pieces.add(new Piece(part.words(), color(part.color(), 0xFFD3D3D9)));
					else pieces.add(new Piece(part.words() + " → " + part.last(), color(part.color() == null ? "green" : part.color(), TEXT)));
				}
				at = rich(pieces, effectX + px(10), at, effectW - px(10), 12) + px(6);
			}
			bottom = Math.max(bottom, at) + px(8);
			ui.fill(x, bottom, w, Math.max(1, px(1)), 0xFF26262A);
			y = bottom + Math.max(1, px(1));
		}
		if (first == 100 && last == 200) y = kit.small("This pet is an egg until level 100. It has no stats or effects at level 1.", x, y + px(6), w);
		if (same) y = kit.small("This pet has the same stats at every level.", x, y + px(6), w);
		return y;
	}

	// ---- Museum ----

	private boolean own(String key) {
		return Boolean.TRUE.equals(saved.museum.get(key));
	}

	private static String words(String id) {
		if (id == null || id.isEmpty()) return "All";
		String lower = id.toLowerCase(Locale.ROOT).replace('_', ' ');
		StringBuilder out = new StringBuilder();
		for (String part : lower.split(" ")) {
			if (!out.isEmpty()) out.append(' ');
			if (!part.isEmpty()) out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
		}
		return out.toString();
	}

	private List<Pages.Donation> found() {
		String text = saved.museumText.trim().toLowerCase(Locale.ROOT);
		List<Pages.Donation> list = new ArrayList<>();
		for (Pages.Donation d : pages.donations()) {
			if (!saved.museumCategory.isEmpty() && !saved.museumCategory.equals(d.category())) continue;
			if (saved.museumOpen && pages.done(d, this::own)) continue;
			if (!text.isEmpty()) {
				StringBuilder all = new StringBuilder(d.name()).append('\n').append(d.key());
				for (String id : d.ids()) {
					Library.Entry entry = s.library.get(id);
					if (entry != null) all.append('\n').append(entry.n());
				}
				if (!all.toString().toLowerCase(Locale.ROOT).contains(text)) continue;
			}
			list.add(d);
		}
		if (saved.museumSort.equals("xp")) list.sort(Comparator.comparingInt(Pages.Donation::xp).reversed());
		if (saved.museumSort.equals("name")) list.sort(Comparator.comparing(Pages.Donation::name, String.CASE_INSENSITIVE_ORDER));
		return list;
	}

	private int museum(int x, int y, int w) {
		y = hero(null, s.library.navIcon("Museum"), "Museum", "Everything you can donate and the SkyBlock XP it gives. 100 XP is one SkyBlock level.", x, y, w);
		y = kit.card(x, y, w, top -> {
			s.ui.text("Your progress is kept by ticks", x + px(20), top + px(9), 14, Weight.BOLD, TEXT);
			return kit.small("Tick what you have donated, or type the Museum XP your SkyBlock level menu shows. Your museum does not fill in from your profile in the game yet.",
					x + px(20), top + px(24), w - px(40));
		}) + px(16);
		List<Pages.Donation> all = pages.donations();
		int allXp = Pages.xp(all);
		y = kit.card(x, y, w, top -> progress(all, allXp, x + px(20), top, w - px(40))) + px(16);
		y = kit.grid(CATEGORIES.size(), 200, x, y, w, (i, cx, cy, cw) -> category(CATEGORIES.get(i), cx, cy, cw)) + px(16);
		// The filters.
		int searchW = Math.max(px(200), w - px(200) - px(200) - 2 * px(10));
		kit.textBox("museum", "Find an item or a set…", saved.museumText, x, y, searchW, value -> saved.museumText = value);
		List<Choice> sorts = List.of(new Choice("path", "Progression path"), new Choice("xp", "Most XP first"), new Choice("name", "Name"));
		kit.select("museum:sort", null, sorts, saved.museumSort, x + searchW + px(10), y, px(200), value -> {
			saved.museumSort = value;
			save();
		});
		kit.check("museum:open", saved.museumOpen, "Not donated yet", null, x + searchW + px(220), y, px(200), () -> {
			saved.museumOpen = !saved.museumOpen;
			save();
		});
		y += px(41) + px(12);
		List<Pages.Donation> list = found();
		int left = Pages.xp(list.stream().filter(d -> !pages.done(d, this::own)).toList());
		s.ui.text(Library.number(list.size()) + (list.size() == 1 ? " entry" : " entries") + " · " + Library.number(left) + " XP left in this list", x, y + px(18), 12,
				Weight.REGULAR, MUTED);
		Rectangle tick = kit.smallButton("~museum:tick", "Tick all shown", x + w - px(130), y, false, () -> {
			undo = new HashMap<>(saved.museum);
			for (Pages.Donation d : list) saved.museum.put(d.key(), true);
			save();
		});
		if (undo != null) kit.smallButton("~museum:undo", "Undo", tick.x - px(80), y, false, () -> {
			saved.museum = undo;
			undo = null;
			save();
		});
		y += px(36) + px(10);
		y = list(list, x, y, w) + px(10);
		return kit.small("A set is donated as a whole. Special items can be donated too, but give no XP, so they are not listed.", x, y, w);
	}

	private int progress(List<Pages.Donation> all, int allXp, int x, int y, int w) {
		Ui ui = s.ui;
		List<Pages.Donation> done = all.stream().filter(d -> pages.done(d, this::own)).toList();
		int ticks = Pages.xp(done);
		int game = saved.museumXp > 0 && saved.museumXp <= allXp ? (int) saved.museumXp : 0;
		int now = Math.max(game, ticks);
		int reached = Math.min(Pages.MILESTONES, now / Pages.PER_MILESTONE);
		ui.text("Progress", x, y + px(12), 16, Weight.BOLD, TEXT);
		String count = Library.number(done.size()) + " / " + Library.number(all.size()) + (now > ticks ? " ticked" : " donated");
		ui.text(count, x + w - ui.textWidth(count, 18, Weight.BOLD), y + px(12), 18, Weight.BOLD, TITLE);
		y += px(34);
		bar(x, y, w, (double) now / allXp);
		y += px(8) + px(14);
		String[][] facts = {{"SkyBlock XP", Library.number(now) + " / " + Library.number(allXp)},
				{"SkyBlock levels", String.format(Locale.ROOT, "%.2f / %.2f", now / 100.0, allXp / 100.0)}, {"Milestone", reached + " / " + Pages.MILESTONES}};
		y = kit.grid(3, 180, x, y, w, (i, cx, cy, cw) -> {
			ui.text(facts[i][0], cx, cy + px(8), 12, Weight.REGULAR, MUTED);
			ui.text(facts[i][1], cx, cy + px(30), 20, Weight.BOLD, TITLE);
			return cy + px(44);
		}) + px(8);
		int fieldW = Math.min(px(260), w);
		int fieldEnd = kit.number("museum:xp", "Museum XP in the game", saved.museumXp, x, y, fieldW, value -> {
			saved.museumXp = Math.min(allXp, Math.floor(value));
			save();
		});
		int off = game - ticks;
		String note = game == 0 ? "Your SkyBlock level menu shows it under Museum Donations. With it, the total here is always right."
				: off > 0 ? "Your ticks add up to " + Library.number(ticks) + " XP, so " + Library.number(off) + " XP of donations are not ticked yet."
				: off < 0 ? "Your ticks add up to " + Library.number(ticks) + " XP, which is more. Update the number after you donate, or untick what you have not donated."
				: "Your ticks match it.";
		int noteEnd = kit.small(note, x + fieldW + px(16), y + px(36), w - fieldW - px(16));
		y = Math.max(fieldEnd, noteEnd) + px(8);
		y = kit.small(Pages.nextMilestone(now, allXp), x, y, w) + px(10);
		int reachedNow = reached;
		return kit.fold("museum:milestones", "All milestones and rewards", x, y, w, top -> {
			int at = kit.small("Every 100 XP is a milestone. Each one gives +1% Bits and +2% bank interest. These give more:", kit.inX(x), top + px(8), kit.inW(w)) + px(6);
			for (var reward : Pages.REWARDS.entrySet()) {
				boolean got = reward.getKey() <= reachedNow;
				ui.text(String.valueOf(reward.getKey()), kit.inX(x), at + px(10), 14, Weight.BOLD, got ? DONE : TEXT);
				String xp = Library.number(reward.getKey() * Pages.PER_MILESTONE) + " XP";
				int xpW = ui.textWidth(xp, 12, Weight.REGULAR);
				ui.text(ui.cut(reward.getValue(), kit.inW(w) - px(40) - xpW - px(12), 14, Weight.REGULAR), kit.inX(x) + px(40), at + px(10), 14, Weight.REGULAR,
						got ? DONE : TEXT);
				ui.text(xp, kit.inX(x) + kit.inW(w) - xpW, at + px(10), 12, Weight.REGULAR, MUTED);
				at += px(26);
			}
			return at;
		});
	}

	private void bar(int x, int y, int w, double share) {
		s.ui.round(x, y, w, px(8), px(4), 0xFF2A2A2E);
		int fill = (int) Math.round(w * Math.clamp(share, 0, 1));
		if (fill > 0) s.ui.round(x, y, Math.max(px(8), fill), px(8), px(4), ACCENT);
	}

	private int category(String id, int x, int y, int w) {
		Ui ui = s.ui;
		List<Pages.Donation> list = id.isEmpty() ? pages.donations() : pages.donations().stream().filter(d -> id.equals(d.category())).toList();
		List<Pages.Donation> done = list.stream().filter(d -> pages.done(d, this::own)).toList();
		int h = px(66);
		Rectangle place = new Rectangle(x, y, w, h);
		boolean on = saved.museumCategory.equals(id);
		ui.box(x, y, w, h, px(10), s.overContent(place) ? HOVER : CARD, on ? ACCENT : EDGE);
		int textX = x + px(12);
		for (String icon : CATEGORY_ICONS.getOrDefault(id, List.of())) {
			int index = entryIcon(icon);
			if (index >= 0) {
				ui.icon(index, x + px(12), y + px(10), px(24));
				textX = x + px(44);
				break;
			}
		}
		ui.text(words(id), textX, y + px(18), 14, Weight.BOLD, TEXT);
		String line = done.size() + " / " + list.size() + " · " + Library.number(Pages.xp(done)) + " / " + Library.number(Pages.xp(list)) + " XP";
		ui.text(ui.cut(line, w - (textX - x) - px(8), 12, Weight.REGULAR), textX, y + px(36), 12, Weight.REGULAR, MUTED);
		bar(x + px(12), y + h - px(16), w - px(24), (double) Pages.xp(done) / Math.max(1, Pages.xp(list)));
		s.next.add(new Control("~museum:category:" + id, place, () -> saved.museumCategory = id));
		return y + h;
	}

	private int list(List<Pages.Donation> list, int x, int y, int w) {
		Ui ui = s.ui;
		if (list.isEmpty()) return kit.small("Nothing matches.", x, y, w);
		int row = px(58);
		int pad = px(8);
		int top = y;
		int bottom = y + list.size() * row + 2 * pad;
		ui.box(x, top, w, bottom - top, px(12), CARD, EDGE);
		int from = Math.max(0, (s.content.y - top - pad) / row - 1);
		int to = Math.min(list.size(), (s.content.y + s.content.height - top - pad) / row + 2);
		for (int i = from; i < to; i++) {
			Pages.Donation d = list.get(i);
			int ry = top + pad + i * row;
			donation(d, x + px(12), ry, w - px(24), row);
		}
		return bottom;
	}

	private void donation(Pages.Donation d, int x, int y, int w, int h) {
		Ui ui = s.ui;
		Pages.Donation upgrade = pages.through(d, this::own);
		boolean done = own(d.key()) || upgrade != null;
		int middle = y + h / 2;
		if (done) ui.round(x - px(4), y + px(2), w + px(8), h - px(4), px(8), 0xFF17201A);
		s.checkbox(x + px(2), middle, done);
		if (upgrade == null) s.next.add(new Control("~donated:" + d.key(), new Rectangle(x, middle - px(12), px(24), px(24)), () -> {
			if (own(d.key())) saved.museum.remove(d.key());
			else saved.museum.put(d.key(), true);
			undo = null;
			save();
		}));
		int at = x + px(34);
		String first = d.ids().getFirst();
		int icon = entryIcon(first);
		if (icon >= 0) ui.icon(icon, at, middle - px(14), px(28));
		at += px(38);
		int gain = pages.gain(d, this::own);
		String plus = "+" + d.xp() + " XP";
		int plusW = ui.textWidth(plus, 14, Weight.BOLD);
		ui.text(plus, x + w - plusW, middle - (gain > d.xp() ? px(8) : 0), 14, Weight.BOLD, TEAL);
		if (gain > d.xp()) {
			String more = "+" + gain + " with earlier tiers";
			ui.text(more, x + w - ui.textWidth(more, 11, Weight.REGULAR), middle + px(11), 11, Weight.REGULAR, MUTED);
		}
		// The pieces of a set.
		int right = x + w - Math.max(plusW, px(130)) - px(12);
		if (d.ids().size() > 1) {
			int pieces = Math.min(d.ids().size(), 6);
			int px0 = right - pieces * px(26);
			for (int i = 0; i < pieces; i++) {
				String id = d.ids().get(i);
				int pieceIcon = entryIcon(id);
				Rectangle place = new Rectangle(px0 + i * px(26), middle - px(12), px(24), px(24));
				if (s.overContent(place)) ui.round(place.x - px(1), place.y - px(1), place.width + px(2), place.height + px(2), px(4), HOVER);
				if (pieceIcon >= 0) ui.icon(pieceIcon, place.x, place.y, px(24));
				s.next.add(new Control("~entry:" + id, place, () -> s.openEntry(id)));
			}
			right = px0 - px(10);
		}
		List<String> notes = new ArrayList<>();
		notes.add(words(d.category()));
		if (d.ids().size() > 1) notes.add(d.ids().size() + " pieces");
		if (upgrade != null) notes.add("Counts through " + upgrade.name());
		else if (d.upper() != null && !done && pages.donation(d.upper()) != null) notes.add(pages.donation(d.upper()).name() + " counts for this too");
		Rectangle name = new Rectangle(at, y, right - at, h);
		boolean over = s.overContent(name);
		ui.text(ui.cut(d.name(), right - at, 14, Weight.BOLD), at, middle - px(8), 14, Weight.BOLD, over ? ACCENT : TEXT);
		ui.text(ui.cut(String.join(" · ", notes), right - at, 12, Weight.REGULAR), at, middle + px(11), 12, Weight.REGULAR, MUTED);
		s.next.add(new Control("~entry:" + first, name, () -> s.openEntry(first)));
	}

	static boolean has(String key) {
		return KEYS.contains(key);
	}

	static String label(String key) {
		return Objects.requireNonNull(new LinkedHashMap<>(Map.of("nucleus", "Nucleus Calculator", "kat", "Kat pet care", "museum", "Museum")).get(key));
	}
}
