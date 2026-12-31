package io.github.verplent.skyblockplanner;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The desktop planner's Nucleus Calculator, Kat's pet care and the Museum: their data, and the sums of the
 * calculator and the museum done the way the desktop's planner.js and museum.js do them.
 */
public final class Pages {
	// ---- Nucleus Calculator ----

	/** One roll that gives an item: how many, and its chance. */
	public record Roll(int count, double chance) {
	}

	/** What the calculator says: runs on average, items per run, rolls per run, and the chances, or -1 where it does not know. */
	public record Odds(long estimate, double perRun, double rolls, double atEstimate, long half, long most, long nearly) {
	}

	// ---- Kat ----

	/** A stat of a pet: its name, color, and its value at the first and the last level. */
	public record Stat(String name, String color, String from, String to) {
	}

	/** A part of a bonus effect's text: words, a color, and the value at the last level, or null. */
	public record Part(String words, String color, String last) {
	}

	public record Ability(String name, List<Part> text) {
	}

	/** What Kat wants for a step: coins, seconds, and items with their amounts. */
	public record Cost(long coins, long seconds, List<Map.Entry<String, Long>> items) {
	}

	/** A rarity of a pet: its library id, its other name, Kat's price to reach it, its stats and effects, and the levels they are for. */
	public record Rarity(String name, String id, String other, Cost kat, List<Stat> stats, List<Ability> abilities, int first, int last) {
	}

	public record Pet(String name, String type, List<Rarity> rarities) {
	}

	// ---- Museum ----

	/** Something to donate: an item or a set, the XP it gives, its items, and the upgrade it counts through. */
	public record Donation(String key, String name, boolean set, String category, int xp, List<String> ids, String upper) {
	}

	public static final List<String> RARITIES = List.of("Common", "Uncommon", "Rare", "Epic", "Legendary", "Mythic");
	/** The Taming level Kat asks for before she upgrades a pet to this rarity. */
	public static final Map<String, Integer> TAMING = Map.of("Uncommon", 1, "Rare", 5, "Epic", 10, "Legendary", 20, "Mythic", 25);
	private static final Pattern RARITY_ID = Pattern.compile(";\\d$");
	private static final Pattern PET_NAME = Pattern.compile("(.+) Pet( — \\w+)?");
	public static final int PER_MILESTONE = 100;
	public static final int MILESTONES = 40;
	/** What a milestone gives on top of +1% Bits and +2% bank interest. */
	public static final Map<Integer, String> REWARDS = new LinkedHashMap<>();

	static {
		REWARDS.put(3, "Deluxe Bank Upgrade, Museum Appraisal Service");
		REWARDS.put(5, "Travel Scroll to Museum");
		REWARDS.put(6, "Super Deluxe Bank Upgrade");
		REWARDS.put(8, "The Hex");
		REWARDS.put(10, "Dust the Fish, Premier Bank Upgrades, Shen’s Auction, Flower Minion XII recipe");
		REWARDS.put(12, "Collecting Top Hat Emblem");
		REWARDS.put(14, "Luxurious Bank Upgrade");
		REWARDS.put(18, "Palatial Bank Upgrade");
		REWARDS.put(20, "Eon the Fish, Shen’s Special");
		REWARDS.put(24, "Golden Collecting Top Hat Emblem");
	}

	private final List<String> lootOrder = new ArrayList<>();
	private final Map<String, List<Roll>> loot = new LinkedHashMap<>();
	private final Map<String, Integer> lootIcons = new HashMap<>();
	private final List<Pet> pets = new ArrayList<>();
	/** The pets by their library id without the rarity, and by their name. */
	private final Map<String, Pet> petIds = new HashMap<>();
	private final Map<String, Pet> petNames = new HashMap<>();
	private final Map<String, String> materials = new HashMap<>();
	private final List<Donation> donations = new ArrayList<>();
	private final Map<String, Donation> byKey = new HashMap<>();
	private final Map<String, List<Donation>> lower = new HashMap<>();

	private Pages(JsonObject nucleus, JsonObject pages) {
		for (JsonElement name : nucleus.getAsJsonArray("order")) lootOrder.add(name.getAsString());
		for (var entry : nucleus.getAsJsonObject("loot").entrySet()) {
			List<Roll> rolls = new ArrayList<>();
			for (JsonElement roll : entry.getValue().getAsJsonArray()) rolls.add(new Roll(roll.getAsJsonArray().get(0).getAsInt(), roll.getAsJsonArray().get(1).getAsDouble()));
			loot.put(entry.getKey(), rolls);
		}
		for (var entry : nucleus.getAsJsonObject("icons").entrySet()) lootIcons.put(entry.getKey(), entry.getValue().getAsInt());

		JsonObject kat = pages.getAsJsonObject("kat");
		JsonObject all = kat.getAsJsonObject("pets");
		for (var entry : kat.getAsJsonObject("materials").entrySet()) if (!entry.getValue().isJsonNull()) materials.put(entry.getKey(), entry.getValue().getAsString());
		for (JsonElement name : kat.getAsJsonArray("order")) {
			JsonObject pet = all.getAsJsonObject(name.getAsString());
			List<Rarity> rarities = new ArrayList<>();
			for (var r : pet.getAsJsonObject("rarities").entrySet()) rarities.add(rarity(r.getKey(), r.getValue().getAsJsonObject()));
			Pet added = new Pet(name.getAsString(), text(pet, "type"), rarities);
			pets.add(added);
			petNames.put(added.name(), added);
			for (Rarity r : rarities) petIds.put(RARITY_ID.matcher(r.id()).replaceFirst(""), added);
		}

		for (JsonElement element : pages.getAsJsonObject("museum").getAsJsonArray("donations")) {
			JsonObject d = element.getAsJsonObject();
			List<String> ids = new ArrayList<>();
			for (JsonElement id : d.getAsJsonArray("ids")) ids.add(id.getAsString());
			Donation donation = new Donation(text(d, "key"), text(d, "name"), d.get("set").getAsBoolean(), text(d, "category"), d.get("xp").getAsInt(), ids, text(d, "upper"));
			donations.add(donation);
			byKey.put(donation.key(), donation);
		}
		for (Donation d : donations) if (d.upper() != null) lower.computeIfAbsent(d.upper(), k -> new ArrayList<>()).add(d);
	}

	private static String text(JsonObject o, String key) {
		JsonElement e = o.get(key);
		return e == null || e.isJsonNull() ? null : e.getAsString();
	}

	private static Rarity rarity(String name, JsonObject row) {
		Cost cost = null;
		if (row.has("kat") && row.get("kat").isJsonArray()) {
			JsonArray k = row.getAsJsonArray("kat");
			List<Map.Entry<String, Long>> items = new ArrayList<>();
			for (JsonElement item : k.get(2).getAsJsonArray()) items.add(Map.entry(item.getAsJsonArray().get(0).getAsString(), item.getAsJsonArray().get(1).getAsLong()));
			cost = new Cost(k.get(0).getAsLong(), k.get(1).getAsLong(), items);
		}
		List<Stat> stats = new ArrayList<>();
		if (row.has("stats")) for (JsonElement s : row.getAsJsonArray("stats")) {
			JsonArray a = s.getAsJsonArray();
			String from = a.get(2).getAsString();
			stats.add(new Stat(a.get(0).getAsString(), a.get(1).isJsonNull() ? null : a.get(1).getAsString(), from, a.size() > 3 ? a.get(3).getAsString() : from));
		}
		List<Ability> abilities = new ArrayList<>();
		if (row.has("abilities")) for (JsonElement s : row.getAsJsonArray("abilities")) {
			JsonArray a = s.getAsJsonArray();
			List<Part> parts = new ArrayList<>();
			for (JsonElement p : a.get(1).getAsJsonArray()) {
				JsonArray part = p.getAsJsonArray();
				String color = part.size() > 1 && !part.get(1).isJsonNull() ? part.get(1).getAsString() : null;
				parts.add(new Part(part.get(0).getAsString(), color, part.size() > 2 ? part.get(2).getAsString() : null));
			}
			abilities.add(new Ability(a.get(0).getAsString(), parts));
		}
		int first = 1;
		int last = 100;
		if (row.has("levels") && row.get("levels").isJsonArray()) {
			JsonArray l = row.getAsJsonArray("levels");
			first = l.get(0).getAsInt();
			last = l.size() > 1 ? l.get(1).getAsInt() : first;
		}
		return new Rarity(name, text(row, "id"), text(row, "name"), cost, stats, abilities, first, last);
	}

	public static Pages load() {
		return new Pages(read("/planner-data/nucleus.json"), read("/planner-data/pages.json"));
	}

	private static JsonObject read(String path) {
		try (InputStream in = Pages.class.getResourceAsStream(path)) {
			if (in == null) throw new IOException("Missing " + path);
			return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	// ---- Nucleus Calculator ----

	/** The items of the Crystal Nucleus's loot, in the desktop's order. */
	public List<String> lootNames() {
		return lootOrder;
	}

	public int lootIcon(String name) {
		return lootIcons.getOrDefault(name, -1);
	}

	/**
	 * The runs it takes to get a number of an item: 17 rolls on average, one more with each of Miner's Blessing and
	 * High Roller, and the Mole's and the extra roll's chance of one more. Up to 200 of an item, also the runs with a
	 * 50, 90 and 95% chance.
	 */
	public Odds odds(String item, int wanted, boolean blessing, boolean roller, double moleLevel, double extraPercent) {
		int target = Math.clamp(wanted, 1, 1_000_000);
		int fixed = (blessing ? 1 : 0) + (roller ? 1 : 0);
		double mole = Math.clamp(moleLevel, 0, 100) / 100;
		double bonus = Math.clamp(extraPercent, 0, 65) / 100;
		List<Roll> rows = loot.get(item);
		int guaranteed = item.matches("^Fine (Ruby|Amethyst|Jade|Amber|Sapphire|Topaz|Jasper) Gemstone$") ? 1 : 0;
		double rolls = 17 + fixed + mole + bonus;
		double each = 0;
		for (Roll r : rows) each += r.count() * r.chance();
		double mu = guaranteed + rolls * each;
		long estimate = (long) Math.ceil(target / mu);
		if (target > 200) return new Odds(estimate, mu, rolls, -1, -1, -1, -1);

		double[] roll = unit(target);
		for (Roll r : rows) {
			roll[0] -= r.chance();
			if (r.count() < target) roll[r.count()] += r.chance();
		}
		double[] run = new double[target];
		double[] cur = unit(target);
		for (int i = 1; i <= 20 + fixed; i++) {
			cur = conv(cur, roll, target);
			if (i >= 14 + fixed) for (int j = 0; j < target; j++) run[j] += cur[j] / 7;
		}
		for (double chance : new double[] {mole, bonus}) {
			double[] x = conv(run, roll, target);
			for (int i = 0; i < target; i++) run[i] = run[i] * (1 - chance) + x[i] * chance;
		}
		if (guaranteed > 0) {
			double[] x = new double[target];
			System.arraycopy(run, 0, x, 1, target - 1);
			run = x;
		}
		double[] one = run;
		java.util.function.LongToDoubleFunction probability = r -> {
			double[] a = unit(target);
			double[] b = one;
			long left = r;
			while (left > 0) {
				if (left % 2 == 1) a = conv(a, b, target);
				left /= 2;
				if (left > 0) b = conv(b, b, target);
			}
			double sum = 0;
			for (double v : a) sum += v;
			return Math.clamp(1 - sum, 0, 1);
		};
		java.util.function.DoubleToLongFunction quantile = p -> {
			long hi = Math.max(1, estimate);
			long lo = 0;
			while (probability.applyAsDouble(hi) < p && hi < 1_000_000_000L) hi *= 2;
			while (hi - lo > 1) {
				long mid = (hi + lo) / 2;
				if (probability.applyAsDouble(mid) >= p) hi = mid;
				else lo = mid;
			}
			return hi;
		};
		return new Odds(estimate, mu, rolls, probability.applyAsDouble(estimate), quantile.applyAsLong(.5), quantile.applyAsLong(.9), quantile.applyAsLong(.95));
	}

	private static double[] unit(int n) {
		double[] a = new double[n];
		a[0] = 1;
		return a;
	}

	private static double[] conv(double[] a, double[] b, int n) {
		double[] c = new double[n];
		for (int i = 0; i < n; i++) {
			if (a[i] == 0) continue;
			for (int j = 0; j < n - i; j++) if (b[j] != 0) c[i + j] += a[i] * b[j];
		}
		return c;
	}

	// ---- Kat ----

	public List<Pet> pets() {
		return pets;
	}

	/** The pet of a library id like SCATHA;4, or null for things that are not pets. */
	public Pet petOf(String id) {
		Matcher rarity = RARITY_ID.matcher(id);
		return rarity.find() ? petIds.get(rarity.replaceFirst("")) : null;
	}

	/** The pet of a recipe like "Scatha Pet — Epic", or null for things that are not pets. */
	public Pet petNamed(String item) {
		Matcher name = PET_NAME.matcher(item);
		return name.matches() ? petNames.get(name.group(1)) : null;
	}

	/** The library id of an item Kat asks for, or null. */
	public String material(String name) {
		return materials.get(name);
	}

	/** The steps Kat can do for a pet: the rarities with her price. */
	public static List<Rarity> upgrades(Pet pet) {
		return pet.rarities().stream().filter(r -> r.kat() != null).toList();
	}

	/** How long something takes, like the desktop shows it: "1d 2h 3m". */
	public static String duration(long seconds) {
		long[][] units = {{86400, 'd'}, {3600, 'h'}, {60, 'm'}, {1, 's'}};
		StringBuilder out = new StringBuilder();
		long t = seconds;
		for (long[] unit : units) {
			long n = t / unit[0];
			t %= unit[0];
			if (n > 0) out.append(out.isEmpty() ? "" : " ").append(n).append((char) unit[1]);
		}
		return out.toString();
	}

	// ---- Museum ----

	public List<Donation> donations() {
		return donations;
	}

	public Donation donation(String key) {
		return byKey.get(key);
	}

	public List<Donation> lower(Donation d) {
		return lower.getOrDefault(d.key(), List.of());
	}

	public static int xp(List<Donation> list) {
		int sum = 0;
		for (Donation d : list) sum += d.xp();
		return sum;
	}

	/** The upgrade a donation counts through, because it is donated, or null. */
	public Donation through(Donation d, Predicate<String> own) {
		for (Donation next = byKey.get(d.upper()); next != null; next = byKey.get(next.upper())) if (own.test(next.key())) return next;
		return null;
	}

	public boolean done(Donation d, Predicate<String> own) {
		return own.test(d.key()) || through(d, own) != null;
	}

	/** The XP for donating this now, with the earlier tiers it also counts for. */
	public int gain(Donation d, Predicate<String> own) {
		if (done(d, own)) return 0;
		int sum = d.xp();
		for (Donation l : lower(d)) sum += gain(l, own);
		return sum;
	}

	/** "100 XP to milestone 1: +1% Bits, +2% bank interest." */
	public static String nextMilestone(int now, int all) {
		if (now >= all) return "Everything is donated.";
		int reached = Math.min(MILESTONES, now / PER_MILESTONE);
		int left = (reached + 1) * PER_MILESTONE - now;
		String reward = REWARDS.get(reached + 1);
		return Library.number(left) + " XP to milestone " + (reached + 1) + ": " + (reward == null ? "" : reward + ", ") + "+1% Bits, +2% bank interest.";
	}
}
