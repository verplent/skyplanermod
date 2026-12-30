package io.github.verplent.skyblockplanner;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Works out what an item is made of, down to the raw materials, and what of it is still missing. */
public final class Materials {
	/** @param have how many of the needed ones come from the player's items */
	public record Node(String name, long need, long have, List<Node> children) {
		public boolean done() {
			return have >= need || !children.isEmpty() && children.stream().allMatch(Node::done);
		}
	}

	/** @param missing the raw materials that the player still has to get */
	public record Plan(Node root, Map<String, Long> missing) {
		/** Everything at the ends of the tree together: the raw materials, and what is carried instead of being made. */
		public Map<String, Long> totals() {
			Map<String, Long> totals = new LinkedHashMap<>();
			for (Node child : root.children) add(child, totals);
			return totals;
		}

		private static void add(Node node, Map<String, Long> totals) {
			if (node.children.isEmpty()) totals.merge(node.name, node.need, Long::sum);
			for (Node child : node.children) add(child, totals);
		}
	}

	private final PlannerData data;
	/** What is left of the player's items. Nothing in here is used twice. */
	private final Map<String, Long> stock;
	private final Map<String, Long> missing = new LinkedHashMap<>();
	private final Set<String> path = new HashSet<>();

	private Materials(PlannerData data, Map<String, Long> stock) {
		this.data = data;
		this.stock = stock;
	}

	/** Plans the item itself, even if the player already has one. */
	public static Plan plan(PlannerData data, String name, long amount, Map<String, Long> owned) {
		return plan(data, name, amount, new HashMap<>(owned), true);
	}

	/** Plans the items in order. What the first one uses is gone for the next. */
	public static List<Plan> planAll(PlannerData data, List<String> names, Map<String, Long> owned) {
		Map<String, Long> stock = new HashMap<>(owned);
		List<Plan> plans = new ArrayList<>();
		for (String name : names) plans.add(plan(data, name, 1, stock, true));
		return plans;
	}

	private static Plan plan(PlannerData data, String name, long amount, Map<String, Long> stock, boolean root) {
		Materials materials = new Materials(data, stock);
		return new Plan(materials.need(name, amount, root), materials.missing);
	}

	private Node need(String name, long need, boolean root) {
		long have = root ? 0 : Math.min(need, stock.getOrDefault(name, 0L));
		if (have > 0) stock.merge(name, -have, Long::sum);
		long rest = need - have;
		List<Node> children = new ArrayList<>();
		if (rest > 0) {
			PlannerData.Recipe recipe = path.contains(name) ? null : data.recipe(name);
			if (recipe == null) {
				missing.merge(name, rest, Long::sum);
			} else {
				path.add(name);
				long crafts = Math.ceilDiv(rest, (long) recipe.count());
				recipe.ingredients().forEach((ingredient, count) -> children.add(need(ingredient, count * crafts, false)));
				path.remove(name);
				// One craft can make more than needed. The next ingredient gets what is left over.
				long spare = crafts * recipe.count() - rest;
				if (spare > 0) stock.merge(name, spare, Long::sum);
			}
		}
		return new Node(name, need, have, children);
	}
}
