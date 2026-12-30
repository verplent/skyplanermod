package io.github.verplent.skyblockplanner.loader;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the JSON of GitHub's releases. The game's JSON library is not there yet while the loader runs, so it has its
 * own: objects become maps, arrays lists, and numbers doubles.
 */
final class Json {
	private final String text;
	private int at;

	private Json(String text) {
		this.text = text;
	}

	static Object parse(String text) throws IOException {
		var json = new Json(text);
		Object value = json.value();
		json.space();
		if (json.at != text.length()) throw json.error("Text after the end");
		return value;
	}

	private Object value() throws IOException {
		space();
		if (at >= text.length()) throw error("Nothing here");
		char c = text.charAt(at);
		return switch (c) {
			case '{' -> object();
			case '[' -> array();
			case '"' -> string();
			case 't' -> word("true", Boolean.TRUE);
			case 'f' -> word("false", Boolean.FALSE);
			case 'n' -> word("null", null);
			default -> number();
		};
	}

	private Map<String, Object> object() throws IOException {
		at++;
		var found = new LinkedHashMap<String, Object>();
		space();
		if (take('}')) return found;
		do {
			space();
			if (at >= text.length() || text.charAt(at) != '"') throw error("No name");
			String name = string();
			space();
			if (!take(':')) throw error("No :");
			found.put(name, value());
			space();
		} while (take(','));
		if (!take('}')) throw error("No }");
		return found;
	}

	private List<Object> array() throws IOException {
		at++;
		var found = new ArrayList<>();
		space();
		if (take(']')) return found;
		do {
			found.add(value());
			space();
		} while (take(','));
		if (!take(']')) throw error("No ]");
		return found;
	}

	private String string() throws IOException {
		at++;
		var found = new StringBuilder();
		while (true) {
			if (at >= text.length()) throw error("No end of the text");
			char c = text.charAt(at++);
			if (c == '"') return found.toString();
			if (c != '\\') {
				found.append(c);
				continue;
			}
			if (at >= text.length()) throw error("No end of the text");
			char escaped = text.charAt(at++);
			switch (escaped) {
				case '"', '\\', '/' -> found.append(escaped);
				case 'b' -> found.append('\b');
				case 'f' -> found.append('\f');
				case 'n' -> found.append('\n');
				case 'r' -> found.append('\r');
				case 't' -> found.append('\t');
				case 'u' -> {
					if (at + 4 > text.length()) throw error("Short \\u");
					try {
						found.append((char) Integer.parseInt(text.substring(at, at + 4), 16));
					} catch (NumberFormatException e) {
						throw error("Bad \\u");
					}
					at += 4;
				}
				default -> throw error("Bad escape");
			}
		}
	}

	private Object word(String word, Object value) throws IOException {
		if (!text.startsWith(word, at)) throw error("Unknown word");
		at += word.length();
		return value;
	}

	private Double number() throws IOException {
		int start = at;
		while (at < text.length() && "+-0123456789.eE".indexOf(text.charAt(at)) >= 0) at++;
		try {
			return Double.parseDouble(text.substring(start, at));
		} catch (NumberFormatException e) {
			at = start;
			throw error("Not a value");
		}
	}

	private boolean take(char c) {
		if (at < text.length() && text.charAt(at) == c) {
			at++;
			return true;
		}
		return false;
	}

	private void space() {
		while (at < text.length() && Character.isWhitespace(text.charAt(at))) at++;
	}

	private IOException error(String problem) {
		return new IOException(problem + " at " + at + " of the JSON");
	}
}
