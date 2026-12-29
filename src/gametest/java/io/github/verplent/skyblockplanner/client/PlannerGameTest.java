package io.github.verplent.skyblockplanner.client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.verplent.skyblockplanner.SharedProgress;
import java.awt.Rectangle;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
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
	private int answers;

	@Override
	public void runTest(ClientGameTestContext context) {
		this.context = context;
		ClientTickEvents.START_CLIENT_TICK.register(client -> {
			if (otherMod && client.gui.screen() == null && InputConstants.isKeyDown(InputConstants.KEY_RSHIFT)) client.gui.setScreen(new OtherMenu());
		});
		try (var world = context.worldBuilder().create()) {
			world.getServer().runCommand("give @a diamond[custom_data={id:\"ENCHANTED_DIAMOND\"}] 64");
			context.waitFor(client -> !client.player.getInventory().isEmpty());
			Map<String, Long> carried = context.computeOnClient(client -> Inventory.count(PlannerClient.data()));
			check(carried.equals(Map.of("Enchanted Diamond", 64L)), "Counted " + carried);
			context.getInput().resizeWindow(1920, 1080);
			loadedByTheLoader();

			// The first start downloads the browser.
			press(InputConstants.KEY_RSHIFT);
			context.waitForScreen(PlannerScreen.class);
			context.waitTicks(5);
			context.takeScreenshot("start");
			waitFor("the planner", 600, client -> app().planner() != null || app().failed());
			check(!context.computeOnClient(client -> app().failed()), "The planner did not start");
			waitFor("the first picture", 60, client -> app().planner().painted());
			// The new diamonds unlock recipes, and the pop-ups about that would cover the planner.
			context.runOnClient(client -> client.gui.toastManager().clear());
			settle();
			context.takeScreenshot("overview");

			// Without the planner's font, the game falls back to its own and only writes that to the log.
			int width = context.computeOnClient(client -> client.font.width(Component.literal("SkyBlock").withStyle(
					Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("skyblock-planner", "semibold_42"))))));
			check(width > 150, "The planner's font was not loaded");
			context.runOnClient(client -> FontCheck.run());

			updatesNeedNoClick();
			mouseIsWhereItLooks();
			everyPageOpens();
			keyboardAndMouse();
			timerAndPopups();
			links();
			sizes();
			choosesTheKey();
			sharesWithTheApp();
			close();
			settle();
			context.takeScreenshot("playing");
			overlays();
			openings();
		}
	}

	/** Only gradlew runLoaderGameTest has the loader and a newer build for it. */
	private void loadedByTheLoader() {
		String expected = System.getProperty("skyblock-planner.expected");
		if (expected == null) return;
		String version = FabricLoader.getInstance().getModContainer("skyblock-planner").orElseThrow().getMetadata().getVersion().getFriendlyString();
		check(version.equals(expected), "The loader took version " + version);
		check(!Files.exists(FabricLoader.getInstance().getConfigDir().resolve("skyblock-planner/builds/starting")), "The loader does not know that the game started");
	}

	private void updatesNeedNoClick() {
		JsonObject found = ask("return { button: Boolean(document.getElementById('updateButton')), state: await plannerUpdates.state() };");
		System.out.println("Pages of the planner: " + found);
		check(!found.get("button").getAsBoolean(), "There is still an update button");
	}

	/** Points at the same place of the picture in many sizes, and asks the page where the mouse is. */
	private void mouseIsWhereItLooks() {
		ask("addEventListener('mousemove', (event) => { window.mouseAt = [event.clientX / innerWidth, event.clientY / innerHeight]; }, true); return {};");
		int[][] sizes = {{2560, 1440}, {2540, 1389}, {1366, 768}, {854, 480}, {1920, 1080}};
		int[] guiScales = {3, 3, 2, 0, 0};
		for (int i = 0; i < sizes.length; i++) {
			int guiScale = guiScales[i];
			context.getInput().resizeWindow(sizes[i][0], sizes[i][1]);
			context.runOnClient(client -> {
				client.options.guiScale().set(guiScale);
				client.resizeGui();
			});
			for (int zoom : new int[] {1, 0}) {
				context.runOnClient(client -> app().zoom(zoom));
				settle();
				PageView page = context.computeOnClient(client -> app().planner());
				for (double part : new double[] {0.1, 0.9}) {
					double x = Math.floor(page.width * part);
					double y = Math.floor(page.height * part);
					context.getInput().setCursorPos(page.x + x - 9, page.y + y - 9);
					context.waitTicks(2);
					context.getInput().setCursorPos(page.x + x, page.y + y);
					context.waitTicks(4);
					var at = ask("return { at: window.mouseAt };").getAsJsonArray("at");
					double off = Math.max(Math.abs(at.get(0).getAsDouble() * page.width - x), Math.abs(at.get(1).getAsDouble() * page.height - y));
					String place = sizes[i][0] + "x" + sizes[i][1] + ", zoom " + zoom + ", " + part;
					System.out.println("Mouse at " + place + " is off by " + off);
					check(off <= 2.5, "The mouse is " + off + " pixels off at " + place);
				}
				int[] painted = context.computeOnClient(client -> page.paintedSize());
				check(painted[0] == page.width && painted[1] == page.height, "The page was painted in " + painted[0] + "x" + painted[1]);
			}
		}
	}

	private void everyPageOpens() {
		JsonObject result = ask("""
				const names = [];
				const failed = [];
				addEventListener('error', (event) => failed.push(event.message));
				for (const button of document.querySelectorAll('.side nav button, .side button')) {
					if (!button.textContent.trim() || button.disabled) continue;
					button.click();
					await new Promise((done) => setTimeout(done, 50));
					names.push(button.textContent.trim());
					if (document.querySelector('main').innerText.trim().length < 40) failed.push(names.at(-1) + ' is empty');
				}
				return { names, failed };""");
		int count = result.getAsJsonArray("names").size();
		System.out.println("Opened " + result);
		check(count >= 25, "Only " + count + " pages in the sidebar");
		check(result.getAsJsonArray("failed").isEmpty(), "Pages failed: " + result.get("failed"));
		for (String page : List.of("Kat", "HOTM", "Museum", "Calendar", "Catacombs", "Player")) {
			ask("""
					[...document.querySelectorAll('.side button')].find((b) => b.textContent.toLowerCase().includes(%s.toLowerCase()))?.click();
					return {};""".formatted(new Gson().toJson(page)));
			settle();
			context.takeScreenshot("page-" + page.toLowerCase());
		}
	}

	private void keyboardAndMouse() {
		getsLetters();
		// Typing anywhere goes to the search, and so does Ctrl and F. The next word replaces the last one.
		ask("document.activeElement.blur(); return {};");
		context.getInput().typeChars("hyp");
		settle();
		check(searched().equals("hyp"), "Typing does not open the search: " + searched());
		ask("document.activeElement.blur(); return {};");
		context.getInput().holdControl();
		press(InputConstants.KEY_F);
		context.getInput().releaseControl();
		settle();
		check(ask("return { id: document.activeElement.id };").get("id").getAsString().equals("v7query"), "Ctrl and F does not open the search");
		context.getInput().typeChars("ö");
		settle();
		check(searched().equals("ö"), "Ctrl and F does not select the old search: " + searched());
		ask("document.getElementById('v7query').value = ''; return {};");

		click("#v7query");
		context.getInput().typeChars("diamondx");
		press(InputConstants.KEY_BACKSPACE);
		settle();
		String typed = ask("return { text: document.getElementById('v7query').value };").get("text").getAsString();
		check(typed.equals("diamond"), "Typing does not work: " + typed);
		context.takeScreenshot("search");

		// Ctrl and A selects the text, so the next letters replace it. Enter opens the first result.
		context.getInput().holdControl();
		press(InputConstants.KEY_A);
		context.getInput().releaseControl();
		context.getInput().typeChars("hyperion");
		settle();
		typed = ask("return { text: document.getElementById('v7query').value };").get("text").getAsString();
		check(typed.equals("hyperion"), "Ctrl and A does not work: " + typed);
		press(InputConstants.KEY_RETURN);
		settle();
		check(ask("return { title: document.querySelector('main').innerText };").get("title").getAsString().contains("Hyperion"), "Enter does not open the result");

		// Opens the recipe and pins it. The game shows what is missing.
		ask("document.getElementById('v7query').value = ''; state.selected = 'Titanium Drill DR-X555'; page = 'recipe'; render(); return {};");
		settle();
		click("#pinRecipe");
		waitFor("the pin", 30, client -> app().pins().contains("Titanium Drill DR-X555"));
		settle();
		context.takeScreenshot("recipe");

		// The question of a page, and the list of a drop-down menu.
		ask("setTimeout(() => { window.answer = confirm('Reset only this recipe?'); }, 2000); return {};");
		waitFor("the question", 30, client -> client.gui.screen() instanceof ConfirmScreen);
		context.takeScreenshot("question");
		context.clickScreenButton("gui.yes");
		context.waitForScreen(PlannerScreen.class);
		getsLetters();
		check(ask("return { answer: window.answer };").get("answer").getAsBoolean(), "The page got no answer");
		ask("document.getElementById('nucleusNav')?.click(); [...document.querySelectorAll('.side button')].find((b) => /nucleus/i.test(b.textContent))?.click(); return {};");
		settle();
		click("#nucItem");
		settle();
		context.takeScreenshot("list");
		press(InputConstants.KEY_RETURN);
	}

	/** Most links of the planner are for a new window, which the game's browser does not have. */
	private void links() {
		List<String> opened = new java.util.concurrent.CopyOnWriteArrayList<>();
		context.runOnClient(client -> PageEvents.opener = link -> opened.add(link.toString()));
		String[][] links = {{"https://example.com/new-window", "_blank"}, {"https://example.com/same-window", ""}};
		for (String[] link : links) {
			ask("""
					const a = document.createElement('a');
					a.id = 'testLink'; a.href = %s; a.target = %s; a.textContent = 'Link';
					a.style.cssText = 'position:fixed;left:45%%;top:45%%;z-index:99999;padding:30px;background:red';
					document.body.append(a);
					return {};""".formatted(new Gson().toJson(link[0]), new Gson().toJson(link[1])));
			click("#testLink");
			waitFor("the link " + link[0], 20, client -> opened.contains(link[0]));
			ask("document.getElementById('testLink').remove(); return {};");
		}
		ask("window.open('https://example.com/opened'); return {};");
		waitFor("window.open", 20, client -> opened.contains("https://example.com/opened"));
		check(opened.size() == 3, "Links were opened more than once: " + opened);
		check(ask("return { here: !!document.getElementById('v7query') };").get("here").getAsBoolean(), "The planner went away");
		context.runOnClient(client -> PageEvents.opener = link -> Blaze3D.openUri(link));
	}

	private void timerAndPopups() {
		JsonObject key = ask("return await plannerPlayers.saveKey('not a key');");
		check(key.get("code").getAsString().equals("bad-key"), "The page and the mod do not understand each other: " + key);
		click("#timerButton");
		ask("await plannerNotifications.show([{ title: 'Dark Auction', text: 'In 5 min' }], false); return {};");
		settle();
		context.takeScreenshot("timer");
	}

	private void sizes() {
		context.getInput().resizeWindow(854, 480);
		settle();
		context.takeScreenshot("small-window");
		context.getInput().resizeWindow(2540, 1370);
		settle();
		context.takeScreenshot("large-window");
		context.getInput().resizeWindow(1920, 1080);
		int before = context.computeOnClient(client -> app().planner().width);
		context.getInput().holdControl();
		press(InputConstants.KEY_MINUS);
		context.getInput().releaseControl();
		settle();
		context.takeScreenshot("zoomed-out");
		check(context.computeOnClient(client -> app().planner().width) <= before, "The planner did not get smaller");
		context.runOnClient(client -> app().zoom(0));
	}

	private void openings() {
		context.runOnClient(client -> client.player.connection.sendCommand("sp hyperion"));
		context.waitForScreen(PlannerScreen.class);
		settle();
		context.takeScreenshot("command");
		check(ask("return { text: document.getElementById('v7query').value };").get("text").getAsString().equals("hyperion"), "/sp did not search");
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

	/** Everything on the screen for the overlays. The screenshots show how they look. */
	private void overlays() {
		Overlays overlays = app().overlays();
		check(opensWithRightShift(), "The planner does not open");
		ask("document.getElementById('settings').open = true; document.getElementById('overlaySettings').scrollIntoView({ block: 'center' }); return {};");
		settle();
		context.takeScreenshot("overlay-settings-button");
		click("#overlaySettings");
		context.waitForScreen(OverlayScreen.class);
		settle();
		context.takeScreenshot("overlays");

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
		context.takeScreenshot("overlays-changed");
		clickControl("TIMER on");
		check(!overlays.shown(Overlays.Kind.TIMER) && overlays.shown(Overlays.Kind.PINS), "The timer was not turned off alone");
		context.takeScreenshot("overlays-timer-off");
		press(InputConstants.KEY_ESCAPE);
		context.waitForScreen(PlannerScreen.class);
		close();
		settle();
		context.takeScreenshot("playing-changed-overlays");

		context.runOnClient(client -> client.player.connection.sendCommand("sp overlays"));
		context.waitForScreen(OverlayScreen.class);
		context.waitTicks(2);
		clickControl("TIMER on");
		clickControl("all");
		for (Overlays.Kind kind : Overlays.Kind.values()) check(!overlays.shown(kind) && overlays.on(kind), kind + " was not turned off with all");
		clickControl("done");
		context.waitFor(client -> client.gui.screen() == null);
		settle();
		context.takeScreenshot("playing-without-overlays");

		context.runOnClient(client -> client.player.connection.sendCommand("sp overlays"));
		context.waitForScreen(OverlayScreen.class);
		context.waitTicks(2);
		clickControl("all");
		for (Overlays.Kind kind : Overlays.Kind.values()) clickControl(kind + " reset");
		check(place(Overlays.Kind.PINS).equals(before), "The pins did not go back");
		check(!overlays.ownBackground(Overlays.Kind.TIMER), "The timer's background was not reset");
		context.getInput().resizeWindow(854, 480);
		settle();
		context.takeScreenshot("overlays-small-window");
		context.getInput().resizeWindow(1920, 1080);
		close();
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

	/** In the settings of the planner. */
	private void choosesTheKey() {
		ask("document.getElementById('settings').open = true; return {};");
		click("#openKey");
		settle();
		check(openKey().contains("Press a key"), "The planner does not wait for a key: " + openKey());
		context.takeScreenshot("choose-key");
		press(InputConstants.KEY_ESCAPE);
		check(openKey().equals("Right Shift"), "Escape did not keep the key: " + openKey());
		click("#openKey");
		settle();
		press(InputConstants.KEY_K);
		check(openKey().equals("K"), "The key was not changed: " + openKey());
		context.takeScreenshot("chosen-key");
		close();
		check(!opensWith(InputConstants.KEY_RSHIFT), "The old key still opens the planner");
		check(opensWith(InputConstants.KEY_K), "The new key does not open the planner");
		close();
		// Held down a bit too long, the key should not type its letter into the search.
		context.getInput().holdKey(InputConstants.KEY_K);
		context.waitForScreen(PlannerScreen.class);
		context.getInput().typeChars("kkk");
		settle();
		check(searched().isEmpty(), "The key that opens the planner is typed into the search: " + searched());
		context.getInput().releaseKey(InputConstants.KEY_K);
		context.waitTicks(2);
		context.getInput().typeChars("k");
		settle();
		check(searched().equals("k"), "Typing after opening does not search: " + searched());
		ask("document.getElementById('v7query').value = ''; return {};");
		close();
		bind(InputConstants.UNKNOWN);
		check(opensWith(InputConstants.KEY_K), "The new key is gone after another mod removed it");
		ask("document.getElementById('settings').open = true; return {};");
		click("#openKeyReset");
		settle();
		check(openKey().equals("Right Shift"), "The key was not reset: " + openKey());
		ask("document.getElementById('settings').open = false; return {};");
	}

	private String searched() {
		return ask("return { text: document.getElementById('v7query').value };").get("text").getAsString();
	}

	private String openKey() {
		context.waitTicks(4);
		return ask("await new Promise((done) => setTimeout(done, 300)); return { text: document.getElementById('openKey').textContent };").get("text").getAsString();
	}

	/** Only gradlew runLoaderGameTest has a folder like the one of the desktop planner. */
	private void sharesWithTheApp() {
		if (System.getProperty("skyblock-planner.desktop") == null) return;
		SharedProgress shared = new SharedProgress(SharedProgress.desktopFolder());
		String key = "verplent-mining-planner-v2";
		check(app().pins().contains("Divan's Drill"), "The pin of the app is missing: " + app().pins());
		waitFor("the game's pin in the file", 30, client -> shared.read().getAsJsonObject("data").get(key).getAsString().contains("\"Titanium Drill DR-X555\",")
				|| shared.read().getAsJsonObject("data").get(key).getAsString().contains(",\"Titanium Drill DR-X555\"]"));
		close();
		JsonObject data = shared.read().getAsJsonObject("data");
		JsonObject state = new Gson().fromJson(data.get(key).getAsString(), JsonObject.class);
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

	// ---- Helpers ----

	private static PlannerApp app() {
		return PlannerClient.app();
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

	/** The letters of a test always arrive. Those of a real keyboard only do while the game has asked the system for them. */
	private void getsLetters() {
		// With GLFW, before 26.3, the game always gets them.
		//? if >=26.3
		check(context.computeOnClient(client -> SDLKeyboard.SDL_TextInputActive(client.getWindow().handle())), "The planner would not get letters from a real keyboard");
	}

	/** The ticks of a test can be much shorter than in the game, but the browser needs real time. */
	private void waitFor(String what, int seconds, Predicate<Minecraft> condition) {
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
		while (!context.computeOnClient(condition::test)) {
			check(System.nanoTime() < end, "Waited too long for " + what);
			context.waitTick();
		}
	}

	private void settle() {
		long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1200);
		waitFor("time to pass", 60, client -> System.nanoTime() > end);
	}

	/** Runs the script in the planner's page and returns its result. */
	private JsonObject ask(String script) {
		String id = "result" + ++answers;
		CompletableFuture<JsonObject> answer = new CompletableFuture<>();
		context.runOnClient(client -> app().planner().executeJavaScript("""
				(async () => {
					let result;
					try { result = await (async () => { %s })(); } catch (error) { result = { error: String(error) }; }
					const box = document.createElement('pre');
					box.textContent = '%s:' + JSON.stringify(result) + ':end';
					box.className = 'test-result';
					document.body.append(box);
				})();""".formatted(script, id), PageServer.ORIGIN, 0));
		waitFor("an answer to " + script, 60, client -> {
			if (answer.isDone()) return true;
			app().planner().getText(text -> {
				int start = text.indexOf(id + ":");
				int end = text.indexOf(":end", start);
				if (start >= 0 && end > 0) answer.complete(new Gson().fromJson(text.substring(start + id.length() + 1, end), JsonObject.class));
			});
			return false;
		});
		context.runOnClient(client -> app().planner().executeJavaScript("document.querySelectorAll('.test-result').forEach((box) => box.remove())", PageServer.ORIGIN, 0));
		JsonObject result = answer.join();
		check(!result.has("error"), script + ": " + result);
		return result;
	}

	/** A real click on the middle of the element. */
	private void click(String element) {
		JsonObject at = ask("""
				const box = document.querySelector(%s).getBoundingClientRect();
				return { x: (box.x + box.width / 2) / innerWidth, y: (box.y + box.height / 2) / innerHeight };""".formatted(new Gson().toJson(element)));
		PageView page = context.computeOnClient(client -> app().planner());
		context.getInput().setCursorPos(page.x + at.get("x").getAsDouble() * page.width, page.y + at.get("y").getAsDouble() * page.height);
		context.waitTicks(2);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
	}
}
