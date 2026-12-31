package io.github.verplent.skyblockplanner.client;

import io.github.verplent.skyblockplanner.Library;
import io.github.verplent.skyblockplanner.Prices;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/**
 * The item value tracker of the desktop planner's values.js: the items you track, their live prices, the sales seen
 * while the game ran, and price alerts. Prices load only while the page is open or an alert waits for them.
 */
final class Values {
	static final long SALES_KEPT = 7L * 24 * 60 * 60_000;
	static final Map<String, String> PRICES = new LinkedHashMap<>();

	static {
		PRICES.put("instaBuy", "Insta-buy");
		PRICES.put("instaSell", "Insta-sell");
		PRICES.put("low", "Lowest auction");
	}

	/** Prices from an earlier visit say nothing about now. New ones come at least every minute or so. */
	private static final long FRESH = 3 * 60_000;

	/** An alert: which price, the value, from which side it comes (null until the first price), and when it was reached. */
	static final class Alert {
		String price;
		double value;
		Boolean up;
		Long reachedAt;
		Double reachedValue;
	}

	/** What is kept. */
	static final class Saved {
		List<String> tracked = new ArrayList<>();
		Map<String, Alert> alerts = new HashMap<>();
		/** Sales per Hypixel id: [price, time]. */
		Map<String, List<double[]>> sales = new HashMap<>();
	}

	private final PlannerApp app;
	private final Library library;
	private final Saved saved;
	private Prices prices;

	private Prices.Bazaar bazaar;
	private long bazaarSeen;
	private Prices.Auctions auctions;
	private long auctionsSeen;
	private double loading;
	private final Set<String> failed = new HashSet<>();
	/** When the tracker page was last drawn. */
	private long lookedAt;
	private boolean wasLive;
	private long nextWant;

	Values(PlannerApp app, Library library) {
		this.app = app;
		this.library = library;
		Saved loaded = app.settings().get("values", Saved.class);
		saved = loaded == null ? new Saved() : loaded;
		if (saved.tracked == null) saved.tracked = new ArrayList<>();
		if (saved.alerts == null) saved.alerts = new HashMap<>();
		if (saved.sales == null) saved.sales = new HashMap<>();
		saved.tracked.removeIf(id -> library.get(id) == null);
	}

	private void save() {
		app.save("values", saved);
	}

	// ---- Tracked items ----

	List<String> tracked() {
		return saved.tracked;
	}

	boolean isTracked(String id) {
		return saved.tracked.contains(id);
	}

	void toggle(String id) {
		if (isTracked(id)) {
			saved.tracked.remove(id);
			saved.alerts.remove(id);
		} else {
			saved.tracked.add(id);
		}
		keepSales();
		save();
		want();
	}

	// ---- Prices ----

	Prices.Product bazaarPrice(String id) {
		if (bazaar == null) return null;
		for (String name : library.bazaarNames(id)) {
			Prices.Product p = bazaar.prices().get(name);
			if (p != null) return p;
		}
		return null;
	}

	Prices.Range auctionPrice(String id) {
		if (auctions == null) return null;
		Prices.Range range = null;
		for (String source : library.sources(id)) range = Prices.Range.merge(range, auctions.prices().get(source));
		return range;
	}

	Prices.Range salePrice(String id) {
		Prices.Range range = null;
		for (String source : library.sources(id)) {
			for (double[] sale : saved.sales.getOrDefault(source, List.of())) {
				range = Prices.Range.merge(range, new Prices.Range(sale[0], sale[0], 1));
			}
		}
		return range;
	}

	boolean bazaarLoaded() {
		return bazaar != null;
	}

	boolean auctionsLoaded() {
		return auctions != null;
	}

	double loading() {
		return loading;
	}

	boolean failed(String name) {
		return failed.contains(name);
	}

	Long bazaarAt() {
		return bazaar == null ? null : bazaar.at();
	}

	Long auctionsAt() {
		return auctions == null ? null : auctions.at();
	}

	private void receive(Prices.News news) {
		long now = System.currentTimeMillis();
		switch (news) {
			case Prices.Bazaar b -> {
				bazaar = b;
				bazaarSeen = now;
				checkAlerts();
			}
			case Prices.Auctions a -> {
				auctions = a;
				auctionsSeen = now;
				checkAlerts();
			}
			case Prices.Loading l -> loading = l.part();
			case Prices.Sales s -> addSales(s.sales());
			case Prices.Reachable r -> {
				if (r.ok()) failed.remove(r.name());
				else failed.add(r.name());
			}
		}
	}

	private void addSales(List<Prices.Sale> sales) {
		for (Prices.Sale sale : sales) saved.sales.computeIfAbsent(sale.id(), k -> new ArrayList<>()).add(new double[] {sale.price(), sale.time()});
		keepSales();
		save();
	}

	/** Only the sales of tracked items in the last 7 days, at most 2000 each. */
	private void keepSales() {
		Set<String> wanted = new HashSet<>();
		for (String id : saved.tracked) wanted.addAll(library.sources(id));
		long oldest = System.currentTimeMillis() - SALES_KEPT;
		saved.sales.keySet().retainAll(wanted);
		for (var it = saved.sales.entrySet().iterator(); it.hasNext();) {
			List<double[]> list = it.next().getValue();
			list.removeIf(sale -> sale[1] <= oldest);
			if (list.size() > 2000) list.subList(0, list.size() - 2000).clear();
			if (list.isEmpty()) it.remove();
		}
	}

	// ---- Alerts ----

	Alert alert(String id) {
		Alert alert = saved.alerts.get(id);
		return alert != null && PRICES.containsKey(alert.price) ? alert : null;
	}

	void setAlert(String id, String price, double value) {
		Alert alert = new Alert();
		alert.price = price;
		alert.value = value;
		saved.alerts.put(id, alert);
		save();
		checkAlerts();
		want();
	}

	void removeAlert(String id) {
		saved.alerts.remove(id);
		save();
		want();
	}

	private List<String> waiting() {
		List<String> list = new ArrayList<>();
		for (String id : saved.tracked) {
			Alert alert = alert(id);
			if (alert != null && alert.reachedAt == null) list.add(id);
		}
		return list;
	}

	/** The prices this item has: the Bazaar's, else the Auction House's. Before they are loaded, none. */
	List<String> known(String id) {
		if (bazaar == null) return List.of();
		return bazaarPrice(id) != null ? List.of("instaBuy", "instaSell") : List.of("low");
	}

	private Double current(String id, String price) {
		long now = System.currentTimeMillis();
		if (price.equals("low")) return now - auctionsSeen < FRESH && auctionPrice(id) != null ? auctionPrice(id).low() : null;
		if (now - bazaarSeen >= FRESH) return null;
		Prices.Product p = bazaarPrice(id);
		return p == null ? null : price.equals("instaBuy") ? p.offer() : p.order();
	}

	private void checkAlerts() {
		// Paused while notifications are turned off, as in the desktop planner.
		if (!app.notifications().on()) return;
		boolean changed = false;
		for (String id : waiting()) {
			Alert alert = alert(id);
			Double now = current(id, alert.price);
			if (now == null) continue;
			if (alert.up == null) {
				alert.up = now < alert.value;
				changed = true;
			}
			if (alert.up ? now < alert.value : now > alert.value) continue;
			alert.reachedAt = System.currentTimeMillis();
			alert.reachedValue = now;
			changed = true;
			Library.Entry entry = library.get(id);
			String name = entry == null ? id : entry.n();
			String text = PRICES.get(alert.price) + " is " + Prices.coins(now);
			// A toast of the game, so that it shows also while the planner and its notes are closed.
			SystemToast.add(Minecraft.getInstance().gui.toastManager(), new SystemToast.SystemToastId(8000L), Component.literal(name), Component.literal(text));
			app.note(name, text);
			if (app.notifications().sound()) Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.5f));
		}
		if (changed) {
			save();
			want();
		}
	}

	// ---- The connection to Hypixel ----

	/** The tracker page was drawn, so its prices are wanted live. */
	void looking() {
		lookedAt = System.currentTimeMillis();
		if (!wasLive) want();
	}

	private boolean live() {
		return !saved.tracked.isEmpty() && System.currentTimeMillis() - lookedAt < 2000;
	}

	/** Live prices are only loaded while someone sees them or an alert waits. Sales are collected all the time. */
	private void want() {
		boolean any = !saved.tracked.isEmpty();
		if (!any && prices == null) return;
		if (prices == null) prices = new Prices(news -> Minecraft.getInstance().execute(() -> receive(news)));
		boolean live = live();
		wasLive = live;
		Set<String> wanted = new HashSet<>();
		for (String id : waiting()) wanted.add(alert(id).price);
		boolean anyBazaar = wanted.contains("instaBuy") || wanted.contains("instaSell");
		prices.want(live || anyBazaar, live || wanted.contains("low"), any, live);
	}

	/** Called every tick: notices when the page closed. */
	void tick() {
		long now = System.currentTimeMillis();
		if (now < nextWant) return;
		nextWant = now + 1000;
		if (wasLive != live()) want();
		else if (prices == null && !saved.tracked.isEmpty()) want();
	}
}
