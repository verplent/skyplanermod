package io.github.verplent.skyblockplanner.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** SkyBlock's election from Hypixel: the mayor, the minister and the candidates, fetched at most every few minutes. */
final class Election {
	private static final String URL = "https://api.hypixel.net/v2/resources/skyblock/election";

	record Perk(String name, String description, boolean minister) {
	}

	record Person(String name, List<Perk> perks, long votes) {
	}

	/** What Hypixel said: when, the mayor and minister, and the candidates of the open election, most votes first. */
	record State(long updated, Person mayor, Person minister, List<Person> candidates) {
	}

	private static volatile State state;
	private static volatile long lastFetch;
	private static volatile boolean fetching;
	private static volatile boolean failed;

	private Election() {
	}

	static State state() {
		return state;
	}

	static boolean busy() {
		return fetching;
	}

	static boolean failed() {
		return failed;
	}

	/** The names of the perks in office, in lower case, or null before they are known. */
	static List<String> perks() {
		State s = state;
		if (s == null) return null;
		List<String> names = new ArrayList<>();
		for (Person p : new Person[] {s.mayor, s.minister}) {
			if (p != null) for (Perk perk : p.perks) names.add(perk.name.toLowerCase(Locale.ROOT));
		}
		return names;
	}

	/** Fetches the election, unless it was fetched in the last given milliseconds. */
	static void fetch(long every) {
		long now = System.currentTimeMillis();
		if (fetching || now - lastFetch < every) return;
		fetching = true;
		lastFetch = now;
		HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(7)).build();
		HttpRequest request = HttpRequest.newBuilder(URI.create(URL)).timeout(Duration.ofSeconds(7)).GET().build();
		client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, error) -> {
			try {
				if (error != null || response.statusCode() != 200) {
					failed = true;
					return;
				}
				state = read(JsonParser.parseString(response.body()).getAsJsonObject());
				failed = false;
			} catch (RuntimeException e) {
				failed = true;
			} finally {
				fetching = false;
			}
		});
	}

	static State read(JsonObject root) {
		JsonObject mayor = root.getAsJsonObject("mayor");
		Person minister = null;
		if (mayor.has("minister") && mayor.get("minister").isJsonObject()) {
			JsonObject m = mayor.getAsJsonObject("minister");
			List<Perk> perks = perks(m.has("perk") ? wrap(m.get("perk")) : m.getAsJsonArray("perks"), true);
			minister = new Person(text(m, "name"), perks, 0);
		}
		List<Person> candidates = new ArrayList<>();
		JsonObject current = root.has("current") && root.get("current").isJsonObject() ? root.getAsJsonObject("current") : null;
		if (current != null && current.has("candidates")) {
			for (JsonElement e : current.getAsJsonArray("candidates")) {
				JsonObject c = e.getAsJsonObject();
				candidates.add(new Person(text(c, "name"), perks(c.getAsJsonArray("perks"), false), c.has("votes") ? c.get("votes").getAsLong() : 0));
			}
		}
		candidates.sort(Comparator.comparingLong(Person::votes).reversed());
		long updated = root.has("lastUpdated") ? root.get("lastUpdated").getAsLong() : System.currentTimeMillis();
		return new State(updated, new Person(text(mayor, "name"), perks(mayor.getAsJsonArray("perks"), false), 0), minister, candidates);
	}

	private static JsonArray wrap(JsonElement one) {
		JsonArray a = new JsonArray();
		a.add(one);
		return a;
	}

	private static String text(JsonObject o, String key) {
		return o.has(key) && !o.get(key).isJsonNull() ? clean(o.get(key).getAsString()) : "Not announced";
	}

	/** Without the game's color codes and private-use symbols. */
	static String clean(String s) {
		return s.replaceAll("§.", "").replaceAll("[\\ue000-\\uf8ff]", "").strip();
	}

	private static List<Perk> perks(JsonArray list, boolean minister) {
		List<Perk> out = new ArrayList<>();
		if (list == null) return out;
		for (JsonElement e : list) {
			if (!e.isJsonObject()) continue;
			JsonObject p = e.getAsJsonObject();
			out.add(new Perk(text(p, "name"), p.has("description") ? clean(p.get("description").getAsString()) : "",
					minister || p.has("minister") && p.get("minister").getAsBoolean()));
		}
		return out;
	}
}
