package io.github.verplent.skyblockplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;

class NetworthTest {
	private static final double DELTA = 1e-6;

	private static Map<String, Object> map(Object... pairs) {
		Map<String, Object> map = new LinkedHashMap<>();
		for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
		return map;
	}

	private static Map<String, Object> item(String name, Map<String, Object> extra, Object... lore) {
		return map("Count", (byte) 1, "tag", map("display", map("Name", name, "Lore", List.of(lore)), "ExtraAttributes", extra));
	}

	@Test
	void itemUpgradesAddUp() {
		Map<String, Double> prices = Map.of("ASPECT_OF_THE_END", 100.0, "HOT_POTATO_BOOK", 10.0, "FUMING_POTATO_BOOK", 20.0, "ENCHANTMENT_SHARPNESS_5", 50.0,
				"RECOMBOBULATOR_3000", 1000.0);
		Networth networth = new Networth(prices, Map.of());
		Map<String, Object> extra = map("id", "ASPECT_OF_THE_END", "hot_potato_count", 15, "rarity_upgrades", 1, "enchantments", map("sharpness", 5));
		Networth.Value value = networth.item(item("§9Aspect of the End", extra));
		// 100 + 10 × 10 + 20 × 5 × 0.6 + 50 × 0.85 + 1000 × 0.8
		assertEquals(1102.5, value.price(), DELTA);
		assertEquals(100, value.basePrice(), DELTA);
		assertEquals("Aspect of the End", value.name());
		assertFalse(value.soulbound());
	}

	@Test
	void essenceStarsAndMasterStars() {
		JsonObject hypixel = JsonParser.parseString("""
				{"id":"LIVID_DAGGER","upgrade_costs":[[{"type":"ESSENCE","essence_type":"WITHER","amount":10}],
				[{"type":"ESSENCE","essence_type":"WITHER","amount":20}],[{"type":"ESSENCE","essence_type":"WITHER","amount":30}],
				[{"type":"ESSENCE","essence_type":"WITHER","amount":40}],[{"type":"ESSENCE","essence_type":"WITHER","amount":50}]]}""").getAsJsonObject();
		Map<String, Double> prices = Map.of("LIVID_DAGGER", 1000.0, "ESSENCE_WITHER", 2.0, "FIRST_MASTER_STAR", 100.0, "SECOND_MASTER_STAR", 200.0);
		Networth networth = new Networth(prices, Map.of("LIVID_DAGGER", hypixel));
		Networth.Value value = networth.item(item("§6Livid Dagger", map("id", "LIVID_DAGGER", "upgrade_level", 7)));
		// Essence: (10+20+30+40+50) × 2 × 0.75 = 225. Master stars: 100 + 200.
		assertEquals(1000 + 225 + 300, value.price(), DELTA);
	}

	@Test
	void petLevelAndPrice() {
		Map<String, Object> maxed = map("type", "ENDERMAN", "tier", "LEGENDARY", "exp", 1e9);
		Networth.Level top = Networth.level(maxed);
		assertEquals(100, top.level());
		Map<String, Object> half = map("type", "ENDERMAN", "tier", "LEGENDARY", "exp", top.xpMaxTo100() / 2, "heldItem", "PET_ITEM_SKILL_BOOST_COMMON");
		Map<String, Double> prices = Map.of("LVL_1_LEGENDARY_ENDERMAN", 1000.0, "LVL_100_LEGENDARY_ENDERMAN", 101000.0, "PET_ITEM_SKILL_BOOST_COMMON", 500.0);
		Networth.Value value = new Networth(prices, Map.of()).pet(half);
		// Halfway in XP is halfway between the prices, plus the held item.
		assertEquals(51000 + 500, value.price(), DELTA);
		assertTrue(value.name().startsWith("[Lvl "));
		assertTrue(value.name().endsWith("Legendary Enderman"));
		assertNull(new Networth(prices, Map.of()).pet(map("type", "ENDERMAN")));
	}

	@Test
	void profileGroupsStackAndCoins() throws IOException {
		Map<String, Double> prices = Map.of("ENCHANTED_DIAMOND", 50.0, "ESSENCE_WITHER", 2.0, "ENCHANTED_COAL", 3.0);
		Networth networth = new Networth(prices, Map.of());
		Map<String, Object> diamond = item("§aEnchanted Diamond", map("id", "ENCHANTED_DIAMOND"));
		diamond.put("Count", (byte) 2);
		String inventory = container(List.of(diamond, Map.of(), diamond));
		Map<String, Object> member = map("inventory", map("inv_contents", map("data", inventory)), "currencies",
				map("coin_purse", 1000.0, "essence", map("WITHER", map("current", 10.0))), "sacks_counts", map("ENCHANTED_COAL", 4.0), "profile",
				map("bank_account", 500.0));
		Networth.Profile profile = networth.profile(member, 2000.0);
		Networth.Group items = profile.groups().stream().filter(group -> group.name().equals("inventory")).findFirst().orElseThrow();
		assertEquals(200, items.total(), DELTA);
		assertEquals(1, items.items().size()); // Two stacks of the same item become one.
		assertEquals(4, items.items().getFirst().count(), DELTA);
		assertEquals(3500 + 200 + 20 + 12, profile.total(), DELTA);
		assertFalse(profile.noInventory());
	}

	// ---- An NBT writer for the test ----

	private static String container(List<Map<String, Object>> items) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes))) {
			out.writeByte(10);
			out.writeUTF("");
			out.writeByte(9);
			out.writeUTF("i");
			out.writeByte(10);
			out.writeInt(items.size());
			for (Map<String, Object> item : items) compound(out, item);
			out.writeByte(0);
		}
		return Base64.getEncoder().encodeToString(bytes.toByteArray());
	}

	private static void compound(DataOutputStream out, Map<?, ?> map) throws IOException {
		for (var e : map.entrySet()) {
			Object v = e.getValue();
			int type = v instanceof Byte ? 1 : v instanceof Integer ? 3 : v instanceof Double ? 6 : v instanceof String ? 8 : v instanceof List ? 9 : 10;
			out.writeByte(type);
			out.writeUTF((String) e.getKey());
			value(out, v);
		}
		out.writeByte(0);
	}

	private static void value(DataOutputStream out, Object v) throws IOException {
		if (v instanceof Byte b) out.writeByte(b);
		else if (v instanceof Integer i) out.writeInt(i);
		else if (v instanceof Double d) out.writeDouble(d);
		else if (v instanceof String s) out.writeUTF(s);
		else if (v instanceof List<?> list) {
			out.writeByte(list.isEmpty() ? 0 : 8);
			out.writeInt(list.size());
			for (Object o : list) value(out, o);
		} else compound(out, (Map<?, ?>) v);
	}
}
