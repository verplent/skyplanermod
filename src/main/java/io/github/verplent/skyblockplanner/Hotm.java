package io.github.verplent.skyblockplanner;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Heart of the Mountain, as the desktop planner's HOTM Calculator has it: the perks of all ten tiers, what their
 * levels cost, and how a tree stays connected. A tree is a map from perk names to levels; Core of the Mountain is never
 * in it, because the calculator plans with it at level 10.
 */
public final class Hotm {
	public static final String PERK = "perk";
	public static final String ABILITY = "ability";
	public static final String CORE = "core";

	/** @param x the column, 0 to 6 @param powder 0 Mithril, 1 Gemstone, 2 Glacite */
	public record Perk(int tier, int x, String name, int max, double exp, String kind, int powder) {
	}

	/** A recommended build, worked out by the desktop planner. */
	public record Preset(String id, String name, String ability, String goal, String source, List<String> extra, Map<String, Integer> levels,
			List<String> goals, List<String> skipped, List<Long> total) {
	}

	/** What a change did: whether it worked, and what to tell the player. */
	public record Change(boolean done, String message) {
	}

	private record File(int tokens, String root, String core, List<String> powders, List<Long> coreCost, List<Perk> perks,
			Map<String, List<String>> effects, List<Preset> presets) {
	}

	private final File file;
	private final Map<String, Perk> byName = new LinkedHashMap<>();
	private final Map<Perk, List<Perk>> neighbors = new LinkedHashMap<>();

	private Hotm(File file) {
		this.file = file;
		for (Perk perk : file.perks) byName.put(perk.name, perk);
		for (Perk perk : file.perks) {
			neighbors.put(perk, file.perks.stream().filter(other -> Math.abs(other.tier - perk.tier) + Math.abs(other.x - perk.x) == 1).toList());
		}
	}

	public static Hotm load() {
		try (InputStream in = Hotm.class.getResourceAsStream("/planner-data/hotm.json")) {
			if (in == null) throw new IOException("Missing planner-data/hotm.json");
			return new Hotm(new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), File.class));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	public List<Perk> perks() {
		return file.perks;
	}

	public Perk perk(String name) {
		return byName.get(name);
	}

	public int tokens() {
		return file.tokens;
	}

	/** Mining Speed, where every tree starts. */
	public String root() {
		return file.root;
	}

	public String core() {
		return file.core;
	}

	public List<String> powders() {
		return file.powders;
	}

	/** What Core of the Mountain costs up to level 10, of each powder. */
	public List<Long> coreCost() {
		return file.coreCost;
	}

	public List<Preset> presets() {
		return file.presets;
	}

	/** What a perk does at a level, from 1, or null. */
	public String effect(String name, int level) {
		List<String> effects = file.effects.get(name);
		if (effects == null || level < 1 || level > effects.size()) return null;
		return effects.get(level - 1);
	}

	public List<Perk> neighbors(Perk perk) {
		return neighbors.get(perk);
	}

	/** The powder for the levels after the first, which only takes a token. */
	public static long cost(Perk perk, int level) {
		if (perk.exp == 0) return 0;
		long sum = 0;
		int add = perk.name.equals("Mining Master") ? 7 : 1;
		for (int k = 2; k <= level; k++) sum += (long) Math.floor(Math.pow(k + add, perk.exp));
		return sum;
	}

	/** The powder a tree costs, of each kind. */
	public long[] total(Map<String, Integer> tree, boolean withCore) {
		long[] total = new long[3];
		tree.forEach((name, level) -> {
			Perk perk = byName.get(name);
			if (perk != null) total[perk.powder] += cost(perk, level);
		});
		if (withCore) for (int i = 0; i < 3; i++) total[i] += file.coreCost.get(i);
		return total;
	}

	/** Whether a perk can be unlocked without others first: it touches the tree. */
	public boolean available(Perk perk, Map<String, Integer> tree) {
		return perk.name.equals(file.root) || neighbors(perk).stream().anyMatch(other -> tree.containsKey(other.name));
	}

	/** The perks that are connected to Mining Speed. */
	public Set<String> reachable(Map<String, Integer> tree) {
		Set<String> seen = new HashSet<>();
		Deque<Perk> queue = new ArrayDeque<>();
		if (tree.containsKey(file.root)) {
			seen.add(file.root);
			queue.add(byName.get(file.root));
		}
		while (!queue.isEmpty()) {
			for (Perk next : neighbors(queue.poll())) {
				if (!seen.contains(next.name) && (tree.containsKey(next.name) || next.name.equals(file.core))) {
					seen.add(next.name);
					queue.add(next);
				}
			}
		}
		return seen;
	}

	/** The shortest way from the tree to a perk: the perks that still have to be unlocked, the perk itself first. */
	public List<Perk> path(String name, Map<String, Integer> tree) {
		Set<String> connected = reachable(tree);
		Deque<List<Perk>> queue = new ArrayDeque<>();
		queue.add(List.of(byName.get(name)));
		Set<String> seen = new HashSet<>(Set.of(name));
		while (!queue.isEmpty()) {
			List<Perk> path = queue.poll();
			Perk last = path.getLast();
			if (connected.contains(last.name) || last.name.equals(file.root)) {
				return path.stream().filter(perk -> !tree.containsKey(perk.name) && !perk.name.equals(file.core)).toList();
			}
			for (Perk next : neighbors(last)) {
				if (seen.add(next.name)) {
					List<Perk> longer = new ArrayList<>(path);
					longer.add(next);
					queue.add(longer);
				}
			}
		}
		return null;
	}

	/** Unlocks a perk at level 1, with the perks on the way to it. */
	public Change unlock(String name, Map<String, Integer> tree) {
		if (name.equals(file.core) || tree.containsKey(name)) return new Change(true, "");
		List<Perk> path = path(name, tree);
		if (path == null) return new Change(false, "No connecting path found.");
		if (tree.size() + path.size() > file.tokens) {
			return new Change(false, "Not enough tokens. This path needs " + path.size() + " additional token(s).");
		}
		for (Perk perk : path) tree.put(perk.name, 1);
		if (path.size() < 2) return new Change(true, "");
		List<String> names = new ArrayList<>(path.stream().map(Perk::name).toList());
		java.util.Collections.reverse(names);
		return new Change(true, "Unlocked path: " + String.join(" → ", names));
	}

	/** Takes a perk out, unless others are only connected through it. */
	public Change remove(String name, Map<String, Integer> tree) {
		Integer old = tree.get(name);
		if (old == null || name.equals(file.core)) return new Change(false, "");
		tree.remove(name);
		Set<String> connected = reachable(tree);
		if (tree.keySet().stream().anyMatch(other -> !connected.contains(other))) {
			tree.put(name, old);
			return new Change(false, "Remove dependent perks first; this perk connects your tree.");
		}
		return new Change(true, "Perk removed and token refunded.");
	}

	/** Sets a perk's level, and unlocks it first if needed. */
	public Change set(String name, int level, Map<String, Integer> tree) {
		if (name.equals(file.core)) return new Change(false, "");
		if (!tree.containsKey(name)) {
			Change unlocked = unlock(name, tree);
			if (!unlocked.done) return unlocked;
		}
		tree.put(name, Math.clamp(level, 1, byName.get(name).max));
		return new Change(true, "");
	}

	/** Every perk of the tree at its highest level. */
	public void maxAll(Map<String, Integer> tree) {
		tree.replaceAll((name, level) -> byName.get(name).max);
	}

	/** Only real perks, at levels they can have. */
	public Map<String, Integer> clean(Map<String, ? extends Number> raw) {
		Map<String, Integer> tree = new LinkedHashMap<>();
		if (raw == null) return tree;
		raw.forEach((name, level) -> {
			Perk perk = byName.get(name);
			if (perk != null && !name.equals(file.core) && level != null && level.doubleValue() >= 1) {
				tree.put(name, Math.min(perk.max, (int) Math.floor(level.doubleValue())));
			}
		});
		return tree;
	}

	/** Hypixel's name of a perk, like efficient_miner. */
	public static String hypixelId(String name) {
		return name.toLowerCase().replace("'", "").replaceAll("[^a-z0-9]+", "_");
	}

	/**
	 * A tree from Hypixel, by its ids and levels. The ids that the calculator has no perk for come back in skipped.
	 */
	public Map<String, Integer> fromHypixel(Map<String, ? extends Number> nodes, List<String> skipped) {
		Map<String, String> ids = new LinkedHashMap<>();
		for (Perk perk : file.perks) ids.put(hypixelId(perk.name), perk.name);
		Map<String, Number> levels = new LinkedHashMap<>();
		nodes.forEach((id, level) -> {
			String name = ids.get(id);
			if (name != null) levels.put(name, level);
			else skipped.add(id);
		});
		return clean(levels);
	}
}
