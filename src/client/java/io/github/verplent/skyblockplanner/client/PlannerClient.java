package io.github.verplent.skyblockplanner.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import io.github.verplent.skyblockplanner.PlannerData;
import java.io.IOException;
import java.io.UncheckedIOException;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

public final class PlannerClient implements ClientModInitializer {
	private static final String ID = "skyblock-planner";
	private static PlannerData data;
	private static PlannerApp app;

	private KeyMapping key;
	private boolean wasDown;
	private boolean wasPlaying;
	/** The search text to open the planner with on the next tick, or null. */
	private String open;

	@Override
	public void onInitializeClient() {
		data = PlannerData.load();
		try {
			app = new PlannerApp(FabricLoader.getInstance().getConfigDir().resolve(ID));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		ClientLifecycleEvents.CLIENT_STARTED.register(client -> app.start());
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> app.stop());

		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ID, "main"));
		key = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.skyblock-planner.toggle", InputConstants.Type.KEYBOARD, InputConstants.KEY_RSHIFT, category));

		// The chat closes after a command and would close the planner with it, so it opens a tick later.
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registries) -> {
			for (String name : new String[] {"sp", "skyplanner"}) {
				dispatcher.register(LiteralArgumentBuilder.<FabricClientCommandSource>literal(name)
						.executes(context -> openNextTick(""))
						.then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("item", StringArgumentType.greedyString())
								.executes(context -> openNextTick(StringArgumentType.getString(context, "item")))));
			}
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (keyPressed(client)) open = "";
			if (open != null) {
				client.gui.setScreen(new PlannerScreen(app));
				app.search(open);
				open = null;
			}
			wasPlaying = client.gui.screen() == null;
		});

		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "pins"), new PinHud(data, app)::draw);
	}

	/**
	 * Other mods can open their own menu with the same key, or keep the game from hearing about it. So this also looks
	 * at the key itself, and the planner then opens in place of the other menu.
	 */
	private boolean keyPressed(Minecraft client) {
		boolean pressed = false;
		while (key.consumeClick()) pressed = true;
		InputConstants.Key bound = KeyMappingHelper.getBoundKeyOf(key);
		boolean down = !key.isUnbound() && bound.getType() == InputConstants.Type.KEYBOARD && InputConstants.isKeyDown(bound.getValue());
		pressed |= down && !wasDown && wasPlaying;
		wasDown = down;
		return pressed && !(client.gui.screen() instanceof PlannerScreen);
	}

	private int openNextTick(String search) {
		open = search;
		return 1;
	}

	public static PlannerData data() {
		return data;
	}

	public static PlannerApp app() {
		return app;
	}
}
