package io.github.verplent.skyblockplanner.loader;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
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
		return new Builds(folder, online.toUri(), "build-26.2.properties", Duration.ofSeconds(10), message -> { });
	}

	private List<Path> choose() throws IOException {
		return builds().choose(new Builds.Build("0.3.9", "mod.jar", Builds.sha512(BUILT_IN)), new ByteArrayInputStream(BUILT_IN));
	}

	private Path jar(String version) {
		return folder.resolve(version + ".jar");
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
}
