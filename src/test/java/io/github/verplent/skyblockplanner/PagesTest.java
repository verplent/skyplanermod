package io.github.verplent.skyblockplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PagesTest {
	private static final Pages PAGES = Pages.load();

	private static String percent(double p) {
		return String.format(Locale.ROOT, "%.1f%%", 100 * p);
	}

	/** The calculator gives what the desktop's gives, read from the desktop page. */
	@Test
	void nucleusMatchesTheDesktop() {
		Pages.Odds o = PAGES.odds("Divan Fragment", 24, false, false, 0, 0);
		assertEquals(73, o.estimate());
		assertEquals("0.33201", String.format(Locale.ROOT, "%.5g", o.perRun()));
		assertEquals(17.0, o.rolls(), 1e-9);
		assertEquals("54.7%", percent(o.atEstimate()));
		assertEquals(72, o.half());
		assertEquals(92, o.most());
		assertEquals(98, o.nearly());

		o = PAGES.odds("Fine Ruby Gemstone", 50, true, false, 50, 0);
		assertEquals(48, o.estimate());
		assertEquals("1.0542", String.format(Locale.ROOT, "%.5g", o.perRun()));
		assertEquals("73.3%", percent(o.atEstimate()));
		assertEquals(48, o.half());
		assertEquals(49, o.most());
		assertEquals(50, o.nearly());

		o = PAGES.odds("Jaderald", 5, true, true, 100, 20);
		assertEquals(53, o.estimate());
		assertEquals(20.2, o.rolls(), 1e-9);
		assertEquals("56.9%", percent(o.atEstimate()));
		assertEquals(49, o.half());
		assertEquals(84, o.most());
		assertEquals(96, o.nearly());

		// Past 200, only the average.
		o = PAGES.odds("Flawed Jasper Gemstone", 500, false, false, 0, 0);
		assertEquals(48, o.estimate());
		assertEquals(-1, o.half());
		assertEquals(44, PAGES.lootNames().size());
	}

	@Test
	void katHasEveryPet() {
		assertEquals(89, PAGES.pets().size());
		Pages.Pet golem = PAGES.pets().getFirst();
		assertEquals("Copper Golem", golem.name());
		Pages.Rarity uncommon = golem.rarities().get(1);
		assertEquals(300, uncommon.kat().seconds());
		assertEquals("Small Copper Engine", uncommon.kat().items().getFirst().getKey());
		assertEquals("+100", golem.rarities().getFirst().stats().getFirst().to());
		assertEquals("1h 12m", Pages.duration(4320));
		assertEquals("5m", Pages.duration(300));
	}

	@Test
	void everyPetPageFindsItsPet() {
		for (Pages.Pet pet : PAGES.pets()) for (Pages.Rarity r : pet.rarities()) assertEquals(pet, PAGES.petOf(r.id()), r.id());
		Library library = Library.load();
		for (Library.Entry entry : library.items()) {
			if (!library.rarities(entry.id()).isEmpty()) assertNotNull(PAGES.petOf(entry.id()), entry.id());
		}
		for (String name : PlannerData.load().items().keySet()) {
			if (name.matches(".+ Pet( — .+)?")) assertNotNull(PAGES.petNamed(name), name);
		}
		assertEquals("Scatha", PAGES.petNamed("Scatha Pet — Epic").name());
		assertNull(PAGES.petOf("ENCHANTED_DIAMOND"));
		assertNull(PAGES.petNamed("Titanium Drill DR-X555"));
	}

	@Test
	void museumCountsUpgrades() {
		assertEquals(647, PAGES.donations().size());
		assertEquals(3698, Pages.xp(PAGES.donations()));
		Pages.Donation lasso = PAGES.donations().stream().filter(d -> d.name().equals("Abysmal Lasso")).findFirst().orElseThrow();
		assertNotNull(lasso.upper());
		Pages.Donation upper = PAGES.donation(lasso.upper());
		assertFalse(PAGES.done(lasso, Set.<String>of()::contains));
		assertTrue(PAGES.done(lasso, Set.of(upper.key())::contains));
		assertEquals(upper.xp() + lasso.xp() + PAGES.lower(lasso).stream().mapToInt(d -> PAGES.gain(d, k -> false)).sum(), PAGES.gain(upper, k -> false));
		assertEquals("100 XP to milestone 1: +1% Bits, +2% bank interest.", Pages.nextMilestone(0, 3698));
		assertEquals("50 XP to milestone 3: Deluxe Bank Upgrade, Museum Appraisal Service, +1% Bits, +2% bank interest.", Pages.nextMilestone(250, 3698));
	}
}
