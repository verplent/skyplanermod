package io.github.verplent.skyblockplanner;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The desktop planner's trails of the Mining page: checklists of what adds to a mining stat, with the armor and tool
 * the player picks, its accessories, attributes and mobs. Scored the way the desktop's planner.js scores them.
 */
public final class Trails {
	/** A task of a trail, or a group of them when it has items. */
	public static final class Node {
		public String name;
		public double points;
		public List<String> need;
		public String key;
		public Integer diff;
		public Integer max;
		public Double unit;
		public Boolean derived;
		public Map<String, Integer> needLevels;
		public Double step;
		public String formula;
		public List<Node> items;

		public boolean group() {
			return items != null;
		}

		static Node leaf(String name, double points, List<String> need, String key) {
			Node node = new Node();
			node.name = name;
			node.points = points;
			node.need = need;
			node.key = key;
			node.diff = 3;
			return node;
		}

		static Node group(String name, int diff, List<Node> items) {
			Node node = new Node();
			node.name = name;
			node.diff = diff;
			node.items = items;
			return node;
		}
	}

	/** A drop of a mob. */
	public record Drop(String name, String amount, String chance) {
	}

	/** A mob of the mining islands. */
	public record Mob(String n, String island, String location, String desc, List<Drop> drops, String note, List<String> stats, int icon, String symbol) {
	}

	/** What the desktop says about a task: how to get it, and more. */
	public record Meta(String how, String extra) {
	}

	/** An accessory: name, rarity, family, difficulty, effect, how to get it. */
	public record Accessory(String name, String rarity, String family, int difficulty, String effect, String how) {
	}

	/** An attribute shard: mob, attribute, rarity, effect, how to get it, difficulty. */
	public record Shard(String mob, String attribute, String rarity, String effect, String how, int difficulty) {
	}

	/** A fusion: two shards and how many of each, and how many it makes. */
	public record Fusion(String first, int firstCount, String second, int secondCount, int makes) {
	}

	/** What the player has: ticked tasks and numbers. */
	public interface Have {
		double n(String key);

		default boolean own(String key) {
			return n(key) > 0;
		}
	}

	private static final class File {
		Map<String, String> labels;
		Map<String, String> stats;
		Map<String, List<Node>> groups;
		Map<String, List<Node>> cond;
		Map<String, List<String>> temp;
		Map<String, List<String>> refs;
		List<String> gear;
		List<String> tools;
		List<String> armors;
		String drill;
		Map<String, List<String>> armorNames;
		List<Node> toolPlans;
		Map<String, Meta> meta;
		List<List<Object>> accessories;
		List<List<Object>> shards;
		Map<String, String> links;
		List<Mob> mobs;
		Map<String, String> spawns;
		Map<String, int[]> levels;
		Map<String, List<List<Object>>> fusion;
		Map<String, String> colors;
		Map<String, Integer> icons;
	}

	/** Magical Power of an accessory's rarity, as the desktop counts it. */
	public static final Map<String, Integer> POWER = Map.of("Common", 3, "Uncommon", 5, "Rare", 8, "Epic", 12, "Legendary", 16, "Mythic", 22, "Divine", 25,
			"Special", 3, "Very Special", 5);
	private static final Pattern ARMOR = Pattern.compile("^(Yog Armor|Armor of Divan|Armor · Glossy Mineral)$");
	private static final Map<String, Integer> SPEED = Map.of("Wooden Pickaxe", 25, "Stone Pickaxe", 50, "Iron Pickaxe", 80, "Golden Pickaxe", 150,
			"Diamond Pickaxe", 100);
	private static final Map<String, Integer> GEM_FORTUNE = Map.of("Ruby Drill TX-15", 60, "Gemstone Drill LT-522", 80, "Topaz Drill KGR-12", 100,
			"Jasper Drill X", 120);

	private final File file;
	private final List<Accessory> accessories = new ArrayList<>();
	private final List<Shard> shards = new ArrayList<>();
	private final Map<String, List<Fusion>> fusions = new LinkedHashMap<>();

	private Trails(File file) {
		this.file = file;
		for (List<Object> a : file.accessories)
			accessories.add(new Accessory((String) a.get(0), (String) a.get(1), (String) a.get(2), ((Number) a.get(3)).intValue(), (String) a.get(4), (String) a.get(5)));
		for (List<Object> a : file.shards)
			shards.add(new Shard((String) a.get(0), (String) a.get(1), (String) a.get(2), (String) a.get(3), (String) a.get(4), ((Number) a.get(5)).intValue()));
		file.fusion.forEach((name, routes) -> fusions.put(name, routes.stream().map(r -> new Fusion((String) r.get(0), ((Number) r.get(1)).intValue(),
				(String) r.get(2), ((Number) r.get(3)).intValue(), ((Number) r.get(4)).intValue())).toList()));
	}

	public static Trails load() {
		try (InputStream in = Trails.class.getResourceAsStream("/planner-data/trails.json")) {
			if (in == null) throw new IOException("Missing planner-data/trails.json");
			return new Trails(new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), File.class));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	// ---- What there is ----

	/** The stat trails, Mining Speed first, then the Essence Shops. */
	public List<String> modes() {
		return List.copyOf(file.labels.keySet());
	}

	public String label(String mode) {
		return file.labels.get(mode);
	}

	/** The stat a trail adds up. */
	public String stat(String mode) {
		return mode.equals("speed") ? "Mining Speed" : mode.equals("fortune") ? "Mining Fortune" : file.stats.getOrDefault(mode, "");
	}

	/** Whether the player picks armor and a tool for the trail. */
	public boolean hasGear(String mode) {
		return file.gear.contains(mode);
	}

	public List<String> tools() {
		return file.tools;
	}

	public List<String> armors() {
		return file.armors;
	}

	public String drill() {
		return file.drill;
	}

	/** The armor the desktop starts a trail with. */
	public String defaultArmor(String mode) {
		return mode.equals("speed") ? "Yog Armor" : mode.equals("fortune") || mode.equals("pristine") ? "Armor of Divan" : "None";
	}

	public List<Node> conditional(String mode) {
		return file.cond.getOrDefault(mode, List.of());
	}

	public List<String> audit(String mode) {
		return file.refs.getOrDefault(mode, List.of());
	}

	public List<Node> toolPlans() {
		return file.toolPlans;
	}

	public Meta meta(String name) {
		return file.meta.get(name);
	}

	/** What a name opens: "mob", "recipe" or "" for the planner's own detail. */
	public String link(String name) {
		return file.links.getOrDefault(name, "");
	}

	/** How many icons of textures/icons.png the trails use, at most. */
	public int iconCount() {
		int most = 0;
		for (int icon : file.icons.values()) most = Math.max(most, icon + 1);
		for (Mob mob : file.mobs) most = Math.max(most, mob.icon() + 1);
		return most;
	}

	public int icon(String name) {
		return file.icons.getOrDefault(name, -1);
	}

	public List<Accessory> accessories() {
		return accessories;
	}

	public List<Shard> shards() {
		return shards;
	}

	public List<Mob> mobs() {
		return file.mobs;
	}

	public String spawn(String mob) {
		return file.spawns.get(mob);
	}

	/** Shards needed for each level of an attribute of a rarity, from level 0, or null. */
	public int[] levels(String rarity) {
		return file.levels.get(rarity);
	}

	public List<Fusion> fusions(String shard) {
		return fusions.getOrDefault(shard, List.of());
	}

	/** The color of a rarity, as 0xAARRGGBB. */
	public int color(String rarity) {
		String hex = file.colors.get(rarity);
		return hex == null ? 0xFFF1F1F3 : 0xFF000000 | Integer.parseInt(hex.substring(1), 16);
	}

	public Mob mob(String name) {
		return file.mobs.stream().filter(m -> m.n().equalsIgnoreCase(name)).findFirst().orElse(null);
	}

	/** The shard of a name: its "… Shard" or its attribute. */
	public Shard shard(String name) {
		String n = name.equals("Dwarven Training (Attribute)") ? "Dwarven Training" : name;
		return shards.stream().filter(s -> (s.mob() + " Shard").equals(n) || s.attribute().equals(n)).findFirst().orElse(null);
	}

	public Accessory accessory(String name) {
		return accessories.stream().filter(a -> a.name().equals(name)).findFirst().orElse(null);
	}

	// ---- A trail's groups ----

	/**
	 * The groups of a trail for the armor and tool picked, easiest first: other armor sets go, and a tool other than
	 * the reference drill takes its rows' place.
	 */
	public List<Node> groups(String mode, String armor, String tool) {
		List<Node> original = file.groups.getOrDefault(mode, List.of());
		List<Node> groups = new ArrayList<>();
		if (!hasGear(mode)) {
			groups.addAll(original);
		} else {
			Predicate<String> oldTool = n -> n.equals(file.drill) || n.equals("Tool modifiers") || n.equals("Tool and pet");
			for (Node g : original) {
				if (ARMOR.matcher(g.name).matches()) {
					if (g.name.equals(armor)) groups.add(g);
					continue;
				}
				if (oldTool.test(g.name) && !tool.equals(file.drill)) {
					if (g.name.equals("Tool and pet")) {
						List<Node> pets = g.items.stream().filter(x -> x.name.contains("Pet")).toList();
						if (!pets.isEmpty()) groups.add(Node.group("Pet", g.diff, pets));
					}
					continue;
				}
				groups.add(g);
			}
			if (!armor.equals("None") && groups.stream().noneMatch(g -> g.name.equals(armor))) {
				List<Node> pieces = file.armorNames.getOrDefault(armor, List.of()).stream().map(n -> Node.leaf(n, 0, List.of(), n)).toList();
				groups.add(Node.group(armor + " · selected / unverified stats", 3, pieces));
			}
			if (!tool.equals("None") && !tool.equals(file.drill)) {
				Integer known = mode.equals("speed") ? SPEED.get(tool) : mode.equals("gemfortune") ? GEM_FORTUNE.get(tool) : null;
				List<Node> items = new ArrayList<>();
				items.add(Node.leaf(tool, known == null ? 0 : known, List.of(), tool));
				for (String n : List.of("Recombobulator 3000", "Reforge selected", "Gemstone slots checked"))
					items.add(Node.leaf(n, 0, List.of(tool), tool + " / " + n));
				groups.add(Node.group(tool + " · selected", 3, items));
			}
		}
		groups.sort(Comparator.comparingInt(g -> g.diff == null ? 0 : g.diff));
		return groups;
	}

	/** The extra group of a trail: its other sources that no conditional group lists. */
	public Node others(String mode) {
		Set<String> listed = flat(conditional(mode)).stream().map(x -> x.name).collect(Collectors.toSet());
		List<Node> items = file.temp.getOrDefault(mode, List.of()).stream().filter(n -> !listed.contains(n)).map(n -> Node.leaf(n, 0, List.of(), n)).toList();
		return Node.group("Other / unverified sources", 3, items);
	}

	// ---- Scores ----

	/** Every task of every trail and conditional group, for the profile sync. */
	public List<Node> everyNode() {
		List<Node> all = new ArrayList<>();
		file.groups.values().forEach(groups -> all.addAll(flat(groups)));
		file.cond.values().forEach(groups -> all.addAll(flat(groups)));
		return all;
	}

	public static List<Node> flat(List<Node> items) {
		List<Node> out = new ArrayList<>();
		for (Node x : items) {
			if (x.group()) out.addAll(flat(x.items));
			else out.add(x);
		}
		return out;
	}

	/** What a task adds now. */
	public static double earn(Node x, Have have) {
		if (x.need != null && x.need.stream().anyMatch(n -> !have.own(n))) return 0;
		if (x.needLevels != null && x.needLevels.entrySet().stream().anyMatch(e -> have.n(e.getKey()) < e.getValue())) return 0;
		if (Boolean.TRUE.equals(x.derived)) return x.points;
		if ("gemlover".equals(x.formula)) {
			double l = Math.min(x.max, have.n(x.key));
			return l > 0 ? 20 + 4 * l : 0;
		}
		if ("seasoned".equals(x.formula)) {
			double l = Math.min(x.max, have.n(x.key));
			return l > 0 ? 5 + .1 * l : 0;
		}
		if (x.max != null && x.max > 0) return Math.min(x.max, have.n(x.key)) * (x.unit == null ? 0 : x.unit);
		return have.own(x.key) ? x.points : 0;
	}

	public static boolean done(Node x, Have have) {
		if (Boolean.TRUE.equals(x.derived)) return x.needLevels == null || x.needLevels.entrySet().stream().allMatch(e -> have.n(e.getKey()) >= e.getValue());
		if (x.max != null && x.max > 0) return have.n(x.key) >= x.max;
		return have.own(x.key);
	}

	/** Whether a task is ticked while something it needs is not. */
	public static boolean missing(Node x, Have have) {
		return x.need != null && x.need.stream().anyMatch(n -> !have.own(n)) && done(x, have);
	}

	public static double sum(List<Node> leaves, ToDoubleFunction<Node> f) {
		double total = 0;
		for (Node x : leaves) total += f.applyAsDouble(x);
		return total;
	}

	/** A group's line: "done/all · percent%". */
	public static String count(Node group, Have have) {
		List<Node> leaves = flat(group.items);
		double total = sum(leaves, x -> x.points);
		double got = sum(leaves, x -> earn(x, have));
		long done = leaves.stream().filter(x -> done(x, have)).count();
		long pct = leaves.isEmpty() ? 0 : Math.round(100 * (total > 0 ? got / total : (double) done / leaves.size()));
		return done + "/" + leaves.size() + " · " + pct + "%";
	}

	/** Magical Power of the ticked accessories: the best of each family. */
	public long magicalPower(Have have) {
		Map<String, Integer> families = new LinkedHashMap<>();
		for (Accessory a : accessories) if (have.own(a.name())) families.merge(a.family(), POWER.getOrDefault(a.rarity(), 0), Math::max);
		return families.values().stream().mapToLong(Integer::longValue).sum();
	}

	/** The accessories in an order of the desktop: path, difficulty, rarity or name. */
	public List<Accessory> accessories(String sort) {
		List<Accessory> list = new ArrayList<>(accessories);
		switch (sort) {
			case "name" -> list.sort(Comparator.comparing(Accessory::name));
			case "rarity" -> list.sort(Comparator.comparingInt((Accessory a) -> -POWER.getOrDefault(a.rarity(), 0)));
			case "difficulty" -> list.sort(Comparator.comparingInt(Accessory::difficulty));
			default -> {
			}
		}
		return list;
	}

	public static boolean same(Object a, Object b) {
		return Objects.equals(a, b);
	}
}
