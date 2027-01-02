package io.github.verplent.skyblockplanner.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import io.github.verplent.skyblockplanner.Motion;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

/** Parts of pictures that are cut off at a circle, line by line, because the game can only cut off at rectangles. In pixels of the window. */
public final class Lens implements GuiElementRenderState {
	/** Numbers per rectangle, which is a line of the circle or a whole picture: its two corners and those of its part of the picture. */
	private static final int STEP = 8;

	/** For the picture of the game, which is never transparent. */
	private static final RenderPipeline WORLD = RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
			.withLocation(Identifier.fromNamespaceAndPath("skyblock-planner", "pipeline/lens"))
			//? if >=26.3 {
			.withFragmentShader(Identifier.fromNamespaceAndPath("skyblock-planner", "core/lens"))
			//?} else {
			/*.withFragmentShader(Identifier.fromNamespaceAndPath("skyblock-planner", "core/lens_26_2"))
			*///?}
			.build();

	/** The game without anything over it, as it was drawn in this frame. */
	private static GpuTexture world;
	private static GpuTextureView worldView;
	private static boolean wanted;

	private final double middleX;
	private final double middleY;
	private final double radius;
	private final TextureSetup texture;
	private final Matrix3x2fc pose;
	private final ScreenRectangle bounds;
	private float[] parts = new float[STEP * 16];
	/** At the top and at the bottom of each. */
	private int[] colors = new int[2 * 16];
	private int count;

	/** @param radius where the picture is cut off, or 0 to keep all of it */
	Lens(TextureSetup texture, Matrix3x2fc pose, double middleX, double middleY, double radius) {
		this.texture = texture;
		this.pose = new Matrix3x2f(pose);
		this.middleX = middleX;
		this.middleY = middleY;
		this.radius = radius;
		if (radius <= 0) {
			var window = Minecraft.getInstance().getWindow();
			bounds = new ScreenRectangle(0, 0, window.getWidth(), window.getHeight()).transformMaxBounds(pose);
			return;
		}
		int r = (int) Math.ceil(radius);
		bounds = new ScreenRectangle((int) middleX - r, (int) middleY - r, 2 * r, 2 * r).transformMaxBounds(pose);
	}

	/** Adds a part of the picture, from one color at the top to another at the bottom. */
	Lens add(double x, double y, double w, double h, double u0, double v0, double u1, double v1, int top, int bottom) {
		if (radius <= 0) {
			put(x, y, x + w, y + h, u0, v0, u1, v1, top, bottom);
			return this;
		}
		// Each line belongs to one part only, so that two parts that touch have no gap.
		int from = (int) Math.ceil(Math.max(y, middleY - radius));
		int to = (int) Math.ceil(Math.min(y + h, middleY + radius));
		for (int line = from; line < to; line++) {
			double away = line + 0.5 - middleY;
			double half = Math.sqrt(Math.max(0, radius * radius - away * away));
			double left = Math.max(x, middleX - half);
			double right = Math.min(x + w, middleX + half);
			if (right <= left) continue;
			int color = Motion.mix(top, bottom, (line + 0.5 - y) / h);
			put(left, line, right, line + 1, u0 + (u1 - u0) * (left - x) / w, v0 + (v1 - v0) * (line - y) / h, u0 + (u1 - u0) * (right - x) / w,
					v0 + (v1 - v0) * (line + 1 - y) / h, color, color);
		}
		return this;
	}

	private void put(double left, double top, double right, double bottom, double u0, double v0, double u1, double v1, int topColor, int bottomColor) {
		if (count == colors.length / 2) {
			parts = Arrays.copyOf(parts, parts.length * 2);
			colors = Arrays.copyOf(colors, colors.length * 2);
		}
		int at = count * STEP;
		parts[at] = (float) left;
		parts[at + 1] = (float) top;
		parts[at + 2] = (float) right;
		parts[at + 3] = (float) bottom;
		parts[at + 4] = (float) u0;
		parts[at + 5] = (float) v0;
		parts[at + 6] = (float) u1;
		parts[at + 7] = (float) v1;
		colors[count * 2] = topColor;
		colors[count * 2 + 1] = bottomColor;
		count++;
	}

	boolean empty() {
		return count == 0;
	}

	// ---- Its edge ----

	private static final Identifier EDGE = Identifier.fromNamespaceAndPath("skyblock-planner", "lens-edge");
	private static final int EDGE_SIZE = 1024;
	/** How large the lens is in the picture of its edge. The rest is its shadow. */
	private static final double EDGE_RADIUS = 0.86;
	private static DynamicTexture edge;

	/** A bright ring with a shadow around it. It also hides that the circle itself is cut off line by line. */
	static Lens edge(Matrix3x2fc pose, double middleX, double middleY, double radius, int color) {
		if (edge == null) {
			NativeImage image = new NativeImage(EDGE_SIZE, EDGE_SIZE, true);
			double half = EDGE_SIZE / 2.0;
			for (int y = 0; y < EDGE_SIZE; y++) {
				for (int x = 0; x < EDGE_SIZE; x++) {
					double away = Math.hypot(x + 0.5 - half, y + 0.5 - half) - half * EDGE_RADIUS;
					// The ring is 7 wide and starts a bit inside.
					double ring = Math.clamp(4.5 - Math.abs(away), 0, 1);
					double shadow = away < 0 ? 0.35 * Math.clamp(1 + away / 26, 0, 1) : 0.6 * Math.pow(Math.clamp(1 - away / (half * (1 - EDGE_RADIUS)), 0, 1), 2);
					double alpha = ring + shadow * (1 - ring);
					int light = alpha <= 0 ? 0 : (int) Math.round(255 * ring / alpha);
					image.setPixel(x, y, (int) Math.round(255 * alpha) << 24 | light << 16 | light << 8 | light);
				}
			}
			edge = new DynamicTexture(EDGE::toString, image);
			Minecraft.getInstance().getTextureManager().register(EDGE, edge);
		}
		double size = radius / EDGE_RADIUS;
		TextureSetup texture = TextureSetup.singleTexture(edge.getTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
		return new Lens(texture, pose, middleX, middleY, 0).add(middleX - size, middleY - size, 2 * size, 2 * size, 0, 0, 1, 1, color, color);
	}

	// ---- The game behind it ----

	/** Asks for the picture of this frame, and returns it. It is taken before the game draws its overlays. */
	static TextureSetup world() {
		GpuTexture main = Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTexture();
		if (main == null) return null;
		if (world == null || world.getWidth(0) != main.getWidth(0) || world.getHeight(0) != main.getHeight(0) || world.getFormat() != main.getFormat()) {
			forgetWorld();
			world = RenderSystem.getDevice().createTexture("SkyBlock Planner lens", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, main.getFormat(),
					main.getWidth(0), main.getHeight(0), 1, 1);
			worldView = RenderSystem.getDevice().createTextureView(world);
		}
		wanted = true;
		return TextureSetup.singleTexture(worldView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
	}

	/** Called before the game draws everything that is over the world. */
	public static void beforeGui() {
		if (!wanted || world == null) return;
		wanted = false;
		GpuTexture main = Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTexture();
		if (main == null || world.getWidth(0) != main.getWidth(0) || world.getHeight(0) != main.getHeight(0)) return;
		RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(main, world, 0, 0, 0, 0, 0, main.getWidth(0), main.getHeight(0));
	}

	/** It is as large as the window, so it is not kept when nothing needs it. */
	static void forget() {
		forgetWorld();
		if (edge != null) {
			// This also closes it.
			Minecraft.getInstance().getTextureManager().release(EDGE);
			edge = null;
			Ui.forgetSharpIcons();
		}
	}

	private static void forgetWorld() {
		if (worldView != null) worldView.close();
		if (world != null) world.close();
		world = null;
		worldView = null;
		wanted = false;
	}

	// ---- What the game asks ----

	@Override
	public void buildVertices(VertexConsumer to) {
		for (int i = 0; i < count; i++) {
			int at = i * STEP;
			float x0 = parts[at];
			float y0 = parts[at + 1];
			float x1 = parts[at + 2];
			float y1 = parts[at + 3];
			float u0 = parts[at + 4];
			float v0 = parts[at + 5];
			float u1 = parts[at + 6];
			float v1 = parts[at + 7];
			to.addVertexWith2DPose(pose, x0, y0).setUv(u0, v0).setColor(colors[2 * i]);
			to.addVertexWith2DPose(pose, x0, y1).setUv(u0, v1).setColor(colors[2 * i + 1]);
			to.addVertexWith2DPose(pose, x1, y1).setUv(u1, v1).setColor(colors[2 * i + 1]);
			to.addVertexWith2DPose(pose, x1, y0).setUv(u1, v0).setColor(colors[2 * i]);
		}
	}

	@Override
	public RenderPipeline pipeline() {
		return worldView != null && worldView == texture.texure0() ? WORLD : RenderPipelines.GUI_TEXTURED;
	}

	@Override
	public TextureSetup textureSetup() {
		return texture;
	}

	@Override
	public ScreenRectangle scissorArea() {
		return null;
	}

	@Override
	public ScreenRectangle bounds() {
		return bounds;
	}
}
