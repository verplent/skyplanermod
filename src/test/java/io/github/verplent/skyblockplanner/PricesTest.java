package io.github.verplent.skyblockplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;

class PricesTest {
	/** item_bytes as Hypixel sends them: a gzipped NBT list "i" of one item with Count and tag.ExtraAttributes. */
	private static String item(int count, String... attributes) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes))) {
			out.writeByte(10);
			out.writeUTF("");
			out.writeByte(9);
			out.writeUTF("i");
			out.writeByte(10);
			out.writeInt(1);
			out.writeByte(1);
			out.writeUTF("Count");
			out.writeByte(count);
			out.writeByte(3);
			out.writeUTF("Damage");
			out.writeInt(0);
			out.writeByte(10);
			out.writeUTF("tag");
			out.writeByte(11);
			out.writeUTF("ignored");
			out.writeInt(2);
			out.writeInt(7);
			out.writeInt(8);
			out.writeByte(10);
			out.writeUTF("ExtraAttributes");
			for (int i = 0; i < attributes.length; i += 2) {
				if (attributes[i].equals("enchantments")) {
					out.writeByte(10);
					out.writeUTF("enchantments");
					out.writeByte(3);
					out.writeUTF(attributes[i + 1]);
					out.writeInt(5);
					out.writeByte(0);
				} else {
					out.writeByte(8);
					out.writeUTF(attributes[i]);
					out.writeUTF(attributes[i + 1]);
				}
			}
			out.writeByte(0);
			out.writeByte(0);
			out.writeByte(0);
			out.writeByte(0);
		}
		return Base64.getEncoder().encodeToString(bytes.toByteArray());
	}

	@Test
	void readsAuctionItems() throws IOException {
		assertEquals(new Prices.Item("HYPERION", 1), Prices.identify(item(1, "id", "HYPERION")));
		assertEquals(new Prices.Item("MITHRIL_ORE", 64), Prices.identify(item(64, "id", "MITHRIL_ORE")));
		assertEquals(new Prices.Item("SCATHA;4", 1), Prices.identify(item(1, "id", "PET", "petInfo", "{\"type\":\"SCATHA\",\"tier\":\"LEGENDARY\"}")));
		assertEquals(new Prices.Item("EFFICIENCY;5", 1), Prices.identify(item(1, "id", "ENCHANTED_BOOK", "enchantments", "efficiency")));
		assertEquals(new Prices.Item("INK_SACK-3", 1), Prices.identify(item(1, "id", "INK_SACK:3")));
		assertNull(Prices.identify("not an item").id());
	}

	@Test
	void readsAmounts() {
		assertEquals(1_500_000, Prices.amount("1.5m"));
		assertEquals(900_000, Prices.amount("900k"));
		assertEquals(1_500_000, Prices.amount("1,500,000"));
		assertEquals(2e9, Prices.amount(" 2B "));
		assertTrue(Double.isNaN(Prices.amount("lots")));
		assertEquals("1,234,567.8", Prices.coins(1234567.84));
		assertEquals("—", Prices.coins(null));
	}

	@Test
	void findsBazaarNames() {
		Library library = Library.load();
		assertEquals(List.of("ENCHANTED_DIAMOND"), library.bazaarNames("ENCHANTED_DIAMOND").subList(0, 1));
		assertTrue(library.bazaarNames("ATTRIBUTE_SHARD_NATURE_ELEMENTAL;1").contains("SHARD_GROVE"));
		assertTrue(library.bazaarNames("ULTIMATE_WISE;1").contains("ENCHANTMENT_ULTIMATE_WISE_1"));
	}
}
