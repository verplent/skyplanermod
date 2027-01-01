package io.github.verplent.skyblockplanner.client;

import io.github.verplent.skyblockplanner.Motion;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The desktop planner's themes. Like its theme files, a theme swaps the colors of Ember for its own, and leaves the
 * colors of items, rarities and powders alone. Glass makes the planner see-through, so the game shows behind it.
 */
final class Theme {
	/** What the settings keep. */
	static final class Look {
		String theme = "ember";
		int opacity = 35;
		/** The hue of the glass, or -1 for its default blue. */
		int hue = -1;
	}

	static final List<String> NAMES = List.of("ember", "burgundy", "glass");
	/** The hues to choose from for the glass, like points on the desktop's color wheel. */
	static final List<Integer> HUES = List.of(-1, 25, 60, 95, 145, 190, 250, 300, 340);

	/**
	 * The Ember colors of the desktop's theme files, each with what Burgundy and Glass make of it: N a dark
	 * neutral, A the accent, L light text, O the text on the accent.
	 */
	private static final String TONES = "1a1009LO 27221fNN 28201aNN 2a221dNN 2b2826NN 2c241fNN 34271eNN 39291cAA 39291fAA 3a281dAA 3a2e26NN 3b3734NN 422d20AA "
			+ "4a3d34NN 4e4540NN 504137NN 504236NN 513522AA 554133NN 60442fNN 674631AA 69503aNN 8a5a3aAA 9c623dAA d85b19AA e36a22AA e6c3a7LL ff7928AA "
			+ "ff8735AA ff8b38AA ff963fAA ff9a53AA ff9d52AA ff9f5bAA ffad70AA ffb479LL ffb57dAA ffba87LL ffbb87LL ffbf95LL ffc080LL ffc084AA ffc08eLL "
			+ "ffc18eLL ffc197LL ffc49cLL ffc59bLL ffc69dLL ffdabdLL "
			// Ember colors of the mod that the desktop's files do not have.
			+ "ff9d57AA ffa05cAA a0401aAA ffb37aLL 1b1209LO";

	private static Look look = new Look();
	private static Map<Integer, Integer> swap = Map.of();

	private Theme() {
	}

	static Look look() {
		return look;
	}

	static void load(PlannerApp app) {
		Look loaded = app.settings().get("theme", Look.class);
		use(loaded == null ? new Look() : loaded);
	}

	static void change(PlannerApp app, Look next) {
		use(next);
		app.save("theme", look);
	}

	private static void use(Look next) {
		if (!NAMES.contains(next.theme)) next.theme = "ember";
		next.opacity = Math.clamp(next.opacity, 5, 100);
		if (!HUES.contains(next.hue)) next.hue = -1;
		look = next;
		swap = switch (next.theme) {
			case "burgundy" -> burgundy();
			case "glass" -> glass(next.opacity / 100.0, next.hue);
			default -> Map.of();
		};
	}

	/** The color to draw for an Ember color. Its own see-through part is kept. */
	static int map(int color) {
		if (swap.isEmpty()) return color;
		Integer to = swap.get(color & 0xFFFFFF);
		if (to == null) return color;
		int alpha = (color >>> 24) * (to >>> 24) / 255;
		return alpha << 24 | to & 0xFFFFFF;
	}

	/** The color between two Ember colors, for something that changes from one to the other. */
	static int mix(int from, int to, double part) {
		// At the ends it stays an Ember color, which is changed when it is drawn.
		return part <= 0 ? from : part >= 1 ? to : Motion.mix(map(from), map(to), part);
	}

	private static Map<Integer, Integer> tones(int neutral, int accent, int light, int onAccent) {
		Map<Integer, Integer> map = new HashMap<>();
		for (String tone : TONES.split(" ")) {
			int color = Integer.parseInt(tone.substring(0, 6), 16);
			map.put(color, switch (tone.charAt(7)) {
				case 'N' -> neutral;
				case 'A' -> accent;
				case 'L' -> light;
				default -> onAccent;
			});
		}
		return map;
	}

	private static Map<Integer, Integer> burgundy() {
		Map<Integer, Integer> map = tones(0xFF242426, 0xFF580823, 0xFFF1F1F3, 0xFFF1F1F3);
		map.put(0xFF9D57, 0xFF6E0E2E);
		map.put(0xFFA05C, 0xFF6E0E2E);
		// Chosen and pressed parts: the mod's darker accents.
		map.put(0x482A19, 0xFF3D0A1B);
		map.put(0x6A4220, 0xFF580823);
		map.put(0x5A3A24, 0xFF580823);
		map.put(0x3A2D26, 0xFF3A0B1C);
		map.put(0x2A1C12, 0xFF2A0A15);
		return map;
	}

	private static Map<Integer, Integer> glass(double opacity, int hue) {
		int pane;
		int popup;
		int accent;
		if (hue < 0) {
			pane = 0x0D121C;
			popup = 0x141B28;
			accent = 0x8FD3FF;
		} else {
			pane = oklch(0.36, 0.15, hue);
			popup = oklch(0.27, 0.09, hue);
			accent = oklch(0.84, 0.13, hue);
		}
		Map<Integer, Integer> map = tones(0x14FFFFFF, 0xFF000000 | accent, 0xFFF4F9FF, 0xFF08131F);
		int window = alpha(opacity) | pane;
		int card = alpha(opacity * 0.6) | pane;
		int menu = alpha(Math.max(0.72, opacity)) | popup;
		for (int color : new int[] {0x101011, 0x101012, 0x0E0E10}) map.put(color, window);
		map.put(0x141416, 0x1F000000);
		for (int color : new int[] {0x19191B, 0x17171A, 0x1A1A1C, 0x1A1A1A}) map.put(color, card);
		for (int color : new int[] {0x1C1C1F, 0x1C1C20}) map.put(color, menu);
		for (int color : new int[] {0x1E1E21, 0x1F1F22, 0x202023, 0x212124, 0x222225, 0x26262A}) map.put(color, 0x14FFFFFF);
		for (int color : new int[] {0x29292D, 0x2A2A2E, 0x2A2A2F, 0x2B2B30, 0x2C2C31}) map.put(color, 0x1FFFFFFF);
		map.put(0x131315, 0x2E000000);
		for (int color : new int[] {0x303034, 0x39393D, 0x3A3A40, 0x373737}) map.put(color, 0x2BFFFFFF);
		for (int color : new int[] {0x404045, 0x424247, 0x434348, 0x45454C, 0x4A4A50}) map.put(color, 0x4DFFFFFF);
		map.put(0xF1F1F3, 0xFFF7FAFF);
		map.put(0xA5A5AD, 0xFFCBD5E3);
		map.put(0xCFCFD5, 0xFFE1E8F2);
		map.put(0xD3D3D9, 0xFFE1E8F2);
		map.put(0xC5C5CE, 0xFFD5DEEA);
		map.put(0xFF9D57, 0xFF000000 | accent);
		map.put(0xFFA05C, 0xFF000000 | accent);
		map.put(0x482A19, 0x40000000 | accent);
		map.put(0x6A4220, 0x60000000 | accent);
		map.put(0x5A3A24, 0x80000000 | accent);
		map.put(0x3A2D26, 0x30000000 | accent);
		map.put(0x2A1C12, 0x20000000 | accent);
		return map;
	}

	private static int alpha(double share) {
		return (int) Math.round(Math.clamp(share, 0, 1) * 255) << 24;
	}

	/** A color of the OKLCH space, which the desktop's color wheel uses, as sRGB. */
	static int oklch(double light, double chroma, double hue) {
		double a = chroma * Math.cos(Math.toRadians(hue));
		double b = chroma * Math.sin(Math.toRadians(hue));
		double l = Math.pow(light + 0.3963377774 * a + 0.2158037573 * b, 3);
		double m = Math.pow(light - 0.1055613458 * a - 0.0638541728 * b, 3);
		double s = Math.pow(light - 0.0894841775 * a - 1.2914855480 * b, 3);
		double[] linear = {4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s, -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
				-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s};
		int out = 0;
		for (double channel : linear) {
			double c = Math.clamp(channel, 0, 1);
			double srgb = c <= 0.0031308 ? 12.92 * c : 1.055 * Math.pow(c, 1 / 2.4) - 0.055;
			out = out << 8 | (int) Math.round(srgb * 255);
		}
		return out;
	}

	static String label(String name) {
		return Character.toUpperCase(name.charAt(0)) + name.substring(1);
	}
}
