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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The pages of the skills, the bosses and the areas of the desktop planner, and its data credits: their texts, the XP
 * of every level, the tables of the wiki, the collections, the Rift checklist and the attribute shards. They come from
 * the desktop planner's GUIDES_DB and guides.js.
 */
public final class Guides {
	/** A skill: its name and, for every level, the XP from 0 and what it unlocks. */
	public record Skill(String name, int maxLevel, long[] totals, List<List<String>> unlocks) {
	}

	/** A collection of a skill and its tiers. */
	public record Collection(String id, String name, int maxTiers, List<Tier> tiers) {
	}

	public record Tier(int tier, long amount, List<String> unlocks) {
	}

	/** A task of the Rift checklist. */
	public record Task(String id, String name, String description) {
	}

	/** An attribute shard of the Hunting page. */
	public record Shard(String displayName, String rarity, String internalName, String abilityName, String alignment, String shardId) {
	}

	/** A shortcut of the Mining page. */
	public record Shortcut(String title, String text, String key) {
	}

	/** What a level planner shows: the XP still needed, or that the levels do not fit. */
	public record Plan(boolean valid, double need, long target, long count) {
	}

	/** Every page, in the order of the desktop's side menu, with its icon, text, items and tables. */
	private final Map<String, List<String>> names = new LinkedHashMap<>();
	private final Map<String, Skill> skills = new LinkedHashMap<>();
	private final Map<String, long[][]> bosses = new LinkedHashMap<>();
	private final long[] cata;
	private final Map<String, Map<String, List<List<String>>>> tables = new LinkedHashMap<>();
	private final Map<String, List<Collection>> cols = new LinkedHashMap<>();
	private final Map<String, List<Task>> rift = new LinkedHashMap<>();
	private final List<Shard> shards = new ArrayList<>();
	private final Map<String, int[]> shardLevels = new LinkedHashMap<>();
	private final Map<String, List<String>> recipes = new LinkedHashMap<>();
	private final List<Shortcut> quick = new ArrayList<>();
	private final long apiCount;
	private final long date;

	private Guides(JsonObject file) {
		file.getAsJsonObject("names").entrySet().forEach(entry -> names.put(entry.getKey(), strings(entry.getValue().getAsJsonArray())));
		for (var entry : file.getAsJsonObject("skills").entrySet()) {
			JsonObject skill = entry.getValue().getAsJsonObject();
			JsonArray levels = skill.getAsJsonArray("levels");
			long[] totals = new long[levels.size()];
			List<List<String>> unlocks = new ArrayList<>();
			for (int i = 0; i < levels.size(); i++) {
				JsonObject level = levels.get(i).getAsJsonObject();
				totals[i] = level.get("totalExpRequired").getAsLong();
				unlocks.add(strings(level.getAsJsonArray("unlocks")));
			}
			skills.put(entry.getKey(), new Skill(skill.get("name").getAsString(), skill.get("maxLevel").getAsInt(), totals, unlocks));
		}
		for (var entry : file.getAsJsonObject("bosses").entrySet()) {
			JsonArray boss = entry.getValue().getAsJsonArray();
			bosses.put(entry.getKey(), new long[][] {longs(boss.get(0).getAsJsonArray()), longs(boss.get(1).getAsJsonArray())});
		}
		cata = longs(file.getAsJsonArray("cata"));
		for (var entry : file.getAsJsonObject("tables").entrySet()) {
			Map<String, List<List<String>>> group = new LinkedHashMap<>();
			for (var table : entry.getValue().getAsJsonObject().entrySet()) {
				List<List<String>> rows = new ArrayList<>();
				for (JsonElement row : table.getValue().getAsJsonArray()) rows.add(strings(row.getAsJsonArray()));
				group.put(table.getKey(), rows);
			}
			tables.put(entry.getKey(), group);
		}
		for (var entry : file.getAsJsonObject("cols").entrySet()) {
			List<Collection> list = new ArrayList<>();
			for (var item : entry.getValue().getAsJsonObject().getAsJsonObject("items").entrySet()) {
				JsonObject col = item.getValue().getAsJsonObject();
				List<Tier> tiers = new ArrayList<>();
				for (JsonElement tier : col.getAsJsonArray("tiers")) {
					JsonObject t = tier.getAsJsonObject();
					tiers.add(new Tier(t.get("tier").getAsInt(), t.get("amountRequired").getAsLong(), strings(t.getAsJsonArray("unlocks"))));
				}
				list.add(new Collection(item.getKey(), col.get("name").getAsString(), col.get("maxTiers").getAsInt(), tiers));
			}
			cols.put(entry.getKey(), list);
		}
		for (var entry : file.getAsJsonObject("rift").entrySet()) {
			List<Task> tasks = new ArrayList<>();
			for (JsonElement task : entry.getValue().getAsJsonArray()) {
				JsonObject t = task.getAsJsonObject();
				// Groups like the Enigma Souls hold tasks of their own, each with its checkbox.
				if (t.has("tasks")) {
					for (JsonElement inner : t.getAsJsonArray("tasks")) tasks.add(task(inner.getAsJsonObject()));
				} else {
					tasks.add(task(t));
				}
			}
			rift.put(entry.getKey(), tasks);
		}
		JsonObject shardFile = file.getAsJsonObject("shards");
		for (var entry : shardFile.getAsJsonObject("attribute_levelling").entrySet()) {
			JsonArray costs = entry.getValue().getAsJsonArray();
			int[] list = new int[costs.size()];
			for (int i = 0; i < list.length; i++) list[i] = costs.get(i).getAsInt();
			shardLevels.put(entry.getKey(), list);
		}
		Gson gson = new Gson();
		for (JsonElement shard : shardFile.getAsJsonArray("attributes")) shards.add(gson.fromJson(shard, Shard.class));
		for (var entry : file.getAsJsonObject("recipes").entrySet()) recipes.put(entry.getKey(), strings(entry.getValue().getAsJsonArray()));
		for (JsonElement shortcut : file.getAsJsonArray("quick")) {
			JsonArray s = shortcut.getAsJsonArray();
			quick.add(new Shortcut(s.get(0).getAsString(), s.get(1).getAsString(), s.get(2).getAsString()));
		}
		apiCount = file.get("apiCount").getAsLong();
		date = file.get("date").getAsLong();
	}

	public static Guides load() {
		try (InputStream in = Guides.class.getResourceAsStream("/planner-data/guides.json")) {
			if (in == null) throw new IOException("planner-data/guides.json is missing");
			return new Guides(new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), JsonObject.class));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static Task task(JsonObject t) {
		return new Task(t.get("id").getAsString(), t.get("name").getAsString(), t.has("description") ? t.get("description").getAsString() : "");
	}

	private static List<String> strings(JsonArray array) {
		List<String> list = new ArrayList<>();
		for (JsonElement element : array) list.add(element.isJsonNull() ? "" : element.getAsString());
		return list;
	}

	private static long[] longs(JsonArray array) {
		long[] list = new long[array.size()];
		for (int i = 0; i < list.length; i++) list[i] = array.get(i).getAsLong();
		return list;
	}

	// ---- What the pages show ----

	/** The pages, in the order of the desktop's side menu: skills first, then bosses and areas. */
	public List<String> pages() {
		return List.copyOf(names.keySet());
	}

	public boolean isSkill(String key) {
		return skills.containsKey(key);
	}

	public Skill skill(String key) {
		return skills.get(key);
	}

	/** The name of a page or a table, like Farming, The Rift or Jacob's Farming Contest. */
	public String label(String key) {
		Skill skill = skills.get(key);
		if (skill != null) return skill.name;
		return switch (key) {
			case "CATACOMBS" -> "Catacombs";
			case "SLAYER" -> "Slayer";
			case "RIFT" -> "The Rift";
			case "index" -> "Item library";
			case "sources" -> "Data & credits";
			default -> key.replace("_", " ").replace("%27", "'");
		};
	}

	/** The Minecraft icon of a page, like wheat. */
	public String icon(String key) {
		return names.get(key).get(0);
	}

	public String intro(String key) {
		return names.get(key).get(1);
	}

	/** The items of a page's field guide. */
	public List<String> fieldGuide(String key) {
		return List.of(names.get(key).get(2).split(" "));
	}

	/** The tables of a page: its own and the related ones, by their key. */
	public List<String> tableKeys(String key) {
		List<String> keys = new ArrayList<>();
		keys.add(label(key));
		String related = names.get(key).get(3);
		if (!related.isBlank()) keys.addAll(List.of(related.split(" ")));
		return keys;
	}

	/** The tables of a key, by name. */
	public Map<String, List<List<String>>> tables(String key) {
		return tables.getOrDefault(key, Map.of());
	}

	/** Every key that has tables, for the data credits. */
	public List<String> allTables() {
		return List.copyOf(tables.keySet());
	}

	public List<String> bossIds() {
		return List.copyOf(bosses.keySet());
	}

	/** The XP from 0 of every level of a boss, and the XP of a boss of every tier. */
	public long[] bossTotals(String id) {
		return bosses.get(id)[0];
	}

	public long[] bossTiers(String id) {
		return bosses.get(id)[1];
	}

	/** The XP from 0 of every level of the Catacombs. */
	public long[] cataTotals() {
		long[] totals = new long[cata.length];
		long sum = 0;
		for (int i = 0; i < cata.length; i++) totals[i] = sum += cata[i];
		return totals;
	}

	public List<Collection> allCollections() {
		return cols.values().stream().flatMap(List::stream).toList();
	}

	public List<Collection> collections(String key) {
		return cols.getOrDefault(key, List.of());
	}

	public Map<String, List<Task>> rift() {
		return rift;
	}

	public List<Shard> shards() {
		return shards;
	}

	public int[] shardLevels(String rarity) {
		return shardLevels.get(rarity);
	}

	/** The mining planner's recipes by group, for the Mining page. */
	public Map<String, List<String>> recipes() {
		return recipes;
	}

	public List<Shortcut> quick() {
		return quick;
	}

	public long apiCount() {
		return apiCount;
	}

	public long date() {
		return date;
	}

	/**
	 * What a level planner shows, as the desktop's: xp holds the XP from 0 of every level, with 0 for level 0. The
	 * levels do not fit when the XP into the level is more than the level takes.
	 */
	public static Plan plan(long[] xp, int level, double partial, int goal, double per) {
		int max = xp.length - 1;
		level = Math.clamp(level, 0, max);
		goal = Math.clamp(goal, 0, max);
		if (level < max && partial >= xp[level + 1] - xp[level] || level == max && partial > 0) return new Plan(false, 0, xp[goal], 0);
		double need = Math.max(0, xp[goal] - xp[level] - partial);
		long count = per > 0 ? (long) Math.ceil(need / per) : 0;
		return new Plan(true, need, xp[goal], count);
	}

	/** The levels with 0 in front, as the planners count them. */
	public static long[] fromZero(long[] totals) {
		long[] xp = new long[totals.length + 1];
		System.arraycopy(totals, 0, xp, 1, totals.length);
		return xp;
	}
}
