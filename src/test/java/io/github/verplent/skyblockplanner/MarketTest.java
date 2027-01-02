package io.github.verplent.skyblockplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class MarketTest {
	private final Library library = Library.load();
	private final Market market = Market.load(library);

	private String command(String id) {
		Library.Entry entry = library.get(id);
		assertNotNull(entry, id);
		Market.Search search = market.search(entry);
		return search == null ? null : search.command();
	}

	@Test
	void looksInTheBazaar() {
		assertEquals("bz Enchanted Diamond", command("ENCHANTED_DIAMOND"));
		assertEquals("bz Gravity V", command("DRAGON_HUNTER;5"));
		assertEquals("bz Mountain Goat Shard", command("ATTRIBUTE_SHARD_SOCIAL_WISDOM;1"));
	}

	@Test
	void looksInTheAuctionHouse() {
		assertEquals("ahs Hyperion", command("HYPERION"));
		assertEquals("ahs ] Scatha", command("SCATHA;4"));
		assertEquals("ahs White Spiral Rune I", command("WHITE_SPIRAL_RUNE;1"));
		assertEquals("ahs Ultra 3000", command("HYDRO_CAN_ULTRA_3000"));
		assertEquals("ahs Terminator", command("STARRED_TERMINATOR"));
		assertEquals("ahs Monster Sheep Skin", command("PET_SKIN_SHEEP_MONSTER"));
	}

	@Test
	void leavesOutWhatNobodySells() {
		assertNull(command("ARACHNE_BOOTS")); // Soulbound
		assertNull(command("SAFETY_BADGE"));
		assertNull(command("BEA_NPC"));
		assertNull(command("CRYPT_DREADLORD_MONSTER"));
		assertNull(market.search(null));
	}

	@Test
	void alwaysHasSomethingToSearchFor() {
		for (Library.Entry entry : library.items()) {
			Market.Search search = market.search(entry);
			if (search != null) assertFalse(search.command().endsWith(" "), entry.id());
		}
	}
}
