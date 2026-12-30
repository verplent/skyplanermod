package io.github.verplent.skyblockplanner.client;

import static io.github.verplent.skyblockplanner.client.PlannerScreen.ACCENT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.CARD;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.COUNT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.EDGE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.HOVER;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.MUTED;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.SELECTED;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.SURFACE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.TEXT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.TITLE;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.verplent.skyblockplanner.Library;
import io.github.verplent.skyblockplanner.Trails;
import io.github.verplent.skyblockplanner.Trails.Node;
import io.github.verplent.skyblockplanner.client.Kit.Choice;
import io.github.verplent.skyblockplanner.client.PlannerScreen.Control;
import io.github.verplent.skyblockplanner.client.Ui.Weight;
import java.awt.Rectangle;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The desktop planner's Mining trails: a checklist of every source of a stat for the armor and tool picked, scored
 * like the desktop scores it, and the Mining Accessories, Mining Hunting, Event Calendar and Mining Entities pages.
 */
final class TrailPage {
	/** What the pages keep: ticks and numbers by task, gear by trail, and how the lists are shown. */
	static final class Saved {
		Map<String, Double> have = new HashMap<>();
		Map<String, String[]> gear = new HashMap<>();
		String sort = "path";
		String query = "";
		String island = "All";
		String mob;
		Map<String, Integer> fusion = new HashMap<>();
	}

	/** One event of the calendar. */
	private record Event(String name, long start, long end) {
	}

	/** The side menu's Trails, in the desktop's order. */
	private static final List<String> MENU = List.of("speed", "fortune", "accessories", "hunting", "calendar", "pristine", "spread", "wisdom", "ore", "block",
			"metal", "gemfortune", "gemspread", "essence", "mobs");
	private static final Map<String, String> PAGES = Map.of("accessories", "Mining Accessories", "hunting", "Mining Hunting", "calendar", "Event Calendar",
			"mobs", "Mining Entities");
	private static final List<String> ISLANDS = List.of("All", "Deep Caverns", "Dwarven Mines", "Crystal Hollows", "Glacite Mineshafts");
	private static final Pattern WIKI = Pattern.compile("(?:on |in |see |consult )?(?:the )?(?:linked |item )?wiki", Pattern.CASE_INSENSITIVE);
	private static final int PILL = 0xFFFFB479;
	private static final int LINK = 0xFFFF8B38;
	private static final int STRONG_EDGE = 0xFF434348;

	// The SkyBlock calendar: its epoch, 20-minute days, 31-day months, 372-day years.
	private static final long EPOCH = 1560275700000L;
	private static final long DAY = 1200000L;
	private static final long YEAR = 372 * DAY;
	/** Name, offsets in the period, period, duration, like the desktop's v7Schedule. */
	private static final Object[][] SCHEDULE = {{"Election / term ends", new long[] {88 * DAY}, YEAR, 1L}, {"Election opens", new long[] {181 * DAY}, YEAR, 1L},
			{"Traveling Zoo (Summer)", new long[] {93 * DAY}, YEAR, 3 * DAY}, {"Traveling Zoo (Winter)", new long[] {279 * DAY}, YEAR, 3 * DAY},
			{"Hoppity’s Hunt", new long[] {0}, YEAR, 93 * DAY}, {"Harvest Feast", new long[] {186 * DAY}, YEAR, 93 * DAY},
			{"Spooky Festival", new long[] {245 * DAY}, YEAR, 3 * DAY}, {"Season of Jerry", new long[] {364 * DAY}, YEAR, 3 * DAY},
			{"New Year Celebration", new long[] {369 * DAY}, YEAR, 3 * DAY}, {"Jerry’s Workshop", new long[] {341 * DAY}, YEAR, 31 * DAY},
			{"Dark Auction", new long[] {0}, 3 * DAY, 1L}, {"Jacob’s Farming Contest", new long[] {DAY}, 3 * DAY, DAY},
			{"Cult of the Fallen Star", new long[] {6 * DAY, 13 * DAY, 20 * DAY, 27 * DAY}, 31 * DAY, DAY / 4},
			{"Miria / Agatha contests", new long[] {0}, DAY, DAY - 30000}, {"Mild weather", new long[] {2 * DAY, 5 * DAY}, 9 * DAY, DAY},
			{"Extreme weather", new long[] {8 * DAY}, 9 * DAY, DAY}};
	/** The events a mayor's perk brings: name, perk, and offsets, period and duration, or none for the whole term. */
	private static final Object[][] MAYOR_SCHEDULE = {{"Mining Fiesta", "mining fiesta"}, {"Fishing Festival", "fishing festival", new long[] {0}, 31 * DAY, 3 * DAY},
			{"Mythological Ritual", "mythological ritual"}, {"Carnival", "chivalrous carnival"},
			{"Stock Exchange", "stock exchange", new long[] {26 * DAY}, 31 * DAY, 5 * DAY}, {"Grand Feast", "grand feast"}, {"Jerrypocalypse", "jerrypocalypse"},
			{"Darker Auctions", "darker auctions", new long[] {0}, 3 * DAY, 1L}};
	private static final String ELECTION = "https://api.hypixel.net/v2/resources/skyblock/election";

	private final PlannerScreen s;
	private final Kit kit;
	private final Trails trails;
	private final Saved saved;
	private final Trails.Have have;

	// The election, fetched when the calendar is open.
	private static volatile List<String> perks;
	private static volatile long perksUpdated;
	private static volatile long lastFetch;
	private static volatile boolean fetching;

	TrailPage(PlannerScreen screen, Kit kit) {
		this.s = screen;
		this.kit = kit;
		this.trails = PlannerClient.trails();
		Saved loaded = screen.app.settings().get("trails", Saved.class);
		this.saved = loaded == null ? new Saved() : loaded;
		if (saved.have == null) saved.have = new HashMap<>();
		if (saved.gear == null) saved.gear = new HashMap<>();
		if (saved.fusion == null) saved.fusion = new HashMap<>();
		if (saved.sort == null) saved.sort = "path";
		if (saved.query == null) saved.query = "";
		if (saved.island == null) saved.island = "All";
		this.have = key -> saved.have.getOrDefault(key, 0.0);
	}

	private void save() {
		s.app.save("trails", saved);
	}

	private int px(double size) {
		return s.ui.px(size);
	}

	// ---- The side menu ----

	List<String> menu() {
		return MENU;
	}

	boolean has(String key) {
		return MENU.contains(key);
	}

	String menuLabel(String key) {
		return PAGES.getOrDefault(key, trails.label(key));
	}

	boolean selected(String key, String shown) {
		return key.equals(shown) || key.equals("mobs") && shown.startsWith("mob:");
	}

	/** What is ticked, for tests. */
	Saved saved() {
		return saved;
	}

	int draw(String key, int x, int y, int w) {
		if (key.startsWith("detail:")) return detail(key.substring(7), x, y, w);
		return switch (key) {
			case "accessories" -> accessories(x, y, w);
			case "hunting" -> hunting(x, y, w);
			case "calendar" -> calendar(x, y, w);
			case "mobs" -> mobs(x, y, w);
			default -> trail(key, x, y, w);
		};
	}

	// ---- Parts ----

	/** The page's title: a small line over its picture and name. */
	private int hero(String eyebrow, int icon, String title, int x, int y, int w) {
		Ui ui = s.ui;
		ui.text(eyebrow, x, y + px(8), 12, Weight.MEDIUM, MUTED);
		int top = y + px(20);
		int box = px(42);
		int textX = x;
		if (icon >= 0) {
			ui.box(x, top, box, box, px(8), SURFACE, EDGE);
			ui.icon(icon, x + px(5), top + px(5), px(32));
			textX = x + box + px(10);
		}
		ui.text(ui.cut(title, w - (textX - x), 28, Weight.BOLD), textX, top + box / 2, 28, Weight.BOLD, TITLE);
		return top + box + px(10) + px(20);
	}

	private int icon(String name) {
		int icon = trails.icon(name);
		return icon >= 0 ? icon : s.library.navIcon(name);
	}

	/** A name that opens its page: a mob, a recipe, or the planner's own detail. */
	private void open(String name) {
		String kind = trails.link(name);
		if (kind.equals("mob") || trails.mob(name) != null) {
			saved.mob = trails.mob(name) == null ? name : trails.mob(name).n();
			save();
			s.openTrail("mobs");
		} else if (s.hasRecipe(name)) {
			s.openItem(name);
		} else {
			s.openTrail("detail:" + name);
		}
	}

	/** A link of the desktop: orange bold text. Returns its right edge. */
	private int link(String name, String text, int x, int middle, int space) {
		Ui ui = s.ui;
		String shown = ui.cut(text, space, 14, Weight.BOLD);
		int tw = ui.textWidth(shown, 14, Weight.BOLD);
		Rectangle place = new Rectangle(x, middle - px(11), tw, px(22));
		boolean over = s.overContent(place);
		ui.text(shown, x, middle, 14, Weight.BOLD, over ? 0xFFFFB37A : LINK);
		if (over && !ui.dry) ui.fill(x, middle + px(9), tw, Math.max(1, px(1)), 0xFFFFB37A);
		s.next.add(new Control("~link:" + name, place, () -> open(name)));
		return x + tw;
	}

	private void set(String key, double value) {
		if (value <= 0) saved.have.remove(key);
		else saved.have.put(key, value);
		save();
	}

	/** The progress box at the top of a trail: its share, a bar and a line under it. */
	private int progress(String big, double share, String small, int x, int y, int w) {
		Ui ui = s.ui;
		int h = px(115);
		ui.box(x, y, w, h, px(12), CARD, STRONG_EDGE);
		ui.text(ui.cut(big, w - px(40), 16, Weight.BOLD), x + px(20), y + px(16) + px(12), 16, Weight.BOLD, TEXT);
		int barY = y + px(16) + px(24) + px(8) + px(4);
		ui.round(x + px(20), barY, w - px(40), px(8), px(4), 0xFF2A2A2E);
		int fill = (int) Math.round((w - px(40)) * Math.clamp(share, 0, 1));
		if (fill > 0) ui.round(x + px(20), barY, Math.max(px(8), fill), px(8), px(4), ACCENT);
		ui.text(ui.cut(small, w - px(40), 13, Weight.REGULAR), x + px(20), barY + px(8) + px(13) + px(10), 13, Weight.REGULAR, MUTED);
		return y + h;
	}

	/** A box that stays at the top of the content once the page has scrolled past it. */
	private void pin(int y, int h, Runnable draw) {
		int top = s.content.y + px(8);
		if (y >= top) return;
		s.pinned = () -> {
			Rectangle place = new Rectangle(s.content.x, top, s.content.width, h);
			s.next.removeIf(control -> control.name().startsWith("~") && control.place().intersects(place));
			draw.run();
		};
	}

	// ---- A trail ----

	private String[] gear(String mode) {
		String[] gear = saved.gear.get(mode);
		if (gear == null || gear.length != 2) gear = new String[] {trails.defaultArmor(mode), trails.drill()};
		return gear;
	}

	private int trail(String mode, int x, int y, int w) {
		y = hero("Mining", s.library.navIcon(trails.label(mode)), trails.label(mode), x, y, w);
		String[] gear = gear(mode);
		boolean essence = mode.equals("essence");
		if (trails.hasGear(mode)) y = kit.card(x, y, w, top -> gearCard(mode, gear, x + px(20), top, w - px(40))) + px(16);
		List<Node> groups = trails.groups(mode, gear[0], gear[1]);
		List<Node> leaves = Trails.flat(groups);
		double goal = Trails.sum(leaves, n -> n.points);
		double got = Trails.sum(leaves, n -> Trails.earn(n, have));
		long done = leaves.stream().filter(n -> Trails.done(n, have)).count();
		double share = essence ? (double) done / Math.max(1, leaves.size()) : goal > 0 ? got / goal : 0;
		String big = essence ? done + " / " + leaves.size() + " shop tiers"
				: String.format(Locale.ROOT, "%.2f", 100 * (goal > 0 ? got / goal : 0)) + "% · " + Library.number(got) + " / " + Library.number(goal) + " " + trails.stat(mode);
		boolean main = mode.equals("speed") || mode.equals("fortune");
		String small = main ? done + " / " + leaves.size() + " reference tasks marked · optional enchantments do not affect stat %"
				: "Progress toward listed reference sources · " + done + " / " + leaves.size() + " tasks";
		int at = y;
		pin(at, px(115), () -> progress(big, share, small, x, s.content.y + px(8), w));
		y = progress(big, share, small, x, y, w) + px(13);
		y = kit.paragraph(main
				? "Preview: raw stat contribution toward a defined reference build (community wiki 0.27.1), not a live player stat or universal maximum. Temporary and mutually exclusive builds are separate. Max-rarity bonuses count only when prerequisites are checked. Difficulty is an Ironman estimate."
				: "Reference checklist, not verified absolute maximum. Alternative equipment, location-specific and temporary sources are listed separately; not added together. Values based on available community wiki data (0.27.x); December changes may be missing.",
				x, y, w, 13, Weight.REGULAR, MUTED) + px(13);
		for (Node g : groups) y = tree(mode + ":" + g.name, g, x, y, w) + px(8);
		if (main) {
			y = audit(mode, x, y, w) + px(8);
			y = kit.fold("trail:" + mode + ":earlier", "Earlier tools / alternate builds · tracked separately", x, y, w, top -> {
				int in = top + px(10);
				for (Node g : trails.toolPlans()) in = tree(mode + ":earlier:" + g.name, g, kit.inX(x), in, kit.inW(w)) + px(8);
				return in - px(8);
			}) + px(8);
			for (Node g : trails.conditional(mode)) y = tree(mode + ":cond:" + g.name, g, x, y, w) + px(8);
			Node others = trails.others(mode);
			if (!others.items.isEmpty()) y = tree(mode + ":others", others, x, y, w) + px(8);
		} else {
			if (!trails.conditional(mode).isEmpty()) {
				y = kit.title("Conditional and alternative sources", x, y + px(8));
				for (Node g : trails.conditional(mode)) y = tree(mode + ":cond:" + g.name, g, x, y, w) + px(8);
			}
			y = audit(mode, x, y, w) + px(8);
			if (essence) {
				y = kit.small("Different stat units are tracked as purchase tasks, never added as a single stat.", x, y, w) + px(8);
				for (String n : List.of("Ice Essence", "Crimson Essence")) {
					int icon = icon(n);
					if (icon >= 0) s.ui.icon(icon, x, y + px(1), px(20));
					link(n, n, x + (icon >= 0 ? px(28) : 0), y + px(11), w);
					y += px(28);
				}
			}
		}
		return y - px(8);
	}

	private int gearCard(String mode, String[] gear, int x, int y, int w) {
		y = kit.title("Your equipment", x, y);
		y = kit.grid(2, 260, x, y, w, (i, cx, cy, cw) -> {
			List<String> options = i == 0 ? trails.armors() : trails.tools();
			List<Choice> choices = options.stream().map(n -> new Choice(n, n)).toList();
			return kit.select("gear:" + mode + ":" + i, i == 0 ? "Armor set" : "Mining tool", choices, gear[i], cx, cy, cw, value -> {
				String[] next = gear.clone();
				next[i] = value;
				saved.gear.put(mode, next);
				save();
			});
		}) + px(10);
		return kit.small("Selected armor and tool are independent per trail. Existing reference rows for unequipped gear are excluded from the main total. Unknown stat values are tracked separately, not estimated.",
				x, y, w);
	}

	private int audit(String mode, int x, int y, int w) {
		List<String> lines = trails.audit(mode);
		return kit.fold("trail:" + mode + ":audit", "Stat audit · 14 Dec 2026", x, y, w, top -> {
			int at = top + px(6);
			for (String line : lines) at = kit.small(line, kit.inX(x), at, kit.inW(w)) + px(8);
			return kit.small("Reference-build progress is not a live equipment calculation. Numerical sources were checked against the linked wiki tables and official 0.28 notes; full post-update item and combination audit remains open. Alternative sources are checklists, not additive global maxima.",
					kit.inX(x), at, kit.inW(w));
		});
	}

	/** A group of a trail: a fold with its count, holding its tasks and smaller groups. */
	private int tree(String path, Node g, int x, int y, int w) {
		Ui ui = s.ui;
		String key = "trail:" + path;
		boolean on = kit.opened(key);
		int h = px(48);
		Rectangle head = new Rectangle(x, y, w, h);
		PlannerScreen.Body body = top -> {
			int at = top;
			for (Node item : g.items) at = item.group() ? tree(path + "/" + item.name, item, x + px(16), at, w - px(32)) + px(8) : row(item, path, x + px(16), at, w - px(32));
			return at;
		};
		if (!on) {
			ui.box(x, y, w, h, px(12), s.overContent(head) ? 0xFF1E1E21 : CARD, EDGE);
		} else if (!ui.dry) {
			int bottom = measure(body, y + h);
			ui.box(x, y, w, bottom - y + px(14), px(12), CARD, EDGE);
		}
		ui.text(on ? "▾" : "›", x + px(18), y + h / 2, 14, Weight.BOLD, MUTED);
		int textX = x + px(48);
		int icon = icon(g.name);
		if (icon >= 0) {
			ui.icon(icon, x + px(26), y + (h - px(20)) / 2, px(20));
			textX = x + px(54);
		}
		String count = Trails.count(g, have);
		int countW = ui.textWidth(count, 12, Weight.BOLD);
		ui.text(ui.cut(g.name, x + w - px(16) - countW - px(12) - textX, 14, Weight.BOLD), textX, y + h / 2, 14, Weight.BOLD, TEXT);
		ui.text(count, x + w - px(16) - countW, y + h / 2, 12, Weight.BOLD, PILL);
		s.next.add(new Control("~fold:" + key, head, () -> kit.setOpen(key, !on)));
		if (!on) return y + h;
		return body.draw(y + h) + px(14);
	}

	private int measure(PlannerScreen.Body body, int y) {
		Ui ui = s.ui;
		List<Control> real = s.next;
		ui.dry = true;
		s.next = new ArrayList<>();
		int bottom = body.draw(y);
		ui.dry = false;
		s.next = real;
		return bottom;
	}

	/** A task: a checkbox or a number box, its picture and name, and what it adds. */
	private int row(Node n, String path, int x, int y, int w) {
		Ui ui = s.ui;
		int h = px(51);
		int middle = y + h / 2;
		boolean number = n.max != null && n.max > 0;
		boolean derived = Boolean.TRUE.equals(n.derived);
		int at = x;
		if (number) {
			kit.numberBox("trail:" + n.key, have.n(n.key), x, middle - px(19), px(89), px(39), value -> set(n.key, Math.min(n.max, Math.floor(value))));
			at += px(89) + px(10);
		} else {
			boolean ticked = Trails.done(n, have);
			Rectangle box = new Rectangle(x, middle - px(12), px(24), px(24));
			s.checkbox(x + px(1), middle, ticked);
			if (!derived) s.next.add(new Control("~trailcheck:" + n.key, box, () -> set(n.key, ticked ? 0 : 1)));
			at += px(20) + px(10);
		}
		int icon = icon(n.name);
		if (icon >= 0) {
			ui.icon(icon, at, middle - px(10), px(20));
			at += px(20) + px(8);
		}
		String pill = n.points > 0 ? Library.number(Trails.earn(n, have)) + " / " + Library.number(n.points) + " stat"
				: Trails.done(n, have) ? "✓ tracked" : "Optional / no stat";
		if (Trails.missing(n, have)) pill += " · prerequisites missing";
		int pillW = ui.textWidth(pill, 12, Weight.BOLD);
		int nameW = ui.textWidth(n.name, 14, Weight.BOLD);
		// Where the name and its count do not fit side by side, the count goes under the name, like the desktop's rows wrap.
		boolean under = at + nameW + px(12) + pillW > x + w && pillW < x + w - at;
		if (under) {
			link(n.name, n.name, at, middle - px(9), x + w - at);
			ui.text(pill, at, middle + px(11), 12, Weight.BOLD, PILL);
			h += px(8);
		} else {
			ui.text(pill, x + w - pillW, middle, 12, Weight.BOLD, PILL);
			link(n.name, n.name, at, middle, x + w - pillW - px(12) - at);
		}
		if (!number) return y + h;
		ui.text("Target: " + n.max, x, y + h + px(6), 12, Weight.REGULAR, MUTED);
		return y + h + px(18);
	}

	// ---- Accessories ----

	private int accessories(int x, int y, int w) {
		y = hero("Mining", s.library.navIcon("Mining Accessories"), "Mining Accessories", x, y, w);
		y = kit.title(trails.magicalPower(have) + " tracked Magical Power", x, y);
		List<Choice> sorts = List.of(new Choice("path", "Progression path"), new Choice("difficulty", "Easiest first"), new Choice("rarity", "Rarity"),
				new Choice("name", "Alphabetical"));
		y = kit.select("accessory-sort", null, sorts, saved.sort, x, y, Math.min(w, px(320)), value -> {
			saved.sort = value;
			save();
		}) + px(10);
		y = kit.small("Base rarity MP; highest checked tier per family only. Recombobulation and special rarity conditions not included. Difficulty is an estimate. Catalog is a draft.",
				x, y, w) + px(14);
		List<Trails.Accessory> list = trails.accessories(saved.sort);
		return kit.grid(list.size(), 300, x, y, w, (i, cx, cy, cw) -> {
			Trails.Accessory a = list.get(i);
			return kit.card(cx, cy, cw, top -> accessory(a, cx + px(20), top, cw - px(40)));
		});
	}

	private Node leaf(String name, String key, Integer max) {
		Node n = new Node();
		n.name = name;
		n.key = key;
		n.max = max;
		n.unit = 0.0;
		return n;
	}

	private int accessory(Trails.Accessory a, int x, int y, int w) {
		y = row(leaf(a.name(), a.name(), null), "accessory", x, y, w);
		y = kit.small(a.rarity() + " · " + Trails.POWER.getOrDefault(a.rarity(), 0) + " MP · difficulty " + a.difficulty() + "/5", x, y, w) + px(4);
		y = kit.paragraph(a.effect(), x, y, w, 14, Weight.REGULAR, TEXT) + px(4);
		return kit.small(a.how(), x, y, w);
	}

	// ---- Hunting ----

	private int hunting(int x, int y, int w) {
		y = hero("Mining", s.library.navIcon("Mining Hunting"), "Mining Hunting", x, y, w);
		y = kit.small("Mining attributes · shard costs to level 10 · verified example fusion recipes", x, y, w) + px(14);
		List<Trails.Shard> list = trails.shards();
		return kit.grid(list.size(), 360, x, y, w, (i, cx, cy, cw) -> {
			Trails.Shard shard = list.get(i);
			return kit.card(cx, cy, cw, top -> {
				int at = row(leaf(shard.attribute(), shard.attribute(), 10), "hunting", cx + px(20), top, cw - px(40)) + px(6);
				int icon = icon(shard.mob() + " Shard");
				int textX = cx + px(20);
				if (icon >= 0) {
					s.ui.icon(icon, textX, at, px(20));
					textX += px(28);
				}
				link(shard.mob() + " Shard", shard.mob() + " Shard", textX, at + px(10), cw - px(40) - (textX - cx - px(20)));
				return shardBlock(shard, cx + px(20), at + px(32), cw - px(40));
			});
		});
	}

	/** An attribute's rarity and effect, its shards to level 10, and its fusions, in a box of its own. */
	private int shardBlock(Trails.Shard shard, int x, int y, int w) {
		return kit.card(x, y, w, top -> {
			int in = x + px(20);
			int iw = w - px(40);
			Ui ui = s.ui;
			ui.text(ui.cut(shard.rarity() + " · " + shard.attribute(), iw, 14, Weight.BOLD), in, top + px(10), 14, Weight.BOLD, trails.color(shard.rarity()));
			int at = kit.paragraph(shard.effect(), in, top + px(24), iw, 14, Weight.REGULAR, TEXT) + px(4);
			at = kit.small(shard.how().replaceAll("(?i); consult item wiki for method", ""), in, at, iw) + px(8);
			int[] levels = trails.levels(shard.rarity());
			if (levels == null) return at;
			int current = (int) Math.min(10, Math.max(0, Math.floor(have.n(shard.attribute()))));
			int remaining = levels[10] - levels[current];
			at = kit.paragraph("Level " + current + "/10 · " + levels[10] + " total shards to max · " + remaining + " remaining", in, at, iw, 14, Weight.REGULAR, TEXT) + px(8);
			List<Trails.Fusion> routes = trails.fusions(shard.mob());
			if (!routes.isEmpty()) {
				List<Choice> choices = new ArrayList<>();
				for (int i = 0; i < routes.size(); i++) choices.add(new Choice(String.valueOf(i), routes.get(i).first() + " + " + routes.get(i).second()));
				int picked = Math.clamp(saved.fusion.getOrDefault(shard.mob(), 0), 0, routes.size() - 1);
				at = kit.select("fusion:" + shard.mob(), "Fusion recipe", choices, String.valueOf(picked), in, at, iw, value -> {
					saved.fusion.put(shard.mob(), Integer.parseInt(value));
					save();
				}) + px(10);
				Trails.Fusion f = routes.get(picked);
				int batch = (int) Math.ceil((double) remaining / f.makes());
				int all = (int) Math.ceil((double) levels[10] / f.makes());
				at = fusionLine(f, shard.mob(), in, at, iw) + px(6);
				at = kit.paragraph("From level 0: " + all + " fusions · " + f.firstCount() * all + " × " + f.first() + " + " + f.secondCount() * all + " × " + f.second(),
						in, at, iw, 14, Weight.REGULAR, TEXT) + px(4);
				at = kit.small("Remaining: " + batch + " fusions · " + f.firstCount() * batch + " × " + f.first() + " + " + f.secondCount() * batch + " × " + f.second() + " → "
						+ batch * f.makes() + " finished shards", in, at, iw) + px(4);
				at = kit.small("Base yield without random Pure Reptile bonus. Example recipes, not an exhaustive list.", in, at, iw) + px(8);
			} else if (shard.how().matches("(?i)^Fuse.*")) {
				at = kit.small("Exact input quantities not verified.", in, at, iw) + px(8);
			}
			List<List<String>> rows = new ArrayList<>();
			rows.add(List.of("Level", "This level", "Cumulative"));
			for (int i = 1; i <= 10; i++) rows.add(List.of(String.valueOf(i), String.valueOf(levels[i] - levels[i - 1]), String.valueOf(levels[i])));
			at = kit.fold("shardcost:" + shard.mob(), "Shard cost per level", in, at, iw, t -> kit.table(rows, kit.inX(in), t + px(10), kit.inW(iw))) + px(8);
			return kit.small("Level progress reflects the attribute level, not unused shards in the Hunting Box.", in, at, iw);
		});
	}

	/** "5 × A + 5 × B → 2 × C", with the shards' pictures. */
	private int fusionLine(Trails.Fusion f, String made, int x, int y, int w) {
		Ui ui = s.ui;
		int middle = y + px(12);
		int at = x;
		Object[][] parts = {{f.first() + " Shard", f.firstCount() + " × " + f.first(), true}, {null, " + ", false}, {f.second() + " Shard", f.secondCount() + " × " + f.second(), true},
				{null, " → ", false}, {made + " Shard", f.makes() + " × " + made, false}};
		for (Object[] part : parts) {
			String name = (String) part[0];
			String text = (String) part[1];
			if (name != null) {
				int icon = icon(name);
				if (icon >= 0) {
					ui.icon(icon, at, middle - px(10), px(20));
					at += px(24);
				}
			}
			if ((boolean) part[2]) at = link(name, text, at, middle, x + w - at);
			else {
				ui.text(text, at, middle, 14, Weight.REGULAR, TEXT);
				at += ui.textWidth(text, 14, Weight.REGULAR);
			}
			at += px(4);
		}
		return y + px(24);
	}

	// ---- Calendar ----

	private static long[] recurring(long offset, long period, long duration, long now) {
		long t = EPOCH + offset;
		long start = t + Math.floorDiv(now - t, period) * period;
		if (now >= start + duration) start += period;
		return new long[] {start, start + duration};
	}

	private static long[] upcoming(long[] offsets, long period, long duration, long now) {
		long[] best = null;
		for (long offset : offsets) {
			long[] next = recurring(offset, period, duration, now);
			if (best == null || next[0] < best[0]) best = next;
		}
		return best;
	}

	/** The events of the calendar, the next or active one of each, soonest first. */
	static List<Event> events(long now, List<String> perks, boolean stale) {
		List<Event> events = new ArrayList<>();
		for (Object[] e : SCHEDULE) {
			long[] next = upcoming((long[]) e[1], (long) e[2], (long) e[3], now);
			events.add(new Event((String) e[0], next[0], next[1]));
		}
		long term = recurring(88 * DAY, YEAR, YEAR, now)[1];
		if (!stale && perks != null) {
			for (Object[] e : MAYOR_SCHEDULE) {
				String match = (String) e[1];
				if (perks.stream().noneMatch(p -> p.contains(match))) continue;
				long[] ev = e.length > 2 ? upcoming((long[]) e[2], (long) e[3], (long) e[4], now) : new long[] {term - YEAR, term};
				if (ev[0] < term) events.add(new Event((String) e[0], ev[0], Math.min(ev[1], term)));
			}
		}
		events.sort(Comparator.comparingLong(Event::start));
		return events;
	}

	private static String duration(long ms) {
		long m = Math.max(0, (long) Math.ceil(ms / 60000.0));
		return m / 1440 + "d " + m % 1440 / 60 + "h " + m % 60 + "m";
	}

	private static String date(long t) {
		return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(Locale.getDefault())
				.format(Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()));
	}

	/** Fetches the election from Hypixel, at most every ten minutes. */
	private static void fetchElection() {
		long now = System.currentTimeMillis();
		if (fetching || now - lastFetch < 600000) return;
		fetching = true;
		lastFetch = now;
		HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(7)).build();
		HttpRequest request = HttpRequest.newBuilder(URI.create(ELECTION)).timeout(Duration.ofSeconds(7)).GET().build();
		client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, error) -> {
			try {
				if (error == null && response.statusCode() == 200) {
					JsonObject root = JsonParser.parseString(response.body()).getAsJsonObject();
					JsonObject mayor = root.getAsJsonObject("mayor");
					List<String> found = new ArrayList<>();
					names(mayor.getAsJsonArray("perks"), found);
					JsonObject minister = mayor.getAsJsonObject("minister");
					if (minister != null) {
						names(minister.getAsJsonArray("perks"), found);
						if (minister.has("perk")) names(JsonParser.parseString("[" + minister.get("perk") + "]").getAsJsonArray(), found);
					}
					perks = found;
					perksUpdated = root.has("lastUpdated") ? root.get("lastUpdated").getAsLong() : System.currentTimeMillis();
				}
			} catch (RuntimeException ignored) {
				// The calendar shows the mayor's events as unknown.
			} finally {
				fetching = false;
			}
		});
	}

	private static void names(JsonArray list, List<String> into) {
		if (list == null) return;
		for (JsonElement perk : list) {
			if (!perk.isJsonObject() || !perk.getAsJsonObject().has("name")) continue;
			into.add(perk.getAsJsonObject().get("name").getAsString().replaceAll("§.", "").toLowerCase(Locale.ROOT));
		}
	}

	private int calendar(int x, int y, int w) {
		fetchElection();
		y = hero("Events", s.library.navIcon("Event Calendar"), "Event Calendar", x, y, w);
		y = kit.small("Local real-world time · scheduled estimates. Server exceptions and unannounced events may differ. Mayor events require a recent online election update.",
				x, y, w) + px(14);
		long now = System.currentTimeMillis();
		boolean stale = perks == null || now - perksUpdated > 600000 + 600000;
		List<Event> events = events(now, perks, stale);
		Ui ui = s.ui;
		for (Event e : events) {
			int h = px(62);
			boolean active = e.start <= now && now < e.end;
			ui.box(x, y, w, h, px(10), active ? 0xFF231C17 : CARD, active ? 0xFF6A4220 : EDGE);
			ui.text(e.name, x + px(16), y + px(20), 14, Weight.BOLD, TEXT);
			String when = (active ? "Active · ends in " + duration(e.end - now) : "Starts in " + duration(e.start - now)) + " · " + date(e.start)
					+ (e.end - e.start > 1 ? " → " + date(e.end) : "");
			ui.text(ui.cut(when, w - px(32), 13, Weight.REGULAR), x + px(16), y + px(42), 13, Weight.REGULAR, active ? COUNT : MUTED);
			y += h + px(8);
		}
		y += px(4);
		return kit.small(stale ? "Mayor-event status unavailable or stale. Random and special-year events require the linked live calendar."
				: "Mayor-event list based on active perks. Random and special-year events require the linked live calendar.", x, y, w);
	}

	// ---- Mobs ----

	private List<Trails.Mob> found() {
		String q = saved.query.toLowerCase(Locale.ROOT).trim();
		List<Trails.Mob> list = new ArrayList<>();
		for (Trails.Mob m : trails.mobs()) {
			if (!saved.island.equals("All") && !m.island().contains(saved.island)) continue;
			if (!q.isEmpty()) {
				StringBuilder text = new StringBuilder(m.n()).append(' ').append(m.island()).append(' ').append(m.location());
				for (Trails.Drop d : m.drops()) text.append(' ').append(d.name());
				if (!text.toString().toLowerCase(Locale.ROOT).contains(q)) continue;
			}
			list.add(m);
		}
		if (!q.isEmpty()) list.sort(Comparator.comparing((Trails.Mob m) -> !m.n().toLowerCase(Locale.ROOT).equals(q))
				.thenComparing(m -> !m.n().toLowerCase(Locale.ROOT).startsWith(q)));
		return list;
	}

	private int mobs(int x, int y, int w) {
		y = hero("Mobs", s.library.navIcon("Mining Entities"), "Mining Entities", x, y, w);
		y = kit.small(trails.mobs().size() + " searchable entries • Base drop rates • Offline catalog", x, y - px(14), w) + px(14);
		int gap = px(16);
		int leftW = w >= px(800) ? Math.max(px(300), w * 3 / 10) : w;
		int top = y;
		int left = kit.card(x, top, leftW, at -> mobList(x + px(20), at, leftW - px(40)));
		if (leftW == w) {
			return kit.card(x, left + gap, w, at -> mobInfo(x + px(20), at, w - px(40)));
		}
		int rx = x + leftW + gap;
		int rw = w - leftW - gap;
		int right = kit.card(rx, top, rw, at -> mobInfo(rx + px(20), at, rw - px(40)));
		return Math.max(left, right);
	}

	private int mobList(int x, int y, int w) {
		y = kit.textBox("mobs", "Search mob, location or loot…", saved.query, x, y, w, value -> {
			saved.query = value;
			save();
		}) + px(8);
		y = kit.select("island", null, ISLANDS.stream().map(n -> new Choice(n, n)).toList(), saved.island, x, y, w, value -> {
			saved.island = value;
			save();
		}) + px(10);
		List<Trails.Mob> list = found();
		if (list.isEmpty()) return kit.small("No matching mobs.", x, y, w);
		Ui ui = s.ui;
		for (Trails.Mob m : list) {
			int h = px(56);
			Rectangle place = new Rectangle(x, y, w, h);
			boolean on = m.n().equals(saved.mob);
			if (on || s.overContent(place)) ui.round(x, y, w, h, px(9), on ? SELECTED : HOVER);
			int textX = x + px(10);
			if (m.icon() >= 0) {
				ui.icon(m.icon(), x + px(10), y + (h - px(32)) / 2, px(32));
				textX = x + px(52);
			} else if (m.symbol() != null) {
				ui.text(m.symbol(), x + px(18), y + h / 2, 18, Weight.BOLD, MUTED);
				textX = x + px(52);
			}
			ui.text(ui.cut(m.n(), x + w - textX - px(8), 14, Weight.BOLD), textX, y + px(19), 14, Weight.BOLD, TEXT);
			ui.text(ui.cut(m.island() + " • " + m.location(), x + w - textX - px(8), 12, Weight.REGULAR), textX, y + px(38), 12, Weight.REGULAR, MUTED);
			s.next.add(new Control("~mob:" + m.n(), place, () -> {
				saved.mob = m.n();
				save();
			}));
			y += h + px(2);
		}
		return y;
	}

	private int mobInfo(int x, int y, int w) {
		Trails.Mob m = saved.mob == null ? null : trails.mob(saved.mob);
		if (m == null) {
			y = kit.title("Select a mob", x, y);
			return kit.small("Choose a creature to view its spawn location, mechanics and known drops.", x, y, w);
		}
		Ui ui = s.ui;
		int textX = x;
		if (m.icon() >= 0) {
			ui.icon(m.icon(), x, y, px(40));
			textX = x + px(52);
		}
		ui.text(ui.cut(m.n(), w - (textX - x), 22, Weight.BOLD), textX, y + px(20), 22, Weight.BOLD, TITLE);
		y += px(52);
		int tagW = ui.textWidth(m.island(), 12, Weight.MEDIUM) + px(20);
		ui.box(x, y, tagW, px(26), px(13), SURFACE, EDGE);
		ui.text(m.island(), x + px(10), y + px(13), 12, Weight.MEDIUM, TEXT);
		y += px(26) + px(14);
		List<List<String>> stats = new ArrayList<>();
		stats.add(List.of("Stat", "Value"));
		String[] names = {"Health", "Damage", "Mob level"};
		for (int i = 0; i < names.length && m.stats() != null && i < m.stats().size(); i++) stats.add(List.of(names[i], m.stats().get(i)));
		stats.add(List.of("Spawn location", m.location()));
		String spawn = trails.spawn(m.n());
		if (spawn != null) stats.add(List.of("Spawn chance / conditions", spawn));
		y = kit.table(stats, x, y, w) + px(14);
		y = heading("Description", x, y);
		y = kit.paragraph(m.desc(), x, y, w, 14, Weight.REGULAR, TEXT) + px(14);
		y = heading("Loot & base drop chances", x, y);
		if (m.drops().isEmpty()) {
			y = kit.small("This mob drops no items.", x, y, w) + px(10);
		} else {
			List<List<String>> rows = new ArrayList<>();
			rows.add(List.of("Drop", "Amount", "Base chance"));
			for (Trails.Drop d : m.drops()) rows.add(List.of(d.name(), d.amount(), d.chance()));
			y = kit.table(rows, x, y, w) + px(10);
		}
		if (m.note() != null && !m.note().isEmpty()) y = kit.small(m.note(), x, y, w) + px(6);
		y = kit.small("Stats and drops from the SkyBlock wiki, December 2026. Spawn probability is separate from loot probability. Magic Find, Looting, Hunting and event conditions may change outcomes.",
				x, y, w);
		Trails.Shard shard = trails.shards().stream().filter(sh -> sh.mob().equals(m.n())).findFirst().orElse(null);
		if (shard != null) y = shardBlock(shard, x, y + px(14), w);
		return y;
	}

	private int heading(String text, int x, int y) {
		s.ui.text(text, x, y + px(10), 15, Weight.BOLD, TEXT);
		return y + px(28);
	}

	// ---- The planner's own page of a name ----

	private int detail(String name, int x, int y, int w) {
		Ui ui = s.ui;
		ui.text("MINING PLANNER / LOCAL ENCYCLOPEDIA", x, y + px(8), 12, Weight.MEDIUM, MUTED);
		int top = y + px(20);
		int textX = x;
		int icon = icon(name);
		if (icon >= 0) {
			ui.icon(icon, x, top + px(4), px(36));
			textX = x + px(46);
		}
		ui.text(ui.cut(name, w - (textX - x), 28, Weight.BOLD), textX, top + px(22), 28, Weight.BOLD, TITLE);
		y = top + px(44) + px(20);
		Trails.Accessory a = trails.accessory(name);
		if (a != null) {
			y = kit.card(x, y, w, at -> {
				int in = x + px(20);
				int iw = w - px(40);
				ui.text(a.rarity() + " · Accessory", in, at + px(10), 14, Weight.BOLD, TEXT);
				int b = kit.paragraph(a.effect(), in, at + px(26), iw, 14, Weight.REGULAR, TEXT) + px(4);
				b = kit.paragraph(a.how(), in, b, iw, 14, Weight.REGULAR, TEXT) + px(4);
				return row(leaf(a.name(), a.name(), null), "detail", in, b, iw);
			}) + px(16);
		}
		Trails.Shard shard = trails.shard(name);
		if (shard != null) return shardBlock(shard, x, y, w);
		Trails.Meta meta = trails.meta(name);
		boolean said = false;
		if (meta != null && (meta.extra() != null || meta.how() != null)) {
			said = true;
			y = kit.card(x, y, w, at -> {
				int b = at;
				if (meta.extra() != null) b = kit.paragraph(meta.extra(), x + px(20), b, w - px(40), 14, Weight.REGULAR, TEXT) + px(6);
				if (meta.how() != null) b = kit.paragraph(WIKI.matcher(meta.how()).replaceAll("local reference"), x + px(20), b, w - px(40), 14, Weight.REGULAR, TEXT);
				return b;
			}) + px(16);
		}
		if (s.hasRecipe(name)) {
			kit.smallButton("~open-recipe", "Open recipe →", x, y, false, () -> s.openItem(name));
			y += px(36) + px(16);
		} else if (!said && a == null) {
			y = kit.small("Detailed local data not yet verified.", x, y, w) + px(16);
		}
		return y - px(16);
	}
}
