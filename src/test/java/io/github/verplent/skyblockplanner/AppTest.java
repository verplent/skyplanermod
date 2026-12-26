package io.github.verplent.skyblockplanner;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The parts that stand in for the desktop app: settings, updates of the pages and the API key. */
class AppTest {
	private static final String KEY = "01234567-89ab-cdef-0123-456789abcdef";

	@TempDir
	Path folder;
	private final Map<String, byte[]> online = new HashMap<>();
	private final List<Updates> opened = new ArrayList<>();
	private HttpServer releases;

	@BeforeEach
	void startReleases() throws IOException {
		releases = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		releases.createContext("/", exchange -> {
			byte[] file = online.get(exchange.getRequestURI().getPath());
			exchange.sendResponseHeaders(file == null ? 404 : 200, file == null ? -1 : file.length);
			if (file != null) exchange.getResponseBody().write(file);
			exchange.close();
		});
		releases.start();
	}

	@AfterEach
	void stopReleases() throws IOException {
		for (Updates updates : opened) updates.close();
		releases.stop(0);
	}

	private static byte[] pack(String page) throws IOException {
		var data = new ByteArrayOutputStream();
		try (var zip = new ZipOutputStream(data)) {
			zip.putNextEntry(new ZipEntry("index.html"));
			zip.write(page.getBytes(StandardCharsets.UTF_8));
		}
		return data.toByteArray();
	}

	private void publish(String path, String version, int pages, byte[] data, String sha512) {
		online.put(path + "update.json", """
				{"version":"%s","native":%d,"file":"new.pages","size":%d,"sha512":"%s"}""".formatted(version, pages, data.length, sha512)
				.getBytes(StandardCharsets.UTF_8));
		online.put(path + "new.pages", data);
	}

	private Updates updates() throws IOException {
		var address = releases.getAddress();
		Updates updates = new Updates(folder.resolve("pages"), new Settings(folder.resolve("settings.json")), new Updates.BuiltIn("9.0.5", 3),
				new ByteArrayInputStream(pack("built in")), URI.create("http://127.0.0.1:" + address.getPort() + "/"), state -> { });
		opened.add(updates);
		return updates;
	}

	private static String index(Updates updates) throws IOException {
		return new String(updates.pages().read("index.html"), StandardCharsets.UTF_8);
	}

	@Test
	void anUpdateReplacesThePagesAndStays() throws IOException {
		byte[] next = pack("next");
		publish("/latest/download/", "9.0.12", 3, next, Updates.sha512(next));
		Updates updates = updates();
		assertEquals("built in", index(updates));
		updates.check();
		assertEquals("ready", updates.state().status());
		assertEquals("built in", index(updates));
		assertTrue(updates.install());
		assertEquals("next", index(updates));
		Updates restarted = updates();
		assertEquals("9.0.12", restarted.state().current());
		assertEquals("next", index(restarted));
		assertFalse(restarted.install());
		assertEquals("latest", restarted.state().status());
	}

	@Test
	void aDamagedUpdateIsRefused() throws IOException {
		publish("/latest/download/", "9.0.12", 3, pack("next"), Updates.sha512(new byte[0]));
		Updates updates = updates();
		assertFalse(updates.install());
		assertEquals("error", updates.state().status());
		assertEquals("built in", index(updates));
	}

	@Test
	void pagesForAnotherAppNeedANewMod() throws IOException {
		byte[] next = pack("next");
		publish("/latest/download/", "9.1.0", 4, next, Updates.sha512(next));
		Updates updates = updates();
		assertFalse(updates.install());
		assertEquals("installer", updates.state().status());
	}

	@Test
	void leavingTheActionsBuildsGoesBack() throws IOException {
		byte[] release = pack("release");
		byte[] build = pack("build");
		publish("/latest/download/", "9.0.12", 3, release, Updates.sha512(release));
		publish("/download/actions-build/", "9.0.20", 3, build, Updates.sha512(build));
		Updates updates = updates();
		updates.channel("actions");
		assertTrue(updates.install());
		assertEquals("build", index(updates));
		updates.channel("releases");
		assertTrue(updates.state().back());
		assertTrue(updates.install());
		assertEquals("release", index(updates));
		assertEquals("release", index(updates()));
	}

	@Test
	void versionsAreComparedByNumber() {
		assertTrue(Updates.compare("9.0.10", "9.0.9") > 0);
		assertTrue(Updates.compare("9.1.0", "9.0.99") > 0);
	}

	@Test
	void settingsAreStillThereAfterARestart() throws IOException {
		Path file = folder.resolve("config").resolve("settings.json");
		new Settings(file).set("pins", new String[] {"Hyperion"});
		assertArrayEquals(new String[] {"Hyperion"}, new Settings(file).get("pins", String[].class));
		assertNull(new Settings(file).get("pins", Float.class));
		assertNull(new Settings(file).get("size", Float.class));
	}

	@Test
	void brokenSettingsAreKeptAside() throws IOException {
		Path file = Files.writeString(folder.resolve("settings.json"), "{oops");
		assertNull(new Settings(file).get("pins", String[].class));
		assertEquals("{oops", Files.readString(folder.resolve("settings.json.broken")));
	}

	@Test
	void theKeyIsKeptAndEncryptedOnWindows() throws IOException {
		Path file = folder.resolve("hypixel-key");
		new HypixelKey(file).set(KEY);
		assertEquals(KEY, new HypixelKey(file).get());
		boolean readable = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1).contains(KEY);
		assertEquals(!System.getProperty("os.name").startsWith("Windows"), readable);
		new HypixelKey(file).remove();
		assertNull(new HypixelKey(file).get());
	}

	@Test
	void pagesOnlyReachThePlayerServices() throws InterruptedException {
		var requests = new PlayerRequests(new HypixelKey(folder.resolve("hypixel-key")));
		assertEquals(504, requests.fetch("https://example.com/").status());
		assertEquals(504, requests.fetch("http://api.hypixel.net/v2/counts").status());
		assertEquals(401, requests.fetch("https://api.hypixel.net/v2/skyblock/profiles").status());
		assertEquals("bad-key", requests.saveKey("not a key"));
	}
}
