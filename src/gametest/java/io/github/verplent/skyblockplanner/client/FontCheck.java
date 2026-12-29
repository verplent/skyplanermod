package io.github.verplent.skyblockplanner.client;

import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.Platform;
import org.lwjgl.system.linux.DynamicLinkLoader;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FreeType;

/**
 * Loads a font on Linux while the browser starts, as a game with many mods does. Without {@link FontLibrary}, the game
 * crashes in {@link #run}.
 */
public final class FontCheck implements ClientModInitializer {
	private static final Path FONT = Path.of("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf");
	private static FT_Face face;

	/** The first glyph, before there is a browser. */
	@Override
	public void onInitializeClient() {
		if (Platform.get() != Platform.LINUX) return;
		if (!Files.exists(FONT)) {
			System.out.println("The font check is left out, because there is no " + FONT);
			return;
		}
		try (MemoryStack stack = MemoryStack.stackPush()) {
			PointerBuffer pointer = stack.mallocPointer(1);
			check(FreeType.FT_Init_FreeType(pointer));
			long library = pointer.get(0);
			check(FreeType.FT_New_Face(library, FONT.toString(), 0, pointer));
			face = FT_Face.create(pointer.get(0));
		}
		check(FreeType.FT_Set_Pixel_Sizes(face, 0, 24));
		load(40);
	}

	/** The others, once there is one. */
	static void run() {
		if (face == null) return;
		// The browser does this through GTK, if the system has that.
		long system = DynamicLinkLoader.dlopen("libharfbuzz.so.0", DynamicLinkLoader.RTLD_LAZY | DynamicLinkLoader.RTLD_GLOBAL);
		if (system == 0) throw new AssertionError("The system has no HarfBuzz");
		int glyphs = Math.toIntExact(face.num_glyphs());
		for (int glyph = 0; glyph < glyphs; glyph++) load(glyph);
		System.out.println("Loaded " + glyphs + " glyphs next to the browser");
	}

	private static void load(int glyph) {
		check(FreeType.FT_Load_Glyph(face, glyph, FreeType.FT_LOAD_FORCE_AUTOHINT));
	}

	private static void check(int error) {
		if (error != 0) throw new AssertionError("FreeType error " + error);
	}
}
