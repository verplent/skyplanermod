package io.github.verplent.skyblockplanner.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.Map;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;

/**
 * The key that opens the planner. It can be changed in the planner's settings and in the game's controls.
 *
 * <p>Some mods take the key away from others while the game starts, for example OneConfig if its own menu has the same
 * one. That looks as if the user had removed it, so the planner also remembers the key itself.
 */
final class OpenKey {
	/** No key has this code. */
	static final int NONE = Integer.MIN_VALUE;
	private static final String CHOSEN = "openKey";
	private static final String REMOVED = "withoutKey";

	private static KeyMapping mapping;
	private static boolean choosing;
	/** The key went down while playing, since the last tick. */
	private static boolean tapped;
	private static boolean wasDown;
	private static boolean wasPlaying;
	/** The key when the controls were open in the last tick, or null. */
	private static InputConstants.Key inControls;

	private OpenKey() {
	}

	static void register(KeyMapping.Category category) {
		mapping = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.skyblock-planner.toggle", InputConstants.Type.KEYBOARD, InputConstants.KEY_RSHIFT, category));
	}

	// ---- Which key it is ----

	/** Unknown if the user wants none. */
	private static InputConstants.Key key() {
		if (!mapping.isUnbound()) return KeyMappingHelper.getBoundKeyOf(mapping);
		if (Boolean.TRUE.equals(PlannerClient.app().settings().get(REMOVED, Boolean.class))) return InputConstants.UNKNOWN;
		String chosen = PlannerClient.app().settings().get(CHOSEN, String.class);
		if (chosen == null) return mapping.getDefaultKey();
		try {
			return InputConstants.getKey(chosen);
		} catch (IllegalArgumentException e) {
			return mapping.getDefaultKey();
		}
	}

	private static void remember(InputConstants.Key key) {
		PlannerClient.app().save(REMOVED, key.equals(InputConstants.UNKNOWN));
		if (!key.equals(InputConstants.UNKNOWN)) PlannerClient.app().save(CHOSEN, key.getName());
	}

	private static void set(InputConstants.Key key) {
		mapping.setKey(key);
		KeyMapping.resetMapping();
		Minecraft.getInstance().options.save();
		remember(key);
	}

	// ---- The planner's settings ----

	/** What js/open-key.js of the planner shows. */
	static Map<String, Object> state() {
		InputConstants.Key key = key();
		String name = key.equals(InputConstants.UNKNOWN) ? "None" : key.getDisplayName().getString();
		return Map.of("name", name, "choosing", choosing, "isDefault", key.equals(mapping.getDefaultKey()));
	}

	static void choose() {
		choosing = !choosing && Minecraft.getInstance().gui.screen() instanceof PlannerScreen;
		PlannerClient.app().showOpenKey();
	}

	static void reset() {
		choosing = false;
		set(mapping.getDefaultKey());
		PlannerClient.app().showOpenKey();
	}

	static boolean isChoosing() {
		return choosing;
	}

	/** @param key the key that was pressed while choosing one, or null to keep the old one */
	static void chosen(InputConstants.Key key) {
		if (!choosing) return;
		choosing = false;
		if (key != null) set(key);
		PlannerClient.app().showOpenKey();
	}

	// ---- Opening the planner ----

	/**
	 * Other mods can open their own menu with the same key, or keep the game from hearing about it. So this also looks
	 * at the key itself, and the planner then opens in place of the other menu. Called once every tick.
	 */
	static boolean pressed(Minecraft client) {
		InputConstants.Key bound = KeyMappingHelper.getBoundKeyOf(mapping);
		boolean controls = client.gui.screen() instanceof KeyBindsScreen;
		if (controls && inControls != null && !bound.equals(inControls)) {
			remember(bound);
			PlannerClient.app().showOpenKey();
		}
		inControls = controls ? bound : null;

		boolean pressed = tapped;
		tapped = false;
		while (mapping.consumeClick()) pressed = true;
		InputConstants.Key key = key();
		boolean down = isOnKeyboard(key) && InputConstants.isKeyDown(key.getValue());
		pressed |= down && !wasDown && wasPlaying;
		wasDown = down;
		return pressed && !(client.gui.screen() instanceof PlannerScreen);
	}

	static void endTick(Minecraft client) {
		wasPlaying = client.gui.screen() == null;
	}

	/** The code of the key if it is down right now, or NONE. */
	static int held() {
		InputConstants.Key key = key();
		return isOnKeyboard(key) && InputConstants.isKeyDown(key.getValue()) ? key.getValue() : NONE;
	}

	/** Called for every key that goes down. */
	static void keyDown(int code) {
		if (mapping == null || Minecraft.getInstance().gui.screen() != null) return;
		InputConstants.Key key = key();
		if (isOnKeyboard(key) && key.getValue() == code) tapped = true;
	}

	private static boolean isOnKeyboard(InputConstants.Key key) {
		return key.getType() == InputConstants.Type.KEYBOARD && !key.equals(InputConstants.UNKNOWN);
	}
}
