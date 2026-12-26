package io.github.verplent.skyblockplanner;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** A JSON file in the config folder. What the planner's pages save is not in here, the browser keeps that itself. */
public final class Settings {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private final Path file;
	private JsonObject values = new JsonObject();

	public Settings(Path file) throws IOException {
		this.file = file;
		if (!Files.exists(file)) return;
		try {
			JsonObject saved = GSON.fromJson(Files.readString(file), JsonObject.class);
			if (saved != null) values = saved;
		} catch (JsonParseException e) {
			// Keep the broken file, so that the next save does not wipe it.
			Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
		}
	}

	/** Null if there is no such value, or if it is of another type. */
	public synchronized <T> T get(String name, Class<T> type) {
		try {
			return GSON.fromJson(values.get(name), type);
		} catch (JsonParseException e) {
			return null;
		}
	}

	public synchronized void set(String name, Object value) throws IOException {
		JsonElement json = GSON.toJsonTree(value);
		if (json.equals(values.get(name))) return;
		values.add(name, json);
		Files.createDirectories(file.toAbsolutePath().getParent());
		Path next = file.resolveSibling(file.getFileName() + ".new");
		Files.writeString(next, GSON.toJson(values));
		Files.move(next, file, StandardCopyOption.REPLACE_EXISTING);
	}
}
