package io.github.verplent.skyblockplanner.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/**
 * An empty screen while a case rolls over the game, so that the player stands still: the game moves, turns and clicks
 * only without one. The case itself is drawn by {@link Cases}, and goes on after this has closed.
 */
final class RollScreen extends Screen {
	private final Cases cases;

	RollScreen(Cases cases) {
		super(Component.literal("Case opening"));
		this.cases = cases;
	}

	@Override
	protected void init() {
		// Out of the way: it would be right in front of the item.
		Window window = minecraft.getWindow();
		//? if >=26.3 {
		InputConstants.releaseMouse(window, window.getScreenWidth() - 1, window.getScreenHeight() - 1);
		//?} else {
		/*InputConstants.grabOrReleaseMouse(window, InputConstants.CURSOR_NORMAL, window.getScreenWidth() - 1, window.getScreenHeight() - 1);
		*///?}
	}

	@Override
	public void tick() {
		if (!cases.locks()) minecraft.gui.setScreen(null);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.isEscape()) PlannerClient.skipCase();
		return true;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int x, int y, float delta) {
		// The case opening brings its own.
	}
}
