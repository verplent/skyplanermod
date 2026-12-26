package io.github.verplent.skyblockplanner.client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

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

			everyPageOpens();
			keyboardAndMouse();
			timerAndPopups();
			sizes();
			close();
			settle();
			context.takeScreenshot("playing");
			openings();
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
		check(ask("return { answer: window.answer };").get("answer").getAsBoolean(), "The page got no answer");
		ask("document.getElementById('nucleusNav')?.click(); [...document.querySelectorAll('.side button')].find((b) => /nucleus/i.test(b.textContent))?.click(); return {};");
		settle();
		click("#nucItem");
		settle();
		context.takeScreenshot("list");
		press(InputConstants.KEY_RETURN);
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
				return { x: (box.x + box.width / 2) * devicePixelRatio, y: (box.y + box.height / 2) * devicePixelRatio };""".formatted(new Gson().toJson(element)));
		double[] corner = context.computeOnClient(client -> new double[] {app().planner().x, app().planner().y});
		context.getInput().setCursorPos(corner[0] + at.get("x").getAsDouble(), corner[1] + at.get("y").getAsDouble());
		context.waitTicks(2);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
	}
}
