package io.github.verplent.skyblockplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TrailsTest {
	private static final Trails TRAILS = Trails.load();

	private static Trails.Have have(Map<String, Double> values) {
		return key -> values.getOrDefault(key, 0.0);
	}

	/** Every trail with its starting gear has the desktop's tasks and total, read from the desktop page. */
	@Test
	void totalsMatchTheDesktop() {
		Map<String, double[]> desktop = Map.ofEntries(Map.entry("speed", new double[] {103, 9056}), Map.entry("fortune", new double[] {114, 2159.5}),
				Map.entry("pristine", new double[] {22, 14.8}), Map.entry("spread", new double[] {3, 313}), Map.entry("wisdom", new double[] {15, 82.1}),
				Map.entry("ore", new double[] {10, 175}), Map.entry("block", new double[] {10, 175}), Map.entry("metal", new double[] {17, 145}),
				Map.entry("gemfortune", new double[] {20, 315}), Map.entry("gemspread", new double[] {2, 5}), Map.entry("essence", new double[] {68, 217.5}));
		assertEquals(desktop.keySet(), Map.copyOf(desktop).keySet());
		assertEquals(11, TRAILS.modes().size());
		for (String mode : TRAILS.modes()) {
			List<Trails.Node> leaves = Trails.flat(TRAILS.groups(mode, TRAILS.defaultArmor(mode), TRAILS.drill()));
			assertEquals(desktop.get(mode)[0], leaves.size(), mode);
			assertEquals(desktop.get(mode)[1], Trails.sum(leaves, x -> x.points), 1e-6, mode);
		}
	}

	/** Other gear and some ticks score like the desktop: 712 of 3,956 Mining Speed, 3 of 43 tasks. */
	@Test
	void otherGearScoresLikeTheDesktop() {
		List<Trails.Node> groups = TRAILS.groups("speed", "Mineral Armor", "Diamond Pickaxe");
		assertEquals(List.of("Heart of the Mountain", "Hunting / Attributes", "Eager Miner · Mining Islands", "Accessories", "Mineral Armor · selected / unverified stats",
				"Diamond Pickaxe · selected", "Equipment", "Pet"), groups.stream().map(g -> g.name).toList());
		Map<String, Double> values = new HashMap<>(Map.of("Mining Speed", 30.0, "Diamond Pickaxe", 1.0, "Diamond Pickaxe / Recombobulator 3000", 1.0,
				"Mineral Helmet", 1.0, "Rotten Pickaxe", 4.0));
		Trails.Have have = have(values);
		List<Trails.Node> leaves = Trails.flat(groups);
		assertEquals(43, leaves.size());
		assertEquals(3956, Trails.sum(leaves, x -> x.points), 1e-6);
		assertEquals(712, Trails.sum(leaves, x -> Trails.earn(x, have)), 1e-6);
		assertEquals(3, leaves.stream().filter(x -> Trails.done(x, have)).count());
	}

	/** A task that needs another one adds nothing without it. */
	@Test
	void prerequisitesCount() {
		Trails.Node drill = Trails.flat(TRAILS.groups("speed", "Yog Armor", TRAILS.drill())).stream()
				.filter(x -> x.key.equals("Divan's Drill / Amber-Polished Drill Engine")).findFirst().orElseThrow();
		Map<String, Double> values = new HashMap<>(Map.of(drill.key, 1.0));
		assertEquals(0, Trails.earn(drill, have(values)));
		assertTrue(Trails.missing(drill, have(values)));
		values.put("Divan's Drill", 1.0);
		assertEquals(600, Trails.earn(drill, have(values)));
		assertFalse(Trails.missing(drill, have(values)));
	}

	@Test
	void theRestIsThere() {
		assertTrue(TRAILS.accessories().size() > 10);
		assertTrue(TRAILS.shards().size() > 10);
		assertTrue(TRAILS.mobs().size() > 50);
		assertNotNull(TRAILS.mob("Miner Zombie"));
		assertNotNull(TRAILS.levels("Common"));
		assertEquals(96, TRAILS.levels("Common")[10]);
		assertEquals(2, TRAILS.fusions("Troglobyte").size());
		assertTrue(TRAILS.icon("Divan's Drill") >= 0);
		Map<String, Double> values = Map.of("Mine Affinity Talisman", 1.0, "Haste Ring", 1.0);
		assertEquals(11, TRAILS.magicalPower(have(values)));
	}
}
