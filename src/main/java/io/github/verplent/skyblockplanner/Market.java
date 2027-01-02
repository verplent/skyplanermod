package io.github.verplent.skyblockplanner;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where players sell an item to each other, and the command of Hypixel that searches for it there. Which items the Bazaar
 * has and which are never auctioned comes from scripts/make-market.js.
 */
public final class Market {
	public enum Place {
		BAZAAR("Bazaar", "bz "), AUCTIONS("Auction House", "ahs ");

		public final String label;
		private final String command;

		Place(String label, String command) {
			this.label = label;
			this.command = command;
		}
	}

	/** @param command without its slash */
	public record Search(Place place, String command) {
	}

	private record File(List<String> bazaar, List<String> unsold) {
	}

	private static final Pattern BOOK = Pattern.compile("Enchanted Book \\((.+)\\)");
	private static final Pattern PET = Pattern.compile("(?:\\[Lvl \\d+] )?(.+) Pet");
	/** The library tells items of the same name apart with this. The years of the cakes are part of their name. */
	private static final Pattern NOTE = Pattern.compile(" \\((?!Year ).*\\)$");

	private final Library library;
	private final Set<String> bazaar;
	private final Set<String> unsold;
	/** What was found before, because the page asks every frame. */
	private final Map<String, Optional<Search>> known = new HashMap<>();
	private final Map<String, Optional<Search>> knownNames = new HashMap<>();

	private Market(Library library, File file) {
		this.library = library;
		bazaar = Set.copyOf(file.bazaar);
		unsold = Set.copyOf(file.unsold);
	}

	public static Market load(Library library) {
		try (InputStream in = Market.class.getResourceAsStream("/planner-data/market.json")) {
			if (in == null) throw new IOException("Missing planner-data/market.json");
			return new Market(library, new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), File.class));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** How to look an item up, or null for what players can't sell: mobs, NPCs and soulbound items. */
	public Search search(Library.Entry entry) {
		return entry == null ? null : known.computeIfAbsent(entry.id(), id -> Optional.ofNullable(find(entry))).orElse(null);
	}

	/** The same for a name of the planner's own pages, which also name enchantments, pets and rarities in short. */
	public Search searchName(String name) {
		return knownNames.computeIfAbsent(name, key -> Optional.ofNullable(findName(key))).orElse(null);
	}

	private Search findName(String name) {
		if (!has(name)) name = name.replaceFirst(" (— \\w+|#?\\d+)$", "");
		if (!has(name)) name = NOTE.matcher(name).replaceFirst("");
		for (String known : List.of(name, name + " Pet", "Enchanted Book (" + name + ")", "Enchanted Book (" + name + " I)")) {
			if (has(known)) return search(library.named(known));
		}
		// The library has one for each of its kinds, like Inferno Minion Fuel (Magma Cream).
		String kind = name + " (";
		return library.items().stream().filter(entry -> entry.n().startsWith(kind)).findFirst().map(this::search).orElse(null);
	}

	private boolean has(String name) {
		return library.named(name) != null;
	}

	private Search find(Library.Entry entry) {
		if (library.bazaarNames(entry.id()).stream().anyMatch(bazaar::contains)) return search(Place.BAZAAR, name(entry.n()));
		// Skins of monsters are listed as monsters.
		boolean person = ("MOB".equals(entry.cat()) || "NPC".equals(entry.cat())) && !entry.id().startsWith("PET_SKIN_");
		if (person || unsold.contains(entry.id())) return null;
		// Pets are called "[Lvl 1] Wolf" there. The bracket leaves out everything else with a wolf in its name.
		Matcher pet = PET.matcher(entry.n());
		boolean isPet = entry.id().matches(".+;\\d") && pet.matches();
		return search(Place.AUCTIONS, isPet ? "] " + pet.group(1) : name(entry.n()));
	}

	private static Search search(Place place, String name) {
		return new Search(place, place.command + name);
	}

	/** What to type to find an item: a part of its name in the game, without signs that are hard to type. */
	static String name(String name) {
		Matcher book = BOOK.matcher(name);
		if (book.matches()) return book.group(1);
		String longest = "";
		for (String part : NOTE.matcher(name).replaceFirst("").split("[™©◆]")) {
			if (part.strip().length() > longest.length()) longest = part.strip();
		}
		return longest;
	}
}
