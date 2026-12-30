package io.github.verplent.skyblockplanner;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * The item library of the desktop planner: every item, mob and NPC with its details, in the order of the desktop's
 * library. scripts/make-library.py writes it. The search works like the one of the desktop planner.
 */
public final class Library {
	private static final int FORMAT = 1;
	public static final List<String> RARITIES = List.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC", "DIVINE", "SUPREME",
			"SPECIAL", "VERY_SPECIAL", "UNOBTAINABLE");
	private static final Pattern NOT_LETTER = Pattern.compile("[^a-z0-9]");
	private static final Pattern PET = Pattern.compile(";\\d$");

	/**
	 * @param l the lines of the item's text in the game
	 * @param routes how to get it: crafting, the Forge, shops, Kat and drops
	 * @param use the ids of what it is used in
	 * @param offers what an NPC sells
	 * @param loot what a mob drops, with the chance
	 * @param rift how to get it in the Rift
	 * @param folds the other fields of its details, each its title and value
	 */
	public record Entry(String id, String n, Integer icon, String tier, String cat, List<String> l, String hint, JsonArray routes, List<String> use,
			List<String> offers, JsonArray loot, String rift, List<JsonArray> folds) {
		public Entry {
			icon = icon == null ? -1 : icon;
			l = l == null ? List.of() : l;
			routes = routes == null ? new JsonArray() : routes;
			use = use == null ? List.of() : use;
			offers = offers == null ? List.of() : offers;
			loot = loot == null ? new JsonArray() : loot;
			folds = folds == null ? List.of() : folds;
		}

		/** What the library shows next to the name: the rarity, else the kind of thing. */
		public String tag() {
			if (tier != null) return tier.replace('_', ' ');
			return cat == null ? "" : cat;
		}
	}

	private record File(int format, int logo, Map<String, Integer> nav, Map<String, String> alias, Map<String, String> shards, List<Entry> items, List<Entry> others) {
	}

	private final List<Entry> items;
	private final int logo;
	private final Map<String, Integer> nav = new HashMap<>();
	private final Map<String, Integer> place = new HashMap<>();
	private final Map<String, Entry> byId = new HashMap<>();
	private final Map<String, String> alias;
	private final Map<String, List<String>> sources = new HashMap<>();
	private final Map<String, String> shards;
	private final Map<String, Entry> byName = new HashMap<>();
	/** The ids of each pet, from common to its highest rarity. */
	private final Map<String, List<String>> pets = new HashMap<>();
	private final List<String[]> index = new ArrayList<>();

	private Library(File file) {
		if (file.format != FORMAT) throw new JsonParseException("The library has another format than this version reads");
		alias = file.alias == null ? Map.of() : file.alias;
		shards = file.shards == null ? Map.of() : file.shards;
		alias.forEach((from, to) -> sources.computeIfAbsent(to, key -> new ArrayList<>(List.of(key))).add(from));
		logo = file.logo;
		// The desktop's side menu writes more after some names, like › or T2.
		file.nav.forEach((label, icon) -> nav.putIfAbsent(label.replaceAll("[›]|T\\d+$", "").strip(), icon));
		List<Entry> all = new ArrayList<>(file.items);
		all.addAll(file.others);
		for (Entry entry : all) byId.put(entry.id, entry);
		for (String id : new TreeSet<>(byId.keySet())) {
			String pet = petId(id);
			if (pet != null) pets.computeIfAbsent(pet, key -> new ArrayList<>()).add(id);
		}
		// Pets have their rarity only in their id.
		List<Entry> withTiers = new ArrayList<>();
		for (Entry entry : file.items) {
			if (entry.tier == null && petId(entry.id) != null) {
				int rarity = entry.id.charAt(entry.id.length() - 1) - '0';
				entry = new Entry(entry.id, entry.n, entry.icon, RARITIES.get(rarity), entry.cat, entry.l, entry.hint, entry.routes, entry.use,
						entry.offers, entry.loot, entry.rift, entry.folds);
				byId.put(entry.id, entry);
			}
			withTiers.add(entry);
		}
		items = List.copyOf(withTiers);
		for (Entry entry : items) {
			place.put(entry.id, place.size());
			byName.putIfAbsent(entry.n, entry);
			index.add(new String[] {entry.id, norm(entry.n), norm(entry.id)});
		}
	}

	public static Library load() {
		try (InputStream in = Library.class.getResourceAsStream("/planner-data/library.json")) {
			if (in == null) throw new IOException("Missing planner-data/library.json");
			return new Library(new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), File.class));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	public List<Entry> items() {
		return items;
	}

	/** The icon of the desktop planner's logo. */
	public int logo() {
		return logo;
	}

	/** The icon of an entry of the desktop's side menu, -1 for none. */
	public int navIcon(String label) {
		// The desktop's menu also names a page with a "›" after it, where it opens a folder of pages.
		return nav.getOrDefault(label, nav.getOrDefault(label + "›", -1));
	}

	/** The other rarities of a pet, from common up, or nothing for things that are not pets. */
	public List<Entry> rarities(String id) {
		String pet = petId(id);
		if (pet == null) return List.of();
		return pets.get(pet).stream().map(byId::get).toList();
	}

	/** The place of an id in the library, for sorting like the desktop planner. */
	public int placeOf(String id) {
		return place.getOrDefault(real(id), Integer.MAX_VALUE);
	}

	/** How many icons the library has in textures/icons.png, at most. */
	public int iconCount() {
		int most = byId.values().stream().mapToInt(entry -> entry.icon + 1).max().orElse(0);
		for (int icon : nav.values()) most = Math.max(most, icon + 1);
		return Math.max(most, logo + 1);
	}

	/** The entry of an id, also of the ids of merged duplicates. */
	public Entry get(String id) {
		return id == null ? null : byId.get(real(id));
	}

	/** The library's entry of an item with this name, for items of the recipes. */
	public Entry named(String name) {
		return byName.get(name);
	}

	/** Everything Hypixel may call this item: its own id and those of merged duplicates. */
	public List<String> sources(String id) {
		return sources.getOrDefault(id, List.of(id));
	}

	/** The names the Bazaar may list this item under: its ids, as an enchantment, and as a shard. */
	public List<String> bazaarNames(String id) {
		List<String> names = new ArrayList<>(sources(id));
		names.add("ENCHANTMENT_" + id.replace(';', '_'));
		Entry entry = get(id);
		String shard = shards.get(id);
		if (shard == null && entry != null) shard = "SHARD_" + entry.n().replaceAll(" Shard$", "").toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9]+", "_");
		if (shard != null) names.add(shard);
		return names;
	}

	private String real(String id) {
		return alias.getOrDefault(id, id);
	}

	static String norm(String text) {
		return NOT_LETTER.matcher(text.toLowerCase(Locale.ROOT)).replaceAll("");
	}

	private String petId(String id) {
		Entry entry = byId.get(id);
		return PET.matcher(id).find() && entry != null && entry.n.endsWith(" Pet") ? id.substring(0, id.length() - 2) : null;
	}

	/** The library's results for a search, with names and ids: the same name first. Each pet comes once. */
	public List<Entry> find(String query, String category, String tier) {
		String q = real(query.strip());
		String s = norm(q);
		List<String> ids;
		if (s.isEmpty()) {
			ids = items.stream().map(Entry::id).toList();
		} else {
			ids = index.stream().filter(entry -> entry[1].contains(s) || entry[2].contains(s))
					.sorted(Comparator.comparingInt(entry -> entry[0].equals(q) || entry[1].equals(s) ? 0 : entry[2].equals(s) ? 1 : entry[1].startsWith(s) ? 2 : 3))
					.map(entry -> entry[0]).toList();
		}
		ids = ids.stream().filter(id -> {
			Entry entry = byId.get(id);
			return (category.isEmpty() || category.equals(entry.cat)) && (tier.isEmpty() || tier.equals(entry.tier));
		}).toList();
		return onePet(ids, q).stream().map(byId::get).toList();
	}

	private List<String> onePet(List<String> ids, String query) {
		Set<String> has = new HashSet<>(ids);
		Set<String> seen = new HashSet<>();
		List<String> result = new ArrayList<>();
		String queried = byId.containsKey(query) ? petId(query) : null;
		for (String id : ids) {
			String pet = petId(id);
			if (pet == null) {
				result.add(id);
			} else if (seen.add(pet)) {
				if (pet.equals(queried) && has.contains(query)) {
					result.add(query);
				} else {
					List<String> all = pets.get(pet);
					for (int i = all.size() - 1; i >= 0; i--) {
						if (has.contains(all.get(i))) {
							result.add(all.get(i));
							break;
						}
					}
				}
			}
		}
		return result;
	}

	/** The kinds of things for the filter, in the order of the alphabet. */
	public List<String> categories() {
		return items.stream().map(Entry::cat).filter(cat -> cat != null).distinct().sorted().toList();
	}

	/** The rarities for the filter, from common up. */
	public List<String> tiers() {
		return items.stream().map(Entry::tier).filter(tier -> tier != null).distinct()
				.sorted(Comparator.comparingInt(tier -> RARITIES.indexOf(tier) < 0 ? RARITIES.size() : RARITIES.indexOf(tier))).toList();
	}

	/** The words of a field, like MINING_SPEED to MINING SPEED. Skills have their own names. */
	public static String label(String key) {
		return switch (key) {
			case "CATACOMBS" -> "Catacombs";
			case "SLAYER" -> "Slayer";
			case "RIFT" -> "The Rift";
			default -> key.replace('_', ' ');
		};
	}

	/** Numbers like the desktop planner writes them. */
	public static String number(double value) {
		if (value == Math.rint(value) && Math.abs(value) < 1e15) return String.format(Locale.ROOT, "%,d", (long) value);
		return String.format(Locale.ROOT, "%,.3f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
	}

	/** A value of the details tables: lists with dots, objects as key → value. */
	public static String pretty(JsonElement value) {
		if (value == null || value.isJsonNull()) return "—";
		if (value.isJsonPrimitive()) {
			var primitive = value.getAsJsonPrimitive();
			return primitive.isNumber() ? number(primitive.getAsDouble()) : primitive.getAsString().replace('_', ' ');
		}
		List<String> parts = new ArrayList<>();
		if (value.isJsonArray()) {
			for (JsonElement element : value.getAsJsonArray()) parts.add(pretty(element));
			return String.join(" · ", parts);
		}
		for (var entry : value.getAsJsonObject().entrySet()) parts.add(label(entry.getKey()) + " → " + pretty(entry.getValue()));
		return String.join("  /  ", parts);
	}

	/** The rows of a fold of the details whose value is an object: the field and its value, like the desktop's table. */
	public static Map<String, String> rows(JsonElement value) {
		Map<String, String> rows = new LinkedHashMap<>();
		if (value == null || !value.isJsonObject()) return rows;
		for (var entry : value.getAsJsonObject().entrySet()) rows.put(label(entry.getKey()), pretty(entry.getValue()));
		return rows;
	}
}
