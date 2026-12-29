package io.github.verplent.skyblockplanner.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Shows the planner over the game and hands it the mouse and the keyboard. */
public final class PlannerScreen extends Screen {
	private final PlannerApp app;
	private PageView shown;
	/** The page that a mouse button went down on. It also gets the movements outside of it until the button is up. */
	private PageView pressed;
	private double mouseX;
	private double mouseY;
	/** The key that opened the planner, while it is still down from that. Its letter should not end up in the search. */
	private int opener = OpenKey.held();
	private boolean swallow = opener != OpenKey.NONE;

	PlannerScreen(PlannerApp app) {
		super(Component.literal("SkyBlock Planner"));
		this.app = app;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	/** The game only hears about letters while something wants text, and turns that off whenever the screen changes. */
	@Override
	protected void init() {
		minecraft.textInputManager().startTextInput(this);
	}

	@Override
	public void removed() {
		minecraft.textInputManager().stopTextInput(this);
		OpenKey.chosen(null);
		app.stopDragging();
		if (shown == null) return;
		shown.setFocus(false);
		shown.visible(false);
		shown = null;
	}

	// ---- Drawing ----

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int x, int y, float delta) {
		graphics.fill(0, 0, width, height, 0x60000000);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float delta) {
		super.extractRenderState(graphics, x, y, delta);
		if (shown == null && app.planner() != null) {
			shown = app.planner();
			app.placePlanner();
			shown.visible(true);
			shown.setFocus(true);
		}
		Ui ui = new Ui(graphics);
		if (shown == null || !shown.painted()) {
			drawStart(ui);
		} else {
			app.placePlanner();
			shown.draw(graphics);
		}
		app.drawOverlays(ui, graphics, true);
		ui.end();
		PageView under = pressed != null ? pressed : app.at(mouseX, mouseY);
		if (under != null) graphics.requestCursor(under.getCursorType());
	}

	private void drawStart(Ui ui) {
		String status = ui.cut(app.status(), ui.width - ui.px(80), 12, false);
		int w = Math.max(ui.px(420), ui.textWidth(status, 12, false) + ui.px(48));
		int h = ui.px(app.failed() ? 104 : 96);
		int x = (ui.width - w) / 2;
		int y = (ui.height - h) / 2;
		ui.box(x, y, w, h, ui.px(12), Ui.CARD, Ui.EDGE);
		x += ui.px(24);
		ui.text(app.failed() ? "The planner did not start" : "The planner is starting", x, y + ui.px(26), 14, true, Ui.TEXT);
		ui.text(status, x, y + ui.px(50), 12, false, Ui.MUTED);
		if (app.failed()) {
			ui.text(app.advice(), x, y + ui.px(74), 12, false, Ui.MUTED);
		} else if (app.progress() >= 0) {
			ui.progress(x, y + ui.px(72), w - ui.px(48), app.progress());
		}
	}

	// ---- Mouse ----

	/** The game rounds its size in GUI pixels up, so multiplying by the GUI scale would be a bit off. */
	static double pixelsX(double x) {
		var window = Minecraft.getInstance().getWindow();
		return x * window.getWidth() / window.getGuiScaledWidth();
	}

	static double pixelsY(double y) {
		var window = Minecraft.getInstance().getWindow();
		return y * window.getHeight() / window.getGuiScaledHeight();
	}

	@Override
	public void mouseMoved(double x, double y) {
		double oldX = mouseX;
		double oldY = mouseY;
		mouseX = pixelsX(x);
		mouseY = pixelsY(y);
		if (pressed != null && app.dragging()) {
			app.drag(mouseX - oldX, mouseY - oldY);
			return;
		}
		PageView page = pressed != null ? pressed : app.at(mouseX, mouseY);
		if (page != null) page.mouseMoved(mouseX, mouseY);
		// The page under it should not keep anything highlighted.
		if (shown != null && page != shown) shown.mouseMoved(-1, -1);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		mouseX = pixelsX(event.x());
		mouseY = pixelsY(event.y());
		if (OpenKey.isChoosing() && event.button() != InputConstants.MOUSE_BUTTON_LEFT && event.button() != InputConstants.MOUSE_BUTTON_RIGHT) {
			OpenKey.chosen(InputConstants.Type.MOUSE.getOrCreate(event.button()));
			return true;
		}
		PageView page = app.at(mouseX, mouseY);
		if (page == null) return false;
		switch (event.button()) {
			case InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOUSE_BUTTON_MIDDLE, InputConstants.MOUSE_BUTTON_RIGHT -> {
				app.stopDragging();
				pressed = page;
				page.mouseMoved(mouseX, mouseY);
				page.mousePressed(mouseX, mouseY, event, twice);
			}
			case InputConstants.MOUSE_BUTTON_4 -> press("historyBack");
			case InputConstants.MOUSE_BUTTON_5 -> press("historyForward");
			default -> {
			}
		}
		return true;
	}

	private void press(String button) {
		if (shown != null) shown.executeJavaScript("document.getElementById('" + button + "')?.click()", PageServer.ORIGIN, 0);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		app.stopDragging();
		if (pressed == null) return false;
		pressed.mouseReleased(pixelsX(event.x()), pixelsY(event.y()), event);
		pressed = null;
		return true;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double sideways, double amount) {
		if (Minecraft.getInstance().hasControlDown()) {
			app.zoom((int) Math.signum(amount));
			return true;
		}
		PageView page = app.at(pixelsX(x), pixelsY(y));
		if (page == null) return false;
		page.mouseScrolled(pixelsX(x), pixelsY(y), amount);
		return true;
	}

	// ---- Keyboard ----

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (OpenKey.isChoosing()) {
			OpenKey.chosen(event.isEscape() ? null : InputConstants.getKey(event));
			// The letter of this key is not for the page.
			swallow = true;
			return true;
		}
		// A key that is held down is reported again and again.
		swallow = event.key() == opener;
		if (swallow) return true;
		if (event.isEscape()) {
			onClose();
			return true;
		}
		if (event.hasControlDown()) {
			switch (event.key()) {
				case InputConstants.KEY_EQUALS, InputConstants.KEY_ADD -> {
					app.zoom(1);
					return true;
				}
				case InputConstants.KEY_MINUS -> {
					app.zoom(-1);
					return true;
				}
				case InputConstants.KEY_0 -> {
					app.zoom(0);
					return true;
				}
				default -> {
				}
			}
		}
		if (shown != null) shown.keys().pressed(event);
		return true;
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		if (event.key() == opener) {
			opener = OpenKey.NONE;
			swallow = false;
		}
		if (shown != null) shown.keys().released(event);
		return true;
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (swallow) return true;
		if (shown != null) shown.keys().typed(event);
		return true;
	}
}
