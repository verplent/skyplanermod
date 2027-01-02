package io.github.verplent.skyblockplanner.client;

import io.github.verplent.skyblockplanner.Motion;
import java.util.List;
import java.util.Locale;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

/**
 * A small panel with what the mod is doing, to try out a build: its version, what the mod costs per frame and how far the
 * animations are. /sp debug turns it on and off. It is on from the start in a build made with gradlew -Pdebug build.
 */
final class Debug {
	private static boolean on = FabricLoader.getInstance().getModContainer("skyblock-planner")
			.map(mod -> mod.getMetadata().getCustomValue("skyblock-planner:debug")).filter(value -> value.getAsString().equals("true")).isPresent();
	private static String screen = "";
	/** How long the mod draws in a frame, in milliseconds, evened out. */
	private static double cost;

	private Debug() {
	}

	static boolean on() {
		return on;
	}

	static void toggle() {
		on = !on;
	}

	/** Draws it at the bottom left, over everything else. @param start System.nanoTime() when the mod began to draw this frame */
	static void draw(Ui ui, PlannerApp app, long start) {
		if (!on) return;
		cost += ((System.nanoTime() - start) / 1e6 - cost) * 0.05;
		Minecraft client = Minecraft.getInstance();
		String now = client.gui.screen() == null ? "the game" : client.gui.screen().getClass().getSimpleName();
		if (!now.equals(screen)) {
			PlannerApp.LOGGER.info("Debug: from {} to {}", screen, now);
			screen = now;
		}
		PlannerScreen planner = client.gui.screen() instanceof PlannerScreen open ? open : null;
		String version = FabricLoader.getInstance().getModContainer("skyblock-planner").orElseThrow().getMetadata().getVersion().getFriendlyString();
		List<String> lines = List.of(
				"Planner " + version + " (debug)",
				client.getFps() + " FPS, planner " + String.format(Locale.ROOT, "%.2f ms", cost),
				"Screen: " + now + (planner == null ? "" : ", " + planner.page()),
				"Open: " + (planner != null ? percent(planner.opened()) : app.leaving() != null ? percent(app.leaving().opened()) + ", closing" : "no"),
				"Animations: " + (!Motion.on() ? "off" : app.motion.moving() + (planner == null ? 0 : planner.motion.moving()) + " moving"),
				"/sp debug hides this");
		int row = ui.px(17);
		int pad = ui.px(10);
		int width = lines.stream().mapToInt(line -> ui.textWidth(line, 12, false)).max().orElse(0) + 2 * pad;
		int height = lines.size() * row + 2 * pad;
		int x = ui.px(8);
		int y = ui.height - height - ui.px(8);
		ui.round(x, y, width, height, ui.px(8), 0xD0000000);
		for (int i = 0; i < lines.size(); i++) {
			ui.text(lines.get(i), x + pad, y + pad + i * row + row / 2, 12, i == 0, i == 0 ? Ui.ACCENT : i == lines.size() - 1 ? Ui.MUTED : Ui.TEXT);
		}
	}

	private static String percent(double part) {
		return Math.round(part * 100) + "%";
	}
}
