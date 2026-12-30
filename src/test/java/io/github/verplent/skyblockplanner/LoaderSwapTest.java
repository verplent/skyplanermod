package io.github.verplent.skyblockplanner;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LoaderSwapTest {
	private static final byte[] LOADER = "the new loader".getBytes(StandardCharsets.UTF_8);

	@TempDir
	Path temp;
	private Path mods;
	private Path old;
	private Path release;

	@BeforeEach
	void folders() throws IOException {
		mods = Files.createDirectory(temp.resolve("mods"));
		old = Files.writeString(mods.resolve("skyblock-planner-loader-26.2-0.3.48.jar"), "the old loader");
		Path online = Files.createDirectory(temp.resolve("online"));
		Path jar = Files.write(online.resolve("skyblock-planner-loader-0.3.60.jar"), LOADER);
		release = Files.writeString(online.resolve("release.json"), """
				{"tag_name": "v0.3.60", "assets": [
				{"name": "skyblock-planner-mod-26.2-0.3.60.jar", "digest": "sha256:%s", "browser_download_url": "https://example.com/mod.jar"},
				{"name": "skyblock-planner-loader-0.3.60.jar", "digest": "sha256:%s", "browser_download_url": "%s"}]}"""
				.formatted("0".repeat(64), LoaderSwap.sha256(LOADER), jar.toUri()));
	}

	@Test
	void putsTheNewLoaderInPlaceOfTheOldOne() throws IOException {
		LoaderSwap.Download download = LoaderSwap.download(old, release.toUri());
		// Until the game closes, the game must still find the old one, and only that.
		assertTrue(Files.exists(old));
		try (var files = Files.list(mods)) {
			assertEquals(1, files.filter(file -> file.toString().endsWith(".jar")).count());
		}
		LoaderSwap.swap(download);
		Path loaded = download.target();
		assertEquals(mods.resolve("skyblock-planner-loader-0.3.60.jar"), loaded);
		assertFalse(Files.exists(old));
		assertArrayEquals(LOADER, Files.readAllBytes(loaded));
		try (var files = Files.list(mods)) {
			assertEquals(List.of(loaded), files.toList());
		}
	}

	@Test
	void leavesTheOldOneWithADamagedDownload() throws IOException {
		Files.writeString(release, Files.readString(release).replace(LoaderSwap.sha256(LOADER), "1".repeat(64)));
		assertThrows(IOException.class, () -> LoaderSwap.download(old, release.toUri()));
		assertTrue(Files.exists(old));
		try (var files = Files.list(mods)) {
			assertEquals(List.of(old), files.toList());
		}
	}

	@Test
	void onlyChangesTheModsFolder() throws IOException {
		assertTrue(LoaderSwap.inModsFolder(old, mods));
		Path elsewhere = Files.writeString(temp.resolve("skyblock-planner-loader-0.3.0.jar"), "from the build");
		assertFalse(LoaderSwap.inModsFolder(elsewhere, mods));
		assertFalse(LoaderSwap.inModsFolder(mods.resolve("missing.jar"), mods));
	}

	@Test
	void waitsForTheGameOnWindows() {
		List<String> command = LoaderSwap.windowsCommand(42, Path.of("/games/it's/mods/old.jar"), Path.of("/games/it's/mods/new.jar.download"),
				Path.of("/games/it's/mods/new.jar"));
		assertEquals("powershell.exe", command.getFirst());
		String script = command.getLast();
		assertTrue(script.startsWith("Wait-Process -Id 42 "), script);
		assertTrue(script.contains("'" + Path.of("/games/it''s/mods/old.jar").toAbsolutePath() + "'"), script);
		assertTrue(script.indexOf("Remove-Item") < script.indexOf("Move-Item"), script);
	}
}
