package io.github.verplent.skyblockplanner.client;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import io.github.verplent.skyblockplanner.CaseLoot;
import io.github.verplent.skyblockplanner.Guides;
import io.github.verplent.skyblockplanner.Hotm;
import io.github.verplent.skyblockplanner.Library;
import io.github.verplent.skyblockplanner.Market;
import io.github.verplent.skyblockplanner.LoaderSwap;
import io.github.verplent.skyblockplanner.PlannerData;
import io.github.verplent.skyblockplanner.PlayerData;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

public final class PlannerClient implements ClientModInitializer {
	private static final String ID = "skyblock-planner";
	/** The test of the new loader has its own release. */
	private static final String LOADER_RELEASE = System.getProperty("skyblock-planner.loader-release");
	private static PlannerData data;
	private static Library library;
	private static Market market;
	private static Hotm hotm;
	private static PlayerData playerData;
	private static Guides guides;
	private static io.github.verplent.skyblockplanner.Trails trails;
	private static io.github.verplent.skyblockplanner.Pages pages;
	private static Players players;
	private static PlannerApp app;
	private static PinHud hud;
	private static Cases cases;

	/** The search text to open the planner with on the next tick, or null. */
	private String open;
	private boolean openOverlays;

	@Override
	public void onInitializeClient() {
		data = PlannerData.load();
		library = Library.load();
		market = Market.load(library);
		hotm = Hotm.load();
		playerData = PlayerData.load();
		guides = Guides.load();
		trails = io.github.verplent.skyblockplanner.Trails.load();
		pages = io.github.verplent.skyblockplanner.Pages.load();
		players = new Players();
		try {
			app = new PlannerApp(FabricLoader.getInstance().getConfigDir().resolve(ID));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		hud = new PinHud(data, app);
		cases = new Cases(app);
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> cases.menu(client, screen));
		ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> cases.hideContents(stack, lines));
		FabricLoader.getInstance().getModContainer("skyblock-planner-loader").ifPresent(PlannerClient::replaceOldLoader);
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
						.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("debug").executes(context -> {
							Debug.toggle();
							return 1;
						}))
						.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("case")
								.executes(context -> openCase("nucleus"))
								.then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("from", StringArgumentType.word())
										.suggests((context, builder) -> {
											for (CaseLoot.Kind kind : CaseLoot.Kind.values()) if (kind.key.startsWith(builder.getRemainingLowerCase())) builder.suggest(kind.key);
											return builder.buildFuture();
										})
										.executes(context -> openCase(StringArgumentType.getString(context, "from")))))
						.then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("item", StringArgumentType.greedyString())
								.executes(context -> openNextTick(StringArgumentType.getString(context, "item")))));
			}
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			app.tick();
			cases.tick(client);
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

	/** Shows a case opening with made-up loot. Returns 0 if there is none of that name. */
	private static int openCase(String from) {
		CaseLoot.Kind kind = CaseLoot.Kind.of(from);
		if (kind != null) cases.example(kind);
		return kind == null ? 0 : 1;
	}

	/** Null until the mod has started. */
	public static Cases cases() {
		return cases;
	}

	/** Called for Escape. Returns whether it only skipped a case opening. */
	public static boolean skipCase() {
		if (cases == null || !cases.skip()) return false;
		// Held a bit longer, it would open the pause menu.
		closedWithEscape = true;
		return true;
	}

	private static boolean closedWithEscape;

	/** One of the mod's screens closes while Escape is down. */
	static void closedWithEscape() {
		closedWithEscape = true;
	}

	/** Whether Escape is still held from closing one of the mod's screens. The game would open its pause menu for that. */
	public static boolean holdsEscape() {
		return closedWithEscape && Minecraft.getInstance().gui.screen() == null;
	}

	/** Called for every key that goes down. */
	public static void keyDown(int code) {
		closedWithEscape = false;
		OpenKey.keyDown(code);
	}

	private int openNextTick(String search) {
		open = search;
		return 1;
	}

	public static PlannerData data() {
		return data;
	}

	public static Market market() {
		return market;
	}

	public static Library library() {
		return library;
	}

	static Hotm hotm() {
		return hotm;
	}

	static Guides guides() {
		return guides;
	}

	static io.github.verplent.skyblockplanner.Trails trails() {
		return trails;
	}

	static io.github.verplent.skyblockplanner.Pages pages() {
		return pages;
	}

	static PlayerData playerData() {
		return playerData;
	}

	/** Loads players for the Player inspector, and keeps them while the game runs. */
	static Players players() {
		return players;
	}

	static PinHud hud() {
		return hud;
	}

	public static PlannerApp app() {
		return app;
	}

	/** Loaders from before the one that asks GitHub stop getting updates once releases drop their build-….properties. */
	private static void replaceOldLoader(ModContainer loader) {
		if (loader.getMetadata().containsCustomValue("skyblock-planner:loader")) return;
		List<Path> paths = loader.getOrigin().getKind() == ModOrigin.Kind.PATH ? loader.getOrigin().getPaths() : List.of();
		if (paths.size() != 1 || !LoaderSwap.inModsFolder(paths.getFirst(), FabricLoader.getInstance().getGameDir().resolve("mods"))) return;
		Path old = paths.getFirst();
		URI release = LOADER_RELEASE != null ? URI.create(LOADER_RELEASE) : LoaderSwap.LATEST;
		Thread download = Thread.startVirtualThread(() -> {
			try {
				LoaderSwap.Download found = LoaderSwap.download(old, release);
				// Fabric reads the old jar until the game is up, so the jars are swapped when it closes.
				Runtime.getRuntime().addShutdownHook(new Thread(() -> {
					try {
						LoaderSwap.swap(found);
						PlannerApp.LOGGER.info("Replaced the old loader {} with {}, which gets its updates like the loader of Stray", old.getFileName(), found.target().getFileName());
					} catch (IOException | RuntimeException e) {
						PlannerApp.LOGGER.warn("Could not replace the old loader {}. The next start tries again", old.getFileName(), e);
					}
				}, "SkyBlock Planner loader swap"));
			} catch (IOException | RuntimeException e) {
				PlannerApp.LOGGER.warn("Could not download the new loader in place of {}. The next start tries again", old.getFileName(), e);
			}
		});
		download.setName("SkyBlock Planner loader download");
	}
}
