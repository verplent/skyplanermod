package io.github.verplent.skyblockplanner.client;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.verplent.skyblockplanner.PlannerData;
import java.awt.Rectangle;
import java.util.HashMap;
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

	private static final int ICON = 48;
	private static final int ICON_COLUMNS = 60;
	private static final int ICON_WIDTH = ICON * ICON_COLUMNS;
	private static final Identifier ICONS = id("textures/icons.png");

	private static final Map<Integer, Identifier> DISCS = new HashMap<>();
	private static final Map<String, Style> FONTS = new HashMap<>();
	private static Map<String, Integer> icons;
	private static int iconHeight;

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

	/** There are only fonts for these sizes, see scripts/make-assets.py. */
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
		if (w > 0 && h > 0) graphics.fill(x, y, x + w, y + h, color);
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
		graphics.blit(RenderPipelines.GUI_TEXTURED, disc, x, y, u, v, r, r, r, r, size, size, color);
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

	private Component styled(String text, int size, boolean bold) {
		String file = (bold ? "semibold_" : "regular_") + Math.round(size * scale);
		return Component.literal(text).withStyle(FONTS.computeIfAbsent(file, name -> Style.EMPTY.withFont(new FontDescription.Resource(id(name)))));
	}

	int textWidth(String text, int size, boolean bold) {
		return font.width(styled(text, size, bold));
	}

	/** Draws the text with its capital letters centered on the given height, and returns where it ends. */
	int text(String text, int x, int middle, int size, boolean bold, int color) {
		return text(text, x, middle, size, bold, color, false);
	}

	/** @param shadow for text that has no dark background */
	int text(String text, int x, int middle, int size, boolean bold, int color, boolean shadow) {
		// The game puts the bottom of the letters 7 below the given height, whatever the size of the font.
		int bottom = middle + Math.round(size * scale * 0.364f);
		Component styled = styled(text, size, bold);
		graphics.text(font, styled, x, bottom - 7, color, shadow);
		return x + font.width(styled);
	}

	/** Shortens the text with an ellipsis when it is too wide. */
	String cut(String text, int space, int size, boolean bold) {
		if (textWidth(text, size, bold) <= space) return text;
		int length = text.length();
		while (length > 1 && textWidth(text.substring(0, length).stripTrailing() + "…", size, bold) > space) length--;
		return text.substring(0, length).stripTrailing() + "…";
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

	void icon(PlannerData data, String item, int x, int y, int size) {
		if (icons == null) {
			icons = new HashMap<>();
			for (String name : data.items().keySet()) icons.put(name, icons.size());
			iconHeight = Math.ceilDiv(icons.size(), ICON_COLUMNS) * ICON;
		}
		Integer index = icons.get(item);
		if (index == null) return;
		graphics.blit(RenderPipelines.GUI_TEXTURED, ICONS, x, y, index % ICON_COLUMNS * ICON, index / ICON_COLUMNS * ICON,
				size, size, ICON, ICON, ICON_WIDTH, iconHeight, -1);
	}
}
