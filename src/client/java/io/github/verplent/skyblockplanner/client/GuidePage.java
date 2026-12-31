package io.github.verplent.skyblockplanner.client;

import static io.github.verplent.skyblockplanner.client.PlannerScreen.EDGE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.MUTED;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.SURFACE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.TEXT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.TITLE;

import io.github.verplent.skyblockplanner.Guides;
import io.github.verplent.skyblockplanner.Library;
import io.github.verplent.skyblockplanner.client.Kit.Choice;
import io.github.verplent.skyblockplanner.client.Ui.Weight;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The desktop planner's pages of the skills, the bosses and the areas, and its data credits: the level planner, the
 * field guide with the wiki's tables, the collections, the Rift checklist, the attribute shards and the Catacombs
 * floors. What the player fills in is kept like the desktop keeps it.
 */
final class GuidePage {
	/** A level planner's numbers. */
	static final class Progress {
		int lv;
		double partial;
		Integer goal;
		double rate;
		int stage;
	}

	/** What the pages keep. */
	static final class Saved {
		Map<String, Progress> progress = new HashMap<>();
		Map<String, Boolean> checks = new HashMap<>();
		Map<String, Double> counts = new HashMap<>();
		Map<String, String> choices = new HashMap<>();
		/** When the synced profile was last written into the pages. */
		long synced;
		String syncedProfile;
	}

	/** Every floor: name, boss, required level, and the skill if it is not Catacombs. From the wiki's Catacombs/Floors. */
	private static final Object[][] FLOORS = {{"Entrance", "Watcher", 15, "COMBAT"}, {"F1", "Bonzo", 1}, {"F2", "Scarf", 3}, {"F3", "Professor", 5},
			{"F4", "Thorn", 9}, {"F5", "Livid", 14}, {"F6", "Sadan", 19}, {"F7", "Wither Lords", 24}, {"M1", "Bonzo", 24}, {"M2", "Scarf", 26},
			{"M3", "Professor", 28}, {"M4", "Thorn", 30}, {"M5", "Livid", 32}, {"M6", "Sadan", 34}, {"M7", "Wither King", 36}};
	private static final String[] FLOOR_BOSSES = {"Watcher", "Bonzo", "Scarf", "Professor", "Thorn", "Livid", "Sadan"};
	private static final List<String> TRACKS = List.of("Catacombs", "Healer", "Mage", "Berserk", "Archer", "Tank");
	private static final String[] ROMAN = {"I", "II", "III", "IV", "V"};

	private final PlannerScreen s;
	private final Kit kit;
	private final Guides guides;
	private final Saved saved;

	GuidePage(PlannerScreen screen, Kit kit) {
		this.s = screen;
		this.kit = kit;
		this.guides = PlannerClient.guides();
		Saved loaded = screen.app.settings().get("guides", Saved.class);
		this.saved = loaded == null ? new Saved() : loaded;
		if (saved.progress == null) saved.progress = new HashMap<>();
		if (saved.checks == null) saved.checks = new HashMap<>();
		if (saved.counts == null) saved.counts = new HashMap<>();
		if (saved.choices == null) saved.choices = new HashMap<>();
	}

	private void save() {
		s.app.save("guides", saved);
	}

	private int px(double size) {
		return s.ui.px(size);
	}

	/** The pages of the side menu's Skills, and of its Bosses and areas. */
	List<String> skills() {
		return guides.pages().stream().filter(guides::isSkill).toList();
	}

	List<String> areas() {
		return guides.pages().stream().filter(key -> !guides.isSkill(key)).toList();
	}

	String label(String key) {
		return guides.label(key);
	}

	/** The desktop's fillLevels: a sync writes the real numbers into the fields. They can still be changed by hand until the next sync. */
	private void applySync() {
		MyPlayer.Synced now = s.app.me().current();
		if (now == null || now.hidden || now.at == saved.synced && now.profileId.equals(saved.syncedProfile)) return;
		for (var level : now.levels.entrySet()) {
			Progress progress = saved.progress.computeIfAbsent(level.getKey(), key -> new Progress());
			progress.lv = (int) level.getValue()[0];
			progress.partial = level.getValue()[1];
		}
		saved.counts.putAll(now.counts);
		for (String floor : now.floors) saved.checks.put(floor, true);
		saved.synced = now.at;
		saved.syncedProfile = now.profileId;
		save();
	}

	/** The level reached of a skill, as its card shows it. */
	String level(String key) {
		applySync();
		Progress progress = saved.progress.get(key);
		Guides.Skill skill = guides.skill(key);
		if (skill != null) return "Level " + (progress == null ? 0 : progress.lv) + " / " + skill.maxLevel();
		return key.equals("SLAYER") ? "6 bosses" : key.equals("RIFT") ? "9 areas" : "Dungeoneering";
	}

	/** The checklists, for tests. */
	Saved saved() {
		return saved;
	}

	int draw(String key, int x, int y, int w) {
		applySync();
		y = banner(key, x, y, w);
		if (key.equals("sources")) return credits(x, y, w);
		return skill(key, x, y, w);
	}

	private int banner(String key, int x, int y, int w) {
		Ui ui = s.ui;
		int box = px(52);
		boolean sources = key.equals("sources");
		ui.box(x, y, box, box, px(12), SURFACE, EDGE);
		ui.icon(s.library.navIcon(sources ? "Data & credits" : label(key)), x + px(8), y + px(8), px(36));
		int textX = x + box + px(16);
		int space = Math.min(w - (textX - x), px(720));
		ui.text(sources ? "Library" : "Skills & progression", textX, y + px(9), 12, Weight.MEDIUM, MUTED);
		ui.text(label(key), textX, y + px(18) + px(2) + px(17), 28, Weight.BOLD, TITLE);
		int end = y + px(20) + px(35);
		if (!sources) end = kit.paragraph(guides.intro(key), textX, end + px(4), space, 14, Weight.REGULAR, MUTED);
		return Math.max(y + box, end) + px(20);
	}

	// ---- A skill, a boss or an area ----

	private int skill(String key, int x, int y, int w) {
		if (key.equals("MINING")) {
			y = kit.card(x, y, w, top -> mining(x + px(20), top, w - px(40))) + px(16);
			y = kit.card(x, y, w, top -> recipes(x + px(20), top, w - px(40))) + px(16);
		} else if (key.equals("COMBAT")) {
			y = kit.card(x, y, w, top -> {
				int at = kit.title("Bosses & dungeons", x + px(20), top);
				return kit.grid(2, 230, x + px(20), at, w - px(40), (i, cx, cy, cw) -> {
					String to = i == 0 ? "SLAYER" : "CATACOMBS";
					return kit.linkTile("~guide:" + to, s.library.navIcon(label(to)), label(to), level(to), cx, cy, cw, () -> s.openGuide(to));
				});
			}) + px(16);
		} else if (key.equals("HUNTING")) {
			y = kit.card(x, y, w, top -> shards(x + px(20), top, w - px(40))) + px(16);
		}
		if (key.equals("RIFT")) y = kit.card(x, y, w, top -> riftList(x + px(20), top, w - px(40))) + px(16);
		else y = planner(key, x, y, w);
		y = kit.card(x, y, w, top -> fieldGuide(key, x + px(20), top, w - px(40))) + px(16);
		if (!guides.collections(key).isEmpty()) y = kit.card(x, y, w, top -> collections(key, x + px(20), top, w - px(40))) + px(16);
		return y - px(16);
	}

	private int mining(int x, int y, int w) {
		y = kit.title("Explore mining", x, y);
		List<Guides.Shortcut> quick = guides.quick();
		return kit.grid(quick.size(), 230, x, y, w, (i, cx, cy, cw) -> {
			Guides.Shortcut shortcut = quick.get(i);
			Runnable open = s.shortcut(shortcut.key());
			int icon = s.library.navIcon(shortcut.title().equals("Heart of the Mountain") ? "HOTM Calculator" : shortcut.title());
			return kit.linkTile("~quick:" + shortcut.key(), icon, shortcut.title(), open == null ? shortcut.text() + " · soon in the mod" : shortcut.text(), cx, cy, cw,
					open == null ? () -> {} : open);
		});
	}

	private int recipes(int x, int y, int w) {
		y = kit.title("Recipes", x, y);
		for (var group : guides.recipes().entrySet()) {
			List<String> names = group.getValue();
			y = kit.fold("recipes:" + group.getKey(), group.getKey(), x, y, w, top -> kit.grid(names.size(), 210, kit.inX(x), top + px(10), kit.inW(w),
					(i, cx, cy, cw) -> kit.linkTile("~recipe:" + names.get(i), s.library.navIcon(names.get(i)), names.get(i), "Mining planner", cx, cy, cw,
							() -> s.openItem(names.get(i))))) + px(12);
		}
		return y - px(12);
	}

	// ---- Level planners ----

	private Progress progress(String id, int max) {
		Progress progress = saved.progress.computeIfAbsent(id, key -> new Progress());
		if (progress.goal == null) progress.goal = max;
		return progress;
	}

	private long[] xpOf(String key, String id) {
		if (key.equals("SLAYER")) return Guides.fromZero(guides.bossTotals(id));
		if (key.equals("CATACOMBS")) return Guides.fromZero(guides.cataTotals());
		return Guides.fromZero(guides.skill(key).totals());
	}

	private int planner(String key, int x, int y, int w) {
		boolean slayer = key.equals("SLAYER");
		boolean cata = key.equals("CATACOMBS");
		String id = key;
		if (slayer || cata) {
			List<String> choices = slayer ? guides.bossIds() : TRACKS;
			id = saved.choices.getOrDefault(key, choices.getFirst());
			if (!choices.contains(id)) id = choices.getFirst();
		}
		String shown = id;
		long[] xp = xpOf(key, id);
		int max = xp.length - 1;
		Progress progress = progress(id, max);
		if (cata) {
			y = kit.card(x, y, w, top -> cataTotal(xp, x + px(20), top, w - px(40))) + px(16);
			y = kit.card(x, y, w, top -> floorLevels(x + px(20), top, w - px(40))) + px(16);
		}
		y = kit.card(x, y, w, top -> levelPlanner(key, shown, xp, progress, x + px(20), top, w - px(40))) + px(16);
		if (slayer) {
			y = kit.card(x, y, w, top -> {
				int at = kit.title(label(shown), x + px(20), top);
				at = kit.small("Quest stats and base drops by tier. The two Tier V spider rows describe successive phases of one quest.", x + px(20), at, w - px(40));
				return tableFolds(shown, x + px(20), at, w - px(40));
			}) + px(16);
		}
		if (cata) y = kit.card(x, y, w, top -> floorClears(x + px(20), top, w - px(40))) + px(16);
		return y;
	}

	private int levelPlanner(String key, String id, long[] xp, Progress st, int x, int y, int w) {
		boolean slayer = key.equals("SLAYER");
		boolean cata = key.equals("CATACOMBS");
		int max = xp.length - 1;
		y = kit.title(slayer ? "Quest planner" : cata ? "Dungeon XP" : "Level planner", x, y);
		if (slayer || cata) {
			List<Choice> choices = (slayer ? guides.bossIds() : TRACKS).stream().map(n -> new Choice(n, label(n))).toList();
			y = kit.select("track:" + key, slayer ? "Boss" : "Track", choices, id, x, y, w, value -> {
				saved.choices.put(key, value);
				save();
			}) + px(8);
		}
		y = kit.grid(4, 190, x, y, w, (i, cx, cy, cw) -> switch (i) {
			case 0 -> kit.number("lv:" + id, "Current level", st.lv, cx, cy, cw, n -> {
				st.lv = (int) Math.min(max, Math.floor(n));
				save();
			});
			case 1 -> kit.number("partial:" + id, "XP into level", st.partial, cx, cy, cw, n -> {
				st.partial = n;
				save();
			});
			case 2 -> kit.number("goal:" + id, "Target level", st.goal, cx, cy, cw, n -> {
				st.goal = (int) Math.min(max, Math.floor(n));
				save();
			});
			default -> slayer ? kit.select("stage:" + id, "Boss tier", tiers(id), String.valueOf(st.stage), cx, cy, cw, value -> {
				st.stage = Integer.parseInt(value);
				save();
			}) : kit.number("rate:" + id, cata ? "XP per run" : "XP per action", st.rate, cx, cy, cw, n -> {
				st.rate = n;
				save();
			});
		}) + px(12);
		double per = slayer ? guides.bossTiers(id)[Math.clamp(st.stage, 0, guides.bossTiers(id).length - 1)] : st.rate;
		Guides.Plan plan = Guides.plan(xp, st.lv, st.partial, st.goal, per);
		if (!plan.valid()) {
			y = kit.summary("", List.of("Check the level and XP. Enter only the XP gained since reaching your current level."), -1, x, y, w);
		} else {
			List<String> lines = new ArrayList<>();
			lines.add("Target · " + Library.number(plan.target()) + " total XP"
					+ (per > 0 ? "   /   " + Library.number(plan.count()) + (slayer ? " bosses" : cata ? " runs" : " actions") : ""));
			if (slayer) {
				String price = questPrice(id, st.stage);
				if (price != null) {
					long each = Long.parseLong(price.replaceAll("[^0-9]", ""));
					lines.add("Base quest cost · " + Library.number((double) plan.count() * each) + " " + price.substring(price.lastIndexOf(' ') + 1));
				}
			}
			double target = Math.max(1, plan.target());
			y = kit.summary(Library.number(plan.need()) + " XP left", lines, plan.need() > 0 ? (target - plan.need()) / target : 1, x, y, w);
		}
		y += px(12);
		Guides.Skill skill = guides.skill(key);
		List<List<String>> rows = levelRows(key, xp, skill);
		return kit.fold("levels:" + id, "All " + max + " levels · XP & unlocks", x, y, w, top -> kit.table(rows, kit.inX(x), top + px(10), kit.inW(w)));
	}

	private final Map<String, List<List<String>>> levelTables = new HashMap<>();

	/** The table of every level, made once. */
	private List<List<String>> levelRows(String key, long[] xp, Guides.Skill skill) {
		String name = key + ":" + xp.length + ":" + xp[xp.length - 1];
		return levelTables.computeIfAbsent(name, n -> {
			List<List<String>> rows = new ArrayList<>();
			rows.add(skill != null ? List.of("Level", "Step XP", "Total XP", "Rewards") : List.of("Level", "Step XP", "Total XP"));
			for (int i = 1; i < xp.length; i++) {
				List<String> row = new ArrayList<>(List.of(String.valueOf(i), Library.number(xp[i] - xp[i - 1]), Library.number(xp[i])));
				if (skill != null) row.add(String.join(" · ", skill.unlocks().get(i - 1)));
				rows.add(row);
			}
			return rows;
		});
	}

	private List<Choice> tiers(String id) {
		long[] tiers = guides.bossTiers(id);
		List<Choice> choices = new ArrayList<>();
		for (int i = 0; i < tiers.length; i++) choices.add(new Choice(String.valueOf(i), "Tier " + (i + 1) + " · " + Library.number(tiers[i]) + " XP"));
		return choices;
	}

	/** What a Slayer quest of a tier costs, from the wiki's table. */
	private String questPrice(String id, int stage) {
		List<List<String>> rows = guides.tables(id).get("Quest requirements");
		if (rows == null || stage < 0 || stage >= ROMAN.length) return null;
		for (List<String> row : rows) {
			if (row.contains("Tier " + ROMAN[stage]) || !row.isEmpty() && row.getFirst().equals(ROMAN[stage])) {
				for (String cell : row) if (cell.matches(".*\\b(Coins|Motes)\\b.*")) return cell;
				return null;
			}
		}
		return null;
	}

	private int cataTotal(long[] xp, int x, int y, int w) {
		y = kit.title("Total Catacombs XP", x, y);
		Progress progress = saved.progress.get("Catacombs");
		int lv = progress == null ? 0 : progress.lv;
		double partial = progress == null ? 0 : progress.partial;
		int max = xp.length - 1;
		long all = xp[max];
		double now = lv >= max ? all : Math.min(xp[lv] + partial, xp[lv + 1] - 1);
		String small = "Level " + lv + " / " + max + " · " + (now < all ? Math.floor(now / all * 1000) / 10 + "% · " + Library.number(all - now) + " XP to level " + max : "Complete");
		return kit.summary(Library.number(now) + " / " + Library.number(all) + " XP", List.of(small.replace(".0%", "%")), now / all, x, y, w);
	}

	private int floorLevels(int x, int y, int w) {
		y = kit.title("Floor requirements", x, y);
		y = kit.small("You also have to beat the floor before it. Master Mode (M1 to M7) opens after F7.", x, y, w) + px(10);
		List<List<String>> rows = new ArrayList<>();
		rows.add(List.of("Floor", "Boss", "Required level", "Your level"));
		for (Object[] floor : FLOORS) {
			String skill = floor.length > 3 ? (String) floor[3] : "Catacombs";
			Progress progress = saved.progress.get(skill);
			int left = (int) floor[2] - (progress == null ? 0 : progress.lv);
			rows.add(List.of((String) floor[0], (String) floor[1], label(skill) + " " + floor[2], left > 0 ? left + (left == 1 ? " level" : " levels") + " to go" : "✓ High enough"));
		}
		return kit.table(rows, x, y, w);
	}

	private int floorClears(int x, int y, int w) {
		y = kit.title("Floor clears", x, y);
		for (String mode : List.of("Normal", "Master")) {
			y = kit.fold("floors:" + mode, mode + " mode", x, y, w, top -> {
				int at = top + px(4);
				for (int i = mode.equals("Master") ? 1 : 0; i <= 7; i++) {
					String floor = i == 0 ? "Entrance" : (mode.equals("Normal") ? "F" : "M") + i;
					String boss = i < 7 ? FLOOR_BOSSES[i] : mode.equals("Master") ? "Wither King" : "Wither Lords";
					at = check("floor" + floor, floor + " · " + boss, "", kit.inX(x), at, kit.inW(w));
				}
				return at;
			}) + px(12);
		}
		return y - px(12);
	}

	private int check(String id, String text, String note, int x, int y, int w) {
		boolean on = saved.checks.getOrDefault(id, false);
		return kit.check(id, on, text, note, x, y, w, () -> {
			saved.checks.put(id, !on);
			save();
		});
	}

	private int riftList(int x, int y, int w) {
		y = kit.title("Checklist", x, y);
		for (var area : guides.rift().entrySet()) {
			List<Guides.Task> tasks = area.getValue();
			long done = tasks.stream().filter(task -> saved.checks.getOrDefault("rift" + task.id(), false)).count();
			y = kit.fold("rift:" + area.getKey(), label(area.getKey()) + "  ·  " + done + " / " + tasks.size(), x, y, w, top -> {
				int at = top + px(4);
				for (Guides.Task task : tasks) at = check("rift" + task.id(), task.name(), task.description(), kit.inX(x), at, kit.inW(w));
				return at;
			}) + px(12);
		}
		return y - px(12);
	}

	// ---- Attribute shards ----

	private int shards(int x, int y, int w) {
		Runnable hunting = s.shortcut("hunting");
		if (hunting != null) y = kit.smallButton("~mining-attributes", "Mining attributes →", x, y, false, hunting).y + px(36) + px(12);
		y = kit.title("Attribute shards", x, y);
		List<Guides.Shard> list = guides.shards().stream().filter(shard -> guides.shardLevels(shard.rarity()) != null)
				.sorted(Comparator.comparingInt((Guides.Shard shard) -> Library.RARITIES.indexOf(shard.rarity())).thenComparing(Guides.Shard::shardId)).toList();
		List<Choice> choices = new ArrayList<>();
		for (int i = 0; i < list.size(); i++) choices.add(new Choice(String.valueOf(i), list.get(i).displayName() + " · " + list.get(i).abilityName()));
		String picked = saved.choices.getOrDefault("shard", "0");
		int index = Math.clamp(parse(picked), 0, list.size() - 1);
		y = kit.select("shard", "Choose shard", choices, String.valueOf(index), x, y, w, value -> {
			saved.choices.put("shard", value);
			save();
		}) + px(8);
		Guides.Shard shard = list.get(index);
		int[] cost = guides.shardLevels(shard.rarity());
		y = kit.small(shard.abilityName() + " · " + shard.alignment() + " · " + shard.rarity(), x, y, w) + px(6);
		y = s.entryGrid(List.of(shard.internalName()), x, y, Math.min(w, px(320))) + px(8);
		String key = "shard" + shard.shardId();
		double consumed = saved.counts.getOrDefault(key, 0.0);
		y = kit.number(key, "Already consumed", consumed, x, y, Math.min(w, px(320)), n -> {
			saved.counts.put(key, n);
			save();
		});
		int all = 0;
		for (int c : cost) all += c;
		return kit.small(Library.number(Math.max(0, all - consumed)) + " shards still needed for level 10", x, y + px(4), w);
	}

	private static int parse(String text) {
		try {
			return Integer.parseInt(text);
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	// ---- Field guide and collections ----

	private int fieldGuide(String key, int x, int y, int w) {
		y = kit.title("Field guide", x, y);
		List<String> ids = guides.fieldGuide(key).stream().filter(id -> s.library.get(id) != null).toList();
		if (!ids.isEmpty()) y = s.entryGrid(ids, x, y, w) + px(12);
		for (String table : guides.tableKeys(key)) y = tableFolds(table, x, y, w);
		return y - px(12);
	}

	/** Every table of a key in its own fold. */
	private int tableFolds(String key, int x, int y, int w) {
		for (var table : guides.tables(key).entrySet()) {
			List<List<String>> rows = table.getValue();
			y = kit.fold("table:" + key + ":" + table.getKey(), table.getKey() + "  ·  " + label(key), x, y, w,
					top -> kit.table(rows, kit.inX(x), top + px(10), kit.inW(w))) + px(12);
		}
		return y;
	}

	private final Map<String, List<List<String>>> tierTables = new HashMap<>();

	private int collections(String key, int x, int y, int w) {
		y = kit.title("Collections", x, y);
		for (Guides.Collection col : guides.collections(key)) {
			String id = "collection" + col.id();
			y = kit.fold("col:" + col.id(), col.name() + " · " + col.maxTiers() + " tiers", x, y, w, top -> {
				double have = saved.counts.getOrDefault(id, 0.0);
				int at = kit.number(id, "Collected", have, kit.inX(x), top + px(4), Math.min(kit.inW(w), px(320)), n -> {
					saved.counts.put(id, n);
					save();
				});
				Guides.Tier next = col.tiers().stream().filter(tier -> tier.amount() > have).findFirst().orElse(null);
				at = kit.small(next == null ? "Collection complete" : Library.number(next.amount() - have) + " to tier " + next.tier() + "  ·  " + String.join(" · ", next.unlocks()),
						kit.inX(x), at + px(2), kit.inW(w)) + px(10);
				List<List<String>> rows = tierTables.computeIfAbsent(col.id(), n -> {
					List<List<String>> made = new ArrayList<>();
					made.add(List.of("Tier", "Total", "Unlocks"));
					for (Guides.Tier tier : col.tiers()) made.add(List.of(String.valueOf(tier.tier()), Library.number(tier.amount()), String.join(" · ", tier.unlocks())));
					return made;
				});
				return kit.table(rows, kit.inX(x), at, kit.inW(w));
			}) + px(12);
		}
		return y - px(12);
	}

	// ---- Data & credits ----

	private int credits(int x, int y, int w) {
		return kit.card(x, y, w, top -> {
			int left = x + px(20);
			int inner = w - px(40);
			int at = kit.title("Offline snapshot", left, top);
			at = kit.paragraph(Library.number(guides.apiCount()) + " Hypixel item records combined with NEU variants, mobs, NPCs and other IDs. Some items have no "
					+ "source data. XP calculations use base values. Pet templates show variable stats where no fixed value exists.", left, at, inner, 14, Weight.REGULAR, TEXT) + px(6);
			String date = DateTimeFormatter.ofPattern("d.M.yyyy", Locale.ROOT).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(guides.date()));
			at = kit.small("Hypixel resources · items, skills, collections, election · " + date, left, at, inner);
			at = kit.small("NotEnoughUpdates-REPO · MIT · see included license. Minecraft base icons via PrismarineJS. Independent fan project.", left, at, inner);
			at = kit.small("Adapted data © Hypixel SkyBlock Wiki contributors, CC BY-SA 4.0. Tables have been shortened and reformatted. See SOURCES.txt for URLs "
					+ "and license.", left, at, inner) + px(12);
			for (String key : guides.allTables()) {
				at = kit.fold("credits:" + key, label(key), left, at, inner, inside -> tableFolds(key, kit.inX(left), inside + px(10), kit.inW(inner)) - px(12)) + px(12);
			}
			return at - px(12);
		});
	}

	/** The tables of a guide, for the data credits test. */
	Map<String, Integer> tableCounts() {
		Map<String, Integer> counts = new LinkedHashMap<>();
		for (String key : guides.allTables()) counts.put(key, guides.tables(key).size());
		return counts;
	}

	static final int TEXT_COLOR = TEXT;
}
