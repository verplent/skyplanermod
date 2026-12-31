package io.github.verplent.skyblockplanner.client;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.verplent.skyblockplanner.PlannerData;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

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
	private static final int ICON_WIDTH = ICON * ICON_COLUMNS;
	private static final Identifier ICONS = id("textures/icons.png");
	/** The pixel sizes of the fonts that scripts/make-fonts.py makes. */
	private static final int[] FONT_SIZES = {9, 10, 11, 12, 13, 14, 15, 16, 18, 20, 21, 22, 24, 26, 28, 30, 32, 40, 42, 56};

	private static final Map<Integer, Identifier> DISCS = new HashMap<>();
	private static final Map<String, Style> FONTS = new HashMap<>();
	private static int iconHeight;

	/** While on, nothing is drawn: the planner measures how high a card gets before it draws its background. */
	boolean dry;
	private final GuiGraphicsExtractor graphics;
	private final Font font;
	private final float scale;
	final int width;
	final int height;

	/** Everything between this and {@link #end} is in pixels of the window. */
	Ui(GuiGraphicsExtractor graphics) {
		Minecraft client = Minecraft.getInstance();
		this.graphics = graphics;
		this.font = client.font;
		this.width = client.getWindow().getWidth();
		this.height = client.getWindow().getHeight();
		this.scale = scaleFor(height);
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

	void end() {
		graphics.pose().popMatrix();
	}

	/** The front of a player's head, from their skin. */
	void face(net.minecraft.world.entity.player.PlayerSkin skin, int x, int y, int size) {
		if (dry) return;
		net.minecraft.client.gui.components.PlayerFaceExtractor.extractRenderState(graphics, skin, x, y, size);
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
		if (!dry && w > 0 && h > 0) graphics.fill(x, y, x + w, y + h, Theme.map(color));
	}

	void round(int x, int y, int w, int h, int radius, int color) {
		int r = Math.min(radius, Math.min(w, h) / 2);
		if (r <= 0) {
			fill(x, y, w, h, color);
			return;
		}
		Identifier disc = DISCS.computeIfAbsent(r, Ui::disc);
		int size = 2 * r;
		corner(disc, x, y, 0, 0, r, size, color);
		corner(disc, x + w - r, y, r, 0, r, size, color);
		corner(disc, x, y + h - r, 0, r, r, size, color);
		corner(disc, x + w - r, y + h - r, r, r, r, size, color);
		fill(x + r, y, w - size, r, color);
		fill(x, y + r, w, h - size, color);
		fill(x + r, y + h - r, w - size, r, color);
	}

	private void corner(Identifier disc, int x, int y, int u, int v, int r, int size, int color) {
		if (dry) return;
		graphics.blit(RenderPipelines.GUI_TEXTURED, disc, x, y, u, v, r, r, r, r, size, size, Theme.map(color));
	}

	/** A white circle with smooth edges, which the corners take their quarters from. */
	private static Identifier disc(int radius) {
		int size = 2 * radius;
		NativeImage image = new NativeImage(size, size, true);
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				double distance = Math.hypot(x + 0.5 - radius, y + 0.5 - radius);
				int alpha = (int) Math.round(255 * Math.clamp(radius - distance + 0.5, 0, 1));
				image.setPixel(x, y, alpha << 24 | 0xFFFFFF);
			}
		}
		Identifier id = id("disc/" + radius);
		Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(id::toString, image));
		return id;
	}

	void box(int x, int y, int w, int h, int radius, int color, int edge) {
		int line = Math.max(1, (int) scale);
		round(x, y, w, h, radius, edge);
		round(x + line, y + line, w - 2 * line, h - 2 * line, radius - line, color);
	}

	void outline(Rectangle place, int color) {
		int line = Math.max(1, (int) scale);
		fill(place.x, place.y, place.width, line, color);
		fill(place.x, place.y + place.height - line, place.width, line, color);
		fill(place.x, place.y + line, line, place.height - 2 * line, color);
		fill(place.x + place.width - line, place.y + line, line, place.height - 2 * line, color);
	}

	void progress(int x, int y, int w, double share) {
		int h = px(6);
		round(x, y, w, h, h / 2, 0xFF2A2A2F);
		if (share > 0) round(x, y, Math.max(h, (int) (w * share)), h, h / 2, share >= 1 ? DONE : ACCENT);
	}

	// ---- Text ----

	/** A font of the size, and how much it has to grow or shrink for sizes that have no font of their own. */
	private record Sized(Style style, float grow) {
	}

	private Sized sized(int size, Weight weight) {
		int wanted = Math.max(1, Math.round(size * scale));
		int file = FONT_SIZES[FONT_SIZES.length - 1];
		for (int available : FONT_SIZES) {
			if (available >= wanted) {
				file = available;
				break;
			}
		}
		String name = weight.file + "_" + file;
		Style style = FONTS.computeIfAbsent(name, key -> Style.EMPTY.withFont(new FontDescription.Resource(id(key))));
		return new Sized(style, (float) wanted / file);
	}

	int textWidth(String text, int size, Weight weight) {
		Sized font = sized(size, weight);
		return Math.round(this.font.width(Component.literal(text).withStyle(font.style)) * font.grow);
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
		Component styled = Component.literal(text).withStyle(font.style);
		if (dry) return x + Math.round(this.font.width(styled) * font.grow);
		// The capital letters of Noto Sans are 0.714 of its size high. The game puts the bottom of the letters 7 below
		// the given height, whatever the size of the font.
		float bottom = middle + size * scale * 0.357f;
		graphics.pose().pushMatrix();
		graphics.pose().translate(x, bottom - 7 * font.grow);
		graphics.pose().scale(font.grow);
		graphics.text(this.font, styled, 0, 0, Theme.map(color), shadow);
		graphics.pose().popMatrix();
		return x + Math.round(this.font.width(styled) * font.grow);
	}

	/** Shortens the text with an ellipsis when it is too wide. */
	String cut(String text, int space, int size, Weight weight) {
		if (textWidth(text, size, weight) <= space) return text;
		int length = text.length();
		while (length > 1 && textWidth(text.substring(0, length).stripTrailing() + "…", size, weight) > space) length--;
		return text.substring(0, length).stripTrailing() + "…";
	}

	String cut(String text, int space, int size, boolean bold) {
		return cut(text, space, size, bold ? Weight.MEDIUM : Weight.REGULAR);
	}

	/** Breaks the text into lines that fit. */
	List<String> wrap(String text, int space, int size, Weight weight) {
		List<String> lines = new ArrayList<>();
		for (String paragraph : text.split("\n")) {
			StringBuilder line = new StringBuilder();
			for (String word : paragraph.split(" ")) {
				String longer = line.isEmpty() ? word : line + " " + word;
				if (!line.isEmpty() && textWidth(longer, size, weight) > space) {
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
			graphics.text(font, Component.literal(text), 0, 0, color, shadow);
			graphics.pose().popMatrix();
		}
		return x + Math.round(font.width(text) * grow);
	}

	int gameTextWidth(String text, int size) {
		return Math.round(font.width(text) * Math.max(1, Math.round(size / 8f)));
	}

	void scissor(int x, int y, int w, int h) {
		if (!dry) graphics.enableScissor(x, y, x + w, y + h);
	}

	void endScissor() {
		if (!dry) graphics.disableScissor();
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
		if (!dry) graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0, 0, w, h, w, h, w, h, -1);
	}

	/** The icon of an item of the recipes. */
	void icon(PlannerData data, String item, int x, int y, int size) {
		PlannerData.Item found = data.items().get(item);
		if (found != null) icon(found.icon(), x, y, size);
	}

	/** The icon at this place of textures/icons.png. */
	void icon(int index, int x, int y, int size) {
		if (dry || index < 0) return;
		if (iconHeight == 0) {
			int count = 0;
			for (PlannerData.Item item : PlannerClient.data().items().values()) count = Math.max(count, item.icon() + 1);
			count = Math.max(count, PlannerClient.library().iconCount());
			count = Math.max(count, PlannerClient.trails().iconCount());
			iconHeight = Math.ceilDiv(count, ICON_COLUMNS) * ICON;
		}
		graphics.blit(RenderPipelines.GUI_TEXTURED, ICONS, x, y, index % ICON_COLUMNS * ICON, index / ICON_COLUMNS * ICON,
				size, size, ICON, ICON, ICON_WIDTH, iconHeight, -1);
	}
}
