package io.github.verplent.skyblockplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class GuidesTest {
	private static final Guides GUIDES = Guides.load();

	@Test
	void hasThePagesOfTheDesktop() {
		assertEquals(List.of("FARMING", "MINING", "COMBAT", "FORAGING", "FISHING", "ENCHANTING", "ALCHEMY", "CARPENTRY", "RUNECRAFTING", "SOCIAL", "TAMING",
				"HUNTING", "SLAYER", "CATACOMBS", "RIFT"), GUIDES.pages());
		assertEquals("The Rift", GUIDES.label("RIFT"));
		assertEquals("Jacob's Farming Contest", GUIDES.label("Jacob%27s_Farming_Contest"));
		assertTrue(GUIDES.isSkill("TAMING"));
		assertFalse(GUIDES.isSkill("SLAYER"));
	}

	@Test
	void levelPlannerAsTheDesktop() {
		long[] farming = Guides.fromZero(GUIDES.skill("FARMING").totals());
		assertEquals(61, farming.length);
		// The desktop page shows 111,672,425 XP left from level 0 to 60.
		Guides.Plan plan = Guides.plan(farming, 0, 0, 60, 0);
		assertTrue(plan.valid());
		assertEquals(111_672_425, plan.need());
		assertEquals(0, plan.count());
		Guides.Plan some = Guides.plan(farming, 1, 25, 2, 4);
		assertEquals(175 - 50 - 25, some.need());
		assertEquals(25, some.count());
		// More XP into a level than it takes does not fit.
		assertFalse(Guides.plan(farming, 1, 125, 2, 0).valid());
		assertFalse(Guides.plan(farming, 60, 1, 60, 0).valid());
	}

	@Test
	void catacombsAndSlayers() {
		long[] cata = GUIDES.cataTotals();
		assertEquals(50, cata.length);
		assertEquals(50, cata[0]);
		assertTrue(cata[49] > 500_000_000);
		assertEquals(6, GUIDES.bossIds().size());
		assertEquals(1_000_000, GUIDES.bossTotals("Revenant_Horror")[8]);
		assertEquals(5, GUIDES.bossTiers("Revenant_Horror").length);
	}

	@Test
	void tablesHaveNoGameSymbols() {
		for (String key : GUIDES.allTables()) {
			for (var table : GUIDES.tables(key).values()) {
				for (List<String> row : table) {
					for (String cell : row) assertFalse(cell.matches(".*[\\ue000-\\uf8ff§].*"), key + ": " + cell);
				}
			}
		}
		assertFalse(GUIDES.collections("FARMING").isEmpty());
		assertEquals(9, GUIDES.rift().size());
		assertTrue(GUIDES.shards().size() > 100);
	}
}
