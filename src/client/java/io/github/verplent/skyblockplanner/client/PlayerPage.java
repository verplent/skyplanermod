package io.github.verplent.skyblockplanner.client;

import static io.github.verplent.skyblockplanner.client.PlannerScreen.ACCENT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.CARD;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.COUNT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.EDGE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.HOVER;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.LORE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.MUTED;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.SURFACE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.TEXT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.TITLE;

import com.google.common.collect.ImmutableMultimap;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import io.github.verplent.skyblockplanner.Library;
import io.github.verplent.skyblockplanner.Networth;
import io.github.verplent.skyblockplanner.PlayerData;
import io.github.verplent.skyblockplanner.client.PlannerScreen.Control;
import io.github.verplent.skyblockplanner.client.Ui.Weight;
import java.awt.Rectangle;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.PlayerSkin;

/**
 * The desktop planner's Player inspector: any player's SkyBlock stats, from the same keyless player service as the
 * Stray mod. A HOTM tree of the player goes into the HOTM Calculator with one click.
 */
final class PlayerPage {
	private static final Map<String, String> ERRORS = Map.ofEntries(
			Map.entry("proxy-busy", "Hypixel’s limit for the player service is reached right now. Try again in a minute."),
			Map.entry("proxy-down", "The player service does not answer right now. Try again later."),
			Map.entry("mojang-busy", "Too many name searches. Try again in a minute."),
			Map.entry("mojang-down", "Mojang’s name search has a problem right now. Try again later."),
			Map.entry("not-found", "There is no Minecraft player with this name."),
			Map.entry("no-profiles", "This player has no SkyBlock profile."),
			Map.entry("offline", "No connection. Check your internet and try again."),
			Map.entry("unknown", "This player could not be read. Try again, or report it if it keeps happening."));
	static String explain(String code) {
		return ERRORS.getOrDefault(code, ERRORS.get("unknown"));
	}

	private static final String[][] SLAYERS = {
			{"Revenant_Horror", "zombie", "ROTTEN_FLESH"}, {"Tarantula_Broodfather", "spider", "STRING"}, {"Sven_Packmaster", "wolf", "MUTTON"},
			{"Voidgloom_Seraph", "enderman", "ENDER_PEARL"}, {"Inferno_Demonlord", "blaze", "BLAZE_ROD"}, {"Riftstalker_Bloodfiend", "vampire", "REDSTONE"}};
	private static final Map<String, String> SKILL_ICONS = Map.ofEntries(Map.entry("FARMING", "WHEAT"), Map.entry("MINING", "DIAMOND_PICKAXE"),
			Map.entry("COMBAT", "DIAMOND_SWORD"), Map.entry("FORAGING", "GOLD_AXE"), Map.entry("FISHING", "FISHING_ROD"),
			Map.entry("ENCHANTING", "ENCHANTED_BOOK"), Map.entry("ALCHEMY", "POTION"), Map.entry("CARPENTRY", "WORKBENCH"),
			Map.entry("RUNECRAFTING", "MAGMA_CREAM"), Map.entry("SOCIAL", "EMERALD"), Map.entry("TAMING", "BONE"), Map.entry("HUNTING", "PRISMARINE_SHARD"));
	private static final Map<String, String> MODES = Map.of("ironman", "Ironman", "island", "Stranded", "bingo", "Bingo");
	private static final int GOLD = 0xFFFFC857;

	/** A player kept in the list under the search. texture and signature: their skin, for the face. */
	record Mark(String uuid, String name, String texture, String signature) {
	}

	private final PlannerScreen s;
	private final PlayerData data = PlannerClient.playerData();
	private final StringBuilder name = new StringBuilder();
	private final PlannerScreen.Field field = new PlannerScreen.Field() {
		@Override
		public String text() {
			return name.toString();
		}

		@Override
		public void text(String value) {
			name.setLength(0);
			name.append(value.length() > 32 ? value.substring(0, 32) : value);
		}

		@Override
		public void enter() {
			open(name.toString(), null, false);
		}
	};
	private Players.Shown shown;
	private String error;
	private boolean loading;
	/** Which load is the newest: answers of older ones are dropped. */
	private int loads;
	private final Set<String> openGroups = new HashSet<>();
	private boolean choicesOpen;
	private Rectangle choicesPlace = new Rectangle();
	/** A HOTM tree whose button asks to be clicked again, because all loadouts are in use. */
	private String armed;
	private String note;
	private String tab = "stats";
	private String storage = "inventory";
	/** The networth, items and pets of the shown player, once read. */
	private Inspect.Report report;
	private Players.Shown reportFor;
	private Inspect.Slot tip;
	private Rectangle tipPlace;
	private static final Map<String, PlayerSkin> SKINS = new ConcurrentHashMap<>();
	private static final Set<String> ASKED = ConcurrentHashMap.newKeySet();

	PlayerPage(PlannerScreen screen) {
		this.s = screen;
	}

	PlannerScreen.Field field() {
		return field;
	}

	// ---- For the game test ----

	Players.Shown shown() {
		return shown;
	}

	String error() {
		return error;
	}

	boolean loading() {
		return loading;
	}

	Inspect.Report report() {
		return report;
	}

	String tab() {
		return tab;
	}

	// ---- Loading ----

	/** Shows a player, by name or uuid. profile: the profile's id, or null for the last played one. */
	void open(String who, String profile, boolean refresh) {
		String wanted = who.strip();
		if (wanted.isEmpty()) return;
		if (shown != null && !shown.player().uuid().equals(wanted)) shown = null;
		loading = true;
		error = null;
		armed = null;
		note = null;
		choicesOpen = false;
		int load = ++loads;
		PlannerClient.players().load(wanted, profile, refresh).thenAccept(result -> Minecraft.getInstance().execute(() -> {
			if (load != loads) return;
			loading = false;
			error = result.error();
			if (result.shown() != null) {
				shown = result.shown();
				read(shown);
			}
		}));
	}

	private void read(Players.Shown player) {
		if (reportFor == player) return;
		reportFor = player;
		report = null;
		Inspect.read(player, s.library).whenComplete((done, error) -> Minecraft.getInstance().execute(() -> {
			if (reportFor != player) return;
			if (error != null) PlannerApp.LOGGER.error("Player items", error);
			report = done != null ? done : new Inspect.Report(null, Map.of(), List.of(), List.of());
		}));
	}

	boolean choicesOpen() {
		return choicesOpen;
	}

	void closeChoices() {
		choicesOpen = false;
	}

	private List<Mark> marks() {
		Mark[] saved = s.app.settings().get("players", Mark[].class);
		List<Mark> marks = new ArrayList<>();
		if (saved != null) for (Mark mark : saved) if (mark != null && mark.uuid() != null && mark.uuid().matches("[0-9a-f]{32}")) marks.add(mark);
		return marks;
	}

	private boolean marked(String uuid) {
		return marks().stream().anyMatch(mark -> mark.uuid().equals(uuid));
	}

	private void toggleMark(Mark mark) {
		List<Mark> marks = marks();
		if (!marks.removeIf(other -> other.uuid().equals(mark.uuid()))) marks.add(mark);
		s.app.save("players", marks);
	}

	/** A player's skin for the face. It is downloaded the first time, by the game's own skin manager. */
	private static PlayerSkin skin(String uuid, String name, String texture, String signature) {
		if (texture == null) return null;
		PlayerSkin known = SKINS.get(uuid);
		if (known != null || !ASKED.add(uuid)) return known;
		try {
			UUID id = UUID.fromString(uuid.replaceFirst("(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})", "$1-$2-$3-$4-$5"));
			Property property = signature == null ? new Property("textures", texture) : new Property("textures", texture, signature);
			GameProfile profile = new GameProfile(id, name, new PropertyMap(ImmutableMultimap.of("textures", property)));
			Minecraft.getInstance().getSkinManager().get(profile).thenAccept(found -> found.ifPresent(skin -> SKINS.put(uuid, skin)));
		} catch (RuntimeException e) {
			PlannerApp.LOGGER.warn("No face for {}", name, e);
		}
		return null;
	}

	// ---- Drawing ----

	private int px(double size) {
		return s.ui.px(size);
	}

	int draw(int x, int y, int w) {
		Ui ui = s.ui;
		s.header(x, y, s.library.navIcon("Player inspector"), "Planner", "Player inspector", TITLE);
		y += px(50) + px(16);
		ui.text("Stats of any SkyBlock player.", x, y + px(10), 14, Weight.REGULAR, MUTED);
		y += px(21) + px(16);

		// The search.
		int buttonW = ui.textWidth("Show player", 14, Weight.MEDIUM) + px(28);
		Rectangle box = new Rectangle(x, y, w - buttonW - px(10), px(40));
		boolean typing = s.field == field;
		ui.box(box.x, box.y, box.width, box.height, px(10), SURFACE, typing ? 0xFF5A3A24 : EDGE);
		s.input(name.isEmpty() ? "Minecraft name…" : name.toString(), box.x + px(14), (int) box.getCenterY(), box.width - px(28), 14, name.isEmpty(), typing);
		s.next.add(new Control("~player-name", box, () -> {
			s.field = field;
			s.allSelected = false;
		}));
		s.button("~player-show", "Show player", x + w, (int) box.getCenterY(), true, true, () -> open(name.toString(), null, false));
		y += px(40) + px(12);

		// The marked players.
		List<Mark> marks = marks();
		if (marks.isEmpty()) {
			ui.text("Open a player and choose “☆ Mark player” to keep them here.", x, y + px(9), 12, Weight.REGULAR, MUTED);
			y += px(18);
		} else {
			int at = x;
			for (Mark mark : marks) {
				int nameW = ui.textWidth(mark.name(), 14, Weight.REGULAR);
				int chipW = px(10) + px(24) + px(8) + nameW + px(4) + px(30);
				if (at + chipW > x + w && at > x) {
					at = x;
					y += px(44);
				}
				Rectangle chip = new Rectangle(at, y, chipW, px(36));
				boolean current = shown != null && shown.player().uuid().equals(mark.uuid());
				ui.box(chip.x, chip.y, chipW, chip.height, px(10), SURFACE, EDGE);
				Rectangle openPlace = new Rectangle(chip.x, chip.y, chipW - px(30), chip.height);
				if (s.overContent(openPlace)) ui.round(openPlace.x + 1, openPlace.y + 1, openPlace.width, openPlace.height - 2, px(9), HOVER);
				face(skin(mark.uuid(), mark.name(), mark.texture(), mark.signature()), chip.x + px(10), (int) chip.getCenterY() - px(12), px(24));
				ui.text(mark.name(), chip.x + px(42), (int) chip.getCenterY(), 14, Weight.REGULAR, current ? COUNT : TEXT);
				s.next.add(new Control("~mark-open:" + mark.name(), openPlace, () -> open(mark.uuid(), null, false)));
				Rectangle remove = new Rectangle(chip.x + chipW - px(30), chip.y, px(30), chip.height);
				ui.text("×", remove.x + px(9), (int) chip.getCenterY(), 14, Weight.REGULAR, s.overContent(remove) ? TEXT : MUTED);
				s.next.add(new Control("~mark-remove:" + mark.name(), remove, () -> toggleMark(mark)));
				at += chipW + px(8);
			}
			y += px(36);
		}
		y += px(16);

		if (error != null) {
			y = s.card(x, y, w, at -> paragraph(ERRORS.getOrDefault(error, ERRORS.get("unknown")), x + px(20), at, w - px(40), 14, COUNT)) + px(16);
		}
		if (loading) {
			ui.text("Loading the player…", x, y + px(9), 12, Weight.REGULAR, MUTED);
			y += px(18) + px(12);
		}
		if (shown == null) return y;
		y = head(x, y, w) + px(16);
		y = tabs(x, y) + px(16);
		if (!s.ui.dry) tip = null;
		y = switch (tab) {
			case "items" -> itemsTab(x, y, w);
			case "pets" -> petsTab(x, y, w);
			case "forge" -> forgeTab(x, y, w);
			default -> statsTab(x, y, w);
		};
		if (!s.ui.dry && tip != null && !choicesOpen) {
			Inspect.Slot shownTip = tip;
			Rectangle place = tipPlace;
			s.over = () -> drawTip(shownTip, place);
		}
		return y;
	}

	private static final String[][] TABS = {{"stats", "Stats"}, {"items", "Items"}, {"pets", "Pets"}, {"forge", "Forge"}};

	private int tabs(int x, int y) {
		return chips(TABS, tab, "~tab:", id -> tab = id, x, y);
	}

	/** A row of buttons of which one is pressed, like the desktop planner's tabs. */
	private int chips(String[][] options, String pressed, String prefix, java.util.function.Consumer<String> choose, int x, int y) {
		Ui ui = s.ui;
		int at = x;
		int h = px(36);
		for (String[] option : options) {
			int bw = ui.textWidth(option[1], 14, Weight.MEDIUM) + px(28);
			Rectangle place = new Rectangle(at, y, bw, h);
			boolean on = option[0].equals(pressed);
			ui.box(at, y, bw, h, px(9), s.glow(place, SURFACE, HOVER), on ? ACCENT : EDGE);
			ui.text(option[1], at + px(14), y + h / 2, 14, Weight.MEDIUM, on ? COUNT : TEXT);
			s.next.add(new Control(prefix + option[0], place, () -> choose.accept(option[0])));
			at += bw + px(6);
		}
		return y + h;
	}

	// ---- Stats tab ----

	private int statsTab(int x, int y, int w) {
		y = tiles(x, y, w) + px(16);
		List<Panel> left = List.of(this::skills, this::dungeons, this::collections);
		List<Panel> right = List.of(this::networth, this::slayers, this::mining, this::more);
		if (w < px(760)) {
			for (Panel panel : java.util.stream.Stream.concat(left.stream(), right.stream()).toList()) y = panel.draw(x, y, w) + px(16);
			return y - px(16);
		}
		int gap = px(16);
		int leftW = (w - gap) * 3 / 5;
		int rightW = w - gap - leftW;
		int ly = y;
		for (Panel panel : left) ly = panel.draw(x, ly, leftW) + gap;
		int ry = y;
		for (Panel panel : right) ry = panel.draw(x + leftW + gap, ry, rightW) + gap;
		return Math.max(ly, ry) - gap;
	}

	private static final Map<String, String> GROUP_NAMES = Map.of("enderchest", "Ender chest", "storage", "Backpacks", "inventory", "Inventory", "museum", "Museum");

	private int networth(int x, int y, int w) {
		Networth.Profile worth = report == null ? null : report.networth();
		return panel("Networth", "SkyHelper prices", x, y, w, top -> {
			Ui ui = s.ui;
			int left = x + px(20);
			int inner = w - px(40);
			if (report == null) return paragraph("Loading prices…", left, top, inner, 12, MUTED);
			if (worth == null) return paragraph("The prices could not be loaded. Refresh to try again.", left, top, inner, 12, MUTED);
			record Row(String name, double total, List<Networth.Value> top) {
			}
			List<Row> rows = new ArrayList<>();
			for (Networth.Group group : worth.groups()) if (group.total() > 0) rows.add(new Row(group.name(), group.total(), group.items()));
			rows.add(new Row("Coins", worth.bank() + worth.purse() + worth.personalBank(), List.of()));
			rows.sort((a, b) -> Double.compare(b.total(), a.total()));
			int at = top;
			for (Row row : rows) {
				if (row.total() <= 0) continue;
				String key = "worth:" + row.name();
				boolean open = openGroups.contains(key);
				Rectangle head = new Rectangle(left, at, inner, px(36));
				ui.text((open ? "▾ " : "▸ ") + GROUP_NAMES.getOrDefault(row.name(), words(row.name())), left, at + px(18), 14, Weight.REGULAR,
						s.glow(head, TEXT, TITLE));
				String total = shortNumber(row.total());
				int totalX = left + inner - Math.max(px(68), ui.textWidth(total, 15, Weight.BOLD));
				ui.text(total, left + inner - ui.textWidth(total, 15, Weight.BOLD), at + px(18), 15, Weight.BOLD, TEXT);
				String share = String.format(Locale.ROOT, "%.1f%%", row.total() / worth.total() * 100);
				ui.text(share, totalX - px(10) - ui.textWidth(share, 12, Weight.REGULAR), at + px(19), 12, Weight.REGULAR, MUTED);
				if (s.overContent(head)) s.tooltip = whole(row.total()) + " coins";
				s.next.add(new Control("~worth:" + row.name(), head, () -> {
					if (!openGroups.remove(key)) openGroups.add(key);
				}));
				at += px(36);
				if (open) {
					List<Networth.Value> items = row.top().subList(0, Math.min(10, row.top().size()));
					if (items.isEmpty()) {
						ui.text("Bank and purse", left + px(12), at + px(10), 13, Weight.REGULAR, MUTED);
						at += px(20);
					}
					for (Networth.Value item : items) {
						String price = shortNumber(item.price());
						int priceW = ui.textWidth(price, 13, Weight.REGULAR);
						String name = plain(item.name()) + (item.count() > 1 ? " × " + Library.number(item.count()) : "");
						ui.text(ui.cut(name, inner - px(24) - priceW, 13, Weight.REGULAR), left + px(12), at + px(10), 13, Weight.REGULAR, MUTED);
						ui.text(price, left + inner - priceW, at + px(10), 13, Weight.REGULAR, MUTED);
						at += px(20);
					}
					at += px(10);
				}
				ui.fill(left, at, inner, Math.max(1, px(1)), EDGE);
				at += px(1);
			}
			return at;
		});
	}

	// ---- Items tab ----

	private static final String[][] STORAGE = {{"inventory", "Inventory"}, {"enderChest", "Ender chest"}, {"backpacks", "Backpacks"},
			{"vault", "Personal vault"}, {"accessories", "Accessories"}, {"wardrobe", "Wardrobe"}, {"quiver", "Quiver"}, {"fishing", "Fishing bag"},
			{"potions", "Potion bag"}, {"sacks", "Sack of sacks"}};

	private int itemsTab(int x, int y, int w) {
		if (report == null) {
			s.ui.text("Reading the items…", x, y + px(9), 12, Weight.REGULAR, MUTED);
			return y + px(18);
		}
		boolean shownItems = report.storage().containsKey("inventory");
		y = panel("Armor and equipment", null, x, y, w, top -> {
			if (report.worn().isEmpty()) return paragraph(shown.player().name() + " hides their items in their SkyBlock API settings.", x + px(20), top, w - px(40), 12, MUTED);
			return boxes(report.worn(), x + px(20), top, w - px(40));
		}) + px(16);
		return panel("Storage", null, x, y, w, top -> {
			int left = x + px(20);
			int inner = w - px(40);
			int at = wrapChips(STORAGE, storage, "~storage:", id -> storage = id, left, top, inner) + px(16);
			List<Inspect.Box> boxes = report.storage().get(storage);
			String name = java.util.Arrays.stream(STORAGE).filter(option -> option[0].equals(storage)).findFirst().orElseThrow()[1];
			if (boxes == null) {
				at = paragraph(shownItems ? shown.player().name() + " has no " + name.toLowerCase(Locale.ROOT) + " on this profile."
						: shown.player().name() + " hides their items in their SkyBlock API settings.", left, at, inner, 12, MUTED);
			} else if (boxes.isEmpty()) {
				at = paragraph("Empty.", left, at, inner, 12, MUTED);
			} else {
				at = boxes(boxes, left, at, inner);
			}
			return paragraph("Point at an item to see its stats and value. Click it to open its page in the planner.", left, at + px(8), inner, 12, MUTED);
		});
	}

	/** Buttons that go on in the next row when there is no room. */
	private int wrapChips(String[][] options, String pressed, String prefix, java.util.function.Consumer<String> choose, int x, int y, int w) {
		Ui ui = s.ui;
		List<String[]> row = new ArrayList<>();
		int used = 0;
		for (String[] option : options) {
			int bw = ui.textWidth(option[1], 14, Weight.MEDIUM) + px(28) + px(6);
			if (used + bw > w + px(6) && !row.isEmpty()) {
				y = chips(row.toArray(String[][]::new), pressed, prefix, choose, x, y) + px(6);
				row.clear();
				used = 0;
			}
			row.add(option);
			used += bw;
		}
		return row.isEmpty() ? y - px(6) : chips(row.toArray(String[][]::new), pressed, prefix, choose, x, y);
	}

	private static final int SLOT = 44;
	private static final int SLOT_GAP = 4;

	/** Containers side by side, going on in the next row when there is no room. */
	private int boxes(List<Inspect.Box> boxes, int x, int y, int w) {
		Ui ui = s.ui;
		int at = x;
		int rowBottom = y;
		int top = y;
		for (Inspect.Box box : boxes) {
			int columns = box.columns();
			int bw = columns * px(SLOT) + (columns - 1) * px(SLOT_GAP);
			int rows = Math.max(1, Math.ceilDiv(box.slots().size(), columns));
			int bh = px(26) + rows * px(SLOT) + (rows - 1) * px(SLOT_GAP);
			if (at > x && at + bw > x + w) {
				at = x;
				top = rowBottom + px(20);
			}
			int end = ui.text(box.title(), at, top + px(8), 13, Weight.BOLD, TEXT);
			double worth = box.worth();
			String note = worth > 0 ? "Worth " + shortNumber(worth) : box.slots().stream().anyMatch(java.util.Objects::nonNull) ? "" : "Empty";
			if (!note.isEmpty()) ui.text(note, end + px(10), top + px(9), 12, Weight.REGULAR, MUTED);
			for (int i = 0; i < box.slots().size(); i++) {
				int sx = at + i % columns * (px(SLOT) + px(SLOT_GAP));
				int sy = top + px(26) + i / columns * (px(SLOT) + px(SLOT_GAP));
				slot(box.slots().get(i), sx, sy, box.title() + ":" + i);
			}
			rowBottom = Math.max(rowBottom, top + bh);
			at += bw + px(20);
		}
		return rowBottom;
	}

	private void slot(Inspect.Slot item, int x, int y, String name) {
		Ui ui = s.ui;
		int size = px(SLOT);
		Rectangle place = new Rectangle(x, y, size, size);
		if (item == null) {
			ui.box(x, y, size, size, px(7), 0xFF131315, EDGE);
			return;
		}
		int color = mcColor(item.name());
		ui.box(x, y, size, size, px(7), s.glow(place, 0xFF131315, 0xFF1C1C20), color & 0x00FFFFFF | 0x73000000);
		Library.Entry found = item.id() == null ? null : s.library.get(item.id());
		int icon = found != null ? found.icon() : iconOf("BOOK", null);
		ui.icon(icon, x + (size - px(30)) / 2, y + (size - px(30)) / 2, px(30));
		if (item.count() > 1) {
			String count = String.valueOf(item.count());
			ui.text(count, x + size - px(3) - ui.textWidth(count, 12, Weight.MEDIUM), y + size - px(8), 12, Weight.MEDIUM, 0xFFFFFFFF, true);
		}
		if (s.overContent(place)) {
			tip = item;
			tipPlace = place;
		}
		if (found != null) s.next.add(new Control("~slot:" + name, place, () -> s.openEntry(found.id())));
	}

	// Minecraft's color codes, in the desktop planner's colors.
	private static final Map<Character, Integer> CODES = Map.ofEntries(Map.entry('0', 0xFFA5A5AD), Map.entry('1', 0xFF8D9BFF), Map.entry('2', 0xFF4FBF6A),
			Map.entry('3', 0xFF38BFC9), Map.entry('4', 0xFFE0606A), Map.entry('5', 0xFFCB7CF0), Map.entry('6', 0xFFFFB84D), Map.entry('7', 0xFFFFFFFF),
			Map.entry('8', 0xFFA5A5AD), Map.entry('9', 0xFF8D9BFF), Map.entry('a', 0xFF6FE07A), Map.entry('b', 0xFF6FE3F2), Map.entry('c', 0xFFFF7474),
			Map.entry('d', 0xFFF58AF0), Map.entry('e', 0xFFF7E463), Map.entry('f', 0xFFFFFFFF));
	private static final Map<String, Character> TIER_CODES = Map.of("COMMON", 'f', "UNCOMMON", 'a', "RARE", '9', "EPIC", '5', "LEGENDARY", '6', "MYTHIC", 'd',
			"DIVINE", 'b');

	/** The color of the first color code: the rarity, in a name. */
	private static int mcColor(String text) {
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("§([0-9a-f])").matcher(text);
		return m.find() ? CODES.get(m.group(1).charAt(0)) : 0xFFFFFFFF;
	}

	static String plain(String text) {
		return text.replaceAll("§.", "").replaceAll("[\\ue000-\\uf8ff]", "");
	}

	/** Text with Minecraft's color codes. Returns where it ends. */
	private int colored(String text, int x, int middle, int size) {
		Ui ui = s.ui;
		int color = 0xFFFFFFFF;
		boolean bold = false;
		int at = x;
		StringBuilder part = new StringBuilder();
		for (int i = 0; i <= text.length(); i++) {
			boolean code = i < text.length() - 1 && text.charAt(i) == '§';
			if (i == text.length() || code) {
				if (!part.isEmpty()) {
					at = ui.text(part.toString().replaceAll("[\\ue000-\\uf8ff]", ""), at, middle, size, bold ? Weight.BOLD : Weight.REGULAR, color);
					part.setLength(0);
				}
				if (code) {
					char c = Character.toLowerCase(text.charAt(++i));
					if (CODES.containsKey(c)) {
						color = CODES.get(c);
						bold = false;
					} else if (c == 'l') bold = true;
					else if (c == 'r') {
						color = 0xFFFFFFFF;
						bold = false;
					}
				}
			} else part.append(text.charAt(i));
		}
		return at;
	}

	private int coloredWidth(String text, int size) {
		boolean[] bold = {false};
		int w = 0;
		for (String part : text.split("(?=§.)")) {
			String shownPart = part;
			if (part.length() >= 2 && part.charAt(0) == '§') {
				char c = Character.toLowerCase(part.charAt(1));
				if (CODES.containsKey(c) || c == 'r') bold[0] = false;
				else if (c == 'l') bold[0] = true;
				shownPart = part.substring(2);
			}
			w += s.ui.textWidth(shownPart.replaceAll("[\\ue000-\\uf8ff]", ""), size, bold[0] ? Weight.BOLD : Weight.REGULAR);
		}
		return w;
	}

	/** The item's name and lore next to its slot, and its value. */
	private void drawTip(Inspect.Slot item, Rectangle place) {
		Ui ui = s.ui;
		List<String> lines = new ArrayList<>();
		lines.add(item.name());
		lines.addAll(item.lore());
		int line = px(19);
		int w = 0;
		for (String text : lines) w = Math.max(w, coloredWidth(text, 13));
		String value = item.value() != null ? "Value: " + whole(item.value()) + " coins" : null;
		if (value != null) w = Math.max(w, ui.textWidth(value, 13, Weight.REGULAR));
		w = Math.min(w + px(24), ui.width - px(16));
		int maxLines = Math.max(1, (ui.height - px(16) - px(20) - (value != null ? px(32) : 0)) / line);
		List<String> shownLines = lines.size() > maxLines ? lines.subList(0, maxLines) : lines;
		int h = px(20) + shownLines.size() * line + (value != null ? px(32) : 0);
		int right = place.x + place.width + px(10);
		int x = right + w > ui.width - px(8) ? place.x - w - px(10) : right;
		x = Math.max(px(8), x);
		int y = Math.max(px(8), Math.min(place.y, ui.height - h - px(8)));
		ui.box(x, y, w, h, px(9), 0xF5101012, 0xFF3A3A40);
		int at = y + px(10);
		for (String text : shownLines) {
			colored(text, x + px(12), at + line / 2, 13);
			at += line;
		}
		if (value != null) {
			ui.fill(x + px(12), at + px(6), w - px(24), Math.max(1, px(1)), EDGE);
			ui.text(value, x + px(12), at + px(22), 13, Weight.REGULAR, GOLD);
		}
	}

	// ---- Pets tab ----

	private int petsTab(int x, int y, int w) {
		if (report == null) {
			s.ui.text("Reading the pets…", x, y + px(9), 12, Weight.REGULAR, MUTED);
			return y + px(18);
		}
		List<Inspect.Pet> pets = report.pets();
		String note = pets.isEmpty() ? null : pets.size() + " · worth " + shortNumber(report.petsWorth());
		return panel("Pets", note, x, y, w, top -> {
			int left = x + px(20);
			int inner = w - px(40);
			if (pets.isEmpty()) return paragraph("No pets.", left, top, inner, 12, MUTED);
			return s.kit.grid(pets.size(), 230, left, top, inner, (i, cx, cy, cw) -> pet(pets.get(i), i, cx, cy, cw));
		});
	}

	private int pet(Inspect.Pet pet, int index, int x, int y, int w) {
		Ui ui = s.ui;
		int h = px(54);
		Rectangle place = new Rectangle(x, y, w, h);
		String id = Inspect.petId(pet.type(), pet.tier(), s.library);
		Library.Entry found = s.library.get(id);
		ui.box(x, y, w, h, px(9), found == null ? SURFACE : s.glow(place, SURFACE, HOVER), EDGE);
		if (found != null) ui.icon(found.icon(), x + px(12), y + (h - px(32)) / 2, px(32));
		int textX = x + px(12) + px(32) + px(10);
		int tagW = pet.active() ? ui.textWidth("Active", 11, Weight.BOLD) + px(14) : 0;
		int space = x + w - px(12) - textX - (tagW > 0 ? tagW + px(8) : 0);
		int color = CODES.getOrDefault(TIER_CODES.getOrDefault(pet.tier(), 'f'), 0xFFFFFFFF);
		ui.text(ui.cut(words(pet.type()), space, 14, Weight.BOLD), textX, y + px(18), 14, Weight.BOLD, color);
		List<String> details = new ArrayList<>();
		if (pet.level() != null) details.add("Level " + pet.level());
		if (pet.held() != null) {
			Library.Entry held = s.library.get(pet.held());
			details.add(held != null ? held.n() : words(pet.held().replaceFirst("^PET_ITEM_", "")));
		}
		if (pet.value() != null) details.add(shortNumber(pet.value()));
		ui.text(ui.cut(String.join(" · ", details), space, 12, Weight.REGULAR), textX, y + px(37), 12, Weight.REGULAR, MUTED);
		if (pet.active()) {
			int tx = x + w - px(12) - tagW;
			ui.box(tx, y + h / 2 - px(10), tagW, px(20), px(6), 0xFF2A1C12, 0xFF6A4220);
			ui.text("Active", tx + px(7), y + h / 2, 11, Weight.BOLD, COUNT);
		}
		if (found != null) s.next.add(new Control("~pet:" + index, place, () -> s.openEntry(found.id())));
		return y + h;
	}

	// ---- Forge tab ----

	/** What the player has in their Forge, slot by slot, and when it is done. */
	private int forgeTab(int x, int y, int w) {
		MyPlayer.Forge forge = MyPlayer.forge(member(), shown.trees(), data);
		List<MyPlayer.Slot> used = MyPlayer.slots(forge, PlannerClient.data(), Election.perks(), MyPlayer.termStart(System.currentTimeMillis()));
		int count = Math.max(MyPlayer.slotCount(forge), used.size());
		return panel("Forge", used.size() + " / " + count + " slots in use", x, y, w, top -> {
			int left = x + px(20);
			int inner = w - px(40);
			if (used.isEmpty() && forge.tier < 2) return paragraph(shown.player().name() + " has nothing in the Forge. It unlocks with Heart of the Mountain 2.", left, top, inner, 12, MUTED);
			int at = s.kit.grid(count, 280, left, top, inner, (i, cx, cy, cw) -> i < used.size() ? s.kit.forged(used.get(i), cx, cy, cw) : emptySlot(cx, cy, cw));
			// When the profile was loaded is at the top of the page.
			if (forge.quickForge == 0) return at;
			return s.kit.small("Quick Forge " + forge.quickForge + " makes it " + Library.number(MyPlayer.quickForge(forge.quickForge)) + "% faster.", left, at + px(10), inner);
		});
	}

	private int emptySlot(int x, int y, int w) {
		int h = px(58);
		s.ui.box(x, y, w, h, px(9), CARD, EDGE);
		s.ui.text("Empty slot", x + px(48), y + h / 2, 13, Weight.REGULAR, MUTED);
		return y + h;
	}

	private interface Panel {
		int draw(int x, int y, int w);
	}

	private void face(PlayerSkin skin, int x, int y, int size) {
		if (skin == null) s.ui.round(x, y, size, size, Math.max(2, size / 6), 0xFF2B2B30);
		else s.ui.face(skin, x, y, size);
	}

	private int paragraph(String text, int x, int y, int w, int size, int color) {
		for (String part : s.ui.wrap(text, w, size, Weight.REGULAR)) {
			s.ui.text(part, x, y + px(size * 0.65), size, Weight.REGULAR, color);
			y += px(size + 6);
		}
		return y;
	}

	/** The player's face and name, the profile and the buttons. */
	private int head(int x, int y, int w) {
		Ui ui = s.ui;
		Players.Found player = shown.player();
		return s.card(x, y, w, top -> {
			int left = x + px(20);
			int middle = top + px(28);
			face(skin(player.uuid(), player.name(), player.texture(), player.signature()), left, top, px(56));
			ui.text(player.name(), left + px(70), middle - px(10), 22, Weight.BOLD, TEXT);
			String time = LocalTime.ofInstant(Instant.ofEpochMilli(shown.at()), ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"));
			ui.text("Loaded at " + time, left + px(70), middle + px(14), 12, Weight.REGULAR, MUTED);
			int right = x + w - px(20);
			Rectangle refresh = s.button("~player-refresh", "Refresh", right, middle, false, true,
					() -> open(player.uuid(), shown.profile().id(), true));
			boolean on = marked(player.uuid());
			Rectangle mark = s.button("~player-mark", on ? "★ Marked" : "☆ Mark player", refresh.x - px(8), middle, false, true,
					() -> toggleMark(new Mark(player.uuid(), player.name(), player.texture(), player.signature())));
			String label = profileLabel(shown.profile());
			int selectW = ui.textWidth(label, 14, Weight.REGULAR) + px(44);
			Rectangle select = new Rectangle(mark.x - px(8) - selectW, middle - px(19), selectW, px(38));
			ui.box(select.x, select.y, selectW, select.height, px(9), s.glow(select, SURFACE, HOVER), choicesOpen ? ACCENT : EDGE);
			ui.text(label, select.x + px(10), middle, 14, Weight.REGULAR, TEXT);
			ui.text("▾", select.x + selectW - px(22), middle, 14, Weight.REGULAR, MUTED);
			s.next.add(new Control("~player-profile", select, () -> choicesOpen = !choicesOpen));
			if (!ui.dry) {
				choicesPlace = select;
				if (choicesOpen) s.over = this::drawChoices;
			}
			return top + px(56);
		});
	}

	private String profileLabel(Players.Profile profile) {
		List<String> parts = new ArrayList<>();
		parts.add(profile.name());
		if (profile.mode() != null && MODES.containsKey(profile.mode())) parts.add(MODES.get(profile.mode()));
		if (profile.selected()) parts.add("last played");
		return String.join(" · ", parts);
	}

	private void drawChoices() {
		Ui ui = s.ui;
		List<Players.Profile> profiles = shown.profiles();
		int row = px(30);
		int w = Math.max(choicesPlace.width, profiles.stream().mapToInt(profile -> ui.textWidth(profileLabel(profile), 14, Weight.REGULAR)).max().orElse(0) + px(24));
		Rectangle box = new Rectangle(choicesPlace.x + choicesPlace.width - w, choicesPlace.y + choicesPlace.height + px(4), w, profiles.size() * row + px(8));
		ui.box(box.x, box.y, box.width, box.height, px(10), 0xFF1C1C1F, EDGE);
		for (int i = 0; i < profiles.size(); i++) {
			Players.Profile profile = profiles.get(i);
			Rectangle place = new Rectangle(box.x + px(4), box.y + px(4) + i * row, box.width - px(8), row);
			boolean on = profile.id().equals(shown.profile().id());
			if (on || place.contains(s.mouseX, s.mouseY)) ui.round(place.x, place.y, place.width, place.height, px(7), on ? 0xFF482A19 : HOVER);
			ui.text(profileLabel(profile), place.x + px(10), (int) place.getCenterY(), 14, Weight.REGULAR, TEXT);
			s.popup.add(new Control("~profile:" + profile.name(), place, () -> {
				choicesOpen = false;
				open(shown.player().uuid(), profile.id(), false);
			}));
		}
	}

	// ---- Numbers ----

	private static String whole(double value) {
		return Library.number(Math.round(value));
	}

	private static String shortNumber(double value) {
		double[] sizes = {1e12, 1e9, 1e6, 1e3};
		String[] units = {"T", "B", "M", "k"};
		for (int i = 0; i < sizes.length; i++) {
			if (value >= sizes[i]) {
				String shown = String.format(Locale.ROOT, "%,.2f", value / sizes[i]).replaceAll("\\.?0+$", "");
				return shown + units[i];
			}
		}
		return whole(value);
	}

	private static String words(String id) {
		StringBuilder out = new StringBuilder();
		for (String part : id.toLowerCase(Locale.ROOT).replace('_', ' ').split(" ")) {
			if (part.isEmpty()) continue;
			if (!out.isEmpty()) out.append(' ');
			out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
		}
		return out.toString();
	}

	private JsonObject member() {
		return shown.member();
	}

	// ---- The tiles over the panels ----

	private int tiles(int x, int y, int w) {
		JsonObject member = member();
		List<String[]> tiles = new ArrayList<>();
		Networth.Profile worth = report == null ? null : report.networth();
		if (report == null) tiles.add(new String[] {"Networth", "…", "Loading prices", null});
		else if (worth != null) tiles.add(new String[] {"Networth", shortNumber(worth.total()),
				worth.noInventory() ? "Without hidden items" : shortNumber(worth.unsoulbound()) + " unsoulbound", whole(worth.total()) + " coins"});
		else tiles.add(new String[] {"Networth", "—", "Prices could not be loaded", null});
		if (shown.bank() != null) {
			tiles.add(new String[] {"Bank", shortNumber(shown.bank()), shown.members() > 1 ? "Shared by the co-op" : "coins", whole(shown.bank()) + " coins"});
		} else {
			tiles.add(new String[] {"Bank", "Hidden", "Or not opened yet", null});
		}
		double personal = PlayerData.number(member, "profile", "bank_account");
		if (personal > 0) tiles.add(new String[] {"Personal bank", shortNumber(personal), "coins", whole(personal) + " coins"});
		Double purse = PlayerData.numberOrNull(member, "currencies", "coin_purse");
		tiles.add(new String[] {"Purse", purse != null ? shortNumber(purse) : "—", "coins", purse != null ? whole(purse) + " coins" : null});
		Double level = PlayerData.numberOrNull(member, "leveling", "experience");
		if (level != null) tiles.add(new String[] {"SkyBlock level", String.valueOf((int) Math.floor(level / 100)), (int) Math.floor(level % 100) + " / 100 XP", null});
		double power = PlayerData.number(member, "accessory_bag_storage", "highest_magical_power");
		String selectedPower = PlayerData.string(member, "accessory_bag_storage", "selected_power");
		if (power > 0) tiles.add(new String[] {"Magical power", whole(power), selectedPower != null ? words(selectedPower) : "Highest reached", null});

		Ui ui = s.ui;
		int gap = px(16);
		int columns = Math.max(1, Math.min(tiles.size(), (w + gap) / (px(150) + gap)));
		int tileW = (w - (columns - 1) * gap) / columns;
		int h = px(14) + px(18) + px(30) + px(18) + px(14);
		for (int i = 0; i < tiles.size(); i++) {
			String[] tile = tiles.get(i);
			int tx = x + i % columns * (tileW + gap);
			int ty = y + i / columns * (h + gap);
			Rectangle place = new Rectangle(tx, ty, tileW, h);
			ui.box(tx, ty, tileW, h, px(12), CARD, EDGE);
			ui.text(tile[0], tx + px(16), ty + px(14) + px(9), 12, Weight.MEDIUM, MUTED);
			ui.text(ui.cut(tile[1], tileW - px(32), 22, Weight.BOLD), tx + px(16), ty + px(14) + px(18) + px(15), 22, Weight.BOLD, TEXT);
			ui.text(ui.cut(tile[2], tileW - px(32), 12, Weight.REGULAR), tx + px(16), ty + px(14) + px(18) + px(30) + px(9), 12, Weight.REGULAR, MUTED);
			if (tile[3] != null && s.overContent(place)) s.tooltip = tile[3];
		}
		return y + Math.ceilDiv(tiles.size(), columns) * (h + gap) - gap;
	}

	// ---- Panels ----

	/** A panel: its title, a note next to it, and its inside. */
	private int panel(String title, String note, int x, int y, int w, PlannerScreen.Body body) {
		Ui ui = s.ui;
		return s.card(x, y, w, top -> {
			int end = ui.text(title, x + px(20), top + px(11), 16, Weight.BOLD, TEXT);
			if (note != null) ui.text(note, end + px(10), top + px(12), 12, Weight.REGULAR, MUTED);
			return body.draw(top + px(22) + px(14));
		});
	}

	private int hidden(String title, String what, int x, int y, int w) {
		return panel(title, null, x, y, w, top -> paragraph(shown.player().name() + " hides " + what + " in their SkyBlock API settings.", x + px(20), top, w - px(40), 12, MUTED));
	}

	private int iconOf(String item, String fallback) {
		Library.Entry found = s.library.get(item);
		if (found != null) return found.icon();
		return fallback == null ? -1 : s.library.navIcon(fallback);
	}

	/** A row with an icon, a name and a level, and a bar to the next level. Returns where it ends. */
	private int levelRow(String name, int icon, PlayerData.Level level, String levelText, double xp, String under, int x, int y, int w) {
		Ui ui = s.ui;
		int textX = x;
		if (icon >= 0) {
			ui.icon(icon, x, y + px(4), px(28));
			textX = x + px(38);
		}
		int textW = x + w - textX;
		ui.text(ui.cut(name, textW - px(40), 12, Weight.REGULAR), textX, y + px(9), 12, Weight.REGULAR, TEXT);
		String number = levelText != null ? levelText : String.valueOf(level.level());
		ui.text(number, textX + textW - ui.textWidth(number, 15, Weight.BOLD), y + px(9), 15, Weight.BOLD, level.max() ? GOLD : TEXT);
		int barY = y + px(22);
		int barH = px(6);
		ui.round(textX, barY, textW, barH, barH / 2, 0xFF2A2A2F);
		if (level.part() > 0) ui.round(textX, barY, Math.max(barH, (int) (textW * Math.min(1, level.part()) * s.ui.filled)), barH, barH / 2, level.max() ? GOLD : ACCENT);
		int end = barY + barH + px(4);
		if (under != null) {
			for (String part : ui.wrap(under, textW, 12, Weight.REGULAR)) {
				ui.text(part, textX, end + px(8), 12, Weight.REGULAR, MUTED);
				end += px(17);
			}
		}
		Rectangle place = new Rectangle(x, y, w, Math.max(px(36), end - y));
		if (s.overContent(place)) {
			s.tooltip = xp > 0 || levelText == null ? whole(xp) + " XP" + (level.max() ? "" : " · " + whole(level.left()) + " to level " + (level.level() + 1)) : null;
		}
		return Math.max(y + px(36), end);
	}

	private record Row(String name, int icon, PlayerData.Level level, double xp, String under) {
	}

	/** Level rows in columns of at least 230 pixels. */
	private int levels(List<Row> rows, int x, int y, int w) {
		int gapX = px(24);
		int columns = Math.max(1, (w + gapX) / (px(230) + gapX));
		int colW = (w - (columns - 1) * gapX) / columns;
		for (int i = 0; i < rows.size(); i += columns) {
			int bottom = y;
			for (int j = i; j < Math.min(rows.size(), i + columns); j++) {
				Row row = rows.get(j);
				bottom = Math.max(bottom, levelRow(row.name, row.icon, row.level, null, row.xp, row.under, x + (j - i) * (colW + gapX), y, colW));
			}
			y = bottom + px(10);
		}
		return y - px(10);
	}

	/** Names and values in two columns. */
	private int facts(List<String[]> facts, int x, int y, int w) {
		Ui ui = s.ui;
		for (String[] fact : facts) {
			if (fact[1] == null) continue;
			ui.text(fact[0], x, y + px(12), 14, Weight.REGULAR, MUTED);
			ui.text(fact[1], x + w - ui.textWidth(fact[1], 14, Weight.REGULAR), y + px(12), 14, Weight.REGULAR, TEXT);
			y += px(26);
		}
		return y;
	}

	private int skills(int x, int y, int w) {
		JsonObject member = member();
		if (PlayerData.object(member, "player_data", "experience") == null) return hidden("Skills", "skills", x, y, w);
		List<Row> rows = new ArrayList<>();
		double sum = 0;
		int counted = 0;
		for (var entry : data.skills().entrySet()) {
			String id = entry.getKey();
			PlayerData.Level level = data.skill(id, member);
			if (!id.equals("RUNECRAFTING") && !id.equals("SOCIAL")) {
				sum += level.level();
				counted++;
			}
			rows.add(new Row(entry.getValue().name(), iconOf(SKILL_ICONS.get(id), entry.getValue().name()), level,
					PlayerData.number(member, "player_data", "experience", "SKILL_" + id), null));
		}
		String average = String.format(Locale.ROOT, "Average %.1f", counted == 0 ? 0 : sum / counted);
		return panel("Skills", average, x, y, w, top -> levels(rows, x + px(20), top, w - px(40)));
	}

	private int slayers(int x, int y, int w) {
		JsonObject bosses = PlayerData.object(member(), "slayer", "slayer_bosses");
		return panel("Slayers", null, x, y, w, top -> {
			int left = x + px(20);
			int inner = w - px(40);
			if (bosses == null || bosses.isEmpty()) return paragraph("No Slayer data.", left, top, inner, 12, MUTED);
			int at = top;
			for (String[] slayer : SLAYERS) {
				PlayerData.Boss boss = data.bosses().get(slayer[0]);
				double xp = PlayerData.number(bosses, slayer[1], "xp");
				List<String> kills = new ArrayList<>();
				for (int tier = 0; tier < boss.tiers(); tier++) {
					kills.add("T" + (tier + 1) + ": " + Library.number(PlayerData.number(bosses, slayer[1], "boss_kills_tier_" + tier)));
				}
				PlayerData.Level level = PlayerData.level(xp, boss.sums(), boss.sums().length);
				at = levelRow(words(slayer[0]), iconOf(slayer[2], null), level, null, xp, whole(xp) + " XP · " + String.join(" · ", kills), left, at, inner) + px(12);
			}
			return at - px(12);
		});
	}

	private int dungeons(int x, int y, int w) {
		JsonObject dungeons = PlayerData.object(member(), "dungeons");
		JsonObject normal = PlayerData.object(dungeons, "dungeon_types", "catacombs");
		String chosen = PlayerData.string(dungeons, "selected_dungeon_class");
		return panel("Dungeons", chosen != null ? "Class: " + words(chosen) : null, x, y, w, top -> {
			int left = x + px(20);
			int inner = w - px(40);
			Double experience = PlayerData.numberOrNull(normal, "experience");
			if (experience == null) return paragraph("Not played yet.", left, top, inner, 12, MUTED);
			List<Row> rows = new ArrayList<>();
			rows.add(new Row("Catacombs", iconOf("WITHER_CATALYST", "Catacombs"), data.dungeon(experience, Integer.MAX_VALUE), experience, null));
			JsonObject classes = PlayerData.object(dungeons, "player_classes");
			if (classes != null) {
				for (String name : classes.keySet()) {
					double xp = PlayerData.number(classes, name, "experience");
					rows.add(new Row(words(name), -1, data.dungeon(xp, 50), xp, null));
				}
			}
			int at = levels(rows, left, top, inner);
			Double secrets = PlayerData.numberOrNull(dungeons, "secrets");
			if (secrets != null && secrets > 0) at = facts(List.<String[]>of(new String[] {"Secrets found", Library.number(secrets)}), left, at + px(12), inner);
			List<String[]> runs = new ArrayList<>();
			for (String[] type : new String[][] {{"catacombs", "F"}, {"master_catacombs", "M"}}) {
				JsonObject kind = PlayerData.object(dungeons, "dungeon_types", type[0]);
				JsonObject done = PlayerData.object(kind, "tier_completions");
				if (done == null) continue;
				for (String floor : done.keySet()) {
					double count = PlayerData.number(done, floor);
					if (!floor.matches("\\d") || count <= 0) continue;
					Double splus = PlayerData.numberOrNull(kind, "fastest_time_s_plus", floor);
					Double sRank = PlayerData.numberOrNull(kind, "fastest_time_s", floor);
					Double any = PlayerData.numberOrNull(kind, "fastest_time", floor);
					Double best = splus != null ? splus : sRank != null ? sRank : any;
					String grade = splus != null ? "S+" : sRank != null ? "S" : "";
					runs.add(new String[] {floor.equals("0") ? "Entrance" : type[1] + floor, Library.number(count), best != null && best > 0 ? time(best) + " " + grade : "—"});
				}
			}
			if (runs.isEmpty()) return at;
			return table(List.of("Floor", "Runs", "Fastest"), runs, left, at + px(14), inner);
		});
	}

	private static String time(double ms) {
		long total = (long) ms;
		return total / 60_000 + ":" + String.format(Locale.ROOT, "%02d", total % 60_000 / 1000);
	}

	private int table(List<String> head, List<String[]> rows, int x, int y, int w) {
		Ui ui = s.ui;
		int columnW = Math.min(px(160), w / head.size());
		for (int c = 0; c < head.size(); c++) ui.text(head.get(c), x + px(10) + c * columnW, y + px(14), 13, Weight.MEDIUM, MUTED);
		y += px(28);
		ui.fill(x, y - 1, Math.min(w, columnW * head.size()), Math.max(1, px(1)), EDGE);
		for (String[] row : rows) {
			for (int c = 0; c < row.length; c++) ui.text(row[c], x + px(10) + c * columnW, y + px(14), 13, Weight.REGULAR, TEXT);
			y += px(28);
			ui.fill(x, y - 1, Math.min(w, columnW * head.size()), Math.max(1, px(1)), EDGE);
		}
		return y;
	}

	private int mining(int x, int y, int w) {
		JsonObject member = member();
		JsonObject core = PlayerData.object(member, "mining_core");
		return panel("Mining and foraging", null, x, y, w, top -> {
			int left = x + px(20);
			int inner = w - px(40);
			PlayerData.Tier tier = data.hotmTier(member);
			double xp = PlayerData.numberOrNull(member, "skill_tree", "experience", "mining") != null ? PlayerData.number(member, "skill_tree", "experience", "mining")
					: PlayerData.number(core, "experience");
			int at = levelRow("Heart of the Mountain", iconOf("DIAMOND_PICKAXE", "Mining"), tier.level(), tier.estimated() ? "~" + tier.level().level() : null,
					tier.estimated() ? 0 : xp, null, left, top, inner);
			if (tier.estimated() && s.overContent(new Rectangle(left, top, inner, px(36)))) {
				s.tooltip = "Estimated from the unlocked perks and powder, because Hypixel does not show this player’s HOTM XP.";
			}
			at += px(10);
			int bx = left;
			for (Players.Tree tree : shown.trees()) {
				String what = tree.name() != null ? tree.name() : "tree " + tree.slot();
				String label = shown.player().name() + "’s " + (tree.name() != null ? "“" + tree.name() + "”" : "tree " + tree.slot());
				String key = "~hotm-load:" + tree.slot();
				String text = "Load " + what + " into HOTM Calculator";
				int bw = s.ui.textWidth(text, 14, Weight.MEDIUM) + px(28);
				if (bx + bw > left + inner && bx > left) {
					bx = left;
					at += px(48);
				}
				Rectangle place = s.button(key, text, bx, at + px(20), tree.active(), false, () -> load(tree, label, key));
				if (s.overContent(place)) s.tooltip = tree.nodes().size() + " perks" + (tree.active() ? " · the tree in use" : "");
				bx += bw + px(8);
			}
			if (!shown.trees().isEmpty()) at += px(48);
			if (note != null) at = paragraph(note, left, at, inner, 12, COUNT) + px(6);
			double forest = PlayerData.number(member, "skill_tree", "experience", "foraging");
			if (forest > 0) at = paragraph("Heart of the Forest: " + whole(forest) + " XP", left, at, inner, 12, MUTED) + px(4);
			List<String[]> powders = new ArrayList<>();
			for (String powder : new String[] {"mithril", "gemstone", "glacite"}) {
				double left0 = PlayerData.number(core, "powder_" + powder);
				double total = left0 + PlayerData.number(core, "powder_spent_" + powder);
				powders.add(new String[] {words(powder) + " powder", total > 0 ? whole(total) + " (" + whole(left0) + " left)" : null});
			}
			return facts(powders, left, at, inner);
		});
	}

	/** Puts a tree into the HOTM Calculator and opens it. If all loadouts are in use, the button asks first. */
	private void load(Players.Tree tree, String label, String key) {
		HotmPage hotm = s.hotm;
		if (!hotm.hasEmpty() && !key.equals(armed)) {
			armed = key;
			note = "All 5 HOTM loadouts are in use. Click again to replace loadout " + (hotm.active() + 1) + " with " + label + ".";
			return;
		}
		armed = null;
		note = null;
		PlayerData.Tier tier = data.hotmTier(member());
		hotm.load(tree.nodes(), label, tier.level().level(), tree.nodes().getOrDefault("core_of_the_mountain", 0));
		s.show(PlannerScreen.Page.HOTM);
	}

	private int more(int x, int y, int w) {
		JsonObject member = member();
		List<String[]> facts = new ArrayList<>();
		Double joined = PlayerData.numberOrNull(member, "profile", "first_join");
		facts.add(new String[] {"Joined", joined == null ? null
				: Instant.ofEpochMilli(joined.longValue()).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))});
		Double souls = PlayerData.numberOrNull(member, "fairy_soul", "total_collected");
		facts.add(new String[] {"Fairy souls", souls == null ? null : Library.number(souls)});
		JsonElement minions = PlayerData.object(member, "player_data") == null ? null : PlayerData.object(member, "player_data").get("crafted_generators");
		facts.add(new String[] {"Unique minions crafted", minions != null && minions.isJsonArray() && !minions.getAsJsonArray().isEmpty()
				? Library.number(minions.getAsJsonArray().size()) : null});
		double crit = PlayerData.number(member, "player_stats", "highest_critical_damage");
		facts.add(new String[] {"Highest critical hit", crit > 0 ? shortNumber(crit) : null});
		double kills = PlayerData.number(member, "player_stats", "kills", "total");
		facts.add(new String[] {"Mobs killed", kills > 0 ? Library.number(kills) : null});
		Double deaths = PlayerData.numberOrNull(member, "player_data", "death_count");
		facts.add(new String[] {"Deaths", deaths == null ? null : Library.number(deaths)});
		double sea = PlayerData.number(member, "player_stats", "sea_creature_kills");
		facts.add(new String[] {"Sea creatures killed", sea > 0 ? Library.number(sea) : null});
		double fished = PlayerData.number(member, "player_stats", "items_fished", "total");
		facts.add(new String[] {"Items fished", fished > 0 ? Library.number(fished) : null});
		double motes = PlayerData.number(member, "currencies", "motes_purse");
		facts.add(new String[] {"Motes", motes > 0 ? whole(motes) : null});
		JsonObject essence = PlayerData.object(member, "currencies", "essence");
		if (essence != null) {
			for (String kind : essence.keySet()) {
				double current = PlayerData.number(essence, kind, "current");
				if (current > 0) facts.add(new String[] {words(kind) + " essence", Library.number(current)});
			}
		}
		return panel("More", null, x, y, w, top -> facts(facts, x + px(20), top, w - px(40)) - px(4));
	}

	private int collections(int x, int y, int w) {
		JsonObject collection = PlayerData.object(member(), "collection");
		if (collection == null) return hidden("Collections", "collections", x, y, w);
		return panel("Collections", shown.members() > 1 ? "Only this player’s part" : null, x, y, w, top -> {
			Ui ui = s.ui;
			int left = x + px(20);
			int inner = w - px(40);
			int at = top;
			for (PlayerData.Collections group : data.collections()) {
				Map<String, Double> found = new LinkedHashMap<>();
				group.items().keySet().stream().filter(id -> PlayerData.number(collection, id) > 0)
						.sorted((a, b) -> Double.compare(PlayerData.number(collection, b), PlayerData.number(collection, a)))
						.forEach(id -> found.put(id, PlayerData.number(collection, id)));
				if (found.isEmpty()) continue;
				boolean open = openGroups.contains(group.name());
				Rectangle head = new Rectangle(left, at, inner, px(36));
				ui.text((open ? "▾ " : "▸ ") + group.name(), left, at + px(18), 14, Weight.REGULAR, s.glow(head, TEXT, TITLE));
				String count = found.size() + " / " + group.items().size();
				ui.text(count, left + inner - ui.textWidth(count, 15, Weight.BOLD), at + px(18), 15, Weight.BOLD, TEXT);
				s.next.add(new Control("~collection:" + group.name(), head, () -> {
					if (!openGroups.remove(group.name())) openGroups.add(group.name());
				}));
				at += px(36);
				if (open) {
					for (var entry : found.entrySet()) {
						String amount = Library.number(entry.getValue());
						ui.text(group.items().get(entry.getKey()), left + px(12), at + px(10), 13, Weight.REGULAR, MUTED);
						ui.text(amount, left + inner - ui.textWidth(amount, 13, Weight.REGULAR), at + px(10), 13, Weight.REGULAR, LORE);
						at += px(20);
					}
					at += px(6);
				}
				ui.fill(left, at, inner, Math.max(1, px(1)), EDGE);
				at += px(1);
			}
			return at;
		});
	}
}
