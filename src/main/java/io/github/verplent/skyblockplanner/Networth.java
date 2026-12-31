package io.github.verplent.skyblockplanner;

import static io.github.verplent.skyblockplanner.Nbt.at;
import static io.github.verplent.skyblockplanner.Nbt.list;
import static io.github.verplent.skyblockplanner.Nbt.map;
import static io.github.verplent.skyblockplanner.Nbt.num;
import static io.github.verplent.skyblockplanner.Nbt.str;
import static io.github.verplent.skyblockplanner.Nbt.truthy;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The networth of SkyBlock items, pets and profiles: a Java port of skyhelper-networth 2.13.0, which the desktop
 * planner uses. Prices come from SkyHelper's pricesV2.json, item details from Hypixel's item list.
 *
 * <p>skyhelper-networth is MIT licensed, Copyright (c) 2022 Altpapier. The permission notice is in
 * {@code planner-data/networth-license.txt}.
 */
public final class Networth {
	/** What a modifier added to an item. */
	public record Part(String id, String type, double price, double count, boolean soulbound) {
	}

	/** The value of an item or a pet. */
	public record Value(String name, String id, String customId, double price, double basePrice, double count, boolean soulbound, boolean pet,
			double soulboundPortion, List<Part> calculation) {
	}

	/** A category of a profile: its total, the part that is not soulbound, and its items, dearest first. */
	public record Group(String name, double total, double unsoulbound, List<Value> items) {
	}

	public record Profile(double total, double unsoulbound, boolean noInventory, double purse, double bank, double personalBank, List<Group> groups) {
	}

	// ---- The constants of skyhelper-networth ----

	private static final Constants C = Constants.load();

	private static final class Constants {
		Map<String, Double> APPLICATION_WORTH;
		Map<String, Double> ENCHANTMENTS_WORTH;
		Map<String, List<String>> BLOCKED_ENCHANTMENTS;
		Map<String, Double> IGNORED_ENCHANTMENTS;
		List<String> STACKING_ENCHANTMENTS;
		List<String> IGNORE_SILEX;
		List<String> MASTER_STARS;
		List<String> ALLOWED_RECOMBOBULATED_CATEGORIES;
		List<String> ALLOWED_RECOMBOBULATED_IDS;
		Map<String, String> SPECIAL_ENCHANTMENT_NAMES;
		List<String> GEMSTONE_SLOTS;
		List<String> NON_COSMETIC_ITEMS;
		List<String> ITEMS_WITH_UNIQUE_MODIFIERS;
		Map<String, Integer> SPECIAL_LEVELS;
		Map<String, Integer> RARITY_OFFSET;
		List<Double> LEVELS;
		Map<String, Double> XP_TO_LEVEL_100;
		List<String> BLOCKED_CANDY_REDUCE_PETS;
		List<String> SOULBOUND_PETS;
		List<String> TIERS;
		Map<String, String> CUSTOM_PET_NAMES;
		Map<String, List<String>> PRESTIGES;
		Map<String, String> REFORGES;

		static Constants load() {
			try (InputStream in = Networth.class.getResourceAsStream("/planner-data/networth.json")) {
				if (in == null) throw new IOException("Missing networth.json");
				return new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), Constants.class);
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}

		double worth(String key) {
			return APPLICATION_WORTH.getOrDefault(key, 1.0);
		}
	}

	private static final Map<String, List<Object[]>> ENCHANTMENT_UPGRADES = new HashMap<>();

	static {
		List<Object[]> turbo = List.of(new Object[] {"TURBO_GOURD", 6, true}, new Object[] {"ENCHANTED_TURBO_GOURD", 7, true});
		String[][] single = {{"SCAVENGER", "GOLDEN_BOUNTY", "6"}, {"PESTERMINATOR", "PESTHUNTING_GUIDE", "6"}, {"LUCK_OF_THE_SEA", "GOLD_BOTTLE_CAP", "7"},
				{"PISCARY", "TROUBLED_BUBBLE", "7"}, {"FRAIL", "SEVERED_PINCER", "7"}, {"SPIKED_HOOK", "OCTOPUS_TENDRIL", "7"}, {"CHARM", "CHAIN_END_TIMES", "6"},
				{"SMITE", "SEVERED_HAND", "7"}, {"ENDER_SLAYER", "ENDSTONE_IDOL", "7"}, {"BANE_OF_ARTHROPODS", "ENSNARED_SNAIL", "7"},
				{"VENOMOUS", "FATEFUL_STINGER", "7"}, {"THORNS", "PRICKLY_CREEPER", "4"}, {"SCUBA", "VIBRANT_CORAL", "6"}, {"FOREST_PLEDGE", "WATER_HYACINTH", "6"},
				{"KARMA", "FORESTS_FAVOR", "6"}, {"STEALTH", "DISTANT_ECHO", "6"}, {"BUTCHER", "NATURE_SPIRIT", "7"}, {"CRITICAL", "POINTY_EYE", "7"}};
		for (String[] s : single) ENCHANTMENT_UPGRADES.put(s[0], List.<Object[]>of(new Object[] {s[1], Integer.parseInt(s[2]), false}));
		for (String crop : List.of("WHEAT", "CARROT", "POTATO", "PUMPKIN", "MELON", "MUSHROOMS", "COCOA", "CACTI", "CANE", "WARTS", "SUNFLOWER", "MOONFLOWER", "ROSE")) {
			ENCHANTMENT_UPGRADES.put("TURBO_" + crop, turbo);
		}
	}

	private static final Map<String, Object[]> MIDAS = Map.of("MIDAS_SWORD", new Object[] {50_000_000.0, "MIDAS_SWORD_50M"}, "STARRED_MIDAS_SWORD",
			new Object[] {250_000_000.0, "STARRED_MIDAS_SWORD_250M"}, "MIDAS_STAFF", new Object[] {100_000_000.0, "MIDAS_STAFF_100M"}, "STARRED_MIDAS_STAFF",
			new Object[] {500_000_000.0, "STARRED_MIDAS_STAFF_500M"});
	private static final Pattern DIVANS = Pattern.compile("^DIVAN_(HELMET|CHESTPLATE|LEGGINGS|BOOTS|PENDANT)$");
	private static final Pattern KUUDRA = Pattern.compile("^((HOT|FIERY|BURNING|INFERNAL)_)?(AURORA|CRIMSON|TERROR|HOLLOW|FERVOR)_(HELMET|CHESTPLATE|LEGGINGS|BOOTS)$");

	// ---- Prices and items ----

	private final Map<String, Double> prices;
	private final Map<String, JsonObject> items;

	/** prices: SkyHelper's pricesV2.json. items: Hypixel's /v2/resources/skyblock/items, by id. */
	public Networth(Map<String, Double> prices, Map<String, JsonObject> items) {
		this.prices = prices;
		this.items = items;
	}

	private double price(String id) {
		Double p = id == null ? null : prices.get(id);
		return p == null || p.isNaN() ? 0 : p;
	}

	private boolean has(String id) {
		return price(id) != 0;
	}

	private final Map<String, Map<String, Object>> plainItems = new java.util.concurrent.ConcurrentHashMap<>();

	private Map<String, Object> skyblockItem(String id) {
		JsonObject item = id == null ? null : items.get(id);
		return item == null ? Map.of() : plainItems.computeIfAbsent(id, key -> map(Nbt.plain(item)));
	}

	/** skyhelper's titleCase. */
	static String titleCase(String s) {
		if (s == null || s.isEmpty()) return "";
		return String.join(" ", java.util.Arrays.stream(s.toLowerCase(Locale.ROOT).replace('_', ' ').split(" ", -1))
				.map(w -> w.isEmpty() ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1)).toList());
	}

	// ---- Items ----

	private final class ItemCalc {
		final Map<String, Object> itemData;
		final Map<String, Object> extra;
		final Map<String, Object> skyblockItem;
		final List<Object> lore;
		final String baseItemId;
		String itemName;
		String itemId;
		double basePrice;
		double price;
		double soulboundPortion;
		boolean nonCosmetic;
		final List<Part> calculation = new ArrayList<>();

		ItemCalc(Map<String, Object> itemData) {
			this.itemData = itemData;
			Object name = at(itemData, "tag", "display", "Name");
			if (name == null) throw new IllegalArgumentException("Invalid item provided");
			this.itemName = name.toString().replaceAll("(?i)§[0-9a-fk-or]", "").replaceAll("%%[^%]+%%", "");
			this.extra = map(at(itemData, "tag", "ExtraAttributes"));
			this.itemId = str(extra.get("id"));
			this.skyblockItem = skyblockItem(itemId);
			this.lore = list(at(itemData, "tag", "display", "Lore"));
			this.baseItemId = itemId;
		}

		double count() {
			Object c = itemData.get("Count");
			return c == null ? 1 : num(c);
		}

		String getItemId() {
			if (truthy(extra.get("skin")) && !nonCosmetic) {
				String id = itemId + "_SKINNED_" + str(extra.get("skin"));
				if (has(id) && price(id) > price(itemId)) return id;
			}
			if ("PARTY_HAT_SLOTH".equals(itemId) && truthy(extra.get("party_hat_emoji"))) {
				String id = itemId + "_" + str(extra.get("party_hat_emoji")).toUpperCase(Locale.ROOT);
				if (has(id)) return id;
			}
			if ((isUniqueRune() || isRune()) && !nonCosmetic) {
				var rune = map(extra.get("runes")).entrySet().iterator().next();
				return ("RUNE_" + rune.getKey() + "_" + str(rune.getValue())).toUpperCase(Locale.ROOT);
			}
			if ("NEW_YEAR_CAKE".equals(itemId)) return "NEW_YEAR_CAKE_" + str(extra.get("new_years_cake"));
			if (List.of("PARTY_HAT_CRAB", "PARTY_HAT_CRAB_ANIMATED", "BALLOON_HAT_2024", "BALLOON_HAT_2025").contains(itemId) && truthy(extra.get("party_hat_color"))) {
				return itemId + "_" + str(extra.get("party_hat_color")).toUpperCase(Locale.ROOT);
			}
			if ("DCTR_SPACE_HELM".equals(itemId) && extra.containsKey("edition")) return "DCTR_SPACE_HELM_EDITIONED";
			if ("CREATIVE_MIND".equals(itemId) && !truthy(extra.get("edition"))) return "CREATIVE_MIND_UNEDITIONED";
			if ("ANCIENT_ELEVATOR".equals(itemId) && extra.containsKey("edition")) return "ANCIENT_ELEVATOR_EDITIONED";
			if (truthy(extra.get("is_shiny")) && has(itemId + "_SHINY")) return itemId + "_SHINY";
			if (itemId != null && itemId.startsWith("STARRED_") && !has(itemId) && has(itemId.substring(8))) return itemId.substring(8);
			return itemId;
		}

		String getItemName() {
			if (List.of("Beastmaster Crest", "Griffin Upgrade Stone", "Wisp Upgrade Stone").contains(itemName)) {
				Object tier = skyblockItem.get("tier");
				return itemName + " (" + (tier != null ? titleCase(tier.toString().replace('_', ' ')) : "Unknown") + ")";
			}
			if (itemName.endsWith(" Exp Boost")) {
				Object id = skyblockItem.get("id");
				String[] parts = id == null ? null : id.toString().split("_");
				return itemName + " (" + (parts != null ? titleCase(parts[parts.length - 1]) : "Unknown") + ")";
			}
			return itemName;
		}

		boolean isRune() {
			return "RUNE".equals(itemId) && !map(extra.get("runes")).isEmpty();
		}

		boolean isUniqueRune() {
			return "UNIQUE_RUNE".equals(itemId) && !map(extra.get("runes")).isEmpty();
		}

		boolean isCosmetic() {
			String test = (itemId + itemName).toUpperCase(Locale.ROOT);
			boolean skinOrDye = test.contains("DYE") || test.contains("SKIN");
			Object last = lore.isEmpty() ? null : lore.getLast();
			boolean cosmetic = "COSMETIC".equals(skyblockItem.get("category")) || last != null && last.toString().contains("COSMETIC");
			boolean memento = "MEMENTO".equals(skyblockItem.get("category"));
			return cosmetic || skinOrDye || memento || C.NON_COSMETIC_ITEMS.contains(baseItemId) || isRune() || isUniqueRune();
		}

		boolean isRecombobulated() {
			return num(extra.get("rarity_upgrades")) > 0 && !truthy(extra.get("item_tier"));
		}

		boolean isSoulbound() {
			return truthy(extra.get("donated_museum")) || lore.contains("§8§l* §8Co-op Soulbound §8§l*") || lore.contains("§8§l* §8Soulbound §8§l*");
		}

		void getBasePrice() {
			itemName = getItemName();
			itemId = getItemId();
			basePrice = price(itemId) * count();
		}

		void add(String id, String type, double value, double count) {
			price += value;
			calculation.add(new Part(id, type, value, count, false));
		}
	}

	/** One handler of skyhelper: whether it applies, and what it adds. */
	private interface Handler {
		boolean applies(ItemCalc item);

		void calculate(ItemCalc item);

		default boolean cosmetic() {
			return false;
		}
	}

	private static int upgradeLevel(ItemCalc item) {
		int a = parseDigits(item.extra.get("dungeon_item_level"));
		int b = parseDigits(item.extra.get("upgrade_level"));
		return Math.max(a, b);
	}

	private static int parseDigits(Object value) {
		String digits = (value == null ? "0" : str(value)).replaceAll("\\D", "");
		if (digits.isEmpty()) return Integer.MIN_VALUE; // parseInt('') is NaN, and Math.max with NaN is NaN.
		try {
			return Integer.parseInt(digits);
		} catch (NumberFormatException e) {
			return Integer.MAX_VALUE;
		}
	}

	/** skyhelper's simple handlers: an attribute, the item it stands for, and how much of its price counts. */
	private Handler counted(String attribute, String item, String worth, boolean once) {
		return new Handler() {
			public boolean applies(ItemCalc i) {
				return num(i.extra.get(attribute)) > 0;
			}

			public void calculate(ItemCalc i) {
				double count = num(i.extra.get(attribute));
				i.add(item, item, price(item) * (once ? 1 : count) * C.worth(worth), count);
			}
		};
	}

	private Handler flag(String attribute, String item, String worth) {
		return new Handler() {
			public boolean applies(ItemCalc i) {
				return truthy(i.extra.get(attribute));
			}

			public void calculate(ItemCalc i) {
				i.add(item, item, price(item) * C.worth(worth), 1);
			}
		};
	}

	private double starCosts(List<Part> calculation, List<Object> upgrades, String prestigeItem) {
		double total = 0;
		int star = 0;
		List<Part> datas = new ArrayList<>();
		for (Object upgrade : upgrades) {
			star++;
			if (upgrade instanceof List<?> costs) {
				for (Object cost : costs) {
					Part data = starCost(map(cost), star);
					datas.add(data);
					if (prestigeItem == null && data != null) {
						total += data.price();
						calculation.add(data);
					}
				}
			} else {
				Part data = starCost(map(upgrade), 0);
				datas.add(data);
				if (prestigeItem == null && data != null) {
					total += data.price();
					calculation.add(data);
				}
			}
		}
		if (prestigeItem != null && !datas.isEmpty() && datas.getFirst() != null) {
			boolean prestige = datas.getFirst().type().equals("PRESTIGE");
			double sum = 0;
			for (Part d : datas) sum += d == null ? 0 : d.price();
			total += sum;
			calculation.add(new Part(prestigeItem, prestige ? "PRESTIGE" : "STARS", sum, prestige ? 1 : star, false));
		}
		return total;
	}

	private Part starCost(Map<String, Object> upgrade, int star) {
		Object essence = upgrade.get("essence_type");
		double upgradePrice = essence != null ? price("ESSENCE_" + str(essence)) : price(str(upgrade.get("item_id")));
		if (upgradePrice == 0) return null;
		double amount = num(upgrade.get("amount"));
		String id = essence != null ? str(essence) + "_ESSENCE" : str(upgrade.get("item_id"));
		return new Part(id, star > 0 ? "STAR" : "PRESTIGE", amount * upgradePrice * (essence != null ? C.worth("essence") : 1), amount, false);
	}

	private final List<Handler> handlers = List.of(
			// Pickonimbus
			new Handler() {
				public boolean applies(ItemCalc i) {
					return "PICKONIMBUS".equals(i.itemId) && i.extra.containsKey("pickonimbus_durability") && num(i.extra.get("pickonimbus_durability")) < 2000;
				}

				public void calculate(ItemCalc i) {
					double durability = num(i.extra.get("pickonimbus_durability"));
					i.add("PICKONIMBUS_DURABLITY", "PICKONIMBUS", i.basePrice * (durability / 2000 - 1), 2000 - durability);
				}
			},
			// Prestige
			new Handler() {
				public boolean applies(ItemCalc i) {
					return C.PRESTIGES.containsKey(i.itemId);
				}

				public void calculate(ItemCalc i) {
					if (has(i.itemId)) return;
					for (String prestigeItem : C.PRESTIGES.get(i.itemId)) {
						Map<String, Object> found = skyblockItem(prestigeItem);
						if (found.get("upgrade_costs") != null) i.price += starCosts(i.calculation, list(found.get("upgrade_costs")), prestigeItem);
						if (at(found, "prestige", "costs") != null) i.price += starCosts(i.calculation, list(at(found, "prestige", "costs")), prestigeItem);
						if (has(prestigeItem)) {
							i.calculation.add(new Part(prestigeItem, "BASE_PRESTIGE_ITEM", price(prestigeItem), 1, false));
							i.price += price(prestigeItem);
							break;
						}
					}
				}
			},
			// Midas weapons
			new Handler() {
				public boolean applies(ItemCalc i) {
					return MIDAS.containsKey(i.itemId);
				}

				public void calculate(ItemCalc i) {
					Object[] midas = MIDAS.get(i.itemId);
					double bid = num(i.extra.get("winning_bid")) + num(i.extra.get("additional_coins"));
					String type = (String) midas[1];
					if (bid >= (double) midas[0] && has(type)) {
						i.basePrice = price(type);
						i.calculation.add(new Part(i.itemId, type, price(type), 1, false));
					}
				}
			},
			// Crown of Avarice
			new Handler() {
				public boolean applies(ItemCalc i) {
					return num(i.extra.get("collected_coins")) > 0;
				}

				public void calculate(ItemCalc i) {
					double zero = price("CROWN_OF_AVARICE");
					double billion = price("CROWN_OF_AVARICE_1B");
					double coins = Math.min(num(i.extra.get("collected_coins")), 1_000_000_000);
					double value = zero + (billion - zero) * (coins / 1_000_000_000);
					i.basePrice = value;
					i.calculation.add(new Part("CROWN_OF_AVARICE", "CROWN_OF_AVARICE", value, coins, false));
				}
			},
			// Enchanted books
			new Handler() {
				public boolean applies(ItemCalc i) {
					return "ENCHANTED_BOOK".equals(i.itemId) && !map(i.extra.get("enchantments")).isEmpty();
				}

				public void calculate(ItemCalc i) {
					Map<String, Object> enchantments = map(i.extra.get("enchantments"));
					boolean single = enchantments.size() == 1;
					double sum = 0;
					for (var e : enchantments.entrySet()) {
						String name = e.getKey();
						String value = str(e.getValue());
						double p = price("ENCHANTMENT_" + name.toUpperCase(Locale.ROOT) + "_" + value);
						if (p == 0) continue;
						Part part = new Part((name + "_" + value).toUpperCase(Locale.ROOT), "ENCHANT", p * (single ? 1 : C.worth("enchantments")), 1, false);
						sum += part.price();
						i.calculation.add(part);
						if (single) i.itemName = C.SPECIAL_ENCHANTMENT_NAMES.getOrDefault(name, titleCase(name.replace('_', ' ')));
					}
					if (sum != 0) i.basePrice = sum;
				}
			},
			// Item enchantments
			new Handler() {
				public boolean applies(ItemCalc i) {
					return !"ENCHANTED_BOOK".equals(i.itemId) && !map(i.extra.get("enchantments")).isEmpty();
				}

				public void calculate(ItemCalc i) {
					Set<String> once = new HashSet<>();
					for (var e : map(i.extra.get("enchantments")).entrySet()) {
						String name = e.getKey().toUpperCase(Locale.ROOT);
						double value = num(e.getValue());
						if (C.BLOCKED_ENCHANTMENTS.getOrDefault(i.itemId, List.of()).contains(name)) continue;
						Double ignored = C.IGNORED_ENCHANTMENTS.get(name);
						if (ignored != null && ignored == value) continue;
						if (C.STACKING_ENCHANTMENTS.contains(name)) value = 1;
						if (name.equals("EFFICIENCY") && value >= 6 && !C.IGNORE_SILEX.contains(i.itemId)) {
							double level = value - ("STONK_PICKAXE".equals(i.itemId) ? 6 : 5);
							if (level > 0) i.add("SIL_EX", "SILEX", price("SIL_EX") * level * C.worth("silex"), level);
						}
						for (Object[] upgrade : ENCHANTMENT_UPGRADES.getOrDefault(name, List.of())) {
							String item = (String) upgrade[0];
							boolean onlyOnce = (boolean) upgrade[2];
							if (value >= (int) upgrade[1] && (!onlyOnce || !once.contains(item))) {
								i.add(item, "ENCHANTMENT_UPGRADE", price(item) * C.worth("enchantmentUpgrades"), 1);
								if (onlyOnce) once.add(item);
							}
						}
						String level = str(value == Math.rint(value) ? (Object) (long) value : (Object) value);
						Double special = C.ENCHANTMENTS_WORTH.get(name);
						double p = price("ENCHANTMENT_" + name + "_" + level) * (special != null && special != 0 ? special : C.worth("enchantments"));
						if (p != 0) i.add(name + "_" + level, "ENCHANTMENT", p, 1);
					}
				}
			},
			counted("sack_pss", "POCKET_SACK_IN_A_SACK", "pocketSackInASack", false),
			counted("wood_singularity_count", "WOOD_SINGULARITY", "woodSingularity", false),
			counted("jalapeno_count", "JALAPENO_BOOK", "jalapenoBook", false),
			counted("tuned_transmission", "TRANSMISSION_TUNER", "tunedTransmission", false),
			counted("mana_disintegrator_count", "MANA_DISINTEGRATOR", "manaDisintegrator", false),
			// Pulse Ring thunder
			new Handler() {
				public boolean applies(ItemCalc i) {
					return "PULSE_RING".equals(i.itemId) && num(i.extra.get("thunder_charge")) > 0;
				}

				public void calculate(ItemCalc i) {
					double upgrades = Math.floor(Math.min(num(i.extra.get("thunder_charge")), 5_000_000) / 50_000);
					i.add("THUNDER_IN_A_BOTTLE", "THUNDER_CHARGE", price("THUNDER_IN_A_BOTTLE") * upgrades * C.worth("thunderInABottle"), upgrades);
				}
			},
			// Runes
			new Handler() {
				public boolean cosmetic() {
					return true;
				}

				public boolean applies(ItemCalc i) {
					return !map(i.extra.get("runes")).isEmpty() && !i.itemId.startsWith("RUNE");
				}

				public void calculate(ItemCalc i) {
					var rune = map(i.extra.get("runes")).entrySet().iterator().next();
					String id = "RUNE_" + rune.getKey() + "_" + str(rune.getValue());
					if (has(id)) i.add(id, "RUNE", price(id) * C.worth("runes"), 1);
				}
			},
			// Potato books
			new Handler() {
				public boolean applies(ItemCalc i) {
					return num(i.extra.get("hot_potato_count")) > 0;
				}

				public void calculate(ItemCalc i) {
					double count = num(i.extra.get("hot_potato_count"));
					double hot = Math.min(count, 10);
					if (count > 10) i.add("FUMING_POTATO_BOOK", "FUMING_POTATO_BOOK", price("FUMING_POTATO_BOOK") * (count - 10) * C.worth("fumingPotatoBook"), count - 10);
					i.add("HOT_POTATO_BOOK", "HOT_POTATO_BOOK", price("HOT_POTATO_BOOK") * hot * C.worth("hotPotatoBook"), hot);
				}
			},
			// Dyes
			new Handler() {
				public boolean cosmetic() {
					return true;
				}

				public boolean applies(ItemCalc i) {
					return truthy(i.extra.get("dye_item"));
				}

				public void calculate(ItemCalc i) {
					String dye = str(i.extra.get("dye_item"));
					i.add(dye, "DYE", price(dye.toUpperCase(Locale.ROOT)) * C.worth("dye"), 1);
				}
			},
			counted("art_of_war_count", "THE_ART_OF_WAR", "artOfWar", false),
			counted("artOfPeaceApplied", "THE_ART_OF_PEACE", "artOfPeace", false),
			counted("farming_for_dummies_count", "FARMING_FOR_DUMMIES", "farmingForDummies", false),
			counted("polarvoid", "POLARVOID_BOOK", "polarvoidBook", false),
			counted("divan_powder_coating", "DIVAN_POWDER_COATING", "divanPowderCoating", true),
			// Enrichment
			new Handler() {
				public boolean applies(ItemCalc i) {
					return truthy(i.extra.get("talisman_enrichment"));
				}

				public void calculate(ItemCalc i) {
					double p = price("ACCESSORY_ENRICHMENT");
					if (p != 0) i.add("ACCESSORY_ENRICHMENT", "ACCESSORY_ENRICHMENT", p * C.worth("enrichment"), 1);
				}
			},
			// Recombobulator
			new Handler() {
				public boolean applies(ItemCalc i) {
					boolean enchanted = !map(i.extra.get("enchantments")).isEmpty();
					boolean allowed = C.ALLOWED_RECOMBOBULATED_CATEGORIES.contains(str(i.skyblockItem.get("category"))) || C.ALLOWED_RECOMBOBULATED_IDS.contains(i.itemId);
					String last = i.lore.isEmpty() ? "" : String.valueOf(i.lore.getLast());
					boolean accessory = last.contains("ACCESSORY") || last.contains("HATCESSORY");
					return i.isRecombobulated() && (enchanted || allowed || accessory);
				}

				public void calculate(ItemCalc i) {
					double worth = "BONE_BOOMERANG".equals(i.itemId) ? C.worth("recombobulator") * 0.5 : C.worth("recombobulator");
					i.add("RECOMBOBULATOR_3000", "RECOMBOBULATOR_3000", price("RECOMBOBULATOR_3000") * worth, 1);
				}
			},
			// Gemstones
			new Handler() {
				public boolean applies(ItemCalc i) {
					return !map(i.extra.get("gems")).isEmpty() && !list(i.skyblockItem.get("gemstone_slots")).isEmpty();
				}

				public void calculate(ItemCalc i) {
					gemstones(i);
				}
			},
			// Gemstone power scrolls
			new Handler() {
				public boolean applies(ItemCalc i) {
					return truthy(i.extra.get("power_ability_scroll"));
				}

				public void calculate(ItemCalc i) {
					String id = str(i.extra.get("power_ability_scroll"));
					i.add(id, "GEMSTONE_POWER_SCROLL", price(id) * C.worth("gemstonePowerScroll"), 1);
				}
			},
			// Reforges
			new Handler() {
				public boolean applies(ItemCalc i) {
					return truthy(i.extra.get("modifier")) && !"ACCESSORY".equals(i.skyblockItem.get("category"));
				}

				public void calculate(ItemCalc i) {
					String stone = C.REFORGES.get(str(i.extra.get("modifier")));
					if (stone != null) i.add(stone, "REFORGE", price(stone) * C.worth("reforge"), 1);
				}
			},
			// Master stars
			new Handler() {
				public boolean applies(ItemCalc i) {
					return i.skyblockItem.get("upgrade_costs") != null && upgradeLevel(i) > 5;
				}

				public void calculate(ItemCalc i) {
					int used = Math.min(upgradeLevel(i) - 5, 5);
					if (list(i.skyblockItem.get("upgrade_costs")).size() <= 5) {
						for (int star = 0; star < used; star++) {
							String id = C.MASTER_STARS.get(star);
							i.add(id, "MASTER_STAR", price(id) * C.worth("masterStar"), 1);
						}
					}
				}
			},
			// Essence stars
			new Handler() {
				public boolean applies(ItemCalc i) {
					return !list(i.skyblockItem.get("upgrade_costs")).isEmpty() && upgradeLevel(i) > 0;
				}

				public void calculate(ItemCalc i) {
					List<Object> costs = list(i.skyblockItem.get("upgrade_costs"));
					i.price += starCosts(i.calculation, costs.subList(0, Math.min(upgradeLevel(i), costs.size())), null);
				}
			},
			// Ability scrolls
			new Handler() {
				public boolean applies(ItemCalc i) {
					return !list(i.extra.get("ability_scroll")).isEmpty();
				}

				public void calculate(ItemCalc i) {
					for (Object id : list(i.extra.get("ability_scroll"))) {
						String scroll = str(id);
						i.add(scroll, "ABILITY_SCROLL", price(scroll.toUpperCase(Locale.ROOT)) * C.worth("abilityScroll"), 1);
					}
				}
			},
			// Drill parts
			new Handler() {
				final List<String> types = List.of("drill_part_upgrade_module", "drill_part_fuel_tank", "drill_part_engine");

				public boolean applies(ItemCalc i) {
					return types.stream().anyMatch(i.extra::containsKey);
				}

				public void calculate(ItemCalc i) {
					for (String type : types) {
						if (!truthy(i.extra.get(type))) continue;
						String id = str(i.extra.get(type)).toUpperCase(Locale.ROOT);
						i.add(id, "DRILL_PART", price(id) * C.worth("drillPart"), 1);
					}
				}
			},
			flag("ethermerge", "ETHERWARP_CONDUIT", "etherwarp"),
			// New Year Cake Bag
			new Handler() {
				public boolean applies(ItemCalc i) {
					return !list(i.extra.get("new_year_cake_bag_years")).isEmpty();
				}

				public void calculate(ItemCalc i) {
					double sum = 0;
					for (Object year : list(i.extra.get("new_year_cake_bag_years"))) sum += price("NEW_YEAR_CAKE_" + str(year));
					i.add("NEW_YEAR_CAKES", "NEW_YEAR_CAKES", sum, 1);
				}
			},
			// Soulbound skins
			new Handler() {
				public boolean cosmetic() {
					return true;
				}

				public boolean applies(ItemCalc i) {
					return truthy(i.extra.get("skin")) && !i.itemId.contains(str(i.extra.get("skin"))) && i.isSoulbound() && !i.nonCosmetic;
				}

				public void calculate(ItemCalc i) {
					String skin = str(i.extra.get("skin"));
					if (!has(skin)) return;
					i.add(skin, "SOULBOUND_SKIN", price(skin) * C.worth("soulboundSkins"), 1);
				}
			},
			// Rod parts
			new Handler() {
				final List<String> types = List.of("line", "hook", "sinker");

				public boolean applies(ItemCalc i) {
					return types.stream().anyMatch(i.extra::containsKey);
				}

				public void calculate(ItemCalc i) {
					for (String type : types) {
						Map<String, Object> part = map(i.extra.get(type));
						if (!truthy(part.get("part"))) continue;
						boolean soulbound = truthy(part.get("donated_museum"));
						String id = str(part.get("part")).toUpperCase(Locale.ROOT);
						double p = price(id) * C.worth("rodPart");
						i.price += p;
						if (soulbound) i.soulboundPortion += p;
						i.calculation.add(new Part(id, "ROD_PART", p, 1, soulbound));
					}
				}
			},
			// Boosters
			new Handler() {
				public boolean applies(ItemCalc i) {
					return !list(i.extra.get("boosters")).isEmpty() || !map(i.extra.get("booster_tiers")).isEmpty();
				}

				public void calculate(ItemCalc i) {
					Map<String, Object> tiers = map(i.extra.get("booster_tiers"));
					if (!tiers.isEmpty()) {
						for (var e : tiers.entrySet()) {
							String booster = e.getKey().toUpperCase(Locale.ROOT);
							List<String> ids = new ArrayList<>();
							ids.add(booster + "_BOOSTER");
							for (int t = 0; t < (int) num(e.getValue()) - 1; t++) {
								String tier = t + 1 < C.TIERS.size() ? C.TIERS.get(t + 1) : "undefined";
								ids.add(booster + "_BOOSTER_" + tier);
							}
							for (String id : ids) {
								double p = price(id);
								if (p == 0 && id.endsWith("_BOOSTER")) {
									id = id + "_COMMON";
									p = price(id);
								}
								if (p != 0) i.add(id, "BOOSTER", p * C.worth("booster"), 1);
							}
						}
						return;
					}
					for (Object b : list(i.extra.get("boosters"))) {
						String id = str(b).toUpperCase(Locale.ROOT) + "_BOOSTER";
						double p = price(id);
						if (p != 0) i.add(id, "BOOSTER", p * C.worth("booster"), 1);
					}
				}
			},
			counted("levelable_overclocks", "OVERCLOCKER_3000", "overclocker3000", false));

	@SuppressWarnings("unchecked")
	private void gemstones(ItemCalc i) {
		List<String> unlocked = new ArrayList<>();
		List<String[]> gems = new ArrayList<>();
		Map<String, Object> source = map(i.extra.get("gems"));
		List<Object> slots = list(i.skyblockItem.get("gemstone_slots"));
		if (truthy(source.get("formatted"))) {
			for (Object s : list(source.get("unlockedSlots"))) unlocked.add(str(s));
			for (Object g : list(source.get("gems"))) {
				Map<String, Object> gem = map(g);
				gems.add(new String[] {str(gem.get("type")), str(gem.get("tier")), str(gem.get("slotType"))});
			}
		} else {
			Map<String, Object> left = new LinkedHashMap<>(source);
			List<Object> unlockedSlots = left.get("unlocked_slots") instanceof List<?> l ? new ArrayList<>((List<Object>) l) : null;
			if (unlockedSlots != null) left.put("unlocked_slots", unlockedSlots);
			for (Object s : slots) {
				Map<String, Object> slot = map(s);
				String slotType = str(slot.get("slot_type"));
				boolean costs = slot.get("costs") != null;
				if (costs && unlockedSlots != null) {
					for (int index = 0; index < unlockedSlots.size(); index++) {
						if (str(unlockedSlots.get(index)).startsWith(slotType)) {
							unlocked.add(slotType);
							unlockedSlots.remove(index);
							break;
						}
					}
				}
				if (!costs) unlocked.add(slotType);
				String key = null;
				for (String k : left.keySet()) {
					if (k.startsWith(slotType) && !k.endsWith("_gem")) {
						key = k;
						break;
					}
				}
				if (key != null) {
					String type = C.GEMSTONE_SLOTS.contains(slotType) ? str(left.get(key + "_gem")) : slotType;
					Object value = left.get(key);
					String tier = value instanceof Map<?, ?> m ? str(m.get("quality")) : str(value);
					gems.add(new String[] {type, tier, slotType});
					left.remove(key);
					if (costs && unlockedSlots == null) unlocked.add(slotType);
				}
			}
		}
		boolean divans = i.baseItemId != null && DIVANS.matcher(i.baseItemId).matches();
		boolean kuudra = i.baseItemId != null && KUUDRA.matcher(i.baseItemId).matches();
		if (divans || kuudra) {
			double application = divans ? C.worth("gemstoneChambers") : C.worth("gemstoneSlots");
			List<Object> remaining = new ArrayList<>(slots);
			for (String slotType : unlocked) {
				int index = -1;
				for (int k = 0; k < remaining.size(); k++) {
					if (slotType.equals(str(map(remaining.get(k)).get("slot_type")))) {
						index = k;
						break;
					}
				}
				if (index < 0) continue;
				double total = 0;
				for (Object c : list(map(remaining.get(index)).get("costs"))) {
					Map<String, Object> cost = map(c);
					if ("COINS".equals(cost.get("type"))) total += num(cost.get("coins"));
					else if ("ITEM".equals(cost.get("type"))) total += price(str(cost.get("item_id")).toUpperCase(Locale.ROOT)) * num(cost.get("amount"));
				}
				i.add(slotType, "GEMSTONE_SLOT", total * application, 1);
				remaining.remove(index);
			}
		}
		for (String[] gem : gems) {
			String id = gem[1] + "_" + gem[0] + "_GEM";
			i.add(id, "GEMSTONE", price(id.toUpperCase(Locale.ROOT)) * C.worth("gemstone"), 1);
		}
	}

	/** The value of an item with its upgrades, or null if it is no SkyBlock item. Pets in items are valued as pets. */
	public Value item(Map<String, Object> item) {
		if (item == null) return null;
		Object petInfo = at(item, "tag", "ExtraAttributes", "petInfo");
		if (petInfo != null) {
			try {
				return pet(map(Nbt.plain(JsonParser.parseString(petInfo.toString()))));
			} catch (RuntimeException e) {
				return null;
			}
		}
		if (at(item, "tag", "ExtraAttributes") == null) return null;
		ItemCalc i;
		try {
			i = new ItemCalc(item);
		} catch (RuntimeException e) {
			return null;
		}
		i.getBasePrice();
		for (Handler handler : handlers) {
			try {
				if (handler.applies(i)) handler.calculate(i);
			} catch (RuntimeException e) {
				// One unusual attribute must not lose the whole item.
			}
		}
		return new Value(i.itemName, str(i.extra.get("id")), i.itemId, i.price + i.basePrice, i.basePrice, i.count(), i.isSoulbound(), false, i.soulboundPortion,
				i.calculation);
	}

	// ---- Pets ----

	/** The level of a pet, and what the networth needs from it. */
	public record Level(int level, double xpMax, double xpMaxTo100, double xp) {
	}

	private static String tierBoosted(Map<String, Object> pet) {
		int tier = C.TIERS.indexOf(str(pet.get("tier")));
		if ("PET_ITEM_TIER_BOOST".equals(pet.get("heldItem")) && !"PHOENIX".equals(pet.get("type"))) tier++;
		return tier >= 0 && tier < C.TIERS.size() ? C.TIERS.get(tier) : null;
	}

	/** A pet's level, from its XP and rarity. */
	public static Level level(Map<String, Object> pet) {
		String type = str(pet.get("type"));
		int max = C.SPECIAL_LEVELS.getOrDefault(type, 100);
		String boosted = tierBoosted(pet);
		Integer offset = C.RARITY_OFFSET.get("BINGO".equals(type) ? "COMMON" : boosted);
		int from = offset == null ? 0 : offset;
		List<Double> levels = C.LEVELS.subList(Math.min(from, C.LEVELS.size()), Math.min(from + max - 1, C.LEVELS.size()));
		double exp = num(pet.get("exp"));
		int level = 1;
		double total = 0;
		for (int i = 0; i < max; i++) {
			total += i < levels.size() ? levels.get(i) : Double.NaN;
			if (total > exp) break;
			level++;
		}
		double xpMax = 0;
		for (double l : levels) xpMax += l;
		Double to100 = boosted == null ? null : C.XP_TO_LEVEL_100.get(boosted);
		return new Level(Math.min(level, max), xpMax, to100 == null ? Double.NaN : to100, exp);
	}

	/** The value of a pet, as Hypixel's pets_data or an item's petInfo has it, or null without prices for it. */
	public Value pet(Map<String, Object> pet) {
		if (pet.get("type") == null || pet.get("tier") == null || pet.get("exp") == null) return null;
		String type = str(pet.get("type"));
		String skin = pet.get("skin") == null ? null : str(pet.get("skin"));
		String basePetId = str(pet.get("tier")) + "_" + type;
		String petId = basePetId + (skin != null && !skin.isEmpty() ? "_SKINNED_" + skin : "");
		Level level = level(pet);
		String boosted = tierBoosted(pet);
		String name = "[Lvl " + level.level() + "] " + titleCase((boosted == null ? "undefined" : boosted) + " " + C.CUSTOM_PET_NAMES.getOrDefault(type, titleCase(type)))
				+ (skin != null && !skin.isEmpty() ? " ✦" : "");

		double lvl1 = price("LVL_1_" + basePetId);
		double lvl100 = price("LVL_100_" + basePetId);
		double lvl200 = price("LVL_200_" + basePetId);
		if (skin != null && !skin.isEmpty()) {
			lvl1 = Math.max(price("LVL_1_" + petId), lvl1);
			lvl100 = Math.max(price("LVL_100_" + petId), lvl100);
			lvl200 = Math.max(price("LVL_200_" + petId), lvl200);
		}
		double basePrice = level.level() <= 100 ? lvl100 : lvl200 != 0 ? lvl200 : lvl100;
		if (level.level() < 100 && level.xpMax() != 0) {
			double formula = (lvl100 - lvl1) / level.xpMaxTo100();
			if (formula != 0 && !Double.isNaN(formula)) basePrice = formula * level.xp() + lvl1;
		}
		if (level.level() > 100 && level.level() < 200) {
			double formula = (lvl200 - lvl100) / 100;
			if (formula != 0) basePrice = formula * Integer.parseInt(String.valueOf(level.level()).substring(1)) + lvl100;
		}
		boolean soulbound = C.SOULBOUND_PETS.contains(type);
		double price = 0;
		List<Part> calculation = new ArrayList<>();
		Object held = pet.get("heldItem");
		if (truthy(held)) {
			double p = price(str(held)) * C.worth("petItem");
			calculation.add(new Part(str(held), "PET_ITEM", p, 1, false));
			price += p;
		}
		if (skin != null && !skin.isEmpty() && soulbound && has("PET_SKIN_" + skin)) {
			double p = price("PET_SKIN_" + skin) * C.worth("soulboundPetSkins");
			calculation.add(new Part(skin, "SOULBOUND_PET_SKIN", p, 1, false));
			price += p;
		}
		Map<String, Object> extra = map(pet.get("extra"));
		if ("PRECURSOR_DRONE".equals(type)) {
			for (var e : extra.entrySet()) {
				if (!e.getKey().endsWith("_mod") || !truthy(e.getValue())) continue;
				String id = e.getKey().substring(0, e.getKey().length() - 4).toUpperCase(Locale.ROOT);
				if (has(id)) {
					double p = price(id) * C.worth("petItem");
					calculation.add(new Part(id, "DRONE_MOD", p, 1, false));
					price += p;
				}
			}
		}
		double candy = num(pet.get("candyUsed"));
		double withoutCandy = num(pet.get("exp")) - candy * 1_000_000;
		if (candy > 0 && !C.BLOCKED_CANDY_REDUCE_PETS.contains(type) && withoutCandy < level.xpMax()) {
			double reduce = Math.min(basePrice * (1 - C.worth("petCandy")), level.level() == 100 ? 5_000_000 : 2_500_000);
			calculation.add(new Part("CANDY", "PET_CANDY", -reduce, candy, false));
			price -= reduce;
		}
		String customId = lvl200 != 0 ? "LVL_200_" + petId : lvl100 != 0 ? "LVL_100_" + petId : "LVL_1_" + petId;
		return new Value(name, type, customId, price + basePrice, basePrice, 1, soulbound, true, 0, calculation);
	}

	// ---- Profiles ----

	/** A sack or an essence: an id and an amount. */
	private Value basic(String id, double amount) {
		if (amount <= 0) return null;
		double p = price(id);
		if (p == 0) return null;
		double total = p * amount;
		if (total <= 0) return null;
		String name;
		if (id.contains("ESSENCE")) {
			List<String> words = new ArrayList<>(List.of(titleCase(id).split(" ")));
			java.util.Collections.reverse(words);
			name = String.join(" ", words);
		} else {
			Map<String, Object> item = skyblockItem(id);
			name = item.get("name") != null ? str(item.get("name")) : titleCase(id);
		}
		return new Value(name, id, id, total, p, amount, false, false, 0, List.of());
	}

	/** The items of a profile member by category, like skyhelper's parseItems, without the museum. */
	public static Map<String, List<Object>> parse(Map<String, Object> member) {
		Map<String, Object> inventory = map(member.get("inventory"));
		Map<String, Object> shared = map(member.get("shared_inventory"));
		Map<String, Object> bags = map(inventory.get("bag_contents"));
		Map<String, Object> sources = new LinkedHashMap<>();
		sources.put("armor", at(inventory, "inv_armor", "data"));
		sources.put("equipment", at(inventory, "equipment_contents", "data"));
		sources.put("inventory", at(inventory, "inv_contents", "data"));
		sources.put("enderchest", at(inventory, "ender_chest_contents", "data"));
		sources.put("accessories", at(bags, "talisman_bag", "data"));
		sources.put("personal_vault", at(inventory, "personal_vault_contents", "data"));
		sources.put("fishing_bag", at(bags, "fishing_bag", "data"));
		sources.put("potion_bag", at(bags, "potion_bag", "data"));
		sources.put("sacks_bag", at(bags, "sacks_bag", "data"));
		sources.put("candy_inventory", at(shared, "candy_inventory_contents", "data"));
		sources.put("carnival_mask_inventory", at(shared, "carnival_mask_inventory_contents", "data"));
		sources.put("quiver", at(bags, "quiver", "data"));
		for (var e : map(inventory.get("backpack_contents")).entrySet()) sources.put("storage_" + e.getKey(), at(e.getValue(), "data"));
		for (var e : map(inventory.get("backpack_icons")).entrySet()) sources.put("storage_icon_" + e.getKey(), at(e.getValue(), "data"));
		String[] armor = {"HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS"};
		for (var e : map(at(member, "loadout", "armor")).entrySet()) {
			for (String part : armor) sources.put("wardrobe_" + e.getKey() + "_" + part.toLowerCase(Locale.ROOT), at(e.getValue(), part, "data"));
		}
		for (var e : map(at(member, "loadout", "equipment")).entrySet()) {
			for (int n = 1; n <= 4; n++) sources.put("equipment_" + e.getKey() + "_" + n, at(e.getValue(), "EQUIPMENT_SLOT_" + n, "data"));
		}
		Map<String, List<Object>> items = new LinkedHashMap<>();
		for (var e : sources.entrySet()) {
			List<Object> decoded = new ArrayList<>();
			if (e.getValue() instanceof String data && !data.isEmpty()) {
				try {
					for (Map<String, Object> item : Nbt.items(data)) if (item != null) decoded.add(item);
				} catch (IOException | RuntimeException ignored) {
					// An unreadable container counts as empty.
				}
			}
			String key = e.getKey();
			if (key.contains("storage")) items.computeIfAbsent("storage", k -> new ArrayList<>()).addAll(decoded);
			else if (key.startsWith("wardrobe_")) items.computeIfAbsent("wardrobe", k -> new ArrayList<>()).addAll(decoded);
			else if (key.startsWith("equipment_")) items.computeIfAbsent("equipment", k -> new ArrayList<>()).addAll(decoded);
			else items.computeIfAbsent(key, k -> new ArrayList<>()).addAll(decoded);
		}
		items.putIfAbsent("storage", new ArrayList<>());
		items.putIfAbsent("wardrobe", new ArrayList<>());
		items.put("museum", new ArrayList<>());
		items.put("farming_toolkit", toolkit(at(member, "garden_player_data", "farming_toolkit")));
		items.put("hunting_toolkit", toolkit(at(member, "foraging", "hunting_toolkit")));
		// Cake bags hold the years of their cakes.
		for (List<Object> category : items.values()) {
			for (Object item : category) {
				Map<String, Object> extra = map(at(item, "tag", "ExtraAttributes"));
				Object bag = extra.get("new_year_cake_bag_data");
				if (bag == null) continue;
				try {
					byte[] bytes = bag instanceof byte[] b ? b : Base64.getDecoder().decode(str(bag));
					List<Object> years = new ArrayList<>();
					for (Map<String, Object> cake : Nbt.items(Nbt.read(bytes))) {
						Object year = at(cake, "tag", "ExtraAttributes", "new_years_cake");
						if (cake != null && cake.get("id") != null && year != null) years.add(year);
					}
					extra.put("new_year_cake_bag_years", years);
				} catch (IOException | RuntimeException ignored) {
					// Without its cakes.
				}
			}
		}
		Map<String, Object> sacks = map(member.get("sacks_counts"));
		if (sacks.isEmpty()) sacks = map(inventory.get("sacks_counts"));
		List<Object> sackList = new ArrayList<>();
		for (var e : sacks.entrySet()) if (truthy(e.getValue())) sackList.add(Map.of("id", e.getKey(), "amount", e.getValue()));
		items.put("sacks", sackList);
		List<Object> essence = new ArrayList<>();
		for (var e : map(at(member, "currencies", "essence")).entrySet()) {
			essence.add(Map.of("id", "ESSENCE_" + e.getKey().toUpperCase(Locale.ROOT), "amount", num(at(e.getValue(), "current"))));
		}
		items.put("essence", essence);
		items.put("pets", new ArrayList<>(list(at(member, "pets_data", "pets"))));
		return items;
	}

	private static List<Object> toolkit(Object toolkit) {
		List<Object> out = new ArrayList<>();
		if (!(toolkit instanceof Map<?, ?>) || !truthy(map(toolkit).get("IS_UNLOCKED"))) return out;
		Map<String, Object> kit = map(toolkit);
		Map<String, Object> inUse = map(kit.get("IN_USE"));
		Set<String> categories = new LinkedHashSet<>(kit.keySet());
		categories.addAll(inUse.keySet());
		categories.removeAll(Set.of("IN_USE", "IS_UNLOCKED"));
		for (String category : categories) {
			Object items = kit.get(category);
			if (!(items instanceof Map<?, ?>) && !(items instanceof List<?>)) continue;
			Map<String, Object> slots = map(inUse.get(category));
			Map<String, Object> byIndex = new LinkedHashMap<>();
			if (items instanceof List<?> l) for (int k = 0; k < l.size(); k++) byIndex.put(String.valueOf(k), l.get(k));
			else byIndex.putAll(map(items));
			for (var e : byIndex.entrySet()) {
				if (Boolean.TRUE.equals(slots.get(e.getKey())) || !(e.getValue() instanceof Map<?, ?>)) continue;
				Object data = map(e.getValue()).get("data");
				if (!(data instanceof String s) || s.isEmpty()) continue;
				try {
					Map<String, Object> extra = Nbt.read(s);
					if (!(extra.get("id") instanceof String id) || id.isEmpty()) continue;
					Map<String, Object> display = new LinkedHashMap<>();
					display.put("Name", titleCase(id));
					display.put("Lore", List.of());
					Map<String, Object> tag = new LinkedHashMap<>();
					tag.put("ExtraAttributes", extra);
					tag.put("display", display);
					Map<String, Object> item = new LinkedHashMap<>();
					item.put("Count", 1);
					item.put("tag", tag);
					out.add(item);
				} catch (IOException | RuntimeException ignored) {
					// Left out.
				}
			}
		}
		return out;
	}

	/** The networth of a profile member, with the bank of the profile, or null for none. */
	public Profile profile(Map<String, Object> member, Double bankBalance) {
		Map<String, List<Object>> items = parse(member);
		// Toolkit items take their names from Hypixel's item list.
		for (String kit : List.of("farming_toolkit", "hunting_toolkit")) {
			for (Object item : items.get(kit)) {
				Map<String, Object> display = map(at(item, "tag", "display"));
				Object name = skyblockItem(str(at(item, "tag", "ExtraAttributes", "id"))).get("name");
				if (name != null) display.put("Name", str(name));
			}
		}
		Set<String> unique = new HashSet<>(C.ITEMS_WITH_UNIQUE_MODIFIERS);
		Map<String, Set<String>> counted = new HashMap<>();
		List<Group> groups = new ArrayList<>();
		for (var e : items.entrySet()) {
			String category = e.getKey();
			double total = 0;
			double unsoulbound = 0;
			List<Value> list = new ArrayList<>();
			Map<Value, List<Part>> modifiers = new HashMap<>();
			for (Object raw : e.getValue()) {
				Map<String, Object> item = map(raw);
				if (item.isEmpty()) continue;
				Value result;
				if (category.equals("sacks") || category.equals("essence")) result = basic(str(item.get("id")), num(item.get("amount")));
				else if (category.equals("pets")) result = pet(item);
				else result = item(item);
				if (result == null) continue;
				double price = Double.isNaN(result.price()) ? 0 : result.price();
				double portion = Double.isNaN(result.soulboundPortion()) ? 0 : result.soulboundPortion();
				total += price;
				if (!result.soulbound()) unsoulbound += price - portion;
				if (price != 0) {
					if (unique.contains(result.id())) modifiers.put(result, result.calculation());
					list.add(result);
				}
			}
			// Stack equal items.
			List<Value> stacked = new ArrayList<>();
			for (Value v : list) {
				int found = -1;
				if (!v.pet()) {
					for (int k = 0; k < stacked.size(); k++) {
						Value s = stacked.get(k);
						if (!s.pet() && java.util.Objects.equals(s.id(), v.id()) && s.price() / s.count() == v.price() / v.count() && s.soulbound() == v.soulbound()) {
							found = k;
							break;
						}
					}
				}
				if (found < 0) {
					stacked.add(v);
				} else {
					Value s = stacked.get(found);
					Value merged = new Value(s.name(), s.id(), s.customId(), s.price() + v.price(), s.basePrice() != 0 ? s.basePrice() : v.basePrice(), s.count() + v.count(),
							s.soulbound(), false, s.soulboundPortion(), s.calculation());
					if (unique.contains(v.id())) {
						List<Part> both = new ArrayList<>(modifiers.getOrDefault(s, List.of()));
						both.addAll(modifiers.getOrDefault(v, List.of()));
						modifiers.put(merged, both);
					}
					stacked.set(found, merged);
				}
			}
			// Unique modifiers count once per profile.
			for (int k = 0; k < stacked.size(); k++) {
				Value v = stacked.get(k);
				if (!unique.contains(v.id())) continue;
				Set<String> seen = counted.computeIfAbsent(v.id(), key -> new HashSet<>());
				double duplicate = 0;
				double duplicateSoulbound = 0;
				List<Part> kept = new ArrayList<>();
				for (Part part : modifiers.getOrDefault(v, List.of())) {
					if (!seen.add(part.type() + ":" + part.id())) {
						duplicate += part.price();
						if (part.soulbound()) duplicateSoulbound += part.price();
					} else kept.add(part);
				}
				stacked.set(k, new Value(v.name(), v.id(), v.customId(), v.price() - duplicate, v.basePrice(), v.count(), v.soulbound(), v.pet(),
						v.soulboundPortion() - duplicateSoulbound, kept));
				total -= duplicate;
				if (!v.soulbound()) unsoulbound -= duplicate - duplicateSoulbound;
			}
			stacked.removeIf(v -> v.price() == 0);
			stacked.sort(Comparator.comparingDouble(Value::price).reversed());
			groups.add(new Group(category, total, unsoulbound, stacked));
		}
		double purse = num(at(member, "currencies", "coin_purse"));
		double personal = num(at(member, "profile", "bank_account"));
		double bank = bankBalance == null ? 0 : bankBalance;
		double coins = bank + purse + personal;
		double total = coins;
		double unsoulbound = coins;
		for (Group g : groups) {
			total += g.total();
			unsoulbound += g.unsoulbound();
		}
		return new Profile(total, unsoulbound, items.get("inventory").isEmpty(), purse, bank, personal, groups);
	}
}
