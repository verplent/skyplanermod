package io.github.verplent.skyblockplanner;

import java.util.HashMap;
import java.util.Map;

/**
 * Values that move over time, by name, for the animations of one screen. A value that is not asked for in a frame is
 * forgotten, so what appears again starts again. Asking more than once in a frame moves it only once, because the
 * planner measures its cards before it draws them.
 */
public final class Motion {
	/** A frame that took longer counts as this long, so that a hitch does not skip an animation. In milliseconds. */
	private static final double LONGEST_FRAME = 50;

	private static boolean on = true;

	private static final class Value {
		double now;
		double target;
		long frame;
	}

	private final Map<Object, Value> values = new HashMap<>();
	private long last;
	private long frame;
	private double passed;

	/** Whether the user wants animations. Without them, everything is at its end at once. */
	public static boolean on() {
		return on;
	}

	public static void on(boolean wanted) {
		on = wanted;
	}

	/** Starts a frame. @param nanos the time of System.nanoTime() */
	public void frame(long nanos) {
		passed = frame == 0 ? 0 : Math.clamp((nanos - last) / 1e6, 0, LONGEST_FRAME);
		last = nanos;
		long before = frame++;
		values.values().removeIf(value -> value.frame < before);
	}

	/** How long this frame takes, in milliseconds. */
	public double passed() {
		return passed;
	}

	/** Moves evenly to the target, and would take that many milliseconds from 0 to 1. @param first where it starts */
	public double toward(Object name, double target, double millis, double first) {
		return step(name, target, first, now -> approach(now, target, passed / millis));
	}

	/** Like {@link #toward}, for something that is only there while it is drawn: from 0 to 1. */
	public double appear(Object name, double millis) {
		return toward(name, 1, millis, 0);
	}

	/** How far a light is on, from 0 to 1. One that is off needs no memory, like the many buttons that the mouse is not over. */
	public double glow(Object name, boolean lit, double millis) {
		return lit || values.containsKey(name) ? toward(name, lit ? 1 : 0, millis, 0) : 0;
	}

	/** Follows the target, fast at first and then slower. Starts at the target. */
	public double follow(Object name, double target, double millis) {
		return step(name, target, target, now -> follow(now, target, millis, passed));
	}

	private double step(Object name, double target, double first, java.util.function.DoubleUnaryOperator move) {
		if (!on) return target;
		Value value = values.get(name);
		if (value == null) {
			value = new Value();
			value.now = first;
			value.frame = frame;
			values.put(name, value);
		} else if (value.frame != frame) {
			value.frame = frame;
			value.now = move.applyAsDouble(value.now);
		}
		value.target = target;
		return value.now;
	}

	/** How many values are on their way, for the debug panel. */
	public int moving() {
		return (int) values.values().stream().filter(value -> value.now != value.target).count();
	}

	/** One step towards the target that does not go past it. */
	public static double approach(double now, double target, double step) {
		if (!on) return target;
		return now < target ? Math.min(target, now + step) : Math.max(target, now - step);
	}

	/** Gets closer to the target by about two thirds in the given time. */
	public static double follow(double now, double target, double millis, double passed) {
		if (!on || Math.abs(target - now) < 0.5) return target;
		return target + (now - target) * Math.exp(-passed / millis);
	}

	// ---- How a movement from 0 to 1 speeds up and slows down ----

	/** Fast at first, then slower. */
	public static double out(double part) {
		double rest = 1 - Math.clamp(part, 0, 1);
		return 1 - rest * rest * rest;
	}

	/** Like {@link #out}, but goes a little too far and comes back. */
	public static double back(double part) {
		double rest = Math.clamp(part, 0, 1) - 1;
		return 1 + 2.4 * rest * rest * rest + 1.4 * rest * rest;
	}

	/** Slow at both ends. */
	public static double both(double part) {
		double p = Math.clamp(part, 0, 1);
		return p * p * (3 - 2 * p);
	}

	/** The color between two ARGB colors. */
	public static int mix(int from, int to, double part) {
		if (part <= 0) return from;
		if (part >= 1) return to;
		int mixed = 0;
		for (int shift = 24; shift >= 0; shift -= 8) {
			int a = from >>> shift & 0xFF;
			int b = to >>> shift & 0xFF;
			mixed |= (int) Math.round(a + (b - a) * part) << shift;
		}
		return mixed;
	}

	/** The color with its opacity multiplied. */
	public static int fade(int color, double part) {
		if (part >= 1) return color;
		return (int) Math.round((color >>> 24) * Math.max(0, part)) << 24 | color & 0xFFFFFF;
	}
}
