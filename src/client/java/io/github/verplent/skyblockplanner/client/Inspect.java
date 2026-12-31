package io.github.verplent.skyblockplanner.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.verplent.skyblockplanner.Library;
import io.github.verplent.skyblockplanner.Nbt;
import io.github.verplent.skyblockplanner.Networth;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The networth, items and pets of a loaded player, as the desktop planner's player service reads them. The networth
 * uses SkyHelper's prices, like the desktop planner.
 */
final class Inspect {
	private static final String PRICES = "https://raw.githubusercontent.com/SkyHelperBot/Prices/main/pricesV2.json";
	private static final String ITEMS = "https://api.hypixel.net/v2/resources/skyblock/items";
	private static final long PRICES_FRESH = 5 * 60_000;
	static final List<String> TIERS = List.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC", "DIVINE", "SPECIAL", "VERY_SPECIAL", "ULTIMATE");

	/** An item in a slot. name and lore keep Minecraft's color codes. */
	/** donated: the item was in the museum and was taken out again. */
	record Slot(String id, String name, List<String> lore, int count, Double value, boolean donated) {
	}

	/** A container: its title, its slots (null for an empty one) and how many slots go in a row. */
	record Box(String title, List<Slot> slots, int columns) {
		double worth() {
			double sum = 0;
			for (Slot slot : slots) if (slot != null && slot.value() != null) sum += slot.value();
			return sum;
		}
	}

	record Pet(String type, String tier, Integer level, double xp, boolean active, String held, Double value) {
	}

	/** networth: null without prices. storage: by the desktop's names; a missing one is hidden or never used. */
	record Report(Networth.Profile networth, Map<String, List<Box>> storage, List<Box> worn, List<Pet> pets) {
		double petsWorth() {
			double sum = 0;
			for (Pet pet : pets) if (pet.value() != null) sum += pet.value();
			return sum;
		}
	}

	private static final ExecutorService WORK = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "SkyBlock Planner networth");
		thread.setDaemon(true);
		return thread;
	});

	private static volatile Map<String, JsonObject> items;
	private static volatile Map<String, Double> prices;
	private static volatile long pricesAt;

	private Inspect() {
	}

	/** The calculator with the current prices, or null when they can't be loaded. */
	private static CompletableFuture<Networth> networth() {
		CompletableFuture<Map<String, JsonObject>> itemList = items != null ? CompletableFuture.completedFuture(items)
				: Players.web.get(ITEMS).thenApply(answer -> {
					if (answer.status() != 200) throw new IllegalStateException("Hypixel's item list: " + answer.status());
					Map<String, JsonObject> byId = new HashMap<>();
					for (JsonElement item : JsonParser.parseString(answer.body()).getAsJsonObject().getAsJsonArray("items")) {
						JsonObject entry = item.getAsJsonObject();
						if (entry.has("id")) byId.put(entry.get("id").getAsString(), entry);
					}
					items = byId;
					return byId;
				});
		CompletableFuture<Map<String, Double>> priceList = prices != null && System.currentTimeMillis() - pricesAt < PRICES_FRESH
				? CompletableFuture.completedFuture(prices)
				: Players.web.get(PRICES).thenApply(answer -> {
					if (answer.status() != 200) throw new IllegalStateException("SkyHelper's prices: " + answer.status());
					Map<String, Double> list = new HashMap<>();
					for (var e : JsonParser.parseString(answer.body()).getAsJsonObject().entrySet()) {
						if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isNumber()) list.put(e.getKey(), e.getValue().getAsDouble());
					}
					prices = list;
					pricesAt = System.currentTimeMillis();
					return list;
				});
		return itemList.thenCombine(priceList, (i, p) -> new Networth(p, i)).exceptionally(error -> {
			PlannerApp.LOGGER.warn("No networth prices: {}", error.getMessage());
			// Old prices are better than none.
			return items != null && prices != null ? new Networth(prices, items) : null;
		});
	}

	/** Reads what the player has, away from the game's thread. */
	/** The same without prices and networth, for the sync of the player's own profile. */
	static CompletableFuture<Report> read(Players.Shown shown, Library library, boolean worth) {
		if (worth) return read(shown, library);
		return CompletableFuture.supplyAsync(() -> report(shown, null, library), WORK);
	}

	static CompletableFuture<Report> read(Players.Shown shown, Library library) {
		return networth().thenApplyAsync(networth -> report(shown, networth, library), WORK);
	}

	private static Report report(Players.Shown shown, Networth networth, Library library) {
		@SuppressWarnings("unchecked")
		Map<String, Object> member = (Map<String, Object>) Nbt.plain(shown.member());
		Networth.Profile profile = null;
		if (networth != null) {
			try {
				profile = networth.profile(member, shown.bank());
			} catch (RuntimeException e) {
				PlannerApp.LOGGER.error("Networth", e);
			}
		}
		Map<String, Object> inventory = Nbt.map(member.get("inventory"));
		Map<String, Object> bags = Nbt.map(inventory.get("bag_contents"));
		Map<String, List<Box>> storage = new LinkedHashMap<>();
		List<Slot> inv = container(inventory.get("inv_contents"), networth, library);
		if (inv != null) {
			// The hotbar comes first in Hypixel's list, but last in the game.
			List<Slot> ordered = new ArrayList<>(inv.subList(Math.min(9, inv.size()), inv.size()));
			ordered.addAll(inv.subList(0, Math.min(9, inv.size())));
			storage.put("inventory", List.of(new Box("Inventory", ordered, 9)));
		}
		List<Slot> ender = container(inventory.get("ender_chest_contents"), networth, library);
		if (ender != null) storage.put("enderChest", pages("Page", ender));
		Map<String, Object> packs = Nbt.map(inventory.get("backpack_contents"));
		if (!packs.isEmpty()) {
			List<Box> boxes = new ArrayList<>();
			packs.keySet().stream().sorted(Comparator.comparingDouble(Nbt::num)).forEach(slot -> {
				List<Slot> slots = container(packs.get(slot), networth, library);
				boxes.add(new Box("Backpack " + ((int) Nbt.num(slot) + 1), slots == null ? List.of() : slots, 9));
			});
			storage.put("backpacks", boxes);
		}
		single(storage, "vault", "Personal vault", inventory.get("personal_vault_contents"), networth, library);
		single(storage, "accessories", "Accessories", bags.get("talisman_bag"), networth, library);
		Map<String, Object> sets = Nbt.map(Nbt.at(member, "loadout", "armor"));
		if (!sets.isEmpty()) {
			List<Box> boxes = new ArrayList<>();
			sets.keySet().stream().sorted(Comparator.comparingDouble(Nbt::num)).forEach(slot -> {
				List<Slot> parts = new ArrayList<>();
				for (String part : List.of("HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS")) {
					List<Slot> read = container(Nbt.at(sets.get(slot), part), networth, library);
					parts.add(read == null || read.isEmpty() ? null : read.getFirst());
				}
				if (parts.stream().anyMatch(java.util.Objects::nonNull)) boxes.add(new Box("Set " + (int) Nbt.num(slot), parts, 4));
			});
			storage.put("wardrobe", boxes);
		}
		single(storage, "quiver", "Quiver", bags.get("quiver"), networth, library);
		single(storage, "fishing", "Fishing bag", bags.get("fishing_bag"), networth, library);
		single(storage, "potions", "Potion bag", bags.get("potion_bag"), networth, library);
		single(storage, "sacks", "Sack of sacks", bags.get("sacks_bag"), networth, library);

		List<Box> worn = new ArrayList<>();
		List<Slot> armor = container(inventory.get("inv_armor"), networth, library);
		if (armor != null) {
			armor = new ArrayList<>(armor);
			java.util.Collections.reverse(armor); // Hypixel starts with the boots.
			worn.add(new Box("Armor", armor, 4));
		}
		List<Slot> equipment = container(inventory.get("equipment_contents"), networth, library);
		if (equipment != null) worn.add(new Box("Equipment", equipment, 4));

		List<Pet> pets = new ArrayList<>();
		for (Object raw : Nbt.list(Nbt.at(member, "pets_data", "pets"))) {
			Map<String, Object> pet = Nbt.map(raw);
			if (pet.get("type") == null || pet.get("tier") == null) continue;
			Integer level = null;
			try {
				level = Networth.level(pet).level();
			} catch (RuntimeException ignored) {
				// Without a level.
			}
			Double value = null;
			if (networth != null) {
				Networth.Value worth = networth.pet(pet);
				if (worth != null && worth.price() > 0) value = worth.price();
			}
			pets.add(new Pet(Nbt.str(pet.get("type")), Nbt.str(pet.get("tier")), level, Nbt.num(pet.get("exp")), Nbt.truthy(pet.get("active")),
					pet.get("heldItem") == null ? null : Nbt.str(pet.get("heldItem")), value));
		}
		Comparator<Pet> order = Comparator.<Pet>comparingInt(pet -> pet.active() ? 1 : 0).thenComparingInt(pet -> TIERS.indexOf(pet.tier()))
				.thenComparingInt(pet -> pet.level() == null ? 0 : pet.level()).thenComparingDouble(Pet::xp);
		pets.sort(order.reversed());
		return new Report(profile, storage, worn, pets);
	}

	private static void single(Map<String, List<Box>> storage, String key, String title, Object data, Networth networth, Library library) {
		List<Slot> slots = container(data, networth, library);
		if (slots == null) return;
		storage.put(key, slots.size() > 45 ? pages("Page", slots) : List.of(new Box(title, slots, 9)));
	}

	private static List<Box> pages(String title, List<Slot> slots) {
		List<Box> boxes = new ArrayList<>();
		for (int from = 0; from < slots.size(); from += 45) boxes.add(new Box(title + " " + (from / 45 + 1), slots.subList(from, Math.min(slots.size(), from + 45)), 9));
		return boxes;
	}

	/** The slots of a container, or null if the player hides it. */
	private static List<Slot> container(Object container, Networth networth, Library library) {
		Object data = Nbt.at(container, "data");
		if (!(data instanceof String text) || text.isEmpty()) return null;
		List<Map<String, Object>> items;
		try {
			items = Nbt.items(text);
		} catch (IOException | RuntimeException e) {
			return null;
		}
		List<Slot> slots = new ArrayList<>();
		for (Map<String, Object> item : items) slots.add(item == null ? null : slot(item, networth, library));
		return slots;
	}

	private static Slot slot(Map<String, Object> item, Networth networth, Library library) {
		Map<String, Object> extra = Nbt.map(Nbt.at(item, "tag", "ExtraAttributes"));
		String id = Nbt.str(extra.get("id"));
		Object nameTag = Nbt.at(item, "tag", "display", "Name");
		String name = nameTag != null ? nameTag.toString() : id != null ? id : "Unknown item";
		List<String> lore = new ArrayList<>();
		for (Object line : Nbt.list(Nbt.at(item, "tag", "display", "Lore"))) lore.add(String.valueOf(line));
		Object count = item.get("Count");
		Double value = null;
		if (networth != null) {
			try {
				Networth.Value worth = networth.item(item);
				if (worth != null && worth.price() > 0) value = worth.price();
			} catch (RuntimeException ignored) {
				// Not a SkyBlock item, or a new kind.
			}
		}
		boolean donated = Nbt.num(extra.get("donated_museum")) > 0 || "true".equals(String.valueOf(extra.get("donated_museum")));
		return new Slot(libraryId(extra, library), name, lore, count == null ? 1 : Math.max(1, (int) Nbt.num(count)), value, donated);
	}

	/** The library id of an item. Pets, runes and books with one enchantment have their own ids there. */
	static String libraryId(Map<String, Object> extra, Library library) {
		String id = Nbt.str(extra.get("id"));
		if (id == null) return null;
		String original = id;
		if (extra.get("petInfo") != null) {
			try {
				Map<String, Object> pet = Nbt.map(Nbt.plain(JsonParser.parseString(extra.get("petInfo").toString())));
				id = petId(Nbt.str(pet.get("type")), Nbt.str(pet.get("tier")), library);
			} catch (RuntimeException ignored) {
				// As it is.
			}
		}
		Map<String, Object> runes = Nbt.map(extra.get("runes"));
		if (id.matches("(UNIQUE_)?RUNE") && runes.size() == 1) {
			var rune = runes.entrySet().iterator().next();
			id = rune.getKey() + "_RUNE;" + Nbt.str(rune.getValue());
		}
		Map<String, Object> books = Nbt.map(extra.get("enchantments"));
		if ("ENCHANTED_BOOK".equals(original) && books.size() == 1) {
			var book = books.entrySet().iterator().next();
			id = book.getKey().toUpperCase(java.util.Locale.ROOT) + ";" + Nbt.str(book.getValue());
		}
		for (String option : List.of(id, id.replace(':', '-'), original)) {
			Library.Entry found = library.get(option);
			if (found != null) return found.id();
		}
		return null;
	}

	/** The library's id of a pet: its own rarity, else the best one the library has. */
	static String petId(String type, String tier, Library library) {
		int best = TIERS.indexOf(tier);
		for (int rarity : new int[] {best, 5, 4, 3, 2, 1, 0}) {
			if (rarity < 0) continue;
			String id = type + ";" + rarity;
			if (library.get(id) != null) return id;
		}
		return type + ";" + Math.max(0, best);
	}
}
