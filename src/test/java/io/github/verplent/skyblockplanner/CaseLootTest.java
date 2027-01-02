package io.github.verplent.skyblockplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.verplent.skyblockplanner.CaseLoot.Drop;
import io.github.verplent.skyblockplanner.CaseLoot.Kind;
import io.github.verplent.skyblockplanner.CaseLoot.Prize;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class CaseLootTest {
	private static final CaseLoot LOOT = CaseLoot.load(Library.load());

	/** The lines are from a player's log. */
	@Test
	void readsTheChat() {
		assertTrue(CaseLoot.separator("▬".repeat(64)));
		assertEquals(Kind.NUCLEUS, CaseLoot.header(CaseLoot.plain("  §r§5§lCRYSTAL NUCLEUS LOOT BUNDLE ")));
		assertEquals(Kind.VANGUARD, CaseLoot.header(CaseLoot.plain("  VANGUARD CORPSE LOOT!  (2)")));
		assertNull(CaseLoot.header("  LAPIS CORPSE LOOT! "));
		assertNull(CaseLoot.header("Someone: VANGUARD CORPSE LOOT!"));
		assertEquals(new Drop("Flawed Amber Gemstone", 36), CaseLoot.drop(CaseLoot.plain("    \uE015 Flawed Amber Gemstone x36")));
		assertEquals(new Drop("Bob-omb", 40), CaseLoot.drop("    Bob-omb x40"));
		assertEquals(new Drop("Enchanted Book (Lapidary I)", 1), CaseLoot.drop(CaseLoot.plain("    Enchanted Book (Lapidary I) (3)")));
		assertEquals(new Drop("Recombobulator 3000", 1), CaseLoot.drop("    RARE REWARD! Recombobulator 3000"));
		for (String none : List.of("", "  REWARDS", "    +800 HOTM Exp", "    Glacite Powder x1,485", "[SkyHanni] Profit for Crystal Nucleus Run§e: §62.7M")) {
			assertNull(CaseLoot.drop(CaseLoot.plain(none)), none);
		}
		assertTrue(CaseLoot.spoils("[SkyHanni] Profit for Crystal Nucleus Run: 2.7M"));
		assertTrue(CaseLoot.spoils("[MVP+] Someone just found a Adaptive Belt!"));
		assertTrue(CaseLoot.spoils("RARE REWARD! Someone found a Recombobulator 3000 in their Bedrock Chest!"));
		assertFalse(CaseLoot.spoils("Pick it up near the Nucleus Vault!"));
	}

	@Test
	void readsTheMenus() {
		assertEquals(Kind.DUNGEON, CaseLoot.menu("Bedrock Chest"));
		assertEquals(Kind.DUNGEON, CaseLoot.menu("Wood"));
		assertEquals(Kind.KUUDRA, CaseLoot.menu("§6Paid Chest"));
		assertNull(CaseLoot.menu("Large Chest"));
		assertNull(CaseLoot.menu("Free"));
		assertEquals("F7", CaseLoot.floor("The Catacombs - Floor VII"));
		assertEquals("M3", CaseLoot.floor("Master Mode The Catacombs - Floor III"));
		assertEquals("M5", CaseLoot.floor(" ⏣ The Catacombs (M5)"));
		assertNull(CaseLoot.floor("Large Chest"));
	}

	@Test
	void everythingHasAnIcon() throws IOException {
		Map<String, Integer> items = new TreeMap<>();
		for (Kind kind : Kind.values()) {
			for (String floor : List.of("F1", "F2", "F3", "F4", "F5", "F6", "F7", "M1", "M2", "M3", "M4", "M5", "M6", "M7")) {
				for (String chest : List.of("Wood", "Gold", "Diamond", "Emerald", "Obsidian", "Bedrock Chest")) {
					List<Prize> pool = LOOT.pool(kind, chest, floor);
					assertTrue(pool.size() >= 5, kind + " " + floor + " " + chest);
					for (Prize prize : pool) {
						assertTrue(prize.icon() >= 0 && prize.chance() > 0, prize.toString());
						items.put(prize.name(), prize.icon());
					}
				}
			}
		}
		// For scripts/make-case-icons.py, which has to run again when this fails.
		String list = System.getenv("SKYBLOCK_PLANNER_CASE_ITEMS");
		if (list != null) Files.write(Path.of(list), items.entrySet().stream().map(item -> item.getValue() + "\t" + item.getKey()).toList());
		items.forEach((name, icon) -> assertTrue(CaseLoot.sharpIcon(icon) >= 0, "No large picture of " + name));
	}

	@Test
	void stopsAtWhatWasDropped() {
		List<Prize> pool = LOOT.pool(Kind.NUCLEUS, null, null);
		List<Prize> drops = List.of(LOOT.prize(new Drop("Bob-omb", 40), null, pool), LOOT.prize(new Drop("Flawless Amethyst Gemstone", 1), null, pool),
				LOOT.prize(new Drop("Diamond Essence", 20), null, pool));
		Prize won = CaseLoot.best(drops).getFirst();
		assertEquals("Flawless Amethyst Gemstone", won.name());
		List<Prize> strip = CaseLoot.strip(won, pool, new Random(1));
		assertEquals(CaseLoot.LENGTH, strip.size());
		assertEquals(won, strip.get(CaseLoot.TARGET));
		assertEquals(0, CaseLoot.rolled(0, 52.5));
		assertEquals(CaseLoot.TARGET, (int) CaseLoot.rolled(1, CaseLoot.TARGET + 0.5));
		assertEquals("Necron's Handle", CaseLoot.best(LOOT.pool(Kind.DUNGEON, "Bedrock Chest", "F7").stream().filter(prize -> !prize.name().contains("the Fish")).toList()).getFirst().name());
		// What no table knows still gets a place.
		assertEquals(-1, LOOT.prize(new Drop("Something new", 1), null, pool).icon());
	}
}
