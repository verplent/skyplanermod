package io.github.verplent.skyblockplanner.client;

import io.github.verplent.skyblockplanner.Materials;
import io.github.verplent.skyblockplanner.PlannerData;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

/** Shows what the pinned recipes still need over the game, at the top left unless it was moved, and the planner's timer and pop-ups. */
final class PinHud {
	private static final int MATERIALS_PER_PIN = 6;

	/** @param icon the item to show in front, or null */
	private record Line(String text, String icon, int color, boolean title) {
	}

	/** What the settings show while nothing is pinned. */
	private static final List<Line> EXAMPLE = List.of(
			new Line("Titanium Drill DR-X655", "Titanium Drill DR-X655", Ui.tier("LEGENDARY"), true),
			new Line("5,120 × Sludge Juice", "Sludge Juice", Ui.TEXT, false),
			new Line("Your pinned items show up here", null, Ui.MUTED, false));

	private final PlannerData data;
	private final PlannerApp app;
	private List<Line> lines = List.of();
	private long nextUpdate;
	/** What the lines were made of. */
	private List<String> pinned;
	private Map<String, Long> carried;

	PinHud(PlannerData data, PlannerApp app) {
		this.data = data;
		this.app = app;
	}

	void draw(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Screen screen = Minecraft.getInstance().gui.screen();
		if (screen instanceof PlannerScreen || screen instanceof OverlayScreen) return; // They draw the overlays themselves.
		Ui ui = new Ui(graphics);
		if (app.overlays().shown(Overlays.Kind.PINS)) drawPins(ui, false);
		app.drawOverlays(ui, false, -1, -1);
		ui.end();
	}

	/**
	 * @param example whether to show an example when there are no pins
	 * @return where they are, or null if there is nothing to show
	 */
	Rectangle drawPins(Ui ui, boolean example) {
		// Twice a second is enough, and does not cost any frames.
		long now = System.currentTimeMillis();
		if (now >= nextUpdate) {
			nextUpdate = now + 500;
			update();
		}
		List<Line> lines = this.lines.isEmpty() && example ? EXAMPLE : this.lines;
		if (lines.isEmpty()) return null;
		int row = ui.px(20);
		int pad = ui.px(10);
		int indent = ui.px(22);
		int width = lines.stream().mapToInt(line -> indent + ui.textWidth(line.text, 12, line.title)).max().orElse(0);
		Overlays overlays = app.overlays();
		Rectangle place = new Rectangle(width + 2 * pad, lines.size() * row + pad);
		int x = place.x = overlays.x(Overlays.Kind.PINS, place.width, ui.width, ui.px(8));
		int y = place.y = overlays.y(Overlays.Kind.PINS, place.height, ui.height, ui.px(8));
		ui.round(x, y, place.width, place.height, ui.px(10), overlays.background(Overlays.Kind.PINS));
		boolean shadow = overlays.opacity(Overlays.Kind.PINS) < 50;
		y += pad / 2;
		for (Line line : lines) {
			if (line.icon != null) ui.icon(data, line.icon, x + pad, y + ui.px(2), ui.px(16));
			ui.text(line.text, x + pad + indent, y + row / 2, 12, line.title, line.color, shadow);
			y += row;
		}
		return place;
	}

	/** For the test that measures it. */
	void recount() {
		pinned = null;
		update();
	}

	private void update() {
		List<String> names = app.pins().stream().filter(name -> data.recipe(name) != null).toList();
		Map<String, Long> counts = names.isEmpty() ? Map.of() : Inventory.count(data);
		if (names.equals(pinned) && counts.equals(carried)) return;
		pinned = names;
		carried = counts;
		lines = lines(names, counts);
	}

	private List<Line> lines(List<String> names, Map<String, Long> counts) {
		List<Line> result = new ArrayList<>();
		for (Materials.Plan plan : Materials.planAll(data, names, counts)) {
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
