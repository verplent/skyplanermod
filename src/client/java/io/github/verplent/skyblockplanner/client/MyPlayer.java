package io.github.verplent.skyblockplanner.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.verplent.skyblockplanner.Nbt;
import io.github.verplent.skyblockplanner.PlannerData;
import io.github.verplent.skyblockplanner.PlayerData;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;

/**
 * The desktop planner's "Your player": loads the player's SkyBlock profile every few minutes, so that the planner
 * counts what is in their ender chest, backpacks and sacks, and knows what is in their Forge. Without a saved player
 * it takes the name the game is played with.
 */
final class MyPlayer {
	/** The saved player. profile: null for the one last played on. removed: no player, also not the game's own. */
	static final class Me {
		String uuid;
		String name;
		String profile;
		boolean removed;
	}

	/** What the last sync read. stock: by SkyBlock id, what the player has outside the inventory they carry. */
	static final class Synced {
		String uuid;
		long at;
		String profileId;
		String profileName;
		List<Players.Profile> profiles = List.of();
		boolean hidden;
		Map<String, Long> stock = Map.of();
		Forge forge;
	}

	/** The Forge: what is in it, the player's HOTM tier and their Quick Forge level. */
	static final class Forge {
		List<Forged> items = List.of();
		int tier;
		int quickForge;
	}

	record Forged(int slot, String id, long start) {
	}

	/** An item of the Forge, with when it is done, or 0 if its forge time is not known. */
	record Slot(int slot, String id, String name, long start, long end) {
	}

	static final long EVERY = 5 * 60_000;
	private static final long STALE = 2 * 60_000;
	private static final int MOST_SLOTS = 7;

	private final PlannerApp app;
	private Me me;
	private Synced synced;
	private boolean busy;
	private long tried;
	private String error;
	private int turn;

	MyPlayer(PlannerApp app) {
		this.app = app;
		Me loaded = app.settings().get("me", Me.class);
		me = loaded == null ? new Me() : loaded;
		synced = app.settings().get("synced", Synced.class);
	}

	// ---- What the planner asks ----

	/** The name of the saved player, or of the game's player while none is saved, or null. */
	String name() {
		if (me.uuid != null) return me.name;
		// The names of the development environment are made up.
		if (me.removed || net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment()) return null;
		var user = Minecraft.getInstance().getUser();
		return user == null ? null : user.getName();
	}

	boolean saved() {
		return me.uuid != null;
	}

	String profile() {
		return me.profile;
	}

	boolean busy() {
		return busy;
	}

	String error() {
		return error;
	}

	/** The last sync, if it is about the saved player and profile. */
	Synced current() {
		if (synced == null || me.uuid == null || !me.uuid.equals(synced.uuid)) return null;
		if (me.profile != null && !me.profile.equals(synced.profileId)) return null;
		return synced;
	}

	/** What the player has outside their inventory, by SkyBlock id. */
	Map<String, Long> stock() {
		Synced now = current();
		return now == null || now.hidden ? Map.of() : now.stock;
	}

	// ---- Syncing ----

	/** Called every tick. */
	void tick() {
		if (!busy && name() != null && System.currentTimeMillis() - tried > EVERY) sync(null, false);
	}

	/** When the planner opens: a sync, unless one was just done. */
	void opened() {
		if (!busy && name() != null && System.currentTimeMillis() - tried > STALE) sync(null, false);
	}

	/** who: a name to save, or null for the saved player. */
	void sync(String who, boolean refresh) {
		String name = who != null ? who : me.uuid != null ? me.uuid : name();
		if (name == null) return;
		int mine = ++turn;
		busy = true;
		tried = System.currentTimeMillis();
		error = null;
		String profile = who == null ? me.profile : null;
		PlannerClient.players().load(name, profile, refresh).thenCompose(result -> {
			if (result.shown() == null) return java.util.concurrent.CompletableFuture.completedFuture(new Object[] {result.error(), null, null});
			return Inspect.read(result.shown(), PlannerClient.library(), false).thenApply(report -> new Object[] {null, result.shown(), report});
		}).whenComplete((done, failure) -> Minecraft.getInstance().execute(() -> {
			if (mine != turn) return;
			busy = false;
			if (failure != null || done[0] != null) {
				error = failure != null ? "unknown" : (String) done[0];
				return;
			}
			Players.Shown shown = (Players.Shown) done[1];
			Inspect.Report report = (Inspect.Report) done[2];
			Me next = new Me();
			next.uuid = shown.player().uuid();
			next.name = shown.player().name();
			// The chosen profile may have been deleted.
			next.profile = who == null && me.profile != null && shown.profiles().stream().anyMatch(p -> p.id().equals(me.profile)) ? me.profile : null;
			me = next;
			synced = read(shown, report, PlannerClient.data(), PlannerClient.playerData());
			app.save("me", me);
			app.save("synced", synced);
		}));
	}

	void chooseProfile(String id) {
		me.profile = id == null || id.isEmpty() ? null : id;
		app.save("me", me);
		busy = false;
		sync(null, false);
	}

	/** No player any more, also not the game's own, until one is saved again. */
	void remove() {
		turn++;
		busy = false;
		error = null;
		me = new Me();
		me.removed = true;
		synced = null;
		app.save("me", me);
		app.save("synced", null);
	}

	// ---- Reading a profile ----

	static Synced read(Players.Shown shown, Inspect.Report report, PlannerData data, PlayerData players) {
		Synced out = new Synced();
		out.uuid = shown.player().uuid();
		out.at = shown.at();
		out.profileId = shown.profile().id();
		out.profileName = shown.profile().name();
		out.profiles = shown.profiles();
		out.hidden = !report.storage().containsKey("inventory");
		Map<String, Long> stock = new HashMap<>();
		// The inventory and what is worn are counted live in the game.
		report.storage().forEach((key, boxes) -> {
			if (key.equals("inventory")) return;
			for (Inspect.Box box : boxes) for (Inspect.Slot slot : box.slots()) if (slot != null && slot.id() != null) stock.merge(slot.id(), (long) slot.count(), Long::sum);
		});
		JsonObject member = shown.member();
		JsonObject sacks = PlayerData.object(member, "inventory", "sacks_counts");
		if (sacks == null) sacks = PlayerData.object(member, "sacks_counts");
		if (sacks != null) for (Map.Entry<String, JsonElement> sack : sacks.entrySet()) {
			if (sack.getValue().isJsonPrimitive() && sack.getValue().getAsLong() > 0) stock.merge(sack.getKey(), sack.getValue().getAsLong(), Long::sum);
		}
		for (Inspect.Pet pet : report.pets()) {
			String id = Inspect.petId(pet.type(), pet.tier(), PlannerClient.library());
			if (id != null) stock.merge(id, 1L, Long::sum);
		}
		JsonObject essence = PlayerData.object(member, "currencies", "essence");
		if (essence != null) for (Map.Entry<String, JsonElement> type : essence.entrySet()) {
			Double amount = type.getValue().isJsonObject() ? PlayerData.numberOrNull(type.getValue().getAsJsonObject(), "current") : null;
			if (amount != null && amount > 0) stock.merge("ESSENCE_" + type.getKey(), amount.longValue(), Long::sum);
		}
		out.stock = stock;
		out.forge = forge(member, shown.trees(), players);
		return out;
	}

	static Forge forge(JsonObject member, List<Players.Tree> trees, PlayerData players) {
		Forge forge = new Forge();
		List<Forged> items = new ArrayList<>();
		JsonObject processes = PlayerData.object(member, "forge", "forge_processes");
		if (processes != null) for (Map.Entry<String, JsonElement> line : processes.entrySet()) {
			if (!line.getValue().isJsonObject()) continue;
			for (Map.Entry<String, JsonElement> entry : line.getValue().getAsJsonObject().entrySet()) {
				if (!entry.getValue().isJsonObject()) continue;
				JsonObject item = entry.getValue().getAsJsonObject();
				String id = PlayerData.string(item, "id");
				Double start = PlayerData.numberOrNull(item, "startTime");
				Double slot = PlayerData.numberOrNull(item, "slot");
				if (id != null && start != null) items.add(new Forged(slot == null ? 0 : slot.intValue(), id, start.longValue()));
			}
		}
		forge.items = items;
		Players.Tree tree = trees.stream().filter(Players.Tree::active).findFirst().orElse(trees.isEmpty() ? null : trees.getFirst());
		if (tree != null) forge.quickForge = tree.nodes().getOrDefault("forge_time", tree.nodes().getOrDefault("quick_forge", 0));
		try {
			forge.tier = players.hotmTier(member).level().level();
		} catch (RuntimeException e) {
			forge.tier = 0;
		}
		return forge;
	}

	// ---- The Forge ----

	/** Percent less forge time from Quick Forge. */
	static double quickForge(int level) {
		return level == 0 ? 0 : Math.min(30, 10 + level * 0.5 + (level >= 20 ? 10 : 0));
	}

	/** The items in the Forge, the first to be done first. */
	List<Slot> forgeSlots() {
		Synced now = current();
		if (now == null || now.forge == null) return List.of();
		return slots(now.forge, PlannerClient.data(), Election.perks(), termStart(System.currentTimeMillis()));
	}

	/** perks: the perks in office, or null. Molten Forge makes what is started in its term a quarter faster. */
	static List<Slot> slots(Forge forge, PlannerData data, List<String> perks, long termStart) {
		boolean molten = perks != null && perks.contains("molten forge");
		List<Slot> list = new ArrayList<>();
		for (Forged item : forge.items) {
			String name = item.id();
			int seconds = 0;
			for (Map.Entry<String, PlannerData.Item> entry : data.items().entrySet()) {
				if (!entry.getValue().ids().contains(item.id())) continue;
				name = entry.getKey();
				for (PlannerData.Recipe recipe : entry.getValue().recipes()) if (recipe.forge()) seconds = recipe.seconds();
				break;
			}
			long end = 0;
			if (seconds > 0) {
				double cheaper = molten && item.start() >= termStart ? 0.75 : 1;
				end = item.start() + Math.round(seconds * 1000L * (1 - quickForge(forge.quickForge) / 100) * cheaper);
			}
			list.add(new Slot(item.slot(), item.id(), name, item.start(), end));
		}
		list.sort(Comparator.comparingLong((Slot slot) -> slot.end() == 0 ? Long.MAX_VALUE : slot.end()).thenComparingInt(Slot::slot));
		return list;
	}

	int forgeSlotCount() {
		Synced now = current();
		if (now == null || now.forge == null) return 0;
		int used = now.forge.items.stream().mapToInt(Forged::slot).max().orElse(0);
		return Math.max(Math.min(MOST_SLOTS, now.forge.tier), used);
	}

	static long termStart(long now) {
		return TrailPage.termEnd(now) - TrailPage.YEAR;
	}

	// ---- For the settings ----

	String status() {
		if (busy) return "Loading the profile…";
		Synced now = current();
		if (error != null) return PlayerPage.explain(error) + (now != null ? " Showing the items from " + ago(now.at) + "." : "");
		if (now == null) return name() != null ? "Not synced yet." : "Your items, Forge and pets then show up in the planner.";
		if (now.hidden) return "Your items are hidden. In the game, open SkyBlock Menu → Settings → API Settings and turn everything on.";
		return now.profileName + " · synced " + ago(now.at);
	}

	static String ago(long at) {
		long minutes = (System.currentTimeMillis() - at) / 60_000;
		return minutes < 1 ? "just now" : minutes < 60 ? minutes + " min ago" : TrailPage.date(at);
	}
}
