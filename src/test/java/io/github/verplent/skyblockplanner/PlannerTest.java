package io.github.verplent.skyblockplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PlannerTest {
	private static final PlannerData DATA = PlannerData.load();

	@Test
	void everyRecipeCanBePlanned() {
		List<String> all = DATA.items().keySet().stream().filter(name -> DATA.recipe(name) != null).toList();
		assertTrue(all.size() > 2700, "only " + all.size() + " recipes");
		for (String name : all) {
			Materials.Plan plan = Materials.plan(DATA, name, 1, Map.of());
			assertFalse(plan.missing().isEmpty(), name);
			assertTrue(plan.missing().values().stream().allMatch(count -> count > 0), name);
		}
	}

	@Test
	void ingredientsAreCountedDownToRawMaterials() {
		var plan = Materials.plan(DATA, "Enchanted Diamond Block", 1, Map.of());
		assertEquals(Map.of("Diamond", 160L * 160), plan.missing());
	}

	@Test
	void ownedItemsAreTakenOff() {
		var plan = Materials.plan(DATA, "Enchanted Diamond Block", 1, Map.of("Enchanted Diamond", 100L, "Diamond", 600L));
		assertEquals(Map.of("Diamond", 60L * 160 - 600), plan.missing());
		var done = Materials.plan(DATA, "Enchanted Diamond Block", 1, Map.of("Enchanted Diamond", 160L));
		assertTrue(done.missing().isEmpty());
		assertTrue(done.root().done());
	}

	@Test
	void pinnedRecipesDoNotShareItems() {
		var plans = Materials.planAll(DATA, List.of("Enchanted Diamond", "Enchanted Diamond"), Map.of("Diamond", 200L));
		assertTrue(plans.get(0).missing().isEmpty());
		assertEquals(Map.of("Diamond", 120L), plans.get(1).missing());
	}

	@Test
	void unpackingABlockIsNotARecipe() {
		assertNull(DATA.recipe("Iron Ingot"));
		assertEquals(Map.of("Iron Ingot", 9L), Materials.plan(DATA, "Block of Iron", 1, Map.of()).missing());
	}

	@Test
	void gameIdsBecomeNames() {
		assertEquals(Map.of("Enchanted Diamond", 5L), DATA.byName(Map.of("ENCHANTED_DIAMOND", 5L, "NOT_AN_ITEM", 1L)));
	}

	@Test
	void craftingRecipesKeepTheirGrid() {
		var recipe = DATA.recipe("Block of Iron");
		assertEquals(9, recipe.slots().size());
		assertEquals(Map.of("Iron Ingot", 9), recipe.ingredients());
	}
}
