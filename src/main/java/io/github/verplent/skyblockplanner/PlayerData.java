package io.github.verplent.skyblockplanner;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What the Player inspector counts levels with, as the desktop planner does: skills, Slayers, dungeons and HOTM. */
public final class PlayerData {
	/** HOTM XP of each tier. */
	private static final long[] TREE_XP = {0, 3000, 9000, 25000, 60000, 100000, 150000, 210000, 290000, 400000};
	/** Catacombs XP of each level after 50. */
	private static final long DUNGEON_XP_AFTER_50 = 200_000_000;

	/** @param sums the XP needed in total for each level */
	public record Skill(String name, long[] sums) {
	}

	public record Boss(long[] sums, int tiers) {
	}

	public record Collections(String name, Map<String, String> items) {
	}

	/** @param part how far into the next level, 0 to 1 @param left the XP to the next level */
	public record Level(int level, boolean max, double part, double left) {
	}

	/** @param estimated whether it comes from the perks and powder, because Hypixel left out the XP */
	public record Tier(Level level, boolean estimated) {
	}

	private record File(Map<String, Skill> skills, long[] cata, Map<String, Boss> bosses, List<Collections> cols) {
	}

	private final File file;
	private final long[] dungeonSums;
	private final long[] treeSums;

	private PlayerData(File file) {
		this.file = file;
		long[] steps = new long[file.cata.length + 50];
		System.arraycopy(file.cata, 0, steps, 0, file.cata.length);
		java.util.Arrays.fill(steps, file.cata.length, steps.length, DUNGEON_XP_AFTER_50);
		dungeonSums = running(steps);
		treeSums = running(TREE_XP);
	}

	public static PlayerData load() {
		try (InputStream in = PlayerData.class.getResourceAsStream("/planner-data/players.json")) {
			if (in == null) throw new IOException("Missing planner-data/players.json");
			return new PlayerData(new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), File.class));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static long[] running(long[] steps) {
		long[] sums = new long[steps.length];
		long sum = 0;
		for (int i = 0; i < steps.length; i++) sums[i] = sum += steps[i];
		return sums;
	}

	public static Level level(double xp, long[] sums, int cap) {
		int reached = 0;
		while (reached < cap && xp >= sums[reached]) reached++;
		double before = reached > 0 ? sums[reached - 1] : 0;
		boolean max = reached >= cap;
		return new Level(reached, max, max ? 1 : (xp - before) / (sums[reached] - before), max ? 0 : sums[reached] - xp);
	}

	public Map<String, Skill> skills() {
		return file.skills;
	}

	public Map<String, Boss> bosses() {
		return file.bosses;
	}

	public List<Collections> collections() {
		return file.cols;
	}

	public Level dungeon(double xp, int cap) {
		return level(xp, dungeonSums, Math.min(cap, dungeonSums.length));
	}

	/** The XP from 0 to reach a Catacombs or class level. */
	public long dungeonSum(int level) {
		return level <= 0 ? 0 : dungeonSums[Math.min(level, dungeonSums.length) - 1];
	}

	public Level tree(double xp) {
		return level(xp, treeSums, treeSums.length);
	}

	/** A skill's level, from Hypixel's member. Farming, taming and foraging go higher when the player raised their cap. */
	public Level skill(String id, JsonObject member) {
		long[] sums = file.skills.get(id).sums;
		JsonObject experience = object(member, "player_data", "experience");
		JsonObject care = object(member, "pets_data", "pet_care");
		int taming = care != null && care.has("pet_types_sacrificed") && care.get("pet_types_sacrificed").isJsonArray()
				? care.getAsJsonArray("pet_types_sacrificed").size() : 0;
		int cap = switch (id) {
			case "FARMING" -> 50 + (int) number(member, "jacobs_contest", "perks", "farming_level_cap");
			case "TAMING" -> 50 + taming;
			case "FORAGING" -> 50 + (int) number(experience, "SKILL_FORAGING_extra_level_cap");
			default -> sums.length;
		};
		return level(number(experience, "SKILL_" + id), sums, Math.min(sums.length, cap));
	}

	// ---- Reading Hypixel's answer ----

	public static JsonObject object(JsonObject parent, String... path) {
		JsonElement at = parent;
		for (String key : path) {
			if (at == null || !at.isJsonObject()) return null;
			at = at.getAsJsonObject().get(key);
		}
		return at != null && at.isJsonObject() ? at.getAsJsonObject() : null;
	}

	public static double number(JsonObject parent, String... path) {
		Double found = numberOrNull(parent, path);
		return found == null ? 0 : found;
	}

	public static Double numberOrNull(JsonObject parent, String... path) {
		if (parent == null) return null;
		JsonElement at = parent;
		for (String key : path) {
			if (at == null || !at.isJsonObject()) return null;
			at = at.getAsJsonObject().get(key);
		}
		return at != null && at.isJsonPrimitive() && at.getAsJsonPrimitive().isNumber() ? at.getAsDouble() : null;
	}

	public static String string(JsonObject parent, String... path) {
		if (parent == null) return null;
		JsonElement at = parent;
		for (String key : path) {
			if (at == null || !at.isJsonObject()) return null;
			at = at.getAsJsonObject().get(key);
		}
		return at != null && at.isJsonPrimitive() ? at.getAsString() : null;
	}

	/** The HOTM tier of each perk, as in Stray, old ids included. */
	private static final Map<String, Integer> HOTM_TIERS = new LinkedHashMap<>();

	static {
		String[] tiers = {
				"mining_speed",
				"mining_speed_boost precision_mining mining_fortune titanium_insanium pickaxe_toss pickobulus",
				"random_event luck_of_the_cave efficient_miner forge_time quick_forge",
				"daily_effect sky_mall old_school professional mole fortunate gem_lover mining_experience seasoned_mineman front_loaded",
				"daily_grind special_0 core_of_the_mountain daily_powder",
				"anomalous_desire blockhead subterranean_fisher keep_it_cool lonesome_miner great_explorer maniac_miner",
				"mining_speed_2 speedy_mineman powder_buff mining_fortune_2 fortunate_mineman",
				"miners_blessing no_stone_unturned strong_arm steady_hand warm_hearted warm_heart surveyor mineshaft_mayhem",
				"metal_head rags_to_riches eager_adventurer",
				"gemstone_infusion crystalline gifts_from_the_departed gifts_from_above mining_master hungry_for_more dead_mans_chest vanguard_seeker sheer_force",
		};
		for (int i = 0; i < tiers.length; i++) for (String id : tiers[i].split(" ")) HOTM_TIERS.put(id, i + 1);
	}

	/**
	 * The player's HOTM tier. Hypixel sometimes leaves the XP out or at 0 although the player has a tree. Then the tier
	 * is estimated, as Stray does: from the highest perk unlocked, or from the powder at least.
	 *
	 */
	public Tier hotmTier(JsonObject member) {
		JsonObject tree = object(member, "skill_tree");
		JsonObject core = object(member, "mining_core");
		double xp = numberOrNull(tree, "experience", "mining") != null ? number(tree, "experience", "mining") : number(core, "experience");
		if (xp > 0) return new Tier(tree(xp), false);
		int tier = 0;
		JsonObject nodes = object(tree, "nodes");
		if (nodes != null) {
			for (String id : nodes.keySet()) {
				if (!id.matches("mining(_\\d+)?") || !nodes.get(id).isJsonObject()) continue;
				for (var perk : nodes.getAsJsonObject(id).entrySet()) {
					if (perk.getValue().isJsonPrimitive() && perk.getValue().getAsJsonPrimitive().isNumber() && perk.getValue().getAsDouble() > 0
							&& HOTM_TIERS.containsKey(perk.getKey())) {
						tier = Math.max(tier, HOTM_TIERS.get(perk.getKey()));
					}
				}
			}
		}
		double mithril = number(core, "powder_mithril");
		double spentMithril = number(core, "powder_spent_mithril");
		double glacite = number(core, "powder_glacite");
		double spentGlacite = number(core, "powder_spent_glacite");
		boolean free = core != null && core.has("received_free_tier") && core.get("received_free_tier").getAsBoolean();
		if (free || mithril > 0 || spentMithril > 0) tier = Math.max(tier, 1);
		if (spentMithril >= 3000 || mithril >= 12_000) tier = Math.max(tier, 3);
		if (spentMithril >= 50_000) tier = Math.max(tier, 5);
		if (glacite > 0 || spentGlacite > 0) tier = Math.max(tier, 7);
		if (spentGlacite >= 50_000 || glacite >= 1_000_000) tier = Math.max(tier, 10);
		return new Tier(new Level(tier, tier >= 10, tier / 10.0, 0), true);
	}
}
