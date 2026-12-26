package io.github.verplent.skyblockplanner;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;

/**
 * The connection to Mojang, Hypixel and the price list for the planner's pages. They can't ask them themselves: these
 * don't answer web pages, and the pages must not know the API key.
 */
public final class PlayerRequests {
	private static final Set<String> HOSTS = Set.of(
			"api.mojang.com", "sessionserver.mojang.com", "hypixel.odtheking.com", "api.hypixel.net", "raw.githubusercontent.com");
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();

	public record Answer(int status, String type, byte[] body) {
		public static Answer text(int status, String text) {
			return new Answer(status, "text/plain", text.getBytes(StandardCharsets.UTF_8));
		}
	}

	private final HypixelKey key;

	public PlayerRequests(HypixelKey key) {
		this.key = key;
	}

	private static HttpResponse<byte[]> send(URI address, String key) throws IOException, InterruptedException {
		var request = HttpRequest.newBuilder(address).header("User-Agent", "SkyBlock-Planner").timeout(Duration.ofSeconds(25));
		if (key != null) request.header("API-Key", key);
		return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
	}

	/** The answer of that address. 401: it needs a key and there is none. 504: no connection. */
	public Answer fetch(String address) throws InterruptedException {
		URI url;
		try {
			url = URI.create(address);
		} catch (IllegalArgumentException e) {
			return Answer.text(400, "Not an address");
		}
		if (!"https".equals(url.getScheme()) || url.getHost() == null || !HOSTS.contains(url.getHost())) return Answer.text(504, "This address is not allowed");
		boolean locked = url.getHost().equals("api.hypixel.net") && !url.getPath().startsWith("/v2/resources/");
		String secret = locked ? key.get() : null;
		if (locked && secret == null) return Answer.text(401, "No key");
		try {
			var answer = send(url, secret);
			return new Answer(answer.statusCode(), "application/json", answer.body());
		} catch (IOException e) {
			return Answer.text(504, e.toString());
		}
	}

	/** Saves the key if Hypixel knows it. Returns null, or what is wrong. */
	public String saveKey(String text) throws InterruptedException {
		String key = text.trim();
		if (!HypixelKey.isKey(key)) return "bad-key";
		try {
			int status = send(URI.create("https://api.hypixel.net/v2/counts"), key).statusCode();
			if (status == 403) return "bad-key";
			if (status == 429) return "busy";
			if (status / 100 != 2) return "hypixel-down";
		} catch (IOException e) {
			return "offline";
		}
		try {
			this.key.set(key);
		} catch (IOException | RuntimeException e) {
			// Then it only lasts until the game closes.
			System.getLogger("SkyBlock Planner").log(System.Logger.Level.WARNING, "The key was not saved: " + e);
		}
		return null;
	}
}
