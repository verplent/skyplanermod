package io.github.verplent.skyblockplanner.loader;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * The builds of the mod in the config folder. GitHub Actions publishes each one together with a
 * {@code build-<Minecraft version>.properties}, which names its version, file and SHA-512.
 */
final class Builds {
	/** Holds the version that is starting. The mod deletes it once the game is up. */
	private static final String STARTING = "starting";

	record Build(String version, String file, String sha512) {
		static Build parse(byte[] data) throws IOException {
			var values = new Properties();
			values.load(new ByteArrayInputStream(data));
			var build = new Build(values.getProperty("version", ""), values.getProperty("file", ""), values.getProperty("sha512", ""));
			// Both become part of a path or an address.
			if (!build.version.matches("\\d{1,9}(\\.\\d{1,9}){2}") || !build.file.matches("[\\w.-]+\\.jar")) throw new IOException("Not a build: " + build);
			return build;
		}

		int[] numbers() {
			return Arrays.stream(version.split("\\.")).mapToInt(Integer::parseInt).toArray();
		}

		boolean newerThan(Build other) {
			return Arrays.compare(numbers(), other.numbers()) > 0;
		}
	}

	private final Path folder;
	private final URI source;
	private final String minecraft;
	private final Duration patience;
	private final Consumer<String> log;

	/**
	 * @param source    the folder with the newest builds
	 * @param minecraft the Minecraft version whose builds to use. Others can be in the same folder, for games that share it
	 * @param patience  how long the start of the game may wait for a download
	 */
	Builds(Path folder, URI source, String minecraft, Duration patience, Consumer<String> log) {
		this.folder = folder;
		this.source = source;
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

	/** The jars to try, best first. The last one is always the built-in one. */
	List<Path> choose(Build builtIn, byte[] builtInJar) throws IOException {
		Files.createDirectories(folder);
		Path last = jar(builtIn);
		// Windows does not replace a file that another running game uses, so the same file is not written again.
		if (!isComplete(builtIn)) save(last, builtInJar);

		Build newest = newest(builtIn);
		if (newest == null || !newest.newerThan(builtIn)) {
			removeOthers(Set.of(last));
			return List.of(last);
		}
		removeOthers(Set.of(last, jar(newest)));
		return List.of(jar(newest), last);
	}

	/** The newest build that is completely here, or null. */
	private Build newest(Build builtIn) {
		Path saved = folder.resolve(info());
		long end = System.nanoTime() + patience.toNanos();
		try {
			byte[] info = get(info(), Math.min(end, System.nanoTime() + Duration.ofSeconds(8).toNanos()));
			Build build = Build.parse(info);
			if (build.newerThan(builtIn) && !isComplete(build)) {
				log.accept("Downloading version " + build.version);
				byte[] data = get(build.file, end);
				if (!sha512(data).equals(build.sha512)) throw new IOException("The download is damaged");
				save(jar(build), data);
			}
			save(saved, info);
			return build;
		} catch (IOException e) {
			log.accept("Could not get the newest version, using the last one: " + e);
		}
		try {
			if (!Files.exists(saved)) return null;
			Build build = Build.parse(Files.readAllBytes(saved));
			return isComplete(build) ? build : null;
		} catch (IOException e) {
			return null;
		}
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

	/** Names the newest build for this Minecraft version, online and here. */
	private String info() {
		return "build-" + minecraft + ".properties";
	}

	private Path jar(Build build) {
		return folder.resolve(minecraft + "-" + build.version + ".jar");
	}

	private boolean isComplete(Build build) throws IOException {
		return Files.exists(jar(build)) && sha512(Files.readAllBytes(jar(build))).equals(build.sha512);
	}

	/** @param end the {@link System#nanoTime} at which to give up */
	private byte[] get(String file, long end) throws IOException {
		var connection = source.resolve(file).toURL().openConnection();
		connection.setRequestProperty("User-Agent", "SkyBlock-Planner");
		connection.setConnectTimeout(5000);
		connection.setReadTimeout(5000);
		try (InputStream in = connection.getInputStream()) {
			var data = new ByteArrayOutputStream();
			byte[] part = new byte[1 << 16];
			for (int read; (read = in.read(part)) >= 0; ) {
				data.write(part, 0, read);
				if (System.nanoTime() - end > 0) throw new IOException(file + " takes too long");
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
		Set<Path> others = new LinkedHashSet<>();
		// Loaders for a single Minecraft version left a build.properties, and jars without the Minecraft version.
		try (var files = Files.newDirectoryStream(folder, "{*.jar,*.part,build.properties}")) {
			for (Path file : files) {
				String name = file.getFileName().toString();
				if (name.startsWith(minecraft + "-") || !name.matches("[\\d.]+-.*")) others.add(file);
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

	static String sha512(byte[] data) {
		try {
			return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-512").digest(data));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
