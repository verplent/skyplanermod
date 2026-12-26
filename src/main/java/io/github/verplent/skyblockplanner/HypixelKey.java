package io.github.verplent.skyblockplanner;

import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Crypt32Util;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;

/** The user's own Hypixel API key. It stays on this PC and is only sent to Hypixel. The pages never get to see it. */
public final class HypixelKey {
	private final Path file;
	private String key;

	public HypixelKey(Path file) {
		this.file = file;
		try {
			byte[] data = Files.readAllBytes(file);
			// Only this Windows user can read what is encrypted here.
			key = new String(Platform.isWindows() ? Crypt32Util.cryptUnprotectData(data) : data, StandardCharsets.UTF_8);
		} catch (IOException | RuntimeException e) {
			key = null; // There is none, or it is from another PC.
		}
	}

	public synchronized String get() {
		return key;
	}

	public synchronized void set(String key) throws IOException {
		this.key = key;
		byte[] data = key.getBytes(StandardCharsets.UTF_8);
		Files.deleteIfExists(file);
		if (Platform.isWindows()) {
			Files.write(file, Crypt32Util.cryptProtectData(data));
		} else {
			Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
			Files.write(file, data, StandardOpenOption.WRITE);
		}
	}

	public synchronized void remove() throws IOException {
		key = null;
		Files.deleteIfExists(file);
	}

	public static boolean isKey(String text) {
		return text.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
	}
}
