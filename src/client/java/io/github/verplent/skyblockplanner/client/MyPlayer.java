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
		/** Skill, boss and dungeon levels: id -> {level, XP into it}. */
		Map<String, double[]> levels = Map.of();
		/** Collections and attribute shards, keyed like the skill pages keep them. */
		Map<String, Double> counts = Map.of();
		/** The Catacombs floors cleared, keyed like the skill pages keep them. */
		List<String> floors = List.of();
		/** What the trails can tick: key -> 1, or a level. */
		Map<String, Double> live = Map.of();
		/** Ids of the items that were in the museum and were taken out again. */
		List<String> donated = List.of();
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
			return Inspect.read(result.shown(), PlannerClient.library(), false)
					// Also off the game's thread, which would stand still for it.
					.thenApply(report -> new Object[] {null, result.shown(), read(result.shown(), report, PlannerClient.data(), PlannerClient.playerData())});
		}).whenComplete((done, failure) -> Minecraft.getInstance().execute(() -> {
			if (mine != turn) return;
			busy = false;
			if (failure != null || done[0] != null) {
				error = failure != null ? "unknown" : (String) done[0];
				return;
			}
			Players.Shown shown = (Players.Shown) done[1];
			Me next = new Me();
			next.uuid = shown.player().uuid();
			next.name = shown.player().name();
			// The chosen profile may have been deleted.
			next.profile = who == null && me.profile != null && shown.profiles().stream().anyMatch(p -> p.id().equals(me.profile)) ? me.profile : null;
			me = next;
			Synced before = synced;
			synced = (Synced) done[2];
			// A museum mark stays known when the item is sold or upgraded later.
			if (before != null && before.donated != null && synced.uuid.equals(before.uuid) && synced.profileId.equals(before.profileId)) {
				java.util.Set<String> all = new java.util.TreeSet<>(synced.donated);
				all.addAll(before.donated);
				synced.donated = List.copyOf(all);
			}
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
		fill(out, member, shown.trees(), report, players, PlannerClient.guides(), PlannerClient.trails(), PlannerClient.hotm(), data);
		return out;
	}

	private static String slug(String name) {
		return name.toLowerCase(java.util.Locale.ROOT).replaceAll("['’]", "").replaceAll("[^a-z0-9]+", "_");
	}

	/** The desktop's fillLevels and checklists: what the skill pages, the trails and the museum can take from the profile. */
	static void fill(Synced out, JsonObject member, List<Players.Tree> trees, Inspect.Report report, PlayerData players, io.github.verplent.skyblockplanner.Guides guides,
			io.github.verplent.skyblockplanner.Trails trails, io.github.verplent.skyblockplanner.Hotm hotm, PlannerData data) {
		// Levels.
		Map<String, double[]> levels = new HashMap<>();
		if (PlayerData.object(member, "player_data", "experience") != null) {
			for (Map.Entry<String, PlayerData.Skill> skill : players.skills().entrySet()) {
				double xp = PlayerData.number(member, "player_data", "experience", "SKILL_" + skill.getKey());
				PlayerData.Level level = players.skill(skill.getKey(), member);
				levels.put(skill.getKey(), new double[] {level.level(), into(xp, skill.getValue().sums(), level)});
			}
		}
		JsonObject bosses = PlayerData.object(member, "slayer", "slayer_bosses");
		if (bosses != null) for (Map.Entry<String, PlayerData.Boss> boss : players.bosses().entrySet()) {
			String key = SLAYER_KEYS.get(boss.getKey());
			if (key == null) continue;
			double xp = PlayerData.number(bosses, key, "xp");
			long[] sums = boss.getValue().sums();
			PlayerData.Level level = PlayerData.level(xp, sums, sums.length);
			levels.put(boss.getKey(), new double[] {level.level(), into(xp, sums, level)});
		}
		JsonObject dungeons = PlayerData.object(member, "dungeons");
		Double cata = PlayerData.numberOrNull(dungeons, "dungeon_types", "catacombs", "experience");
		List<String> floors = new ArrayList<>();
		if (cata != null) {
			PlayerData.Level level = players.dungeon(cata, Integer.MAX_VALUE);
			levels.put("Catacombs", new double[] {level.level(), level.max() ? 0 : cata - (level.level() == 0 ? 0 : cataSum(players, level.level()))});
			JsonObject classes = PlayerData.object(dungeons, "player_classes");
			if (classes != null) for (String name : classes.keySet()) {
				double xp = PlayerData.number(classes, name, "experience");
				PlayerData.Level classLevel = players.dungeon(xp, 50);
				String track = name.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + name.substring(1);
				levels.put(track, new double[] {classLevel.level(), classLevel.max() ? 0 : xp - (classLevel.level() == 0 ? 0 : cataSum(players, classLevel.level()))});
			}
			for (String[] type : new String[][] {{"catacombs", "F"}, {"master_catacombs", "M"}}) {
				JsonObject done = PlayerData.object(dungeons, "dungeon_types", type[0], "tier_completions");
				if (done != null) for (String floor : done.keySet()) {
					if (floor.matches("\\d") && PlayerData.number(done, floor) > 0) floors.add(floor.equals("0") ? "floorEntrance" : "floor" + type[1] + floor);
				}
			}
		}
		out.levels = levels;
		out.floors = floors;

		// Collections and attribute shards.
		Map<String, Double> counts = new HashMap<>();
		Map<String, Double> live = new HashMap<>();
		JsonObject collected = PlayerData.object(member, "collection");
		if (collected != null) for (var col : guides.allCollections()) {
			double have = PlayerData.number(collected, col.id());
			counts.put("collection" + col.id(), have);
			for (var tier : col.tiers()) if (have >= tier.amount()) live.put(col.name() + " collection " + tier.tier(), 1.0);
		}
		JsonObject stacks = PlayerData.object(member, "attributes", "stacks");
		if (stacks != null) for (var shard : guides.shards()) {
			double consumed = PlayerData.number(stacks, slug(shard.abilityName()));
			counts.put("shard" + shard.shardId(), consumed);
			int[] steps = guides.shardLevels(shard.rarity());
			if (steps == null) continue;
			double left = consumed;
			int level = 0;
			while (level < steps.length && (left -= steps[level]) >= 0) level++;
			live.put(shard.abilityName(), (double) level);
		}
		out.counts = counts;

		// The trails: what is owned, the pets, HOTM and the Mining level.
		java.util.Set<String> owned = new java.util.HashSet<>(out.stock.keySet());
		for (List<Inspect.Box> boxes : report.storage().values()) for (Inspect.Box box : boxes) for (Inspect.Slot slot : box.slots()) if (slot != null && slot.id() != null) owned.add(slot.id());
		for (Inspect.Box box : report.worn()) for (Inspect.Slot slot : box.slots()) if (slot != null && slot.id() != null) owned.add(slot.id());
		java.util.function.Predicate<String> own = name -> {
			PlannerData.Item item = data.items().get(name);
			return item != null && item.ids().stream().anyMatch(owned::contains);
		};
		List<String> rarities = List.of("Common", "Uncommon", "Rare", "Epic", "Legendary", "Mythic", "Divine");
		for (var row : trails.accessories()) {
			boolean better = trails.accessories().stream().anyMatch(other -> other.family() != null && other.family().equals(row.family())
					&& rarities.indexOf(other.rarity()) >= rarities.indexOf(row.rarity()) && own.test(other.name()));
			if (better) live.put(row.name(), 1.0);
		}
		java.util.Set<String> topPets = new java.util.HashSet<>();
		for (Inspect.Pet pet : report.pets()) {
			if ((pet.tier().equals("LEGENDARY") || pet.tier().equals("MYTHIC")) && pet.level() != null && pet.level() >= 100) topPets.add(pet.type());
		}
		java.util.regex.Pattern petKey = java.util.regex.Pattern.compile("^(.+ Pet)(?: / Legendary)?$");
		Players.Tree tree = trees.stream().filter(Players.Tree::active).findFirst().orElse(trees.isEmpty() ? null : trees.getFirst());
		Map<String, Integer> hotmMax = new HashMap<>();
		for (var perk : hotm.perks()) hotmMax.put(perk.name(), perk.max());
		for (var node : trails.everyNode()) {
			if (node.key == null) continue;
			boolean number = node.max != null && node.max > 0;
			if (tree != null && hotmMax.containsKey(node.key)) {
				int level = tree.nodes().getOrDefault(slug(node.key), 0);
				if (number) live.put(node.key, (double) level);
				else if (level >= hotmMax.get(node.key)) live.put(node.key, 1.0);
				continue;
			}
			if (number) continue;
			var pet = petKey.matcher(node.key);
			if (pet.matches()) {
				PlannerData.Item item = data.items().get(pet.group(1));
				if (item != null && item.ids().stream().anyMatch(id -> topPets.contains(id.split(";")[0]))) live.put(node.key, 1.0);
			} else if (!node.key.contains(" / ") && own.test(node.key)) live.put(node.key, 1.0);
		}
		if (tree != null && tree.nodes().getOrDefault("mole", 0) >= 200) live.put("Mole max", 1.0);
		double[] mining = levels.get("MINING");
		if (mining != null) live.put("Mining level", mining[0]);
		out.live = live;

		// The museum: items that carry its mark.
		java.util.Set<String> donated = new java.util.TreeSet<>();
		for (List<Inspect.Box> boxes : report.storage().values()) for (Inspect.Box box : boxes) for (Inspect.Slot slot : box.slots()) if (slot != null && slot.donated() && slot.id() != null) donated.add(slot.id());
		for (Inspect.Box box : report.worn()) for (Inspect.Slot slot : box.slots()) if (slot != null && slot.donated() && slot.id() != null) donated.add(slot.id());
		out.donated = List.copyOf(donated);
	}

	private static final Map<String, String> SLAYER_KEYS = Map.of("Revenant_Horror", "zombie", "Tarantula_Broodfather", "spider", "Sven_Packmaster", "wolf",
			"Voidgloom_Seraph", "enderman", "Inferno_Demonlord", "blaze", "Riftstalker_Bloodfiend", "vampire");

	/** XP into the level reached. */
	private static double into(double xp, long[] sums, PlayerData.Level level) {
		if (level.max()) return 0;
		return xp - (level.level() == 0 ? 0 : sums[level.level() - 1]);
	}

	/** The XP from 0 to reach a dungeon level. */
	private static double cataSum(PlayerData players, int level) {
		return players.dungeonSum(level);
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
		return now == null || now.forge == null ? 0 : slotCount(now.forge);
	}

	/** How many slots the player has: one for each tier of the Heart of the Mountain, or more if more are in use. */
	static int slotCount(Forge forge) {
		int used = forge.items.stream().mapToInt(Forged::slot).max().orElse(0);
		return Math.max(Math.min(MOST_SLOTS, forge.tier), used);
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
