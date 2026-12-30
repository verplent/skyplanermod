package io.github.verplent.skyblockplanner;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonParseException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Puts the loader that asks GitHub for its builds into the mods folder, in place of a loader from before it. Those only
 * read the build-….properties of a release, which releases will stop having. They still load this mod, though.
 */
public final class LoaderSwap {
	public static final URI LATEST = URI.create("https://api.github.com/repos/verplent/skyplanermod/releases/latest");
	private static final Pattern NAME = Pattern.compile("skyblock-planner-loader-\\d{1,9}(\\.\\d{1,9}){2}\\.jar");
	private static final Pattern SHA256 = Pattern.compile("sha256:([0-9a-f]{64})");

	/** The jar of the new loader in a release. */
	record Asset(String name, String sha256, URI address) {
	}

	private LoaderSwap() {
	}

	/** Whether the loader jar is one in the game's own mods folder, which is the only place where it is changed. */
	public static boolean inModsFolder(Path loader, Path mods) {
		try {
			return Files.isRegularFile(loader) && loader.toRealPath().getParent().equals(mods.toRealPath());
		} catch (IOException e) {
			return false;
		}
	}

	static Asset find(JsonObject release) throws IOException {
		if (!release.has("assets") || !release.get("assets").isJsonArray()) throw new IOException("Not a release");
		for (JsonElement element : release.getAsJsonArray("assets")) {
			if (!element.isJsonObject()) continue;
			JsonObject asset = element.getAsJsonObject();
			String name = text(asset, "name");
			if (name == null || !NAME.matcher(name).matches()) continue;
			String digest = text(asset, "digest");
			var sha256 = digest == null ? null : SHA256.matcher(digest);
			String address = text(asset, "browser_download_url");
			if (sha256 == null || !sha256.matches() || address == null) throw new IOException("GitHub gives no SHA-256 or address for " + name);
			return new Asset(name, sha256.group(1), URI.create(address));
		}
		throw new IOException("The release has no loader");
	}

	/** A new loader next to the old one, which is not a jar yet, so that the game never finds two loaders. */
	public record Download(Path old, Path part, Path target) {
	}

	/**
	 * Downloads the new loader next to the old one. Fabric keeps reading the old jar while the game starts, so it is
	 * only swapped when the game closes, by {@link #swap}.
	 */
	public static Download download(Path old, URI release) throws IOException {
		JsonObject json;
		try {
			json = JsonParser.parseString(new String(get(release), StandardCharsets.UTF_8)).getAsJsonObject();
		} catch (JsonParseException | IllegalStateException e) {
			throw new IOException("Not a release", e);
		}
		Asset asset = find(json);
		byte[] jar = get(asset.address);
		if (!sha256(jar).equals(asset.sha256)) throw new IOException("The download of the loader is damaged");
		Path mods = old.getParent();
		Path part = mods.resolve(asset.name + ".download");
		Files.write(part, jar);
		return new Download(old, part, mods.resolve(asset.name));
	}

	/**
	 * Puts the new loader in place of the old one, while the game closes. Where the game keeps the old jar open, on
	 * Windows, a small script does that once the game is gone.
	 */
	public static void swap(Download download) throws IOException {
		try {
			Files.delete(download.old);
		} catch (IOException e) {
			if (!System.getProperty("os.name", "").startsWith("Windows")) {
				Files.deleteIfExists(download.part);
				throw e;
			}
			new ProcessBuilder(windowsCommand(ProcessHandle.current().pid(), download.old, download.part, download.target))
					.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
			return;
		}
		Files.move(download.part, download.target, StandardCopyOption.REPLACE_EXISTING);
	}

	/** Waits for the game to close, then puts the new loader in place of the old one. */
	static List<String> windowsCommand(long pid, Path old, Path part, Path target) {
		String script = "Wait-Process -Id " + pid + " -ErrorAction SilentlyContinue; "
				+ "Remove-Item -LiteralPath " + quoted(old) + " -Force -ErrorAction SilentlyContinue; "
				+ "if (-not (Test-Path -LiteralPath " + quoted(old) + ")) { Move-Item -LiteralPath " + quoted(part) + " -Destination " + quoted(target) + " -Force }";
		return List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command", script);
	}

	private static String quoted(Path path) {
		return "'" + path.toAbsolutePath().toString().replace("'", "''") + "'";
	}

	private static String text(JsonObject object, String name) {
		JsonElement value = object.get(name);
		return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
	}

	private static byte[] get(URI address) throws IOException {
		var connection = address.toURL().openConnection();
		connection.setRequestProperty("User-Agent", "SkyBlock-Planner");
		connection.setConnectTimeout(10_000);
		connection.setReadTimeout(30_000);
		try (InputStream in = connection.getInputStream()) {
			var data = new ByteArrayOutputStream();
			in.transferTo(data);
			return data.toByteArray();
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
