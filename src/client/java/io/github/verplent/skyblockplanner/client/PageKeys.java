package io.github.verplent.skyblockplanner.client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import org.cef.browser.CefDevToolsClient;
import org.lwjgl.sdl.SDLKeycode;
import org.lwjgl.sdl.SDLScancode;

/**
 * Types in a page. The browser's own way takes the keys of a Java window. On Windows it reads a part of them that only
 * Java itself can fill in, so keys like Backspace would do nothing there. This way is the same on every system.
 */
final class PageKeys {
	private static final Gson GSON = new Gson();

	/** @param code the number that web pages and Windows use for the key */
	private record Key(String name, int code) {
	}

	private final CefDevToolsClient page;

	PageKeys(CefDevToolsClient page) {
		this.page = page;
	}

	void pressed(KeyEvent event) {
		Key key = key(event);
		// The game reports the text of a key separately, but not for Enter.
		boolean enter = key.name.equals("Enter");
		send(enter ? "keyDown" : "rawKeyDown", key, held(event), enter ? "\r" : null);
	}

	void released(KeyEvent event) {
		send("keyUp", key(event), held(event), null);
	}

	void typed(CharacterEvent event) {
		send("char", null, 0, Character.toString(event.codepoint()));
	}

	/** The held Alt, Ctrl, Windows and Shift keys, in the browser's numbers. */
	private static int held(KeyEvent event) {
		Minecraft client = Minecraft.getInstance();
		return (client.hasAltDown() ? 1 : 0) | (client.hasControlDown() ? 2 : 0)
				| ((event.modifiers() & SDLKeycode.SDL_KMOD_GUI) != 0 ? 4 : 0) | (client.hasShiftDown() ? 8 : 0);
	}

	private void send(String type, Key key, int modifiers, String text) {
		JsonObject event = new JsonObject();
		event.addProperty("type", type);
		event.addProperty("modifiers", modifiers);
		if (key != null) {
			event.addProperty("key", key.name);
			event.addProperty("windowsVirtualKeyCode", key.code);
		}
		if (text != null) event.addProperty("text", text);
		page.executeDevToolsMethod("Input.dispatchKeyEvent", GSON.toJson(event));
	}

	private static Key key(KeyEvent event) {
		int place = event.key();
		return switch (place) {
			case SDLScancode.SDL_SCANCODE_RETURN, SDLScancode.SDL_SCANCODE_KP_ENTER -> new Key("Enter", 13);
			case SDLScancode.SDL_SCANCODE_BACKSPACE -> new Key("Backspace", 8);
			case SDLScancode.SDL_SCANCODE_TAB -> new Key("Tab", 9);
			case SDLScancode.SDL_SCANCODE_SPACE -> new Key(" ", 32);
			case SDLScancode.SDL_SCANCODE_PAGEUP -> new Key("PageUp", 33);
			case SDLScancode.SDL_SCANCODE_PAGEDOWN -> new Key("PageDown", 34);
			case SDLScancode.SDL_SCANCODE_END -> new Key("End", 35);
			case SDLScancode.SDL_SCANCODE_HOME -> new Key("Home", 36);
			case SDLScancode.SDL_SCANCODE_LEFT -> new Key("ArrowLeft", 37);
			case SDLScancode.SDL_SCANCODE_UP -> new Key("ArrowUp", 38);
			case SDLScancode.SDL_SCANCODE_RIGHT -> new Key("ArrowRight", 39);
			case SDLScancode.SDL_SCANCODE_DOWN -> new Key("ArrowDown", 40);
			case SDLScancode.SDL_SCANCODE_INSERT -> new Key("Insert", 45);
			case SDLScancode.SDL_SCANCODE_DELETE -> new Key("Delete", 46);
			case SDLScancode.SDL_SCANCODE_LSHIFT, SDLScancode.SDL_SCANCODE_RSHIFT -> new Key("Shift", 16);
			case SDLScancode.SDL_SCANCODE_LCTRL, SDLScancode.SDL_SCANCODE_RCTRL -> new Key("Control", 17);
			case SDLScancode.SDL_SCANCODE_LALT, SDLScancode.SDL_SCANCODE_RALT -> new Key("Alt", 18);
			default -> {
				if (place >= SDLScancode.SDL_SCANCODE_F1 && place <= SDLScancode.SDL_SCANCODE_F12) {
					int number = place - SDLScancode.SDL_SCANCODE_F1;
					yield new Key("F" + (number + 1), 112 + number);
				}
				// The letter depends on the keyboard's language, and the place of the key does not.
				int letter = event.keycode();
				if (letter <= ' ' || letter > '~') {
					boolean known = place >= SDLScancode.SDL_SCANCODE_A && place <= SDLScancode.SDL_SCANCODE_Z;
					if (!known) yield new Key("Unidentified", 0);
					letter = 'a' + place - SDLScancode.SDL_SCANCODE_A;
				}
				char upper = Character.toUpperCase((char) letter);
				boolean plain = upper >= 'A' && upper <= 'Z' || upper >= '0' && upper <= '9';
				yield new Key(Character.toString(letter), plain ? upper : 0);
			}
		};
	}
}
