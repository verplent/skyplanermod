package io.github.verplent.skyblockplanner.client;

import io.github.verplent.skyblockplanner.Motion;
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
	private static final double FLASH = 1100;
	private static final double SHOW = 260;
	/** The items that were just collected, with how long ago in milliseconds. */
	private final Map<String, Double> flashes = new java.util.HashMap<>();
	/** What was missing of each item when the lines were made. */
	private Map<String, Long> missing = Map.of();

	PinHud(PlannerData data, PlannerApp app) {
		this.data = data;
		this.app = app;
	}

	void draw(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Screen screen = Minecraft.getInstance().gui.screen();
		// The planner's screens draw the overlays themselves.
		boolean overlays = !(screen instanceof PlannerScreen || screen instanceof OverlayScreen);
		if (!overlays && app.leaving() == null) return;
		long start = System.nanoTime();
		Ui ui = new Ui(graphics);
		app.drawLeaving(ui);
		if (!overlays) {
			ui.end();
			return;
		}
		app.motion.frame(System.nanoTime());
		if (app.overlays().shown(Overlays.Kind.PINS)) drawPins(ui, false);
		app.drawOverlays(ui, false, -1, -1);
		Debug.draw(ui, app, start);
		PlannerClient.cases().draw(ui, screen);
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
		double part = Motion.out(app.motion.appear("pins", SHOW));
		// It grows and shrinks with its lines.
		int shownWidth = (int) Math.round(app.motion.follow("pins width", place.width, 70));
		int shownHeight = (int) Math.round(app.motion.follow("pins height", place.height, 70));
		boolean moving = part < 1 || shownWidth != place.width || shownHeight != place.height;
		if (moving) {
			ui.layer(part, (x + place.width / 2 < ui.width / 2 ? -1 : 1) * ui.px(24) * (1 - part), 0);
			ui.scissor(x, y, shownWidth, shownHeight);
		}
		ui.round(x, y, shownWidth, shownHeight, ui.px(10), overlays.background(Overlays.Kind.PINS));
		boolean shadow = overlays.opacity(Overlays.Kind.PINS) < 50;
		y += pad / 2;
		for (Line line : lines) {
			Double since = flashes.get(line.icon);
			if (since != null) ui.round(x + ui.px(4), y + 1, place.width - ui.px(8), row - 2, ui.px(5), Motion.fade(0x8079EB95, 1 - Motion.both(since / FLASH)));
			if (line.icon != null) ui.icon(data, line.icon, x + pad, y + ui.px(2), ui.px(16));
			ui.text(line.text, x + pad + indent, y + row / 2, 12, line.title, line.color, shadow);
			y += row;
		}
		if (moving) {
			ui.endScissor();
			ui.endLayer();
		}
		flashes.replaceAll((name, since) -> since + app.motion.passed());
		flashes.values().removeIf(since -> since >= FLASH);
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
		boolean samePins = names.equals(pinned);
		pinned = names;
		carried = counts;
		List<Materials.Plan> plans = Materials.planAll(data, names, counts);
		lines = lines(plans);
		Map<String, Long> before = missing;
		missing = new java.util.HashMap<>();
		for (Materials.Plan plan : plans) {
			plan.missing().forEach((name, count) -> missing.merge(name, count, Long::sum));
			missing.put(READY + plan.root().name(), plan.missing().isEmpty() ? 0L : 1L);
		}
		if (!samePins || !Motion.on()) return;
		// Less of it is missing than before, or everything for a pin is there.
		before.forEach((name, count) -> {
			if (missing.getOrDefault(name, 0L) < count) flashes.put(name.startsWith(READY) ? name.substring(READY.length()) : name, 0.0);
		});
	}

	private static final String READY = "ready:";


	private List<Line> lines(List<Materials.Plan> plans) {
		List<Line> result = new ArrayList<>();
		for (Materials.Plan plan : plans) {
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
