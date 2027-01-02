package io.github.verplent.skyblockplanner;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What can come out of the case openings, how Hypixel writes it in the chat and in menus, and the strip that rolls by. */
public final class CaseLoot {
	/** Where loot comes from that can be opened like a case. */
	public enum Kind {
		NUCLEUS("nucleus", "Crystal Nucleus runs"), VANGUARD("vanguard", "Vanguard corpses"), KUUDRA("kuudra", "Kuudra chests"), DUNGEON("dungeon", "Dungeon chests");

		public final String key;
		public final String label;

		Kind(String key, String label) {
			this.key = key;
			this.label = label;
		}

		public static Kind of(String key) {
			for (Kind kind : values()) if (kind.key.equals(key)) return kind;
			return null;
		}

		/** Whether its loot is in a menu, and not in the chat. */
		public boolean menu() {
			return this == KUUDRA || this == DUNGEON;
		}
	}

	/** Something that was dropped, as it is written. */
	public record Drop(String name, int count) {
	}

	/** An item on the strip. chance: how likely one roll gives it, from 0 to 1. */
	public record Prize(String name, int count, int icon, String tier, double chance) {
	}

	private record File(Map<String, Map<String, Map<String, Double>>> dungeon, Map<String, Double> kuudra) {
	}

	/** How many items roll by, and which of them is the one that was dropped. */
	public static final int LENGTH = 58;
	public static final int TARGET = 52;

	private static final Pattern LINE = Pattern.compile("^▬{20,}$");
	private static final Pattern REPEATED = Pattern.compile(" \\(\\d+\\)$");
	private static final Pattern COUNT = Pattern.compile("^(.*?) x([\\d,]+)$");
	private static final Pattern COUNT_FIRST = Pattern.compile("^([\\d,]+)x (.*)$");
	private static final Pattern FORMAT = Pattern.compile("§.");
	/** Hypixel's own signs, like the one in front of a gemstone. */
	private static final Pattern SIGNS = Pattern.compile("[\\uE000-\\uF8FF]");
	/** XP and powder are no items. */
	private static final Pattern NO_ITEM = Pattern.compile("^(REWARDS|\\+.*|.* (Powder|Exp|XP|Experience)|.*Profit for.*|)$");
	private static final Pattern SPOILS = Pattern.compile("Profit for |just found |found an? .* in their |(RARE|INSANE|RNGESUS) (DROP|REWARD)", Pattern.CASE_INSENSITIVE);
	private static final Pattern DUNGEON_MENU = Pattern.compile("^(Wood|Gold|Diamond|Emerald|Obsidian|Bedrock)( Chest)*$");
	private static final Pattern KUUDRA_MENU = Pattern.compile("^(Free|Paid)( Chest)+$");
	private static final Pattern FLOOR = Pattern.compile("Floor ([IV]+)\\b");
	private static final Pattern SIDEBAR_FLOOR = Pattern.compile("The Catacombs \\(([FM][1-7])\\)");
	private static final List<String> ROMAN = List.of("I", "II", "III", "IV", "V", "VI", "VII");

	private final Library library;
	private final File file;
	private final Map<String, Double> nucleus = new LinkedHashMap<>();
	private final Map<String, Integer> amounts = new LinkedHashMap<>();

	private CaseLoot(Library library, File file, JsonObject calculator) {
		this.library = library;
		this.file = file;
		for (Map.Entry<String, JsonElement> entry : calculator.getAsJsonObject("loot").entrySet()) {
			double chance = 0;
			for (JsonElement roll : entry.getValue().getAsJsonArray()) {
				JsonArray one = roll.getAsJsonArray();
				chance += one.get(1).getAsDouble();
				amounts.merge(libraryName(entry.getKey()), one.get(0).getAsInt(), Math::min);
			}
			nucleus.put(libraryName(entry.getKey()), chance);
		}
	}

	public static CaseLoot load(Library library) {
		return new CaseLoot(library, read("cases", File.class), read("nucleus", JsonObject.class));
	}

	private static <T> T read(String name, Class<T> type) {
		try (InputStream in = CaseLoot.class.getResourceAsStream("/planner-data/" + name + ".json")) {
			if (in == null) throw new IOException("Missing planner-data/" + name + ".json");
			return new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), type);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	// ---- Large pictures ----

	/** Where the icons of the library are in case-icons.png, which scripts/make-case-icons.py makes. */
	private static final Map<Integer, Integer> SHARP = new LinkedHashMap<>();
	static {
		for (int icon : read("case-icons", int[].class)) SHARP.put(icon, SHARP.size());
	}

	/** The place of an icon among the large ones, or -1. */
	public static int sharpIcon(int icon) {
		return SHARP.getOrDefault(icon, -1);
	}

	public static int sharpIcons() {
		return SHARP.size();
	}

	// ---- What the chat says ----

	/** Without colors, Hypixel's signs, and the (2) that some mods put behind a line that came twice. */
	public static String plain(String line) {
		String text = SIGNS.matcher(FORMAT.matcher(line).replaceAll("")).replaceAll("");
		return REPEATED.matcher(text.stripTrailing()).replaceAll("").stripTrailing();
	}

	/** Whether this is the line that loot begins and ends with. */
	public static boolean separator(String plain) {
		return LINE.matcher(plain.strip()).matches();
	}

	/** Whose loot comes after this line, or null. */
	public static Kind header(String plain) {
		if (!plain.startsWith(" ")) return null;
		String text = plain.strip();
		if (text.startsWith("CRYSTAL NUCLEUS LOOT BUNDLE")) return Kind.NUCLEUS;
		return text.startsWith("VANGUARD CORPSE LOOT!") ? Kind.VANGUARD : null;
	}

	/** The item of a line, or null if it is none. */
	public static Drop drop(String plain) {
		String text = plain.strip().replaceFirst("^RARE REWARD! ", "");
		if (NO_ITEM.matcher(text).matches() || separator(text)) return null;
		Matcher count = COUNT.matcher(text);
		if (count.matches()) return NO_ITEM.matcher(count.group(1)).matches() ? null : new Drop(count.group(1), number(count.group(2)));
		count = COUNT_FIRST.matcher(text);
		return count.matches() ? new Drop(count.group(2), number(count.group(1))) : new Drop(text, 1);
	}

	private static int number(String text) {
		try {
			return Integer.parseInt(text.replace(",", ""));
		} catch (NumberFormatException e) {
			return 1;
		}
	}

	/** Whether a line that comes while an item still rolls tells what it is. */
	public static boolean spoils(String plain) {
		return SPOILS.matcher(plain).find();
	}

	// ---- What the menus say ----

	/** What a menu with this title has the loot of, or null. */
	public static Kind menu(String title) {
		String text = plain(title).strip();
		return KUUDRA_MENU.matcher(text).matches() ? Kind.KUUDRA : DUNGEON_MENU.matcher(text).matches() ? Kind.DUNGEON : null;
	}

	/** The floor in the title of a menu or a line of the sidebar, like F7 or M3, or null. */
	public static String floor(String text) {
		String plain = plain(text);
		Matcher sidebar = SIDEBAR_FLOOR.matcher(plain);
		if (sidebar.find()) return sidebar.group(1);
		Matcher title = FLOOR.matcher(plain);
		if (!title.find() || !ROMAN.contains(title.group(1))) return null;
		return (plain.contains("Master") || plain.startsWith("MM ") ? "M" : "F") + (ROMAN.indexOf(title.group(1)) + 1);
	}

	// ---- The items ----

	/** How the library calls it. */
	private static String libraryName(String name) {
		return name.endsWith(" Book") && name.matches(".* [IVX]+ Book") ? "Enchanted Book (" + name.substring(0, name.length() - 5) + ")" : name;
	}

	/**
	 * Everything a kind can give.
	 * @param where the title of a dungeon's chest, or null
	 * @param floor like F7, or null if it is not known
	 */
	public List<Prize> pool(Kind kind, String where, String floor) {
		Map<String, Double> chances = new LinkedHashMap<>();
		switch (kind) {
			case NUCLEUS -> chances.putAll(nucleus);
			case VANGUARD -> {
				Library.Entry corpse = library.get("SKYBLOCK_CORPSE_VANGUARD");
				if (corpse != null) for (JsonElement line : corpse.loot()) {
					Library.Entry entry = library.get(line.getAsJsonArray().get(0).getAsString());
					if (entry != null) chances.put(entry.n(), Double.parseDouble(line.getAsJsonArray().get(1).getAsString().replace("%", "")) / 100);
				}
			}
			case KUUDRA -> chances.putAll(file.kuudra);
			case DUNGEON -> {
				Map<String, Map<String, Double>> chests = file.dungeon.getOrDefault(floor == null ? "F7" : floor, file.dungeon.get("F7"));
				String chest = where == null ? "Bedrock" : plain(where).strip().split(" ")[0];
				// The lower floors have no Bedrock Chest.
				chances.putAll(chests.getOrDefault(chest, file.dungeon.get("F7").getOrDefault(chest, chests.get("Obsidian"))));
			}
		}
		double all = kind.menu() ? chances.values().stream().mapToDouble(Double::doubleValue).sum() : 1;
		List<Prize> pool = new ArrayList<>();
		chances.forEach((name, chance) -> pool.add(prize(name, amounts.getOrDefault(name, 1), chance / all)));
		return pool;
	}

	private Prize prize(String name, int count, double chance) {
		Library.Entry entry = library.named(name);
		return entry == null ? new Prize(name, count, -1, null, chance) : new Prize(name, count, entry.icon(), entry.tier(), chance);
	}

	/** @param id the item's SkyBlock id, or null if only its name is known */
	public Prize prize(Drop drop, String id, List<Prize> pool) {
		String name = libraryName(drop.name());
		Library.Entry entry = library.named(name);
		if (entry == null && id != null) entry = library.get(id);
		String known = entry == null ? name : entry.n();
		for (Prize prize : pool) if (prize.name.equals(known) || prize.name.equals(name)) return new Prize(name, drop.count(), prize.icon, prize.tier, prize.chance);
		// It is not in the tables. The essence is always there.
		String tier = entry == null ? null : entry.tier();
		double chance = name.endsWith(" Essence") ? 1 : switch (tier == null ? "" : tier) {
			case "RARE" -> 0.05;
			case "EPIC" -> 0.02;
			case "LEGENDARY" -> 0.005;
			case "MYTHIC", "DIVINE", "SPECIAL", "VERY_SPECIAL", "SUPREME" -> 0.002;
			default -> 0.2;
		};
		return new Prize(name, drop.count(), entry == null ? -1 : entry.icon(), tier, chance);
	}

	/** The best first: what is the least likely. */
	public static List<Prize> best(List<Prize> prizes) {
		return prizes.stream().sorted(Comparator.comparingDouble(Prize::chance)).toList();
	}

	/** The items that roll by, with the one that was dropped at {@link #TARGET}. Rare ones come more often than they drop, to have something to hope for. */
	public static List<Prize> strip(Prize won, List<Prize> pool, RandomGenerator random) {
		List<Prize> strip = new ArrayList<>();
		for (int i = 0; i < LENGTH; i++) {
			if (i == TARGET) {
				strip.add(won);
				continue;
			}
			Prize last = strip.isEmpty() ? null : strip.getLast();
			Prize next = pool.isEmpty() ? won : pick(pool, random);
			// Not twice in a row, if there is something else.
			for (int tries = 0; tries < 4 && last != null && next.name.equals(last.name); tries++) next = pick(pool, random);
			strip.add(next);
		}
		return strip;
	}

	/** One of them, rare ones less often, but not as rarely as they drop. */
	public static Prize pick(List<Prize> pool, RandomGenerator random) {
		double all = 0;
		for (Prize prize : pool) all += Math.pow(prize.chance, 0.35);
		double at = random.nextDouble() * all;
		for (Prize prize : pool) {
			at -= Math.pow(prize.chance, 0.35);
			if (at <= 0) return prize;
		}
		return pool.getLast();
	}

	/** How many items have gone by at this part of the roll, from 0 to 1. Fast, and then slower and slower. */
	public static double rolled(double part, double end) {
		double rest = 1 - Math.clamp(part, 0, 1);
		return end * (1 - rest * rest * rest * rest);
	}
}
