package io.github.verplent.skyblockplanner.client;

import io.github.verplent.skyblockplanner.PlannerData;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Counts the SkyBlock items that the player carries. */
public final class Inventory {
	/** What was in each slot the last time, and its id. Reading an id copies all of the item's data, so that is only done for new items. */
	private static CustomData[] seen = {};
	private static String[] ids = {};

	private Inventory() {
	}

	public static Map<String, Long> count(PlannerData data) {
		var player = Minecraft.getInstance().player;
		if (player == null) return Map.of();
		Map<String, Long> counts = new HashMap<>();
		var inventory = player.getInventory();
		if (seen.length != inventory.getContainerSize()) {
			seen = new CustomData[inventory.getContainerSize()];
			ids = new String[seen.length];
		}
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			String id = skyblockId(stack, slot);
			if (!id.isEmpty()) counts.merge(id, (long) stack.getCount(), Long::sum);
		}
		return data.byName(counts);
	}

	/** Hypixel puts the id of every SkyBlock item into its custom data. */
	private static String skyblockId(ItemStack stack, int slot) {
		CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
		if (custom == null) return "";
		if (custom != seen[slot]) {
			seen[slot] = custom;
			ids[slot] = custom.copyTag().getStringOr("id", "");
		}
		return ids[slot];
	}
}
