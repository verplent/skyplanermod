package io.github.verplent.skyblockplanner.loader;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The built-in mod. Almost all of it is the same for every Minecraft version, so the loader has that part only once, and
 * a small jar with the rest for each version.
 */
final class Parts {
	private static final LocalDateTime TIME = LocalDateTime.of(1980, 2, 1, 0, 0);

	private Parts() {
	}

	/** One jar with the files of all parts. The same parts always give the same bytes. */
	static byte[] join(InputStream... parts) throws IOException {
		var data = new ByteArrayOutputStream(1 << 26);
		try (var out = new ZipOutputStream(data)) {
			// Not compressed: most of it already is, and this happens at every start.
			out.setMethod(ZipOutputStream.STORED);
			for (InputStream part : parts) {
				var in = new ZipInputStream(part);
				for (ZipEntry found; (found = in.getNextEntry()) != null; ) {
					if (found.isDirectory()) continue;
					byte[] file = in.readAllBytes();
					var crc = new CRC32();
					crc.update(file);
					var entry = new ZipEntry(found.getName());
					entry.setTimeLocal(TIME);
					entry.setSize(file.length);
					entry.setCrc(crc.getValue());
					out.putNextEntry(entry);
					out.write(file);
				}
			}
		}
		return data.toByteArray();
	}
}
