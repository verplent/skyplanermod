package io.github.verplent.skyblockplanner.client;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/**
 * The desktop planner's notifications: a pop-up before an event of the calendar starts, and when an item in the
 * player's Forge is done. Each event can be turned on or off. Price alerts follow the main switch and its sound.
 */
final class Notifications {
	/** What the settings keep. shown: event, the start it was last shown for. */
	static final class Saved {
		boolean on = true;
		boolean sound = true;
		int lead = 5;
		Map<String, Boolean> events = new HashMap<>();
		Map<String, Long> shown = new HashMap<>();
	}

	/** An event of the calendar. perk: the mayor's perk it needs, or null. */
	record Event(String name, String perk, long[] offsets, long period) {
	}

	record Group(String title, List<String> names) {
	}

	static final String FORGE = "Forge";
	/** Still worth showing this long after the start. */
	private static final long LATE = 90_000;
	private static final long CHECK = 10_000;
	static final int[] LEADS = {0, 5, 10, 15, 30, 60};
	static final String[] LEAD_NAMES = {"When it starts", "5 minutes before", "10 minutes before", "15 minutes before", "30 minutes before", "1 hour before"};
	/** Off until someone turns them on, because they come at least every hour. */
	private static final List<String> QUIET = List.of("Miria / Agatha contests", "Mild weather", "Extreme weather");
	private static final List<String> HOURLY = List.of("Dark Auction", "Jacob’s Farming Contest", "Cult of the Fallen Star", "Miria / Agatha contests",
			"Mild weather", "Extreme weather");

	static final List<Event> EVENTS = events();

	private final PlannerApp app;
	private final Saved saved;
	private final Set<String> forgeShown = new HashSet<>();
	/** The titles of the last notifications, newest last. */
	private final List<String> history = new ArrayList<>();
	private long nextCheck = System.currentTimeMillis() + 5_000; // Not in the middle of starting up.

	Notifications(PlannerApp app) {
		this.app = app;
		Saved loaded = app.settings().get("notifications", Saved.class);
		saved = loaded == null ? new Saved() : loaded;
		if (saved.events == null) saved.events = new HashMap<>();
		if (saved.shown == null) saved.shown = new HashMap<>();
		if (java.util.Arrays.stream(LEADS).noneMatch(lead -> lead == saved.lead)) saved.lead = 5;
	}

	private static List<Event> events() {
		List<Event> list = new ArrayList<>();
		for (Object[] e : TrailPage.SCHEDULE) list.add(new Event((String) e[0], null, (long[]) e[1], (long) e[2]));
		// Perks that last a whole term have no start of their own. Darker Auctions are at the time of the Dark Auction.
		for (Object[] e : TrailPage.MAYOR_SCHEDULE) {
			if (e.length > 2 && !e[0].equals("Darker Auctions")) list.add(new Event((String) e[0], (String) e[1], (long[]) e[2], (long) e[3]));
		}
		return list;
	}

	static List<Group> groups() {
		List<String> hourly = new ArrayList<>();
		List<String> yearly = new ArrayList<>();
		List<String> mayor = new ArrayList<>();
		for (Event e : EVENTS) (e.perk() != null ? mayor : HOURLY.contains(e.name()) ? hourly : yearly).add(e.name());
		return List.of(new Group("Every few hours or more often", hourly), new Group("Once or twice per SkyBlock year", yearly),
				new Group("Only with the right mayor or minister", mayor), new Group("Your player, as soon as it is done", List.of(FORGE)));
	}

	// ---- Settings ----

	Saved saved() {
		return saved;
	}

	boolean on() {
		return saved.on;
	}

	boolean sound() {
		return saved.sound;
	}

	boolean isOn(String name) {
		return saved.events.getOrDefault(name, !QUIET.contains(name));
	}

	void change(Runnable change) {
		change.run();
		app.save("notifications", saved);
		nextCheck = 0;
	}

	// ---- Times ----

	static boolean mayorKnown(long now) {
		Election.State state = Election.state();
		return state != null && state.updated() > MyPlayer.termStart(now) + 5 * 60_000;
	}

	/** The first start at or after from, or null while it is not known. */
	static Long nextStart(Event e, long from, long now, List<String> perks, boolean mayorKnown) {
		long start = Long.MAX_VALUE;
		for (long offset : e.offsets()) {
			long first = TrailPage.EPOCH + offset;
			start = Math.min(start, first + Math.ceilDiv(from - first, e.period()) * e.period());
		}
		if (e.perk() != null && !(mayorKnown && start < TrailPage.termEnd(now) && perks != null && perks.stream().anyMatch(p -> p.contains(e.perk())))) return null;
		return start;
	}

	/** When the next item of the Forge is done, or null. */
	Long nextForge(long from) {
		return app.me().forgeSlots().stream().map(MyPlayer.Slot::end).filter(end -> end > 0 && end > from).findFirst().orElse(null);
	}

	/** What a row of the page says about the next time. */
	String next(String name, long now) {
		if (name.equals(FORGE)) {
			Long end = nextForge(now);
			return end != null ? until(end - now) + " · " + TrailPage.date(end) : app.me().current() == null ? "Save your player in the settings" : "Nothing is being forged";
		}
		Event e = EVENTS.stream().filter(one -> one.name().equals(name)).findFirst().orElseThrow();
		Long start = nextStart(e, now, now, Election.perks(), mayorKnown(now));
		if (start != null) return until(start - now) + " · " + TrailPage.date(start);
		return mayorKnown(now) ? "Not with the current mayor and minister" : "The current mayor isn’t loaded yet";
	}

	static String until(long ms) {
		long minutes = (long) Math.ceil(ms / 60_000.0);
		if (minutes <= 0) return "Now";
		List<String> parts = new ArrayList<>();
		if (minutes / 1440 > 0) parts.add(minutes / 1440 + " d");
		if (minutes / 60 % 24 > 0) parts.add(minutes / 60 % 24 + " h");
		if (minutes % 60 > 0) parts.add(minutes % 60 + " min");
		return "In " + String.join(" ", parts);
	}

	static String clock(long time) {
		return DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault()).format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()));
	}

	// ---- The check ----

	/** The events to show now, soonest first. Marks them as shown. */
	List<String[]> due(long now, List<String> perks, boolean mayorKnown) {
		record Due(String name, long start) {
		}
		List<Due> due = new ArrayList<>();
		for (Event e : EVENTS) {
			if (!isOn(e.name())) continue;
			Long start = nextStart(e, now - LATE, now, perks, mayorKnown);
			if (start == null || start - saved.lead * 60_000L > now || start.equals(saved.shown.get(e.name()))) continue;
			due.add(new Due(e.name(), start));
		}
		due.sort(Comparator.comparingLong(Due::start));
		List<String[]> notes = new ArrayList<>();
		for (Due d : due) {
			saved.shown.put(d.name(), d.start());
			notes.add(new String[] {d.name(), until(d.start() - now) + " · " + clock(d.start())});
		}
		return notes;
	}

	void tick() {
		long now = System.currentTimeMillis();
		if (now < nextCheck) return;
		nextCheck = now + CHECK;
		if (!saved.on) return;
		boolean known = mayorKnown(now);
		if (!known && EVENTS.stream().anyMatch(e -> e.perk() != null && isOn(e.name()))) Election.fetch(5 * 60_000);
		List<String[]> notes = due(now, Election.perks(), known);
		if (!notes.isEmpty()) app.save("notifications", saved);
		if (isOn(FORGE)) {
			for (MyPlayer.Slot slot : app.me().forgeSlots()) {
				if (slot.end() == 0 || slot.end() > now || slot.end() <= now - LATE || !forgeShown.add(slot.slot() + " " + slot.start())) continue;
				notes.add(new String[] {slot.name(), "Ready to collect from the forge"});
			}
		}
		show(notes);
	}

	List<String> history() {
		return history;
	}

	void test() {
		show(List.<String[]>of(new String[] {"Test notification", "Now · " + clock(System.currentTimeMillis())}));
	}

	private void show(List<String[]> notes) {
		if (notes.isEmpty()) return;
		Minecraft client = Minecraft.getInstance();
		for (String[] note : notes) {
			// A toast of the game, so that it shows also while the planner and its pop-ups are closed.
			SystemToast.add(client.gui.toastManager(), new SystemToast.SystemToastId(8000L), Component.literal(note[0]), Component.literal(note[1]));
			app.note(note[0], note[1]);
			history.add(note[0]);
			if (history.size() > 20) history.removeFirst();
		}
		if (saved.sound) client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.5f));
	}
}
