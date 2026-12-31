package io.github.verplent.skyblockplanner.client;

import static io.github.verplent.skyblockplanner.client.PlannerScreen.ACCENT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.EDGE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.HOVER;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.MUTED;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.SURFACE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.TEXT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.TITLE;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.verplent.skyblockplanner.client.PlannerScreen.Control;
import io.github.verplent.skyblockplanner.client.Ui.Weight;
import java.awt.Rectangle;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;

/** The desktop planner's Dye Planner: mix armor, pick a piece, apply a dye and turn the preview. */
final class DyePage {
	/** The dyes, armor sets, colors and helmet skins of the desktop planner. */
	private record Data(List<Dye> dyes, List<String> sets, Map<String, String> base, Map<String, List<List<Object>>> skins) {
	}

	/** a: its color, b: the second color of an animated dye. */
	private record Dye(String n, String a, String b) {
	}

	/** What the page keeps. */
	static final class Saved {
		List<Part> parts;
	}

	static final class Part {
		String set = "Armor of Divan";
		String dye = "";
		String skin = "";
		int variant = 1;

		Part() {
		}

		Part(String set) {
			this.set = set;
		}
	}

	private static final List<String> SLOTS = List.of("Helmet", "Chestplate", "Leggings", "Boots");
	private static final Pattern WORN = Pattern.compile("(Helmet|Mask|Eye|Froggles|Boots|Pants|Sweater)$");
	private static final Pattern NO_DYE = Pattern.compile("Armor of Divan|Dragon Armor|Wither Armor|Necron|Storm|Goldor|Maxor|Helmet$|Mask$|Eye$|Froggles");
	/** The boxes of the model: slot, middle x and y, width, height and depth, in the desktop's pixels. */
	private static final int[][] CUBES = {{0, 0, -122, 88, 88, 88}, {1, 0, -24, 88, 104, 46}, {1, -64, -24, 38, 104, 44}, {1, 64, -24, 38, 104, 44},
			{2, -23, 62, 42, 70, 44}, {2, 23, 62, 42, 70, 44}, {3, -23, 114, 43, 34, 48}, {3, 23, 114, 43, 34, 48}};
	private static final String[][] FILTERS = {{"all", "All"}, {"static", "Static"}, {"animated", "Animated"}};
	private static final String[][] LINKS = {{"Community Wiki • Dyes", "https://hypixelskyblock.minecraft.wiki/w/Dyes"},
			{"Community Wiki • Armor", "https://hypixelskyblock.minecraft.wiki/w/Armor"},
			{"Community Wiki • Divan skins", "https://hypixelskyblock.minecraft.wiki/w/Armor_of_Divan"},
			{"Hypixel public item API", "https://api.hypixel.net/v2/resources/skyblock/items"}};
	private static final int TEAL = 0xFF6EE1D5;

	private static Data data;

	private final PlannerScreen s;
	private final Kit kit;
	private final Saved saved;
	private int selected = -1;
	private double yaw = -25;
	private double pitch = 10;
	private String filter = "all";
	private String query = "";
	private String notice = "";
	/** Armor of Hypixel's live item list, once loaded: name, category, color and material. */
	private List<JsonObject> apiItems = List.of();

	DyePage(PlannerScreen screen, Kit kit) {
		this.s = screen;
		this.kit = kit;
		Saved loaded = screen.app.settings().get("dyes", Saved.class);
		this.saved = loaded == null ? new Saved() : loaded;
		if (saved.parts == null || saved.parts.size() != 4 || saved.parts.stream().anyMatch(part -> part == null || part.set == null)) reset("Armor of Divan");
		for (Part part : saved.parts) {
			if (part.dye == null) part.dye = "";
			if (part.skin == null) part.skin = "";
		}
	}

	private static Data data() {
		if (data == null) {
			try (InputStream in = DyePage.class.getResourceAsStream("/planner-data/dyes.json")) {
				if (in == null) throw new IOException("Missing dyes.json");
				data = new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), Data.class);
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}
		return data;
	}

	// ---- For the game test ----

	List<Part> parts() {
		return saved.parts;
	}

	int selected() {
		return selected;
	}

	double yaw() {
		return yaw;
	}

	private void reset(String set) {
		saved.parts = new ArrayList<>();
		for (int i = 0; i < 4; i++) saved.parts.add(new Part(set));
	}

	private void save() {
		s.app.save("dyes", saved);
	}

	private int px(double size) {
		return s.ui.px(size);
	}

	// ---- Colors ----

	private static int rgb(String hex) {
		return 0xFF000000 | Integer.parseInt(hex.substring(1), 16);
	}

	private int baseColor(Part part) {
		for (JsonObject item : apiItems) {
			if (!part.set.equals(string(item, "name"))) continue;
			String color = string(item, "color");
			if (color != null && color.matches("\\d+,\\d+,\\d+")) {
				String[] c = color.split(",");
				return 0xFF000000 | Math.clamp(Integer.parseInt(c[0]), 0, 255) << 16 | Math.clamp(Integer.parseInt(c[1]), 0, 255) << 8 | Math.clamp(Integer.parseInt(c[2]), 0, 255);
			}
		}
		String base = data().base().get(part.set);
		return base != null ? rgb(base) : 0xFF788899;
	}

	private Dye dye(String name) {
		for (Dye dye : data().dyes()) if (dye.n().equals(name)) return dye;
		return null;
	}

	/** The color of a piece at this time: an animated dye goes back and forth between its two colors. */
	private int color(Part part, long time) {
		Dye dye = dye(part.dye);
		if (dye == null || dye.a() == null) return baseColor(part);
		if (dye.b() == null) return rgb(dye.a());
		double k = (1 - Math.cos(time / 850.0)) / 2;
		int a = rgb(dye.a());
		int b = rgb(dye.b());
		int out = 0xFF000000;
		for (int shift : new int[] {16, 8, 0}) out |= (int) Math.round((a >> shift & 255) * (1 - k) + (b >> shift & 255) * k) << shift;
		return out;
	}

	private static int shade(int color, double light) {
		int out = color & 0xFF000000;
		for (int shift : new int[] {16, 8, 0}) out |= Math.min(255, (int) Math.round((color >> shift & 255) * light)) << shift;
		return out;
	}

	private boolean canDye(int i) {
		Part part = saved.parts.get(i);
		if (i == 0 && (!part.skin.isEmpty() || NO_DYE.matcher(part.set).find())) return false;
		if (i == 0) {
			for (JsonObject item : apiItems) if (part.set.equals(string(item, "name")) && "SKULL_ITEM".equals(string(item, "material"))) return false;
		}
		return true;
	}

	private List<String> options(int i) {
		List<String> list = new ArrayList<>();
		for (String set : data().sets()) {
			boolean worn = WORN.matcher(set).find();
			boolean fits = i == 0 && set.matches(".*(Helmet|Mask|Eye|Froggles)$") || i == 3 && set.endsWith("Boots") || i == 2 && set.endsWith("Pants")
					|| i == 1 && set.endsWith("Sweater");
			if (!worn || fits) list.add(set);
		}
		List<String> extra = new ArrayList<>();
		for (JsonObject item : apiItems) {
			if (SLOTS.get(i).toUpperCase(Locale.ROOT).equals(string(item, "category")) && !list.contains(string(item, "name"))) extra.add(string(item, "name"));
		}
		extra.sort(Comparator.naturalOrder());
		list.addAll(extra);
		return new ArrayList<>(new LinkedHashSet<>(list));
	}

	private static String string(JsonObject item, String key) {
		JsonElement value = item.get(key);
		return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
	}

	private static List<Kit.Choice> choices(List<String> names) {
		return names.stream().map(name -> new Kit.Choice(name, name)).toList();
	}

	// ---- The page ----

	int draw(int x, int y, int w) {
		Ui ui = s.ui;
		ui.text("Cosmetics", x, y + px(8), 12, Weight.MEDIUM, MUTED);
		y += px(20);
		int box = px(42);
		ui.box(x, y, box, box, px(8), SURFACE, EDGE);
		ui.icon(s.library.navIcon("Dye Planner"), x + px(5), y + px(5), px(32));
		ui.text("Dye Planner", x + box + px(10), y + box / 2, 28, Weight.BOLD, TITLE);
		y += box + px(6);
		y = kit.paragraph("Mix armor, select a piece, apply a dye, rotate the preview. Cosmetic mock-up; not a game inventory editor.", x, y, w, 14, Weight.REGULAR,
				MUTED) + px(20);
		int gap = px(16);
		if (w >= px(760)) {
			int leftW = (w - gap) * 21 / 41;
			int rightW = w - gap - leftW;
			int left = kit.card(x, y, leftW, top -> outfit(x + px(20), top, leftW - px(40)));
			int right = kit.card(x + leftW + gap, y, rightW, top -> dyes(x + leftW + gap + px(20), top, rightW - px(40)));
			y = Math.max(left, right) + gap;
		} else {
			y = kit.card(x, y, w, top -> outfit(x + px(20), top, w - px(40))) + gap;
			y = kit.card(x, y, w, top -> dyes(x + px(20), top, w - px(40))) + gap;
		}
		return kit.card(x, y, w, top -> sources(x + px(20), top, w - px(40)));
	}

	private int outfit(int x, int y, int w) {
		Ui ui = s.ui;
		// The set for all four pieces, and a reset.
		int resetW = ui.textWidth("Reset outfit", 13, Weight.MEDIUM) + px(24);
		ui.text("Armor set", x, y + px(25), 14, Weight.REGULAR, TEXT);
		int labelW = ui.textWidth("Armor set", 14, Weight.REGULAR) + px(10);
		kit.select("dye-set", null, choices(data().sets()), saved.parts.get(1).set, x + labelW, y + px(5), w - labelW - resetW - px(8), set -> {
			reset(set);
			save();
		});
		kit.smallButton("~dye-reset", "Reset outfit", x + w - resetW, y + px(7), false, () -> {
			reset("Armor of Divan");
			selected = -1;
			save();
		});
		y += px(56);

		// The model, turned with the mouse.
		int stageH = px(370);
		Rectangle stage = new Rectangle(x, y, w, stageH);
		ui.box(x, y, w, stageH, px(12), 0xFF14222E, 0xFF344858);
		ui.round(x + w / 2 - w * 3 / 10, y + px(40), w * 3 / 5, stageH - px(80), px(140), 0x18355566);
		ui.text("DRAG TO ROTATE • 360°", x + px(12), y + px(18), 11, Weight.MEDIUM, MUTED);
		ui.round(x + w / 5, y + stageH - px(42), w * 3 / 5, px(40), px(20), 0x33000000);
		if (!ui.dry) model(x + w / 2, y + stageH * 51 / 100, stageH);
		s.next.add(new Control("~dye-stage", stage, () -> {
			double startYaw = yaw;
			double startPitch = pitch;
			double[] moved = {0, 0};
			s.dragging = (dx, dy) -> {
				moved[0] += dx / (px(100) / 100.0);
				moved[1] += dy / (px(100) / 100.0);
				yaw = startYaw + moved[0] * 0.8;
				pitch = Math.clamp(startPitch - moved[1] * 0.35, -35, 35);
			};
		}));
		y += stageH + px(9);
		Rectangle left = kit.smallButton("~dye-left", "‹ 45°", x, y, false, () -> yaw -= 45);
		Rectangle front = kit.smallButton("~dye-front", "Front", left.x + left.width + px(8), y, false, () -> {
			yaw = 0;
			pitch = 0;
		});
		kit.smallButton("~dye-right", "45° ›", front.x + front.width + px(8), y, false, () -> yaw += 45);
		y += px(36) + px(12);

		// The four pieces.
		int gap = px(8);
		int cellW = (w - gap) / 2;
		int cellH = px(8) + px(36) + px(6) + px(41) + px(5) + px(18) + px(8);
		for (int i = 0; i < 4; i++) {
			int index = i;
			Part part = saved.parts.get(i);
			int cx = x + i % 2 * (cellW + gap);
			int cy = y + i / 2 * (cellH + gap);
			boolean on = selected == i;
			ui.box(cx, cy, cellW, cellH, px(10), 0xFF17171A, on ? ACCENT : EDGE);
			Rectangle pick = new Rectangle(cx + px(8), cy + px(8), cellW - px(16), px(36));
			ui.box(pick.x, pick.y, pick.width, pick.height, px(9), s.overContent(pick) ? HOVER : SURFACE, EDGE);
			ui.box(pick.x + px(10), pick.y + px(6), px(25), px(24), px(5), color(part, 0), 0x55FFFFFF);
			ui.text(SLOTS.get(i), pick.x + px(44), (int) pick.getCenterY(), 14, Weight.MEDIUM, TEXT);
			s.next.add(new Control("~dye-slot:" + i, pick, () -> selected = index));
			List<String> names = new ArrayList<>();
			names.add(part.set);
			names.addAll(options(i));
			kit.select("dye-piece:" + i, null, choices(new ArrayList<>(new LinkedHashSet<>(names))), part.set, cx + px(8), pick.y + pick.height + px(6), cellW - px(16),
					set -> {
						saved.parts.set(index, new Part(set));
						selected = index;
						save();
					});
			ui.text(ui.cut(part.dye.isEmpty() ? "Original / neutral preview" : part.dye, cellW - px(16), 12, Weight.REGULAR), cx + px(8),
					cy + cellH - px(8) - px(9), 12, Weight.REGULAR, MUTED);
		}
		y += 2 * cellH + gap + px(12);

		// The helmet's skins.
		ui.fill(x, y, w, Math.max(1, px(1)), EDGE);
		y += px(10);
		y = kit.title("Helmet skins", x, y);
		Part helmet = saved.parts.getFirst();
		List<List<Object>> skins = data().skins().getOrDefault(helmet.set, List.of());
		List<String> names = new ArrayList<>();
		names.add("Original helmet");
		for (List<Object> skin : skins) names.add((String) skin.getFirst());
		if (!helmet.skin.isEmpty() && !names.contains(helmet.skin)) names.add(helmet.skin);
		y = kit.select("dye-skin", null, choices(names), helmet.skin.isEmpty() ? names.getFirst() : helmet.skin, x, y, w, name -> {
			helmet.skin = name.equals("Original helmet") ? "" : name;
			helmet.variant = 1;
			if (!helmet.skin.isEmpty()) helmet.dye = "";
			save();
		});
		if (helmet.skin.isEmpty()) {
			return kit.small(skins.isEmpty() ? "No verified skin in the offline catalog for this helmet." : "Choose a compatible catalog skin.", x, y + px(4), w);
		}
		int count = 1;
		for (List<Object> skin : skins) if (skin.getFirst().equals(helmet.skin)) count = ((Number) skin.get(1)).intValue();
		List<String> variants = new ArrayList<>();
		for (int i = 1; i <= count; i++) variants.add("Variant " + i);
		y = kit.select("dye-variant", null, choices(variants), "Variant " + helmet.variant, x, y, w, name -> {
			helmet.variant = Integer.parseInt(name.substring("Variant ".length()));
			save();
		});
		y = kit.small("Variant numbers are placeholders until authentic variant textures are available. No invented colors.", x, y + px(4), w);
		return kit.small("Original texture unavailable — neutral placeholder.", x, y + px(4), w);
	}

	/** The model: boxes turned and drawn in perspective, the far faces first. */
	private void model(int middleX, int middleY, int stageH) {
		double scale = px(100) / 100.0;
		double perspective = 800;
		double cy = Math.cos(Math.toRadians(yaw));
		double sy = Math.sin(Math.toRadians(yaw));
		double cp = Math.cos(Math.toRadians(pitch));
		double sp = Math.sin(Math.toRadians(pitch));
		long time = System.currentTimeMillis();
		record Face(double[][] points, double depth, int color) {
		}
		List<Face> faces = new ArrayList<>();
		// The faces of a box: their corners as -1 or 1 on each axis, and their light.
		int[][][] sides = {{{-1, -1, 1}, {1, -1, 1}, {1, 1, 1}, {-1, 1, 1}}, {{1, -1, -1}, {-1, -1, -1}, {-1, 1, -1}, {1, 1, -1}},
				{{-1, -1, -1}, {-1, -1, 1}, {-1, 1, 1}, {-1, 1, -1}}, {{1, -1, 1}, {1, -1, -1}, {1, 1, -1}, {1, 1, 1}},
				{{-1, -1, -1}, {1, -1, -1}, {1, -1, 1}, {-1, -1, 1}}, {{-1, 1, 1}, {1, 1, 1}, {1, 1, -1}, {-1, 1, -1}}};
		double[] lights = {1, 0.76, 0.72, 0.72, 1.22, 0.57};
		for (int[] cube : CUBES) {
			int base = color(saved.parts.get(cube[0]), time);
			for (int f = 0; f < 6; f++) {
				double[][] points = new double[4][];
				double depth = 0;
				for (int c = 0; c < 4; c++) {
					double px0 = cube[1] + sides[f][c][0] * cube[3] / 2.0;
					double py0 = cube[2] + sides[f][c][1] * cube[4] / 2.0;
					double pz0 = sides[f][c][2] * cube[5] / 2.0;
					// Turn around the upright axis, then tip forward, as CSS's rotateX(pitch) rotateY(yaw).
					double x1 = px0 * cy + pz0 * sy;
					double z1 = -px0 * sy + pz0 * cy;
					double y2 = py0 * cp - z1 * sp;
					double z2 = py0 * sp + z1 * cp;
					double k = perspective / (perspective - z2);
					points[c] = new double[] {middleX + x1 * k * scale, middleY + y2 * k * scale};
					depth += z2;
				}
				// Faces turned away are not drawn.
				double cross = (points[1][0] - points[0][0]) * (points[2][1] - points[0][1]) - (points[1][1] - points[0][1]) * (points[2][0] - points[0][0]);
				if (cross <= 0) continue;
				faces.add(new Face(points, depth / 4, shade(base, lights[f])));
			}
		}
		faces.sort(Comparator.comparingDouble(Face::depth));
		for (Face face : faces) polygon(face.points(), face.color(), shade(face.color(), 0.66));
	}

	/** A filled four-cornered shape, drawn row by row, with a darker rim. */
	private void polygon(double[][] points, int color, int rim) {
		Ui ui = s.ui;
		double top = Double.MAX_VALUE;
		double bottom = -Double.MAX_VALUE;
		for (double[] p : points) {
			top = Math.min(top, p[1]);
			bottom = Math.max(bottom, p[1]);
		}
		int from = (int) Math.ceil(top);
		int to = (int) Math.floor(bottom);
		int border = Math.max(1, px(2));
		for (int row = from; row <= to; row++) {
			double y = row + 0.5;
			double left = Double.MAX_VALUE;
			double right = -Double.MAX_VALUE;
			for (int i = 0; i < points.length; i++) {
				double[] a = points[i];
				double[] b = points[(i + 1) % points.length];
				if (a[1] == b[1] || y < Math.min(a[1], b[1]) || y > Math.max(a[1], b[1])) continue;
				double x = a[0] + (y - a[1]) * (b[0] - a[0]) / (b[1] - a[1]);
				left = Math.min(left, x);
				right = Math.max(right, x);
			}
			if (left > right) continue;
			int x0 = (int) Math.round(left);
			int x1 = (int) Math.round(right);
			if (x1 <= x0) continue;
			boolean edge = row - from < border || to - row < border;
			if (edge || x1 - x0 <= 2 * border) {
				ui.fill(x0, row, x1 - x0, 1, rim);
			} else {
				ui.fill(x0, row, border, 1, rim);
				ui.fill(x0 + border, row, x1 - x0 - 2 * border, 1, color);
				ui.fill(x1 - border, row, border, 1, rim);
			}
		}
	}

	private int dyes(int x, int y, int w) {
		Ui ui = s.ui;
		ui.text("Dyes", x, y + px(11), 20, Weight.BOLD, TEXT);
		y += px(30);
		String status = selected < 0 ? "Select an armor piece first."
				: SLOTS.get(selected) + " selected" + (canDye(selected) ? "" : " · Cannot dye this helmet with selected cosmetic.");
		y = kit.small(status, x, y, w) + px(10);
		y = kit.textBox("dye-search", "Search dyes…", query, x, y, w, text -> query = text) + px(9);
		int at = x;
		for (String[] option : FILTERS) {
			Rectangle place = kit.smallButton("~dye-filter:" + option[0], option[1], at, y, filter.equals(option[0]), () -> filter = option[0]);
			at = place.x + place.width + px(8);
		}
		y += px(36) + px(9);
		kit.smallButton("~dye-remove", "Remove dye from selected piece", x, y, false, () -> {
			if (selected >= 0) {
				saved.parts.get(selected).dye = "";
				save();
			}
		});
		y += px(36) + px(12);
		List<Dye> shown = new ArrayList<>();
		String q = query.toLowerCase(Locale.ROOT);
		for (Dye dye : data().dyes()) {
			if (!dye.n().toLowerCase(Locale.ROOT).contains(q)) continue;
			if (filter.equals("animated") && dye.b() == null || filter.equals("static") && dye.b() != null) continue;
			shown.add(dye);
		}
		if (shown.isEmpty()) return kit.small("No dye matches.", x, y, w);
		int gap = px(6);
		int cellW = (w - gap) / 2;
		int cellH = px(55);
		long time = System.currentTimeMillis();
		for (int i = 0; i < shown.size(); i++) {
			Dye dye = shown.get(i);
			int cx = x + i % 2 * (cellW + gap);
			int cy = y + i / 2 * (cellH + gap);
			Rectangle place = new Rectangle(cx, cy, cellW, cellH);
			boolean usable = selected >= 0 && canDye(selected) && dye.a() != null;
			boolean on = selected >= 0 && dye.n().equals(saved.parts.get(selected).dye);
			ui.box(cx, cy, cellW, cellH, px(9), usable && s.overContent(place) ? HOVER : SURFACE, on ? ACCENT : EDGE);
			int swatch = dye.a() == null ? 0xFF3A4652 : dye.b() == null ? rgb(dye.a()) : color(dyePart(dye), time);
			ui.box(cx + px(7), cy + (cellH - px(27)) / 2, px(27), px(27), px(5), swatch, 0x55FFFFFF);
			int textX = cx + px(7) + px(27) + px(7);
			int alpha = usable ? 0xFF000000 : 0x8C000000;
			ui.text(ui.cut(dye.n(), cx + cellW - px(7) - textX, 12, Weight.MEDIUM), textX, cy + px(20), 12, Weight.MEDIUM, TEXT & 0xFFFFFF | alpha);
			String note = dye.a() == null ? "Color pending" : dye.b() != null ? "Animated" : dye.a();
			ui.text(note, textX, cy + px(37), 10, Weight.REGULAR, MUTED & 0xFFFFFF | alpha);
			if (usable) {
				s.next.add(new Control("~dye:" + dye.n(), place, () -> {
					saved.parts.get(selected).dye = dye.n();
					save();
				}));
			}
		}
		return y + Math.ceilDiv(shown.size(), 2) * (cellH + gap) - gap;
	}

	/** A piece wearing this dye, for the swatch of an animated dye. */
	private static Part dyePart(Dye dye) {
		Part part = new Part();
		part.dye = dye.n();
		return part;
	}

	private int sources(int x, int y, int w) {
		Ui ui = s.ui;
		y = kit.title("Catalog & sources", x, y);
		long colored = data().dyes().stream().filter(dye -> dye.a() != null).count();
		y = kit.small(data().dyes().size() + " listed dyes (" + colored + " with color data), " + data().sets().size()
				+ " offline armor choices; API import may expand armor selection. Default colors, 3D geometry and missing skin textures are schematic. Skin catalog is partial; variant images are not included.",
				x, y, w) + px(10);
		kit.smallButton("~dye-api", "Load live Hypixel item catalog", x, y, false, this::loadCatalog);
		y += px(36) + px(8);
		if (!notice.isEmpty()) y = kit.small(notice, x, y, w) + px(4);
		for (String[] link : LINKS) {
			String text = link[0] + " ↗";
			int tw = ui.textWidth(text, 14, Weight.REGULAR);
			Rectangle place = new Rectangle(x, y + px(4), tw, px(20));
			ui.text(text, x, y + px(14), 14, Weight.REGULAR, s.overContent(place) ? TITLE : TEAL);
			s.next.add(new Control("~dye-link:" + link[0], place, () -> s.openLink(link[1])));
			y += px(28);
		}
		return y;
	}

	private void loadCatalog() {
		notice = "Loading Hypixel’s item list…";
		Players.web.get("https://api.hypixel.net/v2/resources/skyblock/items").whenComplete((answer, error) -> Minecraft.getInstance().execute(() -> {
			if (error != null || answer == null || answer.status() != 200) {
				notice = "Live API unavailable. Try again later.";
				return;
			}
			try {
				List<JsonObject> found = new ArrayList<>();
				List<String> categories = SLOTS.stream().map(slot -> slot.toUpperCase(Locale.ROOT)).toList();
				for (JsonElement item : JsonParser.parseString(answer.body()).getAsJsonObject().getAsJsonArray("items")) {
					JsonObject entry = item.getAsJsonObject();
					if (string(entry, "name") != null && categories.contains(string(entry, "category"))) found.add(entry);
				}
				apiItems = found;
				notice = "Loaded " + found.size() + " armor items from API. Catalog stays until the game closes.";
			} catch (RuntimeException e) {
				notice = "Invalid catalog JSON.";
			}
		}));
	}
}
