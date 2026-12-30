package io.github.verplent.skyblockplanner.client;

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
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public final class PlannerClient implements ClientModInitializer {
	private static final String ID = "skyblock-planner";
	private static PlannerData data;
	private static PlannerApp app;
	private static PinHud hud;

	/** The search text to open the planner with on the next tick, or null. */
	private String open;
	private boolean openOverlays;

	@Override
	public void onInitializeClient() {
		data = PlannerData.load();
		try {
			app = new PlannerApp(FabricLoader.getInstance().getConfigDir().resolve(ID));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		hud = new PinHud(data, app);
		ClientLifecycleEvents.CLIENT_STARTED.register(client -> app.start());
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> app.stop());

		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ID, "main"));
		OpenKey.register(category);

		// The chat closes after a command and would close the planner with it, so it opens a tick later.
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registries) -> {
			for (String name : new String[] {"sp", "skyplanner"}) {
				dispatcher.register(LiteralArgumentBuilder.<FabricClientCommandSource>literal(name)
						.executes(context -> openNextTick(""))
						.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("overlays").executes(context -> {
							openOverlays = true;
							return 1;
						}))
						.then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("item", StringArgumentType.greedyString())
								.executes(context -> openNextTick(StringArgumentType.getString(context, "item")))));
			}
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			app.tick();
			if (openOverlays) {
				client.gui.setScreen(new OverlayScreen(app, hud, false));
				openOverlays = false;
			}
			if (OpenKey.pressed(client)) open = "";
			if (open != null) {
				// The screen takes the search when it is made.
				app.search(open);
				client.gui.setScreen(new PlannerScreen(app));
				open = null;
			}
			OpenKey.endTick(client);
		});

		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "pins"), hud::draw);
	}

	/** Called for every key that goes down. */
	public static void keyDown(int code) {
		OpenKey.keyDown(code);
	}

	private int openNextTick(String search) {
		open = search;
		return 1;
	}

	public static PlannerData data() {
		return data;
	}

	static PinHud hud() {
		return hud;
	}

	public static PlannerApp app() {
		return app;
	}
}
