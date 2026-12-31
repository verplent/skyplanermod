package io.github.verplent.skyblockplanner;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/** Draws a player who wears armor into a picture: the desktop planner's js/dye-model.js. */
public final class DyeModel {
	/** What a slot shows. look: a leather color, a material, a block or the number of a head. color: its dye, or null. */
	public record Worn(String look, String color) {
	}

	/** Where the picture looks from: the turn in degrees, its middle and how much of the model's height it shows. */
	public record View(double yaw, double pitch, double middle, double height) {
		public static final View PLAYER = new View(-30, 12, 16.7, 37);
	}

	private record Texture(int[] pixels, int width) {
	}

	/** One side of a box: its top left, top right and bottom left corner, and its part of the texture. */
	private record Side(Texture texture, int tint, boolean solid, double[][] at, int u, int v, int w, int h, double[] normal) {
	}

	private record Part(double x, double y, int w, int h, int d, boolean mirror) {
	}

	/** dye-armor.png: one material per row, then the player's skin and the blocks. */
	private static final List<String> ROWS = List.of("leather", "overlay", "chainmail", "iron", "gold", "diamond", "copper", "netherite");
	private static final List<String> BLOCKS = List.of("sponge", "clay", "glass", "leaves", "ice", "emerald", "hay", "hayTop", "lantern", "carpet");
	private static final int SKIN = 256;
	private static final int HEADS_PER_ROW = 8;
	private static final int WHITE = 0xFFFFFF;

	private static final Part HEAD = new Part(0, 28, 8, 8, 8, false);
	private static final Part BODY = new Part(0, 18, 8, 12, 4, false);
	private static final Part[] ARMS = {new Part(-6, 18, 4, 12, 4, false), new Part(6, 18, 4, 12, 4, true)};
	private static final Part[] LEGS = {new Part(-2, 6, 4, 12, 4, false), new Part(2, 6, 4, 12, 4, true)};

	/** Corners of the six sides from the top left of their picture, then right, then down: front, back, right, left, top, bottom. */
	private static final int[][][] CORNERS = {{{-1, 1, 1}, {1, 1, 1}, {-1, -1, 1}}, {{1, 1, -1}, {-1, 1, -1}, {1, -1, -1}},
			{{-1, 1, -1}, {-1, 1, 1}, {-1, -1, -1}}, {{1, 1, 1}, {1, 1, -1}, {1, -1, 1}},
			{{-1, 1, -1}, {1, 1, -1}, {-1, 1, 1}}, {{-1, -1, -1}, {1, -1, -1}, {-1, -1, 1}}};
	private static final int[][] NORMALS = {{0, 0, 1}, {0, 0, -1}, {-1, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, -1, 0}};

	private static Texture armor;
	private static Texture heads;

	private DyeModel() {
	}

	/** Only leather and metal armor takes a dye. Heads and blocks don't. */
	public static boolean canDye(String look) {
		return look.startsWith("#") || ROWS.contains(look);
	}

	private static Texture load(String name) {
		try (InputStream in = DyeModel.class.getResourceAsStream("/planner-data/" + name)) {
			if (in == null) throw new IOException("Missing " + name);
			BufferedImage image = ImageIO.read(in);
			return new Texture(image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth()), image.getWidth());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	// ---- The boxes, in the game's pixels: feet at 0, 32 high, the face looks to +z ----

	private static void box(List<Side> sides, Texture texture, Part part, double grow, double scale, int u, int v, int tint, boolean solid) {
		double[] half = {(part.w / 2.0 + grow) * scale, (part.h / 2.0 + grow) * scale, (part.d / 2.0 + grow) * scale};
		int w = part.w;
		int h = part.h;
		int d = part.d;
		int[][] uv = {{d, d, w, h}, {d + w + d, d, w, h}, {0, d, d, h}, {d + w, d, d, h}, {d, 0, w, d}, {d + w, 0, w, d}};
		int flip = part.mirror ? -1 : 1;
		for (int i = 0; i < 6; i++) {
			double[][] at = new double[3][];
			for (int c = 0; c < 3; c++) {
				int[] corner = CORNERS[i][c];
				at[c] = new double[] {part.x + flip * corner[0] * half[0], part.y + corner[1] * half[1], corner[2] * half[2]};
			}
			int[] normal = NORMALS[i];
			sides.add(new Side(texture, tint, solid, at, u + uv[i][0], v + uv[i][1], uv[i][2], uv[i][3], new double[] {flip * normal[0], normal[1], normal[2]}));
		}
	}

	private static void block(List<Side> sides, String name) {
		boolean flat = name.equals("carpet");
		double height = flat ? 0.625 : 10;
		for (int i = 0; i < 6; i++) {
			double[][] at = new double[3][];
			for (int c = 0; c < 3; c++) {
				int[] corner = CORNERS[i][c];
				at[c] = new double[] {corner[0] * 5, 23 + height / 2 * (1 + corner[1]), corner[2] * 5};
			}
			boolean end = i >= 4;
			int cell = BLOCKS.indexOf(name.equals("hay") && end ? "hayTop" : name);
			int[] normal = NORMALS[i];
			sides.add(new Side(armor, WHITE, false, at, 64 + cell % 4 * 16, SKIN + cell / 4 * 16, 16, flat && !end ? 1 : 16, new double[] {normal[0], normal[1], normal[2]}));
		}
	}

	private static void piece(List<Side> sides, int slot, Worn worn) {
		String look = worn.look;
		if (slot == 0 && Character.isDigit(look.charAt(0))) {
			int head = Integer.parseInt(look);
			int u = head % HEADS_PER_ROW * 64;
			int v = head / HEADS_PER_ROW * 16;
			Part place = new Part(0, 28.75, 8, 8, 8, false);
			box(sides, heads, place, 0, 1.1875, u, v, WHITE, false);
			box(sides, heads, place, 0.25, 1.1875, u + 32, v, WHITE, false);
			return;
		}
		if (BLOCKS.contains(look)) {
			block(sides, look);
			return;
		}
		// Dyed armor is leather in the game, whatever it was before.
		String tint = worn.color != null ? worn.color : look.startsWith("#") ? look : null;
		String[] layers = tint != null ? new String[] {"leather", "overlay"} : new String[] {look};
		for (String layer : layers) {
			int v = ROWS.indexOf(layer) * 32;
			int paint = layer.equals("leather") ? Integer.parseInt(tint.substring(1), 16) : WHITE;
			if (slot == 0) box(sides, armor, HEAD, 1, 1, 0, v, paint, false);
			if (slot == 1) box(sides, armor, BODY, 1, 1, 16, v + 16, paint, false);
			if (slot == 2) box(sides, armor, BODY, 0.5, 1, 64 + 16, v + 16, paint, false);
			// A hair bigger than the rest, so that two sides are never in exactly the same place.
			for (int i = 0; i < 2; i++) {
				if (slot == 1) box(sides, armor, ARMS[i], 1.01 + i / 100.0, 1, 40, v + 16, paint, false);
				if (slot == 2) box(sides, armor, LEGS[i], 0.51 + i / 100.0, 1, 64, v + 16, paint, false);
				if (slot == 3) box(sides, armor, LEGS[i], 1.01 + i / 100.0, 1, 0, v + 16, paint, false);
			}
		}
	}

	private static void skin(List<Side> sides, Part part, int u, int v) {
		box(sides, armor, new Part(part.x, part.y, part.w, part.h, part.d, false), 0, 1, u, SKIN + v, WHITE, true);
	}

	// ---- Drawing ----

	/** The picture as ARGB, clear where nothing is. pieces: helmet, chestplate, leggings and boots, each may be null. */
	public static int[] draw(List<Worn> pieces, View view, int width, int height) {
		// Drawn twice as big and then made smaller, so that edges are smooth.
		int[] big = render(pieces, view, width * 2, height * 2);
		int[] out = new int[width * height];
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				int at = y * 2 * width * 2 + x * 2;
				int a = 0;
				int r = 0;
				int g = 0;
				int b = 0;
				for (int from : new int[] {at, at + 1, at + width * 2, at + width * 2 + 1}) {
					int color = big[from];
					int alpha = color >>> 24;
					a += alpha;
					r += (color >> 16 & 255) * alpha;
					g += (color >> 8 & 255) * alpha;
					b += (color & 255) * alpha;
				}
				if (a > 0) out[y * width + x] = a / 4 << 24 | r / a << 16 | g / a << 8 | b / a;
			}
		}
		return out;
	}

	private static synchronized int[] render(List<Worn> pieces, View view, int width, int height) {
		if (armor == null) {
			heads = load("dye-heads.png");
			armor = load("dye-armor.png");
		}
		List<Side> sides = new ArrayList<>();
		skin(sides, HEAD, 0, 0);
		skin(sides, BODY, 16, 16);
		skin(sides, ARMS[0], 40, 16);
		skin(sides, ARMS[1], 32, 48);
		skin(sides, LEGS[0], 0, 16);
		skin(sides, LEGS[1], 16, 48);
		for (int slot = 0; slot < 4; slot++) if (pieces.get(slot) != null) piece(sides, slot, pieces.get(slot));

		int[] out = new int[width * height];
		float[] depth = new float[width * height];
		double sinY = Math.sin(Math.toRadians(view.yaw));
		double cosY = Math.cos(Math.toRadians(view.yaw));
		double sinP = Math.sin(Math.toRadians(view.pitch));
		double cosP = Math.cos(Math.toRadians(view.pitch));
		double away = 110;
		double zoom = height / view.height * away;
		for (Side side : sides) {
			double[][] seen = new double[4][];
			for (int i = 0; i < 4; i++) {
				double[] at = i < 3 ? side.at[i].clone() : new double[3];
				if (i == 3) for (int axis = 0; axis < 3; axis++) at[axis] = side.at[1][axis] + side.at[2][axis] - side.at[0][axis];
				at[1] -= view.middle;
				double x = at[0] * cosY + at[2] * sinY;
				double z = at[2] * cosY - at[0] * sinY;
				double near = 1 / (away - (z * cosP + at[1] * sinP));
				seen[i] = new double[] {width / 2.0 + x * zoom * near, height / 2.0 - (at[1] * cosP - z * sinP) * zoom * near, near};
			}
			double nz = side.normal[2] * cosY - side.normal[0] * sinY;
			double up = side.normal[1] * cosP - nz * sinP;
			double front = nz * cosP + side.normal[1] * sinP;
			// Two lights from above like in the game: one from the front, one from behind.
			double lit = Math.min(1, 0.5 + 0.6 * (Math.max(0, 0.81 * up + 0.58 * front) + Math.max(0, 0.81 * up - 0.58 * front)) + 0.1 * Math.abs(front));
			triangle(out, depth, width, height, side, lit, seen[0], seen[1], seen[2], 0, 0, side.w, 0, 0, side.h);
			triangle(out, depth, width, height, side, lit, seen[1], seen[3], seen[2], side.w, 0, side.w, side.h, 0, side.h);
		}
		return out;
	}

	private static void triangle(int[] out, float[] depth, int width, int height, Side side, double lit, double[] p, double[] q, double[] r,
			double pu, double pv, double qu, double qv, double ru, double rv) {
		double area = (q[0] - p[0]) * (r[1] - p[1]) - (q[1] - p[1]) * (r[0] - p[0]);
		// Nobody sees the inside of a solid box.
		if (Math.abs(area) < 1e-6 || side.solid && area < 0) return;
		int top = Math.max(0, (int) Math.floor(Math.min(p[1], Math.min(q[1], r[1]))));
		int bottom = Math.min(height - 1, (int) Math.ceil(Math.max(p[1], Math.max(q[1], r[1]))));
		double mr = (side.tint >> 16 & 255) / 255.0 * lit;
		double mg = (side.tint >> 8 & 255) / 255.0 * lit;
		double mb = (side.tint & 255) / 255.0 * lit;
		int[] pixels = side.texture.pixels;
		int stride = side.texture.width;
		// How much of q and r is in a point, and how that changes from one point to the next.
		double stepQ = (r[1] - p[1]) / area;
		double stepR = (p[1] - q[1]) / area;
		double stepP = -stepQ - stepR;
		double[] steps = {stepP, stepQ, stepR};
		double stepNear = stepP * p[2] + stepQ * q[2] + stepR * r[2];
		double stepU = stepP * pu * p[2] + stepQ * qu * q[2] + stepR * ru * r[2];
		double stepV = stepP * pv * p[2] + stepQ * qv * q[2] + stepR * rv * r[2];
		double[] start = new double[3];
		for (int y = top; y <= bottom; y++) {
			double py = y + 0.5 - p[1];
			start[1] = ((0.5 - p[0]) * (r[1] - p[1]) - py * (r[0] - p[0])) / area;
			start[2] = ((q[0] - p[0]) * py - (q[1] - p[1]) * (0.5 - p[0])) / area;
			start[0] = 1 - start[1] - start[2];
			// The part of this line that is inside the triangle.
			double from = 0;
			double to = width - 1;
			for (int i = 0; i < 3; i++) {
				if (steps[i] > 0) from = Math.max(from, Math.ceil(-start[i] / steps[i]));
				else if (steps[i] < 0) to = Math.min(to, Math.floor(-start[i] / steps[i]));
				else if (start[i] < 0) to = -1;
			}
			if (from > to) continue;
			double near = start[0] * p[2] + start[1] * q[2] + start[2] * r[2] + from * stepNear;
			double tu = start[0] * pu * p[2] + start[1] * qu * q[2] + start[2] * ru * r[2] + from * stepU;
			double tv = start[0] * pv * p[2] + start[1] * qv * q[2] + start[2] * rv * r[2] + from * stepV;
			for (int x = (int) from; x <= to; x++, near += stepNear, tu += stepU, tv += stepV) {
				int at = y * width + x;
				// The second layer of leather lies exactly on the first.
				if (near < depth[at] - 1e-7) continue;
				int u = side.u + Math.clamp((int) (tu / near), 0, side.w - 1);
				int v = side.v + Math.clamp((int) (tv / near), 0, side.h - 1);
				int color = pixels[v * stride + u];
				int alpha = color >>> 24;
				if (alpha < 26) continue;
				int red = (int) ((color >> 16 & 255) * mr);
				int green = (int) ((color >> 8 & 255) * mg);
				int blue = (int) ((color & 255) * mb);
				int behind = out[at];
				if (alpha < 255 && behind != 0) { // Something shows through, like behind glass.
					red = (red * alpha + (behind >> 16 & 255) * (255 - alpha)) / 255;
					green = (green * alpha + (behind >> 8 & 255) * (255 - alpha)) / 255;
					blue = (blue * alpha + (behind & 255) * (255 - alpha)) / 255;
					alpha = Math.max(alpha, behind >>> 24);
				}
				out[at] = alpha << 24 | red << 16 | green << 8 | blue;
				depth[at] = (float) near;
			}
		}
	}
}
