package io.github.verplent.skyblockplanner.client;

import io.github.verplent.skyblockplanner.CaseLoot;
import io.github.verplent.skyblockplanner.Motion;
import io.github.verplent.skyblockplanner.PlannerData;
import java.awt.Rectangle;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2f;

/**
 * Draws in the look of the desktop planner. It works in pixels of the window and not in the game's GUI scale, so that
 * letters and round corners are as fine as in the app. {@link #px} turns the app's sizes into pixels. The planner
 * itself is drawn by {@link PlannerScreen}.
 */
final class Ui {
	static final int CARD = 0xFF19191B;
	static final int EDGE = 0xFF303034;
	static final int TEXT = 0xFFF1F1F3;
	static final int MUTED = 0xFFA5A5AD;
	static final int ACCENT = 0xFFFF8B38;
	static final int DONE = 0xFF66EF77;

	/** How heavy the letters are. The desktop planner's 600 and 500 are medium, 700 and more bold. */
	enum Weight {
		REGULAR("regular"), MEDIUM("medium"), BOLD("bold");

		final String file;

		Weight(String file) {
			this.file = file;
		}
	}

	private static final int ICON = 32;
	private static final int ICON_COLUMNS = 60;
	/** The items of the case openings, which are shown much larger. */
	private static final Identifier SHARP_ICONS = Identifier.fromNamespaceAndPath("skyblock-planner", "textures/case-icons.png");
	private static final int SHARP_ICON = 192;
	private static final int SHARP_COLUMNS = 14;
	private static final int ICON_WIDTH = ICON * ICON_COLUMNS;
	private static final Identifier ICONS = id("textures/icons.png");
	/** The pixel sizes of the fonts that scripts/make-fonts.py makes. */
	private static final int[] FONT_SIZES = {9, 10, 11, 12, 13, 14, 15, 16, 18, 20, 21, 22, 24, 26, 28, 30, 32, 40, 42, 56};

	/** So many texts of one font, and so many broken into lines, are remembered before starting over. */
	private static final int REMEMBERED = 4096;

	private static int iconHeight;

	/** A text as the game draws it, and its width before it grows. */
	private record Written(FormattedCharSequence text, int width) {
	}

	/** A text to fit into a space. The size is that of the letters on the screen. */
	private record Fit(String text, int space, int size, Weight weight) {
	}

	/** One of the planner's fonts, and the texts that were written with it. Measuring a text goes through all of its letters. */
	private static final class Face {
		final Style style;
		final Map<String, Written> written = new HashMap<>();

		Face(String name) {
			style = Style.EMPTY.withFont(new FontDescription.Resource(id(name)));
		}

		Written write(String text, Font font) {
			Written known = written.get(text);
			if (known != null) return known;
			FormattedCharSequence sequence = Component.literal(text).withStyle(style).getVisualOrderText();
			if (written.size() >= REMEMBERED) written.clear();
			Written made = new Written(sequence, font.width(sequence));
			written.put(text, made);
			return made;
		}
	}

	private static final Map<String, Face> FACES = new HashMap<>();
	private static final Map<Fit, List<String>> WRAPPED = new HashMap<>();
	private static final Map<Fit, String> SHORTENED = new HashMap<>();

	/** While on, nothing is drawn: the planner measures how high a card gets before it draws its background. */
	boolean dry;
	private final GuiGraphicsExtractor graphics;
	private final Font font;
	private final float scale;
	final int width;
	final int height;
	/** The fonts of this window by weight and size, see {@link #sized}. */
	private final Sized[][] sizes = new Sized[Weight.values().length][64];
	private Matrix3x2f pose;
	/** The lines of pixels that are not cut off right now. */
	private int clipTop = Integer.MIN_VALUE;
	private int clipBottom = Integer.MAX_VALUE;
	private final Deque<int[]> clips = new ArrayDeque<>();
	/** How much of everything that is drawn can be seen, from 0 to 1, see {@link #layer}. */
	private double seen = 1;
	private final Deque<Double> layers = new ArrayDeque<>();
	/** How far the bars have filled up after a page was opened, from 0 to 1. */
	double filled = 1;

	/** Everything between this and {@link #end} is in pixels of the window. */
	Ui(GuiGraphicsExtractor graphics) {
		Minecraft client = Minecraft.getInstance();
		this.graphics = graphics;
		this.font = client.font;
		this.width = client.getWindow().getWidth();
		this.height = client.getWindow().getHeight();
		this.scale = scaleFor(height);
		Shapes.begin();
		graphics.pose().pushMatrix();
		graphics.pose().scale(1f / client.getWindow().getGuiScale());
	}

	/** Only for sizes: nothing can be drawn with it. */
	private Ui(Minecraft client) {
		this.graphics = null;
		this.font = client.font;
		this.width = client.getWindow().getWidth();
		this.height = client.getWindow().getHeight();
		this.scale = scaleFor(height);
	}

	static Ui measuring() {
		return new Ui(Minecraft.getInstance());
	}

	/** Forgets how wide texts are, because a resource pack may have changed the fonts. */
	static void forget() {
		FACES.clear();
		WRAPPED.clear();
		SHORTENED.clear();
	}

	void end() {
		Shapes.end();
		graphics.pose().popMatrix();
	}

	/**
	 * What is drawn until {@link #endLayer} is moved, see-through and smaller or larger around a point, for animations.
	 * What can be clicked stays where it is without that.
	 */
	void layer(double seen, double moveX, double moveY, double grow, double middleX, double middleY) {
		layers.push(this.seen);
		this.seen *= Math.clamp(seen, 0, 1);
		if (graphics == null) return;
		graphics.pose().pushMatrix();
		graphics.pose().translate((float) (moveX + middleX * (1 - grow)), (float) (moveY + middleY * (1 - grow)));
		graphics.pose().scale((float) grow);
	}

	void layer(double seen, double moveX, double moveY) {
		layer(seen, moveX, moveY, 1, 0, 0);
	}

	boolean layered() {
		return !layers.isEmpty();
	}

	void endLayer() {
		seen = layers.pop();
		if (graphics != null) graphics.pose().popMatrix();
	}

	/** The front of a player's head, from their skin. */
	void face(net.minecraft.world.entity.player.PlayerSkin skin, int x, int y, int size) {
		if (dry) return;
		net.minecraft.client.gui.components.PlayerFaceExtractor.extractRenderState(graphics, skin, x, y, size, Motion.fade(-1, seen));
	}

	/** There are only fonts for these sizes, see scripts/make-fonts.py. */
	private static float scaleFor(int height) {
		for (float scale : new float[] {3, 2, 1.5f}) {
			if (height >= 1080 * scale) return scale;
		}
		return 1;
	}

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath("skyblock-planner", path);
	}

	int px(double size) {
		return (int) Math.round(size * scale);
	}

	// ---- Shapes ----

	void fill(int x, int y, int w, int h, int color) {
		if (!dry && w > 0 && h > 0 && inSight(y, h)) draw(new Shapes().fill(x, y, w, h, Theme.map(color)));
	}

	void round(int x, int y, int w, int h, int radius, int color) {
		if (!dry && inSight(y, h)) draw(new Shapes().round(x, y, w, h, radius, Theme.map(color)));
	}

	void box(int x, int y, int w, int h, int radius, int color, int edge) {
		if (dry || !inSight(y, h)) return;
		int line = Math.max(1, (int) scale);
		draw(new Shapes().round(x, y, w, h, radius, Theme.map(edge)).round(x + line, y + line, w - 2 * line, h - 2 * line, radius - line, Theme.map(color)));
	}

	void outline(Rectangle place, int color) {
		if (dry) return;
		int line = Math.max(1, (int) scale);
		int mapped = Theme.map(color);
		draw(new Shapes().fill(place.x, place.y, place.width, line, mapped)
				.fill(place.x, place.y + place.height - line, place.width, line, mapped)
				.fill(place.x, place.y + line, line, place.height - 2 * line, mapped)
				.fill(place.x + place.width - line, place.y + line, line, place.height - 2 * line, mapped));
	}

	/** Draws many rectangles or corners as one, in colors that {@link Theme#map} has already changed. */
	void draw(Shapes shapes) {
		if (dry || seen <= 0) return;
		if (seen < 1) shapes.fade(seen);
		if (pose == null || !pose.equals(graphics.pose())) pose = new Matrix3x2f(graphics.pose());
		Shapes placed = shapes.place(pose, graphics.scissorStack.peek());
		if (placed != null) graphics.guiRenderState.addGuiElement(placed);
	}

	/** Whether any of these lines of pixels can be seen. Most of a long page is above or below what is shown. */
	private boolean inSight(int y, int h) {
		return y < clipBottom && y + h > clipTop;
	}

	// ---- The case openings ----

	/** In the color as it is, whatever the theme. */
	void fillPlain(int x, int y, int w, int h, int color) {
		if (!dry) draw(new Shapes().fill(x, y, w, h, color));
	}

	/** From one color at the top to another at the bottom. */
	void slope(int x, int y, int w, int h, int top, int bottom) {
		if (!dry && seen > 0 && w > 0 && h > 0) graphics.fillGradient(x, y, x + w, y + h, Motion.fade(top, seen), Motion.fade(bottom, seen));
	}

	/** The game as it is, in a circle. */
	void lensWorld(double middleX, double middleY, double radius) {
		TextureSetup world = Lens.world();
		// The picture is upside down, like all that the game draws into.
		if (world != null) lens(new Lens(world, graphics.pose(), middleX, middleY, radius).add(0, 0, width, height, 0, 1, 1, 0, Motion.fade(-1, seen), Motion.fade(-1, seen)));
	}

	void lensSlope(double middleX, double middleY, double radius, double x, double y, double w, double h, int top, int bottom) {
		float spot = Shapes.SPOT / 2f / Shapes.SIZE;
		lens(new Lens(Shapes.texture(), graphics.pose(), middleX, middleY, radius).add(x, y, w, h, spot, spot, spot, spot, Motion.fade(top, seen), Motion.fade(bottom, seen)));
	}

	/** An item of a case. @param radius of the lens, or 0 outside of it */
	void lensIcon(double middleX, double middleY, double radius, int index, double x, double y, double size, double lit) {
		if (index < 0) return;
		int sharp = CaseLoot.sharpIcon(index);
		int cell = sharp < 0 ? ICON : SHARP_ICON;
		int columns = sharp < 0 ? ICON_COLUMNS : SHARP_COLUMNS;
		int place = sharp < 0 ? index : sharp;
		double w = cell * columns;
		double h = sharp < 0 ? iconHeight() : Math.ceilDiv(CaseLoot.sharpIcons(), SHARP_COLUMNS) * SHARP_ICON;
		double left = place % columns * cell;
		double top = place / columns * cell;
		var texture = Minecraft.getInstance().getTextureManager().getTexture(sharp < 0 ? ICONS : SHARP_ICONS);
		int color = Motion.fade(Motion.mix(0xFF000000, -1, lit), seen);
		// Drawn this large, the edge would show a bit of the next icon.
		double edge = 0.5;
		lens(new Lens(TextureSetup.singleTexture(texture.getTextureView(), texture.getSampler()), graphics.pose(), middleX, middleY, radius)
				.add(x, y, size, size, (left + edge) / w, (top + edge) / h, (left + cell - edge) / w, (top + cell - edge) / h, color, color));
	}

	/** They take 26 MB, so they are only there while something rolls. */
	static void forgetSharpIcons() {
		Minecraft.getInstance().getTextureManager().release(SHARP_ICONS);
	}

	void lensEdge(double middleX, double middleY, double radius, int color) {
		lens(Lens.edge(graphics.pose(), middleX, middleY, radius, Motion.fade(color, seen)));
	}

	private void lens(Lens lens) {
		if (!dry && seen > 0 && !lens.empty()) graphics.guiRenderState.addGuiElement(lens);
	}

	void progress(int x, int y, int w, double share) {
		int h = px(6);
		round(x, y, w, h, h / 2, 0xFF2A2A2F);
		if (share > 0) round(x, y, Math.max(h, (int) (w * share * filled)), h, h / 2, share >= 1 ? DONE : ACCENT);
	}

	// ---- Text ----

	/** A font of the size, and how much it has to grow or shrink for sizes that have no font of their own. */
	private record Sized(Face face, float grow) {
	}

	private Sized sized(int size, Weight weight) {
		Sized[] known = sizes[weight.ordinal()];
		if (size >= known.length) return size(size, weight);
		if (known[size] == null) known[size] = size(size, weight);
		return known[size];
	}

	private Sized size(int size, Weight weight) {
		int wanted = letters(size);
		int file = FONT_SIZES[FONT_SIZES.length - 1];
		for (int available : FONT_SIZES) {
			if (available >= wanted) {
				file = available;
				break;
			}
		}
		return new Sized(FACES.computeIfAbsent(weight.file + "_" + file, Face::new), (float) wanted / file);
	}

	/** The size of the letters on the screen. */
	private int letters(int size) {
		return Math.max(1, Math.round(size * scale));
	}

	int textWidth(String text, int size, Weight weight) {
		Sized font = sized(size, weight);
		return Math.round(font.face.write(text, this.font).width * font.grow);
	}

	int textWidth(String text, int size, boolean bold) {
		return textWidth(text, size, bold ? Weight.MEDIUM : Weight.REGULAR);
	}

	/** Draws the text with its capital letters centered on the given height, and returns where it ends. */
	int text(String text, int x, int middle, int size, Weight weight, int color) {
		return text(text, x, middle, size, weight, color, false);
	}

	int text(String text, int x, int middle, int size, boolean bold, int color) {
		return text(text, x, middle, size, bold ? Weight.MEDIUM : Weight.REGULAR, color, false);
	}

	/** @param shadow for text that has no dark background */
	int text(String text, int x, int middle, int size, boolean bold, int color, boolean shadow) {
		return text(text, x, middle, size, bold ? Weight.MEDIUM : Weight.REGULAR, color, shadow);
	}

	int text(String text, int x, int middle, int size, Weight weight, int color, boolean shadow) {
		Sized font = sized(size, weight);
		Written written = font.face.write(text, this.font);
		int end = x + Math.round(written.width * font.grow);
		int room = letters(size);
		if (dry || seen <= 0 || !inSight(middle - room, 2 * room)) return end;
		// The capital letters of Noto Sans are 0.714 of its size high. The game puts the bottom of the letters 7 below
		// the given height, whatever the size of the font.
		float bottom = middle + size * scale * 0.357f;
		graphics.pose().pushMatrix();
		graphics.pose().translate(x, bottom - 7 * font.grow);
		graphics.pose().scale(font.grow);
		graphics.text(this.font, written.text, 0, 0, Motion.fade(Theme.map(color), seen), shadow);
		graphics.pose().popMatrix();
		return end;
	}

	/** Shortens the text with an ellipsis when it is too wide. */
	String cut(String text, int space, int size, Weight weight) {
		if (textWidth(text, size, weight) <= space) return text;
		Fit fit = new Fit(text, space, letters(size), weight);
		String known = SHORTENED.get(fit);
		if (known != null) return known;
		int length = text.length();
		while (length > 1 && measured(text.substring(0, length).stripTrailing() + "…", size, weight) > space) length--;
		String shortened = text.substring(0, length).stripTrailing() + "…";
		if (SHORTENED.size() >= REMEMBERED) SHORTENED.clear();
		SHORTENED.put(fit, shortened);
		return shortened;
	}

	String cut(String text, int space, int size, boolean bold) {
		return cut(text, space, size, bold ? Weight.MEDIUM : Weight.REGULAR);
	}

	/** The width of a text that is only tried, so it is not worth remembering. */
	private int measured(String text, int size, Weight weight) {
		Sized font = sized(size, weight);
		return Math.round(this.font.width(Component.literal(text).withStyle(font.face.style)) * font.grow);
	}

	/** Breaks the text into lines that fit. The list cannot be changed. */
	List<String> wrap(String text, int space, int size, Weight weight) {
		Fit fit = new Fit(text, space, letters(size), weight);
		List<String> known = WRAPPED.get(fit);
		if (known != null) return known;
		List<String> lines = List.copyOf(breakUp(text, space, size, weight));
		if (WRAPPED.size() >= REMEMBERED) WRAPPED.clear();
		WRAPPED.put(fit, lines);
		return lines;
	}

	private List<String> breakUp(String text, int space, int size, Weight weight) {
		List<String> lines = new ArrayList<>();
		for (String paragraph : text.split("\n")) {
			StringBuilder line = new StringBuilder();
			for (String word : paragraph.split(" ")) {
				String longer = line.isEmpty() ? word : line + " " + word;
				if (!line.isEmpty() && measured(longer, size, weight) > space) {
					lines.add(line.toString());
					line = new StringBuilder(word);
				} else {
					line = new StringBuilder(longer);
				}
			}
			lines.add(line.toString());
		}
		return lines;
	}

	/** Text in the game's own font, like the crafting table of the desktop planner. The size is the height in pixels. */
	int gameText(String text, int x, int y, int size, int color, boolean shadow) {
		float grow = Math.max(1, Math.round(size / 8f));
		if (!dry) {
			graphics.pose().pushMatrix();
			graphics.pose().translate(x, y);
			graphics.pose().scale(grow);
			graphics.text(font, Component.literal(text), 0, 0, Motion.fade(color, seen), shadow);
			graphics.pose().popMatrix();
		}
		return x + Math.round(font.width(text) * grow);
	}

	int gameTextWidth(String text, int size) {
		return Math.round(font.width(text) * Math.max(1, Math.round(size / 8f)));
	}

	void scissor(int x, int y, int w, int h) {
		if (dry) return;
		graphics.enableScissor(x, y, x + w, y + h);
		clips.push(new int[] {clipTop, clipBottom});
		clipTop = Math.max(clipTop, y);
		clipBottom = Math.min(clipBottom, y + h);
	}

	void endScissor() {
		if (dry) return;
		graphics.disableScissor();
		int[] before = clips.pop();
		clipTop = before[0];
		clipBottom = before[1];
	}

	/** The colors of the rarities in the desktop's library. */
	static int libraryTier(String tier) {
		if (tier == null) return 0xFFDDDDDD;
		return switch (tier) {
			case "LEGENDARY" -> 0xFFFFC044;
			case "EPIC" -> 0xFFDE90FF;
			case "RARE" -> 0xFF7EBAFF;
			case "UNCOMMON" -> 0xFF79EB95;
			case "MYTHIC" -> 0xFFFF87E0;
			case "DIVINE" -> 0xFF66FFFF;
			default -> 0xFFDDDDDD;
		};
	}

	static int tier(String tier) {
		return switch (tier) {
			case "UNCOMMON" -> 0xFF66EF77;
			case "RARE" -> 0xFF77AAFF;
			case "EPIC" -> 0xFFD2A0FF;
			case "LEGENDARY" -> 0xFFFFC45C;
			case "MYTHIC" -> 0xFFFF83EF;
			case "SUPREME" -> 0xFF66F3FA;
			case "SPECIAL", "VERY_SPECIAL", "UNOBTAINABLE" -> 0xFFFF7777;
			default -> 0xFFF1F3F5;
		};
	}

	// ---- Pictures ----

	/** A picture of its own texture, in its own size. */
	void picture(Identifier texture, int x, int y, int w, int h) {
		if (!dry && inSight(y, h)) graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0, 0, w, h, w, h, w, h, Motion.fade(-1, seen));
	}

	/** A square part of a texture that has several next to each other. */
	void part(Identifier texture, int index, int count, int part, int x, int y, int size) {
		if (!dry && inSight(y, size)) graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, index * part, 0, size, size, part, part, count * part, part, Motion.fade(-1, seen));
	}

	/** The icon of an item of the recipes. */
	void icon(PlannerData data, String item, int x, int y, int size) {
		PlannerData.Item found = data.items().get(item);
		if (found != null) icon(found.icon(), x, y, size);
	}

	/** The icon at this place of textures/icons.png. */
	void icon(int index, int x, int y, int size) {
		if (dry || index < 0 || !inSight(y, size)) return;
		graphics.blit(RenderPipelines.GUI_TEXTURED, ICONS, x, y, index % ICON_COLUMNS * ICON, index / ICON_COLUMNS * ICON,
				size, size, ICON, ICON, ICON_WIDTH, iconHeight(), Motion.fade(-1, seen));
	}

	/** How high the picture with all icons is. */
	private static int iconHeight() {
		if (iconHeight == 0) {
			int count = 0;
			for (PlannerData.Item item : PlannerClient.data().items().values()) count = Math.max(count, item.icon() + 1);
			count = Math.max(count, PlannerClient.library().iconCount());
			count = Math.max(count, PlannerClient.trails().iconCount());
			iconHeight = Math.ceilDiv(count, ICON_COLUMNS) * ICON;
		}
		return iconHeight;
	}
}
