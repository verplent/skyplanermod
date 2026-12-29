package io.github.verplent.skyblockplanner.client;

import io.github.verplent.skyblockplanner.Settings;
import java.io.IOException;

/** What the user has chosen for the things that the mod shows over the game: on or off, the place and the background. */
final class Overlays {
	enum Kind {
		PINS("Pinned items", "pins", 82),
		TIMER("Timer", "timer", 90),
		NOTES("Pop-ups", "notes", 95);

		final String title;
		/** What its settings start with. */
		private final String key;
		private final int normalOpacity;

		Kind(String title, String key, int normalOpacity) {
			this.title = title;
			this.key = key;
			this.normalOpacity = normalOpacity;
		}
	}

	/** All of them are dark, so that the light text stays readable. The first one is the normal one. */
	static final int[] COLORS = {0x141416, 0x000000, 0x4A0D22, 0x14233F, 0x12301F, 0x2A1A40};
	private static final String ALL = "overlays";

	private final Settings settings;

	Overlays(Settings settings) {
		this.settings = settings;
	}

	/** The switch for all of them together. */
	boolean allOn() {
		return !Boolean.FALSE.equals(settings.get(ALL, Boolean.class));
	}

	void allOn(boolean on) {
		save(ALL, on);
	}

	/** The overlay's own switch. */
	boolean on(Kind kind) {
		return !Boolean.FALSE.equals(settings.get(kind.key + "Overlay", Boolean.class));
	}

	void on(Kind kind, boolean on) {
		save(kind.key + "Overlay", on);
	}

	/** Whether it is shown while playing. */
	boolean shown(Kind kind) {
		return allOn() && on(kind);
	}

	/** In percent. */
	int opacity(Kind kind) {
		Integer opacity = settings.get(kind.key + "Opacity", Integer.class);
		return opacity == null ? kind.normalOpacity : Math.clamp(opacity, 0, 100);
	}

	void opacity(Kind kind, int percent) {
		save(kind.key + "Opacity", Math.clamp(percent, 0, 100));
	}

	/** Without the opacity. */
	int color(Kind kind) {
		Integer color = settings.get(kind.key + "Color", Integer.class);
		return color == null ? COLORS[0] : color & 0xFFFFFF;
	}

	void color(Kind kind, int color) {
		save(kind.key + "Color", color);
	}

	/** The color with the opacity. */
	int background(Kind kind) {
		return Math.round(opacity(kind) * 2.55f) << 24 | color(kind);
	}

	/** Whether the background was changed. The timer and the pop-ups have that of the planner's theme until then. */
	boolean ownBackground(Kind kind) {
		return settings.get(kind.key + "Opacity", Integer.class) != null || settings.get(kind.key + "Color", Integer.class) != null;
	}

	/**
	 * Where it starts in one direction, in pixels. Saved is the share of the free space before it, so that it stays at
	 * the edge that it was moved to when the window or the overlay changes its size.
	 */
	int x(Kind kind, int size, int window, int normal) {
		return place(settings.get(kind.key + "X", Float.class), size, window, normal);
	}

	int y(Kind kind, int size, int window, int normal) {
		return place(settings.get(kind.key + "Y", Float.class), size, window, normal);
	}

	private static int place(Float share, int size, int window, int normal) {
		int free = Math.max(0, window - size);
		return share == null ? Math.clamp(normal, 0, free) : Math.round(free * Math.clamp(share, 0, 1));
	}

	void move(Kind kind, int x, int y, int width, int height, int windowWidth, int windowHeight) {
		save(kind.key + "X", Math.clamp(x / (float) Math.max(1, windowWidth - width), 0, 1));
		save(kind.key + "Y", Math.clamp(y / (float) Math.max(1, windowHeight - height), 0, 1));
	}

	/** Back to the normal place and background. */
	void reset(Kind kind) {
		for (String name : new String[] {"X", "Y", "Opacity", "Color"}) save(kind.key + name, null);
	}

	private void save(String name, Object value) {
		try {
			settings.set(name, value);
		} catch (IOException e) {
			PlannerApp.LOGGER.error("The settings could not be saved", e);
		}
	}
}
