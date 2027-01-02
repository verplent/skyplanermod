package io.github.verplent.skyblockplanner.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Stands in front of a menu with loot until the case opening is over. The menu stays open on the server. */
final class CaseScreen extends Screen {
	/** Without loot by then, the menu is shown as it is. In ticks. */
	private static final int LONGEST_WAIT = 20;

	private final Cases cases;
	private final AbstractContainerScreen<?> menu;
	private CaseView view;
	private int waited;
	private boolean back;

	CaseScreen(Cases cases, AbstractContainerScreen<?> menu) {
		super(Component.literal("Case opening"));
		this.cases = cases;
		this.menu = menu;
	}

	CaseView view() {
		return view;
	}

	@Override
	public void tick() {
		if (back) return;
		if (view == null) {
			view = cases.open(menu);
			if (view == null && !back && ++waited > LONGEST_WAIT) goBack();
		} else if (view.over()) {
			goBack();
		}
	}

	/** Shows the menu. */
	void goBack() {
		if (back) return;
		back = true;
		Minecraft client = Minecraft.getInstance();
		if (client.player != null && client.player.containerMenu == menu.getMenu()) client.gui.setScreen(menu);
		else client.gui.setScreen(null);
	}

	private void skip() {
		if (view == null) return;
		view.skip();
		if (view.landed() && view.ending()) goBack();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.isEscape()) skip();
		return true;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		skip();
		return true;
	}

	@Override
	public void removed() {
		cases.closed(this);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int x, int y, float delta) {
		// The case opening brings its own.
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float delta) {
		if (view == null) return;
		Ui ui = new Ui(graphics);
		view.draw(ui, true);
		ui.end();
	}
}
