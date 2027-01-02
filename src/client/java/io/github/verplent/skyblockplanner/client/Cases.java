package io.github.verplent.skyblockplanner.client;

import io.github.verplent.skyblockplanner.CaseLoot;
import io.github.verplent.skyblockplanner.CaseLoot.Drop;
import io.github.verplent.skyblockplanner.CaseLoot.Kind;
import io.github.verplent.skyblockplanner.CaseLoot.Prize;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/**
 * Opens loot like a case: what nucleus runs and Vanguard corpses write into the chat, and what the menus of dungeon and
 * Kuudra chests show. Until the item is there, the chat, the sounds and the menu that would tell it are held back.
 */
public final class Cases {
	/** Loot that does not end is taken as it is after this time. In milliseconds. */
	private static final long LONGEST_LOOT = 3000;
	/** A sound that played this short before the loot came belongs to it. */
	private static final long JUST_NOW = 400;
	private static final Pattern NOISE = Pattern.compile("block\\.note_block\\..*|entity\\.(player\\.levelup|experience_orb\\.pickup|wither\\..*|ender_dragon\\..*|firework_rocket\\..*)"
			+ "|ui\\.toast\\..*|block\\.(beacon|end_portal)\\..*|item\\.totem\\.use|entity\\.lightning_bolt\\..*");
	private static final Pattern BUTTON = Pattern.compile("Open Reward Chest|Reroll Chest|RNG Meter|Close|Go Back|Cost|");
	private static final Pattern RUN_MENU = Pattern.compile("Catacombs - Flo|^Kuudra - ");

	/** What is saved as "cases". */
	static final class Saved {
		Map<String, Boolean> on = new TreeMap<>();
		boolean sounds = true;
	}

	/** A case over the game, with the chat that it holds back. */
	private static final class Opening {
		final CaseView view;
		final List<Runnable> chat = new ArrayList<>();

		Opening(CaseView view) {
			this.view = view;
		}
	}

	private record Heard(Identifier sound, SoundSource source, long at) {
	}

	private final PlannerApp app;
	private final CaseLoot loot;
	private final Saved saved;

	// The loot that is being written into the chat.
	private Kind reading;
	private long readingSince;
	private final List<Drop> drops = new ArrayList<>();
	private final List<Runnable> lines = new ArrayList<>();
	/** The line before the loot. It is only known to be that when the next one comes. */
	private Runnable separator;
	private boolean telling;

	/** What rolls over the game, and what comes after it. */
	private final Deque<Opening> openings = new ArrayDeque<>();
	private CaseScreen screen;
	private WeakReference<AbstractContainerMenu> opened = new WeakReference<>(null);
	/** The chests that have been opened like a case. Croesus shows them again, and there is nothing left to hide. */
	private final Set<String> known = new HashSet<>();
	private String floor;
	/** The sounds of the server come in on another thread first. */
	private final Deque<Heard> heard = new ArrayDeque<>();
	private volatile boolean quiet;

	Cases(PlannerApp app) {
		this.app = app;
		loot = CaseLoot.load(PlannerClient.library());
		Saved saved = app.settings().get("cases", Saved.class);
		this.saved = saved == null ? new Saved() : saved;
		if (this.saved.on == null) this.saved.on = new TreeMap<>();
	}

	// ---- Settings ----

	boolean on(Kind kind) {
		return Boolean.TRUE.equals(saved.on.get(kind.key));
	}

	void on(Kind kind, boolean on) {
		saved.on.put(kind.key, on);
		app.save("cases", saved);
	}

	boolean sounds() {
		return saved.sounds;
	}

	void sounds(boolean on) {
		saved.sounds = on;
		app.save("cases", saved);
	}

	private boolean readsChat() {
		return on(Kind.NUCLEUS) || on(Kind.VANGUARD);
	}

	// ---- The chat ----

	/** Called for every line before it is shown. Returns whether it is held back. @param show shows it */
	public boolean chat(Component message, Runnable show) {
		if (telling) return false;
		if (!readsChat() && openings.isEmpty() && screen == null && reading == null) return false;
		String line = CaseLoot.plain(message.getString());
		if (reading != null) {
			lines.add(show);
			if (CaseLoot.separator(line)) finish();
			else {
				Drop drop = CaseLoot.drop(line);
				if (drop != null) drops.add(drop);
			}
			return true;
		}
		Kind kind = CaseLoot.header(line);
		if (kind != null && on(kind)) {
			reading = kind;
			readingSince = System.currentTimeMillis();
			if (separator != null) lines.add(separator);
			separator = null;
			lines.add(show);
			hush();
			return true;
		}
		tellSeparator();
		if (CaseLoot.spoils(line)) {
			Opening rolling = openings.peekLast();
			if (rolling != null && !rolling.view.landed()) {
				rolling.chat.add(show);
				return true;
			}
			if (screen != null && screen.view() != null && !screen.view().landed()) {
				menuChat.add(show);
				return true;
			}
		}
		if (readsChat() && CaseLoot.separator(line)) {
			separator = show;
			return true;
		}
		return false;
	}

	private final List<Runnable> menuChat = new ArrayList<>();

	private void tell(List<Runnable> chat) {
		telling = true;
		try {
			chat.forEach(Runnable::run);
		} finally {
			telling = false;
			chat.clear();
		}
	}

	private void tellSeparator() {
		if (separator == null) return;
		List<Runnable> one = new ArrayList<>(List.of(separator));
		separator = null;
		tell(one);
	}

	/** All of the loot is there. */
	private void finish() {
		Kind kind = reading;
		reading = null;
		if (drops.isEmpty()) {
			quiet = false;
			tell(lines);
			return;
		}
		List<Prize> pool = loot.pool(kind, null, null);
		Opening opening = new Opening(new CaseView(drops.stream().map(drop -> loot.prize(drop, null, pool)).toList(), pool, saved.sounds));
		opening.chat.addAll(lines);
		lines.clear();
		drops.clear();
		openings.add(opening);
	}

	// ---- Over the game ----

	void tick(Minecraft client) {
		if (client.level == null) {
			reading = null;
			separator = null;
			lines.clear();
			drops.clear();
			openings.clear();
			menuChat.clear();
			quiet = false;
			Lens.forget();
			return;
		}
		tellSeparator();
		if (reading != null && System.currentTimeMillis() - readingSince > LONGEST_LOOT) finish();
		Opening now = openings.peek();
		if (now != null) {
			now.view.move();
			if (now.view.landed()) tell(now.chat);
			if (now.view.over()) openings.remove();
		}
		if (locks() && client.gui.screen() == null) client.gui.setScreen(new RollScreen(this));
		if (!menuChat.isEmpty() && (screen == null || screen.view() == null || screen.view().landed())) tell(menuChat);
		boolean rolls = openings.stream().anyMatch(one -> !one.view.landed()) || screen != null && (screen.view() == null || !screen.view().landed());
		if (quiet && reading == null && !rolls) quiet = false;
		if (openings.isEmpty() && screen == null) Lens.forget();
		if (client.gui.screen() instanceof AbstractContainerScreen<?> menu) {
			String found = CaseLoot.floor(menu.getTitle().getString());
			if (found != null) floor = found;
		}
	}

	void draw(Ui ui, Screen over) {
		Opening now = openings.peek();
		// A menu blurs the game itself.
		if (now != null && !(over instanceof CaseScreen)) now.view.draw(ui, over == null || over instanceof RollScreen);
	}

	/** Escape goes on to the item instead of opening the pause menu. Returns whether there was something to skip. */
	boolean skip() {
		Opening now = openings.peek();
		Screen over = Minecraft.getInstance().gui.screen();
		if (now == null || over != null && !(over instanceof RollScreen)) return false;
		now.view.skip();
		if (over != null && !locks()) Minecraft.getInstance().gui.setScreen(null);
		return true;
	}

	/** Whether a case rolls, and the player has to wait for it. They can go on as soon as the item is there. */
	boolean locks() {
		Opening now = openings.peek();
		// Without the HUD there is no case to see either.
		return now != null && !now.view.landed() && !Minecraft.getInstance().gui.hud.isHidden();
	}

	/** Opens a case with made-up loot. */
	void example(Kind kind) {
		List<Prize> pool = loot.pool(kind, null, floor);
		Random random = new Random();
		List<Prize> drops = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			Prize picked = CaseLoot.pick(pool, random);
			if (drops.stream().noneMatch(one -> one.name().equals(picked.name()))) drops.add(picked);
		}
		openings.clear();
		openings.add(new Opening(new CaseView(drops, pool, saved.sounds)));
	}

	/** For the test. */
	CaseView rolling() {
		Opening now = openings.peek();
		return now != null ? now.view : screen != null ? screen.view() : null;
	}

	// ---- The menus ----

	/** Called when a menu opens. */
	void menu(Minecraft client, Screen opening) {
		if (!(opening instanceof AbstractContainerScreen<?> menu) || menu.getMenu() == opened.get()) return;
		Kind kind = CaseLoot.menu(menu.getTitle().getString());
		if (kind == null || !on(kind)) return;
		opened = new WeakReference<>(menu.getMenu());
		hush();
		screen = new CaseScreen(this, menu);
		client.gui.setScreen(screen);
	}

	void closed(CaseScreen screen) {
		if (this.screen == screen) this.screen = null;
	}

	/** The case of this menu, or null while its items are not there yet. */
	CaseView open(AbstractContainerScreen<?> menu) {
		String title = menu.getTitle().getString();
		Kind kind = CaseLoot.menu(title);
		if (kind == null) return null;
		boolean complete = false;
		List<Prize> found = new ArrayList<>();
		String now = kind == Kind.DUNGEON ? sidebarFloor() : null;
		List<Prize> pool = loot.pool(kind, title, now != null ? now : floor);
		for (Slot slot : menu.getMenu().slots) {
			if (slot.container instanceof Inventory || !slot.hasItem()) continue;
			ItemStack stack = slot.getItem();
			String name = CaseLoot.plain(stack.getHoverName().getString()).strip();
			if (name.contains("Reward Chest")) complete = true;
			// The loot is in the second and third row, with empty panes around it.
			if (slot.index < 9 || slot.index >= 27 || BUTTON.matcher(name).matches()) continue;
			CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
			String id = custom == null ? null : custom.copyTag().getStringOr("id", null);
			ItemLore lore = stack.get(DataComponents.LORE);
			if (name.equals("Enchanted Book") && lore != null && !lore.lines().isEmpty()) {
				name = "Enchanted Book (" + CaseLoot.plain(lore.lines().getFirst().getString()).strip() + ")";
				id = null;
			}
			Drop drop = CaseLoot.drop(name);
			if (drop == null) continue;
			if (drop.count() == 1 && stack.getCount() > 1) drop = new Drop(drop.name(), stack.getCount());
			found.add(loot.prize(drop, id, pool));
		}
		if (!complete || found.isEmpty()) return null;
		String chest = title + found.stream().map(prize -> prize.count() + " " + prize.name()).toList();
		if (known.add(chest)) return new CaseView(found, pool, saved.sounds);
		screen.goBack();
		return null;
	}

	private static String sidebarFloor() {
		Minecraft client = Minecraft.getInstance();
		if (client.level == null) return null;
		Scoreboard board = client.level.getScoreboard();
		Objective sidebar = board.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (sidebar == null) return null;
		for (PlayerScoreEntry entry : board.listPlayerScores(sidebar)) {
			String found = CaseLoot.floor(PlayerTeam.formatNameForTeam(board.getPlayersTeam(entry.owner()), entry.ownerName()).getString());
			if (found != null) return found;
		}
		return null;
	}

	/** Croesus lists what is in each chest before it is opened. */
	void hideContents(ItemStack stack, List<Component> text) {
		if (!(Minecraft.getInstance().gui.screen() instanceof AbstractContainerScreen<?> menu) || !RUN_MENU.matcher(CaseLoot.plain(menu.getTitle().getString())).find()) return;
		Kind kind = CaseLoot.menu(stack.getHoverName().getString());
		if (kind == null || !on(kind)) return;
		for (int i = 0; i < text.size(); i++) {
			if (!CaseLoot.plain(text.get(i).getString()).strip().equals("Contents")) continue;
			int end = i + 1;
			while (end < text.size() && !CaseLoot.plain(text.get(end).getString()).isBlank()) end++;
			text.subList(i + 1, end).clear();
			text.add(i + 1, Component.literal("Open it to find out").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
			return;
		}
	}

	// ---- The sounds ----

	/** Called for every sound of the server, on more than one thread. Returns whether it is not played. */
	public boolean silent(Identifier sound, SoundSource source) {
		if (!NOISE.matcher(sound.getPath()).matches()) return false;
		if (quiet) return true;
		synchronized (heard) {
			long now = System.currentTimeMillis();
			heard.removeIf(one -> now - one.at > JUST_NOW);
			heard.add(new Heard(sound, source, now));
		}
		return false;
	}

	/** No noise from now on, and an end to what has just started. */
	private void hush() {
		quiet = true;
		synchronized (heard) {
			long now = System.currentTimeMillis();
			for (Heard one : heard) if (now - one.at <= JUST_NOW) Minecraft.getInstance().getSoundManager().stop(one.sound, one.source);
			heard.clear();
		}
	}
}
