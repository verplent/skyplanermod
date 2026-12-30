package io.github.verplent.skyblockplanner.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.verplent.skyblockplanner.PlayerData;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Loads SkyBlock players for the Player inspector, as the desktop planner does: the name from Mojang, the profiles from
 * the same keyless Hypixel proxy that the Stray mod uses (hypixel.odtheking.com), so nobody needs an API key.
 */
final class Players {
	private static final String PROXY = "https://hypixel.odtheking.com/get/";
	private static final int PROXY_TRIES = 4;
	private static final long PROXY_WAIT = 3000;
	/** Hypixel asks apps to keep answers for a while instead of asking again. */
	private static final long FRESH = 2 * 60_000;
	private static final Pattern UUID = Pattern.compile("[0-9a-f]{32}");
	private static final Pattern NAME = Pattern.compile("\\w{1,16}");

	/** An answer of a web server. */
	record Answer(int status, String body) {
	}

	/** How the inspector gets answers. The game test swaps it for its own. */
	interface Web {
		CompletableFuture<Answer> get(String address);
	}

	/** @param texture Mojang's textures property, for the face @param signature its signature */
	record Found(String uuid, String name, String texture, String signature) {
	}

	record Profile(String id, String name, String mode, boolean selected) {
	}

	/** A tree of the player's HOTM, slot 1 to 5. nodes: Hypixel's ids and levels. */
	record Tree(int slot, String name, boolean active, Map<String, Integer> nodes) {
	}

	/** A loaded player. member: Hypixel's answer for the player in the shown profile. */
	record Shown(Found player, long at, List<Profile> profiles, Profile profile, int members, Double bank, JsonObject member, List<Tree> trees) {
	}

	/** What a load ended with: the player, or the code of what went wrong. */
	record Result(Shown shown, String error) {
	}

	/** A code for the page, like the desktop planner's. */
	static final class Failure extends RuntimeException {
		final String code;

		Failure(String code) {
			super(code, null, false, false);
			this.code = code;
		}
	}

	private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();

	static Web web = address -> CLIENT
			.sendAsync(HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(20)).header("User-Agent", "SkyBlockPlanner-Mod").build(),
					HttpResponse.BodyHandlers.ofString())
			.thenApply(response -> new Answer(response.statusCode(), response.body()));

	private final Map<String, Found> known = new ConcurrentHashMap<>();
	private final Map<String, Object[]> cache = new ConcurrentHashMap<>();

	/** name: a Minecraft name or a uuid. profileId: null opens the profile the player last played on. */
	CompletableFuture<Result> load(String name, String profileId, boolean refresh) {
		String search = name.strip().toLowerCase();
		CompletableFuture<Found> player = known.containsKey(search) ? CompletableFuture.completedFuture(known.get(search)) : find(search);
		return player.thenCompose(found -> {
			known.put(search, found);
			known.put(found.uuid, found);
			return profiles(found.uuid, refresh).thenApply(kept -> shown(found, (long) kept[0], (JsonObject) kept[1], profileId));
		}).handle((shown, error) -> {
			if (error == null) return new Result(shown, null);
			Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
			if (cause instanceof Failure failure) return new Result(null, failure.code);
			if (cause instanceof java.io.IOException || cause instanceof java.net.http.HttpTimeoutException) return new Result(null, "offline");
			PlannerApp.LOGGER.error("Player inspector", cause);
			return new Result(null, "unknown");
		});
	}

	private CompletableFuture<Found> find(String name) {
		boolean uuid = UUID.matcher(name).matches();
		if (!uuid && !NAME.matcher(name).matches()) return CompletableFuture.failedFuture(new Failure("not-found"));
		String address = uuid ? "https://sessionserver.mojang.com/session/minecraft/profile/" + name + "?unsigned=false"
				: "https://api.mojang.com/users/profiles/minecraft/" + name;
		return web.get(address).thenCompose(answer -> {
			if (List.of(204, 400, 404).contains(answer.status)) throw new Failure("not-found");
			if (answer.status == 429) throw new Failure("mojang-busy");
			if (answer.status != 200) throw new Failure("mojang-down");
			JsonObject player = JsonParser.parseString(answer.body).getAsJsonObject();
			// The answer by uuid has the skin too.
			if (!uuid) return find(player.get("id").getAsString());
			String texture = null;
			String signature = null;
			JsonArray properties = player.has("properties") ? player.getAsJsonArray("properties") : new JsonArray();
			for (JsonElement property : properties) {
				JsonObject entry = property.getAsJsonObject();
				if ("textures".equals(PlayerData.string(entry, "name"))) {
					texture = PlayerData.string(entry, "value");
					signature = PlayerData.string(entry, "signature");
				}
			}
			return CompletableFuture.completedFuture(new Found(name, player.get("name").getAsString(), texture, signature));
		});
	}

	/** The answer of the proxy, kept for a while: [time, answer]. */
	private CompletableFuture<Object[]> profiles(String uuid, boolean refresh) {
		Object[] old = cache.get(uuid);
		if (old != null && !refresh && System.currentTimeMillis() - (long) old[0] < FRESH) return CompletableFuture.completedFuture(old);
		return askProxy(uuid, 1).thenApply(answer -> {
			Object[] entry = {System.currentTimeMillis(), answer};
			cache.put(uuid, entry);
			return entry;
		});
	}

	/** All its users share one Hypixel key, so its limit is often reached for a moment. Then it tries again. */
	private CompletableFuture<JsonObject> askProxy(String uuid, int tries) {
		return web.get(PROXY + uuid).thenCompose(answer -> {
			if (answer.status == 429) {
				if (tries >= PROXY_TRIES) throw new Failure("proxy-busy");
				return CompletableFuture.supplyAsync(() -> null, CompletableFuture.delayedExecutor(PROXY_WAIT, TimeUnit.MILLISECONDS))
						.thenCompose(nothing -> askProxy(uuid, tries + 1));
			}
			if (answer.status != 200) throw new Failure("proxy-down");
			JsonObject body = JsonParser.parseString(answer.body).getAsJsonObject();
			if (body.has("success") && !body.get("success").getAsBoolean()) throw new Failure("proxy-down");
			return CompletableFuture.completedFuture(body);
		});
	}

	private static Shown shown(Found player, long at, JsonObject answer, String profileId) {
		List<JsonObject> profiles = new ArrayList<>();
		if (answer.has("profiles") && answer.get("profiles").isJsonArray()) {
			for (JsonElement profile : answer.getAsJsonArray("profiles")) {
				if (profile.isJsonObject() && PlayerData.object(profile.getAsJsonObject(), "members", player.uuid) != null) profiles.add(profile.getAsJsonObject());
			}
		}
		if (profiles.isEmpty()) throw new Failure("no-profiles");
		JsonObject chosen = profiles.stream().filter(profile -> profileId != null && profileId.equals(PlayerData.string(profile, "profile_id"))).findFirst()
				.or(() -> profiles.stream().filter(profile -> profile.has("selected") && profile.get("selected").getAsBoolean()).findFirst())
				.orElse(profiles.getFirst());
		List<Profile> list = profiles.stream().map(Players::profile).toList();
		JsonObject members = chosen.getAsJsonObject("members");
		JsonObject member = members.getAsJsonObject(player.uuid);
		return new Shown(player, at, list, profile(chosen), members.size(), PlayerData.numberOrNull(chosen, "banking", "balance"), member, trees(member));
	}

	private static Profile profile(JsonObject profile) {
		return new Profile(PlayerData.string(profile, "profile_id"), PlayerData.string(profile, "cute_name"), PlayerData.string(profile, "game_mode"),
				profile.has("selected") && profile.get("selected").getAsBoolean());
	}

	/** Hypixel keeps up to five HOTM trees, as mining, mining_2 and so on. Empty ones are left out. */
	private static List<Tree> trees(JsonObject member) {
		JsonObject tree = PlayerData.object(member, "skill_tree");
		JsonObject nodes = PlayerData.object(tree, "nodes");
		List<Tree> trees = new ArrayList<>();
		if (nodes == null) return trees;
		Double chosen = PlayerData.numberOrNull(tree, "selected_skill_tree_slot", "mining");
		for (String id : nodes.keySet()) {
			if (!id.matches("mining(_\\d+)?") || !nodes.get(id).isJsonObject()) continue;
			int slot = id.equals("mining") ? 1 : Integer.parseInt(id.substring("mining_".length()));
			Map<String, Integer> levels = new LinkedHashMap<>();
			for (var node : nodes.getAsJsonObject(id).entrySet()) {
				// The toggle_ entries say whether a perk is switched on.
				if (node.getKey().startsWith("toggle_") || !node.getValue().isJsonPrimitive() || !node.getValue().getAsJsonPrimitive().isNumber()) continue;
				if (node.getValue().getAsInt() > 0) levels.put(node.getKey(), node.getValue().getAsInt());
			}
			if (levels.keySet().stream().allMatch(key -> key.equals("core_of_the_mountain"))) continue;
			trees.add(new Tree(slot, PlayerData.string(tree, id, "custom_name"), slot == (chosen == null ? 1 : chosen.intValue()), levels));
		}
		trees.sort(java.util.Comparator.comparingInt(Tree::slot));
		return trees;
	}
}
