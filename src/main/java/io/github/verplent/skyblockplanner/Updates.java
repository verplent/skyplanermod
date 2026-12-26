package io.github.verplent.skyblockplanner;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Finds the newest pages of the desktop planner, so that its updates also reach the mod. The mod comes with the pages
 * of one version. A newer one is downloaded from the desktop planner's releases, like the app itself does it.
 */
public final class Updates implements AutoCloseable {
	private static final Gson GSON = new Gson();
	private static final int MAX_SIZE = 200_000_000;

	/** What the update button shows. src/js/updates.js of the desktop planner has a text for every status. */
	public record State(String status, String current, String channel, String version, int progress, boolean back) {
		State status(String status) {
			return new State(status, current, channel, version, progress, back);
		}
	}

	/** @param pages the "native" of the desktop planner: other pages expect something else from the app around them */
	public record BuiltIn(String version, int pages) {
	}

	private record Latest(String version, int native_, String file, String sha512) {
		static Latest parse(String text) throws IOException {
			try {
				var json = GSON.fromJson(text, com.google.gson.JsonObject.class);
				Latest latest = new Latest(json.get("version").getAsString(), json.get("native").getAsInt(),
						json.get("file").getAsString(), json.get("sha512").getAsString());
				Updates.parse(latest.version);
				if (latest.file.matches(".*[/\\\\].*")) throw new IOException("Not a file name: " + latest.file);
				return latest;
			} catch (RuntimeException e) {
				throw new IOException("update.json is not valid", e);
			}
		}
	}

	private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(20)).build();
	private final Path folder;
	private final Settings settings;
	private final BuiltIn builtIn;
	private final URI releases;
	private final Consumer<State> onChange;
	private volatile State state;
	private volatile Pages pages;
	/** Replaced by an update, but maybe still being read. */
	private final List<Pages> old = new ArrayList<>();

	/** @param releases where the desktop planner's releases are, or null to never update */
	public Updates(Path folder, Settings settings, BuiltIn builtIn, InputStream builtInPages, URI releases, Consumer<State> onChange) throws IOException {
		this.folder = folder;
		this.settings = settings;
		this.builtIn = builtIn;
		this.releases = releases;
		this.onChange = onChange;
		Files.createDirectories(folder);
		String current = builtIn.version;
		String chosen = settings.get("version", String.class);
		if (releases != null && isVersion(chosen) && compare(chosen, builtIn.version) > 0 && Files.exists(pack(chosen))) {
			try {
				pages = new Pages(pack(chosen));
				current = chosen;
			} catch (IOException e) {
				Files.delete(pack(chosen));
			}
		}
		if (pages == null) {
			// A test build can have other pages with the same version. Windows does not replace a file that another
			// running game reads, so the same pages are not written again.
			byte[] data = builtInPages.readAllBytes();
			Path file = pack(current);
			if (!Files.exists(file) || !sha512(Files.readAllBytes(file)).equals(sha512(data))) save(file, data);
			pages = new Pages(file);
		}
		removeOthers(pack(current));
		String channel = "actions".equals(settings.get("channel", String.class)) ? "actions" : "releases";
		state = new State(releases == null ? "off" : "idle", current, channel, null, 0, false);
	}

	public State state() {
		return state;
	}

	public Pages pages() {
		return pages;
	}

	/** Uses the newest version, after looking for it if that has not happened yet. Returns if the pages have changed. */
	public synchronized boolean install() {
		if (releases == null) return false;
		if (!state.status.equals("ready")) check();
		if (!state.status.equals("ready")) return false;
		String version = state.version;
		try {
			// The old file stays open, because its pages are still being shown. The next start removes it.
			Pages next = new Pages(pack(version));
			old.add(pages);
			pages = next;
			settings.set("version", version);
		} catch (IOException e) {
			set(state -> state.status("error"));
			return false;
		}
		set(state -> new State("idle", version, state.channel, null, 0, false));
		return true;
	}

	public synchronized void channel(String channel) throws IOException {
		if (releases == null || !channel.equals("releases") && !channel.equals("actions")) return;
		settings.set("channel", channel);
		set(state -> new State(state.status, state.current, channel, null, 0, false));
		check();
	}

	public synchronized void check() {
		if (releases == null) return;
		set(state -> state.status("checking"));
		try {
			Latest latest = Latest.parse(new String(get("update.json", 0), StandardCharsets.UTF_8));
			int newer = compare(latest.version, state.current);
			// Someone who leaves the Actions builds goes back to the latest release.
			boolean back = newer < 0 && state.channel.equals("releases") && compare(latest.version, builtIn.version) >= 0;
			if (newer <= 0 && !back) {
				set(state -> state.status("latest"));
				return;
			}
			if (latest.native_ != builtIn.pages) {
				// Only a newer version of this mod can show these pages.
				set(state -> new State("installer", state.current, state.channel, latest.version, 0, back));
				return;
			}
			if (!Files.exists(pack(latest.version))) {
				set(state -> new State("downloading", state.current, state.channel, latest.version, 0, back));
				byte[] data = get(latest.file, 1);
				if (!sha512(data).equals(latest.sha512)) throw new IOException("The download is damaged");
				save(pack(latest.version), data);
			}
			set(state -> new State("ready", state.current, state.channel, latest.version, 0, back));
		} catch (IOException | JsonParseException e) {
			System.getLogger("SkyBlock Planner").log(System.Logger.Level.WARNING, "Could not look for a new version: " + e);
			set(state -> state.status("error"));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private void set(UnaryOperator<State> change) {
		State next = change.apply(state);
		if (next.equals(state)) return;
		state = next;
		onChange.accept(next);
	}

	/** @param steps 1 to report the progress */
	private byte[] get(String file, int steps) throws IOException, InterruptedException {
		String path = state.channel.equals("actions") ? "download/actions-build/" : "latest/download/";
		var request = HttpRequest.newBuilder(releases.resolve(path + file)).header("User-Agent", "SkyBlock-Planner").build();
		var answer = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
		try (InputStream in = answer.body()) {
			if (answer.statusCode() != 200) throw new IOException(file + ": " + answer.statusCode());
			long size = answer.headers().firstValueAsLong("content-length").orElse(-1);
			var data = new ByteArrayOutputStream();
			byte[] part = new byte[1 << 16];
			for (int read; (read = in.read(part)) >= 0; ) {
				data.write(part, 0, read);
				if (data.size() > MAX_SIZE) throw new IOException(file + " is too large");
				if (steps > 0 && size > 0) {
					int progress = (int) (data.size() * 100L / size);
					set(state -> new State(state.status, state.current, state.channel, state.version, progress, state.back));
				}
			}
			return data.toByteArray();
		}
	}

	private Path pack(String version) {
		return folder.resolve(version + ".pages");
	}

	/** Renamed only once complete, so that the next start never sees half a file. */
	private static void save(Path file, byte[] data) throws IOException {
		Path part = file.resolveSibling(file.getFileName() + ".part");
		Files.write(part, data);
		Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
	}

	private void removeOthers(Path keep) throws IOException {
		try (var files = Files.newDirectoryStream(folder, "*.{pages,part}")) {
			for (Path file : files) {
				if (file.equals(keep)) continue;
				try {
					Files.deleteIfExists(file);
				} catch (IOException e) {
					// Windows keeps a file that is still being read. A later start removes it.
				}
			}
		}
	}

	@Override
	public synchronized void close() throws IOException {
		for (Pages replaced : old) replaced.close();
		pages.close();
	}

	static String sha512(byte[] data) {
		try {
			return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-512").digest(data));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static boolean isVersion(String text) {
		return text != null && text.matches("\\d{1,9}\\.\\d{1,9}\\.\\d{1,9}");
	}

	private static int[] parse(String version) {
		if (!isVersion(version)) throw new IllegalArgumentException("Not a version: " + version);
		return Arrays.stream(version.split("\\.")).mapToInt(Integer::parseInt).toArray();
	}

	static int compare(String a, String b) {
		return Arrays.compare(parse(a), parse(b));
	}
}
