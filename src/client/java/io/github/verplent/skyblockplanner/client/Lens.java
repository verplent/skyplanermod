package io.github.verplent.skyblockplanner.client;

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
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

/** Parts of pictures that are cut off at a circle, line by line, because the game can only cut off at rectangles. In pixels of the window. */
public final class Lens implements GuiElementRenderState {
	/** Numbers per line: x, y, width, and its part of the picture. */
	private static final int STEP = 7;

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
	private float[] lines = new float[STEP * 512];
	private int[] colors = new int[512];
	private int count;

	Lens(TextureSetup texture, Matrix3x2fc pose, double middleX, double middleY, double radius) {
		this.texture = texture;
		this.pose = new Matrix3x2f(pose);
		this.middleX = middleX;
		this.middleY = middleY;
		this.radius = radius;
		int r = (int) Math.ceil(radius);
		bounds = new ScreenRectangle((int) middleX - r, (int) middleY - r, 2 * r, 2 * r).transformMaxBounds(pose);
	}

	/** Adds a part of the picture, from one color at the top to another at the bottom. */
	Lens add(double x, double y, double w, double h, double u0, double v0, double u1, double v1, int top, int bottom) {
		// Each line belongs to one part only, so that two parts that touch have no gap.
		int from = (int) Math.ceil(Math.max(y, middleY - radius));
		int to = (int) Math.ceil(Math.min(y + h, middleY + radius));
		for (int line = from; line < to; line++) {
			double away = line + 0.5 - middleY;
			double half = Math.sqrt(Math.max(0, radius * radius - away * away));
			double left = Math.max(x, middleX - half);
			double right = Math.min(x + w, middleX + half);
			if (right <= left) continue;
			if (count == colors.length) {
				lines = Arrays.copyOf(lines, lines.length * 2);
				colors = Arrays.copyOf(colors, count * 2);
			}
			int at = count * STEP;
			lines[at] = (float) left;
			lines[at + 1] = line;
			lines[at + 2] = (float) right;
			lines[at + 3] = (float) (u0 + (u1 - u0) * (left - x) / w);
			lines[at + 4] = (float) (v0 + (v1 - v0) * (line - y) / h);
			lines[at + 5] = (float) (u0 + (u1 - u0) * (right - x) / w);
			lines[at + 6] = (float) (v0 + (v1 - v0) * (line + 1 - y) / h);
			colors[count++] = Motion.mix(top, bottom, (line + 0.5 - y) / h);
		}
		return this;
	}

	boolean empty() {
		return count == 0;
	}

	// ---- The game behind it ----

	/** Asks for the picture of this frame, and returns it. It is taken before the game draws its overlays. */
	static TextureSetup world() {
		GpuTexture main = Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTexture();
		if (main == null) return null;
		if (world == null || world.getWidth(0) != main.getWidth(0) || world.getHeight(0) != main.getHeight(0) || world.getFormat() != main.getFormat()) {
			forget();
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
			float x0 = lines[at];
			float y0 = lines[at + 1];
			float x1 = lines[at + 2];
			float u0 = lines[at + 3];
			float v0 = lines[at + 4];
			float u1 = lines[at + 5];
			float v1 = lines[at + 6];
			to.addVertexWith2DPose(pose, x0, y0).setUv(u0, v0).setColor(colors[i]);
			to.addVertexWith2DPose(pose, x0, y0 + 1).setUv(u0, v1).setColor(colors[i]);
			to.addVertexWith2DPose(pose, x1, y0 + 1).setUv(u1, v1).setColor(colors[i]);
			to.addVertexWith2DPose(pose, x1, y0).setUv(u1, v0).setColor(colors[i]);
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
