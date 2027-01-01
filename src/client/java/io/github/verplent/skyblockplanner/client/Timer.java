package io.github.verplent.skyblockplanner.client;

import io.github.verplent.skyblockplanner.Motion;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/**
 * The planner's timer, like js/timer.js of the desktop planner. Scrolling over the hours, minutes or seconds changes
 * them while it stands still. When the time is up, it rings for half a minute and shows a pop-up.
 */
final class Timer {
	/** Something of the timer to click on or scroll over, in pixels of the window. */
	record Control(String name, Rectangle place) {
	}

	static final int WIDTH = 268;
	static final int HEIGHT = 116;
	private static final int MAX = 99 * 3600 + 59 * 60 + 59;
	private static final long RING_MILLIS = 30_000;
	private static final long BEEP_MILLIS = 1200;
	private static final String LENGTH = "timerSeconds";
	private static final String OPEN = "timerOpen";

	private final PlannerApp app;
	/** What Reset goes back to, in seconds. */
	private int length;
	/** What the bar at the bottom counts as full. */
	private double full;
	/** While the timer stands still, in seconds. */
	private double left;
	/** While it runs, in milliseconds of the clock, or -1. */
	private long endsAt = -1;
	/** Running or paused, so not a fresh timer. */
	private boolean started;
	/** While it rings, or -1. */
	private long ringsUntil = -1;
	private long nextBeep;
	private List<Control> controls = List.of();

	Timer(PlannerApp app) {
		this.app = app;
		Integer saved = app.settings().get(LENGTH, Integer.class);
		length = saved != null && saved > 0 && saved <= MAX ? saved : 300;
		full = left = length;
	}

	boolean open() {
		return Boolean.TRUE.equals(app.settings().get(OPEN, Boolean.class));
	}

	void toggleOpen() {
		app.save(OPEN, !open());
		if (!open()) reset();
	}

	boolean running() {
		return endsAt >= 0;
	}

	boolean ringing() {
		return ringsUntil >= 0;
	}

	double remaining() {
		return endsAt < 0 ? left : Math.max(0, (endsAt - System.currentTimeMillis()) / 1000.0);
	}

	/** Called every tick, also while the planner is closed. */
	void tick() {
		long now = System.currentTimeMillis();
		if (running() && now >= endsAt) finish();
		if (ringing()) {
			if (now >= ringsUntil) {
				reset();
			} else if (now >= nextBeep) {
				nextBeep = now + BEEP_MILLIS;
				beep();
			}
		}
	}

	private static void beep() {
		var sounds = Minecraft.getInstance().getSoundManager();
		sounds.play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.5f));
	}

	private void finish() {
		endsAt = -1;
		left = 0;
		ringsUntil = System.currentTimeMillis() + RING_MILLIS;
		nextBeep = 0;
		app.note("Timer", "The time is up");
	}

	/** Start, pause, resume, or stop the ringing. */
	void toggle() {
		if (ringing()) {
			reset();
		} else if (running()) {
			left = remaining();
			endsAt = -1;
		} else if (left > 0) {
			if (!started) full = left;
			started = true;
			endsAt = System.currentTimeMillis() + Math.round(left * 1000);
		}
	}

	void reset() {
		ringsUntil = -1;
		endsAt = -1;
		started = false;
		left = full = length;
	}

	/** @param unit 0 for hours, 1 for minutes, 2 for seconds */
	void change(int unit, int steps) {
		if (running() || ringing()) return;
		int step = unit == 0 ? 3600 : unit == 1 ? 60 : 1;
		int seconds = (int) Math.ceil(left);
		length = Math.clamp(seconds + steps * step, 1, MAX);
		app.save(LENGTH, length);
		started = false;
		left = full = length;
	}

	/** The text of the main button. */
	String action() {
		return ringing() ? "Stop" : running() ? "Pause" : started ? "Resume" : "Start";
	}

	List<Control> controls() {
		return controls;
	}

	// ---- Drawing, in pixels of the window ----

	void draw(Ui ui, Rectangle place, int background, boolean shadow, double mouseX, double mouseY) {
		List<Control> next = new ArrayList<>();
		int pad = ui.px(16);
		ui.round(place.x, place.y, place.width, place.height, ui.px(12), ringing() ? ringColor() : background);
		int seconds = (int) Math.ceil(remaining());
		String[] parts = {Integer.toString(seconds / 3600), String.format("%02d", seconds / 60 % 60), String.format("%02d", seconds % 60)};
		int x = place.x + pad;
		int middle = place.y + ui.px(34);
		String[] units = {"hours", "minutes", "seconds"};
		for (int i = 0; i < parts.length; i++) {
			if (i > 0) x = ui.text(":", x + ui.px(4), middle, 14, true, Ui.MUTED, shadow) + ui.px(4);
			int start = x;
			x = ui.text(parts[i], x, middle, 14, true, Ui.TEXT, shadow);
			next.add(new Control(units[i], new Rectangle(start - ui.px(2), middle - ui.px(14), x - start + ui.px(4), ui.px(28))));
		}

		int buttonY = place.y + ui.px(62);
		int bx = place.x + pad;
		bx = button(ui, next, "toggle", action(), bx, buttonY, true, mouseX, mouseY) + ui.px(8);
		bx = button(ui, next, "reset", "Reset", bx, buttonY, false, mouseX, mouseY);
		int close = ui.px(24);
		Rectangle closePlace = new Rectangle(place.x + place.width - pad - close, place.y + pad - ui.px(4), close, close);
		if (closePlace.contains(mouseX, mouseY)) ui.round(closePlace.x, closePlace.y, close, close, close / 2, 0x40FFFFFF);
		ui.text("x", closePlace.x + ui.px(9), (int) closePlace.getCenterY(), 14, true, Ui.MUTED, shadow);
		next.add(new Control("close", closePlace));

		int bar = ui.px(4);
		int barWidth = place.width - 2 * pad;
		double share = full <= 0 ? 0 : Math.min(1, remaining() / full);
		ui.round(place.x + pad, place.y + place.height - pad - bar, barWidth, bar, bar / 2, 0x40FFFFFF);
		if (share > 0) ui.round(place.x + pad, place.y + place.height - pad - bar, Math.max(bar, (int) (barWidth * share)), bar, bar / 2, Ui.ACCENT);
		controls = next;
	}

	/** It pulses with every beep. */
	private int ringColor() {
		if (!Motion.on()) return 0xF0A0401A;
		double part = Math.clamp((nextBeep - System.currentTimeMillis()) / (double) BEEP_MILLIS, 0, 1);
		return Theme.mix(0xF0A0401A, 0xF0FF8B38, 0.6 * part * part);
	}

	private static int button(Ui ui, List<Control> next, String name, String text, int x, int y, boolean main, double mouseX, double mouseY) {
		int w = ui.textWidth(text, 12, true) + ui.px(24);
		int h = ui.px(28);
		Rectangle place = new Rectangle(x, y, w, h);
		boolean over = place.contains(mouseX, mouseY);
		int color = main ? (over ? 0xFFFF9D57 : Ui.ACCENT) : (over ? 0xFF3A3A40 : 0xFF2A2A2E);
		ui.round(x, y, w, h, ui.px(7), color);
		ui.text(text, x + ui.px(12), y + h / 2, 12, true, main ? 0xFF1A1A1A : Ui.TEXT);
		next.add(new Control(name, place));
		return x + w;
	}

	/** @return whether the click was for the timer */
	boolean click(double mouseX, double mouseY) {
		for (Control control : controls) {
			if (!control.place.contains(mouseX, mouseY)) continue;
			switch (control.name) {
				case "toggle" -> toggle();
				case "reset" -> reset();
				case "close" -> toggleOpen();
				default -> {
					return true; // The numbers only scroll.
				}
			}
			return true;
		}
		return false;
	}

	/** @return whether the mouse was over one of the numbers */
	boolean scroll(double mouseX, double mouseY, double amount) {
		String[] units = {"hours", "minutes", "seconds"};
		for (Control control : controls) {
			for (int i = 0; i < units.length; i++) {
				if (control.name.equals(units[i]) && control.place.contains(mouseX, mouseY)) {
					change(i, (int) Math.signum(amount));
					return true;
				}
			}
		}
		return false;
	}
}
