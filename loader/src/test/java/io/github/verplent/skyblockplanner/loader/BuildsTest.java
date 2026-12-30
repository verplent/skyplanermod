package io.github.verplent.skyblockplanner.loader;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BuildsTest {
	private static final byte[] OLD = "old".getBytes(StandardCharsets.UTF_8);
	private static final byte[] NEW = "new".getBytes(StandardCharsets.UTF_8);

	@TempDir
	Path temp;
	private Path online;
	private Path folder;

	@BeforeEach
	void folders() throws IOException {
		online = Files.createDirectory(temp.resolve("online"));
		folder = temp.resolve("builds");
	}

	/** Like GitHub's JSON of a release, with the loader and the mod for both Minecraft versions. */
	private void publish(String version, byte[] jar, String sha256) throws IOException {
		var assets = new StringBuilder();
		for (String minecraft : List.of("26.2", "26.3")) {
			String name = "skyblock-planner-mod-" + minecraft + "-" + version + ".jar";
			Files.write(online.resolve(name), jar);
			assets.append("""
					{"name": "%s", "digest": "sha256:%s", "browser_download_url": "%s"},
					""".formatted(name, sha256, online.resolve(name).toUri()));
		}
		Files.writeString(online.resolve("release.json"), """
				{"tag_name": "v%s", "draft": false, "prerelease": false, "assets": [
				%s{"name": "skyblock-planner-loader-%s.jar", "digest": "sha256:%s", "browser_download_url": "https://example.com/loader.jar"}
				], "body": "Escapes: \\"\\u00e9\\n", "id": 123, "author": null}""".formatted(version, assets, version, Builds.sha256(OLD)));
	}

	private Builds builds() {
		return builds("26.2");
	}

	private Builds builds(String minecraft) {
		return new Builds(folder, online.resolve("release.json").toUri(), minecraft, Duration.ofSeconds(10), message -> { });
	}

	private Path jar(String version) {
		return folder.resolve("26.2-" + version + ".jar");
	}

	@Test
	void downloadsTheNewestBuild() throws IOException {
		publish("0.3.9", OLD, Builds.sha256(OLD));
		assertEquals(List.of(jar("0.3.9")), builds().choose());
		publish("0.3.10", NEW, Builds.sha256(NEW));
		assertEquals(List.of(jar("0.3.10"), jar("0.3.9")), builds().choose());
		assertArrayEquals(NEW, Files.readAllBytes(jar("0.3.10")));
		assertArrayEquals(OLD, Files.readAllBytes(jar("0.3.9")));
	}

	@Test
	void hasNothingBeforeTheFirstDownload() throws IOException {
		assertEquals(List.of(), builds().choose());
	}

	@Test
	void keepsTheLastBuildsWhenOffline() throws IOException {
		publish("0.3.9", OLD, Builds.sha256(OLD));
		builds().choose();
		publish("0.3.10", NEW, Builds.sha256(NEW));
		builds().choose();
		Files.delete(online.resolve("release.json"));
		assertEquals(List.of(jar("0.3.10"), jar("0.3.9")), builds().choose());
		Files.writeString(jar("0.3.10"), "damaged");
		assertEquals(List.of(jar("0.3.9")), builds().choose());
	}

	@Test
	void refusesADamagedDownload() throws IOException {
		publish("0.3.10", NEW, Builds.sha256(OLD));
		assertEquals(List.of(), builds().choose());
		assertFalse(Files.exists(jar("0.3.10")));
	}

	@Test
	void refusesABuildWithoutItsSha256() throws IOException {
		publish("0.3.10", NEW, Builds.sha256(NEW));
		Path release = online.resolve("release.json");
		Files.writeString(release, Files.readString(release).replace("sha256:" + Builds.sha256(NEW), "sha512:abc"));
		assertEquals(List.of(), builds().choose());
	}

	@Test
	void takesTheNewestOfTwo() throws IOException {
		String sha256 = "sha256:" + Builds.sha256(NEW);
		var release = Map.of("assets", List.of(
				Map.of("name", "skyblock-planner-mod-26.2-0.3.10.jar", "digest", sha256, "browser_download_url", "https://example.com/10.jar"),
				Map.of("name", "skyblock-planner-mod-26.2-0.3.9.jar", "digest", sha256, "browser_download_url", "https://example.com/9.jar"),
				Map.of("name", "skyblock-planner-mod-26.3-0.3.11.jar", "digest", sha256, "browser_download_url", "https://example.com/11.jar")));
		assertEquals("0.3.10", Builds.find(release, "26.2").version());
	}

	@Test
	void refusesVersionsThatAreNoVersions() {
		var release = Map.of("assets", List.of(Map.of("name", "skyblock-planner-mod-26.2-../1.jar", "digest", "sha256:" + Builds.sha256(NEW),
				"browser_download_url", "https://example.com/a.jar")));
		assertThrows(IOException.class, () -> Builds.find(release, "26.2"));
		assertThrows(IOException.class, () -> Builds.find(List.of(), "26.2"));
	}

	@Test
	void keepsOnlyTheNewestTwo() throws IOException {
		for (String version : List.of("0.3.9", "0.3.10", "0.3.11")) {
			publish(version, (version).getBytes(StandardCharsets.UTF_8), Builds.sha256(version.getBytes(StandardCharsets.UTF_8)));
			builds().choose();
		}
		assertFalse(Files.exists(jar("0.3.9")));
		assertEquals(List.of(jar("0.3.11"), jar("0.3.10")), builds().choose());
	}

	@Test
	void leavesOutABuildOnceAfterACrash() throws IOException {
		publish("0.3.10", NEW, Builds.sha256(NEW));
		Path jar = builds().choose().getFirst();
		assertTrue(builds().mayStart(jar));
		assertFalse(builds().mayStart(jar));
		assertTrue(builds().mayStart(jar));
		// The mod deletes it when the game is up.
		Files.delete(folder.resolve("starting"));
		assertTrue(builds().mayStart(jar));
	}

	@Test
	void minecraftVersionsKeepTheirOwnBuilds() throws IOException {
		publish("0.3.10", NEW, Builds.sha256(NEW));
		builds().choose();
		assertEquals(List.of(folder.resolve("26.3-0.3.10.jar")), builds("26.3").choose());
		assertEquals(List.of(jar("0.3.10")), builds().choose());
	}

	@Test
	void removesWhatTheOldLoadersLeft() throws IOException {
		Files.createDirectories(folder);
		for (String name : List.of("0.3.8.jar", "26.2-0.3.51.jar", "build-26.2.properties", "build.properties")) Files.writeString(folder.resolve(name), "old");
		Files.writeString(folder.resolve("26.3-0.3.51.jar"), "for the other version");
		publish("0.3.10", NEW, Builds.sha256(NEW));
		assertEquals(List.of(jar("0.3.10")), builds().choose());
		for (String name : List.of("0.3.8.jar", "26.2-0.3.51.jar", "build-26.2.properties", "build.properties")) assertFalse(Files.exists(folder.resolve(name)), name);
		assertTrue(Files.exists(folder.resolve("26.3-0.3.51.jar")));
	}

	@Test
	void findsTheBuildsForTheGame() throws IOException {
		assertEquals("26.2", Builds.minecraft("26.2"));
		assertEquals("26.3", Builds.minecraft("26.3.1"));
		assertEquals("26.3", Builds.minecraft("26.3-rc.1"));
		assertThrows(IOException.class, () -> Builds.minecraft("unknown"));
	}

	@Test
	void readsJson() throws IOException {
		assertEquals(Map.of("a", List.of(1.0, -2.5, true, "x\"é"), "b", Map.of()), Json.parse(" {\"a\": [1, -2.5e0, true, \"x\\\"\\u00e9\"], \"b\": {}} "));
		for (String bad : new String[] {"", "{", "[1,]", "{\"a\" 1}", "\"open", "nope", "{} {}"}) assertThrows(IOException.class, () -> Json.parse(bad), bad);
	}
}
