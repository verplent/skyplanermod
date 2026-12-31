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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** A JSON file in the config folder. What the planner's pages save is not in here, the browser keeps that itself. */
public final class Settings {
	private static final Logger LOGGER = LoggerFactory.getLogger("SkyBlock Planner");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** Changes that come right after each other, like while something is dragged, are written together. */
	private static final long DELAY = 200;

	private final Path file;
	private JsonObject values = new JsonObject();
	/** Whether there are changes that are not in the file yet. */
	private boolean changed;
	private final Object writing = new Object();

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

	/** The file is written a moment later on another thread, so that the game does not wait for the disk. */
	public synchronized void set(String name, Object value) {
		JsonElement json = GSON.toJsonTree(value);
		if (json.equals(values.get(name))) return;
		values.add(name, json);
		if (changed) return; // The write that is on its way takes this one too.
		changed = true;
		CompletableFuture.delayedExecutor(DELAY, TimeUnit.MILLISECONDS, Thread::startVirtualThread).execute(() -> {
			try {
				flush();
			} catch (IOException e) {
				LOGGER.error("The settings could not be saved", e);
			}
		});
	}

	/** Writes what is not in the file yet, before the game closes. */
	public void flush() throws IOException {
		synchronized (writing) {
			JsonObject now = new JsonObject();
			synchronized (this) {
				if (!changed) return;
				changed = false;
				// The values themselves are never changed, only replaced.
				values.entrySet().forEach(entry -> now.add(entry.getKey(), entry.getValue()));
			}
			Files.createDirectories(file.toAbsolutePath().getParent());
			Path next = file.resolveSibling(file.getFileName() + ".new");
			Files.writeString(next, GSON.toJson(now));
			Files.move(next, file, StandardCopyOption.REPLACE_EXISTING);
		}
	}
}
