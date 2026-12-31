package io.github.verplent.skyblockplanner.client;

import static io.github.verplent.skyblockplanner.client.PlannerScreen.ACCENT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.EDGE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.HOVER;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.MUTED;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.SURFACE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.TEXT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.TITLE;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import io.github.verplent.skyblockplanner.DyeModel;
import io.github.verplent.skyblockplanner.DyeModel.View;
import io.github.verplent.skyblockplanner.DyeModel.Worn;
import io.github.verplent.skyblockplanner.Library;
import io.github.verplent.skyblockplanner.client.PlannerScreen.Control;
import io.github.verplent.skyblockplanner.client.Ui.Weight;
import java.awt.Rectangle;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** The desktop planner's Dye Planner: every armor piece of the game on a player you can turn, with every dye. */
final class DyePage {
	private record Piece(String id, String name, String look, int slot, String set) {
	}

	/** A set of armor, or a single piece. The pieces are null where it has none. */
	private record Armor(String name, List<Piece> pieces) {
		/** The slot of a single piece, or ALL. */
		int only() {
			int found = ALL;
			for (Piece piece : pieces) {
				if (piece == null) continue;
				if (found != ALL) return ALL;
				found = piece.slot;
			}
			return found;
		}
	}

	private record Skin(String id, String name, String look, List<String> helmets) {
	}

	/** An animated dye has all its colors, in order. */
	private record Dye(String name, List<String> colors) {
	}

	private record Data(List<Armor> sets, Map<String, Piece> pieces, List<Piece> order, List<Skin> skins, Map<String, Dye> dyes) {
	}

	/** What the page keeps. parts: the sets of the planner before this one. */
	static final class Saved {
		List<Slot> slots;
		List<OldPart> parts;
	}

	static final class Slot {
		/** The piece, or an empty text for none. */
		String id = "";
		String dye = "";
		String skin = "";

		Slot() {
		}

		Slot(String id) {
			this.id = id;
		}
	}

	static final class OldPart {
		String set;
		String dye;
	}

	private static final int ALL = -1;
	private static final String START = "Superior Dragon Armor";
	private static final List<String> SLOTS = List.of("Helmet", "Chestplate", "Leggings", "Boots");
	private static final String[][] KINDS = {{"all", "All"}, {"static", "One color"}, {"animated", "Animated"}};
	/** Where to look for a picture of one piece. */
	private static final View[] CLOSE = {new View(-30, 12, 28.5, 15), new View(-30, 12, 18, 19), new View(-30, 12, 9, 21), new View(-30, 12, 5, 14)};
	/** An animated dye takes its next color every two ticks, and each piece is five colors ahead of the one above it. */
	private static final int COLOR_MS = 100;
	private static final int SLOT_LAG = 5;
	/** So many pictures of armor stay in memory, and so many are drawn at most in one frame. */
	private static final int THUMBS = 400;
	private static final int THUMBS_A_FRAME = 6;

	private static final ExecutorService PAINTER = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("SkyBlock Planner armor").factory());

	private static Data data;
	private static int pictures;
	// Shared by all pages, so that opening the planner again needs no new textures.
	private static Picture stage;
	private static String stageKey = "";
	private static final Map<String, Picture> thumbs = new LinkedHashMap<>(64, 0.75f, true);

	private final PlannerScreen s;
	private final Kit kit;
	private final Saved saved;
	private int selected = ALL;
	private String tab = "armor";
	/** Shows only the skins for the helmet that is worn. */
	private boolean fitting;
	private String kind = "all";
	private final Map<String, String> queries = new HashMap<>(Map.of("armor", "", "skins", "", "dyes", ""));
	private double yaw = View.PLAYER.yaw();
	private double pitch = View.PLAYER.pitch();
	private int newThumbs;
	private int leftHeight;
	private int rightHeight;

	DyePage(PlannerScreen screen, Kit kit) {
		this.s = screen;
		this.kit = kit;
		Saved loaded = screen.app.settings().get("dyes", Saved.class);
		this.saved = loaded == null ? new Saved() : loaded;
		if (saved.slots == null || saved.slots.size() != 4) saved.slots = takeOver(saved.parts);
		saved.parts = null;
		for (int i = 0; i < 4; i++) {
			Slot slot = saved.slots.get(i);
			Piece piece = slot == null || slot.id == null ? null : data().pieces.get(slot.id);
			if (piece == null || piece.slot != i) saved.slots.set(i, new Slot());
			else {
				if (slot.dye == null || !data().dyes.containsKey(slot.dye)) slot.dye = "";
				if (slot.skin == null || skinsFor(slot.id).stream().noneMatch(skin -> skin.id.equals(slot.skin))) slot.skin = "";
			}
		}
	}

	/** The outfit of the planner before this one, which saved the names of sets. */
	private static List<Slot> takeOver(List<OldPart> old) {
		List<Slot> slots = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			OldPart part = old != null && old.size() == 4 ? old.get(i) : null;
			Armor armor = part == null ? null : set(part.set);
			Piece piece = armor == null ? null : armor.pieces.get(i);
			Slot slot = new Slot(piece == null ? "" : piece.id);
			if (piece != null && part.dye != null && DyeModel.canDye(piece.look)) slot.dye = part.dye;
			slots.add(slot);
		}
		return slots.stream().allMatch(slot -> slot.id.isEmpty()) ? wearing(set(START)) : slots;
	}

	private static List<Slot> wearing(Armor armor) {
		return new ArrayList<>(armor.pieces.stream().map(piece -> new Slot(piece == null ? "" : piece.id)).toList());
	}

	private static Armor set(String name) {
		return data().sets.stream().filter(set -> set.name.equals(name)).findFirst().orElse(null);
	}

	private static Data data() {
		if (data != null) return data;
		JsonObject json;
		try (InputStream in = DyePage.class.getResourceAsStream("/planner-data/dyes.json")) {
			if (in == null) throw new IOException("Missing dyes.json");
			json = new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), JsonObject.class);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		// Sets in the order of the item library, which follows the progression.
		Map<String, Integer> places = new HashMap<>();
		for (Library.Entry entry : PlannerClient.library().find("", "", "")) places.put(entry.id(), places.size());
		Map<String, Piece> pieces = new HashMap<>();
		List<Armor> sets = new ArrayList<>();
		for (JsonElement row : json.getAsJsonArray("sets")) {
			JsonArray set = row.getAsJsonArray();
			String name = set.get(0).getAsString();
			List<Piece> parts = new ArrayList<>();
			for (int i = 0; i < 4; i++) {
				if (set.get(i + 1).isJsonNull()) {
					parts.add(null);
					continue;
				}
				JsonArray part = set.get(i + 1).getAsJsonArray();
				Piece piece = new Piece(part.get(0).getAsString(), part.get(1).getAsString(), part.get(2).getAsString(), i, name);
				parts.add(piece);
				pieces.put(piece.id, piece);
			}
			sets.add(new Armor(name, parts));
		}
		sets.sort(Comparator.comparingInt(set -> set.pieces.stream().mapToInt(piece -> piece == null ? Integer.MAX_VALUE : places.getOrDefault(piece.id, Integer.MAX_VALUE)).min().orElse(0)));
		List<Piece> order = sets.stream().flatMap(set -> set.pieces.stream()).filter(piece -> piece != null).toList();
		List<Skin> skins = new ArrayList<>();
		for (JsonElement row : json.getAsJsonArray("skins")) {
			JsonArray skin = row.getAsJsonArray();
			skins.add(new Skin(skin.get(0).getAsString(), skin.get(1).getAsString(), skin.get(2).getAsString(),
					skin.get(3).getAsJsonArray().asList().stream().map(JsonElement::getAsString).toList()));
		}
		Map<String, Dye> dyes = new LinkedHashMap<>();
		for (JsonElement row : json.getAsJsonArray("dyes")) {
			String name = row.getAsJsonArray().get(0).getAsString() + " Dye";
			dyes.put(name, new Dye(name, Arrays.stream(row.getAsJsonArray().get(1).getAsString().split(" ")).map(color -> "#" + color).toList()));
		}
		data = new Data(sets, pieces, order, skins, dyes);
		return data;
	}

	// ---- For the game test ----

	List<Slot> slots() {
		return saved.slots;
	}

	int selected() {
		return selected;
	}

	double yaw() {
		return yaw;
	}

	/** The color in the picture of the player, at these shares of its width and height. */
	int stageColor(double x, double y) {
		return stage == null ? 0 : stage.texture.getPixels().getPixel((int) (x * stage.width), (int) (y * stage.height));
	}

	// ---- What is worn ----

	private void change(Consumer<List<Slot>> what) {
		what.accept(saved.slots);
		s.app.save("dyes", saved);
	}

	private static List<Skin> skinsFor(String helmet) {
		return data().skins.stream().filter(skin -> skin.helmets.contains(helmet)).toList();
	}

	private static boolean canDye(Slot slot) {
		Piece piece = data().pieces.get(slot.id);
		return piece != null && slot.skin.isEmpty() && DyeModel.canDye(piece.look);
	}

	private void wear(Piece piece) {
		change(slots -> {
			Slot now = new Slot(piece.id);
			if (DyeModel.canDye(piece.look)) now.dye = slots.get(piece.slot).dye;
			slots.set(piece.slot, now);
		});
	}

	private void wear(Armor armor) {
		boolean single = armor.only() != ALL; // Goes with what is worn already.
		change(slots -> {
			for (int i = 0; i < 4; i++) {
				Piece piece = armor.pieces.get(i);
				if (piece != null || !single) slots.set(i, new Slot(piece == null ? "" : piece.id));
			}
		});
	}

	/** Also puts on a helmet that takes the skin, if the one that is worn doesn't. */
	private void wear(Skin skin) {
		change(slots -> {
			if (!skin.helmets.contains(slots.getFirst().id)) slots.set(0, new Slot(skin.helmets.getFirst()));
			slots.getFirst().skin = skin.id;
			slots.getFirst().dye = "";
		});
	}

	private List<Slot> toDye() {
		return (selected == ALL ? saved.slots : List.of(saved.slots.get(selected))).stream().filter(DyePage::canDye).toList();
	}

	private void paint(String dye) {
		change(slots -> toDye().forEach(slot -> slot.dye = dye));
	}

	// ---- Pictures ----

	private static final class Picture {
		final Identifier id;
		final DynamicTexture texture;
		final int width;
		final int height;
		boolean drawing;
		private boolean released;

		Picture(int width, int height) {
			this.id = Identifier.fromNamespaceAndPath("skyblock-planner", "dye/" + pictures++);
			this.texture = new DynamicTexture(id::toString, new NativeImage(width, height, true));
			this.width = width;
			this.height = height;
			Minecraft.getInstance().getTextureManager().register(id, texture);
		}

		/** Draws on a thread of its own, because that takes longer than a frame may. The old picture stays until then. */
		void draw(List<Worn> pieces, View view) {
			drawing = true;
			CompletableFuture.supplyAsync(() -> DyeModel.draw(pieces, view, width, height), PAINTER).whenComplete((colors, error) -> Minecraft.getInstance().execute(() -> {
				drawing = false;
				if (error != null) PlannerApp.LOGGER.error("The armor could not be drawn", error);
				if (error != null || released) return;
				NativeImage image = texture.getPixels();
				for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) image.setPixel(x, y, colors[y * width + x]);
				texture.upload();
			}));
		}

		void release() {
			released = true;
			Minecraft.getInstance().getTextureManager().release(id);
		}
	}

	private static int rgb(String hex) {
		return 0xFF000000 | Integer.parseInt(hex.substring(1), 16);
	}

	private static String colorAt(Dye dye, int slot, long time) {
		return dye.colors.get((int) ((time / COLOR_MS + (long) slot * SLOT_LAG) % dye.colors.size()));
	}

	private Worn worn(int i, long time) {
		Slot slot = saved.slots.get(i);
		Piece piece = data().pieces.get(slot.id);
		if (piece == null) return null;
		for (Skin skin : data().skins) if (skin.id.equals(slot.skin)) return new Worn(skin.look, null);
		Dye dye = canDye(slot) ? data().dyes.get(slot.dye) : null;
		return new Worn(piece.look, dye == null ? null : colorAt(dye, i, time));
	}

	private void drawStage(int x, int y, int w, int h) {
		List<Worn> now = new ArrayList<>();
		long time = System.currentTimeMillis();
		for (int i = 0; i < 4; i++) now.add(worn(i, time));
		if (stage == null || stage.width != w || stage.height != h) {
			if (stage != null) stage.release();
			stage = new Picture(w, h);
			stageKey = "";
		}
		String key = now + "|" + yaw + "|" + pitch;
		if (!key.equals(stageKey) && !stage.drawing) {
			stageKey = key;
			stage.draw(now, new View(yaw, pitch, View.PLAYER.middle(), View.PLAYER.height()));
		}
		s.ui.picture(stage.id, x, y, w, h);
	}

	/** The picture of a set or a single piece, once there is time to draw it. looks: null where there is no piece. */
	private void thumb(List<String> looks, int only, int x, int y, int w, int h) {
		String key = w + "|" + only + "|" + looks;
		Picture picture = thumbs.get(key);
		if (picture == null) {
			if (newThumbs++ >= THUMBS_A_FRAME) return;
			picture = new Picture(w, h);
			picture.draw(looks.stream().map(look -> look == null ? null : new Worn(look, null)).toList(), only == ALL ? View.PLAYER : CLOSE[only]);
			thumbs.put(key, picture);
			if (thumbs.size() > THUMBS) {
				Iterator<Picture> oldest = thumbs.values().iterator();
				oldest.next().release();
				oldest.remove();
			}
		}
		s.ui.picture(picture.id, x, y, w, h);
	}

	// ---- The page ----

	private int px(double size) {
		return s.ui.px(size);
	}

	int draw(int x, int y, int w) {
		Ui ui = s.ui;
		newThumbs = 0;
		ui.text("Cosmetics", x, y + px(8), 12, Weight.MEDIUM, MUTED);
		y += px(20);
		int box = px(42);
		ui.box(x, y, box, box, px(8), SURFACE, EDGE);
		ui.icon(s.library.navIcon("Dye Planner"), x + px(5), y + px(5), px(32));
		ui.text("Dye Planner", x + box + px(10), y + box / 2, 28, Weight.BOLD, TITLE);
		y += box + px(6);
		y = kit.paragraph("All " + data().pieces.size() + " armor pieces, " + data().skins.size() + " helmet skins and " + data().dyes.size()
				+ " dyes of the game. Pick armor, then a helmet skin and a dye for one piece or all of them.",
				x, y, w, 14, Weight.REGULAR, MUTED) + px(20);
		int gap = px(16);
		if (w < px(760)) {
			y = kit.card(x, y, w, top -> outfit(x + px(20), top, w - px(40))) + gap;
			return kit.card(x, y, w, top -> choices(x + px(20), top, w - px(40)));
		}
		int leftW = (w - gap) * 2 / 5;
		int rightX = x + leftW + gap;
		int rightW = w - gap - leftW;
		// The player stays in sight while the armor scrolls, if there is room for it.
		int left = y;
		if (leftHeight + 2 * gap <= s.content.height) left = Math.max(y, Math.min(s.content.y + gap, y + rightHeight - leftHeight));
		int leftEnd = kit.card(x, left, leftW, top -> outfit(x + px(20), top, leftW - px(40)));
		int rightEnd = kit.card(rightX, y, rightW, top -> choices(rightX + px(20), top, rightW - px(40)));
		leftHeight = leftEnd - left;
		rightHeight = rightEnd - y;
		return Math.max(leftEnd, rightEnd);
	}

	/** Buttons side by side that go on in the next line where they don't fit. */
	private final class Buttons {
		private final int left;
		private final int right;
		private int x;
		private int y;

		Buttons(int x, int y, int w) {
			this.left = x;
			this.right = x + w;
			this.x = x;
			this.y = y;
		}

		void add(String name, String text, boolean on, Runnable action) {
			int w = s.ui.textWidth(text, 13, Weight.MEDIUM) + px(24);
			if (x > left && x + w > right) {
				x = left;
				y += px(36) + px(8);
			}
			kit.smallButton(name, text, x, y, on, action);
			x += w + px(8);
		}

		int end() {
			return y + px(36);
		}
	}

	private int outfit(int x, int y, int w) {
		Ui ui = s.ui;
		int stageH = px(330);
		ui.box(x, y, w, stageH, px(12), 0xFF17171A, EDGE);
		if (!ui.dry) drawStage(x, y, w, stageH);
		ui.text("Drag to turn", x + px(12), y + px(18), 12, Weight.REGULAR, MUTED);
		s.next.add(new Control("~dye-stage", new Rectangle(x, y, w, stageH), () -> {
			double[] at = {yaw, pitch};
			s.dragging = (dx, dy) -> {
				yaw = at[0] += dx / px(1) * 0.7;
				pitch = Math.clamp(at[1] += dy / px(1) * 0.4, -40, 60);
			};
		}));
		y += stageH + px(12);

		// All pieces, or one of the four slots.
		Rectangle all = new Rectangle(x, y, w, px(36));
		ui.box(x, y, w, all.height, px(9), s.overContent(all) ? HOVER : SURFACE, selected == ALL ? ACCENT : EDGE);
		ui.text("All pieces", x + (w - ui.textWidth("All pieces", 13, Weight.MEDIUM)) / 2, (int) all.getCenterY(), 13, Weight.MEDIUM, TEXT);
		s.next.add(new Control("~dye-slot:all", all, () -> selected = ALL));
		y += all.height + px(8);
		int gap = px(8);
		int cellW = (w - gap) / 2;
		int cellH = px(56);
		for (int i = 0; i < 4; i++) {
			int index = i;
			Slot slot = saved.slots.get(i);
			Piece piece = data().pieces.get(slot.id);
			Rectangle place = new Rectangle(x + i % 2 * (cellW + gap), y + i / 2 * (cellH + gap), cellW, cellH);
			ui.box(place.x, place.y, cellW, cellH, px(9), s.overContent(place) ? HOVER : SURFACE, selected == i ? ACCENT : EDGE);
			Worn now = worn(i, System.currentTimeMillis());
			String color = now == null ? null : now.color() != null ? now.color() : now.look().startsWith("#") ? now.look() : null;
			ui.box(place.x + px(10), place.y + (cellH - px(24)) / 2, px(24), px(24), px(6), color == null ? 0xFF2A2A2F : rgb(color), 0x55FFFFFF);
			int textX = place.x + px(44);
			int space = place.x + cellW - px(8) - textX;
			String note = SLOTS.get(i);
			if (piece != null) note = canDye(slot) ? slot.dye.isEmpty() ? "Not dyed" : slot.dye : "Can’t be dyed";
			for (Skin skin : data().skins) if (skin.id.equals(slot.skin)) note = skin.name;
			ui.text(ui.cut(piece == null ? "No " + SLOTS.get(i).toLowerCase(Locale.ROOT) : piece.name, space, 13, Weight.MEDIUM), textX, place.y + px(20), 13, Weight.MEDIUM, TEXT);
			ui.text(ui.cut(note, space, 12, Weight.REGULAR), textX, place.y + px(38), 12, Weight.REGULAR, MUTED);
			s.next.add(new Control("~dye-slot:" + i, place, () -> selected = index));
		}
		y += 2 * cellH + gap + px(12);

		Slot helmet = saved.slots.getFirst();
		List<Skin> skins = skinsFor(helmet.id);
		if (!skins.isEmpty()) {
			Buttons row = new Buttons(x, y, w);
			row.add("~dye-skins", "Helmet skins (" + skins.size() + ")", false, () -> {
				tab = "skins";
				fitting = true;
				queries.put("skins", "");
			});
			if (!helmet.skin.isEmpty()) row.add("~dye-skin-off", "Remove skin", false, () -> change(slots -> slots.getFirst().skin = ""));
			y = row.end() + px(8);
		}
		Buttons row = new Buttons(x, y, w);
		row.add("~dye-clear", "Remove dyes", false, () -> change(slots -> slots.forEach(slot -> slot.dye = "")));
		row.add("~dye-reset", "Take all off", false, () -> change(slots -> slots.replaceAll(slot -> new Slot())));
		row.add("~dye-front", "Front", false, () -> {
			yaw = 0;
			pitch = 0;
		});
		row.add("~dye-back", "Back", false, () -> {
			yaw = 180;
			pitch = 0;
		});
		return row.end();
	}

	private boolean fits(String text) {
		String lower = text.toLowerCase(Locale.ROOT);
		for (String word : queries.get(tab).toLowerCase(Locale.ROOT).strip().split("\\s+")) if (!lower.contains(word)) return false;
		return true;
	}

	private int choices(int x, int y, int w) {
		Buttons tabs = new Buttons(x, y, w);
		tabs.add("~dye-tab:armor", "Armor", tab.equals("armor"), () -> tab = "armor");
		tabs.add("~dye-tab:skins", "Helmet skins", tab.equals("skins"), () -> {
			tab = "skins";
			fitting = false;
		});
		tabs.add("~dye-tab:dyes", "Dyes", tab.equals("dyes"), () -> tab = "dyes");
		y = tabs.end() + px(10);
		String shown = tab;
		String hint = "Search " + (shown.equals("skins") ? "helmet skins" : shown) + "…";
		y = kit.textBox(shown.equals("dyes") ? "dye-search" : shown + "-search", hint, queries.get(shown), x, y, w, text -> queries.put(shown, text)) + px(10);
		return switch (shown) {
			case "dyes" -> dyes(x, y, w);
			case "skins" -> skins(x, y, w);
			default -> armor(x, y, w);
		};
	}

	/** Whether anything of this place is in sight, so that it has to be drawn. */
	private boolean seen(int y, int h) {
		return !s.ui.dry && y + h > s.content.y && y < s.content.y + s.content.height;
	}

	/** A name in the middle, on two lines if it needs them. */
	private void label(String name, int x, int middle, int w) {
		Ui ui = s.ui;
		List<String> lines = ui.wrap(name, w - px(12), 12, Weight.MEDIUM);
		if (lines.size() > 2) lines = List.of(lines.get(0), String.join(" ", lines.subList(1, lines.size())));
		middle -= (lines.size() - 1) * px(8);
		for (String line : lines) {
			String text = ui.cut(line, w - px(12), 12, Weight.MEDIUM);
			ui.text(text, x + (w - ui.textWidth(text, 12, Weight.MEDIUM)) / 2, middle, 12, Weight.MEDIUM, TEXT);
			middle += px(16);
		}
	}

	private int armor(int x, int y, int w) {
		List<Armor> shown;
		String count;
		if (selected == ALL) {
			shown = data().sets.stream().filter(set -> fits(set.name + " " + set.pieces.stream().filter(piece -> piece != null).map(Piece::name).toList())).toList();
			count = shown.size() + (shown.size() == 1 ? " result" : " sets and single pieces") + ". Pick a slot on the left to mix pieces.";
		} else {
			shown = data().order.stream().filter(piece -> piece.slot == selected && fits(piece.name + " " + piece.set)).map(piece -> {
				Piece[] only = new Piece[4];
				only[piece.slot] = piece;
				return new Armor(piece.name, Arrays.asList(only));
			}).toList();
			count = shown.size() + " " + SLOTS.get(selected).toLowerCase(Locale.ROOT) + (selected < 2 ? "s" : "");
		}
		y = kit.small(count, x, y, w) + px(10);
		int cellH = px(130);
		return kit.grid(shown.size(), 112, x, y, w, (i, cx, cy, cw) -> {
			Armor armor = shown.get(i);
			int only = armor.only();
			Rectangle place = new Rectangle(cx, cy, cw, cellH);
			String id = selected == ALL ? "~dye-set:" + armor.name : "~dye-piece:" + armor.pieces.get(selected).id;
			s.next.add(new Control(id, place, () -> {
				if (selected == ALL) wear(armor);
				else wear(armor.pieces.get(selected));
			}));
			if (!seen(cy, cellH)) return cy + cellH;
			Ui ui = s.ui;
			boolean on = true;
			for (Piece piece : armor.pieces) if (piece != null && !saved.slots.get(piece.slot).id.equals(piece.id)) on = false;
			ui.box(cx, cy, cw, cellH, px(9), s.overContent(place) ? HOVER : SURFACE, on ? ACCENT : EDGE);
			thumb(armor.pieces.stream().map(piece -> piece == null ? null : piece.look).toList(), only, cx + (cw - px(66)) / 2, cy + px(6), px(66), px(78));
			label(armor.name, cx, cy + px(107), cw);
			return cy + cellH;
		});
	}

	private int skins(int x, int y, int w) {
		Buttons kinds = new Buttons(x, y, w);
		kinds.add("~dye-skins:all", "All", !fitting, () -> fitting = false);
		kinds.add("~dye-skins:fitting", "For my helmet", fitting, () -> fitting = true);
		kinds.add("~dye-skins:none", "No skin", false, () -> change(slots -> slots.getFirst().skin = ""));
		y = kinds.end() + px(10);
		Slot helmet = saved.slots.getFirst();
		List<Skin> shown = new ArrayList<>(data().skins.stream().filter(skin -> (!fitting || skin.helmets.contains(helmet.id))
				&& fits(skin.name + " " + skin.helmets.stream().map(id -> data().pieces.get(id).name).toList())).toList());
		shown.sort(Comparator.comparing(skin -> !skin.helmets.contains(helmet.id))); // Those for the worn helmet first.
		String count = shown.size() + (shown.size() == 1 ? " helmet skin" : " helmet skins") + ". A skin for another helmet puts that helmet on too.";
		if (fitting && shown.isEmpty()) count = "No skin fits the helmet you wear.";
		y = kit.small(count, x, y, w) + px(10);
		int cellH = px(148);
		return kit.grid(shown.size(), 112, x, y, w, (i, cx, cy, cw) -> {
			Skin skin = shown.get(i);
			Rectangle place = new Rectangle(cx, cy, cw, cellH);
			s.next.add(new Control("~dye-skin:" + skin.id, place, () -> wear(skin)));
			if (!seen(cy, cellH)) return cy + cellH;
			Ui ui = s.ui;
			ui.box(cx, cy, cw, cellH, px(9), s.overContent(place) ? HOVER : SURFACE, skin.id.equals(helmet.skin) ? ACCENT : EDGE);
			thumb(Arrays.asList(skin.look, null, null, null), 0, cx + (cw - px(66)) / 2, cy + px(6), px(66), px(78));
			label(skin.name, cx, cy + px(107), cw);
			String on = data().pieces.get(skin.helmets.contains(helmet.id) ? helmet.id : skin.helmets.getFirst()).name;
			String text = ui.cut(on, cw - px(12), 11, Weight.REGULAR);
			ui.text(text, cx + (cw - ui.textWidth(text, 11, Weight.REGULAR)) / 2, cy + px(134), 11, Weight.REGULAR, MUTED);
			return cy + cellH;
		});
	}

	private int dyes(int x, int y, int w) {
		Buttons kinds = new Buttons(x, y, w);
		for (String[] option : KINDS) kinds.add("~dye-filter:" + option[0], option[1], kind.equals(option[0]), () -> kind = option[0]);
		kinds.add("~dye-remove", "No dye", false, () -> paint(""));
		y = kinds.end() + px(10);
		List<Slot> able = toDye();
		List<Dye> shown = data().dyes.values().stream().filter(dye -> fits(dye.name) && (kind.equals("all") || kind.equals("animated") == dye.colors.size() > 1)).toList();
		String count = shown.size() + (shown.size() == 1 ? " dye" : " dyes");
		if (able.isEmpty()) count = "This piece can’t be dyed. Only leather and metal armor takes a dye, heads and blocks don’t.";
		y = kit.small(count, x, y, w) + px(10);
		int cellH = px(52);
		long time = System.currentTimeMillis();
		return kit.grid(shown.size(), 170, x, y, w, (i, cx, cy, cw) -> {
			Dye dye = shown.get(i);
			Rectangle place = new Rectangle(cx, cy, cw, cellH);
			if (!able.isEmpty()) s.next.add(new Control("~dye:" + dye.name, place, () -> paint(dye.name)));
			if (!seen(cy, cellH)) return cy + cellH;
			Ui ui = s.ui;
			boolean on = !able.isEmpty() && able.stream().allMatch(slot -> slot.dye.equals(dye.name));
			ui.box(cx, cy, cw, cellH, px(9), !able.isEmpty() && s.overContent(place) ? HOVER : SURFACE, on ? ACCENT : EDGE);
			ui.box(cx + px(10), cy + (cellH - px(24)) / 2, px(24), px(24), px(6), rgb(colorAt(dye, 0, time)), 0x55FFFFFF);
			int alpha = able.isEmpty() ? 0x8C000000 : 0xFF000000;
			ui.text(ui.cut(dye.name, cw - px(52), 13, Weight.MEDIUM), cx + px(44), cy + px(18), 13, Weight.MEDIUM, TEXT & 0xFFFFFF | alpha);
			ui.text(dye.colors.size() > 1 ? "Animated" : dye.colors.getFirst(), cx + px(44), cy + px(36), 12, Weight.REGULAR, MUTED & 0xFFFFFF | alpha);
			return cy + cellH;
		});
	}
}
