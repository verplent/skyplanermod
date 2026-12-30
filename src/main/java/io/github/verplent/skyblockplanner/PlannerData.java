package io.github.verplent.skyblockplanner;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The planner's data. scripts/export-data.js writes the JSON from the desktop planner. */
public final class PlannerData {
	private static final int FORMAT = 3;

	/**
	 * @param slots what is in each slot, null for an empty one. Crafting has nine slots.
	 * @param seconds how long the Forge takes, 0 for crafting
	 */
	public record Recipe(String type, List<String> slots, List<Integer> counts, int count, int seconds, String requires) {
		public boolean forge() {
			return type.equals("forge");
		}

		/** The items of all slots together. */
		public Map<String, Integer> ingredients() {
			Map<String, Integer> sums = new LinkedHashMap<>();
			for (int i = 0; i < slots.size(); i++) {
				if (slots.get(i) != null) sums.merge(slots.get(i), counts.get(i), Integer::sum);
			}
			return sums;
		}
	}

	/**
	 * @param ids the SkyBlock ids of the item, empty for things that are not items
	 * @param icon its place in textures/icons.png, -1 for none
	 */
	public record Item(List<String> ids, String tier, List<Recipe> recipes, Integer icon) {
		public Item {
			ids = ids == null ? List.of() : ids;
			tier = tier == null ? "COMMON" : tier;
			recipes = recipes == null ? List.of() : recipes;
			icon = icon == null ? -1 : icon;
		}
	}

	private record ItemFile(int format, Map<String, Item> items) {
	}

	private final Map<String, Item> items;

	private PlannerData(ItemFile items) {
		if (items.format != FORMAT) {
			throw new JsonParseException("The planner data has another format than this version reads");
		}
		this.items = items.items;
	}

	public static PlannerData load() {
		return new PlannerData(read("items.json", ItemFile.class));
	}

	private static <T> T read(String file, Class<T> type) {
		try (InputStream in = PlannerData.class.getResourceAsStream("/planner-data/" + file)) {
			if (in == null) throw new IOException("Missing planner-data/" + file);
			return new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), type);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	public Map<String, Item> items() {
		return items;
	}

	/**
	 * The recipe that makes the item out of something else. Recipes that only unpack a block (Block of Iron to Iron
	 * Ingot) or change the item itself are left out, because they would count in circles.
	 */
	public Recipe recipe(String name) {
		Item item = items.get(name);
		// Every enchantment has this name, so there is no telling which recipe is meant.
		if (item == null || name.equals("Enchanted Book")) return null;
		for (Recipe recipe : item.recipes()) {
			if (!recipe.ingredients().containsKey(name) && !unpacks(name, recipe)) return recipe;
		}
		return null;
	}

	private boolean unpacks(String name, Recipe recipe) {
		if (recipe.ingredients().size() != 1) return false;
		var only = recipe.ingredients().entrySet().iterator().next();
		Item source = items.get(only.getKey());
		return only.getValue() < recipe.count() && source != null
				&& source.recipes().stream().anyMatch(back -> back.ingredients().containsKey(name));
	}

	/** Turns counts by SkyBlock id into counts by the names that the recipes use. */
	public Map<String, Long> byName(Map<String, Long> countsById) {
		Map<String, Long> result = new LinkedHashMap<>();
		if (countsById.isEmpty()) return result;
		items.forEach((name, item) -> {
			long sum = 0;
			for (String id : item.ids()) sum += countsById.getOrDefault(id, 0L);
			if (sum > 0) result.put(name, sum);
		});
		return result;
	}
}
