package io.github.verplent.skyblockplanner.client;

import io.github.verplent.skyblockplanner.Motion;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.verplent.skyblockplanner.client.Overlays.Kind;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleConsumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** The settings of the overlays. Shows all of them over the game, to drag them around, and a panel for the rest. */
final class OverlayScreen extends Screen implements PlannerApp.Leaving {
	/** Something in the panel to click on. The action gets how far to the right it was clicked, from 0 to 1. */
	private record Control(String name, Rectangle place, boolean slider, DoubleConsumer action) {
	}

	private final PlannerApp app;
	private final PinHud pins;
	private final Overlays overlays;
	private final boolean fromPlanner;
	private final Map<Kind, Rectangle> places = new EnumMap<>(Kind.class);
	private List<Control> controls = List.of();
	private Rectangle panel = new Rectangle();
	/** How far the user has moved the panel away from the middle. */
	private int movedX;
	private int movedY;
	private final Motion motion = new Motion();
	/** How far the panel has opened, from 0 to 1. */
	private double opened;
	private boolean closing;
	private double mouseX;
	private double mouseY;
	/** What the mouse holds: a slider, an overlay or the panel. */
	private Control slider;
	private Kind dragged;
	private boolean panelDragged;
	/** Where in the overlay the mouse holds it. */
	private int holdX;
	private int holdY;

	OverlayScreen(PlannerApp app, PinHud pins, boolean fromPlanner) {
		super(Component.literal("SkyBlock Planner overlays"));
		this.app = app;
		this.pins = pins;
		this.overlays = app.overlays();
		this.fromPlanner = fromPlanner;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	protected void init() {
		closing = false;
	}

	@Override
	public void removed() {
		closing = true;
		mouseX = mouseY = -1;
		app.leave(this);
	}

	@Override
	public boolean drawLeaving(Ui ui) {
		drawPanel(ui);
		return opened > 0;
	}

	@Override
	public double opened() {
		return opened;
	}

	@Override
	public void onClose() {
		PlannerClient.closedWithEscape();
		minecraft.gui.setScreen(fromPlanner ? new PlannerScreen(app) : null);
	}

	/** For the test: the middle of a control, in pixels of the window. */
	int[] middle(String name) {
		Rectangle place = controls.stream().filter(control -> control.name.equals(name)).findFirst().orElseThrow().place;
		return new int[] {(int) place.getCenterX(), (int) place.getCenterY()};
	}

	Rectangle place(Kind kind) {
		return new Rectangle(places.get(kind));
	}

	// ---- Drawing ----

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int x, int y, float delta) {
		// The game stays as it is, to see how the overlays look on it.
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float delta) {
		super.extractRenderState(graphics, x, y, delta);
		long start = System.nanoTime();
		Ui ui = new Ui(graphics);
		app.motion.frame(System.nanoTime());
		places.put(Kind.PINS, pins.drawPins(ui, true));
		places.put(Kind.TIMER, app.drawTimer(ui, true, -1, -1));
		places.put(Kind.NOTES, app.drawNotes(ui, true, -1, -1));
		Kind marked = dragged != null ? dragged : overPanel() ? null : under();
		for (Kind kind : Kind.values()) {
			Rectangle place = places.get(kind);
			if (!overlays.shown(kind)) {
				ui.round(place.x, place.y, place.width, place.height, ui.px(10), 0xB0000000);
				String text = kind.title + ": off";
				ui.text(text, (int) place.getCenterX() - ui.textWidth(text, 12, true) / 2, (int) place.getCenterY(), 12, true, Ui.TEXT);
			}
			ui.outline(place, kind == marked ? Ui.ACCENT : 0x80FFFFFF);
		}
		drawPanel(ui);
		Debug.draw(ui, app, start);
		ui.end();
	}

	private void drawPanel(Ui ui) {
		motion.frame(System.nanoTime());
		opened = Motion.approach(opened, closing ? 0 : 1, motion.passed() / (closing ? PlannerScreen.CLOSE : PlannerScreen.OPEN));
		int pad = ui.px(18);
		int row = ui.px(36);
		int w = ui.px(608);
		int h = pad * 2 + row * (Kind.values().length + 3) - ui.px(8);
		movedX = Math.clamp(movedX, -Math.max(0, (ui.width - w) / 2), Math.max(0, (ui.width - w) / 2));
		movedY = Math.clamp(movedY, -Math.max(0, (ui.height - h) / 2), Math.max(0, (ui.height - h) / 2));
		int x = (ui.width - w) / 2 + movedX;
		int y = (ui.height - h) / 2 + movedY;
		panel = new Rectangle(x, y, w, h);
		if (opened < 1) ui.layer(Motion.out(opened), 0, ui.px(16) * (1 - Motion.out(opened)), 0.9 + 0.1 * Motion.back(opened), panel.getCenterX(), panel.getCenterY());
		ui.box(x, y, w, h, ui.px(12), Ui.CARD, Ui.EDGE);

		List<Control> next = new ArrayList<>();
		int left = x + pad;
		int switches = left + ui.px(110);
		int sliders = switches + ui.px(66);
		int colors = sliders + ui.px(184);
		int right = x + w - pad;
		int middle = y + pad + row / 2 - ui.px(4);
		ui.text("Overlays over the game", left, middle, 14, true, Ui.TEXT);
		int width = ui.px(36);
		boolean all = overlays.allOn();
		toggle(ui, next, "all", right - width, middle, all, () -> overlays.allOn(!all));
		String label = all ? "All on" : "All off";
		ui.text(label, right - width - ui.px(10) - ui.textWidth(label, 12, false), middle, 12, false, Ui.MUTED);

		middle += row;
		ui.text("Shown", switches, middle, 12, false, Ui.MUTED);
		ui.text("Background", sliders, middle, 12, false, Ui.MUTED);
		ui.text("Color", colors, middle, 12, false, Ui.MUTED);
		for (Kind kind : Kind.values()) {
			middle += row;
			ui.text(kind.title, left, middle, 12, true, all ? Ui.TEXT : Ui.MUTED);
			boolean on = overlays.on(kind);
			toggle(ui, next, kind + " on", switches, middle, on, () -> overlays.on(kind, !on));
			slider(ui, next, kind, sliders, middle);
			for (int i = 0; i < Overlays.COLORS.length; i++) {
				int color = Overlays.COLORS[i];
				int size = ui.px(18);
				int at = colors + i * ui.px(23);
				ui.box(at, middle - size / 2, size, size, size / 2, 0xFF000000 | color, overlays.color(kind) == color ? Ui.ACCENT : 0xFF6A6A72);
				next.add(new Control(kind + " color " + i, new Rectangle(at, middle - size / 2, size, size), false, part -> {
					overlays.color(kind, color);
				}));
			}
			button(ui, next, kind + " reset", "Reset", right, middle, () -> {
				overlays.reset(kind);
			});
		}
		middle += row + ui.px(4);
		ui.text("Drag the overlays to move them. This box can be dragged too.", left, middle, 12, false, Ui.MUTED);
		button(ui, next, "done", "Done", right, middle, this::onClose);
		if (ui.layered()) ui.endLayer();
		controls = next;
	}

	private void toggle(Ui ui, List<Control> next, String name, int x, int middle, boolean on, Runnable action) {
		int w = ui.px(36);
		int h = ui.px(20);
		int y = middle - h / 2;
		int gap = ui.px(3);
		int knob = h - 2 * gap;
		double way = Motion.both(motion.toward(name, on ? 1 : 0, 160, on ? 1 : 0));
		ui.round(x, y, w, h, h / 2, Theme.mix(0xFF45454C, Ui.ACCENT, way));
		ui.round(x + gap + (int) Math.round((w - 2 * gap - knob) * way), y + gap, knob, knob, knob / 2, Ui.TEXT);
		next.add(new Control(name, new Rectangle(x, y, w, h), false, part -> action.run()));
	}

	private void slider(Ui ui, List<Control> next, Kind kind, int x, int middle) {
		int w = ui.px(124);
		int line = ui.px(4);
		int knob = ui.px(14);
		int percent = overlays.opacity(kind);
		int at = Math.round(w * percent / 100f);
		ui.round(x, middle - line / 2, w, line, line / 2, 0xFF45454C);
		ui.round(x, middle - line / 2, at, line, line / 2, Ui.ACCENT);
		ui.round(x + at - knob / 2, middle - knob / 2, knob, knob, knob / 2, Ui.TEXT);
		ui.text(percent + "%", x + w + ui.px(12), middle, 12, false, Ui.TEXT);
		next.add(new Control(kind + " opacity", new Rectangle(x, middle - ui.px(12), w, ui.px(24)), true, part -> {
			overlays.opacity(kind, (int) Math.round(part * 100));
		}));
	}

	private void button(Ui ui, List<Control> next, String name, String text, int right, int middle, Runnable action) {
		int w = ui.textWidth(text, 12, true) + ui.px(20);
		int h = ui.px(26);
		Rectangle place = new Rectangle(right - w, middle - h / 2, w, h);
		ui.box(place.x, place.y, w, h, ui.px(7), 0xFF2A2A2E, Theme.mix(0xFF434348, Ui.ACCENT, motion.glow("lit:" + name, place.contains(mouseX, mouseY), 110)));
		ui.text(text, place.x + ui.px(10), middle, 12, true, Ui.TEXT);
		next.add(new Control(name, place, false, part -> action.run()));
	}

	// ---- Mouse ----

	private boolean overPanel() {
		return panel.contains(mouseX, mouseY);
	}

	/** The overlay under the mouse, or null. The last one is drawn on top. */
	private Kind under() {
		Kind found = null;
		for (Kind kind : Kind.values()) {
			if (places.containsKey(kind) && places.get(kind).contains(mouseX, mouseY)) found = kind;
		}
		return found;
	}

	private void slide() {
		slider.action.accept(Math.clamp((mouseX - slider.place.x) / slider.place.width, 0, 1));
	}

	@Override
	public void mouseMoved(double x, double y) {
		double oldX = mouseX;
		double oldY = mouseY;
		mouseX = PlannerScreen.pixelsX(x);
		mouseY = PlannerScreen.pixelsY(y);
		if (slider != null) {
			slide();
		} else if (dragged != null) {
			Rectangle place = places.get(dragged);
			var window = minecraft.getWindow();
			overlays.move(dragged, (int) mouseX - holdX, (int) mouseY - holdY, place.width, place.height, window.getWidth(), window.getHeight());
		} else if (panelDragged) {
			movedX += (int) Math.round(mouseX - oldX);
			movedY += (int) Math.round(mouseY - oldY);
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
		mouseX = PlannerScreen.pixelsX(event.x());
		mouseY = PlannerScreen.pixelsY(event.y());
		for (Control control : controls) {
			if (!control.place.contains(mouseX, mouseY)) continue;
			if (control.slider) {
				slider = control;
				slide();
			} else {
				control.action.accept(0);
			}
			return true;
		}
		if (overPanel()) {
			panelDragged = true;
			return true;
		}
		dragged = under();
		if (dragged == null) return false;
		holdX = (int) mouseX - places.get(dragged).x;
		holdY = (int) mouseY - places.get(dragged).y;
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		slider = null;
		dragged = null;
		panelDragged = false;
		return true;
	}
}
