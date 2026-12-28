package io.github.verplent.skyblockplanner.client;

import io.github.verplent.skyblockplanner.Materials;
import io.github.verplent.skyblockplanner.PlannerData;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Shows what the pinned recipes still need at the top left of the game, and the planner's timer and pop-ups. */
final class PinHud {
	private static final int MATERIALS_PER_PIN = 6;

	/** @param icon the item to show in front, or null */
	private record Line(String text, String icon, int color, boolean title) {
	}

	private final PlannerData data;
	private final PlannerApp app;
	private List<Line> lines = List.of();
	private long nextUpdate;

	PinHud(PlannerData data, PlannerApp app) {
		this.data = data;
		this.app = app;
	}

	void draw(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		if (Minecraft.getInstance().gui.screen() instanceof PlannerScreen) return; // It draws the overlays itself.
		Ui ui = new Ui(graphics);
		if (app.showsPins()) drawPins(ui);
		app.drawOverlays(graphics);
		ui.end();
	}

	private void drawPins(Ui ui) {
		// Twice a second is enough, and does not cost any frames.
		long now = System.currentTimeMillis();
		if (now >= nextUpdate) {
			nextUpdate = now + 500;
			lines = update();
		}
		if (lines.isEmpty()) return;
		int row = ui.px(20);
		int pad = ui.px(10);
		int indent = ui.px(22);
		int width = lines.stream().mapToInt(line -> indent + ui.textWidth(line.text, 12, line.title)).max().orElse(0);
		int x = ui.px(8);
		int y = ui.px(8);
		ui.round(x, y, width + 2 * pad, lines.size() * row + pad, ui.px(10), 0xD0141416);
		y += pad / 2;
		for (Line line : lines) {
			if (line.icon != null) ui.icon(data, line.icon, x + pad, y + ui.px(2), ui.px(16));
			ui.text(line.text, x + pad + indent, y + row / 2, 12, line.title, line.color);
			y += row;
		}
	}

	private List<Line> update() {
		List<Line> result = new ArrayList<>();
		List<String> names = app.pins().stream().filter(name -> data.recipe(name) != null).toList();
		for (Materials.Plan plan : Materials.planAll(data, names, Inventory.count(data))) {
			String name = plan.root().name();
			boolean ready = plan.missing().isEmpty();
			PlannerData.Item item = data.items().get(name);
			int color = ready ? Ui.DONE : Ui.tier(item == null ? "COMMON" : item.tier());
			result.add(new Line(name + (ready ? ": ready to make" : ""), name, color, true));
			plan.missing().entrySet().stream().limit(MATERIALS_PER_PIN).forEach(entry -> result.add(
					new Line(String.format(Locale.ROOT, "%,d", entry.getValue()) + " × " + entry.getKey(), entry.getKey(), Ui.TEXT, false)));
			int more = plan.missing().size() - MATERIALS_PER_PIN;
			if (more > 0) result.add(new Line("and " + more + " more", null, Ui.MUTED, false));
		}
		return result;
	}
}
