package io.github.verplent.skyblockplanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.verplent.skyblockplanner.DyeModel.View;
import io.github.verplent.skyblockplanner.DyeModel.Worn;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class DyeModelTest {
	private static final int W = 100;
	private static final int H = 180;

	/** The color at a share of the picture's width and height, seen from the front. */
	private static int at(List<Worn> pieces, double x, double y) {
		return DyeModel.draw(pieces, new View(0, 0, 16.7, 37), W, H)[(int) (y * H) * W + (int) (x * W)];
	}

	private static void assertRed(int color) {
		assertTrue((color >> 16 & 255) > 90 && (color >> 8 & 255) < 40 && (color & 255) < 40, Integer.toHexString(color));
	}

	@Test
	void dyesOnlyThePieceThatIsDyed() {
		List<Worn> pieces = Arrays.asList(null, new Worn("#0000FF", null), null, new Worn("diamond", "#D40808"));
		assertRed(at(pieces, 0.4, 0.88));
		int chest = at(pieces, 0.45, 0.42);
		assertTrue((chest & 255) > 90 && (chest >> 16 & 255) < 40, Integer.toHexString(chest));
		assertEquals(0, at(pieces, 0.02, 0.02)); // Next to the player, nothing is drawn.
	}

	@Test
	void everyKindOfHelmetIsDrawn() {
		int bare = at(Arrays.asList(null, null, null, null), 0.5, 0.17);
		for (String look : List.of("0", "206", "sponge", "clay", "glass", "leaves", "ice", "emerald", "hay", "lantern", "#123456", "iron", "gold", "netherite")) {
			int[] picture = DyeModel.draw(Arrays.asList(new Worn(look, null), null, null, null), View.PLAYER, W, H);
			assertFalse(Arrays.equals(picture, DyeModel.draw(Arrays.asList(null, null, null, null), View.PLAYER, W, H)), look);
		}
		assertTrue(bare != 0);
	}

	@Test
	void headsAndBlocksTakeNoDye() {
		assertTrue(DyeModel.canDye("#A06540") && DyeModel.canDye("diamond"));
		assertFalse(DyeModel.canDye("12") || DyeModel.canDye("hay"));
	}
}
