package io.github.verplent.skyblockplanner.client;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

/**
 * Measures what the mod itself adds to a frame, without the game's own drawing: the time and the memory for the overlays
 * and for each page of the planner. Run it with SKYBLOCK_PLANNER_FRAMES=1 ./gradlew :26.3:runClientGameTest
 */
final class FrameTimes {
	/** @param micros the middle of all frames @param slowest the slowest of a hundred @param bytes what one frame allocates */
	record Cost(double micros, double slowest, long bytes, int elements, int texts) {
	}

	private static final int WARM_UP = 400;
	private static final int FRAMES = 400;

	private FrameTimes() {
	}

	/** Draws the same thing many times on the game's thread, into a state that is never shown. */
	static Cost measure(ClientGameTestContext context, int warmUp, int frames, Consumer<GuiGraphicsExtractor> drawing) {
		return context.computeOnClient(client -> {
			var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
			GuiRenderState state = new GuiRenderState();
			long[] times = new long[frames];
			long bytes = 0;
			for (int i = -warmUp; i < frames; i++) {
				state.reset();
				GuiGraphicsExtractor graphics = new GuiGraphicsExtractor(client, state, 0, 0);
				long before = threads.getCurrentThreadAllocatedBytes();
				long start = System.nanoTime();
				drawing.accept(graphics);
				if (i < 0) continue;
				times[i] = System.nanoTime() - start;
				bytes += threads.getCurrentThreadAllocatedBytes() - before;
			}
			int[] counts = new int[2];
			state.forEachElement(element -> counts[0]++, GuiRenderState.TraverseRange.ALL);
			state.forEachText(text -> counts[1]++);
			java.util.Arrays.sort(times);
			return new Cost(times[frames / 2] / 1000.0, times[frames * 99 / 100] / 1000.0, bytes / frames, counts[0], counts[1]);
		});
	}

	static Cost hud(ClientGameTestContext context, int warmUp, int frames) {
		return measure(context, warmUp, frames, graphics -> PlannerClient.hud().draw(graphics, DeltaTracker.ZERO));
	}

	private static void log(String name, Cost cost) {
		System.out.printf(Locale.ROOT, "[Frame times] %-22s %8.0f µs, slowest %8.0f µs, %7d KB, %5d shapes, %4d texts%n", name, cost.micros, cost.slowest,
				cost.bytes / 1024, cost.elements, cost.texts);
	}

	static void run(ClientGameTestContext context) {
		context.getInput().resizeWindow(1920, 1080);
		context.waitTicks(5);
		PlannerApp app = PlannerClient.app();
		context.runOnClient(client -> app.save("pins", List.of()));
		context.waitTicks(20);
		log("game, nothing pinned", hud(context, WARM_UP, FRAMES));
		context.runOnClient(client -> app.save("pins", List.of("Divan's Drill", "Titanium Drill DR-X655", "Hyperion")));
		context.waitTicks(20);
		log("game, 3 pins", hud(context, WARM_UP, FRAMES));
		context.runOnClient(client -> {
			if (!app.timer().open()) app.timer().toggleOpen();
		});
		log("game, pins and timer", hud(context, WARM_UP, FRAMES));
		// A full count of the pins, which happens every now and then between two frames.
		log("counting the pins", measure(context, 200, 200, graphics -> PlannerClient.hud().recount()));
		log("a tick", measure(context, 200, 1000, graphics -> app.tick()));

		context.runOnClient(client -> client.gui.setScreen(new PlannerScreen(app)));
		context.waitTicks(5);
		page(context, "library", screen -> screen.show(PlannerScreen.Page.LIBRARY));
		page(context, "library, 1,000 shown", screen -> screen.showMore(1000));
		page(context, "pinned", screen -> screen.show(PlannerScreen.Page.PINNED));
		page(context, "recipe", screen -> screen.openItem("Divan's Drill"));
		page(context, "item", screen -> screen.openEntry("SCATHA;4"));
		page(context, "hotm", screen -> screen.show(PlannerScreen.Page.HOTM));
		page(context, "settings", screen -> screen.show(PlannerScreen.Page.SETTINGS));
		for (String key : List.of("MINING", "sources")) page(context, "guide " + key, screen -> screen.openGuide(key));
		for (String key : List.of("speed", "accessories", "calendar", "mobs")) {
			page(context, "trail " + key, screen -> {
				if (screen.trailPage.has(key)) screen.openTrail(key);
			});
		}
		for (String key : List.of("home", "museum", "kat", "dye")) page(context, key, screen -> screen.openExtra(key));
		context.runOnClient(client -> client.gui.setScreen(null));
	}

	private static void page(ClientGameTestContext context, String name, Consumer<PlannerScreen> open) {
		context.runOnClient(client -> open.accept((PlannerScreen) client.gui.screen()));
		context.waitTicks(3);
		log(name, measure(context, 60, 60, graphics -> ((PlannerScreen) Minecraft.getInstance().gui.screen()).extractRenderState(graphics, 0, 0, 0)));
	}
}
