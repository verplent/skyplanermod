package io.github.verplent.skyblockplanner.client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.verplent.skyblockplanner.Library;
import io.github.verplent.skyblockplanner.PlannerData;
import io.github.verplent.skyblockplanner.SharedProgress;
import java.awt.Rectangle;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
//? if >=26.3
import org.lwjgl.sdl.SDLKeyboard;

/** Uses the planner in the real game, in a world of its own. */
public final class PlannerGameTest implements FabricClientGameTest {
	/** The menu of another mod that uses the same key. */
	private static final class OtherMenu extends Screen {
		OtherMenu() {
			super(Component.literal("Other menu"));
		}
	}

	private ClientGameTestContext context;
	private boolean otherMod;
	/** The searches that the server got. Hypixel has these commands, the game itself doesn't. */
	private final List<String> searches = java.util.Collections.synchronizedList(new ArrayList<>());

	@Override
	public void runTest(ClientGameTestContext context) {
		this.context = context;
		CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> {
			for (String name : new String[] {"bz", "ahs"}) {
				dispatcher.register(Commands.literal(name).then(Commands.argument("item", StringArgumentType.greedyString()).executes(command -> {
					searches.add(command.getInput());
					return 1;
				})));
			}
		});
		ClientTickEvents.START_CLIENT_TICK.register(client -> {
			if (otherMod && client.gui.screen() == null && InputConstants.isKeyDown(InputConstants.KEY_RSHIFT)) client.gui.setScreen(new OtherMenu());
		});
		// GitHub's machines draw the game on the processor. The planner covers the world, so as little of it as possible
		// is loaded and drawn: the game kept falling seconds behind with the usual 12 chunks.
		context.runOnClient(client -> {
			client.options.renderDistance().set(2);
			client.options.simulationDistance().set(5);
		});
		try (var world = context.worldBuilder().create()) {
			world.getServer().runCommand("give @a diamond[custom_data={id:\"ENCHANTED_DIAMOND\"}] 64");
			context.waitFor(client -> !client.player.getInventory().isEmpty());
			Map<String, Long> carried = context.computeOnClient(client -> Inventory.count(PlannerClient.data()));
			check(carried.equals(Map.of("Enchanted Diamond", 64L)), "Counted " + carried);
			context.getInput().resizeWindow(1920, 1080);
			loadedByTheLoader();
			if (System.getenv("SKYBLOCK_PLANNER_FRAMES") != null) {
				FrameTimes.run(context);
				return;
			}

			if (System.getenv("SKYBLOCK_PLANNER_ANIMATIONS") != null) {
				animations();
				cases(world.getServer());
				return;
			}
			// The other parts click where something is as soon as it is there.
			context.runOnClient(client -> app().animations(false));

			// Nothing to download or start: the planner is there at once.
			press(InputConstants.KEY_RSHIFT);
			context.waitForScreen(PlannerScreen.class);
			// The new diamonds unlock recipes, and the pop-ups about that would cover the planner.
			context.runOnClient(client -> client.gui.toastManager().clear());
			settle();
			check(screen().page() == PlannerScreen.Page.EXTRA && "home".equals(screen().extra()), "The planner does not open on the Overview");
			shot("opened");
			clickPlanner("nav:library");
			settle();
			shot("library");
			getsLetters();

			// Without the planner's font, the game falls back to its own and only writes that to the log.
			int width = context.computeOnClient(client -> client.font.width(Component.literal("SkyBlock").withStyle(
					Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("skyblock-planner", "bold_42"))))));
			check(width > 150, "The planner's font was not loaded");

			int items = context.computeOnClient(client -> PlannerClient.library().find("", "", "").size());
			check(items > 9000 && screen().results().size() == items, "The library shows " + screen().results().size() + " of " + items + " items");
			timed("fewShapes", this::fewShapes);
			timed("mouseIsWhereItLooks", this::mouseIsWhereItLooks);
			timed("everyPageOpens", this::everyPageOpens);
			timed("everyItemOpens", this::everyItemOpens);
			timed("filters", this::filters);
			timed("search", this::search);
			timed("itemPage", this::itemPage);
			timed("market", this::market);
			timed("pinned", this::pinned);
			timed("hotmCalculator", this::hotmCalculator);
			timed("playerInspector", this::playerInspector);
			timed("guidePages", this::guidePages);
			timed("trailPages", this::trailPages);
			timed("dyeAndCalculator", this::dyeAndCalculator);
			timed("miningMenu", this::miningMenu);
			timed("recipeMenu", this::recipeMenu);
			timed("extraPages", this::extraPages);
			timed("petPages", this::petPages);
			timed("scrolling", this::scrolling);
			timed("timerAndPopups", this::timerAndPopups);
			timed("sizes", this::sizes);
			timed("choosesTheKey", this::choosesTheKey);
			timed("sharesWithTheApp", this::sharesWithTheApp);
			timed("close", this::close);
			settle();
			shot("playing");
			timed("overlays", this::overlays);
			timed("openings", this::openings);
			timed("animations", this::animations);
			timed("cases", () -> cases(world.getServer()));
		}
	}

	/**
	 * The game compares everything that is drawn with everything else, so what a page costs grows much faster than the
	 * number of its shapes: with a thousand, the library alone took 5 ms of every frame.
	 */
	private void fewShapes() {
		FrameTimes.Cost library = FrameTimes.measure(context, 5, 5, graphics -> screen().extractRenderState(graphics, 0, 0, 0));
		check(library.texts() > 100, "The library was not measured: " + library);
		check(library.elements() < 250, "The library has too many shapes: " + library);
	}

	/** Runs a part of the test and logs how long it took, to see what makes a run slow. */
	private void timed(String name, Runnable part) {
		long start = System.nanoTime();
		part.run();
		System.out.println("[Planner test] " + name + " took " + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) / 1000.0 + " s; so far reveal "
				+ TimeUnit.NANOSECONDS.toSeconds(revealNanos) + " s, screenshots " + TimeUnit.NANOSECONDS.toSeconds(shotNanos) + " s, settle " + TimeUnit.NANOSECONDS.toSeconds(settleNanos) + " s");
	}

	/** Only gradlew runLoaderGameTest has the loader and a newer build for it. */
	private void loadedByTheLoader() {
		String expected = System.getProperty("skyblock-planner.expected");
		if (expected == null) return;
		String version = FabricLoader.getInstance().getModContainer("skyblock-planner").orElseThrow().getMetadata().getVersion().getFriendlyString();
		check(version.equals(expected), "The loader took version " + version);
		check(!Files.exists(FabricLoader.getInstance().getConfigDir().resolve("skyblock-planner/builds/starting")), "The loader does not know that the game started");
		check(FabricLoader.getInstance().getModContainer("mcef-modern").isEmpty(), "The browser is still part of the mod");
	}

	/** Clicks the side menu in many sizes of the window and of the game's GUI. */
	private void mouseIsWhereItLooks() {
		int[][] sizes = {{2560, 1440}, {2540, 1389}, {1366, 768}, {854, 480}, {1920, 1080}};
		int[] guiScales = {3, 3, 2, 0, 0};
		for (int i = 0; i < sizes.length; i++) {
			int guiScale = guiScales[i];
			context.getInput().resizeWindow(sizes[i][0], sizes[i][1]);
			context.runOnClient(client -> {
				client.options.guiScale().set(guiScale);
				client.resizeGui();
			});
			context.waitTicks(3);
			String place = sizes[i][0] + "x" + sizes[i][1] + ", GUI scale " + guiScale;
			clickPlanner("nav:settings");
			check(screen().page() == PlannerScreen.Page.SETTINGS, "The click on Settings missed at " + place);
			clickPlanner("nav:library");
			check(screen().page() == PlannerScreen.Page.LIBRARY, "The click on the library missed at " + place);
		}
		shot("library-1080");
	}

	private void everyPageOpens() {
		for (String page : List.of("pinned", "player", "hotm", "settings", "library")) {
			clickPlanner("nav:" + page);
			settle();
			shot("page-" + page);
		}
	}

	/** The pages of the skills, bosses and areas, with their planners, checklists and tables. */
	private void extraPages() {
		// The Overview: skills, pins, the to-do list and the election.
		context.runOnClient(client -> screen().extraPage.saved().tasks.clear());
		clickPlanner("nav:home");
		check(context.computeOnClient(client -> screen().controlNames().contains("~guide:MINING")), "The Overview has no skills");
		clickPlanner("text:task");
		context.getInput().typeChars("Buy a drill");
		press(InputConstants.KEY_RETURN);
		context.getInput().typeChars("Max HOTM");
		press(InputConstants.KEY_RETURN);
		check(context.computeOnClient(client -> screen().extraPage.saved().tasks.size() == 2 && screen().extraPage.saved().tasks.get(1).text.equals("Max HOTM")),
				"The tasks were not added: " + context.computeOnClient(client -> screen().extraPage.saved().tasks.stream().map(t -> t.text).toList()));
		clickPlanner("task:check:0");
		clickPlanner("task:down:0");
		check(context.computeOnClient(client -> screen().extraPage.saved().tasks.get(1).text.equals("Buy a drill") && screen().extraPage.saved().tasks.get(1).done),
				"The task did not move down");
		clickPlanner("task:remove:1");
		clickPlanner("task:undo");
		check(context.computeOnClient(client -> screen().extraPage.saved().tasks.size()) == 2, "The task did not come back");
		for (int i = 0; i < 20 && context.computeOnClient(client -> Election.state() == null); i++) context.waitTicks(10);
		settle();
		shot("overview");
		for (String mayor : List.of("Aatrox", "Barry", "Cole", "Dante", "Derpy", "Diana", "Diaz", "Finnegan", "Foxy", "Jerry", "Marina", "Paul", "Scorpius", "Seraphine")) {
			check(ExtraPage.headIcon(PlannerClient.library(), mayor) >= 0, mayor + " has no head");
		}
		context.runOnClient(client -> screen().extraPage.saved().tasks.clear());
		clickPlanner("nav:calendar");
		check(context.computeOnClient(client -> screen().page() == PlannerScreen.Page.TRAIL && "calendar".equals(screen().trail())), "The calendar did not open");

		// The Nucleus Calculator gives the desktop's numbers.
		clickPlanner("nav:nucleus");
		check(screen().page() == PlannerScreen.Page.EXTRA && "nucleus".equals(context.computeOnClient(client -> screen().extra())), "The calculator did not open");
		context.runOnClient(client -> {
			ExtraPage.Saved saved = screen().extraPage.saved();
			saved.item = "Divan Fragment";
			saved.quantity = 24;
			saved.blessing = false;
			saved.roller = false;
			saved.mole = 0;
			saved.bonus = 0;
		});
		clickPlanner("check:nucleus:blessing");
		check(context.computeOnClient(client -> screen().extraPage.saved().blessing), "Miner's Blessing was not ticked");
		clickPlanner("check:nucleus:blessing");
		check(context.computeOnClient(client -> PlannerClient.library().navIcon("Nucleus Calculator")) >= 0, "The calculator has no icon");
		settle();
		shot("nucleus");

		// Kat lists the pets, and a pet opens its stats.
		clickPlanner("nav:kat");
		String pet = context.computeOnClient(client -> PlannerClient.pages().pets().getFirst().name());
		clickPlanner("pet:" + pet);
		settle();
		shot("kat");
		clickPlanner("text:kat");
		context.getInput().typeChars("scatha");
		press(InputConstants.KEY_RETURN);
		check(context.computeOnClient(client -> screen().controlNames().contains("~pet:Scatha")), "The search did not find Scatha: " + screen().controlNames());
		clickPlanner("text:kat");
		for (int i = 0; i < 6; i++) press(InputConstants.KEY_BACKSPACE);
		press(InputConstants.KEY_RETURN);

		// The museum counts what is ticked.
		clickPlanner("nav:museum");
		String first = context.computeOnClient(client -> PlannerClient.pages().donations().getFirst().key());
		reveal("~donated:" + first);
		clickPlanner("donated:" + first);
		check(Boolean.TRUE.equals(context.computeOnClient(client -> screen().extraPage.saved().museum.get(first))), "The donation was not ticked");
		clickPlanner("museum:category:MINING");
		check("MINING".equals(context.computeOnClient(client -> screen().extraPage.saved().museumCategory)), "The category was not chosen");
		clickPlanner("museum:category:");
		settle();
		shot("museum");
		clickPlanner("donated:" + first);

		// An item's value can be tracked from its page, and the tracker shows it with Hypixel's prices.
		context.runOnClient(client -> {
			for (String id : java.util.List.copyOf(screen().app.values().tracked())) screen().app.values().toggle(id);
			screen().openEntry("MITHRIL_ORE");
		});
		clickPlanner("track");
		check(context.computeOnClient(client -> screen().app.values().isTracked("MITHRIL_ORE")), "Mithril was not tracked");
		clickPlanner("nav:values");
		check(context.computeOnClient(client -> screen().controlNames().contains("~untrack:MITHRIL_ORE")), "The tracker does not show Mithril");
		// Prices come from Hypixel, if it can be reached from here. The test does not need them.
		for (int i = 0; i < 30 && !context.computeOnClient(client -> screen().app.values().bazaarLoaded()); i++) context.waitTicks(20);
		// The alert's button moves up when the auctions are there, so they have to be done before it is clicked.
		for (int i = 0; i < 90 && !context.computeOnClient(client -> screen().app.values().auctionsLoaded() || screen().app.values().failed("auctions")); i++) context.waitTicks(20);
		settle();
		shot("values");
		clickPlanner("text:alert:MITHRIL_ORE");
		context.getInput().typeChars("2k");
		press(InputConstants.KEY_RETURN);
		if (context.computeOnClient(client -> screen().controlNames().contains("~alertset:MITHRIL_ORE"))) {
			clickPlanner("alertset:MITHRIL_ORE");
			check(context.computeOnClient(client -> screen().app.values().alert("MITHRIL_ORE") != null), "The alert was not set");
			clickPlanner("alertremove:MITHRIL_ORE");
		}
		clickPlanner("untrack:MITHRIL_ORE");
		check(!context.computeOnClient(client -> screen().app.values().isTracked("MITHRIL_ORE")), "Mithril is still tracked");
	}

	/** The page of a pet has what the Kat page has: her price for every rarity, and what each rarity does. */
	private void petPages() {
		context.runOnClient(client -> screen().openEntry("SCATHA;4"));
		settle();
		shot("pet-page");
		reveal("~entry:GEMSTONE_MIXTURE");
		press(InputConstants.KEY_END);
		settle();
		shot("pet-page-end");
		reveal("~entry:GEMSTONE_MIXTURE");
		clickPlanner("entry:GEMSTONE_MIXTURE");
		check("GEMSTONE_MIXTURE".equals(context.computeOnClient(client -> screen().entry())), "Kat's item did not open");
		settle();
		check(context.computeOnClient(client -> screen().controlNames().stream().noneMatch(name -> name.startsWith("~entry:"))), "An item that is no pet has Kat's prices");
		context.runOnClient(client -> screen().openItem("Scatha Pet — Epic"));
		reveal("~entry:GEMSTONE_MIXTURE");
		press(InputConstants.KEY_END);
		settle();
		shot("pet-recipe");
	}

	private void dyeAndCalculator() {
		// The Dye Planner: pick a piece, dye it, turn the model.
		clickPlanner("nav:dye");
		check(screen().page() == PlannerScreen.Page.EXTRA && "dye".equals(context.computeOnClient(client -> screen().extra())), "The Dye Planner did not open");
		settle();
		context.waitTicks(20); // The pictures of the armor are drawn a few at a time.
		shot("dye-sets");
		clickPlanner("text:armor-search");
		context.getInput().typeChars("wise dragon");
		press(InputConstants.KEY_RETURN);
		clickPlanner("dye-set:Wise Dragon Armor");
		check(context.computeOnClient(client -> dyes().slots().stream().allMatch(slot -> slot.id.startsWith("WISE_DRAGON_"))), "The armor set was not put on");
		settle();
		shot("dye-armor");
		clickPlanner("dye-tab:skins");
		settle();
		context.waitTicks(20);
		shot("dye-skins");
		reveal("~dye-skin:SHADOW_ASSASSIN_HOT_HEAD");
		clickPlanner("dye-skin:SHADOW_ASSASSIN_HOT_HEAD");
		check(context.computeOnClient(client -> dyes().slots().getFirst().id.equals("SHADOW_ASSASSIN_HELMET") && dyes().slots().getFirst().skin.equals("SHADOW_ASSASSIN_HOT_HEAD")),
				"The skin did not bring its helmet");
		reveal("~dye-skin:WISE_BABY");
		clickPlanner("dye-skin:WISE_BABY");
		check(context.computeOnClient(client -> dyes().slots().getFirst().id.equals("WISE_DRAGON_HELMET") && dyes().slots().getFirst().skin.equals("WISE_BABY")), "The Baby Skin is not on");
		reveal("~dye-tab:dyes");
		clickPlanner("dye-tab:dyes");
		reveal("~dye:Sangria Dye");
		clickPlanner("dye:Sangria Dye");
		check(context.computeOnClient(client -> dyes().slots().getFirst().dye.isEmpty() && dyes().slots().subList(1, 4).stream().allMatch(slot -> slot.dye.equals("Sangria Dye"))),
				"The dye is not on everything but the head");
		reveal("~dye-slot:1");
		clickPlanner("dye-slot:1");
		check(context.computeOnClient(client -> dyes().selected()) == 1, "The chestplate was not selected");
		reveal("~dye:Aquamarine Dye");
		clickPlanner("dye:Aquamarine Dye");
		check(context.computeOnClient(client -> dyes().slots().get(1).dye.equals("Aquamarine Dye") && dyes().slots().get(2).dye.equals("Sangria Dye")), "The dye was not only on the chestplate");
		reveal("~dye-stage");
		int[] stage = middleOf("dye-stage");
		double before = context.computeOnClient(client -> dyes().yaw());
		context.getInput().setCursorPos(stage[0], stage[1]);
		context.waitTicks(2);
		context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
		context.getInput().setCursorPos(stage[0] + 120, stage[1]);
		context.waitTicks(2);
		context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
		check(context.computeOnClient(client -> dyes().yaw()) > before + 20, "Dragging did not turn the model");
		settle();
		shot("dye");
		reveal("~dye-front");
		clickPlanner("dye-front");
		check(context.computeOnClient(client -> dyes().yaw()) == 0, "Front did not turn the model back");
		settle();
		int boots = context.computeOnClient(client -> dyes().stageColor(0.45, 0.88));
		check((boots >> 16 & 255) > 90 && (boots >> 8 & 255) < 40 && (boots & 255) < 40, "The boots are not red: " + Integer.toHexString(boots));
		shot("dye-front");
		reveal("~dye-reset");
		clickPlanner("dye-reset");
		check(context.computeOnClient(client -> dyes().slots().stream().allMatch(slot -> slot.id.isEmpty() && slot.dye.isEmpty())), "Something is still on");

		// The calculator in the search.
		context.runOnClient(client -> screen().setQuery(""));
		clickPlanner("search");
		context.getInput().typeChars("64 * 1.5k");
		context.waitTicks(3);
		check(Double.valueOf(96_000).equals(context.computeOnClient(client -> screen().calculation())), "The search did not calculate");
		settle();
		shot("calculator");
		press(InputConstants.KEY_RETURN);
		check("96000".equals(context.computeOnClient(client -> screen().query())), "Enter did not put the result in the search");
		check("96000".equals(context.computeOnClient(client -> client.keyboardHandler.getClipboard())), "Enter did not copy the result");
		context.runOnClient(client -> screen().setQuery(""));
		check(context.computeOnClient(client -> screen().calculation()) == null, "An empty search still calculates");
	}

	/** One click on Mining shows its pages, another one hides them. */
	private void miningMenu() {
		if (context.computeOnClient(client -> screen().miningOpen())) clickPlanner("nav:mining");
		settle();
		check(!screen().controlNames().contains("nav:hotm"), "The closed Mining group still shows its pages");
		shot("menu-mining-closed");
		clickPlanner("nav:mining");
		shot("menu-mining-opening");
		settle();
		shot("menu-mining-open");
		check(screen().controlNames().containsAll(List.of("nav:hotm", "nav:nucleus", "nav:recipes", "nav:trail:speed")), "The Mining group did not open: " + screen().controlNames());
	}

	private void recipeMenu() {
		clickPlanner("nav:recipes");
		clickPlanner("nav:recipes:Mining Pets");
		clickPlanner("nav:recipe:Rock Pet — Rare");
		check(screen().page() == PlannerScreen.Page.ITEM, "The pet's recipe did not open");
		check(screen().controlNames().contains("~slot:0"), "The pet's recipe has no parts: " + screen().controlNames());
		settle();
		shot("recipe-pet");
		clickPlanner("nav:recipes:Planning");
		clickPlanner("nav:recipe:Ironman Mining Setup");
		settle();
		shot("recipe-project");
		clickPlanner("nav:recipes:Planning");
		clickPlanner("nav:recipes:Mining Pets");
		clickPlanner("nav:recipes");
	}

	private DyePage dyes() {
		return screen().extraPage.dyePage();
	}

	private void trailPages() {
		List<String> menu = context.computeOnClient(client -> screen().trailPage.menu());
		check(menu.size() == 15, "There are " + menu.size() + " trail pages");
		for (String key : menu) {
			clickPlanner(key.equals("calendar") ? "nav:calendar" : "nav:trail:" + key);
			check(screen().page() == PlannerScreen.Page.TRAIL && key.equals(context.computeOnClient(client -> screen().trail())), key + " did not open");
		}

		// A trail counts what is filled in, for the gear picked.
		clickPlanner("nav:trail:speed");
		settle();
		shot("trail-speed");
		reveal("~fold:trail:speed:Heart of the Mountain");
		clickPlanner("fold:trail:speed:Heart of the Mountain");
		reveal("~number:trail:Mining Speed");
		clickPlanner("number:trail:Mining Speed");
		context.getInput().typeChars("30");
		press(InputConstants.KEY_RETURN);
		check(context.computeOnClient(client -> screen().trailPage.saved().have.get("Mining Speed")) == 30, "The perk level was not kept");
		settle();
		shot("trail-speed-hotm");
		reveal("~select:gear:speed:1");
		clickPlanner("select:gear:speed:1");
		revealChoice("~choice:Diamond Pickaxe");
		clickPlanner("choice:Diamond Pickaxe");
		check("Diamond Pickaxe".equals(context.computeOnClient(client -> screen().trailPage.saved().gear.get("speed")[1])), "The tool was not picked");
		reveal("~fold:trail:speed:Diamond Pickaxe · selected");
		clickPlanner("fold:trail:speed:Diamond Pickaxe · selected");
		reveal("~trailcheck:Diamond Pickaxe");
		clickPlanner("trailcheck:Diamond Pickaxe");
		check(context.computeOnClient(client -> screen().trailPage.saved().have.get("Diamond Pickaxe")) == 1, "The tool was not ticked");
		settle();
		shot("trail-speed-tool");
		// Further down, the progress stays at the top.
		context.getInput().setCursorPos(middleOf("~trailcheck:Diamond Pickaxe")[0] + 400, middleOf("~trailcheck:Diamond Pickaxe")[1]);
		for (int i = 0; i < 6; i++) context.getInput().scroll(-1);
		settle();
		shot("trail-speed-pinned");
		reveal("~link:Diamond Pickaxe");
		clickPlanner("link:Diamond Pickaxe");
		check(screen().page() != PlannerScreen.Page.TRAIL || !"speed".equals(context.computeOnClient(client -> screen().trail())), "The link did not open");
		settle();
		shot("trail-link");
		clickPlanner("back");

		clickPlanner("nav:trail:fortune");
		settle();
		shot("trail-fortune");
		clickPlanner("nav:trail:essence");
		settle();
		shot("trail-essence");

		// The accessories count Magical Power, the attributes their shards.
		clickPlanner("nav:trail:accessories");
		String first = context.computeOnClient(client -> PlannerClient.trails().accessories().getFirst().name());
		clickPlanner("trailcheck:" + first);
		check(context.computeOnClient(client -> PlannerClient.trails().magicalPower(key -> screen().trailPage.saved().have.getOrDefault(key, 0.0))) > 0,
				"The accessory did not count");
		settle();
		shot("trail-accessories");
		clickPlanner("nav:trail:hunting");
		settle();
		shot("trail-hunting");
		clickPlanner("nav:calendar");
		settle();
		shot("trail-calendar");

		// The mobs can be searched.
		clickPlanner("nav:trail:mobs");
		clickPlanner("mob:Miner Zombie");
		check("Miner Zombie".equals(context.computeOnClient(client -> screen().trailPage.saved().mob)), "The mob was not chosen");
		settle();
		shot("trail-mob");
		clickPlanner("text:mobs");
		context.getInput().typeChars("glacite");
		press(InputConstants.KEY_RETURN);
		check("glacite".equals(context.computeOnClient(client -> screen().trailPage.saved().query)), "The search was not kept");
		settle();
		shot("trail-mob-search");
		clickPlanner("text:mobs");
		for (int i = 0; i < 7; i++) press(InputConstants.KEY_BACKSPACE);
		press(InputConstants.KEY_RETURN);

		// The Mining page's shortcuts open them.
		clickPlanner("nav:guide:MINING");
		reveal("~quick:speed");
		clickPlanner("quick:speed");
		check(screen().page() == PlannerScreen.Page.TRAIL && "speed".equals(context.computeOnClient(client -> screen().trail())), "The shortcut did not open the trail");
	}

	/** Scrolls an open dropdown's list with the mouse wheel until the choice can be seen. */
	private void revealChoice(String choice) {
		String any = context.computeOnClient(client -> screen().controlNames().stream().filter(n -> n.startsWith("~choice:")).findFirst().orElseThrow());
		int[] at = middleOf(any);
		context.getInput().setCursorPos(at[0], at[1]);
		for (int direction : new int[] {1, -1}) {
			for (int i = 0; i < 40 && !context.computeOnClient(client -> screen().controlNames().contains(choice)); i++) {
				context.getInput().scroll(direction);
				context.waitTicks(1);
			}
		}
	}

	private void guidePages() {
		List<String> pages = context.computeOnClient(client -> PlannerClient.guides().pages());
		check(pages.size() == 15, "There are " + pages.size() + " guide pages");
		for (String key : pages) {
			clickPlanner("nav:guide:" + key);
			check(screen().page() == PlannerScreen.Page.GUIDE && key.equals(context.computeOnClient(client -> screen().guide())), key + " did not open");
		}

		// The level planner keeps what is typed and counts the XP that is left.
		clickPlanner("nav:guide:FARMING");
		settle();
		shot("guide-farming");
		clickPlanner("number:lv:FARMING");
		context.getInput().typeChars("12");
		clickPlanner("number:rate:FARMING");
		context.getInput().typeChars("4");
		press(InputConstants.KEY_RETURN);
		GuidePage.Progress farming = context.computeOnClient(client -> screen().guidePage.saved().progress.get("FARMING"));
		check(farming.lv == 12 && farming.rate == 4 && farming.goal == 60, "The level planner did not keep the numbers: " + farming.lv + " " + farming.rate);
		reveal("~fold:levels:FARMING");
		clickPlanner("fold:levels:FARMING");
		settle();
		shot("guide-farming-levels");
		reveal("~fold:col:WHEAT");
		clickPlanner("fold:col:WHEAT");
		reveal("~number:collectionWHEAT");
		clickPlanner("number:collectionWHEAT");
		context.getInput().typeChars("120");
		press(InputConstants.KEY_RETURN);
		check(context.computeOnClient(client -> screen().guidePage.saved().counts.get("collectionWHEAT")) == 120, "The collection was not kept");
		settle();
		shot("guide-collection");

		// The Catacombs choose the class and count the floors.
		clickPlanner("nav:guide:CATACOMBS");
		reveal("~select:track:CATACOMBS");
		clickPlanner("select:track:CATACOMBS");
		settle();
		shot("guide-catacombs-tracks");
		clickPlanner("choice:Mage");
		check("Mage".equals(context.computeOnClient(client -> screen().guidePage.saved().choices.get("CATACOMBS"))), "The class was not chosen");
		reveal("~fold:floors:Normal");
		clickPlanner("fold:floors:Normal");
		reveal("~check:floorF7");
		clickPlanner("check:floorF7");
		check(context.computeOnClient(client -> screen().guidePage.saved().checks.get("floorF7")), "The floor was not ticked");
		settle();
		shot("guide-catacombs");

		// The Slayer planner counts bosses of the chosen tier.
		clickPlanner("nav:guide:SLAYER");
		settle();
		shot("guide-slayer");

		// The Rift has a checklist instead.
		clickPlanner("nav:guide:RIFT");
		String area = context.computeOnClient(client -> PlannerClient.guides().rift().keySet().iterator().next());
		String task = context.computeOnClient(client -> PlannerClient.guides().rift().get(area).getFirst().id());
		reveal("~fold:rift:" + area);
		clickPlanner("fold:rift:" + area);
		reveal("~check:rift" + task);
		clickPlanner("check:rift" + task);
		check(context.computeOnClient(client -> screen().guidePage.saved().checks.get("rift" + task)), "The Rift task was not ticked");
		settle();
		shot("guide-rift");

		// Hunting has the attribute shards, Mining the recipes and shortcuts, Data & credits every table.
		clickPlanner("nav:guide:HUNTING");
		reveal("~select:shard");
		clickPlanner("select:shard");
		clickPlanner("choice:3");
		check("3".equals(context.computeOnClient(client -> screen().guidePage.saved().choices.get("shard"))), "The shard was not chosen");
		settle();
		shot("guide-hunting");
		clickPlanner("nav:guide:MINING");
		settle();
		shot("guide-mining");
		reveal("~quick:hotm");
		clickPlanner("quick:hotm");
		check(screen().page() == PlannerScreen.Page.HOTM, "The HOTM shortcut did not open the calculator");
		clickPlanner("nav:guide:sources");
		reveal("~fold:credits:Garden");
		clickPlanner("fold:credits:Garden");
		settle();
		shot("guide-credits");
		clickPlanner("nav:library");
	}

	private Map<String, Integer> tree() {
		return context.computeOnClient(client -> new LinkedHashMap<>(screen().hotm.tree()));
	}

	/** Builds a tree on the HOTM page, as the desktop planner's calculator does, and uses a recommended build. */
	private void hotmCalculator() {
		clickPlanner("nav:hotm");
		check(screen().page() == PlannerScreen.Page.HOTM, "The HOTM Calculator did not open");
		check(tree().isEmpty(), "The first loadout is not empty: " + tree());
		settle();
		shot("hotm");

		// A click on a perk unlocks the way to it.
		reveal("~perk:Efficient Miner");
		clickPlanner("perk:Efficient Miner");
		Map<String, Integer> tree = tree();
		check(tree.size() == 3 && tree.containsKey("Mining Speed") && tree.containsKey("Efficient Miner"), "The path was not unlocked: " + tree);
		String message = context.computeOnClient(client -> screen().hotm.message());
		check(message.startsWith("Unlocked path: Mining Speed → "), "Wrong message: " + message);
		reveal("~plus");
		clickPlanner("plus");
		check(tree().get("Efficient Miner") == 2, "+ did not raise the level: " + tree());
		// The level can be typed in.
		clickPlanner("level");
		context.getInput().typeChars("50");
		press(InputConstants.KEY_RETURN);
		check(tree().get("Efficient Miner") == 50, "The typed level was not taken: " + tree());
		clickPlanner("max");
		check(tree().get("Efficient Miner") == 100, "Max did not work: " + tree());

		// The tooltip of a perk.
		int[] mole = middleOf("perk:Mole");
		context.getInput().setCursorPos(mole[0], mole[1]);
		settle();
		shot("hotm-tooltip");

		// A perk that connects others stays.
		String between = tree.keySet().stream().filter(name -> !name.equals("Mining Speed") && !name.equals("Efficient Miner")).findFirst().orElseThrow();
		clickPlanner("perk:" + between);
		clickPlanner("remove");
		check(tree().containsKey(between), "A connecting perk was removed");
		message = context.computeOnClient(client -> screen().hotm.message());
		check(message.startsWith("Remove dependent perks first"), "Wrong message: " + message);
		clickPlanner("perk:Efficient Miner");
		clickPlanner("remove");
		check(!tree().containsKey("Efficient Miner"), "Remove perk did not work: " + tree());

		// A recommended build goes into the open loadout, after a second click because the loadout is not empty.
		reveal("~fold:presets");
		clickPlanner("fold:presets");
		reveal("~preset-choose");
		clickPlanner("preset-choose");
		settle();
		shot("hotm-presets");
		clickPlanner("preset:mithril-powder");
		reveal("~preset-apply");
		clickPlanner("preset-apply");
		check(tree().size() == 2, "Apply did not ask first: " + tree());
		clickPlanner("preset-apply");
		Map<String, Integer> wanted = context.computeOnClient(client -> PlannerClient.hotm().presets().stream()
				.filter(preset -> preset.id().equals("mithril-powder")).findFirst().orElseThrow().levels());
		check(tree().equals(wanted), "The build was not applied: " + tree());
		settle();
		shot("hotm-applied");

		// Each loadout has its own tree, and they are saved.
		reveal("~loadout:2");
		clickPlanner("loadout:2");
		check(tree().isEmpty(), "Loadout 2 is not empty: " + tree());
		clickPlanner("loadout:1");
		check(tree().equals(wanted), "Loadout 1 was lost");
		String saved = context.computeOnClient(client -> new Gson().toJson(app().settings().get("hotm", JsonObject.class)));
		check(saved.contains("Mining Speed"), "The loadouts were not saved: " + saved);
	}

	private static final String PLAYER = "0123456789abcdef0123456789abcdef";

	/** Hypixel's answer for a made-up player with two profiles, so that the test needs no internet. */
	private static String profiles() {
		String member = """
				{"player_data":{"experience":{"SKILL_MINING":55172425,"SKILL_FARMING":1000000,"SKILL_COMBAT":250000,"SKILL_RUNECRAFTING":5000},
				  "death_count":12,"crafted_generators":["WHEAT_1","WHEAT_2"]},
				 "leveling":{"experience":25050},
				 "profile":{"first_join":1600000000000,"bank_account":2500000},
				 "currencies":{"coin_purse":5000000,"motes_purse":120,"essence":{"DIAMOND":{"current":500}}},
				 "slayer":{"slayer_bosses":{"zombie":{"xp":1500,"boss_kills_tier_0":10,"boss_kills_tier_1":4}}},
				 "dungeons":{"dungeon_types":{"catacombs":{"experience":500000,"tier_completions":{"0":3,"1":5,"total":8},"fastest_time_s":{"1":123456}}},
				  "player_classes":{"healer":{"experience":20000},"mage":{"experience":0}},"selected_dungeon_class":"healer","secrets":42},
				 "skill_tree":{"experience":{"mining":400000,"foraging":1000},"selected_skill_tree_slot":{"mining":1},
				  "nodes":{"mining":{"mining_speed":50,"toggle_mining_speed":true,"mining_fortune":10,"core_of_the_mountain":10,"old_perk":1},
				   "mining_2":{"mining_speed":10,"core_of_the_mountain":10},"mining_3":{"core_of_the_mountain":10}},
				  "mining_2":{"custom_name":"Gem build"}},
				 "mining_core":{"powder_mithril":1000,"powder_spent_mithril":50000},
				 "collection":{"WHEAT":5000,"COBBLESTONE":70000},
				 "attributes":{"stacks":{"nature_elemental":3}},
				 "fairy_soul":{"total_collected":200},
				 "accessory_bag_storage":{"highest_magical_power":850,"selected_power":"silky"},
				 "player_stats":{"kills":{"total":12345},"highest_critical_damage":2500000.5},
				 "inventory":{"inv_contents":{"type":0,"data":"%3$s"},"inv_armor":{"type":0,"data":"%4$s"},"sacks_counts":{"MITHRIL_ORE":5000}},
				 "forge":{"forge_processes":{"forge_1":{"1":{"type":"FORGING","id":"GOLDEN_PLATE","startTime":%5$d,"slot":1},
				  "2":{"type":"FORGING","id":"GOLDEN_PLATE","startTime":%6$d,"slot":2}}}},
				 "pets_data":{"pets":[{"type":"ENDERMAN","tier":"LEGENDARY","exp":0,"active":true,"heldItem":null,"candyUsed":0},
				  {"type":"BEE","tier":"RARE","exp":5000,"active":false}]}}""";
		return """
				{"success":true,"profiles":[
				 {"profile_id":"p1","cute_name":"Apple","selected":true,"banking":{"balance":1234567},"members":{"%1$s":%2$s}},
				 {"profile_id":"p2","cute_name":"Banana","selected":false,"game_mode":"ironman","members":{"%1$s":%2$s}}]}""".formatted(PLAYER, member.formatted(null, null, INVENTORY, ARMOR,
				// A Golden Plate, 6 hours in the forge, done 5 seconds after this answer.
				System.currentTimeMillis() - 21_600_000L + 5_000, System.currentTimeMillis()));
	}

	// An Aspect of the End with 10 potato books in the hotbar and 64 Enchanted Diamonds, as Hypixel packs them.
	private static final String INVENTORY = "H4sIAAAAAAAC/33OsU7DMBQF0OemiNQDFNQP8MDGUiYEE1Zs1ErUQWkQo2US00Rq4ih5leCL8h/5MhyhDgz0jk/3XR0KMANSUgC4mcCkzMmCwFnkDjUSCgGaHYXzvOyavfkOYapMZWEx9A+8a2yGzH0yLCyTdT6D6YtrbeiHArge+nthKrOzj2zos9u75dLf5/5v6PcJTyTbvseJAAqX8gtbwxHb8uOAtgtHA1zx7auMUh0/63QltVQigHnhUDcODTqdjT6/OLKP+dWHR/3TCb2RdVaYGm3ORGkq90dP4MI3vPNNRfFmE6v/lVJFK65SKbRYc98UcDI/LE88hGwBAAA=";
	// A Diamond Helmet, boots first.
	private static final String ARMOR = "H4sIAAAAAAAC/y2NTQrCMBgFX2rFNAtFvEBP4b40gQr92biXSKME0kbSr6An6j16MiO4mNUb3gggA7MCQBpJkNienRm2pZ9HYgIb0k+BXW+nl9MfjrTVg8FxXR7S6sGPfV4ZNxjKkNY+GB5PGE5xXhdXdk3TtXml6kZdIXBQbwq6IAr2PpOZ+K+GvbwUUZO3vwfgC+JRRhWWAAAA";
	private static final String PRICES = """
			{"ASPECT_OF_THE_END":250000,"HOT_POTATO_BOOK":80000,"ENCHANTED_DIAMOND":1500,"ESSENCE_DIAMOND":10,
			 "LVL_1_LEGENDARY_ENDERMAN":1000000,"LVL_100_LEGENDARY_ENDERMAN":30000000}""";
	/** Purse, bank and personal bank, the sword, the diamonds, the essence and the Enderman pet at level 1. */
	private static final double NETWORTH = 5_000_000 + 1_234_567 + 2_500_000 + 250_000 + 10 * 80_000 + 64 * 1500 + 500 * 10 + 1_000_000;

	private static CompletableFuture<Players.Answer> fakeWeb(String address) {
		Players.Answer answer;
		if (address.endsWith("/minecraft/testminer")) answer = new Players.Answer(200, "{\"id\":\"" + PLAYER + "\",\"name\":\"TestMiner\"}");
		else if (address.contains("sessionserver") && address.contains(PLAYER)) {
			answer = new Players.Answer(200, "{\"id\":\"" + PLAYER + "\",\"name\":\"TestMiner\",\"properties\":[]}");
		} else if (address.endsWith("/get/" + PLAYER)) answer = new Players.Answer(200, profiles());
		else if (address.endsWith("pricesV2.json")) answer = new Players.Answer(200, PRICES);
		else if (address.endsWith("/skyblock/items")) answer = new Players.Answer(200, "{\"success\":true,\"items\":[]}");
		else answer = new Players.Answer(404, "");
		return CompletableFuture.completedFuture(answer);
	}

	/** The desktop's "Your player": the sync, what it counts, the Forge, and its notification. */
	private void yourPlayer() {
		// No player of the game's own name, which may have been synced on start.
		context.runOnClient(client -> app().me().remove());
		clickPlanner("nav:settings");
		check(!context.computeOnClient(client -> app().me().saved()), "A player is saved before the test saved one");
		clickPlanner("text:me-name");
		// Outside the development environment the box starts with the name the game is played with.
		context.getInput().holdControl();
		press(InputConstants.KEY_A);
		context.getInput().releaseControl();
		context.getInput().typeChars("TestMiner");
		clickPlanner("me-save");
		waitFor("the sync", 20, client -> !app().me().busy());
		check(app().me().error() == null, "The sync failed: " + app().me().error());
		MyPlayer.Synced synced = context.computeOnClient(client -> app().me().current());
		check(synced != null && synced.profileName.equals("Apple"), "The profile was not synced");
		check(synced.stock.getOrDefault("MITHRIL_ORE", 0L) == 5000 && synced.stock.getOrDefault("ESSENCE_DIAMOND", 0L) == 500, "Sacks or essence missing: " + synced.stock);
		check(!synced.stock.containsKey("ASPECT_OF_THE_END"), "The carried inventory should be counted live, not from the profile");
		// What the skill pages and trails take from it.
		double[] mining = synced.levels.get("MINING");
		check(mining != null && mining[0] > 0, "No Mining level from the profile");
		check(synced.counts.getOrDefault("collectionWHEAT", 0.0) == 5000 && synced.counts.getOrDefault("shardC1", 0.0) == 3, "Wrong collection or shard: " + synced.counts);
		check(synced.floors.contains("floorEntrance") && synced.floors.contains("floorF1") && !synced.floors.contains("floorF2"), "Wrong floors: " + synced.floors);
		check(synced.live.getOrDefault("Mining level", 0.0) == mining[0], "The trails don't get the Mining level: " + synced.live.get("Mining level"));
		check(synced.live.containsKey("Wheat collection 1"), "No collection tier for the trails");
		context.runOnClient(client -> screen().openGuide("MINING"));
		settle();
		check(context.computeOnClient(client -> screen().guidePage.saved().progress.get("MINING").lv) == (int) mining[0], "The Mining page did not take the level");
		check(context.computeOnClient(client -> screen().guidePage.saved().counts.get("collectionWHEAT")) == 5000, "The page did not take the collection");
		check(context.computeOnClient(client -> screen().guidePage.saved().checks.getOrDefault("floorF1", false)), "The floor was not ticked");
		clickPlanner("nav:settings");
		List<MyPlayer.Slot> slots = context.computeOnClient(client -> app().me().forgeSlots());
		check(slots.size() == 2 && slots.getFirst().end() < slots.get(1).end() && slots.getFirst().name().equals("Golden Plate"), "Wrong forge: " + slots);
		settle();
		shot("your-player");
		// The other profile.
		clickPlanner("select:me-profile");
		clickPlanner("choice:p2");
		waitFor("the other profile", 20, client -> !app().me().busy());
		check("Banana".equals(context.computeOnClient(client -> app().me().current().profileName)), "The profile was not changed");
		clickPlanner("select:me-profile");
		clickPlanner("choice:");

		// The Forge's notification, and the Forge on the overview.
		long done = slots.getFirst().end();
		waitFor("the plate to be done", 20, client -> System.currentTimeMillis() > done);
		// Now, instead of at the next check, which is up to 10 seconds away.
		context.runOnClient(client -> app().notifications().change(() -> {}));
		waitFor("the forge notification", 10, client -> app().notifications().history().contains("Golden Plate"));
		clickPlanner("nav:home");
		reveal("~forge:1");
		settle();
		shot("overview-forge");

		// The notifications page.
		clickPlanner("nav:settings");
		clickPlanner("open-notifications");
		check("notifications".equals(context.computeOnClient(client -> screen().extra())), "The notifications did not open");
		reveal("~notify-event:Dark Auction");
		boolean before = context.computeOnClient(client -> app().notifications().isOn("Dark Auction"));
		clickPlanner("notify-event:Dark Auction");
		check(context.computeOnClient(client -> app().notifications().isOn("Dark Auction")) != before, "The switch did not change");
		clickPlanner("notify-event:Dark Auction");
		press(InputConstants.KEY_HOME);
		clickPlanner("notify-test");
		check(context.computeOnClient(client -> app().notifications().history().contains("Test notification")), "No test notification");
		// Only the planner's own pop-up, and not a second one as a toast of the game.
		check(context.computeOnClient(client -> app().notes().stream().filter(note -> note.title().equals("Test notification")).count()) == 1, "Not one pop-up");
		check(context.computeOnClient(client -> {
			client.gui.toastManager().clear();
			app().notifications().test();
			app().notes().removeLast();
			return queuedToasts(client); // Before the game takes them out of the queue to show them.
		}) == 0, "A toast of the game as well");
		settle();
		shot("notifications");
		check(context.computeOnClient(client -> Notifications.until(90 * 60_000L)).equals("In 1 h 30 min"), "Wrong wait text");

		clickPlanner("nav:settings");
		clickPlanner("me-remove");
		check(context.computeOnClient(client -> app().me().current() == null && app().me().name() == null), "The player was not removed");
	}

	private static int queuedToasts(Minecraft client) {
		try {
			Field queued = ToastManager.class.getDeclaredField("queued");
			queued.setAccessible(true);
			return ((Collection<?>) queued.get(client.gui.toastManager())).size();
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	/** Looks up a player, marks them, and loads their HOTM tree into the calculator. */
	private void playerInspector() {
		Players.Web real = Players.web;
		Players.web = PlannerGameTest::fakeWeb;
		try {
			clickPlanner("nav:player");
			check(screen().page() == PlannerScreen.Page.PLAYER, "The Player inspector did not open");
			context.getInput().typeChars("TestMiner");
			press(InputConstants.KEY_RETURN);
			waitFor("the player", 20, client -> !screen().players.loading());
			check(screen().players.error() == null, "The player could not be loaded: " + screen().players.error());
			Players.Shown shown = context.computeOnClient(client -> screen().players.shown());
			check(shown.player().name().equals("TestMiner") && shown.profile().name().equals("Apple"), "Wrong player or profile");
			check(shown.trees().size() == 2, "The empty HOTM tree should be left out: " + shown.trees());
			waitFor("the networth", 20, client -> screen().players.report() != null);
			Inspect.Report report = context.computeOnClient(client -> screen().players.report());
			check(report.networth() != null, "No networth");
			check(Math.abs(report.networth().total() - NETWORTH) < 0.01, "Wrong networth: " + report.networth().total() + " instead of " + NETWORTH);
			check(report.pets().size() == 2 && report.pets().getFirst().active(), "The active pet should come first: " + report.pets());
			List<Inspect.Slot> slots = report.storage().get("inventory").getFirst().slots();
			check(slots.size() == 36 && slots.get(27) != null && "ASPECT_OF_THE_END".equals(slots.get(27).id()), "The hotbar should come last: " + slots);
			check(report.worn().getFirst().slots().getFirst() != null, "The helmet should come first");
			settle();
			shot("player");
			reveal("~worth:inventory");
			clickPlanner("worth:inventory");
			settle();
			shot("player-networth");
			// The items and the pets.
			reveal("~tab:items");
			clickPlanner("tab:items");
			check("items".equals(context.computeOnClient(client -> screen().players.tab())), "The Items tab did not open");
			reveal("~slot:Inventory:27");
			int[] sword = middleOf("slot:Inventory:27");
			context.getInput().setCursorPos(sword[0], sword[1]);
			settle();
			shot("player-items");
			clickPlanner("storage:enderChest");
			settle();
			reveal("~tab:pets");
			clickPlanner("tab:pets");
			settle();
			shot("player-pets");
			clickPlanner("pet:0");
			check(screen().page() == PlannerScreen.Page.DETAIL, "The pet did not open its page: " + screen().page());
			clickPlanner("nav:player");
			// The Forge is on the first tab: two Golden Plates, and the empty slots.
			clickPlanner("tab:stats");
			reveal("~forge:2");
			settle();
			shot("player-forge");
			check(screen().controlNames().containsAll(List.of("~forge:1", "~forge:2")), "The forge is not shown: " + screen().controlNames());
			clickPlanner("forge:2");
			check(screen().page() == PlannerScreen.Page.ITEM, "The forged item did not open: " + screen().page());
			clickPlanner("nav:player");
			reveal("~player-mark");
			clickPlanner("player-mark");
			String marks = context.computeOnClient(client -> new Gson().toJson(app().settings().get("players", Object.class)));
			check(marks.contains("TestMiner"), "Mark player did not work: " + marks);

			// Another profile.
			reveal("~player-profile");
			clickPlanner("player-profile");
			clickPlanner("profile:Banana");
			waitFor("the other profile", 20, client -> !screen().players.loading() && screen().players.shown() != null
					&& screen().players.shown().profile().name().equals("Banana"));

			// The named tree goes into the calculator's first empty loadout.
			reveal("~hotm-load:2");
			for (int i = 0; i < 40 && !screen().controlNames().contains("~collection:Farming"); i++) {
				context.getInput().scroll(-1);
				context.waitTicks(1);
			}
			settle();
			shot("player-lower");
			reveal("~hotm-load:2");
			clickPlanner("hotm-load:2");
			check(screen().page() == PlannerScreen.Page.HOTM, "Load did not open the calculator");
			check(tree().equals(Map.of("Mining Speed", 10)), "The tree was not loaded: " + tree());
			check(context.computeOnClient(client -> screen().hotm.active()) == 1, "The tree did not go into loadout 2");
			String message = context.computeOnClient(client -> screen().hotm.message());
			check(message.startsWith("Loaded TestMiner’s “Gem build” into loadout 2."), "Wrong message: " + message);
			settle();
			shot("hotm-loaded");

			// A name that nobody has.
			clickPlanner("nav:player");
			check(screen().players.shown() != null, "The player was forgotten");
			clickPlanner("player-name");
			context.getInput().holdControl();
			press(InputConstants.KEY_A);
			context.getInput().releaseControl();
			context.getInput().typeChars("nobody");
			press(InputConstants.KEY_RETURN);
			waitFor("the answer", 20, client -> !screen().players.loading());
			check("not-found".equals(screen().players.error()), "Wrong error: " + screen().players.error());
			settle();
			shot("player-error");

			yourPlayer();

			// A real player, only when asked for, because it needs the internet.
			String name = System.getenv("SKYBLOCK_PLANNER_TEST_PLAYER");
			if (name != null) {
				Players.web = real;
				clickPlanner("nav:player");
				clickPlanner("player-name");
				context.getInput().holdControl();
				press(InputConstants.KEY_A);
				context.getInput().releaseControl();
				context.getInput().typeChars(name);
				press(InputConstants.KEY_RETURN);
				waitFor("the real player", 60, client -> !screen().players.loading());
				check(screen().players.error() == null, "The real player could not be loaded: " + screen().players.error());
				settle();
				settle();
				shot("player-real");
				for (int i = 0; i < 12; i++) {
					context.getInput().scroll(-1);
					context.waitTicks(1);
				}
				settle();
				shot("player-real-lower");
				// The sync of the real player, logged to compare with the game.
				context.runOnClient(client -> app().me().sync(name, false));
				waitFor("the real sync", 60, client -> !app().me().busy());
				MyPlayer.Synced realSync = context.computeOnClient(client -> app().me().current());
				check(realSync != null, "The real player was not synced: " + context.computeOnClient(client -> app().me().error()));
				System.out.println("REAL SYNC " + realSync.profileName + " stock " + realSync.stock.size() + " levels " + new Gson().toJson(realSync.levels) + " floors " + realSync.floors
						+ " live " + realSync.live.size() + " " + new Gson().toJson(realSync.live) + " donated " + realSync.donated + " forge " + new Gson().toJson(realSync.forge));
				context.runOnClient(client -> app().me().remove());
			}
		} finally {
			Players.web = real;
		}
		clickPlanner("nav:library");
	}

	/** Draws the page of every tenth item, which would end the game if one of them could not be drawn. */
	private void everyItemOpens() {
		List<String> names = context.computeOnClient(client -> new ArrayList<>(PlannerClient.data().items().keySet()));
		for (int i = 0; i < names.size(); i += 10) {
			String name = names.get(i);
			context.runOnClient(client -> screen().openItem(name));
			context.waitTick();
			check(Objects.equals(screen().item(), name), "The page of " + name + " did not open");
		}
		// And every twentieth item of the library.
		List<String> ids = context.computeOnClient(client -> PlannerClient.library().items().stream().map(Library.Entry::id).toList());
		for (int i = 0; i < ids.size(); i += 20) {
			String id = ids.get(i);
			context.runOnClient(client -> screen().openEntry(id));
			context.waitTick();
			check(Objects.equals(screen().entry(), id), "The details of " + id + " did not open");
		}
		context.runOnClient(client -> screen().show(PlannerScreen.Page.LIBRARY));
	}

	/** The filters of the library choose from a list, like the desktop planner's. */
	private void filters() {
		clickPlanner("filter:rarity");
		settle();
		shot("filter-open");
		clickPlanner("choice:LEGENDARY");
		check(screen().results().size() > 0 && context.computeOnClient(client -> screen().controlNames().stream().noneMatch(name -> name.startsWith("choice:"))),
				"The choice did not close the list");
		int legendary = screen().results().size();
		check(legendary < 9446, "The rarity filter does not filter: " + legendary);
		settle();
		shot("filtered");
		clickPlanner("filter:rarity");
		clickPlanner("choice:");
		check(screen().results().size() > legendary, "All did not bring back everything");
	}

	private void search() {
		context.getInput().typeChars("diamondx");
		press(InputConstants.KEY_BACKSPACE);
		context.waitTicks(2);
		check(screen().query().equals("diamond"), "Typing does not work: " + screen().query());
		check(!screen().results().isEmpty() && screen().results().getFirst().toLowerCase().startsWith("diamond"), "Bad results: " + first(screen().results()));
		settle();
		shot("search");

		// Ctrl and A selects the text, so the next letters replace it. Enter opens the first result.
		context.getInput().holdControl();
		press(InputConstants.KEY_A);
		context.getInput().releaseControl();
		context.getInput().typeChars("hyperion");
		context.waitTicks(2);
		check(screen().query().equals("hyperion"), "Ctrl and A does not work: " + screen().query());
		press(InputConstants.KEY_RETURN);
		check(screen().page() == PlannerScreen.Page.DETAIL && "HYPERION".equals(screen().entry()), "Enter does not open the result: " + screen().entry());
		settle();
		shot("details");
		// The details open their folds, and lead to the planner's page of the recipe.
		reveal("~fold:Stats");
		clickPlanner("fold:Stats");
		settle();
		shot("details-fold");
		reveal("~planner");
		clickPlanner("planner");
		check(screen().page() == PlannerScreen.Page.ITEM && "Hyperion".equals(screen().item()), "Planner details does not open the recipe: " + screen().item());
		settle();
		shot("item");
	}

	private void itemPage() {
		// The run of the developer test keeps the pins of the last one.
		context.runOnClient(client -> {
			app().pin("Hyperion", false);
			app().pin("Titanium Drill DR-X555", false);
		});
		clickPlanner("pin");
		check(app().pins().contains("Hyperion"), "The pin did not work: " + app().pins());

		// An ingredient opens its own page, and Back goes to the item again.
		String ingredient = context.computeOnClient(client -> {
			PlannerData.Recipe recipe = PlannerClient.data().recipe("Hyperion");
			return recipe.slots().stream().filter(Objects::nonNull).findFirst().orElseThrow();
		});
		int slot = context.computeOnClient(client -> PlannerClient.data().recipe("Hyperion").slots().indexOf(ingredient));
		clickPlanner("slot:" + slot);
		check(ingredient.equals(screen().item()), "The ingredient did not open: " + screen().item() + " instead of " + ingredient);
		settle();
		shot("ingredient");
		clickPlanner("back");
		check("Hyperion".equals(screen().item()), "Back did not go to the item: " + screen().item());

		// What is carried counts: the diamonds are part of the drill.
		context.runOnClient(client -> screen().openItem("Titanium Drill DR-X555"));
		settle();
		boolean counted = context.computeOnClient(client -> {
			var plan = io.github.verplent.skyblockplanner.Materials.plan(PlannerClient.data(), "Titanium Drill DR-X555", 1, Inventory.count(PlannerClient.data()));
			List<io.github.verplent.skyblockplanner.Materials.Node> nodes = new ArrayList<>(List.of(plan.root()));
			for (int i = 0; i < nodes.size(); i++) nodes.addAll(nodes.get(i).children());
			return nodes.stream().anyMatch(node -> node.have() > 0);
		});
		check(counted, "The carried diamonds do not count for the drill");
		// A run before this one may have left it pinned.
		context.runOnClient(client -> app().pin("Titanium Drill DR-X555", false));
		settle();
		clickPlanner("pin");
		check(app().pins().contains("Titanium Drill DR-X555"), "The drill was not pinned: " + app().pins());
		shot("recipe");

		// Forge recipes have their own look.
		context.runOnClient(client -> screen().openItem("Gemstone Drill LT-522"));
		settle();
		shot("forge");
		// The mouse button for Back.
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_4);
		context.waitTicks(2);
		check("Titanium Drill DR-X555".equals(screen().item()), "The mouse button for Back did not go back: " + screen().item());
	}

	/** An item's page looks it up in the Bazaar or the Auction House, and the planner makes room for it. */
	private void market() {
		lookUp(() -> screen().openItem("Hyperion"), "ahs Hyperion", "market-auctions");
		lookUp(() -> screen().openItem("Scatha Pet — Epic"), "ahs ] Scatha", "market-pet");
		lookUp(() -> screen().openEntry("ENCHANTED_DIAMOND"), "bz Enchanted Diamond", "market-bazaar");
		lookUp(() -> screen().openEntry("ULTIMATE_FIRST_IMPRESSION;5"), "bz First Impression V", "market-long-name");
		// The pages that Mining Hunting, the trails and the mobs open.
		lookUp(() -> screen().openTrail("detail:Miner Zombie Shard"), "bz Miner Zombie Shard", "market-shard");
		lookUp(() -> screen().openTrail("detail:Rotten Pickaxe"), "bz Miner Zombie Shard", "market-attribute");
		context.runOnClient(client -> screen().openEntry("ARACHNE_BOOTS"));
		context.waitTicks(2);
		check(!context.computeOnClient(client -> screen().controlNames().contains("~market")), "A soulbound item can be looked up");
	}

	private void lookUp(Runnable open, String command, String picture) {
		searches.clear();
		context.runOnClient(client -> open.run());
		settle();
		shot(picture);
		clickPlanner("market");
		check(!context.computeOnClient(client -> client.gui.screen() instanceof PlannerScreen), "The planner covers the market");
		for (int i = 0; i < 100 && searches.isEmpty(); i++) context.waitTick();
		check(searches.equals(List.of(command)), "Searched for " + searches + " instead of " + command);
		press(InputConstants.KEY_RSHIFT);
		context.waitForScreen(PlannerScreen.class);
	}

	private void pinned() {
		clickPlanner("nav:pinned");
		settle();
		shot("pinned");
		reveal("~unpin:Hyperion");
		clickPlanner("unpin:Hyperion");
		check(!app().pins().contains("Hyperion"), "Unpin did not work: " + app().pins());
		reveal("~open:Titanium Drill DR-X555");
		clickPlanner("open:Titanium Drill DR-X555");
		check("Titanium Drill DR-X555".equals(screen().item()), "Open did not open the pin");
		clickPlanner("nav:library");
	}

	private void scrolling() {
		context.runOnClient(client -> screen().setQuery(""));
		int[] at = middleOf("nav:library");
		context.getInput().setCursorPos(at[0] + 600, at[1] + 300);
		context.waitTicks(2);
		for (int i = 0; i < 4; i++) {
			context.getInput().scroll(-1);
			context.waitTicks(1);
		}
		check(screen().scrolled() > 0, "The mouse wheel does not scroll");
		settle();
		shot("scrolled");
		press(InputConstants.KEY_HOME);
		check(screen().scrolled() == 0, "Home does not go to the top");
	}

	private void timerAndPopups() {
		Timer timer = app().timer();
		clickPlanner("nav:timer");
		check(timer.open(), "The timer did not open");
		settle();
		clickTimer("toggle");
		check(timer.running(), "The timer did not start");
		settle();
		check(timer.remaining() < 300, "The timer does not count: " + timer.remaining());
		shot("timer");
		clickTimer("reset");
		check(!timer.running() && timer.remaining() == 300, "Reset did not work");
		// Scrolling over the minutes changes them.
		Rectangle minutes = timerControl("minutes");
		context.getInput().setCursorPos(minutes.getCenterX(), minutes.getCenterY());
		context.waitTicks(2);
		for (int i = 0; i < 4; i++) {
			context.getInput().scroll(-1);
			context.waitTicks(1);
		}
		check(timer.remaining() == 60, "Scrolling did not change the minutes: " + timer.remaining());
		context.runOnClient(client -> timer.change(1, -1)); // To one second.
		check(timer.remaining() == 1, "The timer is at " + timer.remaining());
		clickTimer("toggle");
		waitFor("the end of the timer", 10, client -> timer.ringing());
		check(!app().notes().isEmpty(), "There is no pop-up for the end of the timer");
		settle();
		shot("timer-done");
		clickTimer("toggle");
		check(!timer.ringing(), "Stop did not stop the ringing");
		context.runOnClient(client -> timer.change(2, 299)); // Back to five minutes.
		// The timer is over the top bar of the planner.
		clickPlanner("nav:timer");
		check(!timer.open(), "The timer did not close");
	}

	private void sizes() {
		context.getInput().resizeWindow(854, 480);
		settle();
		shot("small-window");
		context.getInput().resizeWindow(2540, 1370);
		settle();
		shot("large-window");
		context.getInput().resizeWindow(1920, 1080);
		float before = app().size();
		context.getInput().holdControl();
		press(InputConstants.KEY_MINUS);
		context.getInput().releaseControl();
		settle();
		shot("zoomed-out");
		check(app().size() < before, "The planner did not get smaller");
		context.runOnClient(client -> app().zoom(0));
	}

	/** In the settings of the planner. */
	private void choosesTheKey() {
		clickPlanner("nav:settings");
		// The themes of the desktop planner.
		clickPlanner("theme:burgundy");
		check(Theme.look().theme.equals("burgundy"), "Burgundy was not chosen");
		check(Theme.map(PlannerScreen.ACCENT) == 0xFF580823, "Burgundy did not change the accent");
		settle();
		shot("theme-burgundy");
		clickPlanner("theme:glass");
		check(Theme.look().theme.equals("glass"), "Glass was not chosen");
		int clear = Theme.look().opacity;
		clickPlanner("glass-");
		check(Theme.look().opacity == Math.max(5, clear - 5), "The glass did not get clearer");
		clickPlanner("glass-hue:300");
		check(Theme.look().hue == 300, "The glass color was not chosen");
		settle();
		shot("theme-glass");
		check(app().settings().get("theme", Theme.Look.class).hue == 300, "The theme was not saved");
		clickPlanner("theme:ember");
		check(Theme.map(PlannerScreen.ACCENT) == PlannerScreen.ACCENT, "Ember did not come back");
		clickPlanner("channel");
		check(app().actionsBuilds(), "The switch for Actions builds did not turn on");
		clickPlanner("channel");
		check(!app().actionsBuilds(), "The switch for Actions builds did not turn off");
		clickPlanner("key-change");
		check(OpenKey.isChoosing(), "The planner does not wait for a key");
		settle();
		shot("choose-key");
		press(InputConstants.KEY_ESCAPE);
		check(openKey().equals("Right Shift"), "Escape did not keep the key: " + openKey());
		check(context.computeOnClient(client -> client.gui.screen() instanceof PlannerScreen), "Escape closed the planner while choosing");
		clickPlanner("key-change");
		press(InputConstants.KEY_K);
		check(openKey().equals("K"), "The key was not changed: " + openKey());
		settle();
		shot("chosen-key");
		close();
		check(!opensWith(InputConstants.KEY_RSHIFT), "The old key still opens the planner");
		check(opensWith(InputConstants.KEY_K), "The new key does not open the planner");
		close();
		// Held down a bit too long, the key should not type its letter into the search.
		context.getInput().holdKey(InputConstants.KEY_K);
		context.waitForScreen(PlannerScreen.class);
		context.getInput().typeChars("kkk");
		context.waitTicks(2);
		check(screen().query().isEmpty(), "The key that opens the planner is typed into the search: " + screen().query());
		context.getInput().releaseKey(InputConstants.KEY_K);
		context.waitTicks(2);
		context.getInput().typeChars("k");
		context.waitTicks(2);
		check(screen().query().equals("k"), "Typing after opening does not search: " + screen().query());
		context.runOnClient(client -> screen().setQuery(""));
		close();
		bind(InputConstants.UNKNOWN);
		check(opensWith(InputConstants.KEY_K), "The new key is gone after another mod removed it");
		clickPlanner("nav:settings");
		clickPlanner("key-reset");
		check(openKey().equals("Right Shift"), "The key was not reset: " + openKey());
		clickPlanner("nav:library");
	}

	private String openKey() {
		return context.computeOnClient(client -> (String) OpenKey.state().get("name"));
	}

	/** Only gradlew runLoaderGameTest has a folder like the one of the desktop planner. */
	private void sharesWithTheApp() {
		if (System.getProperty("skyblock-planner.desktop") == null) return;
		SharedProgress shared = new SharedProgress(SharedProgress.desktopFolder());
		String key = PlannerApp.PROGRESS;
		check(app().pins().contains("Divan's Drill"), "The pin of the app is missing: " + app().pins());
		waitFor("the game's pin in the file", 30, client -> shared.read().getAsJsonObject("data").get(key).getAsString().contains("Titanium Drill DR-X555"));
		JsonObject data = shared.read().getAsJsonObject("data");
		JsonObject state = new Gson().fromJson(data.get(key).getAsString(), JsonObject.class);
		check("Titanium Drill DR-X555".equals(state.get("selected").getAsString()), "The rest of the app's progress is gone: " + state);
		close();
		state.getAsJsonArray("pins").add("Gemstone Drill LT-522");
		data.addProperty(key, state.toString());
		try {
			shared.write(data);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		// Also while the planner is closed, so that the pins on the screen are right.
		waitFor("the app's new pin", 30, client -> app().pins().contains("Gemstone Drill LT-522"));
		check(opensWith(InputConstants.KEY_RSHIFT), "The planner does not open");
		settle();
	}

	/** Everything on the screen for the overlays. The screenshots show how they look. */
	private void overlays() {
		Overlays overlays = app().overlays();
		check(opensWithRightShift(), "The planner does not open");
		clickPlanner("nav:settings");
		clickPlanner("edit-overlays");
		context.waitForScreen(OverlayScreen.class);
		settle();
		shot("overlays");

		for (Overlays.Kind kind : Overlays.Kind.values()) check(overlays.shown(kind), kind + " is not shown at first");
		Rectangle before = place(Overlays.Kind.PINS);
		dragOverlay(Overlays.Kind.PINS, 200, 400);
		Rectangle after = place(Overlays.Kind.PINS);
		check(Math.abs(after.x - before.x - 200) <= 2 && Math.abs(after.y - before.y - 400) <= 2, "The pins were moved from " + before + " to " + after);
		dragOverlay(Overlays.Kind.TIMER, -3000, 40);
		check(place(Overlays.Kind.TIMER).x == 0, "The timer left the window: " + place(Overlays.Kind.TIMER));
		dragOverlay(Overlays.Kind.NOTES, 0, -300);

		for (Overlays.Kind kind : Overlays.Kind.values()) {
			clickControl(kind + " opacity");
			check(Math.abs(overlays.opacity(kind) - 50) <= 1, "The background of " + kind + " is " + overlays.opacity(kind));
			clickControl(kind + " color 3");
			check(overlays.color(kind) == Overlays.COLORS[3], "The color of " + kind + " did not change");
		}
		settle();
		shot("overlays-changed");
		clickControl("TIMER on");
		check(!overlays.shown(Overlays.Kind.TIMER) && overlays.shown(Overlays.Kind.PINS), "The timer was not turned off alone");
		shot("overlays-timer-off");
		press(InputConstants.KEY_ESCAPE);
		context.waitForScreen(PlannerScreen.class);
		close();
		settle();
		shot("playing-changed-overlays");

		context.runOnClient(client -> client.player.connection.sendCommand("sp overlays"));
		context.waitForScreen(OverlayScreen.class);
		context.waitTicks(2);
		clickControl("TIMER on");
		clickControl("all");
		for (Overlays.Kind kind : Overlays.Kind.values()) check(!overlays.shown(kind) && overlays.on(kind), kind + " was not turned off with all");
		clickControl("done");
		context.waitFor(client -> client.gui.screen() == null);
		settle();
		shot("playing-without-overlays");

		context.runOnClient(client -> client.player.connection.sendCommand("sp overlays"));
		context.waitForScreen(OverlayScreen.class);
		context.waitTicks(2);
		clickControl("all");
		for (Overlays.Kind kind : Overlays.Kind.values()) clickControl(kind + " reset");
		check(place(Overlays.Kind.PINS).equals(before), "The pins did not go back");
		check(!overlays.ownBackground(Overlays.Kind.TIMER), "The timer's background was not reset");
		context.getInput().resizeWindow(854, 480);
		settle();
		shot("overlays-small-window");
		context.getInput().resizeWindow(1920, 1080);
		close();
	}

	private void openings() {
		context.runOnClient(client -> client.player.connection.sendCommand("sp hyperion"));
		context.waitForScreen(PlannerScreen.class);
		settle();
		shot("command");
		check(screen().query().equals("hyperion"), "/sp did not search: " + screen().query());
		check(!screen().results().isEmpty() && screen().results().getFirst().equals("Hyperion"), "/sp found " + first(screen().results()));
		close();

		otherMod = true;
		context.getInput().holdKeyFor(InputConstants.KEY_RSHIFT, 2);
		context.waitTicks(2);
		otherMod = false;
		check(context.computeOnClient(client -> client.gui.screen() instanceof PlannerScreen), "The other mod's menu is in the way");
		close();

		// OneConfig does this while the game starts, if its menu has the same key.
		bind(InputConstants.UNKNOWN);
		check(opensWithRightShift(), "The key is gone after another mod removed it");
		close();
		bind(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_RSHIFT));
		context.setScreen(() -> new KeyBindsScreen(null, Minecraft.getInstance().options));
		context.waitTicks(2);
		bind(InputConstants.UNKNOWN);
		context.setScreen(() -> null);
		check(!opensWithRightShift(), "The key still works after it was removed in the controls");
		bind(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_RSHIFT));
	}

	/** The planner opens, moves and closes, and can be used all the while. */
	private void animations() {
		context.runOnClient(client -> app().animations(true));
		context.runOnClient(client -> client.gui.setScreen(null));
		context.waitTicks(2);
		check(opensWithRightShift(), "The planner does not open");
		waitFor("the planner to open", 10, client -> opened() == 1);
		clickPlanner("nav:library");
		settle();
		FrameTimes.Cost still = FrameTimes.measure(context, 5, 5, graphics -> screen().extractRenderState(graphics, 0, 0, 0));
		check(still.elements() < 250, "The library has too many shapes: " + still);

		// A click counts at once, also while the page before it still moves.
		clickPlanner("nav:settings");
		check(screen().page() == PlannerScreen.Page.SETTINGS, "The settings did not open");
		miningMenu();
		clickPlanner("nav:hotm");
		clickPlanner("nav:mining");
		settle();
		shot("animations-mining-closed");
		check(!screen().controlNames().contains("nav:hotm"), "The Mining group did not close");
		clickPlanner("nav:settings");
		clickPlanner("nav:pinned");
		clickPlanner("back");
		check(screen().page() == PlannerScreen.Page.SETTINGS, "Back did not go back");
		settle();
		settle();
		shot("animations-settings");

		// The page follows the mouse wheel and arrives.
		clickPlanner("nav:library");
		settle();
		settle();
		shot("animations-library");
		int[] at = middleOf("nav:library");
		context.getInput().setCursorPos(at[0] + 600, at[1] + 300);
		context.getInput().scroll(-4);
		waitFor("the page to scroll", 10, client -> screen().scrolled() > 0 && screen().shownScroll() == screen().scrolled());

		// The pop-up comes, and leaves after a click.
		context.runOnClient(client -> {
			app().notes().clear();
			app().note("Dark Auction", "Starts in 5 minutes");
		});
		settle();
		shot("animations-note");
		Rectangle note = context.computeOnClient(client -> app().place(Ui.measuring(), Overlays.Kind.NOTES));
		context.getInput().setCursorPos(note.getCenterX(), note.getCenterY());
		context.waitTicks(2);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		waitFor("the pop-up to leave", 3, client -> app().notes().isEmpty());

		// Closing gives the game back at once. What is left of the planner fades away over it.
		context.runOnClient(client -> {
			client.gui.screen().onClose();
			check(client.gui.screen() == null, "The planner keeps the game waiting while it closes");
			check(app().leaving() != null, "The planner does not fade away");
		});
		waitFor("the planner to fade away", 10, client -> app().leaving() == null);
		heldEscape();
		check(opensWithRightShift(), "The planner does not open again");
		clickPlanner("nav:settings");
		reveal("~animations");
		clickPlanner("animations");
		check(!io.github.verplent.skyblockplanner.Motion.on(), "The animations were not turned off");
		close();
		check(app().leaving() == null, "The planner fades away without animations");
	}

	/** The loot of a nucleus run and of a dungeon's chest opens like a case, and nothing tells it before that. */
	private void cases(net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server) {
		Cases cases = PlannerClient.cases();
		context.runOnClient(client -> {
			client.gui.setScreen(null);
			for (var kind : io.github.verplent.skyblockplanner.CaseLoot.Kind.values()) cases.on(kind, true);
		});
		context.waitTicks(5);
		String line = "▬".repeat(64);
		server.runCommand("playsound minecraft:entity.player.levelup master @a");
		// It has to wait for the screenshots, which take long on a slow computer.
		CaseView.speed = 0.2;
		for (String said : List.of("Before", line, "  CRYSTAL NUCLEUS LOOT BUNDLE ", "", "  REWARDS", "    \uE008 Flawless Amethyst Gemstone", "    Bob-omb x40",
				"    \uE015 Flawed Amber Gemstone x36", "    +800 HOTM Exp", line, "Someone just found a Flawless Amethyst Gemstone!", "After")) {
			server.runCommand("tellraw @a \"" + said + "\"");
		}
		waitFor("the case", 10, client -> cases.rolling() != null);
		context.waitTicks(3);
		check(context.computeOnClient(client -> cases.silent(Identifier.withDefaultNamespace("entity.player.levelup"), net.minecraft.sounds.SoundSource.MASTER)), "The sounds tell the loot");
		check(!context.computeOnClient(client -> cases.silent(Identifier.withDefaultNamespace("block.stone.break"), net.minecraft.sounds.SoundSource.BLOCKS)), "Other sounds are gone");
		String chat = chat();
		check(chat.contains("Before") && chat.contains("After") && !chat.contains("Amethyst") && !chat.contains("NUCLEUS"), "The chat tells the loot: " + chat);
		context.waitTicks(20);
		// The player stands still while it rolls, whatever they press.
		check(context.computeOnClient(client -> client.gui.screen() instanceof RollScreen), "The player can move while the case rolls");
		var before = context.computeOnClient(client -> client.player.position());
		float turned = context.computeOnClient(client -> client.player.getYRot());
		context.getInput().holdKey(options -> options.keyUp);
		context.getInput().moveCursor(300, 0);
		context.waitTicks(10);
		check(context.computeOnClient(client -> client.player.position()).equals(before), "The player moved while the case rolled");
		check(context.computeOnClient(client -> client.player.getYRot()) == turned, "The player turned while the case rolled");
		shot("case-rolls");
		// Escape skips it, also with a key held down, and then they can go on.
		press(InputConstants.KEY_ESCAPE);
		check(context.computeOnClient(client -> cases.rolling() != null && cases.rolling().landed()), "Escape did not skip the case");
		check(context.computeOnClient(client -> client.gui.screen() == null), "The player is still locked after the case");
		context.getInput().releaseKey(options -> options.keyUp);
		context.waitTicks(2);
		before = context.computeOnClient(client -> client.player.position());
		context.getInput().holdKeyFor(options -> options.keyUp, 10);
		check(!context.computeOnClient(client -> client.player.position()).equals(before), "The player cannot move after the case");
		context.waitTicks(20);
		check(context.computeOnClient(client -> cases.rolling().won().name()).equals("Flawless Amethyst Gemstone"), "The case shows something else");
		shot("case-open");
		chat = chat();
		check(chat.contains("Flawless Amethyst") && chat.contains("LOOT BUNDLE") && chat.contains("just found") && chat.contains("HOTM Exp"), "The chat did not come back: " + chat);
		CaseView.speed = 1;
		press(InputConstants.KEY_ESCAPE);
		waitFor("the case to end", 5, client -> cases.rolling() == null);
		check(context.computeOnClient(client -> client.gui.screen() == null), "Escape opened a menu");

		// The menu of a chest stays hidden until the roll is over, and is still open after it.
		CaseView.speed = 0.2;
		openChest(server);
		waitFor("the chest to roll", 10, client -> client.gui.screen() instanceof CaseScreen && cases.rolling() != null);
		context.waitTicks(20);
		shot("case-chest");
		check(context.computeOnClient(client -> cases.rolling().won().name()).equals("Necron's Handle"), "The chest shows something else");
		press(InputConstants.KEY_ESCAPE);
		context.waitTicks(20);
		shot("case-chest-open");
		CaseView.speed = 1;
		press(InputConstants.KEY_ESCAPE);
		waitFor("the chest", 5, client -> client.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.ContainerScreen);
		check(context.computeOnClient(client -> client.player.containerMenu.getSlot(11).hasItem()), "The chest is empty after the roll");
		context.waitTicks(5);
		shot("case-chest-menu");
		context.runOnClient(client -> client.player.closeContainer());
		context.waitTicks(5);

		// The same chest again has nothing to hide.
		openChest(server);
		waitFor("the chest without a case", 5, client -> client.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.ContainerScreen);
		context.runOnClient(client -> client.player.closeContainer());
		context.runOnClient(client -> {
			for (var kind : io.github.verplent.skyblockplanner.CaseLoot.Kind.values()) cases.on(kind, false);
		});

		// The settings turn each of them on, and show one.
		context.waitTicks(5);
		check(opensWithRightShift(), "The planner does not open after a case");
		waitFor("the planner to open", 10, client -> opened() == 1);
		clickPlanner("nav:settings");
		reveal("~case-test:kuudra");
		clickPlanner("case:kuudra");
		check(cases.on(io.github.verplent.skyblockplanner.CaseLoot.Kind.KUUDRA), "The switch does not turn the case openings on");
		settle();
		shot("case-settings");
		clickPlanner("case:kuudra");
		clickPlanner("case-test:kuudra");
		waitFor("the example", 10, client -> client.gui.screen() instanceof RollScreen && cases.rolling() != null);
		context.runOnClient(client -> cases.skip());
		context.runOnClient(client -> cases.skip());
		waitFor("the example to end", 5, client -> cases.rolling() == null);
	}

	private void openChest(net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server) {
		server.runOnServer(running -> {
			var chest = new net.minecraft.world.SimpleContainer(54);
			chest.setItem(11, named(net.minecraft.world.item.Items.STICK, "Necron's Handle"));
			chest.setItem(12, named(net.minecraft.world.item.Items.BOOK, "Undead Essence x64"));
			chest.setItem(13, named(net.minecraft.world.item.Items.GOLDEN_APPLE, "Recombobulator 3000"));
			chest.setItem(31, named(net.minecraft.world.item.Items.CHEST, "Open Reward Chest"));
			running.getPlayerList().getPlayers().getFirst().openMenu(new net.minecraft.world.SimpleMenuProvider(
					(id, inventory, player) -> net.minecraft.world.inventory.ChestMenu.sixRows(id, inventory, chest), Component.literal("Bedrock Chest")));
		});
	}

	private static net.minecraft.world.item.ItemStack named(net.minecraft.world.item.Item item, String name) {
		var stack = new net.minecraft.world.item.ItemStack(item);
		stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal(name));
		return stack;
	}

	/** Everything in the chat. */
	private String chat() {
		return context.computeOnClient(client -> {
			try {
				var messages = net.minecraft.client.gui.components.ChatComponent.class.getDeclaredField("allMessages");
				messages.setAccessible(true);
				StringBuilder text = new StringBuilder();
				for (Object message : (List<?>) messages.get(client.gui.hud.getChat())) text.append(((net.minecraft.client.multiplayer.chat.GuiMessage) message).content().getString()).append("\n");
				return text.toString();
			} catch (ReflectiveOperationException e) {
				throw new AssertionError(e);
			}
		});
	}

	/** Escape that is held a bit longer closes the planner, and does not open the pause menu right after. */
	private void heldEscape() {
		context.runOnClient(client -> client.gui.setScreen(new PlannerScreen(app())));
		context.waitTicks(2);
		context.runOnClient(client -> {
			key(client, InputConstants.PRESS);
			check(client.gui.screen() == null, "Escape did not close the planner");
			key(client, InputConstants.REPEAT);
			key(client, InputConstants.REPEAT);
			check(client.gui.screen() == null, "Holding Escape opened " + client.gui.screen());
			key(client, InputConstants.RELEASE);
			key(client, InputConstants.PRESS);
			check(client.gui.screen() != null, "Another press of Escape does not open the pause menu");
			key(client, InputConstants.RELEASE);
			client.gui.setScreen(null);
		});
		context.waitTicks(2);
	}

	/** What the game does when the system reports Escape. */
	private static void key(Minecraft client, int action) {
		try {
			var press = net.minecraft.client.KeyboardHandler.class.getDeclaredMethod("keyPress", long.class, int.class, net.minecraft.client.input.KeyEvent.class);
			press.setAccessible(true);
			press.invoke(client.keyboardHandler, client.getWindow().handle(), action, new net.minecraft.client.input.KeyEvent(InputConstants.KEY_ESCAPE, 0, 0));
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	private static double opened() {
		return Minecraft.getInstance().gui.screen() instanceof PlannerScreen screen ? screen.opened() : 0;
	}

	// ---- Helpers ----

	private static PlannerApp app() {
		return PlannerClient.app();
	}

	private PlannerScreen screen() {
		return context.computeOnClient(client -> client.gui.screen() instanceof PlannerScreen screen ? screen : null);
	}

	private static String first(List<String> names) {
		return names.isEmpty() ? "nothing" : names.getFirst();
	}

	private static void check(boolean right, String problem) {
		if (!right) throw new AssertionError(problem);
	}

	private void press(int key) {
		context.getInput().pressKey(key);
		context.waitTicks(2);
	}

	private void close() {
		press(InputConstants.KEY_ESCAPE);
		context.waitFor(client -> client.gui.screen() == null);
	}

	private int[] middleOf(String control) {
		if (control.startsWith("nav:")) revealSide(control);
		context.waitTicks(1); // The controls are where the last picture had them.
		int[] at = context.computeOnClient(client -> screen().middle(control));
		check(at != null, "There is no " + control + " on the screen: " + screen().controlNames());
		return at;
	}

	/** Scrolls down with the mouse wheel until the control is on the screen. */
	private void reveal(String control) {
		long start = System.nanoTime();
		try {
			revealOnce(control);
		} finally {
			revealNanos += System.nanoTime() - start;
		}
	}

	private long revealNanos;
	private long shotNanos;
	private long settleNanos;

	private void shot(String name) {
		long start = System.nanoTime();
		context.takeScreenshot(name);
		shotNanos += System.nanoTime() - start;
	}

	private void revealOnce(String control) {
		press(InputConstants.KEY_HOME);
		int[] at = middleOf("nav:library");
		context.getInput().setCursorPos(at[0] + 600, at[1] + 300);
		context.waitTicks(2);
		// Six notches at a time: 384 pixels, less than the page shows, so no control is skipped.
		for (int i = 0; i < 60 && !context.computeOnClient(client -> screen().controlNames().contains(control)); i++) {
			context.getInput().scroll(-6);
			context.waitTicks(1);
		}
		check(screen().controlNames().contains(control), "There is no " + control + " on the page: " + screen().controlNames());
	}

	/** Scrolls the side menu until its entry can be seen. */
	private void revealSide(String control) {
		context.waitTicks(1);
		// The pages about mining are in a group that starts closed.
		boolean mining = control.equals("nav:hotm") || control.equals("nav:nucleus") || control.startsWith("nav:trail:") || control.startsWith("nav:recipe");
		if (mining && !context.computeOnClient(client -> screen().miningOpen())) {
			clickPlanner("nav:mining");
			settle();
		}
		if (context.computeOnClient(client -> screen().controlNames().contains(control))) return;
		// Left of the back button is the side menu.
		int[] back = context.computeOnClient(client -> screen().middle("back"));
		context.getInput().setCursorPos(back[0] - 120, back[1] + 300);
		context.waitTicks(2);
		// Down first, where most entries are, and each way only until the menu stops moving.
		for (int direction : new int[] {-3, 3}) {
			double before = -1;
			for (int i = 0; i < 60 && !context.computeOnClient(client -> screen().controlNames().contains(control)); i++) {
				double now = context.computeOnClient(client -> screen().sideScroll());
				if (now == before) break;
				before = now;
				context.getInput().scroll(direction);
				context.waitTicks(1);
			}
		}
	}

	/** A real click in the middle of a control of the planner. */
	private void clickPlanner(String control) {
		int[] at = middleOf(control);
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTicks(2);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
	}

	private Rectangle timerControl(String name) {
		context.waitTicks(1);
		return context.computeOnClient(client -> app().timer().controls().stream().filter(control -> control.name().equals(name))
				.findFirst().map(Timer.Control::place).orElseThrow());
	}

	private void clickTimer(String name) {
		Rectangle place = timerControl(name);
		context.getInput().setCursorPos(place.getCenterX(), place.getCenterY());
		context.waitTicks(2);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
	}

	private Rectangle place(Overlays.Kind kind) {
		return context.computeOnClient(client -> ((OverlayScreen) client.gui.screen()).place(kind));
	}

	private void clickControl(String name) {
		int[] at = context.computeOnClient(client -> ((OverlayScreen) client.gui.screen()).middle(name));
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTicks(2);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
	}

	private void dragOverlay(Overlays.Kind kind, int x, int y) {
		Rectangle place = place(kind);
		context.getInput().setCursorPos(place.x + 12, place.y + 12);
		context.waitTicks(2);
		context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
		context.getInput().setCursorPos(place.x + 12 + x, place.y + 12 + y);
		context.waitTicks(2);
		context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
	}

	private void bind(InputConstants.Key key) {
		context.runOnClient(client -> {
			for (KeyMapping mapping : client.options.keyMappings) {
				if (mapping.getName().equals("key.skyblock-planner.toggle")) mapping.setKey(key);
			}
			KeyMapping.resetMapping();
		});
		context.waitTicks(2);
	}

	private boolean opensWithRightShift() {
		return opensWith(InputConstants.KEY_RSHIFT);
	}

	private boolean opensWith(int key) {
		context.waitTicks(2);
		press(key); // Only a short tap.
		return context.computeOnClient(client -> client.gui.screen() instanceof PlannerScreen);
	}

	/** The letters of a test always arrive. Those of a real keyboard only do while the game has asked the system for them. */
	private void getsLetters() {
		// With GLFW, before 26.3, the game always gets them.
		//? if >=26.3
		check(context.computeOnClient(client -> SDLKeyboard.SDL_TextInputActive(client.getWindow().handle())), "The planner would not get letters from a real keyboard");
	}

	/** The ticks of a test can be much shorter than in the game, and some checks need real time. */
	private void waitFor(String what, int seconds, Predicate<Minecraft> condition) {
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
		while (!context.computeOnClient(condition::test)) {
			check(System.nanoTime() < end, "Waited too long for " + what);
			context.waitTick();
		}
	}

	private void settle() {
		long start = System.nanoTime();
		long end = start + TimeUnit.MILLISECONDS.toNanos(600);
		waitFor("time to pass", 60, client -> System.nanoTime() > end);
		settleNanos += System.nanoTime() - start;
	}
}
