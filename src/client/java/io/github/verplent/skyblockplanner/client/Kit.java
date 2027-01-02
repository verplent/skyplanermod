package io.github.verplent.skyblockplanner.client;

import static io.github.verplent.skyblockplanner.client.PlannerScreen.ACCENT;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.CARD;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.DEEP;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.EDGE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.HOVER;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.LORE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.MUTED;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.SURFACE;
import static io.github.verplent.skyblockplanner.client.PlannerScreen.TEXT;

import io.github.verplent.skyblockplanner.client.PlannerScreen.Body;
import io.github.verplent.skyblockplanner.client.PlannerScreen.Control;
import io.github.verplent.skyblockplanner.client.Ui.Weight;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/**
 * The parts of the desktop planner's pages that many pages share: titles and text, folds, tables, number boxes,
 * dropdowns, checkboxes and the dark summary boxes. Sizes are the desktop's, measured in its window.
 */
final class Kit {
	/** A choice of a dropdown: what is kept, and what is shown. */
	record Choice(String value, String text) {
	}

	/** A table's columns and the lines of each cell, for one width. */
	private record Layout(int[] widths, List<List<List<String>>> cells, int[] heights) {
	}

	private static final int CELL_PAD = 10;
	private static final int ROW_LINE = 19;

	private final PlannerScreen s;
	private final Set<String> folds = new HashSet<>();
	private final Map<String, NumberBox> boxes = new HashMap<>();
	private final Map<String, TextBox> texts = new HashMap<>();
	private final Map<Object, Layout> layouts = new LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<Object, Layout> eldest) {
			return size() > 96;
		}
	};
	private String open;
	private Rectangle openPlace = new Rectangle();
	private List<Choice> openChoices = List.of();
	private String openValue;
	private Consumer<String> openPick;
	private double choiceScroll;

	Kit(PlannerScreen screen) {
		this.s = screen;
	}

	/** A new page starts with its folds closed. */
	void leave() {
		folds.clear();
		open = null;
		if (s.field instanceof NumberBox) s.field = null;
	}

	int px(double size) {
		return s.ui.px(size);
	}

	// ---- Text ----

	/** Wrapped text; returns where it ends. */
	int paragraph(String text, int x, int y, int w, int size, Weight weight, int color) {
		Ui ui = s.ui;
		int line = px(Math.round(size * 1.45));
		for (String part : ui.wrap(text, w, size, weight)) {
			ui.text(part, x, y + line / 2, size, weight, color);
			y += line;
		}
		return y;
	}

	/** The heading of a card, like the desktop's h2. */
	int title(String text, int x, int y) {
		s.ui.text(text, x, y + px(12), 16, Weight.BOLD, TEXT);
		return y + px(25) + px(12);
	}

	/** Small grey text. */
	int small(String text, int x, int y, int w) {
		return paragraph(text, x, y, w, 12, Weight.REGULAR, MUTED);
	}

	/** A card of a page whose body may hold folds: the body is measured once, then drawn. */
	int card(int x, int y, int w, Body body) {
		return s.card(x, y, w, body);
	}

	/** Measures what a body draws without drawing it. */
	private int measure(Body body, int y) {
		Ui ui = s.ui;
		boolean was = ui.dry;
		List<Control> real = s.next;
		ui.dry = true;
		s.next = new ArrayList<>();
		int bottom = body.draw(y);
		ui.dry = was;
		s.next = real;
		return bottom;
	}

	// ---- Folds ----

	boolean opened(String key) {
		return folds.contains(key);
	}

	void setOpen(String key, boolean on) {
		if (on) folds.add(key);
		else folds.remove(key);
	}

	/** A fold of the desktop planner: a line to click that opens what is under it. */
	int fold(String key, String title, int x, int y, int w, Body body) {
		Ui ui = s.ui;
		boolean on = folds.contains(key);
		int h = px(46);
		Rectangle head = new Rectangle(x, y, w, h);
		int pad = px(14);
		if (!on) {
			ui.box(x, y, w, h, px(10), s.glow(head, SURFACE, HOVER), EDGE);
		} else {
			int bottom = ui.dry ? 0 : measure(inside -> body.draw(inside), y + h);
			if (!ui.dry) ui.box(x, y, w, bottom - y + pad, px(10), SURFACE, EDGE);
		}
		ui.text(ui.cut(title, w - 2 * pad - px(30), 14, Weight.MEDIUM), x + pad, y + h / 2, 14, Weight.MEDIUM, TEXT);
		ui.text(on ? "▴" : "▾", x + w - pad - px(10), y + h / 2, 14, Weight.REGULAR, MUTED);
		s.next.add(new Control("~fold:" + key, head, () -> setOpen(key, !on)));
		if (!on) return y + h;
		return body.draw(y + h) + pad;
	}

	/** The inside of a fold starts here: its left edge and width. */
	int inX(int x) {
		return x + px(14);
	}

	int inW(int w) {
		return w - 2 * px(14);
	}

	// ---- Tables ----

	/** A table whose first row is its head, as wide as it may be. Returns where it ends. */
	int table(List<List<String>> rows, int x, int y, int w) {
		if (rows.isEmpty()) return y;
		Ui ui = s.ui;
		Layout layout = layout(rows, w);
		int line = s.line();
		int top = s.content.y - px(100);
		int end = s.content.y + s.content.height + px(100);
		for (int r = 0; r < rows.size(); r++) {
			int h = layout.heights[r];
			if (y + h >= top && y <= end && !ui.dry) {
				if (r == 0) ui.fill(x, y, w, h, 0xFF29292D);
				else ui.fill(x, y, w, line, EDGE);
				int at = x;
				for (int c = 0; c < layout.widths.length; c++) {
					List<String> lines = c < layout.cells.get(r).size() ? layout.cells.get(r).get(c) : List.of();
					for (int l = 0; l < lines.size(); l++) {
						ui.text(lines.get(l), at + px(CELL_PAD), y + px(9) + px(ROW_LINE) / 2 + l * px(ROW_LINE), 14, r == 0 ? Weight.BOLD : Weight.REGULAR,
								r == 0 ? 0xFFFFFFFF : TEXT);
					}
					at += layout.widths[c];
				}
			}
			y += h;
		}
		return y;
	}

	/** How wide each column is: what it holds, up to a fair part of the width; the rest goes to the longest. */
	private Layout layout(List<List<String>> rows, int w) {
		Object key = List.of(System.identityHashCode(rows), rows.size(), w, s.ui.px(100));
		Layout known = layouts.get(key);
		if (known != null) return known;
		Ui ui = s.ui;
		int columns = 0;
		for (List<String> row : rows) columns = Math.max(columns, row.size());
		int pad = 2 * px(CELL_PAD);
		int[] natural = new int[columns];
		for (int r = 0; r < rows.size(); r++) {
			List<String> row = rows.get(r);
			for (int c = 0; c < row.size(); c++) {
				natural[c] = Math.max(natural[c], ui.textWidth(text(row.get(c)), 14, r == 0 ? Weight.BOLD : Weight.REGULAR) + pad);
			}
		}
		int[] widths = natural.clone();
		int sum = 0;
		for (int n : natural) sum += n;
		if (sum > w) {
			// Narrow columns keep their width; the wide ones share what is left.
			boolean[] fixed = new boolean[columns];
			int free = w;
			int open = columns;
			boolean changed = true;
			while (changed && open > 0) {
				changed = false;
				int fair = free / open;
				for (int c = 0; c < columns; c++) {
					if (!fixed[c] && natural[c] <= fair) {
						fixed[c] = true;
						widths[c] = natural[c];
						free -= natural[c];
						open--;
						changed = true;
					}
				}
			}
			if (open > 0) {
				int fair = free / open;
				for (int c = 0; c < columns; c++) if (!fixed[c]) widths[c] = Math.max(px(40), fair);
			}
		} else if (columns > 0) {
			// Like a browser's table: the room left goes to every column by its width.
			int extra = w - sum;
			int given = 0;
			for (int c = 0; c < columns; c++) {
				int more = sum == 0 ? 0 : (int) ((long) extra * natural[c] / sum);
				widths[c] += more;
				given += more;
			}
			widths[columns - 1] += extra - given;
		}
		List<List<List<String>>> cells = new ArrayList<>();
		int[] heights = new int[rows.size()];
		for (int r = 0; r < rows.size(); r++) {
			List<List<String>> row = new ArrayList<>();
			int lines = 1;
			for (int c = 0; c < rows.get(r).size(); c++) {
				List<String> wrapped = ui.wrap(text(rows.get(r).get(c)), Math.max(px(20), widths[c] - pad), 14, r == 0 ? Weight.BOLD : Weight.REGULAR);
				row.add(wrapped);
				lines = Math.max(lines, wrapped.size());
			}
			cells.add(row);
			heights[r] = lines * px(ROW_LINE) + 2 * px(9) + (r == 0 ? 0 : s.line());
		}
		Layout made = new Layout(widths, cells, heights);
		layouts.put(key, made);
		return made;
	}

	private static String text(String cell) {
		return cell == null ? "" : cell;
	}

	// ---- Boxes to fill in ----

	/** A box for a number, with its label above, like the desktop's fields. Returns where it ends. */
	int number(String key, String label, double value, int x, int y, int w, DoubleConsumer change) {
		Ui ui = s.ui;
		ui.text(ui.cut(label, w, 13, Weight.REGULAR), x, y + px(5) + px(9), 13, Weight.REGULAR, 0xFFC5C5CE);
		int top = y + px(5) + px(19) + px(6);
		return numberBox(key, value, x, top, w, px(44), change) + px(5);
	}

	/** A box for a number without a label, as tall as it is asked. Returns where it ends. */
	int numberBox(String key, double value, int x, int top, int w, int h, DoubleConsumer change) {
		Ui ui = s.ui;
		NumberBox box = boxes.computeIfAbsent(key, NumberBox::new);
		box.change = change;
		Rectangle place = new Rectangle(x, top, w, h);
		boolean typing = s.field == box;
		ui.box(place.x, place.y, w, place.height, px(9), DEEP, typing ? ACCENT : s.glow(place, EDGE, 0xFF4A4A50));
		String shown = typing ? box.text.toString() : Library2.plain(value);
		s.input(shown, x + px(12), (int) place.getCenterY(), w - px(24), 14, false, typing);
		s.next.add(new Control("~number:" + key, place, () -> {
			box.text.setLength(0);
			box.text.append(Library2.plain(value));
			s.field = box;
			s.allSelected = true;
		}));
		return top + place.height;
	}

	/** A box to type text in, with grey text while it is empty. Returns where it ends. */
	int textBox(String key, String placeholder, String value, int x, int y, int w, Consumer<String> change) {
		return textBox(key, placeholder, value, x, y, w, change, null, 60);
	}

	/** Empties a text box, also while someone types in it. */
	void clearText(String key) {
		TextBox box = texts.get(key);
		if (box != null) box.text.setLength(0);
	}

	/** A text box that does something on Enter, and holds up to max characters. */
	int textBox(String key, String placeholder, String value, int x, int y, int w, Consumer<String> change, Runnable enter, int max) {
		Ui ui = s.ui;
		TextBox box = texts.computeIfAbsent(key, TextBox::new);
		box.change = change;
		box.onEnter = enter;
		box.max = max;
		if (s.field != box) {
			box.text.setLength(0);
			box.text.append(value == null ? "" : value);
		}
		Rectangle place = new Rectangle(x, y, w, px(41));
		boolean typing = s.field == box;
		ui.box(place.x, place.y, w, place.height, px(9), DEEP, typing ? ACCENT : s.glow(place, EDGE, 0xFF4A4A50));
		boolean empty = box.text.isEmpty();
		s.input(empty ? placeholder : box.text.toString(), x + px(12), (int) place.getCenterY(), w - px(24), 14, empty, typing);
		s.next.add(new Control("~text:" + key, place, () -> {
			s.field = box;
			s.allSelected = false;
		}));
		return y + place.height;
	}

	/** A dropdown with its label above. Returns where it ends. */
	int select(String key, String label, List<Choice> choices, String value, int x, int y, int w, Consumer<String> pick) {
		Ui ui = s.ui;
		int top = y;
		if (label != null && !label.isEmpty()) {
			ui.text(ui.cut(label, w, 13, Weight.REGULAR), x, y + px(5) + px(9), 13, Weight.REGULAR, 0xFFC5C5CE);
			top = y + px(5) + px(19) + px(6);
		}
		Rectangle place = new Rectangle(x, top, w, px(41));
		boolean on = key.equals(open);
		ui.box(place.x, place.y, w, place.height, px(9), s.overContent(place) && open == null ? HOVER : DEEP, on ? ACCENT : EDGE);
		String shown = choices.stream().filter(choice -> choice.value.equals(value)).map(Choice::text).findFirst().orElse(value == null ? "" : value);
		ui.text(ui.cut(shown, w - px(40), 14, Weight.REGULAR), x + px(12), (int) place.getCenterY(), 14, Weight.REGULAR, 0xFFFFFFFF);
		ui.text("▾", x + w - px(22), (int) place.getCenterY(), 14, Weight.REGULAR, MUTED);
		s.next.add(new Control("~select:" + key, place, () -> {
			if (key.equals(open)) {
				open = null;
				return;
			}
			open = key;
			choiceScroll = Math.max(0, choices.stream().map(Choice::value).toList().indexOf(value) - 4) * px(30);
		}));
		if (on && !ui.dry) {
			openPlace = place;
			openChoices = choices;
			openValue = value;
			openPick = pick;
			s.over = this::drawChoices;
		}
		return top + place.height + px(5);
	}

	boolean choicesOpen() {
		return open != null;
	}

	void closeChoices() {
		open = null;
	}

	/** Scrolls an open dropdown. */
	boolean scrollChoices(double amount) {
		if (open == null) return false;
		choiceScroll = Math.max(0, choiceScroll - amount * px(60));
		return true;
	}

	private void drawChoices() {
		Ui ui = s.ui;
		int row = px(30);
		int w = openPlace.width;
		for (Choice choice : openChoices) w = Math.max(w, Math.min(px(520), ui.textWidth(choice.text, 14, Weight.REGULAR) + px(28)));
		int x = Math.min(openPlace.x, s.content.x + s.content.width - w - px(8));
		int below = s.content.y + s.content.height - (openPlace.y + openPlace.height) - px(12);
		int above = openPlace.y - s.content.y - px(12);
		int full = openChoices.size() * row + px(8);
		boolean down = below >= Math.min(full, px(240)) || below >= above;
		int h = Math.min(full, Math.max(row + px(8), down ? below : above));
		Rectangle box = new Rectangle(x, down ? openPlace.y + openPlace.height + px(4) : openPlace.y - px(4) - h, w, h);
		int most = Math.max(0, full - h);
		choiceScroll = Math.clamp(choiceScroll, 0, most);
		ui.box(box.x, box.y, box.width, box.height, px(10), 0xFF1C1C1F, EDGE);
		ui.scissor(box.x, box.y + px(4), box.width, box.height - px(8));
		for (int i = 0; i < openChoices.size(); i++) {
			Choice choice = openChoices.get(i);
			Rectangle place = new Rectangle(box.x + px(4), box.y + px(4) + i * row - (int) choiceScroll, box.width - px(8), row);
			if (place.y + row < box.y || place.y > box.y + box.height) continue;
			boolean on = choice.value.equals(openValue);
			if (on || place.contains(s.mouseX, s.mouseY)) ui.round(place.x, place.y, place.width, place.height, px(7), on ? 0xFF482A19 : HOVER);
			ui.text(ui.cut(choice.text, place.width - px(20), 14, Weight.REGULAR), place.x + px(10), (int) place.getCenterY(), 14, Weight.REGULAR, TEXT);
			Rectangle seen = place.intersection(box);
			Consumer<String> pick = openPick;
			s.popup.add(new Control("~choice:" + choice.value, seen, () -> {
				open = null;
				pick.accept(choice.value);
			}));
		}
		ui.endScissor();
		if (most > 0) {
			int track = box.height - px(8);
			int thumb = Math.max(px(24), track * h / full);
			ui.round(box.x + box.width - px(7), box.y + px(4) + (int) ((track - thumb) * choiceScroll / most), px(4), thumb, px(2), 0x50FFFFFF);
		}
	}

	/** A line with a checkbox, its text and a note under it. Returns where it ends. */
	int check(String key, boolean on, String text, String note, int x, int y, int w, Runnable toggle) {
		Ui ui = s.ui;
		int textX = x + px(20) + px(12);
		int space = w - (textX - x);
		List<String> lines = ui.wrap(text, space, 14, Weight.REGULAR);
		List<String> notes = note == null || note.isEmpty() ? List.of() : ui.wrap(note, space, 12, Weight.REGULAR);
		int h = px(9) + lines.size() * px(22) + notes.size() * px(17) + px(9);
		Rectangle place = new Rectangle(x, y, w, h);
		if (s.overContent(place) && !ui.dry) ui.round(x - px(6), y + px(2), w + px(12), h - px(4), px(8), 0x10FFFFFF);
		s.checkbox(x + px(1), y + px(9) + px(11), on);
		int at = y + px(9);
		for (String part : lines) {
			ui.text(part, textX, at + px(11), 14, Weight.REGULAR, TEXT);
			at += px(22);
		}
		for (String part : notes) {
			ui.text(part, textX, at + px(8), 12, Weight.REGULAR, MUTED);
			at += px(17);
		}
		s.next.add(new Control("~check:" + key, place, toggle));
		return y + h;
	}

	/** The dark box with a big line, a small one and a bar, like the desktop's results. */
	int summary(String big, List<String> small, double share, int x, int y, int w) {
		Ui ui = s.ui;
		int pad = px(16);
		int inner = w - 2 * pad;
		List<String> bigLines = ui.wrap(big, inner, 22, Weight.BOLD);
		List<List<String>> smallLines = small.stream().map(text -> ui.wrap(text, inner, 13, Weight.REGULAR)).toList();
		int h = pad + bigLines.size() * px(34);
		for (List<String> lines : smallLines) h += px(7) + lines.size() * px(20);
		if (share >= 0) h += px(7) + px(12);
		h += pad;
		ui.round(x, y, w, h, px(10), DEEP);
		int at = y + pad;
		for (String part : bigLines) {
			ui.text(part, x + pad, at + px(17), 22, Weight.BOLD, TEXT);
			at += px(34);
		}
		for (List<String> lines : smallLines) {
			at += px(7);
			for (String part : lines) {
				ui.text(part, x + pad, at + px(10), 13, Weight.REGULAR, MUTED);
				at += px(20);
			}
		}
		if (share >= 0) {
			at += px(7);
			bar(x + pad, at, inner, px(12), share);
		}
		return y + h;
	}

	/** A bar that fills to share, from 0 to 1. */
	void bar(int x, int y, int w, int h, double share) {
		Ui ui = s.ui;
		ui.round(x, y, w, h, h / 2, 0xFF2C2C31);
		int filled = (int) Math.round(w * Math.clamp(share, 0, 1) * s.ui.filled);
		if (filled > 0) ui.round(x, y, Math.max(filled, h), h, h / 2, ACCENT);
	}

	/** An item in a Forge: what it is, and how long it still takes. A click opens the item. */
	int forged(MyPlayer.Slot slot, int x, int y, int w) {
		Ui ui = s.ui;
		long now = System.currentTimeMillis();
		int h = px(58);
		Rectangle place = new Rectangle(x, y, w, h);
		boolean ready = slot.end() > 0 && slot.end() <= now;
		io.github.verplent.skyblockplanner.PlannerData.Item item = PlannerClient.data().items().get(slot.name());
		ui.box(x, y, w, h, px(9), item == null ? SURFACE : s.glow(place, SURFACE, HOVER), ready ? 0xFF4FBF6A : EDGE);
		if (item != null && item.icon() >= 0) ui.icon(item.icon(), x + px(10), y + (h - px(28)) / 2, px(28));
		int tx = x + px(48);
		ui.text(ui.cut(slot.name(), w - px(58), 14, Weight.BOLD), tx, y + px(16), 14, Weight.BOLD, TEXT);
		String when = slot.end() == 0 ? "Forge time unknown" : ready ? "Ready to collect" : Notifications.until(slot.end() - now).substring(3) + " left · " + TrailPage.date(slot.end());
		ui.text(ui.cut(when, w - px(58), 12, Weight.REGULAR), tx, y + px(34), 12, Weight.REGULAR, ready ? 0xFF79EB95 : MUTED);
		if (!ready && slot.end() > 0) {
			double part = Math.clamp((now - slot.start()) / (double) (slot.end() - slot.start()), 0, 1);
			bar(tx, y + px(46), w - px(58), px(4), part);
		}
		if (item != null) s.next.add(new Control("~forge:" + slot.slot(), place, () -> s.openItem(slot.name())));
		return y + h;
	}

	/** Cells side by side, at least min pixels wide, like the desktop's grid. Returns where the last row ends. */
	int grid(int count, int min, int x, int y, int w, Cell cell) {
		int gap = px(8);
		int columns = Math.clamp((w + gap) / (px(min) + gap), 1, Math.max(1, count));
		int cw = (w - (columns - 1) * gap) / columns;
		int rowEnd = y;
		for (int i = 0; i < count; i++) {
			int column = i % columns;
			if (column == 0 && i > 0) y = rowEnd + gap;
			rowEnd = Math.max(rowEnd, cell.draw(i, x + column * (cw + gap), y, cw));
		}
		return rowEnd;
	}

	/** One cell of a grid. */
	interface Cell {
		int draw(int index, int x, int y, int w);
	}

	/** A plain button of the desktop's pages, smaller than the main ones. */
	Rectangle smallButton(String name, String text, int x, int y, boolean on, Runnable action) {
		Ui ui = s.ui;
		int w = ui.textWidth(text, 13, Weight.MEDIUM) + px(24);
		Rectangle place = new Rectangle(x, y, w, px(36));
		ui.box(place.x, place.y, w, place.height, px(9), on ? 0xFF3A2D26 : s.glow(place, SURFACE, HOVER), on ? ACCENT : EDGE);
		ui.text(text, x + px(12), (int) place.getCenterY(), 13, Weight.MEDIUM, TEXT);
		s.next.add(new Control(name, place, action));
		return place;
	}

	/** A card holding a picture, a bold line and a small one, that opens something. */
	int linkTile(String name, int icon, String title, String text, int x, int y, int w, Runnable action) {
		Ui ui = s.ui;
		int h = px(77);
		Rectangle place = new Rectangle(x, y, w, h);
		ui.box(x, y, w, h, px(10), s.glow(place, SURFACE, HOVER), EDGE);
		int textX = x + px(12);
		if (icon >= 0) {
			ui.icon(icon, x + px(12), y + (h - px(32)) / 2, px(32));
			textX = x + px(12) + px(32) + px(12);
		}
		int space = x + w - px(30) - textX;
		ui.text(ui.cut(title, space, 14, Weight.BOLD), textX, y + h / 2 - px(9), 14, Weight.BOLD, 0xFFF5F5F6);
		ui.text(ui.cut(text, space, 12, Weight.REGULAR), textX, y + h / 2 + px(10), 12, Weight.REGULAR, MUTED);
		ui.text("›", x + w - px(20), y + h / 2, 16, Weight.BOLD, MUTED);
		s.next.add(new Control(name, place, action));
		return y + h;
	}

	/** Small helpers for text of numbers. */
	static final class Library2 {
		private Library2() {
		}

		/** A number as it is typed: no separators, no trailing zeros. */
		static String plain(double value) {
			if (value == Math.rint(value) && Math.abs(value) < 1e15) return Long.toString((long) value);
			String text = Double.toString(value);
			return text.contains("E") ? String.format(java.util.Locale.ROOT, "%.4f", value) : text;
		}
	}

	/** What a number box holds while it is being typed in. */
	/** A box of a page that takes what is typed. */
	interface Box extends PlannerScreen.Field {
	}

	private final class NumberBox implements Box {
		final String key;
		final StringBuilder text = new StringBuilder();
		DoubleConsumer change;

		NumberBox(String key) {
			this.key = key;
		}

		@Override
		public String text() {
			return text.toString();
		}

		@Override
		public void text(String value) {
			String kept = value.replaceAll("[^0-9.]", "");
			int dot = kept.indexOf('.');
			if (dot >= 0) kept = kept.substring(0, dot + 1) + kept.substring(dot + 1).replace(".", "");
			if (kept.length() > 15) kept = kept.substring(0, 15);
			text.setLength(0);
			text.append(kept);
			double parsed;
			try {
				parsed = kept.isEmpty() || kept.equals(".") ? 0 : Double.parseDouble(kept);
			} catch (NumberFormatException e) {
				parsed = 0;
			}
			if (change != null) change.accept(Math.max(0, parsed));
		}

		@Override
		public void enter() {
			s.field = null;
		}
	}

	private final class TextBox implements Box {
		final String key;
		final StringBuilder text = new StringBuilder();
		Consumer<String> change;
		Runnable onEnter;
		int max = 60;

		TextBox(String key) {
			this.key = key;
		}

		@Override
		public String text() {
			return text.toString();
		}

		@Override
		public void text(String value) {
			String kept = value.length() > max ? value.substring(0, max) : value;
			text.setLength(0);
			text.append(kept);
			if (change != null) change.accept(kept);
		}

		@Override
		public void enter() {
			if (onEnter != null) {
				onEnter.run();
				return;
			}
			s.field = null;
		}
	}

	/** Colors used by pages that are not in PlannerScreen. */
	static final int PANEL = CARD;
	static final int NOTE = LORE;
}
