package io.github.verplent.skyblockplanner.client;

import io.github.verplent.skyblockplanner.CaseLoot;
import io.github.verplent.skyblockplanner.CaseLoot.Prize;
import io.github.verplent.skyblockplanner.Motion;
import java.util.List;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/**
 * One case opening: a strip of items rolls by and stops at the one that was dropped. The game around it is dark, and in
 * the middle is a round lens that makes the strip larger.
 */
final class CaseView {
	// In milliseconds.
	private static final double COME = 250;
	private static final double ROLL = 6500;
	private static final double STAY = 3200;
	private static final double GO = 300;
	/** For the test, which does not have the time. */
	static double speed = 1;

	/** How much larger the strip is in the lens. */
	private static final double LARGER = 1.43;
	private static final int BLACK = 0xFF000000;

	private final List<Prize> strip;
	private final Prize won;
	/** What else was dropped. */
	private final List<Prize> others;
	private final boolean sounds;
	/** Where the marker stops on the item, in items. */
	private final double end;
	private long last;
	private double since;
	private int heard = -1;
	private boolean landed;

	CaseView(List<Prize> drops, List<Prize> pool, boolean sounds) {
		List<Prize> best = CaseLoot.best(drops);
		Random random = new Random();
		won = best.getFirst();
		others = best.subList(1, best.size());
		strip = CaseLoot.strip(won, pool, random);
		end = CaseLoot.TARGET + 0.12 + 0.76 * random.nextDouble();
		this.sounds = sounds;
	}

	Prize won() {
		return won;
	}

	/** Whether the item is there, so nothing can be spoiled any more. */
	boolean landed() {
		return landed;
	}

	boolean over() {
		return since >= COME + ROLL + STAY + GO;
	}

	/** Whether it is already fading away. */
	boolean ending() {
		return since >= COME + ROLL + STAY;
	}

	/** Goes on to the item, or ends when it is already there. */
	void skip() {
		since = Math.max(since, landed ? COME + ROLL + STAY : COME + ROLL);
		move();
	}

	/** The time goes on, also when nothing is drawn. */
	void move() {
		long now = System.nanoTime();
		if (last != 0) since += (now - last) / 1e6 * speed;
		last = now;
		int at = (int) position();
		if (at != heard && heard >= 0 && !landed) play(SoundEvents.UI_BUTTON_CLICK.value(), 1.7f, 0.22f);
		heard = at;
		if (landed || since < COME + ROLL) return;
		landed = true;
		if (won.chance() < 0.02) play(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.1f, 0.7f);
		else play(SoundEvents.PLAYER_LEVELUP, 1.4f, 0.4f);
	}

	private void play(net.minecraft.sounds.SoundEvent sound, float pitch, float volume) {
		if (sounds) Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
	}

	private double position() {
		return CaseLoot.rolled((since - COME) / ROLL, end);
	}

	// ---- Drawing ----

	void draw(Ui ui) {
		move();
		double seen = Math.clamp(Math.min(since / COME, (COME + ROLL + STAY + GO - since) / GO), 0, 1);
		if (seen <= 0) return;
		int middleX = ui.width / 2;
		int middleY = ui.height / 2;
		double size = Math.min(ui.height * 0.62, ui.width * 0.5);
		double at = position();

		ui.layer(seen, 0, 0);
		// The game and what is over it step back, and are not blurred.
		ui.fillPlain(0, 0, ui.width, ui.height, 0xA6000000);
		double flash = landed ? Motion.both(Math.clamp(1 - (since - COME - ROLL) / 700, 0, 1)) : 0;
		strip(ui, middleX, middleY, 0, at, size * 0.32, size * 0.24, size * 0.345, size * 0.19, flash);

		// The lens grows when it comes.
		double radius = size / 2 * (0.85 + 0.15 * Motion.out(since / COME));
		ui.lensWorld(middleX, middleY, radius);
		double bigH = size * 0.24 * LARGER * 1.04;
		strip(ui, middleX, middleY, radius, at, size * 0.32 * LARGER, bigH, size * 0.345 * LARGER, size * 0.265, flash);
		ui.lensEdge(middleX, middleY, radius, landed ? Motion.mix(0xFFFFFFFF, color(won), 0.85) : 0xFFE8E8EC);

		// The marker.
		int thick = Math.max(2, (int) Math.round(size * 0.0095));
		ui.fillPlain(middleX - thick / 2, (int) Math.round(middleY + bigH / 2), thick, (int) Math.round(size * 0.09), 0xFFFF4550);

		Prize now = landed ? won : strip.get(Math.clamp((int) at, 0, strip.size() - 1));
		String name = landed && won.count() > 1 ? won.name() + " x" + won.count() : now.name();
		int letters = (int) Math.round(size * 0.067);
		// It stays within the lens, on a dark plate because the sky can have any color.
		while (letters > 8 && ui.gameTextWidth(name, letters) > size * 0.66) letters -= 8;
		int textHeight = Math.max(1, Math.round(letters / 8f)) * 8;
		int textY = (int) Math.round(middleY - size * 0.325 - textHeight / 2.0);
		int plate = ui.gameTextWidth(name, letters) + textHeight;
		ui.round(middleX - plate / 2, textY - textHeight / 3, plate, textHeight + 2 * (textHeight / 3), textHeight / 3, 0xC0101014);
		ui.gameText(name, middleX - ui.gameTextWidth(name, letters) / 2, textY, letters, Motion.mix(color(now), 0xFFFFFFFF, 0.3) | BLACK, true);
		if (landed) drawOthers(ui, middleX, (int) Math.round(middleY + size / 2 + size * 0.03), size);
		ui.endLayer();
	}

	/** The items that roll by. @param radius of the lens that they are in, or 0 for the strip behind it */
	private void strip(Ui ui, int middleX, int middleY, double radius, double at, double w, double h, double step, double iconSize, double flash) {
		double reach = radius > 0 ? radius : middleX;
		int from = Math.max(0, (int) Math.floor(at - reach / step) - 1);
		int to = Math.min(strip.size(), (int) Math.ceil(at + reach / step) + 1);
		double line = Math.max(2, Math.round(h * 0.055));
		double y = Math.round(middleY - h / 2);
		for (int i = from; i < to; i++) {
			Prize prize = strip.get(i);
			double x = middleX + (i - at) * step;
			boolean chosen = landed && i == CaseLoot.TARGET;
			// The others step back when it has stopped.
			double lit = (radius > 0 ? 1 : 0.7) * (landed && !chosen ? 0.45 : 1);
			int color = color(prize);
			ui.lensSlope(middleX, middleY, radius, x, y, w, h, 0x70101014, 0xB0101014);
			ui.lensSlope(middleX, middleY, radius, x, y, w, h - line, Motion.fade(color, 0.05 * lit), Motion.fade(color, (chosen ? 0.6 + 0.4 * flash : 0.55) * lit));
			ui.lensSlope(middleX, middleY, radius, x, y + h - line, w, line, Motion.fade(color, lit), Motion.fade(color, lit));
			double icon = iconSize * (chosen ? 1 + 0.16 * Motion.back(Math.clamp((since - COME - ROLL) / 350, 0, 1)) : 1);
			ui.lensIcon(middleX, middleY, radius, prize.icon(), x + (w - icon) / 2, y + (h - line - icon) / 2, icon, lit);
		}
	}

	/** What else was dropped, in rows under the lens. */
	private void drawOthers(Ui ui, int middleX, int y, double size) {
		if (others.isEmpty()) return;
		double part = Motion.out(Math.clamp((since - COME - ROLL - 350) / 300, 0, 1));
		if (part <= 0) return;
		int cell = Math.max(ui.px(30), (int) Math.round(size * 0.085));
		int gap = Math.max(2, cell / 10);
		int columns = Math.max(1, Math.min(10, (int) (ui.width * 0.9) / (cell + gap)));
		int room = Math.max(1, (ui.height - y) / (cell + gap)) * columns;
		int shown = Math.min(others.size(), room);
		ui.layer(part, 0, cell / 3.0 * (1 - part));
		for (int i = 0; i < shown; i++) {
			int row = i / columns;
			int inRow = Math.min(columns, shown - row * columns);
			int x = middleX - (inRow * (cell + gap) - gap) / 2 + i % columns * (cell + gap);
			int top = y + row * (cell + gap);
			Prize prize = others.get(i);
			int color = color(prize);
			int line = Math.max(1, cell / 16);
			ui.fillPlain(x, top, cell, cell, 0xD0101014);
			ui.slope(x, top, cell, cell - line, Motion.fade(color, 0.1), Motion.fade(color, 0.5));
			ui.fillPlain(x, top + cell - line, cell, line, color);
			int icon = (int) (cell * 0.7);
			ui.lensIcon(0, 0, 0, prize.icon(), x + (cell - icon) / 2.0, top + (cell - line - icon) / 2.0, icon, 1);
			if (prize.count() > 1) {
				String count = String.valueOf(prize.count());
				ui.gameText(count, x + cell - ui.gameTextWidth(count, cell / 3) - 1, top + cell - line - cell / 3 - 1, cell / 3, 0xFFFFFFFF, true);
			}
		}
		ui.endLayer();
	}

	/** The colors that the game gives the rarities. */
	static int color(Prize prize) {
		return switch (prize.tier() == null ? "" : prize.tier()) {
			case "UNCOMMON" -> 0xFF55FF55;
			case "RARE" -> 0xFF5555FF;
			case "EPIC" -> 0xFFAA00AA;
			case "LEGENDARY" -> 0xFFFFAA00;
			case "MYTHIC" -> 0xFFFF55FF;
			case "DIVINE" -> 0xFF55FFFF;
			case "SPECIAL", "VERY_SPECIAL", "SUPREME" -> 0xFFFF5555;
			default -> 0xFFFFFFFF;
		};
	}
}
