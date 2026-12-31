package io.github.verplent.skyblockplanner;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Reads the item data of Hypixel's API: gzipped NBT, as plain maps, lists, numbers, strings and byte arrays. Also
 * turns JSON into the same shapes, so that items and pets from both can be handled alike.
 */
public final class Nbt {
	private Nbt() {
	}

	/** The root compound of base64 gzipped NBT. */
	public static Map<String, Object> read(String base64) throws IOException {
		return read(Base64.getDecoder().decode(base64));
	}

	/** The root compound of gzipped NBT bytes. */
	public static Map<String, Object> read(byte[] gzipped) throws IOException {
		try (DataInputStream in = new DataInputStream(open(gzipped))) {
			int type = in.readUnsignedByte();
			if (type != 10) throw new IOException("The root is not a compound");
			in.readUTF();
			return compound(in);
		}
	}

	private static InputStream open(byte[] bytes) throws IOException {
		// Some data is gzipped, some is not.
		if (bytes.length > 1 && (bytes[0] & 0xFF) == 0x1F && (bytes[1] & 0xFF) == 0x8B) return new GZIPInputStream(new ByteArrayInputStream(bytes));
		return new ByteArrayInputStream(bytes);
	}

	/** The items of a container: the list "i" of its root, with null for an empty slot. */
	public static List<Map<String, Object>> items(String base64) throws IOException {
		return items(read(base64));
	}

	@SuppressWarnings("unchecked")
	public static List<Map<String, Object>> items(Map<String, Object> root) {
		List<Map<String, Object>> list = new ArrayList<>();
		if (!(root.get("i") instanceof List<?> items)) return list;
		for (Object item : items) {
			Map<String, Object> map = item instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
			list.add(map == null || map.isEmpty() || !(map.get("tag") instanceof Map) ? null : map);
		}
		return list;
	}

	private static Object read(DataInputStream in, int type) throws IOException {
		return switch (type) {
			case 1 -> in.readByte();
			case 2 -> in.readShort();
			case 3 -> in.readInt();
			case 4 -> in.readLong();
			case 5 -> in.readFloat();
			case 6 -> in.readDouble();
			case 7 -> {
				byte[] bytes = new byte[in.readInt()];
				in.readFully(bytes);
				yield bytes;
			}
			case 8 -> in.readUTF();
			case 9 -> {
				int of = in.readUnsignedByte();
				int length = in.readInt();
				List<Object> list = new ArrayList<>();
				for (int i = 0; i < length; i++) list.add(read(in, of));
				yield list;
			}
			case 10 -> compound(in);
			case 11 -> {
				int[] ints = new int[in.readInt()];
				for (int i = 0; i < ints.length; i++) ints[i] = in.readInt();
				yield ints;
			}
			case 12 -> {
				long[] longs = new long[in.readInt()];
				for (int i = 0; i < longs.length; i++) longs[i] = in.readLong();
				yield longs;
			}
			default -> throw new IOException("Unknown NBT tag " + type);
		};
	}

	private static Map<String, Object> compound(DataInputStream in) throws IOException {
		Map<String, Object> map = new LinkedHashMap<>();
		for (int type; (type = in.readUnsignedByte()) != 0;) {
			String name = in.readUTF();
			map.put(name, read(in, type));
		}
		return map;
	}

	/** JSON as maps, lists, numbers (doubles), strings and booleans. */
	public static Object plain(JsonElement json) {
		if (json == null || json.isJsonNull()) return null;
		if (json instanceof JsonObject o) {
			Map<String, Object> map = new LinkedHashMap<>();
			for (var e : o.entrySet()) map.put(e.getKey(), plain(e.getValue()));
			return map;
		}
		if (json instanceof JsonArray a) {
			List<Object> list = new ArrayList<>();
			for (JsonElement e : a) list.add(plain(e));
			return list;
		}
		JsonPrimitive p = json.getAsJsonPrimitive();
		if (p.isBoolean()) return p.getAsBoolean();
		if (p.isNumber()) return p.getAsDouble();
		return p.getAsString();
	}

	// ---- Reading the values like JavaScript does ----

	/** A number, like JavaScript's Number(value) for what NBT and JSON hold; 0 for nothing, NaN for words. */
	public static double num(Object value) {
		if (value == null) return 0;
		if (value instanceof Number n) return n.doubleValue();
		if (value instanceof Boolean b) return b ? 1 : 0;
		try {
			String s = value.toString().strip();
			return s.isEmpty() ? 0 : Double.parseDouble(s);
		} catch (NumberFormatException e) {
			return Double.NaN;
		}
	}

	/** Whether JavaScript would call the value true. */
	public static boolean truthy(Object value) {
		if (value == null) return false;
		if (value instanceof Boolean b) return b;
		if (value instanceof Number n) return n.doubleValue() != 0 && !Double.isNaN(n.doubleValue());
		if (value instanceof String s) return !s.isEmpty();
		return true;
	}

	@SuppressWarnings("unchecked")
	public static Map<String, Object> map(Object value) {
		return value instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
	}

	@SuppressWarnings("unchecked")
	public static List<Object> list(Object value) {
		if (value instanceof List<?> l) return (List<Object>) l;
		if (value instanceof Map<?, ?> m) return new ArrayList<>(m.values()); // Object.values()
		return List.of();
	}

	public static String str(Object value) {
		return value == null ? null : value instanceof Double d && d == Math.rint(d) && !Double.isInfinite(d) ? String.valueOf(d.longValue()) : value.toString();
	}

	/** A value by a path of keys, or null. */
	public static Object at(Object root, String... path) {
		Object at = root;
		for (String key : path) {
			if (!(at instanceof Map<?, ?> m)) return null;
			at = m.get(key);
		}
		return at;
	}
}
