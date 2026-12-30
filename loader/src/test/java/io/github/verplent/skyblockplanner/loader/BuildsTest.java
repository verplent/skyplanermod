package io.github.verplent.skyblockplanner.loader;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BuildsTest {
	private static final byte[] BUILT_IN = "built in".getBytes(StandardCharsets.UTF_8);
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

	private void publish(String version, byte[] jar, String sha512) throws IOException {
		Files.write(online.resolve("mod.jar"), jar);
		Files.writeString(online.resolve("build-26.2.properties"), "version=" + version + "\nfile=mod.jar\nsha512=" + sha512 + "\n");
	}

	private Builds builds() {
		return builds("26.2");
	}

	private Builds builds(String minecraft) {
		return new Builds(folder, online.toUri(), minecraft, Duration.ofSeconds(10), message -> { });
	}

	private List<Path> choose() throws IOException {
		return builds().choose(new Builds.Build("0.3.9", "mod.jar", Builds.sha512(BUILT_IN)), BUILT_IN);
	}

	private Path jar(String version) {
		return folder.resolve("26.2-" + version + ".jar");
	}

	@Test
	void downloadsANewerBuild() throws IOException {
		publish("0.3.10", NEW, Builds.sha512(NEW));
		assertEquals(List.of(jar("0.3.10"), jar("0.3.9")), choose());
		assertArrayEquals(NEW, Files.readAllBytes(jar("0.3.10")));
		assertArrayEquals(BUILT_IN, Files.readAllBytes(jar("0.3.9")));
	}

	@Test
	void keepsTheLastBuildWhenOffline() throws IOException {
		publish("0.3.10", NEW, Builds.sha512(NEW));
		choose();
		Files.delete(online.resolve("build-26.2.properties"));
		assertEquals(List.of(jar("0.3.10"), jar("0.3.9")), choose());
		Files.writeString(jar("0.3.10"), "damaged");
		assertEquals(List.of(jar("0.3.9")), choose());
	}

	@Test
	void usesTheBuiltInOneWithoutAnythingElse() throws IOException {
		assertEquals(List.of(jar("0.3.9")), choose());
		publish("0.3.8", NEW, Builds.sha512(NEW));
		assertEquals(List.of(jar("0.3.9")), choose());
		assertFalse(Files.exists(jar("0.3.8")));
	}

	@Test
	void refusesADamagedDownload() throws IOException {
		publish("0.3.10", NEW, Builds.sha512(BUILT_IN));
		assertEquals(List.of(jar("0.3.9")), choose());
		assertFalse(Files.exists(jar("0.3.10")));
	}

	@Test
	void refusesPathsInTheInfo() {
		for (String info : new String[] {"version=0.3.1\nfile=../mod.jar", "version=../1\nfile=mod.jar", "version=0.3.1\nfile=https://example.com/mod.jar", ""}) {
			assertThrows(IOException.class, () -> Builds.Build.parse(info.getBytes(StandardCharsets.UTF_8)), info);
		}
	}

	@Test
	void removesOldBuilds() throws IOException {
		publish("0.3.10", NEW, Builds.sha512(NEW));
		choose();
		publish("0.3.11", NEW, Builds.sha512(NEW));
		choose();
		assertFalse(Files.exists(jar("0.3.10")));
		assertTrue(Files.exists(jar("0.3.11")));
	}

	@Test
	void leavesOutABuildOnceAfterACrash() throws IOException {
		publish("0.3.10", NEW, Builds.sha512(NEW));
		Path jar = choose().getFirst();
		assertTrue(builds().mayStart(jar));
		assertFalse(builds().mayStart(jar));
		assertTrue(builds().mayStart(jar));
		// The mod deletes it when the game is up.
		Files.delete(folder.resolve("starting"));
		assertTrue(builds().mayStart(jar));
	}

	@Test
	void minecraftVersionsKeepTheirOwnBuilds() throws IOException {
		publish("0.3.10", NEW, Builds.sha512(NEW));
		choose();
		Files.writeString(folder.resolve("0.3.8.jar"), "from an old loader");
		byte[] other = "for 26.3".getBytes(StandardCharsets.UTF_8);
		// There is no build for 26.3 online, so it must not take the one that 26.2 has downloaded.
		Path jar = folder.resolve("26.3-0.3.9.jar");
		assertEquals(List.of(jar), builds("26.3").choose(new Builds.Build("0.3.9", "", Builds.sha512(other)), other));
		assertArrayEquals(other, Files.readAllBytes(jar));
		assertFalse(Files.exists(folder.resolve("0.3.8.jar")));
		Files.delete(online.resolve("build-26.2.properties"));
		assertEquals(List.of(jar("0.3.10"), jar("0.3.9")), choose());
		assertTrue(Files.exists(jar));
	}

	@Test
	void findsTheBuildsForTheGame() throws IOException {
		assertEquals("26.2", Builds.minecraft("26.2"));
		assertEquals("26.3", Builds.minecraft("26.3.1"));
		assertEquals("26.3", Builds.minecraft("26.3-rc.1"));
		assertThrows(IOException.class, () -> Builds.minecraft("unknown"));
	}

	private static InputStream zip(String... files) throws IOException {
		var data = new ByteArrayOutputStream();
		try (var zip = new ZipOutputStream(data)) {
			for (String file : files) {
				zip.putNextEntry(new ZipEntry(file));
				if (!file.endsWith("/")) zip.write(file.getBytes(StandardCharsets.UTF_8));
			}
		}
		return new ByteArrayInputStream(data.toByteArray());
	}

	@Test
	void joinsTheParts() throws IOException {
		byte[] jar = Parts.join(zip("fabric.mod.json"), zip("a/", "a/planner.pages", "b"));
		assertArrayEquals(jar, Parts.join(zip("fabric.mod.json"), zip("a/", "a/planner.pages", "b")));
		Path file = Files.write(temp.resolve("joined.jar"), jar);
		try (var zip = new ZipFile(file.toFile())) {
			assertEquals(List.of("fabric.mod.json", "a/planner.pages", "b"), zip.stream().map(ZipEntry::getName).toList());
			assertEquals("a/planner.pages", new String(zip.getInputStream(zip.getEntry("a/planner.pages")).readAllBytes(), StandardCharsets.UTF_8));
		}
	}
}
