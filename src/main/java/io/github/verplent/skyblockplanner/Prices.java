package io.github.verplent.skyblockplanner;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Live prices from Hypixel's public API, like the desktop planner's prices-worker.js: the Bazaar, every running
 * "Buy It Now" auction, and the auctions that sold in the last minute. It runs on its own threads and loads only
 * what someone asked for.
 */
public final class Prices {
	private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("SkyBlock Planner");
	private static final String API = "https://api.hypixel.net/v2/skyblock/";
	private static final long SWEEP_EVERY = 10 * 60_000;
	private static final long SWEEP_UNSEEN = 60 * 60_000;
	private static final long BAZAAR_UNSEEN = 60_000;
	/** All auctions are 60 MB to read. More at once would take the processor from the game. */
	private static final int PARALLEL = 2;
	private static final List<String> PET_TIERS = List.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC");

	/** The best buy order and the best sell offer of a Bazaar product, each null where there is none. */
	public record Product(Double order, Double offer) {
	}

	/** The cheapest and the dearest of a list of prices, and how many there are. */
	public record Range(double low, double high, int count) {
		Range with(double price) {
			return new Range(Math.min(low, price), Math.max(high, price), count + 1);
		}

		public static Range merge(Range a, Range b) {
			return a == null ? b : b == null ? a : new Range(Math.min(a.low, b.low), Math.max(a.high, b.high), a.count + b.count);
		}
	}

	/** An item that sold: its library id, the price of one, and when. */
	public record Sale(String id, double price, long time) {
	}

	/** What the threads tell: new prices, sales, how far the first load of the auctions is, or that Hypixel is not reachable. */
	public sealed interface News {
	}

	public record Bazaar(long at, Map<String, Product> prices) implements News {
	}

	public record Auctions(long at, Map<String, Range> prices) implements News {
	}

	public record Sales(List<Sale> sales) implements News {
	}

	public record Loading(double part) implements News {
	}

	public record Reachable(String name, boolean ok) implements News {
	}

	private record Auction(String id, double price, long end) {
	}

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
	private final Consumer<News> news;
	private final ExecutorService pages = Executors.newFixedThreadPool(PARALLEL, Thread.ofPlatform().daemon().name("planner-prices-", 0).factory());
	private volatile boolean live;
	private final Loop bazaar;
	private final Loop sales;
	private final Loop auctions;

	private final Map<String, Auction> running = new ConcurrentHashMap<>();
	private long auctionsAt;
	private long sweptAt;
	private long salesAt;

	public Prices(Consumer<News> news) {
		this.news = news;
		this.bazaar = new Loop("bazaar", this::updateBazaar, 20_000, 2000, BAZAAR_UNSEEN);
		this.sales = new Loop("sales", this::updateSales, 60_000, 12_000, 0);
		this.auctions = new Loop("auctions", this::updateAuctions, 60_000, 12_000, 0);
	}

	/** Which of the three to keep up to date, and whether someone looks at them, which makes them come faster. */
	public void want(boolean bazaar, boolean auctions, boolean sales, boolean live) {
		boolean opened = live && !this.live;
		this.live = live;
		this.bazaar.set(bazaar, opened);
		this.auctions.set(auctions, opened);
		this.sales.set(sales, opened);
	}

	private JsonObject get(String path) throws IOException {
		HttpRequest request = HttpRequest.newBuilder(URI.create(API + path)).timeout(Duration.ofSeconds(30)).header("Cache-Control", "no-store").GET().build();
		try {
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (response.statusCode() != 200) throw new IOException("Hypixel answered " + response.statusCode());
			return JsonParser.parseString(response.body()).getAsJsonObject();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException(e);
		}
	}

	// ---- Bazaar ----

	private long updateBazaar() throws IOException {
		JsonObject answer = get("bazaar");
		Map<String, Product> prices = new HashMap<>();
		// Hypixel names both lists after what the player does: "sell" holds the buy orders, best first, "buy" the sell offers.
		for (var entry : answer.getAsJsonObject("products").entrySet()) {
			JsonObject product = entry.getValue().getAsJsonObject();
			prices.put(entry.getKey(), new Product(first(product.getAsJsonArray("sell_summary")), first(product.getAsJsonArray("buy_summary"))));
		}
		long at = answer.get("lastUpdated").getAsLong();
		news.accept(new Bazaar(at, prices));
		return at;
	}

	private static Double first(JsonArray list) {
		return list == null || list.isEmpty() ? null : list.get(0).getAsJsonObject().get("pricePerUnit").getAsDouble();
	}

	// ---- Auction House ----

	private void addPage(JsonObject page, Set<String> seen) {
		for (JsonElement element : page.getAsJsonArray("auctions")) {
			JsonObject auction = element.getAsJsonObject();
			if (!auction.has("bin") || !auction.get("bin").getAsBoolean()) continue;
			String uuid = auction.get("uuid").getAsString();
			if (seen != null) seen.add(uuid);
			if (running.containsKey(uuid)) continue;
			Item item = identify(auction.get("item_bytes").getAsString());
			running.put(uuid, new Auction(item.id(), auction.get("starting_bid").getAsDouble() / item.count(), auction.get("end").getAsLong()));
		}
	}

	private void sweep(JsonObject first) throws IOException {
		Set<String> seen = ConcurrentHashMap.newKeySet();
		int total = first.get("totalPages").getAsInt();
		AtomicInteger done = new AtomicInteger();
		boolean firstSweep = sweptAt == 0;
		addPage(first, seen);
		if (firstSweep) news.accept(new Loading((double) done.incrementAndGet() / total));
		List<Future<?>> work = new ArrayList<>();
		for (int number = 1; number < total; number++) {
			int page = number;
			work.add(pages.submit(() -> {
				addPage(get("auctions?page=" + page), seen);
				if (firstSweep) news.accept(new Loading((double) done.incrementAndGet() / total));
				return null;
			}));
		}
		for (Future<?> future : work) {
			try {
				future.get();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new IOException(e);
			} catch (java.util.concurrent.ExecutionException e) {
				throw new IOException(e.getCause());
			}
		}
		running.keySet().retainAll(seen);
		sweptAt = System.currentTimeMillis();
	}

	private long updateAuctions() throws IOException {
		JsonObject page = get("auctions?page=0");
		long at = page.get("lastUpdated").getAsLong();
		int total = page.get("totalPages").getAsInt();
		if (at == auctionsAt) return at;
		if (System.currentTimeMillis() - sweptAt > (live ? SWEEP_EVERY : SWEEP_UNSEEN)) {
			sweep(page);
		} else {
			// The list starts with the latest changes, so read on only until it reaches what is known already.
			for (int number = 0;;) {
				addPage(page, null);
				boolean older = false;
				for (JsonElement a : page.getAsJsonArray("auctions")) older |= a.getAsJsonObject().get("last_updated").getAsLong() < auctionsAt;
				if (older || ++number >= total) break;
				page = get("auctions?page=" + number);
			}
		}
		auctionsAt = at;
		postAuctions();
		return at;
	}

	private void postAuctions() {
		Map<String, Range> prices = new HashMap<>();
		running.entrySet().removeIf(e -> e.getValue().end() <= auctionsAt);
		for (Auction a : running.values()) {
			if (a.id() == null) continue;
			prices.merge(a.id(), new Range(a.price(), a.price(), 1), (old, one) -> old.with(a.price()));
		}
		news.accept(new Auctions(auctionsAt, prices));
	}

	// ---- Sales: Hypixel only lists those of the last minute. ----

	private long updateSales() throws IOException {
		JsonObject answer = get("auctions_ended");
		long at = answer.get("lastUpdated").getAsLong();
		if (at == salesAt) return at;
		if (at - salesAt > 90_000) sweptAt = 0; // Missed a minute, so some sold auctions may still be in the list.
		salesAt = at;
		List<Sale> sold = new ArrayList<>();
		boolean removed = false;
		for (JsonElement element : answer.getAsJsonArray("auctions")) {
			JsonObject auction = element.getAsJsonObject();
			Item item = identify(auction.get("item_bytes").getAsString());
			if (item.id() != null) sold.add(new Sale(item.id(), auction.get("price").getAsDouble() / item.count(), auction.get("timestamp").getAsLong()));
			removed |= running.remove(auction.get("auction_id").getAsString()) != null;
		}
		news.accept(new Sales(sold));
		if (removed && auctionsAt != 0) postAuctions();
		return at;
	}

	// ---- Which item is it? Auctions only say so inside the packed item data (gzipped NBT). ----

	/** The library's id of an item and how many there are. */
	public record Item(String id, int count) {
	}

	public static Item identify(String base64) {
		try (DataInputStream in = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(base64))))) {
			in.readByte();
			in.readUTF();
			Map<?, ?> root = compound(in);
			Map<?, ?> item = (Map<?, ?>) ((List<?>) root.get("i")).getFirst();
			Map<?, ?> attributes = (Map<?, ?>) ((Map<?, ?>) item.get("tag")).get("ExtraAttributes");
			Object count = item.get("Count");
			return new Item(libraryId(attributes), Math.max(1, count instanceof Number n ? n.intValue() : 1));
		} catch (IOException | RuntimeException e) {
			return new Item(null, 1); // One unreadable item must not stop the rest.
		}
	}

	private static Object read(DataInputStream in, int type) throws IOException {
		return switch (type) {
			case 1 -> in.readByte();
			case 2 -> in.readShort();
			case 3 -> in.readInt();
			case 4 -> in.readLong();
			case 5 -> in.readFloat();
			case 6 -> in.readDouble();
			case 7 -> skip(in, 1);
			case 8 -> in.readUTF();
			case 9 -> {
				int of = in.readUnsignedByte();
				int length = in.readInt();
				List<Object> list = new ArrayList<>();
				for (int i = 0; i < length; i++) list.add(read(in, of));
				yield list;
			}
			case 10 -> compound(in);
			case 11 -> skip(in, 4);
			case 12 -> skip(in, 8);
			default -> throw new IOException("Unknown NBT tag " + type);
		};
	}

	private static Object skip(DataInputStream in, int size) throws IOException {
		int length = in.readInt();
		in.skipNBytes((long) length * size);
		return null;
	}

	private static Map<String, Object> compound(DataInputStream in) throws IOException {
		Map<String, Object> map = new HashMap<>();
		for (int type; (type = in.readUnsignedByte()) != 0;) {
			String name = in.readUTF();
			map.put(name, read(in, type));
		}
		return map;
	}

	private static Map.Entry<?, ?> single(Object values) {
		if (!(values instanceof Map<?, ?> map) || map.size() != 1) return null;
		return map.entrySet().iterator().next();
	}

	/** The id that the item library uses, or null for an item that the library has no single entry for. */
	static String libraryId(Map<?, ?> attributes) {
		String id = (String) attributes.get("id");
		if ("PET".equals(id)) {
			JsonObject pet = JsonParser.parseString((String) attributes.get("petInfo")).getAsJsonObject();
			return pet.get("type").getAsString() + ";" + PET_TIERS.indexOf(pet.get("tier").getAsString());
		}
		if ("ENCHANTED_BOOK".equals(id)) {
			Map.Entry<?, ?> book = single(attributes.get("enchantments"));
			return book == null ? null : book.getKey().toString().toUpperCase(Locale.ROOT) + ";" + book.getValue();
		}
		if (attributes.get("runes") != null && id.endsWith("RUNE")) {
			Map.Entry<?, ?> rune = single(attributes.get("runes"));
			return rune == null ? null : rune.getKey() + "_RUNE;" + rune.getValue();
		}
		return id.replace(':', '-');
	}

	// ---- Fetch each one right after Hypixel has made a new version ----

	@FunctionalInterface
	private interface Update {
		long run() throws IOException;
	}

	private final class Loop {
		private final String name;
		private final Update update;
		private final long period;
		private final long delay;
		private final long unseen;
		private boolean on;
		private Thread thread;

		Loop(String name, Update update, long period, long delay, long unseen) {
			this.name = name;
			this.update = update;
			this.period = period;
			this.delay = delay;
			this.unseen = unseen;
		}

		synchronized void set(boolean wanted, boolean now) {
			if (wanted == on) {
				if (now) notifyAll();
				return;
			}
			on = wanted;
			if (!on) notifyAll();
			else if (thread == null || !thread.isAlive()) {
				thread = Thread.ofPlatform().daemon().name("planner-prices-" + name).start(this::run);
			}
		}

		private void run() {
			while (true) {
				synchronized (this) {
					if (!on) return;
				}
				long pause = 15_000;
				try {
					long age = System.currentTimeMillis() - update.run();
					news.accept(new Reachable(name, true));
					// A wrong PC clock gives an impossible age. Then simply wait one period.
					pause = age < 0 || age > 3 * period ? period : Math.max(3000, period + delay - age);
					if (!live) pause = Math.max(pause, unseen);
				} catch (IOException | RuntimeException e) {
					LOGGER.warn("No new {} prices: {}", name, e.toString());
					news.accept(new Reachable(name, false));
				}
				synchronized (this) {
					if (!on) return;
					try {
						wait(pause);
					} catch (InterruptedException e) {
						return;
					}
				}
			}
		}
	}

	// ---- Amounts of coins ----

	private static final Pattern AMOUNT = Pattern.compile("^\\s*([0-9][0-9,]*(?:\\.[0-9]+)?|\\.[0-9]+)\\s*([kmbt]?)\\s*$", Pattern.CASE_INSENSITIVE);

	/** An amount like 1500000, 1,500,000, 1.5m or 900k, or NaN. */
	public static double amount(String text) {
		Matcher m = AMOUNT.matcher(text == null ? "" : text);
		if (!m.matches()) return Double.NaN;
		double value = Double.parseDouble(m.group(1).replace(",", ""));
		return value * switch (m.group(2).toLowerCase(Locale.ROOT)) {
			case "k" -> 1e3;
			case "m" -> 1e6;
			case "b" -> 1e9;
			case "t" -> 1e12;
			default -> 1;
		};
	}

	/** Coins like the desktop shows them: 1,234,567.8, or — for none. */
	public static String coins(Double price) {
		if (price == null) return "—";
		java.text.DecimalFormat format = new java.text.DecimalFormat("#,##0.#", java.text.DecimalFormatSymbols.getInstance(Locale.US));
		return format.format(price);
	}
}
