package io.github.verplent.skyblockplanner.loader;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The builds of the mod in the config folder. Like the loader of Stray, it asks GitHub for a release, and takes the
 * jar of the mod for this Minecraft version from it. GitHub gives the SHA-256 of every file of a release.
 */
final class Builds {
	/** Holds the version that is starting. The mod deletes it once the game is up. */
	private static final String STARTING = "starting";
	private static final Pattern VERSION = Pattern.compile("\\d{1,9}(\\.\\d{1,9}){2}");
	private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

	/** A build of the mod: on GitHub with its address, or here without one. */
	record Build(String version, String sha256, URI address) {
	}

	private final Path folder;
	private final URI release;
	private final String minecraft;
	private final Duration patience;
	private final Consumer<String> log;

	/**
	 * @param release   GitHub's JSON of the release to use, like https://api.github.com/repos/…/releases/latest
	 * @param minecraft the Minecraft version whose builds to use. Others can be in the same folder, for games that share it
	 * @param patience  how long the start of the game may wait for a download
	 */
	Builds(Path folder, URI release, String minecraft, Duration patience, Consumer<String> log) {
		this.folder = folder;
		this.release = release;
		this.minecraft = minecraft;
		this.patience = patience;
		this.log = log;
	}

	/** The version whose builds a game needs: 26.3 for 26.3, 26.3.1 and 26.3-rc.1. */
	static String minecraft(String version) throws IOException {
		var start = Pattern.compile("\\d{1,9}\\.\\d{1,9}").matcher(version);
		if (!start.lookingAt()) throw new IOException("Unknown Minecraft version " + version);
		return start.group();
	}

	/** The newest mod for this Minecraft version in GitHub's JSON of a release. While one is uploaded, there are two. */
	static Build find(Object release, String minecraft) throws IOException {
		if (!(release instanceof Map<?, ?> found) || !(found.get("assets") instanceof List<?> assets)) throw new IOException("Not a release");
		var name = Pattern.compile("skyblock-planner-mod-" + Pattern.quote(minecraft) + "-(" + VERSION.pattern() + ")\\.jar");
		Build newest = null;
		for (Object asset : assets) {
			if (!(asset instanceof Map<?, ?> file) || !(file.get("name") instanceof String fileName)) continue;
			Matcher matcher = name.matcher(fileName);
			if (!matcher.matches()) continue;
			if (!(file.get("digest") instanceof String digest) || !digest.startsWith("sha256:") || !SHA256.matcher(digest.substring(7)).matches()) {
				throw new IOException("GitHub has no SHA-256 for " + fileName);
			}
			if (!(file.get("browser_download_url") instanceof String address)) throw new IOException("No address for " + fileName);
			var build = new Build(matcher.group(1), digest.substring(7), URI.create(address));
			if (newest == null || Arrays.compare(numbers(build), numbers(newest)) > 0) newest = build;
		}
		if (newest == null) throw new IOException("The release has no build for Minecraft " + minecraft);
		return newest;
	}

	private static int[] numbers(Build build) {
		return Arrays.stream(build.version.split("\\.")).mapToInt(Integer::parseInt).toArray();
	}

	/** The jars to try, best first: the newest and the one before it. Empty before the first download. */
	List<Path> choose() throws IOException {
		Files.createDirectories(folder);
		long end = System.nanoTime() + patience.toNanos();
		try {
			byte[] json = get(release, Math.min(end, System.nanoTime() + Duration.ofSeconds(8).toNanos()));
			Build newest = find(Json.parse(new String(json, StandardCharsets.UTF_8)), minecraft);
			if (!isComplete(newest)) {
				log.accept("Downloading version " + newest.version);
				byte[] data = get(newest.address, end);
				if (!sha256(data).equals(newest.sha256)) throw new IOException("The download is damaged");
				save(jar(newest), data);
			}
			List<Build> saved = saved();
			if (saved.isEmpty() || !saved.getFirst().version.equals(newest.version)) {
				var kept = new ArrayList<Build>();
				kept.add(newest);
				if (!saved.isEmpty() && isComplete(saved.getFirst())) kept.add(saved.getFirst());
				remember(kept);
			}
		} catch (IOException | RuntimeException e) {
			log.accept("Could not get the newest version, using the last one: " + e);
		}
		var jars = new ArrayList<Path>();
		for (Build build : saved()) {
			if (isComplete(build)) jars.add(jar(build));
		}
		removeOthers(new HashSet<>(jars));
		return jars;
	}

	/** Returns false if the last start with this version did not get to the menu. The start after that tries it again. */
	boolean mayStart(Path jar) throws IOException {
		Path marker = folder.resolve(STARTING);
		String name = jar.getFileName().toString();
		if (Files.exists(marker) && Files.readString(marker).equals(name)) {
			Files.delete(marker);
			return false;
		}
		Files.writeString(marker, name);
		return true;
	}

	/** What is here for this Minecraft version, newest first. */
	private Path record() {
		return folder.resolve("builds-" + minecraft + ".properties");
	}

	private List<Build> saved() {
		var builds = new ArrayList<Build>();
		try {
			if (!Files.exists(record())) return builds;
			var values = new Properties();
			values.load(new ByteArrayInputStream(Files.readAllBytes(record())));
			for (int i = 0; ; i++) {
				String version = values.getProperty("version." + i);
				String sha256 = values.getProperty("sha256." + i);
				if (version == null || sha256 == null) break;
				// Both become part of a path.
				if (VERSION.matcher(version).matches() && SHA256.matcher(sha256).matches()) builds.add(new Build(version, sha256, null));
			}
		} catch (IOException | IllegalArgumentException e) {
			builds.clear();
		}
		return builds;
	}

	private void remember(List<Build> builds) throws IOException {
		var values = new Properties();
		for (int i = 0; i < builds.size(); i++) {
			values.setProperty("version." + i, builds.get(i).version);
			values.setProperty("sha256." + i, builds.get(i).sha256);
		}
		var text = new StringWriter();
		values.store(text, null);
		save(record(), text.toString().getBytes(StandardCharsets.UTF_8));
	}

	private Path jar(Build build) {
		return folder.resolve(minecraft + "-" + build.version + ".jar");
	}

	private boolean isComplete(Build build) throws IOException {
		return Files.exists(jar(build)) && sha256(Files.readAllBytes(jar(build))).equals(build.sha256);
	}

	/** @param end the {@link System#nanoTime} at which to give up */
	private static byte[] get(URI address, long end) throws IOException {
		var connection = address.toURL().openConnection();
		connection.setRequestProperty("User-Agent", "SkyBlock-Planner-Loader");
		connection.setConnectTimeout(5000);
		connection.setReadTimeout(5000);
		try (InputStream in = connection.getInputStream()) {
			var data = new ByteArrayOutputStream();
			byte[] part = new byte[1 << 16];
			for (int read; (read = in.read(part)) >= 0; ) {
				data.write(part, 0, read);
				if (System.nanoTime() - end > 0) throw new IOException(address + " takes too long");
			}
			return data.toByteArray();
		}
	}

	/** Renamed only once complete, so that the next start never sees half a file. */
	private static void save(Path file, byte[] data) throws IOException {
		Path part = file.resolveSibling(file.getFileName() + ".part");
		Files.write(part, data);
		Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
	}

	private void removeOthers(Set<Path> keep) throws IOException {
		var others = new HashSet<Path>();
		// The loaders from before this one left properties of their own here, and jars without the Minecraft version.
		try (var files = Files.newDirectoryStream(folder, "{*.jar,*.part,build.properties,build-" + minecraft + ".properties}")) {
			for (Path file : files) {
				String name = file.getFileName().toString();
				if (name.startsWith(minecraft + "-") || name.startsWith("build") || !name.matches("[\\d.]+-.*")) others.add(file);
			}
		}
		others.removeAll(keep);
		for (Path file : others) {
			try {
				Files.deleteIfExists(file);
			} catch (IOException e) {
				// Windows keeps a file that another running game uses. A later start removes it.
			}
		}
	}

	static String sha256(byte[] data) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
