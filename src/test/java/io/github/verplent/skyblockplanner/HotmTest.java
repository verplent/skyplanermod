package io.github.verplent.skyblockplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class HotmTest {
	private final Hotm hotm = Hotm.load();

	@Test
	void hasAllTenTiers() {
		assertEquals(46, hotm.perks().size());
		assertEquals(25, hotm.tokens());
		assertEquals(10, hotm.perks().stream().mapToInt(Hotm.Perk::tier).max().orElseThrow());
	}

	/** The desktop planner worked out what each recommended build costs. The same costs here. */
	@Test
	void costsAsTheDesktopPlanner() {
		assertFalse(hotm.presets().isEmpty());
		for (Hotm.Preset preset : hotm.presets()) {
			long[] total = hotm.total(preset.levels(), false);
			for (int i = 0; i < 3; i++) assertEquals(preset.total().get(i), total[i], preset.name() + ", " + hotm.powders().get(i));
		}
	}

	@Test
	void buildsAreConnected() {
		for (Hotm.Preset preset : hotm.presets()) {
			assertTrue(hotm.reachable(preset.levels()).containsAll(preset.levels().keySet()), preset.name());
			assertTrue(preset.levels().size() <= hotm.tokens(), preset.name());
		}
	}

	@Test
	void unlocksThePathToAPerk() {
		Map<String, Integer> tree = new LinkedHashMap<>();
		Hotm.Change change = hotm.unlock("Efficient Miner", tree);
		assertTrue(change.done());
		// Mining Speed, Mining Fortune, Efficient Miner.
		assertEquals(Map.of("Mining Speed", 1, "Mining Fortune", 1, "Efficient Miner", 1), tree);
		assertTrue(change.message().startsWith("Unlocked path: Mining Speed → "), change.message());
	}

	@Test
	void keepsTheTreeConnected() {
		Map<String, Integer> tree = new LinkedHashMap<>();
		hotm.unlock("Efficient Miner", tree);
		assertFalse(hotm.remove("Mining Fortune", tree).done());
		assertTrue(tree.containsKey("Mining Fortune"));
		assertTrue(hotm.remove("Efficient Miner", tree).done());
		assertFalse(tree.containsKey("Efficient Miner"));
	}

	@Test
	void runsOutOfTokens() {
		Map<String, Integer> tree = new LinkedHashMap<>(hotm.presets().getFirst().levels());
		while (tree.size() < hotm.tokens()) {
			Hotm.Perk free = hotm.perks().stream().filter(perk -> !tree.containsKey(perk.name()) && !perk.kind().equals(Hotm.CORE) && hotm.available(perk, tree))
					.findFirst().orElseThrow();
			tree.put(free.name(), 1);
		}
		Hotm.Perk far = hotm.perks().stream().filter(perk -> !tree.containsKey(perk.name()) && !perk.kind().equals(Hotm.CORE)).findFirst().orElseThrow();
		Hotm.Change change = hotm.set(far.name(), 5, tree);
		assertFalse(change.done());
		assertTrue(change.message().startsWith("Not enough tokens"), change.message());
	}

	@Test
	void costsOfOnePerk() {
		Hotm.Perk speed = hotm.perk("Mining Speed");
		assertEquals(0, Hotm.cost(speed, 1));
		assertEquals(27, Hotm.cost(speed, 2)); // 3³
		assertEquals(27 + 64, Hotm.cost(speed, 3));
	}

	@Test
	void readsHypixelsTree() {
		List<String> skipped = new ArrayList<>();
		Map<String, Integer> tree = hotm.fromHypixel(Map.of("mining_speed", 50, "dead_mans_chest", 3, "core_of_the_mountain", 10, "old_perk", 1), skipped);
		assertEquals(Map.of("Mining Speed", 50, "Dead Man's Chest", 3), tree);
		assertEquals(List.of("old_perk"), skipped);
	}

	@Test
	void hasEffects() {
		assertEquals("+20 Mining Speed", hotm.effect("Mining Speed", 1));
		assertTrue(hotm.effect("Core of the Mountain", 10).startsWith("Permanent upgrades"));
	}
}
