package io.github.verplent.skyblockplanner.client;

import io.github.verplent.skyblockplanner.Motion;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2fc;

/**
 * Rectangles and round corners that the game takes as one thing to draw. For everything it is given, the game compares
 * its place with that of everything it already has, so a page of single corners and edges took most of a frame. All
 * shapes also share one picture: a white spot for what is filled, and a circle of each size for the corners.
 */
final class Shapes implements GuiElementRenderState {
	private static final Identifier ID = Identifier.fromNamespaceAndPath("skyblock-planner", "shapes");
	static final int SIZE = 512;
	/** Around the white spot, which rectangles take their color from. */
	static final int SPOT = 4;
	/** Numbers per rectangle: its two corners and those of its part of the picture. */
	private static final int STEP = 8;

	private static DynamicTexture picture;
	/** Where the circle of each radius starts, as y * SIZE + x. */
	private static final Map<Integer, Integer> CIRCLES = new HashMap<>();
	private static int nextX;
	private static int nextY;
	private static int rowHeight;
	private static boolean changed;
	private static boolean full;

	private float[] places = new float[STEP * 7];
	private int[] colors = new int[7];
	private int count;
	private int left = Integer.MAX_VALUE;
	private int top = Integer.MAX_VALUE;
	private int right = Integer.MIN_VALUE;
	private int bottom = Integer.MIN_VALUE;
	private Matrix3x2fc pose;
	private TextureSetup texture;
	private ScreenRectangle scissor;
	private ScreenRectangle bounds;

	/** Adds a rectangle. Later ones are drawn over earlier ones. */
	Shapes fill(int x, int y, int w, int h, int color) {
		if (w > 0 && h > 0) add(x, y, w, h, SPOT / 2f, SPOT / 2f, 0, 0, color);
		return this;
	}

	/** Adds a rectangle with round corners. */
	Shapes round(int x, int y, int w, int h, int radius, int color) {
		int r = Math.min(radius, Math.min(w, h) / 2);
		int circle = r <= 0 ? -1 : circle(r);
		if (circle < 0) return fill(x, y, w, h, color);
		int u = circle % SIZE;
		int v = circle / SIZE;
		add(x, y, r, r, u, v, r, r, color);
		add(x + w - r, y, r, r, u + r, v, r, r, color);
		add(x, y + h - r, r, r, u, v + r, r, r, color);
		add(x + w - r, y + h - r, r, r, u + r, v + r, r, r, color);
		fill(x + r, y, w - 2 * r, r, color);
		fill(x, y + r, w, h - 2 * r, color);
		return fill(x + r, y + h - r, w - 2 * r, r, color);
	}

	private void add(int x, int y, int w, int h, float u, float v, int uw, int vh, int color) {
		if (count == colors.length) {
			places = java.util.Arrays.copyOf(places, places.length * 2);
			colors = java.util.Arrays.copyOf(colors, count * 2);
		}
		int at = count * STEP;
		places[at] = x;
		places[at + 1] = y;
		places[at + 2] = x + w;
		places[at + 3] = y + h;
		places[at + 4] = u / SIZE;
		places[at + 5] = v / SIZE;
		places[at + 6] = (u + uw) / SIZE;
		places[at + 7] = (v + vh) / SIZE;
		colors[count++] = color;
		left = Math.min(left, x);
		top = Math.min(top, y);
		right = Math.max(right, x + w);
		bottom = Math.max(bottom, y + h);
	}

	/** Makes all of it more see-through. */
	void fade(double part) {
		for (int i = 0; i < count; i++) colors[i] = Motion.fade(colors[i], part);
	}

	/** Ready to draw, or null if nothing of it can be seen. */
	Shapes place(Matrix3x2fc pose, ScreenRectangle scissor) {
		if (count == 0) return null;
		ScreenRectangle all = new ScreenRectangle(left, top, right - left, bottom - top).transformMaxBounds(pose);
		bounds = scissor == null ? all : scissor.intersection(all);
		if (bounds == null) return null;
		this.pose = pose;
		this.scissor = scissor;
		texture = texture();
		return this;
	}

	/** The picture, with its white spot at the top left. */
	static TextureSetup texture() {
		DynamicTexture shared = picture();
		return TextureSetup.singleTexture(shared.getTextureView(), shared.getSampler());
	}

	// ---- The picture ----

	private static DynamicTexture picture() {
		if (picture == null) {
			picture = new DynamicTexture(ID::toString, new NativeImage(SIZE, SIZE, true));
			Minecraft.getInstance().getTextureManager().register(ID, picture);
			clear();
		}
		return picture;
	}

	private static void clear() {
		NativeImage image = picture.getPixels();
		image.fillRect(0, 0, SIZE, SIZE, 0);
		image.fillRect(0, 0, SPOT, SPOT, 0xFFFFFFFF);
		CIRCLES.clear();
		nextX = SPOT + 1;
		nextY = 0;
		rowHeight = SPOT;
		changed = true;
		full = false;
	}

	/** Where the circle of this radius is, or -1 if there is no room for it until the next frame. */
	private static int circle(int radius) {
		Integer known = CIRCLES.get(radius);
		if (known != null) return known;
		NativeImage image = picture().getPixels();
		int size = 2 * radius;
		if (nextX + size > SIZE) {
			nextX = 0;
			nextY += rowHeight + 1;
			rowHeight = 0;
		}
		if (size > SIZE || nextY + size > SIZE) {
			full = size <= SIZE;
			return -1;
		}
		// White, with smooth edges.
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				double distance = Math.hypot(x + 0.5 - radius, y + 0.5 - radius);
				int alpha = (int) Math.round(255 * Math.clamp(radius - distance + 0.5, 0, 1));
				image.setPixel(nextX + x, nextY + y, alpha << 24 | 0xFFFFFF);
			}
		}
		int place = nextY * SIZE + nextX;
		CIRCLES.put(radius, place);
		nextX += size + 1;
		rowHeight = Math.max(rowHeight, size);
		changed = true;
		return place;
	}

	/** Before the first shape of a frame: starts over when the sizes of many windows have filled the picture. */
	static void begin() {
		if (full) clear();
	}

	/** After the last shape of a frame, and before the game draws it. */
	static void end() {
		if (!changed || picture == null) return;
		picture.upload();
		changed = false;
	}

	// ---- What the game asks ----

	@Override
	public void buildVertices(VertexConsumer to) {
		for (int i = 0; i < count; i++) {
			int at = i * STEP;
			float x0 = places[at];
			float y0 = places[at + 1];
			float x1 = places[at + 2];
			float y1 = places[at + 3];
			float u0 = places[at + 4];
			float v0 = places[at + 5];
			float u1 = places[at + 6];
			float v1 = places[at + 7];
			int color = colors[i];
			to.addVertexWith2DPose(pose, x0, y0).setUv(u0, v0).setColor(color);
			to.addVertexWith2DPose(pose, x0, y1).setUv(u0, v1).setColor(color);
			to.addVertexWith2DPose(pose, x1, y1).setUv(u1, v1).setColor(color);
			to.addVertexWith2DPose(pose, x1, y0).setUv(u1, v0).setColor(color);
		}
	}

	@Override
	public RenderPipeline pipeline() {
		return RenderPipelines.GUI_TEXTURED;
	}

	@Override
	public TextureSetup textureSetup() {
		return texture;
	}

	@Override
	public ScreenRectangle scissorArea() {
		return scissor;
	}

	@Override
	public ScreenRectangle bounds() {
		return bounds;
	}
}
