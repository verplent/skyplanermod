package io.github.verplent.skyblockplanner;

import java.io.IOException;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** The pages of the desktop planner, as the file that its releases contain. */
public final class Pages implements AutoCloseable {
	private final ZipFile pack;

	public Pages(Path file) throws IOException {
		pack = new ZipFile(file.toFile());
		if (pack.getEntry("index.html") == null) {
			pack.close();
			throw new IOException("There is no index.html in " + file);
		}
	}

	/** Null if there is no such file. */
	public byte[] read(String name) throws IOException {
		ZipEntry entry = pack.getEntry(name);
		if (entry == null || entry.isDirectory()) return null;
		try (var in = pack.getInputStream(entry)) {
			return in.readAllBytes();
		}
	}

	@Override
	public void close() throws IOException {
		pack.close();
	}

	public static String type(String name) {
		return switch (name.substring(name.lastIndexOf('.') + 1)) {
			case "html" -> "text/html";
			case "css" -> "text/css";
			case "js" -> "text/javascript";
			case "json" -> "application/json";
			case "png" -> "image/png";
			case "gif" -> "image/gif";
			case "svg" -> "image/svg+xml";
			case "webp" -> "image/webp";
			default -> "application/octet-stream";
		};
	}
}
