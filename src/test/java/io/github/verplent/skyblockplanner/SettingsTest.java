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
		Settings settings = new Settings(file);
		settings.set("pins", new String[] {"Titanium Drill DR-X655"});
		settings.set("pins", new String[] {"Hyperion"});
		settings.flush();
		assertArrayEquals(new String[] {"Hyperion"}, new Settings(file).get("pins", String[].class));
		assertNull(new Settings(file).get("pins", Float.class));
		assertNull(new Settings(file).get("size", Float.class));
	}

	@Test
	void settingsAreWrittenByThemselves() throws Exception {
		Path file = folder.resolve("settings.json");
		new Settings(file).set("size", 1.5f);
		for (int i = 0; i < 100 && !Files.exists(file); i++) Thread.sleep(50);
		assertEquals(1.5f, new Settings(file).get("size", Float.class));
	}

	@Test
	void brokenSettingsAreKeptAside() throws IOException {
		Path file = Files.writeString(folder.resolve("settings.json"), "{oops");
		assertNull(new Settings(file).get("pins", String[].class));
		assertEquals("{oops", Files.readString(folder.resolve("settings.json.broken")));
	}
}
