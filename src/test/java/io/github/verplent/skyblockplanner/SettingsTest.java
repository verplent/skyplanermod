package io.github.verplent.skyblockplanner;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SettingsTest {
	@TempDir
	Path folder;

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
}
